package dev.antigravity.shared.domain

import dev.antigravity.shared.model.AttachmentMatchSignature
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.MessageDeliveryStrategy
import dev.antigravity.shared.model.MessageIdentity
import dev.antigravity.shared.model.StepMediaAttachment
import dev.antigravity.shared.model.StepMergeSource
import dev.antigravity.shared.protocol.MessageDeliveryAnomalyKind
import dev.antigravity.shared.protocol.MessageDeliveryDiagnostics
import dev.antigravity.shared.protocol.currentTimeMillis

/**
 * Local pending user turn owned by `PendingMessageStore` (strictly separated from `ServerStepStore`).
 * Keyed uniquely by [identity.clientMessageId] and ordered by [identity.sendSequence].
 */
public data class PendingMessageRecord(
    public val identity: MessageIdentity,
    public val baselineMaxStepIndex: Int,
    public val preExistingUserStepIndices: Set<Int>,
    public val normalizedPrompt: String,
    public val attachmentSignature: AttachmentMatchSignature,
    public val isBrandNewSession: Boolean,
    public val deliveryState: SendDeliveryState = SendDeliveryState.SENDING,
    public val step: CascadeStep,
    public val expiresAtEpochMs: Long,
    public val baselineMinLoadedStepIndex: Int? = null,
    public val baselineFromConfirmedSteps: Boolean = false,
) {
    public val clientMessageId: String get() = identity.clientMessageId
    public val sendSequence: Long get() = identity.sendSequence
    public val localDisplayId: String get() = identity.localDisplayId

    /** The send did not succeed, so only finding this very message on the host proves that it arrived. */
    internal val isUndelivered: Boolean
        get() = deliveryState == SendDeliveryState.FAILED ||
            deliveryState == SendDeliveryState.UNKNOWN_PENDING_RECONCILIATION
}

/**
 * Permanent client-to-server identity mapping established once a local turn is confirmed by the server.
 * Preserves stable [localDisplayId], [deliveryStrategy], and local preview media across syncs.
 */
public data class ConfirmedMessageMapping(
    public val clientMessageId: String,
    public val accountScope: String = "",
    public val hostId: String = "",
    public val cascadeId: String,
    public val serverStepIndex: Int,
    public val serverMessageId: String? = null,
    public val localDisplayId: String,
    public val deliveryStrategy: MessageDeliveryStrategy = MessageDeliveryStrategy.UNSPECIFIED,
    public val localMedia: List<StepMediaAttachment> = emptyList(),
    public val localMentions: List<String> = emptyList(),
    public val normalizedPrompt: String = "",
    public val confirmedAtEpochMs: Long = currentTimeMillis(),
)

/** Result of one atomic reconciliation transaction. */
public data class ReconcileResult(
    public val confirmedServerSteps: List<CascadeStep>,
    public val presentationSteps: List<CascadeStep>,
    public val remainingPending: List<PendingMessageRecord>,
    public val confirmedMappings: Map<String, ConfirmedMessageMapping>,
    public val newlyConfirmedClientMessageIds: Set<String>,
    public val duplicateCandidateCount: Int = 0,
    public val tailPreserved: Boolean = true,
)

/**
 * Single authoritative reconciler for server steps, local pending turns, outbox/failed entries,
 * and confirmed identity mappings.
 *
 * Enforces INV-01..INV-10:
 * - Strictly separates confirmed server steps from unconfirmed local turns (`!isOptimisticLocal`).
 * - Evidence-ranked 1-to-1 matching (P0 clientMessageId -> P1 serverMessageId -> P2 identity map ->
 *   P3 content+attachment+order+baseline/drift -> P4 preserve safely without blind duplicate re-append).
 * - Preserves repeated identical user sends (`A -> Step 215`, `B -> Step 218`) without text-based dedup.
 * - Preserves stable `localDisplayId` and local media previews across confirmation in one atomic pass.
 */
public object MessageEchoReconciler {

    public fun normalizePrompt(text: String?): String =
        text.orEmpty()
            .trim()
            .lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .joinToString(" ")
            .lowercase()

    public fun isSyntheticAttachmentPrompt(normalized: String): Boolean =
        normalized.startsWith("inspect attached context:")

    /** Strictly strips unconfirmed local placeholders so they never enter `ServerStepStore`. */
    public fun extractConfirmedServerSteps(steps: List<CascadeStep>): List<CascadeStep> {
        if (steps.isEmpty()) return emptyList()
        return CascadeStep.canonicalizeSteps(
            steps.filter { !it.isOptimisticLocal && !it.isQueuedInOutbox },
        )
    }

