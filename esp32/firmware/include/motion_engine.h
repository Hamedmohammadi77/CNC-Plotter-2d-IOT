#pragma once

#include "machine_state.h"
#include <cstdint>
#include <plotter_protocol.h>

namespace plotter {

class MotionEngine {
public:
    void startTask();
    void triggerEmergencyStopImmediate();
    bool requestSafeReturnHome(bool homeZToZero = false);
    bool requestSafeMoveToMm(
        float xMm,
        float yMm,
        uint16_t stepDelayUs = 0U,
        bool bypassSoftLimits = false
    );
    bool requestSafeMoveToSteps(
        int32_t targetStepsX,
        int32_t targetStepsY,
        uint16_t stepDelayUs = 0U,
        bool bypassSoftLimits = false
    );

private:
    static constexpr int32_t CAL_PROBE_STEP_DELTA = 32;
    static constexpr int32_t CAL_BACKLASH_STEP_DELTA = 64;
    static constexpr uint16_t CAL_PROBE_DELAY_US = 2200U;
    static constexpr int32_t CAL_MAX_ABS_STEPS = 13000;

    static void taskEntryPoint(void* parameter);
    void runLoop();

    void handleControlRequests();
    void handleEmergencyStop();
    void handlePauseTransition();
    void handleResumeTransition();
    void handleCalibrationLoop();
    void handleImmediateTasks();
    void handlePendingJog();
    void handlePendingMoveTo();
    void executeQueuedBlock();
    void finalizeCompletedJob(const PlotterConfigPayload& cfg);
    bool safeReturnHome(const PlotterConfigPayload& cfg, bool homeZToZero = false);
    bool safeMoveToSteps(
        const PlotterConfigPayload& cfg,
        int32_t targetStepsX,
        int32_t targetStepsY,
        uint16_t stepDelayUs,
        bool bypassSoftLimits,
        bool homeZToZero = false
    );

    bool stepCoordinatedLine(int32_t deltaX, int32_t deltaY, int32_t deltaZ, uint16_t stepDelayUs);
    bool stepSingleAxisToTarget(
        PlotterAxis axis,
        int32_t targetSteps,
        uint16_t stepDelayUs,
        bool allowInterrupt,
        bool applyBacklash = true
    );
    void injectBacklashIfReversed(PlotterAxis axis, int8_t nextDirection, uint16_t stepDelayUs);
    void waitStepInterval(uint16_t delayUs, uint32_t& yieldCounter);
    bool dwellMillisecondsInterruptible(uint16_t durationMs, bool allowPause = true);

    int32_t clampStepsWithSoftLimitFlag(PlotterAxis axis, int32_t requestedSteps);
    uint16_t resolveEffectiveDelayUs(uint8_t cmd, uint16_t requestedDelayUs) const;

    int8_t lastMotionDirectionX = 0;
    int8_t lastMotionDirectionY = 0;
    int32_t savedPauseStepsZ = 0;
    bool hasSavedPauseZ = false;
    bool calBacklashForward = true;
    MotionBlock interruptedBlock{};
    bool hasInterruptedBlock = false;
};

extern MotionEngine gMotionEngine;

}