package com.plotter.transport

import com.plotter.protocol.StatusFlags
import com.plotter.protocol.TelemetryPayload
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.hypot

data class LiveStroke(
    val x1Mm: Float,
    val y1Mm: Float,
    val x2Mm: Float,
    val y2Mm: Float,
    val zMm: Float,
    val penDown: Boolean
)

class LiveInkTracker(
    private val maxStrokes: Int = 15_000,
    private val emitIntervalMs: Long = 50L,
    private val minSegmentMm: Float = 0.05f,
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) {
    private val lock = Any()
    private val ring = ArrayDeque<LiveStroke>()
    private val _strokes = MutableStateFlow<List<LiveStroke>>(emptyList())
    val strokes: StateFlow<List<LiveStroke>> = _strokes.asStateFlow()

    private var lastX: Float? = null
    private var lastY: Float? = null
    private var lastPenDown: Boolean? = null
    private var lastEmitMs: Long = Long.MIN_VALUE
    private var dirty: Boolean = false

    fun record(telemetry: TelemetryPayload) {
        val nx = telemetry.currentX / 100f
        val ny = telemetry.currentY / 100f
        val nz = telemetry.currentZ / 100f
        val penDown = (telemetry.statusFlags and StatusFlags.PEN_DOWN) != 0
        val now = clockMs()

        val snapshot = synchronized(lock) {
            val px = lastX
            val py = lastY
            val prevPen = lastPenDown
            if (px == null || py == null) {
                lastX = nx
                lastY = ny
                lastPenDown = penDown
                return@synchronized null
            }
            val dist = hypot(nx - px, ny - py)
            val penChanged = prevPen != null && prevPen != penDown
            if (dist == 0f || (dist < minSegmentMm && !penChanged)) {
                return@synchronized null
            }

            lastX = nx
            lastY = ny
            lastPenDown = penDown
            if (ring.size >= maxStrokes) ring.removeFirst()
            ring.addLast(LiveStroke(px, py, nx, ny, nz, penDown))
            dirty = true

            val firstEmit = lastEmitMs == Long.MIN_VALUE
            val elapsedOk = !firstEmit && (now - lastEmitMs) >= emitIntervalMs
            if (firstEmit || penChanged || elapsedOk) {
                lastEmitMs = now
                dirty = false
                ring.toList()
            } else {
                null
            }
        }
        if (snapshot != null) _strokes.value = snapshot
    }

    fun flush() {
        val snapshot = synchronized(lock) {
            if (!dirty) return@synchronized null
            dirty = false
            lastEmitMs = clockMs()
            ring.toList()
        }
        if (snapshot != null) _strokes.value = snapshot
    }

    fun resetCursor() {
        val snapshot = synchronized(lock) {
            lastX = null
            lastY = null
            lastPenDown = null
            if (!dirty) return@synchronized null
            dirty = false
            lastEmitMs = clockMs()
            ring.toList()
        }
        if (snapshot != null) _strokes.value = snapshot
    }

    fun clear() {
        synchronized(lock) {
            lastX = null
            lastY = null
            lastPenDown = null
            lastEmitMs = Long.MIN_VALUE
            dirty = false
            ring.clear()
        }
        _strokes.value = emptyList()
    }
}