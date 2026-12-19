package com.plotter.app.ui.features.studio

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.plotter.app.ui.features.library.SavedDesignDraft
import com.plotter.app.ui.features.library.SavedDesignsStore
import com.plotter.engine.AmFmSquigglePlugin
import com.plotter.engine.BedTransform
import com.plotter.engine.CalibrationSquarePattern
import com.plotter.engine.CircuitTemplates
import com.plotter.engine.CompiledPlotJob
import com.plotter.engine.DocCompileOptions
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
import kotlinx.coroutines.delay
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
    val drawViewPreview: Boolean = false,
    val docText: String = CircuitTemplates.rcLowPass.content,
    val docViewMode: DocViewMode = DocViewMode.VECTOR,
    val docOptions: DocCompileOptions = DocCompileOptions(),
    val docPageIndex: Int = 0,
    val docPageCount: Int = 1,
    val paperPreset: PaperPreset = PaperPreset.FULL_BED,
    val transform: BedTransform = BedTransform(),
    val enableAntiSmudge: Boolean = false,
    val antiSmudgeBandMm: Float = 10f,
    val enableBedClip: Boolean = false,
    val clipMarginMm: Float = 2f,
    val enableRdp: Boolean = false,
    val rdpEpsilonMm: Float = 0.15f,
    val enableAnamorphic: Boolean = false,
    val enableMicroText: Boolean = false,
    val anamorphicParams: ParamValues = ParamValues(),
    val microTextParams: ParamValues = ParamValues(),
    val phase4Expanded: Boolean = false,
    val dryRunMode: Boolean = false,
    val isCompiling: Boolean = false,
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
    data class SetDrawViewPreview(val preview: Boolean) : StudioAction
    data class SetDocText(val text: String) : StudioAction
    data class SetDocViewMode(val mode: DocViewMode) : StudioAction
    data class SetDocOptions(val options: DocCompileOptions) : StudioAction
    data class SetDocPage(val pageIndex: Int) : StudioAction
    data class SelectDocTemplate(val template: CircuitTemplates.Template) : StudioAction
    data class SetPaperPreset(val preset: PaperPreset) : StudioAction
    data class SetTransform(val transform: BedTransform) : StudioAction
    data object ResetTransform : StudioAction
    data class SetAntiSmudge(val enabled: Boolean) : StudioAction
    data class SetAntiSmudgeBand(val mm: Float) : StudioAction
    data class SetBedClip(val enabled: Boolean) : StudioAction
    data class SetClipMargin(val mm: Float) : StudioAction
    data class SetRdp(val enabled: Boolean) : StudioAction
    data class SetRdpEpsilon(val mm: Float) : StudioAction
    data class SetAnamorphic(val enabled: Boolean) : StudioAction
    data class SetMicroText(val enabled: Boolean) : StudioAction
    data class UpdateAnamorphicParam(val key: String, val value: Any) : StudioAction
    data class UpdateMicroTextParam(val key: String, val value: Any) : StudioAction
    data class SetPhase4Expanded(val expanded: Boolean) : StudioAction
    data class SetDryRun(val enabled: Boolean) : StudioAction
    data class SaveToLibrary(val customTitle: String?) : StudioAction
    data object StartPlot : StudioAction
}

