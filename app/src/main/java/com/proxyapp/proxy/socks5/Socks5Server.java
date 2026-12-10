package com.proxyapp.proxy.socks5;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.ByteBuffer;
import java.nio.channels.ClosedChannelException;
import java.nio.channels.SelectionKey;
import java.nio.channels.Selector;
import java.nio.channels.ServerSocketChannel;
import java.nio.channels.SocketChannel;
import java.nio.channels.spi.SelectorProvider;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.Iterator;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * A single-threaded, non-blocking SOCKS5 proxy server.
 *
 * <p>Implements RFC 1928 (SOCKS5) and RFC 1929 (username/password auth).
 * Supports:
 * <ul>
 *   <li>CONNECT method (TCP)</li>
 *   <li>IPv4, IPv6, and domain-name address types</li>
 *   <li>Username/password authentication (optional)</li>
 *   <li>Upstream proxy chaining (SOCKS5 → SOCKS5)</li>
 *   <li>Routing decisions (direct / proxy / block)</li>
 *   <li>Per-connection traffic callbacks</li>
 * </ul>
 *
 * <p>UDP ASSOCIATE is not implemented in v1 (would require a separate
 * DatagramChannel pipeline).  BIND is also not implemented (rarely used
 * in practice).
 *
 * <p>Threading model: one Selector thread handles all accept/read/write
 * events.  Outbound target connections are opened non-blocking and their
 * CONNECT completion is detected via OP_WRITE.
 */
public class Socks5Server {

    private final Socks5Config config;
    private final AtomicBoolean running = new AtomicBoolean(false);
    private Thread selectorThread;
    private ServerSocketChannel serverChannel;
    private Selector selector;

    /** All active connections, keyed by the client channel. */
    private final ConcurrentHashMap<SocketChannel, Connection> connections =
            new ConcurrentHashMap<>();

    public Socks5Server(Socks5Config config) {
        this.config = config;
    }

    /** True if the server is currently accepting connections. */
    public boolean isRunning() {
        return running.get();
    }

    /** Start listening.  Returns once the listen socket is bound. */
    public synchronized void start() throws IOException {
        if (running.get()) return;

        selector = SelectorProvider.provider().openSelector();
        serverChannel = ServerSocketChannel.open();
        serverChannel.configureBlocking(false);
        serverChannel.socket().setReuseAddress(true);
        serverChannel.socket().bind(
                new InetSocketAddress(config.listenHost, config.listenPort),
                config.backlog
        );
        serverChannel.register(selector, SelectionKey.OP_ACCEPT);

        running.set(true);
        selectorThread = new Thread(this::loop, "Socks5-Selector");
        selectorThread.setDaemon(true);
        selectorThread.start();

        log_i("Socks5Server", "listening on " + config.listenHost + ":" + config.listenPort);
    }

    /** Stop listening, close all active connections, release the port. */
    public synchronized void stop() {
        if (!running.compareAndSet(true, false)) return;

        try { if (selector != null) selector.wakeup(); } catch (Exception ignored) {}
        try { if (selectorThread != null) selectorThread.join(500); } catch (InterruptedException ignored) {}

        // Close every active connection
        for (Connection c : new ArrayList<>(connections.values())) {
            closeConnection(c, true);
        }
        connections.clear();

        try { if (serverChannel != null) serverChannel.close(); } catch (Exception ignored) {}
        try { if (selector != null) selector.close(); } catch (Exception ignored) {}

        log_i("Socks5Server", "stopped");
    }

    /** Active connection count, for status display. */
    public int connectionCount() {
        return connections.size();
    }

    // ------------------------------------------------------------------ //
    //  Selector loop                                                      //
    // ------------------------------------------------------------------ //

