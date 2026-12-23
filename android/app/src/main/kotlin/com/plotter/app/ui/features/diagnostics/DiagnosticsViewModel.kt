package com.plotter.app.ui.features.diagnostics

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.plotter.app.ui.theme.DeveloperPreferences
import com.plotter.protocol.DebugTelemPayload
import com.plotter.protocol.MsgType
import com.plotter.transport.ConnectionStatus
import com.plotter.transport.PlotterSessionManager
import com.plotter.transport.ProtocolSelfTestReport
import com.plotter.transport.WireFrameEntry
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@Immutable
data class DiagnosticsState(
    val connected: Boolean = false,
    val hideNoise: Boolean = true,
    val debugStreamOn: Boolean = false,
    val showRawUnmasked: Boolean = false,
    val debugTelem: DebugTelemPayload? = null,
    val debugHistory: List<DebugTelemPayload> = emptyList(),
    val entries: List<WireFrameEntry> = emptyList(),
    val isTesting: Boolean = false,
    val report: ProtocolSelfTestReport? = null,
    val banner: String? = null
)

class DiagnosticsViewModel(
    private val session: PlotterSessionManager,
    private val developerPreferences: DeveloperPreferences
) : ViewModel() {
    private val _state = MutableStateFlow(DiagnosticsState())
    val state: StateFlow<DiagnosticsState> = _state.asStateFlow()
    private var raw: List<WireFrameEntry> = emptyList()

    init {
        viewModelScope.launch {
            session.state.collect { s ->
                _state.update {
                    it.copy(
                        connected = s.connectionStatus == ConnectionStatus.Connected,
                        debugStreamOn = s.debugTelemetryEnabled,
                        debugTelem = s.debugTelemetry,
                        debugHistory = s.debugHistory
                    )
                }
            }
        }
        viewModelScope.launch {
            developerPreferences.rawUnmaskedHexFlow.collect { unmasked ->
                _state.update { it.copy(showRawUnmasked = unmasked) }
            }
        }
        viewModelScope.launch {
            session.wireLog.collect { raw = it; refreshEntries() }
        }
    }

    fun toggleHideNoise() { _state.update { it.copy(hideNoise = !it.hideNoise) }; refreshEntries() }
    fun toggleRawUnmasked() { viewModelScope.launch { developerPreferences.setRawUnmaskedHex(!_state.value.showRawUnmasked) } }
    fun toggleDebugStream() {
        val next = !_state.value.debugStreamOn
        viewModelScope.launch {
            session.setDebugTelemetry(next)
            _state.update { it.copy(debugStreamOn = next, banner = if (next) "MSG_DEBUG_TELEM ON (5Hz)" else "MSG_DEBUG_TELEM OFF") }
        }
    }
    fun clearLog() = session.frameTap.clear()
    fun ping() { viewModelScope.launch { val rtt = session.pingNow(); _state.update { it.copy(banner = rtt?.let { ms -> "PONG ${ms}ms" } ?: "PING timeout") } } }
    fun runSelfTest() {
        _state.update { it.copy(isTesting = true) }
        viewModelScope.launch { val r = session.runProtocolSelfTest(); _state.update { it.copy(isTesting = false, report = r) } }
    }

    private fun refreshEntries() {
        val hide = _state.value.hideNoise
        val filtered = if (hide) raw.filter { !it.crcValid || (it.msgTypeRaw != MsgType.TELEMETRY.code && it.msgTypeRaw != MsgType.PING.code && it.msgTypeRaw != MsgType.PONG.code) } else raw
        _state.update { it.copy(entries = filtered.asReversed().take(80)) }
    }
}