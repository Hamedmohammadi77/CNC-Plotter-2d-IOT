package com.plotter.engine

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

class LuminanceImage(
    val width: Int,
    val height: Int,
    private val pixels: FloatArray
) {
    init {
        require(width > 0 && height > 0)
        require(pixels.size == width * height)
    }

    fun at(x: Int, y: Int): Float {
        val cx = x.coerceIn(0, width - 1)
        val cy = y.coerceIn(0, height - 1)
        return pixels[cy * width + cx]
    }

    fun sampleBilinear(u: Float, vBottomUp: Float): Float {
        val cu = u.coerceIn(0f, 1f)
        val cv = (1f - vBottomUp.coerceIn(0f, 1f))
        val fx = cu * (width - 1)
        val fy = cv * (height - 1)
        val x0 = fx.toInt().coerceIn(0, width - 1)
        val y0 = fy.toInt().coerceIn(0, height - 1)
        val x1 = (x0 + 1).coerceAtMost(width - 1)
        val y1 = (y0 + 1).coerceAtMost(height - 1)
        val tx = fx - x0
        val ty = fy - y0
        val top = at(x0, y0) * (1f - tx) + at(x1, y0) * tx
        val bottom = at(x0, y1) * (1f - tx) + at(x1, y1) * tx
        return (top * (1f - ty) + bottom * ty).coerceIn(0f, 1f)
    }

    fun inverted(): LuminanceImage =
        LuminanceImage(width, height, FloatArray(pixels.size) { 1f - pixels[it] })

    fun autoContrast(): LuminanceImage {
        var minV = 1f
        var maxV = 0f
        for (v in pixels) {
            if (v < minV) minV = v
            if (v > maxV) maxV = v
        }
        val span = maxV - minV
        if (span < 0.05f) return this
        return LuminanceImage(
            width,
            height,
            FloatArray(pixels.size) { ((pixels[it] - minV) / span).coerceIn(0f, 1f) }
        )
    }

    fun downsampledTo(maxDim: Int): LuminanceImage {
        val safeMax = maxDim.coerceAtLeast(8)
        if (width <= safeMax && height <= safeMax) return this
        val scale = safeMax.toFloat() / maxOf(width, height).toFloat()
        val nw = (width * scale).roundToInt().coerceAtLeast(1)
        val nh = (height * scale).roundToInt().coerceAtLeast(1)
        val out = FloatArray(nw * nh)
        for (y in 0 until nh) {
            val vBottomUp = 1f - (if (nh == 1) 0f else y.toFloat() / (nh - 1).toFloat())
            for (x in 0 until nw) {
                val u = if (nw == 1) 0f else x.toFloat() / (nw - 1).toFloat()
                out[y * nw + x] = sampleBilinear(u, vBottomUp)
            }
        }
        return LuminanceImage(nw, nh, out)
    }

    fun toGrayscaleBytes(): ByteArray {
        val buf = java.nio.ByteBuffer.allocate(8 + pixels.size).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        buf.putInt(width)
        buf.putInt(height)
        for (v in pixels) {
            buf.put((v.coerceIn(0f, 1f) * 255f).roundToInt().coerceIn(0, 255).toByte())
        }
        return buf.array()
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is LuminanceImage) return false
        return width == other.width && height == other.height && pixels.contentEquals(other.pixels)
    }

    override fun hashCode(): Int {
        var result = width
        result = 31 * result + height
        result = 31 * result + pixels.contentHashCode()
        return result
    }

    companion object {
        fun fromGrayscaleBytes(bytes: ByteArray): LuminanceImage? {
            if (bytes.size < 8) return null
            val buf = java.nio.ByteBuffer.wrap(bytes).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            val w = buf.int
            val h = buf.int
            if (w !in 1..2048 || h !in 1..2048) return null
            val expected = 8L + w.toLong() * h.toLong()
            if (expected != bytes.size.toLong()) return null
            val out = FloatArray(w * h) { (buf.get().toInt() and 0xFF) / 255f }
            return LuminanceImage(w, h, out)
        }

        fun fromArgbPixels(width: Int, height: Int, argb: IntArray): LuminanceImage {
            require(argb.size == width * height)
            val lum = FloatArray(argb.size) { i ->
                val p = argb[i]
                val r = (p ushr 16) and 0xFF
                val g = (p ushr 8) and 0xFF
                val b = p and 0xFF
                ((0.299f * r + 0.587f * g + 0.114f * b) / 255f).coerceIn(0f, 1f)
            }
            return LuminanceImage(width, height, lum)
        }

        fun syntheticSample(width: Int = 96, height: Int = 96): LuminanceImage {
            val out = FloatArray(width * height)
            for (y in 0 until height) {
                val ny = (y.toFloat() / (height - 1).coerceAtLeast(1)) * 2f - 1f
                for (x in 0 until width) {
                    val nx = (x.toFloat() / (width - 1).coerceAtLeast(1)) * 2f - 1f
                    val dist = hypot(nx * 1.15f, ny + 0.08f)
                    val head = exp(-dist * dist * 4.2f)
                    val shoulderDist = hypot(nx * 0.65f, ny - 0.85f)
                    val shoulders = exp(-shoulderDist * shoulderDist * 5.0f) * 0.85f
                    val halo = 0.22f * (0.5f + 0.5f * cos(dist * 3.5f * PI.toFloat())) * exp(-dist * 1.4f)
                    val eyeL = exp(-((nx + 0.2f) * (nx + 0.2f) + (ny + 0.05f) * (ny + 0.05f)) * 90f)
                    val eyeR = exp(-((nx - 0.2f) * (nx - 0.2f) + (ny + 0.05f) * (ny + 0.05f)) * 90f)
                    val wave = 0.08f * sin(nx * 7f) * cos(ny * 5f)
                    val darkness = (head * 0.58f + shoulders + halo + eyeL * 0.7f + eyeR * 0.7f + wave).coerceIn(0f, 1f)
                    out[y * width + x] = 1f - darkness
                }
            }
            return LuminanceImage(width, height, out)
        }
    }
}

interface ImageVectorPlugin : VectorGeneratorPlugin {
    fun generate(bed: BedBounds, image: LuminanceImage, params: ParamValues = ParamValues()): VectorDocument
    fun generate(
        bed: BedBounds,
        image: LuminanceImage,
        params: ParamValues,
        isCancelled: () -> Boolean
    ): VectorDocument = if (isCancelled()) VectorDocument("${id}_cancelled", emptyList(), bed) else generate(bed, image, params)
}