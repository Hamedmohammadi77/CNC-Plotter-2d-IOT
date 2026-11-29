package com.plotter.simulator

import com.plotter.protocol.ArcPayload
import com.plotter.protocol.AuthStatus
import com.plotter.protocol.ConfigFlags
import com.plotter.protocol.ConfigPayload
import com.plotter.protocol.DeviceInfoDto
import com.plotter.protocol.DownstreamMessage
import com.plotter.protocol.ErrorCode
import com.plotter.protocol.FrameCodec
import com.plotter.protocol.MessageCodec
import com.plotter.protocol.MessageDecodeResult
import com.plotter.protocol.MotionCmd
import com.plotter.protocol.MotionFlags
import com.plotter.protocol.MotionPayload
import com.plotter.protocol.MsgType
import com.plotter.protocol.PingPayload
import com.plotter.protocol.PlotterAuth
import com.plotter.protocol.PlotterJson
import com.plotter.protocol.PltFileCodec
import com.plotter.protocol.ProtocolContract
import com.plotter.protocol.SystemAction
import com.plotter.protocol.SystemPayload
import com.plotter.protocol.SystemState
import com.plotter.protocol.UpstreamMessage
import com.plotter.protocol.WifiConfigPayload
import com.plotter.protocol.WifiFlags
import com.plotter.protocol.WifiMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VirtualEsp32MachineTest {
    private fun decodeUpstream(events: List<SimulatorEvent>): List<UpstreamMessage> =
        events.filterIsInstance<SimulatorEvent.UpstreamFrame>().map {
            (MessageCodec.decodeUpstream(it.rawBytes) as MessageDecodeResult.Success).message
        }

    @Test
    fun coreProfileConnectEmitsConfigReportAndTelemetry() {
        val machine = VirtualEsp32Machine(SimulatorSettings(profile = FirmwareProfile.CORE))
        val msgs = decodeUpstream(machine.onClientConnect())
        assertEquals(2, msgs.size)
        assertTrue(msgs[0] is UpstreamMessage.ConfigReport)
        assertTrue(msgs[1] is UpstreamMessage.Telemetry)
        assertEquals(machine.bootId, (msgs[0] as UpstreamMessage.ConfigReport).payload.bootId)
    }

    @Test
    fun fullProfileRequiresHmacAuthBeforeControlCommands() {
        val settings = SimulatorSettings(profile = FirmwareProfile.FULL)
        val machine = VirtualEsp32Machine(settings) { 0x0102030405060708L }

        val connectMsgs = decodeUpstream(machine.onClientConnect())
        assertEquals(1, connectMsgs.size)
        val challenge = (connectMsgs[0] as UpstreamMessage.AuthChallenge).payload

        val blocked = decodeUpstream(
            machine.receiveClientBytes(MessageCodec.encode(DownstreamMessage.System(SystemPayload(SystemAction.PEN_UP))))
        )
        assertEquals(ErrorCode.AUTH_REQUIRED, (blocked[0] as UpstreamMessage.CmdAck).payload.errorCode)

        val pingReply = decodeUpstream(
            machine.receiveClientBytes(MessageCodec.encode(DownstreamMessage.Ping(PingPayload(1L, 100L))))
        )
        assertTrue(pingReply[0] is UpstreamMessage.Pong)

        val hs = PlotterAuth.buildHandshake(settings.secretBytes(), challenge.serverChallenge, 0x11223344L)
        val authEvents = decodeUpstream(machine.receiveClientBytes(MessageCodec.encode(DownstreamMessage.AuthHandshake(hs))))
        assertEquals(3, authEvents.size)
        assertEquals(AuthStatus.OK, (authEvents[0] as UpstreamMessage.AuthResult).payload.status)
        assertTrue(authEvents[1] is UpstreamMessage.ConfigReport)
        assertTrue(authEvents[2] is UpstreamMessage.Telemetry)
    }

    @Test
    fun batchMotionStreamDrawsInkAndEmits20HzTelemetry() {
        val machine = VirtualEsp32Machine()
        machine.onClientConnect()

        val begin = decodeUpstream(
            machine.receiveClientBytes(MessageCodec.encode(DownstreamMessage.System(SystemPayload(SystemAction.BEGIN_JOB, 0))))
        )
        assertEquals(ErrorCode.NONE, (begin[0] as UpstreamMessage.CmdAck).payload.errorCode)

        val batch = FrameCodec.encodeBatch(
            listOf(
                MessageCodec.toFrame(DownstreamMessage.Motion(MotionPayload(1L, MotionCmd.PEN_DOWN, 0, targetZ = 0))),
                MessageCodec.toFrame(DownstreamMessage.Motion(MotionPayload(2L, MotionCmd.LINEAR_MOVE, MotionFlags.END_JOB, targetX = 1000, targetY = 0, targetZ = 0)))
            )
        )
        assertTrue(machine.receiveClientBytes(batch).isEmpty())

        val t1 = decodeUpstream(machine.advanceMs(50L))
        assertEquals(1, t1.size)
        assertTrue(t1[0] is UpstreamMessage.Telemetry)

        val t2 = decodeUpstream(machine.advanceMs(15_000L))
        val lastTelem = (t2.last() as UpstreamMessage.Telemetry).payload
        assertEquals(SystemState.IDLE, lastTelem.state)
        assertEquals(2L, lastTelem.lastAckSeq)
        assertTrue(machine.inkRecorder.inkStrokeCount() >= 1)
    }

    @Test
    fun arcAndUnknownMsgReturnUnsupportedErrorAck() {
        val machine = VirtualEsp32Machine()
        machine.onClientConnect()

        val arcReply = decodeUpstream(
            machine.receiveClientBytes(
                MessageCodec.encode(
                    DownstreamMessage.Arc(ArcPayload(seqId = 7L, endX = 1000, endY = 1000, centerDx = 500, centerDy = 0))
                )
            )
        )
        val arcAck = (arcReply[0] as UpstreamMessage.CmdAck).payload
        assertEquals(7L, arcAck.refSeqId)
        assertEquals(MsgType.ARC.code, arcAck.ackedMsgType)
        assertEquals(ErrorCode.UNSUPPORTED_MSG, arcAck.errorCode)

        val unknownWire = FrameCodec.encode(ProtocolContract.MAGIC_DOWNSTREAM, 0x7A, byteArrayOf(1, 2))
        val unkAck = (decodeUpstream(machine.receiveClientBytes(unknownWire))[0] as UpstreamMessage.CmdAck).payload
        assertEquals(0x7A, unkAck.ackedMsgType)
        assertEquals(ErrorCode.UNSUPPORTED_MSG, unkAck.errorCode)
    }

    @Test
    fun commTimeoutAfter3000msPausesStreamingWithError() {
        val machine = VirtualEsp32Machine()
        machine.onClientConnect()
        machine.receiveClientBytes(MessageCodec.encode(DownstreamMessage.System(SystemPayload(SystemAction.BEGIN_JOB, 0))))
        machine.receiveClientBytes(
            MessageCodec.encode(DownstreamMessage.Motion(MotionPayload(1L, MotionCmd.LINEAR_MOVE, 0, targetX = 8000, targetY = 0, targetZ = 0)))
        )

        val events = decodeUpstream(machine.advanceMs(3100L))
        val telem = (events.last() as UpstreamMessage.Telemetry).payload
        assertEquals(SystemState.HOLD_PAUSED, telem.state)
        assertEquals(ErrorCode.COMM_TIMEOUT, telem.errorCode)
    }

    @Test
    fun brownoutChangesBootIdAndRevertsNonPersistedConfig() {
        val machine = VirtualEsp32Machine()
        val oldBootId = machine.bootId
        machine.onClientConnect()

        val ramOnly = ConfigPayload.default().copy(flags = ConfigFlags.APPLY_NOW, maxTravelX = 8000)
        machine.receiveClientBytes(MessageCodec.encode(DownstreamMessage.ConfigSet(ramOnly)))
        assertEquals(8000, machine.mechanics.config.maxTravelX)

        val events = machine.injectBrownout()
        assertTrue(events.any { it is SimulatorEvent.SocketClosed && it.reason == "brownout" })
        assertNotEquals(oldBootId, machine.bootId)
        assertFalse(machine.isClientConnected)
        assertEquals(10000, machine.mechanics.config.maxTravelX)
    }

    @Test
    fun clientBusyReturns4001AndCorruptCrcInjectionFailsChecksum() {
        val machine = VirtualEsp32Machine()
        machine.forceClientBusy = true
        val busyEvents = machine.onClientConnect()
        val ack = (decodeUpstream(busyEvents)[0] as UpstreamMessage.CmdAck).payload
        assertEquals(ErrorCode.CLIENT_BUSY, ack.errorCode)
        assertEquals(
            SimulatorEvent.SocketClosed(ProtocolContract.WS_CLOSE_CLIENT_BUSY, "busy"),
            busyEvents.last()
        )

        machine.forceClientBusy = false
        machine.onClientConnect()
        machine.corruptNextUpstreamCrc = true
        val pongEvents = machine.receiveClientBytes(MessageCodec.encode(DownstreamMessage.Ping(PingPayload(1L, 0L))))
        val raw = (pongEvents[0] as SimulatorEvent.UpstreamFrame).rawBytes
        assertEquals(MessageDecodeResult.Failure(ErrorCode.INVALID_CHECKSUM), MessageCodec.decodeUpstream(raw))
    }

    @Test
    fun wifiConfigValidatesStaSsidAndDelaysReconnect400ms() {
        val machine = VirtualEsp32Machine()
        machine.onClientConnect()

        val invalid = decodeUpstream(
            machine.receiveClientBytes(
                MessageCodec.encode(DownstreamMessage.WifiConfig(WifiConfigPayload(WifiMode.STA_ONLY, WifiFlags.RECONNECT_NOW, "", "")))
            )
        )
        assertEquals(ErrorCode.INVALID_FRAME, (invalid[0] as UpstreamMessage.CmdAck).payload.errorCode)

        val valid = decodeUpstream(
            machine.receiveClientBytes(
                MessageCodec.encode(DownstreamMessage.WifiConfig(WifiConfigPayload(WifiMode.STA_ONLY, WifiFlags.RECONNECT_NOW, "HomeWiFi", "pass1234")))
            )
        )
        assertEquals(ErrorCode.NONE, (valid[0] as UpstreamMessage.CmdAck).payload.errorCode)
        assertTrue(machine.isClientConnected)

        machine.advanceMs(350L)
        assertTrue(machine.isClientConnected)

        val closed = machine.advanceMs(50L)
        assertFalse(machine.isClientConnected)
        assertTrue(closed.any { it is SimulatorEvent.SocketClosed && it.reason == "wifi_reconnect" })
    }

    @Test
    fun httpEndpointsUploadAndRunOfflinePltFile() {
        val settings = SimulatorSettings(profile = FirmwareProfile.FULL)
        val machine = VirtualEsp32Machine(settings)

        val infoResp = machine.httpGetInfo()
        assertEquals(200, infoResp.statusCode)
        val info = PlotterJson.instance.decodeFromString(DeviceInfoDto.serializer(), infoResp.bodyJson)
        assertEquals("cnc-plotter", info.name)
        assertTrue(info.authRequired)

        val plt = PltFileCodec.encodeMessages(
            listOf(
                DownstreamMessage.Motion(MotionPayload(1L, MotionCmd.PEN_DOWN, 0, targetZ = 0)),
                DownstreamMessage.Motion(MotionPayload(2L, MotionCmd.LINEAR_MOVE, MotionFlags.END_JOB, targetX = 1500, targetY = 1500, targetZ = 0))
            ),
            boundsX = 1500,
            boundsY = 1500
        )

        assertEquals(401, machine.httpUploadFile("test.plt", plt, authHeader = null).statusCode)
        assertEquals(200, machine.httpUploadFile("test.plt", plt, authHeader = settings.secretHex).statusCode)
        assertEquals(200, machine.httpRunFile("test.plt", authHeader = settings.secretHex).statusCode)

        machine.advanceMs(20_000L)
        assertEquals(SystemState.IDLE, machine.motion.state)
        assertEquals(2L, machine.motion.lastAckSeq)
        assertTrue(machine.inkRecorder.inkStrokeCount() >= 1)
    }
}