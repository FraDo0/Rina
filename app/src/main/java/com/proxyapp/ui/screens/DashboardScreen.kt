package com.proxyapp.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CellTower
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Router
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.proxyapp.data.LogEntry
import com.proxyapp.data.ProxyConfig
import com.proxyapp.ui.components.SparklineGraph
import com.proxyapp.ui.components.clearFocusOnTap
import com.proxyapp.ui.components.formatBytes
import com.proxyapp.ui.components.formatSpeed
import com.proxyapp.ui.components.formatTime
import com.proxyapp.ui.navigation.Screen
import com.proxyapp.ui.theme.StatusConnecting
import com.proxyapp.ui.theme.StatusStopped
import com.proxyapp.ui.theme.SurfaceBorder
import com.proxyapp.ui.viewmodel.ProxyViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(vm: ProxyViewModel, navController: NavController? = null) {
    val state by vm.state.collectAsState()
    val config by vm.config.collectAsState()
    val uploadHist by vm.uploadHistory.collectAsState()
    val downloadHist by vm.downloadHistory.collectAsState()

    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    var showRefreshDialog by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
            .clearFocusOnTap(),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // ---- HERO POWER CONTROL CARD --------------------------------------
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, SurfaceBorder)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Top-Left Status Pill
                val isPaperMono = config.appThemeMode == ProxyConfig.AppThemeMode.PAPER_MONO
                val paperConnecting = Color(0xFF0FA3B1)
                val paperConnected = Color(0xFF044B7F)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val (statusColor, statusText) = when {
                        state.starting -> (if (isPaperMono) paperConnecting else StatusConnecting) to "● CONNECTING…"
                        state.running  -> (if (isPaperMono) paperConnected else MaterialTheme.colorScheme.primary) to "● ACTIVE"
                        else           -> StatusStopped to "● STOPPED"
                    }
                    Surface(
                        color = statusColor.copy(alpha = 0.15f),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(
                            text = statusText,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = statusColor,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }

                    if (state.running) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            val temp by vm.batteryTemp.collectAsState()
                            if (temp != null) {
                                Text(
                                    text = "🌡️ ${String.format(java.util.Locale.US, "%.1f", temp)}°C",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(end = 8.dp)
                                )
                            }

                            IconButton(
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    vm.manualRefresh()
                                }
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Refresh,
                                    contentDescription = "Restart Proxy",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(20.dp))

                // Pulsing animation for Power Button when connecting
                val infiniteTransition = rememberInfiniteTransition(label = "PowerPulse")
                val pulseAlpha by infiniteTransition.animateFloat(
                    initialValue = 0.4f,
                    targetValue = 1.0f,
                    animationSpec = infiniteRepeatable(
                        animation = tween(700, easing = LinearEasing),
                        repeatMode = RepeatMode.Reverse
                    ),
                    label = "PulseAlpha"
                )

                // Hero 96px Power Button
                val rawButtonColor = when {
                    state.running  -> if (isPaperMono) paperConnected else MaterialTheme.colorScheme.primary
                    state.starting -> if (isPaperMono) paperConnecting else StatusConnecting
                    else           -> MaterialTheme.colorScheme.surfaceVariant
                }
                val buttonColor = if (state.starting) rawButtonColor.copy(alpha = pulseAlpha) else rawButtonColor
                val iconColor = when {
                    state.running || state.starting -> Color.White
                    else                            -> MaterialTheme.colorScheme.onSurfaceVariant
                }

                Surface(
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        if (state.running) vm.stopProxy() else vm.startProxy()
                    },
                    shape = CircleShape,
                    color = buttonColor,
                    shadowElevation = if (state.running) 12.dp else 2.dp,
                    modifier = Modifier.size(96.dp)
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.fillMaxSize()
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.PowerSettingsNew,
                            contentDescription = if (state.running) "Stop Proxy" else "Start Proxy",
                            tint = iconColor,
                            modifier = Modifier.size(48.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                Text(
                    text = when {
                        state.running  -> "CONNECTED"
                        state.starting -> "STARTING ENGINE"
                        else           -> "TAP TO CONNECT"
                    },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = when {
                        state.running  -> if (isPaperMono) paperConnected else MaterialTheme.colorScheme.primary
                        state.starting -> if (isPaperMono) paperConnecting else StatusConnecting
                        else           -> MaterialTheme.colorScheme.onSurface
                    }
                )

                if (state.running) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(top = 12.dp)
                    ) {
                        Surface(
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.15f),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.padding(bottom = 8.dp)
                        ) {
                            Text(
                                text = "⚡ Live Ping: ${state.livePingMs?.let { "$it ms" } ?: "Measuring…"}",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                            )
                        }

                        // Ping Mode Selector
                        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth(0.9f)) {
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
                                    label = { Text(label, style = MaterialTheme.typography.labelSmall) }
                                )
                            }
                        }
                    }
                }
            }
        }

        // ---- COMBINED CONNECTION CARD (Addresses + Tethering) -------------
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, SurfaceBorder)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Outlined.Router,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "Connection",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }

                HorizontalDivider(color = SurfaceBorder)

                val httpActive = state.running && (config.serverMode == ProxyConfig.ServerMode.BOTH || config.serverMode == ProxyConfig.ServerMode.HTTP_ONLY)
                val socksActive = state.running && (config.serverMode == ProxyConfig.ServerMode.BOTH || config.serverMode == ProxyConfig.ServerMode.SOCKS5_ONLY)
                val rawIp = state.gatewayIp.ifEmpty { "0.0.0.0" }

                var showHttpIp by remember { mutableStateOf(false) }
                var showSocksIp by remember { mutableStateOf(false) }

                CopyableAddressRow("HTTP", rawIp, config.httpPort, httpActive, !showHttpIp, { showHttpIp = !showHttpIp }, context, haptic)
                CopyableAddressRow("SOCKS5", rawIp, config.socks5Port, socksActive, !showSocksIp, { showSocksIp = !showSocksIp }, context, haptic)

                HorizontalDivider(color = SurfaceBorder)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Authentication",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = if (config.authEnabled) "🔒 Protected (${config.authUsername.ifEmpty { "user" }})"
                               else "🔓 Disabled",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = if (config.authEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                HorizontalDivider(color = SurfaceBorder)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Tethering",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = if (state.tetheringActive) "● ${state.tetheringLabel}" else "Inactive",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = if (state.tetheringActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // ---- DIRECT MOBILE DATA ROUTING CARD ------------------------------
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, SurfaceBorder)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Outlined.CellTower,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "Direct Mobile Data Routing",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    Switch(
                        checked = config.forceMobileData,
                        onCheckedChange = { enabled ->
                            vm.updateConfig { c -> c.copy(forceMobileData = enabled) }
                            if (state.running) vm.restartProxy()
                        }
                    )
                }

                HorizontalDivider(color = SurfaceBorder)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Cellular Carrier",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = state.carrierName.ifEmpty { "Cellular Carrier" },
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Mobile Data Status",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    val statusText = when {
                        !config.forceMobileData -> "Default System Route"
                        state.cellularActive -> if (state.cellularInterface.isNotEmpty()) "● Bound (${state.cellularInterface})" else "● Active"
                        else -> "Connecting Cellular…"
                    }
                    val statusColor = when {
                        !config.forceMobileData -> MaterialTheme.colorScheme.onSurfaceVariant
                        state.cellularActive -> MaterialTheme.colorScheme.primary
                        else -> StatusConnecting
                    }
                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = statusColor
                    )
                }
            }
        }

        // ---- LIVE TRAFFIC CARD WITH SPARKLINES -----------------------------
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, SurfaceBorder)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Outlined.Speed,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "Live Traffic",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    // Auto-Refresh Pill Button
                    Surface(
                        onClick = { showRefreshDialog = true },
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(
                            text = "⟳ Auto: ${if (config.autoRefreshIntervalSec > 0) "${config.autoRefreshIntervalSec}s" else "Off"}",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }

                HorizontalDivider(color = SurfaceBorder)

                // Upload Traffic Metric + Sparkline
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "↑ Upload",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "${formatSpeed(state.uploadSpeed)}  (Total ${formatBytes(state.totalUploaded)})",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    SparklineGraph(
                        dataPoints = uploadHist,
                        lineColor = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.fillMaxWidth().height(36.dp)
                    )
                }

                // Download Traffic Metric + Sparkline
                val downloadColor = if (config.appThemeMode == ProxyConfig.AppThemeMode.PAPER_MONO) Color(0xFF044B7F) else StatusConnecting
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "↓ Download",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "${formatSpeed(state.downloadSpeed)}  (Total ${formatBytes(state.totalDownloaded)})",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace,
                            color = downloadColor
                        )
                    }
                    SparklineGraph(
                        dataPoints = downloadHist,
                        lineColor = downloadColor,
                        modifier = Modifier.fillMaxWidth().height(36.dp)
                    )
                }
            }
        }

        // ---- CONNECTED CLIENTS SUMMARY ------------------------------------
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, SurfaceBorder)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Connected Clients",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "${state.clients.size} active",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold
                    )
                }
                Text(
                    text = if (state.clients.isEmpty()) "No devices connected to proxy"
                           else state.clients.joinToString { c ->
                               val displayIp = com.proxyapp.ui.components.formatIp(c.ip, config.hideIpAddresses)
                               if (c.alias.isNotEmpty()) c.alias
                               else if (c.macAddress.isNotEmpty()) "$displayIp (${c.macAddress})"
                               else displayIp
                           },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // ---- MINI LIVE LOG BOX --------------------------------------------
        val logs by vm.logs.collectAsState()
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Live Activity Logs",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.SemiBold
            )
            TextButton(onClick = { navController?.navigate(Screen.Logs.route) }) {
                Text("View All", color = MaterialTheme.colorScheme.primary)
            }
        }
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, SurfaceBorder)
        ) {
            Column(
                modifier = Modifier.padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                if (logs.isEmpty()) {
                    Text(
                        text = "No logs yet. Start proxy or connect clients to see activity.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(6.dp)
                    )
                } else {
                    logs.take(10).forEach { entry ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 1.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = formatTime(entry.timestamp),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontFamily = FontFamily.Monospace,
                                modifier = Modifier.padding(end = 6.dp)
                            )
                            val color = when (entry.level) {
                                LogEntry.Level.DEBUG -> MaterialTheme.colorScheme.onSurfaceVariant
                                LogEntry.Level.INFO  -> MaterialTheme.colorScheme.onSurface
                                LogEntry.Level.WARN  -> StatusConnecting
                                LogEntry.Level.ERROR -> StatusStopped
                            }
                            Text(
                                text = "${entry.tag}: ${entry.message}",
                                style = MaterialTheme.typography.labelSmall,
                                color = color,
                                fontFamily = FontFamily.Monospace,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(24.dp))
    }

    if (showRefreshDialog) {
        AlertDialog(
            onDismissRequest = { showRefreshDialog = false },
            title = { Text("Auto-Refresh Interval") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Select refresh frequency:", style = MaterialTheme.typography.bodyMedium)
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        listOf(
                            10 to "10s",
                            20 to "20s",
                            30 to "30s",
                            0 to "Off"
                        ).forEachIndexed { idx, (sec, label) ->
                            SegmentedButton(
                                selected = config.autoRefreshIntervalSec == sec,
                                onClick = {
                                    vm.updateConfig { c -> c.copy(autoRefreshIntervalSec = sec) }
                                    showRefreshDialog = false
                                },
                                shape = SegmentedButtonDefaults.itemShape(index = idx, count = 4),
                                label = { Text(label) }
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showRefreshDialog = false }) {
                    Text("Close")
                }
            }
        )
    }
}

@Composable
private fun CopyableAddressRow(
    label: String,
    rawIp: String,
    port: Int,
    isActive: Boolean,
    isIpHidden: Boolean,
    onToggleIp: () -> Unit,
    context: Context,
    haptic: androidx.compose.ui.hapticfeedback.HapticFeedback
) {
    val displayAddress = if (isActive) "${com.proxyapp.ui.components.formatIp(rawIp, isIpHidden)}:$port" else "Disabled"
    val fullAddress = if (isActive) "$rawIp:$port" else "Disabled"

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = isActive) {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("$label Proxy Address", fullAddress))
            },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.weight(1f)
        ) {
            Surface(
                color = if (isActive) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                shape = RoundedCornerShape(6.dp)
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = if (isActive) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
            Spacer(Modifier.width(10.dp))
            Text(
                text = displayAddress,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                fontFamily = FontFamily.Monospace,
                color = if (isActive) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (isActive) {
                IconButton(
                    onClick = onToggleIp,
                    modifier = Modifier.size(28.dp).padding(start = 2.dp)
                ) {
                    Icon(
                        imageVector = if (isIpHidden) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                        contentDescription = "Toggle IP Privacy",
                        tint = if (isIpHidden) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }

        if (isActive) {
            Icon(
                Icons.Outlined.ContentCopy,
                contentDescription = "Copy $label Address",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}
