package com.proxyapp.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.proxyapp.ui.components.SectionHeader

@Composable
fun TestScreen(vm: com.proxyapp.ui.viewmodel.ProxyViewModel) {
    val tr by vm.testResult.collectAsState()
    val state by vm.state.collectAsState()

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Connection Test", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Proxy state: ${if (state.running) "Running" else "Stopped"}",
                    style = MaterialTheme.typography.bodyLarge
                )
                Text(
                    text = "Tethering: ${if (state.tetheringActive) state.tetheringLabel else "Inactive"}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "Gateway: ${state.gatewayIp.ifEmpty { "—" }}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Button(
            onClick = { vm.runConnectionTest() },
            modifier = Modifier.fillMaxWidth().height(48.dp)
        ) { Text("Run tests", fontWeight = FontWeight.SemiBold) }

        tr?.let { r ->
            SectionHeader("Results")
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    ResultRow("Proxy reachable", r.proxyReachable)
                    ResultRow("Internet via proxy", r.internetThroughProxy)
                    ResultRow("External IP", r.externalIp)
                    ResultRow("DNS works", r.dnsWorks)
                    r.errorMessage?.let { Text("Error: $it", color = MaterialTheme.colorScheme.error) }
                }
            }

            Spacer(Modifier.height(16.dp))
            SectionHeader("Manual test commands")
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Run these from a tethered client (laptop/PC):",
                         style = MaterialTheme.typography.labelLarge)
                    Text(
                        text = "curl -x http://${state.gatewayIp}:8080 https://example.com",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = "curl -x socks5://${state.gatewayIp}:1080 https://example.com",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
    }
}

@Composable
private fun ResultRow(label: String, value: Any?) {
    androidx.compose.foundation.layout.Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Text(
            text = when (value) {
                null -> "—"
                is Boolean -> if (value) "✓ Yes" else "✗ No"
                else -> value.toString()
            },
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            color = when (value) {
                true -> MaterialTheme.colorScheme.tertiary
                false -> MaterialTheme.colorScheme.error
                else -> MaterialTheme.colorScheme.onSurface
            }
        )
    }
}
