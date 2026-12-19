package com.plotter.app.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.plotter.app.ui.navigation.BottomBarTabs
import com.plotter.app.ui.navigation.NavEntry
import com.plotter.app.ui.theme.AtelierTheme
import com.plotter.app.ui.theme.LocalBackdropHaze
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect
import kotlin.random.Random

@Composable
fun AtelierBackdrop(modifier: Modifier = Modifier) {
    val c = AtelierTheme.colors
    val grain = remember(c.isDark) { buildPaperGrainBitmap(c.isDark) }

    Box(
        modifier = modifier
            .fillMaxSize()
            .drawWithCache {
                val w = size.width
                val h = size.height
                val orb1 = Brush.radialGradient(
                    colors = listOf(c.glowPrimary, Color.Transparent),
                    center = Offset(w * 0.15f, h * 0.18f),
                    radius = maxOf(w, h) * 0.62f
                )
                val orb2 = Brush.radialGradient(
                    colors = listOf(c.glowSecondary, Color.Transparent),
                    center = Offset(w * 0.88f, h * 0.42f),
                    radius = maxOf(w, h) * 0.58f
                )
                val orb3 = Brush.radialGradient(
                    colors = listOf(c.glowTertiary, Color.Transparent),
                    center = Offset(w * 0.28f, h * 0.84f),
                    radius = maxOf(w, h) * 0.56f
                )
                val ribbonBrush = Brush.linearGradient(
                    colors = listOf(
                        Color.Transparent,
                        c.glowSecondary.copy(alpha = c.glowSecondary.alpha * 0.65f),
                        c.glowPrimary.copy(alpha = c.glowPrimary.alpha * 0.5f),
                        Color.Transparent
                    ),
                    start = Offset(0f, h * 0.72f),
                    end = Offset(w, h * 0.22f)
                )
                onDrawBehind {
                    drawRect(color = c.backdropBase)
                    drawRect(brush = orb1)
                    drawRect(brush = orb2)
                    drawRect(brush = orb3)
                    drawRect(brush = ribbonBrush)
                    val tile = grain.width
                    var y = 0
                    while (y < h.toInt()) {
                        var x = 0
                        while (x < w.toInt()) {
                            drawImage(
                                image = grain,
                                dstOffset = IntOffset(x, y),
                                dstSize = IntSize(tile, tile)
                            )
                            x += tile
                        }
                        y += tile
                    }
                }
            }
    )
}

private fun buildPaperGrainBitmap(isDark: Boolean): ImageBitmap {
    val size = 96
    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val rng = Random(42)
    val pixels = IntArray(size * size)
    val baseAlpha = if (isDark) 7 else 9
    for (i in pixels.indices) {
        val bright = rng.nextBoolean()
        val a = rng.nextInt(baseAlpha)
        pixels[i] = if (bright) {
            (a shl 24) or 0x00FFFFFF
        } else {
            (a shl 24) or 0x002B211A
        }
    }
    bmp.setPixels(pixels, 0, size, 0, 0, size, size)
    return bmp.asImageBitmap()
}

@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 20.dp,
    contentPadding: PaddingValues = PaddingValues(15.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    val c = AtelierTheme.colors
    val hazeState = LocalBackdropHaze.current
    val shape = RoundedCornerShape(cornerRadius)
    val blurModifier = if (hazeState != null) {
        Modifier.hazeEffect(state = hazeState) {
            backgroundColor = c.backdropBase
            blurRadius = if (c.isDark) 16.dp else 12.dp
            noiseFactor = 0f
            tints = listOf(HazeTint(c.glassTint))
            fallbackTint = HazeTint(c.glassFallback)
        }
    } else {
        Modifier.background(c.glassFallback, shape)
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .shadow(
                elevation = if (c.isDark) 12.dp else 6.dp,
                shape = shape,
                ambientColor = if (c.isDark) Color.Black else Color(0x332B211A),
                spotColor = if (c.isDark) Color(0x88000000) else Color(0x282B211A)
            )
            .clip(shape)
            .then(blurModifier)
            .drawWithCache {
                val sheen = Brush.linearGradient(
                    colors = listOf(c.glassSheen, Color.Transparent, Color.Transparent),
                    start = Offset.Zero,
                    end = Offset(size.width * 0.8f, size.height * 0.7f)
                )
                val rim = Brush.linearGradient(
                    colors = listOf(c.glassBorderTopLeft, c.glassBorderMid, c.glassBorderBottomRight),
                    start = Offset.Zero,
                    end = Offset(size.width, size.height)
                )
                val cr = CornerRadius(cornerRadius.toPx(), cornerRadius.toPx())
                val stroke = Stroke(width = 1.dp.toPx())
                onDrawBehind {
                    drawRoundRect(color = c.glassFill, cornerRadius = cr)
                    drawRoundRect(brush = sheen, cornerRadius = cr)
                    drawRoundRect(brush = rim, cornerRadius = cr, style = stroke)
                }
            }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(contentPadding),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            content = content
        )
    }
}

