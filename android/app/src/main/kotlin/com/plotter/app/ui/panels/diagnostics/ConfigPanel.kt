package com.plotter.app.ui.panels.diagnostics

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.plotter.app.ui.components.PanelCard
import com.plotter.app.ui.components.StatusPill
import com.plotter.protocol.AxisInvertMask
import com.plotter.protocol.BacklashMode
import com.plotter.protocol.FeatureFlags

private val AxisBits = listOf(
    AxisInvertMask.INVERT_X to "INV_X",
    AxisInvertMask.INVERT_Y to "INV_Y",
    AxisInvertMask.INVERT_Z to "INV_Z",
    AxisInvertMask.SWAP_XY to "SWAP_XY"
)

private val FeatureBadges = listOf(
    FeatureFlags.AUTH_REQUIRED to "AUTH",
    FeatureFlags.TFT_HUD to "TFT",
    FeatureFlags.KEYPAD to "KEYPAD",
    FeatureFlags.LITTLEFS to "LITTLEFS",
    FeatureFlags.BI_ARC to "BI_ARC",
    FeatureFlags.CHIPTUNE to "CHIPTUNE",
    FeatureFlags.FW_BACKLASH to "BACKLASH",
    FeatureFlags.WIFI_PROV to "WIFI_PROV"
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ConfigPanel(
    state: DiagnosticsState,
    onAction: (DiagnosticsAction) -> Unit,
    modifier: Modifier = Modifier
) {
    PanelCard(title = "Firmware Config & Calibration (MSG_CONFIG_SET)", modifier = modifier) {
        Text(
            text = "proto=v${state.protocolVersion} | buf=${state.ringBufferCapacity} | fw=${state.fwVersionHex} | boot=${state.bootIdHex}",
            style = MaterialTheme.typography.labelSmall,
            fontFamily = FontFamily.Monospace,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            for ((bit, label) in FeatureBadges) {
                val enabled = (state.featureFlags and bit) != 0
                StatusPill(
                    label = label,
                    containerColor = if (enabled) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.surface,
                    contentColor = if (enabled) MaterialTheme.colorScheme.onSecondary else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Text("Axis Direction / Wiring Mask", style = MaterialTheme.typography.labelMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((bit, label) in AxisBits) {
                FilterChip(
                    selected = (state.axisInvertMask and bit) != 0,
                    onClick = { onAction(DiagnosticsAction.ToggleAxisBit(bit)) },
                    label = { Text(label) }
                )
            }
        }

        Text("Backlash Ownership & Steps", style = MaterialTheme.typography.labelMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = state.backlashMode == BacklashMode.FIRMWARE,
                onClick = { onAction(DiagnosticsAction.SetBacklashMode(BacklashMode.FIRMWARE)) },
                label = { Text("Firmware (Default)") }
            )
            FilterChip(
                selected = state.backlashMode == BacklashMode.DISABLED,
                onClick = { onAction(DiagnosticsAction.SetBacklashMode(BacklashMode.DISABLED)) },
                label = { Text("Disabled") }
            )
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NumField("Backlash X", state.backlashXText, Modifier.weight(1f)) {
                onAction(DiagnosticsAction.UpdateField(ConfigField.BACKLASH_X, it))
            }
            NumField("Backlash Y", state.backlashYText, Modifier.weight(1f)) {
                onAction(DiagnosticsAction.UpdateField(ConfigField.BACKLASH_Y, it))
            }
        }

        Text("Steps/mm (x100) & Travel (0.01mm)", style = MaterialTheme.typography.labelMedium)
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NumField("Steps X", state.stepsXText, Modifier.weight(1f)) {
                onAction(DiagnosticsAction.UpdateField(ConfigField.STEPS_X, it))
            }
            NumField("Steps Y", state.stepsYText, Modifier.weight(1f)) {
                onAction(DiagnosticsAction.UpdateField(ConfigField.STEPS_Y, it))
            }
            NumField("Steps Z", state.stepsZText, Modifier.weight(1f)) {
                onAction(DiagnosticsAction.UpdateField(ConfigField.STEPS_Z, it))
            }
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NumField("Max X (0.01mm)", state.maxTravelXText, Modifier.weight(1f)) {
                onAction(DiagnosticsAction.UpdateField(ConfigField.MAX_TRAVEL_X, it))
            }
            NumField("Max Y (0.01mm)", state.maxTravelYText, Modifier.weight(1f)) {
                onAction(DiagnosticsAction.UpdateField(ConfigField.MAX_TRAVEL_Y, it))
            }
        }

        Text("Z Heights (0.01mm) & Timing (us / ms)", style = MaterialTheme.typography.labelMedium)
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NumField("Z Up", state.zUpText, Modifier.weight(1f)) {
                onAction(DiagnosticsAction.UpdateField(ConfigField.Z_UP, it))
            }
            NumField("Z Down", state.zDownText, Modifier.weight(1f)) {
                onAction(DiagnosticsAction.UpdateField(ConfigField.Z_DOWN, it))
            }
            NumField("Z Min", state.zMinText, Modifier.weight(1f)) {
                onAction(DiagnosticsAction.UpdateField(ConfigField.Z_MIN, it))
            }
            NumField("Z Max", state.zMaxText, Modifier.weight(1f)) {
                onAction(DiagnosticsAction.UpdateField(ConfigField.Z_MAX, it))
            }
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NumField("Draw us", state.drawDelayText, Modifier.weight(1f)) {
                onAction(DiagnosticsAction.UpdateField(ConfigField.DRAW_DELAY, it))
            }
            NumField("Rapid us", state.rapidDelayText, Modifier.weight(1f)) {
                onAction(DiagnosticsAction.UpdateField(ConfigField.RAPID_DELAY, it))
            }
            NumField("Z us", state.zDelayText, Modifier.weight(1f)) {
                onAction(DiagnosticsAction.UpdateField(ConfigField.Z_DELAY, it))
            }
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NumField("Settle ms", state.penSettleText, Modifier.weight(1f)) {
                onAction(DiagnosticsAction.UpdateField(ConfigField.PEN_SETTLE, it))
            }
            NumField("Coil Cutoff ms", state.coilTimeoutText, Modifier.weight(1f)) {
                onAction(DiagnosticsAction.UpdateField(ConfigField.COIL_TIMEOUT, it))
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Apply Now", style = MaterialTheme.typography.bodySmall)
                Switch(checked = state.applyNow, onCheckedChange = { onAction(DiagnosticsAction.SetApplyNow(it)) })
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Persist NVS", style = MaterialTheme.typography.bodySmall)
                Switch(checked = state.persistNvs, onCheckedChange = { onAction(DiagnosticsAction.SetPersistNvs(it)) })
            }
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = { onAction(DiagnosticsAction.RefreshConfig) },
                enabled = state.connected,
                modifier = Modifier.weight(1f)
            ) {
                Text("Read Config")
            }
            Button(
                onClick = { onAction(DiagnosticsAction.PushConfig) },
                enabled = state.canEditConfig,
                modifier = Modifier.weight(1f)
            ) {
                Text("Push Config")
            }
        }

        HorizontalDivider()
        Text("Ruler Steps/mm Calculator", style = MaterialTheme.typography.labelMedium)
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NumField("Target mm", state.expectedMmText, Modifier.weight(1f)) {
                onAction(DiagnosticsAction.UpdateField(ConfigField.EXPECTED_MM, it))
            }
            NumField("Meas X mm", state.measuredXMmText, Modifier.weight(1f)) {
                onAction(DiagnosticsAction.UpdateField(ConfigField.MEASURED_X_MM, it))
            }
            NumField("Meas Y mm", state.measuredYMmText, Modifier.weight(1f)) {
                onAction(DiagnosticsAction.UpdateField(ConfigField.MEASURED_Y_MM, it))
            }
        }
        OutlinedButton(
            onClick = { onAction(DiagnosticsAction.ApplyRulerCalibration) },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Calculate Calibrated Steps/mm")
        }

        state.configBanner?.let { msg ->
            Text(text = msg, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
private fun NumField(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    onValueChange: (String) -> Unit
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label, style = MaterialTheme.typography.labelSmall) },
        singleLine = true,
        modifier = modifier
    )
}