package com.plotter.app.ui.features.calibration

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.plotter.app.ui.theme.DeveloperPreferences
import com.plotter.engine.CalibrationSquarePattern
import com.plotter.engine.CameraCalibrationMath
import com.plotter.engine.DiagnosticPatternRegistry
import com.plotter.engine.Homography3x3
import com.plotter.engine.Point2D
import com.plotter.engine.Pt2D
import com.plotter.protocol.BacklashMode
import com.plotter.protocol.CalCorner
import com.plotter.protocol.CalProbeMode
import com.plotter.protocol.ConfigFlags
import com.plotter.protocol.ConfigPayload
import com.plotter.protocol.ConfigReportPayload
import com.plotter.protocol.ErrorCode
import com.plotter.protocol.SystemState
import com.plotter.transport.ConnectionStatus
import com.plotter.transport.PlotterSessionManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

sealed interface ProbeTickOutcome {
    data object WaitingMotor : ProbeTickOutcome
    data object SendNextStep : ProbeTickOutcome
    data class StallCompleted(
        val isY: Boolean,
        val safeMaxMm: Float,
        val stepsPerMmX100: Int?,
        val updatesMaxTravel: Boolean = true
    ) : ProbeTickOutcome
    data class BacklashCompleted(val isY: Boolean, val backlashSteps: Int) : ProbeTickOutcome
}

class CalibrationProbeTracker {
    var mode: CalProbeMode = CalProbeMode.POS_X
        private set
    var nextExpectedCalSeq: Int = 1
        private set
    var stepSent: Boolean = false
        private set
    var lastAnchorTipMm: Pt2D? = null
        private set
    private val displacements = ArrayList<Float>()
    private val stepCounts = ArrayList<Int>()
    private val reversalDeltas = ArrayList<Float>()

    val stepCount: Int
        get() = if (mode == CalProbeMode.BACKLASH_X || mode == CalProbeMode.BACKLASH_Y) reversalDeltas.size else displacements.size

    fun start(probeMode: CalProbeMode) {
        mode = probeMode
        nextExpectedCalSeq = 1
        stepSent = false
        lastAnchorTipMm = null
        displacements.clear()
        stepCounts.clear()
        reversalDeltas.clear()
    }

    fun onSample(tipMm: Pt2D, currentCalSeq: Int, currentSpmX100: Int, forceStepReady: Boolean): ProbeTickOutcome {
        if (!stepSent || lastAnchorTipMm == null) {
            lastAnchorTipMm = tipMm
            stepSent = true
            nextExpectedCalSeq = currentCalSeq + 1
            return ProbeTickOutcome.SendNextStep
        }
        if (currentCalSeq < nextExpectedCalSeq && !forceStepReady) {
            return ProbeTickOutcome.WaitingMotor
        }
        val prev = lastAnchorTipMm!!
        val curCoord = CameraCalibrationMath.probeTargetCoordMm(mode, tipMm)
        val prevCoord = CameraCalibrationMath.probeTargetCoordMm(mode, prev)
        val dist = abs((curCoord - prevCoord).toFloat())
        lastAnchorTipMm = tipMm

        if (mode == CalProbeMode.BACKLASH_X || mode == CalProbeMode.BACKLASH_Y) {
            reversalDeltas.add(dist)
            // Step 0 preloads direction; steps 1..3 are guaranteed reversals of 64 half-steps each.
            if (reversalDeltas.size >= 4) {
                val avgMeasuredMm = (reversalDeltas[1] + reversalDeltas[2] + reversalDeltas[3]) / 3f
                val expectedMm = 64f / (currentSpmX100 / 100f).coerceAtLeast(1f)
                val blSteps = CameraCalibrationMath.estimateSymmetricBacklashSteps(expectedMm, avgMeasuredMm, currentSpmX100)
                return ProbeTickOutcome.BacklashCompleted(mode == CalProbeMode.BACKLASH_Y, blSteps)
            }
            nextExpectedCalSeq = currentCalSeq + 1
            return ProbeTickOutcome.SendNextStep
        }

        displacements.add(dist)
        stepCounts.add(32)
        if (CameraCalibrationMath.detectStallIndex(displacements) != null) {
            val updatesMax = mode == CalProbeMode.POS_X || mode == CalProbeMode.POS_Y
            val safeMax = CameraCalibrationMath.safeTravelMaxMm(curCoord.toFloat().coerceAtLeast(10f), 2.0f)
            val spm = CameraCalibrationMath.estimateStepsPerMmX100(stepCounts, displacements)
            val isY = mode == CalProbeMode.POS_Y || mode == CalProbeMode.NEG_Y
            return ProbeTickOutcome.StallCompleted(isY, safeMax, spm, updatesMax)
        }
        nextExpectedCalSeq = currentCalSeq + 1
        return ProbeTickOutcome.SendNextStep
    }
}

