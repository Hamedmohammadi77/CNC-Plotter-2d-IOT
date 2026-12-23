package com.plotter.app.ui.features.studio

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.provider.Settings
import androidx.core.app.ActivityCompat
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.plotter.app.ui.components.BrassPrimaryButton
import com.plotter.app.ui.components.DigitalTwinCanvas
import com.plotter.app.ui.components.FreehandPad
import com.plotter.app.ui.components.GlassOutlinedButton
import com.plotter.app.ui.components.PanelCard
import com.plotter.app.ui.components.PluginParamsEditor
import com.plotter.app.ui.components.StatusPill
import com.plotter.app.ui.components.ToggleRow
import com.plotter.app.ui.components.ToolheadPos
import com.plotter.app.ui.theme.AtelierTheme
import com.plotter.engine.AmFmSquigglePlugin
import com.plotter.engine.AnamorphicFilter
import com.plotter.engine.CircuitPlotKind
import com.plotter.engine.CircuitTopology
import com.plotter.engine.DiagnosticPatternRegistry
import com.plotter.engine.MicroTextFilter
import com.plotter.engine.PaperPreset
import com.plotter.engine.PluginCategory
import com.plotter.engine.RankedEngineResult
import com.plotter.engine.RankerPreset
import com.plotter.protocol.SystemState
import org.koin.androidx.compose.koinViewModel
import java.io.File
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StudioRouteScreen(
    onOpenLive: () -> Unit,
    onOpenLibrary: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: StudioViewModel = koinViewModel()
) {
    val c = AtelierTheme.colors
    val context = LocalContext.current
    val state by viewModel.state.collectAsStateWithLifecycle()
    val hasContent = (state.previewStats?.motionPacketCount ?: 0) > 0
    val canStart = state.connected && state.systemState == SystemState.IDLE && hasContent

    var showSaveDialog by remember { mutableStateOf(false) }
    var saveTitleInput by remember { mutableStateOf("") }
    var pendingCaptureUriStr by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingCapturePath by rememberSaveable { mutableStateOf<String?>(null) }
    var camPermanentlyDenied by remember { mutableStateOf(false) }
    val activity = remember(context) { context.findStudioActivity() }

    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) viewModel.onAction(StudioAction.LoadImage(uri.toString()))
    }
    val takePicture = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val path = pendingCapturePath
        if (ok) {
            pendingCaptureUriStr?.let { viewModel.onAction(StudioAction.LoadImage(it)) }
        } else if (path != null) {
            runCatching { File(path).delete() }
        }
        pendingCapturePath = null
    }
    fun launchCameraCapture() {
        val dir = File(context.cacheDir, "camera").apply { mkdirs() }
        val cutoff = System.currentTimeMillis() - 10L * 60L * 1000L
        dir.listFiles()?.forEach { f -> if (f.lastModified() < cutoff) runCatching { f.delete() } }
        val file = File(dir, "capture_${System.currentTimeMillis()}.jpg")
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        pendingCapturePath = file.absolutePath
        pendingCaptureUriStr = uri.toString()
        takePicture.launch(uri)
    }
    val camPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            camPermanentlyDenied = false
            launchCameraCapture()
        } else {
            val permDenied = activity != null && !ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.CAMERA)
            camPermanentlyDenied = permDenied
            viewModel.onAction(StudioAction.SetBanner(if (permDenied) "Camera permanently denied. Enable in App Settings." else "Camera permission required for Take Photo"))
        }
    }

    val showPinnedPreview = !(state.selectedCategory == PluginCategory.GENERATIVE && !state.drawViewPreview) &&
        !(state.selectedCategory == PluginCategory.TEXT && !state.isEeLab && state.docViewMode != DocViewMode.VECTOR)

    Column(modifier = modifier.fillMaxSize()) {
        if (showPinnedPreview) {
            PanelCard(
                title = "Live Preview",
                trailing = {
                    if (state.previewStats?.nibDensityWarning == true) {
                        StatusPill("0.7mm Dense", c.copper.copy(alpha = 0.22f), c.copper)
                    }
                },
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                contentPadding = PaddingValues(10.dp)
            ) {
                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    DigitalTwinCanvas(state.bedMaxXMm, state.bedMaxYMm, state.previewDocument, true, false, { ToolheadPos(0f, 0f, 5f, false) }, { emptyList() }, modifier = Modifier.width(166.dp))
                }
                StatsLine(state)
            }
        }
        if (state.isCompiling) LinearProgressIndicator(modifier = Modifier.fillMaxWidth().height(2.dp), color = c.brass, trackColor = c.wellFill)

        LazyColumn(modifier = Modifier.fillMaxWidth().weight(1f), contentPadding = PaddingValues(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item(key = "tabs") {
                Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(!state.isEeLab && state.selectedCategory == PluginCategory.IMAGE_CV, { viewModel.onAction(StudioAction.SelectCategory(PluginCategory.IMAGE_CV)) }, { Text("Photo") })
                    FilterChip(!state.isEeLab && state.selectedCategory == PluginCategory.GENERATIVE, { viewModel.onAction(StudioAction.SelectCategory(PluginCategory.GENERATIVE)) }, { Text("Draw") })
                    FilterChip(!state.isEeLab && state.selectedCategory == PluginCategory.TEXT, { viewModel.onAction(StudioAction.SelectCategory(PluginCategory.TEXT)) }, { Text("EE Doc") })
                    FilterChip(state.isEeLab, { viewModel.onAction(StudioAction.SelectEeLab) }, { Text("EE Lab") })
                    FilterChip(!state.isEeLab && state.selectedCategory == PluginCategory.CALIBRATION, { viewModel.onAction(StudioAction.SelectCategory(PluginCategory.CALIBRATION)) }, { Text("Test") })
                }
            }

            if (state.isEeLab) {
                item(key = "ee_lab") {
                    val p = state.eeParams
                    PanelCard(title = "Parametric Circuit Solver") {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            for (top in CircuitTopology.entries) FilterChip(p.topology == top, { viewModel.onAction(StudioAction.SetEeParams(p.copy(topology = top))) }, { Text(top.label) })
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            for (k in CircuitPlotKind.entries) FilterChip(p.plotKind == k, { viewModel.onAction(StudioAction.SetEeParams(p.copy(plotKind = k))) }, { Text(k.label) })
                        }
                        Text("R = ${p.rOhm.toInt()} Ω (log)", style = MaterialTheme.typography.labelSmall.merge(AtelierTheme.monoTabular), color = c.inkSecondary)
                        Slider(toLogPos(p.rOhm, 100.0, 100000.0), { viewModel.onAction(StudioAction.SetEeParams(p.copy(rOhm = fromLogPos(it, 100.0, 100000.0)))) }, valueRange = 0f..1f)
                        Text("R2 / Rf = ${p.r2Ohm.toInt()} Ω (log)", style = MaterialTheme.typography.labelSmall.merge(AtelierTheme.monoTabular), color = c.inkSecondary)
                        Slider(toLogPos(p.r2Ohm, 1000.0, 220000.0), { viewModel.onAction(StudioAction.SetEeParams(p.copy(r2Ohm = fromLogPos(it, 1000.0, 220000.0)))) }, valueRange = 0f..1f)
                        Text(String.format(Locale.US, "C = %.0f nF (log)", p.cFarad * 1e9), style = MaterialTheme.typography.labelSmall.merge(AtelierTheme.monoTabular), color = c.inkSecondary)
                        Slider(toLogPos(p.cFarad * 1e9, 1.0, 1000.0), { viewModel.onAction(StudioAction.SetEeParams(p.copy(cFarad = fromLogPos(it, 1.0, 1000.0) * 1e-9))) }, valueRange = 0f..1f)
                        Text(String.format(Locale.US, "L = %.1f mH", p.lHenry * 1e3), style = MaterialTheme.typography.labelSmall.merge(AtelierTheme.monoTabular), color = c.inkSecondary)
                        Slider((p.lHenry * 1e3).toFloat(), { viewModel.onAction(StudioAction.SetEeParams(p.copy(lHenry = it * 1e-3))) }, valueRange = 1f..100f)
                        if (p.topology == CircuitTopology.THEVENIN_MAX_POWER) {
                            Text(String.format(Locale.US, "Vth = %.1f V", p.vThevenin), style = MaterialTheme.typography.labelSmall.merge(AtelierTheme.monoTabular), color = c.inkSecondary)
                            Slider(p.vThevenin.toFloat(), { viewModel.onAction(StudioAction.SetEeParams(p.copy(vThevenin = it.toDouble()))) }, valueRange = 1f..24f)
                        }
                        if (p.topology == CircuitTopology.INVERTING_OPAMP || p.topology == CircuitTopology.NON_INVERTING_OPAMP) {
                            Text(String.format(Locale.US, "GBW = %.2f MHz", p.gbwHz / 1e6), style = MaterialTheme.typography.labelSmall.merge(AtelierTheme.monoTabular), color = c.inkSecondary)
                            Slider((p.gbwHz / 1e6).toFloat(), { viewModel.onAction(StudioAction.SetEeParams(p.copy(gbwHz = it * 1e6))) }, valueRange = 0.2f..5.0f)
                        }
                        if (p.plotKind == CircuitPlotKind.PHASOR) {
                            Text(if (p.topology == CircuitTopology.THEVENIN_MAX_POWER) String.format(Locale.US, "Probe RL = %.0f Ω (log)", p.probeFreqHz) else String.format(Locale.US, "Probe f = %.0f Hz (log)", p.probeFreqHz), style = MaterialTheme.typography.labelSmall.merge(AtelierTheme.monoTabular), color = c.inkSecondary)
                            Slider(toLogPos(p.probeFreqHz, 10.0, 20000.0), { viewModel.onAction(StudioAction.SetEeParams(p.copy(probeFreqHz = fromLogPos(it, 10.0, 20000.0)))) }, valueRange = 0f..1f)
                        }
                        OutlinedTextField(p.manualCsv, { viewModel.onAction(StudioAction.SetEeParams(p.copy(manualCsv = it))) }, label = { Text("Optional CSV overlay (x,y per line)") }, modifier = Modifier.fillMaxWidth().height(90.dp))
                    }
                }
            } else when (state.selectedCategory) {
                PluginCategory.IMAGE_CV -> item(key = "photo_panel") {
                    val plugin = DiagnosticPatternRegistry.imageGeneratorById(state.selectedPatternId) ?: AmFmSquigglePlugin
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        PanelCard(title = "1. Photo Input (${state.imageDimsLabel})") {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                BrassPrimaryButton(if (state.isLoadingImage) "Loading..." else "Pick Photo", { photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }, enabled = !state.isLoadingImage, modifier = Modifier.weight(1f))
                                GlassOutlinedButton(if (camPermanentlyDenied) "Camera Settings" else "Take Photo", {
                                    if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                                        camPermanentlyDenied = false
                                        launchCameraCapture()
                                    } else if (camPermanentlyDenied) {
                                        context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
                                    } else {
                                        camPermLauncher.launch(Manifest.permission.CAMERA)
                                    }
                                }, enabled = !state.isLoadingImage, modifier = Modifier.weight(1f))
                            }
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                GlassOutlinedButton("Rank 8 Engines (IR)", { viewModel.onAction(StudioAction.RunRanker) }, enabled = !state.isRanking, modifier = Modifier.weight(1f))
                                if (state.imageLabel != null) GlassOutlinedButton("Sample", { viewModel.onAction(StudioAction.ClearImage) })
                            }
                        }

                        PanelCard(title = "2. IR Ranked Gallery (8 Engines)") {
                            if (state.isRanking) {
                                Text("Ranking 8 engines (5s budget): ${state.rankDone}/${state.rankTotal} · ${state.rankCurrentEngine}", style = MaterialTheme.typography.labelSmall.merge(AtelierTheme.monoTabular), color = c.brass)
                                LinearProgressIndicator(progress = { state.rankDone.toFloat() / state.rankTotal.coerceAtLeast(1) }, modifier = Modifier.fillMaxWidth(), color = c.brass, trackColor = c.wellFill)
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    for (name in state.rankEngines) {
                                        val done = name in state.completedRankEngines
                                        StatusPill(if (done) "$name ✓" else name, if (done) c.accentPrimary.copy(alpha = 0.2f) else c.wellFill, if (done) c.accentPrimary else c.inkSecondary)
                                    }
                                }
                                GlassOutlinedButton("Skip / Keep Partial", { viewModel.onAction(StudioAction.CancelRanker) })
                            } else {
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    for (preset in RankerPreset.entries) FilterChip(state.rankPreset == preset, { viewModel.onAction(StudioAction.SelectRankPreset(preset)) }, { Text(preset.label) })
                                }
                                if (state.developerMode) {
                                    val w = state.customWeights
                                    Text("Dev Weights (Fidelity / Edges / Lifts / Speed / Ink / Smudge)", style = MaterialTheme.typography.labelSmall, color = c.brass)
                                    Slider(w.fidelity, { viewModel.onAction(StudioAction.SetCustomWeights(w.copy(fidelity = it))) }, valueRange = 0f..1f)
                                    Slider(w.edges, { viewModel.onAction(StudioAction.SetCustomWeights(w.copy(edges = it))) }, valueRange = 0f..1f)
                                    Slider(w.liftEfficiency, { viewModel.onAction(StudioAction.SetCustomWeights(w.copy(liftEfficiency = it))) }, valueRange = 0f..1f)
                                    Slider(w.speed, { viewModel.onAction(StudioAction.SetCustomWeights(w.copy(speed = it))) }, valueRange = 0f..1f)
                                    Slider(w.inkEconomy, { viewModel.onAction(StudioAction.SetCustomWeights(w.copy(inkEconomy = it))) }, valueRange = 0f..1f)
                                    Slider(w.smudgeSafety, { viewModel.onAction(StudioAction.SetCustomWeights(w.copy(smudgeSafety = it))) }, valueRange = 0f..1f)
                                }
                            }
                            if (state.rankedResults.isNotEmpty()) {
                                Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    for (res in state.rankedResults) {
                                        RankedEngineCard(res, res.plugin.id == plugin.id) { viewModel.onAction(StudioAction.SelectPattern(res.plugin.id, res.score)) }
                                    }
                                }
                            }
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                for (p in DiagnosticPatternRegistry.imageGenerators) FilterChip(p.id == plugin.id, { viewModel.onAction(StudioAction.SelectPattern(p.id)) }, { Text(p.displayName) })
                            }
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text("Phase 4 Engines", style = MaterialTheme.typography.labelMedium, color = c.brass)
                                IconButton({ viewModel.onAction(StudioAction.SetPhase4Expanded(!state.phase4Expanded)) }) {
                                    Icon(if (state.phase4Expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore, contentDescription = null, tint = c.brass)
                                }
                            }
                            AnimatedVisibility(state.phase4Expanded) {
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    for (p in DiagnosticPatternRegistry.phase4Generators) FilterChip(p.id == plugin.id, { viewModel.onAction(StudioAction.SelectPattern(p.id)) }, { Text(p.displayName) })
                                }
                            }
                            PluginParamsEditor(plugin.parameters, state.params, onParamChanged = { k, v -> viewModel.onAction(StudioAction.UpdateParam(k, v)) })
                        }
                    }
                }
                PluginCategory.GENERATIVE -> item(key = "freehand") {
                    PanelCard(
                        title = "Freehand (${state.freehandStrokes.size} strokes)",
                        trailing = {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                FilterChip(!state.drawViewPreview, { viewModel.onAction(StudioAction.SetDrawViewPreview(false)) }, { Text("Pad") })
                                FilterChip(state.drawViewPreview, { viewModel.onAction(StudioAction.SetDrawViewPreview(true)) }, { Text("Preview") })
                            }
                        }
                    ) {
                        if (!state.drawViewPreview) FreehandPad(state.freehandStrokes, onStrokeFinished = { viewModel.onAction(StudioAction.AddFreehandStroke(it)) })
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            GlassOutlinedButton("Undo", { viewModel.onAction(StudioAction.UndoFreehandStroke) }, enabled = state.freehandStrokes.isNotEmpty(), modifier = Modifier.weight(1f))
                            GlassOutlinedButton("Clear", { viewModel.onAction(StudioAction.ClearFreehand) }, enabled = state.freehandStrokes.isNotEmpty(), modifier = Modifier.weight(1f))
                        }
                    }
                }
                PluginCategory.TEXT -> item(key = "doc_editor") {
                    DocEditorPanel(
                        state.docText, state.docViewMode, state.docOptions, state.docPageIndex, state.docPageCount,
                        state.bedMaxXMm, state.bedMaxYMm, state.previewDocument,
                        { viewModel.onAction(StudioAction.SetDocText(it)) },
                        { viewModel.onAction(StudioAction.SetDocViewMode(it)) },
                        { viewModel.onAction(StudioAction.SetDocOptions(it)) },
                        { viewModel.onAction(StudioAction.SetDocPage(it)) },
                        { viewModel.onAction(StudioAction.SelectDocTemplate(it)) }
                    )
                }
                PluginCategory.CALIBRATION -> item(key = "diag") {
                    val plugin = DiagnosticPatternRegistry.generatorById(state.selectedPatternId) ?: DiagnosticPatternRegistry.generators.first()
                    PanelCard(title = "Calibration Patterns") {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            for (p in DiagnosticPatternRegistry.generators) FilterChip(p.id == plugin.id, { viewModel.onAction(StudioAction.SelectPattern(p.id)) }, { Text(p.displayName) })
                        }
                        PluginParamsEditor(plugin.parameters, state.params, onParamChanged = { k, v -> viewModel.onAction(StudioAction.UpdateParam(k, v)) })
                    }
                }
            }

            item(key = "placement_filters") {
                PanelCard(
                    title = "3. Placement, Print & Filters",
                    trailing = {
                        IconButton({ viewModel.onAction(StudioAction.SetFiltersExpanded(!state.filtersExpanded)) }) {
                            Icon(if (state.filtersExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore, contentDescription = null, tint = c.brass)
                        }
                    }
                ) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (preset in PaperPreset.entries) FilterChip(state.paperPreset == preset, { viewModel.onAction(StudioAction.SetPaperPreset(preset)) }, { Text(preset.label) })
                    }
                    AnimatedVisibility(state.filtersExpanded) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            val t = state.transform
                            Text(String.format(Locale.US, "Scale %.2fx · Rot %.0f°", t.scale, t.rotationDeg), style = MaterialTheme.typography.labelSmall, color = c.inkSecondary)
                            Slider(t.scale, { viewModel.onAction(StudioAction.SetTransform(t.copy(scale = it))) }, valueRange = 0.25f..2.0f)
                            Slider(t.rotationDeg, { viewModel.onAction(StudioAction.SetTransform(t.copy(rotationDeg = it))) }, valueRange = -180f..180f)
                            ToggleRow("0.7mm Nib Clamp", state.enableNibClamp, { viewModel.onAction(StudioAction.SetNibClamp(it)) })
                            ToggleRow("Anti-Smudge Sort", state.enableAntiSmudge, { viewModel.onAction(StudioAction.SetAntiSmudge(it)) })
                            ToggleRow("Clip to Bed Margin", state.enableBedClip, { viewModel.onAction(StudioAction.SetBedClip(it)) })
                            ToggleRow("RDP Simplify", state.enableRdp, { viewModel.onAction(StudioAction.SetRdp(it)) })
                            ToggleRow("Anamorphic Warp", state.enableAnamorphic, { viewModel.onAction(StudioAction.SetAnamorphic(it)) })
                            if (state.enableAnamorphic) PluginParamsEditor(AnamorphicFilter.parameters, state.anamorphicParams, onParamChanged = { k, v -> viewModel.onAction(StudioAction.UpdateAnamorphicParam(k, v)) })
                            ToggleRow("Micro-Text Hatch", state.enableMicroText, { viewModel.onAction(StudioAction.SetMicroText(it)) })
                            if (state.enableMicroText) PluginParamsEditor(MicroTextFilter.parameters, state.microTextParams, onParamChanged = { k, v -> viewModel.onAction(StudioAction.UpdateMicroTextParam(k, v)) })
                        }
                    }
                }
            }

            item(key = "launch") {
                PanelCard(title = "Run & Save") {
                    ToggleRow("Dry-Run (Pen UP)", state.dryRunMode, { viewModel.onAction(StudioAction.SetDryRun(it)) })
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        BrassPrimaryButton(if (state.dryRunMode) "Run Dry-Run" else "Start Plot", { viewModel.onAction(StudioAction.StartPlot); onOpenLive() }, enabled = canStart, modifier = Modifier.weight(1f))
                        GlassOutlinedButton("Save Design", { saveTitleInput = ""; showSaveDialog = true }, enabled = hasContent, modifier = Modifier.weight(1f))
                    }
                    state.banner?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = c.accentPrimary) }
                }
            }
        }
    }

    if (showSaveDialog) {
        AlertDialog(
            onDismissRequest = { showSaveDialog = false },
            containerColor = c.drawerFill,
            title = { Text("Save Selected Design", color = c.inkPrimary) },
            text = { OutlinedTextField(saveTitleInput, { saveTitleInput = it }, label = { Text("Title (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth()) },
            confirmButton = { TextButton({ viewModel.onAction(StudioAction.SaveToLibrary(saveTitleInput.takeIf { it.isNotBlank() })); showSaveDialog = false; onOpenLibrary() }) { Text("Save", color = c.accentPrimary) } },
            dismissButton = { TextButton({ showSaveDialog = false }) { Text("Cancel", color = c.inkSecondary) } }
        )
    }
}

@Composable
private fun RankedEngineCard(res: RankedEngineResult, selected: Boolean, onClick: () -> Unit) {
    val c = AtelierTheme.colors
    Column(
        modifier = Modifier.width(116.dp).clip(RoundedCornerShape(12.dp))
            .background(if (selected) c.accentPrimary.copy(alpha = 0.14f) else c.wellFill)
            .border(if (selected) 1.5.dp else 1.dp, if (selected) c.accentPrimary else c.bedGrid, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick).padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Canvas(modifier = Modifier.fillMaxWidth().height(70.dp).background(c.bedPaper, RoundedCornerShape(8.dp))) {
            val mx = res.previewDocument.bed.maxXMm.coerceAtLeast(1f); val my = res.previewDocument.bed.maxYMm.coerceAtLeast(1f)
            val s = minOf(size.width / mx, size.height / my)
            val p = Path()
            for (line in res.previewDocument.polylines) {
                if (line.points.size < 2) continue
                p.moveTo(line.points[0].xMm * s, (my - line.points[0].yMm) * s)
                for (i in 1 until line.points.size) p.lineTo(line.points[i].xMm * s, (my - line.points[i].yMm) * s)
            }
            drawPath(p, c.bedInk, style = Stroke(1.1.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
        Text(res.plugin.displayName, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold, maxLines = 1, color = c.inkPrimary)
        Text(String.format(Locale.US, "Score %.0f%% · %.0fs", res.score * 100f, res.previewStats.estimatedDurationSec), style = MaterialTheme.typography.labelSmall.merge(AtelierTheme.monoTabular), color = c.brass)
    }
}

@Composable
private fun StatsLine(state: StudioState) {
    val c = AtelierTheme.colors
    state.previewStats?.let { st ->
        Text(String.format(Locale.US, "%d pkts | Ink %.0fmm | Lifts %d | Est %.0fs", st.motionPacketCount, st.penDownDistanceMm, st.penLiftCount, st.estimatedDurationSec), style = MaterialTheme.typography.labelSmall.merge(AtelierTheme.monoTabular), color = c.accentPrimary)
    }
}

private fun toLogPos(value: Double, minVal: Double, maxVal: Double): Float {
    val clamped = value.coerceIn(minVal, maxVal)
    return ((kotlin.math.log10(clamped) - kotlin.math.log10(minVal)) /
        (kotlin.math.log10(maxVal) - kotlin.math.log10(minVal))).toFloat().coerceIn(0f, 1f)
}

private fun fromLogPos(pos: Float, minVal: Double, maxVal: Double): Double =
    Math.pow(10.0, kotlin.math.log10(minVal) + pos.coerceIn(0f, 1f) * (kotlin.math.log10(maxVal) - kotlin.math.log10(minVal)))

private tailrec fun Context.findStudioActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findStudioActivity()
    else -> null
}