    /**
     * Source-aware merge for `ServerStepStore`.
     * Never accepts `isOptimisticLocal` steps, never lets `HISTORY_PAGE` drop newer tail steps,
     * and never lets `DISK_CACHE` overwrite fresher live server steps.
     */
    public fun mergeServerSteps(
        existingConfirmed: List<CascadeStep>,
        incomingSteps: List<CascadeStep>,
        source: StepMergeSource,
        totalLengthHint: Int? = null,
        isSnapshotComplete: Boolean = true,
    ): Pair<List<CascadeStep>, Boolean> {
        val cleanExisting = extractConfirmedServerSteps(existingConfirmed)
        val cleanIncoming = extractConfirmedServerSteps(incomingSteps)
        if (cleanIncoming.isEmpty()) {
            val trimmed = if (source != StepMergeSource.HISTORY_PAGE &&
                source != StepMergeSource.DISK_CACHE &&
                totalLengthHint != null &&
                totalLengthHint >= 0
            ) {
                cleanExisting.filter { it.stepIndex < totalLengthHint }
            } else {
                cleanExisting
            }
            return trimmed to true
        }
        if (cleanExisting.isEmpty()) {
            return cleanIncoming to true
        }

        val firstExistingIdx = cleanExisting.first().stepIndex
        val lastExistingIdx = cleanExisting.last().stepIndex
        val firstIncomingIdx = cleanIncoming.first().stepIndex
        val lastIncomingIdx = cleanIncoming.last().stepIndex

        return when (source) {
            StepMergeSource.HISTORY_PAGE -> {
                // History pagination ONLY fills missing/earlier indices and NEVER drops or overwrites
                // newer confirmed tail steps.
                val byIndex = LinkedHashMap<Int, CascadeStep>(cleanExisting.size + cleanIncoming.size)
                for (step in cleanIncoming) {
                    byIndex[step.stepIndex] = step
                }
                for (step in cleanExisting) {
                    // Existing live/newer confirmed steps win for any index already at or past existing start.
                    byIndex[step.stepIndex] = step
                }
                val merged = byIndex.values.sortedBy { it.stepIndex }
                val tailPreserved = merged.last().stepIndex >= lastExistingIdx
                merged to tailPreserved
            }

            StepMergeSource.DISK_CACHE -> {
                // Disk cache ONLY backfills indices missing from in-memory confirmed server state;
                // stale cache must never overwrite newer live server data.
                val byIndex = LinkedHashMap<Int, CascadeStep>(cleanExisting.size + cleanIncoming.size)
                for (step in cleanIncoming) {
                    byIndex[step.stepIndex] = step
                }
                for (step in cleanExisting) {
                    byIndex[step.stepIndex] = step
                }
                val merged = byIndex.values.sortedBy { it.stepIndex }
                val tailPreserved = merged.last().stepIndex >= lastExistingIdx
                merged to tailPreserved
            }

            StepMergeSource.FULL_SNAPSHOT -> {
                if (isSnapshotComplete && firstIncomingIdx == 0) {
                    // Authoritative full history snapshot (supports reverts/rewrites cleanly).
                    cleanIncoming to (lastIncomingIdx >= lastExistingIdx || (totalLengthHint != null && totalLengthHint <= lastIncomingIdx + 1))
                } else {
                    mergeServerSteps(
                        existingConfirmed = cleanExisting,
                        incomingSteps = cleanIncoming,
                        source = StepMergeSource.TAIL_PAGE,
                        totalLengthHint = totalLengthHint,
                        isSnapshotComplete = isSnapshotComplete,
                    )
                }
            }

            StepMergeSource.TAIL_PAGE,
            StepMergeSource.STREAM_DELTA,
            StepMergeSource.RECONNECT_CATCHUP,
            StepMergeSource.SEND_ECHO -> {
                val incomingExtent = CascadeStep.coveredStepExtent(cleanIncoming)
                val effectiveUpperBound = if (totalLengthHint != null && totalLengthHint >= 0) {
                    maxOf(totalLengthHint, incomingExtent)
                } else {
                    null
                }
                val isIncompletePartialPrefix = !isSnapshotComplete &&
                    effectiveUpperBound != null &&
                    incomingExtent < effectiveUpperBound
                val isAuthoritativeZeroBasedSnapshot = firstIncomingIdx == 0 && !isIncompletePartialPrefix
                if (isAuthoritativeZeroBasedSnapshot) {
                    val tailPreserved = effectiveUpperBound != null || lastIncomingIdx >= lastExistingIdx
                    cleanIncoming to tailPreserved
                } else if (
                    firstIncomingIdx > lastExistingIdx + 1 && (
                        source == StepMergeSource.TAIL_PAGE ||
                            source == StepMergeSource.RECONNECT_CATCHUP ||
                            (isSnapshotComplete && source == StepMergeSource.FULL_SNAPSHOT) ||
                            (source == StepMergeSource.STREAM_DELTA && CascadeStep.hasContiguousStepRange(cleanIncoming))
                        )
                ) {
                    // Disjoint fresh tail slice leaping past a stale cached prefix (e.g. cached 0..<16,
                    // fresh tail 272..<320): adopt the clean tail slice without introducing a middle hole.
                    cleanIncoming to (lastIncomingIdx >= lastExistingIdx)
                } else {
                    // Preserve non-overlapping prefix/tail while letting incoming win on updated indices,
                    // respecting authoritative truncation (`effectiveUpperBound`) when provided.
                    val byIndex = LinkedHashMap<Int, CascadeStep>(cleanExisting.size + cleanIncoming.size)
                    for (step in cleanExisting) {
                        if (effectiveUpperBound != null && step.stepIndex >= effectiveUpperBound) continue
                        byIndex[step.stepIndex] = step
                    }
                    for (step in cleanIncoming) {
                        byIndex[step.stepIndex] = step
                    }
                    val merged = byIndex.values.sortedBy { it.stepIndex }
                    val tailPreserved = effectiveUpperBound != null || merged.last().stepIndex >= lastExistingIdx
                    merged to tailPreserved
                }
            }
        }
    }

