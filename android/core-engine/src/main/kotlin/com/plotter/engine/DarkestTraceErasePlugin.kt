package com.plotter.engine

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

object DarkestTraceErasePlugin : ImageVectorPlugin {
    val strokesParam = ParamSpec.IntRange("strokes", "Max Strokes", 360, 80, 900)
    val lengthParam = ParamSpec.FloatRange("length_mm", "Stroke Length (mm)", 5.5f, 2.0f, 12.0f, 0.5f)
    val attenuationParam = ParamSpec.FloatRange("atten", "Erase Factor", 0.34f, 0.10f, 0.65f, 0.02f)
    val marginParam = ParamSpec.FloatRange("margin_mm", "Inset Margin (mm)", 5f, 0f, 20f, 1f)
    val invertParam = ParamSpec.Toggle("invert", "Invert Tones", false)
    override val id = "p4_darkest"; override val displayName = "Darkest Sketch"
    override val description = "Greedy graphite-style darkest-stroke sketch with attenuation."
    override val category = PluginCategory.IMAGE_CV
    override val parameters = listOf(strokesParam, lengthParam, attenuationParam, marginParam, invertParam)
    override fun generate(bed: BedBounds, params: ParamValues): VectorDocument = generate(bed, LuminanceImage.syntheticSample(64, 64), params)
    override fun generate(bed: BedBounds, image: LuminanceImage, params: ParamValues): VectorDocument =
        generate(bed, image, params) { false }

    override fun generate(
        bed: BedBounds,
        image: LuminanceImage,
        params: ParamValues,
        isCancelled: () -> Boolean
    ): VectorDocument {
        if (isCancelled()) return VectorDocument("darkest_cancelled", emptyList(), bed)
        val totalStrokes = params.int(strokesParam); val strokeLenMm = params.float(lengthParam); val lighten = params.float(attenuationParam)
        val margin = params.float(marginParam).coerceIn(0f, (minOf(bed.maxXMm, bed.maxYMm) / 2f - 2f).coerceAtLeast(0f))
        val src = (if (params.bool(invertParam)) image.inverted() else image).downsampledTo(1080)
        val w = src.width; val h = src.height; val lum = FloatArray(w * h) { i -> src.at(i % w, i / w) }
        val rowMin = FloatArray(h); val rowMinX = IntArray(h)
        fun recomputeRow(y: Int) {
            val base = y * w; var best = 2f; var bx = 0
            for (x in 0 until w) { val v = lum[base + x]; if (v < best) { best = v; bx = x } }
            rowMin[y] = best; rowMinX[y] = bx
        }
        for (y in 0 until h) recomputeRow(y)
        val usableW = (bed.maxXMm - margin * 2f).coerceAtLeast(1f); val usableH = (bed.maxYMm - margin * 2f).coerceAtLeast(1f)
        val lines = ArrayList<Polyline>(totalStrokes); val brushR = (maxOf(w, h) / 64).coerceIn(1, 10)
        for (step in 0 until totalStrokes) {
            if ((step and 15) == 0 && isCancelled()) return VectorDocument("darkest_cancelled", emptyList(), bed)
            var minLum = 1f; var tx = 0; var ty = 0
            for (y in 0 until h) if (rowMin[y] < minLum) { minLum = rowMin[y]; ty = y; tx = rowMinX[y] }
            if (minLum > 0.84f) break
            val gx = lum[ty * w + (tx + 1).coerceAtMost(w - 1)] - lum[ty * w + (tx - 1).coerceAtLeast(0)]
            val gy = lum[(ty + 1).coerceAtMost(h - 1) * w + tx] - lum[(ty - 1).coerceAtLeast(0) * w + tx]
            val angle = atan2(gy.toDouble(), gx.toDouble()) + PI / 2.0
            val cx = margin + (tx.toFloat() / (w - 1).coerceAtLeast(1)) * usableW
            val cy = margin + (1f - ty.toFloat() / (h - 1).coerceAtLeast(1)) * usableH
            val half = strokeLenMm * 0.5f; val dx = (cos(angle) * half).toFloat(); val dy = -(sin(angle) * half).toFloat()
            lines.add(Polyline(listOf(Point2D((cx - dx).coerceIn(0f, bed.maxXMm), (cy - dy).coerceIn(0f, bed.maxYMm)), Point2D((cx + dx).coerceIn(0f, bed.maxXMm), (cy + dy).coerceIn(0f, bed.maxYMm)))))
            val halfGrid = (half / usableW * w).coerceAtLeast(1.5f); val gxD = cos(angle).toFloat(); val gyD = sin(angle).toFloat()
            var dMinY = h; var dMaxY = -1
            for (s in -5..5) {
                val t = s / 5f; val ix = (tx + gxD * halfGrid * t).toInt().coerceIn(0, w - 1); val iy = (ty + gyD * halfGrid * t).toInt().coerceIn(0, h - 1)
                for (oy in -brushR..brushR) {
                    val ny = (iy + oy).coerceIn(0, h - 1); if (ny < dMinY) dMinY = ny; if (ny > dMaxY) dMaxY = ny
                    for (ox in -brushR..brushR) {
                        val idx = ny * w + (ix + ox).coerceIn(0, w - 1)
                        lum[idx] = (lum[idx] + lighten * (if (ox == 0 && oy == 0) 1f else 0.55f)).coerceAtMost(1f)
                    }
                }
            }
            for (ry in dMinY..dMaxY) recomputeRow(ry)
        }
        return VectorDocument("darkest_sketch_${lines.size}s", lines, bed)
    }
}