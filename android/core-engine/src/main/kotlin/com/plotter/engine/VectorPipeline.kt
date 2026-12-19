package com.plotter.engine

import com.plotter.protocol.ConfigPayload

object VectorPipeline {
    fun compile(
        generator: VectorGeneratorPlugin,
        params: ParamValues,
        config: ConfigPayload,
        enableBedClip: Boolean = false,
        clipMarginMm: Float = 0f,
        enableRdp: Boolean = false,
        rdpEpsilonMm: Float = 0.15f,
        image: LuminanceImage? = null,
        paperPreset: PaperPreset = PaperPreset.FULL_BED,
        transform: BedTransform = BedTransform(),
        enableAntiSmudge: Boolean = false,
        antiSmudgeBandMm: Float = 10f,
        enableAnamorphic: Boolean = false,
        anamorphicParams: ParamValues = ParamValues(),
        enableMicroText: Boolean = false,
        microTextParams: ParamValues = ParamValues()
    ): CompiledPlotJob {
        val bed = BedBounds.fromConfig(config)
        val rawDoc = if (generator is ImageVectorPlugin && image != null) {
            generator.generate(bed, image, params)
        } else {
            generator.generate(bed, params)
        }
        return postProcessAndCompile(
            document = rawDoc,
            config = config,
            enableBedClip = enableBedClip,
            clipMarginMm = clipMarginMm,
            enableRdp = enableRdp,
            rdpEpsilonMm = rdpEpsilonMm,
            paperPreset = paperPreset,
            transform = transform,
            enableAntiSmudge = enableAntiSmudge,
            antiSmudgeBandMm = antiSmudgeBandMm,
            enableAnamorphic = enableAnamorphic,
            anamorphicParams = anamorphicParams,
            enableMicroText = enableMicroText,
            microTextParams = microTextParams
        )
    }

    fun compileDocument(
        document: VectorDocument,
        config: ConfigPayload,
        enableBedClip: Boolean = false,
        clipMarginMm: Float = 0f,
        enableRdp: Boolean = false,
        rdpEpsilonMm: Float = 0.15f,
        paperPreset: PaperPreset = PaperPreset.FULL_BED,
        transform: BedTransform = BedTransform(),
        enableAntiSmudge: Boolean = false,
        antiSmudgeBandMm: Float = 10f,
        enableAnamorphic: Boolean = false,
        anamorphicParams: ParamValues = ParamValues(),
        enableMicroText: Boolean = false,
        microTextParams: ParamValues = ParamValues()
    ): CompiledPlotJob = postProcessAndCompile(
        document = document,
        config = config,
        enableBedClip = enableBedClip,
        clipMarginMm = clipMarginMm,
        enableRdp = enableRdp,
        rdpEpsilonMm = rdpEpsilonMm,
        paperPreset = paperPreset,
        transform = transform,
        enableAntiSmudge = enableAntiSmudge,
        antiSmudgeBandMm = antiSmudgeBandMm,
        enableAnamorphic = enableAnamorphic,
        anamorphicParams = anamorphicParams,
        enableMicroText = enableMicroText,
        microTextParams = microTextParams
    )

    private fun postProcessAndCompile(
        document: VectorDocument,
        config: ConfigPayload,
        enableBedClip: Boolean,
        clipMarginMm: Float,
        enableRdp: Boolean,
        rdpEpsilonMm: Float,
        paperPreset: PaperPreset,
        transform: BedTransform,
        enableAntiSmudge: Boolean,
        antiSmudgeBandMm: Float,
        enableAnamorphic: Boolean,
        anamorphicParams: ParamValues,
        enableMicroText: Boolean,
        microTextParams: ParamValues
    ): CompiledPlotJob {
        var doc = transform.apply(document, paperPreset)
        if (enableAnamorphic) {
            doc = AnamorphicFilter.apply(doc, anamorphicParams)
        }
        if (enableMicroText) {
            doc = MicroTextFilter.apply(doc, microTextParams)
        }
        if (enableBedClip) {
            doc = BedClipFilter.apply(doc, ParamValues(mapOf(BedClipFilter.marginParam.key to clipMarginMm)))
        }
        if (enableRdp) {
            doc = RdpSimplifyFilter.apply(doc, ParamValues(mapOf(RdpSimplifyFilter.epsilonParam.key to rdpEpsilonMm)))
        }
        if (enableAntiSmudge) {
            doc = AntiSmudgeSortFilter.apply(doc, ParamValues(mapOf(AntiSmudgeSortFilter.bandHeightParam.key to antiSmudgeBandMm)))
        }
        return VectorCompiler.compile(doc, config)
    }
}