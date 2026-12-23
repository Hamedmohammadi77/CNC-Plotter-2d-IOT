#include "storage_nvs.h"
#include <Preferences.h>
#include <cstring>

namespace plotter {

namespace {

constexpr const char* NAMESPACE_CONFIG = "plt_cfg";
constexpr const char* KEY_CONFIG_V2 = "cfg_v2";
constexpr uint32_t MAGIC_CONFIG = 0x504C5443U;
constexpr uint16_t VERSION_CONFIG = 2U;

constexpr const char* NAMESPACE_WIFI = "plt_wifi";
constexpr const char* KEY_WIFI_V2 = "wifi_v2";
constexpr uint32_t MAGIC_WIFI = 0x504C5457U;
constexpr uint16_t VERSION_WIFI = 2U;

constexpr const char* NAMESPACE_PAIR = "plt_pair";
constexpr const char* KEY_PAIR_V1 = "pair_v1";
constexpr uint32_t MAGIC_PAIR = 0x504C5450U;
constexpr uint16_t VERSION_PAIR = 1U;

struct __attribute__((packed)) PersistedConfigRecord {
    uint32_t magic;
    uint16_t version;
    uint16_t length;
    PlotterConfigPayload config;
    uint32_t crc32;
};

struct __attribute__((packed)) PersistedWifiRecord {
    uint32_t magic;
    uint16_t version;
    uint16_t length;
    StoredWifiSettings wifi;
    uint32_t crc32;
};

struct __attribute__((packed)) PersistedPairingRecord {
    uint32_t magic;
    uint16_t version;
    uint8_t isPaired;
    uint8_t reserved;
    uint8_t ownerSecret[PLOTTER_AUTH_SECRET_SIZE];
    uint32_t crc32;
};

uint32_t computeCrc32(const void* data, size_t len) {
    const auto* bytes = static_cast<const uint8_t*>(data);
    uint32_t crc = 0xFFFFFFFFU;
    for (size_t i = 0U; i < len; ++i) {
        crc ^= bytes[i];
        for (uint8_t b = 0U; b < 8U; ++b) {
            crc = (crc & 1U) ? ((crc >> 1U) ^ 0xEDB88320U) : (crc >> 1U);
        }
    }
    return ~crc;
}

}

StorageNvs gStorageNvs;

PlotterConfigPayload StorageNvs::loadMachineConfig() const {
    PlotterConfigPayload loaded = plotter_default_config();
    Preferences prefs;
    if (!prefs.begin(NAMESPACE_CONFIG, true)) {
        return loaded;
    }
    if (prefs.getBytesLength(KEY_CONFIG_V2) == sizeof(PersistedConfigRecord)) {
        PersistedConfigRecord rec{};
        prefs.getBytes(KEY_CONFIG_V2, &rec, sizeof(rec));
        const uint32_t expected = computeCrc32(&rec, offsetof(PersistedConfigRecord, crc32));
        if (rec.magic == MAGIC_CONFIG &&
            rec.version == VERSION_CONFIG &&
            rec.length == sizeof(PlotterConfigPayload) &&
            rec.crc32 == expected) {
            loaded = rec.config;
        }
    }
    prefs.end();
    return loaded;
}

bool StorageNvs::saveMachineConfig(const PlotterConfigPayload& config) const {
    PersistedConfigRecord rec{};
    rec.magic = MAGIC_CONFIG;
    rec.version = VERSION_CONFIG;
    rec.length = sizeof(PlotterConfigPayload);
    rec.config = config;
    rec.crc32 = computeCrc32(&rec, offsetof(PersistedConfigRecord, crc32));

    Preferences prefs;
    if (!prefs.begin(NAMESPACE_CONFIG, false)) {
        return false;
    }
    const size_t written = prefs.putBytes(KEY_CONFIG_V2, &rec, sizeof(rec));
    prefs.end();
    return written == sizeof(rec);
}

StoredWifiSettings StorageNvs::loadWifiSettings() const {
    StoredWifiSettings settings{};
    settings.wifiMode = PLOTTER_WIFI_AUTO_FALLBACK;
    Preferences prefs;
    if (!prefs.begin(NAMESPACE_WIFI, true)) {
        return settings;
    }
    if (prefs.getBytesLength(KEY_WIFI_V2) == sizeof(PersistedWifiRecord)) {
        PersistedWifiRecord rec{};
        prefs.getBytes(KEY_WIFI_V2, &rec, sizeof(rec));
        const uint32_t expected = computeCrc32(&rec, offsetof(PersistedWifiRecord, crc32));
        if (rec.magic == MAGIC_WIFI &&
            rec.version == VERSION_WIFI &&
            rec.length == sizeof(StoredWifiSettings) &&
            rec.crc32 == expected) {
            settings = rec.wifi;
            settings.ssid[32] = '\0';
            settings.password[64] = '\0';
        }
    }
    prefs.end();
    return settings;
}

bool StorageNvs::saveWifiSettings(const StoredWifiSettings& settings) const {
    PersistedWifiRecord rec{};
    rec.magic = MAGIC_WIFI;
    rec.version = VERSION_WIFI;
    rec.length = sizeof(StoredWifiSettings);
    rec.wifi = settings;
    rec.wifi.ssid[32] = '\0';
    rec.wifi.password[64] = '\0';
    rec.crc32 = computeCrc32(&rec, offsetof(PersistedWifiRecord, crc32));

    Preferences prefs;
    if (!prefs.begin(NAMESPACE_WIFI, false)) {
        return false;
    }
    const size_t written = prefs.putBytes(KEY_WIFI_V2, &rec, sizeof(rec));
    prefs.end();
    return written == sizeof(rec);
}

bool StorageNvs::loadPairing(uint8_t outSecret[PLOTTER_AUTH_SECRET_SIZE], bool& outPaired) const {
    std::memset(outSecret, 0, PLOTTER_AUTH_SECRET_SIZE);
    outPaired = false;
    Preferences prefs;
    if (!prefs.begin(NAMESPACE_PAIR, true)) {
        return false;
    }
    if (prefs.getBytesLength(KEY_PAIR_V1) == sizeof(PersistedPairingRecord)) {
        PersistedPairingRecord rec{};
        prefs.getBytes(KEY_PAIR_V1, &rec, sizeof(rec));
        const uint32_t expected = computeCrc32(&rec, offsetof(PersistedPairingRecord, crc32));
        if (rec.magic == MAGIC_PAIR &&
            rec.version == VERSION_PAIR &&
            rec.crc32 == expected &&
            rec.isPaired == 1U) {
            std::memcpy(outSecret, rec.ownerSecret, PLOTTER_AUTH_SECRET_SIZE);
            outPaired = true;
        }
    }
    prefs.end();
    return true;
}

bool StorageNvs::savePairing(const uint8_t secret[PLOTTER_AUTH_SECRET_SIZE], bool paired) const {
    PersistedPairingRecord rec{};
    rec.magic = MAGIC_PAIR;
    rec.version = VERSION_PAIR;
    rec.isPaired = paired ? 1U : 0U;
    rec.reserved = 0U;
    if (paired && secret != nullptr) {
        std::memcpy(rec.ownerSecret, secret, PLOTTER_AUTH_SECRET_SIZE);
    }
    rec.crc32 = computeCrc32(&rec, offsetof(PersistedPairingRecord, crc32));

    Preferences prefs;
    if (!prefs.begin(NAMESPACE_PAIR, false)) {
        return false;
    }
    const size_t written = prefs.putBytes(KEY_PAIR_V1, &rec, sizeof(rec));
    prefs.end();
    return written == sizeof(rec);
}

bool StorageNvs::clearPairing() const {
    Preferences prefs;
    if (!prefs.begin(NAMESPACE_PAIR, false)) {
        return false;
    }
    const bool ok = prefs.remove(KEY_PAIR_V1);
    prefs.end();
    return ok;
}

}