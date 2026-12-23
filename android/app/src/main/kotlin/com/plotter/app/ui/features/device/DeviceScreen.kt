package com.plotter.app.ui.features.device

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.plotter.app.ui.components.BrassPrimaryButton
import com.plotter.app.ui.components.DebossedWell
import com.plotter.app.ui.components.GlassOutlinedButton
import com.plotter.app.ui.components.PanelCard
import com.plotter.app.ui.components.StatusPill
import com.plotter.app.ui.theme.AtelierTheme
import com.plotter.transport.ConnectionStatus
import com.plotter.transport.TransportModuleInfo
import org.koin.androidx.compose.koinViewModel

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DeviceRouteScreen(
    onOpenWifi: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: DeviceViewModel = koinViewModel()
) {
    val c = AtelierTheme.colors
    val state by viewModel.state.collectAsStateWithLifecycle()
    val connected = state.connectionStatus == ConnectionStatus.Connected

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "auto") {
            PanelCard(
                title = "Plotter Connection",
                trailing = {
                    StatusPill(
                        label = if (state.wifiDirectBound) "Wi-Fi Bound" else "Default Net",
                        containerColor = if (state.wifiDirectBound) c.accentPrimary.copy(alpha = 0.18f) else c.wellFill,
                        contentColor = if (state.wifiDirectBound) c.accentPrimary else c.inkSecondary
                    )
                }
            ) {
                Text(
                    if (connected) "Connected (${state.host}:${state.portText}) · ${if (state.isPaired) "TOFU Paired" else "Open"}"
                    else "Tap Auto Connect to pair automatically via TOFU (saved IP -> mDNS -> 192.168.4.1).",
                    style = MaterialTheme.typography.bodySmall,
                    color = c.inkSecondary
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (connected) {
                        GlassOutlinedButton("Disconnect", viewModel::disconnect, modifier = Modifier.weight(1f))
                    } else {
                        BrassPrimaryButton(if (state.isAutoConnecting) "Connecting..." else "Auto Connect", viewModel::autoConnect, enabled = !state.isAutoConnecting, modifier = Modifier.weight(1f))
                    }
                    GlassOutlinedButton("Reset Pairing", viewModel::resetPairing, enabled = connected, modifier = Modifier.weight(1f))
                }
                GlassOutlinedButton("Configure ESP32 Router Wi-Fi", onOpenWifi, modifier = Modifier.fillMaxWidth())
                state.banner?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = c.brass) }
            }
        }
        if (state.developerMode) {
            item(key = "dev_endpoint") {
                PanelCard(title = "Developer: Manual Endpoint & QR") {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(state.host == TransportModuleInfo.DEFAULT_SOFTAP_HOST, viewModel::fillSoftAp, { Text("ESP32 SoftAP") })
                        FilterChip(state.host == "192.168.137.1", viewModel::fillHotspotSim, { Text("Sim Hotspot") })
                        FilterChip(state.host == TransportModuleInfo.DEFAULT_EMULATOR_HOST, viewModel::fillEmulator, { Text("Emulator") })
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(state.host, viewModel::setHost, label = { Text("Host / IP") }, singleLine = true, modifier = Modifier.weight(2f))
                        OutlinedTextField(state.portText, viewModel::setPort, label = { Text("Port") }, singleLine = true, modifier = Modifier.weight(1f))
                    }
                    OutlinedTextField(state.secretHex, viewModel::setSecret, label = { Text("Override Secret (32-hex)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        BrassPrimaryButton("Connect", viewModel::connect, modifier = Modifier.weight(1f))
                        GlassOutlinedButton("Probe", viewModel::probeInfo, modifier = Modifier.weight(1f))
                    }
                    GlassOutlinedButton("Scan Legacy Pairing QR (PLT1)", viewModel::openQr, modifier = Modifier.fillMaxWidth())
                    GlassOutlinedButton(if (state.isScanning) "Stop mDNS Scan" else "Scan Local Wi-Fi", viewModel::toggleScan, modifier = Modifier.fillMaxWidth())
                    for (dev in state.discovered) {
                        GlassOutlinedButton("${dev.serviceName} (${dev.host}:${dev.port})", { viewModel.selectDiscovered(dev) }, modifier = Modifier.fillMaxWidth())
                    }
                    state.deviceInfo?.let { info ->
                        DebossedWell(cornerRadius = 12.dp, contentPadding = PaddingValues(10.dp)) {
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text("name=${info.name} v=${info.protocolVersion} paired=${info.paired}", style = MaterialTheme.typography.labelSmall.merge(AtelierTheme.monoTabular), color = c.inkPrimary)
                                Text("boot=0x${info.bootId.toString(16)} heap=${info.freeHeap}B fs=${info.fsFreeBytes}B", style = MaterialTheme.typography.labelSmall.merge(AtelierTheme.monoTabular), color = c.inkSecondary)
                            }
                        }
                    }
                }
            }
        }
    }
    if (state.showQrScanner) QrScannerDialog(onQrScanned = viewModel::applyQr, onDismiss = viewModel::closeQr)
}