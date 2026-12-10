package com.proxyapp.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Binder
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import com.proxyapp.MainActivity
import com.proxyapp.R
import com.proxyapp.data.ProxyConfig
import com.proxyapp.data.RoutingRule
import com.proxyapp.net.NetworkUtils
import com.proxyapp.net.TetheringDetector
import com.proxyapp.proxy.ProxyEngine
import com.proxyapp.util.Logger
import com.proxyapp.util.Prefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Foreground service that owns the [ProxyEngine] and keeps it alive while
 * the app is backgrounded.
 *
 * Lifecycle:
 *   - startForegroundService() with action START → enters foreground, binds
 *     a persistent notification, and starts the engine with the persisted
 *     config.
 *   - START with action STOP → stops the engine, then stops the service.
 *   - START with action UPDATE_CONFIG → reloads config from Prefs and
 *     restarts the engine if running.
 *
 * A 1-Hz ticker on a background coroutine updates the traffic counters and
 * refreshes the notification text ("SOCKS5 1.2 KB/s · HTTP 3 KB/s · 2 clients").
 */
class ProxyService : Service() {

    enum class Action { START, STOP, RESTART, UPDATE_CONFIG, AUTOSTART }

    val engine: ProxyEngine by lazy { ProxyEngine(this) }
    private val tethering by lazy { TetheringDetector(this) }
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: android.net.wifi.WifiManager.WifiLock? = null
    private var tickerJob: Job? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val binder = LocalBinder()

    inner class LocalBinder : Binder() { val service: ProxyService get() = this@ProxyService }

    override fun onBind(intent: Intent?): IBinder = binder

    // ------------------------------------------------------------------
    //  Start / stop
    // ------------------------------------------------------------------

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.getStringExtra(EXTRA_ACTION)?.let {
            runCatching { Action.valueOf(it) }.getOrNull()
        } ?: Action.START

        Logger.i(TAG, "onStartCommand: $action")

        when (action) {
            Action.START, Action.AUTOSTART -> startProxy()
            Action.STOP -> {
                stopProxy()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
            Action.RESTART -> {
                stopProxy()
                startProxy()
            }
            Action.UPDATE_CONFIG -> {
                if (engine.running) {
                    stopProxy()
                    startProxy()
                }
            }
        }
        return START_STICKY  // restart if killed
    }

    @Volatile var lastError: String? = null
        private set

    private fun startProxy() {
        val ctx = applicationContext
        val config = Prefs.loadConfig(ctx)
        val rules = Prefs.loadRules(ctx)

        // Enter foreground state immediately to satisfy Android foreground service requirement
        startForegroundCompat(buildNotification(false, config))

        try {
            engine.updateConfig(config, rules)
            engine.start()
            lastError = null
        } catch (e: Exception) {
            val msg = e.message ?: "Failed to start proxy servers"
            lastError = msg
            Logger.e(TAG, "start failed: $msg", e)
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return
        }

        // Acquire wake & wifi locks to prevent sleep & latency throttling
        if (config.wakeLockEnabled) acquireLocks()
        else releaseLocks()

        startForegroundCompat(buildNotification(engine.running, config))
        startTicker()
    }

    private fun stopProxy() {
        engine.stop()
        releaseLocks()
        stopTicker()
    }

    // ------------------------------------------------------------------
    //  Notification
    // ------------------------------------------------------------------

