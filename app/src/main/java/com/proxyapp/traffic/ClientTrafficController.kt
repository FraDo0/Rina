package com.proxyapp.traffic

import com.proxyapp.data.TrafficLimit

class ClientTrafficController(
    initialLimits: TrafficLimit
) {

    private val upload = RateLimiter(initialLimits.uploadBytesPerSecond)
    private val download = RateLimiter(initialLimits.downloadBytesPerSecond)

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
