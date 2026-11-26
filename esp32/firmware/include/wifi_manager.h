#pragma once

#include "storage_nvs.h"
#include <Arduino.h>
#include <cstdint>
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
    bool connectStationWithTimeout(const char* ssid, const char* password, uint32_t timeoutMs);
    void startSoftAccessPoint();
    void startMdnsAdvertisement();
    String buildDefaultSoftApSsid() const;

    StoredWifiSettings currentSettings{};
    String softApSsid;
    bool softApRunning = false;
    bool mdnsRunning = false;

    bool reconnectPending = false;
    uint32_t reconnectDeadlineMs = 0U;
    StoredWifiSettings pendingSettings{};
};

extern WifiManager gWifiManager;

}