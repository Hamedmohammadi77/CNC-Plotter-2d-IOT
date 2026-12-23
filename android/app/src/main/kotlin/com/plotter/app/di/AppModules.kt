package com.plotter.app.di

import com.plotter.app.ui.features.calibration.CalibrationViewModel
import com.plotter.app.ui.features.device.ConnectionPrefsSource
import com.plotter.app.ui.features.device.DataStoreConnectionPrefs
import com.plotter.app.ui.features.device.DeviceViewModel
import com.plotter.app.ui.features.diagnostics.DiagnosticsViewModel
import com.plotter.app.ui.features.home.HomeViewModel
import com.plotter.app.ui.features.library.LibraryViewModel
import com.plotter.app.ui.features.library.SavedDesignsStore
import com.plotter.app.ui.features.live.LiveViewModel
import com.plotter.app.ui.features.studio.AndroidImageLuminanceLoader
import com.plotter.app.ui.features.studio.LuminanceImageLoader
import com.plotter.app.ui.features.studio.StudioDraftHolder
import com.plotter.app.ui.features.studio.StudioViewModel
import com.plotter.app.ui.features.wifi.WifiSetupViewModel
import com.plotter.app.ui.navigation.ShellViewModel
import com.plotter.app.ui.theme.DeveloperPreferences
import com.plotter.app.ui.theme.ThemePreferences
import com.plotter.transport.AndroidMdnsDiscovery
import com.plotter.transport.AndroidWifiNetworkBinder
import com.plotter.transport.ConnectionPreferencesStore
import com.plotter.transport.FrameTapLogger
import com.plotter.transport.LiveInkTracker
import com.plotter.transport.OkHttpPlotterTransport
import com.plotter.transport.PlotterDiscovery
import com.plotter.transport.PlotterSessionManager
import com.plotter.transport.PlotterTransport
import com.plotter.transport.SavedConnectionConfig
import com.plotter.transport.WifiSocketFactoryProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.koin.android.ext.koin.androidContext
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module
import java.io.File

val coreModule = module {
    single<CoroutineScope> { CoroutineScope(SupervisorJob() + Dispatchers.Default) }
    single<WifiSocketFactoryProvider> { AndroidWifiNetworkBinder(androidContext()) }
    single<PlotterDiscovery> { AndroidMdnsDiscovery(androidContext()) }
    single<PlotterTransport> { OkHttpPlotterTransport(wifiProvider = get()) }
    single { FrameTapLogger() }
    single { LiveInkTracker() }
    single { ConnectionPreferencesStore(androidContext()) }
    single { ThemePreferences(androidContext()) }
    single { DeveloperPreferences(androidContext()) }
    single<ConnectionPrefsSource> { DataStoreConnectionPrefs(get()) }
    single<LuminanceImageLoader> { AndroidImageLuminanceLoader(androidContext()) }
    single { StudioDraftHolder() }
    single { SavedDesignsStore(File(androidContext().filesDir, "saved_designs")) }
    single {
        val prefsStore: ConnectionPreferencesStore = get()
        PlotterSessionManager(
            transport = get(),
            frameTap = get(),
            scope = get(),
            inkTracker = get(),
            queueFile = File(androidContext().filesDir, "active_stream_queue.plt"),
            onSecretPaired = { target, hex -> prefsStore.save(SavedConnectionConfig(target.host, target.port, hex)) },
            onPairingReset = { prefsStore.clearSecret() }
        )
    }
}

val featureModule = module {
    viewModel { ShellViewModel(get(), get(), get(), get()) }
    viewModel { HomeViewModel(get()) }
    viewModel { StudioViewModel(get(), get(), get(), get(), get()) }
    viewModel { LiveViewModel(get(), get(), get()) }
    viewModel { LibraryViewModel(get(), get(), get()) }
    viewModel { DeviceViewModel(get(), get(), get(), get(), get()) }
    viewModel { CalibrationViewModel(get(), get()) }
    viewModel { DiagnosticsViewModel(get(), get()) }
    viewModel { WifiSetupViewModel(get()) }
}

val appModules = listOf(coreModule, featureModule)