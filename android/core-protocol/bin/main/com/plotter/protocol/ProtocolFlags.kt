package com.plotter.protocol

object MotionFlags {
    const val Z_FIRST: Int = 1 shl 0
    const val END_CONTOUR: Int = 1 shl 1
    const val END_JOB: Int = 1 shl 2
}

object ArcFlags {
    const val CLOCKWISE: Int = 1 shl 0
    const val END_CONTOUR: Int = 1 shl 1
    const val END_JOB: Int = 1 shl 2
}

object JogFlags {
    const val BYPASS_LIMITS: Int = 1 shl 0
}

object ZeroMask {
    const val X: Int = 1 shl 0
    const val Y: Int = 1 shl 1
    const val Z: Int = 1 shl 2
    const val XY: Int = X or Y
    const val ALL: Int = X or Y or Z
}

object ConfigFlags {
    const val PERSIST_NVS: Int = 1 shl 0
    const val APPLY_NOW: Int = 1 shl 1
}

object AxisInvertMask {
    const val INVERT_X: Int = 1 shl 0
    const val INVERT_Y: Int = 1 shl 1
    const val INVERT_Z: Int = 1 shl 2
    const val SWAP_XY: Int = 1 shl 3
    const val VALID_MASK: Int = 0x0F
}

object WifiFlags {
    const val PERSIST_NVS: Int = 1 shl 0
    const val RECONNECT_NOW: Int = 1 shl 1
}

object StatusFlags {
    const val COIL_X: Int = 1 shl 0
    const val COIL_Y: Int = 1 shl 1
    const val COIL_Z: Int = 1 shl 2
    const val PEN_DOWN: Int = 1 shl 3
    const val ZEROED: Int = 1 shl 4
    const val AUTH_OK: Int = 1 shl 5
    const val OFFLINE_JOB: Int = 1 shl 6
    const val DRY_RUN: Int = 1 shl 7
}

object FeatureFlags {
    const val AUTH_REQUIRED: Int = 1 shl 0
    const val TFT_HUD: Int = 1 shl 1
    const val KEYPAD: Int = 1 shl 2
    const val LITTLEFS: Int = 1 shl 3
    const val BI_ARC: Int = 1 shl 4
    const val CHIPTUNE: Int = 1 shl 5
    const val FW_BACKLASH: Int = 1 shl 6
    const val WIFI_PROV: Int = 1 shl 7
}