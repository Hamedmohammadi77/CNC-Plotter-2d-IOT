package com.plotter.engine

import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Flow-based Difference of Gaussians (FDoG) Contour vectorizer.
 * Pipeline:
 *  1. Downsample to working grid (80..180 px).
 *  2. Sobel gradients -> initial Edge Tangent Flow (ETF).
 *  3. Iterative ETF smoothing with sign alignment.
 *  4. Directional 1D smoothing along ETF + orthogonal Difference-of-Gaussians.
 *  5. Binary threshold + 8-connected contour tracing & chaining into clean Polylines.
 */
object FdogContourPlugin : ImageVectorPlugin {
    val resolutionParam = ParamSpec.IntRange("resolution", "Grid Resolution (px)", 120, 80, 180)
    val etfItersParam = ParamSpec.IntRange("etf_iters", "Flow Smooth Passes", 2, 1, 4)
    val thresholdParam = ParamSpec.FloatRange("threshold", "Edge Threshold", 0.08f, 0.02f, 0.25f, 0.01f)
    val rhoParam = ParamSpec.FloatRange("rho", "DoG Ratio (rho)", 0.985f, 0.90f, 0.999f, 0.005f)
    val minContourParam = ParamSpec.IntRange("min_pts", "Min Contour Length", 5, 2, 20)
    val marginParam = ParamSpec.FloatRange("margin_mm", "Inset Margin (mm)", 5f, 0f, 20f, 1f)
    val invertParam = ParamSpec.Toggle("invert", "Invert Tones", false)

    override val id: String = "art_fdog"
    override val displayName: String = "FDoG Contour"
    override val description: String = "Flow-guided comic contour lines traced along Edge Tangent Flow."
    override val category: PluginCategory = PluginCategory.IMAGE_CV
    override val parameters: List<ParamSpec> = listOf(
        resolutionParam,
        etfItersParam,
        thresholdParam,
        rhoParam,
        minContourParam,
        marginParam,
        invertParam
    )

    override fun generate(bed: BedBounds, params: ParamValues): VectorDocument =
        generate(bed, LuminanceImage.syntheticSample(120, 120), params)

