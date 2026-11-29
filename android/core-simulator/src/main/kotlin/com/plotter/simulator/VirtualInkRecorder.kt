package com.plotter.simulator

data class VirtualStroke(
    val x1Mm: Float,
    val y1Mm: Float,
    val x2Mm: Float,
    val y2Mm: Float,
    val zMm: Float,
    val isPenDown: Boolean,
    val seqId: Long
)

class VirtualInkRecorder {
    private val lock = Any()
    private val strokes = mutableListOf<VirtualStroke>()

    fun record(
        x1Fixed: Short,
        y1Fixed: Short,
        x2Fixed: Short,
        y2Fixed: Short,
        zFixed: Short,
        isPenDown: Boolean,
        seqId: Long
    ) {
        if (x1Fixed == x2Fixed && y1Fixed == y2Fixed) return
        synchronized(lock) {
            strokes.add(
                VirtualStroke(
                    x1Mm = x1Fixed / 100f,
                    y1Mm = y1Fixed / 100f,
                    x2Mm = x2Fixed / 100f,
                    y2Mm = y2Fixed / 100f,
                    zMm = zFixed / 100f,
                    isPenDown = isPenDown,
                    seqId = seqId
                )
            )
        }
    }

    fun snapshot(): List<VirtualStroke> = synchronized(lock) { strokes.toList() }

    fun inkStrokeCount(): Int = synchronized(lock) { strokes.count { it.isPenDown } }

    fun travelStrokeCount(): Int = synchronized(lock) { strokes.count { !it.isPenDown } }

    fun clear() = synchronized(lock) { strokes.clear() }
}