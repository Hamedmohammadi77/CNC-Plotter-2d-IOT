package com.plotter.simulator

import com.plotter.protocol.AuthResultPayload
import com.plotter.protocol.AuthStatus
import com.plotter.protocol.BatchDecodeResult
import com.plotter.protocol.CmdAckPayload
import com.plotter.protocol.ConfigFlags
import com.plotter.protocol.ConfigPayload
import com.plotter.protocol.ConfigReportPayload
import com.plotter.protocol.DeviceInfoDto
import com.plotter.protocol.DownstreamMessage
import com.plotter.protocol.ErrorCode
import com.plotter.protocol.FrameCodec
import com.plotter.protocol.MessageCodec
import com.plotter.protocol.MessageDecodeResult
import com.plotter.protocol.MsgType
import com.plotter.protocol.PlotterJson
import com.plotter.protocol.PongPayload
import com.plotter.protocol.ProtocolContract
import com.plotter.protocol.SystemAction
import com.plotter.protocol.SystemState
import com.plotter.protocol.UpstreamMessage
import com.plotter.protocol.WifiFlags
import com.plotter.protocol.WifiMode

sealed interface SimulatorEvent {
    data class UpstreamFrame(val rawBytes: ByteArray) : SimulatorEvent {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is UpstreamFrame) return false
            return rawBytes.contentEquals(other.rawBytes)
        }

        override fun hashCode(): Int = rawBytes.contentHashCode()
    }

    data class SocketClosed(val code: Int, val reason: String) : SimulatorEvent
}

