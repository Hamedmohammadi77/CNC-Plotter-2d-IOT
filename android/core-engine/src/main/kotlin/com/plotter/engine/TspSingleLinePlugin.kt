package com.plotter.engine

import kotlin.math.sqrt
import kotlin.random.Random

/**
 * TSP Single-Line (Zero Pen-Lifts) portrait vectorizer.
 * Pipeline: deterministic darkness-weighted stippling -> greedy Nearest Neighbor -> bounded 2-Opt.
 * Uses hard point and iteration caps so mobile CPUs stay responsive.
 */
object TspSingleLinePlugin : ImageVectorPlugin {
    val pointCountParam = ParamSpec.IntRange("points", "Stipple Points", 520, 120, 1100)
    val twoOptItersParam = ParamSpec.IntRange("two_opt_iters", "2-Opt Passes", 14, 0, 35)
    val contrastPowerParam = ParamSpec.FloatRange("contrast", "Darkness Gamma", 1.8f, 0.8f, 3.2f, 0.1f)
    val marginParam = ParamSpec.FloatRange("margin_mm", "Inset Margin (mm)", 5f, 0f, 20f, 1f)
    val closeLoopParam = ParamSpec.Toggle("close_loop", "Close Tour Loop", false)
    val seedParam = ParamSpec.IntRange("seed", "Random Seed", 42, 1, 999)
    val invertParam = ParamSpec.Toggle("invert", "Invert Tones", false)

    override val id: String = "art_tsp"
    override val displayName: String = "TSP Single-Line"
    override val description: String = "Continuous zero-lift portrait tour via weighted stippling + bounded 2-Opt."
    override val category: PluginCategory = PluginCategory.IMAGE_CV
    override val parameters: List<ParamSpec> = listOf(
        pointCountParam,
        twoOptItersParam,
        contrastPowerParam,
        marginParam,
        closeLoopParam,
        seedParam,
        invertParam
    )

    private const val HARD_MAX_POINTS = 1200

    override fun generate(bed: BedBounds, params: ParamValues): VectorDocument =
        generate(bed, LuminanceImage.syntheticSample(), params)

    override fun generate(
        bed: BedBounds,
        image: LuminanceImage,
        params: ParamValues
    ): VectorDocument = generate(bed, image, params) { false }

