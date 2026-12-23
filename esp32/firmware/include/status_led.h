#pragma once

#include <cstdint>

namespace plotter {

class StatusLed {
public:
    void initialize();
    void tick(uint32_t nowMs);

private:
    void writeColor(uint8_t r, uint8_t g, uint8_t b);

    uint32_t lastBlinkMs = 0U;
    bool blinkOn = false;
    uint8_t lastR = 255U;
    uint8_t lastG = 255U;
    uint8_t lastB = 255U;
};

extern StatusLed gStatusLed;

}