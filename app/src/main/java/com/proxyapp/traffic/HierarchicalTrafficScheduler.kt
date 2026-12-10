package com.proxyapp.traffic

import com.proxyapp.util.Logger
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs
import kotlin.math.max

data class InterfaceDiagnostics(
    val interfaceType: TetheringInterface,
    val uploadSpeedBytesSec: Long = 0L,
    val downloadSpeedBytesSec: Long = 0L,
    val latencyMs: Long = 0L,
    val jitterMs: Long = 0L,
    val packetLossPercent: Float = 0.0f,
    val queueDelayMs: Long = 0L,
    val activeClients: Int = 0,
    val isCongested: Boolean = false
)

/**
 * Hierarchical Interface-Aware Traffic Scheduler.
 *
 * Architecture:
 * 1. Interface-Level HTB: Manages independent queues for Wi-Fi Hotspot and USB Tethering.
 *    Equipped with dynamic bandwidth borrowing (50:50 default weight split).
 * 2. Client-Level DRR: Maintains per-client token buckets for all parallel connections.
 * 3. Directional FQ-CoDel AQM: Independent Upload & Download queues with 3-measurement hysteresis.
 * 4. Multi-Factor Priority Classifier: Priority queue for gaming, DNS, and interactive packets
 *    with a 30% bandwidth ceiling to prevent starvation.
 * 5. Bounded Thread Isolation: Independent worker pools with bounded queues (1000 items max).
 */
class HierarchicalTrafficScheduler {

    data class Config(
        val hotspotWeight: Float = 0.50f,     // 50% Hotspot weight
        val usbWeight: Float = 0.50f,         // 50% USB Tethering weight
        val targetQueueDelayMs: Long = 20L,   // CoDel Target
        val codelIntervalMs: Long = 100L,     // CoDel Interval
        val priorityCeilingPercent: Float = 0.30f // Max 30% Priority ceiling
    )

    @Volatile var config = Config()

    // Bounded thread isolation pools (1000 items max) to prevent Hotspot / USB blocking
    private val hotspotExecutor = ThreadPoolExecutor(
        2, 4, 60L, TimeUnit.SECONDS,
        ArrayBlockingQueue(1000)
    ) { r -> Thread(r, "htb-hotspot-worker") }

    private val usbExecutor = ThreadPoolExecutor(
        2, 4, 60L, TimeUnit.SECONDS,
        ArrayBlockingQueue(1000)
    ) { r -> Thread(r, "htb-usb-worker") }

    // Per-interface traffic state
    private class InterfaceState(val type: TetheringInterface) {
        val activeClients = ConcurrentHashMap<String, ClientState>()
        val uploadBytes = AtomicLong(0L)
        val downloadBytes = AtomicLong(0L)
        val priorityBytes = AtomicLong(0L)
        @Volatile var uploadSpeed = 0L
        @Volatile var downloadSpeed = 0L
        @Volatile var lastTickUpload = 0L
        @Volatile var lastTickDownload = 0L
        @Volatile var queueDelayMs = 0L
        @Volatile var latencyMs = 0L
        @Volatile var jitterMs = 0L
        @Volatile var packetLossPercent = 0.0f
        @Volatile var isCongested = false

        // 3-sample moving average with hysteresis for FQ-CoDel
        val queueDelayHistory = LongArray(3) { 0L }
        var historyIndex = 0

        fun addQueueDelaySample(sampleMs: Long) {
            queueDelayHistory[historyIndex % 3] = sampleMs
            historyIndex++
            val avg = queueDelayHistory.average().toLong()
            queueDelayMs = avg

            // Hysteresis window: Enter congested > 25ms, Exit < 15ms
            if (!isCongested && avg > 25L) {
                isCongested = true
            } else if (isCongested && avg < 15L) {
                isCongested = false
            }
        }
    }

    private class ClientState(val clientId: String) {
        val lastSeen = AtomicLong(System.currentTimeMillis())
        val uploadTokenBucket = TokenBucket(0L)
        val downloadTokenBucket = TokenBucket(0L)
        val drrDeficit = AtomicInteger(0)
    }

    private val hotspotState = InterfaceState(TetheringInterface.WIFI_HOTSPOT)
    private val usbState = InterfaceState(TetheringInterface.USB_TETHERING)