    /**
     * Atomically reconciles [confirmedServerSteps], [pendingMessages], and [confirmedMappings]
     * to produce the unique presentation list and updated identity mappings.
     */
    public fun reconcile(
        cascadeId: String,
        confirmedServerSteps: List<CascadeStep>,
        pendingMessages: List<PendingMessageRecord>,
        confirmedMappings: Map<String, ConfirmedMessageMapping>,
        source: StepMergeSource,
        accountScope: String = "",
        hostId: String = "",
        hasFailedSend: Boolean = false,
        nowMs: Long = currentTimeMillis(),
        diagnostics: MessageDeliveryDiagnostics? = null,
    ): ReconcileResult {
        val cleanServer = extractConfirmedServerSteps(confirmedServerSteps)
        if (cascadeId.isBlank()) {
            return ReconcileResult(
                confirmedServerSteps = cleanServer,
                presentationSteps = cleanServer,
                remainingPending = emptyList(),
                confirmedMappings = confirmedMappings,
                newlyConfirmedClientMessageIds = emptySet(),
            )
        }

        val serverStepsByIndex = LinkedHashMap<Int, CascadeStep>(cleanServer.size)
        for (step in cleanServer) {
            serverStepsByIndex[step.stepIndex] = step
        }

        // 1. Validate existing confirmed mappings against current server trajectory (handles reverts/rewrites).
        val updatedMappings = LinkedHashMap<String, ConfirmedMessageMapping>(confirmedMappings.size + pendingMessages.size)
        val claimedServerIndices = mutableSetOf<Int>()
        val mappingByServerIndex = LinkedHashMap<Int, ConfirmedMessageMapping>()

        for ((clientId, mapping) in confirmedMappings) {
            if (!scopeMatches(mapping.accountScope, accountScope) || !scopeMatches(mapping.hostId, hostId)) {
                updatedMappings[clientId] = mapping
                continue
            }
            val serverStep = serverStepsByIndex[mapping.serverStepIndex]
            if (serverStep != null) {
                val stillCompatible = serverStep.type == CortexStepType.USER_INPUT &&
                    (serverStep.clientMessageId == null || serverStep.clientMessageId == clientId) &&
                    (mapping.normalizedPrompt.isEmpty() ||
                        isSyntheticAttachmentPrompt(mapping.normalizedPrompt) ||
                        promptCompatible(mapping.normalizedPrompt, serverStep.userInput))
                if (stillCompatible) {
                    updatedMappings[clientId] = mapping
                    claimedServerIndices.add(mapping.serverStepIndex)
                    mappingByServerIndex[mapping.serverStepIndex] = mapping
                }
                // If serverStep at that index is no longer compatible (trajectory reverted/rewritten), drop stale mapping.
            } else {
                // Server slice may be a partial window (e.g. history page or tail slice) that doesn't include this index.
                updatedMappings[clientId] = mapping
            }
        }

        // 2. Filter active pending turns (deduplicating by clientMessageId and pruning expired non-held turns).
        val isActivelyStreaming = hasActiveOrPendingSteps(cleanServer)
        val seenPendingClientIds = mutableSetOf<String>()
        val validPending = mutableListOf<PendingMessageRecord>()
        for (turn in pendingMessages.sortedBy { it.sendSequence }) {
            if (!seenPendingClientIds.add(turn.clientMessageId)) {
                diagnostics?.recordAnomaly(
                    kind = MessageDeliveryAnomalyKind.DUPLICATE_CLIENT_MESSAGE_ID,
                    cascadeId = cascadeId,
                    clientMessageId = turn.clientMessageId,
                    detail = "pending_list_dedup",
                    nowMs = nowMs,
                )
                continue
            }
            val ageMs = nowMs - turn.identity.createdAtMs
            val keepWhileStreamingSteer = turn.step.deliveryStrategy.isSteer &&
                isActivelyStreaming &&
                turn.identity.createdAtMs > 0L &&
                ageMs in 0L..600_000L
            val isHeld = turn.step.isQueuedInOutbox ||
                hasFailedSend ||
                turn.deliveryState == SendDeliveryState.UNKNOWN_PENDING_RECONCILIATION ||
                turn.deliveryState == SendDeliveryState.FAILED ||
                turn.deliveryState == SendDeliveryState.PENDING ||
                keepWhileStreamingSteer
            if (nowMs <= turn.expiresAtEpochMs || isHeld) {
                validPending.add(turn)
            }
        }

        if (validPending.isEmpty() && mappingByServerIndex.isEmpty()) {
            return ReconcileResult(
                confirmedServerSteps = cleanServer,
                presentationSteps = cleanServer,
                remainingPending = emptyList(),
                confirmedMappings = updatedMappings,
                newlyConfirmedClientMessageIds = emptySet(),
            )
        }

        // 3. Evidence-ranked 1-to-1 matching for each pending turn in sendSequence order.
        val serverUserSteps = cleanServer.filter { it.type == CortexStepType.USER_INPUT }
        val newlyConfirmedIds = mutableSetOf<String>()
        val remainingPending = mutableListOf<PendingMessageRecord>()
        var duplicateCandidates = 0

        // A delivered message claims its step first: a lost one may have the same text. `turnIndex` stays the send order.
        for ((turnIndex, turn) in validPending.withIndex().sortedBy { it.value.isUndelivered }) {
            // Check if already confirmed via permanent mapping (prevents re-entering pending).
            val existingMapping = updatedMappings[turn.clientMessageId]
            if (existingMapping != null) {
                val mappedStep = serverStepsByIndex[existingMapping.serverStepIndex]
                if (mappedStep != null && mappedStep.type == CortexStepType.USER_INPUT) {
                    diagnostics?.recordAnomaly(
                        kind = MessageDeliveryAnomalyKind.CONFIRMED_REENTERED_PENDING,
                        cascadeId = cascadeId,
                        clientMessageId = turn.clientMessageId,
                        detail = "already_mapped_step_${existingMapping.serverStepIndex}",
                        nowMs = nowMs,
                    )
                    newlyConfirmedIds.add(turn.clientMessageId)
                    continue
                }
                if (source == StepMergeSource.HISTORY_PAGE || source == StepMergeSource.DISK_CACHE) {
                    // Older history page doesn't include the confirmed tail index; do NOT resurrect pending!
                    continue
                }
            }

            // On HISTORY_PAGE or DISK_CACHE that only covers indices strictly below baseline,
            // don't falsely expire or re-match pending turns against old history.
            val match = findBestServerMatch(
                turn = turn,
                serverUserSteps = serverUserSteps,
                allServerSteps = cleanServer,
                claimedServerIndices = claimedServerIndices,
                source = source,
                remainingPendingCount = validPending.size - turnIndex,
            )

            if (match != null) {
                if (match.serverStep != null) {
                    val matchedStep = match.serverStep
                    if (matchedStep.stepIndex in claimedServerIndices) {
                        diagnostics?.recordAnomaly(
                            kind = MessageDeliveryAnomalyKind.SINGLE_STEP_MATCHED_MULTIPLE_LOCAL,
                            cascadeId = cascadeId,
                            clientMessageId = turn.clientMessageId,
                            detail = "step_${matchedStep.stepIndex}",
                            nowMs = nowMs,
                        )
                    } else {
                        claimedServerIndices.add(matchedStep.stepIndex)
                        val mapping = ConfirmedMessageMapping(
                            clientMessageId = turn.clientMessageId,
                            accountScope = accountScope.ifEmpty { turn.identity.accountScope },
                            hostId = hostId.ifEmpty { turn.identity.hostId },
                            cascadeId = cascadeId,
                            serverStepIndex = matchedStep.stepIndex,
                            serverMessageId = matchedStep.serverMessageId ?: turn.identity.serverMessageId,
                            localDisplayId = turn.localDisplayId,
                            deliveryStrategy = turn.step.deliveryStrategy,
                            localMedia = turn.step.attachedMedia,
                            localMentions = turn.step.attachedMentions,
                            normalizedPrompt = turn.normalizedPrompt,
                            confirmedAtEpochMs = nowMs,
                        )
                        updatedMappings[turn.clientMessageId] = mapping
                        mappingByServerIndex[matchedStep.stepIndex] = mapping
                        newlyConfirmedIds.add(turn.clientMessageId)
                        diagnostics?.recordServerEcho(
                            cascadeId = cascadeId,
                            serverStepIndex = matchedStep.stepIndex,
                            source = source.wireTag,
                            nowMs = nowMs,
                        )
                        diagnostics?.recordReconcile(
                            clientMessageId = turn.clientMessageId,
                            cascadeId = cascadeId,
                            serverStepIndex = matchedStep.stepIndex,
                            matched = true,
                            reason = match.reason,
                            baselineStepIndex = turn.baselineMaxStepIndex,
                            nowMs = nowMs,
                        )
                    }
                } else {
                    // Confirmed retired because server window starts strictly after baseline with active/renderable output.
                    newlyConfirmedIds.add(turn.clientMessageId)
                    diagnostics?.recordReconcile(
                        clientMessageId = turn.clientMessageId,
                        cascadeId = cascadeId,
                        serverStepIndex = null,
                        matched = true,
                        reason = match.reason,
                        baselineStepIndex = turn.baselineMaxStepIndex,
                        nowMs = nowMs,
                    )
                }
            } else {
                remainingPending.add(turn)
                // Check if there was an unconsumed candidate with similar text (for diagnostics visibility).
                val hasSuspectedCandidate = serverUserSteps.any { remote ->
                    remote.stepIndex !in claimedServerIndices &&
                        remote.stepIndex !in turn.preExistingUserStepIndices &&
                        isContentOrAttachmentCompatible(turn, remote)
                }
                if (hasSuspectedCandidate) {
                    duplicateCandidates += 1
                    diagnostics?.recordDuplicateCandidate(
                        clientMessageId = turn.clientMessageId,
                        cascadeId = cascadeId,
                        pendingCount = remainingPending.size,
                        confirmedCount = cleanServer.size,
                        visibleCopies = 2,
                        reason = "ambiguous_unmatched",
                        nowMs = nowMs,
                    )
                }
            }
        }

        // 4. Enrich confirmed server steps with permanent identity, stable localDisplayId, deliveryStrategy, and local media.
        val enrichedServerSteps = cleanServer.map { remote ->
            val mapping = mappingByServerIndex[remote.stepIndex]
            if (mapping != null) {
                var enriched = if (mapping.localMedia.isNotEmpty() || mapping.localMentions.isNotEmpty()) {
                    val localStub = remote.copy(
                        attachedMedia = mapping.localMedia,
                        attachedMentions = mapping.localMentions,
                    )
                    StepMediaAttachment.mergeUserStepAttachments(remote = remote, local = localStub)
                } else {
                    remote
                }
                val resolvedStrategy = if (enriched.deliveryStrategy == MessageDeliveryStrategy.UNSPECIFIED &&
                    mapping.deliveryStrategy != MessageDeliveryStrategy.UNSPECIFIED
                ) {
                    mapping.deliveryStrategy
                } else {
                    enriched.deliveryStrategy
                }
                enriched = enriched.copy(
                    clientMessageId = mapping.clientMessageId,
                    serverMessageId = enriched.serverMessageId ?: mapping.serverMessageId,
                    localDisplayId = mapping.localDisplayId,
                    deliveryStrategy = resolvedStrategy,
                    isOptimisticLocal = false,
                )
                enriched
            } else {
                if (remote.isOptimisticLocal) remote.copy(isOptimisticLocal = false) else remote
            }
        }

        // 5. Build unique presentation list: confirmed server steps + strictly unconfirmed pending turns
        // (never duplicating any clientMessageId already confirmed in enrichedServerSteps).
        val confirmedClientIdsInPresentation = enrichedServerSteps.mapNotNull { it.clientMessageId }.toSet()
        val finalPending = remainingPending
            .filter { it.clientMessageId !in confirmedClientIdsInPresentation }
            .sortedBy { it.sendSequence }

        if (finalPending.isEmpty()) {
            return ReconcileResult(
                confirmedServerSteps = enrichedServerSteps,
                presentationSteps = enrichedServerSteps,
                remainingPending = emptyList(),
                confirmedMappings = updatedMappings,
                newlyConfirmedClientMessageIds = newlyConfirmedIds,
                duplicateCandidateCount = duplicateCandidates,
            )
        }

        var nextPendingIdx = (enrichedServerSteps.maxOfOrNull { it.stepIndex } ?: -1) + 1
        val presentation = ArrayList<CascadeStep>(enrichedServerSteps.size + finalPending.size)
        presentation.addAll(enrichedServerSteps)
        val updatedRemainingPending = ArrayList<PendingMessageRecord>(finalPending.size)
        for (turn in finalPending) {
            val allocatedIdx = if (enrichedServerSteps.isEmpty()) {
                maxOf(nextPendingIdx, maxOf(0, turn.baselineMaxStepIndex + 1))
            } else {
                nextPendingIdx
            }
            nextPendingIdx = allocatedIdx + 1
            val pendingStep = turn.step.copy(
                cascadeId = cascadeId,
                stepIndex = allocatedIdx,
                clientMessageId = turn.clientMessageId,
                localDisplayId = turn.localDisplayId,
                isOptimisticLocal = true,
            )
            presentation.add(pendingStep)
            updatedRemainingPending.add(turn.copy(step = pendingStep))
        }

        // Verify post-reconcile displayId uniqueness invariant.
        val seenDisplayIds = HashSet<String>(presentation.size)
        var dupVisible = 0
        for (step in presentation) {
            if (!seenDisplayIds.add("${step.displayId}-${step.type.rawValue}")) {
                dupVisible += 1
            }
        }
        if (dupVisible > 0) {
            diagnostics?.recordAnomaly(
                kind = MessageDeliveryAnomalyKind.DUPLICATE_UI_NODE,
                cascadeId = cascadeId,
                detail = "reconcile_postcheck_$dupVisible",
                nowMs = nowMs,
            )
        }

        return ReconcileResult(
            confirmedServerSteps = enrichedServerSteps,
            presentationSteps = presentation,
            remainingPending = updatedRemainingPending,
            confirmedMappings = updatedMappings,
            newlyConfirmedClientMessageIds = newlyConfirmedIds,
            duplicateCandidateCount = duplicateCandidates,
        )
    }

