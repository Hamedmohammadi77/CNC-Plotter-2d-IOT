package com.plotter.engine

import java.util.Locale
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

enum class CircuitTopology(val label: String) {
    RC_LOW_PASS("RC Low-Pass"), RC_HIGH_PASS("RC High-Pass"), SERIES_RLC("Series RLC"),
    INVERTING_OPAMP("Inv Op-Amp"), NON_INVERTING_OPAMP("Non-Inv Op-Amp"), THEVENIN_MAX_POWER("Thevenin Power")
}
enum class CircuitPlotKind(val label: String) { BODE("Bode"), STEP("Step Response"), PHASOR("Phasor") }

data class CircuitParams(
    val topology: CircuitTopology = CircuitTopology.RC_LOW_PASS,
    val plotKind: CircuitPlotKind = CircuitPlotKind.BODE,
    val rOhm: Double = 10_000.0, val r2Ohm: Double = 100_000.0,
    val cFarad: Double = 100e-9, val lHenry: Double = 10e-3,
    val vThevenin: Double = 5.0, val gbwHz: Double = 1_000_000.0,
    val probeFreqHz: Double = 159.2, val manualCsv: String = ""
)

object CircuitSolverEngine {
    fun solveToDocument(params: CircuitParams, bed: BedBounds): VectorDocument {
        val x0 = 16f; val y0 = 16f
        val w = (bed.maxXMm - x0 - 10f).coerceAtLeast(20f)
        val h = (bed.maxYMm - y0 - 14f).coerceAtLeast(20f)
        val lines = ArrayList<Polyline>()
        lines.addAll(HersheyStrokeFont.renderString("${params.topology.label} ${params.plotKind.label}", 8f, bed.maxYMm - 8f, 2.8f).first)
        val csvPts = parseCsvPoints(params.manualCsv)
        when (params.plotKind) {
            CircuitPlotKind.BODE -> buildBode(params, x0, y0, w, h, lines, csvPts)
            CircuitPlotKind.STEP -> buildStep(params, x0, y0, w, h, lines, csvPts)
            CircuitPlotKind.PHASOR -> buildPhasor(params, x0, y0, w, h, lines)
        }
        return VectorDocument("ee_${params.topology.name.lowercase()}_${params.plotKind.name.lowercase()}", lines, bed)
    }

    fun parseCsvPoints(csv: String): List<Pair<Float, Float>> =
        csv.lines().mapNotNull { line ->
            val p = line.trim().split(',', ';', ' ', '\t').filter { it.isNotBlank() }
            if (p.size < 2) null else { val x = p[0].toFloatOrNull(); val y = p[1].toFloatOrNull(); if (x != null && y != null) x to y else null }
        }

    fun transferComplex(params: CircuitParams, freqHz: Double): Pair<Double, Double> {
        val w = 2.0 * PI * freqHz.coerceAtLeast(1e-3); val r = params.rOhm.coerceAtLeast(1.0)
        val r2 = params.r2Ohm.coerceAtLeast(1.0); val c = params.cFarad.coerceAtLeast(1e-12); val l = params.lHenry.coerceAtLeast(1e-9)
        return when (params.topology) {
            CircuitTopology.RC_LOW_PASS -> { val d = 1.0 + (w * r * c).pow(2); (1.0 / d) to (-(w * r * c) / d) }
            CircuitTopology.RC_HIGH_PASS -> { val x = w * r * c; val d = 1.0 + x * x; (x * x / d) to (x / d) }
            CircuitTopology.SERIES_RLC -> { val imZ = w * l - 1.0 / (w * c); val d = r * r + imZ * imZ; (r * r / d) to (-r * imZ / d) }
            CircuitTopology.INVERTING_OPAMP -> { val g = -r2 / r; val fc = (params.gbwHz / (1.0 + r2 / r)).coerceAtLeast(1.0); val x = freqHz / fc; val d = 1.0 + x * x; (g / d) to (-g * x / d) }
            CircuitTopology.NON_INVERTING_OPAMP -> { val g = 1.0 + r2 / r; val fc = (params.gbwHz / g).coerceAtLeast(1.0); val x = freqHz / fc; val d = 1.0 + x * x; (g / d) to (-g * x / d) }
            CircuitTopology.THEVENIN_MAX_POWER -> { val rl = freqHz.coerceAtLeast(1.0); ((params.vThevenin * params.vThevenin * rl) / (r + rl).pow(2)) to 0.0 }
        }
    }

