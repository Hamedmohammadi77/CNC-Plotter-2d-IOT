package com.plotter.app

import com.plotter.app.ui.features.calibration.CalibrationProbeTracker
import com.plotter.app.ui.features.calibration.ProbeTickOutcome
import com.plotter.app.ui.features.wifi.WifiSetupViewModel
import com.plotter.engine.Pt2D
import com.plotter.protocol.CalProbeMode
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

    @Test
    fun calibrationProbeTrackerGatesByStepSeqMeasuresYAndBacklash() {
        val tracker = CalibrationProbeTracker()
        tracker.start(CalProbeMode.POS_Y)
        assertEquals(ProbeTickOutcome.SendNextStep, tracker.onSample(Pt2D(5.0, 10.0), 0, 6519, false))
        assertEquals(ProbeTickOutcome.WaitingMotor, tracker.onSample(Pt2D(5.0, 10.0), 0, 6519, false))
        assertEquals(ProbeTickOutcome.SendNextStep, tracker.onSample(Pt2D(5.0, 10.5), 1, 6519, false))
        assertEquals(ProbeTickOutcome.SendNextStep, tracker.onSample(Pt2D(5.0, 11.0), 2, 6519, false))
        assertEquals(ProbeTickOutcome.SendNextStep, tracker.onSample(Pt2D(5.0, 82.0), 3, 6519, false))
        assertEquals(ProbeTickOutcome.SendNextStep, tracker.onSample(Pt2D(5.0, 82.02), 4, 6519, false))
        assertEquals(ProbeTickOutcome.SendNextStep, tracker.onSample(Pt2D(5.0, 82.03), 5, 6519, false))
        val stall = tracker.onSample(Pt2D(5.0, 82.04), 6, 6519, false) as ProbeTickOutcome.StallCompleted
        assertTrue(stall.isY)
        assertEquals(80.04f, stall.safeMaxMm, 0.05f)

        tracker.start(CalProbeMode.BACKLASH_X)
        // Simulate 64-step symmetric reversals with 30 steps real slop (expected 0.9817 mm, reversed move 0.5215 mm)
        assertEquals(ProbeTickOutcome.SendNextStep, tracker.onSample(Pt2D(20.0, 5.0), 0, 6519, false))
        assertEquals(ProbeTickOutcome.SendNextStep, tracker.onSample(Pt2D(20.9817, 5.0), 1, 6519, false)) // preload (discarded)
        assertEquals(ProbeTickOutcome.SendNextStep, tracker.onSample(Pt2D(20.4602, 5.0), 2, 6519, false)) // rev #1
        assertEquals(ProbeTickOutcome.SendNextStep, tracker.onSample(Pt2D(20.9817, 5.0), 3, 6519, false)) // rev #2
        val bl = tracker.onSample(Pt2D(20.4602, 5.0), 4, 6519, false) as ProbeTickOutcome.BacklashCompleted // rev #3
        assertEquals(30, bl.backlashSteps)

        tracker.start(CalProbeMode.NEG_X)
        assertEquals(ProbeTickOutcome.SendNextStep, tracker.onSample(Pt2D(20.0, 5.0), 0, 6519, false))
        assertEquals(ProbeTickOutcome.SendNextStep, tracker.onSample(Pt2D(19.5, 5.0), 1, 6519, false))
        assertEquals(ProbeTickOutcome.SendNextStep, tracker.onSample(Pt2D(19.5, 5.0), 2, 6519, false))
        assertEquals(ProbeTickOutcome.SendNextStep, tracker.onSample(Pt2D(19.5, 5.0), 3, 6519, false))
        val negStall = tracker.onSample(Pt2D(19.5, 5.0), 4, 6519, false) as ProbeTickOutcome.StallCompleted
        assertEquals(false, negStall.updatesMaxTravel)
    }
}