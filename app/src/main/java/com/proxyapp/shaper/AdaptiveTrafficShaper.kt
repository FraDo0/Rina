package com.proxyapp.shaper

import com.proxyapp.data.ShaperConfig
import com.proxyapp.util.Logger
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.max
import kotlin.math.min

/**
 * Adaptive Low-Latency Traffic Shaper & SQM Upload Controller.
 *
 * Prevents 5G/4G cellular bufferbloat by controlling upload throughput
 * right below the point where mobile networks build excessive queues.
 *
 * Components:
 *   1. LatencyMonitor: Tracks Baseline RTT vs Loaded RTT to compute Queue Delay.
 *   2. UploadController: Dynamically adapts the upload throughput cap.
 *   3. RateLimiter: Enforces token-bucket rate shaping on bulk TCP uploads.
 */
class AdaptiveTrafficShaper {

    enum class ShaperState {
        IDLE,
        NORMAL_RECOVER,  // Queue Delay 0-30ms: Increasing cap slowly
        MAINTAIN,        // Queue Delay 30-60ms: Maintaining cap
        REDUCE,          // Queue Delay 60-100ms: Reducing cap
        REDUCE_FAST,     // Queue Delay 100-200ms: Reducing cap aggressively
        PROTECTION_MODE  // Queue Delay >200ms: Protection mode active
    }

    @Volatile var config: ShaperConfig = ShaperConfig()
        private set

    @Volatile var shaperState: ShaperState = ShaperState.IDLE
        private set

    @Volatile var currentUploadCapBytesPerSec: Long = 700L * 1024L // 700 KB/s starting point
        private set

    @Volatile var baselinePingMs: Long = 0L
        private set

    @Volatile var loadedPingMs: Long = 0L
        private set

    @Volatile var queueDelayMs: Long = 0L
        private set

    private val pingHistory = java.util.concurrent.ConcurrentLinkedQueue<Long>()
    private val availableTokens = AtomicLong(700L * 1024L)
    private var lastRefillTimeNanos = System.nanoTime()

    // Gaming & Low-Latency Ports (Fast Lane Bypass)
    private val FAST_LANE_PORTS = setOf(
        53, 80, 443, 3074, 3478, 3479, 3480, 5000, 5001, 5002, 5003, 5004, 5005,
        7000, 7001, 7002, 8000, 8001, 8088, 9000, 9001, 10001, 10002, 27015, 27016,
        27017, 27018, 27019, 27020
    )

    fun updateConfig(newConfig: ShaperConfig) {
        config = newConfig
        currentUploadCapBytesPerSec = (newConfig.initialUploadCapKbps * 1024L).coerceAtLeast(100L * 1024L)
    }

    /**
     * Called on each 1Hz ping tick by ProxyService.
     * Computes Queue Delay = Loaded RTT - Baseline RTT, and adapts the upload cap.
     */
    fun onPingTick(currentPing: Long) {
        if (!config.enabled || currentPing <= 0) return

        loadedPingMs = currentPing
        pingHistory.add(currentPing)
        if (pingHistory.size > 20) pingHistory.poll()

        // Baseline RTT: 10th percentile minimum observed idle latency
        val sortedList = pingHistory.sorted()
        baselinePingMs = if (sortedList.isNotEmpty()) sortedList.first() else currentPing

        // Calculate Queue Delay = Loaded RTT - Baseline RTT
        queueDelayMs = (loadedPingMs - baselinePingMs).coerceAtLeast(0L)

        if (!config.autoAdjust) {
            shaperState = ShaperState.MAINTAIN
            return
        }

        val minCapBytes = config.minUploadCapKbps * 1024L
        val maxCapBytes = config.maxUploadCapKbps * 1024L

        when {
            queueDelayMs <= config.targetQueueDelayMs -> {
                // 0 - 30ms: Excellent queue delay -> Increase cap slowly (+25 KB/s)
                shaperState = ShaperState.NORMAL_RECOVER
                currentUploadCapBytesPerSec = min(maxCapBytes, currentUploadCapBytesPerSec + (25L * 1024L))
            }
            queueDelayMs <= 60L -> {
                // 30 - 60ms: Acceptable queue delay -> Maintain cap
                shaperState = ShaperState.MAINTAIN
            }
            queueDelayMs <= config.maxQueueDelayMs -> {
                // 60 - 100ms: Queue building up -> Reduce cap (-50 KB/s)
                shaperState = ShaperState.REDUCE
                currentUploadCapBytesPerSec = max(minCapBytes, currentUploadCapBytesPerSec - (50L * 1024L))
            }
            queueDelayMs <= config.criticalQueueDelayMs -> {
                // 100 - 200ms: High queue delay -> Reduce cap aggressively (-100 KB/s)
                shaperState = ShaperState.REDUCE_FAST
                currentUploadCapBytesPerSec = max(minCapBytes, currentUploadCapBytesPerSec - (100L * 1024L))
            }
            else -> {
                // > 200ms: Critical 5G/4G bufferbloat -> Protection Mode: Drop cap to 300 KB/s floor
                shaperState = ShaperState.PROTECTION_MODE
                currentUploadCapBytesPerSec = max(minCapBytes, 300L * 1024L)
                Logger.w(TAG, "PROTECTION MODE ACTIVATED: Queue Delay ${queueDelayMs}ms. Dropping upload cap to 300 KB/s")
            }
        }
    }

    /**
     * Consume upload token bucket. Fast-lane (Gaming/DNS/Small Control) packets bypass!
     */
    fun consumeUploadTokens(byteSize: Int, targetPort: Int) {
        if (!config.enabled) return

        // 1. Fast-Lane Traffic (DNS, Gaming Ports, or Small Control Packets <= 2048) -> Zero delay!
        if (targetPort == 53 || byteSize <= 2048 || targetPort in FAST_LANE_PORTS) {
            return
        }

        // 2. Refill Token Bucket
        refillTokens()

        // 3. Rate Limit Bulk Uploads
        val required = byteSize.toLong()
        val currentTokens = availableTokens.get()

        if (currentTokens < required) {
            val deficit = required - currentTokens
            val sleepNanos = (deficit * 1_000_000_000L) / max(1L, currentUploadCapBytesPerSec)
            val sleepMs = sleepNanos / 1_000_000L

            if (sleepMs in 1..200) {
                try {
                    Thread.sleep(sleepMs)
                } catch (_: InterruptedException) {}
            }
        }

        availableTokens.addAndGet(-required)
    }

    private fun refillTokens() {
        val nowNanos = System.nanoTime()
        val elapsedNanos = nowNanos - lastRefillTimeNanos
        if (elapsedNanos <= 0) return

        val cap = currentUploadCapBytesPerSec
        val tokensToAdd = (elapsedNanos * cap) / 1_000_000_000L

        if (tokensToAdd > 0) {
            availableTokens.updateAndGet { current ->
                min(cap * 2, current + tokensToAdd) // Max bucket capacity = 2 seconds of burst
            }
            lastRefillTimeNanos = nowNanos
        }
    }

    fun reset() {
        shaperState = ShaperState.IDLE
        currentUploadCapBytesPerSec = (config.initialUploadCapKbps * 1024L).coerceAtLeast(100L * 1024L)
        baselinePingMs = 0L
        loadedPingMs = 0L
        queueDelayMs = 0L
        pingHistory.clear()
        availableTokens.set(currentUploadCapBytesPerSec)
        lastRefillTimeNanos = System.nanoTime()
    }

    companion object {
        private const val TAG = "AdaptiveTrafficShaper"
    }
}