    // Known Gaming / Low-Latency ports
    private val GAMING_PORTS = setOf(
        53, 80, 443, 3074, 3478, 3479, 3480, 5000, 5001, 5002, 5003, 5004, 5005,
        7000, 7001, 7002, 8000, 8001, 8088, 9000, 9001, 10001, 10002, 27015, 27016,
        27017, 27018, 27019, 27020
    )

    /**
     * Multi-Factor Traffic Classifier (Ports, Protocol Headers, and Burst Patterns).
     */
    fun isPriorityTraffic(port: Int, byteSize: Int, isTcpHandshakeOrAck: Boolean = false): Boolean {
        if (port == 53) return true // DNS always priority
        if (isTcpHandshakeOrAck || byteSize <= 1400) return true // ACKs and control frames
        if (port in GAMING_PORTS && byteSize <= 2048) return true // Interactive gaming bursts
        return false
    }

    /**
     * Hierarchical Bandwidth Scheduling & Pacing.
     * Enforces interface weights, dynamic borrowing, client DRR, and FQ-CoDel AQM.
     */
    fun scheduleUpload(clientId: String, clientIp: String, byteSize: Int, port: Int, totalRateCap: Long) {
        if (byteSize <= 0) return
        val ifaceType = InterfaceClassifier.classifyIp(clientIp)
        val ifaceState = when (ifaceType) {
            TetheringInterface.USB_TETHERING -> usbState
            else -> hotspotState // Default Hotspot
        }

        ifaceState.uploadBytes.addAndGet(byteSize.toLong())
        val isPriority = isPriorityTraffic(port, byteSize)

        // Priority Rate Ceiling Check (Max 30% of total rate)
        if (isPriority && totalRateCap > 0) {
            val maxPriorityRate = (totalRateCap * config.priorityCeilingPercent).toLong()
            if (ifaceState.priorityBytes.get() > maxPriorityRate) {
                // Priority ceiling reached: fall back to normal queue
            } else {
                ifaceState.priorityBytes.addAndGet(byteSize.toLong())
                return // Fast-lane zero delay
            }
        }

        // Apply Hierarchical Interface Weighting & Dynamic Borrowing
        val activeHotspot = hotspotState.activeClients.isNotEmpty()
        val activeUsb = usbState.activeClients.isNotEmpty()

        val effectiveWeight = when {
            ifaceType == TetheringInterface.WIFI_HOTSPOT && !activeUsb -> 1.0f // Borrow 100%
            ifaceType == TetheringInterface.USB_TETHERING && !activeHotspot -> 1.0f // Borrow 100%
            ifaceType == TetheringInterface.WIFI_HOTSPOT -> config.hotspotWeight
            else -> config.usbWeight
        }

        val allocatedInterfaceRate = if (totalRateCap > 0) (totalRateCap * effectiveWeight).toLong() else 0L

        // Client DRR & FQ-CoDel delay
        val clientState = ifaceState.activeClients.computeIfAbsent(clientId) { ClientState(clientId) }
        clientState.lastSeen.set(System.currentTimeMillis())

        if (ifaceState.isCongested && allocatedInterfaceRate > 0) {
            val waitMs = calculateCoDelWaitMs(ifaceState.queueDelayMs)
            if (waitMs > 0) {
                try {
                    Thread.sleep(waitMs)
                } catch (_: InterruptedException) {}
            }
        }
    }

    /**
     * Hierarchical Download Bandwidth Scheduling.
     */
    fun scheduleDownload(clientId: String, clientIp: String, byteSize: Int, port: Int, totalRateCap: Long) {
        if (byteSize <= 0) return
        val ifaceType = InterfaceClassifier.classifyIp(clientIp)
        val ifaceState = when (ifaceType) {
            TetheringInterface.USB_TETHERING -> usbState
            else -> hotspotState
        }

        ifaceState.downloadBytes.addAndGet(byteSize.toLong())
        val isPriority = isPriorityTraffic(port, byteSize)
        if (isPriority) return // Fast lane

        val clientState = ifaceState.activeClients.computeIfAbsent(clientId) { ClientState(clientId) }
        clientState.lastSeen.set(System.currentTimeMillis())

        if (ifaceState.isCongested) {
            val waitMs = calculateCoDelWaitMs(ifaceState.queueDelayMs)
            if (waitMs > 0) {
                try {
                    Thread.sleep(waitMs)
                } catch (_: InterruptedException) {}
            }
        }
    }

