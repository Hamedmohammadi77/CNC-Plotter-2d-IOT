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
    fun encode(message: DownstreamMessage): ByteArray {
        val payload = encodeDownstreamPayload(message)
        return FrameCodec.encode(ProtocolContract.MAGIC_DOWNSTREAM, message.msgType.code, payload)
    }

    fun encode(message: UpstreamMessage): ByteArray {
        val payload = encodeUpstreamPayload(message)
        return FrameCodec.encode(ProtocolContract.MAGIC_UPSTREAM, message.msgType.code, payload)
    }

    fun toFrame(message: DownstreamMessage): PlotterFrame =
        PlotterFrame(ProtocolContract.MAGIC_DOWNSTREAM, message.msgType.code, encodeDownstreamPayload(message))

    fun toFrame(message: UpstreamMessage): PlotterFrame =
        PlotterFrame(ProtocolContract.MAGIC_UPSTREAM, message.msgType.code, encodeUpstreamPayload(message))

    fun decodeDownstream(bytes: ByteArray): MessageDecodeResult<DownstreamMessage> =
        when (val res = FrameCodec.decodeSingle(bytes, ProtocolContract.MAGIC_DOWNSTREAM)) {
            is FrameDecodeResult.Failure -> MessageDecodeResult.Failure(res.error)
            is FrameDecodeResult.Success -> {
                if (res.bytesConsumed != bytes.size) {
                    MessageDecodeResult.Failure(ErrorCode.INVALID_FRAME)
                } else {
                    decodeDownstreamFrame(res.frame)
                }
            }
        }

    fun decodeUpstream(bytes: ByteArray): MessageDecodeResult<UpstreamMessage> =
        when (val res = FrameCodec.decodeSingle(bytes, ProtocolContract.MAGIC_UPSTREAM)) {
            is FrameDecodeResult.Failure -> MessageDecodeResult.Failure(res.error)
            is FrameDecodeResult.Success -> {
                if (res.bytesConsumed != bytes.size) {
                    MessageDecodeResult.Failure(ErrorCode.INVALID_FRAME)
                } else {
                    decodeUpstreamFrame(res.frame)
                }
            }
        }

    fun decodeDownstreamFrame(frame: PlotterFrame): MessageDecodeResult<DownstreamMessage> {
        if (frame.magic != ProtocolContract.MAGIC_DOWNSTREAM) {
            return MessageDecodeResult.Failure(ErrorCode.INVALID_FRAME)
        }
        return when (MsgType.fromCode(frame.msgType)) {
            MsgType.MOTION -> decodeMotion(frame.payload)
            MsgType.ARC -> decodeArc(frame.payload)
            MsgType.JOG -> decodeJog(frame.payload)
            MsgType.SYSTEM -> decodeSystem(frame.payload)
            MsgType.CONFIG_GET -> if (frame.payload.isEmpty()) {
                MessageDecodeResult.Success(DownstreamMessage.ConfigGet)
            } else {
                MessageDecodeResult.Failure(ErrorCode.INVALID_FRAME)
            }
            MsgType.CONFIG_SET -> decodeConfigSet(frame.payload)
            MsgType.PING -> decodePing(frame.payload)
            MsgType.AUTH_HANDSHAKE -> decodeAuthHandshake(frame.payload)
            MsgType.WIFI_CONFIG -> decodeWifiConfig(frame.payload)
            MsgType.TELEMETRY,
            MsgType.CMD_ACK,
            MsgType.CONFIG_REPORT,
            MsgType.PONG,
            MsgType.AUTH_RESULT,
            MsgType.AUTH_CHALLENGE -> MessageDecodeResult.Failure(ErrorCode.INVALID_FRAME)
            null -> MessageDecodeResult.Unsupported(frame.msgType, frame.payload)
        }
    }

    fun decodeUpstreamFrame(frame: PlotterFrame): MessageDecodeResult<UpstreamMessage> {
        if (frame.magic != ProtocolContract.MAGIC_UPSTREAM) {
            return MessageDecodeResult.Failure(ErrorCode.INVALID_FRAME)
        }
        return when (MsgType.fromCode(frame.msgType)) {
            MsgType.TELEMETRY -> decodeTelemetry(frame.payload)
            MsgType.CMD_ACK -> decodeCmdAck(frame.payload)
            MsgType.CONFIG_REPORT -> decodeConfigReport(frame.payload)
            MsgType.PONG -> decodePong(frame.payload)
            MsgType.AUTH_RESULT -> decodeAuthResult(frame.payload)
            MsgType.AUTH_CHALLENGE -> decodeAuthChallenge(frame.payload)
            MsgType.MOTION,
            MsgType.ARC,
            MsgType.JOG,
            MsgType.SYSTEM,
            MsgType.CONFIG_GET,
            MsgType.CONFIG_SET,
            MsgType.PING,
            MsgType.AUTH_HANDSHAKE,
            MsgType.WIFI_CONFIG -> MessageDecodeResult.Failure(ErrorCode.INVALID_FRAME)
            null -> MessageDecodeResult.Unsupported(frame.msgType, frame.payload)
        }
    }

    private fun encodeDownstreamPayload(message: DownstreamMessage): ByteArray = when (message) {
        is DownstreamMessage.Motion -> {
            val p = message.payload
            allocateLe(PayloadSizes.MOTION)
                .putU32(p.seqId)
                .putU8(p.cmd.code)
                .putU8(p.flags)
                .putShort(p.targetX)
                .putShort(p.targetY)
                .putShort(p.targetZ)
                .putU16(p.stepDelayUs)
                .array()
        }
        is DownstreamMessage.Arc -> {
            val p = message.payload
            allocateLe(PayloadSizes.ARC)
                .putU32(p.seqId)
                .putU8(p.flags)
                .putU8(p.reserved)
                .putShort(p.endX)
                .putShort(p.endY)
                .putShort(p.endZ)
                .putShort(p.centerDx)
                .putShort(p.centerDy)
                .putU16(p.stepDelayUs)
                .putU16(p.maxChordErr)
                .array()
        }
        is DownstreamMessage.Jog -> {
            val p = message.payload
            allocateLe(PayloadSizes.JOG)
                .putInt(p.stepDelta)
                .putU16(p.stepDelayUs)
                .putU8(p.axis.code)
                .putU8(p.flags)
                .array()
        }
        is DownstreamMessage.System -> {
            val p = message.payload
            allocateLe(PayloadSizes.SYSTEM)
                .putU8(p.action.code)
                .putU8(p.param)
                .array()
        }
        DownstreamMessage.ConfigGet -> ByteArray(0)
        is DownstreamMessage.ConfigSet -> allocateLe(PayloadSizes.CONFIG).writeConfig(message.payload).array()
        is DownstreamMessage.Ping -> {
            val p = message.payload
            allocateLe(PayloadSizes.PING)
                .putU32(p.pingId)
                .putLong(p.clientTimeMs)
                .array()
        }
        is DownstreamMessage.AuthHandshake -> {
            val p = message.payload
            allocateLe(PayloadSizes.AUTH_HANDSHAKE)
                .putU32(p.clientNonce)
                .put(p.hmacSha256)
                .array()
        }
        is DownstreamMessage.WifiConfig -> {
            val p = message.payload
            allocateLe(PayloadSizes.WIFI_CONFIG)
                .putU8(p.wifiMode.code)
                .putU8(p.flags)
                .putCString(p.ssid, WifiConfigPayload.SSID_FIELD_BYTES)
                .putCString(p.password, WifiConfigPayload.PASSWORD_FIELD_BYTES)
                .array()
        }
    }

    private fun encodeUpstreamPayload(message: UpstreamMessage): ByteArray = when (message) {
        is UpstreamMessage.Telemetry -> {
            val p = message.payload
            allocateLe(PayloadSizes.TELEMETRY)
                .putU32(p.lastAckSeq)
                .putShort(p.currentX)
                .putShort(p.currentY)
                .putShort(p.currentZ)
                .putU8(p.freeSlots)
                .putU8(p.state.code)
                .putU8(p.errorCode.code)
                .putU8(p.statusFlags)
                .putU16(p.activeDelayUs)
                .array()
        }
        is UpstreamMessage.CmdAck -> {
            val p = message.payload
            allocateLe(PayloadSizes.CMD_ACK)
                .putU32(p.refSeqId)
                .putU8(p.ackedMsgType)
                .putU8(p.errorCode.code)
                .putU8(p.freeSlots)
                .putU8(p.state.code)
                .array()
        }
        is UpstreamMessage.ConfigReport -> {
            val p = message.payload
            allocateLe(PayloadSizes.CONFIG_REPORT)
                .putU8(p.protocolVersion)
                .putU8(p.ringBufferCapacity)
                .putU16(p.featureFlags)
                .putU32(p.fwVersion)
                .putU32(p.bootId)
                .writeConfig(p.config)
                .array()
        }
        is UpstreamMessage.Pong -> {
            val p = message.payload
            allocateLe(PayloadSizes.PONG)
                .putU32(p.pingId)
                .putLong(p.clientTimeMs)
                .putLong(p.serverUptimeMs)
                .array()
        }
        is UpstreamMessage.AuthResult -> {
            val p = message.payload
            allocateLe(PayloadSizes.AUTH_RESULT)
                .putU8(p.status.code)
                .putU8(p.protocolVersion)
                .putU16(p.reserved)
                .putU32(p.sessionTtlS)
                .array()
        }
        is UpstreamMessage.AuthChallenge -> {
            val p = message.payload
            allocateLe(PayloadSizes.AUTH_CHALLENGE)
                .putLong(p.serverChallenge)
                .putU32(p.sessionTtlS)
                .putU8(p.protocolVersion)
                .putU8(p.authMode.code)
                .putU16(p.reserved)
                .array()
        }
    }

    private fun ByteBuffer.writeConfig(c: ConfigPayload): ByteBuffer =
        putU8(c.flags)
            .putU8(c.backlashMode.code)
            .putU8(c.axisInvertMask)
            .putU8(c.reserved)
            .putU16(c.backlashStepsX)
            .putU16(c.backlashStepsY)
            .putU16(c.defaultDrawDelayUs)
            .putU16(c.defaultRapidDelayUs)
            .putU16(c.defaultZDelayUs)
            .putU16(c.penSettleMs)
            .putShort(c.zUpPos)
            .putShort(c.zDownPos)
            .putShort(c.zMinPos)
            .putShort(c.zMaxPos)
            .putU16(c.maxTravelX)
            .putU16(c.maxTravelY)
            .putU16(c.stepsPerMmXX100)
            .putU16(c.stepsPerMmYX100)
            .putU16(c.stepsPerMmZX100)
            .putU16(c.coilIdleTimeoutMs)

    private fun ByteBuffer.readConfig(): ConfigPayload? {
        val flags = getU8()
        val backlashMode = BacklashMode.fromCode(getU8()) ?: return null
        return ConfigPayload(
            flags = flags,
            backlashMode = backlashMode,
            axisInvertMask = getU8(),
            reserved = getU8(),
            backlashStepsX = getU16(),
            backlashStepsY = getU16(),
            defaultDrawDelayUs = getU16(),
            defaultRapidDelayUs = getU16(),
            defaultZDelayUs = getU16(),
            penSettleMs = getU16(),
            zUpPos = short,
            zDownPos = short,
            zMinPos = short,
            zMaxPos = short,
            maxTravelX = getU16(),
            maxTravelY = getU16(),
            stepsPerMmXX100 = getU16(),
            stepsPerMmYX100 = getU16(),
            stepsPerMmZX100 = getU16(),
            coilIdleTimeoutMs = getU16()
        )
    }

    private fun decodeMotion(bytes: ByteArray): MessageDecodeResult<DownstreamMessage> {
        if (bytes.size != PayloadSizes.MOTION) return MessageDecodeResult.Failure(ErrorCode.INVALID_FRAME)
        val b = wrapLe(bytes)
        val seqId = b.getU32()
        val cmd = MotionCmd.fromCode(b.getU8()) ?: return MessageDecodeResult.Failure(ErrorCode.INVALID_FRAME)
        return MessageDecodeResult.Success(
            DownstreamMessage.Motion(
                MotionPayload(
                    seqId = seqId,
                    cmd = cmd,
                    flags = b.getU8(),
                    targetX = b.short,
                    targetY = b.short,
                    targetZ = b.short,
                    stepDelayUs = b.getU16()
                )
            )
        )
    }

    private fun decodeArc(bytes: ByteArray): MessageDecodeResult<DownstreamMessage> {
        if (bytes.size != PayloadSizes.ARC) return MessageDecodeResult.Failure(ErrorCode.INVALID_FRAME)
        val b = wrapLe(bytes)
        return MessageDecodeResult.Success(
            DownstreamMessage.Arc(
                ArcPayload(
                    seqId = b.getU32(),
                    flags = b.getU8(),
                    reserved = b.getU8(),
                    endX = b.short,
                    endY = b.short,
                    endZ = b.short,
                    centerDx = b.short,
                    centerDy = b.short,
                    stepDelayUs = b.getU16(),
                    maxChordErr = b.getU16()
                )
            )
        )
    }

    private fun decodeJog(bytes: ByteArray): MessageDecodeResult<DownstreamMessage> {
        if (bytes.size != PayloadSizes.JOG) return MessageDecodeResult.Failure(ErrorCode.INVALID_FRAME)
        val b = wrapLe(bytes)
        val delta = b.int
        val delay = b.getU16()
        val axis = PlotterAxis.fromCode(b.getU8()) ?: return MessageDecodeResult.Failure(ErrorCode.INVALID_FRAME)
        return MessageDecodeResult.Success(
            DownstreamMessage.Jog(JogPayload(delta, delay, axis, b.getU8()))
        )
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
        return MessageDecodeResult.Success(
            DownstreamMessage.AuthHandshake(AuthHandshakePayload(b.getU32(), b.getBytes(32)))
        )
    }

    private fun decodeWifiConfig(bytes: ByteArray): MessageDecodeResult<DownstreamMessage> {
        if (bytes.size != PayloadSizes.WIFI_CONFIG) return MessageDecodeResult.Failure(ErrorCode.INVALID_FRAME)
        val b = wrapLe(bytes)
        val mode = WifiMode.fromCode(b.getU8()) ?: return MessageDecodeResult.Failure(ErrorCode.INVALID_FRAME)
        return MessageDecodeResult.Success(
            DownstreamMessage.WifiConfig(
                WifiConfigPayload(
                    wifiMode = mode,
                    flags = b.getU8(),
                    ssid = b.getCString(WifiConfigPayload.SSID_FIELD_BYTES),
                    password = b.getCString(WifiConfigPayload.PASSWORD_FIELD_BYTES)
                )
            )
        )
    }

    private fun decodeTelemetry(bytes: ByteArray): MessageDecodeResult<UpstreamMessage> {
        if (bytes.size != PayloadSizes.TELEMETRY) return MessageDecodeResult.Failure(ErrorCode.INVALID_FRAME)
        val b = wrapLe(bytes)
        val lastAckSeq = b.getU32()
        val x = b.short
        val y = b.short
        val z = b.short
        val freeSlots = b.getU8()
        val state = SystemState.fromCode(b.getU8()) ?: return MessageDecodeResult.Failure(ErrorCode.INVALID_FRAME)
        val err = ErrorCode.fromCode(b.getU8()) ?: return MessageDecodeResult.Failure(ErrorCode.INVALID_FRAME)
        return MessageDecodeResult.Success(
            UpstreamMessage.Telemetry(
                TelemetryPayload(lastAckSeq, x, y, z, freeSlots, state, err, b.getU8(), b.getU16())
            )
        )
    }

    private fun decodeCmdAck(bytes: ByteArray): MessageDecodeResult<UpstreamMessage> {
        if (bytes.size != PayloadSizes.CMD_ACK) return MessageDecodeResult.Failure(ErrorCode.INVALID_FRAME)
        val b = wrapLe(bytes)
        val refSeq = b.getU32()
        val acked = b.getU8()
        val err = ErrorCode.fromCode(b.getU8()) ?: return MessageDecodeResult.Failure(ErrorCode.INVALID_FRAME)
        val freeSlots = b.getU8()
        val state = SystemState.fromCode(b.getU8()) ?: return MessageDecodeResult.Failure(ErrorCode.INVALID_FRAME)
        return MessageDecodeResult.Success(
            UpstreamMessage.CmdAck(CmdAckPayload(refSeq, acked, err, freeSlots, state))
        )
    }

    private fun decodeConfigReport(bytes: ByteArray): MessageDecodeResult<UpstreamMessage> {
        if (bytes.size != PayloadSizes.CONFIG_REPORT) return MessageDecodeResult.Failure(ErrorCode.INVALID_FRAME)
        val b = wrapLe(bytes)
        val protoVer = b.getU8()
        val cap = b.getU8()
        val feat = b.getU16()
        val fw = b.getU32()
        val bootId = b.getU32()
        val cfg = b.readConfig() ?: return MessageDecodeResult.Failure(ErrorCode.INVALID_FRAME)
        return MessageDecodeResult.Success(
            UpstreamMessage.ConfigReport(ConfigReportPayload(protoVer, cap, feat, fw, bootId, cfg))
        )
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
        return MessageDecodeResult.Success(
            UpstreamMessage.AuthResult(AuthResultPayload(status, b.getU8(), b.getU16(), b.getU32()))
        )
    }

    private fun decodeAuthChallenge(bytes: ByteArray): MessageDecodeResult<UpstreamMessage> {
        if (bytes.size != PayloadSizes.AUTH_CHALLENGE) return MessageDecodeResult.Failure(ErrorCode.INVALID_FRAME)
        val b = wrapLe(bytes)
        val challenge = b.long
        val ttl = b.getU32()
        val protoVer = b.getU8()
        val authMode = AuthMode.fromCode(b.getU8()) ?: return MessageDecodeResult.Failure(ErrorCode.INVALID_FRAME)
        return MessageDecodeResult.Success(
            UpstreamMessage.AuthChallenge(AuthChallengePayload(challenge, ttl, protoVer, authMode, b.getU16()))
        )
    }
}