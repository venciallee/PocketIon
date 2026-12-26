package dev.antigravity.android.core.ui.components

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.animate
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import dev.antigravity.android.core.ui.icons.ReplyGlyphs
import dev.antigravity.android.core.ui.motion.AntigravityMotion
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.shared.model.UeSpec
import dev.antigravity.shared.model.UeWords
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val BarHeight = 64.dp

/** How far the page has to be pulled down to close. */
private val PullToCloseDistance = 96.dp

/** In a second. */
private val PullToCloseVelocity = 600.dp

/**
 * Everything that is opened full screen: a table, a diagram, a file, a picture, a long text, a command's output.
 *
 * Close is on the left, what it is next to it, Share on the right with [actions] before it and [menu] after it. Back and a
 * pull down close it: by the bar, or by the page itself while it is at its top. What moves or zooms on its own, a picture
 * or a diagram, has only the bar. The toast shows in here, because this is a window of its own that covers the app's. It
 * grows out of what was tapped and shrinks back, see [PocketIonFullScreenZoomContainer].
 *
 * @param sourceBoundsInRoot where the tapped card is, if that is known; otherwise it grows out of the middle.
 * @param dark white on black in either theme, for pictures.
 * @param content gets the room the bars take, so it can scroll or zoom beneath them.
 */
@Composable
fun PocketIonFullScreenFrame(
    title: String,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    closeTag: String = "reply-full-screen-close",
    titleTag: String? = null,
    containerTag: String? = null,
    onShare: (() -> Unit)? = null,
    shareTag: String? = null,
    isShareEnabled: Boolean = true,
    sourceBoundsInRoot: Rect? = null,
    dark: Boolean = false,
    containerColor: Color = if (dark) Color.Black else LocalPocketIonStyle.current.colors.canvasObsidian,
    actions: @Composable RowScope.() -> Unit = {},
    menu: @Composable () -> Unit = {},
    bottomBar: (@Composable RowScope.() -> Unit)? = null,
    content: @Composable (PaddingValues) -> Unit,
) {
    val style = LocalPocketIonStyle.current
    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        DarkSystemBarIcons(isOn = !dark && !style.colors.isDark)
        PocketIonFullScreenZoomContainer(
            transitionKey = Unit,
            onDismiss = onClose,
            sourceBoundsInRoot = sourceBoundsInRoot,
        ) { closeWithTransition ->
            val pull = rememberFramePull(onClose = closeWithTransition)
            Scaffold(
                modifier = modifier
                    .fillMaxSize()
                    .graphicsLayer { translationY = pull.offset }
                    .pullDownFromTheTop(pull)
                    .testTagIfAny(containerTag),
                containerColor = containerColor,
                contentColor = if (dark) Color.White else style.colors.inkReading,
                contentWindowInsets = WindowInsets.navigationBars,
                topBar = {
                    FrameBar(
                        title = title,
                        subtitle = subtitle,
                        titleTag = titleTag,
                        subtitleColor = if (dark) Color.White.copy(alpha = 0.62f) else style.colors.inkSecondary,
                        modifier = Modifier.pullDown(pull),
                        close = {
                            PocketIonFrameButton(
                                icon = ReplyGlyphs.Close,
                                label = UeWords.close(LocalAppLanguage.current),
                                onClick = closeWithTransition,
                                modifier = Modifier.testTag(closeTag),
                            )
                        },
                        actions = {
                            actions()
                            if (onShare != null) {
                                PocketIonFrameButton(
                                    icon = ReplyGlyphs.Share,
                                    label = tr("Share", "分享"),
                                    onClick = onShare,
                                    enabled = isShareEnabled,
                                    modifier = Modifier.testTagIfAny(shareTag),
                                )
                            }
                            menu()
                        },
                    )
                },
                bottomBar = { if (bottomBar != null) FrameBottomBar(bottomBar) },
                snackbarHost = { PocketIonSnackbarHost(modifier = Modifier.padding(UeSpec.Distance.EDGE.dp)) },
                content = content,
            )
        }
    }
}

/** A round button in the bar of a [PocketIonFullScreenFrame], 48 to touch. */
@Composable
fun PocketIonFrameButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    tint: Color = LocalContentColor.current,
) = PocketIonTopBarIconButton(
    icon = icon,
    contentDescription = label,
    onClick = onClick,
    modifier = modifier,
    enabled = enabled,
    tint = tint,
    iconSize = UeSpec.Icon.BAR.dp,
)

/** Copy, and for as long as a toast would stay a tick. */
@Composable
fun PocketIonFrameCopyButton(onCopy: () -> Unit, modifier: Modifier = Modifier) {
    var copies by remember { mutableIntStateOf(0) }
    var isDone by remember { mutableStateOf(false) }
    LaunchedEffect(copies) {
        if (copies == 0) return@LaunchedEffect
        isDone = true
        delay(UeSpec.Toast.PLAIN)
        isDone = false
    }
    PocketIonFrameButton(
        icon = if (isDone) ReplyGlyphs.Check else ReplyGlyphs.Copy,
        label = if (isDone) tr("Copied", "已复制") else tr("Copy", "复制"),
        tint = if (isDone) LocalPocketIonStyle.current.colors.slotEmeraldText else LocalContentColor.current,
        onClick = {
            onCopy()
            copies += 1
        },
        modifier = modifier,
    )
}

