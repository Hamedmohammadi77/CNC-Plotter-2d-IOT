package com.plotter.app.ui.pages

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.plotter.app.ui.panels.diagnostics.ConfigPanel
import com.plotter.app.ui.panels.diagnostics.DiagnosticsAction
import com.plotter.app.ui.panels.diagnostics.DiagnosticsState
import com.plotter.app.ui.panels.diagnostics.DiagnosticsViewModel
import com.plotter.app.ui.panels.diagnostics.ProtocolConsolePanel
import org.koin.androidx.compose.koinViewModel

@Composable
fun DiagnosticsRouteScreen(
    modifier: Modifier = Modifier,
    viewModel: DiagnosticsViewModel = koinViewModel()
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    DiagnosticsPageContent(
        state = state,
        onAction = viewModel::onAction,
        modifier = modifier
    )
}

@Composable
fun DiagnosticsPageContent(
    state: DiagnosticsState,
    onAction: (DiagnosticsAction) -> Unit,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "protocol_console_panel") {
            ProtocolConsolePanel(state = state, onAction = onAction)
        }
        item(key = "config_panel") {
            ConfigPanel(state = state, onAction = onAction)
        }
    }
}