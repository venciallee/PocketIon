package dev.antigravity.android.core.ui.components

import androidx.compose.animation.Crossfade
import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.wholeLines
import dev.antigravity.shared.model.UeSpec
import dev.antigravity.shared.model.UeWords
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * What a sheet shows now, as on a page: an answer that comes within `Wait.show` never meets grey rows. Until then what was
 * there stays, and at the first opening nothing shows: that is `null`. Grey rows that were seen stay for at least half a
 * second, so that they don't flash.
 *
 * After Retry there are none: the message stays, with a ring in its button, until the answer.
 */
@Composable
internal fun rememberShownState(state: SheetContentState): SheetContentState? {
    val isLoadingNow = state is SheetContentState.Loading
    val isLoading by rememberUpdatedState(isLoadingNow)
    var areGreyRowsDue by remember { mutableStateOf(false) }
    var areGreyRowsHeld by remember { mutableStateOf(false) }
    var retried by remember { mutableStateOf<SheetContentState.Failed?>(null) }
    var needsLoadingWatcher by remember { mutableStateOf(isLoadingNow) }
    if (isLoadingNow && !needsLoadingWatcher) {
        needsLoadingWatcher = true
    }
    val before = remember { ShownBefore() }
    if (retried != null) {
        LaunchedEffect(retried) {
            // The list may start to load a moment after the tap.
            withTimeoutOrNull(UeSpec.Wait.HOLD) { snapshotFlow { isLoading }.first { it } }
            snapshotFlow { isLoading }.first { !it }
            retried = null
        }
    }
    if (needsLoadingWatcher) {
        LaunchedEffect(Unit) {
            val waits = snapshotFlow { isLoading && retried == null }
            while (true) {
                waits.first { it }
                val cameSoon = withTimeoutOrNull(UeSpec.Wait.SHOW) { waits.first { !it } } != null
                if (cameSoon) continue
                areGreyRowsDue = true
                areGreyRowsHeld = true
                delay(UeSpec.Wait.HOLD)
                areGreyRowsHeld = false
                waits.first { !it }
                areGreyRowsDue = false
            }
        }
    }
    val stays = retried
    val shown = when {
        stays != null && isLoadingNow -> stays.copy(isRetrying = true)
        areGreyRowsHeld || (areGreyRowsDue && isLoadingNow) -> SheetContentState.Loading
        isLoadingNow -> before.state
        state is SheetContentState.Failed -> state.copy(
            onRetry = {
                retried = state
                state.onRetry()
            },
        )
        else -> state
    }
    before.state = shown.takeUnless { it is SheetContentState.Loading }
    return shown
}

/** Not state: it only matters for the next wait. */
private class ShownBefore {
    var state: SheetContentState? = null
    var hasValue: Boolean = false
}

/** Everything between a sheet's header and what is pinned. */
@OptIn(ExperimentalAnimationApi::class)
@Composable
internal fun SheetBody(
    /** `null`: nothing yet, see [rememberShownState]. */
    shown: SheetContentState?,
    listState: LazyListState?,
    preferStaticList: Boolean,
    place: SheetPlace,
    skeleton: SheetSkeleton,
    loadingWhat: String,
    lastRow: SheetLastRow?,
    hasPinned: Boolean,
    /** The sheet gives the body all the room there is. Without that it is as high as what is in it. */
    fills: Boolean,
    tags: SheetTags,
    onRefresh: (suspend () -> Unit)?,
    content: SheetListScope.() -> Unit,
) {
    val lastShown = remember { ShownBefore() }
    var usesCrossfade by remember { mutableStateOf(false) }
    if (!usesCrossfade) {
        val prev = lastShown.state
        val kindChanged = lastShown.hasValue && shown?.let { it::class } != prev?.let { it::class }
        if (kindChanged && !(prev == null && shown !is SheetContentState.Loading)) {
            usesCrossfade = true
        } else {
            lastShown.state = shown
            lastShown.hasValue = true
        }
    }
    if (!usesCrossfade) {
        SheetBodyContent(
            target = shown,
            listState = listState,
            preferStaticList = preferStaticList,
            place = place,
            skeleton = skeleton,
            loadingWhat = loadingWhat,
            lastRow = lastRow,
            hasPinned = hasPinned,
            fills = fills,
            tags = tags,
            onRefresh = onRefresh,
            content = content,
        )
        return
    }
    val transitionState = remember { MutableTransitionState(lastShown.state) }
    transitionState.targetState = shown
    val transition = rememberTransition(transitionState, label = "sheet-state")
    val isQuickAnswer = transition.currentState == null && shown !is SheetContentState.Loading
    transition.Crossfade(
        // An answer that is there before the grey rows has nothing to fade from.
        animationSpec = if (isQuickAnswer) snap() else SheetBodyFadeSpec,
        // Only another kind of content fades. New words in the same message, or a new Retry, don't.
        contentKey = { state -> state?.let { it::class } },
    ) { target ->
        SheetBodyContent(
            target = target,
            listState = listState,
            preferStaticList = preferStaticList,
            place = place,
            skeleton = skeleton,
            loadingWhat = loadingWhat,
            lastRow = lastRow,
            hasPinned = hasPinned,
            fills = fills,
            tags = tags,
            onRefresh = onRefresh,
            content = content,
        )
    }
}

