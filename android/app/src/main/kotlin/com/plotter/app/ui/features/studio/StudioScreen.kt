package com.plotter.app.ui.features.studio

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.plotter.app.ui.components.BrassPrimaryButton
import com.plotter.app.ui.components.DigitalTwinCanvas
import com.plotter.app.ui.components.FreehandPad
import com.plotter.app.ui.components.GlassOutlinedButton
import com.plotter.app.ui.components.PanelCard
import com.plotter.app.ui.components.PluginParamsEditor
import com.plotter.app.ui.components.ToggleRow
import com.plotter.app.ui.components.ToolheadPos
import com.plotter.app.ui.theme.AtelierTheme
import com.plotter.engine.AmFmSquigglePlugin
import com.plotter.engine.DiagnosticPatternRegistry
import com.plotter.engine.PaperPreset
import com.plotter.engine.PluginCategory
import com.plotter.protocol.SystemState
import org.koin.androidx.compose.koinViewModel
import java.util.Locale

private val StudioTabs = listOf(
    PluginCategory.IMAGE_CV to "Photo",
    PluginCategory.GENERATIVE to "Draw",
    PluginCategory.TEXT to "Text",
    PluginCategory.CALIBRATION to "Test"
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StudioRouteScreen(
    onOpenLive: () -> Unit,
    onOpenLibrary: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: StudioViewModel = koinViewModel()
) {
    val c = AtelierTheme.colors
    val state by viewModel.state.collectAsStateWithLifecycle()
    val hasContent = (state.previewStats?.motionPacketCount ?: 0) > 0
    val canStart = state.connected && state.systemState == SystemState.IDLE && hasContent

    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            viewModel.onAction(StudioAction.LoadImage(uri.toString()))
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "tabs") {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for ((cat, label) in StudioTabs) {
                    FilterChip(
                        selected = state.selectedCategory == cat,
                        onClick = { viewModel.onAction(StudioAction.SelectCategory(cat)) },
                        label = { Text(label) }
                    )
                }
            }
        }

        if (state.selectedCategory == PluginCategory.GENERATIVE) {
            item(key = "freehand") {
                PanelCard(
                    title = "Freehand Pad (${state.freehandStrokes.size} strokes)",
                    trailing = {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            GlassOutlinedButton(
                                label = "Undo",
                                onClick = { viewModel.onAction(StudioAction.UndoFreehandStroke) },
                                enabled = state.freehandStrokes.isNotEmpty()
                            )
                            GlassOutlinedButton(
                                label = "Clear",
                                onClick = { viewModel.onAction(StudioAction.ClearFreehand) },
                                enabled = state.freehandStrokes.isNotEmpty()
                            )
                        }
                    }
                ) {
                    FreehandPad(
                        strokes = state.freehandStrokes,
                        onStrokeFinished = { pts -> viewModel.onAction(StudioAction.AddFreehandStroke(pts)) }
                    )
                    StatsLine(state)
                }
            }
        } else {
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
                    StatsLine(state)
                }
            }
        }

        when (state.selectedCategory) {
            PluginCategory.IMAGE_CV -> item(key = "photo_engine") {
                val plugin = DiagnosticPatternRegistry.imageGeneratorById(state.selectedPatternId) ?: AmFmSquigglePlugin
                PanelCard(title = "Photo & AM/FM Squiggle") {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        BrassPrimaryButton(
                            label = if (state.isLoadingImage) "Loading..." else "Pick Photo",
                            onClick = {
                                photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                            },
                            enabled = !state.isLoadingImage,
                            modifier = Modifier.weight(1f)
                        )
                        if (state.imageLabel != null) {
                            GlassOutlinedButton(label = "Sample", onClick = { viewModel.onAction(StudioAction.ClearImage) })
                        }
                    }
                    Text(
                        text = state.imageLabel?.let { "Source: $it" } ?: "Source: Built-in sample portrait",
                        style = MaterialTheme.typography.bodySmall,
                        color = c.inkSecondary
                    )
                    PluginParamsEditor(
                        specs = plugin.parameters,
                        values = state.params,
                        onParamChanged = { k, v -> viewModel.onAction(StudioAction.UpdateParam(k, v)) }
                    )
                }
            }
            PluginCategory.CALIBRATION -> item(key = "diag_plugins") {
                val plugin = DiagnosticPatternRegistry.generatorById(state.selectedPatternId)
                    ?: DiagnosticPatternRegistry.generators.first()
                PanelCard(title = "Calibration Patterns") {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        for (p in DiagnosticPatternRegistry.generators) {
                            FilterChip(
                                selected = p.id == plugin.id,
                                onClick = { viewModel.onAction(StudioAction.SelectPattern(p.id)) },
                                label = { Text(p.displayName) }
                            )
                        }
                    }
                    Text(plugin.description, style = MaterialTheme.typography.bodySmall, color = c.inkSecondary)
                    PluginParamsEditor(
                        specs = plugin.parameters,
                        values = state.params,
                        onParamChanged = { k, v -> viewModel.onAction(StudioAction.UpdateParam(k, v)) }
                    )
                }
            }
            PluginCategory.TEXT -> item(key = "text_placeholder") {
                PanelCard(title = "Text-to-Cursive") {
                    Text(
                        "Hershey/Bezier cursive synthesis lands in Slice 3. Use Photo, Draw, or Test meanwhile.",
                        style = MaterialTheme.typography.bodySmall,
                        color = c.inkSecondary
                    )
                }
            }
            PluginCategory.GENERATIVE -> Unit
        }

        item(key = "placement") {
            PanelCard(
                title = "Placement & Paper",
                trailing = {
                    GlassOutlinedButton(label = "Reset", onClick = { viewModel.onAction(StudioAction.ResetTransform) })
                }
            ) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (preset in PaperPreset.entries) {
                        FilterChip(
                            selected = state.paperPreset == preset,
                            onClick = { viewModel.onAction(StudioAction.SetPaperPreset(preset)) },
                            label = { Text(preset.label) }
                        )
                    }
                }
                val t = state.transform
                Text(String.format(Locale.US, "Scale: %.2fx", t.scale), style = MaterialTheme.typography.labelSmall.merge(AtelierTheme.monoTabular), color = c.inkSecondary)
                Slider(value = t.scale, onValueChange = { viewModel.onAction(StudioAction.SetTransform(t.copy(scale = it))) }, valueRange = 0.25f..2.0f)
                Text(String.format(Locale.US, "Rotate: %.0f deg", t.rotationDeg), style = MaterialTheme.typography.labelSmall.merge(AtelierTheme.monoTabular), color = c.inkSecondary)
                Slider(value = t.rotationDeg, onValueChange = { viewModel.onAction(StudioAction.SetTransform(t.copy(rotationDeg = it))) }, valueRange = -180f..180f)
                Text(String.format(Locale.US, "Offset X: %+.0f mm", t.offsetXMm), style = MaterialTheme.typography.labelSmall.merge(AtelierTheme.monoTabular), color = c.inkSecondary)
                Slider(value = t.offsetXMm, onValueChange = { viewModel.onAction(StudioAction.SetTransform(t.copy(offsetXMm = it))) }, valueRange = -40f..40f)
                Text(String.format(Locale.US, "Offset Y: %+.0f mm", t.offsetYMm), style = MaterialTheme.typography.labelSmall.merge(AtelierTheme.monoTabular), color = c.inkSecondary)
                Slider(value = t.offsetYMm, onValueChange = { viewModel.onAction(StudioAction.SetTransform(t.copy(offsetYMm = it))) }, valueRange = -40f..40f)
            }
        }

        item(key = "filters") {
            PanelCard(title = "Vector Filters") {
                ToggleRow("Anti-Smudge Sort (Top->Bottom)", state.enableAntiSmudge, { viewModel.onAction(StudioAction.SetAntiSmudge(it)) })
                if (state.enableAntiSmudge) {
                    Text(String.format(Locale.US, "Band Height: %.0f mm", state.antiSmudgeBandMm), style = MaterialTheme.typography.labelSmall.merge(AtelierTheme.monoTabular), color = c.inkSecondary)
                    Slider(value = state.antiSmudgeBandMm, onValueChange = { viewModel.onAction(StudioAction.SetAntiSmudgeBand(it)) }, valueRange = 4f..30f)
                }
                ToggleRow("Clip to Bed Margin", state.enableBedClip, { viewModel.onAction(StudioAction.SetBedClip(it)) })
                if (state.enableBedClip) {
                    Text(String.format(Locale.US, "Margin: %.1f mm", state.clipMarginMm), style = MaterialTheme.typography.labelSmall.merge(AtelierTheme.monoTabular), color = c.inkSecondary)
                    Slider(value = state.clipMarginMm, onValueChange = { viewModel.onAction(StudioAction.SetClipMargin(it)) }, valueRange = 0f..15f)
                }
                ToggleRow("RDP Simplify Path", state.enableRdp, { viewModel.onAction(StudioAction.SetRdp(it)) })
                if (state.enableRdp) {
                    Text(String.format(Locale.US, "Tolerance: %.2f mm", state.rdpEpsilonMm), style = MaterialTheme.typography.labelSmall.merge(AtelierTheme.monoTabular), color = c.inkSecondary)
                    Slider(value = state.rdpEpsilonMm, onValueChange = { viewModel.onAction(StudioAction.SetRdpEpsilon(it)) }, valueRange = 0.01f..1.5f)
                }
            }
        }

        item(key = "launch") {
            PanelCard(title = "Run Job") {
                ToggleRow("Dry-Run (Pen UP)", state.dryRunMode, { viewModel.onAction(StudioAction.SetDryRun(it)) })
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BrassPrimaryButton(
                        label = if (state.dryRunMode) "Run Dry-Run" else "Start Plot",
                        onClick = {
                            viewModel.onAction(StudioAction.StartPlot)
                            onOpenLive()
                        },
                        enabled = canStart,
                        modifier = Modifier.weight(1f)
                    )
                    GlassOutlinedButton(label = "Save .plt", onClick = onOpenLibrary)
                }
                state.banner?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = c.accentPrimary) }
            }
        }
    }
}

@Composable
private fun StatsLine(state: StudioState) {
    val c = AtelierTheme.colors
    state.previewStats?.let { st ->
        Text(
            String.format(Locale.US, "%d pkts  |  Ink %.1fmm  |  Lifts %d  |  Est %.1fs", st.motionPacketCount, st.penDownDistanceMm, st.penLiftCount, st.estimatedDurationSec),
            style = MaterialTheme.typography.labelSmall.merge(AtelierTheme.monoTabular),
            color = c.accentPrimary
        )
    }
}