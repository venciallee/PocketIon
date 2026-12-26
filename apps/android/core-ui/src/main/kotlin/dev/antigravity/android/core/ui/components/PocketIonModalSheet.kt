package dev.antigravity.android.core.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SheetValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import dev.antigravity.android.core.ui.motion.AntigravityMotion
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import kotlinx.coroutines.flow.first

/** What a sheet is for. It decides how high it opens and whether it has a handle. */
enum class SheetKind {
    /** Things people made. Opens at half, or at its own height when that is less; full once it is scrolled, pulled or searched. */
    List,

    /** A few fixed things. As tall as its content. */
    Short,

    /** Something to fill in. Full, and without a handle: there is nothing to pull it to. */
    Form,
    ;

    internal val hasHandle: Boolean get() = this != Form
}

/** The first line of a sheet: its title, or the field that searches its list. */
sealed interface SheetHeader {
    /** @param onBack only when there is something behind it in the same sheet. Android's sheets have no close button. */
    @Immutable
    data class Title(val title: String, val subtitle: String? = null, val onBack: (() -> Unit)? = null) : SheetHeader

    /** @param onBack as with [Title]. It takes the place of the glass. */
    @Immutable
    data class Search(
        val query: String,
        val onQueryChange: (String) -> Unit,
        val placeholder: String,
        val onBack: (() -> Unit)? = null,
    ) : SheetHeader
}

/** The one thing at the right of the header. Never "Done": a choice applies when it is tapped. */
@Immutable
data class SheetAction(
    val text: String,
    val enabled: Boolean = true,
    /** Takes the place of the word where everyone knows the glyph. TalkBack still says [text]. */
    val icon: ImageVector? = null,
    /** The ring takes its place until it is done. */
    val isWorking: Boolean = false,
    val onClick: () -> Unit,
)

/** What the sheet shows under its header. The frame draws all of it except the rows. */
sealed interface SheetContentState {
    /** Grey rows, at once. */
    data object Loading : SheetContentState
    data object Content : SheetContentState

    @Immutable
    data class Empty(val title: String, val message: String? = null) : SheetContentState

    /** @param isRetrying a ring in the button. Only for a sheet without grey rows, which say it otherwise. */
    @Immutable
    data class Failed(
        val title: String,
        val message: String?,
        val onRetry: () -> Unit,
        val isRetrying: Boolean = false,
    ) : SheetContentState
}

/** What the grey rows look like. Name what the real list has, so that nothing jumps when it comes. */
@Immutable
data class SheetSkeleton(
    val tabs: Boolean = false,
    val sectionTitle: Boolean = false,
    val showsIcon: Boolean = true,
    val showsSecondLine: Boolean = true,
    /** Read aloud as "Loading …". Without it the header's title is used. */
    val what: String? = null,
)

/** Under the rows that are there: they are being loaded again, or couldn't be. */
sealed interface SheetLastRow {
    data object Loading : SheetLastRow

    @Immutable
    data class Note(val text: String) : SheetLastRow

    @Immutable
    data class Failed(val text: String, val onRetry: () -> Unit) : SheetLastRow
}

/** Names for tests. A sheet that had its own passes them. */
@Immutable
data class SheetTags(
    val handle: String = "sheet-handle",
    val back: String = "btn-sheet-back",
    val action: String = "btn-sheet-action",
    val title: String = "sheet-title",
    val searchField: String = "sheet-search-field",
    val searchClear: String = "btn-sheet-search-clear",
    val list: String = "sheet-list",
    val refresh: String = "sheet-pull-refresh",
    val sectionBox: String = "sheet-section-box",
    val skeleton: String = "sheet-skeleton",
    val empty: String = "sheet-empty",
    val failed: String = "sheet-failed",
    val retry: String = "btn-sheet-retry",
    val lastRow: String = "sheet-last-row",
    val lastRowRetry: String = "btn-sheet-last-row-retry",
    val pinned: String = "sheet-pinned",
)

/**
 * The one sheet (`v2-ds-sheets`). A caller names its [kind], its [header] and its rows; height, handle, surface, distances
 * and states come from here, and every number from [PocketIonPopupSpec].
 *
 * It is a window of its own, so whatever belongs to it is composed inside it: a `BackHandler` in [page], a question in
 * [dialogs].
 *
 * @param onDismiss it was closed: Back, a swipe down or a tap outside.
 * @param modifier for the content, a test tag for example. Not for its height.
 * @param isDirty something was typed: no swipe and no tap outside closes it any more. Back does, without asking.
 * @param lastRow under the rows, only with [SheetContentState.Content].
 * @param onRefresh for a list from the computer: it can be pulled. The ring goes when it returns; how it ended is said by
 *   [lastRow].
 * @param page what was opened inside: it takes the place of header, list and [pinned]. A sheet never opens a sheet. What it
 *   shows is a [PocketIonSheetPage].
 * @param pinned one button, or one box with a switch: a [PocketIonListRow] with [PocketIonSegmentedPosition.SINGLE]. It stays
 *   at the lower end of what is visible.
 * @param dialogs questions about what is in the sheet. They stay whatever happens to the row they are about.
 */
