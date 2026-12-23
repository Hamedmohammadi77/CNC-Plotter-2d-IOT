package com.plotter.app.ui.features.device

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.plotter.app.ui.theme.DeveloperPreferences
import com.plotter.protocol.DeviceInfoDto
import com.plotter.protocol.ErrorCode
import com.plotter.protocol.PairingQrParser
import com.plotter.transport.ConnectionPreferencesStore
import com.plotter.transport.ConnectionStatus
import com.plotter.transport.DiscoveredPlotter
import com.plotter.transport.HttpResult
import com.plotter.transport.PlotterDiscovery
import com.plotter.transport.PlotterSessionManager
import com.plotter.transport.PlotterTarget
import com.plotter.transport.SavedConnectionConfig
import com.plotter.transport.TransportModuleInfo
import com.plotter.transport.WifiSocketFactoryProvider
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

interface ConnectionPrefsSource {
    val configFlow: Flow<SavedConnectionConfig>
    suspend fun save(config: SavedConnectionConfig)
}

class DataStoreConnectionPrefs(private val store: ConnectionPreferencesStore) : ConnectionPrefsSource {
    override val configFlow: Flow<SavedConnectionConfig> = store.configFlow
    override suspend fun save(config: SavedConnectionConfig) = store.save(config)
}

@Immutable
data class DeviceState(
    val host: String = TransportModuleInfo.DEFAULT_SOFTAP_HOST,
    val portText: String = TransportModuleInfo.DEFAULT_PORT.toString(),
    val secretHex: String = "",
    val connectionStatus: ConnectionStatus = ConnectionStatus.Disconnected,
    val isPaired: Boolean = false,
    val wifiDirectBound: Boolean = false,
    val isScanning: Boolean = false,
    val isAutoConnecting: Boolean = false,
    val developerMode: Boolean = false,
    val discovered: List<DiscoveredPlotter> = emptyList(),
    val deviceInfo: DeviceInfoDto? = null,
    val showQrScanner: Boolean = false,
    val banner: String? = null
)

