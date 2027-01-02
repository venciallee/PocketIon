package dev.antigravity.android.ui.home

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import dev.antigravity.android.core.ui.components.isLargeText
import dev.antigravity.android.core.ui.motion.AntigravityMotion
import dev.antigravity.android.core.ui.motion.withUnscaledMotion
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.isAccessibilityTextSize
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.HomeApproveButtonState
import dev.antigravity.shared.model.HomeListActionLabel
import dev.antigravity.shared.model.UeSpec
import dev.antigravity.shared.model.UeWords

// ---------------------------------------------------------------- what the buttons are doing

/** What Home's Approve button shows. */
@Immutable
internal sealed interface HomeApproveState {
    data object Idle : HomeApproveState

    /** [done] of [of] asks have an answer. */
    data class Busy(val done: Int, val of: Int) : HomeApproveState

    /** All of them went through; the list is about to leave. */
    data object Through : HomeApproveState
}

/** The mark of one row while its ask is being approved. */
internal enum class HomeApprovalMark { BUSY, THROUGH }

/** The mark of the "N more waiting" row: a check only when all of them went through. */
internal fun homeMarkOfAll(marks: List<HomeApprovalMark?>): HomeApprovalMark? = when {
    marks.any { it == HomeApprovalMark.BUSY } -> HomeApprovalMark.BUSY
    marks.isNotEmpty() && marks.all { it == HomeApprovalMark.THROUGH } -> HomeApprovalMark.THROUGH
    else -> null
}

/**
 * The rows of Needs you while asks are being approved or under a finger. The store takes an approved
 * conversation out of its list at once; the picture keeps it where it was until all of them leave together.
 *
 * Online rows come before [offlineIds], preserving relative order within each group.
 * [held]: the list as it was at the tap or touch start. [kept]: ids that stay although the store took them out.
 * Rows that left for another reason go, new ones come last.
 */
internal fun homeWaitingRows(
    held: List<CascadeSummary>,
    kept: Set<String>,
    live: List<CascadeSummary>,
    offlineIds: Set<String> = emptySet(),
    freezeOrder: Boolean = false,
): List<CascadeSummary> {
    if (offlineIds.isEmpty() && (held.isEmpty() || (!freezeOrder && kept.isEmpty()))) return live
    val liveById = live.associateBy { it.cascadeId }
    val heldById = held.associateBy { it.cascadeId }
    val orderedIds = HomeListActionLabel.orderedWaitingIds(
        liveIds = live.map { it.cascadeId },
        offlineIds = offlineIds,
        heldOrder = held.map { it.cascadeId },
        keptIds = kept,
        freezeOrder = freezeOrder,
    )
    return orderedIds.mapNotNull { id -> liveById[id] ?: heldById[id]?.takeIf { id in kept } }
}

/**
 * Picture of the approvals that go through from Home. It decides nothing: which asks are sent, and
 * what came back, is the coordinator's. Only the row of an ask reads its mark and only the button
 * reads [button], so an answer redraws one row and the button.
 */
@Stable
internal class HomeApprovals {
    var held by mutableStateOf<List<CascadeSummary>>(emptyList())
        private set
    var kept by mutableStateOf<Set<String>>(emptySet())
        private set
    private val marks = mutableStateMapOf<String, HomeApprovalMark>()

    var button by mutableStateOf<HomeApproveState>(HomeApproveState.Idle)
        private set

    /** Asks were sent with the button and not all of them have come back. */
    val isBatchRunning: Boolean get() = button is HomeApproveState.Busy

    fun markOf(id: String): HomeApprovalMark? = marks[id]

    fun begin(ids: Set<String>, live: List<CascadeSummary>, isBatch: Boolean) {
        held = homeWaitingRows(held, kept, live)
        kept = kept + ids
        ids.forEach { marks[it] = HomeApprovalMark.BUSY }
        if (isBatch) button = HomeApproveState.Busy(done = 0, of = ids.size)
    }

