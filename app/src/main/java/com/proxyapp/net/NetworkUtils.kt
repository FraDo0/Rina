package com.proxyapp.net

import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.DhcpInfo
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.Build
import com.proxyapp.data.ProxyState
import com.proxyapp.util.Logger
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.util.Locale

/**
 * Network utilities — gateway IP discovery, port availability, tethering
 * detection, external IP lookup.
 */
object NetworkUtils {

    private const val TAG = "NetworkUtils"
    @Volatile private var cachedGatewayIp: String? = null

    fun resetGatewayIpCache() {
        cachedGatewayIp = null
    }

    fun gatewayIp(context: Context): String {
        cachedGatewayIp?.takeIf { it.isNotEmpty() && it != "0.0.0.0" }?.let { return it }
        val computed = computeGatewayIp(context)
        if (computed.isNotEmpty() && computed != "0.0.0.0") {
            cachedGatewayIp = computed
        }
        return computed
    }

    @Suppress("DEPRECATION")
    private fun computeGatewayIp(context: Context): String {
        // Strategy 1: walk network interfaces
        try {
            val ifaces = NetworkInterface.getNetworkInterfaces()?.toList() ?: emptyList()
            for (iface in ifaces) {
                if (!iface.isUp || iface.isLoopback) continue
                val name = iface.displayName?.lowercase() ?: continue
                val isTether = name.startsWith("ap") ||
                        name.startsWith("wlan") && isHotspotActive(context) ||
                        name.startsWith("rndis") ||         // USB tether NCM
                        name.startsWith("usb_rndis") ||
                        name.startsWith("eth") && isHotspotActive(context) ||
                        name.startsWith("p2p")
                if (!isTether) continue
                val addrs = iface.inetAddresses
                while (addrs.hasMoreElements()) {
                    val a = addrs.nextElement()
                    if (a is Inet4Address && !a.isLoopbackAddress) {
                        return a.hostAddress ?: continue
                    }
                }
            }
        } catch (e: Exception) {
            Logger.w(TAG, "iface walk failed: ${e.message}")
        }

        // Strategy 2: Wi-Fi manager
        try {
            val wifi = context.applicationContext
                .getSystemService(Context.WIFI_SERVICE) as? WifiManager
            val dhcp = wifi?.dhcpInfo ?: wifi?.connectionInfo?.let { info ->
                DhcpInfo().apply { ipAddress = info.ipAddress }
            }
            if (dhcp != null && dhcp.ipAddress != 0) {
                return intToIp(dhcp.ipAddress)
            }
        } catch (e: Exception) {
            Logger.w(TAG, "wifi mgr failed: ${e.message}")
        }

        // Strategy 3: ConnectivityManager active network
        try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE)
                as? ConnectivityManager ?: return "0.0.0.0"
            val active = cm.activeNetwork ?: return "0.0.0.0"
            val lp = cm.getLinkProperties(active) ?: return "0.0.0.0"
            lp.linkAddresses.firstOrNull { it.address is Inet4Address }
                ?.let { return it.address.hostAddress ?: "0.0.0.0" }
        } catch (e: Exception) {
            Logger.w(TAG, "cm failed: ${e.message}")
        }

        return "0.0.0.0"
    }

    /**
     * True if the Wi-Fi hotspot is currently active.  Uses reflection
     * because WifiManager.getWifiApState() is hidden.
     */
    fun isHotspotActive(context: Context): Boolean {
        return try {
            val wifi = context.applicationContext
                .getSystemService(Context.WIFI_SERVICE) as? WifiManager ?: return false
            val method = wifi.javaClass.getMethod("isWifiApEnabled")
            method.invoke(wifi) as? Boolean ?: false
        } catch (_: Exception) {
            // Fallback: check method "getWifiApState"
            try {
                val wifi = context.applicationContext
                    .getSystemService(Context.WIFI_SERVICE) as? WifiManager ?: return false
                val method = wifi.javaClass.getMethod("getWifiApState")
                val state = method.invoke(wifi) as? Int ?: return false
                // 10 = WIFI_AP_STATE_ENABLED, 12 = WIFI_AP_STATE_AP_STA_ENABLED
                state == 10 || state == 12 || state == 13
            } catch (_: Exception) {
                false
            }
        }
    }

    /**
     * True if any tethering interface is up.  We use this together with
     * [isHotspotActive] to detect USB / Bluetooth tethering as well.
     */
    fun isUsbTetheringActive(context: Context): Boolean {
        try {
            val ifaces = NetworkInterface.getNetworkInterfaces() ?: return false
            for (iface in ifaces) {
                if (!iface.isUp || iface.isLoopback) continue
                val name = iface.displayName?.lowercase() ?: continue
                if (name.startsWith("rndis") || name.startsWith("usb") ||
                    name.startsWith("ecm") || name.startsWith("ncm")) return true
            }
        } catch (_: Exception) {}
        return false
    }

    fun isTetheringActive(context: Context): Boolean =
        isHotspotActive(context) || isUsbTetheringActive(context)

    fun tetheringLabel(context: Context): String {
        val hotspot = isHotspotActive(context)
        val usb = isUsbTetheringActive(context)
        return when {
            hotspot && usb -> "USB_Tethering and WiFi_HotSpot"
            usb -> "USB_Tethering"
            hotspot -> "WiFi_HotSpot"
            else -> "Inactive"
        }
    }

    /**
     * Detect the kind of tethering currently active.
     */
    fun tetheringType(context: Context): ProxyState.TetheringType {
        if (isHotspotActive(context)) return ProxyState.TetheringType.WIFI_HOTSPOT
        try {
            val ifaces = NetworkInterface.getNetworkInterfaces() ?: return ProxyState.TetheringType.NONE
            for (iface in ifaces) {
                if (!iface.isUp || iface.isLoopback) continue
                val name = iface.displayName?.lowercase() ?: continue
                if (name.startsWith("rndis") || name.startsWith("usb")) return ProxyState.TetheringType.USB
                if (name.startsWith("bnep") || name.startsWith("bt")) return ProxyState.TetheringType.BLUETOOTH
                if (name.startsWith("eth")) return ProxyState.TetheringType.ETHERNET
            }
        } catch (_: Exception) {}
        return ProxyState.TetheringType.NONE
    }

    /**
     * Check whether Cellular (Mobile Data) is connected on the device.
     */
    fun isCellularDataAvailable(context: Context): Boolean {
        return try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
            val networks = cm.allNetworks
            for (net in networks) {
                val caps = cm.getNetworkCapabilities(net) ?: continue
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) &&
                    caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) {
                    return true
                }
            }
            false
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Query Cellular Carrier Name and Network Generation (5G NSA, 5G SA, 4G LTE, 3G, etc.).
     */
    fun getCellularCarrierName(context: Context): String {
        return try {
            val tm = context.getSystemService(Context.TELEPHONY_SERVICE) as? android.telephony.TelephonyManager
                ?: return "Cellular Carrier"

            val rawOperator = tm.networkOperatorName.ifEmpty { tm.simOperatorName.ifEmpty { "Cellular" } }
            val netTech = getCellularTechnology(context, tm)

            if (netTech.isNotEmpty()) "$rawOperator ($netTech)" else rawOperator
        } catch (_: Exception) {
            "Cellular Carrier"
        }
    }

    private fun getCellularTechnology(context: Context, tm: android.telephony.TelephonyManager): String {
        return try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            val activeNet = cm?.activeNetwork
            val caps = cm?.getNetworkCapabilities(activeNet)
            val isCellular = caps?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true

            if (!isCellular) return ""

            // 1. Check API 30+ TelephonyDisplayInfo for 5G NSA (Non-Standalone 5G)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                try {
                    val getDisplayInfoMethod = tm.javaClass.getMethod("getTelephonyDisplayInfo")
                    val displayInfo = getDisplayInfoMethod.invoke(tm)
                    if (displayInfo != null) {
                        val getOverrideTypeMethod = displayInfo.javaClass.getMethod("getOverrideNetworkType")
                        val overrideType = getOverrideTypeMethod.invoke(displayInfo) as Int
                        // OVERRIDE_NETWORK_TYPE_NR_NSA (3), OVERRIDE_NETWORK_TYPE_NR_ADVANCED (5), OVERRIDE_NETWORK_TYPE_NR_NSA_MMWAVE (4)
                        if (overrideType in 3..5) {
                            return "5G NSA"
                        }
                    }
                } catch (_: Exception) {}
            }

            // 2. Query Data Network Type if permission granted
            var networkType = android.telephony.TelephonyManager.NETWORK_TYPE_UNKNOWN
            try {
                if (context.checkSelfPermission(android.Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED) {
                    networkType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) tm.dataNetworkType else tm.networkType
                }
            } catch (_: Exception) {}

            when (networkType) {
                android.telephony.TelephonyManager.NETWORK_TYPE_NR -> "5G SA"
                android.telephony.TelephonyManager.NETWORK_TYPE_LTE -> "4G LTE"
                android.telephony.TelephonyManager.NETWORK_TYPE_HSPAP,
                android.telephony.TelephonyManager.NETWORK_TYPE_HSDPA,
                android.telephony.TelephonyManager.NETWORK_TYPE_UMTS -> "3G"
                android.telephony.TelephonyManager.NETWORK_TYPE_EDGE,
                android.telephony.TelephonyManager.NETWORK_TYPE_GPRS -> "2G"
                else -> "Cellular"
            }
        } catch (_: Exception) {
            "Cellular"
        }
    }

    /**
     * True if the given TCP port can be bound (i.e. is free).
     * Uses a try-with-resources ServerSocket.
     */
    fun isPortAvailable(port: Int): Boolean = try {
        ServerSocket(port).use { /* closed automatically */ }
        true
    } catch (e: Exception) {
        Logger.d(TAG, "port $port not available: ${e.message}")
        false
    }

    /**
     * Fetch external public IP address.
     */
    fun fetchExternalIp(): String = try {
        val url = java.net.URL("https://api.ipify.org")
        val conn = url.openConnection() as java.net.HttpURLConnection
        conn.connectTimeout = 5_000
        conn.readTimeout = 5_000
        conn.requestMethod = "GET"
        if (conn.responseCode == 200) {
            conn.inputStream.bufferedReader().readText().trim()
        } else ""
    } catch (e: Exception) {
        Logger.w(TAG, "fetchExternalIp failed: ${e.message}")
        ""
    }

    /**
     * Measure ping latency in milliseconds using a local PH endpoint to ensure accuracy. Returns -1 on error.
     */
    fun measurePing(): Long = try {
        val start = System.currentTimeMillis()
        val url = java.net.URL("https://www.google.com.ph")
        val conn = url.openConnection() as java.net.HttpURLConnection
        conn.setRequestProperty("User-Agent", "Mozilla/5.0")
        conn.connectTimeout = 3_000
        conn.readTimeout = 3_000
        conn.requestMethod = "HEAD"
        conn.responseCode
        System.currentTimeMillis() - start
    } catch (_: Exception) {
        -1L
    }

    /**
     * Measure download speed in Mbps using a highly reliable CDN test file.
     * Respects the isActive() cancellation callback.
     */
    fun measureDownloadSpeed(isActive: () -> Boolean, onProgress: (Float) -> Unit): Float = try {
        val downloadUrl = java.net.URL("https://cachefly.cachefly.net/10mb.test")
        val conn = downloadUrl.openConnection() as java.net.HttpURLConnection
        conn.setRequestProperty("User-Agent", "Mozilla/5.0")
        conn.connectTimeout = 5_000
        conn.readTimeout = 5_000
        val start = System.currentTimeMillis()
        var lastUpdate = start
        var totalBytes = 0L
        if (conn.responseCode == 200) {
            conn.inputStream.use { input ->
                val buf = ByteArray(65536)
                // Timeout internally after 15 seconds to prevent hanging
                while (isActive() && System.currentTimeMillis() - start < 15_000) {
                    val n = input.read(buf)
                    if (n < 0) break
                    totalBytes += n
                    val now = System.currentTimeMillis()
                    if (now - lastUpdate > 150) {
                        val durationSec = (now - start) / 1000f
                        if (durationSec > 0f) {
                            onProgress((totalBytes * 8f) / (durationSec * 1_000_000f))
                        }
                        lastUpdate = now
                    }
                }
            }
        }
        val durationSec = (System.currentTimeMillis() - start) / 1000f
        if (durationSec > 0f) ((totalBytes * 8f) / (durationSec * 1_000_000f)) else 0f
    } catch (e: Exception) {
        Logger.w(TAG, "download speedtest failed: ${e.message}")
        0f
    }

    /**
     * Measure upload speed in Mbps. 
     * Respects the isActive() cancellation callback.
     */
    fun measureUploadSpeed(isActive: () -> Boolean, onProgress: (Float) -> Unit): Float = try {
        val uploadUrl = java.net.URL("https://speed.cloudflare.com/__up")
        val conn = uploadUrl.openConnection() as java.net.HttpURLConnection
        conn.setRequestProperty("User-Agent", "Mozilla/5.0")
        conn.doOutput = true
        conn.requestMethod = "POST"
        conn.setChunkedStreamingMode(128 * 1024)
        conn.connectTimeout = 5_000
        conn.readTimeout = 5_000
        val payload = ByteArray(128 * 1024) { 0x41.toByte() } // 128KB payload chunk
        val start = System.currentTimeMillis()
        var lastUpdate = start
        var totalBytes = 0L
        conn.outputStream.use { out ->
            // Upload chunks for max 12 seconds
            while (isActive() && System.currentTimeMillis() - start < 12_000) { 
                out.write(payload)
                out.flush()
                totalBytes += payload.size
                val now = System.currentTimeMillis()
                if (now - lastUpdate > 150) {
                    val durationSec = (now - start) / 1000f
                    if (durationSec > 0f) {
                        onProgress((totalBytes * 8f) / (durationSec * 1_000_000f))
                    }
                    lastUpdate = now
                }
            }
        }
        val durationSec = (System.currentTimeMillis() - start) / 1000f
        if (durationSec > 0f) ((totalBytes * 8f) / (durationSec * 1_000_000f)) else 0f
    } catch (e: Exception) {
        Logger.w(TAG, "upload speedtest failed: ${e.message}")
        0f
    }

    /**
     * Quick test: can we reach the internet through a direct HTTP request?
     */
    @Suppress("unused")
    fun hasInternet(context: Context): Boolean {
        return try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE)
                as? ConnectivityManager ?: return false
            val active = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(active) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        } catch (_: Exception) {
            false
        }
    }

    // ------------------------------------------------------------------

    private fun intToIp(i: Int): String =
        String.format(
            Locale.US,
            "%d.%d.%d.%d",
            i and 0xFF,
            (i ushr 8) and 0xFF,
            (i ushr 16) and 0xFF,
            (i ushr 24) and 0xFF
        )

    /**
     * Best-effort ARP table lookup for client MAC address from /proc/net/arp.
     */
    fun getMacForIp(ip: String): String = try {
        val file = java.io.File("/proc/net/arp")
        if (file.exists()) {
            file.useLines { lines ->
                for (line in lines) {
                    val parts = line.split("\\s+".toRegex())
                    if (parts.size >= 4 && parts[0] == ip) {
                        val mac = parts[3]
                        if (mac != "00:00:00:00:00:00") return mac.uppercase()
                    }
                }
            }
        }
        ""
    } catch (_: Exception) { "" }
}

/**
 * Tiny abstraction around TetheringManager so the rest of the app can avoid
 * reflection on every check.
 */
class TetheringDetector(private val context: Context) {

    data class State(
        val active: Boolean,
        val label: String,
        val gatewayIp: String
    )

    fun snapshot(): State = State(
        active = NetworkUtils.isTetheringActive(context),
        label = NetworkUtils.tetheringLabel(context),
        gatewayIp = NetworkUtils.gatewayIp(context)
    )

    /**
     * Block the calling thread until tethering becomes active (or timeout).
     * Used by [com.proxyapp.service.ProxyService] when autoStart is enabled
     * and the user toggles the hotspot.
     */
    @Suppress("unused")
    fun waitForTethering(timeoutMs: Long): Boolean {
        val start = System.currentTimeMillis()
        while (System.currentTimeMillis() - start < timeoutMs) {
            if (NetworkUtils.isTetheringActive(context)) return true
            Thread.sleep(500)
        }
        return false
    }
}