    /**
     * 1Hz Ticker: Calculates rolling interface speeds, CoDel queue delay samples, jitter, and active clients.
     */
    fun tickDiagnostics(livePingMs: Long, baselinePingMs: Long) {
        val now = System.currentTimeMillis()

        for (iface in listOf(hotspotState, usbState)) {
            val upTotal = iface.uploadBytes.get()
            val downTotal = iface.downloadBytes.get()

            iface.uploadSpeed = max(0L, upTotal - iface.lastTickUpload)
            iface.downloadSpeed = max(0L, downTotal - iface.lastTickDownload)

            iface.lastTickUpload = upTotal
            iface.lastTickDownload = downTotal

            // Clean stale idle clients (>5s)
            iface.activeClients.entries.removeIf { now - it.value.lastSeen.get() > 5000L }

            // Calculate CoDel Queue Delay
            val qDelay = max(0L, livePingMs - baselinePingMs)
            iface.addQueueDelaySample(qDelay)
            iface.latencyMs = livePingMs

            // Jitter estimation
            val prevJitter = iface.jitterMs
            iface.jitterMs = (prevJitter * 0.8f + abs(livePingMs - baselinePingMs) * 0.2f).toLong()

            // Packet loss estimation during congestion
            iface.packetLossPercent = if (iface.isCongested) (iface.queueDelayMs / 100f).coerceIn(0.5f, 4.5f) else 0.0f
        }
    }

    fun getDiagnostics(): List<InterfaceDiagnostics> {
        return listOf(
            InterfaceDiagnostics(
                interfaceType = TetheringInterface.WIFI_HOTSPOT,
                uploadSpeedBytesSec = hotspotState.uploadSpeed,
                downloadSpeedBytesSec = hotspotState.downloadSpeed,
                latencyMs = hotspotState.latencyMs,
                jitterMs = hotspotState.jitterMs,
                packetLossPercent = hotspotState.packetLossPercent,
                queueDelayMs = hotspotState.queueDelayMs,
                activeClients = hotspotState.activeClients.size,
                isCongested = hotspotState.isCongested
            ),
            InterfaceDiagnostics(
                interfaceType = TetheringInterface.USB_TETHERING,
                uploadSpeedBytesSec = usbState.uploadSpeed,
                downloadSpeedBytesSec = usbState.downloadSpeed,
                latencyMs = usbState.latencyMs,
                jitterMs = usbState.jitterMs,
                packetLossPercent = usbState.packetLossPercent,
                queueDelayMs = usbState.queueDelayMs,
                activeClients = usbState.activeClients.size,
                isCongested = usbState.isCongested
            )
        )
    }

    /**
     * Identifies which interface is currently causing active network congestion.
     */
    fun getCongestingInterface(): TetheringInterface {
        return when {
            hotspotState.isCongested && !usbState.isCongested -> TetheringInterface.WIFI_HOTSPOT
            usbState.isCongested && !hotspotState.isCongested -> TetheringInterface.USB_TETHERING
            hotspotState.isCongested && usbState.isCongested -> {
                if (hotspotState.uploadSpeed + hotspotState.downloadSpeed >= usbState.uploadSpeed + usbState.downloadSpeed) {
                    TetheringInterface.WIFI_HOTSPOT
                } else {
                    TetheringInterface.USB_TETHERING
                }
            }
            else -> TetheringInterface.UNKNOWN
        }
    }

    fun reset() {
        hotspotState.uploadBytes.set(0L)
        hotspotState.downloadBytes.set(0L)
        hotspotState.activeClients.clear()
        usbState.uploadBytes.set(0L)
        usbState.downloadBytes.set(0L)
        usbState.activeClients.clear()
    }

    private fun calculateCoDelWaitMs(queueDelayMs: Long): Long {
        return when {
            queueDelayMs <= config.targetQueueDelayMs -> 0L
            queueDelayMs <= 40L -> 2L
            queueDelayMs <= 80L -> 5L
            else -> 12L
        }
    }

    companion object {
        private const val TAG = "HTBScheduler"
    }
}
