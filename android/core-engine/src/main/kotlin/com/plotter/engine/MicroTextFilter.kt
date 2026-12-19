package com.plotter.engine

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Micro-Text Vector Steganography Filter (Phase 4).
 * Replaces polyline hatch segments with microscopic HersheyStrokeFont text tracing along them.
 */
object MicroTextFilter : VectorFilterPlugin {
    val charHeightParam = ParamSpec.FloatRange("char_h", "Char Height (mm)", 1.9f, 1.0f, 3.6f, 0.1f)
    val textParam = ParamSpec.Choice(
        "payload",
        "Text Payload",
        "CNC-PLOTTER-2D-IOT ",
        listOf("CNC-PLOTTER-2D-IOT ", "V=IR  P=VI  Z=R+jX ", "0.7MM-SGP102-INK   ")
    )

    override val id: String = "filter_microtext"
    override val displayName: String = "Micro-Text Hatch"
    override val parameters: List<ParamSpec> = listOf(charHeightParam, textParam)

    override fun apply(document: VectorDocument, params: ParamValues): VectorDocument {
        val charH = params.float(charHeightParam)
        val payload = params.choice(textParam).ifBlank { "PLOTTER " }
        val stepW = charH * 0.85f
        val out = ArrayList<Polyline>()
        var charIdx = 0

        for (line in document.polylines) {
            if (line.points.size < 2) continue
            for (i in 0 until line.points.lastIndex) {
                val a = line.points[i]
                val b = line.points[i + 1]
                val len = hypot(b.xMm - a.xMm, b.yMm - a.yMm)
                if (len < stepW) continue
                val angle = atan2((b.yMm - a.yMm).toDouble(), (b.xMm - a.xMm).toDouble()).toFloat()
                val cosA = cos(angle.toDouble()).toFloat()
                val sinA = sin(angle.toDouble()).toFloat()
                var dist = 0f
                while (dist + stepW * 0.7f <= len && out.size < 1800) {
                    val ch = payload[charIdx % payload.length]
                    val ox = a.xMm + cosA * dist
                    val oy = a.yMm + sinA * dist
                    out.addAll(
                        HersheyStrokeFont.renderChar(
                            ch = ch,
                            originX = ox,
                            originY = oy,
                            capHeightMm = charH,
                            angleRad = angle,
                            charIndex = charIdx
                        )
                    )
                    dist += stepW
                    charIdx++
                }
            }
            if (out.size >= 1800) break
        }
        return document.copy(name = "${document.name}_microtext", polylines = out)
    }
}
