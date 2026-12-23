package com.plotter.protocol

object PayloadSizes {
    const val MOTION = 14; const val ARC = 20; const val JOG = 8; const val SYSTEM = 2
    const val CONFIG_GET = 0; const val CONFIG = 36; const val PING = 12
    const val AUTH_HANDSHAKE = 36; const val WIFI_CONFIG = 100; const val PAIR_REQUEST = 4
    const val TELEMETRY = 16; const val CMD_ACK = 8; const val CONFIG_REPORT = 52
    const val PONG = 20; const val AUTH_RESULT = 8; const val AUTH_CHALLENGE = 16
    const val DEBUG_TELEM = 16; const val PAIR_RESULT = 24; const val FILE_HEADER = 16
}

data class MotionPayload(
    val seqId: Long, val cmd: MotionCmd, val flags: Int = 0,
    val targetX: Short = ProtocolContract.COORD_UNCHANGED,
    val targetY: Short = ProtocolContract.COORD_UNCHANGED,
    val targetZ: Short = ProtocolContract.COORD_UNCHANGED,
    val stepDelayUs: Int = 0
)

data class ArcPayload(
    val seqId: Long, val flags: Int = 0, val reserved: Int = 0,
    val endX: Short, val endY: Short, val endZ: Short = ProtocolContract.COORD_UNCHANGED,
    val centerDx: Short, val centerDy: Short, val stepDelayUs: Int = 0, val maxChordErr: Int = 5
)

data class JogPayload(val stepDelta: Int, val stepDelayUs: Int = 0, val axis: PlotterAxis, val flags: Int = 0)
data class SystemPayload(val action: SystemAction, val param: Int = 0)

data class ConfigPayload(
    val flags: Int = ConfigFlags.PERSIST_NVS or ConfigFlags.APPLY_NOW,
    val backlashMode: BacklashMode = BacklashMode.FIRMWARE,
    val axisInvertMask: Int = 0, val reserved: Int = 0,
    val backlashStepsX: Int = ProtocolContract.DEFAULT_BACKLASH_STEPS,
    val backlashStepsY: Int = ProtocolContract.DEFAULT_BACKLASH_STEPS,
    val defaultDrawDelayUs: Int = ProtocolContract.DEFAULT_DRAW_DELAY_US,
    val defaultRapidDelayUs: Int = ProtocolContract.DEFAULT_RAPID_DELAY_US,
    val defaultZDelayUs: Int = ProtocolContract.DEFAULT_Z_DELAY_US,
    val penSettleMs: Int = ProtocolContract.DEFAULT_PEN_SETTLE_MS,
    val zUpPos: Short = ProtocolContract.DEFAULT_Z_UP_POS,
    val zDownPos: Short = ProtocolContract.DEFAULT_Z_DOWN_POS,
    val zMinPos: Short = ProtocolContract.DEFAULT_Z_MIN_POS,
    val zMaxPos: Short = ProtocolContract.DEFAULT_Z_MAX_POS,
    val maxTravelX: Int = ProtocolContract.DEFAULT_MAX_TRAVEL_X,
    val maxTravelY: Int = ProtocolContract.DEFAULT_MAX_TRAVEL_Y,
    val stepsPerMmXX100: Int = ProtocolContract.DEFAULT_STEPS_PER_MM_X100,
    val stepsPerMmYX100: Int = ProtocolContract.DEFAULT_STEPS_PER_MM_X100,
    val stepsPerMmZX100: Int = ProtocolContract.DEFAULT_STEPS_PER_MM_X100,
    val coilIdleTimeoutMs: Int = ProtocolContract.DEFAULT_COIL_TIMEOUT_MS
) {
    companion object { fun default(): ConfigPayload = ConfigPayload() }
}

data class PingPayload(val pingId: Long, val clientTimeMs: Long)

data class AuthHandshakePayload(val clientNonce: Long, val hmacSha256: ByteArray) {
    init { require(hmacSha256.size == 32) }
    override fun equals(other: Any?): Boolean =
        this === other || (other is AuthHandshakePayload && clientNonce == other.clientNonce && hmacSha256.contentEquals(other.hmacSha256))
    override fun hashCode(): Int = 31 * clientNonce.hashCode() + hmacSha256.contentHashCode()
}

data class WifiConfigPayload(
    val wifiMode: WifiMode, val flags: Int = WifiFlags.PERSIST_NVS or WifiFlags.RECONNECT_NOW,
    val ssid: String = "", val password: String = ""
) {
    companion object { const val SSID_FIELD_BYTES = 33; const val PASSWORD_FIELD_BYTES = 65 }
}

data class PairRequestPayload(
    val protocolVersion: Int = ProtocolContract.PROTOCOL_VERSION,
    val flags: Int = 0,
    val reserved: Int = 0
)