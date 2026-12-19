package com.plotter.app.ui.features.home

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.plotter.protocol.ErrorCode
import com.plotter.protocol.ProtocolContract
import com.plotter.protocol.StatusFlags
import com.plotter.protocol.SystemAction
import com.plotter.protocol.SystemState
import com.plotter.transport.ConnectionStatus
import com.plotter.transport.PlotterSessionManager
import com.plotter.transport.StreamPhase
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@Immutable
data class HomeState(
    val connected: Boolean = false,
    val hostLabel: String = "192.168.4.1:8080",
    val systemState: SystemState = SystemState.IDLE,
    val errorCode: ErrorCode = ErrorCode.NONE,
    val xMm: Float = 0f,
    val yMm: Float = 0f,
    val zMm: Float = 5f,
    val freeSlots: Int = ProtocolContract.RING_BUFFER_CAPACITY,
    val penDown: Boolean = false,
    val zeroed: Boolean = false,
    val coilX: Boolean = false,
    val coilY: Boolean = false,
    val coilZ: Boolean = false,
    val rttMs: Long? = null,
    val streamPhase: StreamPhase = StreamPhase.Idle,
    val banner: String? = null
)

class HomeViewModel(
    private val session: PlotterSessionManager
) : ViewModel() {
    private val banner = MutableStateFlow<String?>(null)

    val state: StateFlow<HomeState> = combine(session.state, session.streamState, banner) { s, phase, msg ->
        val t = s.telemetry
        val f = t?.statusFlags ?: 0
        HomeState(
            connected = s.connectionStatus == ConnectionStatus.Connected,
            hostLabel = "${s.target.host}:${s.target.port}",
            systemState = t?.state ?: SystemState.IDLE,
            errorCode = t?.errorCode ?: ErrorCode.NONE,
            xMm = (t?.currentX ?: 0) / 100f,
            yMm = (t?.currentY ?: 0) / 100f,
            zMm = (t?.currentZ ?: ProtocolContract.DEFAULT_Z_UP_POS) / 100f,
            freeSlots = t?.freeSlots ?: ProtocolContract.RING_BUFFER_CAPACITY,
            penDown = (f and StatusFlags.PEN_DOWN) != 0,
            zeroed = (f and StatusFlags.ZEROED) != 0,
            coilX = (f and StatusFlags.COIL_X) != 0,
            coilY = (f and StatusFlags.COIL_Y) != 0,
            coilZ = (f and StatusFlags.COIL_Z) != 0,
            rttMs = s.pingRttMs,
            streamPhase = phase,
            banner = msg ?: s.lastErrorMessage
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeState())

    fun homeXy() = sendAction(SystemAction.HOME, 0, "Home XY")
    fun penUp() = sendAction(SystemAction.PEN_UP, 0, "Pen UP")
    fun deenergize() = sendAction(SystemAction.DEENERGIZE, 0, "Coils OFF")

    private fun sendAction(action: SystemAction, param: Int, label: String) {
        viewModelScope.launch {
            val ack = session.sendSystem(action, param)
            banner.update { ack?.let { "$label: ${it.errorCode.name}" } ?: "$label: not connected" }
        }
    }
}