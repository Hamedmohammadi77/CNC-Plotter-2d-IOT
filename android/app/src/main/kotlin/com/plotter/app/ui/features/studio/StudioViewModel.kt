package com.plotter.app.ui.features.studio

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.plotter.engine.CalibrationSquarePattern
import com.plotter.engine.CompiledPlotJob
import com.plotter.engine.DiagnosticPatternRegistry
import com.plotter.engine.ParamValues
import com.plotter.engine.PlotStats
import com.plotter.engine.PluginCategory
import com.plotter.engine.VectorDocument
import com.plotter.engine.VectorPipeline
import com.plotter.protocol.ConfigPayload
import com.plotter.protocol.SystemState
import com.plotter.transport.ConnectionStatus
import com.plotter.transport.PlotterSessionManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@Immutable
data class StudioState(
    val connected: Boolean = false,
    val systemState: SystemState = SystemState.IDLE,
    val bedMaxXMm: Float = 100f,
    val bedMaxYMm: Float = 100f,
    val selectedCategory: PluginCategory = PluginCategory.CALIBRATION,
    val selectedPatternId: String = CalibrationSquarePattern.id,
    val params: ParamValues = ParamValues(),
    val enableBedClip: Boolean = false,
    val clipMarginMm: Float = 2f,
    val enableRdp: Boolean = false,
    val rdpEpsilonMm: Float = 0.15f,
    val dryRunMode: Boolean = false,
    val previewDocument: VectorDocument? = null,
    val previewStats: PlotStats? = null,
    val banner: String? = null
)

sealed interface StudioAction {
    data class SelectPattern(val id: String) : StudioAction
    data class UpdateParam(val key: String, val value: Any) : StudioAction
    data class SetBedClip(val enabled: Boolean) : StudioAction
    data class SetClipMargin(val mm: Float) : StudioAction
    data class SetRdp(val enabled: Boolean) : StudioAction
    data class SetRdpEpsilon(val mm: Float) : StudioAction
    data class SetDryRun(val enabled: Boolean) : StudioAction
    data object StartPlot : StudioAction
}

class StudioViewModel(
    private val session: PlotterSessionManager,
    private val draftHolder: StudioDraftHolder
) : ViewModel() {
    private val _state = MutableStateFlow(StudioState())
    val state: StateFlow<StudioState> = _state.asStateFlow()

    private var activeConfig: ConfigPayload = ConfigPayload.default()
    private var compiled: CompiledPlotJob? = null

    init {
        rebuild()
        viewModelScope.launch {
            session.state.collect { s ->
                val cfg = s.configReport?.config
                val changed = cfg != null && cfg != activeConfig
                if (cfg != null) activeConfig = cfg
                _state.update {
                    it.copy(
                        connected = s.connectionStatus == ConnectionStatus.Connected,
                        systemState = s.telemetry?.state ?: SystemState.IDLE,
                        bedMaxXMm = activeConfig.maxTravelX / 100f,
                        bedMaxYMm = activeConfig.maxTravelY / 100f
                    )
                }
                if (changed) rebuild()
            }
        }
        viewModelScope.launch {
            draftHolder.draft.collect { d ->
                _state.update {
                    it.copy(
                        selectedPatternId = d.patternId,
                        params = d.params,
                        enableBedClip = d.enableBedClip,
                        clipMarginMm = d.clipMarginMm,
                        enableRdp = d.enableRdp,
                        rdpEpsilonMm = d.rdpEpsilonMm
                    )
                }
                rebuild()
            }
        }
    }

    fun onAction(action: StudioAction) {
        when (action) {
            is StudioAction.SelectPattern -> draftHolder.update { it.copy(patternId = action.id, params = ParamValues()) }
            is StudioAction.UpdateParam -> draftHolder.update { it.copy(params = it.params.with(action.key, action.value)) }
            is StudioAction.SetBedClip -> draftHolder.update { it.copy(enableBedClip = action.enabled) }
            is StudioAction.SetClipMargin -> draftHolder.update { it.copy(clipMarginMm = action.mm) }
            is StudioAction.SetRdp -> draftHolder.update { it.copy(enableRdp = action.enabled) }
            is StudioAction.SetRdpEpsilon -> draftHolder.update { it.copy(rdpEpsilonMm = action.mm) }
            is StudioAction.SetDryRun -> _state.update { it.copy(dryRunMode = action.enabled) }
            StudioAction.StartPlot -> startPlot()
        }
    }

    private fun rebuild() {
        val d = draftHolder.draft.value
        val plugin = DiagnosticPatternRegistry.generatorById(d.patternId)
            ?: DiagnosticPatternRegistry.generators.first()
        val job = VectorPipeline.compile(
            generator = plugin,
            params = d.params,
            config = activeConfig,
            enableBedClip = d.enableBedClip,
            clipMarginMm = d.clipMarginMm,
            enableRdp = d.enableRdp,
            rdpEpsilonMm = d.rdpEpsilonMm
        )
        compiled = job
        _state.update { it.copy(previewDocument = job.document, previewStats = job.stats) }
    }

    private fun startPlot() {
        val job = compiled ?: return
        val dry = _state.value.dryRunMode
        session.clearInk()
        session.startStream(job.document.name, job.motions, dryRun = dry)
        _state.update { it.copy(banner = if (dry) "Started DRY-RUN: ${job.document.name}" else "Streaming: ${job.document.name}") }
    }
}