    private void loop() {
        while (running.get()) {
            try {
                int n = selector.select(1000);
                if (n == 0) {
                    pruneStaleConnections();
                    continue;
                }
                Set<SelectionKey> keys = selector.selectedKeys();
                for (Iterator<SelectionKey> it = keys.iterator(); it.hasNext(); ) {
                    SelectionKey k = it.next();
                    it.remove();
                    if (!k.isValid()) continue;
                    try {
                        if (k.isAcceptable()) handleAccept();
                        else if (k.isReadable() || k.isWritable() || k.isConnectable()) {
                            handleKey(k);
                        }
                    } catch (Exception e) {
                        log_e("Socks5Server", "key op failed", e);
                        Object att = k.attachment();
                        if (att instanceof Connection) closeConnection((Connection) att, false);
                    }
                }
                pruneStaleConnections();
            } catch (Exception e) {
                if (running.get()) log_e("Socks5Server", "selector loop", e);
            }
        }
    }

    private void pruneStaleConnections() {
        if (config.idleTimeoutMs <= 0) return;
        long now = System.currentTimeMillis();
        for (Connection c : new ArrayList<>(connections.values())) {
            if (now - c.lastActivity > config.idleTimeoutMs) {
                log_d("Socks5Server", "idle-closing " + c.clientIp);
                closeConnection(c.client, true);
            }
        }
    }

    // ------------------------------------------------------------------ //
    //  Accept & SOCKS5 handshake                                          //
    // ------------------------------------------------------------------ //

    private void handleAccept() throws IOException {
        SocketChannel client = serverChannel.accept();
        if (client == null) return;
        client.configureBlocking(false);
        client.socket().setTcpNoDelay(true);
        client.socket().setKeepAlive(true);
        client.socket().setTrafficClass(0x10); // IPTOS_LOWDELAY
        client.socket().setReceiveBufferSize(256 * 1024);
        client.socket().setSendBufferSize(256 * 1024);

        String clientIp = client.socket().getInetAddress().getHostAddress();

        // Access control
        if (config.accessControl != null && !config.accessControl.allow(clientIp)) {
            log_w("Socks5Server", "rejected by ACL: " + clientIp);
            closeConnection(client, false);
            return;
        }

        Connection c = new Connection();
        c.client = client;
        c.clientIp = clientIp;
        c.clientPort = client.socket().getPort();
        c.state = ConnState.METHOD_SELECT;
        c.lastActivity = System.currentTimeMillis();
        connections.put(client, c);

        try {
            client.register(selector, SelectionKey.OP_READ, c);
        } catch (ClosedChannelException e) {
            connections.remove(client);
        }
    }

