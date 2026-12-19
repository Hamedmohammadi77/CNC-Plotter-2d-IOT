package com.plotter.app.ui.features.diagnostics

import android.content.Intent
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
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.plotter.app.ui.components.PanelCard
import com.plotter.app.ui.components.StatusPill
import com.plotter.transport.WireDirection
import org.koin.androidx.compose.koinViewModel

@Composable
fun DiagnosticsRouteScreen(
    modifier: Modifier = Modifier,
    viewModel: DiagnosticsViewModel = koinViewModel()
) {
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
                    Button(onClick = viewModel::runSelfTest, enabled = !state.isTesting, modifier = Modifier.weight(1f)) {
                        Text(if (state.isTesting) "Running..." else "Run Self-Test")
                    }
                    OutlinedButton(onClick = viewModel::ping, enabled = state.connected) { Text("Ping") }
                }
                state.banner?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
                state.report?.let { r ->
                    Surface(color = MaterialTheme.colorScheme.surface, shape = MaterialTheme.shapes.small, modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(r.targetLabel, style = MaterialTheme.typography.labelMedium)
                                StatusPill(
                                    if (r.allPassed) "PASS" else "FAIL",
                                    if (r.allPassed) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error,
                                    if (r.allPassed) MaterialTheme.colorScheme.onSecondary else MaterialTheme.colorScheme.onError
                                )
                            }
                            for (c in r.checks) {
                                Text("[${if (c.passed) "OK" else "FAIL"}] ${c.name}: ${c.detail}", style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace)
                            }
                            OutlinedButton(
                                onClick = {
                                    val i = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(Intent.EXTRA_TEXT, r.toShareableText())
                                    }
                                    context.startActivity(Intent.createChooser(i, "Share Report"))
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("Share Report") }
                        }
                    }
                }
            }
        }
        item(key = "filter_bar") {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                FilterChip(selected = state.hideNoise, onClick = viewModel::toggleHideNoise, label = { Text("Hide 20Hz") })
                OutlinedButton(onClick = viewModel::clearLog) { Text("Clear Log") }
            }
        }
        items(state.entries, key = { it.id }) { e ->
            Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = MaterialTheme.shapes.extraSmall, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(8.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(
                            "${e.direction.name} ${e.summary}",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = when {
                                !e.crcValid -> MaterialTheme.colorScheme.error
                                e.direction == WireDirection.TX -> MaterialTheme.colorScheme.primary
                                else -> MaterialTheme.colorScheme.secondary
                            }
                        )
                        Text("${e.byteCount}B", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text(e.rawHex, style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace, maxLines = 2, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}