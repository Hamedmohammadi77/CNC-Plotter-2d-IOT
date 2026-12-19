package com.plotter.app.ui.features.studio

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.plotter.engine.AmFmSquigglePlugin
import com.plotter.engine.BedTransform
import com.plotter.engine.CalibrationSquarePattern
import com.plotter.engine.CompiledPlotJob
import com.plotter.engine.PaperPreset
import com.plotter.engine.ParamValues
import com.plotter.engine.PlotStats
import com.plotter.engine.PluginCategory
import com.plotter.engine.Point2D
import com.plotter.engine.VectorDocument
import com.plotter.protocol.ConfigPayload
import com.plotter.protocol.SystemState
import com.plotter.transport.ConnectionStatus
import com.plotter.transport.PlotterSessionManager
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Immutable
data class StudioState(
    val connected: Boolean = false,
    val systemState: SystemState = SystemState.IDLE,
    val bedMaxXMm: Float = 100f,
    val bedMaxYMm: Float = 100f,
    val selectedCategory: PluginCategory = PluginCategory.CALIBRATION,
    val selectedPatternId: String = CalibrationSquarePattern.id,
    val params: ParamValues = ParamValues(),
    val imageLabel: String? = null,
    val isLoadingImage: Boolean = false,
    val freehandStrokes: List<List<Point2D>> = emptyList(),
    val paperPreset: PaperPreset = PaperPreset.FULL_BED,
    val transform: BedTransform = BedTransform(),
    val enableAntiSmudge: Boolean = false,
    val antiSmudgeBandMm: Float = 10f,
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
    data class SelectCategory(val category: PluginCategory) : StudioAction
    data class SelectPattern(val id: String) : StudioAction
    data class UpdateParam(val key: String, val value: Any) : StudioAction
    data class LoadImage(val uriString: String) : StudioAction
    data object ClearImage : StudioAction
    data class AddFreehandStroke(val points: List<Point2D>) : StudioAction
    data object UndoFreehandStroke : StudioAction
    data object ClearFreehand : StudioAction
    data class SetPaperPreset(val preset: PaperPreset) : StudioAction
    data class SetTransform(val transform: BedTransform) : StudioAction
    data object ResetTransform : StudioAction
    data class SetAntiSmudge(val enabled: Boolean) : StudioAction
    data class SetAntiSmudgeBand(val mm: Float) : StudioAction
    data class SetBedClip(val enabled: Boolean) : StudioAction
    data class SetClipMargin(val mm: Float) : StudioAction
    data class SetRdp(val enabled: Boolean) : StudioAction
    data class SetRdpEpsilon(val mm: Float) : StudioAction
    data class SetDryRun(val enabled: Boolean) : StudioAction
    data object StartPlot : StudioAction
}

