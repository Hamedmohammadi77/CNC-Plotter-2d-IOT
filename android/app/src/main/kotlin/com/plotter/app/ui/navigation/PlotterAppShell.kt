package com.plotter.app.ui.navigation

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.plotter.app.service.PlotterForegroundService
import com.plotter.app.ui.components.StatusPill
import com.plotter.app.ui.features.calibration.CalibrationRouteScreen
import com.plotter.app.ui.features.device.DeviceRouteScreen
import com.plotter.app.ui.features.diagnostics.DiagnosticsRouteScreen
import com.plotter.app.ui.features.guide.GuideScreen
import com.plotter.app.ui.features.home.HomeRouteScreen
import com.plotter.app.ui.features.library.LibraryRouteScreen
import com.plotter.app.ui.features.live.LiveRouteScreen
import com.plotter.app.ui.features.studio.StudioRouteScreen
import com.plotter.app.ui.features.wifi.WifiSetupRouteScreen
import com.plotter.protocol.ErrorCode
import com.plotter.protocol.SystemState
import com.plotter.transport.ConnectionStatus
import com.plotter.transport.StreamPhase
import kotlinx.coroutines.launch
import org.koin.androidx.compose.koinViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlotterAppShell(
    modifier: Modifier = Modifier,
    shellVm: ShellViewModel = koinViewModel()
) {
    val context = LocalContext.current
    val navController = rememberNavController()
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val backStack by navController.currentBackStackEntryAsState()
    val dest = backStack?.destination
    val shell by shellVm.state.collectAsStateWithLifecycle()
    val streamPhase by shellVm.streamPhase.collectAsStateWithLifecycle()

    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(streamPhase is StreamPhase.Streaming) {
        if (streamPhase is StreamPhase.Streaming) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) {
                notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
            PlotterForegroundService.start(context)
        }
    }

    val title = (BottomBarTabs + DrawerToolEntries)
        .firstOrNull { dest?.hasRoute(it.route::class) == true }
        ?.label ?: "CNC Plotter"
    val connected = shell.connectionStatus == ConnectionStatus.Connected
    val faulted = shell.systemState == SystemState.ESTOP_LATCH || shell.errorCode != ErrorCode.NONE

    ModalNavigationDrawer(
        drawerState = drawerState,
        modifier = modifier,
        drawerContent = {
            ModalDrawerSheet {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text("CNC Plotter", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        StatusPill(
                            label = if (connected) "ONLINE" else "OFFLINE",
                            containerColor = if (connected) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.surfaceVariant,
                            contentColor = if (connected) MaterialTheme.colorScheme.onSecondary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(shell.hostLabel, style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace)
                    }
                    Text("boot=${shell.bootIdHex}  state=${shell.systemState.name}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                HorizontalDivider()
                Spacer(Modifier.height(8.dp))
                Text(
                    "TOOLS & SETTINGS",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)
                )
                for (item in DrawerToolEntries) {
                    val selected = dest?.hasRoute(item.route::class) == true
                    NavigationDrawerItem(
                        label = { Text(item.label) },
                        icon = { Icon(item.icon, contentDescription = item.label) },
                        selected = selected,
                        onClick = {
                            scope.launch { drawerState.close() }
                            navController.navigate(item.route) { launchSingleTop = true }
                        },
                        modifier = Modifier.padding(horizontal = 12.dp)
                    )
                }
            }
        }
    ) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            topBar = {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
                    navigationIcon = {
                        IconButton(onClick = { scope.launch { drawerState.open() } }) {
                            Icon(Icons.Default.Menu, contentDescription = "Open menu")
                        }
                    },
                    title = {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(if (connected) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f))
                            )
                        }
                    },
                    actions = {
                        if (faulted) {
                            OutlinedButton(
                                onClick = shellVm::clearError,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                modifier = Modifier.height(34.dp).padding(end = 6.dp)
                            ) {
                                Text("CLEAR", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                        if (connected || shell.systemState == SystemState.STREAMING) {
                            Button(
                                onClick = shellVm::emergencyStop,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.error,
                                    contentColor = MaterialTheme.colorScheme.onError
                                ),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                                modifier = Modifier.height(34.dp).padding(end = 8.dp)
                            ) {
                                Text("STOP", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                )
            },
            bottomBar = {
                PlotterBottomBar(
                    currentMatches = { entry -> dest?.hasRoute(entry.route::class) == true },
                    onSelect = { entry -> navigateTopTab(navController, entry.route) }
                )
            }
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .consumeWindowInsets(innerPadding)
                    .imePadding()
            ) {
                if (faulted) {
                    Surface(color = MaterialTheme.colorScheme.error.copy(alpha = 0.16f), modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "Fault: ${if (shell.systemState == SystemState.ESTOP_LATCH) "ESTOP_LATCH" else shell.errorCode.name}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.error
                            )
                            Text("Tap CLEAR to reset", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                if (shell.canRecoverJob) {
                    Surface(color = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.16f), modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Plot interrupted (same boot)", style = MaterialTheme.typography.labelMedium)
                            Button(onClick = shellVm::recoverJob, modifier = Modifier.height(34.dp)) {
                                Text("Resume", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
                NavHost(
                    navController = navController,
                    startDestination = HomeRoute,
                    modifier = Modifier.fillMaxSize()
                ) {
                    composable<HomeRoute> {
                        HomeRouteScreen(onNavigate = { route -> navigateTopTab(navController, route) })
                    }
                    composable<StudioRoute> {
                        StudioRouteScreen(
                            onOpenLive = { navigateTopTab(navController, LiveRoute) },
                            onOpenLibrary = { navigateTopTab(navController, LibraryRoute) }
                        )
                    }
                    composable<LiveRoute> { LiveRouteScreen() }
                    composable<LibraryRoute> { LibraryRouteScreen() }
                    composable<DeviceRoute> {
                        DeviceRouteScreen(onOpenWifi = { navController.navigate(WifiRoute) { launchSingleTop = true } })
                    }
                    composable<CalibrationRoute> { CalibrationRouteScreen() }
                    composable<DiagnosticsRoute> { DiagnosticsRouteScreen() }
                    composable<WifiRoute> { WifiSetupRouteScreen() }
                    composable<GuideRoute> { GuideScreen() }
                }
            }
        }
    }
}

private fun navigateTopTab(navController: NavHostController, route: Any) {
    navController.navigate(route) {
        popUpTo(navController.graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

@Composable
private fun PlotterBottomBar(
    currentMatches: (NavEntry) -> Boolean,
    onSelect: (NavEntry) -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 4.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .height(68.dp)
                .padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            for (entry in BottomBarTabs) {
                val selected = currentMatches(entry)
                if (entry.isCenterHome) {
                    Surface(
                        shape = CircleShape,
                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                        contentColor = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                        border = if (selected) null else BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
                        shadowElevation = 4.dp,
                        modifier = Modifier
                            .size(54.dp)
                            .clip(CircleShape)
                            .clickable { onSelect(entry) }
                            .semantics { contentDescription = entry.label }
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(entry.icon, contentDescription = null, modifier = Modifier.size(26.dp))
                        }
                    }
                } else {
                    val tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                        modifier = Modifier
                            .weight(1f)
                            .height(56.dp)
                            .clip(CircleShape)
                            .clickable { onSelect(entry) }
                    ) {
                        Icon(entry.icon, contentDescription = entry.label, tint = tint, modifier = Modifier.size(22.dp))
                        Text(entry.label, style = MaterialTheme.typography.labelSmall, color = tint, maxLines = 1)
                    }
                }
            }
        }
    }
}