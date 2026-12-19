package com.plotter.app.ui.features.library

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.plotter.app.ui.features.studio.StudioCompiler
import com.plotter.app.ui.features.studio.StudioDraft
import com.plotter.app.ui.features.studio.StudioDraftHolder
import com.plotter.engine.BedTransform
import com.plotter.engine.PaperPreset
import com.plotter.engine.PluginCategory
import com.plotter.engine.VectorCompiler
import com.plotter.protocol.ConfigPayload
import com.plotter.protocol.PltFileCodec
import com.plotter.protocol.PltFileEntryDto
import com.plotter.protocol.SystemState
import com.plotter.transport.ConnectionStatus
import com.plotter.transport.HttpResult
import com.plotter.transport.PlotterSessionManager
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class LibraryTab(val label: String) {
    PHONE("Phone Saved"),
    FLASH("Plotter Flash")
}

@Immutable
data class LibraryState(
    val activeTab: LibraryTab = LibraryTab.PHONE,
    val connected: Boolean = false,
    val systemState: SystemState = SystemState.IDLE,
    val fsFreeBytes: Long? = null,
    val files: List<PltFileEntryDto> = emptyList(),
    val savedItems: List<SavedDesignItem> = emptyList(),
    val isBusy: Boolean = false,
    val activePatternLabel: String = "",
    val uploadFilename: String = "studio_plot.plt",
    val isFilenameValid: Boolean = true,
    val banner: String? = null
)

