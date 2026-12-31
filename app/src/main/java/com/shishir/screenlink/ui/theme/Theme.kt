package com.shishir.screenlink.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.shishir.screenlink.data.Prefs
import com.shishir.screenlink.data.ThemeMode

@Immutable
data class GlassColors(
    val bg: Color,
    val fg: Color,
    val muted: Color,
    val faint: Color,
    val glassTint: Color,
    val cardTint: Color,
    val hairline: Color,
    val dark: Boolean
)

val LightGlass = GlassColors(
    bg = Color(0xFFF2F2F5),
    fg = Color(0xFF0B0B0E),
    muted = Color(0xFF63636B),
    faint = Color(0xFF9B9BA3),
    glassTint = Color(0xFFFFFFFF).copy(alpha = 0.40f),
    cardTint = Color(0xFFFFFFFF).copy(alpha = 0.52f),
    hairline = Color(0xFF000000).copy(alpha = 0.07f),
    dark = false
)

val DarkGlass = GlassColors(
    bg = Color(0xFF000000),
    fg = Color(0xFFF4F4F6),
    muted = Color(0xFFA6A6AE),
    faint = Color(0xFF6C6C74),
    glassTint = Color(0xFFFFFFFF).copy(alpha = 0.07f),
    cardTint = Color(0xFFFFFFFF).copy(alpha = 0.09f),
    hairline = Color(0xFFFFFFFF).copy(alpha = 0.09f),
    dark = true
)

@Immutable
data class GlassSpec(
    val backdrop: LayerBackdrop?,
    val colors: GlassColors,
    val reduce: Boolean
)

val LocalGlass = staticCompositionLocalOf { GlassSpec(null, LightGlass, false) }

private val AppTypography = Typography(
    displaySmall = TextStyle(fontSize = 34.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp),
    headlineMedium = TextStyle(fontSize = 26.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.3).sp),
    headlineSmall = TextStyle(fontSize = 21.sp, fontWeight = FontWeight.SemiBold),
    titleLarge = TextStyle(fontSize = 18.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.Normal, lineHeight = 23.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Normal, lineHeight = 20.sp),
    bodySmall = TextStyle(fontSize = 12.5.sp, fontWeight = FontWeight.Normal, lineHeight = 17.sp),
    labelLarge = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
    labelMedium = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Medium),
    labelSmall = TextStyle(fontSize = 11.5.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.3.sp)
)

@Composable
fun ScreenLinkTheme(content: @Composable () -> Unit) {
    val mode by Prefs.themeMode.collectAsState()
    val reduce by Prefs.reduceEffects.collectAsState()
    val dark = when (mode) {
        ThemeMode.AUTO -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val colors = if (dark) DarkGlass else LightGlass
    val spec = GlassSpec(LocalGlass.current.backdrop, colors, reduce)
    val scheme = if (dark) darkColorScheme(
        background = colors.bg, surface = colors.bg,
        onBackground = colors.fg, onSurface = colors.fg,
        primary = colors.fg, onPrimary = colors.bg
    ) else lightColorScheme(
        background = colors.bg, surface = colors.bg,
        onBackground = colors.fg, onSurface = colors.fg,
        primary = colors.fg, onPrimary = colors.bg
    )
    CompositionLocalProvider(LocalGlass provides spec) {
        MaterialTheme(colorScheme = scheme, typography = AppTypography, content = content)
    }
}
