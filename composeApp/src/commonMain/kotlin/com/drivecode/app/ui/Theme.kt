package com.drivecode.app.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

val Bg = Color(0xFF0A0C10)
val Surface = Color(0xFF11151D)
val SurfaceRaised = Color(0xFF161B25)
val SurfaceHover = Color(0xFF1C2330)
val Outline = Color(0xFF232B38)
val TextPrimary = Color(0xFFE8ECF4)
val TextMuted = Color(0xFF97A1B2)
val Accent = Color(0xFFC9F26A)
val AccentInk = Color(0xFF10160A)
val AccentDim = Color(0xFF2B3716)
val Danger = Color(0xFFFF8080)
val CodeBg = Color(0xFF0B0F15)

val CodePlain = Color(0xFFD7DEEA)
val CodeKeyword = Color(0xFFC792EA)
val CodeString = Color(0xFFA5E075)
val CodeComment = Color(0xFF5E6B7C)
val CodeNumber = Color(0xFFF7A26C)
val CodeType = Color(0xFF7FD1F0)

private val colors = darkColorScheme(
    primary = Accent,
    onPrimary = AccentInk,
    primaryContainer = AccentDim,
    onPrimaryContainer = Accent,
    secondary = Color(0xFF8FA6FF),
    onSecondary = Color(0xFF0B1020),
    background = Bg,
    onBackground = TextPrimary,
    surface = Surface,
    onSurface = TextPrimary,
    surfaceVariant = SurfaceRaised,
    onSurfaceVariant = TextMuted,
    outline = Outline,
    outlineVariant = Outline,
    error = Danger,
    onError = Color(0xFF1B0A0A),
)

private val typography = androidx.compose.material3.Typography(
    bodyLarge = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 24.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.Default,
        fontSize = 14.sp,
        lineHeight = 21.sp,
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontSize = 11.sp,
        letterSpacing = 0.6.sp,
    ),
)

@Composable
fun DriveCodeTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = colors,
        typography = typography,
        content = content,
    )
}