    /**
     * Unified handler for all read/write/connect events on either the client
     * or the target channel.  The Connection is attached to the SelectionKey,
     * so we get the same Connection object regardless of which channel fired.
     */
    private void handleKey(SelectionKey key) throws IOException {
        SocketChannel ch = (SocketChannel) key.channel();
        Connection c = (Connection) key.attachment();
        if (c == null) { closeChannel(ch); return; }
        c.lastActivity = System.currentTimeMillis();

        // ---- OP_CONNECT: outbound target socket finished TCP connect ----
        if (key.isConnectable() && ch == c.target) {
            try {
                boolean finished = ch.finishConnect();
                if (!finished) return;
            } catch (IOException e) {
                log_e("Socks5Server", "target connect failed", e);
                sendConnectReply(c, (byte) 0x05);  // connection refused
                closeConnection(c, false);
                return;
            }
            if (c.targetIsUpstream) {
                c.state = ConnState.UPSTREAM_HANDSHAKE;
                writeUpstreamGreeting(c);
            } else {
                c.state = ConnState.TUNNEL;
                sendConnectReply(c, (byte) 0x00);
            }
            // Re-register target with OP_READ only
            try { ch.register(selector, SelectionKey.OP_READ, c); }
            catch (ClosedChannelException ignored) {}
            return;
        }

        // ---- OP_WRITE: drain queued outbound bytes -----------------------
        if (key.isWritable()) {
            Deque<ByteBuffer> q = (ch == c.client) ? c.clientOutQueue : c.targetOutQueue;
            drainQueue(ch, q);
            updateInterestOps(c);
            // After draining we may still need to also read; fall through.
        }

        // ---- OP_READ: read protocol bytes or tunnel data -----------------
        if (!key.isReadable()) return;

        ByteBuffer buf = ByteBuffer.allocate(32768);
        int n;
        try { n = ch.read(buf); }
        catch (IOException e) {
            closeConnection(c, true);
            return;
        }
        if (n < 0) { closeConnection(c, true); return; }
        if (n == 0) return;
        buf.flip();

        if (c.state == ConnState.TUNNEL) {
            // Bidirectional tunnel.
            int bytes = buf.remaining();

            int clientCount = 1;
            if (config.activeClientCountSupplier != null) {
                try { clientCount = config.activeClientCountSupplier.call(); } catch (Exception ignored) {}
            }

            if (config.aqmScheduler != null && !config.aqmScheduler.isFastLane(c.targetPort, bytes)) {
                config.aqmScheduler.throttleBulkTraffic(c.clientIp, bytes, clientCount);
            }

            String clientId = c.clientIp;
            if (config.clientIdSupplier != null && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.N) {
                try { clientId = config.clientIdSupplier.apply(c.clientIp); } catch (Exception ignored) {}
            }

            if (ch == c.client) {
                // client → target (Upload stream)
                if (config.trafficShaper != null) {
                    config.trafficShaper.consumeUploadTokens(bytes, c.targetPort);
                }
                if (config.trafficController != null) {
                    config.trafficController.acquireUploadBlocking(clientId, bytes);
                }
                enqueueWrite(c.target, c.targetOutQueue, buf);
                c.uploaded += bytes;
                if (config.trafficListener != null)
                    config.trafficListener.onBytes(c.clientIp, bytes, 0);
            } else {
                // target → client (Download stream)
                if (config.trafficController != null) {
                    config.trafficController.acquireDownloadBlocking(clientId, bytes);
                }
                enqueueWrite(c.client, c.clientOutQueue, buf);
                c.downloaded += bytes;
                if (config.trafficListener != null)
                    config.trafficListener.onBytes(c.clientIp, 0, bytes);
            }
            updateInterestOps(c);
            return;
        }

        // Pre-tunnel states only make sense when reading from the client.
        if (ch != c.client) return;

        switch (c.state) {
            case METHOD_SELECT: handleMethodSelect(c, buf); break;
            case AUTH:          handleAuth(c, buf); break;
            case REQUEST:       handleRequest(c, buf); break;
            case UPSTREAM_HANDSHAKE: handleUpstreamHandshake(c, buf); break;
            default: break;
        }
    }

    private void closeChannel(SocketChannel ch) {
        try { ch.close(); } catch (Exception ignored) {}
    }

    // ------------------------------------------------------------------ //
    //  SOCKS5 protocol steps                                              //
    // ------------------------------------------------------------------ //

    private void handleMethodSelect(Connection c, ByteBuffer in) throws IOException {
        if (in.remaining() < 2) return;
        byte ver = in.get();
        int nmethods = in.get() & 0xFF;
        if (ver != 5 || in.remaining() < nmethods) {
            closeConnection(c.client, false);
            return;
        }
        byte[] methods = new byte[nmethods];
        in.get(methods);

        boolean clientSupportsNoAuth = false;
        boolean clientSupportsUserPass = false;
        for (byte m : methods) {
            if (m == 0x00) clientSupportsNoAuth = true;
            if (m == 0x02) clientSupportsUserPass = true;
        }

        byte chosen;
        if (config.authEnabled) {
            if (clientSupportsUserPass) {
                chosen = 0x02;
                c.state = ConnState.AUTH;
            } else {
                // Reject — client must support user/pass
                writeRaw(c.client, new byte[]{0x05, (byte) 0xFF});
                closeConnection(c.client, false);
                return;
            }
        } else {
            if (clientSupportsNoAuth) {
                chosen = 0x00;
                c.state = ConnState.REQUEST;
            } else if (clientSupportsUserPass) {
                // Some clients offer only user/pass; we can still accept by advertising no-auth
                chosen = 0x00;
                c.state = ConnState.REQUEST;
            } else {
                writeRaw(c.client, new byte[]{0x05, (byte) 0xFF});
                closeConnection(c.client, false);
                return;
            }
        }

        writeRaw(c.client, new byte[]{0x05, chosen});
    }

