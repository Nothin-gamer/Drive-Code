package com.drivecode.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Surface as M3Surface
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.semantics.Role as SemanticsRole
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drivecode.app.platform.isTouchPlatform

// Neutral near-black surfaces, one lift per level.
val Bg = Color(0xFF0A0A0B)
val Surface = Color(0xFF0F0F11)
val SurfaceRaised = Color(0xFF17171A)
val SurfaceHover = Color(0xFF212126)
val Outline = Color(0xFF2A2A2F)
val OutlineSubtle = Color(0xFF1C1C20)

// Ink hierarchy
val TextPrimary = Color(0xFFECEDEF)
val TextSecondary = Color(0xFFC5C7CC)
val TextMuted = Color(0xFF8C8E95)
val TextSubtle = Color(0xFF63656C)

// Brand & semantic accents
val Accent = Color(0xFF00BA8D)
val AccentInk = Color(0xFF04130E)
val AccentDim = Color(0xFF10251F)
val Danger = Color(0xFFF4776F)
val DangerSurface = Color(0xFF201112)
val LinkColor = Color(0xFF7FA6F8)

// Syntax & code surface
val CodeBg = Color(0xFF0D0D0F)
val CodePlain = Color(0xFFD7DAE0)
val CodeKeyword = Color(0xFFC79BF2)
val CodeString = Color(0xFF8FD9A8)
val CodeComment = Color(0xFF5D6067)
val CodeNumber = Color(0xFFF1A46B)
val CodeType = Color(0xFF7FC8EE)

/** Compact Material3 spacing scale. */
object Spacing {
    val xxs = 2.dp
    val xs = 4.dp
    val sm = 6.dp
    val md = 8.dp
    val lg = 12.dp
    val xl = 16.dp
    val xxl = 20.dp
}

/** Unified corner radii and stroke widths. */
object Radius {
    val xs = 6.dp
    val sm = 8.dp
    val md = 12.dp
    val lg = 15.dp
    val pill = 22.dp
}

object Stroke {
    val hairline = 0.75.dp
    val standard = 1.dp
}

object LayoutTokens {
    val railWidth = 50.dp
    val sidebarWidth = 242.dp
    val topBarHeight = 46.dp
    val topBarTouchHeight = 52.dp
    val chatMaxWidth = 720.dp
    val settingsMaxWidth = 580.dp
}

/** Minimum interactive hit areas applied on touch platforms while keeping painted surfaces compact. */
object TouchTokens {
    val buttonMinSize = 48.dp
    val actionMinSize = 44.dp
}

object CodeTypography {
    val code = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 18.sp,
    )
    val codeSmall = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Normal,
        fontSize = 11.sp,
        lineHeight = 15.5.sp,
    )
}

private val driveCodeColors = darkColorScheme(
    primary = Accent,
    onPrimary = AccentInk,
    primaryContainer = AccentDim,
    onPrimaryContainer = Accent,
    secondary = LinkColor,
    onSecondary = Color(0xFF0B1020),
    background = Bg,
    onBackground = TextPrimary,
    surface = Surface,
    onSurface = TextPrimary,
    surfaceVariant = SurfaceRaised,
    onSurfaceVariant = TextMuted,
    outline = Outline,
    outlineVariant = OutlineSubtle,
    error = Danger,
    onError = Color(0xFF1B0A0A),
    errorContainer = DangerSurface,
    onErrorContainer = Danger,
)

