package com.plotter.transport

import com.plotter.protocol.AuthChallengePayload
import com.plotter.protocol.AuthMode
import com.plotter.protocol.AuthResultPayload
import com.plotter.protocol.AuthStatus
import com.plotter.protocol.CmdAckPayload
import com.plotter.protocol.ConfigPayload
import com.plotter.protocol.ConfigReportPayload
import com.plotter.protocol.DeviceInfoDto
import com.plotter.protocol.ErrorCode
import com.plotter.protocol.MessageCodec
import com.plotter.protocol.MotionCmd
import com.plotter.protocol.MotionFlags
import com.plotter.protocol.MotionPayload
import com.plotter.protocol.MsgType
import com.plotter.protocol.PltFileEntryDto
import com.plotter.protocol.ProtocolContract
import com.plotter.protocol.StatusFlags
import com.plotter.protocol.SystemState
import com.plotter.protocol.TelemetryPayload
import com.plotter.protocol.UpstreamMessage
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private class FakePlotterTransport : PlotterTransport {
    val events = Channel<TransportEvent>(Channel.UNLIMITED)
    val sent = mutableListOf<ByteArray>()

    override fun openSession(target: PlotterTarget): Flow<TransportEvent> = events.receiveAsFlow()
    override suspend fun sendBinary(bytes: ByteArray): Boolean {
        sent.add(bytes)
        return true
    }
    override suspend fun closeSession() = Unit
    override suspend fun getDeviceInfo(target: PlotterTarget): HttpResult<DeviceInfoDto> =
        HttpResult.Success(DeviceInfoDto("esp32", 0x20000, 1, 0x11, false, 0, target.host, 1000, 2000))
    override suspend fun listFiles(target: PlotterTarget): HttpResult<List<PltFileEntryDto>> = HttpResult.Success(emptyList())
    override suspend fun uploadFile(target: PlotterTarget, name: String, pltBytes: ByteArray): HttpResult<Unit> = HttpResult.Success(Unit)
    override suspend fun deleteFile(target: PlotterTarget, name: String): HttpResult<Unit> = HttpResult.Success(Unit)
    override suspend fun runFile(target: PlotterTarget, name: String): HttpResult<Unit> = HttpResult.Success(Unit)
}

@OptIn(ExperimentalCoroutinesApi::class)
class PlotterSessionAndStreamingTest {
    @Test
    fun tracksClientSideInkStrokesFromTelemetry() = runTest {
        val fake = FakePlotterTransport()
        val session = PlotterSessionManager(fake, FrameTapLogger(), backgroundScope, keepaliveIntervalMs = 60_000L)
        session.connect(PlotterTarget("10.0.2.2", 8080))
        fake.events.send(TransportEvent.Opened)
        fake.events.send(TransportEvent.BinaryMessage(MessageCodec.encode(UpstreamMessage.ConfigReport(ConfigReportPayload(1, 32, 0, 0x20000, 0x42, ConfigPayload.default())))))
        fake.events.send(TransportEvent.BinaryMessage(MessageCodec.encode(UpstreamMessage.Telemetry(TelemetryPayload(0, 0, 0, 0, 32, SystemState.IDLE, ErrorCode.NONE, StatusFlags.PEN_DOWN, 0)))))
        fake.events.send(TransportEvent.BinaryMessage(MessageCodec.encode(UpstreamMessage.Telemetry(TelemetryPayload(1, 1500, 2500, 0, 32, SystemState.STREAMING, ErrorCode.NONE, StatusFlags.PEN_DOWN, 1000)))))
        runCurrent()
        assertEquals(ConnectionStatus.Connected, session.state.value.connectionStatus)
        assertEquals(1, session.inkStrokes.value.size)
        assertTrue(session.inkStrokes.value.first().penDown)
        assertEquals(15f, session.inkStrokes.value.first().x2Mm, 0.01f)
        session.clearInk()
        assertTrue(session.inkStrokes.value.isEmpty())
    }

