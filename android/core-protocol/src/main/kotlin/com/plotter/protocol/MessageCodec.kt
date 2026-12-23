package com.plotter.protocol

import com.plotter.protocol.BinaryIo.allocateLe
import com.plotter.protocol.BinaryIo.getBytes
import com.plotter.protocol.BinaryIo.getCString
import com.plotter.protocol.BinaryIo.getU16
import com.plotter.protocol.BinaryIo.getU32
import com.plotter.protocol.BinaryIo.getU8
import com.plotter.protocol.BinaryIo.putCString
import com.plotter.protocol.BinaryIo.putU16
import com.plotter.protocol.BinaryIo.putU32
import com.plotter.protocol.BinaryIo.putU8
import com.plotter.protocol.BinaryIo.wrapLe
import java.nio.ByteBuffer

object MessageCodec {
    fun encode(message: DownstreamMessage): ByteArray =
        FrameCodec.encode(ProtocolContract.MAGIC_DOWNSTREAM, message.msgType.code, encodeDownstreamPayload(message))

    fun encode(message: UpstreamMessage): ByteArray =
        FrameCodec.encode(ProtocolContract.MAGIC_UPSTREAM, message.msgType.code, encodeUpstreamPayload(message))

    fun toFrame(message: DownstreamMessage): PlotterFrame =
        PlotterFrame(ProtocolContract.MAGIC_DOWNSTREAM, message.msgType.code, encodeDownstreamPayload(message))

    fun toFrame(message: UpstreamMessage): PlotterFrame =
        PlotterFrame(ProtocolContract.MAGIC_UPSTREAM, message.msgType.code, encodeUpstreamPayload(message))

    fun decodeDownstream(bytes: ByteArray): MessageDecodeResult<DownstreamMessage> =
        when (val res = FrameCodec.decodeSingle(bytes, ProtocolContract.MAGIC_DOWNSTREAM)) {
            is FrameDecodeResult.Failure -> MessageDecodeResult.Failure(res.error)
            is FrameDecodeResult.Success -> if (res.bytesConsumed != bytes.size) MessageDecodeResult.Failure(ErrorCode.INVALID_FRAME) else decodeDownstreamFrame(res.frame)
        }

    fun decodeUpstream(bytes: ByteArray): MessageDecodeResult<UpstreamMessage> =
        when (val res = FrameCodec.decodeSingle(bytes, ProtocolContract.MAGIC_UPSTREAM)) {
            is FrameDecodeResult.Failure -> MessageDecodeResult.Failure(res.error)
            is FrameDecodeResult.Success -> if (res.bytesConsumed != bytes.size) MessageDecodeResult.Failure(ErrorCode.INVALID_FRAME) else decodeUpstreamFrame(res.frame)
        }

    fun decodeDownstreamFrame(frame: PlotterFrame): MessageDecodeResult<DownstreamMessage> {
        if (frame.magic != ProtocolContract.MAGIC_DOWNSTREAM) return MessageDecodeResult.Failure(ErrorCode.INVALID_FRAME)
        return when (MsgType.fromCode(frame.msgType)) {
            MsgType.MOTION -> decodeMotion(frame.payload)
            MsgType.ARC -> decodeArc(frame.payload)
            MsgType.JOG -> decodeJog(frame.payload)
            MsgType.SYSTEM -> decodeSystem(frame.payload)
            MsgType.CONFIG_GET -> if (frame.payload.isEmpty()) MessageDecodeResult.Success(DownstreamMessage.ConfigGet) else MessageDecodeResult.Failure(ErrorCode.INVALID_FRAME)
            MsgType.CONFIG_SET -> decodeConfigSet(frame.payload)
            MsgType.PING -> decodePing(frame.payload)
            MsgType.AUTH_HANDSHAKE -> decodeAuthHandshake(frame.payload)
            MsgType.WIFI_CONFIG -> decodeWifiConfig(frame.payload)
            MsgType.PAIR_REQUEST -> decodePairRequest(frame.payload)
            MsgType.TELEMETRY, MsgType.CMD_ACK, MsgType.CONFIG_REPORT, MsgType.PONG,
            MsgType.AUTH_RESULT, MsgType.AUTH_CHALLENGE, MsgType.DEBUG_TELEM, MsgType.PAIR_RESULT ->
                MessageDecodeResult.Failure(ErrorCode.INVALID_FRAME)
            null -> MessageDecodeResult.Unsupported(frame.msgType, frame.payload)
        }
    }