    private data class MatchOutcome(
        val serverStep: CascadeStep?,
        val reason: String,
    )

    private const val MIN_WALL_CLOCK_EPOCH_MS: Long = 1_000_000_000_000L
    private const val MAX_BASELINE_DRIFT_CLOCK_SKEW_MS: Long = 60_000L
    private const val MIN_SUBSTRING_PROMPT_MATCH_LENGTH: Int = 6

    private fun findBestServerMatch(
        turn: PendingMessageRecord,
        serverUserSteps: List<CascadeStep>,
        allServerSteps: List<CascadeStep>,
        claimedServerIndices: Set<Int>,
        source: StepMergeSource,
        remainingPendingCount: Int,
    ): MatchOutcome? {
        val unclaimedUsers = serverUserSteps.filter {
            it.stepIndex !in claimedServerIndices &&
                (!turn.isUndelivered || it.clientMessageId.isNullOrBlank() || it.clientMessageId == turn.clientMessageId)
        }
        val isSteer = turn.step.deliveryStrategy.isSteer
        val isHistoricalOrCacheSource = source == StepMergeSource.HISTORY_PAGE || source == StepMergeSource.DISK_CACHE

        // P0: Exact clientMessageId echo from server.
        unclaimedUsers.firstOrNull { remote ->
            !remote.clientMessageId.isNullOrBlank() && remote.clientMessageId == turn.clientMessageId
        }?.let { return MatchOutcome(it, "p0_client_message_id") }

        // P1: Exact serverMessageId match when upstream provides one.
        val expectedServerId = turn.identity.serverMessageId?.takeIf { it.isNotBlank() }
        if (expectedServerId != null) {
            unclaimedUsers.firstOrNull { remote ->
                !remote.serverMessageId.isNullOrBlank() && remote.serverMessageId == expectedServerId
            }?.let { return MatchOutcome(it, "p1_server_message_id") }
        }

        // P3A: Primary baseline window (`stepIndex > baselineMaxStepIndex`, excluding pre-existing user steps).
        val postBaselineCandidates = unclaimedUsers.filter { remote ->
            remote.stepIndex !in turn.preExistingUserStepIndices &&
                (if (turn.baselineMaxStepIndex >= 0) {
                    remote.stepIndex > turn.baselineMaxStepIndex
                } else {
                    true
                })
        }

        if (postBaselineCandidates.isNotEmpty()) {
            // Prefer exact content + attachment match first.
            postBaselineCandidates.firstOrNull { remote ->
                isStrongContentAndAttachmentMatch(turn, remote)
            }?.let { return MatchOutcome(it, "p3_strong_content_attachment") }

            // Next accept compatible content or attachment match (handles synthetic image-only prompts,
            // whitespace/markdown normalization, or server omitting inline image data).
            postBaselineCandidates.firstOrNull { remote ->
                isContentOrAttachmentCompatible(turn, remote) && !hasConflictingExplicitAttachments(turn, remote)
            }?.let { return MatchOutcome(it, "p3_compatible_content_or_attachment") }

            // For brand-new non-steer sessions with baseline < 0 and a single first user input step,
            // allow matching when attachments don't conflict.
            if (!isSteer && turn.isBrandNewSession && turn.baselineMaxStepIndex < 0) {
                postBaselineCandidates.firstOrNull { remote ->
                    !hasConflictingExplicitAttachments(turn, remote)
                }?.let { return MatchOutcome(it, "p3_brand_new_session_first_user") }
            }
        }

        // P3B: Baseline-drift recovery (only when baseline came from an unverified summary stepCount while
        // confirmedSteps was empty — never when baselineMaxStepIndex came from confirmed server steps, never
        // on HISTORY_PAGE/DISK_CACHE, never below loaded bounds/pre-existing turns, and never against old
        // historical turns from before this send).
        val canAttemptBaselineDriftRecovery = turn.baselineMaxStepIndex >= 0 &&
            !turn.baselineFromConfirmedSteps &&
            !isHistoricalOrCacheSource
        if (canAttemptBaselineDriftRecovery) {
            val highestPreExistingUserIndex = turn.preExistingUserStepIndices.maxOrNull() ?: -1
            val minLoadedStepIndex = turn.baselineMinLoadedStepIndex ?: -1
            val tailWindowCount = remainingPendingCount.coerceAtLeast(1)
            val tailAllowedIndices = serverUserSteps.takeLast(tailWindowCount).mapTo(HashSet()) { it.stepIndex }
            val newlyAppearedDriftCandidates = unclaimedUsers.filter { remote ->
                remote.stepIndex <= turn.baselineMaxStepIndex &&
                    remote.stepIndex !in turn.preExistingUserStepIndices &&
                    remote.stepIndex > highestPreExistingUserIndex &&
                    remote.stepIndex >= minLoadedStepIndex &&
                    remote.stepIndex in tailAllowedIndices &&
                    !isStaleHistoricalStepForPendingTurn(turn, remote, allServerSteps) &&
                    isBaselineDriftContentCompatible(turn, remote) &&
                    !hasConflictingExplicitAttachments(turn, remote)
            }
            if (newlyAppearedDriftCandidates.isNotEmpty()) {
                // Prefer strong content + attachment match, then earliest stepIndex to preserve 1-to-1 sendSequence order.
                val best = newlyAppearedDriftCandidates.firstOrNull { isStrongContentAndAttachmentMatch(turn, it) }
                    ?: newlyAppearedDriftCandidates.first()
                return MatchOutcome(best, "p3_baseline_drift_recovered")
            }
        }

        // P3C: Truncated tail slice strictly past baseline with server renderable/error progress (non-steer only).
        if (!isSteer && !turn.isUndelivered && !isHistoricalOrCacheSource &&
            turn.baselineMaxStepIndex >= 0 && allServerSteps.isNotEmpty()
        ) {
            val remoteStartsAfterBaseline = allServerSteps.first().stepIndex > turn.baselineMaxStepIndex + 1
            if (remoteStartsAfterBaseline &&
                allServerSteps.any { it.stepIndex > turn.baselineMaxStepIndex && (it.hasRenderableChatContent || it.isErrorMessageStep) }
            ) {
                return MatchOutcome(null, "p3_tail_window_passed_baseline")
            }
        }

        return null
    }

