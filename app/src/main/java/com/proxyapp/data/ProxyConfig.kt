package com.proxyapp.data

import com.google.gson.annotations.SerializedName

/**
 * Overall proxy configuration persisted in DataStore / SharedPreferences.
 * Mutable through the Settings screen and Sidebar options.
 */
data class ProxyConfig(
    @SerializedName("serverMode") val serverMode: ServerMode = ServerMode.BOTH,
    @SerializedName("httpPort") val httpPort: Int = 8080,
    @SerializedName("socks5Port") val socks5Port: Int = 1080,

    // Authentication
    @SerializedName("authEnabled") val authEnabled: Boolean = false,
    @SerializedName("authUsername") val authUsername: String = "",
    @SerializedName("authPassword") val authPassword: String = "",

    // Access control
    @SerializedName("accessMode") val accessMode: AccessMode = AccessMode.ALLOW_ALL,
    @SerializedName("allowedIps") val allowedIps: List<String> = emptyList(),
    @SerializedName("blockedIps") val blockedIps: List<String> = emptyList(),

    // DNS
    @SerializedName("dnsMode") val dnsMode: DnsMode = DnsMode.GOOGLE,
    @SerializedName("customDns") val customDns: String = "8.8.8.8",

    // IPv6
    @SerializedName("ipv6Enabled") val ipv6Enabled: Boolean = false,

    // Background behavior & Refresh
    @SerializedName("wakeLockEnabled") val wakeLockEnabled: Boolean = true,
    @SerializedName("autoStartOnTether") val autoStartOnTether: Boolean = false,
    @SerializedName("logDomains") val logDomains: Boolean = false,
    @SerializedName("autoRefreshIntervalSec") val autoRefreshIntervalSec: Int = 10,
    @SerializedName("pingRefreshMode") val pingRefreshMode: PingRefreshMode = PingRefreshMode.SOFT,

    // Direct Mobile Data Routing (Cellular Bypass)
    @SerializedName("forceMobileData") val forceMobileData: Boolean = true,

    // UI Theme Mode (Onyx Gold Default, Paper Mono Light)
    @SerializedName("appThemeMode") val appThemeMode: AppThemeMode = AppThemeMode.ONYX_GOLD,

    // IP Privacy Toggle (Default Hidden)
    @SerializedName("hideIpAddresses") val hideIpAddresses: Boolean = true,

    // Adaptive Low-Latency Traffic Shaper & Upload Limiter
    @SerializedName("shaperConfig") val shaperConfig: ShaperConfig = ShaperConfig(),

    // Upstream
    @SerializedName("upstreamEnabled") val upstreamEnabled: Boolean = false,
    @SerializedName("upstream") val upstream: UpstreamConfig = UpstreamConfig(),

    // Site Filtering (Whitelist / Blacklist)
    @SerializedName("filterMode") val filterMode: FilterMode = FilterMode.OFF,

    // Active profile
    @SerializedName("activeProfileId") val activeProfileId: String = "normal"
) {
    enum class AppThemeMode { ONYX_GOLD, PAPER_MONO }
    enum class PingRefreshMode { AGGRESSIVE, MILD, SOFT, OFF }
    enum class ServerMode { BOTH, HTTP_ONLY, SOCKS5_ONLY }
    enum class AccessMode { ALLOW_ALL, ALLOW_LIST, BLOCK_LIST }
    enum class DnsMode { LOCAL, GOOGLE, CLOUDFLARE, QUAD9, ADGUARD, THROUGH_SOCKS5, CUSTOM }
    enum class FilterMode { OFF, BLACKLIST, WHITELIST }
}

/**
 * Adaptive Upload Control & SQM Latency Shaper Configuration.
 */
data class ShaperConfig(
    @SerializedName("enabled") val enabled: Boolean = true,
    @SerializedName("initialUploadCapKbps") val initialUploadCapKbps: Int = 700, // 700 KB/s starting point
    @SerializedName("minUploadCapKbps") val minUploadCapKbps: Int = 100,     // 100 KB/s floor
    @SerializedName("maxUploadCapKbps") val maxUploadCapKbps: Int = 3000,    // 3000 KB/s ceiling
    @SerializedName("targetQueueDelayMs") val targetQueueDelayMs: Long = 30L, // 30 ms target
    @SerializedName("maxQueueDelayMs") val maxQueueDelayMs: Long = 100L,     // 100 ms max
    @SerializedName("criticalQueueDelayMs") val criticalQueueDelayMs: Long = 200L, // 200 ms critical
    @SerializedName("autoAdjust") val autoAdjust: Boolean = true,
    @SerializedName("gradualRecovery") val gradualRecovery: Boolean = true
)

/**
 * Upstream proxy configuration.  When [enabled] is true the proxy chains
 * every outbound connection through this upstream instead of going direct.
 */
data class UpstreamConfig(
    @SerializedName("type") val type: Type = Type.NONE,
    @SerializedName("host") val host: String = "",
    @SerializedName("port") val port: Int = 1080,
    @SerializedName("username") val username: String = "",
    @SerializedName("password") val password: String = "",
    /**
     * Optional second hop.  When non-null and [type] is not NONE, the chain is
     *
     *     client -> local HTTP/SOCKS5 -> upstream -> secondHop -> internet
     */
    @SerializedName("secondHop") val secondHop: SecondHop? = null
) {
    enum class Type { NONE, SOCKS5, HTTP }

    data class SecondHop(
        @SerializedName("type") val type: Type,
        @SerializedName("host") val host: String,
        @SerializedName("port") val port: Int,
        @SerializedName("username") val username: String = "",
        @SerializedName("password") val password: String = ""
    )
}