    private void handleAuth(Connection c, ByteBuffer in) throws IOException {
        // RFC 1929: VER(1) ULEN(1) UNAME(ULEN) PLEN(1) PASSWD(PLEN)
        if (in.remaining() < 2) return;
        byte ver = in.get();
        int ulen = in.get() & 0xFF;
        if (ver != 1 || in.remaining() < ulen + 1) return;
        byte[] uname = new byte[ulen];
        in.get(uname);
        int plen = in.get() & 0xFF;
        if (in.remaining() < plen) return;
        byte[] passwd = new byte[plen];
        in.get(passwd);

        boolean ok = new String(uname).equals(config.username)
                  && new String(passwd).equals(config.password);
        writeRaw(c.client, new byte[]{0x01, (byte) (ok ? 0x00 : 0x01)});

        if (!ok) {
            log_w("Socks5Server", "auth failed: " + c.clientIp + " user=" + new String(uname));
            closeConnection(c.client, false);
            return;
        }
        c.state = ConnState.REQUEST;
        log_i("Socks5Server", "auth ok: " + c.clientIp + " user=" + new String(uname));
    }

    private void handleRequest(Connection c, ByteBuffer in) throws IOException {
        // VER(1) CMD(1) RSV(1) ATYP(1) ADDR(...) PORT(2)
        if (in.remaining() < 4) return;
        byte ver = in.get();
        byte cmd = in.get();
        byte rsv = in.get();
        byte atyp = in.get();
        if (ver != 5) { closeConnection(c.client, false); return; }

        // Only CONNECT (0x01) is supported in v1
        if (cmd != 0x01) {
            // 0x07 = command not supported
            sendConnectReply(c, (byte) 0x07);
            closeConnection(c.client, false);
            return;
        }

        String host;
        switch (atyp) {
            case 0x01: {  // IPv4
                if (in.remaining() < 4) return;
                byte[] b = new byte[4]; in.get(b);
                host = String.format("%d.%d.%d.%d",
                        b[0] & 0xFF, b[1] & 0xFF, b[2] & 0xFF, b[3] & 0xFF);
                break;
            }
            case 0x03: {  // domain
                int len = in.get() & 0xFF;
                if (in.remaining() < len) return;
                byte[] b = new byte[len]; in.get(b);
                host = new String(b);
                break;
            }
            case 0x04: {  // IPv6
                if (in.remaining() < 16) return;
                byte[] b = new byte[16]; in.get(b);
                host = formatIpv6(b);
                break;
            }
            default:
                sendConnectReply(c, (byte) 0x08);  // address type not supported
                closeConnection(c.client, false);
                return;
        }

        if (in.remaining() < 2) return;
        int port = ((in.get() & 0xFF) << 8) | (in.get() & 0xFF);

        c.targetHost = host;
        c.targetPort = port;

        // Routing decision
        Socks5Config.Action action = config.routing == null
                ? null : config.routing.decide(host, port);
        if (action == Socks5Config.Action.BLOCK) {
            log_i("Socks5Server", "blocked by rule: " + host + ":" + port);
            sendConnectReply(c, (byte) 0x02);  // connection not allowed
            closeConnection(c.client, false);
            return;
        }

        boolean useUpstream = (action == Socks5Config.Action.PROXY)
                || (action == null && config.upstream != null);
        c.targetIsUpstream = useUpstream;

        String realHost = useUpstream ? config.upstream.host : host;
        int    realPort = useUpstream ? config.upstream.port : port;

        // Resolve via custom DNS if requested
        if (config.dnsResolver != null) {
            String resolved = config.dnsResolver.resolve(realHost);
            if (resolved != null) realHost = resolved;
        }

        log_i("Socks5Server", c.clientIp + " -> "
                + (useUpstream ? "[upstream] " : "") + host + ":" + port);

        if (config.trafficListener != null) {
            config.trafficListener.onClientConnected(
                    c.clientIp, c.clientPort, host, port);
        }

        // Open the outbound channel non-blocking
        try {
            SocketChannel target = SocketChannel.open();
            target.configureBlocking(false);
            target.socket().setTcpNoDelay(true);
            target.socket().setKeepAlive(true);
            target.socket().setTrafficClass(0x10); // IPTOS_LOWDELAY
            target.socket().setReceiveBufferSize(256 * 1024);
            target.socket().setSendBufferSize(256 * 1024);

            if (config.socketBinder != null) {
                config.socketBinder.bind(target.socket());
            }

            boolean connected = target.connect(new InetSocketAddress(realHost, realPort));

            c.target = target;
            c.state = ConnState.CONNECTING_TARGET;
            c.connectStartedAt = System.currentTimeMillis();

            if (connected) {
                // Immediate connect (rare for non-blocking) — proceed
                if (useUpstream) {
                    c.state = ConnState.UPSTREAM_HANDSHAKE;
                    writeUpstreamGreeting(c);
                } else {
                    c.state = ConnState.TUNNEL;
                    sendConnectReply(c, (byte) 0x00);
                }
            } else {
                // Register OP_WRITE on target to detect connect completion
                target.register(selector, SelectionKey.OP_CONNECT | SelectionKey.OP_READ, c);
            }
            // Keep reading from client in case more data arrives
            c.client.register(selector, SelectionKey.OP_READ, c);
        } catch (IOException e) {
            log_e("Socks5Server", "connect failed: " + realHost + ":" + realPort, e);
            sendConnectReply(c, (byte) 0x05);  // connection refused
            closeConnection(c.client, false);
        }
    }

