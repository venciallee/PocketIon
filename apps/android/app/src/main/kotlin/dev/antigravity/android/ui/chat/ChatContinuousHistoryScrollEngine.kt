package dev.antigravity.android.ui.chat

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.ui.unit.Density
import dev.antigravity.android.core.platform.AntigravityPerfTrace
import dev.antigravity.shared.domain.CascadeChatState
import dev.antigravity.shared.domain.ChatHistoryPagingConstants
import dev.antigravity.shared.domain.ChatPagingFailureBoundary
import dev.antigravity.shared.domain.HistoryPaginationPhase
import dev.antigravity.shared.domain.HistoryPaginationTopState
import dev.antigravity.shared.domain.LocalDisplayWindowMetrics
import dev.antigravity.shared.domain.StepWindowMetrics
import dev.antigravity.shared.model.CascadeDisplayItem
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.StepInterval
import dev.antigravity.shared.protocol.NetworkQualityBudget
import dev.antigravity.shared.protocol.NetworkQualityTier
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * Pure-Kotlin continuous-scroll history engine for Android `CascadeChatScreen`.
 *
 * Strictly aligned with the shared KMP Phase 2 `ChatHistoryPagingConstants` &
 * `ChatHistoryScrollPagingEngine` contract (dp/pt coordinate parity with iOS & KMP),
 * and strictly separates the three paging units:
 * 1. Server absolute step indices (`StepWindowMetrics`: `stepIndex`, `coveredStepIntervals`, gaps)
 * 2. Local display-item window (`LocalDisplayWindowMetrics`: `displayItems`, `hiddenPrefixCount`)
 * 3. Screen layout rows & dp/px geometry (`ViewportScrollSignals`: `renderedRows`, `offsetPx`, `dp`)
 *
 * All core classes accept deterministic monotonic clocks and lightweight snapshots so unit tests
 * can verify every scroll, fling, reversal, cache-hole, anchor-drift, and resource-budget case.
 */

internal object AndroidChatHistoryPagingConstants {
    const val IDLE_PREFETCH_DELAY_MS: Long = 300L
    const val LOCAL_EXPAND_LOADING_DELAY_MS: Long = ChatHistoryPagingConstants.LOCAL_EXPAND_LOADING_DELAY_MS
    val TOP_BOUNDARY_EPSILON_DP: Float = ChatHistoryPagingConstants.TOP_BOUNDARY_EPSILON_PTS.toFloat()
    const val DEFAULT_LOCAL_PAGE_ITEMS: Int = CHAT_TAIL_WINDOW_DEFAULT_PAGE_SIZE

    // Velocity-aware local expansion thresholds (aligned with ChatHistoryPagingConstants, units = dp/s & dp)
    const val LOCAL_SLOW_VELOCITY_MAX_DP_PER_SEC: Float = 350f
    const val LOCAL_FAST_VELOCITY_MIN_DP_PER_SEC: Float = 1_400f
    const val LOCAL_SLOW_THRESHOLD_MULTIPLIER: Float = 0.75f
    const val LOCAL_NORMAL_THRESHOLD_MULTIPLIER: Float = 1.5f
    const val LOCAL_FAST_MIN_THRESHOLD_MULTIPLIER: Float = 2.0f
    const val LOCAL_FAST_DEFAULT_THRESHOLD_MULTIPLIER: Float = 2.5f
    const val LOCAL_FAST_MAX_THRESHOLD_MULTIPLIER: Float = 3.0f

    // Remote ETA prefetch thresholds & hysteresis (aligned with ChatHistoryPagingConstants)
    const val REMOTE_PREFETCH_MIN_MULTIPLIER: Float = 0.75f
    const val REMOTE_PREFETCH_MAX_MULTIPLIER: Float = 4.0f
    const val HYSTERESIS_EXIT_FACTOR: Float = 1.35f
    const val ZERO_VELOCITY_EPSILON_DP_PER_SEC: Float = 1.0f
    const val FAST_DOWNWARD_REVERSAL_CANCEL_DP_PER_SEC: Float = -900.0f

    // Prep latency overhead components (aligned with ChatHistoryPagingConstants)
    const val SAFETY_MARGIN_MS: Long = 180L
    const val DEFAULT_DECODE_MERGE_PREP_MS: Long = 60L
    const val DEFAULT_LAYOUT_PREP_MS: Long = 40L

    // Layout & bounded window constants
    const val ANCHOR_DRIFT_TOLERANCE_PX: Int = 2
    const val DEFAULT_ESTIMATED_ROW_HEIGHT_DP: Float = 56f
    const val MIN_ESTIMATED_ROW_HEIGHT_DP: Float = 24f
    const val MAX_ESTIMATED_ROW_HEIGHT_DP: Float = 320f
    const val BOUNDED_WINDOW_MAX_ITEMS_NORMAL: Int = 360
    const val BOUNDED_WINDOW_MAX_ITEMS_PRESSURE: Int = 180
    const val BOUNDED_WINDOW_REEXPAND_MARGIN_ITEMS: Int = 24
}

internal const val CHAT_TOP_STATUS_SLOT_KEY: String = "chat-history-top-status-slot"

/**
 * Places a conversation that is shorter than the screen. The messages sit above the input box, so the answer stays where
 * it is when the work folds. The status about earlier messages, always the first item, stays at the top of the list
 * instead of coming down with them.
 */
internal object ChatShortListArrangement : Arrangement.Vertical {
    override fun Density.arrange(totalSize: Int, sizes: IntArray, outPositions: IntArray) {
        var bottom = totalSize
        for (index in sizes.indices.reversed()) {
            bottom -= sizes[index]
            outPositions[index] = bottom
        }
        if (sizes.size > 1) outPositions[0] = 0
    }
}

internal const val CHAT_TOP_LOADING_TAG: String = "chat-history-top-loading"
internal const val CHAT_TOP_SENTINEL_KEY: String = "chat-load-earlier-sentinel"
internal const val CHAT_TOP_SERVER_HISTORY_KEY: String = "chat-load-earlier-server-history"
internal const val CHAT_TOP_END_OF_HISTORY_KEY: String = "chat-history-end-of-transcript"
internal const val CHAT_OFFLINE_LIVE_LINE_KEY: String = "chat-offline-live-line"

internal val CHAT_NON_CONTENT_CHROME_KEYS: Set<String> = setOf(
    CHAT_TOP_STATUS_SLOT_KEY,
    CHAT_TOP_SENTINEL_KEY,
    CHAT_TOP_SERVER_HISTORY_KEY,
    CHAT_TOP_END_OF_HISTORY_KEY,
    CHAT_OFFLINE_LIVE_LINE_KEY,
    "chat-queued-messages-footer",
    "chat-live-running-line",
    "chat-subagent-waiting-header",
)

internal enum class ChatScrollDirection {
    IDLE,
    UPWARD_TOWARD_OLDER,
    DOWNWARD_TOWARD_NEWER,
}

internal enum class ChatScrollVelocityBand {
    IDLE,
    SLOW,
    NORMAL,
    FAST,
}

internal data class ChatVisibleItemSnapshot(
    val index: Int,
    val key: String?,
    val offsetPx: Int,
    val sizePx: Int,
)

internal data class ChatViewportSnapshot(
    val viewportHeightPx: Int,
    val density: Float = 1f,
    val totalItemsCount: Int,
    val firstVisibleItemIndex: Int,
    val firstVisibleItemScrollOffsetPx: Int,
    val visibleItems: List<ChatVisibleItemSnapshot>,
    val isScrollInProgress: Boolean,
    val isUserDragging: Boolean,
    val isProgrammaticScroll: Boolean,
    val isPullRefreshing: Boolean,
    val isOverscrollBouncing: Boolean = false,
    val isPinnedToBottom: Boolean,
    val hasSettledInitialScroll: Boolean,
    val monotonicNowMs: Long,
)

/**
 * Quantized viewport signals in density-independent dp (matching shared KMP `ViewportScrollSignals`
 * in pt/dp), paired with pixel-exact anchor coordinates for Compose `LazyListState`.
 */
internal data class ChatQuantizedViewportSignal(
    val viewportHeightDp: Float,
    val density: Float,
    val distanceToLocalTopDp: Float,
    val distanceBandIndex: Int,
    /** Positive = upward toward older history; negative = downward toward newer messages. */
    val signedUpwardVelocityDpPerSec: Float,
    val velocityBand: ChatScrollVelocityBand,
    val direction: ChatScrollDirection,
    val isScrollInProgress: Boolean,
    val isUserDragging: Boolean,
    val isDecelerating: Boolean,
    val estimatedRowHeightDp: Float,
    val firstVisibleContentRowIndex: Int,
    val firstVisibleContentRowKey: String?,
    val firstVisibleContentRowOffsetPx: Int,
    val wasChromeAtIndexZero: Boolean,
    val nearTopEdge: Boolean,
    val isAtTopBoundary: Boolean = false,
) {
    val upwardVelocityDpPerSec: Float
        get() = signedUpwardVelocityDpPerSec.coerceAtLeast(0f)

    val downwardVelocityDpPerSec: Float
        get() = (-signedUpwardVelocityDpPerSec).coerceAtLeast(0f)
}

private data class ChatQuantizedEmissionKey(
    val direction: ChatScrollDirection,
    val velocityBand: ChatScrollVelocityBand,
    val distanceBandIndex: Int,
    val isScrollInProgress: Boolean,
    val isUserDragging: Boolean,
    val nearTopEdge: Boolean,
    val wasChromeAtIndexZero: Boolean,
    val isAtTopBoundary: Boolean,
)

/**
 * Lightweight viewport signal sampler, velocity smoother, and quantizer.
 *
 * Tracks displacement using a shared visible real content row key across consecutive samples so
 * prepending items above the viewport never fabricates synthetic velocity. Excludes programmatic
 * scroll, initial bottom-snap, bottom-pinning, layout compensation, overscroll, and pull-to-refresh.
 */
internal class ChatViewportScrollTracker {
    private var previousSample: ChatViewportSnapshot? = null
    private var previousRenderedRowCount: Int = 0
    private var smoothedSignedVelocityDpPerSec: Float = 0f
    private var estimatedRowHeightDp: Float = AndroidChatHistoryPagingConstants.DEFAULT_ESTIMATED_ROW_HEIGHT_DP
    private var lastEmissionKey: ChatQuantizedEmissionKey? = null
    private var suppressNextDeltaFrame: Boolean = false

    val currentEstimatedRowHeightDp: Float
        get() = estimatedRowHeightDp

    fun reset() {
        previousSample = null
        previousRenderedRowCount = 0
        smoothedSignedVelocityDpPerSec = 0f
        estimatedRowHeightDp = AndroidChatHistoryPagingConstants.DEFAULT_ESTIMATED_ROW_HEIGHT_DP
        lastEmissionKey = null
        suppressNextDeltaFrame = false
    }

    /**
     * Suppresses velocity calculation on the next layout sample immediately after an anchor
     * compensation or programmatic scroll completes.
     */
    fun markLayoutCompensationApplied() {
        suppressNextDeltaFrame = true
    }