@Composable
private fun FrameBar(
    title: String,
    subtitle: String?,
    titleTag: String?,
    subtitleColor: Color,
    modifier: Modifier,
    close: @Composable () -> Unit,
    actions: @Composable RowScope.() -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val type = style.reply
    Row(
        modifier = modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .defaultMinSize(minHeight = BarHeight)
            .padding(horizontal = style.spacing.s4),
        horizontalArrangement = Arrangement.spacedBy(style.spacing.s4),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        close()
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = type.barTitle,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .semantics { heading() }
                    .testTagIfAny(titleTag),
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = type.barSubtitle,
                    color = subtitleColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        actions()
    }
}

@Composable
private fun FrameBottomBar(content: @Composable RowScope.() -> Unit) {
    val style = LocalPocketIonStyle.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(style.colors.surfaceElevated)
            .navigationBarsPadding()
            .heightIn(min = BarHeight)
            .padding(horizontal = UeSpec.Distance.EDGE.dp, vertical = style.spacing.s8),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceEvenly,
        content = content,
    )
}

/** The page follows the finger that pulls it down, and closes when it was pulled far or fast enough. */
@Stable
private class FramePull(
    private val farEnough: Float,
    private val fastEnough: Float,
    private val settle: AnimationSpec<Float>,
    private val scope: CoroutineScope,
    private val onClose: () -> Unit,
) {
    var offset by mutableFloatStateOf(0f)
        private set
    private var settling: Job? = null

    /** Moves the page by [delta], but not above its place, and returns how far it moved. */
    fun by(delta: Float): Float {
        settling?.cancel()
        val moved = (offset + delta).coerceAtLeast(0f) - offset
        offset += moved
        return moved
    }

    fun release(velocity: Float) {
        if (offset > farEnough || (offset > 0f && velocity > fastEnough)) {
            onClose()
        } else {
            settling = scope.launch { animate(offset, 0f, animationSpec = settle) { value, _ -> offset = value } }
        }
    }
}

@Composable
private fun rememberFramePull(onClose: () -> Unit): FramePull {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val reducedMotion = LocalPocketIonStyle.current.reducedMotion
    val currentOnClose by rememberUpdatedState(onClose)
    return remember(scope, density, reducedMotion) {
        FramePull(
            farEnough = with(density) { PullToCloseDistance.toPx() },
            fastEnough = with(density) { PullToCloseVelocity.toPx() },
            settle = AntigravityMotion.Springs.defaultSpatial(reducedMotion = reducedMotion),
            scope = scope,
            onClose = { currentOnClose() },
        )
    }
}

@Composable
private fun Modifier.pullDown(pull: FramePull): Modifier = draggable(
    orientation = Orientation.Vertical,
    state = rememberDraggableState { pull.by(it) },
    onDragStopped = { pull.release(it) },
)

/** Pulls with what a scrolling page leaves over, if the finger came down while the page was at its top. */
@Composable
private fun Modifier.pullDownFromTheTop(pull: FramePull): Modifier {
    val connection = remember(pull) { FramePullConnection(pull) }
    return pointerInput(connection) {
        awaitPointerEventScope {
            while (true) {
                connection.isTouched = awaitPointerEvent(PointerEventPass.Initial).changes.any { it.pressed }
            }
        }
    }.nestedScroll(connection)
}

private class FramePullConnection(private val pull: FramePull) : NestedScrollConnection {
    /** A mouse wheel and TalkBack scroll too, but they never let go. */
    var isTouched = false
        set(value) {
            if (value && !field) hasScrolled = false
            field = value
        }

    /** Since the finger came down. A reader who scrolls up in one go stays on the page. */
    private var hasScrolled = false

    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset =
        if (pull.offset > 0f && available.y < 0f) Offset(0f, pull.by(available.y)) else Offset.Zero

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        if (consumed.y != 0f) hasScrolled = true
        val canPull = isTouched && !hasScrolled && source == NestedScrollSource.UserInput
        return if (canPull && available.y > 0f) Offset(0f, pull.by(available.y)) else Offset.Zero
    }

    override suspend fun onPreFling(available: Velocity): Velocity {
        if (pull.offset == 0f) return Velocity.Zero
        pull.release(available.y)
        return available
    }
}

/** The window's own clock and battery, dark on a light page. */
@Composable
private fun DarkSystemBarIcons(isOn: Boolean) {
    val view = LocalView.current
    SideEffect {
        val window = (view.parent as? DialogWindowProvider)?.window ?: return@SideEffect
        WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = isOn
            isAppearanceLightNavigationBars = isOn
        }
    }
}

private fun Modifier.testTagIfAny(tag: String?): Modifier = if (tag != null) testTag(tag) else this
