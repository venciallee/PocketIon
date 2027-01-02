package dev.antigravity.shared.domain

import dev.antigravity.shared.model.AgentPermissionPreset
import dev.antigravity.shared.model.CascadeExecutionMode
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.ComposerAttachmentChip
import dev.antigravity.shared.model.ComposerDraftPart
import dev.antigravity.shared.model.MessageDeliveryStrategy
import dev.antigravity.shared.model.ProjectWorkspace
import dev.antigravity.shared.model.QueuedMessageItem
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.model.ThinkingEffortLevel
import dev.antigravity.shared.protocol.SkillInventory
import dev.antigravity.shared.protocol.currentTimeMillis
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
public enum class OutboxPayloadKind {
    USER_MESSAGE,
    INTERACTION_APPROVAL,
    PLAN_COMMENTS,
    DIFF_COMMENTS,
    AUTOMATION_TRIGGER,
}

@Serializable
public data class DurableOutboxEntry(
    public val id: String,
    public val cascadeId: String,
    public val kind: OutboxPayloadKind,
    public val messageText: String? = null,
    public val stepIndex: Int? = null,
    public val createdAtEpochMs: Long = currentTimeMillis(),
    public val workspaceUri: String = "",
    public val attachments: List<ComposerAttachmentChip> = emptyList(),
    public val isCloud: Boolean = false,
    public val cloudProjectId: String? = null,
    public val localProjectId: String? = null,
    public val permissionPreset: AgentPermissionPreset? = null,
    public val instanceUuidOverride: String? = null,
    public val isOptimisticDraft: Boolean = false,
    public val agentPersona: String = "Default",
    public val deliveryStrategy: MessageDeliveryStrategy = MessageDeliveryStrategy.UNSPECIFIED,
    public val retryCount: Int = 0,
    public val nextRetryAtEpochMs: Long = 0L,
    public val lastErrorMessage: String? = null,
    public val modelId: String? = null,
    public val effort: ThinkingEffortLevel? = null,
    public val mode: CascadeExecutionMode? = null,
    public val isModelAlias: Boolean = false,
    public val knownStepCount: Int = 0,
    public val clientMessageId: String? = null,
    public val baselineMaxStepIndex: Int? = null,
    public val wasDispatchedOnline: Boolean = false,
    public val draftParts: List<ComposerDraftPart> = emptyList(),
)

/**
 * Per-host cached projection shard so refreshing online Macs never overwrites
 * or discards offline Macs' cached conversation lists or projects.
 */
@Serializable
public data class HostProjectionShard(
    public val hostKey: String,
    public val instanceId: String? = null,
    public val hostname: String,
    public val isCloud: Boolean = false,
    public val summaries: List<CascadeSummary> = emptyList(),
    public val projects: List<ProjectWorkspace> = emptyList(),
    public val updatedAtEpochMs: Long = currentTimeMillis(),
)

public object HostProjectionKey {
    public fun compute(
        isCloud: Boolean,
        instanceId: String?,
        hostname: String?,
        fallbackHostId: String,
        fallbackHostName: String,
    ): String {
        if (isCloud) return "cloud"
        val cleanId = instanceId?.trim().orEmpty()
        if (cleanId.isNotEmpty() && cleanId != "unpaired") return "host:$cleanId"
        val cleanHost = hostname?.trim().orEmpty()
        if (cleanHost.isNotEmpty()) return "host:$cleanHost"
        val fbId = fallbackHostId.trim()
        if (fbId.isNotEmpty() && fbId != "unpaired") return "host:$fbId"
        val fbHost = fallbackHostName.trim()
        if (fbHost.isNotEmpty()) return "host:$fbHost"
        return "host:default"
    }
}

/**
 * Platform-neutral local display projection & Durable Outbox storage contract.
 * - iOS: backed by `LocalProjectionStore` (atomic JSON files in Caches directory)
 * - Android: backed by Room / SQLDelight / DataStore
 * - Tests: [InMemoryProjectionStorage]
 */
