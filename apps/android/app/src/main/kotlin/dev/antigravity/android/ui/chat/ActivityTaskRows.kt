package dev.antigravity.android.ui.chat

import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import dev.antigravity.android.core.ui.components.PocketIonButtonSize
import dev.antigravity.android.core.ui.components.PocketIonLeadingIconBox
import dev.antigravity.android.core.ui.components.PocketIonListRow
import dev.antigravity.android.core.ui.components.PocketIonPrimaryButton
import dev.antigravity.android.core.ui.components.SheetRowLineText
import dev.antigravity.android.core.ui.components.isLargeText
import dev.antigravity.android.core.ui.icons.SolidGlyphs
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.PocketIonAccentSlot
import dev.antigravity.android.ui.time.LocalPageClock
import dev.antigravity.android.ui.time.LocalPageNow
import dev.antigravity.android.ui.time.PageSeconds
import dev.antigravity.android.ui.time.RunningClock
import dev.antigravity.android.ui.time.TimeLabel
import dev.antigravity.android.ui.time.TimeText
import dev.antigravity.shared.model.ActivityTaskKind
import dev.antigravity.shared.model.ActivityTaskMark
import dev.antigravity.shared.model.ConversationActivityTask
import dev.antigravity.shared.model.UeWords
import dev.antigravity.shared.model.mark
import dev.antigravity.shared.model.rowLine
import dev.antigravity.shared.model.timeText
import dev.antigravity.shared.model.titleVoice

internal data class ActivityTaskLeadBadge(
    val icon: ImageVector,
    val slot: PocketIonAccentSlot,
)

internal fun activityTaskKindIcon(kind: ActivityTaskKind): ImageVector = when (kind) {
    ActivityTaskKind.SHELL -> Icons.Rounded.Terminal
    ActivityTaskKind.SUBAGENT -> SolidGlyphs.Sparkle
    ActivityTaskKind.WORKFLOW -> Icons.Rounded.AccountTree
    ActivityTaskKind.BACKGROUND -> Icons.Rounded.Bolt
}

internal fun activityTaskLeadBadge(kind: ActivityTaskKind, mark: ActivityTaskMark): ActivityTaskLeadBadge = when (mark) {
    ActivityTaskMark.NEEDS_YOU -> ActivityTaskLeadBadge(activityTaskKindIcon(kind), PocketIonAccentSlot.AMBER)
    ActivityTaskMark.RUNNING -> ActivityTaskLeadBadge(activityTaskKindIcon(kind), PocketIonAccentSlot.ION_BLUE)
    ActivityTaskMark.NOT_LIVE -> ActivityTaskLeadBadge(activityTaskKindIcon(kind), PocketIonAccentSlot.NEUTRAL)
    ActivityTaskMark.FAILED -> ActivityTaskLeadBadge(Icons.Rounded.Close, PocketIonAccentSlot.CORAL)
    // Green is for what you haven't read.
    ActivityTaskMark.DONE -> ActivityTaskLeadBadge(Icons.Rounded.Check, PocketIonAccentSlot.NEUTRAL)
}

/** One row for every task, whatever it is and however it stands (`v2-and-activity`). */
@Composable
internal fun ActivityTaskRow(
    task: ConversationActivityTask,
    isOffline: Boolean,
    seconds: PageSeconds,
    onOpen: () -> Unit,
) {
    val language = LocalAppLanguage.current
    val badge = activityTaskLeadBadge(task.kind, task.mark(isOffline))
    val review = UeWords.review(language)
    val line = task.rowLine(isOffline, language)
    val lineTag = "activity-task-line-${task.id}"
    // Beside large text the button leaves it no room, so it goes under it.
    val isButtonBelow = task.isWaiting && isLargeText()
    PocketIonListRow(
        title = task.title,
        titleSpoken = task.titleVoice(isOffline, language),
        titleLines = if (isLargeText()) Int.MAX_VALUE else 1,
        line = line,
        lineTag = lineTag,
        subtitleContent = if (isButtonBelow) {
            {
                line?.let { SheetRowLineText(it, Modifier.testTag(lineTag)) }
                ReviewButton(task, review, onOpen, Modifier.padding(top = LocalPocketIonStyle.current.spacing.s8))
            }
        } else {
            null
        },
        onClick = onOpen,
        leadingContent = {
            // A finished one is grey, mark and all: nothing is to be done there.
            val tint = LocalPocketIonStyle.current.colors.inkSecondary.takeIf { task.mark(isOffline) == ActivityTaskMark.DONE }
            PocketIonLeadingIconBox(icon = badge.icon, slot = badge.slot, iconTint = tint)
        },
        trailingContent = if (isButtonBelow) null else activityTaskTrailing(task, isOffline, seconds, review, onOpen),
        modifier = Modifier
            .testTag("activity-task-row-${task.id}")
            .semantics {
                if (task.isWaiting) {
                    customActions = listOf(
                        CustomAccessibilityAction(review) {
                            onOpen()
                            true
                        },
                    )
                }
            },
    )
}

/** Review while it waits for you, else its time. `null`, so no room at the right, when there is neither. */
@Composable
private fun activityTaskTrailing(
    task: ConversationActivityTask,
    isOffline: Boolean,
    seconds: PageSeconds,
    review: String,
    onOpen: () -> Unit,
): (@Composable RowScope.() -> Unit)? {
    val language = LocalAppLanguage.current
    val clock = LocalPageClock.current
    // Whether there is a time doesn't change while it counts, so the row itself doesn't follow the clock.
    val hasTime = remember(task, isOffline, language, clock) { task.timeText(isOffline, clock(), 0, language) != null }
    return when {
        task.isWaiting -> {
            { ReviewButton(task, review, onOpen) }
        }
        hasTime -> {
            { ActivityTaskTime(task, isOffline, seconds, Modifier.testTag("activity-task-time-${task.id}")) }
        }
        else -> null
    }
}

@Composable
private fun ReviewButton(task: ConversationActivityTask, text: String, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    PocketIonPrimaryButton(
        text = text,
        onClick = onOpen,
        size = PocketIonButtonSize.SMALL_40,
        // It does what the row does. TalkBack has it as an action of the row, not as a second stop.
        modifier = modifier.clearAndSetSemantics { testTag = "btn-activity-review-${task.id}" },
    )
}

/** Alone in following the clock, so that a second draws one text and not the list. */
@Composable
internal fun ActivityTaskTime(
    task: ConversationActivityTask,
    isOffline: Boolean,
    seconds: PageSeconds,
    modifier: Modifier = Modifier,
) {
    when (task.mark(isOffline)) {
        ActivityTaskMark.NEEDS_YOU, ActivityTaskMark.NOT_LIVE -> Unit
        ActivityTaskMark.RUNNING -> {
            val now = LocalPageNow.current
            if (now.isKnown(task.startedAtEpochMs)) {
                RunningClock(task.startedAtEpochMs, seconds, modifier)
            } else {
                task.timeText(isOffline, now.nowMs, now.utcOffsetSeconds, LocalAppLanguage.current)
                    ?.let { TimeLabel(text = it, spoken = null, modifier = modifier) }
            }
        }
        ActivityTaskMark.FAILED, ActivityTaskMark.DONE -> TimeText(thenMs = task.finishedAtEpochMs, modifier = modifier)
    }
}
