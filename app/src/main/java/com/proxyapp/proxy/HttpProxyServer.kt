package com.proxyapp.proxy

import com.proxyapp.data.RoutingRule
import com.proxyapp.util.Logger
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Lightweight, high-performance HTTP and HTTPS proxy server.
 *
 * Supports:
 *   - Plain HTTP GET/POST/PUT/DELETE/etc.
 *   - HTTPS via raw TCP CONNECT tunneling.
 *   - Optional Basic-Auth (RFC 7617).
 *   - Upstream HTTP/SOCKS5 proxy chaining.
 *   - Live traffic & byte counting.
 */
class HttpProxyServer(
    private val port: Int,
    private val authEnabled: Boolean = false,
    private val username: String = "",
    private val password: String = "",
    private val accessControl: AccessControl? = null,
    private val routingDecider: RoutingDecider? = null,
    private val upstream: UpstreamConfig? = null,
    private val trafficListener: TrafficListener? = null,
    private val socketBinder: SocketBinder? = null,
    private val aqmScheduler: AqmTrafficScheduler? = null,
    private val activeClientCountSupplier: (() -> Int)? = null,
    private val trafficShaper: com.proxyapp.shaper.AdaptiveTrafficShaper? = null,
    private val trafficController: com.proxyapp.traffic.TrafficController? = null,
    private val clientIdSupplier: ((String) -> String)? = null
) {
    fun interface SocketBinder { fun bind(socket: Socket) }
    fun interface AccessControl { fun allow(clientIp: String): Boolean }
    fun interface RoutingDecider { fun decide(host: String, port: Int): RoutingRule.Action }
    interface TrafficListener {
        fun onConnect(clientIp: String, host: String, port: Int)
        fun onDisconnect(clientIp: String, uploaded: Long, downloaded: Long)
        fun onBytes(clientIp: String, uploaded: Long, downloaded: Long)
    }

    data class UpstreamConfig(
        val type: Type = Type.HTTP,
        val host: String = "",
        val port: Int = 8080,
        val username: String = "",
        val password: String = ""
    ) {
        enum class Type { HTTP, SOCKS5 }
    }

    @Volatile private var running = false
    private var serverSocket: ServerSocket? = null
    private val threadPool = Executors.newCachedThreadPool()

    fun start(timeout: Int = 30_000) {
        synchronized(this) {
            if (running) return
            val ss = ServerSocket()
            ss.reuseAddress = true
            ss.bind(InetSocketAddress("0.0.0.0", port))
            serverSocket = ss
            running = true
        }

        threadPool.execute {
            Logger.i(TAG, "HTTP proxy listening on 0.0.0.0:$port")
            while (running) {
                try {
                    val client = serverSocket?.accept() ?: break
                    client.tcpNoDelay = true
                    client.receiveBufferSize = 128 * 1024
                    client.sendBufferSize = 128 * 1024
                    threadPool.execute { handleClient(client) }
                } catch (e: Exception) {
                    if (!running) break
                }
            }
        }
    }

    fun stop() {
        synchronized(this) {
            if (!running) return
            running = false
            try { serverSocket?.close() } catch (_: Exception) {}
            serverSocket = null
            threadPool.shutdownNow()
            Logger.i(TAG, "HTTP proxy stopped")
        }
    }

    fun isRunning(): Boolean = running

    private fun handleClient(client: Socket) {
        val clientIp = client.inetAddress?.hostAddress ?: "0.0.0.0"
        val up = AtomicLong(0)
        val down = AtomicLong(0)

        try {
            client.keepAlive = true
            if (accessControl != null && !accessControl.allow(clientIp)) {
                writeResponse(client.getOutputStream(), "HTTP/1.1 403 Forbidden\r\n\r\nblocked by ACL")
                client.close()
                return
            }

            val input = client.getInputStream()
            val output = client.getOutputStream()
            val requestHead = readHeaderLines(input)
            if (requestHead.isEmpty()) {
                client.close()
                return
            }

            val firstLine = requestHead[0]
            val parts = firstLine.split(" ")
            if (parts.size < 2) {
                client.close()
                return
            }

            val method = parts[0].uppercase()
            val rawUri = parts[1]

            // Proxy Auth Check
            if (authEnabled && !checkProxyAuth(requestHead)) {
                writeResponse(
                    output,
                    "HTTP/1.1 407 Proxy Authentication Required\r\n" +
                    "Proxy-Authenticate: Basic realm=\"Rina\"\r\n" +
                    "Content-Length: 0\r\n\r\n"
                )
                client.close()
                return
            }

            var host = ""
            var targetPort = 80

            if (method == "CONNECT") {
                val hostPort = rawUri.split(":")
                host = hostPort[0]
                targetPort = if (hostPort.size > 1) hostPort[1].toIntOrNull() ?: 443 else 443
            } else {
                if (rawUri.startsWith("http://") || rawUri.startsWith("https://")) {
                    val url = runCatching { java.net.URL(rawUri) }.getOrNull()
                    if (url != null) {
                        host = url.host
                        targetPort = if (url.port != -1) url.port else url.defaultPort
                    }
                }
                if (host.isEmpty()) {
                    val hostHeader = requestHead.firstOrNull { it.lowercase().startsWith("host:") }
                        ?.substringAfter(":")?.trim() ?: ""
                    if (hostHeader.isNotEmpty()) {
                        val hp = hostHeader.split(":")
                        host = hp[0]
                        targetPort = if (hp.size > 1) hp[1].toIntOrNull() ?: 80 else 80
                    }
                }
            }

            if (host.isEmpty()) {
                writeResponse(output, "HTTP/1.1 400 Bad Request\r\n\r\nmissing host")
                client.close()
                return
            }

            val action = routingDecider?.decide(host, targetPort) ?: RoutingRule.Action.PROXY
            if (action == RoutingRule.Action.BLOCK) {
                writeResponse(output, "HTTP/1.1 403 Forbidden\r\n\r\nblocked by site filtering")
                client.close()
                return
            }

            trafficListener?.onConnect(clientIp, host, targetPort)
            val targetSocket = openTargetSocket(host, targetPort, action)

            if (method == "CONNECT") {
                writeResponse(output, "HTTP/1.1 200 Connection Established\r\n\r\n")
                pumpBidirectional(client, targetSocket, up, down, clientIp, targetPort)
            } else {
                val targetOut = targetSocket.getOutputStream()
                val reqBuilder = StringBuilder()
                val path = if (rawUri.startsWith("http://") || rawUri.startsWith("https://")) {
                    runCatching { java.net.URL(rawUri).file }.getOrNull()?.ifEmpty { "/" } ?: "/"
                } else rawUri
                reqBuilder.append("$method $path HTTP/1.1\r\n")
                for (line in requestHead.drop(1)) {
                    val lower = line.lowercase()
                    if (lower.startsWith("proxy-authorization:") || lower.startsWith("proxy-connection:")) continue
                    reqBuilder.append(line).append("\r\n")
                }
                reqBuilder.append("\r\n")
                val headerBytes = reqBuilder.toString().toByteArray(Charsets.ISO_8859_1)
                targetOut.write(headerBytes)
                targetOut.flush()

                pumpBidirectional(client, targetSocket, up, down, clientIp, targetPort)
            }
        } catch (e: Exception) {
            Logger.d(TAG, "client handle exception ($clientIp): ${e.message}")
        } finally {
            try { client.close() } catch (_: Exception) {}
            if (up.get() > 0 || down.get() > 0) {
                trafficListener?.onDisconnect(clientIp, up.get(), down.get())
            }
        }
    }

    private fun pumpBidirectional(
        client: Socket,
        target: Socket,
        up: AtomicLong,
        down: AtomicLong,
        clientIp: String,
        targetPort: Int
    ) {
        val running = AtomicBoolean(true)
        val cIn = client.getInputStream()
        val cOut = client.getOutputStream()
        val tIn = target.getInputStream()
        val tOut = target.getOutputStream()
        val activeClientCount = activeClientCountSupplier?.invoke() ?: 1

        val cid = clientIdSupplier?.invoke(clientIp) ?: clientIp

        val t1 = Thread({
            val buf = ByteArray(32768)
            try {
                while (running.get()) {
                    val n = cIn.read(buf)
                    if (n < 0) break

                    if (aqmScheduler != null && !aqmScheduler.isFastLane(targetPort, n)) {
                        aqmScheduler.throttleBulkTraffic(clientIp, n, activeClientCount)
                    }

                    if (trafficShaper != null) {
                        trafficShaper.consumeUploadTokens(n, targetPort)
                    }

                    if (trafficController != null) {
                        trafficController.acquireUploadBlocking(cid, n)
                    }

                    tOut.write(buf, 0, n)
                    tOut.flush()
                    up.addAndGet(n.toLong())
                    trafficListener?.onBytes(clientIp, n.toLong(), 0)
                }
            } catch (_: Exception) {}
            running.set(false)
            try { target.close() } catch (_: Exception) {}
        }, "http-c2t-$clientIp")

        val t2 = Thread({
            val buf = ByteArray(32768)
            try {
                while (running.get()) {
                    val n = tIn.read(buf)
                    if (n < 0) break

                    if (aqmScheduler != null && !aqmScheduler.isFastLane(targetPort, n)) {
                        aqmScheduler.throttleBulkTraffic(clientIp, n, activeClientCount)
                    }

                    if (trafficController != null) {
                        trafficController.acquireDownloadBlocking(cid, n)
                    }

                    cOut.write(buf, 0, n)
                    cOut.flush()
                    down.addAndGet(n.toLong())
                    trafficListener?.onBytes(clientIp, 0, n.toLong())
                }
            } catch (_: Exception) {}
            running.set(false)
            try { client.close() } catch (_: Exception) {}
        }, "http-t2c-$clientIp")

        t1.start()
        t2.start()
        t1.join()
        t2.join()
    }

    private fun openTargetSocket(host: String, targetPort: Int, action: RoutingRule.Action): Socket {
        val useUpstream = action == RoutingRule.Action.PROXY && upstream != null && upstream.host.isNotEmpty()

        if (!useUpstream) {
            return Socket().apply {
                tcpNoDelay = true
                keepAlive = true
                trafficClass = 0x10 // IPTOS_LOWDELAY for low-latency packets
                receiveBufferSize = 256 * 1024
                sendBufferSize = 256 * 1024
                socketBinder?.bind(this)
                connect(InetSocketAddress(host, targetPort), 10_000)
            }
        }

        val up = upstream!!
        return when (up.type) {
            UpstreamConfig.Type.HTTP -> openViaHttpUpstream(up, host, targetPort)
            UpstreamConfig.Type.SOCKS5 -> openViaSocks5Upstream(up, host, targetPort)
        }
    }

    private fun openViaHttpUpstream(up: UpstreamConfig, host: String, targetPort: Int): Socket {
        val s = Socket()
        s.tcpNoDelay = true
        socketBinder?.bind(s)
        s.connect(InetSocketAddress(up.host, up.port), 15_000)
        val out = s.getOutputStream()
        val req = StringBuilder()
            .append("CONNECT $host:$targetPort HTTP/1.1\r\n")
            .append("Host: $host:$targetPort\r\n")
        if (up.username.isNotEmpty()) {
            val cred = android.util.Base64.encodeToString(
                "${up.username}:${up.password}".toByteArray(),
                android.util.Base64.NO_WRAP
            )
            req.append("Proxy-Authorization: Basic $cred\r\n")
        }
        req.append("\r\n")
        out.write(req.toString().toByteArray())
        out.flush()

        val bais = readHttpResponseHead(s.getInputStream())
        val head = bais.toString("ISO-8859-1")
        if (!head.startsWith("HTTP/1.1 200") && !head.startsWith("HTTP/1.0 200")) {
            s.close()
            throw IOException("upstream CONNECT failed: ${head.lineSequence().firstOrNull()}")
        }
        return s
    }

    private fun openViaSocks5Upstream(up: UpstreamConfig, host: String, targetPort: Int): Socket {
        val s = Socket()
        s.tcpNoDelay = true
        socketBinder?.bind(s)
        s.connect(InetSocketAddress(up.host, up.port), 15_000)
        val out = s.getOutputStream()
        val inp = s.getInputStream()

        val needAuth = up.username.isNotEmpty()
        out.write(if (needAuth) byteArrayOf(0x05, 0x01, 0x02) else byteArrayOf(0x05, 0x01, 0x00))
        out.flush()

        val m1 = inp.read(); val m2 = inp.read()
        if (m1 != 0x05) { s.close(); throw IOException("upstream not SOCKS5") }
        if (m2 == 0x02 && needAuth) {
            val u = up.username.toByteArray(); val p = up.password.toByteArray()
            val buf = ByteArray(3 + u.size + p.size)
            buf[0] = 0x01; buf[1] = u.size.toByte()
            System.arraycopy(u, 0, buf, 2, u.size)
            buf[2 + u.size] = p.size.toByte()
            System.arraycopy(p, 0, buf, 3 + u.size, p.size)
            out.write(buf); out.flush()
            val a1 = inp.read(); val a2 = inp.read()
            if (a1 != 0x01 || a2 != 0x00) { s.close(); throw IOException("upstream auth failed") }
        } else if (m2 != 0x00) {
            s.close(); throw IOException("upstream rejected method $m2")
        }

        val hostBytes = host.toByteArray()
        val req = ByteArray(6 + hostBytes.size)
        req[0] = 0x05; req[1] = 0x01; req[2] = 0x00; req[3] = 0x03
        req[4] = hostBytes.size.toByte()
        System.arraycopy(hostBytes, 0, req, 5, hostBytes.size)
        req[5 + hostBytes.size] = ((targetPort ushr 8) and 0xFF).toByte()
        req[6 + hostBytes.size] = (targetPort and 0xFF).toByte()
        out.write(req); out.flush()

        val r1 = inp.read(); val r2 = inp.read()
        if (r1 != 0x05) { s.close(); throw IOException("upstream not SOCKS5") }
        if (r2 != 0x00) { s.close(); throw IOException("upstream CONNECT failed rep=$r2") }
        inp.read()  // RSV
        val atyp = inp.read()
        when (atyp) {
            0x01 -> { val skip = ByteArray(4); inp.read(skip); inp.read(ByteArray(2)) }
            0x04 -> { val skip = ByteArray(16); inp.read(skip); inp.read(ByteArray(2)) }
            0x03 -> {
                val len = inp.read()
                if (len > 0) inp.read(ByteArray(len))
                inp.read(ByteArray(2))
            }
        }
        return s
    }

    private fun checkProxyAuth(requestHead: List<String>): Boolean {
        val header = requestHead.firstOrNull { it.lowercase().startsWith("proxy-authorization:") }
            ?.substringAfter(":")?.trim() ?: return false
        if (!header.startsWith("Basic ", ignoreCase = true)) return false
        val cred = header.removePrefix("Basic ").removePrefix("basic ").trim()
        val decoded = String(android.util.Base64.decode(cred, android.util.Base64.DEFAULT))
        val parts = decoded.split(":", limit = 2)
        if (parts.size != 2) return false
        return parts[0] == username && parts[1] == password
    }

    private fun readHeaderLines(inp: InputStream): List<String> {
        val lines = mutableListOf<String>()
        val baos = ByteArrayOutputStream()
        var prev: Int = -1
        while (true) {
            val b = inp.read()
            if (b < 0) break
            if (prev == '\r'.code && b == '\n'.code) {
                val line = baos.toString("ISO-8859-1").trimEnd('\r', '\n')
                if (line.isEmpty()) break
                lines.add(line)
                baos.reset()
                prev = -1
            } else {
                if (prev != -1) baos.write(prev)
                prev = b
            }
        }
        return lines
    }

    private fun readHttpResponseHead(inp: InputStream): ByteArrayOutputStream {
        val baos = ByteArrayOutputStream()
        var prev: Byte = 0; var cur: Byte = 0
        var n = 0
        while (n < 8192) {
            val b = inp.read(); if (b < 0) break
            baos.write(b); n++
            prev = cur; cur = b.toByte()
            if (prev == '\r'.code.toByte() && cur == '\n'.code.toByte() && baos.size() >= 4) {
                val arr = baos.toByteArray()
                if (arr[arr.size - 3] == '\n'.code.toByte() && arr[arr.size - 4] == '\r'.code.toByte()) break
            }
        }
        return baos
    }

    private fun writeResponse(out: OutputStream, resp: String) {
        runCatching {
            out.write(resp.toByteArray(Charsets.ISO_8859_1))
            out.flush()
        }
    }

    companion object {
        private const val TAG = "HttpProxy"
    }
}
