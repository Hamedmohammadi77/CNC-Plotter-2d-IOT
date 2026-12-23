package com.plotter.engine

import com.plotter.protocol.CalProbeMode
import com.plotter.protocol.ConfigPayload
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ProtocolV2EnginesTest {
    private val bed = BedBounds(100f, 100f)

    @Test
    fun algorithmRankerEvaluatesAllEightEnginesAndReranks() = runTest {
        val img = LuminanceImage.syntheticSample(160, 160)
        val streamed = ArrayList<RankedEngineResult>()
        val ranked = AlgorithmRanker.rankAll(
            image = img,
            bed = bed,
            config = ConfigPayload.default(),
            weights = RankerPreset.BALANCED.weights,
            previewMaxPx = 160,
            dispatcher = StandardTestDispatcher(testScheduler),
            onResult = { streamed.add(it) }
        )
        assertEquals(8, ranked.size)
        assertEquals(8, streamed.size)
        for (i in 0 until ranked.lastIndex) {
            assertTrue(ranked[i].score >= ranked[i + 1].score)
        }
        val zeroLift = AlgorithmRanker.rerank(ranked, RankerPreset.ZERO_LIFT.weights)
        assertEquals(8, zeroLift.size)
        assertTrue(zeroLift.first().score >= zeroLift.last().score)
    }

    @Test
    fun irSearchEngineSupportsStemmingGapsBooleanTfIdfAndLevenshtein() {
        val docs = listOf(
            IrDocument("d1", "RC Low-Pass Filter", "Resistor and capacitor attenuate high frequencies", listOf("rc", "bode")),
            IrDocument("d2", "Series RLC Resonance", "Inductor and capacitor resonant impedance", listOf("rlc")),
            IrDocument("d3", "Inverting OpAmp", "Feedback resistor gain amplifier", listOf("opamp"))
        )
        val ir = IrSearchEngine(docs)
        assertEquals(listOf(0, 1), ir.getGapEncodedPosting("capacitors"))
        val andRes = ir.search("resistor AND capacitor")
        assertEquals(listOf("d1"), andRes.hits.map { it.id })
        val implicitNot = ir.search("capacitor NOT inductor")
        assertEquals(listOf("d1"), implicitNot.hits.map { it.id })
        val orRes = ir.search("resistor OR inductor")
        assertEquals(3, orRes.hits.size)
        assertEquals(3, IrSearchEngine.levenshteinDistance("kitten", "sitting"))
        val dp = IrSearchEngine.levenshteinMatrix("rc", "rlc")
        assertEquals(1, dp[2][3])
        val typo = ir.search("resister")
        assertTrue(typo.hits.isEmpty())
        assertEquals("resistor", typo.suggestion)
        val freqTypo = ir.search("frequensies")
        assertEquals("frequencies", freqTypo.suggestion)
        val lowerNot = ir.search("capacitor not inductor")
        assertEquals(listOf("d1"), lowerNot.hits.map { it.id })
        val multiTypo = ir.search("resister filter")
        assertTrue(multiTypo.hits.isNotEmpty())
        assertEquals("resistor filter", multiTypo.suggestion)
    }

    @Test
    fun cameraCalibrationMathProjectsRotatesDetectsStallAndInkDiff() {
        val markerDst = CameraCalibrationMath.markerBedCorners(120.0, 120.0)
        assertEquals(Pt2D(-10.0, 110.0), markerDst[0])
        assertEquals(Pt2D(110.0, 110.0), markerDst[1])
        assertEquals(Pt2D(110.0, -10.0), markerDst[2])
        assertEquals(Pt2D(-10.0, -10.0), markerDst[3])
        val hMarker = requireNotNull(CameraCalibrationMath.computeHomography(
            listOf(Pt2D(0.0, 0.0), Pt2D(120.0, 0.0), Pt2D(120.0, 120.0), Pt2D(0.0, 120.0)),
            markerDst
        ))
        val wallPt = requireNotNull(hMarker.project(75.0, 110.0))
        assertEquals(65.0, wallPt.x, 0.05)
        assertEquals(0.0, wallPt.y, 0.05)

        val src = listOf(Pt2D(10.0, 10.0), Pt2D(110.0, 10.0), Pt2D(110.0, 110.0), Pt2D(10.0, 110.0))
        val dst = CameraCalibrationMath.markerBedCorners(100.0, 100.0)
        val h = requireNotNull(CameraCalibrationMath.computeHomography(src, dst))
        val center = requireNotNull(h.project(60.0, 60.0))
        assertEquals(50.0, center.x, 0.05)
        assertEquals(50.0, center.y, 0.05)
        assertTrue(FmmContourPlugin.generate(bed, LuminanceImage.syntheticSample(120, 120), ParamValues()) { true }.polylines.isEmpty())

        val r90 = CameraCalibrationMath.sensorToUpright(10.0, 20.0, 640, 480, 90)
        assertEquals(459.0, r90.x, 0.01)
        assertEquals(10.0, r90.y, 0.01)

        assertEquals(center.y, CameraCalibrationMath.probeTargetCoordMm(CalProbeMode.POS_Y, center), 0.001)
        assertEquals(center.x, CameraCalibrationMath.probeTargetCoordMm(CalProbeMode.POS_X, center), 0.001)

        assertEquals(3, CameraCalibrationMath.detectStallIndex(listOf(0.5f, 0.5f, 0.45f, 0.02f, 0.01f, 0.03f)))
        assertNull(CameraCalibrationMath.detectStallIndex(listOf(0.5f, 0.02f, 0.5f, 0.01f)))
        assertEquals(98f, CameraCalibrationMath.safeTravelMaxMm(100f, 2f), 0.01f)

        val spm = requireNotNull(CameraCalibrationMath.estimateStepsPerMmX100(listOf(652, 652), listOf(10f, 10f)))
        assertEquals(6520, spm)
        assertEquals(33, CameraCalibrationMath.estimateBacklashSteps(10.0f, 9.5f, 6519))
        assertEquals(33, CameraCalibrationMath.estimateSymmetricBacklashSteps(1.0f, 0.5f, 6519))
        assertTrue(CameraCalibrationMath.isConvexQuad(listOf(Pt2D(0.0, 0.0), Pt2D(10.0, 0.0), Pt2D(10.0, 10.0), Pt2D(0.0, 10.0))))
        assertTrue(!CameraCalibrationMath.isConvexQuad(listOf(Pt2D(0.0, 0.0), Pt2D(10.0, 10.0), Pt2D(10.0, 0.0), Pt2D(0.0, 10.0))))
        assertTrue(AmFmSquigglePlugin.generate(bed, LuminanceImage.syntheticSample(40, 40), ParamValues()) { true }.polylines.isEmpty())
        assertTrue(HedcutPlugin.generate(bed, LuminanceImage.syntheticSample(40, 40), ParamValues()) { true }.polylines.isEmpty())

        val doc = CalibrationSquarePattern.generate(bed)
        val segs = doc.polylines.flatMap { it.points.zipWithNext() }
        val diff = CameraCalibrationMath.computeInkDiffFromStrokes(doc, segs, 24)
        assertEquals(1.0f, diff.f1, 0.001f)
    }

    @Test
    fun circuitSolverSolvesAllTopologiesIncludingOverdampedRlc() {
        for (top in CircuitTopology.entries) {
            for (kind in CircuitPlotKind.entries) {
                val doc = CircuitSolverEngine.solveToDocument(
                    CircuitParams(topology = top, plotKind = kind, manualCsv = "100,0\n1000,-3"),
                    bed
                )
                assertTrue("${top.name}_${kind.name} empty", doc.strokeCount > 0)
            }
        }
        val overdampedStep = CircuitSolverEngine.solveToDocument(
            CircuitParams(topology = CircuitTopology.SERIES_RLC, plotKind = CircuitPlotKind.STEP, rOhm = 10_000.0, lHenry = 10e-3, cFarad = 100e-9),
            bed
        )
        val curve = overdampedStep.polylines.first { it.points.size >= 50 }
        val ySpan = curve.points.maxOf { it.yMm } - curve.points.minOf { it.yMm }
        assertTrue("Overdamped RLC curve was flat: $ySpan", ySpan > 5f)
        val thStep = CircuitSolverEngine.solveToDocument(CircuitParams(topology = CircuitTopology.THEVENIN_MAX_POWER, plotKind = CircuitPlotKind.STEP), bed)
        val thCurve = thStep.polylines.first { it.points.size >= 50 }
        val peakIdx = thCurve.points.indices.maxByOrNull { thCurve.points[it].yMm } ?: 0
        assertTrue("Expected Thevenin peak near center, got $peakIdx", kotlin.math.abs(peakIdx - (thCurve.points.size - 1) / 2) <= 1)
    }

    @Test
    fun optimizedFmmAndFdogRunCleanlyAtHighResolutionAndPaginateTables() {
        val img = LuminanceImage.syntheticSample(420, 420)
        val fmm = FmmContourPlugin.generate(bed, img, ParamValues().with(FmmContourPlugin.resolutionParam.key, 420))
        val fdog = FdogContourPlugin.generate(bed, img, ParamValues().with(FdogContourPlugin.resolutionParam.key, 420))
        assertTrue(fmm.strokeCount > 0 && fdog.strokeCount > 0)

        val bigTable = buildString {
            appendLine("| R | C | fc |")
            appendLine("|---|---|---|")
            repeat(24) { i -> appendLine("| ${i + 1}k | 100nF | ${159 / (i + 1)}Hz |") }
        }
        val pages = DocumentVectorEngine.compileToPages(bigTable, bed)
        assertTrue("Expected table pagination, got ${pages.size}", pages.size >= 2)
        for (p in pages) {
            for (l in p.polylines) for (pt in l.points) {
                assertTrue(pt.xMm in 0f..bed.maxXMm && pt.yMm in 0f..bed.maxYMm)
            }
        }
        val mathTokenTable = "| Expr | LongId |\n|---|---|\n| \$\\frac{1}{RC}\$ | VERYLONGUNBROKENTOKEN1234567890 |"
        val mPages = DocumentVectorEngine.compileToPages(mathTokenTable, bed)
        assertTrue(mPages.isNotEmpty() && mPages[0].polylines.isNotEmpty())
        for (l in mPages[0].polylines) for (pt in l.points) {
            assertTrue(pt.xMm in 0f..bed.maxXMm && pt.yMm in 0f..bed.maxYMm)
        }
    }
}