package com.family.vpn

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.IpPrefix
import android.net.VpnService
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import net.openvpn.ovpn3.ClientAPI_Config
import net.openvpn.ovpn3.ClientAPI_Event
import net.openvpn.ovpn3.ClientAPI_ExternalPKICertRequest
import net.openvpn.ovpn3.ClientAPI_ExternalPKISignRequest
import net.openvpn.ovpn3.ClientAPI_LogInfo
import net.openvpn.ovpn3.ClientAPI_OpenVPNClient
import net.openvpn.ovpn3.ClientAPI_ProvideCreds
import net.openvpn.ovpn3.ClientAPI_RemoteOverride
import net.openvpn.ovpn3.ClientAPI_StringVec
import java.net.InetAddress
import java.util.concurrent.atomic.AtomicLong

class FamilyOpenVpnService : VpnService() {

    private val sessionLock = Any()
    private val sessionCounter = AtomicLong(0L)
    private var activeClient: FamilyOvpn3Client? = null
    private var activeThread: Thread? = null

    override fun onCreate() {
        super.onCreate()
        activeServiceInstance = this
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                val serverName = intent.getStringExtra(EXTRA_SERVER_NAME) ?: "Free VPN Server"
                val config = intent.getStringExtra(EXTRA_CONFIG).orEmpty()

                // Always enter foreground immediately on ACTION_START to satisfy Android O+ requirements
                startForegroundNotification("Connecting to $serverName...")

                if (config.isBlank()) {
                    onStateCallback?.invoke(
                        VpnConnectionStatus.DISCONNECTED,
                        null,
                        "Empty OpenVPN configuration.",
                        false
                    )
                    stopForegroundAndSelf()
                    return START_NOT_STICKY
                }

                startTunnel(serverName, config)
                return START_NOT_STICKY
            }

            ACTION_STOP -> {
                stopTunnel(notifyDisconnected = true, isUserOrRevoke = true)
                return START_NOT_STICKY
            }

