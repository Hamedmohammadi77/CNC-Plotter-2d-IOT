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
    }

    @Test
    fun allNineDownstreamMessagesMatchExactWireSizesAndRoundTrip() {
        val cases = listOf(
            DownstreamMessage.Motion(
                MotionPayload(
                    seqId = 0xFFFFFFFFL,
                    cmd = MotionCmd.LINEAR_MOVE,
                    flags = MotionFlags.Z_FIRST or MotionFlags.END_JOB,
                    targetX = ProtocolContract.COORD_UNCHANGED,
                    targetY = 5000,
                    targetZ = ProtocolContract.Z_USE_DEFAULT,
                    stepDelayUs = 65535
                )
            ) to 19,
            DownstreamMessage.Arc(
                ArcPayload(
                    seqId = 42L,
                    flags = ArcFlags.CLOCKWISE or ArcFlags.END_CONTOUR,
                    endX = 2500,
                    endY = 7500,
                    endZ = -40,
                    centerDx = -500,
                    centerDy = 300,
                    stepDelayUs = 1500,
                    maxChordErr = 5
                )
            ) to 25,
            DownstreamMessage.Jog(JogPayload(-326, 1000, PlotterAxis.Y, JogFlags.BYPASS_LIMITS)) to 13,
            DownstreamMessage.System(SystemPayload(SystemAction.BEGIN_JOB, 1)) to 7,
            DownstreamMessage.ConfigGet to 5,
            DownstreamMessage.ConfigSet(
                ConfigPayload.default().copy(
                    axisInvertMask = AxisInvertMask.INVERT_X or AxisInvertMask.SWAP_XY,
                    zMinPos = -200,
                    zMaxPos = 1000
                )
            ) to 41,
            DownstreamMessage.Ping(PingPayload(0x11223344L, 1_700_000_000_123L)) to 17,
            DownstreamMessage.AuthHandshake(
                AuthHandshakePayload(0x11223344L, ByteArray(32) { it.toByte() })
            ) to 41,
            DownstreamMessage.WifiConfig(
                WifiConfigPayload(WifiMode.AP_STA, WifiFlags.PERSIST_NVS, "PlotterLab", "s3cr3t-pass")
            ) to 105
        )

        for ((msg, expectedFrameSize) in cases) {
            val wire = MessageCodec.encode(msg)
            assertEquals(expectedFrameSize, wire.size)
            assertEquals(MessageDecodeResult.Success(msg), MessageCodec.decodeDownstream(wire))
        }
    }

    @Test
    fun allSixUpstreamMessagesMatchExactWireSizesAndRoundTrip() {
        val cases = listOf(
            UpstreamMessage.Telemetry(
                TelemetryPayload(
                    lastAckSeq = 0x80000001L,
                    currentX = 1234,
                    currentY = 5678,
                    currentZ = -80,
                    freeSlots = 28,
                    state = SystemState.STREAMING,
                    errorCode = ErrorCode.SOFT_LIMIT_EXCEEDED,
                    statusFlags = StatusFlags.COIL_X or StatusFlags.PEN_DOWN or StatusFlags.DRY_RUN,
                    activeDelayUs = 1500
                )
            ) to 21,
            UpstreamMessage.CmdAck(
                CmdAckPayload(0L, 0, ErrorCode.CLIENT_BUSY, 32, SystemState.IDLE)
            ) to 13,
            UpstreamMessage.ConfigReport(
                ConfigReportPayload(
                    protocolVersion = 1,
                    ringBufferCapacity = 32,
                    featureFlags = FeatureFlags.FW_BACKLASH or FeatureFlags.CHIPTUNE or FeatureFlags.LITTLEFS,
                    fwVersion = 0x00020000L,
                    bootId = 0xCAFEBABEL,
                    config = ConfigPayload.default()
                )
            ) to 53,
            UpstreamMessage.Pong(PongPayload(7L, 123456L, 987654L)) to 25,
            UpstreamMessage.AuthResult(AuthResultPayload(AuthStatus.OK, 1, 0, 3600L)) to 13,
            UpstreamMessage.AuthChallenge(
                AuthChallengePayload(0x0102030405060708L, 3600L, 1, AuthMode.HMAC_SHA256, 0)
            ) to 21
        )

        for ((msg, expectedFrameSize) in cases) {
            val wire = MessageCodec.encode(msg)
            assertEquals(expectedFrameSize, wire.size)
            assertEquals(MessageDecodeResult.Success(msg), MessageCodec.decodeUpstream(wire))
        }
    }

    @Test
    fun motionPayloadMatchesLittleEndianByteOrder() {
        val wire = MessageCodec.encode(
            DownstreamMessage.Motion(
                MotionPayload(
                    seqId = 0x01020304L,
                    cmd = MotionCmd.RAPID_MOVE,
                    flags = MotionFlags.Z_FIRST,
                    targetX = 0x0403,
                    targetY = -100,
                    targetZ = 500,
                    stepDelayUs = 1000
                )
            )
        )
        val payload = wire.copyOfRange(4, 18)
        assertArrayEquals(
            byteArrayOf(
                0x04, 0x03, 0x02, 0x01,
                0x02,
                0x01,
                0x03, 0x04,
                0x9C.toByte(), 0xFF.toByte(),
                0xF4.toByte(), 0x01,
                0xE8.toByte(), 0x03
            ),
            payload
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
    fun rejectsWrongLengthAndWrongDirectionAndPreservesUnsupportedType() {
        val shortMotion = FrameCodec.encode(ProtocolContract.MAGIC_DOWNSTREAM, MsgType.MOTION.code, ByteArray(10))
        assertEquals(
            MessageDecodeResult.Failure(ErrorCode.INVALID_FRAME),
            MessageCodec.decodeDownstream(shortMotion)
        )

        val wrongDir = FrameCodec.encode(ProtocolContract.MAGIC_DOWNSTREAM, MsgType.TELEMETRY.code, ByteArray(16))
        assertEquals(
            MessageDecodeResult.Failure(ErrorCode.INVALID_FRAME),
            MessageCodec.decodeDownstream(wrongDir)
        )

        val unknown = FrameCodec.encode(ProtocolContract.MAGIC_DOWNSTREAM, 0x7D, byteArrayOf(9, 8))
        assertEquals(
            MessageDecodeResult.Unsupported(0x7D, byteArrayOf(9, 8)),
            MessageCodec.decodeDownstream(unknown)
        )
    }
}