package com.proxyapp.client

import com.proxyapp.data.ClientDevice
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Manages connected and saved client devices.
 * Bridges detected client connections with traffic control limits, MAC addresses,
 * cryptographic public keys (ECDSA P-256), custom display names, and persistent IDs.
 *
 * Enforces strict deduplication by UUID / Public Key, MAC address, and IP address.
 */
class ClientManager {

    private val clients = ConcurrentHashMap<String, ClientDevice>()
    private val macResolver = MacAddressResolver()

    /**
     * Snapshot of all devices with strict deduplication by UUID, MAC and IP address.
     */
    fun getAll(): List<ClientDevice> {
        val all = clients.values.toList()

        // 1. Deduplicate by MAC address (merge devices sharing the same MAC)
        val withMac = all.filter { !it.macAddress.isNullOrBlank() }
            .groupBy { normalizeMac(it.macAddress!!) }
            .values
            .map { group ->
                // Keep the most recently active/connected instance
                group.maxByOrNull { (if (it.connected) 10_000_000_000_000L else 0L) + it.lastSeen }!!
            }

        val withoutMac = all.filter { it.macAddress.isNullOrBlank() }

        // 2. Combine and deduplicate by IP (ensure 1 connected device per IP)
        val combined = (withMac + withoutMac).sortedWith(
            compareByDescending<ClientDevice> { it.connected }
                .thenByDescending { it.lastSeen }
        )

        val seenIps = mutableSetOf<String>()
        val result = mutableListOf<ClientDevice>()

        for (dev in combined) {
            if (dev.connected && dev.ipAddress.isNotEmpty()) {
                if (seenIps.contains(dev.ipAddress)) {
                    // Duplicate IP connected -> mark older record offline
                    result.add(dev.copy(connected = false))
                } else {
                    seenIps.add(dev.ipAddress)
                    result.add(dev)
                }
            } else {
                result.add(dev)
            }
        }

        return result.distinctBy { it.id }.sortedWith(
            compareByDescending<ClientDevice> { it.connected }
                .thenBy { it.name }
        )
    }

    fun findById(id: String): ClientDevice? {
        return clients[id]
    }

    fun findByIp(ip: String): ClientDevice? {
        return clients.values.firstOrNull { it.ipAddress == ip && it.connected }
            ?: clients.values.firstOrNull { it.ipAddress == ip }
    }

    fun findByMac(mac: String): ClientDevice? {
        val normalized = normalizeMac(mac)
        return clients.values.firstOrNull {
            it.macAddress?.let(::normalizeMac) == normalized
        }
    }

    /**
     * Called every second by ProxyService to calculate rolling per-device speeds
     * and update online/offline connection state.
     */
    fun tickClientSpeeds() {
        val now = System.currentTimeMillis()
        for (device in clients.values) {
            val upTotal = device.uploadBytes.get()
            val downTotal = device.downloadBytes.get()
            val upDelta = upTotal - device.lastTickUploaded
            val downDelta = downTotal - device.lastTickDownloaded
            device.uploadSpeed = if (upDelta > 0) upDelta else 0L
            device.downloadSpeed = if (downDelta > 0) downDelta else 0L
            device.lastTickUploaded = upTotal
            device.lastTickDownloaded = downTotal

            if (upDelta > 0 || downDelta > 0) {
                device.lastSeen = now
                device.connected = true
            } else if (now - device.lastSeen > 3_000L) { // 3-second live idle timeout for instant offline detection
                device.connected = false
            }
        }
    }

    fun touchActivity(ip: String) {
        val now = System.currentTimeMillis()
        findByIp(ip)?.let {
            it.lastSeen = now
            it.connected = true
        }
    }

