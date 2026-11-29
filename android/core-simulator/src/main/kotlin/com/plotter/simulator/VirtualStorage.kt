package com.plotter.simulator

import com.plotter.protocol.ApiErrorDto
import com.plotter.protocol.ApiOkDto
import com.plotter.protocol.PayloadSizes
import com.plotter.protocol.PlotterAuth
import com.plotter.protocol.PlotterJson
import com.plotter.protocol.PltDecodeResult
import com.plotter.protocol.PltFile
import com.plotter.protocol.PltFileCodec
import com.plotter.protocol.PltFileEntryDto
import com.plotter.protocol.SystemState
import kotlinx.serialization.builtins.ListSerializer

sealed interface LoadForRunResult {
    data class Ready(val file: PltFile, val response: HttpSimResponse) : LoadForRunResult
    data class Rejected(
        val response: HttpSimResponse,
        val softLimitExceeded: Boolean = false
    ) : LoadForRunResult
}

class VirtualStorage(
    private val capacityBytes: Long = 1_048_576L,
    val mounted: Boolean = true
) {
    private data class StoredFile(
        val name: String,
        val bytes: ByteArray,
        val file: PltFile
    )

    private val files = LinkedHashMap<String, StoredFile>()

    val usedBytes: Long
        get() = files.values.sumOf { it.bytes.size.toLong() }

    val freeBytes: Long
        get() = if (!mounted) 0L else (capacityBytes - usedBytes).coerceAtLeast(0L)

    fun isAuthorized(authRequired: Boolean, authHeader: String?, expectedSecret: ByteArray): Boolean {
        if (!authRequired) return true
        if (authHeader == null) return false
        return PlotterAuth.constantTimeHexSecretEquals(authHeader, expectedSecret)
    }

    fun listFiles(
        authRequired: Boolean,
        authHeader: String?,
        expectedSecret: ByteArray
    ): HttpSimResponse {
        if (!isAuthorized(authRequired, authHeader, expectedSecret)) {
            return unauthorized()
        }
        val entries = if (!mounted) {
            emptyList()
        } else {
            files.values.map {
                PltFileEntryDto(
                    name = it.name,
                    size = it.bytes.size.toLong(),
                    packets = it.file.header.packetCount,
                    boundsX = it.file.header.boundsX,
                    boundsY = it.file.header.boundsY
                )
            }
        }
        return HttpSimResponse(
            200,
            PlotterJson.instance.encodeToString(ListSerializer(PltFileEntryDto.serializer()), entries)
        )
    }

    fun uploadFile(
        name: String?,
        body: ByteArray,
        currentState: SystemState,
        authRequired: Boolean,
        authHeader: String?,
        expectedSecret: ByteArray
    ): HttpSimResponse {
        if (!isAuthorized(authRequired, authHeader, expectedSecret)) {
            return unauthorized()
        }
        if (!mounted || currentState != SystemState.IDLE || name == null || !PltFileCodec.isValidFilename(name)) {
            return errorResponse(400, "invalid_upload")
        }
        if (body.size < PayloadSizes.FILE_HEADER) {
            return errorResponse(400, "invalid_upload")
        }
        val existingSize = files[name]?.bytes?.size?.toLong() ?: 0L
        if (body.size.toLong() > freeBytes + existingSize) {
            return errorResponse(400, "invalid_upload")
        }
        val decoded = PltFileCodec.decode(body)
        if (decoded !is PltDecodeResult.Success) {
            return errorResponse(400, "invalid_upload")
        }
        files[name] = StoredFile(name, body.copyOf(), decoded.file)
        return okResponse()
    }

    fun deleteFile(
        name: String?,
        currentState: SystemState,
        authRequired: Boolean,
        authHeader: String?,
        expectedSecret: ByteArray
    ): HttpSimResponse {
        if (!isAuthorized(authRequired, authHeader, expectedSecret)) {
            return unauthorized()
        }
        if (name.isNullOrEmpty()) {
            return errorResponse(400, "missing_name")
        }
        if (!mounted || currentState != SystemState.IDLE || !PltFileCodec.isValidFilename(name)) {
            return errorResponse(409, "delete_failed")
        }
        if (files.remove(name) == null) {
            return errorResponse(409, "delete_failed")
        }
        return okResponse()
    }

    fun loadForRun(
        name: String?,
        currentState: SystemState,
        maxTravelX: Int,
        maxTravelY: Int,
        authRequired: Boolean,
        authHeader: String?,
        expectedSecret: ByteArray
    ): LoadForRunResult {
        if (!isAuthorized(authRequired, authHeader, expectedSecret)) {
            return LoadForRunResult.Rejected(unauthorized())
        }
        if (!mounted || currentState != SystemState.IDLE || name == null || !PltFileCodec.isValidFilename(name)) {
            return LoadForRunResult.Rejected(errorResponse(409, "start_failed"))
        }
        val stored = files[name] ?: return LoadForRunResult.Rejected(errorResponse(409, "start_failed"))
        val header = stored.file.header
        if (header.boundsX > maxTravelX || header.boundsY > maxTravelY) {
            return LoadForRunResult.Rejected(
                response = errorResponse(409, "start_failed"),
                softLimitExceeded = true
            )
        }
        return LoadForRunResult.Ready(stored.file, okResponse())
    }

    private fun okResponse(): HttpSimResponse =
        HttpSimResponse(200, PlotterJson.instance.encodeToString(ApiOkDto.serializer(), ApiOkDto(true)))

    private fun unauthorized(): HttpSimResponse = errorResponse(401, "unauthorized")

    private fun errorResponse(code: Int, reason: String): HttpSimResponse =
        HttpSimResponse(code, PlotterJson.instance.encodeToString(ApiErrorDto.serializer(), ApiErrorDto(reason)))
}