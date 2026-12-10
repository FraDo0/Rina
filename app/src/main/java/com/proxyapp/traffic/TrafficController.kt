package com.proxyapp.traffic

import com.proxyapp.data.GlobalTrafficSettings
import com.proxyapp.data.TrafficLimit
import java.util.concurrent.ConcurrentHashMap

/**
 * Main Unified Traffic Controller used identically by HTTP and SOCKS5 proxies.
 * Enforces per-client device limits, global rate limits, fair sharing, and bounded queues.
 */
class TrafficController(
    globalSettings: GlobalTrafficSettings
) {

    private val global = GlobalTrafficController(globalSettings.limits)
    private val clientControllers = ConcurrentHashMap<String, ClientTrafficController>()
    private val clientLimitsMap = ConcurrentHashMap<String, TrafficLimit>()

    suspend fun acquireUpload(clientId: String, bytes: Int) {
        if (bytes <= 0) return
        clientControllers[clientId]?.acquireUpload(bytes)
        global.acquireUpload(bytes)
    }

    suspend fun acquireDownload(clientId: String, bytes: Int) {
        if (bytes <= 0) return
        clientControllers[clientId]?.acquireDownload(bytes)
        global.acquireDownload(bytes)
    }

    /** Thread-blocking version for Java / NIO threads */
    fun acquireUploadBlocking(clientId: String, bytes: Int) {
        if (bytes <= 0) return
        clientControllers[clientId]?.acquireUploadBlocking(bytes)
        global.acquireUploadBlocking(bytes)
    }

    /** Thread-blocking version for Java / NIO threads */
    fun acquireDownloadBlocking(clientId: String, bytes: Int) {
        if (bytes <= 0) return
        clientControllers[clientId]?.acquireDownloadBlocking(bytes)
        global.acquireDownloadBlocking(bytes)
    }

    fun setClientLimit(clientId: String, limits: TrafficLimit) {
        clientLimitsMap[clientId] = limits
        val controller = clientControllers.getOrPut(clientId) {
            ClientTrafficController(limits)
        }
        controller.updateLimits(limits)
    }

    fun setGlobalLimit(limits: TrafficLimit) {
        global.updateLimits(limits)
    }

    fun removeClient(clientId: String) {
        clientControllers.remove(clientId)
        clientLimitsMap.remove(clientId)
    }

    fun clear() {
        clientControllers.clear()
        clientLimitsMap.clear()
    }
}
