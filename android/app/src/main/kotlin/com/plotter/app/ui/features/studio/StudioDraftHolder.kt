package com.plotter.app.ui.features.studio

import com.plotter.app.ui.features.library.SavedDesignDraft
import com.plotter.app.ui.features.library.SavedDesignsStore
import com.plotter.engine.AmFmSquigglePlugin
import com.plotter.engine.BedBounds
import com.plotter.engine.BedTransform
import com.plotter.engine.CalibrationSquarePattern
import com.plotter.engine.CircuitParams
import com.plotter.engine.CircuitSolverEngine
import com.plotter.engine.CircuitTemplates
import com.plotter.engine.CompiledPlotJob
import com.plotter.engine.DiagnosticPatternRegistry
import com.plotter.engine.DocCompileOptions
import com.plotter.engine.DocumentVectorEngine
import com.plotter.engine.FreehandDocumentBuilder
import com.plotter.engine.LuminanceImage
import com.plotter.engine.PaperPreset
import com.plotter.engine.ParamValues
import com.plotter.engine.PluginCategory
import com.plotter.engine.Point2D
import com.plotter.engine.VectorDocument
import com.plotter.engine.VectorPipeline
import com.plotter.protocol.ConfigPayload
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class StudioDraft(
    val category: PluginCategory = PluginCategory.CALIBRATION,
    val patternId: String = CalibrationSquarePattern.id,
    val params: ParamValues = ParamValues(),
    val image: LuminanceImage? = null,
    val imageLabel: String? = null,
    val freehandStrokes: List<List<Point2D>> = emptyList(),
    val docText: String = CircuitTemplates.rcLowPass.content,
    val docOptions: DocCompileOptions = DocCompileOptions(),
    val docPageIndex: Int = 0,
    val docTitle: String = CircuitTemplates.rcLowPass.title,
    val isEeLab: Boolean = false,
    val eeParams: CircuitParams = CircuitParams(),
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
    val lastRankingScore: Float? = null
)

data class CachedStudioCompile(val draft: StudioDraft, val config: ConfigPayload, val result: StudioCompileResult)

class StudioDraftHolder {
    private val _draft = MutableStateFlow(StudioDraft())
    val draft: StateFlow<StudioDraft> = _draft.asStateFlow()
    private val _compiled = MutableStateFlow<CachedStudioCompile?>(null)
    val compiled: StateFlow<CachedStudioCompile?> = _compiled.asStateFlow()

    fun update(transform: (StudioDraft) -> StudioDraft) { _draft.update(transform) }
    fun publishCompiled(draft: StudioDraft, config: ConfigPayload, result: StudioCompileResult) { _compiled.value = CachedStudioCompile(draft, config, result) }

    fun restoreFromSaved(saved: SavedDesignDraft, loadedImage: LuminanceImage? = null, fallbackTitle: String = "", rankingScore: Float? = null) {
        val cat = runCatching { PluginCategory.valueOf(saved.categoryName) }.getOrDefault(PluginCategory.TEXT)
        val preset = runCatching { PaperPreset.valueOf(saved.paperPresetName) }.getOrDefault(PaperPreset.FULL_BED)
        _draft.update { cur ->
            cur.copy(
                category = cat, patternId = saved.patternId, isEeLab = saved.isEeLab, eeParams = SavedDesignsStore.eeParamsFromSaved(saved),
                params = SavedDesignsStore.decodeParams(saved.params),
                image = loadedImage, imageLabel = if (loadedImage != null) saved.imageLabel else null,
                freehandStrokes = SavedDesignsStore.decodeFreehand(saved.freehandStrokes),
                docText = saved.docText.ifBlank { cur.docText },
                docTitle = saved.docTitle.ifBlank { fallbackTitle.ifBlank { cur.docTitle } },
                docPageIndex = saved.docPageIndex,
                docOptions = SavedDesignsStore.docOptionsFromSaved(saved),
                paperPreset = preset, transform = BedTransform(saved.scale, saved.offsetXMm, saved.offsetYMm, saved.rotationDeg),
                enableAntiSmudge = saved.enableAntiSmudge, antiSmudgeBandMm = saved.antiSmudgeBandMm,
                enableBedClip = saved.enableBedClip, clipMarginMm = saved.clipMarginMm,
                enableRdp = saved.enableRdp, rdpEpsilonMm = saved.rdpEpsilonMm,
                enableAnamorphic = saved.enableAnamorphic, enableMicroText = saved.enableMicroText, enableNibClamp = saved.enableNibClamp,
                anamorphicParams = SavedDesignsStore.decodeParams(saved.anamorphicParams),
                lastRankingScore = rankingScore,
                microTextParams = SavedDesignsStore.decodeParams(saved.microTextParams)
            )
        }
    }
}

