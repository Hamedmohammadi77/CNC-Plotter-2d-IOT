package com.plotter.engine

import com.plotter.protocol.ConfigPayload
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Slice2EngineTest {
    @Test
    fun luminanceImage_fromArgbAndSample() {
        val pixels = intArrayOf(0xFF000000.toInt(), 0xFFFFFFFF.toInt(), 0xFF000000.toInt(), 0xFFFFFFFF.toInt())
        val img = LuminanceImage.fromArgbPixels(2, 2, pixels)
        assertEquals(0f, img.sampleBilinear(0f, 1f), 0.01f)
        assertEquals(1f, img.sampleBilinear(1f, 1f), 0.01f)
        assertEquals(0.5f, img.sampleBilinear(0.5f, 0.5f), 0.01f)
    }

    @Test
    fun squiggle_generatesSingleContinuousInBoundsPolyline() {
        val bed = BedBounds(100f, 100f)
        val doc = AmFmSquigglePlugin.generate(bed, LuminanceImage.syntheticSample(), ParamValues())
        assertEquals(1, doc.polylines.size)
        val pts = doc.polylines.first().points
        assertTrue(pts.size > 500)
        assertTrue(pts.all { it.xMm in 0f..100f && it.yMm in 0f..100f })
    }

    @Test
    fun antiSmudge_sortsTopToBottomAndReversesForShorterTravel() {
        val bed = BedBounds(100f, 100f)
        val low = Polyline(listOf(Point2D(10f, 5f), Point2D(40f, 5f)))
        val high = Polyline(listOf(Point2D(5f, 80f), Point2D(10f, 80f)))
        val highNearEnd = Polyline(listOf(Point2D(80f, 82f), Point2D(12f, 82f)))
        val sorted = AntiSmudgeSortFilter.apply(VectorDocument("test", listOf(low, high, highNearEnd), bed))
        assertEquals(3, sorted.polylines.size)
        assertEquals(5f, sorted.polylines.last().points.first().yMm, 0.01f)
        assertEquals(5f, sorted.polylines[0].points.first().xMm, 0.01f)
        assertEquals(12f, sorted.polylines[1].points.first().xMm, 0.01f)
        assertEquals(80f, sorted.polylines[1].points.last().xMm, 0.01f)
    }

    @Test
    fun bedTransform_identityPreservesExactCalibrationSquare() {
        val bed = BedBounds(100f, 100f)
        val square = CalibrationSquarePattern.generate(bed, ParamValues())
        val out = BedTransform().apply(square, PaperPreset.FULL_BED)
        assertEquals(square, out)
    }

    @Test
    fun bedTransform_marginPresetAndFreehandCompile() {
        val cfg = ConfigPayload.default()
        val bed = BedBounds.fromConfig(cfg)
        val square = CalibrationSquarePattern.generate(bed, ParamValues())
        val fitted = BedTransform(scale = 0.8f).apply(square, PaperPreset.MARGIN_10)
        val b = fitted.boundingBox()
        assertTrue(b.minXMm >= 10f && b.maxXMm <= 90f && b.minYMm >= 10f && b.maxYMm <= 90f)

        val freehand = FreehandDocumentBuilder.build(bed, listOf(listOf(Point2D(0.1f, 0.1f), Point2D(0.9f, 0.9f))))
        val job = VectorPipeline.compileDocument(freehand, cfg, enableAntiSmudge = true)
        assertTrue(job.motions.isNotEmpty())
    }
}