    private fun startForegroundCompat(notification: Notification) {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIF_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                )
            } else {
                startForeground(NOTIF_ID, notification)
            }
        }.onFailure { e ->
            Logger.w(TAG, "startForeground with type failed: ${e.message}")
            runCatching {
                startForeground(NOTIF_ID, notification)
            }.onFailure { e2 ->
                Logger.e(TAG, "startForeground fallback failed: ${e2.message}", e2)
            }
        }
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notif_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.notif_channel_desc)
            setShowBadge(false)
        }
        nm.createNotificationChannel(channel)
    }

    private fun buildNotification(running: Boolean, config: ProxyConfig): Notification {
        ensureChannel()
        val tapIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(
            this, 0, tapIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val gatewayIp = tethering.snapshot().gatewayIp.ifEmpty { "0.0.0.0" }
        val clientCount = engine.clients().size
        val upSpeed = com.proxyapp.ui.components.formatSpeed(engine.traffic.uploadSpeed)
        val downSpeed = com.proxyapp.ui.components.formatSpeed(engine.traffic.downloadSpeed)

        val title = if (running) "Rina (Running)" else "Rina (Stopped)"
        val modeStr = when (config.serverMode) {
            ProxyConfig.ServerMode.BOTH -> "HTTP:${config.httpPort} · SOCKS5:${config.socks5Port}"
            ProxyConfig.ServerMode.HTTP_ONLY -> "HTTP:${config.httpPort}"
            ProxyConfig.ServerMode.SOCKS5_ONLY -> "SOCKS5:${config.socks5Port}"
        }

        val text = if (running)
            "$gatewayIp ($modeStr) | ↑$upSpeed ↓$downSpeed | $clientCount client(s)"
        else "Tap to open Rina"

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(title)
            .setContentText(text)
            .setSmallIcon(R.drawable.ic_notification)
            .setOngoing(true)
            .setContentIntent(pi)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    /** Refresh the notification from outside the service (called by the ticker). */
    fun refreshNotification() {
        val config = Prefs.loadConfig(applicationContext)
        val n = buildNotification(engine.running, config)
        getSystemService(NotificationManager::class.java)
            .notify(NOTIF_ID, n)
    }

    /** Keep-alive refresh method that re-affirms background locks and notification status. */
    fun keepAliveRefresh() {
        if (engine.running) {
            acquireLocks()
            refreshNotification()
        }
    }

    // ------------------------------------------------------------------
    //  Wake lock
    // ------------------------------------------------------------------

    private fun acquireLocks() {
        if (wakeLock?.isHeld != true) {
            val pm = getSystemService(POWER_SERVICE) as PowerManager
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Rina::CPU").apply {
                setReferenceCounted(false)
                acquire()
            }
            Logger.i(TAG, "CPU wake lock acquired")
        }

        if (wifiLock?.isHeld != true) {
            val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as? android.net.wifi.WifiManager
            @Suppress("DEPRECATION")
            val lockMode = android.net.wifi.WifiManager.WIFI_MODE_FULL_HIGH_PERF // Max Tx Power
            wifiLock = wm?.createWifiLock(lockMode, "Rina::WiFi")?.apply {
                setReferenceCounted(false)
                acquire()
            }
            Logger.i(TAG, "Wi-Fi HIGH_PERF lock acquired (Max Tx Power)")
        }
    }

    private fun releaseLocks() {
        try { wakeLock?.release() } catch (_: Exception) {}
        try { wifiLock?.release() } catch (_: Exception) {}
        wakeLock = null
        wifiLock = null
    }

    // ------------------------------------------------------------------
    //  1-Hz ticker & Ping Monitor
    // ------------------------------------------------------------------

    @Volatile var livePingMs: Long = -1L
        private set

    private fun startTicker() {
        if (tickerJob?.isActive == true) return
        tickerJob = scope.launch {
            var consecutiveDeadPings = 0
            while (true) {
                delay(1_000)
                engine.traffic.tick()
                engine.tickClientSpeeds()
                refreshNotification()

                // Ping check & AQM Active Queue Management
                if (engine.running) {
                    val ping = NetworkUtils.measurePing()
                    livePingMs = ping

                    val config = Prefs.loadConfig(applicationContext)
                    val mode = config.pingRefreshMode

                    val targetThreshold = when (mode) {
                        ProxyConfig.PingRefreshMode.AGGRESSIVE -> 100L
                        ProxyConfig.PingRefreshMode.MILD -> 200L
                        ProxyConfig.PingRefreshMode.SOFT -> 300L
                        ProxyConfig.PingRefreshMode.OFF -> 500L
                    }

                    // Feed live ping feedback to AQM Traffic Scheduler & Adaptive Upload Shaper
                    engine.aqmScheduler.onPingTick(ping, targetThreshold)
                    engine.trafficShaper.onPingTick(ping)

                    val currentSpeed = engine.traffic.uploadSpeed + engine.traffic.downloadSpeed

                    if (mode != ProxyConfig.PingRefreshMode.OFF && ping > targetThreshold) {
                        if (currentSpeed == 0L) {
                            consecutiveDeadPings++
                            Logger.w(TAG, "Upstream dead ping: ${ping}ms ($consecutiveDeadPings/5)")
                            if (consecutiveDeadPings >= 5) {
                                Logger.e(TAG, "Upstream connection dead. Soft recalibrating network intake...")
                                recalibrateConnection()
                                consecutiveDeadPings = 0
                            }
                        } else {
                            // Traffic is actively flowing! Congestion -> AQM is throttling bulk queues
                            consecutiveDeadPings = 0
                        }
                    } else {
                        consecutiveDeadPings = 0
                    }
                }
            }
        }
    }

    private fun recalibrateConnection() {
        // Soft refresh without dropping connected clients
        NetworkUtils.resetGatewayIpCache()
        
        // Re-affirm hardware locks to awaken dormant cellular/Wi-Fi radios
        releaseLocks()
        acquireLocks()
        
        // Let the engine know to refresh any cellular routing parameters
        // We do not stop the engine. We just clear state/caches to force a fresh data intake.
        // The JVM GC and socket timeouts will reap dead streams naturally.
        
        refreshNotification()
        Logger.i(TAG, "Recalibration complete. Intake refreshed smoothly without dropping clients.")
    }

    private fun stopTicker() {
        tickerJob?.cancel()
        tickerJob = null
    }

    override fun onDestroy() {
        Logger.i(TAG, "onDestroy")
        stopProxy()
        scope.cancel()
        super.onDestroy()
    }

    // ------------------------------------------------------------------
    //  Companion
    // ------------------------------------------------------------------

    companion object {
        private const val TAG = "ProxyService"
        private const val NOTIF_ID = 1
        private const val CHANNEL_ID = "proxy_service"

        const val EXTRA_ACTION = "action"

        fun start(ctx: Context, action: Action = Action.START) {
            val intent = Intent(ctx, ProxyService::class.java).apply {
                putExtra(EXTRA_ACTION, action.name)
            }
            ctx.startForegroundService(intent)
        }

        fun stop(ctx: Context) {
            val intent = Intent(ctx, ProxyService::class.java).apply {
                putExtra(EXTRA_ACTION, Action.STOP.name)
            }
            ctx.startService(intent)
        }
    }
}