    @Test
    fun authenticatesWithHmacChallengeOverSingleTransport() = runTest {
        val fake = FakePlotterTransport()
        val session = PlotterSessionManager(fake, FrameTapLogger(), backgroundScope, keepaliveIntervalMs = 60_000L)
        session.connect(PlotterTarget("10.0.2.2", 8080, "00112233445566778899AABBCCDDEEFF"))
        fake.events.send(TransportEvent.Opened)
        fake.events.send(TransportEvent.BinaryMessage(MessageCodec.encode(UpstreamMessage.AuthChallenge(AuthChallengePayload(0x0102030405060708L, 3600, 1, AuthMode.HMAC_SHA256)))))
        runCurrent()
        assertEquals(1, fake.sent.size)
        fake.events.send(TransportEvent.BinaryMessage(MessageCodec.encode(UpstreamMessage.AuthResult(AuthResultPayload(AuthStatus.OK, 1, 0, 3600)))))
        fake.events.send(TransportEvent.BinaryMessage(MessageCodec.encode(UpstreamMessage.ConfigReport(ConfigReportPayload(1, ProtocolContract.RING_BUFFER_CAPACITY, 1, 0x20000, 0x99, ConfigPayload.default())))))
        runCurrent()
        assertEquals(ConnectionStatus.Connected, session.state.value.connectionStatus)
    }

    @Test
    fun sameTargetReconnectPreservesRecoveryOnMatchingBootId() = runTest {
        val fake = FakePlotterTransport()
        val session = PlotterSessionManager(fake, FrameTapLogger(), backgroundScope, keepaliveIntervalMs = 60_000L)
        val target = PlotterTarget("10.0.2.2", 8080)
        session.connect(target)
        fake.events.send(TransportEvent.Opened)
        fake.events.send(TransportEvent.BinaryMessage(MessageCodec.encode(UpstreamMessage.ConfigReport(ConfigReportPayload(1, 32, 0, 0x20000, 0x10L, ConfigPayload.default())))))
        fake.events.send(TransportEvent.BinaryMessage(MessageCodec.encode(UpstreamMessage.Telemetry(TelemetryPayload(0, 0, 0, 500, 32, SystemState.IDLE, ErrorCode.NONE, 0, 0)))))
        runCurrent()

        val motions = listOf(
            MotionPayload(1L, MotionCmd.LINEAR_MOVE, 0, 1000, 0, 0, 1500),
            MotionPayload(2L, MotionCmd.LINEAR_MOVE, MotionFlags.END_JOB, 1000, 1000, 0, 1500)
        )
        session.startStream("job", motions, dryRun = false)
        runCurrent()
        fake.events.send(TransportEvent.BinaryMessage(MessageCodec.encode(UpstreamMessage.CmdAck(CmdAckPayload(0L, MsgType.SYSTEM.code, ErrorCode.NONE, 32, SystemState.STREAMING)))))
        fake.events.send(TransportEvent.BinaryMessage(MessageCodec.encode(UpstreamMessage.Telemetry(TelemetryPayload(0, 0, 0, 0, 32, SystemState.STREAMING, ErrorCode.NONE, 0, 1500)))))
        runCurrent()

        session.connect(target)
        assertTrue(session.streamState.value is StreamPhase.WaitingReconnect)
        fake.events.send(TransportEvent.Opened)
        fake.events.send(TransportEvent.BinaryMessage(MessageCodec.encode(UpstreamMessage.ConfigReport(ConfigReportPayload(1, 32, 0, 0x20000, 0x10L, ConfigPayload.default())))))
        runCurrent()
        assertTrue(session.state.value.canRecoverInterruptedJob)
    }

    @Test
    fun sameTargetReconnectAbortsOnBrownoutBootIdChange() = runTest {
        val fake = FakePlotterTransport()
        val session = PlotterSessionManager(fake, FrameTapLogger(), backgroundScope, keepaliveIntervalMs = 60_000L)
        val target = PlotterTarget("10.0.2.2", 8080)
        session.connect(target)
        fake.events.send(TransportEvent.Opened)
        fake.events.send(TransportEvent.BinaryMessage(MessageCodec.encode(UpstreamMessage.ConfigReport(ConfigReportPayload(1, 32, 0, 0x20000, 0x10L, ConfigPayload.default())))))
        runCurrent()

        session.startStream("job", listOf(MotionPayload(1L, MotionCmd.LINEAR_MOVE, MotionFlags.END_JOB, 1000, 0, 0, 1500)))
        runCurrent()
        fake.events.send(TransportEvent.BinaryMessage(MessageCodec.encode(UpstreamMessage.CmdAck(CmdAckPayload(0L, MsgType.SYSTEM.code, ErrorCode.NONE, 32, SystemState.STREAMING)))))
        fake.events.send(TransportEvent.BinaryMessage(MessageCodec.encode(UpstreamMessage.Telemetry(TelemetryPayload(0, 0, 0, 0, 32, SystemState.STREAMING, ErrorCode.NONE, 0, 1500)))))
        runCurrent()

        session.connect(target)
        fake.events.send(TransportEvent.Opened)
        fake.events.send(TransportEvent.BinaryMessage(MessageCodec.encode(UpstreamMessage.ConfigReport(ConfigReportPayload(1, 32, 0, 0x20000, 0x11L, ConfigPayload.default())))))
        runCurrent()
        assertFalse(session.state.value.canRecoverInterruptedJob)
        assertTrue(session.streamState.value is StreamPhase.BrownoutAborted)
    }

