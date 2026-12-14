# Rina — Android HTTP & SOCKS5 Proxy

A self-contained Android app that turns your phone into a HTTP + SOCKS5 proxy
server for tethered devices (laptops, PCs, other phones).  Designed to be
configured manually by clients (no system-wide VPN interception), so it works
on any Android 10+ device without root.

```
                ┌──────────────────────────┐
                │      Android Phone       │
Hotspot ────────┤  HTTP Proxy :8080        │
                │  SOCKS5    :1080         │
USB Tether ─────┤         │                │
                │         ▼                │
                │   Android Network        │
                │         │                │
                └─────────┼────────────────┘
                          │
                       Internet
```

With an upstream proxy configured:

```
Laptop / PC
   │  Wi-Fi hotspot / USB tether
   ▼
Android Phone (this app)
   │  HTTP/SOCKS5
   ▼
Upstream Proxy  (e.g. your home server, a paid SOCKS5, a corporate HTTP proxy)
   │
   ▼
Internet
```

---

## Screenshots

| | Dark (Onyx Gold) | Light (Paper Mono) |
|---|---|---|
| **Connected** | ![Dashboard connected, dark theme](docs/screenshots/obsidian20disconnected.png) | ![Dashboard connected, light theme](docs/screenshots/ss1-light.jpg) |
| **Stopped, live traffic** | ![Dashboard stopped, dark theme](docs/screenshots/ss2-dark.jpg) | ![Dashboard stopped, light theme](docs/screenshots/ss2-light.jpg) |

**Demo video (2 min):** [docs/rina-demo.mp4](docs/rina-demo.mp4)

---

## Features

### Core
- **HTTP proxy** on a configurable port (default 8080) — handles plain HTTP and
  HTTPS via the `CONNECT` method.
- **SOCKS5 proxy** on a configurable port (default 1080) — RFC 1928 + RFC 1929
  (user/pass auth), CONNECT method, IPv4/IPv6/domain-name address types.
- **Start / stop / restart** with graceful connection draining.

### Status & monitoring
- Live status (running / stopped / starting) shown on the dashboard and in the
  persistent notification.
- Connected clients list with IP, hostname (when discoverable), connection time,
  last-active time, and per-client traffic.
- Live upload/download speed and total transferred bytes.
- Per-client traffic breakdown on the Traffic screen.

### Access control
- Three modes: allow all, allow-list, block-list.
- Optional username/password auth for both HTTP (Basic-Auth) and SOCKS5
  (RFC 1929).

### Port configuration
- HTTP and SOCKS5 ports independently configurable (1024–65535).
- Port availability check at configuration time.

### Tethering
- Detects Wi-Fi hotspot, USB tethering, Bluetooth tethering, and Ethernet.
- Shows the phone's gateway IP (e.g. `192.168.43.1`) and the full client-proxy
  string to enter on the laptop (`SOCKS5 192.168.43.1:1080`).
- Optional auto-start when tethering becomes active.

### Foreground service
- Persistent notification while the proxy is running, showing ports and client
  count.
- Optional wake lock to prevent the phone from dozing off (which would close
  established TCP connections).
- Survives screen-off and app-swap (subject to manufacturer battery
  optimizations — see "Troubleshooting").

### Logs
- In-memory ring buffer (last 2000 entries) of connection logs, errors, and
  optional domain logging.
- Color-coded by level (DEBUG / INFO / WARN / ERROR) and shown in a scrollable
  list.

### DNS modes
- **Local resolution** — the phone resolves hostnames itself (default).
- **Via SOCKS5** — hostnames are forwarded verbatim to the upstream SOCKS5
  proxy, which is useful when the phone's DNS would return geo-fenced answers.
- **Custom DNS** — a custom DNS server IP is queried via raw DNS-over-UDP.

### IPv4 / IPv6
- IPv4 is fully supported.  IPv6 is parsed correctly; full IPv6 listening is
  opt-in via Settings.

### Profiles
- Three built-in presets (`Normal`, `Gaming`, `Browser`) plus the ability to
  extend with custom profiles.
- Each profile bundles its own port pair, DNS mode, and routing rules.

