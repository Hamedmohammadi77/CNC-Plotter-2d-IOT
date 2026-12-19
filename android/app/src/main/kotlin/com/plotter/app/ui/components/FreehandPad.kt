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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.plotter.app.ui.theme.AtelierTheme
import com.plotter.engine.Point2D
import kotlin.math.hypot

/**
 * Freehand drawing pad with exact edge-to-edge touch mapping:
 * subtracts the visual 10.dp inset padding inside toNorm() so drawn ink tracks directly under the finger.
 */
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
    val padPx = with(LocalDensity.current) { 10.dp.toPx() }

    fun toNorm(pos: Offset): Point2D {
        val pw = (canvasSize.width - padPx * 2f).coerceAtLeast(1f)
        val ph = (canvasSize.height - padPx * 2f).coerceAtLeast(1f)
        return Point2D(
            xMm = ((pos.x - padPx) / pw).coerceIn(0f, 1f),
            yMm = (1f - (pos.y - padPx) / ph).coerceIn(0f, 1f)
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
                .pointerInput(padPx) {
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
                val pw = (size.width - padPx * 2f).coerceAtLeast(1f)
                val ph = (size.height - padPx * 2f).coerceAtLeast(1f)
                val tick = 8.dp.toPx()
                val tickW = 1.5.dp.toPx()

                for (i in 1..3) {
                    val gx = padPx + pw * (i / 4f)
                    val gy = padPx + ph * (i / 4f)
                    drawLine(c.bedGrid, Offset(gx, padPx), Offset(gx, padPx + ph), 1f)
                    drawLine(c.bedGrid, Offset(padPx, gy), Offset(padPx + pw, gy), 1f)
                }
                drawLine(c.bedTick, Offset(padPx, padPx), Offset(padPx + tick, padPx), tickW)
                drawLine(c.bedTick, Offset(padPx, padPx), Offset(padPx, padPx + tick), tickW)
                drawLine(c.bedTick, Offset(padPx + pw, padPx), Offset(padPx + pw - tick, padPx), tickW)
                drawLine(c.bedTick, Offset(padPx + pw, padPx), Offset(padPx + pw, padPx + tick), tickW)
                drawLine(c.bedTick, Offset(padPx, padPx + ph), Offset(padPx + tick, padPx + ph), tickW)
                drawLine(c.bedTick, Offset(padPx, padPx + ph), Offset(padPx, padPx + ph - tick), tickW)
                drawLine(c.bedTick, Offset(padPx + pw, padPx + ph), Offset(padPx + pw - tick, padPx + ph), tickW)
                drawLine(c.bedTick, Offset(padPx + pw, padPx + ph), Offset(padPx + pw, padPx + ph - tick), tickW)

                val strokeStyle = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                fun drawNormStroke(pts: List<Point2D>, color: Color) {
                    if (pts.size < 2) return
                    val path = Path().apply {
                        moveTo(padPx + pts[0].xMm * pw, padPx + (1f - pts[0].yMm) * ph)
                        for (i in 1 until pts.size) {
                            lineTo(padPx + pts[i].xMm * pw, padPx + (1f - pts[i].yMm) * ph)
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