    /** One answer is in: the row gets its check, or goes back to what it was. */
    fun answer(id: String, isApproved: Boolean, isBatch: Boolean) {
        if (isApproved) {
            marks[id] = HomeApprovalMark.THROUGH
        } else {
            marks.remove(id)
            kept = kept - id
        }
        val state = button
        if (isBatch && state is HomeApproveState.Busy) {
            button = state.copy(done = (state.done + 1).coerceAtMost(state.of))
        }
    }

    /** Every answer is in. "Approved" is said only when nothing failed. */
    fun finishBatch(isAllApproved: Boolean) {
        button = if (isAllApproved) HomeApproveState.Through else HomeApproveState.Idle
    }

    /** The approved rows leave together, with their checks. */
    fun release(ids: Set<String>) {
        kept = kept - ids
        if (kept.isEmpty()) held = emptyList()
    }

    /** They are gone. */
    fun forget(ids: Set<String>, isBatch: Boolean) {
        ids.forEach { if (it !in kept) marks.remove(it) }
        if (isBatch && button == HomeApproveState.Through) button = HomeApproveState.Idle
    }

    /**
     * Cleans up an interrupted batch or retry (cancellation or unexpected error) so the button
     * never stays stuck in [HomeApproveState.Busy] or [HomeApproveState.Through].
     */
    fun abort(ids: Set<String>, isBatch: Boolean) {
        ids.forEach { marks.remove(it) }
        kept = kept - ids
        if (kept.isEmpty()) held = emptyList()
        if (isBatch && button != HomeApproveState.Idle) button = HomeApproveState.Idle
    }
}

/**
 * Picture of Mark all read: the dots of the visible rows go out from the top, then the list leaves.
 * The store has written "read" before the first dot goes out; this only holds the rows it had.
 */
@Stable
internal class HomeReadWave {
    var rows by mutableStateOf<List<CascadeSummary>>(emptyList())
        private set

    /** Milliseconds since the tap. Read where the dots are drawn. */
    private val clock = Animatable(0f)
    private var isStoreRead = false

    val isRunning: Boolean get() = rows.isNotEmpty()

    fun start(rows: List<CascadeSummary>) {
        isStoreRead = false
        this.rows = rows
    }

    /** Empty is what the tap asked for. Rows that are back (Undo) or new end the picture. */
    fun onStoreRows(live: List<CascadeSummary>) {
        if (!isRunning) return
        if (live.isEmpty()) {
            isStoreRead = true
            return
        }
        val held = rows.mapTo(HashSet()) { it.cascadeId }
        if (isStoreRead || live.any { it.cascadeId !in held }) rows = emptyList()
    }

    /** [dots]: how many are on screen, the "more" row included. */
    suspend fun run(dots: Int, motion: HomeMotion) {
        val duration = HomeListTiming.readMs(dots)
        clock.snapTo(0f)
        val play: suspend () -> Unit = {
            clock.animateTo(duration.toFloat(), tween(duration, easing = LinearEasing))
        }
        if (motion == HomeMotion.FADE) withUnscaledMotion { play() } else play()
        rows = emptyList()
    }

    /** The dot of row [index]: it goes out in its turn, or fades with the others under Remove animations. */
    fun drawDot(scope: GraphicsLayerScope, index: Int, motion: HomeMotion) {
        if (motion == HomeMotion.FULL) {
            val scale = homeDotScale(clock.value, index)
            scope.scaleX = scale
            scope.scaleY = scale
        } else {
            scope.alpha = 1f - (clock.value / HomeListTiming.REDUCED_FADE_MS).coerceIn(0f, 1f)
        }
    }
}

/** Nothing to do for a row that is simply unread. */
internal fun HomeReadWave?.dotModifier(index: Int, motion: HomeMotion): Modifier =
    if (this == null) Modifier else Modifier.graphicsLayer { drawDot(this, index, motion) }

