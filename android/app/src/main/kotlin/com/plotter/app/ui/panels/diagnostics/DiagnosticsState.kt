package com.plotter.app.ui.panels.diagnostics

import androidx.compose.runtime.Immutable
import com.plotter.protocol.BacklashMode
import com.plotter.protocol.ConfigPayload
import com.plotter.transport.ProtocolSelfTestReport
import com.plotter.transport.WireFrameEntry

@Immutable
data class DiagnosticsState(
    val connected: Boolean = false,
    val canEditConfig: Boolean = false,
    val protocolVersion: Int = 1,
    val ringBufferCapacity: Int = 32,
    val featureFlags: Int = 0,
    val fwVersionHex: String = "-",
    val bootIdHex: String = "-",
    val axisInvertMask: Int = 0,
    val backlashMode: BacklashMode = BacklashMode.FIRMWARE,
    val backlashXText: String = ConfigPayload.default().backlashStepsX.toString(),
    val backlashYText: String = ConfigPayload.default().backlashStepsY.toString(),
    val stepsXText: String = ConfigPayload.default().stepsPerMmXX100.toString(),
    val stepsYText: String = ConfigPayload.default().stepsPerMmYX100.toString(),
    val stepsZText: String = ConfigPayload.default().stepsPerMmZX100.toString(),
    val maxTravelXText: String = ConfigPayload.default().maxTravelX.toString(),
    val maxTravelYText: String = ConfigPayload.default().maxTravelY.toString(),
    val zUpText: String = ConfigPayload.default().zUpPos.toString(),
    val zDownText: String = ConfigPayload.default().zDownPos.toString(),
    val zMinText: String = ConfigPayload.default().zMinPos.toString(),
    val zMaxText: String = ConfigPayload.default().zMaxPos.toString(),
    val drawDelayText: String = ConfigPayload.default().defaultDrawDelayUs.toString(),
    val rapidDelayText: String = ConfigPayload.default().defaultRapidDelayUs.toString(),
    val zDelayText: String = ConfigPayload.default().defaultZDelayUs.toString(),
    val penSettleText: String = ConfigPayload.default().penSettleMs.toString(),
    val coilTimeoutText: String = ConfigPayload.default().coilIdleTimeoutMs.toString(),
    val applyNow: Boolean = true,
    val persistNvs: Boolean = true,
    val expectedMmText: String = "50",
    val measuredXMmText: String = "",
    val measuredYMmText: String = "",
    val configBanner: String? = null,
    val hideNoiseFrames: Boolean = true,
    val wireEntries: List<WireFrameEntry> = emptyList(),
    val isRunningSelfTest: Boolean = false,
    val selfTestReport: ProtocolSelfTestReport? = null
)

sealed interface DiagnosticsAction {
    data object RefreshConfig : DiagnosticsAction
    data object PushConfig : DiagnosticsAction
    data class ToggleAxisBit(val bit: Int) : DiagnosticsAction
    data class SetBacklashMode(val mode: BacklashMode) : DiagnosticsAction
    data class UpdateField(val field: ConfigField, val value: String) : DiagnosticsAction
    data class SetApplyNow(val enabled: Boolean) : DiagnosticsAction
    data class SetPersistNvs(val enabled: Boolean) : DiagnosticsAction
    data object ApplyRulerCalibration : DiagnosticsAction
    data class SetHideNoiseFrames(val enabled: Boolean) : DiagnosticsAction
    data object ClearWireLog : DiagnosticsAction
    data object PingNow : DiagnosticsAction
    data object RunSelfTest : DiagnosticsAction
}

enum class ConfigField {
    BACKLASH_X,
    BACKLASH_Y,
    STEPS_X,
    STEPS_Y,
    STEPS_Z,
    MAX_TRAVEL_X,
    MAX_TRAVEL_Y,
    Z_UP,
    Z_DOWN,
    Z_MIN,
    Z_MAX,
    DRAW_DELAY,
    RAPID_DELAY,
    Z_DELAY,
    PEN_SETTLE,
    COIL_TIMEOUT,
    EXPECTED_MM,
    MEASURED_X_MM,
    MEASURED_Y_MM
}