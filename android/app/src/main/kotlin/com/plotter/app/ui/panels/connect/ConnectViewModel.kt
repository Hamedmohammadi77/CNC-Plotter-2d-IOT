package com.plotter.app.ui.panels.connect

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.plotter.protocol.PairingQrParser
import com.plotter.protocol.WifiConfigPayload
import com.plotter.protocol.WifiFlags
import com.plotter.transport.ConnectionPreferencesStore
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

class DataStoreConnectionPrefs(
    private val store: ConnectionPreferencesStore
) : ConnectionPrefsSource {
    override val configFlow: Flow<SavedConnectionConfig> = store.configFlow
    override suspend fun save(config: SavedConnectionConfig) = store.save(config)
}

class ConnectViewModel(
    private val session: PlotterSessionManager,
    private val prefs: ConnectionPrefsSource,
    private val wifiBinder: WifiSocketFactoryProvider,
    private val discovery: PlotterDiscovery
) : ViewModel() {
    private val _state = MutableStateFlow(
        ConnectState(simPairingQr = session.simulatorTransport.machine.settings.pairingQrPayload())
    )
    val state: StateFlow<ConnectState> = _state.asStateFlow()

    private var mdnsJob: Job? = null

    init {
        viewModelScope.launch {
            val saved = prefs.configFlow.first()
            _state.update {
                it.copy(
                    useSimulator = saved.useSimulator,
                    host = saved.host,
                    portText = saved.port.toString(),
                    secretHex = saved.secretHex.orEmpty()
                )
            }
        }
        viewModelScope.launch {
            session.state.collect { s ->
                _state.update {
                    it.copy(
                        connectionStatus = s.connectionStatus,
                        deviceInfo = s.lastDeviceInfo ?: it.deviceInfo,
                        configReport = s.configReport,
                        statusBanner = s.lastErrorMessage ?: it.statusBanner
                    )
                }
            }
        }
        viewModelScope.launch {
            session.simulatorTransport.speed.collect { sp ->
                _state.update { it.copy(simSpeed = sp) }
            }
        }
        viewModelScope.launch {
            session.simulatorTransport.profile.collect { prof ->
                _state.update {
                    it.copy(
                        simProfile = prof,
                        simPairingQr = session.simulatorTransport.machine.settings.pairingQrPayload()
                    )
                }
            }
        }
        viewModelScope.launch {
            wifiBinder.observeWifiBinding().collect { bound ->
                _state.update { it.copy(wifiDirectBound = bound) }
            }
        }
    }

    fun onAction(action: ConnectAction) {
        when (action) {
            is ConnectAction.SetUseSimulator -> {
                _state.update { it.copy(useSimulator = action.enabled, statusBanner = null) }
                persistCurrentConfig()
            }
            is ConnectAction.SetHost -> _state.update { it.copy(host = action.value) }
            is ConnectAction.SetPort -> _state.update { it.copy(portText = action.value.filter(Char::isDigit)) }
            is ConnectAction.SetSecretHex -> _state.update { it.copy(secretHex = action.value.trim()) }
            ConnectAction.FillSoftApDefaults -> _state.update {
                it.copy(
                    useSimulator = false,
                    host = TransportModuleInfo.DEFAULT_SOFTAP_HOST,
                    portText = TransportModuleInfo.DEFAULT_PORT.toString()
                )
            }
            is ConnectAction.SelectDiscovered -> _state.update {
                it.copy(
                    useSimulator = false,
                    host = action.device.host,
                    portText = action.device.port.toString(),
                    statusBanner = "Selected ${action.device.serviceName}"
                )
            }
            ConnectAction.ToggleMdnsScan -> toggleMdns()
            ConnectAction.Connect -> {
                val target = buildTarget()
                persistCurrentConfig()
                _state.update { it.copy(statusBanner = null) }
                session.connect(target)
            }
            ConnectAction.Disconnect -> session.disconnect()
            ConnectAction.ProbeHttpInfo -> probeInfo()
            ConnectAction.OpenQrScanner -> _state.update { it.copy(showQrScanner = true) }
            ConnectAction.CloseQrScanner -> _state.update { it.copy(showQrScanner = false) }
            is ConnectAction.OnQrScanned -> applyQrPayload(action.rawPayload)
            is ConnectAction.SetSimSpeed -> session.simulatorTransport.setSpeed(action.speed)
            is ConnectAction.SetSimProfile -> viewModelScope.launch {
                session.simulatorTransport.setProfile(action.profile)
            }
            ConnectAction.FillSimSecret -> _state.update {
                it.copy(secretHex = session.simulatorTransport.machine.settings.secretHex)
            }
            is ConnectAction.SetSimForceBusy -> {
                _state.update { it.copy(simForceBusy = action.enabled) }
                viewModelScope.launch { session.simulatorTransport.setForceClientBusy(action.enabled) }
            }
            ConnectAction.InjectSimDisconnect -> viewModelScope.launch {
                session.simulatorTransport.injectDisconnect()
            }
            ConnectAction.InjectSimBrownout -> viewModelScope.launch {
                session.simulatorTransport.injectBrownout()
            }
            ConnectAction.InjectSimCorruptCrc -> viewModelScope.launch {
                session.simulatorTransport.corruptNextUpstreamCrc()
                _state.update { it.copy(statusBanner = "Next upstream frame CRC armed for fault") }
            }
            ConnectAction.ClearVirtualPaper -> viewModelScope.launch {
                session.simulatorTransport.clearVirtualPaper()
                _state.update { it.copy(statusBanner = "Virtual paper cleared") }
            }
            is ConnectAction.SetWifiMode -> _state.update { it.copy(wifiMode = action.mode) }
            is ConnectAction.SetWifiSsid -> _state.update { it.copy(wifiSsid = action.value) }
            is ConnectAction.SetWifiPassword -> _state.update { it.copy(wifiPassword = action.value) }
            is ConnectAction.SetWifiPersistNvs -> _state.update { it.copy(wifiPersistNvs = action.enabled) }
            is ConnectAction.SetWifiReconnectNow -> _state.update { it.copy(wifiReconnectNow = action.enabled) }
            ConnectAction.SendWifiConfig -> sendWifiProvisioning()
        }
    }

    private fun buildTarget(): PlotterTarget {
        val s = _state.value
        val secret = s.secretHex.trim().ifBlank { null }
        return if (s.useSimulator) {
            PlotterTarget.Simulator(secretHex = secret)
        } else {
            val port = s.portText.toIntOrNull()?.coerceIn(1, 65535) ?: TransportModuleInfo.DEFAULT_PORT
            PlotterTarget.RealDevice(
                host = s.host.trim().ifBlank { TransportModuleInfo.DEFAULT_SOFTAP_HOST },
                port = port,
                secretHex = secret
            )
        }
    }

    private fun persistCurrentConfig() {
        val s = _state.value
        val port = s.portText.toIntOrNull()?.coerceIn(1, 65535) ?: TransportModuleInfo.DEFAULT_PORT
        viewModelScope.launch {
            prefs.save(
                SavedConnectionConfig(
                    useSimulator = s.useSimulator,
                    host = s.host.trim().ifBlank { TransportModuleInfo.DEFAULT_SOFTAP_HOST },
                    port = port,
                    secretHex = s.secretHex.trim().ifBlank { null }
                )
            )
        }
    }

    private fun toggleMdns() {
        if (mdnsJob?.isActive == true) {
            mdnsJob?.cancel()
            mdnsJob = null
            _state.update { it.copy(isScanningMdns = false) }
            return
        }
        _state.update { it.copy(isScanningMdns = true, discoveredDevices = emptyList()) }
        mdnsJob = viewModelScope.launch {
            try {
                discovery.discover().collect { list ->
                    _state.update { it.copy(discoveredDevices = list) }
                }
            } finally {
                _state.update { it.copy(isScanningMdns = false) }
            }
        }
    }

    private fun probeInfo() {
        val target = buildTarget()
        _state.update { it.copy(probeStatus = "Probing /api/info...") }
        viewModelScope.launch {
            when (val res = session.probeDeviceInfo(target)) {
                is HttpResult.Success -> _state.update {
                    it.copy(
                        deviceInfo = res.data,
                        probeStatus = "HTTP 200 OK (${res.data.name}, boot=0x${res.data.bootId.toString(16)})"
                    )
                }
                is HttpResult.Failure -> _state.update {
                    it.copy(probeStatus = "HTTP ${res.statusCode ?: "-"}: ${res.message}")
                }
            }
        }
    }

    private fun applyQrPayload(raw: String) {
        val parsed = PairingQrParser.parse(raw)
        if (parsed == null) {
            _state.update { it.copy(showQrScanner = false, statusBanner = "Invalid QR (expected PLT1|host|port|32HEX)") }
            return
        }
        _state.update {
            it.copy(
                showQrScanner = false,
                useSimulator = false,
                host = parsed.host,
                portText = parsed.port.toString(),
                secretHex = parsed.secretHex,
                statusBanner = "Paired from QR: ${parsed.host}:${parsed.port}"
            )
        }
        persistCurrentConfig()
    }

    private fun sendWifiProvisioning() {
        val s = _state.value
        var flags = 0
        if (s.wifiPersistNvs) flags = flags or WifiFlags.PERSIST_NVS
        if (s.wifiReconnectNow) flags = flags or WifiFlags.RECONNECT_NOW
        val payload = WifiConfigPayload(
            wifiMode = s.wifiMode,
            flags = flags,
            ssid = s.wifiSsid.trim(),
            password = s.wifiPassword
        )
        _state.update { it.copy(wifiCommandStatus = "Sending MSG_WIFI_CONFIG...") }
        viewModelScope.launch {
            val ack = session.sendWifiConfig(payload)
            _state.update {
                it.copy(
                    wifiCommandStatus = ack?.let { a -> "ACK: ${a.errorCode.name} (${a.state.name})" }
                        ?: "No ACK (connect in IDLE first)"
                )
            }
        }
    }
}