class DeviceViewModel(
    private val session: PlotterSessionManager,
    private val prefs: ConnectionPrefsSource,
    private val wifiBinder: WifiSocketFactoryProvider,
    private val discovery: PlotterDiscovery,
    private val developerPreferences: DeveloperPreferences
) : ViewModel() {
    private val _state = MutableStateFlow(DeviceState())
    val state: StateFlow<DeviceState> = _state.asStateFlow()
    private var scanJob: Job? = null
    private var lastSeenSessionError: String? = null

    init {
        viewModelScope.launch {
            val saved = prefs.configFlow.first()
            _state.update {
                it.copy(
                    host = saved.host,
                    portText = saved.port.toString(),
                    secretHex = saved.secretHex.orEmpty(),
                    banner = saved.keyStoreError ?: it.banner
                )
            }
        }
        viewModelScope.launch {
            developerPreferences.developerModeFlow.collect { dev -> _state.update { it.copy(developerMode = dev) } }
        }
        viewModelScope.launch {
            session.state.collect { s ->
                val err = s.lastErrorMessage?.let(::friendlyNetError)
                val errChanged = err != lastSeenSessionError
                lastSeenSessionError = err
                _state.update {
                    it.copy(
                        connectionStatus = s.connectionStatus,
                        isPaired = s.isPaired,
                        secretHex = if (s.isPaired && !s.target.secretHex.isNullOrBlank()) s.target.secretHex!! else it.secretHex,
                        deviceInfo = s.lastDeviceInfo ?: it.deviceInfo,
                        banner = if (errChanged && err != null) err else it.banner
                    )
                }
            }
        }
        viewModelScope.launch {
            wifiBinder.observeWifiBinding().collect { bound -> _state.update { it.copy(wifiDirectBound = bound) } }
        }
    }

    fun setHost(v: String) = _state.update { it.copy(host = v) }
    fun setPort(v: String) = _state.update { it.copy(portText = v.filter(Char::isDigit)) }
    fun setSecret(v: String) = _state.update { it.copy(secretHex = v.trim()) }
    fun fillSoftAp() = _state.update { it.copy(host = TransportModuleInfo.DEFAULT_SOFTAP_HOST, portText = "8080") }
    fun fillHotspotSim() = _state.update { it.copy(host = "192.168.137.1", portText = "8080") }
    fun fillEmulator() = _state.update { it.copy(host = TransportModuleInfo.DEFAULT_EMULATOR_HOST, portText = "8080") }
    fun openQr() = _state.update { it.copy(showQrScanner = true) }
    fun closeQr() = _state.update { it.copy(showQrScanner = false) }
    fun disconnect() = session.disconnect()

    fun autoConnect() {
        val target = buildTarget()
        _state.update { it.copy(isAutoConnecting = true, banner = "Searching saved IP, mDNS, and SoftAP...") }
        viewModelScope.launch {
            val found = session.autoConnect(target, discovery)
            if (found != null) {
                _state.update { it.copy(host = found.host, portText = found.port.toString(), isAutoConnecting = false, banner = "Connecting to ${found.host}:${found.port}") }
                if (found.secretHex != null || session.state.value.lastDeviceInfo?.authRequired == false) {
                    persist(found)
                }
            } else {
                _state.update { it.copy(isAutoConnecting = false) }
            }
        }
    }

    fun resetPairing() {
        viewModelScope.launch {
            val ack = session.resetPairing()
            if (ack?.errorCode == ErrorCode.NONE) {
                _state.update { it.copy(secretHex = "", isPaired = false, banner = "Pairing reset. Reconnect to TOFU-pair.") }
                session.disconnect()
            } else {
                _state.update { it.copy(banner = "Reset pairing failed: ${ack?.errorCode?.name ?: "not connected"}") }
            }
        }
    }

    fun selectDiscovered(dev: DiscoveredPlotter) {
        _state.update { it.copy(host = dev.host, portText = dev.port.toString(), banner = "Selected ${dev.serviceName}") }
    }

    fun connect() {
        val target = buildTarget()
        persist(target)
        _state.update { it.copy(banner = null) }
        session.connect(target)
    }

    fun probeInfo() {
        val target = buildTarget()
        _state.update { it.copy(banner = "Probing /api/info...") }
        viewModelScope.launch {
            when (val res = session.probeDeviceInfo(target)) {
                is HttpResult.Success -> _state.update { it.copy(deviceInfo = res.data, banner = "200 OK: ${res.data.name} v${res.data.protocolVersion} paired=${res.data.paired}") }
                is HttpResult.Failure -> _state.update { it.copy(banner = "HTTP ${res.statusCode ?: "-"}: ${friendlyNetError(res.message)}") }
            }
        }
    }

    fun toggleScan() {
        if (scanJob?.isActive == true) { scanJob?.cancel(); scanJob = null; _state.update { it.copy(isScanning = false) }; return }
        _state.update { it.copy(isScanning = true, discovered = emptyList()) }
        scanJob = viewModelScope.launch {
            try { discovery.discover().collect { list -> _state.update { it.copy(discovered = list) } } }
            finally { _state.update { it.copy(isScanning = false) } }
        }
    }

    fun applyQr(raw: String) {
        val parsed = PairingQrParser.parse(raw)
        if (parsed == null) { _state.update { it.copy(showQrScanner = false, banner = "Invalid QR (expected PLT1|host|port|32HEX)") }; return }
        val target = PlotterTarget(parsed.host, parsed.port, parsed.secretHex)
        _state.update { it.copy(showQrScanner = false, host = parsed.host, portText = parsed.port.toString(), secretHex = parsed.secretHex, banner = "Loaded ${parsed.host}:${parsed.port}") }
        persist(target)
    }

    private fun buildTarget(): PlotterTarget {
        val s = _state.value
        val port = s.portText.toIntOrNull()?.coerceIn(1, 65535) ?: TransportModuleInfo.DEFAULT_PORT
        return PlotterTarget(s.host.trim().ifBlank { TransportModuleInfo.DEFAULT_SOFTAP_HOST }, port, s.secretHex.trim().ifBlank { null })
    }

    private fun friendlyNetError(raw: String): String =
        if (raw.contains("CLEARTEXT", ignoreCase = true)) {
            "$raw (Release builds allow only known lab hosts; use debug build, cnc-plotter.local, or 192.168.4.1.)"
        } else {
            raw
        }

    private fun persist(t: PlotterTarget) {
        viewModelScope.launch {
            try { prefs.save(SavedConnectionConfig(t.host, t.port, t.secretHex)) }
            catch (e: Exception) { _state.update { it.copy(banner = e.message ?: "Keystore error") } }
        }
    }
}