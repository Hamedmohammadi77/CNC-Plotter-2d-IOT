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
import com.plotter.app.ui.panels.control.ControlAction
import com.plotter.app.ui.panels.control.ControlState
import com.plotter.app.ui.panels.control.ControlViewModel
import com.plotter.app.ui.panels.control.DigitalTwinPanel
import com.plotter.app.ui.panels.control.JoggerPanel
import com.plotter.app.ui.panels.control.TestPatternsPanel
import com.plotter.app.ui.panels.control.ToolheadPos
import com.plotter.simulator.VirtualStroke
import org.koin.androidx.compose.koinViewModel

@Composable
fun ControlRouteScreen(
    modifier: Modifier = Modifier,
    viewModel: ControlViewModel = koinViewModel()
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val toolheadState = viewModel.toolhead.collectAsStateWithLifecycle()
    val inkState = viewModel.inkStrokes.collectAsStateWithLifecycle()

    ControlPageContent(
        state = state,
        toolheadProvider = { toolheadState.value },
        inkStrokesProvider = { inkState.value },
        onAction = viewModel::onAction,
        modifier = modifier
    )
}

@Composable
fun ControlPageContent(
    state: ControlState,
    toolheadProvider: () -> ToolheadPos,
    inkStrokesProvider: () -> List<VirtualStroke>,
    onAction: (ControlAction) -> Unit,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "digital_twin_panel") {
            DigitalTwinPanel(
                bedMaxXMm = state.bedMaxXMm,
                bedMaxYMm = state.bedMaxYMm,
                plannedDocument = state.previewDocument,
                showPlannedOverlay = state.showPlannedOverlay,
                showTravelLines = state.showTravelLines,
                toolheadProvider = toolheadProvider,
                inkStrokesProvider = inkStrokesProvider,
                onAction = onAction
            )
        }
        item(key = "test_patterns_panel") {
            TestPatternsPanel(state = state, onAction = onAction)
        }
        item(key = "jogger_panel") {
            JoggerPanel(state = state, onAction = onAction)
        }
    }
}