    // ------------------------------------------------------------------ //
    //  Upstream (SOCKS5) handshake                                        //
    // ------------------------------------------------------------------ //

    private void writeUpstreamGreeting(Connection c) throws IOException {
        boolean needAuth = config.upstream.username != null
                        && !config.upstream.username.isEmpty();
        byte[] greeting = needAuth
                ? new byte[]{0x05, 0x01, 0x02}
                : new byte[]{0x05, 0x01, 0x00};
        writeRaw(c.target, greeting);
        c.upstreamSubstate = 0;
    }

    private void handleUpstreamHandshake(Connection c, ByteBuffer in) throws IOException {
        if (c.upstreamSubstate == 0) {
            // Method-selection reply: VER(1) METHOD(1)
            if (in.remaining() < 2) return;
            in.get();  // ver
            byte method = in.get();
            if (method == 0x02) {
                // Need to send user/pass
                byte[] u = config.upstream.username.getBytes();
                byte[] p = config.upstream.password.getBytes();
                ByteBuffer b = ByteBuffer.allocate(3 + u.length + p.length);
                b.put((byte) 0x01);
                b.put((byte) u.length); b.put(u);
                b.put((byte) p.length); b.put(p);
                b.flip();
                writeRaw(c.target, b.array(), b.limit());
                c.upstreamSubstate = 1;
                return;
            } else if (method == 0x00) {
                c.upstreamSubstate = 2;
                sendUpstreamConnect(c);
                return;
            } else {
                log_w("Socks5Server", "upstream rejected method: " + method);
                closeConnection(c.client, true);
                return;
            }
        }
        if (c.upstreamSubstate == 1) {
            // Auth reply: VER(1) STATUS(1)
            if (in.remaining() < 2) return;
            in.get();
            byte status = in.get();
            if (status != 0x00) {
                log_w("Socks5Server", "upstream auth failed");
                closeConnection(c.client, true);
                return;
            }
            c.upstreamSubstate = 2;
            sendUpstreamConnect(c);
            return;
        }
        if (c.upstreamSubstate == 2) {
            // CONNECT reply: VER(1) REP(1) RSV(1) ATYP(1) BND.ADDR(...) BND.PORT(2)
            if (in.remaining() < 4) return;
            in.get();          // ver
            byte rep = in.get();
            in.get();          // rsv
            byte atyp = in.get();
            int addrLen;
            switch (atyp) {
                case 0x01: addrLen = 4; break;
                case 0x04: addrLen = 16; break;
                case 0x03:
                    if (in.remaining() < 1) return;
                    addrLen = in.get() & 0xFF; break;
                default: addrLen = 0;
            }
            if (in.remaining() < addrLen + 2) return;
            byte[] addr = new byte[addrLen]; in.get(addr);
            in.getShort();  // port

            if (rep != 0x00) {
                log_w("Socks5Server", "upstream connect failed: rep=" + rep);
                sendConnectReply(c, rep);
                closeConnection(c.client, true);
                return;
            }

            // Upstream established — inform client of success and start tunneling
            c.state = ConnState.TUNNEL;
            sendConnectReply(c, (byte) 0x00);

            // If there is data already buffered on the target channel that
            // belongs to the post-handshake tunnel, push it to the client.
            // (Not common, but possible.)
        }
    }

