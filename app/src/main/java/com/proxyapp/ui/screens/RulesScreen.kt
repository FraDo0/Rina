package com.proxyapp.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.TrendingUp
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.unit.dp
import com.proxyapp.data.ProxyConfig
import com.proxyapp.data.RoutingRule
import com.proxyapp.ui.components.SectionHeader
import com.proxyapp.ui.viewmodel.ProxyViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RulesScreen(vm: ProxyViewModel) {
    val rules by vm.rules.collectAsState()
    val config by vm.config.collectAsState()
    var showAdd by remember { mutableStateOf(false) }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
            Text(
                text = "Routing & Site Blocking",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "Configure rules to block unwanted websites (Blacklist) or allow specific sites only (Whitelist).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp, bottom = 12.dp)
            )

            // ---- Site Filtering Mode Selector ------------------------------
            SectionHeader("Filter Mode")
            Card(modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = when (config.filterMode) {
                            ProxyConfig.FilterMode.OFF -> "Filter Disabled: Normal routing rules apply."
                            ProxyConfig.FilterMode.BLACKLIST -> "Blacklist Active: Listed BLOCK rules drop connection."
                            ProxyConfig.FilterMode.WHITELIST -> "Whitelist Active: Drops EVERYTHING unless matched by an active DIRECT/PROXY rule!"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        color = if (config.filterMode == ProxyConfig.FilterMode.WHITELIST) MaterialTheme.colorScheme.error
                                else MaterialTheme.colorScheme.primary
                    )
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        ProxyConfig.FilterMode.values().forEachIndexed { idx, mode ->
                            SegmentedButton(
                                selected = config.filterMode == mode,
                                onClick = { vm.updateConfig { c -> c.copy(filterMode = mode) } },
                                shape = SegmentedButtonDefaults.itemShape(index = idx, count = 3),
                                label = {
                                    Text(
                                        when (mode) {
                                            ProxyConfig.FilterMode.OFF -> "Off"
                                            ProxyConfig.FilterMode.BLACKLIST -> "Blacklist"
                                            ProxyConfig.FilterMode.WHITELIST -> "Whitelist"
                                        }
                                    )
                                }
                            )
                        }
                    }
                }
            }

            SectionHeader("Active Rules (${rules.size})")
            if (rules.isEmpty()) {
                Text(
                    text = "No rules defined yet. Click '+ Add Rule' below to block a site or set custom routing.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp)
                )
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(rules, key = { it.id }) { rule ->
                        RuleCard(
                            rule = rule,
                            onDelete = { vm.removeRule(rule.id) },
                            onToggle = { vm.toggleRule(rule.id) }
                        )
                    }
                }
            }
        }

        ExtendedFloatingActionButton(
            onClick = { showAdd = true },
            icon = { Icon(Icons.Outlined.Add, contentDescription = null) },
            text = { Text("Add Rule") },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(16.dp)
        )
    }

    if (showAdd) {
        AddRuleDialog(
            onDismiss = { showAdd = false },
            onAdd = { rule ->
                vm.addRule(rule)
                showAdd = false
            }
        )
    }
}

@Composable
private fun RuleCard(rule: RoutingRule, onDelete: () -> Unit, onToggle: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Row(
            modifier = Modifier.padding(12.dp).fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val (icon, color) = when (rule.action) {
                RoutingRule.Action.DIRECT -> Icons.Outlined.Public to MaterialTheme.colorScheme.primary
                RoutingRule.Action.PROXY  -> Icons.Outlined.TrendingUp to MaterialTheme.colorScheme.tertiary
                RoutingRule.Action.BLOCK  -> Icons.Outlined.Block to MaterialTheme.colorScheme.error
            }
            Icon(icon, contentDescription = null, tint = color)
            Column(modifier = Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(
                    text = "${rule.action.name} · ${rule.type.name}",
                    style = MaterialTheme.typography.labelLarge,
                    color = color,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = rule.value,
                    style = MaterialTheme.typography.bodyMedium
                )
                Text(
                    text = "priority ${rule.priority}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Switch(checked = rule.enabled, onCheckedChange = { onToggle() })
            IconButton(onClick = onDelete) {
                Icon(Icons.Outlined.Delete, contentDescription = "Delete")
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddRuleDialog(onDismiss: () -> Unit, onAdd: (RoutingRule) -> Unit) {
    var action by remember { mutableStateOf(RoutingRule.Action.BLOCK) }
    var type by remember { mutableStateOf(RoutingRule.Type.DOMAIN_SUFFIX) }
    var value by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New Routing / Blocking Rule") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Action", style = MaterialTheme.typography.labelLarge)
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    RoutingRule.Action.values().forEachIndexed { i, a ->
                        SegmentedButton(
                            selected = action == a,
                            onClick = { action = a },
                            shape = SegmentedButtonDefaults.itemShape(index = i, count = 3),
                            label = { Text(when (a) {
                                RoutingRule.Action.BLOCK -> "BLOCK (Blacklist)"
                                RoutingRule.Action.DIRECT -> "DIRECT (Allow)"
                                RoutingRule.Action.PROXY -> "PROXY (Upstream)"
                            }) }
                        )
                    }
                }
                Text("Rule Type", style = MaterialTheme.typography.labelLarge)
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    RoutingRule.Type.values().forEachIndexed { i, t ->
                        SegmentedButton(
                            selected = type == t,
                            onClick = { type = t },
                            shape = SegmentedButtonDefaults.itemShape(index = i, count = 3),
                            label = { Text(t.name.replace("_", " ")) }
                        )
                    }
                }
                OutlinedTextField(
                    value = value,
                    onValueChange = { value = it },
                    label = { Text("Domain / IP Value") },
                    placeholder = { Text(when (type) {
                        RoutingRule.Type.DOMAIN -> "example.com"
                        RoutingRule.Type.DOMAIN_SUFFIX -> ".facebook.com"
                        RoutingRule.Type.IP_CIDR -> "10.0.0.0/8"
                    }) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    if (value.isNotBlank()) {
                        onAdd(RoutingRule(action = action, type = type, value = value.trim()))
                    }
                }
            ) { Text("Add Rule") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