@Composable
private fun SheetBodyContent(
    target: SheetContentState?,
    listState: LazyListState?,
    preferStaticList: Boolean,
    place: SheetPlace,
    skeleton: SheetSkeleton,
    loadingWhat: String,
    lastRow: SheetLastRow?,
    hasPinned: Boolean,
    fills: Boolean,
    tags: SheetTags,
    onRefresh: (suspend () -> Unit)?,
    content: SheetListScope.() -> Unit,
) {
    when (target) {
        // The grey rows have their room already, so the sheet doesn't move when they come.
        null -> if (!fills) SheetSkeletonRows(skeleton, loadingWhat, tags, isSeen = false)
        is SheetContentState.Loading -> SheetSkeletonRows(skeleton, loadingWhat, tags)
        is SheetContentState.Content -> if (onRefresh == null) {
            SheetRowsList(listState, preferStaticList, lastRow, hasPinned, tags, content)
        } else {
            PulledSheetRows(onRefresh, tags) {
                SheetRowsList(listState, preferStaticList = false, lastRow, hasPinned, tags, content)
            }
        }
        is SheetContentState.Empty -> SheetMessage(place, target.title, target.message, tags.empty) {
            target.action?.let { SheetMessageButton(it, tags.emptyAction) }
        }
        is SheetContentState.Failed -> SheetMessage(place, target.title, target.message, tags.failed) {
            val wayOut = SheetAction(
                text = wayOutText(target.signIn),
                isLoading = target.isRetrying,
                onClick = target.signIn ?: target.onRetry,
            )
            SheetMessageButton(wayOut, tags.retry)
        }
    }
}

private val SheetBodyFadeSpec = tween<Float>(PocketIonPopupSpec.contentFade)

/** The ring lies over the rows, as on a page. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PulledSheetRows(onRefresh: suspend () -> Unit, tags: SheetTags, rows: @Composable () -> Unit) {
    val scope = rememberCoroutineScope()
    val pullState = rememberPullToRefreshState()
    var isRefreshing by remember { mutableStateOf(false) }
    PullToRefreshBox(
        isRefreshing = isRefreshing,
        onRefresh = {
            if (!isRefreshing) {
                scope.launch(start = CoroutineStart.UNDISPATCHED) {
                    isRefreshing = true
                    try {
                        onRefresh()
                    } finally {
                        isRefreshing = false
                    }
                }
            }
        },
        state = pullState,
        indicator = {
            AntigravityPullToRefreshIndicator(
                state = pullState,
                isRefreshing = isRefreshing,
                modifier = Modifier.align(Alignment.TopCenter),
            )
        },
        modifier = Modifier.fillMaxWidth().testTag(tags.refresh),
    ) { rows() }
}

@Composable
private fun SheetRowsList(
    state: LazyListState?,
    preferStaticList: Boolean,
    lastRow: SheetLastRow?,
    hasPinned: Boolean,
    tags: SheetTags,
    content: SheetListScope.() -> Unit,
) {
    val built = SheetListScope().apply(content)
    if (preferStaticList && state == null && built.canUseStaticColumn) {
        val top = PocketIonPopupSpec.underHeader / 2
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .testTag(tags.list)
                .drawnFrom(top)
                .verticalScroll(rememberScrollState())
                .then(if (hasPinned) Modifier else Modifier.navigationBarsPadding())
                .padding(
                    top = top,
                    bottom = if (hasPinned) PocketIonPopupSpec.pinnedFade else PocketIonPopupSpec.pinnedBottom,
                ),
        ) {
            built.EmitToColumn(boxTag = tags.sectionBox)
            if (lastRow != null) {
                SheetLastRowView(lastRow, tags)
            }
        }
        return
    }
    val resolvedState = state ?: rememberLazyListState()
    val bottom = if (hasPinned) {
        // The last row can be scrolled out from under the fade.
        PocketIonPopupSpec.pinnedFade
    } else {
        PocketIonPopupSpec.pinnedBottom + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    }
    LazyColumn(
        state = resolvedState,
        contentPadding = PaddingValues(top = PocketIonPopupSpec.underHeader / 2, bottom = bottom),
        modifier = Modifier.fillMaxWidth().testTag(tags.list).drawnFrom(PocketIonPopupSpec.underHeader / 2),
    ) {
        built.emitTo(this, boxTag = tags.sectionBox)
        if (lastRow != null) {
            item(key = "sheet-last-row", contentType = "last-row") { SheetLastRowView(lastRow, tags) }
        }
    }
}

/** Rows that scroll away end where the first one began, not half of that room under the header. All of it still takes a touch. */
private fun Modifier.drawnFrom(top: Dp): Modifier = drawWithContent {
    clipRect(top = top.roundToPx().toFloat()) { this@drawWithContent.drawContent() }
}