    fun decodeUpstreamFrame(frame: PlotterFrame): MessageDecodeResult<UpstreamMessage> {
        if (frame.magic != ProtocolContract.MAGIC_UPSTREAM) return MessageDecodeResult.Failure(ErrorCode.INVALID_FRAME)
        return when (MsgType.fromCode(frame.msgType)) {
            MsgType.TELEMETRY -> decodeTelemetry(frame.payload)
            MsgType.CMD_ACK -> decodeCmdAck(frame.payload)
            MsgType.CONFIG_REPORT -> decodeConfigReport(frame.payload)
            MsgType.PONG -> decodePong(frame.payload)
            MsgType.AUTH_RESULT -> decodeAuthResult(frame.payload)
            MsgType.AUTH_CHALLENGE -> decodeAuthChallenge(frame.payload)
            MsgType.DEBUG_TELEM -> decodeDebugTelem(frame.payload)
            MsgType.PAIR_RESULT -> decodePairResult(frame.payload)
            MsgType.MOTION, MsgType.ARC, MsgType.JOG, MsgType.SYSTEM, MsgType.CONFIG_GET,
            MsgType.CONFIG_SET, MsgType.PING, MsgType.AUTH_HANDSHAKE, MsgType.WIFI_CONFIG, MsgType.PAIR_REQUEST ->
                MessageDecodeResult.Failure(ErrorCode.INVALID_FRAME)
            null -> MessageDecodeResult.Unsupported(frame.msgType, frame.payload)
        }
    }

    private fun encodeDownstreamPayload(message: DownstreamMessage): ByteArray = when (message) {
        is DownstreamMessage.Motion -> message.payload.let { allocateLe(PayloadSizes.MOTION).putU32(it.seqId).putU8(it.cmd.code).putU8(it.flags).putShort(it.targetX).putShort(it.targetY).putShort(it.targetZ).putU16(it.stepDelayUs).array() }
        is DownstreamMessage.Arc -> message.payload.let { allocateLe(PayloadSizes.ARC).putU32(it.seqId).putU8(it.flags).putU8(it.reserved).putShort(it.endX).putShort(it.endY).putShort(it.endZ).putShort(it.centerDx).putShort(it.centerDy).putU16(it.stepDelayUs).putU16(it.maxChordErr).array() }
        is DownstreamMessage.Jog -> message.payload.let { allocateLe(PayloadSizes.JOG).putInt(it.stepDelta).putU16(it.stepDelayUs).putU8(it.axis.code).putU8(it.flags).array() }
        is DownstreamMessage.System -> message.payload.let { allocateLe(PayloadSizes.SYSTEM).putU8(it.action.code).putU8(it.param).array() }
        DownstreamMessage.ConfigGet -> ByteArray(0)
        is DownstreamMessage.ConfigSet -> allocateLe(PayloadSizes.CONFIG).writeConfig(message.payload).array()
        is DownstreamMessage.Ping -> message.payload.let { allocateLe(PayloadSizes.PING).putU32(it.pingId).putLong(it.clientTimeMs).array() }
        is DownstreamMessage.AuthHandshake -> message.payload.let { allocateLe(PayloadSizes.AUTH_HANDSHAKE).putU32(it.clientNonce).put(it.hmacSha256).array() }
        is DownstreamMessage.WifiConfig -> message.payload.let { allocateLe(PayloadSizes.WIFI_CONFIG).putU8(it.wifiMode.code).putU8(it.flags).putCString(it.ssid, WifiConfigPayload.SSID_FIELD_BYTES).putCString(it.password, WifiConfigPayload.PASSWORD_FIELD_BYTES).array() }
        is DownstreamMessage.PairRequest -> message.payload.let { allocateLe(PayloadSizes.PAIR_REQUEST).putU8(it.protocolVersion).putU8(it.flags).putU16(it.reserved).array() }
    }

