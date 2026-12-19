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
        val n = points.size
        if (n < 3) return points
        val keep = BooleanArray(n)
        keep[0] = true
        keep[n - 1] = true

        val stack = ArrayDeque<IntArray>()
        stack.addLast(intArrayOf(0, n - 1))

        while (stack.isNotEmpty()) {
            val range = stack.removeLast()
            val startIdx = range[0]
            val endIdx = range[1]
            if (endIdx - startIdx < 2) continue

            val a = points[startIdx]
            val b = points[endIdx]
            var maxDist = -1f
            var splitIdx = startIdx

            for (i in startIdx + 1 until endIdx) {
                val d = perpendicularDistance(points[i], a, b)
                if (d > maxDist) {
                    maxDist = d
                    splitIdx = i
                }
            }
            if (maxDist > epsilon && splitIdx > startIdx && splitIdx < endIdx) {
                keep[splitIdx] = true
                stack.addLast(intArrayOf(startIdx, splitIdx))
                stack.addLast(intArrayOf(splitIdx, endIdx))
            }
        }

        val out = ArrayList<Point2D>(n / 2 + 2)
        for (i in 0 until n) {
            if (keep[i]) out.add(points[i])
        }
        return out
    }

    private fun perpendicularDistance(p: Point2D, a: Point2D, b: Point2D): Float {
        val dx = b.xMm - a.xMm
        val dy = b.yMm - a.yMm
        val len = hypot(dx, dy)
        if (len < 1e-6f) return p.distanceTo(a)
        return abs(dy * p.xMm - dx * p.yMm + b.xMm * a.yMm - b.yMm * a.xMm) / len
    }
}