@Composable
private fun SheetLastRowView(row: SheetLastRow, tags: SheetTags) {
    val style = LocalPocketIonStyle.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = PocketIonPopupSpec.edge)
            .heightIn(min = style.spacing.streamCardMinHeight)
            .padding(horizontal = style.spacing.s16)
            .testTag(tags.lastRow),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(style.spacing.s12, Alignment.CenterHorizontally),
    ) {
        when (row) {
            is SheetLastRow.Loading -> {
                val spoken = UeWords.loading("", LocalAppLanguage.current).trim()
                PocketIonBrandRingSpinner(
                    size = UeSpec.Ring.ROW.dp,
                    tint = style.colors.inkSecondary,
                    label = spoken,
                )
            }
            is SheetLastRow.Note -> LastRowWords(row.text, TextAlign.Center)
            is SheetLastRow.Failed -> {
                LastRowWords(row.text, TextAlign.Start, Modifier.weight(1f))
                RetryInRow(row.onRetry, tags.lastRowRetry, signIn = row.signIn)
            }
        }
    }
}

/** What went wrong while the rows stay, and Retry at the right. For the top of a list whose last row is far away. */
@Composable
fun SheetFailedLine(
    text: String,
    onRetry: () -> Unit,
    retryTag: String,
    modifier: Modifier = Modifier,
    isRetrying: Boolean = false,
    /** As in [SheetContentState.Failed]. */
    signIn: (() -> Unit)? = null,
) {
    val spacing = LocalPocketIonStyle.current.spacing
    Row(
        modifier = modifier.fillMaxWidth().heightIn(min = spacing.streamCardMinHeight).padding(horizontal = spacing.s16),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.s12),
    ) {
        LastRowWords(text, TextAlign.Start, Modifier.weight(1f))
        RetryInRow(onRetry, retryTag, isRetrying, signIn)
    }
}

@Composable
private fun wayOutText(signIn: (() -> Unit)?): String {
    val language = LocalAppLanguage.current
    return if (signIn != null) UeWords.signInToGoogle(language) else UeWords.retry(language)
}

@Composable
private fun RetryInRow(
    onRetry: () -> Unit,
    tag: String,
    isRetrying: Boolean = false,
    signIn: (() -> Unit)? = null,
) = PocketIonInkButton(
    text = wayOutText(signIn),
    onClick = signIn ?: onRetry,
    size = PocketIonButtonSize.SMALL_40,
    isLoading = isRetrying,
    modifier = Modifier.testTag(tag),
)

@Composable
private fun LastRowWords(text: String, align: TextAlign, modifier: Modifier = Modifier) {
    val style = LocalPocketIonStyle.current
    Text(
        text = text,
        style = style.typography.bodyMedium.wholeLines(),
        color = style.colors.inkSecondary,
        textAlign = align,
        modifier = modifier.semantics { liveRegion = LiveRegionMode.Polite },
    )
}

