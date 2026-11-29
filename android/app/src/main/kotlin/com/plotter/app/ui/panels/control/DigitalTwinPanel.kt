package com.plotter.app.ui.panels.control

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.plotter.app.ui.components.PanelCard
import com.plotter.engine.VectorDocument
import com.plotter.simulator.VirtualStroke

@Composable
fun DigitalTwinPanel(
    bedMaxXMm: Float,
    bedMaxYMm: Float,
    plannedDocument: VectorDocument?,
    showPlannedOverlay: Boolean,
    showTravelLines: Boolean,
    toolheadProvider: () -> ToolheadPos,
    inkStrokesProvider: () -> List<VirtualStroke>,
    onAction: (ControlAction) -> Unit,
    modifier: Modifier = Modifier
) {
    val safeMaxX = bedMaxXMm.coerceAtLeast(1f)
    val safeMaxY = bedMaxYMm.coerceAtLeast(1f)
    val aspect = (safeMaxX / safeMaxY).coerceIn(0.5f, 2f)

    PanelCard(
        title = "Live Digital Twin (${safeMaxX.toInt()}×${safeMaxY.toInt()} mm)",
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(
                selected = showPlannedOverlay,
                onClick = { onAction(ControlAction.SetShowPlanned(!showPlannedOverlay)) },
                label = { Text("Planned") }
            )
            FilterChip(
                selected = showTravelLines,
                onClick = { onAction(ControlAction.SetShowTravel(!showTravelLines)) },
                label = { Text("Travel") }
            )
            OutlinedButton(onClick = { onAction(ControlAction.ClearVirtualPaper) }) {
                Text("Clear Ink")
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(aspect)
                .clip(RoundedCornerShape(8.dp))
                .background(Color(0xFF0A0F1C))
                .drawWithCache {
                    val pad = 12.dp.toPx()
                    val plotW = (size.width - pad * 2f).coerceAtLeast(1f)
                    val plotH = (size.height - pad * 2f).coerceAtLeast(1f)

                    fun toScreenX(mm: Float): Float = pad + (mm / safeMaxX) * plotW
                    fun toScreenY(mm: Float): Float = pad + plotH - (mm / safeMaxY) * plotH

                    val gridPath = Path().apply {
                        val stepMm = 10f
                        var gx = 0f
                        while (gx <= safeMaxX + 0.01f) {
                            val sx = toScreenX(gx)
                            moveTo(sx, pad)
                            lineTo(sx, pad + plotH)
                            gx += stepMm
                        }
                        var gy = 0f
                        while (gy <= safeMaxY + 0.01f) {
                            val sy = toScreenY(gy)
                            moveTo(pad, sy)
                            lineTo(pad + plotW, sy)
                            gy += stepMm
                        }
                    }

                    val plannedPath = Path().apply {
                        if (showPlannedOverlay && plannedDocument != null) {
                            for (line in plannedDocument.polylines) {
                                if (line.points.size < 2) continue
                                val first = line.points.first()
                                moveTo(toScreenX(first.xMm), toScreenY(first.yMm))
                                for (i in 1 until line.points.size) {
                                    val pt = line.points[i]
                                    lineTo(toScreenX(pt.xMm), toScreenY(pt.yMm))
                                }
                            }
                        }
                    }

                    val travelEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f)
                    val gridStroke = Stroke(width = 1f)
                    val borderStroke = Stroke(width = 2f)
                    val plannedStroke = Stroke(width = 2.2f)

                    onDrawBehind {
                        drawPath(gridPath, color = Color(0xFF1E293B), style = gridStroke)
                        drawRect(
                            color = Color(0xFF334155),
                            topLeft = Offset(pad, pad),
                            size = androidx.compose.ui.geometry.Size(plotW, plotH),
                            style = borderStroke
                        )

                        if (showPlannedOverlay) {
                            drawPath(plannedPath, color = Color(0x6694A3B8), style = plannedStroke)
                        }

                        val strokes = inkStrokesProvider()
                        for (s in strokes) {
                            val start = Offset(toScreenX(s.x1Mm), toScreenY(s.y1Mm))
                            val end = Offset(toScreenX(s.x2Mm), toScreenY(s.y2Mm))
                            if (s.isPenDown) {
                                val pressure = ((-s.zMm) / 1.0f).coerceIn(0f, 1f)
                                val width = 2.2f + pressure * 2.6f
                                val color = Color(
                                    red = 0.22f * (1f - pressure),
                                    green = 0.74f + 0.20f * pressure,
                                    blue = 0.97f - 0.35f * pressure,
                                    alpha = 1f
                                )
                                drawLine(color = color, start = start, end = end, strokeWidth = width)
                            } else if (showTravelLines) {
                                drawLine(
                                    color = Color(0x88F59E0B),
                                    start = start,
                                    end = end,
                                    strokeWidth = 1.4f,
                                    pathEffect = travelEffect
                                )
                            }
                        }

                        val pos = toolheadProvider()
                        val penCenter = Offset(
                            toScreenX(pos.xMm.coerceIn(0f, safeMaxX)),
                            toScreenY(pos.yMm.coerceIn(0f, safeMaxY))
                        )
                        val penColor = if (pos.penDown) Color(0xFF22C55E) else Color(0xFFF59E0B)
                        drawLine(
                            color = penColor.copy(alpha = 0.55f),
                            start = Offset(penCenter.x - 14f, penCenter.y),
                            end = Offset(penCenter.x + 14f, penCenter.y),
                            strokeWidth = 1.5f
                        )
                        drawLine(
                            color = penColor.copy(alpha = 0.55f),
                            start = Offset(penCenter.x, penCenter.y - 14f),
                            end = Offset(penCenter.x, penCenter.y + 14f),
                            strokeWidth = 1.5f
                        )
                        drawCircle(color = penColor, radius = 6.dp.toPx(), center = penCenter)
                        drawCircle(color = Color.White, radius = 2.dp.toPx(), center = penCenter)
                    }
                }
        )

        Text(
            text = "Origin (0,0) = Bottom-Left | Cyan/Green = Virtual Ink (thickness = Z pressure) | Dashed = Travel",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}