public interface ProjectionStoragePort {
    public suspend fun loadAllHostShards(): List<HostProjectionShard>
    public suspend fun saveHostShards(shards: List<HostProjectionShard>)
    public suspend fun removeHostShard(hostKey: String) {}
    public suspend fun loadKnownHosts(): List<RemoteHostInstance>
    public suspend fun saveKnownHosts(hosts: List<RemoteHostInstance>)
    public suspend fun loadSteps(cascadeId: String): List<CascadeStep>
    public suspend fun saveSteps(cascadeId: String, steps: List<CascadeStep>)
    public fun peekCachedSteps(cascadeId: String): List<CascadeStep>? = null
    public suspend fun removeSteps(cascadeId: String) {}
    public suspend fun loadPendingOutbox(): List<DurableOutboxEntry>
    public suspend fun enqueueOutbox(entry: DurableOutboxEntry)

    /** Puts a retried message ahead of the messages that waited for it. */
    public suspend fun enqueueOutboxFirst(entry: DurableOutboxEntry)
    public suspend fun updateOutbox(entry: DurableOutboxEntry) {
        removeOutbox(entry.id)
        enqueueOutbox(entry)
    }
    public suspend fun removeOutbox(entryId: String)
    public suspend fun loadFailedSends(): List<FailedSendRequest> = emptyList()
    public suspend fun saveFailedSend(request: FailedSendRequest) {}
    public suspend fun removeFailedSend(cascadeId: String) {}

    /** The short skill lists behind `/` and the plugins page, so that they are there at the next app start. */
    public suspend fun loadSkillInventories(): List<SkillInventory> = emptyList()
    public suspend fun saveSkillInventories(inventories: List<SkillInventory>) {}

    /** Persisted queued follow-up messages so local/offline queues and warm caches survive app restart. */
    public suspend fun loadQueuedMessages(): List<QueuedMessageItem> = emptyList()
    public suspend fun saveQueuedMessages(items: List<QueuedMessageItem>) {}
    public suspend fun clearAll()

    /** Snapshot of local in-memory and persisted step-cache usage for Developer Options. */
    public suspend fun cacheStatsSnapshot(): ProjectionCacheStats = ProjectionCacheStats()

    /**
     * Clears only rebuildable local caches (conversation steps, summary shards, skill inventories)
     * while preserving paired hosts, pending outbox, failed sends, and queued messages.
     * Returns approximate reclaimed disk bytes.
     */
    public suspend fun clearLocalCachesOnly(): Long = 0L

    /**
     * Optional memory-pressure trim hook for platform projection stores; default is no-op.
     * Protected cascade IDs (active, waiting, running, unread, outbox) are never evicted first.
     */
    public fun trimInMemorySteps(protectedCascadeIds: Set<String> = emptySet(), maxEntries: Int = 24) {}

    /**
     * Optional provider supplying high-value cascade IDs that disk/memory pruning should protect
     * (Running, Waiting, Unread, Pending Outbox).
     */
    public fun setProtectedCascadeIdsProvider(provider: (() -> Set<String>)?) {}
}

/** Local step/projection cache size summary shown in Developer Options. */
public data class ProjectionCacheStats(
    public val inMemoryStepSessions: Int = 0,
    public val persistedStepSessions: Int = 0,
    public val persistedStepBytes: Long = 0L,
)

/**
 * Thread-safe in-memory [ProjectionStoragePort] usable across JVM, Android, and iOS.
 */
public class InMemoryProjectionStorage : ProjectionStoragePort {
    private val mutex = Mutex()
    private val shards = linkedMapOf<String, HostProjectionShard>()
    private var hosts: List<RemoteHostInstance> = emptyList()
    private val stepsByCascade = linkedMapOf<String, List<CascadeStep>>()
    @kotlin.concurrent.Volatile
    private var stepsReadSnapshot: Map<String, List<CascadeStep>> = emptyMap()
    private val outbox = mutableListOf<DurableOutboxEntry>()
    private val failedSendsByCascade = linkedMapOf<String, FailedSendRequest>()
    private var skillInventories: List<SkillInventory> = emptyList()
    private var queuedMessages: List<QueuedMessageItem> = emptyList()

