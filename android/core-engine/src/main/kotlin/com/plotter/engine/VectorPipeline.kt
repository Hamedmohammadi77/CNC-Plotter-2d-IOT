package com.plotter.engine

import com.plotter.protocol.ConfigPayload
import kotlin.math.hypot

object VectorPipeline {
    fun compile(
        generator: VectorGeneratorPlugin, params: ParamValues, config: ConfigPayload,
        enableBedClip: Boolean = false, clipMarginMm: Float = 0f,
        enableRdp: Boolean = false, rdpEpsilonMm: Float = 0.15f,
        image: LuminanceImage? = null, paperPreset: PaperPreset = PaperPreset.FULL_BED,
        transform: BedTransform = BedTransform(), enableAntiSmudge: Boolean = false,
        antiSmudgeBandMm: Float = 10f, enableAnamorphic: Boolean = false,
        anamorphicParams: ParamValues = ParamValues(), enableMicroText: Boolean = false,
        microTextParams: ParamValues = ParamValues(), enableNibClamp: Boolean = false
    ): CompiledPlotJob {
        val bed = BedBounds.fromConfig(config)
        val rawDoc = if (generator is ImageVectorPlugin && image != null) generator.generate(bed, image, params) else generator.generate(bed, params)
        return postProcessAndCompile(rawDoc, config, enableBedClip, clipMarginMm, enableRdp, rdpEpsilonMm, paperPreset, transform, enableAntiSmudge, antiSmudgeBandMm, enableAnamorphic, anamorphicParams, enableMicroText, microTextParams, enableNibClamp)
    }

    fun compileDocument(
        document: VectorDocument, config: ConfigPayload,
        enableBedClip: Boolean = false, clipMarginMm: Float = 0f,
        enableRdp: Boolean = false, rdpEpsilonMm: Float = 0.15f,
        paperPreset: PaperPreset = PaperPreset.FULL_BED, transform: BedTransform = BedTransform(),
        enableAntiSmudge: Boolean = false, antiSmudgeBandMm: Float = 10f,
        enableAnamorphic: Boolean = false, anamorphicParams: ParamValues = ParamValues(),
        enableMicroText: Boolean = false, microTextParams: ParamValues = ParamValues(),
        enableNibClamp: Boolean = false
    ): CompiledPlotJob = postProcessAndCompile(document, config, enableBedClip, clipMarginMm, enableRdp, rdpEpsilonMm, paperPreset, transform, enableAntiSmudge, antiSmudgeBandMm, enableAnamorphic, anamorphicParams, enableMicroText, microTextParams, enableNibClamp)

    private fun postProcessAndCompile(
        document: VectorDocument, config: ConfigPayload,
        enableBedClip: Boolean, clipMarginMm: Float, enableRdp: Boolean, rdpEpsilonMm: Float,
        paperPreset: PaperPreset, transform: BedTransform, enableAntiSmudge: Boolean, antiSmudgeBandMm: Float,
        enableAnamorphic: Boolean, anamorphicParams: ParamValues, enableMicroText: Boolean, microTextParams: ParamValues,
        enableNibClamp: Boolean
    ): CompiledPlotJob {
        var doc = transform.apply(document, paperPreset)
        if (enableAnamorphic) doc = AnamorphicFilter.apply(doc, anamorphicParams)
        if (enableMicroText) doc = MicroTextFilter.apply(doc, microTextParams)
        if (enableBedClip) doc = BedClipFilter.apply(doc, ParamValues(mapOf(BedClipFilter.marginParam.key to clipMarginMm)))
        if (enableRdp) doc = RdpSimplifyFilter.apply(doc, ParamValues(mapOf(RdpSimplifyFilter.epsilonParam.key to rdpEpsilonMm)))
        if (enableNibClamp) doc = clampForNib(doc, 0.35f)
        if (enableAntiSmudge) doc = AntiSmudgeSortFilter.apply(doc, ParamValues(mapOf(AntiSmudgeSortFilter.bandHeightParam.key to antiSmudgeBandMm)))
        return VectorCompiler.compile(doc, config)
    }

    private fun clampForNib(document: VectorDocument, minSegMm: Float): VectorDocument =
        document.copy(polylines = document.polylines.mapNotNull { line ->
            if (line.points.size < 2) return@mapNotNull null
            val kept = ArrayList<Point2D>(line.points.size); kept.add(line.points.first())
            for (i in 1 until line.points.lastIndex) {
                val p = line.points[i]
                if (hypot(p.xMm - kept.last().xMm, p.yMm - kept.last().yMm) >= minSegMm) kept.add(p)
            }
            val last = line.points.last()
            if (hypot(last.xMm - kept.last().xMm, last.yMm - kept.last().yMm) >= minSegMm * 0.5f) kept.add(last)
            if (kept.size >= 2) line.copy(points = kept) else null
        })
}