    fun sample(
        snapshot: ChatViewportSnapshot,
        renderedRowIdSet: Set<String>,
        topChromeCount: Int,
    ): Pair<ChatQuantizedViewportSignal, Boolean> {
        val safeDensity = snapshot.density.coerceAtLeast(0.5f)
        val viewportHeightDp = (snapshot.viewportHeightPx.coerceAtLeast(1) / safeDensity).coerceAtLeast(1f)
        val contentItems = snapshot.visibleItems.filter { item ->
            val key = item.key
            key != null && key !in CHAT_NON_CONTENT_CHROME_KEYS && key in renderedRowIdSet
        }
        if (contentItems.isNotEmpty()) {
            val avgVisibleSizeDp = (contentItems
                .map { it.sizePx.coerceAtLeast(1) }
                .average()
                .toFloat() / safeDensity)
                .coerceIn(
                    AndroidChatHistoryPagingConstants.MIN_ESTIMATED_ROW_HEIGHT_DP,
                    AndroidChatHistoryPagingConstants.MAX_ESTIMATED_ROW_HEIGHT_DP,
                )
            estimatedRowHeightDp = (estimatedRowHeightDp * 0.8f + avgVisibleSizeDp * 0.2f)
                .coerceIn(
                    AndroidChatHistoryPagingConstants.MIN_ESTIMATED_ROW_HEIGHT_DP,
                    AndroidChatHistoryPagingConstants.MAX_ESTIMATED_ROW_HEIGHT_DP,
                )
        }

        val firstRealItem = contentItems.firstOrNull()
        val firstContentRowIndex = if (firstRealItem != null) {
            (firstRealItem.index - topChromeCount).coerceAtLeast(0)
        } else {
            (snapshot.firstVisibleItemIndex - topChromeCount).coerceAtLeast(0)
        }
        val firstRealOffsetPx = firstRealItem?.offsetPx ?: -snapshot.firstVisibleItemScrollOffsetPx
        val hiddenAboveInFirstRowDp = ((-firstRealOffsetPx).coerceAtLeast(0)) / safeDensity
        val distanceToLocalTopDp = (firstContentRowIndex * estimatedRowHeightDp + hiddenAboveInFirstRowDp)
            .coerceAtLeast(0f)

        val wasChromeAtIndexZero = snapshot.visibleItems.firstOrNull()?.let { first ->
            first.index == 0 && (first.key == null || first.key in CHAT_NON_CONTENT_CHROME_KEYS)
        } == true

        val excludeMotion = !snapshot.hasSettledInitialScroll ||
            snapshot.isProgrammaticScroll ||
            snapshot.isPullRefreshing ||
            snapshot.isOverscrollBouncing ||
            snapshot.isPinnedToBottom

        if (excludeMotion) {
            smoothedSignedVelocityDpPerSec = 0f
            suppressNextDeltaFrame = true
        } else if (!snapshot.isScrollInProgress && !snapshot.isUserDragging) {
            smoothedSignedVelocityDpPerSec = 0f
            suppressNextDeltaFrame = false
        } else {
            val prev = previousSample
            val dtMs = if (prev != null) snapshot.monotonicNowMs - prev.monotonicNowMs else 0L
            if (!suppressNextDeltaFrame && prev != null && dtMs in 1L..500L) {
                val deltaDp = computeUserScrollDeltaDp(
                    prev = prev,
                    curr = snapshot,
                    currContentItems = contentItems,
                    renderedRowIdSet = renderedRowIdSet,
                    renderedRowCountStable = previousRenderedRowCount == renderedRowIdSet.size,
                    topChromeCount = topChromeCount,
                    density = safeDensity,
                )
                if (deltaDp != null) {
                    val isAtTopOverscroll = firstContentRowIndex == 0 &&
                        firstRealOffsetPx >= 0 &&
                        deltaDp >= 0f &&
                        prev.firstVisibleItemIndex == 0 &&
                        prev.firstVisibleItemScrollOffsetPx == 0
                    if (isAtTopOverscroll) {
                        smoothedSignedVelocityDpPerSec *= 0.5f
                    } else {
                        val maxVelocityDpPerSec = viewportHeightDp * 12f
                        val instantVelocityDpPerSec = ((deltaDp * 1000f) / dtMs.toFloat())
                            .coerceIn(-maxVelocityDpPerSec, maxVelocityDpPerSec)
                        val sameDirection =
                            (smoothedSignedVelocityDpPerSec >= 0f && instantVelocityDpPerSec >= 0f) ||
                                (smoothedSignedVelocityDpPerSec <= 0f && instantVelocityDpPerSec <= 0f)
                        val alpha = if (sameDirection) 0.35f else 0.65f
                        smoothedSignedVelocityDpPerSec =
                            smoothedSignedVelocityDpPerSec * (1f - alpha) + instantVelocityDpPerSec * alpha
                    }
                }
            } else {
                suppressNextDeltaFrame = false
            }
        }

        previousSample = snapshot
        previousRenderedRowCount = renderedRowIdSet.size

        val signedVelocity = if (excludeMotion) 0f else smoothedSignedVelocityDpPerSec
        val direction = when {
            excludeMotion -> ChatScrollDirection.IDLE
            signedVelocity > AndroidChatHistoryPagingConstants.ZERO_VELOCITY_EPSILON_DP_PER_SEC ->
                ChatScrollDirection.UPWARD_TOWARD_OLDER
            signedVelocity < -AndroidChatHistoryPagingConstants.ZERO_VELOCITY_EPSILON_DP_PER_SEC ->
                ChatScrollDirection.DOWNWARD_TOWARD_NEWER
            else -> ChatScrollDirection.IDLE
        }
        val velocityBand = when {
            direction != ChatScrollDirection.UPWARD_TOWARD_OLDER -> ChatScrollVelocityBand.IDLE
            signedVelocity >= AndroidChatHistoryPagingConstants.LOCAL_FAST_VELOCITY_MIN_DP_PER_SEC ->
                ChatScrollVelocityBand.FAST
            signedVelocity > AndroidChatHistoryPagingConstants.LOCAL_SLOW_VELOCITY_MAX_DP_PER_SEC ->
                ChatScrollVelocityBand.NORMAL
            else -> ChatScrollVelocityBand.SLOW
        }
        val bandSizeDp = maxOf(24f, viewportHeightDp / 8f)
        val distanceBandIndex = floor(distanceToLocalTopDp / bandSizeDp).toInt().coerceAtLeast(0)
        val nearTopEdge = distanceToLocalTopDp <=
            viewportHeightDp * AndroidChatHistoryPagingConstants.LOCAL_SLOW_THRESHOLD_MULTIPLIER ||
            firstContentRowIndex <= 2
        val isAtTopBoundary = !snapshot.isPinnedToBottom &&
            !snapshot.isPullRefreshing &&
            (distanceToLocalTopDp <= AndroidChatHistoryPagingConstants.TOP_BOUNDARY_EPSILON_DP ||
                (wasChromeAtIndexZero && firstContentRowIndex == 0))

        val signal = ChatQuantizedViewportSignal(
            viewportHeightDp = viewportHeightDp,
            density = safeDensity,
            distanceToLocalTopDp = distanceToLocalTopDp,
            distanceBandIndex = distanceBandIndex,
            signedUpwardVelocityDpPerSec = signedVelocity,
            velocityBand = velocityBand,
            direction = direction,
            isScrollInProgress = snapshot.isScrollInProgress,
            isUserDragging = snapshot.isUserDragging,
            isDecelerating = snapshot.isScrollInProgress && !snapshot.isUserDragging,
            estimatedRowHeightDp = estimatedRowHeightDp,
            firstVisibleContentRowIndex = firstContentRowIndex,
            firstVisibleContentRowKey = firstRealItem?.key,
            firstVisibleContentRowOffsetPx = firstRealOffsetPx,
            wasChromeAtIndexZero = wasChromeAtIndexZero,
            nearTopEdge = nearTopEdge,
            isAtTopBoundary = isAtTopBoundary,
        )

        val emissionKey = ChatQuantizedEmissionKey(
            direction = direction,
            velocityBand = velocityBand,
            distanceBandIndex = distanceBandIndex,
            isScrollInProgress = snapshot.isScrollInProgress,
            isUserDragging = snapshot.isUserDragging,
            nearTopEdge = nearTopEdge,
            wasChromeAtIndexZero = wasChromeAtIndexZero,
            isAtTopBoundary = isAtTopBoundary,
        )
        val changed = emissionKey != lastEmissionKey
        if (changed) {
            lastEmissionKey = emissionKey
        }
        return signal to changed
    }

    private fun computeUserScrollDeltaDp(
        prev: ChatViewportSnapshot,
        curr: ChatViewportSnapshot,
        currContentItems: List<ChatVisibleItemSnapshot>,
        renderedRowIdSet: Set<String>,
        renderedRowCountStable: Boolean,
        topChromeCount: Int,
        density: Float,
    ): Float? {
        val prevByKey = HashMap<String, ChatVisibleItemSnapshot>(prev.visibleItems.size)
        for (item in prev.visibleItems) {
            val key = item.key
            if (key != null && key !in CHAT_NON_CONTENT_CHROME_KEYS) {
                prevByKey[key] = item
            }
        }
        // Prefer a shared real content row present in both samples: immune to prepends above viewport.
        for (currItem in currContentItems) {
            val key = currItem.key ?: continue
            val prevItem = prevByKey[key] ?: continue
            return (currItem.offsetPx - prevItem.offsetPx) / density
        }
        if (!renderedRowCountStable || renderedRowIdSet.isEmpty()) return null
        val prevContentIdx = (prev.firstVisibleItemIndex - topChromeCount).coerceAtLeast(0)
        val currContentIdx = (curr.firstVisibleItemIndex - topChromeCount).coerceAtLeast(0)
        val indexDelta = prevContentIdx - currContentIdx
        val offsetDeltaDp = (prev.firstVisibleItemScrollOffsetPx - curr.firstVisibleItemScrollOffsetPx) / density
        return indexDelta * estimatedRowHeightDp + offsetDeltaDp
    }
}

internal enum class LocalExpansionTriggerReason {
    NONE,
    MANUAL_TAP,
    FAST_UPWARD_SCROLL,
    NORMAL_UPWARD_SCROLL,
    SLOW_UPWARD_OR_NEAR_EDGE_DRAG,
    STATIONARY_NEAR_TOP_EDGE,
}

internal data class LocalExpansionDecision(
    val shouldExpand: Boolean,
    val nextInTriggerZone: Boolean,
    val enterThresholdDp: Float,
    val exitThresholdDp: Float,
    val etaToLocalBoundaryMs: Long,
    val reason: LocalExpansionTriggerReason,
)

/**
 * Velocity-aware pure-local window expansion policy aligned with `ChatHistoryPagingConstants`:
 * - Slow (`v <= 350 dp/s`): `0.75 * H`
 * - Normal (`350 < v < 1400 dp/s`): `1.5 * H`
 * - Fast (`v >= 1400 dp/s`): `2.5 * H` scaling smoothly within `[2.0 * H, 3.0 * H]`
 * - Exit hysteresis: `enter * 1.35`
 *
 * Deliberately does NOT depend on `!isScrollInProgress`, `firstVisibleItemIndex == 0`,
 * network reachability, or unrelated remote `isLoadingSteps` so cached local items expand
 * continuously during active drag and fling.
 */
internal fun evaluateLocalHistoryExpansion(
    signal: ChatQuantizedViewportSignal,
    hiddenPrefixCount: Int,
    hasSettledInitialScroll: Boolean,
    isAutoScrollPinnedToBottom: Boolean,
    isProgrammaticScroll: Boolean,
    isPullRefreshing: Boolean,
    isPreparingLocalBatch: Boolean,
    isExplicitManualRequest: Boolean = false,
    wasInTriggerZone: Boolean = false,
): LocalExpansionDecision {
    val viewportH = signal.viewportHeightDp.coerceAtLeast(1f)
    val upwardV = signal.upwardVelocityDpPerSec
    val enterMultiplier = when {
        upwardV >= AndroidChatHistoryPagingConstants.LOCAL_FAST_VELOCITY_MIN_DP_PER_SEC -> {
            val extra = ((upwardV - AndroidChatHistoryPagingConstants.LOCAL_FAST_VELOCITY_MIN_DP_PER_SEC) / 1_400f) * 0.5f
            (AndroidChatHistoryPagingConstants.LOCAL_FAST_DEFAULT_THRESHOLD_MULTIPLIER + extra).coerceIn(
                AndroidChatHistoryPagingConstants.LOCAL_FAST_MIN_THRESHOLD_MULTIPLIER,
                AndroidChatHistoryPagingConstants.LOCAL_FAST_MAX_THRESHOLD_MULTIPLIER,
            )
        }
        upwardV > AndroidChatHistoryPagingConstants.LOCAL_SLOW_VELOCITY_MAX_DP_PER_SEC ->
            AndroidChatHistoryPagingConstants.LOCAL_NORMAL_THRESHOLD_MULTIPLIER
        else -> AndroidChatHistoryPagingConstants.LOCAL_SLOW_THRESHOLD_MULTIPLIER
    }
    val enterThresholdDp = enterMultiplier * viewportH
    val exitThresholdDp = enterThresholdDp * AndroidChatHistoryPagingConstants.HYSTERESIS_EXIT_FACTOR
    val etaToLocalMs = if (upwardV > AndroidChatHistoryPagingConstants.ZERO_VELOCITY_EPSILON_DP_PER_SEC) {
        ((signal.distanceToLocalTopDp / upwardV) * 1000f).toLong().coerceAtLeast(0L)
    } else {
        Long.MAX_VALUE
    }

    if (hiddenPrefixCount <= 0 || isPullRefreshing) {
        return LocalExpansionDecision(
            shouldExpand = false,
            nextInTriggerZone = false,
            enterThresholdDp = enterThresholdDp,
            exitThresholdDp = exitThresholdDp,
            etaToLocalBoundaryMs = etaToLocalMs,
            reason = LocalExpansionTriggerReason.NONE,
        )
    }

    if (isExplicitManualRequest) {
        return LocalExpansionDecision(
            shouldExpand = !isPreparingLocalBatch,
            nextInTriggerZone = true,
            enterThresholdDp = enterThresholdDp,
            exitThresholdDp = exitThresholdDp,
            etaToLocalBoundaryMs = etaToLocalMs,
            reason = if (!isPreparingLocalBatch) LocalExpansionTriggerReason.MANUAL_TAP else LocalExpansionTriggerReason.NONE,
        )
    }

    if (!hasSettledInitialScroll ||
        isAutoScrollPinnedToBottom ||
        isProgrammaticScroll ||
        isPreparingLocalBatch
    ) {
        return LocalExpansionDecision(
            shouldExpand = false,
            nextInTriggerZone = false,
            enterThresholdDp = enterThresholdDp,
            exitThresholdDp = exitThresholdDp,
            etaToLocalBoundaryMs = etaToLocalMs,
            reason = LocalExpansionTriggerReason.NONE,
        )
    }

    // Never expand older history while actively reversing downward toward newer messages.
    if (signal.direction == ChatScrollDirection.DOWNWARD_TOWARD_NEWER &&
        signal.downwardVelocityDpPerSec > 120f
    ) {
        return LocalExpansionDecision(
            shouldExpand = false,
            nextInTriggerZone = false,
            enterThresholdDp = enterThresholdDp,
            exitThresholdDp = exitThresholdDp,
            etaToLocalBoundaryMs = etaToLocalMs,
            reason = LocalExpansionTriggerReason.NONE,
        )
    }

    val insideEnter = signal.distanceToLocalTopDp <= enterThresholdDp
    val insideHysteresis = wasInTriggerZone && signal.distanceToLocalTopDp <= exitThresholdDp
    val nextInZone = insideEnter || insideHysteresis

    val reason = when {
        !insideEnter -> LocalExpansionTriggerReason.NONE
        signal.direction == ChatScrollDirection.UPWARD_TOWARD_OLDER &&
            upwardV >= AndroidChatHistoryPagingConstants.LOCAL_FAST_VELOCITY_MIN_DP_PER_SEC ->
            LocalExpansionTriggerReason.FAST_UPWARD_SCROLL
        signal.direction == ChatScrollDirection.UPWARD_TOWARD_OLDER &&
            upwardV > AndroidChatHistoryPagingConstants.LOCAL_SLOW_VELOCITY_MAX_DP_PER_SEC ->
            LocalExpansionTriggerReason.NORMAL_UPWARD_SCROLL
        signal.direction == ChatScrollDirection.UPWARD_TOWARD_OLDER ->
            LocalExpansionTriggerReason.SLOW_UPWARD_OR_NEAR_EDGE_DRAG
        signal.isUserDragging &&
            signal.distanceToLocalTopDp <= viewportH * AndroidChatHistoryPagingConstants.LOCAL_SLOW_THRESHOLD_MULTIPLIER ->
            LocalExpansionTriggerReason.SLOW_UPWARD_OR_NEAR_EDGE_DRAG
        !signal.isScrollInProgress && signal.nearTopEdge ->
            LocalExpansionTriggerReason.STATIONARY_NEAR_TOP_EDGE
        else -> LocalExpansionTriggerReason.NONE
    }

    return LocalExpansionDecision(
        shouldExpand = reason != LocalExpansionTriggerReason.NONE,
        nextInTriggerZone = nextInZone,
        enterThresholdDp = enterThresholdDp,
        exitThresholdDp = exitThresholdDp,
        etaToLocalBoundaryMs = etaToLocalMs,
        reason = reason,
    )
}