    override suspend fun loadSkillInventories(): List<SkillInventory> = mutex.withLock { skillInventories }

    override suspend fun saveSkillInventories(inventories: List<SkillInventory>) {
        mutex.withLock { skillInventories = inventories }
    }

    override suspend fun loadQueuedMessages(): List<QueuedMessageItem> = mutex.withLock { queuedMessages }

    override suspend fun saveQueuedMessages(items: List<QueuedMessageItem>) {
        mutex.withLock { queuedMessages = items }
    }

    override suspend fun loadAllHostShards(): List<HostProjectionShard> = mutex.withLock {
        shards.values.sortedWith(compareByDescending<HostProjectionShard> { it.updatedAtEpochMs }.thenBy { it.hostKey })
    }

    override suspend fun saveHostShards(shards: List<HostProjectionShard>) {
        mutex.withLock {
            for (shard in shards) {
                this.shards[shard.hostKey] = shard
            }
        }
    }

    override suspend fun removeHostShard(hostKey: String) {
        val cleanKey = hostKey.trim()
        if (cleanKey.isEmpty()) return
        mutex.withLock {
            this.shards.remove(cleanKey)
        }
    }

    override suspend fun loadKnownHosts(): List<RemoteHostInstance> = mutex.withLock { hosts }

    override suspend fun saveKnownHosts(hosts: List<RemoteHostInstance>) {
        mutex.withLock { this.hosts = hosts }
    }

    override suspend fun loadSteps(cascadeId: String): List<CascadeStep> = mutex.withLock {
        stepsByCascade[cascadeId].orEmpty()
    }

    override fun peekCachedSteps(cascadeId: String): List<CascadeStep>? =
        stepsReadSnapshot[cascadeId]?.takeIf { it.isNotEmpty() }

    override suspend fun saveSteps(cascadeId: String, steps: List<CascadeStep>) {
        mutex.withLock {
            stepsByCascade[cascadeId] = steps
            stepsReadSnapshot = stepsByCascade.toMap()
        }
    }

    override suspend fun removeSteps(cascadeId: String) {
        mutex.withLock {
            if (stepsByCascade.remove(cascadeId) != null) {
                stepsReadSnapshot = stepsByCascade.toMap()
            }
        }
    }

    override suspend fun loadPendingOutbox(): List<DurableOutboxEntry> = mutex.withLock {
        outbox.toList()
    }

    override suspend fun enqueueOutbox(entry: DurableOutboxEntry) {
        mutex.withLock {
            if (outbox.none { it.id == entry.id }) {
                outbox.add(entry)
            }
        }
    }

    override suspend fun enqueueOutboxFirst(entry: DurableOutboxEntry) {
        mutex.withLock {
            outbox.removeAll { it.id == entry.id }
            outbox.add(0, entry)
        }
    }

    override suspend fun updateOutbox(entry: DurableOutboxEntry) {
        mutex.withLock {
            val idx = outbox.indexOfFirst { it.id == entry.id }
            if (idx >= 0) {
                outbox[idx] = entry
            } else {
                outbox.add(entry)
            }
        }
    }

    override suspend fun removeOutbox(entryId: String) {
        mutex.withLock {
            outbox.removeAll { it.id == entryId }
        }
    }

    override suspend fun loadFailedSends(): List<FailedSendRequest> = mutex.withLock {
        failedSendsByCascade.values.toList()
    }

    override suspend fun saveFailedSend(request: FailedSendRequest) {
        mutex.withLock {
            failedSendsByCascade[request.cascadeId] = request
        }
    }

    override suspend fun removeFailedSend(cascadeId: String) {
        mutex.withLock {
            failedSendsByCascade.remove(cascadeId)
        }
    }

    override suspend fun clearAll() {
        mutex.withLock {
            shards.clear()
            hosts = emptyList()
            stepsByCascade.clear()
            stepsReadSnapshot = emptyMap()
            outbox.clear()
            failedSendsByCascade.clear()
            skillInventories = emptyList()
            queuedMessages = emptyList()
        }
    }

