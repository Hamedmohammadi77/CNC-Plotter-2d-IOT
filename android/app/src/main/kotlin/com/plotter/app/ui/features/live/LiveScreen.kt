package com.plotter.app.ui.features.live

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.plotter.app.ui.components.BrassPrimaryButton
import com.plotter.app.ui.components.DigitalTwinCanvas
import com.plotter.app.ui.components.GlassOutlinedButton
import com.plotter.app.ui.components.PanelCard
import com.plotter.app.ui.theme.AtelierTheme
import com.plotter.protocol.PlotterAxis
import com.plotter.protocol.ProtocolContract
import com.plotter.protocol.SystemState
import com.plotter.protocol.ZeroMask
import com.plotter.transport.StreamPhase
import org.koin.androidx.compose.koinViewModel
import kotlin.math.roundToInt

private val JogSteps = listOf(1 to "1", 10 to "10", 65 to "1mm", 326 to "5mm")

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LiveRouteScreen(
    modifier: Modifier = Modifier,
    viewModel: LiveViewModel = koinViewModel()
) {
    val c = AtelierTheme.colors
    val state by viewModel.state.collectAsStateWithLifecycle()
    val toolheadState = viewModel.toolhead.collectAsStateWithLifecycle()
    val inkState = viewModel.inkStrokes.collectAsStateWithLifecycle()
    val idle = state.connected && state.systemState == SystemState.IDLE

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "twin") {
            PanelCard(title = "Live Digital Twin") {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = state.showPlanned, onClick = { viewModel.onAction(LiveAction.SetShowPlanned(!state.showPlanned)) }, label = { Text("Planned") })
                    FilterChip(selected = state.showTravel, onClick = { viewModel.onAction(LiveAction.SetShowTravel(!state.showTravel)) }, label = { Text("Travel") })
                    GlassOutlinedButton(label = "Clear", onClick = { viewModel.onAction(LiveAction.ClearInk) })
                }
                DigitalTwinCanvas(
                    bedMaxXMm = state.bedMaxXMm,
                    bedMaxYMm = state.bedMaxYMm,
                    plannedDocument = state.plannedDocument,
                    showPlannedOverlay = state.showPlanned,
                    showTravelLines = state.showTravel,
                    toolheadProvider = { toolheadState.value },
                    inkStrokesProvider = { inkState.value }
                )
                Text("Pinch to zoom · 1-finger pan when zoomed · Double-tap to reset fit", style = MaterialTheme.typography.labelSmall, color = c.inkSecondary)
                StreamBanner(state.streamPhase)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (state.systemState == SystemState.STREAMING) {
                        BrassPrimaryButton(label = "Pause", onClick = { viewModel.onAction(LiveAction.Pause) }, modifier = Modifier.weight(1f))
                    } else if (state.systemState == SystemState.HOLD_PAUSED) {
                        BrassPrimaryButton(label = "Resume", onClick = { viewModel.onAction(LiveAction.Resume) }, modifier = Modifier.weight(1f))
                        GlassOutlinedButton(label = "Abort", onClick = { viewModel.onAction(LiveAction.Abort) }, modifier = Modifier.weight(1f))
                    }
                }
            }
        }
        item(key = "jog") {
            PanelCard(title = "Jog & Pen Control") {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for ((steps, label) in JogSteps) {
                        FilterChip(selected = state.jogStepSize == steps, onClick = { viewModel.onAction(LiveAction.SetJogStepSize(steps)) }, label = { Text(label) })
                    }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Delay: ${state.jogDelayUs} us", style = MaterialTheme.typography.labelMedium.merge(AtelierTheme.monoTabular), color = c.inkPrimary)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Bypass Limits", style = MaterialTheme.typography.labelSmall, color = c.inkSecondary)
                        Switch(checked = state.bypassSoftLimits, onCheckedChange = { viewModel.onAction(LiveAction.SetBypassLimits(it)) }, colors = SwitchDefaults.colors(checkedThumbColor = c.onAccentPrimary, checkedTrackColor = c.accentPrimary, uncheckedTrackColor = c.wellFill, uncheckedBorderColor = c.glassBorderMid), modifier = Modifier.semantics { contentDescription = "Bypass Limits" })
                    }
                }
                Slider(
                    value = state.jogDelayUs.toFloat(),
                    onValueChange = { viewModel.onAction(LiveAction.SetJogDelayUs(it.roundToInt())) },
                    valueRange = ProtocolContract.MIN_STEP_DELAY_US.toFloat()..4000f
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(2f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Button(onClick = { viewModel.onAction(LiveAction.Jog(PlotterAxis.Y, 1)) }, enabled = idle) { Text("+Y") }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Button(onClick = { viewModel.onAction(LiveAction.Jog(PlotterAxis.X, -1)) }, enabled = idle) { Text("-X") }
                            OutlinedButton(onClick = { viewModel.onAction(LiveAction.Home(false)) }, enabled = idle) { Text("0,0") }
                            Button(onClick = { viewModel.onAction(LiveAction.Jog(PlotterAxis.X, 1)) }, enabled = idle) { Text("+X") }
                        }
                        Button(onClick = { viewModel.onAction(LiveAction.Jog(PlotterAxis.Y, -1)) }, enabled = idle) { Text("-Y") }
                    }
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Button(onClick = { viewModel.onAction(LiveAction.Jog(PlotterAxis.Z, 1)) }, enabled = idle, modifier = Modifier.fillMaxWidth()) { Text("+Z") }
                        OutlinedButton(onClick = { viewModel.onAction(LiveAction.PenUp) }, enabled = idle, modifier = Modifier.fillMaxWidth()) { Text("UP") }
                        OutlinedButton(onClick = { viewModel.onAction(LiveAction.PenDown) }, enabled = idle, modifier = Modifier.fillMaxWidth()) { Text("DN") }
                        Button(onClick = { viewModel.onAction(LiveAction.Jog(PlotterAxis.Z, -1)) }, enabled = idle, modifier = Modifier.fillMaxWidth()) { Text("-Z") }
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    GlassOutlinedButton(label = "Zero XY", onClick = { viewModel.onAction(LiveAction.SetZero(ZeroMask.XY)) }, enabled = idle)
                    GlassOutlinedButton(label = "Zero ALL", onClick = { viewModel.onAction(LiveAction.SetZero(ZeroMask.ALL)) }, enabled = idle)
                    GlassOutlinedButton(label = "Home XYZ", onClick = { viewModel.onAction(LiveAction.Home(true)) }, enabled = idle)
                    GlassOutlinedButton(label = "Coils OFF", onClick = { viewModel.onAction(LiveAction.Deenergize) }, enabled = state.connected)
                    GlassOutlinedButton(label = "Jingle", onClick = { viewModel.onAction(LiveAction.PlayJingle(1)) }, enabled = idle)
                }
                state.banner?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = c.accentPrimary) }
            }
        }
    }
}

