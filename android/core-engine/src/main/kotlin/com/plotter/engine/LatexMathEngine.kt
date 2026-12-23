package com.plotter.engine

import kotlin.math.max

/**
 * Pure-JVM recursive-descent LaTeX math AST parser + vector stroke layout engine.
 * Renders directly to HersheyStrokeFont polylines + geometric fraction bars, radicals,
 * matrix brackets, accents, superscripts, and subscripts. ZERO network/KaTeX/MathJax.
 */
sealed interface MathNode {
    data class Text(val value: String, val italic: Boolean = false) : MathNode
    data class Row(val items: List<MathNode>) : MathNode
    data class Frac(val num: MathNode, val den: MathNode) : MathNode
    data class Sqrt(val body: MathNode) : MathNode
    data class Script(val base: MathNode, val sub: MathNode?, val sup: MathNode?) : MathNode
    data class BigOp(val symbol: String, val lower: MathNode?, val upper: MathNode?) : MathNode
    data class Delim(val left: String, val body: MathNode, val right: String) : MathNode
    data class Accent(val kind: String, val body: MathNode) : MathNode
    data class Matrix(val style: String, val rows: List<List<MathNode>>) : MathNode
}

data class MathBox(
    val width: Float,
    val ascent: Float, // height above baseline
    val descent: Float, // depth below baseline (>= 0)
    val polylines: List<Polyline>
) {
    val totalHeight: Float get() = ascent + descent
}

object LatexMathEngine {
    val macros: Map<String, String> = mapOf(
        "Omega" to "Ω", "omega" to "ω", "mu" to "μ", "phi" to "φ", "Phi" to "Φ",
        "theta" to "θ", "pi" to "π", "Delta" to "Δ", "delta" to "δ", "Sigma" to "Σ",
        "sigma" to "σ", "alpha" to "α", "beta" to "β", "gamma" to "γ", "epsilon" to "ε",
        "varepsilon" to "ε", "lambda" to "λ", "tau" to "τ", "Psi" to "Ψ",
        "approx" to "≈", "neq" to "≠", "ne" to "≠", "leq" to "≤", "le" to "≤",
        "geq" to "≥", "ge" to "≥", "pm" to "±", "times" to "×", "cdot" to "·",
        "div" to "÷", "to" to "→", "rightarrow" to "→", "angle" to "∠",
        "parallel" to "∥", "infty" to "∞", "circ" to "°", "deg" to "°",
        "sum" to "∑", "int" to "∫", "quad" to "  ", "qquad" to "    ",
        "," to " ", ";" to " ", " " to " ", "{" to "{", "}" to "}"
    )

    fun replaceMacrosForDisplay(tex: String): String {
        var s = tex
        for ((k, v) in macros) {
            if (k.length > 1 && k[0].isLetter()) {
                s = s.replace(Regex("\\\\$k\\b"), v)
            }
        }
        return s.replace("\\,", " ").replace("\\;", " ").replace("\\ ", " ")
    }

    fun parse(input: String): MathNode {
        val parser = Parser(input.trim())
        return parser.parseRow(stopTokens = emptySet())
    }

    fun layout(
        node: MathNode,
        capHeightMm: Float,
        doublePassBold: Boolean = false
    ): MathBox = renderNode(node, 0f, 0f, capHeightMm, doublePassBold)

    fun render(
        tex: String,
        originX: Float,
        baselineY: Float,
        capHeightMm: Float,
        doublePassBold: Boolean = false
    ): MathBox {
        val ast = parse(tex)
        return renderNode(ast, originX, baselineY, capHeightMm, doublePassBold)
    }