    private fun buildBode(p: CircuitParams, x0: Float, y0: Float, w: Float, h: Float, out: MutableList<Polyline>, csv: List<Pair<Float, Float>>) {
        drawAxes(x0, y0, w, h, out)
        val fMin = if (p.topology == CircuitTopology.THEVENIN_MAX_POWER) (p.rOhm * 0.05).coerceAtLeast(1.0) else 10.0
        val fMax = if (p.topology == CircuitTopology.THEVENIN_MAX_POWER) p.rOhm * 20.0 else 1_000_000.0
        val lMin = log10(fMin); val lMax = log10(fMax); val n = 72
        val xs = DoubleArray(n + 1); val ys = DoubleArray(n + 1)
        for (i in 0..n) {
            val f = 10.0.pow(lMin + (i.toDouble() / n) * (lMax - lMin))
            val (re, im) = transferComplex(p, f)
            xs[i] = log10(f); ys[i] = if (p.topology == CircuitTopology.THEVENIN_MAX_POWER) re else 20.0 * log10(hypot(re, im).coerceAtLeast(1e-4))
        }
        val yMin = ys.minOrNull() ?: -40.0
        val yMax = (ys.maxOrNull() ?: 0.0).let { if (it - yMin < 1e-6) yMin + 1.0 else it }
        out.add(Polyline(xs.indices.map { i -> Point2D(x0 + ((xs[i] - lMin) / (lMax - lMin)).toFloat() * w, y0 + ((ys[i] - yMin) / (yMax - yMin)).toFloat() * h) }))
        val labelH = 1.9f
        val fmtMax = if (kotlin.math.abs(yMax) < 0.5 && yMax != 0.0) String.format(Locale.US, "%.3f", yMax) else String.format(Locale.US, "%.1f", yMax)
        val fmtMin = if (kotlin.math.abs(yMin) < 0.5 && yMin != 0.0) String.format(Locale.US, "%.3f", yMin) else String.format(Locale.US, "%.1f", yMin)
        val wMax = HersheyStrokeFont.measureWidth(fmtMax, labelH)
        val wMin = HersheyStrokeFont.measureWidth(fmtMin, labelH)
        out.addAll(HersheyStrokeFont.renderString(fmtMax, (x0 - 1.5f - wMax).coerceAtLeast(1.0f), y0 + h - 2f, labelH).first)
        out.addAll(HersheyStrokeFont.renderString(fmtMin, (x0 - 1.5f - wMin).coerceAtLeast(1.0f), y0, labelH).first)
        out.addAll(HersheyStrokeFont.renderString(if (p.topology == CircuitTopology.THEVENIN_MAX_POWER) "log(RL)" else "log(f)", x0 + w * 0.4f, y0 - 5f, 2.1f).first)
        for ((px, py) in csv) {
            val sx = x0 + ((log10(px.toDouble().coerceAtLeast(fMin)) - lMin) / (lMax - lMin)).toFloat().coerceIn(0f, 1f) * w
            val sy = y0 + ((py - yMin) / (yMax - yMin)).toFloat().coerceIn(0f, 1f) * h
            out.add(Polyline(listOf(Point2D(sx - 0.8f, sy), Point2D(sx + 0.8f, sy))))
            out.add(Polyline(listOf(Point2D(sx, sy - 0.8f), Point2D(sx, sy + 0.8f))))
        }
    }