    private fun isStaleHistoricalStepForPendingTurn(
        turn: PendingMessageRecord,
        remote: CascadeStep,
        allServerSteps: List<CascadeStep>,
    ): Boolean {
        val sentAtMs = turn.identity.createdAtMs
        if (sentAtMs < MIN_WALL_CLOCK_EPOCH_MS) return false
        val earliestPlausibleEchoMs = sentAtMs - MAX_BASELINE_DRIFT_CLOCK_SKEW_MS
        if (remote.createdAtEpochMs >= MIN_WALL_CLOCK_EPOCH_MS && remote.createdAtEpochMs < earliestPlausibleEchoMs) {
            return true
        }
        // When USER_INPUT itself lacks a timestamp, inspect subsequent steps in the same turn.
        for (step in allServerSteps) {
            if (step.stepIndex <= remote.stepIndex) continue
            if (step.type == CortexStepType.USER_INPUT) break
            if (step.createdAtEpochMs >= MIN_WALL_CLOCK_EPOCH_MS && step.createdAtEpochMs < earliestPlausibleEchoMs) {
                return true
            }
        }
        return false
    }

    private fun isBaselineDriftContentCompatible(turn: PendingMessageRecord, remote: CascadeStep): Boolean {
        val remoteNorm = normalizePrompt(remote.userInput)
        if (turn.normalizedPrompt.isNotEmpty() && turn.normalizedPrompt.length < MIN_SUBSTRING_PROMPT_MATCH_LENGTH) {
            if (remoteNorm == turn.normalizedPrompt) return true
            return remoteNorm.isNotEmpty() && containsStandaloneToken(remoteNorm, turn.normalizedPrompt)
        }
        return isContentOrAttachmentCompatible(turn, remote)
    }

