package com.plotter.transport

import com.plotter.protocol.DownstreamMessage
import com.plotter.protocol.ErrorCode
import com.plotter.protocol.FrameCodec
import com.plotter.protocol.MessageCodec
import com.plotter.protocol.MotionPayload
import com.plotter.protocol.ProtocolContract
import com.plotter.protocol.SystemState
import com.plotter.protocol.TelemetryPayload
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

sealed interface StreamPhase {
    data object Idle : StreamPhase

    data class Streaming(
        val jobName: String,
        val dryRun: Boolean,
        val sentCount: Int,
        val ackedCount: Int,
        val totalCount: Int,
        val jobBootId: Long?
    ) : StreamPhase

    data class Paused(
        val jobName: String,
        val dryRun: Boolean,
        val ackedCount: Int,
        val totalCount: Int,
        val jobBootId: Long?
    ) : StreamPhase

    data class WaitingReconnect(
        val jobName: String,
        val dryRun: Boolean,
        val ackedCount: Int,
        val totalCount: Int,
        val jobBootId: Long?
    ) : StreamPhase

    data class Completed(
        val jobName: String,
        val totalCount: Int
    ) : StreamPhase

    data class BrownoutAborted(
        val jobName: String,
        val oldBootId: Long,
        val newBootId: Long
    ) : StreamPhase

    data class Failed(
        val jobName: String,
        val reason: String
    ) : StreamPhase
}

class MotionStreamController {
    private val _state = MutableStateFlow<StreamPhase>(StreamPhase.Idle)
    val state: StateFlow<StreamPhase> = _state.asStateFlow()

    private var activeJobName: String = ""
    private var activeDryRun: Boolean = false
    private var activeBootId: Long? = null
    private var storedMotions: List<MotionPayload> = emptyList()

    fun hasRecoverableJob(): Boolean =
        _state.value is StreamPhase.WaitingReconnect && storedMotions.isNotEmpty()

    fun onDisconnected() {
        val current = _state.value
        when (current) {
            is StreamPhase.Streaming -> {
                _state.update {
                    StreamPhase.WaitingReconnect(
                        jobName = current.jobName,
                        dryRun = current.dryRun,
                        ackedCount = current.ackedCount,
                        totalCount = current.totalCount,
                        jobBootId = current.jobBootId
                    )
                }
            }
            is StreamPhase.Paused -> {
                _state.update {
                    StreamPhase.WaitingReconnect(
                        jobName = current.jobName,
                        dryRun = current.dryRun,
                        ackedCount = current.ackedCount,
                        totalCount = current.totalCount,
                        jobBootId = current.jobBootId
                    )
                }
            }
            StreamPhase.Idle,
            is StreamPhase.WaitingReconnect,
            is StreamPhase.Completed,
            is StreamPhase.BrownoutAborted,
            is StreamPhase.Failed -> Unit
        }
    }

    fun evaluateReconnectBootId(newBootId: Long): Boolean {
        val waiting = _state.value as? StreamPhase.WaitingReconnect ?: return false
        val oldBootId = waiting.jobBootId
        if (oldBootId != null && oldBootId != newBootId) {
            storedMotions = emptyList()
            _state.update { StreamPhase.BrownoutAborted(waiting.jobName, oldBootId, newBootId) }
            return false
        }
        return storedMotions.isNotEmpty()
    }

    fun resetToIdle() {
        storedMotions = emptyList()
        activeJobName = ""
        activeBootId = null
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
        sendRawBatch: suspend (ByteArray) -> Boolean
    ) {
        if (motions.isEmpty()) {
            _state.update { StreamPhase.Completed(jobName, 0) }
            return
        }
        activeJobName = jobName
        activeDryRun = dryRun
        activeBootId = bootId
        storedMotions = motions

        val beginErr = sendBeginJob(dryRun)
        if (beginErr != ErrorCode.NONE) {
            _state.update { StreamPhase.Failed(jobName, "BEGIN_JOB rejected: ${beginErr ?: "timeout"}") }
            return
        }

        streamFromIndex(
            startIndex = 0,
            initialLastSentSeq = 0L,
            isConnected = isConnected,
            telemetryProvider = telemetryProvider,
            sendRawBatch = sendRawBatch
        )
    }

