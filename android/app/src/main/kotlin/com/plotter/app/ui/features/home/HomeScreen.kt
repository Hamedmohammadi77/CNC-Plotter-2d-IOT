package com.plotter.app.ui.features.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.plotter.app.ui.components.CoilLed
import com.plotter.app.ui.components.PanelCard
import com.plotter.app.ui.components.StatusPill
import com.plotter.app.ui.navigation.DeviceRoute
import com.plotter.app.ui.navigation.LibraryRoute
import com.plotter.app.ui.navigation.LiveRoute
import com.plotter.app.ui.navigation.StudioRoute
import com.plotter.protocol.ProtocolContract
import com.plotter.protocol.SystemState
import com.plotter.transport.StreamPhase
import org.koin.androidx.compose.koinViewModel
import java.util.Locale

@Composable
fun HomeRouteScreen(
    onNavigate: (Any) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: HomeViewModel = koinViewModel()
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "machine_card") {
            PanelCard(
                title = "Plotter Status",
                trailing = {
                    StatusPill(
                        label = if (state.connected) state.systemState.name else "DISCONNECTED",
                        containerColor = if (state.connected) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.surface,
                        contentColor = if (state.connected) MaterialTheme.colorScheme.onSecondary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            ) {
                Text(state.hostLabel, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    String.format(Locale.US, "X %05.2f   Y %05.2f   Z %+05.2f mm", state.xMm, state.yMm, state.zMm),
                    style = MaterialTheme.typography.titleMedium,
                    fontFamily = FontFamily.Monospace
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CoilLed("X", state.coilX)
                        CoilLed("Y", state.coilY)
                        CoilLed("Z", state.coilZ)
                        if (state.zeroed) Text("Z0", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
                    }
                    Text(
                        "${if (state.penDown) "PEN DN" else "PEN UP"}${state.rttMs?.let { "  ${it}ms" } ?: ""}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                val used = (ProtocolContract.RING_BUFFER_CAPACITY - state.freeSlots).coerceIn(0, ProtocolContract.RING_BUFFER_CAPACITY)
                LinearProgressIndicator(
                    progress = { used.toFloat() / ProtocolContract.RING_BUFFER_CAPACITY.toFloat() },
                    modifier = Modifier.fillMaxWidth().height(6.dp)
                )
                Text("Queue $used/${ProtocolContract.RING_BUFFER_CAPACITY}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (!state.connected) {
                    Button(onClick = { onNavigate(DeviceRoute) }, modifier = Modifier.fillMaxWidth()) {
                        Text("Connect Plotter or Windows Simulator")
                    }
                }
            }
        }
        item(key = "quick_actions") {
            PanelCard(title = "Quick Actions") {
                val idle = state.connected && state.systemState == SystemState.IDLE
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { onNavigate(StudioRoute) }, modifier = Modifier.weight(1f)) { Text("New Plot") }
                    OutlinedButton(onClick = { onNavigate(LiveRoute) }, modifier = Modifier.weight(1f)) { Text("Live Twin") }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = viewModel::homeXy, enabled = idle, modifier = Modifier.weight(1f)) { Text("Home XY") }
                    OutlinedButton(onClick = viewModel::penUp, enabled = idle, modifier = Modifier.weight(1f)) { Text("Pen UP") }
                    OutlinedButton(onClick = viewModel::deenergize, enabled = state.connected, modifier = Modifier.weight(1f)) { Text("Coils OFF") }
                }
                OutlinedButton(onClick = { onNavigate(LibraryRoute) }, modifier = Modifier.fillMaxWidth()) {
                    Text("Open Flash Library (.plt)")
                }
                state.banner?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                }
            }
        }
        item(key = "workflow_card") {
            PanelCard(title = "Workflow") {
                Text("1. Pair ESP32-S3 or Windows Sim (:8080) in Device", style = MaterialTheme.typography.bodySmall)
                Text("2. Zero pen & frame bed in Live", style = MaterialTheme.typography.bodySmall)
                Text("3. Design pattern + filters in Studio", style = MaterialTheme.typography.bodySmall)
                Text("4. Dry-Run or stream live — or upload .plt in Library", style = MaterialTheme.typography.bodySmall)
                val phase = state.streamPhase
                if (phase is StreamPhase.Streaming) {
                    Text("Active: ${phase.jobName} (${phase.ackedCount}/${phase.totalCount})", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
                }
            }
        }
    }
}