package com.plotter.engine

import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.sin

/**
 * Single-stroke boustrophedon AM/FM squiggle scanlines.
 *
 * Nyquist Fix:
 * Previous fixed sampling (e.g., 44 samples across 90 mm at 0.71 cycles/mm) produced
 * 1.46 cycles/sample (> 0.5 Nyquist), causing severe Moire / aliasing artifacts.
 * Every span now dynamically subdivides so phase advance per segment is <= 0.45 * 2*PI
 * (strictly below the Nyquist limit of 0.5 cycles/sample), and defaults are tuned for a
 * 0.7 mm SGP-102 gel pen nib on a 100x100 mm bed.
 */
object AmFmSquigglePlugin : ImageVectorPlugin {
    // Tuned for 0.7 mm gel pen nib (~4.1 mm row spacing on 90 mm usable height)
    val rowsParam = ParamSpec.IntRange("rows", "Scanlines", 22, 10, 50)
    val amplitudeParam = ParamSpec.FloatRange("amp_max_mm", "Max Amplitude (mm)", 1.6f, 0.3f, 3.2f, 0.1f)
    val frequencyParam = ParamSpec.FloatRange("freq_max", "Frequency Scale", 0.75f, 0.25f, 1.8f, 0.05f)
    val samplesPerRowParam = ParamSpec.IntRange("samples_row", "Min Samples / Line", 64, 24, 160)
    val marginParam = ParamSpec.FloatRange("margin_mm", "Inset Margin (mm)", 5f, 0f, 20f, 1f)
    val invertParam = ParamSpec.Toggle("invert", "Invert Tones", false)

    override val id: String = "art_squiggle"
    override val displayName: String = "AM/FM Squiggle"
    override val description: String = "Nyquist-safe single-stroke wave tuned for 0.7mm gel pen nib."
    override val category: PluginCategory = PluginCategory.IMAGE_CV
    override val parameters: List<ParamSpec> = listOf(
        rowsParam,
        amplitudeParam,
        frequencyParam,
        samplesPerRowParam,
        marginParam,
        invertParam
    )

    // Strict Nyquist safety limit: <= 0.45 cycles per emitted segment (below 0.50 limit)
    internal const val MAX_PHASE_RAD_PER_SEGMENT: Double = 0.45 * 2.0 * PI

    override fun generate(bed: BedBounds, params: ParamValues): VectorDocument =
        generate(bed, LuminanceImage.syntheticSample(), params)

    override fun generate(
        bed: BedBounds,
        image: LuminanceImage,
        params: ParamValues
    ): VectorDocument {
        val rows = params.int(rowsParam)
        val maxAmpMm = params.float(amplitudeParam)
        val freqScale = params.float(frequencyParam)
        val minSamples = params.int(samplesPerRowParam)
        val marginCap = (minOf(bed.maxXMm, bed.maxYMm) / 2f - 2f).coerceAtLeast(0f)
        val margin = params.float(marginParam).coerceIn(0f, marginCap)
        val source = if (params.bool(invertParam)) image.inverted() else image

        val x0 = margin
        val x1 = (bed.maxXMm - margin).coerceAtLeast(x0 + 1f)
        val y0 = margin
        val y1 = (bed.maxYMm - margin).coerceAtLeast(y0 + 1f)
        val usableW = x1 - x0
        val usableH = y1 - y0

        val baseFreqMin = 0.06 * freqScale // cycles/mm
        val baseFreqMax = 0.56 * freqScale // cycles/mm
        val worstOmega = baseFreqMax * 2.0 * PI
        val nyquistMinSamples = ceil((worstOmega * usableW) / MAX_PHASE_RAD_PER_SEGMENT).toInt().coerceAtLeast(16)
        val effectiveSamples = maxOf(minSamples, nyquistMinSamples).coerceAtMost(420)

        val points = ArrayList<Point2D>(rows * (effectiveSamples + 1))

        for (r in 0 until rows) {
            val v = if (rows == 1) 0.5f else 1f - r.toFloat() / (rows - 1).toFloat()
            val yBase = y0 + v * usableH
            val leftToRight = (r % 2) == 0
            var phase = 0.0
            val dx = usableW.toDouble() / effectiveSamples.toDouble()

            for (s in 0..effectiveSamples) {
                val u = if (leftToRight) {
                    s.toFloat() / effectiveSamples.toFloat()
                } else {
                    1f - s.toFloat() / effectiveSamples.toFloat()
                }
                val x = x0 + u * usableW
                val darkness = 1f - source.sampleBilinear(u, v)
                val amp = if (darkness < 0.05f) 0f else darkness * maxAmpMm
                val omega = (baseFreqMin + darkness * (baseFreqMax - baseFreqMin)) * 2.0 * PI
                if (s > 0) {
                    val dPhase = (omega * dx).coerceAtMost(MAX_PHASE_RAD_PER_SEGMENT)
                    phase += dPhase
                }
                val y = (yBase + amp * sin(phase)).toFloat().coerceIn(0f, bed.maxYMm)
                points.add(Point2D(x.coerceIn(0f, bed.maxXMm), y))
            }
        }

        return VectorDocument(
            name = "am_fm_squiggle_${rows}r",
            polylines = if (points.size >= 2) listOf(Polyline(points)) else emptyList(),
            bed = bed
        )
    }
}
