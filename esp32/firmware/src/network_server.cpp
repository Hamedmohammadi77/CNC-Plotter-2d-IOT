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
#include <WiFi.h>
#include <algorithm>
#include <cmath>
#include <cstdlib>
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
    uint16_t flags = PLOTTER_FEAT_FW_BACKLASH |
                     PLOTTER_FEAT_WIFI_PROV |
                     PLOTTER_FEAT_TOFU_PAIRING |
                     PLOTTER_FEAT_DEBUG_TELEM |
                     PLOTTER_FEAT_CAL_PROBE;
    if (gAuthSession.isAuthRequired()) flags |= PLOTTER_FEAT_AUTH_REQUIRED;
    if (PLOTTER_ENABLE_TFT_HUD != 0) flags |= PLOTTER_FEAT_TFT_HUD;
    if (PLOTTER_ENABLE_KEYPAD != 0) flags |= PLOTTER_FEAT_KEYPAD;
    if (gOfflineGallery.isMounted()) flags |= PLOTTER_FEAT_LITTLEFS;
    if (PLOTTER_ENABLE_CHIPTUNE != 0) flags |= PLOTTER_FEAT_CHIPTUNE;
    if (PLOTTER_ENABLE_STATUS_LED != 0) flags |= PLOTTER_FEAT_STATUS_LED;
    return flags;
}

void NetworkServer::notifyPairingReset() {
    debugTelemEnabled.store(false, std::memory_order_release);
    if (gMachine.systemState.load(std::memory_order_acquire) == PLOTTER_STATE_CALIBRATING) {
        gMachine.calAbortRequested.store(true, std::memory_order_release);
        gMachine.calActive.store(false, std::memory_order_release);
        gMachine.calStepPending.store(false, std::memory_order_release);
        gMachine.calStepReady.store(false, std::memory_order_release);
    }
    const uint32_t clientId = activeClientId.load(std::memory_order_acquire);
    if (clientId == 0U) {
        return;
    }
    AsyncWebSocketClient* client = webSocket.client(clientId);
    if (client != nullptr && client->status() == WS_CONNECTED && gAuthSession.isAuthRequired()) {
        const PlotterAuthChallengePayload challenge = gAuthSession.beginClientChallenge();
        sendFrame(client, PLOTTER_MSG_AUTH_CHALLENGE, &challenge, sizeof(challenge));
    }
}

