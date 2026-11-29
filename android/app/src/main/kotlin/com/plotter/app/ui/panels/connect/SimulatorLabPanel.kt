package com.plotter.app.ui.panels.connect

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.plotter.app.ui.components.PanelCard
import com.plotter.simulator.FirmwareProfile
import com.plotter.transport.SimSpeed

@Composable
fun SimulatorLabPanel(
    state: ConnectState,
    onAction: (ConnectAction) -> Unit,
    modifier: Modifier = Modifier
) {
    PanelCard(title = "Virtual ESP32-S3 Simulator Lab", modifier = modifier) {
        Text("Simulation Speed", style = MaterialTheme.typography.labelMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (speed in SimSpeed.entries) {
                FilterChip(
                    selected = state.simSpeed == speed,
                    onClick = { onAction(ConnectAction.SetSimSpeed(speed)) },
                    label = { Text(speed.label) }
                )
            }
        }

        Text("Firmware Profile", style = MaterialTheme.typography.labelMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = state.simProfile == FirmwareProfile.CORE,
                onClick = { onAction(ConnectAction.SetSimProfile(FirmwareProfile.CORE)) },
                label = { Text("esp32-s3-core (Open)") }
            )
            FilterChip(
                selected = state.simProfile == FirmwareProfile.FULL,
                onClick = { onAction(ConnectAction.SetSimProfile(FirmwareProfile.FULL)) },
                label = { Text("esp32-s3-full (HMAC)") }
            )
        }

        if (state.simProfile == FirmwareProfile.FULL) {
            Text(
                text = state.simPairingQr,
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            OutlinedButton(
                onClick = { onAction(ConnectAction.FillSimSecret) },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Use Simulator Pairing Secret")
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Force Busy Client (WS 4001)", style = MaterialTheme.typography.bodyMedium)
            Switch(
                checked = state.simForceBusy,
                onCheckedChange = { onAction(ConnectAction.SetSimForceBusy(it)) }
            )
        }

        Text("Fault Injection", style = MaterialTheme.typography.labelMedium)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = { onAction(ConnectAction.InjectSimDisconnect) },
                modifier = Modifier.weight(1f)
            ) {
                Text("Drop Wi-Fi")
            }
            OutlinedButton(
                onClick = { onAction(ConnectAction.InjectSimBrownout) },
                modifier = Modifier.weight(1f)
            ) {
                Text("Brownout")
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = { onAction(ConnectAction.InjectSimCorruptCrc) },
                modifier = Modifier.weight(1f)
            ) {
                Text("Corrupt CRC")
            }
            OutlinedButton(
                onClick = { onAction(ConnectAction.ClearVirtualPaper) },
                modifier = Modifier.weight(1f)
            ) {
                Text("Clear Paper")
            }
        }
    }
}