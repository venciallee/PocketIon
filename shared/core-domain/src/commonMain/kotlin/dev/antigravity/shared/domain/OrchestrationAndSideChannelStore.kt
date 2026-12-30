package dev.antigravity.shared.domain

import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.ComposerAttachmentChip
import dev.antigravity.shared.model.ComposerDraftPart
import dev.antigravity.shared.model.ConversationOverviewSnapshot
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.GitHubPullRequestInfo
import dev.antigravity.shared.model.PendingAgentMessage
import dev.antigravity.shared.model.QueuedMessageEditOutcome
import dev.antigravity.shared.model.QueuedMessageItem
import dev.antigravity.shared.model.QueuedMessageSlot
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.SheetListFailure
import dev.antigravity.shared.model.SideQuestionMessage
import dev.antigravity.shared.model.SideQuestionThread
import dev.antigravity.shared.model.SwarmBoardPayload
import dev.antigravity.shared.model.UnsentQueuedTombstone
import dev.antigravity.shared.model.VoiceCallTranscriptSummary
import dev.antigravity.shared.model.VoiceTranscriptTurn
import dev.antigravity.shared.protocol.AntigravityKmpRpcClient
import dev.antigravity.shared.protocol.HostCapability
import dev.antigravity.shared.protocol.ProtocolCompatibilityEngine
import dev.antigravity.shared.protocol.currentTimeMillis
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.random.Random
import kotlin.time.TimeSource

public data class SwarmBoardCacheConfig(
    public val maxEntries: Int = 12,
    public val activeTtlMs: Long = 8_000L,
    public val settledTtlMs: Long = 60_000L,
    public val negativeTtlMs: Long = 15_000L,
)

/**
 * Bounded LRU + monotonic-TTL L1 cache for lazy-loaded `/swarm` boards keyed by `cascadeId`.
 *
 * - Read hits update LRU recency order and NEVER extend TTL (`fetchedAtMonotonicMs` stays fixed).
 * - TTL uses half-open `[0, ttlMs)` monotonic elapsed time so wall-clock adjustments cannot break expiry.
 * - Supports SWR (`peekStale`) so reopening the Swarm sheet renders immediately while revalidating.
 */
public class SwarmBoardLruCache(
    private val config: SwarmBoardCacheConfig = SwarmBoardCacheConfig(),
    private val nowMonotonicMs: () -> Long = defaultMonotonicMsProvider(),
) {
    public data class Entry(
        public val cascadeId: String,
        public val board: SwarmBoardPayload?,
        public val fetchedAtMonotonicMs: Long,
        public val fetchedAtEpochMs: Long,
        public val ttlMs: Long,
    )

    public sealed interface LookupResult {
        public data class Fresh(public val entry: Entry) : LookupResult
        public data class Stale(public val entry: Entry) : LookupResult
        public data object Miss : LookupResult
    }

    private val entries = linkedMapOf<String, Entry>()

    public val size: Int
        get() = entries.size

    public fun keysSnapshot(): List<String> = entries.keys.toList()

    public fun lookup(cascadeId: String): LookupResult {
        val key = cascadeId.trim()
        if (key.isEmpty()) return LookupResult.Miss
        val existing = entries.remove(key) ?: return LookupResult.Miss
        // Touch LRU recency order without mutating `fetchedAtMonotonicMs`.
        entries[key] = existing
        val now = nowMonotonicMs()
        val ageMs = now - existing.fetchedAtMonotonicMs
        return if (existing.ttlMs > 0L && ageMs >= 0L && ageMs < existing.ttlMs) {
            LookupResult.Fresh(existing)
        } else {
            LookupResult.Stale(existing)
        }
    }

    public fun peekBoard(cascadeId: String): SwarmBoardPayload? =
        entries[cascadeId.trim()]?.board

    public fun put(
        cascadeId: String,
        board: SwarmBoardPayload?,
        ttlMs: Long,
        fetchedAtEpochMs: Long = currentTimeMillis(),
        protectedCascadeIds: Set<String> = emptySet(),
    ): Entry {
        val key = cascadeId.trim()
        val entry = Entry(
            cascadeId = key,
            board = board,
            fetchedAtMonotonicMs = nowMonotonicMs(),
            fetchedAtEpochMs = fetchedAtEpochMs,
            ttlMs = ttlMs.coerceAtLeast(0L),
        )
        entries.remove(key)
        entries[key] = entry
        evictToBudget(maxEntries = config.maxEntries, protectedCascadeIds = protectedCascadeIds + key)
        return entry
    }

    public fun invalidate(cascadeId: String) {
        entries.remove(cascadeId.trim())
    }

    public fun trim(protectedCascadeIds: Set<String> = emptySet(), maxEntries: Int) {
        evictToBudget(maxEntries = maxEntries.coerceAtLeast(0), protectedCascadeIds = protectedCascadeIds)
    }

    public fun clear() {
        entries.clear()
    }

    private fun evictToBudget(maxEntries: Int, protectedCascadeIds: Set<String>) {
        if (entries.size <= maxEntries) return
        val nonProtected = entries.keys.filter { it !in protectedCascadeIds }
        for (candidate in nonProtected) {
            if (entries.size <= maxEntries) break
            entries.remove(candidate)
        }
        // If even protected entries exceed maxEntries, evict oldest remaining.
        val remaining = entries.keys.toList()
        for (candidate in remaining) {
            if (entries.size <= maxEntries) break
            entries.remove(candidate)
        }
    }

    public companion object {
        private val timeMark = TimeSource.Monotonic.markNow()

        public fun defaultMonotonicMsProvider(): () -> Long = {
            timeMark.elapsedNow().inWholeMilliseconds
        }
    }
}

