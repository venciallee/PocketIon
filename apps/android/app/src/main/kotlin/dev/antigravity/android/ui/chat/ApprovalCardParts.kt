package dev.antigravity.android.ui.chat

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import kotlin.math.min
import kotlin.math.roundToInt

/** What the parts of [ApprovalCardParts] are to its layout, given with `Modifier.layoutId`. Any other is just measured. */
internal enum class ApprovalCardPart {
    /** Scrolls in itself when there isn't room for all of it. */
    COMMAND,

    /** Deny and Allow. They stand at the foot while the rest scrolls. */
    ANSWERS,

    /** The answers that last longer, right under Deny and Allow. */
    LASTING_ANSWERS,
}

internal val CommandLineHeight = 19.sp

/**
 * What is asked, the command and the answers, one under the other.
 *
 * In limited room the command gets what the others leave and scrolls in itself. When they leave less than a few lines, as with
 * large text over the keyboard, it keeps those and the whole card scrolls under Deny and Allow, which stay at its foot. It
 * begins where the command can be seen: Allow is never in sight over a command that isn't there. Without room for even that
 * the buttons scroll along.
 *
 * @param ground what is behind the parts. The buttons cover with it what scrolls under them.
 * @param request a new one starts at its top.
 */
@Composable
internal fun ApprovalCardParts(isRoomLimited: Boolean, request: Any, ground: Color, content: @Composable () -> Unit) {
    val spacing = LocalPocketIonStyle.current.spacing
    if (!isRoomLimited) {
        ApprovalCardLayout(
            room = Constraints.Infinity,
            scroll = null,
            ground = ground,
            modifier = Modifier.padding(spacing.s16),
            content = content,
        )
        return
    }
    val scroll = remember(request) { ScrollState(0) }
    val start = remember(request) { mutableIntStateOf(0) }
    LaunchedEffect(scroll, start.intValue) { scroll.scrollTo(start.intValue) }
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        ApprovalCardLayout(
            room = constraints.maxHeight,
            scroll = scroll,
            ground = ground,
            modifier = Modifier.testTag("approval-card-scroll").verticalScroll(scroll).padding(spacing.s16),
            onStart = { start.intValue = it },
            content = content,
        )
    }
}

/** @param onStart how far the card has to be scrolled for the first lines of the command to be in sight. */
@Composable
private fun ApprovalCardLayout(
    room: Int,
    scroll: ScrollState?,
    ground: Color,
    modifier: Modifier,
    onStart: (Int) -> Unit = {},
    content: @Composable () -> Unit,
) {
    val spacing = LocalPocketIonStyle.current.spacing
    // How far the buttons stand above their own place. Only what is drawn behind them reads it.
    val lift = remember { mutableIntStateOf(0) }
    Layout(
        content = {
            content()
            Spacer(Modifier.layoutId(AnswersGround).drawBehind { drawAnswersGround(ground, lift.intValue, spacing.s12, spacing.s16) })
        },
        modifier = modifier.fillMaxWidth(),
    ) { all, limits ->
        val parts = all.filter { it.layoutId != AnswersGround }
        val free = Constraints(maxWidth = limits.maxWidth)
        val gap = spacing.s12.roundToPx()
        val edge = spacing.s16.roundToPx()
        fun gapOver(part: Measurable) = if (part === parts.first() || part.layoutId == ApprovalCardPart.LASTING_ANSWERS) 0 else gap

        val others = parts.map { if (it.layoutId == ApprovalCardPart.COMMAND) null else it.measure(free) }
        val taken = others.filterNotNull().sumOf { it.height } + parts.sumOf { gapOver(it) } + edge * 2
        val forCommand = if (room == Constraints.Infinity) room else maxOf(room - taken, leastRoomForCommand())
        val placeables = parts.mapIndexed { index, part -> others[index] ?: part.measure(free.copy(maxHeight = forCommand)) }
        var end = 0
        val tops = parts.mapIndexed { index, part -> (end + gapOver(part)).also { end = it + placeables[index].height } }

        val answers = parts.indexOfFirst { it.layoutId == ApprovalCardPart.ANSWERS }
        val command = parts.indexOfFirst { it.layoutId == ApprovalCardPart.COMMAND }
        // The lowest place of the buttons on the card, and what is in sight above them there.
        val foot = if (answers < 0) 0 else room - edge * 2 - placeables[answers].height
        val inSight = edge + foot - gap
        val beginning = if (command < 0) 0 else minOf(placeables[command].height, beginningOfCommand())
        val staysAtFoot = scroll != null && answers >= 0 && inSight >= beginning && tops[answers] > foot
        onStart(if (staysAtFoot && command >= 0) (edge + tops[command] + beginning - inSight).coerceAtLeast(0) else 0)

        val groundPlaceable = all.first { it.layoutId == AnswersGround }
            .measure(Constraints.fixed(limits.maxWidth, if (answers < 0) 0 else placeables[answers].height))
        layout(limits.maxWidth, end) {
            val top = if (staysAtFoot && scroll != null) minOf(tops[answers], foot + scroll.value) else tops.getOrElse(answers) { 0 }
            lift.intValue = tops.getOrElse(answers) { 0 } - top
            placeables.forEachIndexed { index, placeable ->
                if (index == answers) placeable.placeRelative(0, top, zIndex = 2f) else placeable.placeRelative(0, tops[index])
            }
            groundPlaceable.placeRelative(0, top, zIndex = 1f)
        }
    }
}

private const val AnswersGround = "approval-answers-ground"

/** Covers what scrolls under the buttons: it fades out above them and is gone below them, as far as the card reaches there. */
private fun DrawScope.drawAnswersGround(ground: Color, lift: Int, above: Dp, edge: Dp) {
    if (lift <= 0) return
    val side = edge.toPx()
    val fade = above.toPx()
    val left = Offset(-side, -fade)
    val width = size.width + side * 2
    drawRect(Brush.verticalGradient(listOf(ground.copy(alpha = 0f), ground), startY = -fade, endY = 0f), left, Size(width, fade))
    drawRect(ground, Offset(-side, 0f), Size(width, size.height + min(lift.toFloat(), side)))
}

/** Three lines, their margins and "Show all": something to read, and to scroll. */
private fun Density.leastRoomForCommand(): Int = (CommandLineHeight.toPx() * 3 + 72.dp.toPx()).roundToInt()

/** Two lines and the margin above them. */
private fun Density.beginningOfCommand(): Int = (CommandLineHeight.toPx() * 2 + 10.dp.toPx()).roundToInt()

/** The last line fades while more follow, or a command that goes on would look as if it ended there. */
internal fun Modifier.fadesWhereMoreFollows(scroll: ScrollState, ground: Color): Modifier = drawWithContent {
    drawContent()
    if (!scroll.canScrollForward) return@drawWithContent
    val height = min(CommandLineHeight.toPx(), size.height)
    val top = size.height - height
    drawRect(
        brush = Brush.verticalGradient(listOf(ground.copy(alpha = 0f), ground), startY = top, endY = size.height),
        topLeft = Offset(0f, top),
        size = Size(size.width, height),
    )
}