@Immutable
data class CalibrationState(
    val connected: Boolean = false,
    val developerMode: Boolean = false,
    val canEdit: Boolean = false,
    val featureFlags: Int = 0,
    val bootIdHex: String = "-",
    val wizardActive: Boolean = false,
    val activeProbeMode: CalProbeMode = CalProbeMode.POS_X,
    val markersVisible: Boolean = false,
    val markersLostHeld: Boolean = false,
    val manualFallbackActive: Boolean = false,
    val manualTapCount: Int = 0,
    val manualCornerList: List<Pt2D> = emptyList(),
    val detectedCornersCount: Int = 0,
    val wizardStatus: String = "Point phone at the 4 CAL| corner QR markers outside bed.",
    val calibrationSummary: String? = null,
    val measuredMaxXMm: Float? = null,
    val measuredMaxYMm: Float? = null,
    val estimatedBacklashX: Int? = null,
    val estimatedBacklashY: Int? = null,
    val inkDiffSummary: String? = null,
    val axisInvertMask: Int = 0,
    val backlashMode: BacklashMode = BacklashMode.FIRMWARE,
    val backlashX: String = ConfigPayload.default().backlashStepsX.toString(),
    val backlashY: String = ConfigPayload.default().backlashStepsY.toString(),
    val stepsXMm: String = formatFixed(ConfigPayload.default().stepsPerMmXX100),
    val stepsYMm: String = formatFixed(ConfigPayload.default().stepsPerMmYX100),
    val stepsZMm: String = formatFixed(ConfigPayload.default().stepsPerMmZX100),
    val maxXMm: String = formatFixed(ConfigPayload.default().maxTravelX),
    val maxYMm: String = formatFixed(ConfigPayload.default().maxTravelY),
    val zUpMm: String = formatFixed(ConfigPayload.default().zUpPos.toInt()),
    val zDownMm: String = formatFixed(ConfigPayload.default().zDownPos.toInt()),
    val zMinMm: String = formatFixed(ConfigPayload.default().zMinPos.toInt()),
    val zMaxMm: String = formatFixed(ConfigPayload.default().zMaxPos.toInt()),
    val drawUs: String = ConfigPayload.default().defaultDrawDelayUs.toString(),
    val rapidUs: String = ConfigPayload.default().defaultRapidDelayUs.toString(),
    val zDelayUs: String = ConfigPayload.default().defaultZDelayUs.toString(),
    val penSettleMs: String = ConfigPayload.default().penSettleMs.toString(),
    val coilIdleTimeoutMs: String = ConfigPayload.default().coilIdleTimeoutMs.toString(),
    val showAdvanced: Boolean = false,
    val expectedMm: String = "50",
    val measuredXMm: String = "",
    val measuredYMm: String = "",
    val persistNvs: Boolean = true,
    val banner: String? = null
)

