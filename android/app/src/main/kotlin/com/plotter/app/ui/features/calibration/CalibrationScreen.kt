package com.plotter.app.ui.features.calibration

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.plotter.app.ui.components.PanelCard
import com.plotter.app.ui.components.ToggleRow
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
    val state by viewModel.state.collectAsStateWithLifecycle()
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "ruler") {
            PanelCard(title = "Ruler Steps/mm Wizard") {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = state.expectedMm, onValueChange = { v -> viewModel.update { it.copy(expectedMm = v.filter { c -> c.isDigit() || c == '.' }) } }, label = { Text("Target mm") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = state.measuredXMm, onValueChange = { v -> viewModel.update { it.copy(measuredXMm = v.filter { c -> c.isDigit() || c == '.' }) } }, label = { Text("Meas X") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = state.measuredYMm, onValueChange = { v -> viewModel.update { it.copy(measuredYMm = v.filter { c -> c.isDigit() || c == '.' }) } }, label = { Text("Meas Y") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                OutlinedButton(onClick = viewModel::applyRuler, modifier = Modifier.fillMaxWidth()) { Text("Calculate Calibrated Steps/mm") }
            }
        }
        item(key = "machine") {
            PanelCard(title = "Firmware Config (boot=${state.bootIdHex})") {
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
                    OutlinedTextField(value = state.stepsX, onValueChange = { v -> viewModel.update { it.copy(stepsX = v.filter(Char::isDigit)) } }, label = { Text("Steps X") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = state.stepsY, onValueChange = { v -> viewModel.update { it.copy(stepsY = v.filter(Char::isDigit)) } }, label = { Text("Steps Y") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = state.stepsZ, onValueChange = { v -> viewModel.update { it.copy(stepsZ = v.filter(Char::isDigit)) } }, label = { Text("Steps Z") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = state.backlashX, onValueChange = { v -> viewModel.update { it.copy(backlashX = v.filter(Char::isDigit)) } }, label = { Text("BL X") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = state.backlashY, onValueChange = { v -> viewModel.update { it.copy(backlashY = v.filter(Char::isDigit)) } }, label = { Text("BL Y") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = state.drawUs, onValueChange = { v -> viewModel.update { it.copy(drawUs = v.filter(Char::isDigit)) } }, label = { Text("Draw us") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = state.maxX, onValueChange = { v -> viewModel.update { it.copy(maxX = v.filter(Char::isDigit)) } }, label = { Text("Max X") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = state.maxY, onValueChange = { v -> viewModel.update { it.copy(maxY = v.filter(Char::isDigit)) } }, label = { Text("Max Y") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = state.rapidUs, onValueChange = { v -> viewModel.update { it.copy(rapidUs = v.filter(Char::isDigit)) } }, label = { Text("Rapid us") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = state.zUp, onValueChange = { v -> viewModel.update { it.copy(zUp = v.filter { c -> c.isDigit() || c == '-' }) } }, label = { Text("Z Up (.01mm)") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = state.zDown, onValueChange = { v -> viewModel.update { it.copy(zDown = v.filter { c -> c.isDigit() || c == '-' }) } }, label = { Text("Z Dn (.01mm)") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                ToggleRow("Persist to NVS", state.persistNvs, viewModel::setPersistNvs)
                if (state.connected && !state.canEdit) {
                    Text("Pause or finish active job before pushing config.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = viewModel::refresh, enabled = state.connected, modifier = Modifier.weight(1f)) { Text("Read") }
                    Button(onClick = viewModel::push, enabled = state.canEdit, modifier = Modifier.weight(1f)) { Text("Push") }
                }
                state.banner?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
            }
        }
    }
}