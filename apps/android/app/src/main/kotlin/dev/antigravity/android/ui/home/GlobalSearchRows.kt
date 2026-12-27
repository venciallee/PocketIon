package dev.antigravity.android.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import dev.antigravity.android.core.ui.components.PocketIonListRow
import dev.antigravity.android.core.ui.components.PocketIonStateDot
import dev.antigravity.android.core.ui.components.isLargeText
import dev.antigravity.android.core.ui.theme.AntigravityExtendedColors
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.PocketIonAccentSlot
import dev.antigravity.android.core.ui.theme.wholeLines
import dev.antigravity.android.ui.time.LocalPageNow
import dev.antigravity.android.ui.time.rowTimeTag
import dev.antigravity.shared.model.ConversationRowActivity
import dev.antigravity.shared.model.UeTime

/**
 * One conversation in Search: its name, under it what is going on and the project, at the right only the time.
 * The word says the state, so its dot is silent.
 */
@Composable
internal fun SearchConversationRow(
    cascadeId: String,
    title: String,
    project: String,
    updatedAtMs: Long?,
    activity: ConversationRowActivity?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val now = LocalPageNow.current
    val lang = LocalAppLanguage.current
    PocketIonListRow(
        title = title,
        titleWeight = FontWeight.Normal,
        subtitleContent = { SearchConversationState(cascadeId, activity, project) },
        trailingValue = now.ago(updatedAtMs, lang),
        trailingValueSpoken = now.ago(updatedAtMs, lang, UeTime.Style.VOICE),
        trailingValueTag = rowTimeTag(cascadeId),
        onClick = onClick,
        modifier = modifier.testTag("search-result-$cascadeId"),
    )
}

@Composable
private fun SearchConversationState(cascadeId: String, activity: ConversationRowActivity?, project: String) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val word = activity?.localizedLabel(LocalAppLanguage.current.isChinese)
    val dot = activity?.dotColor(colors)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(style.spacing.s6),
    ) {
        if (dot != null) {
            PocketIonStateDot(
                color = dot,
                modifier = if (activity == ConversationRowActivity.SEND_FAILED) {
                    Modifier.testTag("search-failed-dot-$cascadeId")
                } else {
                    Modifier
                },
            )
        }
        Text(
            text = buildAnnotatedString {
                if (word != null) {
                    withStyle(SpanStyle(color = activity.wordColor(colors))) { append(word) }
                    if (project.isNotEmpty()) append(" · ")
                }
                append(project)
            },
            style = style.typography.rowSubtitle.wholeLines(),
            color = colors.inkSecondary,
            maxLines = if (isLargeText()) Int.MAX_VALUE else 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Only what waits for you, went wrong or is new has one. What runs says so in words. */
private fun ConversationRowActivity.dotColor(colors: AntigravityExtendedColors): Color? = when (this) {
    ConversationRowActivity.NEEDS_APPROVAL -> colors.slotAmber
    ConversationRowActivity.SEND_FAILED, ConversationRowActivity.FAILED -> colors.slotCoral
    ConversationRowActivity.NEW_REPLY -> colors.slotEmerald
    ConversationRowActivity.RETRYING_SEND,
    ConversationRowActivity.BACKGROUND_TASK,
    ConversationRowActivity.RUNNING,
    -> null
}

private fun ConversationRowActivity.wordColor(colors: AntigravityExtendedColors): Color = when (this) {
    ConversationRowActivity.NEEDS_APPROVAL -> PocketIonAccentSlot.AMBER.textColor(colors)
    ConversationRowActivity.SEND_FAILED, ConversationRowActivity.FAILED -> PocketIonAccentSlot.CORAL.textColor(colors)
    ConversationRowActivity.RETRYING_SEND,
    ConversationRowActivity.BACKGROUND_TASK,
    ConversationRowActivity.RUNNING,
    ConversationRowActivity.NEW_REPLY,
    -> colors.inkSecondary
}