    @Test
    fun differentTargetConnectResetsInterruptedStream() = runTest {
        val fake = FakePlotterTransport()
        val session = PlotterSessionManager(fake, FrameTapLogger(), backgroundScope, keepaliveIntervalMs = 60_000L)
        session.connect(PlotterTarget("10.0.2.2", 8080))
        fake.events.send(TransportEvent.Opened)
        fake.events.send(TransportEvent.BinaryMessage(MessageCodec.encode(UpstreamMessage.ConfigReport(ConfigReportPayload(1, 32, 0, 0x20000, 0x10L, ConfigPayload.default())))))
        runCurrent()

        session.startStream("job", listOf(MotionPayload(1L, MotionCmd.LINEAR_MOVE, MotionFlags.END_JOB, 1000, 0, 0, 1500)))
        runCurrent()
        fake.events.send(TransportEvent.BinaryMessage(MessageCodec.encode(UpstreamMessage.CmdAck(CmdAckPayload(0L, MsgType.SYSTEM.code, ErrorCode.NONE, 32, SystemState.STREAMING)))))
        fake.events.send(TransportEvent.BinaryMessage(MessageCodec.encode(UpstreamMessage.Telemetry(TelemetryPayload(0, 0, 0, 0, 32, SystemState.STREAMING, ErrorCode.NONE, 0, 1500)))))
        runCurrent()

        session.connect(PlotterTarget("192.168.4.1", 8080))
        assertEquals(StreamPhase.Idle, session.streamState.value)
    }

    @Test
    fun motionStreamControllerEnforcesCreditGuardPauseAndComplete() = runTest {
        val controller = MotionStreamController()
        val motions = (1L..10L).map {
            MotionPayload(it, MotionCmd.LINEAR_MOVE, if (it == 10L) MotionFlags.END_JOB else 0, 100, 100, 0, 1500)
        }
        var telem = TelemetryPayload(0, 0, 0, 0, 4, SystemState.STREAMING, ErrorCode.NONE, 0, 0)
        val batches = mutableListOf<ByteArray>()

        val job = launch {
            controller.streamNewJob(
                jobName = "credit_test",
                motions = motions,
                dryRun = false,
                bootId = 0x10L,
                isConnected = { true },
                telemetryProvider = { telem },
                sendBeginJob = { ErrorCode.NONE },
                sendRawBatch = { wire ->
                    val count = wire.size / 19
                    batches.add(wire)
                    telem = telem.copy(freeSlots = (telem.freeSlots - count).coerceAtLeast(0))
                    true
                }
            )
        }

        advanceTimeBy(45L)
        runCurrent()
        assertEquals(0, batches.size)

        telem = telem.copy(freeSlots = 10)
        advanceTimeBy(20L)
        runCurrent()
        assertEquals(1, batches.size)
        assertEquals(8 * 19, batches[0].size)

        telem = telem.copy(state = SystemState.HOLD_PAUSED, lastAckSeq = 5L)
        advanceTimeBy(20L)
        runCurrent()
        assertTrue(controller.state.value is StreamPhase.Paused)

        telem = telem.copy(state = SystemState.STREAMING, lastAckSeq = 8L, freeSlots = 32)
        advanceTimeBy(20L)
        runCurrent()
        assertEquals(2, batches.size)
        assertEquals(2 * 19, batches[1].size)

        telem = telem.copy(state = SystemState.IDLE, lastAckSeq = 10L, freeSlots = 32)
        advanceTimeBy(20L)
        runCurrent()
        assertEquals(StreamPhase.Completed("credit_test", 10), controller.state.value)
        job.join()
    }
}