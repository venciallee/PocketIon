package dev.antigravity.shared.domain

import dev.antigravity.shared.model.AgentPermissionPreset
import dev.antigravity.shared.model.AgentsHostFilterScope
import dev.antigravity.shared.model.AgentsQuickFilter
import dev.antigravity.shared.model.AntigravityCloudDetector
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.CascadeSummaryTitleResolver
import dev.antigravity.shared.model.ConfirmedReadGuard
import dev.antigravity.shared.model.ConversationSearchMatcher
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.PendingMarkReadRecord
import dev.antigravity.shared.model.ProjectRuntimeTarget
import dev.antigravity.shared.model.ProjectWorkspace
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.model.RepoBranchesSnapshot
import dev.antigravity.shared.model.WaitingInteractionPreviewFormatter
import dev.antigravity.shared.model.WorkspaceInfo
import dev.antigravity.shared.platform.InMemoryPreferencesStore
import dev.antigravity.shared.platform.KeyValuePreferencesStore
import dev.antigravity.shared.protocol.AntigravityKmpRpcClient
import dev.antigravity.shared.protocol.AntigravityRpcError
import dev.antigravity.shared.protocol.BackendHandshakeResult
import dev.antigravity.shared.protocol.ConnectionPowerPolicy
import dev.antigravity.shared.protocol.DiagnosticChannel
import dev.antigravity.shared.protocol.DiagnosticEventRecord
import dev.antigravity.shared.protocol.DiagnosticFailureCategory
import dev.antigravity.shared.protocol.DiagnosticOperationKind
import dev.antigravity.shared.protocol.DiagnosticPhaseTimings
import dev.antigravity.shared.protocol.FederatedWorkspaceSyncResult
import dev.antigravity.shared.protocol.HostSyncHealthTracker
import dev.antigravity.shared.protocol.JsonStepAndSummaryDecoder
import dev.antigravity.shared.protocol.NetworkOperationContext
import dev.antigravity.shared.protocol.OperationBudgetPolicy
import dev.antigravity.shared.protocol.OperationDiagnosticTrace
import dev.antigravity.shared.protocol.ProtocolCompatibilityEngine
import dev.antigravity.shared.protocol.SchedulerTaskIntent
import dev.antigravity.shared.protocol.WorkspaceProbeSource
import dev.antigravity.shared.protocol.currentTimeMillis
import dev.antigravity.shared.protocol.TransportConnectionDeadException
import dev.antigravity.shared.protocol.withNetworkOperationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.Throws

public data class SummaryStatusTransition(
    public val previous: CascadeSummary?,
    public val updated: CascadeSummary,
)

public data class ConversationSyncState(
    public val workspaces: List<WorkspaceInfo> = emptyList(),
    public val projects: List<ProjectWorkspace> = emptyList(),
    public val summaries: List<CascadeSummary> = emptyList(),
    public val isRefreshing: Boolean = false,
    public val isStreamHealthy: Boolean = false,
    public val isUsingShortPollingFallback: Boolean = false,
    public val lastSyncedAtEpochMs: Long = 0L,
    public val errorText: String? = null,
    public val hydratingCascadeIds: Set<String> = emptySet(),
    public val settledEmptyTitleCascadeIds: Set<String> = emptySet(),
    public val cachedStepCascadeIds: Set<String> = emptySet(),
    public val hasIncompleteSummarySync: Boolean = false,
    public val refreshingScopeKeys: Set<String> = emptySet(),
    public val hydratingMetadataHostKeys: Set<String> = emptySet(),
    /** When a host's conversation list last arrived. Its project list alone does not count. */
    public val confirmedSyncedAtByHostKey: Map<String, Long> = emptyMap(),
    /**
     * Local hosts whose last refresh did not bring their conversation list, with the time it started.
     * What is shown for them is old or missing, and the UI has to say so.
     */
    public val failedListStartedAtByHostKey: Map<String, Long> = emptyMap(),
    public val summaryRevisionByHostKey: Map<String, Long> = emptyMap(),
    public val workspaceRevisionByHostKey: Map<String, Long> = emptyMap(),
)

/**
 * Shared KMP conversation & workspace synchronization store (`StateFlow<ConversationSyncState>`).
 *
 * Implements per-host sharded offline caching (`HostProjectionShard`) so refreshing an online
 * host never overwrites or discards cached conversations belonging to an offline peer host,
 * plus live 5-byte Connect-RPC `JetboxSubscribeToSummaries` stream updates.
 */
