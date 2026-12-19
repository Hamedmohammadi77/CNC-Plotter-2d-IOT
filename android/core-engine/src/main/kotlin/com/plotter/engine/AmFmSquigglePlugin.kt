package com.plotter.engine

import kotlin.math.PI
import kotlin.math.sin

object AmFmSquigglePlugin : ImageVectorPlugin {
    val rowsParam = ParamSpec.IntRange("rows", "Scanlines", 26, 10, 60)
    val amplitudeParam = ParamSpec.FloatRange("amp_max_mm", "Max Amplitude (mm)", 1.6f, 0.3f, 3.5f, 0.1f)
    val frequencyParam = ParamSpec.FloatRange("freq_max", "Frequency Scale", 1.15f, 0.3f, 2.5f, 0.05f)
    val samplesPerRowParam = ParamSpec.IntRange("samples_row", "Samples / Line", 44, 16, 96)
    val marginParam = ParamSpec.FloatRange("margin_mm", "Inset Margin (mm)", 5f, 0f, 20f, 1f)
    val invertParam = ParamSpec.Toggle("invert", "Invert Tones", false)

    override val id: String = "art_squiggle"
    override val displayName: String = "AM/FM Squiggle"
    override val description: String = "Single-stroke boustrophedon wave modulated by image darkness."
    override val category: PluginCategory = PluginCategory.IMAGE_CV
    override val parameters: List<ParamSpec> = listOf(
        rowsParam,
        amplitudeParam,
        frequencyParam,
        samplesPerRowParam,
        marginParam,
        invertParam
    )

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
        val samples = params.int(samplesPerRowParam)
        val marginCap = (minOf(bed.maxXMm, bed.maxYMm) / 2f - 2f).coerceAtLeast(0f)
        val margin = params.float(marginParam).coerceIn(0f, marginCap)
        val source = if (params.bool(invertParam)) image.inverted() else image

        val x0 = margin
        val x1 = (bed.maxXMm - margin).coerceAtLeast(x0 + 1f)
        val y0 = margin
        val y1 = (bed.maxYMm - margin).coerceAtLeast(y0 + 1f)
        val usableW = x1 - x0
        val usableH = y1 - y0
        val points = ArrayList<Point2D>(rows * (samples + 1))

        val baseFreqMin = 0.08 * freqScale
        val baseFreqMax = 0.62 * freqScale

        for (r in 0 until rows) {
            val v = if (rows == 1) 0.5f else 1f - r.toFloat() / (rows - 1).toFloat()
            val yBase = y0 + v * usableH
            val leftToRight = (r % 2) == 0
            var phase = 0.0
            val dx = usableW / samples.toDouble()

            for (s in 0..samples) {
                val u = if (leftToRight) {
                    s.toFloat() / samples.toFloat()
                } else {
                    1f - s.toFloat() / samples.toFloat()
                }
                val x = x0 + u * usableW
                val darkness = 1f - source.sampleBilinear(u, v)
                val amp = if (darkness < 0.05f) 0f else darkness * maxAmpMm
                val omega = (baseFreqMin + darkness * (baseFreqMax - baseFreqMin)) * 2.0 * PI
                if (s > 0) {
                    phase += omega * dx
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