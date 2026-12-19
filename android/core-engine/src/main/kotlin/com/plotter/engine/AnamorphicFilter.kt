package com.plotter.engine

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Cylindrical Anamorphic Mirror Projection Filter (Phase 4).
 * Warps coordinates outward so the artwork resolves in a central cylindrical mirror.
 */
object AnamorphicFilter : VectorFilterPlugin {
    val mirrorRadiusParam = ParamSpec.FloatRange("mirror_r", "Mirror Radius (mm)", 14f, 6f, 25f, 1f)
    val viewHeightParam = ParamSpec.FloatRange("view_h", "View Height (mm)", 95f, 40f, 180f, 5f)

    override val id: String = "filter_anamorphic"
    override val displayName: String = "Anamorphic Warp"
    override val parameters: List<ParamSpec> = listOf(mirrorRadiusParam, viewHeightParam)

    override fun apply(document: VectorDocument, params: ParamValues): VectorDocument {
        val rMirror = params.float(mirrorRadiusParam)
        val hView = params.float(viewHeightParam)
        val bed = document.bed
        val cx = bed.maxXMm / 2f
        val cy = bed.maxYMm / 2f
        val maxBedR = minOf(bed.maxXMm, bed.maxYMm) / 2f - 1f

        val warped = document.polylines.map { line ->
            line.copy(
                points = line.points.map { pt ->
                    val rx = pt.xMm - cx
                    val ry = pt.yMm - cy
                    val r = hypot(rx, ry)
                    val theta = atan2(ry.toDouble(), rx.toDouble())
                    val rWarp = ((rMirror * hView) / (hView - r).coerceAtLeast(10f)).coerceIn(rMirror * 0.8f, maxBedR)
                    Point2D(
                        xMm = (cx + rWarp * cos(theta)).toFloat().coerceIn(0f, bed.maxXMm),
                        yMm = (cy + rWarp * sin(theta)).toFloat().coerceIn(0f, bed.maxYMm)
                    )
                }
            )
        }
        return document.copy(name = "${document.name}_anamorphic", polylines = warped)
    }
}
