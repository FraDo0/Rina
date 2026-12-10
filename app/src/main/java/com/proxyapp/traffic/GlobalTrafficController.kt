package com.proxyapp.traffic

import com.proxyapp.data.TrafficLimit

class GlobalTrafficController(
    limits: TrafficLimit
) {

    private val upload = RateLimiter(limits.uploadBytesPerSecond)
    private val download = RateLimiter(limits.downloadBytesPerSecond)

    fun updateLimits(limits: TrafficLimit) {
        upload.setRate(limits.uploadBytesPerSecond)
        download.setRate(limits.downloadBytesPerSecond)
    }

    suspend fun acquireUpload(bytes: Int) {
        upload.acquire(bytes)
    }

    suspend fun acquireDownload(bytes: Int) {
        download.acquire(bytes)
    }

    fun acquireUploadBlocking(bytes: Int) {
        upload.acquireBlocking(bytes)
    }

    fun acquireDownloadBlocking(bytes: Int) {
        download.acquireBlocking(bytes)
    }
}
