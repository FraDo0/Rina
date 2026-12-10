package com.proxyapp.traffic

import kotlinx.coroutines.delay

/**
 * Coroutine-based Rate Limiter.
 * Uses TokenBucket and non-blocking coroutine/thread delay instead of busy-looping.
 * Bypasses all delays completely when rate is 0 (Unlimited raw speed mode).
 */
class RateLimiter(
    initialRate: Long
) {

    private val bucket = TokenBucket(initialRate)

    fun setRate(rate: Long) {
        bucket.setRate(rate)
    }

    fun getRate(): Long = bucket.getRate()

    suspend fun acquire(bytes: Int) {
        if (bytes <= 0 || bucket.getRate() <= 0L) return // 0 = Unlimited: Instant zero-overhead bypass

        var remaining = bytes
        while (remaining > 0) {
            val allowed = bucket.available(remaining)
            if (allowed > 0) {
                remaining -= allowed
                if (remaining <= 0) break
            }

            val rate = bucket.getRate()
            if (rate <= 0) return // Unlimited

            val waitMs = ((remaining.toDouble() / rate.toDouble()) * 1000.0)
                .toLong()
                .coerceIn(1L, 100L)

            delay(waitMs)
        }
    }

    /** Thread-blocking acquire for Java / Thread calls */
    fun acquireBlocking(bytes: Int) {
        if (bytes <= 0 || bucket.getRate() <= 0L) return // 0 = Unlimited: Instant zero-overhead bypass

        var remaining = bytes
        while (remaining > 0) {
            val allowed = bucket.available(remaining)
            if (allowed > 0) {
                remaining -= allowed
                if (remaining <= 0) break
            }

            val rate = bucket.getRate()
            if (rate <= 0) return

            val waitMs = ((remaining.toDouble() / rate.toDouble()) * 1000.0)
                .toLong()
                .coerceIn(1L, 100L)

            try {
                Thread.sleep(waitMs)
            } catch (_: InterruptedException) {
                break
            }
        }
    }
}
