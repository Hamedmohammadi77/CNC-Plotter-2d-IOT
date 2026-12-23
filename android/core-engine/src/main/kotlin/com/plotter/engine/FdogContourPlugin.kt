package com.plotter.engine

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.roundToInt

object FdogContourPlugin : ImageVectorPlugin {
    val resolutionParam = ParamSpec.IntRange("resolution", "Grid Resolution (px)", 240, 64, 1080)
    val etfItersParam = ParamSpec.IntRange("etf_iters", "Flow Smooth Passes", 2, 1, 4)
    val thresholdParam = ParamSpec.FloatRange("threshold", "Edge Threshold", 0.08f, 0.02f, 0.25f, 0.01f)
    val rhoParam = ParamSpec.FloatRange("rho", "DoG Ratio (rho)", 0.985f, 0.90f, 0.999f, 0.005f)
    val minContourParam = ParamSpec.IntRange("min_pts", "Min Contour Length", 5, 2, 20)
    val marginParam = ParamSpec.FloatRange("margin_mm", "Inset Margin (mm)", 5f, 0f, 20f, 1f)
    val invertParam = ParamSpec.Toggle("invert", "Invert Tones", false)

    override val id = "art_fdog"
    override val displayName = "FDoG Contour"
    override val description = "Flow-guided comic contour lines traced along Edge Tangent Flow."
    override val category = PluginCategory.IMAGE_CV
    override val parameters = listOf(resolutionParam, etfItersParam, thresholdParam, rhoParam, minContourParam, marginParam, invertParam)

    override fun generate(bed: BedBounds, params: ParamValues): VectorDocument =
        generate(bed, LuminanceImage.syntheticSample(120, 120), params)

    override fun generate(bed: BedBounds, image: LuminanceImage, params: ParamValues): VectorDocument =
        generate(bed, image, params) { false }

