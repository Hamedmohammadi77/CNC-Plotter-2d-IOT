package com.plotter.app.ui.features.wifi

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.plotter.protocol.WifiConfigPayload
import com.plotter.protocol.WifiFlags
import com.plotter.protocol.WifiMode
import com.plotter.transport.PlotterSessionManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@Immutable
data class WifiSetupState(
    val mode: WifiMode = WifiMode.AUTO_FALLBACK,
    val ssid: String = "",
    val password: String = "",
    val persistNvs: Boolean = true,
    val reconnectNow: Boolean = true,
    val ssidError: String? = null,
    val passwordError: String? = null,
    val status: String? = null
)

class WifiSetupViewModel(
    private val session: PlotterSessionManager
) : ViewModel() {
    private val _state = MutableStateFlow(WifiSetupState())
    val state: StateFlow<WifiSetupState> = _state.asStateFlow()

    fun setMode(mode: WifiMode) = _state.update { it.copy(mode = mode) }
    fun setSsid(v: String) = _state.update { it.copy(ssid = v, ssidError = validateSsid(v)) }
    fun setPassword(v: String) = _state.update { it.copy(password = v, passwordError = validatePassword(v)) }
    fun setPersistNvs(v: Boolean) = _state.update { it.copy(persistNvs = v) }
    fun setReconnectNow(v: Boolean) = _state.update { it.copy(reconnectNow = v) }

    fun send() {
        val s = _state.value
        val trimmedSsid = s.ssid.trim()
        val ssidErr = validateSsid(trimmedSsid)
        val pwErr = validatePassword(s.password)
        if (ssidErr != null || pwErr != null) {
            _state.update { it.copy(ssidError = ssidErr, passwordError = pwErr, status = "Fix validation errors") }
            return
        }
        val flags = (if (s.persistNvs) WifiFlags.PERSIST_NVS else 0) or (if (s.reconnectNow) WifiFlags.RECONNECT_NOW else 0)
        val payload = WifiConfigPayload(s.mode, flags, trimmedSsid, s.password)
        _state.update { it.copy(status = "Sending MSG_WIFI_CONFIG...") }
        viewModelScope.launch {
            val ack = session.sendWifiConfig(payload)
            _state.update { it.copy(status = ack?.let { a -> "ACK: ${a.errorCode.name} (${a.state.name})" } ?: "No ACK (connect in IDLE)") }
        }
    }

    companion object {
        fun validateSsid(value: String): String? =
            if (value.toByteArray(Charsets.UTF_8).size >= WifiConfigPayload.SSID_FIELD_BYTES) {
                "Max ${WifiConfigPayload.SSID_FIELD_BYTES - 1} UTF-8 bytes"
            } else {
                null
            }

        fun validatePassword(value: String): String? =
            if (value.toByteArray(Charsets.UTF_8).size >= WifiConfigPayload.PASSWORD_FIELD_BYTES) {
                "Max ${WifiConfigPayload.PASSWORD_FIELD_BYTES - 1} UTF-8 bytes"
            } else {
                null
            }
    }
}