package com.plotter.protocol

object MotionFlags { const val Z_FIRST = 1 shl 0; const val END_CONTOUR = 1 shl 1; const val END_JOB = 1 shl 2 }
object ArcFlags { const val CLOCKWISE = 1 shl 0; const val END_CONTOUR = 1 shl 1; const val END_JOB = 1 shl 2 }
object JogFlags { const val BYPASS_LIMITS = 1 shl 0 }
object ZeroMask { const val X = 1 shl 0; const val Y = 1 shl 1; const val Z = 1 shl 2; const val XY = X or Y; const val ALL = X or Y or Z }
object ConfigFlags { const val PERSIST_NVS = 1 shl 0; const val APPLY_NOW = 1 shl 1 }
object AxisInvertMask { const val INVERT_X = 1 shl 0; const val INVERT_Y = 1 shl 1; const val INVERT_Z = 1 shl 2; const val SWAP_XY = 1 shl 3; const val VALID_MASK = 0x0F }
object WifiFlags { const val PERSIST_NVS = 1 shl 0; const val RECONNECT_NOW = 1 shl 1 }
object StatusFlags {
    const val COIL_X = 1 shl 0; const val COIL_Y = 1 shl 1; const val COIL_Z = 1 shl 2
    const val PEN_DOWN = 1 shl 3; const val ZEROED = 1 shl 4; const val AUTH_OK = 1 shl 5
    const val OFFLINE_JOB = 1 shl 6; const val DRY_RUN = 1 shl 7
}
object ReportFlags { const val PAIRED = 1 shl 0; const val CALIBRATING = 1 shl 1 }
object DebugFlags { const val PAIRED = 1 shl 0; const val CAL_ACTIVE = 1 shl 1; const val CAL_STEP_READY = 1 shl 2 }
object ButtonMask {
    const val ESTOP = 1 shl 0; const val PAUSE_RESUME = 1 shl 1; const val HOME = 1 shl 2
    const val PEN_TOGGLE = 1 shl 3; const val JOY_SW = 1 shl 4
}
object FeatureFlags {
    const val AUTH_REQUIRED = 1 shl 0; const val TFT_HUD = 1 shl 1; const val KEYPAD = 1 shl 2
    const val LITTLEFS = 1 shl 3; const val BI_ARC = 1 shl 4; const val CHIPTUNE = 1 shl 5
    const val FW_BACKLASH = 1 shl 6; const val WIFI_PROV = 1 shl 7; const val TOFU_PAIRING = 1 shl 8
    const val DEBUG_TELEM = 1 shl 9; const val CAL_PROBE = 1 shl 10; const val STATUS_LED = 1 shl 11
}