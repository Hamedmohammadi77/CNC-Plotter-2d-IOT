#include "machine_state.h"
#include "board_config.h"
#include <esp_random.h>
#include <esp_system.h>
#include <freertos/task.h>

namespace plotter {

MachineState gMachine;

bool MotionRingBuffer::tryPush(const MotionBlock& block) {
    const uint32_t head = writeHead.load(std::memory_order_relaxed);
    const uint32_t tail = readTail.load(std::memory_order_acquire);
    if ((head - tail) >= CAPACITY) {
        return false;
    }
    slots[head & INDEX_MASK] = block;
    writeHead.store(head + 1U, std::memory_order_release);
    const uint8_t used = static_cast<uint8_t>((head + 1U) - tail);
    uint8_t prev = peakUsed.load(std::memory_order_relaxed);
    while (used > prev &&
           !peakUsed.compare_exchange_weak(prev, used, std::memory_order_relaxed)) {
    }
    return true;
}

bool MotionRingBuffer::tryPop(MotionBlock& outBlock) {
    const uint32_t tail = readTail.load(std::memory_order_relaxed);
    const uint32_t head = writeHead.load(std::memory_order_acquire);
    if (tail == head) {
        return false;
    }
    outBlock = slots[tail & INDEX_MASK];
    readTail.store(tail + 1U, std::memory_order_release);
    return true;
}

void MotionRingBuffer::drainByConsumer() {
    const uint32_t head = writeHead.load(std::memory_order_acquire);
    readTail.store(head, std::memory_order_release);
}

uint8_t MotionRingBuffer::freeSlotCount() const {
    const uint32_t tail = readTail.load(std::memory_order_acquire);
    const uint32_t head = writeHead.load(std::memory_order_acquire);
    const uint32_t used = head - tail;
    return (used >= CAPACITY) ? 0U : static_cast<uint8_t>(CAPACITY - used);
}

uint8_t MotionRingBuffer::highWaterMark() const {
    return peakUsed.load(std::memory_order_relaxed);
}

bool MotionRingBuffer::isEmpty() const {
    return writeHead.load(std::memory_order_acquire) == readTail.load(std::memory_order_acquire);
}

void MachineState::initialize() {
    bootId = esp_random();
    if (bootId == 0U) {
        bootId = 1U;
    }
    applyConfig(plotter_default_config());
    const int32_t initialZSteps = fixedMmToSteps(PLOTTER_AXIS_Z, config.z_up_pos);
    currentStepsX.store(0, std::memory_order_relaxed);
    currentStepsY.store(0, std::memory_order_relaxed);
    currentStepsZ.store(initialZSteps, std::memory_order_relaxed);
    isAuthenticated.store(PLOTTER_ENABLE_AUTH == 0, std::memory_order_relaxed);
    isPaired.store(false, std::memory_order_relaxed);
}

PlotterConfigPayload MachineState::copyConfig() const {
    taskENTER_CRITICAL(&configMutex);
    const PlotterConfigPayload snapshot = config;
    taskEXIT_CRITICAL(&configMutex);
    return snapshot;
}

PlotterConfigPayload MachineState::sanitizeConfig(const PlotterConfigPayload& rawConfig) const {
    PlotterConfigPayload sanitized = rawConfig;
    sanitized.backlash_mode = (sanitized.backlash_mode == PLOTTER_BACKLASH_DISABLED)
        ? PLOTTER_BACKLASH_DISABLED
        : PLOTTER_BACKLASH_FIRMWARE;
    sanitized.axis_invert_mask &=
        (PLOTTER_AXIS_INVERT_X | PLOTTER_AXIS_INVERT_Y | PLOTTER_AXIS_INVERT_Z | PLOTTER_AXIS_SWAP_XY);
    sanitized.reserved = 0U;

    if (sanitized.steps_per_mm_x_x100 == 0U) sanitized.steps_per_mm_x_x100 = PLOTTER_DEFAULT_STEPS_PER_MM_X100;
    if (sanitized.steps_per_mm_y_x100 == 0U) sanitized.steps_per_mm_y_x100 = PLOTTER_DEFAULT_STEPS_PER_MM_X100;
    if (sanitized.steps_per_mm_z_x100 == 0U) sanitized.steps_per_mm_z_x100 = PLOTTER_DEFAULT_STEPS_PER_MM_X100;
    if (sanitized.default_draw_delay_us < PLOTTER_MIN_STEP_DELAY_US) sanitized.default_draw_delay_us = PLOTTER_MIN_STEP_DELAY_US;
    if (sanitized.default_rapid_delay_us < PLOTTER_MIN_STEP_DELAY_US) sanitized.default_rapid_delay_us = PLOTTER_MIN_STEP_DELAY_US;
    if (sanitized.default_z_delay_us < PLOTTER_MIN_STEP_DELAY_US) sanitized.default_z_delay_us = PLOTTER_MIN_STEP_DELAY_US;

    if (sanitized.max_travel_x > 32766U) sanitized.max_travel_x = 32766U;
    if (sanitized.max_travel_y > 32766U) sanitized.max_travel_y = 32766U;

    if (sanitized.z_min_pos < -32767) sanitized.z_min_pos = -32767;
    if (sanitized.z_max_pos > 32766) sanitized.z_max_pos = 32766;
    if (sanitized.z_min_pos > sanitized.z_max_pos) {
        sanitized.z_min_pos = PLOTTER_DEFAULT_Z_MIN_POS;
        sanitized.z_max_pos = PLOTTER_DEFAULT_Z_MAX_POS;
    }
    if (sanitized.z_up_pos < sanitized.z_min_pos) sanitized.z_up_pos = sanitized.z_min_pos;
    if (sanitized.z_up_pos > sanitized.z_max_pos) sanitized.z_up_pos = sanitized.z_max_pos;
    if (sanitized.z_down_pos < sanitized.z_min_pos) sanitized.z_down_pos = sanitized.z_min_pos;
    if (sanitized.z_down_pos > sanitized.z_max_pos) sanitized.z_down_pos = sanitized.z_max_pos;

    if (sanitized.coil_idle_timeout_ms < 100U) sanitized.coil_idle_timeout_ms = 100U;
    if (sanitized.coil_idle_timeout_ms > 2000U) sanitized.coil_idle_timeout_ms = 2000U;
    return sanitized;
}

void MachineState::applyConfig(const PlotterConfigPayload& updatedConfig) {
    const PlotterConfigPayload sanitized = sanitizeConfig(updatedConfig);
    taskENTER_CRITICAL(&configMutex);
    config = sanitized;
    taskEXIT_CRITICAL(&configMutex);
}

uint16_t MachineState::stepsPerMmX100ForAxis(const PlotterConfigPayload& cfg, PlotterAxis axis) const {
    if (axis == PLOTTER_AXIS_X) return cfg.steps_per_mm_x_x100;
    if (axis == PLOTTER_AXIS_Y) return cfg.steps_per_mm_y_x100;
    return cfg.steps_per_mm_z_x100;
}

int32_t MachineState::fixedMmToSteps(PlotterAxis axis, int16_t fixedMm) const {
    const PlotterConfigPayload cfg = copyConfig();
    const int64_t scale = static_cast<int64_t>(stepsPerMmX100ForAxis(cfg, axis));
    const int64_t numerator = static_cast<int64_t>(fixedMm) * scale;
    const int64_t rounded = (numerator >= 0) ? ((numerator + 5000LL) / 10000LL) : ((numerator - 5000LL) / 10000LL);
    return static_cast<int32_t>(rounded);
}

int16_t MachineState::stepsToFixedMm(PlotterAxis axis, int32_t steps) const {
    const PlotterConfigPayload cfg = copyConfig();
    const int64_t scale = static_cast<int64_t>(stepsPerMmX100ForAxis(cfg, axis));
    const int64_t numerator = static_cast<int64_t>(steps) * 10000LL;
    const int64_t halfScale = scale / 2LL;
    const int64_t rounded = (numerator >= 0) ? ((numerator + halfScale) / scale) : ((numerator - halfScale) / scale);
    if (rounded > 32766LL) return 32766;
    if (rounded < -32767LL) return -32767;
    return static_cast<int16_t>(rounded);
}

void MachineState::recordStepJitterUs(uint32_t jitterUs) {
    const uint16_t clamped = (jitterUs > 65535U) ? 65535U : static_cast<uint16_t>(jitterUs);
    uint16_t prev = maxStepJitterUs.load(std::memory_order_relaxed);
    while (clamped > prev &&
           !maxStepJitterUs.compare_exchange_weak(prev, clamped, std::memory_order_relaxed)) {
    }
}

PlotterTelemetryPayload MachineState::buildTelemetrySnapshot(uint8_t coilMask) const {
    const PlotterConfigPayload cfg = copyConfig();
    const int16_t xMm = stepsToFixedMm(PLOTTER_AXIS_X, currentStepsX.load(std::memory_order_relaxed));
    const int16_t yMm = stepsToFixedMm(PLOTTER_AXIS_Y, currentStepsY.load(std::memory_order_relaxed));
    const int16_t zMm = stepsToFixedMm(PLOTTER_AXIS_Z, currentStepsZ.load(std::memory_order_relaxed));

    uint8_t statusFlags = coilMask & (PLOTTER_SFLAG_COIL_X | PLOTTER_SFLAG_COIL_Y | PLOTTER_SFLAG_COIL_Z);
    if (zMm <= cfg.z_down_pos) statusFlags |= PLOTTER_SFLAG_PEN_DOWN;
    if (isZeroed.load(std::memory_order_relaxed)) statusFlags |= PLOTTER_SFLAG_ZEROED;
    if (isAuthenticated.load(std::memory_order_relaxed)) statusFlags |= PLOTTER_SFLAG_AUTH_OK;
    if (isOfflineJobActive.load(std::memory_order_relaxed)) statusFlags |= PLOTTER_SFLAG_OFFLINE_JOB;
    if (isDryRunActive.load(std::memory_order_relaxed)) statusFlags |= PLOTTER_SFLAG_DRY_RUN;

    PlotterTelemetryPayload payload{};
    payload.last_ack_seq = lastCompletedSeqId.load(std::memory_order_acquire);
    payload.current_x = xMm;
    payload.current_y = yMm;
    payload.current_z = zMm;
    payload.free_slots = motionQueue.freeSlotCount();
    payload.state = systemState.load(std::memory_order_acquire);
    payload.error_code = activeError.load(std::memory_order_acquire);
    payload.status_flags = statusFlags;
    payload.active_delay_us = activeStepDelayUs.load(std::memory_order_relaxed);
    return payload;
}

PlotterConfigReportPayload MachineState::buildConfigReport(uint16_t featureFlags) const {
    PlotterConfigReportPayload report{};
    report.protocol_version = PLOTTER_PROTOCOL_VERSION;
    report.ring_buffer_capacity = PLOTTER_RING_BUFFER_CAPACITY;
    report.feature_flags = featureFlags;
    report.fw_version = FIRMWARE_VERSION_CODE;
    report.boot_id = bootId;
    report.config = copyConfig();
    uint8_t rflags = 0U;
    if (isPaired.load(std::memory_order_acquire)) rflags |= PLOTTER_RFLAG_PAIRED;
    if (systemState.load(std::memory_order_acquire) == PLOTTER_STATE_CALIBRATING) rflags |= PLOTTER_RFLAG_CALIBRATING;
    report.report_flags = rflags;
    return report;
}

PlotterDebugTelemPayload MachineState::buildDebugTelemetry(
    uint32_t freeHeap,
    int16_t chipTempX10C,
    int8_t rssiDbm,
    uint8_t coilPhaseX,
    uint8_t coilPhaseY,
    uint8_t coilPhaseZ
) {
    PlotterDebugTelemPayload dbg{};
    dbg.free_heap = freeHeap;
    dbg.max_step_jitter_us = maxStepJitterUs.exchange(0U, std::memory_order_relaxed);
    dbg.chip_temp_x10_c = chipTempX10C;
    dbg.coil_phase_xy = plotter_pack_coil_xy(coilPhaseX, coilPhaseY);
    dbg.coil_phase_z = coilPhaseZ & 0x0FU;
    dbg.queue_high_water = motionQueue.highWaterMark();
    dbg.rssi_dbm = rssiDbm;
    dbg.button_mask = buttonMask.load(std::memory_order_relaxed);
    uint8_t dflags = 0U;
    if (isPaired.load(std::memory_order_acquire)) dflags |= PLOTTER_DFLAG_PAIRED;
    if (calActive.load(std::memory_order_acquire)) dflags |= PLOTTER_DFLAG_CAL_ACTIVE;
    if (calStepReady.load(std::memory_order_acquire)) dflags |= PLOTTER_DFLAG_CAL_STEP_READY;
    dbg.debug_flags = dflags;
    dbg.cal_step_seq = calStepSeq.load(std::memory_order_acquire);
    return dbg;
}

bool MachineState::requestQueueFlushAndWait(uint32_t timeoutMs) {
    flushQueueRequested.store(true, std::memory_order_release);
    const uint32_t startTick = xTaskGetTickCount();
    const uint32_t limitTicks = pdMS_TO_TICKS(timeoutMs);
    while (flushQueueRequested.load(std::memory_order_acquire)) {
        if ((xTaskGetTickCount() - startTick) >= limitTicks) {
            flushQueueRequested.store(false, std::memory_order_release);
            return false;
        }
        vTaskDelay(1);
    }
    return true;
}

bool MachineState::submitJogRequest(const JogRequest& request) {
    taskENTER_CRITICAL(&commandMutex);
    const bool accepted = !jogPending;
    if (accepted) {
        pendingJog = request;
        jogPending = true;
    }
    taskEXIT_CRITICAL(&commandMutex);
    return accepted;
}

bool MachineState::takePendingJogRequest(JogRequest& outRequest) {
    taskENTER_CRITICAL(&commandMutex);
    const bool available = jogPending;
    if (available) {
        outRequest = pendingJog;
        jogPending = false;
    }
    taskEXIT_CRITICAL(&commandMutex);
    return available;
}

bool MachineState::submitMoveToRequest(const MoveToRequest& request) {
    taskENTER_CRITICAL(&commandMutex);
    const bool accepted = !moveToPending;
    if (accepted) {
        pendingMoveTo = request;
        moveToPending = true;
    }
    taskEXIT_CRITICAL(&commandMutex);
    return accepted;
}

bool MachineState::takePendingMoveToRequest(MoveToRequest& outRequest) {
    taskENTER_CRITICAL(&commandMutex);
    const bool available = moveToPending;
    if (available) {
        outRequest = pendingMoveTo;
        moveToPending = false;
    }
    taskEXIT_CRITICAL(&commandMutex);
    return available;
}

bool MachineState::submitImmediateTask(ImmediateMotionTask task, uint8_t param) {
    taskENTER_CRITICAL(&commandMutex);
    const bool accepted = (pendingTask == ImmediateMotionTask::NONE);
    if (accepted) {
        pendingTask = task;
        pendingTaskParam = param;
    }
    taskEXIT_CRITICAL(&commandMutex);
    return accepted;
}

bool MachineState::takePendingImmediateTask(ImmediateMotionTask& outTask, uint8_t& outParam) {
    taskENTER_CRITICAL(&commandMutex);
    const bool available = (pendingTask != ImmediateMotionTask::NONE);
    if (available) {
        outTask = pendingTask;
        outParam = pendingTaskParam;
        pendingTask = ImmediateMotionTask::NONE;
        pendingTaskParam = 0U;
    }
    taskEXIT_CRITICAL(&commandMutex);
    return available;
}

void MachineState::zeroAxes(uint8_t axisMask) {
    const uint8_t effectiveMask = (axisMask == 0U) ? PLOTTER_ZERO_ALL : axisMask;
    if ((effectiveMask & PLOTTER_ZERO_X) != 0U) {
        currentStepsX.store(0, std::memory_order_relaxed);
        resetDirX.store(true, std::memory_order_release);
    }
    if ((effectiveMask & PLOTTER_ZERO_Y) != 0U) {
        currentStepsY.store(0, std::memory_order_relaxed);
        resetDirY.store(true, std::memory_order_release);
    }
    if ((effectiveMask & PLOTTER_ZERO_Z) != 0U) currentStepsZ.store(0, std::memory_order_relaxed);
    if ((effectiveMask & PLOTTER_ZERO_XY) == PLOTTER_ZERO_XY) {
        isZeroed.store(true, std::memory_order_relaxed);
    }
}

}