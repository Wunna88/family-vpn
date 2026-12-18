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
    VLESS_REALITY,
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
    val activeStealthServer: VlessServer? = null,
    val activeFreeServer: FreeVpnServer? = null,
    val isAutoSelected: Boolean = false,
    val isReconnecting: Boolean = false,
    val statusDetail: String? = null,
    val connectedSinceMillis: Long? = null,
    val errorMessage: String? = null,
) {
    val isConnected: Boolean
        get() = status == VpnConnectionStatus.CONNECTED

    val isBusy: Boolean
        get() = status == VpnConnectionStatus.CONNECTING || status == VpnConnectionStatus.DISCONNECTING
}

class VpnTunnelController(
    context: Context,
    private val wireGuardBackend: GoBackend,
    private val vpnGateRepository: VpnGateRepository,
    private val vlessRepository: VlessServerRepository,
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

    // OpenVPN failover state
    private val recentlyFailedOpenVpnIds = LinkedHashSet<String>()
    private var openVpnFailoverQueue: MutableList<FreeVpnServer> = mutableListOf()
    private var currentOpenVpnAttempt: FreeVpnServer? = null

    // Stealth VLESS + REALITY failover state
    private val recentlyFailedStealthIds = LinkedHashSet<String>()
    private var stealthFailoverQueue: MutableList<VlessServer> = mutableListOf()
    private var currentStealthAttempt: VlessServer? = null

    private var currentAttemptNumber: Int = 0
    private var isSmartFailoverActive: Boolean = false
    private var smartPrefersStealth: Boolean = true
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
                        reason = "Network restored — finding fastest server..."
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
                    if (current.activeProtocol != null &&
                        current.activeProtocol != VpnProtocol.WIREGUARD &&
                        current.status != VpnConnectionStatus.DISCONNECTED
                    ) {
                        current
                    } else {
                        current.copy(
                            status = mapped,
                            activeProtocol = if (mapped == VpnConnectionStatus.DISCONNECTED) null else VpnProtocol.WIREGUARD,
                            activeServerName = if (mapped == VpnConnectionStatus.DISCONNECTED) null else current.activeServerName,
                            activeStealthServer = null,
                            activeFreeServer = null,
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
            shouldStayConnected && !userCancelled && !smartPrefersStealth
        }

        FamilyXrayVpnService.onStateCallback = { status, serverName, errorMessage, isUserOrRevoke ->
            scope.launch {
                handleXrayState(status, serverName, errorMessage, isUserOrRevoke)
            }
        }
        FamilyXrayVpnService.shouldKeepAliveForReconnect = {
            shouldStayConnected && !userCancelled && smartPrefersStealth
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
     * Smart Auto (Myanmar DPI-Resistant):
     * 1. Probes Stealth VLESS + REALITY servers (private links first, then auto-updated REALITY relays)
     *    using real Xray-core end-to-end HTTPS-204 verification.
     * 2. Automatically falls back to OpenVPN (VPN Gate) only if no Stealth nodes are reachable.
     * 3. Automatically switches servers in the background if a relay drops or Wi-Fi/4G changes.
     */
    fun connectSmartAuto(
        stealthServers: List<VlessServer>? = null,
        openVpnServers: List<FreeVpnServer>? = null,
    ) {
        cancelActiveJobs()
        userCancelled = false
        shouldStayConnected = true
        waitingForInternet = false
        isSmartFailoverActive = true
        smartPrefersStealth = true
        consecutiveBackgroundDrops = 0
        stealthFailoverQueue.clear()
        openVpnFailoverQueue.clear()
        currentStealthAttempt = null
        currentOpenVpnAttempt = null
        currentAttemptNumber = 0
        registerPhysicalNetworkMonitor()

        smartProbeJob = scope.launch {
            stopWireGuardIfNeeded()
            stopOpenVpnIfRunning()
            if (userCancelled) return@launch

            val stealthPool = if (!stealthServers.isNullOrEmpty()) {
                stealthServers
            } else {
                vlessRepository.getAllStealthCandidates()
            }

            if (stealthPool.isNotEmpty()) {
                val startedStealth = runStealthProbeAndConnect(
                    pool = stealthPool,
                    isBackgroundRecovery = false,
                    initialDetail = "Testing Myanmar Stealth (REALITY) servers..."
                )
                if (startedStealth || userCancelled) return@launch
            }

            // Fallback to OpenVPN VPN Gate if zero Stealth nodes passed live probe
            smartPrefersStealth = false
            stopXrayIfRunning()
            val ovpnPool = if (!openVpnServers.isNullOrEmpty()) {
                openVpnServers
            } else {
                vpnGateRepository.getAvailableServers()
            }

            if (ovpnPool.isEmpty()) {
                shouldStayConnected = false
                isSmartFailoverActive = false
                unregisterPhysicalNetworkMonitor()
                _state.value = VpnTunnelState(
                    status = VpnConnectionStatus.DISCONNECTED,
                    errorMessage = "No reachable servers found. Tap Refresh or paste a private vless:// link."
                )
                return@launch
            }

            runOpenVpnProbeAndConnect(
                pool = ovpnPool,
                isBackgroundRecovery = false,
                initialDetail = "Trying backup OpenVPN servers..."
            )
        }
    }

    fun connectStealthServer(server: VlessServer) {
        scope.launch {
            cancelActiveJobs()
            userCancelled = false
            shouldStayConnected = true
            waitingForInternet = false
            isSmartFailoverActive = false
            smartPrefersStealth = true
            consecutiveBackgroundDrops = 0
            stealthFailoverQueue.clear()
            openVpnFailoverQueue.clear()
            currentOpenVpnAttempt = null
            currentStealthAttempt = server
            currentAttemptNumber = 1
            registerPhysicalNetworkMonitor()

            stopWireGuardIfNeeded()
            stopOpenVpnIfRunning()

            startStealthAttempt(
                server = server,
                isAuto = false,
                isReconnecting = false,
                timeoutMillis = STEALTH_CONNECT_TIMEOUT_MILLIS,
                detail = "Connecting to ${server.displayName}..."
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
            smartPrefersStealth = false
            consecutiveBackgroundDrops = 0
            stealthFailoverQueue.clear()
            openVpnFailoverQueue.clear()
            currentStealthAttempt = null
            currentOpenVpnAttempt = server
            currentAttemptNumber = 1
            registerPhysicalNetworkMonitor()

            stopWireGuardIfNeeded()
            stopXrayIfRunning()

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
            stealthFailoverQueue.clear()
            openVpnFailoverQueue.clear()
            currentStealthAttempt = null
            currentOpenVpnAttempt = null
            unregisterPhysicalNetworkMonitor()

            stopXrayIfRunning()
            stopOpenVpnIfRunning()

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
            stealthFailoverQueue.clear()
            openVpnFailoverQueue.clear()
            currentStealthAttempt = null
            currentOpenVpnAttempt = null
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
                    VpnProtocol.VLESS_REALITY -> FamilyXrayVpnService.stop()
                    VpnProtocol.OPENVPN -> FamilyOpenVpnService.stop()
                    VpnProtocol.WIREGUARD -> stopWireGuardIfNeeded()
                    null -> {
                        stopWireGuardIfNeeded()
                        FamilyXrayVpnService.stop()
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

    // =========================================================================
    // Stealth VLESS + REALITY Smart Probe & Failover
    // =========================================================================

    private suspend fun runStealthProbeAndConnect(
        pool: List<VlessServer>,
        isBackgroundRecovery: Boolean,
        initialDetail: String,
    ): Boolean {
        if (userCancelled) return false

        _state.value = VpnTunnelState(
            status = VpnConnectionStatus.CONNECTING,
            activeProtocol = VpnProtocol.VLESS_REALITY,
            isAutoSelected = true,
            isReconnecting = isBackgroundRecovery,
            statusDetail = initialDetail,
            errorMessage = null
        )
        FamilyXrayVpnService.updateStatusNotification(initialDetail)

        var probeResult = vlessRepository.probeAndRankReachable(
            servers = pool,
            recentlyFailedIds = recentlyFailedStealthIds,
            desiredVerifiedCount = MAX_SMART_FAILOVER_ATTEMPTS
        )

        if (userCancelled) return false

        // If seed/cached pool had 0 working nodes, try fetching a fresh live list from CDN mirrors
        if (probeResult.verifiedServers.isEmpty()) {
            _state.update { it.copy(statusDetail = "Fetching fresh Stealth servers...") }
            val fresh = runCatching { vlessRepository.fetchLiveFreeServers() }.getOrNull()
            if (userCancelled) return false
            if (!fresh.isNullOrEmpty()) {
                probeResult = vlessRepository.probeAndRankReachable(
                    servers = vlessRepository.getAllStealthCandidates(),
                    recentlyFailedIds = recentlyFailedStealthIds,
                    desiredVerifiedCount = MAX_SMART_FAILOVER_ATTEMPTS
                )
            }
        }

        if (userCancelled) return false

        if (probeResult.measuredDelays.isNotEmpty()) {
            vlessRepository.applyMeasuredDelays(probeResult.measuredDelays)
        }

        val topCandidates = probeResult.verifiedServers.take(MAX_SMART_FAILOVER_ATTEMPTS)
        if (topCandidates.isEmpty()) {
            return false
        }

        isSmartFailoverActive = true
        smartPrefersStealth = true
        currentAttemptNumber = 0
        stealthFailoverQueue = topCandidates.toMutableList()
        launchNextStealthCandidate(isBackgroundRecovery)
        return true
    }

    private fun launchNextStealthCandidate(isBackgroundRecovery: Boolean) {
        if (userCancelled) return
        val next = stealthFailoverQueue.removeFirstOrNull()
        if (next == null) {
            if (shouldStayConnected && !userCancelled) {
                scheduleBackgroundRecoveryRetry("Switching to fresh Stealth server...")
            } else {
                shouldStayConnected = false
                isSmartFailoverActive = false
                unregisterPhysicalNetworkMonitor()
                FamilyXrayVpnService.stop()
                _state.value = VpnTunnelState(
                    status = VpnConnectionStatus.DISCONNECTED,
                    errorMessage = "Could not connect to Stealth servers. Tap Refresh or paste a private vless:// link."
                )
            }
            return
        }

        currentAttemptNumber++
        currentStealthAttempt = next
        val pingSuffix = next.measuredDelayMs?.let { " (${it} ms)" }.orEmpty()
        val detail = when {
            isBackgroundRecovery -> "Reconnecting • ${next.displayName}$pingSuffix"
            currentAttemptNumber == 1 -> "Connecting • ${next.displayName}$pingSuffix"
            else -> "Trying #${currentAttemptNumber} • ${next.displayName}$pingSuffix"
        }
        startStealthAttempt(
            server = next,
            isAuto = true,
            isReconnecting = isBackgroundRecovery,
            timeoutMillis = STEALTH_CONNECT_TIMEOUT_MILLIS,
            detail = detail
        )
    }

    private fun startStealthAttempt(
        server: VlessServer,
        isAuto: Boolean,
        isReconnecting: Boolean,
        timeoutMillis: Long,
        detail: String,
    ) {
        connectTimeoutJob?.cancel()
        _state.value = VpnTunnelState(
            status = VpnConnectionStatus.CONNECTING,
            activeProtocol = VpnProtocol.VLESS_REALITY,
            activeServerName = server.displayName,
            activeStealthServer = server,
            isAutoSelected = isAuto,
            isReconnecting = isReconnecting,
            statusDetail = detail,
            connectedSinceMillis = null,
            errorMessage = null
        )

        val tunnelJson = VlessConfigParser.buildTunnelJson(server)
        FamilyXrayVpnService.startOrSwitch(
            context = appContext,
            serverName = server.displayName,
            configJson = tunnelJson
        )
        startStealthWatchdog(server, timeoutMillis, isReconnecting)
    }

    private fun startStealthWatchdog(
        server: VlessServer,
        timeoutMillis: Long,
        isBackgroundRecovery: Boolean,
    ) {
        connectTimeoutJob?.cancel()
        connectTimeoutJob = scope.launch {
            delay(timeoutMillis)
            val current = _state.value
            if (current.activeProtocol == VpnProtocol.VLESS_REALITY &&
                current.status == VpnConnectionStatus.CONNECTING &&
                currentStealthAttempt?.id == server.id
            ) {
                recordFailedStealth(server.id)
                if (isSmartFailoverActive && stealthFailoverQueue.isNotEmpty() && !userCancelled) {
                    launchNextStealthCandidate(isBackgroundRecovery)
                } else if (shouldStayConnected && !userCancelled) {
                    scheduleBackgroundRecoveryRetry("Stealth server slow — trying another...")
                } else {
                    shouldStayConnected = false
                    isSmartFailoverActive = false
                    unregisterPhysicalNetworkMonitor()
                    FamilyXrayVpnService.stop()
                    _state.value = VpnTunnelState(
                        status = VpnConnectionStatus.DISCONNECTED,
                        errorMessage = "${server.displayName} timed out. Try Smart Auto."
                    )
                }
            }
        }
    }

    private fun handleXrayState(
        status: VpnConnectionStatus,
        serverName: String?,
        errorMessage: String?,
        isUserOrRevoke: Boolean,
    ) {
        val current = _state.value
        if (current.activeProtocol != null &&
            current.activeProtocol != VpnProtocol.VLESS_REALITY &&
            status == VpnConnectionStatus.DISCONNECTED
        ) {
            return
        }

        when (status) {
            VpnConnectionStatus.CONNECTED -> {
                connectTimeoutJob?.cancel()
                backgroundReconnectJob?.cancel()
                waitingForInternet = false
                consecutiveBackgroundDrops = 0
                val activeServer = currentStealthAttempt ?: current.activeStealthServer
                _state.value = VpnTunnelState(
                    status = VpnConnectionStatus.CONNECTED,
                    activeProtocol = VpnProtocol.VLESS_REALITY,
                    activeServerName = serverName ?: activeServer?.displayName ?: current.activeServerName,
                    activeStealthServer = activeServer,
                    isAutoSelected = current.isAutoSelected,
                    isReconnecting = false,
                    statusDetail = null,
                    connectedSinceMillis = current.connectedSinceMillis ?: System.currentTimeMillis(),
                    errorMessage = null
                )
                schedulePostConnectLiveRefresh()
            }

            VpnConnectionStatus.CONNECTING -> {
                if (userCancelled) return
                _state.update {
                    it.copy(
                        status = VpnConnectionStatus.CONNECTING,
                        activeProtocol = VpnProtocol.VLESS_REALITY,
                        activeServerName = serverName ?: it.activeServerName,
                        errorMessage = null
                    )
                }
            }

            VpnConnectionStatus.DISCONNECTING -> {
                _state.update {
                    it.copy(status = VpnConnectionStatus.DISCONNECTING, isReconnecting = false)
                }
            }

            VpnConnectionStatus.DISCONNECTED -> {
                connectTimeoutJob?.cancel()

                if (isUserOrRevoke || userCancelled || !shouldStayConnected) {
                    shouldStayConnected = false
                    isSmartFailoverActive = false
                    waitingForInternet = false
                    unregisterPhysicalNetworkMonitor()
                    _state.value = VpnTunnelState(
                        status = VpnConnectionStatus.DISCONNECTED,
                        errorMessage = errorMessage
                    )
                    return
                }

                val dropped = currentStealthAttempt ?: current.activeStealthServer
                if (dropped != null) {
                    recordFailedStealth(dropped.id)
                }

                if (isSmartFailoverActive && stealthFailoverQueue.isNotEmpty()) {
                    Log.w(TAG, "Stealth candidate failed (${dropped?.name}) — advancing failover")
                    launchNextStealthCandidate(isBackgroundRecovery = current.isReconnecting)
                    return
                }

                scheduleBackgroundRecoveryRetry("Stealth server dropped — switching automatically...")
            }
        }
    }

    // =========================================================================
    // OpenVPN (VPN Gate) Probe & Failover
    // =========================================================================

    private suspend fun runOpenVpnProbeAndConnect(
        pool: List<FreeVpnServer>,
        isBackgroundRecovery: Boolean,
        initialDetail: String,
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
            recentlyFailedIds = recentlyFailedOpenVpnIds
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
                    errorMessage = "No reachable servers found. Tap Refresh or paste a private vless:// link."
                )
            }
            return
        }

        isSmartFailoverActive = true
        currentAttemptNumber = 0
        openVpnFailoverQueue = topCandidates.toMutableList()
        launchNextOpenVpnCandidate(isBackgroundRecovery)
    }

    private fun launchNextOpenVpnCandidate(isBackgroundRecovery: Boolean) {
        if (userCancelled) return
        val next = openVpnFailoverQueue.removeFirstOrNull()
        if (next == null) {
            if (shouldStayConnected && !userCancelled) {
                scheduleBackgroundRecoveryRetry("Trying fresh servers automatically...")
            } else {
                shouldStayConnected = false
                isSmartFailoverActive = false
                unregisterPhysicalNetworkMonitor()
                FamilyOpenVpnService.stop()
                _state.value = VpnTunnelState(
                    status = VpnConnectionStatus.DISCONNECTED,
                    errorMessage = "Servers blocked on this network. Use Stealth (VLESS+REALITY) instead."
                )
            }
            return
        }

        currentAttemptNumber++
        currentOpenVpnAttempt = next
        val pingSuffix = next.effectivePingMs?.let { " (${it} ms)" }.orEmpty()
        val detail = when {
            isBackgroundRecovery -> "Reconnecting • ${next.flagEmoji} ${next.countryLong}$pingSuffix"
            currentAttemptNumber == 1 -> "Connecting • ${next.flagEmoji} ${next.countryLong}$pingSuffix"
            else -> "Trying #${currentAttemptNumber} • ${next.flagEmoji} ${next.countryLong}$pingSuffix"
        }

        startOpenVpnAttempt(
            server = next,
            isAuto = true,
            isReconnecting = isBackgroundRecovery,
            timeoutMillis = SMART_CONNECT_TIMEOUT_MILLIS,
            detail = detail
        )
    }

    private fun startOpenVpnAttempt(
        server: FreeVpnServer,
        isAuto: Boolean,
        isReconnecting: Boolean,
        timeoutMillis: Long,
        detail: String,
    ) {
        connectTimeoutJob?.cancel()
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

        FamilyOpenVpnService.startOrSwitch(
            context = appContext,
            serverName = server.displayName,
            ovpnConfig = server.ovpnConfig
        )
        startOpenVpnWatchdog(server, timeoutMillis, isReconnecting)
    }

    private fun handleOpenVpnState(
        status: VpnConnectionStatus,
        serverName: String?,
        errorMessage: String?,
        isUserOrRevoke: Boolean,
    ) {
        val current = _state.value
        if (current.activeProtocol != null &&
            current.activeProtocol != VpnProtocol.OPENVPN &&
            status == VpnConnectionStatus.DISCONNECTED
        ) {
            return
        }

        when (status) {
            VpnConnectionStatus.CONNECTED -> {
                connectTimeoutJob?.cancel()
                backgroundReconnectJob?.cancel()
                waitingForInternet = false
                consecutiveBackgroundDrops = 0
                val activeServer = currentOpenVpnAttempt ?: current.activeFreeServer
                _state.value = VpnTunnelState(
                    status = VpnConnectionStatus.CONNECTED,
                    activeProtocol = VpnProtocol.OPENVPN,
                    activeServerName = serverName ?: activeServer?.displayName ?: current.activeServerName,
                    activeFreeServer = activeServer,
                    isAutoSelected = current.isAutoSelected,
                    isReconnecting = false,
                    statusDetail = null,
                    connectedSinceMillis = current.connectedSinceMillis ?: System.currentTimeMillis(),
                    errorMessage = null
                )
                schedulePostConnectLiveRefresh()
            }

            VpnConnectionStatus.CONNECTING -> {
                if (userCancelled) return
                _state.update {
                    it.copy(
                        status = VpnConnectionStatus.CONNECTING,
                        activeProtocol = VpnProtocol.OPENVPN,
                        activeServerName = serverName ?: it.activeServerName,
                        errorMessage = null
                    )
                }
            }

            VpnConnectionStatus.DISCONNECTING -> {
                _state.update {
                    it.copy(status = VpnConnectionStatus.DISCONNECTING, isReconnecting = false)
                }
            }

            VpnConnectionStatus.DISCONNECTED -> {
                connectTimeoutJob?.cancel()

                if (isUserOrRevoke || userCancelled || !shouldStayConnected) {
                    shouldStayConnected = false
                    isSmartFailoverActive = false
                    waitingForInternet = false
                    unregisterPhysicalNetworkMonitor()
                    _state.value = VpnTunnelState(
                        status = VpnConnectionStatus.DISCONNECTED,
                        errorMessage = errorMessage
                    )
                    return
                }

                val droppedServer = currentOpenVpnAttempt ?: current.activeFreeServer
                if (droppedServer != null) {
                    recordFailedOpenVpn(droppedServer.id)
                }

                if (isSmartFailoverActive && openVpnFailoverQueue.isNotEmpty()) {
                    launchNextOpenVpnCandidate(isBackgroundRecovery = current.isReconnecting)
                    return
                }

                scheduleBackgroundRecoveryRetry("Connection dropped — finding fastest server...")
            }
        }
    }

    private fun startOpenVpnWatchdog(
        server: FreeVpnServer,
        timeoutMillis: Long,
        isBackgroundRecovery: Boolean,
    ) {
        connectTimeoutJob?.cancel()
        connectTimeoutJob = scope.launch {
            delay(timeoutMillis)
            val current = _state.value
            if (current.activeProtocol == VpnProtocol.OPENVPN &&
                current.status == VpnConnectionStatus.CONNECTING &&
                currentOpenVpnAttempt?.id == server.id
            ) {
                recordFailedOpenVpn(server.id)
                if (isSmartFailoverActive && openVpnFailoverQueue.isNotEmpty() && !userCancelled) {
                    launchNextOpenVpnCandidate(isBackgroundRecovery)
                } else if (shouldStayConnected && !userCancelled) {
                    scheduleBackgroundRecoveryRetry("Server slow — switching automatically...")
                } else {
                    shouldStayConnected = false
                    isSmartFailoverActive = false
                    unregisterPhysicalNetworkMonitor()
                    FamilyOpenVpnService.stop()
                    _state.value = VpnTunnelState(
                        status = VpnConnectionStatus.DISCONNECTED,
                        errorMessage = "${server.countryLong} (${server.hostName}) timed out. Try Smart Auto."
                    )
                }
            }
        }
    }

    // =========================================================================
    // Background Auto-Recovery & Post-Connect Live Refresh
    // =========================================================================

    private fun scheduleBackgroundRecoveryRetry(reason: String) {
        if (userCancelled || !shouldStayConnected) return

        if (!hasPhysicalInternet()) {
            waitingForInternet = true
            val waitMsg = "Waiting for internet connection..."
            if (smartPrefersStealth) {
                FamilyXrayVpnService.updateStatusNotification(waitMsg)
            } else {
                FamilyOpenVpnService.updateStatusNotification(waitMsg)
            }
            _state.value = VpnTunnelState(
                status = VpnConnectionStatus.CONNECTING,
                activeProtocol = if (smartPrefersStealth) VpnProtocol.VLESS_REALITY else VpnProtocol.OPENVPN,
                isAutoSelected = true,
                isReconnecting = true,
                statusDetail = waitMsg,
                errorMessage = null
            )
            return
        }

        consecutiveBackgroundDrops++
        val delayMs = when (consecutiveBackgroundDrops) {
            1 -> 1_500L
            2 -> 3_000L
            3 -> 5_000L
            else -> 10_000L
        }
        triggerBackgroundSmartRecovery(delayMs = delayMs, reason = reason)
    }

    private fun triggerBackgroundSmartRecovery(delayMs: Long, reason: String) {
        backgroundReconnectJob?.cancel()
        connectTimeoutJob?.cancel()

        val activeProto = if (smartPrefersStealth) VpnProtocol.VLESS_REALITY else VpnProtocol.OPENVPN
        _state.value = VpnTunnelState(
            status = VpnConnectionStatus.CONNECTING,
            activeProtocol = activeProto,
            isAutoSelected = true,
            isReconnecting = true,
            statusDetail = reason,
            errorMessage = null
        )
        if (smartPrefersStealth) {
            FamilyXrayVpnService.updateStatusNotification(reason)
        } else {
            FamilyOpenVpnService.updateStatusNotification(reason)
        }

        backgroundReconnectJob = scope.launch {
            delay(delayMs)
            if (userCancelled || !shouldStayConnected) return@launch

            if (!hasPhysicalInternet()) {
                waitingForInternet = true
                val waitMsg = "Waiting for internet connection..."
                if (smartPrefersStealth) {
                    FamilyXrayVpnService.updateStatusNotification(waitMsg)
                } else {
                    FamilyOpenVpnService.updateStatusNotification(waitMsg)
                }
                _state.update { it.copy(statusDetail = waitMsg) }
                return@launch
            }

            if (smartPrefersStealth) {
                val stealthPool = vlessRepository.getAllStealthCandidates()
                if (stealthPool.isNotEmpty() && recentlyFailedStealthIds.size >= (stealthPool.size / 2).coerceAtLeast(10)) {
                    recentlyFailedStealthIds.clear()
                }
                val ok = runStealthProbeAndConnect(
                    pool = stealthPool,
                    isBackgroundRecovery = true,
                    initialDetail = "Finding fastest Stealth server..."
                )
                if (!ok && shouldStayConnected && !userCancelled) {
                    scheduleBackgroundRecoveryRetry("Retrying Stealth servers soon...")
                }
            } else {
                val pool = vpnGateRepository.getAvailableServers()
                if (pool.isNotEmpty() && recentlyFailedOpenVpnIds.size >= (pool.size / 2).coerceAtLeast(10)) {
                    recentlyFailedOpenVpnIds.clear()
                }
                runOpenVpnProbeAndConnect(
                    pool = pool,
                    isBackgroundRecovery = true,
                    initialDetail = "Finding fastest reliable server..."
                )
            }
        }
    }

    private fun schedulePostConnectLiveRefresh() {
        postConnectRefreshJob?.cancel()
        postConnectRefreshJob = scope.launch {
            delay(2_500L)
            if (_state.value.status != VpnConnectionStatus.CONNECTED) return@launch

            if (vlessRepository.isCacheStale(vlessRepository.updatedAtMillis.value)) {
                runCatching {
                    val refreshed = vlessRepository.fetchLiveFreeServers()
                    Log.i(TAG, "Post-connect Stealth refresh succeeded: ${refreshed.size} REALITY servers cached")
                }
            }
            if (vpnGateRepository.isCacheStale(vpnGateRepository.updatedAtMillis.value)) {
                runCatching {
                    val refreshed = vpnGateRepository.fetchLiveServers()
                    Log.i(TAG, "Post-connect VPN Gate refresh succeeded: ${refreshed.servers.size} servers cached")
                }
            }
        }
    }

    private suspend fun stopWireGuardIfNeeded() {
        val currentWgState = withContext(Dispatchers.IO) {
            runCatching { wireGuardBackend.getState(wireGuardTunnel) }
                .getOrDefault(Tunnel.State.DOWN)
        }
        if (currentWgState == Tunnel.State.UP) {
            withContext(Dispatchers.IO) {
                wireGuardBackend.setState(wireGuardTunnel, Tunnel.State.DOWN, null)
            }
        }
    }

    private suspend fun stopOpenVpnIfRunning() {
        if (_state.value.activeProtocol == VpnProtocol.OPENVPN &&
            _state.value.status != VpnConnectionStatus.DISCONNECTED
        ) {
            FamilyOpenVpnService.stop()
            delay(250L)
        }
    }

    private suspend fun stopXrayIfRunning() {
        if (_state.value.activeProtocol == VpnProtocol.VLESS_REALITY &&
            _state.value.status != VpnConnectionStatus.DISCONNECTED
        ) {
            FamilyXrayVpnService.stop()
            delay(250L)
        }
    }

    private fun recordFailedStealth(serverId: String) {
        recentlyFailedStealthIds.add(serverId)
        if (recentlyFailedStealthIds.size > 40) {
            recentlyFailedStealthIds.firstOrNull()?.let { recentlyFailedStealthIds.remove(it) }
        }
    }

    private fun recordFailedOpenVpn(serverId: String) {
        recentlyFailedOpenVpnIds.add(serverId)
        if (recentlyFailedOpenVpnIds.size > 30) {
            recentlyFailedOpenVpnIds.firstOrNull()?.let { recentlyFailedOpenVpnIds.remove(it) }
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

    companion object {
        private const val TAG = "VpnTunnelController"
        private const val MAX_SMART_FAILOVER_ATTEMPTS = 4
        private const val STEALTH_CONNECT_TIMEOUT_MILLIS = 14_000L
        private const val SMART_CONNECT_TIMEOUT_MILLIS = 15_000L
        private const val MANUAL_CONNECT_TIMEOUT_MILLIS = 22_000L
    }
}
