package com.plotter.app.ui.features.studio

import com.plotter.engine.AmFmSquigglePlugin
import com.plotter.engine.BedBounds
import com.plotter.engine.BedTransform
import com.plotter.engine.CalibrationSquarePattern
import com.plotter.engine.CompiledPlotJob
import com.plotter.engine.DiagnosticPatternRegistry
import com.plotter.engine.FreehandDocumentBuilder
import com.plotter.engine.LuminanceImage
import com.plotter.engine.PaperPreset
import com.plotter.engine.ParamValues
import com.plotter.engine.PluginCategory
import com.plotter.engine.Point2D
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
    val paperPreset: PaperPreset = PaperPreset.FULL_BED,
    val transform: BedTransform = BedTransform(),
    val enableAntiSmudge: Boolean = false,
    val antiSmudgeBandMm: Float = 10f,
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

object StudioCompiler {
    fun suggestedName(draft: StudioDraft): String = when (draft.category) {
        PluginCategory.GENERATIVE -> "freehand_plot.plt"
        PluginCategory.IMAGE_CV -> "${draft.patternId}.plt"
        PluginCategory.TEXT -> "cursive_text.plt"
        PluginCategory.CALIBRATION -> "${draft.patternId}.plt"
    }

    fun activeLabel(draft: StudioDraft): String = when (draft.category) {
        PluginCategory.GENERATIVE -> "Freehand Pad (${draft.freehandStrokes.size} strokes)"
        PluginCategory.IMAGE_CV -> DiagnosticPatternRegistry.generatorById(draft.patternId)?.displayName
            ?: AmFmSquigglePlugin.displayName
        PluginCategory.TEXT -> "Text-to-Cursive (Slice 3)"
        PluginCategory.CALIBRATION -> DiagnosticPatternRegistry.generatorById(draft.patternId)?.displayName
            ?: draft.patternId
    }

    fun compile(draft: StudioDraft, config: ConfigPayload): CompiledPlotJob {
        val bed = BedBounds.fromConfig(config)
        return when (draft.category) {
            PluginCategory.GENERATIVE -> {
                val doc = FreehandDocumentBuilder.build(bed, draft.freehandStrokes)
                VectorPipeline.compileDocument(
                    document = doc,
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
            }
            PluginCategory.TEXT -> VectorPipeline.compileDocument(
                document = com.plotter.engine.VectorDocument("cursive_pending", emptyList(), bed),
                config = config
            )
            PluginCategory.IMAGE_CV -> {
                val plugin = DiagnosticPatternRegistry.imageGeneratorById(draft.patternId)
                    ?: AmFmSquigglePlugin
                VectorPipeline.compile(
                    generator = plugin,
                    params = draft.params,
                    config = config,
                    enableBedClip = draft.enableBedClip,
                    clipMarginMm = draft.clipMarginMm,
                    enableRdp = draft.enableRdp,
                    rdpEpsilonMm = draft.rdpEpsilonMm,
                    image = draft.image,
                    paperPreset = draft.paperPreset,
                    transform = draft.transform,
                    enableAntiSmudge = draft.enableAntiSmudge,
                    antiSmudgeBandMm = draft.antiSmudgeBandMm
                )
            }
            PluginCategory.CALIBRATION -> {
                val plugin = DiagnosticPatternRegistry.generatorById(draft.patternId)
                    ?: DiagnosticPatternRegistry.generators.first()
                VectorPipeline.compile(
                    generator = plugin,
                    params = draft.params,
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
            }
        }
    }
}