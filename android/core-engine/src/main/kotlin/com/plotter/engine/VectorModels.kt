package com.plotter.engine

import com.plotter.protocol.ConfigPayload
import kotlin.math.hypot

data class Point2D(
    val xMm: Float,
    val yMm: Float
) {
    fun distanceTo(other: Point2D): Float = hypot(other.xMm - xMm, other.yMm - yMm)
}

data class Polyline(
    val points: List<Point2D>,
    val zMm: Float? = null,
    val feedrateUs: Int = 0,
    val layerId: Int = 0
)

data class BedBounds(
    val maxXMm: Float,
    val maxYMm: Float
) {
    init {
        require(maxXMm > 0f && maxYMm > 0f)
    }

    companion object {
        fun fromConfig(config: ConfigPayload): BedBounds = BedBounds(
            maxXMm = config.maxTravelX / 100f,
            maxYMm = config.maxTravelY / 100f
        )
    }
}

data class DocumentBounds(
    val minXMm: Float,
    val minYMm: Float,
    val maxXMm: Float,
    val maxYMm: Float
)

data class VectorDocument(
    val name: String,
    val polylines: List<Polyline>,
    val bed: BedBounds
) {
    val strokeCount: Int
        get() = polylines.size

    val vertexCount: Int
        get() = polylines.sumOf { it.points.size }

    fun boundingBox(): DocumentBounds {
        var minX = Float.POSITIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        var hasPoint = false
        for (line in polylines) {
            for (pt in line.points) {
                hasPoint = true
                if (pt.xMm < minX) minX = pt.xMm
                if (pt.yMm < minY) minY = pt.yMm
                if (pt.xMm > maxX) maxX = pt.xMm
                if (pt.yMm > maxY) maxY = pt.yMm
            }
        }
        return if (hasPoint) {
            DocumentBounds(minX, minY, maxX, maxY)
        } else {
            DocumentBounds(0f, 0f, 0f, 0f)
        }
    }
}

data class PlotStats(
    val penDownDistanceMm: Float,
    val penUpDistanceMm: Float,
    val penLiftCount: Int,
    val motionPacketCount: Int,
    val estimatedDurationSec: Double,
    val boundsXFixed: Int,
    val boundsYFixed: Int
)