@Composable
fun PocketIonModalSheet(
    kind: SheetKind,
    header: SheetHeader,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    action: SheetAction? = null,
    state: SheetContentState = SheetContentState.Content,
    isDirty: Boolean = false,
    skeleton: SheetSkeleton = SheetSkeleton(),
    lastRow: SheetLastRow? = null,
    tags: SheetTags = SheetTags(),
    onRefresh: (suspend () -> Unit)? = null,
    page: (@Composable () -> Unit)? = null,
    pinned: (@Composable () -> Unit)? = null,
    dialogs: (@Composable () -> Unit)? = null,
    content: SheetListScope.() -> Unit,
) {
    val place = rememberSheetPlace(opensAtHalf = kind == SheetKind.List)
    var fieldHasFocus by remember { mutableStateOf(false) }
    if (kind == SheetKind.List) {
        OpenFullWhen(place, page != null || fieldHasFocus)
    }
    PocketIonSheetFrame(
        onDismiss = onDismiss,
        place = place,
        showsHandle = kind.hasHandle,
        closesByTouch = !isDirty,
        handleTag = tags.handle,
    ) {
        val shown = rememberShownState(state)
        val listState = rememberLazyListState()
        val isSearching = header is SheetHeader.Search && (fieldHasFocus || header.query.isNotEmpty())
        val height = rememberSheetHeight(
            place = place,
            kind = kind,
            shown = shown,
            isFull = page != null || (kind == SheetKind.List && isSearching),
        )
        val title = header.spokenTitle
        dialogs?.invoke()
        Column(
            modifier = modifier
                .fillMaxWidth()
                .then(height.modifier)
                .then(if (page == null) Modifier.semantics { paneTitle = title } else Modifier),
        ) {
            CompositionLocalProvider(LocalSheetSurroundings provides SheetSurroundings(place, kind.hasHandle)) {
                SheetPages(page = page) {
                    SheetParts(
                        header = header,
                        action = action,
                        shown = shown,
                        listState = listState,
                        skeleton = skeleton,
                        lastRow = lastRow,
                        tags = tags,
                        bodyFills = height.bodyFills,
                        onFieldFocus = { fieldHasFocus = it },
                        onRefresh = onRefresh,
                        pinned = pinned,
                        modifier = height.modifier,
                        content = content,
                    )
                }
            }
        }
    }
}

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
    SheetParts(
        header = header,
        action = action,
        shown = rememberShownState(state),
        listState = key(listKey) { rememberLazyListState() },
        skeleton = skeleton,
        lastRow = lastRow,
        tags = tags,
        bodyFills = true,
        onFieldFocus = {},
        onRefresh = null,
        pinned = pinned,
        modifier = modifier.fillMaxHeight().semantics { paneTitle = title },
        content = content,
    )
}

/** What a page has to know about the sheet it is in. */
@Immutable
private data class SheetSurroundings(val place: SheetPlace, val hasHandle: Boolean)

private val LocalSheetSurroundings = staticCompositionLocalOf<SheetSurroundings> { error("A sheet's page is only shown in a sheet") }

/** Header, body and what is pinned. */
@Composable
private fun SheetParts(
    header: SheetHeader,
    action: SheetAction?,
    shown: SheetContentState,
    listState: LazyListState,
    skeleton: SheetSkeleton,
    lastRow: SheetLastRow?,
    tags: SheetTags,
    bodyFills: Boolean,
    onFieldFocus: (Boolean) -> Unit,
    onRefresh: (suspend () -> Unit)?,
    pinned: (@Composable () -> Unit)?,
    modifier: Modifier,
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
                    place = place,
                    skeleton = skeleton,
                    loadingWhat = skeleton.what ?: header.spokenWhat,
                    lastRow = lastRow,
                    hasPinned = pinned != null,
                    tags = tags,
                    onRefresh = onRefresh,
                    content = content,
                )
            }
        }
        if (pinned != null) SheetPinned(place, tags.pinned, pinned)
    }
}