    public fun promptCompatible(normalizedOptimistic: String, remoteInput: String?): Boolean {
        val remoteNorm = normalizePrompt(remoteInput)
        if (normalizedOptimistic.isEmpty() && remoteNorm.isEmpty()) return true
        if (remoteNorm.isEmpty() && isSyntheticAttachmentPrompt(normalizedOptimistic)) return true
        if (normalizedOptimistic.isEmpty()) return remoteNorm.isNotEmpty()
        if (remoteNorm.isEmpty()) return false
        if (remoteNorm == normalizedOptimistic) return true
        val shorter = if (normalizedOptimistic.length <= remoteNorm.length) normalizedOptimistic else remoteNorm
        val longer = if (normalizedOptimistic.length <= remoteNorm.length) remoteNorm else normalizedOptimistic
        if (shorter.length >= MIN_SUBSTRING_PROMPT_MATCH_LENGTH) {
            return longer.contains(shorter)
        }
        return containsStandaloneToken(longer, shorter)
    }

    private fun containsStandaloneToken(haystack: String, needle: String): Boolean {
        if (needle.isEmpty() || needle.length > haystack.length) return false
        var start = 0
        while (start <= haystack.length - needle.length) {
            val found = haystack.indexOf(needle, startIndex = start)
            if (found < 0) return false
            val end = found + needle.length
            val leadingOk = found == 0 || haystack[found - 1].isWhitespace()
            val trailingOk = end == haystack.length || haystack[end].isWhitespace()
            if (leadingOk && trailingOk) return true
            start = found + 1
        }
        return false
    }

