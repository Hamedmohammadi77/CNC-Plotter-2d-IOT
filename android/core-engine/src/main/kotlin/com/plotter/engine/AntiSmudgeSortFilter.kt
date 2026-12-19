package com.plotter.engine

import kotlin.math.floor

object AntiSmudgeSortFilter : VectorFilterPlugin {
    val bandHeightParam = ParamSpec.FloatRange("band_mm", "Band Height (mm)", 10f, 4f, 30f, 1f)

    override val id: String = "filter_anti_smudge"
    override val displayName: String = "Anti-Smudge Sort"
    override val parameters: List<ParamSpec> = listOf(bandHeightParam)

    override fun apply(document: VectorDocument, params: ParamValues): VectorDocument {
        if (document.polylines.size < 2) return document
        val bandMm = params.float(bandHeightParam).coerceAtLeast(1f)

        val nonEmpty = document.polylines.filter { it.points.isNotEmpty() }
        if (nonEmpty.size < 2) return document.copy(polylines = nonEmpty)

        val grouped = nonEmpty.groupBy { line ->
            val maxY = line.points.maxOf { it.yMm }
            floor(maxY / bandMm).toInt()
        }

        val sortedBands = grouped.keys.sortedDescending()
        val ordered = ArrayList<Polyline>(nonEmpty.size)
        var cursor = Point2D(0f, document.bed.maxYMm)

        for (bandKey in sortedBands) {
            val remaining = grouped[bandKey].orEmpty().toMutableList()
            while (remaining.isNotEmpty()) {
                var bestIdx = 0
                var bestDist = Float.POSITIVE_INFINITY
                var bestReverse = false

                for (i in remaining.indices) {
                    val pts = remaining[i].points
                    val dStart = cursor.distanceTo(pts.first())
                    if (dStart < bestDist) {
                        bestDist = dStart
                        bestIdx = i
                        bestReverse = false
                    }
                    if (pts.size >= 2) {
                        val dEnd = cursor.distanceTo(pts.last())
                        if (dEnd < bestDist) {
                            bestDist = dEnd
                            bestIdx = i
                            bestReverse = true
                        }
                    }
                }

                val picked = remaining.removeAt(bestIdx)
                val finalLine = if (bestReverse) picked.copy(points = picked.points.asReversed()) else picked
                ordered.add(finalLine)
                cursor = finalLine.points.last()
            }
        }

        return document.copy(polylines = ordered)
    }
}