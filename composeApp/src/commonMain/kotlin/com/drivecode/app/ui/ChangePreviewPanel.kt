package com.drivecode.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.drivecode.app.chat.DIFF_ADD
import com.drivecode.app.chat.DIFF_REMOVE
import com.drivecode.app.chat.changedLineCounts
import com.drivecode.app.chat.lineDiff
import com.drivecode.app.resources.*
import com.drivecode.app.tools.ChangePreview
import org.jetbrains.compose.resources.stringResource

/** Lines past this are dropped from the review so a huge file still opens at once. */
private const val REVIEW_LINE_LIMIT = 800

/** One file the last turn changed, as a unified diff with removed and added lines. */
@Composable
fun ChangePreviewPanel(
    preview: ChangePreview,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val lines = remember(preview.path, preview.before, preview.after) {
        lineDiff(preview.before.orEmpty(), preview.after.orEmpty())
    }
    val counts = remember(lines) { changedLineCounts(lines) }
    val shown = remember(lines) { lines.take(REVIEW_LINE_LIMIT) }
    val hidden = lines.size - shown.size

    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(Radius.lg),
        border = BorderStroke(Stroke.hairline, Outline),
        modifier = modifier,
    ) {
        Column(Modifier.fillMaxWidth().fillMaxHeight()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = Spacing.xl, end = Spacing.md, top = Spacing.md, bottom = Spacing.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = preview.path,
                        style = MaterialTheme.typography.titleSmall,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(Spacing.xxs))
                    Text(
                        text = "+${counts.first} −${counts.second}",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted,
                    )
                }
                CompactTextAction(
                    label = "×",
                    onClick = onClose,
                    color = TextMuted,
                    style = MaterialTheme.typography.bodyLarge,
                    minTouchWidth = TouchTokens.actionMinSize,
                    minTouchHeight = TouchTokens.actionMinSize,
                    visualPadding = PaddingValues(horizontal = Spacing.sm, vertical = Spacing.xxs),
                )
            }
            HorizontalDivider(thickness = Stroke.hairline, color = OutlineSubtle)

            LazyColumn(
                modifier = Modifier.fillMaxWidth().weight(1f),
                contentPadding = PaddingValues(vertical = Spacing.xs),
                verticalArrangement = Arrangement.spacedBy(0.dp),
            ) {
                items(shown) { line ->
                    Row(Modifier.fillMaxWidth()) {
                        Text(
                            text = line.kind.toString(),
                            style = CodeTypography.codeSmall,
                            color = when (line.kind) {
                                DIFF_ADD -> Accent
                                DIFF_REMOVE -> Danger
                                else -> TextSubtle
                            },
                            modifier = Modifier.width(14.dp),
                        )
                        Text(
                            text = line.text.ifEmpty { " " },
                            style = CodeTypography.codeSmall,
                            color = when (line.kind) {
                                DIFF_ADD -> Accent
                                DIFF_REMOVE -> Danger
                                else -> TextSecondary
                            },
                            softWrap = false,
                        )
                    }
                }
                if (hidden > 0) {
                    item {
                        Text(
                            text = stringResource(Res.string.chat_review_truncated, hidden),
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSubtle,
                            modifier = Modifier.padding(horizontal = Spacing.xl, vertical = Spacing.sm),
                        )
                    }
                }
            }
        }
    }
}
