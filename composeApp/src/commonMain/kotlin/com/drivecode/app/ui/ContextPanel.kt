package com.drivecode.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.drivecode.app.chat.ContextInfo
import com.drivecode.app.chat.ProjectInstructions
import com.drivecode.app.chat.ProjectProfile
import com.drivecode.app.chat.ProjectSkills
import com.drivecode.app.chat.formatUsage
import com.drivecode.app.chat.formatWindow
import com.drivecode.app.resources.*
import org.jetbrains.compose.resources.stringResource

/**
 * Details behind the context meter: window use, the point where the thread is
 * compacted, cumulative thread usage and the compaction history.
 */
@Composable
fun ContextPanel(
    info: ContextInfo,
    instructions: ProjectInstructions?,
    profile: ProjectProfile?,
    skills: ProjectSkills?,
    mcpServers: List<String>,
    mcpProblems: List<String>,
    canCompact: Boolean,
    onCompact: () -> Unit,
    onRestore: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val sectionTitle = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold)

    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(Radius.lg),
        border = BorderStroke(Stroke.hairline, Outline),
        modifier = modifier,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(Spacing.xl)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(Res.string.context_title),
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = TextPrimary,
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = "${formatUsage(info.used)} / ${formatWindow(info.limit)} · ${info.percent}%",
                    style = MaterialTheme.typography.labelMedium,
                    color = TextMuted,
                    maxLines = 1,
                    softWrap = false,
                )
            }

            Spacer(Modifier.height(Spacing.sm))
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(RoundedCornerShape(Radius.pill))
                    .background(Outline)
            ) {
                if (info.used > 0 && info.limit > 0) {
                    Box(
                        Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(info.fraction.coerceIn(0.005f, 1f))
                            .background(if (info.fraction >= 0.95f) Danger else TextPrimary)
                    )
                }
            }

            Spacer(Modifier.height(Spacing.md))
            Row(verticalAlignment = Alignment.CenterVertically) {
                val compactsAt = stringResource(Res.string.context_compacts_at)
                Text(
                    text = buildAnnotatedString {
                        pushStyle(SpanStyle(color = TextMuted))
                        append(compactsAt)
                        pop()
                        pushStyle(SpanStyle(color = TextSecondary))
                        append(formatWindow(info.compactAt))
                        pop()
                    },
                    style = MaterialTheme.typography.bodySmall,
                )
                Spacer(Modifier.weight(1f))
                CompactTextAction(
                    label = stringResource(Res.string.context_compact),
                    onClick = onCompact,
                    enabled = canCompact,
                    color = if (canCompact) TextSecondary else TextSubtle,
                    style = MaterialTheme.typography.bodySmall,
                    minTouchWidth = TouchTokens.actionMinSize,
                    minTouchHeight = TouchTokens.actionMinSize,
                    visualPadding = PaddingValues(horizontal = Spacing.xs, vertical = Spacing.xxs),
                )
            }

            if (info.archived > 0) {
                Spacer(Modifier.height(Spacing.xs))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = if (info.archived == 1) {
                            stringResource(Res.string.context_archived_one, info.archived)
                        } else {
                            stringResource(Res.string.context_archived_many, info.archived)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                        modifier = Modifier.weight(1f),
                    )
                    CompactTextAction(
                        label = stringResource(Res.string.context_restore),
                        onClick = onRestore,
                        enabled = canCompact,
                        color = if (canCompact) Accent else TextSubtle,
                        style = MaterialTheme.typography.bodySmall,
                        minTouchWidth = TouchTokens.actionMinSize,
                        minTouchHeight = TouchTokens.actionMinSize,
                        visualPadding = PaddingValues(horizontal = Spacing.xs, vertical = Spacing.xxs),
                    )
                }
            }

            Spacer(Modifier.height(Spacing.md))
            HorizontalDivider(thickness = Stroke.hairline, color = OutlineSubtle)
            Spacer(Modifier.height(Spacing.lg))

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(text = stringResource(Res.string.context_thread_usage), style = sectionTitle, color = TextPrimary)
                Spacer(Modifier.weight(1f))
                Text(text = formatUsage(info.threadTotal), style = sectionTitle, color = TextPrimary)
            }
            Spacer(Modifier.height(Spacing.sm))
            UsageRow(stringResource(Res.string.context_input), formatUsage(info.totalInput))
            UsageRow(stringResource(Res.string.context_cached), formatUsage(info.totalCached))
            UsageRow(stringResource(Res.string.context_output), formatUsage(info.totalOutput))
            UsageRow(stringResource(Res.string.context_reasoning), formatUsage(info.totalReasoning))
            Spacer(Modifier.height(Spacing.sm))
            Text(
                text = stringResource(Res.string.context_usage_note),
                style = MaterialTheme.typography.bodySmall,
                color = TextSubtle,
            )

            Spacer(Modifier.height(Spacing.lg))
            HorizontalDivider(thickness = Stroke.hairline, color = OutlineSubtle)
            Spacer(Modifier.height(Spacing.lg))

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(text = stringResource(Res.string.context_compactions), style = sectionTitle, color = TextPrimary)
                Spacer(Modifier.weight(1f))
                Text(text = info.compactions.toString(), style = sectionTitle, color = TextPrimary)
            }
            Spacer(Modifier.height(Spacing.xs))
            UsageRow(
                label = stringResource(Res.string.context_latest),
                value = info.lastCompaction.ifBlank { stringResource(Res.string.context_nothing_compacted) },
                muted = true,
            )

            Spacer(Modifier.height(Spacing.lg))
            HorizontalDivider(thickness = Stroke.hairline, color = OutlineSubtle)
            Spacer(Modifier.height(Spacing.lg))

            Text(
                text = stringResource(Res.string.context_project),
                style = sectionTitle,
                color = TextPrimary,
            )
            Spacer(Modifier.height(Spacing.xs))
            Text(
                text = profile?.summary ?: stringResource(Res.string.context_profile_none),
                style = MaterialTheme.typography.bodySmall,
                color = TextMuted,
            )

            Spacer(Modifier.height(Spacing.md))
            Text(
                text = stringResource(Res.string.context_instructions),
                style = sectionTitle,
                color = TextPrimary,
            )
            Spacer(Modifier.height(Spacing.xs))
            Text(
                text = instructions?.let {
                    stringResource(Res.string.context_instructions_found, it.fileName, it.lines)
                } ?: stringResource(Res.string.context_instructions_none),
                style = MaterialTheme.typography.bodySmall,
                color = TextMuted,
            )

            Spacer(Modifier.height(Spacing.md))
            Text(
                text = stringResource(Res.string.context_skills),
                style = sectionTitle,
                color = TextPrimary,
            )
            Spacer(Modifier.height(Spacing.xs))
            Text(
                text = skills?.let {
                    if (it.count == 1) {
                        stringResource(Res.string.context_skills_one, it.items.first().name, it.folder)
                    } else {
                        stringResource(Res.string.context_skills_found, it.count, it.folder)
                    }
                } ?: stringResource(Res.string.context_skills_none),
                style = MaterialTheme.typography.bodySmall,
                color = TextMuted,
            )

            Spacer(Modifier.height(Spacing.md))
            Text(
                text = stringResource(Res.string.context_tool_servers),
                style = sectionTitle,
                color = TextPrimary,
            )
            Spacer(Modifier.height(Spacing.xs))
            Text(
                text = if (mcpServers.isEmpty()) {
                    stringResource(Res.string.context_tool_servers_none)
                } else {
                    stringResource(
                        Res.string.context_tool_servers_connected,
                        mcpServers.joinToString(", "),
                    )
                },
                style = MaterialTheme.typography.bodySmall,
                color = TextMuted,
            )
            if (mcpProblems.isNotEmpty()) {
                Spacer(Modifier.height(Spacing.xxs))
                Text(
                    text = stringResource(
                        Res.string.context_tool_servers_failed,
                        mcpProblems.joinToString(" · "),
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = Danger,
                )
            }
        }
    }
}

@Composable
private fun UsageRow(label: String, value: String, muted: Boolean = false) {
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
            style = MaterialTheme.typography.bodySmall.copy(
                fontWeight = if (muted) FontWeight.Normal else FontWeight.Medium
            ),
            color = if (muted) TextSecondary else TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
