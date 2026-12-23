package com.plotter.transport

import com.plotter.protocol.AuthChallengePayload
import com.plotter.protocol.CalProbeMode
import com.plotter.protocol.DebugTelemPayload
import com.plotter.protocol.AuthMode
import com.plotter.protocol.AuthResultPayload
import com.plotter.protocol.AuthStatus
import com.plotter.protocol.CmdAckPayload
import com.plotter.protocol.ConfigPayload
import com.plotter.protocol.ConfigReportPayload
import com.plotter.protocol.DeviceInfoDto
import com.plotter.protocol.DownstreamMessage
import com.plotter.protocol.ErrorCode
import com.plotter.protocol.MessageCodec
import com.plotter.protocol.MotionCmd
import com.plotter.protocol.MotionFlags
import com.plotter.protocol.MotionPayload
import com.plotter.protocol.PlotterAuth
import com.plotter.protocol.MsgType
import com.plotter.protocol.PairResultPayload
import com.plotter.protocol.PairStatus
import com.plotter.protocol.PltFileEntryDto
import com.plotter.protocol.ProtocolContract
import com.plotter.protocol.ReportFlags
import com.plotter.protocol.StatusFlags
import com.plotter.protocol.SystemState
import com.plotter.protocol.TelemetryPayload
import com.plotter.protocol.UpstreamMessage
import com.plotter.protocol.WifiConfigPayload
import com.plotter.protocol.WifiFlags
import com.plotter.protocol.WifiMode
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

private class FakePlotterTransport : PlotterTransport {
    val events = Channel<TransportEvent>(Channel.UNLIMITED)
    val sent = mutableListOf<ByteArray>()

    override fun openSession(target: PlotterTarget): Flow<TransportEvent> = events.receiveAsFlow()
    override suspend fun sendBinary(bytes: ByteArray): Boolean { sent.add(bytes); return true }
    override suspend fun closeSession() = Unit
    override suspend fun getDeviceInfo(target: PlotterTarget): HttpResult<DeviceInfoDto> =
        HttpResult.Success(DeviceInfoDto("esp32", ProtocolContract.PROTOCOL_VERSION, false, false, 0x20000L, 0x11L, 0, target.host, 1000L, 2000L))
    override suspend fun listFiles(target: PlotterTarget, includeMeta: Boolean): HttpResult<List<PltFileEntryDto>> =
        HttpResult.Success(emptyList())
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
        fake.events.send(TransportEvent.BinaryMessage(MessageCodec.encode(UpstreamMessage.ConfigReport(ConfigReportPayload(2, 32, 0, 0x20000, 0x42, ConfigPayload.default())))))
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
    fun tofuPairsOnUnpairedChallengeAndStoresSecret() = runTest {
        val fake = FakePlotterTransport()
        var savedSecret: String? = null
        val session = PlotterSessionManager(
            fake, FrameTapLogger(), backgroundScope, keepaliveIntervalMs = 60_000L,
            onSecretPaired = { _, hex -> savedSecret = hex }
        )
        session.connect(PlotterTarget("192.168.4.1", 8080))
        fake.events.send(TransportEvent.Opened)
        fake.events.send(TransportEvent.BinaryMessage(MessageCodec.encode(UpstreamMessage.AuthChallenge(AuthChallengePayload(0L, 3600L, 2, AuthMode.TOFU_UNPAIRED)))))
        runCurrent()
        assertEquals(1, fake.sent.size)
        val secret = ByteArray(16) { (it + 1).toByte() }
        fake.events.send(TransportEvent.BinaryMessage(MessageCodec.encode(UpstreamMessage.PairResult(PairResultPayload(PairStatus.OK, 2, 0, 3600L, secret)))))
        fake.events.send(TransportEvent.BinaryMessage(MessageCodec.encode(UpstreamMessage.ConfigReport(ConfigReportPayload(2, 32, 0, 0x20000, 0x55L, ConfigPayload.default(), ReportFlags.PAIRED)))))
        runCurrent()
        assertEquals("0102030405060708090A0B0C0D0E0F10", savedSecret)
        assertTrue(session.state.value.isPaired)
        assertEquals(ConnectionStatus.Connected, session.state.value.connectionStatus)
    }