    override suspend fun cacheStatsSnapshot(): ProjectionCacheStats = mutex.withLock {
        ProjectionCacheStats(
            inMemoryStepSessions = stepsByCascade.size,
            persistedStepSessions = 0,
            persistedStepBytes = 0L,
        )
    }

    override suspend fun clearLocalCachesOnly(): Long = mutex.withLock {
        shards.clear()
        stepsByCascade.clear()
        stepsReadSnapshot = emptyMap()
        skillInventories = emptyList()
        0L
    }
}

/**
 * Minimal synchronous UTF-8 blob persistence bridge so Swift/iOS can back KMP's
 * [ProjectionStoragePort] (`pending_outbox.json`, `failed_sends.json`, and local steps)
 * with atomic disk files without ObjC `suspend` completion-handler boilerplate.
 */
public interface SyncFileBlobStore {
    public fun readTextSync(name: String): String?
    public fun writeTextSync(name: String, content: String)
    public fun deleteSync(name: String)
    public fun clearAllSync()
}

/**
 * Disk-backed [ProjectionStoragePort] delegating durable outbox, failed-send records,
 * and step snapshots to a platform [SyncFileBlobStore] while keeping fast in-memory caching.
 */
public class FileBackedProjectionStorage(
    private val blobStore: SyncFileBlobStore,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val maxInMemoryStepCascades: Int = DEFAULT_MAX_IN_MEMORY_STEP_CASCADES,
    private val maxPersistedStepFiles: Int = DEFAULT_MAX_PERSISTED_STEP_FILES,
    private val maxPersistedStepsBytes: Long = DEFAULT_MAX_PERSISTED_STEPS_BYTES,
    private val maxStepCacheAgeMs: Long = DEFAULT_MAX_STEP_CACHE_AGE_MS,
) : ProjectionStoragePort {
    private val mutex = Mutex()
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        isLenient = true
    }
    private val shards = linkedMapOf<String, HostProjectionShard>()
    private var hosts: List<RemoteHostInstance> = emptyList()
    private val stepsByCascade = linkedMapOf<String, List<CascadeStep>>()
    private val persistedStepMetaByCascade = linkedMapOf<String, PersistedStepFileMeta>()
    private var stepIndexLoaded: Boolean = false
    @kotlin.concurrent.Volatile
    private var protectedCascadeIdsProvider: (() -> Set<String>)? = null
    private var outboxLoaded: Boolean = false
    private val outbox = mutableListOf<DurableOutboxEntry>()
    private var failedLoaded: Boolean = false
    private val failedSendsByCascade = linkedMapOf<String, FailedSendRequest>()
    private var queuedMessagesLoaded: Boolean = false
    private var queuedMessagesCache: List<QueuedMessageItem> = emptyList()

    @Serializable
    private data class PersistedStepFileMeta(
        val byteSize: Long = 0L,
        val lastAccessEpochMs: Long = 0L,
    )

    override fun setProtectedCascadeIdsProvider(provider: (() -> Set<String>)?) {
        protectedCascadeIdsProvider = provider
    }

    override fun trimInMemorySteps(protectedCascadeIds: Set<String>, maxEntries: Int) {
        val cap = maxEntries.coerceAtLeast(1)
        if (stepsByCascade.size <= cap) return
        val protected = protectedCascadeIds + (protectedCascadeIdsProvider?.invoke().orEmpty())
        val victims = stepsByCascade.keys.filter { it !in protected }
        var toDrop = stepsByCascade.size - cap
        for (cid in victims) {
            if (toDrop <= 0) break
            stepsByCascade.remove(cid)
            toDrop -= 1
        }
    }

    private fun ensureStepIndexLoadedLocked() {
        if (stepIndexLoaded) return
        stepIndexLoaded = true
        val raw = runCatching { blobStore.readTextSync(FILE_STEP_CACHE_INDEX) }.getOrNull() ?: return
        val decoded = runCatching {
            json.decodeFromString<Map<String, PersistedStepFileMeta>>(raw)
        }.getOrNull().orEmpty()
        persistedStepMetaByCascade.clear()
        persistedStepMetaByCascade.putAll(decoded)
    }

    private fun persistStepIndexLocked() {
        if (persistedStepMetaByCascade.isEmpty()) {
            runCatching { blobStore.deleteSync(FILE_STEP_CACHE_INDEX) }
        } else {
            runCatching {
                blobStore.writeTextSync(FILE_STEP_CACHE_INDEX, json.encodeToString(persistedStepMetaByCascade.toMap()))
            }
        }
    }

    private fun pruneInMemoryStepsLocked(protectingCascadeId: String) {
        if (stepsByCascade.size <= maxInMemoryStepCascades) return
        val protected = (protectedCascadeIdsProvider?.invoke().orEmpty()) + protectingCascadeId
        val victims = stepsByCascade.keys.filter { it !in protected }
        var toDrop = stepsByCascade.size - maxInMemoryStepCascades
        for (cid in victims) {
            if (toDrop <= 0) break
            stepsByCascade.remove(cid)
            toDrop -= 1
        }
    }

    private fun prunePersistedStepsLocked(protectingCascadeId: String, nowMs: Long) {
        ensureStepIndexLoadedLocked()
        val protected = (protectedCascadeIdsProvider?.invoke().orEmpty()) + protectingCascadeId
        var changed = false
        if (maxStepCacheAgeMs > 0L) {
            val expiredIds = persistedStepMetaByCascade.entries
                .filter { (cid, meta) ->
                    cid != protectingCascadeId &&
                        meta.lastAccessEpochMs > 0L &&
                        (nowMs - meta.lastAccessEpochMs) > maxStepCacheAgeMs
                }
                .map { it.key }
            for (cid in expiredIds) {
                runCatching { blobStore.deleteSync(sanitizedStepsFileName(cid)) }
                persistedStepMetaByCascade.remove(cid)
                stepsByCascade.remove(cid)
                changed = true
            }
        }
        var totalBytes = persistedStepMetaByCascade.values.sumOf { it.byteSize.coerceAtLeast(0L) }
        var remainingCount = persistedStepMetaByCascade.size
        if (remainingCount > maxPersistedStepFiles || totalBytes > maxPersistedStepsBytes) {
            // Snapshot (key, meta) pairs before removing from the map: Kotlin/Native HashMap entries
            // are live views and throw ConcurrentModificationException once the map is modified.
            val sorted = persistedStepMetaByCascade.entries
                .map { it.key to it.value }
                .sortedWith(
                    compareBy<Pair<String, PersistedStepFileMeta>> { it.first in protected }
                        .thenBy { it.second.lastAccessEpochMs }
                        .thenBy { it.first },
                )
            for ((cid, meta) in sorted) {
                if (remainingCount <= maxPersistedStepFiles && totalBytes <= maxPersistedStepsBytes) break
                if (cid == protectingCascadeId) continue
                if (cid in protected && totalBytes <= maxPersistedStepsBytes) continue
                runCatching { blobStore.deleteSync(sanitizedStepsFileName(cid)) }
                persistedStepMetaByCascade.remove(cid)
                remainingCount -= 1
                totalBytes = (totalBytes - meta.byteSize).coerceAtLeast(0L)
                changed = true
            }
        }
        if (changed) {
            persistStepIndexLocked()
        }
    }

    private fun sanitizedStepsFileName(cascadeId: String): String {
        val safe = cascadeId.replace(Regex("[^A-Za-z0-9._-]"), "_")
        return "steps_$safe.json"
    }

    private fun keepDamagedCopy(fileName: String, raw: String) {
        runCatching { blobStore.writeTextSync(StoredOutbox.damagedCopyName(fileName), raw) }
    }

    private fun ensureOutboxLoadedLocked() {
        if (outboxLoaded) return
        outboxLoaded = true
        val raw = runCatching { blobStore.readTextSync(FILE_PENDING_OUTBOX) }.getOrNull() ?: return
        val decoded = StoredOutbox.readMessages(raw) { keepDamagedCopy(FILE_PENDING_OUTBOX, it) }
        outbox.clear()
        outbox.addAll(decoded)
    }

    private fun persistOutboxLocked() {
        if (outbox.isEmpty()) {
            runCatching { blobStore.deleteSync(FILE_PENDING_OUTBOX) }
        } else {
            runCatching { blobStore.writeTextSync(FILE_PENDING_OUTBOX, json.encodeToString(outbox.toList())) }
        }
    }

    private fun ensureFailedLoadedLocked() {
        if (failedLoaded) return
        failedLoaded = true
        val raw = runCatching { blobStore.readTextSync(FILE_FAILED_SENDS) }.getOrNull() ?: return
        val decoded = StoredOutbox.readFailedSends(raw) { keepDamagedCopy(FILE_FAILED_SENDS, it) }
        failedSendsByCascade.clear()
        for (req in decoded) {
            if (req.cascadeId.isNotBlank()) {
                failedSendsByCascade[req.cascadeId] = req
            }
        }
    }

    private fun persistFailedLocked() {
        if (failedSendsByCascade.isEmpty()) {
            runCatching { blobStore.deleteSync(FILE_FAILED_SENDS) }
        } else {
            runCatching {
                blobStore.writeTextSync(
                    FILE_FAILED_SENDS,
                    json.encodeToString(failedSendsByCascade.values.toList()),
                )
            }
        }
    }

    override suspend fun loadAllHostShards(): List<HostProjectionShard> = mutex.withLock {
        shards.values.sortedWith(compareByDescending<HostProjectionShard> { it.updatedAtEpochMs }.thenBy { it.hostKey })
    }

    override suspend fun saveHostShards(shards: List<HostProjectionShard>) {
        mutex.withLock {
            for (shard in shards) {
                this.shards[shard.hostKey] = shard
            }
        }
    }

    override suspend fun removeHostShard(hostKey: String) {
        val cleanKey = hostKey.trim()
        if (cleanKey.isEmpty()) return
        mutex.withLock {
            this.shards.remove(cleanKey)
        }
    }

    override suspend fun loadKnownHosts(): List<RemoteHostInstance> = mutex.withLock { hosts }

    override suspend fun saveKnownHosts(hosts: List<RemoteHostInstance>) {
        mutex.withLock { this.hosts = hosts }
    }

    override fun peekCachedSteps(cascadeId: String): List<CascadeStep>? {
        if (cascadeId.isBlank()) return null
        return stepsByCascade[cascadeId]?.takeIf { it.isNotEmpty() }
    }

    override suspend fun loadSteps(cascadeId: String): List<CascadeStep> = withContext(ioDispatcher) {
        mutex.withLock {
            stepsByCascade[cascadeId]?.let { return@withLock it }
            if (cascadeId.isBlank()) return@withLock emptyList()
            val raw = runCatching { blobStore.readTextSync(sanitizedStepsFileName(cascadeId)) }.getOrNull()
                ?: return@withLock emptyList()
            val decoded = runCatching { json.decodeFromString<List<CascadeStep>>(raw) }.getOrNull().orEmpty()
            if (decoded.isNotEmpty()) {
                stepsByCascade[cascadeId] = decoded
            }
            decoded
        }
    }

    override suspend fun saveSteps(cascadeId: String, steps: List<CascadeStep>) {
        if (cascadeId.isBlank()) return
        withContext(ioDispatcher) {
            mutex.withLock {
                val nowMs = dev.antigravity.shared.protocol.currentTimeMillis()
                ensureStepIndexLoadedLocked()
                stepsByCascade.remove(cascadeId)
                if (steps.isEmpty()) {
                    runCatching { blobStore.deleteSync(sanitizedStepsFileName(cascadeId)) }
                    persistedStepMetaByCascade.remove(cascadeId)
                    persistStepIndexLocked()
                } else {
                    stepsByCascade[cascadeId] = steps
                    val encoded = json.encodeToString(steps)
                    val byteLen = encoded.encodeToByteArray().size.toLong()
                    runCatching { blobStore.writeTextSync(sanitizedStepsFileName(cascadeId), encoded) }
                    persistedStepMetaByCascade[cascadeId] = PersistedStepFileMeta(
                        byteSize = byteLen,
                        lastAccessEpochMs = nowMs,
                    )
                    persistStepIndexLocked()
                    pruneInMemoryStepsLocked(protectingCascadeId = cascadeId)
                    prunePersistedStepsLocked(protectingCascadeId = cascadeId, nowMs = nowMs)
                }
            }
        }
    }

    override suspend fun removeSteps(cascadeId: String) {
        if (cascadeId.isBlank()) return
        withContext(ioDispatcher) {
            mutex.withLock {
                ensureStepIndexLoadedLocked()
                stepsByCascade.remove(cascadeId)
                persistedStepMetaByCascade.remove(cascadeId)
                runCatching { blobStore.deleteSync(sanitizedStepsFileName(cascadeId)) }
                persistStepIndexLocked()
            }
        }
    }

    override suspend fun loadPendingOutbox(): List<DurableOutboxEntry> = withContext(ioDispatcher) {
        mutex.withLock {
            ensureOutboxLoadedLocked()
            outbox.toList()
        }
    }

    override suspend fun enqueueOutbox(entry: DurableOutboxEntry) {
        withContext(ioDispatcher) {
            mutex.withLock {
                ensureOutboxLoadedLocked()
                if (outbox.none { it.id == entry.id }) {
                    outbox.add(entry)
                    persistOutboxLocked()
                }
            }
        }
    }

    override suspend fun enqueueOutboxFirst(entry: DurableOutboxEntry) {
        withContext(ioDispatcher) {
            mutex.withLock {
                ensureOutboxLoadedLocked()
                outbox.removeAll { it.id == entry.id }
                outbox.add(0, entry)
                persistOutboxLocked()
            }
        }
    }

    override suspend fun updateOutbox(entry: DurableOutboxEntry) {
        withContext(ioDispatcher) {
            mutex.withLock {
                ensureOutboxLoadedLocked()
                val idx = outbox.indexOfFirst { it.id == entry.id }
                if (idx >= 0) {
                    outbox[idx] = entry
                } else {
                    outbox.add(entry)
                }
                persistOutboxLocked()
            }
        }
    }

    override suspend fun removeOutbox(entryId: String) {
        withContext(ioDispatcher) {
            mutex.withLock {
                ensureOutboxLoadedLocked()
                if (outbox.removeAll { it.id == entryId }) {
                    persistOutboxLocked()
                }
            }
        }
    }

    override suspend fun loadFailedSends(): List<FailedSendRequest> = withContext(ioDispatcher) {
        mutex.withLock {
            ensureFailedLoadedLocked()
            failedSendsByCascade.values.toList()
        }
    }

    override suspend fun saveFailedSend(request: FailedSendRequest) {
        if (request.cascadeId.isBlank()) return
        withContext(ioDispatcher) {
            mutex.withLock {
                ensureFailedLoadedLocked()
                failedSendsByCascade[request.cascadeId] = request
                persistFailedLocked()
            }
        }
    }

    override suspend fun removeFailedSend(cascadeId: String) {
        if (cascadeId.isBlank()) return
        withContext(ioDispatcher) {
            mutex.withLock {
                ensureFailedLoadedLocked()
                if (failedSendsByCascade.remove(cascadeId) != null) {
                    persistFailedLocked()
                }
            }
        }
    }

    override suspend fun loadSkillInventories(): List<SkillInventory> = withContext(ioDispatcher) {
        StoredSkillLists.read(blobStore.readTextSync(FILE_SKILL_LISTS))
    }

    override suspend fun saveSkillInventories(inventories: List<SkillInventory>) {
        withContext(ioDispatcher) {
            if (inventories.isEmpty()) {
                blobStore.deleteSync(FILE_SKILL_LISTS)
            } else {
                blobStore.writeTextSync(FILE_SKILL_LISTS, StoredSkillLists.write(inventories))
            }
        }
    }

    override suspend fun loadQueuedMessages(): List<QueuedMessageItem> = withContext(ioDispatcher) {
        mutex.withLock {
            if (!queuedMessagesLoaded) {
                queuedMessagesLoaded = true
                val raw = runCatching { blobStore.readTextSync(FILE_QUEUED_MESSAGES) }.getOrNull()
                queuedMessagesCache = if (!raw.isNullOrBlank()) {
                    runCatching { json.decodeFromString<List<QueuedMessageItem>>(raw) }.getOrDefault(emptyList())
                } else {
                    emptyList()
                }
            }
            queuedMessagesCache
        }
    }

    override suspend fun saveQueuedMessages(items: List<QueuedMessageItem>) {
        withContext(ioDispatcher) {
            mutex.withLock {
                queuedMessagesLoaded = true
                queuedMessagesCache = items
                runCatching {
                    if (items.isEmpty()) {
                        blobStore.deleteSync(FILE_QUEUED_MESSAGES)
                    } else {
                        blobStore.writeTextSync(FILE_QUEUED_MESSAGES, json.encodeToString(items))
                    }
                }
            }
        }
    }

    override suspend fun clearAll() {
        withContext(ioDispatcher) {
            mutex.withLock {
                shards.clear()
                hosts = emptyList()
                stepsByCascade.clear()
                persistedStepMetaByCascade.clear()
                stepIndexLoaded = true
                outbox.clear()
                outboxLoaded = true
                failedSendsByCascade.clear()
                failedLoaded = true
                queuedMessagesCache = emptyList()
                queuedMessagesLoaded = true
                runCatching { blobStore.clearAllSync() }
            }
        }
    }

    override suspend fun cacheStatsSnapshot(): ProjectionCacheStats = withContext(ioDispatcher) {
        mutex.withLock {
            ensureStepIndexLoadedLocked()
            val persistedBytes = persistedStepMetaByCascade.values.sumOf { it.byteSize.coerceAtLeast(0L) }
            ProjectionCacheStats(
                inMemoryStepSessions = stepsByCascade.size,
                persistedStepSessions = persistedStepMetaByCascade.size,
                persistedStepBytes = persistedBytes,
            )
        }
    }

    override suspend fun clearLocalCachesOnly(): Long = withContext(ioDispatcher) {
        mutex.withLock {
            ensureStepIndexLoadedLocked()
            val reclaimedBytes = persistedStepMetaByCascade.values.sumOf { it.byteSize.coerceAtLeast(0L) }
            val cascadeIds = persistedStepMetaByCascade.keys.toList()
            for (cid in cascadeIds) {
                runCatching { blobStore.deleteSync(sanitizedStepsFileName(cid)) }
            }
            persistedStepMetaByCascade.clear()
            stepsByCascade.clear()
            shards.clear()
            runCatching { blobStore.deleteSync(FILE_STEP_CACHE_INDEX) }
            runCatching { blobStore.deleteSync(FILE_SKILL_LISTS) }
            reclaimedBytes
        }
    }

    public companion object {
        private const val FILE_PENDING_OUTBOX = "kmp_pending_outbox.json"
        private const val FILE_FAILED_SENDS = "kmp_failed_sends.json"
        private const val FILE_SKILL_LISTS = "kmp_skill_lists.json"
        private const val FILE_QUEUED_MESSAGES = "kmp_queued_messages.json"
        private const val FILE_STEP_CACHE_INDEX = "kmp_step_index.json"
        public const val DEFAULT_MAX_IN_MEMORY_STEP_CASCADES: Int = 48
        public const val DEFAULT_MAX_PERSISTED_STEP_FILES: Int = 80
        public const val DEFAULT_MAX_PERSISTED_STEPS_BYTES: Long = 40L * 1024L * 1024L
        public const val DEFAULT_MAX_STEP_CACHE_AGE_MS: Long = 7L * 24L * 60L * 60L * 1000L
    }
}
