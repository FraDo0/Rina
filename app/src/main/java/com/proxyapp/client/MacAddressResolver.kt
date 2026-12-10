package com.proxyapp.client

import com.proxyapp.net.NetworkUtils

/**
 * Best-effort MAC address resolver using Android's system neighbor/ARP table.
 * Does not perform aggressive network scanning.
 */
class MacAddressResolver {

    fun resolve(ipAddress: String): String? {
        if (ipAddress.isEmpty() || ipAddress == "127.0.0.1" || ipAddress == "0.0.0.0") {
            return null
        }
        val mac = NetworkUtils.getMacForIp(ipAddress)
        return if (mac.isNotEmpty() && mac != "00:00:00:00:00:00") mac.uppercase() else null
    }
}
