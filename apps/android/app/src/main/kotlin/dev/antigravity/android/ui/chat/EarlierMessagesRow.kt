package dev.antigravity.android.ui.chat

import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import dev.antigravity.android.core.ui.components.PocketIonListRing
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.shared.domain.EarlierMessagesClock
import dev.antigravity.shared.domain.EarlierMessagesStatus
import dev.antigravity.shared.domain.HistoryPaginationPhase
import dev.antigravity.shared.model.UeSpec
import dev.antigravity.shared.model.UeWords
import kotlinx.coroutines.delay

/**
 * The clock of the row on top of a conversation. Only that row reads it, so a ring that comes in redraws nothing else.
 * Swift twin: `EarlierMessagesTimer`.
 */
@Stable
internal class EarlierMessagesTimer(
    private val monotonicNowMs: () -> Long = SystemClock::elapsedRealtime,
) {
    private var clock by mutableStateOf(EarlierMessagesClock())
    private var nowMs by mutableLongStateOf(monotonicNowMs())

    fun status(phase: HistoryPaginationPhase, offersMore: Boolean): EarlierMessagesStatus =
        clock.status(phase, offersMore, nowMs)

    /** Runs until nothing changes by itself any more. Call it again, and cancel the old call, when the phase changes. */
    suspend fun follow(phase: HistoryPaginationPhase, startedAtMs: Long? = null) {
        look(phase, monotonicNowMs(), startedAtMs)
        while (true) {
            val wait = clock.nextChangeInMs(nowMs) ?: return
            delay(wait)
            // A delay can end a moment early. The time it was meant to end counts, or the last word would be missed.
            look(phase, maxOf(monotonicNowMs(), nowMs + wait), null)
        }
    }

    private fun look(phase: HistoryPaginationPhase, nowMs: Long, startedAtMs: Long?) {
        this.nowMs = nowMs
        clock = clock.follow(phase, nowMs, startedAtMs)
    }
}

/**
 * What stands on top of the oldest message (`v2-ds-top-of-list`). The place is as high as the longest thing it can say,
 * whatever it says now, so that no state moves the messages, at any text size.
 *
 * @param offersMore nothing loads and a tap can get more: the button shows.
 * @param hasHiddenMessages earlier messages are on the phone already.
 * @param canTap false while something else loads.
 */
@Composable
internal fun EarlierMessagesRow(
    phase: HistoryPaginationPhase,
    offersMore: Boolean,
    hasHiddenMessages: Boolean,
    canTap: Boolean,
    computer: String,
    timer: EarlierMessagesTimer,
    onLoad: () -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val status = timer.status(phase, offersMore)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = UeSpec.Top.PLACE.dp)
            .testTag(CHAT_TOP_STATUS_SLOT_KEY),
        contentAlignment = Alignment.Center,
    ) {
        EarlierMessagesCapsule(EarlierMessagesStatus.FAILED, computer, Modifier.onlyRoom())
        OfflineNote(computer, Modifier.onlyRoom())

        val isLocal = phase == HistoryPaginationPhase.LOADING_LOCAL_DELAYED ||
            (status == EarlierMessagesStatus.MORE && hasHiddenMessages)
        when {
            status == EarlierMessagesStatus.BEGINNING -> Beginning(computer)
            status == EarlierMessagesStatus.OFFLINE ->
                Box(Modifier.testTag(CHAT_TOP_SERVER_HISTORY_KEY)) {
                    val voice = status.voice(computer, LocalAppLanguage.current).orEmpty()
                    OfflineNote(
                        computer = computer,
                        modifier = Modifier
                            .testTag(SERVER_TAG)
                            .semantics(mergeDescendants = true) {
                                contentDescription = voice
                                liveRegion = LiveRegionMode.Polite
                            },
                    )
                }
            status != EarlierMessagesStatus.NOTHING ->
                Box(Modifier.testTag(if (isLocal) CHAT_TOP_SENTINEL_KEY else CHAT_TOP_SERVER_HISTORY_KEY)) {
                    Status(
                        status = status,
                        computer = computer,
                        tag = if (isLocal) LOCAL_TAG else SERVER_TAG,
                        onClick = when (status) {
                            EarlierMessagesStatus.MORE -> onLoad
                            EarlierMessagesStatus.FAILED -> onRetry
                            else -> null
                        },
                        canTap = canTap,
                    )
                }
            // A page is ready on the phone: the place can be tapped, though nothing shows.
            hasHiddenMessages && phase == HistoryPaginationPhase.IDLE -> TapForMore(computer, canTap, onLoad)
        }
    }
}

