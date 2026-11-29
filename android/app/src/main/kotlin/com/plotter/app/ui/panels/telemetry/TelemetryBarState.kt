package com.plotter.app.ui.panels.telemetry

import androidx.compose.runtime.Immutable
import com.plotter.protocol.ErrorCode
import com.plotter.protocol.ProtocolContract
import com.plotter.protocol.SystemState
import com.plotter.transport.ConnectionStatus

@Immutable
data class TelemetryBarState(
    val targetBadge: String = "SIM",
    val connectionStatus: ConnectionStatus = ConnectionStatus.Disconnected,
    val systemState: SystemState = SystemState.IDLE,
    val errorCode: ErrorCode = ErrorCode.NONE,
    val xMm: Float = 0f,
    val yMm: Float = 0f,
    val zMm: Float = 5f,
    val freeSlots: Int = ProtocolContract.RING_BUFFER_CAPACITY,
    val coilX: Boolean = false,
    val coilY: Boolean = false,
    val coilZ: Boolean = false,
    val penDown: Boolean = false,
    val zeroed: Boolean = false,
    val dryRun: Boolean = false,
    val offlineJob: Boolean = false,
    val pingRttMs: Long? = null,
    val canRecoverJob: Boolean = false
)

sealed interface TelemetryBarAction {
    data object EmergencyStop : TelemetryBarAction
    data object ClearError : TelemetryBarAction
    data object RecoverJob : TelemetryBarAction
}