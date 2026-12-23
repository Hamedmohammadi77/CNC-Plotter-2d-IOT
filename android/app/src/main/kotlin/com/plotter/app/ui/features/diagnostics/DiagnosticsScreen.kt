package com.plotter.app.ui.features.diagnostics

import android.content.Intent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.plotter.app.ui.components.BrassPrimaryButton
import com.plotter.app.ui.components.DebossedWell
import com.plotter.app.ui.components.GlassCard
import com.plotter.app.ui.components.GlassOutlinedButton
import com.plotter.app.ui.components.PanelCard
import com.plotter.app.ui.components.StatusPill
import com.plotter.app.ui.components.ToggleRow
import com.plotter.app.ui.theme.AtelierTheme
import com.plotter.transport.WireDirection
import org.koin.androidx.compose.koinViewModel

@Composable
fun DiagnosticsRouteScreen(modifier: Modifier = Modifier, viewModel: DiagnosticsViewModel = koinViewModel()) {
    val c = AtelierTheme.colors
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item(key = "debug_telem") {
            PanelCard(
                title = "Live Debug Telemetry (0x87)",
                trailing = { FilterChip(state.debugStreamOn, viewModel::toggleDebugStream, { Text(if (state.debugStreamOn) "ON" else "OFF") }, enabled = state.connected) }
            ) {
                val d = state.debugTelem
                if (d == null) {
                    Text("Enable toggle or run self-test to receive MSG_DEBUG_TELEM.", style = MaterialTheme.typography.bodySmall, color = c.inkSecondary)
                } else {
                    DebossedWell(cornerRadius = 12.dp, contentPadding = PaddingValues(10.dp)) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("heap=${d.freeHeap}B  jitter=${d.maxStepJitterUs}us  qHWM=${d.queueHighWater}/32", style = MaterialTheme.typography.labelSmall.merge(AtelierTheme.monoTabular), color = c.inkPrimary)
                            Text("rssi=${d.rssiDbm}dBm  temp=${d.chipTempC}C  paired=${d.isPaired}  calSeq=${d.calStepSeq}", style = MaterialTheme.typography.labelSmall.merge(AtelierTheme.monoTabular), color = c.brass)
                            Text("coils X=${d.coilNibbleX.toString(2).padStart(4,'0')} Y=${d.coilNibbleY.toString(2).padStart(4,'0')} Z=${d.coilNibbleZ.toString(2).padStart(4,'0')}", style = MaterialTheme.typography.labelSmall.merge(AtelierTheme.monoTabular), color = c.accentPrimary)
                            if (state.debugHistory.size >= 2) {
                                Canvas(modifier = Modifier.fillMaxWidth().height(42.dp)) {
                                    val maxJ = (state.debugHistory.maxOf { it.maxStepJitterUs }).coerceAtLeast(10).toFloat()
                                    val path = Path()
                                    state.debugHistory.forEachIndexed { idx, sample ->
                                        val x = (idx.toFloat() / (state.debugHistory.size - 1)) * size.width
                                        val y = size.height - (sample.maxStepJitterUs / maxJ) * (size.height - 4f) - 2f
                                        if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
                                    }
                                    drawPath(path, c.accentPrimary, style = Stroke(2f))
                                    drawLine(c.bedGrid, Offset(0f, size.height - 1f), Offset(size.width, size.height - 1f), 1f)
                                }
                            }
                        }
                    }
                }
            }
        }
        item(key = "selftest") {
            PanelCard(title = "Protocol v2 Self-Test") {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BrassPrimaryButton(if (state.isTesting) "Running..." else "Run Self-Test", viewModel::runSelfTest, enabled = !state.isTesting, modifier = Modifier.weight(1f))
                    GlassOutlinedButton("Ping", viewModel::ping, enabled = state.connected)
                }
                state.banner?.let { Text(it, style = MaterialTheme.typography.bodySmall.merge(AtelierTheme.monoTabular), color = c.accentPrimary) }
                state.report?.let { r ->
                    DebossedWell(cornerRadius = 12.dp, contentPadding = PaddingValues(10.dp)) {
                        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(r.targetLabel, style = MaterialTheme.typography.labelMedium.merge(AtelierTheme.monoTabular), color = c.inkPrimary)
                                StatusPill(if (r.allPassed) "PASS" else "FAIL", if (r.allPassed) c.accentPrimary.copy(alpha = 0.2f) else c.stopRed.copy(alpha = 0.2f), if (r.allPassed) c.accentPrimary else c.stopRed)
                            }
                            for (chk in r.checks) Text("[${if (chk.passed) "OK" else "FAIL"}] ${chk.name}: ${chk.detail}", style = MaterialTheme.typography.labelSmall.merge(AtelierTheme.monoTabular), color = if (chk.passed) c.inkPrimary else c.stopRed)
                            GlassOutlinedButton("Share Report", {
                                val i = Intent(Intent.ACTION_SEND).apply { type = "text/plain"; putExtra(Intent.EXTRA_TEXT, r.toShareableText()) }
                                context.startActivity(Intent.createChooser(i, "Share Report"))
                            }, modifier = Modifier.fillMaxWidth())
                        }
                    }
                }
            }
        }
        item(key = "filter_bar") {
            GlassCard(cornerRadius = 12.dp, contentPadding = PaddingValues(10.dp)) {
                ToggleRow("Unmasked Raw Secret Hex (Dev)", state.showRawUnmasked, { viewModel.toggleRawUnmasked() })
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    FilterChip(state.hideNoise, viewModel::toggleHideNoise, { Text("Hide 20Hz") })
                    GlassOutlinedButton("Clear Log", viewModel::clearLog)
                }
            }
        }
        items(state.entries, key = { it.id }) { e ->
            GlassCard(cornerRadius = 12.dp, contentPadding = PaddingValues(9.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("${e.direction.name} ${e.summary}", style = MaterialTheme.typography.labelSmall.merge(AtelierTheme.monoTabular), fontWeight = FontWeight.SemiBold, color = when { !e.crcValid -> c.stopRed; e.direction == WireDirection.TX -> c.brass; else -> c.accentPrimary })
                    Text("${e.byteCount}B", style = MaterialTheme.typography.labelSmall.merge(AtelierTheme.monoTabular), color = c.inkSecondary)
                }
                Text(e.rawHex, style = MaterialTheme.typography.labelSmall.merge(AtelierTheme.monoTabular), maxLines = 2, color = c.inkSecondary)
            }
        }
    }
}