package com.plotter.app.ui.panels.control

import androidx.compose.runtime.Immutable
import com.plotter.engine.CalibrationSquarePattern
import com.plotter.engine.ParamValues
import com.plotter.engine.PlotStats
import com.plotter.engine.VectorDocument
import com.plotter.protocol.PlotterAxis
import com.plotter.protocol.SystemState
import com.plotter.transport.StreamPhase

@Immutable
data class ToolheadPos(
    val xMm: Float = 0f,
    val yMm: Float = 0f,
    val zMm: Float = 5f,
    val penDown: Boolean = false
)

@Immutable
data class ControlState(
    val connected: Boolean = false,
    val systemState: SystemState = SystemState.IDLE,
    val bedMaxXMm: Float = 100f,
    val bedMaxYMm: Float = 100f,
    val jogStepSize: Int = 65,
    val jogDelayUs: Int = 1000,
    val bypassSoftLimits: Boolean = false,
    val selectedPatternId: String = CalibrationSquarePattern.id,
    val patternParams: ParamValues = ParamValues(),
    val dryRunMode: Boolean = false,
    val previewDocument: VectorDocument? = null,
    val previewStats: PlotStats? = null,
    val streamPhase: StreamPhase = StreamPhase.Idle,
    val showPlannedOverlay: Boolean = true,
    val showTravelLines: Boolean = true,
    val commandBanner: String? = null
)

sealed interface ControlAction {
    data class Jog(val axis: PlotterAxis, val direction: Int) : ControlAction
    data class SetJogStepSize(val steps: Int) : ControlAction
    data class SetJogDelayUs(val delayUs: Int) : ControlAction
    data class SetBypassSoftLimits(val enabled: Boolean) : ControlAction
    data object PenUp : ControlAction
    data object PenDown : ControlAction
    data class SetZero(val mask: Int) : ControlAction
    data class Home(val includeZ: Boolean) : ControlAction
    data object Deenergize : ControlAction
    data class PlayJingle(val melodyId: Int) : ControlAction
    data class SelectPattern(val id: String) : ControlAction
    data class UpdateParam(val key: String, val value: Any) : ControlAction
    data class SetDryRun(val enabled: Boolean) : ControlAction
    data object StartSelectedPattern : ControlAction
    data object PauseStream : ControlAction
    data object ResumeStream : ControlAction
    data object AbortStream : ControlAction
    data class SetShowPlanned(val enabled: Boolean) : ControlAction
    data class SetShowTravel(val enabled: Boolean) : ControlAction
    data object ClearVirtualPaper : ControlAction
}