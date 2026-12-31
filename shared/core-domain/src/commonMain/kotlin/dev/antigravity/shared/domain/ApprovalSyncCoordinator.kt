package dev.antigravity.shared.domain

import dev.antigravity.shared.model.AntigravityCloudDetector
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.protocol.HostBusinessSyncState
import dev.antigravity.shared.protocol.HostSyncHealth
import dev.antigravity.shared.protocol.HostSyncHealthTracker
import dev.antigravity.shared.protocol.HostTransportState
import dev.antigravity.shared.protocol.OperationDiagnosticTrace
import dev.antigravity.shared.protocol.currentTimeMillis
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlin.math.max
import kotlin.math.min

/**
 * Stable, multi-host and subagent-scoped identity for a single pending approval gate.
 */
public data class ApprovalIdentity(
    public val accountId: String = "default",
    public val hostId: String,
    public val cascadeId: String,
    public val stepIndex: Int,
    public val interactionKey: String,
    public val trajectoryRevision: String? = null,
    public val isSubagent: Boolean = false,
    public val subagentCascadeId: String? = null,
) {
    /** Stable deduplication key scoped strictly to account + host + cascade + interactionKey. */
    public val storageKey: String
        get() = "${accountId.trim().ifEmpty { "default" }}|${hostId.trim().ifEmpty { "default-host" }}|${cascadeId.trim()}|${interactionKey.trim()}"
}

/** Source from which an approval state observation originated. */
public enum class ApprovalDiscoverySource(public val label: String) {
    SUMMARY_STREAM("summary-stream"),
    STEP_STREAM("step-stream"),
    SUMMARY_RPC("summary-rpc"),
    BOUNDED_CATCHUP("bounded-catchup"),
}

/** Authoritative lifecycle state for an approval gate. */
public enum class ApprovalLifecycleState(public val label: String) {
    DISCOVERED("discovered"),
    PENDING("pending"),
    SUBMITTING("submitting"),
    CONFIRMED("confirmed"),
    RESULT_UNKNOWN("result-unknown"),
    RECONCILING("reconciling"),
    RESOLVED("resolved"),
    CANCELLED("cancelled"),
    EXPIRED("expired"),
    SUPERSEDED("superseded");

    public val isActiveOnUi: Boolean
        get() = this == DISCOVERED ||
            this == PENDING ||
            this == SUBMITTING ||
            this == RESULT_UNKNOWN ||
            this == RECONCILING

    public val isTerminal: Boolean
        get() = this == CONFIRMED ||
            this == RESOLVED ||
            this == CANCELLED ||
            this == EXPIRED ||
            this == SUPERSEDED
}

/** Tracked approval record owned by [ApprovalSyncCoordinator]. */
public data class ApprovalRecord(
    public val identity: ApprovalIdentity,
    public val state: ApprovalLifecycleState,
    public val step: CascadeStep,
    public val title: String?,
    public val commandPreview: String?,
    public val discoveredAtMs: Long,
    public val lastVerifiedAtMs: Long,
    public val isStaleUnverified: Boolean = false,
    public val hostGeneration: Long = 0L,
    public val source: ApprovalDiscoverySource,
    public val lastFailureReason: String? = null,
    public val verifiedStepCount: Int = 0,
)

/** Outcome of pre-submission safety validation in [ApprovalSyncCoordinator.beginSubmission]. */
public sealed class ApprovalSubmissionGuardResult {
    public data class Proceed(public val record: ApprovalRecord) : ApprovalSubmissionGuardResult()
    public data object AlreadySubmitting : ApprovalSubmissionGuardResult()
    public data object AlreadyResolved : ApprovalSubmissionGuardResult()
    public data class HostMismatch(public val expectedHostId: String, public val actualHostId: String) : ApprovalSubmissionGuardResult()
    public data class CommandChanged(public val previousPreview: String, public val currentPreview: String) : ApprovalSubmissionGuardResult()
    public data class UnsupportedProtocol(public val reason: String) : ApprovalSubmissionGuardResult()
}

/** Catch-up state for an individual conversation tracked by [ApprovalSyncCoordinator]. */
public enum class ConversationCatchUpState(public val label: String) {
    IDLE("idle"),
    QUEUED("queued"),
    RUNNING("running"),
    FAILED("failed"),
    DONE("done"),
}

/** Reason a bounded catch-up item was scheduled. */
public enum class CatchUpReason(public val label: String) {
    RECONCILE_UNKNOWN_SUBMISSION("reconcile-unknown-submission"),
    KNOWN_APPROVAL_REVERIFY("known-approval-reverify"),
    OFF_TAIL_APPROVAL_VERIFY("off-tail-approval-verify"),
    ACTIVE_CHAT("active-chat"),
    RUNNING_STEP_DELTA("running-step-delta"),
    RUNNING_STALE_CHECK("running-stale-check"),
    STREAM_RECONNECT("stream-reconnect"),
    FOREGROUND_RECOVERY("foreground-recovery"),
    UNREAD_COMPLETED_VERIFY("unread-completed-verify"),
}

/** Single prioritized, strictly bounded step verification request. */
public data class ApprovalCatchUpPlanItem(
    public val cascadeId: String,
    public val hostId: String,
    public val priority: Int,
    public val fetchStartIndex: Int,
    public val fetchCount: Int,
    public val reason: CatchUpReason,
    public val targetApprovalStepIndex: Int? = null,
)

/** Known approvals and uncertain submissions must still be verified under pressure. */
internal fun ApprovalCatchUpPlanItem.shouldDefer(foregroundBusy: Boolean, stalled: Boolean, waiting: Boolean): Boolean =
    priority >= 2 && !waiting && (foregroundBusy || stalled)

/** Per-conversation sync coverage & staleness record for diagnostics and bounded planning. */
public data class ConversationSyncRecord(
    public val cascadeId: String,
    public val hostId: String,
    public val summaryStatus: CortexStepStatus = CortexStepStatus.UNSPECIFIED,
    public val summaryStepCount: Int = 0,
    public val latestLocalStepIndex: Int = -1,
    public val coveredRanges: List<IntRange> = emptyList(),
    public val pendingWaitingCount: Int = 0,
    public val lastStepVerifiedAtMs: Long? = null,
    public val lastApprovalVerifiedAtMs: Long? = null,
    public val catchUpState: ConversationCatchUpState = ConversationCatchUpState.IDLE,
    public val lastQueueWaitMs: Long = 0L,
    public val lastFailure: String? = null,
    public val nextRetryAtMs: Long? = null,
    public val consecutiveFailures: Int = 0,
    public val homePresentation: String = "idle",
    public val isBackgroundWorking: Boolean = false,
    internal val lastFocusedSummaryAtMs: Long? = null,
    internal val lastQuietCheckAtMs: Long? = null,
) {
    public fun coversStepIndex(stepIndex: Int): Boolean =
        coveredRanges.any { stepIndex in it }
}

/** Privacy-safe approval lifecycle stage breadcrumb (never logs command text, messages, or secrets). */
public data class ApprovalLifecycleEvent(
    public val timestampMs: Long,
    public val stage: String,
    public val hostTag: String,
    public val cidTag: String,
    public val stepIndex: Int?,
    public val generation: Long,
    public val source: String,
    public val outcome: String,
    public val reason: String? = null,
)

/** Automated anomalies emitted in diagnostics reports. */
public enum class SyncDiagnosticAnomaly(public val code: String) {
    TARGET_MISMATCH("TARGET_MISMATCH"),
    SYNC_STALE("SYNC_STALE"),
    APPROVAL_CATCHUP_MISSING("APPROVAL_CATCHUP_MISSING"),
    APPROVAL_QUEUE_STARVATION("APPROVAL_QUEUE_STARVATION"),
    WAITING_DECODE_MISSING("WAITING_DECODE_MISSING"),
    WAITING_OVERWRITTEN("WAITING_OVERWRITTEN"),
    APPROVAL_RENDER_MISSING("APPROVAL_RENDER_MISSING"),
    RECOVERY_INCOMPLETE("RECOVERY_INCOMPLETE"),
}

/** Immutable snapshot of approval store metrics and active records. */
public data class ApprovalSyncStateSnapshot(
    public val recordsByKey: Map<String, ApprovalRecord> = emptyMap(),
    public val conversationsByKey: Map<String, ConversationSyncRecord> = emptyMap(),
    public val pendingDebtHostIds: Set<String> = emptySet(),
    public val discoveredTotal: Long = 0L,
    public val resolvedTotal: Long = 0L,
    public val suppressedDuplicates: Long = 0L,
    public val catchUpScheduled: Long = 0L,
    public val catchUpSucceeded: Long = 0L,
    public val catchUpFailed: Long = 0L,
    public val overwrittenGuardHits: Long = 0L,
    public val lastHomeRenderedCascadeIdsByHost: Map<String, Set<String>> = emptyMap(),
) {
    public fun activeApprovals(hostId: String? = null, cascadeId: String? = null): List<ApprovalRecord> {
        val normHost = hostId?.trim()?.takeIf { it.isNotEmpty() }
        val normCid = cascadeId?.trim()?.takeIf { it.isNotEmpty() }
        return recordsByKey.values
            .filter { rec ->
                rec.state.isActiveOnUi &&
                    (normHost == null || rec.identity.hostId == normHost) &&
                    (normCid == null || rec.identity.cascadeId == normCid ||
                        AntigravityCloudDetector.matchesCascadeIdentifier(rec.identity.cascadeId, normCid))
            }
            .sortedWith(compareBy<ApprovalRecord> { it.discoveredAtMs }.thenBy { it.identity.stepIndex })
    }
}

/**
 * Single source of truth for approval discovery, anti-overwrite protection, lifecycle transitions,
 * bounded running-session catch-up planning, multi-host isolation, and anonymized diagnostics.
 */