    private fun buildStep(p: CircuitParams, x0: Float, y0: Float, w: Float, h: Float, out: MutableList<Polyline>, csv: List<Pair<Float, Float>>) {
        drawAxes(x0, y0, w, h, out)
        val r = p.rOhm.coerceAtLeast(1.0); val l = p.lHenry.coerceAtLeast(1e-9); val c = p.cFarad.coerceAtLeast(1e-12)
        val n = 72
        if (p.topology == CircuitTopology.THEVENIN_MAX_POWER) {
            val ys = DoubleArray(n + 1) { i ->
                val u = (i.toDouble() / n) * 2.0 // RL/Rth in [0..2], max power at u=1.0
                (p.vThevenin * p.vThevenin * u) / (r * (1.0 + u).pow(2))
            }
            val yMax = (ys.maxOrNull() ?: 1e-6).coerceAtLeast(1e-6)
            out.add(Polyline(ys.indices.map { i -> Point2D(x0 + (i.toFloat() / n) * w, y0 + (ys[i] / yMax).toFloat() * h) }))
            val label = String.format(Locale.US, "%.2fmW", yMax * 1000.0)
            out.addAll(HersheyStrokeFont.renderString(label, (x0 - 1.5f - HersheyStrokeFont.measureWidth(label, 1.8f)).coerceAtLeast(1.0f), y0 + h - 2f, 1.8f).first)
            out.addAll(HersheyStrokeFont.renderString("RL/Rth (0..2)", x0 + w * 0.28f, y0 - 5f, 2.0f).first)
            for ((px, py) in csv) {
                val sx = x0 + (px / (2.0 * r).toFloat()).coerceIn(0f, 1f) * w
                val sy = y0 + (py / yMax).toFloat().coerceIn(0f, 1f) * h
                out.add(Polyline(listOf(Point2D(sx - 0.8f, sy), Point2D(sx + 0.8f, sy))))
                out.add(Polyline(listOf(Point2D(sx, sy - 0.8f), Point2D(sx, sy + 0.8f))))
            }
            return
        }

        val fcOp = (p.gbwHz / (1.0 + p.r2Ohm / r)).coerceAtLeast(1.0)
        val tau = if (p.topology == CircuitTopology.INVERTING_OPAMP || p.topology == CircuitTopology.NON_INVERTING_OPAMP) {
            (1.0 / (2.0 * PI * fcOp)).coerceAtLeast(1e-9)
        } else {
            (r * c).coerceAtLeast(1e-7)
        }
        val wn = 1.0 / sqrt(l * c); val zeta = (r / 2.0) * sqrt(c / l)
        val tMax = if (p.topology == CircuitTopology.SERIES_RLC) {
            when {
                zeta < 0.999 -> 6.0 * (2.0 * l / r)
                zeta <= 1.001 -> 6.0 / wn
                else -> { val slowPole = (wn * (zeta - sqrt(zeta * zeta - 1.0))).coerceAtLeast(1e-3); 5.0 / slowPole }
            }
        } else 5.0 * tau
        val ys = DoubleArray(n + 1)
        for (i in 0..n) {
            val t = tMax * (i.toDouble() / n)
            ys[i] = when (p.topology) {
                CircuitTopology.RC_LOW_PASS -> 1.0 - exp(-t / tau)
                CircuitTopology.RC_HIGH_PASS -> exp(-t / tau)
                CircuitTopology.SERIES_RLC -> when {
                    zeta < 0.999 -> { val wd = wn * sqrt(1.0 - zeta * zeta); 1.0 - exp(-zeta * wn * t) * (cos(wd * t) + (zeta / sqrt(1.0 - zeta * zeta)) * sin(wd * t)) }
                    zeta <= 1.001 -> 1.0 - exp(-wn * t) * (1.0 + wn * t)
                    else -> { val sq = sqrt(zeta * zeta - 1.0); val s1 = -wn * (zeta - sq); val s2 = -wn * (zeta + sq); 1.0 + (s2 * exp(s1 * t) - s1 * exp(s2 * t)) / (s1 - s2) }
                }
                CircuitTopology.INVERTING_OPAMP -> (-p.r2Ohm / r) * (1.0 - exp(-t / tau))
                CircuitTopology.NON_INVERTING_OPAMP -> (1.0 + p.r2Ohm / r) * (1.0 - exp(-t / tau))
                CircuitTopology.THEVENIN_MAX_POWER -> 0.0
            }
        }
        val yMin = ys.minOrNull() ?: 0.0; val yMax = (ys.maxOrNull() ?: 1.0).let { if (it - yMin < 0.1) yMin + 1.0 else it }
        out.add(Polyline(ys.indices.map { i -> Point2D(x0 + (i.toFloat() / n) * w, y0 + ((ys[i] - yMin) / (yMax - yMin)).toFloat() * h) }))
        out.addAll(HersheyStrokeFont.renderString(String.format(Locale.US, "t (0..%.1es)", tMax), x0 + w * 0.25f, y0 - 5f, 2.0f).first)
        for ((px, py) in csv) {
            val sx = x0 + (px / tMax.toFloat()).coerceIn(0f, 1f) * w
            val sy = y0 + ((py - yMin) / (yMax - yMin)).toFloat().coerceIn(0f, 1f) * h
            out.add(Polyline(listOf(Point2D(sx - 0.8f, sy), Point2D(sx + 0.8f, sy))))
            out.add(Polyline(listOf(Point2D(sx, sy - 0.8f), Point2D(sx, sy + 0.8f))))
        }
    }

