package com.proxyapp.ui.viewmodel

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.proxyapp.data.ClientInfo
import com.proxyapp.data.LogEntry
import com.proxyapp.data.ProxyConfig
import com.proxyapp.data.ProxyProfile
import com.proxyapp.data.ProxyState
import com.proxyapp.data.RoutingRule
import com.proxyapp.net.NetworkUtils
import com.proxyapp.net.TetheringDetector
import com.proxyapp.proxy.ProxyEngine
import com.proxyapp.service.ProxyService
import com.proxyapp.util.Logger
import com.proxyapp.util.Prefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Single source of truth for the UI. Bridges the foreground service / engine
 * and the Compose screens.
 */
class ProxyViewModel(app: Application) : AndroidViewModel(app) {

    private val tethering = TetheringDetector(app)
    private var service: ProxyService? = null
    private var bound = false

    private val _state = MutableStateFlow(ProxyState())
    val state: StateFlow<ProxyState> = _state.asStateFlow()

    private val _config = MutableStateFlow(ProxyConfig())
    val config: StateFlow<ProxyConfig> = _config.asStateFlow()

    private val _rules = MutableStateFlow<List<RoutingRule>>(emptyList())
    val rules: StateFlow<List<RoutingRule>> = _rules.asStateFlow()

    private val _profiles = MutableStateFlow<List<ProxyProfile>>(emptyList())
    val profiles: StateFlow<List<ProxyProfile>> = _profiles.asStateFlow()

    private val _logs = MutableStateFlow<List<LogEntry>>(emptyList())
    val logs: StateFlow<List<LogEntry>> = _logs.asStateFlow()

    private val _uploadHistory = MutableStateFlow<List<Float>>(List(20) { 0f })
    val uploadHistory: StateFlow<List<Float>> = _uploadHistory.asStateFlow()

    private val _downloadHistory = MutableStateFlow<List<Float>>(List(20) { 0f })
    val downloadHistory: StateFlow<List<Float>> = _downloadHistory.asStateFlow()

    data class SpeedtestData(
        val isRunning: Boolean = false,
        val progressMsg: String = "",
        val pingMs: Long? = null,
        val downloadMbps: Float? = null,
        val uploadMbps: Float? = null,
        val currentSpeed: Float = 0f,
        val timestamp: Long? = null
    )

    private val _speedtest = MutableStateFlow(SpeedtestData())
    val speedtest: StateFlow<SpeedtestData> = _speedtest.asStateFlow()

    private val _toast = MutableStateFlow<String?>(null)
    val toast: StateFlow<String?> = _toast.asStateFlow()

    private val _batteryTemp = MutableStateFlow<Float?>(null)
    val batteryTemp: StateFlow<Float?> = _batteryTemp.asStateFlow()

    private val _globalSettings = MutableStateFlow(com.proxyapp.data.GlobalTrafficSettings())
    val globalSettings: StateFlow<com.proxyapp.data.GlobalTrafficSettings> = _globalSettings.asStateFlow()

    private val _clientDevices = MutableStateFlow<List<com.proxyapp.data.ClientDevice>>(emptyList())
    val clientDevices: StateFlow<List<com.proxyapp.data.ClientDevice>> = _clientDevices.asStateFlow()