void NetworkServer::tick() {
    webSocket.cleanupClients();
    const uint32_t clientId = activeClientId.load(std::memory_order_acquire);
    if (clientId == 0U) {
        return;
    }

    const uint32_t nowMs = millis();
    AsyncWebSocketClient* client = webSocket.client(clientId);
    const uint8_t state = gMachine.systemState.load(std::memory_order_acquire);

    if (gAuthSession.isAuthRequired() && !gAuthSession.isClientAuthorized()) {
        if (state == PLOTTER_STATE_CALIBRATING) {
            gMachine.activeError.store(PLOTTER_ERR_AUTH_REQUIRED, std::memory_order_release);
            gMachine.calAbortRequested.store(true, std::memory_order_release);
            gMachine.calActive.store(false, std::memory_order_release);
            gMachine.calStepPending.store(false, std::memory_order_release);
            gMachine.calStepReady.store(false, std::memory_order_release);
        }
        if (gAuthSession.isPaired() &&
            gAuthSession.hasChallengeTimedOut(AUTH_HANDSHAKE_TIMEOUT_MS) &&
            client != nullptr && client->status() == WS_CONNECTED) {
            client->close();
        }
        return;
    }

    const bool offlineActive = gMachine.isOfflineJobActive.load(std::memory_order_acquire);
    const uint32_t lastSeenMs = lastActivityMs.load(std::memory_order_acquire);

    if ((nowMs - lastSeenMs) > PLOTTER_COMM_TIMEOUT_MS) {
        if (state == PLOTTER_STATE_STREAMING && !offlineActive) {
            gMachine.activeError.store(PLOTTER_ERR_COMM_TIMEOUT, std::memory_order_release);
            gMachine.pauseRequested.store(true, std::memory_order_release);
        } else if (state == PLOTTER_STATE_CALIBRATING) {
            gMachine.activeError.store(PLOTTER_ERR_COMM_TIMEOUT, std::memory_order_release);
            gMachine.calAbortRequested.store(true, std::memory_order_release);
        }
    }

    const bool stateChanged = (state != lastSentState);
    if (stateChanged || (nowMs - lastTelemetryMs) >= TELEMETRY_PERIOD_MS) {
        if (client != nullptr && client->status() == WS_CONNECTED && client->canSend()) {
            sendTelemetry(client);
            lastTelemetryMs = nowMs;
            lastSentState = state;
        }
    }

    if (debugTelemEnabled.load(std::memory_order_acquire) &&
        (nowMs - lastDebugTelemMs) >= PLOTTER_DEBUG_TELEM_INTERVAL_MS) {
        if (client != nullptr && client->status() == WS_CONNECTED && client->canSend()) {
            sendDebugTelemetry(client);
            lastDebugTelemMs = nowMs;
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
        if (rxInProgress) {
            rxInProgress = false;
            rxLength = 0U;
            rxOverflowed = false;
            sendCmdAck(client, 0U, 0U, PLOTTER_ERR_INVALID_FRAME);
        }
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
    const uint32_t nowMs = millis();
    if (currentId != 0U && currentId != client->id()) {
        AsyncWebSocketClient* existing = webSocket.client(currentId);
        const bool existingUnauth =
            gAuthSession.isAuthRequired() && !gAuthSession.isClientAuthorized();
        const bool existingUnauthStale =
            existingUnauth &&
            ((nowMs - clientConnectedAtMs.load(std::memory_order_acquire)) > AUTH_HANDSHAKE_TIMEOUT_MS);
        const bool existingStale =
            (existing == nullptr) ||
            (existing->status() != WS_CONNECTED) ||
            existingUnauthStale ||
            (!existingUnauth && (nowMs - lastActivityMs.load(std::memory_order_acquire)) > PLOTTER_COMM_TIMEOUT_MS);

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
    clientConnectedAtMs.store(nowMs, std::memory_order_release);
    lastActivityMs.store(nowMs, std::memory_order_release);
    debugTelemEnabled.store(false, std::memory_order_release);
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
    clientConnectedAtMs.store(0U, std::memory_order_release);
    debugTelemEnabled.store(false, std::memory_order_release);
    rxInProgress = false;
    gAuthSession.resetClientSession();

    const uint8_t state = gMachine.systemState.load(std::memory_order_acquire);
    if (state == PLOTTER_STATE_STREAMING && !gMachine.isOfflineJobActive.load(std::memory_order_acquire)) {
        gMachine.activeError.store(PLOTTER_ERR_COMM_TIMEOUT, std::memory_order_release);
        gMachine.pauseRequested.store(true, std::memory_order_release);
    } else if (state == PLOTTER_STATE_CALIBRATING) {
        gMachine.calAbortRequested.store(true, std::memory_order_release);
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
    const bool isUnauthEstop =
        view.msg_type == PLOTTER_MSG_SYSTEM &&
        view.payload != nullptr &&
        view.payload_len == sizeof(PlotterSystemPayload) &&
        view.payload[0] == PLOTTER_SYS_EMERGENCY_STOP;

    const bool bypassAuth =
        isUnauthEstop ||
        view.msg_type == PLOTTER_MSG_AUTH_HANDSHAKE ||
        view.msg_type == PLOTTER_MSG_PAIR_REQUEST ||
        view.msg_type == PLOTTER_MSG_PING;

    if (!bypassAuth && !gAuthSession.isClientAuthorized()) {
        sendCmdAck(
            client,
            0U,
            view.msg_type,
            gAuthSession.isPaired() ? PLOTTER_ERR_AUTH_REQUIRED : PLOTTER_ERR_UNPAIRED
        );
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
        case PLOTTER_MSG_PAIR_REQUEST:
            handlePairRequestFrame(client, view);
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
    if (!plotter_read_payload(&view, &payload, sizeof(payload)) ||
        payload.cmd < PLOTTER_MOTION_LINEAR_MOVE ||
        payload.cmd > PLOTTER_MOTION_DWELL) {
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

        case PLOTTER_SYS_RESET_PAIRING:
            if (state == PLOTTER_STATE_STREAMING || state == PLOTTER_STATE_HOMING) {
                result = PLOTTER_ERR_INVALID_STATE;
            } else {
                if (state == PLOTTER_STATE_CALIBRATING) {
                    gMachine.calAbortRequested.store(true, std::memory_order_release);
                    gMachine.calActive.store(false, std::memory_order_release);
                    gMachine.calStepPending.store(false, std::memory_order_release);
                    gMachine.calStepReady.store(false, std::memory_order_release);
                }
                gAuthSession.resetPairing();
                debugTelemEnabled.store(false, std::memory_order_release);
                sendCmdAck(client, 0U, PLOTTER_MSG_SYSTEM, PLOTTER_ERR_NONE);
                if (gAuthSession.isAuthRequired()) {
                    const PlotterAuthChallengePayload challenge = gAuthSession.beginClientChallenge();
                    sendFrame(client, PLOTTER_MSG_AUTH_CHALLENGE, &challenge, sizeof(challenge));
                }
                return;
            }
            break;

        case PLOTTER_SYS_SET_DEBUG_TELEM:
            if (payload.param == 0U) {
                debugTelemEnabled.store(false, std::memory_order_release);
            } else if (payload.param == 1U) {
                debugTelemEnabled.store(true, std::memory_order_release);
                lastDebugTelemMs = 0U;
            } else if (payload.param == 2U) {
                sendCmdAck(client, 0U, PLOTTER_MSG_SYSTEM, PLOTTER_ERR_NONE);
                sendDebugTelemetry(client);
                return;
            } else {
                result = PLOTTER_ERR_INVALID_FRAME;
            }
            break;

        case PLOTTER_SYS_CAL_BEGIN:
            if (state != PLOTTER_STATE_IDLE) {
                result = PLOTTER_ERR_INVALID_STATE;
            } else if (payload.param > PLOTTER_CAL_PROBE_MANUAL) {
                result = PLOTTER_ERR_INVALID_FRAME;
            } else {
                gMachine.calMode.store(payload.param, std::memory_order_release);
                gMachine.calStepSeq.store(0U, std::memory_order_release);
                gMachine.calStepPending.store(false, std::memory_order_release);
                gMachine.calStepReady.store(false, std::memory_order_release);
                gMachine.calAbortRequested.store(false, std::memory_order_release);
                gMachine.calActive.store(true, std::memory_order_release);
                gMachine.activeError.store(PLOTTER_ERR_NONE, std::memory_order_release);
                gMachine.systemState.store(PLOTTER_STATE_CALIBRATING, std::memory_order_release);
            }
            break;

        case PLOTTER_SYS_CAL_ABORT:
            if (state != PLOTTER_STATE_CALIBRATING) {
                result = PLOTTER_ERR_INVALID_STATE;
            } else {
                gMachine.calAbortRequested.store(true, std::memory_order_release);
                gMachine.calActive.store(false, std::memory_order_release);
                gMachine.calStepReady.store(false, std::memory_order_release);
            }
            break;

        case PLOTTER_SYS_CAL_STEP_DONE:
            if (state != PLOTTER_STATE_CALIBRATING) {
                result = PLOTTER_ERR_INVALID_STATE;
            } else if (payload.param == 0U) {
                gMachine.calStepReady.store(false, std::memory_order_release);
                gMachine.calStepPending.store(true, std::memory_order_release);
            } else if (payload.param == 1U) {
                gMachine.calStepPending.store(false, std::memory_order_release);
            } else {
                result = PLOTTER_ERR_INVALID_FRAME;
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
    sendConfigReport(client);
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

void NetworkServer::handlePairRequestFrame(AsyncWebSocketClient* client, const PlotterFrameView& view) {
    PlotterPairRequestPayload req{};
    if (!plotter_read_payload(&view, &req, sizeof(req))) {
        sendCmdAck(client, 0U, PLOTTER_MSG_PAIR_REQUEST, PLOTTER_ERR_INVALID_FRAME);
        return;
    }
    const PlotterPairResultPayload result = gAuthSession.performTofuPairing(req);
    sendFrame(client, PLOTTER_MSG_PAIR_RESULT, &result, sizeof(result));
    if (result.status == PLOTTER_PAIR_OK) {
        lastActivityMs.store(millis(), std::memory_order_release);
        sendConfigReport(client);
        sendTelemetry(client);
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

void NetworkServer::sendDebugTelemetry(AsyncWebSocketClient* client) {
    const PlotterConfigPayload cfg = gMachine.copyConfig();
    const uint8_t px = gStepperDriver.coilPatternNibble(PLOTTER_AXIS_X, cfg.axis_invert_mask);
    const uint8_t py = gStepperDriver.coilPatternNibble(PLOTTER_AXIS_Y, cfg.axis_invert_mask);
    const uint8_t pz = gStepperDriver.coilPatternNibble(PLOTTER_AXIS_Z, cfg.axis_invert_mask);
    const int8_t rssi = (WiFi.status() == WL_CONNECTED)
        ? static_cast<int8_t>(std::clamp<int32_t>(WiFi.RSSI(), -127, 0))
        : 0;
    const float rawTemp = temperatureRead();
    const int16_t tempX10 = std::isfinite(rawTemp)
        ? static_cast<int16_t>(std::lround(std::clamp(rawTemp, -40.0f, 125.0f) * 10.0f))
        : static_cast<int16_t>(0);
    const PlotterDebugTelemPayload dbg =
        gMachine.buildDebugTelemetry(ESP.getFreeHeap(), tempX10, rssi, px, py, pz);
    sendFrame(client, PLOTTER_MSG_DEBUG_TELEM, &dbg, sizeof(dbg));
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
        "/api/files/meta",
        HTTP_POST,
        [this](AsyncWebServerRequest* request) { handleApiMetaUploadComplete(request); },
        nullptr,
        [this](AsyncWebServerRequest* request, uint8_t* data, size_t len, size_t index, size_t total) {
            handleApiMetaUploadBody(request, data, len, index, total);
        }
    );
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

bool NetworkServer::isHttpAuthorized(AsyncWebServerRequest* request) {
    if (!gAuthSession.isAuthRequired()) {
        return true;
    }
    if (!request->hasHeader("X-Plotter-Auth")) {
        return false;
    }
    return gAuthSession.verifySecretHex(request->getHeader("X-Plotter-Auth")->value().c_str());
}

void NetworkServer::handleApiInfo(AsyncWebServerRequest* request) {
    const bool authReq = gAuthSession.isAuthRequired();
    const bool full = !authReq || (request->hasHeader("X-Plotter-Auth") && isHttpAuthorized(request));
    String json = "{";
    json += "\"name\":\"" + String(DEVICE_MDNS_HOSTNAME) + "\",";
    json += "\"protocol_version\":" + String(PLOTTER_PROTOCOL_VERSION) + ",";
    json += "\"auth_required\":" + String(authReq ? "true" : "false") + ",";
    json += "\"paired\":" + String(gAuthSession.isPaired() ? "true" : "false");
    if (full) {
        json += ",\"fw_version\":" + String(FIRMWARE_VERSION_CODE);
        json += ",\"boot_id\":" + String(gMachine.bootId);
        json += ",\"wifi_mode\":" + String(gWifiManager.activeModeCode());
        json += ",\"ip\":\"" + gWifiManager.activeIpString() + "\"";
        json += ",\"free_heap\":" + String(ESP.getFreeHeap());
        json += ",\"fs_free_bytes\":" + String(gOfflineGallery.freeBytes());
    }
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
    const String xStr = request->getParam("x")->value();
    const String yStr = request->getParam("y")->value();
    char* xEnd = nullptr;
    char* yEnd = nullptr;
    const float xMm = std::strtof(xStr.c_str(), &xEnd);
    const float yMm = std::strtof(yStr.c_str(), &yEnd);
    if (xEnd == xStr.c_str() || *xEnd != '\0' ||
        yEnd == yStr.c_str() || *yEnd != '\0' ||
        !std::isfinite(xMm) || !std::isfinite(yMm)) {
        request->send(400, "application/json", "{\"error\":\"invalid_xy\"}");
        return;
    }
    const PlotterConfigPayload cfg = gMachine.copyConfig();
    if (xMm < 0.0f || xMm > cfg.max_travel_x / 100.0f ||
        yMm < 0.0f || yMm > cfg.max_travel_y / 100.0f) {
        request->send(400, "application/json", "{\"error\":\"out_of_bounds\"}");
        return;
    }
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
    const bool includeMeta = request->hasParam("meta") && request->getParam("meta")->value() == "1";
    request->send(200, "application/json", gOfflineGallery.buildFileListJson(includeMeta));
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

void NetworkServer::handleApiMetaUploadBody(
    AsyncWebServerRequest* request,
    uint8_t* data,
    size_t len,
    size_t index,
    size_t total
) {
    const uint32_t nowMs = millis();
    if (index == 0U) {
        if (metaUploadOwner != nullptr && metaUploadOwner != request && (nowMs - metaUploadLastChunkMs) <= UPLOAD_STALE_TIMEOUT_MS) {
            return;
        }
        metaUploadOwner = request;
        metaUploadLastChunkMs = nowMs;
        metaUploadLen = 0U;
        metaUploadFailed =
            !isHttpAuthorized(request) ||
            !gOfflineGallery.isMounted() ||
            !request->hasParam("name") ||
            total == 0U ||
            total > PLOTTER_FILE_META_MAX_BYTES;
        request->onDisconnect([this, request]() {
            if (metaUploadOwner == request) {
                metaUploadOwner = nullptr;
                metaUploadLen = 0U;
                metaUploadFailed = false;
            }
        });
    }
    if (metaUploadOwner != request || metaUploadFailed) {
        return;
    }
    if ((metaUploadLen + len) > PLOTTER_FILE_META_MAX_BYTES) {
        metaUploadFailed = true;
        return;
    }
    metaUploadLastChunkMs = nowMs;
    if (len > 0U) {
        std::memcpy(metaUploadBuf + metaUploadLen, data, len);
        metaUploadLen += len;
    }
}

void NetworkServer::handleApiMetaUploadComplete(AsyncWebServerRequest* request) {
    if (!isHttpAuthorized(request)) {
        request->send(401, "application/json", "{\"error\":\"unauthorized\"}");
        return;
    }
    if (metaUploadOwner != request) {
        request->send(409, "application/json", "{\"error\":\"upload_busy_or_empty\"}");
        return;
    }
    const bool ok =
        !metaUploadFailed &&
        metaUploadLen > 0U &&
        request->hasParam("name") &&
        gOfflineGallery.saveMetaJson(
            request->getParam("name")->value().c_str(),
            metaUploadBuf,
            metaUploadLen
        );
    metaUploadOwner = nullptr;
    metaUploadLen = 0U;
    metaUploadFailed = false;
    if (!ok) {
        request->send(400, "application/json", "{\"error\":\"invalid_meta\"}");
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
                if (gOfflineGallery.lockFileAccess(20U)) {
                    LittleFS.remove(OfflineGallery::TEMP_UPLOAD_PATH);
                    gOfflineGallery.unlockFileAccess();
                }
            }
            uploadActive = false;
            uploadOwner = nullptr;
        }

        uploadOwner = request;
        uploadLastChunkMs = nowMs;
        uploadFailed = false;
        uploadErrorCode = 400U;
        uploadActive = false;
        uploadPath = "";
        pltValidator.reset();

        request->onDisconnect([this, request]() {
            if (uploadOwner == request) {
                if (uploadActive && uploadFile) {
                    uploadFile.close();
                    if (gOfflineGallery.lockFileAccess(20U)) {
                        LittleFS.remove(OfflineGallery::TEMP_UPLOAD_PATH);
                        gOfflineGallery.unlockFileAccess();
                    }
                }
                uploadActive = false;
                uploadOwner = nullptr;
            }
        });

        if (!isHttpAuthorized(request)) {
            uploadFailed = true;
            uploadErrorCode = 401U;
            return;
        }
        if (!gOfflineGallery.isMounted() ||
            gMachine.systemState.load(std::memory_order_acquire) != PLOTTER_STATE_IDLE) {
            uploadFailed = true;
            uploadErrorCode = 409U;
            return;
        }
        if (!request->hasParam("name") || total < sizeof(PlotterFileHeader)) {
            uploadFailed = true;
            uploadErrorCode = 400U;
            return;
        }

        const String name = request->getParam("name")->value();
        if (!gOfflineGallery.resolveSafeFilePath(name.c_str(), uploadPath)) {
            uploadFailed = true;
            uploadErrorCode = 400U;
            return;
        }

        // LittleFS keeps TEMP_UPLOAD_PATH alongside any existing file until atomic rename.
        if (total > static_cast<size_t>(gOfflineGallery.freeBytes())) {
            uploadFailed = true;
            uploadErrorCode = 413U;
            return;
        }

        if (!gOfflineGallery.lockFileAccess(50U)) {
            uploadFailed = true;
            uploadErrorCode = 409U;
            return;
        }
        LittleFS.remove(OfflineGallery::TEMP_UPLOAD_PATH);
        uploadFile = LittleFS.open(OfflineGallery::TEMP_UPLOAD_PATH, "w");
        gOfflineGallery.unlockFileAccess();
        if (!uploadFile) {
            uploadFailed = true;
            uploadErrorCode = 500U;
            return;
        }
        uploadActive = true;
    }

    if (uploadOwner != request || uploadFailed || !uploadActive) {
        return;
    }

    uploadLastChunkMs = nowMs;
    if (len > 0U) {
        if (!pltValidator.feed(data, len)) {
            uploadFile.close();
            if (gOfflineGallery.lockFileAccess(20U)) {
                LittleFS.remove(OfflineGallery::TEMP_UPLOAD_PATH);
                gOfflineGallery.unlockFileAccess();
            }
            uploadActive = false;
            uploadFailed = true;
            uploadErrorCode = 400U;
            return;
        }
        if (uploadFile.write(data, len) != len) {
            uploadFile.close();
            if (gOfflineGallery.lockFileAccess(20U)) {
                LittleFS.remove(OfflineGallery::TEMP_UPLOAD_PATH);
                gOfflineGallery.unlockFileAccess();
            }
            uploadActive = false;
            uploadFailed = true;
            uploadErrorCode = 413U;
            return;
        }
    }

    if ((index + len) >= total) {
        uploadFile.close();
        uploadActive = false;

        if (!pltValidator.finish()) {
            if (gOfflineGallery.lockFileAccess(50U)) {
                LittleFS.remove(OfflineGallery::TEMP_UPLOAD_PATH);
                gOfflineGallery.unlockFileAccess();
            }
            uploadFailed = true;
            uploadErrorCode = 400U;
            return;
        }
        if (!gOfflineGallery.lockFileAccess(100U)) {
            uploadFailed = true;
            uploadErrorCode = 409U;
            return;
        }
        bool renamed = LittleFS.rename(OfflineGallery::TEMP_UPLOAD_PATH, uploadPath);
        if (!renamed) {
            LittleFS.remove(uploadPath);
            renamed = LittleFS.rename(OfflineGallery::TEMP_UPLOAD_PATH, uploadPath);
        }
        if (!renamed) {
            LittleFS.remove(OfflineGallery::TEMP_UPLOAD_PATH);
            uploadFailed = true;
            uploadErrorCode = 500U;
        }
        gOfflineGallery.unlockFileAccess();
    }
}

void NetworkServer::handleApiFileUploadComplete(AsyncWebServerRequest* request) {
    if (uploadOwner != request) {
        if (!isHttpAuthorized(request)) {
            request->send(401, "application/json", "{\"error\":\"unauthorized\"}");
            return;
        }
        request->send(409, "application/json", "{\"error\":\"upload_busy_or_empty\"}");
        return;
    }
    const bool failed = uploadFailed || uploadActive;
    const uint16_t code = uploadErrorCode;
    if (uploadActive && uploadFile) {
        uploadFile.close();
        if (gOfflineGallery.lockFileAccess(20U)) {
            LittleFS.remove(OfflineGallery::TEMP_UPLOAD_PATH);
            gOfflineGallery.unlockFileAccess();
        }
        uploadActive = false;
    }
    uploadOwner = nullptr;
    if (failed) {
        request->send(code, "application/json", (code == 401U) ? "{\"error\":\"unauthorized\"}" : "{\"error\":\"invalid_upload\"}");
        return;
    }
    request->send(200, "application/json", "{\"ok\":true}");
}

}
