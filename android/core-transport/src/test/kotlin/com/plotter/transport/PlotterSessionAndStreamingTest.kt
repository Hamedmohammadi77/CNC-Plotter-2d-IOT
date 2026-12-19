package com.plotter.transport

import com.plotter.protocol.AuthChallengePayload
import com.plotter.protocol.AuthMode
import com.plotter.protocol.AuthResultPayload
import com.plotter.protocol.AuthStatus
import com.plotter.protocol.ConfigPayload
import com.plotter.protocol.ConfigReportPayload
import com.plotter.protocol.DeviceInfoDto
import com.plotter.protocol.ErrorCode
import com.plotter.protocol.MessageCodec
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
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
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
        val d = StandardTestDispatcher(testScheduler)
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
}