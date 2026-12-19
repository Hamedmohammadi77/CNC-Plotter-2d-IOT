package com.plotter.transport

import com.plotter.protocol.ErrorCode
import com.plotter.protocol.StatusFlags
import com.plotter.protocol.SystemState
import com.plotter.protocol.TelemetryPayload
import org.junit.Assert.assertEquals
import org.junit.Test

class LiveInkTrackerTest {
    private fun telem(xMm: Float, yMm: Float, penDown: Boolean): TelemetryPayload = TelemetryPayload(
        lastAckSeq = 1L,
        currentX = (xMm * 100f).toInt().toShort(),
        currentY = (yMm * 100f).toInt().toShort(),
        currentZ = if (penDown) 0 else 500,
        freeSlots = 32,
        state = SystemState.STREAMING,
        errorCode = ErrorCode.NONE,
        statusFlags = if (penDown) StatusFlags.PEN_DOWN else 0,
        activeDelayUs = 1500
    )

    @Test
    fun throttlesRapidSamePenMovesAndCommitsOnFlush() {
        var now = 100L
        val tracker = LiveInkTracker(emitIntervalMs = 50L, minSegmentMm = 0.05f, clockMs = { now })

        tracker.record(telem(0f, 0f, true))
        assertEquals(0, tracker.strokes.value.size)

        tracker.record(telem(5f, 0f, true))
        assertEquals(1, tracker.strokes.value.size)

        now = 110L
        tracker.record(telem(10f, 0f, true))
        assertEquals(1, tracker.strokes.value.size)

        now = 120L
        tracker.record(telem(10.01f, 0f, true))
        tracker.flush()
        assertEquals(2, tracker.strokes.value.size)

        now = 160L
        tracker.record(telem(20f, 0f, true))
        assertEquals(2, tracker.strokes.value.size)

        now = 175L
        tracker.record(telem(25f, 0f, true))
        assertEquals(4, tracker.strokes.value.size)
    }

    @Test
    fun penTransitionEmitsImmediatelyAndClearResets() {
        var now = 0L
        val tracker = LiveInkTracker(emitIntervalMs = 500L, clockMs = { now })
        tracker.record(telem(0f, 0f, false))
        tracker.record(telem(5f, 0f, false))
        assertEquals(1, tracker.strokes.value.size)

        now = 5L
        tracker.record(telem(10f, 0f, true))
        assertEquals(2, tracker.strokes.value.size)

        tracker.clear()
        assertEquals(0, tracker.strokes.value.size)
    }
}