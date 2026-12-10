# NanoHTTPD
-keep class org.nanohttpd.** { *; }
-keep class fi.iki.elonen.** { *; }

# Keep data classes for Gson
-keep class com.proxyapp.data.** { *; }

# Keep Java NIO SOCKS5 classes
-keep class com.proxyapp.proxy.socks5.** { *; }
