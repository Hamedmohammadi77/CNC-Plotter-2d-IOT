package com.plotter.engine

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.sqrt

object FmmContourPlugin : ImageVectorPlugin {
    val levelsParam = ParamSpec.IntRange("levels", "Contour Levels", 18, 6, 36)
    val resolutionParam = ParamSpec.IntRange("res", "Grid Size (px)", 200, 40, 1080)
    val contrastParam = ParamSpec.FloatRange("contrast", "Tone Weight", 2.2f, 0.5f, 4.0f, 0.1f)
    val marginParam = ParamSpec.FloatRange("margin_mm", "Inset Margin (mm)", 5f, 0f, 20f, 1f)
    val invertParam = ParamSpec.Toggle("invert", "Invert Tones", false)

    override val id = "p4_fmm"
    override val displayName = "FMM Topo"
    override val description = "Fast Marching Eikonal fingerprint elevation contours."
    override val category = PluginCategory.IMAGE_CV
    override val parameters = listOf(levelsParam, resolutionParam, contrastParam, marginParam, invertParam)

    private class PrimitiveMinHeap(cap: Int) {
        var idxs = IntArray(cap.coerceAtLeast(16))
        var vals = FloatArray(cap.coerceAtLeast(16))
        var size = 0

        fun push(idx: Int, v: Float) {
            if (size >= idxs.size) {
                idxs = idxs.copyOf(idxs.size * 2)
                vals = vals.copyOf(vals.size * 2)
            }
            var i = size++
            idxs[i] = idx
            vals[i] = v
            while (i > 0) {
                val p = (i - 1) ushr 1
                if (vals[i] >= vals[p]) break
                swap(i, p)
                i = p
            }
        }

        fun popIdx(): Int {
            val out = idxs[0]
            val last = --size
            if (last > 0) {
                idxs[0] = idxs[last]
                vals[0] = vals[last]
                var i = 0
                while (true) {
                    val l = (i shl 1) + 1
                    if (l >= last) break
                    val r = l + 1
                    val s = if (r < last && vals[r] < vals[l]) r else l
                    if (vals[i] <= vals[s]) break
                    swap(i, s)
                    i = s
                }
            }
            return out
        }

        private fun swap(a: Int, b: Int) {
            val ti = idxs[a]; idxs[a] = idxs[b]; idxs[b] = ti
            val tv = vals[a]; vals[a] = vals[b]; vals[b] = tv
        }
    }

    private class SegBuf(cap: Int = 128) {
        var ax = FloatArray(cap)
        var ay = FloatArray(cap)
        var bx = FloatArray(cap)
        var by = FloatArray(cap)
        var count = 0

        fun add(x1: Float, y1: Float, x2: Float, y2: Float) {
            if (count >= ax.size) {
                val n = ax.size * 2
                ax = ax.copyOf(n)
                ay = ay.copyOf(n)
                bx = bx.copyOf(n)
                by = by.copyOf(n)
            }
            ax[count] = x1
            ay[count] = y1
            bx[count] = x2
            by[count] = y2
            count++
        }
    }

    override fun generate(bed: BedBounds, params: ParamValues): VectorDocument =
        generate(bed, LuminanceImage.syntheticSample(80, 80), params)

    override fun generate(bed: BedBounds, image: LuminanceImage, params: ParamValues): VectorDocument =
        generate(bed, image, params) { false }

    override fun generate(
        bed: BedBounds,
        image: LuminanceImage,
        params: ParamValues,
        isCancelled: () -> Boolean
    ): VectorDocument {
        if (isCancelled()) return VectorDocument("fmm_cancelled", emptyList(), bed)
        val levels = params.int(levelsParam)
        val res = params.int(resolutionParam).coerceIn(32, 640)
        val weight = params.float(contrastParam)
        val margin = params.float(marginParam).coerceIn(0f, (minOf(bed.maxXMm, bed.maxYMm) / 2f - 2f).coerceAtLeast(0f))
        val src = (if (params.bool(invertParam)) image.inverted() else image).downsampledTo(res)
        val w = src.width
        val h = src.height
        val n = w * h
        val invSpeed = FloatArray(n) { i -> 1f + (1f - src.at(i % w, i / w).coerceIn(0.05f, 1f)) * weight * 3.5f }
        val travel = FloatArray(n) { Float.POSITIVE_INFINITY }
        val frozen = BooleanArray(n)
        val heap = PrimitiveMinHeap(maxOf(64, maxOf(w, h) * 4))
        val seedIdx = (h / 2) * w + (w / 2)
        travel[seedIdx] = 0f
        heap.push(seedIdx, 0f)
        val dirs = intArrayOf(1, 0, -1, 0, 0, 1, 0, -1)

        var heapPops = 0
        while (heap.size > 0) {
            if ((++heapPops and 255) == 0 && isCancelled()) return VectorDocument("fmm_cancelled", emptyList(), bed)
            val idx = heap.popIdx()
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
                val txMin = minOf(if (nx > 0) travel[nIdx - 1] else Float.POSITIVE_INFINITY, if (nx < w - 1) travel[nIdx + 1] else Float.POSITIVE_INFINITY)
                val tyMin = minOf(if (ny > 0) travel[nIdx - w] else Float.POSITIVE_INFINITY, if (ny < h - 1) travel[nIdx + w] else Float.POSITIVE_INFINITY)
                val newT = solveEikonal(txMin, tyMin, invSpeed[nIdx])
                if (newT < travel[nIdx]) {
                    travel[nIdx] = newT
                    heap.push(nIdx, newT)
                }
            }
        }

