package com.plotter.engine

import com.plotter.protocol.ConfigPayload
import com.plotter.protocol.DownstreamMessage
import com.plotter.protocol.MotionCmd
import com.plotter.protocol.MotionFlags
import com.plotter.protocol.MotionPayload
import com.plotter.protocol.PltFileCodec
import com.plotter.protocol.ProtocolContract
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.roundToInt

data class CompiledPlotJob(val document: VectorDocument, val motions: List<MotionPayload>, val stats: PlotStats)

object VectorCompiler {
    const val NIB_WIDTH_MM = 0.7f

    fun estimateSmudgeRisk(document: VectorDocument, nibWidthMm: Float = NIB_WIDTH_MM): Float {
        if (document.polylines.isEmpty()) return 0f
        val cell = nibWidthMm.coerceAtLeast(0.3f); val counts = HashMap<Long, Int>(); var total = 0; var dense = 0
        for (line in document.polylines) for (i in 0 until line.points.lastIndex) {
            val a = line.points[i]; val b = line.points[i + 1]
            val steps = (hypot(b.xMm - a.xMm, b.yMm - a.yMm) / (cell * 0.8f)).roundToInt().coerceIn(1, 20)
            for (s in 0..steps) {
                val t = s.toFloat() / steps
                val k = (floor((a.xMm + (b.xMm - a.xMm) * t) / cell).toInt().toLong() shl 32) or (floor((a.yMm + (b.yMm - a.yMm) * t) / cell).toInt().toLong() and 0xFFFFFFFFL)
                val c = (counts[k] ?: 0) + 1; counts[k] = c; total++
                if (c >= 4) dense++
            }
        }
        return if (total == 0) 0f else (dense.toFloat() / total).coerceIn(0f, 1f)
    }

    fun compile(document: VectorDocument, config: ConfigPayload = ConfigPayload.default()): CompiledPlotJob {
        val motions = mutableListOf<MotionPayload>()
        var seqId = 1L; var penDown = false; var curX = 0f; var curY = 0f; var curZ = config.zUpPos / 100f
        var penDownDist = 0f; var penUpDist = 0f; var penLifts = 0; var durationSec = 0.0; var maxXFixed = 0; var maxYFixed = 0
        val maxTravelX = config.maxTravelX; val maxTravelY = config.maxTravelY
        val zUpMm = config.zUpPos / 100f; val zDownMm = config.zDownPos / 100f
        val zMinMm = config.zMinPos / 100f; val zMaxMm = config.zMaxPos / 100f
        val stepsX = config.stepsPerMmXX100 / 100.0; val stepsY = config.stepsPerMmYX100 / 100.0; val stepsZ = config.stepsPerMmZX100 / 100.0
        fun clampX(mm: Float) = (mm * 100f).roundToInt().coerceIn(0, maxTravelX).toShort()
        fun clampY(mm: Float) = (mm * 100f).roundToInt().coerceIn(0, maxTravelY).toShort()
        fun resolveZ(zMm: Float?) = if (zMm == null) ProtocolContract.Z_USE_DEFAULT else (zMm * 100f).roundToInt().coerceIn(config.zMinPos.toInt(), config.zMaxPos.toInt()).toShort()
        fun dur(dx: Float, dy: Float, dz: Float, delayUs: Int) = maxOf(abs(dx) * stepsX, abs(dy) * stepsY, abs(dz) * stepsZ) * delayUs.coerceAtLeast(ProtocolContract.MIN_STEP_DELAY_US) / 1_000_000.0

        for (line in document.polylines) {
            if (line.points.isEmpty()) continue
            if (penDown) {
                motions.add(MotionPayload(seqId++, MotionCmd.PEN_UP, 0, ProtocolContract.COORD_UNCHANGED, ProtocolContract.COORD_UNCHANGED, ProtocolContract.Z_USE_DEFAULT, 0))
                penLifts++; durationSec += dur(0f, 0f, zUpMm - curZ, config.defaultZDelayUs) + config.penSettleMs / 1000.0; curZ = zUpMm; penDown = false
            }
            val first = line.points.first(); val startX = clampX(first.xMm); val startY = clampY(first.yMm)
            if (startX.toInt() > maxXFixed) maxXFixed = startX.toInt(); if (startY.toInt() > maxYFixed) maxYFixed = startY.toInt()
            val sx = startX / 100f; val sy = startY / 100f; val liftFirst = motions.isEmpty()
            motions.add(MotionPayload(seqId++, MotionCmd.RAPID_MOVE, if (liftFirst) MotionFlags.Z_FIRST else 0, startX, startY, if (liftFirst) ProtocolContract.Z_USE_DEFAULT else ProtocolContract.COORD_UNCHANGED, 0))
            penUpDist += hypot(sx - curX, sy - curY); durationSec += dur(sx - curX, sy - curY, 0f, config.defaultRapidDelayUs); curX = sx; curY = sy
            val tzF = resolveZ(line.zMm); val tzM = line.zMm?.coerceIn(zMinMm, zMaxMm) ?: zDownMm
            motions.add(MotionPayload(seqId++, MotionCmd.PEN_DOWN, if (line.points.size == 1) MotionFlags.END_CONTOUR else 0, ProtocolContract.COORD_UNCHANGED, ProtocolContract.COORD_UNCHANGED, tzF, 0))
            durationSec += dur(0f, 0f, tzM - curZ, config.defaultZDelayUs) + config.penSettleMs / 1000.0; curZ = tzM; penDown = true
            val effDelay = if (line.feedrateUs == 0) config.defaultDrawDelayUs else line.feedrateUs
            for (i in 1 until line.points.size) {
                val tx = clampX(line.points[i].xMm); val ty = clampY(line.points[i].yMm)
                if (tx.toInt() > maxXFixed) maxXFixed = tx.toInt(); if (ty.toInt() > maxYFixed) maxYFixed = ty.toInt()
                val nx = tx / 100f; val ny = ty / 100f
                motions.add(MotionPayload(seqId++, MotionCmd.LINEAR_MOVE, if (i == line.points.lastIndex) MotionFlags.END_CONTOUR else 0, tx, ty, tzF, line.feedrateUs))
                penDownDist += hypot(nx - curX, ny - curY); durationSec += dur(nx - curX, ny - curY, 0f, effDelay); curX = nx; curY = ny
            }
        }
        if (motions.isNotEmpty()) {
            val last = motions.last(); motions[motions.lastIndex] = last.copy(flags = last.flags or MotionFlags.END_JOB)
            penLifts++; penUpDist += hypot(curX, curY)
            durationSec += dur(0f, 0f, zUpMm - curZ, config.defaultZDelayUs) + config.penSettleMs / 1000.0 + dur(curX, 0f, 0f, config.defaultRapidDelayUs) + dur(0f, curY, 0f, config.defaultRapidDelayUs)
        }
        val smudge = estimateSmudgeRisk(document, NIB_WIDTH_MM)
        return CompiledPlotJob(document, motions, PlotStats(penDownDist, penUpDist, penLifts, motions.size, durationSec, maxXFixed, maxYFixed, smudge, smudge >= 0.22f))
    }

    fun toPltBytes(job: CompiledPlotJob): ByteArray =
        PltFileCodec.encodeMessages(job.motions.map { DownstreamMessage.Motion(it) }, job.stats.boundsXFixed, job.stats.boundsYFixed)
}