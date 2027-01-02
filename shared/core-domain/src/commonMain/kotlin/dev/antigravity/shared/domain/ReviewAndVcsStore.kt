package dev.antigravity.shared.domain

import dev.antigravity.shared.model.AntigravityCloudDetector
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.ArtifactSnapshot
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.DiffCompareMode
import dev.antigravity.shared.model.DiffLineComment
import dev.antigravity.shared.model.FilePatchDiff
import dev.antigravity.shared.model.GitCommitDraft
import dev.antigravity.shared.model.GitCommitResult
import dev.antigravity.shared.model.PlanInlineComment
import dev.antigravity.shared.model.PlanProposedFileChange
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.SheetListFailure
import dev.antigravity.shared.protocol.AntigravityKmpRpcClient
import dev.antigravity.shared.protocol.ComputerFailureWords
import dev.antigravity.shared.protocol.HostCapability
import dev.antigravity.shared.protocol.ProtocolCompatibilityEngine
import dev.antigravity.shared.protocol.currentTimeMillis
import dev.antigravity.shared.protocol.toListFailure
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlin.Throws
import kotlin.random.Random

public data class ReviewAndVcsState(
    public val artifacts: List<ArtifactSnapshot> = emptyList(),
    public val selectedArtifactPath: String = "/brain/implementation_plan.md",
    public val planChanges: List<PlanProposedFileChange> = emptyList(),
    public val planComments: List<PlanInlineComment> = emptyList(),
    public val planCommentsSentCount: Int = 0,
    public val planProceeded: Boolean = false,
    /** Normalized artifact paths currently submitting Proceed (prevents double taps). */
    public val proceedingPlanPaths: Set<String> = emptySet(),
    /** Normalized artifact paths already proceeded in this conversation. */
    public val proceededPlanPaths: Set<String> = emptySet(),
    public val diffs: List<FilePatchDiff> = emptyList(),
    public val selectedDiffTurn: Int = 3,
    public val compareMode: DiffCompareMode = DiffCompareMode.TURN,
    public val selectedDiffFileIndex: Int = 0,
    public val selectedDiffLineNumber: Int = 29,
    public val diffLineComments: List<DiffLineComment> = emptyList(),
    public val lastCommitResult: GitCommitResult? = null,
    public val lastCapabilityError: String? = null,
    /** `true` while a live `GetTurnDiff` request is in flight. */
    public val isLoadingTurnDiff: Boolean = false,
    /** Why the last live turn-diff load failed (cleared on the next attempt); `diffs` may still hold a fallback. */
    public val turnDiffLoadFailure: DiffLoadFailure? = null,
    /** Why the last live artifacts load failed, kept until the next one has ended; `artifacts` still holds what was there. */
    public val artifactsLoadFailure: SheetListFailure? = null,
    /** Whose artifacts and changed files these are. Blank until the first load: nobody has asked yet. */
    public val cascadeId: String = "",
) {
    public val selectedArtifact: ArtifactSnapshot?
        get() = artifacts.firstOrNull { it.artifactPath == selectedArtifactPath } ?: artifacts.firstOrNull()

    public val selectedDiffFile: FilePatchDiff?
        get() = diffs.getOrNull(selectedDiffFileIndex) ?: diffs.firstOrNull()

    internal fun belongsTo(cascadeId: String): Boolean =
        this.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier(this.cascadeId, cascadeId)
}

/**
 * Why a live turn-diff load failed, rendered inline by the diff screens so a failure never reads
 * as "no changed files".
 */
