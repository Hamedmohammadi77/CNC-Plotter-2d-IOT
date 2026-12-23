package com.plotter.transport

import com.plotter.protocol.ArcPayload
import com.plotter.protocol.AuthMode
import com.plotter.protocol.AuthStatus
import com.plotter.protocol.BatchDecodeResult
import com.plotter.protocol.CalProbeMode
import com.plotter.protocol.CmdAckPayload
import com.plotter.protocol.ConfigPayload
import com.plotter.protocol.ConfigReportPayload
import com.plotter.protocol.Crc8
import com.plotter.protocol.DebugTelemPayload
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
import com.plotter.protocol.PairRequestPayload
import com.plotter.protocol.PairStatus
import com.plotter.protocol.PingPayload
import com.plotter.protocol.PlotterAuth
import com.plotter.protocol.PltFileEntryDto
import com.plotter.protocol.PltFileMetaDto
import com.plotter.protocol.PongPayload
import com.plotter.protocol.ProtocolContract
import com.plotter.protocol.SystemAction
import com.plotter.protocol.SystemPayload
import com.plotter.protocol.SystemState
import com.plotter.protocol.TelemetryPayload
import com.plotter.protocol.UpstreamMessage
import com.plotter.protocol.WifiConfigPayload
import com.plotter.protocol.WifiFlags
import com.plotter.protocol.WifiMode
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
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
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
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
    val debugTelemetry: DebugTelemPayload? = null,
    val debugHistory: List<DebugTelemPayload> = emptyList(),
    val configReport: ConfigReportPayload? = null,
    val lastAck: CmdAckPayload? = null,
    val pingRttMs: Long? = null,
    val lastDeviceInfo: DeviceInfoDto? = null,
    val lastErrorMessage: String? = null,
    val isPaired: Boolean = false,
    val debugTelemetryEnabled: Boolean = false,
    val canRecoverInterruptedJob: Boolean = false
)

data class SelfTestCheck(val name: String, val passed: Boolean, val detail: String)
data class ProtocolSelfTestReport(val targetLabel: String, val checks: List<SelfTestCheck>) {
    val allPassed: Boolean get() = checks.all { it.passed }
    fun toShareableText(): String = buildString {
        appendLine("CNC-Plotter v2 Diagnostic Report")
        appendLine("Target: $targetLabel")
        appendLine("Result: ${if (allPassed) "PASS" else "FAIL"} (${checks.count { it.passed }}/${checks.size})")
        appendLine("---")
        for (c in checks) appendLine("[${if (c.passed) "PASS" else "FAIL"}] ${c.name}: ${c.detail}")
    }
}

