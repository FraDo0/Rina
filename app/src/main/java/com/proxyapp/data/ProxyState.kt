package com.proxyapp.data

import java.util.concurrent.atomic.AtomicLong

/**
 * A connected client device. Updated live by the proxy engine.
 *
 * @param ip          client IP, e.g. "192.168.43.123"
 * @param hostname    best-effort reverse DNS, or "" if unknown
 * @param macAddress  MAC address from ARP table if available
 * @param alias       User-defined device nickname/alias
 * @param connectTime epoch millis when the client first connected
 * @param lastActive  epoch millis of most recent byte transferred
 */
data class ClientInfo(
    val ip: String,
    val hostname: String = "",
    val macAddress: String = "",
    val alias: String = "",
    val connectTime: Long,
    @Volatile var lastActive: Long = connectTime,
    val uploaded: AtomicLong = AtomicLong(0),
    val downloaded: AtomicLong = AtomicLong(0),
    @Volatile var uploadSpeed: Long = 0,
    @Volatile var downloadSpeed: Long = 0,
    @Volatile var lastTickUploaded: Long = 0,
    @Volatile var lastTickDownloaded: Long = 0,
    val connectionCount: Int = 1
) {
    fun displayName(): String = alias.ifEmpty { hostname.ifEmpty { ip } }
    fun totalBytes(): Long = uploaded.get() + downloaded.get()

    override fun equals(other: Any?): Boolean =
        other is ClientInfo && other.ip == ip

    override fun hashCode(): Int = ip.hashCode()
}

/**
 * Snapshot of the proxy state used to drive the UI.
 */
data class ProxyState(
    val running: Boolean = false,
    val starting: Boolean = false,
    val httpAddress: String = "",
    val socks5Address: String = "",
    val clients: List<ClientInfo> = emptyList(),
    val totalUploaded: Long = 0L,
    val totalDownloaded: Long = 0L,
    val uploadSpeed: Long = 0L,       // bytes/sec
    val downloadSpeed: Long = 0L,     // bytes/sec
    val tetheringActive: Boolean = false,
    val tetheringLabel: String = "Inactive",
    val gatewayIp: String = "",
    val externalIp: String = "",
    val cellularActive: Boolean = false,
    val cellularInterface: String = "",
    val cellularIp: String = "",
    val carrierName: String = "",
    val livePingMs: Long? = null,
    val uploadCapKbps: Int = 700,
    val baselinePingMs: Long = 0L,
    val queueDelayMs: Long = 0L,
    val shaperState: String = "IDLE",
    val interfaceDiagnostics: List<com.proxyapp.traffic.InterfaceDiagnostics> = emptyList(),
    val congestingInterface: com.proxyapp.traffic.TetheringInterface = com.proxyapp.traffic.TetheringInterface.UNKNOWN,
    val lastError: String? = null,
    val lastRefreshedTime: Long = System.currentTimeMillis()
) {
    enum class TetheringType { NONE, WIFI_HOTSPOT, USB, BLUETOOTH, ETHERNET }
}
