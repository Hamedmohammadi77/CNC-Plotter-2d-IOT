package com.plotter.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.plotter.engine.ParamSpec
import com.plotter.engine.ParamValues
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PluginParamsEditor(
    specs: List<ParamSpec>,
    values: ParamValues,
    onParamChanged: (String, Any) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (spec in specs) {
            when (spec) {
                is ParamSpec.FloatRange -> {
                    val v = values.float(spec)
                    Text(String.format(Locale.US, "%s: %.2f", spec.label, v), style = MaterialTheme.typography.labelMedium)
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
                    Text("${spec.label}: $v", style = MaterialTheme.typography.labelMedium)
                    Slider(
                        value = v.toFloat(),
                        onValueChange = { onParamChanged(spec.key, it.roundToInt()) },
                        valueRange = spec.min.toFloat()..spec.max.toFloat()
                    )
                }
                is ParamSpec.Toggle -> Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(spec.label, style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = values.bool(spec), onCheckedChange = { onParamChanged(spec.key, it) })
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