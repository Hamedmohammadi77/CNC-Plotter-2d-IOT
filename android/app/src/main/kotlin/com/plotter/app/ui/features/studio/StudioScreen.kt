package com.plotter.app.ui.features.studio

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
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
import com.plotter.engine.AnamorphicFilter
import com.plotter.engine.DiagnosticPatternRegistry
import com.plotter.engine.MicroTextFilter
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

    var showSaveDialog by remember { mutableStateOf(false) }
    var saveTitleInput by remember { mutableStateOf("") }

    val sliderColors = SliderDefaults.colors(
        thumbColor = c.accentPrimary,
        activeTrackColor = c.accentPrimary,
        inactiveTrackColor = c.wellFill
    )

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

        if (state.isCompiling) {
            item(key = "compiling") {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth().height(2.dp),
                    color = c.brass,
                    trackColor = c.wellFill
                )
            }
        }

        when (state.selectedCategory) {
            PluginCategory.TEXT -> item(key = "doc_editor") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    DocEditorPanel(
                        docText = state.docText,
                        viewMode = state.docViewMode,
                        options = state.docOptions,
                        pageIndex = state.docPageIndex,
                        pageCount = state.docPageCount,
                        bedMaxXMm = state.bedMaxXMm,
                        bedMaxYMm = state.bedMaxYMm,
                        previewDocument = state.previewDocument,
                        onTextChange = { viewModel.onAction(StudioAction.SetDocText(it)) },
                        onViewModeChange = { viewModel.onAction(StudioAction.SetDocViewMode(it)) },
                        onOptionsChange = { viewModel.onAction(StudioAction.SetDocOptions(it)) },
                        onPageChange = { viewModel.onAction(StudioAction.SetDocPage(it)) },
                        onSelectTemplate = { viewModel.onAction(StudioAction.SelectDocTemplate(it)) }
                    )
                    StatsLine(state)
                }
            }

            PluginCategory.GENERATIVE -> item(key = "freehand") {
                PanelCard(
                    title = "Freehand (${state.freehandStrokes.size} strokes)",
                    trailing = {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilterChip(
                                selected = !state.drawViewPreview,
                                onClick = { viewModel.onAction(StudioAction.SetDrawViewPreview(false)) },
                                label = { Text("Pad") }
                            )
                            FilterChip(
                                selected = state.drawViewPreview,
                                onClick = { viewModel.onAction(StudioAction.SetDrawViewPreview(true)) },
                                label = { Text("Preview") }
                            )
                        }
                    }
                ) {
                    if (!state.drawViewPreview) {
                        FreehandPad(
                            strokes = state.freehandStrokes,
                            onStrokeFinished = { pts -> viewModel.onAction(StudioAction.AddFreehandStroke(pts)) }
                        )
                    } else {
                        DigitalTwinCanvas(
                            bedMaxXMm = state.bedMaxXMm,
                            bedMaxYMm = state.bedMaxYMm,
                            plannedDocument = state.previewDocument,
                            showPlannedOverlay = true,
                            showTravelLines = false,
                            toolheadProvider = { ToolheadPos(0f, 0f, 5f, false) },
                            inkStrokesProvider = { emptyList() }
                        )
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GlassOutlinedButton(
                            label = "Undo",
                            onClick = { viewModel.onAction(StudioAction.UndoFreehandStroke) },
                            enabled = state.freehandStrokes.isNotEmpty(),
                            modifier = Modifier.weight(1f)
                        )
                        GlassOutlinedButton(
                            label = "Clear",
                            onClick = { viewModel.onAction(StudioAction.ClearFreehand) },
                            enabled = state.freehandStrokes.isNotEmpty(),
                            modifier = Modifier.weight(1f)
                        )
                    }
                    StatsLine(state)
                }
            }

            else -> item(key = "preview") {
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
                PanelCard(title = "Photo Vector Engines") {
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
                    Text("Slice 3 Core Engines", style = MaterialTheme.typography.labelSmall, color = c.inkSecondary)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        for (p in DiagnosticPatternRegistry.imageGenerators) {
                            FilterChip(
                                selected = p.id == plugin.id,
                                onClick = { viewModel.onAction(StudioAction.SelectPattern(p.id)) },
                                label = { Text(p.displayName) }
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Phase 4 Lab", style = MaterialTheme.typography.titleSmall, color = c.brass)
                        IconButton(onClick = { viewModel.onAction(StudioAction.SetPhase4Expanded(!state.phase4Expanded)) }) {
                            Icon(
                                imageVector = if (state.phase4Expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                contentDescription = if (state.phase4Expanded) "Collapse Phase 4 Lab" else "Expand Phase 4 Lab",
                                tint = c.brass
                            )
                        }
                    }
                    AnimatedVisibility(visible = state.phase4Expanded) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                for (p in DiagnosticPatternRegistry.phase4Generators) {
                                    FilterChip(
                                        selected = p.id == plugin.id,
                                        onClick = { viewModel.onAction(StudioAction.SelectPattern(p.id)) },
                                        label = { Text(p.displayName) }
                                    )
                                }
                            }
                            ToggleRow("Anamorphic Mirror Warp", state.enableAnamorphic, { viewModel.onAction(StudioAction.SetAnamorphic(it)) })
                            if (state.enableAnamorphic) {
                                PluginParamsEditor(
                                    specs = AnamorphicFilter.parameters,
                                    values = state.anamorphicParams,
                                    onParamChanged = { k, v -> viewModel.onAction(StudioAction.UpdateAnamorphicParam(k, v)) }
                                )
                            }
                            ToggleRow("Micro-Text Vector Hatch", state.enableMicroText, { viewModel.onAction(StudioAction.SetMicroText(it)) })
                            if (state.enableMicroText) {
                                PluginParamsEditor(
                                    specs = MicroTextFilter.parameters,
                                    values = state.microTextParams,
                                    onParamChanged = { k, v -> viewModel.onAction(StudioAction.UpdateMicroTextParam(k, v)) }
                                )
                            }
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

            else -> Unit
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
                Slider(value = t.scale, onValueChange = { viewModel.onAction(StudioAction.SetTransform(t.copy(scale = it))) }, valueRange = 0.25f..2.0f, colors = sliderColors)
                Text(String.format(Locale.US, "Rotate: %.0f deg", t.rotationDeg), style = MaterialTheme.typography.labelSmall.merge(AtelierTheme.monoTabular), color = c.inkSecondary)
                Slider(value = t.rotationDeg, onValueChange = { viewModel.onAction(StudioAction.SetTransform(t.copy(rotationDeg = it))) }, valueRange = -180f..180f, colors = sliderColors)
                Text(String.format(Locale.US, "Offset X: %+.0f mm", t.offsetXMm), style = MaterialTheme.typography.labelSmall.merge(AtelierTheme.monoTabular), color = c.inkSecondary)
                Slider(value = t.offsetXMm, onValueChange = { viewModel.onAction(StudioAction.SetTransform(t.copy(offsetXMm = it))) }, valueRange = -40f..40f, colors = sliderColors)
                Text(String.format(Locale.US, "Offset Y: %+.0f mm", t.offsetYMm), style = MaterialTheme.typography.labelSmall.merge(AtelierTheme.monoTabular), color = c.inkSecondary)
                Slider(value = t.offsetYMm, onValueChange = { viewModel.onAction(StudioAction.SetTransform(t.copy(offsetYMm = it))) }, valueRange = -40f..40f, colors = sliderColors)
            }
        }

        item(key = "filters") {
            PanelCard(title = "Vector Filters") {
                ToggleRow("Anti-Smudge Sort (Top -> Bottom)", state.enableAntiSmudge, { viewModel.onAction(StudioAction.SetAntiSmudge(it)) })
                if (state.enableAntiSmudge) {
                    Text(String.format(Locale.US, "Band Height: %.0f mm", state.antiSmudgeBandMm), style = MaterialTheme.typography.labelSmall.merge(AtelierTheme.monoTabular), color = c.inkSecondary)
                    Slider(value = state.antiSmudgeBandMm, onValueChange = { viewModel.onAction(StudioAction.SetAntiSmudgeBand(it)) }, valueRange = 4f..30f, colors = sliderColors)
                }
                ToggleRow("Clip to Bed Margin", state.enableBedClip, { viewModel.onAction(StudioAction.SetBedClip(it)) })
                if (state.enableBedClip) {
                    Text(String.format(Locale.US, "Margin: %.1f mm", state.clipMarginMm), style = MaterialTheme.typography.labelSmall.merge(AtelierTheme.monoTabular), color = c.inkSecondary)
                    Slider(value = state.clipMarginMm, onValueChange = { viewModel.onAction(StudioAction.SetClipMargin(it)) }, valueRange = 0f..15f, colors = sliderColors)
                }
                ToggleRow("RDP Simplify Path", state.enableRdp, { viewModel.onAction(StudioAction.SetRdp(it)) })
                if (state.enableRdp) {
                    Text(String.format(Locale.US, "Tolerance: %.2f mm", state.rdpEpsilonMm), style = MaterialTheme.typography.labelSmall.merge(AtelierTheme.monoTabular), color = c.inkSecondary)
                    Slider(value = state.rdpEpsilonMm, onValueChange = { viewModel.onAction(StudioAction.SetRdpEpsilon(it)) }, valueRange = 0.01f..1.5f, colors = sliderColors)
                }
            }
        }

        item(key = "launch") {
            PanelCard(title = "Run & Save") {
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
                    GlassOutlinedButton(
                        label = "Save Design",
                        onClick = {
                            saveTitleInput = ""
                            showSaveDialog = true
                        },
                        enabled = hasContent,
                        modifier = Modifier.weight(1f)
                    )
                }
                state.banner?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = c.accentPrimary)
                }
            }
        }
    }

    if (showSaveDialog) {
        AlertDialog(
            onDismissRequest = { showSaveDialog = false },
            containerColor = c.drawerFill,
            title = { Text("Save to Phone Library", color = c.inkPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Saves vector thumbnail + full editable draft offline under filesDir/saved_designs/.",
                        style = MaterialTheme.typography.bodySmall,
                        color = c.inkSecondary
                    )
                    OutlinedTextField(
                        value = saveTitleInput,
                        onValueChange = { saveTitleInput = it },
                        label = { Text("Design title (optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.onAction(StudioAction.SaveToLibrary(saveTitleInput.takeIf { it.isNotBlank() }))
                        showSaveDialog = false
                        onOpenLibrary()
                    }
                ) {
                    Text("Save", color = c.accentPrimary)
                }
            },
            dismissButton = {
                TextButton(onClick = { showSaveDialog = false }) {
                    Text("Cancel", color = c.inkSecondary)
                }
            }
        )
    }
}

@Composable
private fun StatsLine(state: StudioState) {
    val c = AtelierTheme.colors
    state.previewStats?.let { st ->
        Spacer(Modifier.height(2.dp))
        Text(
            String.format(
                Locale.US,
                "%d pkts  |  Ink %.1fmm  |  Lifts %d  |  Est %.1fs",
                st.motionPacketCount,
                st.penDownDistanceMm,
                st.penLiftCount,
                st.estimatedDurationSec
            ),
            style = MaterialTheme.typography.labelSmall.merge(AtelierTheme.monoTabular),
            color = c.accentPrimary
        )
    }
}