    private void sendUpstreamConnect(Connection c) throws IOException {
        byte[] hostBytes = c.targetHost.getBytes();
        ByteBuffer b = ByteBuffer.allocate(6 + hostBytes.length);
        b.put((byte) 0x05);          // ver
        b.put((byte) 0x01);          // CONNECT
        b.put((byte) 0x00);          // rsv
        b.put((byte) 0x03);          // domain
        b.put((byte) hostBytes.length);
        b.put(hostBytes);
        b.putShort((short) c.targetPort);
        b.flip();
        writeRaw(c.target, b.array(), b.limit());
    }

    // ------------------------------------------------------------------ //
    //  I/O helpers                                                        //
    // ------------------------------------------------------------------ //

    private void enqueueWrite(SocketChannel ch, Deque<ByteBuffer> q, ByteBuffer src) {
        ByteBuffer copy = ByteBuffer.allocate(src.remaining());
        copy.put(src); copy.flip();
        synchronized (q) { q.addLast(copy); }
    }

    private void drainQueue(SocketChannel ch, Deque<ByteBuffer> q) throws IOException {
        while (true) {
            ByteBuffer b;
            synchronized (q) {
                b = q.peekFirst();
                if (b == null) return;
            }
            ch.write(b);
            if (b.hasRemaining()) return;
            synchronized (q) { q.pollFirst(); }
        }
    }

    private void updateInterestOps(Connection c) {
        try {
            int clientOps = SelectionKey.OP_READ;
            if (!c.clientOutQueue.isEmpty()) clientOps |= SelectionKey.OP_WRITE;
            if (c.client.keyFor(selector) != null)
                c.client.keyFor(selector).interestOps(clientOps);

            if (c.target != null && c.target.isOpen()) {
                int targetOps = SelectionKey.OP_READ;
                if (!c.targetOutQueue.isEmpty()) targetOps |= SelectionKey.OP_WRITE;
                if (c.target.keyFor(selector) != null)
                    c.target.keyFor(selector).interestOps(targetOps);
            }
        } catch (Exception ignored) {}
    }

    private void writeRaw(SocketChannel ch, byte[] data) throws IOException {
        writeRaw(ch, data, data.length);
    }