class StudioViewModel(
    private val session: PlotterSessionManager,
    private val draftHolder: StudioDraftHolder,
    private val imageLoader: LuminanceImageLoader,
    private val computeDispatcher: CoroutineDispatcher = Dispatchers.Default
) : ViewModel() {
    private val _state = MutableStateFlow(StudioState())
    val state: StateFlow<StudioState> = _state.asStateFlow()

    private var activeConfig: ConfigPayload = ConfigPayload.default()
    private var compiled: CompiledPlotJob? = null
    private var compileJob: Job? = null

    init {
        scheduleRebuild()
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
                if (changed) scheduleRebuild()
            }
        }
        viewModelScope.launch {
            draftHolder.draft.collect { d ->
                _state.update {
                    it.copy(
                        selectedCategory = d.category,
                        selectedPatternId = d.patternId,
                        params = d.params,
                        imageLabel = d.imageLabel,
                        freehandStrokes = d.freehandStrokes,
                        paperPreset = d.paperPreset,
                        transform = d.transform,
                        enableAntiSmudge = d.enableAntiSmudge,
                        antiSmudgeBandMm = d.antiSmudgeBandMm,
                        enableBedClip = d.enableBedClip,
                        clipMarginMm = d.clipMarginMm,
                        enableRdp = d.enableRdp,
                        rdpEpsilonMm = d.rdpEpsilonMm
                    )
                }
                scheduleRebuild()
            }
        }
    }

    fun onAction(action: StudioAction) {
        when (action) {
            is StudioAction.SelectCategory -> draftHolder.update { cur ->
                val nextPattern = when (action.category) {
                    PluginCategory.IMAGE_CV -> AmFmSquigglePlugin.id
                    PluginCategory.CALIBRATION -> CalibrationSquarePattern.id
                    PluginCategory.GENERATIVE -> cur.patternId
                    PluginCategory.TEXT -> cur.patternId
                }
                val resetParams = action.category != cur.category &&
                    (action.category == PluginCategory.IMAGE_CV || action.category == PluginCategory.CALIBRATION)
                cur.copy(
                    category = action.category,
                    patternId = nextPattern,
                    params = if (resetParams) ParamValues() else cur.params
                )
            }
            is StudioAction.SelectPattern -> draftHolder.update { it.copy(patternId = action.id, params = ParamValues()) }
            is StudioAction.UpdateParam -> draftHolder.update { it.copy(params = it.params.with(action.key, action.value)) }
            is StudioAction.LoadImage -> loadImage(action.uriString)
            StudioAction.ClearImage -> draftHolder.update { it.copy(image = null, imageLabel = null) }
            is StudioAction.AddFreehandStroke -> draftHolder.update { it.copy(freehandStrokes = it.freehandStrokes + listOf(action.points)) }
            StudioAction.UndoFreehandStroke -> draftHolder.update {
                if (it.freehandStrokes.isEmpty()) it else it.copy(freehandStrokes = it.freehandStrokes.dropLast(1))
            }
            StudioAction.ClearFreehand -> draftHolder.update { it.copy(freehandStrokes = emptyList()) }
            is StudioAction.SetPaperPreset -> draftHolder.update { it.copy(paperPreset = action.preset) }
            is StudioAction.SetTransform -> draftHolder.update { it.copy(transform = action.transform) }
            StudioAction.ResetTransform -> draftHolder.update { it.copy(paperPreset = PaperPreset.FULL_BED, transform = BedTransform()) }
            is StudioAction.SetAntiSmudge -> draftHolder.update { it.copy(enableAntiSmudge = action.enabled) }
            is StudioAction.SetAntiSmudgeBand -> draftHolder.update { it.copy(antiSmudgeBandMm = action.mm) }
            is StudioAction.SetBedClip -> draftHolder.update { it.copy(enableBedClip = action.enabled) }
            is StudioAction.SetClipMargin -> draftHolder.update { it.copy(clipMarginMm = action.mm) }
            is StudioAction.SetRdp -> draftHolder.update { it.copy(enableRdp = action.enabled) }
            is StudioAction.SetRdpEpsilon -> draftHolder.update { it.copy(rdpEpsilonMm = action.mm) }
            is StudioAction.SetDryRun -> _state.update { it.copy(dryRunMode = action.enabled) }
            StudioAction.StartPlot -> startPlot()
        }
    }

    private fun loadImage(uriString: String) {
        _state.update { it.copy(isLoadingImage = true, banner = "Loading photo...") }
        viewModelScope.launch {
            val loaded = imageLoader.load(uriString, 256)
            if (loaded == null) {
                _state.update { it.copy(isLoadingImage = false, banner = "Could not decode image") }
                return@launch
            }
            draftHolder.update {
                it.copy(
                    category = PluginCategory.IMAGE_CV,
                    patternId = AmFmSquigglePlugin.id,
                    image = loaded.image,
                    imageLabel = loaded.displayName
                )
            }
            _state.update { it.copy(isLoadingImage = false, banner = "Loaded: ${loaded.displayName}") }
        }
    }

    private fun scheduleRebuild() {
        val snapshotDraft = draftHolder.draft.value
        val snapshotCfg = activeConfig
        compileJob?.cancel()
        compileJob = viewModelScope.launch {
            val job = withContext(computeDispatcher) {
                StudioCompiler.compile(snapshotDraft, snapshotCfg)
            }
            compiled = job
            _state.update { it.copy(previewDocument = job.document, previewStats = job.stats) }
        }
    }

    private fun startPlot() {
        val job = compiled ?: return
        if (job.motions.isEmpty()) {
            _state.update { it.copy(banner = "Nothing to plot yet") }
            return
        }
        val dry = _state.value.dryRunMode
        session.clearInk()
        session.startStream(job.document.name, job.motions, dryRun = dry)
        _state.update { it.copy(banner = if (dry) "Started DRY-RUN: ${job.document.name}" else "Streaming: ${job.document.name}") }
    }
}