### Routing rules
- Per-connection rules based on domain, domain suffix, or IP/CIDR.
- Three actions: `DIRECT` (bypass upstream), `PROXY` (force upstream),
  `BLOCK` (drop).
- Rules evaluated top-down by priority.  First match wins.

### Upstream proxy & chaining
- The Android proxy can forward all traffic through an upstream HTTP or SOCKS5
  proxy.
- Supported chains:
  - local SOCKS5 → upstream SOCKS5 → internet
  - local HTTP    → upstream SOCKS5 → internet
  - local HTTP    → upstream HTTP    → internet
- Upstream auth supported for both HTTP (Basic) and SOCKS5 (user/pass).

---

## Architecture

### Source layout

```
app/src/main/java/com/proxyapp/
├── ProxyApplication.kt            # Application entry point
├── MainActivity.kt                # Compose host + bottom-nav
│
├── data/                          # Plain data classes (Gson-serializable)
│   ├── ProxyConfig.kt             #   persisted proxy configuration
│   ├── ProxyState.kt              #   live UI state snapshot
│   ├── ClientInfo.kt              #   one connected client
│   ├── RoutingRule.kt             #   one routing rule
│   ├── ProxyProfile.kt            #   a named profile (config + rules)
│   └── LogEntry.kt                #   one log line
│
├── service/
│   └── ProxyService.kt            # Foreground service, owns ProxyEngine
│
├── receiver/
│   └── TetheringReceiver.kt       # Auto-start on hotspot/USB tether
│
├── proxy/
│   ├── ProxyEngine.kt             # Orchestrator — start/stop/config-apply
│   ├── HttpProxyServer.kt         # NanoHTTPD wrapper + CONNECT + chaining
│   ├── AccessControl.kt           # IP allow/block + auth + DNS + traffic
│   └── socks5/                    # ★ JAVA NIO SOCKS5 (Kotlin/Java interop)
│       ├── Socks5Config.java      #   Java POJO config + functional ifaces
│       └── Socks5Server.java      #   Single-threaded NIO SOCKS5 server
│
├── net/
│   ├── NetworkUtils.kt            # Gateway IP, port check, external IP
│   └── (TetheringDetector inside NetworkUtils.kt)
│
├── ui/
│   ├── theme/                     # Compose Material 3 theme
│   ├── navigation/Screen.kt       # Bottom-nav destinations
│   ├── components/                # Reusable Compose components
│   ├── screens/                   # One Compose file per screen
│   └── viewmodel/ProxyViewModel.kt
│
└── util/
    ├── Prefs.kt                   # SharedPreferences + Gson persistence
    └── Logger.kt                  # In-memory ring buffer + SharedFlow
```

### Tech choices

| Layer             | Choice                                  | Why                                                                                  |
|-------------------|-----------------------------------------|--------------------------------------------------------------------------------------|
| Language          | Kotlin core + Java NIO SOCKS5           | Kotlin for UI / coroutines / VM, Java to demonstrate interop and to keep the NIO code free of Kotlin runtime magic. |
| UI                | Jetpack Compose (Material 3) + XML      | Compose for screens; XML kept for the custom notification layout and a routing-rule dialog template. |
| HTTP server       | NanoHTTPD 2.3.1                         | Tiny, well-known, supports HTTP CONNECT tunneling out of the box.                    |
| SOCKS5 server     | Custom Java NIO                         | Single selector thread, full control over the protocol, no extra deps.              |
| Min Android       | API 24 (Android 7.0) per `app/build.gradle.kts` | Android 10+ recommended for the cleanest foreground-service behavior.               |
| Persistence       | SharedPreferences + Gson                | Single-user app; avoids the coroutine plumbing DataStore would require.             |
| Async             | Kotlin Coroutines + Flow                | Standard for Compose + VM.                                                           |

### Data flow

```
UI (Compose) ──► ProxyViewModel ──► ProxyService (bound) ──► ProxyEngine
                                                                       │
                                                                       ├──► HttpProxyServer (NanoHTTPD)
                                                                       ├──► Socks5Server   (Java NIO)
                                                                       ├──► AccessControl
                                                                       ├──► RoutingEngine
                                                                       ├──► AuthManager
                                                                       ├──► DnsResolver
                                                                       └──► TrafficCounter
                                                                      
                       ◄── StateFlow ◄──    ◄── StateFlow ◄──
```

