package com.plotter.engine

import java.util.PriorityQueue
import kotlin.math.hypot
import kotlin.math.sqrt

/**
 * Fast Marching Method (FMM) Topographic Contour engine.
 * Solves Eikonal travel-time field ||grad T|| = 1 / F(x, y) from center seed
 * using a min-heap priority queue, then extracts smooth isolines via Marching Squares.
 */
object FmmContourPlugin : ImageVectorPlugin {
    val levelsParam = ParamSpec.IntRange("levels", "Contour Levels", 18, 6, 36)
    val resolutionParam = ParamSpec.IntRange("res", "Grid Size (px)", 72, 40, 108)
    val contrastParam = ParamSpec.FloatRange("contrast", "Tone Weight", 2.2f, 0.5f, 4.0f, 0.1f)
    val marginParam = ParamSpec.FloatRange("margin_mm", "Inset Margin (mm)", 5f, 0f, 20f, 1f)
    val invertParam = ParamSpec.Toggle("invert", "Invert Tones", false)

    override val id: String = "p4_fmm"
    override val displayName: String = "FMM Topo"
    override val description: String = "Fast Marching Eikonal fingerprint elevation contours."
    override val category: PluginCategory = PluginCategory.IMAGE_CV
    override val parameters: List<ParamSpec> = listOf(
        levelsParam, resolutionParam, contrastParam, marginParam, invertParam
    )

    private data class HeapNode(val idx: Int, val t: Float) : Comparable<HeapNode> {
        override fun compareTo(other: HeapNode): Int = t.compareTo(other.t)
    }

    override fun generate(bed: BedBounds, params: ParamValues): VectorDocument =
        generate(bed, LuminanceImage.syntheticSample(80, 80), params)

    override fun generate(bed: BedBounds, image: LuminanceImage, params: ParamValues): VectorDocument {
        val levels = params.int(levelsParam)
        val res = params.int(resolutionParam).coerceIn(32, 112)
        val weight = params.float(contrastParam)
        val marginCap = (minOf(bed.maxXMm, bed.maxYMm) / 2f - 2f).coerceAtLeast(0f)
        val margin = params.float(marginParam).coerceIn(0f, marginCap)

        val src = (if (params.bool(invertParam)) image.inverted() else image).downsampledTo(res)
        val w = src.width
        val h = src.height
        val n = w * h

        // Speed F: brighter = faster wave, darker = slower (tighter contour lines)
        val invSpeed = FloatArray(n) { i ->
            val lum = src.at(i % w, i / w).coerceIn(0.05f, 1f)
            1f + (1f - lum) * weight * 3.5f
        }

        val travel = FloatArray(n) { Float.POSITIVE_INFINITY }
        val frozen = BooleanArray(n)
        val pq = PriorityQueue<HeapNode>(n / 2 + 8)

        val sx = w / 2
        val sy = h / 2
        val seedIdx = sy * w + sx
        travel[seedIdx] = 0f
        pq.add(HeapNode(seedIdx, 0f))

        val dirs = intArrayOf(1, 0, -1, 0, 0, 1, 0, -1)

        while (pq.isNotEmpty()) {
            val node = pq.poll() ?: break
            val idx = node.idx
            if (frozen[idx]) continue
            frozen[idx] = true
            val x = idx % w
            val y = idx / w

            for (d in 0..3) {
                val nx = x + dirs[d * 2]
                val ny = y + dirs[d * 2 + 1]
                if (nx !in 0 until w || ny !in 0 until h) continue
                val nIdx = ny * w + nx
                if (frozen[nIdx]) continue

                val txMin = minOf(
                    if (nx > 0) travel[nIdx - 1] else Float.POSITIVE_INFINITY,
                    if (nx < w - 1) travel[nIdx + 1] else Float.POSITIVE_INFINITY
                )
                val tyMin = minOf(
                    if (ny > 0) travel[nIdx - w] else Float.POSITIVE_INFINITY,
                    if (ny < h - 1) travel[nIdx + w] else Float.POSITIVE_INFINITY
                )
                val slow = invSpeed[nIdx]
                val newT = solveEikonal(txMin, tyMin, slow)
                if (newT < travel[nIdx]) {
                    travel[nIdx] = newT
                    pq.add(HeapNode(nIdx, newT))
                }
            }
        }

        var maxT = 0.001f
        for (v in travel) if (v.isFinite() && v > maxT) maxT = v

        val x0 = margin
        val y0 = margin
        val usableW = (bed.maxXMm - margin * 2f).coerceAtLeast(1f)
        val usableH = (bed.maxYMm - margin * 2f).coerceAtLeast(1f)
        val scaleX = usableW / (w - 1).coerceAtLeast(1)
        val scaleY = usableH / (h - 1).coerceAtLeast(1)

        fun toBed(gx: Float, gy: Float): Point2D = Point2D(
            xMm = (x0 + gx * scaleX).coerceIn(0f, bed.maxXMm),
            yMm = (y0 + (h - 1 - gy) * scaleY).coerceIn(0f, bed.maxYMm)
        )

        val outPolylines = ArrayList<Polyline>()
        for (lvl in 1..levels) {
            val iso = maxT * (lvl.toFloat() / (levels + 1).toFloat())
            val segs = ArrayList<Pair<Point2D, Point2D>>()

            for (y in 0 until h - 1) {
                for (x in 0 until w - 1) {
                    val v0 = travel[y * w + x]
                    val v1 = travel[y * w + x + 1]
                    val v2 = travel[(y + 1) * w + x + 1]
                    val v3 = travel[(y + 1) * w + x]
                    val mask = (if (v0 >= iso) 1 else 0) or
                        (if (v1 >= iso) 2 else 0) or
                        (if (v2 >= iso) 4 else 0) or
                        (if (v3 >= iso) 8 else 0)
                    if (mask == 0 || mask == 15) continue

                    fun interp(a: Float, b: Float): Float {
                        val denom = b - a
                        return if (kotlin.math.abs(denom) < 1e-6f) 0.5f else ((iso - a) / denom).coerceIn(0f, 1f)
                    }

                    val top = toBed(x + interp(v0, v1), y.toFloat())
                    val right = toBed((x + 1).toFloat(), y + interp(v1, v2))
                    val bottom = toBed(x + interp(v3, v2), (y + 1).toFloat())
                    val left = toBed(x.toFloat(), y + interp(v0, v3))

                    when (mask) {
                        1, 14 -> segs.add(left to top)
                        2, 13 -> segs.add(top to right)
                        3, 12 -> segs.add(left to right)
                        4, 11 -> segs.add(right to bottom)
                        5 -> { segs.add(left to top); segs.add(right to bottom) }
                        6, 9 -> segs.add(top to bottom)
                        7, 8 -> segs.add(left to bottom)
                        10 -> { segs.add(top to right); segs.add(left to bottom) }
                    }
                }
            }
            outPolylines.addAll(chainSegments(segs))
        }

        return VectorDocument("fmm_topo_${levels}l", outPolylines, bed)
    }

