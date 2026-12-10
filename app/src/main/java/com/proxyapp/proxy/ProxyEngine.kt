package com.proxyapp.proxy

import android.content.Context
import com.proxyapp.data.ClientInfo
import com.proxyapp.data.ProxyConfig
import com.proxyapp.data.RoutingRule
import com.proxyapp.proxy.socks5.Socks5Config
import com.proxyapp.proxy.socks5.Socks5Server
import com.proxyapp.util.Logger
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * Owns and orchestrates the HTTP and SOCKS5 proxy servers, the access-control
 * & routing engines, the auth manager, the DNS resolver, the traffic counter,
 * and the live client list.
 *
 * The UI never touches the proxy servers directly — it goes through this class
 * via the ProxyViewModel.
 */
class ProxyEngine(private val context: Context) {

    @Volatile var running: Boolean = false; private set
    @Volatile var config: ProxyConfig = ProxyConfig()
        private set
    @Volatile var rules: List<RoutingRule> = emptyList()
        private set

    val traffic = TrafficCounter()
    val aqmScheduler = AqmTrafficScheduler()
    val trafficShaper = com.proxyapp.shaper.AdaptiveTrafficShaper()
    val mobileDataNetworkManager = com.proxyapp.net.MobileDataNetworkManager(context)
    private val clientMap = ConcurrentHashMap<String, ClientInfo>()

    private var httpServer: HttpProxyServer? = null
    private var socks5Server: Socks5Server? = null
    private var routingEngine: RoutingEngine? = null
    private var accessControl: AccessControl? = null
    private var authManager: AuthManager? = null
    private var dnsResolver: DnsResolver? = null

    /**
     * Apply a new config.  If the proxy is running, it will be restarted with
     * the new settings.
     */
    fun updateConfig(newConfig: ProxyConfig, newRules: List<RoutingRule> = rules) {
        val wasRunning = running
        if (wasRunning) stopInternal(graceful = true)
        config = newConfig
        rules = newRules
        rebuildEngines()
        if (wasRunning) startInternal()
    }

    /**
     * Update only the routing rules without restarting the proxy.
     * The next connection will pick up the new rules.
     */
    fun updateRules(newRules: List<RoutingRule>) {
        rules = newRules
        routingEngine = RoutingEngine(newRules)
    }

    /** Start both proxies.  Throws on failure (e.g. port in use). */
    fun start() = startInternal()

