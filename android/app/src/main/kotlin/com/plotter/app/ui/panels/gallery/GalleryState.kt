package com.plotter.app.ui.panels.gallery

import androidx.compose.runtime.Immutable
import com.plotter.engine.CalibrationSquarePattern
import com.plotter.protocol.PltFileEntryDto
import com.plotter.protocol.SystemState

@Immutable
data class GalleryState(
    val systemState: SystemState = SystemState.IDLE,
    val fsFreeBytes: Long? = null,
    val files: List<PltFileEntryDto> = emptyList(),
    val isBusy: Boolean = false,
    val selectedPatternId: String = CalibrationSquarePattern.id,
    val uploadFilename: String = "square_50mm.plt",
    val isFilenameValid: Boolean = true,
    val statusBanner: String? = null
)

sealed interface GalleryAction {
    data object RefreshFiles : GalleryAction
    data class SelectPattern(val id: String) : GalleryAction
    data class SetUploadFilename(val name: String) : GalleryAction
    data object CompileAndUpload : GalleryAction
    data class RunFile(val name: String) : GalleryAction
    data class DeleteFile(val name: String) : GalleryAction
}