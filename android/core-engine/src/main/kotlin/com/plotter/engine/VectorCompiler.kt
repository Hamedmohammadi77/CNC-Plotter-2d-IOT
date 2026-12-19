package com.plotter.engine

import com.plotter.protocol.ConfigPayload
import com.plotter.protocol.DownstreamMessage
import com.plotter.protocol.MotionCmd
import com.plotter.protocol.MotionFlags
import com.plotter.protocol.MotionPayload
import com.plotter.protocol.PltFileCodec
import com.plotter.protocol.ProtocolContract
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

data class CompiledPlotJob(
    val document: VectorDocument,
    val motions: List<MotionPayload>,
    val stats: PlotStats
)

object VectorCompiler {
    fun compile(
        document: VectorDocument,
        config: ConfigPayload = ConfigPayload.default()
    ): CompiledPlotJob {
        val motions = mutableListOf<MotionPayload>()
        var seqId = 1L
        var penDown = false
        var curX = 0f
        var curY = 0f
        var curZ = config.zUpPos / 100f
        var penDownDist = 0f
        var penUpDist = 0f
        var penLifts = 0
        var durationSec = 0.0
        var maxXFixed = 0
        var maxYFixed = 0

        val maxTravelX = config.maxTravelX
        val maxTravelY = config.maxTravelY
        val zUpMm = config.zUpPos / 100f
        val zDownMm = config.zDownPos / 100f
        val zMinMm = config.zMinPos / 100f
        val zMaxMm = config.zMaxPos / 100f
        val stepsX = config.stepsPerMmXX100 / 100.0
        val stepsY = config.stepsPerMmYX100 / 100.0
        val stepsZ = config.stepsPerMmZX100 / 100.0

        fun clampX(mm: Float): Short = (mm * 100f).roundToInt().coerceIn(0, maxTravelX).toShort()
        fun clampY(mm: Float): Short = (mm * 100f).roundToInt().coerceIn(0, maxTravelY).toShort()
        fun resolveZ(zMm: Float?): Short = if (zMm == null) {
            ProtocolContract.Z_USE_DEFAULT
        } else {
            (zMm * 100f).roundToInt().coerceIn(config.zMinPos.toInt(), config.zMaxPos.toInt()).toShort()
        }

        fun moveDurationSec(dxMm: Float, dyMm: Float, dzMm: Float, delayUs: Int): Double {
            val steps = maxOf(abs(dxMm) * stepsX, abs(dyMm) * stepsY, abs(dzMm) * stepsZ)
            val effDelay = delayUs.coerceAtLeast(ProtocolContract.MIN_STEP_DELAY_US)
            return steps * effDelay / 1_000_000.0
        }

        for (line in document.polylines) {
            if (line.points.isEmpty()) continue
            if (penDown) {
                motions.add(
                    MotionPayload(
                        seqId = seqId++,
                        cmd = MotionCmd.PEN_UP,
                        flags = 0,
                        targetX = ProtocolContract.COORD_UNCHANGED,
                        targetY = ProtocolContract.COORD_UNCHANGED,
                        targetZ = ProtocolContract.Z_USE_DEFAULT,
                        stepDelayUs = 0
                    )
                )
                penLifts += 1
                durationSec += moveDurationSec(0f, 0f, zUpMm - curZ, config.defaultZDelayUs) +
                    config.penSettleMs / 1000.0
                curZ = zUpMm
                penDown = false
            }

            val first = line.points.first()
            val startX = clampX(first.xMm)
            val startY = clampY(first.yMm)
            if (startX.toInt() > maxXFixed) maxXFixed = startX.toInt()
            if (startY.toInt() > maxYFixed) maxYFixed = startY.toInt()
            val startXMm = startX / 100f
            val startYMm = startY / 100f

            val liftFirst = motions.isEmpty()
            motions.add(
                MotionPayload(
                    seqId = seqId++,
                    cmd = MotionCmd.RAPID_MOVE,
                    flags = if (liftFirst) MotionFlags.Z_FIRST else 0,
                    targetX = startX,
                    targetY = startY,
                    targetZ = if (liftFirst) ProtocolContract.Z_USE_DEFAULT else ProtocolContract.COORD_UNCHANGED,
                    stepDelayUs = 0
                )
            )
            penUpDist += hypot(startXMm - curX, startYMm - curY)
            durationSec += moveDurationSec(startXMm - curX, startYMm - curY, 0f, config.defaultRapidDelayUs)
            curX = startXMm
            curY = startYMm

            val targetZFixed = resolveZ(line.zMm)
            val targetZMm = line.zMm?.coerceIn(zMinMm, zMaxMm) ?: zDownMm
            val singleDot = line.points.size == 1
            motions.add(
                MotionPayload(
                    seqId = seqId++,
                    cmd = MotionCmd.PEN_DOWN,
                    flags = if (singleDot) MotionFlags.END_CONTOUR else 0,
                    targetX = ProtocolContract.COORD_UNCHANGED,
                    targetY = ProtocolContract.COORD_UNCHANGED,
                    targetZ = targetZFixed,
                    stepDelayUs = 0
                )
            )
            durationSec += moveDurationSec(0f, 0f, targetZMm - curZ, config.defaultZDelayUs) +
                config.penSettleMs / 1000.0
            curZ = targetZMm
            penDown = true

            val effDrawDelay = if (line.feedrateUs == 0) config.defaultDrawDelayUs else line.feedrateUs
            for (i in 1 until line.points.size) {
                val pt = line.points[i]
                val tx = clampX(pt.xMm)
                val ty = clampY(pt.yMm)
                if (tx.toInt() > maxXFixed) maxXFixed = tx.toInt()
                if (ty.toInt() > maxYFixed) maxYFixed = ty.toInt()
                val nx = tx / 100f
                val ny = ty / 100f
                val flags = if (i == line.points.lastIndex) MotionFlags.END_CONTOUR else 0
                motions.add(
                    MotionPayload(
                        seqId = seqId++,
                        cmd = MotionCmd.LINEAR_MOVE,
                        flags = flags,
                        targetX = tx,
                        targetY = ty,
                        targetZ = targetZFixed,
                        stepDelayUs = line.feedrateUs
                    )
                )
                penDownDist += hypot(nx - curX, ny - curY)
                durationSec += moveDurationSec(nx - curX, ny - curY, 0f, effDrawDelay)
                curX = nx
                curY = ny
            }
        }

        if (motions.isNotEmpty()) {
            val last = motions.last()
            motions[motions.lastIndex] = last.copy(flags = last.flags or MotionFlags.END_JOB)
            penLifts += 1
            penUpDist += hypot(curX, curY)
            durationSec += moveDurationSec(0f, 0f, zUpMm - curZ, config.defaultZDelayUs) +
                config.penSettleMs / 1000.0 +
                moveDurationSec(curX, 0f, 0f, config.defaultRapidDelayUs) +
                moveDurationSec(0f, curY, 0f, config.defaultRapidDelayUs)
        }

        val stats = PlotStats(
            penDownDistanceMm = penDownDist,
            penUpDistanceMm = penUpDist,
            penLiftCount = penLifts,
            motionPacketCount = motions.size,
            estimatedDurationSec = durationSec,
            boundsXFixed = maxXFixed,
            boundsYFixed = maxYFixed
        )
        return CompiledPlotJob(document, motions, stats)
    }

    fun toPltBytes(job: CompiledPlotJob): ByteArray = PltFileCodec.encodeMessages(
        messages = job.motions.map { DownstreamMessage.Motion(it) },
        boundsX = job.stats.boundsXFixed,
        boundsY = job.stats.boundsYFixed
    )
}