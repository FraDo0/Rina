package com.proxyapp.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.proxyapp.data.ProxyConfig
import com.proxyapp.ui.components.SectionHeader
import com.proxyapp.ui.theme.SignatureLime
import com.proxyapp.ui.theme.StatusActive
import com.proxyapp.ui.theme.StatusConnecting

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    vm: com.proxyapp.ui.viewmodel.ProxyViewModel
) {
    val config by vm.config.collectAsState()
    val state by vm.state.collectAsState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = "Settings",
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold
        )

        // ---- UI Theme Selector --------------------------------------------
        SectionHeader("UI Theme Style")
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Select Application Visual Theme", style = MaterialTheme.typography.bodyMedium)
                
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    listOf(
                        ProxyConfig.AppThemeMode.ONYX_GOLD to "Onyx Gold (Dark)",
                        ProxyConfig.AppThemeMode.PAPER_MONO to "Paper Mono (Light)"
                    ).forEachIndexed { idx, (mode, label) ->
                        SegmentedButton(
                            selected = config.appThemeMode == mode,
                            onClick = { vm.updateConfig { c -> c.copy(appThemeMode = mode) } },
                            shape = SegmentedButtonDefaults.itemShape(index = idx, count = 2),
                            modifier = Modifier.weight(1f),
                            label = { Text(label, style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                }
            }
        }

        // ---- Adaptive Upload Control & SQM Latency Shaper ----------------
        val shaperCfg = config.shaperConfig
        SectionHeader("Adaptive Upload Control (SQM)")
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                ToggleRow(
                    label = "Enable Adaptive Upload Shaping",
                    checked = shaperCfg.enabled,
                    onCheckedChange = { v ->
                        vm.updateConfig { c -> c.copy(shaperConfig = c.shaperConfig.copy(enabled = v)) }
                    }
                )

                if (shaperCfg.enabled) {
                    Text(
                        text = "Controls cellular upload throughput right below bufferbloat threshold.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Text(
                        text = "Initial Upload Limit: ${shaperCfg.initialUploadCapKbps} KB/s (${String.format(java.util.Locale.US, "%.1f", shaperCfg.initialUploadCapKbps * 8 / 1024f)} Mbps)",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Bold
                    )

                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        listOf(
                            500 to "500 KB/s",
                            700 to "700 KB/s",
                            1000 to "1 MB/s",
                            2000 to "2 MB/s"
                        ).forEachIndexed { idx, (cap, label) ->
                            SegmentedButton(
                                selected = shaperCfg.initialUploadCapKbps == cap,
                                onClick = {
                                    vm.updateConfig { c ->
                                        c.copy(shaperConfig = c.shaperConfig.copy(initialUploadCapKbps = cap))
                                    }
                                },
                                shape = SegmentedButtonDefaults.itemShape(index = idx, count = 4),
                                label = { Text(label, style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Automatic Latency Adjustment", style = MaterialTheme.typography.bodyMedium)
                        Switch(
                            checked = shaperCfg.autoAdjust,
                            onCheckedChange = { v ->
                                vm.updateConfig { c -> c.copy(shaperConfig = c.shaperConfig.copy(autoAdjust = v)) }
                            }
                        )
                    }

                    // Live Metrics Card inside Settings
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("Live SQM Shaper Metrics", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Current Upload Cap:", style = MaterialTheme.typography.bodySmall)
                                Text("${state.uploadCapKbps} KB/s", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.primary)
                            }
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Baseline Ping:", style = MaterialTheme.typography.bodySmall)
                                Text("${state.baselinePingMs} ms", style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.primary)
                            }
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Queue Delay:", style = MaterialTheme.typography.bodySmall)
                                Text("${state.queueDelayMs} ms", style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, color = if (state.queueDelayMs > 60) StatusConnecting else MaterialTheme.colorScheme.primary)
                            }
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Shaper State:", style = MaterialTheme.typography.bodySmall)
                                Text(state.shaperState, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }
            }
        }

        // ---- Auto Refresh & Ping Recalibration Settings --------------------
        SectionHeader("Auto Refresh & Recalibration")
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Connection & UI Refresh Interval", style = MaterialTheme.typography.bodyMedium)
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    listOf(
                        10 to "10s",
                        20 to "20s",
                        30 to "30s",
                        0 to "Off"
                    ).forEachIndexed { idx, (sec, label) ->
                        SegmentedButton(
                            selected = config.autoRefreshIntervalSec == sec,
                            onClick = { vm.updateConfig { c -> c.copy(autoRefreshIntervalSec = sec) } },
                            shape = SegmentedButtonDefaults.itemShape(index = idx, count = 4),
                            label = { Text(label) }
                        )
                    }
                }
                
                Spacer(modifier = Modifier.height(12.dp))
                
                Text("Auto-Recalibration (Ping Mode)", style = MaterialTheme.typography.bodyMedium)
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    listOf(
                        ProxyConfig.PingRefreshMode.AGGRESSIVE to "Max",
                        ProxyConfig.PingRefreshMode.MILD to "Mild",
                        ProxyConfig.PingRefreshMode.SOFT to "Soft",
                        ProxyConfig.PingRefreshMode.OFF to "Off"
                    ).forEachIndexed { idx, (mode, label) ->
                        SegmentedButton(
                            selected = config.pingRefreshMode == mode,
                            onClick = { vm.updateConfig { c -> c.copy(pingRefreshMode = mode) } },
                            shape = SegmentedButtonDefaults.itemShape(index = idx, count = 4),
                            label = { Text(label) }
                        )
                    }
                }
                Text(
                    text = "Max: >100ms for 2s | Mild: >200ms for 4s | Soft: >300ms for 5s",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // ---- Direct Mobile Data Routing ----------------------------------
        SectionHeader("Direct Mobile Data Routing")
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ToggleRow(
                    label = "Force outbound traffic to Mobile Data (Cellular)",
                    checked = config.forceMobileData,
                    onCheckedChange = { v ->
                        vm.updateConfig { c -> c.copy(forceMobileData = v) }
                        if (state.running) vm.restartProxy()
                    }
                )
                Text(
                    text = "Binds outbound target sockets to mobile cellular data. Essential for hotspot tethering.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // ---- Proxy Mode (HTTP / SOCKS5 / Both) ---------------------------
        SectionHeader("Proxy Mode")
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    ProxyConfig.ServerMode.values().forEachIndexed { idx, mode ->
                        SegmentedButton(
                            selected = config.serverMode == mode,
                            onClick = { vm.updateConfig { c -> c.copy(serverMode = mode) } },
                            shape = SegmentedButtonDefaults.itemShape(index = idx, count = 3),
                            label = { Text(when (mode) {
                                ProxyConfig.ServerMode.BOTH -> "Both"
                                ProxyConfig.ServerMode.HTTP_ONLY -> "HTTP"
                                ProxyConfig.ServerMode.SOCKS5_ONLY -> "SOCKS5"
                            }) }
                        )
                    }
                }
            }
        }

        // ---- Ports -------------------------------------------------------
        SectionHeader("Ports")
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                var httpText by remember(config.httpPort) { mutableStateOf(config.httpPort.toString()) }
                var socksText by remember(config.socks5Port) { mutableStateOf(config.socks5Port.toString()) }

                val httpParsed = httpText.toIntOrNull()
                val socksParsed = socksText.toIntOrNull()
                val isHttpValid = httpParsed != null && httpParsed in 1024..65535
                val isSocksValid = socksParsed != null && socksParsed in 1024..65535
                val hasChanges = (isHttpValid && httpParsed != config.httpPort) || (isSocksValid && socksParsed != config.socks5Port)

                OutlinedTextField(
                    value = httpText,
                    onValueChange = { httpText = it },
                    label = { Text("HTTP Port") },
                    isError = !isHttpValid,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = socksText,
                    onValueChange = { socksText = it },
                    label = { Text("SOCKS5 Port") },
                    isError = !isSocksValid,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth()
                )

                if (hasChanges) {
                    Button(
                        onClick = {
                            if (isHttpValid && isSocksValid) {
                                vm.updateConfig { c ->
                                    c.copy(httpPort = httpParsed!!, socks5Port = socksParsed!!)
                                }
                                vm.showToast("Port configuration updated!")
                            }
                        },
                        enabled = isHttpValid && isSocksValid,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(if (state.running) "Apply & Restart Proxy" else "Save Ports")
                    }
                }
            }
        }

        // ---- DNS Resolver ------------------------------------------------
        SectionHeader("DNS Resolver")
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    listOf(
                        ProxyConfig.DnsMode.GOOGLE to "Google",
                        ProxyConfig.DnsMode.CLOUDFLARE to "Cloudflare",
                        ProxyConfig.DnsMode.QUAD9 to "Quad9"
                    ).forEachIndexed { idx, (mode, label) ->
                        SegmentedButton(
                            selected = config.dnsMode == mode,
                            onClick = { vm.updateConfig { c -> c.copy(dnsMode = mode) } },
                            shape = SegmentedButtonDefaults.itemShape(index = idx, count = 3),
                            label = { Text(label) }
                        )
                    }
                }
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    listOf(
                        ProxyConfig.DnsMode.ADGUARD to "AdGuard",
                        ProxyConfig.DnsMode.LOCAL to "Local",
                        ProxyConfig.DnsMode.CUSTOM to "Custom"
                    ).forEachIndexed { idx, (mode, label) ->
                        SegmentedButton(
                            selected = config.dnsMode == mode,
                            onClick = { vm.updateConfig { c -> c.copy(dnsMode = mode) } },
                            shape = SegmentedButtonDefaults.itemShape(index = idx, count = 3),
                            label = { Text(label) }
                        )
                    }
                }
                if (config.dnsMode == ProxyConfig.DnsMode.CUSTOM) {
                    OutlinedTextField(
                        value = config.customDns,
                        onValueChange = { v -> vm.updateConfig { c -> c.copy(customDns = v) } },
                        label = { Text("Custom DNS Server IP") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        // ---- Auth --------------------------------------------------------
        SectionHeader("Authentication")
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Enable username/password auth")
                    Switch(
                        checked = config.authEnabled,
                        onCheckedChange = { v -> vm.updateConfig { c -> c.copy(authEnabled = v) } }
                    )
                }
                if (config.authEnabled) {
                    OutlinedTextField(
                        value = config.authUsername,
                        onValueChange = { v -> vm.updateConfig { c -> c.copy(authUsername = v) } },
                        label = { Text("Username") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = config.authPassword,
                        onValueChange = { v -> vm.updateConfig { c -> c.copy(authPassword = v) } },
                        label = { Text("Password") },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        // ---- Access control ----------------------------------------------
        SectionHeader("Access Control")
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    ProxyConfig.AccessMode.values().forEachIndexed { idx, mode ->
                        SegmentedButton(
                            selected = config.accessMode == mode,
                            onClick = { vm.updateConfig { c -> c.copy(accessMode = mode) } },
                            shape = SegmentedButtonDefaults.itemShape(
                                index = idx,
                                count = ProxyConfig.AccessMode.values().size
                            ),
                            label = { Text(when (mode) {
                                ProxyConfig.AccessMode.ALLOW_ALL -> "Allow all"
                                ProxyConfig.AccessMode.ALLOW_LIST -> "Allow list"
                                ProxyConfig.AccessMode.BLOCK_LIST -> "Block list"
                            }) }
                        )
                    }
                }
                if (config.accessMode == ProxyConfig.AccessMode.ALLOW_LIST) {
                    OutlinedTextField(
                        value = config.allowedIps.joinToString("\n"),
                        onValueChange = { v ->
                            vm.updateConfig { c ->
                                c.copy(allowedIps = v.split("\n").map { it.trim() }.filter { it.isNotEmpty() })
                            }
                        },
                        label = { Text("Allowed IPs (one per line)") },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (config.accessMode == ProxyConfig.AccessMode.BLOCK_LIST) {
                    OutlinedTextField(
                        value = config.blockedIps.joinToString("\n"),
                        onValueChange = { v ->
                            vm.updateConfig { c ->
                                c.copy(blockedIps = v.split("\n").map { it.trim() }.filter { it.isNotEmpty() })
                            }
                        },
                        label = { Text("Blocked IPs (one per line)") },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        // ---- Background behavior -----------------------------------------
        SectionHeader("Background")
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ToggleRow(
                    label = "Wake lock (prevent sleep)",
                    checked = config.wakeLockEnabled,
                    onCheckedChange = { v -> vm.updateConfig { c -> c.copy(wakeLockEnabled = v) } }
                )
                ToggleRow(
                    label = "Auto-start on tethering",
                    checked = config.autoStartOnTether,
                    onCheckedChange = { v -> vm.updateConfig { c -> c.copy(autoStartOnTether = v) } }
                )
                ToggleRow(
                    label = "Log visited domains",
                    checked = config.logDomains,
                    onCheckedChange = { v -> vm.updateConfig { c -> c.copy(logDomains = v) } }
                )
                ToggleRow(
                    label = "Enable IPv6",
                    checked = config.ipv6Enabled,
                    onCheckedChange = { v -> vm.updateConfig { c -> c.copy(ipv6Enabled = v) } }
                )
            }
        }

        // ---- Upstream ----------------------------------------------------
        SectionHeader("Upstream Proxy (Chaining)")
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ToggleRow(
                    label = "Forward through upstream",
                    checked = config.upstreamEnabled,
                    onCheckedChange = { v -> vm.updateConfig { c -> c.copy(upstreamEnabled = v) } }
                )
                if (config.upstreamEnabled) {
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        com.proxyapp.data.UpstreamConfig.Type.values()
                            .filter { it != com.proxyapp.data.UpstreamConfig.Type.NONE }
                            .forEachIndexed { idx, t ->
                                SegmentedButton(
                                    selected = config.upstream.type == t,
                                    onClick = { vm.updateConfig { c ->
                                        c.copy(upstream = c.upstream.copy(type = t))
                                    } },
                                    shape = SegmentedButtonDefaults.itemShape(index = idx, count = 2),
                                    label = { Text(t.name) }
                                )
                            }
                    }
                    OutlinedTextField(
                        value = config.upstream.host,
                        onValueChange = { v -> vm.updateConfig { c ->
                            c.copy(upstream = c.upstream.copy(host = v))
                        } },
                        label = { Text("Upstream host") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = config.upstream.port.toString(),
                        onValueChange = { v -> v.toIntOrNull()?.let { p ->
                            vm.updateConfig { c -> c.copy(upstream = c.upstream.copy(port = p)) }
                        } },
                        label = { Text("Upstream port") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = config.upstream.username,
                        onValueChange = { v -> vm.updateConfig { c ->
                            c.copy(upstream = c.upstream.copy(username = v))
                        } },
                        label = { Text("Upstream username (optional)") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = config.upstream.password,
                        onValueChange = { v -> vm.updateConfig { c ->
                            c.copy(upstream = c.upstream.copy(password = v))
                        } },
                        label = { Text("Upstream password (optional)") },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