class StudioViewModel(
    private val session: PlotterSessionManager,
    private val draftHolder: StudioDraftHolder,
    private val imageLoader: LuminanceImageLoader,
    private val designsStore: SavedDesignsStore,
    private val computeDispatcher: CoroutineDispatcher = Dispatchers.Default
) : ViewModel() {
    private val _state = MutableStateFlow(StudioState())
    val state: StateFlow<StudioState> = _state.asStateFlow()

    private var activeConfig: ConfigPayload = ConfigPayload.default()
    private var compiled: CompiledPlotJob? = null
    private var compileJob: Job? = null
    private var lastPageCount: Int = 1

    init {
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
                if (changed) scheduleRebuild(debounceMs = 0L)
            }
        }
        viewModelScope.launch {
            var first = true
            draftHolder.draft.collect { d ->
                _state.update {
                    it.copy(
                        selectedCategory = d.category,
                        selectedPatternId = d.patternId,
                        params = d.params,
                        imageLabel = d.imageLabel,
                        freehandStrokes = d.freehandStrokes,
                        docText = d.docText,
                        docOptions = d.docOptions,
                        docPageIndex = d.docPageIndex,
                        paperPreset = d.paperPreset,
                        transform = d.transform,
                        enableAntiSmudge = d.enableAntiSmudge,
                        antiSmudgeBandMm = d.antiSmudgeBandMm,
                        enableBedClip = d.enableBedClip,
                        clipMarginMm = d.clipMarginMm,
                        enableRdp = d.enableRdp,
                        rdpEpsilonMm = d.rdpEpsilonMm,
                        enableAnamorphic = d.enableAnamorphic,
                        enableMicroText = d.enableMicroText,
                        anamorphicParams = d.anamorphicParams,
                        microTextParams = d.microTextParams
                    )
                }
                scheduleRebuild(debounceMs = if (first) 0L else 100L)
                first = false
            }
        }
    }

    fun onAction(action: StudioAction) {
        when (action) {
            is StudioAction.SelectCategory -> draftHolder.update { cur ->
                val nextPattern = when (action.category) {
                    PluginCategory.IMAGE_CV -> if (cur.patternId.startsWith("art_") || cur.patternId.startsWith("p4_")) cur.patternId else AmFmSquigglePlugin.id
                    PluginCategory.CALIBRATION -> if (cur.patternId.startsWith("diag_")) cur.patternId else CalibrationSquarePattern.id
                    else -> cur.patternId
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
            is StudioAction.SetDrawViewPreview -> _state.update { it.copy(drawViewPreview = action.preview) }
            is StudioAction.SetDocText -> draftHolder.update { it.copy(docText = action.text) }
            is StudioAction.SetDocViewMode -> _state.update { it.copy(docViewMode = action.mode) }
            is StudioAction.SetDocOptions -> draftHolder.update { it.copy(docOptions = action.options) }
            is StudioAction.SetDocPage -> draftHolder.update { it.copy(docPageIndex = action.pageIndex.coerceAtLeast(0)) }
            is StudioAction.SelectDocTemplate -> draftHolder.update {
                it.copy(
                    category = PluginCategory.TEXT,
                    docText = action.template.content,
                    docTitle = action.template.title,
                    docPageIndex = 0
                )
            }
            is StudioAction.SetPaperPreset -> draftHolder.update { it.copy(paperPreset = action.preset) }
            is StudioAction.SetTransform -> draftHolder.update { it.copy(transform = action.transform) }
            StudioAction.ResetTransform -> draftHolder.update {
                it.copy(
                    paperPreset = PaperPreset.FULL_BED,
                    transform = BedTransform(),
                    enableAnamorphic = false,
                    enableMicroText = false,
                    anamorphicParams = ParamValues(),
                    microTextParams = ParamValues()
                )
            }
            is StudioAction.SetAntiSmudge -> draftHolder.update { it.copy(enableAntiSmudge = action.enabled) }
            is StudioAction.SetAntiSmudgeBand -> draftHolder.update { it.copy(antiSmudgeBandMm = action.mm) }
            is StudioAction.SetBedClip -> draftHolder.update { it.copy(enableBedClip = action.enabled) }
            is StudioAction.SetClipMargin -> draftHolder.update { it.copy(clipMarginMm = action.mm) }
            is StudioAction.SetRdp -> draftHolder.update { it.copy(enableRdp = action.enabled) }
            is StudioAction.SetRdpEpsilon -> draftHolder.update { it.copy(rdpEpsilonMm = action.mm) }
            is StudioAction.SetAnamorphic -> draftHolder.update { it.copy(enableAnamorphic = action.enabled) }
            is StudioAction.SetMicroText -> draftHolder.update { it.copy(enableMicroText = action.enabled) }
            is StudioAction.UpdateAnamorphicParam -> draftHolder.update {
                it.copy(anamorphicParams = it.anamorphicParams.with(action.key, action.value))
            }
            is StudioAction.UpdateMicroTextParam -> draftHolder.update {
                it.copy(microTextParams = it.microTextParams.with(action.key, action.value))
            }
            is StudioAction.SetPhase4Expanded -> _state.update { it.copy(phase4Expanded = action.expanded) }
            is StudioAction.SetDryRun -> _state.update { it.copy(dryRunMode = action.enabled) }
            is StudioAction.SaveToLibrary -> saveToPhoneLibrary(action.customTitle)
            StudioAction.StartPlot -> startPlot()
        }
    }

    private fun saveToPhoneLibrary(customTitle: String?) {
        val job = compiled ?: run {
            _state.update { it.copy(banner = "Nothing compiled yet to save") }
            return
        }
        val d = draftHolder.draft.value
        val title = customTitle?.takeIf { it.isNotBlank() } ?: StudioCompiler.suggestedTitle(d)
        val draftPayload = SavedDesignDraft(
            categoryName = d.category.name,
            patternId = d.patternId,
            params = SavedDesignsStore.encodeParams(d.params),
            paperPresetName = d.paperPreset.name,
            scale = d.transform.scale,
            offsetXMm = d.transform.offsetXMm,
            offsetYMm = d.transform.offsetYMm,
            rotationDeg = d.transform.rotationDeg,
            enableAntiSmudge = d.enableAntiSmudge,
            antiSmudgeBandMm = d.antiSmudgeBandMm,
            enableBedClip = d.enableBedClip,
            clipMarginMm = d.clipMarginMm,
            enableRdp = d.enableRdp,
            rdpEpsilonMm = d.rdpEpsilonMm,
            enableAnamorphic = d.enableAnamorphic,
            enableMicroText = d.enableMicroText,
            anamorphicParams = SavedDesignsStore.encodeParams(d.anamorphicParams),
            microTextParams = SavedDesignsStore.encodeParams(d.microTextParams),
            imageLabel = d.imageLabel,
            hasImageFile = d.image != null,
            docTitle = title,
            docText = d.docText,
            docPageIndex = d.docPageIndex,
            docFontHeightMm = d.docOptions.fontHeightMm,
            docLineSpacing = d.docOptions.lineSpacingFactor,
            docMarginMm = d.docOptions.marginMm,
            docSlant = d.docOptions.italicSlant,
            docCursiveWobble = d.docOptions.cursiveWobble,
            docBoldDoublePass = d.docOptions.boldDoublePass,
            freehandStrokes = SavedDesignsStore.encodeFreehand(d.freehandStrokes)
        )
        viewModelScope.launch {
            designsStore.save(
                title = title,
                category = d.category,
                engineId = if (d.category == PluginCategory.TEXT) "text_circuit_doc" else d.patternId,
                pageCount = lastPageCount,
                packetCount = job.stats.motionPacketCount,
                inkMm = job.stats.penDownDistanceMm,
                document = job.document,
                draftPayload = draftPayload,
                image = d.image
            )
            _state.update { it.copy(banner = "Saved \"$title\" to Phone Library") }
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
                    image = loaded.image,
                    imageLabel = loaded.displayName
                )
            }
            _state.update { it.copy(isLoadingImage = false, banner = "Loaded: ${loaded.displayName}") }
        }
    }

    private fun scheduleRebuild(debounceMs: Long) {
        val snapshotDraft = draftHolder.draft.value
        val snapshotCfg = activeConfig
        val cached = draftHolder.compiled.value
        if (cached != null && cached.draft == snapshotDraft && cached.config == snapshotCfg) {
            compiled = cached.result.job
            lastPageCount = cached.result.pageCount
            _state.update {
                it.copy(
                    previewDocument = cached.result.job.document,
                    previewStats = cached.result.job.stats,
                    docPageCount = cached.result.pageCount,
                    docPageIndex = cached.result.activePageIndex,
                    isCompiling = false
                )
            }
            return
        }
        compileJob?.cancel()
        compileJob = viewModelScope.launch {
            _state.update { it.copy(isCompiling = true) }
            if (debounceMs > 0L) delay(debounceMs)
            val result = withContext(computeDispatcher) {
                StudioCompiler.compile(snapshotDraft, snapshotCfg)
            }
            val pageClamped = snapshotDraft.category == PluginCategory.TEXT &&
                result.activePageIndex != snapshotDraft.docPageIndex
            val effectiveDraft = if (pageClamped) {
                snapshotDraft.copy(docPageIndex = result.activePageIndex)
            } else {
                snapshotDraft
            }
            compiled = result.job
            lastPageCount = result.pageCount
            draftHolder.publishCompiled(effectiveDraft, snapshotCfg, result)
            _state.update {
                it.copy(
                    previewDocument = result.job.document,
                    previewStats = result.job.stats,
                    docPageCount = result.pageCount,
                    docPageIndex = result.activePageIndex,
                    isCompiling = false
                )
            }
            if (pageClamped) {
                draftHolder.update { cur ->
                    if (cur.docPageIndex == snapshotDraft.docPageIndex) {
                        cur.copy(docPageIndex = result.activePageIndex)
                    } else {
                        cur
                    }
                }
            }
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
        _state.update {
            it.copy(banner = if (dry) "Started DRY-RUN: ${job.document.name}" else "Streaming: ${job.document.name}")
        }
    }
}