UI never touches the engine directly; it always goes through the VM, which
binds to the foreground service and reads/writes state via the binder.

---

## Build

### Prerequisites
- **Android Studio Hedgehog (2023.1.1)** or newer
- **JDK 17** (bundled with recent Android Studio)
- **Android SDK** with platform 34 (Android 14) and build-tools 34.x
- Internet access (Gradle will download ~250 MB of dependencies on first build)

### Steps
1. Unzip the project.
2. Open the folder in Android Studio: `File → Open → select the project root`.
3. Wait for Gradle sync to finish (first sync downloads dependencies).
4. Connect an Android 10+ device with USB debugging enabled (or start an
   emulator).
5. Press **Run** (Shift+F10) — Android Studio installs the APK and launches it.

### Building an APK from the command line
The Gradle wrapper jar is included, so you can build directly:

```bash
cd Rina
./gradlew assembleDebug
# → app/build/outputs/apk/debug/app-debug.apk
```

For a release build (signed):
```bash
./gradlew assembleRelease
# → app/build/outputs/apk/release/app-release-unsigned.apk
# Sign with apksigner / jarsigner before installing.
```

### Installing via adb
```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

> **Note on `local.properties`**: Android Studio creates this file
> automatically pointing to your Android SDK install.  If you're building
> from the CLI only, create it manually:
> ```
> sdk.dir=/path/to/Android/Sdk
> ```

---

## Usage

### First run
1. Open the app.  The dashboard shows the proxy is **Stopped**.
2. Tap **Start Proxy**.  Android will prompt for notification permission
   (required for the foreground service) — grant it.
3. The dashboard now shows:
   - HTTP address: `0.0.0.0:8080`
   - SOCKS5 address: `0.0.0.0:1080`
4. Enable your phone's Wi-Fi hotspot (Settings → Network → Hotspot & tethering).
5. The dashboard updates to show the **gateway IP** (e.g. `192.168.43.1`) and
   displays the client-proxy string.

### Connect a laptop
On a laptop connected to the phone's hotspot:

**macOS** — System Settings → Network → Wi-Fi → Details → Proxies:
- HTTP Proxy: `192.168.43.1:8080`
- SOCKS Proxy: `192.168.43.1:1080`

**Windows** — Settings → Network & Internet → Proxy → Manual proxy setup:
- Address: `192.168.43.1`, Port: `8080`

**Linux**:
```bash
export http_proxy=http://192.168.43.1:8080
export https_proxy=http://192.168.43.1:8080
# or for SOCKS5
export all_proxy=socks5://192.168.43.1:1080
```

**curl test**:
```bash
curl -x http://192.168.43.1:8080 https://example.com
curl -x socks5://192.168.43.1:1080 https://example.com
```

The **Clients** screen on the phone should show the laptop's IP and the
**Traffic** screen should start counting bytes.

### Configuring an upstream proxy
1. Open **Settings → Upstream Proxy (Chaining)**.
2. Toggle **Forward through upstream** on.
3. Choose the upstream type (HTTP or SOCKS5) and enter host/port/credentials.
4. The proxy will restart automatically.  All client traffic now flows
   `laptop → phone → upstream → internet`.

### Setting up routing rules
1. Open **Rules**.
2. Tap **Add rule**.
3. Choose action (DIRECT / PROXY / BLOCK), type (domain / domain suffix /
   IP-CIDR), and value.
4. Rules apply immediately to new connections.

Example rules:
- `BLOCK · DOMAIN_SUFFIX · .doubleclick.net` — block ads at the proxy.
- `DIRECT · DOMAIN_SUFFIX · .steamcontent.com` — bypass upstream for game
  downloads (lowest latency).
- `DIRECT · IP_CIDR · 10.0.0.0/8` — keep corporate traffic off the upstream.

---

## Troubleshooting

### "Port already in use"
Another app (or a previous instance of this app) is holding the port.  Wait
a few seconds for the OS to release it, or change the port in Settings.

### Client can't connect
1. Verify the phone's hotspot is on and the client is associated to it.
2. Verify the gateway IP on the dashboard matches what the client is using.
   Some manufacturers use `192.168.42.1` (USB) or `192.168.49.1` (Wi-Fi direct)
   instead of the classic `192.168.43.1`.
3. Verify the proxy is shown as **Running**.
4. Check the **Logs** screen for ACL rejects or auth failures.
5. On Android 11+ the hotspot may be on a different subnet from the phone's
   regular Wi-Fi — use the IP shown on the dashboard, not the one from
   Wi-Fi settings.

### Proxy dies when the screen is off
Most likely cause: manufacturer battery optimizations (Xiaomi MIUI, Huawei
EMUI, Samsung OneUI, Oppo ColorOS).  Fix:
1. Settings → Apps → Rina → Battery → **Unrestricted**.
2. Settings → Apps → Rina → **Disable battery optimization**.
3. On some ROMs you also need to enable **Auto-start** and **Background
   pop-up** permissions.

The wake lock (enabled by default) keeps the CPU awake while the proxy is
running, but it cannot override manufacturer-applied app-freezer states.

### CONNECT method doesn't tunnel HTTPS
NanoHTTPD's CONNECT handling has known limitations.  The current implementation
attempts a bidirectional pump after returning 200, but in some NanoHTTPD
versions the underlying IHTTPSession's streams may not be wired correctly
for raw tunneling.  If HTTPS sites fail to load, try:
- Using SOCKS5 instead of HTTP for HTTPS — the Java NIO SOCKS5 implementation
  is fully reliable for raw TCP tunneling.
- Or replace the HTTP CONNECT handling with a custom `ServerSocket`-based
  implementation (see `HttpProxyServer.handleConnect()`).

### External IP test fails
The Test screen calls `https://api.ipify.org` to fetch the external IP.  If
your network blocks this domain, the test will fail but the proxy itself is
probably fine — try `curl https://ifconfig.me` from the client instead.

