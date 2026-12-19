package com.plotter.app.ui.features.studio

import com.plotter.app.ui.features.library.SavedDesignDraft
import com.plotter.app.ui.features.library.SavedDesignsStore
import com.plotter.engine.AmFmSquigglePlugin
import com.plotter.engine.AnamorphicFilter
import com.plotter.engine.BedBounds
import com.plotter.engine.BedTransform
import com.plotter.engine.CalibrationSquarePattern
import com.plotter.engine.CircuitTemplates
import com.plotter.engine.CompiledPlotJob
import com.plotter.engine.DiagnosticPatternRegistry
import com.plotter.engine.DocCompileOptions
import com.plotter.engine.DocumentVectorEngine
import com.plotter.engine.FreehandDocumentBuilder
import com.plotter.engine.LuminanceImage
import com.plotter.engine.MicroTextFilter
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
    val paperPreset: PaperPreset = PaperPreset.FULL_BED,
    val transform: BedTransform = BedTransform(),
    val enableAntiSmudge: Boolean = false,
    val antiSmudgeBandMm: Float = 10f,
    val enableBedClip: Boolean = false,
    val clipMarginMm: Float = 2f,
    val enableRdp: Boolean = false,
    val rdpEpsilonMm: Float = 0.15f,
    val enableAnamorphic: Boolean = false,
    val enableMicroText: Boolean = false
)

class StudioDraftHolder {
    private val _draft = MutableStateFlow(StudioDraft())
    val draft: StateFlow<StudioDraft> = _draft.asStateFlow()

    fun update(transform: (StudioDraft) -> StudioDraft) {
        _draft.update(transform)
    }

    fun restoreFromSaved(saved: SavedDesignDraft, fallbackTitle: String = "") {
        val cat = runCatching { PluginCategory.valueOf(saved.categoryName) }.getOrDefault(PluginCategory.TEXT)
        val preset = runCatching { PaperPreset.valueOf(saved.paperPresetName) }.getOrDefault(PaperPreset.FULL_BED)
        _draft.update { cur ->
            cur.copy(
                category = cat,
                patternId = saved.patternId,
                params = SavedDesignsStore.decodeParams(saved.params),
                freehandStrokes = SavedDesignsStore.decodeFreehand(saved.freehandStrokes),
                docText = saved.docText.ifBlank { cur.docText },
                docTitle = saved.docTitle.ifBlank { fallbackTitle.ifBlank { cur.docTitle } },
                docPageIndex = saved.docPageIndex,
                docOptions = SavedDesignsStore.docOptionsFromSaved(saved),
                paperPreset = preset,
                transform = BedTransform(saved.scale, saved.offsetXMm, saved.offsetYMm, saved.rotationDeg),
                enableAntiSmudge = saved.enableAntiSmudge,
                antiSmudgeBandMm = saved.antiSmudgeBandMm,
                enableBedClip = saved.enableBedClip,
                clipMarginMm = saved.clipMarginMm,
                enableRdp = saved.enableRdp,
                rdpEpsilonMm = saved.rdpEpsilonMm,
                enableAnamorphic = saved.enableAnamorphic,
                enableMicroText = saved.enableMicroText
            )
        }
    }
}

data class StudioCompileResult(
    val job: CompiledPlotJob,
    val pageCount: Int,
    val activePageIndex: Int
)

object StudioCompiler {
    fun suggestedName(draft: StudioDraft): String = when (draft.category) {
        PluginCategory.GENERATIVE -> "freehand_plot.plt"
        PluginCategory.IMAGE_CV -> "${draft.patternId}.plt"
        PluginCategory.TEXT -> "circuit_doc.plt"
        PluginCategory.CALIBRATION -> "${draft.patternId}.plt"
    }

    fun suggestedTitle(draft: StudioDraft): String = when (draft.category) {
        PluginCategory.GENERATIVE -> "Freehand Sketch (${draft.freehandStrokes.size})"
        PluginCategory.IMAGE_CV -> DiagnosticPatternRegistry.generatorById(draft.patternId)?.displayName
            ?: AmFmSquigglePlugin.displayName
        PluginCategory.TEXT -> draft.docTitle.ifBlank { "Circuit Document" }
        PluginCategory.CALIBRATION -> DiagnosticPatternRegistry.generatorById(draft.patternId)?.displayName
            ?: draft.patternId
    }

    fun activeLabel(draft: StudioDraft): String = suggestedTitle(draft)

    fun compile(draft: StudioDraft, config: ConfigPayload): StudioCompileResult {
        val bed = BedBounds.fromConfig(config)
        var pageCount = 1
        var activePage = 0

        val baseDoc: VectorDocument = when (draft.category) {
            PluginCategory.GENERATIVE -> FreehandDocumentBuilder.build(bed, draft.freehandStrokes)
            PluginCategory.TEXT -> {
                val pages = DocumentVectorEngine.compileToPages(draft.docText, bed, draft.docOptions)
                pageCount = pages.size.coerceAtLeast(1)
                activePage = draft.docPageIndex.coerceIn(0, pageCount - 1)
                pages.getOrElse(activePage) { VectorDocument("empty_doc", emptyList(), bed) }
            }
            PluginCategory.IMAGE_CV -> {
                val plugin = DiagnosticPatternRegistry.imageGeneratorById(draft.patternId)
                    ?: AmFmSquigglePlugin
                val img = draft.image
                if (img != null) plugin.generate(bed, img, draft.params)
                else plugin.generate(bed, draft.params)
            }
            PluginCategory.CALIBRATION -> {
                val plugin = DiagnosticPatternRegistry.generatorById(draft.patternId)
                    ?: CalibrationSquarePattern
                plugin.generate(bed, draft.params)
            }
        }

        var postDoc = baseDoc
        if (draft.enableAnamorphic) {
            postDoc = AnamorphicFilter.apply(postDoc, ParamValues())
        }
        if (draft.enableMicroText) {
            postDoc = MicroTextFilter.apply(postDoc, ParamValues())
        }

        val job = VectorPipeline.compileDocument(
            document = postDoc,
            config = config,
            enableBedClip = draft.enableBedClip,
            clipMarginMm = draft.clipMarginMm,
            enableRdp = draft.enableRdp,
            rdpEpsilonMm = draft.rdpEpsilonMm,
            paperPreset = draft.paperPreset,
            transform = draft.transform,
            enableAntiSmudge = draft.enableAntiSmudge,
            antiSmudgeBandMm = draft.antiSmudgeBandMm
        )
        return StudioCompileResult(job, pageCount, activePage)
    }
}