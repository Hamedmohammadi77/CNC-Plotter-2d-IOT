package com.plotter.app.ui.features.studio

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.plotter.app.ui.components.DebossedWell
import com.plotter.app.ui.components.DigitalTwinCanvas
import com.plotter.app.ui.components.GlassOutlinedButton
import com.plotter.app.ui.components.PanelCard
import com.plotter.app.ui.components.ToggleRow
import com.plotter.app.ui.components.ToolheadPos
import com.plotter.app.ui.theme.AtelierTheme
import com.plotter.engine.CircuitTemplates
import com.plotter.engine.DocBlock
import com.plotter.engine.DocCompileOptions
import com.plotter.engine.DocumentVectorEngine
import com.plotter.engine.InlineSpan
import com.plotter.engine.LatexMathEngine
import com.plotter.engine.SvgVectorParser
import com.plotter.engine.VectorDocument
import java.util.Locale

enum class DocViewMode(val label: String) {
    EDIT("Edit"),
    RICH("Rich Preview"),
    VECTOR("Vector Plot")
}

private val QuickSnippets: List<Pair<String, String>> = listOf(
    "# H1" to "\n# Heading\n",
    "$$" to "\n\$\$H(j\\omega) = \\frac{1}{1 + j\\omega RC}\$\$\n",
    "\\frac" to "\\frac{a}{b}",
    "\\sqrt" to "\\sqrt{x}",
    "\\Omega" to "\\Omega",
    "Table" to "\n| Col A | Col B |\n|---|---|\n| 1 | 2 |\n",
    "<svg> R" to "\n${CircuitTemplates.SVG_RESISTOR}\n",
    "<svg> C" to "\n${CircuitTemplates.SVG_CAPACITOR}\n",
    "<svg> L" to "\n${CircuitTemplates.SVG_INDUCTOR}\n",
    "<svg> OpAmp" to "\n${CircuitTemplates.SVG_OPAMP}\n",
    "<svg> GND" to "\n${CircuitTemplates.SVG_GND}\n",
    "<svg> D" to "\n${CircuitTemplates.SVG_DIODE}\n",
    "<svg> LED" to "\n${CircuitTemplates.SVG_LED}\n",
    "<svg> ZD" to "\n${CircuitTemplates.SVG_ZENER}\n",
    "<svg> BJT" to "\n${CircuitTemplates.SVG_BJT}\n",
    "<svg> MOS" to "\n${CircuitTemplates.SVG_MOSFET}\n",
    "<svg> DC" to "\n${CircuitTemplates.SVG_DC_SOURCE}\n",
    "<svg> AC" to "\n${CircuitTemplates.SVG_AC_SOURCE}\n",
    "<svg> SW" to "\n${CircuitTemplates.SVG_SWITCH}\n",
    "<svg> POT" to "\n${CircuitTemplates.SVG_POTENTIOMETER}\n"
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DocEditorPanel(
    docText: String,
    viewMode: DocViewMode,
    options: DocCompileOptions,
    pageIndex: Int,
    pageCount: Int,
    bedMaxXMm: Float,
    bedMaxYMm: Float,
    previewDocument: VectorDocument?,
    onTextChange: (String) -> Unit,
    onViewModeChange: (DocViewMode) -> Unit,
    onOptionsChange: (DocCompileOptions) -> Unit,
    onPageChange: (Int) -> Unit,
    onSelectTemplate: (CircuitTemplates.Template) -> Unit,
    modifier: Modifier = Modifier
) {
    val c = AtelierTheme.colors
    val parsedBlocks = remember(docText) { DocumentVectorEngine.parseToBlocks(docText) }

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Mode & Template Selector Card
        PanelCard(title = "Circuit Doc Studio") {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                for (mode in DocViewMode.entries) {
                    FilterChip(
                        selected = viewMode == mode,
                        onClick = { onViewModeChange(mode) },
                        label = { Text(mode.label) },
                        modifier = Modifier.testTag("doc_mode_${mode.name.lowercase()}")
                    )
                }
            }

            Text("Starter Templates", style = MaterialTheme.typography.labelSmall, color = c.inkSecondary)
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                for (tpl in CircuitTemplates.all) {
                    FilterChip(
                        selected = false,
                        onClick = { onSelectTemplate(tpl) },
                        label = { Text(tpl.shortLabel) },
                        modifier = Modifier.testTag("doc_template_${tpl.id}")
                    )
                }
            }

            // Multi-page switcher
            if (pageCount > 1) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    GlassOutlinedButton(
                        label = "Prev",
                        onClick = { onPageChange((pageIndex - 1).coerceAtLeast(0)) },
                        enabled = pageIndex > 0
                    )
                    Text(
                        "Page ${pageIndex + 1} / $pageCount",
                        style = MaterialTheme.typography.labelMedium.merge(AtelierTheme.monoTabular),
                        color = c.brass,
                        fontWeight = FontWeight.SemiBold
                    )
                    GlassOutlinedButton(
                        label = "Next",
                        onClick = { onPageChange((pageIndex + 1).coerceAtMost(pageCount - 1)) },
                        enabled = pageIndex < pageCount - 1
                    )
                }
            }

            when (viewMode) {
                DocViewMode.EDIT -> {
                    Text("Quick Insert", style = MaterialTheme.typography.labelSmall, color = c.inkSecondary)
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        for ((label, snippet) in QuickSnippets) {
                            FilterChip(
                                selected = false,
                                onClick = { onTextChange(docText + snippet) },
                                label = { Text(label, style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }

                    OutlinedTextField(
                        value = docText,
                        onValueChange = onTextChange,
                        textStyle = TextStyle(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp,
                            lineHeight = 17.sp,
                            color = c.inkPrimary
                        ),
                        label = { Text("Markdown / HTML / LaTeX / <svg>") },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = c.accentPrimary,
                            unfocusedBorderColor = c.glassBorderMid,
                            focusedContainerColor = c.wellFill,
                            unfocusedContainerColor = c.wellFill,
                            focusedTextColor = c.inkPrimary,
                            unfocusedTextColor = c.inkPrimary
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 240.dp, max = 380.dp)
                            .testTag("doc_source_editor")
                    )
                }

                DocViewMode.RICH -> {
                    DebossedWell(
                        fillColor = c.bedPaper,
                        contentPadding = PaddingValues(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        RichDocumentPreview(blocks = parsedBlocks)
                    }
                }

                DocViewMode.VECTOR -> {
                    DigitalTwinCanvas(
                        bedMaxXMm = bedMaxXMm,
                        bedMaxYMm = bedMaxYMm,
                        plannedDocument = previewDocument,
                        showPlannedOverlay = true,
                        showTravelLines = false,
                        toolheadProvider = { ToolheadPos(0f, 0f, 5f, false) },
                        inkStrokesProvider = { emptyList() },
                        plannedStrokeWidthPx = 2.0f
                    )
                    Text(
                        "Pinch to zoom / drag to pan · Double-tap to reset · Page ${pageIndex + 1}/$pageCount",
                        style = MaterialTheme.typography.labelSmall,
                        color = c.inkSecondary
                    )
                }
            }
        }

        // Plotter Typography Controls Card
        PanelCard(title = "0.7mm Nib Layout & Style") {
            val sliderColors = SliderDefaults.colors(
                thumbColor = c.accentPrimary,
                activeTrackColor = c.accentPrimary,
                inactiveTrackColor = c.wellFill
            )
            Text(
                String.format(Locale.US, "Font Height: %.1f mm", options.fontHeightMm),
                style = MaterialTheme.typography.labelSmall.merge(AtelierTheme.monoTabular),
                color = c.inkSecondary
            )
            Slider(
                value = options.fontHeightMm,
                onValueChange = { onOptionsChange(options.copy(fontHeightMm = it)) },
                valueRange = 2.0f..5.5f,
                colors = sliderColors
            )
            Text(
                String.format(Locale.US, "Line Spacing: %.2fx", options.lineSpacingFactor),
                style = MaterialTheme.typography.labelSmall.merge(AtelierTheme.monoTabular),
                color = c.inkSecondary
            )
            Slider(
                value = options.lineSpacingFactor,
                onValueChange = { onOptionsChange(options.copy(lineSpacingFactor = it)) },
                valueRange = 1.25f..2.4f,
                colors = sliderColors
            )
            Text(
                String.format(Locale.US, "Page Margin: %.1f mm", options.marginMm),
                style = MaterialTheme.typography.labelSmall.merge(AtelierTheme.monoTabular),
                color = c.inkSecondary
            )
            Slider(
                value = options.marginMm,
                onValueChange = { onOptionsChange(options.copy(marginMm = it)) },
                valueRange = 2.0f..14.0f,
                colors = sliderColors
            )
            Text(
                String.format(Locale.US, "Italic Slant: %.2f", options.italicSlant),
                style = MaterialTheme.typography.labelSmall.merge(AtelierTheme.monoTabular),
                color = c.inkSecondary
            )
            Slider(
                value = options.italicSlant,
                onValueChange = { onOptionsChange(options.copy(italicSlant = it)) },
                valueRange = 0.0f..0.32f,
                colors = sliderColors
            )
            ToggleRow(
                label = "Cursive Organic Wobble",
                checked = options.cursiveWobble,
                onCheckedChange = { onOptionsChange(options.copy(cursiveWobble = it)) }
            )
            ToggleRow(
                label = "Bold Double-Pass Stroke",
                checked = options.boldDoublePass,
                onCheckedChange = { onOptionsChange(options.copy(boldDoublePass = it)) }
            )
        }
    }
}

