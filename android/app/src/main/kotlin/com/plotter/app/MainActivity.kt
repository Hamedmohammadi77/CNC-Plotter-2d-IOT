package com.plotter.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.plotter.app.ui.theme.PlotterTheme
import com.plotter.engine.EngineModuleInfo
import com.plotter.protocol.ProtocolContract
import com.plotter.simulator.SimulatorModuleInfo
import com.plotter.transport.TransportModuleInfo

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            PlotterTheme {
                Step0ReadyScreen()
            }
        }
    }
}

@Composable
private fun Step0ReadyScreen() {
    val modules = listOf(
        ":core-protocol" to "v1.${ProtocolContract.PROTOCOL_VERSION} | Magic 0xAA55 / 0xBB55 | Buffer ${ProtocolContract.RING_BUFFER_CAPACITY}",
        ":core-simulator" to "${SimulatorModuleInfo.NAME} (ready for Step 2)",
        ":core-engine" to "${EngineModuleInfo.NAME} | JTS OK: ${EngineModuleInfo.verifyGeometryReady()}",
        ":core-transport" to "Default SoftAP ${TransportModuleInfo.DEFAULT_SOFTAP_HOST}:${TransportModuleInfo.DEFAULT_PORT}",
        ":app" to "Compose + Material 3 + Koin + CameraX + ZXing-C++ cached"
    )

    Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Build,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Column {
                    Text(
                        text = "CNC Plotter Diagnostics",
                        style = MaterialTheme.typography.headlineSmall
                    )
                    Text(
                        text = "Step 0 Scaffold & Day-1 Offline Cache Verified",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(modifier = Modifier.height(4.dp))

            modules.forEach { (name, detail) ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant
                    )
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.CheckCircle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary
                        )
                        Column {
                            Text(text = name, style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = detail,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}