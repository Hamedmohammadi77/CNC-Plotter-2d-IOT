package com.plotter.app.ui.panels.control

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.plotter.engine.BedBounds
import com.plotter.engine.CompiledPlotJob
import com.plotter.engine.DiagnosticPatternRegistry
import com.plotter.engine.ParamValues
import com.plotter.engine.VectorCompiler
import com.plotter.protocol.ConfigPayload
import com.plotter.protocol.JogFlags
import com.plotter.protocol.JogPayload
import com.plotter.protocol.ProtocolContract
import com.plotter.protocol.StatusFlags
import com.plotter.protocol.SystemAction
import com.plotter.protocol.SystemState
import com.plotter.simulator.VirtualStroke
import com.plotter.transport.ConnectionStatus
import com.plotter.transport.PlotterSessionManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class ControlViewModel(
    private val session: PlotterSessionManager
) : ViewModel() {
    private val _state = MutableStateFlow(ControlState())
    val state: StateFlow<ControlState> = _state.asStateFlow()

    val toolhead: StateFlow<ToolheadPos> = session.state
        .map { s ->
            val t = s.telemetry
            val flags = t?.statusFlags ?: 0
            ToolheadPos(
                xMm = (t?.currentX ?: 0) / 100f,
                yMm = (t?.currentY ?: 0) / 100f,
                zMm = (t?.currentZ ?: ProtocolContract.DEFAULT_Z_UP_POS) / 100f,
                penDown = (flags and StatusFlags.PEN_DOWN) != 0
            )
        }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ToolheadPos())

    val inkStrokes: StateFlow<List<VirtualStroke>> = session.inkStrokes

    private var compiledPreview: CompiledPlotJob? = null
    private var activeConfig: ConfigPayload = ConfigPayload.default()

    init {
        rebuildPreview()
        viewModelScope.launch {
            session.state.collect { s ->
                val cfg = s.configReport?.config
                val cfgChanged = cfg != null && cfg != activeConfig
                if (cfg != null) {
                    activeConfig = cfg
                }
                _state.update {
                    it.copy(
                        connected = s.connectionStatus == ConnectionStatus.Connected,
                        systemState = s.telemetry?.state ?: SystemState.IDLE,
                        bedMaxXMm = activeConfig.maxTravelX / 100f,
                        bedMaxYMm = activeConfig.maxTravelY / 100f
                    )
                }
                if (cfgChanged) {
                    rebuildPreview()
                }
            }
        }
        viewModelScope.launch {
            session.streamState.collect { phase ->
                _state.update { it.copy(streamPhase = phase) }
            }
        }
    }

    fun onAction(action: ControlAction) {
        when (action) {
            is ControlAction.Jog -> sendJog(action)
            is ControlAction.SetJogStepSize -> _state.update { it.copy(jogStepSize = action.steps) }
            is ControlAction.SetJogDelayUs -> _state.update {
                it.copy(jogDelayUs = action.delayUs.coerceIn(ProtocolContract.MIN_STEP_DELAY_US, 4000))
            }
            is ControlAction.SetBypassSoftLimits -> _state.update { it.copy(bypassSoftLimits = action.enabled) }
            ControlAction.PenUp -> sendSystemCmd(SystemAction.PEN_UP, 0, "Pen UP")
            ControlAction.PenDown -> sendSystemCmd(SystemAction.PEN_DOWN, 0, "Pen DOWN")
            is ControlAction.SetZero -> sendSystemCmd(SystemAction.SET_ZERO, action.mask, "Set Zero")
            is ControlAction.Home -> sendSystemCmd(SystemAction.HOME, if (action.includeZ) 1 else 0, "Home")
            ControlAction.Deenergize -> sendSystemCmd(SystemAction.DEENERGIZE, 0, "Coils OFF")
            is ControlAction.PlayJingle -> sendSystemCmd(SystemAction.PLAY_JINGLE, action.melodyId, "Play Jingle #${action.melodyId}")
            is ControlAction.SelectPattern -> {
                _state.update { it.copy(selectedPatternId = action.id, patternParams = ParamValues()) }
                rebuildPreview()
            }
            is ControlAction.UpdateParam -> {
                _state.update { it.copy(patternParams = it.patternParams.with(action.key, action.value)) }
                rebuildPreview()
            }
            is ControlAction.SetDryRun -> _state.update { it.copy(dryRunMode = action.enabled) }
            ControlAction.StartSelectedPattern -> startSelectedPattern()
            ControlAction.PauseStream -> sendSystemCmd(SystemAction.PAUSE, 0, "Pause")
            ControlAction.ResumeStream -> sendSystemCmd(SystemAction.RESUME, 0, "Resume")
            ControlAction.AbortStream -> viewModelScope.launch {
                session.abortPausedJob()
                _state.update { it.copy(commandBanner = "Job aborted and returned to IDLE") }
            }
            is ControlAction.SetShowPlanned -> _state.update { it.copy(showPlannedOverlay = action.enabled) }
            is ControlAction.SetShowTravel -> _state.update { it.copy(showTravelLines = action.enabled) }
            ControlAction.ClearVirtualPaper -> viewModelScope.launch {
                session.simulatorTransport.clearVirtualPaper()
                _state.update { it.copy(commandBanner = "Virtual ink cleared") }
            }
        }
    }

    private fun rebuildPreview() {
        val s = _state.value
        val plugin = DiagnosticPatternRegistry.generatorById(s.selectedPatternId)
            ?: DiagnosticPatternRegistry.generators.first()
        val bed = BedBounds.fromConfig(activeConfig)
        val doc = plugin.generate(bed, s.patternParams)
        val job = VectorCompiler.compile(doc, activeConfig)
        compiledPreview = job
        _state.update {
            it.copy(
                previewDocument = doc,
                previewStats = job.stats
            )
        }
    }

    private fun startSelectedPattern() {
        val job = compiledPreview ?: return
        val s = _state.value
        session.startStream(job.document.name, job.motions, dryRun = s.dryRunMode)
        _state.update {
            it.copy(
                commandBanner = if (s.dryRunMode) {
                    "Started DRY-RUN: ${job.document.name}"
                } else {
                    "Streaming: ${job.document.name} (${job.motions.size} pkts)"
                }
            )
        }
    }

    private fun sendJog(action: ControlAction.Jog) {
        val s = _state.value
        val flags = if (s.bypassSoftLimits) JogFlags.BYPASS_LIMITS else 0
        val payload = JogPayload(
            stepDelta = s.jogStepSize * action.direction,
            stepDelayUs = s.jogDelayUs,
            axis = action.axis,
            flags = flags
        )
        viewModelScope.launch {
            val ack = session.sendJog(payload)
            _state.update {
                it.copy(
                    commandBanner = ack?.let { a -> "JOG ${action.axis.name}: ${a.errorCode.name}" }
                        ?: "JOG failed (not connected)"
                )
            }
        }
    }

    private fun sendSystemCmd(action: SystemAction, param: Int, label: String) {
        viewModelScope.launch {
            val ack = session.sendSystem(action, param)
            _state.update {
                it.copy(
                    commandBanner = ack?.let { a -> "$label: ${a.errorCode.name} (${a.state.name})" }
                        ?: "$label failed (not connected)"
                )
            }
        }
    }
}