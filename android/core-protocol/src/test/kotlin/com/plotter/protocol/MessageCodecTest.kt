package com.plotter.protocol

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MessageCodecTest {
    @Test
    fun goldenFramesMatchViaTypedMessageCodec() {
        assertArrayEquals(
            byteArrayOf(0x55, 0xAA.toByte(), 0x05, 0x00, 0x3C),
            MessageCodec.encode(DownstreamMessage.ConfigGet)
        )
        assertArrayEquals(
            byteArrayOf(0x55, 0xAA.toByte(), 0x04, 0x02, 0x05, 0x00, 0x84.toByte()),
            MessageCodec.encode(DownstreamMessage.System(SystemPayload(SystemAction.EMERGENCY_STOP, 0)))
        )
        assertArrayEquals(
            byteArrayOf(0x55, 0xAA.toByte(), 0x0A, 0x04, 0x02, 0x00, 0x00, 0x00, 0x72),
            MessageCodec.encode(DownstreamMessage.PairRequest(PairRequestPayload(2, 0, 0)))
        )
        assertArrayEquals(
            byteArrayOf(0x55, 0xAA.toByte(), 0x04, 0x02, 0x0E, 0x00, 0x13),
            MessageCodec.encode(DownstreamMessage.System(SystemPayload(SystemAction.RESET_PAIRING, 0)))
        )
    }

    @Test
    fun allTenDownstreamMessagesMatchExactWireSizesAndRoundTrip() {
        val cases = listOf(
            DownstreamMessage.Motion(
                MotionPayload(0xFFFFFFFFL, MotionCmd.LINEAR_MOVE, MotionFlags.Z_FIRST or MotionFlags.END_JOB, ProtocolContract.COORD_UNCHANGED, 5000, ProtocolContract.Z_USE_DEFAULT, 65535)
            ) to 19,
            DownstreamMessage.Arc(
                ArcPayload(42L, ArcFlags.CLOCKWISE or ArcFlags.END_CONTOUR, 0, 2500, 7500, -40, -500, 300, 1500, 5)
            ) to 25,
            DownstreamMessage.Jog(JogPayload(-326, 1000, PlotterAxis.Y, JogFlags.BYPASS_LIMITS)) to 13,
            DownstreamMessage.System(SystemPayload(SystemAction.CAL_BEGIN, CalProbeMode.POS_X.code)) to 7,
            DownstreamMessage.ConfigGet to 5,
            DownstreamMessage.ConfigSet(
                ConfigPayload.default().copy(axisInvertMask = AxisInvertMask.INVERT_X or AxisInvertMask.SWAP_XY, zMinPos = -200, zMaxPos = 1000)
            ) to 41,
            DownstreamMessage.Ping(PingPayload(0x11223344L, 1_700_000_000_123L)) to 17,
            DownstreamMessage.AuthHandshake(AuthHandshakePayload(0x11223344L, ByteArray(32) { it.toByte() })) to 41,
            DownstreamMessage.WifiConfig(WifiConfigPayload(WifiMode.AP_STA, WifiFlags.PERSIST_NVS, "PlotterLab", "s3cr3t-pass")) to 105,
            DownstreamMessage.PairRequest(PairRequestPayload(2, 0, 0)) to 9
        )
        for ((msg, expectedSize) in cases) {
            val wire = MessageCodec.encode(msg)
            assertEquals(expectedSize, wire.size)
            assertEquals(MessageDecodeResult.Success(msg), MessageCodec.decodeDownstream(wire))
        }
    }

    @Test
    fun allEightUpstreamMessagesMatchExactWireSizesAndRoundTrip() {
        val cases = listOf(
            UpstreamMessage.Telemetry(
                TelemetryPayload(0x80000001L, 1234, 5678, -80, 28, SystemState.STREAMING, ErrorCode.SOFT_LIMIT_EXCEEDED, StatusFlags.COIL_X or StatusFlags.PEN_DOWN or StatusFlags.DRY_RUN, 1500)
            ) to 21,
            UpstreamMessage.CmdAck(CmdAckPayload(0L, 0, ErrorCode.CLIENT_BUSY, 32, SystemState.IDLE)) to 13,
            UpstreamMessage.ConfigReport(
                ConfigReportPayload(2, 32, FeatureFlags.FW_BACKLASH or FeatureFlags.TOFU_PAIRING or FeatureFlags.CAL_PROBE, 0x00020000L, 0xCAFEBABEL, ConfigPayload.default(), ReportFlags.PAIRED)
            ) to 57,
            UpstreamMessage.Pong(PongPayload(7L, 123456L, 987654L)) to 25,
            UpstreamMessage.AuthResult(AuthResultPayload(AuthStatus.OK, 2, 0, 3600L)) to 13,
            UpstreamMessage.AuthChallenge(AuthChallengePayload(0x0102030405060708L, 3600L, 2, AuthMode.HMAC_SHA256, 0)) to 21,
            UpstreamMessage.DebugTelem(DebugTelemPayload(245760L, 18, 425, 0x63, 0x01, 14, -58, ButtonMask.PAUSE_RESUME, DebugFlags.PAIRED or DebugFlags.CAL_ACTIVE, 7)) to 21,
            UpstreamMessage.PairResult(PairResultPayload(PairStatus.OK, 2, 0, 3600L, ByteArray(16) { it.toByte() })) to 29
        )
        for ((msg, expectedSize) in cases) {
            val wire = MessageCodec.encode(msg)
            assertEquals(expectedSize, wire.size)
            assertEquals(MessageDecodeResult.Success(msg), MessageCodec.decodeUpstream(wire))
        }
    }

    @Test
    fun motionPayloadMatchesLittleEndianByteOrder() {
        val wire = MessageCodec.encode(
            DownstreamMessage.Motion(MotionPayload(0x01020304L, MotionCmd.RAPID_MOVE, MotionFlags.Z_FIRST, 0x0403, -100, 500, 1000))
        )
        assertArrayEquals(
            byteArrayOf(0x04, 0x03, 0x02, 0x01, 0x02, 0x01, 0x03, 0x04, 0x9C.toByte(), 0xFF.toByte(), 0xF4.toByte(), 0x01, 0xE8.toByte(), 0x03),
            wire.copyOfRange(4, 18)
        )
    }

    @Test
    fun cmdAckWithZeroMsgTypeResolvesNullEnumSafely() {
        val ack = CmdAckPayload(0L, 0, ErrorCode.CLIENT_BUSY, 32, SystemState.IDLE)
        assertNull(ack.ackedType)
        val wire = MessageCodec.encode(UpstreamMessage.CmdAck(ack))
        assertEquals(MessageDecodeResult.Success(UpstreamMessage.CmdAck(ack)), MessageCodec.decodeUpstream(wire))
    }

    @Test
    fun calibrationQrParserIsIsolatedFromPairingQr() {
        val cal = CalibrationQrParser.parse("CAL|TL|120x120")
        assertEquals(CalibrationQrData(CalCorner.TL, 120, 120), cal)
        assertNull(CalibrationQrParser.parse("PLT1|192.168.4.1|8080|00112233445566778899AABBCCDDEEFF"))
        assertNull(PairingQrParser.parse("CAL|TL|120x120"))
    }

    @Test
    fun rejectsWrongLengthAndWrongDirectionAndPreservesUnsupportedType() {
        val shortMotion = FrameCodec.encode(ProtocolContract.MAGIC_DOWNSTREAM, MsgType.MOTION.code, ByteArray(10))
        assertEquals(MessageDecodeResult.Failure(ErrorCode.INVALID_FRAME), MessageCodec.decodeDownstream(shortMotion))
        val wrongDir = FrameCodec.encode(ProtocolContract.MAGIC_DOWNSTREAM, MsgType.TELEMETRY.code, ByteArray(16))
        assertEquals(MessageDecodeResult.Failure(ErrorCode.INVALID_FRAME), MessageCodec.decodeDownstream(wrongDir))
        val unknown = FrameCodec.encode(ProtocolContract.MAGIC_DOWNSTREAM, 0x7D, byteArrayOf(9, 8))
        assertEquals(MessageDecodeResult.Unsupported(0x7D, byteArrayOf(9, 8)), MessageCodec.decodeDownstream(unknown))
    }
}