class PlotterSessionManager(
    private val transport: PlotterTransport,
    val frameTap: FrameTapLogger,
    private val scope: CoroutineScope,
    private val inkTracker: LiveInkTracker = LiveInkTracker(),
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val nonceGenerator: () -> Long = { SecureRandom().nextInt().toLong() and 0xFFFFFFFFL },
    private val keepaliveIntervalMs: Long = ProtocolContract.KEEPALIVE_INTERVAL_MS,
    queueFile: File? = null,
    private val onSecretPaired: (suspend (PlotterTarget, String) -> Unit)? = null,
    private val onPairingReset: (suspend () -> Unit)? = null,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) {
    private val streamController = MotionStreamController(queueFile, ioDispatcher)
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
    private val debugEvents = MutableSharedFlow<DebugTelemPayload>(extraBufferCapacity = 32)

    private var sessionJob: Job? = null
    private var keepaliveJob: Job? = null
    private var streamJob: Job? = null
    @Volatile private var pairingStorageError: String? = null

    fun clearInk() { inkTracker.clear() }

    fun selectTarget(target: PlotterTarget) {
        val changed = _state.value.target.host != target.host || _state.value.target.port != target.port
        if (_state.value.connectionStatus != ConnectionStatus.Disconnected) disconnect()
        if (changed) resetStreamAndDeleteAsync()
        _state.update { it.copy(target = target, lastErrorMessage = null, canRecoverInterruptedJob = false) }
    }

    suspend fun autoConnect(savedTarget: PlotterTarget, discovery: PlotterDiscovery? = null): PlotterTarget? {
        // 1. Try saved IP first for fast reconnect
        val savedProbe = withTimeoutOrNull(900L) { transport.getDeviceInfo(savedTarget) }
        if (savedProbe is HttpResult.Success) {
            return finishAutoConnect(savedTarget, savedProbe.data)
        }

        // 2. Race static fallback endpoints + mDNS in parallel
        val fallbacks = ArrayList<PlotterTarget>()
        for (h in listOf("127.0.0.1", "192.168.137.1", TransportModuleInfo.DEFAULT_SOFTAP_HOST)) {
            if (h != savedTarget.host || TransportModuleInfo.DEFAULT_PORT != savedTarget.port) {
                fallbacks.add(PlotterTarget(h, TransportModuleInfo.DEFAULT_PORT, null))
            }
        }

        val winner: Pair<PlotterTarget, DeviceInfoDto>? = supervisorScope {
            val mdnsJob = if (discovery != null) {
                async {
                    val found = withTimeoutOrNull(1000L) { discovery.discover().first { it.isNotEmpty() } }.orEmpty()
                    for (d in found) {
                        val sec = if (d.host == savedTarget.host && d.port == savedTarget.port) savedTarget.secretHex else null
                        val cand = PlotterTarget(d.host, d.port, sec)
                        val r = withTimeoutOrNull(900L) { transport.getDeviceInfo(cand) }
                        if (r is HttpResult.Success) return@async cand to r.data
                    }
                    null
                }
            } else null

            val staticJobs = fallbacks.map { cand ->
                async {
                    val r = withTimeoutOrNull(900L) { transport.getDeviceInfo(cand) }
                    if (r is HttpResult.Success) cand to r.data else null
                }
            }

            var foundPair: Pair<PlotterTarget, DeviceInfoDto>? = null
            for (j in staticJobs) {
                val res = j.await()
                if (res != null && foundPair == null) foundPair = res
            }
            if (foundPair == null) foundPair = mdnsJob?.await() else mdnsJob?.cancel()
            foundPair
        }

        if (winner != null) {
            return finishAutoConnect(winner.first, winner.second)
        }
        val msg = "No plotter found (saved IP / mDNS / 192.168.4.1)"
        _state.update { it.copy(connectionStatus = ConnectionStatus.Error(msg), lastErrorMessage = msg) }
        return null
    }

    private fun finishAutoConnect(cand: PlotterTarget, info: DeviceInfoDto): PlotterTarget? {
        _state.update { it.copy(lastDeviceInfo = info) }
        if (info.protocolVersion != ProtocolContract.PROTOCOL_VERSION) {
            val msg = "Version mismatch at ${cand.host}: device v${info.protocolVersion}, app v${ProtocolContract.PROTOCOL_VERSION}"
            _state.update { it.copy(connectionStatus = ConnectionStatus.Error(msg), lastErrorMessage = msg) }
            return null
        }
        connect(cand)
        return cand
    }

    fun connect(target: PlotterTarget = _state.value.target) {
        val hasActive = streamController.state.value.let { it is StreamPhase.Streaming || it is StreamPhase.Paused || it is StreamPhase.WaitingReconnect }
        val sameTarget = streamController.matchesTarget(target.host, target.port) &&
            ((_state.value.target.host == target.host && _state.value.target.port == target.port) || streamController.hasRecoverableJob())
        disconnectInternal(notifyStreamDisconnect = sameTarget && hasActive)
        if (!sameTarget && streamController.isRestoreAttempted()) {
            resetStreamAndDeleteAsync()
        }
        pairingStorageError = null
        inkTracker.resetCursor()
        _state.update {
            it.copy(
                target = target,
                connectionStatus = ConnectionStatus.Connecting,
                telemetry = null,
                lastErrorMessage = null,
                pingRttMs = null,
                canRecoverInterruptedJob = false
            )
        }
        sessionJob = scope.launch {
            streamController.restorePersistedQueueAsync()
            if (!streamController.matchesTarget(target.host, target.port)) {
                streamController.resetToIdle()
                streamController.deletePersistedQueueAsync()
            }
            transport.openSession(target).collect { event ->
                when (event) {
                    TransportEvent.Opened -> _state.update { if (it.connectionStatus == ConnectionStatus.Connecting) it.copy(connectionStatus = ConnectionStatus.Authenticating) else it }
                    is TransportEvent.BinaryMessage -> handleUpstreamBytes(event.bytes)
                    is TransportEvent.Closed -> {
                        stopKeepalive(); inkTracker.resetCursor(); streamController.onDisconnected()
                        val errMsg = when {
                            event.code == ProtocolContract.WS_CLOSE_CLIENT_BUSY -> "Device busy (another client active)"
                            event.reason.isNotBlank() && event.code != 1000 -> "Closed (${event.code}): ${event.reason}"
                            else -> null
                        }
                        _state.update { it.copy(connectionStatus = if (errMsg != null) ConnectionStatus.Error(errMsg) else ConnectionStatus.Disconnected, telemetry = null, debugTelemetryEnabled = false, lastErrorMessage = errMsg, canRecoverInterruptedJob = false) }
                    }
                    is TransportEvent.Failure -> {
                        stopKeepalive(); inkTracker.resetCursor(); streamController.onDisconnected()
                        _state.update { it.copy(connectionStatus = ConnectionStatus.Error(event.message), telemetry = null, debugTelemetryEnabled = false, lastErrorMessage = event.message, canRecoverInterruptedJob = false) }
                    }
                }
            }
        }
    }

    fun disconnect() {
        disconnectInternal(notifyStreamDisconnect = true)
        inkTracker.resetCursor()
        _state.update { it.copy(connectionStatus = ConnectionStatus.Disconnected, telemetry = null, debugTelemetryEnabled = false, canRecoverInterruptedJob = false) }
    }

    private fun disconnectInternal(notifyStreamDisconnect: Boolean) {
        stopKeepalive(); streamJob?.cancel(); streamJob = null
        if (notifyStreamDisconnect) streamController.onDisconnected()
        sessionJob?.cancel(); sessionJob = null
    }

    private fun resetStreamAndDeleteAsync() {
        streamController.resetToIdle()
        scope.launch { streamController.deletePersistedQueueAsync() }
    }

    private suspend fun failVersionMismatch(deviceVer: Int) {
        val err = "Protocol mismatch: device v$deviceVer, app v${ProtocolContract.PROTOCOL_VERSION}"
        disconnectInternal(notifyStreamDisconnect = false)
        _state.update { it.copy(connectionStatus = ConnectionStatus.Error(err), lastErrorMessage = err, telemetry = null) }
    }

    private suspend fun handleUpstreamBytes(rawBytes: ByteArray) {
        frameTap.record(WireDirection.RX, rawBytes)
        when (val batch = FrameCodec.decodeBatch(rawBytes, ProtocolContract.MAGIC_UPSTREAM)) {
            is BatchDecodeResult.Failure -> _state.update { it.copy(lastErrorMessage = "Upstream frame error: ${batch.error.name}") }
            is BatchDecodeResult.Success -> {
                for (frame in batch.frames) {
                    when (val decoded = MessageCodec.decodeUpstreamFrame(frame)) {
                        is MessageDecodeResult.Failure -> _state.update { it.copy(lastErrorMessage = "Upstream decode: ${decoded.error.name}") }
                        is MessageDecodeResult.Unsupported -> Unit
                        is MessageDecodeResult.Success -> dispatchUpstream(decoded.message)
                    }
                }
            }
        }
    }

    private suspend fun dispatchUpstream(msg: UpstreamMessage) {
        val target = _state.value.target
        when (msg) {
            is UpstreamMessage.AuthChallenge -> {
                if (msg.payload.protocolVersion != ProtocolContract.PROTOCOL_VERSION) { failVersionMismatch(msg.payload.protocolVersion); return }
                _state.update { it.copy(connectionStatus = ConnectionStatus.Authenticating, isPaired = msg.payload.authMode == AuthMode.HMAC_SHA256) }
                when (msg.payload.authMode) {
                    AuthMode.NONE -> Unit
                    AuthMode.TOFU_UNPAIRED -> sendMessage(DownstreamMessage.PairRequest(PairRequestPayload(ProtocolContract.PROTOCOL_VERSION)))
                    AuthMode.HMAC_SHA256 -> {
                        val secretBytes = target.secretHex?.let(PlotterAuth::parseHexSecret)
                        if (secretBytes == null) {
                            val err = "Already paired to another owner. Run Serial PAIR_RESET on ESP32."
                            disconnectInternal(notifyStreamDisconnect = false)
                            _state.update { it.copy(connectionStatus = ConnectionStatus.Error(err), lastErrorMessage = err) }
                            return
                        }
                        sendMessage(DownstreamMessage.AuthHandshake(PlotterAuth.buildHandshake(secretBytes, msg.payload.serverChallenge, nonceGenerator())))
                    }
                }
            }
            is UpstreamMessage.PairResult -> {
                if (msg.payload.protocolVersion != ProtocolContract.PROTOCOL_VERSION) { failVersionMismatch(msg.payload.protocolVersion); return }
                if (msg.payload.status != PairStatus.OK) {
                    val err = "Pairing rejected: ${msg.payload.status.name}"
                    _state.update { it.copy(connectionStatus = ConnectionStatus.Error(err), lastErrorMessage = err) }
                    return
                }
                val hex = PlotterAuth.toHexUpper(msg.payload.ownerSecret)
                val updated = target.copy(secretHex = hex)
                pairingStorageError = null
                _state.update { it.copy(target = updated, isPaired = true, lastErrorMessage = null) }
                try {
                    onSecretPaired?.invoke(updated, hex)
                } catch (e: Exception) {
                    val storeErr = e.message ?: "Failed storing pairing secret"
                    pairingStorageError = storeErr
                    _state.update { it.copy(lastErrorMessage = storeErr) }
                }
            }
            is UpstreamMessage.AuthResult -> {
                if (msg.payload.protocolVersion != ProtocolContract.PROTOCOL_VERSION) { failVersionMismatch(msg.payload.protocolVersion); return }
                if (msg.payload.status != AuthStatus.OK) {
                    val err = "Auth rejected: ${msg.payload.status.name}"
                    disconnectInternal(notifyStreamDisconnect = false)
                    _state.update { it.copy(connectionStatus = ConnectionStatus.Error(err), lastErrorMessage = err) }
                }
            }
            is UpstreamMessage.ConfigReport -> {
                val report = msg.payload
                if (report.protocolVersion != ProtocolContract.PROTOCOL_VERSION) { failVersionMismatch(report.protocolVersion); return }
                streamController.restorePersistedQueueAsync()
                val canRecover = streamController.evaluateReconnectBootId(report.bootId)
                if (streamController.state.value is StreamPhase.BrownoutAborted) {
                    scope.launch { streamController.deletePersistedQueueAsync() }
                }
                _state.update {
                    it.copy(
                        connectionStatus = ConnectionStatus.Connected,
                        configReport = report,
                        isPaired = report.isPaired || it.isPaired,
                        lastErrorMessage = pairingStorageError,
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
            is UpstreamMessage.DebugTelem -> {
                _state.update { cur ->
                    val nextHist = (cur.debugHistory + msg.payload).takeLast(40)
                    cur.copy(debugTelemetry = msg.payload, debugHistory = nextHist, isPaired = msg.payload.isPaired)
                }
                debugEvents.tryEmit(msg.payload)
            }
            is UpstreamMessage.CmdAck -> { _state.update { it.copy(lastAck = msg.payload) }; ackEvents.tryEmit(msg.payload) }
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
                sendMessage(DownstreamMessage.Ping(PingPayload(pingCounter.getAndIncrement(), clockMs())))
            }
        }
    }

    private fun stopKeepalive() { keepaliveJob?.cancel(); keepaliveJob = null }
    private suspend fun sendRaw(bytes: ByteArray): Boolean { frameTap.record(WireDirection.TX, bytes); return transport.sendBinary(bytes) }
    private suspend fun sendMessage(message: DownstreamMessage): Boolean = sendRaw(MessageCodec.encode(message))

    suspend fun sendSystem(action: SystemAction, param: Int = 0, timeoutMs: Long = CMD_TIMEOUT_MS): CmdAckPayload? {
        if (action == SystemAction.REQUEST_TELEMETRY) { sendMessage(DownstreamMessage.System(SystemPayload(action, param))); return null }
        return sendAndAwaitAck(DownstreamMessage.System(SystemPayload(action, param)), MsgType.SYSTEM.code, timeoutMs)
    }

    suspend fun resetPairing(): CmdAckPayload? {
        val ack = sendSystem(SystemAction.RESET_PAIRING)
        if (ack?.errorCode == ErrorCode.NONE) {
            pairingStorageError = null
            onPairingReset?.invoke()
            _state.update { it.copy(target = it.target.copy(secretHex = null), isPaired = false, debugTelemetryEnabled = false) }
        }
        return ack
    }

    suspend fun setDebugTelemetry(enabled: Boolean): CmdAckPayload? {
        val ack = sendSystem(SystemAction.SET_DEBUG_TELEM, if (enabled) 1 else 0)
        if (ack?.errorCode == ErrorCode.NONE) {
            _state.update { it.copy(debugTelemetryEnabled = enabled) }
        }
        return ack
    }
    suspend fun requestDebugSnapshot(timeoutMs: Long = CMD_TIMEOUT_MS): DebugTelemPayload? {
        val waiter = scope.async(start = CoroutineStart.UNDISPATCHED) { withTimeoutOrNull(timeoutMs) { debugEvents.first() } }
        if (!sendMessage(DownstreamMessage.System(SystemPayload(SystemAction.SET_DEBUG_TELEM, 2)))) { waiter.cancel(); return null }
        return waiter.await()
    }
    suspend fun calBegin(mode: CalProbeMode): CmdAckPayload? {
        val ack = sendSystem(SystemAction.CAL_BEGIN, mode.code)
        if (ack?.errorCode == ErrorCode.NONE) {
            // Clear stale calStepSeq from any previous probe
            _state.update { it.copy(debugTelemetry = null) }
        }
        return ack
    }
    suspend fun calAbort(): CmdAckPayload? = sendSystem(SystemAction.CAL_ABORT, 0)
    suspend fun calStepDone(holdMarkersLost: Boolean = false): CmdAckPayload? = sendSystem(SystemAction.CAL_STEP_DONE, if (holdMarkersLost) 1 else 0)

    suspend fun sendJog(payload: JogPayload, timeoutMs: Long = CMD_TIMEOUT_MS): CmdAckPayload? = sendAndAwaitAck(DownstreamMessage.Jog(payload), MsgType.JOG.code, timeoutMs)
    suspend fun sendConfigSet(config: ConfigPayload, timeoutMs: Long = CMD_TIMEOUT_MS): CmdAckPayload? = sendAndAwaitAck(DownstreamMessage.ConfigSet(config), MsgType.CONFIG_SET.code, timeoutMs)
    suspend fun sendWifiConfig(payload: WifiConfigPayload, timeoutMs: Long = CMD_TIMEOUT_MS): CmdAckPayload? = sendAndAwaitAck(DownstreamMessage.WifiConfig(payload), MsgType.WIFI_CONFIG.code, timeoutMs)

    suspend fun requestConfig(timeoutMs: Long = CMD_TIMEOUT_MS): ConfigReportPayload? {
        val waiter = scope.async(start = CoroutineStart.UNDISPATCHED) { withTimeoutOrNull(timeoutMs) { configEvents.first() } }
        if (!sendMessage(DownstreamMessage.ConfigGet)) { waiter.cancel(); return null }
        return waiter.await()
    }

    suspend fun pingNow(timeoutMs: Long = CMD_TIMEOUT_MS): Long? {
        val id = pingCounter.getAndIncrement(); val sentAt = clockMs()
        val waiter = scope.async(start = CoroutineStart.UNDISPATCHED) { withTimeoutOrNull(timeoutMs) { pongEvents.first { it.pingId == id } } }
        if (!sendMessage(DownstreamMessage.Ping(PingPayload(id, sentAt)))) { waiter.cancel(); return null }
        return (clockMs() - (waiter.await()?.clientTimeMs ?: return null)).coerceAtLeast(0L)
    }

    suspend fun emergencyStop() { streamJob?.cancel(); streamJob = null; resetStreamAndDeleteAsync(); sendSystem(SystemAction.EMERGENCY_STOP) }
    suspend fun abortPausedJob() { streamJob?.cancel(); streamJob = null; resetStreamAndDeleteAsync(); sendSystem(SystemAction.EMERGENCY_STOP); sendSystem(SystemAction.CLEAR_ERROR) }

    fun startStream(jobName: String, motions: List<MotionPayload>, dryRun: Boolean = false) {
        streamJob?.cancel()
        val bootId = _state.value.configReport?.bootId
        val target = _state.value.target
        streamJob = scope.launch {
            streamController.streamNewJob(
                jobName,
                motions,
                dryRun,
                bootId,
                { _state.value.connectionStatus == ConnectionStatus.Connected },
                { _state.value.telemetry },
                { isDry -> sendSystem(SystemAction.BEGIN_JOB, if (isDry) 1 else 0)?.errorCode },
                ::sendRaw,
                target.host,
                target.port
            )
        }
    }

    fun recoverInterruptedStream() {
        val bootId = _state.value.configReport?.bootId ?: return
        streamJob?.cancel()
        streamJob = scope.launch {
            val retryable = streamController.recoverInterruptedJob(
                bootId,
                { _state.value.connectionStatus == ConnectionStatus.Connected },
                { _state.value.telemetry },
                { sendSystem(SystemAction.FLUSH_QUEUE)?.errorCode },
                { sendSystem(SystemAction.RESUME)?.errorCode },
                ::sendRaw
            )
            _state.update { it.copy(canRecoverInterruptedJob = retryable) }
        }
    }

    fun clearStreamStatus() { resetStreamAndDeleteAsync(); _state.update { it.copy(canRecoverInterruptedJob = false) } }

    suspend fun probeDeviceInfo(target: PlotterTarget = _state.value.target): HttpResult<DeviceInfoDto> {
        val res = transport.getDeviceInfo(target)
        if (res is HttpResult.Success) _state.update { it.copy(lastDeviceInfo = res.data) }
        return res
    }
    suspend fun listFlashFiles(includeMeta: Boolean = true): HttpResult<List<PltFileEntryDto>> = transport.listFiles(_state.value.target, includeMeta)
    suspend fun uploadPltFile(name: String, bytes: ByteArray): HttpResult<Unit> = transport.uploadFile(_state.value.target, name, bytes)
    suspend fun uploadPltMeta(name: String, meta: PltFileMetaDto): HttpResult<Unit> = transport.uploadFileMeta(_state.value.target, name, meta)
    suspend fun gotoMm(xMm: Float, yMm: Float): HttpResult<Unit> = transport.gotoMm(_state.value.target, xMm, yMm)
    suspend fun deleteFlashFile(name: String): HttpResult<Unit> = transport.deleteFile(_state.value.target, name)
    suspend fun runFlashFile(name: String): HttpResult<Unit> = transport.runFile(_state.value.target, name)

    suspend fun runProtocolSelfTest(): ProtocolSelfTestReport {
        val target = _state.value.target; val targetLabel = "${target.host}:${target.port}"
        val checks = mutableListOf<SelfTestCheck>()
        val crcOk = Crc8.compute("123456789".toByteArray(Charsets.US_ASCII)) == 0xF4.toByte() &&
            MessageCodec.encode(DownstreamMessage.ConfigGet).contentEquals(byteArrayOf(0x55, 0xAA.toByte(), 0x05, 0x00, 0x3C)) &&
            MessageCodec.encode(DownstreamMessage.System(SystemPayload(SystemAction.EMERGENCY_STOP))).contentEquals(byteArrayOf(0x55, 0xAA.toByte(), 0x04, 0x02, 0x05, 0x00, 0x84.toByte())) &&
            MessageCodec.encode(DownstreamMessage.PairRequest()).contentEquals(byteArrayOf(0x55, 0xAA.toByte(), 0x0A, 0x04, 0x02, 0x00, 0x00, 0x00, 0x72)) &&
            MessageCodec.encode(DownstreamMessage.System(SystemPayload(SystemAction.RESET_PAIRING))).contentEquals(byteArrayOf(0x55, 0xAA.toByte(), 0x04, 0x02, 0x0E, 0x00, 0x13))
        checks.add(SelfTestCheck("Golden v2 CRC-8 Vectors", crcOk, if (crcOk) "0xF4/0x3C/0x84/0x72/0x13" else "Mismatch"))
        val secret = PlotterAuth.parseHexSecret("00112233445566778899AABBCCDDEEFF")
        val hmacOk = secret?.let { PlotterAuth.toHexUpper(PlotterAuth.computeHmac(it, 0x0102030405060708L, 0x11223344L)) } ==
            "DE3B885893D079634E207477F04529CCD798275FEFB327D7D21BF219CE56A88D"
        checks.add(SelfTestCheck("Golden HMAC-SHA256 Vector", hmacOk, if (hmacOk) "Matched v2" else "Mismatch"))
        val tmpTap = FrameTapLogger(redactSecrets = true)
        tmpTap.record(WireDirection.TX, MessageCodec.encode(DownstreamMessage.WifiConfig(WifiConfigPayload(WifiMode.STA_ONLY, WifiFlags.PERSIST_NVS, "TestNet", "RedactionProbePw"))))
        val redactOk = tmpTap.entries.value.firstOrNull()?.summary?.contains("RedactionProbePw") == false
        checks.add(SelfTestCheck("Wire Logger Redaction", redactOk, if (redactOk) "Secrets masked" else "Leak detected"))
        val infoRes = probeDeviceInfo(target)
        checks.add(when (infoRes) {
            is HttpResult.Success -> SelfTestCheck("HTTP GET /api/info", infoRes.data.protocolVersion == ProtocolContract.PROTOCOL_VERSION, "v${infoRes.data.protocolVersion} paired=${infoRes.data.paired}")
            is HttpResult.Failure -> SelfTestCheck("HTTP GET /api/info", false, "HTTP ${infoRes.statusCode ?: "-"}: ${infoRes.message}")
        })
        if (_state.value.connectionStatus != ConnectionStatus.Connected) {
            checks.add(SelfTestCheck("Live WebSocket Checks", false, "Not connected"))
            return ProtocolSelfTestReport(targetLabel, checks)
        }
        val rtt = pingNow()
        checks.add(SelfTestCheck("MSG_PING / MSG_PONG", rtt != null, rtt?.let { "$it ms RTT" } ?: "Timeout"))
        val cfg = requestConfig()
        checks.add(SelfTestCheck("MSG_CONFIG_GET / REPORT", cfg != null && cfg.protocolVersion == ProtocolContract.PROTOCOL_VERSION && cfg.bootId != 0L, cfg?.let { "v${it.protocolVersion} paired=${it.isPaired}" } ?: "Timeout"))
        val dbg = requestDebugSnapshot()
        checks.add(SelfTestCheck("MSG_DEBUG_TELEM Snapshot", dbg != null, dbg?.let { "heap=${it.freeHeap} jitter=${it.maxStepJitterUs}us t=${it.chipTempC}C" } ?: "Timeout"))
        val biArcEnabled = ((cfg?.featureFlags ?: 0) and FeatureFlags.BI_ARC) != 0
        if (!biArcEnabled) {
            val arcAck = sendAndAwaitAck(DownstreamMessage.Arc(ArcPayload(1L, endX = 100, endY = 100, centerDx = 50, centerDy = 0)), MsgType.ARC.code, CMD_TIMEOUT_MS)
            checks.add(SelfTestCheck("MSG_ARC Feature Gate", arcAck?.errorCode == ErrorCode.UNSUPPORTED_MSG, arcAck?.let { "ACK=${it.errorCode.name}" } ?: "Timeout"))
        }
        return ProtocolSelfTestReport(targetLabel, checks)
    }

    private suspend fun sendAndAwaitAck(message: DownstreamMessage, expectedMsgType: Int, timeoutMs: Long): CmdAckPayload? {
        val waiter = scope.async(start = CoroutineStart.UNDISPATCHED) {
            withTimeoutOrNull(timeoutMs) {
                ackEvents.first {
                    it.ackedMsgType == expectedMsgType ||
                        it.errorCode == ErrorCode.AUTH_REQUIRED ||
                        it.errorCode == ErrorCode.UNPAIRED ||
                        it.errorCode == ErrorCode.RATE_LIMITED ||
                        it.errorCode == ErrorCode.VERSION_MISMATCH
                }
            }
        }
        if (!sendMessage(message)) { waiter.cancel(); return null }
        return waiter.await()
    }

    companion object { private const val CMD_TIMEOUT_MS = 2000L }
}
