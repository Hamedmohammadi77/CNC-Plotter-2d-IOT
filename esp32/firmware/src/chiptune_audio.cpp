#include "chiptune_audio.h"
#include "board_config.h"
#include "machine_state.h"
#include "stepper_driver.h"
#include <cstddef>
#include <esp_rom_sys.h>
#include <freertos/FreeRTOS.h>
#include <freertos/task.h>

namespace plotter {

namespace {

struct ChiptuneNote {
    uint16_t frequencyHz;
    uint16_t durationMs;
};

constexpr ChiptuneNote MELODY_STARTUP[] = {
    {330, 80},
    {440, 120}
};

constexpr ChiptuneNote MELODY_VICTORY[] = {
    {262, 110},
    {330, 110},
    {392, 110},
    {523, 220},
    {392, 110},
    {523, 320}
};

constexpr ChiptuneNote MELODY_ERROR[] = {
    {220, 150},
    {185, 250}
};

void playSingleStepperTone(uint16_t frequencyHz, uint16_t durationMs) {
    if (frequencyHz == 0U) {
        vTaskDelay(pdMS_TO_TICKS(durationMs));
        return;
    }
    const uint32_t halfPeriodUs = 500000U / frequencyHz;
    const uint32_t totalCycles = (static_cast<uint32_t>(frequencyHz) * durationMs) / 1000U;
    for (uint32_t cycle = 0U; cycle < totalCycles; ++cycle) {
        if (gMachine.estopRequested.load(std::memory_order_acquire)) {
            break;
        }
        gStepperDriver.writeRawPhysicalPattern(0U, 0b0011U);
        esp_rom_delay_us(halfPeriodUs);
        gStepperDriver.writeRawPhysicalPattern(0U, 0b1100U);
        esp_rom_delay_us(halfPeriodUs);
        if ((cycle & 0x1FU) == 0U) {
            taskYIELD();
        }
    }
}

void playSequence(const ChiptuneNote* notes, size_t count) {
    for (size_t i = 0U; i < count; ++i) {
        if (gMachine.estopRequested.load(std::memory_order_acquire)) {
            break;
        }
        playSingleStepperTone(notes[i].frequencyHz, notes[i].durationMs);
        vTaskDelay(pdMS_TO_TICKS(20));
    }
    gStepperDriver.deenergizeAll();
}

}

void playChiptuneMelody(uint8_t melodyId) {
#if PLOTTER_ENABLE_CHIPTUNE
    if (melodyId == static_cast<uint8_t>(ChiptuneMelody::STARTUP_CHIME)) {
        playSequence(MELODY_STARTUP, sizeof(MELODY_STARTUP) / sizeof(ChiptuneNote));
    } else if (melodyId == static_cast<uint8_t>(ChiptuneMelody::ALERT_ERROR)) {
        playSequence(MELODY_ERROR, sizeof(MELODY_ERROR) / sizeof(ChiptuneNote));
    } else {
        playSequence(MELODY_VICTORY, sizeof(MELODY_VICTORY) / sizeof(ChiptuneNote));
    }
#else
    (void)melodyId;
#endif
}

}