public data class DiffLoadFailure(
    public val kind: Kind,
    public val detail: String,
    /** The same for a sheet that lists the changed files. `null`: the computer has no such list. */
    public val listFailure: SheetListFailure? = null,
) {
    public enum class Kind {
        /** HTTP 401/403: the computer refused access. [detail] is what it said about it, empty when it only sent a code. */
        AUTH,

        /** The host does not implement `GetTurnDiff`; retrying will not help. */
        UNSUPPORTED,
        OTHER,
    }

    public companion object {
        /**
         * @param channel how the computer is reached. Through the relay a rejected sign-in is the Google one.
         * @param computer its name, or `null` when it isn't certain which one was asked.
         */
        public fun from(
            error: Throwable,
            unsupportedMessage: String,
            channel: RemoteConnectionChannel? = null,
            computer: String? = null,
            language: AppLanguage = AppLanguage.ENGLISH,
        ): DiffLoadFailure {
            val listFailure = SheetListFailure.from(error, channel)
            return when {
                listFailure == null -> DiffLoadFailure(Kind.UNSUPPORTED, unsupportedMessage)
                listFailure.kind == SheetListFailure.Kind.SIGN_IN ->
                    DiffLoadFailure(Kind.AUTH, ComputerFailureWords.computersOwnWords(error).orEmpty(), listFailure)
                else -> DiffLoadFailure(Kind.OTHER, ComputerFailureWords.sentence(error, computer, language), listFailure)
            }
        }
    }
}

/**
 * `null` when the computer doesn't have this list at all: older ones and Cloud Direct show what the steps hold.
 *
 * @param channel how the computer is reached. Through the relay a rejected sign-in is the Google one.
 */
public fun SheetListFailure.Companion.from(
    error: Throwable,
    channel: RemoteConnectionChannel? = null,
): SheetListFailure? = error.toListFailure(channel)

/**
 * Shared KMP domain store managing Implementation Plan Review (`UE11`), Turn Diff Review (`UE12`),
 * inline review comments, hunk/file reverts, and Git VCS stage/unstage/discard/commit/push.
 */