/** The dots go out from the top, 100 ms apart. */
internal fun homeDotScale(elapsedMs: Float, index: Int): Float {
    val start = HomeListTiming.DOT_DELAY_MS + index * HomeListTiming.DOT_STAGGER_MS
    val t = ((elapsedMs - start) / HomeListTiming.DOT_OUT_MS).coerceIn(0f, 1f)
    return 1f - AntigravityMotion.EaseOutEasing.transform(t)
}

// ---------------------------------------------------------------- the head of a list

/**
 * "Needs you 2" with its button: the title in ink, the count in the colour of the list's marks.
 * 56 high; the 40 high capsule keeps a 48 touch target. Stacks the button under the title at large text.
 */
@Composable
internal fun HomeListHead(
    title: String,
    count: Int,
    countColor: Color,
    modifier: Modifier = Modifier,
    titleModifier: Modifier = Modifier,
    action: (@Composable () -> Unit)? = null,
) {
    val style = LocalPocketIonStyle.current
    val textStyle = style.typography.titleMedium.copy(
        fontWeight = FontWeight.SemiBold,
        lineHeight = 22.sp,
        letterSpacing = (-0.01).em,
        fontFeatureSettings = "tnum",
    )
    val spoken = tr("$title, $count", "$title，$count")
    val stackAction = isAccessibilityTextSize() && action != null

    if (stackAction) {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .padding(top = style.spacing.s6, bottom = style.spacing.s2),
            verticalArrangement = Arrangement.spacedBy(style.spacing.s8),
        ) {
            Row(
                modifier = titleModifier
                    .semantics(mergeDescendants = true) {
                        heading()
                        contentDescription = spoken
                    },
                horizontalArrangement = Arrangement.spacedBy(style.spacing.s6),
            ) {
                Text(
                    text = title,
                    style = textStyle,
                    color = style.colors.inkReading,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false).alignByBaseline(),
                )
                Text(
                    text = count.toString(),
                    style = textStyle,
                    color = countColor,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.alignByBaseline(),
                )
            }
            action?.invoke()
        }
    } else {
        Row(
            modifier = modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .padding(top = style.spacing.s6, bottom = style.spacing.s2),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = titleModifier
                    .weight(1f, fill = false)
                    .semantics(mergeDescendants = true) {
                        heading()
                        contentDescription = spoken
                    },
                horizontalArrangement = Arrangement.spacedBy(style.spacing.s6),
            ) {
                Text(
                    text = title,
                    style = textStyle,
                    color = style.colors.inkReading,
                    maxLines = if (isLargeText()) 2 else 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false).alignByBaseline(),
                )
                Text(
                    text = count.toString(),
                    style = textStyle,
                    color = countColor,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.alignByBaseline(),
                )
            }
            if (action != null) {
                Spacer(Modifier.size(style.spacing.s8))
                action()
            }
        }
    }
}

// ---------------------------------------------------------------- the two buttons

/**
 * Approve: the one filled button on Home, or `off` (`color.off` + hairline + muted) when none of the
 * asks' computers can be reached. The check becomes a ring that fills with each answer, "1 of 4",
 * then "Approved". [state] is read here, so an answer does not redraw the list.
 */
