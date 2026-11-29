package com.plotter.app.ui.panels.connect

import androidx.compose.runtime.Immutable
import com.plotter.protocol.ConfigReportPayload
import com.plotter.protocol.DeviceInfoDto
import com.plotter.protocol.WifiMode
import com.plotter.simulator.FirmwareProfile
import com.plotter.transport.ConnectionStatus
import com.plotter.transport.DiscoveredPlotter
import com.plotter.transport.SimSpeed
import com.plotter.transport.TransportModuleInfo

@Immutable
data class ConnectState(
    val useSimulator: Boolean = true,
    val host: String = TransportModuleInfo.DEFAULT_SOFTAP_HOST,
    val portText: String = TransportModuleInfo.DEFAULT_PORT.toString(),
    val secretHex: String = "",
    val connectionStatus: ConnectionStatus = ConnectionStatus.Disconnected,
    val wifiDirectBound: Boolean = false,
    val discoveredDevices: List<DiscoveredPlotter> = emptyList(),
    val isScanningMdns: Boolean = false,
    val deviceInfo: DeviceInfoDto? = null,
    val configReport: ConfigReportPayload? = null,
    val probeStatus: String? = null,
    val simSpeed: SimSpeed = SimSpeed.REAL_1X,
    val simProfile: FirmwareProfile = FirmwareProfile.CORE,
    val simPairingQr: String = "",
    val simForceBusy: Boolean = false,
    val wifiMode: WifiMode = WifiMode.AUTO_FALLBACK,
    val wifiSsid: String = "",
    val wifiPassword: String = "",
    val wifiPersistNvs: Boolean = true,
    val wifiReconnectNow: Boolean = true,
    val wifiCommandStatus: String? = null,
    val showQrScanner: Boolean = false,
    val statusBanner: String? = null
)

sealed interface ConnectAction {
    data class SetUseSimulator(val enabled: Boolean) : ConnectAction
    data class SetHost(val value: String) : ConnectAction
    data class SetPort(val value: String) : ConnectAction
    data class SetSecretHex(val value: String) : ConnectAction
    data object FillSoftApDefaults : ConnectAction
    data class SelectDiscovered(val device: DiscoveredPlotter) : ConnectAction
    data object ToggleMdnsScan : ConnectAction
    data object Connect : ConnectAction
    data object Disconnect : ConnectAction
    data object ProbeHttpInfo : ConnectAction
    data object OpenQrScanner : ConnectAction
    data object CloseQrScanner : ConnectAction
    data class OnQrScanned(val rawPayload: String) : ConnectAction
    data class SetSimSpeed(val speed: SimSpeed) : ConnectAction
    data class SetSimProfile(val profile: FirmwareProfile) : ConnectAction
    data object FillSimSecret : ConnectAction
    data class SetSimForceBusy(val enabled: Boolean) : ConnectAction
    data object InjectSimDisconnect : ConnectAction
    data object InjectSimBrownout : ConnectAction
    data object InjectSimCorruptCrc : ConnectAction
    data object ClearVirtualPaper : ConnectAction
    data class SetWifiMode(val mode: WifiMode) : ConnectAction
    data class SetWifiSsid(val value: String) : ConnectAction
    data class SetWifiPassword(val value: String) : ConnectAction
    data class SetWifiPersistNvs(val enabled: Boolean) : ConnectAction
    data class SetWifiReconnectNow(val enabled: Boolean) : ConnectAction
    data object SendWifiConfig : ConnectAction
}