    @Test
    fun authenticatesWithHmacChallengeOverSingleTransport() = runTest {
        val fake = FakePlotterTransport()
        val session = PlotterSessionManager(fake, FrameTapLogger(), backgroundScope, keepaliveIntervalMs = 60_000L)
        session.connect(PlotterTarget("10.0.2.2", 8080, "00112233445566778899AABBCCDDEEFF"))
        fake.events.send(TransportEvent.Opened)
        fake.events.send(TransportEvent.BinaryMessage(MessageCodec.encode(UpstreamMessage.AuthChallenge(AuthChallengePayload(0x0102030405060708L, 3600, 2, AuthMode.HMAC_SHA256)))))
        runCurrent()
        assertEquals(1, fake.sent.size)
        fake.events.send(TransportEvent.BinaryMessage(MessageCodec.encode(UpstreamMessage.AuthResult(AuthResultPayload(AuthStatus.OK, 2, 0, 3600)))))
        fake.events.send(TransportEvent.BinaryMessage(MessageCodec.encode(UpstreamMessage.ConfigReport(ConfigReportPayload(2, ProtocolContract.RING_BUFFER_CAPACITY, 1, 0x20000, 0x99, ConfigPayload.default(), ReportFlags.PAIRED)))))
        runCurrent()
        assertEquals(ConnectionStatus.Connected, session.state.value.connectionStatus)
    }

    @Test
    fun redactsSecretsInFrameTapLoggerAndSupportsDevUnmask() {
        val tap = FrameTapLogger(redactSecrets = true)
        val wifiWire = MessageCodec.encode(DownstreamMessage.WifiConfig(WifiConfigPayload(WifiMode.STA_ONLY, WifiFlags.PERSIST_NVS, "LabWifi", "SuperSecretPw")))
        val authWire = MessageCodec.encode(DownstreamMessage.AuthHandshake(PlotterAuth.buildHandshake(ByteArray(16) { 0x11 }, 1L, 0x12345678L)))
        val pairWire = MessageCodec.encode(UpstreamMessage.PairResult(PairResultPayload(PairStatus.OK, 2, 0, 3600L, ByteArray(16) { 0xAB.toByte() })))
        tap.record(WireDirection.TX, wifiWire)
        tap.record(WireDirection.TX, authWire)
        tap.record(WireDirection.RX, pairWire)
        val entries = tap.entries.value
        assertEquals(3, entries.size)
        assertTrue(entries[0].summary.contains("[REDACTED]"))
        assertFalse(entries[0].summary.contains("SuperSecretPw"))
        assertTrue(entries[1].rawHex.contains("[REDACTED]"))
        assertTrue(entries[2].rawHex.contains("[REDACTED]"))
        assertEquals("[REDACTED]", tap.redactHttpHeader("X-Plotter-Auth", "001122"))

        tap.redactSecrets = false
        tap.record(WireDirection.TX, wifiWire)
        assertTrue(tap.entries.value.last().summary.contains("SuperSecretPw"))
        // Turning redaction back on must purge previously logged unmasked secrets from RAM
        tap.redactSecrets = true
        assertFalse(tap.entries.value.any { it.summary.contains("SuperSecretPw") })
    }

