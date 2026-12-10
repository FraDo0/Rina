package com.proxyapp.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.proxyapp.data.ClientDevice
import com.proxyapp.data.GtlPreset
import com.proxyapp.ui.components.clearFocusOnTap
import com.proxyapp.ui.components.formatBytes
import com.proxyapp.ui.components.formatTime
import com.proxyapp.data.ProxyConfig
import com.proxyapp.ui.theme.StatusActive
import com.proxyapp.ui.theme.SurfaceBorder
import com.proxyapp.ui.viewmodel.ProxyViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ClientsScreen(vm: ProxyViewModel) {
    val devices by vm.clientDevices.collectAsState()
    val globalSettings by vm.globalSettings.collectAsState()
    val config by vm.config.collectAsState()

    var editingDevice by remember { mutableStateOf<ClientDevice?>(null) }
    var editingGlobalType by remember { mutableStateOf<String?>(null) } // "upload" or "download"

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
            .clearFocusOnTap(),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(
            text = "Connected Clients",
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold
        )

        // ---- GLOBAL TRAFFIC CONTROL CARD -----------------------------------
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
                            Icons.Outlined.Speed,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "GLOBAL TRAFFIC LIMITS",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                HorizontalDivider(color = SurfaceBorder)

                // Global Limit Profile Presets (GTL Presets)
                Text("Global Limit Preset", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    listOf(
                        GtlPreset.BALANCED to "Balanced",
                        GtlPreset.GAMING to "Gaming",
                        GtlPreset.NORMAL to "Normal"
                    ).forEachIndexed { idx, (preset, label) ->
                        SegmentedButton(
                            selected = globalSettings.preset == preset,
                            onClick = { vm.setGtlPreset(preset) },
                            shape = SegmentedButtonDefaults.itemShape(index = idx, count = 3),
                            modifier = Modifier.weight(1f),
                            label = { Text(label, style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                }

                HorizontalDivider(color = SurfaceBorder)

                val isPresetLocked = globalSettings.preset == GtlPreset.BALANCED || globalSettings.preset == GtlPreset.GAMING
                val activePresetName = when (globalSettings.preset) {
                    GtlPreset.BALANCED -> "Balanced"
                    GtlPreset.GAMING -> "Gaming"
                    else -> "Preset"
                }

                // Global Upload Limit Row
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            if (isPresetLocked) {
                                vm.showToast("Limits locked by $activePresetName preset. Switch to Normal to edit.")
                            } else {
                                editingGlobalType = "upload"
                            }
                        },
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Global Upload Cap", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = formatCap(globalSettings.limits.uploadBytesPerSecond),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Spacer(Modifier.width(6.dp))
                        if (isPresetLocked) {
                            Icon(Icons.Outlined.Lock, contentDescription = "Locked by Preset", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
                        } else {
                            Icon(Icons.Outlined.Edit, contentDescription = "Edit Global Upload", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                        }
                    }
                }

                // Global Download Limit Row
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            if (isPresetLocked) {
                                vm.showToast("Limits locked by $activePresetName preset. Switch to Normal to edit.")
                            } else {
                                editingGlobalType = "download"
                            }
                        },
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Global Download Cap", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = formatCap(globalSettings.limits.downloadBytesPerSecond),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Spacer(Modifier.width(6.dp))
                        if (isPresetLocked) {
                            Icon(Icons.Outlined.Lock, contentDescription = "Locked by Preset", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
                        } else {
                            Icon(Icons.Outlined.Edit, contentDescription = "Edit Global Download", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                        }
                    }
                }

                HorizontalDivider(color = SurfaceBorder)

                // Fair Sharing Toggle
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Fair Sharing (Deficit Round Robin)", style = MaterialTheme.typography.bodyMedium)
                    Switch(
                        checked = globalSettings.fairSharing,
                        onCheckedChange = { v ->
                            vm.updateGlobalTrafficSettings(globalSettings.copy(fairSharing = v))
                        }
                    )
                }
            }
        }

        // ---- CONNECTED DEVICES LIST ---------------------------------------
        val connectedDevices = devices.filter { it.connected }
        val offlineDevices = devices.filter { !it.connected }

        Text(
            text = "CONNECTED DEVICES (${connectedDevices.size})",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary
        )

        val isPaperMono = config.appThemeMode == ProxyConfig.AppThemeMode.PAPER_MONO

        if (connectedDevices.isEmpty()) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, SurfaceBorder)
            ) {
                Text(
                    text = "No devices currently connected. Connect a phone, tablet, or PC to the hotspot.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp)
                )
            }
        } else {
            connectedDevices.forEach { device ->
                ClientDeviceCard(
                    device = device,
                    isPaperMono = isPaperMono,
                    onEdit = { editingDevice = device }
                )
            }
        }

        // ---- SAVED / OFFLINE DEVICES -------------------------------------
        if (offlineDevices.isNotEmpty()) {
            Text(
                text = "SAVED / OFFLINE DEVICES (${offlineDevices.size})",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            offlineDevices.forEach { device ->
                ClientDeviceCard(
                    device = device,
                    isPaperMono = isPaperMono,
                    onEdit = { editingDevice = device }
                )
            }
        }

        Spacer(Modifier.height(24.dp))
    }

    // Global Limit Dialog
    editingGlobalType?.let { type ->
        LimitEditorDialog(
            title = if (type == "upload") "Global Upload Limit" else "Global Download Limit",
            currentBytesSec = if (type == "upload") globalSettings.limits.uploadBytesPerSecond else globalSettings.limits.downloadBytesPerSecond,
            onDismiss = { editingGlobalType = null },
            onSave = { bytesSec ->
                val newLimits = if (type == "upload") {
                    globalSettings.limits.copy(uploadBytesPerSecond = bytesSec)
                } else {
                    globalSettings.limits.copy(downloadBytesPerSecond = bytesSec)
                }
                vm.updateGlobalTrafficSettings(globalSettings.copy(limits = newLimits))
                editingGlobalType = null
            }
        )
    }

    // Per-Client Device Editor Dialog
    editingDevice?.let { dev ->
        DeviceEditorDialog(
            device = dev,
            onDismiss = { editingDevice = null },
            onSave = { name, upKbps, downKbps ->
                vm.renameClientDevice(dev.id, name)
                vm.setClientSpeedLimit(dev.id, upKbps, downKbps)
                editingDevice = null
            }
        )
    }
}