        var maxT = 0.001f
        for (v in travel) if (v.isFinite() && v > maxT) maxT = v
        val usableW = (bed.maxXMm - margin * 2f).coerceAtLeast(1f)
        val usableH = (bed.maxYMm - margin * 2f).coerceAtLeast(1f)
        val scaleX = usableW / (w - 1).coerceAtLeast(1)
        val scaleY = usableH / (h - 1).coerceAtLeast(1)
        val topBedY = margin + (h - 1) * scaleY

        fun bx(gx: Float): Float = (margin + gx * scaleX).coerceIn(0f, bed.maxXMm)
        fun by(gy: Float): Float = (topBedY - gy * scaleY).coerceIn(0f, bed.maxYMm)
        fun ip(a: Float, b: Float, iso: Float): Float = if (abs(b - a) < 1e-6f) 0.5f else ((iso - a) / (b - a)).coerceIn(0f, 1f)

        val isos = FloatArray(levels) { lvl -> maxT * ((lvl + 1).toFloat() / (levels + 1)) }
        val bufs = Array(levels) { SegBuf() }

        for (y in 0 until h - 1) {
            if (isCancelled()) return VectorDocument("fmm_cancelled", emptyList(), bed)
            val row0 = y * w
            val row1 = row0 + w
            val yf = y.toFloat()
            val y1f = (y + 1).toFloat()
            for (x in 0 until w - 1) {
                val v0 = travel[row0 + x]
                val v1 = travel[row0 + x + 1]
                val v2 = travel[row1 + x + 1]
                val v3 = travel[row1 + x]
                val cMin = minOf(minOf(v0, v1), minOf(v2, v3))
                val cMax = maxOf(maxOf(v0, v1), maxOf(v2, v3))
                if (!cMax.isFinite()) continue
                val xf = x.toFloat()
                val x1f = (x + 1).toFloat()
                for (lvl in 0 until levels) {
                    val iso = isos[lvl]
                    if (iso <= cMin || iso > cMax) continue
                    val mask = (if (v0 >= iso) 1 else 0) or (if (v1 >= iso) 2 else 0) or (if (v2 >= iso) 4 else 0) or (if (v3 >= iso) 8 else 0)
                    if (mask == 0 || mask == 15) continue
                    val buf = bufs[lvl]
                    when (mask) {
                        1, 14 -> buf.add(bx(xf), by(yf + ip(v0, v3, iso)), bx(xf + ip(v0, v1, iso)), by(yf))
                        2, 13 -> buf.add(bx(xf + ip(v0, v1, iso)), by(yf), bx(x1f), by(yf + ip(v1, v2, iso)))
                        3, 12 -> buf.add(bx(xf), by(yf + ip(v0, v3, iso)), bx(x1f), by(yf + ip(v1, v2, iso)))
                        4, 11 -> buf.add(bx(x1f), by(yf + ip(v1, v2, iso)), bx(xf + ip(v3, v2, iso)), by(y1f))
                        5 -> {
                            buf.add(bx(xf), by(yf + ip(v0, v3, iso)), bx(xf + ip(v0, v1, iso)), by(yf))
                            buf.add(bx(x1f), by(yf + ip(v1, v2, iso)), bx(xf + ip(v3, v2, iso)), by(y1f))
                        }
                        6, 9 -> buf.add(bx(xf + ip(v0, v1, iso)), by(yf), bx(xf + ip(v3, v2, iso)), by(y1f))
                        7, 8 -> buf.add(bx(xf), by(yf + ip(v0, v3, iso)), bx(xf + ip(v3, v2, iso)), by(y1f))
                        10 -> {
                            buf.add(bx(xf + ip(v0, v1, iso)), by(yf), bx(x1f), by(yf + ip(v1, v2, iso)))
                            buf.add(bx(xf), by(yf + ip(v0, v3, iso)), bx(xf + ip(v3, v2, iso)), by(y1f))
                        }
                    }
                }
            }
        }

