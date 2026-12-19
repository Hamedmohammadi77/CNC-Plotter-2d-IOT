package com.plotter.protocol

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Crc8AndFrameTest {
    @Test
    fun goldenVector1StandardCheck123456789() {
        val bytes = "123456789".toByteArray(Charsets.US_ASCII)
        assertEquals(0xF4.toByte(), Crc8.compute(bytes))
    }

    @Test
    fun goldenVector2ConfigGetFrame() {
        val wire = FrameCodec.encode(ProtocolContract.MAGIC_DOWNSTREAM, MsgType.CONFIG_GET.code)
        val expected = byteArrayOf(0x55, 0xAA.toByte(), 0x05, 0x00, 0x3C)
        assertArrayEquals(expected, wire)

        val decoded = FrameCodec.decodeSingle(wire, ProtocolContract.MAGIC_DOWNSTREAM)
        assertTrue(decoded is FrameDecodeResult.Success)
        val ok = decoded as FrameDecodeResult.Success
        assertEquals(5, ok.bytesConsumed)
        assertEquals(MsgType.CONFIG_GET.code, ok.frame.msgType)
        assertEquals(0, ok.frame.payload.size)
    }

    @Test
    fun goldenVector3EmergencyStopFrame() {
        val payload = byteArrayOf(SystemAction.EMERGENCY_STOP.code.toByte(), 0x00)
        val wire = FrameCodec.encode(ProtocolContract.MAGIC_DOWNSTREAM, MsgType.SYSTEM.code, payload)
        val expected = byteArrayOf(0x55, 0xAA.toByte(), 0x04, 0x02, 0x05, 0x00, 0x84.toByte())
        assertArrayEquals(expected, wire)

        val decoded = FrameCodec.decodeSingle(wire, ProtocolContract.MAGIC_DOWNSTREAM)
        val ok = decoded as FrameDecodeResult.Success
        assertEquals(7, ok.bytesConsumed)
        assertArrayEquals(payload, ok.frame.payload)
    }

    @Test
    fun batchEncodeAndDecodeMultipleFrames() {
        val f1 = PlotterFrame(ProtocolContract.MAGIC_DOWNSTREAM, MsgType.CONFIG_GET.code, ByteArray(0))
        val f2 = PlotterFrame(ProtocolContract.MAGIC_DOWNSTREAM, MsgType.SYSTEM.code, byteArrayOf(0x05, 0x00))
        val batch = FrameCodec.encodeBatch(listOf(f1, f2))
        assertEquals(12, batch.size)

        val res = FrameCodec.decodeBatch(batch, ProtocolContract.MAGIC_DOWNSTREAM)
        assertTrue(res is BatchDecodeResult.Success)
        assertEquals(listOf(f1, f2), (res as BatchDecodeResult.Success).frames)
    }

    @Test
    fun rejectsBadChecksum() {
        val wire = FrameCodec.encode(ProtocolContract.MAGIC_DOWNSTREAM, MsgType.CONFIG_GET.code)
        wire[wire.lastIndex] = (wire.last().toInt() xor 0xFF).toByte()
        val res = FrameCodec.decodeSingle(wire, ProtocolContract.MAGIC_DOWNSTREAM)
        assertEquals(FrameDecodeResult.Failure(ErrorCode.INVALID_CHECKSUM), res)
    }

    @Test
    fun rejectsWrongMagicAndTruncatedAndOversizedFrames() {
        val upstream = FrameCodec.encode(ProtocolContract.MAGIC_UPSTREAM, MsgType.TELEMETRY.code, ByteArray(16))
        assertEquals(
            FrameDecodeResult.Failure(ErrorCode.INVALID_FRAME),
            FrameCodec.decodeSingle(upstream, ProtocolContract.MAGIC_DOWNSTREAM)
        )

        val truncated = byteArrayOf(0x55, 0xAA.toByte(), 0x04, 0x02, 0x05)
        assertEquals(
            FrameDecodeResult.Failure(ErrorCode.INVALID_FRAME),
            FrameCodec.decodeSingle(truncated, ProtocolContract.MAGIC_DOWNSTREAM)
        )

        val oversized = ByteArray(250).apply {
            this[0] = 0x55
            this[1] = 0xAA.toByte()
            this[2] = 0x01
            this[3] = 241.toByte()
        }
        assertEquals(
            FrameDecodeResult.Failure(ErrorCode.INVALID_FRAME),
            FrameCodec.decodeSingle(oversized, ProtocolContract.MAGIC_DOWNSTREAM)
        )
    }

    @Test
    fun preservesUnknownMsgTypeForForwardCompatibility() {
        val wire = FrameCodec.encode(ProtocolContract.MAGIC_DOWNSTREAM, 0x7E, byteArrayOf(1, 2, 3))
        val res = FrameCodec.decodeSingle(wire, ProtocolContract.MAGIC_DOWNSTREAM) as FrameDecodeResult.Success
        assertEquals(0x7E, res.frame.msgType)
        assertEquals(null, MsgType.fromCode(res.frame.msgType))
        assertArrayEquals(byteArrayOf(1, 2, 3), res.frame.payload)
    }
}