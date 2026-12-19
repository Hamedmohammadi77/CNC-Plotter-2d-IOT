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
        rdpEpsilonMm: Float = 0.15f
    ): CompiledPlotJob {
        val bed = BedBounds.fromConfig(config)
        var doc = generator.generate(bed, params)
        if (enableBedClip) {
            doc = BedClipFilter.apply(doc, ParamValues(mapOf(BedClipFilter.marginParam.key to clipMarginMm)))
        }
        if (enableRdp) {
            doc = RdpSimplifyFilter.apply(doc, ParamValues(mapOf(RdpSimplifyFilter.epsilonParam.key to rdpEpsilonMm)))
        }
        return VectorCompiler.compile(doc, config)
    }
}