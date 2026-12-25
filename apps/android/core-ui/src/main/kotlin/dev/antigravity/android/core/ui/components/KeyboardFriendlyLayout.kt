package dev.antigravity.android.core.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.IntState
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.Dp

/**
 * A page that the keyboard makes smaller, one frame at a time. Unlike `BoxWithConstraints`, which composes its
 * whole content again for every new height, this one only lays it out again. Read the height where it is needed
 * and no higher: whoever reads it is composed again when it changes.
 */
@Composable
fun KeyboardFriendlyBox(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.(heightPx: IntState) -> Unit,
) {
    val heightPx = remember { mutableIntStateOf(0) }
    Box(modifier.onSizeChanged { heightPx.intValue = it.height }) { content(heightPx) }
}

/** Keeps what changes in [content] from composing the page around it again. */
@Composable
fun ComposedOnItsOwn(content: @Composable () -> Unit) = content()

/** The rim of the input box. It is animated while the keyboard rises, so it is only drawn again, never composed. */
fun Modifier.animatedRim(width: State<Dp>, color: State<Color>, cornerRadius: Dp): Modifier = drawWithContent {
    drawContent()
    val stroke = width.value.toPx()
    if (stroke <= 0f || color.value.alpha == 0f) return@drawWithContent
    drawRoundRect(
        color = color.value,
        topLeft = Offset(stroke / 2, stroke / 2),
        size = Size(size.width - stroke, size.height - stroke),
        cornerRadius = CornerRadius((cornerRadius.toPx() - stroke / 2).coerceAtLeast(0f)),
        style = Stroke(stroke),
    )
}

/**
 * A list that shows its end keeps showing it while the keyboard takes room from below: it scrolls by what it
 * lost in the same frame, before it is measured. A scroll after the frame leaves the last lines behind the
 * input box for a frame, each frame.
 */
@Composable
fun Modifier.keepsEndInView(listState: LazyListState, isAtEnd: () -> Boolean): Modifier {
    val latestIsAtEnd = rememberUpdatedState(isAtEnd)
    val lastHeight = remember(listState) { intArrayOf(0) }
    return layout { measurable, constraints ->
        val lost = lastHeight[0] - constraints.maxHeight
        lastHeight[0] = constraints.maxHeight
        if (lost > 0) {
            Snapshot.withoutReadObservation {
                if (!listState.isScrollInProgress && latestIsAtEnd.value()) {
                    listState.requestScrollToItem(
                        index = listState.firstVisibleItemIndex,
                        scrollOffset = listState.firstVisibleItemScrollOffset + lost,
                    )
                }
            }
        }
        val placeable = measurable.measure(constraints)
        layout(placeable.width, placeable.height) { placeable.place(0, 0) }
    }
}