    private fun solveEikonal(a: Float, b: Float, f: Float): Float {
        val lo = minOf(a, b)
        val hi = maxOf(a, b)
        if (!hi.isFinite() || (hi - lo) >= f) return lo + f
        val sum = a + b
        val disc = 2f * f * f - (a - b) * (a - b)
        return if (disc >= 0f) (sum + sqrt(disc)) * 0.5f else lo + f
    }

    private fun chainSegments(segs: List<Pair<Point2D, Point2D>>): List<Polyline> {
        if (segs.isEmpty()) return emptyList()
        val used = BooleanArray(segs.size)
        val chains = ArrayList<Polyline>()
        val tol = 0.25f

        for (i in segs.indices) {
            if (used[i]) continue
            used[i] = true
            val pts = ArrayDeque<Point2D>()
            pts.addLast(segs[i].first)
            pts.addLast(segs[i].second)

            var grew = true
            while (grew) {
                grew = false
                val tail = pts.last()
                val head = pts.first()
                for (j in segs.indices) {
                    if (used[j]) continue
                    val (a, b) = segs[j]
                    when {
                        hypot(a.xMm - tail.xMm, a.yMm - tail.yMm) < tol -> {
                            used[j] = true; pts.addLast(b); grew = true; break
                        }
                        hypot(b.xMm - tail.xMm, b.yMm - tail.yMm) < tol -> {
                            used[j] = true; pts.addLast(a); grew = true; break
                        }
                        hypot(b.xMm - head.xMm, b.yMm - head.yMm) < tol -> {
                            used[j] = true; pts.addFirst(a); grew = true; break
                        }
                        hypot(a.xMm - head.xMm, a.yMm - head.yMm) < tol -> {
                            used[j] = true; pts.addFirst(b); grew = true; break
                        }
                    }
                }
            }
            if (pts.size >= 4) {
                chains.add(Polyline(RdpSimplifyFilter.simplify(pts.toList(), 0.20f)))
            }
        }
        return chains
    }
}
