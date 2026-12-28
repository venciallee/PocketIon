package dev.antigravity.android.core.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.rememberTransition
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import dev.antigravity.android.core.ui.motion.AntigravityMotion
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle

/**
 * What was opened inside a sheet: its own header with Back, and rows, states and pinned button like the sheet's. Only for
 * [PocketIonModalSheet]'s `page`. The system's Back does what the header's does.
 *
 * @param listKey what the rows are about. The rows of another one start at the top.
 */
@Composable
fun PocketIonSheetPage(
    header: SheetHeader,
    modifier: Modifier = Modifier,
    action: SheetAction? = null,
    state: SheetContentState = SheetContentState.Content,
    skeleton: SheetSkeleton = SheetSkeleton(),
    lastRow: SheetLastRow? = null,
    tags: SheetTags = SheetTags(),
    pinned: (@Composable () -> Unit)? = null,
    listKey: Any? = null,
    content: SheetListScope.() -> Unit,
) {
    // Here, inside the sheet's own window; outside it Back would never arrive.
    BackHandler(enabled = header.onBack != null) { header.onBack?.invoke() }
    val title = header.spokenTitle
    val fills = LocalSheetSurroundings.current.pageFills
    key(listKey) {
        SheetParts(
            header = header,
            action = action,
            shown = rememberShownState(state),
            listState = null,
            preferStaticList = !fills,
            skeleton = skeleton,
            lastRow = lastRow,
            tags = tags,
            bodyFills = fills,
            onFieldFocus = {},
            onRefresh = null,
            pinned = pinned,
            modifier = modifier.then(if (fills) Modifier.fillMaxHeight() else Modifier).semantics { paneTitle = title },
            content = content,
        )
    }
}

/** What a page has to know about the sheet it is in. */
@Immutable
internal data class SheetSurroundings(val place: SheetPlace, val hasHandle: Boolean, val pageFills: Boolean)

internal val LocalSheetSurroundings = staticCompositionLocalOf<SheetSurroundings> { error("A sheet's page is only shown in a sheet") }

/** Header, body and what is pinned, of a sheet or of a page in it. */
@Composable
internal fun SheetParts(
    header: SheetHeader,
    action: SheetAction?,
    /** `null`: nothing yet, see [rememberShownState]. */
    shown: SheetContentState?,
    listState: LazyListState?,
    preferStaticList: Boolean,
    skeleton: SheetSkeleton,
    lastRow: SheetLastRow?,
    tags: SheetTags,
    bodyFills: Boolean,
    onFieldFocus: (Boolean) -> Unit,
    onRefresh: (suspend () -> Unit)?,
    pinned: (@Composable () -> Unit)?,
    modifier: Modifier,
    ownAction: (@Composable () -> Unit)? = null,
    content: SheetListScope.() -> Unit,
) {
    val (place, hasHandle) = LocalSheetSurroundings.current
    // What is pinned stays at the bottom when there are fewer rows than room.
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.SpaceBetween) {
        Column(modifier = Modifier.weight(1f, fill = bodyFills)) {
            SheetHeaderRow(
                header = header,
                action = action,
                hasHandle = hasHandle,
                tags = tags,
                onFieldFocus = onFieldFocus,
                modifier = Modifier.semantics { isTraversalGroup = true },
                ownAction = ownAction,
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = bodyFills)
                    .semantics { isTraversalGroup = true },
            ) {
                SheetBody(
                    shown = shown,
                    listState = listState,
                    preferStaticList = preferStaticList,
                    place = place,
                    skeleton = skeleton,
                    loadingWhat = skeleton.what ?: header.spokenWhat,
                    lastRow = lastRow,
                    hasPinned = pinned != null,
                    fills = bodyFills,
                    tags = tags,
                    onRefresh = onRefresh,
                    content = content,
                )
            }
        }
        if (pinned != null) SheetPinned(place, tags.pinned, pinned)
    }
}

/**
 * One place in a sheet after the other: a higher [step] comes in from the right, a lower one from the left. For a `page` that
 * leads to another one.
 */
@Composable
fun PocketIonSheetSteps(step: Int, modifier: Modifier = Modifier, content: @Composable (step: Int) -> Unit) {
    PocketIonSheetSteps(step = step, initialStep = step, modifier = modifier, content = content)
}

@Composable
internal fun PocketIonSheetSteps(
    step: Int,
    initialStep: Int,
    modifier: Modifier = Modifier,
    content: @Composable (step: Int) -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val slide = with(LocalDensity.current) { AntigravityMotion.Navigation.SharedAxisOffset.roundToPx() }
    val transitionState = remember { MutableTransitionState(initialStep) }
    transitionState.targetState = step
    val transition = rememberTransition(transitionState, label = "sheet-step")
    transition.AnimatedContent(
        modifier = modifier,
        transitionSpec = {
            AntigravityMotion.Navigation.sharedAxisXTransition(
                forward = targetState > initialState,
                slideOffsetPx = slide,
                reducedMotion = style.reducedMotion,
            )
        },
    ) { content(it) }
}
