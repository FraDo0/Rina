package com.proxyapp.data

import com.google.gson.annotations.SerializedName
import java.util.concurrent.atomic.AtomicLong

/**
 * Represents a client device connected or known to the proxy app.
 * Identity is tied to a permanent UUID + hardware ECDSA public key, with ARP MAC fallback.
 */
data class ClientDevice(
    @SerializedName("id") val id: String,
    @SerializedName("publicKey") var publicKey: String? = null,
    @SerializedName("appVersion") var appVersion: String? = null,
    @SerializedName("macAddress") var macAddress: String? = null,
    @SerializedName("ipAddress") var ipAddress: String,
    @SerializedName("hostname") var hostname: String? = null,
    @SerializedName("displayName") var displayName: String? = null,

    // Per-device rate limits in bytes/sec (0 = Unlimited)
    @SerializedName("uploadLimit") var uploadLimit: Long = 0L,
    @SerializedName("downloadLimit") var downloadLimit: Long = 0L,

    // Connection state
    @SerializedName("connected") var connected: Boolean = true,
    @SerializedName("lastSeen") var lastSeen: Long = System.currentTimeMillis()
) {
    // Atomic session traffic statistics
    @Transient val uploadBytes = AtomicLong(0L)
    @Transient val downloadBytes = AtomicLong(0L)
    @Transient @Volatile var uploadSpeed: Long = 0L
    @Transient @Volatile var downloadSpeed: Long = 0L
    @Transient @Volatile var lastTickUploaded: Long = 0L
    @Transient @Volatile var lastTickDownloaded: Long = 0L

    val name: String
        get() = displayName?.ifEmpty { null }
            ?: hostname?.ifEmpty { null }
            ?: macAddress?.ifEmpty { null }
            ?: ipAddress
}

enum class GtlPreset { BALANCED, GAMING, NORMAL, CUSTOM }

data class TrafficLimit(
    val uploadBytesPerSecond: Long = 0L,   // 0 = Unlimited
    val downloadBytesPerSecond: Long = 0L  // 0 = Unlimited
)

data class GlobalTrafficSettings(
    val preset: GtlPreset = GtlPreset.NORMAL,
    val limits: TrafficLimit = TrafficLimit(
        uploadBytesPerSecond = 0L,  // 0 = Unlimited default
        downloadBytesPerSecond = 0L // 0 = Unlimited default
    ),
    val fairSharing: Boolean = true
)
