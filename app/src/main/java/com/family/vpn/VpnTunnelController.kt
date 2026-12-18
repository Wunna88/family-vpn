package com.family.vpn

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.util.Log
import com.wireguard.android.backend.GoBackend
import com.wireguard.android.backend.Tunnel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class VpnProtocol {
    OPENVPN,
    WIREGUARD
}

enum class VpnConnectionStatus {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
    DISCONNECTING
}

data class VpnTunnelState(
    val status: VpnConnectionStatus = VpnConnectionStatus.DISCONNECTED,
    val activeProtocol: VpnProtocol? = null,
    val activeServerName: String? = null,
    val activeFreeServer: FreeVpnServer? = null,
    val isAutoSelected: Boolean = false,
    val isReconnecting: Boolean = false,
    val statusDetail: String? = null,
    val connectedSinceMillis: Long? = null,
    val errorMessage: String? = null
) {
    val isConnected: Boolean
        get() = status == VpnConnectionStatus.CONNECTED

    val isBusy: Boolean
        get() = status == VpnConnectionStatus.CONNECTING || status == VpnConnectionStatus.DISCONNECTING
}

class VpnTunnelController(
    context: Context,
    private val wireGuardBackend: GoBackend,
    private val vpnGateRepository: VpnGateRepository
) {
    private val appContext = context.applicationContext
    private val connectivityManager =
        appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _state = MutableStateFlow(VpnTunnelState())
    val state: StateFlow<VpnTunnelState> = _state.asStateFlow()

    private var connectTimeoutJob: Job? = null
    private var smartProbeJob: Job? = null
    private var backgroundReconnectJob: Job? = null
    private var postConnectRefreshJob: Job? = null

    private val recentlyFailedServerIds = LinkedHashSet<String>()
    private var failoverQueue: MutableList<FreeVpnServer> = mutableListOf()
    private var currentAttemptServer: FreeVpnServer? = null
    private var currentAttemptNumber: Int = 0
    private var isSmartFailoverActive: Boolean = false
    private var shouldStayConnected: Boolean = false
    private var userCancelled: Boolean = false
    private var waitingForInternet: Boolean = false
    private var consecutiveBackgroundDrops: Int = 0
    private var networkCallbackRegistered: Boolean = false
    private val availablePhysicalNetworks = LinkedHashSet<Network>()

    private val physicalNetworkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            scope.launch {
                availablePhysicalNetworks.add(network)
                if (waitingForInternet && shouldStayConnected && !userCancelled) {
                    Log.i(TAG, "Physical internet restored — triggering automatic VPN recovery")
                    waitingForInternet = false
                    triggerBackgroundSmartRecovery(
                        delayMs = 900L,
                        reason = "Network restored — finding best server..."
                    )
                }
            }
        }

        override fun onLost(network: Network) {
            scope.launch {
                availablePhysicalNetworks.remove(network)
            }
        }
    }

    private val wireGuardTunnel = object : Tunnel {
        override fun getName(): String = "FamilyVPN"
        override fun onStateChange(newState: Tunnel.State) {
            scope.launch {
                val mapped = when (newState) {
                    Tunnel.State.UP -> VpnConnectionStatus.CONNECTED
                    Tunnel.State.DOWN -> VpnConnectionStatus.DISCONNECTED
                    Tunnel.State.TOGGLE -> VpnConnectionStatus.CONNECTING
                }
                _state.update { current ->
                    if (current.activeProtocol == VpnProtocol.OPENVPN && current.status != VpnConnectionStatus.DISCONNECTED) {
                        current
                    } else {
                        current.copy(
                            status = mapped,
                            activeProtocol = if (mapped == VpnConnectionStatus.DISCONNECTED) null else VpnProtocol.WIREGUARD,
                            activeServerName = if (mapped == VpnConnectionStatus.DISCONNECTED) null else current.activeServerName,
                            activeFreeServer = if (mapped == VpnConnectionStatus.DISCONNECTED) null else current.activeFreeServer,
                            isReconnecting = false,
                            statusDetail = null,
                            connectedSinceMillis = when (mapped) {
                                VpnConnectionStatus.CONNECTED -> current.connectedSinceMillis ?: System.currentTimeMillis()
                                else -> null
                            }
                        )
                    }
                }
            }
        }
    }

    init {
        FamilyOpenVpnService.onStateCallback = { status, serverName, errorMessage, isUserOrRevoke ->
            scope.launch {
                handleOpenVpnState(status, serverName, errorMessage, isUserOrRevoke)
            }
        }
        FamilyOpenVpnService.shouldKeepAliveForReconnect = {
            shouldStayConnected && !userCancelled
        }
    }

    fun syncInitialState() {
        scope.launch {
            val wgState = withContext(Dispatchers.IO) {
                runCatching { wireGuardBackend.getState(wireGuardTunnel) }
                    .getOrDefault(Tunnel.State.DOWN)
            }
            if (wgState == Tunnel.State.UP) {
                _state.update {
                    it.copy(
                        status = VpnConnectionStatus.CONNECTED,
                        activeProtocol = VpnProtocol.WIREGUARD,
                        connectedSinceMillis = it.connectedSinceMillis ?: System.currentTimeMillis()
                    )
                }
            }
        }
    }

    /**
     * Automatically probes the best candidate free servers from this device's network,
     * selects the fastest reachable & most reliable relay, silently fails over across
     * up to 4 verified candidates, and auto-recovers in the background if a relay drops.
     */
    fun connectSmartAuto(servers: List<FreeVpnServer>? = null) {
        cancelActiveJobs()
        userCancelled = false
        shouldStayConnected = true
        waitingForInternet = false
        isSmartFailoverActive = true
        consecutiveBackgroundDrops = 0
        failoverQueue.clear()
        currentAttemptServer = null
        currentAttemptNumber = 0
        registerPhysicalNetworkMonitor()

        smartProbeJob = scope.launch {
            stopWireGuardIfNeeded()

            if (userCancelled) return@launch

            val pool = if (!servers.isNullOrEmpty()) servers else vpnGateRepository.getAvailableServers()
            if (pool.isEmpty()) {
                shouldStayConnected = false
                isSmartFailoverActive = false
                unregisterPhysicalNetworkMonitor()
                _state.value = VpnTunnelState(
                    status = VpnConnectionStatus.DISCONNECTED,
                    errorMessage = "No free servers loaded yet. Check your internet and tap Refresh."
                )
                return@launch
            }

            runSmartProbeAndConnect(
                pool = pool,
                isBackgroundRecovery = false,
                initialDetail = "Testing fastest reliable servers..."
            )
        }
    }

    fun connectOpenVpn(server: FreeVpnServer) {
        scope.launch {
            cancelActiveJobs()
            userCancelled = false
            shouldStayConnected = true
            waitingForInternet = false
            isSmartFailoverActive = false
            consecutiveBackgroundDrops = 0
            failoverQueue.clear()
            currentAttemptServer = server
            currentAttemptNumber = 1
            registerPhysicalNetworkMonitor()

            stopWireGuardIfNeeded()

            startOpenVpnAttempt(
                server = server,
                isAuto = false,
                isReconnecting = false,
                timeoutMillis = MANUAL_CONNECT_TIMEOUT_MILLIS,
                detail = "Connecting to ${server.flagEmoji} ${server.countryLong}..."
            )
        }
    }

    fun connectWireGuard(profile: VpnProfile, configManager: VpnConfigManager) {
        scope.launch {
            cancelActiveJobs()
            userCancelled = false
            shouldStayConnected = false
            waitingForInternet = false
            isSmartFailoverActive = false
            failoverQueue.clear()
            currentAttemptServer = null
            unregisterPhysicalNetworkMonitor()

            if (_state.value.activeProtocol == VpnProtocol.OPENVPN &&
                _state.value.status != VpnConnectionStatus.DISCONNECTED
            ) {
                FamilyOpenVpnService.stop()
                delay(300L)
            }

            _state.value = VpnTunnelState(
                status = VpnConnectionStatus.CONNECTING,
                activeProtocol = VpnProtocol.WIREGUARD,
                activeServerName = profile.name,
                statusDetail = "Starting WireGuard tunnel...",
                connectedSinceMillis = null,
                errorMessage = null
            )

            try {
                val config = withContext(Dispatchers.IO) {
                    configManager.parseConfig(profile.configText)
                }
                withContext(Dispatchers.IO) {
                    wireGuardBackend.setState(wireGuardTunnel, Tunnel.State.UP, config)
                }
                _state.value = VpnTunnelState(
                    status = VpnConnectionStatus.CONNECTED,
                    activeProtocol = VpnProtocol.WIREGUARD,
                    activeServerName = profile.name,
                    connectedSinceMillis = System.currentTimeMillis(),
                    errorMessage = null
                )
            } catch (e: Exception) {
                _state.value = VpnTunnelState(
                    status = VpnConnectionStatus.DISCONNECTED,
                    errorMessage = e.localizedMessage ?: "Failed to connect WireGuard."
                )
            }
        }
    }

    fun disconnect() {
        scope.launch {
            userCancelled = true
            shouldStayConnected = false
            waitingForInternet = false
            isSmartFailoverActive = false
            consecutiveBackgroundDrops = 0
            failoverQueue.clear()
            currentAttemptServer = null
            cancelActiveJobs()
            unregisterPhysicalNetworkMonitor()

            val current = _state.value
            _state.update {
                it.copy(
                    status = VpnConnectionStatus.DISCONNECTING,
                    isReconnecting = false,
                    statusDetail = "Disconnecting...",
                    errorMessage = null
                )
            }

            try {
                when (current.activeProtocol) {
                    VpnProtocol.OPENVPN -> FamilyOpenVpnService.stop()
                    VpnProtocol.WIREGUARD -> stopWireGuardIfNeeded()
                    null -> {
                        stopWireGuardIfNeeded()
                        FamilyOpenVpnService.stop()
                    }
                }
            } catch (e: Exception) {
                _state.value = VpnTunnelState(
                    status = VpnConnectionStatus.DISCONNECTED,
                    errorMessage = e.localizedMessage ?: "Failed to disconnect."
                )
                return@launch
            }

            _state.value = VpnTunnelState(status = VpnConnectionStatus.DISCONNECTED)
        }
    }

    fun clearError() {
        _state.update { it.copy(errorMessage = null) }
    }

    private suspend fun runSmartProbeAndConnect(
        pool: List<FreeVpnServer>,
        isBackgroundRecovery: Boolean,
        initialDetail: String
    ) {
        if (userCancelled) return

        _state.value = VpnTunnelState(
            status = VpnConnectionStatus.CONNECTING,
            activeProtocol = VpnProtocol.OPENVPN,
            isAutoSelected = true,
            isReconnecting = isBackgroundRecovery,
            statusDetail = initialDetail,
            errorMessage = null
        )
        FamilyOpenVpnService.updateStatusNotification(initialDetail)

        val probeResult = SmartServerSelector.rankFastestAndReliable(
            servers = pool,
            recentlyFailedIds = recentlyFailedServerIds
        )

        if (userCancelled) return

        if (probeResult.measuredPings.isNotEmpty()) {
            vpnGateRepository.applyMeasuredPings(probeResult.measuredPings)
        }

        val topCandidates = probeResult.rankedServers.take(MAX_SMART_FAILOVER_ATTEMPTS)
        if (topCandidates.isEmpty()) {
            if (isBackgroundRecovery && shouldStayConnected && !userCancelled) {
                scheduleBackgroundRecoveryRetry("No reachable relays right now — retrying soon...")
            } else {
                shouldStayConnected = false
                isSmartFailoverActive = false
                unregisterPhysicalNetworkMonitor()
                FamilyOpenVpnService.stop()
                _state.value = VpnTunnelState(
                    status = VpnConnectionStatus.DISCONNECTED,
                    errorMessage = "No reachable free servers found. Try refreshing the list."
                )
            }
            return
        }

        isSmartFailoverActive = true
        currentAttemptNumber = 0
        failoverQueue = topCandidates.toMutableList()
        launchNextFailoverCandidate(isBackgroundRecovery)
    }

    private fun launchNextFailoverCandidate(isBackgroundRecovery: Boolean) {
        if (userCancelled) return
        val next = failoverQueue.removeFirstOrNull()
        if (next == null) {
            if (isBackgroundRecovery && shouldStayConnected && !userCancelled) {
                scheduleBackgroundRecoveryRetry("Relays busy — retrying best servers shortly...")
            } else {
                shouldStayConnected = false
                isSmartFailoverActive = false
                currentAttemptServer = null
                unregisterPhysicalNetworkMonitor()
                FamilyOpenVpnService.stop()
                _state.value = VpnTunnelState(
                    status = VpnConnectionStatus.DISCONNECTED,
                    errorMessage = "Top free relays were busy. Tap Connect to probe fresh servers."
                )
            }
            return
        }

        currentAttemptServer = next
        currentAttemptNumber++
        val pingSuffix = next.effectivePingMs?.let { " ($it ms)" }.orEmpty()
        val detail = when {
            isBackgroundRecovery ->
                "Reconnecting: ${next.flagEmoji} ${next.countryLong}$pingSuffix"
            currentAttemptNumber == 1 ->
                "Connecting to fastest: ${next.flagEmoji} ${next.countryLong}$pingSuffix"
            else ->
                "Trying backup #$currentAttemptNumber: ${next.flagEmoji} ${next.countryLong}$pingSuffix"
        }

        startOpenVpnAttempt(
            server = next,
            isAuto = true,
            isReconnecting = isBackgroundRecovery,
            timeoutMillis = SMART_ATTEMPT_TIMEOUT_MILLIS,
            detail = detail
        )
    }

    private fun startOpenVpnAttempt(
        server: FreeVpnServer,
        isAuto: Boolean,
        isReconnecting: Boolean,
        timeoutMillis: Long,
        detail: String
    ) {
        _state.value = VpnTunnelState(
            status = VpnConnectionStatus.CONNECTING,
            activeProtocol = VpnProtocol.OPENVPN,
            activeServerName = server.displayName,
            activeFreeServer = server,
            isAutoSelected = isAuto,
            isReconnecting = isReconnecting,
            statusDetail = detail,
            connectedSinceMillis = null,
            errorMessage = null
        )

        try {
            FamilyOpenVpnService.startOrSwitch(
                context = appContext,
                serverName = server.displayName,
                ovpnConfig = server.ovpnConfig
            )
            startConnectWatchdog(server, timeoutMillis, isReconnecting)
        } catch (e: Exception) {
            connectTimeoutJob?.cancel()
            recordFailedServer(server.id)
            if (isSmartFailoverActive && failoverQueue.isNotEmpty() && !userCancelled) {
                launchNextFailoverCandidate(isReconnecting)
            } else if (shouldStayConnected && !userCancelled) {
                scheduleBackgroundRecoveryRetry("Connection error — retrying best server...")
            } else {
                shouldStayConnected = false
                isSmartFailoverActive = false
                unregisterPhysicalNetworkMonitor()
                _state.value = VpnTunnelState(
                    status = VpnConnectionStatus.DISCONNECTED,
                    errorMessage = e.localizedMessage ?: "Failed to start OpenVPN service."
                )
            }
        }
    }

    private fun handleOpenVpnState(
        status: VpnConnectionStatus,
        serverName: String?,
        errorMessage: String?,
        isUserOrRevoke: Boolean
    ) {
        val current = _state.value
        when (status) {
            VpnConnectionStatus.CONNECTED -> {
                connectTimeoutJob?.cancel()
                backgroundReconnectJob?.cancel()
                waitingForInternet = false
                consecutiveBackgroundDrops = 0
                isSmartFailoverActive = false
                failoverQueue.clear()
                currentAttemptServer?.let { recentlyFailedServerIds.remove(it.id) }

                _state.value = current.copy(
                    status = VpnConnectionStatus.CONNECTED,
                    activeProtocol = VpnProtocol.OPENVPN,
                    activeServerName = serverName ?: current.activeServerName,
                    activeFreeServer = currentAttemptServer ?: current.activeFreeServer,
                    isReconnecting = false,
                    statusDetail = null,
                    connectedSinceMillis = current.connectedSinceMillis ?: System.currentTimeMillis(),
                    errorMessage = null
                )

                // Once protected through the VPN tunnel, silently refresh the live server list if stale/seed
                schedulePostConnectLiveRefresh()
            }

            VpnConnectionStatus.CONNECTING -> {
                _state.value = current.copy(
                    status = VpnConnectionStatus.CONNECTING,
                    activeProtocol = VpnProtocol.OPENVPN,
                    activeServerName = serverName ?: current.activeServerName
                )
            }

            VpnConnectionStatus.DISCONNECTING -> {
                _state.value = current.copy(
                    status = VpnConnectionStatus.DISCONNECTING,
                    activeProtocol = VpnProtocol.OPENVPN
                )
            }

            VpnConnectionStatus.DISCONNECTED -> {
                connectTimeoutJob?.cancel()

                // Explicit disconnect (from app UI, notification Disconnect button, or system VPN revoke)
                if (userCancelled || isUserOrRevoke || !shouldStayConnected) {
                    shouldStayConnected = false
                    waitingForInternet = false
                    isSmartFailoverActive = false
                    failoverQueue.clear()
                    currentAttemptServer = null
                    cancelActiveJobs()
                    unregisterPhysicalNetworkMonitor()
                    _state.value = VpnTunnelState(
                        status = VpnConnectionStatus.DISCONNECTED,
                        errorMessage = if (userCancelled) null else errorMessage
                    )
                    return
                }

                val droppedServer = currentAttemptServer

                // Case A: Mid-initial Smart Auto failover -> immediately advance to next candidate
                if (isSmartFailoverActive &&
                    current.status == VpnConnectionStatus.CONNECTING &&
                    failoverQueue.isNotEmpty()
                ) {
                    if (droppedServer != null) {
                        Log.w(TAG, "Smart Auto failover: ${droppedServer.hostName} dropped ($errorMessage)")
                        recordFailedServer(droppedServer.id)
                    }
                    launchNextFailoverCandidate(isBackgroundRecovery = current.isReconnecting)
                    return
                }

                // Case B: Unexpected drop in background (either while CONNECTED or after single server failed)
                if (droppedServer != null) {
                    recordFailedServer(droppedServer.id)
                }

                if (!hasPhysicalInternet()) {
                    Log.i(TAG, "Tunnel dropped while offline — waiting for internet to return")
                    waitingForInternet = true
                    val msg = "Waiting for internet connection..."
                    FamilyOpenVpnService.updateStatusNotification(msg)
                    _state.value = VpnTunnelState(
                        status = VpnConnectionStatus.CONNECTING,
                        activeProtocol = VpnProtocol.OPENVPN,
                        isAutoSelected = true,
                        isReconnecting = true,
                        statusDetail = msg,
                        errorMessage = null
                    )
                    return
                }

                Log.w(TAG, "Unexpected background drop on ${droppedServer?.hostName} — auto-switching to best server")
                scheduleBackgroundRecoveryRetry("Server dropped — finding fastest backup...")
            }
        }
    }

    private fun scheduleBackgroundRecoveryRetry(reason: String) {
        if (userCancelled || !shouldStayConnected) return

        consecutiveBackgroundDrops++
        if (consecutiveBackgroundDrops > MAX_BACKGROUND_RECOVERY_CYCLES) {
            Log.w(TAG, "Reached max background recovery cycles ($MAX_BACKGROUND_RECOVERY_CYCLES)")
            shouldStayConnected = false
            isSmartFailoverActive = false
            unregisterPhysicalNetworkMonitor()
            FamilyOpenVpnService.stop()
            _state.value = VpnTunnelState(
                status = VpnConnectionStatus.DISCONNECTED,
                errorMessage = "Connection kept dropping. Tap Connect when your network is stable."
            )
            return
        }

        val backoffMs = when (consecutiveBackgroundDrops) {
            1 -> 1_500L
            2 -> 4_000L
            3 -> 8_000L
            4 -> 15_000L
            else -> 25_000L
        }

        triggerBackgroundSmartRecovery(delayMs = backoffMs, reason = reason)
    }

    private fun triggerBackgroundSmartRecovery(delayMs: Long, reason: String) {
        backgroundReconnectJob?.cancel()
        smartProbeJob?.cancel()

        _state.value = VpnTunnelState(
            status = VpnConnectionStatus.CONNECTING,
            activeProtocol = VpnProtocol.OPENVPN,
            isAutoSelected = true,
            isReconnecting = true,
            statusDetail = reason,
            errorMessage = null
        )
        FamilyOpenVpnService.updateStatusNotification(reason)

        backgroundReconnectJob = scope.launch {
            delay(delayMs)
            if (userCancelled || !shouldStayConnected) return@launch

            if (!hasPhysicalInternet()) {
                waitingForInternet = true
                val waitMsg = "Waiting for internet connection..."
                FamilyOpenVpnService.updateStatusNotification(waitMsg)
                _state.update { it.copy(statusDetail = waitMsg) }
                return@launch
            }

            // If we have failed most servers in the pool, clear old failure marks so fresh probes can retry
            val pool = vpnGateRepository.getAvailableServers()
            if (pool.isNotEmpty() && recentlyFailedServerIds.size >= (pool.size / 2).coerceAtLeast(10)) {
                recentlyFailedServerIds.clear()
            }

            runSmartProbeAndConnect(
                pool = pool,
                isBackgroundRecovery = true,
                initialDetail = "Finding fastest reliable server..."
            )
        }
    }

    private fun schedulePostConnectLiveRefresh() {
        val lastUpdated = vpnGateRepository.updatedAtMillis.value
        if (!vpnGateRepository.isCacheStale(lastUpdated)) return

        postConnectRefreshJob?.cancel()
        postConnectRefreshJob = scope.launch {
            delay(2_500L)
            if (_state.value.status != VpnConnectionStatus.CONNECTED) return@launch
            runCatching {
                val refreshed = vpnGateRepository.fetchLiveServers()
                Log.i(TAG, "Post-connect live refresh succeeded: ${refreshed.servers.size} servers cached")
            }.onFailure {
                Log.d(TAG, "Post-connect live refresh skipped/failed: ${it.message}")
            }
        }
    }

    private fun startConnectWatchdog(
        server: FreeVpnServer,
        timeoutMillis: Long,
        isBackgroundRecovery: Boolean
    ) {
        connectTimeoutJob?.cancel()
        connectTimeoutJob = scope.launch {
            delay(timeoutMillis)
            val current = _state.value
            if (current.activeProtocol == VpnProtocol.OPENVPN &&
                current.status == VpnConnectionStatus.CONNECTING &&
                currentAttemptServer?.id == server.id
            ) {
                recordFailedServer(server.id)
                if (isSmartFailoverActive && failoverQueue.isNotEmpty() && !userCancelled) {
                    Log.w(TAG, "Timeout on ${server.hostName} after ${timeoutMillis}ms — advancing failover")
                    launchNextFailoverCandidate(isBackgroundRecovery)
                } else if (shouldStayConnected && !userCancelled) {
                    Log.w(TAG, "Timeout on ${server.hostName} — triggering Smart Auto recovery")
                    scheduleBackgroundRecoveryRetry("Server slow — switching to fastest relay...")
                } else {
                    shouldStayConnected = false
                    isSmartFailoverActive = false
                    unregisterPhysicalNetworkMonitor()
                    FamilyOpenVpnService.stop()
                    _state.value = VpnTunnelState(
                        status = VpnConnectionStatus.DISCONNECTED,
                        errorMessage = "${server.countryLong} (${server.hostName}) timed out. Try another server."
                    )
                }
            }
        }
    }

    private fun hasPhysicalInternet(): Boolean {
        if (availablePhysicalNetworks.isNotEmpty()) return true
        val cm = connectivityManager ?: return true
        return runCatching {
            val active = cm.activeNetwork ?: return@runCatching false
            val caps = cm.getNetworkCapabilities(active) ?: return@runCatching false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        }.getOrDefault(true)
    }

    private fun registerPhysicalNetworkMonitor() {
        if (networkCallbackRegistered) return
        val cm = connectivityManager ?: return
        runCatching {
            val request = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
                .build()
            cm.registerNetworkCallback(request, physicalNetworkCallback)
            networkCallbackRegistered = true
        }.onFailure {
            Log.w(TAG, "Could not register NetworkCallback: ${it.message}")
        }
    }

    private fun unregisterPhysicalNetworkMonitor() {
        availablePhysicalNetworks.clear()
        if (!networkCallbackRegistered) return
        val cm = connectivityManager ?: return
        runCatching {
            cm.unregisterNetworkCallback(physicalNetworkCallback)
        }
        networkCallbackRegistered = false
    }

    private fun recordFailedServer(serverId: String) {
        recentlyFailedServerIds.add(serverId)
        if (recentlyFailedServerIds.size > 30) {
            val oldest = recentlyFailedServerIds.firstOrNull()
            if (oldest != null) recentlyFailedServerIds.remove(oldest)
        }
    }

    private fun cancelActiveJobs() {
        smartProbeJob?.cancel()
        smartProbeJob = null
        connectTimeoutJob?.cancel()
        connectTimeoutJob = null
        backgroundReconnectJob?.cancel()
        backgroundReconnectJob = null
        postConnectRefreshJob?.cancel()
        postConnectRefreshJob = null
    }

    private suspend fun stopWireGuardIfNeeded() {
        withContext(Dispatchers.IO) {
            val wgState = runCatching { wireGuardBackend.getState(wireGuardTunnel) }
                .getOrDefault(Tunnel.State.DOWN)
            if (wgState != Tunnel.State.DOWN) {
                wireGuardBackend.setState(wireGuardTunnel, Tunnel.State.DOWN, null)
            }
        }
    }

    companion object {
        private const val TAG = "VpnTunnelController"
        private const val MAX_SMART_FAILOVER_ATTEMPTS = 4
        private const val MAX_BACKGROUND_RECOVERY_CYCLES = 6
        private const val SMART_ATTEMPT_TIMEOUT_MILLIS = 12_000L
        private const val MANUAL_CONNECT_TIMEOUT_MILLIS = 18_000L
    }
}