/** Grey rows, where the real ones will be. */
@Composable
private fun SheetSkeletonRows(skeleton: SheetSkeleton, what: String, tags: SheetTags, isSeen: Boolean = true) {
    val style = LocalPocketIonStyle.current
    val spacing = style.spacing
    // The rows are silent, so the title that is already there is said with them.
    val spoken = listOfNotNull(skeleton.titleText, UeWords.loading(what, LocalAppLanguage.current).trim()).joinToString(", ")
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clipToBounds()
            // As long as its rows, whatever room there is; it isn't there to be scrolled.
            .verticalScroll(rememberScrollState(), enabled = false)
            .navigationBarsPadding()
            .padding(top = PocketIonPopupSpec.underHeader / 2, bottom = PocketIonPopupSpec.pinnedBottom)
            .alpha(if (isSeen) 1f else 0f)
            .clearAndSetSemantics {
                if (isSeen) {
                    contentDescription = spoken
                    testTag = tags.skeleton
                }
            },
    ) {
        if (skeleton.tabs) {
            Row(
                modifier = Modifier.padding(horizontal = PocketIonPopupSpec.edge),
                horizontalArrangement = Arrangement.spacedBy(spacing.s8),
            ) {
                repeat(SKELETON_TABS) {
                    PocketIonSkeletonBox(
                        modifier = Modifier.size(width = style.metrics.filterPillHeight * 2, height = style.metrics.filterPillHeight),
                        cornerRadius = style.radii.chip,
                    )
                }
            }
        }
        val above = if (skeleton.tabs) PocketIonPopupSpec.section else NoGap
        if (skeleton.titleText != null) {
            SheetSectionTitle(skeleton.titleText, above = above)
        } else if (skeleton.sectionTitle) {
            Box(
                // As high as the title that comes here.
                modifier = Modifier
                    .padding(top = above, bottom = PocketIonPopupSpec.underTitle)
                    .padding(horizontal = PocketIonPopupSpec.edge)
                    .height(spacing.s20),
                contentAlignment = Alignment.CenterStart,
            ) {
                PocketIonSkeletonBox(
                    modifier = Modifier.size(width = PocketIonPopupSpec.greyTitle, height = spacing.s12),
                    cornerRadius = spacing.s10 / 2,
                )
            }
        }
        repeat(PocketIonPopupSpec.skeletonRows) { index ->
            SheetBoxRow(
                position = PocketIonSegmentedPosition.forIndex(index, PocketIonPopupSpec.skeletonRows),
                above = when {
                    index > 0 -> spacing.androidSegmentedRowGap
                    skeleton.sectionTitle || skeleton.titleText != null -> NoGap
                    else -> above
                },
                tag = tags.sectionBox,
            ) {
                PocketIonSkeletonRow(
                    showsIcon = skeleton.showsIcon,
                    showsSecondLine = skeleton.showsSecondLine,
                    index = index,
                )
            }
        }
    }
}

/** Empty or failed, in the middle of what is visible of the sheet. */
@Composable
private fun SheetMessage(
    place: SheetPlace,
    title: String,
    message: String?,
    tag: String,
    button: @Composable () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(top = PocketIonPopupSpec.underHeader / 2)
            // Half of the sheet may be under the screen: the middle is that of the other half.
            .graphicsLayer { translationY = -place.hiddenHeight / 2 },
        contentAlignment = Alignment.Center,
    ) {
        PlainStateMessage(
            title = title,
            message = message,
            button = button,
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .padding(horizontal = PocketIonPopupSpec.edge)
                // A little above the middle, where the eye looks for it.
                .padding(bottom = PocketIonPopupSpec.headerHeight + LocalPocketIonStyle.current.spacing.s12)
                .testTag(tag),
        )
    }
}

@Composable
internal fun SheetMessageButton(action: SheetAction, tag: String) = PocketIonInkButton(
    text = action.text,
    onClick = action.onClick,
    enabled = action.enabled,
    isLoading = action.isLoading,
    workingLabel = action.workingLabel,
    modifier = Modifier.padding(top = LocalPocketIonStyle.current.spacing.s16).testTag(tag),
)

/** What stays at the lower end of what is visible, over the list, which fades out above it. */
@Composable
internal fun SheetPinned(place: SheetPlace, tag: String, content: @Composable () -> Unit) {
    val containerColor = LocalPocketIonStyle.current.colors.surfaceSheetContainer
    val fade = PocketIonPopupSpec.pinnedFade
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer { translationY = -place.hiddenHeight }
            .semantics { isTraversalGroup = true }
            .testTag(tag)
            .drawWithCache {
                val height = fade.toPx()
                val brush = Brush.verticalGradient(
                    colors = listOf(containerColor.copy(alpha = 0f), containerColor),
                    startY = -height,
                    endY = 0f,
                )
                onDrawBehind {
                    drawRect(
                        brush = brush,
                        topLeft = Offset(0f, -height),
                        size = Size(size.width, height),
                    )
                }
            }
            .background(containerColor)
            .navigationBarsPadding()
            .padding(horizontal = PocketIonPopupSpec.edge)
            .padding(top = PocketIonPopupSpec.pinnedTop, bottom = PocketIonPopupSpec.pinnedBottom),
    ) { content() }
}

private const val SKELETON_TABS = 3
private val NoGap = 0.dp

/** [PocketIonStateCard] in a sheet: straight on it, without card and icon. */
@Composable
internal fun PlainStateMessage(title: String, message: String?, button: @Composable () -> Unit, modifier: Modifier) {
    val style = LocalPocketIonStyle.current
    val spacing = style.spacing
    Column(
        modifier = modifier.fillMaxWidth().padding(horizontal = spacing.s16),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // It takes the place of grey rows, which said nothing: read it out, title and line as one.
        Column(
            modifier = Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = title,
                style = style.typography.titleMedium.wholeLines(),
                color = style.colors.inkReading,
                textAlign = TextAlign.Center,
            )
            if (!message.isNullOrBlank()) {
                Text(
                    text = message,
                    style = style.typography.bodyMedium.wholeLines(),
                    color = style.colors.inkSecondary,
                    textAlign = TextAlign.Center,
                )
            }
        }
        button()
    }
}
