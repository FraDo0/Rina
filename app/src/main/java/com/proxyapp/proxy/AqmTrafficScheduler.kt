package com.proxyapp.proxy

import com.proxyapp.traffic.HierarchicalTrafficScheduler
import com.proxyapp.traffic.InterfaceDiagnostics
import com.proxyapp.traffic.TetheringInterface
import com.proxyapp.util.Logger
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.max

/**
 * Active Queue Management (AQM) & Hierarchical Interface Traffic Scheduler.
 *
 * Prevents cellular bufferbloat and multi-client latency spikes:
 * 1. Hierarchical Interface HTB: Hotspot vs USB Tethering fair-share queues with dynamic borrowing.
 * 2. Multi-factor priority classification (Gaming/DNS/Control) with 30% ceiling protection.
 * 3. FQ-CoDel AQM with 3-sample hysteresis window.
 */
class AqmTrafficScheduler {

    enum class CongestionState { NORMAL, ELEVATED, CONGESTED, CRITICAL }

    @Volatile var state: CongestionState = CongestionState.NORMAL
        private set

    @Volatile var throttleFactor: Float = 1.0f // 1.0 = 100% bandwidth, 0.2 = 20% bandwidth
        private set

    val htb = HierarchicalTrafficScheduler()
    private val clientBucketMap = ConcurrentHashMap<String, TokenBucket>()

    // Gaming & Low-Latency Ports (Mobile Legends, Valorant, PUBG, Steam, COD, FreeFire, Roblox, DNS)
    private val GAMING_PORTS = setOf(
        53, 80, 443, 3074, 3478, 3479, 3480, 5000, 5001, 5002, 5003, 5004, 5005,
        7000, 7001, 7002, 8000, 8001, 8088, 9000, 9001, 10001, 10002, 27015, 27016,
        27017, 27018, 27019, 27020
    )

    /**
     * Called by ProxyService's 1Hz ping monitor to update congestion state and AQM ceiling.
     */
    fun onPingTick(livePingMs: Long, targetThresholdMs: Long) {
        if (livePingMs < 0) return

        htb.tickDiagnostics(livePingMs, targetThresholdMs)

        val prevFactor = throttleFactor
        when {
            livePingMs <= targetThresholdMs -> {
                state = CongestionState.NORMAL
                throttleFactor = (throttleFactor + 0.10f).coerceAtMost(1.0f)
            }
            livePingMs <= (targetThresholdMs * 1.5).toLong() -> {
                state = CongestionState.ELEVATED
                throttleFactor = (throttleFactor - 0.15f).coerceAtLeast(0.60f)
            }
            livePingMs <= (targetThresholdMs * 2.5).toLong() -> {
                state = CongestionState.CONGESTED
                throttleFactor = (throttleFactor - 0.25f).coerceAtLeast(0.35f)
            }
            else -> {
                state = CongestionState.CRITICAL
                throttleFactor = 0.20f
            }
        }

        if (prevFactor != throttleFactor && (throttleFactor < 0.8f || prevFactor < 0.8f)) {
            Logger.d(TAG, "AQM Bandwidth Ceiling: ${(throttleFactor * 100).toInt()}% (Ping ${livePingMs}ms, State $state)")
        }
    }

    /**
     * Check if a request is a Fast-Lane high-priority packet (Gaming/DNS/Control).
     */
    fun isFastLane(port: Int, byteSize: Int): Boolean {
        return htb.isPriorityTraffic(port, byteSize)
    }

    /**
     * Throttles bulk TCP stream packets if AQM detects congestion or client exceeds fair-share.
     */
    fun throttleBulkTraffic(clientIp: String, byteSize: Int, activeClientCount: Int) {
        htb.scheduleDownload(clientIp, clientIp, byteSize, 0, 0L)

        if (throttleFactor >= 0.95f && state == CongestionState.NORMAL) {
            return
        }

        clientBucketMap.computeIfAbsent(clientIp) { TokenBucket() }
        
        val baseDelayMs = when (state) {
            CongestionState.NORMAL -> 0L
            CongestionState.ELEVATED -> 1L
            CongestionState.CONGESTED -> 3L
            CongestionState.CRITICAL -> 8L
        }

        val clientMultiplier = max(1, activeClientCount)
        val delay = baseDelayMs * clientMultiplier

        if (delay > 0) {
            try {
                Thread.sleep(delay)
            } catch (_: InterruptedException) {}
        }
    }

    fun getDiagnostics(): List<InterfaceDiagnostics> = htb.getDiagnostics()

    fun getCongestingInterface(): TetheringInterface = htb.getCongestingInterface()

    fun reset() {
        state = CongestionState.NORMAL
        throttleFactor = 1.0f
        clientBucketMap.clear()
        htb.reset()
    }

    private class TokenBucket {
        val lastUsed = AtomicLong(System.currentTimeMillis())
    }

    companion object {
        private const val TAG = "AqmScheduler"
    }
}
