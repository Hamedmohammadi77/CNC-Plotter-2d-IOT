package com.plotter.engine

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

object BoundaryFramePattern : VectorGeneratorPlugin {
    val marginParam = ParamSpec.FloatRange("margin_mm", "Inset Margin (mm)", 2f, 0f, 20f, 1f)

    override val id: String = "diag_frame"
    override val displayName: String = "Bed Boundary Frame"
    override val description: String = "Traces outer bed rectangle for paper alignment and Dry-Run framing."
    override val parameters: List<ParamSpec> = listOf(marginParam)

    override fun generate(bed: BedBounds, params: ParamValues): VectorDocument {
        val maxMargin = min(bed.maxXMm, bed.maxYMm) / 2f - 1f
        val m = params.float(marginParam).coerceIn(0f, maxMargin.coerceAtLeast(0f))
        val x1 = bed.maxXMm - m
        val y1 = bed.maxYMm - m
        val rect = Polyline(
            listOf(
                Point2D(m, m),
                Point2D(x1, m),
                Point2D(x1, y1),
                Point2D(m, y1),
                Point2D(m, m)
            )
        )
        return VectorDocument("boundary_frame", listOf(rect), bed)
    }
}

object CalibrationSquarePattern : VectorGeneratorPlugin {
    val sizeParam = ParamSpec.FloatRange("size_mm", "Square Size (mm)", 50f, 10f, 90f, 5f)
    val diagonalsParam = ParamSpec.Toggle("diagonals", "Include Diagonals", true)

    override val id: String = "diag_square"
    override val displayName: String = "Calibration Square"
    override val description: String = "Centered square + diagonals for ruler steps/mm and skew calibration."
    override val parameters: List<ParamSpec> = listOf(sizeParam, diagonalsParam)

    override fun generate(bed: BedBounds, params: ParamValues): VectorDocument {
        val maxSize = (min(bed.maxXMm, bed.maxYMm) - 4f).coerceAtLeast(5f)
        val size = params.float(sizeParam).coerceAtMost(maxSize)
        val x0 = (bed.maxXMm - size) / 2f
        val y0 = (bed.maxYMm - size) / 2f
        val x1 = x0 + size
        val y1 = y0 + size

        val strokes = mutableListOf(
            Polyline(
                listOf(
                    Point2D(x0, y0),
                    Point2D(x1, y0),
                    Point2D(x1, y1),
                    Point2D(x0, y1),
                    Point2D(x0, y0)
                )
            )
        )
        if (params.bool(diagonalsParam)) {
            strokes.add(Polyline(listOf(Point2D(x0, y0), Point2D(x1, y1))))
            strokes.add(Polyline(listOf(Point2D(x0, y1), Point2D(x1, y0))))
        }
        return VectorDocument("calibration_square_${size.toInt()}mm", strokes, bed)
    }
}

object BacklashCombPattern : VectorGeneratorPlugin {
    val axisParam = ParamSpec.Choice("axis", "Test Axis", "XY", listOf("XY", "X", "Y"))
    val pairsParam = ParamSpec.IntRange("pairs", "Line Pairs", 6, 2, 12)
    val lengthParam = ParamSpec.FloatRange("length_mm", "Bar Length (mm)", 25f, 10f, 40f, 5f)

    override val id: String = "diag_backlash"
    override val displayName: String = "Backlash Comb"
    override val description: String = "Alternating forward/reverse bars to visually tune backlash steps."
    override val parameters: List<ParamSpec> = listOf(axisParam, pairsParam, lengthParam)

    override fun generate(bed: BedBounds, params: ParamValues): VectorDocument {
        val axisChoice = params.choice(axisParam)
        val pairs = params.int(pairsParam)
        val barLen = params.float(lengthParam).coerceAtMost(min(bed.maxXMm, bed.maxYMm) * 0.4f)
        val spacing = 2.5f
        val strokes = mutableListOf<Polyline>()

        if (axisChoice == "XY" || axisChoice == "X") {
            val startX = 10f.coerceAtMost(bed.maxXMm - barLen - 2f).coerceAtLeast(2f)
            val endX = (startX + barLen).coerceAtMost(bed.maxXMm - 2f)
            val baseY = (bed.maxYMm * 0.55f).coerceAtMost(bed.maxYMm - (pairs * 2 * spacing) - 2f).coerceAtLeast(4f)
            for (i in 0 until pairs) {
                val yFwd = (baseY + (i * 2) * spacing).coerceAtMost(bed.maxYMm - 2f)
                val yRev = (baseY + (i * 2 + 1) * spacing).coerceAtMost(bed.maxYMm - 2f)
                strokes.add(Polyline(listOf(Point2D(startX, yFwd), Point2D(endX, yFwd))))
                strokes.add(Polyline(listOf(Point2D(endX, yRev), Point2D(startX, yRev))))
            }
        }

        if (axisChoice == "XY" || axisChoice == "Y") {
            val startY = 10f.coerceAtMost(bed.maxYMm - barLen - 2f).coerceAtLeast(2f)
            val endY = (startY + barLen).coerceAtMost(bed.maxYMm - 2f)
            val baseX = (bed.maxXMm * 0.55f).coerceAtMost(bed.maxXMm - (pairs * 2 * spacing) - 2f).coerceAtLeast(4f)
            for (i in 0 until pairs) {
                val xFwd = (baseX + (i * 2) * spacing).coerceAtMost(bed.maxXMm - 2f)
                val xRev = (baseX + (i * 2 + 1) * spacing).coerceAtMost(bed.maxXMm - 2f)
                strokes.add(Polyline(listOf(Point2D(xFwd, startY), Point2D(xFwd, endY))))
                strokes.add(Polyline(listOf(Point2D(xRev, endY), Point2D(xRev, startY))))
            }
        }
        return VectorDocument("backlash_comb_${axisChoice.lowercase()}", strokes, bed)
    }
}

