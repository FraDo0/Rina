package com.proxyapp

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.proxyapp.ui.components.clearFocusOnTap
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.proxyapp.data.ProxyConfig
import com.proxyapp.ui.navigation.Screen
import com.proxyapp.ui.screens.AboutScreen
import com.proxyapp.ui.screens.ClientsScreen
import com.proxyapp.ui.screens.DashboardScreen
import com.proxyapp.ui.screens.LogsScreen
import com.proxyapp.ui.screens.ProfilesScreen
import com.proxyapp.ui.screens.RulesScreen
import com.proxyapp.ui.screens.SettingsScreen
import com.proxyapp.ui.screens.TestScreen
import com.proxyapp.ui.screens.TrafficScreen
import com.proxyapp.ui.theme.ProxyHubTheme
import com.proxyapp.ui.theme.SignatureLime
import com.proxyapp.ui.viewmodel.ProxyViewModel
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private val requestNotifPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* ignore result; we'll proceed either way */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED) {
                requestNotifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        setContent {
            val vm: ProxyViewModel = viewModel()
            val config by vm.config.collectAsState()
            ProxyHubTheme(themeMode = config.appThemeMode) {
                AppContent(vm)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppContent(vm: ProxyViewModel) {
    val navController = rememberNavController()
    val backStack by navController.currentBackStackEntryAsState()
    val currentRoute = backStack?.destination?.route ?: Screen.Dashboard.route
    val currentScreen = Screen.allScreens.firstOrNull { it.route == currentRoute } ?: Screen.Dashboard
    val config by vm.config.collectAsState()

    val toast by vm.toast.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    var dnsExpanded by remember { mutableStateOf(false) }

    LaunchedEffect(toast) {
        toast?.let {
            snackbarHostState.showSnackbar(it)
            vm.toastConsumed()
        }
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                ) {
                    Spacer(modifier = Modifier.height(16.dp))

                    // ---- SUB-HEADER 1: PROXY ----
                    Text(
                        text = "PROXY",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 28.dp, vertical = 4.dp),
                        color = MaterialTheme.colorScheme.primary
                    )

                    // Proxy Mode Segmented Control
                    SingleChoiceSegmentedButtonRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp)
                    ) {
                        ProxyConfig.ServerMode.values().forEachIndexed { idx, mode ->
                            SegmentedButton(
                                selected = config.serverMode == mode,
                                onClick = { vm.updateConfig { c -> c.copy(serverMode = mode) } },
                                shape = SegmentedButtonDefaults.itemShape(index = idx, count = 3),
                                label = {
                                    Text(
                                        when (mode) {
                                            ProxyConfig.ServerMode.BOTH -> "Both"
                                            ProxyConfig.ServerMode.HTTP_ONLY -> "HTTP"
                                            ProxyConfig.ServerMode.SOCKS5_ONLY -> "SOCKS5"
                                        }
                                    )
                                }
                            )
                        }
                    }

                    // DNS Provider Dropdown
                    ExposedDropdownMenuBox(
                        expanded = dnsExpanded,
                        onExpandedChange = { dnsExpanded = !dnsExpanded },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp)
                    ) {
                        OutlinedTextField(
                            value = when (config.dnsMode) {
                                ProxyConfig.DnsMode.GOOGLE -> "DNS: Google (8.8.8.8)"
                                ProxyConfig.DnsMode.CLOUDFLARE -> "DNS: Cloudflare (1.1.1.1)"
                                ProxyConfig.DnsMode.QUAD9 -> "DNS: Quad9 (9.9.9.9)"
                                ProxyConfig.DnsMode.ADGUARD -> "DNS: AdGuard (94.140.14.14)"
                                ProxyConfig.DnsMode.LOCAL -> "DNS: System Local"
                                ProxyConfig.DnsMode.THROUGH_SOCKS5 -> "DNS: Via SOCKS5"
                                ProxyConfig.DnsMode.CUSTOM -> "DNS: Custom (${config.customDns})"
                            },
                            onValueChange = {},
                            readOnly = true,
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = dnsExpanded) },
                            modifier = Modifier.menuAnchor().fillMaxWidth()
                        )
                        ExposedDropdownMenu(
                            expanded = dnsExpanded,
                            onDismissRequest = { dnsExpanded = false }
                        ) {
                            listOf(
                                ProxyConfig.DnsMode.GOOGLE to "Google (8.8.8.8)",
                                ProxyConfig.DnsMode.CLOUDFLARE to "Cloudflare (1.1.1.1)",
                                ProxyConfig.DnsMode.QUAD9 to "Quad9 (9.9.9.9)",
                                ProxyConfig.DnsMode.ADGUARD to "AdGuard (94.140.14.14)",
                                ProxyConfig.DnsMode.LOCAL to "System Local",
                                ProxyConfig.DnsMode.CUSTOM to "Custom DNS"
                            ).forEach { (mode, label) ->
                                DropdownMenuItem(
                                    text = { Text(label) },
                                    onClick = {
                                        vm.updateConfig { c -> c.copy(dnsMode = mode) }
                                        dnsExpanded = false
                                    }
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    Spacer(modifier = Modifier.height(8.dp))

                    // ---- SUB-HEADER 2: NAVIGATION ----
                    Text(
                        text = "NAVIGATION",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 28.dp, vertical = 4.dp),
                        color = MaterialTheme.colorScheme.primary
                    )

                    Screen.sidebarNavigationGroup.forEach { screen ->
                        val selected = currentRoute == screen.route
                        NavigationDrawerItem(
                            icon = { Icon(screen.icon, contentDescription = screen.title) },
                            label = { Text(screen.title) },
                            selected = selected,
                            onClick = {
                                scope.launch { drawerState.close() }
                                if (currentRoute != screen.route) {
                                    navController.navigate(screen.route) {
                                        popUpTo(Screen.Dashboard.route) { saveState = true }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                }
                            },
                            modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding)
                        )
                    }

                    Spacer(modifier = Modifier.height(12.dp))
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    Spacer(modifier = Modifier.height(8.dp))

                    // ---- SUB-HEADER 3: SYSTEM ----
                    Text(
                        text = "SYSTEM",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 28.dp, vertical = 4.dp),
                        color = MaterialTheme.colorScheme.primary
                    )

                    Screen.sidebarSystemGroup.forEach { screen ->
                        val selected = currentRoute == screen.route
                        NavigationDrawerItem(
                            icon = { Icon(screen.icon, contentDescription = screen.title) },
                            label = { Text(screen.title) },
                            selected = selected,
                            onClick = {
                                scope.launch { drawerState.close() }
                                if (currentRoute != screen.route) {
                                    navController.navigate(screen.route) {
                                        popUpTo(Screen.Dashboard.route) { saveState = true }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                }
                            },
                            modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding)
                        )
                    }

                    Spacer(modifier = Modifier.height(16.dp))
                }
            }
        }
    ) {
        Scaffold(
            topBar = {
                CenterAlignedTopAppBar(
                    title = { Text(currentScreen.title, fontWeight = FontWeight.SemiBold) },
                    navigationIcon = {
                        IconButton(onClick = { scope.launch { drawerState.open() } }) {
                            Icon(Icons.Outlined.Menu, contentDescription = "Open Drawer")
                        }
                    },
                    colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface
                    )
                )
            },
            bottomBar = {
                NavigationBar {
                    Screen.bottomBarScreens.forEach { screen ->
                        NavigationBarItem(
                            selected = currentRoute == screen.route,
                            onClick = {
                                if (currentRoute != screen.route) {
                                    navController.navigate(screen.route) {
                                        popUpTo(navController.graph.startDestinationId) { saveState = true }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                }
                            },
                            icon = { Icon(screen.icon, contentDescription = screen.title) },
                            label = { Text(screen.title) }
                        )
                    }
                }
            },
            snackbarHost = { SnackbarHost(snackbarHostState) }
        ) { padding ->
            NavHost(
                navController = navController,
                startDestination = Screen.Dashboard.route,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .clearFocusOnTap()
            ) {
                composable(Screen.Dashboard.route) { DashboardScreen(vm, navController) }
                composable(Screen.Clients.route)  { ClientsScreen(vm) }
                composable(Screen.Profiles.route) { ProfilesScreen(vm) }
                composable(Screen.Traffic.route)  { TrafficScreen(vm) }
                composable(Screen.Rules.route)    { RulesScreen(vm) }
                composable(Screen.Logs.route)     { LogsScreen(vm) }
                composable(Screen.Test.route)     { TestScreen(vm) }
                composable(Screen.Settings.route) { SettingsScreen(vm) }
                composable(Screen.About.route)    { AboutScreen() }
            }
        }
    }
}
