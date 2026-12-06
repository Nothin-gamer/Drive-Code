package com.drivecode.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.cos
import kotlin.math.sin

/** The small line icons used by the rail, top bar and composer. */
enum class Glyph { Plus, Search, Chat, Folder, Settings, Send, Stop, Chevron }

/**
 * Draws one icon on a square canvas. Kept as drawing code rather than an icon
 * pack so the app carries no extra dependency and every icon shares a weight.
 */
@Composable
fun GlyphIcon(
    glyph: Glyph,
    tint: Color,
    size: Dp = 16.dp,
    strokeWidth: Dp = 1.4.dp,
) {
    Canvas(Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val s = minOf(w, h)
        val stroke = Stroke(width = strokeWidth.toPx(), cap = StrokeCap.Round)
        fun line(x1: Float, y1: Float, x2: Float, y2: Float) {
            drawLine(tint, Offset(x1 * s, y1 * s), Offset(x2 * s, y2 * s), stroke.width, StrokeCap.Round)
        }

        when (glyph) {
            Glyph.Plus -> {
                line(0.5f, 0.22f, 0.5f, 0.78f)
                line(0.22f, 0.5f, 0.78f, 0.5f)
            }

            Glyph.Search -> {
                drawCircle(
                    color = tint,
                    radius = s * 0.26f,
                    center = Offset(s * 0.43f, s * 0.43f),
                    style = stroke,
                )
                line(0.63f, 0.63f, 0.83f, 0.83f)
            }

            Glyph.Chat -> {
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(s * 0.14f, s * 0.20f),
                    size = Size(s * 0.72f, s * 0.52f),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(s * 0.16f),
                    style = stroke,
                )
                val tail = Path().apply {
                    moveTo(s * 0.36f, s * 0.71f)
                    lineTo(s * 0.31f, s * 0.85f)
                    lineTo(s * 0.52f, s * 0.72f)
                }
                drawPath(tail, tint, style = stroke)
            }

            Glyph.Folder -> {
                val body = Path().apply {
                    moveTo(s * 0.12f, s * 0.30f)
                    lineTo(s * 0.40f, s * 0.30f)
                    lineTo(s * 0.47f, s * 0.39f)
                    lineTo(s * 0.87f, s * 0.39f)
                    lineTo(s * 0.87f, s * 0.76f)
                    lineTo(s * 0.12f, s * 0.76f)
                    close()
                }
                drawPath(body, tint, style = stroke)
            }

            Glyph.Settings -> {
                drawCircle(tint, s * 0.16f, Offset(s * 0.5f, s * 0.5f), style = stroke)
                repeat(8) { index ->
                    val angle = Math.toRadians(index * 45.0)
                    val x1 = 0.5f + 0.30f * cos(angle).toFloat()
                    val y1 = 0.5f + 0.30f * sin(angle).toFloat()
                    val x2 = 0.5f + 0.44f * cos(angle).toFloat()
                    val y2 = 0.5f + 0.44f * sin(angle).toFloat()
                    line(x1, y1, x2, y2)
                }
            }

            Glyph.Send -> {
                line(0.5f, 0.80f, 0.5f, 0.22f)
                line(0.29f, 0.43f, 0.5f, 0.21f)
                line(0.71f, 0.43f, 0.5f, 0.21f)
            }

            Glyph.Stop -> {
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(s * 0.32f, s * 0.32f),
                    size = Size(s * 0.36f, s * 0.36f),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(s * 0.06f),
                )
            }

            Glyph.Chevron -> {
                line(0.32f, 0.42f, 0.5f, 0.6f)
                line(0.68f, 0.42f, 0.5f, 0.6f)
            }
        }
    }
}

/** Square icon button sized for a mouse on desktop and a finger on Android. */
@Composable
fun IconAction(
    glyph: Glyph,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = TextMuted,
    background: Color = Color.Transparent,
    border: BorderStroke? = null,
    boxSize: Dp = 30.dp,
    iconSize: Dp = 16.dp,
    shape: androidx.compose.ui.graphics.Shape = RoundedCornerShape(Radius.sm),
) {
    CompactTouchSurface(
        onClick = onClick,
        shape = shape,
        color = background,
        border = border,
        minTouchWidth = TouchTokens.actionMinSize,
        minTouchHeight = TouchTokens.actionMinSize,
        contentPadding = PaddingValues(0.dp),
        modifier = modifier.semantics { contentDescription = label },
    ) {
        Box(Modifier.size(boxSize), contentAlignment = Alignment.Center) {
            GlyphIcon(glyph, tint, iconSize)
        }
    }
}
