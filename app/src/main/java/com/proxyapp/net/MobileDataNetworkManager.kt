package com.proxyapp.net

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.telephony.TelephonyManager
import com.proxyapp.util.Logger
import java.io.IOException
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.Socket

/**
 * Manages explicit acquisition and socket binding for Mobile Data (Cellular) connections.
 *
 * On Android, when Wi-Fi Hotspot or USB Tethering is active, or when Wi-Fi and Cellular
 * networks are simultaneously present, standard process sockets default to the primary
 * network interface. This class forces proxy outbound target sockets and DNS lookups
 * to bind directly to the Cellular network (TRANSPORT_CELLULAR).
 */
class MobileDataNetworkManager(private val context: Context) {

    private val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager

    @Volatile
    var cellularNetwork: Network? = null
        private set

    @Volatile
    var isCellularAvailable: Boolean = false
        private set

    @Volatile
    var activeInterfaceName: String = ""
        private set

    @Volatile
    var activeCellularIp: String = ""
        private set

    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var requesting: Boolean = false

    @Synchronized
    fun start() {
        if (requesting || cm == null) return
        requesting = true

        try {
            val builder = NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_CELLULAR)
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)

            val request = builder.build()

            val cb = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    cellularNetwork = network
                    isCellularAvailable = true
                    updateCellularNetworkInfo(network)
                    Logger.i(TAG, "Cellular / Mobile Data network available: $network (iface: $activeInterfaceName, ip: $activeCellularIp)")
                }

                override fun onLost(network: Network) {
                    if (cellularNetwork == network) {
                        cellularNetwork = null
                        isCellularAvailable = false
                        activeInterfaceName = ""
                        activeCellularIp = ""
                        Logger.w(TAG, "Cellular / Mobile Data network lost")
                    }
                }

                override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                    if (cellularNetwork == network) {
                        updateCellularNetworkInfo(network)
                    }
                }
            }

            networkCallback = cb
            cm.requestNetwork(request, cb)
            Logger.i(TAG, "Requested explicit Cellular (Mobile Data) network binding")
        } catch (e: Exception) {
            Logger.e(TAG, "Failed to request cellular network: ${e.message}", e)
            fallbackScanCellularNetwork()
        }
    }

    @Synchronized
    fun stop() {
        if (!requesting) return
        requesting = false
        networkCallback?.let {
            try {
                cm?.unregisterNetworkCallback(it)
            } catch (e: Exception) {
                Logger.w(TAG, "Error unregistering cellular callback: ${e.message}")
            }
        }
        networkCallback = null
        cellularNetwork = null
        isCellularAvailable = false
        activeInterfaceName = ""
        activeCellularIp = ""
        Logger.i(TAG, "Stopped explicit Cellular network manager")
    }

    /**
     * Binds a standard TCP socket directly to the Cellular network.
     * Sets socket options to eliminate cross-interface tethering latency contention.
     * MUST be called before socket.connect().
     */
    fun bindSocket(socket: Socket) {
        try {
            socket.tcpNoDelay = true
            socket.reuseAddress = true
            socket.setSoLinger(false, 0)
        } catch (_: Exception) {}

        val net = cellularNetwork
        if (net != null) {
            try {
                net.bindSocket(socket)
                Logger.d(TAG, "Bound TCP socket to Cellular network ($net)")
            } catch (e: Exception) {
                Logger.w(TAG, "Failed to bind TCP socket to Cellular network: ${e.message}")
            }
        }
    }

    /**
     * Binds a UDP datagram socket directly to the Cellular network.
     */
    fun bindSocket(socket: DatagramSocket) {
        val net = cellularNetwork
        if (net != null) {
            try {
                net.bindSocket(socket)
                Logger.d(TAG, "Bound UDP socket to Cellular network ($net)")
            } catch (e: Exception) {
                Logger.w(TAG, "Failed to bind UDP socket to Cellular network: ${e.message}")
            }
        }
    }

    /**
     * Resolves DNS hostnames directly through the Cellular network.
     */
    fun resolveDns(hostname: String): String? {
        val net = cellularNetwork ?: return null
        return try {
            val addresses = net.getAllByName(hostname)
            addresses.firstOrNull { it is Inet4Address }?.hostAddress
                ?: addresses.firstOrNull()?.hostAddress
        } catch (e: Exception) {
            Logger.d(TAG, "Cellular DNS resolve failed for $hostname: ${e.message}")
            null
        }
    }

    /**
     * Carrier display name (e.g., "Verizon", "T-Mobile", "AT&T", "Globe", "Smart").
     */
    fun getCarrierName(): String {
        return try {
            val tm = context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
            val name = tm?.networkOperatorName
            if (!name.isNullOrBlank()) name else tm?.simOperatorName ?: "Cellular Carrier"
        } catch (_: Exception) {
            "Cellular Carrier"
        }
    }

    private fun updateCellularNetworkInfo(network: Network) {
        val cm = cm ?: return
        try {
            val lp = cm.getLinkProperties(network)
            if (lp != null) {
                activeInterfaceName = lp.interfaceName ?: ""
                val ip = lp.linkAddresses.firstOrNull { it.address is Inet4Address }?.address?.hostAddress
                if (ip != null) activeCellularIp = ip
            }
        } catch (e: Exception) {
            Logger.w(TAG, "Failed to query cellular link properties: ${e.message}")
        }

        if (activeCellularIp.isEmpty()) {
            fallbackScanCellularNetwork()
        }
    }

    private fun fallbackScanCellularNetwork() {
        try {
            val ifaces = NetworkInterface.getNetworkInterfaces()?.toList() ?: emptyList()
            for (iface in ifaces) {
                if (!iface.isUp || iface.isLoopback) continue
                val name = iface.displayName?.lowercase() ?: continue
                // Cellular interfaces on Android typically start with rmnet, pdp, ccmni, wwan, mss, radio, clat
                if (name.startsWith("rmnet") || name.startsWith("pdp") ||
                    name.startsWith("ccmni") || name.startsWith("wwan") ||
                    name.startsWith("mss") || name.startsWith("radio") ||
                    name.startsWith("clat") || name.startsWith("seth")) {
                    val addrs = iface.inetAddresses
                    while (addrs.hasMoreElements()) {
                        val a = addrs.nextElement()
                        if (a is Inet4Address && !a.isLoopbackAddress) {
                            activeInterfaceName = iface.displayName
                            activeCellularIp = a.hostAddress ?: ""
                            isCellularAvailable = true
                            return
                        }
                    }
                }
            }
        } catch (_: Exception) {}
    }

    companion object {
        private const val TAG = "MobileDataNetManager"
    }
}
