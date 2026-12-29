package dev.antigravity.android.ui.chat

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.antigravity.android.core.ui.components.AntigravityMaterialElevatedPopupSurface
import dev.antigravity.android.core.ui.components.PocketIonBrandRingSpinner
import dev.antigravity.android.core.ui.components.PocketIonSkeletonListCard
import dev.antigravity.android.core.ui.components.TimedLine
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.PocketIonAccentSlot
import dev.antigravity.android.core.ui.theme.isAccessibilityTextSize
import dev.antigravity.shared.model.UeSpec
import dev.antigravity.shared.model.UeWords
import kotlinx.coroutines.delay

/** A pull this far down closes the suggestions. */
private val CloseAfterPull = 44.dp

/** On the hint line nothing scrolls, so a shorter pull is already meant. */
private const val HINT_PULL_SHARE = 0.7f

private val TileSize = UeSpec.Row.BADGE.dp
private val TileCorner = UeSpec.Corner.CONTENT.dp

/** What stands at the end of the hint line. */
internal sealed interface SuggestionTrailing {
    /** A ring: more [what] may come. */
    data class Working(val what: String, val tag: String) : SuggestionTrailing

    data class Retry(val tag: String, val onClick: () -> Unit) : SuggestionTrailing
}

/** One line inside the panel for what can't be searched right now. What the phone has itself stays below it. */
internal class SuggestionNotice(
    val message: String,
    val tag: String,
    val retryTag: String,
    val onRetry: (() -> Unit)? = null,
)

/** What stands in for the rows, while there are none: one line, or grey rows while it isn't known whether there are any. */
internal sealed interface SuggestionEmptyLine {
    class Says(val text: String, val tag: String) : SuggestionEmptyLine

    class Waiting(val what: String, val tag: String) : SuggestionEmptyLine
}

/**
 * The suggestions above a composer, for `/` and for `@`: a hint line and rows, no title and no ×.
 *
 * It is as high as its rows, up to [maxHeight], and then scrolls. A pull down, Back and the host's tap outside close it.
 */
@Composable
internal fun PocketIonSuggestionPanel(
    hint: String,
    hintTag: String,
    tag: String,
    maxHeight: Dp,
    /** How many [rows] there are, for TalkBack. */
    rowCount: Int,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    trailing: SuggestionTrailing? = null,
    notice: SuggestionNotice? = null,
    emptyLine: SuggestionEmptyLine? = null,
    /** Another first row brings the list back to the top, where the highlighted one is. */
    topRowKey: Any? = null,
    rows: LazyListScope.() -> Unit,
) {
    val listState = rememberLazyListState()
    LaunchedEffect(topRowKey) { listState.scrollToItem(0) }
    BackHandler(onBack = onDismiss)

    AntigravityMaterialElevatedPopupSurface(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(max = maxHeight)
            .risingIn()
            .testTag(tag),
        cornerRadius = UeSpec.Corner.BOX.dp,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.fillMaxWidth().closesWhenPulled(onDismiss)) {
                HintLine(
                    hint = hint,
                    tag = hintTag,
                    rowCount = if (emptyLine == null) rowCount else 0,
                    // The grey rows say it already.
                    trailing = trailing.takeUnless { it is SuggestionTrailing.Working && emptyLine is SuggestionEmptyLine.Waiting },
                )
                notice?.let { NoticeLine(it) }
                if (emptyLine is SuggestionEmptyLine.Says) EmptyLine(emptyLine)
            }
            when (emptyLine) {
                is SuggestionEmptyLine.Says -> Unit
                is SuggestionEmptyLine.Waiting -> GreyRows(
                    emptyLine,
                    modifier = Modifier.weight(1f, fill = false).closesWhenPulled(onDismiss),
                )
                null -> LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .nestedScroll(rememberCloseOnPull(listState, onDismiss)),
                    contentPadding = PaddingValues(bottom = UeSpec.Distance.INLINE.dp),
                    content = rows,
                )
            }
        }
    }
}

/** Comes up by 8 and fades in. With animations off it only fades. */
@Composable
private fun Modifier.risingIn(): Modifier {
    val reducedMotion = LocalPocketIonStyle.current.reducedMotion
    val rise = with(LocalDensity.current) { UeSpec.Motion.Base.RISE.dp.toPx() }
    val shown = remember { Animatable(0f) }
    LaunchedEffect(Unit) { shown.animateTo(1f, tween(UeSpec.Motion.Base.FADE)) }
    return graphicsLayer {
        alpha = shown.value
        translationY = if (reducedMotion) 0f else rise * (1f - shown.value)
    }
}

