package com.plotter.app.ui.features.diagnostics

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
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
import com.plotter.app.ui.theme.AtelierTheme
import com.plotter.transport.WireDirection
import org.koin.androidx.compose.koinViewModel

@Composable
fun DiagnosticsRouteScreen(
    modifier: Modifier = Modifier,
    viewModel: DiagnosticsViewModel = koinViewModel()
) {
    val c = AtelierTheme.colors
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item(key = "selftest") {
            PanelCard(title = "Protocol Self-Test") {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BrassPrimaryButton(
                        label = if (state.isTesting) "Running..." else "Run Self-Test",
                        onClick = viewModel::runSelfTest,
                        enabled = !state.isTesting,
                        modifier = Modifier.weight(1f)
                    )
                    GlassOutlinedButton(label = "Ping", onClick = viewModel::ping, enabled = state.connected)
                }
                state.banner?.let { Text(it, style = MaterialTheme.typography.bodySmall.merge(AtelierTheme.monoTabular), color = c.accentPrimary) }
                state.report?.let { r ->
                    DebossedWell(cornerRadius = 12.dp, contentPadding = PaddingValues(10.dp)) {
                        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(r.targetLabel, style = MaterialTheme.typography.labelMedium.merge(AtelierTheme.monoTabular), color = c.inkPrimary)
                                StatusPill(
                                    if (r.allPassed) "PASS" else "FAIL",
                                    if (r.allPassed) c.accentPrimary.copy(alpha = 0.2f) else c.stopRed.copy(alpha = 0.2f),
                                    if (r.allPassed) c.accentPrimary else c.stopRed
                                )
                            }
                            for (chk in r.checks) {
                                Text(
                                    "[${if (chk.passed) "OK" else "FAIL"}] ${chk.name}: ${chk.detail}",
                                    style = MaterialTheme.typography.labelSmall.merge(AtelierTheme.monoTabular),
                                    color = if (chk.passed) c.inkPrimary else c.stopRed
                                )
                            }
                            GlassOutlinedButton(
                                label = "Share Report",
                                onClick = {
                                    val i = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(Intent.EXTRA_TEXT, r.toShareableText())
                                    }
                                    context.startActivity(Intent.createChooser(i, "Share Report"))
                                },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            }
        }
        item(key = "filter_bar") {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                FilterChip(selected = state.hideNoise, onClick = viewModel::toggleHideNoise, label = { Text("Hide 20Hz") })
                GlassOutlinedButton(label = "Clear Log", onClick = viewModel::clearLog)
            }
        }
        items(state.entries, key = { it.id }) { e ->
            GlassCard(cornerRadius = 12.dp, contentPadding = PaddingValues(9.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(
                        "${e.direction.name} ${e.summary}",
                        style = MaterialTheme.typography.labelSmall.merge(AtelierTheme.monoTabular),
                        fontWeight = FontWeight.SemiBold,
                        color = when {
                            !e.crcValid -> c.stopRed
                            e.direction == WireDirection.TX -> c.brass
                            else -> c.accentPrimary
                        }
                    )
                    Text("${e.byteCount}B", style = MaterialTheme.typography.labelSmall.merge(AtelierTheme.monoTabular), color = c.inkSecondary)
                }
                Text(
                    e.rawHex,
                    style = MaterialTheme.typography.labelSmall.merge(AtelierTheme.monoTabular),
                    maxLines = 2,
                    color = c.inkSecondary
                )
            }
        }
    }
}