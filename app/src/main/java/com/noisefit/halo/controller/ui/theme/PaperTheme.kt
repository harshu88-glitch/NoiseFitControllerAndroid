package com.noisefit.halo.controller.ui.theme

import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * Paper theme — warm off-white sheets, ink text, one marigold accent.
 * Light-only (like real paper); serif display for headings, clean sans for body.
 * No gradients, no glassmorphism: flat ink on paper, hairline borders, soft paper shadow.
 */
object Paper {
    val Bg = Color(0xFFF6F1E7)          // warm paper background
    val Sheet = Color(0xFFFFFBF2)      // card / sheet surface (lighter than bg)
    val SheetAlt = Color(0xFFFBF6E9)   // secondary surface
    val Ink = Color(0xFF1C1917)        // primary text (warm black)
    val InkSoft = Color(0xFF57534E)    // secondary text
    val InkFaint = Color(0xFFA8A29E)   // tertiary / captions
    val Border = Color(0xFFE7DFCE)     // hairline border
    val RuledLine = Color(0xFFEDE6D6)  // notebook rule
    val Accent = Color(0xFFB45309)     // marigold / amber-700 — the one accent
    val AccentSoft = Color(0xFFFEF3C7)
    val Good = Color(0xFF15803D)       // rested green-700
    val Warn = Color(0xFFB45309)
    val Bad = Color(0xFFB91C1C)
    val ConsoleBg = Color(0xFF1C1917)
    val ConsoleInk = Color(0xFFE7E5E4)
}

private val PaperColors = lightColorScheme(
    primary = Paper.Accent,
    onPrimary = Color.White,
    primaryContainer = Paper.AccentSoft,
    onPrimaryContainer = Paper.Ink,
    secondary = Paper.InkSoft,
    onSecondary = Color.White,
    secondaryContainer = Paper.SheetAlt,
    onSecondaryContainer = Paper.Ink,
    tertiary = Paper.Good,
    background = Paper.Bg,
    onBackground = Paper.Ink,
    surface = Paper.Sheet,
    onSurface = Paper.Ink,
    surfaceVariant = Paper.SheetAlt,
    onSurfaceVariant = Paper.InkSoft,
    outline = Paper.Border,
    outlineVariant = Paper.RuledLine,
    error = Paper.Bad,
    onError = Color.White
)

private val PaperTypography = Typography(
    headlineMedium = TextStyle(
        fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold,
        fontSize = 28.sp, lineHeight = 34.sp, color = Paper.Ink
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold,
        fontSize = 22.sp, lineHeight = 28.sp, color = Paper.Ink
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp, lineHeight = 22.sp, color = Paper.Ink
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Normal,
        fontSize = 16.sp, lineHeight = 24.sp, color = Paper.Ink
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Normal,
        fontSize = 14.sp, lineHeight = 20.sp, color = Paper.Ink
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Normal,
        fontSize = 12.sp, lineHeight = 17.sp, color = Paper.InkSoft
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp, lineHeight = 20.sp, color = Paper.Ink
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium,
        fontSize = 11.sp, lineHeight = 15.sp, color = Paper.InkFaint, letterSpacing = 0.6.sp
    )
)

@Composable
fun PaperTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = PaperColors, typography = PaperTypography, content = content)
}
