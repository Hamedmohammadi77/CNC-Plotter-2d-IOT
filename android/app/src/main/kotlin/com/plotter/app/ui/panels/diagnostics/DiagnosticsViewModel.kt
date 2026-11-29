package com.plotter.app.ui.panels.diagnostics

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.plotter.engine.DiagnosticPatternRegistry
import com.plotter.protocol.ConfigFlags
import com.plotter.protocol.ConfigPayload
import com.plotter.protocol.ConfigReportPayload
import com.plotter.protocol.ErrorCode
import com.plotter.protocol.MsgType
import com.plotter.protocol.SystemState
import com.plotter.transport.ConnectionStatus
import com.plotter.transport.PlotterSessionManager
import com.plotter.transport.WireFrameEntry
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class DiagnosticsViewModel(
    private val session: PlotterSessionManager
) : ViewModel() {
    private val _state = MutableStateFlow(DiagnosticsState())
    val state: StateFlow<DiagnosticsState> = _state.asStateFlow()

    private var loadedFromBootId: Long? = null
    private var latestRawWire: List<WireFrameEntry> = emptyList()

    init {
        viewModelScope.launch {
            session.state.collect { s ->
                val connected = s.connectionStatus == ConnectionStatus.Connected
                val sysState = s.telemetry?.state ?: SystemState.IDLE
                val editable = connected && (sysState == SystemState.IDLE || sysState == SystemState.HOLD_PAUSED)
                val report = s.configReport
                val shouldLoad = report != null && loadedFromBootId != report.bootId
                if (shouldLoad && report != null) {
                    loadedFromBootId = report.bootId
                }
                _state.update { cur ->
                    val base = cur.copy(
                        connected = connected,
                        canEditConfig = editable
                    )
                    if (shouldLoad && report != null) base.applyReport(report) else base
                }
            }
        }
        viewModelScope.launch {
            session.wireLog.collect { entries ->
                latestRawWire = entries
                updateFilteredWire()
            }
        }
    }

    fun onAction(action: DiagnosticsAction) {
        when (action) {
            DiagnosticsAction.RefreshConfig -> refreshConfig()
            DiagnosticsAction.PushConfig -> pushConfig()
            is DiagnosticsAction.ToggleAxisBit -> _state.update {
                it.copy(axisInvertMask = it.axisInvertMask xor action.bit)
            }
            is DiagnosticsAction.SetBacklashMode -> _state.update { it.copy(backlashMode = action.mode) }
            is DiagnosticsAction.UpdateField -> updateField(action.field, action.value)
            is DiagnosticsAction.SetApplyNow -> _state.update { it.copy(applyNow = action.enabled) }
            is DiagnosticsAction.SetPersistNvs -> _state.update { it.copy(persistNvs = action.enabled) }
            DiagnosticsAction.ApplyRulerCalibration -> applyRulerCalibration()
            is DiagnosticsAction.SetHideNoiseFrames -> {
                _state.update { it.copy(hideNoiseFrames = action.enabled) }
                updateFilteredWire()
            }
            DiagnosticsAction.ClearWireLog -> session.frameTap.clear()
            DiagnosticsAction.PingNow -> viewModelScope.launch {
                val rtt = session.pingNow()
                _state.update {
                    it.copy(configBanner = rtt?.let { ms -> "PONG received (${ms} ms RTT)" } ?: "PING timeout")
                }
            }
            DiagnosticsAction.RunSelfTest -> runSelfTest()
        }
    }

    private fun updateFilteredWire() {
        val hideNoise = _state.value.hideNoiseFrames
        val filtered = if (hideNoise) {
            latestRawWire.filter { e ->
                !e.crcValid || (
                    e.msgTypeRaw != MsgType.TELEMETRY.code &&
                        e.msgTypeRaw != MsgType.PING.code &&
                        e.msgTypeRaw != MsgType.PONG.code
                    )
            }
        } else {
            latestRawWire
        }
        _state.update { it.copy(wireEntries = filtered.asReversed().take(80)) }
    }

    private fun refreshConfig() {
        viewModelScope.launch {
            val report = session.requestConfig()
            if (report != null) {
                loadedFromBootId = report.bootId
                _state.update { it.applyReport(report).copy(configBanner = "Config loaded from device") }
            } else {
                _state.update { it.copy(configBanner = "CONFIG_GET timeout") }
            }
        }
    }

    private fun pushConfig() {
        val s = _state.value
        val def = ConfigPayload.default()
        var flags = 0
        if (s.persistNvs) flags = flags or ConfigFlags.PERSIST_NVS
        if (s.applyNow) flags = flags or ConfigFlags.APPLY_NOW

        val payload = ConfigPayload(
            flags = flags,
            backlashMode = s.backlashMode,
            axisInvertMask = s.axisInvertMask,
            backlashStepsX = s.backlashXText.toIntOrNull()?.coerceIn(0, 65535) ?: def.backlashStepsX,
            backlashStepsY = s.backlashYText.toIntOrNull()?.coerceIn(0, 65535) ?: def.backlashStepsY,
            defaultDrawDelayUs = s.drawDelayText.toIntOrNull()?.coerceIn(700, 65535) ?: def.defaultDrawDelayUs,
            defaultRapidDelayUs = s.rapidDelayText.toIntOrNull()?.coerceIn(700, 65535) ?: def.defaultRapidDelayUs,
            defaultZDelayUs = s.zDelayText.toIntOrNull()?.coerceIn(700, 65535) ?: def.defaultZDelayUs,
            penSettleMs = s.penSettleText.toIntOrNull()?.coerceIn(0, 5000) ?: def.penSettleMs,
            zUpPos = s.zUpText.toIntOrNull()?.coerceIn(-32767, 32766)?.toShort() ?: def.zUpPos,
            zDownPos = s.zDownText.toIntOrNull()?.coerceIn(-32767, 32766)?.toShort() ?: def.zDownPos,
            zMinPos = s.zMinText.toIntOrNull()?.coerceIn(-32767, 32766)?.toShort() ?: def.zMinPos,
            zMaxPos = s.zMaxText.toIntOrNull()?.coerceIn(-32767, 32766)?.toShort() ?: def.zMaxPos,
            maxTravelX = s.maxTravelXText.toIntOrNull()?.coerceIn(100, 32766) ?: def.maxTravelX,
            maxTravelY = s.maxTravelYText.toIntOrNull()?.coerceIn(100, 32766) ?: def.maxTravelY,
            stepsPerMmXX100 = s.stepsXText.toIntOrNull()?.coerceIn(1, 65535) ?: def.stepsPerMmXX100,
            stepsPerMmYX100 = s.stepsYText.toIntOrNull()?.coerceIn(1, 65535) ?: def.stepsPerMmYX100,
            stepsPerMmZX100 = s.stepsZText.toIntOrNull()?.coerceIn(1, 65535) ?: def.stepsPerMmZX100,
            coilIdleTimeoutMs = s.coilTimeoutText.toIntOrNull()?.coerceIn(100, 2000) ?: def.coilIdleTimeoutMs
        )

        viewModelScope.launch {
            val ack = session.sendConfigSet(payload)
            if (ack?.errorCode == ErrorCode.NONE) {
                val updated = session.requestConfig()
                _state.update { cur ->
                    val synced = if (updated != null) cur.applyReport(updated) else cur
                    synced.copy(configBanner = "Config applied (${ack.errorCode.name})")
                }
            } else {
                _state.update {
                    it.copy(configBanner = ack?.let { a -> "Rejected: ${a.errorCode.name}" } ?: "CONFIG_SET timeout")
                }
            }
        }
    }

    private fun applyRulerCalibration() {
        val s = _state.value
        val expected = s.expectedMmText.toFloatOrNull() ?: return
        val curX = s.stepsXText.toIntOrNull() ?: ConfigPayload.default().stepsPerMmXX100
        val curY = s.stepsYText.toIntOrNull() ?: ConfigPayload.default().stepsPerMmYX100
        val newX = s.measuredXMmText.toFloatOrNull()?.let {
            DiagnosticPatternRegistry.calculateCalibratedStepsPerMmX100(curX, expected, it)
        }
        val newY = s.measuredYMmText.toFloatOrNull()?.let {
            DiagnosticPatternRegistry.calculateCalibratedStepsPerMmX100(curY, expected, it)
        }
        if (newX == null && newY == null) {
            _state.update { it.copy(configBanner = "Enter measured X and/or Y in mm") }
            return
        }
        _state.update {
            it.copy(
                stepsXText = (newX ?: curX).toString(),
                stepsYText = (newY ?: curY).toString(),
                configBanner = "Calculated steps/mm: X=${newX ?: curX}, Y=${newY ?: curY} (tap Push Config)"
            )
        }
    }

    private fun runSelfTest() {
        _state.update { it.copy(isRunningSelfTest = true) }
        viewModelScope.launch {
            val report = session.runProtocolSelfTest()
            _state.update { it.copy(isRunningSelfTest = false, selfTestReport = report) }
        }
    }

    private fun updateField(field: ConfigField, value: String) {
        _state.update { s ->
            when (field) {
                ConfigField.BACKLASH_X -> s.copy(backlashXText = value.filter(Char::isDigit))
                ConfigField.BACKLASH_Y -> s.copy(backlashYText = value.filter(Char::isDigit))
                ConfigField.STEPS_X -> s.copy(stepsXText = value.filter(Char::isDigit))
                ConfigField.STEPS_Y -> s.copy(stepsYText = value.filter(Char::isDigit))
                ConfigField.STEPS_Z -> s.copy(stepsZText = value.filter(Char::isDigit))
                ConfigField.MAX_TRAVEL_X -> s.copy(maxTravelXText = value.filter(Char::isDigit))
                ConfigField.MAX_TRAVEL_Y -> s.copy(maxTravelYText = value.filter(Char::isDigit))
                ConfigField.Z_UP -> s.copy(zUpText = value.filterSignedInt())
                ConfigField.Z_DOWN -> s.copy(zDownText = value.filterSignedInt())
                ConfigField.Z_MIN -> s.copy(zMinText = value.filterSignedInt())
                ConfigField.Z_MAX -> s.copy(zMaxText = value.filterSignedInt())
                ConfigField.DRAW_DELAY -> s.copy(drawDelayText = value.filter(Char::isDigit))
                ConfigField.RAPID_DELAY -> s.copy(rapidDelayText = value.filter(Char::isDigit))
                ConfigField.Z_DELAY -> s.copy(zDelayText = value.filter(Char::isDigit))
                ConfigField.PEN_SETTLE -> s.copy(penSettleText = value.filter(Char::isDigit))
                ConfigField.COIL_TIMEOUT -> s.copy(coilTimeoutText = value.filter(Char::isDigit))
                ConfigField.EXPECTED_MM -> s.copy(expectedMmText = value.filterDecimal())
                ConfigField.MEASURED_X_MM -> s.copy(measuredXMmText = value.filterDecimal())
                ConfigField.MEASURED_Y_MM -> s.copy(measuredYMmText = value.filterDecimal())
            }
        }
    }

    private fun DiagnosticsState.applyReport(r: ConfigReportPayload): DiagnosticsState {
        val c = r.config
        return copy(
            protocolVersion = r.protocolVersion,
            ringBufferCapacity = r.ringBufferCapacity,
            featureFlags = r.featureFlags,
            fwVersionHex = "0x${r.fwVersion.toString(16).uppercase()}",
            bootIdHex = "0x${r.bootId.toString(16).uppercase()}",
            axisInvertMask = c.axisInvertMask,
            backlashMode = c.backlashMode,
            backlashXText = c.backlashStepsX.toString(),
            backlashYText = c.backlashStepsY.toString(),
            stepsXText = c.stepsPerMmXX100.toString(),
            stepsYText = c.stepsPerMmYX100.toString(),
            stepsZText = c.stepsPerMmZX100.toString(),
            maxTravelXText = c.maxTravelX.toString(),
            maxTravelYText = c.maxTravelY.toString(),
            zUpText = c.zUpPos.toString(),
            zDownText = c.zDownPos.toString(),
            zMinText = c.zMinPos.toString(),
            zMaxText = c.zMaxPos.toString(),
            drawDelayText = c.defaultDrawDelayUs.toString(),
            rapidDelayText = c.defaultRapidDelayUs.toString(),
            zDelayText = c.defaultZDelayUs.toString(),
            penSettleText = c.penSettleMs.toString(),
            coilTimeoutText = c.coilIdleTimeoutMs.toString()
        )
    }

    private fun String.filterSignedInt(): String = filterIndexed { idx, ch ->
        ch.isDigit() || (idx == 0 && ch == '-')
    }

    private fun String.filterDecimal(): String = filter { it.isDigit() || it == '.' }
}