package com.plotter.app.ui.panels.telemetry

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.plotter.app.ui.components.CoilLed
import com.plotter.app.ui.components.StatusPill
import com.plotter.protocol.ErrorCode
import com.plotter.protocol.ProtocolContract
import com.plotter.protocol.SystemState
import com.plotter.transport.ConnectionStatus
import java.util.Locale

@Composable
fun TelemetryBarPanel(
    state: TelemetryBarState,
    onAction: (TelemetryBarAction) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 3.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val connected = state.connectionStatus == ConnectionStatus.Connected
                    StatusPill(
                        label = state.targetBadge,
                        containerColor = if (connected) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.surfaceVariant,
                        contentColor = if (connected) MaterialTheme.colorScheme.onSecondary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    StatusPill(
                        label = state.systemState.name,
                        containerColor = when (state.systemState) {
                            SystemState.STREAMING -> MaterialTheme.colorScheme.primary
                            SystemState.HOLD_PAUSED -> MaterialTheme.colorScheme.tertiary
                            SystemState.ERROR, SystemState.ESTOP_LATCH -> MaterialTheme.colorScheme.error
                            SystemState.BOOTING, SystemState.IDLE, SystemState.HOMING -> MaterialTheme.colorScheme.surfaceVariant
                        },
                        contentColor = when (state.systemState) {
                            SystemState.STREAMING -> MaterialTheme.colorScheme.onPrimary
                            SystemState.HOLD_PAUSED -> MaterialTheme.colorScheme.onBackground
                            SystemState.ERROR, SystemState.ESTOP_LATCH -> MaterialTheme.colorScheme.onError
                            SystemState.BOOTING, SystemState.IDLE, SystemState.HOMING -> MaterialTheme.colorScheme.onSurface
                        }
                    )
                    if (state.dryRun) {
                        StatusPill("DRY", MaterialTheme.colorScheme.tertiary, MaterialTheme.colorScheme.onBackground)
                    }
                    state.pingRttMs?.let { rtt ->
                        Text(
                            text = "${rtt}ms",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (state.systemState == SystemState.ESTOP_LATCH || state.errorCode != ErrorCode.NONE) {
                        OutlinedButton(
                            onClick = { onAction(TelemetryBarAction.ClearError) },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                            modifier = Modifier.height(32.dp)
                        ) {
                            Text("CLEAR", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                    Button(
                        onClick = { onAction(TelemetryBarAction.EmergencyStop) },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError
                        ),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                        modifier = Modifier.height(32.dp)
                    ) {
                        Text("E-STOP", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = String.format(Locale.US, "X:%05.2f  Y:%05.2f  Z:%+05.2f", state.xMm, state.yMm, state.zMm),
                    style = MaterialTheme.typography.labelMedium,
                    fontFamily = FontFamily.Monospace
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (state.penDown) "PEN:DN" else "PEN:UP",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (state.penDown) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (state.zeroed) {
                        Text("Z0", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
                    }
                    CoilLed("X", state.coilX)
                    CoilLed("Y", state.coilY)
                    CoilLed("Z", state.coilZ)
                }
            }

            val usedSlots = (ProtocolContract.RING_BUFFER_CAPACITY - state.freeSlots)
                .coerceIn(0, ProtocolContract.RING_BUFFER_CAPACITY)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "BUF $usedSlots/${ProtocolContract.RING_BUFFER_CAPACITY}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                LinearProgressIndicator(
                    progress = { usedSlots.toFloat() / ProtocolContract.RING_BUFFER_CAPACITY.toFloat() },
                    modifier = Modifier
                        .weight(1f)
                        .height(5.dp)
                )
                if (state.errorCode != ErrorCode.NONE) {
                    Text(
                        text = state.errorCode.name,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }

            if (state.canRecoverJob) {
                Button(
                    onClick = { onAction(TelemetryBarAction.RecoverJob) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Resume Interrupted Plot (boot_id matched)")
                }
            }
        }
    }
}