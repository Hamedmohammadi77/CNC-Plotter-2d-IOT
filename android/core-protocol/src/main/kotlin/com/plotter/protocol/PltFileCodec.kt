package com.plotter.protocol

import com.plotter.protocol.BinaryIo.allocateLe
import com.plotter.protocol.BinaryIo.getU16
import com.plotter.protocol.BinaryIo.getU32
import com.plotter.protocol.BinaryIo.getU8
import com.plotter.protocol.BinaryIo.putU16
import com.plotter.protocol.BinaryIo.putU32
import com.plotter.protocol.BinaryIo.putU8
import com.plotter.protocol.BinaryIo.wrapLe

data class PltFileHeader(
    val protocolVersion: Int = ProtocolContract.PROTOCOL_VERSION,
    val flags: Int = 0,
    val reserved: Int = 0,
    val packetCount: Long,
    val boundsX: Int,
    val boundsY: Int
)

data class PltFile(
    val header: PltFileHeader,
    val frames: List<PlotterFrame>
)

enum class PltError {
    TOO_SHORT,
    BAD_MAGIC,
    UNSUPPORTED_VERSION,
    CORRUPT_FRAME,
    PACKET_COUNT_MISMATCH
}

sealed interface PltDecodeResult {
    data class Success(val file: PltFile) : PltDecodeResult
    data class Failure(val reason: PltError) : PltDecodeResult
}

object PltFileCodec {
    private val MAGIC_BYTES: ByteArray = byteArrayOf(0x50, 0x4C, 0x54, 0x31)

    fun isValidFilename(name: String): Boolean {
        if (name.length !in 5..48) return false
        if (!name.endsWith(".plt")) return false
        if (name.contains("..")) return false
        return name.all {
            it in 'A'..'Z' || it in 'a'..'z' || it in '0'..'9' || it == '_' || it == '.' || it == '-'
        }
    }

    fun encodeHeader(header: PltFileHeader): ByteArray =
        allocateLe(PayloadSizes.FILE_HEADER)
            .put(MAGIC_BYTES)
            .putU8(header.protocolVersion)
            .putU8(header.flags)
            .putU16(header.reserved)
            .putU32(header.packetCount)
            .putU16(header.boundsX)
            .putU16(header.boundsY)
            .array()

    fun decodeHeader(bytes: ByteArray): PltFileHeader? {
        if (bytes.size < PayloadSizes.FILE_HEADER) return null
        for (i in 0..3) {
            if (bytes[i] != MAGIC_BYTES[i]) return null
        }
        val b = wrapLe(bytes)
        b.position(4)
        val version = b.getU8()
        if (version != ProtocolContract.PROTOCOL_VERSION) return null
        return PltFileHeader(
            protocolVersion = version,
            flags = b.getU8(),
            reserved = b.getU16(),
            packetCount = b.getU32(),
            boundsX = b.getU16(),
            boundsY = b.getU16()
        )
    }

    fun encode(
        frames: List<PlotterFrame>,
        boundsX: Int,
        boundsY: Int,
        flags: Int = 0
    ): ByteArray {
        require(frames.all { it.magic == ProtocolContract.MAGIC_DOWNSTREAM })
        val header = encodeHeader(
            PltFileHeader(
                flags = flags,
                packetCount = frames.size.toLong(),
                boundsX = boundsX,
                boundsY = boundsY
            )
        )
        if (frames.isEmpty()) return header
        val body = FrameCodec.encodeBatch(frames)
        return ByteArray(header.size + body.size).apply {
            header.copyInto(this, 0)
            body.copyInto(this, header.size)
        }
    }

    fun encodeMessages(
        messages: List<DownstreamMessage>,
        boundsX: Int,
        boundsY: Int,
        flags: Int = 0
    ): ByteArray = encode(messages.map(MessageCodec::toFrame), boundsX, boundsY, flags)

    fun decode(bytes: ByteArray): PltDecodeResult {
        if (bytes.size < PayloadSizes.FILE_HEADER) {
            return PltDecodeResult.Failure(PltError.TOO_SHORT)
        }
        for (i in 0..3) {
            if (bytes[i] != MAGIC_BYTES[i]) {
                return PltDecodeResult.Failure(PltError.BAD_MAGIC)
            }
        }
        val b = wrapLe(bytes)
        b.position(4)
        val version = b.getU8()
        if (version != ProtocolContract.PROTOCOL_VERSION) {
            return PltDecodeResult.Failure(PltError.UNSUPPORTED_VERSION)
        }
        val header = PltFileHeader(
            protocolVersion = version,
            flags = b.getU8(),
            reserved = b.getU16(),
            packetCount = b.getU32(),
            boundsX = b.getU16(),
            boundsY = b.getU16()
        )
        val frames = if (bytes.size == PayloadSizes.FILE_HEADER) {
            emptyList()
        } else {
            val body = bytes.copyOfRange(PayloadSizes.FILE_HEADER, bytes.size)
            when (val res = FrameCodec.decodeBatch(body, ProtocolContract.MAGIC_DOWNSTREAM)) {
                is BatchDecodeResult.Failure -> return PltDecodeResult.Failure(PltError.CORRUPT_FRAME)
                is BatchDecodeResult.Success -> res.frames
            }
        }
        if (frames.size.toLong() != header.packetCount) {
            return PltDecodeResult.Failure(PltError.PACKET_COUNT_MISMATCH)
        }
        return PltDecodeResult.Success(PltFile(header, frames))
    }
}