public class ApprovalSyncCoordinator(
    private val clockMs: () -> Long = { currentTimeMillis() },
    private val runningQueueStaleMs: Long = DEFAULT_RUNNING_QUEUE_STALE_MS,
    private val runningPriorityVerifyStaleMs: Long = DEFAULT_RUNNING_PRIORITY_VERIFY_STALE_MS,
    private val maxBoundedCatchUpSteps: Int = DEFAULT_MAX_BOUNDED_CATCHUP_STEPS,
) {
    private val _state = MutableStateFlow(ApprovalSyncStateSnapshot())
    public val state: StateFlow<ApprovalSyncStateSnapshot> = _state.asStateFlow()

    private val _lifecycleEvents = MutableStateFlow<List<ApprovalLifecycleEvent>>(emptyList())
    public val lifecycleEvents: StateFlow<List<ApprovalLifecycleEvent>> = _lifecycleEvents.asStateFlow()

    /** True only while this host's subscription is delivering decoded Jetbox rows. */
    internal var hasApprovalPush: (String) -> Boolean = { false }

    /**
     * Optional callback invoked when a live summary indicates a tracked pending approval may have
     * already been resolved on Desktop (e.g. status left WAITING/BLOCKED, IDLE/UNSPECIFIED, or
     * stepCount advanced past the waiting step), triggering immediate bounded step verification.
     */
    public var onImmediateVerificationNeeded: ((hostId: String) -> Unit)? = null

    /** Returns active UI-visible approval records optionally filtered by [hostId] and/or [cascadeId]. */
    public fun activePendingApprovals(hostId: String? = null, cascadeId: String? = null): List<ApprovalRecord> =
        _state.value.activeApprovals(hostId = hostId, cascadeId = cascadeId)

    public fun hasPendingApproval(cascadeId: String, hostId: String? = null): Boolean =
        activePendingApprovals(hostId = hostId, cascadeId = cascadeId).isNotEmpty()

    /**
     * Marks a host as having unfinished business-sync catch-up debt (e.g. after backgrounding,
     * stream disconnect, host switch, or recovery failure). Debt is NEVER cleared merely because
     * a socket or heartbeat connected — only when actual business verification succeeds.
     */
    public fun markHostCatchUpDebt(hostId: String, reason: String, nowMs: Long = clockMs()) {
        val cleanHost = normalizeHost(hostId)
        _state.update { prev ->
            val updatedRecords = prev.recordsByKey.mapValues { (_, rec) ->
                if (rec.identity.hostId == cleanHost && rec.state.isActiveOnUi) {
                    rec.copy(isStaleUnverified = true)
                } else {
                    rec
                }
            }
            prev.copy(
                recordsByKey = updatedRecords,
                pendingDebtHostIds = prev.pendingDebtHostIds + cleanHost,
            )
        }
        recordLifecycleEvent(
            stage = "catchup-debt-marked",
            hostId = cleanHost,
            cascadeId = null,
            stepIndex = null,
            generation = 0L,
            source = "lifecycle",
            outcome = "pending",
            reason = reason,
            nowMs = nowMs,
        )
    }

    /**
     * Ingests a batch of summaries from a live stream or summary RPC strictly scoped to [hostId].
     *
     * Anti-overwrite invariants:
     * - Ordinary `RUNNING` summaries or summaries omitting approval fields NEVER clear known approvals.
     * - Host B's summaries NEVER mutate Host A's approvals.
     * - Duplicate arrival of the same approval increments `suppressedDuplicates` without duplicating items.
     */
    public fun onSummaryBatchReceived(
        hostId: String,
        summaries: List<CascadeSummary>,
        generation: Long = 0L,
        source: ApprovalDiscoverySource = ApprovalDiscoverySource.SUMMARY_RPC,
        accountId: String = "default",
        nowMs: Long = clockMs(),
    ) {
        val cleanHost = normalizeHost(hostId)
        val hostsNeedingImmediateVerify = linkedSetOf<String>()
        _state.update { prev ->
            val records = prev.recordsByKey.toMutableMap()
            val convs = prev.conversationsByKey.toMutableMap()
            var discoveredDelta = 0L
            var resolvedDelta = 0L
            var duplicateDelta = 0L

            for (summary in summaries) {
                val cid = summary.cascadeId.trim()
                if (cid.isEmpty()) continue
                val effectiveHost = summary.originInstanceUuid?.trim()?.takeIf { it.isNotEmpty() }
                    ?: if (summary.isCloud) "cloud" else cleanHost
                val convKey = conversationKey(effectiveHost, cid)
                val existingConv = convs[convKey] ?: ConversationSyncRecord(cascadeId = cid, hostId = effectiveHost)
                val incomingWaitingKeys = hashSetOf<String>()

                // Upsert any explicit waiting steps carried on the summary.
                for (ws in summary.pendingWaitingSteps) {
                    if (!ws.isWaitingForUser) continue
                    incomingWaitingKeys.add(ws.waitingInteractionKey)
                    val identity = buildIdentity(
                        accountId = accountId,
                        hostId = effectiveHost,
                        cascadeId = cid,
                        step = ws,
                        trajectoryRevision = summary.trajectoryId,
                    )
                    val existingRec = records[identity.storageKey]
                    if (existingRec != null && existingRec.state.isActiveOnUi) {
                        duplicateDelta += 1L
                        records[identity.storageKey] = existingRec.copy(
                            step = ws,
                            title = extractApprovalTitle(ws) ?: existingRec.title,
                            commandPreview = extractCommandPreview(ws) ?: existingRec.commandPreview,
                            lastVerifiedAtMs = nowMs,
                            isStaleUnverified = false,
                            hostGeneration = max(existingRec.hostGeneration, generation),
                            verifiedStepCount = max(existingRec.verifiedStepCount, max(summary.stepCount, ws.stepIndex + 1)),
                        )
                    } else if (existingRec != null && existingRec.state.isTerminal &&
                        (nowMs - existingRec.lastVerifiedAtMs) in 0L..TERMINAL_RESURRECTION_COOLDOWN_MS
                    ) {
                        // A recently resolved/cancelled approval must not be resurrected by a lagging
                        // summary stream or RPC frame carrying the pre-resolution waiting step.
                        duplicateDelta += 1L
                    } else if (existingRec == null || existingRec.state.isTerminal) {
                        discoveredDelta += 1L
                        records[identity.storageKey] = ApprovalRecord(
                            identity = identity,
                            state = ApprovalLifecycleState.PENDING,
                            step = ws,
                            title = extractApprovalTitle(ws) ?: summary.pendingInteractionTitle,
                            commandPreview = extractCommandPreview(ws),
                            discoveredAtMs = nowMs,
                            lastVerifiedAtMs = nowMs,
                            isStaleUnverified = false,
                            hostGeneration = generation,
                            source = source,
                            verifiedStepCount = max(summary.stepCount, ws.stepIndex + 1),
                        )
                        recordLifecycleEvent(
                            stage = "approval-store-committed",
                            hostId = effectiveHost,
                            cascadeId = cid,
                            stepIndex = ws.stepIndex,
                            generation = generation,
                            source = source.label,
                            outcome = "discovered",
                            nowMs = nowMs,
                        )
                    }
                }

                // Authoritative terminal summaries (DONE/ERROR/CANCELLED) whose stepCount advanced past a
                // previously known approval resolve it; RUNNING/IN_PROGRESS/PENDING/UNSPECIFIED NEVER clear it
                // blindly, but immediately trigger targeted bounded step verification when Desktop signals
                // that the approval may have been resolved on PC.
                val isAuthoritativeTerminal = summary.status == CortexStepStatus.DONE ||
                    summary.status == CortexStepStatus.ERROR ||
                    summary.status == CortexStepStatus.CANCELLED
                if (isAuthoritativeTerminal && summary.pendingWaitingSteps.isEmpty()) {
                    for ((key, rec) in records.entries.toList()) {
                        if (rec.identity.hostId == effectiveHost &&
                            matchesCascade(rec.identity.cascadeId, cid) &&
                            rec.state.isActiveOnUi &&
                            rec.state != ApprovalLifecycleState.SUBMITTING &&
                            summary.stepCount > rec.identity.stepIndex
                        ) {
                            val terminalState = if (summary.status == CortexStepStatus.CANCELLED) {
                                ApprovalLifecycleState.CANCELLED
                            } else {
                                ApprovalLifecycleState.RESOLVED
                            }
                            records[key] = rec.copy(
                                state = terminalState,
                                lastVerifiedAtMs = nowMs,
                                isStaleUnverified = false,
                            )
                            resolvedDelta += 1L
                            recordLifecycleEvent(
                                stage = "approval-resolved",
                                hostId = effectiveHost,
                                cascadeId = cid,
                                stepIndex = rec.identity.stepIndex,
                                generation = generation,
                                source = source.label,
                                outcome = terminalState.label,
                                reason = "authoritative-terminal-summary",
                                nowMs = nowMs,
                            )
                        }
                    }
                } else {
                    val leftWaitingOrIdle = summary.pendingWaitingSteps.isEmpty() &&
                        summary.status != CortexStepStatus.WAITING &&
                        summary.status != CortexStepStatus.BLOCKED &&
                        (existingConv.summaryStatus == CortexStepStatus.WAITING ||
                            existingConv.summaryStatus == CortexStepStatus.BLOCKED ||
                            summary.status == CortexStepStatus.UNSPECIFIED)
                    for ((key, rec) in records.entries.toList()) {
                        if (rec.identity.hostId != effectiveHost ||
                            !matchesCascade(rec.identity.cascadeId, cid) ||
                            !rec.state.isActiveOnUi ||
                            rec.state == ApprovalLifecycleState.SUBMITTING ||
                            rec.identity.interactionKey in incomingWaitingKeys
                        ) {
                            continue
                        }
                        val verifiedBaseline = max(rec.identity.stepIndex + 1, rec.verifiedStepCount)
                        val stepsAdvancedPastWaiting = summary.stepCount > verifiedBaseline
                        if (stepsAdvancedPastWaiting || leftWaitingOrIdle) {
                            if (!rec.isStaleUnverified) {
                                records[key] = rec.copy(isStaleUnverified = true)
                            }
                            if (effectiveHost != "cloud") {
                                hostsNeedingImmediateVerify.add(effectiveHost)
                            }
                        }
                    }
                }

                val activeForCid = records.values.count {
                    it.identity.hostId == effectiveHost && matchesCascade(it.identity.cascadeId, cid) && it.state.isActiveOnUi
                }
                val isRunning = summary.status == CortexStepStatus.IN_PROGRESS || summary.status == CortexStepStatus.PENDING
                val coveredByPush = hasApprovalPush(effectiveHost)
                val hasUnfetchedStepGap = summary.stepCount > existingConv.latestLocalStepIndex + 1
                val presentation = when {
                    activeForCid > 0 || summary.status == CortexStepStatus.WAITING || summary.status == CortexStepStatus.BLOCKED -> "waiting"
                    isRunning && !coveredByPush && existingConv.lastStepVerifiedAtMs != null &&
                        (nowMs - existingConv.lastStepVerifiedAtMs) > runningPriorityVerifyStaleMs -> "stale-running"
                    isRunning -> "running"
                    summary.isBackgroundWorking -> "background-running"
                    else -> "idle"
                }
                val isCompletedWithoutApproval = isAuthoritativeTerminal && activeForCid == 0
                val nextCatchUpState = when {
                    activeForCid > 0 && records.values.any {
                        it.identity.hostId == effectiveHost && matchesCascade(it.identity.cascadeId, cid) && it.isStaleUnverified
                    } -> ConversationCatchUpState.QUEUED
                    coveredByPush && activeForCid == 0 && existingConv.catchUpState == ConversationCatchUpState.QUEUED ->
                        ConversationCatchUpState.IDLE
                    isRunning && !coveredByPush && hasUnfetchedStepGap -> ConversationCatchUpState.QUEUED
                    isCompletedWithoutApproval &&
                        (existingConv.catchUpState == ConversationCatchUpState.QUEUED ||
                            existingConv.catchUpState == ConversationCatchUpState.FAILED) -> ConversationCatchUpState.DONE
                    else -> existingConv.catchUpState
                }
                convs[convKey] = existingConv.copy(
                    summaryStatus = summary.status,
                    summaryStepCount = max(existingConv.summaryStepCount, summary.stepCount),
                    pendingWaitingCount = activeForCid,
                    catchUpState = nextCatchUpState,
                    lastFailure = if (isCompletedWithoutApproval) null else existingConv.lastFailure,
                    nextRetryAtMs = if (isCompletedWithoutApproval) null else existingConv.nextRetryAtMs,
                    consecutiveFailures = if (isCompletedWithoutApproval) 0 else existingConv.consecutiveFailures,
                    homePresentation = presentation,
                    isBackgroundWorking = summary.isBackgroundWorking,
                    // An isolated update can be the only signal that the existing last step changed.
                    // Snapshot batches must leave unrelated tails alone.
                    lastFocusedSummaryAtMs = if (summaries.size == 1 && isRunning &&
                        existingConv.summaryStepCount == summary.stepCount && existingConv.lastStepVerifiedAtMs != null
                    ) nowMs else existingConv.lastFocusedSummaryAtMs,
                )
            }

            val nextDebt = prev.pendingDebtHostIds.filterTo(linkedSetOf()) { debtHost ->
                convs.values.any {
                    it.hostId == debtHost &&
                        (it.catchUpState == ConversationCatchUpState.QUEUED || it.catchUpState == ConversationCatchUpState.FAILED)
                } || records.values.any {
                    it.identity.hostId == debtHost && it.state.isActiveOnUi && it.isStaleUnverified
                }
            }

            prev.copy(
                recordsByKey = records,
                conversationsByKey = convs,
                pendingDebtHostIds = nextDebt,
                discoveredTotal = prev.discoveredTotal + discoveredDelta,
                resolvedTotal = prev.resolvedTotal + resolvedDelta,
                suppressedDuplicates = prev.suppressedDuplicates + duplicateDelta,
            )
        }
        recordLifecycleEvent(
            stage = "summary-received",
            hostId = cleanHost,
            cascadeId = summaries.firstOrNull()?.cascadeId,
            stepIndex = null,
            generation = generation,
            source = source.label,
            outcome = "count=${summaries.size}",
            nowMs = nowMs,
        )
        if (hostsNeedingImmediateVerify.isNotEmpty()) {
            val callback = onImmediateVerificationNeeded
            if (callback != null) {
                for (verifyHost in hostsNeedingImmediateVerify) {
                    callback.invoke(verifyHost)
                }
            }
        }
    }

    /**
     * Ingests a live step slice or snapshot strictly scoped to [hostId] and [cascadeId].
     *
     * Partial-page protection:
     * - A historical page `[coveredStartIndex, coveredEndExclusive)` NEVER clears an approval outside that range.
     * - A latest tail page that does NOT cover an existing approval's `stepIndex` keeps that approval active
     *   (marked `isStaleUnverified = true`) so targeted verification around `stepIndex` can verify it.
     * - Only resolves an approval when its exact `stepIndex` is observed non-waiting, a later step in the same
     *   turn supersedes it, or a complete tail snapshot confirms no waiting step remains.
     */
    public fun onStepPageReceived(
        hostId: String,
        cascadeId: String,
        steps: List<CascadeStep>,
        coveredStartIndex: Int,
        coveredEndExclusive: Int,
        totalStepCount: Int? = null,
        isSnapshotComplete: Boolean = false,
        generation: Long = 0L,
        source: ApprovalDiscoverySource = ApprovalDiscoverySource.BOUNDED_CATCHUP,
        accountId: String = "default",
        trajectoryRevision: String? = null,
        nowMs: Long = clockMs(),
    ) {
        val cleanHost = normalizeHost(hostId)
        val cid = cascadeId.trim()
        if (cid.isEmpty()) return

        val stepsByIdx = steps.associateBy { it.stepIndex }
        val activeMainWaitings = CascadeStep.activeMainWaitingSteps(steps)
        val effectiveStart = if (coveredStartIndex >= 0) coveredStartIndex else (steps.minOfOrNull { it.stepIndex } ?: 0)
        val effectiveEnd = max(coveredEndExclusive, CascadeStep.coveredStepExtent(steps))
        val sliceRange = if (effectiveEnd > effectiveStart) effectiveStart until effectiveEnd else IntRange.EMPTY
        val effectiveTotal = max(totalStepCount ?: 0, effectiveEnd)

        _state.update { prev ->
            val records = prev.recordsByKey.toMutableMap()
            val convs = prev.conversationsByKey.toMutableMap()
            var discoveredDelta = 0L
            var resolvedDelta = 0L
            var duplicateDelta = 0L
            var guardHitsDelta = 0L

            // 1. Upsert every active waiting step discovered in this slice.
            for (ws in activeMainWaitings) {
                val identity = buildIdentity(
                    accountId = accountId,
                    hostId = cleanHost,
                    cascadeId = cid,
                    step = ws,
                    trajectoryRevision = trajectoryRevision,
                )
                val existing = records[identity.storageKey]
                if (existing != null && existing.state.isActiveOnUi) {
                    duplicateDelta += 1L
                    val nextState = if (existing.state == ApprovalLifecycleState.RECONCILING ||
                        existing.state == ApprovalLifecycleState.RESULT_UNKNOWN
                    ) {
                        ApprovalLifecycleState.PENDING
                    } else {
                        existing.state
                    }
                    records[identity.storageKey] = existing.copy(
                        state = nextState,
                        step = ws,
                        title = extractApprovalTitle(ws) ?: existing.title,
                        commandPreview = extractCommandPreview(ws) ?: existing.commandPreview,
                        lastVerifiedAtMs = nowMs,
                        isStaleUnverified = false,
                        hostGeneration = max(existing.hostGeneration, generation),
                        source = source,
                        verifiedStepCount = max(existing.verifiedStepCount, max(effectiveTotal, ws.stepIndex + 1)),
                    )
                } else {
                    discoveredDelta += 1L
                    records[identity.storageKey] = ApprovalRecord(
                        identity = identity,
                        state = ApprovalLifecycleState.PENDING,
                        step = ws,
                        title = extractApprovalTitle(ws),
                        commandPreview = extractCommandPreview(ws),
                        discoveredAtMs = nowMs,
                        lastVerifiedAtMs = nowMs,
                        isStaleUnverified = false,
                        hostGeneration = generation,
                        source = source,
                        verifiedStepCount = max(effectiveTotal, ws.stepIndex + 1),
                    )
                    recordLifecycleEvent(
                        stage = "waiting-decoded",
                        hostId = cleanHost,
                        cascadeId = cid,
                        stepIndex = ws.stepIndex,
                        generation = generation,
                        source = source.label,
                        outcome = "discovered",
                        nowMs = nowMs,
                    )
                }
            }

            // 2. Reconcile existing active approvals for this host + cascade WITHOUT letting partial slices wipe them.
            val activeKeysInSlice = activeMainWaitings.map { it.waitingInteractionKey }.toSet()
            for ((key, rec) in records.entries.toList()) {
                if (rec.identity.hostId != cleanHost || !matchesCascade(rec.identity.cascadeId, cid)) continue
                if (!rec.state.isActiveOnUi || rec.identity.isSubagent) continue
                if (rec.identity.interactionKey in activeKeysInSlice) continue

                val stepAtIdx = stepsByIdx[rec.identity.stepIndex]
                val stepIsCoveredBySlice = rec.identity.stepIndex in sliceRange
                val supersededByLaterStep = CascadeStep.isSupersededWaitingStep(rec.step, steps)

                when {
                    stepAtIdx != null && !stepAtIdx.isWaitingForUser -> {
                        val terminalState = when (stepAtIdx.status) {
                            CortexStepStatus.CANCELLED -> ApprovalLifecycleState.CANCELLED
                            else -> ApprovalLifecycleState.RESOLVED
                        }
                        records[key] = rec.copy(
                            state = terminalState,
                            step = stepAtIdx,
                            lastVerifiedAtMs = nowMs,
                            isStaleUnverified = false,
                        )
                        resolvedDelta += 1L
                        recordLifecycleEvent(
                            stage = "approval-resolved",
                            hostId = cleanHost,
                            cascadeId = cid,
                            stepIndex = rec.identity.stepIndex,
                            generation = generation,
                            source = source.label,
                            outcome = terminalState.label,
                            reason = "step-status-${stepAtIdx.status.name.lowercase()}",
                            nowMs = nowMs,
                        )
                    }
                    supersededByLaterStep -> {
                        records[key] = rec.copy(
                            state = ApprovalLifecycleState.SUPERSEDED,
                            lastVerifiedAtMs = nowMs,
                            isStaleUnverified = false,
                        )
                        resolvedDelta += 1L
                        recordLifecycleEvent(
                            stage = "approval-resolved",
                            hostId = cleanHost,
                            cascadeId = cid,
                            stepIndex = rec.identity.stepIndex,
                            generation = generation,
                            source = source.label,
                            outcome = "superseded",
                            nowMs = nowMs,
                        )
                    }
                    isSnapshotComplete && stepIsCoveredBySlice -> {
                        records[key] = rec.copy(
                            state = ApprovalLifecycleState.RESOLVED,
                            lastVerifiedAtMs = nowMs,
                            isStaleUnverified = false,
                        )
                        resolvedDelta += 1L
                    }
                    !stepIsCoveredBySlice -> {
                        // Partial page or tail page did NOT cover this known approval stepIndex:
                        // retain it and mark staleUnverified so targeted bounded verification checks it!
                        guardHitsDelta += 1L
                        records[key] = rec.copy(isStaleUnverified = true)
                    }
                }
            }

            // 3. Update per-conversation sync coverage ranges and verification timestamps.
            val convKey = conversationKey(cleanHost, cid)
            val existingConv = convs[convKey] ?: ConversationSyncRecord(cascadeId = cid, hostId = cleanHost)
            val mergedRanges = mergeRanges(existingConv.coveredRanges, sliceRange)
            val maxObservedStepIdx = max(
                existingConv.latestLocalStepIndex,
                steps.maxOfOrNull { it.stepIndex } ?: -1,
            )
            val activeForCid = records.values.count {
                it.identity.hostId == cleanHost && matchesCascade(it.identity.cascadeId, cid) && it.state.isActiveOnUi
            }
            val stillHasUnverifiedApproval = records.values.any {
                it.identity.hostId == cleanHost && matchesCascade(it.identity.cascadeId, cid) &&
                    it.state.isActiveOnUi && it.isStaleUnverified
            }
            val verifiedTail = effectiveTotal == 0 || effectiveEnd >= effectiveTotal
            val nextCatchUpState = if (stillHasUnverifiedApproval) {
                ConversationCatchUpState.QUEUED
            } else if (verifiedTail) {
                ConversationCatchUpState.DONE
            } else {
                existingConv.catchUpState
            }
            val presentation = when {
                activeForCid > 0 -> "waiting"
                existingConv.summaryStatus == CortexStepStatus.IN_PROGRESS ||
                    existingConv.summaryStatus == CortexStepStatus.PENDING -> "running"
                else -> "idle"
            }
            convs[convKey] = existingConv.copy(
                summaryStepCount = max(existingConv.summaryStepCount, effectiveTotal),
                latestLocalStepIndex = maxObservedStepIdx,
                lastQuietCheckAtMs = if (maxObservedStepIdx > existingConv.latestLocalStepIndex) null else existingConv.lastQuietCheckAtMs,
                coveredRanges = mergedRanges,
                pendingWaitingCount = activeForCid,
                lastStepVerifiedAtMs = nowMs,
                lastApprovalVerifiedAtMs = if (verifiedTail || !stillHasUnverifiedApproval) nowMs else existingConv.lastApprovalVerifiedAtMs,
                catchUpState = nextCatchUpState,
                lastFailure = null,
                nextRetryAtMs = null,
                consecutiveFailures = 0,
                homePresentation = presentation,
            )

            // Clear host catch-up debt only if no active stale/queued conversations remain on this host.
            val remainingHostWork = convs.values.any {
                it.hostId == cleanHost && (it.catchUpState == ConversationCatchUpState.QUEUED || it.catchUpState == ConversationCatchUpState.FAILED)
            } || records.values.any {
                it.identity.hostId == cleanHost && it.state.isActiveOnUi && it.isStaleUnverified
            }
            val nextDebt = if (remainingHostWork) prev.pendingDebtHostIds else prev.pendingDebtHostIds - cleanHost

            prev.copy(
                recordsByKey = records,
                conversationsByKey = convs,
                pendingDebtHostIds = nextDebt,
                discoveredTotal = prev.discoveredTotal + discoveredDelta,
                resolvedTotal = prev.resolvedTotal + resolvedDelta,
                suppressedDuplicates = prev.suppressedDuplicates + duplicateDelta,
                overwrittenGuardHits = prev.overwrittenGuardHits + guardHitsDelta,
            )
        }
        recordLifecycleEvent(
            stage = "step-received",
            hostId = cleanHost,
            cascadeId = cid,
            stepIndex = steps.lastOrNull()?.stepIndex,
            generation = generation,
            source = source.label,
            outcome = "slice=$effectiveStart..$effectiveEnd,waiting=${activeMainWaitings.size}",
            nowMs = nowMs,
        )
    }

    /**
     * Projects tracked active approvals onto a merged [CascadeSummary] so an incoming `RUNNING`
     * summary, incomplete delta summary, or stale cache can NEVER hide a known pending approval.
     */
    public fun projectSummaryWithTrackedApprovals(
        summary: CascadeSummary,
        hostId: String? = null,
    ): CascadeSummary {
        val effectiveHost = summary.originInstanceUuid?.trim()?.takeIf { it.isNotEmpty() }
            ?: hostId?.trim()?.takeIf { it.isNotEmpty() }
            ?: if (summary.isCloud) "cloud" else null
        val active = activePendingApprovals(hostId = effectiveHost, cascadeId = summary.cascadeId)
        if (active.isEmpty()) return summary

        val existingKeys = summary.pendingWaitingSteps.map { it.waitingInteractionKey }.toMutableSet()
        val combinedWaitingSteps = summary.pendingWaitingSteps.toMutableList()
        for (rec in active) {
            if (existingKeys.add(rec.identity.interactionKey)) {
                combinedWaitingSteps.add(rec.step)
            }
        }
        val preferredTitle = summary.pendingInteractionTitle?.takeIf { it.isNotBlank() }
            ?: active.lastOrNull()?.title
            ?: active.lastOrNull()?.commandPreview
        val nextStatus = if (summary.status == CortexStepStatus.WAITING || summary.status == CortexStepStatus.BLOCKED) {
            summary.status
        } else {
            CortexStepStatus.WAITING
        }
        return summary.copy(
            status = nextStatus,
            pendingInteractionTitle = preferredTitle,
            pendingWaitingSteps = combinedWaitingSteps,
        )
    }

    /**
     * Unified Home & Badge predicate: returns every non-archived summary in [summaries] that
     * genuinely needs user attention (from either summary status/fields or [ApprovalSyncCoordinator]).
     * Every UI surface (Home cards, Home count, Sidebar badge, Activity sheet) MUST use this.
     */
    public fun waitingApprovalSummaries(
        summaries: List<CascadeSummary>,
        excludedCascadeIds: Set<String> = emptySet(),
    ): List<CascadeSummary> = summaries
        .filter { summary ->
            !summary.isArchived &&
                summary.cascadeId !in excludedCascadeIds &&
                isSummaryWaitingForApproval(summary)
        }
        .sortedBy { it.updatedAtEpochMs }

    public fun isSummaryWaitingForApproval(summary: CascadeSummary): Boolean {
        if (summary.status == CortexStepStatus.WAITING || summary.status == CortexStepStatus.BLOCKED) {
            return true
        }
        if (!summary.pendingInteractionTitle.isNullOrBlank()) return true
        if (summary.pendingWaitingSteps.any { it.isWaitingForUser }) return true
        return hasPendingApproval(
            cascadeId = summary.cascadeId,
            hostId = summary.originInstanceUuid?.takeIf { it.isNotBlank() }
                ?: if (summary.isCloud) "cloud" else null,
        )
    }

    /**
     * Returns `true` when [stepIndex] in [cascadeId] on [hostId] was confirmed by a live RPC or
     * stream frame within [maxAgeMs] (never true for unverified disk/cache state).
     */
    public fun isStepFreshlyVerified(
        hostId: String,
        cascadeId: String,
        stepIndex: Int,
        maxAgeMs: Long = 10_000L,
        nowMs: Long = clockMs(),
    ): Boolean {
        val cid = cascadeId.trim()
        if (cid.isEmpty() || stepIndex < 0 || maxAgeMs <= 0L) return false
        val cleanHost = normalizeHost(hostId)
        val snap = _state.value
        val freshRecord = snap.recordsByKey.values.any { rec ->
            rec.identity.hostId == cleanHost &&
                matchesCascade(rec.identity.cascadeId, cid) &&
                rec.identity.stepIndex == stepIndex &&
                rec.state.isActiveOnUi &&
                !rec.isStaleUnverified &&
                (nowMs - rec.lastVerifiedAtMs) in 0L..maxAgeMs
        }
        if (freshRecord) return true
        val conv = snap.conversationsByKey[conversationKey(cleanHost, cid)] ?: return false
        val verifiedAt = conv.lastStepVerifiedAtMs ?: return false
        return conv.coversStepIndex(stepIndex) && (nowMs - verifiedAt) in 0L..maxAgeMs
    }

    /**
     * Whether an approval listed for [cascadeId] contradicts [reference]. A rewind reuses step numbers,
     * so a recent read of the number alone does not confirm the request.
     */
    internal fun contradicts(reference: ApprovalRequestReference, hostId: String, cascadeId: String): Boolean {
        val cid = cascadeId.trim()
        val cleanHost = normalizeHost(hostId)
        return _state.value.recordsByKey.values.any { rec ->
            rec.identity.hostId == cleanHost &&
                matchesCascade(rec.identity.cascadeId, cid) &&
                rec.state.isActiveOnUi &&
                reference.isContradictedBy(rec.step)
        }
    }

    /**
     * Stricter freshness predicate for shell `RUN_COMMAND` pre-execution checks:
     * returns `true` ONLY when [stepIndex] was directly confirmed from a live step payload
     * (`STEP_STREAM` or `BOUNDED_CATCHUP`, never summary-only or disk cache) within [maxAgeMs],
     * has not been marked stale, and (when [expectedStep] is provided) still matches the exact
     * same pending action.
     */
    public fun isStepFreshlyVerifiedFromLiveSteps(
        hostId: String,
        cascadeId: String,
        stepIndex: Int,
        expectedStep: CascadeStep? = null,
        maxAgeMs: Long = 10_000L,
        nowMs: Long = clockMs(),
    ): Boolean {
        val cid = cascadeId.trim()
        if (cid.isEmpty() || stepIndex < 0 || maxAgeMs <= 0L) return false
        val cleanHost = normalizeHost(hostId)
        val snap = _state.value
        val matchingActive = snap.recordsByKey.values.filter { rec ->
            rec.identity.hostId == cleanHost &&
                matchesCascade(rec.identity.cascadeId, cid) &&
                rec.identity.stepIndex == stepIndex &&
                rec.state.isActiveOnUi
        }
        if (matchingActive.any { it.isStaleUnverified }) return false
        return matchingActive.any { rec ->
            (rec.source == ApprovalDiscoverySource.STEP_STREAM ||
                rec.source == ApprovalDiscoverySource.BOUNDED_CATCHUP) &&
                (nowMs - rec.lastVerifiedAtMs) in 0L..maxAgeMs &&
                (expectedStep == null || expectedStep.samePendingAction(rec.step))
        }
    }

    /**
     * Pre-submission safety gate enforcing Section 9 invariants:
     * - Verifies account, host, generation, cascade, step, interactionKey, and pending state.
     * - Deduplicates rapid taps (`AlreadySubmitting`).
     * - Rejects cross-host submission (`HostMismatch`).
     * - Rejects mutated command text (`CommandChanged`).
     */
    public fun beginSubmission(
        identity: ApprovalIdentity,
        activeHostId: String,
        currentGeneration: Long,
        expectedCommandPreview: String? = null,
        nowMs: Long = clockMs(),
    ): ApprovalSubmissionGuardResult {
        val cleanActiveHost = normalizeHost(activeHostId)
        if (identity.hostId != cleanActiveHost) {
            return ApprovalSubmissionGuardResult.HostMismatch(
                expectedHostId = identity.hostId,
                actualHostId = cleanActiveHost,
            )
        }
        var result: ApprovalSubmissionGuardResult = ApprovalSubmissionGuardResult.AlreadyResolved
        _state.update { prev ->
            val current = prev.recordsByKey[identity.storageKey]
            if (current == null || current.state.isTerminal) {
                result = ApprovalSubmissionGuardResult.AlreadyResolved
                return@update prev
            }
            if (current.state == ApprovalLifecycleState.SUBMITTING) {
                result = ApprovalSubmissionGuardResult.AlreadySubmitting
                return@update prev
            }
            if (currentGeneration > 0L && current.hostGeneration > 0L && currentGeneration < current.hostGeneration) {
                result = ApprovalSubmissionGuardResult.HostMismatch(
                    expectedHostId = "${current.identity.hostId}@gen${current.hostGeneration}",
                    actualHostId = "$cleanActiveHost@gen$currentGeneration",
                )
                return@update prev
            }
            val expectedTrim = expectedCommandPreview?.trim().orEmpty()
            val liveTrim = current.commandPreview?.trim().orEmpty()
            if (expectedTrim.isNotEmpty() && liveTrim.isNotEmpty() && expectedTrim != liveTrim) {
                result = ApprovalSubmissionGuardResult.CommandChanged(
                    previousPreview = expectedTrim,
                    currentPreview = liveTrim,
                )
                return@update prev
            }
            val submitting = current.copy(
                state = ApprovalLifecycleState.SUBMITTING,
                lastFailureReason = null,
            )
            result = ApprovalSubmissionGuardResult.Proceed(submitting)
            prev.copy(recordsByKey = prev.recordsByKey + (identity.storageKey to submitting))
        }
        recordLifecycleEvent(
            stage = "user-submitted",
            hostId = identity.hostId,
            cascadeId = identity.cascadeId,
            stepIndex = identity.stepIndex,
            generation = currentGeneration,
            source = "user",
            outcome = result::class.simpleName ?: "unknown",
            nowMs = nowMs,
        )
        return result
    }

    public fun markSubmissionConfirmed(
        identity: ApprovalIdentity,
        nowMs: Long = clockMs(),
    ) {
        val cleanHost = normalizeHost(identity.hostId)
        val cleanCid = identity.cascadeId.trim()
        _state.update { prev ->
            val matchedKey = when {
                identity.storageKey in prev.recordsByKey -> identity.storageKey
                else -> prev.recordsByKey.entries.firstOrNull { (_, rec) ->
                    rec.state.isActiveOnUi &&
                        rec.identity.hostId == cleanHost &&
                        matchesCascade(rec.identity.cascadeId, cleanCid) &&
                        (rec.identity.interactionKey == identity.interactionKey ||
                            rec.identity.stepIndex == identity.stepIndex)
                }?.key
            } ?: return@update prev
            val current = prev.recordsByKey[matchedKey] ?: return@update prev
            val updated = current.copy(
                state = ApprovalLifecycleState.RESOLVED,
                lastVerifiedAtMs = nowMs,
                isStaleUnverified = false,
                lastFailureReason = null,
            )
            val nextRecords = prev.recordsByKey + (matchedKey to updated)
            val convKey = conversationKey(cleanHost, cleanCid)
            val existingConv = prev.conversationsByKey[convKey]
            val nextConvs = if (existingConv != null) {
                val remainingActive = nextRecords.values.count {
                    it.identity.hostId == cleanHost &&
                        matchesCascade(it.identity.cascadeId, cleanCid) &&
                        it.state.isActiveOnUi
                }
                val nextPresentation = when {
                    remainingActive > 0 -> "waiting"
                    existingConv.summaryStatus == CortexStepStatus.CANCELLED ||
                        existingConv.summaryStatus == CortexStepStatus.DONE ||
                        existingConv.summaryStatus == CortexStepStatus.ERROR -> "idle"
                    else -> "running"
                }
                prev.conversationsByKey + (
                    convKey to existingConv.copy(
                        pendingWaitingCount = remainingActive,
                        lastApprovalVerifiedAtMs = nowMs,
                        homePresentation = nextPresentation,
                    )
                )
            } else {
                prev.conversationsByKey
            }
            prev.copy(
                recordsByKey = nextRecords,
                conversationsByKey = nextConvs,
                resolvedTotal = prev.resolvedTotal + if (!current.state.isTerminal) 1L else 0L,
            )
        }
        recordLifecycleEvent(
            stage = "server-confirmed",
            hostId = identity.hostId,
            cascadeId = identity.cascadeId,
            stepIndex = identity.stepIndex,
            generation = 0L,
            source = "rpc",
            outcome = "resolved",
            nowMs = nowMs,
        )
    }

    /**
     * Marks an approval submission as `RESULT_UNKNOWN -> RECONCILING` (e.g. HTTP 504 / timeout / disconnect).
     * Never blindly auto-retries; schedules targeted bounded reconciliation on that exact step first.
     */
    public fun markSubmissionResultUnknown(
        identity: ApprovalIdentity,
        reason: String,
        nowMs: Long = clockMs(),
    ) {
        _state.update { prev ->
            val current = prev.recordsByKey[identity.storageKey] ?: return@update prev
            val updated = current.copy(
                state = ApprovalLifecycleState.RECONCILING,
                isStaleUnverified = true,
                lastFailureReason = reason,
            )
            val convKey = conversationKey(identity.hostId, identity.cascadeId)
            val conv = prev.conversationsByKey[convKey] ?: ConversationSyncRecord(
                cascadeId = identity.cascadeId,
                hostId = identity.hostId,
            )
            prev.copy(
                recordsByKey = prev.recordsByKey + (identity.storageKey to updated),
                conversationsByKey = prev.conversationsByKey + (
                    convKey to conv.copy(
                        catchUpState = ConversationCatchUpState.QUEUED,
                        lastFailure = reason,
                    )
                ),
                pendingDebtHostIds = prev.pendingDebtHostIds + identity.hostId,
            )
        }
        recordLifecycleEvent(
            stage = "submission-result-unknown",
            hostId = identity.hostId,
            cascadeId = identity.cascadeId,
            stepIndex = identity.stepIndex,
            generation = 0L,
            source = "rpc",
            outcome = "reconciling",
            reason = reason,
            nowMs = nowMs,
        )
    }

    /**
     * Marks an approval submission as failed before execution (e.g. 503 offline), returning to PENDING.
     */
    public fun markSubmissionFailedPreExecution(
        identity: ApprovalIdentity,
        reason: String,
    ) {
        _state.update { prev ->
            val current = prev.recordsByKey[identity.storageKey] ?: return@update prev
            if (current.state.isTerminal) return@update prev
            prev.copy(
                recordsByKey = prev.recordsByKey + (
                    identity.storageKey to current.copy(
                        state = ApprovalLifecycleState.PENDING,
                        lastFailureReason = reason,
                    )
                ),
            )
        }
    }

    /**
     * Fallback only while this host lacks Jetbox delivery. A waiting interaction can replace
     * a step in place. Prefer a focused update, then rotate through quiet tails by deadline.
     */
    internal fun nextQuietTail(
        hostId: String,
        summaries: List<CascadeSummary>,
        nowMs: Long = clockMs(),
    ): ApprovalCatchUpPlanItem? {
        if (hasApprovalPush(hostId)) return null
        val snap = _state.value
        var earliest = Long.MAX_VALUE
        var candidate: CascadeSummary? = null
        for (summary in summaries) {
            if (summary.isArchived || summary.isCloud || summary.stepCount <= 0 ||
                (summary.status != CortexStepStatus.IN_PROGRESS && summary.status != CortexStepStatus.PENDING) ||
                !belongsToHost(summary, hostId) || summary.pendingWaitingSteps.isNotEmpty()
            ) continue
            val conv = snap.conversationsByKey[conversationKey(hostId, summary.cascadeId)] ?: continue
            if (conv.pendingWaitingCount != 0 || conv.nextRetryAtMs != null ||
                conv.summaryStepCount != summary.stepCount || conv.catchUpState == ConversationCatchUpState.FAILED
            ) continue
            // Rows first seen on Jetbox may not have a local page when the stream drops.
            val recoveringGap = hostId in snap.pendingDebtHostIds &&
                conv.catchUpState == ConversationCatchUpState.IDLE && conv.latestLocalStepIndex + 1 < summary.stepCount
            val verifiedTail = conv.catchUpState == ConversationCatchUpState.DONE &&
                conv.latestLocalStepIndex + 1 == summary.stepCount && conv.lastStepVerifiedAtMs != null
            if (!recoveringGap && !verifiedTail) continue
            val verified = conv.lastStepVerifiedAtMs ?: 0L
            // Back off after the first unchanged read. A new step resets this, while a
            // focused update can bring the check forward only once per cooldown.
            val ageRequired = when {
                (conv.lastFocusedSummaryAtMs ?: 0L) > verified -> FOCUSED_TAIL_MIN_AGE_MS
                conv.lastQuietCheckAtMs == null -> QUIET_TAIL_MIN_AGE_MS
                else -> UNCHANGED_TAIL_MIN_AGE_MS
            }
            val cooldownEnd = conv.lastQuietCheckAtMs?.plus(QUIET_TAIL_MIN_AGE_MS) ?: 0L
            val due = max(verified + ageRequired, cooldownEnd)
            if (due <= nowMs && due < earliest) {
                earliest = due
                candidate = summary
            }
        }
        val target = candidate ?: return null
        val count = minOf(DELTA_OVERLAP_STEPS, target.stepCount, maxBoundedCatchUpSteps)
        return ApprovalCatchUpPlanItem(
            cascadeId = target.cascadeId, hostId = hostId, priority = 4,
            fetchStartIndex = target.stepCount - count, fetchCount = count,
            reason = CatchUpReason.RUNNING_STALE_CHECK,
        )
    }

    internal fun recordQuietTailCheck(item: ApprovalCatchUpPlanItem, nowMs: Long = clockMs()) {
        val key = conversationKey(item.hostId, item.cascadeId)
        _state.update { prev ->
            val conv = prev.conversationsByKey[key] ?: return@update prev
            prev.copy(
                conversationsByKey = prev.conversationsByKey + (key to conv.copy(lastQuietCheckAtMs = nowMs)),
                catchUpScheduled = prev.catchUpScheduled + 1,
            )
        }
        recordLifecycleEvent(
            stage = "catchup-scheduled", hostId = item.hostId, cascadeId = item.cascadeId,
            stepIndex = null, generation = 0L, source = "quiet-tail",
            outcome = "range=${item.fetchStartIndex}..${item.fetchStartIndex + item.fetchCount}", nowMs = nowMs,
        )
    }

    /**
     * Builds a prioritized, strictly bounded catch-up plan for [hostId].
     *
     * Guaranteed invariants:
     * - NEVER emits `fetchStartIndex = 0` on long conversations (caps every fetch to [maxBoundedCatchUpSteps]).
     * - Prioritizes reconciling unknown submissions and unverified/off-tail known approvals first.
     * - Covers non-open `RUNNING` conversations whose `stepCount` grew OR whose step verification is stale
     *   (`>= runningPriorityVerifyStaleMs`, catching unchanged-stepCount status transitions to WAITING).
     * - Skips completed + read conversations completely (zero wasted polling).
     * - Respects exponential backoff (`nextRetryAtMs`) to prevent retry storms.
     */
    public fun planBoundedCatchUp(
        hostId: String,
        activeCascadeId: String?,
        summaries: List<CascadeSummary>,
        reason: CatchUpReason = CatchUpReason.RUNNING_STALE_CHECK,
        nowMs: Long = clockMs(),
        maxItems: Int = 6,
    ): List<ApprovalCatchUpPlanItem> = planCatchUpBatch(
        hostId, activeCascadeId, summaries, reason, maxItems, emptySet(), nowMs,
    )

    internal fun planCatchUpBatch(
        hostId: String,
        activeCascadeId: String?,
        summaries: List<CascadeSummary>,
        reason: CatchUpReason,
        maxItems: Int,
        attempted: Set<String>,
        nowMs: Long = clockMs(),
    ): List<ApprovalCatchUpPlanItem> {
        val cleanHost = normalizeHost(hostId)
        val snap = _state.value
        val plan = mutableListOf<ApprovalCatchUpPlanItem>()
        val seenCids = hashSetOf<String>()

        fun addBoundedItem(
            cid: String,
            priority: Int,
            startIndex: Int,
            count: Int,
            itemReason: CatchUpReason,
            targetStep: Int? = null,
        ) {
            if (cid in attempted || !seenCids.add(cid)) return
            val safeCount = count.coerceIn(1, maxBoundedCatchUpSteps)
            val safeStart = startIndex.coerceAtLeast(0)
            plan.add(
                ApprovalCatchUpPlanItem(
                    cascadeId = cid,
                    hostId = cleanHost,
                    priority = priority,
                    fetchStartIndex = safeStart,
                    fetchCount = safeCount,
                    reason = itemReason,
                    targetApprovalStepIndex = targetStep,
                ),
            )
        }

        val pushHealthy = hasApprovalPush(cleanHost)
        // Returning to the foreground alone does not create a gap on a still-live subscription.
        val recovery = reason == CatchUpReason.STREAM_RECONNECT

        // Priority 1: Reconciling unknown-result submissions & off-tail / stale / Desktop-progressed approvals.
        val hostApprovals = snap.activeApprovals(hostId = cleanHost)
        for (rec in hostApprovals) {
            val conv = snap.conversationsByKey[conversationKey(cleanHost, rec.identity.cascadeId)]
            if (conv?.nextRetryAtMs != null && nowMs < conv.nextRetryAtMs) continue
            val isReconciling = rec.state == ApprovalLifecycleState.RECONCILING ||
                rec.state == ApprovalLifecycleState.RESULT_UNKNOWN
            val verifiedBaseline = max(rec.identity.stepIndex + 1, rec.verifiedStepCount)
            val summaryProgressedPastWaiting = conv != null && (
                conv.summaryStepCount > verifiedBaseline ||
                    conv.summaryStatus == CortexStepStatus.UNSPECIFIED
                )
            val needsVerify = isReconciling || rec.isStaleUnverified || summaryProgressedPastWaiting ||
                ((!pushHealthy || recovery) && nowMs - rec.lastVerifiedAtMs >= runningPriorityVerifyStaleMs)
            if (!needsVerify) continue
            val targetStep = rec.identity.stepIndex
            val windowStart = max(0, targetStep - 2)
            val desiredCount = if (conv != null && conv.summaryStepCount > windowStart) {
                min(maxBoundedCatchUpSteps, max(6, conv.summaryStepCount - windowStart))
            } else {
                min(maxBoundedCatchUpSteps, 6)
            }
            val itemReason = when {
                isReconciling -> CatchUpReason.RECONCILE_UNKNOWN_SUBMISSION
                conv != null && conv.summaryStepCount > targetStep + maxBoundedCatchUpSteps -> CatchUpReason.OFF_TAIL_APPROVAL_VERIFY
                else -> CatchUpReason.KNOWN_APPROVAL_REVERIFY
            }
            addBoundedItem(
                cid = rec.identity.cascadeId,
                priority = if (isReconciling) 0 else 1,
                startIndex = windowStart,
                count = desiredCount,
                itemReason = itemReason,
                targetStep = targetStep,
            )
        }

        // Jetbox delivers waitingSteps even when the row remains RUNNING and stepCount is
        // unchanged. Only missing details need hydration. Contradictions are handled above.
        val hostSummaries = summaries.filter { summary ->
            if (summary.isArchived || !belongsToHost(summary, cleanHost)) return@filter false
            if (!pushHealthy || recovery) return@filter true
            (summary.status == CortexStepStatus.WAITING || summary.status == CortexStepStatus.BLOCKED) &&
                summary.pendingWaitingSteps.none { it.isWaitingForUser } &&
                (snap.conversationsByKey[conversationKey(cleanHost, summary.cascadeId)]?.pendingWaitingCount ?: 0) == 0
        }

        // Priority 2: Active open conversation (if it belongs to this host and has a gap or is active).
        val cleanActiveCid = activeCascadeId?.trim()?.takeIf { it.isNotEmpty() }
        if (cleanActiveCid != null) {
            val activeSummary = hostSummaries.firstOrNull { matchesCascade(it.cascadeId, cleanActiveCid) }
            if (activeSummary != null) {
                val conv = snap.conversationsByKey[conversationKey(cleanHost, activeSummary.cascadeId)]
                val canRetry = conv?.nextRetryAtMs == null || nowMs >= conv.nextRetryAtMs
                val localExtent = (conv?.latestLocalStepIndex ?: -1) + 1
                val hasGap = activeSummary.stepCount > localExtent
                val isActiveStatus = activeSummary.status == CortexStepStatus.IN_PROGRESS ||
                    activeSummary.status == CortexStepStatus.PENDING ||
                    activeSummary.status == CortexStepStatus.WAITING ||
                    activeSummary.status == CortexStepStatus.BLOCKED
                val forceOnRecovery = reason == CatchUpReason.FOREGROUND_RECOVERY || reason == CatchUpReason.STREAM_RECONNECT
                val approvalDue = conv?.lastApprovalVerifiedAtMs?.let {
                    nowMs - it !in 0L until runningQueueStaleMs
                } ?: true
                val hasTrackedApproval = snap.activeApprovals(hostId = cleanHost, cascadeId = activeSummary.cascadeId).isNotEmpty()
                val urgent = (activeSummary.status == CortexStepStatus.WAITING ||
                    activeSummary.status == CortexStepStatus.BLOCKED) && !hasTrackedApproval
                if (canRetry && (hasGap || urgent || (isActiveStatus && approvalDue) || forceOnRecovery)) {
                    val (start, count) = computeBoundedDeltaRange(
                        localExtent = localExtent,
                        serverStepCount = activeSummary.stepCount,
                    )
                    addBoundedItem(
                        cid = activeSummary.cascadeId,
                        priority = 2,
                        startIndex = start,
                        count = count,
                        itemReason = CatchUpReason.ACTIVE_CHAT,
                    )
                }
            }
        }

        // Priority 3 & 4: Running conversations (stepCount advanced OR stale without verification).
        val runningSummaries = hostSummaries
            .filter { it.status == CortexStepStatus.IN_PROGRESS || it.status == CortexStepStatus.PENDING || it.status == CortexStepStatus.WAITING || it.status == CortexStepStatus.BLOCKED }
            .sortedByDescending { it.updatedAtEpochMs }

        for (summary in runningSummaries) {
            val conv = snap.conversationsByKey[conversationKey(cleanHost, summary.cascadeId)]
            if (conv?.nextRetryAtMs != null && nowMs < conv.nextRetryAtMs) continue
            val localExtent = (conv?.latestLocalStepIndex ?: -1) + 1
            val hasStepGap = summary.stepCount > localExtent
            val lastVerified = conv?.lastStepVerifiedAtMs
            val ageSinceVerify = if (lastVerified != null) (nowMs - lastVerified).coerceAtLeast(0L) else Long.MAX_VALUE
            val isRecoveryTrigger = reason == CatchUpReason.FOREGROUND_RECOVERY ||
                reason == CatchUpReason.STREAM_RECONNECT ||
                // One failed sibling keeps host debt outstanding. It cannot invalidate a verified tail.
                (cleanHost in snap.pendingDebtHostIds && conv?.catchUpState != ConversationCatchUpState.DONE)
            val isWaitingOrBlocked = summary.status == CortexStepStatus.WAITING ||
                summary.status == CortexStepStatus.BLOCKED
            val hasTrackedApproval = isWaitingOrBlocked &&
                snap.activeApprovals(hostId = cleanHost, cascadeId = summary.cascadeId).isNotEmpty()
            val needsUnverifiedWaitingDiscovery = isWaitingOrBlocked && !hasTrackedApproval
            val shouldCheck = hasStepGap ||
                needsUnverifiedWaitingDiscovery ||
                isRecoveryTrigger ||
                ageSinceVerify >= runningPriorityVerifyStaleMs ||
                (ageSinceVerify >= runningQueueStaleMs && conv?.catchUpState == ConversationCatchUpState.QUEUED)

            if (shouldCheck) {
                val (start, count) = computeBoundedDeltaRange(
                    localExtent = localExtent,
                    serverStepCount = summary.stepCount,
                )
                val itemPriority = when {
                    hasStepGap || summary.status == CortexStepStatus.WAITING -> 3
                    else -> 4
                }
                val itemReason = when {
                    hasStepGap -> CatchUpReason.RUNNING_STEP_DELTA
                    isRecoveryTrigger -> reason
                    else -> CatchUpReason.RUNNING_STALE_CHECK
                }
                addBoundedItem(
                    cid = summary.cascadeId,
                    priority = itemPriority,
                    startIndex = start,
                    count = count,
                    itemReason = itemReason,
                )
            }
        }

        // Priority 5: Unread completed conversations on foreground/reconnect recovery (never read+completed!).
        if (reason == CatchUpReason.FOREGROUND_RECOVERY || reason == CatchUpReason.STREAM_RECONNECT) {
            val unreadDone = hostSummaries
                .filter { it.isUnread && it.status == CortexStepStatus.DONE }
                .sortedByDescending { it.updatedAtEpochMs }
                .take(2)
            for (summary in unreadDone) {
                val conv = snap.conversationsByKey[conversationKey(cleanHost, summary.cascadeId)]
                if (conv?.nextRetryAtMs != null && nowMs < conv.nextRetryAtMs) continue
                val localExtent = (conv?.latestLocalStepIndex ?: -1) + 1
                if (summary.stepCount > localExtent) {
                    val (start, count) = computeBoundedDeltaRange(localExtent, summary.stepCount)
                    addBoundedItem(
                        cid = summary.cascadeId,
                        priority = 5,
                        startIndex = start,
                        count = count,
                        itemReason = CatchUpReason.UNREAD_COMPLETED_VERIFY,
                    )
                }
            }
        }

        val limited = plan
            .sortedWith(compareBy<ApprovalCatchUpPlanItem> { it.priority }.thenBy { it.cascadeId })
            .take(maxItems.coerceAtLeast(1))

        if (limited.isNotEmpty()) {
            _state.update { prev ->
                val updatedConvs = prev.conversationsByKey.toMutableMap()
                for (item in limited) {
                    val key = conversationKey(cleanHost, item.cascadeId)
                    val existing = updatedConvs[key] ?: ConversationSyncRecord(cascadeId = item.cascadeId, hostId = cleanHost)
                    updatedConvs[key] = existing.copy(catchUpState = ConversationCatchUpState.QUEUED)
                }
                prev.copy(
                    conversationsByKey = updatedConvs,
                    catchUpScheduled = prev.catchUpScheduled + limited.size,
                )
            }
            for (item in limited) {
                recordLifecycleEvent(
                    stage = "catchup-scheduled",
                    hostId = cleanHost,
                    cascadeId = item.cascadeId,
                    stepIndex = item.targetApprovalStepIndex,
                    generation = 0L,
                    source = item.reason.label,
                    outcome = "range=${item.fetchStartIndex}..${item.fetchStartIndex + item.fetchCount}",
                    nowMs = nowMs,
                )
            }
        }
        return limited
    }

    /**
     * Records outcome of executing a bounded catch-up item.
     * On failure: keeps unfinished debt and applies adaptive exponential backoff (15s, 30s, 60s + jitter).
     */
    public fun recordCatchUpOutcome(
        hostId: String,
        cascadeId: String,
        succeeded: Boolean,
        queueWaitMs: Long = 0L,
        failureReason: String? = null,
        nowMs: Long = clockMs(),
    ) {
        val cleanHost = normalizeHost(hostId)
        val cid = cascadeId.trim()
        if (cid.isEmpty()) return
        _state.update { prev ->
            val key = conversationKey(cleanHost, cid)
            val existing = prev.conversationsByKey[key] ?: ConversationSyncRecord(cascadeId = cid, hostId = cleanHost)
            val nextConvs = prev.conversationsByKey.toMutableMap()
            if (succeeded) {
                nextConvs[key] = existing.copy(
                    catchUpState = ConversationCatchUpState.DONE,
                    lastQueueWaitMs = queueWaitMs.coerceAtLeast(0L),
                    lastFailure = null,
                    nextRetryAtMs = null,
                    consecutiveFailures = 0,
                )
                prev.copy(
                    conversationsByKey = nextConvs,
                    catchUpSucceeded = prev.catchUpSucceeded + 1L,
                )
            } else {
                val nextFailures = existing.consecutiveFailures + 1
                val backoffMs = adaptiveBackoffMs(nextFailures, cid)
                nextConvs[key] = existing.copy(
                    catchUpState = ConversationCatchUpState.FAILED,
                    lastQueueWaitMs = queueWaitMs.coerceAtLeast(0L),
                    lastFailure = failureReason ?: "unknown",
                    nextRetryAtMs = nowMs + backoffMs,
                    consecutiveFailures = nextFailures,
                )
                prev.copy(
                    conversationsByKey = nextConvs,
                    pendingDebtHostIds = prev.pendingDebtHostIds + cleanHost,
                    catchUpFailed = prev.catchUpFailed + 1L,
                )
            }
        }
    }

    /**
     * Reports which cascadeIds are currently visible as pending approval cards on Home,
     * enabling automatic `APPROVAL_RENDER_MISSING` detection in diagnostics.
     */
    public fun recordHomeRenderedApprovals(
        hostId: String,
        renderedCascadeIds: Set<String>,
        nowMs: Long = clockMs(),
    ) {
        val cleanHost = normalizeHost(hostId)
        _state.update { prev ->
            prev.copy(
                lastHomeRenderedCascadeIdsByHost = prev.lastHomeRenderedCascadeIdsByHost + (cleanHost to renderedCascadeIds),
            )
        }
        if (renderedCascadeIds.isNotEmpty()) {
            recordLifecycleEvent(
                stage = "home-card-visible",
                hostId = cleanHost,
                cascadeId = renderedCascadeIds.firstOrNull(),
                stepIndex = null,
                generation = 0L,
                source = "ui",
                outcome = "count=${renderedCascadeIds.size}",
                nowMs = nowMs,
            )
        }
    }

    /**
     * Evaluates automatic anomalies (Section 11.5) from live host sync health, routing identity,
     * conversation sync trackers, and rendered approval cards.
     */
    public fun detectAnomalies(
        selectedHostId: String?,
        activeHostId: String?,
        resolvedHostId: String?,
        streamHostId: String?,
        hostHealth: HostSyncHealth?,
        nowMs: Long = clockMs(),
    ): List<SyncDiagnosticAnomaly> {
        val anomalies = linkedSetOf<SyncDiagnosticAnomaly>()
        val cleanSelected = selectedHostId?.trim()?.takeIf { it.isNotEmpty() }
        val cleanResolved = resolvedHostId?.trim()?.takeIf { it.isNotEmpty() }
        val cleanStream = streamHostId?.trim()?.takeIf { it.isNotEmpty() }
        if (cleanSelected != null) {
            if ((cleanResolved != null && cleanResolved != cleanSelected) ||
                (cleanStream != null && cleanStream != cleanSelected)
            ) {
                anomalies.add(SyncDiagnosticAnomaly.TARGET_MISMATCH)
            }
        }

        val targetHost = cleanSelected ?: activeHostId?.trim()?.takeIf { it.isNotEmpty() }
        val snap = _state.value

        if (hostHealth != null) {
            if (hostHealth.transportState == HostTransportState.ONLINE &&
                (hostHealth.syncState == HostBusinessSyncState.STALE || hostHealth.syncState == HostBusinessSyncState.DEGRADED)
            ) {
                anomalies.add(SyncDiagnosticAnomaly.SYNC_STALE)
            }
            if (hostHealth.transportState == HostTransportState.ONLINE &&
                targetHost != null &&
                targetHost in snap.pendingDebtHostIds &&
                hostHealth.pendingCatchUpCount > 0
            ) {
                anomalies.add(SyncDiagnosticAnomaly.RECOVERY_INCOMPLETE)
            }
        }

        if (targetHost != null) {
            val hostConvs = snap.conversationsByKey.values.filter { it.hostId == targetHost }
            val hasUnscheduledRunningGap = hostConvs.any { conv ->
                val isRunning = conv.summaryStatus == CortexStepStatus.IN_PROGRESS ||
                    conv.summaryStatus == CortexStepStatus.PENDING
                val hasGap = conv.summaryStepCount > conv.latestLocalStepIndex + 1
                isRunning && hasGap && conv.catchUpState == ConversationCatchUpState.IDLE && !hasApprovalPush(targetHost)
            }
            if (hasUnscheduledRunningGap) {
                anomalies.add(SyncDiagnosticAnomaly.APPROVAL_CATCHUP_MISSING)
            }
            if (hostConvs.any { it.lastQueueWaitMs >= QUEUE_STARVATION_THRESHOLD_MS }) {
                anomalies.add(SyncDiagnosticAnomaly.APPROVAL_QUEUE_STARVATION)
            }
            val activeApprovalCids = snap.activeApprovals(hostId = targetHost).map { it.identity.cascadeId }.toSet()
            val rendered = snap.lastHomeRenderedCascadeIdsByHost[targetHost]
            if (activeApprovalCids.isNotEmpty() && rendered != null && activeApprovalCids.any { it !in rendered }) {
                anomalies.add(SyncDiagnosticAnomaly.APPROVAL_RENDER_MISSING)
            }
        }

        return anomalies.toList()
    }

    /**
     * Formats privacy-safe Section 11 business-sync diagnostic blocks:
     * - `Host Sync Health`
     * - `Approval Sync`
     * - `Conversation Sync` (for active/running/waiting conversations)
     * - `Approval Lifecycle`
     * - `Detected Anomalies`
     *
     * Never outputs command lines, message content, tokens, cookies, or attachments.
     */
    public fun formatDiagnosticsLines(
        hostHealthTracker: HostSyncHealthTracker,
        selectedHostId: String?,
        activeHostId: String?,
        resolvedHostId: String?,
        streamHostId: String?,
        nowMs: Long = clockMs(),
    ): List<String> {
        val lines = mutableListOf<String>()
        val targetHost = selectedHostId?.trim()?.takeIf { it.isNotEmpty() }
            ?: activeHostId?.trim()?.takeIf { it.isNotEmpty() }
            ?: hostHealthTracker.allSnapshots().keys.firstOrNull()
            ?: "default-host"

        val health = hostHealthTracker.snapshot(targetHost)
        val snap = _state.value
        val hostTag = OperationDiagnosticTrace.anonymizeTag("h", targetHost) ?: "h#00000000"
        val streamTag = streamHostId?.trim()?.takeIf { it.isNotEmpty() }
            ?.let { OperationDiagnosticTrace.anonymizeTag("h", it) } ?: "none"

        val hostConvs = snap.conversationsByKey.values.filter { it.hostId == targetHost }
        val runningCount = hostConvs.count {
            it.summaryStatus == CortexStepStatus.IN_PROGRESS || it.summaryStatus == CortexStepStatus.PENDING
        }
        val bgRunningCount = hostConvs.count { it.isBackgroundWorking }
        val waitingCount = snap.activeApprovals(hostId = targetHost).size
        val staleRunningCount = hostConvs.count { conv ->
            val isRunning = conv.summaryStatus == CortexStepStatus.IN_PROGRESS ||
                conv.summaryStatus == CortexStepStatus.PENDING
            val age = conv.lastStepVerifiedAtMs?.let { (nowMs - it).coerceAtLeast(0L) } ?: Long.MAX_VALUE
            isRunning && age > runningPriorityVerifyStaleMs && !hasApprovalPush(targetHost)
        }
        val pendingCatchUpCount = hostConvs.count {
            it.catchUpState == ConversationCatchUpState.QUEUED || it.catchUpState == ConversationCatchUpState.FAILED
        }

        lines.add("Host Sync Health:")
        lines.add("  host=$hostTag gen=${health.connectionGeneration} transport=${health.transportState.label} sync=${health.syncState.label}")
        lines.add("  selected=${selectedHostId == targetHost} streamTarget=$streamTag streamHealthy=${health.streamHealthy}")
        lines.add(
            "  lastRpcSuccess=${formatAgeSeconds(health.lastTargetRpcSuccessAt, nowMs)} " +
                "lastStreamFrame=${formatAgeSeconds(health.lastStreamFrameAt, nowMs)} " +
                "lastSummaryVerified=${formatAgeSeconds(health.lastSummaryVerifiedAt, nowMs)} " +
                "lastApprovalVerified=${formatAgeSeconds(health.lastApprovalVerifiedAt, nowMs)}",
        )
        lines.add(
            "  running=$runningCount bg=$bgRunningCount waiting=$waitingCount staleRunning=$staleRunningCount " +
                "pendingCatchUp=$pendingCatchUpCount failures=${health.consecutiveSyncFailures} authInvalid=${health.authInvalidated}",
        )
        if (selectedHostId.isNullOrBlank()) {
            val peerHostIds = (hostHealthTracker.allSnapshots().keys + snap.conversationsByKey.values.map { it.hostId })
                .filter { it.isNotBlank() && it != targetHost && it != "cloud" && it != "default-host" }
                .distinct()
                .sorted()
                .take(3)
            for (peerHostId in peerHostIds) {
                val peerHealth = hostHealthTracker.snapshot(peerHostId)
                val peerTag = OperationDiagnosticTrace.anonymizeTag("h", peerHostId) ?: "h#00000000"
                val peerConvs = snap.conversationsByKey.values.filter { it.hostId == peerHostId }
                val peerRunning = peerConvs.count {
                    it.summaryStatus == CortexStepStatus.IN_PROGRESS || it.summaryStatus == CortexStepStatus.PENDING
                }
                val peerBg = peerConvs.count { it.isBackgroundWorking }
                val peerWaiting = snap.activeApprovals(hostId = peerHostId).size
                lines.add(
                    "  [peer] host=$peerTag transport=${peerHealth.transportState.label} sync=${peerHealth.syncState.label} " +
                        "streamHealthy=${peerHealth.streamHealthy} lastStreamFrame=${formatAgeSeconds(peerHealth.lastStreamFrameAt, nowMs)} " +
                        "lastSummaryVerified=${formatAgeSeconds(peerHealth.lastSummaryVerifiedAt, nowMs)} " +
                        "running=$peerRunning bg=$peerBg waiting=$peerWaiting",
                )
            }
        }

        val allActive = snap.activeApprovals()
        val staleApprovals = allActive.count { it.isStaleUnverified }
        val oldestUnverifiedMs = allActive.minOfOrNull { it.lastVerifiedAtMs }
        lines.add("Approval Sync:")
        lines.add(
            "  discovered=${snap.discoveredTotal} pending=${allActive.size} resolved=${snap.resolvedTotal} " +
                "stale=$staleApprovals suppressedDuplicates=${snap.suppressedDuplicates} guardHits=${snap.overwrittenGuardHits}",
        )
        lines.add(
            "  catchUpScheduled=${snap.catchUpScheduled} catchUpSucceeded=${snap.catchUpSucceeded} " +
                "catchUpFailed=${snap.catchUpFailed} oldestUnverified=${formatAgeSeconds(oldestUnverifiedMs, nowMs)}",
        )

        val interestingConvs = hostConvs
            .filter {
                it.summaryStatus == CortexStepStatus.IN_PROGRESS ||
                    it.summaryStatus == CortexStepStatus.PENDING ||
                    it.summaryStatus == CortexStepStatus.WAITING ||
                    it.summaryStatus == CortexStepStatus.BLOCKED ||
                    it.pendingWaitingCount > 0 ||
                    it.catchUpState == ConversationCatchUpState.QUEUED ||
                    it.catchUpState == ConversationCatchUpState.FAILED
            }
            .take(8)
        if (interestingConvs.isNotEmpty()) {
            lines.add("Conversation Sync (${interestingConvs.size}):")
            for (conv in interestingConvs) {
                val cidTag = OperationDiagnosticTrace.anonymizeTag("c", conv.cascadeId) ?: "c#00000000"
                val rangesText = conv.coveredRanges.joinToString(",") { "${it.first}..${it.last}" }.ifEmpty { "none" }
                val retryIn = conv.nextRetryAtMs?.let { "${((it - nowMs).coerceAtLeast(0L)) / 1_000L}s" } ?: "none"
                lines.add(
                    "  cid=$cidTag host=$hostTag status=${conv.summaryStatus.name} " +
                        "steps=${conv.summaryStepCount} localMax=${conv.latestLocalStepIndex} ranges=[$rangesText] " +
                        "waiting=${conv.pendingWaitingCount} stepVer=${formatAgeSeconds(conv.lastStepVerifiedAtMs, nowMs)} " +
                        "apprVer=${formatAgeSeconds(conv.lastApprovalVerifiedAtMs, nowMs)} " +
                        "catchUp=${conv.catchUpState.label} qWait=${conv.lastQueueWaitMs}ms " +
                        "lastFail=${conv.lastFailure ?: "none"} nextRetry=$retryIn home=${conv.homePresentation}",
                )
            }
        }

        val recentEvents = _lifecycleEvents.value.takeLast(16)
        if (recentEvents.isNotEmpty()) {
            lines.add("Approval Lifecycle (${recentEvents.size}):")
            for (ev in recentEvents) {
                val ageSec = ((nowMs - ev.timestampMs).coerceAtLeast(0L)) / 1_000L
                val stepPart = ev.stepIndex?.let { " step=$it" } ?: ""
                val reasonPart = ev.reason?.let { " reason=$it" } ?: ""
                lines.add(
                    "  [-${ageSec}s] ${ev.stage} host=${ev.hostTag} cid=${ev.cidTag}$stepPart " +
                        "gen=${ev.generation} src=${ev.source} out=${ev.outcome}$reasonPart",
                )
            }
        }

        val anomalies = detectAnomalies(
            selectedHostId = selectedHostId,
            activeHostId = activeHostId,
            resolvedHostId = resolvedHostId,
            streamHostId = streamHostId,
            hostHealth = health,
            nowMs = nowMs,
        )
        lines.add(
            "Detected Sync Anomalies: ${if (anomalies.isEmpty()) "none" else anomalies.joinToString(",") { it.code }}",
        )
        return lines
    }

    public fun computeBoundedDeltaRange(
        localExtent: Int,
        serverStepCount: Int,
    ): Pair<Int, Int> {
        val safeServer = serverStepCount.coerceAtLeast(0)
        val safeLocal = localExtent.coerceAtLeast(0)
        if (safeServer == 0) {
            return 0 to min(maxBoundedCatchUpSteps, DEFAULT_UNKNOWN_TOTAL_TAIL_STEPS)
        }
        val overlapStart = max(0, safeLocal - DELTA_OVERLAP_STEPS)
        val missingCount = safeServer - overlapStart
        return if (safeLocal > 0 && missingCount in 1..maxBoundedCatchUpSteps) {
            overlapStart to missingCount
        } else {
            // Large gap (e.g. 3701 vs 300) or cold cache: strictly bounded tail window, NEVER offset = 0!
            val count = min(maxBoundedCatchUpSteps, safeServer)
            val start = max(0, safeServer - count)
            start to count
        }
    }

    private fun adaptiveBackoffMs(consecutiveFailures: Int, saltKey: String): Long {
        val base = when (consecutiveFailures) {
            1 -> 15_000L
            2 -> 30_000L
            else -> 60_000L
        }
        val jitter = ((saltKey.hashCode() and 0x7FFF) % 3_000).toLong()
        return base + jitter
    }

    private fun recordLifecycleEvent(
        stage: String,
        hostId: String?,
        cascadeId: String?,
        stepIndex: Int?,
        generation: Long,
        source: String,
        outcome: String,
        reason: String? = null,
        nowMs: Long = clockMs(),
    ) {
        val event = ApprovalLifecycleEvent(
            timestampMs = nowMs,
            stage = stage,
            hostTag = OperationDiagnosticTrace.anonymizeTag("h", hostId) ?: "h#00000000",
            cidTag = OperationDiagnosticTrace.anonymizeTag("c", cascadeId) ?: "c#none",
            stepIndex = stepIndex,
            generation = generation,
            source = source,
            outcome = outcome,
            reason = reason?.take(64),
        )
        _lifecycleEvents.update { prev ->
            if (prev.size >= MAX_LIFECYCLE_EVENTS) {
                prev.drop(prev.size - MAX_LIFECYCLE_EVENTS + 1) + event
            } else {
                prev + event
            }
        }
    }

    private fun buildIdentity(
        accountId: String,
        hostId: String,
        cascadeId: String,
        step: CascadeStep,
        trajectoryRevision: String?,
    ): ApprovalIdentity = ApprovalIdentity(
        accountId = accountId,
        hostId = normalizeHost(hostId),
        cascadeId = cascadeId.trim(),
        stepIndex = step.stepIndex,
        interactionKey = step.waitingInteractionKey,
        trajectoryRevision = trajectoryRevision ?: step.sourceTrajectoryId,
        isSubagent = step.isSubagentWaitingStep,
        subagentCascadeId = step.sourceCascadeId?.takeIf { it.isNotBlank() && it != cascadeId },
    )

    private fun extractApprovalTitle(step: CascadeStep): String? {
        val req = step.effectiveRequestedInteraction
        return req?.runCommand?.proposedCommandLine?.takeIf { it.isNotBlank() }
            ?: req?.askQuestion?.question?.takeIf { it.isNotBlank() }
            ?: req?.permission?.let { p ->
                p.actionDescription?.takeIf { it.isNotBlank() } ?: "${p.action}(${p.target})"
            }
            ?: req?.filePermission?.absolutePathUri?.takeIf { it.isNotBlank() }
            ?: req?.mcpToolName?.takeIf { it.isNotBlank() }
            ?: req?.rawSummary?.takeIf { it.isNotBlank() }
            ?: step.runCommand?.commandLine?.takeIf { it.isNotBlank() }
    }

    private fun extractCommandPreview(step: CascadeStep): String? =
        step.effectiveRequestedInteraction?.runCommand?.proposedCommandLine?.takeIf { it.isNotBlank() }
            ?: step.runCommand?.proposedCommandLine?.takeIf { it.isNotBlank() }
            ?: step.runCommand?.commandLine?.takeIf { it.isNotBlank() }

    private fun mergeRanges(existing: List<IntRange>, incoming: IntRange): List<IntRange> {
        if (incoming.isEmpty()) return existing
        val sorted = (existing + listOf(incoming))
            .filter { !it.isEmpty() }
            .sortedBy { it.first }
        if (sorted.isEmpty()) return emptyList()
        val merged = mutableListOf<IntRange>()
        var current = sorted[0]
        for (i in 1 until sorted.size) {
            val next = sorted[i]
            if (next.first <= current.last + 1) {
                current = current.first..max(current.last, next.last)
            } else {
                merged.add(current)
                current = next
            }
        }
        merged.add(current)
        return merged.takeLast(8)
    }

    private fun belongsToHost(summary: CascadeSummary, hostId: String): Boolean {
        if (hostId == "cloud") return summary.isCloud
        if (summary.isCloud) return false
        val origin = summary.originInstanceUuid?.trim().orEmpty()
        return origin.isEmpty() || origin == hostId
    }

    private fun matchesCascade(a: String, b: String): Boolean =
        a == b || AntigravityCloudDetector.matchesCascadeIdentifier(a, b)

    private fun normalizeHost(hostId: String): String =
        hostId.trim().ifEmpty { "default-host" }

    private fun conversationKey(hostId: String, cascadeId: String): String =
        "${normalizeHost(hostId)}|${cascadeId.trim()}"

    private fun formatAgeSeconds(timestampMs: Long?, nowMs: Long): String =
        if (timestampMs == null || timestampMs <= 0L) "never"
        else "${((nowMs - timestampMs).coerceAtLeast(0L)) / 1_000L}s"

    public companion object {
        private const val FOCUSED_TAIL_MIN_AGE_MS = 1_500L
        private const val UNCHANGED_TAIL_MIN_AGE_MS = 12_000L
        private const val QUIET_TAIL_MIN_AGE_MS = 6_000L
        public const val DEFAULT_RUNNING_QUEUE_STALE_MS: Long = 15_000L
        public const val DEFAULT_RUNNING_PRIORITY_VERIFY_STALE_MS: Long = 30_000L
        public const val TERMINAL_RESURRECTION_COOLDOWN_MS: Long = 15_000L
        public const val DEFAULT_MAX_BOUNDED_CATCHUP_STEPS: Int = 24
        public const val DEFAULT_UNKNOWN_TOTAL_TAIL_STEPS: Int = 12
        public const val DELTA_OVERLAP_STEPS: Int = 2
        public const val QUEUE_STARVATION_THRESHOLD_MS: Long = 3_000L
        public const val MAX_LIFECYCLE_EVENTS: Int = 120
    }
}
