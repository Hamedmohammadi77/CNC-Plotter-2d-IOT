package com.plotter.app.ui.panels.gallery

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.plotter.app.ui.components.PanelCard
import com.plotter.engine.DiagnosticPatternRegistry
import com.plotter.protocol.SystemState

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FlashGalleryPanel(
    state: GalleryState,
    onAction: (GalleryAction) -> Unit,
    modifier: Modifier = Modifier
) {
    val idleReady = state.systemState == SystemState.IDLE && !state.isBusy

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        PanelCard(title = "Compile & Upload .plt to LittleFS") {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                for (plugin in DiagnosticPatternRegistry.generators) {
                    FilterChip(
                        selected = plugin.id == state.selectedPatternId,
                        onClick = { onAction(GalleryAction.SelectPattern(plugin.id)) },
                        label = { Text(plugin.displayName) }
                    )
                }
            }

            OutlinedTextField(
                value = state.uploadFilename,
                onValueChange = { onAction(GalleryAction.SetUploadFilename(it)) },
                label = { Text("Target Filename (.plt)") },
                isError = !state.isFilenameValid,
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Button(
                onClick = { onAction(GalleryAction.CompileAndUpload) },
                enabled = idleReady && state.isFilenameValid,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Compile & Upload .plt")
            }

            state.statusBanner?.let { msg ->
                Text(text = msg, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            }
        }

        PanelCard(
            title = "ESP32 LittleFS Flash Gallery",
            trailing = {
                OutlinedButton(
                    onClick = { onAction(GalleryAction.RefreshFiles) },
                    enabled = !state.isBusy
                ) {
                    Text("Refresh")
                }
            }
        ) {
            state.fsFreeBytes?.let { free ->
                Text(
                    text = "Free Flash: ${free / 1024} KB ($free bytes)",
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (state.files.isEmpty()) {
                Text(
                    text = "No .plt files stored on device (tap Refresh or Upload above).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (entry in state.files) {
                        Surface(
                            color = MaterialTheme.colorScheme.surface,
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(entry.name, style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        text = "${entry.size}B | ${entry.packets} pkts | ${entry.boundsX / 100f}×${entry.boundsY / 100f}mm",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontFamily = FontFamily.Monospace,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Button(
                                        onClick = { onAction(GalleryAction.RunFile(entry.name)) },
                                        enabled = idleReady
                                    ) {
                                        Text("Run")
                                    }
                                    OutlinedButton(
                                        onClick = { onAction(GalleryAction.DeleteFile(entry.name)) },
                                        enabled = idleReady
                                    ) {
                                        Text("Del")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}