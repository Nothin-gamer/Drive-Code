package com.drivecode.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.drivecode.app.chat.ContextInfo
import com.drivecode.app.chat.formatTokens

/**
 * Details behind the context meter: window size, how much of it the next request
 * takes, what was shortened, and the token counts providers reported.
 */
@Composable
fun ContextPanel(
    info: ContextInfo,
    provider: String,
    model: String,
    remote: Boolean,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val barColor = when {
        info.fraction >= 0.85f -> Danger
        info.fraction >= 0.65f -> CodeNumber
        else -> Accent
    }
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(Radius.lg),
        border = BorderStroke(Stroke.hairline, Outline),
        modifier = modifier,
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(Spacing.xl)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "Context",
                        style = MaterialTheme.typography.titleLarge,
                        color = TextPrimary,
                    )
                    Text(
                        text = buildString {
                            if (provider.isNotBlank()) append(provider)
                            if (model.isNotBlank()) {
                                if (isNotEmpty()) append(" / ")
                                append(model)
                            }
                            if (remote) append(" · remote")
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = TextMuted,
                        maxLines = 1,
                    )
                }
                Spacer(Modifier.width(Spacing.md))
                PillButton(label = "close", onClick = onDismiss)
            }

            Spacer(Modifier.height(Spacing.xl))

            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    text = formatTokens(info.used),
                    style = MaterialTheme.typography.headlineMedium,
                    color = TextPrimary,
                )
                Spacer(Modifier.width(Spacing.xs))
                Text(
                    text = "of ${formatTokens(info.limit)} tokens",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextMuted,
                    modifier = Modifier.padding(bottom = 3.dp),
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = "${info.percent}%",
                    style = CodeTypography.code.copy(color = barColor),
                )
            }
            Spacer(Modifier.height(Spacing.sm))
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(Radius.pill))
                    .background(Outline)
            ) {
                if (info.used > 0 && info.limit > 0) {
                    Box(
                        Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(info.fraction.coerceIn(0.01f, 1f))
                            .background(barColor)
                    )
                }
            }

            Spacer(Modifier.height(Spacing.md))
            Text(
                text = when {
                    info.fraction >= 0.85f ->
                        "Almost at the window. Old tool output is shortened first, then the oldest turns are left out of the next request."

                    info.stubbed > 0 || info.dropped > 0 ->
                        "The next request leaves part of the thread out. The current turn is always kept whole."

                    else ->
                        "The whole thread fits in the next request. The current turn is always kept whole."
                },
                style = MaterialTheme.typography.bodySmall,
                color = if (info.fraction >= 0.85f) Danger else TextMuted,
            )

            Spacer(Modifier.height(Spacing.xl))
            HorizontalDivider(thickness = Stroke.hairline, color = OutlineSubtle)
            Spacer(Modifier.height(Spacing.lg))

            ContextRow("window", "${formatTokens(info.limit)} tokens")
            ContextRow("free", "${formatTokens(info.free)} tokens")
            ContextRow("kept for the reply", "${formatTokens(info.reserve)} tokens")
            ContextRow("messages in the request", info.messages.toString())
            ContextRow("tool outputs shortened", info.stubbed.toString())
            ContextRow("older turns dropped", info.dropped.toString())

            Spacer(Modifier.height(Spacing.lg))
            HorizontalDivider(thickness = Stroke.hairline, color = OutlineSubtle)
            Spacer(Modifier.height(Spacing.lg))

            ContextRow(
                label = "last request",
                value = if (info.measured) {
                    "in ${formatTokens(info.lastInput)} / out ${formatTokens(info.lastOutput)}"
                } else {
                    "not reported yet"
                },
            )
            ContextRow(
                label = "thread totals",
                value = "in ${formatTokens(info.totalInput)} / out ${formatTokens(info.totalOutput)}",
            )

            Spacer(Modifier.height(Spacing.lg))
            Text(
                text = "Sizes assume about four characters per token. When the provider reports usage after a reply, those counts replace the estimate for that request.",
                style = MaterialTheme.typography.bodySmall,
                color = TextSubtle,
            )
        }
    }
}

@Composable
private fun ContextRow(label: String, value: String) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = TextMuted,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = value,
            style = CodeTypography.codeSmall,
            color = TextSecondary,
        )
    }
}