    private fun encodeUpstreamPayload(message: UpstreamMessage): ByteArray = when (message) {
        is UpstreamMessage.Telemetry -> message.payload.let { allocateLe(PayloadSizes.TELEMETRY).putU32(it.lastAckSeq).putShort(it.currentX).putShort(it.currentY).putShort(it.currentZ).putU8(it.freeSlots).putU8(it.state.code).putU8(it.errorCode.code).putU8(it.statusFlags).putU16(it.activeDelayUs).array() }
        is UpstreamMessage.CmdAck -> message.payload.let { allocateLe(PayloadSizes.CMD_ACK).putU32(it.refSeqId).putU8(it.ackedMsgType).putU8(it.errorCode.code).putU8(it.freeSlots).putU8(it.state.code).array() }
        is UpstreamMessage.ConfigReport -> message.payload.let { allocateLe(PayloadSizes.CONFIG_REPORT).putU8(it.protocolVersion).putU8(it.ringBufferCapacity).putU16(it.featureFlags).putU32(it.fwVersion).putU32(it.bootId).writeConfig(it.config).putU8(it.reportFlags).putU8(0).putU8(0).putU8(0).array() }
        is UpstreamMessage.Pong -> message.payload.let { allocateLe(PayloadSizes.PONG).putU32(it.pingId).putLong(it.clientTimeMs).putLong(it.serverUptimeMs).array() }
        is UpstreamMessage.AuthResult -> message.payload.let { allocateLe(PayloadSizes.AUTH_RESULT).putU8(it.status.code).putU8(it.protocolVersion).putU16(it.reserved).putU32(it.sessionTtlS).array() }
        is UpstreamMessage.AuthChallenge -> message.payload.let { allocateLe(PayloadSizes.AUTH_CHALLENGE).putLong(it.serverChallenge).putU32(it.sessionTtlS).putU8(it.protocolVersion).putU8(it.authMode.code).putU16(it.reserved).array() }
        is UpstreamMessage.DebugTelem -> message.payload.let { allocateLe(PayloadSizes.DEBUG_TELEM).putU32(it.freeHeap).putU16(it.maxStepJitterUs).putShort(it.chipTempX10C).putU8(it.coilPhaseXy).putU8(it.coilPhaseZ and 0x0F).putU8(it.queueHighWater).put(it.rssiDbm).putU8(it.buttonMask).putU8(it.debugFlags).putU16(it.calStepSeq).array() }
        is UpstreamMessage.PairResult -> message.payload.let { allocateLe(PayloadSizes.PAIR_RESULT).putU8(it.status.code).putU8(it.protocolVersion).putU16(it.reserved).putU32(it.sessionTtlS).put(it.ownerSecret).array() }
    }

    private fun ByteBuffer.writeConfig(c: ConfigPayload): ByteBuffer =
        putU8(c.flags).putU8(c.backlashMode.code).putU8(c.axisInvertMask).putU8(c.reserved)
            .putU16(c.backlashStepsX).putU16(c.backlashStepsY).putU16(c.defaultDrawDelayUs).putU16(c.defaultRapidDelayUs)
            .putU16(c.defaultZDelayUs).putU16(c.penSettleMs).putShort(c.zUpPos).putShort(c.zDownPos)
            .putShort(c.zMinPos).putShort(c.zMaxPos).putU16(c.maxTravelX).putU16(c.maxTravelY)
            .putU16(c.stepsPerMmXX100).putU16(c.stepsPerMmYX100).putU16(c.stepsPerMmZX100).putU16(c.coilIdleTimeoutMs)

    private fun ByteBuffer.readConfig(): ConfigPayload? {
        val flags = getU8()
        val backlashMode = BacklashMode.fromCode(getU8()) ?: return null
        return ConfigPayload(flags, backlashMode, getU8(), getU8(), getU16(), getU16(), getU16(), getU16(), getU16(), getU16(), short, short, short, short, getU16(), getU16(), getU16(), getU16(), getU16(), getU16())
    }

    private fun decodeMotion(bytes: ByteArray): MessageDecodeResult<DownstreamMessage> {
        if (bytes.size != PayloadSizes.MOTION) return MessageDecodeResult.Failure(ErrorCode.INVALID_FRAME)
        val b = wrapLe(bytes); val seqId = b.getU32()
        val cmd = MotionCmd.fromCode(b.getU8()) ?: return MessageDecodeResult.Failure(ErrorCode.INVALID_FRAME)
        return MessageDecodeResult.Success(DownstreamMessage.Motion(MotionPayload(seqId, cmd, b.getU8(), b.short, b.short, b.short, b.getU16())))
    }

    private fun decodeArc(bytes: ByteArray): MessageDecodeResult<DownstreamMessage> {
        if (bytes.size != PayloadSizes.ARC) return MessageDecodeResult.Failure(ErrorCode.INVALID_FRAME)
        val b = wrapLe(bytes)
        return MessageDecodeResult.Success(DownstreamMessage.Arc(ArcPayload(b.getU32(), b.getU8(), b.getU8(), b.short, b.short, b.short, b.short, b.short, b.getU16(), b.getU16())))
    }