    override fun generate(
        bed: BedBounds,
        image: LuminanceImage,
        params: ParamValues
    ): VectorDocument {
        val targetRes = params.int(resolutionParam).coerceIn(80, 180)
        val etfIters = params.int(etfItersParam).coerceIn(1, 4)
        val threshold = params.float(thresholdParam)
        val rho = params.float(rhoParam)
        val minPts = params.int(minContourParam).coerceAtLeast(2)
        val marginCap = (minOf(bed.maxXMm, bed.maxYMm) / 2f - 2f).coerceAtLeast(0f)
        val margin = params.float(marginParam).coerceIn(0f, marginCap)

        val src = (if (params.bool(invertParam)) image.inverted() else image).downsampledTo(targetRes)
        val w = src.width
        val h = src.height
        val size = w * h

        // Copy luminance row-major
        val lum = FloatArray(size) { i -> src.at(i % w, i / w) }

        // 1. Sobel gradients & initial ETF tangent (-gy, gx)
        var tx = FloatArray(size)
        var ty = FloatArray(size)
        val mag = FloatArray(size)
        var maxMag = 0.001f

        for (y in 1 until h - 1) {
            for (x in 1 until w - 1) {
                val tl = lum[(y - 1) * w + (x - 1)]
                val tc = lum[(y - 1) * w + x]
                val tr = lum[(y - 1) * w + (x + 1)]
                val ml = lum[y * w + (x - 1)]
                val mr = lum[y * w + (x + 1)]
                val bl = lum[(y + 1) * w + (x - 1)]
                val bc = lum[(y + 1) * w + x]
                val br = lum[(y + 1) * w + (x + 1)]
                val gx = (tr + 2f * mr + br) - (tl + 2f * ml + bl)
                val gy = (bl + 2f * bc + br) - (tl + 2f * tc + tr)
                val m = hypot(gx, gy)
                val idx = y * w + x
                mag[idx] = m
                if (m > maxMag) maxMag = m
                if (m > 1e-4f) {
                    tx[idx] = -gy / m
                    ty[idx] = gx / m
                } else {
                    tx[idx] = 1f
                    ty[idx] = 0f
                }
            }
        }
        // Normalize gradient magnitude
        for (i in 0 until size) mag[i] = (mag[i] / maxMag).coerceIn(0f, 1f)

        // 2. Smooth ETF field
        val radius = 2
        repeat(etfIters) {
            val ntx = FloatArray(size)
            val nty = FloatArray(size)
            for (y in 1 until h - 1) {
                for (x in 1 until w - 1) {
                    val idx = y * w + x
                    val curX = tx[idx]
                    val curY = ty[idx]
                    val curM = mag[idx]
                    var sumX = 0f
                    var sumY = 0f
                    for (dy in -radius..radius) {
                        val ny = (y + dy).coerceIn(0, h - 1)
                        for (dx in -radius..radius) {
                            val nx = (x + dx).coerceIn(0, w - 1)
                            val nIdx = ny * w + nx
                            val dot = curX * tx[nIdx] + curY * ty[nIdx]
                            val sign = if (dot >= 0f) 1f else -1f
                            val wm = (mag[nIdx] - curM + 1f) * 0.5f
                            val wd = kotlin.math.abs(dot)
                            val weight = wm * wd
                            sumX += tx[nIdx] * sign * weight
                            sumY += ty[nIdx] * sign * weight
                        }
                    }
                    val len = hypot(sumX, sumY)
                    if (len > 1e-4f) {
                        ntx[idx] = sumX / len
                        nty[idx] = sumY / len
                    } else {
                        ntx[idx] = curX
                        nty[idx] = curY
                    }
                }
            }
            tx = ntx
            ty = nty
        }

        // 3. Orthogonal Difference-of-Gaussians (gradient direction = (ty, -tx))
        val sigmaC = 1.0f
        val sigmaS = 2.6f
        val dog = FloatArray(size)
        val halfK = 6
        val wC = FloatArray(halfK * 2 + 1)
        val wS = FloatArray(halfK * 2 + 1)
        var sumC = 0f
        var sumS = 0f
        for (k in -halfK..halfK) {
            val vc = exp(-(k * k) / (2f * sigmaC * sigmaC))
            val vs = exp(-(k * k) / (2f * sigmaS * sigmaS))
            wC[k + halfK] = vc
            wS[k + halfK] = vs
            sumC += vc
            sumS += vs
        }
        for (i in wC.indices) {
            wC[i] /= sumC
            wS[i] /= sumS
        }

        for (y in 1 until h - 1) {
            for (x in 1 until w - 1) {
                val idx = y * w + x
                val gx = -ty[idx]
                val gy = tx[idx]
                var gc = 0f
                var gs = 0f
                for (k in -halfK..halfK) {
                    val sx = (x + gx * k).roundToInt().coerceIn(0, w - 1)
                    val sy = (y + gy * k).roundToInt().coerceIn(0, h - 1)
                    val v = lum[sy * w + sx]
                    gc += v * wC[k + halfK]
                    gs += v * wS[k + halfK]
                }
                dog[idx] = gc - rho * gs
            }
        }

        // 4. Flow-aligned smoothing of DoG response + thresholding
        val binary = BooleanArray(size)
        for (y in 1 until h - 1) {
            for (x in 1 until w - 1) {
                val idx = y * w + x
                val fx = tx[idx]
                val fy = ty[idx]
                var acc = dog[idx] * 2f
                for (step in -2..2) {
                    if (step == 0) continue
                    val sx = (x + fx * step).roundToInt().coerceIn(0, w - 1)
                    val sy = (y + fy * step).roundToInt().coerceIn(0, h - 1)
                    acc += dog[sy * w + sx]
                }
                val resp = acc / 6f
                // Dark lines correspond to negative DoG valleys
                binary[idx] = (-resp) > threshold * 0.18f && mag[idx] > 0.05f
            }
        }

        // 5. Simple contour thinning (keep pixels that aren't dense interior blocks)
        val edge = BooleanArray(size)
        for (y in 1 until h - 1) {
            for (x in 1 until w - 1) {
                val idx = y * w + x
                if (!binary[idx]) continue
                val nCount = (if (binary[idx - 1]) 1 else 0) +
                    (if (binary[idx + 1]) 1 else 0) +
                    (if (binary[idx - w]) 1 else 0) +
                    (if (binary[idx + w]) 1 else 0)
                if (nCount < 4) edge[idx] = true
            }
        }

        // 6. Trace & chain 8-connected edge pixels into clean polylines
        val visited = BooleanArray(size)
        val x0 = margin
        val y0 = margin
        val usableW = (bed.maxXMm - margin * 2f).coerceAtLeast(1f)
        val usableH = (bed.maxYMm - margin * 2f).coerceAtLeast(1f)
        val sxScale = usableW / (w - 1).coerceAtLeast(1).toFloat()
        val syScale = usableH / (h - 1).coerceAtLeast(1).toFloat()

        val dx8 = intArrayOf(1, 1, 0, -1, -1, -1, 0, 1)
        val dy8 = intArrayOf(0, 1, 1, 1, 0, -1, -1, -1)

        val polylines = ArrayList<Polyline>()

        for (y in 1 until h - 1) {
            for (x in 1 until w - 1) {
                val startIdx = y * w + x
                if (!edge[startIdx] || visited[startIdx]) continue

                val chain = ArrayList<Point2D>()
                var cx = x
                var cy = y
                var prevDir = 0

                while (true) {
                    val idx = cy * w + cx
                    visited[idx] = true
                    chain.add(
                        Point2D(
                            xMm = (x0 + cx * sxScale).coerceIn(0f, bed.maxXMm),
                            yMm = (y0 + (h - 1 - cy) * syScale).coerceIn(0f, bed.maxYMm)
                        )
                    )
                    if (chain.size > 400) break

                    // Prefer continuing smoothly in previous direction
                    var nextX = -1
                    var nextY = -1
                    var bestDir = 0
                    var bestAlign = -10

                    for (k in 0..7) {
                        val nx = cx + dx8[k]
                        val ny = cy + dy8[k]
                        if (nx !in 1 until w - 1 || ny !in 1 until h - 1) continue
                        val nIdx = ny * w + nx
                        if (!edge[nIdx] || visited[nIdx]) continue
                        val diff = kotlin.math.abs(k - prevDir)
                        val wrap = minOf(diff, 8 - diff)
                        val align = -wrap
                        if (align > bestAlign) {
                            bestAlign = align
                            nextX = nx
                            nextY = ny
                            bestDir = k
                        }
                    }

                    if (nextX == -1) break
                    cx = nextX
                    cy = nextY
                    prevDir = bestDir
                }

                if (chain.size >= minPts) {
                    polylines.add(Polyline(RdpSimplifyFilter.simplify(chain, 0.22f)))
                }
            }
        }

        return VectorDocument(
            name = "fdog_contour_${polylines.size}s",
            polylines = polylines,
            bed = bed
        )
    }
}
