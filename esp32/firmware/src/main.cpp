#include "auth_session.h"
#include "board_config.h"
#include "chiptune_audio.h"
#include "display_keypad.h"
#include "machine_state.h"
#include "motion_engine.h"
#include "network_server.h"
#include "offline_gallery.h"
#include "status_led.h"
#include "stepper_driver.h"
#include "storage_nvs.h"
#include "wifi_manager.h"
#include <Arduino.h>
#include <cstring>
#include <freertos/FreeRTOS.h>
#include <freertos/task.h>

namespace {

char gSerialCmdBuf[32]{};
size_t gSerialCmdLen = 0U;

void logBootBanner() {
    const String ipStr = plotter::gWifiManager.activeIpString();
    Serial.println();
    Serial.println("=== CNC-Plotter-2d-IOT v2 ===");
    Serial.printf("SSID: %s (%s)\n",
        plotter::gWifiManager.activeSsidString().c_str(),
        plotter::gWifiManager.isSoftApActive() ? "SoftAP" : "STA");
    Serial.printf("WS:   ws://%s:%u/ws\n", ipStr.c_str(), static_cast<unsigned>(plotter::SERVER_LISTEN_PORT));
    Serial.printf("INFO: http://%s:%u/api/info\n", ipStr.c_str(), static_cast<unsigned>(plotter::SERVER_LISTEN_PORT));
    Serial.printf("BOOT: 0x%08lX | AUTH: %s | PAIRED: %s | RGB_PIN: %u\n",
        static_cast<unsigned long>(plotter::gMachine.bootId),
        plotter::gAuthSession.isAuthRequired() ? "ON" : "OFF",
        plotter::gAuthSession.isPaired() ? "YES" : "NO",
        static_cast<unsigned>(plotter::STATUS_RGB_PIN));
    if (std::strcmp(plotter::SOFTAP_DEFAULT_PASSWORD, "Plotter2026") == 0) {
        Serial.println("WARN: Using default SoftAP password. Override -DPLOTTER_SOFTAP_PASSWORD before shared/public use.");
    }
}

void pollSerialCommands() {
    while (Serial.available() > 0) {
        const char ch = static_cast<char>(Serial.read());
        if (ch == '\r' || ch == '\n') {
            gSerialCmdBuf[gSerialCmdLen] = '\0';
            if (std::strcmp(gSerialCmdBuf, "PAIR_RESET") == 0) {
                plotter::gAuthSession.resetPairing();
                plotter::gNetworkServer.notifyPairingReset();
                Serial.println("PAIR_RESET: OK");
            }
            gSerialCmdLen = 0U;
        } else if (gSerialCmdLen < (sizeof(gSerialCmdBuf) - 1U)) {
            gSerialCmdBuf[gSerialCmdLen++] = ch;
        }
    }
}

void serviceCore0Task(void* parameter) {
    (void)parameter;
    for (;;) {
        pollSerialCommands();
        plotter::gWifiManager.tick();
        plotter::gOfflineGallery.tickFeeder();
        plotter::gNetworkServer.tick();
        plotter::gDisplayKeypad.tick();
        plotter::gStatusLed.tick(millis());
        vTaskDelay(pdMS_TO_TICKS(5));
    }
}

}

void setup() {
    Serial.begin(115200);

    plotter::gStepperDriver.initialize();
    plotter::gMachine.initialize();

    const PlotterConfigPayload persistedConfig = plotter::gStorageNvs.loadMachineConfig();
    plotter::gMachine.applyConfig(persistedConfig);
    const PlotterConfigPayload activeConfig = plotter::gMachine.copyConfig();
    plotter::gMachine.currentStepsZ.store(
        plotter::gMachine.fixedMmToSteps(PLOTTER_AXIS_Z, activeConfig.z_up_pos),
        std::memory_order_relaxed
    );

    plotter::gAuthSession.initialize();
    plotter::gStatusLed.initialize();
    plotter::gOfflineGallery.initialize();
    plotter::gWifiManager.initialize();
    plotter::gMotionEngine.startTask();
    plotter::gNetworkServer.initialize();
    plotter::gDisplayKeypad.initialize();

    plotter::gMachine.systemState.store(PLOTTER_STATE_IDLE, std::memory_order_release);
    plotter::gMachine.submitImmediateTask(
        plotter::ImmediateMotionTask::PLAY_JINGLE,
        static_cast<uint8_t>(plotter::ChiptuneMelody::STARTUP_CHIME)
    );

    xTaskCreatePinnedToCore(
        serviceCore0Task,
        "ServiceCore0",
        8192U,
        nullptr,
        2U,
        nullptr,
        plotter::CORE_NETWORK_AND_UI
    );

    logBootBanner();
}

void loop() {
    vTaskDelete(nullptr);
}