@Composable
private fun ClientDeviceCard(
    device: ClientDevice,
    isPaperMono: Boolean,
    onEdit: () -> Unit
) {
    var showIp by remember { mutableStateOf(false) }
    val isIpHidden = !showIp

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, SurfaceBorder)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Outlined.Devices,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = device.name,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "IP: ${com.proxyapp.ui.components.formatIp(device.ipAddress, isIpHidden)} ${if (!device.macAddress.isNullOrEmpty()) " · MAC: ${device.macAddress}" else ""}",
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        IconButton(
                            onClick = { showIp = !showIp },
                            modifier = Modifier.size(24.dp).padding(start = 2.dp)
                        ) {
                            Icon(
                                imageVector = if (isIpHidden) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                contentDescription = "Toggle IP Privacy",
                                tint = if (isIpHidden) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    val pillColor = if (isPaperMono) Color(0xFF044B7F) else (if (device.connected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant)
                    val pillBg = if (isPaperMono) Color(0xFF044B7F).copy(alpha = 0.15f) else (if (device.connected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant)

                    Surface(
                        color = pillBg,
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text(
                            text = if (device.connected) "Connected" else "Offline",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = pillColor,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }

                    IconButton(onClick = onEdit) {
                        Icon(Icons.Outlined.Edit, contentDescription = "Edit Device Limits", tint = MaterialTheme.colorScheme.primary)
                    }
                }
            }

            HorizontalDivider(color = SurfaceBorder)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Speed Limits", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    text = "↑ ${formatCap(device.uploadLimit)}   ↓ ${formatCap(device.downloadLimit)}",
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            Text(
                text = "Session Total: ↑ ${formatBytes(device.uploadBytes.get())}   ↓ ${formatBytes(device.downloadBytes.get())}   ·   First seen ${formatTime(device.lastSeen)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun DeviceEditorDialog(
    device: ClientDevice,
    onDismiss: () -> Unit,
    onSave: (name: String, uploadKbps: Long, downloadKbps: Long) -> Unit
) {
    var nameText by remember { mutableStateOf(device.name) }
    var upText by remember { mutableStateOf(if (device.uploadLimit > 0) (device.uploadLimit / 1024L).toString() else "0") }
    var downText by remember { mutableStateOf(if (device.downloadLimit > 0) (device.downloadLimit / 1024L).toString() else "0") }

    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(dismissOnClickOutside = false, dismissOnBackPress = true),
        title = { Text("Configure Device: ${device.name}", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary) },
        text = {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .clearFocusOnTap(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = nameText,
                    onValueChange = { nameText = it },
                    label = { Text("Device Name / Nickname") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Text("Speed Limits (in KB/s, 0 = Unlimited)", style = MaterialTheme.typography.labelMedium)

                OutlinedTextField(
                    value = upText,
                    onValueChange = { upText = it },
                    label = { Text("Upload Limit (KB/s)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = downText,
                    onValueChange = { downText = it },
                    label = { Text("Download Limit (KB/s)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val upKbps = upText.toLongOrNull() ?: 0L
                    val downKbps = downText.toLongOrNull() ?: 0L
                    onSave(nameText.trim(), upKbps, downKbps)
                }
            ) {
                Text("Save Changes")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@Composable
private fun LimitEditorDialog(
    title: String,
    currentBytesSec: Long,
    onDismiss: () -> Unit,
    onSave: (bytesSec: Long) -> Unit
) {
    var kbpsText by remember { mutableStateOf(if (currentBytesSec > 0) (currentBytesSec / 1024L).toString() else "0") }

    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(dismissOnClickOutside = false, dismissOnBackPress = true),
        title = { Text(title, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary) },
        text = {
            Column(
                modifier = Modifier.clearFocusOnTap(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Enter limit in KB/s (e.g. 700 = 700 KB/s, 0 = Unlimited)", style = MaterialTheme.typography.bodyMedium)
                OutlinedTextField(
                    value = kbpsText,
                    onValueChange = { kbpsText = it },
                    label = { Text("Limit (KB/s)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val kbps = kbpsText.toLongOrNull() ?: 0L
                    onSave(kbps * 1024L)
                }
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

private fun formatCap(bytesSec: Long): String {
    if (bytesSec <= 0) return "Unlimited"
    val kb = bytesSec / 1024.0
    return if (kb >= 1024) String.format(java.util.Locale.US, "%.1f MB/s", kb / 1024.0)
           else String.format(java.util.Locale.US, "%.0f KB/s", kb)
}
