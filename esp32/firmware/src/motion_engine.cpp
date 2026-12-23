#include "motion_engine.h"
#include "board_config.h"
#include "chiptune_audio.h"
#include "machine_state.h"
#include "stepper_driver.h"
#include <algorithm>
#include <cmath>
#include <cstdlib>
#include <esp_rom_sys.h>
#include <esp_timer.h>
#include <freertos/FreeRTOS.h>
#include <freertos/task.h>

namespace plotter {

MotionEngine gMotionEngine;

void MotionEngine::startTask() {
    xTaskCreatePinnedToCore(
        MotionEngine::taskEntryPoint,
        "MotionCore1",
        6144U,
        this,
        12U,
        nullptr,
        CORE_REALTIME_MOTION
    );
}

void MotionEngine::triggerEmergencyStopImmediate() {
    gMachine.estopRequested.store(true, std::memory_order_release);
    gMachine.calAbortRequested.store(true, std::memory_order_release);
    gStepperDriver.deenergizeAll();
    gMachine.systemState.store(PLOTTER_STATE_ESTOP_LATCH, std::memory_order_release);
}

bool MotionEngine::requestSafeReturnHome(bool homeZToZero) {
    if (gMachine.systemState.load(std::memory_order_acquire) != PLOTTER_STATE_IDLE) {
        return false;
    }
    return gMachine.submitImmediateTask(
        homeZToZero ? ImmediateMotionTask::HOME_XYZ : ImmediateMotionTask::HOME_XY,
        0U
    );
}

bool MotionEngine::requestSafeMoveToMm(
    float xMm,
    float yMm,
    uint16_t stepDelayUs,
    bool bypassSoftLimits
) {
    if (gMachine.systemState.load(std::memory_order_acquire) != PLOTTER_STATE_IDLE) {
        return false;
    }
    const float clampedXMm = std::clamp(xMm, -327.67f, 327.66f);
    const float clampedYMm = std::clamp(yMm, -327.67f, 327.66f);
    const int16_t fixedX = static_cast<int16_t>(std::lround(clampedXMm * 100.0f));
    const int16_t fixedY = static_cast<int16_t>(std::lround(clampedYMm * 100.0f));

    MoveToRequest req{};
    req.targetStepsX = gMachine.fixedMmToSteps(PLOTTER_AXIS_X, fixedX);
    req.targetStepsY = gMachine.fixedMmToSteps(PLOTTER_AXIS_Y, fixedY);
    req.stepDelayUs = stepDelayUs;
    req.bypassSoftLimits = bypassSoftLimits;
    return gMachine.submitMoveToRequest(req);
}

bool MotionEngine::requestSafeMoveToSteps(
    int32_t targetStepsX,
    int32_t targetStepsY,
    uint16_t stepDelayUs,
    bool bypassSoftLimits
) {
    if (gMachine.systemState.load(std::memory_order_acquire) != PLOTTER_STATE_IDLE) {
        return false;
    }
    MoveToRequest req{};
    req.targetStepsX = targetStepsX;
    req.targetStepsY = targetStepsY;
    req.stepDelayUs = stepDelayUs;
    req.bypassSoftLimits = bypassSoftLimits;
    return gMachine.submitMoveToRequest(req);
}

void MotionEngine::taskEntryPoint(void* parameter) {
    static_cast<MotionEngine*>(parameter)->runLoop();
}

void MotionEngine::runLoop() {
    uint8_t burstCount = 0U;
    for (;;) {
        handleControlRequests();

        bool executedStreamBlock = false;
        const uint8_t state = gMachine.systemState.load(std::memory_order_acquire);
        if (state == PLOTTER_STATE_IDLE) {
            handleImmediateTasks();
            handlePendingJog();
            handlePendingMoveTo();
        } else if (state == PLOTTER_STATE_CALIBRATING) {
            handleCalibrationLoop();
        } else if (state == PLOTTER_STATE_STREAMING) {
            if (hasInterruptedBlock || !gMachine.motionQueue.isEmpty()) {
                executeQueuedBlock();
                executedStreamBlock = true;
            }
        }

        if (executedStreamBlock) {
            ++burstCount;
            if (burstCount >= 16U) {
                burstCount = 0U;
                vTaskDelay(1);
            }
        } else {
            burstCount = 0U;
            const PlotterConfigPayload cfg = gMachine.copyConfig();
            gStepperDriver.enforceThermalWatchdog(cfg.coil_idle_timeout_ms);
            gMachine.activeStepDelayUs.store(0U, std::memory_order_relaxed);
            vTaskDelay(1);
        }
    }
}

void MotionEngine::handleControlRequests() {
    if (gMachine.estopRequested.load(std::memory_order_acquire)) {
        handleEmergencyStop();
    }
    if (gMachine.resetDirX.exchange(false, std::memory_order_acq_rel)) {
        lastMotionDirectionX = 0;
    }
    if (gMachine.resetDirY.exchange(false, std::memory_order_acq_rel)) {
        lastMotionDirectionY = 0;
    }
    if (gMachine.flushQueueRequested.load(std::memory_order_acquire)) {
        gMachine.motionQueue.drainByConsumer();
        hasInterruptedBlock = false;
        gMachine.flushQueueRequested.store(false, std::memory_order_release);
    }
    if (gMachine.pauseRequested.load(std::memory_order_acquire)) {
        handlePauseTransition();
    }
    if (gMachine.resumeRequested.load(std::memory_order_acquire)) {
        handleResumeTransition();
    }
}

void MotionEngine::handleEmergencyStop() {
    gStepperDriver.deenergizeAll();
    gMachine.motionQueue.drainByConsumer();
    gMachine.pauseRequested.store(false, std::memory_order_release);
    gMachine.resumeRequested.store(false, std::memory_order_release);
    gMachine.calAbortRequested.store(false, std::memory_order_release);
    gMachine.calStepPending.store(false, std::memory_order_release);
    gMachine.calStepReady.store(false, std::memory_order_release);
    gMachine.calActive.store(false, std::memory_order_release);
    gMachine.isOfflineJobActive.store(false, std::memory_order_release);
    gMachine.isDryRunActive.store(false, std::memory_order_release);
    gMachine.systemState.store(PLOTTER_STATE_ESTOP_LATCH, std::memory_order_release);
    gMachine.estopRequested.store(false, std::memory_order_release);
    lastMotionDirectionX = 0;
    lastMotionDirectionY = 0;
    hasSavedPauseZ = false;
    hasInterruptedBlock = false;
}

void MotionEngine::handleCalibrationLoop() {
    if (gMachine.calAbortRequested.load(std::memory_order_acquire)) {
        const bool hadSteps = gMachine.calStepSeq.load(std::memory_order_acquire) > 0U;
        gMachine.calAbortRequested.store(false, std::memory_order_release);
        gMachine.calStepPending.store(false, std::memory_order_release);
        gMachine.calStepReady.store(false, std::memory_order_release);
        gMachine.calActive.store(false, std::memory_order_release);
        calBacklashForward = true;
        lastMotionDirectionX = 0;
        lastMotionDirectionY = 0;
        if (hadSteps) {
            gMachine.isZeroed.store(false, std::memory_order_release);
        }
        gStepperDriver.deenergizeAll();
        if (!gMachine.estopRequested.load(std::memory_order_acquire)) {
            gMachine.systemState.store(PLOTTER_STATE_IDLE, std::memory_order_release);
        }
        return;
    }

    if (!gMachine.calStepPending.exchange(false, std::memory_order_acq_rel)) {
        return;
    }

    if (gMachine.calStepSeq.load(std::memory_order_acquire) == 0U) {
        calBacklashForward = true;
    }
    const uint8_t mode = gMachine.calMode.load(std::memory_order_acquire);
    int32_t curX = gMachine.currentStepsX.load(std::memory_order_relaxed);
    int32_t curY = gMachine.currentStepsY.load(std::memory_order_relaxed);

    bool moved = true;
    if (mode == PLOTTER_CAL_PROBE_POS_X) {
        const int32_t target = std::clamp(curX + CAL_PROBE_STEP_DELTA, -CAL_MAX_ABS_STEPS, CAL_MAX_ABS_STEPS);
        moved = stepSingleAxisToTarget(PLOTTER_AXIS_X, target, CAL_PROBE_DELAY_US, true, false);
    } else if (mode == PLOTTER_CAL_PROBE_NEG_X) {
        const int32_t target = std::clamp(curX - CAL_PROBE_STEP_DELTA, -CAL_MAX_ABS_STEPS, CAL_MAX_ABS_STEPS);
        moved = stepSingleAxisToTarget(PLOTTER_AXIS_X, target, CAL_PROBE_DELAY_US, true, false);
    } else if (mode == PLOTTER_CAL_PROBE_POS_Y) {
        const int32_t target = std::clamp(curY + CAL_PROBE_STEP_DELTA, -CAL_MAX_ABS_STEPS, CAL_MAX_ABS_STEPS);
        moved = stepSingleAxisToTarget(PLOTTER_AXIS_Y, target, CAL_PROBE_DELAY_US, true, false);
    } else if (mode == PLOTTER_CAL_PROBE_NEG_Y) {
        const int32_t target = std::clamp(curY - CAL_PROBE_STEP_DELTA, -CAL_MAX_ABS_STEPS, CAL_MAX_ABS_STEPS);
        moved = stepSingleAxisToTarget(PLOTTER_AXIS_Y, target, CAL_PROBE_DELAY_US, true, false);
    } else if (mode == PLOTTER_CAL_PROBE_BACKLASH_X) {
        const int32_t delta = calBacklashForward ? CAL_BACKLASH_STEP_DELTA : -CAL_BACKLASH_STEP_DELTA;
        calBacklashForward = !calBacklashForward;
        const int32_t target = std::clamp(curX + delta, -CAL_MAX_ABS_STEPS, CAL_MAX_ABS_STEPS);
        moved = stepSingleAxisToTarget(PLOTTER_AXIS_X, target, CAL_PROBE_DELAY_US, true, false);
    } else if (mode == PLOTTER_CAL_PROBE_BACKLASH_Y) {
        const int32_t delta = calBacklashForward ? CAL_BACKLASH_STEP_DELTA : -CAL_BACKLASH_STEP_DELTA;
        calBacklashForward = !calBacklashForward;
        const int32_t target = std::clamp(curY + delta, -CAL_MAX_ABS_STEPS, CAL_MAX_ABS_STEPS);
        moved = stepSingleAxisToTarget(PLOTTER_AXIS_Y, target, CAL_PROBE_DELAY_US, true, false);
    }

    gStepperDriver.deenergizeAll();
    if (moved && !gMachine.calAbortRequested.load(std::memory_order_acquire) &&
        !gMachine.estopRequested.load(std::memory_order_acquire)) {
        gMachine.calStepSeq.fetch_add(1U, std::memory_order_release);
        gMachine.calStepReady.store(true, std::memory_order_release);
    }
}

void MotionEngine::handlePauseTransition() {
    gMachine.pauseRequested.store(false, std::memory_order_release);
    const uint8_t state = gMachine.systemState.load(std::memory_order_acquire);
    if (state != PLOTTER_STATE_STREAMING) {
        return;
    }
    const PlotterConfigPayload cfg = gMachine.copyConfig();
    savedPauseStepsZ = gMachine.currentStepsZ.load(std::memory_order_relaxed);
    hasSavedPauseZ = true;
    const int32_t liftSteps = gMachine.fixedMmToSteps(PLOTTER_AXIS_Z, cfg.z_up_pos);
    if (!stepSingleAxisToTarget(PLOTTER_AXIS_Z, liftSteps, cfg.default_z_delay_us, false)) {
        return;
    }
    gStepperDriver.deenergizeAll();
    if (!gMachine.estopRequested.load(std::memory_order_acquire)) {
        gMachine.systemState.store(PLOTTER_STATE_HOLD_PAUSED, std::memory_order_release);
    }
}

void MotionEngine::handleResumeTransition() {
    gMachine.resumeRequested.store(false, std::memory_order_release);
    if (gMachine.systemState.load(std::memory_order_acquire) != PLOTTER_STATE_HOLD_PAUSED) {
        return;
    }
    if (hasSavedPauseZ && !gMachine.isDryRunActive.load(std::memory_order_acquire)) {
        const PlotterConfigPayload cfg = gMachine.copyConfig();
        if (!stepSingleAxisToTarget(PLOTTER_AXIS_Z, savedPauseStepsZ, cfg.default_z_delay_us, false) ||
            !dwellMillisecondsInterruptible(cfg.pen_settle_ms, false)) {
            return;
        }
    }
    hasSavedPauseZ = false;
    if (!gMachine.estopRequested.load(std::memory_order_acquire)) {
        gMachine.systemState.store(PLOTTER_STATE_STREAMING, std::memory_order_release);
    }
}

bool MotionEngine::safeReturnHome(const PlotterConfigPayload& cfg, bool homeZToZero) {
    return safeMoveToSteps(cfg, 0, 0, cfg.default_rapid_delay_us, false, homeZToZero);
}

bool MotionEngine::safeMoveToSteps(
    const PlotterConfigPayload& cfg,
    int32_t targetStepsX,
    int32_t targetStepsY,
    uint16_t stepDelayUs,
    bool bypassSoftLimits,
    bool homeZToZero
) {
    const int32_t safeX = bypassSoftLimits
        ? targetStepsX
        : clampStepsWithSoftLimitFlag(PLOTTER_AXIS_X, targetStepsX);
    const int32_t safeY = bypassSoftLimits
        ? targetStepsY
        : clampStepsWithSoftLimitFlag(PLOTTER_AXIS_Y, targetStepsY);
    const uint16_t moveDelay = (stepDelayUs == 0U)
        ? cfg.default_rapid_delay_us
        : std::max<uint16_t>(stepDelayUs, PLOTTER_MIN_STEP_DELAY_US);

    const int32_t liftZ = gMachine.fixedMmToSteps(PLOTTER_AXIS_Z, cfg.z_up_pos);
    bool ok = stepSingleAxisToTarget(PLOTTER_AXIS_Z, liftZ, cfg.default_z_delay_us, false) &&
              dwellMillisecondsInterruptible(cfg.pen_settle_ms, false);

    if (ok) {
        ok = stepSingleAxisToTarget(PLOTTER_AXIS_X, safeX, moveDelay, false);
    }
    if (ok) {
        ok = stepSingleAxisToTarget(PLOTTER_AXIS_Y, safeY, moveDelay, false);
    }
    if (ok && homeZToZero) {
        ok = stepSingleAxisToTarget(PLOTTER_AXIS_Z, 0, cfg.default_z_delay_us, false);
    }

    gStepperDriver.deenergizeAll();
    return ok;
}

void MotionEngine::handleImmediateTasks() {
    ImmediateMotionTask task = ImmediateMotionTask::NONE;
    uint8_t param = 0U;
    if (!gMachine.takePendingImmediateTask(task, param)) {
        return;
    }

    const PlotterConfigPayload cfg = gMachine.copyConfig();
    if (task == ImmediateMotionTask::PEN_UP) {
        const int32_t targetZ = gMachine.fixedMmToSteps(PLOTTER_AXIS_Z, cfg.z_up_pos);
        stepSingleAxisToTarget(PLOTTER_AXIS_Z, targetZ, cfg.default_z_delay_us, true);
        dwellMillisecondsInterruptible(cfg.pen_settle_ms);
        gStepperDriver.deenergizeAll();
    } else if (task == ImmediateMotionTask::PEN_DOWN) {
        const int32_t targetZ = gMachine.fixedMmToSteps(PLOTTER_AXIS_Z, cfg.z_down_pos);
        stepSingleAxisToTarget(PLOTTER_AXIS_Z, targetZ, cfg.default_z_delay_us, true);
        dwellMillisecondsInterruptible(cfg.pen_settle_ms);
        gStepperDriver.deenergizeAll();
    } else if (task == ImmediateMotionTask::HOME_XY || task == ImmediateMotionTask::HOME_XYZ) {
        gMachine.systemState.store(PLOTTER_STATE_HOMING, std::memory_order_release);
        const bool ok = safeReturnHome(cfg, task == ImmediateMotionTask::HOME_XYZ);
        if (ok && !gMachine.estopRequested.load(std::memory_order_acquire) &&
            gMachine.systemState.load(std::memory_order_acquire) == PLOTTER_STATE_HOMING) {
            gMachine.systemState.store(PLOTTER_STATE_IDLE, std::memory_order_release);
        }
    } else if (task == ImmediateMotionTask::PLAY_JINGLE) {
        playChiptuneMelody(param);
    }
}

void MotionEngine::handlePendingJog() {
    JogRequest jog{};
    if (!gMachine.takePendingJogRequest(jog)) {
        return;
    }
    if (jog.axis > static_cast<uint8_t>(PLOTTER_AXIS_Z) || jog.stepDelta == 0) {
        return;
    }

    const PlotterAxis axis = static_cast<PlotterAxis>(jog.axis);
    const PlotterConfigPayload cfg = gMachine.copyConfig();
    int32_t current = 0;
    if (axis == PLOTTER_AXIS_X) current = gMachine.currentStepsX.load(std::memory_order_relaxed);
    else if (axis == PLOTTER_AXIS_Y) current = gMachine.currentStepsY.load(std::memory_order_relaxed);
    else current = gMachine.currentStepsZ.load(std::memory_order_relaxed);

    int32_t target = current + jog.stepDelta;
    if (!jog.bypassSoftLimits) {
        target = clampStepsWithSoftLimitFlag(axis, target);
    }

    const uint16_t defaultDelay = (axis == PLOTTER_AXIS_Z) ? cfg.default_z_delay_us : cfg.default_rapid_delay_us;
    const uint16_t delayUs = (jog.stepDelayUs == 0U)
        ? defaultDelay
        : std::max<uint16_t>(jog.stepDelayUs, PLOTTER_MIN_STEP_DELAY_US);

    stepSingleAxisToTarget(axis, target, delayUs, true);
    gStepperDriver.deenergizeAll();
}

void MotionEngine::handlePendingMoveTo() {
    MoveToRequest req{};
    if (!gMachine.takePendingMoveToRequest(req)) {
        return;
    }

    gMachine.systemState.store(PLOTTER_STATE_HOMING, std::memory_order_release);
    const PlotterConfigPayload cfg = gMachine.copyConfig();
    const bool ok = safeMoveToSteps(
        cfg,
        req.targetStepsX,
        req.targetStepsY,
        req.stepDelayUs,
        req.bypassSoftLimits,
        false
    );
    if (ok && !gMachine.estopRequested.load(std::memory_order_acquire) &&
        gMachine.systemState.load(std::memory_order_acquire) == PLOTTER_STATE_HOMING) {
        gMachine.systemState.store(PLOTTER_STATE_IDLE, std::memory_order_release);
    }
}

void MotionEngine::finalizeCompletedJob(const PlotterConfigPayload& cfg) {
    const bool ok = safeReturnHome(cfg, false);
    if (ok && !gMachine.estopRequested.load(std::memory_order_acquire)) {
        playChiptuneMelody(static_cast<uint8_t>(ChiptuneMelody::JOB_COMPLETE));
    }
    gMachine.isOfflineJobActive.store(false, std::memory_order_release);
    gMachine.isDryRunActive.store(false, std::memory_order_release);
    if (ok && !gMachine.estopRequested.load(std::memory_order_acquire) &&
        gMachine.systemState.load(std::memory_order_acquire) == PLOTTER_STATE_STREAMING) {
        gMachine.systemState.store(PLOTTER_STATE_IDLE, std::memory_order_release);
    }
}

void MotionEngine::executeQueuedBlock() {
    MotionBlock block{};
    if (hasInterruptedBlock) {
        block = interruptedBlock;
        hasInterruptedBlock = false;
    } else if (!gMachine.motionQueue.tryPop(block)) {
        return;
    }

    struct ExecutionGuard {
        ExecutionGuard() { gMachine.isExecutingBlock.store(true, std::memory_order_release); }
        ~ExecutionGuard() { gMachine.isExecutingBlock.store(false, std::memory_order_release); }
    } executionGuard;

    const PlotterConfigPayload cfg = gMachine.copyConfig();
    const bool dryRun = gMachine.isDryRunActive.load(std::memory_order_acquire);

    if (block.cmd == PLOTTER_MOTION_DWELL) {
        if (!dwellMillisecondsInterruptible(block.stepDelayUs, true)) {
            if (!gMachine.estopRequested.load(std::memory_order_acquire) &&
                gMachine.pauseRequested.load(std::memory_order_acquire)) {
                interruptedBlock = block;
                hasInterruptedBlock = true;
            }
            return;
        }
        gMachine.lastCompletedSeqId.store(block.seqId, std::memory_order_release);
        if ((block.flags & PLOTTER_MFLAG_END_JOB) != 0U) {
            finalizeCompletedJob(cfg);
        }
        return;
    }

    int32_t targetX = gMachine.currentStepsX.load(std::memory_order_relaxed);
    int32_t targetY = gMachine.currentStepsY.load(std::memory_order_relaxed);
    int32_t targetZ = gMachine.currentStepsZ.load(std::memory_order_relaxed);

    if (block.cmd == PLOTTER_MOTION_PEN_UP) {
        const int16_t zMm = (block.targetZ == PLOTTER_Z_USE_DEFAULT || block.targetZ == PLOTTER_COORD_UNCHANGED)
            ? cfg.z_up_pos
            : block.targetZ;
        targetZ = clampStepsWithSoftLimitFlag(PLOTTER_AXIS_Z, gMachine.fixedMmToSteps(PLOTTER_AXIS_Z, zMm));
    } else if (block.cmd == PLOTTER_MOTION_PEN_DOWN) {
        const int16_t requestedZ = (block.targetZ == PLOTTER_Z_USE_DEFAULT || block.targetZ == PLOTTER_COORD_UNCHANGED)
            ? cfg.z_down_pos
            : block.targetZ;
        const int16_t effectiveZ = dryRun ? cfg.z_up_pos : requestedZ;
        targetZ = clampStepsWithSoftLimitFlag(PLOTTER_AXIS_Z, gMachine.fixedMmToSteps(PLOTTER_AXIS_Z, effectiveZ));
    } else {
        if (block.targetX != PLOTTER_COORD_UNCHANGED) {
            targetX = clampStepsWithSoftLimitFlag(PLOTTER_AXIS_X, gMachine.fixedMmToSteps(PLOTTER_AXIS_X, block.targetX));
        }
        if (block.targetY != PLOTTER_COORD_UNCHANGED) {
            targetY = clampStepsWithSoftLimitFlag(PLOTTER_AXIS_Y, gMachine.fixedMmToSteps(PLOTTER_AXIS_Y, block.targetY));
        }
        if (block.targetZ != PLOTTER_COORD_UNCHANGED) {
            int16_t zMm = block.targetZ;
            if (zMm == PLOTTER_Z_USE_DEFAULT) {
                zMm = (block.cmd == PLOTTER_MOTION_RAPID_MOVE) ? cfg.z_up_pos : cfg.z_down_pos;
            }
            if (dryRun) {
                zMm = cfg.z_up_pos;
            }
            targetZ = clampStepsWithSoftLimitFlag(PLOTTER_AXIS_Z, gMachine.fixedMmToSteps(PLOTTER_AXIS_Z, zMm));
        }
    }

    const uint16_t delayUs = resolveEffectiveDelayUs(block.cmd, block.stepDelayUs);
    bool completed = true;

    if (block.cmd == PLOTTER_MOTION_PEN_UP || block.cmd == PLOTTER_MOTION_PEN_DOWN) {
        completed = stepSingleAxisToTarget(PLOTTER_AXIS_Z, targetZ, delayUs, true);
        if (completed) {
            completed = dwellMillisecondsInterruptible(cfg.pen_settle_ms, true);
        }
    } else if ((block.flags & PLOTTER_MFLAG_Z_FIRST) != 0U) {
        completed = stepSingleAxisToTarget(PLOTTER_AXIS_Z, targetZ, cfg.default_z_delay_us, true);
        if (completed) {
            const int32_t dx = targetX - gMachine.currentStepsX.load(std::memory_order_relaxed);
            const int32_t dy = targetY - gMachine.currentStepsY.load(std::memory_order_relaxed);
            completed = stepCoordinatedLine(dx, dy, 0, delayUs);
        }
    } else {
        const int32_t dx = targetX - gMachine.currentStepsX.load(std::memory_order_relaxed);
        const int32_t dy = targetY - gMachine.currentStepsY.load(std::memory_order_relaxed);
        const int32_t dz = targetZ - gMachine.currentStepsZ.load(std::memory_order_relaxed);
        completed = stepCoordinatedLine(dx, dy, dz, delayUs);
    }

    if (!completed) {
        if (!gMachine.estopRequested.load(std::memory_order_acquire) &&
            gMachine.pauseRequested.load(std::memory_order_acquire)) {
            interruptedBlock = block;
            hasInterruptedBlock = true;
        }
        return;
    }

    gMachine.lastCompletedSeqId.store(block.seqId, std::memory_order_release);

    if ((block.flags & PLOTTER_MFLAG_END_JOB) != 0U) {
        finalizeCompletedJob(cfg);
    }
}

bool MotionEngine::stepCoordinatedLine(int32_t deltaX, int32_t deltaY, int32_t deltaZ, uint16_t stepDelayUs) {
    const int32_t countX = std::abs(deltaX);
    const int32_t countY = std::abs(deltaY);
    const int32_t countZ = std::abs(deltaZ);
    const int32_t maxSteps = std::max(countX, std::max(countY, countZ));
    if (maxSteps == 0) {
        return true;
    }

    const int8_t dirX = (deltaX > 0) ? 1 : ((deltaX < 0) ? -1 : 0);
    const int8_t dirY = (deltaY > 0) ? 1 : ((deltaY < 0) ? -1 : 0);
    const int8_t dirZ = (deltaZ > 0) ? 1 : ((deltaZ < 0) ? -1 : 0);

    if (dirX != 0) injectBacklashIfReversed(PLOTTER_AXIS_X, dirX, stepDelayUs);
    if (dirY != 0) injectBacklashIfReversed(PLOTTER_AXIS_Y, dirY, stepDelayUs);

    const PlotterConfigPayload cfg = gMachine.copyConfig();
    gMachine.activeStepDelayUs.store(stepDelayUs, std::memory_order_relaxed);

    int32_t errX = maxSteps / 2;
    int32_t errY = maxSteps / 2;
    int32_t errZ = maxSteps / 2;
    uint32_t yieldCounter = 0U;

    for (int32_t step = 0; step < maxSteps; ++step) {
        if (gMachine.estopRequested.load(std::memory_order_acquire) ||
            gMachine.pauseRequested.load(std::memory_order_acquire)) {
            return false;
        }

        errX -= countX;
        if (errX < 0) {
            errX += maxSteps;
            gStepperDriver.stepLogicalAxis(PLOTTER_AXIS_X, dirX, cfg.axis_invert_mask);
            gMachine.currentStepsX.fetch_add(dirX, std::memory_order_relaxed);
        }

        errY -= countY;
        if (errY < 0) {
            errY += maxSteps;
            gStepperDriver.stepLogicalAxis(PLOTTER_AXIS_Y, dirY, cfg.axis_invert_mask);
            gMachine.currentStepsY.fetch_add(dirY, std::memory_order_relaxed);
        }

        errZ -= countZ;
        if (errZ < 0) {
            errZ += maxSteps;
            gStepperDriver.stepLogicalAxis(PLOTTER_AXIS_Z, dirZ, cfg.axis_invert_mask);
            gMachine.currentStepsZ.fetch_add(dirZ, std::memory_order_relaxed);
        }

        waitStepInterval(stepDelayUs, yieldCounter);
    }

    return true;
}

bool MotionEngine::stepSingleAxisToTarget(
    PlotterAxis axis,
    int32_t targetSteps,
    uint16_t stepDelayUs,
    bool allowInterrupt,
    bool applyBacklash
) {
    int32_t current = 0;
    if (axis == PLOTTER_AXIS_X) current = gMachine.currentStepsX.load(std::memory_order_relaxed);
    else if (axis == PLOTTER_AXIS_Y) current = gMachine.currentStepsY.load(std::memory_order_relaxed);
    else current = gMachine.currentStepsZ.load(std::memory_order_relaxed);

    const int32_t delta = targetSteps - current;
    if (delta == 0) {
        return true;
    }

    const int8_t dir = (delta > 0) ? 1 : -1;
    const int32_t stepCount = std::abs(delta);
    const uint16_t effectiveDelay = std::max<uint16_t>(stepDelayUs, PLOTTER_MIN_STEP_DELAY_US);

    if (applyBacklash && (axis == PLOTTER_AXIS_X || axis == PLOTTER_AXIS_Y)) {
        injectBacklashIfReversed(axis, dir, effectiveDelay);
    }

    const PlotterConfigPayload cfg = gMachine.copyConfig();
    gMachine.activeStepDelayUs.store(effectiveDelay, std::memory_order_relaxed);
    uint32_t yieldCounter = 0U;

    for (int32_t step = 0; step < stepCount; ++step) {
        if (gMachine.estopRequested.load(std::memory_order_acquire) ||
            gMachine.calAbortRequested.load(std::memory_order_acquire)) {
            return false;
        }
        if (allowInterrupt && gMachine.pauseRequested.load(std::memory_order_acquire)) {
            return false;
        }

        gStepperDriver.stepLogicalAxis(axis, dir, cfg.axis_invert_mask);
        if (axis == PLOTTER_AXIS_X) gMachine.currentStepsX.fetch_add(dir, std::memory_order_relaxed);
        else if (axis == PLOTTER_AXIS_Y) gMachine.currentStepsY.fetch_add(dir, std::memory_order_relaxed);
        else gMachine.currentStepsZ.fetch_add(dir, std::memory_order_relaxed);

        waitStepInterval(effectiveDelay, yieldCounter);
    }

    return true;
}

void MotionEngine::injectBacklashIfReversed(PlotterAxis axis, int8_t nextDirection, uint16_t stepDelayUs) {
    const PlotterConfigPayload cfg = gMachine.copyConfig();
    int8_t& previousDirection = (axis == PLOTTER_AXIS_X) ? lastMotionDirectionX : lastMotionDirectionY;
    const uint16_t backlashSteps = (axis == PLOTTER_AXIS_X) ? cfg.backlash_steps_x : cfg.backlash_steps_y;

    const bool reversed = (previousDirection != 0) && (nextDirection != previousDirection);
    previousDirection = nextDirection;

    if (cfg.backlash_mode != PLOTTER_BACKLASH_FIRMWARE || !reversed || backlashSteps == 0U) {
        return;
    }

    uint32_t yieldCounter = 0U;
    for (uint16_t i = 0U; i < backlashSteps; ++i) {
        if (gMachine.estopRequested.load(std::memory_order_acquire)) {
            return;
        }
        gStepperDriver.stepLogicalAxis(axis, nextDirection, cfg.axis_invert_mask);
        waitStepInterval(stepDelayUs, yieldCounter);
    }
}

void MotionEngine::waitStepInterval(uint16_t delayUs, uint32_t& yieldCounter) {
    const int64_t startUs = esp_timer_get_time();
    const int64_t deadlineUs = startUs + static_cast<int64_t>(delayUs);
    while (true) {
        const int64_t remainingUs = deadlineUs - esp_timer_get_time();
        if (remainingUs <= 0) {
            break;
        }
        if (remainingUs >= 1500LL) {
            vTaskDelay(1);
            yieldCounter = 0U;
        } else {
            esp_rom_delay_us(static_cast<uint32_t>(remainingUs));
            break;
        }
    }
    const int64_t actualUs = esp_timer_get_time() - startUs;
    const int64_t diff = actualUs - static_cast<int64_t>(delayUs);
    gMachine.recordStepJitterUs(static_cast<uint32_t>(diff >= 0 ? diff : -diff));
    ++yieldCounter;
    if (yieldCounter >= 100U) {
        vTaskDelay(1);
        yieldCounter = 0U;
    }
}

bool MotionEngine::dwellMillisecondsInterruptible(uint16_t durationMs, bool allowPause) {
    const uint32_t chunks = (durationMs + 9U) / 10U;
    for (uint32_t i = 0U; i < chunks; ++i) {
        if (gMachine.estopRequested.load(std::memory_order_acquire)) {
            return false;
        }
        if (allowPause && gMachine.pauseRequested.load(std::memory_order_acquire)) {
            return false;
        }
        vTaskDelay(pdMS_TO_TICKS(10));
    }
    return true;
}

int32_t MotionEngine::clampStepsWithSoftLimitFlag(PlotterAxis axis, int32_t requestedSteps) {
    const PlotterConfigPayload cfg = gMachine.copyConfig();
    int32_t minSteps = 0;
    int32_t maxSteps = 0;

    if (axis == PLOTTER_AXIS_X) {
        minSteps = 0;
        maxSteps = gMachine.fixedMmToSteps(PLOTTER_AXIS_X, static_cast<int16_t>(cfg.max_travel_x));
    } else if (axis == PLOTTER_AXIS_Y) {
        minSteps = 0;
        maxSteps = gMachine.fixedMmToSteps(PLOTTER_AXIS_Y, static_cast<int16_t>(cfg.max_travel_y));
    } else {
        minSteps = gMachine.fixedMmToSteps(PLOTTER_AXIS_Z, cfg.z_min_pos);
        maxSteps = gMachine.fixedMmToSteps(PLOTTER_AXIS_Z, cfg.z_max_pos);
    }

    if (requestedSteps < minSteps) {
        gMachine.activeError.store(PLOTTER_ERR_SOFT_LIMIT_EXCEEDED, std::memory_order_release);
        return minSteps;
    }
    if (requestedSteps > maxSteps) {
        gMachine.activeError.store(PLOTTER_ERR_SOFT_LIMIT_EXCEEDED, std::memory_order_release);
        return maxSteps;
    }
    return requestedSteps;
}

uint16_t MotionEngine::resolveEffectiveDelayUs(uint8_t cmd, uint16_t requestedDelayUs) const {
    const PlotterConfigPayload cfg = gMachine.copyConfig();
    if (requestedDelayUs != 0U) {
        return std::max<uint16_t>(requestedDelayUs, PLOTTER_MIN_STEP_DELAY_US);
    }
    if (cmd == PLOTTER_MOTION_RAPID_MOVE) return cfg.default_rapid_delay_us;
    if (cmd == PLOTTER_MOTION_PEN_UP || cmd == PLOTTER_MOTION_PEN_DOWN) return cfg.default_z_delay_us;
    return cfg.default_draw_delay_us;
}

}