    private fun buildPhasor(p: CircuitParams, x0: Float, y0: Float, w: Float, h: Float, out: MutableList<Polyline>) {
        if (p.topology == CircuitTopology.THEVENIN_MAX_POWER) {
            val (re, _) = transferComplex(p, p.probeFreqHz)
            val pMaxW = ((p.vThevenin * p.vThevenin) / (4.0 * p.rOhm.coerceAtLeast(1.0))).coerceAtLeast(1e-9)
            val norm = (re / pMaxW).coerceIn(0.02, 1.0).toFloat()
            val barY = y0 + h * 0.5f
            out.add(Polyline(listOf(Point2D(x0, barY - 5f), Point2D(x0 + w, barY - 5f), Point2D(x0 + w, barY + 5f), Point2D(x0, barY + 5f), Point2D(x0, barY - 5f))))
            out.add(Polyline(listOf(Point2D(x0, barY), Point2D(x0 + w * norm, barY))))
            out.addAll(HersheyStrokeFont.renderString(String.format(Locale.US, "PL=%.2fmW (real)", re * 1000.0), x0, y0 - 5f, 2.2f).first)
            return
        }
        val cx = x0 + w * 0.5f; val cy = y0 + h * 0.5f; val rad = minOf(w, h) * 0.42f
        out.add(Polyline(listOf(Point2D(cx - rad, cy), Point2D(cx + rad, cy))))
        out.add(Polyline(listOf(Point2D(cx, cy - rad), Point2D(cx, cy + rad))))
        out.add(Polyline((0..36).map { i -> val a = 2.0 * PI * i / 36.0; Point2D(cx + (rad * cos(a)).toFloat(), cy + (rad * sin(a)).toFloat()) }))
        val (re, im) = transferComplex(p, p.probeFreqHz); val mag = hypot(re, im).coerceAtLeast(1e-6); val ang = atan2(im, re)
        val maxRef = when (p.topology) {
            CircuitTopology.INVERTING_OPAMP -> (p.r2Ohm / p.rOhm.coerceAtLeast(1.0)).coerceAtLeast(1.0)
            CircuitTopology.NON_INVERTING_OPAMP -> (1.0 + p.r2Ohm / p.rOhm.coerceAtLeast(1.0)).coerceAtLeast(1.0)
            else -> 1.0
        }
        val normMag = (mag / maxRef).coerceIn(0.08, 1.0).toFloat()
        val vx = cx + (rad * 0.9f * normMag * cos(ang)).toFloat(); val vy = cy + (rad * 0.9f * normMag * sin(ang)).toFloat()
        out.add(Polyline(listOf(Point2D(cx, cy), Point2D(vx, vy))))
        val hd = 2.4f
        out.add(Polyline(listOf(Point2D(vx - (hd * cos(ang - 0.45)).toFloat(), vy - (hd * sin(ang - 0.45)).toFloat()), Point2D(vx, vy), Point2D(vx - (hd * cos(ang + 0.45)).toFloat(), vy - (hd * sin(ang + 0.45)).toFloat()))))
        out.addAll(HersheyStrokeFont.renderString(String.format(Locale.US, "|H|=%.2f  %.1f deg", mag, ang * 180.0 / PI), x0, y0 - 5f, 2.2f).first)
    }

    private fun drawAxes(x0: Float, y0: Float, w: Float, h: Float, out: MutableList<Polyline>) {
        out.add(Polyline(listOf(Point2D(x0, y0 + h), Point2D(x0, y0), Point2D(x0 + w, y0))))
        for (i in 1..4) {
            out.add(Polyline(listOf(Point2D(x0 - 1.2f, y0 + h * (i / 4f)), Point2D(x0, y0 + h * (i / 4f)))))
            out.add(Polyline(listOf(Point2D(x0 + w * (i / 4f), y0 - 1.2f), Point2D(x0 + w * (i / 4f), y0))))
        }
    }
}