    suspend fun recoverInterruptedJob(
        currentBootId: Long,
        isConnected: () -> Boolean,
        telemetryProvider: () -> TelemetryPayload?,
        sendFlushQueue: suspend () -> ErrorCode?,
        sendResume: suspend () -> ErrorCode?,
        sendRawBatch: suspend (ByteArray) -> Boolean
    ) {
        val waiting = _state.value as? StreamPhase.WaitingReconnect ?: return
        val oldBoot = waiting.jobBootId
        if (oldBoot != null && oldBoot != currentBootId) {
            storedMotions = emptyList()
            _state.update { StreamPhase.BrownoutAborted(waiting.jobName, oldBoot, currentBootId) }
            return
        }

        val telem = telemetryProvider()
        if (telem == null || telem.state != SystemState.HOLD_PAUSED) {
            _state.update { StreamPhase.Failed(waiting.jobName, "Device not in HOLD_PAUSED for recovery") }
            return
        }

        val lastAck = telem.lastAckSeq
        if (sendFlushQueue() != ErrorCode.NONE) {
            _state.update { StreamPhase.Failed(waiting.jobName, "FLUSH_QUEUE failed during recovery") }
            return
        }
        if (sendResume() != ErrorCode.NONE) {
            _state.update { StreamPhase.Failed(waiting.jobName, "RESUME failed during recovery") }
            return
        }

        val resumeIdx = storedMotions.indexOfFirst { it.seqId > lastAck }
        if (resumeIdx == -1) {
            storedMotions = emptyList()
            _state.update { StreamPhase.Completed(waiting.jobName, waiting.totalCount) }
            return
        }

        streamFromIndex(
            startIndex = resumeIdx,
            initialLastSentSeq = lastAck,
            isConnected = isConnected,
            telemetryProvider = telemetryProvider,
            sendRawBatch = sendRawBatch
        )
    }

    private suspend fun streamFromIndex(
        startIndex: Int,
        initialLastSentSeq: Long,
        isConnected: () -> Boolean,
        telemetryProvider: () -> TelemetryPayload?,
        sendRawBatch: suspend (ByteArray) -> Boolean
    ) {
        val total = storedMotions.size
        var nextIndex = startIndex
        var lastSentSeq = initialLastSentSeq
        val finalSeq = storedMotions.last().seqId

        while (true) {
            if (!isConnected()) {
                val acked = telemetryProvider()?.lastAckSeq?.toInt()?.coerceIn(0, total) ?: nextIndex
                _state.update {
                    StreamPhase.WaitingReconnect(activeJobName, activeDryRun, acked, total, activeBootId)
                }
                return
            }

            val telem = telemetryProvider()
            if (telem == null) {
                delay(POLL_INTERVAL_MS)
                continue
            }

            val ackedCount = telem.lastAckSeq.toInt().coerceIn(0, total)
            when (telem.state) {
                SystemState.ESTOP_LATCH -> {
                    storedMotions = emptyList()
                    _state.update { StreamPhase.Failed(activeJobName, "Emergency stop triggered") }
                    return
                }
                SystemState.ERROR -> {
                    storedMotions = emptyList()
                    _state.update { StreamPhase.Failed(activeJobName, "Device fault: ${telem.errorCode.name}") }
                    return
                }
                SystemState.HOLD_PAUSED -> {
                    _state.update {
                        StreamPhase.Paused(activeJobName, activeDryRun, ackedCount, total, activeBootId)
                    }
                    delay(POLL_INTERVAL_MS)
                    continue
                }
                SystemState.IDLE -> {
                    if (nextIndex >= total && telem.lastAckSeq >= finalSeq) {
                        storedMotions = emptyList()
                        _state.update { StreamPhase.Completed(activeJobName, total) }
                        return
                    }
                    delay(POLL_INTERVAL_MS)
                    continue
                }
                SystemState.STREAMING -> {
                    _state.update {
                        StreamPhase.Streaming(activeJobName, activeDryRun, nextIndex, ackedCount, total, activeBootId)
                    }
                    if (nextIndex >= total) {
                        if (telem.lastAckSeq >= finalSeq) {
                            storedMotions = emptyList()
                            _state.update { StreamPhase.Completed(activeJobName, total) }
                            return
                        }
                        delay(POLL_INTERVAL_MS)
                        continue
                    }

                    val inFlight = (lastSentSeq - telem.lastAckSeq).coerceAtLeast(0L).toInt()
                    val effectiveFree = minOf(
                        ProtocolContract.RING_BUFFER_CAPACITY - inFlight,
                        telem.freeSlots
                    )
                    if (effectiveFree > MIN_FREE_THRESHOLD) {
                        val batchCount = minOf(effectiveFree - CREDIT_HEADROOM, total - nextIndex, MAX_BATCH_PACKETS)
                        val slice = storedMotions.subList(nextIndex, nextIndex + batchCount)
                        val wireBatch = FrameCodec.encodeBatch(
                            slice.map { MessageCodec.toFrame(DownstreamMessage.Motion(it)) }
                        )
                        if (!sendRawBatch(wireBatch)) {
                            _state.update {
                                StreamPhase.WaitingReconnect(activeJobName, activeDryRun, ackedCount, total, activeBootId)
                            }
                            return
                        }
                        lastSentSeq = slice.last().seqId
                        nextIndex += batchCount
                        _state.update {
                            StreamPhase.Streaming(activeJobName, activeDryRun, nextIndex, ackedCount, total, activeBootId)
                        }
                    } else {
                        delay(POLL_INTERVAL_MS)
                    }
                }
                SystemState.BOOTING,
                SystemState.HOMING -> delay(POLL_INTERVAL_MS)
            }
        }
    }

    companion object {
        private const val MIN_FREE_THRESHOLD: Int = 4
        private const val CREDIT_HEADROOM: Int = 2
        private const val MAX_BATCH_PACKETS: Int = 8
        private const val POLL_INTERVAL_MS: Long = 15L
    }
}