package com.plotter.engine

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

enum class PaperPreset(val label: String) {
    FULL_BED("Full Bed"),
    MARGIN_5("5mm Margin"),
    MARGIN_10("10mm Margin"),
    SQUARE_80("80mm Sq"),
    A6_MINI("A6 Crop")
}

data class BedTransform(
    val scale: Float = 1f,
    val offsetXMm: Float = 0f,
    val offsetYMm: Float = 0f,
    val rotationDeg: Float = 0f
) {
    val isIdentity: Boolean
        get() = scale == 1f && offsetXMm == 0f && offsetYMm == 0f && rotationDeg == 0f

    fun apply(document: VectorDocument, preset: PaperPreset = PaperPreset.FULL_BED): VectorDocument {
        if (document.polylines.isEmpty() || (preset == PaperPreset.FULL_BED && isIdentity)) {
            return document
        }

        val bed = document.bed
        val box = document.boundingBox()
        val srcCx = (box.minXMm + box.maxXMm) / 2f
        val srcCy = (box.minYMm + box.maxYMm) / 2f
        val srcW = (box.maxXMm - box.minXMm).coerceAtLeast(0.001f)
        val srcH = (box.maxYMm - box.minYMm).coerceAtLeast(0.001f)

        val rect = presetRect(bed, preset)
        val fitScale = if (preset == PaperPreset.FULL_BED) {
            1f
        } else {
            min(rect.width / srcW, rect.height / srcH)
        }
        val targetCx = (if (preset == PaperPreset.FULL_BED) srcCx else rect.centerX) + offsetXMm
        val targetCy = (if (preset == PaperPreset.FULL_BED) srcCy else rect.centerY) + offsetYMm

        val effScale = (fitScale * scale).coerceIn(0.05f, 10f)
        val rad = rotationDeg.toDouble() * PI / 180.0
        val cosA = cos(rad).toFloat()
        val sinA = sin(rad).toFloat()

        val transformed = document.polylines.map { line ->
            line.copy(
                points = line.points.map { pt ->
                    val dx = (pt.xMm - srcCx) * effScale
                    val dy = (pt.yMm - srcCy) * effScale
                    val rx = dx * cosA - dy * sinA
                    val ry = dx * sinA + dy * cosA
                    Point2D(
                        xMm = (targetCx + rx).coerceIn(0f, bed.maxXMm),
                        yMm = (targetCy + ry).coerceIn(0f, bed.maxYMm)
                    )
                }
            )
        }
        return document.copy(polylines = transformed)
    }

    private data class RectMm(val minX: Float, val minY: Float, val maxX: Float, val maxY: Float) {
        val width: Float get() = (maxX - minX).coerceAtLeast(1f)
        val height: Float get() = (maxY - minY).coerceAtLeast(1f)
        val centerX: Float get() = (minX + maxX) / 2f
        val centerY: Float get() = (minY + maxY) / 2f
    }

    private fun presetRect(bed: BedBounds, preset: PaperPreset): RectMm {
        val mx = bed.maxXMm
        val my = bed.maxYMm
        return when (preset) {
            PaperPreset.FULL_BED -> RectMm(0f, 0f, mx, my)
            PaperPreset.MARGIN_5 -> {
                val m = min(5f, min(mx, my) / 2f - 1f).coerceAtLeast(0f)
                RectMm(m, m, mx - m, my - m)
            }
            PaperPreset.MARGIN_10 -> {
                val m = min(10f, min(mx, my) / 2f - 1f).coerceAtLeast(0f)
                RectMm(m, m, mx - m, my - m)
            }
            PaperPreset.SQUARE_80 -> {
                val side = min(80f, min(mx, my) - 4f).coerceAtLeast(4f)
                RectMm((mx - side) / 2f, (my - side) / 2f, (mx + side) / 2f, (my + side) / 2f)
            }
            PaperPreset.A6_MINI -> {
                val h = min(my - 4f, (mx - 4f) * 1.414f).coerceAtLeast(4f)
                val w = min(mx - 4f, h / 1.414f).coerceAtLeast(4f)
                RectMm((mx - w) / 2f, (my - h) / 2f, (mx + w) / 2f, (my + h) / 2f)
            }
        }
    }
}