package com.plotter.engine

import com.plotter.protocol.CalProbeMode

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

data class Pt2D(val x: Double, val y: Double)
data class Homography3x3(val m: DoubleArray) {
    init { require(m.size == 9) }
    fun project(px: Double, py: Double): Pt2D? {
        val w = m[6] * px + m[7] * py + m[8]; if (abs(w) < 1e-9) return null
        return Pt2D((m[0] * px + m[1] * py + m[2]) / w, (m[3] * px + m[4] * py + m[5]) / w)
    }
    override fun equals(other: Any?) = other is Homography3x3 && m.contentEquals(other.m)
    override fun hashCode() = m.contentHashCode()
}
data class InkDiffResult(val precision: Float, val recall: Float, val f1: Float, val meanErrorMm: Float)

object CameraCalibrationMath {
    fun markerBedCorners(
        spanWidthMm: Double,
        spanHeightMm: Double,
        bedWidthMm: Double = 100.0,
        bedHeightMm: Double = 100.0
    ): List<Pt2D> {
        val ox = ((spanWidthMm - bedWidthMm) * 0.5).coerceAtLeast(0.0)
        val oy = ((spanHeightMm - bedHeightMm) * 0.5).coerceAtLeast(0.0)
        return listOf(
            Pt2D(-ox, spanHeightMm - oy),
            Pt2D(spanWidthMm - ox, spanHeightMm - oy),
            Pt2D(spanWidthMm - ox, -oy),
            Pt2D(-ox, -oy)
        )
    }

    fun computeHomography(src: List<Pt2D>, dst: List<Pt2D>): Homography3x3? {
        if (src.size != 4 || dst.size != 4) return null
        val a = Array(8) { DoubleArray(8) }; val b = DoubleArray(8)
        for (i in 0..3) {
            val sx = src[i].x; val sy = src[i].y; val dx = dst[i].x; val dy = dst[i].y; val r = i * 2
            a[r][0] = sx; a[r][1] = sy; a[r][2] = 1.0; a[r][6] = -dx * sx; a[r][7] = -dx * sy; b[r] = dx
            a[r + 1][3] = sx; a[r + 1][4] = sy; a[r + 1][5] = 1.0; a[r + 1][6] = -dy * sx; a[r + 1][7] = -dy * sy; b[r + 1] = dy
        }
        val x = solve(a, b) ?: return null
        return Homography3x3(doubleArrayOf(x[0], x[1], x[2], x[3], x[4], x[5], x[6], x[7], 1.0))
    }

    fun detectStallIndex(displacementsMm: List<Float>, thresholdMm: Float = 0.08f, consecutiveRequired: Int = 3): Int? {
        var streak = 0
        for (i in displacementsMm.indices) {
            if (abs(displacementsMm[i]) <= thresholdMm) { if (++streak >= consecutiveRequired) return i - consecutiveRequired + 1 }
            else streak = 0
        }
        return null
    }

    fun safeTravelMaxMm(stallPositionMm: Float, backoffMm: Float = 2.0f): Float = (stallPositionMm - backoffMm).coerceAtLeast(10f)

    fun estimateStepsPerMmX100(commandedSteps: List<Int>, measuredMm: List<Float>): Int? {
        if (commandedSteps.size != measuredMm.size || commandedSteps.isEmpty()) return null
        var sSD = 0.0; var sD2 = 0.0
        for (i in commandedSteps.indices) {
            val s = abs(commandedSteps[i]).toDouble(); val d = abs(measuredMm[i]).toDouble()
            if (s >= 1.0 && d >= 0.20) { sSD += s * d; sD2 += d * d }
        }
        return if (sD2 < 1e-6) null else ((sSD / sD2) * 100.0).roundToInt().coerceIn(100, 65535)
    }

    fun sensorToUpright(px: Double, py: Double, sensorWidth: Int, sensorHeight: Int, rotationDegrees: Int): Pt2D =
        when (((rotationDegrees % 360) + 360) % 360) {
            90 -> Pt2D((sensorHeight - 1).toDouble() - py, px)
            180 -> Pt2D((sensorWidth - 1).toDouble() - px, (sensorHeight - 1).toDouble() - py)
            270 -> Pt2D(py, (sensorWidth - 1).toDouble() - px)
            else -> Pt2D(px, py)
        }

    fun probeTargetCoordMm(mode: CalProbeMode, tipMm: Pt2D): Double = when (mode) {
        CalProbeMode.POS_Y, CalProbeMode.NEG_Y, CalProbeMode.BACKLASH_Y -> tipMm.y
        else -> tipMm.x
    }

