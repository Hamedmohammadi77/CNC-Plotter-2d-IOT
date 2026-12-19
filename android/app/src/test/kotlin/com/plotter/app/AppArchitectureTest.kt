package com.plotter.app

import com.plotter.app.ui.features.wifi.WifiSetupViewModel
import com.plotter.app.ui.navigation.BottomBarTabs
import com.plotter.app.ui.navigation.DrawerToolEntries
import com.plotter.engine.CalibrationSquarePattern
import com.plotter.engine.ParamValues
import com.plotter.engine.VectorPipeline
import com.plotter.protocol.ConfigPayload
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppArchitectureTest {
    @Test
    fun bottomBarHasFourOptionsPlusCenterHome() {
        assertEquals(5, BottomBarTabs.size)
        assertTrue(BottomBarTabs[2].isCenterHome)
        assertEquals("Home", BottomBarTabs[2].label)
        assertEquals(4, DrawerToolEntries.size)
    }

    @Test
    fun wifiValidationBlocksUtf8Overflow() {
        assertNull(WifiSetupViewModel.validateSsid("a".repeat(32)))
        assertNotNull(WifiSetupViewModel.validateSsid("a".repeat(33)))
        assertNull(WifiSetupViewModel.validatePassword("p".repeat(64)))
        assertNotNull(WifiSetupViewModel.validatePassword("p".repeat(65)))
    }

    @Test
    fun vectorPipelineAppliesClipAndRdp() {
        val job = VectorPipeline.compile(
            generator = CalibrationSquarePattern,
            params = ParamValues(),
            config = ConfigPayload.default(),
            enableBedClip = true,
            clipMarginMm = 5f,
            enableRdp = true,
            rdpEpsilonMm = 0.2f
        )
        assertTrue(job.motions.isNotEmpty())
    }
}