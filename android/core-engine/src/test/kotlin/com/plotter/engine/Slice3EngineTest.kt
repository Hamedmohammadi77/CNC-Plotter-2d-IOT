package com.plotter.engine

import com.plotter.protocol.ConfigPayload
import com.plotter.protocol.MotionFlags
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

class Slice3EngineTest {
    private val bed = BedBounds(100f, 100f)
    private val config = ConfigPayload.default()

    @Test
    fun amFmSquiggleRespectsNyquistBound() {
        val img = LuminanceImage.syntheticSample()
        for (freqScale in listOf(0.75f, 1.8f)) {
            val params = ParamValues(
                mapOf(
                    AmFmSquigglePlugin.rowsParam.key to 12,
                    AmFmSquigglePlugin.frequencyParam.key to freqScale
                )
            )
            val doc = AmFmSquigglePlugin.generate(bed, img, params)
            assertEquals(1, doc.strokeCount)
            val effSamples = doc.vertexCount / 12 - 1
            val usableW = 90.0
            val worstOmega = 0.56 * freqScale * 2.0 * PI
            val phasePerSeg = worstOmega * (usableW / effSamples)
            assertTrue(
                "phasePerSeg=$phasePerSeg exceeded limit for freqScale=$freqScale",
                phasePerSeg <= AmFmSquigglePlugin.MAX_PHASE_RAD_PER_SEGMENT + 1e-5
            )
            assertAllPointsInBed(doc)
        }
    }

    @Test
    fun tspSingleLineIsDeterministicAndBounded() {
        val img = LuminanceImage.syntheticSample()
        val params = ParamValues(
            mapOf(
                TspSingleLinePlugin.pointCountParam.key to 180,
                TspSingleLinePlugin.twoOptItersParam.key to 10,
                TspSingleLinePlugin.seedParam.key to 42
            )
        )
        val first = TspSingleLinePlugin.generate(bed, img, params)
        val second = TspSingleLinePlugin.generate(bed, img, params)
        assertEquals(1, first.strokeCount)
        assertEquals(first.polylines, second.polylines)
        assertTrue(first.vertexCount in 2..180)
        assertAllPointsInBed(first)
    }

    @Test
    fun fdogContourProducesChainedInBoundsStrokes() {
        val img = LuminanceImage.syntheticSample(120, 120)
        val doc = FdogContourPlugin.generate(bed, img, ParamValues())
        assertTrue(doc.strokeCount > 0)
        assertTrue(doc.vertexCount > 20)
        assertAllPointsInBed(doc)
    }

    @Test
    fun hersheyFontCoversBulletAndEngineeringSymbols() {
        val fallback = HersheyStrokeFont.renderChar('?', 0f, 0f, 4f)
        val symbols = listOf('•', 'Ω', 'ω', 'μ', 'π', '∑', '∫', '√', '≈', '∠', '∥', '°')
        for (ch in symbols) {
            val rendered = HersheyStrokeFont.renderChar(ch, 0f, 0f, 4f)
            assertTrue("Glyph empty for $ch", rendered.isNotEmpty())
            assertFalse("Glyph fell back to '?' for $ch", rendered == fallback)
        }
    }

    @Test
    fun latexMathEngineRendersEngineeringConstructs() {
        val expressions = listOf(
            "\\frac{1}{1 + j\\omega R C}",
            "\\frac{1}{\\sqrt{L C}}",
            "\\sum_{k=1}^{n} V_k = 0",
            "\\begin{bmatrix} 1 & 2 \\\\ 3 & 4 \\end{bmatrix}"
        )
        for (tex in expressions) {
            val box = LatexMathEngine.render(tex, 0f, 0f, 4f)
            assertTrue("Empty math box for $tex", box.polylines.isNotEmpty())
            assertTrue("Non-positive width for $tex", box.width > 0f)
            for (line in box.polylines) {
                for (pt in line.points) {
                    assertTrue(pt.xMm.isFinite() && pt.yMm.isFinite())
                }
            }
        }
    }

    @Test
    fun svgParserHandlesSingleQuotesPathsTransformsAndText() {
        val svg = "<svg viewBox='0 0 120 60'><g transform='translate(5,5)'><line x1='0' y1='0' x2='20' y2='0'/><path d='M 20 0 Q 30 15 40 0 C 50 -10 60 10 70 0 L 80 0 H 90 V 10 Z'/><text x='10' y='25' size='5'>RC</text></g></svg>"
        val parsed = SvgVectorParser.parse(svg)
        assertEquals(120f, parsed.viewWidth, 0.01f)
        assertEquals(60f, parsed.viewHeight, 0.01f)
        assertTrue(parsed.polylines.size >= 4)
        val (placed, usedH) = SvgVectorParser.placeToBed(parsed, 5f, 95f, 90f, 45f)
        assertTrue(placed.isNotEmpty() && usedH > 0f)
    }