    private fun isStrongContentAndAttachmentMatch(turn: PendingMessageRecord, remote: CascadeStep): Boolean {
        val remoteSig = AttachmentMatchSignature.fromStep(remote)
        val promptOk = promptCompatible(turn.normalizedPrompt, remote.userInput)
        if (!promptOk) return false
        if (turn.attachmentSignature.isEmpty && remoteSig.isEmpty) return true
        if (turn.attachmentSignature.isEmpty != remoteSig.isEmpty) {
            // Remote may strip inline media or omit attachments on some hosts; strong match requires overlap when both exist.
            return false
        }
        return attachmentsOverlapOrMatchStructure(turn.attachmentSignature, remoteSig)
    }

    private fun isContentOrAttachmentCompatible(turn: PendingMessageRecord, remote: CascadeStep): Boolean {
        val remoteSig = AttachmentMatchSignature.fromStep(remote)
        val remoteNorm = normalizePrompt(remote.userInput)

        // Synthetic image-only prompt ("Inspect attached context: photo.png") matching server step with empty text or matching attachment
        if (isSyntheticAttachmentPrompt(turn.normalizedPrompt)) {
            if (remoteNorm.isEmpty() && (!remoteSig.isEmpty || !turn.attachmentSignature.isEmpty)) return true
            if (attachmentsOverlapOrMatchStructure(turn.attachmentSignature, remoteSig)) return true
        }

        // Standard prompt compatibility
        if (promptCompatible(turn.normalizedPrompt, remote.userInput)) {
            return true
        }

        // Attachment-driven match when prompt was blank on either side (e.g. photo-only message)
        if ((turn.normalizedPrompt.isEmpty() || remoteNorm.isEmpty()) &&
            !turn.attachmentSignature.isEmpty &&
            attachmentsOverlapOrMatchStructure(turn.attachmentSignature, remoteSig)
        ) {
            return true
        }
        return false
    }

