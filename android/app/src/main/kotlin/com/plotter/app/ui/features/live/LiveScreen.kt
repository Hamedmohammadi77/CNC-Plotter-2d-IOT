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

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LiveRouteScreen(modifier: Modifier = Modifier, viewModel: LiveViewModel = koinViewModel()) {
    val c = AtelierTheme.colors
    val state by viewModel.state.collectAsStateWithLifecycle()
    val toolheadState = viewModel.toolhead.collectAsStateWithLifecycle()
    val inkState = viewModel.inkStrokes.collectAsStateWithLifecycle()
    val idle = state.connected && state.systemState == SystemState.IDLE
    val jogSteps = listOf(1 to "1", 10 to "10", state.stepsPerMmX.roundToInt().coerceAtLeast(1) to "1mm", (state.stepsPerMmX * 5f).roundToInt().coerceAtLeast(1) to "5mm")

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "twin") {
            PanelCard(title = "Live Digital Twin") {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(state.showPlanned, { viewModel.onAction(LiveAction.SetShowPlanned(!state.showPlanned)) }, { Text("Planned") })
                    FilterChip(state.showTravel, { viewModel.onAction(LiveAction.SetShowTravel(!state.showTravel)) }, { Text("Travel") })
                    GlassOutlinedButton("Clear", { viewModel.onAction(LiveAction.ClearInk) })
                }
                DigitalTwinCanvas(state.bedMaxXMm, state.bedMaxYMm, state.plannedDocument, state.showPlanned, state.showTravel, { toolheadState.value }, { inkState.value })
                Text("Pinch to zoom · 1-finger pan · Double-tap reset fit", style = MaterialTheme.typography.labelSmall, color = c.inkSecondary)
                StreamBanner(state.streamPhase)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (state.systemState == SystemState.STREAMING) BrassPrimaryButton("Pause", { viewModel.onAction(LiveAction.Pause) }, modifier = Modifier.weight(1f))
                    else if (state.systemState == SystemState.HOLD_PAUSED) {
                        BrassPrimaryButton("Resume", { viewModel.onAction(LiveAction.Resume) }, modifier = Modifier.weight(1f))
                        GlassOutlinedButton("Abort", { viewModel.onAction(LiveAction.Abort) }, modifier = Modifier.weight(1f))
                    }
                }
            }
        }
        item(key = "jog") {
            PanelCard(title = "Jog & Pen Control") {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for ((steps, label) in jogSteps) FilterChip(state.jogStepSize == steps, { viewModel.onAction(LiveAction.SetJogStepSize(steps)) }, { Text(label) })
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Delay: ${state.jogDelayUs} us", style = MaterialTheme.typography.labelMedium.merge(AtelierTheme.monoTabular), color = c.inkPrimary)
                    if (state.developerMode) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Bypass Limits", style = MaterialTheme.typography.labelSmall, color = c.copper)
                            Switch(state.bypassSoftLimits, { viewModel.onAction(LiveAction.SetBypassLimits(it)) }, colors = SwitchDefaults.colors(checkedThumbColor = c.onAccentPrimary, checkedTrackColor = c.copper, uncheckedTrackColor = c.wellFill, uncheckedBorderColor = c.glassBorderMid), modifier = Modifier.semantics { contentDescription = "Bypass Limits" })
                        }
                    }
                }
                Slider(state.jogDelayUs.toFloat(), { viewModel.onAction(LiveAction.SetJogDelayUs(it.roundToInt())) }, valueRange = ProtocolContract.MIN_STEP_DELAY_US.toFloat()..4000f)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(2f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Button({ viewModel.onAction(LiveAction.Jog(PlotterAxis.Y, 1)) }, enabled = idle) { Text("+Y") }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Button({ viewModel.onAction(LiveAction.Jog(PlotterAxis.X, -1)) }, enabled = idle) { Text("-X") }
                            OutlinedButton({ viewModel.onAction(LiveAction.Home(false)) }, enabled = idle) { Text("0,0") }
                            Button({ viewModel.onAction(LiveAction.Jog(PlotterAxis.X, 1)) }, enabled = idle) { Text("+X") }
                        }
                        Button({ viewModel.onAction(LiveAction.Jog(PlotterAxis.Y, -1)) }, enabled = idle) { Text("-Y") }
                    }
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Button({ viewModel.onAction(LiveAction.Jog(PlotterAxis.Z, 1)) }, enabled = idle, modifier = Modifier.fillMaxWidth()) { Text("+Z") }
                        OutlinedButton({ viewModel.onAction(LiveAction.PenUp) }, enabled = idle, modifier = Modifier.fillMaxWidth()) { Text("UP") }
                        OutlinedButton({ viewModel.onAction(LiveAction.PenDown) }, enabled = idle, modifier = Modifier.fillMaxWidth()) { Text("DN") }
                        Button({ viewModel.onAction(LiveAction.Jog(PlotterAxis.Z, -1)) }, enabled = idle, modifier = Modifier.fillMaxWidth()) { Text("-Z") }
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    GlassOutlinedButton("Zero XY", { viewModel.onAction(LiveAction.SetZero(ZeroMask.XY)) }, enabled = idle)
                    GlassOutlinedButton("Zero ALL", { viewModel.onAction(LiveAction.SetZero(ZeroMask.ALL)) }, enabled = idle)
                    GlassOutlinedButton("Home XYZ", { viewModel.onAction(LiveAction.Home(true)) }, enabled = idle)
                    GlassOutlinedButton("Coils OFF", { viewModel.onAction(LiveAction.Deenergize) }, enabled = state.connected)
                    GlassOutlinedButton("Jingle", { viewModel.onAction(LiveAction.PlayJingle(1)) }, enabled = idle)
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