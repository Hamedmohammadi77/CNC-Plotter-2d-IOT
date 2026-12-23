#pragma once
#include "board_config.h"

#include <atomic>
#include <cstdint>
#include <freertos/FreeRTOS.h>
#include <plotter_protocol.h>

namespace plotter {

struct MotionBlock {
    uint32_t seqId;
    uint8_t cmd;
    uint8_t flags;
    int16_t targetX;
    int16_t targetY;
    int16_t targetZ;
    uint16_t stepDelayUs;
};

struct MoveToRequest {
    int32_t targetStepsX;
    int32_t targetStepsY;
    uint16_t stepDelayUs;
    bool bypassSoftLimits;
};

struct JogRequest {
    int32_t stepDelta;
    uint16_t stepDelayUs;
    uint8_t axis;
    bool bypassSoftLimits;
};

enum class ImmediateMotionTask : uint8_t {
    NONE = 0,
    PEN_UP = 1,
    PEN_DOWN = 2,
    HOME_XY = 3,
    HOME_XYZ = 4,
    PLAY_JINGLE = 5
};

class MotionRingBuffer {
public:
    static constexpr uint32_t CAPACITY = PLOTTER_RING_BUFFER_CAPACITY;
    static constexpr uint32_t INDEX_MASK = CAPACITY - 1U;

    bool tryPush(const MotionBlock& block);
    bool tryPop(MotionBlock& outBlock);
    void drainByConsumer();
    uint8_t freeSlotCount() const;
    uint8_t highWaterMark() const;
    bool isEmpty() const;

private:
    MotionBlock slots[CAPACITY]{};
    std::atomic<uint32_t> writeHead{0U};
    std::atomic<uint32_t> readTail{0U};
    std::atomic<uint8_t> peakUsed{0U};
};

class MachineState {
public:
    void initialize();

    PlotterConfigPayload copyConfig() const;
    PlotterConfigPayload sanitizeConfig(const PlotterConfigPayload& rawConfig) const;
    void applyConfig(const PlotterConfigPayload& updatedConfig);

    int32_t fixedMmToSteps(PlotterAxis axis, int16_t fixedMm) const;
    int16_t stepsToFixedMm(PlotterAxis axis, int32_t steps) const;

    PlotterTelemetryPayload buildTelemetrySnapshot(uint8_t coilMask) const;
    PlotterConfigReportPayload buildConfigReport(uint16_t featureFlags) const;
    PlotterDebugTelemPayload buildDebugTelemetry(
        uint32_t freeHeap,
        int16_t chipTempX10C,
        int8_t rssiDbm,
        uint8_t coilPhaseX,
        uint8_t coilPhaseY,
        uint8_t coilPhaseZ
    );

    void recordStepJitterUs(uint32_t jitterUs);

    bool requestQueueFlushAndWait(uint32_t timeoutMs);
    bool submitJogRequest(const JogRequest& request);
    bool takePendingJogRequest(JogRequest& outRequest);
    bool submitMoveToRequest(const MoveToRequest& request);
    bool takePendingMoveToRequest(MoveToRequest& outRequest);
    bool submitImmediateTask(ImmediateMotionTask task, uint8_t param);
    bool takePendingImmediateTask(ImmediateMotionTask& outTask, uint8_t& outParam);

    void zeroAxes(uint8_t axisMask);

    MotionRingBuffer motionQueue;

    std::atomic<uint8_t> systemState{PLOTTER_STATE_BOOTING};
    std::atomic<uint8_t> activeError{PLOTTER_ERR_NONE};
    std::atomic<uint32_t> lastCompletedSeqId{0U};
    std::atomic<int32_t> currentStepsX{0};
    std::atomic<int32_t> currentStepsY{0};
    std::atomic<int32_t> currentStepsZ{0};
    std::atomic<uint16_t> activeStepDelayUs{0U};

    std::atomic<bool> isZeroed{false};
    std::atomic<bool> isPaired{false};
    std::atomic<bool> isAuthenticated{PLOTTER_ENABLE_AUTH == 0};
    std::atomic<bool> isOfflineJobActive{false};
    std::atomic<bool> isDryRunActive{false};
    std::atomic<bool> isExecutingBlock{false};

    std::atomic<bool> pauseRequested{false};
    std::atomic<bool> resumeRequested{false};
    std::atomic<bool> estopRequested{false};
    std::atomic<bool> flushQueueRequested{false};
    std::atomic<bool> resetDirX{false};
    std::atomic<bool> resetDirY{false};

    std::atomic<bool> calActive{false};
    std::atomic<bool> calStepPending{false};
    std::atomic<bool> calStepReady{false};
    std::atomic<bool> calAbortRequested{false};
    std::atomic<uint8_t> calMode{PLOTTER_CAL_PROBE_POS_X};
    std::atomic<uint16_t> calStepSeq{0U};
    std::atomic<uint8_t> buttonMask{0U};

    uint32_t bootId = 0U;

private:
    uint16_t stepsPerMmX100ForAxis(const PlotterConfigPayload& cfg, PlotterAxis axis) const;

    mutable portMUX_TYPE configMutex = portMUX_INITIALIZER_UNLOCKED;
    mutable portMUX_TYPE commandMutex = portMUX_INITIALIZER_UNLOCKED;
    PlotterConfigPayload config = plotter_default_config();

    std::atomic<uint16_t> maxStepJitterUs{0U};

    bool jogPending = false;
    JogRequest pendingJog{};

    bool moveToPending = false;
    MoveToRequest pendingMoveTo{};

    ImmediateMotionTask pendingTask = ImmediateMotionTask::NONE;
    uint8_t pendingTaskParam = 0U;
};

extern MachineState gMachine;

}