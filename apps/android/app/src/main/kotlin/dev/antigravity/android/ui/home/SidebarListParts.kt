package dev.antigravity.android.ui.home

import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import dev.antigravity.android.core.ui.components.PocketIonBrandRingSpinner
import dev.antigravity.android.core.ui.components.StatusDot
import dev.antigravity.android.core.ui.icons.LineGlyphs
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.shared.domain.EsddVerificationFixtures
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.SidebarPinnedRows
import dev.antigravity.shared.model.SidebarQuickStatusFilter
import dev.antigravity.shared.model.SidebarSignal
import dev.antigravity.shared.model.SidebarTaskStatusCounts
import dev.antigravity.shared.model.UeSpec
import dev.antigravity.shared.model.UeTime
import dev.antigravity.shared.model.UeWords
import java.util.TimeZone

/** Where a name starts, from the drawer's edge: where the words it belongs to start. */
internal object DrawerNameStart {
    /** Pinned, Recents and Conversations, and the names under them. */
    val Section = UeSpec.NameStart.SECTION.dp

    /** A project, and the names under it. */
    val Project = UeSpec.NameStart.PROJECT.dp
}

/** Android has no "accessibility sizes", the standard says from where on text is large. */
@Composable
internal fun isDrawerTextLarge(): Boolean = LocalDensity.current.fontScale * PERCENT >= UeSpec.Limit.LARGE_TEXT

private const val PERCENT = 100

@Composable
internal fun drawerNameMaxLines(): Int = if (isDrawerTextLarge()) 2 else 1

/**
 * A title and what is folded into it. With large text [count] and [signals] have a line of their own, so that the
 * title keeps its words; the signals still end on the right.
 */
@Composable
internal fun DrawerTitleLine(
    signals: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    count: @Composable () -> Unit = {},
    title: @Composable RowScope.() -> Unit,
) {
    if (isDrawerTextLarge()) {
        Column(modifier = modifier.padding(vertical = LocalPocketIonStyle.current.spacing.s6)) {
            Row(verticalAlignment = Alignment.CenterVertically, content = title)
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                count()
                Spacer(modifier = Modifier.weight(1f))
                signals()
            }
        }
    } else {
        Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
            Row(modifier = Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                title()
                count()
            }
            signals()
        }
    }
}

/** The clock of the list, a new one each minute at most. Made-up data has its own, so that "1h" is the same on every picture. */
@Composable
internal fun rememberDrawerNow(isVerificationMode: Boolean): Long {
    val now = if (isVerificationMode) EsddVerificationFixtures.BASE_NOW_EPOCH_MS else System.currentTimeMillis()
    return remember(now / MINUTE_MS) { now }
}

private const val MINUTE_MS = 60_000L

/** 5m, 3h, Yesterday, 4d, then the date. null when it isn't known. */
internal fun drawerTimeLabel(
    updatedAtEpochMs: Long,
    nowMs: Long,
    language: AppLanguage,
    style: UeTime.Style = UeTime.Style.ROW,
): String? {
    if (updatedAtEpochMs <= 0L) return null
    return UeTime.ago(updatedAtEpochMs, nowMs, TimeZone.getDefault().getOffset(nowMs) / 1_000, language, style)
}

