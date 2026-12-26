package dev.antigravity.android.core.ui.components

import androidx.compose.animation.core.Animatable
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
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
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
import kotlinx.coroutines.launch

private val BarHeight = 64.dp

/** How far the bar has to be pulled down for the page to close. */
private val PullToCloseDistance = 96.dp

/** In a second. */
private val PullToCloseVelocity = 600.dp

/**
 * Everything that is opened full screen: a table, a diagram, a file, a picture, a long text, a command's output.
 *
 * Close is on the left, what it is next to it, Share on the right with [actions] before it and [menu] after it. Back and
 * pulling the bar down close it; only the bar is pulled, so the page below scrolls and zooms on its own. The toast shows
 * in here, because this is a window of its own that covers the app's. It grows out of what was tapped and shrinks back,
 * see [PocketIonFullScreenZoomContainer].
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
    val pull = remember { Animatable(0f) }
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
            Scaffold(
                modifier = modifier
                    .fillMaxSize()
                    .graphicsLayer { translationY = pull.value }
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
                        modifier = Modifier.pullToClose(pull, closeWithTransition),
                        close = {
                            PocketIonFrameButton(
                                icon = ReplyGlyphs.Close,
                                label = UeWords.close(LocalAppLanguage.current),
                                onClick = closeWithTransition,
                                iconSize = UeSpec.Icon.BAR.dp,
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
    iconSize: Dp = 22.dp,
) = PocketIonTopBarIconButton(
    icon = icon,
    contentDescription = label,
    onClick = onClick,
    modifier = modifier,
    enabled = enabled,
    tint = tint,
    iconSize = iconSize,
)

/** Copy, a tick for as long as [didCopy] is true. */
@Composable
fun PocketIonFrameCopyButton(didCopy: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) = PocketIonFrameButton(
    icon = if (didCopy) ReplyGlyphs.Check else ReplyGlyphs.Copy,
    label = if (didCopy) tr("Copied", "已复制") else tr("Copy", "复制"),
    tint = if (didCopy) LocalPocketIonStyle.current.colors.slotEmeraldText else LocalContentColor.current,
    onClick = onClick,
    modifier = modifier,
)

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

/** The page follows the finger that pulls its bar down, and closes when it was pulled far or fast enough. */
@Composable
private fun Modifier.pullToClose(pull: Animatable<Float, *>, onClose: () -> Unit): Modifier {
    val scope = rememberCoroutineScope()
    val reducedMotion = LocalPocketIonStyle.current.reducedMotion
    val density = LocalDensity.current
    val farEnough = with(density) { PullToCloseDistance.toPx() }
    val fastEnough = with(density) { PullToCloseVelocity.toPx() }
    return draggable(
        orientation = Orientation.Vertical,
        state = rememberDraggableState { delta ->
            scope.launch { pull.snapTo((pull.value + delta).coerceAtLeast(0f)) }
        },
        onDragStopped = { velocity ->
            if (pull.value > farEnough || (pull.value > 0f && velocity > fastEnough)) {
                onClose()
            } else {
                pull.animateTo(0f, AntigravityMotion.Springs.defaultSpatial(reducedMotion = reducedMotion))
            }
        },
    )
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
