package com.plotter.app.ui.pages

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.plotter.app.ui.panels.gallery.FlashGalleryPanel
import com.plotter.app.ui.panels.gallery.GalleryAction
import com.plotter.app.ui.panels.gallery.GalleryState
import com.plotter.app.ui.panels.gallery.GalleryViewModel
import org.koin.androidx.compose.koinViewModel

@Composable
fun GalleryRouteScreen(
    modifier: Modifier = Modifier,
    viewModel: GalleryViewModel = koinViewModel()
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) {
        viewModel.onAction(GalleryAction.RefreshFiles)
    }
    GalleryPageContent(
        state = state,
        onAction = viewModel::onAction,
        modifier = modifier
    )
}

@Composable
fun GalleryPageContent(
    state: GalleryState,
    onAction: (GalleryAction) -> Unit,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "flash_gallery_panel") {
            FlashGalleryPanel(state = state, onAction = onAction)
        }
    }
}