    @Test
    fun persistsAndRestoresActiveQueueAcrossProcessDeathForSavedTarget() = runTest {
        val f = File.createTempFile("plotter_q", ".bin")
        f.delete()
        val io = StandardTestDispatcher(testScheduler)
        try {
            val c1 = MotionStreamController(f, ioDispatcher = io)
            val motions = listOf(
                MotionPayload(1L, MotionCmd.LINEAR_MOVE, 0, 1000, 0, 0, 1500),
                MotionPayload(2L, MotionCmd.LINEAR_MOVE, MotionFlags.END_JOB, 1000, 1000, 0, 1500)
            )
            val j = launch {
                c1.streamNewJob("persist_job", motions, false, 0x42L, { true }, { TelemetryPayload(0, 0, 0, 0, 32, SystemState.HOLD_PAUSED, ErrorCode.NONE, 0, 0) }, { ErrorCode.NONE }, { true }, "192.168.137.1", 8080)
            }
            advanceTimeBy(30L); runCurrent()
            j.cancel()
            assertTrue(f.exists())
            val c2 = MotionStreamController(f, ioDispatcher = io)
            c2.restorePersistedQueueAsync()
            assertTrue(c2.hasRecoverableJob())
            assertTrue(c2.matchesTarget("192.168.137.1", 8080))
            assertFalse(c2.matchesTarget("192.168.4.1", 8080))
            assertTrue(c2.state.value is StreamPhase.WaitingReconnect)

            val fake = FakePlotterTransport()
            val restarted = PlotterSessionManager(fake, FrameTapLogger(), backgroundScope, keepaliveIntervalMs = 60_000L, queueFile = f, ioDispatcher = io)
            restarted.connect(PlotterTarget("192.168.137.1", 8080))
            fake.events.send(TransportEvent.Opened)
            fake.events.send(TransportEvent.BinaryMessage(MessageCodec.encode(UpstreamMessage.ConfigReport(ConfigReportPayload(2, 32, 0, 0x20000, 0x42L, ConfigPayload.default())))))
            runCurrent()
            assertTrue(restarted.state.value.canRecoverInterruptedJob)
        } finally {
            f.delete()
        }
    }

    @Test
    fun preservesKeystoreErrorClearsStaleCalSeqAndWaitsForTelemetryOnRecovery() = runTest {
        val fake = FakePlotterTransport()
        val io = StandardTestDispatcher(testScheduler)
        val session = PlotterSessionManager(
            fake, FrameTapLogger(), backgroundScope, keepaliveIntervalMs = 60_000L,
            onSecretPaired = { _, _ -> throw IllegalStateException("Keystore unavailable") },
            ioDispatcher = io
        )
        session.connect(PlotterTarget("192.168.4.1", 8080))
        fake.events.send(TransportEvent.Opened)
        fake.events.send(TransportEvent.BinaryMessage(MessageCodec.encode(UpstreamMessage.AuthChallenge(AuthChallengePayload(0L, 3600L, 2, AuthMode.TOFU_UNPAIRED)))))
        fake.events.send(TransportEvent.BinaryMessage(MessageCodec.encode(UpstreamMessage.PairResult(PairResultPayload(PairStatus.OK, 2, 0, 3600L, ByteArray(16) { 0x05 })))))
        fake.events.send(TransportEvent.BinaryMessage(MessageCodec.encode(UpstreamMessage.ConfigReport(ConfigReportPayload(2, 32, 0, 0x20000, 0x77L, ConfigPayload.default(), ReportFlags.PAIRED)))))
        fake.events.send(TransportEvent.BinaryMessage(MessageCodec.encode(UpstreamMessage.DebugTelem(DebugTelemPayload(1000L, 5, 350, 0, 0, 0, -50, 0, 0, 8)))))
        runCurrent()
        assertEquals("Keystore unavailable", session.state.value.lastErrorMessage)
        assertEquals(8, session.state.value.debugTelemetry?.calStepSeq)

        val calJob = launch { session.calBegin(CalProbeMode.POS_X) }
        runCurrent()
        fake.events.send(TransportEvent.BinaryMessage(MessageCodec.encode(UpstreamMessage.CmdAck(CmdAckPayload(0L, MsgType.SYSTEM.code, ErrorCode.NONE, 32, SystemState.CALIBRATING)))))
        runCurrent()
        calJob.join()
        assertEquals(null, session.state.value.debugTelemetry)

        val c = MotionStreamController(null, ioDispatcher = io)
        var telem: TelemetryPayload? = null
        val sJob = launch {
            c.streamNewJob("r_job", listOf(MotionPayload(1L, MotionCmd.LINEAR_MOVE, MotionFlags.END_JOB, 1000, 0, 0, 1500)), false, 0x10L, { true }, { TelemetryPayload(0, 0, 0, 0, 32, SystemState.HOLD_PAUSED, ErrorCode.NONE, 0, 0) }, { ErrorCode.NONE }, { true })
        }
        advanceTimeBy(30L); runCurrent()
        sJob.cancel()
        c.onDisconnected()
        val recJob = launch {
            val retryable = c.recoverInterruptedJob(0x10L, { true }, { telem }, { ErrorCode.NONE }, { ErrorCode.NONE }, { true })
            assertFalse(retryable)
        }
        advanceTimeBy(60L); runCurrent()
        telem = TelemetryPayload(1L, 1000, 0, 0, 32, SystemState.HOLD_PAUSED, ErrorCode.NONE, 0, 0)
        advanceTimeBy(60L); runCurrent()
        assertEquals(StreamPhase.Completed("r_job", 1), c.state.value)
        recJob.join()
    }

