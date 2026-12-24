package dev.antigravity.android.ui.chat

import android.os.SystemClock
import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.BorderStroke
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.neverEqualPolicy
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.Role
import dev.antigravity.android.core.ui.components.PocketIonSwitch
import dev.antigravity.android.core.ui.icons.LineGlyphs
import dev.antigravity.android.core.ui.icons.SolidGlyphs
import dev.antigravity.android.core.ui.motion.AntigravityMotion
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Difference
import androidx.compose.material.icons.rounded.ForkLeft
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PriorityHigh
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Unarchive
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.pullToRefresh
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.rounded.Close
import dev.antigravity.android.core.platform.AndroidPowerStateProvider
import dev.antigravity.android.core.ui.components.AntigravityBackButton
import dev.antigravity.android.core.ui.components.AntigravityFileIcon
import dev.antigravity.android.core.ui.components.AntigravityFloatingLoadingPill
import dev.antigravity.android.core.ui.components.AntigravityPullToRefreshIndicator
import dev.antigravity.android.core.ui.components.AntigravityScrollOcclusionMetrics
import dev.antigravity.android.core.ui.components.AntigravityScrollToBottomOverlay
import dev.antigravity.android.core.ui.components.AntigravitySurfaceCard
import androidx.compose.runtime.CompositionLocalProvider
import dev.antigravity.android.core.ui.components.AndroidInlineWebViewPool
import dev.antigravity.android.core.ui.components.EmbedHost
import dev.antigravity.android.core.ui.components.LocalEmbedHost
import dev.antigravity.android.core.ui.components.LocalEmbedResourceMoreLoader
import dev.antigravity.android.core.ui.components.LocalEmbedResourceResolver
import dev.antigravity.android.core.ui.components.LocalIsParentListScrolling
import dev.antigravity.android.core.ui.components.LocalOpenSwarmBoardHandler
import dev.antigravity.android.core.ui.components.PocketIonBrandRingSpinner
import dev.antigravity.android.core.ui.components.PocketIonButtonSize
import dev.antigravity.android.core.ui.components.PocketIonDestructiveButton
import dev.antigravity.android.core.ui.components.PocketIonFloatingMenu
import dev.antigravity.android.core.ui.components.PocketIonFloatingMenuRow
import dev.antigravity.android.core.ui.components.PocketIonModalDialog
import dev.antigravity.android.core.ui.components.PocketIonPrimaryButton
import dev.antigravity.android.core.ui.components.PocketIonTextActionButton
import dev.antigravity.android.core.ui.components.RemoteArtifactPreviewDialog
import dev.antigravity.android.core.ui.components.animateScrollToBottom
import dev.antigravity.android.core.ui.components.antigravityDismissKeyboardOnTap
import dev.antigravity.android.core.ui.components.rememberIsLazyListContentOccludedBelow
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.shared.protocol.DesktopVersionCompatibilityEvaluator
import dev.antigravity.android.BuildConfig
import dev.antigravity.android.core.ui.theme.PocketIonAccentSlot
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.domain.FailedSendRequest
import dev.antigravity.shared.domain.HistoryPaginationPhase
import dev.antigravity.shared.domain.HistoryPaginationTopState
import dev.antigravity.shared.domain.OutboxRetryStatus
import dev.antigravity.shared.model.AgentPermissionPreset
import dev.antigravity.shared.model.AgentsHostFilterScope
import dev.antigravity.shared.protocol.HostBusinessSyncState
import dev.antigravity.android.ui.ApprovalCheckButton
import dev.antigravity.android.ui.connectionLostText
import dev.antigravity.android.ui.hostStatusSlot
import dev.antigravity.android.ui.hostStatusText
import dev.antigravity.shared.model.CascadeTimelineRow
import dev.antigravity.shared.model.localizedTitle
import dev.antigravity.shared.model.CascadeDisplayItem
import dev.antigravity.android.core.ui.motion.antigravityInteractiveScrollDismissIme
import dev.antigravity.shared.domain.ChatHistoryPagingConstants
import dev.antigravity.shared.domain.ChatViewportHistory
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.ComposerAttachmentChip
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.ForkConversationTarget
import dev.antigravity.android.core.ui.components.PocketIonConfirmDialog
import dev.antigravity.shared.model.ConversationMenuModel
import dev.antigravity.shared.model.ConversationMenuSurface
import dev.antigravity.shared.model.InteractionDecision
import dev.antigravity.shared.model.MessageDeliveryStrategy
import dev.antigravity.shared.model.PendingDraftConversation
import dev.antigravity.shared.model.ProjectRuntimeTarget
import dev.antigravity.shared.model.ProjectWorkspace
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.model.RepoBranchesSnapshot
import dev.antigravity.shared.model.RequestedInteraction
import dev.antigravity.shared.model.RevertCodeActionType
import dev.antigravity.shared.model.RevertPreviewResult
import dev.antigravity.shared.model.PromptCapsuleKind
import dev.antigravity.shared.model.SlashCommandExecutionKind
import dev.antigravity.shared.model.StepInterval
import dev.antigravity.shared.model.SlashCommandItem
import dev.antigravity.shared.model.StepDisplayPathFormatter
import dev.antigravity.shared.model.StepPlanStatus
import dev.antigravity.shared.model.availableForkTargets
import dev.antigravity.shared.model.canForkAssistantStep
import dev.antigravity.shared.protocol.ConnectionPowerPolicy
import dev.antigravity.shared.protocol.MessageDeliveryAnomalyKind
import dev.antigravity.shared.protocol.MessageDeliveryDiagnostics
import dev.antigravity.shared.protocol.NetworkQualityBudget
import dev.antigravity.shared.protocol.NetworkQualityTier
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext


private data class ChatTimelineScrollCounts(
    val renderedRowCount: Int,
    val hiddenPrefixCount: Int,
    val hasTopLoadEarlierItem: Boolean = hiddenPrefixCount > 0,
    val subagentWaitingItemCount: Int,
    val hasTrailingLiveRunningLine: Boolean = false,
    val hasTrailingQueuedBubbles: Boolean = false,
    val hasTrailingOfflineLiveLine: Boolean = false,
    val hasTrailingBackgroundTasks: Boolean = false,
) {
    val expectedLastIndex: Int
        get() = (renderedRowCount - 1) +
            (if (hasTopLoadEarlierItem) 1 else 0) +
            subagentWaitingItemCount +
            (if (hasTrailingLiveRunningLine) 1 else 0) +
            (if (hasTrailingQueuedBubbles) 1 else 0) +
            (if (hasTrailingOfflineLiveLine) 1 else 0) +
            (if (hasTrailingBackgroundTasks) 1 else 0)
}

/**
 * Pure policy governing pull-to-refresh eligibility on the conversation screen.
 * Mirrors iOS `ChatPullToRefreshPolicy`: disables pull-to-refresh while initial loading,
 * foreground sync, older-message pagination, streaming, or host reconnect is active so
 * state and step data never collide.
 */
internal data class ChatPullToRefreshPolicy(
    val canSupportPullToRefresh: Boolean,
    val isBusy: Boolean,
    val canStartRefresh: Boolean,
    val isRefreshControlEnabled: Boolean,
)

internal fun evaluateChatPullToRefreshPolicy(
    isVerificationMode: Boolean,
    hasPendingDraft: Boolean,
    activeCascadeId: String,
    isUnsentLocalNewConversation: Boolean,
    hasPairedOrConnectedBackend: Boolean,
    isLoadingSteps: Boolean,
    hasInFlightStepSync: Boolean,
    isLoadingOlderMessages: Boolean,
    hiddenPrefixCount: Int,
    isCascadeStreaming: Boolean,
    isConnectingToBackend: Boolean,
    isRefreshingRelayHosts: Boolean,
    isPullRefreshing: Boolean,
    hasUnloadedPrefixOnShortList: Boolean = false,
): ChatPullToRefreshPolicy {
    val canSupport = !isVerificationMode &&
        !hasPendingDraft &&
        activeCascadeId.isNotBlank() &&
        !isUnsentLocalNewConversation &&
        hasPairedOrConnectedBackend
    val busy = isLoadingSteps ||
        hasInFlightStepSync ||
        isLoadingOlderMessages ||
        hiddenPrefixCount > 0 ||
        hasUnloadedPrefixOnShortList ||
        isCascadeStreaming ||
        isConnectingToBackend ||
        isRefreshingRelayHosts
    val canStart = canSupport && !busy && !isPullRefreshing
    // Keep the pull-to-refresh control enabled while an active pull-to-refresh is running
    // so Compose doesn't dismiss the indicator mid-refresh when `isLoadingSteps` turns true.
    val controlEnabled = canSupport && (isPullRefreshing || !busy)
    return ChatPullToRefreshPolicy(
        canSupportPullToRefresh = canSupport,
        isBusy = busy,
        canStartRefresh = canStart,
        isRefreshControlEnabled = controlEnabled,
    )
}

internal const val CHAT_TAIL_WINDOW_DEFAULT_PAGE_SIZE: Int = 60
internal const val CHAT_EARLIER_SERVER_PRELOAD_ITEM_THRESHOLD: Int = 4

internal data class ChatTailWindowResolution(
    val hiddenPrefixCount: Int,
    val nextAnchoredTopItemId: String?,
    val nextAnchoredHiddenPrefixCount: Int,
    val didBackfillHistoryPrepend: Boolean,
)

/**
 * Mirrors iOS `ChatTailWindowPolicy`: pins the top boundary of the rendered slice by
 * [anchoredTopItemId] so appending new messages or streaming steps at the tail never evicts
 * items from the top of `LazyColumn`, while re-anchoring cleanly on history backfill prepends.
 */
internal fun resolveChatTailWindow(
    itemIds: List<String>,
    anchoredTopItemId: String?,
    anchoredHiddenPrefixCount: Int,
    previousTotalCount: Int,
    pageSize: Int = CHAT_TAIL_WINDOW_DEFAULT_PAGE_SIZE,
    disableWindowing: Boolean = false,
    revealPrependedPrefix: Boolean = false,
    isAutoScrollPinnedToBottom: Boolean = true,
): ChatTailWindowResolution {
    val safePageSize = pageSize.coerceAtLeast(1)
    if (itemIds.isEmpty()) {
        return ChatTailWindowResolution(
            hiddenPrefixCount = 0,
            nextAnchoredTopItemId = null,
            nextAnchoredHiddenPrefixCount = 0,
            didBackfillHistoryPrepend = false,
        )
    }
    if (disableWindowing) {
        return ChatTailWindowResolution(
            hiddenPrefixCount = 0,
            nextAnchoredTopItemId = itemIds[0],
            nextAnchoredHiddenPrefixCount = 0,
            didBackfillHistoryPrepend = false,
        )
    }
    if (anchoredTopItemId != null) {
        val foundIdx = itemIds.indexOf(anchoredTopItemId)
        if (foundIdx >= 0) {
            val prependedAboveAnchor = foundIdx - anchoredHiddenPrefixCount
            val previousVisibleCount = (previousTotalCount - anchoredHiddenPrefixCount).coerceAtLeast(0)
            if (revealPrependedPrefix && anchoredHiddenPrefixCount == 0 && prependedAboveAnchor > 0) {
                val startIdx = (foundIdx - safePageSize).coerceAtLeast(0)
                return ChatTailWindowResolution(
                    hiddenPrefixCount = startIdx,
                    nextAnchoredTopItemId = itemIds[startIdx],
                    nextAnchoredHiddenPrefixCount = startIdx,
                    didBackfillHistoryPrepend = false,
                )
            }
            if (isAutoScrollPinnedToBottom &&
                prependedAboveAnchor >= 3 &&
                previousVisibleCount < minOf(safePageSize, 10)
            ) {
                val startIdx = (itemIds.size - safePageSize).coerceAtLeast(0)
                return ChatTailWindowResolution(
                    hiddenPrefixCount = startIdx,
                    nextAnchoredTopItemId = itemIds[startIdx],
                    nextAnchoredHiddenPrefixCount = startIdx,
                    didBackfillHistoryPrepend = true,
                )
            }
            val remainingVisible = itemIds.size - foundIdx
            if (foundIdx > 0 && remainingVisible < minOf(safePageSize, 15) && itemIds.size < previousTotalCount) {
                val startIdx = (itemIds.size - safePageSize).coerceAtLeast(0)
                return ChatTailWindowResolution(
                    hiddenPrefixCount = startIdx,
                    nextAnchoredTopItemId = itemIds[startIdx],
                    nextAnchoredHiddenPrefixCount = startIdx,
                    didBackfillHistoryPrepend = false,
                )
            }
            return ChatTailWindowResolution(
                hiddenPrefixCount = foundIdx,
                nextAnchoredTopItemId = anchoredTopItemId,
                nextAnchoredHiddenPrefixCount = foundIdx,
                didBackfillHistoryPrepend = false,
            )
        }
        val startIdx = (itemIds.size - safePageSize).coerceAtLeast(0)
        val didPrepend = (itemIds.size - previousTotalCount >= 3) && itemIds[0] != anchoredTopItemId
        return ChatTailWindowResolution(
            hiddenPrefixCount = startIdx,
            nextAnchoredTopItemId = itemIds[startIdx],
            nextAnchoredHiddenPrefixCount = startIdx,
            didBackfillHistoryPrepend = didPrepend,
        )
    }
    val startIdx = (itemIds.size - safePageSize).coerceAtLeast(0)
    return ChatTailWindowResolution(
        hiddenPrefixCount = startIdx,
        nextAnchoredTopItemId = itemIds[startIdx],
        nextAnchoredHiddenPrefixCount = startIdx,
        didBackfillHistoryPrepend = false,
    )
}

internal fun expandOlderChatTailWindow(
    itemIds: List<String>,
    currentHiddenPrefixCount: Int,
    pageSize: Int = CHAT_TAIL_WINDOW_DEFAULT_PAGE_SIZE,
): Pair<Int, String?> {
    if (itemIds.isEmpty()) return 0 to null
    val clampedCurrent = currentHiddenPrefixCount.coerceIn(0, itemIds.lastIndex)
    val nextStartIdx = (clampedCurrent - pageSize.coerceAtLeast(1)).coerceAtLeast(0)
    return nextStartIdx to itemIds[nextStartIdx]
}

internal const val CHAT_EARLIER_SERVER_IDLE_PRELOAD_DELAY_MS: Long = 1_200L

/**
 * Mirrors iOS `ChatEarlierServerHistoryAutoLoadPolicy.shouldIdlePreload`: triggers a single
 * silent background preload of one preceding server history page after initial scroll settles
 * on an idle tail-hydrated chat so scrolling upward expands instantaneously from memory.
 */
internal fun shouldIdlePreloadEarlierServerHistory(
    hasSettledInitialScroll: Boolean,
    hiddenPrefixCount: Int,
    hasUnloadedServerHistoryPrefix: Boolean,
    firstStepIndex: Int,
    isCascadeStreaming: Boolean,
    isLoadingSteps: Boolean,
    isLoadingEarlierServerHistory: Boolean,
    isLoadingOlderMessages: Boolean,
    isPullRefreshing: Boolean,
    isAwaitingHistoricalPrefix: Boolean,
    isNetworkReachable: Boolean,
    isLowPowerMode: Boolean,
    isVerificationMode: Boolean,
    isCloudSession: Boolean,
    hasAlreadyIdlePreloaded: Boolean,
    failedBeforeStepIndex: Int?,
): Boolean {
    if (!hasSettledInitialScroll ||
        hasAlreadyIdlePreloaded ||
        hiddenPrefixCount > 0 ||
        !hasUnloadedServerHistoryPrefix ||
        firstStepIndex <= 0 ||
        isCascadeStreaming ||
        isLoadingSteps ||
        isLoadingEarlierServerHistory ||
        isLoadingOlderMessages ||
        isPullRefreshing ||
        isAwaitingHistoricalPrefix ||
        !isNetworkReachable ||
        isLowPowerMode ||
        isVerificationMode ||
        isCloudSession
    ) {
        return false
    }
    if (failedBeforeStepIndex != null && failedBeforeStepIndex == firstStepIndex) {
        return false
    }
    return true
}

/**
 * Mirrors iOS `ChatEarlierServerHistoryAutoLoadPolicy.shouldAutoLoad`: triggers paged server
 * history preload as the user scrolls near the top of a tail-hydrated chat, while preventing
 * bottom-pinned auto-fetches, concurrent requests, and infinite retry loops on error.
 */
internal fun shouldAutoLoadEarlierServerHistory(
    hasSettledInitialScroll: Boolean,
    hiddenPrefixCount: Int,
    hasUnloadedServerHistoryPrefix: Boolean,
    firstStepIndex: Int,
    isAutoScrollPinnedToBottom: Boolean,
    firstVisibleItemIndex: Int,
    preloadItemThreshold: Int = CHAT_EARLIER_SERVER_PRELOAD_ITEM_THRESHOLD,
    isLoadingSteps: Boolean,
    isLoadingEarlierServerHistory: Boolean,
    isLoadingOlderMessages: Boolean,
    isPullRefreshing: Boolean,
    isProgrammaticScroll: Boolean,
    isAwaitingHistoricalPrefix: Boolean,
    isNetworkReachable: Boolean,
    failedBeforeStepIndex: Int?,
): Boolean {
    if (!hasSettledInitialScroll ||
        hiddenPrefixCount > 0 ||
        !hasUnloadedServerHistoryPrefix ||
        firstStepIndex <= 0 ||
        isAutoScrollPinnedToBottom ||
        !isNetworkReachable ||
        isLoadingSteps ||
        isLoadingEarlierServerHistory ||
        isLoadingOlderMessages ||
        isPullRefreshing ||
        isProgrammaticScroll ||
        isAwaitingHistoricalPrefix
    ) {
        return false
    }
    if (failedBeforeStepIndex != null && failedBeforeStepIndex == firstStepIndex) {
        return false
    }
    return firstVisibleItemIndex <= preloadItemThreshold.coerceAtLeast(0)
}

/**
 * Mirrors iOS `ChatTailWindowPolicy.resolveTopPrependAnchorId`: returns the topmost visible
 * content row ID only when rows were genuinely prepended above it (ignoring mid-list expansions
 * such as opening a `Worked for` evidence group).
 */
internal fun resolveChatTopPrependAnchorId(
    previousContentIds: List<String>,
    newContentIds: List<String>,
    visibleOrderedContentIds: List<String>,
    isAutoScrollPinnedToBottom: Boolean,
): String? {
    if (isAutoScrollPinnedToBottom) return null
    val topVisibleId = visibleOrderedContentIds.firstOrNull() ?: return null
    val oldContentIdx = previousContentIds.indexOf(topVisibleId)
    val newContentIdx = newContentIds.indexOf(topVisibleId)
    if (oldContentIdx < 0 || newContentIdx <= oldContentIdx) return null
    return topVisibleId
}

/**
 * UE07_CHAT_AND_COMPOSER: Primary Cascade Chat screen featuring Material 3 TopAppBar with
 * `•••` overflow menu (Artifacts with diff counts as the first row), trajectory `LazyColumn`
 * (process-layer steps, Markdown prose, Implementation Plan, quiet offline reconnecting live
 * line, docked approval panel, forward-compatible unknown step & generic fallback interaction
 * gates), and docked Material 3 `ChatComposer`.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CascadeChatScreen(
    coordinator: AntigravityCoreCoordinator,
    onBack: () -> Unit,
    onOpenDiffReview: () -> Unit,
    onOpenPlanReview: () -> Unit,
    onOpenFileDiff: (filePath: String, stepIndex: Int?) -> Unit = { _, _ -> },
    onOpenAddContext: () -> Unit,
    onOpenModelAndMode: () -> Unit,
    onOpenPermissionsPreset: () -> Unit = {},
    onOpenOverview: () -> Unit,
    onOpenSideQuestion: () -> Unit,
    onOpenSwarmBoard: () -> Unit,
    onOpenActivityCenter: () -> Unit = {},
    onOpenVoiceMode: () -> Unit = {},
    onOpenCustomizations: () -> Unit = {},
    onOpenConversation: (String) -> Unit = {},
    mentionTriggerNonce: Int = 0,
    slashTriggerNonce: Int = 0,
    forceSlashPopupNonce: Int = 0,
    onBiometricPrompt: (title: String, onSuccess: () -> Unit) -> Unit,
    onRetryLoadSteps: () -> Unit = {},
    sendScope: CoroutineScope? = null,
    readingPlaceKeeper: ChatReadingPlaceKeeper? = null,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val connectionState by coordinator.connectionState.collectAsStateWithLifecycle()
    val chatScrollGate = remember(coordinator) { ChatScrollLiveUpdateGate() }
    val chatState by remember(coordinator, chatScrollGate) {
        chatScrollGate.gatedFlow(
            source = coordinator.chatState,
            isVerificationMode = { coordinator.isVerificationMode },
        )
    }.collectAsStateWithLifecycle(initialValue = remember(coordinator) { coordinator.chatState.value })
    val pendingApprovalChecks by coordinator.pendingApprovalChecks.collectAsStateWithLifecycle()
    val approvalCheckProgress by coordinator.approvalCheckProgress.collectAsStateWithLifecycle()
    val syncProjects by remember(coordinator) {
        coordinator.syncState.map { it.projects }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(
        initialValue = remember(coordinator) { coordinator.syncState.value.projects },
    )
    val syncWorkspaces by remember(coordinator) {
        coordinator.syncState.map { it.workspaces }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(
        initialValue = remember(coordinator) { coordinator.syncState.value.workspaces },
    )
    val workspaceState by coordinator.workspaceStore.state.collectAsStateWithLifecycle()
    val settingsState by coordinator.settingsStore.state.collectAsStateWithLifecycle()
    val orchState by coordinator.orchestrationStore.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val effectiveSendScope = sendScope ?: scope
    // Keyboard dismissal on route exit is centralized in AntigravityAppRoot.navigateBack()/navigateTo()
    // to avoid redundant Binder IME hide/clearFocus IPCs during back transitions.

    val activePendingDraft = if (chatState.activeCascadeId.isBlank()) chatState.pendingDraftConversation else null
    val activeCascadeId = if (activePendingDraft != null) "" else chatState.activeCascadeId.ifBlank { "cas-rate-limiter" }
    // Keep per-keystroke composer edits local and debounce store writes (180ms) so typing
    // never forces full-store StateFlow emissions across unrelated chat observers on every key.
    var localDraftText by remember(activeCascadeId) { mutableStateOf(chatState.draftInputText) }
    var dismissedCompatKeys by remember { mutableStateOf(setOf<String>()) }
    var showCompatGuideSheet by remember { mutableStateOf(false) }
    var hasPendingLocalDraftEdit by remember(activeCascadeId) { mutableStateOf(false) }
    LaunchedEffect(chatState.draftInputText) {
        if (chatState.draftInputText != localDraftText) {
            localDraftText = chatState.draftInputText
            hasPendingLocalDraftEdit = false
        }
    }
    LaunchedEffect(localDraftText, coordinator.isVerificationMode) {
        if (localDraftText == coordinator.chatState.value.draftInputText) {
            hasPendingLocalDraftEdit = false
            return@LaunchedEffect
        }
        if (localDraftText.isEmpty() || coordinator.isVerificationMode) {
            coordinator.chatStore.setDraftInputText(localDraftText)
            hasPendingLocalDraftEdit = false
        } else {
            delay(180)
            if (coordinator.chatState.value.activeCascadeId == activeCascadeId &&
                localDraftText != coordinator.chatState.value.draftInputText
            ) {
                coordinator.chatStore.setDraftInputText(localDraftText)
            }
            hasPendingLocalDraftEdit = false
        }
    }
    DisposableEffect(activeCascadeId) {
        onDispose {
            // Only flush unpersisted local keystrokes back to the SAME cascade when leaving the screen;
            // when switching to another cascade or PendingDraftConversation, the store already holds the new draft.
            if (hasPendingLocalDraftEdit &&
                coordinator.chatState.value.activeCascadeId == activeCascadeId &&
                localDraftText != coordinator.chatState.value.draftInputText
            ) {
                coordinator.chatStore.setDraftInputText(localDraftText)
            }
        }
    }
    val isLiveOrPaired = !coordinator.isVerificationMode && (connectionState.hasPairedBackend || connectionState.isConnected)
    val activeSummaryState by remember(coordinator, activePendingDraft, activeCascadeId, isLiveOrPaired) {
        coordinator.syncState
            .map { state ->
                if (activePendingDraft != null) {
                    null
                } else {
                    state.summaries.firstOrNull {
                        it.cascadeId == activeCascadeId ||
                            dev.antigravity.shared.model.AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, activeCascadeId)
                    } ?: if (isLiveOrPaired) null else state.summaries.firstOrNull()
                }
            }
            .distinctUntilChanged()
    }.collectAsStateWithLifecycle(
        initialValue = remember(coordinator, activePendingDraft, activeCascadeId, isLiveOrPaired) {
            if (activePendingDraft != null) {
                null
            } else {
                val initialSummaries = coordinator.syncState.value.summaries
                initialSummaries.firstOrNull {
                    it.cascadeId == activeCascadeId ||
                        dev.antigravity.shared.model.AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, activeCascadeId)
                } ?: if (isLiveOrPaired) null else initialSummaries.firstOrNull()
            }
        },
    )
    val activeSummary = coordinator.withSwarmOwner(activeCascadeId, activeSummaryState)
    val resolvedIsCloud = remember(
        activePendingDraft,
        activeCascadeId,
        activeSummary,
        workspaceState.projects,
        syncProjects,
        connectionState.selectedHostScope,
    ) {
        activePendingDraft?.isCloud ?: coordinator.isSummaryCloudRuntime(activeCascadeId, activeSummary)
    }

    val rawTitle = activePendingDraft?.title
        ?: activeSummary?.let { coordinator.displayTitleForSummary(it) }
        ?: if (coordinator.isVerificationMode) "Add rate limiter" else tr("Conversation", "对话")
    val headerTitle = if (rawTitle == "Add rate limiter to /transfers") "Add rate limiter" else rawTitle
    val rawHostLabel = activePendingDraft?.originHostName
        ?: activeSummary?.originHostName
        ?: connectionState.activeHost?.hostname
        ?: "Desktop"
    val cleanHostLabel = rawHostLabel
        .removePrefix("Offline · ")
        .removePrefix("Connecting · ")
        .ifBlank { "Desktop" }
    val isActiveSessionHostOnline = remember(activePendingDraft, activeSummary, resolvedIsCloud, connectionState) {
        when {
            activePendingDraft != null -> coordinator.isPendingDraftTargetHostOnline(activePendingDraft)
            resolvedIsCloud -> connectionState.isHostScopeOnline(AgentsHostFilterScope.AntigravityCloud)
            else -> coordinator.isHostOnlineForSummary(activeSummary)
        }
    }
    val isPendingDraftSendBlocked = activePendingDraft != null &&
        !coordinator.isVerificationMode &&
        (connectionState.hasPairedBackend || connectionState.isConnected) &&
        (!connectionState.isDeviceNetworkReachable || !isActiveSessionHostOnline)
    val pairedLocalHosts = remember(connectionState.knownHosts, connectionState.activeHost) {
        coordinator.pairedLocalHosts()
    }
    val draftSelectableProjects = remember(
        activePendingDraft,
        workspaceState.projects,
        syncProjects,
        pairedLocalHosts,
        connectionState.knownHosts,
        connectionState.activeHost,
    ) {
        val draft = activePendingDraft ?: return@remember emptyList<ProjectWorkspace>()
        val targetScope = AgentsHostFilterScope.LocalHost(
            id = draft.originInstanceUuid ?: connectionState.activeHost?.instanceId.orEmpty(),
            name = draft.originHostName ?: cleanHostLabel,
        )
        (workspaceState.projects + syncProjects)
            .distinctBy { it.id }
            .filter { proj ->
                proj.runtime != ProjectRuntimeTarget.CLOUD &&
                    !proj.isNoProject &&
                    (pairedLocalHosts.size <= 1 || coordinator.projectMatchesHostScope(proj, targetScope))
            }
    }
    val canReplayQueuedNow = remember(activeCascadeId, activeSummary, resolvedIsCloud, connectionState) {
        coordinator.canReplayQueuedMessageNow(
            cascadeId = activeCascadeId,
            summary = activeSummary,
            isCloudOverride = resolvedIsCloud,
        )
    }
    val effectiveHeaderHostLabel = when {
        resolvedIsCloud -> {
            val base = if (connectionState.hasPairedBackend || connectionState.isConnected) "Antigravity" else "Cloud"
            if (!coordinator.isVerificationMode && connectionState.hasPairedBackend && !isActiveSessionHostOnline) {
                if (connectionState.isConnecting) "Connecting · $base" else "Offline · $base"
            } else {
                base
            }
        }
        !coordinator.isVerificationMode && connectionState.hasPairedBackend && !isActiveSessionHostOnline ->
            if (connectionState.isConnecting) "Connecting · $cleanHostLabel" else "Offline · $cleanHostLabel"
        else -> cleanHostLabel
    }
    val fallbackProjectSlug = workspaceState.projects.firstOrNull { it.id == workspaceState.selectedProjectId }?.id
        ?: syncProjects.firstOrNull { it.id == workspaceState.selectedProjectId }?.id
        ?: if (coordinator.isVerificationMode) "ledger-svc" else dev.antigravity.shared.model.AntigravityCloudDetector.NO_PROJECT_DISPLAY_NAME
    val rawHeaderProject = activePendingDraft?.projectName ?: activeSummary?.projectSlug ?: fallbackProjectSlug
    val displayHeaderProject = dev.antigravity.shared.model.AntigravityCloudDetector.displayProjectLabel(
        rawSlug = rawHeaderProject,
        fallback = tr(dev.antigravity.shared.model.AntigravityCloudDetector.NO_PROJECT_DISPLAY_NAME, "最近"),
    )
    val headerSubtitle = "$displayHeaderProject · $effectiveHeaderHostLabel"
    val totalAdditions = activeSummary?.totalAdditions ?: if (isLiveOrPaired) 0 else 128
    val totalDeletions = activeSummary?.totalDeletions ?: if (isLiveOrPaired) 0 else 14

    val storeDisplayItems = chatState.activeDisplayItems
    val rawDisplayItems = remember(
        activeCascadeId,
        chatState.activeTimelineRevision,
        System.identityHashCode(chatState.activeSteps),
        chatState.activeSteps.size,
        System.identityHashCode(storeDisplayItems),
        storeDisplayItems.size,
    ) {
        ChatRawDisplayItems(
            resolveEffectiveDisplayItems(
                steps = chatState.activeSteps,
                storeDisplayItems = storeDisplayItems,
            ),
        )
    }
    val lang = LocalAppLanguage.current
    val scopedModelCascadeId = activeCascadeId.ifBlank { null }
    val effectiveModelId = settingsState.effectiveModelIdFor(scopedModelCascadeId)
    val effectiveEffort = settingsState.effectiveEffortFor(scopedModelCascadeId)
    val modelPillParts = formatComposerModelPillParts(
        model = settingsState.effectiveModelFor(scopedModelCascadeId),
        selectedEffort = effectiveEffort,
    )
    val activePermissionPreset = settingsState.effectivePermissionPresetFor(
        cascadeId = activeCascadeId,
        isRemote = resolvedIsCloud,
        summaryOverride = activeSummary?.permissionPreset,
    )
    val permissionLabel = activePermissionPreset.localizedTitle(lang)
    val voiceController = rememberVoiceDictationController()
    // Set when a screen on top of this chat has closed: the list goes back to where the reader was.
    val returnPlace = remember(activeCascadeId) { readingPlaceKeeper?.placeFor(activeCascadeId) }
    var isReturningToPlace by remember(activeCascadeId) { mutableStateOf(returnPlace != null) }
    var isAutoScrollPinnedToBottom by remember(activeCascadeId) { mutableStateOf(returnPlace == null) }
    LaunchedEffect(isAutoScrollPinnedToBottom) {
        chatScrollGate.setPinnedToBottom(isAutoScrollPinnedToBottom)
    }
    var userSendScrollNonce by remember(activeCascadeId) { mutableIntStateOf(0) }
    var pendingRevertStepIndex by remember(activeCascadeId) { mutableStateOf<Int?>(null) }
    var revertConversationOnlyPref by remember { mutableStateOf(false) }
    var isForkUnsupported by remember(activeCascadeId, activeSummary?.originInstanceUuid) { mutableStateOf(false) }
    LaunchedEffect(
        activeCascadeId,
        activeSummary?.originInstanceUuid,
        connectionState.isConnected,
        chatState.isForkingConversation,
    ) {
        val client = coordinator.connectionStore.activeClient()
        isForkUnsupported = client?.capabilityProfile(activeSummary?.originInstanceUuid)
            ?.isMethodKnownUnsupported("ForkConversation") == true
    }
    var isHeaderMoreMenuExpanded by remember(activeCascadeId) { mutableStateOf(false) }
    var isHeaderForkSubmenuExpanded by remember(activeCascadeId, isHeaderMoreMenuExpanded) { mutableStateOf(false) }
    var isHostInfoPopoverVisible by remember(activeCascadeId) { mutableStateOf(false) }
    var didCopyHostPathInPopover by remember(activeCascadeId) { mutableStateOf(false) }
    var isRenameDialogVisible by remember(activeCascadeId) { mutableStateOf(false) }
    var isDeleteDialogVisible by remember(activeCascadeId) { mutableStateOf(false) }
    var renameDraftTitle by remember(activeCascadeId) { mutableStateOf("") }
    var isDockedApprovalExpanded by remember(activeCascadeId) { mutableStateOf(false) }
    val clipboardManager = LocalClipboardManager.current
    val headerHaptics = LocalHapticFeedback.current
    LaunchedEffect(activeCascadeId) {
        voiceController.stopRecording()
    }
    LaunchedEffect(
        activePendingDraft != null,
        connectionState.hasPairedBackend,
        connectionState.isDeviceNetworkReachable,
    ) {
        if (activePendingDraft != null &&
            !coordinator.isVerificationMode &&
            connectionState.hasPairedBackend &&
            connectionState.isDeviceNetworkReachable &&
            connectionState.activeHost?.channel == dev.antigravity.shared.model.RemoteConnectionChannel.CLOUD_RELAY
        ) {
            try {
                coordinator.refreshAvailableRelayHostsIfStale(
                    minIntervalMs = 3_000L,
                    verifyEndToEnd = false,
                )
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Non-blocking background host reachability refresh for pending draft.
            }
        }
    }

    val streamingIdleGrace by coordinator.streamingIdleGraceState.collectAsStateWithLifecycle()
    val isCascadeStreaming = coordinator.isCascadeActivelyStreaming(activeCascadeId)
    val isMidTurnStreaming = coordinator.isMidTurnStreamingForComposer(activeCascadeId)
    val isCascadeStreamingForDisplay = streamingIdleGrace.let {
        coordinator.isCascadeStreamingForDisplay(activeCascadeId)
    }
    val isMidTurnStreamingForDisplay = streamingIdleGrace.let {
        coordinator.isMidTurnStreamingForComposerDisplay(activeCascadeId)
    }
    val pendingOptimisticStepIndices = remember(
        chatState.pendingOptimisticStepIndicesByCascadeId,
        activeCascadeId,
    ) {
        chatState.pendingOptimisticStepIndicesByCascadeId[activeCascadeId].orEmpty()
    }
    val pendingExtraWaitingSteps = remember(
        chatState.activeSteps,
        pendingOptimisticStepIndices,
        chatState.pendingSubagentWaitingStepsByCascadeId,
        activeSummary?.pendingWaitingSteps,
        activeCascadeId,
    ) {
        val mainKeys = CascadeStep.activeMainWaitingSteps(chatState.activeSteps, pendingOptimisticStepIndices)
            .mapTo(HashSet()) { it.waitingInteractionKey }
        val fromChat = chatState.pendingSubagentWaitingStepsByCascadeId[activeCascadeId].orEmpty()
        val fromSummary = activeSummary?.pendingWaitingSteps.orEmpty()
        (fromChat + fromSummary)
            .filter { ws ->
                ws.isWaitingForUser &&
                    !CascadeStep.isResolvedOrSupersededMainWaitingStep(ws, chatState.activeSteps, pendingOptimisticStepIndices) &&
                    (ws.isSubagentWaitingStep || ws.waitingInteractionKey !in mainKeys)
            }
            .distinctBy { it.waitingInteractionKey }
    }
    val pendingSubagentWaitingSteps = remember(pendingExtraWaitingSteps) {
        pendingExtraWaitingSteps.filter { it.isSubagentWaitingStep }
    }
    val allPendingWaitingSteps = remember(
        chatState.activeSteps,
        pendingOptimisticStepIndices,
        pendingExtraWaitingSteps,
    ) {
        (pendingExtraWaitingSteps + CascadeStep.activeMainWaitingSteps(chatState.activeSteps, pendingOptimisticStepIndices))
            .distinctBy { it.waitingInteractionKey }
    }
    val pendingWaitingStep = allPendingWaitingSteps.firstOrNull()
    val pendingWaitingCount = allPendingWaitingSteps.size

    var approvalCommandDetailPreview by remember(activeCascadeId) {
        mutableStateOf<ApprovalCommandDetailPreview?>(null)
    }
    var fullScreenCommandOutputPreview by remember(activeCascadeId) {
        mutableStateOf<CommandOutputFullScreenPreview?>(null)
    }
    var inspectedArtifactUri by remember(activeCascadeId) {
        mutableStateOf<String?>(null)
    }
    var isFeedbackSheetOpen by remember { mutableStateOf(false) }
    var feedbackInitialTitle by remember { mutableStateOf<String?>(null) }
    val terminalExpansionOverrides = remember(activeCascadeId) {
        returnPlace?.terminalExpansion ?: androidx.compose.runtime.mutableStateMapOf<String, Boolean>()
    }

    LaunchedEffect(pendingWaitingStep?.waitingInteractionKey) {
        if (pendingWaitingStep == null) {
            isDockedApprovalExpanded = false
        }
    }

    fun dispatchWaitingInteractionDecision(
        step: CascadeStep,
        decision: InteractionDecision,
        denialFeedback: String? = null,
    ) {
        val trimmedFeedback = if (decision == InteractionDecision.Reject) {
            denialFeedback?.trim()?.takeIf { it.isNotEmpty() }
        } else {
            null
        }
        val effective = step.effectiveRequestedInteraction
        if (effective?.isUnrecognizedWireMember == true && effective.rawMemberKey.isNullOrBlank()) {
            return
        }
        if (coordinator.isVerificationMode) {
            coordinator.chatStore.resolveWaitingInteractionLocally(
                cascadeId = activeCascadeId,
                stepIndex = step.stepIndex,
                approved = decision != InteractionDecision.Reject,
                waitingInteractionKey = step.waitingInteractionKey,
            )
            return
        }

        if (chatState.isSubmittingApproval(activeCascadeId, step)) return
        coordinator.chatStore.clearStepLoadError()
        scope.launch {
            var approvalFailed = false
            try {
                coordinator.resolveWaitingInteraction(
                    cascadeId = activeCascadeId,
                    stepIndex = step.stepIndex,
                    decision = decision,
                    workspaceUri = activeSummary?.workspaceUri,
                    instanceUuidOverride = activeSummary?.originInstanceUuid,
                    stepOverride = step,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                approvalFailed = true
                // CascadeChatDomainStore rolls back step status and sets stepLoadErrorText = "Approval failed: ..."
            }
            if (!approvalFailed) {
                if (trimmedFeedback != null && activeCascadeId.isNotBlank()) {
                    isAutoScrollPinnedToBottom = true
                    userSendScrollNonce += 1
                    try {
                        coordinator.sendMessage(
                            cascadeId = activeCascadeId,
                            message = trimmedFeedback,
                            workspaceUri = activeSummary?.workspaceUri.orEmpty(),
                            attachments = emptyList(),
                            modelId = effectiveModelId,
                            effort = effectiveEffort,
                            mode = settingsState.selectedMode,
                            agentPersona = settingsState.selectedAgentPersona,
                            isCloud = resolvedIsCloud,
                            cloudProjectId = activeSummary?.cloudProjectId,
                            permissionPreset = activePermissionPreset,
                            instanceUuidOverride = activeSummary?.originInstanceUuid,
                            isOptimisticDraft = false,
                            localProjectId = if (resolvedIsCloud) null else activeSummary?.localProjectId,
                            deliveryStrategy = MessageDeliveryStrategy.UNSPECIFIED,
                        )
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Throwable) {
                        // Surfaced via chatStore.stepLoadErrorText
                    }
                } else {
                    try {
                        coordinator.refreshLatestSteps(
                            cascadeId = activeCascadeId,
                            knownStepCount = activeSummary?.stepCount ?: 0,
                            isCloud = resolvedIsCloud,
                            instanceUuidOverride = activeSummary?.originInstanceUuid,
                        )
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Throwable) {
                        onRetryLoadSteps()
                    }
                }
            }
        }
    }
    val activeQueuedMessages = remember(orchState.queuedMessages, activeCascadeId, chatState.activeSteps) {
        val activeClientIds = chatState.activeSteps.mapNotNull { it.clientMessageId }.toSet()
        orchState.queuedMessagesFor(activeCascadeId).filterNot { queued ->
            "msg-queued-${queued.id}" in activeClientIds
        }
    }
    val activeEditingQueuedId = orchState.editingQueuedMessageId?.takeIf {
        orchState.isEditingQueuedMessageFor(activeCascadeId)
    }
    val activeUnsentSlots = remember(orchState.unsentQueuedTombstones, activeCascadeId) {
        orchState.unsentTombstonesFor(activeCascadeId).map { tombstone ->
            UnsentQueuedMessageSlot(
                id = tombstone.id,
                item = dev.antigravity.shared.model.QueuedMessageItem(
                    id = tombstone.id,
                    text = tombstone.text,
                    attachments = tombstone.attachments,
                    cascadeId = tombstone.cascadeId,
                ),
                originalIndex = tombstone.slotIndex,
            )
        }
    }
    var preEditDraftBackup by remember(activeCascadeId) { mutableStateOf("") }
    var preEditChipsBackup by remember(activeCascadeId) { mutableStateOf<List<ComposerAttachmentChip>>(emptyList()) }

    fun beginEditingQueued(queued: dev.antigravity.shared.model.QueuedMessageItem) {
        if (activeEditingQueuedId == null) {
            preEditDraftBackup = localDraftText
            preEditChipsBackup = workspaceState.attachedComposerChips
        }
        coordinator.beginEditingQueuedMessage(queued.id)
        localDraftText = queued.text
        coordinator.chatStore.setDraftInputText(queued.text)
        coordinator.workspaceStore.clearComposerChips()
        queued.attachments.forEach { coordinator.workspaceStore.addComposerChip(it) }
    }

    fun cancelEditingQueued() {
        coordinator.cancelEditingQueuedMessage()
        localDraftText = preEditDraftBackup
        coordinator.chatStore.setDraftInputText(preEditDraftBackup)
        coordinator.workspaceStore.clearComposerChips()
        preEditChipsBackup.forEach { coordinator.workspaceStore.addComposerChip(it) }
        preEditDraftBackup = ""
        preEditChipsBackup = emptyList()
    }

    fun confirmEditingQueued() {
        val editingId = activeEditingQueuedId ?: return
        coordinator.commitEditingQueuedMessage(
            newText = localDraftText,
            attachments = workspaceState.attachedComposerChips,
            id = editingId,
        )
        localDraftText = preEditDraftBackup
        coordinator.chatStore.setDraftInputText(preEditDraftBackup)
        coordinator.workspaceStore.clearComposerChips()
        preEditChipsBackup.forEach { coordinator.workspaceStore.addComposerChip(it) }
        preEditDraftBackup = ""
        preEditChipsBackup = emptyList()
    }

    fun sendAllQueuedNow() {
        isAutoScrollPinnedToBottom = true
        effectiveSendScope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                coordinator.steerAllQueuedMessages(
                    cascadeId = activeCascadeId,
                    workspaceUri = activeSummary?.workspaceUri.orEmpty(),
                    modelId = effectiveModelId,
                    effort = effectiveEffort,
                    mode = settingsState.selectedMode,
                    agentPersona = settingsState.selectedAgentPersona,
                    isCloud = resolvedIsCloud,
                    cloudProjectId = activeSummary?.cloudProjectId,
                    permissionPreset = activePermissionPreset,
                    instanceUuidOverride = activeSummary?.originInstanceUuid,
                )
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Surfaced via chatStore.stepLoadErrorText
            }
        }
        userSendScrollNonce += 1
    }

    // Automatically flush the next queued follow-up once the active turn finishes and target host is online,
    // without touching any in-progress draft in the composer.
    val hasQueuedOutboxSteps = remember(chatState.activeSteps) {
        chatState.activeSteps.any { it.isQueuedInOutbox }
    }
    val hasPendingOrFailedSendForActive = chatState.retryingOutboxByCascadeId.containsKey(activeCascadeId) ||
        chatState.lastFailedSendByCascadeId.containsKey(activeCascadeId) ||
        hasQueuedOutboxSteps
    LaunchedEffect(
        activeCascadeId,
        isCascadeStreaming,
        pendingWaitingStep != null,
        activeSummary?.status,
        isActiveSessionHostOnline,
        connectionState.isDeviceNetworkReachable,
        activeQueuedMessages.size,
        activeEditingQueuedId,
        hasPendingOrFailedSendForActive,
    ) {
        if (coordinator.isVerificationMode) return@LaunchedEffect
        if (activeEditingQueuedId != null) return@LaunchedEffect
        if (activeCascadeId.isBlank() || isCascadeStreaming || !connectionState.isDeviceNetworkReachable) return@LaunchedEffect
        if (hasPendingOrFailedSendForActive || coordinator.chatStore.hasInFlightSend(activeCascadeId)) return@LaunchedEffect
        if (pendingWaitingStep != null ||
            activeSummary?.status == CortexStepStatus.WAITING ||
            activeSummary?.status == CortexStepStatus.BLOCKED ||
            activeSummary?.status == CortexStepStatus.PENDING ||
            activeSummary?.status == CortexStepStatus.ERROR
        ) return@LaunchedEffect
        if (connectionState.hasPairedBackend && !isActiveSessionHostOnline) return@LaunchedEffect
        if (activeQueuedMessages.isNotEmpty()) {
            try {
                coordinator.flushNextQueuedMessageIfIdle(
                    cascadeId = activeCascadeId,
                    workspaceUri = activeSummary?.workspaceUri.orEmpty(),
                    modelId = effectiveModelId,
                    effort = effectiveEffort,
                    mode = settingsState.selectedMode,
                    agentPersona = settingsState.selectedAgentPersona,
                    isCloud = resolvedIsCloud,
                    cloudProjectId = activeSummary?.cloudProjectId,
                    permissionPreset = activePermissionPreset,
                    instanceUuidOverride = activeSummary?.originInstanceUuid,
                )
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Surfaced via chatStore.stepLoadErrorText / Durable Outbox if dispatch fails
            }
        }
    }

    var isSlashPopupDismissed by remember(activeCascadeId) { mutableStateOf(false) }
    var isSlashPopupForced by remember(activeCascadeId) { mutableStateOf(false) }
    var isMentionPopupDismissed by remember(activeCascadeId) { mutableStateOf(false) }
    var isChatAutocompleteVisible by remember(activeCascadeId) { mutableStateOf(false) }
    val chatAutocompleteActionHolder = remember(activeCascadeId) {
        object {
            var selectHighlighted: (() -> Boolean)? = null
        }
    }
    var mentionBrowseFilter by remember(activeCascadeId) { mutableStateOf<dev.antigravity.shared.model.MentionBrowseCategory?>(null) }
    var mentionHostSearchResult by remember(activeCascadeId) { mutableStateOf(dev.antigravity.shared.model.WorkspaceFileSearchResult.empty) }
    var isSearchingMentionHostFiles by remember(activeCascadeId) { mutableStateOf(false) }
    var mentionSearchScope by remember(activeCascadeId) { mutableStateOf<Pair<String, String?>?>(null) }
    var mentionSearchRetryNonce by remember(activeCascadeId) { mutableStateOf(0) }
    var isComposerInputFocused by remember { mutableStateOf(false) }
    val isGoogleDriveEnabled = remember(settingsState.customizations.plugins) {
        dev.antigravity.shared.model.MentionContextEngine.hasGoogleDrivePluginEnabled(settingsState.customizations.plugins)
    }

    LaunchedEffect(mentionTriggerNonce) {
        if (mentionTriggerNonce > 0) {
            isMentionPopupDismissed = false
            isSlashPopupForced = false
        }
    }
    LaunchedEffect(slashTriggerNonce) {
        if (slashTriggerNonce > 0) {
            isSlashPopupDismissed = false
            isMentionPopupDismissed = true
        }
    }
    LaunchedEffect(forceSlashPopupNonce) {
        if (forceSlashPopupNonce > 0) {
            isSlashPopupDismissed = false
            isMentionPopupDismissed = true
            isSlashPopupForced = true
        }
    }

    fun handleChatClientSlashAction(cmd: SlashCommandItem, rawDraftForArgs: String? = null): Boolean {
        if (cmd.executionKind != SlashCommandExecutionKind.CLIENT_ACTION) return false
        isSlashPopupDismissed = false
        if (cmd.command.equals("/feedback", ignoreCase = true)) {
            feedbackInitialTitle = rawDraftForArgs?.let { SlashCommandItem.extractFeedbackInitialTitle(it) }
            keyboardController?.hide()
            focusManager.clearFocus()
            isFeedbackSheetOpen = true
            return true
        }
        localDraftText = ""
        hasPendingLocalDraftEdit = false
        coordinator.chatStore.setDraftInputText("")
        when (cmd.command.lowercase()) {
            "/model" -> onOpenModelAndMode()
            "/permissions" -> onOpenPermissionsPreset()
            "/new" -> {
                coordinator.workspaceStore.clearComposerChips()
                val targetProjectSlug = activeSummary?.projectSlug?.takeIf { it.isNotBlank() }
                    ?: if (resolvedIsCloud) {
                        "cloud:${dev.antigravity.shared.model.AntigravityCloudDetector.NO_PROJECT_DISPLAY_NAME}"
                    } else {
                        dev.antigravity.shared.model.AntigravityCloudDetector.NO_PROJECT_DISPLAY_NAME
                    }
                val newDraftId = coordinator.createLocalDraftConversation(
                    workspaceUri = activeSummary?.workspaceUri.orEmpty(),
                    projectSlug = targetProjectSlug,
                    title = "New Conversation",
                    isCloud = resolvedIsCloud,
                    cloudProjectId = activeSummary?.cloudProjectId,
                    originInstanceUuid = activeSummary?.originInstanceUuid,
                    originHostName = activeSummary?.originHostName,
                    branchName = activeSummary?.branchName,
                    localProjectId = if (resolvedIsCloud) null else activeSummary?.localProjectId,
                )
                onOpenConversation(newDraftId)
            }
            else -> return false
        }
        return true
    }

    fun submitComposerDraft(strategyOverride: MessageDeliveryStrategy? = null) {
        voiceController.stopRecording()
        val rawDraft = localDraftText
        val text = rawDraft.trim()
        val attachments = workspaceState.attachedComposerChips
        val hasWorkflow = !chatState.composerWorkflowCommand.isNullOrBlank()

        if (!hasWorkflow) {
            val feedbackAction = SlashCommandItem.matchImmediateClientAction(text)
            if (feedbackAction != null && feedbackAction.command.equals("/feedback", ignoreCase = true)) {
                handleChatClientSlashAction(feedbackAction, rawDraftForArgs = text)
                return
            }
        }

        if (isPendingDraftSendBlocked) return
        if (text.isEmpty() && attachments.isEmpty() && !hasWorkflow) return

        if (!hasWorkflow) {
            val clientAction = SlashCommandItem.matchImmediateClientAction(text)
            if (clientAction != null && handleChatClientSlashAction(clientAction, rawDraftForArgs = text)) {
                return
            }
        }

        if (activePendingDraft != null) {
            val materialized = coordinator.materializePendingDraftForSend(
                rawText = rawDraft,
                attachments = attachments,
            ) ?: return
            localDraftText = ""
            coordinator.chatStore.setDraftInputText("")
            coordinator.workspaceStore.clearComposerChips()
            isAutoScrollPinnedToBottom = true
            effectiveSendScope.launch(start = CoroutineStart.UNDISPATCHED) {
                try {
                    coordinator.sendMessage(
                        cascadeId = materialized.cascadeId,
                        message = materialized.messageBody,
                        workspaceUri = materialized.workspaceUri,
                        attachments = attachments,
                        modelId = effectiveModelId,
                        effort = effectiveEffort,
                        mode = settingsState.selectedMode,
                        agentPersona = settingsState.selectedAgentPersona,
                        isCloud = materialized.isCloud,
                        cloudProjectId = materialized.cloudProjectId,
                        permissionPreset = activePermissionPreset,
                        instanceUuidOverride = materialized.originInstanceUuid,
                        isOptimisticDraft = true,
                        localProjectId = materialized.localProjectId,
                        deliveryStrategy = MessageDeliveryStrategy.UNSPECIFIED,
                    )
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    // Surfaced via chatStore.stepLoadErrorText
                }
            }
            userSendScrollNonce += 1
            return
        }

        // v3 Simple: Typing in composer while an approval or agent question is pending
        // either answers the question freeform or denies the approval and redirects the agent.
        if (!coordinator.isVerificationMode && activePendingDraft == null && pendingWaitingStep != null) {
            val waitingReq = pendingWaitingStep.effectiveRequestedInteraction
            if (waitingReq != null) {
                localDraftText = ""
                coordinator.chatStore.setDraftInputText("")
                coordinator.workspaceStore.clearComposerChips()
                val isWaitingQuestion = waitingReq.kind == RequestedInteraction.MemberKind.ASK_QUESTION ||
                    waitingReq.kind == RequestedInteraction.MemberKind.ELICITATION
                if (isWaitingQuestion) {
                    dispatchWaitingInteractionDecision(
                        step = pendingWaitingStep,
                        decision = InteractionDecision.AnswerQuestion(
                            selectedOptions = emptyList(),
                            customWriteIn = text,
                        ),
                    )
                } else {
                    dispatchWaitingInteractionDecision(
                        step = pendingWaitingStep,
                        decision = InteractionDecision.Reject,
                        denialFeedback = text,
                    )
                }
                userSendScrollNonce += 1
                return
            }
        }

        val isDraft = activeCascadeId.startsWith("cascade-new-")
        if (isMidTurnStreaming && chatState.activeSteps.isNotEmpty()) {
            val shouldSteerMidTurn = strategyOverride == MessageDeliveryStrategy.NEXT_INVOCATION
            val shouldQueueMidTurn = !shouldSteerMidTurn && (
                strategyOverride == MessageDeliveryStrategy.WHEN_IDLE ||
                    (strategyOverride == null && isLiveOrPaired)
                )
            if (shouldQueueMidTurn) {
                coordinator.enqueueFollowUpMessage(
                    cascadeId = activeCascadeId,
                    text = text,
                    attachments = attachments,
                )
                localDraftText = ""
                coordinator.chatStore.setDraftInputText("")
                coordinator.workspaceStore.clearComposerChips()
                isAutoScrollPinnedToBottom = true
                userSendScrollNonce += 1
                return
            }
            if (shouldSteerMidTurn) {
                localDraftText = ""
                coordinator.chatStore.setDraftInputText("")
                coordinator.workspaceStore.clearComposerChips()
                isAutoScrollPinnedToBottom = true
                effectiveSendScope.launch(start = CoroutineStart.UNDISPATCHED) {
                    try {
                        coordinator.steerMessage(
                            cascadeId = activeCascadeId,
                            message = text,
                            workspaceUri = activeSummary?.workspaceUri.orEmpty(),
                            attachments = attachments,
                            modelId = effectiveModelId,
                            effort = effectiveEffort,
                            mode = settingsState.selectedMode,
                            agentPersona = settingsState.selectedAgentPersona,
                            isCloud = resolvedIsCloud,
                            cloudProjectId = activeSummary?.cloudProjectId,
                            permissionPreset = activePermissionPreset,
                            instanceUuidOverride = activeSummary?.originInstanceUuid,
                        )
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (_: Throwable) {
                        // Surfaced via chatStore.stepLoadErrorText
                    }
                }
                userSendScrollNonce += 1
                return
            }
        }

        val resolvedStrategy = if (strategyOverride == MessageDeliveryStrategy.NEXT_INVOCATION) {
            MessageDeliveryStrategy.NEXT_INVOCATION
        } else {
            MessageDeliveryStrategy.UNSPECIFIED
        }
        localDraftText = ""
        coordinator.chatStore.setDraftInputText("")
        coordinator.workspaceStore.clearComposerChips()
        isAutoScrollPinnedToBottom = true
        effectiveSendScope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                coordinator.sendMessage(
                    cascadeId = activeCascadeId,
                    message = text,
                    workspaceUri = activeSummary?.workspaceUri.orEmpty(),
                    attachments = attachments,
                    modelId = effectiveModelId,
                    effort = effectiveEffort,
                    mode = settingsState.selectedMode,
                    agentPersona = settingsState.selectedAgentPersona,
                    isCloud = resolvedIsCloud,
                    cloudProjectId = activeSummary?.cloudProjectId,
                    permissionPreset = activePermissionPreset,
                    instanceUuidOverride = activeSummary?.originInstanceUuid,
                    isOptimisticDraft = isDraft,
                    localProjectId = if (resolvedIsCloud) null else activeSummary?.localProjectId,
                    deliveryStrategy = resolvedStrategy,
                )
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Surfaced via chatStore.stepLoadErrorText
            }
        }
        userSendScrollNonce += 1
    }

    val activeProjectForHeader = remember(
        activePendingDraft,
        activeSummary,
        resolvedIsCloud,
        workspaceState.projects,
        syncProjects,
    ) {
        val combined = (workspaceState.projects + syncProjects).distinctBy { it.id }
        val targetSlug = activePendingDraft?.projectId?.takeIf { it.isNotBlank() }
            ?: activeSummary?.projectSlug
        val targetOrigin = activePendingDraft?.originInstanceUuid ?: activeSummary?.originInstanceUuid
        if (targetSlug.isNullOrBlank()) {
            null
        } else {
            combined.firstOrNull { it.id == targetSlug }
                ?: combined.firstOrNull {
                    it.name == targetSlug &&
                        (it.runtime == ProjectRuntimeTarget.CLOUD) == resolvedIsCloud &&
                        (resolvedIsCloud || targetOrigin.isNullOrBlank() || it.originInstanceUuid == targetOrigin)
                }
                ?: combined.firstOrNull {
                    it.name == targetSlug && (it.runtime == ProjectRuntimeTarget.CLOUD) == resolvedIsCloud
                }
        }
    }
    val matchedHostForPopover = remember(
        resolvedIsCloud,
        activePendingDraft,
        activeSummary,
        activeProjectForHeader,
        pairedLocalHosts,
        connectionState.activeHost,
    ) {
        if (resolvedIsCloud) {
            null
        } else {
            val originId = activePendingDraft?.originInstanceUuid
                ?: activeSummary?.originInstanceUuid
                ?: activeProjectForHeader?.originInstanceUuid
            pairedLocalHosts.firstOrNull { !originId.isNullOrBlank() && it.instanceId == originId }
                ?: pairedLocalHosts.firstOrNull { it.hostname.equals(cleanHostLabel, ignoreCase = true) }
                ?: connectionState.activeHost?.takeIf { it.instanceId != "unpaired" }
        }
    }
    val branchForPopover = activeSummary?.branchName?.trim()?.takeIf { it.isNotEmpty() }
        ?: activeProjectForHeader?.takeIf { it.runtime != ProjectRuntimeTarget.CLOUD && !it.isNoProject }?.let { proj ->
            workspaceState.repoBranchesByKey[
                RepoBranchesSnapshot.cacheKey(proj.workspaceUri, proj.originInstanceUuid),
            ]?.currentBranchName?.trim()?.takeIf { it.isNotEmpty() }
                ?: workspaceState.repoBranchesByKey[
                    RepoBranchesSnapshot.cacheKey(proj.workspaceUri, null),
                ]?.currentBranchName?.trim()?.takeIf { it.isNotEmpty() }
        }
        ?: activeProjectForHeader?.activeBranch?.trim()?.takeIf { it.isNotEmpty() }
        ?: ""
    val workspacePathForPopover = remember(
        activePendingDraft,
        activeSummary,
        activeProjectForHeader,
    ) {
        listOf(
            activePendingDraft?.workspaceUri,
            activeSummary?.workspaceUri,
            activeProjectForHeader?.workspaceUri,
            activeProjectForHeader?.pathDisplay,
        ).firstNotNullOfOrNull { raw ->
            val trimmed = raw?.trim().orEmpty()
            if (trimmed.isEmpty()) {
                null
            } else if (trimmed.startsWith("file://", ignoreCase = true)) {
                trimmed.substring("file://".length)
            } else {
                trimmed
            }
        }.orEmpty()
    }
    val isHeaderHostOffline = !coordinator.isVerificationMode &&
        connectionState.hasPairedBackend &&
        (!connectionState.isDeviceNetworkReachable || !isActiveSessionHostOnline)
    val isNoInternetTopLevel = connectionState.hasPairedBackend && !connectionState.isDeviceNetworkReachable
    val isOfflinePairedTopLevel = !resolvedIsCloud && connectionState.hasPairedBackend && !isActiveSessionHostOnline
    val isOfflineReconnectingTopLevel = activePendingDraft == null &&
        isHeaderHostOffline &&
        (isNoInternetTopLevel || isOfflinePairedTopLevel)

    // Finished turns fold into one line of work plus the answer (`v2-ds-chat-type`). Everything below reads the folded
    // items, so windowing, paging, anchors and rows agree. Each turn's fold is kept: a streaming tick only works on the
    // turn that changed, and turns far above the first screen fold on a background thread.
    val turnFoldSession = remember(activeCascadeId) {
        returnPlace?.turnFoldSession ?: ChatTurnFoldSession(
            syncItemBudget = if (coordinator.isVerificationMode) {
                Int.MAX_VALUE
            } else {
                ChatTurnFoldSession.DEFAULT_SYNC_ITEM_BUDGET
            },
        )
    }
    var turnFoldRevision by remember(activeCascadeId) { mutableIntStateOf(0) }
    val isTurnOpenOnHost = remember(rawDisplayItems, activeSummary?.status) {
        when (activeSummary?.status) {
            // Also when its computer went offline in the middle of it, where nothing streams.
            CortexStepStatus.IN_PROGRESS,
            CortexStepStatus.PENDING,
            CortexStepStatus.WAITING,
            CortexStepStatus.BLOCKED,
            -> when (CascadeStep.latestTurnTerminalStatus(chatState.activeSteps)) {
                CortexStepStatus.ERROR, CortexStepStatus.CANCELLED -> false
                else -> true
            }
            else -> false
        }
    }
    val isTrailingTurnActive = isCascadeStreamingForDisplay ||
        isCascadeStreaming ||
        pendingWaitingStep != null ||
        isTurnOpenOnHost ||
        (coordinator.isVerificationMode &&
            (rawDisplayItems.items.lastOrNull() as? CascadeDisplayItem.EvidenceGroup)?.isRunningWork == true)
    val displayItems = remember(
        turnFoldSession,
        rawDisplayItems,
        isTrailingTurnActive,
        isOfflineReconnectingTopLevel,
        turnFoldRevision,
    ) {
        turnFoldSession.resolve(
            items = rawDisplayItems.items,
            isTrailingTurnActive = isTrailingTurnActive,
            isConnectionLost = isOfflineReconnectingTopLevel,
            // Only asked when a turn ends; scrolling or opening a group must not fold anything by itself.
            isReaderAtTail = Snapshot.withoutReadObservation { isAutoScrollPinnedToBottom },
            isGroupOpen = { groupId ->
                groupId in chatState.expandedEvidenceGroupIds || groupId in chatState.expandedStepPlanGroupIds
            },
        )
    }
    val pendingTurnFolds = turnFoldSession.pendingTurns
    if (pendingTurnFolds.isNotEmpty()) {
        LaunchedEffect(turnFoldSession, pendingTurnFolds) {
            val foldedTurns = withContext(Dispatchers.Default) { pendingTurnFolds.map { it.fold() } }
            turnFoldSession.install(foldedTurns)
            turnFoldRevision += 1
        }
    }
    val offlineReconnectingHostLabel = if (resolvedIsCloud) {
        tr("Antigravity Cloud", "Antigravity 云端")
    } else {
        cleanHostLabel
    }
    val isBrandNewEmptyTopLevel = activeCascadeId.startsWith("cascade-new-") ||
        (activeSummary == null && chatState.activeSteps.isEmpty()) ||
        (activeSummary != null &&
            activeSummary.stepCount == 0 &&
            activeSummary.needsTitleHydration &&
            chatState.activeSteps.isEmpty())
    val isUncachedOfflineEmptyTopLevel = !isBrandNewEmptyTopLevel && chatState.activeSteps.isEmpty()
    val longTextLineLimit = LongTextDeviceThreshold.rememberLimit()
    var activeLongTextPresentation by remember(activeCascadeId) {
        mutableStateOf<LongTextViewerPresentation?>(null)
    }
    var activeComposerPastedTextChip by remember(activeCascadeId) {
        mutableStateOf<ComposerAttachmentChip?>(null)
    }

    Box(modifier = modifier.fillMaxSize()) {
    CompositionLocalProvider(
        LocalOpenLongTextViewer provides { presentation ->
            activeLongTextPresentation = presentation
        },
    ) {
    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.canvasObsidian),
        containerColor = colors.canvasObsidian,
        topBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.canvasObsidian)
                    .antigravityDismissKeyboardOnTap(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .heightIn(min = 64.dp)
                        .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    AntigravityBackButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("btn-chat-back"),
                    )

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 4.dp),
                    ) {
                        Text(
                            text = headerTitle,
                            style = style.typography.titleLarge.copy(
                                lineHeight = 30.sp,
                                lineHeightStyle = ChatWholeLines,
                                fontWeight = FontWeight.Medium,
                            ),
                            color = colors.inkReading,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val isHeaderOfflineTappable = !coordinator.isVerificationMode &&
                            connectionState.hasPairedBackend &&
                            !isActiveSessionHostOnline
                        val envBadgeDescription = if (resolvedIsCloud) {
                            tr("Cloud environment", "云端环境")
                        } else {
                            tr("Local environment", "本地环境")
                        }
                        val envBadgeState = if (resolvedIsCloud) "cloud" else "local"
                        val fullHostNameForPopover = if (resolvedIsCloud) {
                            tr("Antigravity Cloud", "Antigravity 云端")
                        } else {
                            matchedHostForPopover?.hostname?.takeIf { it.isNotBlank() }
                                ?: cleanHostLabel
                        }
                        val popoverYOffsetPx = with(LocalDensity.current) { 28.dp.roundToPx() }
                        val popoverXOffsetPx = with(LocalDensity.current) { 8.dp.roundToPx() }
                        val chevronRotation by animateFloatAsState(
                            targetValue = if (isHostInfoPopoverVisible) 180f else 0f,
                            animationSpec = AntigravityMotion.Disclosure.chevronSpec(style.reducedMotion),
                            label = "chat-subtitle-chevron",
                        )
                        val subtitleActiveHighlight = colors.inkReading.copy(
                            alpha = if (colors.isDark) 0.12f else 0.08f,
                        )

                        val subtitleStyle = style.typography.bodyMedium.copy(lineHeightStyle = ChatWholeLines)

                        // Its highlight reaches 8dp out on both sides; the words stand under the title.
                        Box(modifier = Modifier.offset(x = (-8).dp)) {
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (isHostInfoPopoverVisible) subtitleActiveHighlight else Color.Transparent)
                                    .clickable {
                                        headerHaptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        didCopyHostPathInPopover = false
                                        isHostInfoPopoverVisible = !isHostInfoPopoverVisible
                                    }
                                    .padding(horizontal = 8.dp, vertical = 2.dp)
                                    .semantics(mergeDescendants = true) {
                                        contentDescription = envBadgeDescription
                                        stateDescription = envBadgeState
                                    }
                                    .testTag(if (isHeaderOfflineTappable) "btn-chat-header-reconnect" else "btn-chat-header-host-info"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                if (isHeaderOfflineTappable) {
                                    Box(
                                        modifier = Modifier
                                            .size(7.dp)
                                            .clip(CircleShape)
                                            .background(colors.slotCoral)
                                            .testTag("chat-env-badge"),
                                    )
                                } else if (resolvedIsCloud) {
                                    Icon(
                                        imageVector = SolidGlyphs.Cloud,
                                        contentDescription = null,
                                        tint = colors.slotIonBlue,
                                        modifier = Modifier
                                            .size(13.dp)
                                            .testTag("chat-env-badge"),
                                    )
                                }

                                if (!isHeaderOfflineTappable && branchForPopover.isNotBlank()) {
                                    Text(
                                        text = displayHeaderProject,
                                        style = subtitleStyle,
                                        color = if (isHeaderOfflineTappable) colors.slotCoralText else colors.inkSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = "·",
                                        style = subtitleStyle,
                                        color = colors.inkMuted,
                                    )
                                    Icon(
                                        imageVector = ChatGlyphs.TitleBranch,
                                        contentDescription = null,
                                        tint = colors.inkSecondary,
                                        modifier = Modifier.size(13.dp),
                                    )
                                    Text(
                                        text = branchForPopover,
                                        style = subtitleStyle,
                                        color = colors.inkSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false),
                                    )
                                } else {
                                    Text(
                                        text = headerSubtitle,
                                        style = subtitleStyle,
                                        color = if (isHeaderOfflineTappable) colors.slotCoralText else colors.inkSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false),
                                    )
                                }

                                Icon(
                                    imageVector = ChatGlyphs.ChevronDown,
                                    contentDescription = tr("Session location details", "会话运行位置详情"),
                                    tint = colors.inkSecondary,
                                    modifier = Modifier
                                        .size(14.dp)
                                        .rotate(chevronRotation),
                                )
                            }

                            // Board 053: Where-This-Runs Popover (296dp r16 surfacePopover)
                            if (isHostInfoPopoverVisible) {
                                Popup(
                                    alignment = Alignment.TopStart,
                                    offset = IntOffset(popoverXOffsetPx, popoverYOffsetPx),
                                    onDismissRequest = { isHostInfoPopoverVisible = false },
                                    properties = PopupProperties(
                                        focusable = true,
                                        dismissOnBackPress = true,
                                        dismissOnClickOutside = true,
                                    ),
                                ) {
                                    val statusDotColor = when {
                                        isHeaderOfflineTappable -> colors.slotCoral
                                        resolvedIsCloud -> colors.slotIonBlue
                                        else -> colors.slotEmerald
                                    }
                                    val statusSubtitle = when {
                                        isHeaderOfflineTappable -> if (connectionState.isConnecting) {
                                            tr("Connecting to host…", "正在连接主机…")
                                        } else {
                                            tr("Host offline", "主机已离线")
                                        }
                                        resolvedIsCloud -> tr("Online · Managed Cloud VM", "在线 · 云端托管环境")
                                        else -> tr("Online · This computer", "在线 · 此电脑")
                                    }

                                    PocketIonFloatingMenu(
                                        cornerRadius = style.radii.lg16,
                                        modifier = Modifier
                                            .width(296.dp)
                                            .testTag("chat-host-info-popover"),
                                    ) {
                                        // Row 1: Host + Online status dot
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .defaultMinSize(minHeight = 56.dp)
                                                .padding(horizontal = 16.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                                        ) {
                                            Icon(
                                                imageVector = if (resolvedIsCloud) SolidGlyphs.Cloud else SolidGlyphs.Laptop,
                                                contentDescription = null,
                                                tint = colors.inkSecondary,
                                                modifier = Modifier.size(20.dp),
                                            )
                                            Column(
                                                modifier = Modifier.weight(1f),
                                                verticalArrangement = Arrangement.spacedBy(2.dp),
                                            ) {
                                                Text(
                                                    text = fullHostNameForPopover,
                                                    style = style.typography.rowTitle.copy(
                                                        fontSize = 15.sp,
                                                        fontWeight = FontWeight.Medium,
                                                    ),
                                                    color = colors.inkReading,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.testTag("chat-host-popover-hostname"),
                                                )
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                ) {
                                                    Box(
                                                        modifier = Modifier
                                                            .size(7.dp)
                                                            .clip(CircleShape)
                                                            .background(statusDotColor),
                                                    )
                                                    Text(
                                                        text = statusSubtitle,
                                                        style = style.typography.secondary,
                                                        color = if (isHeaderOfflineTappable) colors.slotCoralText else colors.inkSecondary,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                }
                                            }
                                        }

                                        // Row 2: Project + Mono path
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .defaultMinSize(minHeight = 56.dp)
                                                .padding(horizontal = 16.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                                        ) {
                                            Icon(
                                                imageVector = SolidGlyphs.Folder,
                                                contentDescription = null,
                                                tint = colors.inkSecondary,
                                                modifier = Modifier.size(20.dp),
                                            )
                                            Column(
                                                modifier = Modifier.weight(1f),
                                                verticalArrangement = Arrangement.spacedBy(2.dp),
                                            ) {
                                                Text(
                                                    text = displayHeaderProject,
                                                    style = style.typography.rowTitle.copy(
                                                        fontSize = 15.sp,
                                                        fontWeight = FontWeight.Medium,
                                                    ),
                                                    color = colors.inkReading,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                                if (workspacePathForPopover.isNotBlank()) {
                                                    Text(
                                                        text = workspacePathForPopover,
                                                        style = style.typography.mono12.copy(fontSize = 12.5.sp),
                                                        color = colors.inkSecondary,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                        modifier = Modifier.testTag("chat-host-popover-path"),
                                                    )
                                                }
                                            }
                                        }

                                        // Row 3: Branch (if present)
                                        if (branchForPopover.isNotBlank()) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .defaultMinSize(minHeight = 56.dp)
                                                    .padding(horizontal = 16.dp, vertical = 8.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(14.dp),
                                            ) {
                                                Icon(
                                                    imageVector = ChatGlyphs.Branch,
                                                    contentDescription = null,
                                                    tint = colors.inkSecondary,
                                                    modifier = Modifier.size(20.dp),
                                                )
                                                Column(
                                                    modifier = Modifier.weight(1f),
                                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                                ) {
                                                    Text(
                                                        text = branchForPopover,
                                                        style = style.typography.rowTitle.copy(
                                                            fontSize = 15.sp,
                                                            fontFamily = FontFamily.Monospace,
                                                            fontWeight = FontWeight.Medium,
                                                        ),
                                                        color = colors.inkReading,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                    Text(
                                                        text = tr("Branch", "分支"),
                                                        style = style.typography.secondary,
                                                        color = colors.inkSecondary,
                                                    )
                                                }
                                            }
                                        }

                                        if (workspacePathForPopover.isNotBlank() || isHeaderOfflineTappable) {
                                            HorizontalDivider(
                                                color = colors.subtleDivider,
                                                modifier = Modifier.padding(vertical = 4.dp),
                                            )
                                            if (workspacePathForPopover.isNotBlank()) {
                                                PocketIonFloatingMenuRow(
                                                    title = if (didCopyHostPathInPopover) {
                                                        tr("Copied", "已复制")
                                                    } else {
                                                        tr("Copy path", "复制路径")
                                                    },
                                                    leadingIcon = if (didCopyHostPathInPopover) {
                                                        Icons.Rounded.Check
                                                    } else {
                                                        Icons.Rounded.ContentCopy
                                                    },
                                                    onClick = {
                                                        clipboardManager.setText(AnnotatedString(workspacePathForPopover))
                                                        didCopyHostPathInPopover = true
                                                    },
                                                    modifier = Modifier.testTag("btn-host-popover-copy-path"),
                                                )
                                            }
                                            if (isHeaderOfflineTappable) {
                                                PocketIonFloatingMenuRow(
                                                    title = tr("Reconnect", "重新连接"),
                                                    leadingIcon = Icons.Rounded.Refresh,
                                                    onClick = {
                                                        isHostInfoPopoverVisible = false
                                                        onRetryLoadSteps()
                                                    },
                                                    modifier = Modifier.testTag("btn-host-popover-reconnect"),
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    val hasPersistedConversation = activePendingDraft == null && activeCascadeId.isNotBlank()
                    val isPinned = activeSummary?.isPinned == true
                    val isArchived = activeSummary?.isArchived == true
                    val latestForkableStep = remember(
                        chatState.activeSteps,
                        resolvedIsCloud,
                        isCascadeStreaming,
                        isForkUnsupported,
                        coordinator.isVerificationMode,
                    ) {
                        if (coordinator.isVerificationMode || isForkUnsupported) {
                            null
                        } else {
                            chatState.activeSteps.lastOrNull { step ->
                                canForkAssistantStep(
                                    step = step,
                                    isCloudConversation = resolvedIsCloud,
                                    isStepActivelyStreaming = isCascadeStreaming &&
                                        (step.status == CortexStepStatus.IN_PROGRESS || step.status == CortexStepStatus.PENDING),
                                )
                            }
                        }
                    }
                    val sessionForkTargets = remember(activeSummary?.workspaceUri, latestForkableStep) {
                        if (latestForkableStep == null) {
                            emptyList()
                        } else {
                            availableForkTargets(hasWorkspace = !activeSummary?.workspaceUri.isNullOrBlank())
                        }
                    }

                    if (activePendingDraft == null || hasPersistedConversation) {
                        val moreHighlight = colors.inkReading.copy(alpha = if (colors.isDark) 0.12f else 0.08f)
                        Box {
                            IconButton(
                                onClick = { isHeaderMoreMenuExpanded = true },
                                modifier = Modifier
                                    .defaultMinSize(
                                        minWidth = style.metrics.minTouchTarget,
                                        minHeight = style.metrics.minTouchTarget,
                                    )
                                    .clip(CircleShape)
                                    .background(if (isHeaderMoreMenuExpanded) moreHighlight else Color.Transparent)
                                    .testTag("btn-chat-more"),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.MoreVert,
                                    contentDescription = tr("More options", "更多操作"),
                                    tint = colors.inkReading,
                                    modifier = Modifier.size(style.iconSizes.androidBar),
                                )
                            }

                            val isChinese = LocalAppLanguage.current.isChinese
                            val chatMenuGroups = remember(
                                activeSummary,
                                activeCascadeId,
                                totalAdditions,
                                totalDeletions,
                                latestForkableStep?.stepIndex,
                                sessionForkTargets,
                                hasPersistedConversation,
                                activePendingDraft,
                                connectionState.activeHost,
                                isCascadeStreamingForDisplay,
                            ) {
                                ConversationMenuModel.build(
                                    surface = ConversationMenuSurface.CHAT,
                                    conversation = activeSummary,
                                    host = connectionState.activeHost,
                                    isRunningOverride = isCascadeStreamingForDisplay,
                                    additionsOverride = totalAdditions,
                                    deletionsOverride = totalDeletions,
                                    hasForkableStep = latestForkableStep != null && sessionForkTargets.isNotEmpty(),
                                    forkTargets = sessionForkTargets,
                                    isPersistedOverride = hasPersistedConversation,
                                    showOverview = activePendingDraft == null,
                                )
                            }
                            ConversationMenuDropdown(
                                expanded = isHeaderMoreMenuExpanded,
                                groups = chatMenuGroups,
                                isChinese = isChinese,
                                onDismissRequest = {
                                    isHeaderMoreMenuExpanded = false
                                    isHeaderForkSubmenuExpanded = false
                                },
                                menuTestTag = "chat-more-menu",
                                onOverview = {
                                    headerHaptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onOpenOverview()
                                },
                                onPinToggle = {
                                    headerHaptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    coordinator.toggleConversationPinned(activeCascadeId)
                                },
                                onRename = {
                                    renameDraftTitle = rawTitle
                                    isRenameDialogVisible = true
                                },
                                onFork = { target ->
                                    val forkStep = latestForkableStep ?: return@ConversationMenuDropdown
                                    scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                        try {
                                            val result = coordinator.forkConversation(
                                                cascadeId = activeCascadeId,
                                                forkAtStepIndex = forkStep.stepIndex,
                                                target = target,
                                                isCloudOverride = resolvedIsCloud,
                                                instanceUuidOverride = activeSummary?.originInstanceUuid,
                                            )
                                            if (result != null && result.newCascadeId.isNotBlank()) {
                                                onOpenConversation(result.newCascadeId)
                                            }
                                        } catch (e: CancellationException) {
                                            throw e
                                        } catch (_: Throwable) {
                                            // Surfaced via chatStore.stepLoadErrorText
                                        }
                                    }
                                },
                                onBackgroundTasks = {
                                    headerHaptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onOpenActivityCenter()
                                },
                                onCopyId = {
                                    clipboardManager.setText(AnnotatedString(activeCascadeId))
                                    headerHaptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    coordinator.notifyConversationIdCopied(activeCascadeId)
                                },
                                onArchiveToggle = {
                                    headerHaptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    coordinator.setConversationArchived(activeCascadeId, isArchived = !isArchived)
                                },
                                onDelete = {
                                    isDeleteDialogVisible = true
                                },
                            )
                        }
                    }
                }

                HorizontalDivider(
                    thickness = if (resolvedIsCloud) 1.dp else 0.5.dp,
                    color = if (resolvedIsCloud) {
                        colors.slotIonBlue.copy(alpha = 0.25f)
                    } else {
                        // The design has no line here; only a cloud session tints its edge.
                        Color.Transparent
                    },
                    modifier = Modifier
                        .semantics {
                            stateDescription = if (resolvedIsCloud) "cloud" else "local"
                        }
                        .testTag("chat-header-divider"),
                )
            }
        },
        bottomBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.canvasObsidian)
                    .navigationBarsPadding()
                    .imePadding(),
            ) {
                val activeFailedSend = chatState.lastFailedSendByCascadeId[activeCascadeId]
                val lastUserStepIdxForBanner = chatState.activeSteps.lastOrNull {
                    it.type == CortexStepType.USER_INPUT
                }?.stepIndex
                val hasInlineFailedBubble = activeFailedSend != null && chatState.activeSteps.any { step ->
                    step.type == CortexStepType.USER_INPUT && (
                        step.stepIndex == activeFailedSend.stepIndex ||
                            (step.stepIndex == lastUserStepIdxForBanner &&
                                activeFailedSend.message.trim().isNotEmpty() &&
                                step.userInput?.trim() == activeFailedSend.message.trim())
                        )
                }
                if (chatState.isForkingConversation) {
                    val progressText = when (chatState.forkProgressTarget) {
                        ForkConversationTarget.NEW_WORKTREE -> tr(
                            "Creating git worktree for the forked conversation...",
                            "正在为分叉对话创建 Git Worktree…",
                        )
                        ForkConversationTarget.NEW_WORKSPACE -> tr(
                            "Creating workspace for the forked conversation...",
                            "正在为分叉对话创建工作区…",
                        )
                        else -> tr(
                            "Creating the forked conversation...",
                            "正在创建分叉对话…",
                        )
                    }
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = style.spacing.screenHorizontal, vertical = 4.dp)
                            .testTag("chat-fork-progress-banner"),
                        shape = RoundedCornerShape(12.dp),
                        color = colors.surfaceCard,
                        border = BorderStroke(1.dp, colors.cardBorder),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            CircularProgressIndicator(
                                strokeWidth = 1.8.dp,
                                color = colors.accentPeriwinkle,
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = progressText,
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.inkReading,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
                val compatAssessment = remember(
                    connectionState.activeHost?.version,
                    connectionState.activeHost?.isOnline,
                    connectionState.isConnected,
                    chatState.stepLoadErrorText,
                ) {
                    DesktopVersionCompatibilityEvaluator.evaluate(
                        serverVersion = connectionState.activeHost?.version,
                        isHostOffline = !(connectionState.activeHost?.isOnline ?: false) && !connectionState.isConnected,
                        recentProtocolError = chatState.stepLoadErrorText,
                    )
                }
                if (!coordinator.isVerificationMode &&
                    DesktopVersionCompatibilityEvaluator.shouldPresent(compatAssessment, dismissedCompatKeys)
                ) {
                    val clipboardManager = LocalClipboardManager.current
                    DesktopCompatBanner(
                        assessment = compatAssessment,
                        hostName = connectionState.activeHost?.hostname?.takeIf { it.isNotBlank() } ?: tr("Desktop", "桌面端"),
                        lang = LocalAppLanguage.current,
                        onOpenGuide = { showCompatGuideSheet = true },
                        onRetry = {
                            scope.launch { coordinator.reconnectNow() }
                        },
                        onCopyDiagnostics = {
                            val diag = "PocketIon Android ${BuildConfig.VERSION_NAME} | Host ${connectionState.activeHost?.hostname ?: "PC"} (${compatAssessment.serverVersion ?: "unknown"}) | Error: ${compatAssessment.activeProtocolError ?: "none"}"
                            clipboardManager.setText(androidx.compose.ui.text.AnnotatedString(diag))
                        },
                        onDismiss = {
                            compatAssessment.dismissKey?.let { key ->
                                dismissedCompatKeys = dismissedCompatKeys + key
                            }
                        },
                        modifier = Modifier.padding(horizontal = style.spacing.screenHorizontal, vertical = 4.dp),
                    )
                }
                if (!chatState.forkWarningText.isNullOrBlank()) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = style.spacing.screenHorizontal, vertical = 4.dp)
                            .testTag("chat-fork-warning-banner"),
                        shape = RoundedCornerShape(12.dp),
                        color = colors.surfaceCard,
                        border = BorderStroke(1.dp, colors.statusWaiting.copy(alpha = 0.4f)),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Warning,
                                contentDescription = null,
                                tint = colors.statusWaiting,
                                modifier = Modifier.size(15.dp),
                            )
                            Text(
                                text = chatState.forkWarningText.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.inkReading,
                                maxLines = 4,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(
                                onClick = { coordinator.dismissForkWarning() },
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                                modifier = Modifier.testTag("chat-fork-warning-dismiss"),
                            ) {
                                Text(
                                    text = tr("Dismiss", "关闭"),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = colors.inkSecondary,
                                )
                            }
                        }
                    }
                }
                // Board 051/054/055: Docked approval card sits ABOVE the live 3-stage composer
                // (never hides or replaces the composer so users can still inspect, steer, or queue).
                val waitingForDock = if (!coordinator.isVerificationMode && activePendingDraft == null) {
                    pendingWaitingStep
                } else {
                    null
                }
                val dockInteraction = waitingForDock?.effectiveRequestedInteraction
                val isQuestionGate = dockInteraction?.kind == RequestedInteraction.MemberKind.ASK_QUESTION ||
                    dockInteraction?.kind == RequestedInteraction.MemberKind.ELICITATION
                val hasDockedApprovalCard = waitingForDock != null && dockInteraction != null && !isQuestionGate

                val hideDuplicateApprovalBanner = hasDockedApprovalCard &&
                    waitingForDock != null &&
                    chatState.stepLoadErrorText?.startsWith("Approval failed:") == true &&
                    chatState.approvalFailureMessage(activeCascadeId, waitingForDock) != null
                if (displayItems.isNotEmpty() && !hasInlineFailedBubble && !hideDuplicateApprovalBanner && !chatState.stepLoadErrorText.isNullOrBlank()) {
                    val hasFailedSend = activeFailedSend != null
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = style.spacing.screenHorizontal, vertical = 4.dp)
                            .testTag("chat-step-load-error-banner"),
                        shape = RoundedCornerShape(12.dp),
                        color = colors.surfaceCard,
                        border = BorderStroke(1.dp, colors.statusError.copy(alpha = 0.35f)),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(colors.statusError),
                            )
                            Text(
                                text = chatState.stepLoadErrorText.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.statusError,
                                maxLines = 4,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(
                                onClick = {
                                    if (hasFailedSend) {
                                        isAutoScrollPinnedToBottom = true
                                        userSendScrollNonce += 1
                                        scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                            try {
                                                val outcome = coordinator.retryLastFailedMessage(activeCascadeId)
                                                if (outcome?.dispatchedLive == true) {
                                                    onRetryLoadSteps()
                                                }
                                            } catch (e: kotlinx.coroutines.CancellationException) {
                                                throw e
                                            } catch (_: Throwable) {
                                                // Error state is already surfaced via chatStore.stepLoadErrorText
                                            }
                                        }
                                    } else {
                                        coordinator.chatStore.clearStepLoadError()
                                        onRetryLoadSteps()
                                    }
                                },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                modifier = Modifier.testTag("chat-inline-error-retry"),
                            ) {
                                Text(
                                    text = tr("Retry", "重试"),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = colors.accentPeriwinkle,
                                )
                            }
                            TextButton(
                                onClick = {
                                    if (hasFailedSend) {
                                        scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                            try {
                                                val removedDraft = coordinator.dismissFailedSend(activeCascadeId)
                                                if (removedDraft) {
                                                    onBack()
                                                }
                                            } catch (e: kotlinx.coroutines.CancellationException) {
                                                throw e
                                            } catch (_: Throwable) {
                                                coordinator.chatStore.clearStepLoadError()
                                            }
                                        }
                                    } else {
                                        coordinator.chatStore.clearStepLoadError()
                                    }
                                },
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                                modifier = Modifier.testTag("chat-inline-error-dismiss"),
                            ) {
                                Text(
                                    text = tr("Dismiss", "关闭"),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = colors.inkSecondary,
                                )
                            }
                        }
                    }
                }

                val voiceContextHint = remember(
                    localDraftText,
                    chatState.activeSteps,
                    activeSummary?.title,
                ) {
                    buildList {
                        localDraftText.trim().takeIf { it.isNotEmpty() }?.let(::add)
                        chatState.activeSteps
                            .mapNotNull { it.userInput?.trim()?.takeIf(String::isNotEmpty) }
                            .takeLast(2)
                            .forEach(::add)
                        activeSummary?.title?.trim()
                            ?.takeIf { it.isNotEmpty() && it != "New Conversation" }
                            ?.let(::add)
                    }.joinToString(" ").ifBlank { null }
                }


                val pendingAskQueueCountLabel = if (pendingWaitingCount > 1) {
                    tr("1 of $pendingWaitingCount", "1 / $pendingWaitingCount")
                } else {
                    null
                }

                if (waitingForDock != null && dockInteraction != null && isQuestionGate) {
                    DockedAgentQuestionPanel(
                        step = waitingForDock,
                        requested = dockInteraction,
                        structuredSteps = chatState.structuredQuestions,
                        onSubmit = { decision ->
                            keyboardController?.hide()
                            focusManager.clearFocus()
                            dispatchWaitingInteractionDecision(
                                step = waitingForDock,
                                decision = decision,
                            )
                        },
                        queueCountLabel = pendingAskQueueCountLabel,
                        isSubmitting = chatState.isSubmittingApproval(activeCascadeId, waitingForDock),
                        failureMessage = chatState.approvalFailureMessage(activeCascadeId, waitingForDock),
                        modifier = Modifier.padding(start = style.spacing.screenHorizontal, end = style.spacing.screenHorizontal, top = 8.dp, bottom = 4.dp),
                    )
                }

                // Draft Project & Target Device Selector Bar (step aside while @ or / list is open)
                if (activePendingDraft != null && !isChatAutocompleteVisible) {
                    val health by coordinator.hostSyncHealthFlow.collectAsStateWithLifecycle()
                    DraftTargetSelectorBar(
                        draft = activePendingDraft,
                        selectableProjects = draftSelectableProjects,
                        pairedLocalHosts = pairedLocalHosts,
                        activeHostDisplayName = cleanHostLabel,
                        isTargetHostOnline = !isPendingDraftSendBlocked,
                        hostStatus = { id, name ->
                            connectionState.displaySyncState(AgentsHostFilterScope.LocalHost(id, name), health, coordinator.isVerificationMode)
                        },
                        fallbackId = connectionState.activeHost?.instanceId.orEmpty(),
                        onSelectProject = { slug -> coordinator.updatePendingDraftProject(slug) },
                        onSelectHost = { host -> coordinator.updatePendingDraftHost(host.instanceId, host.hostname) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = style.spacing.screenHorizontal)
                            .padding(top = 10.dp, bottom = 8.dp),
                    )
                }

                // Board 051/054/055: Docked approval card sits cleanly ABOVE the live composer
                if (hasDockedApprovalCard && activeCascadeId in pendingApprovalChecks) {
                    val health by coordinator.hostSyncHealthFlow.collectAsStateWithLifecycle()
                    ApprovalCheckButton(
                        connectionLostText = activeSummary
                            ?.let { connectionState.displaySyncState(it, health, coordinator.isVerificationMode) }
                            ?.connectionLostText(lang, connectionState, health[activeSummary.originInstanceUuid]),
                        progress = approvalCheckProgress[activeCascadeId],
                        lang = lang,
                        onCheck = { coordinator.requestApprovalCheck(activeCascadeId) },
                    )
                } else if (hasDockedApprovalCard) {
                    val takeoverStep = waitingForDock!!
                    val takeoverInteraction = dockInteraction!!
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = style.spacing.screenHorizontal, end = style.spacing.screenHorizontal, top = 8.dp, bottom = 4.dp),
                    ) {
                        GenericFallbackInteractionCard(
                            step = takeoverStep,
                            requested = takeoverInteraction,
                            isSubmitting = chatState.isSubmittingApproval(activeCascadeId, takeoverStep),
                            failureMessage = chatState.approvalFailureMessage(activeCascadeId, takeoverStep),
                            onResolve = { decision ->
                                keyboardController?.hide()
                                focusManager.clearFocus()
                                dispatchWaitingInteractionDecision(
                                    step = takeoverStep,
                                    decision = decision,
                                )
                            },
                            onRejectWithFeedback = { feedback ->
                                keyboardController?.hide()
                                focusManager.clearFocus()
                                dispatchWaitingInteractionDecision(
                                    step = takeoverStep,
                                    decision = InteractionDecision.Reject,
                                    denialFeedback = feedback,
                                )
                            },
                            onRefresh = { onRetryLoadSteps() },
                            onExpandCommandDetail = { preview ->
                                keyboardController?.hide()
                                focusManager.clearFocus()
                                approvalCommandDetailPreview = preview
                            },
                            hostLabel = cleanHostLabel,
                            repoLabel = displayHeaderProject,
                            worktreeLabel = branchForPopover.ifBlank { null },
                            isDocked = true,
                            onExpandedChange = { expanded -> isDockedApprovalExpanded = expanded },
                            pendingAskIndex = 1,
                            pendingAskTotal = pendingWaitingCount.coerceAtLeast(1),
                        )
                    }
                }

                // Always-live 3-Stage Android 16 Material 3 Expressive Chat Composer (Boards 002, 051, 057–060, 065)
                val isFeedbackDraft = chatState.composerWorkflowCommand.isNullOrBlank() &&
                    SlashCommandItem.isFeedbackCommand(localDraftText)
                ChatComposerCard(
                    draftText = localDraftText,
                    onDraftChange = { updated ->
                        localDraftText = updated
                        hasPendingLocalDraftEdit = true
                        voiceController.handleUserDraftChanged(updated)
                        isSlashPopupDismissed = false
                        isSlashPopupForced = false
                        isMentionPopupDismissed = false
                    },
                    chips = workspaceState.attachedComposerChips,
                    onRemoveChip = { coordinator.workspaceStore.removeComposerChip(it) },
                    onAddPastedTextChip = { coordinator.workspaceStore.addComposerChip(it) },
                    onOpenPastedText = { activeComposerPastedTextChip = it },
                    workflowCommand = chatState.composerWorkflowCommand,
                    onRemoveWorkflowCommand = { coordinator.chatStore.setComposerWorkflowCommand(null) },
                    isSendBlocked = isPendingDraftSendBlocked && !isFeedbackDraft,
                    isHostOffline = isHeaderHostOffline && (isNoInternetTopLevel || isOfflinePairedTopLevel),
                    permissionPreset = activePermissionPreset,
                    modelPillParts = modelPillParts,
                    voiceController = voiceController,
                    voiceContextHint = voiceContextHint,
                    isCascadeStreaming = isCascadeStreamingForDisplay,
                    isMidTurnStreaming = isMidTurnStreamingForDisplay && !isFeedbackDraft,
                    isWaitingForApproval = hasDockedApprovalCard,
                    isWaitingForQuestion = waitingForDock != null && dockInteraction != null && isQuestionGate,
                    isExistingChat = displayItems.isNotEmpty() || chatState.activeSteps.isNotEmpty(),
                    isEditingQueuedMessage = activeEditingQueuedId != null,
                    onCancelQueuedEdit = { cancelEditingQueued() },
                    onConfirmQueuedEdit = { confirmEditingQueued() },
                    onAddContext = onOpenAddContext,
                    onOpenModelAndMode = onOpenModelAndMode,
                    onOpenVoice = {
                        voiceController.toggleRecording(
                            existingDraft = localDraftText,
                            appLanguage = lang,
                            contextTextHint = voiceContextHint,
                        ) { updated ->
                            localDraftText = updated
                            coordinator.chatStore.setDraftInputText(updated)
                        }
                    },
                    onStop = {
                        voiceController.stopRecording()
                        scope.launch(start = CoroutineStart.UNDISPATCHED) {
                            try {
                                coordinator.cancelActiveTurn(
                                    cascadeId = activeCascadeId,
                                    instanceUuidOverride = activeSummary?.originInstanceUuid,
                                )
                            } catch (e: kotlinx.coroutines.CancellationException) {
                                throw e
                            } catch (_: Throwable) {
                                // Best-effort cancel; local state already transitioned to cancelled.
                            }
                        }
                    },
                    onSendWithStrategy = { overrideStrategy ->
                        submitComposerDraft(overrideStrategy)
                    },
                    onSelectHighlightedAutocomplete = {
                        chatAutocompleteActionHolder.selectHighlighted?.invoke() == true
                    },
                    onInputFocusChanged = { isComposerInputFocused = it },
                    modifier = Modifier.padding(start = style.spacing.screenHorizontal, end = style.spacing.screenHorizontal, top = 0.dp, bottom = 8.dp),
                )
            }
        },
    ) { innerPadding ->
        var anchoredTopItemId by remember(activeCascadeId) { mutableStateOf(returnPlace?.topItemId) }
        var anchoredHiddenPrefixCount by remember(activeCascadeId) { mutableIntStateOf(returnPlace?.hiddenPrefixCount ?: 0) }
        var lastTotalDisplayItemCount by remember(activeCascadeId) { mutableIntStateOf(returnPlace?.totalItemCount ?: 0) }
        var isPreparingLocalBatch by remember(activeCascadeId) { mutableStateOf(false) }
        var localExpandStartedAtMs by remember(activeCascadeId) { mutableStateOf<Long?>(null) }
        var isLocalExpandDelayElapsed by remember(activeCascadeId) { mutableStateOf(false) }
        var localExpandDelayTimerJob by remember(activeCascadeId) { mutableStateOf<Job?>(null) }
        val localExpandDelayTracker = remember(activeCascadeId) { ChatLocalExpandDelayTracker() }
        var isLoadingEarlierServerHistory by remember(activeCascadeId) { mutableStateOf(false) }
        var isSilentIdlePreloadingEarlierHistory by remember(activeCascadeId) { mutableStateOf(false) }
        var wasPromotedFromSilentPrefetch by remember(activeCascadeId) { mutableStateOf(false) }
        var activeRemoteRequestRange by remember(activeCascadeId) { mutableStateOf<StepInterval?>(null) }
        var isExplicitRemoteRevealPending by remember(activeCascadeId) { mutableStateOf(false) }
        LaunchedEffect(isExplicitRemoteRevealPending) {
            chatScrollGate.setExplicitRevealPending(isExplicitRemoteRevealPending)
        }
        var failedEarlierServerHistoryBeforeStepIndex by remember(activeCascadeId) { mutableStateOf<Int?>(null) }
        var earlierServerHistoryErrorMessage by remember(activeCascadeId) { mutableStateOf<String?>(null) }
        var hasConfirmedReachedEarliestInSession by remember(activeCascadeId) { mutableStateOf(false) }
        var isPullRefreshing by remember(activeCascadeId) { mutableStateOf(false) }
        var isTimelineContentScrollable by remember(activeCascadeId) { mutableStateOf(true) }
        val processOnlyInitialBackfillAttemptedScopes = remember { mutableSetOf<ChatRemotePagingScopeKey>() }
        var hasSettledInitialScroll by remember(activeCascadeId) { mutableStateOf(false) }
        val summaryBgTaskCount = activeSummary?.effectiveRunningBackgroundTaskCount ?: 0
        val commandProbe = remember(chatState.activeSteps, hasSettledInitialScroll, summaryBgTaskCount) {
            if (!hasSettledInitialScroll) {
                null
            } else {
                chatState.activeSteps.takeLast(50).lastOrNull {
                    it.runCommand != null && (it.status == CortexStepStatus.IN_PROGRESS || it.status == CortexStepStatus.PENDING)
                }?.id ?: if (summaryBgTaskCount > 0) "summary-bg-$summaryBgTaskCount" else null
            }
        }
        var probedRunningTaskCount by remember(activeCascadeId, activeSummary?.originInstanceUuid) { mutableIntStateOf(0) }
        LaunchedEffect(activeCascadeId, activeSummary?.originInstanceUuid, activeSummary?.isCloud, commandProbe, isCascadeStreaming) {
            probedRunningTaskCount = 0
            if (commandProbe != null && activeSummary?.isCloud == false && !coordinator.isVerificationMode &&
                activeSummary.cascadeId == activeCascadeId) {
                kotlinx.coroutines.delay(600)
                try {
                    probedRunningTaskCount = coordinator.connectionStore.activeClient()
                        ?.listRunningTasks(activeCascadeId, activeSummary.originInstanceUuid)?.size ?: 0
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    // Preserve normal command rows if this optional host read fails.
                    probedRunningTaskCount = 0
                }
            }
        }
        val runningTaskCount = maxOf(summaryBgTaskCount, probedRunningTaskCount)
        var hasExploredHistoryInSession by remember(activeCascadeId) { mutableStateOf(false) }
        var boundedWindowFirstVisibleDisplayIndex by remember(activeCascadeId) {
            mutableIntStateOf(returnPlace?.windowDisplayIndex ?: 0)
        }
        var confirmedStepTrackState by remember(activeCascadeId) { mutableStateOf(ConfirmedStepTrackState()) }
        var manualDataVersionOffset by remember(activeCascadeId) { mutableLongStateOf(0L) }
        val conversationDataVersion = confirmedStepTrackState.dataVersion + manualDataVersionOffset
        var olderMessagesLoadNonce by remember(activeCascadeId) { mutableIntStateOf(0) }
        var activeSpeculativePrefetchJob by remember(activeCascadeId) { mutableStateOf<Job?>(null) }
        var activeSpeculativePrefetchToken by remember(activeCascadeId) { mutableLongStateOf(0L) }
        var activeExplicitEarlierPageJob by remember(activeCascadeId) { mutableStateOf<Job?>(null) }
        var activeExplicitEarlierPageToken by remember(activeCascadeId) { mutableLongStateOf(0L) }
        val lastValidProjectionCache = remember { ChatLastValidProjectionCache() }
        val pullRefreshState = rememberPullToRefreshState()

        val chatContext = LocalContext.current
        val chatDensity = LocalDensity.current.density.coerceAtLeast(1f)
        val lifecycleOwner = LocalLifecycleOwner.current
        val powerStateProvider = remember(chatContext) { AndroidPowerStateProvider(chatContext) }
        val viewportScrollTracker = remember(activeCascadeId) { ChatViewportScrollTracker() }
        val remoteLatencyTracker = remember { ChatRemotePrepLatencyTracker() }
        val remoteRelayTracker = remember(activeCascadeId) { ChatRemoteRelaySessionTracker() }
        val pagingInstrumentation = remember(activeCascadeId) { ChatHistoryPagingInstrumentation() }
        var isAppInForeground by remember { mutableStateOf(true) }
        var latestQuantizedSignal by remember(activeCascadeId) { mutableStateOf<ChatQuantizedViewportSignal?>(null) }
        var wasInLocalTriggerZone by remember(activeCascadeId) { mutableStateOf(false) }
        var pendingCommitAnchor by remember(activeCascadeId) { mutableStateOf<ChatCommitTimeAnchor?>(null) }
        var pendingCommitTriggerTopDistanceDp by remember(activeCascadeId) { mutableStateOf(0f) }
        var pendingCommitPrepLatencyMs by remember(activeCascadeId) { mutableStateOf(0.0) }
        var cachedNetworkBudget by remember {
            mutableStateOf(NetworkQualityBudget.forTier(NetworkQualityTier.NORMAL_WIFI))
        }
        var isSchedulerCircuitBreakerOpen by remember { mutableStateOf(false) }

        DisposableEffect(lifecycleOwner, activeCascadeId) {
            val observer = LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_START, Lifecycle.Event.ON_RESUME -> {
                        isAppInForeground = true
                    }
                    Lifecycle.Event.ON_STOP -> {
                        isAppInForeground = false
                        if (remoteRelayTracker.inFlightIsSpeculative) {
                            val cancelledBefore = remoteRelayTracker.inFlightBeforeStepIndex
                            val cancelledScope = remoteRelayTracker.inFlightScopeKey
                            activeSpeculativePrefetchToken += 1L
                            activeSpeculativePrefetchJob?.cancel()
                            activeSpeculativePrefetchJob = null
                            coordinator.cancelSpeculativeHistoryPrefetch(activeCascadeId, reason = "app_backgrounded")
                            isSilentIdlePreloadingEarlierHistory = false
                            activeRemoteRequestRange = null
                            if (cancelledBefore != null && cancelledScope != null) {
                                remoteRelayTracker.completeCancelled(cancelledScope, cancelledBefore)
                            }
                            pagingInstrumentation.recordRemotePrefetchCancelled()
                        }
                    }
                    else -> Unit
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose {
                lifecycleOwner.lifecycle.removeObserver(observer)
                if (remoteRelayTracker.inFlightIsSpeculative) {
                    activeSpeculativePrefetchToken += 1L
                    activeSpeculativePrefetchJob?.cancel()
                    activeSpeculativePrefetchJob = null
                    coordinator.cancelSpeculativeHistoryPrefetch(activeCascadeId, reason = "screen_disposed")
                }
            }
        }

        val activeStepsSnapshot = chatState.activeSteps
        val projectionVersionKey = ChatProjectionVersionKey.of(
            cascadeId = activeCascadeId,
            dataVersion = conversationDataVersion,
            timelineRevision = chatState.activeTimelineRevision,
            steps = activeStepsSnapshot,
            displayItems = displayItems,
        )
        LaunchedEffect(activeCascadeId, projectionVersionKey, pendingOptimisticStepIndices) {
            confirmedStepTrackState = advanceConfirmedStepTrackState(
                previous = confirmedStepTrackState,
                steps = activeStepsSnapshot,
                pendingOptimisticStepIndices = pendingOptimisticStepIndices,
            )
        }

        LaunchedEffect(
            activeCascadeId,
            connectionState.isConnected,
            connectionState.isDeviceNetworkReachable,
            connectionState.isNetworkExpensive,
            connectionState.isNetworkConstrained,
            connectionState.isNetworkingSuspended,
            connectionState.connectGeneration,
        ) {
            cachedNetworkBudget = runCatching { coordinator.currentNetworkBudget() }
                .getOrElse { NetworkQualityBudget.forTier(NetworkQualityTier.NORMAL_WIFI) }
            isSchedulerCircuitBreakerOpen = runCatching {
                coordinator.taskScheduler.diagnosticsSnapshot().hosts.any { it.speculativePreloadPaused }
            }.getOrDefault(false)
        }

        val allItemIds = remember(projectionVersionKey) { displayItems.map { it.id } }
        val tailWindow = remember(
            allItemIds,
            anchoredTopItemId,
            anchoredHiddenPrefixCount,
            lastTotalDisplayItemCount,
            coordinator.isVerificationMode,
            isAutoScrollPinnedToBottom,
            isExplicitRemoteRevealPending,
        ) {
            resolveChatTailWindow(
                itemIds = allItemIds,
                anchoredTopItemId = anchoredTopItemId,
                anchoredHiddenPrefixCount = anchoredHiddenPrefixCount,
                previousTotalCount = lastTotalDisplayItemCount,
                pageSize = CHAT_TAIL_WINDOW_DEFAULT_PAGE_SIZE,
                disableWindowing = coordinator.isVerificationMode,
                // Newly prefetched speculative remote pages land silently in hiddenPrefixCount
                // instead of dumping unrequested items; explicit top/retry demand reveals cleanly.
                revealPrependedPrefix = !isAutoScrollPinnedToBottom && isExplicitRemoteRevealPending,
                isAutoScrollPinnedToBottom = isAutoScrollPinnedToBottom,
            )
        }
        val isUnderResourcePressure = remember(
            powerStateProvider,
            boundedWindowFirstVisibleDisplayIndex,
            tailWindow.hiddenPrefixCount,
            isAutoScrollPinnedToBottom,
        ) {
            powerStateProvider.isLowPowerModeEnabled ||
                powerStateProvider.isThermalThrottled ||
                powerStateProvider.isMemoryUnderPressure
        }
        val boundedWindow = remember(
            displayItems.size,
            tailWindow.hiddenPrefixCount,
            boundedWindowFirstVisibleDisplayIndex,
            isAutoScrollPinnedToBottom,
            coordinator.isVerificationMode,
            isUnderResourcePressure,
        ) {
            resolveBoundedRenderWindow(
                totalDisplayItemCount = displayItems.size,
                hiddenPrefixCount = tailWindow.hiddenPrefixCount,
                firstVisibleRenderedDisplayIndex = boundedWindowFirstVisibleDisplayIndex,
                isAutoScrollPinnedToBottom = isAutoScrollPinnedToBottom,
                disableWindowing = coordinator.isVerificationMode,
                isUnderResourcePressure = isUnderResourcePressure,
            )
        }
        val hiddenPrefixCount = boundedWindow.hiddenPrefixCount
        val renderedItems = remember(
            projectionVersionKey,
            boundedWindow.visibleStartIndex,
            boundedWindow.visibleEndIndexExclusive,
        ) {
            val start = boundedWindow.visibleStartIndex.coerceIn(0, displayItems.size)
            val end = boundedWindow.visibleEndIndexExclusive.coerceIn(start, displayItems.size)
            if (start == 0 && end == displayItems.size) {
                displayItems
            } else {
                displayItems.subList(start, end)
            }
        }

        val isUnsentLocalDraft = activePendingDraft != null || coordinator.isUnsentLocalNewConversation(activeCascadeId)
        val knownHistoryStepCount = activeSummary?.stepCount ?: 0
        val isHydratedTailSlice = CascadeStep.isHydratedTailSlice(activeStepsSnapshot)
        val hasServerHydratedPrefix = isHydratedTailSlice || (
            (activeStepsSnapshot.firstOrNull()?.stepIndex ?: 0) > 0 &&
                !activeStepsSnapshot.all { it.type == CortexStepType.USER_INPUT } &&
                activeStepsSnapshot.any { it.hasRenderableChatContent }
            )
        val isAwaitingHistoricalPrefix = activePendingDraft == null &&
            !coordinator.isVerificationMode &&
            (connectionState.hasPairedBackend || connectionState.isConnected) &&
            !hasServerHydratedPrefix &&
            (knownHistoryStepCount > CascadeStep.coveredStepExtent(activeStepsSnapshot) ||
                (activeStepsSnapshot.firstOrNull()?.stepIndex ?: 0) > 0) &&
            (activeStepsSnapshot.isEmpty() ||
                (activeStepsSnapshot.firstOrNull()?.stepIndex ?: 0) > 0 ||
                (activeStepsSnapshot.all { it.type == CortexStepType.USER_INPUT } &&
                    !isCascadeStreaming &&
                    activeCascadeId !in chatState.inFlightSendCascadeIds))
        val contiguousLocalPrefixStructure = remember(
            projectionVersionKey,
            hiddenPrefixCount,
            chatState.expandedEvidenceGroupIds,
        ) {
            computeContiguousHiddenLocalStructure(
                allSteps = activeStepsSnapshot,
                displayItems = displayItems,
                hiddenPrefixCount = hiddenPrefixCount,
                expandedEvidenceGroupIds = chatState.expandedEvidenceGroupIds,
                initialExpandedStepLimit = CascadeTimelineRow.DEFAULT_INITIAL_EXPANDED_STEP_LIMIT,
            )
        }
        val contiguousLocalPrefix = contiguousLocalPrefixStructure.toMetrics(
            estimatedRowHeightDp = viewportScrollTracker.currentEstimatedRowHeightDp,
        )
        val hasUnloadedServerHistoryPrefix = activePendingDraft == null &&
            !coordinator.isVerificationMode &&
            !isUnsentLocalDraft &&
            (connectionState.hasPairedBackend || connectionState.isConnected) &&
            (hasServerHydratedPrefix || contiguousLocalPrefix.hasRemoteGapBeforeContiguousLocal)
        val activeFirstStepIndex = contiguousLocalPrefix.nextRemoteGapEndExclusive.takeIf { it > 0 }
            ?: (activeStepsSnapshot.firstOrNull()?.stepIndex ?: 0)
        val activeEarlierServerHistoryError = if (
            activeFirstStepIndex > 0 &&
            failedEarlierServerHistoryBeforeStepIndex == activeFirstStepIndex
        ) {
            earlierServerHistoryErrorMessage
        } else {
            null
        }
        val bodyCompleteness = remember(
            projectionVersionKey,
            activeSummary?.status,
            knownHistoryStepCount,
            allPendingWaitingSteps,
            chatState.isLoadingSteps,
            chatState.isSyncingLatestSteps,
            activeCascadeId in chatState.inFlightForegroundSyncCascadeIds,
            isAwaitingHistoricalPrefix,
            isCascadeStreaming,
            pendingOptimisticStepIndices,
        ) {
            evaluateAndroidChatBodyCompleteness(
                steps = activeStepsSnapshot,
                displayItems = displayItems,
                summaryStatus = activeSummary?.status,
                knownStepCount = knownHistoryStepCount,
                pendingWaitingSteps = allPendingWaitingSteps,
                isLoadingSteps = chatState.isLoadingSteps,
                isSyncingLatestSteps = chatState.isSyncingLatestSteps,
                isForegroundSyncInFlight = activeCascadeId in chatState.inFlightForegroundSyncCascadeIds,
                isAwaitingHistoricalPrefix = isAwaitingHistoricalPrefix,
                isCascadeStreaming = isCascadeStreaming,
                pendingOptimisticStepIndices = pendingOptimisticStepIndices,
            )
        }
        val isAtTopBoundaryNow = !isAutoScrollPinnedToBottom &&
            !isPullRefreshing &&
            (latestQuantizedSignal?.isAtTopBoundary == true)
        val hasConfirmedBeginningOfHistory = activeStepsSnapshot.isNotEmpty() &&
            activeFirstStepIndex == 0 &&
            !hasUnloadedServerHistoryPrefix &&
            !isAwaitingHistoricalPrefix &&
            bodyCompleteness.missingGaps.isEmpty() &&
            failedEarlierServerHistoryBeforeStepIndex == null &&
            earlierServerHistoryErrorMessage == null &&
            (knownHistoryStepCount > 0 ||
                hasConfirmedReachedEarliestInSession ||
                (!isHydratedTailSlice && bodyCompleteness.isRemoteCaughtUp && !connectionState.hasPairedBackend))
        val topPaginationState = resolveHistoryPaginationTopState(
            hiddenPrefixCount = hiddenPrefixCount,
            hasUnloadedServerHistoryPrefix = hasUnloadedServerHistoryPrefix,
            isAtTopBoundary = isAtTopBoundaryNow,
            isPreparingLocalBatch = isPreparingLocalBatch,
            localExpandStartedAtMonotonicMs = localExpandStartedAtMs,
            nowMonotonicMs = SystemClock.elapsedRealtime(),
            isLocalExpandDelayElapsed = isLocalExpandDelayElapsed,
            isSilentPrefetchInFlight = isSilentIdlePreloadingEarlierHistory || remoteRelayTracker.isSilentPrefetchInFlight,
            isExplicitRemoteLoadInFlight = isLoadingEarlierServerHistory || remoteRelayTracker.isExplicitRemoteLoadInFlight,
            wasPromotedFromSilentPrefetch = wasPromotedFromSilentPrefetch || remoteRelayTracker.wasPromotedFromSilentPrefetch,
            activeRequestRange = activeRemoteRequestRange ?: remoteRelayTracker.inFlightRange,
            failedBeforeStepIndex = failedEarlierServerHistoryBeforeStepIndex,
            errorMessage = activeEarlierServerHistoryError,
            isNetworkReachable = connectionState.isDeviceNetworkReachable && !connectionState.isNetworkingSuspended,
            isHostOnline = !connectionState.hasPairedBackend || isActiveSessionHostOnline,
            oldestLoadedStepIndex = activeFirstStepIndex,
            knownTotalStepCount = knownHistoryStepCount,
            hasConfirmedBeginningOfHistory = hasConfirmedBeginningOfHistory,
            missingGaps = bodyCompleteness.missingGaps,
            loadedStepsNotEmpty = activeStepsSnapshot.isNotEmpty(),
            totalDisplayItemCount = displayItems.size,
            hasExploredHistory = hasExploredHistoryInSession,
            isVerificationMode = coordinator.isVerificationMode,
            isAwaitingHistoricalPrefix = isAwaitingHistoricalPrefix,
            isUnsentLocalDraft = isUnsentLocalDraft,
        )
        LaunchedEffect(activeCascadeId, topPaginationState, isUnsentLocalDraft) {
            if (activeCascadeId.isNotBlank() && !isUnsentLocalDraft) {
                coordinator.chatStore.setHistoryPaginationTopState(activeCascadeId, topPaginationState)
            }
        }
        val showExplicitLoadEarlierPill = ChatViewportHistory.shouldOfferExplicitLoadEarlierPill(
            hasUnloadedServerHistoryPrefix = hasUnloadedServerHistoryPrefix,
            hasReadableBody = bodyCompleteness.hasReadableBody,
            visibleDisplayItemCount = renderedItems.size,
            isContentScrollable = isTimelineContentScrollable,
        )
        val pullToRefreshPolicy = evaluateChatPullToRefreshPolicy(
            isVerificationMode = coordinator.isVerificationMode,
            hasPendingDraft = activePendingDraft != null,
            activeCascadeId = activeCascadeId,
            isUnsentLocalNewConversation = isUnsentLocalDraft,
            hasPairedOrConnectedBackend = connectionState.hasPairedBackend || connectionState.isConnected,
            isLoadingSteps = chatState.isLoadingSteps || isLoadingEarlierServerHistory,
            hasInFlightStepSync = activeCascadeId in chatState.inFlightForegroundSyncCascadeIds,
            isLoadingOlderMessages = isPreparingLocalBatch,
            hiddenPrefixCount = hiddenPrefixCount,
            isCascadeStreaming = isCascadeStreaming,
            isConnectingToBackend = !connectionState.isConnected && connectionState.isConnecting,
            isRefreshingRelayHosts = connectionState.isRefreshingRelayHosts,
            isPullRefreshing = isPullRefreshing,
            hasUnloadedPrefixOnShortList = hasUnloadedServerHistoryPrefix &&
                (!bodyCompleteness.hasReadableBody || !isTimelineContentScrollable),
        )

        val latestPullToRefreshPolicy by rememberUpdatedState(pullToRefreshPolicy)

        val activeChannelName = connectionState.activeHost?.channel?.name ?: "DIRECT"
        val activeHostScopeId = activeSummary?.originInstanceUuid?.takeIf { it.isNotBlank() }
            ?: connectionState.activeHost?.instanceId
            ?: "default-host"
        val currentPagingScopeKey = ChatRemotePagingScopeKey(
            accountKey = connectionState.activeAuthUser,
            channel = activeChannelName,
            hostId = activeHostScopeId,
            cascadeId = activeCascadeId,
            connectionGeneration = connectionState.connectGeneration,
            dataVersion = conversationDataVersion,
        )
        LaunchedEffect(currentPagingScopeKey) {
            val didSwitch = remoteRelayTracker.syncScope(currentPagingScopeKey)
            if (didSwitch) {
                activeSpeculativePrefetchToken += 1L
                activeSpeculativePrefetchJob?.cancel()
                activeSpeculativePrefetchJob = null
                activeExplicitEarlierPageToken += 1L
                activeExplicitEarlierPageJob?.cancel()
                activeExplicitEarlierPageJob = null
                isLoadingEarlierServerHistory = false
                isSilentIdlePreloadingEarlierHistory = false
                wasPromotedFromSilentPrefetch = false
                activeRemoteRequestRange = null
                isExplicitRemoteRevealPending = false
                failedEarlierServerHistoryBeforeStepIndex = null
                earlierServerHistoryErrorMessage = null
                hasConfirmedReachedEarliestInSession = false
                localExpandDelayTimerJob?.cancel()
                localExpandDelayTimerJob = null
                localExpandDelayTracker.complete()
                localExpandStartedAtMs = null
                isLocalExpandDelayElapsed = false
            } else {
                failedEarlierServerHistoryBeforeStepIndex = remoteRelayTracker.failedBoundaryStepIndex
                earlierServerHistoryErrorMessage = remoteRelayTracker.errorMessage
            }
        }

        val latestPagingScopeKey by rememberUpdatedState(currentPagingScopeKey)
        val latestContiguousLocalPrefix by rememberUpdatedState(contiguousLocalPrefix)
        val latestHasUnloadedServerPrefix by rememberUpdatedState(hasUnloadedServerHistoryPrefix)
        val latestIsCascadeStreaming by rememberUpdatedState(isCascadeStreaming)
        val latestIsAwaitingHistoricalPrefix by rememberUpdatedState(isAwaitingHistoricalPrefix)
        val latestConnectionState by rememberUpdatedState(connectionState)
        val latestIsHostOnline by rememberUpdatedState(!connectionState.hasPairedBackend || isActiveSessionHostOnline)
        val latestActiveSummary by rememberUpdatedState(activeSummary)
        val latestCachedNetworkBudget by rememberUpdatedState(cachedNetworkBudget)
        val latestCircuitBreakerOpen by rememberUpdatedState(isSchedulerCircuitBreakerOpen)

        fun requestRemoteHistoryPaging(
            triggerSource: ChatHistoryPagingTriggerSource,
            signalOverride: ChatQuantizedViewportSignal? = null,
            isProgrammaticScroll: Boolean = false,
            beforeStepIndexOverride: Int? = null,
            initialRemainingSearchSteps: Int = ChatHistoryPagingConstants.PROCESS_SPAN_SEARCH_BUDGET_STEPS,
        ) {
            val scopeKey = latestPagingScopeKey
            val targetCid = scopeKey.cascadeId
            if (targetCid.isBlank()) return
            val signal = signalOverride ?: latestQuantizedSignal ?: ChatQuantizedViewportSignal(
                viewportHeightDp = 800f,
                density = chatDensity,
                distanceToLocalTopDp = 0f,
                distanceBandIndex = 0,
                signedUpwardVelocityDpPerSec = 0f,
                velocityBand = ChatScrollVelocityBand.IDLE,
                direction = ChatScrollDirection.IDLE,
                isScrollInProgress = false,
                isUserDragging = false,
                isDecelerating = false,
                estimatedRowHeightDp = viewportScrollTracker.currentEstimatedRowHeightDp,
                firstVisibleContentRowIndex = 0,
                firstVisibleContentRowKey = null,
                firstVisibleContentRowOffsetPx = 0,
                wasChromeAtIndexZero = false,
                nearTopEdge = true,
            )
            val connNow = latestConnectionState
            val budgetNow = latestCachedNetworkBudget
            val prepEstimateMs = remoteLatencyTracker.estimatedPrepTimeMs(
                channel = scopeKey.channel,
                hostId = scopeKey.hostId,
                tier = budgetNow.tier,
            )
            val summaryNow = latestActiveSummary
            val isCloudNow = coordinator.isSummaryCloudRuntime(targetCid, summaryNow)
            val effectiveContiguousPrefix = if (beforeStepIndexOverride != null) {
                latestContiguousLocalPrefix.copy(
                    oldestLoadedStepIndex = beforeStepIndexOverride,
                    oldestContiguousCachedStepIndex = beforeStepIndexOverride,
                    hasRemoteGapBeforeContiguousLocal = beforeStepIndexOverride > 0,
                )
            } else if (triggerSource != ChatHistoryPagingTriggerSource.EXPLICIT_TOP_OR_RETRY) {
                val baseGap = latestContiguousLocalPrefix.nextRemoteGapEndExclusive
                val cachedFloor = if (baseGap > 0) coordinator.cachedContiguousFloorBefore(targetCid, baseGap) else baseGap
                if (cachedFloor < baseGap) {
                    latestContiguousLocalPrefix.copy(
                        oldestContiguousCachedStepIndex = cachedFloor,
                        hasRemoteGapBeforeContiguousLocal = cachedFloor > 0,
                    )
                } else {
                    latestContiguousLocalPrefix
                }
            } else {
                latestContiguousLocalPrefix
            }
            val decision = evaluateUnifiedRemoteHistoryPaging(
                ChatRemotePagingInput(
                    scopeKey = scopeKey,
                    triggerSource = triggerSource,
                    signal = signal,
                    contiguousLocalPrefix = effectiveContiguousPrefix,
                    hasSettledInitialScroll = hasSettledInitialScroll,
                    hasUnloadedServerHistoryPrefix = latestHasUnloadedServerPrefix,
                    isAutoScrollPinnedToBottom = isAutoScrollPinnedToBottom,
                    isProgrammaticScroll = isProgrammaticScroll,
                    isPullRefreshing = isPullRefreshing,
                    isAwaitingHistoricalPrefix = latestIsAwaitingHistoricalPrefix,
                    isCascadeStreaming = latestIsCascadeStreaming,
                    isCloudSession = isCloudNow,
                    isVerificationMode = coordinator.isVerificationMode,
                    isAppInForeground = isAppInForeground,
                    enableSpeculativePreload = ConnectionPowerPolicy.enableSpeculativePreload,
                    isNetworkReachable = connNow.isDeviceNetworkReachable,
                    isNetworkingSuspended = connNow.isNetworkingSuspended,
                    isHostOnline = latestIsHostOnline,
                    networkBudget = budgetNow,
                    isLowPowerMode = powerStateProvider.isLowPowerModeEnabled,
                    isThermalThrottled = powerStateProvider.isThermalThrottled,
                    isMemoryUnderPressure = powerStateProvider.isMemoryUnderPressure,
                    isCircuitBreakerOpen = latestCircuitBreakerOpen,
                    failedBoundaryStepIndex = remoteRelayTracker.failedBoundaryStepIndex,
                    hasAlreadyIdlePreloaded = remoteRelayTracker.hasAlreadyIdlePreloaded,
                    idlePrefetchedPagesCount = remoteRelayTracker.idlePrefetchedPagesCount,
                    inFlightBeforeStepIndex = remoteRelayTracker.inFlightBeforeStepIndex,
                    inFlightIsSpeculative = remoteRelayTracker.inFlightIsSpeculative,
                    inFlightScopeKey = remoteRelayTracker.inFlightScopeKey,
                    prefetchedAheadPagesCount = remoteRelayTracker.prefetchedAheadPagesCount,
                    estimatedPrepTimeMs = prepEstimateMs,
                ),
            )
            when (decision.action) {
                ChatRemotePagingActionKind.NONE -> return
                ChatRemotePagingActionKind.CANCEL_SPECULATIVE -> {
                    val cancelledBefore = remoteRelayTracker.inFlightBeforeStepIndex
                    activeSpeculativePrefetchToken += 1L
                    activeSpeculativePrefetchJob?.cancel()
                    activeSpeculativePrefetchJob = null
                    coordinator.cancelSpeculativeHistoryPrefetch(targetCid, reason = "fast_reversal_cancel")
                    isSilentIdlePreloadingEarlierHistory = false
                    activeRemoteRequestRange = null
                    if (cancelledBefore != null) {
                        remoteRelayTracker.completeCancelled(scopeKey, cancelledBefore)
                    }
                    remoteLatencyTracker.recordCancel(scopeKey.channel, scopeKey.hostId, budgetNow.tier)
                    pagingInstrumentation.recordRemotePrefetchCancelled()
                    return
                }
                ChatRemotePagingActionKind.ADOPT_IN_FLIGHT_AS_EXPLICIT -> {
                    remoteRelayTracker.promoteInFlightToExplicit()
                    // Promote the shared KMP engine's in-flight silent prefetch in place (ZERO duplicate RPC!).
                    coordinator.promoteInFlightHistoryPrefetch(
                        cascadeId = targetCid,
                        beforeStepIndex = decision.beforeStepIndex,
                        revealOnCompletion = true,
                    )
                    // Transfer ownership from speculative slot to explicit slot so later speculative
                    // cancellations (fast reversal / backgrounding) never abort active user demand.
                    if (activeSpeculativePrefetchJob != null) {
                        activeExplicitEarlierPageJob = activeSpeculativePrefetchJob
                        activeExplicitEarlierPageToken = activeSpeculativePrefetchToken
                        activeSpeculativePrefetchJob = null
                    }
                    isAutoScrollPinnedToBottom = false
                    isExplicitRemoteRevealPending = true
                    isLoadingEarlierServerHistory = true
                    isSilentIdlePreloadingEarlierHistory = false
                    wasPromotedFromSilentPrefetch = true
                    activeRemoteRequestRange = decision.targetRange ?: remoteRelayTracker.inFlightRange
                    failedEarlierServerHistoryBeforeStepIndex = null
                    earlierServerHistoryErrorMessage = null
                    hasExploredHistoryInSession = true
                    pagingInstrumentation.recordRemotePrefetchHit()
                    return
                }
                ChatRemotePagingActionKind.PREFETCH_TO_CACHE,
                ChatRemotePagingActionKind.EXPLICIT_LOAD -> {
                    val isSpeculative = decision.action == ChatRemotePagingActionKind.PREFETCH_TO_CACHE
                    if (isSpeculative && triggerSource == ChatHistoryPagingTriggerSource.SCROLL_PROGRESS &&
                        !remoteRelayTracker.allowViewportChange(SystemClock.elapsedRealtime())
                    ) return
                    var beforeIdx = decision.beforeStepIndex
                    if (beforeIdx <= 0) return
                    if (isSpeculative && (
                            remoteRelayTracker.isBoundaryAlreadySpeculativelyCached(beforeIdx) ||
                                coordinator.cachedContiguousFloorBefore(targetCid, beforeIdx) < beforeIdx
                            )
                    ) {
                        return
                    }
                    if (!isSpeculative && decision.reason == "supersede_incompatible_speculative") {
                        val supersededBefore = remoteRelayTracker.inFlightBeforeStepIndex
                        val supersededScope = remoteRelayTracker.inFlightScopeKey
                        activeSpeculativePrefetchToken += 1L
                        activeSpeculativePrefetchJob?.cancel()
                        activeSpeculativePrefetchJob = null
                        coordinator.cancelSpeculativeHistoryPrefetch(targetCid, reason = "superseded_by_explicit")
                        isSilentIdlePreloadingEarlierHistory = false
                        if (supersededBefore != null && supersededScope != null) {
                            remoteRelayTracker.completeCancelled(supersededScope, supersededBefore)
                        }
                    }
                    val requestToken = maxOf(activeSpeculativePrefetchToken, activeExplicitEarlierPageToken) + 1L
                    if (isSpeculative) {
                        activeSpeculativePrefetchToken = requestToken
                    } else {
                        activeExplicitEarlierPageToken = requestToken
                    }
                    remoteRelayTracker.beginRequest(
                        scopeKey = scopeKey,
                        beforeStepIndex = beforeIdx,
                        isSpeculative = isSpeculative,
                        fromIdlePreload = triggerSource == ChatHistoryPagingTriggerSource.POST_ENTRY_IDLE,
                        targetRange = decision.targetRange,
                    )
                    activeRemoteRequestRange = decision.targetRange
                    wasPromotedFromSilentPrefetch = false
                    if (isSpeculative) {
                        isSilentIdlePreloadingEarlierHistory = true
                        pagingInstrumentation.recordRemotePrefetchIssued()
                    } else {
                        isAutoScrollPinnedToBottom = false
                        isExplicitRemoteRevealPending = true
                        isLoadingEarlierServerHistory = true
                        failedEarlierServerHistoryBeforeStepIndex = null
                        earlierServerHistoryErrorMessage = null
                        hasExploredHistoryInSession = true
                        pagingInstrumentation.recordTopStallStart(SystemClock.elapsedRealtime())
                    }
                    val startedAtMs = SystemClock.elapsedRealtime()
                    fun isActiveToken(): Boolean =
                        activeSpeculativePrefetchToken == requestToken || activeExplicitEarlierPageToken == requestToken
                    val job = scope.launch {
                        try {
                            val liveBudget = runCatching { coordinator.currentNetworkBudget() }
                                .getOrElse { budgetNow }
                            cachedNetworkBudget = liveBudget
                            val effectivePageSize = if (powerStateProvider.isLowPowerModeEnabled ||
                                powerStateProvider.isThermalThrottled ||
                                powerStateProvider.isMemoryUnderPressure
                            ) coordinator.recommendedHistoryPageSize().coerceAtLeast(5)
                            else coordinator.viewportHistoryPageSize(targetCid, beforeIdx, isSpeculative).coerceAtLeast(5)
                            val authoritativeKnownStepCount = summaryNow?.stepCount ?: 0
                            var contiguousAfter: Int = if (isSpeculative) {
                                // Phase 2 cache-only speculative prefetch: writes strictly to KMP range
                                // cache without mutating `chatState.activeSteps` or dumping unrequested
                                // rows into a scrolling list.
                                val sharedTrigger = if (triggerSource == ChatHistoryPagingTriggerSource.POST_ENTRY_IDLE) {
                                    dev.antigravity.shared.domain.ChatHistoryTriggerSource.POST_ENTRY_IDLE
                                } else {
                                    dev.antigravity.shared.domain.ChatHistoryTriggerSource.SCROLL_PROGRESS
                                }
                                coordinator.prefetchEarlierHistoryPageToCache(
                                    cascadeId = targetCid,
                                    beforeStepIndex = beforeIdx,
                                    pageSize = effectivePageSize,
                                    knownStepCount = authoritativeKnownStepCount,
                                    isCloud = isCloudNow,
                                    instanceUuidOverride = summaryNow?.originInstanceUuid,
                                    triggerSource = sharedTrigger,
                                )
                                val cachedFloor = coordinator.cachedContiguousFloorBefore(targetCid, beforeIdx)
                                if (cachedFloor < beforeIdx && remoteRelayTracker.pendingRevealOnExplicitCompletion) {
                                    // Promoted to explicit demand while in-flight: reveal from 0-RTT range cache now.
                                    coordinator.revealCachedEarlierHistoryPage(
                                        cascadeId = targetCid,
                                        beforeStepIndex = beforeIdx,
                                        pageSize = effectivePageSize,
                                        knownStepCount = authoritativeKnownStepCount,
                                    )
                                }
                                cachedFloor
                            } else {
                                // Explicit top/retry demand: serves 0-RTT range cache hit if already
                                // prefetched, promotes any matching in-flight prefetch, or fetches missing range.
                                val loadedSteps = coordinator.loadEarlierHistoryPage(
                                    cascadeId = targetCid,
                                    beforeStepIndex = beforeIdx,
                                    pageSize = effectivePageSize,
                                    knownStepCount = authoritativeKnownStepCount,
                                    isCloud = isCloudNow,
                                    instanceUuidOverride = summaryNow?.originInstanceUuid,
                                )
                                // Inspect commit-time store timeline first; never jump across a non-adjacent gap.
                                val effectiveSteps = coordinator.chatState.value.stepsByCascadeId[targetCid]
                                    ?.takeIf { it.isNotEmpty() }
                                    ?: loadedSteps
                                resolveContiguousFloorAfterEarlierPage(
                                    stepsAfterLoad = effectiveSteps,
                                    beforeStepIndex = beforeIdx,
                                )
                            }
                            var remaining = initialRemainingSearchSteps.coerceAtLeast(1)
                            for (followUp in 1..ChatHistoryPagingConstants.MAX_PROCESS_SPAN_FOLLOW_UP_PAGES) {
                                if (activeExplicitEarlierPageToken != requestToken || latestPagingScopeKey != scopeKey ||
                                    !isAppInForeground || (isAutoScrollPinnedToBottom && isTimelineContentScrollable) || contiguousAfter >= beforeIdx ||
                                    coordinator.chatState.value.activeCascadeId != targetCid ||
                                    latestQuantizedSignal?.direction == ChatScrollDirection.DOWNWARD_TOWARD_NEWER
                                ) break
                                val start = ChatViewportHistory.processOnlyPrefix(
                                    coordinator.chatState.value.activeSteps, beforeIdx, remaining,
                                ) ?: break
                                if (start != contiguousAfter) break
                                val size = coordinator.viewportHistoryPageSize(targetCid, start, false).coerceIn(5, remaining - (beforeIdx - start))
                                if (!isActiveToken() || latestPagingScopeKey != scopeKey) break
                                remoteRelayTracker.completeSuccess(scopeKey, beforeIdx, start)
                                remaining -= beforeIdx - start
                                beforeIdx = start
                                remoteRelayTracker.beginRequest(scopeKey, beforeIdx, false, false, null)
                                coordinator.loadEarlierHistoryPage(targetCid, start, size, authoritativeKnownStepCount,
                                    isCloudNow, summaryNow?.originInstanceUuid)
                                contiguousAfter = resolveContiguousFloorAfterEarlierPage(coordinator.chatState.value.activeSteps, start)
                            }
                            val elapsedMs = (SystemClock.elapsedRealtime() - startedAtMs).coerceAtLeast(1L)
                            val accepted = remoteRelayTracker.completeSuccess(
                                requestScopeKey = scopeKey,
                                beforeStepIndex = beforeIdx,
                                newOldestContiguousStepIndex = contiguousAfter,
                            )
                            var chainNextIdleLead = false
                            var chainPostExplicitLead = false
                            if (accepted) {
                                if (contiguousAfter < beforeIdx) {
                                    remoteLatencyTracker.recordSuccess(
                                        channel = scopeKey.channel,
                                        hostId = scopeKey.hostId,
                                        tier = liveBudget.tier,
                                        durationMs = elapsedMs,
                                    )
                                    if (contiguousAfter == 0 && isActiveToken()) {
                                        hasConfirmedReachedEarliestInSession = true
                                    }
                                    if (isActiveToken()) {
                                        isExplicitRemoteRevealPending = remoteRelayTracker.pendingRevealOnExplicitCompletion
                                        if (triggerSource == ChatHistoryPagingTriggerSource.POST_ENTRY_IDLE &&
                                            contiguousAfter > 0 &&
                                            liveBudget.adjacentPagePrefetchDepth >= 2 &&
                                            remoteRelayTracker.idlePrefetchedPagesCount < 2 &&
                                            remoteRelayTracker.prefetchedAheadPagesCount < 2 &&
                                            !latestIsCascadeStreaming &&
                                            coordinator.chatState.value.activeCascadeId == targetCid
                                        ) {
                                            chainNextIdleLead = true
                                        } else if (!isSpeculative &&
                                            contiguousAfter > 0 &&
                                            !isAutoScrollPinnedToBottom &&
                                            !latestIsCascadeStreaming &&
                                            liveBudget.adjacentPagePrefetchDepth > 0 &&
                                            remoteRelayTracker.prefetchedAheadPagesCount == 0 &&
                                            coordinator.chatState.value.activeCascadeId == targetCid
                                        ) {
                                            chainPostExplicitLead = true
                                        }
                                    }
                                } else {
                                    remoteLatencyTracker.recordFailure(
                                        channel = scopeKey.channel,
                                        hostId = scopeKey.hostId,
                                        tier = liveBudget.tier,
                                    )
                                    if (isActiveToken()) {
                                        isExplicitRemoteRevealPending = false
                                        remoteRelayTracker.clearExplicitRevealLatch()
                                    }
                                }
                                if (isActiveToken()) {
                                    failedEarlierServerHistoryBeforeStepIndex = remoteRelayTracker.failedBoundaryStepIndex
                                    earlierServerHistoryErrorMessage = remoteRelayTracker.errorMessage
                                }
                            } else if (isActiveToken()) {
                                isExplicitRemoteRevealPending = false
                                remoteRelayTracker.clearExplicitRevealLatch()
                            }
                            if (chainNextIdleLead || chainPostExplicitLead) {
                                val nextTrigger = if (chainNextIdleLead) {
                                    ChatHistoryPagingTriggerSource.POST_ENTRY_IDLE
                                } else {
                                    ChatHistoryPagingTriggerSource.SCROLL_PROGRESS
                                }
                                scope.launch {
                                    kotlinx.coroutines.yield()
                                    if (latestPagingScopeKey == scopeKey &&
                                        isAppInForeground &&
                                        !latestIsCascadeStreaming &&
                                        coordinator.chatState.value.activeCascadeId == targetCid
                                    ) {
                                        requestRemoteHistoryPaging(triggerSource = nextTrigger)
                                    }
                                }
                            }
                        } catch (e: CancellationException) {
                            remoteRelayTracker.completeCancelled(scopeKey, beforeIdx)
                            remoteLatencyTracker.recordCancel(scopeKey.channel, scopeKey.hostId, budgetNow.tier)
                            if (activeExplicitEarlierPageToken == requestToken) {
                                isExplicitRemoteRevealPending = false
                            }
                            throw e
                        } catch (t: Throwable) {
                            val formatted = dev.antigravity.shared.protocol.ProtocolCompatibilityEngine
                                .formatUserFacingRpcError(t)
                                .takeIf { it.isNotBlank() }
                                ?: "Failed to load earlier messages"
                            remoteLatencyTracker.recordFailure(scopeKey.channel, scopeKey.hostId, budgetNow.tier)
                            val accepted = remoteRelayTracker.completeFailure(
                                requestScopeKey = scopeKey,
                                beforeStepIndex = beforeIdx,
                                formattedError = formatted,
                            )
                            if (isActiveToken()) {
                                if (activeExplicitEarlierPageToken == requestToken) {
                                    isExplicitRemoteRevealPending = false
                                }
                                if (accepted) {
                                    failedEarlierServerHistoryBeforeStepIndex = remoteRelayTracker.failedBoundaryStepIndex
                                    earlierServerHistoryErrorMessage = remoteRelayTracker.errorMessage
                                }
                            }
                        } finally {
                            if (activeSpeculativePrefetchToken == requestToken) {
                                isSilentIdlePreloadingEarlierHistory = false
                                activeSpeculativePrefetchJob = null
                            }
                            if (activeExplicitEarlierPageToken == requestToken) {
                                isLoadingEarlierServerHistory = false
                                wasPromotedFromSilentPrefetch = false
                                pagingInstrumentation.recordTopStallEnd(SystemClock.elapsedRealtime())
                                activeExplicitEarlierPageJob = null
                            }
                            if (activeSpeculativePrefetchToken == requestToken || activeExplicitEarlierPageToken == requestToken) {
                                activeRemoteRequestRange = remoteRelayTracker.inFlightRange
                            }
                        }
                    }
                    if (isSpeculative) {
                        activeSpeculativePrefetchJob = job
                    } else {
                        activeExplicitEarlierPageJob = job
                    }
                }
            }
        }

        val chatView = LocalView.current
        fun triggerPullRefresh() {
            if (!latestPullToRefreshPolicy.canStartRefresh) return
            remoteRelayTracker.clearFailureBoundary()
            failedEarlierServerHistoryBeforeStepIndex = null
            earlierServerHistoryErrorMessage = null
            manualDataVersionOffset += 1L
            val targetCascadeId = activeCascadeId
            val initialStepCount = coordinator.chatState.value.activeSteps.size
            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                isPullRefreshing = true
                try {
                    if (coordinator.chatState.value.lastFailedSendByCascadeId[targetCascadeId] == null) {
                        coordinator.chatStore.clearStepLoadError()
                    }
                    val connNow = coordinator.connectionState.value
                    val summaryNow = coordinator.routingSummary(targetCascadeId)
                    val isCloudNow = coordinator.isSummaryCloudRuntime(targetCascadeId, summaryNow)
                    val hostOnlineNow = if (isCloudNow) {
                        connNow.isHostScopeOnline(AgentsHostFilterScope.AntigravityCloud)
                    } else {
                        coordinator.isHostOnlineForSummary(summaryNow)
                    }
                    if (!isCloudNow && !hostOnlineNow && connNow.hasPairedBackend) {
                        val probed = if (connNow.activeHost?.channel == dev.antigravity.shared.model.RemoteConnectionChannel.CLOUD_RELAY &&
                            connNow.isDeviceNetworkReachable
                        ) {
                            runCatching { coordinator.refreshAvailableRelayHosts(verifyEndToEnd = false) }.getOrNull()
                        } else {
                            null
                        }
                        if (probed == null) {
                            runCatching { coordinator.reconnectNow() }
                        }
                    } else if (isCloudNow && !hostOnlineNow && connNow.hasPairedBackend) {
                        runCatching { coordinator.reconnectNow() }
                    }
                    coordinator.refreshLatestSteps(
                        cascadeId = targetCascadeId,
                        knownStepCount = summaryNow?.stepCount ?: 0,
                        isCloud = isCloudNow,
                        instanceUuidOverride = summaryNow?.originInstanceUuid,
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    // Sync errors are surfaced via chatStore.stepLoadErrorText.
                } finally {
                    val didReceiveNewSteps = coordinator.chatState.value.activeSteps.size > initialStepCount
                    isPullRefreshing = false
                    if (!didReceiveNewSteps && !coordinator.isVerificationMode) {
                        chatView.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    }
                }
            }
        }

        val isFirstOpenSlowHintActive by remember(coordinator, activeCascadeId) {
            coordinator.firstOpenSlowHintActiveByCascadeId
                .map { activeCascadeId in it }
                .distinctUntilChanged()
        }.collectAsStateWithLifecycle(initialValue = false)
        // Strict state isolation (Item 1 & 9): initial load (`isLoadingInitialChat`) and latest
        // message sync (`isSyncingLatestSteps`) drive the floating pill independently from earlier
        // history pagination (`topPaginationState`), which renders exclusively in the constant-height
        // top status slot.
        val floatingPillKind = resolveAndroidChatFloatingPillKind(
            isPullRefreshing = isPullRefreshing,
            isOfflineReconnectingTopLevel = isOfflineReconnectingTopLevel,
            hasPendingDraft = activePendingDraft != null,
            isVerificationMode = coordinator.isVerificationMode,
            isUnsentLocalDraft = isUnsentLocalDraft,
            hasPairedOrConnectedBackend = connectionState.hasPairedBackend || connectionState.isConnected,
            isConnected = connectionState.isConnected,
            isConnecting = connectionState.isConnecting,
            isLoadingInitialChat = chatState.isLoadingInitialChat,
            isSyncingLatestSteps = chatState.isSyncingLatestSteps,
            isCascadeStreaming = isCascadeStreaming,
            hasPendingWaitingStep = pendingWaitingStep != null,
            hasDisplayItems = displayItems.isNotEmpty(),
            hasUnansweredLatestUserTurn = CascadeStep.hasUnansweredLatestUserTurn(chatState.activeSteps),
            isAwaitingHistoricalPrefix = isAwaitingHistoricalPrefix,
            isSendingActiveMessage = activeCascadeId in chatState.inFlightSendCascadeIds,
        )
        val isShowingHistoryLoadPill = floatingPillKind != AndroidChatFloatingPillKind.NONE
        val hasVisibleTimelineContent = displayItems.isNotEmpty()
        // Board 154 hysteresis: fast syncs (<300ms) remain silent when cached messages are already
        // visible; once shown, the pill dwells for at least 500ms so it never flashes in and out.
        var hysteresisFloatingPillKind by remember(activeCascadeId) {
            mutableStateOf(
                if (ChatFloatingPillHysteresisPolicy.shouldDelayShow(
                        hasVisibleContent = hasVisibleTimelineContent,
                        isVerificationMode = coordinator.isVerificationMode,
                    )
                ) {
                    AndroidChatFloatingPillKind.NONE
                } else {
                    floatingPillKind
                },
            )
        }
        var floatingPillShownAtMs by remember(activeCascadeId) { mutableLongStateOf(0L) }
        LaunchedEffect(activeCascadeId, floatingPillKind, hasVisibleTimelineContent, coordinator.isVerificationMode) {
            val useDelay = ChatFloatingPillHysteresisPolicy.shouldDelayShow(
                hasVisibleContent = hasVisibleTimelineContent,
                isVerificationMode = coordinator.isVerificationMode,
            )
            val useMinDwell = ChatFloatingPillHysteresisPolicy.shouldEnforceMinDwell(
                hasVisibleContent = hasVisibleTimelineContent,
                isVerificationMode = coordinator.isVerificationMode,
            )
            if (floatingPillKind != AndroidChatFloatingPillKind.NONE) {
                if (hysteresisFloatingPillKind != AndroidChatFloatingPillKind.NONE) {
                    hysteresisFloatingPillKind = floatingPillKind
                } else {
                    if (useDelay) {
                        delay(ChatFloatingPillHysteresisPolicy.SHOW_DELAY_MS)
                    }
                    floatingPillShownAtMs = if (useDelay) SystemClock.elapsedRealtime() else 0L
                    hysteresisFloatingPillKind = floatingPillKind
                }
            } else if (hysteresisFloatingPillKind != AndroidChatFloatingPillKind.NONE) {
                if (useMinDwell && floatingPillShownAtMs > 0L) {
                    val elapsed = SystemClock.elapsedRealtime() - floatingPillShownAtMs
                    val remaining = ChatFloatingPillHysteresisPolicy.MIN_VISIBLE_MS - elapsed
                    if (remaining > 10L) {
                        delay(remaining)
                    }
                }
                floatingPillShownAtMs = 0L
                hysteresisFloatingPillKind = AndroidChatFloatingPillKind.NONE
            }
        }
        val effectiveFloatingPillKind = ChatFloatingPillHysteresisPolicy.effectivePill(
            targetPill = floatingPillKind,
            hysteresisDisplayedPill = hysteresisFloatingPillKind,
            hasVisibleContent = hasVisibleTimelineContent,
            isVerificationMode = coordinator.isVerificationMode,
        )
        val activeFloatingPillTitle: String? = when (effectiveFloatingPillKind) {
            AndroidChatFloatingPillKind.NONE -> null
            AndroidChatFloatingPillKind.CONNECTING ->
                tr("Connecting to $cleanHostLabel...", "正在连接 $cleanHostLabel...")
            AndroidChatFloatingPillKind.SYNCING_LATEST ->
                tr("Syncing latest messages...", "正在同步最新消息...")
            AndroidChatFloatingPillKind.LOADING_INITIAL_CONVERSATION ->
                if (isFirstOpenSlowHintActive) {
                    tr("Taking longer than usual...", "响应较慢，仍在加载...")
                } else {
                    tr("Loading conversation...", "正在加载对话...")
                }
            AndroidChatFloatingPillKind.AWAITING_HISTORICAL_PREFIX ->
                tr("Loading older messages...", "正在加载历史消息...")
        }
        val activeFloatingPillTag = when (effectiveFloatingPillKind) {
            AndroidChatFloatingPillKind.SYNCING_LATEST -> "chat-syncing-latest-pill"
            else -> "chat-loading-steps"
        }
        var lastFloatingPillTitle by remember(activeCascadeId) { mutableStateOf("") }
        var lastFloatingPillTag by remember(activeCascadeId) { mutableStateOf("chat-loading-steps") }
        if (activeFloatingPillTitle != null) {
            lastFloatingPillTitle = activeFloatingPillTitle
            lastFloatingPillTag = activeFloatingPillTag
        }

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .pullToRefresh(
                    isRefreshing = isPullRefreshing,
                    state = pullRefreshState,
                    enabled = pullToRefreshPolicy.isRefreshControlEnabled,
                    onRefresh = ::triggerPullRefresh,
                )
                .testTag("chat-pull-refresh"),
        ) {
            val chatCanvasHeight = maxHeight
            val isNoInternet = isNoInternetTopLevel
            val isBrandNewEmpty = isBrandNewEmptyTopLevel
            val activeFailedSend = chatState.lastFailedSendByCascadeId[activeCascadeId]
            val timeoutSince = chatState.stepReadTimeoutSinceMs
            val delayedRead by produceState(false, activeCascadeId, timeoutSince) {
                value = false
                if (timeoutSince != null) {
                    delay((10_000L - (System.currentTimeMillis() - timeoutSince)).coerceIn(0L, 10_000L))
                    value = true
                }
            }
            val isOfflineReconnecting = isOfflineReconnectingTopLevel ||
                (delayedRead && timeoutSince != null && displayItems.isNotEmpty() && activeFailedSend == null)

            val chatSlashMatches = remember(
                localDraftText,
                isSlashPopupDismissed,
                isSlashPopupForced,
                resolvedIsCloud,
                isBrandNewEmpty,
                settingsState.customizations,
                settingsState.hasLiveCustomizationsCatalog,
                settingsState.liveSlashCommands,
                connectionState.hasPairedBackend,
                connectionState.isConnected,
            ) {
                if (isSlashPopupDismissed) {
                    emptyList()
                } else if (isSlashPopupForced) {
                    coordinator.filteredSlashCommands(
                        draft = "/",
                        isRemoteAgent = resolvedIsCloud,
                        isNewConversation = isBrandNewEmpty,
                    )
                } else {
                    coordinator.filteredSlashCommands(
                        draft = localDraftText,
                        isRemoteAgent = resolvedIsCloud,
                        isNewConversation = isBrandNewEmpty,
                    )
                }
            }

            // Also stays open, with a loading line, while a typed `/query` waits for skills that are still loading.
            val isChatSlashPopupOpen = chatSlashMatches.isNotEmpty() || (
                !isSlashPopupDismissed &&
                    settingsState.isRefreshingSlashCommands &&
                    coordinator.isAwaitingSlashMatches(
                        draft = localDraftText,
                        hasMatches = false,
                        isRemoteAgent = resolvedIsCloud,
                    )
                )

            val chatMentionContext = remember(localDraftText, isMentionPopupDismissed, isChatSlashPopupOpen) {
                if (isMentionPopupDismissed || isChatSlashPopupOpen) {
                    null
                } else {
                    dev.antigravity.shared.model.MentionContextEngine.activeMentionContext(localDraftText)
                }
            }
            val isChatAutocompleteOpen = isChatSlashPopupOpen || chatMentionContext != null
            LaunchedEffect(isChatAutocompleteOpen) {
                isChatAutocompleteVisible = isChatAutocompleteOpen
                if (!isChatAutocompleteOpen) {
                    chatAutocompleteActionHolder.selectHighlighted = null
                }
            }

            var hadEmptyCanvasBeforeContent by remember(activeCascadeId) {
                mutableStateOf(displayItems.isEmpty())
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .antigravityDismissKeyboardOnTap(enabled = !isChatAutocompleteOpen),
            ) {
            if (activePendingDraft != null && displayItems.isEmpty()) {
                val isAutomationDraft = activePendingDraft.workflowCommand.equals("/automation", ignoreCase = true)
                val hasAnotherOnlineLocalHost = pairedLocalHosts.any { host ->
                    val isCurrent = (activePendingDraft.originInstanceUuid == host.instanceId) ||
                        (activePendingDraft.originInstanceUuid.isNullOrBlank() && host.instanceId == connectionState.activeHost?.instanceId)
                    !isCurrent && connectionState.isLocalHostOnline(host.instanceId, host.hostname)
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = style.spacing.screenHorizontal, vertical = 16.dp),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp)
                            .testTag("chat-pending-draft-card"),
                        shape = RoundedCornerShape(16.dp),
                        color = colors.surfaceCard,
                        border = BorderStroke(
                            1.dp,
                            if (isPendingDraftSendBlocked) colors.statusError.copy(alpha = 0.35f) else colors.cardBorder,
                        ),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = when {
                                        isPendingDraftSendBlocked && isNoInternet -> Icons.Rounded.WifiOff
                                        isPendingDraftSendBlocked -> SolidGlyphs.Laptop
                                        isAutomationDraft -> SolidGlyphs.Sparkle
                                        else -> SolidGlyphs.Sparkle
                                    },
                                    contentDescription = null,
                                    tint = if (isPendingDraftSendBlocked) colors.statusError else colors.accentPeriwinkle,
                                    modifier = Modifier.size(16.dp),
                                )
                                Text(
                                    text = when {
                                        isPendingDraftSendBlocked && isNoInternet ->
                                            tr("No internet connection", "无网络连接")
                                        isPendingDraftSendBlocked ->
                                            tr("$cleanHostLabel is offline", "$cleanHostLabel 已离线")
                                        isAutomationDraft ->
                                            tr("Create Automation with Prompt", "用提示词创建自动化")
                                        else ->
                                            tr("New Conversation", "新建对话")
                                    },
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = colors.inkReading,
                                )
                            }
                            Text(
                                text = when {
                                    isPendingDraftSendBlocked && isNoInternet -> tr(
                                        "Connect to the internet before sending to create this automation.",
                                        "当前无网络连接，无法发送。联网后再试。",
                                    )
                                    isPendingDraftSendBlocked && hasAnotherOnlineLocalHost -> tr(
                                        "$cleanHostLabel is offline and cannot send. Switch to an online device below to continue.",
                                        "$cleanHostLabel 已离线，无法发送。请在下方切换到在线设备后发送。",
                                    )
                                    isPendingDraftSendBlocked -> tr(
                                        "$cleanHostLabel is offline and cannot send. Bring it online, then tap Send.",
                                        "$cleanHostLabel 已离线，无法发送。请等待设备上线后再发送。",
                                    )
                                    isAutomationDraft -> tr(
                                        "Review or edit the prompt below, then tap Send. Antigravity on $cleanHostLabel will guide you through setting up the schedule and instructions.",
                                        "检查或编辑下方提示词后点击发送。$cleanHostLabel 上的 Antigravity 将引导你完成计划与指令配置。",
                                    )
                                    else -> tr(
                                        "Draft ready on $cleanHostLabel. Edit your message below and tap Send to start.",
                                        "草稿已在 $cleanHostLabel 就绪。编辑下方消息并点击发送即可开始。",
                                    )
                                },
                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.5.sp),
                                color = colors.inkSecondary,
                            )
                            if (isPendingDraftSendBlocked) {
                                FilledTonalButton(
                                    onClick = onRetryLoadSteps,
                                    enabled = !connectionState.isRefreshingRelayHosts,
                                    colors = ButtonDefaults.filledTonalButtonColors(
                                        containerColor = colors.accentPeriwinkle.copy(alpha = 0.16f),
                                        contentColor = colors.accentPeriwinkle,
                                    ),
                                    modifier = Modifier.testTag("btn-draft-recheck-host"),
                                ) {
                                    if (connectionState.isRefreshingRelayHosts) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(14.dp),
                                            strokeWidth = 2.dp,
                                            color = colors.accentPeriwinkle,
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                    }
                                    Text(
                                        text = tr("Check Again", "重新检测"),
                                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                    )
                                }
                            }
                        }
                    }
                }
            } else if (displayItems.isEmpty() && activeFailedSend != null && !isShowingHistoryLoadPill) {
                val trimmedReason = activeFailedSend.errorMessage.trim()
                val retrySuffix = if (activeFailedSend.attemptCount > 0) {
                    tr(
                        " (retried ${activeFailedSend.attemptCount}×)",
                        "（已重试 ${activeFailedSend.attemptCount} 次）",
                    )
                } else {
                    ""
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = style.spacing.screenHorizontal, vertical = 16.dp),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp)
                            .testTag("chat-empty-failed-send-card"),
                        shape = RoundedCornerShape(16.dp),
                        color = colors.surfaceErrorCardTint.compositeOver(colors.surfaceCard),
                        border = BorderStroke(1.dp, colors.borderErrorCard),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(20.dp)
                                        .clip(CircleShape)
                                        .background(colors.statusError),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.PriorityHigh,
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier.size(13.dp),
                                    )
                                }
                                Text(
                                    text = tr("Message failed to send$retrySuffix", "消息发送失败$retrySuffix"),
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = colors.inkReading,
                                )
                            }
                            if (activeFailedSend.message.isNotBlank()) {
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(10.dp),
                                    color = colors.surfaceElevated,
                                ) {
                                    Text(
                                        text = activeFailedSend.message,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = colors.inkReading,
                                        maxLines = 4,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(10.dp),
                                    )
                                }
                            }
                            if (trimmedReason.isNotEmpty()) {
                                Text(
                                    text = trimmedReason,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.statusError,
                                )
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Surface(
                                    onClick = {
                                        isAutoScrollPinnedToBottom = true
                                        userSendScrollNonce += 1
                                        scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                            try {
                                                val outcome = coordinator.retryLastFailedMessage(activeCascadeId)
                                                if (outcome?.dispatchedLive == true) {
                                                    onRetryLoadSteps()
                                                }
                                            } catch (e: kotlinx.coroutines.CancellationException) {
                                                throw e
                                            } catch (_: Throwable) {
                                                // Surfaced via chatStore.stepLoadErrorText
                                            }
                                        }
                                    },
                                    shape = CircleShape,
                                    color = colors.statusError,
                                    modifier = Modifier
                                        .defaultMinSize(minHeight = 36.dp)
                                        .testTag("btn-empty-failed-retry"),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Refresh,
                                            contentDescription = null,
                                            tint = Color.White,
                                            modifier = Modifier.size(14.dp),
                                        )
                                        Text(
                                            text = tr("Retry Send", "重试发送"),
                                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                            color = Color.White,
                                        )
                                    }
                                }
                                TextButton(
                                    onClick = {
                                        scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                            try {
                                                val removedDraft = coordinator.dismissFailedSend(activeCascadeId)
                                                if (removedDraft) {
                                                    onBack()
                                                }
                                            } catch (e: kotlinx.coroutines.CancellationException) {
                                                throw e
                                            } catch (_: Throwable) {
                                                // Best-effort cleanup
                                            }
                                        }
                                    },
                                    modifier = Modifier.testTag("btn-empty-failed-dismiss"),
                                ) {
                                    Text(
                                        text = tr("Delete", "删除"),
                                        style = MaterialTheme.typography.labelLarge,
                                        color = colors.inkSecondary,
                                    )
                                }
                            }
                        }
                    }
                }
            } else if (displayItems.isEmpty() && isOfflineReconnecting) {
                // v3 Simple: offline state is surfaced solely as a quiet process-layer live line
                // at the bottom of the stream — no top banner, no Retry button, no duplicate error card.
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = style.spacing.screenHorizontal, vertical = 16.dp),
                    contentAlignment = Alignment.BottomStart,
                ) {
                    OfflineReconnectingLiveLine(
                        hostLabel = offlineReconnectingHostLabel,
                        isNoInternet = isNoInternet,
                        isUncachedEmpty = isUncachedOfflineEmptyTopLevel,
                        pendingOutboxCount = chatState.pendingOutboxCount,
                        animated = !coordinator.isVerificationMode,
                    )
                }
            } else if (displayItems.isEmpty() && !chatState.stepLoadErrorText.isNullOrBlank() && !isShowingHistoryLoadPill) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(20.dp)
                        .testTag("chat-step-load-error-card"),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    AntigravitySurfaceCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 12.dp),
                        contentPadding = PaddingValues(18.dp),
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(colors.statusError),
                                )
                                Text(
                                    text = tr("Could not load trajectory steps", "无法加载会话执行记录"),
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = colors.inkReading,
                                )
                            }
                            Text(
                                text = chatState.stepLoadErrorText.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.inkSecondary,
                            )
                            FilledTonalButton(
                                onClick = {
                                    coordinator.chatStore.clearStepLoadError()
                                    onRetryLoadSteps()
                                },
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = colors.accentPeriwinkle.copy(alpha = 0.16f),
                                    contentColor = colors.accentPeriwinkle,
                                ),
                                modifier = Modifier.testTag("btn-chat-retry-steps"),
                            ) {
                                Text(
                                    text = tr("Retry", "重试"),
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                )
                            }
                        }
                    }
                }
            } else if (!coordinator.isVerificationMode && displayItems.isEmpty()) {
                if (isShowingHistoryLoadPill) {
                    // Single loader policy: AntigravityFloatingLoadingPill already presents
                    // loading/syncing state above the empty canvas.
                    Box(modifier = Modifier.fillMaxSize())
                } else {
                    val knownStepCount = activeSummary?.stepCount ?: 0
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = style.spacing.screenHorizontal, vertical = 16.dp),
                        contentAlignment = Alignment.TopCenter,
                    ) {
                        if ((connectionState.hasPairedBackend || connectionState.isConnected) && !isBrandNewEmpty) {
                            val rawStepCount = chatState.activeSteps.size
                            AntigravitySurfaceCard(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 8.dp)
                                    .testTag("chat-empty-history-card"),
                                contentPadding = PaddingValues(18.dp),
                            ) {
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Text(
                                        text = if (rawStepCount > 0) {
                                            tr("No visible messages in this conversation", "该对话暂无可显示的消息")
                                        } else {
                                            tr("No conversation history loaded", "未加载到对话记录")
                                        },
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = colors.inkReading,
                                    )
                                    Text(
                                        text = if (rawStepCount > 0) {
                                            tr(
                                                "$rawStepCount internal steps were synced from $effectiveHeaderHostLabel. Tap Reload to refresh.",
                                                "已从 $effectiveHeaderHostLabel 同步 $rawStepCount 条内部步骤，可点击重新加载刷新。",
                                            )
                                        } else {
                                            tr(
                                                "$effectiveHeaderHostLabel returned no trajectory steps for this conversation yet. Tap Reload to try again.",
                                                "$effectiveHeaderHostLabel 暂未返回此对话的执行轨迹，可点击重新加载重试。",
                                            )
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.inkSecondary,
                                    )
                                    FilledTonalButton(
                                        onClick = {
                                            coordinator.chatStore.clearStepLoadError()
                                            onRetryLoadSteps()
                                        },
                                        colors = ButtonDefaults.filledTonalButtonColors(
                                            containerColor = colors.accentPeriwinkle.copy(alpha = 0.16f),
                                            contentColor = colors.accentPeriwinkle,
                                        ),
                                        modifier = Modifier.testTag("btn-chat-reload-empty"),
                                    ) {
                                        Text(
                                            text = tr("Reload", "重新加载"),
                                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                        )
                                    }
                                }
                            }
                        } else if (knownStepCount > 0) {
                            AntigravitySurfaceCard(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 12.dp)
                                    .testTag("chat-unhydrated-history-card"),
                                contentPadding = PaddingValues(18.dp),
                            ) {
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Refresh,
                                            contentDescription = null,
                                            tint = colors.accentPeriwinkle,
                                            modifier = Modifier.size(16.dp),
                                        )
                                        Text(
                                            text = tr("Conversation history not loaded", "未加载会话记录"),
                                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                            color = colors.inkReading,
                                        )
                                    }
                                    Text(
                                        text = tr(
                                            "This conversation has $knownStepCount steps on $effectiveHeaderHostLabel. Tap below to sync them.",
                                            "此会话在 $effectiveHeaderHostLabel 上包含 $knownStepCount 个步骤。点击下方重新同步。",
                                        ),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.inkSecondary,
                                    )
                                    FilledTonalButton(
                                        onClick = {
                                            coordinator.chatStore.clearStepLoadError()
                                            onRetryLoadSteps()
                                        },
                                        colors = ButtonDefaults.filledTonalButtonColors(
                                            containerColor = colors.accentPeriwinkle.copy(alpha = 0.16f),
                                            contentColor = colors.accentPeriwinkle,
                                        ),
                                        modifier = Modifier.testTag("chat-btn-load-unhydrated-history"),
                                    ) {
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Refresh,
                                                contentDescription = null,
                                                modifier = Modifier.size(14.dp),
                                            )
                                            Text(
                                                text = tr("Load History", "加载历史记录"),
                                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                            )
                                        }
                                    }
                                }
                            }
                        } else {
                            AntigravitySurfaceCard(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 12.dp)
                                    .testTag("chat-empty-ready-card"),
                                contentPadding = PaddingValues(18.dp),
                            ) {
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Icon(
                                            imageVector = SolidGlyphs.Sparkle,
                                            contentDescription = null,
                                            tint = colors.accentPeriwinkle,
                                            modifier = Modifier.size(16.dp),
                                        )
                                        Text(
                                            text = tr("Conversation Ready", "会话已就绪"),
                                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                            color = colors.inkReading,
                                        )
                                    }
                                    Text(
                                        text = tr(
                                            "Type a message below to start collaborating with Antigravity on $effectiveHeaderHostLabel.",
                                            "在下方输入消息，即可开始与 $effectiveHeaderHostLabel 上的 Antigravity 协作。",
                                        ),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.inkSecondary,
                                    )
                                }
                            }
                        }
                    }
                }
            } else {
                val listState = rememberLazyListState(
                    initialFirstVisibleItemIndex = returnPlace?.listIndex ?: 0,
                    initialFirstVisibleItemScrollOffset = returnPlace?.listOffsetPx ?: 0,
                )
                var isChatListScrollingForMedia by remember(activeCascadeId, listState) { mutableStateOf(false) }
                LaunchedEffect(activeCascadeId, listState) {
                    snapshotFlow { listState.isScrollInProgress }
                        .distinctUntilChanged()
                        .collect { scrolling ->
                            isChatListScrollingForMedia = scrolling
                            chatScrollGate.setScrolling(scrolling)
                        }
                }
                LaunchedEffect(activeCascadeId, listState) {
                    snapshotFlow { listState.canScrollBackward || listState.canScrollForward }
                        .distinctUntilChanged()
                        .collect { scrollable ->
                            isTimelineContentScrollable = scrollable
                        }
                }
                DisposableEffect(activeCascadeId, listState) {
                    onDispose {
                        chatScrollGate.setScrolling(false)
                    }
                }
                var anchoredCascadeId by remember { mutableStateOf<String?>(null) }
                val isContentOccludedBelowComposer by rememberIsLazyListContentOccludedBelow(listState)
                val isUserDragging by listState.interactionSource.collectIsDraggedAsState()
                var programmaticScrollDepth by remember(activeCascadeId, listState) { mutableIntStateOf(0) }
                var scrollToBottomJob by remember(activeCascadeId, listState) { mutableStateOf<Job?>(null) }
                var autoSnapJob by remember(activeCascadeId, listState) { mutableStateOf<Job?>(null) }
                var activeSnapInterruptsScroll by remember(activeCascadeId, listState) { mutableStateOf(false) }
                var lastScrollToBottomTapMs by remember(activeCascadeId, listState) { mutableStateOf(0L) }
                DisposableEffect(activeCascadeId) {
                    onDispose {
                        coordinator.chatStore.flushPendingDraftPersistence()
                    }
                }
                DisposableEffect(activeCascadeId, listState) {
                    onDispose {
                        autoSnapJob?.cancel()
                        autoSnapJob = null
                        activeSnapInterruptsScroll = false
                        scrollToBottomJob?.cancel()
                        scrollToBottomJob = null
                    }
                }
                LaunchedEffect(isUserDragging) {
                    if (isUserDragging) {
                        scrollToBottomJob?.cancel()
                        scrollToBottomJob = null
                        autoSnapJob?.cancel()
                        autoSnapJob = null
                        activeSnapInterruptsScroll = false
                    }
                }
                val lastActiveStep = chatState.activeSteps.lastOrNull()
                val effectiveExpandedIds = chatState.expandedEvidenceGroupIds
                val collapsedLiveIds = chatState.collapsedLiveEvidenceGroupIds
                val trailingDisplayItemId = displayItems.lastOrNull()?.let { last ->
                    if (last is CascadeDisplayItem.Single && last.step.isWaitingForUser) {
                        displayItems.dropLast(1).lastOrNull { !(it is CascadeDisplayItem.Single && it.step.isWaitingForUser) }?.id ?: last.id
                    } else {
                        last.id
                    }
                }
                val isTrailingAutoRailActive = false
                val trailingDockedWaitingForRail = pendingWaitingStep?.takeIf { waiting ->
                    val req = waiting.effectiveRequestedInteraction
                    req != null &&
                        req.kind != RequestedInteraction.MemberKind.ASK_QUESTION &&
                        req.kind != RequestedInteraction.MemberKind.ELICITATION
                }
                val shouldOffloadRowFlatten = !coordinator.isVerificationMode && renderedItems.size > 120
                val flattenWindowKey = remember(
                    projectionVersionKey,
                    boundedWindow.visibleStartIndex,
                    boundedWindow.visibleEndIndexExclusive,
                    trailingDisplayItemId,
                    isTrailingAutoRailActive,
                    trailingDockedWaitingForRail?.id,
                ) {
                    Triple(
                        projectionVersionKey,
                        boundedWindow.visibleStartIndex to boundedWindow.visibleEndIndexExclusive,
                        Triple(trailingDisplayItemId, isTrailingAutoRailActive, trailingDockedWaitingForRail?.id),
                    )
                }
                val syncFlattenedRows = remember(
                    shouldOffloadRowFlatten,
                    flattenWindowKey,
                    effectiveExpandedIds,
                    collapsedLiveIds,
                    chatState.additionalEvidenceStepsByGroup,
                    trailingDisplayItemId,
                ) {
                    if (shouldOffloadRowFlatten) {
                        null
                    } else {
                        val flattened = CascadeTimelineRow.flatten(
                            items = renderedItems,
                            expandedEvidenceGroupIds = effectiveExpandedIds,
                            trailingDisplayItemId = trailingDisplayItemId,
                            additionalEvidenceStepsByGroup = chatState.additionalEvidenceStepsByGroup,
                            initialExpandedStepLimit = CascadeTimelineRow.DEFAULT_INITIAL_EXPANDED_STEP_LIMIT,
                            autoExpandTrailingRunning = isTrailingAutoRailActive,
                            trailingWaitingStep = trailingDockedWaitingForRail,
                            collapsedLiveEvidenceGroupIds = collapsedLiveIds,
                        )
                        lastValidProjectionCache.publish(
                            cascadeId = activeCascadeId,
                            dataVersion = conversationDataVersion,
                            rows = flattened,
                        )
                    }
                }
                val asyncFlattenedState by produceState<Pair<Pair<String, Long>, List<CascadeTimelineRow>>?>(
                    initialValue = null,
                    key1 = shouldOffloadRowFlatten,
                    key2 = flattenWindowKey,
                    key3 = Triple(effectiveExpandedIds, collapsedLiveIds, chatState.additionalEvidenceStepsByGroup),
                ) {
                    if (!shouldOffloadRowFlatten) {
                        value = null
                        return@produceState
                    }
                    val targetCid = activeCascadeId
                    val targetVersion = conversationDataVersion
                    val expandedIds = effectiveExpandedIds
                    val collapsedLiveSnapshot = collapsedLiveIds
                    val revealedIds = chatState.additionalEvidenceStepsByGroup
                    val trailingId = trailingDisplayItemId
                    val autoRail = isTrailingAutoRailActive
                    val waitingForRail = trailingDockedWaitingForRail
                    val itemsSnapshot = renderedItems
                    val computed = withContext(Dispatchers.Default) {
                        CascadeTimelineRow.flatten(
                            items = itemsSnapshot,
                            expandedEvidenceGroupIds = expandedIds,
                            trailingDisplayItemId = trailingId,
                            additionalEvidenceStepsByGroup = revealedIds,
                            initialExpandedStepLimit = CascadeTimelineRow.DEFAULT_INITIAL_EXPANDED_STEP_LIMIT,
                            autoExpandTrailingRunning = autoRail,
                            trailingWaitingStep = waitingForRail,
                            collapsedLiveEvidenceGroupIds = collapsedLiveSnapshot,
                        )
                    }
                    value = (targetCid to targetVersion) to computed
                }
                val rawRenderedRows = syncFlattenedRows ?: run {
                    val matchingAsyncRows = asyncFlattenedState
                        ?.takeIf { (identity, _) ->
                            identity.first == activeCascadeId && identity.second == conversationDataVersion
                        }
                        ?.second
                    lastValidProjectionCache.resolveForPendingAsyncFlatten(
                        cascadeId = activeCascadeId,
                        dataVersion = conversationDataVersion,
                        asyncRowsForCurrentKey = matchingAsyncRows,
                        hasExpectedItems = renderedItems.isNotEmpty(),
                    )
                }
                val renderedRows = remember(rawRenderedRows, isCascadeStreamingForDisplay, coordinator.isVerificationMode, activeCascadeId) {
                    val seenIds = HashSet<String>(rawRenderedRows.size)
                    var dupCount = 0
                    val filtered = ArrayList<CascadeTimelineRow>(rawRenderedRows.size)
                    for (row in rawRenderedRows) {
                        val keep = if (row is CascadeTimelineRow.EvidenceGroupHeader && row.isTrailingItem) {
                            val group = row.group
                            val isRunningGroup = isCascadeStreamingForDisplay ||
                                (coordinator.isVerificationMode && group.isRunningWork) ||
                                trailingDockedWaitingForRail != null
                            val hasPlan = group.stepPlan?.steps?.isNotEmpty() == true
                            !(isRunningGroup && group.steps.isEmpty() && !hasPlan)
                        } else {
                            true
                        }
                        if (!keep) continue
                        if (!seenIds.add(row.id)) {
                            dupCount += 1
                            continue
                        }
                        filtered.add(row)
                    }
                    if (dupCount > 0) {
                        MessageDeliveryDiagnostics.shared.recordAnomaly(
                            kind = MessageDeliveryAnomalyKind.DUPLICATE_UI_NODE,
                            cascadeId = activeCascadeId,
                            detail = "android_lazy_column_$dupCount",
                        )
                    }
                    filtered
                }
                val trailingTurnTerminalOutcome = remember(projectionVersionKey, activeSummary?.status) {
                    val terminal = CascadeStep.latestTurnTerminalStatus(chatState.activeSteps)
                    when {
                        terminal == CortexStepStatus.ERROR || activeSummary?.status == CortexStepStatus.ERROR ->
                            CascadeDisplayItem.EvidenceGroupOutcome.FAILED
                        terminal == CortexStepStatus.CANCELLED || activeSummary?.status == CortexStepStatus.CANCELLED ->
                            CascadeDisplayItem.EvidenceGroupOutcome.STOPPED
                        else -> CascadeDisplayItem.EvidenceGroupOutcome.COMPLETED
                    }
                }
                val inlineSubagentWaitings = remember(
                    pendingSubagentWaitingSteps,
                    pendingWaitingStep?.waitingInteractionKey,
                    coordinator.isVerificationMode,
                ) {
                    if (pendingSubagentWaitingSteps.isEmpty()) {
                        emptyList()
                    } else {
                        val dockedWaitingKey = if (!coordinator.isVerificationMode) {
                            pendingWaitingStep?.waitingInteractionKey
                        } else {
                            null
                        }
                        pendingSubagentWaitingSteps.filter {
                            it.waitingInteractionKey != dockedWaitingKey
                        }
                    }
                }
                val subagentWaitingItemCount = if (pendingSubagentWaitingSteps.isNotEmpty()) {
                    1 + inlineSubagentWaitings.size
                } else {
                    0
                }
                val hasRenderedRows = renderedRows.isNotEmpty()
                val lastRenderedRowId = renderedRows.lastOrNull()?.id
                val isSendingActiveMessage = chatState.hasInFlightSend(activeCascadeId)
                val trailingEvidenceHeaderRendersLiveLine = run {
                    if (renderedRows.any {
                            (it is CascadeTimelineRow.EvidenceStepRow && it.isLiveTail) ||
                                it is CascadeTimelineRow.EvidenceLiveStatusRow ||
                                it is CascadeTimelineRow.EvidenceWaitingRow
                        }
                    ) {
                        return@run true
                    }
                    val lastHeader = renderedRows.lastOrNull { it is CascadeTimelineRow.EvidenceGroupHeader } as? CascadeTimelineRow.EvidenceGroupHeader
                        ?: return@run false
                    val isHeaderRunning = lastHeader.isTrailingItem &&
                        (isCascadeStreamingForDisplay || (coordinator.isVerificationMode && lastHeader.group.isRunningWork))
                    if (!isHeaderRunning) return@run false
                    val group = lastHeader.group
                    val hasFocus = !group.latestFocus.isNullOrBlank()
                    val hasActivePlanTitle = group.stepPlan?.steps
                        ?.any { it.status == StepPlanStatus.IN_PROGRESS && it.title.isNotBlank() } == true
                    group.currentStep != null || hasFocus || hasActivePlanTitle || group.hasActiveWork
                }
                val trailingLiveStatus = CascadeDisplayItem.resolveTrailingLiveStatus(
                    items = displayItems,
                    steps = chatState.activeSteps,
                    isSending = isSendingActiveMessage,
                    isCascadeStreaming = isCascadeStreamingForDisplay,
                    isOfflineReconnecting = isOfflineReconnecting,
                    hasPendingWaitingStep = pendingWaitingStep != null,
                    trailingEvidenceHeaderRendersLiveLine = trailingEvidenceHeaderRendersLiveLine,
                    hasFailedSend = chatState.lastFailedSendByCascadeId.containsKey(activeCascadeId),
                    hasQueuedOutbox = chatState.activeSteps.any { it.isQueuedInOutbox },
                    hasRunningSubagents = activeSummary?.hasRunningSubagents == true,
                    // Background work has a line of its own at the end ("1 task running").
                    isBackgroundWorking = activeSummary?.isBackgroundWorking == true && runningTaskCount == 0,
                )
                val hasTrailingLiveRunningLine = trailingLiveStatus != null
                val hasTrailingQueuedBubbles = activeQueuedMessages.isNotEmpty() || activeUnsentSlots.isNotEmpty()
                val tailFollowSignature = remember(
                    chatState.activeSteps.size,
                    displayItems.size,
                    lastActiveStep?.stepIndex,
                    lastActiveStep?.plannerResponse?.response?.length,
                    lastActiveStep?.plannerResponse?.thinking?.length,
                    lastActiveStep?.userInput?.length,
                    lastActiveStep?.runCommand?.outputPreview?.length,
                    lastActiveStep?.status,
                    renderedItems.lastOrNull()?.id,
                    renderedItems.size,
                    renderedRows.size,
                    lastRenderedRowId,
                    hasRenderedRows,
                    hiddenPrefixCount > 0,
                    subagentWaitingItemCount,
                    isCascadeStreamingForDisplay,
                    isSendingActiveMessage,
                    trailingLiveStatus,
                    hasTrailingLiveRunningLine,
                    activeQueuedMessages.size,
                    activeUnsentSlots.size,
                    isOfflineReconnecting,
                    runningTaskCount > 0,
                ) {
                    var h = chatState.activeSteps.size * 31 + displayItems.size
                    h = h * 31 + (lastActiveStep?.stepIndex ?: -1)
                    h = h * 31 + (lastActiveStep?.plannerResponse?.response?.length ?: 0)
                    h = h * 31 + (lastActiveStep?.plannerResponse?.thinking?.length ?: 0)
                    h = h * 31 + (lastActiveStep?.userInput?.length ?: 0)
                    h = h * 31 + (lastActiveStep?.runCommand?.outputPreview?.length ?: 0)
                    h = h * 31 + (lastActiveStep?.status?.ordinal ?: 0)
                    h = h * 31 + (renderedItems.lastOrNull()?.id?.hashCode() ?: 0)
                    h = h * 31 + renderedItems.size
                    h = h * 31 + renderedRows.size
                    h = h * 31 + (lastRenderedRowId?.hashCode() ?: 0)
                    h = h * 31 + if (hasRenderedRows) 1 else 0
                    h = h * 31 + if (hiddenPrefixCount > 0) 1 else 0
                    h = h * 31 + subagentWaitingItemCount
                    h = h * 31 + if (isCascadeStreamingForDisplay) 1 else 0
                    h = h * 31 + if (isSendingActiveMessage) 1 else 0
                    h = h * 31 + (trailingLiveStatus?.hashCode() ?: 0)
                    h = h * 31 + if (hasTrailingLiveRunningLine) 1 else 0
                    h = h * 31 + activeQueuedMessages.size * 7 + activeUnsentSlots.size
                    h = h * 31 + if (isOfflineReconnecting) 1 else 0
                    h = h * 31 + if (runningTaskCount > 0) 1 else 0
                    h
                }

                val latestScrollCounts = rememberUpdatedState(
                    ChatTimelineScrollCounts(
                        renderedRowCount = renderedRows.size,
                        hiddenPrefixCount = hiddenPrefixCount,
                        hasTopLoadEarlierItem = renderedRows.isNotEmpty(),
                        subagentWaitingItemCount = subagentWaitingItemCount,
                        hasTrailingLiveRunningLine = hasTrailingLiveRunningLine,
                        hasTrailingQueuedBubbles = hasTrailingQueuedBubbles,
                        hasTrailingOfflineLiveLine = isOfflineReconnecting,
                        hasTrailingBackgroundTasks = runningTaskCount > 0,
                    ),
                )
                val latestTrimmedSuffixCount by rememberUpdatedState(boundedWindow.trimmedSuffixCount)
                val latestHiddenPrefixCount by rememberUpdatedState(hiddenPrefixCount)
                val latestDisplayItems by rememberUpdatedState(displayItems)

                suspend fun snapListToBottom(
                    maxPasses: Int = 2,
                    requiredSettledFrames: Int = 1,
                    interruptActiveScroll: Boolean = false,
                ) {
                    val effectiveInterrupt = interruptActiveScroll || activeSnapInterruptsScroll
                    val previousSnap = autoSnapJob
                    if (effectiveInterrupt) {
                        scrollToBottomJob?.cancel()
                        scrollToBottomJob = null
                    }
                    programmaticScrollDepth += 1
                    if (effectiveInterrupt) {
                        activeSnapInterruptsScroll = true
                    }
                    var snapJob: Job? = null
                    try {
                        val launched = scope.launch {
                            previousSnap?.cancelAndJoin()
                            var consecutiveSettledFrames = 0
                            for (pass in 0 until maxPasses) {
                                if (isUserDragging) break
                                if (!effectiveInterrupt && listState.isScrollInProgress) break
                                val counts = latestScrollCounts.value
                                if (counts.renderedRowCount <= 0) return@launch
                                val expectedLastIdx = counts.expectedLastIndex
                                val layoutLastIdx = (listState.layoutInfo.totalItemsCount - 1).coerceAtLeast(0)
                                val targetIdx = maxOf(expectedLastIdx, layoutLastIdx)
                                listState.scrollToItem(targetIdx)
                                val remainingPx = AntigravityScrollOcclusionMetrics.lazyListDistanceFromBottomPx(
                                    listState.layoutInfo,
                                )
                                if (remainingPx in 1 until Int.MAX_VALUE) {
                                    listState.scrollBy(remainingPx.toFloat())
                                }
                                if (pass + 1 < maxPasses) {
                                    withFrameNanos { }
                                    val updatedExpectedLastIdx = latestScrollCounts.value.expectedLastIndex
                                    val settledRemainingPx = AntigravityScrollOcclusionMetrics.lazyListDistanceFromBottomPx(
                                        listState.layoutInfo,
                                    )
                                    val viewportMeasured = listState.layoutInfo.viewportEndOffset > 0
                                    val hasTargetItem = listState.layoutInfo.totalItemsCount > updatedExpectedLastIdx
                                    if (viewportMeasured && hasTargetItem && settledRemainingPx <= 1) {
                                        consecutiveSettledFrames += 1
                                        if (consecutiveSettledFrames >= requiredSettledFrames) {
                                            break
                                        }
                                    } else {
                                        consecutiveSettledFrames = 0
                                    }
                                }
                            }
                        }
                        snapJob = launched
                        autoSnapJob = launched
                        launched.join()
                    } finally {
                        if (snapJob != null && autoSnapJob === snapJob) {
                            snapJob.cancel()
                            autoSnapJob = null
                            activeSnapInterruptsScroll = false
                        }
                        programmaticScrollDepth = (programmaticScrollDepth - 1).coerceAtLeast(0)
                        viewportScrollTracker.markLayoutCompensationApplied()
                    }
                }

                LaunchedEffect(activeCascadeId, listState) {
                    snapshotFlow {
                        // Until the list is back at the reader's place it says nothing about what they want.
                        if (isReturningToPlace) {
                            null
                        } else {
                            Triple(
                                isContentOccludedBelowComposer,
                                listState.isScrollInProgress,
                                isUserDragging,
                            )
                        }
                    }
                        .filterNotNull()
                        .distinctUntilChanged()
                        .collect { (occluded, scrolling, dragging) ->
                            val decision = resolveNextAutoScrollPinnedState(
                                currentlyPinnedToBottom = isAutoScrollPinnedToBottom,
                                isContentOccludedBelowComposer = occluded,
                                trimmedSuffixCount = latestTrimmedSuffixCount,
                                isScrolling = scrolling,
                                isUserDragging = dragging,
                                isProgrammaticScroll = programmaticScrollDepth > 0,
                                isLoadingEarlierServerHistory = isLoadingEarlierServerHistory,
                                isExplicitRemoteRevealPending = isExplicitRemoteRevealPending,
                                isPreparingLocalBatch = isPreparingLocalBatch,
                                scrollDirection = latestQuantizedSignal?.direction ?: ChatScrollDirection.IDLE,
                            )
                            if (decision.shouldExpandTrimmedSuffix) {
                                boundedWindowFirstVisibleDisplayIndex =
                                    (latestDisplayItems.lastIndex - latestHiddenPrefixCount).coerceAtLeast(0)
                            }
                            isAutoScrollPinnedToBottom = decision.isPinnedToBottom
                        }
                }

                LaunchedEffect(activeCascadeId, userSendScrollNonce) {
                    if (userSendScrollNonce <= 0) return@LaunchedEffect
                    isAutoScrollPinnedToBottom = true
                    boundedWindowFirstVisibleDisplayIndex = 0
                    snapListToBottom(maxPasses = 4, interruptActiveScroll = true)
                    if (!isUserDragging) {
                        isAutoScrollPinnedToBottom = true
                    }
                    anchoredCascadeId = activeCascadeId
                }

                LaunchedEffect(activeCascadeId, listState) {
                    var previousViewportHeight = 0
                    snapshotFlow { listState.layoutInfo.viewportSize.height }
                        .distinctUntilChanged()
                        .collect { currentHeight ->
                            val shrank = previousViewportHeight > 0 && currentHeight in 1 until previousViewportHeight
                            previousViewportHeight = currentHeight
                            if (shrank &&
                                !coordinator.isVerificationMode &&
                                isAutoScrollPinnedToBottom &&
                                !isUserDragging &&
                                !isPreparingLocalBatch &&
                                latestScrollCounts.value.renderedRowCount > 0
                            ) {
                                snapListToBottom(maxPasses = 3)
                            }
                        }
                }

                val renderedRowIds = remember(renderedRows) { renderedRows.map { it.id } }
                val latestRows = rememberUpdatedState(renderedRows)
                val latestBodyCompleteness = rememberUpdatedState(bodyCompleteness)
                val openVisibilityTracker = remember(activeCascadeId) {
                    ChatOpenVisibilityTracker(
                        cascadeId = activeCascadeId,
                        openedAtMonotonicMs = SystemClock.elapsedRealtime(),
                    )
                }
                DisposableEffect(activeCascadeId, openVisibilityTracker) {
                    onDispose {
                        val leaveStages = openVisibilityTracker.recordLeave()
                        for (stage in leaveStages) {
                            coordinator.recordChatOpenStage(activeCascadeId, stage)
                        }
                    }
                }
                LaunchedEffect(activeCascadeId, listState, chatState.activeSteps.isNotEmpty()) {
                    if (coordinator.isVerificationMode) return@LaunchedEffect
                    val steps = chatState.activeSteps
                    val hasWebPreview = withContext(Dispatchers.Default) {
                        steps.any { it.plannerResponse?.response?.contains("<agent-embed") == true }
                    }
                    if (!hasWebPreview) return@LaunchedEffect
                    do {
                        delay(400L)
                    } while (listState.isScrollInProgress)
                    AndroidInlineWebViewPool.prewarm(chatContext)
                }
                LaunchedEffect(activeCascadeId, listState, openVisibilityTracker) {
                    if (openVisibilityTracker.isFullyObserved) return@LaunchedEffect
                    snapshotFlow {
                        val visibleKeys = listState.layoutInfo.visibleItemsInfo
                            .mapNotNullTo(HashSet()) { it.key as? String }
                        Triple(visibleKeys, latestRows.value, latestBodyCompleteness.value)
                    }.first { (visibleKeys, rows, completeness) ->
                        val stages = openVisibilityTracker.observeFrame(
                            nowMonotonicMs = SystemClock.elapsedRealtime(),
                            visibleRowKeys = visibleKeys,
                            renderedRows = rows,
                            completeness = completeness,
                        )
                        for (stage in stages) {
                            coordinator.recordChatOpenStage(activeCascadeId, stage)
                        }
                        openVisibilityTracker.isFullyObserved
                    }
                }
                LaunchedEffect(activeCascadeId, listState) {
                    snapshotFlow {
                        val rows = latestRows.value
                        listState.layoutInfo.visibleItemsInfo.any { visible ->
                            rows.any {
                                it.id == visible.key &&
                                    it is CascadeTimelineRow.SingleStep &&
                                    it.step.hasReadableConversationText
                            }
                        }
                    }.first { it }
                    coordinator.recordChatOpenStage(activeCascadeId, "readable")
                }
                val renderedRowIdSet = remember(renderedRowIds) { renderedRowIds.toHashSet() }
                val latestRenderedRowIds by rememberUpdatedState(renderedRowIds)
                val latestRenderedRowIdSet by rememberUpdatedState(renderedRowIdSet)
                val latestAllItemIds by rememberUpdatedState(allItemIds)
                val latestExpandedEvidenceIds by rememberUpdatedState(effectiveExpandedIds)
                val latestExtraStepsByGroup by rememberUpdatedState(chatState.additionalEvidenceStepsByGroup)
                val latestTrailingDisplayItemId by rememberUpdatedState(trailingDisplayItemId)
                val latestIsVerificationMode by rememberUpdatedState(coordinator.isVerificationMode)
                val latestRenderedItemCount by rememberUpdatedState(renderedItems.size)

                // Separate prepare vs commit for pure-local history expansion.
                // Coalesces concurrent requests, runs non-trivial batch preparation off-main,
                // captures a commit-time real content anchor (never request-start or sentinel),
                // and lets Compose's stable-key tracking preserve active fling inertia.
                var localPrepJob by remember(activeCascadeId) { mutableStateOf<Job?>(null) }
                var inFlightPrepTargetHidden by remember(activeCascadeId) { mutableStateOf<Int?>(null) }

                fun triggerLocalHistoryExpansion(
                    triggerTopDistanceDp: Float,
                    isManualTap: Boolean,
                ) {
                    if (isPullRefreshing) return
                    val currentHidden = latestHiddenPrefixCount
                    if (currentHidden <= 0) return
                    val itemIdsSnapshot = latestAllItemIds
                    val (targetHidden, targetAnchorId) = expandOlderChatTailWindow(
                        itemIds = itemIdsSnapshot,
                        currentHiddenPrefixCount = currentHidden,
                        pageSize = CHAT_TAIL_WINDOW_DEFAULT_PAGE_SIZE,
                    )
                    if (targetHidden >= currentHidden) return
                    if (isPreparingLocalBatch || inFlightPrepTargetHidden == targetHidden) return
                    val prepCascadeId = activeCascadeId
                    val prepStartNs = SystemClock.elapsedRealtimeNanos()
                    val displaySnapshot = latestDisplayItems
                    val expandedSnapshot = latestExpandedEvidenceIds
                    val revealedSnapshot = latestExtraStepsByGroup
                    val trailingIdSnapshot = latestTrailingDisplayItemId
                    isPreparingLocalBatch = true
                    inFlightPrepTargetHidden = targetHidden
                    hasExploredHistoryInSession = true
                    val localExpandStartMs = SystemClock.elapsedRealtime()
                    localExpandStartedAtMs = localExpandStartMs
                    isLocalExpandDelayElapsed = false
                    localExpandDelayTracker.begin(localExpandStartMs)
                    localExpandDelayTimerJob?.cancel()
                    localExpandDelayTimerJob = scope.launch {
                        delay(AndroidChatHistoryPagingConstants.LOCAL_EXPAND_LOADING_DELAY_MS + 1L)
                        if (isPreparingLocalBatch && localExpandStartedAtMs == localExpandStartMs) {
                            isLocalExpandDelayElapsed = true
                            localExpandDelayTracker.poll(
                                nowMonotonicMs = SystemClock.elapsedRealtime(),
                                isAtTopBoundary = !isAutoScrollPinnedToBottom &&
                                    !isPullRefreshing &&
                                    (latestQuantizedSignal?.isAtTopBoundary == true),
                            )
                        }
                    }
                    localPrepJob = scope.launch {
                        try {
                            val batchSize = currentHidden - targetHidden
                            if (batchSize > 12 && currentHidden <= displaySnapshot.size) {
                                val sliceToPrepare = displaySnapshot.subList(targetHidden, currentHidden)
                                withContext(Dispatchers.Default) {
                                    CascadeTimelineRow.flatten(
                                        items = sliceToPrepare,
                                        expandedEvidenceGroupIds = expandedSnapshot,
                                        trailingDisplayItemId = trailingIdSnapshot,
                                        additionalEvidenceStepsByGroup = revealedSnapshot,
                                        initialExpandedStepLimit = CascadeTimelineRow.DEFAULT_INITIAL_EXPANDED_STEP_LIMIT,
                                    )
                                }
                            }
                            if (prepCascadeId != activeCascadeId || isPullRefreshing) return@launch
                            val liveHidden = latestHiddenPrefixCount
                            if (liveHidden <= targetHidden) return@launch
                            val commitVisibleInfos = Snapshot.withoutReadObservation {
                                listState.layoutInfo.visibleItemsInfo.map { info ->
                                    ChatVisibleItemSnapshot(
                                        index = info.index,
                                        key = info.key as? String,
                                        offsetPx = info.offset,
                                        sizePx = info.size,
                                    )
                                }
                            }
                            val commitAnchor = captureCommitTimeAnchor(
                                visibleItems = commitVisibleInfos,
                                renderedRowIdSet = latestRenderedRowIdSet,
                                monotonicNowMs = SystemClock.elapsedRealtime(),
                            )
                            pendingCommitAnchor = commitAnchor
                            pendingCommitTriggerTopDistanceDp = triggerTopDistanceDp
                            pendingCommitPrepLatencyMs = (SystemClock.elapsedRealtimeNanos() - prepStartNs) / 1_000_000.0
                            isAutoScrollPinnedToBottom = false
                            anchoredTopItemId = targetAnchorId
                            anchoredHiddenPrefixCount = targetHidden
                            lastTotalDisplayItemCount = latestDisplayItems.size
                            remoteRelayTracker.onUserConsumedCachedPrefix()
                            if (isManualTap) {
                                pagingInstrumentation.recordRemotePrefetchHit()
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } finally {
                            localExpandDelayTimerJob?.cancel()
                            localExpandDelayTimerJob = null
                            localExpandDelayTracker.complete()
                            localExpandStartedAtMs = null
                            isLocalExpandDelayElapsed = false
                            isPreparingLocalBatch = false
                            inFlightPrepTargetHidden = null
                        }
                    }
                }

                DisposableEffect(activeCascadeId) {
                    onDispose {
                        localPrepJob?.cancel()
                        localPrepJob = null
                        localExpandDelayTimerJob?.cancel()
                        localExpandDelayTimerJob = null
                        localExpandDelayTracker.complete()
                    }
                }

                // Unified post-commit anchor verification for both local expansion and explicit remote reveal.
                // Never calls scrollToItem when Compose's stable-key tracking already held the anchor
                // within tolerance, preserving fling inertia; falls back to nearest surviving visible
                // content row if anchor disappeared (NEVER snapping to bottom).
                val previousRenderedRowIdsBox = remember(activeCascadeId) { arrayOf<List<String>>(emptyList()) }
                val externalTopPrependAnchor = remember(activeCascadeId, renderedRowIds) {
                    val previousIds = previousRenderedRowIdsBox[0]
                    previousRenderedRowIdsBox[0] = renderedRowIds
                    if (previousIds.isEmpty() ||
                        isAutoScrollPinnedToBottom ||
                        coordinator.isVerificationMode ||
                        pendingCommitAnchor != null
                    ) {
                        null
                    } else {
                        val visibleInfos = Snapshot.withoutReadObservation {
                            listState.layoutInfo.visibleItemsInfo.map { info ->
                                ChatVisibleItemSnapshot(
                                    index = info.index,
                                    key = info.key as? String,
                                    offsetPx = info.offset,
                                    sizePx = info.size,
                                )
                            }
                        }
                        val previousIdSet = previousIds.toHashSet()
                        val visibleOrderedContentIds = visibleInfos.mapNotNull { info ->
                            info.key?.takeIf { it in previousIdSet }
                        }
                        val anchorId = resolveChatTopPrependAnchorId(
                            previousContentIds = previousIds,
                            newContentIds = renderedRowIds,
                            visibleOrderedContentIds = visibleOrderedContentIds,
                            isAutoScrollPinnedToBottom = isAutoScrollPinnedToBottom,
                        )
                        if (anchorId != null) {
                            captureCommitTimeAnchor(
                                visibleItems = visibleInfos,
                                renderedRowIdSet = previousIdSet,
                                monotonicNowMs = SystemClock.elapsedRealtime(),
                            )
                        } else {
                            null
                        }
                    }
                }

                LaunchedEffect(activeCascadeId, renderedRowIds, pendingCommitAnchor, externalTopPrependAnchor) {
                    val commitAnchor = pendingCommitAnchor ?: externalTopPrependAnchor ?: return@LaunchedEffect
                    val wasLocalCommit = pendingCommitAnchor != null
                    val triggerDistDp = pendingCommitTriggerTopDistanceDp
                    val prepMs = pendingCommitPrepLatencyMs
                    pendingCommitAnchor = null
                    if (isExplicitRemoteRevealPending) {
                        isExplicitRemoteRevealPending = false
                        remoteRelayTracker.clearExplicitRevealLatch()
                    }
                    // Wait one frame for LazyColumn's stable-key layout pass to complete before measuring drift.
                    withFrameNanos { }
                    if (isAutoScrollPinnedToBottom) return@LaunchedEffect
                    val postVisibleInfos = listState.layoutInfo.visibleItemsInfo.map { info ->
                        ChatVisibleItemSnapshot(
                            index = info.index,
                            key = info.key as? String,
                            offsetPx = info.offset,
                            sizePx = info.size,
                        )
                    }
                    val topChromeCount = if (latestRenderedRowIds.isNotEmpty()) 1 else 0
                    val plan = evaluatePostCommitAnchorCorrection(
                        anchor = commitAnchor,
                        postCommitVisibleItems = postVisibleInfos,
                        newRenderedRowIds = latestRenderedRowIds,
                        topChromeCount = topChromeCount,
                    )
                    when (plan) {
                        is ChatAnchorCorrectionPlan.NoCorrectionNeeded -> {
                            if (wasLocalCommit) {
                                pagingInstrumentation.recordLocalExpansion(
                                    triggerTopDistanceDp = triggerDistDp,
                                    prepLatencyMs = prepMs,
                                    preservedFlingWithoutScrollToItem = true,
                                    measuredAnchorDriftPx = plan.measuredDriftPx,
                                )
                            }
                        }
                        is ChatAnchorCorrectionPlan.AdjustToItem -> {
                            programmaticScrollDepth += 1
                            viewportScrollTracker.markLayoutCompensationApplied()
                            try {
                                listState.scrollToItem(
                                    index = plan.targetListIndex,
                                    scrollOffset = plan.scrollOffsetPx,
                                )
                                if (plan.scrollByPx != 0f) {
                                    listState.scrollBy(plan.scrollByPx)
                                }
                            } finally {
                                programmaticScrollDepth = (programmaticScrollDepth - 1).coerceAtLeast(0)
                                viewportScrollTracker.markLayoutCompensationApplied()
                            }
                            if (wasLocalCommit) {
                                pagingInstrumentation.recordLocalExpansion(
                                    triggerTopDistanceDp = triggerDistDp,
                                    prepLatencyMs = prepMs,
                                    preservedFlingWithoutScrollToItem = false,
                                    measuredAnchorDriftPx = plan.measuredDriftPx,
                                )
                            }
                        }
                    }
                }

                var unreadTailMessageCount by remember(activeCascadeId) { mutableIntStateOf(returnPlace?.unreadCount ?: 0) }
                val previousUnreadTrackingStepsBox = remember(activeCascadeId) {
                    arrayOf<List<CascadeStep>>(returnPlace?.seenSteps ?: chatState.activeSteps)
                }
                DisposableEffect(readingPlaceKeeper, activeCascadeId, listState) {
                    val detach = readingPlaceKeeper?.attach {
                        val anchor = if (isAutoScrollPinnedToBottom) {
                            null
                        } else {
                            captureCommitTimeAnchor(
                                visibleItems = listState.visibleItemSnapshots(),
                                renderedRowIdSet = latestRenderedRowIdSet,
                                monotonicNowMs = SystemClock.elapsedRealtime(),
                            )
                        }
                        anchor?.let {
                            ChatReadingPlace(
                                cascadeId = activeCascadeId,
                                anchor = it,
                                listIndex = listState.firstVisibleItemIndex,
                                listOffsetPx = listState.firstVisibleItemScrollOffset,
                                topItemId = anchoredTopItemId,
                                hiddenPrefixCount = anchoredHiddenPrefixCount,
                                totalItemCount = lastTotalDisplayItemCount,
                                windowDisplayIndex = boundedWindowFirstVisibleDisplayIndex,
                                seenSteps = previousUnreadTrackingStepsBox[0],
                                unreadCount = unreadTailMessageCount,
                                turnFoldSession = turnFoldSession,
                                terminalExpansion = terminalExpansionOverrides,
                            )
                        }
                    }
                    onDispose { detach?.invoke() }
                }
                LaunchedEffect(activeCascadeId, chatState.activeSteps, isAutoScrollPinnedToBottom) {
                    if (isAutoScrollPinnedToBottom) {
                        if (unreadTailMessageCount != 0) {
                            unreadTailMessageCount = 0
                        }
                    } else {
                        val delta = ChatUnreadTailCounter.computeUnreadTailDelta(
                            previousSteps = previousUnreadTrackingStepsBox[0],
                            newSteps = chatState.activeSteps,
                            isPinnedToBottom = false,
                            isSameCascade = true,
                        )
                        if (delta > 0) {
                            unreadTailMessageCount = (unreadTailMessageCount + delta).coerceAtMost(99)
                        }
                    }
                    previousUnreadTrackingStepsBox[0] = chatState.activeSteps
                }

                val coldRevealAlpha = remember(activeCascadeId) {
                    Animatable(if (coordinator.isVerificationMode || style.reducedMotion || !hadEmptyCanvasBeforeContent) 1f else 0f)
                }
                val coldRevealOffsetPx = remember(activeCascadeId) {
                    Animatable(if (coordinator.isVerificationMode || style.reducedMotion || !hadEmptyCanvasBeforeContent) 0f else 18f)
                }
                LaunchedEffect(activeCascadeId, renderedRows.isNotEmpty(), coordinator.isVerificationMode, style.reducedMotion) {
                    if (renderedRows.isNotEmpty()) {
                        hadEmptyCanvasBeforeContent = false
                        if (coldRevealAlpha.value < 1f) {
                            if (coordinator.isVerificationMode || style.reducedMotion) {
                                coldRevealAlpha.snapTo(1f)
                                coldRevealOffsetPx.snapTo(0f)
                            } else {
                                withFrameNanos { }
                                launch {
                                    coldRevealAlpha.animateTo(
                                        targetValue = 1f,
                                        animationSpec = tween(durationMillis = 160, easing = AntigravityMotion.EaseOutEasing),
                                    )
                                }
                                launch {
                                    coldRevealOffsetPx.animateTo(
                                        targetValue = 0f,
                                        animationSpec = tween(durationMillis = 180, easing = AntigravityMotion.EaseOutEasing),
                                    )
                                }
                            }
                        }
                    }
                }

                LaunchedEffect(activeCascadeId, tailFollowSignature) {
                    val didBackfillHistoryPrepend = tailWindow.didBackfillHistoryPrepend
                    val previousDisplayItemCount = lastTotalDisplayItemCount
                    val newlyAddedDisplayItemCount = (displayItems.size - previousDisplayItemCount).coerceAtLeast(0)
                    anchoredTopItemId = tailWindow.nextAnchoredTopItemId
                    anchoredHiddenPrefixCount = tailWindow.nextAnchoredHiddenPrefixCount
                    lastTotalDisplayItemCount = displayItems.size

                    if (isReturningToPlace && returnPlace != null && renderedRows.isNotEmpty()) {
                        programmaticScrollDepth += 1
                        try {
                            // Rows can have come or gone while the other screen was open, so go by the row and not by its number.
                            listState.returnTo(returnPlace.anchor, renderedRowIds)
                        } finally {
                            programmaticScrollDepth = (programmaticScrollDepth - 1).coerceAtLeast(0)
                            viewportScrollTracker.markLayoutCompensationApplied()
                        }
                        isReturningToPlace = false
                    }

                    if (!coordinator.isVerificationMode && renderedRows.isNotEmpty()) {
                        val isInitialAnchor = anchoredCascadeId != activeCascadeId
                        if (shouldSnapListToBottomOnTailFollow(
                                isVerificationMode = coordinator.isVerificationMode,
                                hasRenderedRows = renderedRows.isNotEmpty(),
                                isInitialAnchor = isInitialAnchor,
                                didBackfillHistoryPrepend = didBackfillHistoryPrepend,
                                isAutoScrollPinnedToBottom = isAutoScrollPinnedToBottom,
                                isPreparingLocalBatch = isPreparingLocalBatch,
                                isLoadingEarlierServerHistory = isLoadingEarlierServerHistory,
                                isExplicitRemoteRevealPending = isExplicitRemoteRevealPending,
                            )
                        ) {
                            val shouldGlideSmoothly = !isInitialAnchor &&
                                !didBackfillHistoryPrepend &&
                                hasSettledInitialScroll &&
                                !isCascadeStreaming &&
                                !style.reducedMotion &&
                                !isPullRefreshing &&
                                newlyAddedDisplayItemCount in 1..ChatTimelineTransitionMode.MAX_INDIVIDUAL_TAIL_ANIMATED_ITEMS
                            if (shouldGlideSmoothly) {
                                programmaticScrollDepth += 1
                                try {
                                    withFrameNanos { }
                                    listState.animateScrollToBottom()
                                } finally {
                                    programmaticScrollDepth = (programmaticScrollDepth - 1).coerceAtLeast(0)
                                    viewportScrollTracker.markLayoutCompensationApplied()
                                }
                            } else {
                                snapListToBottom(
                                    maxPasses = if (didBackfillHistoryPrepend) 4 else 3,
                                    requiredSettledFrames = 1,
                                )
                            }
                            if (!isAwaitingHistoricalPrefix) {
                                anchoredCascadeId = activeCascadeId
                            }
                        } else if (isInitialAnchor && !isAutoScrollPinnedToBottom) {
                            // User already unpinned to read history before initial sync finished:
                            // mark anchored so subsequent replies/approvals never snap them to bottom.
                            anchoredCascadeId = activeCascadeId
                        }
                        if (!hasSettledInitialScroll && !chatState.isLoadingSteps && (!isAwaitingHistoricalPrefix || renderedItems.isNotEmpty())) {
                            hasSettledInitialScroll = true
                        }
                    }
                }

                val opensAtInlineDemoApproval = shouldOpenDemoChatAtInlineApproval(
                    isVerificationMode = coordinator.isVerificationMode,
                    hasPendingApproval = pendingWaitingStep != null,
                    hasRenderedRows = renderedRows.isNotEmpty(),
                )
                LaunchedEffect(activeCascadeId, opensAtInlineDemoApproval) {
                    if (opensAtInlineDemoApproval && returnPlace == null) snapListToBottom(maxPasses = 4, requiredSettledFrames = 2)
                }

                // Manual sentinel tap triggers explicit local expansion via the same prepare/commit path.
                LaunchedEffect(activeCascadeId, olderMessagesLoadNonce) {
                    if (olderMessagesLoadNonce <= 0 || isPullRefreshing) return@LaunchedEffect
                    val signal = latestQuantizedSignal
                    triggerLocalHistoryExpansion(
                        triggerTopDistanceDp = signal?.distanceToLocalTopDp ?: 0f,
                        isManualTap = true,
                    )
                }

                // Unified quantized viewport signal collector driving BOTH:
                // 1) Pure-local continuous scroll expansion (no !isScrollInProgress / index==0 / isLoadingSteps block)
                // 2) Gap-aware remote prefetch (allowed while hiddenPrefixCount > 0) & fast reversal cancellation
                // 3) Bounded render-window cursor tracking
                LaunchedEffect(activeCascadeId, listState) {
                    snapshotFlow {
                        val layout = listState.layoutInfo
                        ChatViewportSnapshot(
                            viewportHeightPx = layout.viewportSize.height,
                            density = chatDensity,
                            totalItemsCount = layout.totalItemsCount,
                            firstVisibleItemIndex = listState.firstVisibleItemIndex,
                            firstVisibleItemScrollOffsetPx = listState.firstVisibleItemScrollOffset,
                            visibleItems = layout.visibleItemsInfo.map { info ->
                                ChatVisibleItemSnapshot(
                                    index = info.index,
                                    key = info.key as? String,
                                    offsetPx = info.offset,
                                    sizePx = info.size,
                                )
                            },
                            isScrollInProgress = listState.isScrollInProgress,
                            isUserDragging = isUserDragging,
                            isProgrammaticScroll = programmaticScrollDepth > 0,
                            isPullRefreshing = isPullRefreshing,
                            isOverscrollBouncing = false,
                            isPinnedToBottom = isAutoScrollPinnedToBottom,
                            hasSettledInitialScroll = hasSettledInitialScroll,
                            monotonicNowMs = SystemClock.elapsedRealtime(),
                        )
                    }.collect { rawSnapshot ->
                        if (latestIsVerificationMode) return@collect
                        val topChromeCount = if (latestRenderedRowIds.isNotEmpty()) 1 else 0
                        val (signal, quantizedChanged) = viewportScrollTracker.sample(
                            snapshot = rawSnapshot,
                            renderedRowIdSet = latestRenderedRowIdSet,
                            topChromeCount = topChromeCount,
                        )
                        if (!quantizedChanged) return@collect
                        latestQuantizedSignal = signal
                        if (!isAutoScrollPinnedToBottom && signal.direction == ChatScrollDirection.UPWARD_TOWARD_OLDER) {
                            hasExploredHistoryInSession = true
                        }
                        // Update bounded render window cursor only on quantized band transitions.
                        if (!isAutoScrollPinnedToBottom && latestRenderedItemCount > 0) {
                            val approxDisplayIdx = signal.firstVisibleContentRowIndex
                                .coerceIn(0, (latestRenderedItemCount - 1).coerceAtLeast(0))
                            if (kotlin.math.abs(approxDisplayIdx - boundedWindowFirstVisibleDisplayIndex) >= 16) {
                                boundedWindowFirstVisibleDisplayIndex = approxDisplayIdx
                            }
                        }

                        // Phase 1: Pure-local continuous expansion (never blocked by isLoadingSteps or fling!)
                        val localDecision = evaluateLocalHistoryExpansion(
                            signal = signal,
                            hiddenPrefixCount = latestHiddenPrefixCount,
                            hasSettledInitialScroll = hasSettledInitialScroll,
                            isAutoScrollPinnedToBottom = isAutoScrollPinnedToBottom,
                            isProgrammaticScroll = programmaticScrollDepth > 0,
                            isPullRefreshing = isPullRefreshing,
                            isPreparingLocalBatch = isPreparingLocalBatch,
                            isExplicitManualRequest = false,
                            wasInTriggerZone = wasInLocalTriggerZone,
                        )
                        wasInLocalTriggerZone = localDecision.nextInTriggerZone
                        var cacheRevealTriggeredExplicitFollowUp = false
                        if (localDecision.shouldExpand) {
                            triggerLocalHistoryExpansion(
                                triggerTopDistanceDp = signal.distanceToLocalTopDp,
                                isManualTap = false,
                            )
                        } else if (latestHiddenPrefixCount == 0 &&
                            hasSettledInitialScroll &&
                            !isAutoScrollPinnedToBottom &&
                            !isPullRefreshing &&
                            programmaticScrollDepth == 0 &&
                            signal.direction == ChatScrollDirection.UPWARD_TOWARD_OLDER &&
                            signal.distanceToLocalTopDp <= localDecision.enterThresholdDp
                        ) {
                            // 0-RTT reveal of speculatively prefetched KMP range-cache steps before
                            // the user ever hits the top edge.
                            val gapStep = latestContiguousLocalPrefix.nextRemoteGapEndExclusive
                            if (gapStep > 0 && coordinator.cachedContiguousFloorBefore(activeCascadeId, gapStep) < gapStep) {
                                isExplicitRemoteRevealPending = true
                                coordinator.revealCachedEarlierHistoryPage(
                                    cascadeId = activeCascadeId,
                                    beforeStepIndex = gapStep,
                                    pageSize = (gapStep - coordinator.cachedContiguousFloorBefore(activeCascadeId, gapStep))
                                        .coerceIn(1, ChatHistoryPagingConstants.PROCESS_SPAN_SEARCH_BUDGET_STEPS),
                                    knownStepCount = latestActiveSummary?.stepCount ?: 0,
                                )
                                remoteRelayTracker.onUserConsumedCachedPrefix()
                                pagingInstrumentation.recordRemotePrefetchHit()
                                // If the revealed cached slice contained ONLY collapsed process/tool steps,
                                // immediately bridge into explicit bounded follow-up paging instead of
                                // stopping with zero readable messages until a second user pull.
                                val revealedSteps = coordinator.chatState.value.stepsByCascadeId[activeCascadeId].orEmpty()
                                val nextProcessStart = ChatViewportHistory.processOnlyPrefix(
                                    steps = revealedSteps,
                                    before = gapStep,
                                    remaining = ChatHistoryPagingConstants.PROCESS_SPAN_SEARCH_BUDGET_STEPS,
                                )
                                if (nextProcessStart != null && nextProcessStart > 0) {
                                    val remainingAfterCache = (
                                        ChatHistoryPagingConstants.PROCESS_SPAN_SEARCH_BUDGET_STEPS -
                                            (gapStep - nextProcessStart)
                                        ).coerceAtLeast(1)
                                    cacheRevealTriggeredExplicitFollowUp = true
                                    requestRemoteHistoryPaging(
                                        triggerSource = ChatHistoryPagingTriggerSource.EXPLICIT_TOP_OR_RETRY,
                                        signalOverride = signal,
                                        isProgrammaticScroll = false,
                                        beforeStepIndexOverride = nextProcessStart,
                                        initialRemainingSearchSteps = remainingAfterCache,
                                    )
                                }
                            }
                        }

                        if (signal.distanceToLocalTopDp > 5_000f && programmaticScrollDepth == 0 &&
                            hasSettledInitialScroll && signal.direction == ChatScrollDirection.DOWNWARD_TOWARD_NEWER &&
                            remoteRelayTracker.allowViewportChange(SystemClock.elapsedRealtime())
                        ) {
                            val guardRows = kotlin.math.ceil(3_000f / signal.estimatedRowHeightDp.coerceAtLeast(1f)).toInt()
                            val row = latestRows.value.getOrNull(signal.firstVisibleContentRowIndex - guardRows)
                            if (row is CascadeTimelineRow.SingleStep) {
                                coordinator.trimHistorySubscription(activeCascadeId, row.step.stepIndex)
                            }
                        }

                        // Phase 3: Unified remote relay prefetch & fast reversal cancellation.
                        // Allowed even while hiddenPrefixCount > 0 when approaching the actual remote gap.
                        if (!cacheRevealTriggeredExplicitFollowUp) {
                            requestRemoteHistoryPaging(
                                triggerSource = ChatHistoryPagingTriggerSource.SCROLL_PROGRESS,
                                signalOverride = signal,
                                isProgrammaticScroll = programmaticScrollDepth > 0,
                            )
                        }

                        // Explicit top-edge catch-up when local items are exhausted and user reaches top
                        // without a failed boundary pause (e.g., cellular where speculative prefetch is off,
                        // or user caught up to an in-flight speculative prefetch -> adopts it cleanly).
                        val gapStep = latestContiguousLocalPrefix.nextRemoteGapEndExclusive
                        val pausedAtFailedBoundary = remoteRelayTracker.failedBoundaryStepIndex != null &&
                            remoteRelayTracker.failedBoundaryStepIndex == gapStep
                        if (!cacheRevealTriggeredExplicitFollowUp &&
                            latestHiddenPrefixCount == 0 &&
                            latestHasUnloadedServerPrefix &&
                            hasSettledInitialScroll &&
                            !isAutoScrollPinnedToBottom &&
                            !isPullRefreshing &&
                            programmaticScrollDepth == 0 &&
                            !pausedAtFailedBoundary &&
                            signal.direction != ChatScrollDirection.DOWNWARD_TOWARD_NEWER &&
                            (signal.isAtTopBoundary || signal.wasChromeAtIndexZero || signal.firstVisibleContentRowIndex <= 1)
                        ) {
                            requestRemoteHistoryPaging(
                                triggerSource = ChatHistoryPagingTriggerSource.EXPLICIT_TOP_OR_RETRY,
                                signalOverride = signal,
                            )
                        }
                    }
                }

                // Stationary top-arrival promotion/trigger: if the user is already at the top boundary
                // when local folded history finishes expanding to 0 (or arrives mid-silent-prefetch without
                // emitting another scroll delta), immediately promote the in-flight silent prefetch (ZERO
                // duplicate RPC) or start explicit load so top Loading appears without delay.
                LaunchedEffect(
                    activeCascadeId,
                    isAtTopBoundaryNow,
                    hiddenPrefixCount,
                    hasUnloadedServerHistoryPrefix,
                    hasSettledInitialScroll,
                    isAutoScrollPinnedToBottom,
                    isPullRefreshing,
                    isSilentIdlePreloadingEarlierHistory,
                ) {
                    if (coordinator.isVerificationMode ||
                        !hasSettledInitialScroll ||
                        !isAtTopBoundaryNow ||
                        hiddenPrefixCount > 0 ||
                        !hasUnloadedServerHistoryPrefix ||
                        isAutoScrollPinnedToBottom ||
                        isPullRefreshing ||
                        programmaticScrollDepth > 0
                    ) {
                        return@LaunchedEffect
                    }
                    val gapStep = latestContiguousLocalPrefix.nextRemoteGapEndExclusive
                    val pausedAtFailedBoundary = remoteRelayTracker.failedBoundaryStepIndex != null &&
                        remoteRelayTracker.failedBoundaryStepIndex == gapStep
                    if (pausedAtFailedBoundary && !remoteRelayTracker.isSilentPrefetchInFlight) {
                        return@LaunchedEffect
                    }
                    requestRemoteHistoryPaging(
                        triggerSource = ChatHistoryPagingTriggerSource.EXPLICIT_TOP_OR_RETRY,
                    )
                }

                // Bounded automatic initial backfill when the first loaded tail window starts after
                // step 0 and contains only process/tool steps (no readable prompt or assistant text).
                // Deduped per paging scope so a completed or ultra-long tool turn never loops.
                LaunchedEffect(
                    currentPagingScopeKey,
                    activeFirstStepIndex,
                    bodyCompleteness.hasReadableBody,
                    hasUnloadedServerHistoryPrefix,
                    hasSettledInitialScroll,
                    isAwaitingHistoricalPrefix,
                    chatState.isLoadingSteps,
                    isLoadingEarlierServerHistory,
                    isPullRefreshing,
                    isAppInForeground,
                ) {
                    if (coordinator.isVerificationMode ||
                        activeCascadeId.isBlank() ||
                        !isAppInForeground ||
                        !hasSettledInitialScroll ||
                        !hasUnloadedServerHistoryPrefix ||
                        bodyCompleteness.hasReadableBody ||
                        isAwaitingHistoricalPrefix ||
                        chatState.isLoadingSteps ||
                        isLoadingEarlierServerHistory ||
                        isPullRefreshing ||
                        failedEarlierServerHistoryBeforeStepIndex != null ||
                        !ChatViewportHistory.needsProcessOnlyInitialBackfill(activeStepsSnapshot)
                    ) {
                        return@LaunchedEffect
                    }
                    if (!processOnlyInitialBackfillAttemptedScopes.add(currentPagingScopeKey)) {
                        return@LaunchedEffect
                    }
                    if (processOnlyInitialBackfillAttemptedScopes.size > 64) {
                        processOnlyInitialBackfillAttemptedScopes.clear()
                        processOnlyInitialBackfillAttemptedScopes.add(currentPagingScopeKey)
                    }
                    requestRemoteHistoryPaging(
                        triggerSource = ChatHistoryPagingTriggerSource.EXPLICIT_TOP_OR_RETRY,
                    )
                }

                // When a background/speculative remote prefetch lands in hiddenPrefixCount while the
                // user is already inside the local expansion trigger zone, expand it smoothly.
                LaunchedEffect(activeCascadeId, hiddenPrefixCount, hasSettledInitialScroll) {
                    if (hiddenPrefixCount <= 0 || !hasSettledInitialScroll || coordinator.isVerificationMode) {
                        return@LaunchedEffect
                    }
                    val signal = latestQuantizedSignal ?: return@LaunchedEffect
                    val decision = evaluateLocalHistoryExpansion(
                        signal = signal,
                        hiddenPrefixCount = hiddenPrefixCount,
                        hasSettledInitialScroll = hasSettledInitialScroll,
                        isAutoScrollPinnedToBottom = isAutoScrollPinnedToBottom,
                        isProgrammaticScroll = programmaticScrollDepth > 0,
                        isPullRefreshing = isPullRefreshing,
                        isPreparingLocalBatch = isPreparingLocalBatch,
                        isExplicitManualRequest = false,
                        wasInTriggerZone = wasInLocalTriggerZone,
                    )
                    if (decision.shouldExpand) {
                        triggerLocalHistoryExpansion(
                            triggerTopDistanceDp = signal.distanceToLocalTopDp,
                            isManualTap = false,
                        )
                    }
                }

                // Pause background drawer preloads while the user is scrolled up browsing history.
                DisposableEffect(coordinator, activeCascadeId, isAutoScrollPinnedToBottom) {
                    coordinator.setHistoryBrowsingActiveForPreload(
                        activeCascadeId.isNotEmpty() && !isAutoScrollPinnedToBottom,
                    )
                    onDispose {
                        coordinator.setHistoryBrowsingActiveForPreload(false)
                    }
                }

                // Auto-retry once on network/link recovery when paused at a failed or offline top boundary.
                var previousReachableForHistoryRetry by remember(activeCascadeId) {
                    mutableStateOf(connectionState.isDeviceNetworkReachable && connectionState.isConnected)
                }
                LaunchedEffect(
                    activeCascadeId,
                    connectionState.isDeviceNetworkReachable,
                    connectionState.isConnected,
                ) {
                    val nowOnline = connectionState.isDeviceNetworkReachable && connectionState.isConnected
                    val recovered = !previousReachableForHistoryRetry && nowOnline
                    previousReachableForHistoryRetry = nowOnline
                    if (recovered &&
                        !coordinator.isVerificationMode &&
                        !isAutoScrollPinnedToBottom &&
                        hasUnloadedServerHistoryPrefix &&
                        hiddenPrefixCount == 0 &&
                        !isLoadingEarlierServerHistory &&
                        (failedEarlierServerHistoryBeforeStepIndex != null ||
                            remoteRelayTracker.failedBoundaryStepIndex != null)
                    ) {
                        remoteRelayTracker.clearFailureBoundary()
                        coordinator.clearHistoryPagingFailureBoundary(activeCascadeId)
                        failedEarlierServerHistoryBeforeStepIndex = null
                        earlierServerHistoryErrorMessage = null
                        requestRemoteHistoryPaging(
                            triggerSource = ChatHistoryPagingTriggerSource.EXPLICIT_TOP_OR_RETRY,
                        )
                    }
                }

                // Unified post-entry idle prefetch routed through requestRemoteHistoryPaging.
                LaunchedEffect(
                    activeCascadeId,
                    hasSettledInitialScroll,
                    hasUnloadedServerHistoryPrefix,
                    activeFirstStepIndex,
                    isCascadeStreaming,
                    isPullRefreshing,
                    isAwaitingHistoricalPrefix,
                    isAppInForeground,
                    connectionState.isDeviceNetworkReachable,
                    connectionState.isNetworkingSuspended,
                    connectionState.isNetworkExpensiveOrConstrained,
                ) {
                    if (!hasSettledInitialScroll ||
                        !hasUnloadedServerHistoryPrefix ||
                        activeFirstStepIndex <= 0 ||
                        isCascadeStreaming ||
                        isPullRefreshing ||
                        isAwaitingHistoricalPrefix ||
                        !isAppInForeground ||
                        coordinator.isVerificationMode ||
                        remoteRelayTracker.hasAlreadyIdlePreloaded ||
                        !connectionState.isDeviceNetworkReachable ||
                        connectionState.isNetworkingSuspended ||
                        connectionState.isNetworkExpensiveOrConstrained
                    ) {
                        return@LaunchedEffect
                    }
                    delay(AndroidChatHistoryPagingConstants.IDLE_PREFETCH_DELAY_MS)
                    requestRemoteHistoryPaging(
                        triggerSource = ChatHistoryPagingTriggerSource.POST_ENTRY_IDLE,
                    )
                }

                val embedResourceResolver = remember(coordinator, activeCascadeId) {
                    val fn: suspend (String) -> dev.antigravity.shared.model.ResolvedEmbedResource? = { uri ->
                        coordinator.resolveEmbedResource(uri = uri, cascadeId = activeCascadeId)
                    }
                    fn
                }
                val embedResourceMoreLoader = remember(coordinator, activeCascadeId) {
                    val fn: suspend (dev.antigravity.shared.model.ResolvedEmbedResource) -> dev.antigravity.shared.model.ResolvedEmbedResource? = { current ->
                        coordinator.loadMoreEmbedResource(current = current, cascadeId = activeCascadeId)
                    }
                    fn
                }

                val lastUserStepIndex = remember(projectionVersionKey) {
                    chatState.activeSteps.lastOrNull { it.type == CortexStepType.USER_INPUT }?.stepIndex
                }
                val latestConversationalStepIndex = remember(projectionVersionKey) {
                    chatState.activeSteps.lastOrNull {
                        it.type == CortexStepType.USER_INPUT ||
                            it.type == CortexStepType.PLANNER_RESPONSE ||
                            it.type == CortexStepType.NOTIFY_USER
                    }?.stepIndex ?: -1
                }
                val assistantFooterEligibleStepIds = remember(projectionVersionKey, isCascadeStreamingForDisplay) {
                    CascadeDisplayItem.assistantFooterEligibleStepIds(
                        items = displayItems,
                        isSessionStreaming = isCascadeStreamingForDisplay,
                    )
                }
                val latestAssistantReplyStepId = remember(projectionVersionKey) {
                    chatState.activeSteps.lastOrNull {
                        (it.type == CortexStepType.PLANNER_RESPONSE || it.type == CortexStepType.NOTIFY_USER) &&
                            !it.plannerResponse?.response.isNullOrBlank()
                    }?.id
                }
                val activeTurnStartedAtEpochMs = remember(projectionVersionKey) {
                    CascadeDisplayItem.activeTurnStartedAtEpochMs(displayItems)
                }
                val runCommandStepsByIndex = remember(projectionVersionKey) {
                    val steps = chatState.activeSteps
                    val map = HashMap<Int, CascadeStep>()
                    for (s in steps) {
                        if (s.runCommand != null) {
                            map[s.stepIndex] = s
                        }
                    }
                    map
                }
                val terminalErrorStepIndex = remember(projectionVersionKey) {
                    val lastRenderable = chatState.activeSteps.lastOrNull { it.hasRenderableChatContent }
                    if (lastRenderable != null &&
                        (lastRenderable.isErrorMessageStep || lastRenderable.status == CortexStepStatus.ERROR)
                    ) {
                        lastRenderable.stepIndex
                    } else {
                        null
                    }
                }
                val supersededWaitingStepIds = remember(projectionVersionKey, pendingOptimisticStepIndices) {
                    val steps = chatState.activeSteps
                    var hasWaiting = false
                    for (s in steps) {
                        if (s.isWaitingForUser && !s.isSubagentWaitingStep) {
                            hasWaiting = true
                            break
                        }
                    }
                    if (!hasWaiting) {
                        emptySet()
                    } else {
                        val out = HashSet<String>()
                        for (s in steps) {
                            if (s.isWaitingForUser && !s.isSubagentWaitingStep &&
                                CascadeStep.isSupersededWaitingStep(s, steps, pendingOptimisticStepIndices)
                            ) {
                                out.add(s.id)
                            }
                        }
                        out
                    }
                }

                // Space between messages, worked out once for the rows (never in an item).
                val rowTopGaps = remember(renderedRows, supersededWaitingStepIds, coordinator.isVerificationMode) {
                    ChatRowSpacingPolicy.topGapsDp(
                        rows = renderedRows,
                        isDrawnElsewhere = { step ->
                            !coordinator.isVerificationMode &&
                                step.isWaitingForUser &&
                                step.effectiveRequestedInteraction != null &&
                                step.id !in supersededWaitingStepIds
                        },
                    )
                }
                // When a turn ends before the reader's eyes, the live line (20 + 20 + 12) gives way to the actions row
                // (8 + 32): 12 more under it keep the answer where it is, until the conversation is opened again.
                val isActionsRowAtTail = turnFoldSession.didTrailingTurnRunHere &&
                    !coordinator.isVerificationMode &&
                    trailingLiveStatus == null &&
                    !hasTrailingQueuedBubbles &&
                    !isOfflineReconnecting &&
                    subagentWaitingItemCount == 0 &&
                    runningTaskCount == 0
                val tailActionsRowId = if (isActionsRowAtTail) {
                    (renderedRows.lastOrNull() as? CascadeTimelineRow.SingleStep)
                        ?.takeIf { it.step.id == latestAssistantReplyStepId && it.step.id in assistantFooterEligibleStepIds }
                        ?.id
                } else {
                    null
                }
                val noteStyle = remember(style) { evidenceNoteStyle(style) }
                val linkUriHandler = LocalUriHandler.current
                val openLinkInText = remember(coordinator, linkUriHandler) {
                    { target: String ->
                        val trimmed = target.trim()
                        dev.antigravity.shared.markdown.AntigravityMarkdownParser.extractGitHubPRLinks(trimmed)
                            .firstOrNull()
                            ?.let { coordinator.markPullRequestOpenedExternally(it) }
                        val lower = trimmed.lowercase()
                        if (lower.startsWith("https://") || lower.startsWith("http://") || lower.startsWith("mailto:")) {
                            runCatching { linkUriHandler.openUri(trimmed) }
                        }
                        Unit
                    }
                }

                // Where a file, page or picture in a reply lives. No name when it isn't known: "Desktop" stands in for it
                // elsewhere on this screen.
                val embedHostName = if (resolvedIsCloud) {
                    tr("Antigravity Cloud", "Antigravity 云端")
                } else {
                    (activePendingDraft?.originHostName ?: activeSummary?.originHostName)
                        ?.takeIf { it.isNotBlank() }
                        ?.let { cleanHostLabel }
                        ?: matchedHostForPopover?.hostname?.takeIf { it.isNotBlank() }
                }
                val isEmbedHostOnline = !connectionState.hasPairedBackend || isActiveSessionHostOnline
                val isPhoneOnline = connectionState.isDeviceNetworkReachable
                val embedHost = remember(embedHostName, isEmbedHostOnline, isPhoneOnline) {
                    EmbedHost(name = embedHostName, isOnline = isEmbedHostOnline, isPhoneOnline = isPhoneOnline)
                }

                CompositionLocalProvider(
                    LocalEmbedResourceResolver provides embedResourceResolver,
                    LocalEmbedResourceMoreLoader provides embedResourceMoreLoader,
                    LocalEmbedHost provides embedHost,
                    LocalOpenSwarmBoardHandler provides onOpenSwarmBoard,
                    LocalIsParentListScrolling provides isChatListScrollingForMedia,
                ) {
                val allowTailRowFadeIn = !coordinator.isVerificationMode &&
                    !style.reducedMotion &&
                    hasSettledInitialScroll &&
                    isAutoScrollPinnedToBottom &&
                    !isUserDragging &&
                    !isChatListScrollingForMedia &&
                    !isPreparingLocalBatch &&
                    !isLoadingEarlierServerHistory &&
                    !isExplicitRemoteRevealPending &&
                    !isCascadeStreaming
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            alpha = coldRevealAlpha.value
                            translationY = coldRevealOffsetPx.value
                        }
                        .antigravityInteractiveScrollDismissIme()
                        .testTag("chat-steps-list"),
                    contentPadding = PaddingValues(
                        start = style.spacing.screenHorizontal,
                        end = style.spacing.screenHorizontal,
                        top = 6.dp,
                        bottom = 20.dp,
                    ),
                    // A short conversation sits above the input box, so the answer stays where it is when the work folds.
                    verticalArrangement = Arrangement.Bottom,
                ) {
                    // Stable-key, constant-height top status slot (Item 10):
                    // Present whenever renderedRows is non-empty so transitioning between
                    // IDLE / LOADING_LOCAL_DELAYED / LOADING_REMOTE / RETRYABLE_ERROR /
                    // OFFLINE_CACHED_ONLY / EXHAUSTED_EARLIEST NEVER adds/removes a LazyColumn
                    // item, NEVER changes row height, NEVER shifts visible messages, and NEVER
                    // cancels active fling inertia.
                    if (renderedRows.isNotEmpty()) {
                        item(key = CHAT_TOP_STATUS_SLOT_KEY) {
                            ChatHistoryTopStatusSlot(
                                topState = topPaginationState,
                                hiddenPrefixCount = hiddenPrefixCount,
                                showExplicitLoadEarlierPill = showExplicitLoadEarlierPill,
                                isPreparingLocalBatch = isPreparingLocalBatch,
                                isPullRefreshing = isPullRefreshing,
                                onLoadEarlierLocal = { olderMessagesLoadNonce += 1 },
                                onRetryEarlierRemote = {
                                    isAutoScrollPinnedToBottom = false
                                    remoteRelayTracker.clearFailureBoundary()
                                    failedEarlierServerHistoryBeforeStepIndex = null
                                    earlierServerHistoryErrorMessage = null
                                    requestRemoteHistoryPaging(
                                        triggerSource = ChatHistoryPagingTriggerSource.EXPLICIT_TOP_OR_RETRY,
                                    )
                                },
                            )
                        }
                    }

                    items(
                        items = renderedRows,
                        key = { it.id },
                        contentType = { row ->
                            when (row) {
                                is CascadeTimelineRow.ToolGroup -> "tool_group"
                                is CascadeTimelineRow.EvidenceGroupHeader -> "evidence_group_header"
                                is CascadeTimelineRow.EvidenceStepRow -> when {
                                    row.step.codeAction != null -> "evidence_row_code"
                                    row.step.viewFile != null -> "evidence_row_file"
                                    row.step.search != null -> "evidence_row_search"
                                    row.step.runCommand != null -> "evidence_row_cmd"
                                    else -> "evidence_row_generic"
                                }
                                is CascadeTimelineRow.EvidenceNoteRow -> "evidence_note"
                                is CascadeTimelineRow.EvidenceWorkRow -> "evidence_work"
                                is CascadeTimelineRow.EvidenceShowMoreRow -> "evidence_show_more"
                                is CascadeTimelineRow.EvidenceLiveStatusRow -> "evidence_live_status"
                                is CascadeTimelineRow.EvidenceWaitingRow -> "evidence_waiting"
                                is CascadeTimelineRow.SingleStep -> {
                                    val resp = row.step.plannerResponse?.response
                                    if (resp != null && (
                                            resp.contains("<agent-embed") ||
                                                resp.contains("```mermaid") ||
                                                resp.contains("~~~mermaid")
                                            )
                                    ) {
                                        "${row.step.type}_rich_embed"
                                    } else {
                                        row.step.type
                                    }
                                }
                            }
                        },
                    ) { row ->
                        val rowAnimationModifier = if (allowTailRowFadeIn) {
                            Modifier.animateItem(
                                fadeInSpec = tween(durationMillis = 200, easing = AntigravityMotion.EaseOutEasing),
                                placementSpec = null,
                                fadeOutSpec = null,
                            )
                        } else {
                            Modifier
                        }
                        Box(modifier = rowAnimationModifier) {
                        when (row) {
                            is CascadeTimelineRow.EvidenceGroupHeader -> {
                                val group = row.group
                                val resolvedOutcome = when {
                                    group.outcome != CascadeDisplayItem.EvidenceGroupOutcome.COMPLETED -> group.outcome
                                    row.isTrailingItem -> trailingTurnTerminalOutcome
                                    else -> CascadeDisplayItem.EvidenceGroupOutcome.COMPLETED
                                }
                                val isGroupStreaming = isCascadeStreamingForDisplay ||
                                    (coordinator.isVerificationMode && group.isRunningWork)
                                EvidenceGroupHeaderRow(
                                    item = group,
                                    expanded = row.isExpanded,
                                    planExpanded = group.id in chatState.expandedStepPlanGroupIds,
                                    isTrailingItem = row.isTrailingItem,
                                    isSessionStreaming = isGroupStreaming,
                                    isVerificationMode = coordinator.isVerificationMode,
                                    resolvedOutcome = resolvedOutcome,
                                    workspacePath = activeSummary?.workspaceUri,
                                    onToggle = {
                                        if (!row.isExpanded) {
                                            // Unpin bottom-follow when manually expanding so streaming ticks
                                            // do not yank the viewport away if expanded rows overflow below.
                                            isAutoScrollPinnedToBottom = false
                                        }
                                        coordinator.chatStore.toggleEvidenceGroupExpanded(
                                            group.id,
                                        )
                                    },
                                    onTogglePlan = { coordinator.chatStore.toggleStepPlanExpanded(group.id) },
                                    onOpenPlanReview = onOpenPlanReview,
                                    turnStartedAtEpochMs = if (row.isTrailingItem) activeTurnStartedAtEpochMs else null,
                                )
                            }

                            is CascadeTimelineRow.ToolGroup -> {
                                StepsRailToolGroupRow(
                                    row = row,
                                    animated = !coordinator.isVerificationMode,
                                    onToggle = {
                                        coordinator.chatStore.toggleEvidenceGroupExpanded(row.id)
                                    },
                                )
                            }
                            is CascadeTimelineRow.EvidenceStepRow -> {
                                val stepCmd = row.step.runCommand
                                val isCmdExpanded = if (stepCmd != null) {
                                    terminalExpansionOverrides[row.step.id] ?: false
                                } else {
                                    false
                                }
                                EvidenceStepVirtualizedRow(
                                    step = row.step,
                                    groupId = row.groupId,
                                    outputSource = dev.antigravity.shared.model.StepDisplayPathFormatter.outputSource(row.step, runCommandStepsByIndex),
                                    position = row.position,
                                    isLiveTail = row.isLiveTail,
                                    turnStartedAtEpochMs = null,
                                    animated = !coordinator.isVerificationMode,
                                    onOpenFileDiff = onOpenFileDiff,
                                    onOpenPlanReview = onOpenPlanReview,
                                    onOpenArtifactPreview = { uri -> inspectedArtifactUri = uri },
                                    isTerminalExpanded = isCmdExpanded,
                                    onToggleTerminalExpanded = {
                                        terminalExpansionOverrides[row.step.id] = !isCmdExpanded
                                    },
                                    onOpenFullScreenCommand = { preview ->
                                        fullScreenCommandOutputPreview = preview
                                    },
                                    hostLabel = cleanHostLabel,
                                    workspacePath = activeSummary?.workspaceUri,
                                )
                            }

                            is CascadeTimelineRow.EvidenceNoteRow -> {
                                EvidenceNoteSegmentRow(
                                    step = row.step,
                                    noteStyle = noteStyle,
                                    onLinkClick = openLinkInText,
                                )
                            }

                            is CascadeTimelineRow.EvidenceWorkRow -> {
                                EvidenceWorkSegmentRow(
                                    row = row,
                                    onToggle = {
                                        if (!row.expanded) {
                                            isAutoScrollPinnedToBottom = false
                                        }
                                        coordinator.chatStore.toggleEvidenceGroupExpanded(row.key)
                                    },
                                )
                            }

                            is CascadeTimelineRow.EvidenceShowMoreRow -> {
                                EvidenceShowMoreVirtualizedRow(
                                    groupId = row.groupId,
                                    remainingCount = row.remainingCount,
                                    position = row.position,
                                    onShowMore = {
                                        coordinator.chatStore.revealEarlierEvidenceSteps(row.groupId)
                                    },
                                )
                            }

                            is CascadeTimelineRow.EvidenceLiveStatusRow -> {
                                StepsRailLiveStatusRow(
                                    groupId = row.groupId,
                                    label = row.label,
                                    position = row.position,
                                    turnStartedAtEpochMs = activeTurnStartedAtEpochMs,
                                    animated = !coordinator.isVerificationMode,
                                )
                            }

                            is CascadeTimelineRow.EvidenceWaitingRow -> {
                                StepsRailWaitingRow(
                                    step = row.step,
                                    position = row.position,
                                )
                            }

                            is CascadeTimelineRow.SingleStep -> {
                                val step = row.step
                                val isTrailingItem = row.isTrailingItem
                                val matchedFailedSend: FailedSendRequest? = if (step.type == CortexStepType.USER_INPUT) {
                                    val failed = chatState.lastFailedSendByCascadeId[activeCascadeId]
                                    if (failed == null) {
                                        null
                                    } else if (step.stepIndex == failed.stepIndex) {
                                        failed
                                    } else {
                                        val trimmedFailed = failed.message.trim()
                                        if (step.stepIndex == lastUserStepIndex &&
                                            trimmedFailed.isNotEmpty() &&
                                            step.userInput?.trim() == trimmedFailed
                                        ) {
                                            failed
                                        } else {
                                            null
                                        }
                                    }
                                } else {
                                    null
                                }
                                val stepRetryingStatus: OutboxRetryStatus? =
                                    if (step.type == CortexStepType.USER_INPUT && step.isQueuedInOutbox) {
                                        chatState.retryingOutboxByCascadeId[activeCascadeId]
                                    } else {
                                        null
                                    }
                                Box(
                                    modifier = Modifier.padding(
                                        top = (rowTopGaps[row.id] ?: 0).dp,
                                        bottom = if (row.id == tailActionsRowId) {
                                            ChatRowSpacingPolicy.WORK_LINE_BOTTOM_DP.dp
                                        } else {
                                            0.dp
                                        },
                                    ),
                                ) {
                                CascadeStepItemView(
                                    step = step,
                                    isThinkingExpanded = step.id in chatState.expandedThinkingStepIds,
                                    onToggleThinking = { coordinator.chatStore.toggleThinkingExpanded(step.id) },
                                    onOpenPlanReview = onOpenPlanReview,
                                    onOpenFileDiff = onOpenFileDiff,
                                    onOpenArtifactPreview = { uri -> inspectedArtifactUri = uri },
                                    onOpenSwarmBoard = onOpenSwarmBoard,
                                    isTrailingItem = isTrailingItem,
                                    isSessionStreaming = isCascadeStreaming || coordinator.isVerificationMode,
                                    onApproveCommand = {
                                        dispatchWaitingInteractionDecision(step = step, decision = InteractionDecision.AllowOnce)
                                    },
                                    onDenyCommand = {
                                        dispatchWaitingInteractionDecision(step = step, decision = InteractionDecision.Reject)
                                    },
                                    onResolveInteraction = { decision ->
                                        dispatchWaitingInteractionDecision(step = step, decision = decision)
                                    },
                                    onRefreshStep = {
                                        onRetryLoadSteps()
                                    },
                                    onStopSubagent = { subagentId ->
                                        scope.launch {
                                            val client = coordinator.connectionStore.activeClient()
                                            coordinator.orchestrationStore.stopSubagent(
                                                client = client,
                                                cascadeId = activeCascadeId,
                                                subagentId = subagentId,
                                            )
                                        }
                                    },
                                    isTerminalError = (step.isErrorMessageStep || step.showsStepError) &&
                                        terminalErrorStepIndex == step.stepIndex,
                                    canRetryError = !isCascadeStreaming &&
                                        (step.isErrorMessageStep || step.showsStepError) &&
                                        terminalErrorStepIndex == step.stepIndex,
                                    isVerificationMode = coordinator.isVerificationMode,
                                    isSupersededWaiting = step.id in supersededWaitingStepIds,
                                    isDockedLiveApproval = !coordinator.isVerificationMode &&
                                        step.effectiveRequestedInteraction != null,
                                    onRetryErrorTurn = {
                                        isAutoScrollPinnedToBottom = true
                                        userSendScrollNonce += 1
                                        scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                            runCatching {
                                                coordinator.retryErrorTurn(
                                                    cascadeId = activeCascadeId,
                                                    errorStepIndex = step.stepIndex,
                                                    workspaceUri = activeSummary?.workspaceUri.orEmpty(),
                                                    modelId = effectiveModelId,
                                                    effort = effectiveEffort,
                                                    mode = settingsState.selectedMode,
                                                    agentPersona = settingsState.selectedAgentPersona,
                                                    isCloud = resolvedIsCloud,
                                                    cloudProjectId = activeSummary?.cloudProjectId,
                                                    permissionPreset = activePermissionPreset,
                                                    instanceUuidOverride = activeSummary?.originInstanceUuid,
                                                )
                                            }
                                        }
                                    },
                                    isBackendOnline = canReplayQueuedNow,
                                    automations = workspaceState.automations,
                                    onTurnOnAutomation = { autoItem ->
                                        scope.launch {
                                            val rpc = if (coordinator.isVerificationMode) null else coordinator.connectionStore.activeClient()
                                            coordinator.workspaceStore.resumeAutomation(client = rpc, automationId = autoItem.id)
                                        }
                                    },
                                    onPauseAutomation = { autoItem ->
                                        scope.launch {
                                            val rpc = if (coordinator.isVerificationMode) null else coordinator.connectionStore.activeClient()
                                            coordinator.workspaceStore.pauseAutomation(client = rpc, automationId = autoItem.id)
                                        }
                                    },
                                    onRunAutomationNow = { autoItem ->
                                        scope.launch {
                                            coordinator.runAutomationNow(automationId = autoItem.id)
                                        }
                                    },
                                    onOpenAutomationRun = { autoItem ->
                                        val runCascadeId = autoItem.recentRuns.firstOrNull()?.cascadeId
                                        if (!runCascadeId.isNullOrBlank()) {
                                            onOpenConversation(runCascadeId)
                                        }
                                    },
                                    onCancelAutomationRun = { autoItem ->
                                        val runCascadeId = autoItem.recentRuns.firstOrNull()?.cascadeId
                                        if (!runCascadeId.isNullOrBlank()) {
                                            scope.launch {
                                                val rpc = coordinator.connectionStore.activeClient()
                                                if (rpc != null) {
                                                    runCatching { rpc.cancelCascadeInvocation(runCascadeId) }
                                                }
                                            }
                                        }
                                    },
                                    onFlushQueuedOutbox = {
                                        scope.launch {
                                            try {
                                                coordinator.replayPendingOutboxNow()
                                            } catch (e: kotlinx.coroutines.CancellationException) {
                                                throw e
                                            } catch (_: Throwable) {
                                            }
                                        }
                                    },
                                    onOpenPullRequest = { pr ->
                                        coordinator.markPullRequestOpenedExternally(pr)
                                    },
                                    showFooterActions = !coordinator.isVerificationMode &&
                                        step.id in assistantFooterEligibleStepIds,
                                    selectedFeedback = chatState.feedbackForStep(step.id),
                                    onSelectFeedback = { feedbackKind ->
                                        scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                            try {
                                                coordinator.submitStepFeedback(
                                                    cascadeId = activeCascadeId,
                                                    stepIndex = step.stepIndex,
                                                    feedback = feedbackKind,
                                                    modelName = step.recordedModelId ?: effectiveModelId,
                                                    isCloudOverride = resolvedIsCloud,
                                                    instanceUuidOverride = activeSummary?.originInstanceUuid,
                                                )
                                            } catch (e: kotlinx.coroutines.CancellationException) {
                                                throw e
                                            } catch (_: Throwable) {
                                                // Non-fatal best-effort analytics telemetry.
                                            }
                                        }
                                    },
                                    forkTargets = if (
                                        !coordinator.isVerificationMode &&
                                        !isForkUnsupported &&
                                        canForkAssistantStep(
                                            step = step,
                                            isCloudConversation = resolvedIsCloud,
                                            isStepActivelyStreaming = isTrailingItem &&
                                                isCascadeStreaming &&
                                                (step.status == CortexStepStatus.IN_PROGRESS || step.status == CortexStepStatus.PENDING),
                                        )
                                    ) {
                                        availableForkTargets(
                                            hasWorkspace = !activeSummary?.workspaceUri.isNullOrBlank(),
                                        )
                                    } else {
                                        emptyList()
                                    },
                                    isHistoricalFork = step.stepIndex < latestConversationalStepIndex,
                                    isForkingConversation = chatState.isForkingConversation,
                                    onForkConversation = { forkTarget ->
                                        scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                            try {
                                                val result = coordinator.forkConversation(
                                                    cascadeId = activeCascadeId,
                                                    forkAtStepIndex = step.stepIndex,
                                                    target = forkTarget,
                                                    isCloudOverride = resolvedIsCloud,
                                                    instanceUuidOverride = activeSummary?.originInstanceUuid,
                                                )
                                                if (result != null && result.newCascadeId.isNotBlank()) {
                                                    onOpenConversation(result.newCascadeId)
                                                }
                                            } catch (e: kotlinx.coroutines.CancellationException) {
                                                throw e
                                            } catch (_: Throwable) {
                                                // Error state is already surfaced via chatStore.stepLoadErrorText
                                            }
                                        }
                                    },
                                    isCloudConversation = resolvedIsCloud,
                                    isPendingOptimistic = chatState.isPendingOptimisticStep(activeCascadeId, step.stepIndex),
                                    onRevertToStep = { targetIndex ->
                                        pendingRevertStepIndex = targetIndex
                                    },
                                    failedSend = matchedFailedSend,
                                    retryingStatus = stepRetryingStatus,
                                    onRetryFailedSend = {
                                        isAutoScrollPinnedToBottom = true
                                        userSendScrollNonce += 1
                                        scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                            try {
                                                val outcome = coordinator.retryLastFailedMessage(activeCascadeId)
                                                if (outcome?.dispatchedLive == true) {
                                                    onRetryLoadSteps()
                                                }
                                            } catch (e: kotlinx.coroutines.CancellationException) {
                                                throw e
                                            } catch (_: Throwable) {
                                                // Error state is already surfaced via chatStore.stepLoadErrorText
                                            }
                                        }
                                    },
                                    onDismissFailedSend = {
                                        scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                            try {
                                                val removedDraft = coordinator.dismissFailedSend(activeCascadeId)
                                                if (removedDraft) {
                                                    onBack()
                                                }
                                            } catch (e: kotlinx.coroutines.CancellationException) {
                                                throw e
                                            } catch (_: Throwable) {
                                                // Best-effort cleanup
                                            }
                                        }
                                    },
                                    isTerminalExpanded = step.runCommand?.let { cmd ->
                                        terminalExpansionOverrides[step.id] ?: false
                                    },
                                    onToggleTerminalExpanded = step.runCommand?.let { cmd ->
                                        {
                                            val current = terminalExpansionOverrides[step.id] ?: false
                                            terminalExpansionOverrides[step.id] = !current
                                        }
                                    },
                                    onOpenFullScreenCommand = { preview ->
                                        fullScreenCommandOutputPreview = preview
                                    },
                                    hostLabel = cleanHostLabel,
                                    workspacePath = activeSummary?.workspaceUri,
                                    onOpenActivity = onOpenActivityCenter,
                                    isLatestAssistantReply = step.id == latestAssistantReplyStepId,
                                    onEditUserMessage = { promptText ->
                                        val split = dev.antigravity.shared.model.LongText.split(
                                            promptText = promptText,
                                            userInputItems = step.userInputItems,
                                            columns = dev.antigravity.shared.model.LongText.DEFAULT_COLUMNS,
                                            limit = longTextLineLimit,
                                        )
                                        if (split.hasCards) {
                                            val baseMs = System.currentTimeMillis()
                                            split.cards.forEachIndexed { idx, card ->
                                                coordinator.workspaceStore.addComposerChip(
                                                    ComposerAttachmentChip.pastedText(
                                                        id = "pasted-edit-$baseMs-$idx",
                                                        text = card.text,
                                                    ),
                                                )
                                            }
                                        }
                                        val restoredWords = if (split.hasCards) {
                                            split.bubblePromptText.orEmpty().trim()
                                        } else {
                                            promptText.trim()
                                        }
                                        if (restoredWords.isNotEmpty()) {
                                            val merged = if (localDraftText.trim().isEmpty()) {
                                                restoredWords
                                            } else {
                                                "${localDraftText.trimEnd()}\n\n$restoredWords"
                                            }
                                            localDraftText = merged
                                            coordinator.chatStore.setDraftInputText(merged)
                                        }
                                    },
                                )
                                }
                            }
                        }
                        }
                    }

                    if (pendingSubagentWaitingSteps.isNotEmpty()) {
                        item(key = "chat-subagent-blocked-header") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = ChatRowSpacingPolicy.MESSAGE_DP.dp, bottom = 4.dp)
                                    .testTag("chat-subagent-blocked-header"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(colors.statusWaiting),
                                )
                                Text(
                                    text = if (pendingSubagentWaitingSteps.size == 1) {
                                        tr("1 subagent blocked", "1 个子代理等待审批")
                                    } else {
                                        tr(
                                            "${pendingSubagentWaitingSteps.size} subagents blocked",
                                            "${pendingSubagentWaitingSteps.size} 个子代理等待审批",
                                        )
                                    },
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = colors.inkSecondary,
                                )
                            }
                        }
                        items(
                            items = inlineSubagentWaitings,
                            key = { "subagent-waiting-${it.waitingInteractionKey}" },
                        ) { subStep ->
                            val req = subStep.effectiveRequestedInteraction
                            if (req != null) {
                                if (!coordinator.isVerificationMode) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 4.dp)
                                            .testTag("row-subagent-waiting-status-${subStep.stepIndex}"),
                                        verticalArrangement = Arrangement.spacedBy(3.dp),
                                    ) {
                                        Text(
                                            text = subStep.subagentRole?.takeIf { it.isNotBlank() }
                                                ?: subStep.displayToolSummary?.takeIf { it.isNotBlank() }
                                                ?: tr("Subagent action pending approval", "子代理操作等待审批"),
                                            style = MaterialTheme.typography.bodySmall.copy(
                                                fontSize = 13.5.sp,
                                                fontWeight = FontWeight.Medium,
                                            ),
                                            color = colors.inkSecondary,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = tr("Waiting for user input.", "等待你的确认。"),
                                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                                            color = colors.inkMuted,
                                        )
                                    }
                                } else {
                                    Box(modifier = Modifier.padding(top = 8.dp)) {
                                        GenericFallbackInteractionCard(
                                            step = subStep,
                                            requested = req,
                                            onResolve = { decision ->
                                                dispatchWaitingInteractionDecision(step = subStep, decision = decision)
                                            },
                                            onRefresh = { onRetryLoadSteps() },
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (trailingLiveStatus != null) {
                        item(
                            key = "chat-live-running-line",
                            contentType = "live_running_turn_line",
                        ) {
                            val liveTitle = when (trailingLiveStatus.kind) {
                                CascadeDisplayItem.TrailingLiveStatusKind.SENDING ->
                                    tr("Sending…", "正在发送…")
                                CascadeDisplayItem.TrailingLiveStatusKind.WORKING ->
                                    tr("Working…", "处理中…")
                                CascadeDisplayItem.TrailingLiveStatusKind.THINKING ->
                                    tr("Thinking…", "思考中…")
                                CascadeDisplayItem.TrailingLiveStatusKind.FOCUS -> {
                                    val rawFocus = trailingLiveStatus.focusText
                                    if (!rawFocus.isNullOrBlank()) {
                                        StepDisplayPathFormatter.sanitizeDisplayText(
                                            text = rawFocus,
                                            workspacePath = activeSummary?.workspaceUri,
                                            isChinese = lang.isChinese,
                                        ).ifBlank { tr("Working…", "处理中…") }
                                    } else {
                                        tr("Working…", "处理中…")
                                    }
                                }
                                CascadeDisplayItem.TrailingLiveStatusKind.SUBAGENTS_RUNNING ->
                                    tr("Subagents running…", "子代理运行中…")
                                CascadeDisplayItem.TrailingLiveStatusKind.BACKGROUND_WORKING ->
                                    tr("Background tasks running…", "后台任务运行中…")
                            }
                            LiveTurnRunningLine(
                                title = liveTitle,
                                turnStartedAtEpochMs = if (trailingLiveStatus.showsClock) {
                                    activeTurnStartedAtEpochMs
                                } else {
                                    null
                                },
                                showClock = trailingLiveStatus.showsClock,
                                animated = !coordinator.isVerificationMode,
                                modifier = Modifier.testTag("row-live-running-turn"),
                            )
                        }
                    }

                    if (hasTrailingQueuedBubbles) {
                        item(
                            key = "queued-inline-bubbles",
                            contentType = "queued_inline_bubbles",
                        ) {
                            QueuedInlineBubblesSection(
                                items = activeQueuedMessages,
                                editingMessageId = activeEditingQueuedId,
                                isHostOnline = !connectionState.hasPairedBackend || isActiveSessionHostOnline,
                                hostDisplayName = cleanHostLabel,
                                unsentSlots = activeUnsentSlots,
                                onEditItem = { queued -> beginEditingQueued(queued) },
                                onUnsendItem = { queued, _ ->
                                    if (activeEditingQueuedId == queued.id) {
                                        cancelEditingQueued()
                                    }
                                    coordinator.unsendQueuedMessage(queued.id)
                                },
                                onSendAllNow = { sendAllQueuedNow() },
                                onReEditUnsent = { slot ->
                                    val restored = coordinator.reEditUnsentQueuedMessage(
                                        tombstoneId = slot.id,
                                        cascadeId = activeCascadeId,
                                    )
                                    if (restored != null) {
                                        val merged = dev.antigravity.shared.model.UnsentQueuedTombstone.mergeIntoDraft(
                                            existingDraft = localDraftText,
                                            restoredText = restored.text,
                                        )
                                        localDraftText = merged
                                        coordinator.chatStore.setDraftInputText(merged)
                                    }
                                },
                                // Your message after a turn: 32 with the 12 below the live line.
                                modifier = Modifier.padding(
                                    top = (ChatRowSpacingPolicy.TURN_DP - ChatRowSpacingPolicy.WORK_LINE_BOTTOM_DP).dp,
                                ),
                            )
                        }
                    }

                    if (isOfflineReconnecting) {
                        item(
                            key = "chat-offline-live-line",
                            contentType = "offline_reconnecting_live_line",
                        ) {
                            OfflineReconnectingLiveLine(
                                hostLabel = offlineReconnectingHostLabel,
                                isNoInternet = isNoInternet,
                                isUncachedEmpty = false,
                                pendingOutboxCount = chatState.pendingOutboxCount,
                                animated = !coordinator.isVerificationMode,
                                modifier = Modifier.padding(
                                    top = ChatRowSpacingPolicy.WORK_LINE_TOP_DP.dp,
                                    bottom = ChatRowSpacingPolicy.WORK_LINE_BOTTOM_DP.dp,
                                ),
                            )
                        }
                    }

                    if (runningTaskCount > 0) {
                        item(key = "chat-background-tasks", contentType = "background_tasks") {
                            BackgroundTasksLine(
                                count = runningTaskCount,
                                isUnderLiveLine = trailingLiveStatus != null && !hasTrailingQueuedBubbles && !isOfflineReconnecting,
                                animated = !coordinator.isVerificationMode,
                                onClick = onOpenActivityCenter,
                                modifier = Modifier.testTag("row-background-tasks"),
                            )
                        }
                    }
                }
                inspectedArtifactUri?.let { uri ->
                    RemoteArtifactPreviewDialog(
                        uri = uri,
                        onDismiss = { inspectedArtifactUri = null },
                    )
                }
                }

                val activeUnreadCount = if (isAutoScrollPinnedToBottom) 0 else unreadTailMessageCount
                val activeUnreadBadgeLabel = ChatUnreadTailCounter.formattedBadgeLabel(
                    count = activeUnreadCount,
                    isChinese = lang.isChinese,
                )
                AntigravityScrollToBottomOverlay(
                    visible = (coordinator.isVerificationMode || hasSettledInitialScroll || !isAutoScrollPinnedToBottom) &&
                        (isContentOccludedBelowComposer || boundedWindow.trimmedSuffixCount > 0) &&
                        renderedItems.isNotEmpty(),
                    onClick = {
                        unreadTailMessageCount = 0
                        val nowMs = System.currentTimeMillis()
                        if (nowMs - lastScrollToBottomTapMs < 120L && scrollToBottomJob?.isActive == true) {
                            return@AntigravityScrollToBottomOverlay
                        }
                        lastScrollToBottomTapMs = nowMs
                        autoSnapJob?.cancel()
                        autoSnapJob = null
                        activeSnapInterruptsScroll = false
                        if (remoteRelayTracker.inFlightIsSpeculative) {
                            val cancelledBefore = remoteRelayTracker.inFlightBeforeStepIndex
                            activeSpeculativePrefetchToken += 1L
                            activeSpeculativePrefetchJob?.cancel()
                            activeSpeculativePrefetchJob = null
                            coordinator.cancelSpeculativeHistoryPrefetch(activeCascadeId, reason = "scroll_to_bottom")
                            isSilentIdlePreloadingEarlierHistory = false
                            activeRemoteRequestRange = null
                            if (cancelledBefore != null) {
                                remoteRelayTracker.completeCancelled(latestPagingScopeKey, cancelledBefore)
                            }
                            pagingInstrumentation.recordRemotePrefetchCancelled()
                        }
                        isAutoScrollPinnedToBottom = true
                        boundedWindowFirstVisibleDisplayIndex = 0
                        scrollToBottomJob?.cancel()
                        scrollToBottomJob = scope.launch {
                            programmaticScrollDepth += 1
                            try {
                                withFrameNanos { }
                                listState.animateScrollToBottom()
                            } finally {
                                programmaticScrollDepth = (programmaticScrollDepth - 1).coerceAtLeast(0)
                                viewportScrollTracker.markLayoutCompensationApplied()
                            }
                        }
                    },
                    modifier = Modifier.align(Alignment.BottomCenter),
                    animated = !coordinator.isVerificationMode,
                    unreadCount = activeUnreadCount,
                    unreadBadgeLabel = activeUnreadBadgeLabel,
                    contentDescription = tr("Scroll to bottom", "滚动到底部"),
                    testTag = "btn-scroll-to-bottom",
                )

                // Soft top scroll edge (24 dp) so scrolled transcript lines fade cleanly beneath the top chrome
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .height(24.dp)
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    colors.canvasObsidian,
                                    colors.canvasObsidian.copy(alpha = 0f),
                                ),
                            ),
                        ),
                )
            }
            }

            AnimatedVisibility(
                visible = activeFloatingPillTitle != null,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 10.dp),
                enter = fadeIn(animationSpec = tween(durationMillis = 180)) +
                    slideInVertically(animationSpec = tween(durationMillis = 200)) { -it / 2 },
                exit = fadeOut(animationSpec = tween(durationMillis = 160)) +
                    slideOutVertically(animationSpec = tween(durationMillis = 180)) { -it / 2 },
            ) {
                AntigravityFloatingLoadingPill(
                    title = activeFloatingPillTitle ?: lastFloatingPillTitle,
                    animated = !coordinator.isVerificationMode,
                    modifier = Modifier.testTag(
                        if (activeFloatingPillTitle != null) activeFloatingPillTag else lastFloatingPillTag,
                    ),
                )
            }

            if (pullToRefreshPolicy.canSupportPullToRefresh) {
                AntigravityPullToRefreshIndicator(
                    state = pullRefreshState,
                    isRefreshing = isPullRefreshing,
                    animated = !coordinator.isVerificationMode,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .testTag("chat-pull-refresh-indicator"),
                )
            }

            val effectiveMentionWorkspaceUri = activeSummary?.workspaceUri?.takeIf { it.isNotBlank() }
                ?: activePendingDraft?.workspaceUri?.takeIf { it.isNotBlank() }
                ?: ""
            val effectiveMentionOriginUuid = activeSummary?.originInstanceUuid?.takeIf { it.isNotBlank() }
                ?: activePendingDraft?.originInstanceUuid?.takeIf { it.isNotBlank() }
                ?: (connectionState.selectedHostScope as? AgentsHostFilterScope.LocalHost)?.id?.takeIf { it.isNotBlank() }

            // Loads what `@`, Files, Folders, and `/` show first, once the keyboard has settled.
            LaunchedEffect(
                isComposerInputFocused,
                resolvedIsCloud,
                connectionState.isConnected,
                effectiveMentionWorkspaceUri,
                effectiveMentionOriginUuid,
            ) {
                if (!isComposerInputFocused || resolvedIsCloud || !connectionState.isConnected) return@LaunchedEffect
                delay(COMPOSER_PREWARM_DELAY_MS)
                coordinator.prewarmComposerContext(
                    workspaceUri = effectiveMentionWorkspaceUri.takeIf { it.isNotBlank() },
                    isCloudSession = resolvedIsCloud,
                    instanceUuidOverride = effectiveMentionOriginUuid,
                )
            }

            LaunchedEffect(
                isChatSlashPopupOpen,
                resolvedIsCloud,
                connectionState.isConnected,
                activeCascadeId,
                effectiveMentionWorkspaceUri,
                effectiveMentionOriginUuid,
            ) {
                val wsUris = effectiveMentionWorkspaceUri.takeIf { it.isNotBlank() }?.let(::listOf).orEmpty()
                if (isChatSlashPopupOpen &&
                    !coordinator.isVerificationMode &&
                    !resolvedIsCloud &&
                    connectionState.isConnected &&
                    coordinator.needsSlashCommandsRefresh(
                        workspaceUris = wsUris,
                        instanceUuidOverride = effectiveMentionOriginUuid,
                    )
                ) {
                    try {
                        coordinator.refreshSlashCommands(
                            workspaceUris = wsUris,
                            cascadeId = activeCascadeId.takeIf {
                                it.isNotBlank() && !it.startsWith("cas-") && !it.startsWith("cascade-new-")
                            },
                            instanceUuidOverride = effectiveMentionOriginUuid,
                            force = false,
                            userInitiated = true,
                        )
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (_: Throwable) {
                    }
                }
            }

            LaunchedEffect(
                chatMentionContext?.query,
                effectiveMentionWorkspaceUri,
                resolvedIsCloud,
                effectiveMentionOriginUuid,
                mentionSearchRetryNonce,
            ) {
                val ctx = chatMentionContext
                if (ctx == null || resolvedIsCloud) {
                    isSearchingMentionHostFiles = false
                    mentionHostSearchResult = dev.antigravity.shared.model.WorkspaceFileSearchResult.empty
                    if (ctx == null || mentionBrowseFilter == dev.antigravity.shared.model.MentionBrowseCategory.PLUGINS) {
                        mentionBrowseFilter = null
                    }
                    return@LaunchedEffect
                }
                isSearchingMentionHostFiles = true
                val searchScope = effectiveMentionWorkspaceUri to effectiveMentionOriginUuid
                if (mentionSearchScope != searchScope) {
                    mentionSearchScope = searchScope
                    mentionHostSearchResult = dev.antigravity.shared.model.WorkspaceFileSearchResult.empty
                }
                mentionHostSearchResult = try {
                    coordinator.searchWorkspaceFilesForMentionWithProgress(
                        query = ctx.query,
                        workspaceUri = effectiveMentionWorkspaceUri.takeIf { it.isNotBlank() },
                        isCloudSession = resolvedIsCloud,
                        instanceUuidOverride = effectiveMentionOriginUuid,
                        previousFiles = mentionHostSearchResult.files,
                        typingDebounceMs = if (ctx.query.isEmpty()) 0L else 180L,
                        onPartialResult = { mentionHostSearchResult = it },
                    )
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (err: Throwable) {
                    dev.antigravity.shared.model.WorkspaceFileSearchResult(
                        files = mentionHostSearchResult.files,
                        errorMessage = dev.antigravity.shared.protocol.ProtocolCompatibilityEngine.formatUserFacingRpcError(err),
                    )
                }
                isSearchingMentionHostFiles = false
            }
            val chatMentionCandidates = remember(
                chatMentionContext,
                resolvedIsCloud,
                effectiveMentionWorkspaceUri,
                mentionHostSearchResult,
                mentionBrowseFilter,
                syncWorkspaces,
                settingsState.customizations,
                workspaceState.contextCandidates,
            ) {
                val ctx = chatMentionContext ?: return@remember emptyList()
                coordinator.filteredMentionCandidates(
                    query = ctx.query,
                    isCloudSession = resolvedIsCloud,
                    workspaceUri = effectiveMentionWorkspaceUri,
                    hostSearchFiles = mentionHostSearchResult.files,
                    activeCascadeId = activeCascadeId,
                    browseFilter = null,
                )
            }

            // Board 055: Dim transcript backdrop when docked approval command is expanded
            AnimatedVisibility(
                visible = isDockedApprovalExpanded,
                enter = fadeIn(animationSpec = AntigravityMotion.Sheet.scrimSpec(style.reducedMotion)),
                exit = fadeOut(animationSpec = AntigravityMotion.Sheet.scrimSpec(style.reducedMotion)),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Color.Black.copy(
                                alpha = if (colors.isDark) 0.45f else 0.22f,
                            ),
                        )
                        .testTag("chat-approval-expanded-scrim"),
                )
            }

            if (isChatAutocompleteOpen) {
                val chatPopupMaxHeight = (chatCanvasHeight - 16.dp).coerceAtLeast(120.dp)
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) {
                            if (isChatSlashPopupOpen) {
                                isSlashPopupDismissed = true
                                isSlashPopupForced = false
                            } else {
                                isMentionPopupDismissed = true
                            }
                        }
                        .testTag("chat-autocomplete-dismiss-backdrop"),
                )

                if (isChatSlashPopupOpen) {
                    val hasActiveChatSlashQuery = !isSlashPopupForced &&
                        !SlashCommandItem.activeSlashContext(localDraftText)?.query.isNullOrEmpty()
                    val canRetryChatSlash = !resolvedIsCloud &&
                        !coordinator.isVerificationMode &&
                        connectionState.isConnected &&
                        !settingsState.isRefreshingSlashCommands &&
                        (settingsState.liveSlashCommands.isNullOrEmpty() || coordinator.isLastSlashCommandsFetchIncomplete())
                    SlashCommandAutocompletePopup(
                        commands = chatSlashMatches,
                        projectName = displayHeaderProject,
                        maxHeight = chatPopupMaxHeight,
                        hasActiveQuery = hasActiveChatSlashQuery,
                        isLoading = !resolvedIsCloud && settingsState.isRefreshingSlashCommands,
                        onRetry = if (canRetryChatSlash) {
                            {
                                val wsUris = effectiveMentionWorkspaceUri.takeIf { it.isNotBlank() }?.let(::listOf).orEmpty()
                                val cleanCid = activeCascadeId.takeIf {
                                    it.isNotBlank() && !it.startsWith("cas-") && !it.startsWith("cascade-new-")
                                }
                                scope.launch {
                                    try {
                                        coordinator.refreshSlashCommands(
                                            workspaceUris = wsUris,
                                            cascadeId = cleanCid,
                                            instanceUuidOverride = effectiveMentionOriginUuid,
                                            force = true,
                                            userInitiated = true,
                                        )
                                    } catch (e: kotlinx.coroutines.CancellationException) {
                                        throw e
                                    } catch (_: Throwable) {
                                    }
                                }
                            }
                        } else {
                            null
                        },
                        onSelectCommand = { cmd ->
                            isSlashPopupForced = false
                            if (cmd.insertsDraftOnSelection || !handleChatClientSlashAction(cmd)) {
                                val updated = SlashCommandItem.applySelection(cmd, localDraftText)
                                localDraftText = updated
                                coordinator.chatStore.setDraftInputText(updated)
                            }
                        },
                        onTopCommandChanged = { topCmd ->
                            chatAutocompleteActionHolder.selectHighlighted = topCmd?.let { cmd ->
                                {
                                    isSlashPopupForced = false
                                    if (cmd.insertsDraftOnSelection || !handleChatClientSlashAction(cmd)) {
                                        val updated = SlashCommandItem.applySelection(cmd, localDraftText)
                                        localDraftText = updated
                                        coordinator.chatStore.setDraftInputText(updated)
                                    }
                                    true
                                }
                            }
                        },
                        onDismiss = {
                            isSlashPopupDismissed = true
                            isSlashPopupForced = false
                        },
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(horizontal = style.spacing.screenHorizontal, vertical = 8.dp),
                    )
                } else if (chatMentionContext != null) {
                    MentionAutocompletePopup(
                        query = chatMentionContext.query,
                        candidates = chatMentionCandidates,
                        isCloudSession = resolvedIsCloud,
                        isSearchingHostFiles = isSearchingMentionHostFiles,
                        hostSearchUnsupportedMessage = mentionHostSearchResult.unsupportedMessage,
                        hostSearchErrorMessage = mentionHostSearchResult.errorMessage,
                        hostDisplayName = cleanHostLabel,
                        maxHeight = chatPopupMaxHeight,
                        onRetryHostSearch = { mentionSearchRetryNonce += 1 },
                        onSelectCandidate = { candidate ->
                            val chip = dev.antigravity.shared.model.MentionContextEngine.toAttachmentChip(
                                candidate = candidate,
                                workspaceUri = effectiveMentionWorkspaceUri,
                            )
                            coordinator.workspaceStore.addComposerChip(chip)
                            val updated = dev.antigravity.shared.model.MentionContextEngine.applySelection(localDraftText)
                            localDraftText = updated
                            coordinator.chatStore.setDraftInputText(updated)
                        },
                        isGoogleDriveEnabled = isGoogleDriveEnabled,
                        onSelectGoogleDrive = {
                            if (isGoogleDriveEnabled) {
                                val base = dev.antigravity.shared.model.MentionContextEngine.applySelection(localDraftText)
                                val nextDraft = dev.antigravity.shared.model.MentionContextEngine.appendMentionTrigger(
                                    base,
                                    token = "@drive:",
                                )
                                localDraftText = nextDraft
                                coordinator.chatStore.setDraftInputText(nextDraft)
                                isMentionPopupDismissed = false
                            } else {
                                isMentionPopupDismissed = true
                                onOpenCustomizations()
                            }
                        },
                        onTopCandidateChanged = { topCandidate ->
                            chatAutocompleteActionHolder.selectHighlighted = topCandidate?.let { candidate ->
                                {
                                    val chip = dev.antigravity.shared.model.MentionContextEngine.toAttachmentChip(
                                        candidate = candidate,
                                        workspaceUri = effectiveMentionWorkspaceUri,
                                    )
                                    coordinator.workspaceStore.addComposerChip(chip)
                                    val updated = dev.antigravity.shared.model.MentionContextEngine.applySelection(localDraftText)
                                    localDraftText = updated
                                    coordinator.chatStore.setDraftInputText(updated)
                                    true
                                }
                            }
                        },
                        onDismiss = { isMentionPopupDismissed = true },
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(horizontal = style.spacing.screenHorizontal, vertical = 8.dp),
                    )
                }
            }
        }
    }

    pendingRevertStepIndex?.let { targetIndex ->
        var revertPreview by remember(activeCascadeId, targetIndex) { mutableStateOf<RevertPreviewResult?>(null) }
        var isLoadingRevertPreview by remember(activeCascadeId, targetIndex) { mutableStateOf(true) }
        LaunchedEffect(activeCascadeId, targetIndex) {
            isLoadingRevertPreview = true
            try {
                revertPreview = coordinator.fetchRevertPreviewForUserMessage(
                    cascadeId = activeCascadeId,
                    userStepIndex = targetIndex,
                    isCloudOverride = resolvedIsCloud,
                    instanceUuidOverride = activeSummary?.originInstanceUuid,
                )
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (t: Throwable) {
                revertPreview = RevertPreviewResult(
                    errorMessage = t.message,
                    supportsConversationOnly = true,
                    isDerivedLocally = true,
                )
            } finally {
                isLoadingRevertPreview = false
            }
        }
        val supportsConversationOnly = revertPreview?.supportsConversationOnly ?: true
        val effectiveConversationOnly = if (supportsConversationOnly) revertConversationOnlyPref else false

        PocketIonModalDialog(
            title = tr("Confirm Undo", "确认回退"),
            onDismiss = { pendingRevertStepIndex = null },
            dialogTestTag = "dialog-confirm-user-revert",
            actions = {
                PocketIonTextActionButton(
                    text = tr("Cancel", "取消"),
                    onClick = { pendingRevertStepIndex = null },
                    modifier = Modifier.testTag("btn-cancel-user-revert"),
                )
                PocketIonDestructiveButton(
                    text = tr("Revert", "回退"),
                    onClick = {
                        pendingRevertStepIndex = null
                        scope.launch(start = CoroutineStart.UNDISPATCHED) {
                            try {
                                coordinator.revertToUserMessage(
                                    cascadeId = activeCascadeId,
                                    userStepIndex = targetIndex,
                                    conversationOnly = effectiveConversationOnly,
                                    isCloudOverride = resolvedIsCloud,
                                    instanceUuidOverride = activeSummary?.originInstanceUuid,
                                    longTextLimit = longTextLineLimit,
                                )
                            } catch (e: kotlinx.coroutines.CancellationException) {
                                throw e
                            } catch (_: Throwable) {
                                // Error surfaced via chatStore.stepLoadErrorText
                            }
                        }
                    },
                    size = PocketIonButtonSize.SMALL_40,
                    modifier = Modifier.testTag("btn-confirm-user-revert"),
                )
            },
        ) {
            Text(
                text = if (effectiveConversationOnly) {
                    tr(
                        "Rewinds conversation only and keeps workspace files as-is.",
                        "仅回退对话记录，保留当前工作区文件。",
                    )
                } else {
                    tr(
                        "Removes this message and later steps, and restores it to the input box.",
                        "移除此消息及后续步骤，并将原消息回填到输入框。",
                    )
                },
                style = style.typography.bodyMedium,
                color = colors.inkBody,
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(style.radii.md12))
                    .background(colors.surfaceElevated)
                    .border(1.dp, colors.cardBorder, RoundedCornerShape(style.radii.md12))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(
                        text = tr("Revert file changes", "同时还原文件改动"),
                        style = style.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                        color = colors.inkReading,
                    )
                    if (!supportsConversationOnly) {
                        Text(
                            text = tr(
                                "Conversation-only undo requires Antigravity Desktop 2.15+.",
                                "仅回退对话需要 Antigravity Desktop 2.15 及以上版本。",
                            ),
                            style = style.typography.secondary,
                            color = colors.inkMuted,
                        )
                    }
                }
                PocketIonSwitch(
                    checked = !effectiveConversationOnly,
                    onCheckedChange = { revertFiles ->
                        if (supportsConversationOnly) {
                            revertConversationOnlyPref = !revertFiles
                        }
                    },
                    enabled = supportsConversationOnly,
                    modifier = Modifier.testTag("toggle-revert-files"),
                )
            }

            Column(
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .alpha(if (effectiveConversationOnly) 0.45f else 1f),
            ) {
                if (isLoadingRevertPreview) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        PocketIonBrandRingSpinner(size = 14.dp)
                        Text(
                            text = tr("Checking affected files…", "正在检查受影响的文件…"),
                            style = style.typography.secondary,
                            color = colors.inkMuted,
                        )
                    }
                } else {
                    val preview = revertPreview
                    val errMsg = preview?.errorMessage?.trim().orEmpty()
                    val hasPreviewError = errMsg.isNotEmpty()
                    if (hasPreviewError) {
                        Text(
                            text = errMsg,
                            style = style.typography.secondary,
                            color = colors.slotAmberText,
                        )
                    }
                    val files = preview?.files.orEmpty()
                    if (files.isEmpty()) {
                        if (!hasPreviewError) {
                            Text(
                                text = tr(
                                    "No workspace file changes to revert.",
                                    "本次回退不涉及工作区文件改动。",
                                ),
                                style = style.typography.secondary,
                                color = colors.inkMuted,
                            )
                        }
                    } else {
                        Text(
                            text = tr("Affected files (${files.size})", "受影响的文件（${files.size}）"),
                            style = style.typography.secondary.copy(fontWeight = FontWeight.Medium),
                            color = colors.inkSecondary,
                        )
                        Column(
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 150.dp)
                                .verticalScroll(rememberScrollState()),
                        ) {
                            files.forEach { file ->
                                val badgeSlot = when (file.actionType) {
                                    RevertCodeActionType.CREATE -> PocketIonAccentSlot.EMERALD
                                    RevertCodeActionType.DELETE -> PocketIonAccentSlot.CORAL
                                    RevertCodeActionType.MODIFY, RevertCodeActionType.UNSPECIFIED -> PocketIonAccentSlot.ION_BLUE
                                }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(colors.surfaceElevated)
                                        .padding(horizontal = 10.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    AntigravityFileIcon(
                                        path = file.displayPath,
                                        size = 18.dp,
                                    )
                                    Text(
                                        text = file.displayPath,
                                        style = style.typography.mono.copy(fontWeight = FontWeight.Medium),
                                        color = colors.inkReading,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    if (file.additions > 0 || file.deletions > 0) {
                                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                            if (file.additions > 0) {
                                                Text(
                                                    text = "+${file.additions}",
                                                    style = style.typography.mono12,
                                                    color = colors.diffAdditionText,
                                                )
                                            }
                                            if (file.deletions > 0) {
                                                Text(
                                                    text = "\u2212${file.deletions}",
                                                    style = style.typography.mono12,
                                                    color = colors.diffDeletionText,
                                                )
                                            }
                                        }
                                    }
                                    Text(
                                        text = file.actionType.localizedBadge(lang),
                                        style = style.typography.labelSmall,
                                        color = badgeSlot.textColor(colors),
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .background(badgeSlot.androidIconBoxFill(colors))
                                            .padding(horizontal = 7.dp, vertical = 2.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (isDeleteDialogVisible && activeCascadeId.isNotBlank()) {
        PocketIonConfirmDialog(
            title = tr("Delete conversation?", "删除此会话？"),
            message = tr(
                "This conversation will be permanently deleted.",
                "此会话将被永久删除，无法恢复。",
            ),
            confirmText = tr("Delete", "删除"),
            cancelText = tr("Cancel", "取消"),
            isDestructive = true,
            onDismiss = { isDeleteDialogVisible = false },
            onConfirm = {
                isDeleteDialogVisible = false
                coordinator.deleteConversation(activeCascadeId)
                onBack()
            },
            dialogTestTag = "dialog-delete-conversation",
        )
    }

    if (isRenameDialogVisible && activeCascadeId.isNotBlank()) {
        val trimmedDraft = renameDraftTitle.trim()
        PocketIonModalDialog(
            title = tr("Rename conversation", "重命名会话"),
            onDismiss = { isRenameDialogVisible = false },
            dialogTestTag = "dialog-rename-conversation",
            actions = {
                PocketIonTextActionButton(
                    text = tr("Cancel", "取消"),
                    onClick = { isRenameDialogVisible = false },
                    modifier = Modifier.testTag("chat-rename-dialog-cancel"),
                )
                PocketIonPrimaryButton(
                    text = tr("Save", "保存"),
                    enabled = trimmedDraft.isNotEmpty(),
                    size = PocketIonButtonSize.SMALL_40,
                    onClick = {
                        coordinator.renameConversation(activeCascadeId, trimmedDraft)
                        isRenameDialogVisible = false
                    },
                    modifier = Modifier.testTag("chat-rename-dialog-save"),
                )
            },
        ) {
            OutlinedTextField(
                value = renameDraftTitle,
                onValueChange = { renameDraftTitle = it },
                singleLine = true,
                placeholder = {
                    Text(
                        text = tr("Conversation name", "会话名称"),
                        color = colors.inkMuted,
                    )
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("chat-rename-dialog-input"),
                shape = RoundedCornerShape(style.radii.md12),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = colors.surfaceWell,
                    unfocusedContainerColor = colors.surfaceWell,
                    focusedBorderColor = colors.slotIonBlue,
                    unfocusedBorderColor = colors.cardBorder,
                    focusedTextColor = colors.inkReading,
                    unfocusedTextColor = colors.inkReading,
                    cursorColor = colors.slotIonBlue,
                ),
            )
        }
    }

    approvalCommandDetailPreview?.let { preview ->
        ApprovalCommandDetailBottomSheet(
            preview = preview,
            onDismiss = { approvalCommandDetailPreview = null },
        )
    }

    fullScreenCommandOutputPreview?.let { preview ->
        ApprovalCommandDetailBottomSheet(
            preview = ApprovalCommandDetailPreview.fromCommandOutput(preview = preview),
            onDismiss = { fullScreenCommandOutputPreview = null },
        )
    }

    if (isFeedbackSheetOpen) {
        val lastErrCode by coordinator.lastRecordedErrorCode.collectAsStateWithLifecycle()
        val lastErrTs by coordinator.lastRecordedErrorEpochMs.collectAsStateWithLifecycle()
        val activeHost = connectionState.activeHost
        val connLabel = when {
            !connectionState.hasPairedBackend -> "Offline"
            activeHost?.channel == RemoteConnectionChannel.CLOUD_RELAY -> "Cloud relay"
            else -> "LAN"
        }
        val relTime = lastErrTs?.let { ts ->
            val sec = ((dev.antigravity.shared.protocol.currentTimeMillis() - ts) / 1000L).coerceAtLeast(0L)
            when {
                sec < 60L -> "${sec}s ago"
                sec < 3600L -> "${sec / 60L}m ago"
                else -> "${sec / 3600L}h ago"
            }
        }
        val feedbackUriHandler = androidx.compose.ui.platform.LocalUriHandler.current
        dev.antigravity.android.ui.feedback.FeedbackIssueSheet(
            environment = dev.antigravity.shared.model.FeedbackEnvironmentSnapshot(
                deviceModel = android.os.Build.MODEL ?: "Android",
                osVersion = "Android ${android.os.Build.VERSION.RELEASE ?: ""}".trim(),
                appVersion = dev.antigravity.android.BuildConfig.VERSION_NAME,
                appBuild = dev.antigravity.android.BuildConfig.VERSION_CODE.toString(),
                desktopVersion = activeHost?.version,
                connectionLabel = connLabel,
                lastErrorCode = lastErrCode,
                lastErrorRelativeTime = relTime,
            ),
            initialTitle = feedbackInitialTitle,
            onCompleted = { outcome ->
                localDraftText = ""
                hasPendingLocalDraftEdit = false
                coordinator.chatStore.setDraftInputText("")
                when (outcome) {
                    is dev.antigravity.shared.model.FeedbackSubmissionOutcome.Posted -> {
                        coordinator.postActionFeedback(
                            dev.antigravity.shared.model.ActionFeedback.feedbackPosted(
                                id = "feedback-posted-${outcome.issue.number}",
                                issueNumber = outcome.issue.number,
                            ),
                        ) {
                            runCatching { feedbackUriHandler.openUri(outcome.issue.htmlUrl) }
                        }
                    }
                    is dev.antigravity.shared.model.FeedbackSubmissionOutcome.OpenedInBrowser -> {
                        if (outcome.bodyCopiedSeparately) {
                            coordinator.postActionFeedback(
                                dev.antigravity.shared.model.ActionFeedback.feedbackBodyCopied(
                                    id = "feedback-body-copied",
                                ),
                            )
                        }
                    }
                }
            },
            onDismiss = {
                isFeedbackSheetOpen = false
            },
        )
    }

    if (showCompatGuideSheet) {
        val compatSheetAssessment = remember(
            connectionState.activeHost?.version,
            connectionState.activeHost?.isOnline,
            connectionState.isConnected,
            chatState.stepLoadErrorText,
        ) {
            DesktopVersionCompatibilityEvaluator.evaluate(
                serverVersion = connectionState.activeHost?.version,
                isHostOffline = !(connectionState.activeHost?.isOnline ?: false) && !connectionState.isConnected,
                recentProtocolError = chatState.stepLoadErrorText,
            )
        }
        DesktopCompatUpdateGuideSheet(
            assessment = compatSheetAssessment,
            hostName = connectionState.activeHost?.hostname?.takeIf { it.isNotBlank() } ?: tr("Desktop", "桌面端"),
            appVersion = BuildConfig.VERSION_NAME,
            lang = LocalAppLanguage.current,
            onDismiss = { showCompatGuideSheet = false },
            onRetryCheck = {
                scope.launch { coordinator.reconnectNow() }
            },
        )
    }
    }
    activeLongTextPresentation?.let { presentation ->
        LongTextViewerOverlay(
            presentation = presentation,
            onDismiss = { activeLongTextPresentation = null },
        )
    }
    activeComposerPastedTextChip?.let { chip ->
        val decoded = chip.decodedPastedText().orEmpty()
        val card = dev.antigravity.shared.model.LongTextCard(
            index = 0,
            text = decoded,
            title = chip.label,
            size = dev.antigravity.shared.model.LongText.size(decoded, lineThreshold = longTextLineLimit),
            layout = dev.antigravity.shared.model.LongText.layout(decoded, monoLineThreshold = longTextLineLimit),
        )
        LongTextViewerOverlay(
            presentation = LongTextViewerPresentation(
                sourceId = "composer-paste-${chip.id}",
                card = card,
            ),
            onDismiss = { activeComposerPastedTextChip = null },
            onEdit = {
                coordinator.workspaceStore.removeComposerChip(chip.id)
                val existing = localDraftText
                val updated = if (existing.isEmpty()) {
                    decoded
                } else {
                    "$decoded\n\n$existing"
                }
                localDraftText = updated
                coordinator.chatStore.setDraftInputText(updated)
                activeComposerPastedTextChip = null
            },
        )
    }
    }
}


@Composable
private fun DraftTargetSelectorBar(
    draft: PendingDraftConversation,
    selectableProjects: List<ProjectWorkspace>,
    pairedLocalHosts: List<RemoteHostInstance>,
    activeHostDisplayName: String,
    isTargetHostOnline: Boolean,
    hostStatus: (String, String) -> HostBusinessSyncState,
    fallbackId: String,
    onSelectProject: (String) -> Unit,
    onSelectHost: (RemoteHostInstance) -> Unit,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val isNoProject = dev.antigravity.shared.model.AntigravityCloudDetector.isNoProjectSlug(draft.projectId)
    val localizedNoProject = tr("No Project", "无项目")
    val currentProjectLabel = if (isNoProject) {
        localizedNoProject
    } else {
        dev.antigravity.shared.model.AntigravityCloudDetector.stripProjectScopePrefix(draft.projectName)
    }
    var projectMenuExpanded by remember { mutableStateOf(false) }
    var hostMenuExpanded by remember { mutableStateOf(false) }

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box {
            Surface(
                onClick = { projectMenuExpanded = true },
                shape = CircleShape,
                color = colors.surfaceElevated,
                border = BorderStroke(1.dp, colors.cardBorder),
                modifier = Modifier.testTag("draft-project-selector"),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = currentProjectLabel,
                        style = MaterialTheme.typography.labelMedium.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium),
                        color = colors.inkReading,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Icon(
                        imageVector = LineGlyphs.ChevronDown,
                        contentDescription = null,
                        tint = colors.inkSecondary,
                        modifier = Modifier.size(14.dp),
                    )
                }
            }
            DropdownMenu(
                expanded = projectMenuExpanded,
                onDismissRequest = { projectMenuExpanded = false },
                containerColor = colors.surfaceMenu,
            ) {
                DropdownMenuItem(
                    text = { Text(localizedNoProject, color = colors.inkReading) },
                    trailingIcon = {
                        if (isNoProject) {
                            Icon(Icons.Rounded.Check, contentDescription = null, tint = colors.accentPeriwinkle)
                        }
                    },
                    onClick = {
                        projectMenuExpanded = false
                        onSelectProject(dev.antigravity.shared.model.AntigravityCloudDetector.NO_PROJECT_DISPLAY_NAME)
                    },
                )
                if (selectableProjects.isNotEmpty()) {
                    HorizontalDivider(color = colors.subtleDivider)
                    selectableProjects.forEach { proj ->
                        val isChosen = !isNoProject && (draft.projectId == proj.id || draft.projectName == proj.name)
                        DropdownMenuItem(
                            text = { Text(proj.name, color = colors.inkReading) },
                            trailingIcon = {
                                if (isChosen) {
                                    Icon(Icons.Rounded.Check, contentDescription = null, tint = colors.accentPeriwinkle)
                                }
                            },
                            onClick = {
                                projectMenuExpanded = false
                                onSelectProject(proj.id)
                            },
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.weight(1f))

        val canSwitchHosts = pairedLocalHosts.size > 1
        val dotColor = hostStatus(draft.originInstanceUuid ?: fallbackId, activeHostDisplayName).hostStatusSlot().fillColor(colors)
        Box {
            Surface(
                onClick = {
                    if (canSwitchHosts) {
                        hostMenuExpanded = true
                    }
                },
                enabled = canSwitchHosts,
                shape = CircleShape,
                color = colors.surfaceElevated,
                border = BorderStroke(
                    1.dp,
                    if (isTargetHostOnline) colors.cardBorder else colors.statusError.copy(alpha = 0.36f),
                ),
                modifier = Modifier.testTag("draft-host-selector"),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(dotColor),
                    )
                    Icon(
                        imageVector = SolidGlyphs.Laptop,
                        contentDescription = null,
                        tint = if (isTargetHostOnline) colors.inkSecondary else colors.statusError,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = activeHostDisplayName,
                        style = MaterialTheme.typography.labelMedium.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium),
                        color = if (isTargetHostOnline) colors.inkReading else colors.statusError,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (canSwitchHosts) {
                        Icon(
                            imageVector = LineGlyphs.ChevronDown,
                            contentDescription = tr("Switch target device", "切换目标设备"),
                            tint = colors.inkSecondary,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                }
            }

            if (canSwitchHosts) {
                DropdownMenu(
                    expanded = hostMenuExpanded,
                    onDismissRequest = { hostMenuExpanded = false },
                    containerColor = colors.surfaceMenu,
                ) {
                    pairedLocalHosts.forEach { host ->
                        val isSelected = draft.originInstanceUuid == host.instanceId ||
                            (draft.originInstanceUuid.isNullOrBlank() && host.hostname == activeHostDisplayName)
                        val status = hostStatus(host.instanceId, host.hostname)
                        val hostOnline = status != HostBusinessSyncState.UNAVAILABLE
                        DropdownMenuItem(
                            text = {
                                Column {
                                    Text(
                                        text = host.hostname,
                                        color = colors.inkReading,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = status.hostStatusText(LocalAppLanguage.current),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = status.hostStatusSlot().fillColor(colors),
                                    )
                                }
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = SolidGlyphs.Laptop,
                                    contentDescription = null,
                                    tint = if (hostOnline) colors.inkSecondary else colors.inkMuted,
                                )
                            },
                            trailingIcon = {
                                if (isSelected) {
                                    Icon(Icons.Rounded.Check, contentDescription = null, tint = colors.accentPeriwinkle)
                                }
                            },
                            onClick = {
                                hostMenuExpanded = false
                                onSelectHost(host)
                            },
                            modifier = Modifier.testTag("draft-host-option-${host.instanceId}"),
                        )
                    }
                }
            }
        }
    }
}

/**
 * Boards 002, 051, 057, 058, 059, 060, 065, 158, 159:
 * Android 16 Material 3 Expressive 3-Stage 2-Piece Chat Composer:
 * - Voice Active (`060`/`159`): Full-width `r28` [VoiceComposerInputCard] (`2dp slotIonBlue`
 *   border, confirmed + tentative live transcript, borderless `×` Cancel, `slotIonBlue` waveform,
 *   mono `0:07` timer, single `48×48dp r16` Stop-to-edit button — NEVER auto-sends).
 * - Typing / Idle / Running / Offline (`002`, `051`, `057`, `058`, `059`, `065`, `158`):
 *   - Left flex-1 `r28` `surfacePopover` card (`2dp slotIonBlue` border when focused/typing,
 *     `1dp cardBorder` when idle, zero Model/Permissions pills).
 *   - Persistent `BasicTextField` (never unmounts between collapsed & expanded so IME & CJK
 *     composition never drop).
 *   - Right sibling `48×48dp` rounded-square action button (`16dp -> 12dp` M3 press morph):
 *     - Stop (`surfacePopover` + `14×14dp r4` Coral square) when running & empty.
 *     - Send (`monochromeCtaBackground` + `ArrowUpward` / `Bolt`) with long-press opening
 *       Board 057 `"Send while running"` `260dp r16` floating menu (`Queue`, `Steer now`,
 *       `Stop & send now`).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChatComposerCard(
    draftText: String,
    onDraftChange: (String) -> Unit,
    chips: List<ComposerAttachmentChip>,
    onRemoveChip: (String) -> Unit,
    onAddPastedTextChip: (ComposerAttachmentChip) -> Unit = {},
    onOpenPastedText: (ComposerAttachmentChip) -> Unit = {},
    workflowCommand: String? = null,
    onRemoveWorkflowCommand: () -> Unit = {},
    isSendBlocked: Boolean = false,
    isHostOffline: Boolean = false,
    permissionPreset: AgentPermissionPreset,
    modelPillParts: ComposerModelPillParts = ComposerModelPillParts(name = "Gemini 4 Neon", effort = "High"),
    voiceController: VoiceDictationController,
    voiceContextHint: String? = null,
    isCascadeStreaming: Boolean = false,
    isMidTurnStreaming: Boolean = false,
    isWaitingForApproval: Boolean = false,
    isWaitingForQuestion: Boolean = false,
    isExistingChat: Boolean = true,
    isEditingQueuedMessage: Boolean = false,
    onCancelQueuedEdit: () -> Unit = {},
    onConfirmQueuedEdit: () -> Unit = {},
    onAddContext: () -> Unit,
    onOpenModelAndMode: () -> Unit = {},
    onOpenVoice: () -> Unit,
    onStop: () -> Unit = {},
    onSendWithStrategy: (MessageDeliveryStrategy?) -> Unit,
    onSelectHighlightedAutocomplete: (() -> Boolean)? = null,
    onInputFocusChanged: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val appLanguage = LocalAppLanguage.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val view = LocalView.current
    val composerScope = rememberCoroutineScope()
    val inputFocusRequester = remember { FocusRequester() }

    val isVoiceRecording = voiceController.isRecording
    val isVoiceStarting = voiceController.isStarting
    val isVoiceFinishing = voiceController.isFinishingForSend
    val isVoiceToolbarActive = voiceController.isVoiceSessionUiActive
    val voiceErrorMessage = voiceController.errorMessage

    var editHandoffHighlight by remember { mutableStateOf(false) }
    var isInputFocused by remember { mutableStateOf(false) }
    var chatVoiceMenuExpanded by remember { mutableStateOf(false) }

    // Board 060/159: Inline 2-row voice recording card replaces text composer during live dictation
    if (isVoiceToolbarActive) {
        VoiceComposerInputCard(
            preDictationPrefix = voiceController.preDictationDraftPrefix,
            confirmedTranscript = voiceController.confirmedTranscript,
            tentativeTranscript = voiceController.tentativeTranscript,
            fallbackDraftText = draftText,
            startedElapsedMs = voiceController.recordingStartedElapsedMs,
            samples = voiceController.waveformSamples,
            feed = voiceController.waveformFeed,
            isStarting = isVoiceStarting,
            isRecording = isVoiceRecording,
            isFinishingForSend = isVoiceFinishing,
            onCancel = {
                view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                voiceController.cancelRecordingAndRestoreDraft()
            },
            onStopToEdit = {
                view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                voiceController.stopRecordingAndKeepDraft()
                if (draftText.isNotBlank() || voiceController.confirmedTranscript.isNotBlank()) {
                    composerScope.launch {
                        editHandoffHighlight = true
                        delay(260L)
                        editHandoffHighlight = false
                    }
                }
            },
            modifier = modifier,
        )
        return
    }

    val hasContent = draftText.isNotBlank() || chips.isNotEmpty() || !workflowCommand.isNullOrBlank()
    val isComposerExpanded = isEditingQueuedMessage || isComposerExpandedState(
        isInputFocused = isInputFocused,
        draftText = draftText,
        hasAttachments = chips.isNotEmpty(),
        workflowCommand = workflowCommand,
    )
    val showStopAction = !isEditingQueuedMessage && !hasContent && isCascadeStreaming && !isSendBlocked
    val showExternalActionButton = isEditingQueuedMessage || hasContent || showStopAction
    val expandedToolbarAlphaState = animateFloatAsState(
        targetValue = if (isComposerExpanded) 1f else 0f,
        animationSpec = AntigravityMotion.Composer.toolbarFadeSpec(
            expanding = isComposerExpanded,
            reducedMotion = style.reducedMotion,
        ),
        label = "chat-composer-toolbar-alpha",
    )

    val editHighlightBgState = animateColorAsState(
        targetValue = if (editHandoffHighlight) {
            colors.slotIonBlue.copy(alpha = 0.14f)
        } else {
            Color.Transparent
        },
        animationSpec = tween(durationMillis = if (editHandoffHighlight) 160 else 300),
        label = "chat-voice-edit-handoff",
    )
    val borderColor by animateColorAsState(
        targetValue = if (isComposerExpanded) colors.slotIonBlue else colors.slotIonBlue.copy(alpha = 0f),
        animationSpec = tween(durationMillis = 160),
        label = "chat-composer-border",
    )
    val borderWidth by animateDpAsState(
        targetValue = if (isComposerExpanded) 2.dp else 1.dp,
        animationSpec = tween(durationMillis = 160),
        label = "chat-composer-border-width",
    )
    val shellShape = RoundedCornerShape(style.radii.xxl28)

    val placeholderText = resolveComposerPlaceholder(
        isRunning = isCascadeStreaming,
        isWaitingForApproval = isWaitingForApproval,
        isWaitingForQuestion = isWaitingForQuestion,
        isExistingChat = isExistingChat,
        isHostOffline = isHostOffline,
        isEditingQueuedMessage = isEditingQueuedMessage,
    )

    val chatSlashVisual = remember(colors.slotIonBlue) {
        SlashCommandHighlightVisualTransformation(
            accentColor = colors.slotIonBlue,
            chipBgColor = colors.slotIonBlue.copy(alpha = 0.14f),
            highlightMentions = true,
        )
    }

    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // Left flex-1 Input Container (r28 surfacePopover, 2dp slotIonBlue focus border)
        Surface(
            modifier = Modifier
                .weight(1f)
                .pointerInput(Unit) {
                    detectTapGestures {
                        runCatching { inputFocusRequester.requestFocus() }
                        keyboardController?.show()
                    }
                }
                .animateContentSize(
                    animationSpec = AntigravityMotion.Composer.heightSpec(style.reducedMotion),
                )
                .testTag("chat-composer-shell"),
            shape = shellShape,
            color = colors.surfacePopover,
            border = BorderStroke(borderWidth, borderColor),
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                if (isEditingQueuedMessage) {
                    V3EditingQueuedMessageBar(onCancel = onCancelQueuedEdit)
                }

                // Attached File / Folder / Media Chips Row (Board 057: 32dp r8 MIT-icon mono chips)
                if (chips.isNotEmpty()) {
                    ComposerAttachmentsStrip(
                        chips = chips,
                        onRemoveChip = onRemoveChip,
                        onOpenPastedText = onOpenPastedText,
                        modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 10.dp),
                    )
                }

                // Active Workflow Command Chip (e.g. `/automation` or `/browser`)
                val cleanWorkflow = workflowCommand?.trim().orEmpty()
                if (cleanWorkflow.isNotEmpty()) {
                    val workflowName = cleanWorkflow.removePrefix("/")
                    val workflowDisplay = "/$workflowName"
                    val slashPalette = resolvePromptCapsuleColors(PromptCapsuleKind.SLASH_COMMAND, colors)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 12.dp, end = 12.dp, top = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Surface(
                            onClick = onRemoveWorkflowCommand,
                            shape = RoundedCornerShape(style.radii.chip),
                            color = slashPalette.fill,
                            border = BorderStroke(0.9.dp, slashPalette.border),
                            modifier = Modifier
                                .height(32.dp)
                                .testTag("composer-workflow-chip"),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                Icon(
                                    imageVector = when (workflowName.lowercase()) {
                                        "automation" -> SolidGlyphs.Clock
                                        "browser" -> Icons.Rounded.Public
                                        else -> SolidGlyphs.Sparkle
                                    },
                                    contentDescription = null,
                                    tint = slashPalette.iconTint,
                                    modifier = Modifier.size(14.dp),
                                )
                                Text(
                                    text = workflowDisplay,
                                    style = style.typography.mono.copy(fontWeight = FontWeight.SemiBold),
                                    color = slashPalette.foreground,
                                )
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = tr("Remove workflow", "移除工作流"),
                                    tint = slashPalette.foreground.copy(alpha = 0.78f),
                                    modifier = Modifier.size(14.dp),
                                )
                            }
                        }
                    }
                }

                if (!voiceErrorMessage.isNullOrBlank()) {
                    Text(
                        text = voiceErrorMessage,
                        style = style.typography.labelMedium,
                        color = colors.slotAmberText,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 16.dp, top = 8.dp)
                            .clickable(onClick = { voiceController.clearError() })
                            .testTag("composer-voice-error"),
                    )
                }

                // Single Persistent Input Row (BasicTextField never unmounts across collapsed <-> expanded)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = if (isComposerExpanded) 32.dp else 56.dp)
                        .padding(
                            start = if (isComposerExpanded) 18.dp else 4.dp,
                            end = if (isComposerExpanded) 18.dp else 4.dp,
                            top = if (isComposerExpanded) 12.dp else 0.dp,
                            bottom = if (isComposerExpanded) 4.dp else 0.dp,
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (!isComposerExpanded) {
                        Box(
                            modifier = Modifier
                                .size(style.metrics.minTouchTarget)
                                .clip(CircleShape)
                                .clickable(
                                    role = Role.Button,
                                    onClickLabel = tr("Add context", "添加上下文"),
                                    onClick = onAddContext,
                                )
                                .testTag("composer-btn-add-context"),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = LineGlyphs.Plus,
                                contentDescription = tr("Add context", "添加上下文"),
                                tint = colors.inkReading,
                                modifier = Modifier.size(style.iconSizes.composer),
                            )
                            if (permissionPreset == AgentPermissionPreset.TURBO) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(top = 11.dp, end = 11.dp)
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(colors.slotAmber),
                                )
                            }
                        }
                    }

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(style.radii.sm8))
                            .drawBehind { drawRect(editHighlightBgState.value) }
                            .padding(vertical = if (isComposerExpanded) 2.dp else 0.dp),
                        contentAlignment = if (isComposerExpanded) Alignment.TopStart else Alignment.CenterStart,
                    ) {
                        val inputMinHeight = if (isComposerExpanded) 28.dp else 40.dp
                        val composerLongTextLimit = LongTextDeviceThreshold.rememberLimit()
                        var chatFieldValue by remember {
                            mutableStateOf(
                                TextFieldValue(
                                    text = draftText,
                                    selection = TextRange(draftText.length),
                                ),
                                policy = neverEqualPolicy(),
                            )
                        }
                        val resolvedChatFieldValue = if (chatFieldValue.text == draftText) {
                            chatFieldValue
                        } else {
                            TextFieldValue(
                                text = draftText,
                                selection = TextRange(draftText.length),
                            )
                        }
                        SideEffect {
                            if (chatFieldValue.text != draftText) {
                                chatFieldValue = resolvedChatFieldValue
                            }
                        }
                        BasicTextField(
                            value = resolvedChatFieldValue,
                            onValueChange = { nextFieldValue ->
                                val updated = nextFieldValue.text
                                if (dev.antigravity.shared.model.MentionContextEngine.isAutocompleteReturnInsertion(
                                        previous = draftText,
                                        updated = updated,
                                    ) &&
                                    onSelectHighlightedAutocomplete?.invoke() == true
                                ) {
                                    return@BasicTextField
                                }
                                val extraction = dev.antigravity.shared.model.LongText.extractLongPaste(
                                    previous = draftText,
                                    updated = updated,
                                    columns = dev.antigravity.shared.model.LongText.DEFAULT_COLUMNS,
                                    limit = composerLongTextLimit,
                                )
                                if (extraction != null) {
                                    onAddPastedTextChip(
                                        ComposerAttachmentChip.pastedText(
                                            id = "pasted-${System.nanoTime()}",
                                            text = extraction.card.text,
                                        ),
                                    )
                                    val clampedCursor = extraction.cursorOffset.coerceIn(0, extraction.remainingText.length)
                                    chatFieldValue = TextFieldValue(
                                        text = extraction.remainingText,
                                        selection = TextRange(clampedCursor),
                                    )
                                    onDraftChange(extraction.remainingText)
                                    return@BasicTextField
                                }
                                chatFieldValue = nextFieldValue
                                onDraftChange(updated)
                            },
                            textStyle = style.typography.bodyLarge.copy(color = colors.inkReading),
                            visualTransformation = chatSlashVisual,
                            cursorBrush = SolidColor(colors.slotIonBlue),
                            maxLines = 6,
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = inputMinHeight)
                                .focusRequester(inputFocusRequester)
                                .onFocusChanged {
                                    isInputFocused = it.isFocused
                                    onInputFocusChanged(it.isFocused)
                                }
                                .onPreviewKeyEvent { keyEvent ->
                                    if (keyEvent.type == KeyEventType.KeyDown &&
                                        (keyEvent.key == Key.Enter || keyEvent.key == Key.NumPadEnter) &&
                                        onSelectHighlightedAutocomplete?.invoke() == true
                                    ) {
                                        true
                                    } else {
                                        false
                                    }
                                }
                                .testTag("composer-text-input"),
                            decorationBox = { innerTextField ->
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .defaultMinSize(minHeight = inputMinHeight),
                                    contentAlignment = if (isComposerExpanded) Alignment.TopStart else Alignment.CenterStart,
                                ) {
                                    if (draftText.isEmpty()) {
                                        Text(
                                            text = placeholderText,
                                            style = style.typography.bodyLarge,
                                            color = colors.inkMuted,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    innerTextField()
                                }
                            },
                        )
                    }

                    // Collapsed empty idle composer: inline 48dp Mic on right inside capsule (Stop replaces it while running)
                    if (!isComposerExpanded && !hasContent && !showStopAction) {
                        Box {
                            Box(
                                modifier = Modifier
                                    .size(style.metrics.minTouchTarget)
                                    .clip(CircleShape)
                                    .combinedClickable(
                                        role = Role.Button,
                                        onClickLabel = tr("Dictate message", "语音听写"),
                                        onClick = {
                                            view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                                            onOpenVoice()
                                        },
                                        onLongClick = { chatVoiceMenuExpanded = true },
                                    )
                                    .testTag("composer-btn-voice"),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = LineGlyphs.Mic,
                                    contentDescription = tr("Dictate message", "语音听写"),
                                    tint = colors.inkSecondary,
                                    modifier = Modifier.size(style.iconSizes.composer),
                                )
                            }
                            VoiceLanguageDropdownMenu(
                                expanded = chatVoiceMenuExpanded,
                                selectedLanguage = voiceController.preferredLanguage,
                                onDismiss = { chatVoiceMenuExpanded = false },
                                onSelect = { chosen ->
                                    chatVoiceMenuExpanded = false
                                    voiceController.selectLanguage(
                                        language = chosen,
                                        appLanguage = appLanguage,
                                        existingDraft = draftText,
                                        contextTextHint = voiceContextHint,
                                        onDraftUpdated = onDraftChange,
                                    )
                                },
                            )
                        }
                    }
                }

                // Expanded bottom 48dp action row (`+ · ModelChip · Spacer · Mic` when idle & empty)
                if (isComposerExpanded) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 4.dp, end = 4.dp, bottom = 4.dp)
                            .height(style.metrics.minTouchTarget)
                            .graphicsLayer { alpha = expandedToolbarAlphaState.value },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(style.metrics.minTouchTarget)
                                .clip(CircleShape)
                                .clickable(
                                    role = Role.Button,
                                    onClickLabel = tr("Add context and permissions", "添加上下文与权限"),
                                    onClick = onAddContext,
                                )
                                .testTag("composer-btn-add-context"),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = LineGlyphs.Plus,
                                contentDescription = tr("Add context and permissions", "添加上下文与权限"),
                                tint = colors.inkReading,
                                modifier = Modifier.size(style.iconSizes.composer),
                            )
                            if (permissionPreset == AgentPermissionPreset.TURBO) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(top = 11.dp, end = 11.dp)
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(colors.slotAmber),
                                )
                            }
                        }

                        Box(
                            modifier = Modifier.weight(1f),
                            contentAlignment = Alignment.CenterStart,
                        ) {
                            ComposerModelAssistChip(
                                parts = modelPillParts,
                                onClick = {
                                    keyboardController?.hide()
                                    focusManager.clearFocus()
                                    onOpenModelAndMode()
                                },
                                modifier = Modifier.testTag("composer-btn-model"),
                            )
                        }

                        if (!showStopAction) {
                            Box {
                                Box(
                                    modifier = Modifier
                                        .size(style.metrics.minTouchTarget)
                                        .clip(CircleShape)
                                        .combinedClickable(
                                            role = Role.Button,
                                            onClickLabel = tr("Dictate message", "语音听写"),
                                            onClick = {
                                                view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                                                onOpenVoice()
                                            },
                                            onLongClick = { chatVoiceMenuExpanded = true },
                                        )
                                        .testTag("composer-btn-voice"),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = LineGlyphs.Mic,
                                        contentDescription = tr("Dictate message", "语音听写"),
                                        tint = colors.inkSecondary,
                                        modifier = Modifier.size(style.iconSizes.composer),
                                    )
                                }
                                VoiceLanguageDropdownMenu(
                                    expanded = chatVoiceMenuExpanded,
                                    selectedLanguage = voiceController.preferredLanguage,
                                    onDismiss = { chatVoiceMenuExpanded = false },
                                    onSelect = { chosen ->
                                        chatVoiceMenuExpanded = false
                                        voiceController.selectLanguage(
                                            language = chosen,
                                            appLanguage = appLanguage,
                                            existingDraft = draftText,
                                            contextTextHint = voiceContextHint,
                                            onDraftUpdated = onDraftChange,
                                        )
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }

        // Right Sibling 48×48dp Rounded-Square Action Button (UE v3 Simple: tap = queue while running, long-press = send now, ✓ = save edit)
        if (showExternalActionButton) {
            V3ComposerSendButton(
                hasContent = hasContent,
                isRunning = isCascadeStreaming,
                isSendBlocked = isSendBlocked,
                isWaitingForInput = isWaitingForApproval || isWaitingForQuestion,
                isHostOffline = isHostOffline,
                isEditingQueuedMessage = isEditingQueuedMessage,
                onSend = {
                    onSendWithStrategy(null)
                    keyboardController?.hide()
                    focusManager.clearFocus()
                },
                onQueueSend = {
                    onSendWithStrategy(MessageDeliveryStrategy.WHEN_IDLE)
                    keyboardController?.hide()
                    focusManager.clearFocus()
                },
                onSendNow = {
                    onSendWithStrategy(MessageDeliveryStrategy.NEXT_INVOCATION)
                    keyboardController?.hide()
                    focusManager.clearFocus()
                },
                onConfirmQueuedEdit = {
                    onConfirmQueuedEdit()
                    keyboardController?.hide()
                    focusManager.clearFocus()
                },
                onStop = onStop,
            )
        }
    }
}

/**
 * Quiet process-layer live line shown at the bottom of the chat stream when the host or device
 * network is offline (`v2-and-chat-offline`): spinner + `"Reconnecting to <Host>…"` and an
 * optional muted subtitle. No top banner and no Retry button — reconnection runs automatically.
 */
@Composable
private fun OfflineReconnectingLiveLine(
    hostLabel: String,
    isNoInternet: Boolean,
    isUncachedEmpty: Boolean,
    pendingOutboxCount: Int,
    animated: Boolean,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val subtitle = when {
        isNoInternet && isUncachedEmpty -> tr(
            "No internet connection · history loads when back online",
            "当前无网络连接 · 恢复联网后自动加载历史",
        )
        isNoInternet -> tr(
            "No internet connection · messages will queue",
            "当前无网络连接 · 消息将排队等待",
        )
        isUncachedEmpty -> tr(
            "Not cached on this device · history loads on reconnect",
            "当前设备未缓存 · 重连后自动加载历史",
        )
        pendingOutboxCount > 0 -> tr(
            "$pendingOutboxCount queued for reconnect · showing state as of last sync",
            "$pendingOutboxCount 条消息已排队 · 当前展示为上次同步时的状态",
        )
        else -> tr(
            "Offline · showing state as of last sync",
            "离线 · 当前展示为上次同步时的状态",
        )
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("chat-offline-live-line"),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PocketIonBrandRingSpinner(
                size = 13.dp,
                strokeWidth = 1.8.dp,
                tint = colors.inkSecondary,
                trackColor = colors.inkSecondary.copy(alpha = 0.16f),
                animated = animated && !isNoInternet,
            )
            Text(
                text = if (isNoInternet) {
                    tr("No Internet Connection", "无网络连接")
                } else {
                    tr("Reconnecting to $hostLabel…", "正在重连 $hostLabel…")
                },
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    lineHeight = 20.sp,
                ),
                color = colors.inkSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall.copy(
                fontSize = 12.sp,
                lineHeight = 16.sp,
            ),
            color = colors.inkMuted,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 21.dp, top = 2.dp),
        )
    }
}

/**
 * Constant-height (`44.dp`) stable-key top status slot for chat history pagination.
 *
 * Renders empty transparent space when `IDLE`, a compact capsule loading indicator for
 * `LOADING_LOCAL_DELAYED` / `LOADING_REMOTE`, an in-place retry capsule for `RETRYABLE_ERROR`,
 * a calm offline notice for `OFFLINE_CACHED_ONLY`, and a hairline divider labeled
 * "Reached earliest message" / "已到达最早消息" for confirmed `EXHAUSTED_EARLIEST`.
 */
@Composable
private fun ChatHistoryTopStatusSlot(
    topState: HistoryPaginationTopState,
    hiddenPrefixCount: Int,
    showExplicitLoadEarlierPill: Boolean = false,
    isPreparingLocalBatch: Boolean,
    isPullRefreshing: Boolean,
    onLoadEarlierLocal: () -> Unit,
    onRetryEarlierRemote: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(AndroidChatHistoryPagingConstants.TOP_STATUS_SLOT_HEIGHT_DP.dp)
            .testTag(CHAT_TOP_STATUS_SLOT_KEY),
        contentAlignment = Alignment.Center,
    ) {
        when (topState.phase) {
            HistoryPaginationPhase.IDLE -> {
                if (showExplicitLoadEarlierPill) {
                    val loadLabel = tr("Load earlier messages", "加载更早消息")
                    val buttonTag = if (hiddenPrefixCount > 0) {
                        "btn-load-earlier-messages"
                    } else {
                        "btn-load-earlier-server-history"
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag(
                                if (hiddenPrefixCount > 0) CHAT_TOP_SENTINEL_KEY else CHAT_TOP_SERVER_HISTORY_KEY,
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.9f),
                            border = BorderStroke(
                                width = 0.75.dp,
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f),
                            ),
                            modifier = Modifier
                                .height(34.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .clickable(
                                    enabled = !isPreparingLocalBatch && !isPullRefreshing,
                                    role = Role.Button,
                                ) {
                                    if (hiddenPrefixCount > 0) {
                                        onLoadEarlierLocal()
                                    } else {
                                        onRetryEarlierRemote()
                                    }
                                }
                                .testTag(buttonTag),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ArrowUpward,
                                    contentDescription = null,
                                    modifier = Modifier.size(14.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    text = loadLabel,
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                } else if (hiddenPrefixCount > 0) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag(CHAT_TOP_SENTINEL_KEY),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .clickable(enabled = !isPreparingLocalBatch && !isPullRefreshing) {
                                    onLoadEarlierLocal()
                                }
                                .testTag("btn-load-earlier-messages"),
                        )
                    }
                } else {
                    Spacer(modifier = Modifier.fillMaxSize())
                }
            }

            HistoryPaginationPhase.LOADING_LOCAL_DELAYED -> {
                val loadingLabel = tr("Loading earlier messages...", "正在加载更早消息...")
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag(CHAT_TOP_SENTINEL_KEY),
                    contentAlignment = Alignment.Center,
                ) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.9f),
                        border = BorderStroke(
                            width = 0.75.dp,
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f),
                        ),
                        modifier = Modifier
                            .height(34.dp)
                            .semantics { stateDescription = loadingLabel }
                            .testTag("btn-load-earlier-messages"),
                    ) {
                        Row(
                            modifier = Modifier
                                .padding(horizontal = 12.dp)
                                .testTag(CHAT_TOP_LOADING_TAG),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(12.dp),
                                strokeWidth = 1.6.dp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = loadingLabel,
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            HistoryPaginationPhase.LOADING_REMOTE,
            HistoryPaginationPhase.RETRYABLE_ERROR,
            HistoryPaginationPhase.OFFLINE_CACHED_ONLY -> {
                val isFetchingEarlier = topState.phase == HistoryPaginationPhase.LOADING_REMOTE
                var isRemoteLoadSlow by remember(topState.phase) { mutableStateOf(false) }
                LaunchedEffect(topState.phase) {
                    if (topState.phase == HistoryPaginationPhase.LOADING_REMOTE) {
                        delay(2_500L)
                        isRemoteLoadSlow = true
                    }
                }
                val hasError = topState.phase == HistoryPaginationPhase.RETRYABLE_ERROR
                val isOfflineOnly = topState.phase == HistoryPaginationPhase.OFFLINE_CACHED_ONLY
                val pillContentColor = when {
                    hasError -> MaterialTheme.colorScheme.error
                    isOfflineOnly -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f)
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                }
                val pillBorderColor = when {
                    hasError -> MaterialTheme.colorScheme.error.copy(alpha = 0.45f)
                    isOfflineOnly -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                    else -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
                }
                val feedbackLabel = when (topState.phase) {
                    HistoryPaginationPhase.LOADING_REMOTE ->
                        if (isRemoteLoadSlow) {
                            tr("Slow network · Loading earlier messages...", "网络较慢，正在加载更早消息...")
                        } else {
                            tr("Loading earlier messages...", "正在加载更早消息...")
                        }
                    HistoryPaginationPhase.RETRYABLE_ERROR ->
                        tr("Retry loading earlier messages", "加载失败，点击重试")
                    HistoryPaginationPhase.OFFLINE_CACHED_ONLY ->
                        tr("Offline · Showing cached messages only", "当前离线，仅显示已缓存消息")
                    else -> ""
                }
                val semanticStateDesc = topState.errorMessage?.takeIf { it.isNotBlank() } ?: feedbackLabel
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag(CHAT_TOP_SERVER_HISTORY_KEY),
                    contentAlignment = Alignment.Center,
                ) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.9f),
                        border = BorderStroke(
                            width = 0.75.dp,
                            color = pillBorderColor,
                        ),
                        modifier = Modifier
                            .height(34.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .clickable(
                                enabled = hasError && !isFetchingEarlier && !isOfflineOnly && !isPullRefreshing,
                                role = Role.Button,
                            ) {
                                onRetryEarlierRemote()
                            }
                            .semantics {
                                stateDescription = semanticStateDesc
                            }
                            .testTag("btn-load-earlier-server-history"),
                    ) {
                        Row(
                            modifier = Modifier
                                .padding(horizontal = 12.dp)
                                .let { base ->
                                    if (isFetchingEarlier) base.testTag(CHAT_TOP_LOADING_TAG) else base
                                },
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            when (topState.phase) {
                                HistoryPaginationPhase.LOADING_REMOTE -> {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(12.dp),
                                        strokeWidth = 1.6.dp,
                                        color = pillContentColor,
                                    )
                                }
                                HistoryPaginationPhase.RETRYABLE_ERROR -> {
                                    Icon(
                                        imageVector = Icons.Rounded.Refresh,
                                        contentDescription = null,
                                        modifier = Modifier.size(14.dp),
                                        tint = pillContentColor,
                                    )
                                }
                                HistoryPaginationPhase.OFFLINE_CACHED_ONLY -> {
                                    Icon(
                                        imageVector = Icons.Rounded.WifiOff,
                                        contentDescription = null,
                                        modifier = Modifier.size(14.dp),
                                        tint = pillContentColor,
                                    )
                                }
                                else -> Unit
                            }
                            Text(
                                text = feedbackLabel,
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                                color = pillContentColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            HistoryPaginationPhase.EXHAUSTED_EARLIEST -> {
                val earliestLabel = tr("Reached earliest message", "已到达最早消息")
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 12.dp)
                        .semantics {
                            contentDescription = earliestLabel
                        }
                        .testTag(CHAT_TOP_END_OF_HISTORY_KEY),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    HorizontalDivider(
                        modifier = Modifier.weight(1f),
                        thickness = 0.5.dp,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                    )
                    Text(
                        text = earliestLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    HorizontalDivider(
                        modifier = Modifier.weight(1f),
                        thickness = 0.5.dp,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                    )
                }
            }
        }
    }
}
