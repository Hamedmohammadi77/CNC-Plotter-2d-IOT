package com.plotter.simulator

import com.plotter.protocol.AxisInvertMask
import com.plotter.protocol.BacklashMode
import com.plotter.protocol.ConfigPayload
import com.plotter.protocol.PlotterAxis
import com.plotter.protocol.ProtocolContract
import com.plotter.protocol.StatusFlags
import com.plotter.protocol.ZeroMask
import kotlin.math.abs

class VirtualMechanics(initialConfig: ConfigPayload = ConfigPayload.default()) {
    var config: ConfigPayload = sanitizeConfig(initialConfig)
        private set

    var stepsX: Int = 0
        private set

    var stepsY: Int = 0
        private set

    var stepsZ: Int = fixedMmToSteps(config.zUpPos.toInt(), config.stepsPerMmZX100)
        private set

    var isZeroed: Boolean = false
        private set

    var coilMask: Int = 0
        private set

    var backlashInjectionsX: Int = 0
        private set

    var backlashInjectionsY: Int = 0
        private set

    private var lastDirX: Int = 0
    private var lastDirY: Int = 0
    private var lastStepTimestampMs: Long = 0L

    val currentXFixed: Short
        get() = stepsToFixedMm(stepsX, config.stepsPerMmXX100)

    val currentYFixed: Short
        get() = stepsToFixedMm(stepsY, config.stepsPerMmYX100)

    val currentZFixed: Short
        get() = stepsToFixedMm(stepsZ, config.stepsPerMmZX100)

    val isPenDown: Boolean
        get() = currentZFixed <= config.zDownPos

    fun applyConfig(newConfig: ConfigPayload): ConfigPayload {
        config = sanitizeConfig(newConfig)
        return config
    }

    fun fixedMmToSteps(axis: PlotterAxis, fixedMm: Int): Int = when (axis) {
        PlotterAxis.X -> fixedMmToSteps(fixedMm, config.stepsPerMmXX100)
        PlotterAxis.Y -> fixedMmToSteps(fixedMm, config.stepsPerMmYX100)
        PlotterAxis.Z -> fixedMmToSteps(fixedMm, config.stepsPerMmZX100)
    }

    fun clampTargetSteps(axis: PlotterAxis, desiredSteps: Int): Pair<Int, Boolean> {
        val (minSteps, maxSteps) = when (axis) {
            PlotterAxis.X -> 0 to fixedMmToSteps(PlotterAxis.X, config.maxTravelX)
            PlotterAxis.Y -> 0 to fixedMmToSteps(PlotterAxis.Y, config.maxTravelY)
            PlotterAxis.Z -> fixedMmToSteps(PlotterAxis.Z, config.zMinPos.toInt()) to
                fixedMmToSteps(PlotterAxis.Z, config.zMaxPos.toInt())
        }
        val clamped = desiredSteps.coerceIn(minSteps, maxSteps)
        return clamped to (clamped != desiredSteps)
    }

    fun setZero(mask: Int) {
        val effective = if (mask == 0) ZeroMask.ALL else mask
        if ((effective and ZeroMask.X) != 0) stepsX = 0
        if ((effective and ZeroMask.Y) != 0) stepsY = 0
        if ((effective and ZeroMask.Z) != 0) stepsZ = 0
        if ((effective and ZeroMask.XY) == ZeroMask.XY) {
            isZeroed = true
        }
    }

    fun moveSteps(dx: Int, dy: Int, dz: Int, nowMs: Long): Int {
        var extraBacklash = 0
        if (dx != 0) {
            val dir = if (dx > 0) 1 else -1
            if (lastDirX != 0 && dir != lastDirX && config.backlashMode == BacklashMode.FIRMWARE) {
                backlashInjectionsX += 1
                extraBacklash += config.backlashStepsX
            }
            lastDirX = dir
            stepsX += dx
            coilMask = coilMask or StatusFlags.COIL_X
        }
        if (dy != 0) {
            val dir = if (dy > 0) 1 else -1
            if (lastDirY != 0 && dir != lastDirY && config.backlashMode == BacklashMode.FIRMWARE) {
                backlashInjectionsY += 1
                extraBacklash += config.backlashStepsY
            }
            lastDirY = dir
            stepsY += dy
            coilMask = coilMask or StatusFlags.COIL_Y
        }
        if (dz != 0) {
            stepsZ += dz
            coilMask = coilMask or StatusFlags.COIL_Z
        }
        if (dx != 0 || dy != 0 || dz != 0) {
            lastStepTimestampMs = nowMs
        }
        return maxOf(abs(dx), abs(dy), abs(dz)) + extraBacklash
    }

