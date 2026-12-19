package com.plotter.app.ui.features.live

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.plotter.app.ui.components.ToolheadPos
import com.plotter.app.ui.features.studio.StudioCompiler
import com.plotter.app.ui.features.studio.StudioDraftHolder
import com.plotter.engine.VectorDocument
import com.plotter.protocol.ConfigPayload
import com.plotter.protocol.JogFlags
import com.plotter.protocol.JogPayload
import com.plotter.protocol.PlotterAxis
import com.plotter.protocol.ProtocolContract
import com.plotter.protocol.StatusFlags
import com.plotter.protocol.SystemAction
import com.plotter.protocol.SystemState
import com.plotter.transport.ConnectionStatus
import com.plotter.transport.LiveStroke
import com.plotter.transport.PlotterSessionManager
import com.plotter.transport.StreamPhase
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Immutable
data class LiveState(
    val connected: Boolean = false,
    val systemState: SystemState = SystemState.IDLE,
    val bedMaxXMm: Float = 100f,
    val bedMaxYMm: Float = 100f,
    val jogStepSize: Int = 65,
    val jogDelayUs: Int = 1000,
    val bypassSoftLimits: Boolean = false,
    val showPlanned: Boolean = true,
    val showTravel: Boolean = true,
    val plannedDocument: VectorDocument? = null,
    val streamPhase: StreamPhase = StreamPhase.Idle,
    val banner: String? = null
)

sealed interface LiveAction {
    data class Jog(val axis: PlotterAxis, val dir: Int) : LiveAction
    data class SetJogStepSize(val steps: Int) : LiveAction
    data class SetJogDelayUs(val delayUs: Int) : LiveAction
    data class SetBypassLimits(val enabled: Boolean) : LiveAction
    data class SetShowPlanned(val enabled: Boolean) : LiveAction
    data class SetShowTravel(val enabled: Boolean) : LiveAction
    data object PenUp : LiveAction
    data object PenDown : LiveAction
    data class SetZero(val mask: Int) : LiveAction
    data class Home(val includeZ: Boolean) : LiveAction
    data object Deenergize : LiveAction
    data class PlayJingle(val id: Int) : LiveAction
    data object Pause : LiveAction
    data object Resume : LiveAction
    data object Abort : LiveAction
    data object ClearInk : LiveAction
}

