package com.plotter.transport

import com.plotter.protocol.BatchDecodeResult
import com.plotter.protocol.DownstreamMessage
import com.plotter.protocol.ErrorCode
import com.plotter.protocol.FrameCodec
import com.plotter.protocol.MessageCodec
import com.plotter.protocol.MessageDecodeResult
import com.plotter.protocol.PlotterAuth
import com.plotter.protocol.ProtocolContract
import com.plotter.protocol.UpstreamMessage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.atomic.AtomicLong

enum class WireDirection {
    TX,
    RX
}

data class WireFrameEntry(
    val id: Long,
    val timestampMs: Long,
    val direction: WireDirection,
    val msgTypeRaw: Int?,
    val summary: String,
    val rawHex: String,
    val crcValid: Boolean,
    val byteCount: Int
)

class FrameTapLogger(
    private val maxEntries: Int = 300,
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) {
    private val nextId = AtomicLong(1L)
    private val _entries = MutableStateFlow<List<WireFrameEntry>>(emptyList())
    val entries: StateFlow<List<WireFrameEntry>> = _entries.asStateFlow()

    fun record(direction: WireDirection, rawBytes: ByteArray) {
        val now = clockMs()
        val expectedMagic = when (direction) {
            WireDirection.TX -> ProtocolContract.MAGIC_DOWNSTREAM
            WireDirection.RX -> ProtocolContract.MAGIC_UPSTREAM
        }
        val hex = PlotterAuth.toHexUpper(rawBytes)

        val parsed: List<WireFrameEntry> = when (val batch = FrameCodec.decodeBatch(rawBytes, expectedMagic)) {
            is BatchDecodeResult.Failure -> listOf(
                WireFrameEntry(
                    id = nextId.getAndIncrement(),
                    timestampMs = now,
                    direction = direction,
                    msgTypeRaw = null,
                    summary = batch.error.name,
                    rawHex = hex,
                    crcValid = batch.error != ErrorCode.INVALID_CHECKSUM,
                    byteCount = rawBytes.size
                )
            )
            is BatchDecodeResult.Success -> batch.frames.map { frame ->
                val frameWire = FrameCodec.encode(frame.magic, frame.msgType, frame.payload)
                val summary = when (direction) {
                    WireDirection.TX -> summarizeDownstream(MessageCodec.decodeDownstreamFrame(frame))
                    WireDirection.RX -> summarizeUpstream(MessageCodec.decodeUpstreamFrame(frame))
                }
                WireFrameEntry(
                    id = nextId.getAndIncrement(),
                    timestampMs = now,
                    direction = direction,
                    msgTypeRaw = frame.msgType,
                    summary = summary,
                    rawHex = PlotterAuth.toHexUpper(frameWire),
                    crcValid = true,
                    byteCount = frameWire.size
                )
            }
        }

        _entries.update { existing ->
            val combined = existing + parsed
            if (combined.size > maxEntries) combined.takeLast(maxEntries) else combined
        }
    }

    fun clear() {
        _entries.update { emptyList() }
    }

    private fun summarizeDownstream(res: MessageDecodeResult<DownstreamMessage>): String = when (res) {
        is MessageDecodeResult.Failure -> "ERR ${res.error.name}"
        is MessageDecodeResult.Unsupported -> "UNKNOWN 0x${res.rawMsgType.toString(16).uppercase()}"
        is MessageDecodeResult.Success -> when (val m = res.message) {
            is DownstreamMessage.Motion -> "MOTION #${m.payload.seqId} ${m.payload.cmd.name}"
            is DownstreamMessage.Arc -> "ARC #${m.payload.seqId}"
            is DownstreamMessage.Jog -> "JOG ${m.payload.axis.name} ${m.payload.stepDelta}"
            is DownstreamMessage.System -> "SYS ${m.payload.action.name}(${m.payload.param})"
            DownstreamMessage.ConfigGet -> "CONFIG_GET"
            is DownstreamMessage.ConfigSet -> "CONFIG_SET"
            is DownstreamMessage.Ping -> "PING #${m.payload.pingId}"
            is DownstreamMessage.AuthHandshake -> "AUTH_HANDSHAKE"
            is DownstreamMessage.WifiConfig -> "WIFI_CONFIG ${m.payload.wifiMode.name}"
        }
    }

    private fun summarizeUpstream(res: MessageDecodeResult<UpstreamMessage>): String = when (res) {
        is MessageDecodeResult.Failure -> "ERR ${res.error.name}"
        is MessageDecodeResult.Unsupported -> "UNKNOWN 0x${res.rawMsgType.toString(16).uppercase()}"
        is MessageDecodeResult.Success -> when (val m = res.message) {
            is UpstreamMessage.Telemetry -> {
                val p = m.payload
                "TELEM ${p.state.name} seq=${p.lastAckSeq} free=${p.freeSlots} (${p.currentX / 100f},${p.currentY / 100f},${p.currentZ / 100f})"
            }
            is UpstreamMessage.CmdAck -> {
                val p = m.payload
                val target = p.ackedType?.name ?: "0x${p.ackedMsgType.toString(16).uppercase()}"
                "ACK $target ${p.errorCode.name}"
            }
            is UpstreamMessage.ConfigReport -> "CFG_REPORT boot=0x${m.payload.bootId.toString(16).uppercase()}"
            is UpstreamMessage.Pong -> "PONG #${m.payload.pingId}"
            is UpstreamMessage.AuthResult -> "AUTH_RESULT ${m.payload.status.name}"
            is UpstreamMessage.AuthChallenge -> "AUTH_CHALLENGE ${m.payload.authMode.name}"
        }
    }
}