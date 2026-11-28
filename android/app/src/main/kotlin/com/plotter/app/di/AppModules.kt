package com.plotter.app.di

import org.koin.dsl.module

val coreModule = module {
    // Transport, Simulator, and Engine singletons plug in here starting at Step 4.
}

val panelModule = module {
    // Modular Panel ViewModels plug in here starting at Step 5.
}

val appModules = listOf(coreModule, panelModule)