    private fun attachmentsOverlapOrMatchStructure(
        local: AttachmentMatchSignature,
        remote: AttachmentMatchSignature,
    ): Boolean {
        if (local.isEmpty && remote.isEmpty) return true
        if (local.isEmpty || remote.isEmpty) return false
        if (local.localAttachmentIds.any { it in remote.localAttachmentIds }) return true
        if (local.normalizedUris.any { it in remote.normalizedUris }) return true
        val localSpecificLabels = local.normalizedLabels.filterNot(::isGenericLabel)
        val remoteSpecificLabels = remote.normalizedLabels.filterNot(::isGenericLabel)
        if (localSpecificLabels.any { it in remoteSpecificLabels }) return true
        if (local.count == remote.count && local.count > 0) {
            val localCategories = local.mimeTypes.map { it.substringBefore('/') }
            val remoteCategories = remote.mimeTypes.map { it.substringBefore('/') }
            if (localCategories.isEmpty() || remoteCategories.isEmpty() || localCategories == remoteCategories) {
                return true
            }
        }
        return false
    }

    private fun hasConflictingExplicitAttachments(turn: PendingMessageRecord, remote: CascadeStep): Boolean {
        val local = turn.attachmentSignature
        val remoteSig = AttachmentMatchSignature.fromStep(remote)
        if (local.isEmpty || remoteSig.isEmpty) return false
        if (local.localAttachmentIds.any { it in remoteSig.localAttachmentIds }) return false
        if (local.normalizedUris.any { it in remoteSig.normalizedUris }) return false
        val localSpecific = local.normalizedLabels.filterNot(::isGenericLabel).toSet()
        val remoteSpecific = remoteSig.normalizedLabels.filterNot(::isGenericLabel).toSet()
        if (localSpecific.isNotEmpty() && remoteSpecific.isNotEmpty() && localSpecific.intersect(remoteSpecific).isEmpty()) {
            return true
        }
        return false
    }

    private fun isGenericLabel(label: String): Boolean {
        val lower = label.trim().lowercase()
        return lower.isEmpty() ||
            lower.startsWith("image-") ||
            lower.startsWith("media-") ||
            lower.startsWith("media_") ||
            lower.startsWith("attachment-") ||
            lower.startsWith("photo.") ||
            lower.startsWith("photo-") ||
            lower.startsWith("photo_") ||
            lower.startsWith("uploaded_media")
    }

    private fun scopeMatches(stored: String, expected: String): Boolean {
        if (stored.isBlank() || expected.isBlank()) return true
        return stored == expected
    }

    public fun hasActiveOrPendingSteps(steps: List<CascadeStep>): Boolean =
        CascadeStep.hasActiveTrailingStep(steps) ||
            steps.any {
                it.status == CortexStepStatus.WAITING ||
                    it.status == CortexStepStatus.BLOCKED ||
                    it.isQueuedInOutbox
            }
}