public data class OrchestrationState(
    public val overview: ConversationOverviewSnapshot = ConversationOverviewSnapshot(),
    public val resolvedPullRequests: Map<String, GitHubPullRequestInfo> = emptyMap(),
    public val sideQuestionThread: SideQuestionThread = SideQuestionThread(),
    public val swarmBoard: SwarmBoardPayload? = null,
    public val swarmBoardCascadeId: String? = null,
    public val isLoadingSwarmBoard: Boolean = false,
    /** Why the last read of the board failed, kept until the next one has ended; [swarmBoard] is still the one before. */
    public val swarmBoardFailure: SheetListFailure? = null,
    /** When the computer last said what is on the board, or that there is none. `null`: nobody knows yet. */
    public val swarmBoardUpdatedAtEpochMs: Long? = null,
    public val swarmMemberFilter: String? = null,
    public val queuedMessages: List<QueuedMessageItem> = emptyList(),
    public val voicePlaybackSpeed: Double = 1.0,
    public val lastVoiceCallSummary: VoiceCallTranscriptSummary? = null,
    public val lastCapabilityError: String? = null,
    public val editingQueuedMessageId: String? = null,
    public val unsentQueuedTombstones: List<UnsentQueuedTombstone> = emptyList(),
) {
    public val editingQueuedMessage: QueuedMessageItem?
        get() = editingQueuedMessageId?.let { editId ->
            queuedMessages.firstOrNull { it.id == editId }
        }

    public fun isEditingQueuedMessageFor(cascadeId: String): Boolean {
        val editId = editingQueuedMessageId ?: return false
        val target = queuedMessages.firstOrNull { it.id == editId } ?: return false
        if (cascadeId.isBlank()) return true
        return target.cascadeId.isEmpty() || target.cascadeId == cascadeId
    }

    public fun queuedMessagesFor(cascadeId: String): List<QueuedMessageItem> {
        if (cascadeId.isBlank()) return emptyList()
        return queuedMessages.filter { it.cascadeId.isEmpty() || it.cascadeId == cascadeId }
    }

    public fun unsentTombstonesFor(cascadeId: String): List<UnsentQueuedTombstone> {
        if (cascadeId.isBlank()) return emptyList()
        return unsentQueuedTombstones.filter { it.cascadeId.isEmpty() || it.cascadeId == cascadeId }
    }

    public fun queuedSlotsFor(cascadeId: String): List<QueuedMessageSlot> {
        if (cascadeId.isBlank()) return emptyList()
        val queued = queuedMessagesFor(cascadeId)
        val tombstones = unsentTombstonesFor(cascadeId)
        if (tombstones.isEmpty()) return queued.map { QueuedMessageSlot.Queued(it) }
        val result = ArrayList<QueuedMessageSlot>(queued.size + tombstones.size)
        for (idx in queued.indices) {
            for (t in tombstones) {
                if (t.slotIndex.coerceIn(0, queued.size) == idx) {
                    result.add(QueuedMessageSlot.Unsent(t))
                }
            }
            result.add(QueuedMessageSlot.Queued(queued[idx]))
        }
        for (t in tombstones) {
            if (t.slotIndex.coerceIn(0, queued.size) >= queued.size) {
                result.add(QueuedMessageSlot.Unsent(t))
            }
        }
        return result
    }

    public fun resolvedPullRequest(pr: GitHubPullRequestInfo): GitHubPullRequestInfo {
        val live = resolvedPullRequests[pr.canonicalKey]
        if (live != null && live.normalizedState != "UNKNOWN") {
            return live
        }
        val fromOverview = overview.linkedPullRequests.firstOrNull { it.canonicalKey == pr.canonicalKey }
        if (fromOverview != null && fromOverview.normalizedState != "UNKNOWN") {
            return fromOverview
        }
        return pr
    }
}

/**
 * Shared KMP domain store for Antigravity 2.0 (v2.33) multi-agent orchestration:
 * Conversation Overview, `/btw` Side Question threads, `/swarm` board filtering,
 * queued follow-up messages, and Gemini Live Voice Mode transcripts.
 */