@Composable
private fun StreamBanner(phase: StreamPhase) {
    val c = AtelierTheme.colors
    when (phase) {
        StreamPhase.Idle -> Unit
        is StreamPhase.Streaming -> {
            val p = if (phase.totalCount > 0) phase.ackedCount.toFloat() / phase.totalCount else 0f
            Text("${phase.jobName}: ${phase.ackedCount}/${phase.totalCount} acked", style = MaterialTheme.typography.labelSmall.merge(AtelierTheme.monoTabular), color = c.inkPrimary)
            LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth(), color = c.brass, trackColor = c.wellFill)
        }
        is StreamPhase.Paused -> Text("Paused ${phase.jobName} (${phase.ackedCount}/${phase.totalCount})", style = MaterialTheme.typography.labelSmall.merge(AtelierTheme.monoTabular), color = c.copper)
        is StreamPhase.WaitingReconnect -> Text("Waiting to reconnect (${phase.ackedCount}/${phase.totalCount})", style = MaterialTheme.typography.labelSmall.merge(AtelierTheme.monoTabular), color = c.copper)
        is StreamPhase.Completed -> Text("Completed ${phase.jobName}", style = MaterialTheme.typography.labelSmall, color = c.accentPrimary)
        is StreamPhase.BrownoutAborted -> Text("Brownout detected (boot changed). Re-zero.", style = MaterialTheme.typography.labelSmall, color = c.stopRed)
        is StreamPhase.Failed -> Text("Failed: ${phase.reason}", style = MaterialTheme.typography.labelSmall, color = c.stopRed)
    }
}