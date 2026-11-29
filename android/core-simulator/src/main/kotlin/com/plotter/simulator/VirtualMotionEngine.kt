package com.plotter.simulator

import com.plotter.protocol.ErrorCode
import com.plotter.protocol.JogFlags
import com.plotter.protocol.JogPayload
import com.plotter.protocol.MessageCodec
import com.plotter.protocol.MessageDecodeResult
import com.plotter.protocol.MotionCmd
import com.plotter.protocol.MotionFlags
import com.plotter.protocol.MotionPayload
import com.plotter.protocol.PlotterAxis
import com.plotter.protocol.PltFile
import com.plotter.protocol.ProtocolContract
import com.plotter.protocol.StatusFlags
import com.plotter.protocol.SystemAction
import com.plotter.protocol.SystemState
import com.plotter.protocol.TelemetryPayload
import com.plotter.protocol.DownstreamMessage
import kotlin.math.abs
import kotlin.math.roundToInt

class VirtualMotionEngine(
    val mechanics: VirtualMechanics = VirtualMechanics(),
    val inkRecorder: VirtualInkRecorder = VirtualInkRecorder()
) {
    private sealed interface Phase {
        data class Move(
            val targetX: Int,
            val targetY: Int,
            val targetZ: Int,
            val delayUs: Int,
            val seqId: Long,
            val recordInk: Boolean,
            var remainingUs: Long = -1L
        ) : Phase

        data class Dwell(var remainingUs: Long) : Phase
    }

    private data class ActiveExecution(
        val phases: ArrayDeque<Phase>,
        val sourceMotion: MotionPayload? = null,
        val deenergizeOnComplete: Boolean = false,
        val onComplete: (Long) -> Unit = {}
    )

    private sealed interface ImmediateTask {
        data object PenUp : ImmediateTask
        data object PenDown : ImmediateTask
        data class Home(val includeZ: Boolean) : ImmediateTask
        data class PlayJingle(val melodyId: Int) : ImmediateTask
    }

    var state: SystemState = SystemState.IDLE
        private set

    var activeError: ErrorCode = ErrorCode.NONE
        private set

    var lastAckSeq: Long = 0L
        private set

    var activeDelayUs: Int = 0
        private set

    var isOfflineJobActive: Boolean = false
        private set

    var isDryRunActive: Boolean = false
        private set

    private val ringBuffer = ArrayDeque<MotionPayload>(ProtocolContract.RING_BUFFER_CAPACITY)
    private val offlineFrames = ArrayDeque<MotionPayload>()
    private val chiptunes = mutableListOf<ChiptuneEvent>()

    private var activeExec: ActiveExecution? = null
    private var interruptedBlock: MotionPayload? = null
    private var savedPauseStepsZ: Int? = null
    private var pendingJog: JogPayload? = null
    private var pendingImmediate: ImmediateTask? = null

    val freeSlots: Int
        get() = ProtocolContract.RING_BUFFER_CAPACITY - ringBuffer.size

    val chiptuneHistory: List<ChiptuneEvent>
        get() = chiptunes.toList()

    fun recordChiptune(melodyId: Int, nowMs: Long) {
        chiptunes.add(ChiptuneEvent(melodyId, nowMs))
    }

    fun statusFlags(authOk: Boolean): Int {
        var flags = mechanics.coilMask
        if (mechanics.isPenDown) flags = flags or StatusFlags.PEN_DOWN
        if (mechanics.isZeroed) flags = flags or StatusFlags.ZEROED
        if (authOk) flags = flags or StatusFlags.AUTH_OK
        if (isOfflineJobActive) flags = flags or StatusFlags.OFFLINE_JOB
        if (isDryRunActive) flags = flags or StatusFlags.DRY_RUN
        return flags
    }

    fun telemetry(authOk: Boolean): TelemetryPayload = TelemetryPayload(
        lastAckSeq = lastAckSeq,
        currentX = mechanics.currentXFixed,
        currentY = mechanics.currentYFixed,
        currentZ = mechanics.currentZFixed,
        freeSlots = freeSlots,
        state = state,
        errorCode = activeError,
        statusFlags = statusFlags(authOk),
        activeDelayUs = activeDelayUs
    )

    fun enqueueMotion(payload: MotionPayload): ErrorCode {
        if (state != SystemState.STREAMING || isOfflineJobActive) {
            return ErrorCode.INVALID_STATE
        }
        if (ringBuffer.size >= ProtocolContract.RING_BUFFER_CAPACITY) {
            activeError = ErrorCode.BUFFER_OVERRUN
            return ErrorCode.BUFFER_OVERRUN
        }
        ringBuffer.addLast(payload)
        return ErrorCode.NONE
    }

    fun enqueueJog(payload: JogPayload): ErrorCode {
        if (state != SystemState.IDLE) return ErrorCode.INVALID_STATE
        if (payload.stepDelta == 0) return ErrorCode.NONE
        if (pendingJog != null || activeExec != null) return ErrorCode.INVALID_STATE
        pendingJog = payload
        return ErrorCode.NONE
    }

    fun handleSystemAction(action: SystemAction, param: Int, nowMs: Long): ErrorCode = when (action) {
        SystemAction.SET_ZERO -> {
            if (state != SystemState.IDLE) {
                ErrorCode.INVALID_STATE
            } else {
                mechanics.setZero(param)
                ErrorCode.NONE
            }
        }
        SystemAction.HOME -> {
            if (state != SystemState.IDLE || pendingImmediate != null || activeExec != null) {
                ErrorCode.INVALID_STATE
            } else {
                pendingImmediate = ImmediateTask.Home(includeZ = param == 1)
                ErrorCode.NONE
            }
        }
        SystemAction.PAUSE -> {
            if (state != SystemState.STREAMING) {
                ErrorCode.INVALID_STATE
            } else {
                pauseNow(nowMs)
                ErrorCode.NONE
            }
        }
        SystemAction.RESUME -> {
            if (state != SystemState.HOLD_PAUSED) {
                ErrorCode.INVALID_STATE
            } else {
                resumeNow()
                ErrorCode.NONE
            }
        }
        SystemAction.EMERGENCY_STOP -> {
            emergencyStopNow()
            ErrorCode.NONE
        }
        SystemAction.CLEAR_ERROR -> {
            activeError = ErrorCode.NONE
            if (state == SystemState.ERROR || state == SystemState.ESTOP_LATCH) {
                state = SystemState.IDLE
            }
            ErrorCode.NONE
        }
        SystemAction.FLUSH_QUEUE -> {
            if (state != SystemState.IDLE && state != SystemState.HOLD_PAUSED) {
                ErrorCode.INVALID_STATE
            } else {
                ringBuffer.clear()
                interruptedBlock = null
                ErrorCode.NONE
            }
        }
        SystemAction.DEENERGIZE -> {
            if (state != SystemState.IDLE && state != SystemState.HOLD_PAUSED) {
                ErrorCode.INVALID_STATE
            } else {
                mechanics.deenergizeAll()
                ErrorCode.NONE
            }
        }
        SystemAction.PLAY_JINGLE -> {
            if (state != SystemState.IDLE || pendingImmediate != null || activeExec != null) {
                ErrorCode.INVALID_STATE
            } else {
                pendingImmediate = ImmediateTask.PlayJingle(param)
                ErrorCode.NONE
            }
        }
        SystemAction.REQUEST_TELEMETRY -> ErrorCode.NONE
        SystemAction.BEGIN_JOB -> {
            if (state != SystemState.IDLE || activeExec != null) {
                ErrorCode.INVALID_STATE
            } else {
                ringBuffer.clear()
                offlineFrames.clear()
                interruptedBlock = null
                savedPauseStepsZ = null
                lastAckSeq = 0L
                activeError = ErrorCode.NONE
                isOfflineJobActive = false
                isDryRunActive = param == 1
                state = SystemState.STREAMING
                ErrorCode.NONE
            }
        }
        SystemAction.PEN_UP -> {
            if (state != SystemState.IDLE || pendingImmediate != null || activeExec != null) {
                ErrorCode.INVALID_STATE
            } else {
                pendingImmediate = ImmediateTask.PenUp
                ErrorCode.NONE
            }
        }
        SystemAction.PEN_DOWN -> {
            if (state != SystemState.IDLE || pendingImmediate != null || activeExec != null) {
                ErrorCode.INVALID_STATE
            } else {
                pendingImmediate = ImmediateTask.PenDown
                ErrorCode.NONE
            }
        }
    }

    fun startOfflineJob(file: PltFile): Boolean {
        if (state != SystemState.IDLE || activeExec != null) return false
        val motions = mutableListOf<MotionPayload>()
        for (frame in file.frames) {
            when (val decoded = MessageCodec.decodeDownstreamFrame(frame)) {
                is MessageDecodeResult.Success -> {
                    val msg = decoded.message
                    if (msg is DownstreamMessage.Motion) {
                        motions.add(msg.payload)
                    }
                }
                is MessageDecodeResult.Failure,
                is MessageDecodeResult.Unsupported -> return false
            }
        }
        ringBuffer.clear()
        offlineFrames.clear()
        offlineFrames.addAll(motions)
        interruptedBlock = null
        savedPauseStepsZ = null
        lastAckSeq = 0L
        activeError = ErrorCode.NONE
        isDryRunActive = false
        isOfflineJobActive = true
        state = SystemState.STREAMING
        feedOfflineBuffer()
        return true
    }

    fun triggerCommTimeoutPause(nowMs: Long) {
        if (state == SystemState.STREAMING && !isOfflineJobActive) {
            activeError = ErrorCode.COMM_TIMEOUT
            pauseNow(nowMs)
        }
    }

    fun latchSoftLimitError() {
        activeError = ErrorCode.SOFT_LIMIT_EXCEEDED
    }

    fun resetAfterReboot(nowMs: Long) {
        ringBuffer.clear()
        offlineFrames.clear()
        activeExec = null
        interruptedBlock = null
        savedPauseStepsZ = null
        pendingJog = null
        pendingImmediate = null
        lastAckSeq = 0L
        activeDelayUs = 0
        activeError = ErrorCode.NONE
        isOfflineJobActive = false
        isDryRunActive = false
        state = SystemState.IDLE
        recordChiptune(ChiptuneMelody.STARTUP_CHIME.id, nowMs)
    }

    fun tick(elapsedMs: Long, nowMs: Long) {
        require(elapsedMs >= 0L)
        var budgetUs = elapsedMs * 1000L
        var simTimeUs = (nowMs - elapsedMs).coerceAtLeast(0L) * 1000L

        while (true) {
            feedOfflineBuffer()
            if (activeExec == null) {
                startNextTask(simTimeUs / 1000L)
            }
            val exec = activeExec
            if (exec == null) {
                activeDelayUs = 0
                break
            }
            if (exec.phases.isEmpty()) {
                completeExecution(exec, simTimeUs / 1000L)
                continue
            }
            if (budgetUs <= 0L) {
                break
            }
            val consumedUs = advancePhase(exec.phases.first(), budgetUs, simTimeUs / 1000L)
            budgetUs -= consumedUs
            simTimeUs += consumedUs
            if (isPhaseFinished(exec.phases.first())) {
                exec.phases.removeFirst()
                if (exec.phases.isEmpty()) {
                    completeExecution(exec, simTimeUs / 1000L)
                }
            }
        }

        if (activeExec == null) {
            mechanics.checkThermalWatchdog(nowMs)
        }
    }

    private fun pauseNow(nowMs: Long) {
        val current = activeExec
        if (current?.sourceMotion != null) {
            interruptedBlock = current.sourceMotion
        }
        savedPauseStepsZ = mechanics.stepsZ
        val zUpSteps = mechanics.fixedMmToSteps(PlotterAxis.Z, mechanics.config.zUpPos.toInt())
        val dz = zUpSteps - mechanics.stepsZ
        if (dz != 0) {
            mechanics.moveSteps(0, 0, dz, nowMs)
        }
        mechanics.deenergizeAll()
        activeExec = null
        activeDelayUs = 0
        state = SystemState.HOLD_PAUSED
    }

    private fun resumeNow() {
        activeError = ErrorCode.NONE
        state = SystemState.STREAMING
        val restoreZ = savedPauseStepsZ
        savedPauseStepsZ = null
        if (!isDryRunActive && restoreZ != null && restoreZ != mechanics.stepsZ) {
            val phases = ArrayDeque<Phase>()
            phases.addLast(
                Phase.Move(
                    targetX = mechanics.stepsX,
                    targetY = mechanics.stepsY,
                    targetZ = restoreZ,
                    delayUs = mechanics.config.defaultZDelayUs,
                    seqId = 0L,
                    recordInk = false
                )
            )
            if (mechanics.config.penSettleMs > 0) {
                phases.addLast(Phase.Dwell(mechanics.config.penSettleMs.toLong() * 1000L))
            }
            activeExec = ActiveExecution(phases)
        }
    }

    private fun emergencyStopNow() {
        mechanics.deenergizeAll()
        ringBuffer.clear()
        offlineFrames.clear()
        activeExec = null
        interruptedBlock = null
        savedPauseStepsZ = null
        pendingJog = null
        pendingImmediate = null
        isOfflineJobActive = false
        isDryRunActive = false
        activeDelayUs = 0
        state = SystemState.ESTOP_LATCH
    }

    private fun feedOfflineBuffer() {
        if (!isOfflineJobActive || state != SystemState.STREAMING) return
        while (freeSlots > 4 && offlineFrames.isNotEmpty()) {
            ringBuffer.addLast(offlineFrames.removeFirst())
        }
        if (offlineFrames.isEmpty() && ringBuffer.isEmpty() && activeExec == null) {
            isOfflineJobActive = false
            mechanics.deenergizeAll()
            state = SystemState.IDLE
        }
    }

    private fun startNextTask(nowMs: Long) {
        when (state) {
            SystemState.IDLE -> {
                val jog = pendingJog
                if (jog != null) {
                    pendingJog = null
                    activeExec = buildJogExecution(jog)
                    return
                }
                val imm = pendingImmediate
                if (imm != null) {
                    pendingImmediate = null
                    activeExec = buildImmediateExecution(imm, nowMs)
                }
            }
            SystemState.STREAMING -> {
                val block = interruptedBlock?.also { interruptedBlock = null }
                    ?: ringBuffer.removeFirstOrNull()
                    ?: return
                activeExec = buildMotionExecution(block)
            }
            SystemState.BOOTING,
            SystemState.HOLD_PAUSED,
            SystemState.HOMING,
            SystemState.ERROR,
            SystemState.ESTOP_LATCH -> Unit
        }
    }

    private fun buildJogExecution(jog: JogPayload): ActiveExecution {
        val cfg = mechanics.config
        val bypass = (jog.flags and JogFlags.BYPASS_LIMITS) != 0
        val desiredX = mechanics.stepsX + if (jog.axis == PlotterAxis.X) jog.stepDelta else 0
        val desiredY = mechanics.stepsY + if (jog.axis == PlotterAxis.Y) jog.stepDelta else 0
        val desiredZ = mechanics.stepsZ + if (jog.axis == PlotterAxis.Z) jog.stepDelta else 0

        val targetX = clampIfNeeded(PlotterAxis.X, desiredX, bypass)
        val targetY = clampIfNeeded(PlotterAxis.Y, desiredY, bypass)
        val targetZ = clampIfNeeded(PlotterAxis.Z, desiredZ, bypass)

        val defaultDelay = if (jog.axis == PlotterAxis.Z) cfg.defaultZDelayUs else cfg.defaultRapidDelayUs
        val delayUs = resolveDelayUs(jog.stepDelayUs, defaultDelay)
        val phases = ArrayDeque<Phase>().apply {
            addLast(Phase.Move(targetX, targetY, targetZ, delayUs, 0L, recordInk = false))
        }
        return ActiveExecution(phases, deenergizeOnComplete = true)
    }

    private fun buildImmediateExecution(task: ImmediateTask, nowMs: Long): ActiveExecution? {
        val cfg = mechanics.config
        val zUpSteps = mechanics.fixedMmToSteps(PlotterAxis.Z, cfg.zUpPos.toInt())
        val zDownSteps = mechanics.fixedMmToSteps(PlotterAxis.Z, cfg.zDownPos.toInt())
        val settleUs = cfg.penSettleMs.toLong() * 1000L
        return when (task) {
            ImmediateTask.PenUp -> {
                val phases = ArrayDeque<Phase>().apply {
                    addLast(Phase.Move(mechanics.stepsX, mechanics.stepsY, zUpSteps, cfg.defaultZDelayUs, 0L, false))
                    if (settleUs > 0L) addLast(Phase.Dwell(settleUs))
                }
                ActiveExecution(phases, deenergizeOnComplete = true)
            }
            ImmediateTask.PenDown -> {
                val phases = ArrayDeque<Phase>().apply {
                    addLast(Phase.Move(mechanics.stepsX, mechanics.stepsY, zDownSteps, cfg.defaultZDelayUs, 0L, false))
                    if (settleUs > 0L) addLast(Phase.Dwell(settleUs))
                }
                ActiveExecution(phases, deenergizeOnComplete = true)
            }
            is ImmediateTask.Home -> {
                state = SystemState.HOMING
                val phases = ArrayDeque<Phase>().apply {
                    addLast(Phase.Move(mechanics.stepsX, mechanics.stepsY, zUpSteps, cfg.defaultZDelayUs, 0L, false))
                    if (settleUs > 0L) addLast(Phase.Dwell(settleUs))
                    addLast(Phase.Move(0, mechanics.stepsY, zUpSteps, cfg.defaultRapidDelayUs, 0L, false))
                    addLast(Phase.Move(0, 0, zUpSteps, cfg.defaultRapidDelayUs, 0L, false))
                    if (task.includeZ) {
                        addLast(Phase.Move(0, 0, 0, cfg.defaultZDelayUs, 0L, false))
                    }
                }
                ActiveExecution(phases, deenergizeOnComplete = true) {
                    if (state == SystemState.HOMING) {
                        state = SystemState.IDLE
                    }
                }
            }
            is ImmediateTask.PlayJingle -> {
                recordChiptune(task.melodyId, nowMs)
                mechanics.deenergizeAll()
                null
            }
        }
    }

    private fun buildMotionExecution(m: MotionPayload): ActiveExecution {
        val cfg = mechanics.config
        val phases = ArrayDeque<Phase>()
        val zUpSteps = mechanics.fixedMmToSteps(PlotterAxis.Z, cfg.zUpPos.toInt())
        val zDownSteps = mechanics.fixedMmToSteps(PlotterAxis.Z, cfg.zDownPos.toInt())
        val settleUs = cfg.penSettleMs.toLong() * 1000L

        when (m.cmd) {
            MotionCmd.DWELL -> {
                phases.addLast(Phase.Dwell(m.stepDelayUs.toLong() * 1000L))
            }
            MotionCmd.PEN_UP -> {
                val targetZ = resolveZSteps(m.targetZ, zUpSteps)
                phases.addLast(Phase.Move(mechanics.stepsX, mechanics.stepsY, targetZ, resolveDelayUs(m.stepDelayUs, cfg.defaultZDelayUs), m.seqId, false))
                if (settleUs > 0L) phases.addLast(Phase.Dwell(settleUs))
            }
            MotionCmd.PEN_DOWN -> {
                val targetZ = if (isDryRunActive) zUpSteps else resolveZSteps(m.targetZ, zDownSteps)
                phases.addLast(Phase.Move(mechanics.stepsX, mechanics.stepsY, targetZ, resolveDelayUs(m.stepDelayUs, cfg.defaultZDelayUs), m.seqId, false))
                if (settleUs > 0L) phases.addLast(Phase.Dwell(settleUs))
            }
            MotionCmd.LINEAR_MOVE,
            MotionCmd.RAPID_MOVE -> {
                val targetX = resolveAxisSteps(PlotterAxis.X, m.targetX, mechanics.stepsX)
                val targetY = resolveAxisSteps(PlotterAxis.Y, m.targetY, mechanics.stepsY)
                val defaultZ = if (m.cmd == MotionCmd.RAPID_MOVE) zUpSteps else zDownSteps
                val targetZ = if (isDryRunActive) zUpSteps else resolveZSteps(m.targetZ, defaultZ)
                val defaultDelay = if (m.cmd == MotionCmd.RAPID_MOVE) cfg.defaultRapidDelayUs else cfg.defaultDrawDelayUs
                val delayUs = resolveDelayUs(m.stepDelayUs, defaultDelay)
                val zFirst = (m.flags and MotionFlags.Z_FIRST) != 0

                if (zFirst && targetZ != mechanics.stepsZ) {
                    phases.addLast(Phase.Move(mechanics.stepsX, mechanics.stepsY, targetZ, cfg.defaultZDelayUs, m.seqId, false))
                    phases.addLast(Phase.Move(targetX, targetY, targetZ, delayUs, m.seqId, true))
                } else {
                    phases.addLast(Phase.Move(targetX, targetY, targetZ, delayUs, m.seqId, true))
                }
            }
        }

        val isEndJob = (m.flags and MotionFlags.END_JOB) != 0
        if (isEndJob) {
            phases.addLast(Phase.Move(Int.MIN_VALUE, Int.MIN_VALUE, zUpSteps, cfg.defaultZDelayUs, m.seqId, false))
            if (settleUs > 0L) phases.addLast(Phase.Dwell(settleUs))
            phases.addLast(Phase.Move(0, Int.MIN_VALUE, zUpSteps, cfg.defaultRapidDelayUs, m.seqId, false))
            phases.addLast(Phase.Move(0, 0, zUpSteps, cfg.defaultRapidDelayUs, m.seqId, false))
        }

        return ActiveExecution(
            phases = phases,
            sourceMotion = m,
            deenergizeOnComplete = isEndJob
        ) { completeMs ->
            lastAckSeq = m.seqId
            if (isEndJob) {
                isOfflineJobActive = false
                isDryRunActive = false
                recordChiptune(ChiptuneMelody.JOB_COMPLETE.id, completeMs)
                state = SystemState.IDLE
            }
        }
    }

    private fun advancePhase(phase: Phase, budgetUs: Long, nowMs: Long): Long = when (phase) {
        is Phase.Dwell -> {
            activeDelayUs = 0
            val consumed = minOf(budgetUs, phase.remainingUs)
            phase.remainingUs -= consumed
            consumed
        }
        is Phase.Move -> {
            val resolvedTargetX = if (phase.targetX == Int.MIN_VALUE) mechanics.stepsX else phase.targetX
            val resolvedTargetY = if (phase.targetY == Int.MIN_VALUE) mechanics.stepsY else phase.targetY
            val dx = resolvedTargetX - mechanics.stepsX
            val dy = resolvedTargetY - mechanics.stepsY
            val dz = phase.targetZ - mechanics.stepsZ
            val remainingSteps = maxOf(abs(dx), abs(dy), abs(dz))
            if (remainingSteps == 0) {
                phase.remainingUs = 0L
                0L
            } else {
                val totalNeededUs = if (phase.remainingUs < 0L) {
                    remainingSteps.toLong() * phase.delayUs.toLong()
                } else {
                    phase.remainingUs
                }
                activeDelayUs = phase.delayUs
                val prevXFixed = mechanics.currentXFixed
                val prevYFixed = mechanics.currentYFixed
                if (budgetUs >= totalNeededUs) {
                    mechanics.moveSteps(dx, dy, dz, nowMs)
                    if (phase.recordInk) {
                        inkRecorder.record(
                            prevXFixed,
                            prevYFixed,
                            mechanics.currentXFixed,
                            mechanics.currentYFixed,
                            mechanics.currentZFixed,
                            mechanics.isPenDown && !isDryRunActive,
                            phase.seqId
                        )
                    }
                    phase.remainingUs = 0L
                    totalNeededUs
                } else {
                    val fraction = budgetUs.toDouble() / totalNeededUs.toDouble()
                    val stepX = (dx * fraction).roundToInt()
                    val stepY = (dy * fraction).roundToInt()
                    val stepZ = (dz * fraction).roundToInt()
                    if (stepX != 0 || stepY != 0 || stepZ != 0) {
                        mechanics.moveSteps(stepX, stepY, stepZ, nowMs)
                        if (phase.recordInk) {
                            inkRecorder.record(
                                prevXFixed,
                                prevYFixed,
                                mechanics.currentXFixed,
                                mechanics.currentYFixed,
                                mechanics.currentZFixed,
                                mechanics.isPenDown && !isDryRunActive,
                                phase.seqId
                            )
                        }
                    }
                    phase.remainingUs = totalNeededUs - budgetUs
                    budgetUs
                }
            }
        }
    }

    private fun isPhaseFinished(phase: Phase): Boolean = when (phase) {
        is Phase.Dwell -> phase.remainingUs <= 0L
        is Phase.Move -> phase.remainingUs == 0L
    }

    private fun completeExecution(exec: ActiveExecution, nowMs: Long) {
        activeExec = null
        activeDelayUs = 0
        if (exec.deenergizeOnComplete) {
            mechanics.deenergizeAll()
        }
        exec.onComplete(nowMs)
    }

    private fun clampIfNeeded(axis: PlotterAxis, desiredSteps: Int, bypass: Boolean): Int {
        if (bypass) return desiredSteps
        val (clamped, exceeded) = mechanics.clampTargetSteps(axis, desiredSteps)
        if (exceeded) {
            activeError = ErrorCode.SOFT_LIMIT_EXCEEDED
        }
        return clamped
    }

    private fun resolveAxisSteps(axis: PlotterAxis, targetFixed: Short, currentSteps: Int): Int {
        if (targetFixed == ProtocolContract.COORD_UNCHANGED) return currentSteps
        return clampIfNeeded(axis, mechanics.fixedMmToSteps(axis, targetFixed.toInt()), bypass = false)
    }

    private fun resolveZSteps(targetFixed: Short, defaultSteps: Int): Int {
        val desired = when (targetFixed) {
            ProtocolContract.COORD_UNCHANGED -> mechanics.stepsZ
            ProtocolContract.Z_USE_DEFAULT -> defaultSteps
            else -> mechanics.fixedMmToSteps(PlotterAxis.Z, targetFixed.toInt())
        }
        return clampIfNeeded(PlotterAxis.Z, desired, bypass = false)
    }

    private fun resolveDelayUs(requested: Int, fallback: Int): Int =
        (if (requested == 0) fallback else requested).coerceAtLeast(ProtocolContract.MIN_STEP_DELAY_US)
}