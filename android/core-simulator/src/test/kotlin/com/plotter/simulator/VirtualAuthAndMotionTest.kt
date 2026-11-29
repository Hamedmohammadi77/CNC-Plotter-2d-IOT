package com.plotter.simulator

import com.plotter.protocol.AuthHandshakePayload
import com.plotter.protocol.AuthStatus
import com.plotter.protocol.DownstreamMessage
import com.plotter.protocol.ErrorCode
import com.plotter.protocol.JogFlags
import com.plotter.protocol.JogPayload
import com.plotter.protocol.MotionCmd
import com.plotter.protocol.MotionFlags
import com.plotter.protocol.MotionPayload
import com.plotter.protocol.PlotterAuth
import com.plotter.protocol.PlotterAxis
import com.plotter.protocol.PltDecodeResult
import com.plotter.protocol.PltFileCodec
import com.plotter.protocol.ProtocolContract
import com.plotter.protocol.StatusFlags
import com.plotter.protocol.SystemAction
import com.plotter.protocol.SystemState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VirtualAuthAndMotionTest {
    @Test
    fun authEnforcesReplayTimeoutAndFiveStrikeLockout() {
        val secret = requireNotNull(PlotterAuth.parseHexSecret("00112233445566778899AABBCCDDEEFF"))
        val auth = VirtualAuthSession { 0x0102030405060708L }

        val challenge = requireNotNull(auth.onClientConnect(authRequired = true, nowMs = 1000L))
        assertFalse(auth.isAuthorized)

        val bad = AuthHandshakePayload(0x11L, ByteArray(32))
        repeat(4) {
            val res = auth.evaluateHandshake(bad, secret, nowMs = 2000L)
            assertEquals(AuthStatus.INVALID_SIG, res.result.status)
            assertFalse(res.shouldCloseSocket)
        }
        val fifth = auth.evaluateHandshake(bad, secret, nowMs = 2500L)
        assertEquals(AuthStatus.EXPIRED, fifth.result.status)
        assertTrue(fifth.shouldCloseSocket)

        val ch2 = requireNotNull(auth.onClientConnect(authRequired = true, nowMs = 5000L))
        val valid = PlotterAuth.buildHandshake(secret, ch2.serverChallenge, 0x11223344L)
        val ok = auth.evaluateHandshake(valid, secret, nowMs = 6000L)
        assertEquals(AuthStatus.OK, ok.result.status)
        assertTrue(auth.isAuthorized)

        val ch3 = requireNotNull(auth.onClientConnect(authRequired = true, nowMs = 7000L))
        val replayed = PlotterAuth.buildHandshake(secret, ch3.serverChallenge, 0x11223344L)
        val repRes = auth.evaluateHandshake(replayed, secret, nowMs = 7500L)
        assertEquals(AuthStatus.REPLAYED_NONCE, repRes.result.status)
        assertFalse(repRes.shouldCloseSocket)
        assertTrue(auth.isTimedOut(authRequired = true, clientConnected = true, nowMs = 17_000L))
    }

    @Test
    fun ringBufferEnforces32SlotsAndReportsOverrun() {
        val engine = VirtualMotionEngine()
        assertEquals(ErrorCode.NONE, engine.handleSystemAction(SystemAction.BEGIN_JOB, 0, 0L))
        for (i in 1..32) {
            assertEquals(
                ErrorCode.NONE,
                engine.enqueueMotion(MotionPayload(i.toLong(), MotionCmd.DWELL, 0, stepDelayUs = 10))
            )
        }
        assertEquals(0, engine.freeSlots)
        assertEquals(
            ErrorCode.BUFFER_OVERRUN,
            engine.enqueueMotion(MotionPayload(33L, MotionCmd.DWELL, 0, stepDelayUs = 10))
        )
        assertEquals(ErrorCode.BUFFER_OVERRUN, engine.activeError)
    }

    @Test
    fun dryRunKeepsPenLiftedAndRecordsZeroInk() {
        val engine = VirtualMotionEngine()
        assertEquals(ErrorCode.NONE, engine.handleSystemAction(SystemAction.BEGIN_JOB, 1, 0L))
        assertTrue(engine.isDryRunActive)

        engine.enqueueMotion(MotionPayload(1L, MotionCmd.PEN_DOWN, 0, targetZ = 0))
        engine.enqueueMotion(MotionPayload(2L, MotionCmd.LINEAR_MOVE, MotionFlags.END_JOB, targetX = 5000, targetY = 0, targetZ = -40))
        engine.tick(elapsedMs = 20_000L, nowMs = 20_000L)

        assertEquals(SystemState.IDLE, engine.state)
        assertEquals(2L, engine.lastAckSeq)
        assertEquals(0, engine.inkRecorder.inkStrokeCount())
        assertTrue(engine.inkRecorder.travelStrokeCount() >= 1)
    }

    @Test
    fun linearMoveDrawsInkAndEndJobAutoHomesAndPlaysChiptune() {
        val engine = VirtualMotionEngine()
        engine.handleSystemAction(SystemAction.BEGIN_JOB, 0, 0L)
        engine.enqueueMotion(MotionPayload(1L, MotionCmd.PEN_DOWN, 0, targetZ = 0))
        engine.enqueueMotion(MotionPayload(2L, MotionCmd.LINEAR_MOVE, 0, targetX = 2000, targetY = 0, targetZ = 0))
        engine.enqueueMotion(MotionPayload(3L, MotionCmd.LINEAR_MOVE, MotionFlags.END_JOB, targetX = 2000, targetY = 2000, targetZ = -50))

        engine.tick(elapsedMs = 30_000L, nowMs = 30_000L)

        assertEquals(SystemState.IDLE, engine.state)
        assertEquals(3L, engine.lastAckSeq)
        assertEquals(0.toShort(), engine.mechanics.currentXFixed)
        assertEquals(0.toShort(), engine.mechanics.currentYFixed)
        assertEquals(500.toShort(), engine.mechanics.currentZFixed)
        assertEquals(0, engine.mechanics.coilMask)
        assertTrue(engine.inkRecorder.inkStrokeCount() >= 2)
        assertEquals(ChiptuneMelody.JOB_COMPLETE.id, engine.chiptuneHistory.last().melodyId)
    }

    @Test
    fun pauseSavesZResumeRestoresAndFlushClearsInterruptedBlock() {
        val engine = VirtualMotionEngine()
        engine.handleSystemAction(SystemAction.BEGIN_JOB, 0, 0L)
        engine.enqueueMotion(MotionPayload(1L, MotionCmd.PEN_DOWN, 0, targetZ = 0))
        engine.enqueueMotion(MotionPayload(2L, MotionCmd.LINEAR_MOVE, 0, targetX = 5000, targetY = 0, targetZ = 0))
        engine.tick(elapsedMs = 1500L, nowMs = 1500L)
        assertEquals(1L, engine.lastAckSeq)

        assertEquals(ErrorCode.NONE, engine.handleSystemAction(SystemAction.PAUSE, 0, 1500L))
        assertEquals(SystemState.HOLD_PAUSED, engine.state)
        assertEquals(500.toShort(), engine.mechanics.currentZFixed)
        assertEquals(0, engine.mechanics.coilMask)

        assertEquals(ErrorCode.NONE, engine.handleSystemAction(SystemAction.RESUME, 0, 2000L))
        assertEquals(SystemState.STREAMING, engine.state)
        engine.tick(elapsedMs = 10_000L, nowMs = 12_000L)
        assertEquals(2L, engine.lastAckSeq)
        assertEquals(3260, engine.mechanics.stepsX)
        assertEquals(5001.toShort(), engine.mechanics.currentXFixed)

        engine.enqueueMotion(MotionPayload(3L, MotionCmd.LINEAR_MOVE, 0, targetX = 0, targetY = 0, targetZ = 0))
        engine.tick(elapsedMs = 500L, nowMs = 12_500L)
        engine.handleSystemAction(SystemAction.PAUSE, 0, 12_500L)
        assertEquals(ErrorCode.NONE, engine.handleSystemAction(SystemAction.FLUSH_QUEUE, 0, 12_600L))
        engine.handleSystemAction(SystemAction.RESUME, 0, 12_700L)
        engine.tick(elapsedMs = 5000L, nowMs = 17_700L)
        assertEquals(2L, engine.lastAckSeq)
    }

    @Test
    fun emergencyStopPreemptsStreamingAndClearErrorReturnsIdle() {
        val engine = VirtualMotionEngine()
        engine.handleSystemAction(SystemAction.BEGIN_JOB, 0, 0L)
        engine.enqueueMotion(MotionPayload(1L, MotionCmd.LINEAR_MOVE, 0, targetX = 5000, targetY = 0, targetZ = 0))
        engine.tick(elapsedMs = 500L, nowMs = 500L)

        assertEquals(ErrorCode.NONE, engine.handleSystemAction(SystemAction.EMERGENCY_STOP, 0, 500L))
        assertEquals(SystemState.ESTOP_LATCH, engine.state)
        assertEquals(32, engine.freeSlots)
        assertEquals(0, engine.mechanics.coilMask)

        assertEquals(ErrorCode.NONE, engine.handleSystemAction(SystemAction.CLEAR_ERROR, 0, 600L))
        assertEquals(SystemState.IDLE, engine.state)
    }

    @Test
    fun jogRespectsSingleSlotQueueAndBypassLimits() {
        val engine = VirtualMotionEngine()
        assertEquals(ErrorCode.NONE, engine.enqueueJog(JogPayload(stepDelta = 100, stepDelayUs = 1000, axis = PlotterAxis.X)))
        assertEquals(ErrorCode.INVALID_STATE, engine.enqueueJog(JogPayload(stepDelta = 50, stepDelayUs = 1000, axis = PlotterAxis.X)))
        engine.tick(elapsedMs = 500L, nowMs = 500L)
        assertEquals(100, engine.mechanics.stepsX)
        assertEquals(0, engine.mechanics.coilMask)

        assertEquals(ErrorCode.NONE, engine.enqueueJog(JogPayload(stepDelta = -200, stepDelayUs = 1000, axis = PlotterAxis.X, flags = JogFlags.BYPASS_LIMITS)))
        engine.tick(elapsedMs = 500L, nowMs = 1000L)
        assertEquals(-100, engine.mechanics.stepsX)
        assertEquals(ErrorCode.NONE, engine.activeError)
    }

    @Test
    fun offlinePltJobRunsAndBlocksWsMotion() {
        val bytes = PltFileCodec.encodeMessages(
            listOf(
                DownstreamMessage.Motion(MotionPayload(1L, MotionCmd.PEN_DOWN, 0, targetZ = 0)),
                DownstreamMessage.Motion(MotionPayload(2L, MotionCmd.LINEAR_MOVE, MotionFlags.END_JOB, targetX = 1000, targetY = 1000, targetZ = 0))
            ),
            boundsX = 1000,
            boundsY = 1000
        )
        val file = (PltFileCodec.decode(bytes) as PltDecodeResult.Success).file
        val engine = VirtualMotionEngine()

        assertTrue(engine.startOfflineJob(file))
        assertTrue((engine.statusFlags(authOk = true) and StatusFlags.OFFLINE_JOB) != 0)
        assertEquals(ErrorCode.INVALID_STATE, engine.enqueueMotion(MotionPayload(99L, MotionCmd.DWELL, 0, stepDelayUs = 5)))

        engine.tick(elapsedMs = 15_000L, nowMs = 15_000L)
        assertEquals(SystemState.IDLE, engine.state)
        assertEquals(2L, engine.lastAckSeq)
        assertFalse(engine.isOfflineJobActive)
        assertNotNull(engine.chiptuneHistory.lastOrNull())
    }
}