package com.plotter.app.ui.features.device

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.plotter.app.ui.components.PanelCard
import com.plotter.app.ui.components.StatusPill
import com.plotter.transport.ConnectionStatus
import org.koin.androidx.compose.koinViewModel

@Composable
fun DeviceRouteScreen(
    onOpenWifi: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: DeviceViewModel = koinViewModel()
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val connected = state.connectionStatus == ConnectionStatus.Connected

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "endpoint") {
            PanelCard(
                title = "Endpoint (ESP32 or Windows Sim)",
                trailing = {
                    StatusPill(
                        label = if (state.wifiDirectBound) "Wi-Fi Bound" else "Default Net",
                        containerColor = if (state.wifiDirectBound) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.surface,
                        contentColor = if (state.wifiDirectBound) MaterialTheme.colorScheme.onSecondary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            ) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = state.host, onValueChange = viewModel::setHost, label = { Text("Host / IP") }, singleLine = true, modifier = Modifier.weight(2f))
                    OutlinedTextField(value = state.portText, onValueChange = viewModel::setPort, label = { Text("Port") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = viewModel::fillSoftAp, modifier = Modifier.weight(1f)) { Text("SoftAP") }
                    OutlinedButton(onClick = viewModel::fillEmulator, modifier = Modifier.weight(1f)) { Text("Sim 10.0.2.2") }
                    OutlinedButton(onClick = viewModel::openQr, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Default.QrCodeScanner, contentDescription = "Scan QR")
                        Text(" QR")
                    }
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
                        OutlinedButton(onClick = viewModel::disconnect, modifier = Modifier.weight(1f)) { Text("Disconnect") }
                    } else {
                        Button(onClick = viewModel::connect, modifier = Modifier.weight(1f)) { Text("Connect") }
                    }
                    OutlinedButton(onClick = viewModel::probeInfo, modifier = Modifier.weight(1f)) { Text("Probe /api/info") }
                }
                state.banner?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary) }
            }
        }
        item(key = "mdns") {
            PanelCard(title = "Nearby Devices (_plotter._tcp)") {
                OutlinedButton(onClick = viewModel::toggleScan, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Default.Refresh, contentDescription = "Scan LAN")
                    Text(if (state.isScanning) " Stop Scan" else " Scan Local Wi-Fi")
                }
                for (dev in state.discovered) {
                    OutlinedButton(onClick = { viewModel.selectDiscovered(dev) }, modifier = Modifier.fillMaxWidth()) {
                        Text("${dev.serviceName} (${dev.host}:${dev.port})")
                    }
                }
                state.deviceInfo?.let { info ->
                    Surface(color = MaterialTheme.colorScheme.surface, shape = MaterialTheme.shapes.small, modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Text("name=${info.name} ip=${info.ip} auth=${info.authRequired}", style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace)
                            Text("boot=0x${info.bootId.toString(16)} heap=${info.freeHeap}B fs=${info.fsFreeBytes}B", style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace)
                        }
                    }
                }
                OutlinedButton(onClick = onOpenWifi, modifier = Modifier.fillMaxWidth()) { Text("Configure ESP32 Router Wi-Fi") }
            }
        }
    }

    if (state.showQrScanner) {
        QrScannerDialog(onQrScanned = viewModel::applyQr, onDismiss = viewModel::closeQr)
    }
}