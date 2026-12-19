package com.plotter.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.plotter.app.ui.theme.AtelierTheme
import com.plotter.engine.VectorDocument
import com.plotter.transport.LiveStroke
import java.util.Locale

@Immutable
data class ToolheadPos(
    val xMm: Float = 0f,
    val yMm: Float = 0f,
    val zMm: Float = 5f,
    val penDown: Boolean = false
)

private class InkPathCache {
    var strokesRef: List<LiveStroke>? = null
    var widthPx: Float = -1f
    var heightPx: Float = -1f
    var maxX: Float = -1f
    var maxY: Float = -1f
    var showTravel: Boolean = false
    val light = Path()
    val heavy = Path()
    val travel = Path()
    var hasLight: Boolean = false
    var hasHeavy: Boolean = false
    var hasTravel: Boolean = false
}

@Composable
fun DigitalTwinCanvas(
    bedMaxXMm: Float,
    bedMaxYMm: Float,
    plannedDocument: VectorDocument?,
    showPlannedOverlay: Boolean,
    showTravelLines: Boolean,
    toolheadProvider: () -> ToolheadPos,
    inkStrokesProvider: () -> List<LiveStroke>,
    modifier: Modifier = Modifier,
    enablePanZoom: Boolean = true,
    plannedStrokeWidthPx: Float = 2.2f
) {
    val c = AtelierTheme.colors
    val safeMaxX = bedMaxXMm.coerceAtLeast(1f)
    val safeMaxY = bedMaxYMm.coerceAtLeast(1f)
    val aspect = (safeMaxX / safeMaxY).coerceIn(0.6f, 1.8f)

    var zoom by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    val isTransformed = zoom > 1.01f || pan.getDistanceSquared() > 4f
    val inkCache = remember { InkPathCache() }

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
                .clipToBounds()
                .then(
                    if (enablePanZoom) {
                        Modifier
                            .pointerInput(Unit) {
                                detectTapGestures(
                                    onDoubleTap = {
                                        zoom = 1f
                                        pan = Offset.Zero
                                    }
                                )
                            }
                            .pointerInput(Unit) {
                                awaitEachGesture {
                                    awaitFirstDown(requireUnconsumed = false)
                                    do {
                                        val event = awaitPointerEvent()
                                        val pressedCount = event.changes.count { it.pressed }
                                        val pinch = event.calculateZoom()
                                        val drag = event.calculatePan()
                                        if (pressedCount >= 2 || zoom > 1.01f) {
                                            val newZoom = (zoom * pinch).coerceIn(1f, 6f)
                                            val maxPanX = size.width * (newZoom - 1f) * 0.65f
                                            val maxPanY = size.height * (newZoom - 1f) * 0.65f
                                            val newPan = if (newZoom <= 1.01f) {
                                                Offset.Zero
                                            } else {
                                                Offset(
                                                    (pan.x + drag.x).coerceIn(-maxPanX, maxPanX),
                                                    (pan.y + drag.y).coerceIn(-maxPanY, maxPanY)
                                                )
                                            }
                                            zoom = newZoom
                                            pan = newPan
                                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                                        }
                                    } while (event.changes.any { it.pressed })
                                }
                            }
                    } else {
                        Modifier
                    }
                )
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
                        val lightInkStroke = Stroke(width = 2.4f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                        val heavyInkStroke = Stroke(width = 3.4f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                        val travelStroke = Stroke(width = 1.4f, pathEffect = travelEffect)
                        val tickStroke = 1.6.dp.toPx()

                        onDrawBehind {
                            val invZ = 1f / zoom.coerceAtLeast(1f)
                            withTransform({
                                translate(size.width / 2f + pan.x, size.height / 2f + pan.y)
                                scale(zoom, zoom, Offset.Zero)
                                translate(-size.width / 2f, -size.height / 2f)
                            }) {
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
                                    drawPath(
                                        plannedPath,
                                        color = c.bedPlanned,
                                        style = Stroke(width = plannedStrokeWidthPx * invZ, cap = StrokeCap.Round, join = StrokeJoin.Round)
                                    )
                                }

                                val strokes = inkStrokesProvider()
                                if (inkCache.strokesRef !== strokes ||
                                    inkCache.showTravel != showTravelLines ||
                                    inkCache.widthPx != size.width ||
                                    inkCache.heightPx != size.height ||
                                    inkCache.maxX != safeMaxX ||
                                    inkCache.maxY != safeMaxY
                                ) {
                                    inkCache.strokesRef = strokes
                                    inkCache.showTravel = showTravelLines
                                    inkCache.widthPx = size.width
                                    inkCache.heightPx = size.height
                                    inkCache.maxX = safeMaxX
                                    inkCache.maxY = safeMaxY
                                    inkCache.light.reset()
                                    inkCache.heavy.reset()
                                    inkCache.travel.reset()
                                    var hLight = false
                                    var hHeavy = false
                                    var hTravel = false
                                    for (s in strokes) {
                                        val ax = sx(s.x1Mm)
                                        val ay = sy(s.y1Mm)
                                        val bx = sx(s.x2Mm)
                                        val by = sy(s.y2Mm)
                                        if (s.penDown) {
                                            val p = (-s.zMm).coerceIn(0f, 1f)
                                            if (p > 0.35f) {
                                                inkCache.heavy.moveTo(ax, ay)
                                                inkCache.heavy.lineTo(bx, by)
                                                hHeavy = true
                                            } else {
                                                inkCache.light.moveTo(ax, ay)
                                                inkCache.light.lineTo(bx, by)
                                                hLight = true
                                            }
                                        } else if (showTravelLines) {
                                            inkCache.travel.moveTo(ax, ay)
                                            inkCache.travel.lineTo(bx, by)
                                            hTravel = true
                                        }
                                    }
                                    inkCache.hasLight = hLight
                                    inkCache.hasHeavy = hHeavy
                                    inkCache.hasTravel = hTravel
                                }

                                if (inkCache.hasTravel) drawPath(inkCache.travel, color = c.bedTravel, style = travelStroke)
                                if (inkCache.hasLight) drawPath(inkCache.light, color = c.bedInk, style = lightInkStroke)
                                if (inkCache.hasHeavy) drawPath(inkCache.heavy, color = c.bedInkHeavy, style = heavyInkStroke)

                                val pos = toolheadProvider()
                                val center = Offset(
                                    sx(pos.xMm.coerceIn(0f, safeMaxX)),
                                    sy(pos.yMm.coerceIn(0f, safeMaxY))
                                )
                                val penCol = if (pos.penDown) c.accentPrimary else c.copper
                                val arm = 14f * invZ
                                drawLine(penCol.copy(alpha = 0.65f), Offset(center.x - arm, center.y), Offset(center.x + arm, center.y), 1.5f * invZ)
                                drawLine(penCol.copy(alpha = 0.65f), Offset(center.x, center.y - arm), Offset(center.x, center.y + arm), 1.5f * invZ)
                                drawCircle(penCol, radius = 6.dp.toPx() * invZ, center = center)
                                drawCircle(if (c.isDark) c.inkPrimary else Color.White, radius = 2.dp.toPx() * invZ, center = center)
                            }
                        }
                    }
            )

            if (enablePanZoom && isTransformed) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp)
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(999.dp))
                        .background(c.glassFallback)
                        .border(1.dp, c.glassBorderMid, RoundedCornerShape(999.dp))
                        .clickable {
                            zoom = 1f
                            pan = Offset.Zero
                        }
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                ) {
                    Text(
                        text = String.format(Locale.US, "Reset Fit %.1fx", zoom),
                        style = MaterialTheme.typography.labelSmall.merge(AtelierTheme.monoTabular),
                        color = c.brass,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}