internal data class ChatCommitTimeAnchor(
    val rowKey: String,
    val viewportOffsetPx: Int,
    val fallbackRowKeys: List<String>,
    val wasChromeAtIndexZero: Boolean,
    val capturedAtMonotonicMs: Long,
)

internal sealed interface ChatAnchorCorrectionPlan {
    data class NoCorrectionNeeded(val measuredDriftPx: Int) : ChatAnchorCorrectionPlan
    data class AdjustToItem(
        val targetListIndex: Int,
        val scrollOffsetPx: Int,
        val scrollByPx: Float,
        val measuredDriftPx: Int,
        val usedFallback: Boolean,
    ) : ChatAnchorCorrectionPlan
}

/**
 * Captures the topmost visible real content row immediately before committing a prepend,
 * excluding top sentinel/loading/feedback chrome and recording ordered fallback keys in case
 * the primary anchor disappears.
 */
internal fun captureCommitTimeAnchor(
    visibleItems: List<ChatVisibleItemSnapshot>,
    renderedRowIdSet: Set<String>,
    monotonicNowMs: Long,
): ChatCommitTimeAnchor? {
    val contentItems = visibleItems.filter { item ->
        val key = item.key
        key != null && key !in CHAT_NON_CONTENT_CHROME_KEYS && key in renderedRowIdSet
    }
    val primary = contentItems.firstOrNull() ?: return null
    val primaryKey = primary.key ?: return null
    val wasChromeAtZero = visibleItems.firstOrNull()?.let { first ->
        first.index == 0 && (first.key == null || first.key in CHAT_NON_CONTENT_CHROME_KEYS)
    } == true
    val fallbacks = contentItems.drop(1).mapNotNull { it.key }
    return ChatCommitTimeAnchor(
        rowKey = primaryKey,
        viewportOffsetPx = primary.offsetPx,
        fallbackRowKeys = fallbacks,
        wasChromeAtIndexZero = wasChromeAtZero,
        capturedAtMonotonicMs = monotonicNowMs,
    )
}

/**
 * Checks whether Compose `LazyColumn`'s stable-key tracking already preserved the commit-time
 * anchor within [driftTolerancePx]. Returns [ChatAnchorCorrectionPlan.NoCorrectionNeeded] whenever
 * Compose preserved the real content row so active fling inertia is never interrupted by an
 * unnecessary `scrollToItem`. If the anchor disappeared, falls back to the nearest surviving
 * visible content row — NEVER snapping to bottom.
 */
internal fun evaluatePostCommitAnchorCorrection(
    anchor: ChatCommitTimeAnchor,
    postCommitVisibleItems: List<ChatVisibleItemSnapshot>,
    newRenderedRowIds: List<String>,
    topChromeCount: Int,
    expectedAdditionalUserScrollPx: Float = 0f,
    driftTolerancePx: Int = AndroidChatHistoryPagingConstants.ANCHOR_DRIFT_TOLERANCE_PX,
): ChatAnchorCorrectionPlan {
    val visibleByKey = HashMap<String, ChatVisibleItemSnapshot>(postCommitVisibleItems.size)
    for (item in postCommitVisibleItems) {
        val key = item.key ?: continue
        visibleByKey[key] = item
    }
    val expectedOffsetPx = anchor.viewportOffsetPx + expectedAdditionalUserScrollPx.roundToInt()
    val postPrimary = visibleByKey[anchor.rowKey]
    if (postPrimary != null && !anchor.wasChromeAtIndexZero) {
        val driftPx = postPrimary.offsetPx - expectedOffsetPx
        if (abs(driftPx) <= driftTolerancePx) {
            return ChatAnchorCorrectionPlan.NoCorrectionNeeded(measuredDriftPx = driftPx)
        }
    }

    val primaryIdx = newRenderedRowIds.indexOf(anchor.rowKey)
    if (primaryIdx >= 0) {
        val measuredDrift = if (postPrimary != null) postPrimary.offsetPx - expectedOffsetPx else Int.MAX_VALUE
        if (postPrimary != null && abs(measuredDrift) <= driftTolerancePx) {
            return ChatAnchorCorrectionPlan.NoCorrectionNeeded(measuredDriftPx = measuredDrift)
        }
        val targetListIdx = (topChromeCount + primaryIdx).coerceAtLeast(0)
        return if (expectedOffsetPx <= 0) {
            ChatAnchorCorrectionPlan.AdjustToItem(
                targetListIndex = targetListIdx,
                scrollOffsetPx = -expectedOffsetPx,
                scrollByPx = 0f,
                measuredDriftPx = if (measuredDrift == Int.MAX_VALUE) 0 else measuredDrift,
                usedFallback = false,
            )
        } else {
            ChatAnchorCorrectionPlan.AdjustToItem(
                targetListIndex = targetListIdx,
                scrollOffsetPx = 0,
                scrollByPx = -expectedOffsetPx.toFloat(),
                measuredDriftPx = if (measuredDrift == Int.MAX_VALUE) 0 else measuredDrift,
                usedFallback = false,
            )
        }
    }

    for (fallbackKey in anchor.fallbackRowKeys) {
        val fallbackIdx = newRenderedRowIds.indexOf(fallbackKey)
        if (fallbackIdx >= 0) {
            val postFallback = visibleByKey[fallbackKey]
            val targetListIdx = (topChromeCount + fallbackIdx).coerceAtLeast(0)
            return ChatAnchorCorrectionPlan.AdjustToItem(
                targetListIndex = targetListIdx,
                scrollOffsetPx = 0,
                scrollByPx = -(postFallback?.offsetPx?.coerceAtLeast(0)?.toFloat() ?: 0f),
                measuredDriftPx = postFallback?.offsetPx ?: 0,
                usedFallback = true,
            )
        }
    }
    return ChatAnchorCorrectionPlan.NoCorrectionNeeded(measuredDriftPx = 0)
}

internal data class ContiguousLocalPrefixMetrics(
    val oldestLoadedStepIndex: Int,
    val oldestContiguousCachedStepIndex: Int,
    val contiguousHiddenDisplayItemCount: Int,
    val contiguousHiddenRowEstimate: Int,
    val estimatedHiddenPrefixHeightDp: Float,
    val hasRemoteGapBeforeContiguousLocal: Boolean,
) {
    /** Alias matching shared KMP `StepWindowMetrics.nextRemoteGapEndExclusive`. */
    val nextRemoteGapEndExclusive: Int
        get() = oldestContiguousCachedStepIndex
}

/** A folded turn's notes take part in the range, not only its steps. */
private fun CascadeDisplayItem.minStepIndexOrNull(): Int? = firstStepIndex?.takeIf { it >= 0 }

private fun CascadeDisplayItem.maxStepIndexOrNull(): Int? = lastStepIndex?.takeIf { it >= 0 }

internal data class ContiguousLocalPrefixStructure(
    val oldestLoadedStepIndex: Int,
    val oldestContiguousCachedStepIndex: Int,
    val contiguousHiddenDisplayItemCount: Int,
    val contiguousHiddenRowEstimate: Int,
    val hasRemoteGapBeforeContiguousLocal: Boolean,
) {
    fun toMetrics(estimatedRowHeightDp: Float): ContiguousLocalPrefixMetrics {
        val safeRowHeightDp = estimatedRowHeightDp.coerceIn(
            AndroidChatHistoryPagingConstants.MIN_ESTIMATED_ROW_HEIGHT_DP,
            AndroidChatHistoryPagingConstants.MAX_ESTIMATED_ROW_HEIGHT_DP,
        )
        return ContiguousLocalPrefixMetrics(
            oldestLoadedStepIndex = oldestLoadedStepIndex,
            oldestContiguousCachedStepIndex = oldestContiguousCachedStepIndex,
            contiguousHiddenDisplayItemCount = contiguousHiddenDisplayItemCount,
            contiguousHiddenRowEstimate = contiguousHiddenRowEstimate,
            estimatedHiddenPrefixHeightDp = contiguousHiddenRowEstimate * safeRowHeightDp,
            hasRemoteGapBeforeContiguousLocal = hasRemoteGapBeforeContiguousLocal,
        )
    }
}

/**
 * Computes the row-height-independent structural prefix metrics (step interval continuity +
 * contiguous hidden display-item count), so EMA row-height ticks during active scroll never
 * re-run `CascadeStep.coveredStepIntervals(allSteps)`.
 */
internal fun computeContiguousHiddenLocalStructure(
    allSteps: List<CascadeStep>,
    displayItems: List<CascadeDisplayItem>,
    hiddenPrefixCount: Int,
    expandedEvidenceGroupIds: Set<String> = emptySet(),
    initialExpandedStepLimit: Int = 30,
): ContiguousLocalPrefixStructure {
    if (allSteps.isEmpty() || displayItems.isEmpty()) {
        return ContiguousLocalPrefixStructure(
            oldestLoadedStepIndex = 0,
            oldestContiguousCachedStepIndex = 0,
            contiguousHiddenDisplayItemCount = 0,
            contiguousHiddenRowEstimate = 0,
            hasRemoteGapBeforeContiguousLocal = false,
        )
    }

    val clampedHidden = hiddenPrefixCount.coerceIn(0, displayItems.size)
    val coveredIntervals = CascadeStep.coveredStepIntervals(allSteps)
    val oldestLoaded = coveredIntervals.firstOrNull()?.startIndex
        ?: allSteps.firstOrNull { !it.isQueuedInOutbox && it.stepIndex >= 0 }?.stepIndex
        ?: 0
    val anchorItem = displayItems.getOrNull(clampedHidden) ?: displayItems.lastOrNull()
    val anchorStepIndex = anchorItem?.minStepIndexOrNull()
        ?: allSteps.lastOrNull { !it.isQueuedInOutbox && it.stepIndex >= 0 }?.stepIndex
        ?: 0

    val activeInterval = coveredIntervals.lastOrNull {
        anchorStepIndex in it.startIndex until it.endIndexExclusive
    } ?: coveredIntervals.lastOrNull()

    val contiguousBlockStartStep = activeInterval?.startIndex ?: 0
    val hasGapBefore = contiguousBlockStartStep > 0

    var contiguousItems = 0
    var estimatedRows = 0
    for (idx in (clampedHidden - 1) downTo 0) {
        val item = displayItems[idx]
        val itemMaxStep = item.maxStepIndexOrNull()
        val itemMinStep = item.minStepIndexOrNull()
        if (itemMaxStep != null && itemMaxStep < contiguousBlockStartStep) {
            break
        }
        if (itemMinStep != null && itemMinStep < contiguousBlockStartStep) {
            break
        }
        contiguousItems += 1
        estimatedRows += when (item) {
            is CascadeDisplayItem.Single -> 1
            is CascadeDisplayItem.EvidenceGroup -> {
                when {
                    item.id !in expandedEvidenceGroupIds || !item.hasExpandableRows -> 1
                    item.segments.isNotEmpty() -> 1 + item.segments.size
                    else -> 1 + minOf(item.steps.size, initialExpandedStepLimit.coerceAtLeast(1))
                }
            }
        }
    }

    return ContiguousLocalPrefixStructure(
        oldestLoadedStepIndex = oldestLoaded,
        oldestContiguousCachedStepIndex = contiguousBlockStartStep,
        contiguousHiddenDisplayItemCount = contiguousItems,
        contiguousHiddenRowEstimate = estimatedRows,
        hasRemoteGapBeforeContiguousLocal = hasGapBefore,
    )
}