    /**
     * Register or update client identity with permanent UUID, ECDSA public key, device name, and IP.
     * Automatically handles IP address changes seamlessly without duplicating device records.
     */
    fun registerCryptoClient(
        clientId: String,
        publicKeyBase64: String?,
        deviceName: String?,
        appVersion: String?,
        ipAddress: String
    ): ClientDevice {
        val now = System.currentTimeMillis()
        val mac = macResolver.resolve(ipAddress)?.let(::normalizeMac)

        // Find existing record by clientId, or by MAC, or by IP
        val existing = clients[clientId] ?: mac?.let { findByMac(it) } ?: findByIp(ipAddress)

        // Evict any stale record occupying this IP address
        clients.values.filter { it.ipAddress == ipAddress && it.id != clientId }.forEach { stale ->
            stale.ipAddress = ""
            stale.connected = false
        }

        if (existing != null) {
            existing.ipAddress = ipAddress
            if (!publicKeyBase64.isNullOrBlank()) existing.publicKey = publicKeyBase64
            if (!deviceName.isNullOrBlank()) existing.displayName = deviceName
            if (!appVersion.isNullOrBlank()) existing.appVersion = appVersion
            if (mac != null) existing.macAddress = mac
            existing.connected = true
            existing.lastSeen = now

            if (existing.id != clientId) {
                // Re-key under persistent clientId
                clients.remove(existing.id)
                val updated = existing.copy(id = clientId, ipAddress = ipAddress, connected = true, lastSeen = now)
                clients[clientId] = updated
                return updated
            }
            return existing
        }

        val newDevice = ClientDevice(
            id = clientId,
            publicKey = publicKeyBase64,
            appVersion = appVersion,
            macAddress = mac,
            ipAddress = ipAddress,
            displayName = deviceName,
            connected = true,
            lastSeen = now
        )

        clients[clientId] = newDevice
        return newDevice
    }

    /**
     * Register or update a connected client device by IP, resolving MAC if available.
     * Guarantees single-record representation per device and cleans up temporary duplicates.
     */
    fun register(
        ip: String,
        macInput: String? = null,
        hostname: String? = null
    ): ClientDevice {
        val resolvedMac = macInput?.takeIf { it.isNotBlank() } ?: macResolver.resolve(ip)
        val mac = resolvedMac?.let(::normalizeMac)

        // 1. Try finding by MAC first
        var existing = mac?.let { findByMac(it) }

        // 2. If not found by MAC, try finding by IP
        if (existing == null) {
            existing = findByIp(ip)
        }

        val now = System.currentTimeMillis()

        if (existing != null) {
            // Clean up any stale record claiming the same IP with a different ID
            clients.values.filter { it.ipAddress == ip && it.id != existing.id }.forEach { stale ->
                stale.ipAddress = ""
                stale.connected = false
            }

            existing.ipAddress = ip
            if (mac != null) {
                existing.macAddress = mac
                // Upgrade ID to mac:<MAC> if it was previously client:<uuid>
                if (!existing.id.startsWith("mac:")) {
                    val newId = "mac:$mac"
                    clients.remove(existing.id)
                    val upgraded = existing.copy(id = newId, macAddress = mac, ipAddress = ip, connected = true, lastSeen = now)
                    clients[newId] = upgraded
                    return upgraded
                }
            }
            if (!hostname.isNullOrBlank()) existing.hostname = hostname
            existing.connected = true
            existing.lastSeen = now
            return existing
        }

        // Clean up any stale record claiming the same IP
        clients.values.filter { it.ipAddress == ip }.forEach { stale ->
            stale.ipAddress = ""
            stale.connected = false
        }

        val newId = createClientId(mac)
        val client = ClientDevice(
            id = newId,
            macAddress = mac,
            ipAddress = ip,
            hostname = hostname,
            connected = true,
            lastSeen = now
        )

        clients[newId] = client
        return client
    }

    fun markDisconnected(ip: String) {
        findByIp(ip)?.let {
            it.connected = false
        }
    }

    fun markAllDisconnected() {
        for (device in clients.values) {
            device.connected = false
        }
    }

    fun setClientLimits(id: String, uploadLimitBytesSec: Long, downloadLimitBytesSec: Long) {
        clients[id]?.let {
            it.uploadLimit = uploadLimitBytesSec
            it.downloadLimit = downloadLimitBytesSec
        }
    }

    fun setClientDisplayName(id: String, name: String) {
        clients[id]?.let {
            it.displayName = name.trim()
        }
    }

    fun restoreClients(savedClients: List<ClientDevice>) {
        savedClients.forEach { saved ->
            if (!clients.containsKey(saved.id)) {
                clients[saved.id] = saved.copy(connected = false)
            }
        }
    }

    fun remove(id: String) {
        clients.remove(id)
    }

    fun clear() {
        clients.clear()
    }

    private fun normalizeMac(mac: String): String {
        return mac.trim().uppercase()
    }

    private fun createClientId(mac: String?): String {
        return if (!mac.isNullOrBlank()) {
            "mac:${normalizeMac(mac)}"
        } else {
            "client:${UUID.randomUUID()}"
        }
    }
}