/** What a line hides: amber needs you, coral failed, a still ring for running, green unread. */
@Composable
internal fun DrawerStatusSignals(
    counts: SidebarTaskStatusCounts,
    tagPrefix: String,
    modifier: Modifier = Modifier,
    tagSuffix: String = "",
) {
    val signals = SidebarSignal.of(counts)
    if (signals.isEmpty()) return
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val language = LocalAppLanguage.current
    val suffix = if (tagSuffix.isEmpty()) "" else "-$tagSuffix"
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(UeSpec.Distance.INLINE.dp),
    ) {
        signals.forEach { signal ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(style.spacing.s4),
                modifier = Modifier
                    .semantics(mergeDescendants = true) { contentDescription = signal.voice(language) }
                    .testTag("$tagPrefix-${signal.tagName}$suffix"),
            ) {
                when (signal.filter) {
                    SidebarQuickStatusFilter.WAITING -> SignalDot(colors.slotAmber)
                    SidebarQuickStatusFilter.FAILED -> SignalDot(colors.slotCoral)
                    // Blue is for what opens something.
                    SidebarQuickStatusFilter.RUNNING -> PocketIonBrandRingSpinner(size = UeSpec.Icon.INLINE.dp, animated = false)
                    SidebarQuickStatusFilter.UNREAD_DONE -> SignalDot(colors.slotEmerald)
                }
                Text(
                    text = "${signal.count}",
                    style = style.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                    color = when (signal.filter) {
                        SidebarQuickStatusFilter.WAITING -> colors.slotAmberText
                        SidebarQuickStatusFilter.FAILED -> colors.slotCoralText
                        SidebarQuickStatusFilter.RUNNING -> colors.inkSecondary
                        SidebarQuickStatusFilter.UNREAD_DONE -> colors.slotEmeraldText
                    },
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun SignalDot(color: Color) {
    StatusDot(color = color, size = LocalPocketIonStyle.current.metrics.statusDotSize, glow = false)
}

private val SidebarSignal.tagName: String
    get() = when (filter) {
        SidebarQuickStatusFilter.WAITING -> "waiting"
        SidebarQuickStatusFilter.FAILED -> "failed"
        SidebarQuickStatusFilter.RUNNING -> "running"
        SidebarQuickStatusFilter.UNREAD_DONE -> "done"
    }

/** "9 more ⌄": the pinned conversations after the first five. [chevronEnd] puts the arrow under the one of the title. */
@Composable
internal fun DrawerPinnedMoreRow(
    hiddenCount: Int,
    counts: SidebarTaskStatusCounts,
    chevronEnd: Dp,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val language = LocalAppLanguage.current
    val voice = SidebarPinnedRows.moreVoice(hiddenCount, counts, language)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClickLabel = UeWords.showAll(language), role = Role.Button, onClick = onClick)
            .testTag("sidebar-pinned-more")
            .heightIn(min = UeSpec.Row.CONVERSATION.dp)
            .padding(start = DrawerNameStart.Section, end = chevronEnd)
            .clearAndSetSemantics { contentDescription = voice },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(UeSpec.Distance.INLINE.dp),
    ) {
        Text(
            text = UeWords.more(hiddenCount, language),
            style = style.typography.rowTitle,
            color = style.colors.inkSecondary,
            modifier = Modifier.weight(1f),
        )
        DrawerStatusSignals(counts = counts, tagPrefix = "sidebar-pinned-more")
        Icon(
            imageVector = LineGlyphs.ChevronDown,
            contentDescription = null,
            tint = style.colors.inkSecondary,
            modifier = Modifier.size(style.iconSizes.row),
        )
    }
}

/**
 * Opening and closing in the list: the springs of the standard. Only what the person folds or opens moves; rows that
 * change because the list was loaded again stand still. Under reduced motion nothing moves, the rows only fade.
 */
internal data class DrawerListMotion(
    val fadeIn: FiniteAnimationSpec<Float>?,
    val move: FiniteAnimationSpec<IntOffset>?,
)

/** [folds] is what is open and closed, [rows] what the list shows for it. */
@Composable
internal fun rememberDrawerListMotion(folds: Any, rows: List<Any>, reducedMotion: Boolean): DrawerListMotion {
    val fold = remember { DrawerFold(folds, rows) }.apply { update(folds, rows) }
    return remember(fold.isMoving, fold.opens, reducedMotion) {
        DrawerListMotion(
            fadeIn = if (fold.isMoving) tween(UeSpec.Motion.Base.FADE) else null,
            move = when {
                reducedMotion || !fold.isMoving -> null
                fold.opens -> spring(UeSpec.Motion.Spring.OPEN_DAMPING, UeSpec.Motion.Spring.OPEN_STIFFNESS)
                else -> spring(UeSpec.Motion.Spring.CLOSE_DAMPING, UeSpec.Motion.Spring.CLOSE_STIFFNESS)
            },
        )
    }
}

/** Tells a tap that folds or opens from any other change of the rows. */
internal class DrawerFold(private var folds: Any, private var rows: List<Any>) {
    var isMoving = false
        private set
    var opens = false
        private set

    fun update(nextFolds: Any, nextRows: List<Any>) {
        when {
            nextFolds != folds -> {
                isMoving = true
                opens = nextRows.size > rows.size
            }
            nextRows !== rows -> isMoving = false
        }
        folds = nextFolds
        rows = nextRows
    }
}

/**
 * [motion] null: made-up data for a picture stands still. The fade out is always there: a row that leaves keeps what it
 * was given last, and that was before the tap.
 */
internal fun LazyItemScope.drawerRowMotion(motion: DrawerListMotion?): Modifier =
    if (motion == null) {
        Modifier
    } else {
        Modifier.animateItem(
            fadeInSpec = motion.fadeIn,
            placementSpec = motion.move,
            fadeOutSpec = tween(UeSpec.Motion.Base.FADE),
        )
    }
