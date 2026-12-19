package com.plotter.engine

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/**
 * "Darkest-Trace-Erase" Sketching Engine (Phase 4).
 * Repeatedly locates the darkest remaining cell, draws a tangent stroke, and lightens it.
 */
object DarkestTraceErasePlugin : ImageVectorPlugin {
    val strokesParam = ParamSpec.IntRange("strokes", "Max Strokes", 360, 80, 900)
    val lengthParam = ParamSpec.FloatRange("length_mm", "Stroke Length (mm)", 5.5f, 2.0f, 12.0f, 0.5f)
    val attenuationParam = ParamSpec.FloatRange("atten", "Erase Factor", 0.34f, 0.10f, 0.65f, 0.02f)
    val marginParam = ParamSpec.FloatRange("margin_mm", "Inset Margin (mm)", 5f, 0f, 20f, 1f)
    val invertParam = ParamSpec.Toggle("invert", "Invert Tones", false)

    override val id: String = "p4_darkest"
    override val displayName: String = "Darkest Sketch"
    override val description: String = "Greedy graphite-style darkest-stroke sketch with attenuation."
    override val category: PluginCategory = PluginCategory.IMAGE_CV
    override val parameters: List<ParamSpec> = listOf(
        strokesParam, lengthParam, attenuationParam, marginParam, invertParam
    )

    override fun generate(bed: BedBounds, params: ParamValues): VectorDocument =
        generate(bed, LuminanceImage.syntheticSample(64, 64), params)

    override fun generate(bed: BedBounds, image: LuminanceImage, params: ParamValues): VectorDocument {
        val totalStrokes = params.int(strokesParam)
        val strokeLenMm = params.float(lengthParam)
        val lighten = params.float(attenuationParam)
        val marginCap = (minOf(bed.maxXMm, bed.maxYMm) / 2f - 2f).coerceAtLeast(0f)
        val margin = params.float(marginParam).coerceIn(0f, marginCap)

        val grid = 56
        val src = (if (params.bool(invertParam)) image.inverted() else image).downsampledTo(grid)
        val w = src.width
        val h = src.height
        val lum = FloatArray(w * h) { i -> src.at(i % w, i / w) }

        val x0 = margin
        val y0 = margin
        val usableW = (bed.maxXMm - margin * 2f).coerceAtLeast(1f)
        val usableH = (bed.maxYMm - margin * 2f).coerceAtLeast(1f)
        val lines = ArrayList<Polyline>(totalStrokes)

        for (step in 0 until totalStrokes) {
            var minLum = 1f
            var tx = 0
            var ty = 0
            for (i in lum.indices) {
                if (lum[i] < minLum) {
                    minLum = lum[i]
                    tx = i % w
                    ty = i / w
                }
            }
            if (minLum > 0.84f) break

            val gx = lum[ty * w + (tx + 1).coerceAtMost(w - 1)] - lum[ty * w + (tx - 1).coerceAtLeast(0)]
            val gy = lum[(ty + 1).coerceAtMost(h - 1) * w + tx] - lum[(ty - 1).coerceAtLeast(0) * w + tx]
            val angle = atan2(gy.toDouble(), gx.toDouble()) + PI / 2.0

            val cx = x0 + (tx.toFloat() / (w - 1).coerceAtLeast(1)) * usableW
            val cy = y0 + (1f - ty.toFloat() / (h - 1).coerceAtLeast(1)) * usableH
            val half = strokeLenMm * 0.5f
            val dx = (cos(angle) * half).toFloat()
            val dy = -(sin(angle) * half).toFloat()

            val p1 = Point2D((cx - dx).coerceIn(0f, bed.maxXMm), (cy - dy).coerceIn(0f, bed.maxYMm))
            val p2 = Point2D((cx + dx).coerceIn(0f, bed.maxXMm), (cy + dy).coerceIn(0f, bed.maxYMm))
            lines.add(Polyline(listOf(p1, p2)))

            // Attenuate cells along the stroke
            val halfGrid = (half / usableW * w).coerceAtLeast(1.5f)
            val gxD = cos(angle).toFloat()
            val gyD = sin(angle).toFloat()
            for (s in -5..5) {
                val t = s / 5f
                val ix = (tx + gxD * halfGrid * t).toInt().coerceIn(0, w - 1)
                val iy = (ty + gyD * halfGrid * t).toInt().coerceIn(0, h - 1)
                for (oy in -1..1) {
                    val ny = (iy + oy).coerceIn(0, h - 1)
                    for (ox in -1..1) {
                        val nx = (ix + ox).coerceIn(0, w - 1)
                        val wFactor = if (ox == 0 && oy == 0) 1f else 0.55f
                        val idx = ny * w + nx
                        lum[idx] = (lum[idx] + lighten * wFactor).coerceAtMost(1f)
                    }
                }
            }
        }

        return VectorDocument("darkest_sketch_${lines.size}s", lines, bed)
    }
}