public class ConversationSyncStore(
    private val scope: CoroutineScope,
    private val projectionStorage: ProjectionStoragePort,
    private val onSummaryTransitions: ((transitions: List<SummaryStatusTransition>, isInitialSync: Boolean) -> Unit)? = null,
    private val preferencesStore: KeyValuePreferencesStore = InMemoryPreferencesStore(),
) {
    private data class RefreshConcurrencyTracker(
        val activeCount: Int = 0,
        val latestGeneration: Long = 0L,
    )

    private val _state = MutableStateFlow(ConversationSyncState())
    public val state: StateFlow<ConversationSyncState> = _state.asStateFlow()

    /** See [SentConversationRuntime]. */
    private val sentConversationRuntimes = MutableStateFlow<Map<String, SentConversationRuntime>>(emptyMap())

    private data class PendingPinOverride(
        val isPinned: Boolean,
        val expiresAtEpochMs: Long,
    )

    private data class PendingArchiveOverride(
        val isArchived: Boolean,
        val expiresAtEpochMs: Long,
    )

    private data class PendingUnreadOverride(
        val isUnread: Boolean,
        val expiresAtEpochMs: Long,
        val baselineUpdatedAtEpochMs: Long = 0L,
        val baselineStepCount: Int = 0,
    )

    private data class SummaryStreamTargetSpec(
        val targetKey: String,
        val targetUuid: String?,
        val targetHostName: String,
        val targetHealthKey: String,
        val healthHostId: String,
    )

    private data class SummaryStreamTargetEntry(
        val targetKey: String,
        val targetUuid: String?,
        /** Host instance id served by this stream (relay target uuid, or host.instanceId for direct streams). */
        val healthHostId: String,
        val token: Long,
        val client: AntigravityKmpRpcClient,
        val job: Job,
    )

    private data class SummaryStreamCallbacks(
        val host: RemoteHostInstance? = null,
        val targetHostNames: Map<String, String> = emptyMap(),
        val onStreamActivity: (() -> Unit)? = null,
        val onTargetStreamActivity: ((targetUuid: String?) -> Unit)? = null,
        val onStreamError: ((Throwable) -> Unit)? = null,
        val onShortPollingFallbackChanged: ((Boolean) -> Unit)? = null,
        val onStreamReconnected: ((targetUuid: String?) -> Unit)? = null,
    )

    private data class SummaryStreamRegistryState(
        val nextToken: Long = 0L,
        val primaryTargetKey: String? = null,
        val entries: Map<String, SummaryStreamTargetEntry> = emptyMap(),
        val healthyTargetKeys: Set<String> = emptySet(),
        val degradedTargetKeys: Set<String> = emptySet(),
        val approvalPushHostsByTargetKey: Map<String, String> = emptyMap(),
        val callbacks: SummaryStreamCallbacks = SummaryStreamCallbacks(),
    ) {
        val isPrimaryHealthy: Boolean
            get() = primaryTargetKey != null && primaryTargetKey in healthyTargetKeys

        val isPrimaryDegraded: Boolean
            get() = primaryTargetKey != null && primaryTargetKey in degradedTargetKeys && !isPrimaryHealthy
    }

    private data class SummaryTargetHealthUpdate(
        val isCurrent: Boolean,
        val isPrimary: Boolean,
        val removedFromDegraded: Boolean,
        val callbacks: SummaryStreamCallbacks,
    )

    private val summaryStreamRegistry = MutableStateFlow(SummaryStreamRegistryState())
    internal val hasActiveSummaryStreamFlow: Flow<Boolean> =
        summaryStreamRegistry
            .map { snap -> snap.entries.values.any { it.job.isAliveOrStarting() } }
            .distinctUntilChanged()
    // An open connection (or a healthy peer) does not establish delivery for this host.
    private val _approvalPushHosts = MutableStateFlow<Set<String>>(emptySet())
    internal val approvalPushHosts: StateFlow<Set<String>> = _approvalPushHosts.asStateFlow()
    internal val workerRoutes = MutableStateFlow<Map<String, CascadeSummary>>(emptyMap())
    private val clearEpoch = MutableStateFlow(0L)
    private val persistShardsMutex = Mutex()
    private val persistRevisionByHostKey = MutableStateFlow<Map<String, Long>>(emptyMap())
    internal var summaryStreamRetryDelaysMs: LongArray = longArrayOf(1_500L, 5_000L)
    internal var summaryStreamDegradedRetryDelayMs: Long = ConnectionPowerPolicy.STREAM_SHORT_POLL_DEGRADED_RETRY_MS
    internal var summaryStreamBackoffScheduleMs: LongArray = OperationBudgetPolicy.SUMMARY_STREAM_BACKOFF_SCHEDULE_MS
    internal var summaryStreamStabilityWindowMs: Long = OperationBudgetPolicy.SUMMARY_STREAM_STABILITY_WINDOW_MS
    internal var activeStreamSilenceWatchdogMs: Long = ConnectionPowerPolicy.STREAM_ACTIVE_SILENCE_WATCHDOG_MS
    internal var idleStreamSilenceProbeMs: Long = ConnectionPowerPolicy.STREAM_IDLE_SILENCE_PROBE_MS
    internal var streamFirstFrameTimeoutMs: Long = ConnectionPowerPolicy.STREAM_FIRST_FRAME_TIMEOUT_MS
    internal var clockMsProvider: () -> Long = { currentTimeMillis() }
    internal var jitterRandomUnit: () -> Double = { kotlin.random.Random.nextDouble() }
    internal var singleSubscriptionRebuildDelayMs: Long = 250L
    @kotlin.concurrent.Volatile
    public var enableFastRecoveryAcceleration: Boolean = true
    @kotlin.concurrent.Volatile
    internal var summaryStreamOpenAttemptCount: Int = 0
        private set
    @kotlin.concurrent.Volatile
    internal var summaryStreamFirstFrameSuccessCount: Int = 0
        private set
    @kotlin.concurrent.Volatile
    internal var summaryStreamStableRecoveryCount: Int = 0
        private set
    @kotlin.concurrent.Volatile
    internal var summaryStreamSilenceRecycleCount: Int = 0
        private set
    @kotlin.concurrent.Volatile
    internal var summaryStreamFirstFrameTimeoutCount: Int = 0
        private set
    @kotlin.concurrent.Volatile
    internal var summaryStreamFastRecoveryEligibleHitCount: Int = 0
        private set
    @kotlin.concurrent.Volatile
    internal var summaryStreamFastRecoveryCount: Int = 0
        private set
    @kotlin.concurrent.Volatile
    internal var summaryStreamReconnectCatchUpCount: Int = 0
        private set
    @kotlin.concurrent.Volatile
    public var summaryStreamSingleRebuildCount: Int = 0
        private set
    @kotlin.concurrent.Volatile
    public var summaryStreamPoolResetCount: Int = 0
        private set

    internal fun formatSummaryStreamCountersForDiagnostics(): String? {
        val total = summaryStreamOpenAttemptCount +
            summaryStreamFirstFrameSuccessCount +
            summaryStreamStableRecoveryCount +
            summaryStreamSilenceRecycleCount +
            summaryStreamFirstFrameTimeoutCount +
            summaryStreamFastRecoveryEligibleHitCount +
            summaryStreamFastRecoveryCount +
            summaryStreamReconnectCatchUpCount +
            summaryStreamSingleRebuildCount +
            summaryStreamPoolResetCount
        if (total == 0) return null
        return "Summary Stream: opens=$summaryStreamOpenAttemptCount " +
            "firstFrame=$summaryStreamFirstFrameSuccessCount " +
            "stable=$summaryStreamStableRecoveryCount " +
            "silenceRecycle=$summaryStreamSilenceRecycleCount " +
            "firstFrameTimeout=$summaryStreamFirstFrameTimeoutCount " +
            "singleRebuild=$summaryStreamSingleRebuildCount " +
            "poolReset=$summaryStreamPoolResetCount " +
            "fastRecoveryEligible=$summaryStreamFastRecoveryEligibleHitCount " +
            "fastRecovery=$summaryStreamFastRecoveryCount " +
            "reconnectCatchUp=$summaryStreamReconnectCatchUpCount"
    }
    private val refreshTracker = MutableStateFlow(RefreshConcurrencyTracker())
    private val protectedSummaryExpiryMs = MutableStateFlow<Map<String, Long>>(emptyMap())
    private val pendingPinOverrides = MutableStateFlow<Map<String, PendingPinOverride>>(emptyMap())
    private val pendingArchiveOverrides = MutableStateFlow<Map<String, PendingArchiveOverride>>(emptyMap())
    private val pendingUnreadOverrides = MutableStateFlow<Map<String, PendingUnreadOverride>>(emptyMap())
    private val pendingMarkReadPrefKey: String = "antigravity.pending_mark_read.v1"
    private val confirmedReadGuardPrefKey: String = "antigravity.confirmed_read_guards.v1"
    private val pendingMarkReadJson = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        isLenient = true
    }
    private val pendingMarkReadRecords = MutableStateFlow<Map<String, PendingMarkReadRecord>>(loadPersistedPendingMarkReads())
    private val confirmedReadGuards = MutableStateFlow<Map<String, ConfirmedReadGuard>>(loadPersistedConfirmedReadGuards())
    private val activeViewedCascadeId = MutableStateFlow("")
    private val foregroundViewedCascadeId = MutableStateFlow<String?>(null)
    internal var onForegroundViewedActivitySettled: ((CascadeSummary) -> Unit)? = null
    private val observedCloudCascadeIds = MutableStateFlow<Set<String>>(emptySet())
    private val childWaitingByParentId =
        MutableStateFlow<Map<String, Map<String, JsonStepAndSummaryDecoder.ChildWaitingSummaryUpdate>>>(emptyMap())
    private val stepConfirmedWaitingCascadeIds = MutableStateFlow<Set<String>>(emptySet())

    public fun clearStepConfirmedWaiting(cascadeId: String) {
        if (cascadeId.isBlank()) return
        stepConfirmedWaitingCascadeIds.update { prev ->
            if (cascadeId !in prev) prev else prev - cascadeId
        }
    }

    internal fun recordObservedCloudIds(summaries: Iterable<CascadeSummary>) {
        val discovered = HashSet<String>()
        for (s in summaries) {
            if (s.isCloud && s.cascadeId.isNotBlank()) {
                discovered.add(s.cascadeId)
                discovered.add(AntigravityCloudDetector.bareCascadeIdentifier(s.cascadeId))
            }
        }
        if (discovered.isNotEmpty()) {
            observedCloudCascadeIds.update { prev ->
                if (prev.containsAll(discovered)) prev else prev + discovered
            }
        }
    }

    /** For a conversation that goes to a computer after all, before anything was sent from it. */
    internal fun forgetCloudId(cascadeId: String) {
        observedCloudCascadeIds.update { it - cascadeId }
    }

    public fun isKnownCloudCascadeId(cascadeId: String): Boolean {
        if (cascadeId.isBlank()) return false
        val bare = AntigravityCloudDetector.bareCascadeIdentifier(cascadeId)
        val known = observedCloudCascadeIds.value
        return cascadeId in known || bare in known
    }

    public fun setActiveViewedCascadeId(cascadeId: String) {
        activeViewedCascadeId.value = cascadeId.trim()
    }

    public fun setForegroundViewedCascadeId(cascadeId: String?) {
        foregroundViewedCascadeId.value = cascadeId?.trim()?.takeIf { it.isNotEmpty() }
    }

    public fun currentForegroundViewedCascadeId(): String? = foregroundViewedCascadeId.value

    public fun isForegroundViewed(cascadeId: String): Boolean {
        val viewed = foregroundViewedCascadeId.value ?: return false
        return viewed == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier(viewed, cascadeId)
    }

    public fun protectSummaryTemporarily(cascadeId: String, ttlMs: Long = 120_000L) {
        if (cascadeId.isBlank()) return
        val expiry = currentTimeMillis() + ttlMs
        protectedSummaryExpiryMs.update { prev ->
            val current = prev[cascadeId] ?: 0L
            if (current >= expiry) prev else prev + (cascadeId to expiry)
        }
    }

    @Throws(Throwable::class)
    public suspend fun hydrateFromCache() {
        reloadPendingMarkReadsFromPreferences()
        val shards = projectionStorage.loadAllHostShards()
        if (shards.isEmpty()) return
        val rawProjects = shards.flatMap { it.projects }.distinctBy { it.id }
        val cachedCloudProjects = rawProjects.filter { it.runtime == ProjectRuntimeTarget.CLOUD && !it.isNoProject }
        val knownCloudProjectIds = buildSet {
            for (cp in cachedCloudProjects) {
                if (cp.id.isNotBlank()) add(cp.id.lowercase())
                cp.cloudProjectId?.takeIf { it.isNotBlank() }?.let { add(it.lowercase()) }
            }
        }
        val rawSummaries = shards.flatMap { shard ->
            shard.summaries
                .filterNot(::isUnsentEmptyLocalDraftSummary)
                .map { summary ->
                    val healed = if (!shard.isCloud) {
                        healCachedLocalShardSummary(summary, knownCloudProjectIds)
                    } else {
                        summary
                    }
                    val demoted = demoteTransientCachedStatus(healed)
                    val effectiveUnread = resolveMergedUnreadState(
                        cascadeId = demoted.cascadeId,
                        fallbackUnread = demoted.isUnread,
                        incoming = demoted,
                    )
                    if (effectiveUnread != demoted.isUnread) {
                        demoted.copy(
                            isUnread = effectiveUnread,
                            statusSubtitle = JsonStepAndSummaryDecoder.buildLiveStatusSubtitle(
                                status = demoted.status,
                                stepCount = demoted.stepCount,
                                isUnread = effectiveUnread,
                                isBackgroundWorking = demoted.isBackgroundWorking,
                                backgroundTaskCount = demoted.effectiveRunningBackgroundTaskCount,
                                hasRunningSubagents = demoted.hasRunningSubagents,
                            ),
                        )
                    } else {
                        demoted
                    }
                }
        }
            .distinctBy { it.cascadeId }
            .sortedWith(compareByDescending<CascadeSummary> { it.updatedAtEpochMs }.thenBy { it.cascadeId })
        val cachedWorkspaces = rawProjects
            .filter { it.runtime != ProjectRuntimeTarget.CLOUD && !it.isNoProject && it.workspaceUri.isNotBlank() }
            .map { p ->
                WorkspaceInfo(
                    workspaceUri = p.workspaceUri,
                    displayName = p.name,
                    activeBranch = p.activeBranch,
                    worktrees = p.worktrees,
                    isCloud = false,
                    localProjectId = p.localProjectId,
                    originInstanceUuid = p.originInstanceUuid,
                    originHostName = p.hostName,
                )
            }
        val defaultHostName = shards.firstOrNull { !it.isCloud && it.hostname.isNotBlank() }?.hostname ?: "Desktop"
        val defaultInstanceUuid = shards.firstOrNull { !it.isCloud && !it.instanceId.isNullOrBlank() }?.instanceId
        val (reconciledProjects, normalizedSummaries) = reconcileProjects(
            workspaces = cachedWorkspaces,
            summaries = rawSummaries,
            cloudProjects = cachedCloudProjects,
            defaultHostName = defaultHostName,
            defaultInstanceUuid = defaultInstanceUuid,
        )
        recordObservedCloudIds(normalizedSummaries)
        val syncedAtByKey = buildMap<String, Long> {
            for (shard in shards) {
                if (shard.hostKey.isNotBlank() && shard.updatedAtEpochMs > 0L) {
                    val prevTs = this[shard.hostKey] ?: 0L
                    if (shard.updatedAtEpochMs >= prevTs) {
                        put(shard.hostKey, shard.updatedAtEpochMs)
                    }
                }
            }
        }
        _state.update { prev ->
            if (prev.summaries.isNotEmpty()) prev
            else prev.copy(
                workspaces = cachedWorkspaces,
                summaries = normalizedSummaries,
                projects = reconciledProjects,
                confirmedSyncedAtByHostKey = prev.confirmedSyncedAtByHostKey + syncedAtByKey,
            )
        }
    }

    @Throws(Throwable::class)
    public suspend fun applyHandshake(
        host: RemoteHostInstance,
        handshake: BackendHandshakeResult,
    ) {
        val hasExplicitAuthoritative = handshake.authoritativeSummaryInstanceUuids != null
        val authoritativeUuids = handshake.effectiveAuthoritativeSummaryInstanceUuids().toSet()
        val refreshedSummaryKeys = computeRefreshedHostKeys(
            host = host,
            availableInstances = handshake.availableRelayInstances.map { it.uuid to it.status.isReachable },
            hasCloudData = handshake.effectiveCloudSummariesSucceeded(),
            hostOnline = handshake.isSelectedHostOnline,
            succeededInstanceUuids = authoritativeUuids,
            initialSyncCompleted = handshake.initialSyncCompleted,
            hasLocalIncomingData = if (hasExplicitAuthoritative) {
                false
            } else {
                handshake.workspaces.any { !it.isCloud } || handshake.summaries.any { !it.isCloud }
            },
        )
        val hasExplicitAuthoritativeWorkspace = handshake.authoritativeWorkspaceInstanceUuids != null
        val authoritativeWorkspaceUuids = handshake.effectiveAuthoritativeWorkspaceInstanceUuids().toSet()
        val refreshedWorkspaceKeys = computeRefreshedHostKeys(
            host = host,
            availableInstances = handshake.availableRelayInstances.map { it.uuid to it.status.isReachable },
            hasCloudData = handshake.effectiveCloudSummariesSucceeded() || handshake.cloudProjects.isNotEmpty(),
            hostOnline = handshake.isSelectedHostOnline,
            succeededInstanceUuids = authoritativeWorkspaceUuids,
            initialSyncCompleted = handshake.initialSyncCompleted,
            hasLocalIncomingData = if (hasExplicitAuthoritativeWorkspace) {
                false
            } else {
                handshake.workspaces.any { !it.isCloud } || handshake.summaries.any { !it.isCloud }
            },
        )
        mergeAndPersist(
            host = host,
            incomingWorkspaces = handshake.workspaces,
            incomingSummaries = handshake.summaries,
            incomingCloudProjects = handshake.cloudProjects,
            refreshedSummaryHostKeys = refreshedSummaryKeys,
            refreshedWorkspaceHostKeys = refreshedWorkspaceKeys,
            preserveOlderCloudTailBeforeMs = if (handshake.hasMoreCloudPages) {
                handshake.summaries.filter { it.isCloud && it.updatedAtEpochMs > 0L }.minOfOrNull { it.updatedAtEpochMs }
            } else {
                null
            },
            isInitialSync = true,
            hiddenCascadeIds = handshake.hiddenCascadeIds,
        )
        val missingReachableSummaryHosts = host.channel == RemoteConnectionChannel.CLOUD_RELAY &&
            (!handshake.initialSyncCompleted ||
                handshake.availableRelayInstances.any { it.status.isReachable && it.uuid !in authoritativeUuids })
        val cloudExpected = (!handshake.isSelectedHostOnline && handshake.isCloudReachable) ||
            handshake.cloudProjects.isNotEmpty() ||
            _state.value.summaries.any { it.isCloud }
        val missingCloudSummaries = host.channel == RemoteConnectionChannel.CLOUD_RELAY &&
            cloudExpected &&
            !handshake.effectiveCloudSummariesSucceeded()
        _state.update { it.copy(hasIncompleteSummarySync = missingReachableSummaryHosts || missingCloudSummaries) }
    }

    public fun cacheStateForScope(
        hostScope: AgentsHostFilterScope,
        nowEpochMs: Long = currentTimeMillis(),
    ): Pair<DeviceSwitchCacheLayer, Long?> {
        val snap = _state.value
        return when (hostScope) {
            is AgentsHostFilterScope.LocalHost -> {
                val hostKey = "host:${hostScope.id}"
                val syncedAt = snap.confirmedSyncedAtByHostKey[hostKey]
                val hasItems = snap.summaries.any { !it.isCloud && (it.originInstanceUuid == hostScope.id || it.originHostName == hostScope.name) } ||
                    snap.projects.any { it.runtime != ProjectRuntimeTarget.CLOUD && !it.isNoProject && (it.originInstanceUuid == hostScope.id || it.hostName == hostScope.name) }
                if (hasItems || syncedAt != null) {
                    val age = syncedAt?.let { (nowEpochMs - it).coerceAtLeast(0L) }
                    DeviceSwitchCacheLayer.MEMORY to age
                } else {
                    DeviceSwitchCacheLayer.NONE to null
                }
            }
            AgentsHostFilterScope.AntigravityCloud -> {
                val syncedAt = snap.confirmedSyncedAtByHostKey["cloud"]
                val hasItems = snap.summaries.any { it.isCloud } ||
                    snap.projects.any { it.runtime == ProjectRuntimeTarget.CLOUD && !it.isNoProject }
                if (hasItems || syncedAt != null) {
                    val age = syncedAt?.let { (nowEpochMs - it).coerceAtLeast(0L) }
                    DeviceSwitchCacheLayer.MEMORY to age
                } else {
                    DeviceSwitchCacheLayer.NONE to null
                }
            }
            AgentsHostFilterScope.AllHosts -> {
                val newestTs = snap.confirmedSyncedAtByHostKey.values.maxOrNull() ?: snap.lastSyncedAtEpochMs.takeIf { it > 0L }
                if (snap.summaries.isNotEmpty() || snap.projects.isNotEmpty() || newestTs != null) {
                    val age = newestTs?.let { (nowEpochMs - it).coerceAtLeast(0L) }
                    DeviceSwitchCacheLayer.MEMORY to age
                } else {
                    DeviceSwitchCacheLayer.NONE to null
                }
            }
        }
    }

    public fun setHydratingMetadataForHost(hostKey: String, hydrating: Boolean) {
        if (hostKey.isBlank()) return
        _state.update { prev ->
            val next = if (hydrating) {
                prev.hydratingMetadataHostKeys + hostKey
            } else {
                prev.hydratingMetadataHostKeys - hostKey
            }
            if (next == prev.hydratingMetadataHostKeys) prev else prev.copy(hydratingMetadataHostKeys = next)
        }
    }

    /**
     * Non-destructively merges enriched local project metadata (from background `ListProjects`/`ReadProject`)
     * into existing workspaces, projects, and summaries for [hostKey], re-reconciling renamed local projects
     * by `localProjectId` and persisting the refreshed host shard asynchronously without clearing refresh state.
     */
    public fun applyBackgroundEnrichedWorkspaces(
        hostKey: String,
        host: RemoteHostInstance,
        enrichedWorkspaces: List<WorkspaceInfo>,
        enrichedSummaries: List<CascadeSummary> = emptyList(),
    ) {
        if (enrichedWorkspaces.isEmpty() && enrichedSummaries.isEmpty()) return

        fun normalizeUri(uri: String): String = uri.trim().trimEnd('/').lowercase()
        fun hostMatches(aOrigin: String?, bOrigin: String?): Boolean {
            val a = aOrigin?.trim().orEmpty()
            val b = bOrigin?.trim().orEmpty()
            return a.isEmpty() || b.isEmpty() || a == b
        }
        fun workspaceHostKey(ws: WorkspaceInfo): String = HostProjectionKey.compute(
            isCloud = ws.isCloud,
            instanceId = ws.originInstanceUuid,
            hostname = ws.originHostName,
            fallbackHostId = host.instanceId,
            fallbackHostName = host.hostname,
        )

        val localEnrichedWorkspaces = enrichedWorkspaces.filter { !it.isCloud }
        val byUri = linkedMapOf<String, WorkspaceInfo>()
        val byLocalId = linkedMapOf<String, WorkspaceInfo>()
        for (ws in localEnrichedWorkspaces) {
            val normUri = normalizeUri(ws.workspaceUri)
            if (normUri.isNotEmpty()) byUri[normUri] = ws
            val lid = ws.localProjectId?.trim()?.lowercase().orEmpty()
            if (lid.isNotEmpty()) byLocalId[lid] = ws
        }
        val enrichedSummaryById = enrichedSummaries
            .filter { !it.isCloud && it.cascadeId.isNotBlank() }
            .associateBy { it.cascadeId }

        var committedChange = false
        var committedSummariesChanged = false
        _state.update { prev ->
            // 1. Update existing workspaces by stable localProjectId first, then by normalized URI.
            val updatedWorkspaces = mutableListOf<WorkspaceInfo>()
            val seenLocalIdKeys = hashSetOf<String>()
            val seenUriKeys = hashSetOf<String>()

            fun addDedupedWorkspace(candidate: WorkspaceInfo) {
                val wk = workspaceHostKey(candidate)
                val lid = candidate.localProjectId?.trim()?.lowercase().orEmpty()
                val normUri = normalizeUri(candidate.workspaceUri)
                if (!candidate.isCloud && lid.isNotEmpty() && !seenLocalIdKeys.add("$wk|$lid")) {
                    return
                }
                if (normUri.isNotEmpty() && !seenUriKeys.add("$wk|$normUri")) {
                    return
                }
                updatedWorkspaces.add(candidate)
            }

            // Place authoritative enriched workspaces for this host first so renamed projects
            // always take precedence over any stale pre-rename workspace URI carrying the same localProjectId.
            for (ws in localEnrichedWorkspaces) {
                val existing = prev.workspaces.firstOrNull { prevWs ->
                    !prevWs.isCloud &&
                        hostMatches(prevWs.originInstanceUuid, ws.originInstanceUuid) &&
                        (
                            (!ws.localProjectId.isNullOrBlank() && prevWs.localProjectId.equals(ws.localProjectId, ignoreCase = true)) ||
                                normalizeUri(prevWs.workspaceUri) == normalizeUri(ws.workspaceUri)
                            )
                }
                val merged = if (existing != null) {
                    ws.copy(
                        displayName = ws.displayName.ifBlank { existing.displayName },
                        activeBranch = ws.activeBranch.ifBlank { existing.activeBranch },
                        worktrees = if (ws.worktrees.any { it.isNotBlank() }) ws.worktrees else existing.worktrees,
                        indexedFiles = if (ws.indexedFiles.isNotEmpty()) ws.indexedFiles else existing.indexedFiles,
                        localProjectId = ws.localProjectId ?: existing.localProjectId,
                    )
                } else {
                    ws
                }
                addDedupedWorkspace(merged)
            }

            for (ws in prev.workspaces) {
                if (ws.isCloud) {
                    addDedupedWorkspace(ws)
                    continue
                }
                val matchedByLocalId = ws.localProjectId?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
                    ?.let { byLocalId[it] }
                    ?.takeIf { hostMatches(ws.originInstanceUuid, it.originInstanceUuid) }
                val matchedByUri = byUri[normalizeUri(ws.workspaceUri)]
                    ?.takeIf { hostMatches(ws.originInstanceUuid, it.originInstanceUuid) }
                val enriched = matchedByLocalId ?: matchedByUri
                if (enriched != null) {
                    addDedupedWorkspace(
                        ws.copy(
                            workspaceUri = enriched.workspaceUri.ifBlank { ws.workspaceUri },
                            displayName = enriched.displayName.ifBlank { ws.displayName },
                            activeBranch = enriched.activeBranch.ifBlank { ws.activeBranch },
                            worktrees = if (enriched.worktrees.any { it.isNotBlank() }) enriched.worktrees else ws.worktrees,
                            localProjectId = enriched.localProjectId ?: ws.localProjectId,
                        )
                    )
                } else {
                    addDedupedWorkspace(ws)
                }
            }

            // Preserve any cached 0-conversation projects from prev.projects (e.g. cold cache hydration)
            // that are not already represented or superseded by a renamed localProjectId.
            for (existingProj in prev.projects) {
                if (existingProj.runtime == ProjectRuntimeTarget.CLOUD ||
                    existingProj.isNoProject ||
                    existingProj.workspaceUri.isBlank()
                ) {
                    continue
                }
                val lid = existingProj.localProjectId?.trim()?.lowercase().orEmpty()
                if (lid.isNotEmpty()) {
                    val superseded = byLocalId[lid]?.takeIf { hostMatches(existingProj.originInstanceUuid, it.originInstanceUuid) }
                    if (superseded != null) continue
                }
                addDedupedWorkspace(
                    WorkspaceInfo(
                        workspaceUri = existingProj.workspaceUri,
                        displayName = existingProj.name,
                        activeBranch = existingProj.activeBranch,
                        worktrees = existingProj.worktrees,
                        isCloud = false,
                        localProjectId = existingProj.localProjectId,
                        originInstanceUuid = existingProj.originInstanceUuid,
                        originHostName = existingProj.hostName,
                    )
                )
            }

            // 2. Non-destructively patch summary project assignment from enrichedSummaries (only project fields).
            val patchedSummaries = if (enrichedSummaryById.isEmpty()) {
                prev.summaries
            } else {
                prev.summaries.map { s ->
                    if (s.isCloud) return@map s
                    val enriched = enrichedSummaryById[s.cascadeId] ?: return@map s
                    val nextSlug = enriched.projectSlug.ifBlank { s.projectSlug }
                    val nextUri = enriched.workspaceUri.ifBlank { s.workspaceUri }
                    val nextBranch = s.branchName.ifBlank { enriched.branchName }
                    val nextLocalId = enriched.localProjectId ?: s.localProjectId
                    if (nextSlug == s.projectSlug &&
                        nextUri == s.workspaceUri &&
                        nextBranch == s.branchName &&
                        nextLocalId == s.localProjectId
                    ) {
                        s
                    } else {
                        s.copy(
                            projectSlug = nextSlug,
                            workspaceUri = nextUri,
                            branchName = nextBranch,
                            localProjectId = nextLocalId,
                        )
                    }
                }
            }

            // 3. Re-reconcile projects and summaries so historical chats with the same localProjectId
            //    merge under the renamed project and duplicate pre-rename project groups disappear.
            val existingCloudProjects = prev.projects.filter { it.runtime == ProjectRuntimeTarget.CLOUD && !it.isNoProject }
            val (reconciledProjects, normalizedSummaries) = reconcileProjects(
                workspaces = updatedWorkspaces,
                summaries = patchedSummaries,
                cloudProjects = existingCloudProjects,
                defaultHostName = host.hostname,
                defaultInstanceUuid = host.instanceId,
            )

            val workspacesChanged = updatedWorkspaces != prev.workspaces
            val projectsChanged = reconciledProjects != prev.projects
            val summariesChanged = normalizedSummaries != prev.summaries
            if (!workspacesChanged && !projectsChanged && !summariesChanged) {
                committedChange = false
                committedSummariesChanged = false
                prev
            } else {
                committedChange = true
                committedSummariesChanged = summariesChanged
                val nextWorkspaceRev = (prev.workspaceRevisionByHostKey[hostKey] ?: 0L) + 1L
                val nextSummaryRevs = if (summariesChanged) {
                    prev.summaryRevisionByHostKey + (hostKey to ((prev.summaryRevisionByHostKey[hostKey] ?: 0L) + 1L))
                } else {
                    prev.summaryRevisionByHostKey
                }
                prev.copy(
                    workspaces = updatedWorkspaces,
                    projects = reconciledProjects,
                    summaries = normalizedSummaries,
                    workspaceRevisionByHostKey = prev.workspaceRevisionByHostKey + (hostKey to nextWorkspaceRev),
                    summaryRevisionByHostKey = nextSummaryRevs,
                )
            }
        }

        if (committedChange && (committedSummariesChanged || localEnrichedWorkspaces.isNotEmpty())) {
            val capturedEpoch = clearEpoch.value
            val stampedRev = persistRevisionByHostKey.updateAndGet { prev ->
                prev + (hostKey to ((prev[hostKey] ?: 0L) + 1L))
            }[hostKey] ?: 0L
            scope.launch {
                try {
                    persistShardsMutex.withLock {
                        if (clearEpoch.value != capturedEpoch) return@withLock
                        if ((persistRevisionByHostKey.value[hostKey] ?: 0L) != stampedRev) return@withLock
                        val latestSnap = _state.value
                        persistShards(
                            host = host,
                            summaries = latestSnap.summaries,
                            projects = latestSnap.projects,
                            refreshedHostKeys = setOf(hostKey),
                        )
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    // Best-effort async projection persistence; in-memory state remains authoritative.
                }
            }
        }
    }

    private fun directHostKey(host: RemoteHostInstance): String = HostProjectionKey.compute(
        isCloud = false,
        instanceId = host.instanceId,
        hostname = host.hostname,
        fallbackHostId = host.instanceId,
        fallbackHostName = host.hostname,
    )

    /** The host, by key, whose list a refresh of [scope] was mainly after. */
    private fun expectedListHostKey(host: RemoteHostInstance, scope: AgentsHostFilterScope): String? {
        if (host.instanceId == "unpaired") return null
        if (host.channel != RemoteConnectionChannel.CLOUD_RELAY) return directHostKey(host)
        return when (scope) {
            is AgentsHostFilterScope.LocalHost -> scope.id
            AgentsHostFilterScope.AllHosts -> host.instanceId
            AgentsHostFilterScope.AntigravityCloud -> ""
        }.takeIf { it.isNotBlank() }?.let { "host:$it" }
    }

    /** The hosts, by key, whose conversation list this refresh really brought up to date. */
    private fun syncedListHostKeys(
        result: FederatedWorkspaceSyncResult,
        host: RemoteHostInstance,
        refreshedSummaryKeys: Set<String>,
        isSatisfied: (String) -> Boolean,
    ): Set<String> {
        val delivered = result.effectiveDeliveredSummaryInstanceUuids().toSet()
        if (host.channel != RemoteConnectionChannel.CLOUD_RELAY) {
            return if (delivered.isEmpty()) refreshedSummaryKeys else refreshedSummaryKeys + directHostKey(host)
        }
        return refreshedSummaryKeys + result.succeededInstanceUuids
            .filter { it in delivered || isSatisfied(it) }
            .map { "host:$it" }
    }

    @Throws(Throwable::class)
    public suspend fun refreshWorkspacesAndSummaries(
        client: AntigravityKmpRpcClient,
        host: RemoteHostInstance,
        hostScope: AgentsHostFilterScope = AgentsHostFilterScope.AllHosts,
        skipRelayListRefresh: Boolean = false,
        includeJetboxSnapshot: Boolean = true,
        awaitLocalProjectIndex: Boolean = true,
        persistShardsAsync: Boolean = false,
        forceLocalProjectIndexRefresh: Boolean = false,
    ): FederatedWorkspaceSyncResult {
        val scopeKey = DeviceSwitchTelemetryRecorder.scopeHostKey(hostScope)
        val started = refreshTracker.updateAndGet { cur ->
            cur.copy(activeCount = cur.activeCount + 1, latestGeneration = cur.latestGeneration + 1L)
        }
        val myGeneration = started.latestGeneration
        val capturedClearEpoch = clearEpoch.value
        val refreshStartedAtMs = currentTimeMillis()
        _state.update {
            it.copy(
                isRefreshing = true,
                refreshingScopeKeys = it.refreshingScopeKeys + scopeKey,
                errorText = null,
            )
        }
        return try {
            val isRelay = host.channel == RemoteConnectionChannel.CLOUD_RELAY
            val targetUuid = if (isRelay && hostScope is AgentsHostFilterScope.LocalHost) hostScope.id else null
            val includeLocal = !isRelay || hostScope !is AgentsHostFilterScope.AntigravityCloud
            val includeCloud = !isRelay || hostScope !is AgentsHostFilterScope.LocalHost

            val result = client.fetchFederatedWorkspacesAndSummaries(
                skipRelayListRefresh = skipRelayListRefresh,
                targetInstanceUuid = targetUuid,
                includeLocal = includeLocal,
                includeCloud = includeCloud,
                includeJetboxSnapshot = includeJetboxSnapshot,
                awaitLocalProjectIndex = awaitLocalProjectIndex,
                forceLocalProjectIndexRefresh = forceLocalProjectIndexRefresh,
            )

            val authoritativeUuids = result.effectiveAuthoritativeSummaryInstanceUuids()
            val authoritativeWorkspaceUuids = result.effectiveAuthoritativeWorkspaceInstanceUuids()
            val authoritativeUuidSet = authoritativeUuids.toSet()
            val refreshedSummaryKeys = mutableSetOf<String>()
            val refreshedWorkspaceKeys = mutableSetOf<String>()
            if (isRelay) {
                for (uuid in authoritativeUuids) refreshedSummaryKeys.add("host:$uuid")
                for (uuid in authoritativeWorkspaceUuids) refreshedWorkspaceKeys.add("host:$uuid")
                if (includeCloud && result.cloudSucceeded) {
                    refreshedSummaryKeys.add("cloud")
                    refreshedWorkspaceKeys.add("cloud")
                } else if (includeCloud && result.cloudProjects.isNotEmpty()) {
                    refreshedWorkspaceKeys.add("cloud")
                }
            } else {
                val directKey = directHostKey(host)
                if (authoritativeUuids.isNotEmpty()) {
                    refreshedSummaryKeys.add(directKey)
                }
                if (authoritativeWorkspaceUuids.isNotEmpty()) {
                    refreshedWorkspaceKeys.add(directKey)
                }
                if (result.summaries.any { it.isCloud }) {
                    refreshedSummaryKeys.add("cloud")
                    refreshedWorkspaceKeys.add("cloud")
                }
            }

            val hasMoreCloudPages = isRelay && includeCloud && result.cloudSucceeded &&
                (result.hasMoreCloudPages || client.hasPendingCloudConversationsPage())
            val preserveOlderCloudTailBeforeMs = if (hasMoreCloudPages) {
                result.summaries.filter { it.isCloud && it.updatedAtEpochMs > 0L }.minOfOrNull { it.updatedAtEpochMs }
            } else {
                null
            }

            if (clearEpoch.value != capturedClearEpoch) {
                return result
            }
            mergeAndPersist(
                host = host,
                incomingWorkspaces = result.workspaces,
                incomingSummaries = result.summaries,
                incomingCloudProjects = result.cloudProjects,
                refreshedSummaryHostKeys = refreshedSummaryKeys,
                refreshedWorkspaceHostKeys = refreshedWorkspaceKeys,
                preserveOlderCloudTailBeforeMs = preserveOlderCloudTailBeforeMs,
                persistShardsAsync = persistShardsAsync,
                hiddenCascadeIds = result.hiddenCascadeIds,
            )
            fun isSummarySyncSatisfiedForHost(uuid: String): Boolean =
                uuid in authoritativeUuidSet ||
                    (!includeJetboxSnapshot &&
                        uuid in result.succeededInstanceUuids &&
                        hasHealthySummaryStreamForTarget(uuid))
            val syncedLists = syncedListHostKeys(
                result = result,
                host = host,
                refreshedSummaryKeys = refreshedSummaryKeys,
                isSatisfied = ::isSummarySyncSatisfiedForHost,
            )
            val expectedLists = when {
                !isRelay || !includeLocal -> emptyList()
                targetUuid != null -> listOf(targetUuid)
                else -> result.succeededInstanceUuids +
                    result.availableRelayInstances.filter { it.status.isReachable }.map { it.uuid }
            }
            val missingLists = expectedLists.map { "host:$it" }.toSet()
            val missingTargetedSummaryHost = isRelay && includeLocal && when {
                targetUuid != null -> {
                    val targetReachable = result.availableRelayInstances.any { it.uuid == targetUuid && it.status.isReachable } ||
                        targetUuid in result.succeededInstanceUuids
                    targetReachable && !isSummarySyncSatisfiedForHost(targetUuid)
                }
                else -> {
                    result.succeededInstanceUuids.any { !isSummarySyncSatisfiedForHost(it) } ||
                        result.availableRelayInstances.any { it.status.isReachable && !isSummarySyncSatisfiedForHost(it.uuid) }
                }
            }
            val cloudExpected = !includeLocal ||
                result.cloudProjects.isNotEmpty() ||
                _state.value.summaries.any { it.isCloud }
            val missingCloudSummary = isRelay && includeCloud && cloudExpected && !result.cloudSucceeded && !result.cloudWarmingUp
            val incompleteSync = missingTargetedSummaryHost || missingCloudSummary
            if (hasMoreCloudPages) {
                scope.launch {
                    try {
                        backfillRemainingCloudPagesIfNeeded(client, host)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Throwable) {
                        // Best-effort background Cloud page backfill
                    }
                }
            }
            val finished = refreshTracker.updateAndGet { cur ->
                cur.copy(activeCount = (cur.activeCount - 1).coerceAtLeast(0))
            }
            val isLatest = finished.latestGeneration == myGeneration
            val syncedNow = currentTimeMillis()
            _state.update { cur ->
                val nextSummaryRevs = if (refreshedSummaryKeys.isNotEmpty()) {
                    cur.summaryRevisionByHostKey + refreshedSummaryKeys.associateWith { (cur.summaryRevisionByHostKey[it] ?: 0L) + 1L }
                } else {
                    cur.summaryRevisionByHostKey
                }
                val nextWorkspaceRevs = if (refreshedWorkspaceKeys.isNotEmpty()) {
                    cur.workspaceRevisionByHostKey + refreshedWorkspaceKeys.associateWith { (cur.workspaceRevisionByHostKey[it] ?: 0L) + 1L }
                } else {
                    cur.workspaceRevisionByHostKey
                }
                cur.copy(
                    isRefreshing = finished.activeCount > 0,
                    refreshingScopeKeys = cur.refreshingScopeKeys - scopeKey,
                    errorText = if (isLatest) null else cur.errorText,
                    lastSyncedAtEpochMs = if (!incompleteSync) syncedNow else cur.lastSyncedAtEpochMs,
                    hasIncompleteSummarySync = if (isLatest) incompleteSync else cur.hasIncompleteSummarySync,
                    summaryRevisionByHostKey = nextSummaryRevs,
                    workspaceRevisionByHostKey = nextWorkspaceRevs,
                ).withListOutcome(
                    arrived = syncedLists,
                    missing = missingLists,
                    startedAtMs = refreshStartedAtMs,
                    nowMs = syncedNow,
                )
            }
            result
        } catch (e: CancellationException) {
            val cancelled = refreshTracker.updateAndGet { cur ->
                cur.copy(activeCount = (cur.activeCount - 1).coerceAtLeast(0))
            }
            _state.update {
                it.copy(
                    isRefreshing = cancelled.activeCount > 0,
                    refreshingScopeKeys = it.refreshingScopeKeys - scopeKey,
                )
            }
            throw e
        } catch (e: Throwable) {
            val failed = refreshTracker.updateAndGet { cur ->
                cur.copy(activeCount = (cur.activeCount - 1).coerceAtLeast(0))
            }
            val isLatest = failed.latestGeneration == myGeneration
            // An expired sign-in has its own notice, and asking again would not help.
            val missingList = expectedListHostKey(host, hostScope)
                ?.takeIf { e !is AntigravityRpcError.Unauthorized && clearEpoch.value == capturedClearEpoch }
            _state.update { cur ->
                cur.copy(
                    isRefreshing = failed.activeCount > 0,
                    refreshingScopeKeys = cur.refreshingScopeKeys - scopeKey,
                    errorText = if (isLatest) (e.message ?: "Sync failed") else cur.errorText,
                ).withListOutcome(
                    arrived = emptySet(),
                    missing = setOfNotNull(missingList),
                    startedAtMs = refreshStartedAtMs,
                    nowMs = refreshStartedAtMs,
                )
            }
            throw e
        }
    }

    /**
     * Non-blocking background pagination (`boq-jetski` `backfillWalk`) that merges older pages of
     * Direct OnePlatform Cloud conversations without delaying handshake or first paint.
     */
    @Throws(Throwable::class)
    public suspend fun backfillRemainingCloudPagesIfNeeded(
        client: AntigravityKmpRpcClient,
        host: RemoteHostInstance,
    ) {
        if (host.channel != RemoteConnectionChannel.CLOUD_RELAY) return
        val capturedClearEpoch = clearEpoch.value
        for (page in 0 until 2) {
            if (!client.hasPendingCloudConversationsPage()) break
            val extra = client.fetchNextCloudConversationsPageIfAvailable(pageSize = 100)
            if (extra.isEmpty()) break
            if (clearEpoch.value != capturedClearEpoch) {
                return
            }
            mergeAndPersist(
                host = host,
                incomingWorkspaces = emptyList(),
                incomingSummaries = extra,
                incomingCloudProjects = emptyList(),
                refreshedSummaryHostKeys = emptySet(),
            )
            val snapshot = _state.value
            persistShards(
                host = host,
                summaries = snapshot.summaries,
                projects = snapshot.projects,
                refreshedHostKeys = setOf("cloud"),
            )
        }
    }

    /** Shared approval coordinator wired by `AntigravityCoreCoordinator` to prevent summary/page overwrite. */
    public var approvalSyncCoordinator: ApprovalSyncCoordinator? = null

    /** Shared per-host business sync health tracker wired by `AntigravityCoreCoordinator`. */
    public var hostSyncHealthTracker: HostSyncHealthTracker? = null

    /** Optional diagnostic sink wired by `AntigravityCoreCoordinator` (`connectionStore.recordDiagnosticEvent`). */
    internal var onDiagnosticEvent: ((code: String, detail: String) -> Unit)? = null

    private fun recordSummaryStreamDiagnostic(
        client: AntigravityKmpRpcClient,
        code: String,
        hostId: String,
        failure: Throwable,
    ) {
        val errorClass = failure::class.simpleName ?: "Throwable"
        try {
            client.operationTrace.record(
                DiagnosticEventRecord(
                    opId = client.operationTrace.nextOperationId(),
                    timestampEpochMs = clockMsProvider(),
                    operationKind = DiagnosticOperationKind.LIVE_STREAM,
                    channel = DiagnosticChannel.from(client.channel),
                    method = "JetboxSubscribeToSummaries",
                    hostTag = OperationDiagnosticTrace.anonymizeTag("h", hostId),
                    timings = DiagnosticPhaseTimings(totalMs = 0L),
                    failureCategory = DiagnosticFailureCategory.TRANSPORT_ERROR,
                    stateTransition = "$code:$errorClass",
                ),
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
        }
        try {
            val hostTag = OperationDiagnosticTrace.anonymizeTag("h", hostId) ?: "h#none"
            onDiagnosticEvent?.invoke(code, "$hostTag $errorClass")
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
        }
    }

    private inline fun invokeSummaryStreamCallbackSafely(
        client: AntigravityKmpRpcClient,
        code: String,
        hostId: String,
        block: () -> Unit,
    ) {
        try {
            block()
        } catch (ce: CancellationException) {
            throw ce
        } catch (failure: Throwable) {
            recordSummaryStreamDiagnostic(
                client = client,
                code = code,
                hostId = hostId,
                failure = failure,
            )
        }
    }

    private fun recordDisconnectIfNoLiveEntryForHost(hostId: String, reason: String) {
        val hasLiveEntry = summaryStreamRegistry.value.entries.values.any { entry ->
            entry.healthHostId == hostId && entry.job.isAliveOrStarting()
        }
        if (!hasLiveEntry) {
            hostSyncHealthTracker?.recordStreamDisconnected(hostId = hostId, reason = reason)
        }
    }

    private fun recordDisconnectForRestartedTarget(
        entry: SummaryStreamTargetEntry,
        launchedToken: Long,
    ) {
        val snap = summaryStreamRegistry.value
        val current = snap.entries[entry.targetKey]
        if (current?.token == launchedToken && entry.targetKey !in snap.healthyTargetKeys) {
            hostSyncHealthTracker?.recordStreamDisconnected(
                hostId = entry.healthHostId,
                reason = "stream-restarted",
            )
        }
    }

    private fun recordDisconnectIfCurrentToken(
        targetKey: String,
        targetToken: Long,
        hostId: String,
        reason: String,
    ) {
        if (isSummaryTargetTokenCurrent(targetKey, targetToken)) {
            hostSyncHealthTracker?.recordStreamDisconnected(hostId = hostId, reason = reason)
        }
    }

    private fun computeSummaryStreamBackoffMs(
        consecutiveErrors: Int,
        isDefiniteFatal: Boolean,
        enterShortPollingFallback: Boolean,
    ): Long {
        val baseMs = if (enterShortPollingFallback) {
            val ladderIdx = (consecutiveErrors - 1).coerceIn(
                0,
                summaryStreamBackoffScheduleMs.lastIndex.coerceAtLeast(0),
            )
            minOf(
                summaryStreamBackoffScheduleMs.getOrElse(ladderIdx) { summaryStreamDegradedRetryDelayMs },
                summaryStreamDegradedRetryDelayMs.coerceAtLeast(1_000L),
            )
        } else {
            val idx = (consecutiveErrors - 1).coerceIn(
                0,
                summaryStreamRetryDelaysMs.lastIndex.coerceAtLeast(0),
            )
            val baseBackoffMs = summaryStreamRetryDelaysMs.getOrElse(idx) { 5_000L }
            if (consecutiveErrors == 1 && !isDefiniteFatal) {
                minOf(baseBackoffMs, singleSubscriptionRebuildDelayMs)
            } else {
                baseBackoffMs
            }
        }
        return try {
            OperationBudgetPolicy.jitteredDelayMs(
                baseMs = baseMs,
                randomUnit = jitterRandomUnit,
            ).coerceAtLeast(0L)
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            baseMs.coerceAtLeast(0L)
        }
    }

    private fun Job.isAliveOrStarting(): Boolean = !isCompleted && !isCancelled

    private fun summaryStreamTargetKey(targetUuid: String?, host: RemoteHostInstance): String =
        targetUuid?.takeIf { it.isNotBlank() } ?: "${host.channel.name}:direct:${host.instanceId}"

    private fun isSummaryTargetTokenCurrent(targetKey: String, targetToken: Long): Boolean =
        summaryStreamRegistry.value.entries[targetKey]?.token == targetToken

    private fun syncStreamHealthFlagsFromRegistry() {
        while (true) {
            val snap = summaryStreamRegistry.value
            val primaryHealthy = snap.isPrimaryHealthy
            val primaryDegraded = snap.isPrimaryDegraded
            _state.update { prev ->
                if (prev.isStreamHealthy == primaryHealthy &&
                    prev.isUsingShortPollingFallback == primaryDegraded
                ) {
                    prev
                } else {
                    prev.copy(
                        isStreamHealthy = primaryHealthy,
                        isUsingShortPollingFallback = primaryDegraded,
                    )
                }
            }
            if (summaryStreamRegistry.value === snap) return
        }
    }

    private fun syncApprovalPushHostsFromRegistry() {
        while (true) {
            val snap = summaryStreamRegistry.value
            _approvalPushHosts.value = snap.approvalPushHostsByTargetKey.values.toSet()
            if (summaryStreamRegistry.value === snap) return
        }
    }

    private fun markSummaryTargetHealthy(targetKey: String, targetToken: Long): SummaryTargetHealthUpdate {
        while (true) {
            val prev = summaryStreamRegistry.value
            if (prev.entries[targetKey]?.token != targetToken) {
                return SummaryTargetHealthUpdate(
                    isCurrent = false,
                    isPrimary = false,
                    removedFromDegraded = false,
                    callbacks = prev.callbacks,
                )
            }
            val removed = targetKey in prev.degradedTargetKeys
            val next = if (targetKey in prev.healthyTargetKeys && !removed) {
                prev
            } else {
                prev.copy(
                    healthyTargetKeys = prev.healthyTargetKeys + targetKey,
                    degradedTargetKeys = prev.degradedTargetKeys - targetKey,
                )
            }
            if (next === prev || summaryStreamRegistry.compareAndSet(prev, next)) {
                return SummaryTargetHealthUpdate(
                    isCurrent = true,
                    isPrimary = next.primaryTargetKey == targetKey,
                    removedFromDegraded = removed,
                    callbacks = next.callbacks,
                )
            }
        }
    }

    private fun markSummaryTargetUnhealthy(targetKey: String, targetToken: Long): Boolean {
        while (true) {
            val prev = summaryStreamRegistry.value
            if (prev.entries[targetKey]?.token != targetToken) return false
            val next = if (targetKey !in prev.healthyTargetKeys) {
                prev
            } else {
                prev.copy(healthyTargetKeys = prev.healthyTargetKeys - targetKey)
            }
            if (next === prev || summaryStreamRegistry.compareAndSet(prev, next)) {
                syncStreamHealthFlagsFromRegistry()
                return true
            }
        }
    }

    private fun markSummaryTargetError(
        targetKey: String,
        targetToken: Long,
        enterShortPollingFallback: Boolean,
    ): SummaryTargetHealthUpdate {
        while (true) {
            val prev = summaryStreamRegistry.value
            if (prev.entries[targetKey]?.token != targetToken) {
                return SummaryTargetHealthUpdate(
                    isCurrent = false,
                    isPrimary = false,
                    removedFromDegraded = false,
                    callbacks = prev.callbacks,
                )
            }
            val nextHealthy = prev.healthyTargetKeys - targetKey
            val nextDegraded = if (enterShortPollingFallback) {
                prev.degradedTargetKeys + targetKey
            } else {
                prev.degradedTargetKeys
            }
            val next = if (nextHealthy == prev.healthyTargetKeys && nextDegraded == prev.degradedTargetKeys) {
                prev
            } else {
                prev.copy(
                    healthyTargetKeys = nextHealthy,
                    degradedTargetKeys = nextDegraded,
                )
            }
            if (next === prev || summaryStreamRegistry.compareAndSet(prev, next)) {
                syncStreamHealthFlagsFromRegistry()
                return SummaryTargetHealthUpdate(
                    isCurrent = true,
                    isPrimary = next.primaryTargetKey == targetKey,
                    removedFromDegraded = false,
                    callbacks = next.callbacks,
                )
            }
        }
    }

    private fun markSummaryTargetApprovalPush(targetKey: String, targetToken: Long, healthHostId: String) {
        while (true) {
            val prev = summaryStreamRegistry.value
            if (prev.entries[targetKey]?.token != targetToken) return
            if (prev.approvalPushHostsByTargetKey[targetKey] == healthHostId) return
            val next = prev.copy(
                approvalPushHostsByTargetKey = prev.approvalPushHostsByTargetKey + (targetKey to healthHostId),
            )
            if (summaryStreamRegistry.compareAndSet(prev, next)) {
                syncApprovalPushHostsFromRegistry()
                return
            }
        }
    }

    private fun clearSummaryTargetApprovalPush(targetKey: String, targetToken: Long) {
        while (true) {
            val prev = summaryStreamRegistry.value
            if (prev.entries[targetKey]?.token != targetToken) return
            if (targetKey !in prev.approvalPushHostsByTargetKey) return
            val next = prev.copy(
                approvalPushHostsByTargetKey = prev.approvalPushHostsByTargetKey - targetKey,
            )
            if (summaryStreamRegistry.compareAndSet(prev, next)) {
                syncApprovalPushHostsFromRegistry()
                return
            }
        }
    }

    private fun clearSummaryTargetOnExit(targetKey: String, targetToken: Long) {
        while (true) {
            val prev = summaryStreamRegistry.value
            val existing = prev.entries[targetKey]
            if (existing?.token != targetToken) return
            val next = prev.copy(
                entries = prev.entries - targetKey,
                healthyTargetKeys = prev.healthyTargetKeys - targetKey,
                degradedTargetKeys = prev.degradedTargetKeys - targetKey,
                approvalPushHostsByTargetKey = prev.approvalPushHostsByTargetKey - targetKey,
            )
            if (summaryStreamRegistry.compareAndSet(prev, next)) {
                recordDisconnectIfNoLiveEntryForHost(existing.healthHostId, reason = "stream-stopped")
                syncApprovalPushHostsFromRegistry()
                syncStreamHealthFlagsFromRegistry()
                return
            }
        }
    }

    /**
     * Reconciles the managed per-target summary subscription streams for [relayTargets].
     *
     * When [reconcileOnly] is `true`, refuses atomically to add or start any target if no active
     * stream entry currently exists in the registry, and keeps existing live entries on their own
     * client reference (using [client] only for newly added targets).
     *
     * Returns `true` iff no target stream was started or cancelled (existing active targets were reused
     * without teardown); `false` if any target stream was started, restarted, or cancelled.
     */
    public fun startSummarySubscriptionStream(
        client: AntigravityKmpRpcClient,
        host: RemoteHostInstance,
        relayTargets: List<Pair<String, String>> = emptyList(),
        onStreamActivity: (() -> Unit)? = null,
        onTargetStreamActivity: ((targetUuid: String?) -> Unit)? = null,
        onStreamError: ((Throwable) -> Unit)? = null,
        onShortPollingFallbackChanged: ((Boolean) -> Unit)? = null,
        onStreamReconnected: ((targetUuid: String?) -> Unit)? = null,
        forceRestart: Boolean = false,
        reconcileOnly: Boolean = false,
    ): Boolean {
        val isRelay = host.channel == RemoteConnectionChannel.CLOUD_RELAY
        val effectiveTargets: List<Pair<String?, String>> = if (isRelay && relayTargets.isNotEmpty()) {
            relayTargets.distinctBy { it.first }.take(2).map { (uuid, name) ->
                uuid.takeIf { it.isNotBlank() } to name.ifBlank { host.hostname }
            }
        } else {
            listOf((if (isRelay) host.instanceId.takeIf { it.isNotBlank() && it != "unpaired" } else null) to host.hostname)
        }
        val desiredSpecs = effectiveTargets.map { (targetUuid, targetHostName) ->
            val targetKey = summaryStreamTargetKey(targetUuid, host)
            SummaryStreamTargetSpec(
                targetKey = targetKey,
                targetUuid = targetUuid,
                targetHostName = targetHostName,
                targetHealthKey = targetUuid?.takeIf { it.isNotBlank() } ?: host.instanceId.ifBlank { "default" },
                healthHostId = targetUuid ?: host.instanceId,
            )
        }.distinctBy { it.targetKey }
        val primaryTargetKey = desiredSpecs.firstOrNull()?.targetKey
            ?: summaryStreamTargetKey(null, host)
        val primaryHealthHostId = desiredSpecs.firstOrNull()?.healthHostId ?: host.instanceId
        val cleanEofDelayMs = if (isRelay) 5_000L else 2_000L
        val desiredKeys = desiredSpecs.map { it.targetKey }.toSet()

        var jobsToStart: List<Job>
        var launchedTokensByKey: Map<String, Long>
        var cancelledEntries: List<SummaryStreamTargetEntry>
        var anythingStartedOrCancelled: Boolean
        var fallbackReplayValue: Boolean?

        while (true) {
            val prev = summaryStreamRegistry.value
            if (reconcileOnly && prev.entries.values.none { it.job.isAliveOrStarting() }) {
                return true
            }
            val nextEntries = linkedMapOf<String, SummaryStreamTargetEntry>()
            val toLaunch = mutableListOf<SummaryStreamTargetEntry>()
            val toCancel = mutableListOf<SummaryStreamTargetEntry>()
            var tokenCounter = prev.nextToken

            for ((key, existing) in prev.entries) {
                if (key !in desiredKeys) {
                    toCancel.add(existing)
                }
            }

            for (spec in desiredSpecs) {
                val existing = prev.entries[spec.targetKey]
                if (!forceRestart &&
                    existing != null &&
                    existing.job.isAliveOrStarting() &&
                    (reconcileOnly || existing.client === client)
                ) {
                    nextEntries[spec.targetKey] = existing
                } else {
                    if (existing != null) {
                        toCancel.add(existing)
                    }
                    tokenCounter += 1L
                    val targetToken = tokenCounter
                    val lazyJob = scope.launch(start = CoroutineStart.LAZY) {
                        try {
                            runSummaryStreamTargetLoop(
                                client = client,
                                initialHost = host,
                                isRelay = isRelay,
                                spec = spec,
                                targetToken = targetToken,
                                cleanEofDelayMs = cleanEofDelayMs,
                            )
                        } catch (ce: CancellationException) {
                            throw ce
                        } catch (failure: Throwable) {
                            recordSummaryStreamDiagnostic(
                                client = client,
                                code = "summary-stream-loop-escaped",
                                hostId = spec.healthHostId,
                                failure = failure,
                            )
                        }
                    }
                    val entry = SummaryStreamTargetEntry(
                        targetKey = spec.targetKey,
                        targetUuid = spec.targetUuid,
                        healthHostId = spec.healthHostId,
                        token = targetToken,
                        client = client,
                        job = lazyJob,
                    )
                    nextEntries[spec.targetKey] = entry
                    toLaunch.add(entry)
                }
            }

            val cancelledKeys = toCancel.map { it.targetKey }.toSet()
            val launchedKeys = toLaunch.map { it.targetKey }.toSet()
            val nextCallbacks = SummaryStreamCallbacks(
                host = host,
                targetHostNames = desiredSpecs.associate { it.targetKey to it.targetHostName },
                onStreamActivity = onStreamActivity,
                onTargetStreamActivity = onTargetStreamActivity,
                onStreamError = onStreamError,
                onShortPollingFallbackChanged = onShortPollingFallbackChanged,
                onStreamReconnected = onStreamReconnected,
            )
            val next = SummaryStreamRegistryState(
                nextToken = tokenCounter,
                primaryTargetKey = primaryTargetKey,
                entries = nextEntries,
                healthyTargetKeys = prev.healthyTargetKeys - cancelledKeys,
                degradedTargetKeys = prev.degradedTargetKeys - cancelledKeys,
                approvalPushHostsByTargetKey = prev.approvalPushHostsByTargetKey - cancelledKeys,
                callbacks = nextCallbacks,
            )
            val replayFallback = if (
                prev.primaryTargetKey != null &&
                prev.primaryTargetKey != next.primaryTargetKey &&
                !forceRestart &&
                next.primaryTargetKey !in launchedKeys &&
                prev.isPrimaryDegraded != next.isPrimaryDegraded
            ) {
                next.isPrimaryDegraded
            } else {
                null
            }

            if (summaryStreamRegistry.compareAndSet(prev, next)) {
                jobsToStart = toLaunch.map { it.job }
                launchedTokensByKey = toLaunch.associate { it.targetKey to it.token }
                cancelledEntries = toCancel
                val cancelledActive = toCancel.any { it.job.isAliveOrStarting() }
                anythingStartedOrCancelled = toLaunch.isNotEmpty() || cancelledActive
                fallbackReplayValue = replayFallback
                break
            } else {
                toLaunch.forEach { it.job.cancel() }
            }
        }

        cancelledEntries.forEach { entry ->
            entry.job.cancel()
            val launchedToken = launchedTokensByKey[entry.targetKey]
            if (launchedToken != null) {
                recordDisconnectForRestartedTarget(entry, launchedToken)
            } else {
                recordDisconnectIfNoLiveEntryForHost(
                    hostId = entry.healthHostId,
                    reason = "stream-evicted",
                )
            }
        }
        syncApprovalPushHostsFromRegistry()
        syncStreamHealthFlagsFromRegistry()
        jobsToStart.forEach { it.start() }
        fallbackReplayValue?.let { degraded ->
            invokeSummaryStreamCallbackSafely(
                client = client,
                code = "summary-stream-fallback-replay-error",
                hostId = primaryHealthHostId,
            ) {
                onShortPollingFallbackChanged?.invoke(degraded)
            }
        }
        return !anythingStartedOrCancelled
    }

    private suspend fun runSummaryStreamTargetLoop(
        client: AntigravityKmpRpcClient,
        initialHost: RemoteHostInstance,
        isRelay: Boolean,
        spec: SummaryStreamTargetSpec,
        targetToken: Long,
        cleanEofDelayMs: Long,
    ) {
        val targetKey = spec.targetKey
        val targetUuid = spec.targetUuid
        val targetHealthKey = spec.targetHealthKey
        val healthHostId = spec.healthHostId
        var consecutiveErrors = 0
        var consecutiveEmptyEofs = 0
        var wasDegraded = false
        var needsReconnectCatchUp = false
        try {
            while (currentCoroutineContext().isActive && isSummaryTargetTokenCurrent(targetKey, targetToken)) {
                var waitedBackoffThisIteration = false
                try {
                    summaryStreamOpenAttemptCount += 1
                    var receivedFrame = false
                    var stabilizedThisAttempt = false
                    val streamOpenedAtMs = clockMsProvider()
                    var firstFrameAtMs = 0L
                    var lastFrameAtMs = streamOpenedAtMs
                    var recycledByWatchdog = false
                    var isConnectionReplaced = false
                    var firstFrameTimedOut = false
                    var collectorFailure: Throwable? = null
                    if (isSummaryTargetTokenCurrent(targetKey, targetToken)) {
                        hostSyncHealthTracker?.recordStreamConnected(healthHostId)
                    }
                    coroutineScope {
                        var stabilityJob: Job? = null
                        val collectorJob = launch {
                            try {
                                client.subscribeEnvelopeStream(
                                    method = "JetboxSubscribeToSummaries",
                                    instanceUuidOverride = targetUuid,
                                    allowCrossHostFailover = false,
                                ).collect { jsonObj ->
                                    if (!isSummaryTargetTokenCurrent(targetKey, targetToken)) {
                                        return@collect
                                    }
                                    val nowFrameMs = clockMsProvider()
                                    val isFirstFrameOfAttempt = !receivedFrame
                                    receivedFrame = true
                                    lastFrameAtMs = nowFrameMs
                                    consecutiveEmptyEofs = 0
                                    if (isFirstFrameOfAttempt) {
                                        firstFrameAtMs = nowFrameMs
                                        summaryStreamFirstFrameSuccessCount += 1
                                        if (consecutiveErrors > 0 || wasDegraded) {
                                            if (summaryStreamStabilityWindowMs <= 0L) {
                                                consecutiveErrors = 0
                                                stabilizedThisAttempt = true
                                                summaryStreamStableRecoveryCount += 1
                                            } else if (stabilityJob == null) {
                                                stabilityJob = launch {
                                                    delay(summaryStreamStabilityWindowMs)
                                                    if (isActive && isSummaryTargetTokenCurrent(targetKey, targetToken)) {
                                                        consecutiveErrors = 0
                                                        stabilizedThisAttempt = true
                                                        summaryStreamStableRecoveryCount += 1
                                                    }
                                                }
                                            }
                                        }
                                    } else if (!stabilizedThisAttempt &&
                                        (consecutiveErrors > 0 || wasDegraded) &&
                                        firstFrameAtMs > 0L &&
                                        (nowFrameMs - firstFrameAtMs) >= summaryStreamStabilityWindowMs
                                    ) {
                                        consecutiveErrors = 0
                                        stabilizedThisAttempt = true
                                        summaryStreamStableRecoveryCount += 1
                                    }
                                    client.recordEffectiveDesktopStreamActivity(healthHostId)
                                    val callbackSnap = summaryStreamRegistry.value
                                    if (callbackSnap.entries[targetKey]?.token != targetToken) {
                                        return@collect
                                    }
                                    val currentCallbacks = callbackSnap.callbacks
                                    if (callbackSnap.primaryTargetKey == targetKey) {
                                        client.heartbeatArbiter?.recordSummaryProgress(lastFrameAtMs)
                                        currentCallbacks.onStreamActivity?.invoke()
                                    }
                                    currentCallbacks.onTargetStreamActivity?.invoke(targetUuid)
                                    if (isFirstFrameOfAttempt && needsReconnectCatchUp) {
                                        needsReconnectCatchUp = false
                                        summaryStreamReconnectCatchUpCount += 1
                                        currentCallbacks.onStreamReconnected?.invoke(targetUuid)
                                    }
                                    val healthTransition = markSummaryTargetHealthy(targetKey, targetToken)
                                    if (!healthTransition.isCurrent) {
                                        return@collect
                                    }
                                    if (healthTransition.removedFromDegraded && wasDegraded) {
                                        wasDegraded = false
                                        if (healthTransition.isPrimary) {
                                            healthTransition.callbacks.onShortPollingFallbackChanged?.invoke(false)
                                        }
                                    }
                                    val currentTargetHostName = healthTransition.callbacks.targetHostNames[targetKey]
                                        ?: spec.targetHostName
                                    val rawEvent = JsonStepAndSummaryDecoder.decodeJetboxSummariesEvent(
                                        obj = jsonObj,
                                        originInstanceUuid = healthHostId,
                                        originHostName = currentTargetHostName,
                                    )
                                    val enrichedSummaries = if (rawEvent.summaries.isNotEmpty()) {
                                        client.enrichLocalSummariesFromCache(
                                            summaries = rawEvent.summaries,
                                            defaultInstanceUuid = healthHostId,
                                        )
                                    } else {
                                        emptyList()
                                    }
                                    val event = if (enrichedSummaries === rawEvent.summaries) {
                                        rawEvent
                                    } else {
                                        rawEvent.copy(summaries = enrichedSummaries)
                                    }
                                    if (!isSummaryTargetTokenCurrent(targetKey, targetToken)) {
                                        return@collect
                                    }
                                    val hasBusinessPayload = event.summaries.isNotEmpty() ||
                                        event.removedCascadeIds.isNotEmpty() ||
                                        event.childWaitingUpdates.isNotEmpty()
                                    hostSyncHealthTracker?.recordStreamFrame(
                                        hostId = healthHostId,
                                        hasBusinessPayload = hasBusinessPayload,
                                        nowMs = lastFrameAtMs,
                                    )
                                    if (targetKey !in summaryStreamRegistry.value.approvalPushHostsByTargetKey &&
                                        event.summaries.any { !it.isCloud && (it.originInstanceUuid.isNullOrBlank() || it.originInstanceUuid == healthHostId) }
                                    ) {
                                        markSummaryTargetApprovalPush(targetKey, targetToken, healthHostId)
                                    }
                                    if (hasBusinessPayload) {
                                        if (event.summaries.isNotEmpty()) {
                                            approvalSyncCoordinator?.onSummaryBatchReceived(
                                                hostId = healthHostId,
                                                summaries = event.summaries,
                                                generation = hostSyncHealthTracker?.currentGeneration(healthHostId) ?: 0L,
                                                source = ApprovalDiscoverySource.SUMMARY_STREAM,
                                                nowMs = lastFrameAtMs,
                                            )
                                        }
                                        val evictedSummaries = applyStreamEventInternal(event, markStreamHealthy = false)
                                        if (evictedSummaries.isNotEmpty()) {
                                            val persistHost = summaryStreamRegistry.value.callbacks.host ?: initialHost
                                            val evictedKeys = evictedSummaries.map { evicted ->
                                                HostProjectionKey.compute(
                                                    isCloud = evicted.isCloud,
                                                    instanceId = evicted.originInstanceUuid,
                                                    hostname = evicted.originHostName,
                                                    fallbackHostId = persistHost.instanceId,
                                                    fallbackHostName = persistHost.hostname,
                                                )
                                            }.toSet()
                                            val capturedEvictEpoch = clearEpoch.value
                                            scope.launch {
                                                runCatching {
                                                    persistShardsMutex.withLock {
                                                        if (clearEpoch.value != capturedEvictEpoch) return@withLock
                                                        val latestSnap = _state.value
                                                        persistShards(
                                                            host = persistHost,
                                                            summaries = latestSnap.summaries,
                                                            projects = latestSnap.projects,
                                                            refreshedHostKeys = evictedKeys,
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                    syncStreamHealthFlagsFromRegistry()
                                }
                            } catch (ce: CancellationException) {
                                if (!recycledByWatchdog && !firstFrameTimedOut) throw ce
                            } catch (_: TransportConnectionDeadException) {
                                isConnectionReplaced = true
                            } catch (err: Throwable) {
                                collectorFailure = err
                            } finally {
                                // Includes normal EOF and watchdog cancellation. A replaced collector
                                // must not turn off a newer subscription for the same host.
                                clearSummaryTargetApprovalPush(targetKey, targetToken)
                            }
                        }

                        val watchdogJob = if (isRelay && activeStreamSilenceWatchdogMs > 0L && idleStreamSilenceProbeMs > 0L) {
                            launch {
                                while (isActive && collectorJob.isActive) {
                                    val hasRunning = _state.value.summaries.any { s ->
                                        s.isActivelyWorking &&
                                            (targetUuid == null || s.originInstanceUuid == targetUuid)
                                    }
                                    val thresholdMs = if (hasRunning) activeStreamSilenceWatchdogMs else idleStreamSilenceProbeMs
                                    val firstFrameCapMs = if (streamFirstFrameTimeoutMs > 0L) streamFirstFrameTimeoutMs else Long.MAX_VALUE
                                    val checkIntervalMs = minOf(
                                        activeStreamSilenceWatchdogMs,
                                        idleStreamSilenceProbeMs,
                                        firstFrameCapMs,
                                        5_000L,
                                    ).coerceAtLeast(20L)
                                    delay(checkIntervalMs)
                                    if (!isActive || !collectorJob.isActive) break
                                    val nowMs = clockMsProvider()
                                    if (!receivedFrame) {
                                        // First-frame (TTFB) watchdog: if a VPN proxy blackholes the stream
                                        // before byte 0, fail fast into HTTPS short-polling fallback instead of waiting 180s.
                                        if (streamFirstFrameTimeoutMs > 0L &&
                                            (nowMs - streamOpenedAtMs) >= streamFirstFrameTimeoutMs
                                        ) {
                                            firstFrameTimedOut = true
                                            summaryStreamFirstFrameTimeoutCount += 1
                                            collectorFailure = AntigravityRpcError.HttpError(
                                                504,
                                                "Summary stream first-frame TTFB timed out after ${streamFirstFrameTimeoutMs}ms",
                                            )
                                            collectorJob.cancel()
                                            break
                                        }
                                        continue
                                    }
                                    val silentMs = nowMs - lastFrameAtMs
                                    if (silentMs < thresholdMs) continue
                                    val stillHasRunning = _state.value.summaries.any { s ->
                                        s.isActivelyWorking &&
                                            (targetUuid == null || s.originInstanceUuid == targetUuid)
                                    }
                                    if (stillHasRunning) {
                                        // Active conversation with a dead-silent push stream:
                                        // cancel & rebuild this target's subscription; request a
                                        // streaming-only pool reset (rate-limited to 60s, never unary/interactive).
                                        recycledByWatchdog = true
                                        summaryStreamSilenceRecycleCount += 1
                                        try {
                                            client.resetTransportConnectionPool(
                                                reason = "summary_stream_active_silence_watchdog",
                                                force = false,
                                                includeStreaming = true,
                                                includeUnary = false,
                                                hostId = targetUuid,
                                            )
                                        } catch (ce: CancellationException) {
                                            throw ce
                                        } catch (_: Throwable) {
                                        }
                                        collectorJob.cancel()
                                        break
                                    } else {
                                        // Idle host: verify route with a single lightweight bounded probe;
                                        // keep the stream open if healthy to avoid false-positive churn.
                                        var probeErr: Throwable? = null
                                        val probeOk = try {
                                            withNetworkOperationContext(
                                                NetworkOperationContext(
                                                    logicalOpId = client.operationTrace.nextOperationId(),
                                                    intent = SchedulerTaskIntent.ESSENTIAL_SUMMARY_SYNC,
                                                    originalTargetHostId = targetUuid,
                                                    actualTargetHostId = targetUuid,
                                                    monotonicDeadlineMs = clockMsProvider() + 8_000L,
                                                    probeSource = WorkspaceProbeSource.IDLE_STREAM_WATCHDOG,
                                                ),
                                            ) {
                                                client.getWorkspaceInfos(
                                                    instanceUuidOverride = targetUuid,
                                                    perCallTimeoutMs = 8_000L,
                                                )
                                            }
                                            true
                                        } catch (ce: CancellationException) {
                                            throw ce
                                        } catch (err: Throwable) {
                                            probeErr = err
                                            false
                                        }
                                        if (!probeOk) {
                                            recycledByWatchdog = true
                                            summaryStreamSilenceRecycleCount += 1
                                            val beforeResets = client.streamingPoolResetCount
                                            try {
                                                // P0-C: NEVER reset unary pool on an idle stream watchdog probe failure.
                                                client.resetTransportConnectionPool(
                                                    reason = "summary_stream_idle_probe_failed",
                                                    force = false,
                                                    includeStreaming = true,
                                                    includeUnary = false,
                                                    error = probeErr,
                                                    hostId = targetUuid,
                                                )
                                            } catch (ce: CancellationException) {
                                                throw ce
                                            } catch (_: Throwable) {
                                            }
                                            if (client.streamingPoolResetCount > beforeResets) {
                                                summaryStreamPoolResetCount += 1
                                            }
                                            collectorJob.cancel()
                                            break
                                        } else {
                                            lastFrameAtMs = clockMsProvider()
                                        }
                                    }
                                }
                            }
                        } else {
                            null
                        }

                        collectorJob.join()
                        watchdogJob?.cancel()
                        stabilityJob?.cancel()
                    }
                    collectorFailure?.let { throw it }
                    if (!currentCoroutineContext().isActive || !isSummaryTargetTokenCurrent(targetKey, targetToken)) break
                    if (recycledByWatchdog || isConnectionReplaced) {
                        needsReconnectCatchUp = true
                        if (!isConnectionReplaced) {
                            client.recordSummaryStreamFailure(targetUuid, failedAtMs = clockMsProvider())
                        }
                        recordDisconnectIfCurrentToken(
                            targetKey = targetKey,
                            targetToken = targetToken,
                            hostId = healthHostId,
                            reason = if (isConnectionReplaced) "connection-replaced" else "watchdog-recycle",
                        )
                        approvalSyncCoordinator?.markHostCatchUpDebt(healthHostId, reason = "stream-watchdog-recycle")
                        if (!markSummaryTargetUnhealthy(targetKey, targetToken)) break
                        delay(minOf(cleanEofDelayMs, 500L))
                        continue
                    }
                    if (!receivedFrame) {
                        needsReconnectCatchUp = true
                        client.recordSummaryStreamFailure(targetUuid, failedAtMs = clockMsProvider())
                        consecutiveEmptyEofs += 1
                        recordDisconnectIfCurrentToken(
                            targetKey = targetKey,
                            targetToken = targetToken,
                            hostId = healthHostId,
                            reason = "empty-eof",
                        )
                        approvalSyncCoordinator?.markHostCatchUpDebt(healthHostId, reason = "stream-empty-eof")
                        if (!markSummaryTargetUnhealthy(targetKey, targetToken)) break
                        // First empty EOF rebuilds ONLY this single subscription without
                        // tearing down the whole streaming pool; repeated empty EOFs request
                        // a streaming-only pool reset (rate-limited to 1/60s, never unary).
                        if (consecutiveEmptyEofs >= 2) {
                            val beforeResets = client.streamingPoolResetCount
                            try {
                                client.resetTransportConnectionPool(
                                    reason = "summary_stream_empty_eof",
                                    force = false,
                                    includeStreaming = true,
                                    includeUnary = false,
                                )
                            } catch (cancelErr: CancellationException) {
                                throw cancelErr
                            } catch (_: Throwable) {
                            }
                            if (client.streamingPoolResetCount > beforeResets) {
                                summaryStreamPoolResetCount += 1
                            }
                        } else {
                            summaryStreamSingleRebuildCount += 1
                        }
                    }
                    // The relay ends long streams normally. Reopen soon, or updates arrive seconds late.
                    val didLiveLong = receivedFrame && clockMsProvider() - streamOpenedAtMs >= LONG_LIVED_STREAM_MS
                    delay(if (didLiveLong) minOf(cleanEofDelayMs, LONG_LIVED_STREAM_REOPEN_DELAY_MS) else cleanEofDelayMs)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    if (!currentCoroutineContext().isActive || !isSummaryTargetTokenCurrent(targetKey, targetToken)) break
                    if (e !is AntigravityRpcError) {
                        recordSummaryStreamDiagnostic(
                            client = client,
                            code = "summary-stream-unexpected-error",
                            hostId = healthHostId,
                            failure = e,
                        )
                    }
                    val isDefiniteFatal = (e is AntigravityRpcError.Unauthorized) ||
                        ProtocolCompatibilityEngine.isInstanceNotRegisteredError(e)
                    consecutiveErrors += 1
                    val enterShortPollingFallback = !isDefiniteFatal &&
                        consecutiveErrors >= ConnectionPowerPolicy.STREAM_SHORT_POLL_DEGRADATION_THRESHOLD
                    val ladderWaitMs = computeSummaryStreamBackoffMs(
                        consecutiveErrors = consecutiveErrors,
                        isDefiniteFatal = isDefiniteFatal,
                        enterShortPollingFallback = enterShortPollingFallback,
                    )
                    try {
                        val failedAtMs = clockMsProvider()
                        needsReconnectCatchUp = true
                        client.recordSummaryStreamFailure(targetUuid, failedAtMs = failedAtMs)
                        recordDisconnectIfCurrentToken(
                            targetKey = targetKey,
                            targetToken = targetToken,
                            hostId = healthHostId,
                            reason = if (isDefiniteFatal) "stream-fatal" else "stream-error",
                        )
                        approvalSyncCoordinator?.markHostCatchUpDebt(
                            hostId = healthHostId,
                            reason = "stream-error",
                        )
                        val errorTransition = markSummaryTargetError(
                            targetKey = targetKey,
                            targetToken = targetToken,
                            enterShortPollingFallback = enterShortPollingFallback,
                        )
                        if (!errorTransition.isCurrent) break
                        val enteredNow = if (enterShortPollingFallback && !wasDegraded) {
                            wasDegraded = true
                            true
                        } else {
                            false
                        }
                        if (enteredNow && errorTransition.isPrimary) {
                            invokeSummaryStreamCallbackSafely(
                                client = client,
                                code = "summary-stream-fallback-callback-error",
                                hostId = healthHostId,
                            ) {
                                errorTransition.callbacks.onShortPollingFallbackChanged?.invoke(true)
                            }
                        }
                        if (errorTransition.isPrimary && (isDefiniteFatal || !enterShortPollingFallback)) {
                            invokeSummaryStreamCallbackSafely(
                                client = client,
                                code = "summary-stream-error-callback-error",
                                hostId = healthHostId,
                            ) {
                                errorTransition.callbacks.onStreamError?.invoke(e)
                            }
                        }
                        if (!currentCoroutineContext().isActive || !isSummaryTargetTokenCurrent(targetKey, targetToken)) break
                        val shouldResetStreamingPool = !isDefiniteFatal && consecutiveErrors >= 2
                        if (shouldResetStreamingPool) {
                            // P0-C: First failure does a single-subscription rebuild; repeated
                            // failures pass `error = e` so non-transport errors (ordinary HTTP
                            // 5xx/503/504, target offline, first-frame TTFB timeouts) are suppressed
                            // while genuine broken sockets reset ONLY the streaming pool (1/60s cap).
                            val beforeResets = client.streamingPoolResetCount
                            try {
                                client.resetTransportConnectionPool(
                                    reason = "summary_stream_error",
                                    force = false,
                                    includeStreaming = true,
                                    includeUnary = false,
                                    error = e,
                                )
                            } catch (cancelErr: CancellationException) {
                                throw cancelErr
                            } catch (_: Throwable) {
                            }
                            if (client.streamingPoolResetCount > beforeResets) {
                                summaryStreamPoolResetCount += 1
                            }
                        } else if (!isDefiniteFatal) {
                            // First subscription error / TTFB timeout restarts ONLY this single
                            // subscription cleanly without resetting the whole streaming pool.
                            summaryStreamSingleRebuildCount += 1
                        }
                        if (enterShortPollingFallback) {
                            // P0-A: Progressive per-target backoff with jitter + event-driven wakeup
                            // (single cancellable deadline timer, ZERO 1s polling loop). Only new
                            // target-scoped non-cached end-to-end successes recorded strictly AFTER
                            // `failedAtMs` may accelerate recovery, and each evidence pair is consumed ONCE.
                            if (enableFastRecoveryAcceleration && ladderWaitMs > 0L) {
                                if (client.tryConsumeFastRecoveryEvidence(targetUuid = targetUuid, failedAtMs = failedAtMs)) {
                                    summaryStreamFastRecoveryEligibleHitCount += 1
                                    summaryStreamFastRecoveryCount += 1
                                } else {
                                    withTimeoutOrNull(ladderWaitMs) {
                                        client.fastRecoveryWakeupFlow.first { wakeupHostKey ->
                                            if (wakeupHostKey != targetHealthKey) {
                                                false
                                            } else {
                                                val consumed = client.tryConsumeFastRecoveryEvidence(
                                                    targetUuid = targetUuid,
                                                    failedAtMs = failedAtMs,
                                                )
                                                if (consumed) {
                                                    summaryStreamFastRecoveryEligibleHitCount += 1
                                                    summaryStreamFastRecoveryCount += 1
                                                }
                                                consumed
                                            }
                                        }
                                    }
                                }
                            } else if (ladderWaitMs > 0L) {
                                delay(ladderWaitMs)
                            }
                        } else {
                            delay(ladderWaitMs)
                        }
                        waitedBackoffThisIteration = true
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (handlerError: Throwable) {
                        recordSummaryStreamDiagnostic(
                            client = client,
                            code = "summary-stream-error-handler-failed",
                            hostId = healthHostId,
                            failure = handlerError,
                        )
                        markSummaryTargetError(
                            targetKey = targetKey,
                            targetToken = targetToken,
                            enterShortPollingFallback = enterShortPollingFallback,
                        )
                    }
                    if (!waitedBackoffThisIteration) {
                        if (!currentCoroutineContext().isActive || !isSummaryTargetTokenCurrent(targetKey, targetToken)) break
                        delay(ladderWaitMs)
                    }
                }
            }
        } finally {
            clearSummaryTargetOnExit(targetKey, targetToken)
        }
    }

    public fun hasActiveSummaryStream(): Boolean =
        summaryStreamRegistry.value.entries.values.any { it.job.isAliveOrStarting() }

    internal fun hasActivePrimarySummaryStream(expectedPrimaryHostId: String? = null): Boolean {
        val snap = summaryStreamRegistry.value
        val primaryKey = snap.primaryTargetKey ?: return false
        val primaryEntry = snap.entries[primaryKey] ?: return false
        if (!primaryEntry.job.isAliveOrStarting()) return false
        val trimmedExpected = expectedPrimaryHostId?.trim()?.takeIf { it.isNotEmpty() }
        return trimmedExpected == null || primaryEntry.healthHostId == trimmedExpected
    }

    internal var healthySummaryStreamTargetsOverrideForTesting: Set<String>? = null

    public fun hasHealthySummaryStreamForTarget(targetUuid: String?): Boolean {
        healthySummaryStreamTargetsOverrideForTesting?.let { override ->
            return if (targetUuid.isNullOrBlank()) override.isNotEmpty() else targetUuid in override
        }
        val snap = summaryStreamRegistry.value
        if (snap.entries.values.none { it.job.isAliveOrStarting() }) return false
        if (targetUuid.isNullOrBlank()) return _state.value.isStreamHealthy
        return snap.entries.values.any { entry ->
            entry.healthHostId == targetUuid &&
                entry.job.isAliveOrStarting() &&
                entry.targetKey in snap.healthyTargetKeys
        }
    }

    public fun hasBackgroundWorkingOnTarget(targetUuid: String?): Boolean =
        _state.value.summaries.any { s ->
            !s.isCloud &&
                s.isBackgroundWorking &&
                (targetUuid.isNullOrBlank() || s.originInstanceUuid == targetUuid)
        }

    public fun stopSummarySubscriptionStream() {
        val previous = summaryStreamRegistry.getAndUpdate { prev ->
            SummaryStreamRegistryState(nextToken = prev.nextToken)
        }
        previous.entries.values.forEach { entry ->
            entry.job.cancel()
            recordDisconnectIfNoLiveEntryForHost(entry.healthHostId, reason = "stream-stopped")
        }
        syncApprovalPushHostsFromRegistry()
        syncStreamHealthFlagsFromRegistry()
    }

    private fun projectSummaryWithTrackedChildWaitings(
        summary: CascadeSummary,
        childIndex: Map<String, Map<String, JsonStepAndSummaryDecoder.ChildWaitingSummaryUpdate>>,
    ): CascadeSummary {
        val matchingTrackedChildren = childIndex.entries
            .filter { (parentKey, _) ->
                parentKey == summary.cascadeId ||
                    AntigravityCloudDetector.matchesCascadeIdentifier(parentKey, summary.cascadeId)
            }
            .flatMap { it.value.values }
            .filter { !it.isTerminalOrCleared }
            .distinctBy { it.childCascadeId }
        val activeChildren = matchingTrackedChildren.filter { it.waitingSteps.isNotEmpty() }
        val hasTrackedRunningChild = matchingTrackedChildren.any { it.isChildActivelyRunning }
        val resolvedHasRunningSubagents = summary.hasRunningSubagents || hasTrackedRunningChild

        val mainOnlyWaiting = summary.pendingWaitingSteps.filterNot { it.isSubagentWaitingStep }
        if (activeChildren.isEmpty()) {
            // If previously waiting solely because of a child subagent, clear back to IDLE/DONE
            if (summary.blockedSubagentCount > 0 && mainOnlyWaiting.isEmpty() && summary.status == CortexStepStatus.WAITING) {
                val clearedUnread = if (resolvedHasRunningSubagents || summary.notFullyIdle || summary.backgroundTaskCount > 0) {
                    false
                } else {
                    summary.isUnread
                }
                val clearedIsBg = !resolvedHasRunningSubagents && (summary.notFullyIdle || summary.backgroundTaskCount > 0)
                return summary.copy(
                    status = CortexStepStatus.DONE,
                    isUnread = clearedUnread,
                    pendingWaitingSteps = emptyList(),
                    blockedSubagentCount = 0,
                    hasRunningSubagents = resolvedHasRunningSubagents,
                    pendingInteractionTitle = null,
                    statusSubtitle = JsonStepAndSummaryDecoder.buildLiveStatusSubtitle(
                        status = CortexStepStatus.DONE,
                        stepCount = summary.stepCount,
                        isUnread = clearedUnread,
                        isBackgroundWorking = clearedIsBg,
                        backgroundTaskCount = summary.backgroundTaskCount,
                        hasRunningSubagents = resolvedHasRunningSubagents,
                    ),
                )
            }
            var adjusted = summary
            if (summary.blockedSubagentCount > 0 && summary.pendingWaitingSteps.any { it.isSubagentWaitingStep }) {
                adjusted = adjusted.copy(
                    pendingWaitingSteps = mainOnlyWaiting,
                    blockedSubagentCount = 0,
                )
            }
            if (adjusted.hasRunningSubagents != resolvedHasRunningSubagents) {
                val nextUnread = if (resolvedHasRunningSubagents && adjusted.status != CortexStepStatus.WAITING && adjusted.status != CortexStepStatus.BLOCKED) {
                    false
                } else {
                    adjusted.isUnread
                }
                val nextIsBg = (adjusted.status == CortexStepStatus.DONE || adjusted.status == CortexStepStatus.UNSPECIFIED) &&
                    !resolvedHasRunningSubagents &&
                    (adjusted.notFullyIdle || adjusted.backgroundTaskCount > 0)
                adjusted = adjusted.copy(
                    hasRunningSubagents = resolvedHasRunningSubagents,
                    isUnread = nextUnread,
                    statusSubtitle = JsonStepAndSummaryDecoder.buildLiveStatusSubtitle(
                        status = adjusted.status,
                        stepCount = adjusted.stepCount,
                        isUnread = nextUnread,
                        isBackgroundWorking = nextIsBg,
                        backgroundTaskCount = adjusted.backgroundTaskCount,
                        hasRunningSubagents = resolvedHasRunningSubagents,
                    ),
                )
            }
            return adjusted
        }

        val mergedByKey = linkedMapOf<String, CascadeStep>()
        for (ws in mainOnlyWaiting) {
            mergedByKey[ws.waitingInteractionKey] = ws
        }
        for (child in activeChildren) {
            for (ws in child.waitingSteps) {
                val normalized = if (ws.cascadeId != summary.cascadeId) ws.copy(cascadeId = summary.cascadeId) else ws
                mergedByKey[normalized.waitingInteractionKey] = normalized
            }
        }
        val mergedWaiting = mergedByKey.values.toList()
        val nextStatus = if (summary.status != CortexStepStatus.ERROR &&
            summary.status != CortexStepStatus.CANCELLED &&
            summary.status != CortexStepStatus.BLOCKED
        ) {
            CortexStepStatus.WAITING
        } else {
            summary.status
        }
        val preview = mergedWaiting.lastOrNull()?.let { WaitingInteractionPreviewFormatter.formatPreview(it) }
            ?: summary.pendingInteractionTitle
        return summary.copy(
            status = nextStatus,
            isUnread = true,
            pendingInteractionTitle = preview,
            statusSubtitle = JsonStepAndSummaryDecoder.buildLiveStatusSubtitle(
                status = nextStatus,
                stepCount = summary.stepCount,
                isUnread = true,
            ),
            pendingWaitingSteps = mergedWaiting,
            blockedSubagentCount = activeChildren.size,
            hasRunningSubagents = resolvedHasRunningSubagents,
        )
    }

    private data class AcknowledgedSummaryApprovalHold(
        val waitingInteractionKey: String,
        val resolvedStatus: CortexStepStatus,
        val stepCountBaseline: Int,
        val acknowledgedAtMs: Long,
    )

    private val acknowledgedSummaryApprovals = MutableStateFlow<Map<String, List<AcknowledgedSummaryApprovalHold>>>(emptyMap())
    internal var acknowledgedSummaryApprovalHoldMs: Long = 8_000L

    private fun activeAcknowledgedSummaryHolds(cascadeId: String, nowMs: Long): List<AcknowledgedSummaryApprovalHold> {
        val current = acknowledgedSummaryApprovals.value
        if (current.isEmpty()) return emptyList()
        val match = current.entries.firstOrNull { (k, _) ->
            k == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier(k, cascadeId)
        } ?: return emptyList()
        val active = match.value.filter { nowMs - it.acknowledgedAtMs in 0L..acknowledgedSummaryApprovalHoldMs }
        if (active.size != match.value.size) {
            acknowledgedSummaryApprovals.update { prev ->
                if (active.isEmpty()) prev - match.key else prev + (match.key to active)
            }
        }
        return active
    }

    public fun clearResolvedWaitingStep(
        cascadeId: String,
        waitingInteractionKey: String,
        targetCascadeId: String? = null,
        approved: Boolean = true,
        remainingWaitingSteps: List<CascadeStep>? = null,
    ) {
        if (cascadeId.isBlank()) return
        val resolvedTargetStatus = if (approved) CortexStepStatus.IN_PROGRESS else CortexStepStatus.CANCELLED
        val currentBaselineSteps = _state.value.summaries.firstOrNull {
            it.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, cascadeId)
        }?.stepCount ?: 0
        val nowMs = currentTimeMillis()
        val holdEntry = AcknowledgedSummaryApprovalHold(
            waitingInteractionKey = waitingInteractionKey,
            resolvedStatus = resolvedTargetStatus,
            stepCountBaseline = currentBaselineSteps,
            acknowledgedAtMs = nowMs,
        )
        acknowledgedSummaryApprovals.update { prev ->
            val matchedKey = prev.keys.firstOrNull {
                it == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier(it, cascadeId)
            } ?: cascadeId
            val kept = prev[matchedKey].orEmpty()
                .filterNot { it.waitingInteractionKey == waitingInteractionKey }
                .plus(holdEntry)
                .takeLast(16)
            prev + (matchedKey to kept)
        }
        val acknowledgedKeys = activeAcknowledgedSummaryHolds(cascadeId, nowMs)
            .mapTo(mutableSetOf()) { it.waitingInteractionKey }
            .apply { add(waitingInteractionKey) }
        val nextIndex = childWaitingByParentId.updateAndGet { prev ->
            val updated = prev.toMutableMap()
            for ((parentKey, children) in prev) {
                val nextChildren = children.mapValues { (_, child) ->
                    val remaining = child.waitingSteps.filterNot {
                        it.waitingInteractionKey in acknowledgedKeys ||
                            (!targetCascadeId.isNullOrBlank() && child.childCascadeId == targetCascadeId && child.waitingSteps.size <= 1)
                    }
                    if (remaining.size == child.waitingSteps.size) child
                    else child.copy(waitingSteps = remaining, isTerminalOrCleared = remaining.isEmpty())
                }.filterValues { !it.isTerminalOrCleared && it.waitingSteps.isNotEmpty() }
                if (nextChildren.isEmpty()) updated.remove(parentKey) else updated[parentKey] = nextChildren
            }
            updated
        }
        _state.update { prev ->
            var changed = false
            val updatedSummaries = prev.summaries.map { summary ->
                if (summary.cascadeId != cascadeId && !AntigravityCloudDetector.matchesCascadeIdentifier(summary.cascadeId, cascadeId)) {
                    summary
                } else {
                    val remainingFromSummary = summary.pendingWaitingSteps.filterNot { it.waitingInteractionKey in acknowledgedKeys }
                    val remaining = if (remainingWaitingSteps != null) {
                        val merged = linkedMapOf<String, CascadeStep>()
                        for (ws in remainingFromSummary) {
                            if (ws.isWaitingForUser) merged[ws.waitingInteractionKey] = ws
                        }
                        for (ws in remainingWaitingSteps) {
                            if (ws.isWaitingForUser && ws.waitingInteractionKey !in acknowledgedKeys) {
                                merged[ws.waitingInteractionKey] = ws
                            }
                        }
                        merged.values.toList()
                    } else {
                        remainingFromSummary
                    }
                    val remainingSubagentCount = remaining.count { it.isSubagentWaitingStep }
                    val nextStatus = if (remaining.isEmpty() &&
                        (summary.status == CortexStepStatus.WAITING || summary.status == CortexStepStatus.BLOCKED)
                    ) {
                        resolvedTargetStatus
                    } else if (remaining.isNotEmpty() &&
                        summary.status != CortexStepStatus.ERROR &&
                        summary.status != CortexStepStatus.CANCELLED &&
                        summary.status != CortexStepStatus.BLOCKED
                    ) {
                        CortexStepStatus.WAITING
                    } else {
                        summary.status
                    }
                    val nextPreview = remaining.lastOrNull()?.let { WaitingInteractionPreviewFormatter.formatPreview(it) }
                    val candidate = summary.copy(
                        status = nextStatus,
                        pendingWaitingSteps = remaining,
                        blockedSubagentCount = remainingSubagentCount,
                        pendingInteractionTitle = if (remaining.isEmpty()) null else nextPreview,
                        statusSubtitle = JsonStepAndSummaryDecoder.buildLiveStatusSubtitle(
                            status = nextStatus,
                            stepCount = summary.stepCount,
                            isUnread = summary.isUnread,
                        ),
                    )
                    val projected = projectSummaryWithTrackedChildWaitings(candidate, nextIndex)
                    if (projected != summary) changed = true
                    projected
                }
            }
            if (changed) prev.copy(summaries = updatedSummaries) else prev
        }
    }

    public fun applyStreamEvent(event: JsonStepAndSummaryDecoder.JetboxDecodedEvent) {
        applyStreamEventInternal(event, markStreamHealthy = true)
    }

    private fun applyStreamEventInternal(
        event: JsonStepAndSummaryDecoder.JetboxDecodedEvent,
        markStreamHealthy: Boolean = true,
    ): List<CascadeSummary> {
        recordObservedCloudIds(event.summaries)
        val affectedParents = linkedSetOf<String>()
        val updatedChildIndex = if (event.childWaitingUpdates.isNotEmpty() || event.removedCascadeIds.isNotEmpty()) {
            childWaitingByParentId.updateAndGet { prev ->
                val mutable = prev.mapValues { (_, v) -> v.toMutableMap() }.toMutableMap()
                for (removedId in event.removedCascadeIds) {
                    val iter = mutable.entries.iterator()
                    while (iter.hasNext()) {
                        val (parentKey, children) = iter.next()
                        if (children.remove(removedId) != null) {
                            affectedParents.add(parentKey)
                            if (children.isEmpty()) iter.remove()
                        }
                    }
                }
                for (child in event.childWaitingUpdates) {
                    val parentKeys = buildList {
                        add(child.parentCascadeId)
                        child.rootCascadeId?.takeIf { it.isNotBlank() && it != child.parentCascadeId }?.let { add(it) }
                    }
                    for (parentKey in parentKeys) {
                        affectedParents.add(parentKey)
                        if (child.isTerminalOrCleared || (child.waitingSteps.isEmpty() && !child.isChildActivelyRunning)) {
                            mutable[parentKey]?.remove(child.childCascadeId)
                            if (mutable[parentKey]?.isEmpty() == true) mutable.remove(parentKey)
                        } else {
                            mutable.getOrPut(parentKey) { linkedMapOf() }[child.childCascadeId] = child
                        }
                    }
                }
                mutable.mapValues { (_, v) -> v.toMap() }
            }
        } else {
            childWaitingByParentId.value
        }

        var committedTransitions: List<SummaryStatusTransition> = emptyList()
        var committedRemovedSummaries: List<CascadeSummary> = emptyList()
        var committedForegroundViewedSync: List<CascadeSummary> = emptyList()
        _state.update { prev ->
            val byId = prev.summaries.associateBy { it.cascadeId }.toMutableMap()
            val nextHydrating = prev.hydratingCascadeIds.toMutableSet()
            val nextSettled = prev.settledEmptyTitleCascadeIds.toMutableSet()
            val transitions = mutableListOf<SummaryStatusTransition>()
            val removedSummaries = mutableListOf<CascadeSummary>()
            val foregroundViewedSync = linkedMapOf<String, CascadeSummary>()
            val processedParentIds = hashSetOf<String>()
            for (removedId in event.removedCascadeIds) {
                val matchedRemovalKey = if (removedId in byId) {
                    removedId
                } else {
                    byId.keys.firstOrNull { AntigravityCloudDetector.matchesCascadeIdentifier(it, removedId) }
                }
                if (matchedRemovalKey != null) {
                    byId.remove(matchedRemovalKey)?.let { removedSummaries.add(it) }
                    nextHydrating.remove(matchedRemovalKey)
                    nextSettled.remove(matchedRemovalKey)
                }
                nextHydrating.remove(removedId)
                nextSettled.remove(removedId)
            }
            for (incoming in event.summaries) {
                val matchedKey = if (incoming.cascadeId in byId) {
                    incoming.cascadeId
                } else {
                    byId.keys.firstOrNull { AntigravityCloudDetector.matchesCascadeIdentifier(it, incoming.cascadeId) }
                }
                val existing = matchedKey?.let { byId[it] }
                val preferredCid = if (matchedKey != null) {
                    AntigravityCloudDetector.preferCanonicalCascadeId(matchedKey, incoming.cascadeId)
                } else {
                    incoming.cascadeId
                }
                if (matchedKey != null && matchedKey != preferredCid) {
                    byId.remove(matchedKey)
                }
                val mergedRaw = mergeIncomingSummary(
                    existing = existing,
                    incoming = if (incoming.cascadeId == preferredCid) incoming else incoming.copy(cascadeId = preferredCid),
                )
                val normalizedRaw = normalizeStreamSummaryAgainstProjects(
                    summary = mergedRaw,
                    projects = prev.projects,
                    existing = existing,
                )
                val mergedItem = projectSummaryWithTrackedChildWaitings(normalizedRaw, updatedChildIndex)
                byId[preferredCid] = mergedItem
                processedParentIds.add(preferredCid)
                val isForegroundSettledActivity = isForegroundViewed(preferredCid) &&
                    !mergedItem.isEffectivelyRunning &&
                    mergedItem.status != CortexStepStatus.WAITING &&
                    mergedItem.status != CortexStepStatus.BLOCKED && (
                        incoming.isUnread ||
                            isServerViewBehind(incoming) ||
                            (existing != null && (
                                existing.isEffectivelyRunning ||
                                    mergedItem.stepCount > existing.stepCount ||
                                    mergedItem.updatedAtEpochMs - existing.updatedAtEpochMs > 500L
                                ))
                        )
                if (isForegroundSettledActivity) {
                    foregroundViewedSync[preferredCid] = mergedItem
                }
                val waitingKeysChanged = existing != null &&
                    mergedItem.pendingWaitingSteps.map { it.waitingInteractionKey } !=
                    existing.pendingWaitingSteps.map { it.waitingInteractionKey }
                val runningActivityChanged = existing != null && (
                    existing.isEffectivelyRunning != mergedItem.isEffectivelyRunning ||
                        existing.effectiveRunningBackgroundTaskCount != mergedItem.effectiveRunningBackgroundTaskCount
                    )
                val unreadAdvanced = existing != null && mergedItem.isUnread && (
                    !existing.isUnread ||
                        mergedItem.stepCount > existing.stepCount ||
                        mergedItem.updatedAtEpochMs > existing.updatedAtEpochMs
                    )
                if (existing == null || existing.status != mergedItem.status || waitingKeysChanged || runningActivityChanged || unreadAdvanced) {
                    transitions.add(SummaryStatusTransition(previous = existing, updated = mergedItem))
                }
                if (mergedItem.hasResolvedTitle) {
                    nextHydrating.remove(preferredCid)
                    nextSettled.remove(preferredCid)
                }
            }
            // Re-project parents affected by child-only incremental Jetbox frames
            for (parentKey in affectedParents) {
                val matchedCid = if (parentKey in byId) {
                    parentKey
                } else {
                    byId.keys.firstOrNull { AntigravityCloudDetector.matchesCascadeIdentifier(it, parentKey) }
                } ?: continue
                if (matchedCid in processedParentIds) continue
                val existing = byId[matchedCid] ?: continue
                val projected = projectSummaryWithTrackedChildWaitings(existing, updatedChildIndex)
                if (projected != existing) {
                    byId[matchedCid] = projected
                    val waitingKeysChanged = projected.pendingWaitingSteps.map { it.waitingInteractionKey } !=
                        existing.pendingWaitingSteps.map { it.waitingInteractionKey }
                    val runningActivityChanged = existing.isEffectivelyRunning != projected.isEffectivelyRunning ||
                        existing.effectiveRunningBackgroundTaskCount != projected.effectiveRunningBackgroundTaskCount
                    if (existing.status != projected.status || waitingKeysChanged || runningActivityChanged) {
                        transitions.add(SummaryStatusTransition(previous = existing, updated = projected))
                    }
                }
            }
            val merged = byId.values.sortedWith(
                compareByDescending<CascadeSummary> { it.updatedAtEpochMs }.thenBy { it.cascadeId }
            )
            committedTransitions = transitions
            committedRemovedSummaries = removedSummaries
            committedForegroundViewedSync = foregroundViewedSync.values.toList()
            prev.copy(
                summaries = merged,
                isStreamHealthy = if (markStreamHealthy) true else prev.isStreamHealthy,
                lastSyncedAtEpochMs = currentTimeMillis(),
                hydratingCascadeIds = nextHydrating,
                settledEmptyTitleCascadeIds = nextSettled,
            )
        }
        if (committedTransitions.isNotEmpty()) {
            onSummaryTransitions?.invoke(committedTransitions, false)
        }
        if (committedForegroundViewedSync.isNotEmpty()) {
            val callback = onForegroundViewedActivitySettled
            if (callback != null) {
                for (summary in committedForegroundViewedSync) {
                    callback(summary)
                }
            }
        }
        return committedRemovedSummaries
    }

    public fun recordPendingPinOverride(
        cascadeId: String,
        isPinned: Boolean,
        ttlMs: Long = 15_000L,
    ) {
        if (cascadeId.isBlank()) return
        val expiry = currentTimeMillis() + ttlMs
        pendingPinOverrides.update { prev ->
            prev + (cascadeId to PendingPinOverride(isPinned = isPinned, expiresAtEpochMs = expiry))
        }
    }

    public fun clearPendingPinOverride(cascadeId: String) {
        if (cascadeId.isBlank()) return
        pendingPinOverrides.update { prev ->
            prev.filterKeys { key ->
                key != cascadeId && !AntigravityCloudDetector.matchesCascadeIdentifier(key, cascadeId)
            }
        }
    }

    private fun resolveMergedPinState(
        cascadeId: String,
        existingPinned: Boolean,
        incoming: CascadeSummary,
        nowMs: Long = currentTimeMillis(),
    ): Boolean {
        val currentOverrides = pendingPinOverrides.value
        if (currentOverrides.isNotEmpty()) {
            val matchedEntry = currentOverrides[cascadeId]?.let { cascadeId to it }
                ?: currentOverrides.entries.firstOrNull { (k, _) ->
                    AntigravityCloudDetector.matchesCascadeIdentifier(k, cascadeId)
                }?.let { it.key to it.value }
            if (matchedEntry != null) {
                val (key, override) = matchedEntry
                if (override.expiresAtEpochMs <= nowMs ||
                    (incoming.hasAuthoritativeAnnotations && incoming.isPinned == override.isPinned)
                ) {
                    pendingPinOverrides.update { it - key }
                } else {
                    return override.isPinned
                }
            }
        }
        return if (incoming.hasAuthoritativeAnnotations) {
            incoming.isPinned
        } else {
            existingPinned
        }
    }

    public fun clearPendingArchiveOverride(cascadeId: String) {
        if (cascadeId.isBlank()) return
        pendingArchiveOverrides.update { prev ->
            prev.filterKeys { key ->
                key != cascadeId && !AntigravityCloudDetector.matchesCascadeIdentifier(key, cascadeId)
            }
        }
    }

    /** Right after Archive or Undo a list can still be on its way that the computer made before it knew. */
    private fun resolveMergedArchivedState(existing: CascadeSummary, incoming: CascadeSummary, nowMs: Long): Boolean {
        val merged = if (incoming.hasAuthoritativeAnnotations) {
            incoming.isArchived
        } else {
            existing.isArchived || incoming.isArchived
        }
        val (key, override) = pendingArchiveOverrides.value.entries.firstOrNull { (key, _) ->
            key == incoming.cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier(key, incoming.cascadeId)
        } ?: return merged
        val isSettled = incoming.hasAuthoritativeAnnotations && incoming.isArchived == override.isArchived
        if (override.expiresAtEpochMs > nowMs && !isSettled) return override.isArchived
        pendingArchiveOverrides.update { it - key }
        return merged
    }

    public fun recordPendingUnreadOverride(
        cascadeId: String,
        isUnread: Boolean,
        ttlMs: Long = 45_000L,
    ) {
        if (cascadeId.isBlank()) return
        val expiry = currentTimeMillis() + ttlMs
        val current = _state.value.summaries.firstOrNull {
            it.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, cascadeId)
        }
        pendingUnreadOverrides.update { prev ->
            prev + (
                cascadeId to PendingUnreadOverride(
                    isUnread = isUnread,
                    expiresAtEpochMs = expiry,
                    baselineUpdatedAtEpochMs = current?.updatedAtEpochMs ?: 0L,
                    baselineStepCount = current?.stepCount ?: 0,
                )
            )
        }
    }

    public fun clearPendingUnreadOverride(cascadeId: String) {
        if (cascadeId.isBlank()) return
        pendingUnreadOverrides.update { prev ->
            prev.filterKeys { key ->
                key != cascadeId && !AntigravityCloudDetector.matchesCascadeIdentifier(key, cascadeId)
            }
        }
    }

    private fun loadPersistedPendingMarkReads(): Map<String, PendingMarkReadRecord> {
        val raw = preferencesStore.getString(pendingMarkReadPrefKey)?.trim().orEmpty()
        if (raw.isEmpty()) return emptyMap()
        return runCatching {
            pendingMarkReadJson.decodeFromString<List<PendingMarkReadRecord>>(raw)
                .filter { it.cascadeId.isNotBlank() }
                .associateBy { it.cascadeId }
        }.getOrDefault(emptyMap())
    }

    private fun persistPendingMarkReads(records: Map<String, PendingMarkReadRecord>) {
        if (records.isEmpty()) {
            preferencesStore.putString(pendingMarkReadPrefKey, null)
        } else {
            runCatching {
                preferencesStore.putString(
                    pendingMarkReadPrefKey,
                    pendingMarkReadJson.encodeToString(records.values.toList()),
                )
            }
        }
    }

    private fun loadPersistedConfirmedReadGuards(): Map<String, ConfirmedReadGuard> {
        val raw = preferencesStore.getString(confirmedReadGuardPrefKey)?.trim().orEmpty()
        if (raw.isEmpty()) return emptyMap()
        val nowMs = clockMsProvider()
        return runCatching {
            pendingMarkReadJson.decodeFromString<List<ConfirmedReadGuard>>(raw)
                .filter {
                    it.cascadeId.isNotBlank() &&
                        it.confirmedViewedAtEpochMs > 0L &&
                        (it.confirmedWallClockMs <= 0L || (nowMs - it.confirmedWallClockMs) <= ConfirmedReadGuard.MAX_AGE_MS)
                }
                .sortedByDescending { it.confirmedWallClockMs }
                .take(ConfirmedReadGuard.MAX_ENTRIES)
                .associateBy { it.cascadeId }
        }.getOrDefault(emptyMap())
    }

    private fun persistConfirmedReadGuards(guards: Map<String, ConfirmedReadGuard>) {
        if (guards.isEmpty()) {
            preferencesStore.putString(confirmedReadGuardPrefKey, null)
        } else {
            val nowMs = clockMsProvider()
            val bounded = guards.values
                .filter {
                    it.cascadeId.isNotBlank() &&
                        it.confirmedViewedAtEpochMs > 0L &&
                        (it.confirmedWallClockMs <= 0L || (nowMs - it.confirmedWallClockMs) <= ConfirmedReadGuard.MAX_AGE_MS)
                }
                .sortedByDescending { it.confirmedWallClockMs }
                .take(ConfirmedReadGuard.MAX_ENTRIES)
            runCatching {
                if (bounded.isEmpty()) {
                    preferencesStore.putString(confirmedReadGuardPrefKey, null)
                } else {
                    preferencesStore.putString(
                        confirmedReadGuardPrefKey,
                        pendingMarkReadJson.encodeToString(bounded),
                    )
                }
            }
        }
    }

    public fun reloadPendingMarkReadsFromPreferences() {
        pendingMarkReadRecords.value = loadPersistedPendingMarkReads()
        confirmedReadGuards.value = loadPersistedConfirmedReadGuards()
    }

    public fun pendingMarkReadSnapshot(): List<PendingMarkReadRecord> =
        pendingMarkReadRecords.value.values.toList()

    public fun confirmedReadGuardSnapshot(): List<ConfirmedReadGuard> =
        confirmedReadGuards.value.values.toList()

    public fun recordPendingMarkRead(record: PendingMarkReadRecord) {
        if (record.cascadeId.isBlank()) return
        val updated = pendingMarkReadRecords.updateAndGet { prev ->
            val filtered = prev.filterKeys { key ->
                key != record.cascadeId && !AntigravityCloudDetector.matchesCascadeIdentifier(key, record.cascadeId)
            }
            filtered + (record.cascadeId to record)
        }
        persistPendingMarkReads(updated)
    }

    public fun clearPendingMarkRead(cascadeId: String) {
        if (cascadeId.isBlank()) return
        val updated = pendingMarkReadRecords.updateAndGet { prev ->
            prev.filterKeys { key ->
                key != cascadeId && !AntigravityCloudDetector.matchesCascadeIdentifier(key, cascadeId)
            }
        }
        persistPendingMarkReads(updated)
    }

    internal fun recordConfirmedReadGuard(guard: ConfirmedReadGuard) {
        if (guard.cascadeId.isBlank() || guard.confirmedViewedAtEpochMs <= 0L) return
        val nowMs = clockMsProvider()
        val updated = confirmedReadGuards.updateAndGet { prev ->
            val filtered = prev.filterKeys { key ->
                key != guard.cascadeId && !AntigravityCloudDetector.matchesCascadeIdentifier(key, guard.cascadeId)
            }
            val merged = filtered + (guard.cascadeId to guard)
            if (merged.size <= ConfirmedReadGuard.MAX_ENTRIES) {
                merged
            } else {
                merged.values
                    .filter { it.confirmedWallClockMs <= 0L || (nowMs - it.confirmedWallClockMs) <= ConfirmedReadGuard.MAX_AGE_MS }
                    .sortedByDescending { it.confirmedWallClockMs }
                    .take(ConfirmedReadGuard.MAX_ENTRIES)
                    .associateBy { it.cascadeId }
            }
        }
        persistConfirmedReadGuards(updated)
    }

    public fun clearConfirmedReadGuard(cascadeId: String) {
        if (cascadeId.isBlank()) return
        var removed = false
        val updated = confirmedReadGuards.updateAndGet { prev ->
            val next = prev.filterKeys { key ->
                val matches = key == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier(key, cascadeId)
                if (matches) removed = true
                !matches
            }
            if (removed) next else prev
        }
        if (removed) {
            persistConfirmedReadGuards(updated)
        }
    }

    private fun resolveActiveConfirmedReadGuard(
        cascadeId: String,
        incoming: CascadeSummary,
        nowMs: Long = clockMsProvider(),
        mutateOnConvergence: Boolean = true,
    ): ConfirmedReadGuard? {
        val current = confirmedReadGuards.value
        if (current.isEmpty()) return null
        val matched = current[cascadeId]?.let { cascadeId to it }
            ?: current.entries.firstOrNull { (k, _) ->
                AntigravityCloudDetector.matchesCascadeIdentifier(k, cascadeId)
            }?.let { it.key to it.value }
            ?: return null
        val (key, guard) = matched
        if (guard.confirmedWallClockMs > 0L && (nowMs - guard.confirmedWallClockMs) > ConfirmedReadGuard.MAX_AGE_MS) {
            if (mutateOnConvergence) clearConfirmedReadGuard(key)
            return null
        }
        if (guard.isSupersededBy(incoming = incoming, nowMs = nowMs)) {
            if (mutateOnConvergence) clearConfirmedReadGuard(key)
            return null
        }
        if (mutateOnConvergence &&
            guard.initialServerMarkedAsUnread &&
            incoming.hasAuthoritativeAnnotations &&
            !incoming.isMarkedAsUnread
        ) {
            val settled = guard.copy(initialServerMarkedAsUnread = false)
            recordConfirmedReadGuard(settled)
            return settled
        }
        return guard
    }

    public fun applyPendingMarkReadLocally(
        cascadeId: String,
        nowMs: Long = currentTimeMillis(),
        instanceUuidOverride: String? = null,
    ): PendingMarkReadRecord {
        val existing = _state.value.summaries.firstOrNull {
            it.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, cascadeId)
        }
        val priorRecord = pendingMarkReadRecords.value[cascadeId]
            ?: pendingMarkReadRecords.value.entries.firstOrNull { (k, _) ->
                AntigravityCloudDetector.matchesCascadeIdentifier(k, cascadeId)
            }?.value
        val baselineUpdatedAt = maxOf(existing?.updatedAtEpochMs ?: 0L, priorRecord?.baselineUpdatedAtEpochMs ?: 0L)
        val baselineStepCount = maxOf(existing?.stepCount ?: 0, priorRecord?.baselineStepCount ?: 0)
        val record = PendingMarkReadRecord(
            cascadeId = existing?.cascadeId ?: cascadeId,
            markedAtEpochMs = maxOf(nowMs, priorRecord?.markedAtEpochMs ?: 0L),
            baselineUpdatedAtEpochMs = baselineUpdatedAt,
            baselineStepCount = baselineStepCount,
            instanceUuidOverride = instanceUuidOverride ?: existing?.originInstanceUuid ?: priorRecord?.instanceUuidOverride,
        )
        recordPendingMarkRead(record)
        clearPendingUnreadOverride(cascadeId)
        setUnread(cascadeId = cascadeId, isUnread = false, recordOverride = false)
        return record
    }

    public fun revertMarkReadToUnread(cascadeId: String) {
        if (cascadeId.isBlank()) return
        clearPendingMarkRead(cascadeId)
        clearPendingUnreadOverride(cascadeId)
        clearConfirmedReadGuard(cascadeId)
        setUnread(cascadeId = cascadeId, isUnread = true, recordOverride = false)
    }

    private fun resolveMergedUnreadState(
        cascadeId: String,
        fallbackUnread: Boolean,
        incoming: CascadeSummary,
        nowMs: Long = clockMsProvider(),
        activeGuard: ConfirmedReadGuard? = null,
    ): Boolean {
        val pendingMarkReads = pendingMarkReadRecords.value
        if (pendingMarkReads.isNotEmpty()) {
            val matchedRecord = pendingMarkReads[cascadeId]?.let { cascadeId to it }
                ?: pendingMarkReads.entries.firstOrNull { (k, _) ->
                    AntigravityCloudDetector.matchesCascadeIdentifier(k, cascadeId)
                }?.let { it.key to it.value }
            if (matchedRecord != null) {
                val (key, record) = matchedRecord
                if (record.isSupersededBy(incoming)) {
                    clearPendingMarkRead(key)
                    return if (incoming.isUnread) true else fallbackUnread
                } else {
                    return false
                }
            }
        }
        val currentOverrides = pendingUnreadOverrides.value
        if (currentOverrides.isNotEmpty()) {
            val matchedEntry = currentOverrides[cascadeId]?.let { cascadeId to it }
                ?: currentOverrides.entries.firstOrNull { (k, _) ->
                    AntigravityCloudDetector.matchesCascadeIdentifier(k, cascadeId)
                }?.let { it.key to it.value }
            if (matchedEntry != null) {
                val (key, override) = matchedEntry
                val supersededByNewerActivity = !override.isUnread && (
                    (override.baselineStepCount > 0 && incoming.stepCount > override.baselineStepCount) ||
                        (override.baselineUpdatedAtEpochMs > 0L && incoming.updatedAtEpochMs > override.baselineUpdatedAtEpochMs + 1_000L)
                    )
                if (override.expiresAtEpochMs <= nowMs ||
                    supersededByNewerActivity ||
                    (incoming.hasAuthoritativeAnnotations && incoming.isUnread == override.isUnread)
                ) {
                    pendingUnreadOverrides.update { it - key }
                } else {
                    return override.isUnread
                }
            }
        }
        val effectiveGuard = activeGuard ?: resolveActiveConfirmedReadGuard(
            cascadeId = cascadeId,
            incoming = incoming,
            nowMs = nowMs,
        )
        if (effectiveGuard != null) {
            return false
        }
        return fallbackUnread
    }

    public fun isServerViewBehind(summary: CascadeSummary): Boolean {
        if (summary.isArchived) return false
        if (resolveActiveConfirmedReadGuard(
                cascadeId = summary.cascadeId,
                incoming = summary,
                mutateOnConvergence = false,
            ) != null
        ) {
            return false
        }
        val serverViewedMs = summary.lastUserViewTimeEpochMs ?: return summary.updatedAtEpochMs > 0L || summary.stepCount > 0
        if (summary.updatedAtEpochMs <= 0L) return false
        return if (summary.isCloud) {
            ((summary.updatedAtEpochMs / 1000L) * 1000L) > serverViewedMs
        } else {
            (summary.updatedAtEpochMs - serverViewedMs) > 500L
        }
    }

    internal fun mergeIncomingSummary(
        existing: CascadeSummary?,
        incoming: CascadeSummary,
    ): CascadeSummary {
        val nowMs = clockMsProvider()
        val activeGuard = resolveActiveConfirmedReadGuard(
            cascadeId = incoming.cascadeId,
            incoming = incoming,
            nowMs = nowMs,
        )
        if (existing == null) {
            var resolved = incoming
            if (resolved.branchName.isBlank() && !AntigravityCloudDetector.isNoProjectSlug(resolved.projectSlug)) {
                val rememberedBranch = sentConversationRuntime(resolved.cascadeId)?.branchName?.trim().orEmpty()
                if (rememberedBranch.isNotEmpty()) {
                    resolved = resolved.copy(branchName = rememberedBranch)
                }
            }
            val viewedInForeground = isForegroundViewed(resolved.cascadeId) &&
                !resolved.isEffectivelyRunning &&
                resolved.status != CortexStepStatus.WAITING &&
                resolved.status != CortexStepStatus.BLOCKED
            val effectiveUnread = if (viewedInForeground) {
                false
            } else {
                resolveMergedUnreadState(
                    cascadeId = resolved.cascadeId,
                    fallbackUnread = resolved.isUnread,
                    incoming = resolved,
                    nowMs = nowMs,
                    activeGuard = activeGuard,
                )
            }
            val guardedViewedMs = activeGuard?.let { guard ->
                maxOf(resolved.lastUserViewTimeEpochMs ?: 0L, guard.confirmedViewedAtEpochMs)
            } ?: resolved.lastUserViewTimeEpochMs
            if (effectiveUnread != resolved.isUnread || guardedViewedMs != resolved.lastUserViewTimeEpochMs) {
                resolved = resolved.copy(
                    isUnread = effectiveUnread,
                    lastUserViewTimeEpochMs = guardedViewedMs,
                    statusSubtitle = if (effectiveUnread != resolved.isUnread) {
                        JsonStepAndSummaryDecoder.buildLiveStatusSubtitle(
                            status = resolved.status,
                            stepCount = resolved.stepCount,
                            isUnread = effectiveUnread,
                            isBackgroundWorking = resolved.isBackgroundWorking,
                            backgroundTaskCount = resolved.effectiveRunningBackgroundTaskCount,
                            hasRunningSubagents = resolved.hasRunningSubagents,
                        )
                    } else {
                        resolved.statusSubtitle
                    },
                )
            }
            return resolved
        }
        val mergedStepCount = maxOf(existing.stepCount, incoming.stepCount)
        val cameWithoutTime = incoming.updatedAtEpochMs <= 0L
        // A row that came without a time keeps the time that is known.
        val incomingUpdatedAtMs = if (cameWithoutTime) existing.updatedAtEpochMs else incoming.updatedAtEpochMs
        // A row that only gets its time is the same row. Without two times to compare, only the end of a run is news.
        val isLater = if (cameWithoutTime || existing.updatedAtEpochMs <= 0L) {
            existing.isRunningStatus && incoming.hasExplicitStatus && !incoming.isRunningStatus
        } else {
            incomingUpdatedAtMs - existing.updatedAtEpochMs > 500L
        }
        val hasNewActivity = incoming.stepCount > existing.stepCount || isLater
        // Authoritative incoming summaries (e.g. Direct Cloud ListConversations) carry the server's real
        // `lastUserViewTime` (including `null` when never viewed on Cloud). Never let a stale local or
        // cached `existing.lastUserViewTime` mask the server's authoritative view state — EXCEPT while an
        // active server-confirmed read guard protects against in-flight / lagging read-after-write snapshots.
        val rawLatestViewed = if (incoming.hasAuthoritativeAnnotations) {
            incoming.lastUserViewTimeEpochMs
        } else {
            listOfNotNull(existing.lastUserViewTimeEpochMs, incoming.lastUserViewTimeEpochMs).maxOrNull()
        }
        val latestViewed = activeGuard?.let { guard ->
            maxOf(rawLatestViewed ?: 0L, guard.confirmedViewedAtEpochMs)
        } ?: rawLatestViewed
        val trackedByCoordinator = approvalSyncCoordinator?.hasPendingApproval(
            cascadeId = incoming.cascadeId,
            hostId = incoming.originInstanceUuid?.takeIf { it.isNotBlank() }
                ?: existing.originInstanceUuid?.takeIf { it.isNotBlank() }
                ?: if (incoming.isCloud || existing.isCloud) "cloud" else null,
        ) == true
        val incomingIsNonTerminalRunningOrUnspecified = incoming.status == CortexStepStatus.UNSPECIFIED ||
            incoming.status == CortexStepStatus.IN_PROGRESS ||
            incoming.status == CortexStepStatus.PENDING
        val isStepConfirmedWaiting = existing.cascadeId in stepConfirmedWaitingCascadeIds.value ||
            incoming.cascadeId in stepConfirmedWaitingCascadeIds.value
        val acknowledgedHolds = activeAcknowledgedSummaryHolds(incoming.cascadeId, nowMs)
        val latestHold = acknowledgedHolds.lastOrNull()
        val ackKeys = if (acknowledgedHolds.isEmpty()) emptySet() else acknowledgedHolds.mapTo(HashSet()) { it.waitingInteractionKey }
        val hasDistinctNewerWaitingStep = latestHold != null && (
            incoming.stepCount > latestHold.stepCountBaseline ||
                incoming.pendingWaitingSteps.any { ws ->
                    ws.isWaitingForUser && ws.waitingInteractionKey !in ackKeys
                }
            )
        val suppressStaleWaitingSummary = latestHold != null &&
            !hasDistinctNewerWaitingStep &&
            (incoming.status == CortexStepStatus.WAITING || incoming.status == CortexStepStatus.BLOCKED)
        if (latestHold != null && (hasDistinctNewerWaitingStep || incoming.status == CortexStepStatus.DONE ||
                incoming.status == CortexStepStatus.ERROR || incoming.status == CortexStepStatus.CANCELLED)
        ) {
            acknowledgedSummaryApprovals.update { prev ->
                prev.filterKeys { k -> k != incoming.cascadeId && !AntigravityCloudDetector.matchesCascadeIdentifier(k, incoming.cascadeId) }
            }
        }
        val effectiveIncoming = if (suppressStaleWaitingSummary && latestHold != null) {
            val filteredWaitings = incoming.pendingWaitingSteps.filterNot {
                it.waitingInteractionKey in ackKeys
            }
            incoming.copy(
                status = latestHold.resolvedStatus,
                pendingWaitingSteps = filteredWaitings,
                blockedSubagentCount = filteredWaitings.count { it.isSubagentWaitingStep },
                pendingInteractionTitle = null,
            )
        } else {
            incoming
        }
        val sameOrigin = incoming.originInstanceUuid.isNullOrBlank() ||
            existing.originInstanceUuid.isNullOrBlank() ||
            incoming.originInstanceUuid == existing.originInstanceUuid
        val existingIsActive = existing.status == CortexStepStatus.IN_PROGRESS ||
            existing.status == CortexStepStatus.PENDING ||
            existing.status == CortexStepStatus.WAITING ||
            existing.status == CortexStepStatus.BLOCKED ||
            existing.isEffectivelyRunning
        val preserveStalePeerIdle = !sameOrigin &&
            incoming.stepCount <= existing.stepCount &&
            existingIsActive &&
            !effectiveIncoming.isEffectivelyRunning &&
            (effectiveIncoming.status == CortexStepStatus.UNSPECIFIED || effectiveIncoming.status == CortexStepStatus.DONE)
        val preserveOmittedStatus = !effectiveIncoming.hasExplicitStatus &&
            existing.status != CortexStepStatus.UNSPECIFIED
        val preserveExistingWaiting = !suppressStaleWaitingSummary &&
            (trackedByCoordinator || isStepConfirmedWaiting) &&
            (existing.status == CortexStepStatus.WAITING || existing.status == CortexStepStatus.BLOCKED || trackedByCoordinator) &&
            incomingIsNonTerminalRunningOrUnspecified
        val resolvedStatus = when {
            preserveStalePeerIdle -> existing.status
            preserveOmittedStatus -> existing.status
            preserveExistingWaiting -> if (existing.status == CortexStepStatus.BLOCKED) CortexStepStatus.BLOCKED else CortexStepStatus.WAITING
            else -> effectiveIncoming.status
        }
        val isAuthoritativeTerminal = !preserveStalePeerIdle &&
            !preserveOmittedStatus &&
            (incoming.status == CortexStepStatus.DONE ||
                incoming.status == CortexStepStatus.ERROR ||
                incoming.status == CortexStepStatus.CANCELLED)
        if (!preserveExistingWaiting && isAuthoritativeTerminal) {
            clearStepConfirmedWaiting(existing.cascadeId)
            clearStepConfirmedWaiting(incoming.cascadeId)
        }
        val resolvedIsTerminalErrorOrCancel = resolvedStatus == CortexStepStatus.ERROR ||
            resolvedStatus == CortexStepStatus.CANCELLED
        val preserveExistingActivityState = !resolvedIsTerminalErrorOrCancel && (
            preserveStalePeerIdle ||
                (!effectiveIncoming.hasAuthoritativeActivityState && existing.hasAuthoritativeActivityState)
            )
        val resolvedNotFullyIdle = when {
            resolvedIsTerminalErrorOrCancel -> false
            preserveExistingActivityState -> existing.notFullyIdle
            else -> effectiveIncoming.notFullyIdle
        }
        val resolvedHasActivity = when {
            resolvedIsTerminalErrorOrCancel -> false
            preserveExistingActivityState -> existing.hasActivity
            else -> effectiveIncoming.hasActivity
        }
        val resolvedHasRunningSubagents = when {
            resolvedIsTerminalErrorOrCancel -> false
            preserveExistingActivityState -> existing.hasRunningSubagents
            else -> effectiveIncoming.hasRunningSubagents
        }
        val resolvedBackgroundTaskCount = when {
            resolvedIsTerminalErrorOrCancel -> 0
            preserveExistingActivityState -> existing.backgroundTaskCount
            else -> effectiveIncoming.backgroundTaskCount
        }
        val resolvedHasAuthActivity = existing.hasAuthoritativeActivityState || effectiveIncoming.hasAuthoritativeActivityState
        val resolvedIsBackgroundWorking = (resolvedStatus == CortexStepStatus.DONE || resolvedStatus == CortexStepStatus.UNSPECIFIED) &&
            !resolvedHasRunningSubagents &&
            (resolvedNotFullyIdle || resolvedBackgroundTaskCount > 0)
        val resolvedIsEffectivelyRunning = resolvedStatus == CortexStepStatus.IN_PROGRESS ||
            resolvedStatus == CortexStepStatus.PENDING ||
            resolvedNotFullyIdle ||
            resolvedHasRunningSubagents ||
            resolvedBackgroundTaskCount > 0
        val resolvedIsWaiting = resolvedStatus == CortexStepStatus.WAITING || resolvedStatus == CortexStepStatus.BLOCKED
        val resolvedArchived = resolveMergedArchivedState(existing = existing, incoming = incoming, nowMs = nowMs)
        val viewedInForeground = isForegroundViewed(incoming.cascadeId) && !resolvedIsEffectivelyRunning && !resolvedIsWaiting
        val settledFromRunning = existing.isEffectivelyRunning &&
            !resolvedIsEffectivelyRunning &&
            resolvedStatus != CortexStepStatus.CANCELLED
        val hasStepProgress = incoming.stepCount > existing.stepCount &&
            resolvedStatus != CortexStepStatus.CANCELLED
        val isCloudSummary = existing.isCloud || incoming.isCloud
        val coveredByViewTime = latestViewed != null && incomingUpdatedAtMs > 0L && (
            if (isCloudSummary) {
                ((incomingUpdatedAtMs / 1000L) * 1000L) <= latestViewed
            } else {
                (incomingUpdatedAtMs - latestViewed) <= 500L
            }
            )
        val computedUnread = when {
            resolvedArchived -> false
            resolvedIsEffectivelyRunning -> false
            resolvedIsWaiting -> true
            viewedInForeground -> false
            incoming.hasAuthoritativeAnnotations -> when {
                incoming.isUnread -> true
                settledFromRunning || hasStepProgress -> if (coveredByViewTime) false else (latestViewed == null)
                else -> false
            }
            settledFromRunning || hasStepProgress -> if (coveredByViewTime) incoming.isUnread else true
            hasNewActivity -> incoming.isUnread
            latestViewed != null && incomingUpdatedAtMs in 1L..latestViewed -> false
            else -> incoming.isUnread
        }
        val effectiveUnread = if (viewedInForeground) {
            false
        } else {
            resolveMergedUnreadState(
                cascadeId = incoming.cascadeId,
                fallbackUnread = computedUnread,
                incoming = incoming,
                nowMs = nowMs,
                activeGuard = activeGuard,
            )
        }
        val effectiveLastViewed = latestViewed
        val effectiveSubtitle = if (effectiveUnread == incoming.isUnread &&
            resolvedStatus == incoming.status &&
            resolvedIsBackgroundWorking == incoming.isBackgroundWorking &&
            resolvedBackgroundTaskCount == incoming.backgroundTaskCount &&
            resolvedHasRunningSubagents == incoming.hasRunningSubagents
        ) {
            incoming.statusSubtitle
        } else {
            JsonStepAndSummaryDecoder.buildLiveStatusSubtitle(
                status = resolvedStatus,
                stepCount = mergedStepCount,
                isUnread = effectiveUnread,
                isBackgroundWorking = resolvedIsBackgroundWorking,
                backgroundTaskCount = resolvedBackgroundTaskCount,
                hasRunningSubagents = resolvedHasRunningSubagents,
            )
        }
        val keepExistingTitle = existing.hasResolvedTitle && !incoming.hasResolvedTitle
        val resolvedTitle = if (keepExistingTitle) existing.title else incoming.title
        val resolvedHasTitle = existing.hasResolvedTitle || incoming.hasResolvedTitle
        val resolvedPinned = resolveMergedPinState(
            cascadeId = incoming.cascadeId,
            existingPinned = existing.isPinned,
            incoming = incoming,
            nowMs = nowMs,
        )
        val resolvedPermissionPreset = if (incoming.hasAuthoritativeAnnotations) {
            incoming.permissionPreset
        } else {
            incoming.permissionPreset ?: existing.permissionPreset
        }
        val existingWasMisclassifiedLocal = isMisclassifiedLocalSummary(existing, incoming)
        val incomingHasNamedProj = !AntigravityCloudDetector.isNoProjectSlug(incoming.projectSlug) &&
            !AntigravityCloudDetector.isStandardHyphenatedUuid(AntigravityCloudDetector.stripProjectScopePrefix(incoming.projectSlug))
        val existingHasNamedProj = !existingWasMisclassifiedLocal &&
            !AntigravityCloudDetector.isNoProjectSlug(existing.projectSlug) &&
            !AntigravityCloudDetector.isStandardHyphenatedUuid(AntigravityCloudDetector.stripProjectScopePrefix(existing.projectSlug))
        val resolvedProjectSlug = when {
            incomingHasNamedProj -> incoming.projectSlug
            existingHasNamedProj -> existing.projectSlug
            else -> AntigravityCloudDetector.NO_PROJECT_DISPLAY_NAME
        }
        val cleanIncomingUri = incoming.workspaceUri.takeUnless { AntigravityCloudDetector.isGenericContainerUri(it) }.orEmpty()
        val cleanExistingUri = if (existingWasMisclassifiedLocal) {
            ""
        } else {
            existing.workspaceUri.takeUnless { AntigravityCloudDetector.isGenericContainerUri(it) }.orEmpty()
        }
        val resolvedWorkspaceUri = when {
            incomingHasNamedProj && cleanIncomingUri.isNotBlank() -> cleanIncomingUri
            existingHasNamedProj && cleanExistingUri.isNotBlank() -> cleanExistingUri
            else -> cleanIncomingUri.ifBlank { cleanExistingUri }
        }
        val resolvedCloudProjectId = if (existingWasMisclassifiedLocal) {
            null
        } else {
            AntigravityCloudDetector.nonSentinelCloudProjectId(incoming.cloudProjectId)
                ?: AntigravityCloudDetector.nonSentinelCloudProjectId(existing.cloudProjectId)
        }
        val resolvedIsCloud = if (existingWasMisclassifiedLocal) false else (existing.isCloud || incoming.isCloud)
        val resolvedBranch = if (!incomingHasNamedProj && !existingHasNamedProj) {
            ""
        } else {
            incoming.branchName.ifBlank {
                existing.branchName.ifBlank {
                    sentConversationRuntime(incoming.cascadeId)?.branchName.orEmpty()
                }
            }
        }
        val resolvedOriginUuid = when {
            preserveStalePeerIdle -> existing.originInstanceUuid
            resolvedIsCloud -> incoming.originInstanceUuid ?: existing.originInstanceUuid
            else -> incoming.originInstanceUuid?.takeIf { it.isNotBlank() } ?: existing.originInstanceUuid
        }
        val resolvedOriginHostName = when {
            preserveStalePeerIdle -> existing.originHostName
            resolvedIsCloud -> "Antigravity"
            else -> incoming.originHostName?.takeIf { it.isNotBlank() } ?: existing.originHostName
        }
        return existing.copy(
            title = resolvedTitle,
            hasResolvedTitle = resolvedHasTitle,
            projectSlug = resolvedProjectSlug,
            workspaceUri = resolvedWorkspaceUri,
            branchName = resolvedBranch,
            status = resolvedStatus,
            stepCount = mergedStepCount,
            currentStepIndex = incoming.currentStepIndex,
            totalSteps = maxOf(existing.totalSteps, incoming.totalSteps),
            updatedAtEpochMs = maxOf(existing.updatedAtEpochMs, incoming.updatedAtEpochMs),
            statusSubtitle = effectiveSubtitle,
            isPinned = resolvedPinned,
            isArchived = resolvedArchived,
            isUnread = effectiveUnread,
            isCloud = resolvedIsCloud,
            cloudProjectId = resolvedCloudProjectId,
            localProjectId = if (resolvedIsCloud) null else (incoming.localProjectId ?: existing.localProjectId),
            originInstanceUuid = resolvedOriginUuid,
            originHostName = resolvedOriginHostName,
            lastUserViewTimeEpochMs = effectiveLastViewed,
            permissionPreset = resolvedPermissionPreset,
            pendingInteractionTitle = when {
                resolvedStatus == CortexStepStatus.WAITING || resolvedStatus == CortexStepStatus.BLOCKED ->
                    effectiveIncoming.pendingInteractionTitle ?: existing.pendingInteractionTitle
                else -> null
            },
            lastMessagePreview = incoming.lastMessagePreview?.takeIf { it.isNotBlank() } ?: existing.lastMessagePreview,
            trajectoryId = incoming.trajectoryId ?: existing.trajectoryId,
            pendingWaitingSteps = when {
                effectiveIncoming.pendingWaitingSteps.isNotEmpty() -> effectiveIncoming.pendingWaitingSteps
                resolvedStatus == CortexStepStatus.WAITING || resolvedStatus == CortexStepStatus.BLOCKED ->
                    existing.pendingWaitingSteps
                else -> emptyList()
            },
            blockedSubagentCount = when {
                effectiveIncoming.pendingWaitingSteps.isNotEmpty() -> effectiveIncoming.blockedSubagentCount
                resolvedStatus == CortexStepStatus.WAITING || resolvedStatus == CortexStepStatus.BLOCKED ->
                    maxOf(effectiveIncoming.blockedSubagentCount, existing.blockedSubagentCount)
                else -> 0
            },
            notFullyIdle = resolvedNotFullyIdle,
            hasActivity = resolvedHasActivity,
            hasRunningSubagents = resolvedHasRunningSubagents,
            backgroundTaskCount = resolvedBackgroundTaskCount,
            hasAuthoritativeAnnotations = existing.hasAuthoritativeAnnotations || incoming.hasAuthoritativeAnnotations,
            hasExplicitStatus = existing.hasExplicitStatus || incoming.hasExplicitStatus,
            hasAuthoritativeActivityState = resolvedHasAuthActivity,
            isMarkedAsUnread = if (!effectiveUnread) {
                false
            } else if (incoming.hasAuthoritativeAnnotations) {
                incoming.isMarkedAsUnread
            } else {
                existing.isMarkedAsUnread || incoming.isMarkedAsUnread
            },
        ).let { merged ->
            approvalSyncCoordinator?.projectSummaryWithTrackedApprovals(
                summary = merged,
                hostId = resolvedOriginUuid,
            ) ?: merged
        }
    }

    public fun markHydrating(cascadeId: String) {
        if (cascadeId.isEmpty()) return
        _state.update { prev ->
            if (cascadeId in prev.hydratingCascadeIds) prev
            else prev.copy(hydratingCascadeIds = prev.hydratingCascadeIds + cascadeId)
        }
    }

    public fun clearHydrating(cascadeId: String) {
        if (cascadeId.isEmpty()) return
        _state.update { prev ->
            if (cascadeId !in prev.hydratingCascadeIds) prev
            else prev.copy(hydratingCascadeIds = prev.hydratingCascadeIds - cascadeId)
        }
    }

    public fun markSettledEmptyTitle(cascadeId: String) {
        if (cascadeId.isEmpty()) return
        _state.update { prev ->
            prev.copy(
                hydratingCascadeIds = prev.hydratingCascadeIds - cascadeId,
                settledEmptyTitleCascadeIds = prev.settledEmptyTitleCascadeIds + cascadeId,
            )
        }
    }

    public fun resetSettledEmptyTitles() {
        _state.update { prev ->
            if (prev.settledEmptyTitleCascadeIds.isEmpty()) prev
            else prev.copy(settledEmptyTitleCascadeIds = emptySet())
        }
    }

    public fun markStepsCached(cascadeIds: Collection<String>) {
        if (cascadeIds.isEmpty()) return
        _state.update { prev ->
            prev.copy(cachedStepCascadeIds = prev.cachedStepCascadeIds + cascadeIds)
        }
    }

    /**
     * Applies step-derived metadata (`title`, `hasResolvedTitle`, `stepCount`) for [cascadeId] and
     * persists the updated host projection shard so future launches render the hydrated title instantly.
     */
    @Throws(Throwable::class)
    public suspend fun applyHydratedStepsMetadata(
        host: RemoteHostInstance?,
        cascadeId: String,
        steps: List<CascadeStep>,
        persist: Boolean = true,
        isCloudHint: Boolean = false,
        defaultProjectSlug: String = "",
        defaultWorkspaceUri: String = "",
        coveredStartIndex: Int? = null,
        coveredEndExclusive: Int? = null,
        isSnapshotComplete: Boolean = false,
    ): Boolean {
        if (cascadeId.isEmpty()) return false
        val derivedTitle = if ((steps.firstOrNull()?.stepIndex ?: 0) == 0) {
            CascadeSummaryTitleResolver.deriveTitleFromSteps(steps)
        } else {
            null
        }
        val derivedPreview = CascadeSummaryTitleResolver.deriveLastMessagePreviewFromSteps(steps)
        val coveredStepCount = CascadeStep.coveredStepExtent(steps)
        val effectiveStart = coveredStartIndex ?: (steps.minOfOrNull { it.stepIndex } ?: 0)
        val effectiveEnd = maxOf(coveredEndExclusive ?: 0, coveredStepCount)
        val existingSummaryBefore = _state.value.summaries.firstOrNull {
            it.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, cascadeId)
        }
        val worker = workerRoutes.value[cascadeId]?.takeUnless { isCloudHint || existingSummaryBefore?.isCloud == true }
        val effectiveHostId = worker?.originInstanceUuid ?: existingSummaryBefore?.originInstanceUuid?.takeIf { it.isNotBlank() }
            ?: if (isCloudHint || existingSummaryBefore?.isCloud == true) "cloud" else host?.instanceId?.takeIf { it.isNotBlank() } ?: "default-host"
        val totalStepHint = maxOf(existingSummaryBefore?.stepCount ?: 0, effectiveEnd)
        val wasTrackedWaitingBefore = approvalSyncCoordinator?.hasPendingApproval(cascadeId = cascadeId, hostId = effectiveHostId) == true
        if (steps.isNotEmpty()) {
            approvalSyncCoordinator?.onStepPageReceived(
                hostId = effectiveHostId,
                cascadeId = cascadeId,
                steps = steps,
                coveredStartIndex = effectiveStart,
                coveredEndExclusive = effectiveEnd,
                totalStepCount = totalStepHint,
                isSnapshotComplete = isSnapshotComplete,
                generation = hostSyncHealthTracker?.currentGeneration(effectiveHostId) ?: 0L,
                source = ApprovalDiscoverySource.BOUNDED_CATCHUP,
            )
        }
        val terminalTurnStatus = CascadeStep.latestTurnTerminalStatus(steps)
        val lastUserIdx = steps.indexOfLast { it.type == CortexStepType.USER_INPUT }
        val turnTail = if (lastUserIdx >= 0) steps.subList(lastUserIdx + 1, steps.size) else steps
        val waitingStep = if (terminalTurnStatus == CortexStepStatus.ERROR || terminalTurnStatus == CortexStepStatus.CANCELLED) {
            null
        } else {
            turnTail.lastOrNull {
                it.status == CortexStepStatus.WAITING || it.status == CortexStepStatus.BLOCKED
            }
        }
        val hydratedWaitingTitle = waitingStep?.let { step ->
            val req = step.effectiveRequestedInteraction
            req?.runCommand?.proposedCommandLine?.takeIf { it.isNotBlank() }
                ?: req?.askQuestion?.question?.takeIf { it.isNotBlank() }
                ?: req?.permission?.let { p ->
                    p.actionDescription?.takeIf { it.isNotBlank() } ?: "${p.action}(${p.target})"
                }
                ?: req?.filePermission?.absolutePathUri?.takeIf { it.isNotBlank() }
                ?: req?.mcpToolName?.takeIf { it.isNotBlank() }
                ?: req?.rawSummary?.takeIf { it.isNotBlank() }
                ?: step.runCommand?.commandLine?.takeIf { it.isNotBlank() }
        }
        val coversKnownTail = isSnapshotComplete || (totalStepHint > 0 && effectiveEnd >= totalStepHint)
        val stillTrackedWaiting = approvalSyncCoordinator?.hasPendingApproval(cascadeId = cascadeId, hostId = effectiveHostId) == true
        val verifiedResolvedBySlice = coversKnownTail || (wasTrackedWaitingBefore && !stillTrackedWaiting)
        if (waitingStep != null) {
            stepConfirmedWaitingCascadeIds.update { it + cascadeId }
        } else if (steps.isNotEmpty() && verifiedResolvedBySlice && !stillTrackedWaiting) {
            clearStepConfirmedWaiting(cascadeId)
        }
        var changed = false
        var touchedSummary: CascadeSummary? = null

        _state.update { prev ->
            val idx = prev.summaries.indexOfFirst {
                it.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, cascadeId)
            }
            val nextHydrating = prev.hydratingCascadeIds - cascadeId
            val nextCached = if (steps.isNotEmpty()) prev.cachedStepCascadeIds + cascadeId else prev.cachedStepCascadeIds
            if (idx < 0) {
                if (steps.isEmpty()) {
                    return@update prev.copy(
                        hydratingCascadeIds = nextHydrating,
                        cachedStepCascadeIds = nextCached,
                    )
                }
                val sentRuntime = sentConversationRuntime(cascadeId)
                val synthWorkspaceUri = sentRuntime?.workspaceUri?.takeIf { it.isNotBlank() } ?: defaultWorkspaceUri
                val resolvedCloud = sentRuntime?.isCloud
                    ?: (isCloudHint || AntigravityCloudDetector.isCloudWorkspaceUri(defaultWorkspaceUri, cascadeId = cascadeId))
                val synthTitle = derivedTitle?.takeIf { it.isNotBlank() } ?: CascadeSummaryTitleResolver.UNTITLED_FALLBACK
                val synthSlug = (sentRuntime?.projectSlug?.takeIf { it.isNotBlank() } ?: defaultProjectSlug)
                    .ifBlank { AntigravityCloudDetector.NO_PROJECT_DISPLAY_NAME }
                val synthBranch = if (AntigravityCloudDetector.isNoProjectSlug(synthSlug)) {
                    ""
                } else {
                    sentRuntime?.branchName?.trim()?.takeIf { it.isNotEmpty() }
                        ?: prev.projects.firstOrNull { proj ->
                            !proj.isNoProject && (
                                proj.id == synthSlug ||
                                    (synthWorkspaceUri.isNotBlank() &&
                                        proj.workspaceUri.trim().trimEnd('/').equals(synthWorkspaceUri.trim().trimEnd('/'), ignoreCase = true))
                                )
                        }?.activeBranch?.trim().orEmpty()
                }
                val synthesized = CascadeSummary(
                    cascadeId = cascadeId,
                    title = synthTitle,
                    projectSlug = synthSlug,
                    workspaceUri = synthWorkspaceUri,
                    branchName = synthBranch,
                    status = CortexStepStatus.DONE,
                    stepCount = coveredStepCount,
                    currentStepIndex = maxOf(1, coveredStepCount),
                    totalSteps = maxOf(1, coveredStepCount),
                    updatedAtEpochMs = steps.lastKnownTimeMs(),
                    statusSubtitle = "$coveredStepCount steps",
                    lastMessagePreview = derivedPreview,
                    isCloud = resolvedCloud,
                    cloudProjectId = if (resolvedCloud) sentRuntime?.cloudProjectId else null,
                    localProjectId = if (resolvedCloud) null else sentRuntime?.localProjectId,
                    originInstanceUuid = if (resolvedCloud) null else sentRuntime?.originInstanceUuid ?: worker?.originInstanceUuid ?: host?.instanceId,
                    originHostName = if (resolvedCloud) "Antigravity" else if (worker != null) worker.originHostName else host?.hostname,
                    hasResolvedTitle = !derivedTitle.isNullOrBlank(),
                )
                changed = true
                touchedSummary = synthesized
                return@update prev.copy(
                    summaries = listOf(synthesized) + prev.summaries,
                    hydratingCascadeIds = nextHydrating,
                    cachedStepCascadeIds = nextCached,
                )
            }
            val original = prev.summaries[idx]
            val current = if (worker != null && !original.isCloud) {
                original.copy(originInstanceUuid = worker.originInstanceUuid, originHostName = worker.originHostName)
            } else original
            val canonicalId = AntigravityCloudDetector.preferCanonicalCascadeId(current.cascadeId, cascadeId)
            val nextStepCount = maxOf(current.stepCount, coveredStepCount)
            val shouldUpdateTitle = current.needsTitleHydration && !derivedTitle.isNullOrBlank()
            val nextStatus = when {
                waitingStep != null || stillTrackedWaiting -> CortexStepStatus.WAITING
                (current.status == CortexStepStatus.WAITING || current.status == CortexStepStatus.BLOCKED) &&
                    steps.isNotEmpty() &&
                    verifiedResolvedBySlice &&
                    !stillTrackedWaiting -> when (terminalTurnStatus) {
                    CortexStepStatus.DONE,
                    CortexStepStatus.ERROR,
                    CortexStepStatus.CANCELLED -> terminalTurnStatus
                    else -> CortexStepStatus.IN_PROGRESS
                }
                else -> current.status
            }
            val nextPendingTitle = when {
                nextStatus == CortexStepStatus.WAITING || nextStatus == CortexStepStatus.BLOCKED ->
                    hydratedWaitingTitle ?: current.pendingInteractionTitle
                else -> null
            }
            val nextPendingWaitingSteps = when {
                nextStatus != CortexStepStatus.WAITING && nextStatus != CortexStepStatus.BLOCKED -> emptyList()
                else -> current.pendingWaitingSteps
            }
            val nextBlockedSubagentCount = when {
                nextStatus != CortexStepStatus.WAITING && nextStatus != CortexStepStatus.BLOCKED -> 0
                else -> current.blockedSubagentCount
            }
            val nextUnread = if (nextStatus == CortexStepStatus.WAITING && activeViewedCascadeId.value != canonicalId) {
                true
            } else {
                current.isUnread
            }
            val nextPreview = derivedPreview?.takeIf { it.isNotBlank() } ?: current.lastMessagePreview
            val updated = if (current != original || shouldUpdateTitle ||
                nextStepCount != current.stepCount ||
                canonicalId != current.cascadeId ||
                nextStatus != current.status ||
                nextPendingTitle != current.pendingInteractionTitle ||
                nextPendingWaitingSteps != current.pendingWaitingSteps ||
                nextBlockedSubagentCount != current.blockedSubagentCount ||
                nextUnread != current.isUnread ||
                nextPreview != current.lastMessagePreview
            ) {
                changed = true
                if (waitingStep != null && canonicalId != cascadeId) {
                    stepConfirmedWaitingCascadeIds.update { it + canonicalId }
                }
                current.copy(
                    cascadeId = canonicalId,
                    title = if (shouldUpdateTitle) derivedTitle!! else current.title,
                    hasResolvedTitle = if (shouldUpdateTitle) true else current.hasResolvedTitle,
                    status = nextStatus,
                    stepCount = nextStepCount,
                    currentStepIndex = maxOf(1, nextStepCount),
                    totalSteps = maxOf(current.totalSteps, nextStepCount),
                    isUnread = nextUnread,
                    pendingInteractionTitle = nextPendingTitle,
                    lastMessagePreview = nextPreview,
                    pendingWaitingSteps = nextPendingWaitingSteps,
                    blockedSubagentCount = nextBlockedSubagentCount,
                    statusSubtitle = JsonStepAndSummaryDecoder.buildLiveStatusSubtitle(
                        status = nextStatus,
                        stepCount = nextStepCount,
                        isUnread = nextUnread,
                    ),
                )
            } else {
                current
            }
            touchedSummary = updated
            val nextSummaries = if (changed) {
                prev.summaries.toMutableList().apply { this[idx] = updated }
            } else {
                prev.summaries
            }
            val nextSettled = when {
                updated.hasResolvedTitle -> prev.settledEmptyTitleCascadeIds - cascadeId
                current.needsTitleHydration -> prev.settledEmptyTitleCascadeIds + cascadeId
                else -> prev.settledEmptyTitleCascadeIds
            }
            prev.copy(
                summaries = nextSummaries,
                hydratingCascadeIds = nextHydrating,
                settledEmptyTitleCascadeIds = nextSettled,
                cachedStepCascadeIds = nextCached,
            )
        }

        val summary = touchedSummary
        if (persist && changed && host != null && summary != null) {
            val hostKey = HostProjectionKey.compute(
                isCloud = summary.isCloud,
                instanceId = summary.originInstanceUuid,
                hostname = summary.originHostName,
                fallbackHostId = host.instanceId,
                fallbackHostName = host.hostname,
            )
            val snapshot = _state.value
            persistShards(
                host = host,
                summaries = snapshot.summaries,
                projects = snapshot.projects,
                refreshedHostKeys = setOf(hostKey),
            )
        }
        return changed
    }

    /**
     * Immediately reconciles live conversation `status`, `stepCount`, `statusSubtitle`, and
     * derived `title` from real-time `StreamAgentStateUpdates` frames or fetched steps.
     * Returns `true` when the conversation is actively running (`IN_PROGRESS` or `PENDING`).
     */
    public fun reconcileLiveRunStatus(
        cascadeId: String,
        steps: List<CascadeStep>,
        runStatus: String? = null,
        totalLengthHint: Int? = null,
        isCloudHint: Boolean = false,
        defaultProjectSlug: String = "",
        defaultWorkspaceUri: String = "",
        withinOptimisticSendWindow: Boolean = false,
        pendingWaitingSteps: List<CascadeStep> = emptyList(),
        hasWaitingStepsUpdate: Boolean = false,
        ignoringOptimisticStepIndices: Set<Int> = emptySet(),
    ): Boolean {
        if (cascadeId.isEmpty()) return false
        val terminalTurnStatus = CascadeStep.latestTurnTerminalStatus(steps)
        val lastUserIdx = steps.indexOfLast { it.type == CortexStepType.USER_INPUT }
        val activeMainWaitings = if (terminalTurnStatus == CortexStepStatus.ERROR || terminalTurnStatus == CortexStepStatus.CANCELLED) {
            emptyList()
        } else {
            CascadeStep.activeMainWaitingSteps(steps, ignoringOptimisticStepIndices)
        }
        val waitingStep = activeMainWaitings.lastOrNull()
        val extraWaitingSteps = pendingWaitingSteps.filter { ws ->
            ws.isWaitingForUser &&
                !CascadeStep.isResolvedOrSupersededMainWaitingStep(ws, steps, ignoringOptimisticStepIndices)
        }
        val hasActiveTrailingStep = CascadeStep.hasActiveTrailingStep(steps)
        val hasFreshActiveTrailingStep = CascadeStep.hasFreshActiveTrailingStep(steps, nowEpochMs = currentTimeMillis())
        val upperRun = runStatus?.uppercase().orEmpty()
        val parsedRunStatus: CortexStepStatus? = when {
            upperRun.contains("WAITING") || upperRun.contains("BLOCKED") -> CortexStepStatus.WAITING
            upperRun.contains("RUNNING") || upperRun.contains("IN_PROGRESS") || upperRun.contains("PENDING") -> CortexStepStatus.IN_PROGRESS
            upperRun.contains("ERROR") || upperRun.contains("FAIL") -> CortexStepStatus.ERROR
            upperRun.contains("CANCEL") -> CortexStepStatus.CANCELLED
            upperRun.contains("IDLE") || upperRun.contains("DONE") || upperRun.contains("COMPLETED") -> CortexStepStatus.DONE
            else -> null
        }

        val endsWithPendingUserTurn = lastUserIdx >= 0 && terminalTurnStatus == null
        val isAuthoritativeTerminalRunStatus = parsedRunStatus == CortexStepStatus.DONE ||
            parsedRunStatus == CortexStepStatus.ERROR ||
            parsedRunStatus == CortexStepStatus.CANCELLED

        val resolvedStatus = when {
            terminalTurnStatus == CortexStepStatus.ERROR -> CortexStepStatus.ERROR
            terminalTurnStatus == CortexStepStatus.CANCELLED -> CortexStepStatus.CANCELLED
            waitingStep != null || extraWaitingSteps.isNotEmpty() -> CortexStepStatus.WAITING
            withinOptimisticSendWindow && endsWithPendingUserTurn && parsedRunStatus == CortexStepStatus.DONE ->
                CortexStepStatus.IN_PROGRESS
            isAuthoritativeTerminalRunStatus -> parsedRunStatus
            parsedRunStatus != null -> parsedRunStatus
            terminalTurnStatus == CortexStepStatus.DONE -> CortexStepStatus.DONE
            withinOptimisticSendWindow && endsWithPendingUserTurn -> CortexStepStatus.IN_PROGRESS
            hasActiveTrailingStep -> null // Resolved below using existing summary authority & staleness guard
            endsWithPendingUserTurn -> null
            steps.isNotEmpty() -> CortexStepStatus.DONE
            else -> null
        }
        if (waitingStep != null) {
            stepConfirmedWaitingCascadeIds.update { it + cascadeId }
        } else if (steps.isNotEmpty() || isAuthoritativeTerminalRunStatus) {
            clearStepConfirmedWaiting(cascadeId)
        }
        val derivedTitle = if (steps.isNotEmpty()) CascadeSummaryTitleResolver.deriveTitleFromSteps(steps) else null

        var isRunning = resolvedStatus == CortexStepStatus.IN_PROGRESS || resolvedStatus == CortexStepStatus.PENDING
        var committedTransition: SummaryStatusTransition? = null
        _state.update { prev ->
            val idx = prev.summaries.indexOfFirst {
                it.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, cascadeId)
            }
            if (idx < 0) {
                if (steps.isEmpty() && resolvedStatus == null) {
                    committedTransition = null
                    return@update prev
                }
                val effectiveCount = maxOf(steps.size, totalLengthHint ?: 0)
                val nextStatus = resolvedStatus
                    ?: if (hasFreshActiveTrailingStep || withinOptimisticSendWindow) {
                        CortexStepStatus.IN_PROGRESS
                    } else {
                        CortexStepStatus.DONE
                    }
                isRunning = nextStatus == CortexStepStatus.IN_PROGRESS || nextStatus == CortexStepStatus.PENDING
                // A conversation this device just created knows its own runtime; the caller's
                // hints can come from stale global selection.
                val sentRuntime = sentConversationRuntime(cascadeId)
                val synthWorkspaceUri = sentRuntime?.workspaceUri?.takeIf { it.isNotBlank() } ?: defaultWorkspaceUri
                val resolvedCloud = sentRuntime?.isCloud
                    ?: (isCloudHint || AntigravityCloudDetector.isCloudWorkspaceUri(defaultWorkspaceUri, cascadeId = cascadeId))
                val synthTitle = derivedTitle?.takeIf { it.isNotBlank() } ?: CascadeSummaryTitleResolver.PLACEHOLDER_TITLE
                val synthSlug = (sentRuntime?.projectSlug?.takeIf { it.isNotBlank() } ?: defaultProjectSlug)
                    .ifBlank { AntigravityCloudDetector.NO_PROJECT_DISPLAY_NAME }
                val synthBranch = if (AntigravityCloudDetector.isNoProjectSlug(synthSlug)) {
                    ""
                } else {
                    sentRuntime?.branchName?.trim()?.takeIf { it.isNotEmpty() }
                        ?: prev.projects.firstOrNull { proj ->
                            !proj.isNoProject && (
                                proj.id == synthSlug ||
                                    (synthWorkspaceUri.isNotBlank() &&
                                        proj.workspaceUri.trim().trimEnd('/').equals(synthWorkspaceUri.trim().trimEnd('/'), ignoreCase = true))
                                )
                        }?.activeBranch?.trim().orEmpty()
                }
                val effectiveWaitingList = buildList {
                    addAll(activeMainWaitings)
                    addAll(extraWaitingSteps)
                }.distinctBy { it.waitingInteractionKey }
                val synthesized = CascadeSummary(
                    cascadeId = cascadeId,
                    title = synthTitle,
                    projectSlug = synthSlug,
                    workspaceUri = synthWorkspaceUri,
                    branchName = synthBranch,
                    status = nextStatus,
                    stepCount = effectiveCount,
                    currentStepIndex = maxOf(1, effectiveCount),
                    totalSteps = maxOf(1, effectiveCount),
                    updatedAtEpochMs = steps.lastKnownTimeMs(),
                    statusSubtitle = JsonStepAndSummaryDecoder.buildLiveStatusSubtitle(
                        status = nextStatus,
                        stepCount = effectiveCount,
                        isUnread = false,
                    ),
                    pendingInteractionTitle = effectiveWaitingList.lastOrNull()?.let { WaitingInteractionPreviewFormatter.formatPreview(it) },
                    isCloud = resolvedCloud,
                    cloudProjectId = if (resolvedCloud) sentRuntime?.cloudProjectId else null,
                    localProjectId = if (resolvedCloud) null else sentRuntime?.localProjectId,
                    originInstanceUuid = sentRuntime?.originInstanceUuid,
                    originHostName = if (resolvedCloud) "Antigravity" else null,
                    hasResolvedTitle = !derivedTitle.isNullOrBlank(),
                    pendingWaitingSteps = effectiveWaitingList,
                    blockedSubagentCount = effectiveWaitingList.count { it.isSubagentWaitingStep },
                )
                committedTransition = SummaryStatusTransition(previous = null, updated = synthesized)
                return@update prev.copy(
                    summaries = listOf(synthesized) + prev.summaries,
                    cachedStepCascadeIds = if (steps.isNotEmpty()) prev.cachedStepCascadeIds + cascadeId else prev.cachedStepCascadeIds,
                )
            }
            val current = prev.summaries[idx]
            val canonicalId = AntigravityCloudDetector.preferCanonicalCascadeId(current.cascadeId, cascadeId)
            val retainedSubagentWaitings = if (hasWaitingStepsUpdate) {
                extraWaitingSteps
            } else {
                val merged = linkedMapOf<String, CascadeStep>()
                for (ws in current.pendingWaitingSteps) {
                    if (ws.isSubagentWaitingStep && ws.isWaitingForUser) {
                        merged[ws.waitingInteractionKey] = ws
                    }
                }
                for (ws in extraWaitingSteps) {
                    merged[ws.waitingInteractionKey] = ws
                }
                merged.values.toList()
            }
            val effectiveWaitingList = buildList {
                addAll(activeMainWaitings)
                addAll(retainedSubagentWaitings)
            }.distinctBy { it.waitingInteractionKey }
            val currentIsSettledIdle = current.status == CortexStepStatus.DONE ||
                current.status == CortexStepStatus.UNSPECIFIED ||
                current.status == CortexStepStatus.ERROR ||
                current.status == CortexStepStatus.CANCELLED
            val nextStatus = when {
                terminalTurnStatus == CortexStepStatus.ERROR -> CortexStepStatus.ERROR
                terminalTurnStatus == CortexStepStatus.CANCELLED -> CortexStepStatus.CANCELLED
                effectiveWaitingList.isNotEmpty() -> CortexStepStatus.WAITING
                current.status == CortexStepStatus.CANCELLED &&
                    (resolvedStatus == CortexStepStatus.DONE || resolvedStatus == CortexStepStatus.UNSPECIFIED) &&
                    terminalTurnStatus != CortexStepStatus.DONE &&
                    !withinOptimisticSendWindow -> CortexStepStatus.CANCELLED
                resolvedStatus != null -> resolvedStatus
                hasActiveTrailingStep -> {
                    if (!currentIsSettledIdle || withinOptimisticSendWindow || hasFreshActiveTrailingStep) {
                        CortexStepStatus.IN_PROGRESS
                    } else {
                        current.status
                    }
                }
                endsWithPendingUserTurn && (current.status == CortexStepStatus.IN_PROGRESS || current.status == CortexStepStatus.PENDING) ->
                    CortexStepStatus.IN_PROGRESS
                else -> current.status
            }
            isRunning = nextStatus == CortexStepStatus.IN_PROGRESS || nextStatus == CortexStepStatus.PENDING
            val nextStepCount = maxOf(current.stepCount, maxOf(steps.size, totalLengthHint ?: 0))
            val shouldUpdateTitle = current.needsTitleHydration && !derivedTitle.isNullOrBlank()
            val primaryWaiting = effectiveWaitingList.lastOrNull()
            val pendingTitle = primaryWaiting?.let { WaitingInteractionPreviewFormatter.formatPreview(it) }
                ?: if (nextStatus == CortexStepStatus.WAITING) current.pendingInteractionTitle else null

            val nextIsTerminalErrorOrCancel = nextStatus == CortexStepStatus.ERROR || nextStatus == CortexStepStatus.CANCELLED
            val nextNotFullyIdle = if (nextIsTerminalErrorOrCancel) false else current.notFullyIdle
            val nextHasActivity = if (nextIsTerminalErrorOrCancel) false else current.hasActivity
            val nextHasRunningSubagents = if (nextIsTerminalErrorOrCancel) false else current.hasRunningSubagents
            val nextBackgroundTaskCount = if (nextIsTerminalErrorOrCancel) 0 else current.backgroundTaskCount
            val nextSubtitle = JsonStepAndSummaryDecoder.buildLiveStatusSubtitle(
                status = nextStatus,
                stepCount = nextStepCount,
                isUnread = current.isUnread,
                isBackgroundWorking = (nextStatus == CortexStepStatus.DONE || nextStatus == CortexStepStatus.UNSPECIFIED) &&
                    !nextHasRunningSubagents &&
                    (nextNotFullyIdle || nextBackgroundTaskCount > 0),
                backgroundTaskCount = nextBackgroundTaskCount,
                hasRunningSubagents = nextHasRunningSubagents,
            )
            val nextBlockedSubagentCount = effectiveWaitingList.count { it.isSubagentWaitingStep }
            val shouldSettleEmptyTitle = steps.isNotEmpty() &&
                !isRunning &&
                current.needsTitleHydration &&
                !shouldUpdateTitle &&
                cascadeId !in prev.settledEmptyTitleCascadeIds
            if (nextStatus == current.status &&
                nextStepCount == current.stepCount &&
                !shouldUpdateTitle &&
                !shouldSettleEmptyTitle &&
                canonicalId == current.cascadeId &&
                pendingTitle == current.pendingInteractionTitle &&
                nextSubtitle == current.statusSubtitle &&
                effectiveWaitingList == current.pendingWaitingSteps &&
                nextBlockedSubagentCount == current.blockedSubagentCount &&
                nextNotFullyIdle == current.notFullyIdle &&
                nextHasActivity == current.hasActivity &&
                nextHasRunningSubagents == current.hasRunningSubagents &&
                nextBackgroundTaskCount == current.backgroundTaskCount
            ) {
                committedTransition = null
                return@update prev
            }
            val updated = current.copy(
                cascadeId = canonicalId,
                title = if (shouldUpdateTitle) derivedTitle!! else current.title,
                hasResolvedTitle = if (shouldUpdateTitle) true else current.hasResolvedTitle,
                status = nextStatus,
                stepCount = nextStepCount,
                currentStepIndex = maxOf(1, nextStepCount),
                totalSteps = maxOf(current.totalSteps, nextStepCount),
                statusSubtitle = nextSubtitle,
                pendingInteractionTitle = pendingTitle,
                pendingWaitingSteps = effectiveWaitingList,
                blockedSubagentCount = nextBlockedSubagentCount,
                notFullyIdle = nextNotFullyIdle,
                hasActivity = nextHasActivity,
                hasRunningSubagents = nextHasRunningSubagents,
                backgroundTaskCount = nextBackgroundTaskCount,
            )
            val waitingKeysChanged = updated.pendingWaitingSteps.map { it.waitingInteractionKey } !=
                current.pendingWaitingSteps.map { it.waitingInteractionKey }
            committedTransition = if (current.status != updated.status || waitingKeysChanged) {
                SummaryStatusTransition(previous = current, updated = updated)
            } else {
                null
            }
            val nextList = prev.summaries.toMutableList().apply { this[idx] = updated }
            val nextSettled = when {
                updated.hasResolvedTitle -> prev.settledEmptyTitleCascadeIds - cascadeId
                shouldSettleEmptyTitle -> prev.settledEmptyTitleCascadeIds + cascadeId
                else -> prev.settledEmptyTitleCascadeIds
            }
            prev.copy(
                summaries = nextList,
                hydratingCascadeIds = if (updated.hasResolvedTitle || shouldSettleEmptyTitle) {
                    prev.hydratingCascadeIds - cascadeId
                } else {
                    prev.hydratingCascadeIds
                },
                settledEmptyTitleCascadeIds = nextSettled,
                cachedStepCascadeIds = if (steps.isNotEmpty()) prev.cachedStepCascadeIds + cascadeId else prev.cachedStepCascadeIds,
            )
        }
        committedTransition?.let { transition ->
            onSummaryTransitions?.invoke(listOf(transition), false)
        }
        return isRunning
    }

    public fun upsertSummary(summary: CascadeSummary) {
        recordObservedCloudIds(listOf(summary))
        if (summary.cascadeId.startsWith("cas-") ||
            summary.cascadeId.startsWith("cascade-new-") ||
            summary.status == CortexStepStatus.IN_PROGRESS ||
            summary.status == CortexStepStatus.PENDING
        ) {
            protectSummaryTemporarily(summary.cascadeId)
        }
        _state.update { prev ->
            val byId = prev.summaries.associateBy { it.cascadeId }.toMutableMap()
            byId[summary.cascadeId] = summary
            val sorted = byId.values.sortedWith(
                compareByDescending<CascadeSummary> { it.updatedAtEpochMs }.thenBy { it.cascadeId }
            )
            prev.copy(summaries = sorted)
        }
    }

    /**
     * What a send on this device knew about a conversation it just created: runtime, workspace,
     * project and host.
     *
     * A client can keep a brand-new draft on its own side only (iOS does), so when StartCascade
     * hands back the server id there may be no summary here yet. Until the server's summary
     * arrives, code that finds no summary falls back to global selection (host scope, selected
     * project), which can be stale, for example a Cloud scope picked earlier, and would turn a new
     * local chat into a Cloud one. Those fallbacks ask this first.
     */
    public data class SentConversationRuntime(
        val isCloud: Boolean,
        val workspaceUri: String,
        val projectSlug: String,
        val branchName: String = "",
        val cloudProjectId: String? = null,
        val localProjectId: String? = null,
        val originInstanceUuid: String? = null,
    )

    public fun syncProjectBranchMetadataFromSnapshot(
        snapshot: RepoBranchesSnapshot,
        instanceUuid: String? = null,
    ) {
        val currentBranch = snapshot.currentBranchName?.trim()?.takeIf { it.isNotEmpty() } ?: return
        val targetUri = AntigravityCloudDetector.normalizeWorkspaceUri(snapshot.repoUri, isCloud = false).lowercase()
        val orderedBranchNames = snapshot.orderedBranches(defaultBranchHint = currentBranch).map { it.name }
        _state.update { prev ->
            var changed = false
            val nextWorkspaces = prev.workspaces.map { ws ->
                if (ws.isCloud) return@map ws
                val wsUri = AntigravityCloudDetector.normalizeWorkspaceUri(ws.workspaceUri, isCloud = false).lowercase()
                val hostMatches = instanceUuid.isNullOrBlank() ||
                    ws.originInstanceUuid.isNullOrBlank() ||
                    ws.originInstanceUuid.equals(instanceUuid, ignoreCase = true)
                if (wsUri == targetUri && hostMatches) {
                    val nextWorktrees = if (orderedBranchNames.isNotEmpty()) orderedBranchNames else ws.worktrees
                    if (ws.activeBranch != currentBranch || ws.worktrees != nextWorktrees) {
                        changed = true
                        ws.copy(activeBranch = currentBranch, worktrees = nextWorktrees)
                    } else ws
                } else ws
            }
            val nextProjects = prev.projects.map { proj ->
                if (proj.runtime == ProjectRuntimeTarget.CLOUD || proj.isNoProject) return@map proj
                val projUri = AntigravityCloudDetector.normalizeWorkspaceUri(proj.workspaceUri, isCloud = false).lowercase()
                val hostMatches = instanceUuid.isNullOrBlank() ||
                    proj.originInstanceUuid.isNullOrBlank() ||
                    proj.originInstanceUuid.equals(instanceUuid, ignoreCase = true)
                if (projUri == targetUri && hostMatches) {
                    val nextWorktrees = if (orderedBranchNames.isNotEmpty()) orderedBranchNames else proj.worktrees
                    if (proj.activeBranch != currentBranch || proj.worktrees != nextWorktrees) {
                        changed = true
                        proj.copy(activeBranch = currentBranch, worktrees = nextWorktrees)
                    } else proj
                } else proj
            }
            if (!changed) prev else prev.copy(workspaces = nextWorkspaces, projects = nextProjects)
        }
    }

    public fun rememberSentConversationRuntime(cascadeId: String, runtime: SentConversationRuntime) {
        if (cascadeId.isBlank()) return
        sentConversationRuntimes.update { prev ->
            val trimmed = if (prev.size >= MAX_SENT_CONVERSATION_RUNTIMES && cascadeId !in prev) {
                prev - prev.keys.first()
            } else {
                prev
            }
            (trimmed - cascadeId) + (cascadeId to runtime)
        }
    }

    public fun sentConversationRuntime(cascadeId: String): SentConversationRuntime? {
        if (cascadeId.isBlank()) return null
        val known = sentConversationRuntimes.value
        known[cascadeId]?.let { return it }
        return known.entries.firstOrNull { (id, _) ->
            AntigravityCloudDetector.matchesCascadeIdentifier(id, cascadeId)
        }?.value
    }

    public fun replaceCascadeId(oldId: String, newId: String) {
        if (oldId == newId || newId.isEmpty()) return
        val expiry = currentTimeMillis() + 120_000L
        protectedSummaryExpiryMs.update { prev ->
            (prev - oldId) + (newId to maxOf(prev[newId] ?: 0L, expiry))
        }
        pendingPinOverrides.update { prev ->
            val existingOverride = prev[oldId] ?: return@update prev
            (prev - oldId) + (newId to existingOverride)
        }
        pendingUnreadOverrides.update { prev ->
            val existingOverride = prev[oldId] ?: return@update prev
            (prev - oldId) + (newId to existingOverride)
        }
        _state.update { prev ->
            val oldSummary = prev.summaries.firstOrNull { it.cascadeId == oldId }
            val existingNew = prev.summaries.firstOrNull {
                it.cascadeId == newId || AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, newId)
            }
            val next = if (oldSummary != null && existingNew != null) {
                val mergedNew = mergeIncomingSummary(
                    existing = oldSummary.copy(cascadeId = existingNew.cascadeId),
                    incoming = existingNew,
                )
                prev.summaries.mapNotNull { s ->
                    when {
                        s.cascadeId == oldId -> null
                        s.cascadeId == existingNew.cascadeId -> mergedNew
                        else -> s
                    }
                }
            } else {
                prev.summaries.map { s ->
                    if (s.cascadeId == oldId) s.copy(cascadeId = newId) else s
                }.distinctBy { it.cascadeId }
            }
            val nextCached = if (oldId in prev.cachedStepCascadeIds) {
                (prev.cachedStepCascadeIds - oldId) + newId
            } else {
                prev.cachedStepCascadeIds
            }
            prev.copy(
                summaries = next,
                cachedStepCascadeIds = nextCached,
            )
        }
    }

    public fun removeSummary(cascadeId: String) {
        val target = cascadeId.trim()
        if (target.isEmpty()) return
        val matchingIds = _state.value.summaries
            .filter { it.cascadeId == target || AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, target) }
            .map { it.cascadeId }
            .toSet() + target
        protectedSummaryExpiryMs.update { it - matchingIds }
        matchingIds.forEach {
            clearPendingPinOverride(it)
            clearPendingArchiveOverride(it)
            clearPendingUnreadOverride(it)
            clearPendingMarkRead(it)
            clearConfirmedReadGuard(it)
        }
        _state.update { prev ->
            prev.copy(
                summaries = prev.summaries.filterNot { it.cascadeId in matchingIds },
                hydratingCascadeIds = prev.hydratingCascadeIds - matchingIds,
                settledEmptyTitleCascadeIds = prev.settledEmptyTitleCascadeIds - matchingIds,
                cachedStepCascadeIds = prev.cachedStepCascadeIds - matchingIds,
            )
        }
    }

    public fun seedFixtureData(
        workspaces: List<WorkspaceInfo>,
        projects: List<ProjectWorkspace>,
        summaries: List<CascadeSummary>,
    ) {
        _state.update {
            it.copy(
                workspaces = workspaces,
                projects = projects,
                summaries = summaries,
                isRefreshing = false,
                isStreamHealthy = true,
                lastSyncedAtEpochMs = currentTimeMillis(),
                errorText = null,
            )
        }
    }

    /**
     * Records a server-confirmed `lastUserViewTime` after a remote read/view write succeeds.
     * Local optimistic mark-read mutators intentionally leave `lastUserViewTimeEpochMs` untouched
     * so unconfirmed client clocks never mask server-authoritative view state on subsequent syncs.
     */
    public fun confirmServerViewedTime(cascadeId: String, viewedAtEpochMs: Long) {
        if (cascadeId.isBlank() || viewedAtEpochMs <= 0L) return
        confirmServerViewedTimes(mapOf(cascadeId to viewedAtEpochMs))
    }

    public fun confirmServerViewedTimes(viewedAtByCascadeId: Map<String, Long>) {
        if (viewedAtByCascadeId.isEmpty()) return
        val nowMs = clockMsProvider()
        val currentSummaries = _state.value.summaries
        val pendingById = pendingMarkReadRecords.value
        val existingGuards = confirmedReadGuards.value
        for ((rawCid, confirmedMs) in viewedAtByCascadeId) {
            if (rawCid.isBlank() || confirmedMs <= 0L) continue
            val matchedSummary = currentSummaries.firstOrNull {
                it.cascadeId == rawCid || AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, rawCid)
            }
            val canonicalId = matchedSummary?.cascadeId ?: rawCid
            val priorPending = pendingById[canonicalId]
                ?: pendingById.entries.firstOrNull { (k, _) ->
                    AntigravityCloudDetector.matchesCascadeIdentifier(k, canonicalId)
                }?.value
            val priorGuard = existingGuards[canonicalId]
                ?: existingGuards.entries.firstOrNull { (k, _) ->
                    AntigravityCloudDetector.matchesCascadeIdentifier(k, canonicalId)
                }?.value
            val baselineUpdatedAt = maxOf(
                matchedSummary?.updatedAtEpochMs ?: 0L,
                priorPending?.baselineUpdatedAtEpochMs ?: 0L,
                priorGuard?.baselineUpdatedAtEpochMs ?: 0L,
            )
            val baselineStepCount = maxOf(
                matchedSummary?.stepCount ?: 0,
                priorPending?.baselineStepCount ?: 0,
                priorGuard?.baselineStepCount ?: 0,
            )
            recordConfirmedReadGuard(
                ConfirmedReadGuard(
                    cascadeId = canonicalId,
                    confirmedViewedAtEpochMs = maxOf(confirmedMs, priorGuard?.confirmedViewedAtEpochMs ?: 0L),
                    confirmedWallClockMs = maxOf(nowMs, priorGuard?.confirmedWallClockMs ?: 0L),
                    baselineUpdatedAtEpochMs = baselineUpdatedAt,
                    baselineStepCount = baselineStepCount,
                    initialServerMarkedAsUnread = (matchedSummary?.isMarkedAsUnread == true) ||
                        (priorGuard?.initialServerMarkedAsUnread == true),
                ),
            )
        }
        _state.update { prev ->
            var mutated = false
            val updated = prev.summaries.map { summary ->
                val confirmedMs = viewedAtByCascadeId[summary.cascadeId]
                    ?: viewedAtByCascadeId.entries.firstOrNull { (cid, _) ->
                        AntigravityCloudDetector.matchesCascadeIdentifier(summary.cascadeId, cid)
                    }?.value
                if (confirmedMs == null || confirmedMs <= 0L) {
                    summary
                } else {
                    val nextViewed = maxOf(summary.lastUserViewTimeEpochMs ?: 0L, confirmedMs)
                    if (nextViewed == summary.lastUserViewTimeEpochMs && !summary.isUnread && !summary.isMarkedAsUnread) {
                        summary
                    } else {
                        mutated = true
                        summary.copy(
                            lastUserViewTimeEpochMs = nextViewed,
                            isUnread = false,
                            isMarkedAsUnread = false,
                        )
                    }
                }
            }
            if (mutated) prev.copy(summaries = updated) else prev
        }
    }

    public fun markAllRead() {
        val currentSummaries = _state.value.summaries
        val expiry = currentTimeMillis() + 45_000L
        val readOverrides = buildMap {
            for (summary in currentSummaries) {
                if (summary.isUnread && summary.cascadeId.isNotBlank()) {
                    put(
                        summary.cascadeId,
                        PendingUnreadOverride(
                            isUnread = false,
                            expiresAtEpochMs = expiry,
                            baselineUpdatedAtEpochMs = summary.updatedAtEpochMs,
                            baselineStepCount = summary.stepCount,
                        ),
                    )
                }
            }
        }
        pendingUnreadOverrides.value = readOverrides
        _state.update { prev ->
            prev.copy(
                summaries = prev.summaries.map { summary ->
                    summary.copy(
                        isUnread = false,
                        statusSubtitle = JsonStepAndSummaryDecoder.buildLiveStatusSubtitle(
                            status = summary.status,
                            stepCount = summary.stepCount,
                            isUnread = false,
                            isBackgroundWorking = summary.isBackgroundWorking,
                            backgroundTaskCount = summary.backgroundTaskCount,
                            hasRunningSubagents = summary.hasRunningSubagents,
                        ),
                    )
                },
            )
        }
    }

    /**
     * Atomically sets `isUnread` across a specific subset of [cascadeIds] while preserving
     * per-conversation `pendingUnreadOverrides` so concurrent summary push frames never bounce
     * rows back before the remote batch write settles.
     */
    public fun setUnreadBatch(
        cascadeIds: Collection<String>,
        isUnread: Boolean,
        recordOverride: Boolean = true,
    ) {
        val cleanIds = cascadeIds.map { it.trim() }.filterTo(LinkedHashSet()) { it.isNotEmpty() }
        if (cleanIds.isEmpty()) return
        // One that still waits to be sent (or a prior confirmed read guard) would turn the rows read again.
        if (isUnread) {
            cleanIds.forEach { cid ->
                clearPendingMarkRead(cid)
                clearConfirmedReadGuard(cid)
            }
        }
        if (recordOverride) {
            for (cid in cleanIds) {
                recordPendingUnreadOverride(cascadeId = cid, isUnread = isUnread)
            }
        }
        _state.update { prev ->
            prev.copy(
                summaries = prev.summaries.map { summary ->
                    val matches = summary.cascadeId in cleanIds ||
                        cleanIds.any { AntigravityCloudDetector.matchesCascadeIdentifier(summary.cascadeId, it) }
                    if (!matches) {
                        summary
                    } else {
                        summary.copy(
                            isUnread = isUnread,
                            isMarkedAsUnread = if (isUnread) true else summary.isMarkedAsUnread,
                            hasAuthoritativeAnnotations = true,
                            statusSubtitle = JsonStepAndSummaryDecoder.buildLiveStatusSubtitle(
                                status = summary.status,
                                stepCount = summary.stepCount,
                                isUnread = isUnread,
                                isBackgroundWorking = summary.isBackgroundWorking,
                                backgroundTaskCount = summary.backgroundTaskCount,
                                hasRunningSubagents = summary.hasRunningSubagents,
                            ),
                        )
                    }
                },
            )
        }
    }

    public fun setPinned(
        cascadeId: String,
        isPinned: Boolean,
        recordOverride: Boolean = true,
    ) {
        if (cascadeId.isBlank()) return
        if (recordOverride) {
            recordPendingPinOverride(cascadeId = cascadeId, isPinned = isPinned)
        }
        _state.update { prev ->
            prev.copy(
                summaries = prev.summaries.map { summary ->
                    if (summary.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier(summary.cascadeId, cascadeId)) {
                        summary.copy(isPinned = isPinned, hasAuthoritativeAnnotations = true)
                    } else {
                        summary
                    }
                },
            )
        }
    }

    public fun togglePinned(cascadeId: String) {
        var toggledValue: Boolean? = null
        _state.update { prev ->
            prev.copy(
                summaries = prev.summaries.map { summary ->
                    if (summary.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier(summary.cascadeId, cascadeId)) {
                        val next = !summary.isPinned
                        toggledValue = next
                        summary.copy(isPinned = next, hasAuthoritativeAnnotations = true)
                    } else {
                        summary
                    }
                },
            )
        }
        toggledValue?.let { recordPendingPinOverride(cascadeId = cascadeId, isPinned = it) }
    }

    public fun setPermissionPreset(cascadeId: String, preset: AgentPermissionPreset?) {
        if (cascadeId.isBlank()) return
        val normalized = preset?.takeUnless { it == AgentPermissionPreset.INHERIT_GLOBAL }
        _state.update { prev ->
            prev.copy(
                summaries = prev.summaries.map { summary ->
                    if (summary.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier(summary.cascadeId, cascadeId)) {
                        summary.copy(permissionPreset = normalized, hasAuthoritativeAnnotations = true)
                    } else {
                        summary
                    }
                },
            )
        }
    }

    public fun setUnread(
        cascadeId: String,
        isUnread: Boolean,
        recordOverride: Boolean = true,
    ) {
        if (cascadeId.isBlank()) return
        // One that still waits to be sent (or a prior confirmed read guard) would turn the row read again.
        if (isUnread) {
            clearPendingMarkRead(cascadeId)
            clearConfirmedReadGuard(cascadeId)
        }
        if (recordOverride) {
            recordPendingUnreadOverride(cascadeId = cascadeId, isUnread = isUnread)
        }
        _state.update { prev ->
            prev.copy(
                summaries = prev.summaries.map { summary ->
                    if (summary.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier(summary.cascadeId, cascadeId)) {
                        summary.copy(
                            isUnread = isUnread,
                            isMarkedAsUnread = if (isUnread) true else summary.isMarkedAsUnread,
                            statusSubtitle = JsonStepAndSummaryDecoder.buildLiveStatusSubtitle(
                                status = summary.status,
                                stepCount = summary.stepCount,
                                isUnread = isUnread,
                            ),
                        )
                    } else {
                        summary
                    }
                },
            )
        }
    }

    public fun toggleUnread(cascadeId: String) {
        val current = _state.value.summaries.firstOrNull {
            it.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, cascadeId)
        } ?: return
        setUnread(cascadeId = cascadeId, isUnread = !current.isUnread, recordOverride = true)
    }

    public fun renameConversation(cascadeId: String, newTitle: String) {
        val trimmed = newTitle.trim()
        if (cascadeId.isBlank() || trimmed.isEmpty()) return
        _state.update { prev ->
            prev.copy(
                summaries = prev.summaries.map { summary ->
                    if (summary.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier(summary.cascadeId, cascadeId)) {
                        summary.copy(title = trimmed, hasResolvedTitle = true)
                    } else {
                        summary
                    }
                },
            )
        }
    }

    public fun setArchived(cascadeId: String, isArchived: Boolean, recordOverride: Boolean = false) {
        if (isArchived) {
            clearPendingPinOverride(cascadeId)
        }
        if (recordOverride && cascadeId.isNotBlank()) {
            val override = PendingArchiveOverride(isArchived = isArchived, expiresAtEpochMs = currentTimeMillis() + 15_000L)
            pendingArchiveOverrides.update { it + (cascadeId to override) }
        }
        _state.update { prev ->
            prev.copy(
                summaries = prev.summaries.map { summary ->
                    if (summary.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier(summary.cascadeId, cascadeId)) {
                        summary.copy(
                            isArchived = isArchived,
                            isPinned = if (isArchived) false else summary.isPinned,
                            hasAuthoritativeAnnotations = true,
                        )
                    } else {
                        summary
                    }
                },
            )
        }
    }

    /** Undo of Archive: back in the list as it was, also when a refreshed list has left the conversation out. */
    internal fun restoreUnarchived(listed: CascadeSummary?, known: CascadeSummary) {
        val restored = (listed ?: known).copy(
            isArchived = false,
            isPinned = known.isPinned,
            hasAuthoritativeAnnotations = true,
        )
        protectSummaryTemporarily(restored.cascadeId)
        upsertSummary(restored)
    }

    public fun archiveConversation(cascadeId: String) {
        setArchived(cascadeId = cascadeId, isArchived = true)
    }

    public fun markConversationCancelled(cascadeId: String) {
        if (cascadeId.isBlank()) return
        _state.update { prev ->
            prev.copy(
                summaries = prev.summaries.map { summary ->
                    if (summary.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier(summary.cascadeId, cascadeId)) {
                        summary.copy(
                            status = CortexStepStatus.CANCELLED,
                            statusSubtitle = "Stopped",
                            notFullyIdle = false,
                            hasActivity = false,
                            hasRunningSubagents = false,
                            backgroundTaskCount = 0,
                        )
                    } else {
                        summary
                    }
                },
            )
        }
    }

    public fun deleteConversation(cascadeId: String) {
        removeSummary(cascadeId)
    }

    public fun updateSummaries(transform: (List<CascadeSummary>) -> List<CascadeSummary>) {
        _state.update { prev ->
            prev.copy(summaries = transform(prev.summaries))
        }
    }

    public fun summaryMatchesHostScope(
        summary: CascadeSummary,
        hostScope: AgentsHostFilterScope,
        knownLocalHosts: List<RemoteHostInstance> = emptyList(),
        activeHost: RemoteHostInstance? = null,
    ): Boolean = when (hostScope) {
        AgentsHostFilterScope.AllHosts -> true
        AgentsHostFilterScope.AntigravityCloud -> summary.isCloud
        is AgentsHostFilterScope.LocalHost -> {
            if (summary.isCloud) {
                false
            } else {
                val distinctLocalHosts = knownLocalHosts
                    .filter { it.instanceId != "unpaired" && !it.hostname.equals("cloud", ignoreCase = true) }
                    .distinctBy { it.instanceId }
                val originId = summary.originInstanceUuid?.takeIf { it.isNotBlank() }
                val originHost = summary.originHostName?.takeIf { it.isNotBlank() }
                if (distinctLocalHosts.size <= 1) {
                    if (originId != null) {
                        originId == hostScope.id || originId == activeHost?.instanceId || originHost == hostScope.name
                    } else {
                        true
                    }
                } else {
                    when {
                        originId != null -> originId == hostScope.id || (originHost != null && originHost == hostScope.name)
                        originHost != null -> originHost == hostScope.name
                        else -> activeHost?.instanceId == hostScope.id || activeHost?.hostname == hostScope.name
                    }
                }
            }
        }
    }

    public fun projectMatchesHostScope(
        project: ProjectWorkspace,
        hostScope: AgentsHostFilterScope,
        knownLocalHosts: List<RemoteHostInstance> = emptyList(),
        activeHost: RemoteHostInstance? = null,
    ): Boolean = when (hostScope) {
        AgentsHostFilterScope.AllHosts -> true
        AgentsHostFilterScope.AntigravityCloud -> project.runtime == ProjectRuntimeTarget.CLOUD
        is AgentsHostFilterScope.LocalHost -> {
            if (project.runtime == ProjectRuntimeTarget.CLOUD) {
                false
            } else {
                val distinctLocalHosts = knownLocalHosts
                    .filter { it.instanceId != "unpaired" && !it.hostname.equals("cloud", ignoreCase = true) }
                    .distinctBy { it.instanceId }
                val originId = project.originInstanceUuid?.takeIf { it.isNotBlank() }
                val hostLabel = project.hostName.trim()
                if (distinctLocalHosts.size <= 1) {
                    if (originId != null) {
                        originId == hostScope.id || originId == activeHost?.instanceId || hostLabel == hostScope.name
                    } else {
                        true
                    }
                } else {
                    when {
                        originId != null -> originId == hostScope.id || (hostLabel.isNotEmpty() && hostLabel == hostScope.name)
                        hostLabel.isNotEmpty() -> hostLabel == hostScope.name
                        else -> activeHost?.instanceId == hostScope.id || activeHost?.hostname == hostScope.name
                    }
                }
            }
        }
    }

    public fun filteredProjects(
        hostScope: AgentsHostFilterScope = AgentsHostFilterScope.AllHosts,
        knownLocalHosts: List<RemoteHostInstance> = emptyList(),
        activeHost: RemoteHostInstance? = null,
        excludeNoProject: Boolean = true,
    ): List<ProjectWorkspace> = _state.value.projects.filter { project ->
        if (excludeNoProject && project.isNoProject) return@filter false
        projectMatchesHostScope(
            project = project,
            hostScope = hostScope,
            knownLocalHosts = knownLocalHosts,
            activeHost = activeHost,
        )
    }

    public fun filteredSummaries(
        hostScope: AgentsHostFilterScope = AgentsHostFilterScope.AllHosts,
        quickFilter: AgentsQuickFilter = AgentsQuickFilter.ALL,
        searchQuery: String = "",
        includeArchived: Boolean = false,
        knownLocalHosts: List<RemoteHostInstance> = emptyList(),
        activeHost: RemoteHostInstance? = null,
    ): List<CascadeSummary> {
        val tokens = ConversationSearchMatcher.tokenize(searchQuery)
        val normalizedQuery = tokens.joinToString(" ")
        val snapshot = _state.value
        val filtered = snapshot.summaries.mapNotNull { s ->
            if (!includeArchived && s.isArchived) return@mapNotNull null
            val matchesScope = summaryMatchesHostScope(
                summary = s,
                hostScope = hostScope,
                knownLocalHosts = knownLocalHosts,
                activeHost = activeHost,
            )
            if (!matchesScope) return@mapNotNull null
            val isWaitingApproval = approvalSyncCoordinator?.isSummaryWaitingForApproval(s)
                ?: (s.status == CortexStepStatus.WAITING ||
                    s.status == CortexStepStatus.BLOCKED ||
                    !s.pendingInteractionTitle.isNullOrBlank() ||
                    s.pendingWaitingSteps.any { it.isWaitingForUser })
            val matchesFilter = when (quickFilter) {
                AgentsQuickFilter.ALL -> true
                AgentsQuickFilter.RUNNING -> !isWaitingApproval && s.isEffectivelyRunning
                AgentsQuickFilter.NEEDS_YOU -> isWaitingApproval
                AgentsQuickFilter.UNREAD -> s.isUnread
            }
            if (!matchesFilter) return@mapNotNull null
            if (tokens.isEmpty()) {
                s to ConversationSearchMatcher.SCORE_EMPTY_QUERY
            } else {
                val resolvedProjectName = ConversationSearchMatcher.resolveProjectDisplayName(
                    summary = s,
                    projects = snapshot.projects,
                )
                val score = ConversationSearchMatcher.scoreConversationTokens(
                    title = s.title,
                    projectDisplayName = resolvedProjectName,
                    normalizedQuery = normalizedQuery,
                    tokens = tokens,
                ) ?: return@mapNotNull null
                s to score
            }
        }
        return if (tokens.isEmpty()) {
            filtered.map { it.first }
        } else {
            filtered
                .sortedWith(
                    compareByDescending<Pair<CascadeSummary, Int>> { it.second }
                        .thenByDescending { it.first.updatedAtEpochMs },
                )
                .map { it.first }
        }
    }

    public fun clear() {
        workerRoutes.value = emptyMap()
        clearEpoch.update { it + 1L }
        stopSummarySubscriptionStream()
        refreshTracker.value = RefreshConcurrencyTracker()
        protectedSummaryExpiryMs.value = emptyMap()
        pendingPinOverrides.value = emptyMap()
        pendingArchiveOverrides.value = emptyMap()
        pendingUnreadOverrides.value = emptyMap()
        pendingMarkReadRecords.value = emptyMap()
        persistPendingMarkReads(emptyMap())
        confirmedReadGuards.value = emptyMap()
        persistConfirmedReadGuards(emptyMap())
        activeViewedCascadeId.value = ""
        foregroundViewedCascadeId.value = null
        _state.value = ConversationSyncState()
    }

    private suspend fun mergeAndPersist(
        host: RemoteHostInstance,
        incomingWorkspaces: List<WorkspaceInfo>,
        incomingSummaries: List<CascadeSummary>,
        incomingCloudProjects: List<ProjectWorkspace>,
        refreshedSummaryHostKeys: Set<String>,
        refreshedWorkspaceHostKeys: Set<String> = refreshedSummaryHostKeys,
        preserveOlderCloudTailBeforeMs: Long? = null,
        isInitialSync: Boolean = false,
        persistShardsAsync: Boolean = false,
        hiddenCascadeIds: Set<String> = emptySet(),
    ) {
        fun workspaceCompositeKey(ws: WorkspaceInfo): String {
            val hostKey = HostProjectionKey.compute(
                isCloud = ws.isCloud,
                instanceId = ws.originInstanceUuid,
                hostname = ws.originHostName,
                fallbackHostId = host.instanceId,
                fallbackHostName = host.hostname,
            )
            return "$hostKey|${ws.workspaceUri.lowercase()}"
        }

        val nowMs = currentTimeMillis()
        var committedIncomingIds: Set<String> = emptySet()
        var committedMatchedExistingIds: Set<String> = emptySet()
        var committedEvictedHostKeys: Set<String> = emptySet()
        var committedMergedProjects: List<ProjectWorkspace> = emptyList()
        var committedNormalizedSummaries: List<CascadeSummary> = emptyList()
        var committedTransitions: List<SummaryStatusTransition> = emptyList()
        var committedForegroundViewedSync: List<CascadeSummary> = emptyList()

        // Compute the entire merge atomically inside `_state.update` so concurrent mutations
        // (such as outbox draft `replaceCascadeId` / `upsertSummary` racing with `postConnectSyncJob`)
        // trigger CAS retry instead of losing migrated summaries to a stale snapshot.
        _state.update { prev ->
            val existingById = prev.summaries.associateBy { it.cascadeId }
            val matchedExistingIds = HashSet<String>()
            val transitions = mutableListOf<SummaryStatusTransition>()
            val foregroundViewedSync = linkedMapOf<String, CascadeSummary>()
            val reconciledIncomingSummaries = incomingSummaries.map { incoming ->
                val exact = existingById[incoming.cascadeId]
                val existing = exact ?: if (incoming.isCloud) {
                    prev.summaries.firstOrNull { cand ->
                        cand.isCloud && AntigravityCloudDetector.matchesCascadeIdentifier(cand.cascadeId, incoming.cascadeId)
                    }
                } else {
                    null
                }
                if (existing != null) {
                    matchedExistingIds.add(existing.cascadeId)
                }
                val canonicalId = if (existing != null && incoming.isCloud) {
                    AntigravityCloudDetector.preferCanonicalCascadeId(existing.cascadeId, incoming.cascadeId)
                } else {
                    incoming.cascadeId
                }
                val normalizedIncoming = if (canonicalId == incoming.cascadeId) incoming else incoming.copy(cascadeId = canonicalId)
                val mergedItem = mergeIncomingSummary(existing = existing, incoming = normalizedIncoming).let { merged ->
                    if (merged.cascadeId == canonicalId) merged else merged.copy(cascadeId = canonicalId)
                }
                if (isForegroundViewed(canonicalId) &&
                    !mergedItem.isEffectivelyRunning &&
                    mergedItem.status != CortexStepStatus.WAITING &&
                    mergedItem.status != CortexStepStatus.BLOCKED && (
                        normalizedIncoming.isUnread ||
                            isServerViewBehind(normalizedIncoming) ||
                            (existing != null && (
                                existing.isEffectivelyRunning ||
                                    mergedItem.stepCount > existing.stepCount ||
                                    mergedItem.updatedAtEpochMs - existing.updatedAtEpochMs > 500L
                                ))
                        )
                ) {
                    foregroundViewedSync[canonicalId] = mergedItem
                }
                if (existing == null ||
                    existing.status != mergedItem.status ||
                    existing.isEffectivelyRunning != mergedItem.isEffectivelyRunning ||
                    existing.effectiveRunningBackgroundTaskCount != mergedItem.effectiveRunningBackgroundTaskCount
                ) {
                    transitions.add(SummaryStatusTransition(previous = existing, updated = mergedItem))
                }
                mergedItem
            }
            val incomingIds = reconciledIncomingSummaries.map { it.cascadeId }.toSet()
            val activeProtectedIds = protectedSummaryExpiryMs.value
                .filter { (cid, expiry) -> cid !in incomingIds && cid !in matchedExistingIds && expiry > nowMs }
                .keys
            val viewedId = activeViewedCascadeId.value

            // Preserve local optimistic drafts, recently created/migrated conversations, the currently open conversation,
            // older paged Cloud conversations beyond page 0, and summaries belonging to offline/unrefreshed host shards.
            // Explicitly evict any cached summary the server now classifies as a hidden internal/subagent/workflow row.
            val evictedHostKeys = mutableSetOf<String>()
            val preservedSummaries = prev.summaries.filter { existing ->
                if (existing.cascadeId in incomingIds || existing.cascadeId in matchedExistingIds) return@filter false
                val key = HostProjectionKey.compute(
                    isCloud = existing.isCloud,
                    instanceId = existing.originInstanceUuid,
                    hostname = existing.originHostName,
                    fallbackHostId = host.instanceId,
                    fallbackHostName = host.hostname,
                )
                if (hiddenCascadeIds.isNotEmpty() && (
                        existing.cascadeId in hiddenCascadeIds ||
                            hiddenCascadeIds.any { AntigravityCloudDetector.matchesCascadeIdentifier(existing.cascadeId, it) }
                        )
                ) {
                    evictedHostKeys.add(key)
                    return@filter false
                }
                if (existing.cascadeId.startsWith("cas-") || existing.cascadeId.startsWith("cascade-new-")) return@filter true
                if (existing.cascadeId in activeProtectedIds) return@filter true
                if (viewedId.isNotEmpty() && AntigravityCloudDetector.matchesCascadeIdentifier(existing.cascadeId, viewedId)) {
                    return@filter true
                }
                if (existing.isCloud && preserveOlderCloudTailBeforeMs != null && existing.updatedAtEpochMs <= preserveOlderCloudTailBeforeMs) {
                    return@filter true
                }
                key !in refreshedSummaryHostKeys
            }

            val mergedSummaries = (reconciledIncomingSummaries + preservedSummaries)
                .distinctBy { it.cascadeId }
                .sortedWith(compareByDescending<CascadeSummary> { it.updatedAtEpochMs }.thenBy { it.cascadeId })

            val prevWorkspacesByKey = prev.workspaces.associateBy(::workspaceCompositeKey)
            val prevProjectsByUri = prev.projects
                .filter { !it.isNoProject && it.workspaceUri.isNotBlank() }
                .associateBy {
                    "${if (it.runtime == ProjectRuntimeTarget.CLOUD) "cloud" else (it.originInstanceUuid ?: it.hostName)}|${it.workspaceUri.trim().trimEnd('/').lowercase()}"
                }
            val enrichedIncomingWorkspaces = incomingWorkspaces.map { ws ->
                if (ws.activeBranch.isNotBlank()) {
                    ws
                } else {
                    val priorWs = prevWorkspacesByKey[workspaceCompositeKey(ws)]
                    val uriKey = "${if (ws.isCloud) "cloud" else (ws.originInstanceUuid ?: ws.originHostName ?: host.hostname)}|${ws.workspaceUri.trim().trimEnd('/').lowercase()}"
                    val priorProj = prevProjectsByUri[uriKey]
                    val preservedBranch = priorWs?.activeBranch?.takeIf { it.isNotBlank() }
                        ?: priorProj?.activeBranch?.takeIf { it.isNotBlank() }
                        ?: ""
                    val preservedWorktrees = when {
                        ws.worktrees.any { it.isNotBlank() } -> ws.worktrees
                        priorWs != null && priorWs.worktrees.any { it.isNotBlank() } -> priorWs.worktrees
                        priorProj != null && priorProj.worktrees.any { it.isNotBlank() } -> priorProj.worktrees
                        preservedBranch.isNotBlank() -> listOf(preservedBranch)
                        else -> ws.worktrees
                    }
                    if (preservedBranch != ws.activeBranch || preservedWorktrees != ws.worktrees) {
                        ws.copy(activeBranch = preservedBranch, worktrees = preservedWorktrees)
                    } else {
                        ws
                    }
                }
            }
            val incomingWsKeys = enrichedIncomingWorkspaces.map(::workspaceCompositeKey).toSet()
            val preservedWorkspaces = prev.workspaces.filter { ws ->
                if (workspaceCompositeKey(ws) in incomingWsKeys) return@filter false
                val key = HostProjectionKey.compute(
                    isCloud = ws.isCloud,
                    instanceId = ws.originInstanceUuid,
                    hostname = ws.originHostName,
                    fallbackHostId = host.instanceId,
                    fallbackHostName = host.hostname,
                )
                key !in refreshedWorkspaceHostKeys
            }.toMutableList()

            // Preserve unrefreshed local hosts' 0-conversation projects even when prev.workspaces wasn't populated (e.g., cache hydration)
            val keptWsKeySet = (enrichedIncomingWorkspaces + preservedWorkspaces).map(::workspaceCompositeKey).toMutableSet()
            for (existingProj in prev.projects) {
                if (existingProj.runtime == ProjectRuntimeTarget.CLOUD || existingProj.isNoProject || existingProj.workspaceUri.isBlank()) {
                    continue
                }
                val projHostKey = HostProjectionKey.compute(
                    isCloud = false,
                    instanceId = existingProj.originInstanceUuid,
                    hostname = existingProj.hostName,
                    fallbackHostId = host.instanceId,
                    fallbackHostName = host.hostname,
                )
                if (projHostKey in refreshedWorkspaceHostKeys) continue
                val candidate = WorkspaceInfo(
                    workspaceUri = existingProj.workspaceUri,
                    displayName = existingProj.name,
                    activeBranch = existingProj.activeBranch,
                    worktrees = existingProj.worktrees,
                    isCloud = false,
                    localProjectId = existingProj.localProjectId,
                    originInstanceUuid = existingProj.originInstanceUuid,
                    originHostName = existingProj.hostName,
                )
                val ck = workspaceCompositeKey(candidate)
                if (keptWsKeySet.add(ck)) {
                    preservedWorkspaces.add(candidate)
                }
            }

            val mergedWorkspaces = (enrichedIncomingWorkspaces + preservedWorkspaces).distinctBy(::workspaceCompositeKey)
            val effectiveCloudProjects = if ("cloud" in refreshedWorkspaceHostKeys || incomingCloudProjects.isNotEmpty()) {
                incomingCloudProjects
            } else {
                prev.projects.filter { it.runtime == ProjectRuntimeTarget.CLOUD && !it.isNoProject }
            }
            val (mergedProjects, normalizedSummaries) = reconcileProjects(
                workspaces = mergedWorkspaces,
                summaries = mergedSummaries,
                cloudProjects = effectiveCloudProjects,
                defaultHostName = host.hostname,
                defaultInstanceUuid = host.instanceId,
            )

            committedIncomingIds = incomingIds
            committedMatchedExistingIds = matchedExistingIds
            committedEvictedHostKeys = evictedHostKeys
            committedMergedProjects = mergedProjects
            committedNormalizedSummaries = normalizedSummaries
            committedTransitions = transitions
            committedForegroundViewedSync = foregroundViewedSync.values.toList()

            prev.copy(
                workspaces = mergedWorkspaces,
                projects = mergedProjects,
                summaries = normalizedSummaries,
                lastSyncedAtEpochMs = nowMs,
            )
        }

        if (committedTransitions.isNotEmpty()) {
            onSummaryTransitions?.invoke(committedTransitions, isInitialSync)
        }
        if (committedForegroundViewedSync.isNotEmpty()) {
            val callback = onForegroundViewedActivitySettled
            if (callback != null) {
                for (summary in committedForegroundViewedSync) {
                    callback(summary)
                }
            }
        }

        protectedSummaryExpiryMs.update { map ->
            map.filter { (cid, expiry) ->
                cid !in committedIncomingIds && cid !in committedMatchedExistingIds && expiry > nowMs
            }
        }
        recordObservedCloudIds(committedNormalizedSummaries)

        // Persist ONLY refreshed host shards so offline/partial host shards on disk stay intact.
        // Never rewrite shards when a failed/deferred handshake returned empty data.
        val keysToPersist = refreshedSummaryHostKeys + refreshedWorkspaceHostKeys + committedEvictedHostKeys
        if (keysToPersist.isNotEmpty() || incomingWorkspaces.isNotEmpty() || incomingSummaries.isNotEmpty() || incomingCloudProjects.isNotEmpty()) {
            if (persistShardsAsync) {
                val targetKeys = keysToPersist.ifEmpty { setOf("all") }
                val stampedRevisions = mutableMapOf<String, Long>()
                persistRevisionByHostKey.update { prev ->
                    val next = prev.toMutableMap()
                    for (k in targetKeys) {
                        val rev = (next[k] ?: 0L) + 1L
                        next[k] = rev
                        stampedRevisions[k] = rev
                    }
                    next
                }
                val capturedEpoch = clearEpoch.value
                scope.launch {
                    try {
                        persistShardsMutex.withLock {
                            if (clearEpoch.value != capturedEpoch) return@withLock
                            val currentRevs = persistRevisionByHostKey.value
                            val validKeys = targetKeys.filter { k ->
                                (currentRevs[k] ?: 0L) == stampedRevisions[k]
                            }.toSet()
                            if (validKeys.isEmpty()) return@withLock
                            val latestSnap = _state.value
                            persistShards(
                                host = host,
                                summaries = latestSnap.summaries,
                                projects = latestSnap.projects,
                                refreshedHostKeys = if (keysToPersist.isEmpty()) emptySet() else validKeys,
                            )
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Throwable) {
                        // Best-effort async projection persistence; in-memory state remains authoritative.
                    }
                }
            } else {
                persistShards(host, committedNormalizedSummaries, committedMergedProjects, keysToPersist)
            }
        }
    }

    private fun isUnsentEmptyLocalDraftSummary(summary: CascadeSummary): Boolean {
        if (!isOptimisticLocalDraftId(summary.cascadeId)) return false
        return summary.stepCount <= 0 &&
            summary.status != CortexStepStatus.IN_PROGRESS &&
            summary.status != CortexStepStatus.PENDING &&
            summary.status != CortexStepStatus.ERROR
    }

    @Throws(Throwable::class)
    public suspend fun persistSummaryShard(
        host: RemoteHostInstance?,
        summary: CascadeSummary,
    ) {
        val effectiveHost = host ?: return
        val hostKey = HostProjectionKey.compute(
            isCloud = summary.isCloud,
            instanceId = summary.originInstanceUuid,
            hostname = summary.originHostName,
            fallbackHostId = effectiveHost.instanceId,
            fallbackHostName = effectiveHost.hostname,
        )
        val snapshot = _state.value
        persistShards(
            host = effectiveHost,
            summaries = snapshot.summaries,
            projects = snapshot.projects,
            refreshedHostKeys = setOf(hostKey),
        )
    }

    private suspend fun persistShards(
        host: RemoteHostInstance,
        summaries: List<CascadeSummary>,
        projects: List<ProjectWorkspace>,
        refreshedHostKeys: Set<String>,
    ) {
        val summariesByKey = mutableMapOf<String, MutableList<CascadeSummary>>()
        val projectsByKey = mutableMapOf<String, MutableList<ProjectWorkspace>>()
        for (s in summaries) {
            if (isUnsentEmptyLocalDraftSummary(s)) continue
            val k = HostProjectionKey.compute(s.isCloud, s.originInstanceUuid, s.originHostName, host.instanceId, host.hostname)
            summariesByKey.getOrPut(k) { mutableListOf() }.add(s)
        }
        for (p in projects) {
            val k = HostProjectionKey.compute(p.runtime == ProjectRuntimeTarget.CLOUD, p.originInstanceUuid, p.hostName, host.instanceId, host.hostname)
            projectsByKey.getOrPut(k) { mutableListOf() }.add(p)
        }
        val keysToWrite = refreshedHostKeys.ifEmpty { summariesByKey.keys + projectsByKey.keys }
        val now = currentTimeMillis()
        val shards = keysToWrite.map { key ->
            val isCloud = (key == "cloud")
            val rawId = key.removePrefix("host:")
            val hostName = if (isCloud) "Antigravity" else {
                summariesByKey[key]?.firstOrNull()?.originHostName
                    ?: projectsByKey[key]?.firstOrNull()?.hostName
                    ?: host.hostname
            }
            HostProjectionShard(
                hostKey = key,
                instanceId = if (isCloud) null else rawId,
                hostname = hostName,
                isCloud = isCloud,
                summaries = summariesByKey[key].orEmpty(),
                projects = projectsByKey[key].orEmpty(),
                updatedAtEpochMs = now,
            )
        }
        if (shards.isNotEmpty()) {
            projectionStorage.saveHostShards(shards)
        }
    }

    @Throws(Throwable::class)
    public suspend fun persistHostShardForSummary(
        host: RemoteHostInstance?,
        summary: CascadeSummary,
    ) {
        val effectiveHost = host ?: return
        val key = HostProjectionKey.compute(
            isCloud = summary.isCloud,
            instanceId = summary.originInstanceUuid,
            hostname = summary.originHostName,
            fallbackHostId = effectiveHost.instanceId,
            fallbackHostName = effectiveHost.hostname,
        )
        val snapshot = _state.value
        persistShards(
            host = effectiveHost,
            summaries = snapshot.summaries,
            projects = snapshot.projects,
            refreshedHostKeys = setOf(key),
        )
    }

    private fun computeRefreshedHostKeys(
        host: RemoteHostInstance,
        availableInstances: List<Pair<String, Boolean>>,
        hasCloudData: Boolean,
        hostOnline: Boolean,
        succeededInstanceUuids: Set<String> = emptySet(),
        initialSyncCompleted: Boolean = true,
        hasLocalIncomingData: Boolean = true,
    ): Set<String> {
        if (!initialSyncCompleted) return emptySet()
        val keys = mutableSetOf<String>()
        if (host.channel == RemoteConnectionChannel.CLOUD_RELAY) {
            if (succeededInstanceUuids.isNotEmpty()) {
                for (uuid in succeededInstanceUuids) {
                    if (uuid.isNotEmpty() && uuid != "unpaired") {
                        keys.add("host:$uuid")
                    }
                }
            } else if (hasLocalIncomingData) {
                for ((uuid, reachable) in availableInstances) {
                    if (reachable) keys.add("host:$uuid")
                }
                if (hostOnline && host.instanceId.isNotEmpty() && host.instanceId != "unpaired") {
                    keys.add("host:${host.instanceId}")
                }
            }
        } else if (hostOnline || succeededInstanceUuids.isNotEmpty() || hasLocalIncomingData) {
            keys.add(HostProjectionKey.compute(false, host.instanceId, host.hostname, host.instanceId, host.hostname))
        }
        if (hasCloudData) keys.add("cloud")
        return keys
    }

    private fun reconcileProjects(
        workspaces: List<WorkspaceInfo>,
        summaries: List<CascadeSummary>,
        cloudProjects: List<ProjectWorkspace>,
        defaultHostName: String,
        defaultInstanceUuid: String? = null,
    ): Pair<List<ProjectWorkspace>, List<CascadeSummary>> {
        val byId = linkedMapOf<String, ProjectWorkspace>()
        val keyToProjectId = mutableMapOf<String, String>()

        fun allocateProjectId(
            baseName: String,
            isCloud: Boolean,
            originUuid: String?,
            originHostName: String?,
        ): String {
            if (!byId.containsKey(baseName)) return baseName
            if (isCloud) {
                val cloudId = "cloud:$baseName"
                if (!byId.containsKey(cloudId)) return cloudId
            }
            val hostKey = originUuid?.takeIf { it.isNotBlank() }
                ?: originHostName?.takeIf { it.isNotBlank() }
                ?: defaultInstanceUuid?.takeIf { it.isNotBlank() }
                ?: defaultHostName
            return if (isCloud) "cloud:$baseName" else "host:$hostKey:$baseName"
        }

        fun dedupeKey(
            name: String,
            isCloud: Boolean,
            originUuid: String?,
            originHostName: String?,
            workspaceUri: String,
        ): String {
            val scopeKey = if (isCloud) {
                "cloud"
            } else {
                originUuid?.takeIf { it.isNotBlank() }
                    ?: originHostName?.takeIf { it.isNotBlank() }
                    ?: defaultHostName
            }
            val normalizedUri = workspaceUri.trim().lowercase()
            return if (normalizedUri.isNotEmpty()) "$scopeKey|uri|$normalizedUri" else "$scopeKey|name|${name.lowercase()}"
        }

        for (cp in cloudProjects) {
            if (cp.isNoProject) continue
            val key = dedupeKey(cp.name, true, cp.originInstanceUuid, "Cloud", cp.workspaceUri)
            if (!keyToProjectId.containsKey(key)) {
                val id = if (cp.id.isNotBlank() && !byId.containsKey(cp.id)) cp.id else allocateProjectId(cp.name, true, cp.originInstanceUuid, "Cloud")
                byId[id] = cp.copy(id = id, runtime = ProjectRuntimeTarget.CLOUD, hostName = "Cloud")
                keyToProjectId[key] = id
            }
        }

        for (ws in workspaces) {
            val baseName = ws.displayName.ifBlank { ws.workspaceUri }
            if (AntigravityCloudDetector.isNoProjectSlug(baseName) ||
                AntigravityCloudDetector.isGenericContainerUri(ws.workspaceUri) ||
                AntigravityCloudDetector.isPlaygroundScratchUri(ws.workspaceUri)
            ) {
                continue
            }
            val isCloud = ws.isCloud || AntigravityCloudDetector.isCloudWorkspaceUri(ws.workspaceUri)
            val resolvedHost = if (isCloud) "Cloud" else (ws.originHostName?.takeIf { it.isNotBlank() } ?: defaultHostName)
            val resolvedUuid = ws.originInstanceUuid?.takeIf { it.isNotBlank() } ?: if (isCloud) null else defaultInstanceUuid
            val key = dedupeKey(baseName, isCloud, resolvedUuid, resolvedHost, ws.workspaceUri)
            if (keyToProjectId.containsKey(key)) continue
            if (!isCloud && !ws.localProjectId.isNullOrBlank()) {
                val existingByLocalId = byId.values.firstOrNull { existing ->
                    !existing.isNoProject &&
                        existing.runtime != ProjectRuntimeTarget.CLOUD &&
                        existing.localProjectId.equals(ws.localProjectId, ignoreCase = true) &&
                        (resolvedUuid.isNullOrBlank() || existing.originInstanceUuid.isNullOrBlank() || existing.originInstanceUuid == resolvedUuid)
                }
                if (existingByLocalId != null) {
                    keyToProjectId[key] = existingByLocalId.id
                    continue
                }
            }
            val id = allocateProjectId(baseName, isCloud, resolvedUuid, resolvedHost)
            if (!byId.containsKey(id)) {
                byId[id] = ProjectWorkspace(
                    id = id,
                    name = baseName,
                    pathDisplay = ws.workspaceUri.removePrefix("file://"),
                    workspaceUri = ws.workspaceUri,
                    runtime = if (isCloud) ProjectRuntimeTarget.CLOUD else ProjectRuntimeTarget.MAC_BOOK_PRO,
                    hostName = resolvedHost,
                    activeBranch = ws.activeBranch,
                    worktrees = ws.worktrees,
                    localProjectId = if (!isCloud) ws.localProjectId else null,
                    originInstanceUuid = resolvedUuid,
                )
            }
            keyToProjectId[key] = id
        }

        val normalizedSummaries = summaries.map { s ->
            val sanitizedCloudProjectId = AntigravityCloudDetector.nonSentinelCloudProjectId(s.cloudProjectId)
            val cleanedUri = if (AntigravityCloudDetector.isGenericContainerUri(s.workspaceUri)) "" else s.workspaceUri
            val matchedByCloudId = sanitizedCloudProjectId?.let { cpid ->
                byId.values.firstOrNull { existing ->
                    !existing.isNoProject && (
                        existing.cloudProjectId.equals(cpid, ignoreCase = true) ||
                            existing.id.equals(cpid, ignoreCase = true)
                    )
                }
            }
            if (matchedByCloudId != null) {
                return@map s.copy(
                    isCloud = true,
                    projectSlug = matchedByCloudId.id,
                    workspaceUri = matchedByCloudId.workspaceUri.ifEmpty { cleanedUri },
                    cloudProjectId = matchedByCloudId.cloudProjectId ?: matchedByCloudId.id,
                    localProjectId = null,
                    originHostName = "Antigravity",
                )
            }

            if (!s.isCloud && !s.localProjectId.isNullOrBlank()) {
                val matchedLocalById = byId.values.firstOrNull { existing ->
                    !existing.isNoProject &&
                        existing.runtime != ProjectRuntimeTarget.CLOUD &&
                        existing.localProjectId.equals(s.localProjectId, ignoreCase = true) &&
                        (s.originInstanceUuid.isNullOrBlank() || existing.originInstanceUuid.isNullOrBlank() || existing.originInstanceUuid == s.originInstanceUuid)
                }
                if (matchedLocalById != null) {
                    return@map s.copy(
                        isCloud = false,
                        projectSlug = matchedLocalById.id,
                        workspaceUri = matchedLocalById.workspaceUri.ifBlank { cleanedUri },
                        branchName = s.branchName.ifBlank { matchedLocalById.activeBranch },
                        cloudProjectId = null,
                        localProjectId = matchedLocalById.localProjectId ?: s.localProjectId,
                    )
                }
            }

            val rawSlug = s.projectSlug.ifBlank { AntigravityCloudDetector.NO_PROJECT_DISPLAY_NAME }
            val strippedSlug = AntigravityCloudDetector.stripProjectScopePrefix(rawSlug)
            val isScratch = AntigravityCloudDetector.isPlaygroundScratchUri(cleanedUri)
            val isSyntheticUuidOnly = AntigravityCloudDetector.isStandardHyphenatedUuid(strippedSlug) &&
                (cleanedUri.isEmpty() || AntigravityCloudDetector.isSyntheticUuidCloudUri(cleanedUri))
            val isUnmatchedUuidCloudOnly = sanitizedCloudProjectId != null &&
                AntigravityCloudDetector.isStandardHyphenatedUuid(sanitizedCloudProjectId) &&
                (AntigravityCloudDetector.isNoProjectSlug(strippedSlug) || isSyntheticUuidOnly)
            val isNoProj = isUnmatchedUuidCloudOnly ||
                isSyntheticUuidOnly ||
                ((sanitizedCloudProjectId == null) &&
                    (AntigravityCloudDetector.isNoProjectSlug(strippedSlug) || isScratch))
            val baseName = if (isNoProj) {
                AntigravityCloudDetector.NO_PROJECT_DISPLAY_NAME
            } else {
                strippedSlug.ifBlank { AntigravityCloudDetector.NO_PROJECT_DISPLAY_NAME }
            }
            val effectiveWorkspaceUri = if (isNoProj) "" else cleanedUri
            val effectiveBranch = if (isNoProj) "" else s.branchName
            val resolvedHost = if (s.isCloud) "Cloud" else (s.originHostName?.takeIf { it.isNotBlank() } ?: defaultHostName)
            val resolvedUuid = s.originInstanceUuid?.takeIf { it.isNotBlank() } ?: if (s.isCloud) null else defaultInstanceUuid
            val key = dedupeKey(baseName, s.isCloud, resolvedUuid, resolvedHost, effectiveWorkspaceUri)

            val matchedProjectId = (if (!isNoProj && sanitizedCloudProjectId != null) {
                byId.values.firstOrNull { existing ->
                    !existing.isNoProject &&
                        existing.runtime == ProjectRuntimeTarget.CLOUD &&
                        (existing.cloudProjectId == sanitizedCloudProjectId || existing.id == sanitizedCloudProjectId)
                }?.id
            } else {
                null
            })
                ?: keyToProjectId[key]
                ?: byId.values.firstOrNull { existing ->
                    (if (isNoProj) existing.isNoProject else existing.name.equals(baseName, ignoreCase = true)) &&
                        (existing.runtime == ProjectRuntimeTarget.CLOUD) == s.isCloud &&
                        (s.isCloud || existing.originInstanceUuid == resolvedUuid || existing.hostName == resolvedHost)
                }?.id
                ?: run {
                    val id = allocateProjectId(baseName, s.isCloud, resolvedUuid, resolvedHost)
                    if (!byId.containsKey(id)) {
                        byId[id] = ProjectWorkspace(
                            id = id,
                            name = baseName,
                            pathDisplay = if (isNoProj) {
                                if (s.isCloud) "Antigravity Cloud · Recents" else "Recents · $resolvedHost"
                            } else {
                                effectiveWorkspaceUri.removePrefix("file://").ifBlank { baseName }
                            },
                            workspaceUri = effectiveWorkspaceUri,
                            runtime = if (s.isCloud) ProjectRuntimeTarget.CLOUD else ProjectRuntimeTarget.MAC_BOOK_PRO,
                            hostName = resolvedHost,
                            activeBranch = effectiveBranch,
                            worktrees = if (isNoProj || s.branchName.isBlank()) emptyList() else listOf(s.branchName),
                            cloudProjectId = if (isNoProj) null else sanitizedCloudProjectId,
                            localProjectId = if (isNoProj || s.isCloud) null else s.localProjectId,
                            originInstanceUuid = resolvedUuid,
                        )
                    }
                    keyToProjectId[key] = id
                    id
                }

            if (!isNoProj && !s.isCloud && !s.localProjectId.isNullOrBlank()) {
                val existingProj = byId[matchedProjectId]
                if (existingProj != null && existingProj.localProjectId.isNullOrBlank()) {
                    byId[matchedProjectId] = existingProj.copy(localProjectId = s.localProjectId)
                }
            }

            val finalUri = if (isNoProj && !isScratch) "" else cleanedUri
            val finalCloudProjectId = if (isNoProj && !isUnmatchedUuidCloudOnly) null else sanitizedCloudProjectId
            val finalLocalProjectId = if (s.isCloud) null else s.localProjectId
            if (s.projectSlug == matchedProjectId &&
                s.workspaceUri == finalUri &&
                s.branchName == effectiveBranch &&
                s.cloudProjectId == finalCloudProjectId &&
                s.localProjectId == finalLocalProjectId
            ) {
                s
            } else {
                s.copy(
                    projectSlug = matchedProjectId,
                    workspaceUri = finalUri,
                    branchName = effectiveBranch,
                    cloudProjectId = finalCloudProjectId,
                    localProjectId = finalLocalProjectId,
                )
            }
        }
        val (unassignedProjects, namedProjects) = byId.values.partition { it.isNoProject }
        return (namedProjects + unassignedProjects) to normalizedSummaries
    }

    private fun normalizeStreamSummaryAgainstProjects(
        summary: CascadeSummary,
        projects: List<ProjectWorkspace>,
        existing: CascadeSummary? = null,
    ): CascadeSummary {
        if (projects.isEmpty()) return summary
        if (summary.isCloud) {
            val cpid = AntigravityCloudDetector.nonSentinelCloudProjectId(summary.cloudProjectId) ?: return summary
            val matchedCloud = projects.firstOrNull { proj ->
                !proj.isNoProject &&
                    proj.runtime == ProjectRuntimeTarget.CLOUD &&
                    (proj.cloudProjectId.equals(cpid, ignoreCase = true) || proj.id.equals(cpid, ignoreCase = true))
            } ?: return summary
            return summary.copy(
                projectSlug = matchedCloud.id,
                workspaceUri = matchedCloud.workspaceUri.ifBlank { summary.workspaceUri },
                branchName = summary.branchName.ifBlank { matchedCloud.activeBranch },
                cloudProjectId = matchedCloud.cloudProjectId ?: matchedCloud.id,
            )
        }
        val lpid = summary.localProjectId?.trim()?.takeIf { it.isNotEmpty() } ?: return summary
        val matchedLocal = projects.firstOrNull { proj ->
            !proj.isNoProject &&
                proj.runtime != ProjectRuntimeTarget.CLOUD &&
                proj.localProjectId.equals(lpid, ignoreCase = true) &&
                (summary.originInstanceUuid.isNullOrBlank() || proj.originInstanceUuid.isNullOrBlank() || proj.originInstanceUuid == summary.originInstanceUuid)
        }
        if (matchedLocal != null) {
            return summary.copy(
                projectSlug = matchedLocal.id,
                workspaceUri = matchedLocal.workspaceUri.ifBlank { summary.workspaceUri },
                branchName = summary.branchName.ifBlank { matchedLocal.activeBranch },
                localProjectId = matchedLocal.localProjectId ?: lpid,
            )
        }
        // Fallback when cached `projects` have not yet indexed `localProjectId` (e.g. cold cache
        // before `ReadProject` completes): if this delta belongs to the same local project and
        // `existing` already maps to a known named project while `summary` carries an unknown
        // pre-rename/stale slug, keep `existing`'s project assignment instead of spawning a
        // duplicate old-name project group on conversation rename/annotation updates.
        if (existing != null &&
            !existing.isCloud &&
            existing.localProjectId.equals(lpid, ignoreCase = true) &&
            !AntigravityCloudDetector.isNoProjectSlug(existing.projectSlug) &&
            !existing.projectSlug.equals(summary.projectSlug, ignoreCase = true)
        ) {
            val existingSlug = AntigravityCloudDetector.stripProjectScopePrefix(existing.projectSlug)
            val incomingSlug = AntigravityCloudDetector.stripProjectScopePrefix(summary.projectSlug)
            fun matchesLocalProject(slug: String, rawSlug: String): Boolean = projects.any { proj ->
                !proj.isNoProject &&
                    proj.runtime != ProjectRuntimeTarget.CLOUD &&
                    (summary.originInstanceUuid.isNullOrBlank() || proj.originInstanceUuid.isNullOrBlank() || proj.originInstanceUuid == summary.originInstanceUuid) &&
                    (proj.id.equals(rawSlug, ignoreCase = true) || proj.name.equals(slug, ignoreCase = true))
            }
            if (matchesLocalProject(existingSlug, existing.projectSlug) &&
                !matchesLocalProject(incomingSlug, summary.projectSlug)
            ) {
                return summary.copy(
                    projectSlug = existing.projectSlug,
                    workspaceUri = existing.workspaceUri.ifBlank { summary.workspaceUri },
                    branchName = existing.branchName.ifBlank { summary.branchName },
                    localProjectId = lpid,
                )
            }
        }
        return summary
    }

    private fun isMisclassifiedLocalSummary(
        existing: CascadeSummary,
        incoming: CascadeSummary,
    ): Boolean {
        if (incoming.isCloud) return false
        val incomingLocalId = incoming.localProjectId?.trim()?.takeIf { it.isNotEmpty() }
        val existingCloudId = existing.cloudProjectId?.trim()?.takeIf { it.isNotEmpty() }
        if (incomingLocalId != null && existingCloudId != null && incomingLocalId.equals(existingCloudId, ignoreCase = true)) {
            return true
        }
        return '/' !in existing.cascadeId &&
            !existing.originInstanceUuid.isNullOrBlank() &&
            AntigravityCloudDetector.isSyntheticUuidCloudUri(existing.workspaceUri, matchingId = existingCloudId)
    }

    /**
     * Disk-cached host projections capture whatever transient `IN_PROGRESS`/`PENDING` state existed
     * at last persist time. On cold hydration before any live host responds, demote those transient
     * statuses to `UNSPECIFIED` (`IDLE`) with honest `"Last synced while running"` copy so offline
     * hosts or rotated legacy shards never assert a task is still running right now. Online hosts
     * immediately restore real live `IN_PROGRESS` status on handshake/sync.
     */
    private fun demoteTransientCachedStatus(
        summary: CascadeSummary,
        preferChinese: Boolean = false,
    ): CascadeSummary {
        if (!summary.isEffectivelyRunning) {
            return summary
        }
        return summary.copy(
            status = if (summary.status == CortexStepStatus.IN_PROGRESS || summary.status == CortexStepStatus.PENDING) {
                CortexStepStatus.UNSPECIFIED
            } else {
                summary.status
            },
            notFullyIdle = false,
            hasActivity = false,
            hasRunningSubagents = false,
            backgroundTaskCount = 0,
            statusSubtitle = formatStaleRunningStatusSubtitle(
                summary = summary,
                isHostOnline = false,
                preferChinese = preferChinese,
            ),
        )
    }

    /**
     * Updates cached `IN_PROGRESS`/`PENDING`/background-running summaries belonging to an offline/disconnected host
     * so they display honest `"Last synced while running"` / `"上次同步时任务正在运行"` copy instead
     * of asserting the task is still running right now.
     */
    public fun applyHostOfflineStaleRunningCopy(
        offlineHostId: String? = null,
        preferChinese: Boolean = false,
    ) {
        val cleanId = offlineHostId?.trim()?.takeIf { it.isNotEmpty() }
        _state.update { prev ->
            var changed = false
            val updated = prev.summaries.map { summary ->
                if (summary.isCloud && cleanId != null) {
                    summary
                } else if (cleanId != null && !summary.originInstanceUuid.isNullOrBlank() &&
                    !summary.originInstanceUuid.equals(cleanId, ignoreCase = true)
                ) {
                    summary
                } else if (summary.isEffectivelyRunning) {
                    changed = true
                    demoteTransientCachedStatus(summary, preferChinese = preferChinese)
                } else {
                    summary
                }
            }
            if (changed) prev.copy(summaries = updated) else prev
        }
    }

    /** Clears stale sync errors automatically once the host recovers. */
    public fun clearStaleSyncErrorOnRecovery() {
        _state.update { prev ->
            if (prev.errorText == null) prev else prev.copy(errorText = null)
        }
    }

    public data class PrunedHostDataResult(
        public val purgedInstanceUuids: Set<String> = emptySet(),
        public val purgedHostKeys: Set<String> = emptySet(),
        public val purgedCascadeIds: Set<String> = emptySet(),
    )

    /**
     * Immediately purges all in-memory and disk-persisted host shard projections, workspaces,
     * projects, summaries, and revision metadata belonging to the given deleted/orphaned host(s).
     * Never touches Antigravity Cloud items (`isCloud == true` / `ProjectRuntimeTarget.CLOUD`).
     */
    @Throws(Throwable::class)
    public suspend fun purgeHostData(
        instanceUuids: Set<String>,
        hostnames: Set<String> = emptySet(),
        remainingHostnames: Set<String> = emptySet(),
        extraHostKeys: Set<String> = emptySet(),
    ): PrunedHostDataResult {
        val cleanUuids = instanceUuids.map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        val cleanRemainingHostnames = remainingHostnames.map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        val legacyHostnames = hostnames
            .map { it.trim() }
            .filter { it.isNotEmpty() && it !in cleanRemainingHostnames }
            .toSet()

        val hostKeysToRemove = linkedSetOf<String>()
        for (uuid in cleanUuids) {
            hostKeysToRemove.add("host:$uuid")
        }
        for (hostname in legacyHostnames) {
            hostKeysToRemove.add("host:$hostname")
        }
        for (key in extraHostKeys) {
            val trimmed = key.trim()
            if (trimmed.isNotEmpty() && trimmed != "cloud") {
                hostKeysToRemove.add(trimmed)
            }
        }
        if (cleanUuids.isEmpty() && legacyHostnames.isEmpty() && hostKeysToRemove.isEmpty()) {
            return PrunedHostDataResult()
        }

        fun matchesOrigin(originUuid: String?, originHostName: String?): Boolean {
            val u = originUuid?.trim().orEmpty()
            if (u.isNotEmpty()) return u in cleanUuids
            val h = originHostName?.trim().orEmpty()
            return h.isNotEmpty() && h in legacyHostnames
        }

        val purgedCascadeIds = linkedSetOf<String>()
        val existingShards = try {
            projectionStorage.loadAllHostShards()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            emptyList()
        }
        for (shard in existingShards) {
            if (shard.isCloud || shard.hostKey == "cloud") continue
            val shardUuid = shard.instanceId?.trim().orEmpty()
            val shardHost = shard.hostname.trim()
            val matchesShard = shard.hostKey in hostKeysToRemove ||
                (shardUuid.isNotEmpty() && shardUuid in cleanUuids) ||
                (shardUuid.isEmpty() && shardHost.isNotEmpty() && shardHost in legacyHostnames)
            if (matchesShard) {
                hostKeysToRemove.add(shard.hostKey)
                for (s in shard.summaries) {
                    if (!s.isCloud && s.cascadeId.isNotBlank()) {
                        purgedCascadeIds.add(s.cascadeId)
                    }
                }
            }
        }

        _state.update { prev ->
            val keptWorkspaces = prev.workspaces.filterNot { ws ->
                !ws.isCloud && matchesOrigin(ws.originInstanceUuid, ws.originHostName)
            }
            val keptProjects = prev.projects.filterNot { proj ->
                proj.runtime != ProjectRuntimeTarget.CLOUD &&
                    matchesOrigin(proj.originInstanceUuid, proj.hostName)
            }
            val keptSummaries = ArrayList<CascadeSummary>(prev.summaries.size)
            for (s in prev.summaries) {
                if (!s.isCloud && matchesOrigin(s.originInstanceUuid, s.originHostName)) {
                    if (s.cascadeId.isNotBlank()) {
                        purgedCascadeIds.add(s.cascadeId)
                    }
                } else {
                    keptSummaries.add(s)
                }
            }
            prev.copy(
                workspaces = keptWorkspaces,
                projects = keptProjects,
                summaries = keptSummaries,
                hydratingCascadeIds = prev.hydratingCascadeIds - purgedCascadeIds,
                settledEmptyTitleCascadeIds = prev.settledEmptyTitleCascadeIds - purgedCascadeIds,
                cachedStepCascadeIds = prev.cachedStepCascadeIds - purgedCascadeIds,
                refreshingScopeKeys = prev.refreshingScopeKeys - hostKeysToRemove,
                hydratingMetadataHostKeys = prev.hydratingMetadataHostKeys - hostKeysToRemove,
                confirmedSyncedAtByHostKey = prev.confirmedSyncedAtByHostKey - hostKeysToRemove,
                failedListStartedAtByHostKey = prev.failedListStartedAtByHostKey - hostKeysToRemove,
                summaryRevisionByHostKey = prev.summaryRevisionByHostKey - hostKeysToRemove,
                workspaceRevisionByHostKey = prev.workspaceRevisionByHostKey - hostKeysToRemove,
            )
        }

        if (hostKeysToRemove.isNotEmpty()) {
            persistRevisionByHostKey.update { it - hostKeysToRemove }
        }
        if (purgedCascadeIds.isNotEmpty()) {
            workerRoutes.update { it - purgedCascadeIds }
            protectedSummaryExpiryMs.update { it - purgedCascadeIds }
            pendingPinOverrides.update { it - purgedCascadeIds }
            pendingArchiveOverrides.update { it - purgedCascadeIds }
            pendingUnreadOverrides.update { it - purgedCascadeIds }
            val remainingMarkReads = pendingMarkReadRecords.updateAndGet { it - purgedCascadeIds }
            persistPendingMarkReads(remainingMarkReads)
            val remainingGuards = confirmedReadGuards.updateAndGet { it - purgedCascadeIds }
            persistConfirmedReadGuards(remainingGuards)
            childWaitingByParentId.update { it - purgedCascadeIds }
            stepConfirmedWaitingCascadeIds.update { it - purgedCascadeIds }
            sentConversationRuntimes.update { it - purgedCascadeIds }
        }

        persistShardsMutex.withLock {
            for (key in hostKeysToRemove) {
                try {
                    projectionStorage.removeHostShard(key)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    // Best-effort shard cleanup.
                }
            }
        }

        return PrunedHostDataResult(
            purgedInstanceUuids = cleanUuids,
            purgedHostKeys = hostKeysToRemove,
            purgedCascadeIds = purgedCascadeIds,
        )
    }

    /**
     * Self-healing cleanup triggered ONLY when an authoritative, non-empty, live Cloud Relay
     * `ListInstances` response arrives. Removes stale Cloud Relay host shards and in-memory
     * workspaces/projects/summaries belonging to UUIDs absent from [authoritativeRelayUuids],
     * while preserving Cloud runtime items, Direct LAN hosts, and offline Relay hosts that are
     * still present in [authoritativeRelayUuids].
     */
    @Throws(Throwable::class)
    public suspend fun pruneOrphanedCloudRelayHosts(
        authoritativeRelayUuids: Set<String>,
        authoritativeRelayHostnames: Set<String> = emptySet(),
        activeDirectHostIds: Set<String> = emptySet(),
        activeDirectHostnames: Set<String> = emptySet(),
    ): PrunedHostDataResult {
        val cleanAuthoritativeUuids = authoritativeRelayUuids
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toSet()
        if (cleanAuthoritativeUuids.isEmpty()) return PrunedHostDataResult()

        val cleanAuthoritativeHostnames = authoritativeRelayHostnames
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toSet()
        val cleanDirectIds = activeDirectHostIds
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toSet()
        val cleanDirectHostnames = activeDirectHostnames
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toSet()

        fun isProtectedDirectOrDefault(uuid: String, hostname: String, hostKey: String): Boolean {
            if (hostKey == "host:default" || hostKey == "cloud") return true
            if (uuid.isNotEmpty()) {
                if (uuid in cleanDirectIds) return true
                if (uuid == "unpaired" || uuid == "antigravity-cloud") return true
                if (uuid.startsWith("direct-", ignoreCase = true) ||
                    uuid.startsWith("lan-", ignoreCase = true) ||
                    uuid.startsWith("local-", ignoreCase = true)
                ) {
                    return true
                }
            }
            if (hostname.isNotEmpty() && hostname in cleanDirectHostnames) return true
            return false
        }

        val orphanUuids = linkedSetOf<String>()
        val orphanHostnames = linkedSetOf<String>()
        val orphanHostKeys = linkedSetOf<String>()

        val existingShards = try {
            projectionStorage.loadAllHostShards()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            emptyList()
        }
        for (shard in existingShards) {
            if (shard.isCloud || shard.hostKey == "cloud") continue
            val shardUuid = shard.instanceId?.trim().orEmpty()
            val shardHost = shard.hostname.trim()
            if (shardUuid.isEmpty()) continue
            if (shardUuid in cleanAuthoritativeUuids) continue
            if (isProtectedDirectOrDefault(shardUuid, shardHost, shard.hostKey)) continue
            orphanUuids.add(shardUuid)
            if (shardHost.isNotEmpty()) orphanHostnames.add(shardHost)
            orphanHostKeys.add(shard.hostKey)
        }

        val current = _state.value
        for (ws in current.workspaces) {
            if (ws.isCloud) continue
            val u = ws.originInstanceUuid?.trim().orEmpty()
            val h = ws.originHostName?.trim().orEmpty()
            if (u.isEmpty() || u in cleanAuthoritativeUuids) continue
            if (isProtectedDirectOrDefault(u, h, "host:$u")) continue
            orphanUuids.add(u)
            if (h.isNotEmpty()) orphanHostnames.add(h)
        }
        for (proj in current.projects) {
            if (proj.runtime == ProjectRuntimeTarget.CLOUD) continue
            val u = proj.originInstanceUuid?.trim().orEmpty()
            val h = proj.hostName.trim()
            if (u.isEmpty() || u in cleanAuthoritativeUuids) continue
            if (isProtectedDirectOrDefault(u, h, "host:$u")) continue
            orphanUuids.add(u)
            if (h.isNotEmpty()) orphanHostnames.add(h)
        }
        for (s in current.summaries) {
            if (s.isCloud) continue
            val u = s.originInstanceUuid?.trim().orEmpty()
            val h = s.originHostName?.trim().orEmpty()
            if (u.isEmpty() || u in cleanAuthoritativeUuids) continue
            if (isProtectedDirectOrDefault(u, h, "host:$u")) continue
            orphanUuids.add(u)
            if (h.isNotEmpty()) orphanHostnames.add(h)
        }

        if (orphanUuids.isEmpty() && orphanHostKeys.isEmpty()) {
            return PrunedHostDataResult()
        }

        return purgeHostData(
            instanceUuids = orphanUuids,
            hostnames = orphanHostnames,
            remainingHostnames = cleanAuthoritativeHostnames + cleanDirectHostnames,
            extraHostKeys = orphanHostKeys,
        )
    }

    public companion object {
        public const val STALE_SYNC_RUNNING_COPY_EN: String = "Last synced while running"
        public const val STALE_SYNC_RUNNING_COPY_ZH: String = "上次同步时任务正在运行"

        private const val MAX_SENT_CONVERSATION_RUNTIMES: Int = 64

        /** A summary stream open for this long was healthy, so its normal end needs no cool-down. */
        private const val LONG_LIVED_STREAM_MS: Long = 10_000L
        private const val LONG_LIVED_STREAM_REOPEN_DELAY_MS: Long = 500L

        /**
         * Formats the subtitle for a conversation summary with stale-sync awareness:
         * when the owning host is offline/disconnected and the cached summary was `IN_PROGRESS`
         * or `PENDING`, displays `"Last synced while running"` (or `"上次同步时任务正在运行"`)
         * and never asserts that the task is still running right now.
         */
        public fun formatStaleRunningStatusSubtitle(
            summary: CascadeSummary,
            isHostOnline: Boolean,
            preferChinese: Boolean = false,
        ): String {
            val wasRunning = summary.status == CortexStepStatus.IN_PROGRESS ||
                summary.status == CortexStepStatus.PENDING ||
                summary.statusSubtitle.contains("Running", ignoreCase = true) ||
                summary.statusSubtitle == STALE_SYNC_RUNNING_COPY_EN ||
                summary.statusSubtitle == STALE_SYNC_RUNNING_COPY_ZH
            if (!isHostOnline && wasRunning) {
                return if (preferChinese) STALE_SYNC_RUNNING_COPY_ZH else STALE_SYNC_RUNNING_COPY_EN
            }
            return summary.statusSubtitle
        }
    }

    private fun healCachedLocalShardSummary(
        summary: CascadeSummary,
        knownCloudProjectIds: Set<String>,
    ): CascadeSummary {
        if ('/' in summary.cascadeId) return summary
        val cpid = summary.cloudProjectId?.trim()?.takeIf { it.isNotEmpty() } ?: return summary
        if (!AntigravityCloudDetector.isStandardHyphenatedUuid(cpid)) return summary
        if (cpid.lowercase() in knownCloudProjectIds) return summary
        val hasSyntheticUri = summary.workspaceUri.isBlank() ||
            AntigravityCloudDetector.isSyntheticUuidCloudUri(summary.workspaceUri, matchingId = cpid)
        if (!hasSyntheticUri) return summary
        return summary.copy(
            isCloud = false,
            localProjectId = summary.localProjectId ?: cpid,
            cloudProjectId = null,
            workspaceUri = "",
            projectSlug = AntigravityCloudDetector.NO_PROJECT_DISPLAY_NAME,
            branchName = "",
        )
    }
}

private val CascadeSummary.isRunningStatus: Boolean
    get() = status == CortexStepStatus.IN_PROGRESS || status == CortexStepStatus.PENDING

/** When the last step that says so was made, or `0`: the list then shows no time. */
private fun List<CascadeStep>.lastKnownTimeMs(): Long =
    lastOrNull { it.createdAtEpochMs > 0L }?.createdAtEpochMs ?: 0L
