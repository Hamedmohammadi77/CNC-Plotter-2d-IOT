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
import com.plotter.app.ui.panels.connect.ConnectAction
import com.plotter.app.ui.panels.connect.ConnectState
import com.plotter.app.ui.panels.connect.ConnectViewModel
import com.plotter.app.ui.panels.connect.ConnectionPanel
import com.plotter.app.ui.panels.connect.QrScannerDialog
import com.plotter.app.ui.panels.connect.SimulatorLabPanel
import com.plotter.app.ui.panels.connect.WifiSetupPanel
import org.koin.androidx.compose.koinViewModel

@Composable
fun ConnectRouteScreen(
    modifier: Modifier = Modifier,
    viewModel: ConnectViewModel = koinViewModel()
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    ConnectPageContent(
        state = state,
        onAction = viewModel::onAction,
        modifier = modifier
    )
}

@Composable
fun ConnectPageContent(
    state: ConnectState,
    onAction: (ConnectAction) -> Unit,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "connection_panel") {
            ConnectionPanel(state = state, onAction = onAction)
        }
        if (state.useSimulator) {
            item(key = "simulator_lab_panel") {
                SimulatorLabPanel(state = state, onAction = onAction)
            }
        }
        item(key = "wifi_setup_panel") {
            WifiSetupPanel(state = state, onAction = onAction)
        }
    }

    if (state.showQrScanner) {
        QrScannerDialog(
            onQrScanned = { onAction(ConnectAction.OnQrScanned(it)) },
            onDismiss = { onAction(ConnectAction.CloseQrScanner) }
        )
    }
}