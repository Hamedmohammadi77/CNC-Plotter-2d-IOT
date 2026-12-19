package com.plotter.engine

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Pure-Kotlin inline <svg> parser and vector flattener for circuit schematics.
 * Supports: viewBox, <line>, <polyline>, <polygon>, <rect>, <circle>, <ellipse>,
 * <text> (via HersheyStrokeFont), <g transform="translate/scale/rotate">, and
 * <path d="..."> (M/L/H/V/C/Q/Z absolute & relative).
 */
object SvgVectorParser {
    private data class Affine2D(
        val a: Float = 1f, val b: Float = 0f,
        val c: Float = 0f, val d: Float = 1f,
        val tx: Float = 0f, val ty: Float = 0f
    ) {
        fun map(x: Float, y: Float): Pair<Float, Float> = (a * x + c * y + tx) to (b * x + d * y + ty)
        fun multiply(other: Affine2D): Affine2D = Affine2D(
            a = a * other.a + c * other.b,
            b = b * other.a + d * other.b,
            c = a * other.c + c * other.d,
            d = b * other.c + d * other.d,
            tx = a * other.tx + c * other.ty + tx,
            ty = b * other.tx + d * other.ty + ty
        )
    }

    data class ParsedSvg(
        val viewWidth: Float,
        val viewHeight: Float,
        /** Normalized in SVG top-down coordinates [0..viewWidth, 0..viewHeight]. */
        val polylines: List<List<Pair<Float, Float>>>
    )

    fun parse(svgMarkup: String): ParsedSvg {
        val tagRegex = Regex("<(/?)([a-zA-Z]+)([^>]*)(/?)>")
        var vbW = 160f
        var vbH = 80f

        val stack = ArrayDeque<Affine2D>()
        stack.addLast(Affine2D())
        val out = ArrayList<List<Pair<Float, Float>>>()

        for (match in tagRegex.findAll(svgMarkup)) {
            val isClose = match.groupValues[1] == "/"
            val tag = match.groupValues[2].lowercase()
            val attrsRaw = match.groupValues[3]
            val isSelfClose = match.groupValues[4] == "/"

            if (isClose) {
                if (tag == "g" && stack.size > 1) stack.removeLast()
                continue
            }

            val attrs = parseAttrs(attrsRaw)
            val curXform = stack.last()

            if (tag == "svg") {
                val vb = attrs["viewbox"] ?: attrs["viewBox"]
                if (vb != null) {
                    val nums = parseNumbers(vb)
                    if (nums.size >= 4) {
                        vbW = nums[2].coerceAtLeast(1f)
                        vbH = nums[3].coerceAtLeast(1f)
                    }
                } else {
                    attrs["width"]?.filter { it.isDigit() || it == '.' }?.toFloatOrNull()?.let { vbW = it.coerceAtLeast(1f) }
                    attrs["height"]?.filter { it.isDigit() || it == '.' }?.toFloatOrNull()?.let { vbH = it.coerceAtLeast(1f) }
                }
                continue
            }

            if (tag == "g") {
                val gXform = attrs["transform"]?.let { parseTransform(it) } ?: Affine2D()
                if (!isSelfClose) stack.addLast(curXform.multiply(gXform))
                continue
            }

            val localXform = attrs["transform"]?.let { curXform.multiply(parseTransform(it)) } ?: curXform
            when (tag) {
                "line" -> {
                    val x1 = attrs["x1"]?.toFloatOrNull() ?: 0f
                    val y1 = attrs["y1"]?.toFloatOrNull() ?: 0f
                    val x2 = attrs["x2"]?.toFloatOrNull() ?: 0f
                    val y2 = attrs["y2"]?.toFloatOrNull() ?: 0f
                    out.add(listOf(localXform.map(x1, y1), localXform.map(x2, y2)))
                }
                "polyline", "polygon" -> {
                    val pts = parsePointPairs(attrs["points"].orEmpty())
                    if (pts.size >= 2) {
                        val mapped = pts.map { localXform.map(it.first, it.second) }.toMutableList()
                        if (tag == "polygon") mapped.add(mapped.first())
                        out.add(mapped)
                    }
                }
                "rect" -> {
                    val x = attrs["x"]?.toFloatOrNull() ?: 0f
                    val y = attrs["y"]?.toFloatOrNull() ?: 0f
                    val w = attrs["width"]?.toFloatOrNull() ?: 0f
                    val h = attrs["height"]?.toFloatOrNull() ?: 0f
                    if (w > 0f && h > 0f) {
                        out.add(listOf(
                            localXform.map(x, y),
                            localXform.map(x + w, y),
                            localXform.map(x + w, y + h),
                            localXform.map(x, y + h),
                            localXform.map(x, y)
                        ))
                    }
                }
                "circle" -> {
                    val cx = attrs["cx"]?.toFloatOrNull() ?: 0f
                    val cy = attrs["cy"]?.toFloatOrNull() ?: 0f
                    val r = attrs["r"]?.toFloatOrNull() ?: 0f
                    if (r > 0f) {
                        val segs = 20
                        val pts = (0..segs).map { i ->
                            val a = 2.0 * PI * i / segs
                            localXform.map((cx + r * cos(a)).toFloat(), (cy + r * sin(a)).toFloat())
                        }
                        out.add(pts)
                    }
                }
                "ellipse" -> {
                    val cx = attrs["cx"]?.toFloatOrNull() ?: 0f
                    val cy = attrs["cy"]?.toFloatOrNull() ?: 0f
                    val rx = attrs["rx"]?.toFloatOrNull() ?: 0f
                    val ry = attrs["ry"]?.toFloatOrNull() ?: 0f
                    if (rx > 0f && ry > 0f) {
                        val segs = 24
                        val pts = (0..segs).map { i ->
                            val a = 2.0 * PI * i / segs
                            localXform.map((cx + rx * cos(a)).toFloat(), (cy + ry * sin(a)).toFloat())
                        }
                        out.add(pts)
                    }
                }
                "path" -> {
                    val d = attrs["d"].orEmpty()
                    for (sub in flattenPathData(d)) {
                        if (sub.size >= 2) {
                            out.add(sub.map { localXform.map(it.first, it.second) })
                        }
                    }
                }
                "text" -> {
                    val x = attrs["x"]?.toFloatOrNull() ?: 0f
                    val y = attrs["y"]?.toFloatOrNull() ?: 0f
                    val fontSize = (attrs["size"] ?: attrs["font-size"])?.filter { it.isDigit() || it == '.' }?.toFloatOrNull() ?: 6f
                    val endOfOpen = match.range.last + 1
                    val closeIdx = svgMarkup.indexOf("</text>", endOfOpen, ignoreCase = true)
                    if (closeIdx > endOfOpen) {
                        val label = svgMarkup.substring(endOfOpen, closeIdx).trim()
                        // Render Hershey in bottom-up Y, then flip back into SVG top-down Y space
                        val (glyphLines, _) = HersheyStrokeFont.renderString(
                            text = label,
                            startX = 0f,
                            baselineY = 0f,
                            capHeightMm = fontSize
                        )
                        for (gl in glyphLines) {
                            val mapped = gl.points.map { pt ->
                                localXform.map(x + pt.xMm, y - pt.yMm)
                            }
                            if (mapped.size >= 2) out.add(mapped)
                        }
                    }
                }
            }
        }
        return ParsedSvg(vbW, vbH, out)
    }