    @Test
    fun documentEngineCompilesAllCircuitTemplatesToRealMotions() {
        for (tpl in CircuitTemplates.all) {
            val pages = DocumentVectorEngine.compileToPages(tpl.content, bed)
            assertTrue("No pages for ${tpl.id}", pages.isNotEmpty())
            for (page in pages) {
                assertTrue("Empty page for ${tpl.id}", page.strokeCount > 0)
                assertAllPointsInBed(page)
                val job = VectorCompiler.compile(page, config)
                assertTrue("No motions for ${tpl.id}", job.motions.isNotEmpty())
                assertTrue((job.motions.last().flags and MotionFlags.END_JOB) != 0)
            }
        }
    }

    @Test
    fun documentEngineSplitsOverflowIntoMultiplePagesAndDrawsBullet() {
        val longMd = buildString {
            appendLine("# Long Sheet")
            repeat(28) { i ->
                appendLine("- Item $i with \$R = 10k\\Omega\$")
            }
        }
        val pages = DocumentVectorEngine.compileToPages(longMd, bed)
        assertTrue("Expected multi-page split, got ${pages.size}", pages.size >= 2)
        val firstMarker = pages.first().polylines.firstOrNull { line ->
            line.points.all { it.xMm < 8f }
        }
        assertTrue(firstMarker != null && firstMarker.points.size >= 4)
    }

    @Test
    fun phase4EnginesAndIterativeRdpStayBoundedAndSafe() {
        val img = LuminanceImage.syntheticSample(80, 80)
        val fmm = FmmContourPlugin.generate(bed, img, ParamValues())
        assertTrue(fmm.strokeCount > 0)
        assertAllPointsInBed(fmm)

        for (plugin in listOf(HedcutPlugin, StringArtPlugin, FlowFieldPlugin, DarkestTraceErasePlugin)) {
            val doc = plugin.generate(bed, img, ParamValues())
            assertTrue("${plugin.id} produced no strokes", doc.strokeCount > 0)
            assertAllPointsInBed(doc)
        }

        val ana = AnamorphicFilter.apply(fmm, ParamValues())
        assertAllPointsInBed(ana)
        val micro = MicroTextFilter.apply(HedcutPlugin.generate(bed, img, ParamValues()), ParamValues())
        assertTrue(micro.strokeCount > 0)

        val dense = (0..5000).map { i -> Point2D(i * 0.02f, 50f + sin(i * 0.1f) * 2f) }
        val simplified = RdpSimplifyFilter.simplify(dense, 0.15f)
        assertTrue(simplified.size in 2..dense.size)
        assertTrue(DiagnosticPatternRegistry.imageGeneratorById(TspSingleLinePlugin.id) === TspSingleLinePlugin)
        assertTrue(DiagnosticPatternRegistry.imageGeneratorById(FmmContourPlugin.id) === FmmContourPlugin)
        assertTrue(DiagnosticPatternRegistry.generatorById(CircuitDocumentPlugin.id) === CircuitDocumentPlugin)
    }

    @Test
    fun luminanceImageGrayscaleBinaryRoundTripsAndRejectsCorruptData() {
        val original = LuminanceImage.syntheticSample(24, 18)
        val encoded = original.toGrayscaleBytes()
        assertEquals(8 + 24 * 18, encoded.size)
        val decoded = requireNotNull(LuminanceImage.fromGrayscaleBytes(encoded))
        assertEquals(24, decoded.width)
        assertEquals(18, decoded.height)
        for (y in 0 until 18) {
            for (x in 0 until 24) {
                assertEquals(original.at(x, y), decoded.at(x, y), 1f / 255f + 1e-4f)
            }
        }
        assertEquals(null, LuminanceImage.fromGrayscaleBytes(byteArrayOf(1, 2, 3)))
        assertEquals(null, LuminanceImage.fromGrayscaleBytes(encoded.copyOf(encoded.size - 1)))
    }

    @Test
    fun vectorPipelineRunsMicroTextAfterTransformSoCharHeightStaysPhysical() {
        val base = VectorDocument(
            name = "horiz",
            polylines = listOf(Polyline(listOf(Point2D(10f, 50f), Point2D(90f, 50f)))),
            bed = bed
        )
        val microParams = ParamValues().with(MicroTextFilter.charHeightParam.key, 2.5f)
        val unscaled = VectorPipeline.compileDocument(
            document = base,
            config = config,
            enableMicroText = true,
            microTextParams = microParams
        ).document.boundingBox()
        val halfScaled = VectorPipeline.compileDocument(
            document = base,
            config = config,
            transform = BedTransform(scale = 0.5f),
            enableMicroText = true,
            microTextParams = microParams
        ).document.boundingBox()
        val h1 = unscaled.maxYMm - unscaled.minYMm
        val h2 = halfScaled.maxYMm - halfScaled.minYMm
        assertEquals(h1, h2, 0.25f)
    }

    private fun assertAllPointsInBed(doc: VectorDocument) {
        for (line in doc.polylines) {
            for (pt in line.points) {
                assertTrue("x=${pt.xMm} out of bounds", pt.xMm.isFinite() && pt.xMm in 0f..bed.maxXMm)
                assertTrue("y=${pt.yMm} out of bounds", pt.yMm.isFinite() && pt.yMm in 0f..bed.maxYMm)
            }
        }
    }
}