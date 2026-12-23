package com.plotter.engine

import com.plotter.protocol.ConfigPayload
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.coroutineContext
import java.util.Collections
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.hypot
import kotlin.math.sqrt

data class RankerWeights(val fidelity: Float, val edges: Float, val liftEfficiency: Float, val speed: Float, val inkEconomy: Float, val smudgeSafety: Float)

enum class RankerPreset(val label: String, val weights: RankerWeights) {
    BALANCED("Balanced", RankerWeights(0.28f, 0.22f, 0.14f, 0.14f, 0.10f, 0.12f)),
    FASTEST("Fastest", RankerWeights(0.14f, 0.10f, 0.24f, 0.36f, 0.08f, 0.08f)),
    HIGHEST_DETAIL("Highest Detail", RankerWeights(0.38f, 0.38f, 0.05f, 0.04f, 0.05f, 0.10f)),
    ZERO_LIFT("Zero-Lift", RankerWeights(0.20f, 0.14f, 0.44f, 0.10f, 0.04f, 0.08f)),
    MINIMAL_INK("Minimal Ink", RankerWeights(0.16f, 0.16f, 0.10f, 0.12f, 0.34f, 0.12f))
}

data class EngineFeatures(val darknessFidelity: Float, val edgePreservation: Float, val liftEfficiency: Float, val speedScore: Float, val inkEconomy: Float, val smudgeSafety: Float) {
    fun weightedScore(w: RankerWeights): Float {
        val d = (w.fidelity + w.edges + w.liftEfficiency + w.speed + w.inkEconomy + w.smudgeSafety).coerceAtLeast(1e-4f)
        return ((darknessFidelity * w.fidelity + edgePreservation * w.edges + liftEfficiency * w.liftEfficiency + speedScore * w.speed + inkEconomy * w.inkEconomy + smudgeSafety * w.smudgeSafety) / d).coerceIn(0f, 1f)
    }
}

data class RankedEngineResult(val plugin: ImageVectorPlugin, val previewDocument: VectorDocument, val previewStats: PlotStats, val features: EngineFeatures, val score: Float)

object AlgorithmRanker {
    private const val EVAL_GRID = 32
    const val DEFAULT_TIME_BUDGET_MS = 5_000L

    fun allPlugins(): List<ImageVectorPlugin> = DiagnosticPatternRegistry.imageGenerators + DiagnosticPatternRegistry.phase4Generators

