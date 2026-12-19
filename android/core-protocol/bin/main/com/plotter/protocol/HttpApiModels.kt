package com.plotter.protocol

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class DeviceInfoDto(
    val name: String,
    @SerialName("fw_version") val fwVersion: Long,
    @SerialName("protocol_version") val protocolVersion: Int,
    @SerialName("boot_id") val bootId: Long,
    @SerialName("auth_required") val authRequired: Boolean,
    @SerialName("wifi_mode") val wifiMode: Int,
    val ip: String,
    @SerialName("free_heap") val freeHeap: Long,
    @SerialName("fs_free_bytes") val fsFreeBytes: Long
)

@Serializable
data class PltFileEntryDto(
    val name: String,
    val size: Long,
    val packets: Long,
    @SerialName("bounds_x") val boundsX: Int,
    @SerialName("bounds_y") val boundsY: Int
)

@Serializable
data class ApiOkDto(
    val ok: Boolean
)

@Serializable
data class ApiErrorDto(
    val error: String
)

object PlotterJson {
    val instance: Json = Json {
        ignoreUnknownKeys = true
    }
}