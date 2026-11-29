package com.plotter.app.ui.panels.telemetry

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.plotter.protocol.ErrorCode
import com.plotter.protocol.ProtocolContract
import com.plotter.protocol.StatusFlags
import com.plotter.protocol.SystemAction
import com.plotter.protocol.SystemState
import com.plotter.transport.PlotterSessionManager
import com.plotter.transport.PlotterTarget
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class TelemetryBarViewModel(
    private val session: PlotterSessionManager
) : ViewModel() {
    val state: StateFlow<TelemetryBarState> = session.state
        .map { s ->
            val t = s.telemetry
            val flags = t?.statusFlags ?: 0
            val badge = when (val target = s.target) {
                is PlotterTarget.Simulator -> "SIM"
                is PlotterTarget.RealDevice -> target.host
            }
            TelemetryBarState(
                targetBadge = badge,
                connectionStatus = s.connectionStatus,
                systemState = t?.state ?: SystemState.IDLE,
                errorCode = t?.errorCode ?: ErrorCode.NONE,
                xMm = (t?.currentX ?: 0) / 100f,
                yMm = (t?.currentY ?: 0) / 100f,
                zMm = (t?.currentZ ?: ProtocolContract.DEFAULT_Z_UP_POS) / 100f,
                freeSlots = t?.freeSlots ?: ProtocolContract.RING_BUFFER_CAPACITY,
                coilX = (flags and StatusFlags.COIL_X) != 0,
                coilY = (flags and StatusFlags.COIL_Y) != 0,
                coilZ = (flags and StatusFlags.COIL_Z) != 0,
                penDown = (flags and StatusFlags.PEN_DOWN) != 0,
                zeroed = (flags and StatusFlags.ZEROED) != 0,
                dryRun = (flags and StatusFlags.DRY_RUN) != 0,
                offlineJob = (flags and StatusFlags.OFFLINE_JOB) != 0,
                pingRttMs = s.pingRttMs,
                canRecoverJob = s.canRecoverInterruptedJob
            )
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TelemetryBarState())

    fun onAction(action: TelemetryBarAction) {
        when (action) {
            TelemetryBarAction.EmergencyStop -> viewModelScope.launch { session.emergencyStop() }
            TelemetryBarAction.ClearError -> viewModelScope.launch { session.sendSystem(SystemAction.CLEAR_ERROR) }
            TelemetryBarAction.RecoverJob -> session.recoverInterruptedStream()
        }
    }
}