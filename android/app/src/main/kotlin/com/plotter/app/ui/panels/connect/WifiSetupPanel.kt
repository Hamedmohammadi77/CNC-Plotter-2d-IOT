package com.plotter.app.ui.panels.connect

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.plotter.app.ui.components.PanelCard
import com.plotter.protocol.WifiMode

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WifiSetupPanel(
    state: ConnectState,
    onAction: (ConnectAction) -> Unit,
    modifier: Modifier = Modifier
) {
    PanelCard(title = "ESP32 Wi-Fi Provisioning (MSG_WIFI_CONFIG)", modifier = modifier) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            for (mode in WifiMode.entries) {
                FilterChip(
                    selected = state.wifiMode == mode,
                    onClick = { onAction(ConnectAction.SetWifiMode(mode)) },
                    label = { Text(mode.name) }
                )
            }
        }

        OutlinedTextField(
            value = state.wifiSsid,
            onValueChange = { onAction(ConnectAction.SetWifiSsid(it)) },
            label = { Text("Router SSID") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = state.wifiPassword,
            onValueChange = { onAction(ConnectAction.SetWifiPassword(it)) },
            label = { Text("Router Password") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Persist to NVS", style = MaterialTheme.typography.bodyMedium)
            Switch(
                checked = state.wifiPersistNvs,
                onCheckedChange = { onAction(ConnectAction.SetWifiPersistNvs(it)) }
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Reconnect Now (400ms delay)", style = MaterialTheme.typography.bodyMedium)
            Switch(
                checked = state.wifiReconnectNow,
                onCheckedChange = { onAction(ConnectAction.SetWifiReconnectNow(it)) }
            )
        }

        Button(
            onClick = { onAction(ConnectAction.SendWifiConfig) },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Apply Wi-Fi Config")
        }

        state.wifiCommandStatus?.let { status ->
            Text(
                text = status,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}