private val driveCodeTypography = Typography(
    headlineMedium = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.SemiBold,
        fontSize = 22.sp,
        lineHeight = 28.sp,
        letterSpacing = (-0.4).sp,
    ),
    headlineSmall = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.SemiBold,
        fontSize = 18.sp,
        lineHeight = 24.sp,
        letterSpacing = (-0.2).sp,
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp,
        letterSpacing = (-0.15).sp,
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.5.sp,
        lineHeight = 20.sp,
        letterSpacing = (-0.1).sp,
    ),
    titleSmall = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Medium,
        fontSize = 13.sp,
        lineHeight = 18.sp,
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 22.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 19.sp,
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Normal,
        fontSize = 11.5.sp,
        lineHeight = 16.sp,
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Medium,
        fontSize = 12.5.sp,
        lineHeight = 16.sp,
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Medium,
        fontSize = 11.5.sp,
        lineHeight = 15.sp,
        letterSpacing = 0.1.sp,
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Medium,
        fontSize = 10.5.sp,
        lineHeight = 14.sp,
        letterSpacing = 0.3.sp,
    ),
)

private val driveCodeShapes = Shapes(
    extraSmall = RoundedCornerShape(Radius.xs),
    small = RoundedCornerShape(Radius.sm),
    medium = RoundedCornerShape(Radius.md),
    large = RoundedCornerShape(Radius.lg),
    extraLarge = RoundedCornerShape(Radius.pill),
)

@Composable
fun DriveCodeTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = driveCodeColors,
        typography = driveCodeTypography,
        shapes = driveCodeShapes,
        content = content,
    )
}

/**
 * Renders a compact visual surface inside a touch-friendly hit box on Android,
 * while staying tightly sized on desktop.
 */
@Composable
fun CompactTouchSurface(
    onClick: () -> Unit,
    shape: Shape,
    color: Color,
    modifier: Modifier = Modifier,
    border: BorderStroke? = null,
    enabled: Boolean = true,
    fillVisualWidth: Boolean = false,
    minTouchWidth: Dp = TouchTokens.buttonMinSize,
    minTouchHeight: Dp = TouchTokens.buttonMinSize,
    contentAlignment: Alignment = Alignment.Center,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    content: @Composable BoxScope.() -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val targetWidth = if (isTouchPlatform) minTouchWidth else Dp.Unspecified
    val targetHeight = if (isTouchPlatform) minTouchHeight else Dp.Unspecified

    Box(
        modifier = modifier
            .defaultMinSize(minWidth = targetWidth, minHeight = targetHeight)
            .clickable(
                enabled = enabled,
                role = SemanticsRole.Button,
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
            ),
        contentAlignment = contentAlignment,
    ) {
        M3Surface(
            color = color,
            shape = shape,
            border = border,
            modifier = if (fillVisualWidth) Modifier.fillMaxWidth() else Modifier,
        ) {
            Box(
                modifier = Modifier
                    .indication(interactionSource, LocalIndication.current)
                    .padding(contentPadding),
                contentAlignment = Alignment.Center,
                content = content,
            )
        }
    }
}

/**
 * Borderless compact text action with a comfortable touch hit area on Android.
 */
@Composable
fun CompactTextAction(
    label: String,
    onClick: () -> Unit,
    color: Color,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.labelLarge,
    enabled: Boolean = true,
    minTouchWidth: Dp = TouchTokens.actionMinSize,
    minTouchHeight: Dp = TouchTokens.actionMinSize,
    visualPadding: PaddingValues = PaddingValues(horizontal = Spacing.sm, vertical = Spacing.xs),
    visualShape: Shape = RoundedCornerShape(Radius.xs),
    contentAlignment: Alignment = Alignment.Center,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val targetWidth = if (isTouchPlatform) minTouchWidth else Dp.Unspecified
    val targetHeight = if (isTouchPlatform) minTouchHeight else Dp.Unspecified

    Box(
        modifier = modifier
            .defaultMinSize(minWidth = targetWidth, minHeight = targetHeight)
            .clickable(
                enabled = enabled,
                role = SemanticsRole.Button,
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
            ),
        contentAlignment = contentAlignment,
    ) {
        Box(
            modifier = Modifier
                .clip(visualShape)
                .indication(interactionSource, LocalIndication.current)
                .padding(visualPadding),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label,
                style = style,
                color = color,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}
