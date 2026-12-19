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
        item(key = "endpoint") {
            PanelCard(
                title = "Endpoint Presets",
                trailing = {
                    StatusPill(
                        label = if (state.wifiDirectBound) "Wi-Fi Bound" else "Default Net",
                        containerColor = if (state.wifiDirectBound) c.accentPrimary.copy(alpha = 0.18f) else c.wellFill,
                        contentColor = if (state.wifiDirectBound) c.accentPrimary else c.inkSecondary
                    )
                }
            ) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(
                        selected = state.host == TransportModuleInfo.DEFAULT_SOFTAP_HOST,
                        onClick = viewModel::fillSoftAp,
                        label = { Text("ESP32 SoftAP") }
                    )
                    FilterChip(
                        selected = state.host == "192.168.137.1",
                        onClick = viewModel::fillHotspotSim,
                        label = { Text("Sim Hotspot") }
                    )
                    FilterChip(
                        selected = state.host == TransportModuleInfo.DEFAULT_EMULATOR_HOST,
                        onClick = viewModel::fillEmulator,
                        label = { Text("Emulator") }
                    )
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = state.host, onValueChange = viewModel::setHost, label = { Text("Host / IP") }, singleLine = true, modifier = Modifier.weight(2f))
                    OutlinedTextField(value = state.portText, onValueChange = viewModel::setPort, label = { Text("Port") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                OutlinedTextField(
                    value = state.secretHex,
                    onValueChange = viewModel::setSecret,
                    label = { Text("Pairing Secret (32-hex, optional for CORE)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (connected) {
                        GlassOutlinedButton(label = "Disconnect", onClick = viewModel::disconnect, modifier = Modifier.weight(1f))
                    } else {
                        BrassPrimaryButton(label = "Connect", onClick = viewModel::connect, modifier = Modifier.weight(1f))
                    }
                    GlassOutlinedButton(label = "Probe", onClick = viewModel::probeInfo, modifier = Modifier.weight(1f))
                }
                GlassOutlinedButton(label = "Scan Pairing QR (PLT1)", onClick = viewModel::openQr, modifier = Modifier.fillMaxWidth())
                state.banner?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = c.brass) }
            }
        }
        item(key = "mdns") {
            PanelCard(title = "Nearby Devices (_plotter._tcp)") {
                GlassOutlinedButton(
                    label = if (state.isScanning) "Stop Scan" else "Scan Local Wi-Fi",
                    onClick = viewModel::toggleScan,
                    modifier = Modifier.fillMaxWidth()
                )
                for (dev in state.discovered) {
                    GlassOutlinedButton(
                        label = "${dev.serviceName} (${dev.host}:${dev.port})",
                        onClick = { viewModel.selectDiscovered(dev) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                state.deviceInfo?.let { info ->
                    DebossedWell(cornerRadius = 12.dp, contentPadding = PaddingValues(10.dp)) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                "name=${info.name}  ip=${info.ip}  auth=${info.authRequired}",
                                style = MaterialTheme.typography.labelSmall.merge(AtelierTheme.monoTabular),
                                color = c.inkPrimary
                            )
                            Text(
                                "boot=0x${info.bootId.toString(16)}  heap=${info.freeHeap}B  fs=${info.fsFreeBytes}B",
                                style = MaterialTheme.typography.labelSmall.merge(AtelierTheme.monoTabular),
                                color = c.inkSecondary
                            )
                        }
                    }
                }
                GlassOutlinedButton(label = "Configure ESP32 Router Wi-Fi", onClick = onOpenWifi, modifier = Modifier.fillMaxWidth())
            }
        }
    }

    if (state.showQrScanner) {
        QrScannerDialog(onQrScanned = viewModel::applyQr, onDismiss = viewModel::closeQr)
    }
}