/**
 * Computes contiguous cached-but-hidden local prefix height in dp, strictly stopping at the first
 * server step-index gap so items on the far side of a cache hole never delay remote gap prefetch.
 */
internal fun estimateContiguousHiddenLocalHeightDp(
    allSteps: List<CascadeStep>,
    displayItems: List<CascadeDisplayItem>,
    hiddenPrefixCount: Int,
    estimatedRowHeightDp: Float,
    expandedEvidenceGroupIds: Set<String> = emptySet(),
    initialExpandedStepLimit: Int = 30,
): ContiguousLocalPrefixMetrics = computeContiguousHiddenLocalStructure(
    allSteps = allSteps,
    displayItems = displayItems,
    hiddenPrefixCount = hiddenPrefixCount,
    expandedEvidenceGroupIds = expandedEvidenceGroupIds,
    initialExpandedStepLimit = initialExpandedStepLimit,
).toMetrics(estimatedRowHeightDp)

internal data class ChatBoundedRenderWindow(
    val visibleStartIndex: Int,
    val visibleEndIndexExclusive: Int,
    val hiddenPrefixCount: Int,
    val trimmedSuffixCount: Int,
) {
    val renderedCount: Int
        get() = (visibleEndIndexExclusive - visibleStartIndex).coerceAtLeast(0)
}

/**
 * Keeps the rendered display-item slice bounded so scrolling through 3701 / 10000 steps does not
 * permanently mount unbounded rows in memory/layout. Trims far-below-viewport tail items only when
 * reading history well above the bottom, and restores them seamlessly when scrolling back down or
 * pinning to bottom.
 */
internal fun resolveBoundedRenderWindow(
    totalDisplayItemCount: Int,
    hiddenPrefixCount: Int,
    firstVisibleRenderedDisplayIndex: Int,
    isAutoScrollPinnedToBottom: Boolean,
    disableWindowing: Boolean,
    isUnderResourcePressure: Boolean,
    maxItemsNormal: Int = AndroidChatHistoryPagingConstants.BOUNDED_WINDOW_MAX_ITEMS_NORMAL,
    maxItemsPressure: Int = AndroidChatHistoryPagingConstants.BOUNDED_WINDOW_MAX_ITEMS_PRESSURE,
): ChatBoundedRenderWindow {
    if (totalDisplayItemCount <= 0) {
        return ChatBoundedRenderWindow(0, 0, 0, 0)
    }
    val startIdx = if (disableWindowing) 0 else hiddenPrefixCount.coerceIn(0, totalDisplayItemCount)
    val availableFromStart = totalDisplayItemCount - startIdx
    if (disableWindowing || isAutoScrollPinnedToBottom) {
        return ChatBoundedRenderWindow(
            visibleStartIndex = startIdx,
            visibleEndIndexExclusive = totalDisplayItemCount,
            hiddenPrefixCount = startIdx,
            trimmedSuffixCount = 0,
        )
    }
    val maxCap = (if (isUnderResourcePressure) maxItemsPressure else maxItemsNormal)
        .coerceAtLeast(AndroidChatHistoryPagingConstants.DEFAULT_LOCAL_PAGE_ITEMS)
    if (availableFromStart <= maxCap) {
        return ChatBoundedRenderWindow(
            visibleStartIndex = startIdx,
            visibleEndIndexExclusive = totalDisplayItemCount,
            hiddenPrefixCount = startIdx,
            trimmedSuffixCount = 0,
        )
    }
    val safeVisibleIdx = firstVisibleRenderedDisplayIndex.coerceIn(0, availableFromStart - 1)
    val desiredEnd = (startIdx + maxOf(
        maxCap,
        safeVisibleIdx + AndroidChatHistoryPagingConstants.DEFAULT_LOCAL_PAGE_ITEMS +
            AndroidChatHistoryPagingConstants.BOUNDED_WINDOW_REEXPAND_MARGIN_ITEMS,
    )).coerceAtMost(totalDisplayItemCount)
    val trimmedSuffix = (totalDisplayItemCount - desiredEnd).coerceAtLeast(0)
    return ChatBoundedRenderWindow(
        visibleStartIndex = startIdx,
        visibleEndIndexExclusive = desiredEnd,
        hiddenPrefixCount = startIdx,
        trimmedSuffixCount = trimmedSuffix,
    )
}

/**
 * Deterministic monotonic-clock tracker for the 150ms local-expand loading delay threshold
 * (`ChatHistoryPagingConstants.LOCAL_EXPAND_LOADING_DELAY_MS`).
 *
 * Local folded history that completes within `<= 150ms` reveals immediately with zero loading
 * flicker; only when local preparation exceeds `150ms` while the user is at the top boundary
 * does it arm `HistoryPaginationPhase.LOADING_LOCAL_DELAYED`.
 */
internal class ChatLocalExpandDelayTracker {
    var isPending: Boolean = false
        private set
    var startedAtMonotonicMs: Long? = null
        private set
    var hasExceededDelayThreshold: Boolean = false
        private set

    fun begin(nowMonotonicMs: Long) {
        isPending = true
        startedAtMonotonicMs = nowMonotonicMs
        hasExceededDelayThreshold = false
    }

    fun poll(nowMonotonicMs: Long, isAtTopBoundary: Boolean): Boolean {
        if (!isPending) return false
        val started = startedAtMonotonicMs ?: return false
        val exceeded = HistoryPaginationTopState.shouldShowDelayedLocalLoading(
            startedAtMonotonicMs = started,
            nowMonotonicMs = nowMonotonicMs,
            isAtTopBoundary = isAtTopBoundary,
        )
        if (exceeded) {
            hasExceededDelayThreshold = true
        }
        return exceeded
    }

    fun complete() {
        isPending = false
        startedAtMonotonicMs = null
        hasExceededDelayThreshold = false
    }
}

/**
 * Resolves the unified [HistoryPaginationTopState] rendered inside Android's constant-height
 * top status slot (`CHAT_TOP_STATUS_SLOT_KEY`).
 *
 * Strictly enforces:
 * 1. Silent prefetch while away from top (`!isAtTopBoundary` -> `IDLE`, zero top spinner).
 * 2. Immediate `LOADING_REMOTE` upon arriving at top while an explicit or silent prefetch is in flight.
 * 3. Instant local expand (`<= 150ms` -> `IDLE`) vs delayed local expand (`> 150ms` at top -> `LOADING_LOCAL_DELAYED`).
 * 4. Strict isolation from initial load (`isLoadingInitialChat`) and latest sync (`isSyncingLatestSteps`).
 * 5. Hard `EXHAUSTED_EARLIEST` guards via `HistoryPaginationTopState.canEmitExhaustedEarliest` —
 *    NEVER emits `EXHAUSTED_EARLIEST` when total is unknown with unconfirmed start, paging failed,
 *    or history gaps (`missingGaps`) exist.
 */
internal fun resolveHistoryPaginationTopState(
    hiddenPrefixCount: Int,
    hasUnloadedServerHistoryPrefix: Boolean,
    isAtTopBoundary: Boolean,
    isPreparingLocalBatch: Boolean = false,
    localExpandStartedAtMonotonicMs: Long? = null,
    nowMonotonicMs: Long = 0L,
    isLocalExpandDelayElapsed: Boolean = false,
    isSilentPrefetchInFlight: Boolean = false,
    isExplicitRemoteLoadInFlight: Boolean = false,
    wasPromotedFromSilentPrefetch: Boolean = false,
    activeRequestRange: StepInterval? = null,
    failedBeforeStepIndex: Int? = null,
    errorMessage: String? = null,
    isNetworkReachable: Boolean = true,
    isHostOnline: Boolean = true,
    oldestLoadedStepIndex: Int = 0,
    knownTotalStepCount: Int = 0,
    hasConfirmedBeginningOfHistory: Boolean = false,
    missingGaps: List<StepInterval> = emptyList(),
    loadedStepsNotEmpty: Boolean = false,
    totalDisplayItemCount: Int = 0,
    hasExploredHistory: Boolean = false,
    isVerificationMode: Boolean = false,
    isAwaitingHistoricalPrefix: Boolean = false,
    isUnsentLocalDraft: Boolean = false,
): HistoryPaginationTopState {
    if (isUnsentLocalDraft || isAwaitingHistoricalPrefix) {
        return HistoryPaginationTopState(
            phase = HistoryPaginationPhase.IDLE,
            isAtTopBoundary = isAtTopBoundary,
        )
    }

    if (!isAtTopBoundary) {
        // User has not reached the top boundary: background/scroll prefetch & local prep remain silent.
        return HistoryPaginationTopState(
            phase = HistoryPaginationPhase.IDLE,
            isAtTopBoundary = false,
            isSilentPrefetchInFlight = isSilentPrefetchInFlight,
            isRemoteLoadInFlight = isExplicitRemoteLoadInFlight,
            wasPromotedFromSilentPrefetch = wasPromotedFromSilentPrefetch,
            isLocalExpandPending = isPreparingLocalBatch,
            localExpandStartedAtMonotonicMs = localExpandStartedAtMonotonicMs,
            activeRequestRange = activeRequestRange,
            failedBeforeStepIndex = failedBeforeStepIndex,
            errorMessage = errorMessage,
        )
    }

    // At top boundary: local folded history expand (150ms threshold).
    if (isPreparingLocalBatch) {
        val showDelayedLocal = isLocalExpandDelayElapsed ||
            (localExpandStartedAtMonotonicMs?.let { startedAt ->
                HistoryPaginationTopState.shouldShowDelayedLocalLoading(
                    startedAtMonotonicMs = startedAt,
                    nowMonotonicMs = nowMonotonicMs,
                    isAtTopBoundary = true,
                )
            } == true)
        return HistoryPaginationTopState(
            phase = if (showDelayedLocal) {
                HistoryPaginationPhase.LOADING_LOCAL_DELAYED
            } else {
                HistoryPaginationPhase.IDLE
            },
            isAtTopBoundary = true,
            isSilentPrefetchInFlight = isSilentPrefetchInFlight,
            isRemoteLoadInFlight = isExplicitRemoteLoadInFlight,
            wasPromotedFromSilentPrefetch = wasPromotedFromSilentPrefetch,
            isLocalExpandPending = true,
            localExpandStartedAtMonotonicMs = localExpandStartedAtMonotonicMs,
            activeRequestRange = activeRequestRange,
        )
    }

    if (hiddenPrefixCount > 0) {
        return HistoryPaginationTopState(
            phase = HistoryPaginationPhase.IDLE,
            isAtTopBoundary = true,
            isSilentPrefetchInFlight = isSilentPrefetchInFlight,
            isRemoteLoadInFlight = isExplicitRemoteLoadInFlight,
            wasPromotedFromSilentPrefetch = wasPromotedFromSilentPrefetch,
            activeRequestRange = activeRequestRange,
        )
    }

    // At top boundary with local prefix exhausted: active or promoted in-flight remote request.
    if (isExplicitRemoteLoadInFlight || isSilentPrefetchInFlight) {
        return HistoryPaginationTopState(
            phase = HistoryPaginationPhase.LOADING_REMOTE,
            isAtTopBoundary = true,
            isSilentPrefetchInFlight = isSilentPrefetchInFlight && !isExplicitRemoteLoadInFlight,
            isRemoteLoadInFlight = true,
            wasPromotedFromSilentPrefetch = wasPromotedFromSilentPrefetch ||
                (isSilentPrefetchInFlight && !isExplicitRemoteLoadInFlight),
            activeRequestRange = activeRequestRange,
        )
    }

    // Paging error at top boundary: local retry capsule (NEVER falsely falls through to exhausted).
    // Ignore stale failures whose boundary was already surpassed by a wider tail / stream update.
    // Offline comes before it: another try could only fail again.
    val isOffline = !isNetworkReachable || !isHostOnline
    val activeFailedBeforeStepIndex = failedBeforeStepIndex?.takeIf {
        !loadedStepsNotEmpty || oldestLoadedStepIndex == 0 || oldestLoadedStepIndex >= it
    }
    val activeErrorMessage = if (failedBeforeStepIndex != null && activeFailedBeforeStepIndex == null) {
        null
    } else {
        errorMessage
    }
    if (!isOffline && !activeErrorMessage.isNullOrBlank()) {
        return HistoryPaginationTopState(
            phase = HistoryPaginationPhase.RETRYABLE_ERROR,
            isAtTopBoundary = true,
            failedBeforeStepIndex = activeFailedBeforeStepIndex,
            errorMessage = activeErrorMessage,
        )
    }

    val failedBoundary = if (activeFailedBeforeStepIndex != null) {
        ChatPagingFailureBoundary(
            beforeStepIndex = activeFailedBeforeStepIndex,
            errorMessage = activeErrorMessage.orEmpty(),
            connectionGeneration = 0L,
            dataVersion = 0L,
            failedAtMonotonicMs = nowMonotonicMs,
        )
    } else {
        null
    }
    val stepMetrics = StepWindowMetrics(
        oldestLoadedStepIndex = oldestLoadedStepIndex,
        oldestContiguousCachedStepIndex = oldestLoadedStepIndex,
        knownTotalStepCount = knownTotalStepCount,
        hasUnloadedServerHistoryPrefix = hasUnloadedServerHistoryPrefix,
        hasConfirmedBeginningOfHistory = hasConfirmedBeginningOfHistory,
        missingGaps = missingGaps,
        loadedStepsNotEmpty = loadedStepsNotEmpty,
    )
    val localMetrics = LocalDisplayWindowMetrics(
        totalLocalDisplayItemCount = totalDisplayItemCount,
        hiddenLocalPrefixItemCount = hiddenPrefixCount,
        estimatedHiddenPrefixHeightPts = 0.0,
    )
    val confirmedExhausted = HistoryPaginationTopState.canEmitExhaustedEarliest(
        steps = stepMetrics,
        localWindow = localMetrics,
        failedBoundary = failedBoundary,
    )

    if (!confirmedExhausted) {
        if (isOffline) {
            return HistoryPaginationTopState(
                phase = HistoryPaginationPhase.OFFLINE_CACHED_ONLY,
                isAtTopBoundary = true,
                failedBeforeStepIndex = activeFailedBeforeStepIndex,
            )
        }
        if (activeFailedBeforeStepIndex != null) {
            return HistoryPaginationTopState(
                phase = HistoryPaginationPhase.RETRYABLE_ERROR,
                isAtTopBoundary = true,
                failedBeforeStepIndex = activeFailedBeforeStepIndex,
                errorMessage = "Failed to load earlier messages",
            )
        }
        return HistoryPaginationTopState(
            phase = HistoryPaginationPhase.IDLE,
            isAtTopBoundary = true,
        )
    }

    val showExhausted = !isVerificationMode &&
        totalDisplayItemCount > 1 &&
        (hasExploredHistory || totalDisplayItemCount > AndroidChatHistoryPagingConstants.DEFAULT_LOCAL_PAGE_ITEMS)
    return HistoryPaginationTopState(
        phase = if (showExhausted) {
            HistoryPaginationPhase.EXHAUSTED_EARLIEST
        } else {
            HistoryPaginationPhase.IDLE
        },
        isAtTopBoundary = true,
    )
}