    suspend fun rankAll(
        image: LuminanceImage,
        bed: BedBounds,
        config: ConfigPayload = ConfigPayload.default(),
        weights: RankerWeights = RankerPreset.BALANCED.weights,
        previewMaxPx: Int = 200,
        dispatcher: CoroutineDispatcher = Dispatchers.Default,
        timeBudgetMs: Long = DEFAULT_TIME_BUDGET_MS,
        onResult: (RankedEngineResult) -> Unit = {},
        onProgress: (completed: Int, total: Int, engineName: String) -> Unit = { _, _, _ -> }
    ): List<RankedEngineResult> = withContext(dispatcher) {
        val plugins = allPlugins()
        val total = plugins.size
        val lowRes = image.downsampledTo(previewMaxPx.coerceIn(120, 240))
        val targetDark = buildTargetDarkness(lowRes)
        val targetEdges = buildSobel(targetDark)
        val done = AtomicInteger(0)
        val cancelled = AtomicBoolean(false)
        val completed = Collections.synchronizedList(ArrayList<RankedEngineResult>(total))

        supervisorScope {
            val jobs = plugins.map { plugin ->
                async(dispatcher) {
                    if (cancelled.get() || !coroutineContext.isActive) return@async null
                    try {
                        val doc = plugin.generate(bed, lowRes, ParamValues()) {
                            cancelled.get() || !coroutineContext.isActive
                        }
                        if (cancelled.get() || !coroutineContext.isActive || doc.name.endsWith("_cancelled")) return@async null
                        val job = VectorCompiler.compile(doc, config)
                        val features = extractFeatures(doc, job.stats, targetDark, targetEdges)
                        val res = RankedEngineResult(plugin, doc, job.stats, features, features.weightedScore(weights))
                        completed.add(res)
                        onResult(res)
                        onProgress(done.incrementAndGet(), total, plugin.displayName)
                        res
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (_: Exception) {
                        onProgress(done.incrementAndGet(), total, plugin.displayName)
                        null
                    }
                }
            }
            try {
                val finished = withTimeoutOrNull(timeBudgetMs.coerceAtLeast(100L)) {
                    jobs.awaitAll()
                }
                if (finished == null) cancelled.set(true)
            } finally {
                cancelled.set(true)
                for (j in jobs) {
                    if (j.isActive) j.cancel()
                }
            }
        }
        synchronized(completed) {
            completed.sortedByDescending { it.score }
        }
    }

    fun rerank(results: List<RankedEngineResult>, weights: RankerWeights): List<RankedEngineResult> =
        results.map { it.copy(score = it.features.weightedScore(weights)) }.sortedByDescending { it.score }

    private fun buildTargetDarkness(src: LuminanceImage) = FloatArray(EVAL_GRID * EVAL_GRID).also { out ->
        for (y in 0 until EVAL_GRID) for (x in 0 until EVAL_GRID)
            out[y * EVAL_GRID + x] = (1f - src.sampleBilinear(x.toFloat() / (EVAL_GRID - 1), 1f - y.toFloat() / (EVAL_GRID - 1))).coerceIn(0f, 1f)
    }

    private fun buildSobel(dark: FloatArray): FloatArray {
        val out = FloatArray(EVAL_GRID * EVAL_GRID)
        var maxG = 1e-4f
        for (y in 1 until EVAL_GRID - 1) for (x in 1 until EVAL_GRID - 1) {
            val g = hypot(dark[y * EVAL_GRID + x + 1] - dark[y * EVAL_GRID + x - 1], dark[(y + 1) * EVAL_GRID + x] - dark[(y - 1) * EVAL_GRID + x])
            out[y * EVAL_GRID + x] = g
            if (g > maxG) maxG = g
        }
        for (i in out.indices) out[i] /= maxG
        return out
    }

    private fun extractFeatures(doc: VectorDocument, stats: PlotStats, targetDark: FloatArray, targetEdges: FloatArray): EngineFeatures {
        val ink = FloatArray(EVAL_GRID * EVAL_GRID)
        val bw = doc.bed.maxXMm.coerceAtLeast(1f)
        val bh = doc.bed.maxYMm.coerceAtLeast(1f)
        for (line in doc.polylines) for (i in 0 until line.points.lastIndex) {
            val a = line.points[i]
            val b = line.points[i + 1]
            val steps = maxOf(1, (hypot(b.xMm - a.xMm, b.yMm - a.yMm) / 1.5f).toInt())
            for (s in 0..steps) {
                val t = s.toFloat() / steps
                val gx = (((a.xMm + (b.xMm - a.xMm) * t) / bw) * (EVAL_GRID - 1)).toInt().coerceIn(0, EVAL_GRID - 1)
                val gy = (((bh - (a.yMm + (b.yMm - a.yMm) * t)) / bh) * (EVAL_GRID - 1)).toInt().coerceIn(0, EVAL_GRID - 1)
                val idx = gy * EVAL_GRID + gx
                ink[idx] = (ink[idx] + 0.35f).coerceAtMost(1f)
            }
        }
        val cov = ink.count { it > 0.05f }.toFloat() / ink.size
        return EngineFeatures(
            cosineSim(ink, targetDark),
            cosineSim(ink, targetEdges),
            (1f / (1f + stats.penLiftCount / 100f)).coerceIn(0f, 1f),
            (1f / (1f + (stats.estimatedDurationSec / 60.0).toFloat())).coerceIn(0f, 1f),
            (1f - cov).coerceIn(0f, 1f),
            (1f - stats.smudgeRisk).coerceIn(0f, 1f)
        )
    }

    private fun cosineSim(a: FloatArray, b: FloatArray): Float {
        var dot = 0.0
        var na = 0.0
        var nb = 0.0
        for (i in a.indices) { dot += a[i] * b[i]; na += a[i] * a[i]; nb += b[i] * b[i] }
        val d = sqrt(na * nb)
        return if (d < 1e-6) 0f else (dot / d).toFloat().coerceIn(0f, 1f)
    }
}