package dev.antigravity.shared.domain

import dev.antigravity.shared.markdown.AntigravityMarkdownParser
import dev.antigravity.shared.markdown.MarkdownBlock
import dev.antigravity.shared.model.AgentPermissionPreset
import dev.antigravity.shared.model.AntigravityCloudDetector
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.AppNotes
import dev.antigravity.shared.model.AttachmentMatchSignature
import dev.antigravity.shared.model.CascadeDisplayItem
import dev.antigravity.shared.model.CascadeExecutionMode
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.CascadeUserInteractionPayload
import dev.antigravity.shared.model.ComposerAttachmentChip
import dev.antigravity.shared.model.ComposerDraft
import dev.antigravity.shared.model.ComposerDraftPart
import dev.antigravity.shared.model.ComposerNameRef
import dev.antigravity.shared.model.ConversationTurnSummary
import dev.antigravity.shared.model.KnownCommands
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.CreateWorktreeResult
import dev.antigravity.shared.model.ForkConversationResult
import dev.antigravity.shared.model.ForkConversationTarget
import dev.antigravity.shared.model.InteractionDecision
import dev.antigravity.shared.model.LongText
import dev.antigravity.shared.model.MessageDeliveryStrategy
import dev.antigravity.shared.model.MessageFeedbackKind
import dev.antigravity.shared.model.MessageIdentity
import dev.antigravity.shared.model.PendingAgentMessage
import dev.antigravity.shared.model.PendingDraftConversation
import dev.antigravity.shared.model.RevertPreviewResult
import dev.antigravity.shared.model.SheetListFailure
import dev.antigravity.shared.model.SlashCommandItem
import dev.antigravity.shared.model.StepInterval
import dev.antigravity.shared.model.StepMediaAttachment
import dev.antigravity.shared.model.StepMergeSource
import dev.antigravity.shared.model.StepWriteSemantics
import dev.antigravity.shared.model.StructuredQuestionStepItem
import dev.antigravity.shared.model.ThinkingEffortLevel
import dev.antigravity.shared.model.deriveLocalRevertFilePreviews
import dev.antigravity.shared.platform.InMemoryPreferencesStore
import dev.antigravity.shared.platform.KeyValuePreferencesStore
import dev.antigravity.shared.protocol.AntigravityKmpRpcClient
import dev.antigravity.shared.protocol.AntigravityRpcError
import dev.antigravity.shared.protocol.CacheLookupTier
import dev.antigravity.shared.protocol.MessageDeliveryAnomalyKind
import dev.antigravity.shared.protocol.MessageDeliveryDiagnostics
import dev.antigravity.shared.protocol.OperationDeadlineBudget
import dev.antigravity.shared.protocol.OperationDiagnosticTrace
import dev.antigravity.shared.protocol.HostCapability
import dev.antigravity.shared.protocol.InteractionBuilder
import dev.antigravity.shared.protocol.ProtocolCompatibilityEngine
import dev.antigravity.shared.protocol.SchedulerPriority
import dev.antigravity.shared.protocol.StepCountKnowledge
import dev.antigravity.shared.protocol.currentTimeMillis
import dev.antigravity.shared.protocol.withTransferTimeoutOrNull
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.Throws
import kotlin.random.Random

public object OutboxRetryPolicy {
    public val BACKOFF_DELAYS_MS: List<Long> = listOf(2_000L, 5_000L, 12_000L, 25_000L)
    public const val MAX_AUTO_RETRIES: Int = 4

    /** How long a queued message may wait for a connection before the user has to confirm sending it. */
    public const val STALE_OUTBOX_TTL_MS: Long = 600_000L

    /** Injectable RNG unit provider `[0.0, 1.0]` for deterministic backoff jitter tests. */
    @kotlin.concurrent.Volatile
    public var jitterRandomUnitProvider: () -> Double = { Random.nextDouble() }

    /** Returns backoff delay with ±15% randomized jitter to avoid thundering-herd storms on reconnect. */
    public fun jitteredBackoffDelayMs(
        attemptIndex: Int,
        delays: List<Long> = BACKOFF_DELAYS_MS,
        randomUnit: () -> Double = jitterRandomUnitProvider,
    ): Long {
        val effective = delays.ifEmpty { BACKOFF_DELAYS_MS }
        val base = effective.getOrElse(attemptIndex.coerceAtLeast(0)) { effective.last() }
        val spread = (base * 15L) / 100L
        if (spread <= 0L) return base
        val unit = randomUnit().coerceIn(0.0, 1.0)
        val floor = minOf(base, 250L).coerceAtLeast(1L)
        return (base - spread + (spread * 2L * unit).toLong()).coerceAtLeast(floor)
    }

    /**
     * Delay before looking again for a target that cannot be reached. Nothing was sent, so it follows the age of
     * the message (2 s, 5 s, 12 s, then every 25 s) and not the number of send attempts.
     */
    public fun waitDelayMs(
        ageMs: Long,
        delays: List<Long> = BACKOFF_DELAYS_MS,
        randomUnit: () -> Double = jitterRandomUnitProvider,
    ): Long {
        val waitsAlreadyDone = delays.runningReduce(Long::plus).count { it <= ageMs }
        return jitteredBackoffDelayMs(waitsAlreadyDone, delays, randomUnit)
    }

    /** A message this old must not be sent without asking the user again. */
    public fun hasWaitedTooLong(createdAtEpochMs: Long, nowMs: Long): Boolean =
        createdAtEpochMs > 0L && nowMs - createdAtEpochMs > STALE_OUTBOX_TTL_MS
}

/** Explicit IM-grade message send delivery lifecycle state (including ambiguous lost-response Unknown). */
public enum class SendDeliveryState(public val wireValue: String) {
    PENDING("PENDING"),
    SENDING("SENDING"),
    ACCEPTED("ACCEPTED"),
    UNKNOWN_PENDING_RECONCILIATION("UNKNOWN_PENDING_RECONCILIATION"),
    FAILED("FAILED");

    public companion object {
        public fun fromWireValue(raw: String?): SendDeliveryState =
            entries.firstOrNull { it.wireValue.equals(raw?.trim(), ignoreCase = true) } ?: FAILED
    }
}

@Serializable
public data class FailedSendRequest(
    public val cascadeId: String,
    public val stepIndex: Int,
    public val message: String,
    public val workspaceUri: String = "",
    public val attachments: List<ComposerAttachmentChip> = emptyList(),
    public val modelId: String = "MODEL_PLACEHOLDER_M37",
    public val effort: ThinkingEffortLevel = ThinkingEffortLevel.HIGH,
    public val mode: CascadeExecutionMode = CascadeExecutionMode.PLANNING,
    public val agentPersona: String = "Default",
    public val isCloud: Boolean = false,
    public val cloudProjectId: String? = null,
    public val localProjectId: String? = null,
    public val permissionPreset: AgentPermissionPreset? = null,
    public val instanceUuidOverride: String? = null,
    public val isOptimisticDraft: Boolean = false,
    public val isModelAlias: Boolean = false,
    public val knownStepCount: Int = 0,
    public val deliveryStrategy: MessageDeliveryStrategy = MessageDeliveryStrategy.UNSPECIFIED,
    public val errorMessage: String = "Failed to send message",
    public val attemptCount: Int = 0,
    public val failedAtEpochMs: Long = currentTimeMillis(),
    public val clientMessageId: String? = null,
    /** Wire-compatible delivery state code; defaults to `FAILED` for backward compatibility with stored JSON. */
    public val deliveryStateCode: String = SendDeliveryState.FAILED.wireValue,
    /** The newest step of the host when the message was sent. Null in records of older versions. */
    public val baselineMaxStepIndex: Int? = null,
    /** Ordered inline draft parts (text and names) preserved across failed send recovery and retries. */
    public val draftParts: List<ComposerDraftPart> = emptyList(),
) {
    public fun resolvedDraft(known: KnownCommands = KnownCommands.BUILT_IN): ComposerDraft =
        if (draftParts.isNotEmpty()) {
            ComposerDraft.of(draftParts)
        } else {
            ComposerDraft.fromMessage(message = composerText, attachments = attachments, known = known).first
        }
    /**
     * The first position where the host can have put the message. [stepIndex] is where its bubble stands, which is
     * further down when another message had failed before.
     */
    internal val earliestStepIndex: Int
        get() = maxOf(0, baselineMaxStepIndex?.plus(1) ?: stepIndex)

    public val deliveryState: SendDeliveryState
        get() = SendDeliveryState.fromWireValue(deliveryStateCode)

    public val isDeliveryOutcomeUnknown: Boolean
        get() = deliveryState == SendDeliveryState.UNKNOWN_PENDING_RECONCILIATION

    /** What was typed. Nobody typed the sentence that a message made only of files carries. */
    internal val composerText: String
        get() = if (message == filesOnlyPrompt(attachments)) "" else message
}

/** What the agent is told when files are sent without a word. */
internal fun filesOnlyPrompt(attachments: List<ComposerAttachmentChip>): String =
    "Inspect attached context: ${attachments.joinToString(", ") { it.label }}"

public data class OutboxRetryStatus(
    public val cascadeId: String,
    public val stepIndex: Int,
    public val attemptCount: Int,
    public val maxAttempts: Int = OutboxRetryPolicy.MAX_AUTO_RETRIES,
    public val nextRetryAtEpochMs: Long = 0L,
    public val isRetryingNow: Boolean = false,
    public val lastErrorMessage: String? = null,
    public val awaitingDeliveryConfirmation: Boolean = false,
)

/** Explicit read/trigger source tagging for tail, paging, and repair telemetry & scheduling. */
public enum class ChatStepReadSource {
    INITIAL_OPEN_TAIL,
    FOREGROUND_RECOVERY_TAIL,
    PULL_TO_REFRESH,
    LIVE_STREAM_DELTA,
    LIVE_WATCHDOG_CATCH_UP,
    EARLIER_PAGE_EXPLICIT,
    EARLIER_PAGE_IDLE_PREFETCH,
    EARLIER_PAGE_SCROLL_PREFETCH,
    DETAIL_REPAIR,
    OUTBOX_RECONCILIATION,
    ROLLBACK_SYNC,
}

/** Explicit reason for single-step detail repair so critical approval verification outranks deferred tool details. */
public enum class StepDetailRepairReason {
    /** Critical pre-action verification for a pending approval/question interaction. */
    APPROVAL_VERIFICATION,
    /** Explicit user tap expanding a tool/code card. */
    USER_EXPANDED_TOOL,
    /** Non-critical background tool detail hydration (deferred until readable body text renders). */
    DEFERRED_TOOL_DETAIL,
}

/** Structured outcome of a revision-checked, semantics-governed step commit. */
public data class StepCommitOutcome(
    public val cascadeId: String,
    public val committed: Boolean,
    public val rejectionReason: String? = null,
    public val writeSemantics: StepWriteSemantics,
    public val contentRevision: Long,
    public val historyGeneration: Long,
    public val changedIndices: Set<Int> = emptySet(),
    public val changedInterval: StepInterval? = null,
    public val visibleSteps: List<CascadeStep> = emptyList(),
    public val coveredIntervals: List<StepInterval> = emptyList(),
    public val missingGaps: List<StepInterval> = emptyList(),
)

/**
 * Anonymized per-conversation consistency diagnostic summary (strictly ZERO message text,
 * prompts, file paths, or real user/host identities).
 */
public data class ChatConsistencyDiagnosticSummary(
    public val conversationTag: String,
    public val contentRevision: Long,
    public val historyGeneration: Long,
    public val coveredIntervals: List<StepInterval>,
    public val missingGaps: List<StepInterval>,
    public val lastConfirmedStepIndex: Int?,
    public val latestReadableBodyStepIndex: Int?,
    public val isProcessOnly: Boolean,
    public val lastWriteSemantics: StepWriteSemantics? = null,
    public val lastReadSource: ChatStepReadSource? = null,
    public val lastRepairReason: StepDetailRepairReason? = null,
    public val isLoadingEarlierHistory: Boolean = false,
    public val isSyncingLatestSteps: Boolean = false,
    public val hasPendingFailedSend: Boolean = false,
    public val hasPendingApproval: Boolean = false,
) {
    public fun formatCompact(): String {
        val coveredStr = coveredIntervals.joinToString(",") { "[${it.startIndex},${it.endIndexExclusive})" }.ifEmpty { "none" }
        val gapsStr = missingGaps.joinToString(",") { "[${it.startIndex},${it.endIndexExclusive})" }.ifEmpty { "none" }
        return buildString {
            append("$conversationTag rev=$contentRevision gen=$historyGeneration")
            append(" covered=$coveredStr gaps=$gapsStr")
            append(" lastConfirmed=${lastConfirmedStepIndex ?: -1}")
            append(" latestBody=${latestReadableBodyStepIndex ?: -1}")
            append(" processOnly=$isProcessOnly")
            lastWriteSemantics?.let { append(" write=${it.name.lowercase()}") }
            lastReadSource?.let { append(" src=${it.name.lowercase()}") }
            lastRepairReason?.let { append(" repair=${it.name.lowercase()}") }
            if (isLoadingEarlierHistory) append(" loadingEarlier=true")
            if (isSyncingLatestSteps) append(" syncingLatest=true")
            if (hasPendingFailedSend) append(" failedSend=true")
            if (hasPendingApproval) append(" pendingApproval=true")
        }
    }
}

/** The computer knows messages of the conversation and sent none. */
private const val NO_STEPS_ERROR_TEXT = "Could not load trajectory steps. Tap retry to reload."

/** @param errorText the [CascadeChatState.stepLoadErrorText] this belongs to */
public data class StepReadFailure(
    public val cascadeId: String,
    public val errorText: String,
    public val failure: SheetListFailure,
)

public data class CascadeChatState(
    public val activeCascadeId: String = "",
    public val stepsByCascadeId: Map<String, List<CascadeStep>> = emptyMap(),
    public val displayItemsByCascadeId: Map<String, List<CascadeDisplayItem>> = emptyMap(),
    public val isLoadingSteps: Boolean = false,
    public val isSyncingLatestSteps: Boolean = false,
    public val stepLoadErrorText: String? = null,
    public val stepReadTimeoutSinceMs: Long? = null,
    public val pendingOutboxCount: Int = 0,
    public val lastDispatchedInteraction: CascadeUserInteractionPayload? = null,
    public val structuredQuestions: List<StructuredQuestionStepItem> = emptyList(),
    public val activeQuestionStepIndex: Int = 1,
    public val expandedThinkingStepIds: Set<String> = emptySet(),
    public val expandedEvidenceGroupIds: Set<String> = emptySet(),
    public val collapsedLiveEvidenceGroupIds: Set<String> = emptySet(),
    public val additionalEvidenceStepsByGroup: Map<String, Int> = emptyMap(),
    public val draft: ComposerDraft = ComposerDraft.EMPTY,
    public val homeDraft: ComposerDraft = ComposerDraft.EMPTY,
    public val draftObjectsByCascadeId: Map<String, ComposerDraft> = emptyMap(),
    public val pendingDraftConversation: PendingDraftConversation? = null,
    public val lastFailedSendByCascadeId: Map<String, FailedSendRequest> = emptyMap(),
    public val retryingOutboxByCascadeId: Map<String, OutboxRetryStatus> = emptyMap(),
    public val lastMigratedCascadeIds: Map<String, String> = emptyMap(),
    public val inFlightForegroundSyncCascadeIds: Set<String> = emptySet(),
    public val inFlightSendCascadeIds: Set<String> = emptySet(),
    public val stepFeedbackByStepId: Map<String, MessageFeedbackKind> = emptyMap(),
    public val pendingOptimisticStepIndicesByCascadeId: Map<String, Set<Int>> = emptyMap(),
    public val isForkingConversation: Boolean = false,
    public val forkProgressTarget: ForkConversationTarget? = null,
    public val forkWarningText: String? = null,
    public val pendingSubagentWaitingStepsByCascadeId: Map<String, List<CascadeStep>> = emptyMap(),
    public val submittingApprovalKeys: Set<String> = emptySet(),
    /** Those of [submittingApprovalKeys] that say no. */
    public val submittingDenialKeys: Set<String> = emptySet(),
    public val approvalFailureByKey: Map<String, String> = emptyMap(),
    public val timelineRevisionByCascadeId: Map<String, Long> = emptyMap(),
    public val contentRevisionByCascadeId: Map<String, Long> = emptyMap(),
    public val lastChangedIntervalByCascadeId: Map<String, StepInterval> = emptyMap(),
    public val isLoadingEarlierHistoryByCascadeId: Map<String, Boolean> = emptyMap(),
    public val isPrefetchingEarlierHistoryByCascadeId: Map<String, Boolean> = emptyMap(),
    public val isRepairingStepDetailByCascadeId: Map<String, Boolean> = emptyMap(),
    public val historyPaginationTopStateByCascadeId: Map<String, HistoryPaginationTopState> = emptyMap(),
    /** The last read of the messages that failed. Ask [stepLoadFailure]: it knows when this is out of date. */
    public val lastStepReadFailure: StepReadFailure? = null,
) {
    /**
     * Why the messages of the open conversation could not be read. It is gone with [stepLoadErrorText], and `null` when
     * that text is about something else, a failed send for example.
     */
    public val stepLoadFailure: SheetListFailure?
        get() = lastStepReadFailure
            ?.takeIf { it.cascadeId == activeCascadeId && it.errorText == stepLoadErrorText }
            ?.failure

    /** First-open initial chat loading (strictly isolated from earlier-history paging & latest sync). */
    public val isLoadingInitialChat: Boolean
        get() = isLoadingSteps
    public val activeTimelineRevision: Long
        get() = timelineRevisionByCascadeId[activeCascadeId] ?: 0L
    public val activeContentRevision: Long
        get() = contentRevisionByCascadeId[activeCascadeId] ?: 0L
    public val isLoadingEarlierHistory: Boolean
        get() = isLoadingEarlierHistoryByCascadeId[activeCascadeId] == true
    public val isPrefetchingEarlierHistory: Boolean
        get() = isPrefetchingEarlierHistoryByCascadeId[activeCascadeId] == true
    public val isRepairingStepDetail: Boolean
        get() = isRepairingStepDetailByCascadeId[activeCascadeId] == true
    public val activeHistoryPaginationTopState: HistoryPaginationTopState
        get() = historyPaginationTopStateByCascadeId[activeCascadeId] ?: HistoryPaginationTopState.IDLE
    public fun historyPaginationTopStateFor(cascadeId: String): HistoryPaginationTopState =
        historyPaginationTopStateByCascadeId[cascadeId] ?: HistoryPaginationTopState.IDLE
    public fun isPendingOptimisticStep(cascadeId: String, stepIndex: Int): Boolean =
        pendingOptimisticStepIndicesByCascadeId[cascadeId]?.contains(stepIndex) == true

    public fun hasInFlightSend(cascadeId: String): Boolean =
        cascadeId.isNotBlank() && cascadeId in inFlightSendCascadeIds
    public val activeSteps: List<CascadeStep>
        get() = stepsByCascadeId[activeCascadeId].orEmpty()

    public val activeSubagentWaitingSteps: List<CascadeStep>
        get() = pendingSubagentWaitingStepsByCascadeId[activeCascadeId]
            .orEmpty()
            .filter { it.isWaitingForUser && it.isSubagentWaitingStep }

    public fun pendingWaitingStepsFor(
        cascadeId: String,
        authoritativeSummary: CascadeSummary? = null,
    ): List<CascadeStep> {
        val merged = linkedMapOf<String, CascadeStep>()
        val mainSteps = stepsByCascadeId[cascadeId].orEmpty()
        val unconfirmedIndices = pendingOptimisticStepIndicesByCascadeId[cascadeId].orEmpty()
        for (step in CascadeStep.activeMainWaitingSteps(mainSteps, unconfirmedIndices)) {
            if (!isWaitingStepSupersededBySummary(step, authoritativeSummary)) {
                merged[step.waitingInteractionKey] = step
            }
        }
        for (step in pendingSubagentWaitingStepsByCascadeId[cascadeId].orEmpty()) {
            if (step.isWaitingForUser &&
                !CascadeStep.isResolvedOrSupersededMainWaitingStep(step, mainSteps, unconfirmedIndices) &&
                !isWaitingStepSupersededBySummary(step, authoritativeSummary)
            ) {
                merged[step.waitingInteractionKey] = step
            }
        }
        return merged.values.toList()
    }

    public val isPendingApprovalSyncUnverified: Boolean
        get() = activePendingWaitingSteps.isNotEmpty() && stepLoadErrorText != null

    public fun isPendingApprovalSyncUnverifiedFor(cascadeId: String): Boolean =
        pendingWaitingStepsFor(cascadeId).isNotEmpty() &&
            activeCascadeId == cascadeId &&
            stepLoadErrorText != null

    public val activePendingWaitingSteps: List<CascadeStep>
        get() = pendingWaitingStepsFor(activeCascadeId)

    public val activePendingWaitingStep: CascadeStep?
        get() = activePendingWaitingSteps.lastOrNull()

    public val steps: List<CascadeStep>
        get() = activeSteps

    public val activeDisplayItems: List<CascadeDisplayItem>
        get() = displayItemsByCascadeId[activeCascadeId].orEmpty()

    public val activeFailedSend: FailedSendRequest?
        get() = lastFailedSendByCascadeId[activeCascadeId]

    public val activeRetryingOutbox: OutboxRetryStatus?
        get() = retryingOutboxByCascadeId[activeCascadeId]

    public fun feedbackForStep(stepId: String): MessageFeedbackKind? =
        stepFeedbackByStepId[stepId]

    public fun isSubmittingApproval(cascadeId: String, step: CascadeStep): Boolean =
        approvalStateKey(cascadeId, step) in submittingApprovalKeys

    public fun isSubmittingDenial(cascadeId: String, step: CascadeStep): Boolean =
        approvalStateKey(cascadeId, step) in submittingDenialKeys

    internal fun withSubmission(approvalKey: String, decision: InteractionDecision): CascadeChatState = copy(
        submittingApprovalKeys = submittingApprovalKeys + approvalKey,
        submittingDenialKeys = if (decision is InteractionDecision.Reject) {
            submittingDenialKeys + approvalKey
        } else {
            submittingDenialKeys - approvalKey
        },
    )

    internal fun withoutSubmission(approvalKey: String): CascadeChatState = copy(
        submittingApprovalKeys = submittingApprovalKeys - approvalKey,
        submittingDenialKeys = submittingDenialKeys - approvalKey,
    )

    public fun approvalFailureMessage(cascadeId: String, step: CascadeStep): String? =
        approvalFailureByKey[approvalStateKey(cascadeId, step)]

    public val draftInputText: String
        get() = draft.plainText

    public val homeDraftInputText: String
        get() = homeDraft.plainText

    public val draftsByCascadeId: Map<String, String>
        get() = draftObjectsByCascadeId.mapValues { it.value.plainText }

    public fun draftForCascade(cascadeId: String): String =
        draftObjectForCascade(cascadeId).plainText

    public fun draftObjectForCascade(cascadeId: String): ComposerDraft {
        val key = AntigravityCloudDetector.bareCascadeIdentifier(cascadeId)
        return if (key.isEmpty()) ComposerDraft.EMPTY else draftObjectsByCascadeId[key] ?: ComposerDraft.EMPTY
    }

    public companion object {
        public fun approvalStateKey(cascadeId: String, step: CascadeStep): String =
            "$cascadeId|${step.waitingInteractionKey}"

        public fun isWaitingStepSupersededBySummary(
            step: CascadeStep,
            summary: CascadeSummary?,
        ): Boolean {
            if (summary == null) return false
            if (summary.status == CortexStepStatus.WAITING || summary.status == CortexStepStatus.BLOCKED) return false
            if (summary.pendingWaitingSteps.any { it.isWaitingForUser }) return false
            if (step.isSubagentWaitingStep && summary.blockedSubagentCount > 0) return false
            return when (summary.status) {
                CortexStepStatus.DONE,
                CortexStepStatus.ERROR,
                CortexStepStatus.CANCELLED,
                CortexStepStatus.UNSPECIFIED -> summary.stepCount > step.stepIndex
                CortexStepStatus.IN_PROGRESS -> summary.stepCount > step.stepIndex + 1
                else -> false
            }
        }
    }
}

public data class SendMessageOutcome(
    public val resolvedCascadeId: String,
    public val dispatchedLive: Boolean,
    public val queuedInOutbox: Boolean,
    public val errorMessage: String? = null,
    public val hostOfflineDetected: Boolean = false,
    public val deliveryOutcomeUnknown: Boolean = false,
    public val didSyncDraftPermissionBeforeSend: Boolean = false,
    /**
     * Nothing was sent, because the check before a retry found the message on the host ([dispatchedLive]) or could not
     * tell ([deliveryOutcomeUnknown]). So there is no new answer to wait for.
     */
    public val endedByDeliveryCheck: Boolean = false,
) {
    /** It did not arrive and will not go out by itself. */
    internal val wasRefused: Boolean
        get() = errorMessage != null && !dispatchedLive && !queuedInOutbox && !deliveryOutcomeUnknown
}

public data class OutboxReplayResult(
    public val replayedCount: Int,
    public val migratedCascadeIds: Map<String, String> = emptyMap(),
)

/**
 * Shared KMP message-list & PC-side core interaction store (`StateFlow<CascadeChatState>`).
 *
 * Owns:
 * - Trajectory step fetching (Binary-first Protobuf + adaptive JSON ceiling discovery) + disk caching
 * - `CascadeDisplayItem.buildDisplayItems` evidence grouping
 * - Markdown AST parsing cache (`AntigravityMarkdownParser`)
 * - Durable Outbox message send & offline replay (`StartCascade` + `SendUserCascadeMessage`)
 * - Authoritative `HandleCascadeUserInteraction` approval/rejection (`InteractionBuilder`)
 * - Active turn cancellation (`CancelCascadeInvocation`), structured questions, and draft/expansion state
 */
public class CascadeChatDomainStore(
    private val projectionStorage: ProjectionStoragePort,
    private val preferencesStore: KeyValuePreferencesStore = InMemoryPreferencesStore(),
    private val onCapabilityError: (String) -> Unit = {},
    private val onActiveCascadeChanged: ((String) -> Unit)? = null,
    private val workDispatcher: CoroutineDispatcher = Dispatchers.Default,
    /** The language of the app, read when a failure is put into words. */
    private val language: () -> AppLanguage = { AppLanguage.ENGLISH },
    /** The name of the computer a conversation runs on, `null` when it isn't known. */
    private val computerName: (cascadeId: String) -> String? = { null },
) {
    internal var outboxBackoffDelaysMs: List<Long> = OutboxRetryPolicy.BACKOFF_DELAYS_MS
    private val _state: MutableStateFlow<CascadeChatState> = run {
        val (persistedHome, persistedConversations) = loadPersistedDrafts(preferencesStore)
        MutableStateFlow(
            CascadeChatState(
                homeDraft = persistedHome,
                draftObjectsByCascadeId = persistedConversations,
            )
        )
    }
    public val state: StateFlow<CascadeChatState> = _state.asStateFlow()

    public var isVerificationMode: Boolean = false

    private data class SyncedTrajectoryMarker(
        val stepCount: Int,
        val summaryUpdatedAtEpochMs: Long,
        val validatedAtEpochMs: Long = currentTimeMillis(),
    )

    internal var stepCacheSoftTtlMs: Long = DEFAULT_STEP_CACHE_SOFT_TTL_MS

    private val markdownCache = linkedMapOf<String, List<MarkdownBlock>>()
    private val outboxMutex = Mutex()
    private val inFlightOutboxIds = mutableSetOf<String>()
    private val inFlightClientMessageIds = MutableStateFlow<Set<String>>(emptySet())
    private val migratedDraftCascadeIds = mutableMapOf<String, String>()
    private val inFlightDraftStartDeferreds = mutableMapOf<String, CompletableDeferred<String?>>()
    private val sendChainState = MutableStateFlow(SendChainState())
    private val serverPendingSteersByCascadeId = MutableStateFlow<Map<String, List<PendingAgentMessage>>>(emptyMap())
    private val fetchMutex = Mutex()
    private val sendSequenceCounter = MutableStateFlow(0L)
    public val messageDeliveryDiagnostics: MessageDeliveryDiagnostics = MessageDeliveryDiagnostics.shared

    private fun tryClaimInFlightClientMessageId(clientMessageId: String): Boolean {
        var claimed = false
        inFlightClientMessageIds.update { prev ->
            if (clientMessageId in prev) {
                claimed = false
                prev
            } else {
                claimed = true
                prev + clientMessageId
            }
        }
        return claimed
    }

    private fun releaseInFlightClientMessageId(clientMessageId: String) {
        inFlightClientMessageIds.update { prev ->
            if (clientMessageId in prev) prev - clientMessageId else prev
        }
    }

    private fun allocateSendSequence(): Long =
        sendSequenceCounter.updateAndGet { it + 1L }

    public fun isClientMessageConfirmed(clientMessageId: String?, cascadeId: String): Boolean {
        val cid = clientMessageId?.trim()?.takeIf { it.isNotEmpty() } ?: return false
        if (confirmedMappingsByCascadeId.value[cascadeId]?.containsKey(cid) == true) return true
        return confirmedServerSteps(cascadeId).any { it.clientMessageId == cid }
    }

    private fun resolveSendChainKey(aliases: Map<String, String>, cascadeId: String): String {
        var current = cascadeId
        var hops = 0
        while (hops < 8) {
            val next = aliases[current] ?: break
            if (next == current) break
            current = next
            hops += 1
        }
        return current
    }

    private fun activeInFlightSendCascadeIds(snap: SendChainState): Set<String> {
        if (snap.activeCountByKey.isEmpty()) return emptySet()
        val active = LinkedHashSet<String>()
        for ((key, count) in snap.activeCountByKey) {
            if (count > 0 && key.isNotBlank()) {
                active.add(key)
            }
        }
        if (active.isEmpty()) return emptySet()
        for (alias in snap.aliasByCascadeId.keys) {
            if (alias.isNotBlank()) {
                val resolved = resolveSendChainKey(snap.aliasByCascadeId, alias)
                if ((snap.activeCountByKey[resolved] ?: 0) > 0) {
                    active.add(alias)
                }
            }
        }
        return active
    }

    private fun syncObservedInFlightSendCascadeIds(snap: SendChainState = sendChainState.value) {
        val active = activeInFlightSendCascadeIds(snap)
        _state.update { prev ->
            if (prev.inFlightSendCascadeIds == active) prev else prev.copy(inFlightSendCascadeIds = active)
        }
    }

    private fun aliasSendChain(oldId: String, newId: String) {
        if (oldId.isBlank() || newId.isBlank() || oldId == newId) return
        val updatedSnap = sendChainState.updateAndGet { prev ->
            val canonicalKey = resolveSendChainKey(prev.aliasByCascadeId, oldId)
            if (newId == canonicalKey || prev.aliasByCascadeId[newId] == canonicalKey) {
                prev
            } else {
                val nextAliases = LinkedHashMap(prev.aliasByCascadeId).apply {
                    put(newId, canonicalKey)
                    while (size > 256) {
                        val oldest = keys.firstOrNull { it != newId && prev.tailByKey[this[it]] == null }
                            ?: keys.firstOrNull()
                            ?: break
                        remove(oldest)
                    }
                }
                prev.copy(aliasByCascadeId = nextAliases)
            }
        }
        syncObservedInFlightSendCascadeIds(updatedSnap)
    }

    private fun releaseSendChainTurn(
        chainKey: String,
        turn: CompletableDeferred<Unit>,
        flight: SendFlightEntry? = null,
    ) {
        if (chainKey.isNotEmpty()) {
            val updatedSnap = sendChainState.updateAndGet { prev ->
                val existingFlights = prev.activeFlightsByKey[chainKey].orEmpty()
                if (flight != null && existingFlights.none { it === flight }) {
                    // Already released synchronously by `cancelInFlightSends(cascadeId)`.
                    return@updateAndGet prev
                }
                val remainingFlights = if (flight != null) {
                    existingFlights.filterNot { it === flight }
                } else {
                    existingFlights
                }
                val nextFlightsByKey = if (remainingFlights.isEmpty()) {
                    prev.activeFlightsByKey - chainKey
                } else {
                    prev.activeFlightsByKey + (chainKey to remainingFlights)
                }
                val nextCount = if (flight != null) {
                    remainingFlights.size
                } else {
                    ((prev.activeCountByKey[chainKey] ?: 1) - 1).coerceAtLeast(0)
                }
                val nextCounts = if (nextCount == 0) {
                    prev.activeCountByKey - chainKey
                } else {
                    prev.activeCountByKey + (chainKey to nextCount)
                }
                val nextTails = if (prev.tailByKey[chainKey] === turn || remainingFlights.isEmpty() && flight != null) {
                    prev.tailByKey - chainKey
                } else {
                    prev.tailByKey
                }
                prev.copy(
                    tailByKey = nextTails,
                    activeCountByKey = nextCounts,
                    activeFlightsByKey = nextFlightsByKey,
                )
            }
            syncObservedInFlightSendCascadeIds(updatedSnap)
        }
        turn.complete(Unit)
    }

    /**
     * Immediately cancels all in-flight sends belonging to [cascadeId]'s send chain, clears
     * `inFlightSendCascadeIds` synchronously so `"Sending…"` disappears with 0ms lag, removes
     * unconfirmed optimistic local steps, and returns the first cancelled send's draft so the
     * caller can restore it into an empty composer.
     */
    internal fun cancelInFlightSends(cascadeId: String): CancelledInFlightSendsResult {
        if (cascadeId.isBlank()) return CancelledInFlightSendsResult(0)
        val cancelledFlights = mutableListOf<SendFlightEntry>()
        val updatedSnap = sendChainState.updateAndGet { prev ->
            val resolvedTarget = resolveSendChainKey(prev.aliasByCascadeId, cascadeId)
            val matchingKeys = prev.activeFlightsByKey.keys.filter { key ->
                key == resolvedTarget ||
                    key == cascadeId ||
                    AntigravityCloudDetector.matchesCascadeIdentifier(key, cascadeId) ||
                    prev.aliasByCascadeId.any { (alias, mapped) ->
                        resolveSendChainKey(prev.aliasByCascadeId, mapped) == key &&
                            (alias == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier(alias, cascadeId))
                    }
            }.toSet()
            if (matchingKeys.isEmpty()) {
                return@updateAndGet prev
            }
            cancelledFlights.clear()
            for (key in matchingKeys) {
                cancelledFlights.addAll(prev.activeFlightsByKey[key].orEmpty())
            }
            prev.copy(
                tailByKey = prev.tailByKey - matchingKeys,
                activeCountByKey = prev.activeCountByKey - matchingKeys,
                activeFlightsByKey = prev.activeFlightsByKey - matchingKeys,
            )
        }
        if (cancelledFlights.isEmpty()) {
            return CancelledInFlightSendsResult(0)
        }
        syncObservedInFlightSendCascadeIds(updatedSnap)
        var restoredDraft: CancelledInFlightSendDraft? = null
        val cancelledClientIds = cancelledFlights.map { it.clientMessageId }.toSet()
        val affectedCascadeIds = buildSet {
            add(cascadeId)
            cancelledFlights.forEach { flight ->
                if (flight.initialCascadeId.isNotBlank()) add(flight.initialCascadeId)
            }
        }
        for (flight in cancelledFlights) {
            flight.cancelledByUser = true
            flight.turn.complete(Unit)
            releaseInFlightClientMessageId(flight.clientMessageId)
            val confirmedOnServer = affectedCascadeIds.any { cid ->
                isClientMessageConfirmed(flight.clientMessageId, cid)
            }
            if (!confirmedOnServer && restoredDraft == null) {
                restoredDraft = CancelledInFlightSendDraft(
                    cascadeId = cascadeId,
                    message = flight.message,
                    attachments = flight.attachments,
                    draftParts = flight.draftParts,
                )
            }
        }
        for (cid in affectedCascadeIds) {
            val unconfirmedIds = cancelledClientIds.filterNot { isClientMessageConfirmed(it, cid) }.toSet()
            if (unconfirmedIds.isEmpty()) continue
            pendingOptimisticTurnsByCascadeId.update { prev ->
                val list = prev[cid] ?: return@update prev
                val remaining = list.filterNot { it.clientMessageId in unconfirmedIds }
                if (remaining.size == list.size) prev
                else if (remaining.isEmpty()) prev - cid
                else prev + (cid to remaining)
            }
            val currentSteps = _state.value.stepsByCascadeId[cid].orEmpty()
            val remainingSteps = currentSteps.filterNot { step ->
                step.isOptimisticLocal && step.clientMessageId != null && step.clientMessageId in unconfirmedIds
            }
            if (remainingSteps.size != currentSteps.size) {
                putSteps(cid, remainingSteps)
            }
        }
        for (flight in cancelledFlights) {
            flight.job?.cancel(UserCancelledInFlightSendException())
        }
        return CancelledInFlightSendsResult(
            cancelledCount = cancelledFlights.size,
            restoredDraft = restoredDraft,
        )
    }

    private fun matchesSendChain(
        candidateCascadeId: String,
        initialCascadeId: String,
        targetCascadeId: String,
        chainKey: String,
    ): Boolean {
        if (candidateCascadeId.isBlank()) return false
        if (candidateCascadeId == targetCascadeId || candidateCascadeId == initialCascadeId) return true
        if (chainKey.isNotEmpty()) {
            val aliases = sendChainState.value.aliasByCascadeId
            if (resolveSendChainKey(aliases, candidateCascadeId) == chainKey) return true
        }
        return false
    }

    public fun hasInFlightSend(cascadeId: String): Boolean {
        if (cascadeId.isBlank()) return false
        val snap = sendChainState.value
        val key = resolveSendChainKey(snap.aliasByCascadeId, cascadeId)
        return (snap.activeCountByKey[key] ?: 0) > 0
    }
    private class InFlightStepFetchEntry(
        val taskId: Long,
        val cascadeId: String,
        val hostKey: String,
        val connectionGeneration: Long,
        val dataVersion: Long,
        val targetKnownStepCount: Int,
        val preferTailOnly: Boolean,
        val allowFullHistory: Boolean,
        val isBackgroundPreload: Boolean,
        val startedAtMs: Long,
        val deferred: CompletableDeferred<List<CascadeStep>> = CompletableDeferred(),
    ) {
        @kotlin.concurrent.Volatile
        var takenOverByForeground: Boolean = false

        val partialListeners: MutableList<suspend (List<CascadeStep>) -> Unit> = mutableListOf()
    }

    private val inFlightStepFetches = linkedMapOf<String, InFlightStepFetchEntry>()
    private var nextInFlightTaskSeq: Long = 1L
    private val dataVersionByCascadeId = mutableMapOf<String, Long>()
    private var currentConnectionGeneration: Long = 1L

    /**
     * Maximum time (in ms) a foreground chat open waits for an in-flight compatible background preload
     * with no completion before detaching and taking over with a fresh bounded foreground fetch.
     * Always further clamped by the active [OperationDeadlineBudget].
     */
    public var preloadTakeoverWaitCapMs: Long = 400L

    internal fun bumpDataVersion(cascadeId: String) {
        if (cascadeId.isBlank()) return
        draftPersistenceScope.launch {
            fetchMutex.withLock {
                dataVersionByCascadeId[cascadeId] = (dataVersionByCascadeId[cascadeId] ?: 0L) + 1L
            }
        }
    }

    public fun bumpConnectionGeneration() {
        draftPersistenceScope.launch {
            fetchMutex.withLock {
                currentConnectionGeneration += 1L
            }
        }
    }
    private val draftPersistenceScope = CoroutineScope(
        SupervisorJob() + workDispatcher + CoroutineExceptionHandler { _, _ -> },
    )
    private var draftPersistJob: Job? = null
    private var pendingDraftPersist: Pair<ComposerDraft, Map<String, ComposerDraft>>? = null
    internal var draftPersistDebounceMs: Long = 400L
    /**
     * The foreground step reads of one chat. Several can overlap: a deep link and the route it opens each
     * read, and either can be cancelled. The newest read that is running or has answered owns the chat.
     * One that was cancelled or failed owns nothing, so it must not make the answer of an older read stale.
     */
    private data class StepReads(
        val running: Set<Long> = emptySet(),
        val lastAnswered: Long = 0L,
    ) {
        fun hasNewerRunning(generation: Long): Boolean = running.any { it > generation }

        /** A newer read has answered, or the chat was removed while this read ran. */
        fun isSuperseded(generation: Long): Boolean =
            lastAnswered > generation || (lastAnswered != generation && generation !in running)

        fun isCurrent(generation: Long): Boolean = !isSuperseded(generation) && !hasNewerRunning(generation)

        /** Some read is still going to bring something newer than what is shown. */
        val isAwaitingAnswer: Boolean get() = running.any { it > lastAnswered }
    }

    private val stepReadsByCascadeId = MutableStateFlow<Map<String, StepReads>>(emptyMap())
    private val lastSyncGeneration = MutableStateFlow(0L)

    /** Held while steps are shown before their read has claimed the chat, so that no newer answer comes in between. */
    private val earlyStepsMutex = Mutex()

    private fun stepReads(cascadeId: String): StepReads = stepReadsByCascadeId.value[cascadeId] ?: StepReads()

    /**
     * Takes the chat for the answer of [generation]. While a newer read is running, waits for how that
     * one ends: its answer makes this one stale, its cancellation or failure does not. Its steps are
     * stored by then, so the caller of a stale read can be given those.
     */
    private suspend fun claimStepAnswer(cascadeId: String, generation: Long): Boolean {
        while (true) {
            val all = stepReadsByCascadeId.first { all -> all[cascadeId]?.hasNewerRunning(generation) != true }
            val reads = all[cascadeId] ?: return false
            if (reads.isSuperseded(generation)) return false
            val claimed = all + (cascadeId to reads.copy(lastAnswered = generation))
            if (earlyStepsMutex.withLock { stepReadsByCascadeId.compareAndSet(all, claimed) }) return true
        }
    }

    /**
     * Whether the read of [generation] may show steps before it has claimed the chat. Beside the newest read,
     * an older one may as long as the chat is empty: the newer one can take long or hang, and until it ends
     * the user would see nothing although the host has answered.
     */
    private fun mayShowStepsEarly(cascadeId: String, generation: Long): Boolean {
        val reads = stepReads(cascadeId)
        return reads.isCurrent(generation) ||
            (!reads.isSuperseded(generation) && _state.value.stepsByCascadeId[cascadeId].isNullOrEmpty())
    }

    private fun endStepRead(cascadeId: String, generation: Long) {
        stepReadsByCascadeId.update { all ->
            val reads = all[cascadeId] ?: return@update all
            all + (cascadeId to reads.copy(running = reads.running - generation))
        }
    }

    /** Takes back the loading marks of a chat whose read was cancelled, unless another read still needs them. */
    internal fun clearLoadingStateUnlessReading(cascadeId: String) {
        _state.update { prev ->
            if (prev.activeCascadeId != cascadeId || stepReads(cascadeId).isAwaitingAnswer) {
                prev
            } else {
                prev.copy(isLoadingSteps = false, isSyncingLatestSteps = false)
            }
        }
    }

    private var nextTimelineRevision: Long = 0L
    private var activePeekHydrationJob: Job? = null
    private val syncedMarkersByCascadeId = MutableStateFlow<Map<String, SyncedTrajectoryMarker>>(emptyMap())
    /** Conversations whose failed message is being checked or sent again. */
    private val retriesInProgress = MutableStateFlow<Set<String>>(emptySet())
    private data class AutoDeliveryCheckStamp(val atEpochMs: Long, val extent: Int, val coveredCount: Int)
    private val lastAutoDeliveryCheckByKey = MutableStateFlow<Map<String, AutoDeliveryCheckStamp>>(emptyMap())
    private val failedSendsPendingDiskCleanup = MutableStateFlow<Set<String>>(emptySet())
    private val cacheRevalidationWatermarkEpochMs = MutableStateFlow(0L)
    private class UserCancelledInFlightSendException :
        CancellationException("In-flight send cancelled by user")

    internal data class CancelledInFlightSendDraft(
        val cascadeId: String,
        val message: String,
        val attachments: List<ComposerAttachmentChip>,
        val draftParts: List<ComposerDraftPart>,
    )

    internal data class CancelledInFlightSendsResult(
        val cancelledCount: Int,
        val restoredDraft: CancelledInFlightSendDraft? = null,
    ) {
        val cancelledAny: Boolean get() = cancelledCount > 0
    }

    private class SendFlightEntry(
        val turn: CompletableDeferred<Unit>,
        val job: Job?,
        val initialCascadeId: String,
        val clientMessageId: String,
        val stepIndex: Int,
        val message: String,
        val attachments: List<ComposerAttachmentChip>,
        val draftParts: List<ComposerDraftPart>,
        @kotlin.concurrent.Volatile var cancelledByUser: Boolean = false,
    )

    private data class SendChainState(
        val tailByKey: Map<String, CompletableDeferred<Unit>> = emptyMap(),
        val aliasByCascadeId: Map<String, String> = emptyMap(),
        val activeCountByKey: Map<String, Int> = emptyMap(),
        val activeFlightsByKey: Map<String, List<SendFlightEntry>> = emptyMap(),
    )

    /**
     * Approvals the host has acknowledged (HTTP 200) while a step page fetched before that write
     * may still be in flight. Such a page carries the gate as WAITING; applying it would bring the
     * approval card back. `putSteps` keeps the acknowledged status for the same pending action until
     * a page shows the host moved past the gate, or [acknowledgedApprovalHoldMs] passes.
     */
    private data class AcknowledgedApproval(
        val gate: CascadeStep,
        val resolvedStatus: CortexStepStatus,
        val acknowledgedAtMs: Long,
    )
    private val acknowledgedApprovalsByCascadeId =
        MutableStateFlow<Map<String, List<AcknowledgedApproval>>>(emptyMap())
    internal var acknowledgedApprovalHoldMs: Long = 30_000L
    internal var acknowledgedApprovalClock: () -> Long = { currentTimeMillis() }

    private val pendingOptimisticTurnsByCascadeId =
        MutableStateFlow<Map<String, List<PendingMessageRecord>>>(emptyMap())
    private val confirmedServerStepsByCascadeId =
        MutableStateFlow<Map<String, List<CascadeStep>>>(emptyMap())
    private val confirmedMappingsByCascadeId =
        MutableStateFlow<Map<String, Map<String, ConfirmedMessageMapping>>>(emptyMap())
    private val stepMergeRevisionByCascadeId =
        MutableStateFlow<Map<String, Long>>(emptyMap())
    private val stepRangeCacheByCascadeId =
        MutableStateFlow<Map<String, Map<Int, CascadeStep>>>(emptyMap())
    private val historyEpochVersionByCascadeId =
        MutableStateFlow<Map<String, Long>>(emptyMap())
    private val contentRevisionByCascadeId =
        MutableStateFlow<Map<String, Long>>(emptyMap())
    private val persistedContentRevisionByCascadeId =
        MutableStateFlow<Map<String, Long>>(emptyMap())
    private val persistedHistoryEpochByCascadeId =
        MutableStateFlow<Map<String, Long>>(emptyMap())
    private val lastWriteSemanticsByCascadeId =
        MutableStateFlow<Map<String, StepWriteSemantics>>(emptyMap())
    private val lastReadSourceByCascadeId =
        MutableStateFlow<Map<String, ChatStepReadSource>>(emptyMap())
    private val lastRepairReasonByCascadeId =
        MutableStateFlow<Map<String, StepDetailRepairReason>>(emptyMap())
    private val persistMutexMapLock = Mutex()
    private val persistMutexByCascadeId = mutableMapOf<String, Mutex>()

    private suspend fun persistMutexFor(cascadeId: String): Mutex = persistMutexMapLock.withLock {
        persistMutexByCascadeId.getOrPut(cascadeId) { Mutex() }
    }

    /** Monotonic per-conversation content revision incremented on every visible content change. */
    public fun contentRevision(cascadeId: String): Long =
        contentRevisionByCascadeId.value[cascadeId] ?: 0L

    private fun bumpContentRevision(cascadeId: String): Long {
        if (cascadeId.isBlank()) return 0L
        var updated = 0L
        contentRevisionByCascadeId.update { prev ->
            updated = (prev[cascadeId] ?: 0L) + 1L
            prev + (cascadeId to updated)
        }
        return updated
    }

    /**
     * Monotonic per-conversation history epoch version that advances ONLY on destructive history
     * transitions (revert/rollback, server truncation, or conversation reset) so normal streaming
     * appends never invalidate in-flight older history pages while stale rollback pages are rejected.
     */
    public fun historyEpochVersion(cascadeId: String): Long =
        historyEpochVersionByCascadeId.value[cascadeId] ?: 0L

    internal fun bumpHistoryEpochVersion(cascadeId: String): Long {
        if (cascadeId.isBlank()) return 0L
        var updated = 0L
        historyEpochVersionByCascadeId.update { prev ->
            updated = (prev[cascadeId] ?: 0L) + 1L
            prev + (cascadeId to updated)
        }
        return updated
    }

    internal fun cachedContiguousFloorBefore(cascadeId: String, beforeStepIndex: Int): Int =
        CascadeStep.contiguousFloorBefore(cachedRangeSteps(cascadeId), beforeStepIndex)

    internal fun recordConfirmedStepsInRangeCache(
        cascadeId: String,
        steps: List<CascadeStep>,
        allowOverwriteSameOrLowerRichness: Boolean = false,
    ) {
        if (cascadeId.isBlank() || steps.isEmpty()) return
        val canonical = MessageEchoReconciler.extractConfirmedServerSteps(steps)
        if (canonical.isEmpty()) return
        stepRangeCacheByCascadeId.update { prev ->
            val current = prev[cascadeId]
            val merged = LinkedHashMap<Int, CascadeStep>((current?.size ?: 0) + canonical.size)
            if (current != null) {
                merged.putAll(current)
            }
            for (step in canonical) {
                val existingStep = merged[step.stepIndex]
                merged[step.stepIndex] = if (existingStep == null) {
                    step
                } else {
                    CascadeStep.selectRicherStep(
                        existing = existingStep,
                        incoming = step,
                        allowOverwriteSameOrLowerRichness = allowOverwriteSameOrLowerRichness,
                    )
                }
            }
            // Keep per-conversation range cache bounded to avoid unbounded memory growth on huge sessions.
            val bounded: Map<Int, CascadeStep> = if (merged.size > MAX_RANGE_CACHE_STEPS_PER_CASCADE) {
                val sortedKeys = merged.keys.sorted()
                val dropCount = sortedKeys.size - MAX_RANGE_CACHE_STEPS_PER_CASCADE
                val trimmed = LinkedHashMap<Int, CascadeStep>(MAX_RANGE_CACHE_STEPS_PER_CASCADE)
                for (i in dropCount until sortedKeys.size) {
                    val k = sortedKeys[i]
                    merged[k]?.let { trimmed[k] = it }
                }
                trimmed
            } else {
                merged
            }
            val next = LinkedHashMap(prev)
            next.remove(cascadeId)
            next[cascadeId] = bounded
            while (next.size > MAX_RANGE_CACHE_CASCADES) {
                val oldestKey = next.keys.firstOrNull { it != cascadeId } ?: break
                next.remove(oldestKey)
            }
            next
        }
    }

    /** Isolated loading flag for explicit earlier-history paging (NEVER clobbers `isSyncingLatestSteps`). */
    public fun setLoadingEarlierHistory(cascadeId: String, isLoading: Boolean) {
        if (cascadeId.isBlank()) return
        _state.update { prev ->
            val current = prev.isLoadingEarlierHistoryByCascadeId[cascadeId] == true
            if (current == isLoading) {
                prev
            } else {
                val nextMap = if (isLoading) {
                    prev.isLoadingEarlierHistoryByCascadeId + (cascadeId to true)
                } else {
                    prev.isLoadingEarlierHistoryByCascadeId - cascadeId
                }
                prev.copy(isLoadingEarlierHistoryByCascadeId = nextMap)
            }
        }
    }

    /** Isolated loading flag for speculative background earlier-history prefetch. */
    public fun setPrefetchingEarlierHistory(cascadeId: String, isPrefetching: Boolean) {
        if (cascadeId.isBlank()) return
        _state.update { prev ->
            val current = prev.isPrefetchingEarlierHistoryByCascadeId[cascadeId] == true
            if (current == isPrefetching) {
                prev
            } else {
                val nextMap = if (isPrefetching) {
                    prev.isPrefetchingEarlierHistoryByCascadeId + (cascadeId to true)
                } else {
                    prev.isPrefetchingEarlierHistoryByCascadeId - cascadeId
                }
                prev.copy(isPrefetchingEarlierHistoryByCascadeId = nextMap)
            }
        }
    }

    /**
     * Updates the unified top-of-history pagination UI state for [cascadeId].
     * Strictly isolated: NEVER mutates `isLoadingSteps` (`isLoadingInitialChat`) or `isSyncingLatestSteps`.
     */
    public fun setHistoryPaginationTopState(cascadeId: String, topState: HistoryPaginationTopState) {
        if (cascadeId.isBlank()) return
        _state.update { prev ->
            val current = prev.historyPaginationTopStateByCascadeId[cascadeId] ?: HistoryPaginationTopState.IDLE
            if (current == topState) {
                prev
            } else {
                val nextMap = if (topState == HistoryPaginationTopState.IDLE) {
                    prev.historyPaginationTopStateByCascadeId - cascadeId
                } else {
                    prev.historyPaginationTopStateByCascadeId + (cascadeId to topState)
                }
                prev.copy(historyPaginationTopStateByCascadeId = nextMap)
            }
        }
    }

    /** Isolated loading flag for single-step detail repair. */
    public fun setRepairingStepDetail(cascadeId: String, isRepairing: Boolean, reason: StepDetailRepairReason? = null) {
        if (cascadeId.isBlank()) return
        if (reason != null) {
            lastRepairReasonByCascadeId.update { it + (cascadeId to reason) }
        }
        _state.update { prev ->
            val current = prev.isRepairingStepDetailByCascadeId[cascadeId] == true
            if (current == isRepairing) {
                prev
            } else {
                val nextMap = if (isRepairing) {
                    prev.isRepairingStepDetailByCascadeId + (cascadeId to true)
                } else {
                    prev.isRepairingStepDetailByCascadeId - cascadeId
                }
                prev.copy(isRepairingStepDetailByCascadeId = nextMap)
            }
        }
    }

    /** Returns an anonymized per-layer consistency diagnostic summary for [cascadeId]. */
    public fun diagnosticSummary(
        cascadeId: String,
        knownTotalStepCount: Int = 0,
    ): ChatConsistencyDiagnosticSummary {
        val st = _state.value
        val visibleSteps = st.stepsByCascadeId[cascadeId].orEmpty()
        val displayItems = st.displayItemsByCascadeId[cascadeId] ?: CascadeDisplayItem.buildDisplayItems(visibleSteps)
        val rangeSteps = cachedRangeSteps(cascadeId)
        val pendingIndices = st.pendingOptimisticStepIndicesByCascadeId[cascadeId].orEmpty()
        val subagentWaiting = st.pendingSubagentWaitingStepsByCascadeId[cascadeId].orEmpty()
        val completeness = CascadeStep.evaluateTimelineCompleteness(
            steps = visibleSteps,
            displayItems = displayItems,
            knownTotalStepCount = knownTotalStepCount,
            isRemoteSyncSettled = cascadeId !in st.inFlightForegroundSyncCascadeIds &&
                !(st.activeCascadeId == cascadeId && st.isSyncingLatestSteps),
            pendingOptimisticStepIndices = pendingIndices,
            subagentWaitingSteps = subagentWaiting,
        )
        val rangeCovered = CascadeStep.coveredStepIntervals(rangeSteps)
        val effectiveTotal = maxOf(knownTotalStepCount, CascadeStep.coveredStepExtent(rangeSteps))
        val rangeGaps = if (effectiveTotal > 0) {
            CascadeStep.missingStepIntervals(rangeSteps, effectiveTotal)
        } else {
            emptyList()
        }
        return ChatConsistencyDiagnosticSummary(
            conversationTag = OperationDiagnosticTrace.anonymizeTag("c", cascadeId) ?: "c#none",
            contentRevision = contentRevision(cascadeId),
            historyGeneration = historyEpochVersion(cascadeId),
            coveredIntervals = rangeCovered,
            missingGaps = rangeGaps,
            lastConfirmedStepIndex = completeness.lastConfirmedStepIndex,
            latestReadableBodyStepIndex = completeness.latestReadableBodyStepIndex,
            isProcessOnly = completeness.isProcessOnly,
            lastWriteSemantics = lastWriteSemanticsByCascadeId.value[cascadeId],
            lastReadSource = lastReadSourceByCascadeId.value[cascadeId],
            lastRepairReason = lastRepairReasonByCascadeId.value[cascadeId],
            isLoadingEarlierHistory = st.isLoadingEarlierHistoryByCascadeId[cascadeId] == true,
            isSyncingLatestSteps = st.activeCascadeId == cascadeId && st.isSyncingLatestSteps,
            hasPendingFailedSend = st.lastFailedSendByCascadeId.containsKey(cascadeId),
            hasPendingApproval = completeness.hasPendingInteraction,
        )
    }

    internal fun cachedRangeSteps(cascadeId: String): List<CascadeStep> {
        if (cascadeId.isBlank()) return emptyList()
        val fromRange = stepRangeCacheByCascadeId.value[cascadeId].orEmpty()
        // Strictly combine only server-confirmed steps into the range cache so unconfirmed local
        // optimistic placeholders never pollute pagination intervals or `coveredStepExtent`.
        val fromConfirmed = confirmedServerSteps(cascadeId)
        if (fromRange.isEmpty()) return fromConfirmed
        if (fromConfirmed.isEmpty()) return fromRange.values.sortedBy { it.stepIndex }
        val merged = LinkedHashMap<Int, CascadeStep>(fromRange.size + fromConfirmed.size)
        merged.putAll(fromRange)
        for (step in fromConfirmed) {
            merged[step.stepIndex] = step
        }
        return merged.values.sortedBy { it.stepIndex }
    }

    internal fun cachedCoveredIntervals(cascadeId: String): List<dev.antigravity.shared.model.StepInterval> =
        CascadeStep.coveredStepIntervals(cachedRangeSteps(cascadeId))

    internal fun cachedStepsInRange(cascadeId: String, startIndex: Int, endIndexExclusive: Int): List<CascadeStep> {
        if (cascadeId.isBlank() || endIndexExclusive <= startIndex) return emptyList()
        return cachedRangeSteps(cascadeId).filter { it.stepIndex in startIndex until endIndexExclusive }
    }

    private val lastRealUserAccessEpochMsByCascadeId =
        MutableStateFlow<Map<String, Long>>(emptyMap())
    private val userVisitCountByCascadeId =
        MutableStateFlow<Map<String, Int>>(emptyMap())
    private val preloadOnlyCascadeIds =
        MutableStateFlow<Set<String>>(emptySet())
    private val invalidatedCascadeIds =
        MutableStateFlow<Set<String>>(emptySet())
    private val activeAccountScopeKey =
        MutableStateFlow("")
    private val hostScopeByCascadeId =
        MutableStateFlow<Map<String, String>>(emptyMap())

    /** Optional external metadata provider (wired by [AntigravityCoreCoordinator] from [ConversationSyncStore]). */
    public data class SummaryCacheMetadata(
        val status: CortexStepStatus = CortexStepStatus.UNSPECIFIED,
        val isUnread: Boolean = false,
        val isPinned: Boolean = false,
        val isArchived: Boolean = false,
        val isOriginHostOffline: Boolean = false,
    )

    @kotlin.concurrent.Volatile
    internal var summaryCacheMetadataProvider: ((String) -> SummaryCacheMetadata?)? = null

    /** Records an explicit real user visit (never called by previews, preloads, or background push). */
    public fun recordRealUserVisit(cascadeId: String, nowMs: Long = currentTimeMillis()) {
        if (cascadeId.isBlank()) return
        preloadOnlyCascadeIds.update { it - cascadeId }
        invalidatedCascadeIds.update { it - cascadeId }
        lastRealUserAccessEpochMsByCascadeId.update { it + (cascadeId to nowMs) }
        userVisitCountByCascadeId.update { prev -> prev + (cascadeId to ((prev[cascadeId] ?: 0) + 1)) }
    }

    /** Returns the epoch timestamp of the last explicit user visit for [cascadeId], or `0L` if never opened by the user. */
    public fun lastRealUserAccessEpochMs(cascadeId: String): Long =
        lastRealUserAccessEpochMsByCascadeId.value[cascadeId] ?: 0L

    /** Returns `true` when [cascadeId] was inserted solely by background preload and never explicitly visited. */
    public fun isPreloadOnly(cascadeId: String): Boolean =
        cascadeId in preloadOnlyCascadeIds.value

    /** Marks a conversation as populated solely by background preload until a real user opens it. */
    public fun recordPreloadInsert(cascadeId: String) {
        if (cascadeId.isBlank()) return
        if (!lastRealUserAccessEpochMsByCascadeId.value.containsKey(cascadeId)) {
            preloadOnlyCascadeIds.update { it + cascadeId }
        }
    }

    /** Marks a cached conversation as invalidated so it is evicted ahead of all valid tiers. */
    public fun markCascadeInvalidated(cascadeId: String) {
        if (cascadeId.isBlank()) return
        invalidatedCascadeIds.update { it + cascadeId }
    }

    /** Associates [cascadeId] with its originating [hostScopeKey] for strict cross-host isolation. */
    public fun registerCascadeHostScope(cascadeId: String, hostScopeKey: String) {
        val cleanHost = hostScopeKey.trim()
        if (cascadeId.isBlank() || cleanHost.isEmpty()) return
        hostScopeByCascadeId.update { it + (cascadeId to cleanHost) }
    }

    /** Sets the current account scope key without clearing (used during initial bootstrap). */
    public fun setAccountScope(accountScopeKey: String) {
        activeAccountScopeKey.value = accountScopeKey.trim()
    }

    /**
     * Returns cached steps for [cascadeId] ONLY when [expectedHostScopeKey] matches the cascade's
     * registered host scope (or no host scope was bound), preventing cross-host cache hits.
     */
    public fun cachedStepsForHost(cascadeId: String, expectedHostScopeKey: String): List<CascadeStep> {
        if (cascadeId.isBlank()) return emptyList()
        val expected = expectedHostScopeKey.trim()
        val registered = hostScopeByCascadeId.value[cascadeId]
        if (expected.isNotEmpty() && !registered.isNullOrEmpty() && registered != expected) {
            return emptyList()
        }
        return _state.value.stepsByCascadeId[cascadeId].orEmpty()
    }

    /**
     * Explicit user deletion of a conversation: strictly removes all RAM, range, draft, outbox,
     * failed-send, and disk caches for [cascadeId]. Business-value tier protection NEVER overrides
     * explicit user deletion.
     */
    @Throws(Throwable::class)
    public suspend fun deleteConversationCache(cascadeId: String) {
        if (cascadeId.isBlank()) return
        coalescedDiskPersistMutex.withLock {
            coalescedDiskPersistJobsByCascadeId.remove(cascadeId)?.cancel()
            pendingCoalescedDiskPayloadByCascadeId.remove(cascadeId)
        }
        confirmedServerStepsByCascadeId.update { it - cascadeId }
        confirmedMappingsByCascadeId.update { it - cascadeId }
        stepMergeRevisionByCascadeId.update { it - cascadeId }
        stepRangeCacheByCascadeId.update { it - cascadeId }
        contentRevisionByCascadeId.update { it - cascadeId }
        persistedContentRevisionByCascadeId.update { it - cascadeId }
        persistedHistoryEpochByCascadeId.update { it - cascadeId }
        lastWriteSemanticsByCascadeId.update { it - cascadeId }
        lastReadSourceByCascadeId.update { it - cascadeId }
        lastRepairReasonByCascadeId.update { it - cascadeId }
        syncedMarkersByCascadeId.update { it - cascadeId }
        pendingOptimisticTurnsByCascadeId.update { it - cascadeId }
        serverPendingSteersByCascadeId.update { it - cascadeId }
        stepReadsByCascadeId.update { it - cascadeId }
        lastRealUserAccessEpochMsByCascadeId.update { it - cascadeId }
        userVisitCountByCascadeId.update { it - cascadeId }
        preloadOnlyCascadeIds.update { it - cascadeId }
        invalidatedCascadeIds.update { it - cascadeId }
        hostScopeByCascadeId.update { it - cascadeId }
        removeDraftForCascade(cascadeId)
        _state.update { prev ->
            val clearingActive = prev.activeCascadeId == cascadeId
            prev.copy(
                activeCascadeId = if (clearingActive) "" else prev.activeCascadeId,
                stepsByCascadeId = prev.stepsByCascadeId - cascadeId,
                displayItemsByCascadeId = prev.displayItemsByCascadeId - cascadeId,
                timelineRevisionByCascadeId = prev.timelineRevisionByCascadeId - cascadeId,
                contentRevisionByCascadeId = prev.contentRevisionByCascadeId - cascadeId,
                lastChangedIntervalByCascadeId = prev.lastChangedIntervalByCascadeId - cascadeId,
                isLoadingEarlierHistoryByCascadeId = prev.isLoadingEarlierHistoryByCascadeId - cascadeId,
                isPrefetchingEarlierHistoryByCascadeId = prev.isPrefetchingEarlierHistoryByCascadeId - cascadeId,
                isRepairingStepDetailByCascadeId = prev.isRepairingStepDetailByCascadeId - cascadeId,
                historyPaginationTopStateByCascadeId = prev.historyPaginationTopStateByCascadeId - cascadeId,
                lastFailedSendByCascadeId = prev.lastFailedSendByCascadeId - cascadeId,
                retryingOutboxByCascadeId = prev.retryingOutboxByCascadeId - cascadeId,
                pendingOptimisticStepIndicesByCascadeId = prev.pendingOptimisticStepIndicesByCascadeId - cascadeId,
                pendingSubagentWaitingStepsByCascadeId = prev.pendingSubagentWaitingStepsByCascadeId - cascadeId,
                isLoadingSteps = if (clearingActive) false else prev.isLoadingSteps,
                isSyncingLatestSteps = if (clearingActive) false else prev.isSyncingLatestSteps,
                stepLoadErrorText = if (clearingActive) null else prev.stepLoadErrorText,
            )
        }
        projectionStorage.removeSteps(cascadeId)
        projectionStorage.removeFailedSend(cascadeId)
        val pendingOutbox = projectionStorage.loadPendingOutbox()
        for (entry in pendingOutbox) {
            if (entry.cascadeId == cascadeId) {
                projectionStorage.removeOutbox(entry.id)
            }
        }
        refreshOutboxCount()
    }

    /**
     * Strictly purges all cached conversations belonging to an unbound/removed host (even if
     * previously protected as Running/Waiting/Unread) so unbound host data never leaks.
     */
    @Throws(Throwable::class)
    public suspend fun unbindHostAndPurgeCache(
        hostScopeKey: String,
        cascadeIds: Set<String> = emptySet(),
    ) {
        val cleanHost = hostScopeKey.trim()
        val taggedIds = if (cleanHost.isEmpty()) {
            emptySet()
        } else {
            hostScopeByCascadeId.value.filterValues { it == cleanHost }.keys
        }
        val toPurge = (taggedIds + cascadeIds).filter { it.isNotBlank() }.toSet()
        for (cid in toPurge) {
            deleteConversationCache(cid)
        }
    }

    /**
     * Account sign-out or account switch: strictly isolates and wipes all in-memory caches,
     * drafts, pending outbox entries, failed sends, and disk projections so zero cross-account
     * cache hits or outbox leaks can ever occur.
     */
    @Throws(Throwable::class)
    public suspend fun switchAccountScope(newAccountScopeKey: String) {
        val cleanNew = newAccountScopeKey.trim()
        val previous = activeAccountScopeKey.value
        if (cleanNew.isNotEmpty() && previous == cleanNew) return
        clear(clearPersistedDrafts = true)
        projectionStorage.clearAll()
        activeAccountScopeKey.value = cleanNew
        refreshOutboxCount()
    }

    /** Returns separated RAM byte estimates across steps/objects, media/embeds, and markdown/rendered caches. */
    public fun memoryFootprintSummary(): CacheMemoryFootprint {
        val st = _state.value
        var stepObj = 0L
        var media = 0L
        var rendered = 0L
        for ((cid, steps) in st.stepsByCascadeId) {
            val hasDisplay = !st.displayItemsByCascadeId[cid].isNullOrEmpty()
            val renderEst = if (hasDisplay) CacheValueTierPolicy.estimateRenderedMarkdownBytes(steps) else 0L
            val fp = CacheValueTierPolicy.estimateMemoryFootprint(steps, renderedMarkdownBytes = renderEst)
            stepObj += fp.stepsObjectBytes
            media += fp.mediaEmbedBytes
            rendered += fp.renderedMarkdownBytes
        }
        // Include rebuildable markdown AST cache footprint separately in renderedMarkdownBytes.
        for (key in markdownCache.keys) {
            rendered += 256L + key.length.toLong() * 3L
        }
        return CacheMemoryFootprint(
            stepsObjectBytes = stepObj,
            mediaEmbedBytes = media,
            renderedMarkdownBytes = rendered,
        )
    }

    /** Returns high-value cascade IDs that disk and platform caches should protect from eviction. */
    public fun protectedHighValueCascadeIds(nowMs: Long = currentTimeMillis()): Set<String> {
        val signals = buildCacheSignalsSnapshot(nowMs)
        val result = linkedSetOf<String>()
        for (sig in signals) {
            val tier = CacheValueTierPolicy.resolveTier(sig, nowMs)
            if (tier.priorityRank <= CacheValueTier.TIER_A.priorityRank) {
                result.add(sig.cascadeId)
            }
        }
        val st = _state.value
        if (st.activeCascadeId.isNotBlank()) result.add(st.activeCascadeId)
        result.addAll(st.retryingOutboxByCascadeId.keys)
        result.addAll(st.lastFailedSendByCascadeId.keys)
        return result
    }

    /**
     * Enforces value-tiered RAM budgets and progressive step-window trimming (`50 -> 20 -> 4` core steps)
     * while persisting recoverable high-value state to [projectionStorage] BEFORE releasing RAM.
     */
    @Throws(Throwable::class)
    public suspend fun enforceMemoryBudgetPersistingRecoverable(
        pressureLevel: MemoryPressureLevel = MemoryPressureLevel.NORMAL,
        nowMs: Long = currentTimeMillis(),
        budgetOverride: CacheBudgetConfig? = null,
    ): CacheEvictionPlan {
        val budget = budgetOverride ?: CacheBudgetConfig.forPressure(pressureLevel)
        val signals = buildCacheSignalsSnapshot(nowMs)
        val plan = CacheValueTierPolicy.planEviction(
            entries = signals,
            budget = budget,
            nowEpochMs = nowMs,
        )
        if (plan.cascadeIdsToPersistBeforeTrimOrEvict.isNotEmpty()) {
            val currentSteps = _state.value.stepsByCascadeId
            for (cid in plan.cascadeIdsToPersistBeforeTrimOrEvict) {
                flushPendingCoalescedStepDiskWrites(cid)
                val fullSteps = cachedRangeSteps(cid).ifEmpty { currentSteps[cid].orEmpty() }
                if (fullSteps.isNotEmpty()) {
                    saveStepsToDisk(cid, fullSteps)
                }
            }
        }
        applyEvictionPlanInMemory(plan = plan, pressureLevel = pressureLevel, budget = budget, nowMs = nowMs)
        return plan
    }

    /**
     * Enforces value-tiered RAM budgets and progressive step-window trimming (`50 -> 20 -> 4` core steps).
     * Under [MemoryPressureLevel.MODERATE] or [MemoryPressureLevel.CRITICAL], also drops rebuildable
     * markdown AST caches and offscreen display caches, and persists recoverable high-value snapshots
     * asynchronously before trimming/evicting platform projection memory caches.
     */
    public fun enforceMemoryBudget(
        pressureLevel: MemoryPressureLevel = MemoryPressureLevel.NORMAL,
        nowMs: Long = currentTimeMillis(),
        budgetOverride: CacheBudgetConfig? = null,
    ): CacheEvictionPlan {
        val budget = budgetOverride ?: CacheBudgetConfig.forPressure(pressureLevel)
        val signals = buildCacheSignalsSnapshot(nowMs)
        val plan = CacheValueTierPolicy.planEviction(
            entries = signals,
            budget = budget,
            nowEpochMs = nowMs,
        )
        if (plan.cascadeIdsToPersistBeforeTrimOrEvict.isNotEmpty()) {
            val currentSteps = _state.value.stepsByCascadeId
            val snapshotsToPersist = plan.cascadeIdsToPersistBeforeTrimOrEvict.mapNotNull { cid ->
                val full = cachedRangeSteps(cid).ifEmpty { currentSteps[cid].orEmpty() }
                if (full.isNotEmpty()) cid to full else null
            }
            if (snapshotsToPersist.isNotEmpty()) {
                draftPersistenceScope.launch {
                    for ((cid, fullSteps) in snapshotsToPersist) {
                        try {
                            saveStepsToDisk(cid, fullSteps)
                        } catch (ce: CancellationException) {
                            throw ce
                        } catch (_: Throwable) {
                            // Best-effort async persistence of recoverable snapshot before trim/evict.
                        }
                    }
                }
            }
        }
        applyEvictionPlanInMemory(plan = plan, pressureLevel = pressureLevel, budget = budget, nowMs = nowMs)
        return plan
    }

    private fun applyEvictionPlanInMemory(
        plan: CacheEvictionPlan,
        pressureLevel: MemoryPressureLevel,
        budget: CacheBudgetConfig,
        nowMs: Long,
    ) {
        val dropOffscreenRenders = plan.dropOffscreenRenderedCaches || pressureLevel != MemoryPressureLevel.NORMAL
        if (dropOffscreenRenders) {
            markdownCache.clear()
        }
        if (plan.cascadeIdsToEvict.isNotEmpty() || plan.cascadeStepTrimTargets.isNotEmpty() || dropOffscreenRenders) {
            val evictSet = plan.cascadeIdsToEvict.toSet()
            // Precompute trimmed steps & display items outside `_state.update` so CAS retries
            // never re-run O(N) `buildDisplayItems` projection work.
            val currentStepsSnapshot = _state.value.stepsByCascadeId
            val activeCid = _state.value.activeCascadeId
            val precomputedTrims = LinkedHashMap<String, Pair<List<CascadeStep>, List<CascadeDisplayItem>?>>()
            for ((cid, targetSteps) in plan.cascadeStepTrimTargets) {
                if (cid in evictSet) continue
                val existing = currentStepsSnapshot[cid] ?: continue
                if (existing.size > targetSteps) {
                    val trimmed = CacheValueTierPolicy.trimStepsPreservingCore(existing, targetSteps)
                    val rebuiltDisplay = if (!dropOffscreenRenders || cid == activeCid) {
                        CascadeDisplayItem.buildDisplayItems(trimmed)
                    } else {
                        null
                    }
                    precomputedTrims[cid] = trimmed to rebuiltDisplay
                }
            }
            _state.update { prev ->
                val nextSteps = prev.stepsByCascadeId.toMutableMap()
                val nextDisplay = prev.displayItemsByCascadeId.toMutableMap()
                val nextRev = prev.timelineRevisionByCascadeId.toMutableMap()
                if (dropOffscreenRenders) {
                    for (cid in nextDisplay.keys.toList()) {
                        if (cid != prev.activeCascadeId) {
                            nextDisplay.remove(cid)
                        }
                    }
                }
                for (cid in evictSet) {
                    nextSteps.remove(cid)
                    nextDisplay.remove(cid)
                    nextRev.remove(cid)
                }
                for ((cid, trimmedPair) in precomputedTrims) {
                    if (nextSteps.containsKey(cid)) {
                        nextSteps[cid] = trimmedPair.first
                        if (trimmedPair.second != null) {
                            nextDisplay[cid] = trimmedPair.second!!
                        } else {
                            nextDisplay.remove(cid)
                        }
                        nextRev[cid] = ++nextTimelineRevision
                    }
                }
                prev.copy(
                    stepsByCascadeId = nextSteps,
                    displayItemsByCascadeId = nextDisplay,
                    timelineRevisionByCascadeId = nextRev,
                )
            }
            if (evictSet.isNotEmpty()) {
                confirmedServerStepsByCascadeId.update { it - evictSet }
                stepRangeCacheByCascadeId.update { it - evictSet }
                syncedMarkersByCascadeId.update { it - evictSet }
                preloadOnlyCascadeIds.update { it - evictSet }
                invalidatedCascadeIds.update { it - evictSet }
            }
            // Trim confirmed & range caches alongside visible step trims so RAM footprint genuinely drops.
            if (precomputedTrims.isNotEmpty()) {
                confirmedServerStepsByCascadeId.update { prev ->
                    var next = prev
                    for ((cid, pair) in precomputedTrims) {
                        if (cid in next) {
                            val confirmedTrimmed = pair.first.filterNot { it.isQueuedInOutbox }
                            next = next + (cid to confirmedTrimmed)
                        }
                    }
                    next
                }
                stepRangeCacheByCascadeId.update { prev ->
                    var next = prev
                    for ((cid, pair) in precomputedTrims) {
                        if (cid in next) {
                            val trimmedMap = LinkedHashMap<Int, CascadeStep>(pair.first.size)
                            for (step in pair.first) {
                                if (!step.isQueuedInOutbox) trimmedMap[step.stepIndex] = step
                            }
                            next = next + (cid to trimmedMap)
                        }
                    }
                    next
                }
            }
            for ((_, reason) in plan.evictionReasonsByCascadeId) {
                dev.antigravity.shared.protocol.OperationDiagnosticTrace.shared.recordCacheEviction(reason, 1)
            }
            if (plan.cascadeStepTrimTargets.isNotEmpty()) {
                dev.antigravity.shared.protocol.OperationDiagnosticTrace.shared.recordCacheEviction(
                    "trim_pressure_${pressureLevel.name.lowercase()}",
                    plan.cascadeStepTrimTargets.size,
                )
            }
        }
        if (pressureLevel != MemoryPressureLevel.NORMAL) {
            projectionStorage.trimInMemorySteps(
                protectedCascadeIds = protectedHighValueCascadeIds(nowMs),
                maxEntries = budget.maxConversations,
            )
        }
    }

    private fun buildCacheSignalsSnapshot(nowMs: Long): List<ConversationCacheSignals> {
        val st = _state.value
        val activeId = st.activeCascadeId
        val accessMap = lastRealUserAccessEpochMsByCascadeId.value
        val visitsMap = userVisitCountByCascadeId.value
        val preloadSet = preloadOnlyCascadeIds.value
        val invalidatedSet = invalidatedCascadeIds.value
        val hostMap = hostScopeByCascadeId.value
        val accountScope = activeAccountScopeKey.value
        val pendingOptimistic = pendingOptimisticTurnsByCascadeId.value
        return st.stepsByCascadeId.entries.map { (cid, steps) ->
            val summaryMeta = summaryCacheMetadataProvider?.invoke(cid)
            val hasWaitingStep = steps.any { !it.isQueuedInOutbox && (it.status == CortexStepStatus.WAITING || it.status == CortexStepStatus.BLOCKED) }
            val hasRunningStep = steps.any { !it.isQueuedInOutbox && (it.status == CortexStepStatus.IN_PROGRESS || it.status == CortexStepStatus.PENDING) }
            val hasQueuedStep = steps.any { it.isQueuedInOutbox }
            val status = summaryMeta?.status ?: CortexStepStatus.UNSPECIFIED
            val isWaiting = hasWaitingStep || status == CortexStepStatus.WAITING || status == CortexStepStatus.BLOCKED
            val isRunning = hasRunningStep || status == CortexStepStatus.IN_PROGRESS || status == CortexStepStatus.PENDING
            val isUnread = summaryMeta?.isUnread == true
            val isCompletedUnread = isUnread && !isRunning && !isWaiting && status != CortexStepStatus.ERROR
            val isFailedUnread = isUnread && status == CortexStepStatus.ERROR
            val hasPendingDurable = hasQueuedStep ||
                st.retryingOutboxByCascadeId.containsKey(cid) ||
                st.lastFailedSendByCascadeId.containsKey(cid) ||
                !pendingOptimistic[cid].isNullOrEmpty()
            val hasDisplayCache = !st.displayItemsByCascadeId[cid].isNullOrEmpty()
            val renderedBytes = if (hasDisplayCache) CacheValueTierPolicy.estimateRenderedMarkdownBytes(steps) else 0L
            val footprint = CacheValueTierPolicy.estimateMemoryFootprint(steps, renderedMarkdownBytes = renderedBytes)
            ConversationCacheSignals(
                cascadeId = cid,
                isActiveVisible = cid == activeId,
                isWaitingApproval = isWaiting,
                isRunning = isRunning,
                isCompletedUnread = isCompletedUnread,
                isFailedUnread = isFailedUnread,
                isPinned = summaryMeta?.isPinned == true,
                isArchived = summaryMeta?.isArchived == true,
                hasPendingOutboxOrFailed = hasPendingDurable,
                isPreloadOnly = cid in preloadSet,
                lastRealUserAccessEpochMs = accessMap[cid] ?: 0L,
                userVisitCount = visitsMap[cid] ?: 0,
                stepCount = steps.size,
                estimatedMemoryBytes = footprint.totalEstimatedBytes,
                isOriginHostOffline = summaryMeta?.isOriginHostOffline == true,
                isInvalidated = cid in invalidatedSet,
                stepsObjectBytes = footprint.stepsObjectBytes,
                mediaEmbedBytes = footprint.mediaEmbedBytes,
                renderedMarkdownBytes = footprint.renderedMarkdownBytes,
                accountScopeKey = accountScope,
                hostScopeKey = hostMap[cid].orEmpty(),
            )
        }
    }

    public fun isUnsentLocalNewConversation(cascadeId: String): Boolean {
        if (cascadeId.isBlank()) return true
        if (!isOptimisticLocalDraftId(cascadeId)) return false
        val current = _state.value
        if (current.lastFailedSendByCascadeId.containsKey(cascadeId)) return false
        if (current.retryingOutboxByCascadeId.containsKey(cascadeId)) return false
        return current.stepsByCascadeId[cascadeId].isNullOrEmpty()
    }

    public fun setActiveCascade(
        cascadeId: String,
        markLoadingIfEmpty: Boolean = false,
        markSyncingLatest: Boolean = false,
    ) {
        if (canonicalDraftKey(_state.value.activeCascadeId) != canonicalDraftKey(cascadeId)) {
            flushPendingDraftPersistence()
        }
        if (cascadeId.isNotBlank()) {
            recordRealUserVisit(cascadeId)
        }
        onActiveCascadeChanged?.invoke(cascadeId)
        activePeekHydrationJob?.cancel()
        activePeekHydrationJob = null
        val rawPeekedSteps = if (cascadeId.isNotBlank() && _state.value.stepsByCascadeId[cascadeId].isNullOrEmpty()) {
            projectionStorage.peekCachedSteps(cascadeId)?.takeIf { it.isNotEmpty() }
        } else {
            null
        }
        // For large cached histories (> 40 steps) outside verification mode, offload step sanitization
        // and `buildDisplayItems` to `workDispatcher` so tapping a conversation in the drawer never
        // blocks the UI click / drawer-close transition frame.
        val shouldDeferPeekBuild = rawPeekedSteps != null && !isVerificationMode && rawPeekedSteps.size > 40
        val peekedSteps = if (shouldDeferPeekBuild) {
            null
        } else {
            rawPeekedSteps?.map { it.sanitizingLegacyCorruptedMcpStep() }
        }
        val peekedDisplayItems = peekedSteps?.let { CascadeDisplayItem.buildDisplayItems(it) }
        val peekRevision = if (!peekedSteps.isNullOrEmpty()) (++nextTimelineRevision) else 0L
        _state.update { prev ->
            val existingInState = prev.stepsByCascadeId[cascadeId]
            val hydratedStepsMap = if (existingInState.isNullOrEmpty() && !peekedSteps.isNullOrEmpty()) {
                prev.stepsByCascadeId + (cascadeId to peekedSteps)
            } else {
                prev.stepsByCascadeId
            }
            val hydratedDisplayMap = if (existingInState.isNullOrEmpty() && !peekedDisplayItems.isNullOrEmpty()) {
                prev.displayItemsByCascadeId + (cascadeId to peekedDisplayItems)
            } else {
                prev.displayItemsByCascadeId
            }
            val hydratedRevisionMap = if (existingInState.isNullOrEmpty() && peekRevision > 0L) {
                prev.timelineRevisionByCascadeId + (cascadeId to peekRevision)
            } else {
                prev.timelineRevisionByCascadeId
            }
            val hasCachedSteps = !hydratedStepsMap[cascadeId].isNullOrEmpty()
            val isDraft = isOptimisticLocalDraftId(cascadeId)
            val nextLoading = when {
                hasCachedSteps || isDraft -> false
                markLoadingIfEmpty && cascadeId.isNotBlank() -> true
                else -> prev.activeCascadeId == cascadeId && prev.isLoadingSteps
            }
            val nextSyncingLatest = when {
                isDraft || cascadeId.isBlank() -> false
                markSyncingLatest -> true
                else -> prev.activeCascadeId == cascadeId && prev.isSyncingLatestSteps
            }
            val failedForTarget = prev.lastFailedSendByCascadeId[cascadeId]
            val nextErrorText = when {
                failedForTarget != null -> formatSendBannerMessage(failedForTarget.errorMessage)
                prev.activeCascadeId == cascadeId -> prev.stepLoadErrorText
                else -> null
            }
            val clearPendingDraft = cascadeId.isNotBlank() && prev.pendingDraftConversation != null
            val prevKey = canonicalDraftKey(prev.activeCascadeId)
            val nextKey = canonicalDraftKey(cascadeId)
            val shouldSwitchDraft = prevKey != nextKey || clearPendingDraft
            val nextDraft = if (shouldSwitchDraft) {
                if (nextKey.isEmpty()) ComposerDraft.EMPTY else prev.draftObjectsByCascadeId[nextKey] ?: ComposerDraft.EMPTY
            } else {
                prev.draft
            }
            prev.copy(
                activeCascadeId = cascadeId,
                stepReadTimeoutSinceMs = prev.stepReadTimeoutSinceMs.takeIf { prev.activeCascadeId == cascadeId },
                stepsByCascadeId = hydratedStepsMap,
                displayItemsByCascadeId = hydratedDisplayMap,
                timelineRevisionByCascadeId = hydratedRevisionMap,
                isLoadingSteps = nextLoading,
                isSyncingLatestSteps = nextSyncingLatest,
                stepLoadErrorText = nextErrorText,
                draft = nextDraft,
                pendingDraftConversation = if (clearPendingDraft) null else prev.pendingDraftConversation,
            )
        }
        if (shouldDeferPeekBuild && rawPeekedSteps != null) {
            val targetCid = cascadeId
            activePeekHydrationJob = draftPersistenceScope.launch {
                val sanitized = CascadeStep.canonicalizeSteps(rawPeekedSteps.map { it.sanitizingLegacyCorruptedMcpStep() })
                val built = CascadeDisplayItem.buildDisplayItems(sanitized)
                val rev = ++nextTimelineRevision
                _state.update { prev ->
                    if (!prev.stepsByCascadeId[targetCid].isNullOrEmpty()) {
                        prev
                    } else {
                        prev.copy(
                            stepsByCascadeId = prev.stepsByCascadeId + (targetCid to sanitized),
                            displayItemsByCascadeId = prev.displayItemsByCascadeId + (targetCid to built),
                            timelineRevisionByCascadeId = prev.timelineRevisionByCascadeId + (targetCid to rev),
                            isLoadingSteps = if (prev.activeCascadeId == targetCid) false else prev.isLoadingSteps,
                        )
                    }
                }
            }
        }
    }

    /**
     * Hydrates persisted failed-send records and pending outbox entries from [projectionStorage]
     * on cold launch. Any outbox entry that already reached [OutboxRetryPolicy.MAX_AUTO_RETRIES]
     * or exceeded [OutboxRetryPolicy.STALE_OUTBOX_TTL_MS] while the app was closed is promoted
     * straight into a persisted [FailedSendRequest] so stale prompts never fire silently hours later.
     *
     * Returns `true` if fresh pending outbox entries remain and should resume exponential backoff.
     */
    @Throws(Throwable::class)
    public suspend fun hydratePersistedDeliveryState(nowMs: Long = currentTimeMillis()): Boolean =
        withContext(workDispatcher) {
        val persistedFailed = projectionStorage.loadFailedSends()
        val failedMap = linkedMapOf<String, FailedSendRequest>()
        for (req in persistedFailed) {
            if (req.cascadeId.isNotBlank()) {
                failedMap[req.cascadeId] = req
            }
        }
        val pending = projectionStorage.loadPendingOutbox()
        val activeRetrying = linkedMapOf<String, OutboxRetryStatus>()
        var freshPendingCount = 0
        for (entry in pending) {
            if (!entry.hasContentToSend) {
                projectionStorage.removeOutbox(entry.id)
                continue
            }
            val isExhausted = entry.retryCount >= OutboxRetryPolicy.MAX_AUTO_RETRIES
            val isStaleAfterRestart = OutboxRetryPolicy.hasWaitedTooLong(entry.createdAtEpochMs, nowMs)
            val otherFailure = entry.otherFailureIn(failedMap, entry.cascadeId)
            if (otherFailure != null && (isExhausted || isStaleAfterRestart || entry.isHeldBy(otherFailure))) {
                freshPendingCount += 1
                continue
            }
            if (isExhausted || isStaleAfterRestart) {
                projectionStorage.removeOutbox(entry.id)
                entry.stepIndex?.let { markStepQueued(entry.cascadeId, it, queued = false) }
                val reason = when {
                    !entry.lastErrorMessage.isNullOrBlank() -> entry.lastErrorMessage
                    isStaleAfterRestart -> "Send timed out while app was closed"
                    else -> "Host offline (failed after ${OutboxRetryPolicy.MAX_AUTO_RETRIES} retries)"
                }
                val promoted = FailedSendRequest(
                    cascadeId = entry.cascadeId,
                    stepIndex = entry.stepIndex ?: 0,
                    message = entry.messageText.orEmpty(),
                    workspaceUri = entry.workspaceUri,
                    attachments = entry.attachments,
                    modelId = entry.modelId ?: "MODEL_PLACEHOLDER_M37",
                    effort = entry.effort ?: ThinkingEffortLevel.HIGH,
                    mode = entry.mode ?: CascadeExecutionMode.PLANNING,
                    agentPersona = entry.agentPersona,
                    isCloud = entry.isCloud,
                    cloudProjectId = entry.cloudProjectId,
                    localProjectId = entry.localProjectId,
                    permissionPreset = entry.permissionPreset,
                    instanceUuidOverride = entry.instanceUuidOverride,
                    isOptimisticDraft = entry.isOptimisticDraft || isOptimisticLocalDraftId(entry.cascadeId),
                    isModelAlias = entry.isModelAlias,
                    knownStepCount = entry.knownStepCount,
                    deliveryStrategy = entry.deliveryStrategy,
                    errorMessage = reason,
                    attemptCount = entry.retryCount,
                    failedAtEpochMs = nowMs,
                    clientMessageId = entry.clientMessageId,
                    deliveryStateCode = if (entry.wasDispatchedOnline) {
                        SendDeliveryState.UNKNOWN_PENDING_RECONCILIATION.wireValue
                    } else {
                        SendDeliveryState.FAILED.wireValue
                    },
                    baselineMaxStepIndex = entry.baselineMaxStepIndex,
                    draftParts = entry.draftParts,
                )
                projectionStorage.saveFailedSend(promoted)
                failedMap[entry.cascadeId] = promoted
            } else {
                freshPendingCount += 1
                activeRetrying[entry.cascadeId] = OutboxRetryStatus(
                    cascadeId = entry.cascadeId,
                    stepIndex = entry.stepIndex ?: 0,
                    attemptCount = entry.retryCount,
                    maxAttempts = OutboxRetryPolicy.MAX_AUTO_RETRIES,
                    nextRetryAtEpochMs = entry.nextRetryAtEpochMs,
                    isRetryingNow = false,
                    lastErrorMessage = entry.lastErrorMessage,
                    awaitingDeliveryConfirmation = entry.wasDispatchedOnline,
                )
            }
        }
        val cidsToWarm = (failedMap.keys + activeRetrying.keys).distinct()
        for (cid in cidsToWarm) {
            var steps = _state.value.stepsByCascadeId[cid].orEmpty()
            if (steps.isEmpty()) {
                val cached = projectionStorage.loadSteps(cid)
                if (cached.isNotEmpty()) {
                    putSteps(cid, cached)
                    steps = cached
                }
            }
            val failed = failedMap[cid]
            if (failed != null) {
                val queuedStepIndices = pending.filter { it.cascadeId == cid }.mapNotNull { it.stepIndex }.toSet()
                // A bubble may have been saved without the local mark, so a step with the ID of the message is no proof.
                val confirmedOnDisk = steps.filterNot {
                    it.isQueuedInOutbox || it.isOptimisticLocal || it.stepIndex in queuedStepIndices ||
                        (failed.clientMessageId != null && it.clientMessageId == failed.clientMessageId)
                }
                // Later steps alone prove nothing about the message.
                val isKnownToHaveArrived = (failed.stepIndex > 0 || failed.baselineMaxStepIndex != null) &&
                    confirmedOnDisk.any { it.stepIndex > failed.stepIndex } &&
                    isFailedSendResolvedByServerSteps(failed, withoutOtherMessages(cid, failed.clientMessageId, confirmedOnDisk))
                if (isKnownToHaveArrived) {
                    failedMap.remove(cid)
                    projectionStorage.removeFailedSend(cid)
                    continue
                }
                val existingStep = failedBubbleIn(steps, failed)
                val failedStepIndex = existingStep?.stepIndex
                    ?: maxOf(failed.stepIndex, (steps.maxOfOrNull { it.stepIndex } ?: -1) + 1)
                val failedClientId = failed.clientMessageId?.trim()?.takeIf { it.isNotEmpty() }
                    ?: "hydrated-fail-${cid}-$failedStepIndex"
                val stepToPreserve = existingStep ?: CascadeStep(
                    cascadeId = cid,
                    stepIndex = failedStepIndex,
                    type = CortexStepType.USER_INPUT,
                    status = CortexStepStatus.DONE,
                    createdAtEpochMs = failed.failedAtEpochMs,
                    userInput = failed.message,
                    attachedMentions = failed.attachments.map { it.label },
                    isQueuedInOutbox = false,
                    deliveryStrategy = failed.deliveryStrategy,
                    recordedExecutionMode = failed.mode,
                    recordedModelId = failed.modelId,
                    clientMessageId = failedClientId,
                    localDisplayId = failedClientId,
                    // Saved without this mark, it would pass for a message from the host after the next restart.
                    isOptimisticLocal = true,
                )
                if (existingStep == null) {
                    val nextSteps = steps + stepToPreserve
                    putSteps(cid, nextSteps)
                    projectionStorage.saveSteps(cid, nextSteps)
                }
                if (!isClientMessageConfirmed(failedClientId, cid)) {
                    val confirmedForCid = confirmedServerSteps(cid)
                    val baselineIdx = failed.baselineMaxStepIndex ?: maxOf(-1, failed.stepIndex - 1)
                    val preExisting = confirmedForCid
                        .filter { it.type == CortexStepType.USER_INPUT && it.stepIndex <= baselineIdx }
                        .map { it.stepIndex }
                        .toSet()
                    val protectedStep = stepToPreserve.copy(
                        clientMessageId = failedClientId,
                        localDisplayId = stepToPreserve.localDisplayId ?: failedClientId,
                        isOptimisticLocal = true,
                    )
                    val identity = MessageIdentity(
                        clientMessageId = failedClientId,
                        accountScope = activeAccountScopeKey.value,
                        hostId = hostScopeByCascadeId.value[cid].orEmpty(),
                        cascadeId = cid,
                        createdAtMs = failed.failedAtEpochMs,
                        sendSequence = allocateSendSequence(),
                        localDisplayId = protectedStep.localDisplayId ?: failedClientId,
                    )
                    pendingOptimisticTurnsByCascadeId.update { prev ->
                        val existingPending = prev[cid].orEmpty()
                        if (existingPending.any { it.clientMessageId == failedClientId || it.step.stepIndex == protectedStep.stepIndex }) {
                            prev
                        } else {
                            val failedPasted = failed.attachments.mapNotNull { it.decodedPromptTextItem() }
                            val failedAssembled = LongText.assemblePrompt(typedText = failed.message, pastedTexts = failedPasted)
                            val failedFull = if (failedAssembled.hasPastedTexts) failedAssembled.fullPromptText else failed.message
                            prev + (cid to (existingPending + PendingMessageRecord(
                                identity = identity,
                                baselineMaxStepIndex = baselineIdx,
                                preExistingUserStepIndices = preExisting,
                                normalizedPrompt = normalizeOptimisticPrompt(failedFull),
                                attachmentSignature = AttachmentMatchSignature.fromStep(protectedStep),
                                isBrandNewSession = failed.isOptimisticDraft || isOptimisticLocalDraftId(cid) || baselineIdx < 0,
                                deliveryState = failed.deliveryState,
                                step = protectedStep,
                                expiresAtEpochMs = nowMs + 60_000L,
                                baselineMinLoadedStepIndex = confirmedForCid.minOfOrNull { it.stepIndex },
                                baselineFromConfirmedSteps = confirmedForCid.isNotEmpty(),
                            )))
                        }
                    }
                }
            }
        }
        _state.update { prev ->
            val mergedFailed = failedMap + prev.lastFailedSendByCascadeId
            val mergedRetrying = activeRetrying + prev.retryingOutboxByCascadeId
            val activeFailed = mergedFailed[prev.activeCascadeId]
            prev.copy(
                pendingOutboxCount = freshPendingCount,
                lastFailedSendByCascadeId = mergedFailed,
                retryingOutboxByCascadeId = mergedRetrying,
                stepLoadErrorText = if (activeFailed != null && prev.stepLoadErrorText.isNullOrBlank()) {
                    formatSendBannerMessage(activeFailed.errorMessage)
                } else {
                    prev.stepLoadErrorText
                },
            )
        }
        return@withContext freshPendingCount > 0
    }

    public fun setSyncingLatestSteps(cascadeId: String, isSyncing: Boolean) {
        _state.update { prev ->
            if (prev.activeCascadeId != cascadeId) {
                prev
            } else {
                val isDraft = isOptimisticLocalDraftId(cascadeId)
                val nextSyncing = isSyncing && !isDraft && cascadeId.isNotBlank()
                if (prev.isSyncingLatestSteps == nextSyncing && (!nextSyncing || prev.stepLoadErrorText == null)) {
                    prev
                } else {
                    prev.copy(
                        isSyncingLatestSteps = nextSyncing,
                        stepLoadErrorText = if (nextSyncing || isDraft) {
                            prev.lastFailedSendByCascadeId[cascadeId]?.let { formatSendBannerMessage(it.errorMessage) }
                        } else {
                            prev.stepLoadErrorText
                        },
                    )
                }
            }
        }
    }

    public fun clearLoadingState(cascadeId: String? = null) {
        _state.update { prev ->
            if (cascadeId == null || prev.activeCascadeId == cascadeId) {
                prev.copy(
                    isLoadingSteps = false,
                    isSyncingLatestSteps = false,
                )
            } else {
                prev
            }
        }
    }

    public fun injectDebugSteps(extraSteps: List<CascadeStep>) {
        if (extraSteps.isEmpty()) return
        val grouped = extraSteps.groupBy { it.cascadeId.ifBlank { _state.value.activeCascadeId } }
        for ((cascadeId, incoming) in grouped) {
            if (cascadeId.isEmpty()) continue
            val existing = _state.value.stepsByCascadeId[cascadeId].orEmpty()
            val byIndex = linkedMapOf<Int, CascadeStep>()
            for (step in existing) byIndex[step.stepIndex] = step
            for (step in incoming) byIndex[step.stepIndex] = step.copy(cascadeId = cascadeId)
            val merged = byIndex.values.sortedBy { it.stepIndex }
            putSteps(cascadeId, merged)
        }
    }

    public fun seedFixtureSteps(
        stepsByCascade: Map<String, List<CascadeStep>>,
        questions: List<StructuredQuestionStepItem>,
        activeQuestionStepIndex: Int = 1,
    ) {
        val displayMap = stepsByCascade.mapValues { (_, steps) ->
            CascadeDisplayItem.buildDisplayItems(steps)
        }
        val clampedQuestionIdx = if (questions.isEmpty()) {
            activeQuestionStepIndex
        } else {
            activeQuestionStepIndex.coerceIn(0, questions.lastIndex)
        }
        confirmedServerStepsByCascadeId.value = stepsByCascade.mapValues { (_, steps) ->
            MessageEchoReconciler.extractConfirmedServerSteps(steps)
        }
        _state.update { prev ->
            prev.copy(
                stepsByCascadeId = stepsByCascade,
                displayItemsByCascadeId = displayMap,
                structuredQuestions = questions,
                activeQuestionStepIndex = clampedQuestionIdx,
                homeDraft = ComposerDraft.EMPTY,
                draftObjectsByCascadeId = emptyMap(),
                isLoadingSteps = false,
                isSyncingLatestSteps = false,
                stepLoadErrorText = null,
            )
        }
    }

    public fun setHomeDraft(draft: ComposerDraft) {
        var nextHome = ComposerDraft.EMPTY
        var nextDrafts: Map<String, ComposerDraft> = emptyMap()
        var shouldPersist = false
        var isCleared = false
        _state.update { prev ->
            val prevNormalized = normalizePersistedDraftObject(prev.homeDraft)
            val nextNormalized = normalizePersistedDraftObject(draft)
            shouldPersist = prevNormalized != nextNormalized
            isCleared = nextNormalized == null
            nextHome = draft
            nextDrafts = prev.draftObjectsByCascadeId
            if (prev.homeDraft == draft) {
                prev
            } else {
                prev.copy(homeDraft = draft)
            }
        }
        if (shouldPersist && !isVerificationMode) {
            if (isCleared) {
                persistDraftsImmediately(homeDraft = nextHome, conversationDrafts = nextDrafts)
            } else {
                scheduleDebouncedDraftPersistence(homeDraft = nextHome, conversationDrafts = nextDrafts)
            }
        }
    }

    public fun setHomeDraftInputText(text: String) {
        if (text == _state.value.homeDraft.plainText) return
        setHomeDraft(ComposerDraft.plain(text))
    }

    public fun setDraft(draft: ComposerDraft): Unit = writeDraftObject(cascadeId = null, draft = draft)

    public fun setDraftInputText(text: String) {
        if (text == _state.value.draft.plainText) return
        writeDraftObject(cascadeId = null, draft = ComposerDraft.plain(text))
    }

    /** Whether the text field on screen is the one of [cascadeId]. */
    internal fun isDraftOpen(cascadeId: String): Boolean = openDraftKey(_state.value) == canonicalDraftKey(cascadeId)

    /** Ordered draft of [cascadeId], also when another conversation is open. */
    public fun draftOf(cascadeId: String): ComposerDraft {
        val current = _state.value
        val key = canonicalDraftKey(cascadeId)
        return if (openDraftKey(current) == key) current.draft else current.draftObjectsByCascadeId[key] ?: ComposerDraft.EMPTY
    }

    /** What is typed in [cascadeId], also when another conversation is open. */
    internal fun draftText(cascadeId: String): String = draftOf(cascadeId).plainText

    public fun setDraft(cascadeId: String, draft: ComposerDraft): Unit = writeDraftObject(cascadeId, draft)

    internal fun setDraftText(cascadeId: String, text: String): Unit =
        writeDraftObject(cascadeId, ComposerDraft.plain(text))

    private fun openDraftKey(state: CascadeChatState): String =
        if (state.pendingDraftConversation == null) canonicalDraftKey(state.activeCascadeId) else ""

    /** Without a [cascadeId] the draft belongs to whatever is open. */
    private fun writeDraftObject(cascadeId: String?, draft: ComposerDraft) {
        var nextHome = ComposerDraft.EMPTY
        var nextDrafts: Map<String, ComposerDraft> = emptyMap()
        var shouldPersist = false
        var isCleared = false
        _state.update { prev ->
            val openKey = openDraftKey(prev)
            val key = cascadeId?.let(::canonicalDraftKey) ?: openKey
            val updatedDrafts = if (key.isNotEmpty()) {
                updateConversationDraftObjectMap(prev.draftObjectsByCascadeId, key, draft)
            } else {
                prev.draftObjectsByCascadeId
            }
            val updatedActive = if (key == openKey) draft else prev.draft
            shouldPersist = key.isNotEmpty() && updatedDrafts != prev.draftObjectsByCascadeId
            isCleared = normalizePersistedDraftObject(draft) == null
            nextHome = prev.homeDraft
            nextDrafts = updatedDrafts
            if (prev.draft == updatedActive && updatedDrafts == prev.draftObjectsByCascadeId) {
                prev
            } else {
                prev.copy(
                    draft = updatedActive,
                    draftObjectsByCascadeId = updatedDrafts,
                )
            }
        }
        if (shouldPersist && !isVerificationMode) {
            if (isCleared) {
                persistDraftsImmediately(homeDraft = nextHome, conversationDrafts = nextDrafts)
            } else {
                scheduleDebouncedDraftPersistence(homeDraft = nextHome, conversationDrafts = nextDrafts)
            }
        }
    }

    public fun removeDraftForCascade(cascadeId: String) {
        val key = canonicalDraftKey(cascadeId)
        if (key.isEmpty()) return
        var nextHome = ComposerDraft.EMPTY
        var nextDrafts: Map<String, ComposerDraft> = emptyMap()
        var shouldPersist = false
        _state.update { prev ->
            val existed = key in prev.draftObjectsByCascadeId
            val updatedDrafts = if (existed) prev.draftObjectsByCascadeId - key else prev.draftObjectsByCascadeId
            val clearActive = canonicalDraftKey(prev.activeCascadeId) == key && prev.pendingDraftConversation == null
            shouldPersist = existed
            nextHome = prev.homeDraft
            nextDrafts = updatedDrafts
            if (!existed && (!clearActive || prev.draft.isEmpty)) {
                prev
            } else {
                prev.copy(
                    draft = if (clearActive) ComposerDraft.EMPTY else prev.draft,
                    draftObjectsByCascadeId = updatedDrafts,
                )
            }
        }
        if (shouldPersist && !isVerificationMode) {
            persistDraftsImmediately(homeDraft = nextHome, conversationDrafts = nextDrafts)
        }
    }

    /**
     * Flushes any debounced composer draft write synchronously to [preferencesStore].
     * Safe to call on conversation switch, screen exit, backgrounding, or coordinator teardown.
     */
    public fun flushPendingDraftPersistence() {
        draftPersistJob?.cancel()
        draftPersistJob = null
        val pending = pendingDraftPersist ?: return
        pendingDraftPersist = null
        if (!isVerificationMode) {
            persistDrafts(homeDraft = pending.first, conversationDrafts = pending.second)
        }
    }

    public fun closeDraftPersistence() {
        flushPendingDraftPersistence()
        draftPersistenceScope.cancel()
    }

    private fun scheduleDebouncedDraftPersistence(
        homeDraft: ComposerDraft,
        conversationDrafts: Map<String, ComposerDraft>,
    ) {
        pendingDraftPersist = homeDraft to conversationDrafts
        draftPersistJob?.cancel()
        val debounceMs = draftPersistDebounceMs
        if (debounceMs <= 0L) {
            flushPendingDraftPersistence()
            return
        }
        draftPersistJob = draftPersistenceScope.launch {
            delay(debounceMs)
            flushPendingDraftPersistence()
        }
    }

    private fun persistDraftsImmediately(
        homeDraft: ComposerDraft,
        conversationDrafts: Map<String, ComposerDraft>,
    ) {
        draftPersistJob?.cancel()
        draftPersistJob = null
        pendingDraftPersist = null
        persistDrafts(homeDraft = homeDraft, conversationDrafts = conversationDrafts)
    }

    public fun setPendingDraftConversation(
        draft: PendingDraftConversation?,
        workflowCommand: String? = draft?.workflowCommand,
        draftText: String? = null,
    ) {
        val normalizedWorkflow = workflowCommand?.trim()?.takeIf { it.isNotEmpty() }
        val wfRef = normalizedWorkflow?.let { ComposerNameRef.fromCommandToken(it) }
        _state.update { prev ->
            val nextDraft = when {
                wfRef != null -> {
                    val body = draftText ?: ""
                    val parts = buildList {
                        add(ComposerDraftPart.Name(wfRef))
                        add(ComposerDraftPart.Text(" "))
                        if (body.isNotEmpty()) add(ComposerDraftPart.Text(body))
                    }
                    ComposerDraft.of(parts)
                }
                draftText != null -> ComposerDraft.plain(draftText)
                else -> prev.draft
            }
            prev.copy(
                activeCascadeId = if (draft != null) "" else prev.activeCascadeId,
                pendingDraftConversation = draft,
                draft = nextDraft,
                isLoadingSteps = false,
                isSyncingLatestSteps = false,
                stepLoadErrorText = null,
            )
        }
    }

    public fun updatePendingDraftConversation(
        transform: (PendingDraftConversation) -> PendingDraftConversation,
    ) {
        _state.update { prev ->
            val current = prev.pendingDraftConversation ?: return@update prev
            prev.copy(pendingDraftConversation = transform(current))
        }
    }

    public fun discardPendingDraftConversation() {
        _state.update { prev ->
            if (prev.pendingDraftConversation == null) {
                prev
            } else {
                prev.copy(
                    pendingDraftConversation = null,
                    draft = ComposerDraft.EMPTY,
                    isLoadingSteps = false,
                    isSyncingLatestSteps = false,
                    stepLoadErrorText = null,
                )
            }
        }
    }

    public fun removeLocalDraftState(cascadeId: String) {
        if (cascadeId.isBlank()) return
        pendingOptimisticTurnsByCascadeId.update { it - cascadeId }
        stepReadsByCascadeId.update { it - cascadeId }
        syncedMarkersByCascadeId.update { it - cascadeId }
        _state.update { prev ->
            val clearingActive = prev.activeCascadeId == cascadeId
            prev.copy(
                activeCascadeId = if (clearingActive) "" else prev.activeCascadeId,
                stepsByCascadeId = prev.stepsByCascadeId - cascadeId,
                lastFailedSendByCascadeId = prev.lastFailedSendByCascadeId - cascadeId,
                isLoadingSteps = if (clearingActive) false else prev.isLoadingSteps,
                stepLoadErrorText = if (clearingActive) null else prev.stepLoadErrorText,
            )
        }
    }

    public fun toggleThinkingExpanded(stepId: String) {
        _state.update { prev ->
            val next = if (stepId in prev.expandedThinkingStepIds) {
                prev.expandedThinkingStepIds - stepId
            } else {
                prev.expandedThinkingStepIds + stepId
            }
            prev.copy(expandedThinkingStepIds = next)
        }
    }

    public fun toggleEvidenceGroupExpanded(groupId: String, isAutoExpanded: Boolean = false) {
        _state.update { prev ->
            if (isAutoExpanded) {
                val isCurrentlyCollapsed = groupId in prev.collapsedLiveEvidenceGroupIds
                if (isCurrentlyCollapsed) {
                    prev.copy(
                        collapsedLiveEvidenceGroupIds = prev.collapsedLiveEvidenceGroupIds - groupId,
                    )
                } else {
                    prev.copy(
                        collapsedLiveEvidenceGroupIds = prev.collapsedLiveEvidenceGroupIds + groupId,
                        expandedEvidenceGroupIds = prev.expandedEvidenceGroupIds - groupId,
                        additionalEvidenceStepsByGroup = prev.additionalEvidenceStepsByGroup - groupId,
                    )
                }
            } else {
                val wasExpanded = groupId in prev.expandedEvidenceGroupIds
                val next = if (wasExpanded) {
                    prev.expandedEvidenceGroupIds - groupId
                } else {
                    prev.expandedEvidenceGroupIds + groupId
                }
                val nextExtra = if (wasExpanded) {
                    prev.additionalEvidenceStepsByGroup - groupId
                } else {
                    prev.additionalEvidenceStepsByGroup
                }
                prev.copy(
                    expandedEvidenceGroupIds = next,
                    additionalEvidenceStepsByGroup = nextExtra,
                )
            }
        }
    }

    public fun revealEarlierEvidenceSteps(groupId: String) {
        _state.update { prev ->
            val counts = prev.additionalEvidenceStepsByGroup
            prev.copy(additionalEvidenceStepsByGroup = counts + (groupId to ((counts[groupId] ?: 0) + 30)))
        }
    }

    public fun setActiveQuestionStepIndex(stepIndex: Int) {
        _state.update { prev ->
            val clamped = if (prev.structuredQuestions.isEmpty()) {
                stepIndex.coerceAtLeast(0)
            } else {
                stepIndex.coerceIn(0, prev.structuredQuestions.lastIndex)
            }
            prev.copy(activeQuestionStepIndex = clamped)
        }
    }

    public fun toggleQuestionOption(option: String, stepIndex: Int? = null) {
        _state.update { prev ->
            val targetIdx = stepIndex ?: prev.activeQuestionStepIndex
            if (targetIdx !in prev.structuredQuestions.indices) return@update prev
            val updated = prev.structuredQuestions.mapIndexed { idx, item ->
                if (idx != targetIdx) {
                    item
                } else {
                    val nextSelected = if (item.isMultiSelect) {
                        if (option in item.selectedOptions) item.selectedOptions - option else item.selectedOptions + option
                    } else {
                        setOf(option)
                    }
                    item.copy(
                        selectedOptions = nextSelected,
                        isCompleted = nextSelected.isNotEmpty() || item.customWriteIn.isNotBlank(),
                    )
                }
            }
            prev.copy(structuredQuestions = updated)
        }
    }

    public fun setQuestionCustomWriteIn(text: String, stepIndex: Int? = null) {
        _state.update { prev ->
            val targetIdx = stepIndex ?: prev.activeQuestionStepIndex
            if (targetIdx !in prev.structuredQuestions.indices) return@update prev
            val updated = prev.structuredQuestions.mapIndexed { idx, item ->
                if (idx != targetIdx) {
                    item
                } else {
                    item.copy(
                        customWriteIn = text,
                        isCompleted = item.selectedOptions.isNotEmpty() || text.isNotBlank(),
                    )
                }
            }
            prev.copy(structuredQuestions = updated)
        }
    }

    public fun advanceQuestionStep() {
        _state.update { prev ->
            if (prev.structuredQuestions.isEmpty()) return@update prev
            val currentIdx = prev.activeQuestionStepIndex.coerceIn(0, prev.structuredQuestions.lastIndex)
            val nextIdx = (currentIdx + 1).coerceAtMost(prev.structuredQuestions.lastIndex)
            val updated = prev.structuredQuestions.mapIndexed { idx, item ->
                if (idx == currentIdx) {
                    item.copy(
                        isCompleted = item.selectedOptions.isNotEmpty() ||
                            item.customWriteIn.isNotBlank() ||
                            item.isCompleted,
                    )
                } else {
                    item
                }
            }
            prev.copy(
                structuredQuestions = updated,
                activeQuestionStepIndex = nextIdx,
            )
        }
    }

    public fun previousQuestionStep() {
        _state.update { prev ->
            prev.copy(activeQuestionStepIndex = (prev.activeQuestionStepIndex - 1).coerceAtLeast(0))
        }
    }

    public fun applySubagentWaitingSteps(
        cascadeId: String,
        waitingSteps: List<CascadeStep>,
    ) {
        if (cascadeId.isBlank()) return
        val filtered = waitingSteps
            .filter { it.isWaitingForUser }
            .distinctBy { it.waitingInteractionKey }
        _state.update { prev ->
            val current = prev.pendingSubagentWaitingStepsByCascadeId[cascadeId].orEmpty()
            if (current == filtered) {
                prev
            } else {
                unreadApprovalRequest.onStepsChanged(cascadeId, before = current, after = filtered)
                val nextMap = if (filtered.isEmpty()) {
                    prev.pendingSubagentWaitingStepsByCascadeId - cascadeId
                } else {
                    prev.pendingSubagentWaitingStepsByCascadeId + (cascadeId to filtered)
                }
                prev.copy(pendingSubagentWaitingStepsByCascadeId = nextMap)
            }
        }
    }

    /**
     * Reconciles server-authoritative pending Steer (`NEXT_INVOCATION`) messages delivered by
     * `AgentStateUpdate.pending_agent_messages_update` (field 20) into the visible timeline so
     * mid-turn Steer messages survive App restarts and sync across PC/Browser/Phone.
     */
    public fun applyServerPendingSteerMessages(
        cascadeId: String,
        pendingSteers: List<PendingAgentMessage>,
    ): Boolean {
        if (cascadeId.isBlank()) return false
        val filtered = pendingSteers.filter { it.isSteerNextInvocation }
        val prevList = serverPendingSteersByCascadeId.value[cascadeId].orEmpty()
        if (prevList == filtered) return false
        serverPendingSteersByCascadeId.update { prev ->
            if (filtered.isEmpty()) prev - cascadeId else prev + (cascadeId to filtered)
        }
        val baseConfirmed = confirmedServerSteps(cascadeId).ifEmpty {
            MessageEchoReconciler.extractConfirmedServerSteps(_state.value.stepsByCascadeId[cascadeId].orEmpty())
        }
        val merged = mergeRemoteStepsPreservingOptimisticTurn(
            cascadeId = cascadeId,
            remoteSteps = baseConfirmed,
            source = StepMergeSource.STREAM_DELTA,
        )
        putSteps(cascadeId = cascadeId, steps = merged)
        return true
    }

    public fun serverPendingSteersFor(cascadeId: String): List<PendingAgentMessage> =
        serverPendingSteersByCascadeId.value[cascadeId].orEmpty()

    public fun syncSubagentWaitingStepsFromSummaries(summaries: List<CascadeSummary>) {
        if (summaries.isEmpty()) return
        _state.update { prev ->
            var changed = false
            val nextMap = prev.pendingSubagentWaitingStepsByCascadeId.toMutableMap()
            for (summary in summaries) {
                val cid = summary.cascadeId
                if (cid.isBlank()) continue
                val mainSteps = prev.stepsByCascadeId[cid].orEmpty()
                val unconfirmedIndices = prev.pendingOptimisticStepIndicesByCascadeId[cid].orEmpty()
                val mainKeys = CascadeStep.activeMainWaitingSteps(mainSteps, unconfirmedIndices)
                    .mapTo(HashSet()) { it.waitingInteractionKey }
                val summaryExtra = summary.pendingWaitingSteps
                    .filter { ws ->
                        ws.isWaitingForUser &&
                            !CascadeStep.isResolvedOrSupersededMainWaitingStep(ws, mainSteps, unconfirmedIndices) &&
                            (ws.isSubagentWaitingStep || ws.waitingInteractionKey !in mainKeys)
                    }
                    .distinctBy { it.waitingInteractionKey }
                val existing = nextMap[cid].orEmpty()
                if (summaryExtra.isNotEmpty()) {
                    if (existing != summaryExtra) {
                        unreadApprovalRequest.onStepsChanged(cid, before = existing, after = summaryExtra)
                        nextMap[cid] = summaryExtra
                        changed = true
                    }
                } else if (existing.isNotEmpty()) {
                    if (summary.status != CortexStepStatus.WAITING &&
                        summary.status != CortexStepStatus.BLOCKED
                    ) {
                        nextMap.remove(cid)
                        changed = true
                    } else {
                        val prunedExisting = existing.filter { ws ->
                            ws.isWaitingForUser &&
                                !CascadeStep.isResolvedOrSupersededMainWaitingStep(ws, mainSteps, unconfirmedIndices)
                        }
                        if (prunedExisting != existing) {
                            if (prunedExisting.isEmpty()) nextMap.remove(cid) else nextMap[cid] = prunedExisting
                            changed = true
                        }
                    }
                }
            }
            if (changed) prev.copy(pendingSubagentWaitingStepsByCascadeId = nextMap) else prev
        }
    }

    /** A step the phone writes itself, into a conversation no computer has. Returns how many steps there are now. */
    internal fun appendLocally(cascadeId: String, step: (index: Int) -> CascadeStep): Int {
        val steps = _state.value.stepsByCascadeId[cascadeId].orEmpty()
        val updated = steps + step((steps.maxOfOrNull { it.stepIndex } ?: -1) + 1)
        putSteps(cascadeId, updated)
        return updated.size
    }

    public fun resolveWaitingInteractionLocally(
        cascadeId: String,
        stepIndex: Int,
        approved: Boolean,
        waitingInteractionKey: String? = null,
    ) {
        val targetCascadeId = cascadeId.ifBlank { _state.value.activeCascadeId }
        val currentSubagentWaitings = _state.value.pendingSubagentWaitingStepsByCascadeId[targetCascadeId].orEmpty()
        val matchedSubagent = currentSubagentWaitings.firstOrNull { ws ->
            (!waitingInteractionKey.isNullOrBlank() && ws.waitingInteractionKey == waitingInteractionKey) ||
                (waitingInteractionKey.isNullOrBlank() && ws.stepIndex == stepIndex)
        }
        if (matchedSubagent != null) {
            val remaining = currentSubagentWaitings.filterNot { it.waitingInteractionKey == matchedSubagent.waitingInteractionKey }
            applySubagentWaitingSteps(targetCascadeId, remaining)
            if (matchedSubagent.isSubagentWaitingStep) {
                return
            }
        }
        val currentSteps = _state.value.stepsByCascadeId[targetCascadeId].orEmpty()
        if (currentSteps.isEmpty()) return
        val nextStatus = if (approved) CortexStepStatus.DONE else CortexStepStatus.CANCELLED
        val updated = currentSteps.map { step ->
            if (step.stepIndex == stepIndex) step.copy(status = nextStatus) else step
        }
        syncConfirmedServerStepsFromLocalMutation(targetCascadeId, updated)
        putSteps(targetCascadeId, updated)
    }

    @Throws(Throwable::class)
    public suspend fun fetchRevertPreview(
        client: AntigravityKmpRpcClient?,
        cascadeId: String,
        stepIndex: Int,
        isCloud: Boolean = false,
        instanceUuidOverride: String? = null,
    ): RevertPreviewResult {
        val targetCascadeId = cascadeId.ifBlank { _state.value.activeCascadeId }
        val cachedSteps = _state.value.stepsByCascadeId[targetCascadeId].orEmpty()
        if (client == null) {
            return RevertPreviewResult(
                files = deriveLocalRevertFilePreviews(cachedSteps, stepIndex),
                supportsConversationOnly = true,
                isDerivedLocally = true,
            )
        }
        return client.getRevertPreview(
            cascadeId = targetCascadeId,
            stepIndex = stepIndex,
            cachedSteps = cachedSteps,
            isCloud = isCloud,
            instanceUuidOverride = instanceUuidOverride,
        )
    }

    @Throws(Throwable::class)
    public suspend fun revertToStep(
        client: AntigravityKmpRpcClient?,
        cascadeId: String,
        stepIndex: Int,
        conversationOnly: Boolean = false,
        restoredDraftText: String? = null,
        isCloud: Boolean = false,
        instanceUuidOverride: String? = null,
    ): Boolean {
        val targetCascadeId = cascadeId.ifBlank { _state.value.activeCascadeId }
        invalidateFreshness(targetCascadeId)
        val previousPending = pendingOptimisticTurnsByCascadeId.value[targetCascadeId]
        val previousConfirmed = confirmedServerStepsByCascadeId.value[targetCascadeId]
        val previousMappings = confirmedMappingsByCascadeId.value[targetCascadeId]
        val previousRangeCache = stepRangeCacheByCascadeId.value[targetCascadeId]
        pendingOptimisticTurnsByCascadeId.update { it - targetCascadeId }
        if (previousMappings != null) {
            val kept = previousMappings.filterValues { it.serverStepIndex <= stepIndex }
            confirmedMappingsByCascadeId.update { prev ->
                if (kept.isEmpty()) prev - targetCascadeId else prev + (targetCascadeId to kept)
            }
        }
        val previousSteps = _state.value.stepsByCascadeId[targetCascadeId].orEmpty()
        val previousFeedback = _state.value.stepFeedbackByStepId
        val previousDraft = _state.value.draftInputText
        val truncated = previousSteps.filter { it.stepIndex <= stepIndex }
        if (previousConfirmed != null) {
            confirmedServerStepsByCascadeId.update { it + (targetCascadeId to previousConfirmed.filter { s -> s.stepIndex <= stepIndex }) }
        }
        if (previousRangeCache != null) {
            stepRangeCacheByCascadeId.update { it + (targetCascadeId to previousRangeCache.filterKeys { idx -> idx <= stepIndex }) }
        }
        bumpHistoryEpochVersion(targetCascadeId)
        val removedIds = previousSteps.filter { it.stepIndex > stepIndex }.map { it.id }.toSet()
        val targetDraftKey = canonicalDraftKey(targetCascadeId)
        var revertedHome = ComposerDraft.EMPTY
        var revertedDrafts: Map<String, ComposerDraft> = emptyMap()
        var shouldPersistRevertedDraft = false
        var appliedDraft: ComposerDraft? = null
        val previousDraftObject = _state.value.draft
        _state.update { prev ->
            val nextDraft = if (restoredDraftText != null) {
                val restoredClean = restoredDraftText.trim()
                if (restoredClean.isEmpty()) {
                    prev.draft
                } else {
                    prev.draft.restoring(message = restoredClean).first
                }
            } else {
                prev.draft
            }
            appliedDraft = nextDraft
            val updatedDrafts = if (restoredDraftText != null && targetDraftKey.isNotEmpty()) {
                updateConversationDraftObjectMap(prev.draftObjectsByCascadeId, targetDraftKey, nextDraft)
            } else {
                prev.draftObjectsByCascadeId
            }
            shouldPersistRevertedDraft = restoredDraftText != null && targetDraftKey.isNotEmpty() && updatedDrafts != prev.draftObjectsByCascadeId
            revertedHome = prev.homeDraft
            revertedDrafts = updatedDrafts
            prev.copy(
                stepFeedbackByStepId = if (removedIds.isNotEmpty()) prev.stepFeedbackByStepId - removedIds else prev.stepFeedbackByStepId,
                draft = nextDraft,
                draftObjectsByCascadeId = updatedDrafts,
                stepLoadErrorText = null,
            )
        }
        if (shouldPersistRevertedDraft && !isVerificationMode) {
            persistDraftsImmediately(homeDraft = revertedHome, conversationDrafts = revertedDrafts)
        }
        putSteps(targetCascadeId, truncated)
        var rolledBack = false
        performLiveCapabilityWrite(
            client = client,
            capability = HostCapability.REVERT_TO_STEP,
            failed = language().let { lang ->
                FailedWrite(lang.t("revert the conversation", "回退对话"), computerName(targetCascadeId), lang)
            },
            onUnsupported = { msg ->
                onCapabilityError(msg)
            },
            rollback = {
                rolledBack = true
                if (!previousPending.isNullOrEmpty()) {
                    pendingOptimisticTurnsByCascadeId.update { it + (targetCascadeId to previousPending) }
                }
                if (previousConfirmed != null) {
                    confirmedServerStepsByCascadeId.update { it + (targetCascadeId to previousConfirmed) }
                }
                if (previousMappings != null) {
                    confirmedMappingsByCascadeId.update { it + (targetCascadeId to previousMappings) }
                }
                if (previousRangeCache != null) {
                    stepRangeCacheByCascadeId.update { it + (targetCascadeId to previousRangeCache) }
                }
                var rollbackHome = ComposerDraft.EMPTY
                var rollbackDrafts: Map<String, ComposerDraft> = emptyMap()
                var shouldPersistRollback = false
                _state.update { prev ->
                    val shouldRestoreDraft = restoredDraftText != null && prev.draft == appliedDraft
                    val nextDraft = if (shouldRestoreDraft) previousDraftObject else prev.draft
                    val updatedDrafts = if (shouldRestoreDraft && targetDraftKey.isNotEmpty()) {
                        updateConversationDraftObjectMap(prev.draftObjectsByCascadeId, targetDraftKey, nextDraft)
                    } else {
                        prev.draftObjectsByCascadeId
                    }
                    shouldPersistRollback = shouldRestoreDraft && targetDraftKey.isNotEmpty() && updatedDrafts != prev.draftObjectsByCascadeId
                    rollbackHome = prev.homeDraft
                    rollbackDrafts = updatedDrafts
                    prev.copy(
                        stepFeedbackByStepId = previousFeedback,
                        draft = nextDraft,
                        draftObjectsByCascadeId = updatedDrafts,
                    )
                }
                if (shouldPersistRollback && !isVerificationMode) {
                    persistDraftsImmediately(homeDraft = rollbackHome, conversationDrafts = rollbackDrafts)
                }
                putSteps(targetCascadeId, previousSteps)
            },
        ) { rpc ->
            rpc.revertConversationToStep(
                cascadeId = targetCascadeId,
                stepIndex = stepIndex,
                conversationOnly = conversationOnly,
                isCloud = isCloud,
                instanceUuidOverride = instanceUuidOverride,
            )
        }
        return !rolledBack
    }

    public fun dismissForkWarning() {
        _state.update { it.copy(forkWarningText = null) }
    }

    /**
     * Forks [cascadeId] at [forkAtStepIndex] into a new conversation (`LanguageServerService/ForkConversation`
     * on Desktop/Relay or `JetskiRemoteAgentProxyService/ForkConversation` on Cloud Direct), matching
     * Antigravity Browser 2.38.0 (`Yhd`).
     *
     * Pre-seeds the forked conversation's steps up to `result.forkedAtStepIndex` locally so opening
     * the new conversation renders immediately without a blank flash while authoritative sync catches up.
     */
    @Throws(Throwable::class)
    public suspend fun forkConversation(
        client: AntigravityKmpRpcClient?,
        cascadeId: String,
        forkAtStepIndex: Int,
        target: ForkConversationTarget = ForkConversationTarget.CURRENT_WORKSPACE,
        sourceWorkspaceUris: List<String> = emptyList(),
        isCloud: Boolean = false,
        instanceUuidOverride: String? = null,
    ): ForkConversationResult? {
        val targetCascadeId = cascadeId.ifBlank { _state.value.activeCascadeId }.trim()
        if (targetCascadeId.isEmpty()) return null
        if (_state.value.isForkingConversation) return null

        _state.update {
            it.copy(
                isForkingConversation = true,
                forkProgressTarget = target,
                forkWarningText = null,
                stepLoadErrorText = null,
            )
        }
        return try {
            val result: ForkConversationResult? = if (isVerificationMode || client == null) {
                val effectiveIdx = forkAtStepIndex.coerceAtLeast(0)
                ForkConversationResult(
                    newCascadeId = "cas-fork-${currentTimeMillis()}",
                    newWorkspaceUri = sourceWorkspaceUris.firstOrNull().orEmpty(),
                    forkedAtStepIndex = effectiveIdx,
                )
            } else {
                performLiveCapabilityWrite(
                    client = client,
                    capability = HostCapability.FORK_CONVERSATION,
                    failed = language().let { lang ->
                        FailedWrite(lang.t("fork the conversation", "分叉对话"), computerName(targetCascadeId), lang)
                    },
                    onUnsupported = { msg ->
                        _state.update { it.copy(stepLoadErrorText = msg) }
                        onCapabilityError(msg)
                    },
                    rollback = {},
                ) { rpc ->
                    rpc.forkConversation(
                        sourceCascadeId = targetCascadeId,
                        forkAtStepIndex = forkAtStepIndex,
                        target = target,
                        sourceWorkspaceUris = sourceWorkspaceUris,
                        isCloud = isCloud,
                        instanceUuidOverride = instanceUuidOverride,
                    )
                }
            }
            if (result != null && result.newCascadeId.isNotBlank()) {
                val effectiveStepIndex = if (result.forkedAtStepIndex >= 0) result.forkedAtStepIndex else forkAtStepIndex
                val sourceSteps = _state.value.stepsByCascadeId[targetCascadeId].orEmpty()
                if (sourceSteps.isNotEmpty()) {
                    val seededSteps = sourceSteps
                        .asSequence()
                        .filter { effectiveStepIndex < 0 || it.stepIndex <= effectiveStepIndex }
                        .filter { !it.isQueuedInOutbox }
                        .map { step ->
                            step.copy(cascadeId = result.newCascadeId)
                        }
                        .toList()
                    if (seededSteps.isNotEmpty()) {
                        putSteps(result.newCascadeId, seededSteps)
                    }
                }
                if (result.warnings.isNotEmpty()) {
                    _state.update { it.copy(forkWarningText = result.warnings.joinToString("\n")) }
                }
            }
            result
        } finally {
            _state.update {
                it.copy(
                    isForkingConversation = false,
                    forkProgressTarget = null,
                )
            }
        }
    }

    /**
     * Toggles thumbs-up / thumbs-down feedback for an assistant step (`null -> kind`,
     * `kind -> null`, or `other -> kind`), matching Antigravity Browser's `useTurnFeedback`.
     *
     * When newly selected on a live non-Cloud Desktop host, dispatches best-effort
     * `LanguageServerService/RecordAnalyticsEvent` (`agent_response_feedback_submitted`).
     * Un-toggling clears the local rating without sending a redundant RPC.
     */
    @Throws(Throwable::class)
    public suspend fun submitStepFeedback(
        client: AntigravityKmpRpcClient?,
        cascadeId: String,
        stepIndex: Int,
        feedback: MessageFeedbackKind,
        modelName: String = "",
        executionId: String = "",
        isCloud: Boolean = false,
        instanceUuidOverride: String? = null,
    ): MessageFeedbackKind? {
        val targetCascadeId = cascadeId.ifBlank { _state.value.activeCascadeId }
        val stepId = "$targetCascadeId-$stepIndex"
        var resulting: MessageFeedbackKind? = null
        _state.update { prev ->
            val current = prev.stepFeedbackByStepId[stepId]
            if (current == feedback) {
                resulting = null
                prev.copy(stepFeedbackByStepId = prev.stepFeedbackByStepId - stepId)
            } else {
                resulting = feedback
                prev.copy(stepFeedbackByStepId = prev.stepFeedbackByStepId + (stepId to feedback))
            }
        }
        val activeRating = resulting ?: return null
        if (!isVerificationMode && !isCloud && client != null) {
            try {
                client.recordResponseFeedback(
                    cascadeId = targetCascadeId,
                    stepIndex = stepIndex,
                    feedback = activeRating,
                    modelName = modelName,
                    executionId = executionId,
                    instanceUuidOverride = instanceUuidOverride,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Non-fatal best-effort analytics telemetry (matches Antigravity Browser `fireEvent`).
                // Per-host 404/501 negative caching is handled automatically inside `callUnaryJson`.
            }
        }
        return activeRating
    }

    /**
     * Explicitly sets (or clears when [feedback] is `null`) assistant feedback for a step and,
     * when non-null on a live non-Cloud Desktop host, dispatches best-effort `RecordAnalyticsEvent`.
     * Used by bridged clients (such as iOS `AntigravitySessionStore`) that already applied the toggle.
     */
    @Throws(Throwable::class)
    public suspend fun setStepFeedback(
        client: AntigravityKmpRpcClient?,
        cascadeId: String,
        stepIndex: Int,
        feedback: MessageFeedbackKind?,
        modelName: String = "",
        executionId: String = "",
        isCloud: Boolean = false,
        instanceUuidOverride: String? = null,
    ) {
        val targetCascadeId = cascadeId.ifBlank { _state.value.activeCascadeId }
        val stepId = "$targetCascadeId-$stepIndex"
        _state.update { prev ->
            if (feedback == null) {
                prev.copy(stepFeedbackByStepId = prev.stepFeedbackByStepId - stepId)
            } else {
                prev.copy(stepFeedbackByStepId = prev.stepFeedbackByStepId + (stepId to feedback))
            }
        }
        if (feedback != null && !isVerificationMode && !isCloud && client != null) {
            try {
                client.recordResponseFeedback(
                    cascadeId = targetCascadeId,
                    stepIndex = stepIndex,
                    feedback = feedback,
                    modelName = modelName,
                    executionId = executionId,
                    instanceUuidOverride = instanceUuidOverride,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Non-fatal best-effort analytics telemetry.
            }
        }
    }

    public fun turnSummaries(cascadeId: String = _state.value.activeCascadeId): List<ConversationTurnSummary> {
        val steps = _state.value.stepsByCascadeId[cascadeId].orEmpty()
        if (steps.isEmpty()) return emptyList()
        val userIndices = steps.indices.filter { steps[it].type == CortexStepType.USER_INPUT }
        if (userIndices.isEmpty()) return emptyList()
        return userIndices.mapIndexed { turnIdx, startPos ->
            val endPos = if (turnIdx + 1 < userIndices.size) userIndices[turnIdx + 1] - 1 else steps.lastIndex
            val slice = steps.subList(startPos, endPos + 1)
            val changedFiles = slice
                .mapNotNull { it.codeAction?.takeIf { ca -> ca.hasResolvedFilePath }?.targetFileUri }
                .distinct()
                .size
            ConversationTurnSummary(
                turnIndex = turnIdx + 1,
                startStepIndex = steps[startPos].stepIndex,
                endStepIndex = steps[endPos].stepIndex,
                userPromptPreview = steps[startPos].userInput?.trim().orEmpty().ifEmpty { "Turn ${turnIdx + 1}" },
                changedFileCount = changedFiles,
            )
        }
    }

    internal fun healDisjointCachedSteps(steps: List<CascadeStep>): List<CascadeStep> {
        if (steps.size < 2) return steps
        val confirmed = MessageEchoReconciler.extractConfirmedServerSteps(steps)
        if (confirmed.size < 2 || CascadeStep.hasContiguousStepRange(confirmed)) {
            return steps
        }
        val tail = CascadeStep.contiguousTailSegment(confirmed)
        if (tail.size < 2 || tail.size >= confirmed.size) {
            return steps
        }
        val localExtras = steps.filter { it.isOptimisticLocal || it.isQueuedInOutbox }
        return if (localExtras.isEmpty()) tail else CascadeStep.canonicalizeSteps(tail + localExtras)
    }

    @Throws(Throwable::class)
    public suspend fun loadCachedSteps(cascadeId: String): List<CascadeStep> {
        val cached = healDisjointCachedSteps(projectionStorage.loadSteps(cascadeId))
        if (cached.isNotEmpty()) {
            OperationDiagnosticTrace.shared.recordCacheLookup(CacheLookupTier.L2_DISK)
            seedCachedSteps(cascadeId, cached)
        }
        return _state.value.stepsByCascadeId[cascadeId].orEmpty().ifEmpty { cached }
    }

    /**
     * Warms persisted trajectory steps from disk into memory for [cascadeIds] so entering cached
     * conversations renders immediately on Frame 0 without flashing a loading card.
     */
    @Throws(Throwable::class)
    public suspend fun warmCachedSteps(cascadeIds: List<String>): Map<String, List<CascadeStep>> {
        if (cascadeIds.isEmpty()) return emptyMap()
        val loaded = linkedMapOf<String, List<CascadeStep>>()
        for (cid in cascadeIds) {
            if (cid.isEmpty()) continue
            val existing = _state.value.stepsByCascadeId[cid].orEmpty()
            if (existing.isNotEmpty()) {
                loaded[cid] = existing
                continue
            }
            val diskSteps = healDisjointCachedSteps(projectionStorage.loadSteps(cid))
            if (diskSteps.isNotEmpty()) {
                seedCachedSteps(cid, diskSteps)
                loaded[cid] = _state.value.stepsByCascadeId[cid].orEmpty().ifEmpty { diskSteps }
            }
        }
        return loaded
    }

    public fun invalidateFreshness(cascadeId: String) {
        if (cascadeId.isEmpty()) return
        syncedMarkersByCascadeId.update { prev ->
            if (cascadeId in prev) prev - cascadeId else prev
        }
    }

    /**
     * Resolves stale cached `WAITING` / `BLOCKED` steps when an authoritative summary proves
     * Desktop has already moved past the approval (e.g. approved directly on Desktop while mobile
     * step sync was failing with 504).
     */
    public fun reconcileSupersededCachedWaitingSteps(summaries: List<CascadeSummary>) {
        if (summaries.isEmpty()) return
        _state.update { prev ->
            var nextStepsById = prev.stepsByCascadeId
            var nextSubagentWaitings = prev.pendingSubagentWaitingStepsByCascadeId
            var nextRevisions = prev.timelineRevisionByCascadeId
            var changed = false
            for (summary in summaries) {
                val cid = summary.cascadeId
                if (cid.isEmpty()) continue
                val cachedSteps = nextStepsById[cid]
                if (!cachedSteps.isNullOrEmpty()) {
                    val unconfirmed = prev.pendingOptimisticStepIndicesByCascadeId[cid].orEmpty()
                    var stepsMutated = false
                    val reconciled = cachedSteps.map { step ->
                        if (step.isWaitingForUser &&
                            step.stepIndex !in unconfirmed &&
                            CascadeChatState.isWaitingStepSupersededBySummary(step, summary)
                        ) {
                            stepsMutated = true
                            step.copy(status = CortexStepStatus.DONE)
                        } else {
                            step
                        }
                    }
                    if (stepsMutated) {
                        nextStepsById = nextStepsById + (cid to reconciled)
                        nextRevisions = nextRevisions + (cid to ((nextRevisions[cid] ?: 0L) + 1L))
                        changed = true
                    }
                }
                val subWaitings = nextSubagentWaitings[cid]
                if (!subWaitings.isNullOrEmpty()) {
                    val remainingSub = subWaitings.filterNot {
                        CascadeChatState.isWaitingStepSupersededBySummary(it, summary)
                    }
                    if (remainingSub.size != subWaitings.size) {
                        nextSubagentWaitings = if (remainingSub.isEmpty()) {
                            nextSubagentWaitings - cid
                        } else {
                            nextSubagentWaitings + (cid to remainingSub)
                        }
                        changed = true
                    }
                }
            }
            if (!changed) {
                prev
            } else {
                prev.copy(
                    stepsByCascadeId = nextStepsById,
                    pendingSubagentWaitingStepsByCascadeId = nextSubagentWaitings,
                    timelineRevisionByCascadeId = nextRevisions,
                )
            }
        }
    }

    /**
     * Marks all in-session and disk-cached trajectory entries stale for Stale-While-Revalidate (SWR)
     * without discarding cached messages. Called on app foreground resume and cold disk hydration so
     * the next entry into any cached conversation paints in 0ms while running a lightweight incremental
     * delta / tail check against the live server.
     */
    public fun markAllFreshnessStaleForRevalidation() {
        cacheRevalidationWatermarkEpochMs.value = currentTimeMillis().coerceAtLeast(1L)
        syncedMarkersByCascadeId.update { prev ->
            if (prev.isEmpty()) {
                prev
            } else {
                prev.mapValues { (_, marker) -> marker.copy(validatedAtEpochMs = 0L) }
            }
        }
    }

    private suspend fun executeCoalescedStepFetch(
        cascadeId: String,
        hostKey: String = "default-host",
        targetKnownStepCount: Int = 0,
        preferTailOnly: Boolean = true,
        allowFullHistory: Boolean = false,
        isBackgroundPreload: Boolean = false,
        forceNewRequest: Boolean = false,
        deadlineBudget: OperationDeadlineBudget? = null,
        onPartialSteps: (suspend (List<CascadeStep>) -> Unit)? = null,
        onStage: ((stage: String, source: String?, sharedTaskId: Long?) -> Unit)? = null,
        fetcher: suspend (forceFreshRead: Boolean, baselineOverride: List<CascadeStep>?, emitPartial: suspend (List<CascadeStep>) -> Unit) -> List<CascadeStep>,
    ): List<CascadeStep> {
        var mustForceFreshRead = forceNewRequest
        var baselineOverride: List<CascadeStep>? = null

        if (!forceNewRequest) {
            val (existing, connGen, dataVer) = fetchMutex.withLock {
                Triple(
                    inFlightStepFetches[cascadeId],
                    currentConnectionGeneration,
                    dataVersionByCascadeId[cascadeId] ?: 0L,
                )
            }
            if (existing != null) {
                val isCompatible = !existing.takenOverByForeground &&
                    existing.hostKey == hostKey &&
                    existing.connectionGeneration == connGen &&
                    existing.dataVersion == dataVer &&
                    existing.allowFullHistory == allowFullHistory

                if (!isBackgroundPreload && existing.isBackgroundPreload) {
                    if (!isCompatible) {
                        existing.takenOverByForeground = true
                        OperationDiagnosticTrace.shared.recordPreloadTakeover()
                        onStage?.invoke("preloadTakeover", null, existing.taskId)
                        mustForceFreshRead = true
                    } else {
                        if (onPartialSteps != null) {
                            fetchMutex.withLock { existing.partialListeners.add(onPartialSteps) }
                        }
                        onStage?.invoke("preloadWait", null, existing.taskId)
                        val waitCapMs = minOf(
                            preloadTakeoverWaitCapMs.coerceAtLeast(1L),
                            deadlineBudget?.remainingMs()?.coerceAtLeast(1L) ?: preloadTakeoverWaitCapMs.coerceAtLeast(1L),
                        )
                        val awaitedResult: Result<List<CascadeStep>>? = try {
                            withTimeoutOrNull(waitCapMs) {
                                try {
                                    Result.success(existing.deferred.await())
                                } catch (e: CancellationException) {
                                    if (!currentCoroutineContext().isActive) throw e
                                    Result.failure(e)
                                } catch (e: Throwable) {
                                    Result.failure(e)
                                }
                            }
                        } finally {
                            if (onPartialSteps != null) {
                                withContext(NonCancellable) {
                                    fetchMutex.withLock { existing.partialListeners.remove(onPartialSteps) }
                                }
                            }
                        }
                        when {
                            awaitedResult == null -> {
                                // Preload stalled beyond bounded wait cap: detach without waiting for child,
                                // mark taken over so background loop won't retry/overwrite, and launch fresh foreground fetch.
                                existing.takenOverByForeground = true
                                OperationDiagnosticTrace.shared.recordPreloadTakeover()
                                onStage?.invoke("preloadTimeout", null, existing.taskId)
                                onStage?.invoke("preloadTakeover", null, existing.taskId)
                                mustForceFreshRead = true
                            }
                            awaitedResult.isFailure -> {
                                existing.takenOverByForeground = true
                                onStage?.invoke("preloadEmpty", null, existing.taskId)
                                mustForceFreshRead = true
                            }
                            else -> {
                                val preloaded = awaitedResult.getOrDefault(emptyList())
                                if (preloaded.isNotEmpty()) {
                                    onStage?.invoke("preloadHit", "preload", existing.taskId)
                                    onPartialSteps?.invoke(preloaded)
                                    val coveredExtent = CascadeStep.coveredStepExtent(preloaded)
                                    val needsGapFill = targetKnownStepCount > 0 && coveredExtent < targetKnownStepCount
                                    if (!needsGapFill) {
                                        return preloaded
                                    }
                                    // Reuse covered steps immediately and fetch only the missing tail/delta gap.
                                    baselineOverride = preloaded
                                    mustForceFreshRead = true
                                } else {
                                    onStage?.invoke("preloadEmpty", null, existing.taskId)
                                    mustForceFreshRead = true
                                }
                            }
                        }
                    }
                } else if (isCompatible) {
                    if (onPartialSteps != null) {
                        fetchMutex.withLock { existing.partialListeners.add(onPartialSteps) }
                    }
                    return try {
                        val rem = deadlineBudget?.remainingMs()
                        if (rem != null) {
                            withTimeoutOrNull(rem.coerceAtLeast(1L)) {
                                existing.deferred.await()
                            } ?: throw AntigravityRpcError.HttpError(
                                504,
                                "Client timeout: shared step fetch exceeded deadline budget",
                            )
                        } else {
                            existing.deferred.await()
                        }
                    } catch (e: CancellationException) {
                        if (!currentCoroutineContext().isActive) throw e
                        executeCoalescedStepFetch(
                            cascadeId = cascadeId,
                            hostKey = hostKey,
                            targetKnownStepCount = targetKnownStepCount,
                            preferTailOnly = preferTailOnly,
                            allowFullHistory = allowFullHistory,
                            isBackgroundPreload = isBackgroundPreload,
                            forceNewRequest = true,
                            deadlineBudget = deadlineBudget,
                            onPartialSteps = onPartialSteps,
                            onStage = onStage,
                            fetcher = fetcher,
                        )
                    } finally {
                        if (onPartialSteps != null) {
                            withContext(NonCancellable) {
                                fetchMutex.withLock { existing.partialListeners.remove(onPartialSteps) }
                            }
                        }
                    }
                }
            }
        }

        // Only the coroutine that creates an entry runs its fetcher and completes its deferred, so ownership
        // follows creation. Checking "is it still the map's entry" in a second lock let a forced fetch replace
        // the slot in between; the creator then awaited its own deferred, which nobody completes, and hung
        // (UncompletedCoroutinesError in CoreDomainStoreTest after #575).
        var createdEntry = false
        val ownedEntry: InFlightStepFetchEntry = fetchMutex.withLock {
            val connGen = currentConnectionGeneration
            val dataVer = dataVersionByCascadeId[cascadeId] ?: 0L
            if (!mustForceFreshRead) {
                val raced = inFlightStepFetches[cascadeId]
                if (raced != null &&
                    !raced.takenOverByForeground &&
                    raced.isBackgroundPreload == isBackgroundPreload &&
                    raced.hostKey == hostKey &&
                    raced.connectionGeneration == connGen &&
                    raced.dataVersion == dataVer &&
                    raced.allowFullHistory == allowFullHistory
                ) {
                    if (onPartialSteps != null) {
                        raced.partialListeners.add(onPartialSteps)
                    }
                    return@withLock raced
                }
            }
            val entry = InFlightStepFetchEntry(
                taskId = nextInFlightTaskSeq++,
                cascadeId = cascadeId,
                hostKey = hostKey,
                connectionGeneration = connGen,
                dataVersion = dataVer,
                targetKnownStepCount = targetKnownStepCount,
                preferTailOnly = preferTailOnly,
                allowFullHistory = allowFullHistory,
                isBackgroundPreload = isBackgroundPreload,
                startedAtMs = OperationDeadlineBudget.defaultMonotonicClockMs(),
            )
            if (onPartialSteps != null) {
                entry.partialListeners.add(onPartialSteps)
            }
            inFlightStepFetches[cascadeId] = entry
            createdEntry = true
            entry
        }

        val isOwner = createdEntry
        if (!isOwner) {
            return try {
                ownedEntry.deferred.await()
            } catch (e: CancellationException) {
                if (!currentCoroutineContext().isActive) throw e
                executeCoalescedStepFetch(
                    cascadeId = cascadeId,
                    hostKey = hostKey,
                    targetKnownStepCount = targetKnownStepCount,
                    preferTailOnly = preferTailOnly,
                    allowFullHistory = allowFullHistory,
                    isBackgroundPreload = isBackgroundPreload,
                    forceNewRequest = true,
                    deadlineBudget = deadlineBudget,
                    onPartialSteps = onPartialSteps,
                    onStage = onStage,
                    fetcher = fetcher,
                )
            } finally {
                if (onPartialSteps != null) {
                    withContext(NonCancellable) {
                        fetchMutex.withLock { ownedEntry.partialListeners.remove(onPartialSteps) }
                    }
                }
            }
        }

        val emitPartial: suspend (List<CascadeStep>) -> Unit = { partial ->
            val listeners = fetchMutex.withLock { ownedEntry.partialListeners.toList() }
            for (listener in listeners) {
                listener(partial)
            }
        }

        return try {
            val result = fetcher(mustForceFreshRead, baselineOverride, emitPartial)
            ownedEntry.deferred.complete(result)
            if (isBackgroundPreload && ownedEntry.takenOverByForeground) {
                // Foreground already took over this conversation; suppress stale background persistence.
                OperationDiagnosticTrace.shared.recordStaleResponseDropped()
                emptyList()
            } else {
                result
            }
        } catch (e: Throwable) {
            ownedEntry.deferred.completeExceptionally(e)
            throw e
        } finally {
            withContext(NonCancellable) {
                fetchMutex.withLock {
                    if (inFlightStepFetches[cascadeId] === ownedEntry) {
                        inFlightStepFetches.remove(cascadeId)
                    }
                }
            }
        }
    }

    private fun hasActiveOrPendingSteps(steps: List<CascadeStep>): Boolean =
        CascadeStep.hasActiveTrailingStep(steps) ||
            steps.any {
                it.status == CortexStepStatus.WAITING ||
                    it.status == CortexStepStatus.BLOCKED ||
                    it.isQueuedInOutbox
            }

    /**
     * Preloads and caches trajectory steps for [cascadeId] in the background WITHOUT mutating
     * `activeCascadeId`, `isLoadingSteps`, or `stepLoadErrorText`.
     *
     * Checks in-memory and disk caches first; skips network RPCs when cached steps already satisfy
     * [knownStepCount] and [requireRemoteRefresh] is `false`.
     */
    @Throws(Throwable::class)
    public suspend fun preloadSteps(
        client: AntigravityKmpRpcClient,
        cascadeId: String,
        knownStepCount: Int = 0,
        isCloud: Boolean = false,
        instanceUuidOverride: String? = null,
        requireRemoteRefresh: Boolean = false,
    ): List<CascadeStep> {
        if (cascadeId.isEmpty()) return emptyList()
        val inMemory = _state.value.stepsByCascadeId[cascadeId].orEmpty()
        val inMemoryExtent = CascadeStep.coveredStepExtent(inMemory)
        if (inMemory.isNotEmpty() && !requireRemoteRefresh && (knownStepCount <= 0 || inMemoryExtent >= knownStepCount)) {
            return inMemory
        }
        val diskSteps = if (inMemory.isEmpty()) projectionStorage.loadSteps(cascadeId) else emptyList()
        if (diskSteps.isNotEmpty()) {
            recordPreloadInsert(cascadeId)
            putSteps(cascadeId, diskSteps)
            val diskExtent = CascadeStep.coveredStepExtent(diskSteps)
            if (!requireRemoteRefresh && (knownStepCount <= 0 || diskExtent >= knownStepCount)) {
                return diskSteps
            }
        }
        val baselineSteps = inMemory.ifEmpty { diskSteps }
        val effectiveKnownStepCount = maxOf(knownStepCount, CascadeStep.coveredStepExtent(baselineSteps))
        val hostKey = instanceUuidOverride?.takeIf { it.isNotBlank() } ?: client.host.instanceId
        val preloadKnowledge = when {
            effectiveKnownStepCount > 0 || baselineSteps.isNotEmpty() -> StepCountKnowledge.KNOWN_POSITIVE
            else -> StepCountKnowledge.UNKNOWN
        }
        val remoteSteps = executeCoalescedStepFetch(
            cascadeId = cascadeId,
            hostKey = hostKey,
            targetKnownStepCount = effectiveKnownStepCount,
            preferTailOnly = true,
            allowFullHistory = false,
            isBackgroundPreload = true,
            forceNewRequest = false,
        ) { _, _, emitPartial ->
            client.fetchAllTrajectorySteps(
                cascadeId = cascadeId,
                knownStepCount = effectiveKnownStepCount,
                isCloud = isCloud,
                instanceUuidOverride = instanceUuidOverride,
                existingSteps = if (requireRemoteRefresh) emptyList() else baselineSteps,
                isBackgroundPreload = true,
                preferTailOnly = true,
                stepCountKnowledge = preloadKnowledge,
                requestPriority = SchedulerPriority.P3_RUNNING_PRELOAD,
                onPartialSteps = { partial -> emitPartial(partial) },
            )
        }
        if (remoteSteps.isNotEmpty()) {
            val prefixMerged = mergeIncomingWithCachedPrefix(
                existing = baselineSteps,
                incoming = remoteSteps,
                preserveUnmatchedRecentSteers = !hasPendingOptimisticUserTurn(cascadeId),
            )
            val merged = mergeRemoteStepsPreservingOptimisticTurn(cascadeId, prefixMerged)
            if (merged != baselineSteps) {
                recordPreloadInsert(cascadeId)
                putSteps(cascadeId, merged)
                val persisted = _state.value.stepsByCascadeId[cascadeId].orEmpty().ifEmpty { merged }
                saveStepsToDisk(cascadeId, persisted)
            }
            return _state.value.stepsByCascadeId[cascadeId].orEmpty().ifEmpty { merged }
        }
        return baselineSteps
    }

    public fun clearStepLoadError() {
        _state.update { it.copy(stepLoadErrorText = null) }
    }

    public fun setStepLoadError(message: String?) {
        _state.update { it.copy(stepLoadErrorText = message?.takeIf { s -> s.isNotBlank() }) }
    }

    /**
     * Sets or clears the error text for a read of [cascadeId]. The text belongs to the chat on screen,
     * so a background read of another chat leaves it alone.
     */
    internal fun setStepLoadErrorFor(cascadeId: String, message: String?) {
        _state.update { if (it.activeCascadeId == cascadeId) it.copy(stepLoadErrorText = message) else it }
    }

    public fun setLoadingSteps(cascadeId: String, isLoading: Boolean) {
        _state.update { prev ->
            if (prev.activeCascadeId != cascadeId) {
                prev
            } else {
                val existingSteps = prev.stepsByCascadeId[cascadeId].orEmpty()
                val hasActiveSend = hasPendingOptimisticUserTurn(cascadeId) || hasInFlightSend(cascadeId)
                val needsVisibleLoading = existingSteps.isEmpty() ||
                    (CascadeStep.hasUnansweredLatestUserTurn(existingSteps) && !hasActiveSend)
                val isDraft = isOptimisticLocalDraftId(cascadeId)
                prev.copy(
                    isLoadingSteps = if (isLoading && !isDraft) needsVisibleLoading else false,
                    stepLoadErrorText = if (isLoading || isDraft) null else prev.stepLoadErrorText,
                )
            }
        }
    }

    public fun hasCachedSteps(cascadeId: String): Boolean =
        !_state.value.stepsByCascadeId[cascadeId].isNullOrEmpty()

    public fun hasPendingOptimisticUserTurn(cascadeId: String): Boolean =
        !pendingOptimisticTurnsByCascadeId.value[cascadeId].isNullOrEmpty()

    /**
     * Like [hasPendingOptimisticUserTurn], but a message whose send did not succeed does not count. Nothing is going to
     * happen to it until the user acts, so it is no reason to keep reading from the host.
     */
    internal fun isAwaitingUserTurn(cascadeId: String): Boolean =
        pendingOptimisticTurnsByCascadeId.value[cascadeId].orEmpty().any { !it.isUndelivered }

    /**
     * Ends the wait for a message that was not delivered. Left as "sending", its bubble would give way to the next steps
     * of the host, and the conversation would keep loading.
     */
    private fun markUndelivered(cascadeId: String, clientMessageId: String?, state: SendDeliveryState) {
        pendingOptimisticTurnsByCascadeId.update { prev ->
            val turns = prev[cascadeId] ?: return@update prev
            prev + (cascadeId to turns.map { if (it.clientMessageId == clientMessageId) it.copy(deliveryState = state) else it })
        }
    }

    /**
     * Returns only server-confirmed steps for [cascadeId], strictly excluding locally synthesized
     * unconfirmed optimistic `USER_INPUT` turns and outbox-queued placeholders so streaming
     * `StreamAgentStateUpdates` and incremental delta catch-up never poison `stepsByIndex`
     * with phantom optimistic bubbles across sparse `PROD_UI` indices.
     */
    public fun confirmedServerSteps(cascadeId: String): List<CascadeStep> {
        if (cascadeId.isEmpty()) return emptyList()
        confirmedServerStepsByCascadeId.value[cascadeId]?.let {
            return MessageEchoReconciler.extractConfirmedServerSteps(it)
        }
        val current = _state.value.stepsByCascadeId[cascadeId].orEmpty()
        if (current.isEmpty()) return emptyList()
        val serverOnly = MessageEchoReconciler.extractConfirmedServerSteps(current)
        val pending = pendingOptimisticTurnsByCascadeId.value[cascadeId].orEmpty()
        if (pending.isEmpty()) {
            return serverOnly
        }
        val pendingClientIds = pending.map { it.clientMessageId }.toSet()
        return serverOnly.filterNot { step ->
            step.clientMessageId != null && step.clientMessageId in pendingClientIds
        }
    }

    internal fun mergeServerPrefix(
        existingConfirmed: List<CascadeStep>,
        incoming: List<CascadeStep>,
        totalLengthHint: Int? = null,
        writeSemantics: StepWriteSemantics? = null,
        approvedInterval: StepInterval? = null,
        source: StepMergeSource = StepMergeSource.TAIL_PAGE,
        isSnapshotComplete: Boolean = true,
    ): List<CascadeStep> {
        val effectiveSemantics = writeSemantics ?: if (source == StepMergeSource.HISTORY_PAGE) {
            StepWriteSemantics.EARLIER_PAGE
        } else {
            null
        }
        if (effectiveSemantics != null) {
            val res = CascadeStep.mergeStepSlicesWithSemantics(
                existing = existingConfirmed,
                incoming = incoming,
                writeSemantics = effectiveSemantics,
                approvedInterval = approvedInterval,
                totalLengthHint = if (effectiveSemantics == StepWriteSemantics.ROLLBACK) totalLengthHint else null,
            )
            return if (effectiveSemantics == StepWriteSemantics.EARLIER_PAGE) {
                CascadeStep.contiguousTailSegment(res.steps)
            } else {
                res.steps
            }
        }
        val canonicalExisting = CascadeStep.canonicalizeSteps(existingConfirmed)
        val canonicalIncoming = CascadeStep.canonicalizeSteps(incoming)
        if (canonicalIncoming.isEmpty()) return canonicalExisting
        if (canonicalExisting.isEmpty()) return canonicalIncoming
        val firstIncomingIdx = canonicalIncoming.first().stepIndex
        val lastIncomingIdx = canonicalIncoming.last().stepIndex
        val firstExistingIdx = canonicalExisting.first().stepIndex
        val lastExistingIdx = canonicalExisting.last().stepIndex
        // Large stale-cache gap: disjoint newer tail slice adopts clean tail without middle hole.
        if (firstIncomingIdx > lastExistingIdx + 1 && (
                isSnapshotComplete ||
                    source == StepMergeSource.TAIL_PAGE ||
                    source == StepMergeSource.RECONNECT_CATCHUP ||
                    CascadeStep.hasContiguousStepRange(canonicalIncoming)
                )
        ) {
            return canonicalIncoming
        }
        // Disjoint older slice: NEVER wipe the newer existing tail!
        if (lastIncomingIdx + 1 < firstExistingIdx) {
            return canonicalExisting
        }
        // Server-authoritative tail rollback: incoming starts within/after existing tail AND
        // authoritative totalLengthHint matches the exact shrunken end of the regenerated tail.
        val isAuthoritativeTailRollback = firstIncomingIdx >= firstExistingIdx &&
            totalLengthHint != null &&
            totalLengthHint >= 0 &&
            totalLengthHint == lastIncomingIdx + 1 &&
            totalLengthHint < lastExistingIdx + 1
        if (isAuthoritativeTailRollback) {
            return CascadeStep.mergeStepSlicesWithSemantics(
                existing = canonicalExisting,
                incoming = canonicalIncoming,
                writeSemantics = StepWriteSemantics.ROLLBACK,
                totalLengthHint = totalLengthHint,
            ).steps
        }
        // Touching or overlapping slice (tail refresh, mid-slice delta, or adjacent earlier page):
        // Never silently truncate trailing confirmed steps based on totalLengthHint.
        val allowOverwrite = lastIncomingIdx >= lastExistingIdx
        val byIndex = LinkedHashMap<Int, CascadeStep>(canonicalExisting.size + canonicalIncoming.size)
        for (step in canonicalExisting) {
            byIndex[step.stepIndex] = step
        }
        for (step in canonicalIncoming) {
            val prev = byIndex[step.stepIndex]
            byIndex[step.stepIndex] = if (prev == null) {
                step
            } else {
                CascadeStep.selectRicherStep(
                    existing = prev,
                    incoming = step,
                    allowOverwriteSameOrLowerRichness = allowOverwrite,
                )
            }
        }
        return CascadeStep.canonicalizeSteps(byIndex.values.sortedBy { it.stepIndex })
    }

    private fun hasConfirmedMatchingUserInput(
        cascadeId: String,
        baselineMaxStepIndex: Int,
        normalizedPrompt: String,
        clientMessageId: String? = null,
    ): Boolean {
        if (isClientMessageConfirmed(clientMessageId, cascadeId)) return true
        val confirmed = confirmedServerSteps(cascadeId)
        val cleanId = clientMessageId?.trim()?.takeIf { it.isNotEmpty() }
        if (cleanId != null && confirmed.any { it.clientMessageId == cleanId }) return true
        return withoutOtherMessages(cascadeId, cleanId, confirmed).any { step ->
            step.stepIndex > baselineMaxStepIndex &&
                step.type == CortexStepType.USER_INPUT &&
                optimisticPromptMatchesRemote(step.userInput, normalizedPrompt)
        }
    }

    /**
     * Seeds in-memory trajectory steps (e.g. from iOS Swift `LocalProjectionStore` on cold start)
     * using `StepMergeSource.DISK_CACHE` so stale disk data never overwrites fresher live server data.
     */
    public fun seedCachedSteps(cascadeId: String, steps: List<CascadeStep>) {
        if (cascadeId.isEmpty() || steps.isEmpty()) return
        val incomingQueuedOutbox = steps.filter { it.isQueuedInOutbox }
        val incomingServerOnly = MessageEchoReconciler.extractConfirmedServerSteps(steps)
        if (incomingServerOnly.isEmpty() && incomingQueuedOutbox.isEmpty()) return
        val confirmedBase = confirmedServerSteps(cascadeId)
        val (mergedConfirmed, _) = MessageEchoReconciler.mergeServerSteps(
            existingConfirmed = confirmedBase,
            incomingSteps = incomingServerOnly,
            source = StepMergeSource.DISK_CACHE,
            isSnapshotComplete = false,
        )
        if (mergedConfirmed.isNotEmpty()) {
            confirmedServerStepsByCascadeId.update { it + (cascadeId to mergedConfirmed) }
            recordConfirmedStepsInRangeCache(cascadeId, mergedConfirmed)
        }
        val reconciled = mergeRemoteStepsPreservingOptimisticTurn(
            cascadeId = cascadeId,
            remoteSteps = mergedConfirmed,
            source = StepMergeSource.DISK_CACHE,
        )
        val merged = appendUnrepresentedQueuedOutbox(reconciled, incomingQueuedOutbox)
        putSteps(cascadeId, merged)
    }

    private fun appendUnrepresentedQueuedOutbox(
        reconciled: List<CascadeStep>,
        incomingQueuedOutbox: List<CascadeStep>,
    ): List<CascadeStep> {
        if (incomingQueuedOutbox.isEmpty()) return reconciled
        val existingClientIds = reconciled.mapNotNull { it.clientMessageId }.toSet()
        val existingIndices = reconciled.map { it.stepIndex }.toSet()
        val extras = incomingQueuedOutbox.filter { q ->
            (q.clientMessageId == null || q.clientMessageId !in existingClientIds) &&
                q.stepIndex !in existingIndices
        }
        return if (extras.isEmpty()) reconciled else CascadeStep.canonicalizeSteps(reconciled + extras)
    }

    /**
     * Applies progressive or live-streamed steps immediately to UI state without blocking on disk I/O.
     * Preserves any earlier cached prefix when [steps] is a tail-first partial slice (`first().stepIndex > 0`).
     */
    private fun normalizedFailedPrompt(failed: FailedSendRequest): String {
        val pastedTexts = failed.attachments.mapNotNull { it.decodedPromptTextItem() }
        val assembled = LongText.assemblePrompt(typedText = failed.message, pastedTexts = pastedTexts)
        val fullPrompt = if (assembled.hasPastedTexts) assembled.fullPromptText else failed.message
        return normalizeOptimisticPrompt(fullPrompt)
    }

    internal fun isFailedSendResolvedByServerSteps(
        failed: FailedSendRequest,
        confirmedServerSteps: List<CascadeStep>,
    ): Boolean {
        if (confirmedServerSteps.isEmpty()) return false
        val normalizedFailed = normalizedFailedPrompt(failed)
        val minMatchIndex = failed.earliestStepIndex
        val hasValidOriginProof = minMatchIndex > 0 ||
            failed.baselineMaxStepIndex != null ||
            confirmedServerSteps.any { it.type != CortexStepType.USER_INPUT }
        if (!hasValidOriginProof) return false
        if (normalizedFailed.isNotEmpty()) {
            return confirmedServerSteps.any { step ->
                step.type == CortexStepType.USER_INPUT &&
                    step.stepIndex >= minMatchIndex &&
                    optimisticPromptMatchesRemote(step.userInput, normalizedFailed)
            }
        }
        if (failed.attachments.isNotEmpty()) {
            return confirmedServerSteps.any { step ->
                step.type == CortexStepType.USER_INPUT &&
                    step.stepIndex >= minMatchIndex &&
                    step.attachedMedia.isNotEmpty()
            }
        }
        return false
    }

    /** Only these [steps] prove anything: progress on the host may have nothing to do with the [failed] message. */
    private fun isFailedMessageOnHost(cascadeId: String, failed: FailedSendRequest, steps: List<CascadeStep>): Boolean =
        isClientMessageConfirmed(failed.clientMessageId, cascadeId) ||
            isFailedSendResolvedByServerSteps(failed, withoutOtherMessages(cascadeId, failed.clientMessageId, steps))

    /** Leaves out the steps that are known to be other messages, which may have the same text. */
    private fun withoutOtherMessages(
        cascadeId: String,
        clientMessageId: String?,
        steps: List<CascadeStep>,
    ): List<CascadeStep> {
        val ownId = clientMessageId?.trim().orEmpty()
        if (ownId.isEmpty()) return steps
        val others = confirmedMappingsByCascadeId.value[cascadeId].orEmpty()
            .filterKeys { it != ownId }.values.mapTo(HashSet()) { it.serverStepIndex }
        return steps.filter {
            it.stepIndex !in others && (it.clientMessageId.isNullOrBlank() || it.clientMessageId == ownId)
        }
    }

    /**
     * Runs [merge] and tells whether the host turns out to have the [failed] message. Its bubble is then dropped,
     * because the message from the host takes its place.
     */
    private fun mergeAndSettleFailedSend(
        cascadeId: String,
        failed: FailedSendRequest?,
        evidence: () -> List<CascadeStep>,
        merge: () -> List<CascadeStep>,
    ): Pair<List<CascadeStep>, Boolean> {
        val merged = merge()
        if (failed == null || !isFailedMessageOnHost(cascadeId, failed, evidence())) return merged to false
        val pendingBefore = pendingOptimisticTurnsByCascadeId.value[cascadeId].orEmpty()
        prunePendingOptimisticTurnForFailed(cascadeId, failed)
        val hadBubble = pendingOptimisticTurnsByCascadeId.value[cascadeId].orEmpty().size != pendingBefore.size
        return (if (hadBubble) merge() else merged) to true
    }

    /** Another message may have the same text, or the same position, so these only decide when there is no id. */
    private fun prunePendingOptimisticTurnForFailed(cascadeId: String, failed: FailedSendRequest) {
        val failedId = failed.clientMessageId?.trim().orEmpty()
        val normalizedPrompt = normalizeOptimisticPrompt(failed.message)
        pendingOptimisticTurnsByCascadeId.update { prev ->
            val turns = prev[cascadeId].orEmpty()
            val match = if (failedId.isNotEmpty()) {
                turns.lastOrNull { it.clientMessageId == failedId }
            } else {
                turns.lastOrNull { it.isUndelivered && it.step.stepIndex == failed.stepIndex }
                    ?: turns.lastOrNull { it.isUndelivered && it.normalizedPrompt == normalizedPrompt }
            }
            val kept = turns.filterNot { it === match }
            if (kept.isEmpty()) prev - cascadeId else prev + (cascadeId to kept)
        }
    }

    internal suspend fun flushResolvedFailedSendDiskCleanup(cascadeId: String) {
        if (cascadeId.isBlank()) return
        if (cascadeId !in failedSendsPendingDiskCleanup.value) return
        if (_state.value.lastFailedSendByCascadeId[cascadeId] == null) {
            projectionStorage.removeFailedSend(cascadeId)
        }
        failedSendsPendingDiskCleanup.update { it - cascadeId }
    }

    public fun applyLiveSteps(
        cascadeId: String,
        steps: List<CascadeStep>,
        keepLoadingWhileBackfillingOlder: Boolean = false,
        totalLengthHint: Int? = null,
        isSnapshotComplete: Boolean = false,
        writeSemantics: StepWriteSemantics? = null,
        approvedInterval: StepInterval? = null,
        expectedHistoryGeneration: Long? = null,
        readSource: ChatStepReadSource? = null,
        source: StepMergeSource = if (isSnapshotComplete) StepMergeSource.FULL_SNAPSHOT else StepMergeSource.STREAM_DELTA,
    ) {
        if (cascadeId.isEmpty()) return
        if (steps.isEmpty() && writeSemantics != StepWriteSemantics.ROLLBACK) return
        val canonicalIncoming = CascadeStep.canonicalizeSteps(steps)
        val confirmedBase = confirmedServerSteps(cascadeId)
        val confirmedExtentBefore = CascadeStep.coveredStepExtent(confirmedBase)
        val isAuthoritativeTailShrink = source != StepMergeSource.HISTORY_PAGE &&
            source != StepMergeSource.DISK_CACHE &&
            confirmedBase.isNotEmpty() && canonicalIncoming.isNotEmpty() &&
            canonicalIncoming.first().stepIndex >= confirmedBase.first().stepIndex &&
            totalLengthHint != null &&
            totalLengthHint >= 0 &&
            totalLengthHint == canonicalIncoming.last().stepIndex + 1 &&
            totalLengthHint < confirmedExtentBefore
        val inferredSemantics = writeSemantics ?: when {
            source == StepMergeSource.HISTORY_PAGE -> StepWriteSemantics.EARLIER_PAGE
            confirmedBase.isNotEmpty() && canonicalIncoming.isNotEmpty() &&
                canonicalIncoming.last().stepIndex < confirmedBase.last().stepIndex &&
                canonicalIncoming.first().stepIndex < confirmedBase.first().stepIndex ->
                StepWriteSemantics.EARLIER_PAGE
            isAuthoritativeTailShrink -> StepWriteSemantics.ROLLBACK
            (isSnapshotComplete || CascadeStep.hasContiguousStepRange(canonicalIncoming)) &&
                confirmedBase.isNotEmpty() && canonicalIncoming.isNotEmpty() &&
                canonicalIncoming.first().stepIndex > confirmedBase.last().stepIndex + 1 ->
                StepWriteSemantics.AUTHORITATIVE_SNAPSHOT
            isSnapshotComplete -> StepWriteSemantics.TAIL_REFRESH
            else -> StepWriteSemantics.LIVE_DELTA
        }
        if (inferredSemantics == StepWriteSemantics.ROLLBACK && writeSemantics == null) {
            bumpHistoryEpochVersion(cascadeId)
        }
        val effectiveApprovedInterval = approvedInterval ?: if (
            inferredSemantics == StepWriteSemantics.EARLIER_PAGE && canonicalIncoming.isNotEmpty()
        ) {
            StepInterval(canonicalIncoming.first().stepIndex, canonicalIncoming.last().stepIndex + 1)
        } else {
            null
        }
        commitStepUpdate(
            cascadeId = cascadeId,
            incomingSteps = steps,
            writeSemantics = inferredSemantics,
            approvedInterval = effectiveApprovedInterval,
            totalLengthHint = totalLengthHint,
            expectedHistoryGeneration = expectedHistoryGeneration,
            readSource = readSource,
            keepLoadingWhileBackfillingOlder = keepLoadingWhileBackfillingOlder,
            mergeSource = source,
        )
    }

    /**
     * Authoritative rollback/truncation commit (e.g. revert/regeneration from a newer generation).
     * Truncates confirmed steps, range cache, and visible timeline at [newTotalLength] and bumps
     * [historyEpochVersion] so any late in-flight earlier pages cannot resurrect deleted steps.
     */
    public fun applyAuthoritativeRollback(
        cascadeId: String,
        truncatedSteps: List<CascadeStep>,
        newTotalLength: Int,
    ): StepCommitOutcome {
        if (cascadeId.isBlank()) {
            return StepCommitOutcome(
                cascadeId = cascadeId,
                committed = false,
                rejectionReason = "blank_cascade_id",
                writeSemantics = StepWriteSemantics.ROLLBACK,
                contentRevision = 0L,
                historyGeneration = 0L,
            )
        }
        val safeTotal = newTotalLength.coerceAtLeast(0)
        val newGen = bumpHistoryEpochVersion(cascadeId)
        syncedMarkersByCascadeId.update { it - cascadeId }
        stepRangeCacheByCascadeId.update { prev ->
            val cur = prev[cascadeId] ?: return@update prev
            prev + (cascadeId to cur.filterKeys { idx -> idx < safeTotal })
        }
        return commitStepUpdate(
            cascadeId = cascadeId,
            incomingSteps = truncatedSteps,
            writeSemantics = StepWriteSemantics.ROLLBACK,
            approvedInterval = null,
            totalLengthHint = safeTotal,
            expectedHistoryGeneration = newGen,
            readSource = ChatStepReadSource.ROLLBACK_SYNC,
            keepLoadingWhileBackfillingOlder = false,
        )
    }

    /**
     * Revision-checked, write-semantics-governed commit against the latest commit-time confirmed
     * steps. Enforces:
     * - Stale `expectedHistoryGeneration` is rejected so post-rollback late pages never resurrect.
     * - `EARLIER_PAGE` supplements ONLY `approvedInterval`, preserves non-adjacent pages in range
     *   cache with explicit gap tracking, never truncates or downgrades confirmed steps, never
     *   clobbers `isSyncingLatestSteps`, and never clears pending/failed sends.
     * - `TAIL_REFRESH` / `LIVE_DELTA` / `AUTHORITATIVE_SNAPSHOT` never silently truncate tail steps
     *   and require real delivery evidence (not `merged.size` growth) before clearing failed sends.
     */
    public fun commitStepUpdate(
        cascadeId: String,
        incomingSteps: List<CascadeStep>,
        writeSemantics: StepWriteSemantics,
        approvedInterval: StepInterval? = null,
        totalLengthHint: Int? = null,
        expectedHistoryGeneration: Long? = null,
        readSource: ChatStepReadSource? = null,
        keepLoadingWhileBackfillingOlder: Boolean = false,
        mergeSource: StepMergeSource? = null,
    ): StepCommitOutcome {
        if (cascadeId.isBlank()) {
            return StepCommitOutcome(
                cascadeId = cascadeId,
                committed = false,
                rejectionReason = "blank_cascade_id",
                writeSemantics = writeSemantics,
                contentRevision = 0L,
                historyGeneration = 0L,
            )
        }
        val liveGen = historyEpochVersion(cascadeId)
        if (expectedHistoryGeneration != null && expectedHistoryGeneration != liveGen) {
            return StepCommitOutcome(
                cascadeId = cascadeId,
                committed = false,
                rejectionReason = "stale_history_generation",
                writeSemantics = writeSemantics,
                contentRevision = contentRevision(cascadeId),
                historyGeneration = liveGen,
                visibleSteps = _state.value.stepsByCascadeId[cascadeId].orEmpty(),
                coveredIntervals = cachedCoveredIntervals(cascadeId),
            )
        }
        if (incomingSteps.isEmpty() && writeSemantics != StepWriteSemantics.ROLLBACK) {
            val currentVisible = _state.value.stepsByCascadeId[cascadeId].orEmpty()
            val rangeSteps = cachedRangeSteps(cascadeId)
            val totalForGaps = maxOf(totalLengthHint ?: 0, CascadeStep.coveredStepExtent(rangeSteps))
            return StepCommitOutcome(
                cascadeId = cascadeId,
                committed = false,
                rejectionReason = "empty_incoming",
                writeSemantics = writeSemantics,
                contentRevision = contentRevision(cascadeId),
                historyGeneration = liveGen,
                visibleSteps = currentVisible,
                coveredIntervals = CascadeStep.coveredStepIntervals(rangeSteps),
                missingGaps = if (totalForGaps > 0) CascadeStep.missingStepIntervals(rangeSteps, totalForGaps) else emptyList(),
            )
        }

        val existing = _state.value.stepsByCascadeId[cascadeId].orEmpty()
        val confirmedBase = confirmedServerSteps(cascadeId)
        val serverOnlyIncoming = MessageEchoReconciler.extractConfirmedServerSteps(incomingSteps)
        if (writeSemantics != StepWriteSemantics.ROLLBACK &&
            serverOnlyIncoming.isEmpty() &&
            incomingSteps.none { it.isQueuedInOutbox }
        ) {
            val rangeSteps = cachedRangeSteps(cascadeId)
            val totalForGaps = maxOf(totalLengthHint ?: 0, CascadeStep.coveredStepExtent(rangeSteps))
            return StepCommitOutcome(
                cascadeId = cascadeId,
                committed = false,
                rejectionReason = "optimistic_only_incoming",
                writeSemantics = writeSemantics,
                contentRevision = contentRevision(cascadeId),
                historyGeneration = liveGen,
                visibleSteps = existing,
                coveredIntervals = CascadeStep.coveredStepIntervals(rangeSteps),
                missingGaps = if (totalForGaps > 0) CascadeStep.missingStepIntervals(rangeSteps, totalForGaps) else emptyList(),
            )
        }
        val canonicalIncoming = CascadeStep.canonicalizeSteps(serverOnlyIncoming)
        val scopedForRangeCache = if (
            (writeSemantics == StepWriteSemantics.EARLIER_PAGE || writeSemantics == StepWriteSemantics.DETAIL_REPAIR) &&
            approvedInterval != null
        ) {
            canonicalIncoming.filter { approvedInterval.contains(it.stepIndex) }
        } else {
            canonicalIncoming
        }
        val allowRangeOverwrite = writeSemantics == StepWriteSemantics.TAIL_REFRESH ||
            writeSemantics == StepWriteSemantics.LIVE_DELTA ||
            writeSemantics == StepWriteSemantics.AUTHORITATIVE_SNAPSHOT ||
            writeSemantics == StepWriteSemantics.ROLLBACK

        if (confirmedBase.isNotEmpty()) {
            recordConfirmedStepsInRangeCache(cascadeId, confirmedBase, allowOverwriteSameOrLowerRichness = false)
        }
        if (scopedForRangeCache.isNotEmpty()) {
            recordConfirmedStepsInRangeCache(
                cascadeId = cascadeId,
                steps = scopedForRangeCache,
                allowOverwriteSameOrLowerRichness = allowRangeOverwrite,
            )
        }
        if (writeSemantics == StepWriteSemantics.ROLLBACK) {
            val rollbackLimit = totalLengthHint?.takeIf { it >= 0 } ?: CascadeStep.coveredStepExtent(canonicalIncoming)
            stepRangeCacheByCascadeId.update { prev ->
                val cur = prev[cascadeId] ?: return@update prev
                val trimmed = cur.filterKeys { idx -> idx < rollbackLimit }
                if (trimmed.size == cur.size) prev else prev + (cascadeId to trimmed)
            }
        }

        val mergeResult = CascadeStep.mergeStepSlicesWithSemantics(
            existing = confirmedBase,
            incoming = canonicalIncoming,
            writeSemantics = writeSemantics,
            approvedInterval = approvedInterval,
            totalLengthHint = if (writeSemantics == StepWriteSemantics.ROLLBACK) totalLengthHint else null,
        )
        // For EARLIER_PAGE: keep visible timeline strictly contiguous at the tail (stitching any
        // adjacent/bridging steps from range cache) while preserving non-adjacent older segments
        // inside stepRangeCacheByCascadeId with explicit gap tracking!
        val confirmedVisibleMerged = if (writeSemantics == StepWriteSemantics.EARLIER_PAGE) {
            val rangeNow = cachedRangeSteps(cascadeId)
            val tailContiguous = CascadeStep.contiguousTailSegment(mergeResult.steps)
            if (tailContiguous.isNotEmpty() && rangeNow.isNotEmpty()) {
                val tailFirst = tailContiguous.first().stepIndex
                val rangeFloor = CascadeStep.contiguousFloorBefore(rangeNow, tailFirst)
                // Only auto-bridge into visible timeline if the approved interval itself touched the tail;
                // non-adjacent pages stay in range cache without faking contiguity.
                val approvedTouchedTail = approvedInterval == null ||
                    approvedInterval.endIndexExclusive >= tailFirst
                if (approvedTouchedTail && rangeFloor < tailFirst) {
                    val bridgeStart = if (approvedInterval != null) {
                        maxOf(rangeFloor, approvedInterval.startIndex)
                    } else {
                        rangeFloor
                    }
                    val bridge = rangeNow.filter { it.stepIndex in bridgeStart until tailFirst }
                    if (bridge.isNotEmpty()) {
                        CascadeStep.canonicalizeSteps(bridge + tailContiguous)
                    } else {
                        tailContiguous
                    }
                } else {
                    tailContiguous
                }
            } else {
                tailContiguous
            }
        } else {
            mergeResult.steps
        }

        confirmedServerStepsByCascadeId.update { it + (cascadeId to confirmedVisibleMerged) }
        lastWriteSemanticsByCascadeId.update { it + (cascadeId to writeSemantics) }
        if (readSource != null) {
            lastReadSourceByCascadeId.update { it + (cascadeId to readSource) }
        }

        val existingFailed = _state.value.lastFailedSendByCascadeId[cascadeId]
        val isEarlierPage = writeSemantics == StepWriteSemantics.EARLIER_PAGE
        val settleableFailed = existingFailed?.takeIf {
            // An older page says something about the message only when it is known where the message belongs.
            writeSemantics != StepWriteSemantics.DETAIL_REPAIR &&
                (!isEarlierPage || it.stepIndex > 0 || it.baselineMaxStepIndex != null)
        }

        val effectiveMergeSource = mergeSource ?: when (writeSemantics) {
            StepWriteSemantics.EARLIER_PAGE -> StepMergeSource.HISTORY_PAGE
            StepWriteSemantics.LIVE_DELTA -> StepMergeSource.STREAM_DELTA
            StepWriteSemantics.AUTHORITATIVE_SNAPSHOT, StepWriteSemantics.ROLLBACK -> StepMergeSource.FULL_SNAPSHOT
            StepWriteSemantics.TAIL_REFRESH, StepWriteSemantics.DETAIL_REPAIR -> StepMergeSource.TAIL_PAGE
        }
        val prefixMerged = mergeIncomingWithCachedPrefix(
            existing = confirmedBase,
            incoming = confirmedVisibleMerged,
            preserveUnmatchedRecentSteers = !hasPendingOptimisticUserTurn(cascadeId) &&
                writeSemantics != StepWriteSemantics.ROLLBACK,
            totalLengthHint = if (writeSemantics == StepWriteSemantics.ROLLBACK) totalLengthHint else null,
            isSnapshotComplete = writeSemantics == StepWriteSemantics.AUTHORITATIVE_SNAPSHOT ||
                writeSemantics == StepWriteSemantics.ROLLBACK,
            steerSourceSteps = existing,
            writeSemantics = writeSemantics,
            approvedInterval = approvedInterval,
        )
        val (merged, shouldClearFailed) = mergeAndSettleFailedSend(
            cascadeId = cascadeId,
            failed = settleableFailed,
            evidence = { cachedRangeSteps(cascadeId).ifEmpty { confirmedServerSteps(cascadeId) } },
        ) {
            if (writeSemantics == StepWriteSemantics.ROLLBACK) {
                prefixMerged
            } else {
                val reconciled = mergeRemoteStepsPreservingOptimisticTurn(
                    cascadeId = cascadeId,
                    remoteSteps = prefixMerged,
                    source = effectiveMergeSource,
                )
                appendUnrepresentedQueuedOutbox(reconciled, incomingSteps.filter { it.isQueuedInOutbox })
            }
        }

        val confirmedExtentBefore = CascadeStep.coveredStepExtent(confirmedBase)
        val confirmedExtentAfter = CascadeStep.coveredStepExtent(confirmedVisibleMerged)
        val tailExtentAdvanced = confirmedExtentAfter > confirmedExtentBefore
        if (shouldClearFailed) {
            failedSendsPendingDiskCleanup.update { it + cascadeId }
        }

        val existingTimestampByIdx = if (existing.isNotEmpty()) {
            existing.associate { it.stepIndex to it.createdAtEpochMs }
        } else {
            emptyMap()
        }
        val normalized = if (existingTimestampByIdx.isNotEmpty()) {
            merged.map { step ->
                if (step.createdAtEpochMs <= 0L) {
                    val prevTs = existingTimestampByIdx[step.stepIndex] ?: 0L
                    if (prevTs > 0L) step.copy(createdAtEpochMs = prevTs) else step
                } else {
                    step
                }
            }
        } else {
            merged
        }

        val visibleChanged = existing != normalized
        if (visibleChanged) {
            putSteps(cascadeId, normalized, changedIntervalHint = mergeResult.changedInterval)
        } else if (mergeResult.changedIndices.isNotEmpty()) {
            // Range cache grew (e.g. non-adjacent earlier page cached) without altering visible window;
            // still record monotonic content revision for diagnostics/persistence awareness.
            val nextRev = bumpContentRevision(cascadeId)
            val changedInterval = mergeResult.changedInterval
            _state.update { prev ->
                prev.copy(
                    contentRevisionByCascadeId = prev.contentRevisionByCascadeId + (cascadeId to nextRev),
                    lastChangedIntervalByCascadeId = if (changedInterval != null) {
                        prev.lastChangedIntervalByCascadeId + (cascadeId to changedInterval)
                    } else {
                        prev.lastChangedIntervalByCascadeId
                    },
                )
            }
        }

        val affectsTailLoadingFlags = writeSemantics != StepWriteSemantics.EARLIER_PAGE &&
            writeSemantics != StepWriteSemantics.DETAIL_REPAIR
        _state.update {
            val nextFailedMap = if (shouldClearFailed) {
                it.lastFailedSendByCascadeId - cascadeId
            } else {
                it.lastFailedSendByCascadeId
            }
            if (it.activeCascadeId == cascadeId && affectsTailLoadingFlags) {
                val nextLoading = if (keepLoadingWhileBackfillingOlder) it.isLoadingSteps else false
                val nextSyncingLatest = if (keepLoadingWhileBackfillingOlder) it.isSyncingLatestSteps else false
                val keepFailedBanner = !shouldClearFailed && nextFailedMap.containsKey(cascadeId)
                val keepFailedApprovalBanner = !tailExtentAdvanced &&
                    it.stepLoadErrorText?.startsWith("Approval failed:") == true &&
                    normalized.any { s -> s.isWaitingForUser }
                val nextErrorText = if (keepFailedBanner || keepFailedApprovalBanner) it.stepLoadErrorText else null
                if (it.isLoadingSteps == nextLoading &&
                    it.isSyncingLatestSteps == nextSyncingLatest &&
                    it.stepReadTimeoutSinceMs == null && it.stepLoadErrorText == nextErrorText &&
                    it.lastFailedSendByCascadeId == nextFailedMap
                ) {
                    it
                } else {
                    it.copy(
                        isLoadingSteps = nextLoading,
                        isSyncingLatestSteps = nextSyncingLatest,
                        stepLoadErrorText = nextErrorText,
                        stepReadTimeoutSinceMs = null,
                        lastFailedSendByCascadeId = nextFailedMap,
                    )
                }
            } else if (shouldClearFailed && it.lastFailedSendByCascadeId != nextFailedMap) {
                it.copy(lastFailedSendByCascadeId = nextFailedMap)
            } else {
                it
            }
        }
        if (shouldClearFailed) {
            draftPersistenceScope.launch {
                flushResolvedFailedSendDiskCleanup(cascadeId)
            }
        }
        val finalVisible = _state.value.stepsByCascadeId[cascadeId].orEmpty()
        val rangeStepsAfter = cachedRangeSteps(cascadeId)
        val totalForGaps = maxOf(totalLengthHint ?: 0, CascadeStep.coveredStepExtent(rangeStepsAfter))
        return StepCommitOutcome(
            cascadeId = cascadeId,
            committed = visibleChanged || mergeResult.changedIndices.isNotEmpty() || writeSemantics == StepWriteSemantics.ROLLBACK,
            writeSemantics = writeSemantics,
            contentRevision = contentRevision(cascadeId),
            historyGeneration = historyEpochVersion(cascadeId),
            changedIndices = mergeResult.changedIndices,
            changedInterval = mergeResult.changedInterval,
            visibleSteps = finalVisible,
            coveredIntervals = CascadeStep.coveredStepIntervals(rangeStepsAfter),
            missingGaps = if (totalForGaps > 0) CascadeStep.missingStepIntervals(rangeStepsAfter, totalForGaps) else emptyList(),
        )
    }

    private data class CoalescedDiskPayload(
        val steps: List<CascadeStep>,
        val summaryUpdatedAtEpochMs: Long,
        val contentRevision: Long?,
        val writeSemantics: StepWriteSemantics,
        val expectedHistoryGeneration: Long?,
    )

    private val coalescedDiskPersistMutex = Mutex()
    private val coalescedDiskPersistJobsByCascadeId = mutableMapOf<String, Job>()
    private val pendingCoalescedDiskPayloadByCascadeId = mutableMapOf<String, CoalescedDiskPayload>()

    public suspend fun flushPendingCoalescedStepDiskWrites(cascadeId: String? = null) {
        val toFlush: List<Pair<String, CoalescedDiskPayload>> = coalescedDiskPersistMutex.withLock {
            if (cascadeId != null) {
                coalescedDiskPersistJobsByCascadeId.remove(cascadeId)?.cancel()
                val payload = pendingCoalescedDiskPayloadByCascadeId.remove(cascadeId)
                if (payload != null) listOf(cascadeId to payload) else emptyList()
            } else {
                for (job in coalescedDiskPersistJobsByCascadeId.values) job.cancel()
                coalescedDiskPersistJobsByCascadeId.clear()
                val snapshot = pendingCoalescedDiskPayloadByCascadeId.entries.map { (cid, p) -> cid to p }
                pendingCoalescedDiskPayloadByCascadeId.clear()
                snapshot
            }
        }
        for ((cid, payload) in toFlush) {
            persistLiveStepsSnapshot(
                cascadeId = cid,
                steps = payload.steps,
                summaryUpdatedAtEpochMs = payload.summaryUpdatedAtEpochMs,
                coalesceWindowMs = 0L,
                contentRevision = payload.contentRevision,
                writeSemantics = payload.writeSemantics,
                expectedHistoryGeneration = payload.expectedHistoryGeneration,
            )
        }
    }

    @Throws(Throwable::class)
    public suspend fun persistLiveStepsSnapshot(
        cascadeId: String,
        steps: List<CascadeStep>,
        summaryUpdatedAtEpochMs: Long = 0L,
        coalesceWindowMs: Long = 0L,
        contentRevision: Long? = null,
        writeSemantics: StepWriteSemantics = StepWriteSemantics.TAIL_REFRESH,
        expectedHistoryGeneration: Long? = null,
    ) {
        if (cascadeId.isEmpty() || (steps.isEmpty() && writeSemantics != StepWriteSemantics.ROLLBACK)) return
        val hasUrgentImmediateState = writeSemantics == StepWriteSemantics.ROLLBACK ||
            steps.any {
                it.isQueuedInOutbox || it.status == CortexStepStatus.WAITING || it.status == CortexStepStatus.BLOCKED
            } || CascadeStep.hasTerminalTurnOutcome(steps)
        if (coalesceWindowMs > 0L && !hasUrgentImmediateState) {
            coalescedDiskPersistMutex.withLock {
                pendingCoalescedDiskPayloadByCascadeId[cascadeId] = CoalescedDiskPayload(
                    steps = steps,
                    summaryUpdatedAtEpochMs = summaryUpdatedAtEpochMs,
                    contentRevision = contentRevision,
                    writeSemantics = writeSemantics,
                    expectedHistoryGeneration = expectedHistoryGeneration,
                )
                if (coalescedDiskPersistJobsByCascadeId[cascadeId]?.isActive != true) {
                    coalescedDiskPersistJobsByCascadeId[cascadeId] = draftPersistenceScope.launch {
                        try {
                            delay(coalesceWindowMs)
                            val payload = coalescedDiskPersistMutex.withLock {
                                coalescedDiskPersistJobsByCascadeId.remove(cascadeId)
                                pendingCoalescedDiskPayloadByCascadeId.remove(cascadeId)
                            }
                            if (payload != null) {
                                persistLiveStepsSnapshot(
                                    cascadeId = cascadeId,
                                    steps = payload.steps,
                                    summaryUpdatedAtEpochMs = payload.summaryUpdatedAtEpochMs,
                                    coalesceWindowMs = 0L,
                                    contentRevision = payload.contentRevision,
                                    writeSemantics = payload.writeSemantics,
                                    expectedHistoryGeneration = payload.expectedHistoryGeneration,
                                )
                            }
                        } catch (ce: CancellationException) {
                            throw ce
                        } catch (_: Throwable) {
                            // Best-effort coalesced disk flush; latest state remains in RAM.
                        }
                    }
                }
            }
            return
        }
        coalescedDiskPersistMutex.withLock {
            coalescedDiskPersistJobsByCascadeId.remove(cascadeId)?.cancel()
            pendingCoalescedDiskPayloadByCascadeId.remove(cascadeId)
        }
        // Serialize all persistence writes per cascadeId with monotonic content revision gating
        // so an older earlier-page or stale write arriving late NEVER overwrites a newer snapshot.
        persistMutexFor(cascadeId).withLock {
            val currentEpoch = historyEpochVersion(cascadeId)
            if (expectedHistoryGeneration != null && expectedHistoryGeneration != currentEpoch) {
                return@withLock
            }
            val lastPersistedRev = persistedContentRevisionByCascadeId.value[cascadeId] ?: 0L
            val lastPersistedEpoch = persistedHistoryEpochByCascadeId.value[cascadeId] ?: -1L
            if (contentRevision != null &&
                writeSemantics != StepWriteSemantics.ROLLBACK &&
                currentEpoch == lastPersistedEpoch &&
                contentRevision < lastPersistedRev
            ) {
                return@withLock
            }
            flushResolvedFailedSendDiskCleanup(cascadeId)
            val canonical = CascadeStep.canonicalizeSteps(steps)
            if (writeSemantics != StepWriteSemantics.ROLLBACK &&
                (canonical.isEmpty() || CascadeStep.hasSuspiciousStepOrdering(canonical))
            ) {
                return@withLock
            }
            val existingDisk = runCatching { projectionStorage.loadSteps(cascadeId) }.getOrNull().orEmpty()
            val combined = if (writeSemantics == StepWriteSemantics.ROLLBACK) {
                canonical
            } else {
                val diskConfirmed = existingDisk.filterNot { it.isQueuedInOutbox }
                val mergedWithDisk = if (diskConfirmed.isEmpty()) {
                    canonical
                } else {
                    CascadeStep.mergeStepSlicesWithSemantics(
                        existing = diskConfirmed,
                        incoming = canonical,
                        writeSemantics = if (writeSemantics == StepWriteSemantics.EARLIER_PAGE) {
                            StepWriteSemantics.EARLIER_PAGE
                        } else {
                            StepWriteSemantics.TAIL_REFRESH
                        },
                    ).steps
                }
                val liveConfirmed = confirmedServerSteps(cascadeId)
                if (liveConfirmed.isNotEmpty()) {
                    // Ensure commit-time newer confirmed RAM steps (e.g. step 218) are never dropped by an older write,
                    // while keeping the persisted timeline strictly contiguous at the tail (never re-stitching a middle hole).
                    CascadeStep.contiguousTailSegment(
                        CascadeStep.mergeStepSlicesWithSemantics(
                            existing = liveConfirmed,
                            incoming = mergedWithDisk,
                            writeSemantics = StepWriteSemantics.EARLIER_PAGE,
                        ).steps,
                    )
                } else {
                    mergedWithDisk
                }
            }
            val inMemory = _state.value.stepsByCascadeId[cascadeId].orEmpty()
            val persisted = if (inMemory.isNotEmpty()) {
                StepMediaAttachment.preserveLocalMediaAcrossSync(inMemory, combined)
            } else {
                combined
            }
            projectionStorage.saveSteps(cascadeId, compactStepsForDisk(persisted))
            val recordedRev = maxOf(lastPersistedRev, contentRevision ?: contentRevision(cascadeId))
            persistedContentRevisionByCascadeId.update { it + (cascadeId to recordedRev) }
            persistedHistoryEpochByCascadeId.update { it + (cascadeId to currentEpoch) }
            if (!isAwaitingUserTurn(cascadeId)) {
                val nextMarker = SyncedTrajectoryMarker(
                    stepCount = CascadeStep.coveredStepExtent(persisted),
                    summaryUpdatedAtEpochMs = summaryUpdatedAtEpochMs,
                )
                syncedMarkersByCascadeId.update { it + (cascadeId to nextMarker) }
            }
        }
    }
    /**
     * Atomically patches ONLY the repaired step indices returned by post-first-screen bounded wire
     * repair (`repairDeferredWireSteps`).
     *
     * Safety invariants:
     * - Never clears or replaces unrelated steps or active loading/error banners.
     * - Never overwrites a step already advanced by a newer live stream frame (e.g. a step that
     *   already transitioned from `WAITING`/`IN_PROGRESS` to `DONE` or gained richer response text).
     * - Returns `true` when at least one step changed in state.
     */
    public fun applyRepairedStepsPatch(
        cascadeId: String,
        repairedDeltaSteps: List<CascadeStep>,
        expectedGeneration: Long? = null,
    ): Boolean {
        if (cascadeId.isBlank() || repairedDeltaSteps.isEmpty()) return false
        val patchByIndex = repairedDeltaSteps.associateBy { it.stepIndex }
        val existing = _state.value.stepsByCascadeId[cascadeId].orEmpty()
        if (existing.isEmpty()) return false

        fun shouldApplyPatch(current: CascadeStep, patched: CascadeStep): Boolean {
            if (current == patched) return false
            // Never regress a terminal step back to active/waiting/unspecified.
            val currentTerminal = current.status == CortexStepStatus.DONE ||
                current.status == CortexStepStatus.CANCELLED ||
                current.status == CortexStepStatus.ERROR
            val patchedActive = patched.status == CortexStepStatus.IN_PROGRESS ||
                patched.status == CortexStepStatus.PENDING ||
                patched.status == CortexStepStatus.WAITING ||
                patched.status == CortexStepStatus.BLOCKED
            if (currentTerminal && patchedActive) return false
            // Never erase already-streamed richer response text.
            val curRespLen = current.plannerResponse?.response?.length ?: 0
            val patchRespLen = patched.plannerResponse?.response?.length ?: 0
            if (curRespLen > 0 && patchRespLen == 0 && patched.type == current.type) return false
            return true
        }

        // If the conversation moved to a newer generation on another host/reset, only allow non-destructive
        // index-matched patches where the step identity still matches and never touch loading state.
        val generationMatches = expectedGeneration == null ||
            stepReads(cascadeId).isCurrent(expectedGeneration)
        var changed = false
        val updated = existing.map { cur ->
            val candidate = patchByIndex[cur.stepIndex] ?: return@map cur
            if (!generationMatches && cur.type != CortexStepType.UNSPECIFIED &&
                cur.requestedInteraction?.isUnrecognizedWireMember != true
            ) {
                return@map cur
            }
            if (shouldApplyPatch(cur, candidate)) {
                changed = true
                if (candidate.createdAtEpochMs <= 0L && cur.createdAtEpochMs > 0L) {
                    candidate.copy(createdAtEpochMs = cur.createdAtEpochMs)
                } else {
                    candidate
                }
            } else {
                cur
            }
        }
        if (!changed) return false
        confirmedServerStepsByCascadeId.update { prev ->
            val base = prev[cascadeId].orEmpty()
            if (base.isEmpty()) prev
            else prev + (cascadeId to base.map { cur ->
                val candidate = patchByIndex[cur.stepIndex]
                if (candidate != null && shouldApplyPatch(cur, candidate)) candidate else cur
            })
        }
        recordConfirmedStepsInRangeCache(cascadeId, repairedDeltaSteps)
        putSteps(cascadeId, updated)
        return true
    }

    @Throws(Throwable::class)
    public suspend fun syncSteps(
        client: AntigravityKmpRpcClient?,
        cascadeId: String,
        knownStepCount: Int = 0,
        isCloud: Boolean = false,
        instanceUuidOverride: String? = null,
        summaryStatus: CortexStepStatus? = null,
        summaryUpdatedAtEpochMs: Long = 0L,
        forceRefresh: Boolean = false,
        bypassIdleCache: Boolean = false,
        preferTailOnly: Boolean = true,
        allowFullHistory: Boolean = false,
        showLatestSyncIndicator: Boolean = false,
        preserveEmptyLoadError: Boolean = false,
        isWithinOptimisticSendWindow: Boolean = false,
        hasIncompleteSummarySync: Boolean = false,
        suppressTransientTimeoutBanner: Boolean = false,
        deadlineBudget: OperationDeadlineBudget? = null,
        stepCountKnowledge: StepCountKnowledge? = null,
        parentOpId: String? = null,
        selectionGeneration: Long? = null,
        deferNonCriticalWireRepair: Boolean = false,
        onDeferredRepairCandidates: ((steps: List<CascadeStep>, generation: Long) -> Unit)? = null,
        onOpenStage: ((stage: String, source: String?, sharedTaskId: Long?) -> Unit)? = null,
        onPartialSteps: (suspend (List<CascadeStep>) -> Unit)? = null,
        onPartialStatus: (suspend (CortexStepStatus?, Int?) -> Unit)? = null,
    ): List<CascadeStep> {
        if (cascadeId.isEmpty()) return emptyList()
        if (isOptimisticLocalDraftId(cascadeId)) {
            var localSteps = _state.value.stepsByCascadeId[cascadeId].orEmpty()
            if (localSteps.isEmpty()) {
                val cached = projectionStorage.loadSteps(cascadeId)
                if (cached.isNotEmpty()) {
                    val mergedCached = mergeRemoteStepsPreservingOptimisticTurn(
                        cascadeId = cascadeId,
                        remoteSteps = cached,
                        source = StepMergeSource.DISK_CACHE,
                    )
                    putSteps(cascadeId, mergedCached)
                    localSteps = mergedCached
                }
            }
            clearLoadingState(cascadeId)
            return localSteps
        }
        // Does not suspend, so a cancelled caller cannot get between the marks it has set and the read that clears them.
        val generation = lastSyncGeneration.updateAndGet { it + 1L }
        stepReadsByCascadeId.update { all ->
            val reads = all[cascadeId] ?: StepReads()
            all + (cascadeId to reads.copy(running = reads.running + generation))
        }
        return try {
            readSteps(
                generation = generation,
                client = client,
                cascadeId = cascadeId,
                knownStepCount = knownStepCount,
                isCloud = isCloud,
                instanceUuidOverride = instanceUuidOverride,
                summaryStatus = summaryStatus,
                summaryUpdatedAtEpochMs = summaryUpdatedAtEpochMs,
                forceRefresh = forceRefresh,
                bypassIdleCache = bypassIdleCache,
                preferTailOnly = preferTailOnly,
                allowFullHistory = allowFullHistory,
                showLatestSyncIndicator = showLatestSyncIndicator,
                preserveEmptyLoadError = preserveEmptyLoadError,
                isWithinOptimisticSendWindow = isWithinOptimisticSendWindow,
                hasIncompleteSummarySync = hasIncompleteSummarySync,
                deadlineBudget = deadlineBudget,
                stepCountKnowledge = stepCountKnowledge,
                parentOpId = parentOpId,
                selectionGeneration = selectionGeneration,
                deferNonCriticalWireRepair = deferNonCriticalWireRepair,
                onDeferredRepairCandidates = onDeferredRepairCandidates,
                onOpenStage = onOpenStage,
                onPartialSteps = onPartialSteps,
                onPartialStatus = onPartialStatus,
            )
        } catch (e: CancellationException) {
            val wasSuperseded = stepReads(cascadeId).isSuperseded(generation)
            endStepRead(cascadeId, generation)
            if (!wasSuperseded) clearLoadingStateUnlessReading(cascadeId)
            throw e
        } finally {
            endStepRead(cascadeId, generation)
            _state.update { prev ->
                if (cascadeId in prev.inFlightForegroundSyncCascadeIds && !stepReads(cascadeId).isAwaitingAnswer) {
                    prev.copy(inFlightForegroundSyncCascadeIds = prev.inFlightForegroundSyncCascadeIds - cascadeId)
                } else {
                    prev
                }
            }
        }
    }

    /** One read of [syncSteps], which registers it as [generation] before and ends it after. */
    private suspend fun readSteps(
        generation: Long,
        client: AntigravityKmpRpcClient?,
        cascadeId: String,
        knownStepCount: Int,
        isCloud: Boolean,
        instanceUuidOverride: String?,
        summaryStatus: CortexStepStatus?,
        summaryUpdatedAtEpochMs: Long,
        forceRefresh: Boolean,
        bypassIdleCache: Boolean,
        preferTailOnly: Boolean,
        allowFullHistory: Boolean,
        showLatestSyncIndicator: Boolean,
        preserveEmptyLoadError: Boolean,
        isWithinOptimisticSendWindow: Boolean,
        hasIncompleteSummarySync: Boolean,
        deadlineBudget: OperationDeadlineBudget?,
        stepCountKnowledge: StepCountKnowledge?,
        parentOpId: String?,
        selectionGeneration: Long?,
        deferNonCriticalWireRepair: Boolean,
        onDeferredRepairCandidates: ((steps: List<CascadeStep>, generation: Long) -> Unit)?,
        onOpenStage: ((stage: String, source: String?, sharedTaskId: Long?) -> Unit)?,
        onPartialSteps: (suspend (List<CascadeStep>) -> Unit)?,
        onPartialStatus: (suspend (CortexStepStatus?, Int?) -> Unit)?,
    ): List<CascadeStep> {
        var existingSteps = _state.value.stepsByCascadeId[cascadeId].orEmpty()
        if (existingSteps.isNotEmpty()) {
            onOpenStage?.invoke("memHit", "mem", null)
        }
        val needsDiskHydration = existingSteps.isEmpty() ||
            ((existingSteps.firstOrNull()?.stepIndex ?: 0) > 0 &&
                !CascadeStep.isHydratedTailSlice(existingSteps) &&
                knownStepCount > CascadeStep.coveredStepExtent(existingSteps))
        if (needsDiskHydration) {
            onOpenStage?.invoke("disk", null, null)
            val cached = projectionStorage.loadSteps(cascadeId)
            onOpenStage?.invoke(if (cached.isEmpty()) "diskMiss" else "diskHit", if (cached.isEmpty()) null else "disk", null)
            val cachedCoversMore = cached.size > existingSteps.size ||
                ((cached.firstOrNull()?.stepIndex ?: Int.MAX_VALUE) < (existingSteps.firstOrNull()?.stepIndex ?: Int.MAX_VALUE))
            if (cached.isNotEmpty() && (existingSteps.isEmpty() || cachedCoversMore)) {
                val mergedCached = mergeRemoteStepsPreservingOptimisticTurn(
                    cascadeId = cascadeId,
                    remoteSteps = cached,
                    source = StepMergeSource.DISK_CACHE,
                )
                putSteps(cascadeId, mergedCached)
                existingSteps = mergedCached
            } else if (existingSteps.isEmpty()) {
                _state.update {
                    if (it.activeCascadeId == cascadeId && !stepReads(cascadeId).isSuperseded(generation)) {
                        val keepFailedReadCard = preserveEmptyLoadError &&
                            !forceRefresh &&
                            !showLatestSyncIndicator &&
                            !it.stepLoadErrorText.isNullOrBlank() &&
                            !it.lastFailedSendByCascadeId.containsKey(cascadeId)
                        if (keepFailedReadCard) {
                            it
                        } else {
                            val keepFailedSendError = it.lastFailedSendByCascadeId.containsKey(cascadeId)
                            it.copy(
                                isLoadingSteps = true,
                                stepLoadErrorText = if (keepFailedSendError) it.stepLoadErrorText else null,
                            )
                        }
                    } else {
                        it
                    }
                }
            }
        }

        if (client == null) {
            clearLoadingState(cascadeId)
            return existingSteps
        }
        val activeClient = client

        // Idle cached fast-path (0 RTT): if the conversation is terminal or idle (`CASCADE_RUN_STATUS_IDLE`
        // maps to `CortexStepStatus.UNSPECIFIED`) and cached steps already satisfy `knownStepCount`
        // (or match a previously synced Cloud `summaryUpdatedAtEpochMs` when `knownStepCount == 0`)
        // with no pending/in-progress/waiting steps, render immediately with 0 RTT even after cold restart.
        val isActiveSummary = summaryStatus == CortexStepStatus.IN_PROGRESS ||
            summaryStatus == CortexStepStatus.PENDING ||
            summaryStatus == CortexStepStatus.WAITING ||
            summaryStatus == CortexStepStatus.BLOCKED
        val hasPendingOptimistic = hasPendingOptimisticUserTurn(cascadeId)
        val hasActiveOptimisticSend = hasPendingOptimistic ||
            hasInFlightSend(cascadeId) ||
            isWithinOptimisticSendWindow
        val marker = syncedMarkersByCascadeId.value[cascadeId]
        val isAwaitingAnswer = isAwaitingUserTurn(cascadeId) ||
            hasInFlightSend(cascadeId) ||
            isWithinOptimisticSendWindow
        val canSkipIdleRefresh = summaryStatus != null && !isActiveSummary && !isAwaitingAnswer
        // The bubble of a message that was not sent is no step of the host, and nobody is going to answer it.
        val hostSteps = if (isAwaitingAnswer) existingSteps else existingSteps.filterNot { it.isOptimisticLocal }
        val existingExtent = CascadeStep.coveredStepExtent(hostSteps)
        val hasOriginOrHydratedTail = (existingSteps.firstOrNull()?.stepIndex ?: 0) == 0 ||
            CascadeStep.isHydratedTailSlice(existingSteps)
        val satisfiesKnownCountOrSyncedMarker =
            (knownStepCount > 0 && existingExtent >= knownStepCount) ||
                (knownStepCount == 0 &&
                    marker != null &&
                    summaryUpdatedAtEpochMs > 0L &&
                    marker.summaryUpdatedAtEpochMs >= summaryUpdatedAtEpochMs)
        val hasUnansweredUserTurn = CascadeStep.hasUnansweredLatestUserTurn(hostSteps)
        val revalidationWatermarkMs = cacheRevalidationWatermarkEpochMs.value
        val passesRevalidationWatermark = revalidationWatermarkMs <= 0L ||
            (marker != null && marker.validatedAtEpochMs >= revalidationWatermarkMs)
        if (!forceRefresh &&
            !bypassIdleCache &&
            !hasIncompleteSummarySync &&
            passesRevalidationWatermark &&
            existingSteps.isNotEmpty() &&
            !CascadeStep.hasSuspiciousStepOrdering(existingSteps) &&
            hasOriginOrHydratedTail &&
            canSkipIdleRefresh &&
            satisfiesKnownCountOrSyncedMarker &&
            !hasActiveOrPendingSteps(existingSteps) &&
            !hasUnansweredUserTurn
        ) {
            val nowMs = currentTimeMillis()
            val updatedAtUnchanged = marker == null ||
                summaryUpdatedAtEpochMs <= 0L ||
                marker.summaryUpdatedAtEpochMs >= summaryUpdatedAtEpochMs
            val withinSoftTtl = marker == null ||
                stepCacheSoftTtlMs <= 0L ||
                (nowMs - marker.validatedAtEpochMs) < stepCacheSoftTtlMs
            if (updatedAtUnchanged && withinSoftTtl) {
                val nextMarker = SyncedTrajectoryMarker(
                    stepCount = maxOf(knownStepCount, existingExtent),
                    summaryUpdatedAtEpochMs = maxOf(marker?.summaryUpdatedAtEpochMs ?: 0L, summaryUpdatedAtEpochMs),
                    validatedAtEpochMs = marker?.validatedAtEpochMs ?: nowMs,
                )
                syncedMarkersByCascadeId.update { it + (cascadeId to nextMarker) }
                _state.update {
                    if (it.activeCascadeId == cascadeId) {
                        val keepFailedSendError = it.lastFailedSendByCascadeId.containsKey(cascadeId)
                        val keepFailedApprovalError = it.stepLoadErrorText?.startsWith("Approval failed:") == true &&
                            existingSteps.any { s -> s.isWaitingForUser }
                        it.copy(
                            isLoadingSteps = false,
                            isSyncingLatestSteps = false,
                            stepLoadErrorText = if (keepFailedSendError || keepFailedApprovalError) it.stepLoadErrorText else null,
                        )
                    } else {
                        it
                    }
                }
                activeClient.operationTrace.recordCacheLookup(CacheLookupTier.L1_MEMORY)
                return existingSteps
            }
        }

        val hasHydratedTailContent = CascadeStep.isHydratedTailSlice(existingSteps) || (
            (existingSteps.firstOrNull()?.stepIndex ?: 0) > 0 &&
                !existingSteps.all { it.type == CortexStepType.USER_INPUT } &&
                existingSteps.any { it.hasRenderableChatContent }
            )
        val hasMissingHistoryPrefix = existingSteps.isNotEmpty() && !hasHydratedTailContent && (
            (existingSteps.firstOrNull()?.stepIndex ?: 0) > 0 ||
                (knownStepCount > existingExtent &&
                    existingSteps.all { it.type == CortexStepType.USER_INPUT } &&
                    !isActiveSummary &&
                    !hasActiveOptimisticSend)
            )
        val needsHistoryBackfillIndicator = existingSteps.isEmpty() ||
            hasMissingHistoryPrefix ||
            ((forceRefresh || knownStepCount > existingExtent || hasUnansweredUserTurn) &&
                !isActiveSummary &&
                !hasActiveOrPendingSteps(existingSteps) &&
                !hasActiveOptimisticSend)
        val shouldShowStaleRevalidationPill = !hasActiveOptimisticSend && (
            showLatestSyncIndicator || (
                existingSteps.isNotEmpty() &&
                    !needsHistoryBackfillIndicator &&
                    !isActiveSummary &&
                    !hasActiveOrPendingSteps(existingSteps)
                )
            )
        if (needsHistoryBackfillIndicator || shouldShowStaleRevalidationPill) {
            _state.update {
                // A newer read may have answered while this one was at the disk. Nothing would take the marks back.
                if (it.activeCascadeId == cascadeId && !stepReads(cascadeId).isSuperseded(generation)) {
                    val keepFailedReadCard = preserveEmptyLoadError &&
                        !forceRefresh &&
                        !showLatestSyncIndicator &&
                        existingSteps.isEmpty() &&
                        !it.stepLoadErrorText.isNullOrBlank() &&
                        !it.lastFailedSendByCascadeId.containsKey(cascadeId)
                    if (keepFailedReadCard) {
                        it
                    } else {
                        val keepFailedSendError = it.lastFailedSendByCascadeId.containsKey(cascadeId)
                        val keepFailedApprovalError = it.stepLoadErrorText?.startsWith("Approval failed:") == true &&
                            existingSteps.any { s -> s.isWaitingForUser }
                        it.copy(
                            isLoadingSteps = if (needsHistoryBackfillIndicator) true else it.isLoadingSteps,
                            isSyncingLatestSteps = if (shouldShowStaleRevalidationPill) true else it.isSyncingLatestSteps,
                            stepLoadErrorText = if (keepFailedSendError || keepFailedApprovalError) it.stepLoadErrorText else null,
                        )
                    }
                } else {
                    it
                }
            }
        }

        _state.update {
            if (stepReads(cascadeId).isSuperseded(generation)) {
                it
            } else {
                it.copy(inFlightForegroundSyncCascadeIds = it.inFlightForegroundSyncCascadeIds + cascadeId)
            }
        }

        return try {
            activeClient.operationTrace.recordCacheLookup(CacheLookupTier.MISS)
            // Run the network fetch, decode and merge off the caller thread, but only after the
            // in-flight marker above is set synchronously so UI de-dupe guards observe it immediately.
            withContext(workDispatcher) {
                // P0-E Hard Invariant: even when `forceRefresh = true` clears `existingSteps` to bypass
                // delta-only merging, preserve the known high-water mark from L1/L2 cache so `knownStepCount == 0`
                // on a sparse cached conversation NEVER drops to `actualStepOffset = 0`.
                val cachedConfirmed = confirmedServerSteps(cascadeId)
                val floorSteps = cachedConfirmed.ifEmpty { projectionStorage.loadSteps(cascadeId) }
                val diskExtentFloor = CascadeStep.coveredStepExtent(floorSteps)
                val syncHostKey = instanceUuidOverride?.takeIf { it.isNotBlank() } ?: activeClient.host.instanceId
                val handlePartial: suspend (List<CascadeStep>) -> Unit = { partial ->
                    if (partial.isNotEmpty()) {
                        val isShown = earlyStepsMutex.withLock {
                            val mayShow = mayShowStepsEarly(cascadeId, generation)
                            if (mayShow) {
                                val hasReadable = partial.any { it.hasReadableConversationText }
                                val hasRenderable = partial.any { it.hasRenderableChatContent }
                                val isSparseUserOnlyTail = (partial.firstOrNull()?.stepIndex ?: 0) > 0 &&
                                    partial.all { it.type == CortexStepType.USER_INPUT }
                                val stillLoadingOlderPrefix = (!hasReadable && !hasRenderable) ||
                                    isSparseUserOnlyTail ||
                                    (CascadeStep.hasUnansweredLatestUserTurn(partial) && !hasActiveOptimisticSend)
                                applyLiveSteps(
                                    cascadeId = cascadeId,
                                    steps = partial,
                                    // The marks belong to the newer read when there is one.
                                    keepLoadingWhileBackfillingOlder = stillLoadingOlderPrefix ||
                                        !stepReads(cascadeId).isCurrent(generation),
                                )
                            }
                            mayShow
                        }
                        if (isShown) {
                            val mergedPartial = _state.value.stepsByCascadeId[cascadeId].orEmpty().ifEmpty { partial }
                            onPartialSteps?.invoke(mergedPartial)
                        } else {
                            activeClient.operationTrace.recordStaleResponseDropped()
                        }
                    }
                }
                val remoteSteps = executeCoalescedStepFetch(
                    cascadeId = cascadeId,
                    hostKey = syncHostKey,
                    targetKnownStepCount = knownStepCount,
                    preferTailOnly = preferTailOnly,
                    allowFullHistory = allowFullHistory,
                    isBackgroundPreload = false,
                    forceNewRequest = forceRefresh || bypassIdleCache,
                    deadlineBudget = deadlineBudget,
                    onPartialSteps = handlePartial,
                    onStage = onOpenStage,
                ) { forceFreshRead, baselineOverride, emitPartial ->
                    val effectiveExisting = when {
                        baselineOverride != null -> baselineOverride
                        forceRefresh -> emptyList()
                        else -> confirmedServerSteps(cascadeId)
                    }
                    val confirmedExtent = CascadeStep.coveredStepExtent(confirmedServerSteps(cascadeId))
                    val effectiveKnownForFetch = maxOf(
                        knownStepCount,
                        confirmedExtent,
                        diskExtentFloor,
                        CascadeStep.coveredStepExtent(baselineOverride.orEmpty()),
                    )
                    activeClient.fetchAllTrajectorySteps(
                        cascadeId = cascadeId,
                        knownStepCount = effectiveKnownForFetch,
                        isCloud = isCloud,
                        instanceUuidOverride = instanceUuidOverride,
                        existingSteps = effectiveExisting,
                        preferTailOnly = preferTailOnly,
                        forceRefresh = forceRefresh && baselineOverride == null,
                        allowFullHistory = allowFullHistory,
                        stepCountKnowledge = stepCountKnowledge,
                        parentOpId = parentOpId,
                        selectionGeneration = selectionGeneration,
                        deadlineBudget = deadlineBudget,
                        requestPriority = SchedulerPriority.P1_ACTIVE_CHAT,
                        forceFreshRead = forceFreshRead || forceRefresh || bypassIdleCache,
                        bypassDirectCloudMissingCache = forceRefresh || showLatestSyncIndicator,
                        deferNonCriticalWireRepair = deferNonCriticalWireRepair,
                        onDeferredRepairCandidates = { candidates ->
                            onDeferredRepairCandidates?.invoke(candidates, generation)
                        },
                        onPartialSteps = { partial -> emitPartial(partial) },
                        onPartialStatus = onPartialStatus,
                    )
                }
                if (stepReads(cascadeId).hasNewerRunning(generation) && mayShowStepsEarly(cascadeId, generation)) {
                    handlePartial(remoteSteps)
                }
                // Guard against stale/superseded responses overwriting newer displayed messages (P0-1).
                if (!claimStepAnswer(cascadeId, generation)) {
                    activeClient.operationTrace.recordStaleResponseDropped()
                    return@withContext _state.value.stepsByCascadeId[cascadeId].orEmpty()
                }
                val latestStored = _state.value.stepsByCascadeId[cascadeId].orEmpty()
                val existingFailedBeforeMerge = _state.value.lastFailedSendByCascadeId[cascadeId]
                var shouldClearFailed = false
                val confirmedBeforeSync = confirmedServerSteps(cascadeId)
                val mergedSteps = if (remoteSteps.isNotEmpty()) {
                    val confirmedBase = confirmedBeforeSync
                    val serverOnlyRemote = MessageEchoReconciler.extractConfirmedServerSteps(remoteSteps)
                    if (confirmedBase.isNotEmpty()) {
                        recordConfirmedStepsInRangeCache(cascadeId, confirmedBase, allowOverwriteSameOrLowerRichness = false)
                    }
                    recordConfirmedStepsInRangeCache(cascadeId, serverOnlyRemote, allowOverwriteSameOrLowerRichness = true)
                    val confirmedBaseExtent = CascadeStep.coveredStepExtent(confirmedBase)
                    val syncTotalLengthHint = knownStepCount.takeIf { it > 0 }
                    val isAuthoritativeSyncRollback = confirmedBase.isNotEmpty() &&
                        serverOnlyRemote.isNotEmpty() &&
                        serverOnlyRemote.first().stepIndex >= confirmedBase.first().stepIndex &&
                        syncTotalLengthHint != null &&
                        syncTotalLengthHint == serverOnlyRemote.last().stepIndex + 1 &&
                        syncTotalLengthHint < confirmedBaseExtent
                    val syncSemantics = when {
                        isAuthoritativeSyncRollback -> StepWriteSemantics.ROLLBACK
                        confirmedBase.isNotEmpty() &&
                            serverOnlyRemote.isNotEmpty() &&
                            serverOnlyRemote.first().stepIndex > confirmedBase.last().stepIndex + 1 ->
                            StepWriteSemantics.AUTHORITATIVE_SNAPSHOT
                        else -> StepWriteSemantics.TAIL_REFRESH
                    }
                    if (isAuthoritativeSyncRollback && syncTotalLengthHint != null) {
                        bumpHistoryEpochVersion(cascadeId)
                        stepRangeCacheByCascadeId.update { prev ->
                            val cur = prev[cascadeId] ?: return@update prev
                            val trimmed = cur.filterKeys { idx -> idx < syncTotalLengthHint }
                            if (trimmed.size == cur.size) prev else prev + (cascadeId to trimmed)
                        }
                    }
                    val syncSource = if ((serverOnlyRemote.firstOrNull()?.stepIndex ?: 0) == 0) {
                        StepMergeSource.FULL_SNAPSHOT
                    } else {
                        StepMergeSource.TAIL_PAGE
                    }
                    val confirmedMerged = mergeServerPrefix(
                        existingConfirmed = confirmedBase,
                        incoming = serverOnlyRemote,
                        totalLengthHint = if (isAuthoritativeSyncRollback) syncTotalLengthHint else null,
                        writeSemantics = syncSemantics,
                        source = syncSource,
                        isSnapshotComplete = syncSource == StepMergeSource.FULL_SNAPSHOT,
                    )
                    confirmedServerStepsByCascadeId.update { it + (cascadeId to confirmedMerged) }
                    lastWriteSemanticsByCascadeId.update { it + (cascadeId to syncSemantics) }
                    lastReadSourceByCascadeId.update {
                        it + (cascadeId to when {
                            isAuthoritativeSyncRollback -> ChatStepReadSource.ROLLBACK_SYNC
                            forceRefresh -> ChatStepReadSource.PULL_TO_REFRESH
                            else -> ChatStepReadSource.INITIAL_OPEN_TAIL
                        })
                    }
                    val prefixMerged = mergeIncomingWithCachedPrefix(
                        existing = confirmedBase,
                        incoming = confirmedMerged,
                        preserveUnmatchedRecentSteers = !hasPendingOptimisticUserTurn(cascadeId) && !isAuthoritativeSyncRollback,
                        totalLengthHint = if (isAuthoritativeSyncRollback) syncTotalLengthHint else null,
                        steerSourceSteps = latestStored,
                        writeSemantics = syncSemantics,
                    )
                    val (settled, isSettled) = mergeAndSettleFailedSend(
                        cascadeId = cascadeId,
                        failed = existingFailedBeforeMerge,
                        evidence = { cachedRangeSteps(cascadeId).ifEmpty { confirmedServerSteps(cascadeId) } },
                    ) {
                        if (isAuthoritativeSyncRollback) {
                            prefixMerged
                        } else {
                            mergeRemoteStepsPreservingOptimisticTurn(
                                cascadeId = cascadeId,
                                remoteSteps = prefixMerged,
                                source = syncSource,
                            )
                        }
                    }
                    shouldClearFailed = isSettled
                    settled
                } else {
                    emptyList()
                }
                val confirmedExtentAdvanced = CascadeStep.coveredStepExtent(confirmedServerSteps(cascadeId)) >
                    CascadeStep.coveredStepExtent(confirmedBeforeSync)
                val remoteAdvanced = shouldClearFailed ||
                    (confirmedExtentAdvanced && (existingFailedBeforeMerge == null || existingFailedBeforeMerge.stepIndex <= 0 || CascadeStep.coveredStepExtent(confirmedServerSteps(cascadeId)) > existingFailedBeforeMerge.stepIndex + 1)) ||
                    (hasPendingOptimistic && !hasPendingOptimisticUserTurn(cascadeId) && confirmedExtentAdvanced)
                if (shouldClearFailed) {
                    failedSendsPendingDiskCleanup.update { it - cascadeId }
                    projectionStorage.removeFailedSend(cascadeId)
                }
                if (mergedSteps.isNotEmpty()) {
                    if (mergedSteps != latestStored) {
                        putSteps(cascadeId, mergedSteps)
                    }
                    val persistedSteps = _state.value.stepsByCascadeId[cascadeId].orEmpty().ifEmpty { mergedSteps }
                    if (persistedSteps != existingSteps) {
                        saveStepsToDisk(cascadeId, persistedSteps)
                    }
                    if (!isAwaitingUserTurn(cascadeId)) {
                        val confirmedExtentNow = CascadeStep.coveredStepExtent(confirmedServerSteps(cascadeId))
                        val nextMarker = SyncedTrajectoryMarker(
                            stepCount = maxOf(knownStepCount, confirmedExtentNow),
                            summaryUpdatedAtEpochMs = summaryUpdatedAtEpochMs,
                        )
                        syncedMarkersByCascadeId.update { it + (cascadeId to nextMarker) }
                    }
                }
                _state.update {
                    val nextFailedMap = if (shouldClearFailed) {
                        it.lastFailedSendByCascadeId - cascadeId
                    } else {
                        it.lastFailedSendByCascadeId
                    }
                    if (it.activeCascadeId == cascadeId && stepReads(cascadeId).isCurrent(generation)) {
                        val keepFailedSendError = !shouldClearFailed && nextFailedMap.containsKey(cascadeId)
                        val keepFailedApprovalError = !remoteAdvanced &&
                            it.stepLoadErrorText?.startsWith("Approval failed:") == true &&
                            mergedSteps.any { s -> s.isWaitingForUser }
                        val storedNow = it.stepsByCascadeId[cascadeId].orEmpty()
                        val hasRenderableNow = storedNow.any { s -> s.hasRenderableChatContent }
                        val stillWaitingForFirstVisibleStep = !hasRenderableNow &&
                            (isActiveSummary || hasActiveOrPendingSteps(storedNow))
                        val keepExistingFailedReadCard = preserveEmptyLoadError &&
                            !forceRefresh &&
                            !showLatestSyncIndicator &&
                            storedNow.isEmpty() &&
                            mergedSteps.isEmpty() &&
                            !it.stepLoadErrorText.isNullOrBlank() &&
                            !keepFailedSendError
                        val fallbackError = when {
                            keepFailedSendError || keepFailedApprovalError || keepExistingFailedReadCard -> it.stepLoadErrorText
                            mergedSteps.isEmpty() && knownStepCount > 0 && storedNow.isEmpty() && !isActiveSummary ->
                                NO_STEPS_ERROR_TEXT
                            else -> null
                        }
                        it.copy(
                            lastStepReadFailure = when {
                                keepExistingFailedReadCard -> it.lastStepReadFailure
                                fallbackError == NO_STEPS_ERROR_TEXT -> StepReadFailure(
                                    cascadeId = cascadeId,
                                    errorText = fallbackError,
                                    failure = SheetListFailure(
                                        SheetListFailure.Kind.OTHER,
                                        "0 of $knownStepCount steps",
                                    ),
                                )
                                else -> null
                            },
                            isLoadingSteps = if (keepExistingFailedReadCard) false else stillWaitingForFirstVisibleStep,
                            isSyncingLatestSteps = false,
                            stepLoadErrorText = fallbackError,
                            stepReadTimeoutSinceMs = null,
                            lastFailedSendByCascadeId = nextFailedMap,
                        )
                    } else if (shouldClearFailed && it.lastFailedSendByCascadeId != nextFailedMap) {
                        it.copy(lastFailedSendByCascadeId = nextFailedMap)
                    } else {
                        it
                    }
                }
                if (mergedSteps.isNotEmpty()) mergedSteps else remoteSteps
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            val isLocalHostOfflineError = !isCloud && isLocalHostOfflineSyncError(e)
            val isTransientTimeout = (e is AntigravityRpcError.HttpError && e.statusCode in setOf(408, 504)) ||
                (e.message?.lowercase()?.let { it.contains("timed out") || it.contains("timeout") } == true)
            val formatted = ProtocolCompatibilityEngine.formatUserFacingRpcError(e)
            val readFailure = SheetListFailure.from(e, activeClient.channel)?.let { StepReadFailure(cascadeId, formatted, it) }
            _state.update {
                if (it.activeCascadeId == cascadeId && stepReads(cascadeId).isCurrent(generation)) {
                    val existingForChat = it.stepsByCascadeId[cascadeId].orEmpty()
                    val hasServerSteps = existingForChat.any { s -> s.type != CortexStepType.USER_INPUT }
                    val keepFailedSendError = it.lastFailedSendByCascadeId.containsKey(cascadeId) && !it.stepLoadErrorText.isNullOrBlank()
                    val summaryExpectsUpdates = isActiveSummary ||
                        knownStepCount > CascadeStep.coveredStepExtent(existingForChat)
                    val stepsExpectUpdates = CascadeStep.hasUnansweredLatestUserTurn(existingForChat) ||
                        CascadeStep.hasActiveTrailingStep(existingForChat) ||
                        it.pendingWaitingStepsFor(cascadeId).isNotEmpty()
                    val suppressPassiveTimeout = hasServerSteps && isTransientTimeout
                    val shouldSurfaceLoadError = !suppressPassiveTimeout && (
                        forceRefresh ||
                            showLatestSyncIndicator ||
                            !hasServerSteps ||
                            summaryExpectsUpdates ||
                            stepsExpectUpdates
                        )
                    val keepExistingFailedReadCard = preserveEmptyLoadError &&
                        !forceRefresh &&
                        !showLatestSyncIndicator &&
                        existingForChat.isEmpty() &&
                        !it.stepLoadErrorText.isNullOrBlank() &&
                        !keepFailedSendError
                    val nextErrorText = when {
                        keepFailedSendError || keepExistingFailedReadCard || it.stepLoadErrorText?.startsWith("Approval failed:") == true ->
                            it.stepLoadErrorText
                        suppressPassiveTimeout -> it.stepLoadErrorText
                        hasServerSteps && isLocalHostOfflineError -> null
                        shouldSurfaceLoadError -> formatted
                        else -> it.stepLoadErrorText
                    }
                    it.copy(
                        isLoadingSteps = false,
                        isSyncingLatestSteps = false,
                        stepLoadErrorText = nextErrorText,
                        lastStepReadFailure = if (keepExistingFailedReadCard) it.lastStepReadFailure else (readFailure ?: it.lastStepReadFailure),
                        stepReadTimeoutSinceMs = if (suppressPassiveTimeout) it.stepReadTimeoutSinceMs ?: currentTimeMillis() else null,
                    )
                } else {
                    it
                }
            }
            throw e
        }
    }

    @Throws(Throwable::class)
    public suspend fun startConversation(
        client: AntigravityKmpRpcClient,
        workspaceUri: String,
        initialPrompt: String = "",
        modelId: String = "MODEL_PLACEHOLDER_M37",
        cloudProjectId: String? = null,
        isCloud: Boolean = false,
        instanceUuidOverride: String? = null,
        localProjectId: String? = null,
    ): String {
        val cascadeId = client.startCascade(
            workspaceUri = workspaceUri,
            initialPrompt = initialPrompt,
            modelId = modelId,
            cloudProjectId = cloudProjectId,
            isCloud = isCloud,
            instanceUuidOverride = instanceUuidOverride,
            localProjectId = localProjectId,
        )
        _state.update { prev ->
            prev.copy(
                activeCascadeId = cascadeId,
                stepsByCascadeId = prev.stepsByCascadeId + (cascadeId to prev.stepsByCascadeId[cascadeId].orEmpty()),
            )
        }
        return cascadeId
    }

    @Throws(Throwable::class)
    public suspend fun sendMessage(
        client: AntigravityKmpRpcClient?,
        cascadeId: String,
        message: String,
        workspaceUri: String = "",
        attachments: List<ComposerAttachmentChip> = emptyList(),
        modelId: String = "MODEL_PLACEHOLDER_M37",
        effort: ThinkingEffortLevel = ThinkingEffortLevel.HIGH,
        mode: CascadeExecutionMode = CascadeExecutionMode.PLANNING,
        agentPersona: String = "Default",
        isCloud: Boolean = false,
        cloudProjectId: String? = null,
        localProjectId: String? = null,
        permissionPreset: AgentPermissionPreset? = null,
        instanceUuidOverride: String? = null,
        isDeviceNetworkReachable: Boolean = true,
        isOptimisticDraft: Boolean = false,
        isVerificationMode: Boolean = this.isVerificationMode,
        isModelAlias: Boolean = false,
        knownStepCount: Int = 0,
        deliveryStrategy: MessageDeliveryStrategy = MessageDeliveryStrategy.UNSPECIFIED,
        preserveDraftInput: Boolean = false,
        onCascadeIdAllocated: ((oldId: String, newId: String) -> Unit)? = null,
        onInFlightSendReadyForStream: ((String) -> Unit)? = null,
        clientMessageId: String? = null,
        createWorktreeBaseBranch: String? = null,
        onWorktreeCreated: ((CreateWorktreeResult) -> Unit)? = null,
        draftPermissionOverrideToSync: AgentPermissionPreset? = null,
        knownSlashCommands: List<SlashCommandItem> = emptyList(),
        draftParts: List<ComposerDraftPart> = emptyList(),
    ): SendMessageOutcome = sendMessageWithDeferredClient(
        client = client,
        cascadeId = cascadeId,
        message = message,
        workspaceUri = workspaceUri,
        attachments = attachments,
        modelId = modelId,
        effort = effort,
        mode = mode,
        agentPersona = agentPersona,
        isCloud = isCloud,
        cloudProjectId = cloudProjectId,
        localProjectId = localProjectId,
        permissionPreset = permissionPreset,
        instanceUuidOverride = instanceUuidOverride,
        isDeviceNetworkReachable = isDeviceNetworkReachable,
        isOptimisticDraft = isOptimisticDraft,
        isVerificationMode = isVerificationMode,
        isModelAlias = isModelAlias,
        knownStepCount = knownStepCount,
        deliveryStrategy = deliveryStrategy,
        preserveDraftInput = preserveDraftInput,
        onCascadeIdAllocated = onCascadeIdAllocated,
        onInFlightSendReadyForStream = onInFlightSendReadyForStream,
        clientMessageId = clientMessageId,
        createWorktreeBaseBranch = createWorktreeBaseBranch,
        onWorktreeCreated = onWorktreeCreated,
        draftPermissionOverrideToSync = draftPermissionOverrideToSync,
        knownSlashCommands = knownSlashCommands,
        draftParts = draftParts,
    )

    @Throws(Throwable::class)
    internal suspend fun sendMessageWithDeferredClient(
        client: AntigravityKmpRpcClient?,
        cascadeId: String,
        message: String,
        workspaceUri: String = "",
        attachments: List<ComposerAttachmentChip> = emptyList(),
        modelId: String = "MODEL_PLACEHOLDER_M37",
        effort: ThinkingEffortLevel = ThinkingEffortLevel.HIGH,
        mode: CascadeExecutionMode = CascadeExecutionMode.PLANNING,
        agentPersona: String = "Default",
        isCloud: Boolean = false,
        cloudProjectId: String? = null,
        localProjectId: String? = null,
        permissionPreset: AgentPermissionPreset? = null,
        instanceUuidOverride: String? = null,
        isDeviceNetworkReachable: Boolean = true,
        isOptimisticDraft: Boolean = false,
        isVerificationMode: Boolean = this.isVerificationMode,
        isModelAlias: Boolean = false,
        knownStepCount: Int = 0,
        deliveryStrategy: MessageDeliveryStrategy = MessageDeliveryStrategy.UNSPECIFIED,
        preserveDraftInput: Boolean = false,
        onCascadeIdAllocated: ((oldId: String, newId: String) -> Unit)? = null,
        onInFlightSendReadyForStream: ((String) -> Unit)? = null,
        clientMessageId: String? = null,
        createWorktreeBaseBranch: String? = null,
        onWorktreeCreated: ((CreateWorktreeResult) -> Unit)? = null,
        draftPermissionOverrideToSync: AgentPermissionPreset? = null,
        knownSlashCommands: List<SlashCommandItem> = emptyList(),
        draftParts: List<ComposerDraftPart> = emptyList(),
        resolveClient: (suspend () -> AntigravityKmpRpcClient?)? = null,
        isDeviceNetworkReachableProvider: (() -> Boolean)? = null,
        onBeforeNetworkDispatch: (suspend () -> Unit)? = null,
        findMissingSkill: (suspend () -> String?)? = null,
        retryOf: FailedSendRequest? = null,
    ): SendMessageOutcome {
        val trimmed = message.trim()
        if (trimmed.isEmpty() && attachments.isEmpty() && draftParts.isEmpty()) {
            return SendMessageOutcome(cascadeId, dispatchedLive = false, queuedInOutbox = false)
        }
        val pastedTexts = attachments.mapNotNull { it.decodedPromptTextItem() }
        val assembledPrompt = LongText.assemblePrompt(typedText = trimmed, pastedTexts = pastedTexts)
        val effectiveMessage = when {
            assembledPrompt.hasPastedTexts -> assembledPrompt.fullPromptText
            trimmed.isNotEmpty() -> trimmed
            draftParts.isNotEmpty() -> ComposerDraft.of(draftParts).plainText.trim()
            else -> filesOnlyPrompt(attachments)
        }
        val wireMessageText = if (assembledPrompt.hasPastedTexts) assembledPrompt.typedText else effectiveMessage
        val optimisticUserInputItems = when {
            draftParts.isNotEmpty() -> {
                val pastedItems = if (assembledPrompt.hasPastedTexts) {
                    assembledPrompt.pastedTextItems.map { dev.antigravity.shared.model.UserInputItem.text(it) }
                } else {
                    emptyList()
                }
                pastedItems + ComposerDraft.of(draftParts).trimmedForSend().toUserInputItems()
            }
            assembledPrompt.hasPastedTexts -> assembledPrompt.orderedTextItems
            else -> emptyList()
        }

        var targetCascadeId = cascadeId.ifBlank { _state.value.activeCascadeId }
        // The iOS app retries through a normal send that carries the ID of the failed message.
        val retriedFailure = _state.value.lastFailedSendByCascadeId[targetCascadeId]?.takeIf {
            !clientMessageId.isNullOrBlank() && it.clientMessageId?.trim() == clientMessageId.trim()
        }
        if (retryOf == null && retriedFailure?.mayBeOnHost(targetCascadeId) == true) {
            retryLastFailedSend(
                client = client ?: resolveClient?.invoke(),
                cascadeId = targetCascadeId,
                isDeviceNetworkReachable = isDeviceNetworkReachableProvider?.invoke() ?: isDeviceNetworkReachable,
                isVerificationMode = isVerificationMode,
                onInFlightSendReadyForStream = onInFlightSendReadyForStream,
            )?.let { return it }
        }
        invalidateFreshness(targetCascadeId)
        val retried = retryOf ?: retriedFailure
        val isRetry = retried != null
        val mayHaveArrived = retried?.mayBeOnHost(targetCascadeId) == true
        retriedFailure?.let { removeFailedBubble(targetCascadeId, it) }
        val existingSteps = _state.value.stepsByCascadeId[targetCascadeId].orEmpty()
        val confirmedSteps = confirmedServerSteps(targetCascadeId)
        if (confirmedSteps.isNotEmpty() && !confirmedServerStepsByCascadeId.value.containsKey(targetCascadeId)) {
            confirmedServerStepsByCascadeId.update { it + (targetCascadeId to confirmedSteps) }
        }
        val hasNoPriorServerTurns = if (confirmedSteps.isEmpty()) {
            knownStepCount <= 0
        } else {
            confirmedSteps.all { it.type == CortexStepType.USER_INPUT } && knownStepCount <= confirmedSteps.size
        }
        val confirmedMaxIndex = confirmedSteps.maxOfOrNull { it.stepIndex } ?: -1
        val preExistingUserStepIndices = confirmedSteps
            .filter { it.type == CortexStepType.USER_INPUT }
            .map { it.stepIndex }
            .toSet()
        val baselineMaxStepIndex = if (confirmedSteps.isNotEmpty()) {
            // Strictly use confirmed server steps so stale/inflated summary stepCount never pushes
            // baselineMaxStepIndex above the real server user step index.
            confirmedMaxIndex
        } else {
            maxOf(-1, knownStepCount - 1)
        }
        val nextStepIndex = maxOf(
            baselineMaxStepIndex + 1,
            (existingSteps.maxOfOrNull { it.stepIndex } ?: -1) + 1,
        )
        val isOfflineVerification = client == null && resolveClient == null && isVerificationMode
        val nowMs = currentTimeMillis()
        val optimisticMedia = attachments.mapIndexedNotNull { idx, chip ->
            StepMediaAttachment.fromComposerChip(chip, idx)
        }
        val resolvedClientMessageId = clientMessageId?.trim()?.takeIf { it.isNotEmpty() }
            ?: "msg-${nowMs}-${Random.nextInt(100_000, 999_999)}"
        if (!isOfflineVerification && targetCascadeId.isNotEmpty()) {
            if (isClientMessageConfirmed(resolvedClientMessageId, targetCascadeId)) {
                messageDeliveryDiagnostics.recordRetrySuppressed(
                    clientMessageId = resolvedClientMessageId,
                    cascadeId = targetCascadeId,
                    reason = "already_confirmed",
                    nowMs = nowMs,
                )
                return SendMessageOutcome(
                    resolvedCascadeId = targetCascadeId,
                    dispatchedLive = true,
                    queuedInOutbox = false,
                )
            }
            val alreadyInFlight = !tryClaimInFlightClientMessageId(resolvedClientMessageId)
            if (alreadyInFlight) {
                messageDeliveryDiagnostics.recordRetrySuppressed(
                    clientMessageId = resolvedClientMessageId,
                    cascadeId = targetCascadeId,
                    reason = "already_in_flight",
                    nowMs = nowMs,
                )
                messageDeliveryDiagnostics.recordAnomaly(
                    kind = MessageDeliveryAnomalyKind.CONCURRENT_SEND_SAME_ID,
                    cascadeId = targetCascadeId,
                    clientMessageId = resolvedClientMessageId,
                    detail = "send_message",
                    nowMs = nowMs,
                )
                return SendMessageOutcome(
                    resolvedCascadeId = targetCascadeId,
                    dispatchedLive = false,
                    queuedInOutbox = false,
                    errorMessage = AppNotes.MESSAGE_ON_ITS_WAY,
                )
            }
        }
        val normalizedPrompt = normalizeOptimisticPrompt(effectiveMessage)
        val isLiveOptimistic = !isOfflineVerification && targetCascadeId.isNotEmpty()
        val optimisticStep = CascadeStep(
            cascadeId = targetCascadeId,
            stepIndex = nextStepIndex,
            type = CortexStepType.USER_INPUT,
            status = CortexStepStatus.DONE,
            createdAtEpochMs = nowMs,
            userInput = effectiveMessage,
            userInputItems = optimisticUserInputItems,
            attachedMentions = attachments.filter { !it.isPastedText }.map { it.label },
            attachedMedia = optimisticMedia,
            isQueuedInOutbox = !isOfflineVerification && (!isDeviceNetworkReachable || (client == null && resolveClient == null)),
            deliveryStrategy = deliveryStrategy,
            recordedExecutionMode = mode,
            recordedModelId = modelId,
            clientMessageId = resolvedClientMessageId,
            localDisplayId = resolvedClientMessageId,
            isOptimisticLocal = isLiveOptimistic,
        )
        if (isLiveOptimistic) {
            val expiryMs = if (deliveryStrategy.isSteer) 300_000L else 90_000L
            val sendSeq = allocateSendSequence()
            val identity = MessageIdentity(
                clientMessageId = resolvedClientMessageId,
                accountScope = activeAccountScopeKey.value,
                hostId = hostScopeByCascadeId.value[targetCascadeId].orEmpty(),
                cascadeId = targetCascadeId,
                createdAtMs = nowMs,
                sendSequence = sendSeq,
                localDisplayId = resolvedClientMessageId,
            )
            val pendingTurn = PendingMessageRecord(
                identity = identity,
                baselineMaxStepIndex = baselineMaxStepIndex,
                preExistingUserStepIndices = preExistingUserStepIndices,
                normalizedPrompt = normalizedPrompt,
                attachmentSignature = AttachmentMatchSignature.fromStep(optimisticStep),
                isBrandNewSession = isOptimisticDraft || isOptimisticLocalDraftId(targetCascadeId),
                deliveryState = if (optimisticStep.isQueuedInOutbox) SendDeliveryState.PENDING else SendDeliveryState.SENDING,
                step = optimisticStep,
                expiresAtEpochMs = nowMs + expiryMs,
                baselineMinLoadedStepIndex = confirmedSteps.minOfOrNull { it.stepIndex },
                baselineFromConfirmedSteps = confirmedSteps.isNotEmpty(),
            )
            pendingOptimisticTurnsByCascadeId.update { prev ->
                val list = prev[targetCascadeId].orEmpty()
                if (list.any { it.clientMessageId == resolvedClientMessageId }) {
                    messageDeliveryDiagnostics.recordAnomaly(
                        kind = MessageDeliveryAnomalyKind.DUPLICATE_CLIENT_MESSAGE_ID,
                        cascadeId = targetCascadeId,
                        clientMessageId = resolvedClientMessageId,
                        detail = "send_message_pending",
                        nowMs = nowMs,
                    )
                    prev
                } else {
                    prev + (targetCascadeId to (list + pendingTurn))
                }
            }
            messageDeliveryDiagnostics.recordCreate(
                clientMessageId = resolvedClientMessageId,
                cascadeId = targetCascadeId,
                attachmentsCount = attachments.size,
                baselineStepIndex = baselineMaxStepIndex,
                nowMs = nowMs,
            )
            messageDeliveryDiagnostics.recordOptimisticInsert(
                clientMessageId = resolvedClientMessageId,
                cascadeId = targetCascadeId,
                displayId = resolvedClientMessageId,
                nowMs = nowMs,
            )
            messageDeliveryDiagnostics.recordSendStart(
                clientMessageId = resolvedClientMessageId,
                cascadeId = targetCascadeId,
                attempt = 1,
                nowMs = nowMs,
            )
        }
        val initialCascadeId = targetCascadeId
        val hasExistingQueuedOutbox = existingSteps.any { it.isQueuedInOutbox }
        val hasMissingHistoricalPrefix = existingSteps.isEmpty() &&
            knownStepCount > 0 &&
            !isOptimisticDraft &&
            !isOptimisticLocalDraftId(targetCascadeId)
        val updatedSteps = existingSteps + optimisticStep
        putSteps(targetCascadeId, updatedSteps)
        val sentDraftKey = canonicalDraftKey(targetCascadeId)
        var postSendHome = ComposerDraft.EMPTY
        var postSendDrafts: Map<String, ComposerDraft> = emptyMap()
        var shouldPersistClearedDraft = false
        _state.update { prev ->
            val updatedDrafts = if (!preserveDraftInput && sentDraftKey.isNotEmpty() && sentDraftKey in prev.draftObjectsByCascadeId) {
                prev.draftObjectsByCascadeId - sentDraftKey
            } else {
                prev.draftObjectsByCascadeId
            }
            shouldPersistClearedDraft = updatedDrafts != prev.draftObjectsByCascadeId
            postSendHome = prev.homeDraft
            postSendDrafts = updatedDrafts
            val clearActiveDraft = !preserveDraftInput &&
                (prev.activeCascadeId.isEmpty() || canonicalDraftKey(prev.activeCascadeId) == sentDraftKey)
            val isTargetActive = prev.activeCascadeId == targetCascadeId
            prev.copy(
                draft = if (clearActiveDraft) ComposerDraft.EMPTY else prev.draft,
                draftObjectsByCascadeId = updatedDrafts,
                isLoadingSteps = if (isTargetActive && !hasMissingHistoricalPrefix) false else prev.isLoadingSteps,
                isSyncingLatestSteps = if (isTargetActive) false else prev.isSyncingLatestSteps,
                stepLoadErrorText = if (isTargetActive) null else prev.stepLoadErrorText,
                lastFailedSendByCascadeId = if (retriedFailure != null) {
                    prev.lastFailedSendByCascadeId - targetCascadeId
                } else {
                    prev.lastFailedSendByCascadeId
                },
                retryingOutboxByCascadeId = if (hasExistingQueuedOutbox) {
                    prev.retryingOutboxByCascadeId
                } else {
                    prev.retryingOutboxByCascadeId - targetCascadeId
                },
            )
        }
        // Synchronously enqueue onto this conversation's per-cascade FIFO send chain BEFORE the first
        // suspension point so a fast text-only follow-up can never overtake an earlier multi-image upload.
        var previousSendTurn: CompletableDeferred<Unit>? = null
        var sendChainKey = ""
        val mySendTurn = CompletableDeferred<Unit>()
        val myFlight = if (initialCascadeId.isNotEmpty()) {
            SendFlightEntry(
                turn = mySendTurn,
                job = currentCoroutineContext()[Job],
                initialCascadeId = initialCascadeId,
                clientMessageId = resolvedClientMessageId,
                stepIndex = nextStepIndex,
                message = wireMessageText,
                attachments = attachments,
                draftParts = draftParts,
            )
        } else {
            null
        }
        if (initialCascadeId.isNotEmpty() && myFlight != null) {
            val updatedSnap = sendChainState.updateAndGet { prev ->
                val resolvedKey = resolveSendChainKey(prev.aliasByCascadeId, initialCascadeId)
                sendChainKey = resolvedKey
                previousSendTurn = prev.tailByKey[resolvedKey]
                val nextFlights = prev.activeFlightsByKey[resolvedKey].orEmpty() + myFlight
                prev.copy(
                    tailByKey = prev.tailByKey + (resolvedKey to mySendTurn),
                    activeCountByKey = prev.activeCountByKey + (resolvedKey to nextFlights.size),
                    activeFlightsByKey = prev.activeFlightsByKey + (resolvedKey to nextFlights),
                )
            }
            syncObservedInFlightSendCascadeIds(updatedSnap)
        }
        return try {
        withContext(workDispatcher) {
            onBeforeNetworkDispatch?.invoke()
            if (retriedFailure != null) projectionStorage.removeFailedSend(targetCascadeId)
            if (shouldPersistClearedDraft && !isVerificationMode) {
                persistDraftsImmediately(homeDraft = postSendHome, conversationDrafts = postSendDrafts)
            }
            // NOTE: #246's synchronous projectionStorage.saveSteps(...) here is intentionally
            // dropped. Every send path below persists the optimistic steps itself — the offline
            // verification return, the outbox/offline return, and (for the live path) the
            // concurrent preSendPersistJob — so a blocking pre-send write would only re-introduce
            // the disk-serialization latency this change removes.
            // When sending while history is still loading (no steps in memory yet but the server
            // reports earlier steps), none of those paths may persist the optimistic-only list:
            // it would later hydrate as the whole conversation and hide the historical prefix.
            if (isOfflineVerification) {
                if (!hasMissingHistoricalPrefix) {
                    projectionStorage.saveSteps(targetCascadeId, updatedSteps)
                }
                return@withContext SendMessageOutcome(targetCascadeId, dispatchedLive = false, queuedInOutbox = false)
            }

            // Wait strictly for any earlier in-flight send on this conversation (including across
            // optimistic draft -> real server UUID migration) before resolving cascadeId or hitting the wire.
            previousSendTurn?.await()

            var effectiveIsOptimisticDraft = isOptimisticDraft
            if (targetCascadeId.isNotEmpty() && (isOptimisticLocalDraftId(targetCascadeId) || effectiveIsOptimisticDraft)) {
                val migratedAfterWait = outboxMutex.withLock { migratedDraftCascadeIds[targetCascadeId] }
                if (!migratedAfterWait.isNullOrEmpty() && migratedAfterWait != targetCascadeId) {
                    val previousId = targetCascadeId
                    aliasSendChain(previousId, migratedAfterWait)
                    migrateLocalSteps(previousId, migratedAfterWait)
                    targetCascadeId = migratedAfterWait
                    effectiveIsOptimisticDraft = false
                    onCascadeIdAllocated?.invoke(previousId, migratedAfterWait)
                }
            }

            suspend fun enqueue(entry: DurableOutboxEntry) =
                if (isRetry) projectionStorage.enqueueOutboxFirst(entry) else projectionStorage.enqueueOutbox(entry)

            val resolvedClient = client ?: resolveClient?.invoke()
            val effectiveNetworkReachable = isDeviceNetworkReachableProvider?.invoke() ?: isDeviceNetworkReachable
            val attemptingOnlineNow = resolvedClient != null && effectiveNetworkReachable
            var currentOutboxEntry = DurableOutboxEntry(
                id = "outbox-${currentTimeMillis()}-${Random.nextInt(1000, 9999)}",
                cascadeId = targetCascadeId,
                kind = OutboxPayloadKind.USER_MESSAGE,
                messageText = wireMessageText,
                stepIndex = nextStepIndex,
                workspaceUri = workspaceUri,
                attachments = attachments,
                isCloud = isCloud,
                cloudProjectId = cloudProjectId,
                localProjectId = if (isCloud) null else localProjectId,
                permissionPreset = permissionPreset,
                instanceUuidOverride = instanceUuidOverride,
                isOptimisticDraft = effectiveIsOptimisticDraft || targetCascadeId.isEmpty() ||
                    isOptimisticLocalDraftId(targetCascadeId),
                agentPersona = agentPersona,
                deliveryStrategy = deliveryStrategy,
                retryCount = 0,
                nextRetryAtEpochMs = nowMs + OutboxRetryPolicy.jitteredBackoffDelayMs(0, delays = outboxBackoffDelaysMs),
                modelId = modelId,
                effort = effort,
                mode = mode,
                isModelAlias = isModelAlias,
                knownStepCount = knownStepCount,
                clientMessageId = resolvedClientMessageId,
                // An unconfirmed message has to be looked up from the position where it was first sent.
                baselineMaxStepIndex = if (mayHaveArrived && retried != null) {
                    retried.earliestStepIndex - 1
                } else {
                    baselineMaxStepIndex
                },
                wasDispatchedOnline = attemptingOnlineNow || mayHaveArrived,
                draftParts = draftParts,
            )
            if (resolvedClient == null || !effectiveNetworkReachable) {
                val offlineReason = if (!effectiveNetworkReachable) "No internet connection" else "Host is offline"
                currentOutboxEntry = currentOutboxEntry.copy(lastErrorMessage = offlineReason)
                if (!optimisticStep.isQueuedInOutbox) {
                    markStepQueued(
                        cascadeId = targetCascadeId,
                        stepIndex = nextStepIndex,
                        queued = true,
                        persistToDisk = !hasMissingHistoricalPrefix,
                    )
                } else if (!hasMissingHistoricalPrefix) {
                    projectionStorage.saveSteps(targetCascadeId, updatedSteps)
                }
                enqueue(currentOutboxEntry)
                updateRetryingOutboxStatus(
                    OutboxRetryStatus(
                        cascadeId = targetCascadeId,
                        stepIndex = nextStepIndex,
                        attemptCount = 0,
                        maxAttempts = OutboxRetryPolicy.MAX_AUTO_RETRIES,
                        nextRetryAtEpochMs = currentOutboxEntry.nextRetryAtEpochMs,
                        isRetryingNow = false,
                        lastErrorMessage = offlineReason,
                    )
                )
                refreshOutboxCount()
                return@withContext SendMessageOutcome(
                    resolvedCascadeId = targetCascadeId,
                    dispatchedLive = false,
                    queuedInOutbox = true,
                    errorMessage = offlineReason,
                    hostOfflineDetected = effectiveNetworkReachable && resolvedClient == null,
                )
            }

            // Never let a newer message leapfrog an earlier unsent message sitting in the Durable Outbox
            // for the same conversation (e.g., an earlier multi-image upload awaiting outbox retry).
            // A retried message is the earlier one, so it does not wait for the ones that waited for it.
            val hasEarlierPendingOutboxForCascade = !isRetry && projectionStorage.loadPendingOutbox().any { pendingEntry ->
                pendingEntry.kind == OutboxPayloadKind.USER_MESSAGE &&
                    pendingEntry.id != currentOutboxEntry.id &&
                    matchesSendChain(pendingEntry.cascadeId, initialCascadeId, targetCascadeId, sendChainKey)
            }
            if (hasEarlierPendingOutboxForCascade) {
                val waitingReason = "Waiting for earlier message to send"
                currentOutboxEntry = currentOutboxEntry.copy(
                    lastErrorMessage = waitingReason,
                    wasDispatchedOnline = false,
                )
                markStepQueued(
                    cascadeId = targetCascadeId,
                    stepIndex = nextStepIndex,
                    queued = true,
                    persistToDisk = !hasMissingHistoricalPrefix,
                )
                enqueue(currentOutboxEntry)
                if (!_state.value.retryingOutboxByCascadeId.containsKey(targetCascadeId)) {
                    updateRetryingOutboxStatus(
                        OutboxRetryStatus(
                            cascadeId = targetCascadeId,
                            stepIndex = nextStepIndex,
                            attemptCount = 0,
                            maxAttempts = OutboxRetryPolicy.MAX_AUTO_RETRIES,
                            nextRetryAtEpochMs = currentOutboxEntry.nextRetryAtEpochMs,
                            isRetryingNow = false,
                            lastErrorMessage = waitingReason,
                        )
                    )
                }
                refreshOutboxCount()
                return@withContext SendMessageOutcome(
                    resolvedCascadeId = targetCascadeId,
                    dispatchedLive = false,
                    queuedInOutbox = true,
                    errorMessage = waitingReason,
                    hostOfflineDetected = false,
                )
            }

            val initialTargetCascadeId = targetCascadeId
            val initialOutboxEntry = currentOutboxEntry
            val latestStepsForPersist = _state.value.stepsByCascadeId[initialTargetCascadeId] ?: updatedSteps
            outboxMutex.withLock { inFlightOutboxIds.add(initialOutboxEntry.id) }

            coroutineScope {
            // Run optimistic step + durable outbox persistence concurrently with live RPC dispatch
            // so disk serialization/I/O never delays sending the message over the wire.
            val preSendPersistJob = launch {
                if (!hasMissingHistoricalPrefix) {
                    projectionStorage.saveSteps(initialTargetCascadeId, latestStepsForPersist)
                }
                enqueue(initialOutboxEntry)
                refreshOutboxCount()
            }
            var didCallStartCascade = false
            var didAllocateServerCascade = false
            var directCloudAtomicSent = false
            try {
            findMissingSkill?.invoke()?.let { throw MissingSkillException(it) }
            if (targetCascadeId.isEmpty() || effectiveIsOptimisticDraft) {
                val draftKey = targetCascadeId.takeIf { it.isNotEmpty() && (isOptimisticLocalDraftId(it) || effectiveIsOptimisticDraft) }
                var ownedStartDeferred: CompletableDeferred<String?>? = null
                var reusedMigratedId: String? = null
                if (draftKey != null) {
                    while (true) {
                        val (existingMigrated, existingInFlight) = outboxMutex.withLock {
                            val migrated = migratedDraftCascadeIds[draftKey]
                            if (migrated != null) {
                                migrated to null
                            } else {
                                val inFlight = inFlightDraftStartDeferreds[draftKey]
                                if (inFlight != null) {
                                    null to inFlight
                                } else {
                                    val created = CompletableDeferred<String?>()
                                    inFlightDraftStartDeferreds[draftKey] = created
                                    ownedStartDeferred = created
                                    null to null
                                }
                            }
                        }
                        if (existingMigrated != null) {
                            reusedMigratedId = existingMigrated
                            break
                        }
                        if (existingInFlight != null) {
                            val awaited = existingInFlight.await()
                            if (!awaited.isNullOrEmpty()) {
                                reusedMigratedId = awaited
                                break
                            }
                            continue
                        }
                        break
                    }
                }
                if (!reusedMigratedId.isNullOrEmpty()) {
                    val createdId = reusedMigratedId!!
                    didAllocateServerCascade = true
                    if (createdId != targetCascadeId) {
                        preSendPersistJob.join()
                        val previousId = targetCascadeId
                        aliasSendChain(previousId, createdId)
                        migrateLocalSteps(previousId, createdId)
                        targetCascadeId = createdId
                        projectionStorage.removeOutbox(currentOutboxEntry.id)
                        currentOutboxEntry = currentOutboxEntry.copy(
                            cascadeId = createdId,
                            isOptimisticDraft = false,
                        )
                        enqueue(currentOutboxEntry)
                        onCascadeIdAllocated?.invoke(previousId, createdId)
                    }
                } else {
                    var allocatedForDeferred: String? = null
                    try {
                        didCallStartCascade = true
                        val atomicCreatedId = if (isCloud) {
                            resolvedClient.tryStartAndSendDirectCloudCascade(
                                workspaceUri = workspaceUri,
                                message = wireMessageText,
                                attachments = attachments,
                                modelId = modelId,
                                permissionPreset = permissionPreset,
                                cloudProjectId = cloudProjectId,
                                isModelAlias = isModelAlias,
                            )
                        } else {
                            null
                        }
                        val createdId = if (!atomicCreatedId.isNullOrEmpty()) {
                            directCloudAtomicSent = true
                            atomicCreatedId
                        } else {
                            var startWorkspaceUri = workspaceUri
                            var startLocalProjectId = if (isCloud) null else localProjectId
                            val wtBranch = createWorktreeBaseBranch?.trim()?.takeIf { it.isNotEmpty() }
                            if (!isCloud && wtBranch != null && workspaceUri.isNotBlank()) {
                                val createdWorktree = resolvedClient.createWorktree(
                                    repoUri = workspaceUri,
                                    baseBranchName = wtBranch,
                                    promptText = effectiveMessage,
                                    instanceUuidOverride = instanceUuidOverride,
                                )
                                startWorkspaceUri = createdWorktree.worktreeDirUri
                                startLocalProjectId = null
                                onWorktreeCreated?.invoke(createdWorktree)
                            }
                            resolvedClient.startCascade(
                                workspaceUri = startWorkspaceUri,
                                initialPrompt = "",
                                modelId = modelId,
                                cloudProjectId = cloudProjectId,
                                isCloud = isCloud,
                                instanceUuidOverride = instanceUuidOverride,
                                localProjectId = startLocalProjectId,
                            )
                        }
                        if (createdId.isNotEmpty()) {
                            didAllocateServerCascade = true
                            allocatedForDeferred = createdId
                            if (draftKey != null) {
                                outboxMutex.withLock {
                                    if (migratedDraftCascadeIds.size >= 128) {
                                        migratedDraftCascadeIds.keys.firstOrNull()?.let { migratedDraftCascadeIds.remove(it) }
                                    }
                                    migratedDraftCascadeIds[draftKey] = createdId
                                }
                            }
                        }
                        if (createdId.isNotEmpty() && createdId != targetCascadeId) {
                            preSendPersistJob.join()
                            val previousId = targetCascadeId
                            aliasSendChain(previousId, createdId)
                            migrateLocalSteps(previousId, createdId)
                            targetCascadeId = createdId
                            projectionStorage.removeOutbox(currentOutboxEntry.id)
                            currentOutboxEntry = currentOutboxEntry.copy(
                                cascadeId = createdId,
                                isOptimisticDraft = false,
                            )
                            enqueue(currentOutboxEntry)
                            onCascadeIdAllocated?.invoke(previousId, createdId)
                        }
                    } finally {
                        if (draftKey != null && ownedStartDeferred != null) {
                            withContext(NonCancellable) {
                                outboxMutex.withLock {
                                    if (inFlightDraftStartDeferreds[draftKey] === ownedStartDeferred) {
                                        inFlightDraftStartDeferreds.remove(draftKey)
                                    }
                                }
                                ownedStartDeferred?.complete(allocatedForDeferred)
                            }
                        }
                    }
                }
            }

            var didSyncDraftPermissionBeforeSend = false
            suspend fun syncDraftPermissionBeforeSend(cid: String) {
                if (draftPermissionOverrideToSync == null ||
                    didSyncDraftPermissionBeforeSend ||
                    isVerificationMode ||
                    directCloudAtomicSent ||
                    cid.isEmpty() ||
                    isOptimisticLocalDraftId(cid)
                ) {
                    return
                }
                try {
                    resolvedClient.setConversationPermissionPresetAnnotation(
                        cascadeId = cid,
                        preset = draftPermissionOverrideToSync,
                        instanceUuidOverride = instanceUuidOverride,
                    )
                    didSyncDraftPermissionBeforeSend = true
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    // Best-effort before first turn; coordinator retains post-send fallback + capability error handling.
                }
            }

            suspend fun dispatchSend(cid: String) = coroutineScope {
                val delayedStreamJob = if (onInFlightSendReadyForStream != null &&
                    cid.isNotEmpty() &&
                    !isOptimisticLocalDraftId(cid)
                ) {
                    launch {
                        delay(1_200L)
                        onInFlightSendReadyForStream.invoke(cid)
                    }
                } else {
                    null
                }
                val sendJob = launch {
                    resolvedClient.sendUserCascadeMessage(
                        cascadeId = cid,
                        message = wireMessageText,
                        attachments = attachments,
                        modelId = modelId,
                        effort = effort,
                        mode = mode,
                        agentPersona = agentPersona,
                        isCloud = isCloud,
                        permissionPreset = permissionPreset,
                        instanceUuidOverride = instanceUuidOverride,
                        isModelAlias = isModelAlias,
                        deliveryStrategy = deliveryStrategy,
                        clientMessageId = currentOutboxEntry.clientMessageId,
                        knownSlashCommands = knownSlashCommands,
                        draftParts = draftParts,
                    )
                }
                val confirmedByEcho = CompletableDeferred<Unit>()
                val confirmWatchJob = if (isLiveOptimistic && cid.isNotEmpty() && !isOptimisticLocalDraftId(cid)) {
                    launch {
                        if (isClientMessageConfirmed(resolvedClientMessageId, cid)) {
                            confirmedByEcho.complete(Unit)
                            sendJob.cancel()
                            return@launch
                        }
                        merge(
                            confirmedMappingsByCascadeId,
                            confirmedServerStepsByCascadeId,
                        ).first { isClientMessageConfirmed(resolvedClientMessageId, cid) }
                        confirmedByEcho.complete(Unit)
                        sendJob.cancel()
                    }
                } else {
                    null
                }
                try {
                    sendJob.join()
                    if (!confirmedByEcho.isCompleted && sendJob.isCancelled) {
                        currentCoroutineContext().ensureActive()
                    }
                } finally {
                    delayedStreamJob?.cancel()
                    confirmWatchJob?.cancel()
                }
            }

            if (!directCloudAtomicSent) {
                if (didAllocateServerCascade) {
                    syncDraftPermissionBeforeSend(targetCascadeId)
                }
                try {
                    dispatchSend(targetCascadeId)
                } catch (sendErr: CancellationException) {
                    throw sendErr
                } catch (sendErr: Throwable) {
                    if (!ProtocolCompatibilityEngine.isTrajectoryNotFoundError(sendErr)) {
                        throw sendErr
                    }
                    if (didCallStartCascade) {
                        // Brief settle delay in case the newly allocated cascade executor is still registering
                        delay(350L)
                        dispatchSend(targetCascadeId)
                    } else if (hasNoPriorServerTurns) {
                        // Conversation had 0 server-persisted assistant/tool turns (evicted empty draft or prior first-send
                        // failure): allocate a fresh server cascade transparently and deliver the user's message.
                        didCallStartCascade = true
                        val atomicFreshId = if (isCloud) {
                            resolvedClient.tryStartAndSendDirectCloudCascade(
                                workspaceUri = workspaceUri,
                                message = wireMessageText,
                                attachments = attachments,
                                modelId = modelId,
                                permissionPreset = permissionPreset,
                                cloudProjectId = cloudProjectId,
                                isModelAlias = isModelAlias,
                            )
                        } else {
                            null
                        }
                        val freshId = if (!atomicFreshId.isNullOrEmpty()) {
                            directCloudAtomicSent = true
                            atomicFreshId
                        } else {
                            resolvedClient.startCascade(
                                workspaceUri = workspaceUri,
                                initialPrompt = "",
                                modelId = modelId,
                                cloudProjectId = cloudProjectId,
                                isCloud = isCloud,
                                instanceUuidOverride = instanceUuidOverride,
                                localProjectId = if (isCloud) null else localProjectId,
                            )
                        }
                        if (freshId.isNotEmpty()) {
                            didAllocateServerCascade = true
                        }
                        if (freshId.isNotEmpty() && freshId != targetCascadeId) {
                            preSendPersistJob.join()
                            val previousId = targetCascadeId
                            aliasSendChain(previousId, freshId)
                            migrateLocalSteps(previousId, freshId)
                            targetCascadeId = freshId
                            projectionStorage.removeOutbox(currentOutboxEntry.id)
                            currentOutboxEntry = currentOutboxEntry.copy(
                                cascadeId = freshId,
                                isOptimisticDraft = false,
                            )
                            enqueue(currentOutboxEntry)
                            onCascadeIdAllocated?.invoke(previousId, freshId)
                        }
                        if (!directCloudAtomicSent) {
                            syncDraftPermissionBeforeSend(targetCascadeId)
                            dispatchSend(targetCascadeId)
                        }
                    } else {
                        throw sendErr
                    }
                }
            }

            preSendPersistJob.join()
            messageDeliveryDiagnostics.recordSendAccepted(
                clientMessageId = resolvedClientMessageId,
                cascadeId = targetCascadeId,
            )
            projectionStorage.removeOutbox(currentOutboxEntry.id)
            forgetFailureOf(currentOutboxEntry, targetCascadeId)
            markStepQueued(
                cascadeId = targetCascadeId,
                stepIndex = nextStepIndex,
                queued = false,
                persistToDisk = !hasMissingHistoricalPrefix,
            )
            _state.update { prev ->
                prev.copy(
                    stepLoadErrorText = if (prev.activeCascadeId == targetCascadeId) null else prev.stepLoadErrorText,
                    lastFailedSendByCascadeId =
                        prev.lastFailedSendByCascadeId.withoutFailureOf(currentOutboxEntry, targetCascadeId),
                    retryingOutboxByCascadeId = prev.retryingOutboxByCascadeId - targetCascadeId,
                )
            }
            refreshOutboxCount()
            SendMessageOutcome(
                resolvedCascadeId = targetCascadeId,
                dispatchedLive = true,
                queuedInOutbox = false,
                didSyncDraftPermissionBeforeSend = didSyncDraftPermissionBeforeSend,
            )
        } catch (e: CancellationException) {
            if (myFlight?.cancelledByUser == true || e is UserCancelledInFlightSendException) {
                withContext(NonCancellable) {
                    preSendPersistJob.cancel()
                    runCatching { preSendPersistJob.join() }
                    projectionStorage.removeOutbox(currentOutboxEntry.id)
                    refreshOutboxCount()
                    if (!hasMissingHistoricalPrefix && targetCascadeId.isNotEmpty()) {
                        val remaining = _state.value.stepsByCascadeId[targetCascadeId].orEmpty()
                        projectionStorage.saveSteps(targetCascadeId, remaining)
                    }
                }
            }
            throw e
        } catch (e: Throwable) {
            preSendPersistJob.join()
            if (isClientMessageConfirmed(resolvedClientMessageId, targetCascadeId) ||
                ((!didCallStartCascade || didAllocateServerCascade) &&
                    targetCascadeId.isNotEmpty() &&
                    !isOptimisticLocalDraftId(targetCascadeId) &&
                    hasConfirmedMatchingUserInput(
                        cascadeId = targetCascadeId,
                        baselineMaxStepIndex = baselineMaxStepIndex,
                        normalizedPrompt = normalizedPrompt,
                        clientMessageId = resolvedClientMessageId,
                    ))
            ) {
                messageDeliveryDiagnostics.recordSendAccepted(
                    clientMessageId = resolvedClientMessageId,
                    cascadeId = targetCascadeId,
                )
                projectionStorage.removeOutbox(currentOutboxEntry.id)
                markStepQueued(
                    cascadeId = targetCascadeId,
                    stepIndex = nextStepIndex,
                    queued = false,
                    persistToDisk = !hasMissingHistoricalPrefix,
                )
                refreshOutboxCount()
                _state.update { prev ->
                    prev.copy(
                        stepLoadErrorText = if (prev.activeCascadeId == targetCascadeId) null else prev.stepLoadErrorText,
                        lastFailedSendByCascadeId =
                            prev.lastFailedSendByCascadeId.withoutFailureOf(currentOutboxEntry, targetCascadeId),
                    )
                }
                return@coroutineScope SendMessageOutcome(targetCascadeId, dispatchedLive = true, queuedInOutbox = false)
            }
            val isInstanceUnregistered = ProtocolCompatibilityEngine.isInstanceNotRegisteredError(e)
            val isConfirmedLocalPreExecutionOffline = isInstanceUnregistered || isRefusedBeforeSending(e) ||
                e is MissingSkillException
            // P0-D: If the phone transitioned offline AFTER the request was already dispatched online
            // (`attemptingOnlineNow == true`), current offline status CANNOT prove the remote host
            // did not receive/execute the write. Treat post-dispatch network loss as Unknown rather
            // than silently auto-queuing a blind resend.
            val wasDispatchedAndLostNetworkMidFlight = attemptingOnlineNow &&
                !isConfirmedLocalPreExecutionOffline &&
                !effectiveNetworkReachable
            val isOffline = if (wasDispatchedAndLostNetworkMidFlight) {
                false
            } else if (isCloud && effectiveNetworkReachable) {
                false
            } else if (didCallStartCascade && !didAllocateServerCascade) {
                shouldQueueOptimisticDraftStartFailureInOutbox(
                    e = e,
                    isDeviceNetworkReachable = effectiveNetworkReachable,
                )
            } else {
                shouldQueueSendFailureInOutbox(e, isDeviceNetworkReachable = effectiveNetworkReachable)
            }
            val formattedError = ProtocolCompatibilityEngine.formatUserFacingSendError(e)
            val otherFailure = if (isOffline) {
                null
            } else {
                currentOutboxEntry.otherFailureIn(_state.value.lastFailedSendByCascadeId, targetCascadeId)
            }
            if (otherFailure != null) {
                val waiting = currentOutboxEntry.copy(
                    cascadeId = targetCascadeId,
                    isOptimisticDraft = (effectiveIsOptimisticDraft || isOptimisticLocalDraftId(targetCascadeId)) && !didAllocateServerCascade,
                    lastErrorMessage = formattedError,
                    wasDispatchedOnline = mayHaveArrived ||
                        (currentOutboxEntry.wasDispatchedOnline && !isConfirmedLocalPreExecutionOffline),
                )
                keepBehindOtherFailure(waiting, targetCascadeId)
                SendMessageOutcome(
                    resolvedCascadeId = targetCascadeId,
                    dispatchedLive = false,
                    queuedInOutbox = true,
                    errorMessage = formattedError,
                )
            } else if (isOffline) {
                val nextRetryMs = currentTimeMillis() + OutboxRetryPolicy.jitteredBackoffDelayMs(0, delays = outboxBackoffDelaysMs)
                currentOutboxEntry = currentOutboxEntry.copy(
                    cascadeId = targetCascadeId,
                    isOptimisticDraft = (effectiveIsOptimisticDraft || isOptimisticLocalDraftId(targetCascadeId)) && !didAllocateServerCascade,
                    nextRetryAtEpochMs = nextRetryMs,
                    lastErrorMessage = formattedError,
                    wasDispatchedOnline = mayHaveArrived ||
                        (currentOutboxEntry.wasDispatchedOnline && !isConfirmedLocalPreExecutionOffline),
                )
                projectionStorage.updateOutbox(currentOutboxEntry)
                markStepQueued(targetCascadeId, nextStepIndex, queued = true)
                updateRetryingOutboxStatus(
                    OutboxRetryStatus(
                        cascadeId = targetCascadeId,
                        stepIndex = nextStepIndex,
                        attemptCount = currentOutboxEntry.retryCount,
                        maxAttempts = OutboxRetryPolicy.MAX_AUTO_RETRIES,
                        nextRetryAtEpochMs = nextRetryMs,
                        isRetryingNow = false,
                        lastErrorMessage = formattedError,
                    )
                )
                refreshOutboxCount()
                SendMessageOutcome(
                    resolvedCascadeId = targetCascadeId,
                    dispatchedLive = false,
                    queuedInOutbox = true,
                    errorMessage = formattedError,
                    hostOfflineDetected = isInstanceUnregistered || isLocalHostOfflineSyncError(e),
                )
            } else {
                projectionStorage.removeOutbox(currentOutboxEntry.id)
                val deliveryOutcomeUnknown = wasDispatchedAndLostNetworkMidFlight ||
                    (attemptingOnlineNow && !isConfirmedLocalPreExecutionOffline &&
                        isAmbiguousMidFlightSendError(e, isDeviceNetworkReachable = effectiveNetworkReachable))
                val deliveryState = if (deliveryOutcomeUnknown) {
                    SendDeliveryState.UNKNOWN_PENDING_RECONCILIATION
                } else {
                    SendDeliveryState.FAILED
                }
                messageDeliveryDiagnostics.recordSendOutcome(
                    clientMessageId = resolvedClientMessageId,
                    cascadeId = targetCascadeId,
                    outcome = if (deliveryOutcomeUnknown) "unknown" else "failed",
                )
                markUndelivered(targetCascadeId, resolvedClientMessageId, deliveryState)
                val failedRequest = FailedSendRequest(
                    cascadeId = targetCascadeId,
                    stepIndex = nextStepIndex,
                    message = wireMessageText,
                    workspaceUri = workspaceUri,
                    attachments = attachments,
                    modelId = modelId,
                    effort = effort,
                    mode = mode,
                    agentPersona = agentPersona,
                    isCloud = isCloud,
                    cloudProjectId = cloudProjectId,
                    localProjectId = if (isCloud) null else localProjectId,
                    permissionPreset = permissionPreset,
                    instanceUuidOverride = instanceUuidOverride,
                    isOptimisticDraft = (effectiveIsOptimisticDraft || isOptimisticLocalDraftId(targetCascadeId)) && !didAllocateServerCascade,
                    isModelAlias = isModelAlias,
                    knownStepCount = knownStepCount,
                    deliveryStrategy = deliveryStrategy,
                    errorMessage = formattedError,
                    attemptCount = 0,
                    failedAtEpochMs = currentTimeMillis(),
                    clientMessageId = resolvedClientMessageId,
                    deliveryStateCode = deliveryState.wireValue,
                    baselineMaxStepIndex = currentOutboxEntry.baselineMaxStepIndex,
                    draftParts = draftParts,
                )
                projectionStorage.saveFailedSend(failedRequest)
                if (isLiveOptimistic) {
                    releaseInFlightClientMessageId(resolvedClientMessageId)
                }
                _state.update { prev ->
                    prev.copy(
                        stepLoadErrorText = formatSendBannerMessage(formattedError),
                        lastFailedSendByCascadeId = prev.lastFailedSendByCascadeId + (targetCascadeId to failedRequest),
                        retryingOutboxByCascadeId = prev.retryingOutboxByCascadeId - targetCascadeId,
                    )
                }
                refreshOutboxCount()
                SendMessageOutcome(
                    resolvedCascadeId = targetCascadeId,
                    dispatchedLive = false,
                    queuedInOutbox = false,
                    errorMessage = formattedError,
                    hostOfflineDetected = false,
                    deliveryOutcomeUnknown = deliveryOutcomeUnknown,
                )
            }
            } finally {
                withContext(NonCancellable) {
                    outboxMutex.withLock { inFlightOutboxIds.remove(currentOutboxEntry.id) }
                }
            }
        }
        }
        } finally {
            if (isLiveOptimistic) {
                releaseInFlightClientMessageId(resolvedClientMessageId)
            }
            releaseSendChainTurn(sendChainKey, mySendTurn, myFlight)
        }
    }

    @Throws(Throwable::class)
    public suspend fun retryLastFailedSend(
        client: AntigravityKmpRpcClient?,
        cascadeId: String,
        isDeviceNetworkReachable: Boolean = true,
        isVerificationMode: Boolean = this.isVerificationMode,
        onInFlightSendReadyForStream: ((String) -> Unit)? = null,
        findMissingSkill: (suspend (FailedSendRequest) -> String?)? = null,
    ): SendMessageOutcome? {
        val targetCascadeId = cascadeId.ifBlank { _state.value.activeCascadeId }
        val failed = _state.value.lastFailedSendByCascadeId[targetCascadeId] ?: return null
        // A second tap while the first one is still checking or sending could deliver the message twice.
        if (targetCascadeId in retriesInProgress.getAndUpdate { it + targetCascadeId }) {
            return SendMessageOutcome(
                resolvedCascadeId = targetCascadeId,
                dispatchedLive = false,
                queuedInOutbox = false,
                deliveryOutcomeUnknown = true,
                endedByDeliveryCheck = true,
            )
        }
        return try {
            checkAndRetry(
                client = client,
                targetCascadeId = targetCascadeId,
                failed = failed,
                isDeviceNetworkReachable = isDeviceNetworkReachable,
                isVerificationMode = isVerificationMode,
                onInFlightSendReadyForStream = onInFlightSendReadyForStream,
                findMissingSkill = findMissingSkill,
            )
        } finally {
            retriesInProgress.update { it - targetCascadeId }
        }
    }

    private suspend fun checkAndRetry(
        client: AntigravityKmpRpcClient?,
        targetCascadeId: String,
        failed: FailedSendRequest,
        isDeviceNetworkReachable: Boolean,
        isVerificationMode: Boolean,
        onInFlightSendReadyForStream: ((String) -> Unit)?,
        findMissingSkill: (suspend (FailedSendRequest) -> String?)?,
    ): SendMessageOutcome {
        // Reconcile ambiguous UNKNOWN sends before re-dispatching so we never duplicate an instruction
        // that Desktop already received and executed before the response dropped.
        val canAskHost = !isVerificationMode && isDeviceNetworkReachable
        // Sending goes on below only when the host turns out not to have the message.
        val isKnownAbsent = client != null && canAskHost && failed.mayBeOnHost(targetCascadeId)
        if (client != null && isKnownAbsent) {
            val finding = try {
                checkDelivery(client, targetCascadeId, failed)
            } catch (e: AntigravityRpcError.Unauthorized) {
                return keepUnconfirmed(targetCascadeId, ProtocolCompatibilityEngine.formatUserFacingSendError(e))
            }
            // It may have been deleted, or have shown up in the conversation, in the meantime.
            if (!isStillFailed(targetCascadeId, failed)) return nothingLeftToSend(targetCascadeId)
            when (finding.evidence) {
                // Never blindly re-send: the host may run the same instruction twice.
                DeliveryEvidence.UNCLEAR ->
                    return keepUnconfirmed(targetCascadeId, "${AppNotes.CHECKING_ARRIVAL} on server before retrying")
                DeliveryEvidence.ARRIVED -> return settleArrivedMessage(targetCascadeId, failed, finding.newestSteps)
                DeliveryEvidence.MISSING -> Unit
            }
        }
        removeFailedBubble(targetCascadeId, failed)
        projectionStorage.saveSteps(targetCascadeId, _state.value.stepsByCascadeId[targetCascadeId].orEmpty())
        projectionStorage.removeFailedSend(targetCascadeId)
        _state.update { prev ->
            prev.copy(
                stepLoadErrorText = if (prev.activeCascadeId == targetCascadeId) null else prev.stepLoadErrorText,
                lastFailedSendByCascadeId = prev.lastFailedSendByCascadeId - targetCascadeId,
                retryingOutboxByCascadeId = prev.retryingOutboxByCascadeId - targetCascadeId,
            )
        }
        return sendMessageWithDeferredClient(
            client = client,
            cascadeId = targetCascadeId,
            message = failed.message,
            workspaceUri = failed.workspaceUri,
            attachments = failed.attachments,
            modelId = failed.modelId,
            effort = failed.effort,
            draftParts = failed.draftParts,
            mode = failed.mode,
            agentPersona = failed.agentPersona,
            isCloud = failed.isCloud,
            cloudProjectId = failed.cloudProjectId,
            localProjectId = failed.localProjectId,
            permissionPreset = failed.permissionPreset,
            instanceUuidOverride = failed.instanceUuidOverride,
            isDeviceNetworkReachable = isDeviceNetworkReachable,
            isOptimisticDraft = failed.isOptimisticDraft,
            isVerificationMode = isVerificationMode,
            isModelAlias = failed.isModelAlias,
            knownStepCount = failed.knownStepCount,
            deliveryStrategy = failed.deliveryStrategy,
            preserveDraftInput = true,
            onInFlightSendReadyForStream = onInFlightSendReadyForStream,
            clientMessageId = failed.clientMessageId,
            findMissingSkill = findMissingSkill?.let { find -> { find(failed) } },
            retryOf = if (isKnownAbsent) failed.copy(deliveryStateCode = SendDeliveryState.FAILED.wireValue) else failed,
        )
    }

    /**
     * Automatically checks the skipped gap around an unconfirmed failed send (`UNKNOWN_PENDING_RECONCILIATION`)
     * when the host has already moved past `earliestStepIndex` (e.g., tail-only sync loaded steps 40..79 and
     * skipped step 0 where the user's message actually landed). Returns `true` if the failure was settled.
     *
     * Strictly zero-request when every step from `earliestStepIndex` to `extent` is already cached locally,
     * single-flight per conversation (shared with [retryLastFailedSend]), and bounded by [DeliveryCheck].
     */
    internal suspend fun reconcileUnconfirmedFailedSendIfNeeded(
        client: AntigravityKmpRpcClient?,
        cascadeId: String,
        knownStepCount: Int = 0,
        isDeviceNetworkReachable: Boolean = true,
        isVerificationMode: Boolean = this.isVerificationMode,
    ): Boolean {
        if (cascadeId.isBlank() || isVerificationMode) return false
        val failed = _state.value.lastFailedSendByCascadeId[cascadeId] ?: return false
        if (!failed.mayBeOnHost(cascadeId)) return false

        val cachedSteps = cachedRangeSteps(cascadeId).ifEmpty { confirmedServerSteps(cascadeId) }
        if (isFailedMessageOnHost(cascadeId, failed, cachedSteps)) {
            if (isStillFailed(cascadeId, failed)) {
                settleArrivedMessage(cascadeId, failed, emptyList())
                return true
            }
            return false
        }

        if (client == null || !isDeviceNetworkReachable) return false
        val extent = maxOf(knownStepCount, failed.knownStepCount, CascadeStep.coveredStepExtent(cachedSteps))
        if (DeliveryCheck.firstUncoveredGap(failed.earliestStepIndex, cachedSteps, extent) == null) {
            return false
        }

        val nowMs = currentTimeMillis()
        val dedupKey = "$cascadeId|${failed.clientMessageId.orEmpty()}|${failed.stepIndex}"
        val prevStamp = lastAutoDeliveryCheckByKey.value[dedupKey]
        if (prevStamp != null &&
            prevStamp.extent == extent &&
            prevStamp.coveredCount == cachedSteps.size &&
            (nowMs - prevStamp.atEpochMs) in 0L until AUTO_DELIVERY_CHECK_COOLDOWN_MS
        ) {
            return false
        }

        if (cascadeId in retriesInProgress.getAndUpdate { it + cascadeId }) {
            return false
        }
        lastAutoDeliveryCheckByKey.update { prev ->
            val trimmed = if (prev.size >= 64) prev.entries.drop(16).associate { it.key to it.value } else prev
            trimmed + (dedupKey to AutoDeliveryCheckStamp(nowMs, extent, cachedSteps.size))
        }
        return try {
            val finding = try {
                checkDelivery(client, cascadeId, failed)
            } catch (e: CancellationException) {
                throw e
            } catch (_: AntigravityRpcError.Unauthorized) {
                return false
            }
            if (!isStillFailed(cascadeId, failed)) return false
            if (finding.evidence == DeliveryEvidence.ARRIVED) {
                settleArrivedMessage(cascadeId, failed, finding.newestSteps)
                true
            } else {
                false
            }
        } finally {
            retriesInProgress.update { it - cascadeId }
        }
    }

    private suspend fun checkDelivery(
        client: AntigravityKmpRpcClient,
        cascadeId: String,
        failed: FailedSendRequest,
    ): DeliveryFinding {
        if (isClientMessageConfirmed(failed.clientMessageId, cascadeId)) return DeliveryFinding(DeliveryEvidence.ARRIVED)
        val confirmed = confirmedServerSteps(cascadeId)
        val prompt = normalizedFailedPrompt(failed)
        val check = DeliveryCheck(
            firstStepIndex = failed.earliestStepIndex,
            isMessage = { step ->
                step.type == CortexStepType.USER_INPUT &&
                    withoutOtherMessages(cascadeId, failed.clientMessageId, listOf(step)).isNotEmpty() &&
                    // A message without text can only be told by what was attached to it.
                    if (prompt.isEmpty()) step.attachedMedia.isNotEmpty() else optimisticPromptMatchesRemote(step.userInput, prompt)
            },
            readNewest = {
                readForDeliveryCheck {
                    client.fetchAllTrajectorySteps(
                        cascadeId = cascadeId,
                        knownStepCount = maxOf(
                            failed.knownStepCount,
                            CascadeStep.coveredStepExtent(confirmed),
                            failed.earliestStepIndex + 1,
                        ),
                        isCloud = failed.isCloud,
                        instanceUuidOverride = failed.instanceUuidOverride,
                        existingSteps = confirmed,
                        preferTailOnly = true,
                    )
                }
            },
            readPage = { page ->
                readForDeliveryCheck {
                    client.fetchBoundedHistoryPage(
                        cascadeId = cascadeId,
                        startIndex = page.startIndex,
                        endIndexExclusive = page.endIndexExclusive,
                        isCloud = failed.isCloud,
                        instanceUuidOverride = failed.instanceUuidOverride,
                        maxTransferMs = DELIVERY_READ_MAX_MS,
                    )
                }?.also { recordConfirmedStepsInRangeCache(cascadeId, it) }
            },
        )
        return check.run(cachedRangeSteps(cascadeId))
    }

    /** Null means that the host gave no answer. A read that is still delivering data on a slow link may go on. */
    private suspend fun readForDeliveryCheck(read: suspend () -> List<CascadeStep>): List<CascadeStep>? = try {
        withTransferTimeoutOrNull(DELIVERY_READ_TIMEOUT_MS, DELIVERY_READ_MAX_MS, read)
    } catch (e: CancellationException) {
        throw e
    } catch (e: AntigravityRpcError.Unauthorized) {
        throw e
    } catch (_: Exception) {
        null
    }

    private fun keepUnconfirmed(cascadeId: String, message: String): SendMessageOutcome {
        _state.update { prev ->
            if (prev.activeCascadeId == cascadeId) prev.copy(stepLoadErrorText = formatSendBannerMessage(message)) else prev
        }
        return SendMessageOutcome(
            resolvedCascadeId = cascadeId,
            dispatchedLive = false,
            queuedInOutbox = false,
            errorMessage = message,
            deliveryOutcomeUnknown = true,
            endedByDeliveryCheck = true,
        )
    }

    /** The host has the message, so only the failure and the local bubble have to go. */
    private suspend fun settleArrivedMessage(
        cascadeId: String,
        failed: FailedSendRequest,
        newestSteps: List<CascadeStep>,
    ): SendMessageOutcome {
        if (newestSteps.isNotEmpty()) applyLiveSteps(cascadeId, newestSteps)
        _state.update { prev ->
            prev.copy(
                stepLoadErrorText = if (prev.activeCascadeId == cascadeId) null else prev.stepLoadErrorText,
                lastFailedSendByCascadeId = prev.lastFailedSendByCascadeId - cascadeId,
                retryingOutboxByCascadeId = prev.retryingOutboxByCascadeId - cascadeId,
            )
        }
        projectionStorage.removeFailedSend(cascadeId)
        prunePendingOptimisticTurnForFailed(cascadeId, failed)
        val steps = _state.value.stepsByCascadeId[cascadeId].orEmpty()
        val bubble = failedBubbleIn(steps.filter { it.isOptimisticLocal }, failed)
        if (bubble != null) {
            val remaining = steps.filterNot { it === bubble }
            putSteps(cascadeId, remaining)
            saveStepsToDisk(cascadeId, remaining)
        }
        refreshOutboxCount()
        return nothingLeftToSend(cascadeId)
    }

    private fun nothingLeftToSend(cascadeId: String) = SendMessageOutcome(
        resolvedCascadeId = cascadeId,
        dispatchedLive = true,
        queuedInOutbox = false,
        endedByDeliveryCheck = true,
    )

    private fun isStillFailed(cascadeId: String, failed: FailedSendRequest): Boolean {
        val current = _state.value.lastFailedSendByCascadeId[cascadeId] ?: return false
        return current.clientMessageId == failed.clientMessageId &&
            current.stepIndex == failed.stepIndex && current.message == failed.message
    }

    /** The answer to this message was lost, so the host may have it already. A draft has no conversation to look in. */
    private fun FailedSendRequest.mayBeOnHost(targetCascadeId: String): Boolean =
        isDeliveryOutcomeUnknown && !isOptimisticDraft && !isOptimisticLocalDraftId(targetCascadeId)

    private fun removeFailedBubble(cascadeId: String, failed: FailedSendRequest) {
        prunePendingOptimisticTurnForFailed(cascadeId, failed)
        val steps = _state.value.stepsByCascadeId[cascadeId].orEmpty()
        val match = failedBubbleIn(steps, failed)
        if (match != null) putSteps(cascadeId, steps.filterNot { it === match })
    }

    private fun failedBubbleIn(steps: List<CascadeStep>, failed: FailedSendRequest): CascadeStep? {
        val failedId = failed.clientMessageId?.trim().orEmpty()
        val bubbles = steps.filter {
            it.type == CortexStepType.USER_INPUT &&
                (failedId.isEmpty() || it.clientMessageId.isNullOrBlank() || it.clientMessageId == failedId)
        }
        return bubbles.lastOrNull { failedId.isNotEmpty() && it.clientMessageId == failedId }
            // The host may have a message of its own at this position.
            ?: bubbles.lastOrNull { it.stepIndex == failed.stepIndex && failed.message in it.userInput.orEmpty() }
            ?: bubbles.lastOrNull { it.userInput == failed.message }
    }

    private suspend fun forgetFailureOf(entry: DurableOutboxEntry, vararg conversationIds: String) {
        for (failed in projectionStorage.loadFailedSends()) {
            if (failed.cascadeId in conversationIds && entry.isSameMessageAs(failed)) {
                projectionStorage.removeFailedSend(failed.cascadeId)
            }
        }
    }

    /**
     * A conversation has room for one failed message. A second one stays in the queue, and the failure counts as
     * new so that [isHeldBy] keeps the queue waiting until the user has dealt with the first one.
     */
    private suspend fun keepBehindOtherFailure(entry: DurableOutboxEntry, failedCascadeId: String) {
        projectionStorage.updateOutbox(entry)
        entry.stepIndex?.let { markStepQueued(entry.cascadeId, it, queued = true) }
        val renewed = _state.updateAndGet { prev ->
            val failed = prev.lastFailedSendByCascadeId[failedCascadeId]
            val failedAt = maxOf(currentTimeMillis(), entry.createdAtEpochMs)
            prev.copy(
                lastFailedSendByCascadeId = if (failed == null) {
                    prev.lastFailedSendByCascadeId
                } else {
                    prev.lastFailedSendByCascadeId + (failedCascadeId to failed.copy(failedAtEpochMs = failedAt))
                },
                retryingOutboxByCascadeId = prev.retryingOutboxByCascadeId - failedCascadeId - entry.cascadeId,
                stepLoadErrorText = if (prev.activeCascadeId == entry.cascadeId) {
                    formatSendBannerMessage(entry.lastErrorMessage ?: "Failed to send message")
                } else {
                    prev.stepLoadErrorText
                },
            )
        }.lastFailedSendByCascadeId[failedCascadeId]
        if (renewed != null) projectionStorage.saveFailedSend(renewed)
        refreshOutboxCount()
    }

    /**
     * Permanently dismisses/deletes a failed unsent message for [cascadeId], clearing both in-memory
     * and disk-persisted failure records plus the unsent optimistic user bubble.
     *
     * Messages queued behind the failed one stay, unless [includingQueued] says the whole conversation goes.
     *
     * Returns `true` when [cascadeId] is an unmaterialized local draft (`cas-*`/`cascade-new-*`)
     * that now has zero remaining steps so the caller can also remove the empty draft summary.
     */
    @Throws(Throwable::class)
    public suspend fun dismissFailedSend(cascadeId: String, includingQueued: Boolean = false): Boolean {
        val targetCascadeId = cascadeId.ifBlank { _state.value.activeCascadeId }
        if (targetCascadeId.isBlank()) return false
        val failed = _state.value.lastFailedSendByCascadeId[targetCascadeId]
        projectionStorage.removeFailedSend(targetCascadeId)
        for (entry in projectionStorage.loadPendingOutbox()) {
            if (entry.cascadeId == targetCascadeId &&
                (includingQueued || (failed != null && entry.isSameMessageAs(failed)))
            ) {
                projectionStorage.removeOutbox(entry.id)
            }
        }
        if (failed != null) {
            removeFailedBubble(targetCascadeId, failed)
            projectionStorage.saveSteps(targetCascadeId, _state.value.stepsByCascadeId[targetCascadeId].orEmpty())
        }
        val remainingSteps = _state.value.stepsByCascadeId[targetCascadeId].orEmpty()
        val shouldRemoveDraft = isOptimisticLocalDraftId(targetCascadeId) && remainingSteps.isEmpty()
        _state.update { prev ->
            prev.copy(
                stepLoadErrorText = if (prev.activeCascadeId == targetCascadeId) null else prev.stepLoadErrorText,
                lastFailedSendByCascadeId = prev.lastFailedSendByCascadeId - targetCascadeId,
                retryingOutboxByCascadeId = prev.retryingOutboxByCascadeId - targetCascadeId,
            )
        }
        refreshOutboxCount()
        return shouldRemoveDraft
    }

    /**
     * Immediately claims the in-flight submission lock for [step] before any pre-flight
     * network verification begins so UI controls reflect submitting state on Frame 0 and
     * suppress duplicate taps. Returns the claimed key, or `null` if already submitting.
     */
    internal fun tryBeginApprovalSubmission(
        cascadeId: String,
        step: CascadeStep,
        decision: InteractionDecision,
    ): String? {
        val targetCascadeId = cascadeId.ifBlank { _state.value.activeCascadeId }
        val approvalKey = CascadeChatState.approvalStateKey(targetCascadeId, step)
        var claimed = false
        _state.update { prev ->
            if (approvalKey in prev.submittingApprovalKeys) {
                claimed = false
                prev
            } else {
                claimed = true
                prev.withSubmission(approvalKey, decision).copy(
                    approvalFailureByKey = prev.approvalFailureByKey - approvalKey,
                    stepLoadErrorText = if (prev.activeCascadeId == targetCascadeId &&
                        prev.stepLoadErrorText?.startsWith("Approval failed:") == true
                    ) {
                        null
                    } else {
                        prev.stepLoadErrorText
                    },
                )
            }
        }
        return if (claimed) approvalKey else null
    }

    internal val unreadApprovalRequest = UnreadApprovalRequest(AntigravityCoreCoordinator.UNREAD_REQUEST_HOLD_MS, ::currentTimeMillis)

    /** Says on the card of the request, and in the open chat, why a decision was not carried out. */
    internal fun showApprovalFailure(cascadeId: String, approvalKey: String, error: Throwable) {
        val detail = ProtocolCompatibilityEngine.formatUserFacingRpcError(error).trim()
        _state.update { prev ->
            prev.copy(
                approvalFailureByKey = prev.approvalFailureByKey + (approvalKey to detail),
                stepLoadErrorText = if (prev.activeCascadeId == cascadeId) {
                    "Approval failed: $detail"
                } else {
                    prev.stepLoadErrorText
                },
            )
        }
    }

    internal fun endApprovalSubmission(approvalKey: String) {
        if (approvalKey.isEmpty()) return
        _state.update { prev ->
            if (approvalKey !in prev.submittingApprovalKeys) prev else prev.withoutSubmission(approvalKey)
        }
    }

    @Throws(Throwable::class)
    public suspend fun resolveWaitingInteraction(
        client: AntigravityKmpRpcClient?,
        cascadeId: String,
        stepIndex: Int,
        decision: InteractionDecision,
        workspaceUri: String? = null,
        instanceUuidOverride: String? = null,
        stepOverride: CascadeStep? = null,
        summaryTrajectoryId: String? = null,
        isCloud: Boolean = false,
        submissionAlreadyClaimed: Boolean = false,
        onAlreadySettled: (Throwable) -> Unit = {},
    ): CascadeUserInteractionPayload {
        val targetCascadeId = cascadeId.ifBlank { _state.value.activeCascadeId }
        invalidateFreshness(targetCascadeId)
        val currentSteps = _state.value.stepsByCascadeId[targetCascadeId].orEmpty()
        val currentSubagentWaitings = _state.value.pendingSubagentWaitingStepsByCascadeId[targetCascadeId].orEmpty()
        val matchedSubagentStep = stepOverride?.takeIf { it.isSubagentWaitingStep }
            ?: currentSubagentWaitings.firstOrNull { ws ->
                (stepOverride != null && ws.waitingInteractionKey == stepOverride.waitingInteractionKey) ||
                    (stepOverride == null && ws.stepIndex == stepIndex)
            }
        val isSubagentTarget = matchedSubagentStep != null
        val originalStep = if (isSubagentTarget) {
            matchedSubagentStep
        } else {
            currentSteps.firstOrNull { it.stepIndex == stepIndex }
        }
        val targetStep = stepOverride ?: originalStep
            ?: throw AntigravityRpcError.InteractionRejected("Step $stepIndex not found in $targetCascadeId")

        val payload = InteractionBuilder.buildPayload(
            step = targetStep,
            decision = decision,
            workspaceUri = workspaceUri,
            summaryTrajectoryId = if (isSubagentTarget) null else summaryTrajectoryId,
        ) ?: throw AntigravityRpcError.InteractionRejected("Step $stepIndex has no requestedInteraction")

        val approvalKey = CascadeChatState.approvalStateKey(targetCascadeId, targetStep)
        _state.update {
            if (!submissionAlreadyClaimed && approvalKey in it.submittingApprovalKeys) {
                throw AntigravityRpcError.InteractionRejected(AppNotes.ANSWER_ON_ITS_WAY)
            }
            it.withSubmission(approvalKey, decision).copy(
                lastDispatchedInteraction = payload,
                approvalFailureByKey = it.approvalFailureByKey - approvalKey,
                stepLoadErrorText = if (it.activeCascadeId == targetCascadeId && it.stepLoadErrorText?.startsWith("Approval failed:") == true) {
                    null
                } else {
                    it.stepLoadErrorText
                },
            )
        }

        val outboxEntry = DurableOutboxEntry(
            id = "interaction-${currentTimeMillis()}-${Random.nextInt(1000, 9999)}",
            cascadeId = targetCascadeId,
            kind = OutboxPayloadKind.INTERACTION_APPROVAL,
            stepIndex = stepIndex,
        )
        try {
            projectionStorage.enqueueOutbox(outboxEntry)
            refreshOutboxCount()
            if (client != null) {
                withContext(workDispatcher) {
                    client.handleCascadeUserInteraction(
                        payload = payload,
                        instanceUuidOverride = instanceUuidOverride,
                        isCloud = isCloud,
                    )
                }
            }
            val nextStatus = if (decision is InteractionDecision.Reject) {
                CortexStepStatus.CANCELLED
            } else {
                CortexStepStatus.DONE
            }
            val remainingExtra = _state.value.pendingSubagentWaitingStepsByCascadeId[targetCascadeId]
                .orEmpty()
                .filterNot { ws ->
                    ws.waitingInteractionKey == targetStep.waitingInteractionKey ||
                        (!isSubagentTarget && !ws.isSubagentWaitingStep && ws.stepIndex == targetStep.stepIndex)
                }
            applySubagentWaitingSteps(targetCascadeId, remainingExtra)
            if (!targetStep.isSubagentWaitingStep) {
                if (client != null) {
                    rememberAcknowledgedApproval(targetCascadeId, targetStep, nextStatus)
                }
                if (currentSteps.isNotEmpty()) {
                    val updated = _state.value.stepsByCascadeId[targetCascadeId].orEmpty().map { step ->
                        if (step.stepIndex == stepIndex && targetStep.samePendingAction(step)) step.copy(status = nextStatus) else step
                    }
                    syncConfirmedServerStepsFromLocalMutation(targetCascadeId, updated)
                    putSteps(targetCascadeId, updated)
                    projectionStorage.saveSteps(targetCascadeId, updated)
                }
            }
            return payload
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            // When the server confirms `input not registered for step N`, the interaction gate has
            // already expired or moved past on the host. Settle it cleanly instead of rolling back
            // into an un-dismissible WAITING + HTTP 500 error loop.
            if (ProtocolCompatibilityEngine.isInteractionInputNotRegisteredError(e)) {
                val remainingExtra = _state.value.pendingSubagentWaitingStepsByCascadeId[targetCascadeId]
                    .orEmpty()
                    .filterNot { ws ->
                        ws.waitingInteractionKey == targetStep.waitingInteractionKey ||
                            (!isSubagentTarget && !ws.isSubagentWaitingStep && ws.stepIndex == targetStep.stepIndex)
                    }
                applySubagentWaitingSteps(targetCascadeId, remainingExtra)
                if (!targetStep.isSubagentWaitingStep) {
                    val latestSteps = _state.value.stepsByCascadeId[targetCascadeId].orEmpty()
                    if (latestSteps.isNotEmpty()) {
                        val settled = latestSteps.map { step ->
                            if (step.stepIndex == stepIndex) step.copy(status = CortexStepStatus.DONE) else step
                        }
                        syncConfirmedServerStepsFromLocalMutation(targetCascadeId, settled)
                        putSteps(targetCascadeId, settled)
                        projectionStorage.saveSteps(targetCascadeId, settled)
                    }
                }
                _state.update { prev ->
                    prev.copy(
                        approvalFailureByKey = prev.approvalFailureByKey - approvalKey,
                        stepLoadErrorText = if (prev.activeCascadeId == targetCascadeId && prev.stepLoadErrorText?.startsWith("Approval failed:") == true) {
                            null
                        } else {
                            prev.stepLoadErrorText
                        },
                    )
                }
                onAlreadySettled(e)
                return payload
            }
            // A missing reply does not establish failure. Never resurrect a gate advanced by a stream.
            if (e.isUncertainApproval()) throw e
            // Explicit rollback: restore waiting status and surface transparent error banner
            val rollbackStep = (originalStep ?: targetStep).copy(status = CortexStepStatus.WAITING)
            if (isSubagentTarget) {
                val existingSub = _state.value.pendingSubagentWaitingStepsByCascadeId[targetCascadeId].orEmpty()
                if (existingSub.none { it.waitingInteractionKey == rollbackStep.waitingInteractionKey }) {
                    applySubagentWaitingSteps(targetCascadeId, existingSub + rollbackStep)
                }
            } else {
                val latestSteps = _state.value.stepsByCascadeId[targetCascadeId].orEmpty()
                if (latestSteps.isNotEmpty()) {
                    val rolledBack = latestSteps.map { step ->
                        if (step.stepIndex == stepIndex && step == originalStep) rollbackStep else step
                    }
                    syncConfirmedServerStepsFromLocalMutation(targetCascadeId, rolledBack)
                    putSteps(targetCascadeId, rolledBack)
                    projectionStorage.saveSteps(targetCascadeId, rolledBack)
                }
            }
            showApprovalFailure(targetCascadeId, approvalKey, e)
            throw e
        } finally {
            _state.update { prev -> prev.withoutSubmission(approvalKey) }
            projectionStorage.removeOutbox(outboxEntry.id)
            refreshOutboxCount()
        }
    }

    /**
     * Denies the active pending approval gate for [cascadeId] (if one is waiting) and immediately
     * sends the user's replacement instruction to the agent ("Or tell the agent what to do instead…").
     */
    @Throws(Throwable::class)
    public suspend fun denyPendingApprovalAndSendMessage(
        client: AntigravityKmpRpcClient?,
        cascadeId: String,
        message: String,
        waitingStepIndex: Int? = null,
        stepOverride: CascadeStep? = null,
        workspaceUri: String = "",
        attachments: List<ComposerAttachmentChip> = emptyList(),
        modelId: String = "MODEL_PLACEHOLDER_M37",
        effort: ThinkingEffortLevel = ThinkingEffortLevel.HIGH,
        mode: CascadeExecutionMode = CascadeExecutionMode.PLANNING,
        agentPersona: String = "Default",
        isCloud: Boolean = false,
        cloudProjectId: String? = null,
        localProjectId: String? = null,
        permissionPreset: AgentPermissionPreset? = null,
        instanceUuidOverride: String? = null,
        isDeviceNetworkReachable: Boolean = true,
        isVerificationMode: Boolean = this.isVerificationMode,
        summaryTrajectoryId: String? = null,
        preserveDraftInput: Boolean = false,
    ): SendMessageOutcome {
        val targetCascadeId = cascadeId.ifBlank { _state.value.activeCascadeId }
        val waitingStep = stepOverride ?: _state.value.pendingWaitingStepsFor(targetCascadeId).let { pending ->
            if (waitingStepIndex != null && waitingStepIndex >= 0) {
                pending.lastOrNull { it.stepIndex == waitingStepIndex } ?: pending.lastOrNull()
            } else {
                pending.lastOrNull()
            }
        }
        if (waitingStep != null && waitingStep.isWaitingForUser && waitingStep.effectiveRequestedInteraction != null) {
            resolveWaitingInteraction(
                client = client,
                cascadeId = targetCascadeId,
                stepIndex = waitingStep.stepIndex,
                decision = InteractionDecision.Reject,
                workspaceUri = workspaceUri.takeIf { it.isNotBlank() },
                instanceUuidOverride = instanceUuidOverride,
                stepOverride = waitingStep,
                summaryTrajectoryId = summaryTrajectoryId,
                isCloud = isCloud,
            )
        }
        return sendMessage(
            client = client,
            cascadeId = targetCascadeId,
            message = message,
            workspaceUri = workspaceUri,
            attachments = attachments,
            modelId = modelId,
            effort = effort,
            mode = mode,
            agentPersona = agentPersona,
            isCloud = isCloud,
            cloudProjectId = cloudProjectId,
            localProjectId = localProjectId,
            permissionPreset = permissionPreset,
            instanceUuidOverride = instanceUuidOverride,
            isDeviceNetworkReachable = isDeviceNetworkReachable,
            isOptimisticDraft = false,
            isVerificationMode = isVerificationMode,
            deliveryStrategy = MessageDeliveryStrategy.UNSPECIFIED,
            preserveDraftInput = preserveDraftInput,
        )
    }

    @Throws(Throwable::class)
    public suspend fun cancelActiveTurn(
        client: AntigravityKmpRpcClient?,
        cascadeId: String,
        instanceUuidOverride: String? = null,
    ) {
        invalidateFreshness(cascadeId)
        val currentSteps = _state.value.stepsByCascadeId[cascadeId].orEmpty()
        val stoppedSteps = currentSteps.map { step ->
            if (step.status == CortexStepStatus.IN_PROGRESS ||
                step.status == CortexStepStatus.PENDING ||
                step.status == CortexStepStatus.WAITING
            ) {
                step.copy(status = CortexStepStatus.CANCELLED)
            } else {
                step
            }
        }
        if (stoppedSteps.isNotEmpty()) {
            syncConfirmedServerStepsFromLocalMutation(cascadeId, stoppedSteps)
            putSteps(cascadeId, stoppedSteps)
        }
        val shownSteps = _state.value.stepsByCascadeId[cascadeId]
        if (client != null) {
            try {
                withContext(workDispatcher) {
                    client.cancelCascadeInvocation(cascadeId, instanceUuidOverride = instanceUuidOverride)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                // The computer goes on, so the steps do too, unless newer ones have come since.
                if (stoppedSteps.isNotEmpty() && _state.value.stepsByCascadeId[cascadeId] == shownSteps) {
                    syncConfirmedServerStepsFromLocalMutation(cascadeId, currentSteps)
                    putSteps(cascadeId, currentSteps)
                }
                throw e
            }
        }
    }

    internal suspend fun lookAtOutbox(): OutboxLook = OutboxLook.of(
        queue = projectionStorage.loadPendingOutbox(),
        failedSends = _state.value.lastFailedSendByCascadeId,
        migratedDraftIds = outboxMutex.withLock { migratedDraftCascadeIds.toMap() },
    )

    @Throws(Throwable::class)
    public suspend fun replayPendingOutbox(
        client: AntigravityKmpRpcClient?,
        modelId: String = "MODEL_PLACEHOLDER_M37",
        effort: ThinkingEffortLevel = ThinkingEffortLevel.HIGH,
        mode: CascadeExecutionMode = CascadeExecutionMode.PLANNING,
        isModelAlias: Boolean = false,
        promotePersistentFailureToRetry: Boolean = false,
        incrementRetryOnSkippedUnreachable: Boolean = false,
        respectRetrySchedule: Boolean = false,
        maxAutoRetries: Int = OutboxRetryPolicy.MAX_AUTO_RETRIES,
        backoffDelaysMs: List<Long> = OutboxRetryPolicy.BACKOFF_DELAYS_MS,
        shouldReplayEntry: ((DurableOutboxEntry) -> Boolean)? = null,
        unreachableReasonForEntry: ((DurableOutboxEntry) -> String)? = null,
        onCascadeMigrated: ((oldId: String, newId: String, isCloud: Boolean) -> Unit)? = null,
        onEntryReplayed: ((cascadeId: String, isCloud: Boolean) -> Unit)? = null,
        onEntryFailedPermanently: (suspend (FailedSendRequest) -> Unit)? = null,
        knownSlashCommands: List<SlashCommandItem> = emptyList(),
        findMissingSkill: (suspend (DurableOutboxEntry) -> String?)? = null,
    ): Int {
        val pending = projectionStorage.loadPendingOutbox()
        if (pending.isEmpty()) {
            _state.update { it.copy(pendingOutboxCount = 0, retryingOutboxByCascadeId = emptyMap()) }
            return 0
        }
        if (client == null && !incrementRetryOnSkippedUnreachable && !promotePersistentFailureToRetry) {
            refreshOutboxCount()
            return 0
        }
        var replayed = 0
        val migratedIdMap = mutableMapOf<String, String>()
        val blockedCascadeKeys = mutableSetOf<String>()
        val effectiveDelays = backoffDelaysMs.ifEmpty { OutboxRetryPolicy.BACKOFF_DELAYS_MS }
        val effectiveMaxRetries = maxAutoRetries.coerceAtLeast(1)

        suspend fun promoteEntryToPermanentFailure(
            entry: DurableOutboxEntry,
            targetCascadeId: String,
            effectiveModelId: String,
            effectiveEffort: ThinkingEffortLevel,
            effectiveMode: CascadeExecutionMode,
            effectiveIsAlias: Boolean,
            needsStartCascade: Boolean,
            didStart: Boolean,
            reason: String,
            attempts: Int,
            clientMessageId: String? = entry.clientMessageId,
        ) {
            val isStillDraft = (needsStartCascade && !didStart) || isOptimisticLocalDraftId(targetCascadeId)
            val otherFailure =
                entry.otherFailureIn(_state.value.lastFailedSendByCascadeId, targetCascadeId, entry.cascadeId)
            if (otherFailure != null) {
                val waiting = entry.copy(
                    cascadeId = targetCascadeId,
                    isOptimisticDraft = isStillDraft,
                    retryCount = attempts,
                    lastErrorMessage = reason,
                    clientMessageId = clientMessageId,
                    wasDispatchedOnline = entry.wasDispatchedOnline || didStart,
                )
                keepBehindOtherFailure(waiting, otherFailure.cascadeId)
                return
            }
            projectionStorage.removeOutbox(entry.id)
            entry.stepIndex?.let { markStepQueued(targetCascadeId, it, queued = false) }
            val failedRequest = FailedSendRequest(
                cascadeId = targetCascadeId,
                stepIndex = entry.stepIndex ?: 0,
                message = entry.messageText.orEmpty(),
                workspaceUri = entry.workspaceUri,
                attachments = entry.attachments,
                modelId = effectiveModelId,
                effort = effectiveEffort,
                mode = effectiveMode,
                agentPersona = entry.agentPersona,
                isCloud = entry.isCloud,
                cloudProjectId = entry.cloudProjectId,
                localProjectId = entry.localProjectId,
                permissionPreset = entry.permissionPreset,
                instanceUuidOverride = entry.instanceUuidOverride,
                isOptimisticDraft = isStillDraft,
                isModelAlias = effectiveIsAlias,
                knownStepCount = entry.knownStepCount,
                deliveryStrategy = entry.deliveryStrategy,
                errorMessage = reason,
                attemptCount = attempts,
                failedAtEpochMs = currentTimeMillis(),
                clientMessageId = clientMessageId,
                deliveryStateCode = if (entry.wasDispatchedOnline || didStart) {
                    SendDeliveryState.UNKNOWN_PENDING_RECONCILIATION.wireValue
                } else {
                    SendDeliveryState.FAILED.wireValue
                },
                baselineMaxStepIndex = entry.baselineMaxStepIndex,
                draftParts = entry.draftParts,
            )
            projectionStorage.saveFailedSend(failedRequest)
            markUndelivered(targetCascadeId, clientMessageId, failedRequest.deliveryState)
            _state.update { prev ->
                prev.copy(
                    stepLoadErrorText = if (prev.activeCascadeId == targetCascadeId) {
                        formatSendBannerMessage(reason)
                    } else {
                        prev.stepLoadErrorText
                    },
                    lastFailedSendByCascadeId = prev.lastFailedSendByCascadeId + (targetCascadeId to failedRequest),
                    retryingOutboxByCascadeId = prev.retryingOutboxByCascadeId - targetCascadeId - entry.cascadeId,
                )
            }
            onEntryFailedPermanently?.invoke(failedRequest)
        }

        for (entry in pending) {
            if (!entry.hasContentToSend) {
                projectionStorage.removeOutbox(entry.id)
                continue
            }
            val messageText = entry.messageText.orEmpty()
            val effectiveModelId = entry.modelId?.takeIf { it.isNotBlank() } ?: modelId
            val effectiveEffort = entry.effort ?: effort
            val effectiveMode = entry.mode ?: mode
            val effectiveIsAlias = if (entry.modelId != null) entry.isModelAlias else isModelAlias
            val knownMigratedId = outboxMutex.withLock {
                migratedIdMap[entry.cascadeId] ?: migratedDraftCascadeIds[entry.cascadeId]
            }
            var targetCascadeId = knownMigratedId ?: entry.cascadeId
            var persistedEntry = if (targetCascadeId != entry.cascadeId && !isOptimisticLocalDraftId(targetCascadeId)) {
                val migratedEntry = entry.copy(
                    cascadeId = targetCascadeId,
                    isOptimisticDraft = false,
                )
                projectionStorage.updateOutbox(migratedEntry)
                migratedEntry
            } else {
                entry
            }
            var needsStartCascade = targetCascadeId.isBlank() ||
                isOptimisticLocalDraftId(targetCascadeId) ||
                (persistedEntry.isOptimisticDraft && entry.cascadeId !in migratedIdMap)

            val replayChainKey = resolveSendChainKey(
                sendChainState.value.aliasByCascadeId,
                targetCascadeId.ifBlank { entry.cascadeId },
            )
            val failedSends = _state.value.lastFailedSendByCascadeId
            val isBlockedByEarlierCascadeEntry =
                entry.isHeldBy(failedSends[targetCascadeId] ?: failedSends[entry.cascadeId]) ||
                replayChainKey in blockedCascadeKeys ||
                entry.cascadeId in blockedCascadeKeys ||
                targetCascadeId in blockedCascadeKeys ||
                hasInFlightSend(targetCascadeId) ||
                hasInFlightSend(entry.cascadeId)
            if (isBlockedByEarlierCascadeEntry) {
                if (replayChainKey.isNotEmpty()) blockedCascadeKeys.add(replayChainKey)
                if (entry.cascadeId.isNotEmpty()) blockedCascadeKeys.add(entry.cascadeId)
                if (targetCascadeId.isNotEmpty()) blockedCascadeKeys.add(targetCascadeId)
                continue
            }

            if (respectRetrySchedule &&
                !promotePersistentFailureToRetry &&
                entry.nextRetryAtEpochMs > 0L &&
                currentTimeMillis() < entry.nextRetryAtEpochMs
            ) {
                if (replayChainKey.isNotEmpty()) blockedCascadeKeys.add(replayChainKey)
                if (entry.cascadeId.isNotEmpty()) blockedCascadeKeys.add(entry.cascadeId)
                if (targetCascadeId.isNotEmpty()) blockedCascadeKeys.add(targetCascadeId)
                continue
            }

            val isTargetReachable = client != null && (shouldReplayEntry == null || shouldReplayEntry(entry))
            val hasWaitedTooLong = !promotePersistentFailureToRetry &&
                OutboxRetryPolicy.hasWaitedTooLong(entry.createdAtEpochMs, currentTimeMillis())
            if (!isTargetReachable || hasWaitedTooLong) {
                if (replayChainKey.isNotEmpty()) blockedCascadeKeys.add(replayChainKey)
                if (entry.cascadeId.isNotEmpty()) blockedCascadeKeys.add(entry.cascadeId)
                if (targetCascadeId.isNotEmpty()) blockedCascadeKeys.add(targetCascadeId)
                if (!incrementRetryOnSkippedUnreachable && !promotePersistentFailureToRetry && !hasWaitedTooLong) {
                    continue
                }
                val claimedSkipped = outboxMutex.withLock {
                    if (entry.id in inFlightOutboxIds) {
                        false
                    } else {
                        inFlightOutboxIds.add(entry.id)
                        true
                    }
                }
                if (!claimedSkipped) continue
                try {
                    val unreachableReason = if (isTargetReachable) null else unreachableReasonForEntry?.invoke(entry)
                    val reason = unreachableReason
                        ?: entry.lastErrorMessage?.takeIf { it.isNotBlank() }
                        ?: if (isTargetReachable) "Not sent in time" else "Host is offline"
                    if (promotePersistentFailureToRetry || hasWaitedTooLong) {
                        promoteEntryToPermanentFailure(
                            entry = entry,
                            targetCascadeId = targetCascadeId,
                            effectiveModelId = effectiveModelId,
                            effectiveEffort = effectiveEffort,
                            effectiveMode = effectiveMode,
                            effectiveIsAlias = effectiveIsAlias,
                            needsStartCascade = needsStartCascade,
                            didStart = false,
                            reason = reason,
                            attempts = if (hasWaitedTooLong) entry.retryCount else entry.retryCount + 1,
                        )
                    } else {
                        // Nothing was sent, so waiting must not use up the send attempts.
                        val nowMs = currentTimeMillis()
                        val nextRetryAt = nowMs + OutboxRetryPolicy.waitDelayMs(
                            ageMs = nowMs - entry.createdAtEpochMs,
                            delays = effectiveDelays,
                        )
                        val updatedEntry = entry.copy(
                            cascadeId = targetCascadeId,
                            nextRetryAtEpochMs = nextRetryAt,
                            lastErrorMessage = reason,
                        )
                        projectionStorage.updateOutbox(updatedEntry)
                        updateRetryingOutboxStatus(
                            OutboxRetryStatus(
                                cascadeId = targetCascadeId,
                                stepIndex = entry.stepIndex ?: 0,
                                attemptCount = entry.retryCount,
                                maxAttempts = effectiveMaxRetries,
                                nextRetryAtEpochMs = nextRetryAt,
                                isRetryingNow = false,
                                lastErrorMessage = reason,
                            )
                        )
                    }
                } finally {
                    withContext(NonCancellable) {
                        outboxMutex.withLock { inFlightOutboxIds.remove(entry.id) }
                    }
                }
                continue
            }

            val stableReplayClientMessageId = entry.clientMessageId?.trim()?.takeIf { it.isNotEmpty() }
                ?: "msg-${entry.createdAtEpochMs}-${entry.id.hashCode().and(0x7fffffff)}"
            if (!needsStartCascade && isClientMessageConfirmed(stableReplayClientMessageId, targetCascadeId)) {
                messageDeliveryDiagnostics.recordRetrySuppressed(
                    clientMessageId = stableReplayClientMessageId,
                    cascadeId = targetCascadeId,
                    reason = "replay_already_confirmed",
                )
                projectionStorage.removeOutbox(entry.id)
                entry.stepIndex?.let { markStepQueued(targetCascadeId, it, queued = false) }
                continue
            }

            val replayDraftKey = targetCascadeId.takeIf { needsStartCascade && it.isNotEmpty() && isOptimisticLocalDraftId(it) }
            var ownedReplayStartDeferred: CompletableDeferred<String?>? = null
            var suppressedConcurrentClientId = false
            val claimed = outboxMutex.withLock {
                if (entry.id in inFlightOutboxIds) {
                    false
                } else if (replayDraftKey != null && replayDraftKey in inFlightDraftStartDeferreds) {
                    // Another coroutine is already allocating a server cascade for this optimistic draft;
                    // skip this pass instead of launching a competing StartCascade.
                    false
                } else if (!tryClaimInFlightClientMessageId(stableReplayClientMessageId)) {
                    suppressedConcurrentClientId = true
                    false
                } else {
                    if (replayDraftKey != null) {
                        val racedMigrated = migratedDraftCascadeIds[replayDraftKey]
                        if (racedMigrated != null) {
                            targetCascadeId = racedMigrated
                            needsStartCascade = false
                        } else {
                            val deferred = CompletableDeferred<String?>()
                            inFlightDraftStartDeferreds[replayDraftKey] = deferred
                            ownedReplayStartDeferred = deferred
                        }
                    }
                    inFlightOutboxIds.add(entry.id)
                    true
                }
            }
            if (!claimed) {
                if (suppressedConcurrentClientId) {
                    messageDeliveryDiagnostics.recordRetrySuppressed(
                        clientMessageId = stableReplayClientMessageId,
                        cascadeId = targetCascadeId,
                        reason = "replay_already_in_flight",
                    )
                }
                if (replayChainKey.isNotEmpty()) blockedCascadeKeys.add(replayChainKey)
                if (entry.cascadeId.isNotEmpty()) blockedCascadeKeys.add(entry.cascadeId)
                if (targetCascadeId.isNotEmpty()) blockedCascadeKeys.add(targetCascadeId)
                continue
            }
            if (targetCascadeId != persistedEntry.cascadeId && !isOptimisticLocalDraftId(targetCascadeId)) {
                persistedEntry = persistedEntry.copy(
                    cascadeId = targetCascadeId,
                    isOptimisticDraft = false,
                )
                projectionStorage.updateOutbox(persistedEntry)
            }

            updateRetryingOutboxStatus(
                OutboxRetryStatus(
                    cascadeId = targetCascadeId,
                    stepIndex = entry.stepIndex ?: 0,
                    attemptCount = entry.retryCount,
                    maxAttempts = effectiveMaxRetries,
                    nextRetryAtEpochMs = entry.nextRetryAtEpochMs,
                    isRetryingNow = true,
                    lastErrorMessage = entry.lastErrorMessage,
                )
            )
            var didCallStartCascade = false
            var didAllocateServerCascade = false
            var directCloudAtomicSent = false
            var allocatedForReplayDeferred: String? = null
            var isDeliveryCheckPending = false
            val wasDispatchedBefore = persistedEntry.wasDispatchedOnline
            try {
                val activeClient = requireNotNull(client) { "A reachable target needs a client" }
                if (needsStartCascade) {
                    findMissingSkill?.invoke(entry)?.let { throw MissingSkillException(it) }
                    try {
                        didCallStartCascade = true
                        val atomicCreatedId = if (entry.isCloud) {
                            activeClient.tryStartAndSendDirectCloudCascade(
                                workspaceUri = entry.workspaceUri,
                                message = messageText,
                                attachments = entry.attachments,
                                modelId = effectiveModelId,
                                permissionPreset = entry.permissionPreset,
                                cloudProjectId = entry.cloudProjectId,
                                isModelAlias = effectiveIsAlias,
                            )
                        } else {
                            null
                        }
                        val createdId = if (!atomicCreatedId.isNullOrEmpty()) {
                            directCloudAtomicSent = true
                            atomicCreatedId
                        } else {
                            activeClient.startCascade(
                                workspaceUri = entry.workspaceUri,
                                initialPrompt = "",
                                modelId = effectiveModelId,
                                cloudProjectId = entry.cloudProjectId,
                                isCloud = entry.isCloud,
                                instanceUuidOverride = entry.instanceUuidOverride,
                                localProjectId = if (entry.isCloud) null else entry.localProjectId,
                            )
                        }
                        if (createdId.isNotEmpty()) {
                            didAllocateServerCascade = true
                            allocatedForReplayDeferred = createdId
                            if (replayDraftKey != null) {
                                outboxMutex.withLock {
                                    if (migratedDraftCascadeIds.size >= 128) {
                                        migratedDraftCascadeIds.keys.firstOrNull()?.let { migratedDraftCascadeIds.remove(it) }
                                    }
                                    migratedDraftCascadeIds[replayDraftKey] = createdId
                                }
                            }
                        }
                        if (createdId.isNotEmpty() && createdId != targetCascadeId) {
                            val oldId = targetCascadeId
                            aliasSendChain(oldId, createdId)
                            migrateLocalSteps(oldId, createdId)
                            migratedIdMap[oldId] = createdId
                            targetCascadeId = createdId
                            // Persist the allocated server cascadeId immediately BEFORE SendUserCascadeMessage
                            // so cancellation or process kill never replays StartCascade and orphans this conversation.
                            persistedEntry = persistedEntry.copy(
                                cascadeId = createdId,
                                isOptimisticDraft = false,
                            )
                            projectionStorage.updateOutbox(persistedEntry)
                            onCascadeMigrated?.invoke(oldId, createdId, entry.isCloud)
                        }
                    } finally {
                        if (replayDraftKey != null && ownedReplayStartDeferred != null) {
                            withContext(NonCancellable) {
                                outboxMutex.withLock {
                                    if (inFlightDraftStartDeferreds[replayDraftKey] === ownedReplayStartDeferred) {
                                        inFlightDraftStartDeferreds.remove(replayDraftKey)
                                    }
                                }
                                ownedReplayStartDeferred?.complete(allocatedForReplayDeferred)
                                ownedReplayStartDeferred = null
                            }
                        }
                    }
                }
                if (!directCloudAtomicSent) {
                    val entryBaseline = entry.baselineMaxStepIndex
                    val entryPromptNorm = normalizeOptimisticPrompt(messageText)
                    var alreadyCommittedOnServer = !needsStartCascade &&
                        entryBaseline != null &&
                        targetCascadeId.isNotBlank() &&
                        !isOptimisticLocalDraftId(targetCascadeId) &&
                        hasConfirmedMatchingUserInput(
                            cascadeId = targetCascadeId,
                            baselineMaxStepIndex = entryBaseline,
                            normalizedPrompt = entryPromptNorm,
                            clientMessageId = stableReplayClientMessageId,
                        )
                    var verificationProbeFailed = false
                    if (!alreadyCommittedOnServer &&
                        !needsStartCascade &&
                        entry.wasDispatchedOnline &&
                        targetCascadeId.isNotBlank() &&
                        !isOptimisticLocalDraftId(targetCascadeId)
                    ) {
                        var serverProbeSucceeded = false
                        var probeSteps: List<CascadeStep> = emptyList()
                        if (entryBaseline != null &&
                            !entry.isCloud &&
                            !activeClient.isBinaryProtobufStepsUnsupported(entry.instanceUuidOverride)
                        ) {
                            val protoResult = runCatching {
                                activeClient.fetchTrajectoryStepsProtobuf(
                                    cascadeId = targetCascadeId,
                                    startIndex = (entryBaseline + 1).coerceAtLeast(0),
                                    endIndex = maxOf((entry.stepIndex ?: entryBaseline) + 8, entryBaseline + 16),
                                    instanceUuidOverride = entry.instanceUuidOverride,
                                    allowCrossHostFailover = false,
                                    allowNonCriticalRepair = false,
                                    repairUnknownSteps = false,
                                )
                            }
                            if (protoResult.isSuccess) {
                                serverProbeSucceeded = true
                                probeSteps = protoResult.getOrThrow()
                            } else {
                                val probeErr = protoResult.exceptionOrNull()
                                if (probeErr is CancellationException || probeErr is AntigravityRpcError.Unauthorized) {
                                    throw probeErr
                                }
                            }
                        }
                        if (!serverProbeSucceeded) {
                            val cachedConfirmed = confirmedServerSteps(targetCascadeId)
                            val fallbackResult = runCatching {
                                withTimeoutOrNull(4_000L) {
                                    activeClient.fetchAllTrajectorySteps(
                                        cascadeId = targetCascadeId,
                                        knownStepCount = maxOf(
                                            (entryBaseline ?: 0) + 1,
                                            CascadeStep.coveredStepExtent(cachedConfirmed),
                                        ),
                                        isCloud = entry.isCloud,
                                        instanceUuidOverride = entry.instanceUuidOverride,
                                        existingSteps = cachedConfirmed,
                                        preferTailOnly = true,
                                    )
                                }
                            }
                            val fallbackSteps = fallbackResult.getOrElse { fallbackErr ->
                                if (fallbackErr is CancellationException || fallbackErr is AntigravityRpcError.Unauthorized) {
                                    throw fallbackErr
                                }
                                null
                            }
                            if (fallbackSteps != null) {
                                serverProbeSucceeded = true
                                probeSteps = fallbackSteps
                            }
                        }
                        if (serverProbeSucceeded) {
                            // P0-D: Never match solely by prompt text without a baseline index
                            // (that could collapse two independent consecutive identical messages like
                            // "continue" into one). Require `stepIndex > entryBaseline`.
                            val matchedServerTurn = if (entryBaseline != null) {
                                probeSteps.any { step ->
                                    step.stepIndex > entryBaseline &&
                                        step.type == CortexStepType.USER_INPUT &&
                                        optimisticPromptMatchesRemote(step.userInput, entryPromptNorm)
                                }
                            } else {
                                false
                            }
                            if (matchedServerTurn) {
                                alreadyCommittedOnServer = true
                            }
                        } else {
                            // Fail-safe: this turn was already dispatched online once, and we could not
                            // read the server trajectory to verify whether Desktop already committed it.
                            // Never blindly re-send a duplicate copy while verification is failing.
                            verificationProbeFailed = true
                        }
                    }
                    if (verificationProbeFailed) {
                        isDeliveryCheckPending = true
                        throw AntigravityRpcError.HttpError(
                            503,
                            "${AppNotes.CHECKING_ARRIVAL} on host before retrying",
                        )
                    }
                    if (!alreadyCommittedOnServer) {
                        if (!needsStartCascade) findMissingSkill?.invoke(entry)?.let { throw MissingSkillException(it) }
                        // Recorded before sending: if the app is killed now, the next start checks before it resends.
                        persistedEntry = persistedEntry.copy(
                            wasDispatchedOnline = true,
                            clientMessageId = stableReplayClientMessageId,
                        )
                        projectionStorage.updateOutbox(persistedEntry)
                        activeClient.sendUserCascadeMessage(
                            cascadeId = targetCascadeId,
                            message = messageText,
                            attachments = entry.attachments,
                            modelId = effectiveModelId,
                            effort = effectiveEffort,
                            mode = effectiveMode,
                            agentPersona = entry.agentPersona,
                            isCloud = entry.isCloud,
                            permissionPreset = entry.permissionPreset,
                            instanceUuidOverride = entry.instanceUuidOverride,
                            isModelAlias = effectiveIsAlias,
                            deliveryStrategy = entry.deliveryStrategy,
                            clientMessageId = stableReplayClientMessageId,
                            knownSlashCommands = knownSlashCommands,
                            draftParts = entry.draftParts,
                        )
                    }
                }
                projectionStorage.removeOutbox(entry.id)
                forgetFailureOf(entry, targetCascadeId, entry.cascadeId)
                entry.stepIndex?.let { markStepQueued(targetCascadeId, it, queued = false) }
                _state.update { prev ->
                    prev.copy(
                        stepLoadErrorText = if (prev.activeCascadeId == targetCascadeId) null else prev.stepLoadErrorText,
                        lastFailedSendByCascadeId =
                            prev.lastFailedSendByCascadeId.withoutFailureOf(entry, targetCascadeId, entry.cascadeId),
                        retryingOutboxByCascadeId = prev.retryingOutboxByCascadeId - targetCascadeId - entry.cascadeId,
                    )
                }
                onEntryReplayed?.invoke(targetCascadeId, entry.isCloud)
                replayed += 1
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                // These failures happened before the message left the phone, so they are not send attempts.
                val isStillWaiting = isDeliveryCheckPending || isRefusedBeforeSending(e)
                val nextAttempt = if (isStillWaiting) entry.retryCount else entry.retryCount + 1
                val formattedError = ProtocolCompatibilityEngine.formatUserFacingSendError(e)
                val shouldQueueThisFailure = if (didCallStartCascade && !didAllocateServerCascade) {
                    shouldQueueOptimisticDraftStartFailureInOutbox(e, isDeviceNetworkReachable = true)
                } else {
                    shouldQueueSendFailureInOutbox(e, isDeviceNetworkReachable = true)
                }
                val shouldKeepQueued = !promotePersistentFailureToRetry &&
                    (isStillWaiting || (nextAttempt < effectiveMaxRetries && shouldQueueThisFailure))
                val stableFailedClientMessageId = entry.clientMessageId?.trim()?.takeIf { it.isNotEmpty() }
                    ?: "msg-${entry.createdAtEpochMs}-${entry.id.hashCode().and(0x7fffffff)}"
                if (shouldKeepQueued) {
                    if (replayChainKey.isNotEmpty()) blockedCascadeKeys.add(replayChainKey)
                    if (entry.cascadeId.isNotEmpty()) blockedCascadeKeys.add(entry.cascadeId)
                    if (targetCascadeId.isNotEmpty()) blockedCascadeKeys.add(targetCascadeId)
                    val nowMs = currentTimeMillis()
                    val nextRetryAt = nowMs + if (isStillWaiting) {
                        OutboxRetryPolicy.waitDelayMs(ageMs = nowMs - entry.createdAtEpochMs, delays = effectiveDelays)
                    } else {
                        OutboxRetryPolicy.jitteredBackoffDelayMs(attemptIndex = entry.retryCount, delays = effectiveDelays)
                    }
                    val updatedEntry = persistedEntry.copy(
                        cascadeId = targetCascadeId,
                        isOptimisticDraft = (needsStartCascade && !didAllocateServerCascade) ||
                            isOptimisticLocalDraftId(targetCascadeId),
                        retryCount = nextAttempt,
                        nextRetryAtEpochMs = nextRetryAt,
                        lastErrorMessage = formattedError,
                        clientMessageId = stableFailedClientMessageId,
                        wasDispatchedOnline = !isStillWaiting || wasDispatchedBefore,
                    )
                    projectionStorage.updateOutbox(updatedEntry)
                    updateRetryingOutboxStatus(
                        OutboxRetryStatus(
                            cascadeId = targetCascadeId,
                            stepIndex = entry.stepIndex ?: 0,
                            attemptCount = nextAttempt,
                            maxAttempts = effectiveMaxRetries,
                            nextRetryAtEpochMs = nextRetryAt,
                            isRetryingNow = false,
                            lastErrorMessage = formattedError,
                        )
                    )
                } else {
                    promoteEntryToPermanentFailure(
                        entry = persistedEntry.copy(
                            wasDispatchedOnline = wasDispatchedBefore ||
                                (!isStillWaiting && isAmbiguousMidFlightSendError(e, isDeviceNetworkReachable = true)),
                        ),
                        targetCascadeId = targetCascadeId,
                        effectiveModelId = effectiveModelId,
                        effectiveEffort = effectiveEffort,
                        effectiveMode = effectiveMode,
                        effectiveIsAlias = effectiveIsAlias,
                        needsStartCascade = needsStartCascade,
                        didStart = didAllocateServerCascade,
                        reason = formattedError,
                        attempts = nextAttempt,
                        clientMessageId = stableFailedClientMessageId,
                    )
                }
            } finally {
                withContext(NonCancellable) {
                    outboxMutex.withLock {
                        if (replayDraftKey != null && ownedReplayStartDeferred != null &&
                            inFlightDraftStartDeferreds[replayDraftKey] === ownedReplayStartDeferred
                        ) {
                            inFlightDraftStartDeferreds.remove(replayDraftKey)
                        }
                        inFlightOutboxIds.remove(entry.id)
                        releaseInFlightClientMessageId(stableReplayClientMessageId)
                    }
                    ownedReplayStartDeferred?.complete(allocatedForReplayDeferred)
                }
            }
        }
        refreshOutboxCount()
        return replayed
    }

    public fun parseMarkdown(markdown: String): List<MarkdownBlock> {
        markdownCache[markdown]?.let { return it }
        val parsed = AntigravityMarkdownParser.parse(markdown)
        if (markdownCache.size >= 256) {
            markdownCache.keys.firstOrNull()?.let { markdownCache.remove(it) }
        }
        markdownCache[markdown] = parsed
        return parsed
    }

    public fun clear(clearPersistedDrafts: Boolean = false) {
        markdownCache.clear()
        for (job in coalescedDiskPersistJobsByCascadeId.values) {
            job.cancel()
        }
        coalescedDiskPersistJobsByCascadeId.clear()
        pendingCoalescedDiskPayloadByCascadeId.clear()
        syncedMarkersByCascadeId.value = emptyMap()
        pendingOptimisticTurnsByCascadeId.value = emptyMap()
        serverPendingSteersByCascadeId.value = emptyMap()
        confirmedServerStepsByCascadeId.value = emptyMap()
        confirmedMappingsByCascadeId.value = emptyMap()
        stepMergeRevisionByCascadeId.value = emptyMap()
        stepRangeCacheByCascadeId.value = emptyMap()
        contentRevisionByCascadeId.value = emptyMap()
        persistedContentRevisionByCascadeId.value = emptyMap()
        persistedHistoryEpochByCascadeId.value = emptyMap()
        lastWriteSemanticsByCascadeId.value = emptyMap()
        lastReadSourceByCascadeId.value = emptyMap()
        lastRepairReasonByCascadeId.value = emptyMap()
        historyEpochVersionByCascadeId.update { prev ->
            prev.mapValues { (_, v) -> v + 1L }
        }
        lastRealUserAccessEpochMsByCascadeId.value = emptyMap()
        userVisitCountByCascadeId.value = emptyMap()
        preloadOnlyCascadeIds.value = emptySet()
        invalidatedCascadeIds.value = emptySet()
        hostScopeByCascadeId.value = emptyMap()
        migratedDraftCascadeIds.clear()
        val priorSendChain = sendChainState.getAndUpdate { SendChainState() }
        for (flights in priorSendChain.activeFlightsByKey.values) {
            for (flight in flights) {
                flight.cancelledByUser = true
                flight.turn.complete(Unit)
                flight.job?.cancel(UserCancelledInFlightSendException())
            }
        }
        if (clearPersistedDrafts) {
            draftPersistJob?.cancel()
            draftPersistJob = null
            pendingDraftPersist = null
            if (!isVerificationMode) {
                preferencesStore.putString(KEY_COMPOSER_DRAFTS, null)
            }
            _state.value = CascadeChatState()
        } else if (!isVerificationMode) {
            flushPendingDraftPersistence()
            val (persistedHome, persistedConversations) = loadPersistedDrafts(preferencesStore)
            _state.value = CascadeChatState(
                homeDraft = persistedHome,
                draftObjectsByCascadeId = persistedConversations,
            )
        } else {
            draftPersistJob?.cancel()
            draftPersistJob = null
            pendingDraftPersist = null
            _state.value = CascadeChatState()
        }
    }

    internal fun mergeIncomingWithCachedPrefix(
        existing: List<CascadeStep>,
        incoming: List<CascadeStep>,
        preserveUnmatchedRecentSteers: Boolean = true,
        totalLengthHint: Int? = null,
        isSnapshotComplete: Boolean = true,
        steerSourceSteps: List<CascadeStep>? = null,
        writeSemantics: StepWriteSemantics? = null,
        approvedInterval: StepInterval? = null,
    ): List<CascadeStep> {
        if (incoming.isEmpty() && writeSemantics != StepWriteSemantics.ROLLBACK) return existing
        val canonicalIncoming = CascadeStep.canonicalizeSteps(incoming)
        if (existing.isEmpty()) return canonicalIncoming
        val canonicalExisting = CascadeStep.canonicalizeSteps(existing)
        val effectiveSemantics = writeSemantics ?: run {
            val firstIncomingIdx = canonicalIncoming.first().stepIndex
            val lastIncomingIdx = canonicalIncoming.last().stepIndex
            val firstExistingIdx = canonicalExisting.first().stepIndex
            val lastExistingIdx = canonicalExisting.last().stepIndex
            when {
                lastIncomingIdx + 1 < firstExistingIdx -> StepWriteSemantics.EARLIER_PAGE
                firstIncomingIdx > lastExistingIdx + 1 &&
                    (isSnapshotComplete || CascadeStep.hasContiguousStepRange(canonicalIncoming)) ->
                    StepWriteSemantics.AUTHORITATIVE_SNAPSHOT
                firstIncomingIdx < firstExistingIdx && lastIncomingIdx < lastExistingIdx -> StepWriteSemantics.EARLIER_PAGE
                isSnapshotComplete -> StepWriteSemantics.TAIL_REFRESH
                else -> StepWriteSemantics.LIVE_DELTA
            }
        }
        val mergedResult = CascadeStep.mergeStepSlicesWithSemantics(
            existing = canonicalExisting,
            incoming = canonicalIncoming,
            writeSemantics = effectiveSemantics,
            approvedInterval = approvedInterval,
            totalLengthHint = if (effectiveSemantics == StepWriteSemantics.ROLLBACK) totalLengthHint else null,
        )
        val baseMerged: List<CascadeStep> = if (effectiveSemantics == StepWriteSemantics.EARLIER_PAGE) {
            CascadeStep.contiguousTailSegment(mergedResult.steps)
        } else {
            mergedResult.steps
        }
        val steerSource = steerSourceSteps ?: existing
        val steeredExisting = steerSource.filter {
            it.type == CortexStepType.USER_INPUT &&
                it.deliveryStrategy == MessageDeliveryStrategy.NEXT_INVOCATION &&
                !it.userInput.isNullOrBlank()
        }
        if (steeredExisting.isEmpty()) return baseMerged

        // Match each steered user message by occurrence count (priorCount of identical normalized
        // user messages strictly before it) rather than a global text Set so repeated short phrases
        // like "ok" / "continue" never collide with earlier turns and disappear.
        val mergedUserIndicesByNormText = mutableMapOf<String, MutableList<Int>>()
        baseMerged.forEachIndexed { pos, step ->
            if (step.type == CortexStepType.USER_INPUT) {
                val norm = normalizeOptimisticPrompt(step.userInput)
                if (norm.isNotEmpty()) {
                    mergedUserIndicesByNormText.getOrPut(norm) { mutableListOf() }.add(pos)
                }
            }
        }
        val positionsToTag = mutableSetOf<Int>()
        val unmatchedSteers = mutableListOf<CascadeStep>()
        for (localSteer in steeredExisting) {
            val norm = normalizeOptimisticPrompt(localSteer.userInput)
            if (norm.isEmpty()) continue
            val priorCount = steerSource.count {
                it.type == CortexStepType.USER_INPUT &&
                    it.stepIndex < localSteer.stepIndex &&
                    normalizeOptimisticPrompt(it.userInput) == norm
            }
            val matchesInMerged = mergedUserIndicesByNormText[norm].orEmpty()
            if (matchesInMerged.size > priorCount) {
                positionsToTag.add(matchesInMerged[priorCount])
            } else {
                unmatchedSteers.add(localSteer)
            }
        }

        val tagged = if (positionsToTag.isEmpty()) {
            baseMerged
        } else {
            baseMerged.mapIndexed { pos, step ->
                if (pos in positionsToTag && step.deliveryStrategy == MessageDeliveryStrategy.UNSPECIFIED) {
                    step.copy(deliveryStrategy = MessageDeliveryStrategy.NEXT_INVOCATION)
                } else {
                    step
                }
            }
        }

        if (!preserveUnmatchedRecentSteers || unmatchedSteers.isEmpty()) return tagged

        // Keep recent optimistic mid-turn Steer steps visible while the active tool finishes before
        // the server injects them at the next model invocation.
        val nowMs = currentTimeMillis()
        val isActivelyStreaming = hasActiveOrPendingSteps(tagged)
        val maxKeepAgeMs = if (isActivelyStreaming) 600_000L else 300_000L
        val missingRecentSteers = unmatchedSteers.filter { localSteer ->
            val ageMs = nowMs - localSteer.createdAtEpochMs
            localSteer.createdAtEpochMs > 0L && ageMs in 0L..maxKeepAgeMs
        }
        if (missingRecentSteers.isEmpty()) return tagged
        var tailIdx = (tagged.maxOfOrNull { it.stepIndex } ?: -1) + 1
        val preservedTail = missingRecentSteers.map { steerStep ->
            val adjusted = steerStep.copy(stepIndex = tailIdx)
            tailIdx += 1
            adjusted
        }
        return tagged + preservedTail
    }

    internal fun replaceRepairedStep(
        cascadeId: String,
        step: CascadeStep,
        reason: StepDetailRepairReason = StepDetailRepairReason.DEFERRED_TOOL_DETAIL,
    ) {
        lastRepairReasonByCascadeId.update { it + (cascadeId to reason) }
        commitStepUpdate(
            cascadeId = cascadeId,
            incomingSteps = listOf(step),
            writeSemantics = StepWriteSemantics.DETAIL_REPAIR,
            approvedInterval = StepInterval(step.stepIndex, step.stepIndex + 1),
            readSource = ChatStepReadSource.DETAIL_REPAIR,
        )
    }

    private fun syncConfirmedServerStepsFromLocalMutation(cascadeId: String, updatedSteps: List<CascadeStep>) {
        if (cascadeId.isEmpty()) return
        val serverOnly = MessageEchoReconciler.extractConfirmedServerSteps(updatedSteps)
        confirmedServerStepsByCascadeId.update { prev ->
            if (prev.containsKey(cascadeId) || serverOnly.isNotEmpty()) {
                prev + (cascadeId to serverOnly)
            } else {
                prev
            }
        }
    }

    private fun compactStepsForDisk(steps: List<CascadeStep>): List<CascadeStep> =
        steps.map { step ->
            if (step.isQueuedInOutbox || step.attachedMedia.isEmpty()) {
                step
            } else {
                val compacted = step.attachedMedia.map { it.compactedForDiskCache() }
                if (compacted == step.attachedMedia) step else step.copy(attachedMedia = compacted)
            }
        }

    private suspend fun saveStepsToDisk(cascadeId: String, steps: List<CascadeStep>) {
        persistMutexFor(cascadeId).withLock {
            projectionStorage.saveSteps(cascadeId, compactStepsForDisk(steps))
            val curRev = contentRevision(cascadeId)
            val prevRev = persistedContentRevisionByCascadeId.value[cascadeId] ?: 0L
            persistedContentRevisionByCascadeId.update { it + (cascadeId to maxOf(prevRev, curRev)) }
            persistedHistoryEpochByCascadeId.update { it + (cascadeId to historyEpochVersion(cascadeId)) }
        }
    }

    private fun computeChangedInterval(previous: List<CascadeStep>, next: List<CascadeStep>): StepInterval? {
        if (previous == next) return null
        val prevByIdx = previous.associateBy { it.stepIndex }
        val nextByIdx = next.associateBy { it.stepIndex }
        var minIdx = Int.MAX_VALUE
        var maxIdx = Int.MIN_VALUE
        for ((idx, step) in nextByIdx) {
            if (prevByIdx[idx] != step) {
                if (idx < minIdx) minIdx = idx
                if (idx > maxIdx) maxIdx = idx
            }
        }
        for (idx in prevByIdx.keys) {
            if (idx !in nextByIdx) {
                if (idx < minIdx) minIdx = idx
                if (idx > maxIdx) maxIdx = idx
            }
        }
        return if (minIdx <= maxIdx) StepInterval(minIdx, maxIdx + 1) else null
    }

    private fun rememberAcknowledgedApproval(cascadeId: String, gate: CascadeStep, resolvedStatus: CortexStepStatus) {
        val entry = AcknowledgedApproval(gate, resolvedStatus, acknowledgedApprovalClock())
        acknowledgedApprovalsByCascadeId.update { map ->
            val kept = map[cascadeId].orEmpty().filterNot { it.gate.sameApprovalSlot(gate) }
            map + (cascadeId to (kept + entry).takeLast(16))
        }
    }

    /**
     * A page that still shows an acknowledged gate as WAITING (same slot, same pending action) was
     * fetched before the approval landed on the host: keep the acknowledged status. Entries retire
     * after the hold window; any newer gate (another step, or another command in the same slot)
     * is never matched by `samePendingAction`, so it still shows.
     */
    private fun holdAcknowledgedApprovals(cascadeId: String, steps: List<CascadeStep>): List<CascadeStep> {
        val entries = acknowledgedApprovalsByCascadeId.value[cascadeId]
        if (entries.isNullOrEmpty()) return steps
        val now = acknowledgedApprovalClock()
        val active = entries.filter { now - it.acknowledgedAtMs in 0..acknowledgedApprovalHoldMs }
        if (active.size != entries.size) {
            acknowledgedApprovalsByCascadeId.update { map ->
                val current = map[cascadeId].orEmpty().filter { it in active }
                if (current.isEmpty()) map - cascadeId else map + (cascadeId to current)
            }
        }
        if (active.isEmpty()) return steps
        return steps.map { step ->
            val held = active.firstOrNull { it.gate.stepIndex == step.stepIndex && it.gate.samePendingAction(step) }
            if (held != null) step.copy(status = held.resolvedStatus) else step
        }
    }

    private fun putSteps(
        cascadeId: String,
        steps: List<CascadeStep>,
        changedIntervalHint: StepInterval? = null,
    ) {
        val sanitized = holdAcknowledgedApprovals(
            cascadeId,
            CascadeStep.canonicalizeSteps(steps.map { it.sanitizingLegacyCorruptedMcpStep() }),
        )
        var attempts = 0
        while (attempts < 3) {
            attempts += 1
            val pendingBefore = pendingOptimisticTurnsByCascadeId.value[cascadeId].orEmpty()
            val candidate = if (pendingBefore.isNotEmpty() &&
                pendingBefore.any { turn -> sanitized.none { it.stepIndex == turn.step.stepIndex } }
            ) {
                CascadeStep.canonicalizeSteps(mergeRemoteStepsPreservingOptimisticTurn(cascadeId, sanitized))
            } else {
                sanitized
            }
            val pendingIndices = pendingOptimisticTurnsByCascadeId.value[cascadeId]
                ?.map { it.step.stepIndex }
                ?.toSet()
                .orEmpty()
            // Precompute merged steps and display items outside `_state.update` so CAS retries
            // never re-run O(N) `buildDisplayItems` work.
            val previousStepsSnapshot = _state.value.stepsByCascadeId[cascadeId].orEmpty()
            val merged = StepMediaAttachment.preserveLocalMediaAcrossSync(previousStepsSnapshot, candidate)
            val displayItems = CascadeDisplayItem.buildDisplayItems(merged)
            val nextRev = ++nextTimelineRevision
            val contentChanged = previousStepsSnapshot != merged
            if (contentChanged) unreadApprovalRequest.onStepsChanged(cascadeId, before = previousStepsSnapshot, after = merged)
            val nextContentRev = if (contentChanged) bumpContentRevision(cascadeId) else contentRevision(cascadeId)
            val computedChangedInterval = changedIntervalHint ?: computeChangedInterval(previousStepsSnapshot, merged)
            var racedWithNewOptimisticTurn = false
            _state.update { prev ->
                val livePending = pendingOptimisticTurnsByCascadeId.value[cascadeId].orEmpty()
                if (livePending != pendingBefore &&
                    livePending.any { turn -> merged.none { it.stepIndex == turn.step.stepIndex } }
                ) {
                    racedWithNewOptimisticTurn = true
                    return@update prev
                }
                val nextPendingMap = if (pendingIndices.isEmpty()) {
                    prev.pendingOptimisticStepIndicesByCascadeId - cascadeId
                } else {
                    prev.pendingOptimisticStepIndicesByCascadeId + (cascadeId to pendingIndices)
                }
                val nextChangedMap = if (computedChangedInterval != null) {
                    prev.lastChangedIntervalByCascadeId + (cascadeId to computedChangedInterval)
                } else {
                    prev.lastChangedIntervalByCascadeId
                }
                val existingExtra = prev.pendingSubagentWaitingStepsByCascadeId[cascadeId]
                val nextSubagentWaitingsMap = if (!existingExtra.isNullOrEmpty()) {
                    val prunedExtra = existingExtra.filter { ws ->
                        ws.isWaitingForUser &&
                            !CascadeStep.isResolvedOrSupersededMainWaitingStep(ws, merged, pendingIndices)
                    }
                    when {
                        prunedExtra == existingExtra -> prev.pendingSubagentWaitingStepsByCascadeId
                        prunedExtra.isEmpty() -> prev.pendingSubagentWaitingStepsByCascadeId - cascadeId
                        else -> prev.pendingSubagentWaitingStepsByCascadeId + (cascadeId to prunedExtra)
                    }
                } else {
                    prev.pendingSubagentWaitingStepsByCascadeId
                }
                val existingTopState = prev.historyPaginationTopStateByCascadeId[cascadeId]
                val mergedFirstIdx = merged.firstOrNull()?.stepIndex
                val nextTopStateMap = if (
                    existingTopState?.phase == HistoryPaginationPhase.RETRYABLE_ERROR &&
                    mergedFirstIdx != null &&
                    existingTopState.failedBeforeStepIndex != null &&
                    mergedFirstIdx < existingTopState.failedBeforeStepIndex
                ) {
                    prev.historyPaginationTopStateByCascadeId - cascadeId
                } else {
                    prev.historyPaginationTopStateByCascadeId
                }
                prev.copy(
                    stepsByCascadeId = prev.stepsByCascadeId + (cascadeId to merged),
                    displayItemsByCascadeId = prev.displayItemsByCascadeId + (cascadeId to displayItems),
                    timelineRevisionByCascadeId = prev.timelineRevisionByCascadeId + (cascadeId to nextRev),
                    contentRevisionByCascadeId = prev.contentRevisionByCascadeId + (cascadeId to nextContentRev),
                    lastChangedIntervalByCascadeId = nextChangedMap,
                    pendingOptimisticStepIndicesByCascadeId = nextPendingMap,
                    pendingSubagentWaitingStepsByCascadeId = nextSubagentWaitingsMap,
                    historyPaginationTopStateByCascadeId = nextTopStateMap,
                )
            }
            if (!racedWithNewOptimisticTurn) break
        }
        if (_state.value.stepsByCascadeId.size > CacheBudgetConfig.NORMAL.maxConversations) {
            enforceMemoryBudget(MemoryPressureLevel.NORMAL)
        }
    }

    internal suspend fun migrateLocalSteps(oldId: String, newId: String) {
        aliasSendChain(oldId, newId)
        pendingOptimisticTurnsByCascadeId.update { prev ->
            val migratedTurns = prev[oldId]?.map { turn ->
                turn.copy(
                    isBrandNewSession = true,
                    identity = turn.identity.copy(cascadeId = newId),
                    step = turn.step.copy(cascadeId = newId),
                )
            }
            if (migratedTurns.isNullOrEmpty()) {
                prev - oldId
            } else {
                val existingNew = prev[newId].orEmpty()
                val mergedTurns = existingNew + migratedTurns.filter { m -> existingNew.none { it.clientMessageId == m.clientMessageId } }
                (prev - oldId) + (newId to mergedTurns)
            }
        }
        confirmedMappingsByCascadeId.update { prev ->
            val oldMappings = prev[oldId] ?: return@update prev
            val moved = oldMappings.mapValues { (_, m) -> m.copy(cascadeId = newId) }
            val existingNew = prev[newId].orEmpty()
            (prev - oldId) + (newId to (existingNew + moved))
        }
        val migratedConfirmed = confirmedServerStepsByCascadeId.value[oldId]
            ?.map { it.copy(cascadeId = newId) }
        if (migratedConfirmed != null) {
            confirmedServerStepsByCascadeId.update { prev ->
                (prev - oldId) + (newId to migratedConfirmed)
            }
        } else {
            confirmedServerStepsByCascadeId.update { it - oldId }
        }
        val migratedRange = stepRangeCacheByCascadeId.value[oldId]
            ?.mapValues { (_, s) -> s.copy(cascadeId = newId) }
        if (migratedRange != null) {
            stepRangeCacheByCascadeId.update { prev ->
                val merged = LinkedHashMap<Int, CascadeStep>(migratedRange.size + (prev[newId]?.size ?: 0))
                merged.putAll(migratedRange)
                prev[newId]?.let { merged.putAll(it) }
                (prev - oldId) + (newId to merged)
            }
        } else {
            stepRangeCacheByCascadeId.update { it - oldId }
        }
        val oldMigrated = _state.value.stepsByCascadeId[oldId].orEmpty().map { it.copy(cascadeId = newId) }
        val existingNew = _state.value.stepsByCascadeId[newId].orEmpty()
        val finalSteps = if (existingNew.isNotEmpty()) {
            mergeRemoteStepsPreservingOptimisticTurn(newId, existingNew)
        } else {
            oldMigrated
        }
        val display = CascadeDisplayItem.buildDisplayItems(finalSteps)
        var migratedFailed: FailedSendRequest? = null
        val oldDraftKey = canonicalDraftKey(oldId)
        val newDraftKey = canonicalDraftKey(newId)
        var migratedHome = ComposerDraft.EMPTY
        var migratedDrafts: Map<String, ComposerDraft> = emptyMap()
        var shouldPersistMigratedDraft = false
        _state.update { prev ->
            val nextSteps = prev.stepsByCascadeId.toMutableMap().apply {
                remove(oldId)
                put(newId, finalSteps)
            }
            val nextDisplay = prev.displayItemsByCascadeId.toMutableMap().apply {
                remove(oldId)
                put(newId, display)
            }
            val nextFailed = prev.lastFailedSendByCascadeId.toMutableMap().apply {
                remove(oldId)?.let {
                    val moved = it.copy(cascadeId = newId, isOptimisticDraft = false)
                    migratedFailed = moved
                    put(newId, moved)
                }
            }
            val nextRetrying = prev.retryingOutboxByCascadeId.toMutableMap().apply {
                remove(oldId)?.let { put(newId, it.copy(cascadeId = newId)) }
            }
            val nextMigrations = LinkedHashMap(prev.lastMigratedCascadeIds).apply {
                put(oldId, newId)
                while (size > 16) {
                    keys.firstOrNull()?.let(::remove)
                }
            }
            val nextDrafts = if (oldDraftKey.isNotEmpty() && oldDraftKey != newDraftKey && oldDraftKey in prev.draftObjectsByCascadeId) {
                LinkedHashMap(prev.draftObjectsByCascadeId).apply {
                    val carried = remove(oldDraftKey)
                    if (carried != null && newDraftKey.isNotEmpty() && !containsKey(newDraftKey)) {
                        put(newDraftKey, carried)
                    }
                }
            } else {
                prev.draftObjectsByCascadeId
            }
            shouldPersistMigratedDraft = nextDrafts != prev.draftObjectsByCascadeId
            migratedHome = prev.homeDraft
            migratedDrafts = nextDrafts
            prev.copy(
                activeCascadeId = if (prev.activeCascadeId == oldId || prev.activeCascadeId.isEmpty()) newId else prev.activeCascadeId,
                stepsByCascadeId = nextSteps,
                displayItemsByCascadeId = nextDisplay,
                lastFailedSendByCascadeId = nextFailed,
                retryingOutboxByCascadeId = nextRetrying,
                lastMigratedCascadeIds = nextMigrations,
                draftObjectsByCascadeId = nextDrafts,
            )
        }
        if (migratedFailed != null) {
            projectionStorage.removeFailedSend(oldId)
            projectionStorage.saveFailedSend(migratedFailed!!)
        }
        if (shouldPersistMigratedDraft && !isVerificationMode) {
            persistDraftsImmediately(homeDraft = migratedHome, conversationDrafts = migratedDrafts)
        }
        if (finalSteps.isNotEmpty()) {
            saveStepsToDisk(newId, finalSteps)
        }
        if (oldId.isNotBlank() && oldId != newId) {
            projectionStorage.removeSteps(oldId)
        }
    }

    private suspend fun markStepQueued(
        cascadeId: String,
        stepIndex: Int,
        queued: Boolean,
        persistToDisk: Boolean = true,
    ) {
        pendingOptimisticTurnsByCascadeId.update { prev ->
            val existingTurns = prev[cascadeId] ?: return@update prev
            val updatedTurns = existingTurns.map { turn ->
                if (turn.step.stepIndex == stepIndex) {
                    turn.copy(step = turn.step.copy(isQueuedInOutbox = queued))
                } else {
                    turn
                }
            }
            prev + (cascadeId to updatedTurns)
        }
        val current = _state.value.stepsByCascadeId[cascadeId] ?: return
        val updated = current.map { step ->
            if (step.stepIndex == stepIndex && step.type == CortexStepType.USER_INPUT) {
                step.copy(isQueuedInOutbox = queued)
            } else {
                step
            }
        }
        putSteps(cascadeId, updated)
        if (persistToDisk) {
            saveStepsToDisk(cascadeId, updated)
        }
    }

    private fun normalizeOptimisticPrompt(text: String?): String =
        MessageEchoReconciler.normalizePrompt(text)

    private fun optimisticPromptMatchesRemote(remoteInput: String?, normalizedOptimistic: String): Boolean =
        MessageEchoReconciler.promptCompatible(normalizedOptimistic, remoteInput)

    /**
     * Reconciles confirmed server steps with local pending optimistic turns via [MessageEchoReconciler]
     * so confirmed turns replace pending placeholders atomically with stable `localDisplayId` and
     * zero duplicate tail appends.
     */
    private fun mergeRemoteStepsPreservingOptimisticTurn(
        cascadeId: String,
        remoteSteps: List<CascadeStep>,
        source: StepMergeSource = StepMergeSource.STREAM_DELTA,
    ): List<CascadeStep> {
        if (cascadeId.isEmpty()) return remoteSteps
        val pendingBeforeList = pendingOptimisticTurnsByCascadeId.value[cascadeId].orEmpty()
        val serverPendingSteers = serverPendingSteersByCascadeId.value[cascadeId].orEmpty()
        if (remoteSteps.isEmpty() && pendingBeforeList.isEmpty() && serverPendingSteers.isEmpty()) return remoteSteps
        val revBefore = stepMergeRevisionByCascadeId.value[cascadeId] ?: 0L
        val confirmedBeforeCount = confirmedServerSteps(cascadeId).size
        val cleanRemote = MessageEchoReconciler.extractConfirmedServerSteps(remoteSteps)
        val mediaPreservedRemoteSteps = StepMediaAttachment.preserveLocalMediaAcrossSync(
            previous = _state.value.stepsByCascadeId[cascadeId].orEmpty(),
            incoming = cleanRemote,
        )
        val mappings = confirmedMappingsByCascadeId.value[cascadeId].orEmpty()
        val result = MessageEchoReconciler.reconcile(
            cascadeId = cascadeId,
            confirmedServerSteps = mediaPreservedRemoteSteps,
            pendingMessages = pendingBeforeList,
            confirmedMappings = mappings,
            source = source,
            accountScope = activeAccountScopeKey.value,
            hostId = hostScopeByCascadeId.value[cascadeId].orEmpty(),
            hasFailedSend = _state.value.lastFailedSendByCascadeId.containsKey(cascadeId),
            diagnostics = messageDeliveryDiagnostics,
        )
        confirmedServerStepsByCascadeId.update { it + (cascadeId to result.confirmedServerSteps) }
        pendingOptimisticTurnsByCascadeId.update { prev ->
            if (result.remainingPending.isEmpty()) {
                prev - cascadeId
            } else {
                prev + (cascadeId to result.remainingPending)
            }
        }
        confirmedMappingsByCascadeId.update { prev ->
            if (result.confirmedMappings.isEmpty()) {
                prev - cascadeId
            } else {
                prev + (cascadeId to result.confirmedMappings)
            }
        }
        val revAfter = revBefore + 1L
        stepMergeRevisionByCascadeId.update { it + (cascadeId to revAfter) }
        messageDeliveryDiagnostics.recordMerge(
            cascadeId = cascadeId,
            source = source.wireTag,
            revisionBefore = revBefore,
            revisionAfter = revAfter,
            confirmedBefore = confirmedBeforeCount,
            confirmedAfter = result.confirmedServerSteps.size,
            pendingBefore = pendingBeforeList.size,
            pendingAfter = result.remainingPending.size,
            tailPreserved = result.tailPreserved,
            staleRejected = false,
            duplicateCandidates = result.duplicateCandidateCount,
        )
        return appendUnmatchedServerPendingSteers(
            cascadeId = cascadeId,
            presentationSteps = result.presentationSteps,
            serverPendingSteers = serverPendingSteers,
        )
    }

    private fun appendUnmatchedServerPendingSteers(
        cascadeId: String,
        presentationSteps: List<CascadeStep>,
        serverPendingSteers: List<PendingAgentMessage>,
    ): List<CascadeStep> {
        if (serverPendingSteers.isEmpty()) return presentationSteps
        val existingClientIds = hashSetOf<String>()
        val existingServerMsgIds = hashSetOf<String>()
        val latestConfirmedUserStepCreatedAt = presentationSteps
            .lastOrNull { it.type == CortexStepType.USER_INPUT && !it.isOptimisticLocal }
            ?.createdAtEpochMs ?: 0L
        val optimisticSteerTexts = mutableListOf<String>()
        for (step in presentationSteps) {
            step.clientMessageId?.trim()?.takeIf { it.isNotEmpty() }?.let { existingClientIds.add(it) }
            step.serverMessageId?.trim()?.takeIf { it.isNotEmpty() }?.let { existingServerMsgIds.add(it) }
            if (step.type == CortexStepType.USER_INPUT && step.isOptimisticLocal && step.deliveryStrategy.isSteer) {
                step.userInput?.trim()?.takeIf { it.isNotEmpty() }?.let { optimisticSteerTexts.add(it) }
            }
        }
        val toAppend = mutableListOf<CascadeStep>()
        var nextIndex = (presentationSteps.maxOfOrNull { it.stepIndex } ?: -1) + 1
        for (pending in serverPendingSteers) {
            val cleanSrvId = pending.id.trim().takeIf { it.isNotEmpty() }
            val cleanClientId = pending.clientMessageId?.trim()?.takeIf { it.isNotEmpty() }
            if (cleanSrvId != null && cleanSrvId in existingServerMsgIds) continue
            if (cleanClientId != null && cleanClientId in existingClientIds) continue
            // Match Antigravity Browser E5d: if a confirmed USER_INPUT step already landed at or after
            // this pending message's creation timestamp with the same text, don't duplicate it.
            val normText = pending.text.trim()
            if (pending.createdAtEpochMs > 0L && latestConfirmedUserStepCreatedAt >= pending.createdAtEpochMs &&
                presentationSteps.any { s ->
                    s.type == CortexStepType.USER_INPUT &&
                        !s.isOptimisticLocal &&
                        s.createdAtEpochMs >= pending.createdAtEpochMs &&
                        s.userInput?.trim() == normText
                }
            ) {
                continue
            }
            // If an optimistic local Steer bubble with identical text is already displayed (before server
            // echoes clientMessageId), avoid showing a duplicate bubble while keeping the local one.
            val optIdx = optimisticSteerTexts.indexOf(normText)
            if (optIdx >= 0) {
                optimisticSteerTexts.removeAt(optIdx)
                continue
            }
            val baseStep = pending.step
            val syntheticStep = if (baseStep != null) {
                baseStep.copy(
                    cascadeId = cascadeId,
                    stepIndex = nextIndex,
                    type = CortexStepType.USER_INPUT,
                    status = CortexStepStatus.DONE,
                    deliveryStrategy = MessageDeliveryStrategy.NEXT_INVOCATION,
                    serverMessageId = cleanSrvId ?: baseStep.serverMessageId,
                    clientMessageId = cleanClientId ?: baseStep.clientMessageId,
                    localDisplayId = "srv-pending-${cleanSrvId ?: cleanClientId ?: nextIndex}",
                    isOptimisticLocal = true,
                )
            } else {
                CascadeStep(
                    cascadeId = cascadeId,
                    stepIndex = nextIndex,
                    type = CortexStepType.USER_INPUT,
                    status = CortexStepStatus.DONE,
                    createdAtEpochMs = pending.createdAtEpochMs,
                    userInput = pending.text,
                    attachedMentions = pending.attachments.map { it.label },
                    deliveryStrategy = MessageDeliveryStrategy.NEXT_INVOCATION,
                    serverMessageId = cleanSrvId,
                    clientMessageId = cleanClientId,
                    localDisplayId = "srv-pending-${cleanSrvId ?: cleanClientId ?: nextIndex}",
                    isOptimisticLocal = true,
                )
            }
            toAppend.add(syntheticStep)
            nextIndex += 1
        }
        return if (toAppend.isEmpty()) presentationSteps else presentationSteps + toAppend
    }

    private fun updateRetryingOutboxStatus(status: OutboxRetryStatus) {
        if (status.cascadeId.isBlank()) return
        _state.update { prev ->
            prev.copy(retryingOutboxByCascadeId = prev.retryingOutboxByCascadeId + (status.cascadeId to status))
        }
    }

    private fun formatSendBannerMessage(detail: String): String {
        val trimmed = detail.trim()
        if (trimmed.isEmpty()) return "Failed to send message."
        if (trimmed.lowercase().startsWith("failed to send message:")) return trimmed
        return "Failed to send message: $trimmed"
    }

    private suspend fun refreshOutboxCount() {
        val pending = projectionStorage.loadPendingOutbox()
        val activeOutboxCids = pending
            .filter { it.kind == OutboxPayloadKind.USER_MESSAGE }
            .map { it.cascadeId }
            .toSet()
        _state.update { prev ->
            val prunedRetrying = prev.retryingOutboxByCascadeId.filterKeys { it in activeOutboxCids }
            prev.copy(
                pendingOutboxCount = pending.size,
                retryingOutboxByCascadeId = prunedRetrying,
            )
        }
    }

    /**
     * Stricter outbox-queuing policy for non-idempotent `StartCascade` failures before the server
     * returns a `cascadeId`. Ambiguous online transport/gateway drops (`502`, `504`, `IOException`,
     * connection lost/reset, timeouts) may already have created an empty `Untitled Conversation` on
     * Desktop, so never silently auto-retry them 4x in the background; reserve auto-retry strictly
     * for confirmed pre-execution rejections (device offline, `INSTANCE_NOT_REGISTERED`, or HTTP `503`).
     */
    private fun isAmbiguousMidFlightTunnelDrop(e: Throwable): Boolean =
        e is AntigravityRpcError.HttpError &&
            e.body.contains("tunnel session closed", ignoreCase = true)

    internal fun shouldQueueOptimisticDraftStartFailureInOutbox(
        e: Throwable,
        isDeviceNetworkReachable: Boolean,
    ): Boolean {
        if (!isDeviceNetworkReachable) return true
        if (isAmbiguousMidFlightTunnelDrop(e)) return false
        if (ProtocolCompatibilityEngine.isInstanceNotRegisteredError(e)) return true
        return e is AntigravityRpcError.HttpError && (e.statusCode == 503 || e.isNotSent)
    }

    /**
     * Returns `true` when an online send failure occurred mid-flight after dispatch where Desktop
     * may already have received and executed the instruction before the response dropped.
     */
    internal fun isAmbiguousMidFlightSendError(
        e: Throwable,
        isDeviceNetworkReachable: Boolean,
    ): Boolean {
        if (!isDeviceNetworkReachable || e is MissingSkillException) return false
        if (e is AntigravityRpcError.HttpError && e.isNotSent) return false
        if (isAmbiguousMidFlightTunnelDrop(e)) return true
        if (ProtocolCompatibilityEngine.isInstanceNotRegisteredError(e)) return false
        return when (e) {
            is AntigravityRpcError.HttpError -> {
                if (e.statusCode == 503 && e.body.contains("Selected Antigravity Desktop host is offline", ignoreCase = true)) {
                    false
                } else {
                    e.statusCode == 408 ||
                        e.statusCode == 500 ||
                        e.statusCode == 502 ||
                        e.statusCode == 503 ||
                        e.statusCode == 504 ||
                        isOnlineRequestTimeoutMessage(e.body)
                }
            }
            is AntigravityRpcError.Unauthorized -> false
            is AntigravityRpcError -> false
            else -> {
                val msg = e.message.orEmpty().lowercase()
                isOnlineRequestTimeoutMessage(msg) ||
                    msg.contains("connection reset") ||
                    msg.contains("connection lost") ||
                    msg.contains("broken pipe") ||
                    msg.contains("eof") ||
                    msg.contains("socket") ||
                    msg.contains("ioexception")
            }
        }
    }

    internal fun shouldQueueSendFailureInOutbox(
        e: Throwable,
        isDeviceNetworkReachable: Boolean,
    ): Boolean {
        if (e is MissingSkillException) return false
        if (!isDeviceNetworkReachable) return true
        if (isAmbiguousMidFlightTunnelDrop(e)) return false
        return when (e) {
            is AntigravityRpcError.HttpError -> {
                if (e.statusCode == 408 || e.statusCode == 413) {
                    false
                } else if (e.statusCode == 504 && isOnlineRequestTimeoutMessage(e.body)) {
                    false
                } else {
                    // Existing-chat 502/503/non-timeout-504/INSTANCE_NOT_REGISTERED entries are queued
                    // with `wasDispatchedOnline = true` + `baselineMaxStepIndex` + `clientMessageId`,
                    // so `replayPendingOutbox` ALWAYS runs the bounded reconciliation probe before retrying.
                    e.statusCode in setOf(502, 503, 504) ||
                        ProtocolCompatibilityEngine.isInstanceNotRegisteredError(e)
                }
            }
            is AntigravityRpcError.Unauthorized,
            is AntigravityRpcError.DecodingError,
            is AntigravityRpcError.InteractionRejected,
            is AntigravityRpcError.InvalidEndpoint -> false
            else -> !isOnlineRequestTimeoutException(e)
        }
    }

    private fun isOnlineRequestTimeoutMessage(raw: String): Boolean {
        val lower = raw.lowercase()
        if (lower.contains("connect timed out") || lower.contains("connection timed out")) {
            return false
        }
        return lower.contains("antigravity cloud timed out") ||
            lower.contains("the request timed out") ||
            lower.contains("request timeout") ||
            lower.contains("deadline exceeded") ||
            lower.contains("timed out") ||
            lower.contains("timeout")
    }

    private fun isOnlineRequestTimeoutException(root: Throwable): Boolean {
        var cur: Throwable? = root
        var depth = 0
        while (cur != null && depth < 6) {
            val simpleName = cur::class.simpleName.orEmpty()
            if (simpleName.contains("ConnectTimeout", ignoreCase = true)) {
                return false
            }
            val msgLower = cur.message?.lowercase().orEmpty()
            if (msgLower.contains("connect timed out") || msgLower.contains("connection timed out")) {
                return false
            }
            if (simpleName == "HttpRequestTimeoutException" ||
                simpleName == "SocketTimeoutException" ||
                simpleName == "TimeoutCancellationException"
            ) {
                return true
            }
            if (msgLower.contains("the request timed out") ||
                msgLower.contains("request timeout") ||
                msgLower.contains("request timed out") ||
                msgLower.contains("read timed out") ||
                msgLower.contains("write timed out") ||
                msgLower.contains("code=-1001")
            ) {
                return true
            }
            cur = cur.cause
            depth += 1
        }
        return false
    }

    private fun persistDrafts(
        homeDraft: ComposerDraft,
        conversationDrafts: Map<String, ComposerDraft>,
    ) {
        val normalizedHome = normalizePersistedDraftObject(homeDraft)
        val entries = conversationDrafts.entries.mapNotNull { (id, draftObj) ->
            val normalizedId = canonicalDraftKey(id)
            val normalized = normalizePersistedDraftObject(draftObj)
            if (normalizedId.isEmpty() || normalized == null) {
                null
            } else {
                PersistedConversationDraft(
                    id = normalizedId,
                    text = normalized.plainText,
                    parts = normalized.parts.takeIf { normalized.hasNames },
                )
            }
        }
        if (normalizedHome == null && entries.isEmpty()) {
            preferencesStore.putString(KEY_COMPOSER_DRAFTS, null)
            return
        }
        val encoded = runCatching {
            draftsJson.encodeToString(
                PersistedComposerDraftsPayload(
                    home = normalizedHome?.plainText,
                    homeParts = normalizedHome?.parts?.takeIf { normalizedHome.hasNames },
                    conversations = entries.takeLast(MAX_PERSISTED_CONVERSATION_DRAFTS),
                )
            )
        }.getOrNull()
        preferencesStore.putString(KEY_COMPOSER_DRAFTS, encoded)
    }

    public companion object {
        /** How long the check before a retry waits for a first answer, and for one that is still being delivered. */
        private const val DELIVERY_READ_TIMEOUT_MS = 6_000L
        private const val DELIVERY_READ_MAX_MS = 25_000L
        private const val AUTO_DELIVERY_CHECK_COOLDOWN_MS = 15_000L

        public const val DEFAULT_STEP_CACHE_SOFT_TTL_MS: Long = 120_000L
        internal const val KEY_COMPOSER_DRAFTS: String = "antigravity.kmp.composerDrafts.v1"
        internal const val MAX_PERSISTED_CONVERSATION_DRAFTS: Int = 50
        internal const val MAX_PERSISTED_DRAFT_CHARS: Int = 16_000
        internal const val MAX_RANGE_CACHE_STEPS_PER_CASCADE: Int = 4_096
        internal const val MAX_RANGE_CACHE_CASCADES: Int = 24

        private val draftsJson = Json {
            ignoreUnknownKeys = true
            encodeDefaults = false
        }

        /** The phone refused the request itself or never got it onto the network; the host cannot have seen it. */
        internal fun isRefusedBeforeSending(error: Throwable): Boolean {
            val http = error as? AntigravityRpcError.HttpError ?: return false
            return http.isNotSent || http.isLocalCircuitOpen ||
                (http.statusCode == 503 && http.body.contains("Selected Antigravity Desktop host is offline", ignoreCase = true))
        }

        internal fun isLocalHostOfflineSyncError(error: Throwable): Boolean {
            if (ProtocolCompatibilityEngine.isInstanceNotRegisteredError(error)) {
                return true
            }
            val http = error as? AntigravityRpcError.HttpError ?: return false
            if (http.statusCode != 503) return false
            val lower = http.body.lowercase()
            return lower.contains("desktop host is offline") ||
                lower.contains("host is offline") ||
                lower.contains("no reachable") ||
                lower.contains("is currently offline") ||
                lower.contains("no active backend")
        }

        internal fun canonicalDraftKey(cascadeId: String): String =
            AntigravityCloudDetector.bareCascadeIdentifier(cascadeId)

        private fun normalizePersistedDraft(text: String?): String? {
            if (text.isNullOrBlank()) return null
            return if (text.length > MAX_PERSISTED_DRAFT_CHARS) {
                text.take(MAX_PERSISTED_DRAFT_CHARS)
            } else {
                text
            }
        }

        private fun normalizePersistedDraftObject(draft: ComposerDraft?): ComposerDraft? {
            if (draft == null || draft.isBlank) return null
            val plain = draft.plainText
            return if (plain.length > MAX_PERSISTED_DRAFT_CHARS) {
                ComposerDraft.plain(plain.take(MAX_PERSISTED_DRAFT_CHARS))
            } else {
                draft
            }
        }

        private fun updateConversationDraftObjectMap(
            current: Map<String, ComposerDraft>,
            key: String,
            draft: ComposerDraft,
        ): Map<String, ComposerDraft> {
            val normalized = normalizePersistedDraftObject(draft)
            if (normalized == null) {
                return if (key in current) current - key else current
            }
            if (current[key] == normalized && current.keys.lastOrNull() == key) {
                return current
            }
            val ordered = LinkedHashMap<String, ComposerDraft>(current.size + 1)
            for ((k, v) in current) {
                if (k != key) {
                    ordered[k] = v
                }
            }
            ordered[key] = normalized
            while (ordered.size > MAX_PERSISTED_CONVERSATION_DRAFTS) {
                val eldest = ordered.keys.firstOrNull() ?: break
                ordered.remove(eldest)
            }
            return ordered
        }

        private fun loadPersistedDrafts(
            preferencesStore: KeyValuePreferencesStore,
        ): Pair<ComposerDraft, Map<String, ComposerDraft>> {
            val raw = preferencesStore.getString(KEY_COMPOSER_DRAFTS) ?: return ComposerDraft.EMPTY to emptyMap()
            val payload = runCatching {
                draftsJson.decodeFromString<PersistedComposerDraftsPayload>(raw)
            }.getOrNull() ?: return ComposerDraft.EMPTY to emptyMap()
            val home = when {
                !payload.homeParts.isNullOrEmpty() -> normalizePersistedDraftObject(ComposerDraft.of(payload.homeParts)) ?: ComposerDraft.EMPTY
                else -> normalizePersistedDraft(payload.home)?.let { ComposerDraft.fromLegacy(it).first } ?: ComposerDraft.EMPTY
            }
            val conversations = LinkedHashMap<String, ComposerDraft>()
            for (entry in payload.conversations) {
                val key = canonicalDraftKey(entry.id)
                val draftObj = when {
                    !entry.parts.isNullOrEmpty() -> normalizePersistedDraftObject(ComposerDraft.of(entry.parts))
                    else -> normalizePersistedDraft(entry.text)?.let { ComposerDraft.fromLegacy(it).first }
                }
                if (key.isNotEmpty() && draftObj != null) {
                    conversations.remove(key)
                    conversations[key] = draftObj
                }
            }
            while (conversations.size > MAX_PERSISTED_CONVERSATION_DRAFTS) {
                val eldest = conversations.keys.firstOrNull() ?: break
                conversations.remove(eldest)
            }
            return home to conversations
        }
    }
}

@Serializable
private data class PersistedConversationDraft(
    val id: String,
    val text: String,
    val parts: List<ComposerDraftPart>? = null,
)

@Serializable
private data class PersistedComposerDraftsPayload(
    val home: String? = null,
    val homeParts: List<ComposerDraftPart>? = null,
    val conversations: List<PersistedConversationDraft> = emptyList(),
)

/**
 * Matches only unsynced client-side optimistic draft IDs:
 * - KMP / Android drafts: `cascade-new-<timestamp>-<rand>`
 * - iOS drafts: `cas-<8hex>` (12 chars, generated via `UUID().uuidString.prefix(8)`)
 * Does NOT match server or fixture IDs like `cas-rate-limiter` or `cas-coordinator-stream-1`.
 */
internal fun isOptimisticLocalDraftId(cascadeId: String): Boolean {
    if (cascadeId.startsWith("cascade-new-")) return true
    if (cascadeId.length == 12 && cascadeId.startsWith("cas-")) {
        for (i in 4 until 12) {
            val c = cascadeId[i]
            val isHex = (c in '0'..'9') || (c in 'a'..'f') || (c in 'A'..'F')
            if (!isHex) return false
        }
        return true
    }
    return false
}
