package com.plotter.app.ui.features.library

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.plotter.app.ui.components.BrassPrimaryButton
import com.plotter.app.ui.components.GlassCard
import com.plotter.app.ui.components.GlassOutlinedButton
import com.plotter.app.ui.components.PanelCard
import com.plotter.app.ui.theme.AtelierTheme
import com.plotter.protocol.SystemState
import org.koin.androidx.compose.koinViewModel
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LibraryRouteScreen(
    onOpenStudio: () -> Unit = {},
    onOpenLive: () -> Unit = {},
    modifier: Modifier = Modifier,
    viewModel: LibraryViewModel = koinViewModel()
) {
    val c = AtelierTheme.colors
    val state by viewModel.state.collectAsStateWithLifecycle()
    val idleFlash = state.systemState == SystemState.IDLE && !state.isBusy
    val idleStream = state.connected && state.systemState == SystemState.IDLE
    var renameTarget by remember { mutableStateOf<SavedDesignItem?>(null) }
    var renameText by remember { mutableStateOf("") }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "tabs") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (tab in LibraryTab.entries) {
                        FilterChip(
                            selected = state.activeTab == tab,
                            onClick = { viewModel.selectTab(tab) },
                            label = { Text(tab.label) }
                        )
                    }
                }
                GlassOutlinedButton(
                    label = "Refresh",
                    onClick = {
                        if (state.activeTab == LibraryTab.FLASH) viewModel.refreshFlash()
                        else viewModel.refreshSaved()
                    },
                    enabled = !state.isBusy
                )
            }
        }

        state.banner?.let { msg ->
            item(key = "banner") {
                Text(msg, style = MaterialTheme.typography.bodySmall, color = c.accentPrimary)
            }
        }

        if (state.activeTab == LibraryTab.PHONE) {
            if (state.savedItems.isEmpty()) {
                item(key = "empty_saved") {
                    GlassCard {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.FolderOpen,
                                contentDescription = null,
                                tint = c.brass,
                                modifier = Modifier.size(28.dp)
                            )
                            Column {
                                Text("No saved designs yet", style = MaterialTheme.typography.titleSmall, color = c.inkPrimary)
                                Text(
                                    "Create a circuit doc, photo vector, or freehand sketch in Studio and tap Save Design.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = c.inkSecondary
                                )
                            }
                        }
                    }
                }
            } else {
                items(state.savedItems, key = { it.meta.id }) { item ->
                    SavedDesignCard(
                        item = item,
                        canStream = idleStream,
                        onOpen = { viewModel.openSavedInStudio(item, onOpenStudio) },
                        onStream = { viewModel.streamSavedLive(item, onOpenLive) },
                        onRename = {
                            renameTarget = item
                            renameText = item.meta.title
                        },
                        onDelete = { viewModel.deleteSaved(item) }
                    )
                }
                if (!state.connected) {
                    item(key = "offline_hint") {
                        Text(
                            "Connect in Device tab to stream saved designs directly to ESP32 or Simulator.",
                            style = MaterialTheme.typography.labelSmall,
                            color = c.inkSecondary
                        )
                    }
                }
            }
        } else {
            item(key = "upload") {
                PanelCard(title = "Save Studio Design to Flash") {
                    Text("Current Studio Design: ${state.activePatternLabel}", style = MaterialTheme.typography.bodySmall, color = c.inkSecondary)
                    OutlinedTextField(
                        value = state.uploadFilename,
                        onValueChange = viewModel::setFilename,
                        label = { Text("Filename (.plt)") },
                        isError = !state.isFilenameValid,
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    BrassPrimaryButton(
                        label = "Compile & Upload Active Design",
                        onClick = viewModel::uploadStudioDraft,
                        enabled = idleFlash && state.isFilenameValid,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (state.systemState != SystemState.IDLE) {
                        Text("Wait for IDLE (currently ${state.systemState.name}) to upload, run, or delete.", style = MaterialTheme.typography.labelSmall, color = c.copper)
                    }
                }
            }
            item(key = "files_header") {
                Column {
                    Text("Device Flash Gallery", style = MaterialTheme.typography.titleMedium, color = c.inkPrimary)
                    state.fsFreeBytes?.let {
                        Text("${it / 1024} KB free", style = MaterialTheme.typography.labelSmall.merge(AtelierTheme.monoTabular), color = c.brass)
                    }
                }
            }
            if (state.files.isEmpty()) {
                item(key = "empty_flash") {
                    GlassCard {
                        Text("No .plt files found on device.", style = MaterialTheme.typography.bodySmall, color = c.inkSecondary)
                    }
                }
            } else {
                items(state.files, key = { it.name }) { entry ->
                    GlassCard(contentPadding = PaddingValues(12.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(entry.name, style = MaterialTheme.typography.titleSmall, color = c.inkPrimary)
                                Text(
                                    "${entry.size}B  |  ${entry.packets} pkts  |  ${entry.boundsX / 100f}x${entry.boundsY / 100f}mm",
                                    style = MaterialTheme.typography.labelSmall.merge(AtelierTheme.monoTabular),
                                    color = c.inkSecondary
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                BrassPrimaryButton(label = "Run", onClick = { viewModel.runFile(entry.name) }, enabled = idleFlash)
                                GlassOutlinedButton(label = "Del", onClick = { viewModel.deleteFile(entry.name) }, enabled = idleFlash)
                            }
                        }
                    }
                }
            }
        }
    }

    renameTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            containerColor = c.drawerFill,
            title = { Text("Rename Design", color = c.inkPrimary) },
            text = {
                OutlinedTextField(
                    value = renameText,
                    onValueChange = { renameText = it },
                    label = { Text("Title") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.renameSaved(target, renameText)
                        renameTarget = null
                    }
                ) {
                    Text("Save", color = c.accentPrimary)
                }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) {
                    Text("Cancel", color = c.inkSecondary)
                }
            }
        )
    }
}