    fun deenergizeAll() {
        coilMask = 0
    }

    fun checkThermalWatchdog(nowMs: Long) {
        if (coilMask != 0 && (nowMs - lastStepTimestampMs) >= config.coilIdleTimeoutMs) {
            coilMask = 0
        }
    }

    fun resetAfterReboot(persistedConfig: ConfigPayload) {
        config = sanitizeConfig(persistedConfig)
        stepsX = 0
        stepsY = 0
        stepsZ = fixedMmToSteps(PlotterAxis.Z, config.zUpPos.toInt())
        isZeroed = false
        coilMask = 0
        lastDirX = 0
        lastDirY = 0
        backlashInjectionsX = 0
        backlashInjectionsY = 0
        lastStepTimestampMs = 0L
    }

    companion object {
        fun sanitizeConfig(raw: ConfigPayload): ConfigPayload {
            val rawZMin = raw.zMinPos.toInt().coerceAtLeast(-32767)
            val rawZMax = raw.zMaxPos.toInt().coerceAtMost(32766)
            val (zMin, zMax) = if (rawZMin > rawZMax) {
                ProtocolContract.DEFAULT_Z_MIN_POS.toInt() to ProtocolContract.DEFAULT_Z_MAX_POS.toInt()
            } else {
                rawZMin to rawZMax
            }
            val zUp = raw.zUpPos.toInt().coerceIn(zMin, zMax).toShort()
            val zDown = raw.zDownPos.toInt().coerceIn(zMin, zMax).toShort()
            val backlashMode = if (raw.backlashMode == BacklashMode.DISABLED) {
                BacklashMode.DISABLED
            } else {
                BacklashMode.FIRMWARE
            }
            return raw.copy(
                backlashMode = backlashMode,
                axisInvertMask = raw.axisInvertMask and AxisInvertMask.VALID_MASK,
                reserved = 0,
                defaultDrawDelayUs = raw.defaultDrawDelayUs.coerceAtLeast(ProtocolContract.MIN_STEP_DELAY_US),
                defaultRapidDelayUs = raw.defaultRapidDelayUs.coerceAtLeast(ProtocolContract.MIN_STEP_DELAY_US),
                defaultZDelayUs = raw.defaultZDelayUs.coerceAtLeast(ProtocolContract.MIN_STEP_DELAY_US),
                zUpPos = zUp,
                zDownPos = zDown,
                zMinPos = zMin.toShort(),
                zMaxPos = zMax.toShort(),
                maxTravelX = raw.maxTravelX.coerceAtMost(32766),
                maxTravelY = raw.maxTravelY.coerceAtMost(32766),
                stepsPerMmXX100 = if (raw.stepsPerMmXX100 == 0) ProtocolContract.DEFAULT_STEPS_PER_MM_X100 else raw.stepsPerMmXX100,
                stepsPerMmYX100 = if (raw.stepsPerMmYX100 == 0) ProtocolContract.DEFAULT_STEPS_PER_MM_X100 else raw.stepsPerMmYX100,
                stepsPerMmZX100 = if (raw.stepsPerMmZX100 == 0) ProtocolContract.DEFAULT_STEPS_PER_MM_X100 else raw.stepsPerMmZX100,
                coilIdleTimeoutMs = raw.coilIdleTimeoutMs.coerceIn(100, 2000)
            )
        }

        fun fixedMmToSteps(fixedMm: Int, stepsPerMmX100: Int): Int {
            val scale = if (stepsPerMmX100 <= 0) ProtocolContract.DEFAULT_STEPS_PER_MM_X100 else stepsPerMmX100
            val numerator = fixedMm.toLong() * scale.toLong()
            val rounded = if (numerator >= 0L) numerator + 5000L else numerator - 5000L
            return (rounded / 10000L).toInt()
        }

        fun stepsToFixedMm(steps: Int, stepsPerMmX100: Int): Short {
            val scale = if (stepsPerMmX100 <= 0) ProtocolContract.DEFAULT_STEPS_PER_MM_X100 else stepsPerMmX100
            val numerator = steps.toLong() * 10000L
            val half = scale.toLong() / 2L
            val rounded = if (numerator >= 0L) numerator + half else numerator - half
            return (rounded / scale.toLong()).coerceIn(-32767L, 32766L).toShort()
        }
    }
}