package com.plotter.app

import android.app.Application
import com.plotter.app.di.appModules
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.startKoin

class PlotterApp : Application() {
    override fun onCreate() {
        super.onCreate()
        startKoin {
            androidContext(this@PlotterApp)
            modules(appModules)
        }
    }
}