@Composable
private fun RichDocumentPreview(blocks: List<DocBlock>) {
    val c = AtelierTheme.colors
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        for (block in blocks) {
            when (block) {
                is DocBlock.Heading -> {
                    val sz = when (block.level) { 1 -> 20.sp; 2 -> 16.sp; else -> 14.sp }
                    Text(
                        text = buildInlineAnnotated(block.spans, c.inkPrimary, c.accentPrimary),
                        fontSize = sz,
                        fontWeight = FontWeight.Bold,
                        color = c.inkPrimary
                    )
                    if (block.level == 1) {
                        HorizontalDivider(color = c.brass.copy(alpha = 0.55f), thickness = 1.dp)
                    }
                }
                is DocBlock.Paragraph -> Text(
                    text = buildInlineAnnotated(block.spans, c.inkPrimary, c.accentPrimary),
                    style = MaterialTheme.typography.bodyMedium,
                    color = c.inkPrimary
                )
                is DocBlock.ListItem -> Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(block.marker, color = c.brass, fontWeight = FontWeight.Bold)
                    Text(
                        text = buildInlineAnnotated(block.spans, c.inkPrimary, c.accentPrimary),
                        style = MaterialTheme.typography.bodyMedium,
                        color = c.inkPrimary
                    )
                }
                is DocBlock.Blockquote -> Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(c.accentPrimary.copy(alpha = 0.08f))
                        .border(1.dp, c.accentPrimary.copy(alpha = 0.25f), RoundedCornerShape(8.dp))
                        .padding(10.dp)
                ) {
                    Text(
                        text = buildInlineAnnotated(block.spans, c.inkPrimary, c.accentPrimary),
                        style = MaterialTheme.typography.bodySmall,
                        fontStyle = FontStyle.Italic,
                        color = c.inkPrimary
                    )
                }
                is DocBlock.CodeBlock -> Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(c.wellFill)
                        .padding(10.dp)
                ) {
                    Text(
                        text = block.code,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        color = c.inkPrimary
                    )
                }
                is DocBlock.DisplayMath -> VectorMathBox(tex = block.tex)
                is DocBlock.SvgSchematic -> SvgPreviewCanvas(parsed = block.parsed)
                is DocBlock.Table -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, c.bedGrid, RoundedCornerShape(8.dp))
                            .clip(RoundedCornerShape(8.dp))
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(c.accentPrimary.copy(alpha = 0.14f))
                                .padding(horizontal = 8.dp, vertical = 6.dp)
                        ) {
                            for (h in block.headers) {
                                Text(
                                    text = LatexMathEngine.replaceMacrosForDisplay(h),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = c.inkPrimary,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                        for (row in block.rows) {
                            HorizontalDivider(color = c.bedGrid)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 8.dp, vertical = 5.dp)
                            ) {
                                for (cell in row) {
                                    Text(
                                        text = LatexMathEngine.replaceMacrosForDisplay(cell),
                                        style = MaterialTheme.typography.bodySmall.merge(AtelierTheme.monoTabular),
                                        color = c.inkPrimary,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                    }
                }
                DocBlock.HorizontalRule -> HorizontalDivider(color = c.bedGrid)
            }
        }
    }
}

