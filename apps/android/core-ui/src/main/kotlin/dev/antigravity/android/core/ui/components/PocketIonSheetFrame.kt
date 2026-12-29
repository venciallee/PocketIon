package dev.antigravity.android.core.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import dev.antigravity.android.core.ui.motion.AntigravityMotion
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Rows on a sheet are one step lighter than rows on a page. */
internal val LocalIsOnSheet = staticCompositionLocalOf { false }

internal enum class SheetDetent {
    PartiallyExpanded,
    Expanded,
}

/**
 * In-window sheet placement and spring physics state.
 *
 * Geometry (`fullHeightPx`, `sheetHeightPx`) is stored as plain pixels updated synchronously during
 * layout before children measure — never writing snapshot state during layout — while enter, exit,
 * drag, and detent settles run purely in `graphicsLayer` with zero recomposition or relayout.
 */
@Stable
internal class SheetPlace(
    val opensAtHalf: Boolean,
) {
    /** The room a sheet has when it is full: under the status bar, over the keyboard. */
    var fullHeightPx: Int = 0
        private set

    private var sheetHeightPx: Int = 0

    /**
     * Draw/layer-only invalidation counter bumped solely when [fullHeightPx] or [sheetHeightPx]
     * changes after the initial layout. Never written on Frame 0 and never read during composition
     * or layout, so it triggers zero recomposition or extra measure passes.
     */
    private var layerGeometryVersion by mutableIntStateOf(0)

    var settledDetent by mutableStateOf(
        if (opensAtHalf) SheetDetent.PartiallyExpanded else SheetDetent.Expanded,
    )
        private set

    /** `0f` = hidden below bottom / transparent, `1f` = resting at [settledDetent]. */
    val enterProgress = Animatable(0f)

    /** Pixel offset relative to [anchorY] of [settledDetent] while dragging or settling between detents. */
    val transitionOffsetPx = Animatable(0f)

    private var isDismissing: Boolean = false
    private var hasEntered: Boolean = false

    val hasPartiallyExpandedState: Boolean
        get() = opensAtHalf && fullHeightPx > 0 && sheetHeightPx > fullHeightPx / 2

    private fun expandedAnchorY(): Float = (fullHeightPx - sheetHeightPx).coerceAtLeast(0).toFloat()

    private fun halfAnchorY(): Float? = if (hasPartiallyExpandedState) fullHeightPx / 2f else null

    fun anchorY(detent: SheetDetent = settledDetent): Float {
        if (fullHeightPx <= 0) return 0f
        val expanded = expandedAnchorY()
        return when (detent) {
            SheetDetent.Expanded -> expanded
            SheetDetent.PartiallyExpanded -> halfAnchorY() ?: expanded
        }
    }

    /** Current top of the sheet in pixels inside the host area (under the status bar). */
    fun currentOffsetPx(reducedMotion: Boolean): Float {
        layerGeometryVersion // Subscribe graphicsLayer to post-open geometry changes only.
        val full = fullHeightPx
        if (full <= 0) return 0f
        val anchor = anchorY(settledDetent)
        val base = if (reducedMotion) {
            anchor
        } else {
            lerp(full.toFloat(), anchor, enterProgress.value)
        }
        return base + transitionOffsetPx.value
    }

    /** Scrim opacity `0f..1f` matching enter/exit progress and downward drag toward dismiss. */
    fun scrimAlpha(reducedMotion: Boolean): Float {
        layerGeometryVersion
        val full = fullHeightPx
        if (full <= 0) return enterProgress.value.coerceIn(0f, 1f)
        if (reducedMotion) return enterProgress.value.coerceIn(0f, 1f)
        val current = currentOffsetPx(reducedMotion = false)
        val restAnchor = halfAnchorY() ?: expandedAnchorY()
        val travel = (full - restAnchor).coerceAtLeast(1f)
        val visibleFraction = ((full - current) / travel).coerceIn(0f, 1f)
        return visibleFraction
    }

    /** How much of the sheet's lower end is off the screen while it stands at half. While it comes and goes it moves as one. */
    val hiddenHeight: Float
        get() {
            layerGeometryVersion
            val full = fullHeightPx
            val height = sheetHeightPx
            if (full <= 0 || !opensAtHalf || height <= full / 2) return 0f
            val top = (anchorY(settledDetent) + transitionOffsetPx.value).coerceAtMost(full / 2f)
            val expanded = (full - height).coerceAtLeast(0).toFloat()
            return (top - expanded).coerceAtLeast(0f)
        }

    /** Runs on the full-screen host container so [fullHeightPx] is available before children measure. */
    val measureHost: Modifier = Modifier.layout { measurable, constraints ->
        val prevFull = fullHeightPx
        fullHeightPx = constraints.maxHeight
        if (prevFull > 0 && prevFull != constraints.maxHeight) {
            // ui-perf-allow: android-sheet-modal-window-or-layout-state (draw-only post-open resize bump; never fires on Frame 0)
            layerGeometryVersion += 1
        }
        val placeable = measurable.measure(constraints)
        layout(placeable.width, placeable.height) { placeable.place(0, 0) }
    }

    /** Runs on the sheet surface to capture its measured height without writing snapshot state on first open. */
    val measureSheet: Modifier = Modifier.layout { measurable, constraints ->
        val placeable = measurable.measure(constraints)
        val prevSheet = sheetHeightPx
        sheetHeightPx = placeable.height
        if (prevSheet > 0 && prevSheet != placeable.height) {
            // ui-perf-allow: android-sheet-modal-window-or-layout-state (draw-only post-open resize bump; never fires on Frame 0)
            layerGeometryVersion += 1
        }
        layout(placeable.width, placeable.height) { placeable.place(0, 0) }
    }

    suspend fun enter(reducedMotion: Boolean) {
        if (hasEntered || isDismissing) return
        hasEntered = true
        val spec = if (reducedMotion) {
            tween<Float>(
                durationMillis = AntigravityMotion.Sheet.REDUCED_MOTION_FADE_MS,
                easing = AntigravityMotion.EaseOutEasing,
            )
        } else {
            spring(
                dampingRatio = AntigravityMotion.Springs.SPATIAL_DAMPING,
                stiffness = SHEET_ENTER_STIFFNESS,
            )
        }
        enterProgress.animateTo(1f, animationSpec = spec)
    }

    suspend fun expand(reducedMotion: Boolean) {
        if (isDismissing) return
        if (settledDetent == SheetDetent.Expanded) return
        val full = fullHeightPx
        if (full <= 0 || !hasEntered || enterProgress.value < 0.01f) {
            settledDetent = SheetDetent.Expanded
            return
        }
        val currentY = currentOffsetPx(reducedMotion)
        settledDetent = SheetDetent.Expanded
        val newAnchor = anchorY(SheetDetent.Expanded)
        if (!reducedMotion && enterProgress.value < 1f) {
            enterProgress.snapTo(1f)
        }
        transitionOffsetPx.snapTo(currentY - newAnchor)
        transitionOffsetPx.animateTo(
            targetValue = 0f,
            animationSpec = AntigravityMotion.Springs.defaultSpatial(reducedMotion),
        )
    }

    suspend fun dismiss(reducedMotion: Boolean, onDismiss: () -> Unit) {
        if (isDismissing) return
        isDismissing = true
        try {
            if (reducedMotion) {
                enterProgress.animateTo(
                    targetValue = 0f,
                    animationSpec = tween(
                        durationMillis = AntigravityMotion.Sheet.REDUCED_MOTION_FADE_MS,
                        easing = AntigravityMotion.EaseInEasing,
                    ),
                )
            } else {
                val full = fullHeightPx
                if (full > 0) {
                    val currentY = currentOffsetPx(reducedMotion = false)
                    enterProgress.snapTo(1f)
                    val targetDelta = full.toFloat() - anchorY(settledDetent)
                    transitionOffsetPx.snapTo(currentY - anchorY(settledDetent))
                    transitionOffsetPx.animateTo(
                        targetValue = targetDelta,
                        animationSpec = AntigravityMotion.Springs.fastSpatial(reducedMotion = false),
                    )
                }
            }
            onDismiss()
        } finally {
            isDismissing = false
        }
    }

    suspend fun dragBy(deltaY: Float, closesByTouch: Boolean, reducedMotion: Boolean): Float {
        if (isDismissing || fullHeightPx <= 0) return 0f
        if (enterProgress.value < 1f) {
            val currentY = currentOffsetPx(reducedMotion)
            enterProgress.snapTo(1f)
            transitionOffsetPx.snapTo(currentY - anchorY(settledDetent))
        }
        val anchor = anchorY(settledDetent)
        val minY = expandedAnchorY()
        val maxY = when {
            closesByTouch -> fullHeightPx.toFloat()
            else -> halfAnchorY() ?: minY
        }
        val currentY = anchor + transitionOffsetPx.value
        val nextY = (currentY + deltaY).coerceIn(minY, maxY)
        val consumed = nextY - currentY
        if (consumed != 0f) {
            transitionOffsetPx.snapTo(nextY - anchor)
        }
        return consumed
    }

    suspend fun settle(
        velocityY: Float,
        closesByTouch: Boolean,
        reducedMotion: Boolean,
        positionalThresholdPx: Float,
        velocityThresholdPx: Float,
        onDismiss: () -> Unit,
    ) {
        if (isDismissing || fullHeightPx <= 0) return
        val full = fullHeightPx.toFloat()
        val expandedY = expandedAnchorY()
        val halfY = halfAnchorY()
        val anchor = anchorY(settledDetent)
        val currentY = anchor + transitionOffsetPx.value

        val shouldDismiss = closesByTouch && when {
            velocityY > velocityThresholdPx -> halfY == null || currentY > halfY || velocityY > velocityThresholdPx * 4f
            halfY != null -> currentY > halfY + positionalThresholdPx
            else -> currentY > expandedY + positionalThresholdPx
        }
        if (shouldDismiss) {
            isDismissing = true
            try {
                if (reducedMotion) {
                    enterProgress.animateTo(
                        targetValue = 0f,
                        animationSpec = tween(
                            durationMillis = AntigravityMotion.Sheet.REDUCED_MOTION_FADE_MS,
                            easing = AntigravityMotion.EaseInEasing,
                        ),
                    )
                } else {
                    transitionOffsetPx.animateTo(
                        targetValue = full - anchor,
                        initialVelocity = velocityY.coerceAtLeast(0f),
                        animationSpec = AntigravityMotion.Springs.fastSpatial(reducedMotion = false),
                    )
                }
                onDismiss()
            } finally {
                isDismissing = false
            }
            return
        }

        val nextDetent = when {
            halfY == null -> SheetDetent.Expanded
            velocityY < -velocityThresholdPx -> SheetDetent.Expanded
            velocityY > velocityThresholdPx -> SheetDetent.PartiallyExpanded
            settledDetent == SheetDetent.PartiallyExpanded && currentY < halfY - positionalThresholdPx -> SheetDetent.Expanded
            settledDetent == SheetDetent.Expanded && currentY > expandedY + positionalThresholdPx -> SheetDetent.PartiallyExpanded
            else -> settledDetent
        }
        settledDetent = nextDetent
        val targetAnchor = anchorY(nextDetent)
        transitionOffsetPx.snapTo(currentY - targetAnchor)
        transitionOffsetPx.animateTo(
            targetValue = 0f,
            initialVelocity = velocityY,
            animationSpec = AntigravityMotion.Springs.defaultSpatial(reducedMotion),
        )
    }

    fun isAwayFromExpanded(reducedMotion: Boolean): Boolean =
        fullHeightPx > 0 && currentOffsetPx(reducedMotion) > expandedAnchorY() + 0.5f

    fun isAwayFromRest(): Boolean =
        kotlin.math.abs(transitionOffsetPx.value) > 0.5f

    companion object {
        // Matches M3's ~300ms modal sheet entrance cadence with interruptible spring physics.
        private const val SHEET_ENTER_STIFFNESS = 450f
    }
}

