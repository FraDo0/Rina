package com.proxyapp.proxy

import com.proxyapp.data.ProxyConfig
import com.proxyapp.data.RoutingRule
import com.proxyapp.proxy.socks5.Socks5Config
import com.proxyapp.util.Logger
import java.io.ByteArrayOutputStream
import java.net.InetAddress

/**
 * Resolves routing decisions for outbound connections.
 *
 * Rules are evaluated in priority order.  First match wins.  If no rule
 * matches, the default action is:
 *   - PROXY  if an upstream is configured
 *   - DIRECT otherwise
 */
class RoutingEngine(
    private val rules: List<RoutingRule>,
    private val filterMode: ProxyConfig.FilterMode = ProxyConfig.FilterMode.OFF
) {
    fun decide(host: String, port: Int, defaultAction: RoutingRule.Action): RoutingRule.Action {
        for (rule in rules.sorted()) {
            if (!rule.enabled) continue
            if (matches(rule, host)) {
                if (rule.action == RoutingRule.Action.BLOCK) {
                    Logger.w("Filter", "BLOCKED (Blacklist '${rule.value}'): $host:$port")
                } else {
                    Logger.i("Filter", "ALLOWED (${rule.action.name} '${rule.value}'): $host:$port")
                }
                return rule.action
            }
        }
        if (filterMode == ProxyConfig.FilterMode.WHITELIST) {
            Logger.w("Filter", "BLOCKED (Not Whitelisted): $host:$port")
            return RoutingRule.Action.BLOCK
        }
        return defaultAction
    }

    private fun matches(rule: RoutingRule, host: String): Boolean = when (rule.type) {
        RoutingRule.Type.DOMAIN -> rule.value.equals(host, ignoreCase = true)
        RoutingRule.Type.DOMAIN_SUFFIX -> {
            val v = rule.value.lowercase()
            val h = host.lowercase()
            h == v.removePrefix(".") || h.endsWith(v) || h.endsWith(v.removePrefix("."))
        }
        RoutingRule.Type.IP_CIDR -> matchesIpCidr(host, rule.value)
    }

    private fun matchesIpCidr(host: String, value: String): Boolean {
        val hostAddr = runCatching { InetAddress.getByName(host) }.getOrNull() ?: return false
        return try {
            if (value.contains("/")) {
                val (cidrStr, prefixStr) = value.split("/", limit = 2)
                val cidrAddr = InetAddress.getByName(cidrStr)
                val prefix = prefixStr.toInt()
                if (cidrAddr.address.size != hostAddr.address.size) return false
                val mask = if (prefix == 0) 0 else (-1 shl (32 - prefix))
                val cidrInt = toInt(cidrAddr)
                val hostInt = toInt(hostAddr)
                (cidrInt and mask) == (hostInt and mask)
            } else {
                val cidrAddr = InetAddress.getByName(value)
                cidrAddr == hostAddr
            }
        } catch (e: Exception) { false }
    }

    private fun toInt(addr: InetAddress): Int {
        val b = addr.address
        return ((b[0].toInt() and 0xFF) shl 24) or
               ((b[1].toInt() and 0xFF) shl 16) or
               ((b[2].toInt() and 0xFF) shl 8) or
                (b[3].toInt() and 0xFF)
    }
}

/**
 * IP-based access control.  Behavior depends on [ProxyConfig.accessMode]:
 *   - ALLOW_ALL    : always allow
 *   - ALLOW_LIST   : only allow IPs in [ProxyConfig.allowedIps]
 *   - BLOCK_LIST   : allow all except IPs in [ProxyConfig.blockedIps]
 */
class AccessControl(private val config: ProxyConfig) {
    fun allow(clientIp: String): Boolean = when (config.accessMode) {
        ProxyConfig.AccessMode.ALLOW_ALL -> true
        ProxyConfig.AccessMode.ALLOW_LIST -> config.allowedIps.any { it == clientIp }
        ProxyConfig.AccessMode.BLOCK_LIST -> !config.blockedIps.contains(clientIp)
    }
}

/**
 * Auth manager for HTTP Basic-Auth and SOCKS5 user/pass.
 */
class AuthManager(private val config: ProxyConfig) {
    val enabled: Boolean get() = config.authEnabled
    fun check(user: String, pass: String): Boolean =
        !config.authEnabled || (user == config.authUsername && pass == config.authPassword)
}

/**
 * DNS resolver.  Three modes:
 *   - LOCAL         : use platform InetAddress.getAllByName
 *   - THROUGH_SOCKS5: hostname is sent as-is to the SOCKS5 client (ATYP=3)
 *                     — local resolution disabled
 *   - CUSTOM        : use a specific DNS server via dnsjava-style UDP query
 *
 * For the THROUGH_SOCKS5 mode, the resolver returns null and the SOCKS5
 * server keeps ATYP=3 in the request to the upstream.
 */
class DnsResolver(
    private val config: ProxyConfig,
    private val mobileDataNetManager: com.proxyapp.net.MobileDataNetworkManager? = null
) : Socks5Config.DnsResolver {
    override fun resolve(hostname: String): String? {
        if (config.forceMobileData && mobileDataNetManager != null && mobileDataNetManager.isCellularAvailable) {
            val cellularIp = mobileDataNetManager.resolveDns(hostname)
            if (!cellularIp.isNullOrEmpty()) return cellularIp
        }

        val serverIp = when (config.dnsMode) {
            ProxyConfig.DnsMode.LOCAL -> return runCatching {
                InetAddress.getAllByName(hostname).firstOrNull()?.hostAddress
            }.getOrNull()
            ProxyConfig.DnsMode.THROUGH_SOCKS5 -> return null  // keep hostname literal
            ProxyConfig.DnsMode.GOOGLE -> "8.8.8.8"
            ProxyConfig.DnsMode.CLOUDFLARE -> "1.1.1.1"
            ProxyConfig.DnsMode.QUAD9 -> "9.9.9.9"
            ProxyConfig.DnsMode.ADGUARD -> "94.140.14.14"
            ProxyConfig.DnsMode.CUSTOM -> config.customDns
        }
        return runCatching {
            DnsClient.resolve(hostname, serverIp) { sock ->
                if (config.forceMobileData && mobileDataNetManager != null) {
                    mobileDataNetManager.bindSocket(sock)
                }
            }
        }.getOrNull() ?: runCatching {
            InetAddress.getAllByName(hostname).firstOrNull()?.hostAddress
        }.getOrNull()
    }
}

