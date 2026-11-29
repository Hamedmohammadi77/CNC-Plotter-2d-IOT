package com.plotter.app.ui.panels.diagnostics

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.plotter.app.ui.components.PanelCard
import com.plotter.app.ui.components.StatusPill
import com.plotter.transport.WireDirection

@Composable
fun ProtocolConsolePanel(
    state: DiagnosticsState,
    onAction: (DiagnosticsAction) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current

    PanelCard(title = "Protocol Self-Test & Wire Inspector", modifier = modifier) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { onAction(DiagnosticsAction.RunSelfTest) },
                enabled = !state.isRunningSelfTest,
                modifier = Modifier.weight(1f)
            ) {
                Text(if (state.isRunningSelfTest) "Testing..." else "Run Self-Test")
            }
            OutlinedButton(
                onClick = { onAction(DiagnosticsAction.PingNow) },
                enabled = state.connected
            ) {
                Text("Ping")
            }
        }

        state.selfTestReport?.let { report ->
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = MaterialTheme.shapes.small,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(report.targetLabel, style = MaterialTheme.typography.labelMedium)
                        StatusPill(
                            label = if (report.allPassed) "ALL PASS" else "ISSUES FOUND",
                            containerColor = if (report.allPassed) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error,
                            contentColor = if (report.allPassed) MaterialTheme.colorScheme.onSecondary else MaterialTheme.colorScheme.onError
                        )
                    }
                    for (check in report.checks) {
                        Text(
                            text = "[${if (check.passed) "PASS" else "FAIL"}] ${check.name} — ${check.detail}",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            color = if (check.passed) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_SUBJECT, "CNC-Plotter Diagnostic Report")
                                putExtra(Intent.EXTRA_TEXT, report.toShareableText())
                            }
                            context.startActivity(Intent.createChooser(sendIntent, "Share Diagnostic Report"))
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Share Report with Hamed")
                    }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            FilterChip(
                selected = state.hideNoiseFrames,
                onClick = { onAction(DiagnosticsAction.SetHideNoiseFrames(!state.hideNoiseFrames)) },
                label = { Text("Hide 20Hz Telem/Ping") }
            )
            OutlinedButton(onClick = { onAction(DiagnosticsAction.ClearWireLog) }) {
                Text("Clear Log")
            }
        }

        if (state.wireEntries.isEmpty()) {
            Text(
                text = "No wire frames captured yet.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                for (entry in state.wireEntries.take(25)) {
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        shape = MaterialTheme.shapes.extraSmall,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "${entry.direction.name} ${entry.summary}",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = when {
                                        !entry.crcValid -> MaterialTheme.colorScheme.error
                                        entry.direction == WireDirection.TX -> MaterialTheme.colorScheme.primary
                                        else -> MaterialTheme.colorScheme.secondary
                                    }
                                )
                                Text(
                                    text = "${entry.byteCount}B ${if (entry.crcValid) "CRC OK" else "BAD CRC"}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (entry.crcValid) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error
                                )
                            }
                            Text(
                                text = entry.rawHex,
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2
                            )
                        }
                    }
                }
            }
        }
    }
}