    private void writeRaw(SocketChannel ch, byte[] data, int len) throws IOException {
        ByteBuffer b = ByteBuffer.wrap(data, 0, len);
        while (b.hasRemaining()) {
            int w = ch.write(b);
            if (w == 0) break;
        }
    }

    private void sendConnectReply(Connection c, byte rep) throws IOException {
        // VER(5) REP RSV(0) ATYP(1=IPv4) BND.ADDR(4) BND.PORT(2)
        ByteBuffer b = ByteBuffer.allocate(10);
        b.put((byte) 0x05);
        b.put(rep);
        b.put((byte) 0x00);
        b.put((byte) 0x01);          // IPv4
        b.putInt(0);                 // 0.0.0.0
        b.putShort((short) 0);       // 0
        b.flip();
        try { while (b.hasRemaining()) c.client.write(b); }
        catch (IOException ignored) {}
    }

    // ------------------------------------------------------------------ //
    //  Connection state & cleanup                                         //
    // ------------------------------------------------------------------ //

    /**
     * Close whichever channel triggered the error.  We then look up the
     * owning Connection (via the channel map for the client side, or by
     * scanning for the target side) and tear the whole thing down.
     */
    private void closeConnection(SocketChannel ch, boolean notifyListener) {
        Connection c = connections.remove(ch);
        if (c == null) {
            // Maybe `ch` is a target channel — find the connection that owns it.
            for (Connection cc : new ArrayList<>(connections.values())) {
                if (cc.target == ch) { c = cc; connections.remove(cc.client); break; }
            }
        }
        if (c == null) {
            try { ch.close(); } catch (Exception ignored) {}
            return;
        }
        closeConnection(c, notifyListener);
    }

    private void closeConnection(Connection c, boolean notifyListener) {
        connections.remove(c.client);
        if (notifyListener && config.trafficListener != null) {
            try {
                config.trafficListener.onClientDisconnected(
                        c.clientIp, c.clientPort, c.uploaded, c.downloaded);
            } catch (Exception ignored) {}
        }
        try { if (c.client != null) c.client.close(); } catch (Exception ignored) {}
        try { if (c.target != null) c.target.close(); } catch (Exception ignored) {}
    }

    // ------------------------------------------------------------------ //
    //  Helpers                                                            //
    // ------------------------------------------------------------------ //

    private static String formatIpv6(byte[] b) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 16; i += 2) {
            if (i > 0) sb.append(':');
            sb.append(String.format("%02x%02x", b[i] & 0xFF, b[i + 1] & 0xFF));
        }
        return sb.toString();
    }

    private void log_d(String tag, String msg) { if (config.logger != null) config.logger.d(tag, msg); }
    private void log_i(String tag, String msg) { if (config.logger != null) config.logger.i(tag, msg); }
    private void log_w(String tag, String msg) { if (config.logger != null) config.logger.w(tag, msg); }
    private void log_e(String tag, String msg, Throwable t) { if (config.logger != null) config.logger.e(tag, msg, t); }


    // ------------------------------------------------------------------ //
    //  Internal state                                                     //
    // ------------------------------------------------------------------ //

    private enum ConnState {
        METHOD_SELECT,
        AUTH,
        REQUEST,
        CONNECTING_TARGET,
        UPSTREAM_HANDSHAKE,
        TUNNEL
    }

    private static final class Connection {
        SocketChannel client;
        SocketChannel target;
        String clientIp;
        int    clientPort;
        String targetHost;
        int    targetPort;
        boolean targetIsUpstream;

        ConnState state = ConnState.METHOD_SELECT;
        int upstreamSubstate = 0;
        long connectStartedAt;
        long lastActivity = System.currentTimeMillis();

        long uploaded;
        long downloaded;

        final Deque<ByteBuffer> clientOutQueue = new ArrayDeque<>();
        final Deque<ByteBuffer> targetOutQueue = new ArrayDeque<>();
    }
}
