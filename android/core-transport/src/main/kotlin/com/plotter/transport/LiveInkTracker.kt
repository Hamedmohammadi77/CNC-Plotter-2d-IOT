package com.plotter.transport

import com.plotter.protocol.StatusFlags
import com.plotter.protocol.TelemetryPayload
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class LiveStroke(
    val x1Mm: Float,
    val y1Mm: Float,
    val x2Mm: Float,
    val y2Mm: Float,
    val zMm: Float,
    val penDown: Boolean
)

class LiveInkTracker(private val maxStrokes: Int = 15_000) {
    private val lock = Any()
    private val ring = ArrayDeque<LiveStroke>()
    private val _strokes = MutableStateFlow<List<LiveStroke>>(emptyList())
    val strokes: StateFlow<List<LiveStroke>> = _strokes.asStateFlow()

    private var lastX: Float? = null
    private var lastY: Float? = null

    fun record(telemetry: TelemetryPayload) {
        val nx = telemetry.currentX / 100f
        val ny = telemetry.currentY / 100f
        val nz = telemetry.currentZ / 100f
        val penDown = (telemetry.statusFlags and StatusFlags.PEN_DOWN) != 0
        val snapshot = synchronized(lock) {
            val px = lastX
            val py = lastY
            lastX = nx
            lastY = ny
            if (px == null || py == null || (px == nx && py == ny)) return@synchronized null
            if (ring.size >= maxStrokes) ring.removeFirst()
            ring.addLast(LiveStroke(px, py, nx, ny, nz, penDown))
            ring.toList()
        }
        if (snapshot != null) _strokes.value = snapshot
    }

    fun resetCursor() {
        synchronized(lock) {
            lastX = null
            lastY = null
        }
    }

    fun clear() {
        synchronized(lock) {
            lastX = null
            lastY = null
            ring.clear()
        }
        _strokes.value = emptyList()
    }
}