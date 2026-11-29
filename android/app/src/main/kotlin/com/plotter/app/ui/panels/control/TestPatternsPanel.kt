package com.plotter.app.ui.panels.control

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.plotter.app.ui.components.PanelCard
import com.plotter.engine.DiagnosticPatternRegistry
import com.plotter.engine.ParamSpec
import com.plotter.engine.ParamValues
import com.plotter.protocol.SystemState
import com.plotter.transport.StreamPhase
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TestPatternsPanel(
    state: ControlState,
    onAction: (ControlAction) -> Unit,
    modifier: Modifier = Modifier
) {
    val activePlugin = DiagnosticPatternRegistry.generatorById(state.selectedPatternId)
        ?: DiagnosticPatternRegistry.generators.first()

    PanelCard(title = "Diagnostic Test Patterns", modifier = modifier) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            for (plugin in DiagnosticPatternRegistry.generators) {
                FilterChip(
                    selected = plugin.id == activePlugin.id,
                    onClick = { onAction(ControlAction.SelectPattern(plugin.id)) },
                    label = { Text(plugin.displayName) }
                )
            }
        }

        Text(
            text = activePlugin.description,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        PluginParamsEditor(
            specs = activePlugin.parameters,
            values = state.patternParams,
            onParamChanged = { key, value -> onAction(ControlAction.UpdateParam(key, value)) }
        )

        state.previewStats?.let { st ->
            Text(
                text = String.format(
                    Locale.US,
                    "Pkts:%d | Ink:%.1fmm | Travel:%.1fmm | Lifts:%d | Est:%.1fs",
                    st.motionPacketCount,
                    st.penDownDistanceMm,
                    st.penUpDistanceMm,
                    st.penLiftCount,
                    st.estimatedDurationSec
                ),
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.primary
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Dry-Run Mode (Pen Locked UP)", style = MaterialTheme.typography.bodyMedium)
            Switch(
                checked = state.dryRunMode,
                onCheckedChange = { onAction(ControlAction.SetDryRun(it)) }
            )
        }

        val canStart = state.connected && state.systemState == SystemState.IDLE
        val isStreaming = state.systemState == SystemState.STREAMING
        val isPaused = state.systemState == SystemState.HOLD_PAUSED

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = { onAction(ControlAction.StartSelectedPattern) },
                enabled = canStart,
                modifier = Modifier.weight(1f)
            ) {
                Text(if (state.dryRunMode) "Run Dry-Run" else "Stream Pattern")
            }
            if (isStreaming) {
                OutlinedButton(onClick = { onAction(ControlAction.PauseStream) }) {
                    Text("Pause")
                }
            } else if (isPaused) {
                OutlinedButton(onClick = { onAction(ControlAction.ResumeStream) }) {
                    Text("Resume")
                }
                OutlinedButton(onClick = { onAction(ControlAction.AbortStream) }) {
                    Text("Abort")
                }
            }
        }

        StreamStatusBanner(phase = state.streamPhase)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PluginParamsEditor(
    specs: List<ParamSpec>,
    values: ParamValues,
    onParamChanged: (String, Any) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        for (spec in specs) {
            when (spec) {
                is ParamSpec.FloatRange -> {
                    val v = values.float(spec)
                    Text(
                        text = String.format(Locale.US, "%s: %.2f", spec.label, v),
                        style = MaterialTheme.typography.labelMedium
                    )
                    Slider(
                        value = v,
                        onValueChange = { raw ->
                            val snapped = (raw / spec.step).roundToInt() * spec.step
                            onParamChanged(spec.key, snapped.coerceIn(spec.min, spec.max))
                        },
                        valueRange = spec.min..spec.max
                    )
                }
                is ParamSpec.IntRange -> {
                    val v = values.int(spec)
                    Text(text = "${spec.label}: $v", style = MaterialTheme.typography.labelMedium)
                    Slider(
                        value = v.toFloat(),
                        onValueChange = { onParamChanged(spec.key, it.roundToInt()) },
                        valueRange = spec.min.toFloat()..spec.max.toFloat()
                    )
                }
                is ParamSpec.Toggle -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(spec.label, style = MaterialTheme.typography.bodyMedium)
                        Switch(
                            checked = values.bool(spec),
                            onCheckedChange = { onParamChanged(spec.key, it) }
                        )
                    }
                }
                is ParamSpec.Choice -> {
                    val current = values.choice(spec)
                    Text(spec.label, style = MaterialTheme.typography.labelMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (opt in spec.options) {
                            FilterChip(
                                selected = opt == current,
                                onClick = { onParamChanged(spec.key, opt) },
                                label = { Text(opt) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StreamStatusBanner(phase: StreamPhase) {
    when (phase) {
        StreamPhase.Idle -> Unit
        is StreamPhase.Streaming -> {
            val progress = if (phase.totalCount > 0) phase.ackedCount.toFloat() / phase.totalCount.toFloat() else 0f
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "Streaming ${phase.jobName}: ack ${phase.ackedCount}/${phase.totalCount} (sent ${phase.sentCount})",
                    style = MaterialTheme.typography.labelSmall
                )
                LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
            }
        }
        is StreamPhase.Paused -> Text(
            text = "Paused ${phase.jobName} at ${phase.ackedCount}/${phase.totalCount}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.tertiary
        )
        is StreamPhase.WaitingReconnect -> Text(
            text = "Disconnected mid-plot (${phase.ackedCount}/${phase.totalCount}). Reconnect to recover.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.tertiary
        )
        is StreamPhase.Completed -> Text(
            text = "Completed ${phase.jobName} (${phase.totalCount} packets)",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.secondary
        )
        is StreamPhase.BrownoutAborted -> Text(
            text = "BROWNOUT DETECTED (boot 0x${phase.oldBootId.toString(16)} -> 0x${phase.newBootId.toString(16)}). Re-zero before plotting.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.error
        )
        is StreamPhase.Failed -> Text(
            text = "Failed (${phase.jobName}): ${phase.reason}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.error
        )
    }
}