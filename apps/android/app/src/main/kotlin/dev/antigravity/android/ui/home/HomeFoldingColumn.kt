package dev.antigravity.android.ui.home

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import dev.antigravity.android.core.ui.motion.AntigravityMotion
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** How Home's lists and its greeting change. */
internal enum class HomeMotion {
    FULL,

    /** Remove animations: nothing folds or travels, what changes takes the one fade. */
    FADE,

    /** Still pictures: the end state at once. */
    NONE,
}

/** Timing of Home's lists (`v2-ios-home-actions-motion`; the same values on Android). */
internal object HomeListTiming {
    /** Marks and labels change over. */
    private const val CHANGE_IN_MS = 160
    private const val CHANGE_OUT_MS = 120

    /** A list that leaves fades first, then its room closes and the one below moves up. */
    const val LEAVE_FADE_MS = 180
    const val FOLD_MS = 300
    const val REDUCED_FADE_MS = AntigravityMotion.Navigation.REDUCED_MOTION_FADE_MS

    /** "Approved" stays for half a second. */
    const val THROUGH_HOLD_MS = 500

    const val DOT_DELAY_MS = 150
    const val DOT_STAGGER_MS = 100
    const val DOT_OUT_MS = 220
    const val READ_HOLD_MS = 330

    /** From the tap on Mark all read until the list leaves, for [dots] dots on screen. */
    fun readMs(dots: Int): Int =
        DOT_DELAY_MS + DOT_STAGGER_MS * (dots - 1).coerceAtLeast(0) + DOT_OUT_MS + READ_HOLD_MS

    fun changeInMs(motion: HomeMotion): Int = changeMs(motion, CHANGE_IN_MS)

    fun changeOutMs(motion: HomeMotion): Int = changeMs(motion, CHANGE_OUT_MS)

    private fun changeMs(motion: HomeMotion, full: Int): Int = when (motion) {
        HomeMotion.FULL -> full
        HomeMotion.FADE -> REDUCED_FADE_MS
        HomeMotion.NONE -> 0
    }

    /** How long a leaving list is still on screen. */
    fun leaveMs(motion: HomeMotion): Int = when (motion) {
        HomeMotion.FULL -> LEAVE_FADE_MS + FOLD_MS
        HomeMotion.FADE -> REDUCED_FADE_MS
        HomeMotion.NONE -> 0
    }
}

private object UnscaledMotion : MotionDurationScale {
    override val scaleFactor: Float get() = 1f
}

/**
 * Remove animations sets the system's animator scale to 0, and Compose then skips every animation.
 * The one fade that takes the place of movement has to keep its length.
 */
internal suspend fun <T> withUnscaledMotion(block: suspend CoroutineScope.() -> T): T =
    withContext(UnscaledMotion, block)

/**
 * Where rows that left are drawn while they fold: each stays behind the row it stood behind.
 * [next] in its own order, the rows only [previous] has in between.
 */
internal fun homeFoldOrder(previous: List<String>, next: List<String>): List<String> {
    if (previous.isEmpty() || previous == next) return next
    val staying = next.toHashSet()
    val leavingAfter = HashMap<String?, MutableList<String>>()
    var anchor: String? = null
    previous.forEach { id ->
        if (id in staying) anchor = id else leavingAfter.getOrPut(anchor) { mutableListOf() } += id
    }
    if (leavingAfter.isEmpty()) return next
    return buildList(next.size + previous.size) {
        leavingAfter[null]?.let(::addAll)
        next.forEach { id ->
            add(id)
            leavingAfter[id]?.let(::addAll)
        }
    }
}

@Stable
private class HomeFoldEntry<T : Any>(val id: String, item: T, index: Int, count: Int, isOpen: Boolean) {
    var item by mutableStateOf(item)
    var index by mutableIntStateOf(index)
    var count by mutableIntStateOf(count)
    var isLeaving by mutableStateOf(false)

    /** Share of its height the entry takes, read when the column is laid out. */
    val open = Animatable(if (isOpen) 1f else 0f)

    /** Read when the entry is drawn. */
    val alpha = Animatable(if (isOpen) 1f else 0f)

