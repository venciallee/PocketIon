package dev.antigravity.android.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.antigravity.android.core.ui.haptics.AntigravityHaptics
import dev.antigravity.android.core.ui.motion.AntigravityMotion
import dev.antigravity.android.core.ui.theme.AntigravityDesignProfile
import dev.antigravity.android.core.ui.theme.LocalAntigravityColors
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.ui.home.AgentsSidebarDrawerContent
import dev.antigravity.android.ui.pairing.RemoteControlQrScannerDialog
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.AntigravityCloudDetector
import dev.antigravity.shared.model.ProjectRuntimeTarget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs

internal fun Modifier.appSidebarDrawerGesture(
    isRtl: Boolean,
    drawerWidthPx: Float,
    leadingEdgeBandPx: Float,
    latestIsDrawerOpen: State<Boolean>,
    latestCanSwipeOpen: State<Boolean>,
    drawerAnimJobHolder: DrawerAnimationJobHolder,
    drawerProgress: Animatable<Float, AnimationVector1D>,
    isDraggingDrawer: () -> Boolean,
    setDraggingDrawer: (Boolean) -> Unit,
    dragDrawerProgressValue: () -> Float,
    setDragDrawerProgressValue: (Float) -> Unit,
    setDrawerOpen: (Boolean) -> Unit,
    dismissKeyboard: () -> Unit,
    scope: CoroutineScope,
    designProfile: AntigravityDesignProfile,
): Modifier = pointerInput(isRtl, drawerWidthPx, leadingEdgeBandPx) {
    val touchSlop = viewConfiguration.touchSlop
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        val drawerOpenAtDown = latestIsDrawerOpen.value
        val canOpenAtDown = latestCanSwipeOpen.value
        if (!drawerOpenAtDown && !canOpenAtDown) {
            return@awaitEachGesture
        }

        val leadingStartX = if (isRtl) (size.width - down.position.x) else down.position.x
        val isLeadingEdgeStart = !drawerOpenAtDown && leadingStartX <= leadingEdgeBandPx
        val detectPass = if (isLeadingEdgeStart) PointerEventPass.Initial else PointerEventPass.Main

        var locked = false
        var startDragX = down.position.x
        val activePointerId = down.id

        while (true) {
            val event = awaitPointerEvent(detectPass)
            val change = event.changes.firstOrNull { it.id == activePointerId } ?: break
            if (!change.pressed) {
                break
            }
            if (!isLeadingEdgeStart && change.isConsumed) {
                break
            }
            val totalDx = change.position.x - down.position.x
            val totalDy = change.position.y - down.position.y
            val signedDx = if (isRtl) -totalDx else totalDx

            if (abs(totalDy) > touchSlop && abs(totalDy) >= abs(totalDx)) {
                // Yield immediately to vertical scrolling.
                break
            }
            if (abs(totalDx) > touchSlop && abs(totalDx) > abs(totalDy) * 1.15f) {
                val matchesDirection = if (drawerOpenAtDown) signedDx < 0f else signedDx > 0f
                if (!matchesDirection) {
                    break
                }
                locked = true
                drawerAnimJobHolder.job?.cancel()
                drawerAnimJobHolder.job = null
                // Anchor at lock position so crossing touchSlop never jumps the drawer.
                startDragX = change.position.x
                dismissKeyboard()
                val baseline = (if (isDraggingDrawer()) dragDrawerProgressValue() else drawerProgress.value).coerceIn(0f, 1f)
                setDragDrawerProgressValue(baseline)
                setDraggingDrawer(true)
                change.consume()

                val velocityTracker = VelocityTracker()
                velocityTracker.addPointerInputChange(down)
                velocityTracker.addPointerInputChange(change)
                var lastPositionX = change.position.x

                while (true) {
                    // Once horizontal swipe is locked, intercept in Initial pass so nested
                    // LazyColumn scroll or row long-press handlers never compete mid-swipe.
                    val dragEvent = awaitPointerEvent(PointerEventPass.Initial)
                    val dragChange = dragEvent.changes.firstOrNull { it.id == activePointerId } ?: break
                    velocityTracker.addPointerInputChange(dragChange)
                    lastPositionX = dragChange.position.x
                    if (!dragChange.pressed) {
                        dragChange.consume()
                        break
                    }
                    val dragDelta = dragChange.position.x - startDragX
                    val signedDragDelta = if (isRtl) -dragDelta else dragDelta
                    val updatedProgress = (baseline + signedDragDelta / drawerWidthPx).coerceIn(0f, 1f)
                    setDragDrawerProgressValue(updatedProgress)
                    dragChange.consume()
                }

                val rawVx = velocityTracker.calculateVelocity().x
                val signedVx = if (isRtl) -rawVx else rawVx
                val finalProgress = (if (isDraggingDrawer()) dragDrawerProgressValue() else drawerProgress.value).coerceIn(0f, 1f)
                val totalDragDx = lastPositionX - down.position.x
                val signedTotalDx = if (isRtl) -totalDragDx else totalDragDx
                val shouldOpen = if (baseline < 0.5f) {
                    finalProgress >= 0.28f ||
                        (signedVx >= 600f && (finalProgress > 0.04f || signedTotalDx >= touchSlop * 1.5f))
                } else {
                    !(finalProgress <= 0.72f ||
                        (signedVx <= -600f && (finalProgress < 0.96f || signedTotalDx <= -touchSlop * 1.5f)))
                }
                setDrawerOpen(shouldOpen)
                val normalizedVelocity = (signedVx / drawerWidthPx).coerceIn(-12f, 12f)
                drawerAnimJobHolder.job?.cancel()
                drawerAnimJobHolder.job = scope.launch {
                    drawerProgress.snapTo(finalProgress)
                    setDraggingDrawer(false)
                    drawerProgress.animateTo(
                        targetValue = if (shouldOpen) 1f else 0f,
                        initialVelocity = normalizedVelocity,
                        animationSpec = AntigravityMotion.drawerSettleSpring(
                            profile = designProfile,
                            isClosing = !shouldOpen,
                        ),
                    )
                }
                break
            }
        }
        if (!locked) {
            // Tap or vertical scroll: leave gesture unconsumed.
        }
    }
}

