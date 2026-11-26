#include "storage_nvs.h"
#include <Preferences.h>
#include <cstring>

namespace plotter {

namespace {

constexpr const char* NAMESPACE_CONFIG = "plt_cfg";
constexpr const char* KEY_CONFIG_BLOB = "cfg_v1";

constexpr const char* NAMESPACE_WIFI = "plt_wifi";
constexpr const char* KEY_WIFI_BLOB = "wifi_v1";

}

StorageNvs gStorageNvs;

PlotterConfigPayload StorageNvs::loadMachineConfig() const {
    PlotterConfigPayload loaded = plotter_default_config();
    Preferences prefs;
    if (!prefs.begin(NAMESPACE_CONFIG, true)) {
        return loaded;
    }
    if (prefs.getBytesLength(KEY_CONFIG_BLOB) == sizeof(PlotterConfigPayload)) {
        prefs.getBytes(KEY_CONFIG_BLOB, &loaded, sizeof(PlotterConfigPayload));
    }
    prefs.end();
    return loaded;
}

bool StorageNvs::saveMachineConfig(const PlotterConfigPayload& config) const {
    Preferences prefs;
    if (!prefs.begin(NAMESPACE_CONFIG, false)) {
        return false;
    }
    const size_t written = prefs.putBytes(KEY_CONFIG_BLOB, &config, sizeof(PlotterConfigPayload));
    prefs.end();
    return written == sizeof(PlotterConfigPayload);
}

StoredWifiSettings StorageNvs::loadWifiSettings() const {
    StoredWifiSettings settings{};
    settings.wifiMode = PLOTTER_WIFI_AUTO_FALLBACK;
    Preferences prefs;
    if (!prefs.begin(NAMESPACE_WIFI, true)) {
        return settings;
    }
    if (prefs.getBytesLength(KEY_WIFI_BLOB) == sizeof(StoredWifiSettings)) {
        prefs.getBytes(KEY_WIFI_BLOB, &settings, sizeof(StoredWifiSettings));
        settings.ssid[32] = '\0';
        settings.password[64] = '\0';
    }
    prefs.end();
    return settings;
}

bool StorageNvs::saveWifiSettings(const StoredWifiSettings& settings) const {
    StoredWifiSettings sanitized = settings;
    sanitized.ssid[32] = '\0';
    sanitized.password[64] = '\0';

    Preferences prefs;
    if (!prefs.begin(NAMESPACE_WIFI, false)) {
        return false;
    }
    const size_t written = prefs.putBytes(KEY_WIFI_BLOB, &sanitized, sizeof(StoredWifiSettings));
    prefs.end();
    return written == sizeof(StoredWifiSettings);
}

}