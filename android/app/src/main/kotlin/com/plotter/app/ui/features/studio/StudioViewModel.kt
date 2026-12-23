package com.plotter.app.ui.features.studio

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.plotter.app.ui.features.library.SavedDesignDraft
import com.plotter.app.ui.features.library.SavedDesignsStore
import com.plotter.app.ui.theme.DeveloperPreferences
import com.plotter.engine.AlgorithmRanker
import com.plotter.engine.AmFmSquigglePlugin
import com.plotter.engine.BedBounds
import com.plotter.engine.BedTransform
import com.plotter.engine.CalibrationSquarePattern
import com.plotter.engine.CircuitParams
import com.plotter.engine.CircuitTemplates
import com.plotter.engine.CompiledPlotJob
import com.plotter.engine.DocCompileOptions
import com.plotter.engine.LuminanceImage
import com.plotter.engine.PaperPreset
import com.plotter.engine.ParamValues
import com.plotter.engine.PlotStats
import com.plotter.engine.PluginCategory
import com.plotter.engine.Point2D
import com.plotter.engine.RankedEngineResult
import com.plotter.engine.RankerPreset
import com.plotter.engine.RankerWeights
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
    val developerMode: Boolean = false,
    val systemState: SystemState = SystemState.IDLE,
    val bedMaxXMm: Float = 100f,
    val bedMaxYMm: Float = 100f,
    val selectedCategory: PluginCategory = PluginCategory.CALIBRATION,
    val isEeLab: Boolean = false,
    val eeParams: CircuitParams = CircuitParams(),
    val selectedPatternId: String = CalibrationSquarePattern.id,
    val params: ParamValues = ParamValues(),
    val imageLabel: String? = null,
    val imageDimsLabel: String = "sample",
    val isLoadingImage: Boolean = false,
    val isRanking: Boolean = false,
    val rankDone: Int = 0,
    val rankTotal: Int = 8,
    val rankCurrentEngine: String = "",
    val rankEngines: List<String> = AlgorithmRanker.allPlugins().map { it.displayName },
    val completedRankEngines: Set<String> = emptySet(),
    val rankPreset: RankerPreset = RankerPreset.BALANCED,
    val customWeights: RankerWeights = RankerPreset.BALANCED.weights,
    val rankedResults: List<RankedEngineResult> = emptyList(),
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
    val enableNibClamp: Boolean = false,
    val anamorphicParams: ParamValues = ParamValues(),
    val microTextParams: ParamValues = ParamValues(),
    val filtersExpanded: Boolean = false,
    val phase4Expanded: Boolean = false,
    val dryRunMode: Boolean = false,
    val isCompiling: Boolean = false,
    val previewDocument: VectorDocument? = null,
    val previewStats: PlotStats? = null,
    val banner: String? = null
)

sealed interface StudioAction {
    data class SelectCategory(val category: PluginCategory) : StudioAction
    data object SelectEeLab : StudioAction
    data class SetEeParams(val params: CircuitParams) : StudioAction
    data class SelectPattern(val id: String, val score: Float? = null) : StudioAction
    data class UpdateParam(val key: String, val value: Any) : StudioAction
    data class LoadImage(val uriString: String) : StudioAction
    data object ClearImage : StudioAction
    data object RunRanker : StudioAction
    data object CancelRanker : StudioAction
    data class SelectRankPreset(val preset: RankerPreset) : StudioAction
    data class SetCustomWeights(val weights: RankerWeights) : StudioAction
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
    data class SetNibClamp(val enabled: Boolean) : StudioAction
    data class UpdateAnamorphicParam(val key: String, val value: Any) : StudioAction
    data class UpdateMicroTextParam(val key: String, val value: Any) : StudioAction
    data class SetFiltersExpanded(val expanded: Boolean) : StudioAction
    data class SetPhase4Expanded(val expanded: Boolean) : StudioAction
    data class SetDryRun(val enabled: Boolean) : StudioAction
    data class SaveToLibrary(val customTitle: String?) : StudioAction
    data class SetBanner(val message: String?) : StudioAction
    data object StartPlot : StudioAction
}

