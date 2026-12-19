package com.plotter.app.ui.features.library

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.plotter.app.ui.features.studio.StudioDraftHolder
import com.plotter.engine.DiagnosticPatternRegistry
import com.plotter.engine.VectorCompiler
import com.plotter.engine.VectorPipeline
import com.plotter.protocol.ConfigPayload
import com.plotter.protocol.PltFileCodec
import com.plotter.protocol.PltFileEntryDto
import com.plotter.protocol.SystemState
import com.plotter.transport.HttpResult
import com.plotter.transport.PlotterSessionManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@Immutable
data class LibraryState(
    val systemState: SystemState = SystemState.IDLE,
    val fsFreeBytes: Long? = null,
    val files: List<PltFileEntryDto> = emptyList(),
    val isBusy: Boolean = false,
    val activePatternLabel: String = "",
    val uploadFilename: String = "studio_plot.plt",
    val isFilenameValid: Boolean = true,
    val banner: String? = null
)

class LibraryViewModel(
    private val session: PlotterSessionManager,
    private val draftHolder: StudioDraftHolder
) : ViewModel() {
    private val _state = MutableStateFlow(LibraryState())
    val state: StateFlow<LibraryState> = _state.asStateFlow()
    private var activeConfig: ConfigPayload = ConfigPayload.default()
    private var customFilename = false
    private var lastPatternId = ""

    init {
        viewModelScope.launch {
            session.state.collect { s ->
                s.configReport?.config?.let { activeConfig = it }
                _state.update {
                    it.copy(
                        systemState = s.telemetry?.state ?: SystemState.IDLE,
                        fsFreeBytes = s.lastDeviceInfo?.fsFreeBytes ?: it.fsFreeBytes
                    )
                }
            }
        }
        viewModelScope.launch {
            draftHolder.draft.collect { d ->
                val name = DiagnosticPatternRegistry.generatorById(d.patternId)?.displayName ?: d.patternId
                val patternChanged = d.patternId != lastPatternId
                if (patternChanged) {
                    lastPatternId = d.patternId
                    customFilename = false
                }
                val suggested = "${d.patternId}.plt"
                _state.update { cur ->
                    val nextFile = if (patternChanged && !customFilename) suggested else cur.uploadFilename
                    cur.copy(
                        activePatternLabel = name,
                        uploadFilename = nextFile,
                        isFilenameValid = PltFileCodec.isValidFilename(nextFile)
                    )
                }
            }
        }
    }

    fun setFilename(name: String) {
        customFilename = true
        _state.update { it.copy(uploadFilename = name, isFilenameValid = PltFileCodec.isValidFilename(name)) }
    }

    fun refresh() {
        _state.update { it.copy(isBusy = true, banner = null) }
        viewModelScope.launch {
            session.probeDeviceInfo()
            when (val res = session.listFlashFiles()) {
                is HttpResult.Success -> _state.update { it.copy(isBusy = false, files = res.data, banner = "${res.data.size} file(s)") }
                is HttpResult.Failure -> _state.update { it.copy(isBusy = false, banner = "List failed: ${res.message}") }
            }
        }
    }

    fun uploadStudioDraft() {
        val filename = _state.value.uploadFilename
        if (!PltFileCodec.isValidFilename(filename)) {
            _state.update { it.copy(banner = "Use 5..48 chars [A-Za-z0-9_.-] ending in .plt") }
            return
        }
        val d = draftHolder.draft.value
        val plugin = DiagnosticPatternRegistry.generatorById(d.patternId)
            ?: DiagnosticPatternRegistry.generators.first()
        val job = VectorPipeline.compile(plugin, d.params, activeConfig, d.enableBedClip, d.clipMarginMm, d.enableRdp, d.rdpEpsilonMm)
        if (job.motions.isEmpty()) {
            _state.update { it.copy(banner = "Nothing to upload (pattern clipped empty)") }
            return
        }
        val bytes = VectorCompiler.toPltBytes(job)
        _state.update { it.copy(isBusy = true, banner = "Uploading $filename (${bytes.size}B)...") }
        viewModelScope.launch {
            when (val res = session.uploadPltFile(filename, bytes)) {
                is HttpResult.Success -> {
                    _state.update { it.copy(banner = "Uploaded $filename") }
                    refresh()
                }
                is HttpResult.Failure -> _state.update { it.copy(isBusy = false, banner = "Upload failed: ${res.message}") }
            }
        }
    }

    fun runFile(name: String) {
        _state.update { it.copy(isBusy = true) }
        viewModelScope.launch {
            when (val res = session.runFlashFile(name)) {
                is HttpResult.Success -> _state.update { it.copy(isBusy = false, banner = "Playing $name offline") }
                is HttpResult.Failure -> _state.update { it.copy(isBusy = false, banner = "Run failed: ${res.message}") }
            }
        }
    }

    fun deleteFile(name: String) {
        _state.update { it.copy(isBusy = true) }
        viewModelScope.launch {
            when (val res = session.deleteFlashFile(name)) {
                is HttpResult.Success -> refresh()
                is HttpResult.Failure -> _state.update { it.copy(isBusy = false, banner = "Delete failed: ${res.message}") }
            }
        }
    }
}