data class StudioCompileResult(val job: CompiledPlotJob, val pageCount: Int, val activePageIndex: Int)

object StudioCompiler {
    fun suggestedName(draft: StudioDraft): String = when {
        draft.isEeLab -> "ee_${draft.eeParams.topology.name.lowercase()}.plt".take(28)
        draft.category == PluginCategory.GENERATIVE -> "freehand_plot.plt"
        draft.category == PluginCategory.IMAGE_CV -> "${draft.patternId}.plt"
        draft.category == PluginCategory.TEXT -> "circuit_doc.plt"
        else -> "${draft.patternId}.plt"
    }

    fun suggestedTitle(draft: StudioDraft): String = when {
        draft.isEeLab -> "${draft.eeParams.topology.label} (${draft.eeParams.plotKind.label})"
        draft.category == PluginCategory.GENERATIVE -> "Freehand Sketch (${draft.freehandStrokes.size})"
        draft.category == PluginCategory.IMAGE_CV -> DiagnosticPatternRegistry.generatorById(draft.patternId)?.displayName ?: AmFmSquigglePlugin.displayName
        draft.category == PluginCategory.TEXT -> draft.docTitle.ifBlank { "Circuit Document" }
        else -> DiagnosticPatternRegistry.generatorById(draft.patternId)?.displayName ?: draft.patternId
    }

    fun activeLabel(draft: StudioDraft): String = suggestedTitle(draft)

    fun compile(draft: StudioDraft, config: ConfigPayload): StudioCompileResult {
        val bed = BedBounds.fromConfig(config)
        var pageCount = 1; var activePage = 0
        val baseDoc: VectorDocument = when {
            draft.isEeLab -> CircuitSolverEngine.solveToDocument(draft.eeParams, bed)
            draft.category == PluginCategory.GENERATIVE -> FreehandDocumentBuilder.build(bed, draft.freehandStrokes)
            draft.category == PluginCategory.TEXT -> {
                val pages = DocumentVectorEngine.compileToPages(draft.docText, bed, draft.docOptions)
                pageCount = pages.size.coerceAtLeast(1)
                activePage = draft.docPageIndex.coerceIn(0, pageCount - 1)
                pages.getOrElse(activePage) { VectorDocument("empty_doc", emptyList(), bed) }
            }
            draft.category == PluginCategory.IMAGE_CV -> {
                val plugin = DiagnosticPatternRegistry.imageGeneratorById(draft.patternId) ?: AmFmSquigglePlugin
                val img = draft.image
                if (img != null) plugin.generate(bed, img, draft.params) else plugin.generate(bed, draft.params)
            }
            else -> (DiagnosticPatternRegistry.generatorById(draft.patternId) ?: CalibrationSquarePattern).generate(bed, draft.params)
        }
        val job = VectorPipeline.compileDocument(
            baseDoc, config, draft.enableBedClip, draft.clipMarginMm, draft.enableRdp, draft.rdpEpsilonMm,
            draft.paperPreset, draft.transform, draft.enableAntiSmudge, draft.antiSmudgeBandMm,
            draft.enableAnamorphic, draft.anamorphicParams, draft.enableMicroText, draft.microTextParams, draft.enableNibClamp
        )
        return StudioCompileResult(job, pageCount, activePage)
    }
}