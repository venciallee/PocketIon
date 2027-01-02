package dev.antigravity.android.ui

import android.os.SystemClock
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.antigravity.android.ui.chat.AndroidChatSyncDeduplicator
import dev.antigravity.android.ui.chat.AndroidChatSyncKey
import dev.antigravity.android.ui.chat.AndroidChatSyncTriggerSource
import dev.antigravity.android.ui.chat.evaluateAndroidChatSyncTrigger
import dev.antigravity.android.ui.liveprogress.AndroidNotificationDispatcher
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.AgentsHostFilterScope
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.EsddVerifySceneCase
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.protocol.ConnectionLifecyclePhase
import dev.antigravity.shared.protocol.SapisidHashGenerator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/**
 * Isolated leaf composable owning active-chat step sync, deep-link opening, cascade-ID migration,
 * and live chat stream subscriptions. Keeping these narrowed chat/sync StateFlow collections out
 * of [AntigravityAppShell] prevents root shell recompositions on every chat loading/sync toggle.
 */
@Composable
internal fun AppActiveChatSyncEffects(
    coordinator: AntigravityCoreCoordinator,
    currentRoute: AppRoute,
    deepLinkCascadeId: String?,
    deepLinkNavigationNonce: Int,
    stepSyncRetryNonce: Int,
    chatSyncDeduplicator: AndroidChatSyncDeduplicator,
    onPrepareDeepLinkNavigation: () -> Unit,
    onSetRoute: (AppRoute) -> Unit,
) {
    val connectionState by coordinator.connectionState.collectAsStateWithLifecycle()
    val activeCascadeId by remember(coordinator) {
        coordinator.chatState.map { it.activeCascadeId }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = remember(coordinator) { coordinator.chatState.value.activeCascadeId })
    val lastMigratedCascadeIds by remember(coordinator) {
        coordinator.chatState.map { it.lastMigratedCascadeIds }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = remember(coordinator) { coordinator.chatState.value.lastMigratedCascadeIds })
    val isLoadingSteps by remember(coordinator) {
        coordinator.chatState.map { it.isLoadingSteps }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = remember(coordinator) { coordinator.chatState.value.isLoadingSteps })
    val hasStepLoadError by remember(coordinator) {
        coordinator.chatState.map { it.stepLoadErrorText != null }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = remember(coordinator) { coordinator.chatState.value.stepLoadErrorText != null })
    val inFlightForegroundSyncCascadeIds by remember(coordinator) {
        coordinator.chatState.map { it.inFlightForegroundSyncCascadeIds }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = remember(coordinator) { coordinator.chatState.value.inFlightForegroundSyncCascadeIds })
    val syncProjects by remember(coordinator) {
        coordinator.syncState.map { it.projects }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = remember(coordinator) { coordinator.syncState.value.projects })
    val jankMonitorEnabled by coordinator.jankMonitorEnabled.collectAsStateWithLifecycle()
    val appContext = LocalContext.current

    LaunchedEffect(currentRoute) {
        dev.antigravity.android.core.platform.AndroidJankMonitor.setCurrentScreen(
            currentRoute::class.simpleName ?: "App",
        )
    }

    DisposableEffect(jankMonitorEnabled, appContext) {
        if (jankMonitorEnabled) {
            val refreshHz = runCatching {
                @Suppress("DEPRECATION")
                val wm = appContext.getSystemService(android.content.Context.WINDOW_SERVICE) as? android.view.WindowManager
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
                    appContext.display?.refreshRate ?: wm?.defaultDisplay?.refreshRate ?: 60f
                } else {
                    wm?.defaultDisplay?.refreshRate ?: 60f
                }
            }.getOrDefault(60f)
            dev.antigravity.android.core.platform.AndroidJankMonitor.setEnabled(true, refreshHz)
        } else {
            dev.antigravity.android.core.platform.AndroidJankMonitor.setEnabled(false)
        }
        onDispose {
            if (jankMonitorEnabled) {
                dev.antigravity.android.core.platform.AndroidJankMonitor.setEnabled(false)
            }
        }
    }

    LaunchedEffect(deepLinkCascadeId, deepLinkNavigationNonce) {
        val targetCid = deepLinkCascadeId?.takeIf { it.isNotBlank() } ?: return@LaunchedEffect
        if (deepLinkNavigationNonce <= 0 || coordinator.isVerificationMode) return@LaunchedEffect
        onPrepareDeepLinkNavigation()
        val summary = coordinator.routingSummary(targetCid)
        val resolvedCid = summary?.cascadeId ?: targetCid
        val targetIsCloud = coordinator.isSummaryCloudRuntime(resolvedCid, summary)
        val conn = coordinator.connectionState.value
        val hasReachableRelay = conn.availableRelayInstances.any { it.status.isReachable }
        val canSyncTargetCloud = targetIsCloud &&
            conn.hasPairedBackend &&
            conn.isDeviceNetworkReachable &&
            conn.activeHost?.channel == RemoteConnectionChannel.CLOUD_RELAY
        val canRefreshNow = conn.isConnected || hasReachableRelay || canSyncTargetCloud
        val shouldMarkRefreshing = (conn.hasPairedBackend || conn.isConnected) &&
            conn.isDeviceNetworkReachable &&
            (canRefreshNow || conn.isConnecting)
        coordinator.recordChatOpenStage(resolvedCid, "select")
        coordinator.chatStore.setActiveCascade(
            cascadeId = resolvedCid,
            markLoadingIfEmpty = shouldMarkRefreshing,
            markSyncingLatest = shouldMarkRefreshing,
        )
        onSetRoute(AppRoute.CascadeChat(resolvedCid))
        if (!coordinator.isUnsentLocalNewConversation(resolvedCid) && canRefreshNow) {
            val syncKey = AndroidChatSyncKey(
                cascadeId = resolvedCid,
                summaryStepCount = summary?.stepCount ?: 0,
                summaryStatus = summary?.status,
                summaryUpdatedAtEpochMs = summary?.updatedAtEpochMs ?: 0L,
            )
            if (chatSyncDeduplicator.shouldIssue(
                    key = syncKey,
                    source = AndroidChatSyncTriggerSource.DEEP_LINK,
                    nowMonotonicMs = SystemClock.elapsedRealtime(),
                )
            ) {
                try {
                    coordinator.refreshLatestSteps(
                        cascadeId = resolvedCid,
                        knownStepCount = summary?.stepCount ?: 0,
                        isCloud = targetIsCloud,
                        instanceUuidOverride = summary?.originInstanceUuid,
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    // Surfaced via chatStore.stepLoadErrorText
                }
            }
        }
    }

    LaunchedEffect(activeCascadeId, lastMigratedCascadeIds, currentRoute) {
        val route = currentRoute
        if (!coordinator.isVerificationMode && route is AppRoute.CascadeChat) {
            val migratedTarget = lastMigratedCascadeIds[route.cascadeId]
            if (!migratedTarget.isNullOrBlank() && migratedTarget != route.cascadeId) {
                onSetRoute(AppRoute.CascadeChat(migratedTarget))
                return@LaunchedEffect
            }
            val activeCid = activeCascadeId
            if (activeCid.isNotBlank() &&
                activeCid != route.cascadeId &&
                !coordinator.chatState.value.stepsByCascadeId.containsKey(route.cascadeId)
            ) {
                onSetRoute(AppRoute.CascadeChat(activeCid))
            }
        }
    }

    val activeChatRouteId = (currentRoute as? AppRoute.CascadeChat)?.cascadeId
    val activeChatSummary by remember(coordinator, activeChatRouteId) {
        coordinator.syncState
            .map {
                if (activeChatRouteId.isNullOrBlank()) null
                else coordinator.routingSummary(activeChatRouteId)
            }
            .distinctUntilChanged()
    }.collectAsStateWithLifecycle(
        initialValue = remember(coordinator, activeChatRouteId) {
            if (activeChatRouteId.isNullOrBlank()) null
            else coordinator.routingSummary(activeChatRouteId)
        },
    )
    val hasAnyReachableRelayHost = remember(connectionState.availableRelayInstances) {
        connectionState.availableRelayInstances.any { it.status.isReachable }
    }
    val isCloudChatActive = remember(activeChatRouteId, activeChatSummary, syncProjects) {
        activeChatRouteId != null && coordinator.isSummaryCloudRuntime(activeChatRouteId, activeChatSummary)
    }
    val canSyncCloudDirectly = isCloudChatActive &&
        connectionState.hasPairedBackend &&
        connectionState.isDeviceNetworkReachable &&
        connectionState.activeHost?.channel == RemoteConnectionChannel.CLOUD_RELAY
    val isActiveChatHostOnline = remember(activeChatRouteId, activeChatSummary, isCloudChatActive, connectionState) {
        if (activeChatRouteId.isNullOrBlank()) {
            false
        } else if (isCloudChatActive) {
            connectionState.isHostScopeOnline(AgentsHostFilterScope.AntigravityCloud)
        } else {
            coordinator.isHostOnlineForSummary(activeChatSummary)
        }
    }
    var lastHandledStepRetryNonce by remember { mutableStateOf(0) }
    var lastInitialSyncedRouteId by remember { mutableStateOf<String?>(null) }
    var wasActiveChatHostOnline by remember(activeChatRouteId) { mutableStateOf(isActiveChatHostOnline) }

    LaunchedEffect(
        activeChatRouteId,
        connectionState.isConnected,
        hasAnyReachableRelayHost,
        isActiveChatHostOnline,
        canSyncCloudDirectly,
        stepSyncRetryNonce,
    ) {
        val cid = activeChatRouteId ?: return@LaunchedEffect
        val recoveredHostOnline = !wasActiveChatHostOnline && isActiveChatHostOnline
        wasActiveChatHostOnline = isActiveChatHostOnline
        if (coordinator.isVerificationMode) return@LaunchedEffect
        if (coordinator.isUnsentLocalNewConversation(cid)) {
            coordinator.chatStore.clearLoadingState(cid)
            return@LaunchedEffect
        }
        val isManualRetry = stepSyncRetryNonce != lastHandledStepRetryNonce
        lastHandledStepRetryNonce = stepSyncRetryNonce
        val source = when {
            isManualRetry -> AndroidChatSyncTriggerSource.MANUAL_RETRY
            recoveredHostOnline -> AndroidChatSyncTriggerSource.HOST_RECOVERED
            else -> AndroidChatSyncTriggerSource.OPEN_CHAT
        }
        val chatSnapshot = coordinator.chatState.value
        val summary = coordinator.routingSummary(cid)
        val decision = evaluateAndroidChatSyncTrigger(
            source = source,
            cascadeId = cid,
            isVerificationMode = coordinator.isVerificationMode,
            isUnsentLocalNewConversation = false,
            hasFailedSendForLocalPlaceholder = cid.startsWith("cas-") && chatSnapshot.lastFailedSendByCascadeId.containsKey(cid),
            canReachBackend = connectionState.isConnected || hasAnyReachableRelayHost || canSyncCloudDirectly || isActiveChatHostOnline,
            isForegroundSyncInFlight = cid in chatSnapshot.inFlightForegroundSyncCascadeIds,
            isLoadingSteps = chatSnapshot.isLoadingSteps,
            loadedSteps = chatSnapshot.stepsByCascadeId[cid].orEmpty(),
            summaryStepCount = summary?.stepCount,
            summaryStatus = summary?.status,
        )
        if (!decision.shouldSync) return@LaunchedEffect
        val syncKey = AndroidChatSyncKey(
            cascadeId = cid,
            summaryStepCount = summary?.stepCount ?: 0,
            summaryStatus = summary?.status,
            summaryUpdatedAtEpochMs = summary?.updatedAtEpochMs ?: 0L,
        )
        if (!chatSyncDeduplicator.shouldIssue(
                key = syncKey,
                source = source,
                nowMonotonicMs = SystemClock.elapsedRealtime(),
            )
        ) {
            return@LaunchedEffect
        }
        val resolvedIsCloud = coordinator.isSummaryCloudRuntime(cid, summary)
        lastInitialSyncedRouteId = cid
        try {
            if (isManualRetry) {
                if (!resolvedIsCloud &&
                    !isActiveChatHostOnline &&
                    connectionState.hasPairedBackend
                ) {
                    val probed = if (connectionState.activeHost?.channel == RemoteConnectionChannel.CLOUD_RELAY &&
                        connectionState.isDeviceNetworkReachable
                    ) {
                        runCatching { coordinator.refreshAvailableRelayHosts(verifyEndToEnd = false) }.getOrNull()
                    } else {
                        null
                    }
                    if (probed == null) {
                        runCatching { coordinator.reconnectNow() }
                    }
                }
                coordinator.refreshLatestSteps(
                    cascadeId = cid,
                    knownStepCount = summary?.stepCount ?: 0,
                    isCloud = resolvedIsCloud,
                    instanceUuidOverride = summary?.originInstanceUuid,
                )
            } else if (recoveredHostOnline) {
                coordinator.chatStore.clearStepLoadError()
                coordinator.refreshLatestSteps(
                    cascadeId = cid,
                    knownStepCount = summary?.stepCount ?: 0,
                    isCloud = resolvedIsCloud,
                    instanceUuidOverride = summary?.originInstanceUuid,
                )
            } else {
                coordinator.syncSteps(
                    cascadeId = cid,
                    knownStepCount = summary?.stepCount ?: 0,
                    isCloud = resolvedIsCloud,
                    instanceUuidOverride = summary?.originInstanceUuid,
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            // Surfaced via chatStore.stepLoadErrorText
        }
    }

    LaunchedEffect(
        activeChatRouteId,
        activeChatSummary?.stepCount,
        activeChatSummary?.status,
        activeChatSummary?.updatedAtEpochMs,
        connectionState.isConnected,
        hasAnyReachableRelayHost,
    ) {
        val cid = activeChatRouteId ?: return@LaunchedEffect
        val chatSnapshot = coordinator.chatState.value
        val summary = activeChatSummary
        val loadedSteps = chatSnapshot.stepsByCascadeId[cid].orEmpty()
        // Deduplicate initial route-open sync: the primary LaunchedEffect above owns initial load.
        if (loadedSteps.isEmpty() && lastInitialSyncedRouteId == cid) {
            return@LaunchedEffect
        }
        val decision = evaluateAndroidChatSyncTrigger(
            source = AndroidChatSyncTriggerSource.SUMMARY_ADVANCE,
            cascadeId = cid,
            isVerificationMode = coordinator.isVerificationMode,
            isUnsentLocalNewConversation = cid.startsWith("cascade-new-"),
            hasFailedSendForLocalPlaceholder = cid.startsWith("cas-") && chatSnapshot.lastFailedSendByCascadeId.containsKey(cid),
            canReachBackend = connectionState.isConnected || hasAnyReachableRelayHost || canSyncCloudDirectly,
            isForegroundSyncInFlight = cid in chatSnapshot.inFlightForegroundSyncCascadeIds,
            isLoadingSteps = chatSnapshot.isLoadingSteps,
            loadedSteps = loadedSteps,
            summaryStepCount = summary?.stepCount,
            summaryStatus = summary?.status,
        )
        if (!decision.shouldSync) return@LaunchedEffect
        if (summary?.status == CortexStepStatus.IN_PROGRESS &&
            coordinator.hasFreshRunningTail(cid, summary.originInstanceUuid, summary.stepCount)
        ) return@LaunchedEffect
        val syncKey = AndroidChatSyncKey(
            cascadeId = cid,
            summaryStepCount = summary?.stepCount ?: 0,
            summaryStatus = summary?.status,
            summaryUpdatedAtEpochMs = summary?.updatedAtEpochMs ?: 0L,
        )
        if (!chatSyncDeduplicator.shouldIssue(
                key = syncKey,
                source = AndroidChatSyncTriggerSource.SUMMARY_ADVANCE,
                nowMonotonicMs = SystemClock.elapsedRealtime(),
            )
        ) {
            return@LaunchedEffect
        }
        val resolvedIsCloud = coordinator.isSummaryCloudRuntime(cid, summary)
        try {
            coordinator.syncSteps(
                cascadeId = cid,
                knownStepCount = summary?.stepCount ?: 0,
                isCloud = resolvedIsCloud,
                instanceUuidOverride = summary?.originInstanceUuid,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            // Surfaced via chatStore.stepLoadErrorText
        }
    }

    val hasLoadedStepsForActiveChat by remember(coordinator, activeChatRouteId) {
        coordinator.chatState
            .map { activeChatRouteId != null && !it.stepsByCascadeId[activeChatRouteId].isNullOrEmpty() }
            .distinctUntilChanged()
    }.collectAsStateWithLifecycle(
        initialValue = remember(coordinator, activeChatRouteId) {
            activeChatRouteId != null && !coordinator.chatState.value.stepsByCascadeId[activeChatRouteId].isNullOrEmpty()
        },
    )
    val isForegroundSyncInFlight = activeChatRouteId != null &&
        activeChatRouteId in inFlightForegroundSyncCascadeIds
    val isActiveOrRunningChat = activeChatSummary?.status in setOf(
        CortexStepStatus.IN_PROGRESS,
        CortexStepStatus.PENDING,
        CortexStepStatus.WAITING,
        CortexStepStatus.BLOCKED,
    )
    val isInitialUncachedChatLoad = activeChatRouteId != null &&
        ((isForegroundSyncInFlight && !(isActiveOrRunningChat && hasLoadedStepsForActiveChat)) ||
            (!hasLoadedStepsForActiveChat &&
                (isLoadingSteps ||
                    activeCascadeId != activeChatRouteId ||
                    hasStepLoadError)))
    val shouldRunLiveChatStream = !coordinator.isVerificationMode &&
        !activeChatRouteId.isNullOrBlank() &&
        !activeChatRouteId.startsWith("cascade-new-") &&
        (isActiveChatHostOnline || connectionState.isConnected || canSyncCloudDirectly) &&
        !isInitialUncachedChatLoad

    DisposableEffect(activeChatRouteId, shouldRunLiveChatStream, isActiveChatHostOnline) {
        val cid = activeChatRouteId
        if (shouldRunLiveChatStream && !cid.isNullOrBlank()) {
            val summary = activeChatSummary
            coordinator.startLiveChatStream(
                cascadeId = cid,
                isCloud = coordinator.isSummaryCloudRuntime(cid, summary),
                instanceUuidOverride = summary?.originInstanceUuid,
            )
        } else {
            coordinator.stopLiveChatStream()
        }
        onDispose {
            coordinator.stopLiveChatStream()
        }
    }
}

@Composable
internal fun AppShellLifecycleEffects(
    coordinator: AntigravityCoreCoordinator,
    initialVerifyScene: EsddVerifySceneCase?,
    initialShowcaseScene: AndroidShowcaseScene?,
    currentRoute: AppRoute,
    pageBehindSignIn: AppRoute?,
    isBackAgain: Boolean,
    hasAnySummaries: Boolean,
    isDrawerOpen: Boolean,
    isDraggingDrawer: Boolean,
    drawerProgress: Animatable<Float, AnimationVector1D>,
    userExplicitlyOpenedPairing: Boolean,
    automationForms: SaveableStateHolder,
    onRequestNotificationPermission: (forceFromUserToggle: Boolean) -> Unit,
    onAutoOpenCloudReauth: (relayUrl: String) -> Unit,
    onResetToRoute: (route: AppRoute, clearOverlaysAndDrawer: Boolean) -> Unit,
    onAutoLeavePairing: () -> Unit,
) {
    val connectionState by coordinator.connectionState.collectAsStateWithLifecycle()
    val appContext = LocalContext.current
    var hasAutoOpenedCloudReauth by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(connectionState.isConnected, connectionState.activeHost?.instanceId) {
        if (!coordinator.isVerificationMode && connectionState.isConnected && connectionState.activeHost?.isOnline == true) {
            coordinator.markLaunchResumeMilestone("onlineVisible", connectionState.activeHost?.instanceId)
        }
    }
    LaunchedEffect(hasAnySummaries, connectionState.knownHosts.isNotEmpty()) {
        if (!coordinator.isVerificationMode && (hasAnySummaries || connectionState.knownHosts.isNotEmpty())) {
            coordinator.markLaunchResumeMilestone("firstContent", connectionState.activeHost?.instanceId)
            coordinator.markLaunchResumeMilestone("interactive", connectionState.activeHost?.instanceId)
        }
    }
    LaunchedEffect(coordinator, initialVerifyScene, initialShowcaseScene) {
        coordinator.userTaskDispatchEvents.collect {
            val currentAppearance = coordinator.settingsStore.state.value.appearance
            val currentConnection = coordinator.connectionState.value
            if (initialVerifyScene == null &&
                initialShowcaseScene == null &&
                !coordinator.isVerificationMode &&
                (currentConnection.hasPairedBackend || currentConnection.isConnected) &&
                (currentAppearance.notificationsEnabled || currentAppearance.liveUpdatesEnabled)
            ) {
                onRequestNotificationPermission(false)
            }
        }
    }

    LaunchedEffect(coordinator) {
        if (!isBackAgain || coordinator.isVerificationMode) return@LaunchedEffect
        if (coordinator.chatState.value.activeCascadeId.isBlank()) {
            val route = currentRoute
            val isLost = route == AppRoute.StructuredQuestion || route == AppRoute.PlanReview || route == AppRoute.TurnDiffReview ||
                (route is AppRoute.CascadeChat && route.cascadeId.startsWith("cascade-new-"))
            if (isLost) {
                onResetToRoute(AppRoute.NewConversationHome, false)
            } else if (route is AppRoute.CascadeChat) {
                coordinator.chatStore.setActiveCascade(route.cascadeId)
            }
        }
        coordinator.isLaunchDataReady.first { it }
        val hasComputer = coordinator.connectionState.value.let { it.hasPairedBackend || it.isConnected }
        val needsNoComputer = currentRoute == AppRoute.Pairing || currentRoute is AppRoute.CloudRelaySignIn || currentRoute == AppRoute.Settings
        if (!hasComputer && !needsNoComputer && coordinator.syncState.value.summaries.isEmpty()) {
            drawerProgress.snapTo(0f)
            onResetToRoute(AppRoute.Pairing, true)
        }
    }

    val openAutomationForm = (if (currentRoute is AppRoute.CloudRelaySignIn) pageBehindSignIn else currentRoute)
        ?.takeIf { it.isAutomationForm }?.toString()
    var keptAutomationForm by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(openAutomationForm) {
        keptAutomationForm?.takeIf { it != openAutomationForm }?.let(automationForms::removeState)
        keptAutomationForm = openAutomationForm
    }

    LaunchedEffect(currentRoute) {
        val chatRoute = currentRoute as? AppRoute.CascadeChat
        coordinator.setForegroundViewedCascadeId(chatRoute?.cascadeId)
        if (chatRoute != null && chatRoute.cascadeId.isNotBlank()) {
            AndroidNotificationDispatcher.clearAlertNotification(appContext, chatRoute.cascadeId)
            if (!coordinator.isVerificationMode) {
                coordinator.markConversationViewed(chatRoute.cascadeId)
            }
        }
    }

    LaunchedEffect(
        initialVerifyScene,
        connectionState.hasPairedBackend,
        connectionState.requiresCloudSignIn,
        connectionState.isConnecting,
        connectionState.lifecyclePhase,
    ) {
        if (!connectionState.requiresCloudSignIn) {
            hasAutoOpenedCloudReauth = false
        } else if (initialVerifyScene == null &&
            !coordinator.isVerificationMode &&
            connectionState.hasPairedBackend &&
            !connectionState.isConnecting &&
            connectionState.lifecyclePhase !is ConnectionLifecyclePhase.Connecting &&
            !hasAutoOpenedCloudReauth &&
            currentRoute !is AppRoute.CloudRelaySignIn
        ) {
            hasAutoOpenedCloudReauth = true
            val relayUrl = connectionState.activeHost?.endpointUrl
                ?.takeIf { it.startsWith("https://") }
                ?: SapisidHashGenerator.DEFAULT_ORIGIN
            onAutoOpenCloudReauth(relayUrl)
        }
    }

    LaunchedEffect(isDrawerOpen) {
        if (isDrawerOpen && !coordinator.isVerificationMode) {
            // Wait until the settle spring finishes so network & preload work never competes
            // with drawer motion frames on finger release.
            snapshotFlow { !isDraggingDrawer && drawerProgress.value >= 0.99f }.first { it }
            coordinator.scheduleConversationPreload()
            try {
                coordinator.refreshAvailableRelayHostsIfStale(
                    minIntervalMs = 5_000L,
                    verifyEndToEnd = false,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Best-effort live host status refresh on drawer open.
            }
            try {
                coordinator.refreshConversationsForDrawerIfNeeded(minIntervalMs = 8_000L)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Best-effort conversation list refresh on drawer open.
            }
        }
    }

    LaunchedEffect(
        initialVerifyScene,
        initialShowcaseScene,
        connectionState.hasPairedBackend,
        connectionState.isConnected,
        hasAnySummaries,
    ) {
        if (initialVerifyScene == null &&
            initialShowcaseScene == null &&
            !userExplicitlyOpenedPairing &&
            currentRoute == AppRoute.Pairing &&
            (connectionState.isConnected || connectionState.hasPairedBackend || hasAnySummaries)
        ) {
            onAutoLeavePairing()
        }
    }
}
