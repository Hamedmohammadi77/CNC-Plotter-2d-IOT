package com.plotter.app.ui.panels.control

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.plotter.app.ui.components.PanelCard
import com.plotter.protocol.PlotterAxis
import com.plotter.protocol.ProtocolContract
import com.plotter.protocol.SystemState
import com.plotter.protocol.ZeroMask
import kotlin.math.roundToInt

private val JogStepOptions = listOf(1 to "1", 10 to "10", 65 to "65 (~1mm)", 326 to "326 (~5mm)")

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun JoggerPanel(
    state: ControlState,
    onAction: (ControlAction) -> Unit,
    modifier: Modifier = Modifier
) {
    val idleReady = state.connected && state.systemState == SystemState.IDLE

    PanelCard(title = "Manual Jogger & Calibration Controls", modifier = modifier) {
        Text("Step Size (half-steps)", style = MaterialTheme.typography.labelMedium)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            for ((steps, label) in JogStepOptions) {
                FilterChip(
                    selected = state.jogStepSize == steps,
                    onClick = { onAction(ControlAction.SetJogStepSize(steps)) },
                    label = { Text(label) }
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Step Delay: ${state.jogDelayUs} us", style = MaterialTheme.typography.labelMedium)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text("Bypass Limits", style = MaterialTheme.typography.labelSmall)
                Switch(
                    checked = state.bypassSoftLimits,
                    onCheckedChange = { onAction(ControlAction.SetBypassSoftLimits(it)) }
                )
            }
        }
        Slider(
            value = state.jogDelayUs.toFloat(),
            onValueChange = { onAction(ControlAction.SetJogDelayUs(it.roundToInt())) },
            valueRange = ProtocolContract.MIN_STEP_DELAY_US.toFloat()..4000f
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier.weight(2f),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Button(
                    onClick = { onAction(ControlAction.Jog(PlotterAxis.Y, +1)) },
                    enabled = idleReady
                ) {
                    Text("+Y")
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Button(
                        onClick = { onAction(ControlAction.Jog(PlotterAxis.X, -1)) },
                        enabled = idleReady
                    ) {
                        Text("-X")
                    }
                    OutlinedButton(
                        onClick = { onAction(ControlAction.Home(includeZ = false)) },
                        enabled = idleReady
                    ) {
                        Text("0,0")
                    }
                    Button(
                        onClick = { onAction(ControlAction.Jog(PlotterAxis.X, +1)) },
                        enabled = idleReady
                    ) {
                        Text("+X")
                    }
                }
                Button(
                    onClick = { onAction(ControlAction.Jog(PlotterAxis.Y, -1)) },
                    enabled = idleReady
                ) {
                    Text("-Y")
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Button(
                    onClick = { onAction(ControlAction.Jog(PlotterAxis.Z, +1)) },
                    enabled = idleReady,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("+Z")
                }
                OutlinedButton(
                    onClick = { onAction(ControlAction.PenUp) },
                    enabled = idleReady,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Pen UP")
                }
                OutlinedButton(
                    onClick = { onAction(ControlAction.PenDown) },
                    enabled = idleReady,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Pen DN")
                }
                Button(
                    onClick = { onAction(ControlAction.Jog(PlotterAxis.Z, -1)) },
                    enabled = idleReady,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("-Z")
                }
            }
        }

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            OutlinedButton(onClick = { onAction(ControlAction.SetZero(ZeroMask.XY)) }, enabled = idleReady) {
                Text("Zero XY")
            }
            OutlinedButton(onClick = { onAction(ControlAction.SetZero(ZeroMask.ALL)) }, enabled = idleReady) {
                Text("Zero ALL")
            }
            OutlinedButton(onClick = { onAction(ControlAction.Home(includeZ = true)) }, enabled = idleReady) {
                Text("Home XYZ")
            }
            OutlinedButton(onClick = { onAction(ControlAction.Deenergize) }, enabled = state.connected) {
                Text("Coils OFF")
            }
        }

        Text("Chiptune Motor Audio Test", style = MaterialTheme.typography.labelMedium)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = { onAction(ControlAction.PlayJingle(0)) },
                enabled = idleReady,
                modifier = Modifier.weight(1f)
            ) {
                Text("Startup")
            }
            OutlinedButton(
                onClick = { onAction(ControlAction.PlayJingle(1)) },
                enabled = idleReady,
                modifier = Modifier.weight(1f)
            ) {
                Text("Victory")
            }
            OutlinedButton(
                onClick = { onAction(ControlAction.PlayJingle(2)) },
                enabled = idleReady,
                modifier = Modifier.weight(1f)
            ) {
                Text("Alert")
            }
        }

        state.commandBanner?.let { msg ->
            Text(
                text = msg,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}