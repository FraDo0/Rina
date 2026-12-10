package com.proxyapp.traffic

import java.net.Inet4Address
import java.net.NetworkInterface

enum class TetheringInterface {
    WIFI_HOTSPOT,
    USB_TETHERING,
    UNKNOWN
}

/**
 * Dynamic Interface Classifier for Tethering Connections.
 * Classifies client IPs and interfaces into Wi-Fi Hotspot vs USB Tethering
 * without hardcoding device-specific interface names.
 */
object InterfaceClassifier {

    fun classifyIp(ipAddress: String): TetheringInterface {
        if (ipAddress.isBlank() || ipAddress == "127.0.0.1" || ipAddress == "0.0.0.0") {
            return TetheringInterface.UNKNOWN
        }

        // Subnet check for standard Android Hotspot vs USB Tethering
        val parts = ipAddress.split(".")
        if (parts.size == 4) {
            val p0 = parts[0].toIntOrNull() ?: 0
            val p1 = parts[1].toIntOrNull() ?: 0
            val p2 = parts[2].toIntOrNull() ?: 0

            // USB Tethering standard subnets
            if (p0 == 192 && p1 == 168 && (p2 == 42 || p2 == 50 || p2 == 44)) {
                return TetheringInterface.USB_TETHERING
            }
            if (p0 == 172 && p1 == 20 && p2 == 10) { // iOS / USB tethering variant
                return TetheringInterface.USB_TETHERING
            }

            // Wi-Fi Hotspot standard subnets
            if (p0 == 192 && p1 == 168 && (p2 == 43 || p2 == 49 || p2 == 48)) {
                return TetheringInterface.WIFI_HOTSPOT
            }
            if (p0 == 10 && (p1 in 0..255)) {
                return TetheringInterface.WIFI_HOTSPOT
            }
        }

        // Fallback: Scan active system network interfaces
        return try {
            val interfaces = NetworkInterface.getNetworkInterfaces()?.toList() ?: emptyList()
            for (iface in interfaces) {
                if (!iface.isUp || iface.isLoopback) continue
                val name = (iface.displayName ?: iface.name).lowercase()

                val addrs = iface.inetAddresses.toList()
                if (addrs.any { it is Inet4Address && it.hostAddress == ipAddress }) {
                    return when {
                        name.startsWith("rndis") || name.startsWith("usb") ||
                        name.startsWith("ncm") || name.startsWith("eth") -> TetheringInterface.USB_TETHERING

                        name.startsWith("wlan") || name.startsWith("ap") ||
                        name.startsWith("p2p") || name.startsWith("softap") -> TetheringInterface.WIFI_HOTSPOT

                        else -> TetheringInterface.UNKNOWN
                    }
                }
            }
            TetheringInterface.UNKNOWN
        } catch (_: Exception) {
            TetheringInterface.UNKNOWN
        }
    }
}
