package com.plotter.app

import com.plotter.app.ui.panels.control.ControlAction
import com.plotter.app.ui.panels.control.ControlViewModel
import com.plotter.engine.BoundaryFramePattern
import com.plotter.protocol.PlotterAxis
import com.plotter.simulator.VirtualEsp32Machine
import com.plotter.transport.FrameTapLogger
import com.plotter.transport.PlotterSessionManager
import com.plotter.transport.PlotterTarget
import com.plotter.transport.SimSpeed
import com.plotter.transport.SimulatorTransport
import com.plotter.transport.StreamPhase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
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
class ControlViewModelTest {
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
    fun jogAndPatternStreamingUpdateToolheadAndVirtualInk() = runTest(testDispatcher) {
        val sim = SimulatorTransport(VirtualEsp32Machine(), testDispatcher)
        sim.setSpeed(SimSpeed.INSTANT)
        val session = PlotterSessionManager(sim, sim, FrameTapLogger(), backgroundScope)
        val vm = ControlViewModel(session)
        val toolheadJob = backgroundScope.launch { vm.toolhead.collect {} }

        session.connect(PlotterTarget.Simulator())
        runCurrent()
        assertTrue(vm.state.value.connected)

        vm.onAction(ControlAction.SetJogStepSize(326))
        vm.onAction(ControlAction.Jog(PlotterAxis.X, +1))
        advanceTimeBy(100L)
        runCurrent()
        assertTrue(vm.toolhead.value.xMm > 4.5f)

        vm.onAction(ControlAction.SelectPattern(BoundaryFramePattern.id))
        vm.onAction(ControlAction.SetDryRun(true))
        vm.onAction(ControlAction.StartSelectedPattern)
        advanceTimeBy(5000L)
        runCurrent()
        assertTrue(vm.state.value.streamPhase is StreamPhase.Completed)
        assertEquals(0, sim.inkStrokes.value.count { it.isPenDown })

        vm.onAction(ControlAction.SetDryRun(false))
        vm.onAction(ControlAction.StartSelectedPattern)
        advanceTimeBy(5000L)
        runCurrent()
        assertTrue(vm.state.value.streamPhase is StreamPhase.Completed)
        assertTrue(sim.inkStrokes.value.count { it.isPenDown } >= 4)

        toolheadJob.cancel()
        session.disconnect()
        runCurrent()
    }
}