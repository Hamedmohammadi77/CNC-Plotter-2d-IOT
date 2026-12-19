package com.plotter.engine

import kotlin.math.roundToInt

object DiagnosticPatternRegistry {
    val generators: List<VectorGeneratorPlugin> = listOf(
        BoundaryFramePattern,
        CalibrationSquarePattern,
        BacklashCombPattern,
        ZPressureLadderPattern,
        StressSpiralPattern
    )

    val imageGenerators: List<ImageVectorPlugin> = listOf(
        AmFmSquigglePlugin,
        TspSingleLinePlugin,
        FdogContourPlugin
    )

    val phase4Generators: List<ImageVectorPlugin> = listOf(
        FmmContourPlugin,
        HedcutPlugin,
        StringArtPlugin,
        FlowFieldPlugin,
        DarkestTraceErasePlugin
    )

    val textGenerators: List<VectorGeneratorPlugin> = listOf(
        CircuitDocumentPlugin
    )

    val allGenerators: List<VectorGeneratorPlugin> =
        generators + imageGenerators + phase4Generators + textGenerators

    val filters: List<VectorFilterPlugin> = listOf(
        BedClipFilter,
        RdpSimplifyFilter
    )

    val allFilters: List<VectorFilterPlugin> = filters + listOf(
        AntiSmudgeSortFilter,
        AnamorphicFilter,
        MicroTextFilter
    )

    fun generatorById(id: String): VectorGeneratorPlugin? = allGenerators.firstOrNull { it.id == id }

    fun imageGeneratorById(id: String): ImageVectorPlugin? =
        (imageGenerators + phase4Generators).firstOrNull { it.id == id }

    fun generatorsFor(category: PluginCategory): List<VectorGeneratorPlugin> =
        allGenerators.filter { it.category == category }

    fun filterById(id: String): VectorFilterPlugin? = allFilters.firstOrNull { it.id == id }

    fun calculateCalibratedStepsPerMmX100(
        currentStepsX100: Int,
        expectedMm: Float,
        measuredMm: Float
    ): Int? {
        if (currentStepsX100 <= 0 || expectedMm <= 0f || measuredMm <= 0f) return null
        val adjusted = (currentStepsX100.toDouble() * expectedMm.toDouble() / measuredMm.toDouble()).roundToInt()
        return adjusted.coerceIn(100, 65535)
    }
}
