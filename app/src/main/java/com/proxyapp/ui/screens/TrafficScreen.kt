package com.proxyapp.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.proxyapp.traffic.InterfaceDiagnostics
import com.proxyapp.traffic.TetheringInterface
import com.proxyapp.ui.components.MetricCard
import com.proxyapp.ui.components.SectionHeader
import com.proxyapp.ui.components.clearFocusOnTap
import com.proxyapp.ui.components.formatBytes
import com.proxyapp.ui.components.formatSpeed
import com.proxyapp.ui.theme.StatusConnecting
import com.proxyapp.ui.theme.SurfaceBorder
import com.proxyapp.ui.viewmodel.ProxyViewModel

@Composable
fun TrafficScreen(vm: ProxyViewModel) {
    val state by vm.state.collectAsState()
    val config by vm.config.collectAsState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
            .clearFocusOnTap(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Traffic Monitor", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)

        SectionHeader("Live Speed")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MetricCard(
                title = "Upload",
                value = formatSpeed(state.uploadSpeed),
                subtitle = "Total: ${formatBytes(state.totalUploaded)}",
                accentColor = MaterialTheme.colorScheme.primary,
                modifier = Modifier.weight(1f)
            )
            MetricCard(
                title = "Download",
                value = formatSpeed(state.downloadSpeed),
                subtitle = "Total: ${formatBytes(state.totalDownloaded)}",
                accentColor = MaterialTheme.colorScheme.primary,
                modifier = Modifier.weight(1f)
            )
        }

        // ---- HIERARCHICAL INTERFACE DIAGNOSTICS CARD ----------------------
        SectionHeader("Interface Fairness & AQM Diagnostics")
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, SurfaceBorder)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Hotspot vs USB Tethering Queues",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    if (state.congestingInterface != TetheringInterface.UNKNOWN) {
                        Surface(
                            color = StatusConnecting.copy(alpha = 0.15f),
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Text(
                                text = "⚠️ Bottleneck: ${if (state.congestingInterface == TetheringInterface.WIFI_HOTSPOT) "Hotspot" else "USB"}",
                                style = MaterialTheme.typography.labelSmall,
                                color = StatusConnecting,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                }

                HorizontalDivider(color = SurfaceBorder)

                val hotspotDiag = state.interfaceDiagnostics.firstOrNull { it.interfaceType == TetheringInterface.WIFI_HOTSPOT }
                val usbDiag = state.interfaceDiagnostics.firstOrNull { it.interfaceType == TetheringInterface.USB_TETHERING }

                InterfaceDiagRow("📶 Wi-Fi Hotspot Queue", hotspotDiag)
                HorizontalDivider(color = SurfaceBorder)
                InterfaceDiagRow("🔌 USB Tethering Queue", usbDiag)
            }
        }

        SectionHeader("Total Transferred")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MetricCard(
                title = "Total Uploaded",
                value = formatBytes(state.totalUploaded),
                accentColor = MaterialTheme.colorScheme.primary,
                modifier = Modifier.weight(1f)
            )
            MetricCard(
                title = "Total Downloaded",
                value = formatBytes(state.totalDownloaded),
                accentColor = MaterialTheme.colorScheme.primary,
                modifier = Modifier.weight(1f)
            )
        }

        SectionHeader("Per-Client Traffic & Usage")
        if (state.clients.isEmpty()) {
            Text(
                text = "No connected clients.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp)
            )
        } else {
            state.clients.forEach { c ->
                val displayIp = com.proxyapp.ui.components.formatIp(c.ip, config.hideIpAddresses)
                Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Text(
                        text = if (c.alias.isNotEmpty()) "${c.alias} ($displayIp)" else displayIp,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "↑ ${formatBytes(c.uploaded.get())} (${formatSpeed(c.uploadSpeed)})    ↓ ${formatBytes(c.downloaded.get())} (${formatSpeed(c.downloadSpeed)})",
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(24.dp))
    }
}

@Composable
private fun InterfaceDiagRow(
    title: String,
    diag: InterfaceDiagnostics?
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
            Text(
                text = if (diag != null && diag.activeClients > 0) "${diag.activeClients} Active Clients" else "Idle",
                style = MaterialTheme.typography.labelSmall,
                color = if (diag?.isCongested == true) StatusConnecting else MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Bold
            )
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Throughput:", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                text = "↑ ${formatSpeed(diag?.uploadSpeedBytesSec ?: 0L)}   ↓ ${formatSpeed(diag?.downloadSpeedBytesSec ?: 0L)}",
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold
            )
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Queue Delay / Jitter:", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                text = "${diag?.queueDelayMs ?: 0}ms delay · ${diag?.jitterMs ?: 0}ms jitter",
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace
            )
        }
    }
}
