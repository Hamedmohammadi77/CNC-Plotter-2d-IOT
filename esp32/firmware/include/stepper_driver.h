#pragma once

#include <atomic>
#include <cstdint>
#include <plotter_protocol.h>

namespace plotter {

class StepperDriver {
public:
    void initialize();
    void stepLogicalAxis(PlotterAxis logicalAxis, int8_t logicalDirection, uint8_t axisInvertMask);
    void writeRawPhysicalPattern(uint8_t physicalAxis, uint8_t phasePattern);
    void deenergizeAll();
    void enforceThermalWatchdog(uint16_t idleTimeoutMs);
    uint8_t activeCoilMask() const;
    uint8_t coilPatternNibble(PlotterAxis logicalAxis, uint8_t axisInvertMask) const;

private:
    uint8_t resolvePhysicalAxis(PlotterAxis logicalAxis, uint8_t axisInvertMask) const;
    int8_t resolvePhysicalDirection(PlotterAxis logicalAxis, int8_t logicalDirection, uint8_t axisInvertMask) const;

    uint8_t phaseIndex[3] = {0U, 0U, 0U};
    std::atomic<uint8_t> physicalCoilPattern[3] = {{0U}, {0U}, {0U}};
    std::atomic<uint8_t> coilStateMask{0U};
    std::atomic<int64_t> lastStepTimestampUs{0};
};

extern StepperDriver gStepperDriver;

}