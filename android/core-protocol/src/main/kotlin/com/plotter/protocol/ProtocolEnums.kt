package com.plotter.protocol

enum class MsgType(val code: Int) {
    MOTION(0x01), ARC(0x02), JOG(0x03), SYSTEM(0x04), CONFIG_GET(0x05),
    CONFIG_SET(0x06), PING(0x07), AUTH_HANDSHAKE(0x08), WIFI_CONFIG(0x09), PAIR_REQUEST(0x0A),
    TELEMETRY(0x81), CMD_ACK(0x82), CONFIG_REPORT(0x83), PONG(0x84),
    AUTH_RESULT(0x85), AUTH_CHALLENGE(0x86), DEBUG_TELEM(0x87), PAIR_RESULT(0x88);
    companion object {
        private val byCode = entries.associateBy { it.code }
        fun fromCode(code: Int): MsgType? = byCode[code and 0xFF]
    }
}

enum class MotionCmd(val code: Int) {
    LINEAR_MOVE(0x01), RAPID_MOVE(0x02), PEN_UP(0x03), PEN_DOWN(0x04), DWELL(0x05);
    companion object {
        private val byCode = entries.associateBy { it.code }
        fun fromCode(code: Int): MotionCmd? = byCode[code and 0xFF]
    }
}

enum class SystemAction(val code: Int) {
    SET_ZERO(0x01), HOME(0x02), PAUSE(0x03), RESUME(0x04), EMERGENCY_STOP(0x05),
    CLEAR_ERROR(0x06), FLUSH_QUEUE(0x07), DEENERGIZE(0x08), PLAY_JINGLE(0x09),
    REQUEST_TELEMETRY(0x0A), BEGIN_JOB(0x0B), PEN_UP(0x0C), PEN_DOWN(0x0D),
    RESET_PAIRING(0x0E), SET_DEBUG_TELEM(0x0F), CAL_BEGIN(0x10), CAL_ABORT(0x11), CAL_STEP_DONE(0x12);
    companion object {
        private val byCode = entries.associateBy { it.code }
        fun fromCode(code: Int): SystemAction? = byCode[code and 0xFF]
    }
}

enum class CalProbeMode(val code: Int) {
    POS_X(0), NEG_X(1), POS_Y(2), NEG_Y(3), BACKLASH_X(4), BACKLASH_Y(5), MANUAL(6);
    companion object {
        private val byCode = entries.associateBy { it.code }
        fun fromCode(code: Int): CalProbeMode? = byCode[code and 0xFF]
    }
}

enum class PlotterAxis(val code: Int) {
    X(0), Y(1), Z(2);
    companion object {
        private val byCode = entries.associateBy { it.code }
        fun fromCode(code: Int): PlotterAxis? = byCode[code and 0xFF]
    }
}

enum class SystemState(val code: Int) {
    BOOTING(0), IDLE(1), STREAMING(2), HOLD_PAUSED(3), HOMING(4), ERROR(5), ESTOP_LATCH(6), CALIBRATING(7);
    companion object {
        private val byCode = entries.associateBy { it.code }
        fun fromCode(code: Int): SystemState? = byCode[code and 0xFF]
    }
}

enum class ErrorCode(val code: Int) {
    NONE(0), SOFT_LIMIT_EXCEEDED(1), BUFFER_OVERRUN(2), INVALID_CHECKSUM(3), INVALID_FRAME(4),
    UNSUPPORTED_MSG(5), INVALID_STATE(6), AUTH_REQUIRED(7), COMM_TIMEOUT(8),
    THERMAL_SHUTDOWN(9), MOTOR_STALL(10), CLIENT_BUSY(11),
    VERSION_MISMATCH(12), RATE_LIMITED(13), UNPAIRED(14);
    companion object {
        private val byCode = entries.associateBy { it.code }
        fun fromCode(code: Int): ErrorCode? = byCode[code and 0xFF]
    }
}

enum class BacklashMode(val code: Int) {
    DISABLED(0), FIRMWARE(1);
    companion object {
        private val byCode = entries.associateBy { it.code }
        fun fromCode(code: Int): BacklashMode? = byCode[code and 0xFF]
    }
}

enum class AuthMode(val code: Int) {
    NONE(0), HMAC_SHA256(1), TOFU_UNPAIRED(2);
    companion object {
        private val byCode = entries.associateBy { it.code }
        fun fromCode(code: Int): AuthMode? = byCode[code and 0xFF]
    }
}

enum class AuthStatus(val code: Int) {
    OK(0), INVALID_SIG(1), EXPIRED(2), REPLAYED_NONCE(3),
    RATE_LIMITED(4), VERSION_MISMATCH(5), UNPAIRED(6);
    companion object {
        private val byCode = entries.associateBy { it.code }
        fun fromCode(code: Int): AuthStatus? = byCode[code and 0xFF]
    }
}

enum class PairStatus(val code: Int) {
    OK(0), ALREADY_PAIRED(1), VERSION_MISMATCH(2), DISABLED(3), RATE_LIMITED(4);
    companion object {
        private val byCode = entries.associateBy { it.code }
        fun fromCode(code: Int): PairStatus? = byCode[code and 0xFF]
    }
}

enum class WifiMode(val code: Int) {
    AUTO_FALLBACK(0), AP_ONLY(1), STA_ONLY(2), AP_STA(3);
    companion object {
        private val byCode = entries.associateBy { it.code }
        fun fromCode(code: Int): WifiMode? = byCode[code and 0xFF]
    }
}