    private fun startInternal() {
        if (running) return
        if (config.forceMobileData) {
            mobileDataNetworkManager.start()
        }
        rebuildEngines()
        try {
            val startHttp = config.serverMode == ProxyConfig.ServerMode.BOTH || config.serverMode == ProxyConfig.ServerMode.HTTP_ONLY
            val startSocks = config.serverMode == ProxyConfig.ServerMode.BOTH || config.serverMode == ProxyConfig.ServerMode.SOCKS5_ONLY

            val socketBinder = HttpProxyServer.SocketBinder { socket ->
                if (config.forceMobileData) {
                    mobileDataNetworkManager.bindSocket(socket)
                }
            }

            if (startHttp) {
                val http = HttpProxyServer(
                    port = config.httpPort,
                    authEnabled = config.authEnabled,
                    username = config.authUsername,
                    password = config.authPassword,
                    accessControl = HttpProxyServer.AccessControl { ip ->
                        accessControl?.allow(ip) ?: true
                    },
                    routingDecider = HttpProxyServer.RoutingDecider { host, port ->
                        routingEngine?.decide(host, port, defaultAction())
                            ?: defaultAction()
                    },
                    upstream = if (config.upstreamEnabled) config.upstream.toHttpUpstream() else null,
                    trafficListener = httpTrafficListener,
                    socketBinder = socketBinder,
                    aqmScheduler = aqmScheduler,
                    activeClientCountSupplier = { clientMap.size },
                    trafficShaper = trafficShaper,
                    trafficController = trafficController,
                    clientIdSupplier = { ip -> clientManager.findByIp(ip)?.id ?: ip }
                )
                http.start()
                httpServer = http
            }

            if (startSocks) {
                val socksConfig = Socks5Config().apply {
                    listenHost = "0.0.0.0"
                    listenPort = config.socks5Port
                    authEnabled = config.authEnabled
                    username = config.authUsername
                    password = config.authPassword
                    dnsResolver = dnsResolver
                    accessControl = Socks5Config.AccessControl { ip ->
                        this@ProxyEngine.accessControl?.allow(ip) ?: true
                    }
                    this.socketBinder = Socks5Config.SocketBinder { socket ->
                        if (config.forceMobileData) {
                            mobileDataNetworkManager.bindSocket(socket)
                        }
                    }
                    this.aqmScheduler = this@ProxyEngine.aqmScheduler
                    this.activeClientCountSupplier = java.util.concurrent.Callable { clientMap.size }
                    this.trafficShaper = this@ProxyEngine.trafficShaper
                    this.trafficController = this@ProxyEngine.trafficController
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.N) {
                        this.clientIdSupplier = java.util.function.Function { ip -> clientManager.findByIp(ip)?.id ?: ip }
                    }
                    routing = Socks5Config.RoutingDecision { host, port ->
                        val action = routingEngine?.decide(host, port, defaultAction())
                            ?: defaultAction()
                        when (action) {
                            RoutingRule.Action.DIRECT -> Socks5Config.Action.DIRECT
                            RoutingRule.Action.PROXY  -> Socks5Config.Action.PROXY
                            RoutingRule.Action.BLOCK  -> Socks5Config.Action.BLOCK
                        }
                    }
                    trafficListener = socks5TrafficListener
                    upstream = if (config.upstreamEnabled) config.upstream.toSocks5Upstream() else null
                    logger = socks5Logger
                }
                val socks = Socks5Server(socksConfig)
                socks.start()
                socks5Server = socks
            }

            running = true
            traffic.reset()
            trafficShaper.reset()
            Logger.i(TAG, "engine started mode=${config.serverMode}: HTTP=${if (startHttp) ":${config.httpPort}" else "off"}, SOCKS5=${if (startSocks) ":${config.socks5Port}" else "off"}")
        } catch (e: Exception) {
            Logger.e(TAG, "start failed", e)
            // Clean up any half-started state
            stopInternal(graceful = false)
            throw e
        }
    }

    /** Stop both proxies and clear client list. */
    fun stop() = stopInternal(graceful = true)

    private fun stopInternal(graceful: Boolean) {
        clientManager.markAllDisconnected()
        if (!graceful) {
            // Hard stop — don't try to be nice about it
            try { httpServer?.stop() } catch (_: Exception) {}
            try { socks5Server?.stop() } catch (_: Exception) {}
            httpServer = null
            socks5Server = null
            running = false
            clientMap.clear()
            trafficShaper.reset()
            return
        }
        try { httpServer?.stop() } catch (e: Exception) { Logger.w(TAG, "http stop: ${e.message}") }
        try { socks5Server?.stop() } catch (e: Exception) { Logger.w(TAG, "socks5 stop: ${e.message}") }
        mobileDataNetworkManager.stop()
        httpServer = null
        socks5Server = null
        running = false
        clientMap.clear()
        trafficShaper.reset()
        Logger.i(TAG, "engine stopped")
    }

    private fun rebuildEngines() {
        routingEngine = RoutingEngine(rules, config.filterMode)
        accessControl = AccessControl(config)
        authManager = AuthManager(config)
        dnsResolver = DnsResolver(config, mobileDataNetworkManager)
        trafficShaper.updateConfig(config.shaperConfig)
        dnsResolver = DnsResolver(config, mobileDataNetworkManager)
    }

    private fun defaultAction(): RoutingRule.Action =
        if (config.upstreamEnabled) RoutingRule.Action.PROXY
        else RoutingRule.Action.DIRECT

    val clientManager = com.proxyapp.client.ClientManager()
    val globalTrafficSettings = com.proxyapp.util.Prefs.loadGlobalTrafficSettings(context)
    val trafficController = com.proxyapp.traffic.TrafficController(globalTrafficSettings)

    // ------------------------------------------------------------------
    //  Traffic listeners (Java → Kotlin bridge)
    // ------------------------------------------------------------------

    private val httpTrafficListener = object : HttpProxyServer.TrafficListener {
        override fun onConnect(clientIp: String, host: String, port: Int) {
            val device = clientManager.register(clientIp)
            touchClient(clientIp) { /* mark connected */ }
            if (config.logDomains) Logger.i("HttpProxy", "${device.name} ($clientIp) -> $host:$port")
        }
        override fun onDisconnect(clientIp: String, uploaded: Long, downloaded: Long) {
            touchClient(clientIp) {
                it.uploaded.addAndGet(uploaded)
                it.downloaded.addAndGet(downloaded)
            }
            val device = clientManager.findByIp(clientIp)
            if (device != null) {
                device.uploadBytes.addAndGet(uploaded)
                device.downloadBytes.addAndGet(downloaded)
            }
        }
        override fun onBytes(clientIp: String, uploaded: Long, downloaded: Long) {
            traffic.addUploaded(uploaded)
            traffic.addDownloaded(downloaded)
            touchClient(clientIp) {
                it.uploaded.addAndGet(uploaded)
                it.downloaded.addAndGet(downloaded)
            }
            clientManager.touchActivity(clientIp)
            val device = clientManager.findByIp(clientIp)
            if (device != null) {
                device.uploadBytes.addAndGet(uploaded)
                device.downloadBytes.addAndGet(downloaded)
                if (uploaded > 0) trafficController.acquireUploadBlocking(device.id, uploaded.toInt())
                if (downloaded > 0) trafficController.acquireDownloadBlocking(device.id, downloaded.toInt())
            }
        }
    }

    private val socks5TrafficListener = object : Socks5Config.TrafficListener {
        override fun onClientConnected(clientIp: String, clientPort: Int, targetHost: String, targetPort: Int) {
            val device = clientManager.register(clientIp)
            touchClient(clientIp) { /* mark connected */ }
            if (config.logDomains)
                Logger.i("Socks5", "${device.name} ($clientIp) -> $targetHost:$targetPort")
        }
        override fun onClientDisconnected(clientIp: String, clientPort: Int, up: Long, down: Long) {
            // Already accounted via onBytes; nothing extra to do.
        }
        override fun onBytes(clientIp: String, up: Long, down: Long) {
            traffic.addUploaded(up)
            traffic.addDownloaded(down)
            touchClient(clientIp) {
                it.uploaded.addAndGet(up)
                it.downloaded.addAndGet(down)
            }
            val device = clientManager.findByIp(clientIp)
            if (device != null) {
                device.uploadBytes.addAndGet(up)
                device.downloadBytes.addAndGet(down)
                if (up > 0) trafficController.acquireUploadBlocking(device.id, up.toInt())
                if (down > 0) trafficController.acquireDownloadBlocking(device.id, down.toInt())
            }
        }
    }

    private val socks5Logger = object : Socks5Config.Logger {
        override fun d(tag: String, msg: String) = Logger.d(tag, msg)
        override fun i(tag: String, msg: String) = Logger.i(tag, msg)
        override fun w(tag: String, msg: String) = Logger.w(tag, msg)
        override fun e(tag: String, msg: String, t: Throwable) = Logger.e(tag, msg, t)
    }

    fun tickClientSpeeds() {
        clientManager.tickClientSpeeds()
        for (client in clientMap.values) {
            val upTotal = client.uploaded.get()
            val downTotal = client.downloaded.get()
            val upDelta = upTotal - client.lastTickUploaded
            val downDelta = downTotal - client.lastTickDownloaded
            client.uploadSpeed = if (upDelta > 0) upDelta else 0
            client.downloadSpeed = if (downDelta > 0) downDelta else 0
            client.lastTickUploaded = upTotal
            client.lastTickDownloaded = downTotal
        }
    }

    /** Snapshot of the current client list with MAC and alias populated. */
    fun clients(): List<ClientInfo> {
        return clientManager.getAll().map { d ->
            ClientInfo(
                ip = d.ipAddress,
                hostname = d.hostname ?: "",
                macAddress = d.macAddress ?: "",
                alias = d.displayName ?: "",
                connectTime = d.lastSeen,
                lastActive = d.lastSeen,
                uploaded = d.uploadBytes,
                downloaded = d.downloadBytes,
                uploadSpeed = d.uploadSpeed,
                downloadSpeed = d.downloadSpeed
            )
        }.sortedBy { it.ip }
    }

    private fun touchClient(ip: String, mutate: (ClientInfo) -> Unit) {
        val now = System.currentTimeMillis()
        clientMap.compute(ip) { _, existing ->
            val mac = existing?.macAddress?.ifEmpty { com.proxyapp.net.NetworkUtils.getMacForIp(ip) }
                ?: com.proxyapp.net.NetworkUtils.getMacForIp(ip)
            val aliases = com.proxyapp.util.Prefs.loadAliases(context)
            val alias = aliases[mac] ?: aliases[ip] ?: ""
            (existing ?: ClientInfo(
                ip = ip,
                macAddress = mac,
                alias = alias,
                connectTime = now,
                uploaded = AtomicLong(0),
                downloaded = AtomicLong(0)
            )).also {
                it.lastActive = now
                mutate(it)
            }
        }
    }

    // ------------------------------------------------------------------
    //  Helpers
    // ------------------------------------------------------------------

    companion object {
        private const val TAG = "ProxyEngine"
        private const val NanoHTTPD_TIMEOUT = 30_000  // socket read timeout, ms
    }
}

