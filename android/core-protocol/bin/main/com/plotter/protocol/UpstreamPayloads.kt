package com.plotter.protocol

data class TelemetryPayload(
    val lastAckSeq: Long,
    val currentX: Short,
    val currentY: Short,
    val currentZ: Short,
    val freeSlots: Int,
    val state: SystemState,
    val errorCode: ErrorCode,
    val statusFlags: Int,
    val activeDelayUs: Int
)

data class CmdAckPayload(
    val refSeqId: Long,
    val ackedMsgType: Int,
    val errorCode: ErrorCode,
    val freeSlots: Int,
    val state: SystemState
) {
    val ackedType: MsgType?
        get() = MsgType.fromCode(ackedMsgType)
}

data class ConfigReportPayload(
    val protocolVersion: Int,
    val ringBufferCapacity: Int,
    val featureFlags: Int,
    val fwVersion: Long,
    val bootId: Long,
    val config: ConfigPayload
)

data class PongPayload(
    val pingId: Long,
    val clientTimeMs: Long,
    val serverUptimeMs: Long
)

data class AuthResultPayload(
    val status: AuthStatus,
    val protocolVersion: Int,
    val reserved: Int = 0,
    val sessionTtlS: Long
)

data class AuthChallengePayload(
    val serverChallenge: Long,
    val sessionTtlS: Long,
    val protocolVersion: Int,
    val authMode: AuthMode,
    val reserved: Int = 0
)