    suspend fun settle(motion: HomeMotion) {
        val target = if (isLeaving) 0f else 1f
        if (open.value == target && alpha.value == target) return
        when (motion) {
            HomeMotion.NONE -> {
                open.snapTo(target)
                alpha.snapTo(target)
            }
            HomeMotion.FADE -> withUnscaledMotion {
                if (!isLeaving) open.snapTo(1f)
                alpha.animateTo(target, tween(HomeListTiming.REDUCED_FADE_MS, easing = LinearEasing))
                open.snapTo(target)
            }
            HomeMotion.FULL -> coroutineScope {
                launch {
                    alpha.animateTo(target, tween(HomeListTiming.LEAVE_FADE_MS, easing = LinearEasing))
                }
                open.animateTo(
                    target,
                    tween(
                        durationMillis = HomeListTiming.FOLD_MS,
                        delayMillis = if (isLeaving) HomeListTiming.LEAVE_FADE_MS else 0,
                        easing = AntigravityMotion.EmphasizedDecelerateEasing,
                    ),
                )
            }
        }
    }
}

@Stable
private class HomeFoldState<T : Any> {
    private var items: List<T>? = null

    /** What is on screen: the rows of the list and, until they have folded away, the ones that left. */
    var entries by mutableStateOf<List<HomeFoldEntry<T>>>(emptyList())
        private set

    fun show(next: List<T>, idOf: (T) -> String, motion: HomeMotion) {
        if (items === next) return
        val isFirst = items == null
        items = next
        val known = entries.associateBy { it.id }
        val fresh = LinkedHashMap<String, HomeFoldEntry<T>>(next.size)
        next.forEachIndexed { index, item ->
            val id = idOf(item)
            val entry = known[id]
            if (entry == null) {
                fresh[id] = HomeFoldEntry(id, item, index, next.size, isOpen = isFirst || motion == HomeMotion.NONE)
            } else {
                entry.item = item
                entry.index = index
                entry.count = next.size
                entry.isLeaving = false
                fresh[id] = entry
            }
        }
        val shown = if (motion == HomeMotion.NONE) {
            fresh.values.toList()
        } else {
            homeFoldOrder(previous = entries.map { it.id }, next = fresh.keys.toList()).map { id ->
                fresh[id] ?: known.getValue(id).also { it.isLeaving = true }
            }
        }
        val isSame = shown.size == entries.size && shown.indices.all { shown[it] === entries[it] }
        if (!isSame) entries = shown
    }

    fun drop(entry: HomeFoldEntry<T>) {
        entries = entries.filterNot { it === entry }
    }
}

private class FoldShape(private val open: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
        Outline.Rectangle(Rect(0f, 0f, size.width, size.height * open))
}

/**
 * A short column (a list's rows, or Home's lists) whose entries fold away when they leave and open
 * up when they come. An entry that leaves keeps the picture it had. The first entries are just there.
 *
 * While something folds only this column is laid out again: the entries keep their measured size,
 * and nothing is recomposed.
 */
@Composable
internal fun <T : Any> HomeFoldingColumn(
    items: List<T>,
    idOf: (T) -> String,
    motion: HomeMotion,
    gap: Dp,
    modifier: Modifier = Modifier,
    content: @Composable (item: T, index: Int, count: Int) -> Unit,
) {
    val state = remember { HomeFoldState<T>() }
    state.show(items, idOf, motion)
    val entries = state.entries

    Layout(
        modifier = modifier.fillMaxWidth(),
        content = {
            entries.forEach { entry ->
                key(entry.id) {
                    LaunchedEffect(entry, entry.isLeaving) {
                        entry.settle(motion)
                        if (entry.isLeaving) state.drop(entry)
                    }
                    Box(if (entry.isLeaving) Modifier.clearAndSetSemantics {} else Modifier) {
                        content(entry.item, entry.index, entry.count)
                    }
                }
            }
        },
    ) { measurables, constraints ->
        val rowConstraints = Constraints(minWidth = constraints.minWidth, maxWidth = constraints.maxWidth)
        val rows = measurables.map { it.measure(rowConstraints) }
        val gapPx = gap.toPx()
        val tops = IntArray(rows.size)
        var y = 0f
        var widestOpen = 0f
        rows.forEachIndexed { index, row ->
            val open = entries[index].open.value
            tops[index] = y.roundToInt()
            y += (row.height + gapPx) * open
            widestOpen = maxOf(widestOpen, open)
        }
        val height = (y - gapPx * widestOpen).roundToInt().coerceAtLeast(0)
        layout(constraints.maxWidth, height) {
            rows.forEachIndexed { index, row ->
                val entry = entries[index]
                row.placeWithLayer(0, tops[index]) {
                    alpha = entry.alpha.value
                    val open = entry.open.value
                    if (open < 1f) {
                        clip = true
                        shape = FoldShape(open)
                    }
                }
            }
        }
    }
}
