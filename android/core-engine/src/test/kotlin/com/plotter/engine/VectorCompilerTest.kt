package com.plotter.engine

import com.plotter.protocol.ConfigPayload
import com.plotter.protocol.MotionCmd
import com.plotter.protocol.MotionFlags
import com.plotter.protocol.PltDecodeResult
import com.plotter.protocol.PltFileCodec
import com.plotter.protocol.ProtocolContract
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VectorCompilerTest {
    @Test
    fun emptyDocumentCompilesToZeroMotions() {
        val doc = VectorDocument("empty", emptyList(), BedBounds(100f, 100f))
        val job = VectorCompiler.compile(doc)
        assertTrue(job.motions.isEmpty())
        assertEquals(0, job.stats.motionPacketCount)
        assertEquals(0, job.stats.penLiftCount)
        assertEquals(0.0, job.stats.estimatedDurationSec, 0.0001)
    }

    @Test
    fun enforcesPenSafeTransitionsZPressureAndEndJobFlag() {
        val doc = VectorDocument(
            name = "two_strokes",
            polylines = listOf(
                Polyline(listOf(Point2D(10f, 10f), Point2D(30f, 10f)), zMm = null),
                Polyline(listOf(Point2D(40f, 20f), Point2D(40f, 50f)), zMm = -0.6f, feedrateUs = 1800)
            ),
            bed = BedBounds(100f, 100f)
        )
        val job = VectorCompiler.compile(doc, ConfigPayload.default())
        val cmds = job.motions.map { it.cmd }
        assertEquals(
            listOf(
                MotionCmd.RAPID_MOVE,
                MotionCmd.PEN_DOWN,
                MotionCmd.LINEAR_MOVE,
                MotionCmd.PEN_UP,
                MotionCmd.RAPID_MOVE,
                MotionCmd.PEN_DOWN,
                MotionCmd.LINEAR_MOVE
            ),
            cmds
        )
        assertEquals((1L..7L).toList(), job.motions.map { it.seqId })
        assertEquals(ProtocolContract.Z_USE_DEFAULT, job.motions[1].targetZ)
        assertEquals((-60).toShort(), job.motions[5].targetZ)
        assertEquals(1800, job.motions[6].stepDelayUs)
        assertTrue((job.motions[2].flags and MotionFlags.END_CONTOUR) != 0)
        assertEquals(0, job.motions[2].flags and MotionFlags.END_JOB)
        assertTrue((job.motions[6].flags and MotionFlags.END_JOB) != 0)

        assertEquals(50f, job.stats.penDownDistanceMm, 0.05f)
        assertEquals(2, job.stats.penLiftCount)
        assertEquals(4000, job.stats.boundsXFixed)
        assertEquals(5000, job.stats.boundsYFixed)
        assertTrue(job.stats.estimatedDurationSec > 1.0)
    }

    @Test
    fun clampsOutOfBedCoordsAndExportsValidPlt() {
        val doc = VectorDocument(
            name = "clamp_test",
            polylines = listOf(
                Polyline(listOf(Point2D(-5f, 150f), Point2D(120f, -10f)), zMm = -5f)
            ),
            bed = BedBounds(100f, 100f)
        )
        val job = VectorCompiler.compile(doc, ConfigPayload.default())
        assertEquals(0.toShort(), job.motions[0].targetX)
        assertEquals(10000.toShort(), job.motions[0].targetY)
        assertEquals((-200).toShort(), job.motions[1].targetZ)
        assertEquals(10000.toShort(), job.motions[2].targetX)
        assertEquals(0.toShort(), job.motions[2].targetY)

        val plt = VectorCompiler.toPltBytes(job)
        val decoded = PltFileCodec.decode(plt)
        assertTrue(decoded is PltDecodeResult.Success)
        val file = (decoded as PltDecodeResult.Success).file
        assertEquals(3L, file.header.packetCount)
        assertEquals(10000, file.header.boundsX)
        assertEquals(10000, file.header.boundsY)
    }

    @Test
    fun paramValuesCoerceIntoDefinedSpecRanges() {
        val fSpec = ParamSpec.FloatRange("margin", "Margin", 2f, 0f, 10f)
        val iSpec = ParamSpec.IntRange("turns", "Turns", 5, 1, 20)
        val tSpec = ParamSpec.Toggle("diag", "Diagonals", true)
        val cSpec = ParamSpec.Choice("axis", "Axis", "XY", listOf("X", "Y", "XY"))

        val values = ParamValues()
            .with("margin", 99f)
            .with("turns", -5)
            .with("diag", false)
            .with("axis", "INVALID")

        assertEquals(10f, values.float(fSpec), 0.001f)
        assertEquals(1, values.int(iSpec))
        assertEquals(false, values.bool(tSpec))
        assertEquals("XY", values.choice(cSpec))
    }
}