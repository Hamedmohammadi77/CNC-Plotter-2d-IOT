package com.plotter.app.ui.navigation

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.ui.graphics.vector.ImageVector
import kotlinx.serialization.Serializable

@Serializable data object HomeRoute
@Serializable data object StudioRoute
@Serializable data object LiveRoute
@Serializable data object LibraryRoute
@Serializable data object DeviceRoute
@Serializable data object CalibrationRoute
@Serializable data object DiagnosticsRoute
@Serializable data object WifiRoute
@Serializable data object GuideRoute

data class NavEntry(
    val route: Any,
    val label: String,
    val icon: ImageVector,
    val isCenterHome: Boolean = false
)

val BottomBarTabs = listOf(
    NavEntry(StudioRoute, "Studio", Icons.Default.AutoAwesome),
    NavEntry(LiveRoute, "Live", Icons.Default.PlayCircle),
    NavEntry(HomeRoute, "Home", Icons.Default.Home, isCenterHome = true),
    NavEntry(LibraryRoute, "Library", Icons.Default.Folder),
    NavEntry(DeviceRoute, "Device", Icons.Default.Router)
)

val DrawerToolEntries = listOf(
    NavEntry(CalibrationRoute, "Calibration & Config", Icons.Default.Tune),
    NavEntry(DiagnosticsRoute, "Diagnostics & Wire", Icons.Default.Terminal),
    NavEntry(WifiRoute, "Wi-Fi Provisioning", Icons.Default.Wifi),
    NavEntry(GuideRoute, "Connection Guide", Icons.AutoMirrored.Filled.HelpOutline)
)