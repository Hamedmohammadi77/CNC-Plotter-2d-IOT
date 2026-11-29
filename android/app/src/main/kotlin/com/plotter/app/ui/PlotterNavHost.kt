package com.plotter.app.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ControlCamera
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.plotter.app.service.PlotterForegroundService
import com.plotter.app.ui.pages.ConnectRouteScreen
import com.plotter.app.ui.pages.ControlRouteScreen
import com.plotter.app.ui.pages.DiagnosticsRouteScreen
import com.plotter.app.ui.pages.GalleryRouteScreen
import com.plotter.app.ui.panels.telemetry.TelemetryBarPanel
import com.plotter.app.ui.panels.telemetry.TelemetryBarViewModel
import com.plotter.transport.PlotterSessionManager
import com.plotter.transport.StreamPhase
import kotlinx.serialization.Serializable
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject

@Serializable
data object ConnectRoute

@Serializable
data object ControlRoute

@Serializable
data object DiagnosticsRoute

@Serializable
data object GalleryRoute

private data class NavTab(
    val route: Any,
    val label: String,
    val icon: ImageVector
)

private val TopTabs = listOf(
    NavTab(ConnectRoute, "Connect", Icons.Default.Link),
    NavTab(ControlRoute, "Control", Icons.Default.ControlCamera),
    NavTab(DiagnosticsRoute, "Diag", Icons.Default.Terminal),
    NavTab(GalleryRoute, "Flash", Icons.Default.Folder)
)

@Composable
fun PlotterAppShell(
    modifier: Modifier = Modifier,
    telemetryViewModel: TelemetryBarViewModel = koinViewModel(),
    session: PlotterSessionManager = koinInject()
) {
    val context = LocalContext.current
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDest = backStackEntry?.destination
    val telemetryState by telemetryViewModel.state.collectAsStateWithLifecycle()
    val streamPhase by session.streamState.collectAsStateWithLifecycle()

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

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TelemetryBarPanel(
                state = telemetryState,
                onAction = telemetryViewModel::onAction
            )
        },
        bottomBar = {
            NavigationBar {
                for (tab in TopTabs) {
                    val selected = currentDest?.hasRoute(tab.route::class) == true
                    NavigationBarItem(
                        selected = selected,
                        onClick = {
                            navController.navigate(tab.route) {
                                popUpTo(navController.graph.findStartDestination().id) {
                                    saveState = true
                                }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        icon = { Icon(tab.icon, contentDescription = tab.label) },
                        label = { Text(tab.label) }
                    )
                }
            }
        }
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = ConnectRoute,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
                .imePadding()
        ) {
            composable<ConnectRoute> { ConnectRouteScreen() }
            composable<ControlRoute> { ControlRouteScreen() }
            composable<DiagnosticsRoute> { DiagnosticsRouteScreen() }
            composable<GalleryRoute> { GalleryRouteScreen() }
        }
    }
}