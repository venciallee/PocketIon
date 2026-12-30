package dev.antigravity.android.core.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.PocketIonAccentSlot
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.shared.model.DesignArtifactDetection
import dev.antigravity.shared.model.DesignArtifactKind
import dev.antigravity.shared.model.ResolvedEmbedResource
import dev.antigravity.shared.model.UeWords
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Payload forwarded from inline chat cards, `<agent-embed>` items, or artifact sheets
 * to the host-level full-screen AGY Design canvas viewer.
 */
@Immutable
data class DesignCanvasOpenRequest(
    val detection: DesignArtifactDetection,
    val initialResolved: ResolvedEmbedResource? = null,
)

/**
 * CompositionLocal provided by chat / app surfaces in `:apps:android:app` so `:apps:android:core-ui`
 * cards open the full-screen `DesignCanvasModalScreen` without depending on `:shared:core-domain`.
 */
val LocalOpenDesignCanvas = staticCompositionLocalOf<((DesignCanvasOpenRequest) -> Unit)?> { null }

/**
 * Reusable full-screen modal host primitive in `:apps:android:core-ui` providing edge-to-edge
 * presentation and PocketIon's standard zoom transition for full-screen viewers.
 */
@Composable
fun PocketIonFullScreenCanvasHost(
    transitionKey: Any,
    onDismiss: () -> Unit,
    content: @Composable (dismissWithTransition: () -> Unit) -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        PocketIonFullScreenZoomContainer(
            transitionKey = transitionKey,
            onDismiss = onDismiss,
            content = content,
        )
    }
}

/**
 * Native Jetpack Compose Artifact Preview Card rendered inside chat transcripts.
 *
 * Strictly embeds ZERO `WebView` instances inside `LazyColumn` so scroll performance remains
 * 60/120fps. Displays either the host-resolved contact-sheet thumbnail or a crisp native vector
 * 3-artboard wireframe preview, plus title, subtitle, board-count capsule pill, and tap-to-open.
 */
