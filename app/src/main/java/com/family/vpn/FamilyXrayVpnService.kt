package com.family.vpn

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import libv2ray.CoreCallbackHandler
import libv2ray.CoreController
import libv2ray.Libv2ray
import java.util.concurrent.atomic.AtomicLong

/**
 * Android VpnService powered by Xray-core (libv2ray) native TUN stack.
 * Supports VLESS + REALITY + XTLS-Vision and Trojan to bypass aggressive ISP DPI.
 */
class FamilyXrayVpnService : VpnService() {

    private val sessionLock = Any()
    private val sessionCounter = AtomicLong(0L)
    private var activeController: CoreController? = null
    private var activeTunInterface: ParcelFileDescriptor? = null
    private var activeHealthThread: Thread? = null

    override fun onCreate() {
        super.onCreate()
        activeServiceInstance = this
        runCatching {
            Libv2ray.initCoreEnv(filesDir.absolutePath, "")
        }.onFailure {
            Log.e(TAG, "Failed to init Xray core env", it)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                val serverName = intent.getStringExtra(EXTRA_SERVER_NAME) ?: "Stealth Server"
                val configJson = intent.getStringExtra(EXTRA_CONFIG_JSON).orEmpty()

                startForegroundNotification("Connecting to $serverName...")

                if (configJson.isBlank()) {
                    onStateCallback?.invoke(
                        VpnConnectionStatus.DISCONNECTED,
                        null,
                        "Empty Stealth configuration.",
                        false
                    )
                    stopForegroundAndSelf()
                    return START_NOT_STICKY
                }

                startTunnel(serverName, configJson)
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
        Log.w(TAG, "Xray VPN permission revoked by system")
        stopTunnel(notifyDisconnected = true, isUserOrRevoke = true)
        super.onRevoke()
    }

    override fun onDestroy() {
        if (activeServiceInstance === this) {
            activeServiceInstance = null
        }
        stopActiveSessionOnly()
        super.onDestroy()
    }

    internal fun startTunnelInPlace(serverName: String, configJson: String) {
        updateNotification("Connecting to $serverName...")
        startTunnel(serverName, configJson)
    }

    internal fun updateNotificationText(statusText: String) {
        updateNotification(statusText)
    }

    private fun startTunnel(serverName: String, configJson: String) {
        stopActiveSessionOnly()

        val sessionId = sessionCounter.incrementAndGet()
        onStateCallback?.invoke(VpnConnectionStatus.CONNECTING, serverName, null, false)

        val worker = Thread({
            var tunPfd: ParcelFileDescriptor? = null
            var controller: CoreController? = null
            try {
                Libv2ray.initCoreEnv(filesDir.absolutePath, "")

                val builder = Builder()
                    .setSession("Family VPN")
                    .setMtu(1500)
                    .addAddress("10.10.14.1", 30)
                    .addRoute("0.0.0.0", 0)
                    .addDnsServer("1.1.1.1")
                    .addDnsServer("8.8.8.8")

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    builder.setMetered(false)
                }

                // Exclude FamilyVPN itself so Xray's outbound connections bypass TUN with zero loop
                runCatching { builder.addDisallowedApplication(packageName) }

                tunPfd = builder.establish()
                    ?: throw IllegalStateException("Android did not grant VPN TUN interface.")

                if (sessionCounter.get() != sessionId) {
                    runCatching { tunPfd.close() }
                    return@Thread
                }

                val callback = object : CoreCallbackHandler {
                    override fun startup(): Long = 0L
                    override fun shutdown(): Long = 0L
                    override fun onEmitStatus(code: Long, msg: String?): Long {
                        Log.d(TAG, "xray status ($code): $msg")
                        return 0L
                    }
                }

                controller = Libv2ray.newCoreController(callback)

                synchronized(sessionLock) {
                    if (sessionCounter.get() != sessionId) {
                        runCatching { tunPfd.close() }
                        return@Thread
                    }
                    activeTunInterface = tunPfd
                    activeController = controller
                }

                Log.i(TAG, "Starting Xray-core session #$sessionId -> $serverName (tunFd=${tunPfd.fd})")
                controller.startLoop(configJson, tunPfd.fd)

                if (sessionCounter.get() != sessionId) return@Thread

                // Verify the tunnel genuinely reaches the internet before marking CONNECTED
                val verifiedDelay = runCatching {
                    controller.measureDelay(HEALTH_CHECK_URL)
                }.getOrElse { -1L }

                if (sessionCounter.get() != sessionId) return@Thread

                if (verifiedDelay <= 0L) {
                    Log.w(TAG, "Xray session #$sessionId started but failed live internet check")
                    stopActiveSessionOnly()
                    onStateCallback?.invoke(
                        VpnConnectionStatus.DISCONNECTED,
                        null,
                        "Stealth server $serverName could not reach the internet.",
                        false
                    )
                    finishSessionOrKeepAlive()
                    return@Thread
                }

                Log.i(TAG, "Xray session #$sessionId CONNECTED -> $serverName (${verifiedDelay}ms)")
                updateNotification("Connected • $serverName")
                onStateCallback?.invoke(VpnConnectionStatus.CONNECTED, serverName, null, false)

                // Lightweight background health monitor to trigger automatic failover if a relay dies
                startHealthMonitor(sessionId, serverName, controller)
            } catch (t: Throwable) {
                Log.e(TAG, "Xray session #$sessionId failed: ${t.message}", t)
                if (sessionCounter.get() == sessionId) {
                    stopActiveSessionOnly()
                    onStateCallback?.invoke(
                        VpnConnectionStatus.DISCONNECTED,
                        null,
                        t.localizedMessage ?: "Could not connect to $serverName.",
                        false
                    )
                    finishSessionOrKeepAlive()
                } else {
                    runCatching { controller?.stopLoop() }
                    runCatching { tunPfd?.close() }
                }
            }
        }, "FamilyXray-$sessionId")

        worker.start()
    }

