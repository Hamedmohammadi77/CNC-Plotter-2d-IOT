package com.plotter.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.plotter.app.ui.theme.AtelierTheme
import com.plotter.engine.Point2D
import kotlin.math.hypot

@Composable
fun FreehandPad(
    strokes: List<List<Point2D>>,
    onStrokeFinished: (List<Point2D>) -> Unit,
    modifier: Modifier = Modifier
) {
    val c = AtelierTheme.colors
    val latestCallback by rememberUpdatedState(onStrokeFinished)
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    var activeStroke by remember { mutableStateOf<List<Point2D>>(emptyList()) }

    fun toNorm(pos: Offset): Point2D {
        val w = canvasSize.width.coerceAtLeast(1).toFloat()
        val h = canvasSize.height.coerceAtLeast(1).toFloat()
        return Point2D(
            xMm = (pos.x / w).coerceIn(0f, 1f),
            yMm = (1f - pos.y / h).coerceIn(0f, 1f)
        )
    }

    DebossedWell(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(1f),
        cornerRadius = 14.dp,
        fillColor = c.bedPaper,
        contentPadding = PaddingValues(0.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .onSizeChanged { canvasSize = it }
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        down.consume()
                        val pts = mutableListOf(toNorm(down.position))
                        activeStroke = pts.toList()
                        drag(down.id) { change ->
                            if (change.positionChange() != Offset.Zero) {
                                change.consume()
                                val n = toNorm(change.position)
                                val prev = pts.last()
                                if (hypot(n.xMm - prev.xMm, n.yMm - prev.yMm) >= 0.008f) {
                                    pts.add(n)
                                    activeStroke = pts.toList()
                                }
                            }
                        }
                        if (pts.size >= 2) {
                            latestCallback(pts.toList())
                        }
                        activeStroke = emptyList()
                    }
                }
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val pad = 10.dp.toPx()
                val pw = (size.width - pad * 2f).coerceAtLeast(1f)
                val ph = (size.height - pad * 2f).coerceAtLeast(1f)
                val tick = 8.dp.toPx()
                val tickW = 1.5.dp.toPx()

                for (i in 1..3) {
                    val gx = pad + pw * (i / 4f)
                    val gy = pad + ph * (i / 4f)
                    drawLine(c.bedGrid, Offset(gx, pad), Offset(gx, pad + ph), 1f)
                    drawLine(c.bedGrid, Offset(pad, gy), Offset(pad + pw, gy), 1f)
                }
                drawLine(c.bedTick, Offset(pad, pad), Offset(pad + tick, pad), tickW)
                drawLine(c.bedTick, Offset(pad, pad), Offset(pad, pad + tick), tickW)
                drawLine(c.bedTick, Offset(pad + pw, pad), Offset(pad + pw - tick, pad), tickW)
                drawLine(c.bedTick, Offset(pad + pw, pad), Offset(pad + pw, pad + tick), tickW)
                drawLine(c.bedTick, Offset(pad, pad + ph), Offset(pad + tick, pad + ph), tickW)
                drawLine(c.bedTick, Offset(pad, pad + ph), Offset(pad, pad + ph - tick), tickW)
                drawLine(c.bedTick, Offset(pad + pw, pad + ph), Offset(pad + pw - tick, pad + ph), tickW)
                drawLine(c.bedTick, Offset(pad + pw, pad + ph), Offset(pad + pw, pad + ph - tick), tickW)

                val strokeStyle = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                fun drawNormStroke(pts: List<Point2D>, color: androidx.compose.ui.graphics.Color) {
                    if (pts.size < 2) return
                    val path = Path().apply {
                        moveTo(pad + pts[0].xMm * pw, pad + (1f - pts[0].yMm) * ph)
                        for (i in 1 until pts.size) {
                            lineTo(pad + pts[i].xMm * pw, pad + (1f - pts[i].yMm) * ph)
                        }
                    }
                    drawPath(path, color = color, style = strokeStyle)
                }

                for (s in strokes) drawNormStroke(s, c.bedInk)
                drawNormStroke(activeStroke, c.brass)
            }
        }
    }
}