object ZPressureLadderPattern : VectorGeneratorPlugin {
    val startZParam = ParamSpec.FloatRange("start_z_mm", "Start Z (mm)", 0.2f, -1.5f, 1.0f, 0.1f)
    val endZParam = ParamSpec.FloatRange("end_z_mm", "End Z (mm)", -0.8f, -2.0f, 0.5f, 0.1f)
    val stepsParam = ParamSpec.IntRange("steps", "Test Bars", 8, 3, 15)

    override val id: String = "diag_z_ladder"
    override val displayName: String = "Z-Pressure Ladder"
    override val description: String = "Sweeps Z height across parallel bars to tune BIC contact & shading."
    override val parameters: List<ParamSpec> = listOf(startZParam, endZParam, stepsParam)

    override fun generate(bed: BedBounds, params: ParamValues): VectorDocument {
        val startZ = params.float(startZParam)
        val endZ = params.float(endZParam)
        val count = params.int(stepsParam)

        val marginX = (bed.maxXMm * 0.15f).coerceAtLeast(4f)
        val x0 = marginX
        val x1 = (bed.maxXMm - marginX).coerceAtLeast(x0 + 5f)
        val marginY = (bed.maxYMm * 0.15f).coerceAtLeast(4f)
        val usableH = (bed.maxYMm - marginY * 2f).coerceAtLeast(5f)

        val strokes = (0 until count).map { idx ->
            val t = if (count == 1) 0f else idx.toFloat() / (count - 1).toFloat()
            val y = marginY + usableH * (1f - t)
            val z = startZ + (endZ - startZ) * t
            Polyline(
                points = listOf(Point2D(x0, y), Point2D(x1, y)),
                zMm = z
            )
        }
        return VectorDocument("z_pressure_ladder", strokes, bed)
    }
}

object StressSpiralPattern : VectorGeneratorPlugin {
    val turnsParam = ParamSpec.IntRange("turns", "Spiral Turns", 6, 2, 12)
    val segmentsParam = ParamSpec.IntRange("segments_per_turn", "Segments / Turn", 36, 12, 72)
    val marginParam = ParamSpec.FloatRange("margin_mm", "Outer Margin (mm)", 6f, 2f, 20f, 1f)

    override val id: String = "diag_spiral"
    override val displayName: String = "Ring-Buffer Stress Spiral"
    override val description: String = "Continuous multi-segment spiral stressing 32-slot sliding-window flow."
    override val parameters: List<ParamSpec> = listOf(turnsParam, segmentsParam, marginParam)

    override fun generate(bed: BedBounds, params: ParamValues): VectorDocument {
        val turns = params.int(turnsParam)
        val segPerTurn = params.int(segmentsParam)
        val margin = params.float(marginParam)

        val cx = bed.maxXMm / 2f
        val cy = bed.maxYMm / 2f
        val maxRadius = (min(bed.maxXMm, bed.maxYMm) / 2f - margin).coerceAtLeast(3f)
        val totalSegments = turns * segPerTurn
        val points = ArrayList<Point2D>(totalSegments + 1)

        for (i in 0..totalSegments) {
            val t = i.toFloat() / totalSegments.toFloat()
            val angle = t * turns * 2.0 * PI
            val r = maxRadius * t
            points.add(
                Point2D(
                    xMm = (cx + r * cos(angle)).toFloat().coerceIn(0f, bed.maxXMm),
                    yMm = (cy + r * sin(angle)).toFloat().coerceIn(0f, bed.maxYMm)
                )
            )
        }
        return VectorDocument("stress_spiral_${turns}t", listOf(Polyline(points)), bed)
    }
}