/**
 * Per-(channel, host, network tier) rolling P90 latency tracker with separate failure/cancel
 * stats and conservative cold-start defaults.
 */
internal class ChatRemotePrepLatencyTracker(
    private val maxSamplesPerBucket: Int = 20,
) {
    private data class BucketKey(
        val channel: String,
        val hostId: String,
        val tier: NetworkQualityTier,
    )

    private class Bucket {
        val successLatenciesMs = ArrayDeque<Long>()
        var failureCount: Int = 0
        var cancelCount: Int = 0
    }

    private val buckets = HashMap<BucketKey, Bucket>()

    fun recordSuccess(
        channel: String,
        hostId: String,
        tier: NetworkQualityTier,
        durationMs: Long,
    ) {
        val bucket = buckets.getOrPut(BucketKey(channel, hostId, tier)) { Bucket() }
        if (bucket.successLatenciesMs.size >= maxSamplesPerBucket) {
            bucket.successLatenciesMs.removeFirst()
        }
        bucket.successLatenciesMs.addLast(durationMs.coerceAtLeast(1L))
    }

    fun recordFailure(channel: String, hostId: String, tier: NetworkQualityTier) {
        buckets.getOrPut(BucketKey(channel, hostId, tier)) { Bucket() }.failureCount += 1
    }

    fun recordCancel(channel: String, hostId: String, tier: NetworkQualityTier) {
        buckets.getOrPut(BucketKey(channel, hostId, tier)) { Bucket() }.cancelCount += 1
    }

    fun failureCount(channel: String, hostId: String, tier: NetworkQualityTier): Int =
        buckets[BucketKey(channel, hostId, tier)]?.failureCount ?: 0

    fun cancelCount(channel: String, hostId: String, tier: NetworkQualityTier): Int =
        buckets[BucketKey(channel, hostId, tier)]?.cancelCount ?: 0

    /**
     * Returns total estimated prep time in ms:
     * `P90(network) + DEFAULT_DECODE_MERGE_PREP_MS (60) + DEFAULT_LAYOUT_PREP_MS (40) + SAFETY_MARGIN_MS (180)`.
     */
    fun estimatedPrepTimeMs(
        channel: String,
        hostId: String,
        tier: NetworkQualityTier,
        decodeMergePrepMs: Long = AndroidChatHistoryPagingConstants.DEFAULT_DECODE_MERGE_PREP_MS,
        layoutPrepMs: Long = AndroidChatHistoryPagingConstants.DEFAULT_LAYOUT_PREP_MS,
        safetyMarginMs: Long = AndroidChatHistoryPagingConstants.SAFETY_MARGIN_MS,
    ): Long {
        val samples = buckets[BucketKey(channel, hostId, tier)]?.successLatenciesMs
        val networkP90Ms = if (samples != null && samples.isNotEmpty()) {
            val sorted = samples.sorted()
            val p90Idx = ((sorted.size - 1) * 0.9f).roundToInt().coerceIn(0, sorted.lastIndex)
            sorted[p90Idx]
        } else {
            conservativeDefaultLatencyMs(channel = channel, tier = tier)
        }
        return networkP90Ms + decodeMergePrepMs + layoutPrepMs + safetyMarginMs
    }

    private fun conservativeDefaultLatencyMs(channel: String, tier: NetworkQualityTier): Long {
        val isCloudRelay = channel.equals("CLOUD_RELAY", ignoreCase = true)
        return when (tier) {
            NetworkQualityTier.EXCELLENT_WIFI -> if (isCloudRelay) 1_200L else 180L
            NetworkQualityTier.NORMAL_WIFI -> if (isCloudRelay) 1_800L else 320L
            NetworkQualityTier.CELLULAR_5G -> if (isCloudRelay) 2_200L else 600L
            NetworkQualityTier.WEAK -> if (isCloudRelay) 2_400L else 1_800L
            NetworkQualityTier.VERY_WEAK,
            NetworkQualityTier.TEMPORARILY_UNREACHABLE -> 3_500L
        }
    }
}

internal enum class ChatHistoryPagingTriggerSource {
    POST_ENTRY_IDLE,
    SCROLL_PROGRESS,
    EXPLICIT_TOP_OR_RETRY,
}

internal data class ChatRemotePagingScopeKey(
    val accountKey: String,
    val channel: String,
    val hostId: String,
    val cascadeId: String,
    val connectionGeneration: Long,
    val dataVersion: Long,
)

internal enum class ChatRemotePagingActionKind {
    NONE,
    PREFETCH_TO_CACHE,
    EXPLICIT_LOAD,
    ADOPT_IN_FLIGHT_AS_EXPLICIT,
    CANCEL_SPECULATIVE,
}

internal data class ChatRemotePagingDecision(
    val action: ChatRemotePagingActionKind,
    val targetRange: StepInterval? = null,
    val beforeStepIndex: Int = 0,
    val requestedPageSize: Int = 0,
    val remotePrefetchThresholdDp: Float = 0f,
    val distanceToRemoteGapDp: Float = 0f,
    val etaToRemoteGapMs: Long = Long.MAX_VALUE,
    val prepTimeEstimateMs: Long = 0L,
    val reason: String = "",
)

internal data class ChatRemotePagingInput(
    val scopeKey: ChatRemotePagingScopeKey,
    val triggerSource: ChatHistoryPagingTriggerSource,
    val signal: ChatQuantizedViewportSignal,
    val contiguousLocalPrefix: ContiguousLocalPrefixMetrics,
    val hasSettledInitialScroll: Boolean,
    val hasUnloadedServerHistoryPrefix: Boolean,
    val isAutoScrollPinnedToBottom: Boolean,
    val isProgrammaticScroll: Boolean,
    val isPullRefreshing: Boolean,
    val isAwaitingHistoricalPrefix: Boolean,
    val isCascadeStreaming: Boolean,
    val isCloudSession: Boolean,
    val isVerificationMode: Boolean,
    val isAppInForeground: Boolean = true,
    val enableSpeculativePreload: Boolean = true,
    val isNetworkReachable: Boolean,
    val isNetworkingSuspended: Boolean,
    val isHostOnline: Boolean,
    val networkBudget: NetworkQualityBudget,
    val isLowPowerMode: Boolean,
    val isThermalThrottled: Boolean,
    val isMemoryUnderPressure: Boolean = false,
    val isCircuitBreakerOpen: Boolean,
    val failedBoundaryStepIndex: Int?,
    val hasAlreadyIdlePreloaded: Boolean,
    val idlePrefetchedPagesCount: Int = if (hasAlreadyIdlePreloaded) 1 else 0,
    val inFlightBeforeStepIndex: Int?,
    val inFlightIsSpeculative: Boolean,
    val inFlightScopeKey: ChatRemotePagingScopeKey?,
    val prefetchedAheadPagesCount: Int,
    val estimatedPrepTimeMs: Long,
    val wasInRemoteTriggerZone: Boolean = false,
)

/**
 * Computes effective speculative prefetch lead (`1` on normal/excellent Wi-Fi when healthy,
 * `0` on cellular/weak/very-weak or under low-power/thermal/memory/circuit-breaker/background/
 * streaming/verification guards), aligned with `ChatHistoryPagingConstants`.
 */
internal fun resolveEffectiveAdjacentPagePrefetchDepth(
    networkBudget: NetworkQualityBudget,
    isNetworkReachable: Boolean,
    isNetworkingSuspended: Boolean,
    isHostOnline: Boolean,
    isAppInForeground: Boolean,
    enableSpeculativePreload: Boolean,
    isLowPowerMode: Boolean,
    isThermalThrottled: Boolean,
    isMemoryUnderPressure: Boolean,
    isCircuitBreakerOpen: Boolean,
    isCascadeStreaming: Boolean,
    isVerificationMode: Boolean,
): Int {
    if (!isNetworkReachable ||
        isNetworkingSuspended ||
        !isHostOnline ||
        !isAppInForeground ||
        !enableSpeculativePreload ||
        isLowPowerMode ||
        isThermalThrottled ||
        isMemoryUnderPressure ||
        isCircuitBreakerOpen ||
        isCascadeStreaming ||
        isVerificationMode
    ) {
        return 0
    }
    return when (networkBudget.tier) {
        NetworkQualityTier.EXCELLENT_WIFI -> networkBudget.adjacentPagePrefetchDepth.coerceIn(0, 2)
        NetworkQualityTier.NORMAL_WIFI,
        NetworkQualityTier.CELLULAR_5G -> networkBudget.adjacentPagePrefetchDepth.coerceIn(0, 1)
        NetworkQualityTier.WEAK,
        NetworkQualityTier.VERY_WEAK,
        NetworkQualityTier.TEMPORARILY_UNREACHABLE -> 0
    }
}

/**
 * Unified single-entry remote history paging & prefetch policy covering:
 * 1. `POST_ENTRY_IDLE` (~1.2s one-shot idle prefetch)
 * 2. `SCROLL_PROGRESS` (allowed even when `hiddenPrefixCount > 0` while approaching the actual gap)
 * 3. `EXPLICIT_TOP_OR_RETRY` (immediate online load / compatible in-flight adoption, works even
 *    when speculative prefetch is disabled)
 */