private val SheetHeader.onBack: (() -> Unit)?
    get() = when (this) {
        is SheetHeader.Title -> onBack
        is SheetHeader.Search -> onBack
    }

private val SheetHeader.spokenTitle: String
    get() = when (this) {
        is SheetHeader.Title -> title
        is SheetHeader.Search -> placeholder
    }

/** "Loading artifacts": the title in the middle of a sentence. A placeholder isn't a name, so a search says only "Loading". */
private val SheetHeader.spokenWhat: String
    get() = if (this is SheetHeader.Title) title.lowercase() else ""

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun OpenFullWhen(place: SheetPlace, isFull: Boolean) {
    LaunchedEffect(place, isFull) {
        if (!isFull) return@LaunchedEffect
        // Material opens it first; before that there is no place to go to.
        snapshotFlow { place.state.targetValue }.first { it != SheetValue.Hidden }
        place.state.expand()
    }
}

private class SheetHeight(val modifier: Modifier, val bodyFills: Boolean)

/**
 * How high the content is made; Material does the rest.
 *
 * A list keeps the full height behind grey rows, a message and a search, so it stands at half, can be pulled up, and
 * doesn't move when one takes the place of the other. With few rows it is only as high as they are, but doesn't fall
 * under the half it stood at, also when a section of it closes. A short sheet shows a message as high as its grey rows
 * were, and at least half the screen.
 */
@Composable
private fun rememberSheetHeight(place: SheetPlace, kind: SheetKind, shown: SheetContentState, isFull: Boolean): SheetHeight {
    val hasMessage = shown is SheetContentState.Empty || shown is SheetContentState.Failed
    val fills = isFull || kind == SheetKind.Form ||
        (kind == SheetKind.List && shown !is SheetContentState.Content)
    val memory = remember { SheetHeightMemory() }
    if (fills) memory.tallest = Int.MAX_VALUE
    val handle = with(LocalDensity.current) { sheetHandleRoom().roundToPx() }
    return when {
        fills -> SheetHeight(Modifier.fillMaxHeight(), bodyFills = true)
        kind == SheetKind.Short && hasMessage -> SheetHeight(
            Modifier.standsAt(isExact = true) { memory.loadingHeight.coerceAtLeast(place.fullHeight / 2 - handle) },
            bodyFills = true,
        )
        kind == SheetKind.Short && shown is SheetContentState.Loading ->
            SheetHeight(Modifier.onSizeChanged { memory.loadingHeight = it.height }, bodyFills = false)
        kind == SheetKind.List -> SheetHeight(
            Modifier.standsAt(isExact = false, onMeasured = { memory.tallest = maxOf(memory.tallest, it) }) {
                minOf(memory.tallest, place.fullHeight / 2 - handle)
            },
            bodyFills = false,
        )
        else -> SheetHeight(Modifier, bodyFills = false)
    }
}

/** Not state: what it remembers only matters for the next height. */
private class SheetHeightMemory {
    /** A list's. Behind grey rows and in a search it had all there is. */
    var tallest = 0
    var loadingHeight = 0
}

/** Read while measuring, because the room a sheet has changes with every frame of the keyboard. */
private fun Modifier.standsAt(
    isExact: Boolean,
    onMeasured: (Int) -> Unit = {},
    height: () -> Int,
): Modifier = layout { measurable, constraints ->
    val least = height().coerceIn(constraints.minHeight, constraints.maxHeight)
    val placeable = measurable.measure(
        constraints.copy(minHeight = least, maxHeight = if (isExact) least else constraints.maxHeight),
    )
    onMeasured(placeable.height)
    layout(placeable.width, placeable.height) { placeable.place(0, 0) }
}

/** The list, or what was opened from it. The list keeps its place while the page is open. */
@Composable
private fun SheetPages(page: (@Composable () -> Unit)?, list: @Composable () -> Unit) {
    val style = LocalPocketIonStyle.current
    val slide = with(LocalDensity.current) { AntigravityMotion.Navigation.SharedAxisOffset.roundToPx() }
    // The page that leaves is still drawn when the caller has already forgotten it.
    var lastPage by remember { mutableStateOf(page) }
    if (page != null) lastPage = page
    AnimatedContent(
        targetState = page != null,
        transitionSpec = {
            AntigravityMotion.Navigation.sharedAxisXTransition(
                forward = targetState,
                slideOffsetPx = slide,
                reducedMotion = style.reducedMotion,
            )
        },
        label = "sheet-page",
    ) { showsPage ->
        if (showsPage) Box(modifier = Modifier.fillMaxSize()) { lastPage?.invoke() } else list()
    }
}