            else -> {
                stopForegroundAndSelf()
                return START_NOT_STICKY
            }
        }
    }

    override fun onRevoke() {
        Log.w(TAG, "VPN permission revoked by system")
        stopTunnel(notifyDisconnected = true, isUserOrRevoke = true)
        super.onRevoke()
    }

    override fun onDestroy() {
        if (activeServiceInstance === this) {
            activeServiceInstance = null
        }
        stopActiveClientOnly()
        super.onDestroy()
    }

    internal fun startTunnelInPlace(serverName: String, ovpnConfig: String) {
        updateNotification("Connecting to $serverName...")
        startTunnel(serverName, ovpnConfig)
    }

    internal fun updateNotificationText(statusText: String) {
        updateNotification(statusText)
    }

    private fun startTunnel(serverName: String, ovpnConfig: String) {
        stopActiveClientOnly()

        val sessionId = sessionCounter.incrementAndGet()
        onStateCallback?.invoke(VpnConnectionStatus.CONNECTING, serverName, null, false)

        val worker = Thread({
            if (!ensureNativeLibraryLoaded()) {
                if (sessionCounter.get() == sessionId) {
                    onStateCallback?.invoke(
                        VpnConnectionStatus.DISCONNECTED,
                        null,
                        "OpenVPN native library could not be loaded on this device.",
                        true
                    )
                    stopForegroundAndSelf()
                }
                return@Thread
            }

            val client = try {
                FamilyOvpn3Client(
                    sessionId = sessionId,
                    serverName = serverName,
                    ovpnConfig = ovpnConfig
                )
            } catch (t: Throwable) {
                Log.e(TAG, "Failed to construct OpenVPN3 client", t)
                if (sessionCounter.get() == sessionId) {
                    onStateCallback?.invoke(
                        VpnConnectionStatus.DISCONNECTED,
                        null,
                        t.localizedMessage ?: "Failed to initialize OpenVPN engine.",
                        false
                    )
                    finishSessionOrKeepAlive()
                }
                return@Thread
            }

            synchronized(sessionLock) {
                if (sessionCounter.get() != sessionId) {
                    client.deleteSafely()
                    return@Thread
                }
                activeClient = client
            }

            client.runSession()
        }, "FamilyOpenVPN-$sessionId")

        synchronized(sessionLock) {
            activeThread = worker
        }
        worker.start()
    }

    internal fun stopTunnel(notifyDisconnected: Boolean, isUserOrRevoke: Boolean) {
        sessionCounter.incrementAndGet()
        stopActiveClientOnly()
        if (notifyDisconnected) {
            onStateCallback?.invoke(
                VpnConnectionStatus.DISCONNECTED,
                null,
                null,
                isUserOrRevoke
            )
        }
        stopForegroundAndSelf()
    }

    /**
     * When auto-reconnect is active in the background, keep the foreground service alive
     * across relay switchovers so Android 12+ never rejects background reconnection.
     */
    private fun finishSessionOrKeepAlive() {
        val keepAlive = shouldKeepAliveForReconnect?.invoke() == true
        if (!keepAlive) {
            stopForegroundAndSelf()
        } else {
            updateNotification("Reconnecting • Finding best server...")
        }
    }

    private fun stopActiveClientOnly() {
        val oldClient: FamilyOvpn3Client?
        synchronized(sessionLock) {
            oldClient = activeClient
            activeClient = null
            activeThread = null
        }
        oldClient?.stopSafely()
    }

    private fun stopForegroundAndSelf() {
        runCatching {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        }
        stopSelf()
    }

    private fun startForegroundNotification(statusText: String) {
        ensureNotificationChannel()
        val notification = buildNotification(statusText)
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                ServiceCompat.startForeground(
                    this,
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        }.onFailure {
            Log.e(TAG, "Failed to promote VPN service to foreground", it)
        }
    }

    private fun updateNotification(statusText: String) {
        runCatching {
            ensureNotificationChannel()
            val manager = getSystemService(NotificationManager::class.java) ?: return
            manager.notify(NOTIFICATION_ID, buildNotification(statusText))
        }
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java) ?: return
            if (manager.getNotificationChannel(CHANNEL_ID) == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    "Family VPN Connection",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Shows active VPN connection status"
                    setShowBadge(false)
                }
                manager.createNotificationChannel(channel)
            }
        }
    }

    private fun buildNotification(statusText: String): Notification {
        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPendingIntent = PendingIntent.getActivity(
            this,
            0,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(this, FamilyOpenVpnService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPendingIntent = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_vpn_notification)
            .setContentTitle("Family VPN")
            .setContentText(statusText)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(contentPendingIntent)
            .addAction(0, "Disconnect", stopPendingIntent)
            .build()
    }

    /**
     * Subclass of SWIG ClientAPI_OpenVPNClient.
     * Every SWIG director callback on ClientAPI_TunBuilderBase and ClientAPI_OpenVPNClient
     * is explicitly overridden so libovpn3 never falls back into non-explicit virtual base methods.
     */
    private inner class FamilyOvpn3Client(
        private val sessionId: Long,
        private val serverName: String,
        private val ovpnConfig: String
    ) : ClientAPI_OpenVPNClient() {

        private val nativeLifecycleLock = Any()
        private var isNativeDeleted = false
        private var isStopRequested = false

        private var tunBuilder: Builder? = null
        private var hasDns = false
        private var hasIpv4Route = false
        private var hasIpv6Route = false
        private var hasIpv6Address = false
        private var reachedConnected = false
        private var reportedFinalDisconnect = false
        private var lastErrorDetail: String? = null

        private fun isCurrentSession(): Boolean = sessionCounter.get() == sessionId

        fun stopSafely() {
            synchronized(nativeLifecycleLock) {
                isStopRequested = true
                if (!isNativeDeleted) {
                    runCatching { super.stop() }
                }
            }
        }

        fun deleteSafely() {
            synchronized(nativeLifecycleLock) {
                if (!isNativeDeleted) {
                    isNativeDeleted = true
                    runCatching { super.delete() }
                }
            }
        }

        fun runSession() {
            try {
                if (isStopRequested || !isCurrentSession()) return

                val config = ClientAPI_Config().apply {
                    content = ovpnConfig
                    guiVersion = "FamilyVPN-1.0"
                    compressionMode = "asym"
                    tunPersist = true
                    googleDnsFallback = true
                    connTimeout = 18
                    info = true
                    allowLocalLanAccess = false
                    retryOnAuthFailed = false
                    // Required by VPN Gate public servers (sha1WithRSA certs & AES-128-CBC/SHA1)
                    enableLegacyAlgorithms = true
                    enableNonPreferredDCAlgorithms = true
                    tlsCertProfileOverride = "insecure"
                    tlsVersionMinOverride = "tls_1_0"
                }

                val eval = eval_config(config)
                if (eval.error) {
                    val message = eval.message.ifBlank { "Invalid OpenVPN configuration." }
                    Log.e(TAG, "eval_config error: $message")
                    if (isCurrentSession()) {
                        reportedFinalDisconnect = true
                        onStateCallback?.invoke(
                            VpnConnectionStatus.DISCONNECTED,
                            null,
                            "Config error: $message",
                            false
                        )
                        finishSessionOrKeepAlive()
                    }
                    return
                }

                if (!eval.autologin) {
                    val creds = ClientAPI_ProvideCreds().apply {
                        username = "vpn"
                        password = "vpn"
                    }
                    val credStatus = provide_creds(creds)
                    if (credStatus.error) {
                        Log.w(TAG, "provide_creds warning: ${credStatus.message}")
                    }
                }

                if (isStopRequested || !isCurrentSession()) return

                Log.i(TAG, "Starting OpenVPN 3 session #$sessionId -> $serverName")
                val status = connect()
                Log.i(
                    TAG,
                    "OpenVPN 3 session #$sessionId ended: error=${status.error}, status=${status.status}, msg=${status.message}"
                )

                if (isCurrentSession() && !reportedFinalDisconnect) {
                    reportedFinalDisconnect = true
                    val errorMsg = when {
                        isStopRequested -> null
                        status.error && status.message.isNotBlank() -> status.message
                        !reachedConnected && !lastErrorDetail.isNullOrBlank() -> lastErrorDetail
                        !reachedConnected -> "Could not connect to $serverName."
                        else -> "Server connection dropped."
                    }
                    onStateCallback?.invoke(
                        VpnConnectionStatus.DISCONNECTED,
                        null,
                        errorMsg,
                        isStopRequested
                    )
                    finishSessionOrKeepAlive()
                }
            } catch (t: Throwable) {
                Log.e(TAG, "OpenVPN 3 exception in session #$sessionId", t)
                if (isCurrentSession() && !reportedFinalDisconnect) {
                    reportedFinalDisconnect = true
                    onStateCallback?.invoke(
                        VpnConnectionStatus.DISCONNECTED,
                        null,
                        t.localizedMessage ?: "OpenVPN connection error.",
                        false
                    )
                    finishSessionOrKeepAlive()
                }
            } finally {
                synchronized(sessionLock) {
                    if (activeClient === this) {
                        activeClient = null
                        activeThread = null
                    }
                }
                deleteSafely()
            }
        }

        // --- All ClientAPI_TunBuilderBase SWIG director overrides ---

        override fun tun_builder_new(): Boolean {
            hasDns = false
            hasIpv4Route = false
            hasIpv6Route = false
            hasIpv6Address = false
            tunBuilder = Builder().apply {
                setSession(serverName)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    setMetered(false)
                }
            }
            return true
        }

        override fun tun_builder_set_layer(layer: Int): Boolean = layer == 3

        override fun tun_builder_set_remote_address(address: String?, ipv6: Boolean): Boolean = true

        override fun tun_builder_add_address(
            address: String?,
            prefixLength: Int,
            gateway: String?,
            ipv6: Boolean,
            net30: Boolean
        ): Boolean {
            if (address.isNullOrBlank()) return false
            return runCatching {
                tunBuilder?.addAddress(address, prefixLength)
                if (ipv6) hasIpv6Address = true
                true
            }.onFailure {
                Log.w(TAG, "addAddress failed ($address/$prefixLength): ${it.message}")
            }.getOrDefault(false)
        }

        override fun tun_builder_set_route_metric_default(metric: Int): Boolean = true

        override fun tun_builder_reroute_gw(ipv4: Boolean, ipv6: Boolean, flags: Long): Boolean {
            if (ipv4 && !hasIpv4Route) {
                runCatching {
                    tunBuilder?.addRoute("0.0.0.0", 0)
                    hasIpv4Route = true
                }
            }
            if (ipv6 && hasIpv6Address && !hasIpv6Route) {
                runCatching {
                    tunBuilder?.addRoute("::", 0)
                    hasIpv6Route = true
                }
            }
            return true
        }

        override fun tun_builder_add_route(
            address: String?,
            prefixLength: Int,
            metric: Int,
            ipv6: Boolean
        ): Boolean {
            if (address.isNullOrBlank()) return true
            if (ipv6 && !hasIpv6Address) return true
            runCatching {
                tunBuilder?.addRoute(address, prefixLength)
                if (ipv6) hasIpv6Route = true else hasIpv4Route = true
            }.onFailure {
                Log.w(TAG, "addRoute failed ($address/$prefixLength): ${it.message}")
            }
            return true
        }

        override fun tun_builder_exclude_route(
            address: String?,
            prefixLength: Int,
            metric: Int,
            ipv6: Boolean
        ): Boolean {
            if (address.isNullOrBlank()) return true
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                runCatching {
                    val inet = InetAddress.getByName(address)
                    tunBuilder?.excludeRoute(IpPrefix(inet, prefixLength))
                }.onFailure {
                    Log.w(TAG, "excludeRoute failed ($address/$prefixLength): ${it.message}")
                }
            }
            return true
        }

        override fun tun_builder_add_dns_server(address: String?, ipv6: Boolean): Boolean {
            if (address.isNullOrBlank()) return true
            if (ipv6 && !hasIpv6Address) return true
            runCatching {
                tunBuilder?.addDnsServer(address)
                hasDns = true
            }.onFailure {
                Log.w(TAG, "addDnsServer failed ($address): ${it.message}")
            }
            return true
        }

        override fun tun_builder_add_search_domain(domain: String?): Boolean {
            if (!domain.isNullOrBlank()) {
                runCatching { tunBuilder?.addSearchDomain(domain) }
            }
            return true
        }

        override fun tun_builder_set_mtu(mtu: Int): Boolean {
            if (mtu > 0) {
                runCatching { tunBuilder?.setMtu(mtu) }
            }
            return true
        }

        override fun tun_builder_set_session_name(name: String?): Boolean {
            tunBuilder?.setSession(serverName)
            return true
        }

        override fun tun_builder_add_proxy_bypass(bypassHost: String?): Boolean = true

        override fun tun_builder_set_proxy_auto_config_url(url: String?): Boolean = true

        override fun tun_builder_set_proxy_http(host: String?, port: Int): Boolean = true

        override fun tun_builder_set_proxy_https(host: String?, port: Int): Boolean = true

        override fun tun_builder_add_wins_server(address: String?): Boolean = true

        override fun tun_builder_set_allow_family(af: Int, allow: Boolean): Boolean = true

        override fun tun_builder_set_adapter_domain_suffix(name: String?): Boolean = true

        override fun tun_builder_establish(): Int {
            val builder = tunBuilder ?: return -1
            if (!hasDns) {
                runCatching { builder.addDnsServer("1.1.1.1") }
                runCatching { builder.addDnsServer("8.8.8.8") }
            }
            if (!hasIpv4Route && !hasIpv6Route) {
                runCatching { builder.addRoute("0.0.0.0", 0) }
            }
            val pfd = runCatching { builder.establish() }
                .onFailure { Log.e(TAG, "VpnService.Builder.establish() failed", it) }
                .getOrNull()
            if (pfd == null) {
                lastErrorDetail = "VPN permission was revoked. Tap Connect to grant permission."
                return -1
            }
            val fd = pfd.detachFd()
            Log.i(TAG, "TUN established (fd=$fd)")
            return fd
        }

        override fun tun_builder_persist(): Boolean = true

        override fun tun_builder_get_local_networks(ipv6: Boolean): ClientAPI_StringVec {
            return ClientAPI_StringVec()
        }

        override fun tun_builder_establish_lite() {
            // No-op on Android
        }

        override fun tun_builder_teardown(disconnect: Boolean) {
            Log.i(TAG, "TUN teardown (disconnect=$disconnect)")
        }

        // --- All ClientAPI_OpenVPNClient SWIG director overrides ---

        override fun socket_protect(socket: Int, remote: String?, ipv6: Boolean): Boolean {
            return protect(socket)
        }

        override fun pause_on_connection_timeout(): Boolean = false

        override fun external_pki_cert_request(req: ClientAPI_ExternalPKICertRequest?) = Unit

        override fun external_pki_sign_request(req: ClientAPI_ExternalPKISignRequest?) = Unit

        override fun remote_override_enabled(): Boolean = false

        override fun remote_override(override: ClientAPI_RemoteOverride?) = Unit

        override fun clock_tick() = Unit

        override fun event(ev: ClientAPI_Event?) {
            if (ev == null) return
            val name = ev.name.orEmpty()
            val info = ev.info.orEmpty()
            Log.d(TAG, "Event[$sessionId]: $name | info=$info | error=${ev.error} | fatal=${ev.fatal}")

            if (!isCurrentSession()) return

            if ((ev.error || ev.fatal) && info.isNotBlank()) {
                lastErrorDetail = "$name: $info"
            }

            when (name) {
                "CONNECTED" -> {
                    reachedConnected = true
                    updateNotification("Protected • $serverName")
                    onStateCallback?.invoke(VpnConnectionStatus.CONNECTED, serverName, null, false)
                }

                "RESOLVE",
                "WAIT",
                "CONNECTING",
                "GET_CONFIG",
                "ASSIGN_IP",
                "RECONNECTING" -> {
                    if (name == "RECONNECTING" && reachedConnected) {
                        updateNotification("Reconnecting to $serverName...")
                    }
                    onStateCallback?.invoke(VpnConnectionStatus.CONNECTING, serverName, null, false)
                }

                "DISCONNECTED" -> {
                    if (reportedFinalDisconnect) return
                    reportedFinalDisconnect = true
                    val err = when {
                        isStopRequested -> null
                        !reachedConnected -> lastErrorDetail ?: "Could not connect to $serverName."
                        else -> "Server connection dropped."
                    }
                    onStateCallback?.invoke(
                        VpnConnectionStatus.DISCONNECTED,
                        null,
                        err,
                        isStopRequested
                    )
                    finishSessionOrKeepAlive()
                }
            }
        }

        override fun log(info: ClientAPI_LogInfo?) {
            val msg = info?.text?.trim().orEmpty()
            if (msg.isNotEmpty()) {
                Log.d(TAG, "ovpn3: $msg")
            }
        }
    }

    companion object {
        private const val TAG = "FamilyOpenVPN"
        private const val CHANNEL_ID = "family_vpn_channel"
        private const val NOTIFICATION_ID = 1042

        const val ACTION_START = "com.family.vpn.action.START_OPENVPN"
        const val ACTION_STOP = "com.family.vpn.action.STOP_OPENVPN"
        const val EXTRA_CONFIG = "extra_ovpn_config"
        const val EXTRA_SERVER_NAME = "extra_server_name"

        @Volatile
        private var nativeLibraryLoaded = false

        @Volatile
        private var activeServiceInstance: FamilyOpenVpnService? = null

        @Volatile
        var onStateCallback: ((VpnConnectionStatus, String?, String?, Boolean) -> Unit)? = null

        @Volatile
        var shouldKeepAliveForReconnect: (() -> Boolean)? = null

        @Synchronized
        private fun ensureNativeLibraryLoaded(): Boolean {
            if (nativeLibraryLoaded) return true
            return runCatching {
                System.loadLibrary("ovpn3")
                nativeLibraryLoaded = true
                true
            }.onFailure {
                Log.e(TAG, "Failed to load native library libovpn3.so", it)
            }.getOrDefault(false)
        }

        /**
         * Starts a new OpenVPN tunnel. If the foreground service is already running
         * (e.g., during background auto-reconnect), switches tunnels in-place without
         * calling startForegroundService() from the background.
         */
        fun startOrSwitch(context: Context, serverName: String, ovpnConfig: String) {
            val runningService = activeServiceInstance
            if (runningService != null) {
                runningService.startTunnelInPlace(serverName, ovpnConfig)
                return
            }

            val intent = Intent(context, FamilyOpenVpnService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_SERVER_NAME, serverName)
                putExtra(EXTRA_CONFIG, ovpnConfig)
            }
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            }.onFailure { err ->
                Log.e(TAG, "Unable to start FamilyOpenVpnService", err)
                onStateCallback?.invoke(
                    VpnConnectionStatus.DISCONNECTED,
                    null,
                    "Open Family VPN and tap Connect to reconnect.",
                    true
                )
            }
        }

        fun updateStatusNotification(statusText: String) {
            activeServiceInstance?.updateNotificationText(statusText)
        }

        fun stop() {
            val instance = activeServiceInstance
            if (instance != null) {
                instance.stopTunnel(notifyDisconnected = true, isUserOrRevoke = true)
            } else {
                onStateCallback?.invoke(VpnConnectionStatus.DISCONNECTED, null, null, true)
            }
        }
    }
}
