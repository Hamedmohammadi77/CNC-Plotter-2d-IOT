package com.plotter.transport

import com.plotter.protocol.DownstreamMessage
import com.plotter.protocol.ErrorCode
import com.plotter.protocol.FrameCodec
import com.plotter.protocol.MessageCodec
import com.plotter.protocol.MessageDecodeResult
import com.plotter.protocol.MotionPayload
import com.plotter.protocol.PltDecodeResult
import com.plotter.protocol.PltFileCodec
import com.plotter.protocol.ProtocolContract
import com.plotter.protocol.SystemState
import com.plotter.protocol.TelemetryPayload
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean

sealed interface StreamPhase {
    data object Idle : StreamPhase
    data class Streaming(val jobName: String, val dryRun: Boolean, val sentCount: Int, val ackedCount: Int, val totalCount: Int, val jobBootId: Long?) : StreamPhase
    data class Paused(val jobName: String, val dryRun: Boolean, val ackedCount: Int, val totalCount: Int, val jobBootId: Long?) : StreamPhase
    data class WaitingReconnect(val jobName: String, val dryRun: Boolean, val ackedCount: Int, val totalCount: Int, val jobBootId: Long?) : StreamPhase
    data class Completed(val jobName: String, val totalCount: Int) : StreamPhase
    data class BrownoutAborted(val jobName: String, val oldBootId: Long, val newBootId: Long) : StreamPhase
    data class Failed(val jobName: String, val reason: String) : StreamPhase
}

