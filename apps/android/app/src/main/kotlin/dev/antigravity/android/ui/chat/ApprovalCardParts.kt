package dev.antigravity.android.ui.chat

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import kotlin.math.min
import kotlin.math.roundToInt

/** Marks the part of [ApprovalCardParts] that scrolls when there isn't room for all of it. */
internal object CommandPart

internal val CommandLineHeight = 19.sp

/**
 * What is asked, the command and the answers, one under the other.
 *
 * In limited room the command gets what the others leave and scrolls in itself, so the buttons stay in sight. When they leave
 * less than a few lines, as with the largest text over the keyboard, it keeps those and the whole card scrolls: Allow is
 * never in sight over a command that isn't there.
 *
 * @param request a new one starts at its top.
 */
@Composable
internal fun ApprovalCardParts(isRoomLimited: Boolean, request: Any, content: @Composable () -> Unit) {
    val spacing = LocalPocketIonStyle.current.spacing
    if (!isRoomLimited) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(spacing.s16),
            verticalArrangement = Arrangement.spacedBy(spacing.s12),
        ) { content() }
        return
    }
    val scroll = remember(request) { ScrollState(0) }
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val room = constraints.maxHeight
        Layout(
            content = content,
            modifier = Modifier.testTag("approval-card-scroll").verticalScroll(scroll).padding(spacing.s16),
        ) { parts, limits ->
            val free = Constraints(maxWidth = limits.maxWidth)
            val gap = spacing.s12.roundToPx()
            val others = parts.map { if (it.layoutId == CommandPart) null else it.measure(free) }
            val taken = others.filterNotNull().sumOf { it.height + gap } + spacing.s16.roundToPx() * 2
            val left = maxOf(room - taken, leastRoomForCommand())
            val placeables = parts.mapIndexed { index, part -> others[index] ?: part.measure(free.copy(maxHeight = left)) }
            layout(limits.maxWidth, placeables.sumOf { it.height + gap } - gap) {
                var y = 0
                placeables.forEach { placeable ->
                    placeable.placeRelative(0, y)
                    y += placeable.height + gap
                }
            }
        }
    }
}

/** Three lines, their margins and "Show all": something to read, and to scroll. */
private fun Density.leastRoomForCommand(): Int = (CommandLineHeight.toPx() * 3 + 72.dp.toPx()).roundToInt()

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
