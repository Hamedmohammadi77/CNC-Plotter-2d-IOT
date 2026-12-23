#include "status_led.h"
#include "auth_session.h"
#include "board_config.h"
#include "machine_state.h"
#include <Arduino.h>
#include <plotter_protocol.h>

namespace plotter {

StatusLed gStatusLed;

void StatusLed::initialize() {
    lastR = 255U;
    lastG = 255U;
    lastB = 255U;
    writeColor(0U, 0U, 48U);
}

void StatusLed::writeColor(uint8_t r, uint8_t g, uint8_t b) {
#if PLOTTER_ENABLE_STATUS_LED
    if (r == lastR && g == lastG && b == lastB) {
        return;
    }
    lastR = r;
    lastG = g;
    lastB = b;
#if defined(ESP_ARDUINO_VERSION_MAJOR) && (ESP_ARDUINO_VERSION_MAJOR >= 3)
    rgbLedWrite(STATUS_RGB_PIN, r, g, b);
#else
    neopixelWrite(STATUS_RGB_PIN, r, g, b);
#endif
#else
    (void)r;
    (void)g;
    (void)b;
#endif
}

void StatusLed::tick(uint32_t nowMs) {
#if PLOTTER_ENABLE_STATUS_LED
    const uint8_t state = gMachine.systemState.load(std::memory_order_acquire);
    if (state == PLOTTER_STATE_ERROR || state == PLOTTER_STATE_ESTOP_LATCH) {
        writeColor(64U, 0U, 0U);
        return;
    }
    if (state == PLOTTER_STATE_STREAMING) {
        writeColor(0U, 48U, 48U);
        return;
    }
    if (state == PLOTTER_STATE_HOLD_PAUSED ||
        state == PLOTTER_STATE_CALIBRATING ||
        state == PLOTTER_STATE_HOMING) {
        writeColor(56U, 36U, 0U);
        return;
    }
    if (gAuthSession.isAuthRequired() && (!gAuthSession.isPaired() || !gAuthSession.isClientAuthorized())) {
        if ((nowMs - lastBlinkMs) >= 500U) {
            lastBlinkMs = nowMs;
            blinkOn = !blinkOn;
        }
        writeColor(0U, 0U, blinkOn ? 56U : 0U);
        return;
    }
    writeColor(0U, 48U, 0U);
#else
    (void)nowMs;
#endif
}

}