class MotionStreamController(
    private val queueFile: File? = null,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) {
    private val _state = MutableStateFlow<StreamPhase>(StreamPhase.Idle)
    val state: StateFlow<StreamPhase> = _state.asStateFlow()

    private val restoreAttempted = AtomicBoolean(queueFile == null)
    private var activeJobName = ""
    private var activeDryRun = false
    private var activeBootId: Long? = null
    private var activeHost = ""
    private var activePort = 0
    private var storedMotions: List<MotionPayload> = emptyList()

    fun isRestoreAttempted(): Boolean = restoreAttempted.get()
    fun hasRecoverableJob(): Boolean = _state.value is StreamPhase.WaitingReconnect && storedMotions.isNotEmpty()

    fun matchesTarget(host: String, port: Int): Boolean =
        activeHost.isEmpty() || (activeHost == host && activePort == port)

    suspend fun restorePersistedQueueAsync() {
        val f = queueFile ?: return
        if (restoreAttempted.get()) return
        withContext(ioDispatcher) {
            if (!restoreAttempted.compareAndSet(false, true)) return@withContext
            if (!f.exists() || storedMotions.isNotEmpty()) return@withContext
            try {
                val raw = f.readBytes()
                if (raw.size < 26 || !raw.copyOfRange(0, 4).contentEquals(QUEUE_MAGIC)) {
                    f.delete()
                    return@withContext
                }
                val buf = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
                buf.position(4)
                val dry = buf.get().toInt() != 0
                val hasBoot = buf.get().toInt() != 0
                val boot = buf.long
                val port = buf.int
                val hostLen = buf.int
                if (hostLen < 0 || hostLen > 128 || 26 + hostLen > raw.size) { f.delete(); return@withContext }
                val hostBytes = ByteArray(hostLen); buf.get(hostBytes)
                val nameLen = buf.int
                if (nameLen < 0 || nameLen > 128 || 26 + hostLen + nameLen >= raw.size) { f.delete(); return@withContext }
                val nameBytes = ByteArray(nameLen); buf.get(nameBytes)
                val pltBytes = raw.copyOfRange(26 + hostLen + nameLen, raw.size)
                val decoded = PltFileCodec.decode(pltBytes) as? PltDecodeResult.Success ?: run { f.delete(); return@withContext }
                val motions = decoded.file.frames.mapNotNull { fr ->
                    when (val m = MessageCodec.decodeDownstreamFrame(fr)) {
                        is MessageDecodeResult.Success -> (m.message as? DownstreamMessage.Motion)?.payload
                        else -> null
                    }
                }
                if (motions.isEmpty()) { f.delete(); return@withContext }
                if (storedMotions.isEmpty()) {
                    activeHost = String(hostBytes, Charsets.UTF_8)
                    activePort = port
                    activeJobName = String(nameBytes, Charsets.UTF_8)
                    activeDryRun = dry
                    activeBootId = if (hasBoot) boot else null
                    storedMotions = motions
                    _state.value = StreamPhase.WaitingReconnect(activeJobName, activeDryRun, 0, motions.size, activeBootId)
                }
            } catch (_: Exception) {
                try { f.delete() } catch (_: Exception) {}
            }
        }
    }

    private suspend fun persistQueueAsync() {
        val f = queueFile ?: return
        withContext(ioDispatcher) {
            try {
                val motions = storedMotions
                if (motions.isEmpty()) { f.delete(); return@withContext }
                f.parentFile?.mkdirs()
                val plt = PltFileCodec.encodeMessages(motions.map { DownstreamMessage.Motion(it) }, 0, 0)
                val hostBytes = activeHost.toByteArray(Charsets.UTF_8).take(128).toByteArray()
                val nameBytes = activeJobName.toByteArray(Charsets.UTF_8).take(128).toByteArray()
                val hdr = ByteBuffer.allocate(26 + hostBytes.size + nameBytes.size).order(ByteOrder.LITTLE_ENDIAN)
                    .put(QUEUE_MAGIC)
                    .put(if (activeDryRun) 1 else 0)
                    .put(if (activeBootId != null) 1 else 0)
                    .putLong(activeBootId ?: 0L)
                    .putInt(activePort)
                    .putInt(hostBytes.size)
                    .put(hostBytes)
                    .putInt(nameBytes.size)
                    .put(nameBytes)
                    .array()
                val tmp = File(f.parentFile, "${f.name}.tmp")
                tmp.outputStream().use { it.write(hdr); it.write(plt) }
                if (!tmp.renameTo(f)) { f.writeBytes(tmp.readBytes()); tmp.delete() }
            } catch (_: Exception) {
            }
        }
    }

    suspend fun deletePersistedQueueAsync() {
        val f = queueFile ?: return
        withContext(ioDispatcher) {
            try { f.delete() } catch (_: Exception) {}
        }
    }

    fun onDisconnected() {
        when (val current = _state.value) {
            is StreamPhase.Streaming -> _state.update { StreamPhase.WaitingReconnect(current.jobName, current.dryRun, current.ackedCount, current.totalCount, current.jobBootId) }
            is StreamPhase.Paused -> _state.update { StreamPhase.WaitingReconnect(current.jobName, current.dryRun, current.ackedCount, current.totalCount, current.jobBootId) }
            else -> Unit
        }
    }

    fun evaluateReconnectBootId(newBootId: Long): Boolean {
        val waiting = _state.value as? StreamPhase.WaitingReconnect ?: return false
        val oldBootId = waiting.jobBootId
        if (oldBootId != null && oldBootId != newBootId) {
            storedMotions = emptyList(); activeHost = ""; activePort = 0
            _state.update { StreamPhase.BrownoutAborted(waiting.jobName, oldBootId, newBootId) }
            return false
        }
        return storedMotions.isNotEmpty()
    }

    fun resetToIdle() {
        storedMotions = emptyList(); activeJobName = ""; activeBootId = null; activeHost = ""; activePort = 0
        _state.update { StreamPhase.Idle }
    }

    suspend fun streamNewJob(
        jobName: String,
        motions: List<MotionPayload>,
        dryRun: Boolean,
        bootId: Long?,
        isConnected: () -> Boolean,
        telemetryProvider: () -> TelemetryPayload?,
        sendBeginJob: suspend (Boolean) -> ErrorCode?,
        sendRawBatch: suspend (ByteArray) -> Boolean,
        targetHost: String = "",
        targetPort: Int = 0
    ) {
        if (motions.isEmpty()) { _state.update { StreamPhase.Completed(jobName, 0) }; return }
        restoreAttempted.set(true)
        activeJobName = jobName; activeDryRun = dryRun; activeBootId = bootId
        activeHost = targetHost; activePort = targetPort
        storedMotions = motions
        persistQueueAsync()
        val beginErr = sendBeginJob(dryRun)
        if (beginErr != ErrorCode.NONE) {
            deletePersistedQueueAsync()
            _state.update { StreamPhase.Failed(jobName, "BEGIN_JOB rejected: ${beginErr ?: "timeout"}") }
            return
        }
        streamFromIndex(0, 0L, isConnected, telemetryProvider, sendRawBatch)
    }

    /** Returns true when recovery should remain retryable (e.g., waiting for initial telemetry). */
    suspend fun recoverInterruptedJob(
        currentBootId: Long,
        isConnected: () -> Boolean,
        telemetryProvider: () -> TelemetryPayload?,
        sendFlushQueue: suspend () -> ErrorCode?,
        sendResume: suspend () -> ErrorCode?,
        sendRawBatch: suspend (ByteArray) -> Boolean
    ): Boolean {
        val waiting = _state.value as? StreamPhase.WaitingReconnect ?: return false
        val oldBoot = waiting.jobBootId
        if (oldBoot != null && oldBoot != currentBootId) {
            storedMotions = emptyList(); activeHost = ""; activePort = 0; deletePersistedQueueAsync()
            _state.update { StreamPhase.BrownoutAborted(waiting.jobName, oldBoot, currentBootId) }
            return false
        }
        var telem = telemetryProvider()
        var waitedMs = 0L
        while (telem == null && isConnected() && waitedMs < TELEMETRY_WAIT_MS) {
            delay(POLL_INTERVAL_MS)
            waitedMs += POLL_INTERVAL_MS
            telem = telemetryProvider()
        }
        if (telem == null) {
            return true
        }
        if (telem.state != SystemState.HOLD_PAUSED) {
            _state.update { StreamPhase.Failed(waiting.jobName, "Device not in HOLD_PAUSED for recovery") }
            return false
        }
        val lastAck = telem.lastAckSeq
        if (sendFlushQueue() != ErrorCode.NONE) { _state.update { StreamPhase.Failed(waiting.jobName, "FLUSH_QUEUE failed during recovery") }; return false }
        if (sendResume() != ErrorCode.NONE) { _state.update { StreamPhase.Failed(waiting.jobName, "RESUME failed during recovery") }; return false }
        val resumeIdx = storedMotions.indexOfFirst { it.seqId > lastAck }
        if (resumeIdx == -1) {
            storedMotions = emptyList(); activeHost = ""; activePort = 0; deletePersistedQueueAsync()
            _state.update { StreamPhase.Completed(waiting.jobName, waiting.totalCount) }
            return false
        }
        streamFromIndex(resumeIdx, lastAck, isConnected, telemetryProvider, sendRawBatch)
        return false
    }

    private suspend fun streamFromIndex(
        startIndex: Int,
        initialLastSentSeq: Long,
        isConnected: () -> Boolean,
        telemetryProvider: () -> TelemetryPayload?,
        sendRawBatch: suspend (ByteArray) -> Boolean
    ) {
        val total = storedMotions.size; var nextIndex = startIndex; var lastSentSeq = initialLastSentSeq
        val finalSeq = storedMotions.last().seqId
        while (true) {
            if (!isConnected()) {
                val acked = telemetryProvider()?.lastAckSeq?.toInt()?.coerceIn(0, total) ?: nextIndex
                _state.update { StreamPhase.WaitingReconnect(activeJobName, activeDryRun, acked, total, activeBootId) }
                return
            }
            val telem = telemetryProvider()
            if (telem == null) { delay(POLL_INTERVAL_MS); continue }
            val ackedCount = telem.lastAckSeq.toInt().coerceIn(0, total)
            when (telem.state) {
                SystemState.ESTOP_LATCH -> { storedMotions = emptyList(); activeHost = ""; activePort = 0; deletePersistedQueueAsync(); _state.update { StreamPhase.Failed(activeJobName, "Emergency stop triggered") }; return }
                SystemState.ERROR -> { storedMotions = emptyList(); activeHost = ""; activePort = 0; deletePersistedQueueAsync(); _state.update { StreamPhase.Failed(activeJobName, "Device fault: ${telem.errorCode.name}") }; return }
                SystemState.HOLD_PAUSED -> { _state.update { StreamPhase.Paused(activeJobName, activeDryRun, ackedCount, total, activeBootId) }; delay(POLL_INTERVAL_MS); continue }
                SystemState.IDLE -> {
                    if (nextIndex >= total && telem.lastAckSeq >= finalSeq) {
                        storedMotions = emptyList(); activeHost = ""; activePort = 0; deletePersistedQueueAsync()
                        _state.update { StreamPhase.Completed(activeJobName, total) }; return
                    }
                    delay(POLL_INTERVAL_MS); continue
                }
                SystemState.STREAMING -> {
                    _state.update { StreamPhase.Streaming(activeJobName, activeDryRun, nextIndex, ackedCount, total, activeBootId) }
                    if (nextIndex >= total) {
                        if (telem.lastAckSeq >= finalSeq) {
                            storedMotions = emptyList(); activeHost = ""; activePort = 0; deletePersistedQueueAsync()
                            _state.update { StreamPhase.Completed(activeJobName, total) }; return
                        }
                        delay(POLL_INTERVAL_MS); continue
                    }
                    val inFlight = (lastSentSeq - telem.lastAckSeq).coerceAtLeast(0L).toInt()
                    val effectiveFree = minOf(ProtocolContract.RING_BUFFER_CAPACITY - inFlight, telem.freeSlots)
                    if (effectiveFree > MIN_FREE_THRESHOLD) {
                        val batchCount = minOf(effectiveFree - CREDIT_HEADROOM, total - nextIndex, MAX_BATCH_PACKETS)
                        val slice = storedMotions.subList(nextIndex, nextIndex + batchCount)
                        val wireBatch = FrameCodec.encodeBatch(slice.map { MessageCodec.toFrame(DownstreamMessage.Motion(it)) })
                        if (!sendRawBatch(wireBatch)) {
                            _state.update { StreamPhase.WaitingReconnect(activeJobName, activeDryRun, ackedCount, total, activeBootId) }; return
                        }
                        lastSentSeq = slice.last().seqId; nextIndex += batchCount
                        _state.update { StreamPhase.Streaming(activeJobName, activeDryRun, nextIndex, ackedCount, total, activeBootId) }
                    } else delay(POLL_INTERVAL_MS)
                }
                SystemState.BOOTING, SystemState.HOMING, SystemState.CALIBRATING -> delay(POLL_INTERVAL_MS)
            }
        }
    }

    companion object {
        private val QUEUE_MAGIC = byteArrayOf(0x51, 0x50, 0x4C, 0x32)
        private const val MIN_FREE_THRESHOLD = 4
        private const val CREDIT_HEADROOM = 2
        private const val MAX_BATCH_PACKETS = 8
        private const val POLL_INTERVAL_MS = 15L
        private const val TELEMETRY_WAIT_MS = 1000L
    }
}
