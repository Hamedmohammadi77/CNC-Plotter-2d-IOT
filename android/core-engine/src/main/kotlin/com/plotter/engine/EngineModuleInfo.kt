package com.plotter.engine

import org.locationtech.jts.geom.Coordinate
import org.locationtech.jts.geom.GeometryFactory

object EngineModuleInfo {
    const val NAME: String = "Vector & Diagnostic Engine"

    fun verifyGeometryReady(): Boolean {
        val factory = GeometryFactory()
        val p1 = factory.createPoint(Coordinate(0.0, 0.0))
        val p2 = factory.createPoint(Coordinate(50.0, 0.0))
        return p1.distance(p2) == 50.0
    }
}