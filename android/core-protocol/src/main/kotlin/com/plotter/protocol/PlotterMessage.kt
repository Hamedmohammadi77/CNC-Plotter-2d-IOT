package com.plotter.protocol

sealed interface DownstreamMessage {
    val msgType: MsgType
    data class Motion(val payload: MotionPayload) : DownstreamMessage { override val msgType = MsgType.MOTION }
    data class Arc(val payload: ArcPayload) : DownstreamMessage { override val msgType = MsgType.ARC }
    data class Jog(val payload: JogPayload) : DownstreamMessage { override val msgType = MsgType.JOG }
    data class System(val payload: SystemPayload) : DownstreamMessage { override val msgType = MsgType.SYSTEM }
    data object ConfigGet : DownstreamMessage { override val msgType = MsgType.CONFIG_GET }
    data class ConfigSet(val payload: ConfigPayload) : DownstreamMessage { override val msgType = MsgType.CONFIG_SET }
    data class Ping(val payload: PingPayload) : DownstreamMessage { override val msgType = MsgType.PING }
    data class AuthHandshake(val payload: AuthHandshakePayload) : DownstreamMessage { override val msgType = MsgType.AUTH_HANDSHAKE }
    data class WifiConfig(val payload: WifiConfigPayload) : DownstreamMessage { override val msgType = MsgType.WIFI_CONFIG }
    data class PairRequest(val payload: PairRequestPayload = PairRequestPayload()) : DownstreamMessage { override val msgType = MsgType.PAIR_REQUEST }
}

sealed interface UpstreamMessage {
    val msgType: MsgType
    data class Telemetry(val payload: TelemetryPayload) : UpstreamMessage { override val msgType = MsgType.TELEMETRY }
    data class CmdAck(val payload: CmdAckPayload) : UpstreamMessage { override val msgType = MsgType.CMD_ACK }
    data class ConfigReport(val payload: ConfigReportPayload) : UpstreamMessage { override val msgType = MsgType.CONFIG_REPORT }
    data class Pong(val payload: PongPayload) : UpstreamMessage { override val msgType = MsgType.PONG }
    data class AuthResult(val payload: AuthResultPayload) : UpstreamMessage { override val msgType = MsgType.AUTH_RESULT }
    data class AuthChallenge(val payload: AuthChallengePayload) : UpstreamMessage { override val msgType = MsgType.AUTH_CHALLENGE }
    data class DebugTelem(val payload: DebugTelemPayload) : UpstreamMessage { override val msgType = MsgType.DEBUG_TELEM }
    data class PairResult(val payload: PairResultPayload) : UpstreamMessage { override val msgType = MsgType.PAIR_RESULT }
}

sealed interface MessageDecodeResult<out T> {
    data class Success<T>(val message: T) : MessageDecodeResult<T>
    data class Unsupported(val rawMsgType: Int, val payload: ByteArray) : MessageDecodeResult<Nothing> {
        override fun equals(other: Any?): Boolean =
            this === other || (other is Unsupported && rawMsgType == other.rawMsgType && payload.contentEquals(other.payload))
        override fun hashCode(): Int = 31 * rawMsgType + payload.contentHashCode()
    }
    data class Failure(val error: ErrorCode) : MessageDecodeResult<Nothing>
}