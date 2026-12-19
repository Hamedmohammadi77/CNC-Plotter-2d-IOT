package com.plotter.app.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.chrisbanes.haze.HazeState

enum class ThemeMode {
    SYSTEM,
    LIGHT,
    DARK
}

@Immutable
data class AtelierPalette(
    val isDark: Boolean,
    val backdropBase: Color,
    val glowPrimary: Color,
    val glowSecondary: Color,
    val glowTertiary: Color,
    val glassFill: Color,
    val glassTint: Color,
    val glassFallback: Color,
    val glassBorderTopLeft: Color,
    val glassBorderMid: Color,
    val glassBorderBottomRight: Color,
    val glassSheen: Color,
    val wellFill: Color,
    val wellInnerShadow: Color,
    val wellInnerHighlight: Color,
    val dockFill: Color,
    val dockTint: Color,
    val dockFallback: Color,
    val dockBorderTop: Color,
    val dockBorderBottom: Color,
    val dockCollar: Color,
    val drawerFill: Color,
    val inkPrimary: Color,
    val inkSecondary: Color,
    val accentPrimary: Color,
    val onAccentPrimary: Color,
    val brass: Color,
    val brassBright: Color,
    val brassDeep: Color,
    val onBrass: Color,
    val copper: Color,
    val stopRed: Color,
    val onStopRed: Color,
    val bedPaper: Color,
    val bedGrid: Color,
    val bedInk: Color,
    val bedInkHeavy: Color,
    val bedTravel: Color,
    val bedPlanned: Color,
    val bedTick: Color
)

private val LightAtelierPalette = AtelierPalette(
    isDark = false,
    backdropBase = Color(0xFFECE8E1),
    glowPrimary = Color(0x66FFFFFF),
    glowSecondary = Color(0x38C69A52),
    glowTertiary = Color(0x28276B5E),
    glassFill = Color(0xB8FAF8F5),
    glassTint = Color(0x70FAF8F5),
    glassFallback = Color(0xE0F8F5F0),
    glassBorderTopLeft = Color(0xF5FFFFFF),
    glassBorderMid = Color(0x66D6CEC1),
    glassBorderBottomRight = Color(0xB3C2B9AA),
    glassSheen = Color(0x28FFFFFF),
    wellFill = Color(0xFFE7E1D7),
    wellInnerShadow = Color(0x285B4E3E),
    wellInnerHighlight = Color(0xCCFFFFFF),
    dockFill = Color(0xC8F8F5EF),
    dockTint = Color(0x90FAF7F2),
    dockFallback = Color(0xEBFAF7F2),
    dockBorderTop = Color(0xFFFFFFFF),
    dockBorderBottom = Color(0xB3BFB5A6),
    dockCollar = Color(0xFFDFD7CA),
    drawerFill = Color(0xFFF5F1EA),
    inkPrimary = Color(0xFF1B1613),
    inkSecondary = Color(0xFF63584F),
    accentPrimary = Color(0xFF1B5E52),
    onAccentPrimary = Color(0xFFF8F6F2),
    brass = Color(0xFFAE7E3A),
    brassBright = Color(0xFFD5A960),
    brassDeep = Color(0xFF7D5620),
    onBrass = Color(0xFF1B140C),
    copper = Color(0xFFB86B2B),
    stopRed = Color(0xFF932727),
    onStopRed = Color(0xFFFFFFFF),
    bedPaper = Color(0xFFFAF7F1),
    bedGrid = Color(0xFFE4DDD1),
    bedInk = Color(0xFF1B5E52),
    bedInkHeavy = Color(0xFF1B1613),
    bedTravel = Color(0x99B86B2B),
    bedPlanned = Color(0x6663584F),
    bedTick = Color(0xFFAE7E3A)
)

private val DarkAtelierPalette = AtelierPalette(
    isDark = true,
    backdropBase = Color(0xFF090B0E),
    glowPrimary = Color(0x661C6C5C),
    glowSecondary = Color(0x52C99446),
    glowTertiary = Color(0x38214F54),
    glassFill = Color(0x6614191F),
    glassTint = Color(0x5512171D),
    glassFallback = Color(0xCC12171D),
    glassBorderTopLeft = Color(0xB8F5EFE4),
    glassBorderMid = Color(0x5CD8A85C),
    glassBorderBottomRight = Color(0x2E8BA0A8),
    glassSheen = Color(0x1CFFFFFF),
    wellFill = Color(0xCC0B0E12),
    wellInnerShadow = Color(0x88000000),
    wellInnerHighlight = Color(0x24D8A85C),
    dockFill = Color(0x8A10151B),
    dockTint = Color(0x700E1318),
    dockFallback = Color(0xE011161C),
    dockBorderTop = Color(0xCCF5E7CE),
    dockBorderBottom = Color(0x38D8A85C),
    dockCollar = Color(0xFF0C1014),
    drawerFill = Color(0xFF101419),
    inkPrimary = Color(0xFFF4F1EC),
    inkSecondary = Color(0xFFA1A8B0),
    accentPrimary = Color(0xFF4FBFA7),
    onAccentPrimary = Color(0xFF08201B),
    brass = Color(0xFFD8A85C),
    brassBright = Color(0xFFEDD092),
    brassDeep = Color(0xFF8C662B),
    onBrass = Color(0xFF1A1208),
    copper = Color(0xFFE0944D),
    stopRed = Color(0xFFE45850),
    onStopRed = Color(0xFFFFFFFF),
    bedPaper = Color(0xFF0D1116),
    bedGrid = Color(0xFF1C252E),
    bedInk = Color(0xFF4FBFA7),
    bedInkHeavy = Color(0xFFF4F1EC),
    bedTravel = Color(0x99E0944D),
    bedPlanned = Color(0x66A1A8B0),
    bedTick = Color(0xFFD8A85C)
)

