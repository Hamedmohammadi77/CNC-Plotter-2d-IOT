package com.plotter.engine

import kotlin.math.max

// ── Structured Document AST (shared by Compose Rich Preview & Vector Compiler) ──

sealed interface InlineSpan {
    data class Plain(val text: String, val bold: Boolean = false, val italic: Boolean = false, val code: Boolean = false) : InlineSpan
    data class Math(val tex: String) : InlineSpan
}

sealed interface DocBlock {
    data class Heading(val level: Int, val spans: List<InlineSpan>) : DocBlock
    data class Paragraph(val spans: List<InlineSpan>) : DocBlock
    data class DisplayMath(val tex: String) : DocBlock
    data class ListItem(val marker: String, val spans: List<InlineSpan>) : DocBlock
    data class Blockquote(val spans: List<InlineSpan>) : DocBlock
    data class CodeBlock(val code: String) : DocBlock
    data class Table(val headers: List<String>, val rows: List<List<String>>) : DocBlock
    data class SvgSchematic(val rawSvg: String, val parsed: SvgVectorParser.ParsedSvg) : DocBlock
    data object HorizontalRule : DocBlock
}

data class DocCompileOptions(
    val fontHeightMm: Float = 3.2f, // Tuned for legible 0.7 mm gel pen nib
    val lineSpacingFactor: Float = 1.65f,
    val marginMm: Float = 5.0f,
    val italicSlant: Float = 0.0f,
    val cursiveWobble: Boolean = false,
    val boldDoublePass: Boolean = true
)

/**
 * Pure-Kotlin offline Markdown + safe HTML subset + inline <svg> + LaTeX math
 * parser, AST builder, and multi-page vector document compiler.
 */
object DocumentVectorEngine {

