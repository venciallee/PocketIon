package dev.antigravity.shared.domain

import dev.antigravity.shared.model.ComposerAttachmentChip
import dev.antigravity.shared.model.ConversationOverviewSnapshot
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.GitHubPullRequestInfo
import dev.antigravity.shared.model.QueuedMessageEditOutcome
import dev.antigravity.shared.model.QueuedMessageItem
import dev.antigravity.shared.model.QueuedMessageSlot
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlin.random.Random

public data class OrchestrationState(
    public val overview: ConversationOverviewSnapshot = ConversationOverviewSnapshot(),
    public val resolvedPullRequests: Map<String, GitHubPullRequestInfo> = emptyMap(),
    public val sideQuestionThread: SideQuestionThread = SideQuestionThread(),
    public val swarmBoard: SwarmBoardPayload? = null,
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
) {
    private val _state = MutableStateFlow(OrchestrationState())
    public val state: StateFlow<OrchestrationState> = _state.asStateFlow()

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
            onUnsupported = ::recordCapabilityError,
            rollback = { _state.update { it.copy(sideQuestionThread = previousThread) } },
        ) { rpc ->
            rpc.sendSideQuestion(cascadeId = parentCascadeId, question = trimmed)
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
    ): QueuedMessageItem? {
        val trimmed = text.trim()
        if (trimmed.isEmpty() && attachments.isEmpty()) return null
        val item = QueuedMessageItem(
            id = "queued-${currentTimeMillis()}-${Random.nextInt(100, 999)}",
            text = trimmed,
            attachments = attachments,
            createdAtEpochMs = currentTimeMillis(),
            cascadeId = cascadeId,
        )
        _state.update { prev ->
            prev.copy(queuedMessages = prev.queuedMessages + item)
        }
        return item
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

    public fun updateQueuedMessage(id: String, newText: String) {
        _state.update { prev ->
            prev.copy(
                queuedMessages = prev.queuedMessages.map { item ->
                    if (item.id == id) item.copy(text = newText) else item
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

    private fun recordCapabilityError(message: String) {
        _state.update { it.copy(lastCapabilityError = message) }
        onCapabilityError(message)
    }
}