// ------------------------------------------------------------------
//  Conversion helpers between Kotlin and Java upstream-config types
// ------------------------------------------------------------------

private fun com.proxyapp.data.UpstreamConfig.toHttpUpstream(): HttpProxyServer.UpstreamConfig =
    HttpProxyServer.UpstreamConfig(
        type = when (type) {
            com.proxyapp.data.UpstreamConfig.Type.HTTP -> HttpProxyServer.UpstreamConfig.Type.HTTP
            com.proxyapp.data.UpstreamConfig.Type.SOCKS5 -> HttpProxyServer.UpstreamConfig.Type.SOCKS5
            com.proxyapp.data.UpstreamConfig.Type.NONE -> HttpProxyServer.UpstreamConfig.Type.HTTP
        },
        host = host,
        port = port,
        username = username,
        password = password
    )

private fun com.proxyapp.data.UpstreamConfig.toSocks5Upstream(): Socks5Config.UpstreamConfig =
    Socks5Config.UpstreamConfig().apply {
        type = when (this@toSocks5Upstream.type) {
            com.proxyapp.data.UpstreamConfig.Type.SOCKS5 -> Socks5Config.UpstreamConfig.Type.SOCKS5
            com.proxyapp.data.UpstreamConfig.Type.HTTP -> Socks5Config.UpstreamConfig.Type.HTTP
            com.proxyapp.data.UpstreamConfig.Type.NONE -> Socks5Config.UpstreamConfig.Type.SOCKS5
        }
        host = this@toSocks5Upstream.host
        port = this@toSocks5Upstream.port
        username = this@toSocks5Upstream.username
        password = this@toSocks5Upstream.password
    }
