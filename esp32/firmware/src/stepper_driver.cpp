#include "stepper_driver.h"
#include "board_config.h"
#include <Arduino.h>
#include <driver/gpio.h>
#include <esp_timer.h>

namespace plotter {

namespace {

constexpr uint8_t HALF_STEP_SEQUENCE[8] = {
    0b0001U,
    0b0011U,
    0b0010U,
    0b0110U,
    0b0100U,
    0b1100U,
    0b1000U,
    0b1001U
};

}

StepperDriver gStepperDriver;

void StepperDriver::initialize() {
    for (uint8_t axis = 0U; axis < 3U; ++axis) {
        for (uint8_t coil = 0U; coil < 4U; ++coil) {
            pinMode(MOTOR_AXIS_PINS[axis][coil], OUTPUT);
            gpio_set_level(static_cast<gpio_num_t>(MOTOR_AXIS_PINS[axis][coil]), 0);
        }
        phaseIndex[axis] = 0U;
        physicalCoilPattern[axis].store(0U, std::memory_order_relaxed);
    }
    coilStateMask.store(0U, std::memory_order_release);
    lastStepTimestampUs.store(esp_timer_get_time(), std::memory_order_release);
}

uint8_t StepperDriver::resolvePhysicalAxis(PlotterAxis logicalAxis, uint8_t axisInvertMask) const {
    if ((axisInvertMask & PLOTTER_AXIS_SWAP_XY) != 0U) {
        if (logicalAxis == PLOTTER_AXIS_X) return static_cast<uint8_t>(PLOTTER_AXIS_Y);
        if (logicalAxis == PLOTTER_AXIS_Y) return static_cast<uint8_t>(PLOTTER_AXIS_X);
    }
    return static_cast<uint8_t>(logicalAxis);
}

int8_t StepperDriver::resolvePhysicalDirection(
    PlotterAxis logicalAxis,
    int8_t logicalDirection,
    uint8_t axisInvertMask
) const {
    bool inverted = false;
    if (logicalAxis == PLOTTER_AXIS_X) inverted = (axisInvertMask & PLOTTER_AXIS_INVERT_X) != 0U;
    else if (logicalAxis == PLOTTER_AXIS_Y) inverted = (axisInvertMask & PLOTTER_AXIS_INVERT_Y) != 0U;
    else if (logicalAxis == PLOTTER_AXIS_Z) inverted = (axisInvertMask & PLOTTER_AXIS_INVERT_Z) != 0U;
    return inverted ? static_cast<int8_t>(-logicalDirection) : logicalDirection;
}

void StepperDriver::stepLogicalAxis(PlotterAxis logicalAxis, int8_t logicalDirection, uint8_t axisInvertMask) {
    if (logicalDirection == 0) {
        return;
    }
    const uint8_t physicalAxis = resolvePhysicalAxis(logicalAxis, axisInvertMask);
    const int8_t physicalDirection = resolvePhysicalDirection(logicalAxis, logicalDirection, axisInvertMask);
    phaseIndex[physicalAxis] = static_cast<uint8_t>((phaseIndex[physicalAxis] + physicalDirection + 8) & 0x07);
    writeRawPhysicalPattern(physicalAxis, HALF_STEP_SEQUENCE[phaseIndex[physicalAxis]]);
    coilStateMask.fetch_or(
        static_cast<uint8_t>(1U << static_cast<uint8_t>(logicalAxis)),
        std::memory_order_release
    );
    lastStepTimestampUs.store(esp_timer_get_time(), std::memory_order_release);
}

void StepperDriver::writeRawPhysicalPattern(uint8_t physicalAxis, uint8_t phasePattern) {
    if (physicalAxis >= 3U) {
        return;
    }
    const uint8_t nibble = phasePattern & 0x0FU;
    for (uint8_t coil = 0U; coil < 4U; ++coil) {
        const int level = ((nibble >> coil) & 0x01U) ? 1 : 0;
        gpio_set_level(static_cast<gpio_num_t>(MOTOR_AXIS_PINS[physicalAxis][coil]), level);
    }
    physicalCoilPattern[physicalAxis].store(nibble, std::memory_order_release);
}

void StepperDriver::deenergizeAll() {
    for (uint8_t axis = 0U; axis < 3U; ++axis) {
        writeRawPhysicalPattern(axis, 0x00U);
    }
    coilStateMask.store(0U, std::memory_order_release);
}

void StepperDriver::enforceThermalWatchdog(uint16_t idleTimeoutMs) {
    if (coilStateMask.load(std::memory_order_acquire) == 0U) {
        return;
    }
    const int64_t elapsedUs = esp_timer_get_time() - lastStepTimestampUs.load(std::memory_order_acquire);
    const int64_t limitUs = static_cast<int64_t>(idleTimeoutMs) * 1000LL;
    if (elapsedUs >= limitUs) {
        deenergizeAll();
    }
}

uint8_t StepperDriver::activeCoilMask() const {
    return coilStateMask.load(std::memory_order_acquire);
}

uint8_t StepperDriver::coilPatternNibble(PlotterAxis logicalAxis, uint8_t axisInvertMask) const {
    const uint8_t physicalAxis = resolvePhysicalAxis(logicalAxis, axisInvertMask);
    return physicalCoilPattern[physicalAxis].load(std::memory_order_acquire);
}

}