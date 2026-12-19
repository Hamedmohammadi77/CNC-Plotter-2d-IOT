package com.plotter.app.ui.features.studio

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
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.plotter.app.ui.components.DigitalTwinCanvas
import com.plotter.app.ui.components.PanelCard
import com.plotter.app.ui.components.PluginParamsEditor
import com.plotter.app.ui.components.ToolheadPos
import com.plotter.engine.DiagnosticPatternRegistry
import com.plotter.protocol.SystemState
import org.koin.androidx.compose.koinViewModel
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StudioRouteScreen(
    onOpenLive: () -> Unit,
    onOpenLibrary: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: StudioViewModel = koinViewModel()
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val plugin = DiagnosticPatternRegistry.generatorById(state.selectedPatternId)
        ?: DiagnosticPatternRegistry.generators.first()
    val canStart = state.connected && state.systemState == SystemState.IDLE

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "preview") {
            PanelCard(title = "Design Preview") {
                DigitalTwinCanvas(
                    bedMaxXMm = state.bedMaxXMm,
                    bedMaxYMm = state.bedMaxYMm,
                    plannedDocument = state.previewDocument,
                    showPlannedOverlay = true,
                    showTravelLines = false,
                    toolheadProvider = { ToolheadPos(0f, 0f, 5f, false) },
                    inkStrokesProvider = { emptyList() }
                )
                state.previewStats?.let { st ->
                    Text(
                        String.format(Locale.US, "%d pkts | Ink %.1fmm | Lifts %d | Est %.1fs", st.motionPacketCount, st.penDownDistanceMm, st.penLiftCount, st.estimatedDurationSec),
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
        item(key = "plugins") {
            PanelCard(title = "Generators") {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (p in DiagnosticPatternRegistry.generators) {
                        FilterChip(
                            selected = p.id == plugin.id,
                            onClick = { viewModel.onAction(StudioAction.SelectPattern(p.id)) },
                            label = { Text(p.displayName) }
                        )
                    }
                }
                Text(plugin.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                PluginParamsEditor(
                    specs = plugin.parameters,
                    values = state.params,
                    onParamChanged = { k, v -> viewModel.onAction(StudioAction.UpdateParam(k, v)) }
                )
            }
        }
        item(key = "filters") {
            PanelCard(title = "Vector Filters") {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Clip to Bed Margin", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = state.enableBedClip, onCheckedChange = { viewModel.onAction(StudioAction.SetBedClip(it)) })
                }
                if (state.enableBedClip) {
                    Text(String.format(Locale.US, "Margin: %.1f mm", state.clipMarginMm), style = MaterialTheme.typography.labelSmall)
                    Slider(value = state.clipMarginMm, onValueChange = { viewModel.onAction(StudioAction.SetClipMargin(it)) }, valueRange = 0f..15f)
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("RDP Simplify Path", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = state.enableRdp, onCheckedChange = { viewModel.onAction(StudioAction.SetRdp(it)) })
                }
                if (state.enableRdp) {
                    Text(String.format(Locale.US, "Tolerance: %.2f mm", state.rdpEpsilonMm), style = MaterialTheme.typography.labelSmall)
                    Slider(value = state.rdpEpsilonMm, onValueChange = { viewModel.onAction(StudioAction.SetRdpEpsilon(it)) }, valueRange = 0.01f..1.5f)
                }
            }
        }
        item(key = "launch") {
            PanelCard(title = "Run Job") {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Dry-Run (Pen UP)", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = state.dryRunMode, onCheckedChange = { viewModel.onAction(StudioAction.SetDryRun(it)) })
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            viewModel.onAction(StudioAction.StartPlot)
                            onOpenLive()
                        },
                        enabled = canStart,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(if (state.dryRunMode) "Run Dry-Run" else "Start Plot")
                    }
                    OutlinedButton(onClick = onOpenLibrary) { Text("Save .plt") }
                }
                state.banner?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary) }
            }
        }
    }
}