    private fun renderNode(
        node: MathNode,
        ox: Float,
        by: Float,
        h: Float,
        bold: Boolean
    ): MathBox {
        return when (node) {
            is MathNode.Text -> {
                val slant = if (node.italic) 0.14f else 0f
                val (lines, adv) = HersheyStrokeFont.renderString(
                    text = node.value,
                    startX = ox,
                    baselineY = by,
                    capHeightMm = h,
                    italicSlant = slant,
                    doublePassBold = bold,
                    letterSpacingFactor = 1.03f
                )
                MathBox(adv, h * 1.05f, h * 0.25f, lines)
            }

            is MathNode.Row -> {
                var cx = ox
                var asc = h * 0.85f
                var desc = h * 0.18f
                val lines = ArrayList<Polyline>()
                for (item in node.items) {
                    val b = renderNode(item, cx, by, h, bold)
                    lines.addAll(b.polylines)
                    cx += b.width
                    if (b.ascent > asc) asc = b.ascent
                    if (b.descent > desc) desc = b.descent
                }
                MathBox(cx - ox, asc, desc, lines)
            }

            is MathNode.Frac -> {
                val subH = (h * 0.74f).coerceAtLeast(1.65f)
                val numM = renderNode(node.num, 0f, 0f, subH, bold)
                val denM = renderNode(node.den, 0f, 0f, subH, bold)
                val padX = h * 0.28f
                val barW = max(numM.width, denM.width) + padX * 2f
                val axisY = by + h * 0.38f
                val gap = h * 0.18f

                val numBaseline = axisY + gap + numM.descent
                val denBaseline = axisY - gap - denM.ascent

                val numX = ox + (barW - numM.width) * 0.5f
                val denX = ox + (barW - denM.width) * 0.5f

                val lines = ArrayList<Polyline>()
                lines.addAll(shift(numM.polylines, numX, numBaseline))
                lines.addAll(shift(denM.polylines, denX, denBaseline))
                lines.add(Polyline(listOf(Point2D(ox + padX * 0.35f, axisY), Point2D(ox + barW - padX * 0.35f, axisY))))
                if (bold) {
                    lines.add(Polyline(listOf(Point2D(ox + padX * 0.35f, axisY + 0.14f), Point2D(ox + barW - padX * 0.35f, axisY + 0.14f))))
                }

                val asc = (numBaseline + numM.ascent) - by
                val desc = by - (denBaseline - denM.descent)
                MathBox(barW + h * 0.18f, max(asc, h), max(desc, h * 0.4f), lines)
            }

            is MathNode.Sqrt -> {
                val body = renderNode(node.body, 0f, 0f, h, bold)
                val hookW = h * 0.65f
                val padTop = h * 0.22f
                val topY = by + body.ascent + padTop
                val botY = by - body.descent * 0.7f
                val midY = by + body.ascent * 0.42f

                val lines = ArrayList<Polyline>()
                lines.add(
                    Polyline(
                        listOf(
                            Point2D(ox + h * 0.08f, midY),
                            Point2D(ox + hookW * 0.42f, botY),
                            Point2D(ox + hookW, topY),
                            Point2D(ox + hookW + body.width + h * 0.22f, topY)
                        )
                    )
                )
                lines.addAll(shift(body.polylines, ox + hookW + h * 0.1f, by))
                MathBox(hookW + body.width + h * 0.35f, body.ascent + padTop + h * 0.1f, body.descent, lines)
            }

            is MathNode.Script -> {
                val base = renderNode(node.base, ox, by, h, bold)
                val subH = (h * 0.62f).coerceAtLeast(1.5f)
                val lines = ArrayList<Polyline>()
                lines.addAll(base.polylines)
                var extraW = 0f
                var asc = base.ascent
                var desc = base.descent
                val sx = ox + base.width + h * 0.04f
                node.sub?.let { sub ->
                    val sb = renderNode(sub, sx, by - h * 0.26f, subH, bold)
                    lines.addAll(sb.polylines)
                    extraW = max(extraW, sb.width)
                    desc = max(desc, h * 0.26f + sb.descent)
                }
                node.sup?.let { sup ->
                    val sp = renderNode(sup, sx, by + h * 0.56f, subH, bold)
                    lines.addAll(sp.polylines)
                    extraW = max(extraW, sp.width)
                    asc = max(asc, h * 0.56f + sp.ascent)
                }
                MathBox(base.width + extraW + h * 0.08f, asc, desc, lines)
            }

            is MathNode.BigOp -> {
                val symH = h * 1.45f
                val (symLines, symW) = HersheyStrokeFont.renderString(
                    text = node.symbol,
                    startX = 0f,
                    baselineY = -h * 0.15f,
                    capHeightMm = symH,
                    doublePassBold = bold
                )
                val limH = (h * 0.55f).coerceAtLeast(1.4f)
                val lo = node.lower?.let { renderNode(it, 0f, 0f, limH, bold) }
                val hi = node.upper?.let { renderNode(it, 0f, 0f, limH, bold) }
                val colW = max(symW, max(lo?.width ?: 0f, hi?.width ?: 0f)) + h * 0.2f

                val lines = ArrayList<Polyline>()
                lines.addAll(shift(symLines, ox + (colW - symW) * 0.5f, by))
                var asc = symH * 0.9f
                var desc = h * 0.35f
                lo?.let {
                    val ly = by - h * 0.65f - it.ascent * 0.3f
                    lines.addAll(shift(it.polylines, ox + (colW - it.width) * 0.5f, ly))
                    desc = max(desc, by - (ly - it.descent))
                }
                hi?.let {
                    val hy = by + symH * 0.92f + it.descent + h * 0.15f
                    lines.addAll(shift(it.polylines, ox + (colW - it.width) * 0.5f, hy))
                    asc = max(asc, (hy + it.ascent) - by)
                }
                MathBox(colW + h * 0.18f, asc, desc, lines)
            }

            is MathNode.Delim -> {
                val body = renderNode(node.body, 0f, 0f, h, bold)
                val topY = by + body.ascent + h * 0.08f
                val botY = by - body.descent - h * 0.06f
                val lines = ArrayList<Polyline>()
                val dW = h * 0.42f
                drawDelim(node.left, ox, botY, topY, dW, lines)
                lines.addAll(shift(body.polylines, ox + dW + h * 0.06f, by))
                drawDelim(node.right, ox + dW + body.width + h * 0.12f, botY, topY, dW, lines)
                MathBox(dW * 2f + body.width + h * 0.18f, body.ascent + h * 0.1f, body.descent + h * 0.08f, lines)
            }

            is MathNode.Accent -> {
                val body = renderNode(node.body, ox, by, h, bold)
                val topY = by + body.ascent + h * 0.16f
                val lines = ArrayList<Polyline>(body.polylines)
                when (node.kind) {
                    "vec" -> {
                        lines.add(Polyline(listOf(Point2D(ox, topY), Point2D(ox + body.width, topY))))
                        lines.add(Polyline(listOf(
                            Point2D(ox + body.width - h * 0.22f, topY + h * 0.14f),
                            Point2D(ox + body.width, topY),
                            Point2D(ox + body.width - h * 0.22f, topY - h * 0.14f)
                        )))
                    }
                    "hat" -> {
                        lines.add(Polyline(listOf(
                            Point2D(ox + body.width * 0.1f, topY - h * 0.08f),
                            Point2D(ox + body.width * 0.5f, topY + h * 0.18f),
                            Point2D(ox + body.width * 0.9f, topY - h * 0.08f)
                        )))
                    }
                    else -> { // overline
                        lines.add(Polyline(listOf(Point2D(ox, topY), Point2D(ox + body.width, topY))))
                    }
                }
                MathBox(body.width, body.ascent + h * 0.36f, body.descent, lines)
            }

            is MathNode.Matrix -> {
                val colCount = node.rows.maxOfOrNull { it.size } ?: 0
                if (colCount == 0) return MathBox(0f, h, 0f, emptyList())
                val cellH = (h * 0.82f).coerceAtLeast(1.8f)
                val measured = node.rows.map { r -> r.map { renderNode(it, 0f, 0f, cellH, bold) } }
                val colW = FloatArray(colCount)
                val rowAsc = FloatArray(node.rows.size)
                val rowDesc = FloatArray(node.rows.size)
                for (ri in measured.indices) {
                    for (ci in measured[ri].indices) {
                        val b = measured[ri][ci]
                        if (b.width > colW[ci]) colW[ci] = b.width
                        if (b.ascent > rowAsc[ri]) rowAsc[ri] = b.ascent
                        if (b.descent > rowDesc[ri]) rowDesc[ri] = b.descent
                    }
                }
                val colGap = h * 0.65f
                val rowGap = h * 0.45f
                val innerW = colW.sum() + colGap * (colCount - 1).coerceAtLeast(0)
                val innerH = (0 until measured.size).sumOf { (rowAsc[it] + rowDesc[it]).toDouble() }.toFloat() +
                    rowGap * (measured.size - 1).coerceAtLeast(0)
                val topY = by + h * 0.4f + innerH * 0.5f
                val botY = topY - innerH
                val lines = ArrayList<Polyline>()
                val dW = if (node.style == "matrix") 0f else h * 0.46f
                val leftDelim = when (node.style) { "bmatrix" -> "["; "pmatrix" -> "("; else -> "" }
                val rightDelim = when (node.style) { "bmatrix" -> "]"; "pmatrix" -> ")"; else -> "" }
                if (leftDelim.isNotEmpty()) drawDelim(leftDelim, ox, botY, topY, dW, lines)

                var curY = topY
                for (ri in measured.indices) {
                    val baseY = curY - rowAsc[ri]
                    var curX = ox + dW + h * 0.12f
                    for (ci in 0 until colCount) {
                        if (ci < measured[ri].size) {
                            val b = measured[ri][ci]
                            lines.addAll(shift(b.polylines, curX + (colW[ci] - b.width) * 0.5f, baseY))
                        }
                        curX += colW[ci] + colGap
                    }
                    curY -= (rowAsc[ri] + rowDesc[ri] + rowGap)
                }

                if (rightDelim.isNotEmpty()) {
                    drawDelim(rightDelim, ox + dW + innerW + h * 0.24f, botY, topY, dW, lines)
                }
                val totalW = innerW + dW * 2f + h * 0.28f
                MathBox(totalW, topY - by + h * 0.08f, by - botY + h * 0.08f, lines)
            }
        }
    }