    @Test
    fun sameTargetReconnectPreservesRecoveryOnMatchingBootId() = runTest {
        val fake = FakePlotterTransport()
        val session = PlotterSessionManager(fake, FrameTapLogger(), backgroundScope, keepaliveIntervalMs = 60_000L)
        val target = PlotterTarget("10.0.2.2", 8080)
        session.connect(target)
        fake.events.send(TransportEvent.Opened)
        fake.events.send(TransportEvent.BinaryMessage(MessageCodec.encode(UpstreamMessage.ConfigReport(ConfigReportPayload(2, 32, 0, 0x20000, 0x10L, ConfigPayload.default())))))
        fake.events.send(TransportEvent.BinaryMessage(MessageCodec.encode(UpstreamMessage.Telemetry(TelemetryPayload(0, 0, 0, 500, 32, SystemState.IDLE, ErrorCode.NONE, 0, 0)))))
        runCurrent()
        val motions = listOf(MotionPayload(1L, MotionCmd.LINEAR_MOVE, 0, 1000, 0, 0, 1500), MotionPayload(2L, MotionCmd.LINEAR_MOVE, MotionFlags.END_JOB, 1000, 1000, 0, 1500))
        session.startStream("job", motions, dryRun = false); runCurrent()
        fake.events.send(TransportEvent.BinaryMessage(MessageCodec.encode(UpstreamMessage.CmdAck(CmdAckPayload(0L, MsgType.SYSTEM.code, ErrorCode.NONE, 32, SystemState.STREAMING)))))
        fake.events.send(TransportEvent.BinaryMessage(MessageCodec.encode(UpstreamMessage.Telemetry(TelemetryPayload(0, 0, 0, 0, 32, SystemState.STREAMING, ErrorCode.NONE, 0, 1500)))))
        runCurrent()
        session.connect(target)
        assertTrue(session.streamState.value is StreamPhase.WaitingReconnect)
        fake.events.send(TransportEvent.Opened)
        fake.events.send(TransportEvent.BinaryMessage(MessageCodec.encode(UpstreamMessage.ConfigReport(ConfigReportPayload(2, 32, 0, 0x20000, 0x10L, ConfigPayload.default())))))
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
        fake.events.send(TransportEvent.BinaryMessage(MessageCodec.encode(UpstreamMessage.ConfigReport(ConfigReportPayload(2, 32, 0, 0x20000, 0x10L, ConfigPayload.default())))))
        runCurrent()
        session.startStream("job", listOf(MotionPayload(1L, MotionCmd.LINEAR_MOVE, MotionFlags.END_JOB, 1000, 0, 0, 1500))); runCurrent()
        fake.events.send(TransportEvent.BinaryMessage(MessageCodec.encode(UpstreamMessage.CmdAck(CmdAckPayload(0L, MsgType.SYSTEM.code, ErrorCode.NONE, 32, SystemState.STREAMING)))))
        fake.events.send(TransportEvent.BinaryMessage(MessageCodec.encode(UpstreamMessage.Telemetry(TelemetryPayload(0, 0, 0, 0, 32, SystemState.STREAMING, ErrorCode.NONE, 0, 1500)))))
        runCurrent()
        session.connect(target)
        fake.events.send(TransportEvent.Opened)
        fake.events.send(TransportEvent.BinaryMessage(MessageCodec.encode(UpstreamMessage.ConfigReport(ConfigReportPayload(2, 32, 0, 0x20000, 0x11L, ConfigPayload.default())))))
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
        fake.events.send(TransportEvent.BinaryMessage(MessageCodec.encode(UpstreamMessage.ConfigReport(ConfigReportPayload(2, 32, 0, 0x20000, 0x10L, ConfigPayload.default())))))
        runCurrent()
        session.startStream("job", listOf(MotionPayload(1L, MotionCmd.LINEAR_MOVE, MotionFlags.END_JOB, 1000, 0, 0, 1500))); runCurrent()
        fake.events.send(TransportEvent.BinaryMessage(MessageCodec.encode(UpstreamMessage.CmdAck(CmdAckPayload(0L, MsgType.SYSTEM.code, ErrorCode.NONE, 32, SystemState.STREAMING)))))
        fake.events.send(TransportEvent.BinaryMessage(MessageCodec.encode(UpstreamMessage.Telemetry(TelemetryPayload(0, 0, 0, 0, 32, SystemState.STREAMING, ErrorCode.NONE, 0, 1500)))))
        runCurrent()
        session.connect(PlotterTarget("192.168.4.1", 8080))
        assertEquals(StreamPhase.Idle, session.streamState.value)
    }