    override fun generate(
        bed: BedBounds,
        image: LuminanceImage,
        params: ParamValues,
        isCancelled: () -> Boolean
    ): VectorDocument {
        if (isCancelled()) return VectorDocument("tsp_cancelled", emptyList(), bed)
        val targetPoints = params.int(pointCountParam).coerceIn(30, HARD_MAX_POINTS)
        val maxIters = params.int(twoOptItersParam).coerceIn(0, 40)
        val gamma = params.float(contrastPowerParam)
        val seed = params.int(seedParam)
        val closeLoop = params.bool(closeLoopParam)
        val marginCap = (minOf(bed.maxXMm, bed.maxYMm) / 2f - 2f).coerceAtLeast(0f)
        val margin = params.float(marginParam).coerceIn(0f, marginCap)
        val source = if (params.bool(invertParam)) image.inverted() else image

        val x0 = margin
        val y0 = margin
        val usableW = (bed.maxXMm - margin * 2f).coerceAtLeast(1f)
        val usableH = (bed.maxYMm - margin * 2f).coerceAtLeast(1f)

        // 1. Weighted darkness stippling with deterministic seed + soft nib spacing
        val rng = Random(seed)
        val sampled = ArrayList<Point2D>(targetPoints)
        // Minimum spacing relaxes if target density is high (tuned gently for 0.7 mm nib)
        val minSpacing = (0.72f * sqrt((usableW * usableH) / (targetPoints * 4.5f))).coerceIn(0.45f, 1.8f)
        val minSpacingSq = minSpacing * minSpacing
        val maxAttempts = targetPoints * 28

        var attempts = 0
        while (sampled.size < targetPoints && attempts < maxAttempts) {
            if ((attempts and 255) == 0 && isCancelled()) return VectorDocument("tsp_cancelled", emptyList(), bed)
            attempts++
            val u = rng.nextFloat()
            val v = rng.nextFloat()
            val darkness = (1f - source.sampleBilinear(u, v)).coerceIn(0f, 1f)
            val prob = Math.pow(darkness.toDouble(), gamma.toDouble()).toFloat()
            if (rng.nextFloat() > prob) continue

            val px = x0 + u * usableW
            val py = y0 + v * usableH

            // Enforce soft spacing against last ~80 points early on to prevent ink blotting
            if (attempts < maxAttempts / 2) {
                var tooClose = false
                val startCheck = (sampled.size - 80).coerceAtLeast(0)
                for (i in startCheck until sampled.size) {
                    val q = sampled[i]
                    val dx = px - q.xMm
                    val dy = py - q.yMm
                    if (dx * dx + dy * dy < minSpacingSq) {
                        tooClose = true
                        break
                    }
                }
                if (tooClose) continue
            }
            sampled.add(Point2D(px, py))
        }

        if (sampled.size < 2) {
            return VectorDocument("tsp_empty", emptyList(), bed)
        }

        // 2. Greedy Nearest Neighbor initial tour
        val n = sampled.size
        val visited = BooleanArray(n)
        val tour = ArrayList<Point2D>(n + 1)
        var current = 0
        visited[0] = true
        tour.add(sampled[0])

        for (step in 1 until n) {
            if ((step and 31) == 0 && isCancelled()) return VectorDocument("tsp_cancelled", emptyList(), bed)
            val curPt = sampled[current]
            var bestIdx = -1
            var bestDistSq = Float.POSITIVE_INFINITY
            for (j in 0 until n) {
                if (visited[j]) continue
                val cand = sampled[j]
                val dx = cand.xMm - curPt.xMm
                val dy = cand.yMm - curPt.yMm
                val dSq = dx * dx + dy * dy
                if (dSq < bestDistSq) {
                    bestDistSq = dSq
                    bestIdx = j
                }
            }
            if (bestIdx == -1) break
            visited[bestIdx] = true
            current = bestIdx
            tour.add(sampled[bestIdx])
        }

        // 3. Bounded 2-Opt uncrossing solver
        val xs = FloatArray(tour.size) { tour[it].xMm }
        val ys = FloatArray(tour.size) { tour[it].yMm }
        val m = tour.size
        var improved = true
        var iter = 0
        while (improved && iter < maxIters && m >= 4) {
            improved = false
            iter++
            for (i in 0 until m - 2) {
                if ((i and 15) == 0 && isCancelled()) return VectorDocument("tsp_cancelled", emptyList(), bed)
                val ax = xs[i]
                val ay = ys[i]
                val bx = xs[i + 1]
                val by = ys[i + 1]
                val abx = bx - ax; val aby = by - ay
                val dab = sqrt(abx * abx + aby * aby)
                val jEnd = if (closeLoop && i == 0) m - 2 else m - 1
                for (j in i + 2 until jEnd) {
                    val cx = xs[j]
                    val cy = ys[j]
                    val dx = xs[j + 1]
                    val dy = ys[j + 1]
                    val dcx = dx - cx; val dcy = dy - cy
                    val cax = cx - ax; val cay = cy - ay
                    val dbx = dx - bx; val dby = dy - by
                    val currentLen = dab + sqrt(dcx * dcx + dcy * dcy)
                    val swappedLen = sqrt(cax * cax + cay * cay) + sqrt(dbx * dbx + dby * dby)
                    if (swappedLen + 1e-4f < currentLen) {
                        var l = i + 1
                        var r = j
                        while (l < r) {
                            val tx = xs[l]; xs[l] = xs[r]; xs[r] = tx
                            val ty = ys[l]; ys[l] = ys[r]; ys[r] = ty
                            l++; r--
                        }
                        improved = true
                    }
                }
            }
        }

        val finalPts = ArrayList<Point2D>(m + 1)
        for (i in 0 until m) {
            finalPts.add(Point2D(xs[i].coerceIn(0f, bed.maxXMm), ys[i].coerceIn(0f, bed.maxYMm)))
        }
        if (closeLoop && finalPts.size >= 3) {
            finalPts.add(finalPts.first())
        }

        return VectorDocument(
            name = "tsp_singleline_${m}p",
            polylines = listOf(Polyline(finalPts)),
            bed = bed
        )
    }
}