    /** Places parsed SVG into bed mm coordinates (origin at bottom-left, topY = top edge of box). */
    fun placeToBed(
        parsed: ParsedSvg,
        leftMm: Float,
        topMm: Float,
        targetWidthMm: Float,
        maxHeightMm: Float
    ): Pair<List<Polyline>, Float> {
        val sx = targetWidthMm / parsed.viewWidth.coerceAtLeast(1f)
        val sy = maxHeightMm / parsed.viewHeight.coerceAtLeast(1f)
        val scale = minOf(sx, sy)
        val drawW = parsed.viewWidth * scale
        val drawH = parsed.viewHeight * scale
        val offsetX = leftMm + (targetWidthMm - drawW) * 0.5f

        val lines = parsed.polylines.mapNotNull { pts ->
            if (pts.size < 2) null
            else Polyline(pts.map { (px, py) -> Point2D(offsetX + px * scale, topMm - py * scale) })
        }
        return lines to drawH
    }

    private fun parseAttrs(raw: String): Map<String, String> {
        val map = HashMap<String, String>()
        val rx = Regex("([a-zA-Z:-]+)\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)')")
        for (m in rx.findAll(raw)) {
            map[m.groupValues[1].lowercase()] = if (m.groupValues[2].isNotEmpty()) m.groupValues[2] else m.groupValues[3]
        }
        return map
    }

    private fun parseTransform(raw: String): Affine2D {
        var result = Affine2D()
        val rx = Regex("(translate|scale|rotate)\\(([^)]*)\\)")
        for (m in rx.findAll(raw)) {
            val fn = m.groupValues[1].lowercase()
            val nums = parseNumbers(m.groupValues[2])
            val t = when (fn) {
                "translate" -> Affine2D(tx = nums.getOrElse(0) { 0f }, ty = nums.getOrElse(1) { 0f })
                "scale" -> {
                    val sx = nums.getOrElse(0) { 1f }
                    val sy = nums.getOrElse(1) { sx }
                    Affine2D(a = sx, d = sy)
                }
                "rotate" -> {
                    val deg = nums.getOrElse(0) { 0f }
                    val rad = deg * PI / 180.0
                    val cs = cos(rad).toFloat()
                    val sn = sin(rad).toFloat()
                    val cx = nums.getOrElse(1) { 0f }
                    val cy = nums.getOrElse(2) { 0f }
                    if (cx != 0f || cy != 0f) {
                        Affine2D(tx = cx, ty = cy)
                            .multiply(Affine2D(a = cs, b = sn, c = -sn, d = cs))
                            .multiply(Affine2D(tx = -cx, ty = -cy))
                    } else {
                        Affine2D(a = cs, b = sn, c = -sn, d = cs)
                    }
                }
                else -> Affine2D()
            }
            result = result.multiply(t)
        }
        return result
    }

