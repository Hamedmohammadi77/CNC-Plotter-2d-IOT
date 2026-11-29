package com.plotter.transport

import com.plotter.protocol.MotionCmd
import com.plotter.protocol.MotionFlags
import com.plotter.protocol.MotionPayload
import com.plotter.protocol.SystemState
import com.plotter.simulator.FirmwareProfile
import com.plotter.simulator.SimulatorSettings
import com.plotter.simulator.VirtualEsp32Machine
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PlotterSessionAndStreamingTest {
    private fun buildStressMotions(count: Int): List<MotionPayload> =
        (1..count).map { i ->
            val flags = if (i == count) MotionFlags.END_JOB else 0
            MotionPayload(
                seqId = i.toLong(),
                cmd = MotionCmd.LINEAR_MOVE,
                flags = flags,
                targetX = (if (i % 2 == 0) 2000 else 500).toShort(),
                targetY = ((i * 40) % 8000).toShort(),
                targetZ = 0,
                stepDelayUs = 700
            )
        }

    @Test
    fun fullProfileAutoAuthenticatesAndKeepsAliveWithPing() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val settings = SimulatorSettings(profile = FirmwareProfile.FULL)
        val sim = SimulatorTransport(VirtualEsp32Machine(settings), dispatcher)
        val tap = FrameTapLogger(clockMs = { testScheduler.currentTime })
        val session = PlotterSessionManager(
            simulatorTransport = sim,
            realTransport = sim,
            frameTap = tap,
            scope = backgroundScope,
            clockMs = { testScheduler.currentTime },
            nonceGenerator = { 0x11223344L }
        )

        session.connect(PlotterTarget.Simulator(secretHex = settings.secretHex))
        runCurrent()
        assertEquals(ConnectionStatus.Connected, session.state.value.connectionStatus)

        advanceTimeBy(1100L)
        runCurrent()
        assertTrue(session.state.value.pingRttMs != null)
        assertTrue(tap.entries.value.any { it.summary.startsWith("PONG") })

        session.disconnect()
        runCurrent()
    }

    @Test
    fun streamsOver200MotionsThrough32SlotBufferWithZeroOverrun() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val sim = SimulatorTransport(VirtualEsp32Machine(), dispatcher)
        sim.setSpeed(SimSpeed.INSTANT)
        val session = PlotterSessionManager(
            simulatorTransport = sim,
            realTransport = sim,
            frameTap = FrameTapLogger(),
            scope = backgroundScope,
            clockMs = { testScheduler.currentTime }
        )

        session.connect(PlotterTarget.Simulator())
        runCurrent()
        val motions = buildStressMotions(210)
        session.startStream("stress_210", motions, dryRun = false)
        advanceTimeBy(30_000L)
        runCurrent()

        val phase = session.streamState.value
        assertTrue("Expected Completed, got $phase", phase is StreamPhase.Completed)
        assertEquals(210, (phase as StreamPhase.Completed).totalCount)
        assertEquals(210L, sim.machine.motion.lastAckSeq)
        assertEquals(SystemState.IDLE, sim.machine.motion.state)

        session.disconnect()
        runCurrent()
    }

    @Test
    fun disconnectMidStreamRecoversLosslesslyWithSameBootId() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val sim = SimulatorTransport(VirtualEsp32Machine(), dispatcher)
        sim.setSpeed(SimSpeed.REAL_1X)
        val session = PlotterSessionManager(
            simulatorTransport = sim,
            realTransport = sim,
            frameTap = FrameTapLogger(),
            scope = backgroundScope,
            clockMs = { testScheduler.currentTime }
        )

        session.connect(PlotterTarget.Simulator())
        runCurrent()

        val motions = buildStressMotions(40)
        session.startStream("recover_40", motions, dryRun = false)
        advanceTimeBy(300L)
        runCurrent()

        sim.injectDisconnect()
        runCurrent()
        assertTrue(session.streamState.value is StreamPhase.WaitingReconnect)

        session.connect(PlotterTarget.Simulator())
        runCurrent()
        assertTrue(session.state.value.canRecoverInterruptedJob)

        sim.setSpeed(SimSpeed.INSTANT)
        session.recoverInterruptedStream()
        advanceTimeBy(20_000L)
        runCurrent()

        assertTrue(session.streamState.value is StreamPhase.Completed)
        assertEquals(40L, sim.machine.motion.lastAckSeq)

        session.disconnect()
        runCurrent()
    }

    @Test
    fun brownoutMidStreamAbortsAutoRecoveryOnBootIdChange() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val sim = SimulatorTransport(VirtualEsp32Machine(), dispatcher)
        sim.setSpeed(SimSpeed.REAL_1X)
        val session = PlotterSessionManager(
            simulatorTransport = sim,
            realTransport = sim,
            frameTap = FrameTapLogger(),
            scope = backgroundScope,
            clockMs = { testScheduler.currentTime }
        )

        session.connect(PlotterTarget.Simulator())
        runCurrent()

        session.startStream("brownout_job", buildStressMotions(40), dryRun = false)
        advanceTimeBy(200L)
        runCurrent()

        sim.injectBrownout()
        runCurrent()
        assertTrue(session.streamState.value is StreamPhase.WaitingReconnect)

        session.connect(PlotterTarget.Simulator())
        runCurrent()
        assertTrue(session.streamState.value is StreamPhase.BrownoutAborted)
        assertEquals(false, session.state.value.canRecoverInterruptedJob)

        session.disconnect()
        runCurrent()
    }

    @Test
    fun protocolSelfTestPassesAllChecksAgainstSimulator() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val sim = SimulatorTransport(VirtualEsp32Machine(), dispatcher)
        val session = PlotterSessionManager(
            simulatorTransport = sim,
            realTransport = sim,
            frameTap = FrameTapLogger(),
            scope = backgroundScope,
            clockMs = { testScheduler.currentTime }
        )

        session.connect(PlotterTarget.Simulator())
        runCurrent()

        val report = session.runProtocolSelfTest()
        assertTrue(report.toShareableText(), report.allPassed)
        assertTrue(report.checks.size >= 7)

        session.disconnect()
        runCurrent()
    }
}