    private fun drawDelim(sym: String, x: Float, botY: Float, topY: Float, w: Float, out: MutableList<Polyline>) {
        val midY = (topY + botY) * 0.5f
        when (sym) {
            "(" -> out.add(Polyline(listOf(
                Point2D(x + w * 0.85f, topY),
                Point2D(x + w * 0.35f, (topY + midY) * 0.5f),
                Point2D(x + w * 0.2f, midY),
                Point2D(x + w * 0.35f, (botY + midY) * 0.5f),
                Point2D(x + w * 0.85f, botY)
            )))
            ")" -> out.add(Polyline(listOf(
                Point2D(x + w * 0.15f, topY),
                Point2D(x + w * 0.65f, (topY + midY) * 0.5f),
                Point2D(x + w * 0.8f, midY),
                Point2D(x + w * 0.65f, (botY + midY) * 0.5f),
                Point2D(x + w * 0.15f, botY)
            )))
            "[" -> out.add(Polyline(listOf(
                Point2D(x + w * 0.85f, topY),
                Point2D(x + w * 0.25f, topY),
                Point2D(x + w * 0.25f, botY),
                Point2D(x + w * 0.85f, botY)
            )))
            "]" -> out.add(Polyline(listOf(
                Point2D(x + w * 0.15f, topY),
                Point2D(x + w * 0.75f, topY),
                Point2D(x + w * 0.75f, botY),
                Point2D(x + w * 0.15f, botY)
            )))
            "|" -> out.add(Polyline(listOf(Point2D(x + w * 0.5f, topY), Point2D(x + w * 0.5f, botY))))
        }
    }

