package com.plotter.transport

import com.plotter.protocol.ArcPayload
import com.plotter.protocol.AuthStatus
import com.plotter.protocol.BatchDecodeResult
import com.plotter.protocol.CmdAckPayload
import com.plotter.protocol.ConfigPayload
import com.plotter.protocol.ConfigReportPayload
import com.plotter.protocol.Crc8
import com.plotter.protocol.DeviceInfoDto
import com.plotter.protocol.DownstreamMessage
import com.plotter.protocol.ErrorCode
import com.plotter.protocol.FeatureFlags
import com.plotter.protocol.FrameCodec
import com.plotter.protocol.JogPayload
import com.plotter.protocol.MessageCodec
import com.plotter.protocol.MessageDecodeResult
import com.plotter.protocol.MotionPayload
import com.plotter.protocol.MsgType
import com.plotter.protocol.PingPayload
import com.plotter.protocol.PlotterAuth
import com.plotter.protocol.PltFileEntryDto
import com.plotter.protocol.PongPayload
import com.plotter.protocol.ProtocolContract
import com.plotter.protocol.SystemAction
import com.plotter.protocol.SystemPayload
import com.plotter.protocol.SystemState
import com.plotter.protocol.TelemetryPayload
import com.plotter.protocol.UpstreamMessage
import com.plotter.protocol.WifiConfigPayload
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.security.SecureRandom
import java.util.concurrent.atomic.AtomicLong

sealed interface ConnectionStatus {
    data object Disconnected : ConnectionStatus
    data object Connecting : ConnectionStatus
    data object Authenticating : ConnectionStatus
    data object Connected : ConnectionStatus
    data class Error(val message: String) : ConnectionStatus
}

data class PlotterSessionState(
    val target: PlotterTarget = PlotterTarget(),
    val connectionStatus: ConnectionStatus = ConnectionStatus.Disconnected,
    val telemetry: TelemetryPayload? = null,
    val configReport: ConfigReportPayload? = null,
    val lastAck: CmdAckPayload? = null,
    val pingRttMs: Long? = null,
    val lastDeviceInfo: DeviceInfoDto? = null,
    val lastErrorMessage: String? = null,
    val canRecoverInterruptedJob: Boolean = false
)

data class SelfTestCheck(
    val name: String,
    val passed: Boolean,
    val detail: String
)

data class ProtocolSelfTestReport(
    val targetLabel: String,
    val checks: List<SelfTestCheck>
) {
    val allPassed: Boolean
        get() = checks.all { it.passed }

    fun toShareableText(): String = buildString {
        appendLine("CNC-Plotter v1.1 Diagnostic Report")
        appendLine("Target: $targetLabel")
        appendLine("Result: ${if (allPassed) "PASS" else "FAIL"} (${checks.count { it.passed }}/${checks.size})")
        appendLine("---")
        for (c in checks) {
            val mark = if (c.passed) "PASS" else "FAIL"
            appendLine("[$mark] ${c.name}: ${c.detail}")
        }
    }
}