private fun buildInlineAnnotated(
    spans: List<InlineSpan>,
    inkColor: androidx.compose.ui.graphics.Color,
    mathColor: androidx.compose.ui.graphics.Color
): AnnotatedString = buildAnnotatedString {
    for (s in spans) {
        when (s) {
            is InlineSpan.Plain -> {
                val style = SpanStyle(
                    fontWeight = if (s.bold) FontWeight.Bold else FontWeight.Normal,
                    fontStyle = if (s.italic) FontStyle.Italic else FontStyle.Normal,
                    fontFamily = if (s.code) FontFamily.Monospace else FontFamily.SansSerif,
                    color = inkColor
                )
                pushStyle(style)
                append(LatexMathEngine.replaceMacrosForDisplay(s.text))
                pop()
            }
            is InlineSpan.Math -> {
                pushStyle(
                    SpanStyle(
                        fontFamily = FontFamily.Serif,
                        fontStyle = FontStyle.Italic,
                        fontWeight = FontWeight.Medium,
                        color = mathColor
                    )
                )
                append(LatexMathEngine.replaceMacrosForDisplay(s.tex))
                pop()
            }
        }
    }
}

/** Renders offline LaTeX math AST directly on a Compose Canvas via Hershey + drawn math geometry. */
@Composable
private fun VectorMathBox(tex: String) {
    val c = AtelierTheme.colors
    val mathBox = remember(tex) { LatexMathEngine.layout(LatexMathEngine.parse(tex), capHeightMm = 5.2f) }
    val w = mathBox.width.coerceAtLeast(10f)
    val h = mathBox.totalHeight.coerceAtLeast(8f)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(c.accentPrimary.copy(alpha = 0.06f))
            .border(1.dp, c.accentPrimary.copy(alpha = 0.22f), RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height((h * 4.5f).coerceIn(34f, 92f).dp)
        ) {
            val pad = 8.dp.toPx()
            val scale = minOf(
                (size.width - pad * 2f) / w,
                (size.height - pad * 2f) / h
            ).coerceAtLeast(0.5f)
            val offX = (size.width - w * scale) * 0.5f
            val baseScreenY = (size.height - h * scale) * 0.5f + mathBox.ascent * scale
            val path = Path()
            for (pl in mathBox.polylines) {
                if (pl.points.size < 2) continue
                path.moveTo(offX + pl.points[0].xMm * scale, baseScreenY - pl.points[0].yMm * scale)
                for (i in 1 until pl.points.size) {
                    path.lineTo(offX + pl.points[i].xMm * scale, baseScreenY - pl.points[i].yMm * scale)
                }
            }
            drawPath(
                path = path,
                color = c.bedInk,
                style = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
        }
    }
}

