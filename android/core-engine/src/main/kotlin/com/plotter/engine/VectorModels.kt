package com.plotter.engine

import com.plotter.protocol.ConfigPayload
import kotlin.math.hypot

data class Point2D(val xMm: Float, val yMm: Float) {
    fun distanceTo(other: Point2D): Float = hypot(other.xMm - xMm, other.yMm - yMm)
}
data class Polyline(val points: List<Point2D>, val zMm: Float? = null, val feedrateUs: Int = 0, val layerId: Int = 0)
data class BedBounds(val maxXMm: Float, val maxYMm: Float) {
    init { require(maxXMm > 0f && maxYMm > 0f) }
    companion object { fun fromConfig(config: ConfigPayload) = BedBounds(config.maxTravelX / 100f, config.maxTravelY / 100f) }
}
data class DocumentBounds(val minXMm: Float, val minYMm: Float, val maxXMm: Float, val maxYMm: Float)
data class VectorDocument(val name: String, val polylines: List<Polyline>, val bed: BedBounds) {
    val strokeCount: Int get() = polylines.size
    val vertexCount: Int get() = polylines.sumOf { it.points.size }
    fun boundingBox(): DocumentBounds {
        var minX = Float.POSITIVE_INFINITY; var minY = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY; var maxY = Float.NEGATIVE_INFINITY
        var has = false
        for (l in polylines) for (p in l.points) {
            has = true
            if (p.xMm < minX) minX = p.xMm; if (p.yMm < minY) minY = p.yMm
            if (p.xMm > maxX) maxX = p.xMm; if (p.yMm > maxY) maxY = p.yMm
        }
        return if (has) DocumentBounds(minX, minY, maxX, maxY) else DocumentBounds(0f, 0f, 0f, 0f)
    }
}
data class PlotStats(
    val penDownDistanceMm: Float, val penUpDistanceMm: Float, val penLiftCount: Int,
    val motionPacketCount: Int, val estimatedDurationSec: Double,
    val boundsXFixed: Int, val boundsYFixed: Int,
    val smudgeRisk: Float = 0f, val nibDensityWarning: Boolean = false
)