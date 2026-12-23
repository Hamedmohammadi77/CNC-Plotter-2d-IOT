package com.plotter.engine

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/**
 * Wall Street Journal "Hedcut" portrait engine (Phase 4).
 * Mid-tones -> micro stipple dots (small hexagon loops sized for 0.7 mm nib).
 * Shadows -> directional contour-following hatching.
 */
object HedcutPlugin : ImageVectorPlugin {
    val dotSpacingParam = ParamSpec.FloatRange("dot_spacing", "Stipple Step (mm)", 2.2f, 1.2f, 4.0f, 0.2f)
    val hatchSpacingParam = ParamSpec.FloatRange("hatch_spacing", "Hatch Step (mm)", 1.9f, 1.0f, 3.8f, 0.2f)
    val shadowCutoffParam = ParamSpec.FloatRange("shadow_cut", "Shadow Cutoff", 0.36f, 0.15f, 0.60f, 0.02f)
    val marginParam = ParamSpec.FloatRange("margin_mm", "Inset Margin (mm)", 5f, 0f, 20f, 1f)
    val invertParam = ParamSpec.Toggle("invert", "Invert Tones", false)

    override val id: String = "p4_hedcut"
    override val displayName: String = "Hedcut Stipple"
    override val description: String = "Mid-tone stipples + shadow directional hatching (0.7mm tuned)."
    override val category: PluginCategory = PluginCategory.IMAGE_CV
    override val parameters: List<ParamSpec> = listOf(
        dotSpacingParam, hatchSpacingParam, shadowCutoffParam, marginParam, invertParam
    )

    override fun generate(bed: BedBounds, params: ParamValues): VectorDocument =
        generate(bed, LuminanceImage.syntheticSample(96, 96), params)

    override fun generate(bed: BedBounds, image: LuminanceImage, params: ParamValues): VectorDocument =
        generate(bed, image, params) { false }

    override fun generate(
        bed: BedBounds,
        image: LuminanceImage,
        params: ParamValues,
        isCancelled: () -> Boolean
    ): VectorDocument {
        if (isCancelled()) return VectorDocument("hedcut_cancelled", emptyList(), bed)
        val dotStep = params.float(dotSpacingParam)
        val hatchStep = params.float(hatchSpacingParam)
        val shadowCut = params.float(shadowCutoffParam)
        val marginCap = (minOf(bed.maxXMm, bed.maxYMm) / 2f - 2f).coerceAtLeast(0f)
        val margin = params.float(marginParam).coerceIn(0f, marginCap)
        val source = if (params.bool(invertParam)) image.inverted() else image

        val x0 = margin
        val y0 = margin
        val usableW = (bed.maxXMm - margin * 2f).coerceAtLeast(1f)
        val usableH = (bed.maxYMm - margin * 2f).coerceAtLeast(1f)

        val rng = Random(1337)
        val strokes = ArrayList<Polyline>()

        // 1. Mid-tones -> jittered stipple dots (0.35mm radius crisp micro-circle for 0.7mm pen)
        var y = y0
        while (y <= y0 + usableH) {
            if (isCancelled()) return VectorDocument("hedcut_cancelled", emptyList(), bed)
            var x = x0
            while (x <= x0 + usableW) {
                val jx = x + (rng.nextFloat() - 0.5f) * dotStep * 0.6f
                val jy = y + (rng.nextFloat() - 0.5f) * dotStep * 0.6f
                val u = ((jx - x0) / usableW).coerceIn(0f, 1f)
                val v = ((jy - y0) / usableH).coerceIn(0f, 1f)
                val lum = source.sampleBilinear(u, v)
                if (lum in shadowCut..0.76f) {
                    val density = 1f - (lum - shadowCut) / (0.76f - shadowCut)
                    if (rng.nextFloat() < density * 0.9f) {
                        val r = 0.25f + density * 0.25f
                        val pts = ArrayList<Point2D>(7)
                        for (k in 0..6) {
                            val a = k * (2.0 * PI / 6.0)
                            pts.add(
                                Point2D(
                                    (jx + cos(a) * r).toFloat().coerceIn(0f, bed.maxXMm),
                                    (jy + sin(a) * r).toFloat().coerceIn(0f, bed.maxYMm)
                                )
                            )
                        }
                        strokes.add(Polyline(pts))
                    }
                }
                x += dotStep
            }
            y += dotStep
        }

        // 2. Shadows -> directional contour hatching perpendicular to luminance gradient
        val du = 0.02f
        val dv = 0.02f
        y = y0
        while (y <= y0 + usableH) {
            if (isCancelled()) return VectorDocument("hedcut_cancelled", emptyList(), bed)
            var x = x0
            while (x <= x0 + usableW) {
                val u = ((x - x0) / usableW).coerceIn(0f, 1f)
                val v = ((y - y0) / usableH).coerceIn(0f, 1f)
                val lum = source.sampleBilinear(u, v)
                if (lum < shadowCut) {
                    val gx = source.sampleBilinear(u + du, v) - source.sampleBilinear(u - du, v)
                    val gy = source.sampleBilinear(u, v + dv) - source.sampleBilinear(u, v - dv)
                    val angle = atan2(gy.toDouble(), gx.toDouble()) + PI / 2.0
                    val halfLen = (1.1f + (shadowCut - lum) * 2.2f).coerceIn(0.8f, 2.6f)
                    val dx = (cos(angle) * halfLen).toFloat()
                    val dy = (sin(angle) * halfLen).toFloat()
                    strokes.add(
                        Polyline(
                            listOf(
                                Point2D((x - dx).coerceIn(0f, bed.maxXMm), (y - dy).coerceIn(0f, bed.maxYMm)),
                                Point2D((x + dx).coerceIn(0f, bed.maxXMm), (y + dy).coerceIn(0f, bed.maxYMm))
                            )
                        )
                    )
                }
                x += hatchStep
            }
            y += hatchStep
        }

        return VectorDocument("hedcut_${strokes.size}s", strokes, bed)
    }
}