private val LightColorScheme = lightColorScheme(
    primary = LightAtelierPalette.accentPrimary,
    onPrimary = LightAtelierPalette.onAccentPrimary,
    primaryContainer = Color(0xFFD6E5E0),
    onPrimaryContainer = Color(0xFF103831),
    secondary = LightAtelierPalette.brass,
    onSecondary = LightAtelierPalette.onBrass,
    secondaryContainer = Color(0xFFEAD9BE),
    onSecondaryContainer = Color(0xFF2B1E0E),
    tertiary = LightAtelierPalette.copper,
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFF1DAC6),
    onTertiaryContainer = Color(0xFF3A1E08),
    background = LightAtelierPalette.backdropBase,
    onBackground = LightAtelierPalette.inkPrimary,
    surface = LightAtelierPalette.backdropBase,
    onSurface = LightAtelierPalette.inkPrimary,
    surfaceVariant = LightAtelierPalette.wellFill,
    onSurfaceVariant = LightAtelierPalette.inkSecondary,
    surfaceContainerLowest = Color(0xFFFAF8F5),
    surfaceContainerLow = Color(0xFFF5F1EA),
    surfaceContainer = Color(0xFFEFEAE2),
    surfaceContainerHigh = Color(0xFFE7E1D7),
    surfaceContainerHighest = Color(0xFFDFD7CA),
    outline = LightAtelierPalette.glassBorderBottomRight,
    outlineVariant = LightAtelierPalette.bedGrid,
    error = LightAtelierPalette.stopRed,
    onError = LightAtelierPalette.onStopRed
)

private val DarkColorScheme = darkColorScheme(
    primary = DarkAtelierPalette.accentPrimary,
    onPrimary = DarkAtelierPalette.onAccentPrimary,
    primaryContainer = Color(0xFF1A3A34),
    onPrimaryContainer = Color(0xFFD5F3EC),
    secondary = DarkAtelierPalette.brass,
    onSecondary = DarkAtelierPalette.onBrass,
    secondaryContainer = Color(0xFF3E301B),
    onSecondaryContainer = Color(0xFFF3E2C0),
    tertiary = DarkAtelierPalette.copper,
    onTertiary = Color(0xFF1A1208),
    tertiaryContainer = Color(0xFF3B2413),
    onTertiaryContainer = Color(0xFFF7DEC6),
    background = DarkAtelierPalette.backdropBase,
    onBackground = DarkAtelierPalette.inkPrimary,
    surface = DarkAtelierPalette.backdropBase,
    onSurface = DarkAtelierPalette.inkPrimary,
    surfaceVariant = DarkAtelierPalette.wellFill,
    onSurfaceVariant = DarkAtelierPalette.inkSecondary,
    surfaceContainerLowest = Color(0xFF090B0E),
    surfaceContainerLow = Color(0xFF0F1318),
    surfaceContainer = Color(0xFF14191F),
    surfaceContainerHigh = Color(0xFF1B2128),
    surfaceContainerHighest = Color(0xFF232B34),
    outline = DarkAtelierPalette.glassBorderMid,
    outlineVariant = DarkAtelierPalette.bedGrid,
    error = DarkAtelierPalette.stopRed,
    onError = DarkAtelierPalette.onStopRed
)

private val AtelierTypography = Typography(
    titleLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 22.sp, letterSpacing = (-0.3).sp),
    titleMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, letterSpacing = 0.1.sp),
    titleSmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 13.sp, letterSpacing = 0.2.sp),
    bodyMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Normal, fontSize = 14.sp),
    bodySmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Normal, fontSize = 12.sp),
    labelMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 12.sp, letterSpacing = 0.3.sp),
    labelSmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 11.sp, letterSpacing = 0.4.sp)
)

private val AtelierShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp)
)

val LocalAtelierPalette = staticCompositionLocalOf { DarkAtelierPalette }
val LocalBackdropHaze = staticCompositionLocalOf<HazeState?> { null }
val LocalDockInset = staticCompositionLocalOf<Dp> { 96.dp }

object AtelierTheme {
    val colors: AtelierPalette
        @Composable
        @ReadOnlyComposable
        get() = LocalAtelierPalette.current

    val monoTabular: TextStyle = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontFeatureSettings = "tnum"
    )
}

@Composable
fun PlotterTheme(
    darkTheme: Boolean,
    content: @Composable () -> Unit
) {
    val palette = if (darkTheme) DarkAtelierPalette else LightAtelierPalette
    val scheme = if (darkTheme) DarkColorScheme else LightColorScheme
    CompositionLocalProvider(LocalAtelierPalette provides palette) {
        MaterialTheme(
            colorScheme = scheme,
            typography = AtelierTypography,
            shapes = AtelierShapes,
            content = content
        )
    }
}