@Composable
fun DebossedWell(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 14.dp,
    fillColor: Color = AtelierTheme.colors.wellFill,
    contentPadding: PaddingValues = PaddingValues(12.dp),
    content: @Composable () -> Unit
) {
    val c = AtelierTheme.colors
    val shape = RoundedCornerShape(cornerRadius)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(fillColor, shape)
            .drawWithContent {
                drawContent()
                val cr = CornerRadius(cornerRadius.toPx(), cornerRadius.toPx())
                val topShadow = Brush.verticalGradient(
                    colors = listOf(c.wellInnerShadow, Color.Transparent),
                    startY = 0f,
                    endY = 10.dp.toPx()
                )
                val leftShadow = Brush.horizontalGradient(
                    colors = listOf(c.wellInnerShadow.copy(alpha = c.wellInnerShadow.alpha * 0.7f), Color.Transparent),
                    startX = 0f,
                    endX = 8.dp.toPx()
                )
                val rim = Brush.linearGradient(
                    colors = listOf(c.wellInnerShadow, c.wellInnerHighlight),
                    start = Offset.Zero,
                    end = Offset(size.width, size.height)
                )
                drawRoundRect(brush = topShadow, cornerRadius = cr)
                drawRoundRect(brush = leftShadow, cornerRadius = cr)
                drawRoundRect(brush = rim, cornerRadius = cr, style = Stroke(1.dp.toPx()))
            }
            .padding(contentPadding)
    ) {
        content()
    }
}

@Composable
fun StaggeredMenuIcon(
    tint: Color = AtelierTheme.colors.brass,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier.size(24.dp)) {
        val strokePx = 2.6.dp.toPx()
        val left = 2.dp.toPx()
        val usable = size.width - left * 2f
        val y1 = size.height * 0.25f
        val y2 = size.height * 0.50f
        val y3 = size.height * 0.75f
        drawLine(tint, Offset(left, y1), Offset(left + usable, y1), strokePx, StrokeCap.Round)
        drawLine(tint, Offset(left, y2), Offset(left + usable * 0.68f, y2), strokePx, StrokeCap.Round)
        drawLine(tint, Offset(left, y3), Offset(left + usable * 0.42f, y3), strokePx, StrokeCap.Round)
    }
}