class LiveViewModel(
    private val session: PlotterSessionManager,
    private val draftHolder: StudioDraftHolder,
    private val computeDispatcher: CoroutineDispatcher = Dispatchers.Default
) : ViewModel() {
    private val _state = MutableStateFlow(LiveState())
    val state: StateFlow<LiveState> = _state.asStateFlow()

    val toolhead: StateFlow<ToolheadPos> = session.state
        .map { s ->
            val t = s.telemetry
            ToolheadPos(
                xMm = (t?.currentX ?: 0) / 100f,
                yMm = (t?.currentY ?: 0) / 100f,
                zMm = (t?.currentZ ?: ProtocolContract.DEFAULT_Z_UP_POS) / 100f,
                penDown = ((t?.statusFlags ?: 0) and StatusFlags.PEN_DOWN) != 0
            )
        }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ToolheadPos())

    val inkStrokes: StateFlow<List<LiveStroke>> = session.inkStrokes

    private var activeConfig: ConfigPayload = ConfigPayload.default()
    private var overlayJob: Job? = null

    init {
        ensureOverlayCompiled(debounceMs = 0L)
        viewModelScope.launch {
            session.state.collect { s ->
                s.configReport?.config?.let { cfg ->
                    if (cfg != activeConfig) {
                        activeConfig = cfg
                        ensureOverlayCompiled(debounceMs = 150L)
                    }
                }
                _state.update {
                    it.copy(
                        connected = s.connectionStatus == ConnectionStatus.Connected,
                        systemState = s.telemetry?.state ?: SystemState.IDLE,
                        bedMaxXMm = activeConfig.maxTravelX / 100f,
                        bedMaxYMm = activeConfig.maxTravelY / 100f
                    )
                }
            }
        }
        viewModelScope.launch {
            draftHolder.compiled.collect { cached ->
                if (cached != null && cached.config == activeConfig) {
                    overlayJob?.cancel()
                    _state.update { it.copy(plannedDocument = cached.result.job.document) }
                }
            }
        }
        viewModelScope.launch {
            session.streamState.collect { phase ->
                _state.update { it.copy(streamPhase = phase) }
            }
        }
    }

    fun onAction(action: LiveAction) {
        when (action) {
            is LiveAction.Jog -> {
                val s = _state.value
                viewModelScope.launch {
                    val ack = session.sendJog(
                        JogPayload(
                            stepDelta = s.jogStepSize * action.dir,
                            stepDelayUs = s.jogDelayUs,
                            axis = action.axis,
                            flags = if (s.bypassSoftLimits) JogFlags.BYPASS_LIMITS else 0
                        )
                    )
                    _state.update { it.copy(banner = ack?.let { a -> "JOG ${action.axis.name}: ${a.errorCode.name}" } ?: "Not connected") }
                }
            }
            is LiveAction.SetJogStepSize -> _state.update { it.copy(jogStepSize = action.steps) }
            is LiveAction.SetJogDelayUs -> _state.update { it.copy(jogDelayUs = action.delayUs.coerceIn(ProtocolContract.MIN_STEP_DELAY_US, 4000)) }
            is LiveAction.SetBypassLimits -> _state.update { it.copy(bypassSoftLimits = action.enabled) }
            is LiveAction.SetShowPlanned -> _state.update { it.copy(showPlanned = action.enabled) }
            is LiveAction.SetShowTravel -> _state.update { it.copy(showTravel = action.enabled) }
            LiveAction.PenUp -> sendSys(SystemAction.PEN_UP, 0, "Pen UP")
            LiveAction.PenDown -> sendSys(SystemAction.PEN_DOWN, 0, "Pen DOWN")
            is LiveAction.SetZero -> sendSys(SystemAction.SET_ZERO, action.mask, "Set Zero")
            is LiveAction.Home -> sendSys(SystemAction.HOME, if (action.includeZ) 1 else 0, "Home")
            LiveAction.Deenergize -> sendSys(SystemAction.DEENERGIZE, 0, "Coils OFF")
            is LiveAction.PlayJingle -> sendSys(SystemAction.PLAY_JINGLE, action.id, "Jingle #${action.id}")
            LiveAction.Pause -> sendSys(SystemAction.PAUSE, 0, "Pause")
            LiveAction.Resume -> sendSys(SystemAction.RESUME, 0, "Resume")
            LiveAction.Abort -> viewModelScope.launch {
                session.abortPausedJob()
                _state.update { it.copy(banner = "Job aborted") }
            }
            LiveAction.ClearInk -> {
                session.clearInk()
                _state.update { it.copy(banner = "Live ink cleared") }
            }
        }
    }

    private fun ensureOverlayCompiled(debounceMs: Long) {
        val cfg = activeConfig
        val initialDraft = draftHolder.draft.value
        val cachedNow = draftHolder.compiled.value
        if (cachedNow != null && cachedNow.draft == initialDraft && cachedNow.config == cfg) {
            _state.update { it.copy(plannedDocument = cachedNow.result.job.document) }
            return
        }
        overlayJob?.cancel()
        overlayJob = viewModelScope.launch {
            if (debounceMs > 0L) delay(debounceMs)
            val d = draftHolder.draft.value
            val cachedAfter = draftHolder.compiled.value
            if (cachedAfter != null && cachedAfter.draft == d && cachedAfter.config == cfg) {
                _state.update { it.copy(plannedDocument = cachedAfter.result.job.document) }
                return@launch
            }
            val result = withContext(computeDispatcher) {
                StudioCompiler.compile(d, cfg)
            }
            draftHolder.publishCompiled(d, cfg, result)
            _state.update { it.copy(plannedDocument = result.job.document) }
        }
    }

    private fun sendSys(action: SystemAction, param: Int, label: String) {
        viewModelScope.launch {
            val ack = session.sendSystem(action, param)
            _state.update { it.copy(banner = ack?.let { a -> "$label: ${a.errorCode.name}" } ?: "Not connected") }
        }
    }
}