package com.proxyapp.ui.navigation

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.ListAlt
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.ui.graphics.vector.ImageVector

enum class Screen(
    val route: String,
    val title: String,
    val icon: ImageVector
) {
    Dashboard("dashboard", "Dashboard", Icons.Outlined.PlayCircle),
    Clients("clients", "Clients", Icons.Outlined.Devices),
    Profiles("profiles", "Profiles", Icons.Outlined.Tune),

    Traffic("traffic", "Traffic Monitor", Icons.Outlined.Speed),
    Test("test", "Connection Test", Icons.Outlined.Public),
    Rules("rules", "Routing Rules", Icons.Outlined.ListAlt),
    Logs("logs", "System Logs", Icons.Outlined.Notifications),
    Settings("settings", "Settings", Icons.Outlined.Settings),
    About("about", "About", Icons.Outlined.Info);

    companion object {
        val bottomBarScreens = listOf(Dashboard, Clients, Profiles)
        val sidebarNavigationGroup = listOf(Test, Traffic, Rules, Logs)
        val sidebarSystemGroup = listOf(Settings, About)
        val allScreens = listOf(Dashboard, Clients, Profiles, Traffic, Test, Rules, Logs, Settings, About)
    }
}
