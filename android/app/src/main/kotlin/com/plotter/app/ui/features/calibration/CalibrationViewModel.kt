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
import java.util.Locale
import kotlin.math.roundToInt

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
    val stepsXMm: String = formatFixed(ConfigPayload.default().stepsPerMmXX100),
    val stepsYMm: String = formatFixed(ConfigPayload.default().stepsPerMmYX100),
    val stepsZMm: String = formatFixed(ConfigPayload.default().stepsPerMmZX100),
    val maxXMm: String = formatFixed(ConfigPayload.default().maxTravelX),
    val maxYMm: String = formatFixed(ConfigPayload.default().maxTravelY),
    val zUpMm: String = formatFixed(ConfigPayload.default().zUpPos.toInt()),
    val zDownMm: String = formatFixed(ConfigPayload.default().zDownPos.toInt()),
    val zMinMm: String = formatFixed(ConfigPayload.default().zMinPos.toInt()),
    val zMaxMm: String = formatFixed(ConfigPayload.default().zMaxPos.toInt()),
    val drawUs: String = ConfigPayload.default().defaultDrawDelayUs.toString(),
    val rapidUs: String = ConfigPayload.default().defaultRapidDelayUs.toString(),
    val zDelayUs: String = ConfigPayload.default().defaultZDelayUs.toString(),
    val penSettleMs: String = ConfigPayload.default().penSettleMs.toString(),
    val coilIdleTimeoutMs: String = ConfigPayload.default().coilIdleTimeoutMs.toString(),
    val showAdvanced: Boolean = false,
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
    fun toggleAdvanced() = _state.update { it.copy(showAdvanced = !it.showAdvanced) }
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
        val curX = parseFixed(s.stepsXMm, ConfigPayload.default().stepsPerMmXX100, 1, 65535)
        val curY = parseFixed(s.stepsYMm, ConfigPayload.default().stepsPerMmYX100, 1, 65535)
        val nx = s.measuredXMm.toFloatOrNull()?.let { DiagnosticPatternRegistry.calculateCalibratedStepsPerMmX100(curX, exp, it) }
        val ny = s.measuredYMm.toFloatOrNull()?.let { DiagnosticPatternRegistry.calculateCalibratedStepsPerMmX100(curY, exp, it) }
        if (nx == null && ny == null) {
            _state.update { it.copy(banner = "Enter measured X and/or Y mm") }
            return
        }
        val nextX = formatFixed(nx ?: curX)
        val nextY = formatFixed(ny ?: curY)
        _state.update { it.copy(stepsXMm = nextX, stepsYMm = nextY, banner = "Calibrated X=$nextX  Y=$nextY steps/mm") }
    }

    fun push() {
        val s = _state.value
        val d = ConfigPayload.default()
        val flags = ConfigFlags.APPLY_NOW or if (s.persistNvs) ConfigFlags.PERSIST_NVS else 0
        val zMin = parseFixed(s.zMinMm, d.zMinPos.toInt(), -32767, 32766)
        val zMax = parseFixed(s.zMaxMm, d.zMaxPos.toInt(), -32767, 32766).coerceAtLeast(zMin)
        val zUp = parseFixed(s.zUpMm, d.zUpPos.toInt(), zMin, zMax).toShort()
        val zDown = parseFixed(s.zDownMm, d.zDownPos.toInt(), zMin, zMax).toShort()

        val payload = d.copy(
            flags = flags,
            backlashMode = s.backlashMode,
            axisInvertMask = s.axisInvertMask,
            backlashStepsX = s.backlashX.toIntOrNull()?.coerceIn(0, 65535) ?: d.backlashStepsX,
            backlashStepsY = s.backlashY.toIntOrNull()?.coerceIn(0, 65535) ?: d.backlashStepsY,
            stepsPerMmXX100 = parseFixed(s.stepsXMm, d.stepsPerMmXX100, 1, 65535),
            stepsPerMmYX100 = parseFixed(s.stepsYMm, d.stepsPerMmYX100, 1, 65535),
            stepsPerMmZX100 = parseFixed(s.stepsZMm, d.stepsPerMmZX100, 1, 65535),
            maxTravelX = parseFixed(s.maxXMm, d.maxTravelX, 100, 32766),
            maxTravelY = parseFixed(s.maxYMm, d.maxTravelY, 100, 32766),
            zUpPos = zUp,
            zDownPos = zDown,
            zMinPos = zMin.toShort(),
            zMaxPos = zMax.toShort(),
            defaultDrawDelayUs = s.drawUs.toIntOrNull()?.coerceIn(700, 65535) ?: d.defaultDrawDelayUs,
            defaultRapidDelayUs = s.rapidUs.toIntOrNull()?.coerceIn(700, 65535) ?: d.defaultRapidDelayUs,
            defaultZDelayUs = s.zDelayUs.toIntOrNull()?.coerceIn(700, 65535) ?: d.defaultZDelayUs,
            penSettleMs = s.penSettleMs.toIntOrNull()?.coerceIn(0, 65535) ?: d.penSettleMs,
            coilIdleTimeoutMs = s.coilIdleTimeoutMs.toIntOrNull()?.coerceIn(100, 2000) ?: d.coilIdleTimeoutMs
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
            stepsXMm = formatFixed(c.stepsPerMmXX100),
            stepsYMm = formatFixed(c.stepsPerMmYX100),
            stepsZMm = formatFixed(c.stepsPerMmZX100),
            maxXMm = formatFixed(c.maxTravelX),
            maxYMm = formatFixed(c.maxTravelY),
            zUpMm = formatFixed(c.zUpPos.toInt()),
            zDownMm = formatFixed(c.zDownPos.toInt()),
            zMinMm = formatFixed(c.zMinPos.toInt()),
            zMaxMm = formatFixed(c.zMaxPos.toInt()),
            drawUs = c.defaultDrawDelayUs.toString(),
            rapidUs = c.defaultRapidDelayUs.toString(),
            zDelayUs = c.defaultZDelayUs.toString(),
            penSettleMs = c.penSettleMs.toString(),
            coilIdleTimeoutMs = c.coilIdleTimeoutMs.toString()
        )
    }
}

private fun formatFixed(valueX100: Int): String =
    String.format(Locale.US, "%.2f", valueX100 / 100.0)

private fun parseFixed(text: String, fallback: Int, minVal: Int, maxVal: Int): Int {
    val parsed = text.toDoubleOrNull() ?: return fallback
    return (parsed * 100.0).roundToInt().coerceIn(minVal, maxVal)
}