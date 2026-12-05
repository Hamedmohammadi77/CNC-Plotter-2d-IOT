#include "network_server.h"
#include "auth_session.h"
#include "board_config.h"
#include "machine_state.h"
#include "motion_engine.h"
#include "offline_gallery.h"
#include "stepper_driver.h"
#include "storage_nvs.h"
#include "wifi_manager.h"
#include <LittleFS.h>
#include <cstring>
#include <esp_timer.h>

namespace plotter {

NetworkServer gNetworkServer;

void NetworkServer::initialize() {
    webSocket.onEvent([this](
        AsyncWebSocket* wsServer,
        AsyncWebSocketClient* client,
        AwsEventType type,
        void* arg,
        uint8_t* data,
        size_t len
    ) {
        handleWebSocketEvent(wsServer, client, type, arg, data, len);
    });
    httpServer.addHandler(&webSocket);
    configureHttpRoutes();
    httpServer.begin();
}

uint16_t NetworkServer::buildFeatureFlags() const {
    uint16_t flags = PLOTTER_FEAT_FW_BACKLASH | PLOTTER_FEAT_WIFI_PROV;
    if (gAuthSession.isAuthRequired()) flags |= PLOTTER_FEAT_AUTH_REQUIRED;
    if (PLOTTER_ENABLE_TFT_HUD != 0) flags |= PLOTTER_FEAT_TFT_HUD;
    if (PLOTTER_ENABLE_KEYPAD != 0) flags |= PLOTTER_FEAT_KEYPAD;
    if (gOfflineGallery.isMounted()) flags |= PLOTTER_FEAT_LITTLEFS;
    if (PLOTTER_ENABLE_CHIPTUNE != 0) flags |= PLOTTER_FEAT_CHIPTUNE;
    return flags;
}

void NetworkServer::tick() {
    webSocket.cleanupClients();
    const uint32_t clientId = activeClientId.load(std::memory_order_acquire);
    if (clientId == 0U) {
        return;
    }

    const uint32_t nowMs = millis();
    AsyncWebSocketClient* client = webSocket.client(clientId);

    if (gAuthSession.isAuthRequired() && !gAuthSession.isClientAuthorized()) {
        if (gAuthSession.hasChallengeTimedOut(AUTH_HANDSHAKE_TIMEOUT_MS) &&
            client != nullptr && client->status() == WS_CONNECTED) {
            client->close();
        }
        return;
    }

    const uint8_t state = gMachine.systemState.load(std::memory_order_acquire);
    const bool offlineActive = gMachine.isOfflineJobActive.load(std::memory_order_acquire);
    const uint32_t lastSeenMs = lastActivityMs.load(std::memory_order_acquire);

    if (state == PLOTTER_STATE_STREAMING && !offlineActive &&
        (nowMs - lastSeenMs) > PLOTTER_COMM_TIMEOUT_MS) {
        gMachine.activeError.store(PLOTTER_ERR_COMM_TIMEOUT, std::memory_order_release);
        gMachine.pauseRequested.store(true, std::memory_order_release);
    }

    const bool stateChanged = (state != lastSentState);
    if (stateChanged || (nowMs - lastTelemetryMs) >= TELEMETRY_PERIOD_MS) {
        if (client != nullptr && client->status() == WS_CONNECTED && client->canSend()) {
            sendTelemetry(client);
            lastTelemetryMs = nowMs;
            lastSentState = state;
        }
    }
}

void NetworkServer::handleWebSocketEvent(
    AsyncWebSocket* wsServer,
    AsyncWebSocketClient* client,
    AwsEventType type,
    void* arg,
    uint8_t* data,
    size_t len
) {
    (void)wsServer;
    if (type == WS_EVT_CONNECT) {
        onClientConnect(client);
        return;
    }
    if (type == WS_EVT_DISCONNECT) {
        onClientDisconnect(client);
        return;
    }
    if (type != WS_EVT_DATA || client->id() != activeClientId.load(std::memory_order_acquire)) {
        return;
    }

    if (!gAuthSession.isAuthRequired() || gAuthSession.isClientAuthorized()) {
        lastActivityMs.store(millis(), std::memory_order_release);
        gAuthSession.refreshSessionLease();
    }
    const auto* info = reinterpret_cast<const AwsFrameInfo*>(arg);
    if (info->opcode != WS_BINARY && info->opcode != WS_CONTINUATION) {
        return;
    }

    if (info->index == 0U && info->opcode == WS_BINARY) {
        rxLength = 0U;
        rxOverflowed = false;
        rxInProgress = true;
    }
    if (!rxInProgress) {
        return;
    }

    if ((rxLength + len) <= RX_BUFFER_CAPACITY) {
        if (len > 0U) {
            std::memcpy(rxBuffer + rxLength, data, len);
            rxLength += len;
        }
    } else {
        rxOverflowed = true;
    }

    if (info->final && (info->index + len) == info->len) {
        rxInProgress = false;
        if (rxOverflowed) {
            sendCmdAck(client, 0U, 0U, PLOTTER_ERR_INVALID_FRAME);
        } else {
            processBinaryPayload(client, rxBuffer, rxLength);
        }
        rxLength = 0U;
    }
}

void NetworkServer::onClientConnect(AsyncWebSocketClient* client) {
    const uint32_t currentId = activeClientId.load(std::memory_order_acquire);
    if (currentId != 0U && currentId != client->id()) {
        AsyncWebSocketClient* existing = webSocket.client(currentId);
        const bool existingUnauth =
            gAuthSession.isAuthRequired() && !gAuthSession.isClientAuthorized();
        const bool existingStale =
            (existing == nullptr) ||
            (existing->status() != WS_CONNECTED) ||
            existingUnauth ||
            ((millis() - lastActivityMs.load(std::memory_order_acquire)) > PLOTTER_COMM_TIMEOUT_MS);

        if (!existingStale) {
            sendCmdAck(client, 0U, 0U, PLOTTER_ERR_CLIENT_BUSY);
            client->close(PLOTTER_WS_CLOSE_CLIENT_BUSY, "busy");
            return;
        }
        if (existing != nullptr) {
            existing->close();
        }
    }

    activeClientId.store(client->id(), std::memory_order_release);
    lastActivityMs.store(millis(), std::memory_order_release);
    rxLength = 0U;
    rxInProgress = false;
    rxOverflowed = false;

    if (gAuthSession.isAuthRequired()) {
        const PlotterAuthChallengePayload challenge = gAuthSession.beginClientChallenge();
        sendFrame(client, PLOTTER_MSG_AUTH_CHALLENGE, &challenge, sizeof(challenge));
    } else {
        gAuthSession.resetClientSession();
        sendConfigReport(client);
        sendTelemetry(client);
    }
}

void NetworkServer::onClientDisconnect(AsyncWebSocketClient* client) {
    if (client->id() != activeClientId.load(std::memory_order_acquire)) {
        return;
    }
    activeClientId.store(0U, std::memory_order_release);
    rxInProgress = false;
    gAuthSession.resetClientSession();

    const uint8_t state = gMachine.systemState.load(std::memory_order_acquire);
    if (state == PLOTTER_STATE_STREAMING && !gMachine.isOfflineJobActive.load(std::memory_order_acquire)) {
        gMachine.activeError.store(PLOTTER_ERR_COMM_TIMEOUT, std::memory_order_release);
        gMachine.pauseRequested.store(true, std::memory_order_release);
    }
}

void NetworkServer::processBinaryPayload(AsyncWebSocketClient* client, const uint8_t* data, size_t len) {
    size_t offset = 0U;
    while (offset < len) {
        PlotterFrameView view{};
        const PlotterErrorCode validation =
            plotter_validate_frame(data + offset, len - offset, PLOTTER_MAGIC_DOWNSTREAM, &view);
        if (validation != PLOTTER_ERR_NONE) {
            gMachine.activeError.store(validation, std::memory_order_release);
            sendCmdAck(client, 0U, 0U, validation);
            return;
        }
        dispatchFrame(client, view);
        offset += view.frame_len;
    }
}

void NetworkServer::dispatchFrame(AsyncWebSocketClient* client, const PlotterFrameView& view) {
    const bool bypassAuth =
        view.msg_type == PLOTTER_MSG_AUTH_HANDSHAKE ||
        view.msg_type == PLOTTER_MSG_PING ||
        view.msg_type == PLOTTER_MSG_CONFIG_GET;

    if (!bypassAuth && !gAuthSession.isClientAuthorized()) {
        sendCmdAck(client, 0U, view.msg_type, PLOTTER_ERR_AUTH_REQUIRED);
        return;
    }

    switch (view.msg_type) {
        case PLOTTER_MSG_MOTION:
            handleMotionFrame(client, view);
            break;
        case PLOTTER_MSG_ARC:
            handleArcFrame(client, view);
            break;
        case PLOTTER_MSG_JOG:
            handleJogFrame(client, view);
            break;
        case PLOTTER_MSG_SYSTEM:
            handleSystemFrame(client, view);
            break;
        case PLOTTER_MSG_CONFIG_GET:
            sendConfigReport(client);
            break;
        case PLOTTER_MSG_CONFIG_SET:
            handleConfigSetFrame(client, view);
            break;
        case PLOTTER_MSG_PING:
            handlePingFrame(client, view);
            break;
        case PLOTTER_MSG_AUTH_HANDSHAKE:
            handleAuthHandshakeFrame(client, view);
            break;
        case PLOTTER_MSG_WIFI_CONFIG:
            handleWifiConfigFrame(client, view);
            break;
        default:
            sendCmdAck(client, 0U, view.msg_type, PLOTTER_ERR_UNSUPPORTED_MSG);
            break;
    }
}

void NetworkServer::handleMotionFrame(AsyncWebSocketClient* client, const PlotterFrameView& view) {
    PlotterMotionPayload payload{};
    if (!plotter_read_payload(&view, &payload, sizeof(payload))) {
        sendCmdAck(client, 0U, PLOTTER_MSG_MOTION, PLOTTER_ERR_INVALID_FRAME);
        return;
    }

    const uint8_t state = gMachine.systemState.load(std::memory_order_acquire);
    if (state != PLOTTER_STATE_STREAMING || gMachine.isOfflineJobActive.load(std::memory_order_acquire)) {
        sendCmdAck(client, payload.seq_id, PLOTTER_MSG_MOTION, PLOTTER_ERR_INVALID_STATE);
        return;
    }

    MotionBlock block{};
    block.seqId = payload.seq_id;
    block.cmd = payload.cmd;
    block.flags = payload.flags;
    block.targetX = payload.target_x;
    block.targetY = payload.target_y;
    block.targetZ = payload.target_z;
    block.stepDelayUs = payload.step_delay_us;

    if (!gMachine.motionQueue.tryPush(block)) {
        gMachine.activeError.store(PLOTTER_ERR_BUFFER_OVERRUN, std::memory_order_release);
        sendCmdAck(client, payload.seq_id, PLOTTER_MSG_MOTION, PLOTTER_ERR_BUFFER_OVERRUN);
    }
}

void NetworkServer::handleArcFrame(AsyncWebSocketClient* client, const PlotterFrameView& view) {
    PlotterArcPayload payload{};
    const uint32_t seqId = plotter_read_payload(&view, &payload, sizeof(payload)) ? payload.seq_id : 0U;
    sendCmdAck(client, seqId, PLOTTER_MSG_ARC, PLOTTER_ERR_UNSUPPORTED_MSG);
}

void NetworkServer::handleJogFrame(AsyncWebSocketClient* client, const PlotterFrameView& view) {
    PlotterJogPayload payload{};
    if (!plotter_read_payload(&view, &payload, sizeof(payload)) || payload.axis > PLOTTER_AXIS_Z) {
        sendCmdAck(client, 0U, PLOTTER_MSG_JOG, PLOTTER_ERR_INVALID_FRAME);
        return;
    }
    if (gMachine.systemState.load(std::memory_order_acquire) != PLOTTER_STATE_IDLE) {
        sendCmdAck(client, 0U, PLOTTER_MSG_JOG, PLOTTER_ERR_INVALID_STATE);
        return;
    }

    JogRequest req{};
    req.stepDelta = payload.step_delta;
    req.stepDelayUs = payload.step_delay_us;
    req.axis = payload.axis;
    req.bypassSoftLimits = (payload.flags & PLOTTER_JFLAG_BYPASS_LIMITS) != 0U;

    const PlotterErrorCode err =
        gMachine.submitJogRequest(req) ? PLOTTER_ERR_NONE : PLOTTER_ERR_INVALID_STATE;
    sendCmdAck(client, 0U, PLOTTER_MSG_JOG, err);
}

void NetworkServer::handleSystemFrame(AsyncWebSocketClient* client, const PlotterFrameView& view) {
    PlotterSystemPayload payload{};
    if (!plotter_read_payload(&view, &payload, sizeof(payload))) {
        sendCmdAck(client, 0U, PLOTTER_MSG_SYSTEM, PLOTTER_ERR_INVALID_FRAME);
        return;
    }

    const uint8_t state = gMachine.systemState.load(std::memory_order_acquire);
    PlotterErrorCode result = PLOTTER_ERR_NONE;

    switch (payload.action) {
        case PLOTTER_SYS_EMERGENCY_STOP:
            gOfflineGallery.stopOfflineJob();
            gMotionEngine.triggerEmergencyStopImmediate();
            sendCmdAck(client, 0U, PLOTTER_MSG_SYSTEM, PLOTTER_ERR_NONE);
            sendTelemetry(client);
            return;

        case PLOTTER_SYS_CLEAR_ERROR:
            gMachine.activeError.store(PLOTTER_ERR_NONE, std::memory_order_release);
            if (state == PLOTTER_STATE_ERROR || state == PLOTTER_STATE_ESTOP_LATCH) {
                gMachine.systemState.store(PLOTTER_STATE_IDLE, std::memory_order_release);
            }
            break;

        case PLOTTER_SYS_REQUEST_TELEMETRY:
            sendTelemetry(client);
            return;

        case PLOTTER_SYS_SET_ZERO:
            if (state != PLOTTER_STATE_IDLE) {
                result = PLOTTER_ERR_INVALID_STATE;
            } else {
                gMachine.zeroAxes(payload.param);
            }
            break;

        case PLOTTER_SYS_HOME:
            result = gMotionEngine.requestSafeReturnHome(payload.param == 1U)
                ? PLOTTER_ERR_NONE : PLOTTER_ERR_INVALID_STATE;
            break;

        case PLOTTER_SYS_PAUSE:
            if (state != PLOTTER_STATE_STREAMING) {
                result = PLOTTER_ERR_INVALID_STATE;
            } else {
                gMachine.pauseRequested.store(true, std::memory_order_release);
            }
            break;

        case PLOTTER_SYS_RESUME:
            if (state != PLOTTER_STATE_HOLD_PAUSED) {
                result = PLOTTER_ERR_INVALID_STATE;
            } else {
                gMachine.activeError.store(PLOTTER_ERR_NONE, std::memory_order_release);
                gMachine.resumeRequested.store(true, std::memory_order_release);
            }
            break;

        case PLOTTER_SYS_FLUSH_QUEUE:
            if (state != PLOTTER_STATE_IDLE && state != PLOTTER_STATE_HOLD_PAUSED) {
                result = PLOTTER_ERR_INVALID_STATE;
            } else if (!gMachine.requestQueueFlushAndWait(50U)) {
                result = PLOTTER_ERR_INVALID_STATE;
            }
            break;

        case PLOTTER_SYS_DEENERGIZE:
            if (state != PLOTTER_STATE_IDLE && state != PLOTTER_STATE_HOLD_PAUSED) {
                result = PLOTTER_ERR_INVALID_STATE;
            } else {
                gStepperDriver.deenergizeAll();
            }
            break;

        case PLOTTER_SYS_PLAY_JINGLE:
            if (state != PLOTTER_STATE_IDLE) {
                result = PLOTTER_ERR_INVALID_STATE;
            } else {
                result = gMachine.submitImmediateTask(ImmediateMotionTask::PLAY_JINGLE, payload.param)
                    ? PLOTTER_ERR_NONE : PLOTTER_ERR_INVALID_STATE;
            }
            break;

        case PLOTTER_SYS_BEGIN_JOB:
            if (state != PLOTTER_STATE_IDLE) {
                result = PLOTTER_ERR_INVALID_STATE;
            } else if (!gMachine.requestQueueFlushAndWait(50U)) {
                result = PLOTTER_ERR_INVALID_STATE;
            } else {
                gMachine.lastCompletedSeqId.store(0U, std::memory_order_release);
                gMachine.activeError.store(PLOTTER_ERR_NONE, std::memory_order_release);
                gMachine.isOfflineJobActive.store(false, std::memory_order_release);
                gMachine.isDryRunActive.store(payload.param == 1U, std::memory_order_release);
                gMachine.systemState.store(PLOTTER_STATE_STREAMING, std::memory_order_release);
            }
            break;

        case PLOTTER_SYS_PEN_UP:
            if (state != PLOTTER_STATE_IDLE) {
                result = PLOTTER_ERR_INVALID_STATE;
            } else {
                result = gMachine.submitImmediateTask(ImmediateMotionTask::PEN_UP, 0U)
                    ? PLOTTER_ERR_NONE : PLOTTER_ERR_INVALID_STATE;
            }
            break;

        case PLOTTER_SYS_PEN_DOWN:
            if (state != PLOTTER_STATE_IDLE) {
                result = PLOTTER_ERR_INVALID_STATE;
            } else {
                result = gMachine.submitImmediateTask(ImmediateMotionTask::PEN_DOWN, 0U)
                    ? PLOTTER_ERR_NONE : PLOTTER_ERR_INVALID_STATE;
            }
            break;

        default:
            result = PLOTTER_ERR_UNSUPPORTED_MSG;
            break;
    }

    sendCmdAck(client, 0U, PLOTTER_MSG_SYSTEM, result);
}

void NetworkServer::handleConfigSetFrame(AsyncWebSocketClient* client, const PlotterFrameView& view) {
    PlotterConfigPayload payload{};
    if (!plotter_read_payload(&view, &payload, sizeof(payload))) {
        sendCmdAck(client, 0U, PLOTTER_MSG_CONFIG_SET, PLOTTER_ERR_INVALID_FRAME);
        return;
    }
    const uint8_t state = gMachine.systemState.load(std::memory_order_acquire);
    if (state != PLOTTER_STATE_IDLE && state != PLOTTER_STATE_HOLD_PAUSED) {
        sendCmdAck(client, 0U, PLOTTER_MSG_CONFIG_SET, PLOTTER_ERR_INVALID_STATE);
        return;
    }

    const PlotterConfigPayload sanitized = gMachine.sanitizeConfig(payload);
    if ((payload.flags & PLOTTER_CFLAG_APPLY_NOW) != 0U) {
        gMachine.applyConfig(sanitized);
    }
    if ((payload.flags & PLOTTER_CFLAG_PERSIST_NVS) != 0U) {
        gStorageNvs.saveMachineConfig(sanitized);
    }
    sendCmdAck(client, 0U, PLOTTER_MSG_CONFIG_SET, PLOTTER_ERR_NONE);
}

void NetworkServer::handlePingFrame(AsyncWebSocketClient* client, const PlotterFrameView& view) {
    PlotterPingPayload ping{};
    if (!plotter_read_payload(&view, &ping, sizeof(ping))) {
        sendCmdAck(client, 0U, PLOTTER_MSG_PING, PLOTTER_ERR_INVALID_FRAME);
        return;
    }
    PlotterPongPayload pong{};
    pong.ping_id = ping.ping_id;
    pong.client_time_ms = ping.client_time_ms;
    pong.server_uptime_ms = static_cast<uint64_t>(esp_timer_get_time() / 1000LL);
    sendFrame(client, PLOTTER_MSG_PONG, &pong, sizeof(pong));
}

void NetworkServer::handleAuthHandshakeFrame(AsyncWebSocketClient* client, const PlotterFrameView& view) {
    PlotterAuthHandshakePayload handshake{};
    if (!plotter_read_payload(&view, &handshake, sizeof(handshake))) {
        sendCmdAck(client, 0U, PLOTTER_MSG_AUTH_HANDSHAKE, PLOTTER_ERR_INVALID_FRAME);
        return;
    }
    const PlotterAuthResultPayload result = gAuthSession.verifyHandshake(handshake);
    sendFrame(client, PLOTTER_MSG_AUTH_RESULT, &result, sizeof(result));
    if (result.status == PLOTTER_AUTH_OK) {
        lastActivityMs.store(millis(), std::memory_order_release);
        sendConfigReport(client);
        sendTelemetry(client);
    } else if (result.status == PLOTTER_AUTH_EXPIRED) {
        client->close();
    }
}

void NetworkServer::handleWifiConfigFrame(AsyncWebSocketClient* client, const PlotterFrameView& view) {
    PlotterWifiConfigPayload payload{};
    if (!plotter_read_payload(&view, &payload, sizeof(payload))) {
        sendCmdAck(client, 0U, PLOTTER_MSG_WIFI_CONFIG, PLOTTER_ERR_INVALID_FRAME);
        return;
    }
    if (gMachine.systemState.load(std::memory_order_acquire) != PLOTTER_STATE_IDLE) {
        sendCmdAck(client, 0U, PLOTTER_MSG_WIFI_CONFIG, PLOTTER_ERR_INVALID_STATE);
        return;
    }
    const PlotterErrorCode err =
        gWifiManager.scheduleWifiConfigUpdate(payload) ? PLOTTER_ERR_NONE : PLOTTER_ERR_INVALID_FRAME;
    sendCmdAck(client, 0U, PLOTTER_MSG_WIFI_CONFIG, err);
}

void NetworkServer::sendFrame(
    AsyncWebSocketClient* client,
    uint8_t msgType,
    const void* payload,
    uint8_t payloadLen
) {
    if (client == nullptr || client->status() != WS_CONNECTED) {
        return;
    }
    uint8_t frameBuf[PLOTTER_MAX_FRAME_SIZE]{};
    const size_t frameLen = plotter_encode_frame(
        PLOTTER_MAGIC_UPSTREAM,
        msgType,
        payload,
        payloadLen,
        frameBuf,
        sizeof(frameBuf)
    );
    if (frameLen > 0U) {
        client->binary(frameBuf, frameLen);
    }
}

void NetworkServer::sendCmdAck(
    AsyncWebSocketClient* client,
    uint32_t refSeqId,
    uint8_t msgType,
    PlotterErrorCode err
) {
    PlotterCmdAckPayload ack{};
    ack.ref_seq_id = refSeqId;
    ack.acked_msg_type = msgType;
    ack.error_code = static_cast<uint8_t>(err);
    ack.free_slots = gMachine.motionQueue.freeSlotCount();
    ack.state = gMachine.systemState.load(std::memory_order_acquire);
    sendFrame(client, PLOTTER_MSG_CMD_ACK, &ack, sizeof(ack));
}

void NetworkServer::sendTelemetry(AsyncWebSocketClient* client) {
    const PlotterTelemetryPayload telemetry =
        gMachine.buildTelemetrySnapshot(gStepperDriver.activeCoilMask());
    sendFrame(client, PLOTTER_MSG_TELEMETRY, &telemetry, sizeof(telemetry));
}

void NetworkServer::sendConfigReport(AsyncWebSocketClient* client) {
    const PlotterConfigReportPayload report = gMachine.buildConfigReport(buildFeatureFlags());
    sendFrame(client, PLOTTER_MSG_CONFIG_REPORT, &report, sizeof(report));
}

void NetworkServer::configureHttpRoutes() {
    httpServer.on("/api/info", HTTP_GET, [this](AsyncWebServerRequest* request) {
        handleApiInfo(request);
    });
    httpServer.on("/api/goto", HTTP_GET, [this](AsyncWebServerRequest* request) {
        handleApiGoto(request);
    });
    httpServer.on("/api/files", HTTP_GET, [this](AsyncWebServerRequest* request) {
        handleApiFilesList(request);
    });
    httpServer.on("/api/files", HTTP_DELETE, [this](AsyncWebServerRequest* request) {
        handleApiFilesDelete(request);
    });
    httpServer.on("/api/files/run", HTTP_POST, [this](AsyncWebServerRequest* request) {
        handleApiFilesRun(request);
    });
    httpServer.on(
        "/api/files",
        HTTP_POST,
        [this](AsyncWebServerRequest* request) { handleApiFileUploadComplete(request); },
        nullptr,
        [this](AsyncWebServerRequest* request, uint8_t* data, size_t len, size_t index, size_t total) {
            handleApiFileUploadBody(request, data, len, index, total);
        }
    );
}

bool NetworkServer::isHttpAuthorized(AsyncWebServerRequest* request) const {
    if (!gAuthSession.isAuthRequired()) {
        return true;
    }
    if (!request->hasHeader("X-Plotter-Auth")) {
        return false;
    }
    return gAuthSession.verifySecretHex(request->getHeader("X-Plotter-Auth")->value().c_str());
}

void NetworkServer::handleApiInfo(AsyncWebServerRequest* request) {
    String json = "{";
    json += "\"name\":\"" + String(DEVICE_MDNS_HOSTNAME) + "\",";
    json += "\"fw_version\":" + String(FIRMWARE_VERSION_CODE) + ",";
    json += "\"protocol_version\":" + String(PLOTTER_PROTOCOL_VERSION) + ",";
    json += "\"boot_id\":" + String(gMachine.bootId) + ",";
    json += "\"auth_required\":" + String(gAuthSession.isAuthRequired() ? "true" : "false") + ",";
    json += "\"wifi_mode\":" + String(gWifiManager.activeModeCode()) + ",";
    json += "\"ip\":\"" + gWifiManager.activeIpString() + "\",";
    json += "\"free_heap\":" + String(ESP.getFreeHeap()) + ",";
    json += "\"fs_free_bytes\":" + String(gOfflineGallery.freeBytes());
    json += "}";
    request->send(200, "application/json", json);
}

void NetworkServer::handleApiGoto(AsyncWebServerRequest* request) {
    if (!isHttpAuthorized(request)) {
        request->send(401, "application/json", "{\"error\":\"unauthorized\"}");
        return;
    }
    if (!request->hasParam("x") || !request->hasParam("y")) {
        request->send(400, "application/json", "{\"error\":\"missing_xy\"}");
        return;
    }
    const float xMm = request->getParam("x")->value().toFloat();
    const float yMm = request->getParam("y")->value().toFloat();
    if (!gMotionEngine.requestSafeMoveToMm(xMm, yMm)) {
        request->send(409, "application/json", "{\"error\":\"busy_or_invalid_state\"}");
        return;
    }
    request->send(200, "application/json", "{\"ok\":true}");
}

void NetworkServer::handleApiFilesList(AsyncWebServerRequest* request) {
    if (!isHttpAuthorized(request)) {
        request->send(401, "application/json", "{\"error\":\"unauthorized\"}");
        return;
    }
    request->send(200, "application/json", gOfflineGallery.buildFileListJson());
}

void NetworkServer::handleApiFilesDelete(AsyncWebServerRequest* request) {
    if (!isHttpAuthorized(request)) {
        request->send(401, "application/json", "{\"error\":\"unauthorized\"}");
        return;
    }
    if (!request->hasParam("name")) {
        request->send(400, "application/json", "{\"error\":\"missing_name\"}");
        return;
    }
    const String name = request->getParam("name")->value();
    if (!gOfflineGallery.deleteFile(name.c_str())) {
        request->send(409, "application/json", "{\"error\":\"delete_failed\"}");
        return;
    }
    request->send(200, "application/json", "{\"ok\":true}");
}

void NetworkServer::handleApiFilesRun(AsyncWebServerRequest* request) {
    if (!isHttpAuthorized(request)) {
        request->send(401, "application/json", "{\"error\":\"unauthorized\"}");
        return;
    }
    if (!request->hasParam("name")) {
        request->send(400, "application/json", "{\"error\":\"missing_name\"}");
        return;
    }
    const String name = request->getParam("name")->value();
    if (!gOfflineGallery.startOfflineJob(name.c_str())) {
        request->send(409, "application/json", "{\"error\":\"start_failed\"}");
        return;
    }
    request->send(200, "application/json", "{\"ok\":true}");
}

void NetworkServer::handleApiFileUploadBody(
    AsyncWebServerRequest* request,
    uint8_t* data,
    size_t len,
    size_t index,
    size_t total
) {
    const uint32_t nowMs = millis();

    if (index == 0U) {
        if (uploadActive && uploadOwner != request) {
            if ((nowMs - uploadLastChunkMs) <= UPLOAD_STALE_TIMEOUT_MS) {
                return;
            }
            if (uploadFile) {
                uploadFile.close();
                LittleFS.remove(uploadPath);
            }
            uploadActive = false;
            uploadOwner = nullptr;
        }

        uploadOwner = request;
        uploadLastChunkMs = nowMs;
        uploadFailed = false;
        uploadActive = false;
        uploadPath = "";

        request->onDisconnect([this, request]() {
            if (uploadOwner == request) {
                if (uploadActive && uploadFile) {
                    uploadFile.close();
                    LittleFS.remove(uploadPath);
                }
                uploadActive = false;
                uploadOwner = nullptr;
            }
        });

        if (!isHttpAuthorized(request) ||
            !gOfflineGallery.isMounted() ||
            gMachine.systemState.load(std::memory_order_acquire) != PLOTTER_STATE_IDLE ||
            !request->hasParam("name") ||
            total < sizeof(PlotterFileHeader) ||
            total > gOfflineGallery.freeBytes()) {
            uploadFailed = true;
            return;
        }

        const String name = request->getParam("name")->value();
        if (!gOfflineGallery.resolveSafeFilePath(name.c_str(), uploadPath)) {
            uploadFailed = true;
            return;
        }

        uploadFile = LittleFS.open(uploadPath, "w");
        if (!uploadFile) {
            uploadFailed = true;
            return;
        }
        uploadActive = true;
    }

    if (uploadOwner != request || uploadFailed || !uploadActive) {
        return;
    }

    uploadLastChunkMs = nowMs;
    if (len > 0U && uploadFile.write(data, len) != len) {
        uploadFile.close();
        LittleFS.remove(uploadPath);
        uploadActive = false;
        uploadFailed = true;
        return;
    }

    if ((index + len) >= total) {
        uploadFile.close();
        uploadActive = false;

        File verifyFile = LittleFS.open(uploadPath, "r");
        PlotterFileHeader header{};
        const bool headerOk =
            verifyFile &&
            verifyFile.read(reinterpret_cast<uint8_t*>(&header), sizeof(header)) == sizeof(header) &&
            header.magic[0] == 'P' && header.magic[1] == 'L' &&
            header.magic[2] == 'T' && header.magic[3] == '1' &&
            header.protocol_version == PLOTTER_PROTOCOL_VERSION;
        if (verifyFile) {
            verifyFile.close();
        }
        if (!headerOk) {
            LittleFS.remove(uploadPath);
            uploadFailed = true;
        }
    }
}

void NetworkServer::handleApiFileUploadComplete(AsyncWebServerRequest* request) {
    if (!isHttpAuthorized(request)) {
        request->send(401, "application/json", "{\"error\":\"unauthorized\"}");
        return;
    }
    if (uploadOwner != request) {
        request->send(409, "application/json", "{\"error\":\"upload_busy_or_empty\"}");
        return;
    }
    const bool failed = uploadFailed || uploadActive;
    if (uploadActive && uploadFile) {
        uploadFile.close();
        LittleFS.remove(uploadPath);
        uploadActive = false;
    }
    uploadOwner = nullptr;
    if (failed) {
        request->send(400, "application/json", "{\"error\":\"invalid_upload\"}");
        return;
    }
    request->send(200, "application/json", "{\"ok\":true}");
}

}