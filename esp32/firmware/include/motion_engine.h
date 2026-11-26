#pragma once
#include <plotter_protocol.h>

#include <cstdint>

namespace plotter {

class MotionEngine {
public:
    void startTask();
    void triggerEmergencyStopImmediate();

private:
    static void taskEntryPoint(void* parameter);
    void runLoop();

    void handleControlRequests();
    void handleEmergencyStop();
    void handlePauseTransition();
    void handleResumeTransition();
    void handleImmediateTasks();
    void handlePendingJog();
    void executeQueuedBlock();

    bool stepCoordinatedLine(int32_t deltaX, int32_t deltaY, int32_t deltaZ, uint16_t stepDelayUs);
    bool stepSingleAxisToTarget(PlotterAxis axis, int32_t targetSteps, uint16_t stepDelayUs, bool allowInterrupt);
    void injectBacklashIfReversed(PlotterAxis axis, int8_t nextDirection, uint16_t stepDelayUs);
    void waitStepInterval(uint16_t delayUs, uint32_t& yieldCounter);
    void dwellMillisecondsInterruptible(uint16_t durationMs);

    int32_t clampStepsWithSoftLimitFlag(PlotterAxis axis, int32_t requestedSteps);
    uint16_t resolveEffectiveDelayUs(uint8_t cmd, uint16_t requestedDelayUs) const;

    int8_t lastMotionDirectionX = 0;
    int8_t lastMotionDirectionY = 0;
    int32_t savedPauseStepsZ = 0;
    bool hasSavedPauseZ = false;
};

extern MotionEngine gMotionEngine;

}