/**
 * Aggregates traffic across all connections, both per-client and global totals.
 *
 * Updated by the proxy servers via the TrafficListener callbacks.
 */
class TrafficCounter {
    private val _totalUploaded = java.util.concurrent.atomic.AtomicLong(0)
    private val _totalDownloaded = java.util.concurrent.atomic.AtomicLong(0)

    val totalUploaded: Long get() = _totalUploaded.get()
    val totalDownloaded: Long get() = _totalDownloaded.get()

    @Volatile private var lastTickUploaded: Long = 0
    @Volatile private var lastTickDownloaded: Long = 0
    @Volatile var uploadSpeed: Long = 0; private set
    @Volatile var downloadSpeed: Long = 0; private set

    fun addUploaded(n: Long) { _totalUploaded.addAndGet(n) }
    fun addDownloaded(n: Long) { _totalDownloaded.addAndGet(n) }

    fun tick() {
        val upCurrent = _totalUploaded.get()
        val downCurrent = _totalDownloaded.get()
        uploadSpeed = (upCurrent - lastTickUploaded).coerceAtLeast(0)
        downloadSpeed = (downCurrent - lastTickDownloaded).coerceAtLeast(0)
        lastTickUploaded = upCurrent
        lastTickDownloaded = downCurrent
    }

    fun reset() {
        _totalUploaded.set(0)
        _totalDownloaded.set(0)
        lastTickUploaded = 0
        lastTickDownloaded = 0
        uploadSpeed = 0
        downloadSpeed = 0
    }
}

/**
 * Minimal DNS-over-UDP client for the "Custom DNS" mode.
 * Implements just enough of RFC 1035 to resolve A records.
 */
private object DnsClient {
    fun resolve(
        hostname: String,
        dnsServer: String,
        udpBinder: ((java.net.DatagramSocket) -> Unit)? = null
    ): String? {
        java.net.DatagramSocket().use { sock ->
            sock.soTimeout = 3000
            udpBinder?.invoke(sock)
            val addr = java.net.InetAddress.getByName(dnsServer)
            val packet = java.net.DatagramPacket(ByteArray(512), 512)
            packet.data = buildQuery(hostname)
            packet.address = addr
            packet.port = 53
            sock.send(packet)
            val respBuf = ByteArray(512)
            val respPacket = java.net.DatagramPacket(respBuf, respBuf.size)
            sock.receive(respPacket)
            return parseResponse(respPacket.data, respPacket.length)
        }
    }

    private fun buildQuery(host: String): ByteArray {
        val baos = ByteArrayOutputStream()
        val out = java.io.DataOutputStream(baos)
        // Transaction ID
        out.writeShort(0xABCD)
        // Flags: standard query, recursion desired
        out.writeShort(0x0100)
        out.writeShort(1)   // QDCOUNT
        out.writeShort(0)   // ANCOUNT
        out.writeShort(0)   // NSCOUNT
        out.writeShort(0)   // ARCOUNT
        // QNAME
        for (label in host.trimEnd('.').split('.')) {
            val bytes = label.toByteArray(Charsets.US_ASCII)
            out.writeByte(bytes.size)
            out.write(bytes)
        }
        out.writeByte(0)
        // QTYPE=A, QCLASS=IN
        out.writeShort(1)
        out.writeShort(1)
        return baos.toByteArray()
    }

    private fun parseResponse(data: ByteArray, len: Int): String? {
        if (len < 12) return null
        val inp = java.io.DataInputStream(java.io.ByteArrayInputStream(data, 0, len))
        inp.readShort()  // transaction id
        val flags = inp.readShort().toInt() and 0xFFFF
        val qd = inp.readShort().toInt() and 0xFFFF
        val an = inp.readShort().toInt() and 0xFFFF
        inp.readShort(); inp.readShort()  // NSCOUNT, ARCOUNT
        // Skip questions
        repeat(qd) {
            skipName(inp)
            inp.readShort(); inp.readShort()
        }
        // Read first A answer
        repeat(an) {
            skipName(inp)
            val type = inp.readShort().toInt() and 0xFFFF
            inp.readShort()  // class
            inp.readInt()    // TTL
            val rdlen = inp.readShort().toInt() and 0xFFFF
            if (type == 1 && rdlen == 4) {
                val a = inp.readByte().toInt() and 0xFF
                val b = inp.readByte().toInt() and 0xFF
                val c = inp.readByte().toInt() and 0xFF
                val d = inp.readByte().toInt() and 0xFF
                return "$a.$b.$c.$d"
            } else {
                inp.skipBytes(rdlen)
            }
        }
        return null
    }

    private fun skipName(inp: java.io.DataInputStream) {
        while (true) {
            val len = inp.readByte().toInt() and 0xFF
            if (len == 0) return
            if ((len and 0xC0) == 0xC0) { inp.readByte(); return }
            inp.skipBytes(len)
        }
    }
}