internal fun evaluateUnifiedRemoteHistoryPaging(
    input: ChatRemotePagingInput,
): ChatRemotePagingDecision {
    val viewportH = input.signal.viewportHeightDp.coerceAtLeast(1f)
    val distanceToRemoteGapDp = input.signal.distanceToLocalTopDp +
        input.contiguousLocalPrefix.estimatedHiddenPrefixHeightDp
    val prepSeconds = input.estimatedPrepTimeMs.coerceAtLeast(0L) / 1000f
    val upwardV = input.signal.upwardVelocityDpPerSec
    val remotePrefetchThresholdDp = (upwardV * prepSeconds).coerceIn(
        viewportH * AndroidChatHistoryPagingConstants.REMOTE_PREFETCH_MIN_MULTIPLIER,
        viewportH * AndroidChatHistoryPagingConstants.REMOTE_PREFETCH_MAX_MULTIPLIER,
    )
    val etaToRemoteGapMs = if (upwardV > AndroidChatHistoryPagingConstants.ZERO_VELOCITY_EPSILON_DP_PER_SEC) {
        ((distanceToRemoteGapDp / upwardV) * 1000f).toLong().coerceAtLeast(0L)
    } else {
        Long.MAX_VALUE
    }
    val remoteGapStep = input.contiguousLocalPrefix.nextRemoteGapEndExclusive
    val requestedPageSize = input.networkBudget.historyPageSteps.coerceAtLeast(5)
    val targetRange = if (remoteGapStep > 0) {
        StepInterval(
            startIndex = (remoteGapStep - requestedPageSize).coerceAtLeast(0),
            endIndexExclusive = remoteGapStep,
        )
    } else {
        null
    }

    // Cancel unneeded speculative prefetch on fast downward reversal, backgrounding, or scope switch.
    if (input.inFlightBeforeStepIndex != null && input.inFlightIsSpeculative) {
        val scopeChanged = input.inFlightScopeKey != null && input.inFlightScopeKey != input.scopeKey
        val fastDownwardReversal = input.signal.signedUpwardVelocityDpPerSec <=
            AndroidChatHistoryPagingConstants.FAST_DOWNWARD_REVERSAL_CANCEL_DP_PER_SEC
        val backgrounded = !input.isAppInForeground
        val becamePinnedToBottom = input.isAutoScrollPinnedToBottom &&
            input.triggerSource != ChatHistoryPagingTriggerSource.POST_ENTRY_IDLE
        if (scopeChanged || fastDownwardReversal || backgrounded || becamePinnedToBottom) {
            return ChatRemotePagingDecision(
                action = ChatRemotePagingActionKind.CANCEL_SPECULATIVE,
                beforeStepIndex = input.inFlightBeforeStepIndex,
                remotePrefetchThresholdDp = remotePrefetchThresholdDp,
                distanceToRemoteGapDp = distanceToRemoteGapDp,
                etaToRemoteGapMs = etaToRemoteGapMs,
                prepTimeEstimateMs = input.estimatedPrepTimeMs,
                reason = when {
                    scopeChanged -> "scope_changed"
                    backgrounded -> "app_backgrounded"
                    fastDownwardReversal -> "fast_downward_reversal"
                    else -> "pinned_to_bottom"
                },
            )
        }
    }

    if (input.scopeKey.cascadeId.isBlank() ||
        !input.hasUnloadedServerHistoryPrefix ||
        remoteGapStep <= 0 ||
        targetRange == null ||
        input.isPullRefreshing ||
        input.isVerificationMode ||
        input.isAwaitingHistoricalPrefix
    ) {
        return ChatRemotePagingDecision(
            action = ChatRemotePagingActionKind.NONE,
            remotePrefetchThresholdDp = remotePrefetchThresholdDp,
            distanceToRemoteGapDp = distanceToRemoteGapDp,
            etaToRemoteGapMs = etaToRemoteGapMs,
            prepTimeEstimateMs = input.estimatedPrepTimeMs,
            reason = "ineligible_state",
        )
    }

    val online = input.isNetworkReachable && !input.isNetworkingSuspended && input.isHostOnline
    if (!online) {
        return ChatRemotePagingDecision(
            action = ChatRemotePagingActionKind.NONE,
            remotePrefetchThresholdDp = remotePrefetchThresholdDp,
            distanceToRemoteGapDp = distanceToRemoteGapDp,
            etaToRemoteGapMs = etaToRemoteGapMs,
            prepTimeEstimateMs = input.estimatedPrepTimeMs,
            reason = "offline",
        )
    }

    // 3. Explicit top reach / manual retry: never blocked by speculative budget = 0 or failed-boundary pause.
    if (input.triggerSource == ChatHistoryPagingTriggerSource.EXPLICIT_TOP_OR_RETRY) {
        if (input.inFlightBeforeStepIndex == remoteGapStep && input.inFlightScopeKey == input.scopeKey) {
            return if (input.inFlightIsSpeculative) {
                ChatRemotePagingDecision(
                    action = ChatRemotePagingActionKind.ADOPT_IN_FLIGHT_AS_EXPLICIT,
                    targetRange = targetRange,
                    beforeStepIndex = remoteGapStep,
                    requestedPageSize = requestedPageSize,
                    remotePrefetchThresholdDp = remotePrefetchThresholdDp,
                    distanceToRemoteGapDp = distanceToRemoteGapDp,
                    etaToRemoteGapMs = etaToRemoteGapMs,
                    prepTimeEstimateMs = input.estimatedPrepTimeMs,
                    reason = "adopt_compatible_in_flight",
                )
            } else {
                ChatRemotePagingDecision(
                    action = ChatRemotePagingActionKind.NONE,
                    targetRange = targetRange,
                    beforeStepIndex = remoteGapStep,
                    remotePrefetchThresholdDp = remotePrefetchThresholdDp,
                    distanceToRemoteGapDp = distanceToRemoteGapDp,
                    etaToRemoteGapMs = etaToRemoteGapMs,
                    prepTimeEstimateMs = input.estimatedPrepTimeMs,
                    reason = "already_explicit_in_flight",
                )
            }
        }
        if (input.inFlightBeforeStepIndex != null) {
            if (input.inFlightIsSpeculative) {
                // Explicit top reach / retry must never be blocked behind an incompatible speculative prefetch.
                return ChatRemotePagingDecision(
                    action = ChatRemotePagingActionKind.EXPLICIT_LOAD,
                    targetRange = targetRange,
                    beforeStepIndex = remoteGapStep,
                    requestedPageSize = requestedPageSize,
                    remotePrefetchThresholdDp = remotePrefetchThresholdDp,
                    distanceToRemoteGapDp = distanceToRemoteGapDp,
                    etaToRemoteGapMs = etaToRemoteGapMs,
                    prepTimeEstimateMs = input.estimatedPrepTimeMs,
                    reason = "supersede_incompatible_speculative",
                )
            }
            return ChatRemotePagingDecision(
                action = ChatRemotePagingActionKind.NONE,
                beforeStepIndex = remoteGapStep,
                remotePrefetchThresholdDp = remotePrefetchThresholdDp,
                distanceToRemoteGapDp = distanceToRemoteGapDp,
                etaToRemoteGapMs = etaToRemoteGapMs,
                prepTimeEstimateMs = input.estimatedPrepTimeMs,
                reason = "other_page_in_flight",
            )
        }
        return ChatRemotePagingDecision(
            action = ChatRemotePagingActionKind.EXPLICIT_LOAD,
            targetRange = targetRange,
            beforeStepIndex = remoteGapStep,
            requestedPageSize = requestedPageSize,
            remotePrefetchThresholdDp = remotePrefetchThresholdDp,
            distanceToRemoteGapDp = distanceToRemoteGapDp,
            etaToRemoteGapMs = etaToRemoteGapMs,
            prepTimeEstimateMs = input.estimatedPrepTimeMs,
            reason = "explicit_demand",
        )
    }

    // Speculative guards shared by POST_ENTRY_IDLE and SCROLL_PROGRESS.
    if (!input.hasSettledInitialScroll || input.isProgrammaticScroll) {
        return ChatRemotePagingDecision(
            action = ChatRemotePagingActionKind.NONE,
            remotePrefetchThresholdDp = remotePrefetchThresholdDp,
            distanceToRemoteGapDp = distanceToRemoteGapDp,
            etaToRemoteGapMs = etaToRemoteGapMs,
            prepTimeEstimateMs = input.estimatedPrepTimeMs,
            reason = "not_settled_or_programmatic",
        )
    }
    if (input.failedBoundaryStepIndex != null && input.failedBoundaryStepIndex == remoteGapStep) {
        return ChatRemotePagingDecision(
            action = ChatRemotePagingActionKind.NONE,
            remotePrefetchThresholdDp = remotePrefetchThresholdDp,
            distanceToRemoteGapDp = distanceToRemoteGapDp,
            etaToRemoteGapMs = etaToRemoteGapMs,
            prepTimeEstimateMs = input.estimatedPrepTimeMs,
            reason = "paused_at_failed_boundary",
        )
    }
    if (input.inFlightBeforeStepIndex != null) {
        return ChatRemotePagingDecision(
            action = ChatRemotePagingActionKind.NONE,
            remotePrefetchThresholdDp = remotePrefetchThresholdDp,
            distanceToRemoteGapDp = distanceToRemoteGapDp,
            etaToRemoteGapMs = etaToRemoteGapMs,
            prepTimeEstimateMs = input.estimatedPrepTimeMs,
            reason = "in_flight_dedup",
        )
    }

    val effectiveMaxLeadPages = resolveEffectiveAdjacentPagePrefetchDepth(
        networkBudget = input.networkBudget,
        isNetworkReachable = input.isNetworkReachable,
        isNetworkingSuspended = input.isNetworkingSuspended,
        isHostOnline = input.isHostOnline,
        isAppInForeground = input.isAppInForeground,
        enableSpeculativePreload = input.enableSpeculativePreload,
        isLowPowerMode = input.isLowPowerMode,
        isThermalThrottled = input.isThermalThrottled,
        isMemoryUnderPressure = input.isMemoryUnderPressure,
        isCircuitBreakerOpen = input.isCircuitBreakerOpen,
        isCascadeStreaming = input.isCascadeStreaming,
        isVerificationMode = input.isVerificationMode,
    )
    if (effectiveMaxLeadPages <= 0 || input.prefetchedAheadPagesCount >= effectiveMaxLeadPages) {
        return ChatRemotePagingDecision(
            action = ChatRemotePagingActionKind.NONE,
            remotePrefetchThresholdDp = remotePrefetchThresholdDp,
            distanceToRemoteGapDp = distanceToRemoteGapDp,
            etaToRemoteGapMs = etaToRemoteGapMs,
            prepTimeEstimateMs = input.estimatedPrepTimeMs,
            reason = if (effectiveMaxLeadPages <= 0) "speculative_budget_zero" else "lead_cap_reached",
        )
    }

    // 1. Post-entry idle prefetch (up to `effectiveMaxLeadPages` pages on healthy Wi-Fi).
    if (input.triggerSource == ChatHistoryPagingTriggerSource.POST_ENTRY_IDLE) {
        if (input.idlePrefetchedPagesCount >= effectiveMaxLeadPages || input.isCloudSession) {
            return ChatRemotePagingDecision(
                action = ChatRemotePagingActionKind.NONE,
                remotePrefetchThresholdDp = remotePrefetchThresholdDp,
                distanceToRemoteGapDp = distanceToRemoteGapDp,
                etaToRemoteGapMs = etaToRemoteGapMs,
                prepTimeEstimateMs = input.estimatedPrepTimeMs,
                reason = if (input.idlePrefetchedPagesCount >= effectiveMaxLeadPages) "already_idle_preloaded" else "cloud_idle_skip",
            )
        }
        if (input.contiguousLocalPrefix.contiguousHiddenDisplayItemCount >
            AndroidChatHistoryPagingConstants.DEFAULT_LOCAL_PAGE_ITEMS
        ) {
            return ChatRemotePagingDecision(
                action = ChatRemotePagingActionKind.NONE,
                remotePrefetchThresholdDp = remotePrefetchThresholdDp,
                distanceToRemoteGapDp = distanceToRemoteGapDp,
                etaToRemoteGapMs = etaToRemoteGapMs,
                prepTimeEstimateMs = input.estimatedPrepTimeMs,
                reason = "ample_local_buffer",
            )
        }
        return ChatRemotePagingDecision(
            action = ChatRemotePagingActionKind.PREFETCH_TO_CACHE,
            targetRange = targetRange,
            beforeStepIndex = remoteGapStep,
            requestedPageSize = requestedPageSize,
            remotePrefetchThresholdDp = remotePrefetchThresholdDp,
            distanceToRemoteGapDp = distanceToRemoteGapDp,
            etaToRemoteGapMs = etaToRemoteGapMs,
            prepTimeEstimateMs = input.estimatedPrepTimeMs,
            reason = "idle_one_shot_prefetch",
        )
    }

    // 2. Scroll-toward-older prefetch (allowed while hiddenPrefixCount > 0 if approaching remote gap).
    if (input.isAutoScrollPinnedToBottom) {
        return ChatRemotePagingDecision(
            action = ChatRemotePagingActionKind.NONE,
            remotePrefetchThresholdDp = remotePrefetchThresholdDp,
            distanceToRemoteGapDp = distanceToRemoteGapDp,
            etaToRemoteGapMs = etaToRemoteGapMs,
            prepTimeEstimateMs = input.estimatedPrepTimeMs,
            reason = "pinned_to_bottom",
        )
    }
    if (input.signal.direction == ChatScrollDirection.DOWNWARD_TOWARD_NEWER) {
        return ChatRemotePagingDecision(
            action = ChatRemotePagingActionKind.NONE,
            remotePrefetchThresholdDp = remotePrefetchThresholdDp,
            distanceToRemoteGapDp = distanceToRemoteGapDp,
            etaToRemoteGapMs = etaToRemoteGapMs,
            prepTimeEstimateMs = input.estimatedPrepTimeMs,
            reason = "scrolling_downward",
        )
    }

    // Zero-velocity safety: zero velocity never auto-triggers speculative remote scroll prefetch.
    val hasActiveUpwardVelocity = upwardV > AndroidChatHistoryPagingConstants.ZERO_VELOCITY_EPSILON_DP_PER_SEC
    if (!hasActiveUpwardVelocity) {
        return ChatRemotePagingDecision(
            action = ChatRemotePagingActionKind.NONE,
            remotePrefetchThresholdDp = remotePrefetchThresholdDp,
            distanceToRemoteGapDp = distanceToRemoteGapDp,
            etaToRemoteGapMs = etaToRemoteGapMs,
            prepTimeEstimateMs = input.estimatedPrepTimeMs,
            reason = "zero_velocity_idle",
        )
    }

    if (distanceToRemoteGapDp > maxOf(600f, remotePrefetchThresholdDp)) {
        return ChatRemotePagingDecision(
            action = ChatRemotePagingActionKind.NONE,
            remotePrefetchThresholdDp = remotePrefetchThresholdDp,
            distanceToRemoteGapDp = distanceToRemoteGapDp,
            etaToRemoteGapMs = etaToRemoteGapMs,
            prepTimeEstimateMs = input.estimatedPrepTimeMs,
            reason = "outside_remote_threshold",
        )
    }

    return ChatRemotePagingDecision(
        action = ChatRemotePagingActionKind.PREFETCH_TO_CACHE,
        targetRange = targetRange,
        beforeStepIndex = remoteGapStep,
        requestedPageSize = requestedPageSize,
        remotePrefetchThresholdDp = remotePrefetchThresholdDp,
        distanceToRemoteGapDp = distanceToRemoteGapDp,
        etaToRemoteGapMs = etaToRemoteGapMs,
        prepTimeEstimateMs = input.estimatedPrepTimeMs,
        reason = "scroll_eta_prefetch",
    )
}

