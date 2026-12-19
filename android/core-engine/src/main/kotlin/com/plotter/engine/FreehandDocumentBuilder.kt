package com.plotter.engine

object FreehandDocumentBuilder {
    fun build(
        bed: BedBounds,
        normalizedStrokes: List<List<Point2D>>,
        marginMm: Float = 4f
    ): VectorDocument {
        val m = marginMm.coerceIn(0f, (minOf(bed.maxXMm, bed.maxYMm) / 2f - 1f).coerceAtLeast(0f))
        val usableW = (bed.maxXMm - m * 2f).coerceAtLeast(1f)
        val usableH = (bed.maxYMm - m * 2f).coerceAtLeast(1f)
        val lines = normalizedStrokes.mapNotNull { stroke ->
            if (stroke.size < 2) {
                null
            } else {
                Polyline(
                    stroke.map { pt ->
                        Point2D(
                            xMm = (m + pt.xMm.coerceIn(0f, 1f) * usableW).coerceIn(0f, bed.maxXMm),
                            yMm = (m + pt.yMm.coerceIn(0f, 1f) * usableH).coerceIn(0f, bed.maxYMm)
                        )
                    }
                )
            }
        }
        return VectorDocument("freehand_${lines.size}s", lines, bed)
    }
}