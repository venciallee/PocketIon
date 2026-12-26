package dev.antigravity.android.core.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import dev.antigravity.android.core.ui.icons.LineGlyphs
import dev.antigravity.android.core.ui.motion.AntigravityMotion
import dev.antigravity.android.core.ui.motion.withUnscaledMotion
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.shared.model.TopBarPolicy
import kotlinx.coroutines.launch

/**
 * Shared full-screen zoom container transition used across every full-screen document, long-text,
 * HTML/SVG/PDF/video/code embed, wide table, and Mermaid diagram viewer on Android.
 *
 * Animates scale (`0.92 -> 1.0`) + alpha from [sourceBoundsInRoot] (or the one fade
 * when Reduce Motion is active) and routes system Back through the same shrink-out dismissal.
 */
@Composable
fun PocketIonFullScreenZoomContainer(
    transitionKey: Any,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    sourceBoundsInRoot: Rect? = null,
    enableBackHandler: Boolean = true,
    content: @Composable (requestDismiss: () -> Unit) -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val scope = rememberCoroutineScope()
    var isClosing by remember(transitionKey) { mutableStateOf(false) }
    val progress = remember(transitionKey) { Animatable(0f) }
    val durationMs = if (style.reducedMotion) {
        AntigravityMotion.Sheet.REDUCED_MOTION_FADE_MS
    } else {
        AntigravityMotion.Sheet.ANDROID_ENTER_MS
    }

    suspend fun animateTo(target: Float) {
        val spec = tween<Float>(durationMillis = durationMs, easing = FastOutSlowInEasing)
        if (style.reducedMotion) {
            withUnscaledMotion { progress.animateTo(target, spec) }
        } else {
            progress.animateTo(target, spec)
        }
    }

    LaunchedEffect(transitionKey) { animateTo(1f) }

    fun dismissWithTransition() {
        if (isClosing) return
        isClosing = true
        scope.launch {
            animateTo(0f)
            onDismiss()
        }
    }

    if (enableBackHandler) {
        BackHandler(enabled = true) { dismissWithTransition() }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .graphicsLayer {
                val p = progress.value
                alpha = p
                if (!style.reducedMotion) {
                    val baseScale = AntigravityMotion.Sheet.POPOVER_INITIAL_SCALE
                    val scale = baseScale + (1f - baseScale) * p
                    scaleX = scale
                    scaleY = scale
                    if (sourceBoundsInRoot != null && size.width > 0f && size.height > 0f) {
                        val px = (sourceBoundsInRoot.center.x / size.width).coerceIn(0.15f, 0.85f)
                        val py = (sourceBoundsInRoot.center.y / size.height).coerceIn(0.15f, 0.85f)
                        transformOrigin = TransformOrigin(px, py)
                    } else {
                        transformOrigin = TransformOrigin.Center
                    }
                }
            },
    ) {
        content(::dismissWithTransition)
    }
}

/**
 * Single unified full-screen viewer frame shared by artifacts (`RichArtifactViewerSheet`),
 * long-text messages (`LongTextViewerOverlay`), HTML/SVG/PDF/video/code embeds (`EmbedFullScreen`),
 * wide tables (`ReplyTableFullScreen`), and Mermaid diagrams (`MermaidFullScreenDialog`).
 *
 * Provides the Material 3 top bar (`×` Close, title + optional subtitle, optional [topBarActions])
 * and an optional docked `surfaceElevated` bottom bar when [onCopy], [onShare], or [onEdit] is
 * provided. What a viewer shows first starts [TopBarPolicy.contentTop] below the bar.
 */
@Composable
fun PocketIonDocumentViewerFrame(
    title: String,
    subtitle: String?,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    titleOverflow: TextOverflow = TextOverflow.Ellipsis,
    containerColor: Color = LocalPocketIonStyle.current.colors.canvasObsidian,
    didCopy: Boolean = false,
    onCopy: (() -> Unit)? = null,
    onShare: (() -> Unit)? = null,
    onEdit: (() -> Unit)? = null,
    containerTestTag: String? = null,
    closeTestTag: String? = null,
    copyTestTag: String? = null,
    shareTestTag: String? = null,
    editTestTag: String? = null,
    topBarActions: (@Composable RowScope.() -> Unit)? = null,
    content: @Composable (PaddingValues) -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val hasBottomActionBar = onEdit != null || onCopy != null || onShare != null

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .background(containerColor)
            .let { base -> if (containerTestTag != null) base.testTag(containerTestTag) else base },
        containerColor = containerColor,
        contentWindowInsets = WindowInsets.navigationBars,
        topBar = {
            PocketIonTopAppBar(
                title = title,
                modifier = Modifier.statusBarsPadding(),
                navigationIcon = {
                    PocketIonTopBarIconButton(
                        icon = Icons.Rounded.Close,
                        contentDescription = tr("Close", "关闭"),
                        onClick = onDismiss,
                        modifier = if (closeTestTag != null) Modifier.testTag(closeTestTag) else Modifier,
                    )
                },
                subtitle = subtitle,
                titleOverflow = titleOverflow,
                actions = topBarActions,
            )
        },
        bottomBar = {
            if (hasBottomActionBar) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(colors.surfaceElevated)
                        .navigationBarsPadding()
                        .heightIn(min = spacing.s48 + spacing.s16)
                        .padding(horizontal = spacing.s8, vertical = spacing.s6),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceEvenly,
                ) {
                    if (onEdit != null) {
                        PocketIonTopBarIconButton(
                            icon = LineGlyphs.Edit,
                            contentDescription = tr("Edit", "编辑"),
                            onClick = onEdit,
                            modifier = if (editTestTag != null) Modifier.testTag(editTestTag) else Modifier,
                        )
                    }
                    if (onCopy != null) {
                        PocketIonTopBarIconButton(
                            icon = if (didCopy) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                            contentDescription = if (didCopy) tr("Copied", "已复制") else tr("Copy", "复制"),
                            onClick = onCopy,
                            tint = if (didCopy) colors.slotEmeraldText else colors.inkReading,
                            modifier = if (copyTestTag != null) Modifier.testTag(copyTestTag) else Modifier,
                        )
                    }
                    if (onShare != null) {
                        PocketIonTopBarIconButton(
                            icon = Icons.Rounded.Share,
                            contentDescription = tr("Share", "分享"),
                            onClick = onShare,
                            modifier = if (shareTestTag != null) Modifier.testTag(shareTestTag) else Modifier,
                        )
                    }
                }
            }
        },
        content = content,
    )
}
