package com.plotter.app

import com.plotter.app.di.appModules
import org.junit.Assert.assertEquals
import org.junit.Test

class AppScaffoldTest {
    @Test
    fun koinModulesRegistered() {
        assertEquals(2, appModules.size)
    }
}