    private fun parseNumbers(s: String): List<Float> {
        val rx = Regex("-?(?:\\d+\\.?\\d*|\\.\\d+)(?:[eE][-+]?\\d+)?")
        return rx.findAll(s).mapNotNull { it.value.toFloatOrNull() }.toList()
    }

    private fun parsePointPairs(s: String): List<Pair<Float, Float>> {
        val nums = parseNumbers(s)
        val out = ArrayList<Pair<Float, Float>>(nums.size / 2)
        var i = 0
        while (i + 1 < nums.size) {
            out.add(nums[i] to nums[i + 1])
            i += 2
        }
        return out
    }

    private fun flattenPathData(d: String): List<List<Pair<Float, Float>>> {
        val tokenRx = Regex("[MmLlHhVvCcQqZz]|-?(?:\\d+\\.?\\d*|\\.\\d+)(?:[eE][-+]?\\d+)?")
        val tokens = tokenRx.findAll(d).map { it.value }.toList()
        val paths = ArrayList<List<Pair<Float, Float>>>()
        var current = ArrayList<Pair<Float, Float>>()

        var i = 0
        var cmd = 'M'
        var cx = 0f
        var cy = 0f
        var startX = 0f
        var startY = 0f

        fun nextNum(): Float? = if (i < tokens.size && !tokens[i][0].isLetter()) tokens[i++].toFloatOrNull() else null

        while (i < tokens.size) {
            val tok = tokens[i]
            if (tok.length == 1 && tok[0].isLetter()) {
                cmd = tok[0]
                i++
                if (cmd == 'Z' || cmd == 'z') {
                    if (current.isNotEmpty()) {
                        current.add(startX to startY)
                        paths.add(current)
                        current = ArrayList()
                    }
                    cx = startX; cy = startY
                    continue
                }
            }

            when (cmd) {
                'M', 'm' -> {
                    val x = nextNum() ?: break
                    val y = nextNum() ?: break
                    if (current.size >= 2) paths.add(current)
                    current = ArrayList()
                    val nx = if (cmd == 'm') cx + x else x
                    val ny = if (cmd == 'm') cy + y else y
                    cx = nx; cy = ny; startX = nx; startY = ny
                    current.add(cx to cy)
                    cmd = if (cmd == 'm') 'l' else 'L'
                }
                'L', 'l' -> {
                    val x = nextNum() ?: break
                    val y = nextNum() ?: break
                    cx = if (cmd == 'l') cx + x else x
                    cy = if (cmd == 'l') cy + y else y
                    current.add(cx to cy)
                }
                'H', 'h' -> {
                    val x = nextNum() ?: break
                    cx = if (cmd == 'h') cx + x else x
                    current.add(cx to cy)
                }
                'V', 'v' -> {
                    val y = nextNum() ?: break
                    cy = if (cmd == 'v') cy + y else y
                    current.add(cx to cy)
                }
                'Q', 'q' -> {
                    val x1 = nextNum() ?: break
                    val y1 = nextNum() ?: break
                    val x2 = nextNum() ?: break
                    val y2 = nextNum() ?: break
                    val px1 = if (cmd == 'q') cx + x1 else x1
                    val py1 = if (cmd == 'q') cy + y1 else y1
                    val px2 = if (cmd == 'q') cx + x2 else x2
                    val py2 = if (cmd == 'q') cy + y2 else y2
                    val segs = 10
                    for (s in 1..segs) {
                        val t = s.toFloat() / segs
                        val mt = 1f - t
                        val bx = mt * mt * cx + 2f * mt * t * px1 + t * t * px2
                        val by = mt * mt * cy + 2f * mt * t * py1 + t * t * py2
                        current.add(bx to by)
                    }
                    cx = px2; cy = py2
                }
                'C', 'c' -> {
                    val x1 = nextNum() ?: break
                    val y1 = nextNum() ?: break
                    val x2 = nextNum() ?: break
                    val y2 = nextNum() ?: break
                    val x3 = nextNum() ?: break
                    val y3 = nextNum() ?: break
                    val px1 = if (cmd == 'c') cx + x1 else x1
                    val py1 = if (cmd == 'c') cy + y1 else y1
                    val px2 = if (cmd == 'c') cx + x2 else x2
                    val py2 = if (cmd == 'c') cy + y2 else y2
                    val px3 = if (cmd == 'c') cx + x3 else x3
                    val py3 = if (cmd == 'c') cy + y3 else y3
                    val segs = 14
                    for (s in 1..segs) {
                        val t = s.toFloat() / segs
                        val mt = 1f - t
                        val bx = mt * mt * mt * cx + 3f * mt * mt * t * px1 + 3f * mt * t * t * px2 + t * t * t * px3
                        val by = mt * mt * mt * cy + 3f * mt * mt * t * py1 + 3f * mt * t * t * py2 + t * t * t * py3
                        current.add(bx to by)
                    }
                    cx = px3; cy = py3
                }
                else -> i++
            }
        }
        if (current.size >= 2) paths.add(current)
        return paths
    }
}