/**
 * Tracks single-session remote relay state:
 * - Stop-no-sweep lead quota (`prefetchedAheadPagesCount`): increments when a speculative page lands
 *   in cache, and ONLY resets when the user actually advances forward into those cached items (local
 *   expansion) or requests explicit demand — NEVER auto-looping merely because a page arrived!
 * - Stale scope/generation/version rejection on conversation switch, reconnect, or rollback.
 * - Failed boundary pause until explicit retry, dataVersion change, or boundary change.
 */
internal class ChatRemoteRelaySessionTracker {
    private var lastViewportChangeMs: Long? = null

    fun allowViewportChange(nowMs: Long): Boolean {
        if (lastViewportChangeMs?.let { nowMs - it in 0L until 100L } == true) return false
        lastViewportChangeMs = nowMs
        return true
    }

    var activeScopeKey: ChatRemotePagingScopeKey? = null
        private set
    var inFlightBeforeStepIndex: Int? = null
        private set
    var inFlightIsSpeculative: Boolean = false
        private set
    var inFlightScopeKey: ChatRemotePagingScopeKey? = null
        private set
    var inFlightRange: StepInterval? = null
        private set
    var wasPromotedFromSilentPrefetch: Boolean = false
        private set
    var prefetchedAheadPagesCount: Int = 0
        private set
    var lastSpeculativeCachedBeforeStepIndex: Int? = null
        private set
    var failedBoundaryStepIndex: Int? = null
        private set
    var errorMessage: String? = null
        private set
    var hasAlreadyIdlePreloaded: Boolean = false
        private set
    var idlePrefetchedPagesCount: Int = 0
        private set
    var pendingRevealOnExplicitCompletion: Boolean = false
        private set

    val isSilentPrefetchInFlight: Boolean
        get() = inFlightBeforeStepIndex != null && inFlightIsSpeculative

    val isExplicitRemoteLoadInFlight: Boolean
        get() = inFlightBeforeStepIndex != null && !inFlightIsSpeculative

    fun syncScope(scopeKey: ChatRemotePagingScopeKey): Boolean {
        val prev = activeScopeKey
        activeScopeKey = scopeKey
        if (prev == null) return false
        val cascadeOrHostChanged = prev.cascadeId != scopeKey.cascadeId ||
            prev.hostId != scopeKey.hostId ||
            prev.channel != scopeKey.channel ||
            prev.accountKey != scopeKey.accountKey
        if (cascadeOrHostChanged) {
            resetForNewConversation(scopeKey)
            return true
        }
        if (prev.dataVersion != scopeKey.dataVersion || prev.connectionGeneration != scopeKey.connectionGeneration) {
            // Version or connection recovery clears stale failure boundary so paging can resume cleanly.
            failedBoundaryStepIndex = null
            errorMessage = null
        }
        return false
    }

    fun resetForNewConversation(scopeKey: ChatRemotePagingScopeKey? = null) {
        activeScopeKey = scopeKey
        inFlightBeforeStepIndex = null
        inFlightIsSpeculative = false
        inFlightScopeKey = null
        inFlightRange = null
        wasPromotedFromSilentPrefetch = false
        prefetchedAheadPagesCount = 0
        lastSpeculativeCachedBeforeStepIndex = null
        failedBoundaryStepIndex = null
        errorMessage = null
        hasAlreadyIdlePreloaded = false
        idlePrefetchedPagesCount = 0
        pendingRevealOnExplicitCompletion = false
    }

    fun beginRequest(
        scopeKey: ChatRemotePagingScopeKey,
        beforeStepIndex: Int,
        isSpeculative: Boolean,
        fromIdlePreload: Boolean,
        targetRange: StepInterval? = null,
    ) {
        activeScopeKey = scopeKey
        inFlightScopeKey = scopeKey
        inFlightBeforeStepIndex = beforeStepIndex
        inFlightIsSpeculative = isSpeculative
        inFlightRange = targetRange
        wasPromotedFromSilentPrefetch = false
        if (fromIdlePreload) {
            hasAlreadyIdlePreloaded = true
            idlePrefetchedPagesCount += 1
        }
        if (!isSpeculative) {
            failedBoundaryStepIndex = null
            errorMessage = null
            pendingRevealOnExplicitCompletion = true
        }
    }

    fun promoteInFlightToExplicit(): Boolean {
        if (inFlightBeforeStepIndex == null) return false
        val didPromoteFromSilent = inFlightIsSpeculative
        inFlightIsSpeculative = false
        if (didPromoteFromSilent) {
            wasPromotedFromSilentPrefetch = true
        }
        failedBoundaryStepIndex = null
        errorMessage = null
        pendingRevealOnExplicitCompletion = true
        return didPromoteFromSilent
    }

    /**
     * Records user forward progress consuming cached local items, unlocking the next speculative
     * prefetch lead slot when the user scrolls closer to the new remote gap.
     */
    fun onUserConsumedCachedPrefix() {
        if (prefetchedAheadPagesCount > 0) {
            prefetchedAheadPagesCount = (prefetchedAheadPagesCount - 1).coerceAtLeast(0)
        }
        lastSpeculativeCachedBeforeStepIndex = null
    }

    fun isBoundaryAlreadySpeculativelyCached(beforeStepIndex: Int): Boolean =
        lastSpeculativeCachedBeforeStepIndex != null && lastSpeculativeCachedBeforeStepIndex == beforeStepIndex

    /**
     * Completes an in-flight request. Returns `false` and discards state updates if the completion
     * belongs to a stale scope/generation/version.
     */
    fun completeSuccess(
        requestScopeKey: ChatRemotePagingScopeKey,
        beforeStepIndex: Int,
        newOldestContiguousStepIndex: Int,
    ): Boolean {
        val isStale = activeScopeKey != null && activeScopeKey != requestScopeKey
        val wasSpeculative = inFlightIsSpeculative
        if (inFlightScopeKey == requestScopeKey && inFlightBeforeStepIndex == beforeStepIndex) {
            inFlightBeforeStepIndex = null
            inFlightScopeKey = null
            inFlightIsSpeculative = false
            inFlightRange = null
            wasPromotedFromSilentPrefetch = false
        }
        if (isStale) {
            pendingRevealOnExplicitCompletion = false
            return false
        }
        if (newOldestContiguousStepIndex >= beforeStepIndex) {
            // Server returned no earlier steps (or ignored range): surface failure only for explicit demand,
            // and pause speculative auto-retry at this boundary.
            failedBoundaryStepIndex = beforeStepIndex
            if (!wasSpeculative) {
                errorMessage = "No earlier messages returned."
            }
            pendingRevealOnExplicitCompletion = false
            return true
        }
        failedBoundaryStepIndex = null
        errorMessage = null
        if (wasSpeculative) {
            // Stop-no-sweep: speculative arrival consumes a lead slot (up to EXCELLENT_WIFI depth 2)
            // and marks this boundary as cached so scroll events never spin re-prefetching the same boundary.
            prefetchedAheadPagesCount = (prefetchedAheadPagesCount + 1).coerceAtMost(2)
            lastSpeculativeCachedBeforeStepIndex = beforeStepIndex
            pendingRevealOnExplicitCompletion = false
        } else if (lastSpeculativeCachedBeforeStepIndex == beforeStepIndex) {
            lastSpeculativeCachedBeforeStepIndex = null
        }
        return true
    }

    fun completeFailure(
        requestScopeKey: ChatRemotePagingScopeKey,
        beforeStepIndex: Int,
        formattedError: String,
    ): Boolean {
        val isStale = activeScopeKey != null && activeScopeKey != requestScopeKey
        val wasSpeculative = inFlightIsSpeculative
        if (inFlightScopeKey == requestScopeKey && inFlightBeforeStepIndex == beforeStepIndex) {
            inFlightBeforeStepIndex = null
            inFlightScopeKey = null
            inFlightIsSpeculative = false
            inFlightRange = null
            wasPromotedFromSilentPrefetch = false
        }
        pendingRevealOnExplicitCompletion = false
        if (isStale) return false
        failedBoundaryStepIndex = beforeStepIndex
        if (!wasSpeculative) {
            errorMessage = formattedError.ifBlank { "Failed to load earlier messages" }
        }
        return true
    }

    fun completeCancelled(requestScopeKey: ChatRemotePagingScopeKey, beforeStepIndex: Int) {
        if (inFlightScopeKey == requestScopeKey && inFlightBeforeStepIndex == beforeStepIndex) {
            inFlightBeforeStepIndex = null
            inFlightScopeKey = null
            inFlightIsSpeculative = false
            inFlightRange = null
            wasPromotedFromSilentPrefetch = false
        }
        pendingRevealOnExplicitCompletion = false
    }

    fun clearExplicitRevealLatch() {
        pendingRevealOnExplicitCompletion = false
    }

    fun clearFailureBoundary() {
        failedBoundaryStepIndex = null
        errorMessage = null
    }
}

/**
 * Lightweight instrumentation metrics collector for continuous-scroll history benchmarks.
 * Zero overhead in production unless explicitly enabled via [forceEnabled] or
 * [AntigravityPerfTrace.countersEnabled].
 */
