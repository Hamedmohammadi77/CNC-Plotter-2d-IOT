package com.plotter.app.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.plotter.app.ui.theme.AtelierTheme
import com.plotter.engine.VectorDocument
import com.plotter.transport.LiveStroke

@Immutable
data class ToolheadPos(
    val xMm: Float = 0f,
    val yMm: Float = 0f,
    val zMm: Float = 5f,
    val penDown: Boolean = false
)

@Composable
fun DigitalTwinCanvas(
    bedMaxXMm: Float,
    bedMaxYMm: Float,
    plannedDocument: VectorDocument?,
    showPlannedOverlay: Boolean,
    showTravelLines: Boolean,
    toolheadProvider: () -> ToolheadPos,
    inkStrokesProvider: () -> List<LiveStroke>,
    modifier: Modifier = Modifier
) {
    val c = AtelierTheme.colors
    val safeMaxX = bedMaxXMm.coerceAtLeast(1f)
    val safeMaxY = bedMaxYMm.coerceAtLeast(1f)
    val aspect = (safeMaxX / safeMaxY).coerceIn(0.6f, 1.8f)

    DebossedWell(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(aspect),
        cornerRadius = 14.dp,
        fillColor = c.bedPaper,
        contentPadding = PaddingValues(0.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .drawWithCache {
                    val pad = 12.dp.toPx()
                    val plotW = (size.width - pad * 2f).coerceAtLeast(1f)
                    val plotH = (size.height - pad * 2f).coerceAtLeast(1f)
                    fun sx(mm: Float): Float = pad + (mm / safeMaxX) * plotW
                    fun sy(mm: Float): Float = pad + plotH - (mm / safeMaxY) * plotH

                    val gridPath = Path().apply {
                        var gx = 0f
                        while (gx <= safeMaxX + 0.01f) {
                            moveTo(sx(gx), pad); lineTo(sx(gx), pad + plotH); gx += 10f
                        }
                        var gy = 0f
                        while (gy <= safeMaxY + 0.01f) {
                            moveTo(pad, sy(gy)); lineTo(pad + plotW, sy(gy)); gy += 10f
                        }
                    }
                    val plannedPath = Path().apply {
                        if (showPlannedOverlay && plannedDocument != null) {
                            for (line in plannedDocument.polylines) {
                                if (line.points.size < 2) continue
                                moveTo(sx(line.points[0].xMm), sy(line.points[0].yMm))
                                for (i in 1 until line.points.size) {
                                    lineTo(sx(line.points[i].xMm), sy(line.points[i].yMm))
                                }
                            }
                        }
                    }
                    val tick = 9.dp.toPx()
                    val travelEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f)
                    val gridStroke = Stroke(width = 1f)
                    val borderStroke = Stroke(width = 1.4f)
                    val plannedStroke = Stroke(width = 2.2f)
                    val tickStroke = 1.6.dp.toPx()

                    onDrawBehind {
                        drawPath(gridPath, color = c.bedGrid, style = gridStroke)
                        drawRect(c.bedGrid.copy(alpha = 0.9f), Offset(pad, pad), Size(plotW, plotH), style = borderStroke)

                        drawLine(c.bedTick, Offset(pad, pad), Offset(pad + tick, pad), tickStroke)
                        drawLine(c.bedTick, Offset(pad, pad), Offset(pad, pad + tick), tickStroke)
                        drawLine(c.bedTick, Offset(pad + plotW, pad), Offset(pad + plotW - tick, pad), tickStroke)
                        drawLine(c.bedTick, Offset(pad + plotW, pad), Offset(pad + plotW, pad + tick), tickStroke)
                        drawLine(c.bedTick, Offset(pad, pad + plotH), Offset(pad + tick, pad + plotH), tickStroke)
                        drawLine(c.bedTick, Offset(pad, pad + plotH), Offset(pad, pad + plotH - tick), tickStroke)
                        drawLine(c.bedTick, Offset(pad + plotW, pad + plotH), Offset(pad + plotW - tick, pad + plotH), tickStroke)
                        drawLine(c.bedTick, Offset(pad + plotW, pad + plotH), Offset(pad + plotW, pad + plotH - tick), tickStroke)

                        if (showPlannedOverlay) {
                            drawPath(plannedPath, color = c.bedPlanned, style = plannedStroke)
                        }
                        for (s in inkStrokesProvider()) {
                            val a = Offset(sx(s.x1Mm), sy(s.y1Mm))
                            val b = Offset(sx(s.x2Mm), sy(s.y2Mm))
                            if (s.penDown) {
                                val p = (-s.zMm).coerceIn(0f, 1f)
                                val inkCol = if (p > 0.35f) c.bedInkHeavy else c.bedInk
                                drawLine(inkCol, a, b, strokeWidth = 2f + p * 2.2f)
                            } else if (showTravelLines) {
                                drawLine(c.bedTravel, a, b, strokeWidth = 1.5f, pathEffect = travelEffect)
                            }
                        }
                        val pos = toolheadProvider()
                        val center = Offset(sx(pos.xMm.coerceIn(0f, safeMaxX)), sy(pos.yMm.coerceIn(0f, safeMaxY)))
                        val penCol = if (pos.penDown) c.accentPrimary else c.copper
                        drawLine(penCol.copy(alpha = 0.65f), Offset(center.x - 14f, center.y), Offset(center.x + 14f, center.y), 1.5f)
                        drawLine(penCol.copy(alpha = 0.65f), Offset(center.x, center.y - 14f), Offset(center.x, center.y + 14f), 1.5f)
                        drawCircle(penCol, radius = 6.dp.toPx(), center = center)
                        drawCircle(if (c.isDark) c.inkPrimary else Color.White, radius = 2.dp.toPx(), center = center)
                    }
                }
        )
    }
}