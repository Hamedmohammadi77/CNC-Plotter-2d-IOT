#pragma once

#include <Arduino.h>
#include <cstdint>

namespace plotter {

class DisplayKeypad {
public:
    void initialize();
    void tick();

private:
    static constexpr uint32_t HUD_REFRESH_MS = 100U;
    static constexpr uint32_t KEYPAD_POLL_MS = 25U;
    static constexpr int32_t KEYPAD_JOG_STEPS = 65;

    void initializeDisplay();
    void initializeKeypad();
    void pollKeypad(uint32_t nowMs);
    void refreshDisplay(uint32_t nowMs);

    char decodeAdcKey(uint16_t rawAdc) const;
    void executeKeyAction(char keyChar);

    uint32_t lastHudRefreshMs = 0U;
    uint32_t lastKeypadPollMs = 0U;
    char candidateKey = ' ';
    char latchedKey = ' ';
    bool showingQrScreen = false;
    String lastQrPayload;
};

extern DisplayKeypad gDisplayKeypad;

}