    private fun decodeJog(bytes: ByteArray): MessageDecodeResult<DownstreamMessage> {
        if (bytes.size != PayloadSizes.JOG) return MessageDecodeResult.Failure(ErrorCode.INVALID_FRAME)
        val b = wrapLe(bytes); val delta = b.int; val delay = b.getU16()
        val axis = PlotterAxis.fromCode(b.getU8()) ?: return MessageDecodeResult.Failure(ErrorCode.INVALID_FRAME)
        return MessageDecodeResult.Success(DownstreamMessage.Jog(JogPayload(delta, delay, axis, b.getU8())))
    }

    private fun decodeSystem(bytes: ByteArray): MessageDecodeResult<DownstreamMessage> {
        if (bytes.size != PayloadSizes.SYSTEM) return MessageDecodeResult.Failure(ErrorCode.INVALID_FRAME)
        val b = wrapLe(bytes)
        val action = SystemAction.fromCode(b.getU8()) ?: return MessageDecodeResult.Failure(ErrorCode.INVALID_FRAME)
        return MessageDecodeResult.Success(DownstreamMessage.System(SystemPayload(action, b.getU8())))
    }

    private fun decodeConfigSet(bytes: ByteArray): MessageDecodeResult<DownstreamMessage> {
        if (bytes.size != PayloadSizes.CONFIG) return MessageDecodeResult.Failure(ErrorCode.INVALID_FRAME)
        val cfg = wrapLe(bytes).readConfig() ?: return MessageDecodeResult.Failure(ErrorCode.INVALID_FRAME)
        return MessageDecodeResult.Success(DownstreamMessage.ConfigSet(cfg))
    }

    private fun decodePing(bytes: ByteArray): MessageDecodeResult<DownstreamMessage> {
        if (bytes.size != PayloadSizes.PING) return MessageDecodeResult.Failure(ErrorCode.INVALID_FRAME)
        val b = wrapLe(bytes)
        return MessageDecodeResult.Success(DownstreamMessage.Ping(PingPayload(b.getU32(), b.long)))
    }

    private fun decodeAuthHandshake(bytes: ByteArray): MessageDecodeResult<DownstreamMessage> {
        if (bytes.size != PayloadSizes.AUTH_HANDSHAKE) return MessageDecodeResult.Failure(ErrorCode.INVALID_FRAME)
        val b = wrapLe(bytes)
        return MessageDecodeResult.Success(DownstreamMessage.AuthHandshake(AuthHandshakePayload(b.getU32(), b.getBytes(32))))
    }

    private fun decodeWifiConfig(bytes: ByteArray): MessageDecodeResult<DownstreamMessage> {
        if (bytes.size != PayloadSizes.WIFI_CONFIG) return MessageDecodeResult.Failure(ErrorCode.INVALID_FRAME)
        val b = wrapLe(bytes)
        val mode = WifiMode.fromCode(b.getU8()) ?: return MessageDecodeResult.Failure(ErrorCode.INVALID_FRAME)
        return MessageDecodeResult.Success(DownstreamMessage.WifiConfig(WifiConfigPayload(mode, b.getU8(), b.getCString(WifiConfigPayload.SSID_FIELD_BYTES), b.getCString(WifiConfigPayload.PASSWORD_FIELD_BYTES))))
    }

    private fun decodePairRequest(bytes: ByteArray): MessageDecodeResult<DownstreamMessage> {
        if (bytes.size != PayloadSizes.PAIR_REQUEST) return MessageDecodeResult.Failure(ErrorCode.INVALID_FRAME)
        val b = wrapLe(bytes)
        return MessageDecodeResult.Success(DownstreamMessage.PairRequest(PairRequestPayload(b.getU8(), b.getU8(), b.getU16())))
    }

    private fun decodeTelemetry(bytes: ByteArray): MessageDecodeResult<UpstreamMessage> {
        if (bytes.size != PayloadSizes.TELEMETRY) return MessageDecodeResult.Failure(ErrorCode.INVALID_FRAME)
        val b = wrapLe(bytes); val lastAckSeq = b.getU32()
        val x = b.short; val y = b.short; val z = b.short; val freeSlots = b.getU8()
        val state = SystemState.fromCode(b.getU8()) ?: return MessageDecodeResult.Failure(ErrorCode.INVALID_FRAME)
        val err = ErrorCode.fromCode(b.getU8()) ?: return MessageDecodeResult.Failure(ErrorCode.INVALID_FRAME)
        return MessageDecodeResult.Success(UpstreamMessage.Telemetry(TelemetryPayload(lastAckSeq, x, y, z, freeSlots, state, err, b.getU8(), b.getU16())))
    }