    override fun generate(
        bed: BedBounds,
        image: LuminanceImage,
        params: ParamValues,
        isCancelled: () -> Boolean
    ): VectorDocument {
        if (isCancelled()) return VectorDocument("fdog_cancelled", emptyList(), bed)
        val targetRes = params.int(resolutionParam).coerceIn(64, 640)
        val etfIters = params.int(etfItersParam).coerceIn(1, 4)
        val threshold = params.float(thresholdParam)
        val rho = params.float(rhoParam)
        val minPts = params.int(minContourParam).coerceAtLeast(2)
        val margin = params.float(marginParam).coerceIn(0f, (minOf(bed.maxXMm, bed.maxYMm) / 2f - 2f).coerceAtLeast(0f))
        val src = (if (params.bool(invertParam)) image.inverted() else image).downsampledTo(targetRes)
        val w = src.width
        val h = src.height
        val size = w * h
        val lum = FloatArray(size) { i -> src.at(i % w, i / w) }
        var tx = FloatArray(size)
        var ty = FloatArray(size)
        val mag = FloatArray(size)
        var maxMag = 0.001f

        for (y in 1 until h - 1) {
            val rPrev = (y - 1) * w
            val rCur = y * w
            val rNext = (y + 1) * w
            for (x in 1 until w - 1) {
                val tl = lum[rPrev + x - 1]; val tc = lum[rPrev + x]; val tr = lum[rPrev + x + 1]
                val ml = lum[rCur + x - 1]; val mr = lum[rCur + x + 1]
                val bl = lum[rNext + x - 1]; val bc = lum[rNext + x]; val br = lum[rNext + x + 1]
                val gx = (tr + 2f * mr + br) - (tl + 2f * ml + bl)
                val gy = (bl + 2f * bc + br) - (tl + 2f * tc + tr)
                val m = hypot(gx, gy)
                val idx = rCur + x
                mag[idx] = m
                if (m > maxMag) maxMag = m
                if (m > 1e-4f) { tx[idx] = -gy / m; ty[idx] = gx / m } else { tx[idx] = 1f; ty[idx] = 0f }
            }
        }
        for (i in 0 until size) mag[i] = (mag[i] / maxMag).coerceIn(0f, 1f)

        var ntx = FloatArray(size)
        var nty = FloatArray(size)
        repeat(etfIters) {
            for (y in 1 until h - 1) {
                if (isCancelled()) return VectorDocument("fdog_cancelled", emptyList(), bed)
                for (x in 1 until w - 1) {
                    val idx = y * w + x
                    val curX = tx[idx]
                    val curY = ty[idx]
                    val curM = mag[idx]
                    var sx = 0f
                    var sy = 0f
                    for (dy in -1..1) {
                        val row = (y + dy) * w
                        for (dx in -1..1) {
                            val nIdx = row + x + dx
                            val nX = tx[nIdx]
                            val nY = ty[nIdx]
                            val dot = curX * nX + curY * nY
                            val wt = ((mag[nIdx] - curM + 1f) * 0.5f) * abs(dot)
                            if (dot >= 0f) { sx += nX * wt; sy += nY * wt } else { sx -= nX * wt; sy -= nY * wt }
                        }
                    }
                    val len = hypot(sx, sy)
                    if (len > 1e-4f) { ntx[idx] = sx / len; nty[idx] = sy / len } else { ntx[idx] = curX; nty[idx] = curY }
                }
            }
            val tmpX = tx; tx = ntx; ntx = tmpX
            val tmpY = ty; ty = nty; nty = tmpY
        }

        val halfK = 6
        val wC = FloatArray(13)
        val wS = FloatArray(13)
        var sC = 0f
        var sS = 0f
        for (k in -halfK..halfK) {
            val vc = exp(-(k * k) / 2.0f)
            val vs = exp(-(k * k) / (2f * 2.6f * 2.6f))
            wC[k + halfK] = vc; wS[k + halfK] = vs
            sC += vc; sS += vs
        }
        for (i in 0..12) { wC[i] /= sC; wS[i] /= sS }

        val dog = ntx
        for (y in 1 until h - 1) {
            if (isCancelled()) return VectorDocument("fdog_cancelled", emptyList(), bed)
            for (x in 1 until w - 1) {
                val idx = y * w + x
                val gx = -ty[idx]
                val gy = tx[idx]
                var gc = 0f
                var gs = 0f
                for (k in -halfK..halfK) {
                    val sy = (y + gy * k).roundToInt().coerceIn(0, h - 1)
                    val sx = (x + gx * k).roundToInt().coerceIn(0, w - 1)
                    val v = lum[sy * w + sx]
                    gc += v * wC[k + halfK]
                    gs += v * wS[k + halfK]
                }
                dog[idx] = gc - rho * gs
            }
        }

        val flags = ByteArray(size)
        val bitBinary = 1
        val bitEdge = 2
        val bitVisited = 4
        val edgeThresh = threshold * 0.18f

        for (y in 1 until h - 1) {
            for (x in 1 until w - 1) {
                val idx = y * w + x
                if (mag[idx] <= 0.05f) continue
                var acc = dog[idx] * 2f
                val ttx = tx[idx]
                val tty = ty[idx]
                for (step in -2..2) {
                    if (step == 0) continue
                    val sy = (y + tty * step).roundToInt().coerceIn(0, h - 1)
                    val sx = (x + ttx * step).roundToInt().coerceIn(0, w - 1)
                    acc += dog[sy * w + sx]
                }
                if (-(acc / 6f) > edgeThresh) flags[idx] = bitBinary.toByte()
            }
        }

        for (y in 1 until h - 1) {
            for (x in 1 until w - 1) {
                val idx = y * w + x
                if ((flags[idx].toInt() and bitBinary) == 0) continue
                val neighbors = (flags[idx - 1].toInt() and bitBinary) +
                    (flags[idx + 1].toInt() and bitBinary) +
                    (flags[idx - w].toInt() and bitBinary) +
                    (flags[idx + w].toInt() and bitBinary)
                if (neighbors < 4) flags[idx] = (flags[idx].toInt() or bitEdge).toByte()
            }
        }

        val usableW = (bed.maxXMm - margin * 2f).coerceAtLeast(1f)
        val usableH = (bed.maxYMm - margin * 2f).coerceAtLeast(1f)
        val sxS = usableW / (w - 1).coerceAtLeast(1)
        val syS = usableH / (h - 1).coerceAtLeast(1)
        val dx8 = intArrayOf(1, 1, 0, -1, -1, -1, 0, 1)
        val dy8 = intArrayOf(0, 1, 1, 1, 0, -1, -1, -1)
        val polylines = ArrayList<Polyline>()
        val maxChain = maxOf(400, maxOf(w, h) * 2)

        for (y in 1 until h - 1) {
            if (isCancelled()) return VectorDocument("fdog_cancelled", emptyList(), bed)
            for (x in 1 until w - 1) {
                val st = y * w + x
                val f0 = flags[st].toInt()
                if ((f0 and bitEdge) == 0 || (f0 and bitVisited) != 0) continue
                val chain = ArrayList<Point2D>()
                var cx = x
                var cy = y
                var prevDir = 0
                while (true) {
                    val curIdx = cy * w + cx
                    flags[curIdx] = (flags[curIdx].toInt() or bitVisited).toByte()
                    chain.add(Point2D((margin + cx * sxS).coerceIn(0f, bed.maxXMm), (margin + (h - 1 - cy) * syS).coerceIn(0f, bed.maxYMm)))
                    if (chain.size > maxChain) break
                    var nxB = -1
                    var nyB = -1
                    var bd = 0
                    var ba = -10
                    for (k in 0..7) {
                        val nx = cx + dx8[k]
                        val ny = cy + dy8[k]
                        if (nx !in 1 until w - 1 || ny !in 1 until h - 1) continue
                        val nf = flags[ny * w + nx].toInt()
                        if ((nf and bitEdge) == 0 || (nf and bitVisited) != 0) continue
                        val align = -minOf(abs(k - prevDir), 8 - abs(k - prevDir))
                        if (align > ba) { ba = align; nxB = nx; nyB = ny; bd = k }
                    }
                    if (nxB == -1) break
                    cx = nxB; cy = nyB; prevDir = bd
                }
                if (chain.size >= minPts) polylines.add(Polyline(RdpSimplifyFilter.simplify(chain, 0.22f)))
            }
        }
        return VectorDocument("fdog_contour_${polylines.size}s", polylines, bed)
    }
}