@Composable
internal fun rememberSheetPlace(opensAtHalf: Boolean): SheetPlace =
    remember(opensAtHalf) { SheetPlace(opensAtHalf) }

/**
 * In-window modal bottom sheet frame in PocketIon's colours, for [PocketIonModalSheet].
 *
 * Renders directly in the host Compose window (avoiding a separate Android Dialog Window,
 * `ViewRootImpl`, and HWUI `EGLSurface` allocation per sheet open) while keeping full scrim,
 * BackHandler, swipe-to-dismiss, two-detent nested scroll, IME insets, and semantics parity.
 */
@Composable
internal fun PocketIonSheetFrame(
    onDismiss: () -> Unit,
    place: SheetPlace = rememberSheetPlace(opensAtHalf = false),
    showsHandle: Boolean = true,
    /** Off: no swipe and no tap outside closes it. Back still does. */
    closesByTouch: Boolean = true,
    handleTag: String = SheetTags().handle,
    content: @Composable ColumnScope.() -> Unit,
) {
    PocketIonToastCover()
    val style = LocalPocketIonStyle.current
    val radius = style.profile.sheetCornerRadius
    val reducedMotion = style.reducedMotion
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val positionalThresholdPx = remember(density) { with(density) { SHEET_POSITIONAL_THRESHOLD_DP.dp.toPx() } }
    val velocityThresholdPx = remember(density) { with(density) { SHEET_VELOCITY_THRESHOLD_DP_PER_SEC.dp.toPx() } }

    val latestOnDismiss by rememberUpdatedState(onDismiss)
    val latestClosesByTouch by rememberUpdatedState(closesByTouch)
    val latestReducedMotion by rememberUpdatedState(reducedMotion)

    LaunchedEffect(place) {
        place.enter(latestReducedMotion)
    }

    // Registered before content so an inner page's BackHandler intercepts Back first.
    BackHandler(enabled = true) {
        scope.launch { place.dismiss(latestReducedMotion, latestOnDismiss) }
    }

    val nestedScrollConnection = remember(place, scope, positionalThresholdPx, velocityThresholdPx) {
        SheetNestedScrollConnection(
            place = place,
            scope = scope,
            closesByTouch = { latestClosesByTouch },
            reducedMotion = { latestReducedMotion },
            positionalThresholdPx = positionalThresholdPx,
            velocityThresholdPx = velocityThresholdPx,
            onDismiss = { latestOnDismiss() },
        )
    }

    val scrimInteractions = remember { MutableInteractionSource() }
    val dragState = rememberDraggableState { delta ->
        scope.launch { place.dragBy(delta, latestClosesByTouch, latestReducedMotion) }
    }
    val sheetShape = remember(radius) { RoundedCornerShape(topStart = radius, topEnd = radius) }
    val closeSheetLabel = LocalAppLanguage.current.t("Close sheet", "关闭面板")

    Box(modifier = Modifier.fillMaxSize()) {
        // Scrim: always absorbs touches behind the sheet; dismisses only when touches may close it.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = place.scrimAlpha(latestReducedMotion) }
                .background(style.glass.sheetScrimColor)
                .clickable(
                    interactionSource = scrimInteractions,
                    indication = null,
                    onClickLabel = if (closesByTouch) closeSheetLabel else null,
                    onClick = {
                        if (latestClosesByTouch) {
                            scope.launch { place.dismiss(latestReducedMotion, latestOnDismiss) }
                        }
                    },
                )
                .then(
                    if (closesByTouch) {
                        Modifier.semantics(mergeDescendants = true) {
                            contentDescription = closeSheetLabel
                        }
                    } else {
                        Modifier
                    },
                ),
        )

        // Sheet host under the status bar and above the keyboard.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .imePadding()
                .then(place.measureHost),
            contentAlignment = Alignment.TopCenter,
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(place.measureSheet)
                    .graphicsLayer {
                        val rm = latestReducedMotion
                        translationY = place.currentOffsetPx(rm)
                        alpha = if (rm) place.enterProgress.value.coerceIn(0f, 1f) else 1f
                    }
                    .nestedScroll(nestedScrollConnection)
                    .draggable(
                        orientation = Orientation.Vertical,
                        enabled = closesByTouch || place.opensAtHalf,
                        state = dragState,
                        onDragStopped = { velocity ->
                            scope.launch {
                                place.settle(
                                    velocityY = velocity,
                                    closesByTouch = latestClosesByTouch,
                                    reducedMotion = latestReducedMotion,
                                    positionalThresholdPx = positionalThresholdPx,
                                    velocityThresholdPx = velocityThresholdPx,
                                    onDismiss = latestOnDismiss,
                                )
                            }
                        },
                    )
                    .semantics { isTraversalGroup = true },
                shape = sheetShape,
                color = style.colors.surfaceSheetContainer,
                contentColor = style.colors.inkReading,
                tonalElevation = 0.dp,
                shadowElevation = 0.dp,
            ) {
                CompositionLocalProvider(LocalIsOnSheet provides true) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        if (showsHandle) SheetHandle(handleTag)
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            content = content,
                        )
                    }
                }
            }
        }
    }
}