@Composable
internal fun BoxScope.AppSidebarDrawerLayer(
    coordinator: AntigravityCoreCoordinator,
    currentRoute: AppRoute,
    drawerWidth: Dp,
    drawerWidthPx: Float,
    isRtl: Boolean,
    isDrawerOpen: Boolean,
    isDraggingDrawer: Boolean,
    dragDrawerProgressValue: Float,
    drawerProgress: Animatable<Float, AnimationVector1D>,
    scope: CoroutineScope,
    onCloseDrawer: (immediate: Boolean) -> Unit,
    onOpenNewConversation: (projectId: String) -> Unit,
    onOpenConversation: (cascadeId: String) -> Unit,
    onNavigateTo: (AppRoute) -> Unit,
    onOpenSearch: () -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val colors = LocalAntigravityColors.current
    val scrimInteraction = remember { MutableInteractionSource() }
    val activeChatRouteId = (currentRoute as? AppRoute.CascadeChat)?.cascadeId

    Box(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                val progress = if (isDraggingDrawer) dragDrawerProgressValue else drawerProgress.value
                alpha = progress.coerceIn(0f, 1f)
            }
            .background(style.glass.drawerScrimColor)
            .testTag("sidebar-scrim")
            .clickable(
                interactionSource = scrimInteraction,
                indication = null,
                onClick = {
                    val progress = if (isDraggingDrawer) dragDrawerProgressValue else drawerProgress.value
                    if (isDrawerOpen || progress > 0.05f) {
                        onCloseDrawer(false)
                    }
                },
            ),
    )

    Surface(
        modifier = Modifier
            .fillMaxHeight()
            .width(drawerWidth)
            .align(Alignment.CenterStart)
            .graphicsLayer {
                val progress = (if (isDraggingDrawer) dragDrawerProgressValue else drawerProgress.value).coerceIn(0f, 1f)
                val sign = if (isRtl) 1f else -1f
                translationX = sign * drawerWidthPx * (1f - progress)
            }
            .testTag("sidebar-drawer"),
        shape = RoundedCornerShape(
            topEnd = style.radii.xxl28,
            bottomEnd = style.radii.xxl28,
        ),
        color = colors.surfaceDrawer,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        AgentsSidebarDrawerContent(
            coordinator = coordinator,
            onNewConversation = { projectId ->
                onCloseDrawer(true)
                onOpenNewConversation(projectId)
            },
            onOpenAutomations = {
                onCloseDrawer(true)
                onNavigateTo(AppRoute.Automations())
            },
            onOpenCustomizations = {
                onCloseDrawer(true)
                onNavigateTo(
                    AppRoute.RulesAndSkills(
                        projectName = "",
                        isGlobalCustomizations = true,
                    ),
                )
            },
            onOpenDisplayOptions = {
                onCloseDrawer(true)
                onNavigateTo(AppRoute.DisplayOptions(expandSortMenu = false))
            },
            onOpenNewProject = {
                onCloseDrawer(true)
                onNavigateTo(AppRoute.CreateProject)
            },
            onSelectProject = { projectId ->
                onCloseDrawer(true)
                coordinator.selectProjectForCurrentScope(projectId)
                onNavigateTo(AppRoute.NewConversationHome)
            },
            onOpenProjectCustomizations = { projectId, projectName ->
                onCloseDrawer(true)
                val matchedProject = (coordinator.workspaceStore.state.value.projects + coordinator.syncState.value.projects)
                    .firstOrNull { it.id == projectId || it.name == projectName }
                val isCloud = matchedProject?.runtime == ProjectRuntimeTarget.CLOUD ||
                    (matchedProject?.workspaceUri?.let(AntigravityCloudDetector::isCloudWorkspaceUri) == true)
                onNavigateTo(
                    AppRoute.RulesAndSkills(
                        projectName = matchedProject?.name ?: projectName,
                        workspaceUri = matchedProject?.workspaceUri,
                        originInstanceUuid = matchedProject?.originInstanceUuid,
                        isCloudProject = isCloud,
                        isGlobalCustomizations = false,
                    ),
                )
            },
            onRevealProjectInFinder = { projectId ->
                scope.launch {
                    runCatching { coordinator.revealProjectInFinder(projectId) }
                }
            },
            onOpenConversation = { cascadeId ->
                onCloseDrawer(true)
                onOpenConversation(cascadeId)
            },
            onLongPressConversation = { cascadeId ->
                onCloseDrawer(true)
                onNavigateTo(AppRoute.ContextMenu(cascadeId))
            },
            onOpenSettings = {
                onCloseDrawer(true)
                onNavigateTo(AppRoute.Settings)
            },
            onOpenSearch = {
                onCloseDrawer(true)
                onOpenSearch()
            },
            activeHighlightCascadeId = activeChatRouteId
                ?: (if (coordinator.isVerificationMode) "cas-rate-limiter" else ""),
        )
    }
}

