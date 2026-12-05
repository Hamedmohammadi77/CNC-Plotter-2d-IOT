#pragma once

#include <cstdint>

namespace plotter {

enum class ChiptuneMelody : uint8_t {
    STARTUP_CHIME = 0,
    JOB_COMPLETE = 1,
    ALERT_ERROR = 2
};

void playChiptuneMelody(uint8_t melodyId);

}