@Composable
private fun SavedDesignCard(
    item: SavedDesignItem,
    canStream: Boolean,
    onOpen: () -> Unit,
    onStream: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit
) {
    val c = AtelierTheme.colors
    val meta = item.meta
    GlassCard(contentPadding = PaddingValues(12.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            VectorThumbnail(preview = item.preview, modifier = Modifier.size(68.dp))
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(meta.title, style = MaterialTheme.typography.titleSmall, color = c.inkPrimary, fontWeight = FontWeight.SemiBold, maxLines = 1)
                Text(
                    String.format(Locale.US, "%d pkts · %.0fmm ink · %dp", meta.packetCount, meta.inkMm, meta.pageCount),
                    style = MaterialTheme.typography.labelSmall.merge(AtelierTheme.monoTabular),
                    color = c.inkSecondary
                )
                Text(
                    String.format(Locale.US, "%.0f x %.0f mm", meta.boundsXMm, meta.boundsYMm),
                    style = MaterialTheme.typography.labelSmall.merge(AtelierTheme.monoTabular),
                    color = c.brass
                )
            }
            IconButton(onClick = onRename) {
                Icon(Icons.Default.Edit, contentDescription = "Rename ${meta.title}", tint = c.inkSecondary)
            }
            IconButton(onClick = onDelete) {
                Icon(Icons.Default.Delete, contentDescription = "Delete ${meta.title}", tint = c.stopRed)
            }
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GlassOutlinedButton(label = "Open in Studio", onClick = onOpen, modifier = Modifier.weight(1f))
            BrassPrimaryButton(label = "Stream Live", onClick = onStream, enabled = canStream, modifier = Modifier.weight(1f))
        }
    }
}

@Composable
private fun VectorThumbnail(preview: SavedDesignPreview?, modifier: Modifier = Modifier) {
    val c = AtelierTheme.colors
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(c.bedPaper)
            .border(1.dp, c.bedGrid, RoundedCornerShape(10.dp))
            .padding(4.dp)
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val p = preview ?: return@Canvas
            val maxX = p.bedMaxXMm.coerceAtLeast(1f)
            val maxY = p.bedMaxYMm.coerceAtLeast(1f)
            val scale = minOf(size.width / maxX, size.height / maxY)
            val ox = (size.width - maxX * scale) * 0.5f
            val oy = (size.height - maxY * scale) * 0.5f
            val path = Path()
            for (poly in p.polylines) {
                val pts = poly.pts
                if (pts.size < 4) continue
                path.moveTo(ox + pts[0] * scale, oy + (maxY - pts[1]) * scale)
                var i = 2
                while (i + 1 < pts.size) {
                    path.lineTo(ox + pts[i] * scale, oy + (maxY - pts[i + 1]) * scale)
                    i += 2
                }
            }
            drawPath(
                path = path,
                color = c.bedInk,
                style = Stroke(width = 1.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
        }
    }
}