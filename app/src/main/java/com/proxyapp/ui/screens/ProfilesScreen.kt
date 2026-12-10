package com.proxyapp.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.proxyapp.data.ProxyConfig
import com.proxyapp.data.ProxyProfile
import com.proxyapp.ui.components.clearFocusOnTap
import com.proxyapp.ui.viewmodel.ProxyViewModel

@Composable
fun ProfilesScreen(vm: ProxyViewModel) {
    val profiles by vm.profiles.collectAsState()
    val config by vm.config.collectAsState()
    val activeId = config.activeProfileId

    var editingProfile by remember { mutableStateOf<ProxyProfile?>(null) }
    var isAddingNew by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .clearFocusOnTap()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "Proxy Profiles",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold
            )

            Text(
                text = "Tap a profile to switch proxy server configurations (Ports, Server Mode, DNS).",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            profiles.forEach { p ->
                val isActive = p.id == activeId
                ProfileCard(
                    p = p,
                    isActive = isActive,
                    onClick = { if (!isActive) vm.selectProfile(p.id) },
                    onEdit = { editingProfile = p },
                    onDelete = if (p.id != ProxyProfile.PROFILE_NORMAL && p.id != ProxyProfile.PROFILE_GAMING && p.id != ProxyProfile.PROFILE_BROWSER) {
                        { vm.deleteProfile(p.id) }
                    } else null
                )
            }

            Spacer(modifier = Modifier.height(72.dp))
        }

        ExtendedFloatingActionButton(
            onClick = { isAddingNew = true },
            icon = { Icon(Icons.Outlined.Add, contentDescription = "Add Profile") },
            text = { Text("New Profile") },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(16.dp)
        )
    }

    if (isAddingNew) {
        EditProfileDialog(
            profileToEdit = null,
            onDismiss = { isAddingNew = false },
            onSave = { newProf ->
                vm.addProfile(newProf.name, newProf.config.httpPort, newProf.config.socks5Port, newProf.config.dnsMode)
                isAddingNew = false
            }
        )
    }

    editingProfile?.let { p ->
        EditProfileDialog(
            profileToEdit = p,
            onDismiss = { editingProfile = null },
            onSave = { updated ->
                vm.updateProfile(updated)
                editingProfile = null
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ProfileCard(
    p: ProxyProfile,
    isActive: Boolean,
    onClick: () -> Unit,
    onEdit: () -> Unit,
    onDelete: (() -> Unit)?
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        border = if (isActive) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null,
        colors = CardDefaults.cardColors(
            containerColor = if (isActive) MaterialTheme.colorScheme.primaryContainer
                             else MaterialTheme.colorScheme.surface
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = if (isActive) 2.dp else 1.dp),
        onClick = onClick
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = p.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = if (isActive) MaterialTheme.colorScheme.onPrimaryContainer
                            else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                if (isActive) {
                    Text(
                        "ACTIVE",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(end = 8.dp)
                    )
                }
                IconButton(onClick = onEdit) {
                    Icon(Icons.Outlined.Edit, contentDescription = "Edit Profile", tint = MaterialTheme.colorScheme.primary)
                }
                if (onDelete != null) {
                    IconButton(onClick = onDelete) {
                        Icon(Icons.Outlined.Delete, contentDescription = "Delete Profile")
                    }
                }
            }
            Text(
                text = "Mode: ${p.config.serverMode.name}  ·  HTTP :${p.config.httpPort}  ·  SOCKS5 :${p.config.socks5Port}",
                style = MaterialTheme.typography.bodyMedium,
                color = if (isActive) MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.9f)
                        else MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = "DNS: ${p.config.dnsMode.name}  ·  Ping Mode: ${p.config.pingRefreshMode.name}  ·  Mobile Data: ${if (p.config.forceMobileData) "On" else "Off"}",
                style = MaterialTheme.typography.bodySmall,
                color = if (isActive) MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.7f)
                        else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EditProfileDialog(
    profileToEdit: ProxyProfile?,
    onDismiss: () -> Unit,
    onSave: (ProxyProfile) -> Unit
) {
    val isNew = profileToEdit == null
    val initialCfg = profileToEdit?.config ?: ProxyConfig()

    var name by remember { mutableStateOf(profileToEdit?.name ?: "Custom Profile") }
    var serverMode by remember { mutableStateOf(initialCfg.serverMode) }
    var httpText by remember { mutableStateOf(initialCfg.httpPort.toString()) }
    var socksText by remember { mutableStateOf(initialCfg.socks5Port.toString()) }
    var dnsMode by remember { mutableStateOf(initialCfg.dnsMode) }
    var autoRefreshSec by remember { mutableStateOf(initialCfg.autoRefreshIntervalSec) }
    var pingMode by remember { mutableStateOf(initialCfg.pingRefreshMode) }
    var authEnabled by remember { mutableStateOf(initialCfg.authEnabled) }
    var authUser by remember { mutableStateOf(initialCfg.authUsername) }
    var authPass by remember { mutableStateOf(initialCfg.authPassword) }
    var forceMobile by remember { mutableStateOf(initialCfg.forceMobileData) }

    val httpParsed = httpText.toIntOrNull()
    val socksParsed = socksText.toIntOrNull()
    val isValid = name.isNotBlank() && httpParsed != null && httpParsed in 1024..65535 && socksParsed != null && socksParsed in 1024..65535

    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(dismissOnClickOutside = false, dismissOnBackPress = true),
        title = {
            Text(
                if (isNew) "Create Profile" else "Edit Profile: ${profileToEdit?.name}",
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .clearFocusOnTap(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Section 1: Identity
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Profile Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                // Section 2: Server Mode & Ports
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("Proxy Server & Ports", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                            ProxyConfig.ServerMode.values().forEachIndexed { idx, mode ->
                                SegmentedButton(
                                    selected = serverMode == mode,
                                    onClick = { serverMode = mode },
                                    shape = SegmentedButtonDefaults.itemShape(index = idx, count = 3),
                                    modifier = Modifier.weight(1f),
                                    label = { Text(when(mode) {
                                        ProxyConfig.ServerMode.BOTH -> "Both"
                                        ProxyConfig.ServerMode.HTTP_ONLY -> "HTTP"
                                        ProxyConfig.ServerMode.SOCKS5_ONLY -> "SOCKS5"
                                    }) }
                                )
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = httpText,
                                onValueChange = { httpText = it },
                                label = { Text("HTTP Port") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = socksText,
                                onValueChange = { socksText = it },
                                label = { Text("SOCKS5 Port") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }

                // Section 3: Performance & Recalibration
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("Performance & Refresh", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                        Text("Auto-Recalibration (Ping Mode)", style = MaterialTheme.typography.bodySmall)
                        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                            listOf(
                                ProxyConfig.PingRefreshMode.AGGRESSIVE to "Max",
                                ProxyConfig.PingRefreshMode.MILD to "Mild",
                                ProxyConfig.PingRefreshMode.SOFT to "Soft",
                                ProxyConfig.PingRefreshMode.OFF to "Off"
                            ).forEachIndexed { idx, (m, label) ->
                                SegmentedButton(
                                    selected = pingMode == m,
                                    onClick = { pingMode = m },
                                    shape = SegmentedButtonDefaults.itemShape(index = idx, count = 4),
                                    modifier = Modifier.weight(1f),
                                    label = { Text(label, style = MaterialTheme.typography.labelSmall) }
                                )
                            }
                        }

                        Text("UI Refresh Interval", style = MaterialTheme.typography.bodySmall)
                        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                            listOf(
                                10 to "10s",
                                20 to "20s",
                                30 to "30s",
                                0 to "Off"
                            ).forEachIndexed { idx, (sec, label) ->
                                SegmentedButton(
                                    selected = autoRefreshSec == sec,
                                    onClick = { autoRefreshSec = sec },
                                    shape = SegmentedButtonDefaults.itemShape(index = idx, count = 4),
                                    modifier = Modifier.weight(1f),
                                    label = { Text(label) }
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Direct Mobile Routing", style = MaterialTheme.typography.bodySmall)
                            Switch(checked = forceMobile, onCheckedChange = { forceMobile = it })
                        }
                    }
                }

                // Section 4: Security & Authentication
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("Security & Authentication", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Enable Password Auth", style = MaterialTheme.typography.bodySmall)
                            Switch(checked = authEnabled, onCheckedChange = { authEnabled = it })
                        }
                        if (authEnabled) {
                            OutlinedTextField(
                                value = authUser,
                                onValueChange = { authUser = it },
                                label = { Text("Username") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = authPass,
                                onValueChange = { authPass = it },
                                label = { Text("Password") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (isValid) {
                        val newConfig = initialCfg.copy(
                            serverMode = serverMode,
                            httpPort = httpParsed!!,
                            socks5Port = socksParsed!!,
                            dnsMode = dnsMode,
                            autoRefreshIntervalSec = autoRefreshSec,
                            pingRefreshMode = pingMode,
                            authEnabled = authEnabled,
                            authUsername = authUser,
                            authPassword = authPass,
                            forceMobileData = forceMobile
                        )
                        val updatedProf = profileToEdit?.copy(name = name, config = newConfig)
                            ?: ProxyProfile(id = "custom_" + System.currentTimeMillis(), name = name, config = newConfig)
                        onSave(updatedProf)
                    }
                },
                enabled = isValid
            ) {
                Text(if (isNew) "Create Profile" else "Save Changes")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}