    private fun startHealthMonitor(
        sessionId: Long,
        serverName: String,
        controller: CoreController,
    ) {
        val monitor = Thread({
            var consecutiveFailures = 0
            while (sessionCounter.get() == sessionId) {
                try {
                    Thread.sleep(HEALTH_CHECK_INTERVAL_MS)
                } catch (_: InterruptedException) {
                    return@Thread
                }
                if (sessionCounter.get() != sessionId) return@Thread
                if (!controller.isRunning) {
                    Log.w(TAG, "Xray session #$sessionId core stopped unexpectedly")
                    break
                }

                val delayMs = runCatching { controller.measureDelay(HEALTH_CHECK_URL) }.getOrElse { -1L }
                if (sessionCounter.get() != sessionId) return@Thread

                if (delayMs > 0L) {
                    consecutiveFailures = 0
                } else {
                    consecutiveFailures++
                    Log.w(TAG, "Xray session #$sessionId health check failed ($consecutiveFailures/2)")
                    if (consecutiveFailures >= 2) {
                        break
                    }
                }
            }

            if (sessionCounter.get() == sessionId) {
                Log.w(TAG, "Xray session #$sessionId lost connectivity — requesting automatic failover")
                stopActiveSessionOnly()
                onStateCallback?.invoke(
                    VpnConnectionStatus.DISCONNECTED,
                    null,
                    "Stealth server $serverName dropped.",
                    false
                )
                finishSessionOrKeepAlive()
            }
        }, "FamilyXrayHealth-$sessionId")

        synchronized(sessionLock) {
            if (sessionCounter.get() == sessionId) {
                activeHealthThread = monitor
                monitor.start()
            }
        }
    }

    internal fun stopTunnel(notifyDisconnected: Boolean, isUserOrRevoke: Boolean) {
        sessionCounter.incrementAndGet()
        stopActiveSessionOnly()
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

    private fun finishSessionOrKeepAlive() {
        val keepAlive = shouldKeepAliveForReconnect?.invoke() == true
        if (!keepAlive) {
            stopForegroundAndSelf()
        } else {
            updateNotification("Reconnecting • Finding fastest Stealth server...")
        }
    }

    private fun stopActiveSessionOnly() {
        val oldController: CoreController?
        val oldTun: ParcelFileDescriptor?
        val oldHealth: Thread?
        synchronized(sessionLock) {
            oldController = activeController
            oldTun = activeTunInterface
            oldHealth = activeHealthThread
            activeController = null
            activeTunInterface = null
            activeHealthThread = null
        }
        runCatching { oldHealth?.interrupt() }
        runCatching { oldController?.stopLoop() }
        runCatching { oldTun?.close() }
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
            Log.e(TAG, "Failed to promote Xray VPN service to foreground", it)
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

        val stopIntent = Intent(this, FamilyXrayVpnService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPendingIntent = PendingIntent.getService(
            this,
            2,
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

    companion object {
        private const val TAG = "FamilyXrayVPN"
        private const val CHANNEL_ID = "family_vpn_channel"
        private const val NOTIFICATION_ID = 1043
        private const val HEALTH_CHECK_URL = "https://www.gstatic.com/generate_204"
        private const val HEALTH_CHECK_INTERVAL_MS = 45_000L

        const val ACTION_START = "com.family.vpn.action.START_XRAY"
        const val ACTION_STOP = "com.family.vpn.action.STOP_XRAY"
        const val EXTRA_CONFIG_JSON = "extra_xray_config_json"
        const val EXTRA_SERVER_NAME = "extra_xray_server_name"

        @Volatile
        private var activeServiceInstance: FamilyXrayVpnService? = null

        @Volatile
        var onStateCallback: ((VpnConnectionStatus, String?, String?, Boolean) -> Unit)? = null

        @Volatile
        var shouldKeepAliveForReconnect: (() -> Boolean)? = null

        fun startOrSwitch(context: Context, serverName: String, configJson: String) {
            val runningService = activeServiceInstance
            if (runningService != null) {
                runningService.startTunnelInPlace(serverName, configJson)
                return
            }

            val intent = Intent(context, FamilyXrayVpnService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_SERVER_NAME, serverName)
                putExtra(EXTRA_CONFIG_JSON, configJson)
            }
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            }.onFailure { err ->
                Log.e(TAG, "Unable to start FamilyXrayVpnService", err)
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
