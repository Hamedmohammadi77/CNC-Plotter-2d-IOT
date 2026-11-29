package com.plotter.app.ui.panels.connect

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.plotter.app.ui.components.PanelCard
import com.plotter.app.ui.components.StatusPill
import com.plotter.transport.ConnectionStatus

@Composable
fun ConnectionPanel(
    state: ConnectState,
    onAction: (ConnectAction) -> Unit,
    modifier: Modifier = Modifier
) {
    val isConnected = state.connectionStatus == ConnectionStatus.Connected
    PanelCard(
        title = "Device Connection",
        modifier = modifier,
        trailing = {
            StatusPill(
                label = if (state.wifiDirectBound) "Wi-Fi Direct OK" else "No Direct Wi-Fi",
                containerColor = if (state.wifiDirectBound) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.surface,
                contentColor = if (state.wifiDirectBound) MaterialTheme.colorScheme.onSecondary else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = state.useSimulator,
                onClick = { onAction(ConnectAction.SetUseSimulator(true)) },
                label = { Text("Virtual ESP32 Simulator") }
            )
            FilterChip(
                selected = !state.useSimulator,
                onClick = { onAction(ConnectAction.SetUseSimulator(false)) },
                label = { Text("Real ESP32-S3") }
            )
        }

        if (!state.useSimulator) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = state.host,
                    onValueChange = { onAction(ConnectAction.SetHost(it)) },
                    label = { Text("Host / IP") },
                    singleLine = true,
                    modifier = Modifier.weight(2f)
                )
                OutlinedTextField(
                    value = state.portText,
                    onValueChange = { onAction(ConnectAction.SetPort(it)) },
                    label = { Text("Port") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = { onAction(ConnectAction.FillSoftApDefaults) },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("SoftAP 192.168.4.1")
                }
                OutlinedButton(
                    onClick = { onAction(ConnectAction.OpenQrScanner) },
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.QrCodeScanner, contentDescription = "Scan pairing QR")
                    Text(" Scan QR")
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("mDNS (_plotter._tcp)", style = MaterialTheme.typography.labelMedium)
                OutlinedButton(onClick = { onAction(ConnectAction.ToggleMdnsScan) }) {
                    Icon(Icons.Default.Refresh, contentDescription = "Toggle mDNS scan")
                    Text(if (state.isScanningMdns) " Stop Scan" else " Scan LAN")
                }
            }

            if (state.discoveredDevices.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (dev in state.discoveredDevices) {
                        OutlinedButton(
                            onClick = { onAction(ConnectAction.SelectDiscovered(dev)) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("${dev.serviceName} (${dev.host}:${dev.port})")
                        }
                    }
                }
            }
        }

        OutlinedTextField(
            value = state.secretHex,
            onValueChange = { onAction(ConnectAction.SetSecretHex(it)) },
            label = { Text("Pairing Secret (32-hex, FULL profile)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (isConnected) {
                OutlinedButton(
                    onClick = { onAction(ConnectAction.Disconnect) },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Disconnect")
                }
            } else {
                Button(
                    onClick = { onAction(ConnectAction.Connect) },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Connect")
                }
            }
            OutlinedButton(
                onClick = { onAction(ConnectAction.ProbeHttpInfo) },
                modifier = Modifier.weight(1f)
            ) {
                Text("Probe /api/info")
            }
        }

        state.statusBanner?.let { msg ->
            Text(
                text = msg,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.tertiary
            )
        }

        state.probeStatus?.let { probe ->
            Text(
                text = probe,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary
            )
        }

        state.deviceInfo?.let { info ->
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = MaterialTheme.shapes.small,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text("Device Info (/api/info)", style = MaterialTheme.typography.labelMedium)
                    Text(
                        text = "name=${info.name}  ip=${info.ip}  fw=0x${info.fwVersion.toString(16)}",
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace
                    )
                    Text(
                        text = "boot=0x${info.bootId.toString(16)}  auth=${info.authRequired}  heap=${info.freeHeap}B  fs=${info.fsFreeBytes}B",
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }
        }
    }
}