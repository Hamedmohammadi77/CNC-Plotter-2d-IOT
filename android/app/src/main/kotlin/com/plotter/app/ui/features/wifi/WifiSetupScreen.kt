package com.plotter.app.ui.features.wifi

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.plotter.app.ui.components.PanelCard
import com.plotter.protocol.WifiMode
import org.koin.androidx.compose.koinViewModel

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WifiSetupRouteScreen(
    modifier: Modifier = Modifier,
    viewModel: WifiSetupViewModel = koinViewModel()
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "wifi") {
            PanelCard(title = "ESP32 Router Provisioning") {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (m in WifiMode.entries) {
                        FilterChip(selected = state.mode == m, onClick = { viewModel.setMode(m) }, label = { Text(m.name) })
                    }
                }
                OutlinedTextField(
                    value = state.ssid,
                    onValueChange = viewModel::setSsid,
                    label = { Text("Router SSID") },
                    isError = state.ssidError != null,
                    supportingText = state.ssidError?.let { msg -> { Text(msg) } },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = state.password,
                    onValueChange = viewModel::setPassword,
                    label = { Text("Router Password") },
                    isError = state.passwordError != null,
                    supportingText = state.passwordError?.let { msg -> { Text(msg) } },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Persist to NVS", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = state.persistNvs, onCheckedChange = viewModel::setPersistNvs)
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Reconnect Now", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = state.reconnectNow, onCheckedChange = viewModel::setReconnectNow)
                }
                Button(onClick = viewModel::send, enabled = state.ssidError == null && state.passwordError == null, modifier = Modifier.fillMaxWidth()) {
                    Text("Apply Wi-Fi Config")
                }
                state.status?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
            }
        }
    }
}