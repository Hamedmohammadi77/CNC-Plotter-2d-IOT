package com.plotter.app.ui.features.guide

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.plotter.app.ui.components.PanelCard
import com.plotter.app.ui.theme.AtelierTheme

@Composable
fun GuideScreen(modifier: Modifier = Modifier) {
    val c = AtelierTheme.colors
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "endpoints") {
            PanelCard(title = "Connection Endpoints") {
                Text("Real ESP32 SoftAP: 192.168.4.1:8080 (open AP)", style = MaterialTheme.typography.bodySmall.merge(AtelierTheme.monoTabular), color = c.inkPrimary)
                Text("Phone -> Sim Hotspot: 192.168.137.1:8080", style = MaterialTheme.typography.bodySmall.merge(AtelierTheme.monoTabular), color = c.inkPrimary)
                Text("Emulator -> Windows Sim: 10.0.2.2:8080", style = MaterialTheme.typography.bodySmall.merge(AtelierTheme.monoTabular), color = c.inkPrimary)
                Text("Direct Wi-Fi socket binding bypasses active TUN VPNs on local 192.168.x.x networks.", style = MaterialTheme.typography.bodySmall, color = c.inkSecondary)
            }
        }
        item(key = "sim") {
            PanelCard(title = "Windows Simulator Workflow") {
                Text("1. Run simulator/start.bat on Windows.", style = MaterialTheme.typography.bodySmall, color = c.inkSecondary)
                Text("2. Select CORE (open) or FULL (scan QR on PC screen).", style = MaterialTheme.typography.bodySmall, color = c.inkSecondary)
                Text("3. Monitor TX/RX frames, backlash dots, and LittleFS in React (:5173).", style = MaterialTheme.typography.bodySmall, color = c.inkSecondary)
            }
        }
    }
}