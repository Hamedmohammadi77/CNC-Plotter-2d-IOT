package com.plotter.transport

import com.plotter.protocol.BatchDecodeResult
import com.plotter.protocol.DownstreamMessage
import com.plotter.protocol.ErrorCode
import com.plotter.protocol.FrameCodec
import com.plotter.protocol.MessageCodec
import com.plotter.protocol.MessageDecodeResult
import com.plotter.protocol.MsgType
import com.plotter.protocol.PlotterAuth
import com.plotter.protocol.ProtocolContract
import com.plotter.protocol.UpstreamMessage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

enum class WireDirection { TX, RX }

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
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    redactSecrets: Boolean = true
) {
    private val nextId = AtomicLong(1L)
    private val redactFlag = AtomicBoolean(redactSecrets)
    private val _entries = MutableStateFlow<List<WireFrameEntry>>(emptyList())
    val entries: StateFlow<List<WireFrameEntry>> = _entries.asStateFlow()

    var redactSecrets: Boolean
        get() = redactFlag.get()
        set(value) {
            val prev = redactFlag.getAndSet(value)
            if (!prev && value) {
                purgeUnmaskedEntries()
            }
        }

    fun redactHttpHeader(name: String, value: String): String =
        if (redactSecrets && name.equals(PlotterAuth.HTTP_AUTH_HEADER, ignoreCase = true)) "[REDACTED]" else value

    fun record(direction: WireDirection, rawBytes: ByteArray) {
        val now = clockMs()
        val redactNow = redactFlag.get()
        val expectedMagic = if (direction == WireDirection.TX) ProtocolContract.MAGIC_DOWNSTREAM else ProtocolContract.MAGIC_UPSTREAM
        val parsed: List<WireFrameEntry> = when (val batch = FrameCodec.decodeBatch(rawBytes, expectedMagic)) {
            is BatchDecodeResult.Failure -> listOf(
                WireFrameEntry(nextId.getAndIncrement(), now, direction, null, batch.error.name, PlotterAuth.toHexUpper(rawBytes), batch.error != ErrorCode.INVALID_CHECKSUM, rawBytes.size)
            )
            is BatchDecodeResult.Success -> batch.frames.map { frame ->
                val frameWire = FrameCodec.encode(frame.magic, frame.msgType, frame.payload)
                val summary = if (direction == WireDirection.TX) summarizeDownstream(MessageCodec.decodeDownstreamFrame(frame), redactNow)
                else summarizeUpstream(MessageCodec.decodeUpstreamFrame(frame), redactNow)
                val hex = if (redactNow) formatRedactedHex(frame.msgType, frameWire) else PlotterAuth.toHexUpper(frameWire)
                WireFrameEntry(nextId.getAndIncrement(), now, direction, frame.msgType, summary, hex, true, frameWire.size)
            }
        }
        _entries.update { existing ->
            val combined = existing + parsed
            if (combined.size > maxEntries) combined.takeLast(maxEntries) else combined
        }
    }

    fun purgeUnmaskedEntries() {
        _entries.update { list ->
            list.map { e ->
                when (e.msgTypeRaw?.let(MsgType::fromCode)) {
                    MsgType.AUTH_HANDSHAKE -> e.copy(summary = "AUTH_HANDSHAKE [REDACTED]", rawHex = "[REDACTED]")
                    MsgType.WIFI_CONFIG -> e.copy(summary = "WIFI_CONFIG [REDACTED]", rawHex = "[REDACTED]")
                    MsgType.PAIR_RESULT -> e.copy(summary = "PAIR_RESULT [REDACTED]", rawHex = "[REDACTED]")
                    else -> e
                }
            }
        }
    }

    fun clear() { _entries.update { emptyList() } }

    private fun formatRedactedHex(msgType: Int, wire: ByteArray): String = when (MsgType.fromCode(msgType)) {
        MsgType.AUTH_HANDSHAKE -> if (wire.size >= 40) PlotterAuth.toHexUpper(wire.copyOfRange(0, 8)) + "[REDACTED]" + PlotterAuth.toHexUpper(wire.copyOfRange(wire.size - 1, wire.size)) else "[REDACTED]"
        MsgType.WIFI_CONFIG -> if (wire.size >= 104) PlotterAuth.toHexUpper(wire.copyOfRange(0, 39)) + "[REDACTED]" + PlotterAuth.toHexUpper(wire.copyOfRange(wire.size - 1, wire.size)) else "[REDACTED]"
        MsgType.PAIR_RESULT -> if (wire.size >= 28) PlotterAuth.toHexUpper(wire.copyOfRange(0, 12)) + "[REDACTED]" + PlotterAuth.toHexUpper(wire.copyOfRange(wire.size - 1, wire.size)) else "[REDACTED]"
        else -> PlotterAuth.toHexUpper(wire)
    }

    private fun summarizeDownstream(res: MessageDecodeResult<DownstreamMessage>, redact: Boolean): String = when (res) {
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
            is DownstreamMessage.AuthHandshake -> "AUTH_HANDSHAKE ${if (redact) "[REDACTED]" else "nonce=${m.payload.clientNonce}"}"
            is DownstreamMessage.WifiConfig -> "WIFI_CONFIG ${m.payload.wifiMode.name} pw=${if (redact) "[REDACTED]" else m.payload.password}"
            is DownstreamMessage.PairRequest -> "PAIR_REQUEST v${m.payload.protocolVersion}"
        }
    }

    private fun summarizeUpstream(res: MessageDecodeResult<UpstreamMessage>, redact: Boolean): String = when (res) {
        is MessageDecodeResult.Failure -> "ERR ${res.error.name}"
        is MessageDecodeResult.Unsupported -> "UNKNOWN 0x${res.rawMsgType.toString(16).uppercase()}"
        is MessageDecodeResult.Success -> when (val m = res.message) {
            is UpstreamMessage.Telemetry -> m.payload.let { "TELEM ${it.state.name} seq=${it.lastAckSeq} free=${it.freeSlots} (${it.currentX / 100f},${it.currentY / 100f},${it.currentZ / 100f})" }
            is UpstreamMessage.CmdAck -> m.payload.let { "ACK ${it.ackedType?.name ?: "0x${it.ackedMsgType.toString(16).uppercase()}"} ${it.errorCode.name}" }
            is UpstreamMessage.ConfigReport -> "CFG_REPORT v${m.payload.protocolVersion} boot=0x${m.payload.bootId.toString(16).uppercase()} paired=${m.payload.isPaired}"
            is UpstreamMessage.Pong -> "PONG #${m.payload.pingId}"
            is UpstreamMessage.AuthResult -> "AUTH_RESULT ${m.payload.status.name}"
            is UpstreamMessage.AuthChallenge -> "AUTH_CHALLENGE v${m.payload.protocolVersion} ${m.payload.authMode.name}"
            is UpstreamMessage.DebugTelem -> m.payload.let { "DBG heap=${it.freeHeap} jitter=${it.maxStepJitterUs}us rssi=${it.rssiDbm} t=${it.chipTempC}C q=${it.queueHighWater}" }
            is UpstreamMessage.PairResult -> "PAIR_RESULT ${m.payload.status.name} ${if (redact) "[REDACTED]" else ""}"
        }
    }
}
