package com.plotter.app.ui.features.calibration

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.plotter.engine.DiagnosticPatternRegistry
import com.plotter.protocol.BacklashMode
import com.plotter.protocol.ConfigFlags
import com.plotter.protocol.ConfigPayload
import com.plotter.protocol.ConfigReportPayload
import com.plotter.protocol.ErrorCode
import com.plotter.protocol.SystemState
import com.plotter.transport.ConnectionStatus
import com.plotter.transport.PlotterSessionManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@Immutable
data class CalibrationState(
    val connected: Boolean = false,
    val canEdit: Boolean = false,
    val featureFlags: Int = 0,
    val bootIdHex: String = "-",
    val axisInvertMask: Int = 0,
    val backlashMode: BacklashMode = BacklashMode.FIRMWARE,
    val backlashX: String = ConfigPayload.default().backlashStepsX.toString(),
    val backlashY: String = ConfigPayload.default().backlashStepsY.toString(),
    val stepsX: String = ConfigPayload.default().stepsPerMmXX100.toString(),
    val stepsY: String = ConfigPayload.default().stepsPerMmYX100.toString(),
    val stepsZ: String = ConfigPayload.default().stepsPerMmZX100.toString(),
    val maxX: String = ConfigPayload.default().maxTravelX.toString(),
    val maxY: String = ConfigPayload.default().maxTravelY.toString(),
    val zUp: String = ConfigPayload.default().zUpPos.toString(),
    val zDown: String = ConfigPayload.default().zDownPos.toString(),
    val drawUs: String = ConfigPayload.default().defaultDrawDelayUs.toString(),
    val rapidUs: String = ConfigPayload.default().defaultRapidDelayUs.toString(),
    val expectedMm: String = "50",
    val measuredXMm: String = "",
    val measuredYMm: String = "",
    val persistNvs: Boolean = true,
    val banner: String? = null
)

class CalibrationViewModel(
    private val session: PlotterSessionManager
) : ViewModel() {
    private val _state = MutableStateFlow(CalibrationState())
    val state: StateFlow<CalibrationState> = _state.asStateFlow()
    private var loadedBoot: Long? = null

    init {
        viewModelScope.launch {
            session.state.collect { s ->
                val connected = s.connectionStatus == ConnectionStatus.Connected
                val st = s.telemetry?.state ?: SystemState.IDLE
                val report = s.configReport
                val toApply = report?.takeIf { loadedBoot != it.bootId }
                if (toApply != null) loadedBoot = toApply.bootId
                _state.update { cur ->
                    val base = cur.copy(connected = connected, canEdit = connected && (st == SystemState.IDLE || st == SystemState.HOLD_PAUSED))
                    if (toApply != null) base.applyReport(toApply) else base
                }
            }
        }
    }

    fun toggleAxis(bit: Int) = _state.update { it.copy(axisInvertMask = it.axisInvertMask xor bit) }
    fun setBacklashMode(mode: BacklashMode) = _state.update { it.copy(backlashMode = mode) }
    fun setPersistNvs(v: Boolean) = _state.update { it.copy(persistNvs = v) }
    fun update(fn: (CalibrationState) -> CalibrationState) = _state.update(fn)

    fun refresh() {
        viewModelScope.launch {
            val r = session.requestConfig()
            if (r != null) {
                loadedBoot = r.bootId
                _state.update { it.applyReport(r).copy(banner = "Config loaded") }
            } else {
                _state.update { it.copy(banner = "CONFIG_GET timeout") }
            }
        }
    }

    fun applyRuler() {
        val s = _state.value
        val exp = s.expectedMm.toFloatOrNull() ?: return
        val curX = s.stepsX.toIntOrNull() ?: ConfigPayload.default().stepsPerMmXX100
        val curY = s.stepsY.toIntOrNull() ?: ConfigPayload.default().stepsPerMmYX100
        val nx = s.measuredXMm.toFloatOrNull()?.let { DiagnosticPatternRegistry.calculateCalibratedStepsPerMmX100(curX, exp, it) }
        val ny = s.measuredYMm.toFloatOrNull()?.let { DiagnosticPatternRegistry.calculateCalibratedStepsPerMmX100(curY, exp, it) }
        if (nx == null && ny == null) {
            _state.update { it.copy(banner = "Enter measured X and/or Y mm") }
            return
        }
        _state.update { it.copy(stepsX = (nx ?: curX).toString(), stepsY = (ny ?: curY).toString(), banner = "Calculated X=${nx ?: curX} Y=${ny ?: curY}") }
    }

    fun push() {
        val s = _state.value
        val d = ConfigPayload.default()
        val flags = ConfigFlags.APPLY_NOW or if (s.persistNvs) ConfigFlags.PERSIST_NVS else 0
        val payload = d.copy(
            flags = flags,
            backlashMode = s.backlashMode,
            axisInvertMask = s.axisInvertMask,
            backlashStepsX = s.backlashX.toIntOrNull()?.coerceIn(0, 65535) ?: d.backlashStepsX,
            backlashStepsY = s.backlashY.toIntOrNull()?.coerceIn(0, 65535) ?: d.backlashStepsY,
            stepsPerMmXX100 = s.stepsX.toIntOrNull()?.coerceIn(1, 65535) ?: d.stepsPerMmXX100,
            stepsPerMmYX100 = s.stepsY.toIntOrNull()?.coerceIn(1, 65535) ?: d.stepsPerMmYX100,
            stepsPerMmZX100 = s.stepsZ.toIntOrNull()?.coerceIn(1, 65535) ?: d.stepsPerMmZX100,
            maxTravelX = s.maxX.toIntOrNull()?.coerceIn(100, 32766) ?: d.maxTravelX,
            maxTravelY = s.maxY.toIntOrNull()?.coerceIn(100, 32766) ?: d.maxTravelY,
            zUpPos = s.zUp.toIntOrNull()?.coerceIn(-32767, 32766)?.toShort() ?: d.zUpPos,
            zDownPos = s.zDown.toIntOrNull()?.coerceIn(-32767, 32766)?.toShort() ?: d.zDownPos,
            defaultDrawDelayUs = s.drawUs.toIntOrNull()?.coerceIn(700, 65535) ?: d.defaultDrawDelayUs,
            defaultRapidDelayUs = s.rapidUs.toIntOrNull()?.coerceIn(700, 65535) ?: d.defaultRapidDelayUs
        )
        viewModelScope.launch {
            val ack = session.sendConfigSet(payload)
            _state.update { it.copy(banner = if (ack?.errorCode == ErrorCode.NONE) "Config applied" else "Rejected: ${ack?.errorCode?.name ?: "timeout"}") }
        }
    }

    private fun CalibrationState.applyReport(r: ConfigReportPayload): CalibrationState {
        val c = r.config
        return copy(
            featureFlags = r.featureFlags,
            bootIdHex = "0x${r.bootId.toString(16).uppercase()}",
            axisInvertMask = c.axisInvertMask,
            backlashMode = c.backlashMode,
            backlashX = c.backlashStepsX.toString(),
            backlashY = c.backlashStepsY.toString(),
            stepsX = c.stepsPerMmXX100.toString(),
            stepsY = c.stepsPerMmYX100.toString(),
            stepsZ = c.stepsPerMmZX100.toString(),
            maxX = c.maxTravelX.toString(),
            maxY = c.maxTravelY.toString(),
            zUp = c.zUpPos.toString(),
            zDown = c.zDownPos.toString(),
            drawUs = c.defaultDrawDelayUs.toString(),
            rapidUs = c.defaultRapidDelayUs.toString()
        )
    }
}