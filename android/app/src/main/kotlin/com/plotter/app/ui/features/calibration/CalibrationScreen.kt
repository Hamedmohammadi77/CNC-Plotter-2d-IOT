package com.plotter.app.ui.features.calibration

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.plotter.app.ui.components.BrassPrimaryButton
import com.plotter.app.ui.components.GlassOutlinedButton
import com.plotter.app.ui.components.PanelCard
import com.plotter.app.ui.components.ToggleRow
import com.plotter.app.ui.theme.AtelierTheme
import com.plotter.protocol.AxisInvertMask
import com.plotter.protocol.BacklashMode
import org.koin.androidx.compose.koinViewModel

private val AxisBits = listOf(
    AxisInvertMask.INVERT_X to "INV_X",
    AxisInvertMask.INVERT_Y to "INV_Y",
    AxisInvertMask.INVERT_Z to "INV_Z",
    AxisInvertMask.SWAP_XY to "SWAP_XY"
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CalibrationRouteScreen(
    modifier: Modifier = Modifier,
    viewModel: CalibrationViewModel = koinViewModel()
) {
    val c = AtelierTheme.colors
    val state by viewModel.state.collectAsStateWithLifecycle()
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "ruler") {
            PanelCard(title = "Ruler Steps/mm Wizard") {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = state.expectedMm, onValueChange = { v -> viewModel.update { it.copy(expectedMm = v.filter { ch -> ch.isDigit() || ch == '.' }) } }, label = { Text("Target mm") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = state.measuredXMm, onValueChange = { v -> viewModel.update { it.copy(measuredXMm = v.filter { ch -> ch.isDigit() || ch == '.' }) } }, label = { Text("Meas X") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = state.measuredYMm, onValueChange = { v -> viewModel.update { it.copy(measuredYMm = v.filter { ch -> ch.isDigit() || ch == '.' }) } }, label = { Text("Meas Y") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                GlassOutlinedButton(label = "Calculate Steps/mm", onClick = viewModel::applyRuler, modifier = Modifier.fillMaxWidth())
            }
        }
        item(key = "machine") {
            PanelCard(
                title = "Machine Config",
                trailing = {
                    Text(state.bootIdHex, style = MaterialTheme.typography.labelSmall.merge(AtelierTheme.monoTabular), color = c.brass)
                }
            ) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for ((bit, label) in AxisBits) {
                        FilterChip(selected = (state.axisInvertMask and bit) != 0, onClick = { viewModel.toggleAxis(bit) }, label = { Text(label) })
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = state.backlashMode == BacklashMode.FIRMWARE, onClick = { viewModel.setBacklashMode(BacklashMode.FIRMWARE) }, label = { Text("FW Backlash") })
                    FilterChip(selected = state.backlashMode == BacklashMode.DISABLED, onClick = { viewModel.setBacklashMode(BacklashMode.DISABLED) }, label = { Text("Disabled") })
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = state.stepsXMm, onValueChange = { v -> viewModel.update { it.copy(stepsXMm = filterDec(v)) } }, label = { Text("X st/mm") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = state.stepsYMm, onValueChange = { v -> viewModel.update { it.copy(stepsYMm = filterDec(v)) } }, label = { Text("Y st/mm") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = state.stepsZMm, onValueChange = { v -> viewModel.update { it.copy(stepsZMm = filterDec(v)) } }, label = { Text("Z st/mm") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = state.maxXMm, onValueChange = { v -> viewModel.update { it.copy(maxXMm = filterDec(v)) } }, label = { Text("Max X mm") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = state.maxYMm, onValueChange = { v -> viewModel.update { it.copy(maxYMm = filterDec(v)) } }, label = { Text("Max Y mm") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = state.zUpMm, onValueChange = { v -> viewModel.update { it.copy(zUpMm = filterSignedDec(v)) } }, label = { Text("Z Up mm") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = state.zDownMm, onValueChange = { v -> viewModel.update { it.copy(zDownMm = filterSignedDec(v)) } }, label = { Text("Z Down mm") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = state.backlashX, onValueChange = { v -> viewModel.update { it.copy(backlashX = v.filter(Char::isDigit)) } }, label = { Text("BL X st") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = state.backlashY, onValueChange = { v -> viewModel.update { it.copy(backlashY = v.filter(Char::isDigit)) } }, label = { Text("BL Y st") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = state.drawUs, onValueChange = { v -> viewModel.update { it.copy(drawUs = v.filter(Char::isDigit)) } }, label = { Text("Draw us") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = state.rapidUs, onValueChange = { v -> viewModel.update { it.copy(rapidUs = v.filter(Char::isDigit)) } }, label = { Text("Rapid us") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                ToggleRow("Persist to NVS", state.persistNvs, viewModel::setPersistNvs)
                if (state.connected && !state.canEdit) {
                    Text("Pause or finish active job before pushing config.", style = MaterialTheme.typography.labelSmall, color = c.copper)
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GlassOutlinedButton(label = "Read", onClick = viewModel::refresh, enabled = state.connected, modifier = Modifier.weight(1f))
                    BrassPrimaryButton(label = "Push", onClick = viewModel::push, enabled = state.canEdit, modifier = Modifier.weight(1f))
                }
                state.banner?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = c.accentPrimary) }
            }
        }
        item(key = "advanced") {
            PanelCard(
                title = "Advanced Timing & Z Limits",
                trailing = {
                    IconButton(onClick = viewModel::toggleAdvanced) {
                        Icon(
                            if (state.showAdvanced) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                            contentDescription = "Toggle advanced settings",
                            tint = c.brass
                        )
                    }
                }
            ) {
                AnimatedVisibility(visible = state.showAdvanced) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(value = state.zMinMm, onValueChange = { v -> viewModel.update { it.copy(zMinMm = filterSignedDec(v)) } }, label = { Text("Z Min mm") }, singleLine = true, modifier = Modifier.weight(1f))
                            OutlinedTextField(value = state.zMaxMm, onValueChange = { v -> viewModel.update { it.copy(zMaxMm = filterSignedDec(v)) } }, label = { Text("Z Max mm") }, singleLine = true, modifier = Modifier.weight(1f))
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(value = state.zDelayUs, onValueChange = { v -> viewModel.update { it.copy(zDelayUs = v.filter(Char::isDigit)) } }, label = { Text("Z us") }, singleLine = true, modifier = Modifier.weight(1f))
                            OutlinedTextField(value = state.penSettleMs, onValueChange = { v -> viewModel.update { it.copy(penSettleMs = v.filter(Char::isDigit)) } }, label = { Text("Settle ms") }, singleLine = true, modifier = Modifier.weight(1f))
                            OutlinedTextField(value = state.coilIdleTimeoutMs, onValueChange = { v -> viewModel.update { it.copy(coilIdleTimeoutMs = v.filter(Char::isDigit)) } }, label = { Text("Idle ms") }, singleLine = true, modifier = Modifier.weight(1f))
                        }
                        Text("Idle cutoff clamped to 100..2000 ms on ESP32; delays >= 700 us.", style = MaterialTheme.typography.labelSmall, color = c.inkSecondary)
                    }
                }
            }
        }
    }
}

private fun filterDec(value: String): String = value.filter { it.isDigit() || it == '.' }
private fun filterSignedDec(value: String): String = value.filter { it.isDigit() || it == '.' || it == '-' }