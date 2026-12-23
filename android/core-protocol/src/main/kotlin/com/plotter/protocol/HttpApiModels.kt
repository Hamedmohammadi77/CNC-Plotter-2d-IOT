package com.plotter.protocol

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class DeviceInfoDto(
    val name: String,
    @SerialName("protocol_version") val protocolVersion: Int,
    @SerialName("auth_required") val authRequired: Boolean,
    val paired: Boolean = false,
    @SerialName("fw_version") val fwVersion: Long = 0L,
    @SerialName("boot_id") val bootId: Long = 0L,
    @SerialName("wifi_mode") val wifiMode: Int = 0,
    val ip: String = "",
    @SerialName("free_heap") val freeHeap: Long = 0L,
    @SerialName("fs_free_bytes") val fsFreeBytes: Long = 0L
)

@Serializable
data class PltFileMetaDto(
    val title: String = "",
    val tags: List<String> = emptyList(),
    @SerialName("engine_id") val engineId: String = "",
    val score: Float = 0f
)

@Serializable
data class PltFileEntryDto(
    val name: String,
    val size: Long,
    val packets: Long,
    @SerialName("bounds_x") val boundsX: Int,
    @SerialName("bounds_y") val boundsY: Int,
    val meta: PltFileMetaDto? = null
)

@Serializable data class ApiOkDto(val ok: Boolean)
@Serializable data class ApiErrorDto(val error: String)

object PlotterJson {
    val instance: Json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
}