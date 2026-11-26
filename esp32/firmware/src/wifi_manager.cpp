#include "wifi_manager.h"
#include "board_config.h"
#include <ESPmDNS.h>
#include <WiFi.h>
#include <cstdio>
#include <cstring>

namespace plotter {

WifiManager gWifiManager;

void WifiManager::initialize() {
    softApSsid = buildDefaultSoftApSsid();
    currentSettings = gStorageNvs.loadWifiSettings();
    applyStoredSettings(currentSettings);
}

void WifiManager::tick() {
    if (reconnectPending && static_cast<int32_t>(millis() - reconnectDeadlineMs) >= 0) {
        reconnectPending = false;
        currentSettings = pendingSettings;
        applyStoredSettings(currentSettings);
    }
}

bool WifiManager::scheduleWifiConfigUpdate(const PlotterWifiConfigPayload& payload) {
    if (payload.wifi_mode > PLOTTER_WIFI_AP_STA) {
        return false;
    }

    StoredWifiSettings updated{};
    updated.wifiMode = payload.wifi_mode;
    std::memcpy(updated.ssid, payload.ssid, sizeof(updated.ssid));
    std::memcpy(updated.password, payload.password, sizeof(updated.password));
    updated.ssid[32] = '\0';
    updated.password[64] = '\0';

    if ((payload.flags & PLOTTER_WFLAG_PERSIST_NVS) != 0U) {
        if (!gStorageNvs.saveWifiSettings(updated)) {
            return false;
        }
    }

    if ((payload.flags & PLOTTER_WFLAG_RECONNECT_NOW) != 0U) {
        pendingSettings = updated;
        reconnectDeadlineMs = millis() + 400U;
        reconnectPending = true;
    } else {
        currentSettings = updated;
    }
    return true;
}

String WifiManager::buildDefaultSoftApSsid() const {
    const uint64_t efuseMac = ESP.getEfuseMac();
    char suffix[8]{};
    std::snprintf(suffix, sizeof(suffix), "%04X", static_cast<unsigned>((efuseMac >> 32U) & 0xFFFFU));
    return String(SOFTAP_SSID_PREFIX) + String(suffix);
}

bool WifiManager::connectStationWithTimeout(const char* ssid, const char* password, uint32_t timeoutMs) {
    if (ssid == nullptr || ssid[0] == '\0') {
        return false;
    }
    WiFi.begin(ssid, password);
    const uint32_t startMs = millis();
    while (WiFi.status() != WL_CONNECTED && (millis() - startMs) < timeoutMs) {
        delay(100);
    }
    return WiFi.status() == WL_CONNECTED;
}

void WifiManager::startSoftAccessPoint() {
    WiFi.softAP(softApSsid.c_str(), SOFTAP_DEFAULT_PASSWORD);
    softApRunning = true;
}

void WifiManager::startMdnsAdvertisement() {
    if (mdnsRunning) {
        MDNS.end();
        mdnsRunning = false;
    }
    if (MDNS.begin(DEVICE_MDNS_HOSTNAME)) {
        MDNS.addService("plotter", "tcp", SERVER_LISTEN_PORT);
        mdnsRunning = true;
    }
}

void WifiManager::applyStoredSettings(const StoredWifiSettings& settings) {
    WiFi.disconnect(true, false);
    WiFi.softAPdisconnect(true);
    softApRunning = false;
    delay(50);

    if (settings.wifiMode == PLOTTER_WIFI_AP_ONLY) {
        WiFi.mode(WIFI_AP);
        startSoftAccessPoint();
    } else if (settings.wifiMode == PLOTTER_WIFI_STA_ONLY) {
        WiFi.mode(WIFI_STA);
        connectStationWithTimeout(settings.ssid, settings.password, STA_CONNECT_TIMEOUT_MS);
    } else if (settings.wifiMode == PLOTTER_WIFI_AP_STA) {
        WiFi.mode(WIFI_AP_STA);
        startSoftAccessPoint();
        connectStationWithTimeout(settings.ssid, settings.password, STA_CONNECT_TIMEOUT_MS);
    } else {
        WiFi.mode(WIFI_STA);
        const bool connected = connectStationWithTimeout(settings.ssid, settings.password, STA_CONNECT_TIMEOUT_MS);
        if (!connected) {
            WiFi.disconnect(true, false);
            WiFi.mode(WIFI_AP);
            startSoftAccessPoint();
        }
    }

    startMdnsAdvertisement();
}

String WifiManager::activeIpString() const {
    if (WiFi.status() == WL_CONNECTED) {
        return WiFi.localIP().toString();
    }
    if (softApRunning) {
        return WiFi.softAPIP().toString();
    }
    return String("0.0.0.0");
}

String WifiManager::activeSsidString() const {
    if (WiFi.status() == WL_CONNECTED) {
        return WiFi.SSID();
    }
    return softApSsid;
}

uint8_t WifiManager::activeModeCode() const {
    return currentSettings.wifiMode;
}

bool WifiManager::isSoftApActive() const {
    return softApRunning;
}

}