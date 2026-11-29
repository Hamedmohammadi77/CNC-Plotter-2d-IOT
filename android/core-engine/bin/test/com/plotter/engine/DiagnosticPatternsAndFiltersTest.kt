package com.plotter.engine

import com.plotter.protocol.ConfigPayload
import com.plotter.protocol.PltDecodeResult
import com.plotter.protocol.PltFileCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagnosticPatternsAndFiltersTest {
    @Test
    fun allDiagnosticPatternsStayWithinBedAndCompileToValidPlt() {
        val bed = BedBounds(100f, 100f)
        val cfg = ConfigPayload.default()

        for (gen in DiagnosticPatternRegistry.generators) {
            val doc = gen.generate(bed)
            assertTrue(doc.polylines.isNotEmpty())
            val box = doc.boundingBox()
            assertTrue(box.minXMm >= 0f && box.maxXMm <= bed.maxXMm)
            assertTrue(box.minYMm >= 0f && box.maxYMm <= bed.maxYMm)

            val job = VectorCompiler.compile(doc, cfg)
            assertTrue(job.motions.isNotEmpty())
            val plt = VectorCompiler.toPltBytes(job)
            assertTrue(PltFileCodec.decode(plt) is PltDecodeResult.Success)
        }
    }

    @Test
    fun backlashCombAlternatesDirectionsOnBothAxes() {
        val doc = BacklashCombPattern.generate(BedBounds(100f, 100f))
        val firstPairFwd = doc.polylines[0]
        val firstPairRev = doc.polylines[1]
        assertTrue(firstPairFwd.points[1].xMm > firstPairFwd.points[0].xMm)
        assertTrue(firstPairRev.points[1].xMm < firstPairRev.points[0].xMm)

        val yPairFwd = doc.polylines[12]
        val yPairRev = doc.polylines[13]
        assertTrue(yPairFwd.points[1].yMm > yPairFwd.points[0].yMm)
        assertTrue(yPairRev.points[1].yMm < yPairRev.points[0].yMm)
    }

    @Test
    fun zPressureLadderSweepsZMonotonically() {
        val doc = ZPressureLadderPattern.generate(BedBounds(100f, 100f))
        assertEquals(8, doc.polylines.size)
        assertEquals(0.2f, requireNotNull(doc.polylines.first().zMm), 0.001f)
        assertEquals(-0.8f, requireNotNull(doc.polylines.last().zMm), 0.001f)
        for (i in 1 until doc.polylines.size) {
            assertTrue(requireNotNull(doc.polylines[i].zMm) < requireNotNull(doc.polylines[i - 1].zMm))
        }
    }

    @Test
    fun stressSpiralExceeds32SlotRingBufferCapacity() {
        val doc = StressSpiralPattern.generate(BedBounds(100f, 100f))
        val job = VectorCompiler.compile(doc)
        assertTrue(job.motions.size > 150)
    }

    @Test
    fun bedClipFilterUsesJtsToTrimOutOfBoundsLines() {
        val doc = VectorDocument(
            name = "oversized",
            polylines = listOf(
                Polyline(listOf(Point2D(-10f, 50f), Point2D(110f, 50f)), zMm = -0.3f)
            ),
            bed = BedBounds(100f, 100f)
        )
        val clipped = BedClipFilter.apply(doc, ParamValues().with("margin_mm", 5f))
        assertEquals(1, clipped.polylines.size)
        val pts = clipped.polylines.first().points
        assertEquals(5f, pts.first().xMm, 0.01f)
        assertEquals(95f, pts.last().xMm, 0.01f)
        assertEquals(-0.3f, requireNotNull(clipped.polylines.first().zMm), 0.001f)
    }

    @Test
    fun rdpSimplifyRemovesCollinearVerticesAndKeepsCorners() {
        val points = listOf(
            Point2D(0f, 0f),
            Point2D(5f, 0.02f),
            Point2D(10f, 0f),
            Point2D(10f, 10f)
        )
        val simplified = RdpSimplifyFilter.simplify(points, epsilon = 0.1f)
        assertEquals(listOf(Point2D(0f, 0f), Point2D(10f, 0f), Point2D(10f, 10f)), simplified)
    }

    @Test
    fun rulerCalibrationCalculatesAdjustedStepsPerMm() {
        assertEquals(6652, DiagnosticPatternRegistry.calculateCalibratedStepsPerMmX100(6519, 50f, 49f))
        assertEquals(6519, DiagnosticPatternRegistry.calculateCalibratedStepsPerMmX100(6519, 50f, 50f))
        assertNull(DiagnosticPatternRegistry.calculateCalibratedStepsPerMmX100(6519, 50f, 0f))
        assertNull(DiagnosticPatternRegistry.calculateCalibratedStepsPerMmX100(0, 50f, 50f))
    }
}