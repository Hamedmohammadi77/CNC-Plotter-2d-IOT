package com.plotter.engine

import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.sin

object AmFmSquigglePlugin : ImageVectorPlugin {
    val rowsParam = ParamSpec.IntRange("rows", "Scanlines", 22, 10, 80)
    val amplitudeParam = ParamSpec.FloatRange("amp_max_mm", "Max Amplitude (mm)", 1.6f, 0.3f, 3.2f, 0.1f)
    val frequencyParam = ParamSpec.FloatRange("freq_max", "Frequency Scale", 0.75f, 0.25f, 1.8f, 0.05f)
    val samplesPerRowParam = ParamSpec.IntRange("samples_row", "Min Samples / Line", 64, 24, 320)
    val marginParam = ParamSpec.FloatRange("margin_mm", "Inset Margin (mm)", 5f, 0f, 20f, 1f)
    val invertParam = ParamSpec.Toggle("invert", "Invert Tones", false)

    override val id = "art_squiggle"
    override val displayName = "AM/FM Squiggle"
    override val description = "Nyquist-safe single-stroke wave tuned for 0.7mm gel pen nib."
    override val category = PluginCategory.IMAGE_CV
    override val parameters = listOf(rowsParam, amplitudeParam, frequencyParam, samplesPerRowParam, marginParam, invertParam)
    internal const val MAX_PHASE_RAD_PER_SEGMENT: Double = 0.45 * 2.0 * PI

    override fun generate(bed: BedBounds, params: ParamValues): VectorDocument = generate(bed, LuminanceImage.syntheticSample(), params)
    override fun generate(bed: BedBounds, image: LuminanceImage, params: ParamValues): VectorDocument =
        generate(bed, image, params) { false }

    override fun generate(
        bed: BedBounds,
        image: LuminanceImage,
        params: ParamValues,
        isCancelled: () -> Boolean
    ): VectorDocument {
        if (isCancelled()) return VectorDocument("squiggle_cancelled", emptyList(), bed)
        val rows = params.int(rowsParam); val maxAmpMm = params.float(amplitudeParam)
        val freqScale = params.float(frequencyParam); val minSamples = params.int(samplesPerRowParam)
        val margin = params.float(marginParam).coerceIn(0f, (minOf(bed.maxXMm, bed.maxYMm) / 2f - 2f).coerceAtLeast(0f))
        val source = if (params.bool(invertParam)) image.inverted() else image
        val x0 = margin; val x1 = (bed.maxXMm - margin).coerceAtLeast(x0 + 1f)
        val y0 = margin; val y1 = (bed.maxYMm - margin).coerceAtLeast(y0 + 1f)
        val usableW = x1 - x0; val usableH = y1 - y0
        val baseFreqMin = 0.06 * freqScale; val baseFreqMax = 0.56 * freqScale
        val nyquist = ceil((baseFreqMax * 2.0 * PI * usableW) / MAX_PHASE_RAD_PER_SEGMENT).toInt().coerceAtLeast(16)
        val effectiveSamples = maxOf(minSamples, nyquist).coerceAtMost(640)
        val points = ArrayList<Point2D>(rows * (effectiveSamples + 1))
        for (r in 0 until rows) {
            if (isCancelled()) return VectorDocument("squiggle_cancelled", emptyList(), bed)
            val v = if (rows == 1) 0.5f else 1f - r.toFloat() / (rows - 1).toFloat()
            val yBase = y0 + v * usableH; val ltr = (r % 2) == 0; var phase = 0.0
            val dx = usableW.toDouble() / effectiveSamples.toDouble()
            for (s in 0..effectiveSamples) {
                val u = if (ltr) s.toFloat() / effectiveSamples else 1f - s.toFloat() / effectiveSamples
                val x = x0 + u * usableW
                val darkness = 1f - source.sampleBilinear(u, v)
                val amp = if (darkness < 0.05f) 0f else darkness * maxAmpMm
                val omega = (baseFreqMin + darkness * (baseFreqMax - baseFreqMin)) * 2.0 * PI
                if (s > 0) phase += (omega * dx).coerceAtMost(MAX_PHASE_RAD_PER_SEGMENT)
                points.add(Point2D(x.coerceIn(0f, bed.maxXMm), (yBase + amp * sin(phase)).toFloat().coerceIn(0f, bed.maxYMm)))
            }
        }
        return VectorDocument("am_fm_squiggle_${rows}r", if (points.size >= 2) listOf(Polyline(points)) else emptyList(), bed)
    }
}