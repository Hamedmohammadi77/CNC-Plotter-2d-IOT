package com.plotter.engine

import kotlin.math.hypot
import kotlin.random.Random

/**
 * Streamline Flow Field engine (Phase 4).
 * Integrates smooth curves orthogonal to image luminance gradients via RK4.
 */
object FlowFieldPlugin : ImageVectorPlugin {
    val streamlinesParam = ParamSpec.IntRange("streams", "Streamlines", 220, 60, 480)
    val stepsParam = ParamSpec.IntRange("steps", "Max Steps / Line", 28, 8, 60)
    val stepSizeParam = ParamSpec.FloatRange("step_mm", "Step Size (mm)", 1.0f, 0.5f, 2.2f, 0.1f)
    val seedParam = ParamSpec.IntRange("seed", "Random Seed", 7, 1, 999)
    val marginParam = ParamSpec.FloatRange("margin_mm", "Inset Margin (mm)", 5f, 0f, 20f, 1f)
    val invertParam = ParamSpec.Toggle("invert", "Invert Tones", false)

    override val id: String = "p4_flow"
    override val displayName: String = "Flow Field"
    override val description: String = "RK4 swirling streamlines following image contour tangents."
    override val category: PluginCategory = PluginCategory.IMAGE_CV
    override val parameters: List<ParamSpec> = listOf(
        streamlinesParam, stepsParam, stepSizeParam, seedParam, marginParam, invertParam
    )

    override fun generate(bed: BedBounds, params: ParamValues): VectorDocument =
        generate(bed, LuminanceImage.syntheticSample(96, 96), params)

    override fun generate(bed: BedBounds, image: LuminanceImage, params: ParamValues): VectorDocument {
        val count = params.int(streamlinesParam)
        val maxSteps = params.int(stepsParam)
        val stepMm = params.float(stepSizeParam)
        val seed = params.int(seedParam)
        val marginCap = (minOf(bed.maxXMm, bed.maxYMm) / 2f - 2f).coerceAtLeast(0f)
        val margin = params.float(marginParam).coerceIn(0f, marginCap)

        val src = (if (params.bool(invertParam)) image.inverted() else image).downsampledTo(96)
        val x0 = margin
        val y0 = margin
        val usableW = (bed.maxXMm - margin * 2f).coerceAtLeast(1f)
        val usableH = (bed.maxYMm - margin * 2f).coerceAtLeast(1f)

        fun tangentAt(px: Float, py: Float): Pair<Float, Float>? {
            val u = ((px - x0) / usableW).coerceIn(0.01f, 0.99f)
            val v = ((py - y0) / usableH).coerceIn(0.01f, 0.99f)
            val d = 0.02f
            val gx = src.sampleBilinear(u + d, v) - src.sampleBilinear(u - d, v)
            val gy = src.sampleBilinear(u, v + d) - src.sampleBilinear(u, v - d)
            val mag = hypot(gx, gy)
            if (mag < 0.012f) return null
            return (-gy / mag) to (gx / mag)
        }

        fun rk4Step(x: Float, y: Float, h: Float): Point2D? {
            val k1 = tangentAt(x, y) ?: return null
            val k2 = tangentAt(x + 0.5f * h * k1.first, y + 0.5f * h * k1.second) ?: k1
            val k3 = tangentAt(x + 0.5f * h * k2.first, y + 0.5f * h * k2.second) ?: k2
            val k4 = tangentAt(x + h * k3.first, y + h * k3.second) ?: k3
            val nx = x + (h / 6f) * (k1.first + 2f * k2.first + 2f * k3.first + k4.first)
            val ny = y + (h / 6f) * (k1.second + 2f * k2.second + 2f * k3.second + k4.second)
            if (nx !in x0..(x0 + usableW) || ny !in y0..(y0 + usableH)) return null
            return Point2D(nx, ny)
        }

        val rng = Random(seed)
        val lines = ArrayList<Polyline>()
        var attempts = 0
        while (lines.size < count && attempts < count * 8) {
            attempts++
            var x = x0 + rng.nextFloat() * usableW
            var y = y0 + rng.nextFloat() * usableH
            val u = ((x - x0) / usableW).coerceIn(0f, 1f)
            val v = ((y - y0) / usableH).coerceIn(0f, 1f)
            val darkness = 1f - src.sampleBilinear(u, v)
            if (rng.nextFloat() > darkness * 1.15f) continue

            val pts = ArrayList<Point2D>(maxSteps + 1)
            pts.add(Point2D(x, y))
            for (s in 0 until maxSteps) {
                val next = rk4Step(x, y, stepMm) ?: break
                pts.add(next)
                x = next.xMm
                y = next.yMm
            }
            if (pts.size >= 3) lines.add(Polyline(RdpSimplifyFilter.simplify(pts, 0.14f)))
        }

        return VectorDocument("flow_field_${lines.size}s", lines, bed)
    }
}
