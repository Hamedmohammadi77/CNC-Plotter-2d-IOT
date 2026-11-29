package com.plotter.transport

import com.plotter.protocol.DeviceInfoDto
import com.plotter.protocol.PltFileEntryDto
import kotlinx.coroutines.flow.Flow

sealed interface PlotterTarget {
    val secretHex: String?

    data class Simulator(override val secretHex: String? = null) : PlotterTarget

    data class RealDevice(
        val host: String = TransportModuleInfo.DEFAULT_SOFTAP_HOST,
        val port: Int = TransportModuleInfo.DEFAULT_PORT,
        override val secretHex: String? = null
    ) : PlotterTarget
}

enum class SimSpeed(val multiplier: Int, val label: String) {
    REAL_1X(1, "1x Real"),
    FAST_10X(10, "10x Fast"),
    INSTANT(200, "Instant")
}

sealed interface TransportEvent {
    data object Opened : TransportEvent

    data class BinaryMessage(val bytes: ByteArray) : TransportEvent {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is BinaryMessage) return false
            return bytes.contentEquals(other.bytes)
        }

        override fun hashCode(): Int = bytes.contentHashCode()
    }

    data class Closed(val code: Int, val reason: String) : TransportEvent

    data class Failure(val message: String) : TransportEvent
}

sealed interface HttpResult<out T> {
    data class Success<T>(val data: T) : HttpResult<T>
    data class Failure(val statusCode: Int?, val message: String) : HttpResult<Nothing>
}

interface PlotterTransport {
    fun openSession(target: PlotterTarget): Flow<TransportEvent>
    suspend fun sendBinary(bytes: ByteArray): Boolean
    suspend fun closeSession()
    suspend fun getDeviceInfo(target: PlotterTarget): HttpResult<DeviceInfoDto>
    suspend fun listFiles(target: PlotterTarget): HttpResult<List<PltFileEntryDto>>
    suspend fun uploadFile(target: PlotterTarget, name: String, pltBytes: ByteArray): HttpResult<Unit>
    suspend fun deleteFile(target: PlotterTarget, name: String): HttpResult<Unit>
    suspend fun runFile(target: PlotterTarget, name: String): HttpResult<Unit>
}