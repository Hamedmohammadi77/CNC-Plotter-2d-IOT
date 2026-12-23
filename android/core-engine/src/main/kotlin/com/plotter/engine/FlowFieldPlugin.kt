package com.plotter.engine

import kotlin.math.hypot
import kotlin.random.Random

object FlowFieldPlugin : ImageVectorPlugin {
    val streamlinesParam = ParamSpec.IntRange("streams", "Streamlines", 220, 60, 480)
    val stepsParam = ParamSpec.IntRange("steps", "Max Steps / Line", 28, 8, 60)
    val stepSizeParam = ParamSpec.FloatRange("step_mm", "Step Size (mm)", 1.0f, 0.5f, 2.2f, 0.1f)
    val seedParam = ParamSpec.IntRange("seed", "Random Seed", 7, 1, 999)
    val marginParam = ParamSpec.FloatRange("margin_mm", "Inset Margin (mm)", 5f, 0f, 20f, 1f)
    val invertParam = ParamSpec.Toggle("invert", "Invert Tones", false)
    override val id = "p4_flow"; override val displayName = "Flow Field"
    override val description = "RK4 swirling streamlines following image contour tangents."
    override val category = PluginCategory.IMAGE_CV
    override val parameters = listOf(streamlinesParam, stepsParam, stepSizeParam, seedParam, marginParam, invertParam)
    override fun generate(bed: BedBounds, params: ParamValues): VectorDocument = generate(bed, LuminanceImage.syntheticSample(96, 96), params)
    override fun generate(bed: BedBounds, image: LuminanceImage, params: ParamValues): VectorDocument =
        generate(bed, image, params) { false }

    override fun generate(
        bed: BedBounds,
        image: LuminanceImage,
        params: ParamValues,
        isCancelled: () -> Boolean
    ): VectorDocument {
        if (isCancelled()) return VectorDocument("flow_cancelled", emptyList(), bed)
        val count = params.int(streamlinesParam); val maxSteps = params.int(stepsParam); val stepMm = params.float(stepSizeParam)
        val margin = params.float(marginParam).coerceIn(0f, (minOf(bed.maxXMm, bed.maxYMm) / 2f - 2f).coerceAtLeast(0f))
        val src = (if (params.bool(invertParam)) image.inverted() else image).downsampledTo(1080)
        val x0 = margin; val y0 = margin; val usableW = (bed.maxXMm - margin * 2f).coerceAtLeast(1f); val usableH = (bed.maxYMm - margin * 2f).coerceAtLeast(1f)
        val d = maxOf(0.002f, 1.5f / maxOf(src.width, src.height))
        fun tangentAt(px: Float, py: Float): Pair<Float, Float>? {
            val u = ((px - x0) / usableW).coerceIn(0.005f, 0.995f); val v = ((py - y0) / usableH).coerceIn(0.005f, 0.995f)
            val gx = src.sampleBilinear(u + d, v) - src.sampleBilinear(u - d, v)
            val gy = src.sampleBilinear(u, v + d) - src.sampleBilinear(u, v - d)
            val mag = hypot(gx, gy); return if (mag < 0.012f) null else (-gy / mag) to (gx / mag)
        }
        fun rk4(x: Float, y: Float, h: Float): Point2D? {
            val k1 = tangentAt(x, y) ?: return null
            val k2 = tangentAt(x + 0.5f * h * k1.first, y + 0.5f * h * k1.second) ?: k1
            val k3 = tangentAt(x + 0.5f * h * k2.first, y + 0.5f * h * k2.second) ?: k2
            val k4 = tangentAt(x + h * k3.first, y + h * k3.second) ?: k3
            val nx = x + (h / 6f) * (k1.first + 2f * k2.first + 2f * k3.first + k4.first)
            val ny = y + (h / 6f) * (k1.second + 2f * k2.second + 2f * k3.second + k4.second)
            return if (nx in x0..(x0 + usableW) && ny in y0..(y0 + usableH)) Point2D(nx, ny) else null
        }
        val rng = Random(params.int(seedParam)); val lines = ArrayList<Polyline>(); var attempts = 0
        while (lines.size < count && attempts < count * 8) {
            if ((attempts and 31) == 0 && isCancelled()) return VectorDocument("flow_cancelled", emptyList(), bed)
            attempts++; var x = x0 + rng.nextFloat() * usableW; var y = y0 + rng.nextFloat() * usableH
            if (rng.nextFloat() > (1f - src.sampleBilinear(((x - x0) / usableW).coerceIn(0f, 1f), ((y - y0) / usableH).coerceIn(0f, 1f))) * 1.15f) continue
            val pts = ArrayList<Point2D>(maxSteps + 1); pts.add(Point2D(x, y))
            for (s in 0 until maxSteps) { val nxt = rk4(x, y, stepMm) ?: break; pts.add(nxt); x = nxt.xMm; y = nxt.yMm }
            if (pts.size >= 3) lines.add(Polyline(RdpSimplifyFilter.simplify(pts, 0.14f)))
        }
        return VectorDocument("flow_field_${lines.size}s", lines, bed)
    }
}