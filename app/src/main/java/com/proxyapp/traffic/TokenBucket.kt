package com.proxyapp.traffic

/**
 * Precision Token Bucket for rate limiting.
 * Rate = bytes per second. Burst = max token capacity.
 */
class TokenBucket(
    initialRate: Long,
    private val burstSeconds: Double = 0.10
) {

    private var rate: Long = initialRate
    private var tokens: Double = 0.0
    private var lastUpdate: Long = System.nanoTime()

    @Synchronized
    fun setRate(newRate: Long) {
        rate = newRate
        if (rate <= 0) {
            tokens = 0.0
        } else {
            tokens = minOf(tokens, rate * burstSeconds)
        }
    }

    @Synchronized
    fun getRate(): Long = rate

    @Synchronized
    fun available(bytes: Int): Int {
        if (rate <= 0) return bytes // 0 = Unlimited

        val now = System.nanoTime()
        val elapsed = (now - lastUpdate) / 1_000_000_000.0
        lastUpdate = now

        val capacity = rate * burstSeconds
        tokens = minOf(capacity, tokens + elapsed * rate)

        if (tokens < 1.0) {
            return 0
        }

        val allowed = minOf(bytes.toDouble(), tokens).toInt()
        tokens -= allowed
        return allowed
    }
}
