package com.plotter.app.ui.features.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.plotter.app.ui.components.BrassPrimaryButton
import com.plotter.app.ui.components.CoilLed
import com.plotter.app.ui.components.DebossedWell
import com.plotter.app.ui.components.GlassOutlinedButton
import com.plotter.app.ui.components.PanelCard
import com.plotter.app.ui.components.StatusPill
import com.plotter.app.ui.navigation.DeviceRoute
import com.plotter.app.ui.navigation.LibraryRoute
import com.plotter.app.ui.navigation.LiveRoute
import com.plotter.app.ui.navigation.StudioRoute
import com.plotter.app.ui.theme.AtelierTheme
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
    val c = AtelierTheme.colors
    val state by viewModel.state.collectAsStateWithLifecycle()
    val used = (ProtocolContract.RING_BUFFER_CAPACITY - state.freeSlots).coerceIn(0, ProtocolContract.RING_BUFFER_CAPACITY)
    val fillFrac = used.toFloat() / ProtocolContract.RING_BUFFER_CAPACITY.toFloat()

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
                        label = if (state.connected) state.systemState.name else "OFFLINE",
                        containerColor = if (state.connected) c.accentPrimary.copy(alpha = 0.18f) else c.wellFill,
                        contentColor = if (state.connected) c.accentPrimary else c.inkSecondary
                    )
                }
            ) {
                Text(
                    state.hostLabel,
                    style = MaterialTheme.typography.labelSmall.merge(AtelierTheme.monoTabular),
                    color = c.inkSecondary
                )
                DebossedWell(cornerRadius = 14.dp, contentPadding = PaddingValues(horizontal = 14.dp, vertical = 14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AxisDial("X", String.format(Locale.US, "%06.2f", state.xMm))
                        AxisDial("Y", String.format(Locale.US, "%06.2f", state.yMm))
                        AxisDial("Z", String.format(Locale.US, "%+05.2f", state.zMm))
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        CoilLed("X", state.coilX)
                        CoilLed("Y", state.coilY)
                        CoilLed("Z", state.coilZ)
                        if (state.zeroed) {
                            Text(
                                "Z0",
                                style = MaterialTheme.typography.labelSmall.merge(AtelierTheme.monoTabular),
                                color = c.accentPrimary
                            )
                        }
                    }
                    Text(
                        "${if (state.penDown) "PEN DN" else "PEN UP"}${state.rttMs?.let { "  ${it}ms" } ?: ""}",
                        style = MaterialTheme.typography.labelSmall.merge(AtelierTheme.monoTabular),
                        color = if (state.penDown) c.accentPrimary else c.brass
                    )
                }
                DebossedWell(cornerRadius = 999.dp, contentPadding = PaddingValues(0.dp), modifier = Modifier.height(8.dp)) {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(fillFrac.coerceIn(0f, 1f))
                            .clip(RoundedCornerShape(999.dp))
                            .background(Brush.horizontalGradient(listOf(c.brassDeep, c.brass, c.brassBright)))
                    )
                }
                Text(
                    "Queue $used / ${ProtocolContract.RING_BUFFER_CAPACITY}",
                    style = MaterialTheme.typography.labelSmall.merge(AtelierTheme.monoTabular),
                    color = c.inkSecondary
                )
                if (!state.connected) {
                    BrassPrimaryButton(
                        label = "Connect Plotter or Simulator",
                        onClick = { onNavigate(DeviceRoute) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
        item(key = "quick_actions") {
            PanelCard(title = "Quick Actions") {
                val idle = state.connected && state.systemState == SystemState.IDLE
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BrassPrimaryButton(label = "New Plot", onClick = { onNavigate(StudioRoute) }, modifier = Modifier.weight(1f))
                    GlassOutlinedButton(label = "Live Twin", onClick = { onNavigate(LiveRoute) }, modifier = Modifier.weight(1f))
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GlassOutlinedButton(label = "Home XY", onClick = viewModel::homeXy, enabled = idle, modifier = Modifier.weight(1f))
                    GlassOutlinedButton(label = "Pen UP", onClick = viewModel::penUp, enabled = idle, modifier = Modifier.weight(1f))
                    GlassOutlinedButton(label = "Coils OFF", onClick = viewModel::deenergize, enabled = state.connected, modifier = Modifier.weight(1f))
                }
                GlassOutlinedButton(
                    label = "Open Flash Library (.plt)",
                    onClick = { onNavigate(LibraryRoute) },
                    modifier = Modifier.fillMaxWidth()
                )
                state.banner?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = c.accentPrimary)
                }
            }
        }
        item(key = "workflow_card") {
            PanelCard(title = "Atelier Workflow") {
                Text("1. Pair ESP32-S3 or Windows Sim (:8080) in Device", style = MaterialTheme.typography.bodySmall, color = c.inkSecondary)
                Text("2. Zero pen & frame bed in Live", style = MaterialTheme.typography.bodySmall, color = c.inkSecondary)
                Text("3. Design pattern + filters in Studio", style = MaterialTheme.typography.bodySmall, color = c.inkSecondary)
                Text("4. Dry-Run live or save .plt in Library", style = MaterialTheme.typography.bodySmall, color = c.inkSecondary)
                val phase = state.streamPhase
                if (phase is StreamPhase.Streaming) {
                    Text(
                        "Active: ${phase.jobName} (${phase.ackedCount}/${phase.totalCount})",
                        style = MaterialTheme.typography.labelSmall.merge(AtelierTheme.monoTabular),
                        color = c.accentPrimary
                    )
                }
            }
        }
    }
}

@Composable
private fun AxisDial(axis: String, value: String) {
    val c = AtelierTheme.colors
    Column(horizontalAlignment = Alignment.Start, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(axis, style = MaterialTheme.typography.labelSmall, color = c.brass, fontWeight = FontWeight.Bold)
        Text(
            text = value,
            style = AtelierTheme.monoTabular.copy(fontSize = 18.sp, fontWeight = FontWeight.SemiBold),
            color = c.inkPrimary
        )
    }
}