package com.plotter.app.di

import com.plotter.app.ui.panels.connect.ConnectViewModel
import com.plotter.app.ui.panels.connect.ConnectionPrefsSource
import com.plotter.app.ui.panels.connect.DataStoreConnectionPrefs
import com.plotter.app.ui.panels.control.ControlViewModel
import com.plotter.app.ui.panels.diagnostics.DiagnosticsViewModel
import com.plotter.app.ui.panels.gallery.GalleryViewModel
import com.plotter.app.ui.panels.telemetry.TelemetryBarViewModel
import com.plotter.simulator.VirtualEsp32Machine
import com.plotter.transport.AndroidMdnsDiscovery
import com.plotter.transport.AndroidWifiNetworkBinder
import com.plotter.transport.ConnectionPreferencesStore
import com.plotter.transport.FrameTapLogger
import com.plotter.transport.OkHttpPlotterTransport
import com.plotter.transport.PlotterDiscovery
import com.plotter.transport.PlotterSessionManager
import com.plotter.transport.SimulatorTransport
import com.plotter.transport.WifiSocketFactoryProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.koin.android.ext.koin.androidContext
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

val coreModule = module {
    single<CoroutineScope> { CoroutineScope(SupervisorJob() + Dispatchers.Default) }
    single { VirtualEsp32Machine() }
    single { SimulatorTransport(machine = get()) }
    single<WifiSocketFactoryProvider> { AndroidWifiNetworkBinder(androidContext()) }
    single<PlotterDiscovery> { AndroidMdnsDiscovery(androidContext()) }
    single { OkHttpPlotterTransport(wifiProvider = get()) }
    single { FrameTapLogger() }
    single { ConnectionPreferencesStore(androidContext()) }
    single<ConnectionPrefsSource> { DataStoreConnectionPrefs(get()) }
    single {
        PlotterSessionManager(
            simulatorTransport = get(),
            realTransport = get<OkHttpPlotterTransport>(),
            frameTap = get(),
            scope = get()
        )
    }
}

val panelModule = module {
    viewModel { TelemetryBarViewModel(get()) }
    viewModel { ConnectViewModel(get(), get(), get(), get()) }
    viewModel { ControlViewModel(get()) }
    viewModel { DiagnosticsViewModel(get()) }
    viewModel { GalleryViewModel(get()) }
}

val appModules = listOf(coreModule, panelModule)