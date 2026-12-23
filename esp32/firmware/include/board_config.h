#pragma once

#include <cstdint>

namespace plotter {

constexpr uint32_t FIRMWARE_VERSION_CODE = 0x00020000U;
constexpr const char* DEVICE_MDNS_HOSTNAME = "cnc-plotter";
constexpr const char* SOFTAP_SSID_PREFIX = "ESP32-Plotter-";
#ifndef PLOTTER_SOFTAP_PASSWORD
#define PLOTTER_SOFTAP_PASSWORD "Plotter2026"
#endif

constexpr const char* SOFTAP_DEFAULT_PASSWORD = PLOTTER_SOFTAP_PASSWORD;
constexpr uint16_t SERVER_LISTEN_PORT = 8080U;
constexpr uint32_t STA_CONNECT_TIMEOUT_MS = 8000U;

constexpr uint8_t CORE_NETWORK_AND_UI = 0U;
constexpr uint8_t CORE_REALTIME_MOTION = 1U;

#ifndef BOARD_PINOUT_V1_PROTOTYPE
#define BOARD_PINOUT_V1_PROTOTYPE 1
#endif

#ifndef PLOTTER_ENABLE_AUTH
#define PLOTTER_ENABLE_AUTH 1
#endif

#ifndef PLOTTER_ENABLE_TFT_HUD
#define PLOTTER_ENABLE_TFT_HUD 0
#endif

#ifndef PLOTTER_ENABLE_KEYPAD
#define PLOTTER_ENABLE_KEYPAD 0
#endif

#ifndef PLOTTER_ENABLE_CHIPTUNE
#define PLOTTER_ENABLE_CHIPTUNE 1
#endif

#ifndef PLOTTER_ENABLE_STATUS_LED
#define PLOTTER_ENABLE_STATUS_LED 1
#endif

#ifndef PLOTTER_STATUS_RGB_PIN
#define PLOTTER_STATUS_RGB_PIN 38
#endif

#if BOARD_PINOUT_V1_PROTOTYPE
constexpr uint8_t MOTOR_AXIS_PINS[3][4] = {
    {15, 16, 17, 18},
    {8, 9, 10, 11},
    {4, 5, 6, 7}
};
#else
constexpr uint8_t MOTOR_AXIS_PINS[3][4] = {
    {4, 5, 6, 7},
    {15, 16, 17, 18},
    {8, 9, 10, 11}
};
#endif

constexpr uint8_t TFT_PIN_SCK = 12;
constexpr uint8_t TFT_PIN_MOSI = 13;
constexpr uint8_t TFT_PIN_CS = 14;
constexpr uint8_t TFT_PIN_DC = 21;
constexpr uint8_t TFT_PIN_RST = 47;
constexpr uint8_t KEYPAD_ADC_PIN = 1;
constexpr uint8_t STATUS_RGB_PIN = PLOTTER_STATUS_RGB_PIN;

}