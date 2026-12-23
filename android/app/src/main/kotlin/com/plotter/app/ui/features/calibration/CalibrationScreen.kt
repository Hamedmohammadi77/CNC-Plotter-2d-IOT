package com.plotter.app.ui.features.calibration

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.plotter.app.ui.components.BrassPrimaryButton
import com.plotter.app.ui.components.DebossedWell
import com.plotter.app.ui.components.GlassOutlinedButton
import com.plotter.app.ui.components.PanelCard
import com.plotter.app.ui.components.StatusPill
import com.plotter.app.ui.components.ToggleRow
import com.plotter.app.ui.theme.AtelierTheme
import com.plotter.engine.CameraCalibrationMath
import com.plotter.engine.Pt2D
import com.plotter.protocol.AxisInvertMask
import com.plotter.protocol.BacklashMode
import com.plotter.protocol.CalCorner
import com.plotter.protocol.CalProbeMode
import com.plotter.protocol.CalibrationQrParser
import org.koin.androidx.compose.koinViewModel
import zxingcpp.BarcodeReader
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs

private val AxisBits = listOf(AxisInvertMask.INVERT_X to "INV_X", AxisInvertMask.INVERT_Y to "INV_Y", AxisInvertMask.INVERT_Z to "INV_Z", AxisInvertMask.SWAP_XY to "SWAP_XY")

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CalibrationRouteScreen(modifier: Modifier = Modifier, viewModel: CalibrationViewModel = koinViewModel()) {
    val c = AtelierTheme.colors
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val state by viewModel.state.collectAsStateWithLifecycle()
    var hasCamPerm by remember { mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    var permanentlyDenied by remember { mutableStateOf(false) }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        hasCamPerm = granted
        if (granted) permanentlyDenied = false
    }

    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        hasCamPerm = granted
        if (!granted && activity != null) {
            permanentlyDenied = !ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.CAMERA)
        }
    }
    val liveBedW = (state.maxXMm.toDoubleOrNull() ?: 100.0).coerceAtLeast(10.0)
    val liveBedH = (state.maxYMm.toDoubleOrNull() ?: 100.0).coerceAtLeast(10.0)

    LazyColumn(modifier = modifier.fillMaxSize(), contentPadding = PaddingValues(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item(key = "wizard") {
            PanelCard(
                title = "CameraX Auto-Calibration (CAL|)",
                trailing = { StatusPill("${state.detectedCornersCount}/4 QR", if (state.markersVisible) c.accentPrimary.copy(alpha = 0.2f) else c.wellFill, if (state.markersVisible) c.accentPrimary else c.inkSecondary) }
            ) {
                Text(state.wizardStatus, style = MaterialTheme.typography.bodySmall, color = c.inkSecondary)
                if (!hasCamPerm) {
                    if (permanentlyDenied) {
                        BrassPrimaryButton("Open Camera Settings", {
                            context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
                        }, modifier = Modifier.fillMaxWidth())
                    } else {
                        BrassPrimaryButton("Allow Camera for Calibration", { permLauncher.launch(Manifest.permission.CAMERA) }, modifier = Modifier.fillMaxWidth())
                    }
                } else {
                    Box(
                        modifier = Modifier.fillMaxWidth().height(210.dp).pointerInput(state.manualFallbackActive, state.wizardActive) {
                            if (state.manualFallbackActive) {
                                detectTapGestures { off ->
                                    viewModel.onManualPreviewTap(Pt2D(off.x.toDouble(), off.y.toDouble()))
                                }
                            }
                        }
                    ) {
                        CalibrationCameraPreview(
                            analysisEnabled = !state.manualFallbackActive,
                            bedWidthMm = liveBedW,
                            bedHeightMm = liveBedH
                        ) { corners, sw, sh, tip ->
                            viewModel.onFrameCornersAndTip(corners, sw, sh, tip)
                        }
                        if (state.manualFallbackActive && state.manualCornerList.isNotEmpty()) {
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                for (pt in state.manualCornerList) {
                                    drawCircle(c.brass, radius = 10f, center = Offset(pt.x.toFloat(), pt.y.toFloat()))
                                }
                            }
                        }
                    }
                    if (!state.wizardActive) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            BrassPrimaryButton("Probe +X", { viewModel.startCameraProbe(CalProbeMode.POS_X) }, enabled = state.canEdit, modifier = Modifier.weight(1f))
                            BrassPrimaryButton("Probe +Y", { viewModel.startCameraProbe(CalProbeMode.POS_Y) }, enabled = state.canEdit, modifier = Modifier.weight(1f))
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            GlassOutlinedButton("Backlash X", { viewModel.startCameraProbe(CalProbeMode.BACKLASH_X) }, enabled = state.canEdit, modifier = Modifier.weight(1f))
                            GlassOutlinedButton("Backlash Y", { viewModel.startCameraProbe(CalProbeMode.BACKLASH_Y) }, enabled = state.canEdit, modifier = Modifier.weight(1f))
                        }
                        if (state.developerMode) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                GlassOutlinedButton("Probe -X", { viewModel.startCameraProbe(CalProbeMode.NEG_X) }, enabled = state.canEdit, modifier = Modifier.weight(1f))
                                GlassOutlinedButton("Probe -Y", { viewModel.startCameraProbe(CalProbeMode.NEG_Y) }, enabled = state.canEdit, modifier = Modifier.weight(1f))
                            }
                        }
                    } else {
                        BrassPrimaryButton("Abort Probe (${state.activeProbeMode.name})", viewModel::abortCameraProbe, modifier = Modifier.fillMaxWidth())
                    }
                    ToggleRow("Manual 4-Corner Fallback (TL,TR,BR,BL)", state.manualFallbackActive, { viewModel.toggleManualFallback() })
                    state.calibrationSummary?.let { summary ->
                        DebossedWell(cornerRadius = 12.dp, contentPadding = PaddingValues(10.dp)) {
                            Text(summary, style = MaterialTheme.typography.labelSmall.merge(AtelierTheme.monoTabular), color = c.accentPrimary)
                        }
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        BrassPrimaryButton("Apply to Plotter", viewModel::push, enabled = state.canEdit, modifier = Modifier.weight(1f))
                        GlassOutlinedButton("Read Device", viewModel::refresh, enabled = state.connected, modifier = Modifier.weight(1f))
                    }
                    Text("Current: X=${state.maxXMm}mm  Y=${state.maxYMm}mm  st/mm=${state.stepsXMm}/${state.stepsYMm}  BL=${state.backlashX}/${state.backlashY}", style = MaterialTheme.typography.labelSmall.merge(AtelierTheme.monoTabular), color = c.brass)
                }
                state.banner?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = c.accentPrimary) }
            }
        }

        if (state.developerMode) {
            item(key = "dev_diff") {
                PanelCard(title = "Developer: Ink-vs-Planned Diff") {
                    GlassOutlinedButton("Compute Live vs Planned Diff", viewModel::runInkDiffSelfCheck, modifier = Modifier.fillMaxWidth())
                    state.inkDiffSummary?.let { Text(it, style = MaterialTheme.typography.labelSmall.merge(AtelierTheme.monoTabular), color = c.accentPrimary) }
                }
            }
            item(key = "dev_ruler") {
                PanelCard(title = "Developer: Ruler Steps/mm Wizard") {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(state.expectedMm, { v -> viewModel.update { it.copy(expectedMm = filterDec(v)) } }, label = { Text("Target mm") }, singleLine = true, modifier = Modifier.weight(1f))
                        OutlinedTextField(state.measuredXMm, { v -> viewModel.update { it.copy(measuredXMm = filterDec(v)) } }, label = { Text("Meas X") }, singleLine = true, modifier = Modifier.weight(1f))
                        OutlinedTextField(state.measuredYMm, { v -> viewModel.update { it.copy(measuredYMm = filterDec(v)) } }, label = { Text("Meas Y") }, singleLine = true, modifier = Modifier.weight(1f))
                    }
                    GlassOutlinedButton("Calculate Steps/mm", viewModel::applyRuler, modifier = Modifier.fillMaxWidth())
                }
            }
            item(key = "dev_machine") {
                PanelCard(title = "Developer: Raw Machine Config", trailing = { Text(state.bootIdHex, style = MaterialTheme.typography.labelSmall.merge(AtelierTheme.monoTabular), color = c.brass) }) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for ((bit, label) in AxisBits) FilterChip((state.axisInvertMask and bit) != 0, { viewModel.toggleAxis(bit) }, { Text(label) })
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(state.backlashMode == BacklashMode.FIRMWARE, { viewModel.setBacklashMode(BacklashMode.FIRMWARE) }, { Text("FW Backlash") })
                        FilterChip(state.backlashMode == BacklashMode.DISABLED, { viewModel.setBacklashMode(BacklashMode.DISABLED) }, { Text("Disabled") })
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(state.stepsXMm, { v -> viewModel.update { it.copy(stepsXMm = filterDec(v)) } }, label = { Text("X st/mm") }, singleLine = true, modifier = Modifier.weight(1f))
                        OutlinedTextField(state.stepsYMm, { v -> viewModel.update { it.copy(stepsYMm = filterDec(v)) } }, label = { Text("Y st/mm") }, singleLine = true, modifier = Modifier.weight(1f))
                        OutlinedTextField(state.stepsZMm, { v -> viewModel.update { it.copy(stepsZMm = filterDec(v)) } }, label = { Text("Z st/mm") }, singleLine = true, modifier = Modifier.weight(1f))
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(state.maxXMm, { v -> viewModel.update { it.copy(maxXMm = filterDec(v)) } }, label = { Text("Max X mm") }, singleLine = true, modifier = Modifier.weight(1f))
                        OutlinedTextField(state.maxYMm, { v -> viewModel.update { it.copy(maxYMm = filterDec(v)) } }, label = { Text("Max Y mm") }, singleLine = true, modifier = Modifier.weight(1f))
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(state.zUpMm, { v -> viewModel.update { it.copy(zUpMm = filterSignedDec(v)) } }, label = { Text("Z Up") }, singleLine = true, modifier = Modifier.weight(1f))
                        OutlinedTextField(state.zDownMm, { v -> viewModel.update { it.copy(zDownMm = filterSignedDec(v)) } }, label = { Text("Z Down") }, singleLine = true, modifier = Modifier.weight(1f))
                        OutlinedTextField(state.backlashX, { v -> viewModel.update { it.copy(backlashX = v.filter(Char::isDigit)) } }, label = { Text("BL X") }, singleLine = true, modifier = Modifier.weight(1f))
                        OutlinedTextField(state.backlashY, { v -> viewModel.update { it.copy(backlashY = v.filter(Char::isDigit)) } }, label = { Text("BL Y") }, singleLine = true, modifier = Modifier.weight(1f))
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(state.drawUs, { v -> viewModel.update { it.copy(drawUs = v.filter(Char::isDigit)) } }, label = { Text("Draw us") }, singleLine = true, modifier = Modifier.weight(1f))
                        OutlinedTextField(state.rapidUs, { v -> viewModel.update { it.copy(rapidUs = v.filter(Char::isDigit)) } }, label = { Text("Rapid us") }, singleLine = true, modifier = Modifier.weight(1f))
                    }
                    ToggleRow("Persist to NVS", state.persistNvs, viewModel::setPersistNvs)
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GlassOutlinedButton("Read", viewModel::refresh, enabled = state.connected, modifier = Modifier.weight(1f))
                        BrassPrimaryButton("Push", viewModel::push, enabled = state.canEdit, modifier = Modifier.weight(1f))
                    }
                }
            }
            item(key = "dev_adv") {
                PanelCard(
                    title = "Developer: Timing & Z Limits",
                    trailing = { IconButton(viewModel::toggleAdvanced) { Icon(if (state.showAdvanced) Icons.Default.ExpandLess else Icons.Default.ExpandMore, contentDescription = null, tint = c.brass) } }
                ) {
                    AnimatedVisibility(state.showAdvanced) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(state.zMinMm, { v -> viewModel.update { it.copy(zMinMm = filterSignedDec(v)) } }, label = { Text("Z Min") }, singleLine = true, modifier = Modifier.weight(1f))
                                OutlinedTextField(state.zMaxMm, { v -> viewModel.update { it.copy(zMaxMm = filterSignedDec(v)) } }, label = { Text("Z Max") }, singleLine = true, modifier = Modifier.weight(1f))
                            }
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(state.zDelayUs, { v -> viewModel.update { it.copy(zDelayUs = v.filter(Char::isDigit)) } }, label = { Text("Z us") }, singleLine = true, modifier = Modifier.weight(1f))
                                OutlinedTextField(state.penSettleMs, { v -> viewModel.update { it.copy(penSettleMs = v.filter(Char::isDigit)) } }, label = { Text("Settle ms") }, singleLine = true, modifier = Modifier.weight(1f))
                                OutlinedTextField(state.coilIdleTimeoutMs, { v -> viewModel.update { it.copy(coilIdleTimeoutMs = v.filter(Char::isDigit)) } }, label = { Text("Idle ms") }, singleLine = true, modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CalibrationCameraPreview(
    analysisEnabled: Boolean,
    bedWidthMm: Double,
    bedHeightMm: Double,
    onFrame: (Map<CalCorner, Pt2D>, Int, Int, Pt2D?) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val executor = remember { Executors.newSingleThreadExecutor() }
    val reader = remember { BarcodeReader() }
    val disposed = remember { AtomicBoolean(false) }
    val analysisFlag = remember { AtomicBoolean(analysisEnabled) }
    analysisFlag.set(analysisEnabled)
    val bedWRef = remember { AtomicReference(bedWidthMm) }
    val bedHRef = remember { AtomicReference(bedHeightMm) }
    bedWRef.set(bedWidthMm)
    bedHRef.set(bedHeightMm)
    val boundProvider = remember { AtomicReference<ProcessCameraProvider?>(null) }
    val boundPreview = remember { AtomicReference<Preview?>(null) }
    val boundAnalysis = remember { AtomicReference<ImageAnalysis?>(null) }
    val prevPaperLum = remember { AtomicReference<IntArray?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            disposed.set(true)
            val p = boundProvider.getAndSet(null)
            val useCases = listOfNotNull(boundPreview.getAndSet(null), boundAnalysis.getAndSet(null)).toTypedArray()
            if (p != null && useCases.isNotEmpty()) runCatching { p.unbind(*useCases) }
            executor.shutdown()
        }
    }

    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { ctx ->
            val view = PreviewView(ctx)
            val future = ProcessCameraProvider.getInstance(ctx)
            future.addListener({
                if (disposed.get()) return@addListener
                val provider = runCatching { future.get() }.getOrNull() ?: return@addListener
                val preview = Preview.Builder().build().apply { surfaceProvider = view.surfaceProvider }
                val analysis = ImageAnalysis.Builder().setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
                analysis.setAnalyzer(executor) { proxy ->
                    if (!analysisFlag.get()) {
                        proxy.close()
                        return@setAnalyzer
                    }
                    var detected: Map<CalCorner, Pt2D> = emptyMap()
                    var spanW = 120; var spanH = 120; var tip: Pt2D? = null
                    proxy.use { img ->
                        if (disposed.get()) return@use
                        val map = HashMap<CalCorner, Pt2D>()
                        for (res in reader.read(img)) {
                            val parsed = res.text?.let(CalibrationQrParser::parse) ?: continue
                            val pos = res.position
                            val cx = (pos.topLeft.x + pos.topRight.x + pos.bottomRight.x + pos.bottomLeft.x) / 4.0
                            val cy = (pos.topLeft.y + pos.topRight.y + pos.bottomRight.y + pos.bottomLeft.y) / 4.0
                            map[parsed.corner] = Pt2D(cx, cy)
                            spanW = parsed.spanWidthMm; spanH = parsed.spanHeightMm
                        }
                        detected = map
                        val tl = map[CalCorner.TL]; val tr = map[CalCorner.TR]; val br = map[CalCorner.BR]; val bl = map[CalCorner.BL]
                        if (tl != null && tr != null && br != null && bl != null) {
                            val bedW = bedWRef.get().coerceAtLeast(10.0)
                            val bedH = bedHRef.get().coerceAtLeast(10.0)
                            val bedCorners = CameraCalibrationMath.markerBedCorners(spanW.toDouble(), spanH.toDouble(), bedW, bedH)
                            val h = CameraCalibrationMath.computeHomography(listOf(tl, tr, br, bl), bedCorners)
                            val invH = CameraCalibrationMath.computeHomography(bedCorners, listOf(tl, tr, br, bl))
                            if (h != null && invH != null) {
                                val rot = img.imageInfo.rotationDegrees
                                val yPlane = img.planes[0]
                                val buf = yPlane.buffer
                                val rs = yPlane.rowStride
                                val ps = yPlane.pixelStride
                                val gw = 40; val gh = 40
                                val curGrid = IntArray(gw * gh)
                                val prevGrid = prevPaperLum.get()
                                val uprightW = if (rot == 90 || rot == 270) img.height else img.width
                                val uprightH = if (rot == 90 || rot == 270) img.width else img.height
                                var bestScore = -1f
                                var bestUx = 0.0; var bestUy = 0.0
                                for (gy in 0 until gh) {
                                    val bedY = 3.0 + (gy.toDouble() / (gh - 1)) * (bedH - 6.0)
                                    for (gx in 0 until gw) {
                                        val bedX = 3.0 + (gx.toDouble() / (gw - 1)) * (bedW - 6.0)
                                        val up = invH.project(bedX, bedY) ?: continue
                                        if (up.x < 0.0 || up.x >= uprightW || up.y < 0.0 || up.y >= uprightH) continue
                                        val sp = CameraCalibrationMath.sensorToUpright(up.x, up.y, uprightW, uprightH, (360 - rot) % 360)
                                        val sx = sp.x.toInt().coerceIn(0, img.width - 1)
                                        val sy = sp.y.toInt().coerceIn(0, img.height - 1)
                                        val idx = sy * rs + sx * ps
                                        if (idx in 0 until buf.limit()) {
                                            val lum = buf.get(idx).toInt() and 0xFF
                                            val gIdx = gy * gw + gx
                                            curGrid[gIdx] = lum
                                            if (prevGrid != null) {
                                                val delta = abs(lum - prevGrid[gIdx])
                                                val darkness = (255 - lum).coerceAtLeast(0)
                                                if (delta > 16 && darkness > 30) {
                                                    val score = delta * 2.0f + darkness * 0.25f
                                                    if (score > bestScore) { bestScore = score; bestUx = up.x; bestUy = up.y }
                                                }
                                            }
                                        }
                                    }
                                }
                                prevPaperLum.set(curGrid)
                                if (bestScore > 0f) tip = Pt2D(bestUx, bestUy)
                            }
                        } else {
                            prevPaperLum.set(null)
                        }
                    }
                    if (!disposed.get()) {
                        ContextCompat.getMainExecutor(context).execute { if (!disposed.get()) onFrame(detected, spanW, spanH, tip) }
                    }
                }
                boundProvider.set(provider); boundPreview.set(preview); boundAnalysis.set(analysis)
                runCatching {
                    provider.unbindAll()
                    provider.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
                }
            }, ContextCompat.getMainExecutor(ctx))
            view
        }
    )
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

private fun filterDec(v: String) = v.filter { it.isDigit() || it == '.' }
private fun filterSignedDec(v: String) = v.filter { it.isDigit() || it == '.' || it == '-' }