    @Test
    fun motionStreamControllerEnforcesCreditGuardPauseAndComplete() = runTest {
        val controller = MotionStreamController()
        val motions = (1L..10L).map { MotionPayload(it, MotionCmd.LINEAR_MOVE, if (it == 10L) MotionFlags.END_JOB else 0, 100, 100, 0, 1500) }
        var telem = TelemetryPayload(0, 0, 0, 0, 4, SystemState.STREAMING, ErrorCode.NONE, 0, 0)
        val batches = mutableListOf<ByteArray>()
        val job = launch {
            controller.streamNewJob("credit_test", motions, false, 0x10L, { true }, { telem }, { ErrorCode.NONE }, { wire ->
                batches.add(wire); telem = telem.copy(freeSlots = (telem.freeSlots - (wire.size / 19)).coerceAtLeast(0)); true
            })
        }
        advanceTimeBy(45L); runCurrent(); assertEquals(0, batches.size)
        telem = telem.copy(freeSlots = 10); advanceTimeBy(20L); runCurrent()
        assertEquals(1, batches.size); assertEquals(8 * 19, batches[0].size)
        telem = telem.copy(state = SystemState.HOLD_PAUSED, lastAckSeq = 5L); advanceTimeBy(20L); runCurrent()
        assertTrue(controller.state.value is StreamPhase.Paused)
        telem = telem.copy(state = SystemState.STREAMING, lastAckSeq = 8L, freeSlots = 32); advanceTimeBy(20L); runCurrent()
        assertEquals(2, batches.size); assertEquals(2 * 19, batches[1].size)
        telem = telem.copy(state = SystemState.IDLE, lastAckSeq = 10L, freeSlots = 32); advanceTimeBy(20L); runCurrent()
        assertEquals(StreamPhase.Completed("credit_test", 10), controller.state.value)
        job.join()
    }
}