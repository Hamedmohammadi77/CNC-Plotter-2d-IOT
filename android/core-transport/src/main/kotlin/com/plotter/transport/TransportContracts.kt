package com.plotter.transport

import com.plotter.protocol.DeviceInfoDto
import com.plotter.protocol.PltFileEntryDto
import com.plotter.protocol.PltFileMetaDto
import kotlinx.coroutines.flow.Flow

data class PlotterTarget(
    val host: String = TransportModuleInfo.DEFAULT_SOFTAP_HOST,
    val port: Int = TransportModuleInfo.DEFAULT_PORT,
    val secretHex: String? = null
)

sealed interface TransportEvent {
    data object Opened : TransportEvent
    data class BinaryMessage(val bytes: ByteArray) : TransportEvent {
        override fun equals(other: Any?) = this === other || (other is BinaryMessage && bytes.contentEquals(other.bytes))
        override fun hashCode() = bytes.contentHashCode()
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
    suspend fun listFiles(target: PlotterTarget, includeMeta: Boolean = false): HttpResult<List<PltFileEntryDto>>
    suspend fun uploadFile(target: PlotterTarget, name: String, pltBytes: ByteArray): HttpResult<Unit>
    suspend fun uploadFileMeta(target: PlotterTarget, name: String, meta: PltFileMetaDto): HttpResult<Unit> = HttpResult.Success(Unit)
    suspend fun gotoMm(target: PlotterTarget, xMm: Float, yMm: Float): HttpResult<Unit> = HttpResult.Failure(null, "unsupported")
    suspend fun deleteFile(target: PlotterTarget, name: String): HttpResult<Unit>
    suspend fun runFile(target: PlotterTarget, name: String): HttpResult<Unit>
}