class PlotterSessionManager(
    private val transport: PlotterTransport,
    val frameTap: FrameTapLogger,
    private val scope: CoroutineScope,
    private val inkTracker: LiveInkTracker = LiveInkTracker(),
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val nonceGenerator: () -> Long = { SecureRandom().nextInt().toLong() and 0xFFFFFFFFL },
    private val keepaliveIntervalMs: Long = ProtocolContract.KEEPALIVE_INTERVAL_MS
) {
    private val streamController = MotionStreamController()
    private val pingCounter = AtomicLong(1L)

    private val _state = MutableStateFlow(PlotterSessionState())
    val state: StateFlow<PlotterSessionState> = _state.asStateFlow()

    val streamState: StateFlow<StreamPhase> = streamController.state
    val wireLog: StateFlow<List<WireFrameEntry>> = frameTap.entries
    val inkStrokes: StateFlow<List<LiveStroke>> = inkTracker.strokes

    private val ackEvents = MutableSharedFlow<CmdAckPayload>(extraBufferCapacity = 64)
    private val pongEvents = MutableSharedFlow<PongPayload>(extraBufferCapacity = 32)
    private val configEvents = MutableSharedFlow<ConfigReportPayload>(extraBufferCapacity = 16)
    private val telemetryEvents = MutableSharedFlow<TelemetryPayload>(extraBufferCapacity = 64)

    private var sessionJob: Job? = null
    private var keepaliveJob: Job? = null
    private var streamJob: Job? = null

    fun clearInk() {
        inkTracker.clear()
    }

    fun selectTarget(target: PlotterTarget) {
        val changed = _state.value.target.host != target.host || _state.value.target.port != target.port
        if (_state.value.connectionStatus != ConnectionStatus.Disconnected) {
            disconnect()
        }
        if (changed) {
            streamController.resetToIdle()
        }
        _state.update { it.copy(target = target, lastErrorMessage = null, canRecoverInterruptedJob = false) }
    }

    fun connect(target: PlotterTarget = _state.value.target) {
        val sameTarget = _state.value.target.host == target.host && _state.value.target.port == target.port
        val hasActiveOrWaitingStream = streamController.state.value.let {
            it is StreamPhase.Streaming || it is StreamPhase.Paused || it is StreamPhase.WaitingReconnect
        }
        disconnectInternal(notifyStreamDisconnect = sameTarget && hasActiveOrWaitingStream)
        if (!sameTarget) {
            streamController.resetToIdle()
        }
        inkTracker.resetCursor()
        _state.update {
            it.copy(
                target = target,
                connectionStatus = ConnectionStatus.Connecting,
                lastErrorMessage = null,
                pingRttMs = null
            )
        }
        sessionJob = scope.launch {
            transport.openSession(target).collect { event ->
                when (event) {
                    TransportEvent.Opened -> {
                        _state.update {
                            if (it.connectionStatus == ConnectionStatus.Connecting) {
                                it.copy(connectionStatus = ConnectionStatus.Authenticating)
                            } else {
                                it
                            }
                        }
                    }
                    is TransportEvent.BinaryMessage -> handleUpstreamBytes(target, event.bytes)
                    is TransportEvent.Closed -> {
                        stopKeepalive()
                        inkTracker.resetCursor()
                        streamController.onDisconnected()
                        val errMsg = if (event.code == ProtocolContract.WS_CLOSE_CLIENT_BUSY) {
                            "Device busy (another client active)"
                        } else if (event.reason.isNotBlank() && event.code != 1000) {
                            "Closed (${event.code}): ${event.reason}"
                        } else {
                            null
                        }
                        _state.update {
                            it.copy(
                                connectionStatus = if (errMsg != null) ConnectionStatus.Error(errMsg) else ConnectionStatus.Disconnected,
                                lastErrorMessage = errMsg,
                                canRecoverInterruptedJob = false
                            )
                        }
                    }
                    is TransportEvent.Failure -> {
                        stopKeepalive()
                        inkTracker.resetCursor()
                        streamController.onDisconnected()
                        _state.update {
                            it.copy(
                                connectionStatus = ConnectionStatus.Error(event.message),
                                lastErrorMessage = event.message,
                                canRecoverInterruptedJob = false
                            )
                        }
                    }
                }
            }
        }
    }

    fun disconnect() {
        disconnectInternal(notifyStreamDisconnect = true)
        inkTracker.resetCursor()
        _state.update {
            it.copy(
                connectionStatus = ConnectionStatus.Disconnected,
                canRecoverInterruptedJob = false
            )
        }
    }

    private fun disconnectInternal(notifyStreamDisconnect: Boolean) {
        stopKeepalive()
        streamJob?.cancel()
        streamJob = null
        if (notifyStreamDisconnect) {
            streamController.onDisconnected()
        }
        sessionJob?.cancel()
        sessionJob = null
    }

    private suspend fun handleUpstreamBytes(target: PlotterTarget, rawBytes: ByteArray) {
        frameTap.record(WireDirection.RX, rawBytes)
        when (val batch = FrameCodec.decodeBatch(rawBytes, ProtocolContract.MAGIC_UPSTREAM)) {
            is BatchDecodeResult.Failure -> {
                _state.update { it.copy(lastErrorMessage = "Upstream frame error: ${batch.error.name}") }
            }
            is BatchDecodeResult.Success -> {
                for (frame in batch.frames) {
                    when (val decoded = MessageCodec.decodeUpstreamFrame(frame)) {
                        is MessageDecodeResult.Failure -> {
                            _state.update { it.copy(lastErrorMessage = "Upstream decode: ${decoded.error.name}") }
                        }
                        is MessageDecodeResult.Unsupported -> Unit
                        is MessageDecodeResult.Success -> dispatchUpstream(target, decoded.message)
                    }
                }
            }
        }
    }

    private suspend fun dispatchUpstream(target: PlotterTarget, msg: UpstreamMessage) {
        when (msg) {
            is UpstreamMessage.AuthChallenge -> {
                _state.update { it.copy(connectionStatus = ConnectionStatus.Authenticating) }
                val secretBytes = target.secretHex?.let(PlotterAuth::parseHexSecret)
                if (secretBytes == null) {
                    val err = "Auth required: scan QR or enter 32-hex secret"
                    _state.update { it.copy(connectionStatus = ConnectionStatus.Error(err), lastErrorMessage = err) }
                    return
                }
                val hs = PlotterAuth.buildHandshake(secretBytes, msg.payload.serverChallenge, nonceGenerator())
                sendMessage(DownstreamMessage.AuthHandshake(hs))
            }
            is UpstreamMessage.AuthResult -> {
                if (msg.payload.status != AuthStatus.OK) {
                    val err = "Auth rejected: ${msg.payload.status.name}"
                    _state.update { it.copy(connectionStatus = ConnectionStatus.Error(err), lastErrorMessage = err) }
                }
            }
            is UpstreamMessage.ConfigReport -> {
                val report = msg.payload
                val canRecover = streamController.evaluateReconnectBootId(report.bootId)
                _state.update {
                    it.copy(
                        connectionStatus = ConnectionStatus.Connected,
                        configReport = report,
                        lastErrorMessage = null,
                        canRecoverInterruptedJob = canRecover
                    )
                }
                configEvents.tryEmit(report)
                startKeepalive()
            }
            is UpstreamMessage.Telemetry -> {
                inkTracker.record(msg.payload)
                if (msg.payload.state != SystemState.STREAMING) inkTracker.flush()
                _state.update { it.copy(telemetry = msg.payload) }
                telemetryEvents.tryEmit(msg.payload)
            }
            is UpstreamMessage.CmdAck -> {
                _state.update { it.copy(lastAck = msg.payload) }
                ackEvents.tryEmit(msg.payload)
            }
            is UpstreamMessage.Pong -> {
                val rtt = (clockMs() - msg.payload.clientTimeMs).coerceAtLeast(0L)
                _state.update { it.copy(pingRttMs = rtt) }
                pongEvents.tryEmit(msg.payload)
            }
        }
    }

    private fun startKeepalive() {
        if (keepaliveJob?.isActive == true) return
        keepaliveJob = scope.launch {
            while (isActive) {
                delay(keepaliveIntervalMs)
                if (_state.value.connectionStatus != ConnectionStatus.Connected) break
                val id = pingCounter.getAndIncrement()
                sendMessage(DownstreamMessage.Ping(PingPayload(id, clockMs())))
            }
        }
    }

    private fun stopKeepalive() {
        keepaliveJob?.cancel()
        keepaliveJob = null
    }

    private suspend fun sendRaw(bytes: ByteArray): Boolean {
        frameTap.record(WireDirection.TX, bytes)
        return transport.sendBinary(bytes)
    }

    private suspend fun sendMessage(message: DownstreamMessage): Boolean =
        sendRaw(MessageCodec.encode(message))

    suspend fun sendSystem(
        action: SystemAction,
        param: Int = 0,
        timeoutMs: Long = CMD_TIMEOUT_MS
    ): CmdAckPayload? {
        if (action == SystemAction.REQUEST_TELEMETRY) {
            sendMessage(DownstreamMessage.System(SystemPayload(action, param)))
            return null
        }
        return sendAndAwaitAck(DownstreamMessage.System(SystemPayload(action, param)), MsgType.SYSTEM.code, timeoutMs)
    }

    suspend fun sendJog(payload: JogPayload, timeoutMs: Long = CMD_TIMEOUT_MS): CmdAckPayload? =
        sendAndAwaitAck(DownstreamMessage.Jog(payload), MsgType.JOG.code, timeoutMs)

    suspend fun sendConfigSet(config: ConfigPayload, timeoutMs: Long = CMD_TIMEOUT_MS): CmdAckPayload? =
        sendAndAwaitAck(DownstreamMessage.ConfigSet(config), MsgType.CONFIG_SET.code, timeoutMs)

    suspend fun sendWifiConfig(payload: WifiConfigPayload, timeoutMs: Long = CMD_TIMEOUT_MS): CmdAckPayload? =
        sendAndAwaitAck(DownstreamMessage.WifiConfig(payload), MsgType.WIFI_CONFIG.code, timeoutMs)

    suspend fun requestConfig(timeoutMs: Long = CMD_TIMEOUT_MS): ConfigReportPayload? {
        val waiter = scope.async(start = CoroutineStart.UNDISPATCHED) {
            withTimeoutOrNull(timeoutMs) { configEvents.first() }
        }
        if (!sendMessage(DownstreamMessage.ConfigGet)) {
            waiter.cancel()
            return null
        }
        return waiter.await()
    }

    suspend fun pingNow(timeoutMs: Long = CMD_TIMEOUT_MS): Long? {
        val id = pingCounter.getAndIncrement()
        val sentAt = clockMs()
        val waiter = scope.async(start = CoroutineStart.UNDISPATCHED) {
            withTimeoutOrNull(timeoutMs) { pongEvents.first { it.pingId == id } }
        }
        if (!sendMessage(DownstreamMessage.Ping(PingPayload(id, sentAt)))) {
            waiter.cancel()
            return null
        }
        val pong = waiter.await() ?: return null
        return (clockMs() - pong.clientTimeMs).coerceAtLeast(0L)
    }

    suspend fun emergencyStop() {
        streamJob?.cancel()
        streamJob = null
        streamController.resetToIdle()
        sendSystem(SystemAction.EMERGENCY_STOP)
    }

    suspend fun abortPausedJob() {
        streamJob?.cancel()
        streamJob = null
        streamController.resetToIdle()
        sendSystem(SystemAction.EMERGENCY_STOP)
        sendSystem(SystemAction.CLEAR_ERROR)
    }

    fun startStream(jobName: String, motions: List<MotionPayload>, dryRun: Boolean = false) {
        streamJob?.cancel()
        val bootId = _state.value.configReport?.bootId
        streamJob = scope.launch {
            streamController.streamNewJob(
                jobName = jobName,
                motions = motions,
                dryRun = dryRun,
                bootId = bootId,
                isConnected = { _state.value.connectionStatus == ConnectionStatus.Connected },
                telemetryProvider = { _state.value.telemetry },
                sendBeginJob = { isDry ->
                    sendSystem(SystemAction.BEGIN_JOB, if (isDry) 1 else 0)?.errorCode
                },
                sendRawBatch = ::sendRaw
            )
        }
    }

    fun recoverInterruptedStream() {
        val bootId = _state.value.configReport?.bootId ?: return
        _state.update { it.copy(canRecoverInterruptedJob = false) }
        streamJob?.cancel()
        streamJob = scope.launch {
            streamController.recoverInterruptedJob(
                currentBootId = bootId,
                isConnected = { _state.value.connectionStatus == ConnectionStatus.Connected },
                telemetryProvider = { _state.value.telemetry },
                sendFlushQueue = { sendSystem(SystemAction.FLUSH_QUEUE)?.errorCode },
                sendResume = { sendSystem(SystemAction.RESUME)?.errorCode },
                sendRawBatch = ::sendRaw
            )
        }
    }

    fun clearStreamStatus() {
        streamController.resetToIdle()
        _state.update { it.copy(canRecoverInterruptedJob = false) }
    }

    suspend fun probeDeviceInfo(target: PlotterTarget = _state.value.target): HttpResult<DeviceInfoDto> {
        val res = transport.getDeviceInfo(target)
        if (res is HttpResult.Success) {
            _state.update { it.copy(lastDeviceInfo = res.data) }
        }
        return res
    }

    suspend fun listFlashFiles(): HttpResult<List<PltFileEntryDto>> =
        transport.listFiles(_state.value.target)

    suspend fun uploadPltFile(name: String, bytes: ByteArray): HttpResult<Unit> =
        transport.uploadFile(_state.value.target, name, bytes)

    suspend fun deleteFlashFile(name: String): HttpResult<Unit> =
        transport.deleteFile(_state.value.target, name)

    suspend fun runFlashFile(name: String): HttpResult<Unit> =
        transport.runFile(_state.value.target, name)

    suspend fun runProtocolSelfTest(): ProtocolSelfTestReport {
        val target = _state.value.target
        val targetLabel = "${target.host}:${target.port}"
        val checks = mutableListOf<SelfTestCheck>()

        val crcOk = Crc8.compute("123456789".toByteArray(Charsets.US_ASCII)) == 0xF4.toByte() &&
            MessageCodec.encode(DownstreamMessage.ConfigGet)
                .contentEquals(byteArrayOf(0x55, 0xAA.toByte(), 0x05, 0x00, 0x3C)) &&
            MessageCodec.encode(DownstreamMessage.System(SystemPayload(SystemAction.EMERGENCY_STOP)))
                .contentEquals(byteArrayOf(0x55, 0xAA.toByte(), 0x04, 0x02, 0x05, 0x00, 0x84.toByte()))
        checks.add(SelfTestCheck("Golden CRC-8 Vectors (1-3)", crcOk, if (crcOk) "0xF4 / 0x3C / 0x84" else "Mismatch"))

        val secret = PlotterAuth.parseHexSecret("00112233445566778899AABBCCDDEEFF")
        val hmacHex = secret?.let {
            PlotterAuth.toHexUpper(PlotterAuth.computeHmac(it, 0x0102030405060708L, 0x11223344L))
        }
        val hmacOk = hmacHex == "DE3B885893D079634E207477F04529CCD798275FEFB327D7D21BF219CE56A88D"
        checks.add(SelfTestCheck("Golden HMAC-SHA256 Vector (4)", hmacOk, if (hmacOk) "Matched v1.1" else "Mismatch"))

        val infoRes = probeDeviceInfo(target)
        checks.add(
            when (infoRes) {
                is HttpResult.Success -> SelfTestCheck(
                    "HTTP GET /api/info",
                    infoRes.data.protocolVersion == ProtocolContract.PROTOCOL_VERSION,
                    "name=${infoRes.data.name} boot=0x${infoRes.data.bootId.toString(16)} heap=${infoRes.data.freeHeap}"
                )
                is HttpResult.Failure -> SelfTestCheck("HTTP GET /api/info", false, "HTTP ${infoRes.statusCode ?: "-"}: ${infoRes.message}")
            }
        )

        if (_state.value.connectionStatus != ConnectionStatus.Connected) {
            checks.add(SelfTestCheck("Live WebSocket Checks", false, "Not connected"))
            return ProtocolSelfTestReport(targetLabel, checks)
        }

        val rtt = pingNow()
        checks.add(SelfTestCheck("MSG_PING / MSG_PONG", rtt != null, rtt?.let { "${it} ms RTT" } ?: "Timeout"))

        val cfg = requestConfig()
        val cfgOk = cfg != null &&
            cfg.protocolVersion == ProtocolContract.PROTOCOL_VERSION &&
            cfg.ringBufferCapacity == ProtocolContract.RING_BUFFER_CAPACITY &&
            cfg.bootId != 0L
        checks.add(
            SelfTestCheck(
                "MSG_CONFIG_GET / REPORT",
                cfgOk,
                cfg?.let { "v${it.protocolVersion} buf=${it.ringBufferCapacity} boot=0x${it.bootId.toString(16)}" } ?: "Timeout"
            )
        )

        val telemWaiter = scope.async(start = CoroutineStart.UNDISPATCHED) {
            withTimeoutOrNull(CMD_TIMEOUT_MS) { telemetryEvents.first() }
        }
        sendSystem(SystemAction.REQUEST_TELEMETRY)
        val telem = telemWaiter.await()
        checks.add(
            SelfTestCheck(
                "MSG_TELEMETRY Live",
                telem != null,
                telem?.let { "${it.state.name} free=${it.freeSlots} err=${it.errorCode.name}" } ?: "Timeout"
            )
        )

        val biArcEnabled = ((cfg?.featureFlags ?: 0) and FeatureFlags.BI_ARC) != 0
        if (!biArcEnabled) {
            val arcAck = sendAndAwaitAck(
                DownstreamMessage.Arc(ArcPayload(seqId = 1L, endX = 100, endY = 100, centerDx = 50, centerDy = 0)),
                MsgType.ARC.code,
                CMD_TIMEOUT_MS
            )
            val arcOk = arcAck?.errorCode == ErrorCode.UNSUPPORTED_MSG
            checks.add(
                SelfTestCheck(
                    "MSG_ARC Feature Gate",
                    arcOk,
                    arcAck?.let { "ACK=${it.errorCode.name}" } ?: "Timeout"
                )
            )
        }

        return ProtocolSelfTestReport(targetLabel, checks)
    }

    private suspend fun sendAndAwaitAck(
        message: DownstreamMessage,
        expectedMsgType: Int,
        timeoutMs: Long
    ): CmdAckPayload? {
        val waiter = scope.async(start = CoroutineStart.UNDISPATCHED) {
            withTimeoutOrNull(timeoutMs) {
                ackEvents.first { it.ackedMsgType == expectedMsgType || it.errorCode == ErrorCode.AUTH_REQUIRED }
            }
        }
        if (!sendMessage(message)) {
            waiter.cancel()
            return null
        }
        return waiter.await()
    }

    companion object {
        private const val CMD_TIMEOUT_MS: Long = 2000L
    }
}