private class SheetNestedScrollConnection(
    private val place: SheetPlace,
    private val scope: CoroutineScope,
    private val closesByTouch: () -> Boolean,
    private val reducedMotion: () -> Boolean,
    private val positionalThresholdPx: Float,
    private val velocityThresholdPx: Float,
    private val onDismiss: () -> Unit,
) : NestedScrollConnection {
    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
        val delta = available.y
        if (delta < 0f && source == NestedScrollSource.UserInput && place.isAwayFromExpanded(reducedMotion())) {
            var consumed = 0f
            scope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
                consumed = place.dragBy(delta, closesByTouch(), reducedMotion())
            }
            return Offset(0f, consumed)
        }
        return Offset.Zero
    }

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        if (source == NestedScrollSource.UserInput && available.y > 0f && (closesByTouch() || place.opensAtHalf)) {
            var sheetConsumed = 0f
            scope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
                sheetConsumed = place.dragBy(available.y, closesByTouch(), reducedMotion())
            }
            return Offset(0f, sheetConsumed)
        }
        return Offset.Zero
    }

    override suspend fun onPreFling(available: Velocity): Velocity {
        val toFling = available.y
        if (toFling < 0f && place.isAwayFromExpanded(reducedMotion())) {
            place.settle(
                velocityY = toFling,
                closesByTouch = closesByTouch(),
                reducedMotion = reducedMotion(),
                positionalThresholdPx = positionalThresholdPx,
                velocityThresholdPx = velocityThresholdPx,
                onDismiss = onDismiss,
            )
            return available
        }
        return Velocity.Zero
    }

    override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
        if (place.isAwayFromRest()) {
            place.settle(
                velocityY = available.y,
                closesByTouch = closesByTouch(),
                reducedMotion = reducedMotion(),
                positionalThresholdPx = positionalThresholdPx,
                velocityThresholdPx = velocityThresholdPx,
                onDismiss = onDismiss,
            )
            return available
        }
        return Velocity.Zero
    }
}

private const val SHEET_POSITIONAL_THRESHOLD_DP = 56f
private const val SHEET_VELOCITY_THRESHOLD_DP_PER_SEC = 125f

/** The handle with the room above and under it. */
@Composable
internal fun sheetHandleRoom(): Dp = with(LocalPocketIonStyle.current) { spacing.s16 * 2 + metrics.sheetHandleHeight }

@Composable
private fun SheetHandle(tag: String) {
    val style = LocalPocketIonStyle.current
    Box(
        modifier = Modifier
            .testTag(tag)
            .padding(vertical = style.spacing.s16)
            .size(width = style.metrics.sheetHandleWidth, height = style.metrics.sheetHandleHeight)
            .background(style.colors.sheetHandle, CircleShape),
    )
}