    /** Connection-test results — populated when user runs a test. */
    private val _testResult = MutableStateFlow<TestResult?>(null)
    val testResult: StateFlow<TestResult?> = _testResult.asStateFlow()

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            val s = (binder as? ProxyService.LocalBinder)?.service ?: return
            service = s
            bound = true
            pushStateFromService()
            Logger.d(TAG, "service bound")
        }
        override fun onServiceDisconnected(name: ComponentName?) {
            service = null
            bound = false
            Logger.d(TAG, "service unbound")
        }
    }

    init {
        // Load persisted config / rules / profiles
        _config.value = Prefs.loadConfig(app)
        _rules.value = Prefs.loadRules(app)
        val loadedProfiles = Prefs.loadProfiles(app)
        _profiles.value = loadedProfiles
        _globalSettings.value = Prefs.loadGlobalTrafficSettings(app)
        _logs.value = Logger.snapshot().reversed()

        // Battery temperature receiver
        val receiver = object : android.content.BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                val temp = intent.getIntExtra(android.os.BatteryManager.EXTRA_TEMPERATURE, 0)
                _batteryTemp.value = temp / 10f
            }
        }
        app.registerReceiver(receiver, android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED))

        // Subscribe to live log updates
        viewModelScope.launch {
            Logger.flow.collect { entry ->
                _logs.update { (listOf(entry) + it).take(500) }
            }
        }

        // 1Hz (1s) continuous ticker for instant real-time live traffic, sparklines, and speed
        viewModelScope.launch {
            while (true) {
                kotlinx.coroutines.delay(1_000L)
                refreshState()
            }
        }

        // Bind to the service (if running) so we get the engine reference
        bindService()
    }

    fun bindService() {
        if (bound) return
        val ctx = getApplication<Application>()
        ctx.bindService(
            Intent(ctx, ProxyService::class.java),
            serviceConnection,
            Context.BIND_AUTO_CREATE
        )
    }

    private fun unbindService() {
        if (bound) {
            try { getApplication<Application>().unbindService(serviceConnection) }
            catch (_: Exception) {}
            bound = false
            service = null
        }
    }

    override fun onCleared() {
        unbindService()
        super.onCleared()
    }

    // ------------------------------------------------------------------
    //  State refresh
    // ------------------------------------------------------------------

    private fun pushStateFromService() {
        val s = service ?: return
        val e = s.engine
        val cfg = _config.value
        val tetherSnap = tethering.snapshot()
        val ctx = getApplication<Application>()

        val httpActive = e.running && (cfg.serverMode == ProxyConfig.ServerMode.BOTH || cfg.serverMode == ProxyConfig.ServerMode.HTTP_ONLY)
        val socksActive = e.running && (cfg.serverMode == ProxyConfig.ServerMode.BOTH || cfg.serverMode == ProxyConfig.ServerMode.SOCKS5_ONLY)

        val upKb = e.traffic.uploadSpeed.toFloat() / 1024f
        val downKb = e.traffic.downloadSpeed.toFloat() / 1024f
        _uploadHistory.update { (it.drop(1) + upKb) }
        _downloadHistory.update { (it.drop(1) + downKb) }

        val cellularActive = NetworkUtils.isCellularDataAvailable(ctx)
        val carrier = NetworkUtils.getCellularCarrierName(ctx)

        _clientDevices.value = e.clientManager.getAll()

        _state.value = _state.value.copy(
            running = e.running,
            starting = false,
            httpAddress = if (httpActive) "${tetherSnap.gatewayIp.ifEmpty { "0.0.0.0" }}:${cfg.httpPort}" else "Disabled",
            socks5Address = if (socksActive) "${tetherSnap.gatewayIp.ifEmpty { "0.0.0.0" }}:${cfg.socks5Port}" else "Disabled",
            clients = e.clients(),
            totalUploaded = e.traffic.totalUploaded,
            totalDownloaded = e.traffic.totalDownloaded,
            uploadSpeed = e.traffic.uploadSpeed,
            downloadSpeed = e.traffic.downloadSpeed,
            tetheringActive = tetherSnap.active,
            tetheringLabel = tetherSnap.label,
            gatewayIp = tetherSnap.gatewayIp,
            cellularActive = cellularActive,
            carrierName = carrier,
            livePingMs = if (s.livePingMs >= 0) s.livePingMs else null,
            uploadCapKbps = (e.trafficShaper.currentUploadCapBytesPerSec / 1024L).toInt(),
            baselinePingMs = e.trafficShaper.baselinePingMs,
            queueDelayMs = e.trafficShaper.queueDelayMs,
            shaperState = e.trafficShaper.shaperState.name,
            interfaceDiagnostics = e.aqmScheduler.getDiagnostics(),
            congestingInterface = e.aqmScheduler.getCongestingInterface(),
            lastRefreshedTime = System.currentTimeMillis()
        )
    }

    private fun refreshState() {
        // Always update tethering and cellular info regardless of service state
        val ctx = getApplication<Application>()
        val tetherSnap = tethering.snapshot()
        val cellularActive = NetworkUtils.isCellularDataAvailable(ctx)
        val carrier = NetworkUtils.getCellularCarrierName(ctx)

        if (service == null) {
            _state.value = _state.value.copy(
                tetheringActive = tetherSnap.active,
                tetheringLabel = tetherSnap.label,
                gatewayIp = tetherSnap.gatewayIp,
                cellularActive = cellularActive,
                carrierName = carrier,
                lastRefreshedTime = System.currentTimeMillis()
            )
        } else {
            pushStateFromService()
        }
    }

    fun manualRefresh() {
        com.proxyapp.net.NetworkUtils.resetGatewayIpCache()
        service?.keepAliveRefresh()
        viewModelScope.launch {
            val ping = withContext(Dispatchers.IO) { com.proxyapp.net.NetworkUtils.measurePing() }
            if (ping >= 0) {
                _state.update { it.copy(livePingMs = ping) }
            }
        }
        refreshState()
        showToast("Mobile Data intake & proxy pipes refreshed!")
    }

    // ------------------------------------------------------------------
    //  Actions
    // ------------------------------------------------------------------

    fun startProxy() {
        val ctx = getApplication<Application>()
        Prefs.saveConfig(ctx, _config.value)
        Prefs.saveRules(ctx, _rules.value)
        _state.value = _state.value.copy(starting = true, lastError = null)
        ProxyService.start(ctx, ProxyService.Action.START)
        viewModelScope.launch {
            bindService()
            var started = false
            for (step in 1..30) {
                kotlinx.coroutines.delay(100)
                pushStateFromService()
                val s = service
                if (s != null && s.engine.running) {
                    started = true
                    break
                }
            }
            if (!started) {
                val s = service
                val err = s?.lastError
                    ?: Logger.snapshot().firstOrNull { it.level == LogEntry.Level.ERROR }?.message
                    ?: "Failed to start proxy"
                _state.value = _state.value.copy(starting = false, running = false, lastError = err)
                _toast.value = err
            } else {
                _state.value = _state.value.copy(starting = false, lastError = null)
            }
        }
    }

    fun stopProxy() {
        val ctx = getApplication<Application>()
        ProxyService.stop(ctx)
        viewModelScope.launch {
            kotlinx.coroutines.delay(300)
            pushStateFromService()
            _state.value = _state.value.copy(
                running = false,
                httpAddress = "",
                socks5Address = "",
                clients = emptyList(),
                totalUploaded = 0,
                totalDownloaded = 0,
                uploadSpeed = 0,
                downloadSpeed = 0
            )
        }
    }

    fun restartProxy() {
        val ctx = getApplication<Application>()
        Prefs.saveConfig(ctx, _config.value)
        Prefs.saveRules(ctx, _rules.value)
        ProxyService.start(ctx, ProxyService.Action.RESTART)
        viewModelScope.launch {
            kotlinx.coroutines.delay(600)
            pushStateFromService()
        }
    }

    fun updateConfig(block: (ProxyConfig) -> ProxyConfig) {
        _config.value = block(_config.value)
        val ctx = getApplication<Application>()
        Prefs.saveConfig(ctx, _config.value)
        service?.let {
            it.engine.updateConfig(_config.value, _rules.value)
        }
        if (service == null && _state.value.running) {
            ProxyService.start(ctx, ProxyService.Action.UPDATE_CONFIG)
        }
    }

    fun updateRules(rules: List<RoutingRule>) {
        _rules.value = rules
        val ctx = getApplication<Application>()
        Prefs.saveRules(ctx, rules)
        service?.engine?.updateRules(rules)
    }

    fun addRule(rule: RoutingRule) = updateRules(_rules.value + rule)
    fun removeRule(id: String) = updateRules(_rules.value.filterNot { it.id == id })
    fun toggleRule(id: String) = updateRules(_rules.value.map {
        if (it.id == id) it.copy(enabled = !it.enabled) else it
    })

    fun setDeviceAlias(identifier: String, alias: String) {
        val ctx = getApplication<Application>()
        Prefs.saveAlias(ctx, identifier, alias)
        pushStateFromService()
        showToast("Device alias updated")
    }

    fun selectProfile(profileId: String) {
        val p = _profiles.value.firstOrNull { it.id == profileId } ?: return
        val ctx = getApplication<Application>()
        Prefs.setActiveProfileId(ctx, profileId)

        val currentTheme = _config.value.appThemeMode ?: ProxyConfig.AppThemeMode.ONYX_GOLD
        val currentShaper = _config.value.shaperConfig ?: com.proxyapp.data.ShaperConfig()

        val safeConfig = p.config.copy(
            activeProfileId = profileId,
            appThemeMode = currentTheme,
            shaperConfig = currentShaper
        )

        _config.value = safeConfig
        _rules.value = p.rules

        Prefs.saveConfig(ctx, _config.value)
        Prefs.saveRules(ctx, _rules.value)

        if (_state.value.running) restartProxy()
        showToast("Proxy Profile '${p.name}' activated")
    }

    fun addProfile(name: String, httpPort: Int, socksPort: Int, dnsMode: ProxyConfig.DnsMode) {
        val ctx = getApplication<Application>()
        val newProfile = ProxyProfile(
            id = "custom_" + System.currentTimeMillis(),
            name = name,
            icon = "custom",
            config = ProxyConfig(
                httpPort = httpPort,
                socks5Port = socksPort,
                dnsMode = dnsMode
            ),
            rules = emptyList()
        )
        val updated = _profiles.value + newProfile
        _profiles.value = updated
        Prefs.saveProfiles(ctx, updated)
        showToast("Proxy Profile '$name' created")
    }

    fun setGtlPreset(preset: com.proxyapp.data.GtlPreset) {
        val newLimits = when (preset) {
            com.proxyapp.data.GtlPreset.BALANCED -> com.proxyapp.data.TrafficLimit(
                uploadBytesPerSecond = 500L * 1024L,          // 500 KB/s Upload
                downloadBytesPerSecond = 1024L * 1024L        // 1 MB/s Download
            )
            com.proxyapp.data.GtlPreset.GAMING -> com.proxyapp.data.TrafficLimit(
                uploadBytesPerSecond = 50L * 1024L,           // 50 KB/s Upload
                downloadBytesPerSecond = 10L * 1024L * 1024L  // 10 MB/s Download
            )
            com.proxyapp.data.GtlPreset.NORMAL -> com.proxyapp.data.TrafficLimit(
                uploadBytesPerSecond = 0L,  // Unlimited
                downloadBytesPerSecond = 0L // Unlimited
            )
            com.proxyapp.data.GtlPreset.CUSTOM -> _globalSettings.value.limits
        }

        val updatedSettings = _globalSettings.value.copy(
            preset = preset,
            limits = newLimits
        )
        _globalSettings.value = updatedSettings
        val ctx = getApplication<Application>()
        Prefs.saveGlobalTrafficSettings(ctx, updatedSettings)
        service?.engine?.trafficController?.setGlobalLimit(newLimits)
        showToast("Global Limit Preset '${preset.name}' applied")
    }

    fun updateGlobalTrafficSettings(settings: com.proxyapp.data.GlobalTrafficSettings) {
        val finalSettings = settings.copy(preset = com.proxyapp.data.GtlPreset.CUSTOM)
        _globalSettings.value = finalSettings
        val ctx = getApplication<Application>()
        Prefs.saveGlobalTrafficSettings(ctx, finalSettings)
        service?.engine?.trafficController?.setGlobalLimit(finalSettings.limits)
        showToast("Global traffic settings saved")
    }

    fun setClientSpeedLimit(clientId: String, uploadKbps: Long, downloadKbps: Long) {
        val ctx = getApplication<Application>()
        val uploadBytesSec = uploadKbps * 1024L
        val downloadBytesSec = downloadKbps * 1024L
        service?.engine?.clientManager?.setClientLimits(clientId, uploadBytesSec, downloadBytesSec)
        service?.engine?.trafficController?.setClientLimit(clientId, com.proxyapp.data.TrafficLimit(uploadBytesSec, downloadBytesSec))

        val currentSaved = Prefs.loadSavedClients(ctx)
        val updated = currentSaved.map {
            if (it.id == clientId) it.copy(uploadLimit = uploadBytesSec, downloadLimit = downloadBytesSec)
            else it
        }.toMutableList()
        if (updated.none { it.id == clientId }) {
            service?.engine?.clientManager?.findById(clientId)?.let { updated.add(it) }
        }
        Prefs.saveSavedClients(ctx, updated)
        pushStateFromService()
        showToast("Client limit updated")
    }

    fun renameClientDevice(clientId: String, newName: String) {
        val ctx = getApplication<Application>()
        service?.engine?.clientManager?.setClientDisplayName(clientId, newName)
        val currentSaved = Prefs.loadSavedClients(ctx)
        val updated = currentSaved.map {
            if (it.id == clientId) it.copy(displayName = newName)
            else it
        }.toMutableList()
        Prefs.saveSavedClients(ctx, updated)
        pushStateFromService()
        showToast("Device renamed to '$newName'")
    }

    fun updateProfile(updatedProfile: ProxyProfile) {
        val ctx = getApplication<Application>()
        val currentActiveId = _config.value.activeProfileId

        val fixedConfig = updatedProfile.config.copy(activeProfileId = currentActiveId)
        val fixedProfile = updatedProfile.copy(config = fixedConfig)

        val updatedList = _profiles.value.map {
            if (it.id == fixedProfile.id) fixedProfile else it
        }
        _profiles.value = updatedList
        Prefs.saveProfiles(ctx, updatedList)

        if (fixedProfile.id == currentActiveId) {
            _config.value = fixedConfig
            Prefs.saveConfig(ctx, _config.value)
            if (_state.value.running) restartProxy()
        }
        showToast("Proxy Profile '${fixedProfile.name}' updated")
    }

    fun deleteProfile(profileId: String) {
        val ctx = getApplication<Application>()
        val updated = _profiles.value.filterNot { it.id == profileId }
        _profiles.value = updated
        Prefs.saveProfiles(ctx, updated)
        showToast("Profile deleted")
    }

    // ------------------------------------------------------------------
    //  Connection tests
    // ------------------------------------------------------------------

    data class TestResult(
        val proxyReachable: Boolean? = null,
        val internetThroughProxy: Boolean? = null,
        val externalIp: String? = null,
        val dnsWorks: Boolean? = null,
        val errorMessage: String? = null,
        val timestamp: Long = System.currentTimeMillis()
    )

    fun runConnectionTest() {
        val cfg = _config.value
        val gateway = _state.value.gatewayIp.ifEmpty { "127.0.0.1" }
        _testResult.value = TestResult()

        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                val r = TestResult()
                val proxyOk = NetworkUtils.isPortAvailable(cfg.httpPort).not()
                val socksOk = NetworkUtils.isPortAvailable(cfg.socks5Port).not()
                val reachable = _state.value.running && (proxyOk || socksOk)
                Logger.i(TAG, "test: reachable=$reachable (http=$proxyOk socks5=$socksOk)")

                val extIp = NetworkUtils.fetchExternalIp()

                val dnsOk = try {
                    java.net.InetAddress.getByName("example.com").hostAddress != null
                } catch (e: Exception) { false }

                r.copy(
                    proxyReachable = reachable,
                    internetThroughProxy = extIp.isNotEmpty(),
                    externalIp = extIp,
                    dnsWorks = dnsOk
                )
            }
            _testResult.value = result
        }
    }

    private var speedtestJob: kotlinx.coroutines.Job? = null

    fun runSpeedtest() {
        if (_speedtest.value.isRunning) return
        speedtestJob = viewModelScope.launch {
            _speedtest.value = SpeedtestData(isRunning = true, progressMsg = "Measuring Ping Latency…")
            val ping = withContext(Dispatchers.IO) { com.proxyapp.net.NetworkUtils.measurePing() }

            _speedtest.value = _speedtest.value.copy(
                pingMs = if (ping >= 0) ping else null,
                progressMsg = "Testing Download Speed…"
            )

            val isActiveCheck = { speedtestJob?.isActive == true }

            val down = withContext(Dispatchers.IO) { 
                com.proxyapp.net.NetworkUtils.measureDownloadSpeed(isActiveCheck) { liveSpeed ->
                    _speedtest.update { it.copy(currentSpeed = liveSpeed) }
                } 
            }

            if (!isActiveCheck()) return@launch

            _speedtest.value = _speedtest.value.copy(
                downloadMbps = down,
                currentSpeed = 0f,
                progressMsg = "Testing Upload Speed…"
            )

            val up = withContext(Dispatchers.IO) { 
                com.proxyapp.net.NetworkUtils.measureUploadSpeed(isActiveCheck) { liveSpeed ->
                    _speedtest.update { it.copy(currentSpeed = liveSpeed) }
                } 
            }

            if (!isActiveCheck()) return@launch

            _speedtest.value = SpeedtestData(
                isRunning = false,
                progressMsg = "Complete",
                pingMs = if (ping >= 0) ping else null,
                downloadMbps = down,
                uploadMbps = up,
                currentSpeed = 0f,
                timestamp = System.currentTimeMillis()
            )
            showToast("Speedtest Complete!")
        }
    }

    fun stopSpeedtest() {
        speedtestJob?.cancel()
        _speedtest.update { it.copy(isRunning = false, progressMsg = "Stopped", currentSpeed = 0f) }
    }

    fun clearLogs() {
        Logger.clear()
        _logs.value = emptyList()
    }

    fun showToast(msg: String) { _toast.value = msg }
    fun toastConsumed() { _toast.value = null }

    fun checkPort(port: Int): Boolean {
        if (port !in 1024..65535) return false
        return NetworkUtils.isPortAvailable(port)
    }

    companion object {
        private const val TAG = "ProxyViewModel"
    }
}
