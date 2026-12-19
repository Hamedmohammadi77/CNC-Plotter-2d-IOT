package com.plotter.engine

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Virtual String Art / Radon Chord Engine (Phase 4).
 * Single continuous polyline jumping greedily between circular perimeter pins
 * along the darkest remaining chord.
 */
object StringArtPlugin : ImageVectorPlugin {
    val pinsParam = ParamSpec.IntRange("pins", "Perimeter Pins", 128, 64, 220)
    val chordsParam = ParamSpec.IntRange("chords", "Max Chords", 420, 100, 900)
    val attenuationParam = ParamSpec.FloatRange("attenuation", "Ink Lighten", 0.16f, 0.05f, 0.35f, 0.02f)
    val marginParam = ParamSpec.FloatRange("margin_mm", "Inset Margin (mm)", 5f, 0f, 20f, 1f)
    val invertParam = ParamSpec.Toggle("invert", "Invert Tones", false)

    override val id: String = "p4_stringart"
    override val displayName: String = "String Art"
    override val description: String = "Continuous Radon chord string art across virtual pin circle."
    override val category: PluginCategory = PluginCategory.IMAGE_CV
    override val parameters: List<ParamSpec> = listOf(
        pinsParam, chordsParam, attenuationParam, marginParam, invertParam
    )

    override fun generate(bed: BedBounds, params: ParamValues): VectorDocument =
        generate(bed, LuminanceImage.syntheticSample(80, 80), params)

    override fun generate(bed: BedBounds, image: LuminanceImage, params: ParamValues): VectorDocument {
        val pinCount = params.int(pinsParam)
        val maxChords = params.int(chordsParam)
        val lighten = params.float(attenuationParam)
        val marginCap = (minOf(bed.maxXMm, bed.maxYMm) / 2f - 4f).coerceAtLeast(0f)
        val margin = params.float(marginParam).coerceIn(0f, marginCap)

        val grid = 72
        val src = (if (params.bool(invertParam)) image.inverted() else image).downsampledTo(grid)
        val w = src.width
        val h = src.height
        val darkness = FloatArray(w * h) { i -> 1f - src.at(i % w, i / w) }

        val cx = bed.maxXMm / 2f
        val cy = bed.maxYMm / 2f
        val radius = (minOf(bed.maxXMm, bed.maxYMm) / 2f - margin).coerceAtLeast(5f)

        val pinBed = Array(pinCount) { i ->
            val a = 2.0 * PI * i / pinCount
            Point2D((cx + radius * cos(a)).toFloat(), (cy + radius * sin(a)).toFloat())
        }
        val pinGx = FloatArray(pinCount) { i ->
            val a = 2.0 * PI * i / pinCount
            ((0.5 + 0.48 * cos(a)) * (w - 1)).toFloat().coerceIn(0f, (w - 1).toFloat())
        }
        val pinGy = FloatArray(pinCount) { i ->
            val a = 2.0 * PI * i / pinCount
            ((0.5 - 0.48 * sin(a)) * (h - 1)).toFloat().coerceIn(0f, (h - 1).toFloat())
        }

        val minPinGap = (pinCount / 14).coerceAtLeast(6)
        val path = ArrayList<Point2D>(maxChords + 1)
        var currentPin = 0
        path.add(pinBed[0])

        val samples = 24
        for (c in 0 until maxChords) {
            val sx = pinGx[currentPin]
            val sy = pinGy[currentPin]
            var bestPin = -1
            var bestScore = -1f

            // Sample candidates (stride 1 or 2 keeps runtime snappy)
            for (cand in 0 until pinCount) {
                val dist = abs(cand - currentPin)
                if (dist < minPinGap || (pinCount - dist) < minPinGap) continue
                val ex = pinGx[cand]
                val ey = pinGy[cand]
                var sum = 0f
                for (k in 0..samples) {
                    val t = k.toFloat() / samples.toFloat()
                    val ix = (sx + (ex - sx) * t).toInt().coerceIn(0, w - 1)
                    val iy = (sy + (ey - sy) * t).toInt().coerceIn(0, h - 1)
                    sum += darkness[iy * w + ix]
                }
                val avg = sum / (samples + 1)
                if (avg > bestScore) {
                    bestScore = avg
                    bestPin = cand
                }
            }
            if (bestPin == -1 || bestScore <= 0.04f) break

            // Attenuate drawn chord on working darkness buffer
            val ex = pinGx[bestPin]
            val ey = pinGy[bestPin]
            for (k in 0..samples * 2) {
                val t = k.toFloat() / (samples * 2).toFloat()
                val ix = (sx + (ex - sx) * t).toInt().coerceIn(0, w - 1)
                val iy = (sy + (ey - sy) * t).toInt().coerceIn(0, h - 1)
                val idx = iy * w + ix
                darkness[idx] = (darkness[idx] - lighten).coerceAtLeast(0f)
            }

            path.add(pinBed[bestPin])
            currentPin = bestPin
        }

        return VectorDocument(
            name = "string_art_${path.size - 1}c",
            polylines = if (path.size >= 2) listOf(Polyline(path)) else emptyList(),
            bed = bed
        )
    }
}
