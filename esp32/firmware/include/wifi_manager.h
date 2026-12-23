#pragma once

#include "storage_nvs.h"
#include <Arduino.h>
#include <atomic>
#include <cstdint>
#include <freertos/FreeRTOS.h>
#include <plotter_protocol.h>

namespace plotter {

class WifiManager {
public:
    void initialize();
    void tick();
    bool scheduleWifiConfigUpdate(const PlotterWifiConfigPayload& payload);

    String activeIpString() const;
    String activeSsidString() const;
    uint8_t activeModeCode() const;
    bool isSoftApActive() const;

private:
    void applyStoredSettings(const StoredWifiSettings& settings);
    void startNonBlockingReconnect(const StoredWifiSettings& settings);
    bool connectStationWithTimeout(const char* ssid, const char* password, uint32_t timeoutMs);
    void startSoftAccessPoint();
    void startMdnsAdvertisement();
    String buildDefaultSoftApSsid() const;

    mutable portMUX_TYPE stateMutex = portMUX_INITIALIZER_UNLOCKED;
    StoredWifiSettings currentSettings{};
    String softApSsid;
    std::atomic<bool> softApRunning{false};
    bool mdnsRunning = false;

    bool reconnectPending = false;
    uint32_t reconnectDeadlineMs = 0U;
    StoredWifiSettings pendingSettings{};

    bool staConnecting = false;
    bool staFallbackToAp = false;
    uint32_t staConnectStartMs = 0U;
};

extern WifiManager gWifiManager;

}
