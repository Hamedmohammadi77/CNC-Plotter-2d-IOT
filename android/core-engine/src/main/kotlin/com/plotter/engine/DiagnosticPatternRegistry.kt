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

    val filters: List<VectorFilterPlugin> = listOf(
        BedClipFilter,
        RdpSimplifyFilter
    )

    fun generatorById(id: String): VectorGeneratorPlugin? = generators.firstOrNull { it.id == id }

    fun filterById(id: String): VectorFilterPlugin? = filters.firstOrNull { it.id == id }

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