@Composable
fun StopPillButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val c = AtelierTheme.colors
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = c.stopRed,
        contentColor = c.onStopRed,
        shadowElevation = 2.dp,
        modifier = modifier
            .height(34.dp)
            .clip(RoundedCornerShape(999.dp))
            .clickable(onClick = onClick)
            .semantics { contentDescription = "Emergency Stop" }
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(horizontal = 12.dp)
        ) {
            Text(
                text = "STOP",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
fun BrassPrimaryButton(
    label: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    modifier: Modifier = Modifier
) {
    val c = AtelierTheme.colors
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(12.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = c.accentPrimary,
            contentColor = c.onAccentPrimary,
            disabledContainerColor = c.wellFill,
            disabledContentColor = c.inkSecondary.copy(alpha = 0.55f)
        ),
        modifier = modifier.height(44.dp)
    ) {
        Text(label, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun GlassOutlinedButton(
    label: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    modifier: Modifier = Modifier
) {
    val c = AtelierTheme.colors
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(
            1.dp,
            if (enabled) c.glassBorderMid else c.bedGrid
        ),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = if (c.isDark) Color(0x3314191F) else Color(0x66FAF8F5),
            contentColor = c.inkPrimary,
            disabledContentColor = c.inkSecondary.copy(alpha = 0.45f)
        ),
        modifier = modifier.height(44.dp)
    ) {
        Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1)
    }
}

private fun buildCradledDockPath(
    size: Size,
    density: Density,
    barTopDp: Dp = 24.dp,
    cornerRadiusDp: Dp = 22.dp,
    archRadiusDp: Dp = 35.dp,
    archCenterYDp: Dp = 39.dp
): Path = with(density) {
    val w = size.width
    val h = size.height
    val cx = w / 2f
    val barTop = barTopDp.toPx()
    val r = cornerRadiusDp.toPx().coerceAtMost((h - barTop) / 2f)
    val archR = archRadiusDp.toPx()
    val cy = archCenterYDp.toPx()

    val lx = cx - 0.848f * archR
    val ly = cy - 0.530f * archR
    val rx = cx + 0.848f * archR
    val flareStart = cx - 1.48f * archR
    val flareEnd = cx + 1.48f * archR

    Path().apply {
        moveTo(r, barTop)
        lineTo(flareStart.coerceAtLeast(r), barTop)
        cubicTo(
            cx - 1.15f * archR, barTop,
            lx - 0.24f * archR, barTop,
            lx, ly
        )
        arcTo(
            rect = Rect(cx - archR, cy - archR, cx + archR, cy + archR),
            startAngleDegrees = 212f,
            sweepAngleDegrees = 116f,
            forceMoveTo = false
        )
        cubicTo(
            rx + 0.24f * archR, barTop,
            cx + 1.15f * archR, barTop,
            flareEnd.coerceAtMost(w - r), barTop
        )
        lineTo(w - r, barTop)
        arcTo(Rect(w - 2f * r, barTop, w, barTop + 2f * r), 270f, 90f, false)
        lineTo(w, h - r)
        arcTo(Rect(w - 2f * r, h - 2f * r, w, h), 0f, 90f, false)
        lineTo(r, h)
        arcTo(Rect(0f, h - 2f * r, 2f * r, h), 90f, 90f, false)
        lineTo(0f, barTop + r)
        arcTo(Rect(0f, barTop, 2f * r, barTop + 2f * r), 180f, 90f, false)
        close()
    }
}

private class CradledGlassDockShape : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
        Outline.Generic(buildCradledDockPath(size, density))
}

