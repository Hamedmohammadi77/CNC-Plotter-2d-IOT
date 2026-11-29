package com.plotter.app

import com.plotter.app.ui.panels.diagnostics.ConfigField
import com.plotter.app.ui.panels.diagnostics.DiagnosticsAction
import com.plotter.app.ui.panels.diagnostics.DiagnosticsViewModel
import com.plotter.app.ui.panels.gallery.GalleryAction
import com.plotter.app.ui.panels.gallery.GalleryViewModel
import com.plotter.engine.BoundaryFramePattern
import com.plotter.protocol.AxisInvertMask
import com.plotter.protocol.SystemState
import com.plotter.simulator.VirtualEsp32Machine
import com.plotter.transport.FrameTapLogger
import com.plotter.transport.PlotterSessionManager
import com.plotter.transport.PlotterTarget
import com.plotter.transport.SimSpeed
import com.plotter.transport.SimulatorTransport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DiagnosticsAndGalleryVmTest {
    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun diagnosticsPushesAxisInvertCalculatesCalibrationAndPassesSelfTest() = runTest(testDispatcher) {
        val sim = SimulatorTransport(VirtualEsp32Machine(), testDispatcher)
        val session = PlotterSessionManager(sim, sim, FrameTapLogger(), backgroundScope)
        val vm = DiagnosticsViewModel(session)

        session.connect(PlotterTarget.Simulator())
        runCurrent()
        assertTrue(vm.state.value.canEditConfig)

        vm.onAction(DiagnosticsAction.ToggleAxisBit(AxisInvertMask.INVERT_X))
        vm.onAction(DiagnosticsAction.UpdateField(ConfigField.EXPECTED_MM, "50"))
        vm.onAction(DiagnosticsAction.UpdateField(ConfigField.MEASURED_X_MM, "49"))
        vm.onAction(DiagnosticsAction.ApplyRulerCalibration)
        assertEquals("6652", vm.state.value.stepsXText)

        vm.onAction(DiagnosticsAction.PushConfig)
        runCurrent()
        assertEquals(AxisInvertMask.INVERT_X, sim.machine.mechanics.config.axisInvertMask)
        assertEquals(6652, sim.machine.mechanics.config.stepsPerMmXX100)

        vm.onAction(DiagnosticsAction.RunSelfTest)
        runCurrent()
        val report = requireNotNull(vm.state.value.selfTestReport)
        assertTrue(report.toShareableText(), report.allPassed)

        session.disconnect()
        runCurrent()
    }

    @Test
    fun galleryCompilesUploadsRunsOfflineAndDeletesPltFile() = runTest(testDispatcher) {
        val sim = SimulatorTransport(VirtualEsp32Machine(), testDispatcher)
        sim.setSpeed(SimSpeed.INSTANT)
        val session = PlotterSessionManager(sim, sim, FrameTapLogger(), backgroundScope)
        val vm = GalleryViewModel(session)

        session.connect(PlotterTarget.Simulator())
        runCurrent()

        vm.onAction(GalleryAction.SelectPattern(BoundaryFramePattern.id))
        vm.onAction(GalleryAction.SetUploadFilename("frame_test.plt"))
        vm.onAction(GalleryAction.CompileAndUpload)
        runCurrent()
        assertEquals(1, vm.state.value.files.size)
        assertEquals("frame_test.plt", vm.state.value.files.first().name)

        vm.onAction(GalleryAction.RunFile("frame_test.plt"))
        advanceTimeBy(5000L)
        runCurrent()
        assertEquals(SystemState.IDLE, sim.machine.motion.state)
        assertTrue(sim.inkStrokes.value.any { it.isPenDown })

        vm.onAction(GalleryAction.DeleteFile("frame_test.plt"))
        runCurrent()
        assertTrue(vm.state.value.files.isEmpty())

        session.disconnect()
        runCurrent()
    }
}