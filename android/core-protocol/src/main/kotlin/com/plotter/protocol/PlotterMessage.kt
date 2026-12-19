package com.plotter.protocol

sealed interface DownstreamMessage {
    val msgType: MsgType

    data class Motion(val payload: MotionPayload) : DownstreamMessage {
        override val msgType: MsgType = MsgType.MOTION
    }

    data class Arc(val payload: ArcPayload) : DownstreamMessage {
        override val msgType: MsgType = MsgType.ARC
    }

    data class Jog(val payload: JogPayload) : DownstreamMessage {
        override val msgType: MsgType = MsgType.JOG
    }

    data class System(val payload: SystemPayload) : DownstreamMessage {
        override val msgType: MsgType = MsgType.SYSTEM
    }

    data object ConfigGet : DownstreamMessage {
        override val msgType: MsgType = MsgType.CONFIG_GET
    }

    data class ConfigSet(val payload: ConfigPayload) : DownstreamMessage {
        override val msgType: MsgType = MsgType.CONFIG_SET
    }

    data class Ping(val payload: PingPayload) : DownstreamMessage {
        override val msgType: MsgType = MsgType.PING
    }

    data class AuthHandshake(val payload: AuthHandshakePayload) : DownstreamMessage {
        override val msgType: MsgType = MsgType.AUTH_HANDSHAKE
    }

    data class WifiConfig(val payload: WifiConfigPayload) : DownstreamMessage {
        override val msgType: MsgType = MsgType.WIFI_CONFIG
    }
}

sealed interface UpstreamMessage {
    val msgType: MsgType

    data class Telemetry(val payload: TelemetryPayload) : UpstreamMessage {
        override val msgType: MsgType = MsgType.TELEMETRY
    }

    data class CmdAck(val payload: CmdAckPayload) : UpstreamMessage {
        override val msgType: MsgType = MsgType.CMD_ACK
    }

    data class ConfigReport(val payload: ConfigReportPayload) : UpstreamMessage {
        override val msgType: MsgType = MsgType.CONFIG_REPORT
    }

    data class Pong(val payload: PongPayload) : UpstreamMessage {
        override val msgType: MsgType = MsgType.PONG
    }

    data class AuthResult(val payload: AuthResultPayload) : UpstreamMessage {
        override val msgType: MsgType = MsgType.AUTH_RESULT
    }

    data class AuthChallenge(val payload: AuthChallengePayload) : UpstreamMessage {
        override val msgType: MsgType = MsgType.AUTH_CHALLENGE
    }
}

sealed interface MessageDecodeResult<out T> {
    data class Success<T>(val message: T) : MessageDecodeResult<T>
    data class Unsupported(val rawMsgType: Int, val payload: ByteArray) : MessageDecodeResult<Nothing> {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is Unsupported) return false
            return rawMsgType == other.rawMsgType && payload.contentEquals(other.payload)
        }

        override fun hashCode(): Int = 31 * rawMsgType + payload.contentHashCode()
    }
    data class Failure(val error: ErrorCode) : MessageDecodeResult<Nothing>
}