@Composable
fun DesignCanvasArtifactCard(
    detection: DesignArtifactDetection,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val embedResolver = LocalEmbedResourceResolver.current

    var thumbnailBitmap by remember(detection.thumbnailPath) {
        mutableStateOf<ImageBitmap?>(null)
    }

    LaunchedEffect(detection.thumbnailPath, embedResolver) {
        val path = detection.thumbnailPath?.takeIf { it.isNotBlank() } ?: return@LaunchedEffect
        val resolver = embedResolver ?: return@LaunchedEffect
        val cached = AntigravityAndroidImageCache.peekCachedKey(
            cacheKey = "design-thumb:$path",
            isThumbnail = true,
        )
        if (cached != null) {
            thumbnailBitmap = cached
            return@LaunchedEffect
        }
        try {
            val resolved = resolver(path)
            val bytes = resolved?.binaryData?.takeIf { it.isNotEmpty() } ?: return@LaunchedEffect
            val decoded = withContext(Dispatchers.Default) {
                AntigravityAndroidImageCache.decodeBytesSync(
                    cacheKey = "design-thumb:$path:${bytes.size}",
                    bytes = bytes,
                    isThumbnail = true,
                )
            }
            if (decoded != null) {
                thumbnailBitmap = decoded
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            // Wireframe fallback stays rendered cleanly when snapshot is absent.
        }
    }

    val badgeLabel = remember(detection.boardCountHint, detection.kind) {
        val count = detection.boardCountHint
        when {
            count != null && count > 0 -> null
            detection.kind == DesignArtifactKind.CLAUDE_CANVAS_HTML -> "Canvas"
            detection.kind == DesignArtifactKind.STANDALONE_CANVAS_HTML -> "Export"
            else -> "Design"
        }
    }
    val localizedBadge = when {
        detection.boardCountHint != null && detection.boardCountHint!! > 0 -> {
            val count = detection.boardCountHint!!
            if (count == 1) tr("1 board", "1 个画板") else tr("$count boards", "$count 个画板")
        }
        badgeLabel == "Canvas" -> tr("Canvas", "画布")
        badgeLabel == "Export" -> tr("Export", "导出稿")
        else -> tr("Design", "设计稿")
    }
    val accessibleSummary = tr(
        "Open design canvas ${detection.title}, $localizedBadge",
        "打开设计画布 ${detection.title}，$localizedBadge",
    )

    Surface(
        shape = RoundedCornerShape(style.radii.lg16),
        color = colors.surfaceCard,
        border = BorderStroke(1.dp, colors.cardBorder),
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(style.radii.lg16))
            .clickable(role = Role.Button, onClick = onOpen)
            .semantics { contentDescription = accessibleSummary }
            .testTag("design-canvas-artifact-card"),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(156.dp)
                    .background(colors.surfaceSubtleBox),
            ) {
                val bitmap = thumbnailBitmap
                if (bitmap != null) {
                    Image(
                        bitmap = bitmap,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    DesignCanvasWireframePreview(
                        surfaceColor = colors.surfaceSubtleBox,
                        boardFill = colors.surfaceElevated,
                        boardBorder = colors.cardBorder,
                        accentColor = colors.slotIonBlue,
                        mutedLineColor = colors.inkMuted.copy(alpha = if (colors.isDark) 0.28f else 0.22f),
                        dotColor = colors.inkMuted.copy(alpha = if (colors.isDark) 0.22f else 0.16f),
                        modifier = Modifier.fillMaxSize(),
                    )
                }

                // Floating Material 3 tonal "Open" pill badge in top-right corner
                Surface(
                    shape = RoundedCornerShape(style.radii.capsule),
                    color = colors.surfaceElevated.copy(alpha = 0.92f),
                    border = BorderStroke(1.dp, colors.cardBorder),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(spacing.s8),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(spacing.s4),
                        modifier = Modifier.padding(horizontal = spacing.s8, vertical = spacing.s4),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.OpenInFull,
                            contentDescription = null,
                            tint = colors.inkReading,
                            modifier = Modifier.size(13.dp),
                        )
                        Text(
                            text = UeWords.open(LocalAppLanguage.current),
                            style = style.typography.labelSmall,
                            color = colors.inkReading,
                            maxLines = 1,
                        )
                    }
                }
            }

            // Bottom metadata row (>= 56dp height for comfortable M3 touch target)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.s12),
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 60.dp)
                    .padding(horizontal = spacing.s16, vertical = spacing.s12),
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(style.radii.md12))
                        .background(PocketIonAccentSlot.ION_BLUE.androidIconBoxFill(colors)),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Layers,
                        contentDescription = null,
                        tint = PocketIonAccentSlot.ION_BLUE.textColor(colors),
                        modifier = Modifier.size(20.dp),
                    )
                }

                Column(
                    verticalArrangement = Arrangement.spacedBy(spacing.s2),
                    modifier = Modifier.weight(1f),
                ) {
                    Text(
                        text = detection.title,
                        style = style.typography.titleSmall,
                        color = colors.inkReading,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = detection.subtitle,
                        style = style.typography.bodyMedium,
                        color = colors.inkSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Surface(
                    shape = RoundedCornerShape(style.radii.capsule),
                    color = PocketIonAccentSlot.ION_BLUE.androidIconBoxFill(colors),
                ) {
                    Text(
                        text = localizedBadge,
                        style = style.typography.labelSmall,
                        color = PocketIonAccentSlot.ION_BLUE.textColor(colors),
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = spacing.s8, vertical = spacing.s4),
                    )
                }

                Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = null,
                    tint = colors.inkMuted,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

/**
 * Pure Compose vector 3-artboard canvas wireframe rendered whenever a snapshot contact sheet
 * has not been generated yet. Guarantees crisp visual preview with zero WebView overhead.
 */
@Composable
private fun DesignCanvasWireframePreview(
    surfaceColor: Color,
    boardFill: Color,
    boardBorder: Color,
    accentColor: Color,
    mutedLineColor: Color,
    dotColor: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier.background(surfaceColor)) {
        val w = size.width
        val h = size.height
        val step = 18.dp.toPx()
        val dotRadius = 1.dp.toPx()

        var x = step * 0.5f
        while (x < w) {
            var y = step * 0.5f
            while (y < h) {
                drawCircle(color = dotColor, radius = dotRadius, center = Offset(x, y))
                y += step
            }
            x += step
        }

        val strokeWidth = 1.dp.toPx()
        val radius = 10.dp.toPx()
        val gap = 10.dp.toPx()
        val horizontalMargin = 18.dp.toPx()
        val usableW = (w - horizontalMargin * 2f - gap * 2f).coerceAtLeast(120f)
        val mainW = usableW * 0.44f
        val sideW = usableW * 0.28f

        val boardSpecs = listOf(
            Triple(horizontalMargin, 26.dp.toPx(), sideW to (h - 46.dp.toPx())),
            Triple(horizontalMargin + sideW + gap, 18.dp.toPx(), mainW to (h - 32.dp.toPx())),
            Triple(horizontalMargin + sideW + mainW + gap * 2f, 30.dp.toPx(), sideW to (h - 48.dp.toPx())),
        )

        boardSpecs.forEachIndexed { idx, (bx, by, dims) ->
            val bw = dims.first
            val bh = dims.second.coerceAtLeast(60f)
            val corner = CornerRadius(radius, radius)

            drawRoundRect(
                color = boardFill,
                topLeft = Offset(bx, by),
                size = Size(bw, bh),
                cornerRadius = corner,
            )
            drawRoundRect(
                color = if (idx == 1) accentColor.copy(alpha = 0.55f) else boardBorder,
                topLeft = Offset(bx, by),
                size = Size(bw, bh),
                cornerRadius = corner,
                style = Stroke(width = if (idx == 1) strokeWidth * 1.4f else strokeWidth),
            )

            // Header bar inside each wireframe board
            val pad = 8.dp.toPx()
            val innerW = (bw - pad * 2f).coerceAtLeast(16f)
            drawRoundRect(
                color = if (idx == 1) accentColor.copy(alpha = 0.24f) else mutedLineColor,
                topLeft = Offset(bx + pad, by + pad),
                size = Size(innerW * 0.62f, 7.dp.toPx()),
                cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx()),
            )
            drawRoundRect(
                color = mutedLineColor,
                topLeft = Offset(bx + pad, by + pad + 13.dp.toPx()),
                size = Size(innerW, (bh * 0.34f).coerceAtLeast(18f)),
                cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx()),
            )
            val footerY = by + pad + 18.dp.toPx() + (bh * 0.34f).coerceAtLeast(18f)
            if (footerY + 8.dp.toPx() < by + bh - pad) {
                drawRoundRect(
                    color = mutedLineColor,
                    topLeft = Offset(bx + pad, footerY),
                    size = Size(innerW * 0.78f, 6.dp.toPx()),
                    cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx()),
                )
            }
        }
    }
}