@Composable
private fun OfflineNote(computer: String, modifier: Modifier = Modifier) {
    val style = LocalPocketIonStyle.current
    val words = EarlierMessagesStatus.OFFLINE.words(computer, LocalAppLanguage.current).orEmpty()
    Text(
        text = words,
        modifier = modifier.padding(horizontal = style.spacing.s12, vertical = style.spacing.s6),
        style = style.typography.bodyMedium,
        color = style.colors.inkMuted,
        textAlign = TextAlign.Center,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun Status(
    status: EarlierMessagesStatus,
    computer: String,
    tag: String,
    onClick: (() -> Unit)?,
    canTap: Boolean,
) {
    val voice = status.voice(computer, LocalAppLanguage.current).orEmpty()
    val tappable = if (onClick == null) {
        Modifier
    } else {
        Modifier.clickable(enabled = canTap, role = Role.Button, onClick = onClick)
    }
    EarlierMessagesCapsule(
        status = status,
        computer = computer,
        modifier = Modifier
            .testTag(tag)
            .semantics(mergeDescendants = true) {
                contentDescription = voice
                liveRegion = LiveRegionMode.Polite
            },
        inner = tappable,
    )
}

@Composable
private fun BoxScope.TapForMore(computer: String, canTap: Boolean, onLoad: () -> Unit) {
    val words = EarlierMessagesStatus.MORE.words(computer, LocalAppLanguage.current).orEmpty()
    Box(Modifier.matchParentSize().testTag(CHAT_TOP_SENTINEL_KEY)) {
        Box(
            Modifier
                .matchParentSize()
                .testTag(LOCAL_TAG)
                .clickable(enabled = canTap, role = Role.Button, onClick = onLoad)
                .semantics { contentDescription = words },
        )
    }
}

/** [inner] is inside the round shape. */
@Composable
private fun EarlierMessagesCapsule(
    status: EarlierMessagesStatus,
    computer: String,
    modifier: Modifier = Modifier,
    inner: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val language = LocalAppLanguage.current
    val words = status.words(computer, language)
    // Half the height of one line: round at one line, and the words stay clear of the corners at two.
    val corner = (UeSpec.Top.CAPSULE / 2f * LocalDensity.current.fontScale).dp
    val fill = if (words == null) Modifier else Modifier.background(style.glass.nestedChipFill)
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(corner))
            .then(fill)
            .then(inner)
            .heightIn(min = UeSpec.Top.CAPSULE.dp)
            .padding(horizontal = style.spacing.s12, vertical = style.spacing.s6),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(style.spacing.s6),
    ) {
        if (status.isWorking) {
            PocketIonListRing(
                size = UeSpec.Top.RING.dp,
                tint = style.colors.inkSecondary,
                modifier = Modifier.testTag(CHAT_TOP_LOADING_TAG),
            )
        } else if (status == EarlierMessagesStatus.MORE) {
            Icon(
                imageVector = Icons.Rounded.ArrowUpward,
                contentDescription = null,
                modifier = Modifier.size(UeSpec.Icon.INLINE.dp),
                tint = style.colors.inkReading,
            )
        }
        if (words != null) {
            Text(
                text = buildAnnotatedString {
                    if (status != EarlierMessagesStatus.FAILED) {
                        append(words)
                        return@buildAnnotatedString
                    }
                    withStyle(SpanStyle(color = style.colors.slotCoralText)) { append(words) }
                    // The space before Retry doesn't break: the dot and the word go to the next line together.
                    withStyle(SpanStyle(color = style.colors.inkReading)) { append(" ·\u00A0" + UeWords.retry(language)) }
                },
                // The capsule says it, once.
                modifier = Modifier.clearAndSetSemantics {},
                style = style.typography.labelLarge,
                color = if (status == EarlierMessagesStatus.MORE) style.colors.inkReading else style.colors.inkSecondary,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun Beginning(computer: String) {
    val style = LocalPocketIonStyle.current
    val words = EarlierMessagesStatus.BEGINNING.words(computer, LocalAppLanguage.current).orEmpty()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(CHAT_TOP_END_OF_HISTORY_KEY)
            .semantics(mergeDescendants = true) {
                contentDescription = words
                liveRegion = LiveRegionMode.Polite
            },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(style.spacing.s8),
    ) {
        HorizontalDivider(Modifier.weight(1f), thickness = 1.dp, color = style.colors.cardBorder)
        Text(
            text = words,
            modifier = Modifier.clearAndSetSemantics {},
            style = style.typography.bodySmall,
            color = style.colors.inkMuted,
        )
        HorizontalDivider(Modifier.weight(1f), thickness = 1.dp, color = style.colors.cardBorder)
    }
}

/** Takes its room, shows nothing and says nothing. */
private fun Modifier.onlyRoom(): Modifier = clearAndSetSemantics {}.layout { measurable, constraints ->
    val size = measurable.measure(constraints)
    layout(size.width, size.height) {}
}

private const val LOCAL_TAG = "btn-load-earlier-messages"
private const val SERVER_TAG = "btn-load-earlier-server-history"
