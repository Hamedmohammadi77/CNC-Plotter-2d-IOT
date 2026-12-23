package com.plotter.protocol

object ProtocolContract {
    const val PROTOCOL_VERSION: Int = 2
    const val MAGIC_DOWNSTREAM: Int = 0xAA55
    const val MAGIC_UPSTREAM: Int = 0xBB55
    const val FRAME_HEADER_SIZE: Int = 4
    const val FRAME_CRC_SIZE: Int = 1
    const val FRAME_OVERHEAD: Int = FRAME_HEADER_SIZE + FRAME_CRC_SIZE
    const val MAX_PAYLOAD_SIZE: Int = 240
    const val MAX_FRAME_SIZE: Int = FRAME_OVERHEAD + MAX_PAYLOAD_SIZE
    const val MAX_WS_RX_BYTES: Int = 2048
    const val RING_BUFFER_CAPACITY: Int = 32
    const val MIN_STEP_DELAY_US: Int = 700
    const val KEEPALIVE_INTERVAL_MS: Long = 1000L
    const val COMM_TIMEOUT_MS: Long = 3000L
    const val DEBUG_TELEM_INTERVAL_MS: Long = 200L
    const val DEFAULT_PORT: Int = 8080
    const val WS_CLOSE_CLIENT_BUSY: Int = 4001
    const val AUTH_SECRET_SIZE: Int = 16
    const val AUTH_NONCE_WINDOW: Int = 64
    const val AUTH_MAX_FAIL_STREAK: Int = 5
    const val FILE_META_MAX_BYTES: Int = 1024
    const val COORD_UNCHANGED: Short = Short.MIN_VALUE
    const val Z_USE_DEFAULT: Short = Short.MAX_VALUE
    const val DEFAULT_STEPS_PER_MM_X100: Int = 6519
    const val DEFAULT_BACKLASH_STEPS: Int = 22
    const val DEFAULT_MAX_TRAVEL_X: Int = 10000
    const val DEFAULT_MAX_TRAVEL_Y: Int = 10000
    const val DEFAULT_Z_UP_POS: Short = 500
    const val DEFAULT_Z_DOWN_POS: Short = 0
    const val DEFAULT_Z_MIN_POS: Short = -200
    const val DEFAULT_Z_MAX_POS: Short = 1000
    const val DEFAULT_DRAW_DELAY_US: Int = 1500
    const val DEFAULT_RAPID_DELAY_US: Int = 1000
    const val DEFAULT_Z_DELAY_US: Int = 2000
    const val DEFAULT_PEN_SETTLE_MS: Int = 85
    const val DEFAULT_COIL_TIMEOUT_MS: Int = 500
}