public class OrchestrationAndSideChannelStore(
    private val onCapabilityError: (String) -> Unit = {},
    private val swarmCacheConfig: SwarmBoardCacheConfig = SwarmBoardCacheConfig(),
    swarmMonotonicClock: () -> Long = SwarmBoardLruCache.defaultMonotonicMsProvider(),
    /** The language of the app, read when a failure is put into words. */
    private val language: () -> AppLanguage = { AppLanguage.ENGLISH },
    /** The name of the computer a conversation runs on, `null` when it isn't known. */
    private val computerName: (cascadeId: String) -> String? = { null },
) {
    private val _state = MutableStateFlow(OrchestrationState())
    public val state: StateFlow<OrchestrationState> = _state.asStateFlow()

    private val swarmCacheMutex = Mutex()
    private val swarmLruCache = SwarmBoardLruCache(
        config = swarmCacheConfig,
        nowMonotonicMs = swarmMonotonicClock,
    )
    private val inFlightSwarmFetches = mutableMapOf<String, Deferred<SwarmBoardPayload?>>()

    public suspend fun swarmCacheSize(): Int = swarmCacheMutex.withLock { swarmLruCache.size }

    public fun seedFixture(
        overview: ConversationOverviewSnapshot,
        swarmBoard: SwarmBoardPayload? = null,
        sideQuestionThread: SideQuestionThread = SideQuestionThread(),
        queuedMessages: List<QueuedMessageItem> = emptyList(),
    ) {
        _state.update {
            it.copy(
                overview = overview,
                resolvedPullRequests = emptyMap(),
                swarmBoard = swarmBoard,
                swarmBoardCascadeId = swarmBoard?.coordinatorConversationId ?: swarmBoard?.swarmId,
                isLoadingSwarmBoard = false,
                swarmBoardFailure = null,
                swarmBoardUpdatedAtEpochMs = if (swarmBoard != null) currentTimeMillis() else null,
                swarmMemberFilter = null,
                sideQuestionThread = sideQuestionThread,
                queuedMessages = queuedMessages,
                editingQueuedMessageId = null,
                unsentQueuedTombstones = emptyList(),
                voicePlaybackSpeed = 1.0,
                lastVoiceCallSummary = null,
                lastCapabilityError = null,
            )
        }
    }

    public fun recordResolvedPullRequests(resolved: List<GitHubPullRequestInfo>) {
        val meaningful = resolved.filter { it.normalizedState != "UNKNOWN" }
        if (meaningful.isEmpty()) return
        _state.update { prev ->
            val updatedMap = prev.resolvedPullRequests.toMutableMap()
            for (pr in meaningful) {
                updatedMap[pr.canonicalKey] = pr
            }
            val updatedOverviewPrs = prev.overview.linkedPullRequests.map { existing ->
                updatedMap[existing.canonicalKey] ?: existing
            }
            prev.copy(
                resolvedPullRequests = updatedMap,
                overview = prev.overview.copy(linkedPullRequests = updatedOverviewPrs),
            )
        }
    }

    public fun resetForConversation() {
        _state.update { prev ->
            prev.copy(
                overview = ConversationOverviewSnapshot(),
                lastCapabilityError = null,
            )
        }
    }

    public fun updateLiveOverview(snapshot: ConversationOverviewSnapshot) {
        _state.update { prev ->
            val resolvedMap = prev.resolvedPullRequests
            val mergedPrs = snapshot.linkedPullRequests.map { pr ->
                resolvedMap[pr.canonicalKey]?.takeIf { it.normalizedState != "UNKNOWN" } ?: pr
            }
            prev.copy(
                overview = snapshot.copy(linkedPullRequests = mergedPrs),
                lastCapabilityError = null,
            )
        }
    }

    public fun mergeFallbackOverviewPullRequests(extractedPullRequests: List<GitHubPullRequestInfo>) {
        if (extractedPullRequests.isEmpty()) return
        _state.update { prev ->
            val resolvedMap = prev.resolvedPullRequests
            val existingKeys = prev.overview.linkedPullRequests.map { it.canonicalKey }.toMutableSet()
            val merged = prev.overview.linkedPullRequests.map { pr ->
                resolvedMap[pr.canonicalKey] ?: pr
            }.toMutableList()
            for (pr in extractedPullRequests) {
                if (existingKeys.add(pr.canonicalKey)) {
                    merged.add(resolvedMap[pr.canonicalKey] ?: pr)
                }
            }
            prev.copy(overview = prev.overview.copy(linkedPullRequests = merged))
        }
    }

    public suspend fun refreshOverview(
        client: AntigravityKmpRpcClient?,
        cascadeId: String,
    ): ConversationOverviewSnapshot {
        if (client == null) return _state.value.overview
        return try {
            val fetched = client.fetchConversationOverview(cascadeId)
            val resolvedMap = _state.value.resolvedPullRequests
            val mergedPrs = fetched.linkedPullRequests.map { pr ->
                resolvedMap[pr.canonicalKey]?.takeIf { it.normalizedState != "UNKNOWN" } ?: pr
            }
            val mergedOverview = fetched.copy(linkedPullRequests = mergedPrs)
            _state.update { it.copy(overview = mergedOverview, lastCapabilityError = null) }
            mergedOverview
        } catch (c: CancellationException) {
            throw c
        } catch (e: Throwable) {
            val msg = if (ProtocolCompatibilityEngine.isMethodUnimplementedError(e)) {
                client.capabilityProfile().userFacingUnsupportedMessage(HostCapability.CONVERSATION_OVERVIEW)
            } else {
                e.message ?: "Failed to refresh conversation overview"
            }
            recordCapabilityError(msg)
            _state.value.overview
        }
    }

    private fun failedWrite(cascadeId: String, couldnt: AppLanguage.() -> String): FailedWrite =
        language().let { lang -> FailedWrite(lang.couldnt(), computerName(cascadeId), lang) }

    public suspend fun cancelBackgroundTask(
        client: AntigravityKmpRpcClient?,
        cascadeId: String,
        taskId: String,
    ) {
        val previousOverview = _state.value.overview
        _state.update { prev ->
            prev.copy(
                overview = prev.overview.copy(
                    backgroundTasks = prev.overview.backgroundTasks.map { task ->
                        if (task.id == taskId) task.copy(status = CortexStepStatus.CANCELLED) else task
                    },
                ),
                lastCapabilityError = null,
            )
        }
        performLiveCapabilityWrite(
            client = client,
            capability = HostCapability.BACKGROUND_TASK_CONTROL,
            failed = failedWrite(cascadeId) { t("stop the background task", "停止后台任务") },
            onUnsupported = ::recordCapabilityError,
            rollback = { _state.update { it.copy(overview = previousOverview) } },
        ) { rpc ->
            rpc.cancelBackgroundTask(cascadeId = cascadeId, taskId = taskId)
        }
    }

    public suspend fun stopSubagent(
        client: AntigravityKmpRpcClient?,
        cascadeId: String,
        subagentId: String,
    ) {
        val previousOverview = _state.value.overview
        _state.update { prev ->
            prev.copy(
                overview = prev.overview.copy(
                    activeSubagents = prev.overview.activeSubagents.map { sub ->
                        if (sub.subagentId == subagentId) sub.copy(status = CortexStepStatus.CANCELLED) else sub
                    },
                ),
                lastCapabilityError = null,
            )
        }
        performLiveCapabilityWrite(
            client = client,
            capability = HostCapability.BACKGROUND_TASK_CONTROL,
            failed = failedWrite(cascadeId) { t("stop the subagent", "停止子 Agent") },
            onUnsupported = ::recordCapabilityError,
            rollback = { _state.update { it.copy(overview = previousOverview) } },
        ) { rpc ->
            rpc.stopSubagent(cascadeId = cascadeId, subagentId = subagentId)
        }
    }

    public fun openSideQuestion(cascadeId: String) {
        _state.update { prev ->
            val thread = if (prev.sideQuestionThread.parentCascadeId == cascadeId) {
                prev.sideQuestionThread
            } else {
                SideQuestionThread(
                    parentCascadeId = cascadeId,
                    messages = emptyList(),
                    isLoading = false,
                )
            }
            prev.copy(sideQuestionThread = thread)
        }
    }

    public suspend fun sendSideQuestion(
        client: AntigravityKmpRpcClient?,
        prompt: String,
        cascadeId: String? = null,
        isCloud: Boolean = false,
        modelId: String? = null,
    ) {
        val trimmed = prompt.trim()
        if (trimmed.isEmpty()) return
        val parentCascadeId = cascadeId ?: _state.value.sideQuestionThread.parentCascadeId
        val now = currentTimeMillis()
        val userMsg = SideQuestionMessage(
            id = "btw-user-$now-${Random.nextInt(100, 999)}",
            isUser = true,
            text = trimmed,
            createdAtEpochMs = now,
        )

        if (client == null) {
            val offlineAnswer = if (trimmed.contains("Mutex", ignoreCase = true)) {
                "No — each tenant owns an isolated bucket struct with its own sync.Mutex, so locking b.mu never blocks other tenants."
            } else {
                "Read-only /btw answer for: $trimmed"
            }
            val assistantMsg = SideQuestionMessage(
                id = "btw-assistant-${now + 1}-${Random.nextInt(100, 999)}",
                isUser = false,
                text = offlineAnswer,
                createdAtEpochMs = now + 1,
            )
            _state.update { prev ->
                prev.copy(
                    sideQuestionThread = prev.sideQuestionThread.copy(
                        parentCascadeId = parentCascadeId,
                        messages = prev.sideQuestionThread.messages + userMsg + assistantMsg,
                        isLoading = false,
                    ),
                    lastCapabilityError = null,
                )
            }
            return
        }

        val previousThread = _state.value.sideQuestionThread
        _state.update { prev ->
            prev.copy(
                sideQuestionThread = prev.sideQuestionThread.copy(
                    parentCascadeId = parentCascadeId,
                    messages = prev.sideQuestionThread.messages + userMsg,
                    isLoading = true,
                ),
                lastCapabilityError = null,
            )
        }

        val answer = performLiveCapabilityWrite(
            client = client,
            capability = HostCapability.SIDE_QUESTION,
            failed = failedWrite(parentCascadeId) { t("ask the side question", "发送旁路提问") },
            onUnsupported = ::recordCapabilityError,
            rollback = { _state.update { it.copy(sideQuestionThread = previousThread) } },
        ) { rpc ->
            rpc.sendSideQuestion(
                cascadeId = parentCascadeId,
                question = trimmed,
                isCloud = isCloud,
                modelId = modelId,
            )
        }

        if (answer != null) {
            val replyNow = currentTimeMillis()
            val assistantMsg = SideQuestionMessage(
                id = "btw-assistant-$replyNow-${Random.nextInt(100, 999)}",
                isUser = false,
                text = answer,
                createdAtEpochMs = replyNow,
            )
            _state.update { prev ->
                prev.copy(
                    sideQuestionThread = prev.sideQuestionThread.copy(
                        messages = prev.sideQuestionThread.messages + assistantMsg,
                        isLoading = false,
                    ),
                )
            }
        }
    }

    public fun insertSideQuestionIntoMain(): String? {
        val messages = _state.value.sideQuestionThread.messages
        if (messages.isEmpty()) return null
        val formatted = messages.joinToString("\n") { msg ->
            val prefix = if (msg.isUser) "Q:" else "A:"
            "$prefix ${msg.text}"
        }
        return "[From /btw side question]\n$formatted"
    }

    public fun setSwarmMemberFilter(memberName: String?) {
        _state.update { it.copy(swarmMemberFilter = memberName) }
    }

    public fun enqueueFollowUp(
        text: String,
        attachments: List<ComposerAttachmentChip> = emptyList(),
        cascadeId: String = "",
        clientMessageId: String? = null,
        serverMessageId: String? = null,
        dispatchedToServer: Boolean = false,
        draftParts: List<ComposerDraftPart> = emptyList(),
    ): QueuedMessageItem? {
        val trimmed = text.trim()
        if (trimmed.isEmpty() && attachments.isEmpty() && draftParts.isEmpty()) return null
        val createdAt = currentTimeMillis()
        var item: QueuedMessageItem? = null
        _state.update { prev ->
            // Edits, deletes and reorders address a queued message by id, so two messages queued
            // in the same millisecond must never share one.
            val takenIds = prev.queuedMessages.mapTo(HashSet()) { it.id }
            var id: String
            var attempt = 0
            do {
                val suffix = Random.nextInt(100, 1000)
                id = if (attempt < 32) "queued-$createdAt-$suffix" else "queued-$createdAt-$suffix-$attempt"
                attempt++
            } while (id in takenIds)
            val resolvedClientId = clientMessageId?.trim()?.takeIf { it.isNotEmpty() } ?: "msg-queued-$id"
            val built = QueuedMessageItem(
                id = id,
                text = trimmed,
                attachments = attachments,
                createdAtEpochMs = createdAt,
                cascadeId = cascadeId,
                serverMessageId = serverMessageId?.trim()?.takeIf { it.isNotEmpty() },
                clientMessageId = resolvedClientId,
                dispatchedToServer = dispatchedToServer || !serverMessageId.isNullOrBlank(),
                draftParts = draftParts,
            )
            item = built
            prev.copy(queuedMessages = prev.queuedMessages + built)
        }
        return item
    }

    public fun restorePersistedQueuedMessages(items: List<QueuedMessageItem>) {
        if (items.isEmpty()) return
        _state.update { prev ->
            val existingIds = prev.queuedMessages.mapTo(HashSet()) { it.id }
            val existingServerIds = prev.queuedMessages.mapNotNullTo(HashSet()) { it.serverMessageId?.takeIf(String::isNotBlank) }
            val existingClientIds = prev.queuedMessages.mapNotNullTo(HashSet()) { it.clientMessageId?.takeIf(String::isNotBlank) }
            val toAdd = items.filter { candidate ->
                candidate.id !in existingIds &&
                    (candidate.serverMessageId.isNullOrBlank() || candidate.serverMessageId !in existingServerIds) &&
                    (candidate.clientMessageId.isNullOrBlank() || candidate.clientMessageId !in existingClientIds)
            }
            if (toAdd.isEmpty()) prev else prev.copy(queuedMessages = toAdd + prev.queuedMessages)
        }
    }

    public fun markQueuedMessageDispatchedToServer(
        localId: String,
        serverMessageId: String? = null,
    ) {
        if (localId.isBlank()) return
        val cleanServerId = serverMessageId?.trim()?.takeIf { it.isNotEmpty() }
        _state.update { prev ->
            var changed = false
            val updated = prev.queuedMessages.map { item ->
                if (item.id == localId) {
                    val nextServerId = cleanServerId ?: item.serverMessageId
                    if (!item.dispatchedToServer || item.serverMessageId != nextServerId) {
                        changed = true
                        item.copy(
                            serverMessageId = nextServerId,
                            dispatchedToServer = true,
                        )
                    } else {
                        item
                    }
                } else {
                    item
                }
            }
            if (changed) prev.copy(queuedMessages = updated) else prev
        }
    }

    public fun markQueuedMessageLocalFallback(localId: String) {
        if (localId.isBlank()) return
        _state.update { prev ->
            var changed = false
            val updated = prev.queuedMessages.map { item ->
                if (item.id == localId && (item.dispatchedToServer || item.serverMessageId != null)) {
                    changed = true
                    item.copy(serverMessageId = null, dispatchedToServer = false)
                } else {
                    item
                }
            }
            if (changed) prev.copy(queuedMessages = updated) else prev
        }
    }

    public fun replaceQueuedMessageIdentity(
        localId: String,
        newClientMessageId: String,
        newServerMessageId: String? = null,
        dispatchedToServer: Boolean = true,
    ) {
        if (localId.isBlank()) return
        _state.update { prev ->
            var changed = false
            val updated = prev.queuedMessages.map { item ->
                if (item.id == localId) {
                    changed = true
                    item.copy(
                        clientMessageId = newClientMessageId,
                        serverMessageId = newServerMessageId?.trim()?.takeIf { it.isNotEmpty() },
                        dispatchedToServer = dispatchedToServer || !newServerMessageId.isNullOrBlank(),
                    )
                } else {
                    item
                }
            }
            if (changed) prev.copy(queuedMessages = updated) else prev
        }
    }

    /**
     * Reconciles server-authoritative `WHEN_IDLE` entries from `pending_agent_messages_update`
     * into [OrchestrationState.queuedMessages] for [cascadeId]:
     * - Promotes matching optimistic/in-flight local items to carry their real `serverMessageId`.
     * - Imports items queued from PC Desktop / Antigravity Browser (and recovers items after restart).
     * - Prunes previously server-backed items no longer present on the server (consumed or deleted on PC),
     *   except items currently in-flight (`inFlightLocalIds`) or actively being edited in place.
     * - Preserves purely local-only/offline items (`!item.isServerBacked`) untouched.
     */
    public fun reconcileServerPendingQueuedMessages(
        cascadeId: String,
        serverMessages: List<PendingAgentMessage>,
        inFlightLocalIds: Set<String> = emptySet(),
        suppressedServerIds: Set<String> = emptySet(),
        suppressedClientIds: Set<String> = emptySet(),
    ): Boolean {
        if (cascadeId.isBlank()) return false
        val filteredServer = serverMessages.filter { msg ->
            msg.isQueuedWhenIdle &&
                (msg.id.isBlank() || msg.id !in suppressedServerIds) &&
                (msg.clientMessageId.isNullOrBlank() || msg.clientMessageId !in suppressedClientIds)
        }
        var didChange = false
        _state.update { prev ->
            val otherCascadeItems = prev.queuedMessages.filter { it.cascadeId.isNotEmpty() && it.cascadeId != cascadeId }
            val existingForCascade = prev.queuedMessages.filter { it.cascadeId.isEmpty() || it.cascadeId == cascadeId }
            val editingId = prev.editingQueuedMessageId

            val availableLocal = existingForCascade.toMutableList()
            val reconciledServerItems = ArrayList<QueuedMessageItem>(filteredServer.size)
            val matchedLocalIds = hashSetOf<String>()

            fun takeMatchingLocal(srv: PendingAgentMessage): QueuedMessageItem? {
                val srvId = srv.id.trim().takeIf { it.isNotEmpty() }
                val srvClientId = srv.clientMessageId?.trim()?.takeIf { it.isNotEmpty() }
                if (srvId != null) {
                    val byServerId = availableLocal.indexOfFirst { it.serverMessageId == srvId }
                    if (byServerId >= 0) return availableLocal.removeAt(byServerId)
                }
                if (srvClientId != null) {
                    val byClientId = availableLocal.indexOfFirst { it.clientMessageId == srvClientId }
                    if (byClientId >= 0) return availableLocal.removeAt(byClientId)
                }
                val normalizedSrvText = srv.text.trim()
                val byDispatchedText = availableLocal.indexOfFirst { local ->
                    (local.dispatchedToServer || local.id in inFlightLocalIds) &&
                        local.serverMessageId.isNullOrBlank() &&
                        local.text.trim() == normalizedSrvText
                }
                if (byDispatchedText >= 0) return availableLocal.removeAt(byDispatchedText)
                return null
            }

            for (srv in filteredServer) {
                val srvId = srv.id.trim().takeIf { it.isNotEmpty() }
                val matched = takeMatchingLocal(srv)
                if (matched != null) {
                    matchedLocalIds.add(matched.id)
                    val preserveEditedDraft = matched.id == editingId
                    reconciledServerItems.add(
                        matched.copy(
                            cascadeId = cascadeId,
                            text = if (preserveEditedDraft) matched.text else srv.text.ifBlank { matched.text },
                            attachments = if (preserveEditedDraft || matched.attachments.isNotEmpty()) {
                                matched.attachments
                            } else {
                                srv.attachments
                            },
                            createdAtEpochMs = if (matched.createdAtEpochMs > 0L) matched.createdAtEpochMs else srv.createdAtEpochMs,
                            serverMessageId = srvId ?: matched.serverMessageId,
                            clientMessageId = srv.clientMessageId ?: matched.clientMessageId,
                            dispatchedToServer = true,
                        )
                    )
                } else {
                    val stableId = if (srvId != null) "srv-queued-$srvId" else "srv-queued-${srv.clientMessageId ?: srv.hashCode()}"
                    reconciledServerItems.add(
                        QueuedMessageItem(
                            id = stableId,
                            text = srv.text,
                            attachments = srv.attachments,
                            createdAtEpochMs = srv.createdAtEpochMs.takeIf { it > 0L } ?: currentTimeMillis(),
                            cascadeId = cascadeId,
                            serverMessageId = srvId,
                            clientMessageId = srv.clientMessageId,
                            dispatchedToServer = true,
                        )
                    )
                }
            }

            val retainedLocal = availableLocal.filter { local ->
                local.id == editingId ||
                    local.id in inFlightLocalIds ||
                    !local.isServerBacked
            }

            val mergedForCascade = reconciledServerItems + retainedLocal
            val nextAll = otherCascadeItems + mergedForCascade
            if (nextAll == prev.queuedMessages) {
                prev
            } else {
                didChange = true
                val nextEditing = if (editingId != null && nextAll.none { it.id == editingId }) null else editingId
                prev.copy(
                    queuedMessages = nextAll,
                    editingQueuedMessageId = nextEditing,
                )
            }
        }
        return didChange
    }

    public fun queuedMessagesFor(cascadeId: String): List<QueuedMessageItem> =
        _state.value.queuedMessagesFor(cascadeId)

    public fun unsentTombstonesFor(cascadeId: String): List<UnsentQueuedTombstone> =
        _state.value.unsentTombstonesFor(cascadeId)

    public fun queuedSlotsFor(cascadeId: String): List<QueuedMessageSlot> =
        _state.value.queuedSlotsFor(cascadeId)

    public fun isEditingQueuedMessage(cascadeId: String): Boolean =
        _state.value.isEditingQueuedMessageFor(cascadeId)

    public fun beginEditingQueuedMessage(id: String): QueuedMessageItem? {
        var target: QueuedMessageItem? = null
        _state.update { prev ->
            val found = prev.queuedMessages.firstOrNull { it.id == id }
            if (found == null) {
                prev
            } else {
                target = found
                prev.copy(editingQueuedMessageId = found.id)
            }
        }
        return target
    }

    public fun cancelEditingQueuedMessage() {
        _state.update { prev ->
            if (prev.editingQueuedMessageId == null) prev else prev.copy(editingQueuedMessageId = null)
        }
    }

    public fun commitEditingQueuedMessage(
        newText: String,
        attachments: List<ComposerAttachmentChip>? = null,
        id: String? = null,
        draftParts: List<ComposerDraftPart>? = null,
    ): QueuedMessageEditOutcome {
        var outcome: QueuedMessageEditOutcome = QueuedMessageEditOutcome.None
        _state.update { prev ->
            val targetId = id ?: prev.editingQueuedMessageId ?: return@update prev
            val idx = prev.queuedMessages.indexOfFirst { it.id == targetId }
            if (idx < 0) {
                return@update if (prev.editingQueuedMessageId == targetId) {
                    prev.copy(editingQueuedMessageId = null)
                } else {
                    prev
                }
            }
            val existing = prev.queuedMessages[idx]
            val trimmed = newText.trim()
            val effectiveAttachments = attachments ?: existing.attachments
            if (trimmed.isEmpty() && effectiveAttachments.isEmpty()) {
                val localIdx = localIndexInCascade(prev.queuedMessages, idx, existing.cascadeId)
                val tombstone = UnsentQueuedTombstone(
                    id = "unsent-${existing.id}-${currentTimeMillis()}",
                    cascadeId = existing.cascadeId,
                    text = existing.text,
                    attachments = existing.attachments,
                    slotIndex = localIdx,
                    unsentAtEpochMs = currentTimeMillis(),
                    draftParts = existing.draftParts,
                )
                outcome = QueuedMessageEditOutcome.Unsent(tombstone)
                prev.copy(
                    queuedMessages = prev.queuedMessages.filterIndexed { i, _ -> i != idx },
                    editingQueuedMessageId = if (prev.editingQueuedMessageId == targetId) null else prev.editingQueuedMessageId,
                    unsentQueuedTombstones = insertTombstoneForUnsent(
                        tombstones = prev.unsentQueuedTombstones,
                        newTombstone = tombstone,
                        removedLocalIdx = localIdx,
                    ),
                )
            } else {
                val updatedItem = existing.copy(
                    text = trimmed,
                    attachments = effectiveAttachments,
                    draftParts = draftParts ?: existing.draftParts,
                )
                outcome = QueuedMessageEditOutcome.Updated(updatedItem)
                prev.copy(
                    queuedMessages = prev.queuedMessages.mapIndexed { i, item ->
                        if (i == idx) updatedItem else item
                    },
                    editingQueuedMessageId = if (prev.editingQueuedMessageId == targetId) null else prev.editingQueuedMessageId,
                )
            }
        }
        return outcome
    }

    public fun unsendQueuedMessage(id: String): UnsentQueuedTombstone? {
        var created: UnsentQueuedTombstone? = null
        _state.update { prev ->
            val idx = prev.queuedMessages.indexOfFirst { it.id == id }
            if (idx < 0) {
                prev
            } else {
                val existing = prev.queuedMessages[idx]
                val localIdx = localIndexInCascade(prev.queuedMessages, idx, existing.cascadeId)
                val tombstone = UnsentQueuedTombstone(
                    id = "unsent-${existing.id}-${currentTimeMillis()}",
                    cascadeId = existing.cascadeId,
                    text = existing.text,
                    attachments = existing.attachments,
                    slotIndex = localIdx,
                    unsentAtEpochMs = currentTimeMillis(),
                    draftParts = existing.draftParts,
                )
                created = tombstone
                prev.copy(
                    queuedMessages = prev.queuedMessages.filterIndexed { i, _ -> i != idx },
                    editingQueuedMessageId = if (prev.editingQueuedMessageId == id) null else prev.editingQueuedMessageId,
                    unsentQueuedTombstones = insertTombstoneForUnsent(
                        tombstones = prev.unsentQueuedTombstones,
                        newTombstone = tombstone,
                        removedLocalIdx = localIdx,
                    ),
                )
            }
        }
        return created
    }

    public fun reEditUnsentTombstone(tombstoneId: String): UnsentQueuedTombstone? {
        var popped: UnsentQueuedTombstone? = null
        _state.update { prev ->
            val idx = prev.unsentQueuedTombstones.indexOfFirst { it.id == tombstoneId }
            if (idx < 0) {
                prev
            } else {
                popped = prev.unsentQueuedTombstones[idx]
                prev.copy(
                    unsentQueuedTombstones = prev.unsentQueuedTombstones.filterIndexed { i, _ -> i != idx },
                )
            }
        }
        return popped
    }

    public fun dismissUnsentTombstone(tombstoneId: String): Boolean {
        var removed = false
        _state.update { prev ->
            val idx = prev.unsentQueuedTombstones.indexOfFirst { it.id == tombstoneId }
            if (idx < 0) {
                prev
            } else {
                removed = true
                prev.copy(
                    unsentQueuedTombstones = prev.unsentQueuedTombstones.filterIndexed { i, _ -> i != idx },
                )
            }
        }
        return removed
    }

    public fun clearUnsentTombstones(cascadeId: String) {
        if (cascadeId.isBlank()) return
        _state.update { prev ->
            if (prev.unsentQueuedTombstones.none { it.cascadeId.isEmpty() || it.cascadeId == cascadeId }) {
                prev
            } else {
                prev.copy(
                    unsentQueuedTombstones = prev.unsentQueuedTombstones.filterNot {
                        it.cascadeId.isEmpty() || it.cascadeId == cascadeId
                    },
                )
            }
        }
    }

    public fun clearAllUnsentTombstones() {
        _state.update { prev ->
            if (prev.unsentQueuedTombstones.isEmpty()) prev else prev.copy(unsentQueuedTombstones = emptyList())
        }
    }

    public fun takeQueuedMessage(id: String): QueuedMessageItem? {
        var popped: QueuedMessageItem? = null
        _state.update { prev ->
            val idx = prev.queuedMessages.indexOfFirst { it.id == id }
            if (idx < 0) {
                prev
            } else {
                val item = prev.queuedMessages[idx]
                val localIdx = localIndexInCascade(prev.queuedMessages, idx, item.cascadeId)
                popped = item
                prev.copy(
                    queuedMessages = prev.queuedMessages.filterIndexed { i, _ -> i != idx },
                    editingQueuedMessageId = if (prev.editingQueuedMessageId == id) null else prev.editingQueuedMessageId,
                    unsentQueuedTombstones = adjustTombstonesAfterRemoval(
                        tombstones = prev.unsentQueuedTombstones,
                        cascadeId = item.cascadeId,
                        removedLocalIdx = localIdx,
                    ),
                )
            }
        }
        return popped
    }

    public fun dequeueNextFollowUp(cascadeId: String): QueuedMessageItem? {
        var popped: QueuedMessageItem? = null
        _state.update { prev ->
            if (prev.isEditingQueuedMessageFor(cascadeId)) {
                return@update prev
            }
            val idx = prev.queuedMessages.indexOfFirst {
                it.cascadeId.isEmpty() || it.cascadeId == cascadeId
            }
            if (idx < 0) {
                prev
            } else {
                val item = prev.queuedMessages[idx]
                val effectiveCid = item.cascadeId.ifEmpty { cascadeId }
                val localIdx = localIndexInCascade(prev.queuedMessages, idx, effectiveCid)
                popped = item
                prev.copy(
                    queuedMessages = prev.queuedMessages.filterIndexed { i, _ -> i != idx },
                    editingQueuedMessageId = if (prev.editingQueuedMessageId == item.id) null else prev.editingQueuedMessageId,
                    unsentQueuedTombstones = adjustTombstonesAfterRemoval(
                        tombstones = prev.unsentQueuedTombstones,
                        cascadeId = effectiveCid,
                        removedLocalIdx = localIdx,
                    ),
                )
            }
        }
        return popped
    }

    /**
     * Dequeues the next **local-only** queued item for [cascadeId] (skipping server-backed
     * `WHEN_IDLE` items that the PC/Cloud host automatically delivers when the turn finishes,
     * as well as any in-flight server dispatch IDs).
     */
    public fun dequeueNextLocalFollowUp(
        cascadeId: String,
        excludedIds: Set<String> = emptySet(),
    ): QueuedMessageItem? {
        var popped: QueuedMessageItem? = null
        _state.update { prev ->
            if (prev.isEditingQueuedMessageFor(cascadeId)) {
                return@update prev
            }
            val idx = prev.queuedMessages.indexOfFirst {
                (it.cascadeId.isEmpty() || it.cascadeId == cascadeId) &&
                    !it.isServerBacked &&
                    it.id !in excludedIds
            }
            if (idx < 0) {
                prev
            } else {
                val item = prev.queuedMessages[idx]
                val effectiveCid = item.cascadeId.ifEmpty { cascadeId }
                val localIdx = localIndexInCascade(prev.queuedMessages, idx, effectiveCid)
                popped = item
                prev.copy(
                    queuedMessages = prev.queuedMessages.filterIndexed { i, _ -> i != idx },
                    editingQueuedMessageId = if (prev.editingQueuedMessageId == item.id) null else prev.editingQueuedMessageId,
                    unsentQueuedTombstones = adjustTombstonesAfterRemoval(
                        tombstones = prev.unsentQueuedTombstones,
                        cascadeId = effectiveCid,
                        removedLocalIdx = localIdx,
                    ),
                )
            }
        }
        return popped
    }

    public fun updateQueuedMessage(
        id: String,
        newText: String,
        draftParts: List<ComposerDraftPart>? = null,
    ) {
        _state.update { prev ->
            prev.copy(
                queuedMessages = prev.queuedMessages.map { item ->
                    if (item.id == id) {
                        item.copy(
                            text = newText,
                            draftParts = draftParts ?: item.draftParts,
                        )
                    } else {
                        item
                    }
                },
            )
        }
    }

    public fun moveQueuedMessage(cascadeId: String, from: Int, to: Int) {
        if (cascadeId.isBlank() || from == to) return
        _state.update { prev ->
            val matchingSlots = mutableListOf<Int>()
            prev.queuedMessages.forEachIndexed { idx, item ->
                if (item.cascadeId.isEmpty() || item.cascadeId == cascadeId) {
                    matchingSlots.add(idx)
                }
            }
            if (from !in matchingSlots.indices || to !in matchingSlots.indices) {
                prev
            } else {
                val subset = matchingSlots.map { prev.queuedMessages[it] }.toMutableList()
                val moved = subset.removeAt(from)
                subset.add(to, moved)
                val updated = prev.queuedMessages.toMutableList()
                matchingSlots.forEachIndexed { subsetIdx, slot ->
                    updated[slot] = subset[subsetIdx]
                }
                prev.copy(queuedMessages = updated)
            }
        }
    }

    public fun reinsertQueuedMessage(
        item: QueuedMessageItem,
        cascadeId: String,
        index: Int,
    ) {
        if (cascadeId.isBlank()) return
        _state.update { prev ->
            if (prev.queuedMessages.any { it.id == item.id }) {
                prev
            } else {
                val matchingSlots = mutableListOf<Int>()
                prev.queuedMessages.forEachIndexed { idx, existing ->
                    if (existing.cascadeId.isEmpty() || existing.cascadeId == cascadeId) {
                        matchingSlots.add(idx)
                    }
                }
                val updated = prev.queuedMessages.toMutableList()
                val insertSlot = when {
                    matchingSlots.isEmpty() -> updated.size
                    index <= 0 -> matchingSlots.first()
                    index >= matchingSlots.size -> matchingSlots.last() + 1
                    else -> matchingSlots[index]
                }
                updated.add(insertSlot, item)
                prev.copy(queuedMessages = updated)
            }
        }
    }

    public fun removeQueuedMessage(id: String) {
        _state.update { prev ->
            val idx = prev.queuedMessages.indexOfFirst { it.id == id }
            if (idx < 0) {
                prev
            } else {
                val item = prev.queuedMessages[idx]
                val localIdx = localIndexInCascade(prev.queuedMessages, idx, item.cascadeId)
                prev.copy(
                    queuedMessages = prev.queuedMessages.filterIndexed { i, _ -> i != idx },
                    editingQueuedMessageId = if (prev.editingQueuedMessageId == id) null else prev.editingQueuedMessageId,
                    unsentQueuedTombstones = adjustTombstonesAfterRemoval(
                        tombstones = prev.unsentQueuedTombstones,
                        cascadeId = item.cascadeId,
                        removedLocalIdx = localIdx,
                    ),
                )
            }
        }
    }

    public fun migrateCascadeId(oldId: String, newId: String) {
        if (oldId.isBlank() || newId.isBlank() || oldId == newId) return
        _state.update { prev ->
            val hasQueued = prev.queuedMessages.any { it.cascadeId == oldId }
            val hasTombstones = prev.unsentQueuedTombstones.any { it.cascadeId == oldId }
            if (!hasQueued && !hasTombstones) {
                prev
            } else {
                prev.copy(
                    queuedMessages = if (hasQueued) {
                        prev.queuedMessages.map { item ->
                            if (item.cascadeId == oldId) item.copy(cascadeId = newId) else item
                        }
                    } else {
                        prev.queuedMessages
                    },
                    unsentQueuedTombstones = if (hasTombstones) {
                        prev.unsentQueuedTombstones.map { tombstone ->
                            if (tombstone.cascadeId == oldId) tombstone.copy(cascadeId = newId) else tombstone
                        }
                    } else {
                        prev.unsentQueuedTombstones
                    },
                )
            }
        }
    }

    private fun matchesCascade(itemCascadeId: String, targetCascadeId: String): Boolean =
        targetCascadeId.isEmpty() || itemCascadeId.isEmpty() || itemCascadeId == targetCascadeId

    private fun localIndexInCascade(
        items: List<QueuedMessageItem>,
        globalIndex: Int,
        cascadeId: String,
    ): Int {
        var local = 0
        for (i in 0 until globalIndex) {
            if (matchesCascade(items[i].cascadeId, cascadeId)) {
                local += 1
            }
        }
        return local
    }

    private fun adjustTombstonesAfterRemoval(
        tombstones: List<UnsentQueuedTombstone>,
        cascadeId: String,
        removedLocalIdx: Int,
    ): List<UnsentQueuedTombstone> {
        if (tombstones.isEmpty()) return tombstones
        return tombstones.map { t ->
            if (matchesCascade(t.cascadeId, cascadeId) && t.slotIndex > removedLocalIdx) {
                t.copy(slotIndex = (t.slotIndex - 1).coerceAtLeast(0))
            } else {
                t
            }
        }
    }

    private fun insertTombstoneForUnsent(
        tombstones: List<UnsentQueuedTombstone>,
        newTombstone: UnsentQueuedTombstone,
        removedLocalIdx: Int,
    ): List<UnsentQueuedTombstone> {
        val result = ArrayList<UnsentQueuedTombstone>(tombstones.size + 1)
        var inserted = false
        for (t in tombstones) {
            if (matchesCascade(t.cascadeId, newTombstone.cascadeId) && t.slotIndex > removedLocalIdx) {
                if (!inserted) {
                    result.add(newTombstone)
                    inserted = true
                }
                result.add(t.copy(slotIndex = (t.slotIndex - 1).coerceAtLeast(0)))
            } else {
                result.add(t)
            }
        }
        if (!inserted) {
            result.add(newTombstone)
        }
        return result
    }

    public fun clearCapabilityError() {
        _state.update { it.copy(lastCapabilityError = null) }
    }

    /**
     * Zero-network L1 projection when the active conversation changes or the Swarm sheet opens:
     * immediately projects any cached board for [cascadeId] and prevents another conversation's
     * Swarm board from leaking into view.
     */
    public suspend fun activateSwarmForConversation(cascadeId: String) {
        val cleanId = cascadeId.trim()
        val cachedEntry = if (cleanId.isEmpty()) {
            null
        } else {
            swarmCacheMutex.withLock {
                when (val lookup = swarmLruCache.lookup(cleanId)) {
                    is SwarmBoardLruCache.LookupResult.Fresh -> lookup.entry
                    is SwarmBoardLruCache.LookupResult.Stale -> lookup.entry
                    SwarmBoardLruCache.LookupResult.Miss -> null
                }
            }
        }
        _state.update { prev ->
            if (prev.swarmBoardCascadeId == cleanId && prev.swarmBoard == cachedEntry?.board) {
                prev
            } else {
                prev.copy(
                    swarmBoard = cachedEntry?.board,
                    swarmBoardCascadeId = cleanId.takeIf { it.isNotEmpty() },
                    isLoadingSwarmBoard = false,
                    swarmBoardFailure = null,
                    swarmBoardUpdatedAtEpochMs = cachedEntry?.fetchedAtEpochMs,
                    swarmMemberFilter = null,
                )
            }
        }
    }

    /**
     * Lazy-loads the `/swarm` board for [cascadeId] using:
     * 1. Monotonic TTL hit check (0 network calls while fresh unless [forceRefresh] is true).
     * 2. SWR instant projection of stale cached boards (silent background refresh without clearing UI).
     * 3. Per-`cascadeId` in-flight coalescing so rapid re-opens share one single RPC.
     * 4. Bounded LRU eviction (`maxEntries = 12` by default).
     *
     * @param channel how the computer is reached: it says whose sign-in a refused read is about
     */
    public suspend fun refreshSwarmBoard(
        cascadeId: String,
        isConversationRunning: Boolean = false,
        forceRefresh: Boolean = false,
        protectedCascadeIds: Set<String> = emptySet(),
        channel: RemoteConnectionChannel? = null,
        fetcher: suspend () -> SwarmBoardPayload?,
    ): SwarmBoardPayload? {
        val cleanId = cascadeId.trim()
        if (cleanId.isEmpty()) return null

        var staleBoard: SwarmBoardPayload? = null
        var staleUpdatedAt: Long? = null
        var joinedInFlight: Deferred<SwarmBoardPayload?>? = null
        var ownedDeferred: CompletableDeferred<SwarmBoardPayload?>? = null

        val freshHit = swarmCacheMutex.withLock {
            val lookup = swarmLruCache.lookup(cleanId)
            if (!forceRefresh && lookup is SwarmBoardLruCache.LookupResult.Fresh) {
                return@withLock lookup.entry
            }
            when (lookup) {
                is SwarmBoardLruCache.LookupResult.Fresh -> {
                    staleBoard = lookup.entry.board
                    staleUpdatedAt = lookup.entry.fetchedAtEpochMs
                }
                is SwarmBoardLruCache.LookupResult.Stale -> {
                    staleBoard = lookup.entry.board
                    staleUpdatedAt = lookup.entry.fetchedAtEpochMs
                }
                SwarmBoardLruCache.LookupResult.Miss -> Unit
            }
            val existingInFlight = inFlightSwarmFetches[cleanId]
            if (!forceRefresh && existingInFlight != null && existingInFlight.isActive) {
                joinedInFlight = existingInFlight
            } else {
                val created = CompletableDeferred<SwarmBoardPayload?>()
                inFlightSwarmFetches[cleanId] = created
                ownedDeferred = created
            }
            null
        }

        if (freshHit != null) {
            _state.update { prev ->
                if (prev.swarmBoardCascadeId != null && prev.swarmBoardCascadeId != cleanId) {
                    prev
                } else {
                    prev.copy(
                        swarmBoard = freshHit.board,
                        swarmBoardCascadeId = cleanId,
                        isLoadingSwarmBoard = false,
                        swarmBoardFailure = null,
                        swarmBoardUpdatedAtEpochMs = freshHit.fetchedAtEpochMs,
                    )
                }
            }
            return freshHit.board
        }

        // SWR: keep cached board visible immediately; only show loading spinner when no board exists yet.
        val hadCachedBoard = staleBoard != null
        _state.update { prev ->
            prev.copy(
                swarmBoard = staleBoard ?: if (prev.swarmBoardCascadeId == cleanId) prev.swarmBoard else null,
                swarmBoardCascadeId = cleanId,
                isLoadingSwarmBoard = !hadCachedBoard || forceRefresh,
                // Until this one has ended: what failed stays on the screen with a ring, not without a word.
                swarmBoardFailure = prev.swarmBoardFailure.takeIf { prev.swarmBoardCascadeId == cleanId },
                swarmBoardUpdatedAtEpochMs = staleUpdatedAt ?: if (prev.swarmBoardCascadeId == cleanId) prev.swarmBoardUpdatedAtEpochMs else null,
            )
        }

        joinedInFlight?.let { inFlight ->
            return try {
                inFlight.await()
            } catch (c: CancellationException) {
                throw c
            } catch (_: Throwable) {
                staleBoard
            }
        }

        val deferred = requireNotNull(ownedDeferred)
        return try {
            val fetched = fetcher()
            val nowEpoch = currentTimeMillis()
            val isActiveBoard = isConversationRunning ||
                fetched?.status == CortexStepStatus.IN_PROGRESS ||
                fetched?.members?.any { it.status == CortexStepStatus.IN_PROGRESS } == true
            val ttlMs = when {
                fetched == null -> swarmCacheConfig.negativeTtlMs
                isActiveBoard -> swarmCacheConfig.activeTtlMs
                else -> swarmCacheConfig.settledTtlMs
            }
            swarmCacheMutex.withLock {
                swarmLruCache.put(
                    cascadeId = cleanId,
                    board = fetched,
                    ttlMs = ttlMs,
                    fetchedAtEpochMs = nowEpoch,
                    protectedCascadeIds = protectedCascadeIds,
                )
                if (inFlightSwarmFetches[cleanId] === deferred) {
                    inFlightSwarmFetches.remove(cleanId)
                }
            }
            deferred.complete(fetched)
            _state.update { prev ->
                if (prev.swarmBoardCascadeId != null && prev.swarmBoardCascadeId != cleanId) {
                    prev
                } else {
                    prev.copy(
                        swarmBoard = fetched,
                        swarmBoardCascadeId = cleanId,
                        isLoadingSwarmBoard = false,
                        swarmBoardFailure = null,
                        swarmBoardUpdatedAtEpochMs = nowEpoch,
                    )
                }
            }
            fetched
        } catch (c: CancellationException) {
            swarmCacheMutex.withLock {
                if (inFlightSwarmFetches[cleanId] === deferred) {
                    inFlightSwarmFetches.remove(cleanId)
                }
            }
            deferred.cancel(c)
            _state.update { prev ->
                if (prev.swarmBoardCascadeId == cleanId) prev.copy(isLoadingSwarmBoard = false) else prev
            }
            throw c
        } catch (e: Throwable) {
            swarmCacheMutex.withLock {
                if (inFlightSwarmFetches[cleanId] === deferred) {
                    inFlightSwarmFetches.remove(cleanId)
                }
            }
            deferred.completeExceptionally(e)
            recordSwarmBoardFailure(cleanId, SheetListFailure.from(e, channel))
            staleBoard
        }
    }

    /** @param failure `null`: the computer has no such list, so there is none to wait for */
    internal fun recordSwarmBoardFailure(cascadeId: String, failure: SheetListFailure?) {
        _state.update { prev ->
            if (prev.swarmBoardCascadeId != null && prev.swarmBoardCascadeId != cascadeId) {
                prev
            } else {
                prev.copy(
                    swarmBoardCascadeId = cascadeId,
                    isLoadingSwarmBoard = false,
                    swarmBoardFailure = failure,
                    swarmBoardUpdatedAtEpochMs =
                        if (failure == null) currentTimeMillis() else prev.swarmBoardUpdatedAtEpochMs,
                )
            }
        }
    }

    public suspend fun trimSwarmCache(
        protectedCascadeIds: Set<String> = emptySet(),
        pressureLevel: MemoryPressureLevel,
    ) {
        val targetMax = when (pressureLevel) {
            MemoryPressureLevel.NORMAL -> swarmCacheConfig.maxEntries
            MemoryPressureLevel.MODERATE -> minOf(4, swarmCacheConfig.maxEntries)
            MemoryPressureLevel.CRITICAL -> 1
        }
        swarmCacheMutex.withLock {
            swarmLruCache.trim(protectedCascadeIds = protectedCascadeIds, maxEntries = targetMax)
        }
    }

    public suspend fun clearSwarmCache() {
        val activeFetches = swarmCacheMutex.withLock {
            swarmLruCache.clear()
            val copy = inFlightSwarmFetches.values.toList()
            inFlightSwarmFetches.clear()
            copy
        }
        for (job in activeFetches) {
            job.cancel()
        }
        _state.update { prev ->
            prev.copy(
                swarmBoard = null,
                swarmBoardCascadeId = null,
                isLoadingSwarmBoard = false,
                swarmBoardFailure = null,
                swarmBoardUpdatedAtEpochMs = null,
                swarmMemberFilter = null,
            )
        }
    }

    private fun recordCapabilityError(message: String) {
        _state.update { it.copy(lastCapabilityError = message) }
        onCapabilityError(message)
    }
}
