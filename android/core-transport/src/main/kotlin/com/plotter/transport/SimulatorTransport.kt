package com.plotter.transport

import com.plotter.protocol.ApiErrorDto
import com.plotter.protocol.DeviceInfoDto
import com.plotter.protocol.PlotterJson
import com.plotter.protocol.PltFileEntryDto
import com.plotter.simulator.FirmwareProfile
import com.plotter.simulator.HttpSimResponse
import com.plotter.simulator.SimulatorEvent
import com.plotter.simulator.VirtualEsp32Machine
import com.plotter.simulator.VirtualStroke
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.SendChannel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer

class SimulatorTransport(
    val machine: VirtualEsp32Machine = VirtualEsp32Machine(),
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val tickPeriodMs: Long = VirtualEsp32Machine.TELEMETRY_PERIOD_MS
) : PlotterTransport {
    private val mutex = Mutex()
    private var activeChannel: SendChannel<TransportEvent>? = null
    private var lastRecordedStrokeCount: Int = 0

    private val _speed = MutableStateFlow(SimSpeed.REAL_1X)
    val speed: StateFlow<SimSpeed> = _speed.asStateFlow()

    private val _profile = MutableStateFlow(machine.settings.profile)
    val profile: StateFlow<FirmwareProfile> = _profile.asStateFlow()

    private val _inkStrokes = MutableStateFlow<List<VirtualStroke>>(emptyList())
    val inkStrokes: StateFlow<List<VirtualStroke>> = _inkStrokes.asStateFlow()

    fun setSpeed(newSpeed: SimSpeed) {
        _speed.update { newSpeed }
    }

    suspend fun setProfile(newProfile: FirmwareProfile) = withContext(dispatcher) {
        mutex.withLock {
            machine.setProfile(newProfile)
            _profile.update { newProfile }
        }
    }

    suspend fun setForceClientBusy(enabled: Boolean) = withContext(dispatcher) {
        mutex.withLock {
            machine.forceClientBusy = enabled
        }
    }

    suspend fun corruptNextUpstreamCrc() = withContext(dispatcher) {
        mutex.withLock {
            machine.corruptNextUpstreamCrc = true
        }
    }

    suspend fun clearVirtualPaper() = withContext(dispatcher) {
        mutex.withLock {
            machine.clearVirtualPaper()
            lastRecordedStrokeCount = 0
            _inkStrokes.update { emptyList() }
        }
    }

    suspend fun injectBrownout() = withContext(dispatcher) {
        val (sink, events) = mutex.withLock {
            val s = activeChannel
            val e = machine.injectBrownout()
            if (e.any { it is SimulatorEvent.SocketClosed }) {
                activeChannel = null
            }
            s to e
        }
        deliverEvents(sink, events, closeAfterSocketClosed = true)
    }

    suspend fun injectDisconnect() = withContext(dispatcher) {
        val (sink, events) = mutex.withLock {
            val s = activeChannel
            val e = machine.injectDisconnect()
            if (e.any { it is SimulatorEvent.SocketClosed }) {
                activeChannel = null
            }
            s to e
        }
        deliverEvents(sink, events, closeAfterSocketClosed = true)
    }

    override fun openSession(target: PlotterTarget): Flow<TransportEvent> = channelFlow {
        val initialEvents = mutex.withLock {
            activeChannel = channel
            machine.onClientConnect()
        }
        send(TransportEvent.Opened)
        val closedImmediately = deliverEvents(channel, initialEvents, closeAfterSocketClosed = false)
        if (closedImmediately) {
            mutex.withLock {
                if (activeChannel === channel) activeChannel = null
            }
            return@channelFlow
        }

        try {
            while (isActive) {
                delay(tickPeriodMs)
                val events = mutex.withLock {
                    if (activeChannel !== channel) {
                        emptyList()
                    } else {
                        val out = machine.advanceMs(tickPeriodMs * _speed.value.multiplier, commElapsedMs = tickPeriodMs)
                        syncInkSnapshotLocked()
                        out
                    }
                }
                if (deliverEvents(channel, events, closeAfterSocketClosed = false)) {
                    break
                }
            }
        } finally {
            withContext(NonCancellable) {
                mutex.withLock {
                    if (activeChannel === channel) {
                        activeChannel = null
                        machine.onClientDisconnect()
                    }
                }
            }
        }
    }.flowOn(dispatcher)

    override suspend fun sendBinary(bytes: ByteArray): Boolean = withContext(dispatcher) {
        val (sink, events) = mutex.withLock {
            val s = activeChannel ?: return@withContext false
            val e = machine.receiveClientBytes(bytes)
            syncInkSnapshotLocked()
            if (e.any { it is SimulatorEvent.SocketClosed }) {
                activeChannel = null
            }
            s to e
        }
        deliverEvents(sink, events, closeAfterSocketClosed = true)
        true
    }

    override suspend fun closeSession(): Unit = withContext(dispatcher) {
        val sink = mutex.withLock {
            val s = activeChannel
            activeChannel = null
            machine.onClientDisconnect()
            s
        }
        sink?.close()
        Unit
    }

    override suspend fun getDeviceInfo(target: PlotterTarget): HttpResult<DeviceInfoDto> = withContext(dispatcher) {
        val resp = mutex.withLock { machine.httpGetInfo() }
        parseJsonResult(resp) {
            PlotterJson.instance.decodeFromString(DeviceInfoDto.serializer(), it)
        }
    }

    override suspend fun listFiles(target: PlotterTarget): HttpResult<List<PltFileEntryDto>> = withContext(dispatcher) {
        val resp = mutex.withLock { machine.httpListFiles(target.secretHex) }
        parseJsonResult(resp) {
            PlotterJson.instance.decodeFromString(ListSerializer(PltFileEntryDto.serializer()), it)
        }
    }

    override suspend fun uploadFile(
        target: PlotterTarget,
        name: String,
        pltBytes: ByteArray
    ): HttpResult<Unit> = withContext(dispatcher) {
        val resp = mutex.withLock { machine.httpUploadFile(name, pltBytes, target.secretHex) }
        parseUnitResult(resp)
    }

    override suspend fun deleteFile(target: PlotterTarget, name: String): HttpResult<Unit> = withContext(dispatcher) {
        val resp = mutex.withLock { machine.httpDeleteFile(name, target.secretHex) }
        parseUnitResult(resp)
    }

    override suspend fun runFile(target: PlotterTarget, name: String): HttpResult<Unit> = withContext(dispatcher) {
        val resp = mutex.withLock { machine.httpRunFile(name, target.secretHex) }
        parseUnitResult(resp)
    }

    private fun syncInkSnapshotLocked() {
        val snap = machine.inkRecorder.snapshot()
        if (snap.size != lastRecordedStrokeCount) {
            lastRecordedStrokeCount = snap.size
            _inkStrokes.update { snap }
        }
    }

    private suspend fun deliverEvents(
        sink: SendChannel<TransportEvent>?,
        events: List<SimulatorEvent>,
        closeAfterSocketClosed: Boolean
    ): Boolean {
        if (sink == null) return false
        var closed = false
        for (ev in events) {
            when (ev) {
                is SimulatorEvent.UpstreamFrame -> sink.trySend(TransportEvent.BinaryMessage(ev.rawBytes))
                is SimulatorEvent.SocketClosed -> {
                    sink.trySend(TransportEvent.Closed(ev.code, ev.reason))
                    closed = true
                }
            }
        }
        if (closed && closeAfterSocketClosed) {
            sink.close()
        }
        return closed
    }

    private fun <T> parseJsonResult(resp: HttpSimResponse, parser: (String) -> T): HttpResult<T> =
        if (resp.statusCode in 200..299) {
            HttpResult.Success(parser(resp.bodyJson))
        } else {
            HttpResult.Failure(resp.statusCode, extractError(resp.bodyJson))
        }

    private fun parseUnitResult(resp: HttpSimResponse): HttpResult<Unit> =
        if (resp.statusCode in 200..299) {
            HttpResult.Success(Unit)
        } else {
            HttpResult.Failure(resp.statusCode, extractError(resp.bodyJson))
        }

    private fun extractError(body: String): String = try {
        PlotterJson.instance.decodeFromString(ApiErrorDto.serializer(), body).error
    } catch (_: Exception) {
        body
    }
}