public class ReviewAndVcsStore(
    private val onCapabilityError: (String) -> Unit = {},
    /** The language of the app, read when a failure is put into words. */
    private val language: () -> AppLanguage = { AppLanguage.ENGLISH },
    /** Why there is nobody to ask. `null` without a paired computer: then nothing went wrong. */
    private val failureWithoutClient: () -> SheetListFailure? = { null },
    /** The name of the computer a conversation runs on, `null` when it isn't known. */
    private val computerName: (cascadeId: String) -> String? = { null },
) {
    private val _state = MutableStateFlow(ReviewAndVcsState())
    public val state: StateFlow<ReviewAndVcsState> = _state.asStateFlow()

    public fun seedFixture(
        artifacts: List<ArtifactSnapshot>,
        planChanges: List<PlanProposedFileChange>,
        planComments: List<PlanInlineComment>,
        diffs: List<FilePatchDiff>,
        selectedArtifactPath: String = "/brain/implementation_plan.md",
        selectedDiffTurn: Int = 3,
        selectedDiffFileIndex: Int = 0,
        selectedDiffLineNumber: Int = 29,
        diffLineComments: List<DiffLineComment> = emptyList(),
    ) {
        _state.update {
            it.copy(
                cascadeId = "",
                artifacts = artifacts,
                selectedArtifactPath = selectedArtifactPath,
                planChanges = planChanges,
                planComments = planComments,
                planCommentsSentCount = 0,
                planProceeded = false,
                diffs = diffs,
                selectedDiffTurn = selectedDiffTurn,
                compareMode = DiffCompareMode.TURN,
                selectedDiffFileIndex = selectedDiffFileIndex,
                selectedDiffLineNumber = selectedDiffLineNumber,
                diffLineComments = diffLineComments,
                lastCommitResult = null,
                lastCapabilityError = null,
                turnDiffLoadFailure = null,
                artifactsLoadFailure = null,
            )
        }
    }

    public fun selectArtifact(artifactPath: String) {
        _state.update { it.copy(selectedArtifactPath = artifactPath) }
    }

    /**
     * Applies `ArtifactSnapshotsUpdate` pushed on `AgentStateUpdate` (field 10) by either Desktop
     * or Direct Cloud `StreamAgentStateUpdates`, mirroring Antigravity Browser's zero-RPC live list.
     */
    public fun applyStreamedArtifacts(
        cascadeId: String,
        snapshots: List<ArtifactSnapshot>,
        fallbackSteps: List<CascadeStep> = emptyList(),
    ) {
        if (cascadeId.isBlank()) return
        val merged = ArtifactSnapshot.mergeUserVisible(remote = snapshots, steps = fallbackSteps)
        _state.update { prev ->
            if (!prev.belongsTo(cascadeId) && prev.cascadeId.isNotBlank()) return@update prev
            val nextSelected = when {
                merged.any { it.artifactPath == prev.selectedArtifactPath } -> prev.selectedArtifactPath
                merged.isNotEmpty() -> merged.first().artifactPath
                else -> ""
            }
            prev.copy(
                cascadeId = cascadeId,
                artifacts = merged,
                selectedArtifactPath = nextSelected,
                artifactsLoadFailure = null,
            )
        }
    }

    /**
     * Applies materialized `TrajectoryFileDiffsUpdate` pushed on `AgentStateUpdate` (field 11).
     * Non-empty materialized diffs update the live diff list immediately; empty lazy stubs leave
     * any already-loaded diffs intact so `GetTrajectoryFileDiffs` can populate them on demand.
     */
    public fun applyStreamedTrajectoryFileDiffs(
        cascadeId: String,
        diffs: List<FilePatchDiff>,
    ) {
        if (cascadeId.isBlank() || diffs.isEmpty()) return
        _state.update { prev ->
            if (!prev.belongsTo(cascadeId) && prev.cascadeId.isNotBlank()) return@update prev
            val prevPath = prev.selectedDiffFile?.filePath
            val matchedIdx = prevPath?.let { path ->
                diffs.indexOfFirst { FilePatchDiff.matchesFilePath(it.filePath, path) }
            }?.takeIf { it >= 0 } ?: 0
            prev.copy(
                cascadeId = cascadeId,
                diffs = diffs,
                selectedDiffFileIndex = matchedIdx.coerceIn(0, diffs.lastIndex),
                turnDiffLoadFailure = null,
            )
        }
    }

    /** Re-scopes review state when a local draft ID upgrades to its server-assigned conversation ID. */
    public fun migrateCascadeId(oldId: String, newId: String) {
        if (oldId.isBlank() || newId.isBlank() || oldId == newId) return
        _state.update { prev ->
            if (!prev.belongsTo(oldId)) return@update prev
            prev.copy(
                cascadeId = newId,
                artifactsLoadFailure = null,
                turnDiffLoadFailure = null,
            )
        }
    }

    /** Clears remote failures for a local draft conversation that has no server trajectory yet. */
    public fun clearForPendingLocalDraft(
        cascadeId: String,
        fallbackSteps: List<CascadeStep> = emptyList(),
    ) {
        startLoadFor(cascadeId)
        val mergedArtifacts = ArtifactSnapshot.mergeUserVisible(remote = emptyList(), steps = fallbackSteps)
        val synthesizedDiffs = FilePatchDiff.synthesizeFromSteps(fallbackSteps)
        updateFor(cascadeId) { prev ->
            prev.copy(
                artifacts = mergedArtifacts,
                selectedArtifactPath = mergedArtifacts.firstOrNull()?.artifactPath.orEmpty(),
                diffs = synthesizedDiffs,
                selectedDiffFileIndex = 0,
                isLoadingTurnDiff = false,
                artifactsLoadFailure = null,
                turnDiffLoadFailure = null,
            )
        }
    }

    @Throws(Throwable::class)
    public suspend fun refreshArtifacts(
        client: AntigravityKmpRpcClient?,
        cascadeId: String,
        fallbackSteps: List<CascadeStep> = emptyList(),
        instanceUuidOverride: String? = null,
        isCloudHint: Boolean = false,
    ): List<ArtifactSnapshot> {
        startLoadFor(cascadeId)
        var failure: SheetListFailure? = null
        // null: nothing new came, what is there stays.
        val remote = try {
            if (client == null) failure = failureWithoutClient()
            client?.getArtifactSnapshots(
                cascadeId = cascadeId,
                instanceUuidOverride = instanceUuidOverride,
                isCloudHint = isCloudHint,
            )
        } catch (c: CancellationException) {
            throw c
        } catch (e: Throwable) {
            // Cloud Direct and older hosts may not implement GetArtifactSnapshots; fall back to step artifacts.
            failure = SheetListFailure.from(e, client?.channel)
            if (failure == null) emptyList() else null
        }
        val stored = _state.value.takeIf { it.belongsTo(cascadeId) }?.artifacts.orEmpty()
        val merged = ArtifactSnapshot.mergeUserVisible(remote = remote ?: stored, steps = fallbackSteps)
        updateFor(cascadeId) { prev ->
            val nextSelected = when {
                merged.any { it.artifactPath == prev.selectedArtifactPath } -> prev.selectedArtifactPath
                merged.isNotEmpty() -> merged.first().artifactPath
                else -> ""
            }
            prev.copy(
                artifacts = merged,
                selectedArtifactPath = nextSelected,
                lastCapabilityError = null,
                artifactsLoadFailure = failure,
            )
        }
        return merged
    }

    /** What is left of another conversation goes. What nobody has claimed yet stays: it is this one's. */
    private fun startLoadFor(cascadeId: String) = _state.update { prev ->
        when {
            prev.belongsTo(cascadeId) -> prev
            prev.cascadeId.isBlank() -> prev.copy(cascadeId = cascadeId)
            else -> prev.withoutConversation().copy(cascadeId = cascadeId)
        }
    }

    /** An answer that comes after the user went to another conversation says nothing about that one. */
    private inline fun updateFor(cascadeId: String, change: (ReviewAndVcsState) -> ReviewAndVcsState) =
        _state.update { prev -> if (prev.belongsTo(cascadeId)) change(prev) else prev }

    public fun addPlanComment(
        targetFilePath: String,
        quotedSpan: String,
        body: String,
    ): PlanInlineComment? {
        val trimmed = body.trim()
        if (trimmed.isEmpty()) return null
        val comment = PlanInlineComment(
            id = "plan-comment-${currentTimeMillis()}-${Random.nextInt(100, 999)}",
            authorInitials = "WL",
            authorName = "You",
            statusLabel = "Pending",
            targetFilePath = targetFilePath,
            quotedSpan = quotedSpan,
            body = trimmed,
        )
        _state.update { prev ->
            prev.copy(planComments = prev.planComments + comment)
        }
        return comment
    }

    public suspend fun sendPlanComments(
        client: AntigravityKmpRpcClient?,
        cascadeId: String,
    ) {
        val current = _state.value.planComments
        if (current.isEmpty()) return
        val toSend = current.filter { !it.statusLabel.equals("Sent", ignoreCase = true) }.ifEmpty { current }
        val previousComments = current
        val previousSentCount = _state.value.planCommentsSentCount

        _state.update { prev ->
            prev.copy(
                planComments = prev.planComments.map { it.copy(statusLabel = "Sent") },
                planCommentsSentCount = prev.planCommentsSentCount + toSend.size,
                lastCapabilityError = null,
            )
        }

        performLiveCapabilityWrite(
            client = client,
            capability = HostCapability.TURN_DIFF,
            onUnsupported = ::recordCapabilityError,
            failed = failedWrite(cascadeId) { lang -> lang.t("send your comments", "发送评论") },
            rollback = {
                _state.update {
                    it.copy(
                        planComments = previousComments,
                        planCommentsSentCount = previousSentCount,
                    )
                }
            },
        ) { rpc ->
            rpc.sendPlanReviewComments(cascadeId = cascadeId, comments = toSend)
        }
    }

    public fun proceedPlan(artifactPath: String? = null) {
        val norm = artifactPath?.trim()?.takeIf { it.isNotEmpty() }
            ?.let { dev.antigravity.shared.model.ResolvedEmbedResource.normalizePath(it).trim().lowercase() }
        _state.update { prev ->
            prev.copy(
                planProceeded = true,
                proceedingPlanPaths = if (norm != null) prev.proceedingPlanPaths - norm else prev.proceedingPlanPaths,
                proceededPlanPaths = if (norm != null) prev.proceededPlanPaths + norm else prev.proceededPlanPaths,
                artifacts = if (norm != null) {
                    prev.artifacts.map { snap ->
                        val snapKey = dev.antigravity.shared.model.ResolvedEmbedResource.normalizePath(snap.artifactPath).trim().lowercase()
                        if (snapKey == norm) snap.copy(requestFeedback = false) else snap
                    }
                } else {
                    prev.artifacts
                },
            )
        }
    }

    /**
     * Atomically marks [artifactPath] as in-flight for `Proceed`. Returns `false` if already
     * in-flight or already proceeded so double taps send at most one answer.
     */
    public fun tryBeginProceedPlan(artifactPath: String): Boolean {
        val norm = dev.antigravity.shared.model.ResolvedEmbedResource.normalizePath(artifactPath).trim().lowercase()
        if (norm.isEmpty()) return false
        var started = false
        _state.update { prev ->
            if (norm in prev.proceedingPlanPaths || norm in prev.proceededPlanPaths) {
                prev
            } else {
                started = true
                prev.copy(proceedingPlanPaths = prev.proceedingPlanPaths + norm)
            }
        }
        return started
    }

    public fun clearProceedingPlan(artifactPath: String) {
        val norm = dev.antigravity.shared.model.ResolvedEmbedResource.normalizePath(artifactPath).trim().lowercase()
        if (norm.isEmpty()) return
        _state.update { prev ->
            prev.copy(proceedingPlanPaths = prev.proceedingPlanPaths - norm)
        }
    }

    public fun resetForConversation() {
        _state.update { it.withoutConversation() }
    }

    private fun ReviewAndVcsState.withoutConversation(): ReviewAndVcsState = copy(
        cascadeId = "",
        artifacts = emptyList(),
        selectedArtifactPath = "",
        planChanges = emptyList(),
        planComments = emptyList(),
        planCommentsSentCount = 0,
        planProceeded = false,
        proceedingPlanPaths = emptySet(),
        proceededPlanPaths = emptySet(),
        diffs = emptyList(),
        selectedDiffTurn = 0,
        selectedDiffFileIndex = 0,
        selectedDiffLineNumber = -1,
        lastCapabilityError = null,
        isLoadingTurnDiff = false,
        turnDiffLoadFailure = null,
        artifactsLoadFailure = null,
    )

    public fun hydrateFromStepsIfEmpty(steps: List<CascadeStep>) {
        if (_state.value.diffs.isNotEmpty() || steps.isEmpty()) return
        val synthesized = FilePatchDiff.synthesizeFromSteps(steps)
        if (synthesized.isNotEmpty()) {
            _state.update { prev ->
                if (prev.diffs.isNotEmpty()) prev
                else prev.copy(
                    diffs = synthesized,
                    selectedDiffFileIndex = prev.selectedDiffFileIndex.coerceIn(0, synthesized.lastIndex),
                )
            }
        }
    }

    public fun selectDiffFileByPath(filePath: String) {
        _state.update { prev ->
            val idx = prev.diffs.indexOfFirst { FilePatchDiff.matchesFilePath(it.filePath, filePath) }
            if (idx >= 0) prev.copy(selectedDiffFileIndex = idx) else prev
        }
    }

    @Throws(Throwable::class)
    public suspend fun refreshTurnDiff(
        client: AntigravityKmpRpcClient?,
        cascadeId: String,
        turnNumber: Int? = _state.value.selectedDiffTurn.takeIf { it > 0 },
        mode: DiffCompareMode = _state.value.compareMode,
        fallbackSteps: List<CascadeStep> = emptyList(),
        instanceUuidOverride: String? = null,
        stepIndex: Int? = null,
        isCloudHint: Boolean = false,
    ): List<FilePatchDiff> {
        startLoadFor(cascadeId)
        if (client == null) {
            if (_state.value.diffs.isEmpty() && fallbackSteps.isNotEmpty()) {
                hydrateFromStepsIfEmpty(fallbackSteps)
            }
            return _state.value.diffs
        }
        val effectiveStepIndex = stepIndex
        updateFor(cascadeId) { it.copy(isLoadingTurnDiff = true, turnDiffLoadFailure = null) }
        return try {
            val fetched = client.getTurnDiff(
                cascadeId = cascadeId,
                turnNumber = turnNumber,
                mode = mode,
                instanceUuidOverride = instanceUuidOverride,
                stepIndex = effectiveStepIndex,
                isCloudHint = isCloudHint,
            )
            val resolved = if (fetched.isNotEmpty()) {
                fetched
            } else if (fallbackSteps.isNotEmpty()) {
                FilePatchDiff.synthesizeFromSteps(fallbackSteps)
            } else {
                emptyList()
            }
            updateFor(cascadeId) { prev ->
                val prevPath = prev.selectedDiffFile?.filePath
                val matchedIdx = prevPath?.let { path ->
                    resolved.indexOfFirst { FilePatchDiff.matchesFilePath(it.filePath, path) }
                }?.takeIf { it >= 0 } ?: 0
                prev.copy(
                    diffs = resolved,
                    compareMode = mode,
                    selectedDiffTurn = turnNumber ?: prev.selectedDiffTurn,
                    selectedDiffFileIndex = if (resolved.isEmpty()) 0 else matchedIdx.coerceIn(0, resolved.lastIndex),
                    lastCapabilityError = null,
                )
            }
            resolved
        } catch (c: CancellationException) {
            throw c
        } catch (e: Throwable) {
            val unsupportedMessage = if (ProtocolCompatibilityEngine.isMethodUnimplementedError(e)) {
                client.capabilityProfile().userFacingUnsupportedMessage(HostCapability.TURN_DIFF, language(), computerName(cascadeId))
            } else {
                ""
            }
            val failure = DiffLoadFailure.from(e, unsupportedMessage, client.channel, computerName(cascadeId), language())
            updateFor(cascadeId) { it.copy(turnDiffLoadFailure = failure) }
            val synthesized = if (fallbackSteps.isNotEmpty()) {
                FilePatchDiff.synthesizeFromSteps(fallbackSteps)
            } else {
                emptyList()
            }
            if (synthesized.isNotEmpty()) {
                updateFor(cascadeId) { prev ->
                    val prevPath = prev.selectedDiffFile?.filePath
                    val matchedIdx = prevPath?.let { path ->
                        synthesized.indexOfFirst { FilePatchDiff.matchesFilePath(it.filePath, path) }
                    }?.takeIf { it >= 0 } ?: 0
                    prev.copy(
                        diffs = synthesized,
                        compareMode = mode,
                        selectedDiffFileIndex = matchedIdx.coerceIn(0, synthesized.lastIndex),
                        lastCapabilityError = null,
                    )
                }
                return synthesized
            }
            if (!_state.value.belongsTo(cascadeId)) return emptyList()
            // Who shows the diff says it from turnDiffLoadFailure, so it isn't a notice as well.
            updateFor(cascadeId) { it.copy(lastCapabilityError = failure.detail) }
            _state.value.diffs
        } finally {
            updateFor(cascadeId) { it.copy(isLoadingTurnDiff = false) }
        }
    }

    public fun selectDiffTurn(turnNumber: Int) {
        _state.update { it.copy(selectedDiffTurn = turnNumber) }
    }

    public fun selectDiffMode(mode: DiffCompareMode) {
        _state.update { it.copy(compareMode = mode) }
    }

    public fun selectDiffFile(fileIndex: Int) {
        _state.update { prev ->
            val clamped = if (prev.diffs.isEmpty()) 0 else fileIndex.coerceIn(0, prev.diffs.lastIndex)
            prev.copy(selectedDiffFileIndex = clamped)
        }
    }

    public fun selectDiffLine(lineNumber: Int) {
        _state.update { it.copy(selectedDiffLineNumber = lineNumber) }
    }

    public fun addDiffLineComment(
        filePath: String,
        lineNumber: Int,
        body: String,
        sentToAgent: Boolean = false,
    ): DiffLineComment? {
        val trimmed = body.trim()
        if (trimmed.isEmpty()) return null
        val comment = DiffLineComment(
            id = "diff-comment-${currentTimeMillis()}-${Random.nextInt(100, 999)}",
            filePath = filePath,
            lineNumber = lineNumber,
            body = trimmed,
            sentToAgent = sentToAgent,
            author = "You",
            createdAtEpochMs = currentTimeMillis(),
        )
        _state.update { prev ->
            prev.copy(diffLineComments = prev.diffLineComments + comment)
        }
        return comment
    }

    public suspend fun sendDiffLineComments(
        client: AntigravityKmpRpcClient?,
        cascadeId: String,
    ) {
        val current = _state.value.diffLineComments
        if (current.isEmpty()) return
        val toSend = current.filter { !it.sentToAgent }.ifEmpty { current }
        val previous = current

        _state.update { prev ->
            prev.copy(
                diffLineComments = prev.diffLineComments.map { it.copy(sentToAgent = true) },
                lastCapabilityError = null,
            )
        }

        performLiveCapabilityWrite(
            client = client,
            capability = HostCapability.TURN_DIFF,
            onUnsupported = ::recordCapabilityError,
            failed = failedWrite(cascadeId) { lang -> lang.t("send your comments", "发送评论") },
            rollback = { _state.update { it.copy(diffLineComments = previous) } },
        ) { rpc ->
            rpc.sendDiffReviewComments(cascadeId = cascadeId, comments = toSend)
        }
    }

    public fun toggleFileReviewed(filePath: String) {
        _state.update { prev ->
            prev.copy(
                diffs = prev.diffs.map { diff ->
                    if (diff.filePath == filePath) diff.copy(isReviewed = !diff.isReviewed) else diff
                },
            )
        }
    }

    public fun acceptAllDiffs() {
        _state.update { prev ->
            prev.copy(diffs = prev.diffs.map { it.copy(isReviewed = true) })
        }
    }

    public suspend fun revertHunk(
        client: AntigravityKmpRpcClient?,
        cascadeId: String,
        filePath: String,
        hunkHeader: String? = null,
    ) {
        val previousDiffs = _state.value.diffs
        val previousIndex = _state.value.selectedDiffFileIndex
        _state.update { prev ->
            val nextDiffs = prev.diffs.filterNot { diff ->
                diff.filePath == filePath && (hunkHeader == null || diff.hunkHeader == hunkHeader)
            }
            val nextIndex = if (nextDiffs.isEmpty()) 0 else prev.selectedDiffFileIndex.coerceIn(0, nextDiffs.lastIndex)
            prev.copy(
                diffs = nextDiffs,
                selectedDiffFileIndex = nextIndex,
                lastCapabilityError = null,
            )
        }
        performLiveCapabilityWrite(
            client = client,
            capability = HostCapability.TURN_DIFF,
            onUnsupported = ::recordCapabilityError,
            failed = failedWrite(cascadeId) { lang -> lang.t("revert this change", "还原这处更改") },
            rollback = {
                _state.update {
                    it.copy(diffs = previousDiffs, selectedDiffFileIndex = previousIndex)
                }
            },
        ) { rpc ->
            rpc.revertDiffHunk(
                cascadeId = cascadeId,
                filePath = filePath,
                hunkHeader = hunkHeader,
            )
        }
    }

    public suspend fun stageFile(
        client: AntigravityKmpRpcClient?,
        cascadeId: String,
        filePath: String,
    ) {
        val fileName = filePath.substringAfterLast('/')
        val previousDiffs = _state.value.diffs
        _state.update { prev ->
            prev.copy(
                diffs = prev.diffs.map { diff ->
                    if (diff.filePath == filePath) diff.copy(isStaged = true) else diff
                },
                lastCapabilityError = null,
            )
        }
        performLiveCapabilityWrite(
            client = client,
            capability = HostCapability.GIT_VCS,
            onUnsupported = ::recordCapabilityError,
            failed = failedWrite(cascadeId) { lang -> lang.t("stage $fileName", "暂存 $fileName") },
            rollback = { _state.update { it.copy(diffs = previousDiffs) } },
        ) { rpc ->
            rpc.gitStageFile(cascadeId = cascadeId, filePath = filePath)
        }
    }

    public suspend fun unstageFile(
        client: AntigravityKmpRpcClient?,
        cascadeId: String,
        filePath: String,
    ) {
        val fileName = filePath.substringAfterLast('/')
        val previousDiffs = _state.value.diffs
        _state.update { prev ->
            prev.copy(
                diffs = prev.diffs.map { diff ->
                    if (diff.filePath == filePath) diff.copy(isStaged = false) else diff
                },
                lastCapabilityError = null,
            )
        }
        performLiveCapabilityWrite(
            client = client,
            capability = HostCapability.GIT_VCS,
            onUnsupported = ::recordCapabilityError,
            failed = failedWrite(cascadeId) { lang -> lang.t("unstage $fileName", "取消暂存 $fileName") },
            rollback = { _state.update { it.copy(diffs = previousDiffs) } },
        ) { rpc ->
            rpc.gitUnstageFile(cascadeId = cascadeId, filePath = filePath)
        }
    }

    /** @return why the computer didn't do it, or `null`. It isn't reported here: who asked for it says it, with Retry. */
    public suspend fun discardFile(
        client: AntigravityKmpRpcClient?,
        cascadeId: String,
        filePath: String,
    ): Throwable? {
        val previousDiffs = _state.value.diffs
        val previousIndex = _state.value.selectedDiffFileIndex
        _state.update { prev ->
            val nextDiffs = prev.diffs.filterNot { it.filePath == filePath }
            val nextIndex = if (nextDiffs.isEmpty()) 0 else prev.selectedDiffFileIndex.coerceIn(0, nextDiffs.lastIndex)
            prev.copy(
                diffs = nextDiffs,
                selectedDiffFileIndex = nextIndex,
                lastCapabilityError = null,
            )
        }
        return try {
            client?.gitDiscardFile(cascadeId = cascadeId, filePath = filePath)
            null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            _state.update { it.copy(diffs = previousDiffs, selectedDiffFileIndex = previousIndex) }
            e
        }
    }

    public suspend fun commitChanges(
        client: AntigravityKmpRpcClient?,
        cascadeId: String,
        draft: GitCommitDraft,
    ): GitCommitResult? {
        val trimmedMessage = draft.message.trim()
        if (trimmedMessage.isEmpty()) return null
        val previousResult = _state.value.lastCommitResult
        val previousDiffs = _state.value.diffs
        val optimistic = GitCommitResult(
            commitHash = "local-${Random.nextInt(100000, 999999)}",
            summary = trimmedMessage,
            pushed = draft.pushAfterCommit,
            branchName = "main",
        )
        _state.update { prev ->
            prev.copy(
                lastCommitResult = optimistic,
                diffs = prev.diffs.map { it.copy(isStaged = false, isReviewed = true) },
                lastCapabilityError = null,
            )
        }
        if (client == null) return optimistic

        val remote = performLiveCapabilityWrite(
            client = client,
            capability = HostCapability.GIT_VCS,
            onUnsupported = ::recordCapabilityError,
            failed = failedWrite(cascadeId) { lang -> lang.t("commit the changes", "提交更改") },
            rollback = {
                _state.update {
                    it.copy(lastCommitResult = previousResult, diffs = previousDiffs)
                }
            },
        ) { rpc ->
            rpc.gitCommitChanges(cascadeId = cascadeId, draft = draft)
        }
        if (remote != null) {
            _state.update { it.copy(lastCommitResult = remote) }
        }
        return remote
    }

    public suspend fun pushBranch(
        client: AntigravityKmpRpcClient?,
        cascadeId: String,
        branchName: String = "main",
    ): Boolean {
        val previousResult = _state.value.lastCommitResult
        _state.update { prev ->
            prev.copy(
                lastCommitResult = prev.lastCommitResult?.copy(pushed = true, branchName = branchName),
                lastCapabilityError = null,
            )
        }
        if (client == null) return true
        val pushed = performLiveCapabilityWrite(
            client = client,
            capability = HostCapability.GIT_VCS,
            onUnsupported = ::recordCapabilityError,
            failed = failedWrite(cascadeId) { lang -> lang.t("push the branch", "推送分支") },
            rollback = { _state.update { it.copy(lastCommitResult = previousResult) } },
        ) { rpc ->
            rpc.gitPushBranch(cascadeId = cascadeId, branchName = branchName)
        }
        return pushed == true
    }

    public fun clearCapabilityError() {
        _state.update { it.copy(lastCapabilityError = null) }
    }

    private fun failedWrite(cascadeId: String, couldnt: (AppLanguage) -> String): FailedWrite {
        val lang = language()
        return FailedWrite(couldnt(lang), computerName(cascadeId), lang)
    }

    private fun recordCapabilityError(message: String) {
        _state.update { it.copy(lastCapabilityError = message) }
        onCapabilityError(message)
    }
}
