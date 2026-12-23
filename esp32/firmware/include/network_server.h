#pragma once
#include "board_config.h"

#include <ESPAsyncWebServer.h>
#include <FS.h>
#include <atomic>
#include <cstddef>
#include <cstdint>
#include <cstring>
#include <plotter_protocol.h>

namespace plotter {

class NetworkServer {
public:
    void initialize();
    void tick();
    void notifyPairingReset();
    uint16_t buildFeatureFlags() const;

private:
    static constexpr size_t RX_BUFFER_CAPACITY = PLOTTER_MAX_WS_RX_BYTES;
    static constexpr uint32_t TELEMETRY_PERIOD_MS = 50U;
    static constexpr uint32_t AUTH_HANDSHAKE_TIMEOUT_MS = 10000U;
    static constexpr uint32_t UPLOAD_STALE_TIMEOUT_MS = 10000U;

    struct PltStreamValidator {
        uint8_t hdrBuf[sizeof(PlotterFileHeader)]{};
        size_t hdrPos = 0U;
        uint8_t frameHdr[PLOTTER_FRAME_HEADER_SIZE]{};
        size_t hdrFPos = 0U;
        uint8_t expectedPayload = 0U;
        size_t payloadPos = 0U;
        uint8_t runningCrc = 0U;
        uint32_t expectedPackets = 0U;
        uint32_t frameCount = 0U;
        bool inHeader = true;

        void reset() {
            std::memset(hdrBuf, 0, sizeof(hdrBuf));
            std::memset(frameHdr, 0, sizeof(frameHdr));
            hdrPos = 0U;
            hdrFPos = 0U;
            expectedPayload = 0U;
            payloadPos = 0U;
            runningCrc = 0U;
            expectedPackets = 0U;
            frameCount = 0U;
            inHeader = true;
        }

        void crcByte(uint8_t b) {
            runningCrc ^= b;
            for (uint8_t bit = 0U; bit < 8U; ++bit) {
                runningCrc = (runningCrc & 0x80U)
                    ? static_cast<uint8_t>((runningCrc << 1U) ^ 0x07U)
                    : static_cast<uint8_t>(runningCrc << 1U);
            }
        }

        bool feed(const uint8_t* data, size_t len) {
            for (size_t i = 0U; i < len; ++i) {
                const uint8_t b = data[i];
                if (inHeader) {
                    hdrBuf[hdrPos++] = b;
                    if (hdrPos == sizeof(PlotterFileHeader)) {
                        PlotterFileHeader hdr{};
                        std::memcpy(&hdr, hdrBuf, sizeof(hdr));
                        if (plotter_validate_file_header(&hdr) != PLOTTER_ERR_NONE) {
                            return false;
                        }
                        expectedPackets = hdr.packet_count;
                        inHeader = false;
                        hdrFPos = 0U;
                        payloadPos = 0U;
                        runningCrc = 0U;
                    }
                    continue;
                }
                if (hdrFPos < PLOTTER_FRAME_HEADER_SIZE) {
                    frameHdr[hdrFPos++] = b;
                    crcByte(b);
                    if (hdrFPos == PLOTTER_FRAME_HEADER_SIZE) {
                        const uint16_t magic = static_cast<uint16_t>(frameHdr[0]) |
                                               (static_cast<uint16_t>(frameHdr[1]) << 8U);
                        const uint8_t payloadLen = frameHdr[3];
                        if (magic != PLOTTER_MAGIC_DOWNSTREAM || payloadLen > PLOTTER_MAX_PAYLOAD_SIZE) {
                            return false;
                        }
                        expectedPayload = payloadLen;
                        payloadPos = 0U;
                    }
                    continue;
                }
                if (payloadPos < expectedPayload) {
                    ++payloadPos;
                    crcByte(b);
                    continue;
                }
                if (b != runningCrc) {
                    return false;
                }
                ++frameCount;
                hdrFPos = 0U;
                payloadPos = 0U;
                runningCrc = 0U;
            }
            return true;
        }

        bool finish() const {
            return !inHeader && hdrFPos == 0U && payloadPos == 0U && frameCount == expectedPackets;
        }
    };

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
    void handlePairRequestFrame(AsyncWebSocketClient* client, const PlotterFrameView& view);
    void handleWifiConfigFrame(AsyncWebSocketClient* client, const PlotterFrameView& view);

    void sendFrame(AsyncWebSocketClient* client, uint8_t msgType, const void* payload, uint8_t payloadLen);
    void sendCmdAck(AsyncWebSocketClient* client, uint32_t refSeqId, uint8_t msgType, PlotterErrorCode err);
    void sendTelemetry(AsyncWebSocketClient* client);
    void sendDebugTelemetry(AsyncWebSocketClient* client);
    void sendConfigReport(AsyncWebSocketClient* client);

    bool isHttpAuthorized(AsyncWebServerRequest* request);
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
    void handleApiMetaUploadBody(
        AsyncWebServerRequest* request,
        uint8_t* data,
        size_t len,
        size_t index,
        size_t total
    );
    void handleApiMetaUploadComplete(AsyncWebServerRequest* request);

    AsyncWebServer httpServer{SERVER_LISTEN_PORT};
    AsyncWebSocket webSocket{"/ws"};

    std::atomic<uint32_t> activeClientId{0U};
    std::atomic<uint32_t> clientConnectedAtMs{0U};
    std::atomic<uint32_t> lastActivityMs{0U};
    std::atomic<bool> debugTelemEnabled{false};
    uint32_t lastTelemetryMs = 0U;
    uint32_t lastDebugTelemMs = 0U;
    uint8_t lastSentState = PLOTTER_STATE_BOOTING;

    uint8_t rxBuffer[RX_BUFFER_CAPACITY]{};
    size_t rxLength = 0U;
    bool rxInProgress = false;
    bool rxOverflowed = false;

    File uploadFile;
    String uploadPath;
    PltStreamValidator pltValidator{};
    AsyncWebServerRequest* uploadOwner = nullptr;
    uint32_t uploadLastChunkMs = 0U;
    uint16_t uploadErrorCode = 400U;
    bool uploadActive = false;
    bool uploadFailed = false;

    uint8_t metaUploadBuf[PLOTTER_FILE_META_MAX_BYTES]{};
    size_t metaUploadLen = 0U;
    AsyncWebServerRequest* metaUploadOwner = nullptr;
    uint32_t metaUploadLastChunkMs = 0U;
    bool metaUploadFailed = false;
};

extern NetworkServer gNetworkServer;

}