/** For the lines above the rows, which don't scroll themselves. */
@Composable
private fun Modifier.closesWhenPulled(onDismiss: () -> Unit): Modifier {
    val currentOnDismiss by rememberUpdatedState(onDismiss)
    return pointerInput(Unit) {
        val enough = CloseAfterPull.toPx() * HINT_PULL_SHARE
        var pulled = 0f
        detectVerticalDragGestures(
            onDragStart = { pulled = 0f },
            onVerticalDrag = { _, amount ->
                val before = pulled
                pulled = (pulled + amount).coerceAtLeast(0f)
                if (before < enough && pulled >= enough) currentOnDismiss()
            },
        )
    }
}

/** A pull down on rows that are already at the top closes the panel after 44. */
@Composable
private fun rememberCloseOnPull(listState: LazyListState, onDismiss: () -> Unit): NestedScrollConnection {
    val currentOnDismiss by rememberUpdatedState(onDismiss)
    val enough = with(LocalDensity.current) { CloseAfterPull.toPx() }
    return remember(listState, enough) {
        object : NestedScrollConnection {
            private var pulled by mutableFloatStateOf(0f)

            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (available.y < 0f) pulled = 0f
                return Offset.Zero
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                val isPull = source == NestedScrollSource.UserInput && available.y > 0f && !listState.canScrollBackward
                pulled = if (isPull) pulled + available.y else 0f
                if (pulled >= enough) {
                    pulled = 0f
                    currentOnDismiss()
                }
                return Offset.Zero
            }
        }
    }
}

@Composable
private fun HintLine(hint: String, tag: String, rowCount: Int, trailing: SuggestionTrailing?) {
    val style = LocalPocketIonStyle.current
    val count = rememberSpokenCount(rowCount)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                start = UeSpec.Distance.INSET.dp,
                end = UeSpec.Distance.INSET.dp,
                top = style.spacing.s12,
                bottom = style.spacing.s6,
            )
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(UeSpec.Distance.INLINE.dp),
    ) {
        Text(
            text = hint,
            style = style.typography.bodyMedium,
            color = style.colors.inkMuted,
            maxLines = suggestionLines(),
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .semantics {
                    liveRegion = LiveRegionMode.Polite
                    count?.let { stateDescription = it }
                },
        )
        when (trailing) {
            is SuggestionTrailing.Working -> PocketIonBrandRingSpinner(
                size = UeSpec.Ring.INLINE.dp,
                // Without rows, the line in their place says it already.
                label = UeWords.loading(trailing.what, LocalAppLanguage.current).takeIf { rowCount > 0 },
                modifier = Modifier.testTag(trailing.tag),
            )
            is SuggestionTrailing.Retry -> RetryText(tag = trailing.tag, onClick = trailing.onClick)
            null -> Unit
        }
    }
}

/** "5 suggestions", once the typing pauses, so TalkBack doesn't talk over every letter. */
@Composable
private fun rememberSpokenCount(rowCount: Int): String? {
    val language = LocalAppLanguage.current
    var spoken by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(rowCount, language) {
        delay(UeSpec.Wait.HOLD)
        spoken = when (rowCount) {
            0 -> null
            1 -> language.t("1 suggestion", "1 条建议")
            else -> language.t("$rowCount suggestions", "$rowCount 条建议")
        }
    }
    return spoken
}

/** Large text wraps, or most of it would be cut. */
@Composable
private fun suggestionLines(): Int = if (isAccessibilityTextSize()) Int.MAX_VALUE else 1

@Composable
private fun RetryText(tag: String, onClick: () -> Unit) {
    val style = LocalPocketIonStyle.current
    Text(
        text = UeWords.retry(LocalAppLanguage.current),
        style = style.typography.labelLarge,
        color = style.colors.inkReading,
        maxLines = 1,
        modifier = Modifier
            .clip(RoundedCornerShape(style.radii.chip))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = style.spacing.s6, vertical = style.spacing.s2)
            .testTag(tag),
    )
}

@Composable
private fun NoticeLine(notice: SuggestionNotice) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = style.spacing.s12, vertical = style.spacing.s4)
            .clip(RoundedCornerShape(style.radii.md12))
            .background(PocketIonAccentSlot.AMBER.androidIconBoxFill(colors))
            .padding(horizontal = style.spacing.s12, vertical = style.spacing.s8)
            .testTag(notice.tag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(UeSpec.Distance.INLINE.dp),
    ) {
        Box(
            modifier = Modifier
                .size(UeSpec.Row.DOT.dp)
                .clip(CircleShape)
                .background(colors.slotAmber),
        )
        Text(
            text = notice.message,
            style = style.typography.bodyMedium,
            color = colors.inkReading,
            modifier = Modifier
                .weight(1f)
                .semantics { liveRegion = LiveRegionMode.Polite },
        )
        notice.onRetry?.let { RetryText(tag = notice.retryTag, onClick = it) }
    }
}

