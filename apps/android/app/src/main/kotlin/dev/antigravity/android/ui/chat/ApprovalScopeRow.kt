package dev.antigravity.android.ui.chat

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.shared.model.UeWords

/**
 * The answers that last longer than one request, as a quiet row under Deny and Allow (`v2-ds-approve-scopes`): each is one
 * tap, nothing hides behind a long press.
 *
 * @param onAlwaysAllow null for a command with a risk, and when the computer doesn't let it be remembered.
 * @param remembers what "Always allow" covers, if that is more than what is shown in the panel.
 */
@Composable
internal fun ApprovalScopeAnswers(
    onAllowInConversation: (() -> Unit)?,
    onAlwaysAllow: (() -> Unit)?,
    remembers: String?,
    enabled: Boolean,
) {
    if (onAllowInConversation == null && onAlwaysAllow == null) return
    val style = LocalPocketIonStyle.current
    Column(modifier = Modifier.fillMaxWidth()) {
        HalvesOrRows(spacing = style.spacing.s8) {
            onAllowInConversation?.let {
                ScopeAnswer(UeWords.allowHere(LocalAppLanguage.current), "menu-approval-allow-chat", enabled, it)
            }
            onAlwaysAllow?.let {
                ScopeAnswer(tr("Always allow", "始终允许"), "menu-approval-always-allow", enabled, it)
            }
        }
        if (onAlwaysAllow != null && !remembers.isNullOrBlank()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics(mergeDescendants = true) {}
                    .testTag("approval-remembers"),
                horizontalArrangement = Arrangement.spacedBy(style.spacing.s4, Alignment.CenterHorizontally),
            ) {
                Text(
                    text = tr("Remembers", "将记住"),
                    style = style.typography.bodySmall,
                    color = style.colors.inkSecondary,
                    modifier = Modifier.alignByBaseline(),
                )
                Text(
                    text = remembers,
                    style = style.typography.mono12,
                    color = style.colors.inkSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false).alignByBaseline(),
                )
            }
        }
    }
}

@Composable
private fun ScopeAnswer(text: String, tag: String, enabled: Boolean, onClick: () -> Unit) {
    val style = LocalPocketIonStyle.current
    Box(
        modifier = Modifier
            .heightIn(min = style.metrics.minTouchTarget)
            .clip(CircleShape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .testTag(tag)
            .padding(horizontal = style.spacing.s8),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = style.typography.bodyMedium,
            color = if (enabled) style.colors.inkReading else style.colors.inkMuted,
            textAlign = TextAlign.Center,
        )
    }
}

/**
 * They share the line in halves. One that is wider than its half takes the room it needs, and with no room for all of them
 * each gets a line, so none is cut. The iPhone's `ApprovalScopeRow` does the same.
 */
@Composable
private fun HalvesOrRows(spacing: Dp, content: @Composable () -> Unit) {
    Layout(content = content, modifier = Modifier.fillMaxWidth()) { measurables, constraints ->
        val gap = spacing.roundToPx()
        val widths = widthsOnOneLine(measurables, constraints.maxWidth, gap)
        val placeables = measurables.mapIndexed { index, measurable ->
            val width = widths?.get(index) ?: constraints.maxWidth
            measurable.measure(Constraints(minWidth = width, maxWidth = width))
        }
        val height = if (widths == null) placeables.sumOf { it.height } else placeables.maxOfOrNull { it.height } ?: 0
        layout(constraints.maxWidth, height) {
            var x = 0
            var y = 0
            placeables.forEach { placeable ->
                placeable.placeRelative(x, y)
                if (widths == null) y += placeable.height else x += placeable.width + gap
            }
        }
    }
}

/** `null` when they don't fit on one line. */
private fun widthsOnOneLine(measurables: List<Measurable>, width: Int, gap: Int): List<Int>? {
    if (measurables.isEmpty()) return null
    val room = width - gap * (measurables.size - 1)
    val wanted = measurables.map { it.maxIntrinsicWidth(Constraints.Infinity) }
    val left = room - wanted.sum()
    val half = room / measurables.size
    return when {
        left < 0 -> null
        wanted.all { it <= half } -> wanted.map { half }
        else -> wanted.map { it + left / measurables.size }
    }
}
