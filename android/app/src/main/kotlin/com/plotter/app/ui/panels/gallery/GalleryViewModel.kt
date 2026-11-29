package com.plotter.app.ui.panels.gallery

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.plotter.engine.BedBounds
import com.plotter.engine.DiagnosticPatternRegistry
import com.plotter.engine.VectorCompiler
import com.plotter.protocol.ConfigPayload
import com.plotter.protocol.PltFileCodec
import com.plotter.protocol.SystemState
import com.plotter.transport.HttpResult
import com.plotter.transport.PlotterSessionManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class GalleryViewModel(
    private val session: PlotterSessionManager
) : ViewModel() {
    private val _state = MutableStateFlow(GalleryState())
    val state: StateFlow<GalleryState> = _state.asStateFlow()

    private var activeConfig: ConfigPayload = ConfigPayload.default()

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
    }

    fun onAction(action: GalleryAction) {
        when (action) {
            GalleryAction.RefreshFiles -> refreshFiles()
            is GalleryAction.SelectPattern -> {
                val suggested = "${action.id}.plt"
                _state.update {
                    it.copy(
                        selectedPatternId = action.id,
                        uploadFilename = suggested,
                        isFilenameValid = PltFileCodec.isValidFilename(suggested)
                    )
                }
            }
            is GalleryAction.SetUploadFilename -> _state.update {
                it.copy(
                    uploadFilename = action.name,
                    isFilenameValid = PltFileCodec.isValidFilename(action.name)
                )
            }
            GalleryAction.CompileAndUpload -> compileAndUpload()
            is GalleryAction.RunFile -> runFile(action.name)
            is GalleryAction.DeleteFile -> deleteFile(action.name)
        }
    }

    private fun refreshFiles() {
        _state.update { it.copy(isBusy = true, statusBanner = null) }
        viewModelScope.launch {
            session.probeDeviceInfo()
            when (val res = session.listFlashFiles()) {
                is HttpResult.Success -> _state.update {
                    it.copy(
                        isBusy = false,
                        files = res.data,
                        statusBanner = "Loaded ${res.data.size} .plt file(s)"
                    )
                }
                is HttpResult.Failure -> _state.update {
                    it.copy(
                        isBusy = false,
                        statusBanner = "List failed (HTTP ${res.statusCode ?: "-"}): ${res.message}"
                    )
                }
            }
        }
    }

    private fun compileAndUpload() {
        val s = _state.value
        if (!PltFileCodec.isValidFilename(s.uploadFilename)) {
            _state.update { it.copy(statusBanner = "Invalid filename (5..48 chars, [A-Za-z0-9_.-], ends with .plt)") }
            return
        }
        val plugin = DiagnosticPatternRegistry.generatorById(s.selectedPatternId)
            ?: DiagnosticPatternRegistry.generators.first()
        val doc = plugin.generate(BedBounds.fromConfig(activeConfig))
        val job = VectorCompiler.compile(doc, activeConfig)
        val pltBytes = VectorCompiler.toPltBytes(job)

        _state.update { it.copy(isBusy = true, statusBanner = "Uploading ${s.uploadFilename} (${pltBytes.size} B)...") }
        viewModelScope.launch {
            when (val res = session.uploadPltFile(s.uploadFilename, pltBytes)) {
                is HttpResult.Success -> {
                    _state.update { it.copy(statusBanner = "Uploaded ${s.uploadFilename} (${pltBytes.size} B)") }
                    refreshFiles()
                }
                is HttpResult.Failure -> _state.update {
                    it.copy(
                        isBusy = false,
                        statusBanner = "Upload failed (HTTP ${res.statusCode ?: "-"}): ${res.message}"
                    )
                }
            }
        }
    }

    private fun runFile(name: String) {
        _state.update { it.copy(isBusy = true) }
        viewModelScope.launch {
            when (val res = session.runFlashFile(name)) {
                is HttpResult.Success -> _state.update {
                    it.copy(isBusy = false, statusBanner = "Started offline playback: $name")
                }
                is HttpResult.Failure -> _state.update {
                    it.copy(isBusy = false, statusBanner = "Run failed (HTTP ${res.statusCode ?: "-"}): ${res.message}")
                }
            }
        }
    }

    private fun deleteFile(name: String) {
        _state.update { it.copy(isBusy = true) }
        viewModelScope.launch {
            when (val res = session.deleteFlashFile(name)) {
                is HttpResult.Success -> {
                    _state.update { it.copy(statusBanner = "Deleted $name") }
                    refreshFiles()
                }
                is HttpResult.Failure -> _state.update {
                    it.copy(isBusy = false, statusBanner = "Delete failed (HTTP ${res.statusCode ?: "-"}): ${res.message}")
                }
            }
        }
    }
}