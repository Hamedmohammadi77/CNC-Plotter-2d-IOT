package com.plotter.app.ui.navigation

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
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
import androidx.compose.foundation.Image
import androidx.compose.ui.res.painterResource
import com.plotter.app.R
import com.plotter.app.service.PlotterForegroundService
import com.plotter.app.ui.components.AtelierBackdrop
import com.plotter.app.ui.components.BrassPrimaryButton
import com.plotter.app.ui.components.CradledGlassDock
import com.plotter.app.ui.components.StaggeredMenuIcon
import com.plotter.app.ui.components.StatusPill
import com.plotter.app.ui.components.StopPillButton
import com.plotter.app.ui.features.calibration.CalibrationRouteScreen
import com.plotter.app.ui.features.device.DeviceRouteScreen
import com.plotter.app.ui.features.diagnostics.DiagnosticsRouteScreen
import com.plotter.app.ui.features.guide.GuideScreen
import com.plotter.app.ui.features.home.HomeRouteScreen
import com.plotter.app.ui.features.library.LibraryRouteScreen
import com.plotter.app.ui.features.live.LiveRouteScreen
import com.plotter.app.ui.features.studio.StudioRouteScreen
import com.plotter.app.ui.features.wifi.WifiSetupRouteScreen
import com.plotter.app.ui.theme.AtelierTheme
import com.plotter.app.ui.theme.LocalBackdropHaze
import com.plotter.app.ui.theme.LocalDockInset
import com.plotter.app.ui.theme.ThemeMode
import com.plotter.protocol.ErrorCode
import com.plotter.protocol.SystemState
import com.plotter.transport.ConnectionStatus
import com.plotter.transport.StreamPhase
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import kotlinx.coroutines.launch
import org.koin.androidx.compose.koinViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlotterAppShell(
    modifier: Modifier = Modifier,
    shellVm: ShellViewModel = koinViewModel()
) {
    val c = AtelierTheme.colors
    val context = LocalContext.current
    val navController = rememberNavController()
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val backStack by navController.currentBackStackEntryAsState()
    val dest = backStack?.destination
    val shell by shellVm.state.collectAsStateWithLifecycle()
    val streamPhase by shellVm.streamPhase.collectAsStateWithLifecycle()
    val themeMode by shellVm.themeMode.collectAsStateWithLifecycle()
    val backdropHaze = rememberHazeState()
    val imeOpen = WindowInsets.ime.getBottom(LocalDensity.current) > 0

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
    val streaming = shell.systemState == SystemState.STREAMING
    val faulted = shell.systemState == SystemState.ESTOP_LATCH || shell.errorCode != ErrorCode.NONE

    CompositionLocalProvider(
        LocalBackdropHaze provides backdropHaze,
        LocalDockInset provides 96.dp
    ) {
        ModalNavigationDrawer(
            drawerState = drawerState,
            modifier = modifier,
            drawerContent = {
                ModalDrawerSheet(
                    drawerContainerColor = c.drawerFill,
                    drawerContentColor = c.inkPrimary,
                    modifier = Modifier.border(0.8.dp, c.glassBorderMid)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Image(
                                painter = painterResource(R.drawable.ic_brand_badge),
                                contentDescription = "CNC Plotter logo",
                                modifier = Modifier.size(34.dp)
                            )
                            Text(
                                "CNC Plotter",
                                style = MaterialTheme.typography.titleLarge,
                                color = c.inkPrimary,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            StatusPill(
                                label = if (connected) "ONLINE" else "OFFLINE",
                                containerColor = if (connected) c.accentPrimary.copy(alpha = 0.2f) else c.wellFill,
                                contentColor = if (connected) c.accentPrimary else c.inkSecondary
                            )
                            Text(
                                shell.hostLabel,
                                style = MaterialTheme.typography.labelSmall.merge(AtelierTheme.monoTabular),
                                color = c.inkSecondary
                            )
                        }
                        Text(
                            "boot=${shell.bootIdHex}  state=${shell.systemState.name}",
                            style = MaterialTheme.typography.labelSmall.merge(AtelierTheme.monoTabular),
                            color = c.inkSecondary
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "APPEARANCE",
                            style = MaterialTheme.typography.labelSmall,
                            color = c.brass
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            for (mode in ThemeMode.entries) {
                                FilterChip(
                                    selected = themeMode == mode,
                                    onClick = { shellVm.setThemeMode(mode) },
                                    label = {
                                        Text(
                                            when (mode) {
                                                ThemeMode.SYSTEM -> "System"
                                                ThemeMode.LIGHT -> "Light"
                                                ThemeMode.DARK -> "Dark"
                                            },
                                            style = MaterialTheme.typography.labelSmall
                                        )
                                    },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = c.brass.copy(alpha = 0.24f),
                                        selectedLabelColor = c.inkPrimary,
                                        labelColor = c.inkSecondary
                                    )
                                )
                            }
                        }
                    }
                    HorizontalDivider(color = c.bedGrid)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "TOOLS & SETTINGS",
                        style = MaterialTheme.typography.labelSmall,
                        color = c.brass,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)
                    )
                    for (item in DrawerToolEntries) {
                        val selected = dest?.hasRoute(item.route::class) == true
                        NavigationDrawerItem(
                            label = { Text(item.label) },
                            icon = { Icon(item.icon, contentDescription = item.label) },
                            selected = selected,
                            onClick = {
                                scope.launch {
                                    drawerState.close()
                                    navController.navigate(item.route) { launchSingleTop = true }
                                }
                            },
                            colors = NavigationDrawerItemDefaults.colors(
                                selectedContainerColor = c.accentPrimary.copy(alpha = 0.16f),
                                selectedIconColor = c.accentPrimary,
                                selectedTextColor = c.inkPrimary,
                                unselectedIconColor = c.brass,
                                unselectedTextColor = c.inkSecondary,
                                unselectedContainerColor = Color.Transparent
                            ),
                            modifier = Modifier.padding(horizontal = 12.dp)
                        )
                    }
                }
            }
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                AtelierBackdrop(modifier = Modifier.fillMaxSize().hazeSource(state = backdropHaze))

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .imePadding()
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .hazeEffect(state = backdropHaze) {
                                backgroundColor = c.backdropBase
                                blurRadius = if (c.isDark) 20.dp else 14.dp
                                tints = listOf(HazeTint(c.glassTint.copy(alpha = c.glassTint.alpha * 0.65f)))
                                fallbackTint = HazeTint(c.glassFallback.copy(alpha = 0.9f))
                            }
                            .statusBarsPadding()
                            .height(58.dp)
                            .padding(horizontal = 6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxSize(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                IconButton(onClick = { scope.launch { drawerState.open() } }) {
                                    StaggeredMenuIcon(tint = c.brass)
                                }
                                Text(
                                    text = title,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = c.inkPrimary,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Spacer(Modifier.size(4.dp))
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(if (connected) c.accentPrimary else c.inkSecondary.copy(alpha = 0.4f))
                                )
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.padding(end = 6.dp)
                            ) {
                                if (faulted) {
                                    OutlinedButton(
                                        onClick = shellVm::clearError,
                                        shape = RoundedCornerShape(999.dp),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                                        modifier = Modifier.height(34.dp)
                                    ) {
                                        Text("CLEAR", style = MaterialTheme.typography.labelSmall, color = c.inkPrimary)
                                    }
                                }
                                if (connected || streaming) {
                                    StopPillButton(onClick = shellVm::emergencyStop)
                                }
                            }
                        }
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .height(0.75.dp)
                                .background(c.glassBorderBottomRight.copy(alpha = 0.55f))
                        )
                    }

                    if (faulted) {
                        Surface(
                            color = c.stopRed.copy(alpha = if (c.isDark) 0.22f else 0.14f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 7.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    "Fault: ${if (shell.systemState == SystemState.ESTOP_LATCH) "ESTOP_LATCH" else shell.errorCode.name}",
                                    style = MaterialTheme.typography.labelSmall.merge(AtelierTheme.monoTabular),
                                    color = c.stopRed
                                )
                                Text("Tap CLEAR to reset", style = MaterialTheme.typography.labelSmall, color = c.inkSecondary)
                            }
                        }
                    }

                    if (shell.canRecoverJob) {
                        Surface(
                            color = c.brass.copy(alpha = 0.18f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Plot interrupted (same boot)", style = MaterialTheme.typography.labelMedium, color = c.inkPrimary)
                                BrassPrimaryButton(label = "Resume", onClick = shellVm::recoverJob, modifier = Modifier.height(34.dp))
                            }
                        }
                    }

                    NavHost(
                        navController = navController,
                        startDestination = HomeRoute,
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .padding(bottom = if (imeOpen) 0.dp else LocalDockInset.current)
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
                        composable<LibraryRoute> {
                            LibraryRouteScreen(
                                onOpenStudio = { navigateTopTab(navController, StudioRoute) },
                                onOpenLive = { navigateTopTab(navController, LiveRoute) }
                            )
                        }
                        composable<DeviceRoute> {
                            DeviceRouteScreen(onOpenWifi = { navController.navigate(WifiRoute) { launchSingleTop = true } })
                        }
                        composable<CalibrationRoute> { CalibrationRouteScreen() }
                        composable<DiagnosticsRoute> { DiagnosticsRouteScreen() }
                        composable<WifiRoute> { WifiSetupRouteScreen() }
                        composable<GuideRoute> { GuideScreen() }
                    }
                }

                if (!imeOpen) {
                    CradledGlassDock(
                        isConnected = connected,
                        isStreaming = streaming,
                        currentMatches = { entry -> dest?.hasRoute(entry.route::class) == true },
                        onSelect = { entry -> navigateTopTab(navController, entry.route) },
                        modifier = Modifier.align(Alignment.BottomCenter)
                    )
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