class CalibrationViewModel(
    private val session: PlotterSessionManager,
    private val developerPreferences: DeveloperPreferences
) : ViewModel() {
    private val _state = MutableStateFlow(CalibrationState())
    val state: StateFlow<CalibrationState> = _state.asStateFlow()
    private val tracker = CalibrationProbeTracker()
    private var loadedBoot: Long? = null
    private var forceApplyNextConfigReport = false
    private var waitingStepAck = false
    private var stepDispatchedAtMs = 0L
    private var manualCorners: Map<CalCorner, Pt2D> = emptyMap()
    private var manualOrder = ArrayList<Pt2D>()
    private var manualSpanW = 120
    private var manualSpanH = 120

    init {
        viewModelScope.launch { developerPreferences.developerModeFlow.collect { dev -> _state.update { it.copy(developerMode = dev) } } }
        viewModelScope.launch {
            session.state.collect { s ->
                val connected = s.connectionStatus == ConnectionStatus.Connected
                val st = s.telemetry?.state ?: SystemState.IDLE
                val report = s.configReport
                val toApply = report?.takeIf { loadedBoot != it.bootId || forceApplyNextConfigReport }
                if (toApply != null) {
                    loadedBoot = toApply.bootId
                    forceApplyNextConfigReport = false
                }
                _state.update { cur ->
                    val base = cur.copy(connected = connected, canEdit = connected && (st == SystemState.IDLE || st == SystemState.HOLD_PAUSED))
                    if (toApply != null) base.applyReport(toApply) else base
                }
            }
        }
    }

    fun toggleAxis(bit: Int) = _state.update { it.copy(axisInvertMask = it.axisInvertMask xor bit) }
    fun setBacklashMode(mode: BacklashMode) = _state.update { it.copy(backlashMode = mode) }
    fun setPersistNvs(v: Boolean) = _state.update { it.copy(persistNvs = v) }
    fun toggleAdvanced() = _state.update { it.copy(showAdvanced = !it.showAdvanced) }
    fun update(fn: (CalibrationState) -> CalibrationState) = _state.update(fn)

    fun toggleManualFallback() {
        manualCorners = emptyMap()
        manualOrder.clear()
        _state.update {
            val next = !it.manualFallbackActive
            it.copy(
                manualFallbackActive = next,
                manualTapCount = 0,
                manualCornerList = emptyList(),
                detectedCornersCount = 0,
                markersVisible = false,
                wizardStatus = if (next) "Tap 4 bed corners in preview: TL, TR, BR, BL." else "Point phone at the 4 CAL| corner QR markers outside bed."
            )
        }
    }

    fun onManualPreviewTap(pt: Pt2D) {
        if (!_state.value.manualFallbackActive) return
        if (manualOrder.size < 4) {
            manualOrder.add(pt)
            if (manualOrder.size == 4) {
                if (!CameraCalibrationMath.isConvexQuad(manualOrder)) {
                    manualOrder.clear()
                    manualCorners = emptyMap()
                    _state.update {
                        it.copy(
                            manualTapCount = 0,
                            manualCornerList = emptyList(),
                            detectedCornersCount = 0,
                            markersVisible = false,
                            wizardStatus = "Corners must form a convex quad in TL, TR, BR, BL order. Tap again."
                        )
                    }
                    return
                }
                val map = mapOf(
                    CalCorner.TL to manualOrder[0],
                    CalCorner.TR to manualOrder[1],
                    CalCorner.BR to manualOrder[2],
                    CalCorner.BL to manualOrder[3]
                )
                setManualCorners(map)
            } else {
                _state.update {
                    it.copy(
                        manualTapCount = manualOrder.size,
                        manualCornerList = manualOrder.toList(),
                        detectedCornersCount = manualOrder.size,
                        markersVisible = false,
                        wizardStatus = "Tap corner ${manualOrder.size + 1}/4."
                    )
                }
            }
        } else if (_state.value.wizardActive) {
            onManualTipTap(pt)
        }
    }

    fun setManualCorners(corners: Map<CalCorner, Pt2D>, spanW: Int = 120, spanH: Int = 120) {
        manualCorners = corners
        manualSpanW = spanW
        manualSpanH = spanH
        manualOrder = ArrayList(listOfNotNull(corners[CalCorner.TL], corners[CalCorner.TR], corners[CalCorner.BR], corners[CalCorner.BL]))
        _state.update {
            it.copy(
                detectedCornersCount = corners.size,
                manualTapCount = corners.size,
                manualCornerList = manualOrder.toList(),
                markersVisible = corners.size == 4,
                wizardStatus = if (corners.size == 4) "4 manual corners locked. Start a probe and tap pen tip after each step." else "Tap corner ${corners.size + 1}/4."
            )
        }
    }

    fun onManualTipTap(tipPx: Pt2D) {
        if (!_state.value.manualFallbackActive || manualCorners.size != 4) return
        onFrameCornersAndTip(manualCorners, manualSpanW, manualSpanH, tipPx)
    }

    fun startCameraProbe(mode: CalProbeMode = CalProbeMode.POS_X) {
        tracker.start(mode)
        waitingStepAck = false
        stepDispatchedAtMs = 0L
        viewModelScope.launch {
            session.setDebugTelemetry(true)
            val ack = session.calBegin(mode)
            if (ack?.errorCode == ErrorCode.NONE) {
                _state.update {
                    it.copy(
                        wizardActive = true,
                        activeProbeMode = mode,
                        markersLostHeld = false,
                        wizardStatus = "Probing ${mode.name}... keep 4 markers visible."
                    )
                }
            } else {
                session.setDebugTelemetry(false)
                _state.update { it.copy(banner = "CAL_BEGIN failed: ${ack?.errorCode?.name ?: "not connected"}") }
            }
        }
    }

    fun abortCameraProbe() {
        waitingStepAck = false
        viewModelScope.launch {
            session.calAbort()
            session.setDebugTelemetry(false)
            _state.update { it.copy(wizardActive = false, markersLostHeld = false, wizardStatus = "Calibration aborted.") }
        }
    }

    fun onFrameCornersAndTip(corners: Map<CalCorner, Pt2D>, spanW: Int, spanH: Int, tipPx: Pt2D?) {
        _state.update { it.copy(detectedCornersCount = corners.size, markersVisible = corners.size == 4) }
        if (!_state.value.wizardActive) return
        if (corners.size < 4) {
            if (!_state.value.markersLostHeld) {
                _state.update { it.copy(markersLostHeld = true, wizardStatus = "Markers lost - holding probe safely...") }
                viewModelScope.launch { session.calStepDone(holdMarkersLost = true) }
            }
            return
        }
        if (_state.value.markersLostHeld) {
            _state.update { it.copy(markersLostHeld = false, wizardStatus = "Markers restored - continuing ${it.activeProbeMode.name}...") }
        }
        val tl = corners[CalCorner.TL] ?: return
        val tr = corners[CalCorner.TR] ?: return
        val br = corners[CalCorner.BR] ?: return
        val bl = corners[CalCorner.BL] ?: return
        if (!CameraCalibrationMath.isConvexQuad(listOf(tl, tr, br, bl))) return

        val bedW = (_state.value.maxXMm.toDoubleOrNull() ?: 100.0).coerceAtLeast(10.0)
        val bedH = (_state.value.maxYMm.toDoubleOrNull() ?: 100.0).coerceAtLeast(10.0)
        val h: Homography3x3 = CameraCalibrationMath.computeHomography(
            listOf(tl, tr, br, bl),
            CameraCalibrationMath.markerBedCorners(spanW.toDouble(), spanH.toDouble(), bedW, bedH)
        ) ?: return

        // Always fall back to last anchor when tipPx==null (stalled pen has zero frame delta)
        val tipMm = tipPx?.let { h.project(it.x, it.y) } ?: tracker.lastAnchorTipMm ?: return
        val currentCalSeq = session.state.value.debugTelemetry?.calStepSeq ?: 0
        val forceReady = _state.value.manualFallbackActive
        if (!forceReady && stepDispatchedAtMs > 0L && (System.currentTimeMillis() - stepDispatchedAtMs) >= 2500L) {
            _state.update { it.copy(wizardStatus = "Waiting for debug telemetry (calSeq=$currentCalSeq)...") }
        }
        val spmX100 = parseFixed(
            if (tracker.mode == CalProbeMode.BACKLASH_Y) _state.value.stepsYMm else _state.value.stepsXMm,
            ConfigPayload.default().stepsPerMmXX100, 100, 65535
        )
        when (val outcome = tracker.onSample(tipMm, currentCalSeq, spmX100, forceReady)) {
            ProbeTickOutcome.WaitingMotor -> Unit
            ProbeTickOutcome.SendNextStep -> {
                if (!waitingStepAck) {
                    waitingStepAck = true
                    stepDispatchedAtMs = System.currentTimeMillis()
                    viewModelScope.launch {
                        session.calStepDone(holdMarkersLost = false)
                        waitingStepAck = false
                        _state.update {
                            if (it.wizardActive) it.copy(markersLostHeld = false, wizardStatus = "Step ${tracker.stepCount + 1} active - waiting motor...")
                            else it
                        }
                    }
                }
            }
            is ProbeTickOutcome.BacklashCompleted -> {
                _state.update {
                    val nx = if (!outcome.isY) outcome.backlashSteps else it.estimatedBacklashX
                    val ny = if (outcome.isY) outcome.backlashSteps else it.estimatedBacklashY
                    val bx = if (!outcome.isY) outcome.backlashSteps.toString() else it.backlashX
                    val by = if (outcome.isY) outcome.backlashSteps.toString() else it.backlashY
                    it.copy(
                        wizardActive = false,
                        markersLostHeld = false,
                        estimatedBacklashX = nx,
                        estimatedBacklashY = ny,
                        backlashX = bx,
                        backlashY = by,
                        calibrationSummary = buildSummary(it.maxXMm, it.maxYMm, it.stepsXMm, it.stepsYMm, bx, by),
                        wizardStatus = "Backlash calibrated: ${outcome.backlashSteps} steps"
                    )
                }
                viewModelScope.launch { session.calAbort(); session.setDebugTelemetry(false) }
            }
            is ProbeTickOutcome.StallCompleted -> {
                _state.update {
                    val newMaxX = if (outcome.updatesMaxTravel && !outcome.isY) String.format(Locale.US, "%.2f", outcome.safeMaxMm) else it.maxXMm
                    val newMaxY = if (outcome.updatesMaxTravel && outcome.isY) String.format(Locale.US, "%.2f", outcome.safeMaxMm) else it.maxYMm
                    val newSpmX = if (!outcome.isY && outcome.stepsPerMmX100 != null) formatFixed(outcome.stepsPerMmX100) else it.stepsXMm
                    val newSpmY = if (outcome.isY && outcome.stepsPerMmX100 != null) formatFixed(outcome.stepsPerMmX100) else it.stepsYMm
                    val msg = if (outcome.updatesMaxTravel) {
                        String.format(Locale.US, "%s stall! Safe travel=%.1f mm", if (outcome.isY) "Y" else "X", outcome.safeMaxMm)
                    } else {
                        String.format(Locale.US, "%s negative stop detected (home limit).", if (outcome.isY) "Y" else "X")
                    }
                    it.copy(
                        wizardActive = false,
                        markersLostHeld = false,
                        measuredMaxXMm = if (outcome.updatesMaxTravel && !outcome.isY) outcome.safeMaxMm else it.measuredMaxXMm,
                        measuredMaxYMm = if (outcome.updatesMaxTravel && outcome.isY) outcome.safeMaxMm else it.measuredMaxYMm,
                        maxXMm = newMaxX,
                        maxYMm = newMaxY,
                        stepsXMm = newSpmX,
                        stepsYMm = newSpmY,
                        calibrationSummary = buildSummary(newMaxX, newMaxY, newSpmX, newSpmY, it.backlashX, it.backlashY),
                        wizardStatus = msg
                    )
                }
                viewModelScope.launch { session.calAbort(); session.setDebugTelemetry(false) }
            }
        }
    }

    private fun buildSummary(mx: String, my: String, sx: String, sy: String, bx: String, by: String): String =
        "Calibrated: X=$mx mm, Y=$my mm | st/mm=$sx / $sy | BL=$bx / $by"

    fun runInkDiffSelfCheck() {
        val cfg = session.state.value.configReport?.config ?: ConfigPayload.default()
        val bed = com.plotter.engine.BedBounds.fromConfig(cfg)
        val doc = CalibrationSquarePattern.generate(bed)
        val liveSegs = session.inkStrokes.value
            .filter { it.penDown }
            .map { Point2D(it.x1Mm, it.y1Mm) to Point2D(it.x2Mm, it.y2Mm) }
        val segs = if (liveSegs.isNotEmpty()) liveSegs else doc.polylines.flatMap { it.points.zipWithNext() }
        val r = CameraCalibrationMath.computeInkDiffFromStrokes(doc, segs, 24)
        val srcTag = if (liveSegs.isNotEmpty()) "live(${liveSegs.size})" else "ideal"
        _state.update {
            it.copy(inkDiffSummary = String.format(Locale.US, "[%s] F1=%.2f  P=%.2f  R=%.2f  err=%.2fmm", srcTag, r.f1, r.precision, r.recall, r.meanErrorMm))
        }
    }

    fun refresh() {
        viewModelScope.launch {
            val r = session.requestConfig()
            if (r != null) { loadedBoot = r.bootId; forceApplyNextConfigReport = false; _state.update { it.applyReport(r).copy(banner = "Config loaded") } }
            else _state.update { it.copy(banner = "CONFIG_GET timeout") }
        }
    }

    fun applyRuler() {
        val s = _state.value; val exp = s.expectedMm.toFloatOrNull() ?: return
        val curX = parseFixed(s.stepsXMm, ConfigPayload.default().stepsPerMmXX100, 1, 65535)
        val curY = parseFixed(s.stepsYMm, ConfigPayload.default().stepsPerMmYX100, 1, 65535)
        val nx = s.measuredXMm.toFloatOrNull()?.let { DiagnosticPatternRegistry.calculateCalibratedStepsPerMmX100(curX, exp, it) }
        val ny = s.measuredYMm.toFloatOrNull()?.let { DiagnosticPatternRegistry.calculateCalibratedStepsPerMmX100(curY, exp, it) }
        if (nx == null && ny == null) { _state.update { it.copy(banner = "Enter measured X and/or Y mm") }; return }
        _state.update { it.copy(stepsXMm = formatFixed(nx ?: curX), stepsYMm = formatFixed(ny ?: curY), banner = "Updated steps/mm") }
    }

    fun push() {
        val s = _state.value; val d = ConfigPayload.default()
        val zMin = parseFixed(s.zMinMm, d.zMinPos.toInt(), -32767, 32766)
        val zMax = parseFixed(s.zMaxMm, d.zMaxPos.toInt(), -32767, 32766).coerceAtLeast(zMin)
        val payload = d.copy(
            flags = ConfigFlags.APPLY_NOW or if (s.persistNvs) ConfigFlags.PERSIST_NVS else 0,
            backlashMode = s.backlashMode, axisInvertMask = s.axisInvertMask,
            backlashStepsX = s.backlashX.toIntOrNull()?.coerceIn(0, 65535) ?: d.backlashStepsX,
            backlashStepsY = s.backlashY.toIntOrNull()?.coerceIn(0, 65535) ?: d.backlashStepsY,
            stepsPerMmXX100 = parseFixed(s.stepsXMm, d.stepsPerMmXX100, 1, 65535),
            stepsPerMmYX100 = parseFixed(s.stepsYMm, d.stepsPerMmYX100, 1, 65535),
            stepsPerMmZX100 = parseFixed(s.stepsZMm, d.stepsPerMmZX100, 1, 65535),
            maxTravelX = parseFixed(s.maxXMm, d.maxTravelX, 100, 32766),
            maxTravelY = parseFixed(s.maxYMm, d.maxTravelY, 100, 32766),
            zUpPos = parseFixed(s.zUpMm, d.zUpPos.toInt(), zMin, zMax).toShort(),
            zDownPos = parseFixed(s.zDownMm, d.zDownPos.toInt(), zMin, zMax).toShort(),
            zMinPos = zMin.toShort(), zMaxPos = zMax.toShort(),
            defaultDrawDelayUs = s.drawUs.toIntOrNull()?.coerceIn(700, 65535) ?: d.defaultDrawDelayUs,
            defaultRapidDelayUs = s.rapidUs.toIntOrNull()?.coerceIn(700, 65535) ?: d.defaultRapidDelayUs,
            defaultZDelayUs = s.zDelayUs.toIntOrNull()?.coerceIn(700, 65535) ?: d.defaultZDelayUs,
            penSettleMs = s.penSettleMs.toIntOrNull()?.coerceIn(0, 65535) ?: d.penSettleMs,
            coilIdleTimeoutMs = s.coilIdleTimeoutMs.toIntOrNull()?.coerceIn(100, 2000) ?: d.coilIdleTimeoutMs
        )
        forceApplyNextConfigReport = true
        viewModelScope.launch {
            val ack = session.sendConfigSet(payload)
            if (ack?.errorCode != ErrorCode.NONE) forceApplyNextConfigReport = false
            _state.update { it.copy(banner = if (ack?.errorCode == ErrorCode.NONE) "Config applied & echoed" else "Rejected: ${ack?.errorCode?.name ?: "timeout"}") }
        }
    }

    private fun CalibrationState.applyReport(r: ConfigReportPayload): CalibrationState {
        val c = r.config
        return copy(
            featureFlags = r.featureFlags, bootIdHex = "0x${r.bootId.toString(16).uppercase()}",
            axisInvertMask = c.axisInvertMask, backlashMode = c.backlashMode,
            backlashX = c.backlashStepsX.toString(), backlashY = c.backlashStepsY.toString(),
            stepsXMm = formatFixed(c.stepsPerMmXX100), stepsYMm = formatFixed(c.stepsPerMmYX100), stepsZMm = formatFixed(c.stepsPerMmZX100),
            maxXMm = formatFixed(c.maxTravelX), maxYMm = formatFixed(c.maxTravelY),
            zUpMm = formatFixed(c.zUpPos.toInt()), zDownMm = formatFixed(c.zDownPos.toInt()),
            zMinMm = formatFixed(c.zMinPos.toInt()), zMaxMm = formatFixed(c.zMaxPos.toInt()),
            drawUs = c.defaultDrawDelayUs.toString(), rapidUs = c.defaultRapidDelayUs.toString(),
            zDelayUs = c.defaultZDelayUs.toString(), penSettleMs = c.penSettleMs.toString(), coilIdleTimeoutMs = c.coilIdleTimeoutMs.toString()
        )
    }
}

private fun formatFixed(valueX100: Int): String = String.format(Locale.US, "%.2f", valueX100 / 100.0)
private fun parseFixed(text: String, fallback: Int, minVal: Int, maxVal: Int): Int =
    ((text.toDoubleOrNull() ?: return fallback) * 100.0).roundToInt().coerceIn(minVal, maxVal)
