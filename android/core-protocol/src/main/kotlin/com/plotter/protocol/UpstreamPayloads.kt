package com.plotter.protocol

data class TelemetryPayload(
    val lastAckSeq: Long, val currentX: Short, val currentY: Short, val currentZ: Short,
    val freeSlots: Int, val state: SystemState, val errorCode: ErrorCode,
    val statusFlags: Int, val activeDelayUs: Int
)

data class CmdAckPayload(
    val refSeqId: Long, val ackedMsgType: Int, val errorCode: ErrorCode,
    val freeSlots: Int, val state: SystemState
) { val ackedType: MsgType? get() = MsgType.fromCode(ackedMsgType) }

data class ConfigReportPayload(
    val protocolVersion: Int, val ringBufferCapacity: Int, val featureFlags: Int,
    val fwVersion: Long, val bootId: Long, val config: ConfigPayload, val reportFlags: Int = 0
) {
    val isPaired: Boolean get() = (reportFlags and ReportFlags.PAIRED) != 0
    val isCalibrating: Boolean get() = (reportFlags and ReportFlags.CALIBRATING) != 0
}

data class PongPayload(val pingId: Long, val clientTimeMs: Long, val serverUptimeMs: Long)
data class AuthResultPayload(val status: AuthStatus, val protocolVersion: Int, val reserved: Int = 0, val sessionTtlS: Long)
data class AuthChallengePayload(val serverChallenge: Long, val sessionTtlS: Long, val protocolVersion: Int, val authMode: AuthMode, val reserved: Int = 0)

data class DebugTelemPayload(
    val freeHeap: Long, val maxStepJitterUs: Int, val chipTempX10C: Short,
    val coilPhaseXy: Int, val coilPhaseZ: Int, val queueHighWater: Int,
    val rssiDbm: Byte, val buttonMask: Int, val debugFlags: Int, val calStepSeq: Int
) {
    val coilNibbleX: Int get() = coilPhaseXy and 0x0F
    val coilNibbleY: Int get() = (coilPhaseXy ushr 4) and 0x0F
    val coilNibbleZ: Int get() = coilPhaseZ and 0x0F
    val chipTempC: Float get() = chipTempX10C / 10f
    val isPaired: Boolean get() = (debugFlags and DebugFlags.PAIRED) != 0
    val isCalActive: Boolean get() = (debugFlags and DebugFlags.CAL_ACTIVE) != 0
    val isCalStepReady: Boolean get() = (debugFlags and DebugFlags.CAL_STEP_READY) != 0
}

data class PairResultPayload(
    val status: PairStatus, val protocolVersion: Int, val reserved: Int = 0,
    val sessionTtlS: Long, val ownerSecret: ByteArray
) {
    init { require(ownerSecret.size == ProtocolContract.AUTH_SECRET_SIZE) }
    override fun equals(other: Any?): Boolean =
        this === other || (other is PairResultPayload && status == other.status &&
            protocolVersion == other.protocolVersion && reserved == other.reserved &&
            sessionTtlS == other.sessionTtlS && ownerSecret.contentEquals(other.ownerSecret))
    override fun hashCode(): Int {
        var r = status.hashCode()
        r = 31 * r + protocolVersion; r = 31 * r + reserved
        r = 31 * r + sessionTtlS.hashCode(); r = 31 * r + ownerSecret.contentHashCode()
        return r
    }
}