    fun computeInkDiffFromStrokes(
        plannedDoc: VectorDocument,
        observedSegments: List<Pair<Point2D, Point2D>>,
        gridSize: Int = 24
    ): InkDiffResult {
        val observed = BooleanArray(gridSize * gridSize)
        val bw = plannedDoc.bed.maxXMm.coerceAtLeast(1f)
        val bh = plannedDoc.bed.maxYMm.coerceAtLeast(1f)
        for ((a, b) in observedSegments) {
            val steps = maxOf(1, (hypot(b.xMm - a.xMm, b.yMm - a.yMm) / (bw / gridSize)).toInt())
            for (s in 0..steps) {
                val t = s.toFloat() / steps
                val gx = (((a.xMm + (b.xMm - a.xMm) * t) / bw) * (gridSize - 1)).roundToInt().coerceIn(0, gridSize - 1)
                val gy = (((bh - (a.yMm + (b.yMm - a.yMm) * t)) / bh) * (gridSize - 1)).roundToInt().coerceIn(0, gridSize - 1)
                observed[gy * gridSize + gx] = true
            }
        }
        return computeInkDiffMetric(plannedDoc, observed, gridSize)
    }

    fun isConvexQuad(pts: List<Pt2D>): Boolean {
        if (pts.size != 4) return false
        if (pts.any { !it.x.isFinite() || !it.y.isFinite() }) return false
        var sign = 0
        for (i in 0 until 4) {
            val a = pts[i]
            val b = pts[(i + 1) % 4]
            val c = pts[(i + 2) % 4]
            val cross = (b.x - a.x) * (c.y - b.y) - (b.y - a.y) * (c.x - b.x)
            if (abs(cross) < 1e-3) return false
            val s = if (cross > 0.0) 1 else -1
            if (sign == 0) sign = s else if (sign != s) return false
        }
        return true
    }

    fun estimateSymmetricBacklashSteps(expectedDeltaMm: Float, measuredMoveMm: Float, stepsPerMmX100: Int): Int =
        ((abs(expectedDeltaMm) - abs(measuredMoveMm)).coerceAtLeast(0f) * (stepsPerMmX100 / 100.0)).roundToInt().coerceIn(0, 500)

    fun estimateBacklashSteps(forwardMoveMm: Float, reverseMoveMm: Float, stepsPerMmX100: Int): Int =
        ((abs(forwardMoveMm) - abs(reverseMoveMm)).coerceAtLeast(0f) * (stepsPerMmX100 / 100.0)).roundToInt().coerceIn(0, 500)

    fun computeInkDiffMetric(plannedDoc: VectorDocument, observedGrid: BooleanArray, gridSize: Int): InkDiffResult {
        require(observedGrid.size == gridSize * gridSize)
        val planned = BooleanArray(gridSize * gridSize)
        val bw = plannedDoc.bed.maxXMm.coerceAtLeast(1f); val bh = plannedDoc.bed.maxYMm.coerceAtLeast(1f)
        for (line in plannedDoc.polylines) for (i in 0 until line.points.lastIndex) {
            val a = line.points[i]; val b = line.points[i + 1]
            val steps = maxOf(1, (hypot(b.xMm - a.xMm, b.yMm - a.yMm) / (bw / gridSize)).toInt())
            for (s in 0..steps) {
                val t = s.toFloat() / steps
                val gx = (((a.xMm + (b.xMm - a.xMm) * t) / bw) * (gridSize - 1)).roundToInt().coerceIn(0, gridSize - 1)
                val gy = (((bh - (a.yMm + (b.yMm - a.yMm) * t)) / bh) * (gridSize - 1)).roundToInt().coerceIn(0, gridSize - 1)
                planned[gy * gridSize + gx] = true
            }
        }
        var tp = 0; var fp = 0; var fn = 0
        for (i in planned.indices) when { planned[i] && observedGrid[i] -> tp++; !planned[i] && observedGrid[i] -> fp++; planned[i] && !observedGrid[i] -> fn++ }
        val p = if (tp + fp == 0) 0f else tp.toFloat() / (tp + fp)
        val r = if (tp + fn == 0) 0f else tp.toFloat() / (tp + fn)
        val f1 = if (p + r == 0f) 0f else 2f * p * r / (p + r)
        return InkDiffResult(p, r, f1, ((fp + fn).toFloat() / (tp + fp + fn).coerceAtLeast(1)) * (bw / gridSize))
    }

    private fun solve(matrix: Array<DoubleArray>, rhs: DoubleArray): DoubleArray? {
        val n = rhs.size; val a = Array(n) { matrix[it].copyOf() }; val b = rhs.copyOf()
        for (col in 0 until n) {
            var piv = col; for (r in col + 1 until n) if (abs(a[r][col]) > abs(a[piv][col])) piv = r
            if (abs(a[piv][col]) < 1e-12) return null
            if (piv != col) { val t = a[col]; a[col] = a[piv]; a[piv] = t; val tb = b[col]; b[col] = b[piv]; b[piv] = tb }
            val div = a[col][col]; for (c in col until n) a[col][c] /= div; b[col] /= div
            for (r in 0 until n) if (r != col) { val f = a[r][col]; for (c in col until n) a[r][c] -= f * a[col][c]; b[r] -= f * b[col] }
        }
        return b
    }
}