@Composable
internal fun AppRemoteLinkScannerDialog(
    coordinator: AntigravityCoreCoordinator,
    isNetworkReachable: Boolean,
    haptics: AntigravityHaptics,
    scope: CoroutineScope,
    currentRoute: () -> AppRoute,
    setLastCloudRelayTargetUrl: (String) -> Unit,
    setUserExplicitlyOpenedPairing: (Boolean) -> Unit,
    onNavigateTo: (AppRoute) -> Unit,
    onDismiss: () -> Unit,
) {
    // After signing out nothing watches the network any more, and the scanner has to know.
    LaunchedEffect(Unit) { coordinator.startNetworkMonitoring() }
    RemoteControlQrScannerDialog(
        isNetworkReachable = isNetworkReachable,
        onSubmitLink = { rawLink ->
            onDismiss()
            scope.launch {
                submitRemoteControlLink(
                    coordinator = coordinator,
                    rawLink = rawLink,
                    haptics = haptics,
                    currentRoute = currentRoute,
                    setLastCloudRelayTargetUrl = setLastCloudRelayTargetUrl,
                    setUserExplicitlyOpenedPairing = setUserExplicitlyOpenedPairing,
                    navigateTo = onNavigateTo,
                )
            }
        },
        onDismiss = onDismiss,
    )
}