class LibraryViewModel(
    private val session: PlotterSessionManager,
    private val draftHolder: StudioDraftHolder,
    private val designsStore: SavedDesignsStore,
    private val computeDispatcher: CoroutineDispatcher = Dispatchers.Default
) : ViewModel() {
    private val _state = MutableStateFlow(LibraryState())
    val state: StateFlow<LibraryState> = _state.asStateFlow()
    private var activeConfig: ConfigPayload = ConfigPayload.default()
    private var customFilename = false
    private var lastSuggested = ""

    init {
        viewModelScope.launch {
            session.state.collect { s ->
                s.configReport?.config?.let { activeConfig = it }
                _state.update {
                    it.copy(
                        connected = s.connectionStatus == ConnectionStatus.Connected,
                        systemState = s.telemetry?.state ?: SystemState.IDLE,
                        fsFreeBytes = s.lastDeviceInfo?.fsFreeBytes ?: it.fsFreeBytes
                    )
                }
            }
        }
        viewModelScope.launch {
            draftHolder.draft.collect { d ->
                val suggested = StudioCompiler.suggestedName(d)
                val changed = suggested != lastSuggested
                if (changed) {
                    lastSuggested = suggested
                    customFilename = false
                }
                _state.update { cur ->
                    val nextFile = if (changed && !customFilename) suggested else cur.uploadFilename
                    cur.copy(
                        activePatternLabel = StudioCompiler.activeLabel(d),
                        uploadFilename = nextFile,
                        isFilenameValid = PltFileCodec.isValidFilename(nextFile)
                    )
                }
            }
        }
        viewModelScope.launch {
            designsStore.revision.collect {
                refreshSaved()
            }
        }
    }

    fun selectTab(tab: LibraryTab) {
        _state.update { it.copy(activeTab = tab) }
        if (tab == LibraryTab.FLASH) refreshFlash() else refreshSaved()
    }

    fun setFilename(name: String) {
        customFilename = true
        _state.update { it.copy(uploadFilename = name, isFilenameValid = PltFileCodec.isValidFilename(name)) }
    }

    fun refreshSaved() {
        viewModelScope.launch {
            val list = designsStore.listAll()
            _state.update { it.copy(savedItems = list) }
        }
    }

    fun openSavedInStudio(item: SavedDesignItem, onOpened: () -> Unit) {
        viewModelScope.launch {
            val draft = designsStore.loadDraft(item.meta.id)
            if (draft == null) {
                _state.update { it.copy(banner = "Draft missing for ${item.meta.title}") }
                return@launch
            }
            val image = if (draft.hasImageFile) designsStore.loadImage(item.meta.id) else null
            draftHolder.restoreFromSaved(draft, loadedImage = image, fallbackTitle = item.meta.title)
            if (draft.hasImageFile && image == null) {
                _state.update { it.copy(banner = "Saved photo missing; opened with sample portrait") }
            }
            onOpened()
        }
    }

    fun streamSavedLive(item: SavedDesignItem, onOpenLive: () -> Unit) {
        viewModelScope.launch {
            val saved = designsStore.loadDraft(item.meta.id)
            if (saved == null) {
                _state.update { it.copy(banner = "Could not load draft") }
                return@launch
            }
            val image = if (saved.hasImageFile) designsStore.loadImage(item.meta.id) else null
            if (saved.categoryName == PluginCategory.IMAGE_CV.name && saved.hasImageFile && image == null) {
                _state.update { it.copy(banner = "Saved photo missing; cannot stream verbatim") }
                return@launch
            }
            val cfg = activeConfig
            val job = withContext(computeDispatcher) {
                val cat = runCatching { PluginCategory.valueOf(saved.categoryName) }.getOrDefault(PluginCategory.TEXT)
                val preset = runCatching { PaperPreset.valueOf(saved.paperPresetName) }.getOrDefault(PaperPreset.FULL_BED)
                val sd = StudioDraft(
                    category = cat,
                    patternId = saved.patternId,
                    params = SavedDesignsStore.decodeParams(saved.params),
                    image = image,
                    imageLabel = if (image != null) saved.imageLabel else null,
                    freehandStrokes = SavedDesignsStore.decodeFreehand(saved.freehandStrokes),
                    docText = saved.docText,
                    docTitle = saved.docTitle.ifBlank { item.meta.title },
                    docOptions = SavedDesignsStore.docOptionsFromSaved(saved),
                    docPageIndex = saved.docPageIndex,
                    paperPreset = preset,
                    transform = BedTransform(saved.scale, saved.offsetXMm, saved.offsetYMm, saved.rotationDeg),
                    enableAntiSmudge = saved.enableAntiSmudge,
                    antiSmudgeBandMm = saved.antiSmudgeBandMm,
                    enableBedClip = saved.enableBedClip,
                    clipMarginMm = saved.clipMarginMm,
                    enableRdp = saved.enableRdp,
                    rdpEpsilonMm = saved.rdpEpsilonMm,
                    enableAnamorphic = saved.enableAnamorphic,
                    enableMicroText = saved.enableMicroText,
                    anamorphicParams = SavedDesignsStore.decodeParams(saved.anamorphicParams),
                    microTextParams = SavedDesignsStore.decodeParams(saved.microTextParams)
                )
                StudioCompiler.compile(sd, cfg).job
            }
            if (job.motions.isEmpty()) {
                _state.update { it.copy(banner = "Saved design is empty") }
                return@launch
            }
            session.clearInk()
            session.startStream(item.meta.title, job.motions, dryRun = false)
            _state.update { it.copy(banner = "Streaming ${item.meta.title}") }
            onOpenLive()
        }
    }

    fun renameSaved(item: SavedDesignItem, newTitle: String) {
        viewModelScope.launch {
            if (designsStore.rename(item.meta.id, newTitle)) {
                _state.update { it.copy(banner = "Renamed to \"$newTitle\"") }
            }
        }
    }

    fun deleteSaved(item: SavedDesignItem) {
        viewModelScope.launch {
            if (designsStore.delete(item.meta.id)) {
                _state.update { it.copy(banner = "Deleted \"${item.meta.title}\"") }
            }
        }
    }

    fun refreshFlash() {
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
        val cfg = activeConfig
        _state.update { it.copy(isBusy = true, banner = "Compiling $filename...") }
        viewModelScope.launch {
            val (job, bytes) = withContext(computeDispatcher) {
                val compiledJob = StudioCompiler.compile(d, cfg).job
                val pltBytes = VectorCompiler.toPltBytes(compiledJob)
                compiledJob to pltBytes
            }
            if (job.motions.isEmpty()) {
                _state.update { it.copy(isBusy = false, banner = "Nothing to upload (design empty)") }
                return@launch
            }
            _state.update { it.copy(banner = "Uploading $filename (${bytes.size}B)...") }
            when (val res = session.uploadPltFile(filename, bytes)) {
                is HttpResult.Success -> {
                    _state.update { it.copy(banner = "Uploaded $filename") }
                    refreshFlash()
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
                is HttpResult.Success -> refreshFlash()
                is HttpResult.Failure -> _state.update { it.copy(isBusy = false, banner = "Delete failed: ${res.message}") }
            }
        }
    }
}