internal class ChatHistoryPagingInstrumentation(
    private val forceEnabled: Boolean = false,
) {
    private val isActive: Boolean
        get() = forceEnabled || AntigravityPerfTrace.countersEnabled

    var firstTriggerTopDistanceDp: Float? = null
        private set
    var localExpansionCount: Int = 0
        private set
    var flingPreservedExpandCount: Int = 0
        private set
    var anchorCorrectionAppliedCount: Int = 0
        private set
    var topStallCount: Int = 0
        private set
    var totalTopStallDurationMs: Long = 0L
        private set
    var remotePrefetchIssuedCount: Int = 0
        private set
    var remotePrefetchHitCount: Int = 0
        private set
    var remotePrefetchCancelledCount: Int = 0
        private set
    var remotePrefetchWastedCount: Int = 0
        private set
    var remotePrefetchWastedBytesEstimate: Long = 0L
        private set

    private val prepLatenciesMs = mutableListOf<Double>()
    private val anchorDriftsPx = mutableListOf<Int>()
    private var activeStallStartMs: Long? = null

    fun reset() {
        firstTriggerTopDistanceDp = null
        localExpansionCount = 0
        flingPreservedExpandCount = 0
        anchorCorrectionAppliedCount = 0
        topStallCount = 0
        totalTopStallDurationMs = 0L
        remotePrefetchIssuedCount = 0
        remotePrefetchHitCount = 0
        remotePrefetchCancelledCount = 0
        remotePrefetchWastedCount = 0
        remotePrefetchWastedBytesEstimate = 0L
        prepLatenciesMs.clear()
        anchorDriftsPx.clear()
        activeStallStartMs = null
    }

    fun recordLocalExpansion(
        triggerTopDistanceDp: Float,
        prepLatencyMs: Double,
        preservedFlingWithoutScrollToItem: Boolean,
        measuredAnchorDriftPx: Int,
    ) {
        if (!isActive) return
        if (firstTriggerTopDistanceDp == null) {
            firstTriggerTopDistanceDp = triggerTopDistanceDp
        }
        localExpansionCount += 1
        if (preservedFlingWithoutScrollToItem) {
            flingPreservedExpandCount += 1
        } else {
            anchorCorrectionAppliedCount += 1
        }
        prepLatenciesMs.add(prepLatencyMs.coerceAtLeast(0.0))
        anchorDriftsPx.add(abs(measuredAnchorDriftPx))
    }

    fun recordTopStallStart(monotonicNowMs: Long) {
        if (!isActive) return
        if (activeStallStartMs == null) {
            activeStallStartMs = monotonicNowMs
            topStallCount += 1
        }
    }

    fun recordTopStallEnd(monotonicNowMs: Long) {
        if (!isActive) return
        val start = activeStallStartMs ?: return
        totalTopStallDurationMs += (monotonicNowMs - start).coerceAtLeast(0L)
        activeStallStartMs = null
    }

    fun recordRemotePrefetchIssued() {
        if (!isActive) return
        remotePrefetchIssuedCount += 1
    }

    fun recordRemotePrefetchHit() {
        if (!isActive) return
        remotePrefetchHitCount += 1
    }

    fun recordRemotePrefetchCancelled(estimatedWastedBytes: Long = 0L) {
        if (!isActive) return
        remotePrefetchCancelledCount += 1
        if (estimatedWastedBytes > 0L) {
            remotePrefetchWastedCount += 1
            remotePrefetchWastedBytesEstimate += estimatedWastedBytes
        }
    }

    fun maxAnchorDriftPx(): Int = anchorDriftsPx.maxOrNull() ?: 0

    fun p90PrepLatencyMs(): Double {
        if (prepLatenciesMs.isEmpty()) return 0.0
        val sorted = prepLatenciesMs.sorted()
        val idx = ((sorted.size - 1) * 0.9).roundToInt().coerceIn(0, sorted.lastIndex)
        return sorted[idx]
    }
}

/**
 * Returns `true` when two [CascadeChatState] emissions are identical from the perspective of the
 * currently displayed chat screen — ignoring mutations to inactive conversations (e.g. background
 * preloads into `stepsByCascadeId`) and `historyPaginationTopStateByCascadeId` writebacks.
 */
internal fun areActiveChatStatesEquivalentForScreen(
    previous: CascadeChatState,
    incoming: CascadeChatState,
): Boolean {
    if (previous === incoming) return true
    if (previous.activeCascadeId != incoming.activeCascadeId) return false
    val cid = incoming.activeCascadeId
    val prevSteps = previous.stepsByCascadeId[cid]
    val nextSteps = incoming.stepsByCascadeId[cid]
    val prevItems = previous.displayItemsByCascadeId[cid]
    val nextItems = incoming.displayItemsByCascadeId[cid]
    return prevSteps === nextSteps &&
        prevItems === nextItems &&
        previous.timelineRevisionByCascadeId[cid] == incoming.timelineRevisionByCascadeId[cid] &&
        previous.isLoadingSteps == incoming.isLoadingSteps &&
        previous.isSyncingLatestSteps == incoming.isSyncingLatestSteps &&
        previous.stepLoadErrorText == incoming.stepLoadErrorText &&
        previous.pendingOutboxCount == incoming.pendingOutboxCount &&
        previous.structuredQuestions == incoming.structuredQuestions &&
        previous.expandedThinkingStepIds == incoming.expandedThinkingStepIds &&
        previous.expandedEvidenceGroupIds == incoming.expandedEvidenceGroupIds &&
        previous.collapsedLiveEvidenceGroupIds == incoming.collapsedLiveEvidenceGroupIds &&
        previous.additionalEvidenceStepsByGroup == incoming.additionalEvidenceStepsByGroup &&
        previous.draftInputText == incoming.draftInputText &&
        previous.pendingDraftConversation == incoming.pendingDraftConversation &&
        previous.composerWorkflowCommand == incoming.composerWorkflowCommand &&
        previous.lastFailedSendByCascadeId[cid] == incoming.lastFailedSendByCascadeId[cid] &&
        previous.retryingOutboxByCascadeId[cid] == incoming.retryingOutboxByCascadeId[cid] &&
        (cid in previous.inFlightForegroundSyncCascadeIds) == (cid in incoming.inFlightForegroundSyncCascadeIds) &&
        (cid in previous.inFlightSendCascadeIds) == (cid in incoming.inFlightSendCascadeIds) &&
        previous.stepFeedbackByStepId == incoming.stepFeedbackByStepId &&
        previous.pendingOptimisticStepIndicesByCascadeId[cid] == incoming.pendingOptimisticStepIndicesByCascadeId[cid] &&
        previous.isForkingConversation == incoming.isForkingConversation &&
        previous.pendingSubagentWaitingStepsByCascadeId[cid] == incoming.pendingSubagentWaitingStepsByCascadeId[cid] &&
        previous.submittingApprovalKeys == incoming.submittingApprovalKeys &&
        previous.approvalFailureByKey == incoming.approvalFailureByKey
}

/**
 * Mirrors iOS scroll-deferred live-chat gating: while the user is actively dragging or flinging
 * through history (`isScrollInProgress && !isAutoScrollPinnedToBottom`), defer pure tail
 * streaming updates so Compose never recomposes the full chat screen mid-fling, flushing
 * immediately as soon as scrolling settles or on any user interaction / history prepend.
 */
internal fun shouldDeferStreamingChatStateDuringScroll(
    current: CascadeChatState,
    incoming: CascadeChatState,
    isScrollInProgress: Boolean,
    isAutoScrollPinnedToBottom: Boolean,
    isVerificationMode: Boolean,
    isExplicitRemoteRevealPending: Boolean,
): Boolean {
    if (!isScrollInProgress || isAutoScrollPinnedToBottom || isVerificationMode || isExplicitRemoteRevealPending) {
        return false
    }
    if (current.activeCascadeId != incoming.activeCascadeId || incoming.activeCascadeId.isBlank()) {
        return false
    }
    val cid = incoming.activeCascadeId
    // Never defer history prepends (oldest loaded step index moved earlier) or empty -> populated hydration.
    val prevSteps = current.stepsByCascadeId[cid].orEmpty()
    val nextSteps = incoming.stepsByCascadeId[cid].orEmpty()
    if (prevSteps.isEmpty() != nextSteps.isEmpty()) return false
    val prevOldest = prevSteps.firstOrNull()?.stepIndex
    val nextOldest = nextSteps.firstOrNull()?.stepIndex
    if (prevOldest != nextOldest) return false

    // Only defer when all non-streaming interactive UI fields are unchanged.
    return current.isLoadingSteps == incoming.isLoadingSteps &&
        current.stepLoadErrorText == incoming.stepLoadErrorText &&
        current.pendingOutboxCount == incoming.pendingOutboxCount &&
        current.structuredQuestions == incoming.structuredQuestions &&
        current.expandedThinkingStepIds == incoming.expandedThinkingStepIds &&
        current.expandedEvidenceGroupIds == incoming.expandedEvidenceGroupIds &&
        current.collapsedLiveEvidenceGroupIds == incoming.collapsedLiveEvidenceGroupIds &&
        current.additionalEvidenceStepsByGroup == incoming.additionalEvidenceStepsByGroup &&
        current.draftInputText == incoming.draftInputText &&
        current.pendingDraftConversation == incoming.pendingDraftConversation &&
        current.composerWorkflowCommand == incoming.composerWorkflowCommand &&
        current.lastFailedSendByCascadeId[cid] == incoming.lastFailedSendByCascadeId[cid] &&
        current.retryingOutboxByCascadeId[cid] == incoming.retryingOutboxByCascadeId[cid] &&
        (cid in current.inFlightSendCascadeIds) == (cid in incoming.inFlightSendCascadeIds) &&
        current.stepFeedbackByStepId == incoming.stepFeedbackByStepId &&
        current.pendingOptimisticStepIndicesByCascadeId[cid] == incoming.pendingOptimisticStepIndicesByCascadeId[cid] &&
        current.isForkingConversation == incoming.isForkingConversation &&
        current.pendingSubagentWaitingStepsByCascadeId[cid] == incoming.pendingSubagentWaitingStepsByCascadeId[cid] &&
        current.submittingApprovalKeys == incoming.submittingApprovalKeys &&
        current.approvalFailureByKey == incoming.approvalFailureByKey
}

/**
 * Scroll-aware upstream Flow gate for [CascadeChatScreen]:
 * 1. Filters out `CascadeChatState` emissions that only changed unrelated conversations or
 *    `historyPaginationTopStateByCascadeId` BEFORE Compose ever schedules a recomposition.
 * 2. Defers pure tail streaming updates while the user is actively dragging/flinging through
 *    history (`isScrolling && !isPinnedToBottom`), coalescing them into a single emission the
 *    moment scrolling settles or any interactive state / history prepend arrives.
 *
 * A new listener always gets the stored state first: what the page shows can be older, because it was read before the
 * listening began, or because the app was away in the meantime.
 */
internal class ChatScrollLiveUpdateGate {
    @Volatile
    private var isScrolling: Boolean = false

    @Volatile
    private var isPinnedToBottom: Boolean = true

    @Volatile
    private var isExplicitRevealPending: Boolean = false

    private val flushNonce = MutableStateFlow(0L)

    fun setScrolling(scrolling: Boolean) {
        if (isScrolling == scrolling) return
        isScrolling = scrolling
        if (!scrolling) {
            flushNonce.value = flushNonce.value + 1L
        }
    }

    fun setPinnedToBottom(pinned: Boolean) {
        if (isPinnedToBottom == pinned) return
        isPinnedToBottom = pinned
        if (pinned) {
            flushNonce.value = flushNonce.value + 1L
        }
    }

    fun setExplicitRevealPending(pending: Boolean) {
        if (isExplicitRevealPending == pending) return
        isExplicitRevealPending = pending
        if (pending) {
            flushNonce.value = flushNonce.value + 1L
        }
    }

    fun gatedFlow(
        source: StateFlow<CascadeChatState>,
        isVerificationMode: () -> Boolean,
    ): Flow<CascadeChatState> = channelFlow {
        val lock = Any()
        var lastEmitted: CascadeChatState? = null
        var pendingDeferred: CascadeChatState? = null

        suspend fun emitIfChanged(candidate: CascadeChatState) {
            val shouldSend = synchronized(lock) {
                val emitted = lastEmitted
                if (emitted != null && areActiveChatStatesEquivalentForScreen(emitted, candidate)) {
                    false
                } else {
                    lastEmitted = candidate
                    pendingDeferred = null
                    true
                }
            }
            if (shouldSend) {
                send(candidate)
            }
        }

        val flushJob = launch {
            flushNonce.collect {
                val toFlush = synchronized(lock) {
                    val pending = pendingDeferred ?: return@synchronized null
                    val emitted = lastEmitted
                    if (emitted != null && shouldDeferStreamingChatStateDuringScroll(
                            current = emitted,
                            incoming = pending,
                            isScrollInProgress = isScrolling,
                            isAutoScrollPinnedToBottom = isPinnedToBottom,
                            isVerificationMode = isVerificationMode(),
                            isExplicitRemoteRevealPending = isExplicitRevealPending,
                        )
                    ) {
                        null
                    } else {
                        pendingDeferred = null
                        pending
                    }
                }
                if (toFlush != null) {
                    emitIfChanged(toFlush)
                }
            }
        }

        try {
            source
                .distinctUntilChanged(::areActiveChatStatesEquivalentForScreen)
                .collect { incoming ->
                    val deferred = synchronized(lock) {
                        val emitted = lastEmitted
                        if (emitted != null && shouldDeferStreamingChatStateDuringScroll(
                                current = emitted,
                                incoming = incoming,
                                isScrollInProgress = isScrolling,
                                isAutoScrollPinnedToBottom = isPinnedToBottom,
                                isVerificationMode = isVerificationMode(),
                                isExplicitRemoteRevealPending = isExplicitRevealPending,
                            )
                        ) {
                            pendingDeferred = incoming
                            true
                        } else {
                            pendingDeferred = null
                            false
                        }
                    }
                    if (!deferred) {
                        emitIfChanged(incoming)
                    }
                }
        } finally {
            flushJob.cancel()
        }
    }
}