@Composable
internal fun HomeApproveButton(
    state: () -> HomeApproveState,
    buttonState: HomeApproveButtonState,
    motion: HomeMotion,
    onClick: () -> Unit,
    offReason: String? = null,
    isWide: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val colors = LocalPocketIonStyle.current.colors
    val lang = LocalAppLanguage.current
    val current = state()
    val isCurrentlyOff = current == HomeApproveState.Idle && buttonState.isOff
    val colorSpec = if (motion == HomeMotion.NONE) {
        snap<Color>()
    } else {
        tween(durationMillis = UeSpec.Motion.Base.FADE)
    }
    val container by animateColorAsState(
        targetValue = if (isCurrentlyOff) colors.surfaceOff else colors.monochromeCtaBackground,
        animationSpec = colorSpec,
        label = "homeApproveContainer",
    )
    val ink by animateColorAsState(
        targetValue = if (isCurrentlyOff) colors.inkMuted else colors.monochromeCtaForeground,
        animationSpec = colorSpec,
        label = "homeApproveInk",
    )
    val border by animateColorAsState(
        targetValue = if (isCurrentlyOff) colors.cardBorder else Color.Transparent,
        animationSpec = colorSpec,
        label = "homeApproveBorder",
    )
    HomeCapsuleButton(
        label = when (current) {
            HomeApproveState.Idle -> buttonState.labelOrNull ?: UeWords.approveAll(lang)
            is HomeApproveState.Busy -> HomeListActionLabel.busy(current.done, current.of, lang)
            HomeApproveState.Through -> HomeListActionLabel.through(lang)
        },
        container = container,
        ink = ink,
        border = border,
        isEnabled = current == HomeApproveState.Idle,
        isWide = isWide,
        spokenState = if (isCurrentlyOff) offReason else null,
        motion = motion,
        onClick = onClick,
        modifier = modifier,
    ) {
        HomeApproveGlyph(current, ink, motion)
    }
}

/** Mark all read: tonal, it changes nothing on the computer. "Read" while the dots go out. */
@Composable
internal fun HomeMarkReadButton(
    isRead: Boolean,
    motion: HomeMotion,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalPocketIonStyle.current.colors
    val lang = LocalAppLanguage.current
    HomeCapsuleButton(
        label = if (isRead) HomeListActionLabel.read(lang) else HomeListActionLabel.markAllRead(lang),
        container = colors.inkReading.copy(alpha = if (colors.isDark) 0.11f else 0.07f),
        ink = colors.inkReading,
        isEnabled = !isRead,
        motion = motion,
        onClick = onClick,
        modifier = modifier,
    ) {
        Spacer(
            Modifier.size(20.dp).drawWithCache {
                val check = homeDoubleCheckPath(size.minDimension / 24f)
                val stroke = homeCheckStroke(size.minDimension / 24f)
                onDrawBehind { drawPath(check, colors.inkReading, style = stroke) }
            },
        )
    }
}

