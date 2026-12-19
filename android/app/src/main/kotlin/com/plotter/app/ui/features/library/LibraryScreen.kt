package com.plotter.app.ui.features.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.plotter.app.ui.components.PanelCard
import com.plotter.protocol.SystemState
import org.koin.androidx.compose.koinViewModel

@Composable
fun LibraryRouteScreen(
    modifier: Modifier = Modifier,
    viewModel: LibraryViewModel = koinViewModel()
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val idle = state.systemState == SystemState.IDLE && !state.isBusy
    LaunchedEffect(Unit) { viewModel.refresh() }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "upload") {
            PanelCard(title = "Save Studio Design to Flash") {
                Text("Current Studio Design: ${state.activePatternLabel}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(
                    value = state.uploadFilename,
                    onValueChange = viewModel::setFilename,
                    label = { Text("Filename (.plt)") },
                    isError = !state.isFilenameValid,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Button(onClick = viewModel::uploadStudioDraft, enabled = idle && state.isFilenameValid, modifier = Modifier.fillMaxWidth()) {
                    Text("Compile & Upload Active Design")
                }
                if (state.systemState != SystemState.IDLE) {
                    Text("Wait for IDLE (currently ${state.systemState.name}) to upload, run, or delete.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
                }
                state.banner?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
            }
        }
        item(key = "files_header") {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column {
                    Text("Device Flash Gallery", style = MaterialTheme.typography.titleMedium)
                    state.fsFreeBytes?.let {
                        Text("${it / 1024} KB free", style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                OutlinedButton(onClick = viewModel::refresh, enabled = !state.isBusy) { Text("Refresh") }
            }
        }
        if (state.files.isEmpty()) {
            item(key = "empty") {
                Text("No .plt files found on device.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            items(state.files, key = { it.name }) { entry ->
                Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth()) {
                    Row(modifier = Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(entry.name, style = MaterialTheme.typography.titleSmall)
                            Text("${entry.size}B | ${entry.packets} pkts | ${entry.boundsX / 100f}x${entry.boundsY / 100f}mm", style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Button(onClick = { viewModel.runFile(entry.name) }, enabled = idle) { Text("Run") }
                            OutlinedButton(onClick = { viewModel.deleteFile(entry.name) }, enabled = idle) { Text("Del") }
                        }
                    }
                }
            }
        }
    }
}