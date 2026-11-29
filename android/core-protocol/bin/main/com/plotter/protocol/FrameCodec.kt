package com.plotter.protocol

data class PlotterFrame(
    val magic: Int,
    val msgType: Int,
    val payload: ByteArray
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is PlotterFrame) return false
        return magic == other.magic && msgType == other.msgType && payload.contentEquals(other.payload)
    }

    override fun hashCode(): Int {
        var result = magic
        result = 31 * result + msgType
        result = 31 * result + payload.contentHashCode()
        return result
    }
}

sealed interface FrameDecodeResult {
    data class Success(val frame: PlotterFrame, val bytesConsumed: Int) : FrameDecodeResult
    data class Failure(val error: ErrorCode) : FrameDecodeResult
}

sealed interface BatchDecodeResult {
    data class Success(val frames: List<PlotterFrame>) : BatchDecodeResult
    data class Failure(val error: ErrorCode, val offset: Int) : BatchDecodeResult
}

object FrameCodec {
    fun encode(magic: Int, msgType: Int, payload: ByteArray = ByteArray(0)): ByteArray {
        require(magic == ProtocolContract.MAGIC_DOWNSTREAM || magic == ProtocolContract.MAGIC_UPSTREAM)
        require(msgType in 0..0xFF)
        require(payload.size <= ProtocolContract.MAX_PAYLOAD_SIZE)

        val totalLen = ProtocolContract.FRAME_OVERHEAD + payload.size
        val out = ByteArray(totalLen)
        out[0] = (magic and 0xFF).toByte()
        out[1] = ((magic ushr 8) and 0xFF).toByte()
        out[2] = (msgType and 0xFF).toByte()
        out[3] = (payload.size and 0xFF).toByte()
        if (payload.isNotEmpty()) {
            payload.copyInto(out, destinationOffset = ProtocolContract.FRAME_HEADER_SIZE)
        }
        out[totalLen - 1] = Crc8.compute(out, 0, totalLen - 1)
        return out
    }

    fun encodeBatch(frames: List<PlotterFrame>): ByteArray {
        require(frames.isNotEmpty())
        val encoded = frames.map { encode(it.magic, it.msgType, it.payload) }
        val total = encoded.sumOf { it.size }
        val out = ByteArray(total)
        var cursor = 0
        for (chunk in encoded) {
            chunk.copyInto(out, destinationOffset = cursor)
            cursor += chunk.size
        }
        return out
    }

    fun decodeSingle(
        bytes: ByteArray,
        expectedMagic: Int,
        offset: Int = 0,
        limit: Int = bytes.size
    ): FrameDecodeResult {
        val remaining = limit - offset
        if (offset < 0 || limit > bytes.size || remaining < ProtocolContract.FRAME_OVERHEAD) {
            return FrameDecodeResult.Failure(ErrorCode.INVALID_FRAME)
        }

        val magic = (bytes[offset].toInt() and 0xFF) or ((bytes[offset + 1].toInt() and 0xFF) shl 8)
        if (magic != expectedMagic) {
            return FrameDecodeResult.Failure(ErrorCode.INVALID_FRAME)
        }

        val msgType = bytes[offset + 2].toInt() and 0xFF
        val payloadLen = bytes[offset + 3].toInt() and 0xFF
        val frameLen = ProtocolContract.FRAME_OVERHEAD + payloadLen
        if (payloadLen > ProtocolContract.MAX_PAYLOAD_SIZE || remaining < frameLen) {
            return FrameDecodeResult.Failure(ErrorCode.INVALID_FRAME)
        }

        val expectedCrc = Crc8.compute(bytes, offset, frameLen - 1)
        val actualCrc = bytes[offset + frameLen - 1]
        if (expectedCrc != actualCrc) {
            return FrameDecodeResult.Failure(ErrorCode.INVALID_CHECKSUM)
        }

        val payload = if (payloadLen == 0) {
            ByteArray(0)
        } else {
            bytes.copyOfRange(
                offset + ProtocolContract.FRAME_HEADER_SIZE,
                offset + ProtocolContract.FRAME_HEADER_SIZE + payloadLen
            )
        }
        return FrameDecodeResult.Success(PlotterFrame(magic, msgType, payload), frameLen)
    }

    fun decodeBatch(bytes: ByteArray, expectedMagic: Int): BatchDecodeResult {
        if (bytes.isEmpty()) {
            return BatchDecodeResult.Failure(ErrorCode.INVALID_FRAME, 0)
        }
        val frames = mutableListOf<PlotterFrame>()
        var offset = 0
        while (offset < bytes.size) {
            when (val res = decodeSingle(bytes, expectedMagic, offset)) {
                is FrameDecodeResult.Success -> {
                    frames.add(res.frame)
                    offset += res.bytesConsumed
                }
                is FrameDecodeResult.Failure -> {
                    return BatchDecodeResult.Failure(res.error, offset)
                }
            }
        }
        return BatchDecodeResult.Success(frames)
    }
}