/** Renders inline <svg> schematics directly on Compose Canvas using SvgVectorParser. */
@Composable
private fun SvgPreviewCanvas(parsed: SvgVectorParser.ParsedSvg) {
    val c = AtelierTheme.colors
    val ratio = (parsed.viewWidth / parsed.viewHeight.coerceAtLeast(1f)).coerceIn(1.2f, 4.2f)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(c.bedPaper)
            .border(1.dp, c.bedGrid, RoundedCornerShape(10.dp))
            .padding(6.dp)
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(ratio)
        ) {
            val pad = 6.dp.toPx()
            val scale = minOf(
                (size.width - pad * 2f) / parsed.viewWidth.coerceAtLeast(1f),
                (size.height - pad * 2f) / parsed.viewHeight.coerceAtLeast(1f)
            )
            val ox = (size.width - parsed.viewWidth * scale) * 0.5f
            val oy = (size.height - parsed.viewHeight * scale) * 0.5f
            val path = Path()
            for (pts in parsed.polylines) {
                if (pts.size < 2) continue
                path.moveTo(ox + pts[0].first * scale, oy + pts[0].second * scale)
                for (i in 1 until pts.size) {
                    path.lineTo(ox + pts[i].first * scale, oy + pts[i].second * scale)
                }
            }
            drawPath(
                path = path,
                color = c.bedInkHeavy,
                style = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
        }
    }
}