    private fun decodeCmdAck(bytes: ByteArray): MessageDecodeResult<UpstreamMessage> {
        if (bytes.size != PayloadSizes.CMD_ACK) return MessageDecodeResult.Failure(ErrorCode.INVALID_FRAME)
        val b = wrapLe(bytes); val refSeq = b.getU32(); val acked = b.getU8()
        val err = ErrorCode.fromCode(b.getU8()) ?: return MessageDecodeResult.Failure(ErrorCode.INVALID_FRAME)
        val freeSlots = b.getU8()
        val state = SystemState.fromCode(b.getU8()) ?: return MessageDecodeResult.Failure(ErrorCode.INVALID_FRAME)
        return MessageDecodeResult.Success(UpstreamMessage.CmdAck(CmdAckPayload(refSeq, acked, err, freeSlots, state)))
    }

    private fun decodeConfigReport(bytes: ByteArray): MessageDecodeResult<UpstreamMessage> {
        if (bytes.size != PayloadSizes.CONFIG_REPORT) return MessageDecodeResult.Failure(ErrorCode.INVALID_FRAME)
        val b = wrapLe(bytes)
        val protoVer = b.getU8(); val cap = b.getU8(); val feat = b.getU16(); val fw = b.getU32(); val bootId = b.getU32()
        val cfg = b.readConfig() ?: return MessageDecodeResult.Failure(ErrorCode.INVALID_FRAME)
        return MessageDecodeResult.Success(UpstreamMessage.ConfigReport(ConfigReportPayload(protoVer, cap, feat, fw, bootId, cfg, b.getU8())))
    }

    private fun decodePong(bytes: ByteArray): MessageDecodeResult<UpstreamMessage> {
        if (bytes.size != PayloadSizes.PONG) return MessageDecodeResult.Failure(ErrorCode.INVALID_FRAME)
        val b = wrapLe(bytes)
        return MessageDecodeResult.Success(UpstreamMessage.Pong(PongPayload(b.getU32(), b.long, b.long)))
    }

    private fun decodeAuthResult(bytes: ByteArray): MessageDecodeResult<UpstreamMessage> {
        if (bytes.size != PayloadSizes.AUTH_RESULT) return MessageDecodeResult.Failure(ErrorCode.INVALID_FRAME)
        val b = wrapLe(bytes)
        val status = AuthStatus.fromCode(b.getU8()) ?: return MessageDecodeResult.Failure(ErrorCode.INVALID_FRAME)
        return MessageDecodeResult.Success(UpstreamMessage.AuthResult(AuthResultPayload(status, b.getU8(), b.getU16(), b.getU32())))
    }

    private fun decodeAuthChallenge(bytes: ByteArray): MessageDecodeResult<UpstreamMessage> {
        if (bytes.size != PayloadSizes.AUTH_CHALLENGE) return MessageDecodeResult.Failure(ErrorCode.INVALID_FRAME)
        val b = wrapLe(bytes); val challenge = b.long; val ttl = b.getU32(); val protoVer = b.getU8()
        val authMode = AuthMode.fromCode(b.getU8()) ?: return MessageDecodeResult.Failure(ErrorCode.INVALID_FRAME)
        return MessageDecodeResult.Success(UpstreamMessage.AuthChallenge(AuthChallengePayload(challenge, ttl, protoVer, authMode, b.getU16())))
    }

    private fun decodeDebugTelem(bytes: ByteArray): MessageDecodeResult<UpstreamMessage> {
        if (bytes.size != PayloadSizes.DEBUG_TELEM) return MessageDecodeResult.Failure(ErrorCode.INVALID_FRAME)
        val b = wrapLe(bytes)
        return MessageDecodeResult.Success(UpstreamMessage.DebugTelem(DebugTelemPayload(b.getU32(), b.getU16(), b.short, b.getU8(), b.getU8() and 0x0F, b.getU8(), b.get(), b.getU8(), b.getU8(), b.getU16())))
    }

    private fun decodePairResult(bytes: ByteArray): MessageDecodeResult<UpstreamMessage> {
        if (bytes.size != PayloadSizes.PAIR_RESULT) return MessageDecodeResult.Failure(ErrorCode.INVALID_FRAME)
        val b = wrapLe(bytes)
        val status = PairStatus.fromCode(b.getU8()) ?: return MessageDecodeResult.Failure(ErrorCode.INVALID_FRAME)
        return MessageDecodeResult.Success(UpstreamMessage.PairResult(PairResultPayload(status, b.getU8(), b.getU16(), b.getU32(), b.getBytes(ProtocolContract.AUTH_SECRET_SIZE))))
    }
}