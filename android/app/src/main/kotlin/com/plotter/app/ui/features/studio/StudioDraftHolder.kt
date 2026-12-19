package com.plotter.app.ui.features.studio

import com.plotter.engine.CalibrationSquarePattern
import com.plotter.engine.ParamValues
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class StudioDraft(
    val patternId: String = CalibrationSquarePattern.id,
    val params: ParamValues = ParamValues(),
    val enableBedClip: Boolean = false,
    val clipMarginMm: Float = 2f,
    val enableRdp: Boolean = false,
    val rdpEpsilonMm: Float = 0.15f
)

class StudioDraftHolder {
    private val _draft = MutableStateFlow(StudioDraft())
    val draft: StateFlow<StudioDraft> = _draft.asStateFlow()

    fun update(transform: (StudioDraft) -> StudioDraft) {
        _draft.update(transform)
    }
}