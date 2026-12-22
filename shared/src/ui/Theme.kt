package com.fajarnuha.skil.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

@Immutable
data class Palette(
    val canvas: Color,
    val sidebar: Color,
    val raised: Color,
    val sunken: Color,
    val line: Color,
    val text: Color,
    val muted: Color,
    val faint: Color,
    val accent: Color,
    val onAccent: Color,
    val selection: Color,
    /** Selected segment of a switch, lighter than its track in both themes. */
    val segment: Color,
    val good: Color,
    val warn: Color,
    val bad: Color,
    /** Claude's brand color, only ever used on its mark. */
    val claude: Color,
    val syntax: SyntaxColors,
)

private val Light = Palette(
    canvas = Color(0xFFFFFFFF), sidebar = Color(0xFFF5F6F8), raised = Color(0xFFFFFFFF), sunken = Color(0xFFF5F6F8),
    line = Color(0xFFE4E6EB), text = Color(0xFF17191E), muted = Color(0xFF5C626E), faint = Color(0xFF9197A3),
    accent = Color(0xFF2B59D9), onAccent = Color.White, selection = Color(0xFFE1E8FB), segment = Color(0xFFFFFFFF),
    good = Color(0xFF1B7F4B), warn = Color(0xFF9A6200), bad = Color(0xFFC5303A), claude = Color(0xFFD97757),
    syntax = SyntaxColors(
        keyword = Color(0xFF8431A8), string = Color(0xFF1B7340), number = Color(0xFF9A4F00), comment = Color(0xFF69707D), annotation = Color(0xFF7D6100),
    ),
)

private val Dark = Palette(
    canvas = Color(0xFF15171B), sidebar = Color(0xFF1C1E23), raised = Color(0xFF23262C), sunken = Color(0xFF1C1E23),
    line = Color(0xFF2E3138), text = Color(0xFFE9EBEF), muted = Color(0xFFA3A9B5), faint = Color(0xFF717784),
    accent = Color(0xFF86A5FF), onAccent = Color(0xFF0D1530), selection = Color(0xFF2A3557), segment = Color(0xFF3D414B),
    good = Color(0xFF5CC98C), warn = Color(0xFFE3AC4B), bad = Color(0xFFF27B82), claude = Color(0xFFD97757),
    syntax = SyntaxColors(
        keyword = Color(0xFFCB9CF2), string = Color(0xFF8FCB8F), number = Color(0xFFE3A873), comment = Color(0xFF8A909C), annotation = Color(0xFFD8C06C),
    ),
)

private val LocalPalette = staticCompositionLocalOf { Light }

object Skil {
    val colors: Palette @Composable @ReadOnlyComposable get() = LocalPalette.current

    val title = TextStyle(fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.3).sp)
    val heading = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold)
    val body = TextStyle(fontSize = 13.sp, lineHeight = 20.sp)
    val label = TextStyle(fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium)
    val small = TextStyle(fontSize = 12.sp, lineHeight = 17.sp)
    val mono = TextStyle(fontSize = 12.sp, lineHeight = 19.sp, fontFamily = FontFamily.Monospace)
}

@Composable
fun SkilTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val p = if (dark) Dark else Light
    val base = if (dark) darkColorScheme() else lightColorScheme()
    val scheme = base.copy(
        primary = p.accent, onPrimary = p.onAccent, background = p.canvas, onBackground = p.text, surface = p.canvas, onSurface = p.text,
        onSurfaceVariant = p.muted, outline = p.line, outlineVariant = p.line, error = p.bad,
        inverseSurface = p.text, inverseOnSurface = p.canvas,
    )
    MaterialTheme(colorScheme = scheme) {
        CompositionLocalProvider(
            LocalPalette provides p,
            LocalContentColor provides p.text,
            LocalTextStyle provides Skil.body,
            LocalTextSelectionColors provides TextSelectionColors(p.accent, p.accent.copy(alpha = 0.25f)),
            content = content,
        )
    }
}
