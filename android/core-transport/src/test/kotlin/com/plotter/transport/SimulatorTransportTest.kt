package com.plotter.transport

import app.cash.turbine.test
import com.plotter.protocol.AuthStatus
import com.plotter.protocol.DownstreamMessage
import com.plotter.protocol.ErrorCode
import com.plotter.protocol.MessageCodec
import com.plotter.protocol.MessageDecodeResult
import com.plotter.protocol.MotionCmd
import com.plotter.protocol.MotionFlags
import com.plotter.protocol.MotionPayload
import com.plotter.protocol.PingPayload
import com.plotter.protocol.PlotterAuth
import com.plotter.protocol.PltFileCodec
import com.plotter.protocol.ProtocolContract
import com.plotter.protocol.SystemAction
import com.plotter.protocol.SystemPayload
import com.plotter.protocol.UpstreamMessage
import com.plotter.simulator.FirmwareProfile
import com.plotter.simulator.SimulatorSettings
import com.plotter.simulator.VirtualEsp32Machine
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SimulatorTransportTest {
    private fun decode(event: TransportEvent): UpstreamMessage {
        val raw = (event as TransportEvent.BinaryMessage).bytes
        return (MessageCodec.decodeUpstream(raw) as MessageDecodeResult.Success).message
    }

    @Test
    fun coreSessionOpensStreamsTelemetryAndDrawsInk() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val transport = SimulatorTransport(VirtualEsp32Machine(), dispatcher)
        transport.setSpeed(SimSpeed.INSTANT)

        transport.openSession(PlotterTarget.Simulator()).test {
            assertEquals(TransportEvent.Opened, awaitItem())
            assertTrue(decode(awaitItem()) is UpstreamMessage.ConfigReport)
            assertTrue(decode(awaitItem()) is UpstreamMessage.Telemetry)

            assertTrue(transport.sendBinary(MessageCodec.encode(DownstreamMessage.System(SystemPayload(SystemAction.BEGIN_JOB, 0)))))
            val ack = decode(awaitItem()) as UpstreamMessage.CmdAck
            assertEquals(ErrorCode.NONE, ack.payload.errorCode)
            assertTrue(decode(awaitItem()) is UpstreamMessage.Telemetry)

            transport.sendBinary(MessageCodec.encode(DownstreamMessage.Motion(MotionPayload(1L, MotionCmd.PEN_DOWN, 0, targetZ = 0))))
            transport.sendBinary(
                MessageCodec.encode(
                    DownstreamMessage.Motion(MotionPayload(2L, MotionCmd.LINEAR_MOVE, MotionFlags.END_JOB, targetX = 2000, targetY = 0, targetZ = 0))
                )
            )
            advanceTimeBy(150L)
            runCurrent()

            assertTrue(transport.inkStrokes.value.any { it.isPenDown })
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun fullProfileAuthenticatesOverWsAndHttp() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val settings = SimulatorSettings(profile = FirmwareProfile.FULL)
        val transport = SimulatorTransport(VirtualEsp32Machine(settings) { 0x0102030405060708L }, dispatcher)

        val unauthList = transport.listFiles(PlotterTarget.Simulator(secretHex = null))
        assertTrue(unauthList is HttpResult.Failure)
        assertEquals(401, (unauthList as HttpResult.Failure).statusCode)

        val plt = PltFileCodec.encodeMessages(
            listOf(DownstreamMessage.Motion(MotionPayload(1L, MotionCmd.DWELL, MotionFlags.END_JOB, stepDelayUs = 5))),
            boundsX = 100,
            boundsY = 100
        )
        val authedTarget = PlotterTarget.Simulator(secretHex = settings.secretHex)
        assertTrue(transport.uploadFile(authedTarget, "demo.plt", plt) is HttpResult.Success)
        val files = (transport.listFiles(authedTarget) as HttpResult.Success).data
        assertEquals(1, files.size)
        assertEquals("demo.plt", files[0].name)

        transport.openSession(authedTarget).test {
            assertEquals(TransportEvent.Opened, awaitItem())
            val ch = (decode(awaitItem()) as UpstreamMessage.AuthChallenge).payload
            val hs = PlotterAuth.buildHandshake(settings.secretBytes(), ch.serverChallenge, 0x11223344L)
            transport.sendBinary(MessageCodec.encode(DownstreamMessage.AuthHandshake(hs)))
            val authRes = (decode(awaitItem()) as UpstreamMessage.AuthResult).payload
            assertEquals(AuthStatus.OK, authRes.status)
            assertTrue(decode(awaitItem()) is UpstreamMessage.ConfigReport)
            assertTrue(decode(awaitItem()) is UpstreamMessage.Telemetry)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun busyClientAndBrownoutCloseSessionCleanly() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val transport = SimulatorTransport(VirtualEsp32Machine(), dispatcher)

        transport.setForceClientBusy(true)
        transport.openSession(PlotterTarget.Simulator()).test {
            assertEquals(TransportEvent.Opened, awaitItem())
            val ack = (decode(awaitItem()) as UpstreamMessage.CmdAck).payload
            assertEquals(ErrorCode.CLIENT_BUSY, ack.errorCode)
            assertEquals(TransportEvent.Closed(ProtocolContract.WS_CLOSE_CLIENT_BUSY, "busy"), awaitItem())
            awaitComplete()
        }

        transport.setForceClientBusy(false)
        transport.openSession(PlotterTarget.Simulator()).test {
            assertEquals(TransportEvent.Opened, awaitItem())
            awaitItem()
            awaitItem()
            transport.injectBrownout()
            assertEquals(TransportEvent.Closed(1001, "brownout"), awaitItem())
            awaitComplete()
        }
    }

    @Test
    fun frameTapLoggerRecordsDecodedTxRxAndFlagsCorruptCrc() {
        val logger = FrameTapLogger(maxEntries = 10) { 1000L }
        val pingWire = MessageCodec.encode(DownstreamMessage.Ping(PingPayload(5L, 999L)))
        logger.record(WireDirection.TX, pingWire)

        val badRx = MessageCodec.encode(
            UpstreamMessage.CmdAck(
                com.plotter.protocol.CmdAckPayload(0L, 0x04, ErrorCode.NONE, 32, com.plotter.protocol.SystemState.IDLE)
            )
        ).apply { this[lastIndex] = (this[lastIndex].toInt() xor 0xFF).toByte() }
        logger.record(WireDirection.RX, badRx)

        val entries = logger.entries.value
        assertEquals(2, entries.size)
        assertEquals("PING #5", entries[0].summary)
        assertTrue(entries[0].crcValid)
        assertFalse(entries[1].crcValid)
        assertEquals("INVALID_CHECKSUM", entries[1].summary)
    }
}