@Composable
fun CradledGlassDock(
    isConnected: Boolean,
    isStreaming: Boolean,
    currentMatches: (NavEntry) -> Boolean,
    onSelect: (NavEntry) -> Unit,
    modifier: Modifier = Modifier
) {
    val c = AtelierTheme.colors
    val hazeState = LocalBackdropHaze.current
    val shape = remember { CradledGlassDockShape() }
    val blurModifier = if (hazeState != null) {
        Modifier.hazeEffect(state = hazeState) {
            backgroundColor = c.backdropBase
            blurRadius = if (c.isDark) 18.dp else 14.dp
            noiseFactor = 0f
            tints = listOf(HazeTint(c.dockTint))
            fallbackTint = HazeTint(c.dockFallback)
        }
    } else {
        Modifier.background(c.dockFallback, shape)
    }

    val homeEntry = BottomBarTabs.first { it.isCenterHome }
    val homeSelected = currentMatches(homeEntry)
    val leftTabs = BottomBarTabs.take(2)
    val rightTabs = BottomBarTabs.drop(3)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .height(90.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .shadow(
                    elevation = if (c.isDark) 18.dp else 10.dp,
                    shape = shape,
                    ambientColor = if (c.isDark) Color.Black else Color(0x402B211A),
                    spotColor = if (c.isDark) Color.Black else Color(0x332B211A)
                )
                .clip(shape)
                .then(blurModifier)
                .drawWithCache {
                    val path = buildCradledDockPath(size, this)
                    val rim = Brush.verticalGradient(
                        colors = listOf(c.dockBorderTop, c.glassBorderMid, c.dockBorderBottom),
                        startY = 0f,
                        endY = size.height
                    )
                    val stroke = Stroke(width = 1.2.dp.toPx())
                    onDrawBehind {
                        drawPath(path = path, color = c.dockFill)
                        drawPath(path = path, brush = rim, style = stroke)
                    }
                }
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.BottomCenter)
                    .height(66.dp)
                    .padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                for (entry in leftTabs) {
                    DockTabItem(
                        entry = entry,
                        selected = currentMatches(entry),
                        showLiveDot = entry.label == "Live",
                        isConnected = isConnected,
                        isStreaming = isStreaming,
                        onClick = { onSelect(entry) },
                        modifier = Modifier.weight(1f)
                    )
                }
                Spacer(modifier = Modifier.width(76.dp))
                for (entry in rightTabs) {
                    DockTabItem(
                        entry = entry,
                        selected = currentMatches(entry),
                        showLiveDot = false,
                        isConnected = isConnected,
                        isStreaming = isStreaming,
                        onClick = { onSelect(entry) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 7.dp)
                .size(64.dp)
                .clip(CircleShape)
                .background(c.dockCollar)
                .border(
                    width = 1.dp,
                    brush = Brush.verticalGradient(listOf(c.dockBorderTop, c.brassDeep.copy(alpha = 0.55f))),
                    shape = CircleShape
                )
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(56.dp)
                    .shadow(
                        elevation = if (homeSelected) 8.dp else 4.dp,
                        shape = CircleShape,
                        ambientColor = c.brass,
                        spotColor = c.brassDeep
                    )
                    .clip(CircleShape)
                    .drawBehind {
                        val sheen = Brush.radialGradient(
                            colors = listOf(c.brassBright, c.brass, c.brassDeep),
                            center = Offset(size.width * 0.35f, size.height * 0.28f),
                            radius = size.width * 0.85f
                        )
                        drawCircle(brush = sheen)
                        if (homeSelected) {
                            drawCircle(
                                color = Color(0x55FFFFFF),
                                radius = size.minDimension * 0.49f,
                                style = Stroke(width = 1.4.dp.toPx())
                            )
                        }
                    }
                    .clickable { onSelect(homeEntry) }
                    .semantics { contentDescription = homeEntry.label }
            ) {
                Icon(
                    imageVector = Icons.Default.Home,
                    contentDescription = null,
                    tint = c.onBrass,
                    modifier = Modifier.size(27.dp)
                )
            }
        }
    }
}

@Composable
private fun DockTabItem(
    entry: NavEntry,
    selected: Boolean,
    showLiveDot: Boolean,
    isConnected: Boolean,
    isStreaming: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val c = AtelierTheme.colors
    val tint = if (selected) c.accentPrimary else c.inkSecondary
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = modifier
            .height(58.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
    ) {
        if (showLiveDot) {
            val dotColor = when {
                isStreaming -> c.accentPrimary
                isConnected -> c.accentPrimary.copy(alpha = 0.88f)
                selected -> c.brass
                else -> c.inkSecondary.copy(alpha = 0.55f)
            }
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.size(22.dp)
            ) {
                if (isStreaming || selected) {
                    Box(
                        modifier = Modifier
                            .size(18.dp)
                            .clip(CircleShape)
                            .background(dotColor.copy(alpha = 0.24f))
                    )
                }
                Box(
                    modifier = Modifier
                        .size(11.dp)
                        .clip(CircleShape)
                        .background(dotColor)
                )
            }
        } else {
            Icon(
                imageVector = entry.icon,
                contentDescription = entry.label,
                tint = tint,
                modifier = Modifier.size(21.dp)
            )
        }
        Spacer(Modifier.height(2.dp))
        Text(
            text = entry.label,
            style = MaterialTheme.typography.labelSmall,
            color = if (selected) c.inkPrimary else c.inkSecondary,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1
        )
    }
}