package com.plotter.engine

import org.locationtech.jts.geom.Coordinate
import org.locationtech.jts.geom.Envelope
import org.locationtech.jts.geom.Geometry
import org.locationtech.jts.geom.GeometryFactory
import org.locationtech.jts.geom.LineString
import kotlin.math.abs
import kotlin.math.hypot

object BedClipFilter : VectorFilterPlugin {
    val marginParam = ParamSpec.FloatRange("margin_mm", "Bed Margin (mm)", 0f, 0f, 15f, 0.5f)

    override val id: String = "filter_bed_clip"
    override val displayName: String = "Clip to Bed"
    override val parameters: List<ParamSpec> = listOf(marginParam)

    private val geometryFactory = GeometryFactory()

    override fun apply(document: VectorDocument, params: ParamValues): VectorDocument {
        val margin = params.float(marginParam)
        val minX = margin.toDouble()
        val minY = margin.toDouble()
        val maxX = (document.bed.maxXMm - margin).toDouble()
        val maxY = (document.bed.maxYMm - margin).toDouble()
        if (minX >= maxX || minY >= maxY) {
            return document.copy(polylines = emptyList())
        }

        val envelope = Envelope(minX, maxX, minY, maxY)
        val clipBox = geometryFactory.toGeometry(envelope)
        val out = mutableListOf<Polyline>()

        for (line in document.polylines) {
            when (line.points.size) {
                0 -> Unit
                1 -> {
                    val p = line.points.first()
                    if (envelope.contains(p.xMm.toDouble(), p.yMm.toDouble())) {
                        out.add(line)
                    }
                }
                else -> {
                    val coords = line.points.map { Coordinate(it.xMm.toDouble(), it.yMm.toDouble()) }.toTypedArray()
                    val jtsLine = geometryFactory.createLineString(coords)
                    val clipped = jtsLine.intersection(clipBox)
                    collectLineStrings(clipped, line, out)
                }
            }
        }
        return document.copy(polylines = out)
    }

    private fun collectLineStrings(geom: Geometry, template: Polyline, out: MutableList<Polyline>) {
        if (geom.isEmpty) return
        if (geom is LineString) {
            if (geom.numPoints >= 2) {
                val pts = geom.coordinates.map { Point2D(it.x.toFloat(), it.y.toFloat()) }
                out.add(template.copy(points = pts))
            }
            return
        }
        for (i in 0 until geom.numGeometries) {
            collectLineStrings(geom.getGeometryN(i), template, out)
        }
    }
}

object RdpSimplifyFilter : VectorFilterPlugin {
    val epsilonParam = ParamSpec.FloatRange("epsilon_mm", "Tolerance (mm)", 0.15f, 0.01f, 2.0f, 0.05f)

    override val id: String = "filter_rdp"
    override val displayName: String = "RDP Simplify"
    override val parameters: List<ParamSpec> = listOf(epsilonParam)

    override fun apply(document: VectorDocument, params: ParamValues): VectorDocument {
        val epsilon = params.float(epsilonParam)
        val simplified = document.polylines.map { line ->
            if (line.points.size < 3) {
                line
            } else {
                line.copy(points = simplify(line.points, epsilon))
            }
        }
        return document.copy(polylines = simplified)
    }

    fun simplify(points: List<Point2D>, epsilon: Float): List<Point2D> {
        if (points.size < 3) return points
        var maxDist = 0f
        var splitIndex = 0
        val start = points.first()
        val end = points.last()

        for (i in 1 until points.lastIndex) {
            val d = perpendicularDistance(points[i], start, end)
            if (d > maxDist) {
                maxDist = d
                splitIndex = i
            }
        }
        return if (maxDist > epsilon) {
            val left = simplify(points.subList(0, splitIndex + 1), epsilon)
            val right = simplify(points.subList(splitIndex, points.size), epsilon)
            left.dropLast(1) + right
        } else {
            listOf(start, end)
        }
    }

    private fun perpendicularDistance(p: Point2D, a: Point2D, b: Point2D): Float {
        val dx = b.xMm - a.xMm
        val dy = b.yMm - a.yMm
        val len = hypot(dx, dy)
        if (len < 1e-6f) return p.distanceTo(a)
        return abs(dy * p.xMm - dx * p.yMm + b.xMm * a.yMm - b.yMm * a.xMm) / len
    }
}