package com.proxyapp.proxy.socks5;

/**
 * Configuration for the SOCKS5 server.  Plain Java POJO so the Java NIO
 * code can consume it without depending on Kotlin runtime classes.
 */
public class Socks5Config {

    public String listenHost = "0.0.0.0";
    public int listenPort = 1080;

    public boolean authEnabled = false;
    public String username = "";
    public String password = "";

    /** Optional upstream SOCKS5/HTTP proxy.  Null means go direct. */
    public UpstreamConfig upstream = null;

    /** When non-null, called for every new connection attempt to decide
     *  whether to allow it and whether to force direct/proxy/block. */
    public RoutingDecision routing = null;

    /** When non-null, called for every accepted TCP connection so the
     *  Kotlin side can track per-client traffic & connection count. */
    public TrafficListener trafficListener = null;

    /** When non-null, called to resolve hostnames instead of using the
     *  platform default resolver (used for "resolve via SOCKS5" mode). */
    public DnsResolver dnsResolver = null;

    /** Optional access control callback.  Null means allow all. */
    public AccessControl accessControl = null;

    /** Optional socket binder to route outbound target sockets directly. */
    public SocketBinder socketBinder = null;

    /** Optional AQM Traffic Scheduler for fair-share queueing. */
    public com.proxyapp.proxy.AqmTrafficScheduler aqmScheduler = null;
    public java.util.concurrent.Callable<Integer> activeClientCountSupplier = null;

    /** Optional Adaptive Upload Traffic Shaper. */
    public com.proxyapp.shaper.AdaptiveTrafficShaper trafficShaper = null;

    /** Optional Unified Traffic Controller. */
    public com.proxyapp.traffic.TrafficController trafficController = null;
    public java.util.function.Function<String, String> clientIdSupplier = null;

    /** Optional logger.  Null means no logging. */
    public Logger logger = null;

    /** SO backlog for the listening socket. */
    public int backlog = 50;

    /** Connect timeout for outbound (target) sockets, ms. */
    public int connectTimeoutMs = 10_000;

    /** Idle timeout for established connections, ms.  0 = no timeout. */
    public int idleTimeoutMs = 0;


    // ---- Functional interfaces (Java 8 style, no Android deps) -----------

    public enum Action { DIRECT, PROXY, BLOCK }

    public interface RoutingDecision {
        /**
         * @param targetHost hostname or IP (literal)
         * @param targetPort port
         * @return action to take.  Null means default (PROXY if upstream
         *         configured, DIRECT otherwise).
         */
        Action decide(String targetHost, int targetPort);
    }

    public interface TrafficListener {
        void onClientConnected(String clientIp, int clientPort, String targetHost, int targetPort);
        void onClientDisconnected(String clientIp, int clientPort, long up, long down);
        void onBytes(String clientIp, long up, long down);
    }

    public interface DnsResolver {
        /** Resolve a hostname to a literal IP.  Return null on failure. */
        String resolve(String hostname);
    }

    public interface AccessControl {
        /** @return true to allow the client connection. */
        boolean allow(String clientIp);
    }

    public interface SocketBinder {
        /** Bind outbound target socket to specific network interface before connect. */
        void bind(java.net.Socket socket) throws java.io.IOException;
    }

    public interface Logger {
        void d(String tag, String msg);
        void i(String tag, String msg);
        void w(String tag, String msg);
        void e(String tag, String msg, Throwable t);
    }


    // ---- Upstream --------------------------------------------------------

    public static class UpstreamConfig {
        public enum Type { SOCKS5, HTTP }
        public Type type = Type.SOCKS5;
        public String host = "";
        public int port = 1080;
        public String username = "";
        public String password = "";
        /** Optional second hop for chaining. */
        public UpstreamConfig secondHop = null;
    }
}
