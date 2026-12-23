package com.plotter.app.ui.navigation

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.plotter.app.ui.theme.DeveloperPreferences
import com.plotter.app.ui.theme.ThemeMode
import com.plotter.app.ui.theme.ThemePreferences
import com.plotter.protocol.ErrorCode
import com.plotter.protocol.SystemAction
import com.plotter.protocol.SystemState
import com.plotter.transport.ConnectionStatus
import com.plotter.transport.PlotterSessionManager
import com.plotter.transport.StreamPhase
import com.plotter.transport.WifiSocketFactoryProvider
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@Immutable
data class ShellState(
    val hostLabel: String = "192.168.4.1",
    val connectionStatus: ConnectionStatus = ConnectionStatus.Disconnected,
    val systemState: SystemState = SystemState.IDLE,
    val errorCode: ErrorCode = ErrorCode.NONE,
    val bootIdHex: String = "-",
    val pingRttMs: Long? = null,
    val canRecoverJob: Boolean = false
)

class ShellViewModel(
    private val session: PlotterSessionManager,
    private val themePreferences: ThemePreferences,
    private val developerPreferences: DeveloperPreferences,
    wifiBinder: WifiSocketFactoryProvider
) : ViewModel() {
    init {
        viewModelScope.launch { wifiBinder.observeWifiBinding().collect {} }
        viewModelScope.launch {
            developerPreferences.rawUnmaskedHexFlow.collect { unmasked ->
                session.frameTap.redactSecrets = !unmasked
            }
        }
    }

    val state: StateFlow<ShellState> = session.state
        .map { s ->
            ShellState(
                hostLabel = "${s.target.host}:${s.target.port}",
                connectionStatus = s.connectionStatus,
                systemState = s.telemetry?.state ?: SystemState.IDLE,
                errorCode = s.telemetry?.errorCode ?: ErrorCode.NONE,
                bootIdHex = s.configReport?.bootId?.let { "0x${it.toString(16).uppercase()}" } ?: "-",
                pingRttMs = s.pingRttMs,
                canRecoverJob = s.canRecoverInterruptedJob
            )
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ShellState())

    val streamPhase: StateFlow<StreamPhase> = session.streamState
    val themeMode: StateFlow<ThemeMode> = themePreferences.themeModeFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ThemeMode.SYSTEM)
    val developerMode: StateFlow<Boolean> = developerPreferences.developerModeFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    fun setThemeMode(mode: ThemeMode) { viewModelScope.launch { themePreferences.setThemeMode(mode) } }
    fun setDeveloperMode(enabled: Boolean) { viewModelScope.launch { developerPreferences.setDeveloperMode(enabled) } }
    fun emergencyStop() { viewModelScope.launch { session.emergencyStop() } }
    fun clearError() { viewModelScope.launch { session.sendSystem(SystemAction.CLEAR_ERROR) } }
    fun recoverJob() { session.recoverInterruptedStream() }
}