    private fun shift(lines: List<Polyline>, dx: Float, dy: Float): List<Polyline> =
        lines.map { line -> line.copy(points = line.points.map { Point2D(it.xMm + dx, it.yMm + dy) }) }

    private class Parser(private val src: String) {
        private var pos = 0

        private fun eof(): Boolean = pos >= src.length
        private fun peek(): Char = if (eof()) '\u0000' else src[pos]
        private fun skipSpaces() { while (!eof() && src[pos].isWhitespace()) pos++ }

        fun parseRow(stopTokens: Set<String>): MathNode {
            val items = ArrayList<MathNode>()
            while (!eof()) {
                skipSpaces()
                if (eof()) break
                if (stopTokens.any { src.startsWith(it, pos) }) break
                if (peek() == '}') break
                val base = parsePrimary() ?: break
                val wrapped = parseScripts(base)
                items.add(wrapped)
            }
            return when (items.size) {
                0 -> MathNode.Text("")
                1 -> items[0]
                else -> MathNode.Row(items)
            }
        }

        private fun parseGroup(): MathNode {
            skipSpaces()
            return if (!eof() && peek() == '{') {
                pos++
                val n = parseRow(emptySet())
                if (!eof() && peek() == '}') pos++
                n
            } else {
                parsePrimary() ?: MathNode.Text("")
            }
        }

