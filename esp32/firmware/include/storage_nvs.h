#pragma once

#include <cstdint>
#include <plotter_protocol.h>

namespace plotter {

struct StoredWifiSettings {
    uint8_t wifiMode;
    char ssid[33];
    char password[65];
};

class StorageNvs {
public:
    PlotterConfigPayload loadMachineConfig() const;
    bool saveMachineConfig(const PlotterConfigPayload& config) const;

    StoredWifiSettings loadWifiSettings() const;
    bool saveWifiSettings(const StoredWifiSettings& settings) const;

    bool loadPairing(uint8_t outSecret[PLOTTER_AUTH_SECRET_SIZE], bool& outPaired) const;
    bool savePairing(const uint8_t secret[PLOTTER_AUTH_SECRET_SIZE], bool paired) const;
    bool clearPairing() const;
};

extern StorageNvs gStorageNvs;

}