class VirtualEsp32Machine(
    initialSettings: SimulatorSettings = SimulatorSettings(),
    initialConfig: ConfigPayload = ConfigPayload.default(),
    challengeGenerator: (() -> Long)? = null
) {
    var settings: SimulatorSettings = initialSettings
        private set

    private var persistedConfig: ConfigPayload = VirtualMechanics.sanitizeConfig(initialConfig)
    val mechanics: VirtualMechanics = VirtualMechanics(persistedConfig)
    val inkRecorder: VirtualInkRecorder = VirtualInkRecorder()
    val motion: VirtualMotionEngine = VirtualMotionEngine(mechanics, inkRecorder)
    val storage: VirtualStorage = VirtualStorage(
        capacityBytes = initialSettings.littleFsCapacityBytes,
        mounted = initialSettings.littleFsMounted
    )
    private val auth: VirtualAuthSession = if (challengeGenerator != null) {
        VirtualAuthSession(challengeGenerator)
    } else {
        VirtualAuthSession()
    }

    var bootId: Long = if (initialSettings.initialBootId == 0L) 1L else initialSettings.initialBootId
        private set

    var uptimeMs: Long = 0L
        private set

    var wifiMode: WifiMode = WifiMode.AUTO_FALLBACK
        private set

    var wifiSsid: String = ""
        private set

    var wifiPassword: String = ""
        private set

    var isClientConnected: Boolean = false
        private set

    var forceClientBusy: Boolean = false
    var corruptNextUpstreamCrc: Boolean = false

    private var commClockMs: Long = 0L
    private var lastClientActivityMs: Long = 0L
    private var lastTelemetryBroadcastMs: Long = 0L
    private var pendingWifiReconnectAtMs: Long? = null

    init {
        motion.recordChiptune(ChiptuneMelody.STARTUP_CHIME.id, 0L)
    }

    fun setProfile(profile: FirmwareProfile) {
        settings = settings.copy(profile = profile)
        if (!isClientConnected) {
            auth.onClientDisconnect(profile.authRequired)
        }
    }

    fun clearVirtualPaper() {
        inkRecorder.clear()
    }

    fun onClientConnect(): List<SimulatorEvent> {
        val events = mutableListOf<SimulatorEvent>()
        val activeSessionBlocking = isClientConnected &&
            (!settings.profile.authRequired || auth.isAuthorized) &&
            (commClockMs - lastClientActivityMs) <= ProtocolContract.COMM_TIMEOUT_MS

        if (forceClientBusy || activeSessionBlocking) {
            events.add(encodeUpstream(cmdAck(0L, 0, ErrorCode.CLIENT_BUSY)))
            events.add(SimulatorEvent.SocketClosed(ProtocolContract.WS_CLOSE_CLIENT_BUSY, "busy"))
            return events
        }

        isClientConnected = true
        lastClientActivityMs = commClockMs
        lastTelemetryBroadcastMs = uptimeMs

        val challenge = auth.onClientConnect(settings.profile.authRequired, commClockMs)
        if (challenge != null) {
            events.add(encodeUpstream(UpstreamMessage.AuthChallenge(challenge)))
        } else {
            events.add(encodeUpstream(configReport()))
            events.add(encodeUpstream(UpstreamMessage.Telemetry(motion.telemetry(authOk = true))))
        }
        return events
    }

    fun onClientDisconnect() {
        if (!isClientConnected) return
        isClientConnected = false
        pendingWifiReconnectAtMs = null
        auth.onClientDisconnect(settings.profile.authRequired)
        motion.triggerCommTimeoutPause(uptimeMs)
    }

    fun receiveClientBytes(rawBytes: ByteArray): List<SimulatorEvent> {
        if (!isClientConnected) return emptyList()
        val events = mutableListOf<SimulatorEvent>()
        if (rawBytes.size > ProtocolContract.MAX_WS_RX_BYTES) {
            events.add(encodeUpstream(cmdAck(0L, 0, ErrorCode.INVALID_FRAME)))
            return events
        }

        when (val batch = FrameCodec.decodeBatch(rawBytes, ProtocolContract.MAGIC_DOWNSTREAM)) {
            is BatchDecodeResult.Failure -> {
                events.add(encodeUpstream(cmdAck(0L, 0, batch.error)))
            }
            is BatchDecodeResult.Success -> {
                for (frame in batch.frames) {
                    if (!isClientConnected) break
                    lastClientActivityMs = commClockMs
                    auth.refreshLeaseIfAuthorized(settings.profile.authRequired, commClockMs)

                    val parsedType = MsgType.fromCode(frame.msgType)
                    if (settings.profile.authRequired && !auth.isAuthorized && !auth.isPreAuthAllowed(parsedType)) {
                        events.add(encodeUpstream(cmdAck(0L, frame.msgType, ErrorCode.AUTH_REQUIRED)))
                        continue
                    }

                    when (val decoded = MessageCodec.decodeDownstreamFrame(frame)) {
                        is MessageDecodeResult.Failure -> {
                            events.add(encodeUpstream(cmdAck(0L, frame.msgType, decoded.error)))
                        }
                        is MessageDecodeResult.Unsupported -> {
                            events.add(encodeUpstream(cmdAck(0L, decoded.rawMsgType, ErrorCode.UNSUPPORTED_MSG)))
                        }
                        is MessageDecodeResult.Success -> {
                            handleMessage(decoded.message, events)
                        }
                    }
                }
            }
        }
        return events
    }

    fun advanceMs(deltaMs: Long, commElapsedMs: Long = deltaMs): List<SimulatorEvent> {
        require(deltaMs >= 0L && commElapsedMs >= 0L)
        val events = mutableListOf<SimulatorEvent>()
        val prevState = motion.state
        uptimeMs += deltaMs
        commClockMs += commElapsedMs
        motion.tick(deltaMs, uptimeMs)

        val reconnectAt = pendingWifiReconnectAtMs
        if (reconnectAt != null && commClockMs >= reconnectAt) {
            pendingWifiReconnectAtMs = null
            if (isClientConnected) {
                isClientConnected = false
                auth.onClientDisconnect(settings.profile.authRequired)
                events.add(SimulatorEvent.SocketClosed(1001, "wifi_reconnect"))
                return events
            }
        }

        if (auth.isTimedOut(settings.profile.authRequired, isClientConnected, commClockMs)) {
            isClientConnected = false
            auth.onClientDisconnect(settings.profile.authRequired)
            events.add(SimulatorEvent.SocketClosed(1000, "auth_timeout"))
            return events
        }

        if (isClientConnected && (commClockMs - lastClientActivityMs) > ProtocolContract.COMM_TIMEOUT_MS) {
            motion.triggerCommTimeoutPause(uptimeMs)
        }

        if (isClientConnected && (!settings.profile.authRequired || auth.isAuthorized)) {
            val stateChanged = motion.state != prevState
            val due = (uptimeMs - lastTelemetryBroadcastMs) >= TELEMETRY_PERIOD_MS
            if (stateChanged || due) {
                lastTelemetryBroadcastMs = uptimeMs
                events.add(encodeUpstream(UpstreamMessage.Telemetry(motion.telemetry(authOk = auth.isAuthorized))))
            }
        }
        return events
    }

    fun injectBrownout(): List<SimulatorEvent> {
        val events = mutableListOf<SimulatorEvent>()
        val wasConnected = isClientConnected
        isClientConnected = false
        pendingWifiReconnectAtMs = null
        auth.onClientDisconnect(settings.profile.authRequired)

        val nextId = (bootId + 1L) and 0xFFFFFFFFL
        bootId = if (nextId == 0L) 1L else nextId
        mechanics.resetAfterReboot(persistedConfig)
        motion.resetAfterReboot(uptimeMs)

        if (wasConnected) {
            events.add(SimulatorEvent.SocketClosed(1001, "brownout"))
        }
        return events
    }

    fun injectDisconnect(): List<SimulatorEvent> {
        if (!isClientConnected) return emptyList()
        onClientDisconnect()
        return listOf(SimulatorEvent.SocketClosed(1001, "injected_disconnect"))
    }

    fun httpGetInfo(): HttpSimResponse {
        val dto = DeviceInfoDto(
            name = settings.deviceName,
            fwVersion = settings.fwVersion,
            protocolVersion = ProtocolContract.PROTOCOL_VERSION,
            bootId = bootId,
            authRequired = settings.profile.authRequired,
            wifiMode = wifiMode.code,
            ip = settings.ipAddress,
            freeHeap = settings.freeHeapBytes,
            fsFreeBytes = storage.freeBytes
        )
        return HttpSimResponse(200, PlotterJson.instance.encodeToString(DeviceInfoDto.serializer(), dto))
    }

    fun httpListFiles(authHeader: String? = null): HttpSimResponse =
        storage.listFiles(settings.profile.authRequired, authHeader, settings.secretBytes())

    fun httpUploadFile(name: String?, body: ByteArray, authHeader: String? = null): HttpSimResponse =
        storage.uploadFile(name, body, motion.state, settings.profile.authRequired, authHeader, settings.secretBytes())

    fun httpDeleteFile(name: String?, authHeader: String? = null): HttpSimResponse =
        storage.deleteFile(name, motion.state, settings.profile.authRequired, authHeader, settings.secretBytes())

    fun httpRunFile(name: String?, authHeader: String? = null): HttpSimResponse {
        val cfg = mechanics.config
        return when (
            val res = storage.loadForRun(
                name = name,
                currentState = motion.state,
                maxTravelX = cfg.maxTravelX,
                maxTravelY = cfg.maxTravelY,
                authRequired = settings.profile.authRequired,
                authHeader = authHeader,
                expectedSecret = settings.secretBytes()
            )
        ) {
            is LoadForRunResult.Rejected -> {
                if (res.softLimitExceeded) {
                    motion.latchSoftLimitError()
                }
                res.response
            }
            is LoadForRunResult.Ready -> {
                if (motion.startOfflineJob(res.file)) {
                    res.response
                } else {
                    HttpSimResponse(409, """{"error":"start_failed"}""")
                }
            }
        }
    }

    private fun handleMessage(msg: DownstreamMessage, events: MutableList<SimulatorEvent>) {
        when (msg) {
            is DownstreamMessage.Motion -> {
                val err = motion.enqueueMotion(msg.payload)
                if (err != ErrorCode.NONE) {
                    events.add(encodeUpstream(cmdAck(msg.payload.seqId, MsgType.MOTION.code, err)))
                }
            }
            is DownstreamMessage.Arc -> {
                val err = if (settings.enableBiArc) ErrorCode.NONE else ErrorCode.UNSUPPORTED_MSG
                events.add(encodeUpstream(cmdAck(msg.payload.seqId, MsgType.ARC.code, err)))
            }
            is DownstreamMessage.Jog -> {
                val err = motion.enqueueJog(msg.payload)
                events.add(encodeUpstream(cmdAck(0L, MsgType.JOG.code, err)))
            }
            is DownstreamMessage.System -> {
                val action = msg.payload.action
                if (action == SystemAction.REQUEST_TELEMETRY) {
                    lastTelemetryBroadcastMs = uptimeMs
                    events.add(encodeUpstream(UpstreamMessage.Telemetry(motion.telemetry(authOk = auth.isAuthorized))))
                    return
                }
                val prevState = motion.state
                val err = motion.handleSystemAction(action, msg.payload.param, uptimeMs)
                events.add(encodeUpstream(cmdAck(0L, MsgType.SYSTEM.code, err)))
                if (action == SystemAction.EMERGENCY_STOP || motion.state != prevState) {
                    lastTelemetryBroadcastMs = uptimeMs
                    events.add(encodeUpstream(UpstreamMessage.Telemetry(motion.telemetry(authOk = auth.isAuthorized))))
                }
            }
            DownstreamMessage.ConfigGet -> {
                events.add(encodeUpstream(configReport()))
            }
            is DownstreamMessage.ConfigSet -> {
                if (motion.state != SystemState.IDLE && motion.state != SystemState.HOLD_PAUSED) {
                    events.add(encodeUpstream(cmdAck(0L, MsgType.CONFIG_SET.code, ErrorCode.INVALID_STATE)))
                } else {
                    val sanitized = VirtualMechanics.sanitizeConfig(msg.payload)
                    if ((msg.payload.flags and ConfigFlags.APPLY_NOW) != 0) {
                        mechanics.applyConfig(sanitized)
                    }
                    if ((msg.payload.flags and ConfigFlags.PERSIST_NVS) != 0) {
                        persistedConfig = sanitized
                    }
                    events.add(encodeUpstream(cmdAck(0L, MsgType.CONFIG_SET.code, ErrorCode.NONE)))
                }
            }
            is DownstreamMessage.Ping -> {
                events.add(
                    encodeUpstream(
                        UpstreamMessage.Pong(
                            PongPayload(msg.payload.pingId, msg.payload.clientTimeMs, uptimeMs)
                        )
                    )
                )
            }
            is DownstreamMessage.AuthHandshake -> {
                if (!settings.profile.authRequired) {
                    events.add(
                        encodeUpstream(
                            UpstreamMessage.AuthResult(
                                AuthResultPayload(AuthStatus.OK, ProtocolContract.PROTOCOL_VERSION, 0, VirtualAuthSession.SESSION_TTL_S)
                            )
                        )
                    )
                } else {
                    val eval = auth.evaluateHandshake(msg.payload, settings.secretBytes(), commClockMs)
                    events.add(encodeUpstream(UpstreamMessage.AuthResult(eval.result)))
                    if (eval.result.status == AuthStatus.OK) {
                        lastTelemetryBroadcastMs = uptimeMs
                        events.add(encodeUpstream(configReport()))
                        events.add(encodeUpstream(UpstreamMessage.Telemetry(motion.telemetry(authOk = true))))
                    } else if (eval.shouldCloseSocket) {
                        isClientConnected = false
                        events.add(SimulatorEvent.SocketClosed(1000, "auth_expired"))
                    }
                }
            }
            is DownstreamMessage.WifiConfig -> {
                val p = msg.payload
                if (motion.state != SystemState.IDLE) {
                    events.add(encodeUpstream(cmdAck(0L, MsgType.WIFI_CONFIG.code, ErrorCode.INVALID_STATE)))
                } else if (p.wifiMode == WifiMode.STA_ONLY && p.ssid.isEmpty()) {
                    events.add(encodeUpstream(cmdAck(0L, MsgType.WIFI_CONFIG.code, ErrorCode.INVALID_FRAME)))
                } else {
                    wifiMode = p.wifiMode
                    wifiSsid = p.ssid
                    wifiPassword = p.password
                    events.add(encodeUpstream(cmdAck(0L, MsgType.WIFI_CONFIG.code, ErrorCode.NONE)))
                    if ((p.flags and WifiFlags.RECONNECT_NOW) != 0) {
                        pendingWifiReconnectAtMs = commClockMs + WIFI_RECONNECT_DELAY_MS
                    }
                }
            }
        }
    }

    private fun cmdAck(refSeqId: Long, msgType: Int, error: ErrorCode): UpstreamMessage.CmdAck =
        UpstreamMessage.CmdAck(CmdAckPayload(refSeqId, msgType, error, motion.freeSlots, motion.state))

    private fun configReport(): UpstreamMessage.ConfigReport =
        UpstreamMessage.ConfigReport(
            ConfigReportPayload(
                protocolVersion = ProtocolContract.PROTOCOL_VERSION,
                ringBufferCapacity = ProtocolContract.RING_BUFFER_CAPACITY,
                featureFlags = settings.featureFlags(),
                fwVersion = settings.fwVersion,
                bootId = bootId,
                config = mechanics.config
            )
        )

    private fun encodeUpstream(message: UpstreamMessage): SimulatorEvent.UpstreamFrame {
        val wire = MessageCodec.encode(message)
        if (corruptNextUpstreamCrc) {
            corruptNextUpstreamCrc = false
            wire[wire.lastIndex] = (wire[wire.lastIndex].toInt() xor 0x01).toByte()
        }
        return SimulatorEvent.UpstreamFrame(wire)
    }

    companion object {
        const val TELEMETRY_PERIOD_MS: Long = 50L
        const val WIFI_RECONNECT_DELAY_MS: Long = 400L
    }
}