    fun parseToBlocks(source: String): List<DocBlock> {
        val normalized = preprocessSafeHtml(source)
        val lines = normalized.lines()
        val blocks = ArrayList<DocBlock>()
        var i = 0

        while (i < lines.size) {
            val raw = lines[i]
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) { i++; continue }

            // Inline <svg> ... </svg>
            if (trimmed.contains("<svg", ignoreCase = true)) {
                val sb = StringBuilder()
                while (i < lines.size) {
                    sb.appendLine(lines[i])
                    if (lines[i].contains("</svg>", ignoreCase = true)) {
                        i++
                        break
                    }
                    i++
                }
                val svgStr = sb.toString()
                val startIdx = svgStr.indexOf("<svg", ignoreCase = true)
                val endIdx = svgStr.indexOf("</svg>", ignoreCase = true)
                val slice = if (startIdx >= 0 && endIdx > startIdx) svgStr.substring(startIdx, endIdx + 6) else svgStr
                blocks.add(DocBlock.SvgSchematic(slice, SvgVectorParser.parse(slice)))
                continue
            }

            // Fenced code block
            if (trimmed.startsWith("```")) {
                val sb = StringBuilder()
                i++
                while (i < lines.size && !lines[i].trim().startsWith("```")) {
                    sb.appendLine(lines[i])
                    i++
                }
                if (i < lines.size) i++
                blocks.add(DocBlock.CodeBlock(sb.toString().trimEnd()))
                continue
            }

            // Display math $$ ... $$
            if (trimmed.startsWith("$$")) {
                if (trimmed.endsWith("$$") && trimmed.length >= 4) {
                    blocks.add(DocBlock.DisplayMath(trimmed.removePrefix("$$").removeSuffix("$$").trim()))
                    i++
                } else {
                    val sb = StringBuilder(trimmed.removePrefix("$$")).append('\n')
                    i++
                    while (i < lines.size) {
                        val ln = lines[i].trim()
                        if (ln.endsWith("$$")) {
                            sb.append(ln.removeSuffix("$$"))
                            i++
                            break
                        } else {
                            sb.append(ln).append(' ')
                            i++
                        }
                    }
                    blocks.add(DocBlock.DisplayMath(sb.toString().trim()))
                }
                continue
            }

            // Horizontal rule
            if (trimmed == "---" || trimmed == "***" || trimmed == "___") {
                blocks.add(DocBlock.HorizontalRule)
                i++
                continue
            }

            // Heading # / ## / ###
            if (trimmed.startsWith("#")) {
                val hashes = trimmed.takeWhile { it == '#' }.length.coerceIn(1, 3)
                val text = trimmed.drop(hashes).trim()
                blocks.add(DocBlock.Heading(hashes, parseInlineSpans(text)))
                i++
                continue
            }

            // Pipe table
            if (trimmed.startsWith("|") && i + 1 < lines.size && lines[i + 1].trim().contains("---")) {
                val headers = parseTableRow(trimmed)
                i += 2 // skip separator
                val rows = ArrayList<List<String>>()
                while (i < lines.size && lines[i].trim().startsWith("|")) {
                    rows.add(parseTableRow(lines[i].trim()))
                    i++
                }
                blocks.add(DocBlock.Table(headers, rows))
                continue
            }

            // Blockquote
            if (trimmed.startsWith(">")) {
                blocks.add(DocBlock.Blockquote(parseInlineSpans(trimmed.removePrefix(">").trim())))
                i++
                continue
            }

            // Bullet list
            if (trimmed.startsWith("- ") || trimmed.startsWith("* ")) {
                blocks.add(DocBlock.ListItem("•", parseInlineSpans(trimmed.drop(2).trim())))
                i++
                continue
            }

            // Numbered list
            val numMatch = Regex("^(\\d+\\.)\\s+(.*)$").matchEntire(trimmed)
            if (numMatch != null) {
                blocks.add(DocBlock.ListItem(numMatch.groupValues[1], parseInlineSpans(numMatch.groupValues[2])))
                i++
                continue
            }

            // Paragraph
            blocks.add(DocBlock.Paragraph(parseInlineSpans(trimmed)))
            i++
        }
        return blocks
    }

    /** Converts safe HTML subset tags into equivalent Markdown/line tokens while preserving <svg>...</svg> verbatim. */
    private fun preprocessSafeHtml(input: String): String {
        val svgSegments = ArrayList<String>()
        val svgRx = Regex("<svg[\\s\\S]*?</svg>", RegexOption.IGNORE_CASE)
        var s = svgRx.replace(input) { m ->
            val idx = svgSegments.size
            svgSegments.add(m.value)
            "\n@@SVG_BLOCK_${idx}@@\n"
        }

        s = s
            .replace(Regex("<br\\s*/?>", RegexOption.IGNORE_CASE), "\n")
            .replace(Regex("<h1[^>]*>([\\s\\S]*?)</h1>", RegexOption.IGNORE_CASE)) { "\n# ${it.groupValues[1].trim()}\n" }
            .replace(Regex("<h2[^>]*>([\\s\\S]*?)</h2>", RegexOption.IGNORE_CASE)) { "\n## ${it.groupValues[1].trim()}\n" }
            .replace(Regex("<h3[^>]*>([\\s\\S]*?)</h3>", RegexOption.IGNORE_CASE)) { "\n### ${it.groupValues[1].trim()}\n" }
            .replace(Regex("<(b|strong)>([\\s\\S]*?)</\\1>", RegexOption.IGNORE_CASE)) { "**${it.groupValues[2]}**" }
            .replace(Regex("<(i|em)>([\\s\\S]*?)</\\1>", RegexOption.IGNORE_CASE)) { "*${it.groupValues[2]}*" }
            .replace(Regex("<code>([\\s\\S]*?)</code>", RegexOption.IGNORE_CASE)) { "`${it.groupValues[1]}`" }
            .replace(Regex("<li[^>]*>([\\s\\S]*?)</li>", RegexOption.IGNORE_CASE)) { "\n- ${it.groupValues[1].trim()}\n" }
            .replace(Regex("</?(ul|ol|div|p|tbody|thead)>", RegexOption.IGNORE_CASE), "\n")

        // HTML <table> conversion to pipe table
        val tableRx = Regex("<table[^>]*>([\\s\\S]*?)</table>", RegexOption.IGNORE_CASE)
        s = tableRx.replace(s) { tm ->
            val rowRx = Regex("<tr[^>]*>([\\s\\S]*?)</tr>", RegexOption.IGNORE_CASE)
            val cellRx = Regex("<(th|td)[^>]*>([\\s\\S]*?)</\\1>", RegexOption.IGNORE_CASE)
            val rows = rowRx.findAll(tm.groupValues[1]).map { rm ->
                cellRx.findAll(rm.groupValues[1]).map { it.groupValues[2].trim() }.toList()
            }.filter { it.isNotEmpty() }.toList()
            if (rows.isEmpty()) ""
            else buildString {
                appendLine()
                appendLine("| " + rows[0].joinToString(" | ") + " |")
                appendLine("| " + rows[0].joinToString(" | ") { "---" } + " |")
                for (r in 1 until rows.size) {
                    appendLine("| " + rows[r].joinToString(" | ") + " |")
                }
            }
        }

        // Restore verbatim <svg> blocks
        for (idx in svgSegments.indices) {
            s = s.replace("@@SVG_BLOCK_${idx}@@", svgSegments[idx])
        }
        return s
    }

    private fun parseTableRow(line: String): List<String> =
        line.trim().removePrefix("|").removeSuffix("|").split('|').map { it.trim() }

    fun parseInlineSpans(text: String): List<InlineSpan> {
        val spans = ArrayList<InlineSpan>()
        val buf = StringBuilder()
        var i = 0

        fun flushPlain() {
            if (buf.isNotEmpty()) {
                spans.add(InlineSpan.Plain(buf.toString()))
                buf.setLength(0)
            }
        }

        while (i < text.length) {
            val ch = text[i]
            when {
                // Inline math $...$
                ch == '$' && (i + 1 < text.length && text[i + 1] != '$') -> {
                    val end = text.indexOf('$', i + 1)
                    if (end > i + 1) {
                        flushPlain()
                        spans.add(InlineSpan.Math(text.substring(i + 1, end).trim()))
                        i = end + 1
                    } else {
                        buf.append(ch); i++
                    }
                }
                // Bold **...**
                text.startsWith("**", i) -> {
                    val end = text.indexOf("**", i + 2)
                    if (end > i + 2) {
                        flushPlain()
                        spans.add(InlineSpan.Plain(text.substring(i + 2, end), bold = true))
                        i = end + 2
                    } else {
                        buf.append(ch); i++
                    }
                }
                // Inline code `...`
                ch == '`' -> {
                    val end = text.indexOf('`', i + 1)
                    if (end > i + 1) {
                        flushPlain()
                        spans.add(InlineSpan.Plain(text.substring(i + 1, end), code = true))
                        i = end + 1
                    } else {
                        buf.append(ch); i++
                    }
                }
                // Italic *...*
                ch == '*' -> {
                    val end = text.indexOf('*', i + 1)
                    if (end > i + 1) {
                        flushPlain()
                        spans.add(InlineSpan.Plain(text.substring(i + 1, end), italic = true))
                        i = end + 1
                    } else {
                        buf.append(ch); i++
                    }
                }
                else -> { buf.append(ch); i++ }
            }
        }
        flushPlain()
        return spans
    }

    /**
     * Compiles editable Markdown/HTML/LaTeX/SVG text into paginated VectorDocuments
     * ready for plotting on the target BedBounds.
     */
    fun compileToPages(
        source: String,
        bed: BedBounds,
        options: DocCompileOptions = DocCompileOptions()
    ): List<VectorDocument> {
        val blocks = parseToBlocks(source)
        val margin = options.marginMm.coerceIn(1f, minOf(bed.maxXMm, bed.maxYMm) * 0.25f)
        val usableW = (bed.maxXMm - margin * 2f).coerceAtLeast(10f)
        val topY = bed.maxYMm - margin
        val bottomY = margin
        val baseH = options.fontHeightMm.coerceIn(1.8f, 8.0f)

        val pages = ArrayList<MutableList<Polyline>>()
        var curPage = ArrayList<Polyline>()
        pages.add(curPage)
        var cursorY = topY

        fun newPageIfNeeded(neededHeight: Float) {
            if (cursorY - neededHeight < bottomY && curPage.isNotEmpty()) {
                curPage = ArrayList()
                pages.add(curPage)
                cursorY = topY
            }
        }

        fun emitWrappedSpans(
            spans: List<InlineSpan>,
            startX: Float,
            maxW: Float,
            capH: Float,
            forceBold: Boolean = false
        ) {
            val lineStep = capH * options.lineSpacingFactor
            var x = startX
            newPageIfNeeded(capH * 1.2f)
            var baselineY = cursorY - capH
            var charIdx = 0

            fun advanceLine() {
                cursorY -= lineStep
                newPageIfNeeded(capH * 1.2f)
                baselineY = cursorY - capH
                x = startX
            }

            for (span in spans) {
                when (span) {
                    is InlineSpan.Plain -> {
                        val isBold = forceBold || span.bold
                        val slant = if (span.italic) 0.17f else options.italicSlant
                        val words = span.text.split(Regex("(?<=\\s)|(?=\\s)"))
                        for (tok in words) {
                            if (tok.isEmpty()) continue
                            val clean = LatexMathEngine.replaceMacrosForDisplay(tok)
                            val w = HersheyStrokeFont.measureWidth(clean, capH)
                            if (x > startX && x + w > startX + maxW && clean.isNotBlank()) {
                                advanceLine()
                            }
                            if (clean.isBlank() && x == startX) continue
                            val (lines, adv) = HersheyStrokeFont.renderString(
                                text = clean,
                                startX = x,
                                baselineY = baselineY,
                                capHeightMm = capH,
                                italicSlant = slant,
                                cursiveWobble = options.cursiveWobble,
                                doublePassBold = isBold && options.boldDoublePass,
                                startIndex = charIdx
                            )
                            curPage.addAll(lines)
                            x += adv
                            charIdx += clean.length
                        }
                    }
                    is InlineSpan.Math -> {
                        val mathBox = LatexMathEngine.render(span.tex, 0f, 0f, capH * 0.96f, doublePassBold = forceBold && options.boldDoublePass)
                        if (x > startX && x + mathBox.width > startX + maxW) {
                            advanceLine()
                        }
                        val shiftY = baselineY
                        for (pl in mathBox.polylines) {
                            curPage.add(pl.copy(points = pl.points.map { Point2D(it.xMm + x, it.yMm + shiftY) }))
                        }
                        x += mathBox.width + capH * 0.25f
                    }
                }
            }
            cursorY -= lineStep
        }

        for (block in blocks) {
            when (block) {
                is DocBlock.Heading -> {
                    val scale = when (block.level) { 1 -> 1.45f; 2 -> 1.24f; else -> 1.08f }
                    val hh = (baseH * scale).coerceAtMost(7.5f)
                    if (curPage.isNotEmpty()) cursorY -= baseH * 0.35f
                    newPageIfNeeded(hh * 1.4f)
                    emitWrappedSpans(block.spans, margin, usableW, hh, forceBold = true)
                    if (block.level == 1) {
                        val ruleY = cursorY + hh * 0.22f
                        curPage.add(Polyline(listOf(Point2D(margin, ruleY), Point2D(margin + usableW, ruleY))))
                        cursorY -= baseH * 0.35f
                    }
                }
                is DocBlock.Paragraph -> {
                    emitWrappedSpans(block.spans, margin, usableW, baseH)
                    cursorY -= baseH * 0.25f
                }
                is DocBlock.ListItem -> {
                    val markerW = HersheyStrokeFont.measureWidth(block.marker + " ", baseH)
                    newPageIfNeeded(baseH * 1.3f)
                    val (mLines, _) = HersheyStrokeFont.renderString(block.marker, margin + 0.5f, cursorY - baseH, baseH)
                    curPage.addAll(mLines)
                    emitWrappedSpans(block.spans, margin + markerW + 1.0f, usableW - markerW - 1.0f, baseH)
                }
                is DocBlock.Blockquote -> {
                    val startTop = cursorY
                    emitWrappedSpans(block.spans, margin + 3.2f, usableW - 3.2f, baseH * 0.96f)
                    curPage.add(Polyline(listOf(Point2D(margin + 1.0f, startTop - 0.5f), Point2D(margin + 1.0f, cursorY + baseH * 0.4f))))
                }
                is DocBlock.CodeBlock -> {
                    val ch = (baseH * 0.85f).coerceAtLeast(1.9f)
                    for (ln in block.code.lines()) {
                        newPageIfNeeded(ch * 1.5f)
                        val (lines, _) = HersheyStrokeFont.renderString(ln, margin + 2f, cursorY - ch, ch)
                        curPage.addAll(lines)
                        cursorY -= ch * options.lineSpacingFactor
                    }
                    cursorY -= baseH * 0.3f
                }
                is DocBlock.DisplayMath -> {
                    val mh = (baseH * 1.06f).coerceAtLeast(2.4f)
                    val box = LatexMathEngine.layout(LatexMathEngine.parse(block.tex), mh, doublePassBold = options.boldDoublePass)
                    val needed = box.totalHeight + baseH * 0.7f
                    newPageIfNeeded(needed)
                    val baseLineY = cursorY - box.ascent - baseH * 0.2f
                    val drawX = margin + ((usableW - box.width) * 0.5f).coerceAtLeast(0f)
                    for (pl in box.polylines) {
                        curPage.add(pl.copy(points = pl.points.map { Point2D(it.xMm + drawX, it.yMm + baseLineY) }))
                    }
                    cursorY -= needed
                }
                is DocBlock.SvgSchematic -> {
                    val maxH = (bed.maxYMm - margin * 2f) * 0.46f
                    val estH = minOf(maxH, usableW * (block.parsed.viewHeight / block.parsed.viewWidth.coerceAtLeast(1f)))
                    newPageIfNeeded(estH + 2f)
                    val (lines, usedH) = SvgVectorParser.placeToBed(
                        parsed = block.parsed,
                        leftMm = margin,
                        topMm = cursorY,
                        targetWidthMm = usableW,
                        maxHeightMm = maxH
                    )
                    curPage.addAll(lines)
                    cursorY -= (usedH + baseH * 0.8f)
                }
                is DocBlock.Table -> {
                    val cols = max(block.headers.size, block.rows.maxOfOrNull { it.size } ?: 0)
                    if (cols == 0) continue
                    val cellH = (baseH * 0.84f).coerceAtLeast(1.9f)
                    val colW = usableW / cols
                    val innerColW = (colW - 2.4f).coerceAtLeast(3f)
                    val allRows = listOf(block.headers) + block.rows
                    val mathRegex = Regex("\\\\(frac|sqrt|sum|int|vec|hat|overline)\\b")
                    fun wrapCellText(rawText: String): List<String> {
                        val cleaned = LatexMathEngine.replaceMacrosForDisplay(rawText)
                        val outLines = ArrayList<String>()
                        var cur = ""
                        for (word in cleaned.split(Regex("\\s+")).filter { it.isNotEmpty() }) {
                            if (HersheyStrokeFont.measureWidth(word, cellH) > innerColW) {
                                if (cur.isNotEmpty()) { outLines.add(cur); cur = "" }
                                val chunk = StringBuilder()
                                for (ch in word) {
                                    val next = chunk.toString() + ch
                                    if (chunk.isNotEmpty() && HersheyStrokeFont.measureWidth(next, cellH) > innerColW) {
                                        outLines.add(chunk.toString()); chunk.setLength(0)
                                    }
                                    chunk.append(ch)
                                }
                                if (chunk.isNotEmpty()) cur = chunk.toString()
                            } else {
                                val cand = if (cur.isEmpty()) word else "$cur $word"
                                if (cur.isNotEmpty() && HersheyStrokeFont.measureWidth(cand, cellH) > innerColW) {
                                    outLines.add(cur); cur = word
                                } else cur = cand
                            }
                        }
                        if (cur.isNotEmpty()) outLines.add(cur)
                        return if (outLines.isEmpty()) listOf("") else outLines
                    }
                    val renderedCells = allRows.mapIndexed { ri, row ->
                        val bold = ri == 0 && options.boldDoublePass
                        (0 until cols).map { ci ->
                            val raw = row.getOrElse(ci) { "" }.trim()
                            val hasStructuredMath = raw.contains('$') || mathRegex.containsMatchIn(raw)
                            if (hasStructuredMath) {
                                val expr = raw.trim('$').trim()
                                val box = LatexMathEngine.layout(LatexMathEngine.parse(expr), cellH * 0.92f, doublePassBold = bold)
                                Triple(box, emptyList<String>(), max(cellH * 1.45f, box.totalHeight) + cellH * 0.7f)
                            } else {
                                val wrapped = wrapCellText(raw)
                                Triple(null, wrapped, (wrapped.size * (cellH * 1.45f)) + cellH * 0.6f)
                            }
                        }
                    }
                    val lineStep = cellH * 1.45f
                    val rowHeights = renderedCells.map { colsCells -> colsCells.maxOf { it.third } }
                    newPageIfNeeded(rowHeights.getOrElse(0) { baseH } + rowHeights.getOrElse(1) { 0f })
                    var ty = cursorY
                    var segmentTop = ty
                    for (ri in renderedCells.indices) {
                        val rh = rowHeights[ri]
                        if (ri > 0 && ty - rh < bottomY && curPage.isNotEmpty()) {
                            curPage.add(Polyline(listOf(Point2D(margin, ty), Point2D(margin + usableW, ty))))
                            for (ci in 0..cols) {
                                val vx = margin + ci * colW
                                curPage.add(Polyline(listOf(Point2D(vx, segmentTop), Point2D(vx, ty))))
                            }
                            curPage = ArrayList()
                            pages.add(curPage)
                            cursorY = topY
                            ty = cursorY
                            segmentTop = ty
                        }
                        curPage.add(Polyline(listOf(Point2D(margin, ty), Point2D(margin + usableW, ty))))
                        for (ci in 0 until cols) {
                            val (mathBox, cellLines, _) = renderedCells[ri][ci]
                            val cellLeft = margin + ci * colW + 1.2f
                            if (mathBox != null) {
                                val scale = (innerColW / mathBox.width.coerceAtLeast(0.1f)).coerceAtMost(1f)
                                val baseY = ty - cellH * 0.35f - mathBox.ascent * scale
                                for (pl in mathBox.polylines) {
                                    curPage.add(pl.copy(points = pl.points.map { Point2D(cellLeft + it.xMm * scale, baseY + it.yMm * scale) }))
                                }
                            } else {
                                for (li in cellLines.indices) {
                                    val baseLineY = ty - cellH * 0.3f - (li + 1) * lineStep + cellH * 0.35f
                                    curPage.addAll(HersheyStrokeFont.renderString(cellLines[li], cellLeft, baseLineY, cellH, doublePassBold = (ri == 0 && options.boldDoublePass)).first)
                                }
                            }
                        }
                        ty -= rh
                    }
                    curPage.add(Polyline(listOf(Point2D(margin, ty), Point2D(margin + usableW, ty))))
                    for (ci in 0..cols) {
                        val vx = margin + ci * colW
                        curPage.add(Polyline(listOf(Point2D(vx, segmentTop), Point2D(vx, ty))))
                    }
                    cursorY = ty - baseH * 0.7f
                }
                DocBlock.HorizontalRule -> {
                    newPageIfNeeded(baseH)
                    val ry = cursorY - baseH * 0.35f
                    curPage.add(Polyline(listOf(Point2D(margin, ry), Point2D(margin + usableW, ry))))
                    cursorY -= baseH * 0.9f
                }
            }
        }

        return pages.mapIndexed { idx, lines ->
            VectorDocument(
                name = if (pages.size == 1) "circuit_doc" else "circuit_doc_p${idx + 1}",
                polylines = lines.map { pl ->
                    pl.copy(points = pl.points.map { pt ->
                        Point2D(pt.xMm.coerceIn(0f, bed.maxXMm), pt.yMm.coerceIn(0f, bed.maxYMm))
                    })
                },
                bed = bed
            )
        }
    }
}

/** Convenience plugin wrapper registering DocumentVectorEngine in DiagnosticPatternRegistry. */
object CircuitDocumentPlugin : VectorGeneratorPlugin {
    override val id: String = "text_circuit_doc"
    override val displayName: String = "Circuit Doc"
    override val description: String = "Markdown + HTML + LaTeX + inline SVG schematic plotter compiler."
    override val category: PluginCategory = PluginCategory.TEXT
    override val parameters: List<ParamSpec> = emptyList()

    override fun generate(bed: BedBounds, params: ParamValues): VectorDocument =
        DocumentVectorEngine.compileToPages(CircuitTemplates.rcLowPass.content, bed).first()
}