/** As high as there is room for, so the last one may be cut. */
@Composable
private fun GreyRows(line: SuggestionEmptyLine.Waiting, modifier: Modifier) {
    Box(modifier = modifier.fillMaxWidth().clipToBounds()) {
        PocketIonSkeletonListCard(
            label = line.what,
            lines = 2,
            hasLead = true,
            inBox = false,
            rowHeight = UeSpec.Suggestion.ROW.dp,
            modifier = Modifier.wrapContentHeight(Alignment.Top, unbounded = true).testTag(line.tag),
        )
    }
}

@Composable
private fun EmptyLine(line: SuggestionEmptyLine.Says) {
    val style = LocalPocketIonStyle.current
    Text(
        text = line.text,
        style = style.typography.bodyMedium,
        color = style.colors.inkSecondary,
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                start = UeSpec.Distance.INSET.dp,
                end = UeSpec.Distance.INSET.dp,
                top = style.spacing.s6,
                bottom = style.spacing.s16,
            )
            .semantics { liveRegion = LiveRegionMode.Polite }
            .testTag(line.tag),
    )
}

/**
 * One suggestion: a tile, a title with one quiet line below it, and what kind of thing it is at the end, with large text
 * below. TalkBack reads it as one button: title, kind, line.
 */
@Composable
internal fun PocketIonSuggestionRow(
    title: AnnotatedString,
    kind: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    line: String = "",
    /** Only for a [line] with a time in it: how TalkBack says it. */
    spokenLine: String? = null,
    badge: String? = null,
    /** Files and commands are typed, so they look typed. */
    isMono: Boolean = false,
    /** The one Enter picks. */
    isHighlighted: Boolean = false,
    /** The two quieter greys fall under 4.5:1 on the wash of the picked row. */
    kindColor: Color = LocalPocketIonStyle.current.colors.inkBody,
    tileColor: Color = LocalPocketIonStyle.current.colors.androidIconBoxNeutral,
    tile: @Composable () -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val wash = colors.inkReading.copy(alpha = if (colors.isDark) 0.08f else 0.06f)
    val spoken = listOf(title.text, badge, kind, spokenLine ?: line).filterNot { it.isNullOrBlank() }.joinToString(", ")
    val lines = suggestionLines()
    val isKindBelow = isAccessibilityTextSize()
    val kindText: @Composable () -> Unit = {
        Text(text = kind, style = style.typography.bodyMedium, color = kindColor, maxLines = lines)
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = UeSpec.Suggestion.ROW.dp)
            .background(if (isHighlighted) wash else Color.Transparent)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = spoken }
            .padding(horizontal = UeSpec.Distance.INSET.dp, vertical = style.spacing.s8),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(UeSpec.Distance.ICON_GAP.dp),
    ) {
        Box(
            modifier = Modifier
                .size(TileSize)
                .clip(RoundedCornerShape(TileCorner))
                .background(tileColor),
            contentAlignment = Alignment.Center,
        ) {
            tile()
        }
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(style.spacing.s6),
            ) {
                Text(
                    text = title,
                    style = style.typography.titleMedium.let { if (isMono) it.copy(fontFamily = FontFamily.Monospace) else it },
                    color = colors.inkReading,
                    maxLines = lines,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                badge?.let { SuggestionBadge(it) }
            }
            if (spokenLine != null) {
                TimedLine(
                    text = line,
                    spoken = spokenLine,
                    style = style.typography.bodyMedium,
                    color = colors.inkBody,
                    maxLines = lines,
                )
            } else if (line.isNotBlank()) {
                Text(
                    text = line,
                    style = style.typography.bodyMedium,
                    color = colors.inkBody,
                    maxLines = lines,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (isKindBelow) kindText()
        }
        if (!isKindBelow) kindText()
    }
}

@Composable
private fun SuggestionBadge(text: String) {
    val style = LocalPocketIonStyle.current
    Text(
        text = text,
        style = style.typography.labelSmall,
        color = style.colors.slotIonBlueText,
        maxLines = 1,
        modifier = Modifier
            .clip(CircleShape)
            .background(style.colors.slotIonBlue.copy(alpha = 0.16f))
            .padding(horizontal = style.spacing.s6),
    )
}
