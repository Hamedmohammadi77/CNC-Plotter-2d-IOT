package com.plotter.simulator

import org.junit.Assert.assertEquals
import org.junit.Test

class SimulatorScaffoldTest {
    @Test
    fun simulatorTargetsProtocolV1() {
        assertEquals(1, SimulatorModuleInfo.protocolVersion)
    }
}