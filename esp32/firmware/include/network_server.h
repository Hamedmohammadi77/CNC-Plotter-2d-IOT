#pragma once
#include "board_config.h"

#include <ESPAsyncWebServer.h>
#include <FS.h>
#include <atomic>
#include <cstddef>
#include <cstdint>
#include <plotter_protocol.h>

namespace plotter {

class NetworkServer {
public:
    void initialize();
    void tick();
    uint16_t buildFeatureFlags() const;

private:
    static constexpr size_t RX_BUFFER_CAPACITY = 2048U;
    static constexpr uint32_t TELEMETRY_PERIOD_MS = 50U;
    static constexpr uint32_t AUTH_HANDSHAKE_TIMEOUT_MS = 10000U;
    static constexpr uint32_t UPLOAD_STALE_TIMEOUT_MS = 10000U;

    void configureHttpRoutes();
    void handleWebSocketEvent(
        AsyncWebSocket* wsServer,
        AsyncWebSocketClient* client,
        AwsEventType type,
        void* arg,
        uint8_t* data,
        size_t len
    );

    void onClientConnect(AsyncWebSocketClient* client);
    void onClientDisconnect(AsyncWebSocketClient* client);
    void processBinaryPayload(AsyncWebSocketClient* client, const uint8_t* data, size_t len);
    void dispatchFrame(AsyncWebSocketClient* client, const PlotterFrameView& view);

    void handleMotionFrame(AsyncWebSocketClient* client, const PlotterFrameView& view);
    void handleArcFrame(AsyncWebSocketClient* client, const PlotterFrameView& view);
    void handleJogFrame(AsyncWebSocketClient* client, const PlotterFrameView& view);
    void handleSystemFrame(AsyncWebSocketClient* client, const PlotterFrameView& view);
    void handleConfigSetFrame(AsyncWebSocketClient* client, const PlotterFrameView& view);
    void handlePingFrame(AsyncWebSocketClient* client, const PlotterFrameView& view);
    void handleAuthHandshakeFrame(AsyncWebSocketClient* client, const PlotterFrameView& view);
    void handleWifiConfigFrame(AsyncWebSocketClient* client, const PlotterFrameView& view);

    void sendFrame(AsyncWebSocketClient* client, uint8_t msgType, const void* payload, uint8_t payloadLen);
    void sendCmdAck(AsyncWebSocketClient* client, uint32_t refSeqId, uint8_t msgType, PlotterErrorCode err);
    void sendTelemetry(AsyncWebSocketClient* client);
    void sendConfigReport(AsyncWebSocketClient* client);

    bool isHttpAuthorized(AsyncWebServerRequest* request) const;
    void handleApiInfo(AsyncWebServerRequest* request);
    void handleApiGoto(AsyncWebServerRequest* request);
    void handleApiFilesList(AsyncWebServerRequest* request);
    void handleApiFilesDelete(AsyncWebServerRequest* request);
    void handleApiFilesRun(AsyncWebServerRequest* request);
    void handleApiFileUploadBody(
        AsyncWebServerRequest* request,
        uint8_t* data,
        size_t len,
        size_t index,
        size_t total
    );
    void handleApiFileUploadComplete(AsyncWebServerRequest* request);

    AsyncWebServer httpServer{SERVER_LISTEN_PORT};
    AsyncWebSocket webSocket{"/ws"};

    std::atomic<uint32_t> activeClientId{0U};
    std::atomic<uint32_t> lastActivityMs{0U};
    uint32_t lastTelemetryMs = 0U;
    uint8_t lastSentState = PLOTTER_STATE_BOOTING;

    uint8_t rxBuffer[RX_BUFFER_CAPACITY]{};
    size_t rxLength = 0U;
    bool rxInProgress = false;
    bool rxOverflowed = false;

    File uploadFile;
    String uploadPath;
    AsyncWebServerRequest* uploadOwner = nullptr;
    uint32_t uploadLastChunkMs = 0U;
    bool uploadActive = false;
    bool uploadFailed = false;
};

extern NetworkServer gNetworkServer;

}