class StudioViewModel(
    private val session: PlotterSessionManager,
    private val draftHolder: StudioDraftHolder,
    private val imageLoader: LuminanceImageLoader,
    private val designsStore: SavedDesignsStore,
    private val developerPreferences: DeveloperPreferences,
    private val computeDispatcher: CoroutineDispatcher = Dispatchers.Default
) : ViewModel() {
    private val _state = MutableStateFlow(StudioState())
    val state: StateFlow<StudioState> = _state.asStateFlow()
    private var activeConfig: ConfigPayload = ConfigPayload.default()
    private var compiled: CompiledPlotJob? = null
    private var compileJob: Job? = null
    private var rankJob: Job? = null
    private var rankGeneration: Long = 0L
    private var lastPageCount: Int = 1

    init {
        viewModelScope.launch { developerPreferences.developerModeFlow.collect { dev -> _state.update { it.copy(developerMode = dev) } } }
        viewModelScope.launch {
            session.state.collect { s ->
                val cfg = s.configReport?.config
                val changed = cfg != null && cfg != activeConfig
                if (cfg != null) activeConfig = cfg
                _state.update { it.copy(connected = s.connectionStatus == ConnectionStatus.Connected, systemState = s.telemetry?.state ?: SystemState.IDLE, bedMaxXMm = activeConfig.maxTravelX / 100f, bedMaxYMm = activeConfig.maxTravelY / 100f) }
                if (changed) scheduleRebuild(0L)
            }
        }
        viewModelScope.launch {
            var first = true
            draftHolder.draft.collect { d ->
                _state.update {
                    it.copy(
                        selectedCategory = d.category, isEeLab = d.isEeLab, eeParams = d.eeParams,
                        selectedPatternId = d.patternId, params = d.params, imageLabel = d.imageLabel,
                        imageDimsLabel = d.image?.let { im -> "${im.width}x${im.height}px" } ?: "sample",
                        freehandStrokes = d.freehandStrokes, docText = d.docText, docOptions = d.docOptions,
                        docPageIndex = d.docPageIndex, paperPreset = d.paperPreset, transform = d.transform,
                        enableAntiSmudge = d.enableAntiSmudge, antiSmudgeBandMm = d.antiSmudgeBandMm,
                        enableBedClip = d.enableBedClip, clipMarginMm = d.clipMarginMm,
                        enableRdp = d.enableRdp, rdpEpsilonMm = d.rdpEpsilonMm,
                        enableAnamorphic = d.enableAnamorphic, enableMicroText = d.enableMicroText, enableNibClamp = d.enableNibClamp,
                        anamorphicParams = d.anamorphicParams, microTextParams = d.microTextParams
                    )
                }
                scheduleRebuild(if (first) 0L else 100L)
                first = false
            }
        }
    }

    fun onAction(action: StudioAction) {
        when (action) {
            is StudioAction.SelectCategory -> {
                cancelActiveRanker()
                draftHolder.update { cur ->
                    val nextP = when (action.category) {
                        PluginCategory.IMAGE_CV -> if (cur.patternId.startsWith("art_") || cur.patternId.startsWith("p4_")) cur.patternId else AmFmSquigglePlugin.id
                        PluginCategory.CALIBRATION -> if (cur.patternId.startsWith("diag_")) cur.patternId else CalibrationSquarePattern.id
                        else -> cur.patternId
                    }
                    cur.copy(category = action.category, isEeLab = false, patternId = nextP, params = if (action.category != cur.category) ParamValues() else cur.params)
                }
            }
            StudioAction.SelectEeLab -> { cancelActiveRanker(); draftHolder.update { it.copy(isEeLab = true) } }
            is StudioAction.SetEeParams -> draftHolder.update { it.copy(isEeLab = true, eeParams = action.params) }
            is StudioAction.SelectPattern -> {
                cancelActiveRanker()
                draftHolder.update { it.copy(patternId = action.id, params = ParamValues(), lastRankingScore = action.score) }
            }
            is StudioAction.UpdateParam -> draftHolder.update { it.copy(params = it.params.with(action.key, action.value)) }
            is StudioAction.LoadImage -> loadImage(action.uriString)
            StudioAction.ClearImage -> { cancelActiveRanker(); draftHolder.update { it.copy(image = null, imageLabel = null, lastRankingScore = null) } }
            StudioAction.RunRanker -> runRanker()
            StudioAction.CancelRanker -> {
                cancelActiveRanker()
                val partial = _state.value.rankedResults
                _state.update { it.copy(isRanking = false, banner = if (partial.isNotEmpty()) "Ranking skipped (${partial.size}/8 kept)" else "Ranking skipped") }
            }
            is StudioAction.SelectRankPreset -> _state.update { cur ->
                cur.copy(rankPreset = action.preset, customWeights = action.preset.weights, rankedResults = AlgorithmRanker.rerank(cur.rankedResults, action.preset.weights))
            }
            is StudioAction.SetCustomWeights -> _state.update { cur ->
                cur.copy(customWeights = action.weights, rankedResults = AlgorithmRanker.rerank(cur.rankedResults, action.weights))
            }
            is StudioAction.AddFreehandStroke -> draftHolder.update { it.copy(freehandStrokes = it.freehandStrokes + listOf(action.points)) }
            StudioAction.UndoFreehandStroke -> draftHolder.update { if (it.freehandStrokes.isEmpty()) it else it.copy(freehandStrokes = it.freehandStrokes.dropLast(1)) }
            StudioAction.ClearFreehand -> draftHolder.update { it.copy(freehandStrokes = emptyList()) }
            is StudioAction.SetDrawViewPreview -> _state.update { it.copy(drawViewPreview = action.preview) }
            is StudioAction.SetDocText -> draftHolder.update { it.copy(docText = action.text) }
            is StudioAction.SetDocViewMode -> _state.update { it.copy(docViewMode = action.mode) }
            is StudioAction.SetDocOptions -> draftHolder.update { it.copy(docOptions = action.options) }
            is StudioAction.SetDocPage -> draftHolder.update { it.copy(docPageIndex = action.pageIndex.coerceAtLeast(0)) }
            is StudioAction.SelectDocTemplate -> draftHolder.update { it.copy(category = PluginCategory.TEXT, isEeLab = false, docText = action.template.content, docTitle = action.template.title, docPageIndex = 0) }
            is StudioAction.SetPaperPreset -> draftHolder.update { it.copy(paperPreset = action.preset) }
            is StudioAction.SetTransform -> draftHolder.update { it.copy(transform = action.transform) }
            StudioAction.ResetTransform -> draftHolder.update { it.copy(paperPreset = PaperPreset.FULL_BED, transform = BedTransform(), enableAnamorphic = false, enableMicroText = false, enableNibClamp = false) }
            is StudioAction.SetAntiSmudge -> draftHolder.update { it.copy(enableAntiSmudge = action.enabled) }
            is StudioAction.SetAntiSmudgeBand -> draftHolder.update { it.copy(antiSmudgeBandMm = action.mm) }
            is StudioAction.SetBedClip -> draftHolder.update { it.copy(enableBedClip = action.enabled) }
            is StudioAction.SetClipMargin -> draftHolder.update { it.copy(clipMarginMm = action.mm) }
            is StudioAction.SetRdp -> draftHolder.update { it.copy(enableRdp = action.enabled) }
            is StudioAction.SetRdpEpsilon -> draftHolder.update { it.copy(rdpEpsilonMm = action.mm) }
            is StudioAction.SetAnamorphic -> draftHolder.update { it.copy(enableAnamorphic = action.enabled) }
            is StudioAction.SetMicroText -> draftHolder.update { it.copy(enableMicroText = action.enabled) }
            is StudioAction.SetNibClamp -> draftHolder.update { it.copy(enableNibClamp = action.enabled) }
            is StudioAction.UpdateAnamorphicParam -> draftHolder.update { it.copy(anamorphicParams = it.anamorphicParams.with(action.key, action.value)) }
            is StudioAction.UpdateMicroTextParam -> draftHolder.update { it.copy(microTextParams = it.microTextParams.with(action.key, action.value)) }
            is StudioAction.SetFiltersExpanded -> _state.update { it.copy(filtersExpanded = action.expanded) }
            is StudioAction.SetPhase4Expanded -> _state.update { it.copy(phase4Expanded = action.expanded) }
            is StudioAction.SetDryRun -> _state.update { it.copy(dryRunMode = action.enabled) }
            is StudioAction.SaveToLibrary -> saveToPhoneLibrary(action.customTitle)
            is StudioAction.SetBanner -> _state.update { it.copy(banner = action.message) }
            StudioAction.StartPlot -> startPlot()
        }
    }

    private fun cancelActiveRanker() {
        rankGeneration++
        rankJob?.cancel()
        rankJob = null
        if (_state.value.isRanking) {
            _state.update { it.copy(isRanking = false) }
        }
    }

    private fun runRanker() {
        cancelActiveRanker()
        val myGen = rankGeneration
        val img = draftHolder.draft.value.image ?: LuminanceImage.syntheticSample(200, 200)
        val cfg = activeConfig
        val weights = _state.value.customWeights
        _state.update {
            it.copy(
                isRanking = true,
                rankDone = 0,
                rankTotal = 8,
                rankCurrentEngine = "Starting...",
                completedRankEngines = emptySet(),
                rankedResults = emptyList()
            )
        }
        rankJob = viewModelScope.launch {
            val results = AlgorithmRanker.rankAll(
                image = img,
                bed = BedBounds.fromConfig(cfg),
                config = cfg,
                weights = weights,
                previewMaxPx = 200,
                dispatcher = computeDispatcher,
                onResult = { res ->
                    if (myGen == rankGeneration) {
                        _state.update { cur ->
                            val updated = (cur.rankedResults + res).sortedByDescending { r -> r.score }
                            cur.copy(rankedResults = updated, completedRankEngines = cur.completedRankEngines + res.plugin.displayName)
                        }
                    }
                },
                onProgress = { done, total, name ->
                    if (myGen == rankGeneration) {
                        _state.update { it.copy(rankDone = done, rankTotal = total, rankCurrentEngine = name) }
                    }
                }
            )
            if (myGen != rankGeneration) return@launch
            _state.update { it.copy(isRanking = false, rankedResults = results, banner = "Top match: ${results.firstOrNull()?.plugin?.displayName ?: "-"}") }
            if (_state.value.selectedCategory == PluginCategory.IMAGE_CV && !_state.value.isEeLab) {
                results.firstOrNull()?.let { winner ->
                    draftHolder.update { it.copy(patternId = winner.plugin.id, params = ParamValues(), lastRankingScore = winner.score) }
                }
            }
        }
    }

    private fun loadImage(uriString: String) {
        _state.update { it.copy(isLoadingImage = true, banner = "Loading photo (up to 1080px)...") }
        viewModelScope.launch {
            val loaded = imageLoader.load(uriString, 1080)
            if (loaded == null) { _state.update { it.copy(isLoadingImage = false, banner = "Could not decode image") }; return@launch }
            draftHolder.update { it.copy(category = PluginCategory.IMAGE_CV, isEeLab = false, image = loaded.image, imageLabel = loaded.displayName) }
            compileJob?.cancel()
            _state.update { it.copy(isLoadingImage = false, banner = "Loaded ${loaded.image.width}x${loaded.image.height}") }
            runRanker()
        }
    }

    private fun saveToPhoneLibrary(customTitle: String?) {
        val job = compiled ?: run { _state.update { it.copy(banner = "Nothing compiled yet") }; return }
        val d = draftHolder.draft.value
        val title = customTitle?.takeIf { it.isNotBlank() } ?: StudioCompiler.suggestedTitle(d)
        val draftPayload = SavedDesignDraft(
            d.category.name, d.patternId, SavedDesignsStore.encodeParams(d.params), d.paperPreset.name,
            d.transform.scale, d.transform.offsetXMm, d.transform.offsetYMm, d.transform.rotationDeg,
            d.enableAntiSmudge, d.antiSmudgeBandMm, d.enableBedClip, d.clipMarginMm, d.enableRdp, d.rdpEpsilonMm,
            d.enableAnamorphic, d.enableMicroText, d.enableNibClamp,
            SavedDesignsStore.encodeParams(d.anamorphicParams), SavedDesignsStore.encodeParams(d.microTextParams),
            d.imageLabel, d.image != null, title, d.docText, d.docPageIndex,
            d.docOptions.fontHeightMm, d.docOptions.lineSpacingFactor, d.docOptions.marginMm,
            d.docOptions.italicSlant, d.docOptions.cursiveWobble, d.docOptions.boldDoublePass,
            SavedDesignsStore.encodeFreehand(d.freehandStrokes),
            d.isEeLab, d.eeParams.topology.name, d.eeParams.plotKind.name,
            d.eeParams.rOhm, d.eeParams.r2Ohm, d.eeParams.cFarad, d.eeParams.lHenry,
            d.eeParams.vThevenin, d.eeParams.gbwHz, d.eeParams.probeFreqHz, d.eeParams.manualCsv
        )
        viewModelScope.launch {
            designsStore.save(title, d.category, if (d.isEeLab) "ee_${d.eeParams.topology.name.lowercase()}" else if (d.category == PluginCategory.TEXT) "text_circuit_doc" else d.patternId,
                lastPageCount, job.stats.motionPacketCount, job.stats.penDownDistanceMm, job.document, draftPayload, image = d.image, rankingScore = d.lastRankingScore)
            _state.update { it.copy(banner = "Saved \"$title\"") }
        }
    }

    private fun scheduleRebuild(debounceMs: Long) {
        val snapshotDraft = draftHolder.draft.value; val snapshotCfg = activeConfig
        val cached = draftHolder.compiled.value
        if (cached != null && cached.draft == snapshotDraft && cached.config == snapshotCfg) {
            compiled = cached.result.job; lastPageCount = cached.result.pageCount
            _state.update { it.copy(previewDocument = cached.result.job.document, previewStats = cached.result.job.stats, docPageCount = cached.result.pageCount, docPageIndex = cached.result.activePageIndex, isCompiling = false) }
            return
        }
        compileJob?.cancel()
        compileJob = viewModelScope.launch {
            _state.update { it.copy(isCompiling = true) }
            if (debounceMs > 0L) delay(debounceMs)
            val result = withContext(computeDispatcher) { StudioCompiler.compile(snapshotDraft, snapshotCfg) }
            val pageClamped = snapshotDraft.category == PluginCategory.TEXT && !snapshotDraft.isEeLab && result.activePageIndex != snapshotDraft.docPageIndex
            val eff = if (pageClamped) snapshotDraft.copy(docPageIndex = result.activePageIndex) else snapshotDraft
            compiled = result.job; lastPageCount = result.pageCount
            draftHolder.publishCompiled(eff, snapshotCfg, result)
            _state.update { it.copy(previewDocument = result.job.document, previewStats = result.job.stats, docPageCount = result.pageCount, docPageIndex = result.activePageIndex, isCompiling = false) }
        }
    }

    private fun startPlot() {
        val job = compiled ?: return; if (job.motions.isEmpty()) return
        session.clearInk(); session.startStream(job.document.name, job.motions, _state.value.dryRunMode)
    }
}