### Upstream SOCKS5 auth fails
The implementation follows RFC 1929.  If your upstream uses a non-standard
auth scheme (e.g. SOCKS4 or a proprietary protocol), it won't work.  Test
with a known-good SOCKS5 server (e.g. `ssh -D 1080 user@server`).

---

## Known limitations

- **UDP ASSOCIATE** is not implemented in the SOCKS5 server.  Only TCP
  `CONNECT` is supported.
- **BIND** method (RFC 1928 §3.2) is not implemented.  Rarely used in
  practice; only matters for FTP active mode.
- **HTTP CONNECT tunneling** relies on NanoHTTPD's `IHTTPSession` socket
  access, which is finicky.  SOCKS5 is the more reliable path for HTTPS.
- **Multi-hop chaining** beyond two hops is not yet wired through the UI
  (the data model supports it but only a single upstream + optional secondHop
  is exposed).
- **Per-client speed graphs** are not implemented — only instantaneous speed
  numbers are shown.
- The `TetheringReceiver` listens for `TETHER_STATE_CHANGED` and
  `WIFI_AP_STATE_CHANGED`, which are protected broadcasts.  Some ROMs do
  deliver them to non-system apps; some don't.  The receiver is best-effort
  and the auto-start feature may not work on every device.

---

## License

Licensed under the [MIT License](LICENSE).

Third-party libraries (see `app/build.gradle.kts`):

Third-party libraries (see `app/build.gradle.kts`):
- NanoHTTPD — Apache-2.0
- AndroidX — Apache-2.0
- Kotlin Coroutines — Apache-2.0
- Gson — Apache-2.0

---

## Roadmap (v2 ideas)

- Real-time per-client traffic graph (Canvas-based line chart)
- SOCKS5 UDP ASSOCIATE for DNS-over-UDP forwarding
- Multi-hop chaining UI (n upstreams, evaluated in order)
- Per-client routing rules (not just global rules)
- PCAP export of the proxy's traffic for debugging
- A companion desktop app that auto-detects the phone's hotspot and
  configures the system proxy
- WireGuard / Shadowsocks upstream support (via a plugin system)
