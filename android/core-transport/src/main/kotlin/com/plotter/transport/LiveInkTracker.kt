package com.plotter.transport

import com.plotter.protocol.StatusFlags
import com.plotter.protocol.TelemetryPayload
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class LiveStroke(
    val x1Mm: Float,
    val y1Mm: Float,
    val x2Mm: Float,
    val y2Mm: Float,
    val zMm: Float,
    val penDown: Boolean
)

class LiveInkTracker(private val maxStrokes: Int = 15_000) {
    private val _strokes = MutableStateFlow<List<LiveStroke>>(emptyList())
    val strokes: StateFlow<List<LiveStroke>> = _strokes.asStateFlow()

    private var lastX: Float? = null
    private var lastY: Float? = null

    fun record(telemetry: TelemetryPayload) {
        val nx = telemetry.currentX / 100f
        val ny = telemetry.currentY / 100f
        val nz = telemetry.currentZ / 100f
        val penDown = (telemetry.statusFlags and StatusFlags.PEN_DOWN) != 0
        val px = lastX
        val py = lastY
        lastX = nx
        lastY = ny
        if (px == null || py == null) return
        if (px == nx && py == ny) return
        val stroke = LiveStroke(px, py, nx, ny, nz, penDown)
        _strokes.update { existing ->
            val next = existing + stroke
            if (next.size > maxStrokes) next.takeLast(maxStrokes) else next
        }
    }

    fun resetCursor() {
        lastX = null
        lastY = null
    }

    fun clear() {
        lastX = null
        lastY = null
        _strokes.update { emptyList() }
    }
}