@Composable
private fun HomeCapsuleButton(
    label: String,
    container: Color,
    ink: Color,
    isEnabled: Boolean,
    motion: HomeMotion,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    border: Color = Color.Transparent,
    isWide: Boolean = false,
    spokenState: String? = null,
    glyph: @Composable () -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val interactionSource = remember { MutableInteractionSource() }
    val capsuleMinHeight = if (isWide) UeSpec.Button.FULL.dp else style.metrics.buttonSmallHeight
    val capsuleTextStyle = if (isWide) {
        style.typography.titleMedium.copy(
            fontWeight = FontWeight.SemiBold,
            fontFeatureSettings = "tnum",
        )
    } else {
        style.typography.labelLarge.copy(
            lineHeight = 18.sp,
            fontWeight = FontWeight.SemiBold,
            fontFeatureSettings = "tnum",
        )
    }
    Box(
        modifier = modifier
            .then(if (isWide) Modifier.fillMaxWidth() else Modifier)
            .heightIn(min = if (isWide) UeSpec.Button.FULL.dp else style.metrics.minTouchTarget)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = isEnabled,
                role = Role.Button,
                onClick = onClick,
            )
            .semantics {
                if (!isEnabled) liveRegion = LiveRegionMode.Polite
                if (!spokenState.isNullOrBlank()) stateDescription = spokenState
            },
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier
                .then(if (isWide) Modifier.fillMaxWidth() else Modifier)
                .clip(CircleShape)
                .background(container)
                .border(1.dp, border, CircleShape)
                .indication(interactionSource, ripple(color = ink))
                .heightIn(min = capsuleMinHeight)
                .padding(horizontal = style.spacing.s16),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(style.spacing.s8, Alignment.CenterHorizontally),
        ) {
            glyph()
            AnimatedContent(
                targetState = label,
                transitionSpec = {
                    if (motion == HomeMotion.NONE) {
                        EnterTransition.None togetherWith ExitTransition.None using null
                    } else {
                        fadeIn(tween(HomeListTiming.changeInMs(motion))) togetherWith
                            fadeOut(tween(HomeListTiming.changeOutMs(motion))) using
                            SizeTransform(clip = false) { _, _ -> tween(HomeListTiming.changeInMs(motion)) }
                    }
                },
                contentAlignment = Alignment.CenterStart,
                label = "homeListActionLabel",
            ) { text ->
                Text(
                    text = text,
                    style = capsuleTextStyle,
                    color = ink,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}

/** The check, or the ring in its place. Both are drawn here; the ring's sweep never recomposes. */
@Composable
private fun HomeApproveGlyph(state: HomeApproveState, ink: Color, motion: HomeMotion) {
    val isStill = motion == HomeMotion.NONE
    val ring = animateFloatAsState(
        targetValue = if (state is HomeApproveState.Busy) 1f else 0f,
        animationSpec = if (isStill) snap() else tween(HomeListTiming.changeInMs(motion)),
        label = "homeApproveRing",
    )
    val share = animateFloatAsState(
        targetValue = when (state) {
            HomeApproveState.Idle -> 0f
            is HomeApproveState.Busy -> if (state.of > 0) state.done.toFloat() / state.of else 0f
            HomeApproveState.Through -> 1f
        },
        animationSpec = if (isStill || state == HomeApproveState.Idle) {
            snap()
        } else {
            tween(HomeListTiming.FOLD_MS, easing = AntigravityMotion.EaseOutEasing)
        },
        label = "homeApproveShare",
    )
    Spacer(
        Modifier.size(18.dp).drawWithCache {
            val unit = size.minDimension / 24f
            val check = homeCheckPath(unit)
            val checkStroke = homeCheckStroke(unit)
            // The ring is 19 where the check is 18: radius 6 and stroke 2.2 on a grid of 16.
            val ringUnit = 19.dp.toPx() / 16f
            val radius = 6f * ringUnit
            val ringStroke = Stroke(width = 2.2f * ringUnit, cap = StrokeCap.Round)
            val topLeft = Offset(size.width / 2f - radius, size.height / 2f - radius)
            onDrawBehind {
                val shown = ring.value
                if (shown < 1f) drawPath(check, ink, alpha = 1f - shown, style = checkStroke)
                if (shown > 0f) {
                    drawCircle(ink, radius, alpha = 0.25f * shown, style = ringStroke)
                    if (share.value > 0f) {
                        drawArc(
                            color = ink,
                            startAngle = -90f,
                            sweepAngle = 360f * share.value,
                            useCenter = false,
                            topLeft = topLeft,
                            size = Size(radius * 2f, radius * 2f),
                            alpha = shown,
                            style = ringStroke,
                        )
                    }
                }
            }
        },
    )
}

private fun homeCheckStroke(unit: Float): Stroke =
    Stroke(width = 2.6f * unit, cap = StrokeCap.Round, join = StrokeJoin.Round)

private fun homeCheckPath(unit: Float): Path = Path().apply {
    moveTo(5f * unit, 12.5f * unit)
    lineTo(9.5f * unit, 17f * unit)
    lineTo(19f * unit, 7.5f * unit)
}

private fun homeDoubleCheckPath(unit: Float): Path = Path().apply {
    moveTo(2f * unit, 12.5f * unit)
    lineTo(6.5f * unit, 17f * unit)
    lineTo(15.5f * unit, 7.5f * unit)
    moveTo(12.2f * unit, 16.4f * unit)
    lineTo(12.8f * unit, 17f * unit)
    lineTo(22f * unit, 7.5f * unit)
}
