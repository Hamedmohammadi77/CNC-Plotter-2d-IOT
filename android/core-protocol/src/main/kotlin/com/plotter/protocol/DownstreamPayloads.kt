package com.plotter.protocol

object PayloadSizes {
    const val MOTION: Int = 14
    const val ARC: Int = 20
    const val JOG: Int = 8
    const val SYSTEM: Int = 2
    const val CONFIG_GET: Int = 0
    const val CONFIG: Int = 36
    const val PING: Int = 12
    const val AUTH_HANDSHAKE: Int = 36
    const val WIFI_CONFIG: Int = 100
    const val TELEMETRY: Int = 16
    const val CMD_ACK: Int = 8
    const val CONFIG_REPORT: Int = 48
    const val PONG: Int = 20
    const val AUTH_RESULT: Int = 8
    const val AUTH_CHALLENGE: Int = 16
    const val FILE_HEADER: Int = 16
}

data class MotionPayload(
    val seqId: Long,
    val cmd: MotionCmd,
    val flags: Int = 0,
    val targetX: Short = ProtocolContract.COORD_UNCHANGED,
    val targetY: Short = ProtocolContract.COORD_UNCHANGED,
    val targetZ: Short = ProtocolContract.COORD_UNCHANGED,
    val stepDelayUs: Int = 0
)

data class ArcPayload(
    val seqId: Long,
    val flags: Int = 0,
    val reserved: Int = 0,
    val endX: Short,
    val endY: Short,
    val endZ: Short = ProtocolContract.COORD_UNCHANGED,
    val centerDx: Short,
    val centerDy: Short,
    val stepDelayUs: Int = 0,
    val maxChordErr: Int = 5
)

data class JogPayload(
    val stepDelta: Int,
    val stepDelayUs: Int = 0,
    val axis: PlotterAxis,
    val flags: Int = 0
)

data class SystemPayload(
    val action: SystemAction,
    val param: Int = 0
)

data class ConfigPayload(
    val flags: Int = ConfigFlags.PERSIST_NVS or ConfigFlags.APPLY_NOW,
    val backlashMode: BacklashMode = BacklashMode.FIRMWARE,
    val axisInvertMask: Int = 0,
    val reserved: Int = 0,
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
    companion object {
        fun default(): ConfigPayload = ConfigPayload()
    }
}

data class PingPayload(
    val pingId: Long,
    val clientTimeMs: Long
)

data class AuthHandshakePayload(
    val clientNonce: Long,
    val hmacSha256: ByteArray
) {
    init {
        require(hmacSha256.size == 32)
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is AuthHandshakePayload) return false
        return clientNonce == other.clientNonce && hmacSha256.contentEquals(other.hmacSha256)
    }

    override fun hashCode(): Int = 31 * clientNonce.hashCode() + hmacSha256.contentHashCode()
}

data class WifiConfigPayload(
    val wifiMode: WifiMode,
    val flags: Int = WifiFlags.PERSIST_NVS or WifiFlags.RECONNECT_NOW,
    val ssid: String = "",
    val password: String = ""
) {
    companion object {
        const val SSID_FIELD_BYTES: Int = 33
        const val PASSWORD_FIELD_BYTES: Int = 65
    }
}