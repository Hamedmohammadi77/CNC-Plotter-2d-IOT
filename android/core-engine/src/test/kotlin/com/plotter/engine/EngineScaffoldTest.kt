package com.plotter.engine

import org.junit.Assert.assertTrue
import org.junit.Test

class EngineScaffoldTest {
    @Test
    fun jtsGeometryLoadsCleanlyOnJvm() {
        assertTrue(EngineModuleInfo.verifyGeometryReady())
    }
}