        val outPolylines = ArrayList<Polyline>()
        for (lvl in 0 until levels) {
            if (bufs[lvl].count > 0) chainSegmentsPrimitive(bufs[lvl], outPolylines)
        }
        return VectorDocument("fmm_topo_${levels}l", outPolylines, bed)
    }

    private fun solveEikonal(a: Float, b: Float, f: Float): Float {
        val lo = minOf(a, b)
        val hi = maxOf(a, b)
        if (!hi.isFinite() || (hi - lo) >= f) return lo + f
        val disc = 2f * f * f - (a - b) * (a - b)
        return if (disc >= 0f) ((a + b) + sqrt(disc)) * 0.5f else lo + f
    }

    private fun chainSegmentsPrimitive(buf: SegBuf, out: MutableList<Polyline>) {
        val n = buf.count
        if (n == 0) return
        val tol = 0.25f
        val inv = 1f / tol
        val emptyKey = Long.MIN_VALUE
        var cap = 16
        while (cap < n * 4) cap = cap shl 1
        val mask = cap - 1
        val bucketKeys = LongArray(cap) { emptyKey }
        val bucketHead = IntArray(cap) { -1 }
        val nextEndpoint = IntArray(n * 2) { -1 }

        fun cellKey(cx: Int, cy: Int): Long = (cx.toLong() shl 32) or (cy.toLong() and 0xFFFFFFFFL)
        fun slotFor(k: Long): Int {
            var h = ((k xor (k ushr 32)).toInt() * -1640531527) and mask
            while (true) {
                val cur = bucketKeys[h]
                if (cur == k || cur == emptyKey) return h
                h = (h + 1) and mask
            }
        }
        fun insertEndpoint(x: Float, y: Float, ep: Int) {
            val k = cellKey(floor(x * inv).toInt(), floor(y * inv).toInt())
            val slot = slotFor(k)
            if (bucketKeys[slot] == emptyKey) bucketKeys[slot] = k
            nextEndpoint[ep] = bucketHead[slot]
            bucketHead[slot] = ep
        }

        for (i in 0 until n) {
            insertEndpoint(buf.ax[i], buf.ay[i], i shl 1)
            insertEndpoint(buf.bx[i], buf.by[i], (i shl 1) or 1)
        }

        val used = BooleanArray(n)
        fun findNeighbor(px: Float, py: Float): Int {
            val bx = floor(px * inv).toInt()
            val by = floor(py * inv).toInt()
            for (dy in -1..1) {
                for (dx in -1..1) {
                    val k = cellKey(bx + dx, by + dy)
                    val slot = slotFor(k)
                    if (bucketKeys[slot] == emptyKey) continue
                    var ep = bucketHead[slot]
                    while (ep != -1) {
                        val s = ep ushr 1
                        if (!used[s]) {
                            val ex = if ((ep and 1) == 0) buf.ax[s] else buf.bx[s]
                            val ey = if ((ep and 1) == 0) buf.ay[s] else buf.by[s]
                            if (hypot(ex - px, ey - py) < tol) return ep
                        }
                        ep = nextEndpoint[ep]
                    }
                }
            }
            return -1
        }

        val headX = ArrayList<Float>(64)
        val headY = ArrayList<Float>(64)
        val tailX = ArrayList<Float>(64)
        val tailY = ArrayList<Float>(64)

        for (i in 0 until n) {
            if (used[i]) continue
            used[i] = true
            headX.clear(); headY.clear(); tailX.clear(); tailY.clear()
            var fx = buf.ax[i]; var fy = buf.ay[i]
            var tx = buf.bx[i]; var ty = buf.by[i]
            headX.add(fx); headY.add(fy)
            tailX.add(tx); tailY.add(ty)

            while (true) {
                val tEp = findNeighbor(tx, ty)
                if (tEp != -1) {
                    val s = tEp ushr 1
                    used[s] = true
                    if ((tEp and 1) == 0) { tx = buf.bx[s]; ty = buf.by[s] } else { tx = buf.ax[s]; ty = buf.ay[s] }
                    tailX.add(tx); tailY.add(ty)
                    continue
                }
                val hEp = findNeighbor(fx, fy)
                if (hEp != -1) {
                    val s = hEp ushr 1
                    used[s] = true
                    if ((hEp and 1) == 0) { fx = buf.bx[s]; fy = buf.by[s] } else { fx = buf.ax[s]; fy = buf.ay[s] }
                    headX.add(fx); headY.add(fy)
                    continue
                }
                break
            }

            val total = headX.size + tailX.size
            if (total >= 4) {
                val pts = ArrayList<Point2D>(total)
                for (k in headX.lastIndex downTo 0) pts.add(Point2D(headX[k], headY[k]))
                for (k in 0 until tailX.size) pts.add(Point2D(tailX[k], tailY[k]))
                out.add(Polyline(RdpSimplifyFilter.simplify(pts, 0.20f)))
            }
        }
    }
}