        private fun parseScripts(base: MathNode): MathNode {
            var sub: MathNode? = null
            var sup: MathNode? = null
            while (!eof()) {
                skipSpaces()
                when (peek()) {
                    '_' -> { pos++; sub = parseGroup() }
                    '^' -> { pos++; sup = parseGroup() }
                    else -> break
                }
            }
            if (sub == null && sup == null) return base
            return if (base is MathNode.BigOp) base.copy(lower = sub, upper = sup)
            else MathNode.Script(base, sub, sup)
        }

        private fun readCommand(): String {
            pos++ // skip '\'
            if (eof()) return ""
            if (!src[pos].isLetter()) {
                return src[pos++].toString()
            }
            val start = pos
            while (!eof() && src[pos].isLetter()) pos++
            return src.substring(start, pos)
        }

        private fun parsePrimary(): MathNode? {
            skipSpaces()
            if (eof()) return null
            return when (val ch = peek()) {
                '{' -> {
                    pos++
                    val inner = parseRow(emptySet())
                    if (!eof() && peek() == '}') pos++
                    inner
                }
                '\\' -> {
                    val cmd = readCommand()
                    when (cmd) {
                        "frac" -> {
                            val num = parseGroup()
                            val den = parseGroup()
                            MathNode.Frac(num, den)
                        }
                        "sqrt" -> MathNode.Sqrt(parseGroup())
                        "text", "mathrm" -> MathNode.Text(readBracedRaw(), italic = false)
                        "vec", "hat", "overline" -> MathNode.Accent(cmd, parseGroup())
                        "sum" -> MathNode.BigOp("∑", null, null)
                        "int" -> MathNode.BigOp("∫", null, null)
                        "left" -> {
                            val lDelim = readDelim()
                            val inner = parseRow(setOf("\\right"))
                            val rDelim = if (src.startsWith("\\right", pos)) {
                                pos += 6
                                readDelim()
                            } else ""
                            MathNode.Delim(lDelim, inner, rDelim)
                        }
                        "begin" -> parseMatrixEnv()
                        else -> MathNode.Text(macros[cmd] ?: cmd, italic = false)
                    }
                }
                ')', ']', '(', '[', '|', '+', '-', '=', '/', ',', '.', ':', ';', '!', '?' -> {
                    pos++
                    val disp = if (ch == '-') "−" else ch.toString()
                    MathNode.Text(disp, italic = false)
                }
                else -> {
                    val start = pos
                    while (!eof()) {
                        val c = src[pos]
                        if (c.isLetterOrDigit()) pos++ else break
                    }
                    if (pos == start) { pos++; MathNode.Text(ch.toString()) }
                    else {
                        val tok = src.substring(start, pos)
                        MathNode.Text(tok, italic = tok.all { it.isLetter() } && tok.length <= 2)
                    }
                }
            }
        }

        private fun readBracedRaw(): String {
            skipSpaces()
            if (eof() || peek() != '{') return ""
            pos++
            val sb = StringBuilder()
            var depth = 1
            while (!eof() && depth > 0) {
                val c = src[pos++]
                if (c == '{') depth++
                else if (c == '}') depth--
                if (depth > 0) sb.append(c)
            }
            return sb.toString()
        }

        private fun readDelim(): String {
            skipSpaces()
            if (eof()) return ""
            return if (peek() == '\\') {
                val c = readCommand()
                if (c == "{" || c == "}" || c == "|") c else ""
            } else {
                val c = src[pos++]
                if (c == '.') "" else c.toString()
            }
        }

        private fun parseMatrixEnv(): MathNode {
            val envName = readBracedRaw().trim().ifEmpty { "matrix" }
            val endTag = "\\end{$envName}"
            val endIdx = src.indexOf(endTag, pos)
            val rawBody = if (endIdx >= 0) {
                val s = src.substring(pos, endIdx)
                pos = endIdx + endTag.length
                s
            } else {
                val s = src.substring(pos)
                pos = src.length
                s
            }
            val rows = rawBody.split("\\\\").mapNotNull { rowStr ->
                val trimmed = rowStr.trim()
                if (trimmed.isEmpty()) null
                else trimmed.split('&').map { cell -> parse(cell.trim()) }
            }
            return MathNode.Matrix(envName, rows)
        }
    }
}
