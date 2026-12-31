package dev.antigravity.shared.domain

import dev.antigravity.shared.markdown.AntigravityMarkdownParser
import dev.antigravity.shared.markdown.MarkdownBlock
import dev.antigravity.shared.model.ActionFeedback
import dev.antigravity.shared.model.ActionFeedbackFeel
import dev.antigravity.shared.model.ActionFeedbackKind
import dev.antigravity.shared.model.ActionFeedbackNeed
import dev.antigravity.shared.model.ActionFeedbackTone
import dev.antigravity.shared.model.AgentPermissionPreset
import dev.antigravity.shared.model.AgentsHostFilterScope
import dev.antigravity.shared.model.AgentsQuickFilter
import dev.antigravity.shared.model.AntigravityCloudDetector
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.AppNotes
import dev.antigravity.shared.model.ArtifactKind
import dev.antigravity.shared.model.ArtifactSnapshot
import dev.antigravity.shared.model.AutomationItem
import dev.antigravity.shared.model.UrlArtifactBookmark
import dev.antigravity.shared.model.AutomationListResult
import dev.antigravity.shared.model.CascadeExecutionMode
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.PairingLinkQuestion
import dev.antigravity.shared.model.PluginWords
import dev.antigravity.shared.model.RequestedInteraction
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.CascadeSummaryTitleResolver
import dev.antigravity.shared.model.CascadeTimelineCompleteness
import dev.antigravity.shared.model.CascadeUserInteractionPayload
import dev.antigravity.shared.model.CloudTriggerAuthState
import dev.antigravity.shared.model.CloudTriggerRenewCredentialsResult
import dev.antigravity.shared.model.ComposerAttachmentChip
import dev.antigravity.shared.model.ComposerDraft
import dev.antigravity.shared.model.ComposerDraftPart
import dev.antigravity.shared.model.ConversationNotificationEvent
import dev.antigravity.shared.model.ConversationOverviewSnapshot
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.CreateWorktreeResult
import dev.antigravity.shared.model.CustomizationsCatalog
import dev.antigravity.shared.model.CustomizationsLoadPhase
import dev.antigravity.shared.model.FilePatchDiff
import dev.antigravity.shared.model.ForkConversationResult
import dev.antigravity.shared.model.ForkConversationTarget
import dev.antigravity.shared.model.GitHubPullRequestInfo
import dev.antigravity.shared.model.HomeBranchSelection
import dev.antigravity.shared.model.HostRemovalFailure
import dev.antigravity.shared.model.InteractionDecision
import dev.antigravity.shared.model.LiveModelCatalogResult
import dev.antigravity.shared.model.LiveProgressAgentSummary
import dev.antigravity.shared.model.KnownCommands
import dev.antigravity.shared.model.LongText
import dev.antigravity.shared.model.LiveProgressPhase
import dev.antigravity.shared.model.LiveProgressSnapshot
import dev.antigravity.shared.model.MarkReadOutcome
import dev.antigravity.shared.model.MessageDeliveryStrategy
import dev.antigravity.shared.model.MessageFeedbackKind
import dev.antigravity.shared.model.MissingSkill
import dev.antigravity.shared.model.NewProjectDraft
import dev.antigravity.shared.model.NotificationTransitionPolicy
import dev.antigravity.shared.model.PendingAgentMessage
import dev.antigravity.shared.model.PendingDraftConversation
import dev.antigravity.shared.model.PendingMarkReadRecord
import dev.antigravity.shared.model.PermissionPresetWriteResult
import dev.antigravity.shared.model.ProjectRuntimeTarget
import dev.antigravity.shared.model.ProjectWorkspace
import dev.antigravity.shared.model.PromptCapsule
import dev.antigravity.shared.model.QueuedMessageEditOutcome
import dev.antigravity.shared.model.QueuedMessageItem
import dev.antigravity.shared.model.QueuedMessageSlot
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.model.RepoBranchInfo
import dev.antigravity.shared.model.RepoBranchesSnapshot
import dev.antigravity.shared.model.EmbedResourceSource
import dev.antigravity.shared.model.EmbedSignInException
import dev.antigravity.shared.model.ResolvedEmbedResource
import dev.antigravity.shared.model.RevertPreviewResult
import dev.antigravity.shared.model.SheetListFailure
import dev.antigravity.shared.model.SidebarTaskStatusHelper
import dev.antigravity.shared.model.SkillSummary
import dev.antigravity.shared.model.SlashCommandCatalog
import dev.antigravity.shared.model.SlashCommandItem
import dev.antigravity.shared.model.StepInterval
import dev.antigravity.shared.model.StepWriteSemantics
import dev.antigravity.shared.model.SwarmBoardPayload
import dev.antigravity.shared.model.SyncedPermissionSettingsSnapshot
import dev.antigravity.shared.model.ThinkingEffortLevel
import dev.antigravity.shared.model.TurnChangesSummary
import dev.antigravity.shared.model.TurnDiffReviewScope
import dev.antigravity.shared.model.UeWords
import dev.antigravity.shared.model.UnsentQueuedTombstone
import dev.antigravity.shared.model.WaitingInteractionPreviewFormatter
import dev.antigravity.shared.model.automationOn
import dev.antigravity.shared.platform.InMemoryPreferencesStore
import dev.antigravity.shared.platform.InMemorySecretStore
import dev.antigravity.shared.platform.KeyValuePreferencesStore
import dev.antigravity.shared.platform.LiveCookieProvider
import dev.antigravity.shared.platform.NetworkReachabilityMonitoring
import dev.antigravity.shared.platform.NoopNetworkReachabilityMonitor
import dev.antigravity.shared.platform.PowerStateProviding
import dev.antigravity.shared.platform.SecretStore
import dev.antigravity.shared.platform.SilentCookieRenewalResult
import dev.antigravity.shared.platform.StaticPowerStateProvider
import dev.antigravity.shared.protocol.ConnectionErrorWords
import dev.antigravity.shared.protocol.OperationDeadlineBudget
import dev.antigravity.shared.protocol.HostCircuitState
import dev.antigravity.shared.protocol.OperationDeadlineKind
import dev.antigravity.shared.protocol.SchedulerPriority
import dev.antigravity.shared.protocol.StepCountKnowledge
import dev.antigravity.shared.protocol.OperationDeadlineTelemetrySnapshot
import dev.antigravity.shared.protocol.DiagnosticFailureCategory
import dev.antigravity.shared.protocol.DiagnosticReadIntent
import dev.antigravity.shared.protocol.OperationDiagnosticTrace
import dev.antigravity.shared.protocol.AgentStateLiveUpdate
import dev.antigravity.shared.model.AppDistributionChannel
import dev.antigravity.shared.model.AppUpdateCheckResult
import dev.antigravity.shared.model.AppUpdateStatus
import dev.antigravity.shared.model.PocketIonAppMetadata
import dev.antigravity.shared.model.SemanticVersionComparator
import dev.antigravity.shared.model.shownTitle
import dev.antigravity.shared.protocol.AppReleaseUpdateChecker
import dev.antigravity.shared.protocol.AntigravityKmpRpcClient
import dev.antigravity.shared.protocol.HostCapabilityProfile
import dev.antigravity.shared.protocol.AntigravityRpcError
import dev.antigravity.shared.protocol.ActivitySilenceProfile
import dev.antigravity.shared.protocol.AdaptiveNetworkQualityTracker
import dev.antigravity.shared.protocol.BackendHandshakeResult
import dev.antigravity.shared.protocol.CacheLookupTier
import dev.antigravity.shared.protocol.ComputerFailureWords
import dev.antigravity.shared.protocol.ConnectionPowerPolicy
import dev.antigravity.shared.protocol.HeartbeatDecisionKind
import dev.antigravity.shared.protocol.HeartbeatNetworkProfile
import dev.antigravity.shared.protocol.NetworkOperationContext
import dev.antigravity.shared.protocol.NetworkQualityBudget
import dev.antigravity.shared.protocol.NetworkQualityTier
import dev.antigravity.shared.protocol.OperationBudgetPolicy
import dev.antigravity.shared.protocol.ScopedRefreshTrace
import dev.antigravity.shared.protocol.SmartHeartbeatDecision
import dev.antigravity.shared.protocol.WorkspaceProbeSource
import dev.antigravity.shared.protocol.withNetworkOperationContext
import dev.antigravity.shared.protocol.withTransferTimeoutOrNull
import dev.antigravity.shared.protocol.DirectOnePlatformCodec
import dev.antigravity.shared.protocol.FederatedWorkspaceSyncResult
import dev.antigravity.shared.protocol.GitHubPullRequestStatusClient
import dev.antigravity.shared.protocol.HostCapability
import dev.antigravity.shared.protocol.HostBusinessSyncState
import dev.antigravity.shared.protocol.HostReachabilityProbeResult
import dev.antigravity.shared.protocol.HostSyncHealth
import dev.antigravity.shared.protocol.HostSyncHealthTracker
import dev.antigravity.shared.protocol.HostTransportState
import dev.antigravity.shared.protocol.PreloadDiagnosticOutcome
import dev.antigravity.shared.protocol.ProtocolCompatibilityEngine
import dev.antigravity.shared.protocol.ReadInvalidationReason
import dev.antigravity.shared.protocol.ReadRequestPriority
import dev.antigravity.shared.protocol.RelayInstanceInfo
import dev.antigravity.shared.protocol.SlashCommandPromptEncoder
import dev.antigravity.shared.protocol.RelayInstanceStatus
import dev.antigravity.shared.protocol.RelayNetworkTrace
import dev.antigravity.shared.protocol.RequestPurpose
import dev.antigravity.shared.protocol.RequestPurposeContext
import dev.antigravity.shared.protocol.SapisidHashGenerator
import dev.antigravity.shared.protocol.ScheduledTaskDescriptor
import dev.antigravity.shared.protocol.SchedulerRejectedException
import dev.antigravity.shared.protocol.SchedulerResourceClass
import dev.antigravity.shared.protocol.SchedulerTaskIntent
import dev.antigravity.shared.protocol.SkillInventoryCache
import dev.antigravity.shared.protocol.SkillRead
import dev.antigravity.shared.protocol.TargetContext
import dev.antigravity.shared.protocol.TlsEngineConfig
import dev.antigravity.shared.protocol.TransportConnectionDeadException
import dev.antigravity.shared.protocol.UnifiedTaskNetworkScheduler
import dev.antigravity.shared.protocol.currentTimeMillis
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlin.coroutines.ContinuationInterceptor
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.Throws

/**
 * Unified KMP Core Coordinator exported to both iOS (via SKIE `AsyncSequence` + `async throws`)
 * and Android (via Jetpack Compose `collectAsStateWithLifecycle`).
 *
 * Composes 7 cohesive `StateFlow`-backed stores:
 * - [ConnectionDomainStore]: Direct LAN / Cloud Relay / Pairing URI / Keychain / Reachability
 * - [ConversationSyncStore]: Federated sync + per-host sharded offline cache + Jetbox stream
 * - [CascadeChatDomainStore]: Binary-first Protobuf + adaptive JSON ceiling trajectory sync + Durable Outbox + PC interactions
 * - [WorkspaceAndAutomationStore]: Projects, Display Options, Sidecar Automations, Add Context chips
 * - [ReviewAndVcsStore]: Artifacts, Plan Review comments, Turn Diffs, Git VCS stage/commit/push
 * - [OrchestrationAndSideChannelStore]: Overview, `/btw` Side Questions, Swarm Board, Queued Messages, Voice Mode
 * - [SettingsAndCustomizationStore]: Model/Mode/Effort/Agent catalog, Quota, Permissions, Customizations, Appearance
 */
public class AntigravityCoreCoordinator(
    private val secretStore: SecretStore = InMemorySecretStore(),
    networkMonitor: NetworkReachabilityMonitoring = NoopNetworkReachabilityMonitor(),
    private val powerStateProvider: PowerStateProviding = StaticPowerStateProvider(),
    preferencesStore: KeyValuePreferencesStore = InMemoryPreferencesStore(),
    private val projectionStorage: ProjectionStoragePort = InMemoryProjectionStorage(),
    private val scope: CoroutineScope = CoroutineScope(
        SupervisorJob() + Dispatchers.Default + CoroutineExceptionHandler { _, _ ->
            // Prevent uncaught background coroutine exceptions from aborting Kotlin/Native via propagateExceptionFinalResort.
        }
    ),
    private val autoPreloadConversations: Boolean = true,
    private val enableForegroundHeartbeatLoop: Boolean = true,
    private val enablePostConnectHydration: Boolean = true,
    private val liveCookieProvider: LiveCookieProvider? = null,
    clientFactory: (
        host: RemoteHostInstance,
        csrfToken: String?,
        sessionCookie: String?,
        authUser: String?,
        resolvedInstanceUuid: String?,
        relayApiKey: String?,
        tlsConfig: TlsEngineConfig,
    ) -> AntigravityKmpRpcClient = { host, csrf, cookie, authUser, resolvedUuid, relayApiKey, tlsConfig ->
        AntigravityKmpRpcClient(
            host = host,
            csrfToken = csrf,
            sessionCookie = cookie,
            authUser = authUser,
            resolvedInstanceUuid = resolvedUuid,
            relayApiKey = relayApiKey,
            tlsConfig = tlsConfig,
            onSetCookieReceived = { originUrl, setCookies ->
                liveCookieProvider?.applySetCookieHeaders(originUrl, setCookies)
            },
            onSilentSessionRenew = { originUrl, reason ->
                liveCookieProvider?.renewSessionSilently(originUrl, reason)
            },
        )
    },
) {
    private var nextActionFeedbackRevision: Long = 0L
    private var unreadBatchWriteGeneration: Long = 0L
    private val _currentActionFeedback = MutableStateFlow<ActionFeedback?>(null)
    public val currentActionFeedback: StateFlow<ActionFeedback?> = _currentActionFeedback.asStateFlow()
    private var currentActionFeedbackHandler: (() -> Unit)? = null

    /** How a toast ends its act, with the id of that toast, until it is felt. */
    @kotlin.concurrent.Volatile
    private var unfeltActionFeedback: Pair<String, ActionFeedbackFeel>? = null

    /** The act that failed last was felt. What its Retry brings isn't. */
    @kotlin.concurrent.Volatile
    private var isLastFailureFelt: Boolean = false
    private var actionFeedbackDismissJob: Job? = null
    private var isScreenReaderOn: Boolean = false
    @kotlin.concurrent.Volatile
    private var pulledReconnect: Deferred<Boolean>? = null
    private var automationsAfterReconnect: Job? = null
    private var conversationAfterReconnect: Job? = null
    private var isActionFeedbackHeld: Boolean = false
    private val pendingActionFeedbackJobs = mutableMapOf<String, Job>()
    internal var actionFeedbackPendingDelayMs: Long = ActionFeedback.PENDING_SPINNER_DELAY_MS
    private var pendingActionFeedbackHold: Job? = null
    internal var actionFeedbackAutoDismissEnabled: Boolean = true
    private var hostSwitchJob: Job? = null
    @kotlin.concurrent.Volatile
    private var hostSwitchGeneration: Long = 0L
    public val deviceSwitchTelemetry: DeviceSwitchTelemetryRecorder = DeviceSwitchTelemetryRecorder()
    private val cachedSlashCommandsByHostId = MutableStateFlow<Map<String, List<SlashCommandItem>>>(emptyMap())
    private val slashCatalogByScopeKey = MutableStateFlow<Map<String, SlashCatalogEntry>>(emptyMap())
    private val slashRefreshFlights = MutableStateFlow<List<SlashRefreshFlight>>(emptyList())
    private val slashRefreshMutex = Mutex()
    private val cachedPermissionsByHostId = MutableStateFlow<Map<String, SyncedPermissionSettingsSnapshot>>(emptyMap())
    private val backgroundProjectIndexJobsByHostKey = MutableStateFlow<Map<String, Job>>(emptyMap())
    private val auxiliaryMetadataJobByHostKey = MutableStateFlow<Map<String, Job>>(emptyMap())
    private var postConnectSyncJob: Job? = null
    private var cloudBackfillJob: Job? = null
    private var connectivityHeartbeatJob: Job? = null
    @kotlin.concurrent.Volatile
    private var isSleepingInOnlineHeartbeat: Boolean = false
    private var proactiveCookieRenewalJob: Job? = null
    private val proactiveCookieRenewalMutex = Mutex()
    private var lastProactiveCookieRenewalAttemptAtMs: Long = 0L
    internal var proactiveCookieRenewalIntervalMs: Long = DEFAULT_PROACTIVE_COOKIE_RENEWAL_INTERVAL_MS
    internal var cookieExpiryLeadTimeMs: Long = DEFAULT_COOKIE_EXPIRY_LEAD_TIME_MS
    internal var proactiveExpiryRetryCooldownMs: Long = DEFAULT_EXPIRY_RETRY_COOLDOWN_MS
    private var streamErrorProbeJob: Job? = null
    private val unsentTombstoneDismissJobs = MutableStateFlow<Map<String, Job>>(emptyMap())
    private val inFlightServerQueueIds = MutableStateFlow<Set<String>>(emptySet())
    private val pendingDeletedServerQueueIds = MutableStateFlow<Set<String>>(emptySet())
    private val pendingDeletedClientQueueIds = MutableStateFlow<Set<String>>(emptySet())
    private val heldForEditServerQueueIdsByCascadeId = MutableStateFlow<Map<String, Set<String>>>(emptyMap())
    private val queueServerMutationMutex = Mutex()
    private val persistQueuedMessagesMutex = Mutex()
    public var unsentTombstoneAutoDismissDelayMs: Long = DEFAULT_UNSENT_TOMBSTONE_TTL_MS
    internal var outboxBackoffDelaysMs: List<Long> = OutboxRetryPolicy.BACKOFF_DELAYS_MS
        set(value) {
            field = value
            chatStore.outboxBackoffDelaysMs = value
        }
    private var cloudTriggerOAuthPollJob: Job? = null
    private var repoBranchPeriodicRefreshJob: Job? = null
    private var activePeriodicBranchRepoKey: String? = null
    private var activePeriodicBranchIntervalMs: Long = 0L
    private var summaryStreamEnabled: Boolean = true
    private var lastBackendActivityAtMs: Long = 0L
    private var lastRelayTopologyProbeAtMs: Long = 0L
    private val relayTopologyEpoch = MutableStateFlow(0L)
    private var lastFullSyncAtMs: Long = 0L
    private var lastCloudActiveSyncAtMs: Long = 0L
    private var consecutiveSyncFailures: Int = 0
    private var lastStreamErrorProbeAtMs: Long = 0L
    internal var streamErrorDebounceMs: Long = 2_000L
    private var lastBackgroundedAtMs: Long? = null
    internal var briefBackgroundResumeWindowMs: Long = 25_000L
    internal var briefResumeSkipFullSyncMs: Long = 30_000L
    internal var softOfflineConfirmDelayMs: Long = ConnectionPowerPolicy.SOFT_OFFLINE_RECHECK_DELAY_MS
    internal var networkHandoffSettleMs: Long = ConnectionPowerPolicy.NETWORK_HANDOFF_SETTLE_MS
    private val relayOfflineEpoch = MutableStateFlow(0L)
    private val activeLocalSendCount = MutableStateFlow(0)

    public data class StreamingIdleGraceState(
        public val cascadeId: String? = null,
        public val deadlineEpochMs: Long = 0L,
    )
    internal var streamingIdleGraceDurationMs: Long = 1_800L
    internal var streamingHysteresisClockMs: () -> Long = { currentTimeMillis() }
    internal var slashCatalogClockMs: () -> Long = { currentTimeMillis() }
    internal var enableStreamingHysteresisInVerificationMode: Boolean = false
    private var lastObservedRawStreamingCascadeId: String? = null
    private var streamingIdleGraceJob: Job? = null
    private val _streamingIdleGraceState = MutableStateFlow(StreamingIdleGraceState())
    public val streamingIdleGraceState: StateFlow<StreamingIdleGraceState> = _streamingIdleGraceState.asStateFlow()

    private val _liveChatUpdates = MutableSharedFlow<AgentStateLiveUpdate>(
        replay = 1,
        extraBufferCapacity = 32,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    public val liveChatUpdates: SharedFlow<AgentStateLiveUpdate> = _liveChatUpdates.asSharedFlow()

    private val _notificationEvents = MutableSharedFlow<ConversationNotificationEvent>(
        replay = 0,
        extraBufferCapacity = 32,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    public val notificationEvents: SharedFlow<ConversationNotificationEvent> = _notificationEvents.asSharedFlow()

    private val _userTaskDispatchEvents = MutableSharedFlow<Unit>(
        replay = 0,
        extraBufferCapacity = 16,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    public val userTaskDispatchEvents: SharedFlow<Unit> = _userTaskDispatchEvents.asSharedFlow()

    public fun notifyUserTaskDispatched() {
        _userTaskDispatchEvents.tryEmit(Unit)
    }
    private val isAppInForegroundState = MutableStateFlow(true)
    /** Conversations the person stopped, with the number of the last message then, if it was known. */
    private val manualStops = MutableStateFlow<Map<String, Int?>>(emptyMap())
    private val lastNotifiedSignatureByCascadeId = MutableStateFlow<Map<String, String>>(emptyMap())
    private val notificationEventSeq = MutableStateFlow(0L)
    private var liveChatStreamJob: Job? = null
    private var lastChatFrame: Triple<String, String?, Long>? = null

    /** Only suppress redundant summary reads. Recovery, manual refresh and the watchdog bypass this. */
    public fun hasFreshRunningTail(cascadeId: String, host: String?, stepCount: Int): Boolean {
        val frame = lastChatFrame ?: return false
        if (frame.first != cascadeId || frame.second != host || liveChatStreamCascadeId != cascadeId ||
            liveChatStreamJob?.isActive != true || currentTimeMillis() - frame.third !in 0L until 8_000L
        ) return false
        val confirmed = chatStore.confirmedServerSteps(cascadeId)
        return stepCount > 0 && CascadeStep.coveredStepExtent(confirmed) == stepCount
    }
    internal var liveChatStreamCascadeId: String? = null
        private set
    private var liveChatStreamIsCloud: Boolean = false
    private var liveChatStreamInstanceUuidOverride: String? = null
    private var suspendedLiveChatTarget: Triple<String, Boolean, String?>? = null
    /** Changes whenever the live chat stream is started, or stopped by the app. Late work compares it before it restarts the stream. */
    private val liveChatStreamEpoch = MutableStateFlow(0L)
    internal var liveStreamActiveStallPollMsOverride: Long? = null
    internal var liveStreamIdleCatchUpPollMsOverride: Long? = null
    internal var liveStreamInitialFrameTimeoutMsOverride: Long? = null
    private val optimisticSendActiveUntilMsByCascadeId = MutableStateFlow<Map<String, Long>>(emptyMap())
    // Navigation-only metadata. Never insert a coordinator's steps or annotations into the worker.
    private val workerRoutes get() = conversationSyncStore.workerRoutes

    public fun bindSwarmWorker(workerId: String, workerName: String, desktopUuid: String, hostName: String?) {
        val uuid = desktopUuid.trim()
        if (workerId.isBlank() || uuid.isEmpty() || uuid == "auto" || uuid == "unpaired") return
        val route = CascadeSummary(
            cascadeId = workerId, title = "@$workerName", projectSlug = "", workspaceUri = "",
            branchName = "", status = CortexStepStatus.UNSPECIFIED, stepCount = 0,
            currentStepIndex = 0, totalSteps = 0, modelLabel = "", isCloud = false,
            originInstanceUuid = uuid, originHostName = hostName,
        )
        workerRoutes.update { it + (workerId to route) }
    }

    public fun withSwarmOwner(cascadeId: String, summary: CascadeSummary?): CascadeSummary? {
        val route = workerRoutes.value[cascadeId] ?: return summary
        if (summary == null || summary.cascadeId != cascadeId) return route
        if (summary.isCloud) return summary
        return summary.copy(originInstanceUuid = route.originInstanceUuid, originHostName = route.originHostName)
    }

    public fun routingSummary(cascadeId: String): CascadeSummary? = withSwarmOwner(
        cascadeId,
        conversationSyncStore.state.value.summaries.firstOrNull {
            it.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, cascadeId)
        },
    )

    private val knownCloudCascadeIds = MutableStateFlow<Set<String>>(emptySet())

    private val preloadMutex = Mutex()
    private val inFlightEarlierPageMutex = Mutex()
    private val inFlightEarlierPageRequests = linkedMapOf<String, CompletableDeferred<List<CascadeStep>>>()
    private val activeEarlierPageJobsByCascadeId = MutableStateFlow<Map<String, Set<Job>>>(emptyMap())
    private val activePeerSyncJobsByKey = MutableStateFlow<Map<String, Job>>(emptyMap())
    private val failedPeerSyncKeys = MutableStateFlow<Set<String>>(emptySet())
    private val consecutiveLightTimeoutsByHostKey = MutableStateFlow<Map<String, Int>>(emptyMap())
    private val _lastHistoryPageDeadlineTelemetry = MutableStateFlow<OperationDeadlineTelemetrySnapshot?>(null)
    public val lastHistoryPageDeadlineTelemetry: StateFlow<OperationDeadlineTelemetrySnapshot?> =
        _lastHistoryPageDeadlineTelemetry.asStateFlow()
    private val _historyPageUxHintActiveByCascadeId = MutableStateFlow<Set<String>>(emptySet())
    public val historyPageUxHintActiveByCascadeId: StateFlow<Set<String>> =
        _historyPageUxHintActiveByCascadeId.asStateFlow()
    private val _lastFirstOpenDeadlineTelemetry = MutableStateFlow<OperationDeadlineTelemetrySnapshot?>(null)
    public val lastFirstOpenDeadlineTelemetry: StateFlow<OperationDeadlineTelemetrySnapshot?> =
        _lastFirstOpenDeadlineTelemetry.asStateFlow()
    private val activeWireRepairJobsByCascadeId = MutableStateFlow<Map<String, Job>>(emptyMap())
    internal var firstOpenBudgetTotalMsOverrideForTesting: Long? = null
    internal var firstOpenUxHintAfterMsOverrideForTesting: Long? = null
    internal var backgroundWireRepairDelayMsForTesting: Long = 0L
    internal var backgroundWireRepairFailForTesting: Boolean = false
    internal var deadlineClockMs: () -> Long = OperationDeadlineBudget::defaultMonotonicClockMs
    internal var isCircuitOpenOverrideForTesting: ((hostKey: String) -> Boolean)? = null
    internal fun setConsecutiveLightTimeoutsForTesting(hostKey: String, count: Int) {
        consecutiveLightTimeoutsByHostKey.update { it + (hostKey to count.coerceAtLeast(0)) }
    }
    private val preloadQueue = ArrayDeque<String>()
    private val preloadAttemptedAtMs = mutableMapOf<String, Long>()
    private val completedPreloadedVersionByCascadeId = mutableMapOf<String, String>()
    private val runningPreloadLastFetchedAtMs = mutableMapOf<String, Long>()
    private val unreadablePreloadCascadeIds = hashSetOf<String>()
    private var unreadablePreloadHostGeneration: Long = 0L
    private val activePreloadJobsByCascadeId = linkedMapOf<String, Job>()
    private var preloadWorkerJob: Job? = null
    private var deferredPreloadScheduleJob: Job? = null
    private val deferredPreloadPriorityIds = MutableStateFlow<List<String>>(emptyList())
    private val activeForegroundSyncCount = MutableStateFlow(0)
    private val activeInteractiveRequestCount = MutableStateFlow(0)
    private val uiBusyForPreload = MutableStateFlow(false)
    internal var coldStartSettlingUntilMs: Long = 0L
    internal var recoveryPreloadQuietUntilMs: Long = 0L

    /** Unified P0..P5 task & network scheduler governing per-host budgets and speculative gating. */
    public val taskScheduler: UnifiedTaskNetworkScheduler = UnifiedTaskNetworkScheduler()

    /** Single source of truth for approval discovery, anti-overwrite protection, and bounded running catch-up. */
    public val approvalSyncCoordinator: ApprovalSyncCoordinator = ApprovalSyncCoordinator()

    private var boundedApprovalCatchUpJob: Job? = null
    private var networkPathReconnectJob: Job? = null
    // Multiple triggers (foreground, stream and periodic sync) share the same admission limit.
    private val catchUpConcurrency = Semaphore(1)
    @kotlin.concurrent.Volatile
    private var pendingCatchUpRerun: Pair<CatchUpReason, String?>? = null

    /**
     * Unified monotonic-clock history paging & prefetch policy/engine coordinating post-entry idle,
     * scroll-toward-older, and explicit top/retry triggers through one coalesced in-flight table.
     */
    public val historyPagingEngine: ChatHistoryScrollPagingEngine by lazy {
        ChatHistoryScrollPagingEngine(
            taskScheduler = taskScheduler,
            dispatcher = workDispatcher,
        )
    }

    /** Bounded end-side decode/I/O/UI backpressure controller wired to [taskScheduler]. */
    public val streamBackpressureController: StreamBackpressureController = StreamBackpressureController(
        onBackpressureChanged = { pendingBacklog, _ ->
            scope.launch {
                try {
                    taskScheduler.updateDecodeBacklog(pendingDecodeCount = pendingBacklog)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    // Best-effort reverse backpressure update.
                }
            }
        },
    )

    private fun activeSchedulerHostKey(instanceUuidOverride: String? = null): String {
        val overrideId = instanceUuidOverride?.trim()?.takeIf { it.isNotEmpty() }
        val host = connectionStore.state.value.activeHost
        val key = overrideId ?: host?.instanceId?.trim()?.takeIf { it.isNotEmpty() } ?: host?.endpointUrl ?: "default-host"
        return key
    }

    private suspend fun preemptBackgroundWorkForInteractive(cascadeId: String?) {
        preemptNonTargetPreloads(keepCascadeId = cascadeId, targetCascadeId = cascadeId)
        val activeCatchUp = boundedApprovalCatchUpJob
        if (activeCatchUp?.isActive == true) {
            activeCatchUp.cancel()
        }
    }

    private suspend inline fun <T> withInteractivePriority(
        cascadeId: String?,
        crossinline block: suspend () -> T,
    ): T {
        activeInteractiveRequestCount.update { it + 1 }
        return try {
            preemptBackgroundWorkForInteractive(cascadeId)
            block()
        } finally {
            activeInteractiveRequestCount.update { (it - 1).coerceAtLeast(0) }
        }
    }

    /** Marks the cold-start settling window so background preload stays paused during app launch. */
    public fun markColdStartSettling(durationMs: Long = 2_500L) {
        coldStartSettlingUntilMs = currentTimeMillis() + durationMs.coerceAtLeast(0L)
    }

    /**
     * Signals active UI interaction (scroll dragging, drawer animation, or route transition) so
     * background preload workers yield CPU and network bandwidth immediately.
     */
    public fun setUiBusyForPreload(busy: Boolean) {
        uiBusyForPreload.value = busy
    }

    /**
     * Classifies the active network path into one of the five [NetworkQualityTier] budgets
     * using isolated lightweight control RTT, timeout rate, cellular/low-data flags, and tunnel health.
     */
    @Throws(Throwable::class)
    public suspend fun currentNetworkBudget(): NetworkQualityBudget {
        val conn = connectionStore.state.value
        val client = connectionStore.activeClient()
        val lowPower = powerStateProvider.isLowPowerModeEnabled
        val speculativeAllowed = ConnectionPowerPolicy.enableSpeculativePreload
        val baseBudget = if (client != null) {
            client.currentNetworkBudget(
                isReachable = conn.isDeviceNetworkReachable && !conn.isNetworkingSuspended,
                isExpensiveOrCellular = conn.isNetworkExpensive || (conn.isNetworkExpensiveOrConstrained && !conn.isNetworkConstrained),
                isConstrainedLowData = conn.isNetworkConstrained,
            )
        } else if (!conn.isDeviceNetworkReachable || conn.isNetworkingSuspended) {
            NetworkQualityBudget.forTier(NetworkQualityTier.VERY_WEAK)
        } else if (conn.isNetworkConstrained) {
            NetworkQualityBudget.forTier(NetworkQualityTier.WEAK)
        } else if (conn.isNetworkExpensive || conn.isNetworkExpensiveOrConstrained) {
            NetworkQualityBudget.forTier(NetworkQualityTier.CELLULAR_5G)
        } else {
            NetworkQualityBudget.forTier(NetworkQualityTier.NORMAL_WIFI)
        }
        return if (lowPower || !speculativeAllowed) {
            baseBudget.withoutSpeculativePreload()
        } else {
            baseBudget
        }
    }

    /**
     * Returns the adaptive on-demand history page size (`50 / 30 / 20 / 10 / 5`), dynamically
     * scaled down for media/log-heavy chats via EWMA bytes-per-step.
     */
    @Throws(Throwable::class)
    public suspend fun recommendedHistoryPageSize(): Int {
        val budget = currentNetworkBudget()
        val client = connectionStore.activeClient()
        return client?.networkQualityTracker?.effectiveStepWindow(
            requestedSteps = budget.historyPageSteps,
            budget = budget,
            isPreload = false,
        ) ?: budget.historyPageSteps
    }

    @Throws(Throwable::class)
    public suspend fun viewportHistoryPageSize(cascadeId: String, before: Int, speculative: Boolean): Int {
        val budget = currentNetworkBudget()
        val tracker = connectionStore.activeClient()?.networkQualityTracker
        // Mirror iOS parity: start from the adaptive tier's full interactive page size
        // (120 / 90 / 60 / 10 / 5, byte-budgeted) and ONLY widen via ChatViewportHistory
        // when the leading edge is a sparse process-only band — never shrink fast Wi-Fi
        // pages down to 15..50 steps.
        val baseSteps = tracker?.effectiveStepWindow(
            requestedSteps = budget.historyPageSteps,
            budget = budget,
            isPreload = false,
            cascadeId = cascadeId,
        ) ?: budget.historyPageSteps
        if (budget.tier.rank <= NetworkQualityTier.NORMAL_WIFI.rank && budget.allowBackgroundPreload) {
            val expandedRequested = ChatViewportHistory.olderPageSize(
                steps = chatStore.state.value.stepsByCascadeId[cascadeId].orEmpty(),
                cachedRangeSteps = chatStore.cachedRangeSteps(cascadeId),
                before = before,
                fallback = budget.historyPageSteps,
            )
            if (expandedRequested > budget.historyPageSteps) {
                val expandedSteps = tracker?.effectiveStepWindow(
                    requestedSteps = expandedRequested,
                    budget = budget,
                    isPreload = speculative,
                    cascadeId = cascadeId,
                ) ?: expandedRequested
                return maxOf(baseSteps, expandedSteps)
            }
        } else if (!speculative &&
            (budget.tier == NetworkQualityTier.WEAK || budget.tier == NetworkQualityTier.VERY_WEAK)
        ) {
            // Explicit user-driven loads on WEAK/VERY_WEAK still widen across sparse process-only
            // bands (capped at 30 / 20 steps and strictly bounded by 256 KiB / 128 KiB byte budgets)
            // so users never hit 0-bubble empty spins when scrolling past tool-call bursts.
            val weakCap = if (budget.tier == NetworkQualityTier.WEAK) 30 else 20
            val expandedRequested = ChatViewportHistory.olderPageSize(
                steps = chatStore.state.value.stepsByCascadeId[cascadeId].orEmpty(),
                cachedRangeSteps = chatStore.cachedRangeSteps(cascadeId),
                before = before,
                fallback = budget.historyPageSteps,
            ).coerceAtMost(weakCap)
            if (expandedRequested > budget.historyPageSteps) {
                val expandedSteps = tracker?.effectiveStepWindow(
                    requestedSteps = expandedRequested,
                    budget = budget,
                    isPreload = false,
                    cascadeId = cascadeId,
                ) ?: expandedRequested
                return maxOf(baseSteps, expandedSteps)
            }
        }
        return baseSteps
    }

    private val historyBrowsingActiveForPreload = MutableStateFlow(false)

    public fun setHistoryBrowsingActiveForPreload(active: Boolean) {
        historyBrowsingActiveForPreload.value = active
    }

    /**
     * Returns `true` only when device CPU, thermal, memory, power, UI interaction, foreground sync,
     * cold-start settling, and network quality tier all permit background smart preloading.
     */
    @Throws(Throwable::class)
    public suspend fun isDeviceResourceIdleForPreload(nowMs: Long = currentTimeMillis()): Boolean {
        if (!ConnectionPowerPolicy.enableSpeculativePreload) return false
        if (powerStateProvider.isLowPowerModeEnabled) return false
        if (powerStateProvider.isThermalThrottled) return false
        if (powerStateProvider.isMemoryUnderPressure) return false
        if (streamBackpressureController.diagnosticsSnapshotUnsafe().isBackpressureActive) return false
        if (uiBusyForPreload.value) return false
        if (historyBrowsingActiveForPreload.value) return false
        if (historyPagingEngine.hasAnyInFlightHistoryOperations()) return false
        if (activeInteractiveRequestCount.value > 0) return false
        if (activeForegroundSyncCount.value > 0) return false
        if (nowMs < coldStartSettlingUntilMs) return false
        if (nowMs < recoveryPreloadQuietUntilMs) return false
        val conn = connectionStore.state.value
        if (!conn.isConnected || conn.isNetworkingSuspended || !conn.isDeviceNetworkReachable) return false
        return currentNetworkBudget().allowBackgroundPreload
    }
    private var lastBackgroundAutomationsSyncMs: Long = 0L
    private val backgroundAutomationsSyncIntervalMs: Long = 120_000L
    /** Scope (`host|workspaces`) whose commands are in `liveSlashCommands`. */
    private var lastSlashCommandsScopeKey: String? = null
    /** Scope the user last opened `/` for. Background refreshes of other scopes only fill the cache. */
    private var slashMenuScopeKey: String? = null
    private var lastSlashCommandsIncomplete: Boolean = false
    private var lastSlashCommandsFailedSyncMs: Long = 0L
    private var lastSlashCommandsFailedScopeKey: String? = null

    private fun scheduleQuietBackgroundAutomationsRefresh(force: Boolean = false) {
        if (!enablePostConnectHydration || isVerificationMode) return
        val nowMs = currentTimeMillis()
        if (!force &&
            lastBackgroundAutomationsSyncMs > 0L &&
            (nowMs - lastBackgroundAutomationsSyncMs) < backgroundAutomationsSyncIntervalMs
        ) {
            return
        }
        lastBackgroundAutomationsSyncMs = nowMs
        scope.launch {
            try {
                refreshAutomations(silent = true)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Best-effort background Automations pre-sync; explicit open/pull-to-refresh surfaces errors.
            }
        }
    }
    private val githubPrStatusClient = GitHubPullRequestStatusClient()
    internal var githubPrStatusClientOverride: GitHubPullRequestStatusClient? = null
    private val appReleaseUpdateChecker = AppReleaseUpdateChecker()
    internal var appReleaseUpdateCheckerOverride: AppReleaseUpdateChecker? = null
    private val _latestAppUpdateResult = MutableStateFlow<AppUpdateCheckResult?>(null)
    public val latestAppUpdateResult: StateFlow<AppUpdateCheckResult?> = _latestAppUpdateResult.asStateFlow()
    private val externallyOpenedPrKeys = MutableStateFlow<Set<String>>(emptySet())

    private val workDispatcher: CoroutineDispatcher =
        (scope.coroutineContext[ContinuationInterceptor] as? CoroutineDispatcher) ?: Dispatchers.Default

    private val effectiveGithubPrStatusClient: GitHubPullRequestStatusClient
        get() = githubPrStatusClientOverride ?: githubPrStatusClient

    private val effectiveAppReleaseUpdateChecker: AppReleaseUpdateChecker
        get() = appReleaseUpdateCheckerOverride ?: appReleaseUpdateChecker

    private val skillInventoryCache = SkillInventoryCache(
        load = projectionStorage::loadSkillInventories,
        save = projectionStorage::saveSkillInventories,
    )

    public val connectionStore: ConnectionDomainStore = ConnectionDomainStore(
        secretStore = secretStore,
        networkMonitor = networkMonitor,
        powerStateProvider = powerStateProvider,
        preferencesStore = preferencesStore,
        projectionStorage = projectionStorage,
        liveCookieProvider = liveCookieProvider,
        clientFactory = clientFactory,
    ).also { store ->
        store.onNetworkRecovered = { handleNetworkRecovered() }
        store.onNetworkPathChanged = {
            scope.launch {
                try {
                    taskScheduler.resetNetworkMeasurements()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    store.recordDiagnosticEvent("network-measurements-reset-failed", e.message ?: "unknown")
                }
            }
        }
        store.taskSchedulerProvider = { taskScheduler }
        store.skillInventoryCache = skillInventoryCache
    }

    /** Per-host business sync health tracker separating transport from verified data freshness. */
    public val hostSyncHealthTracker: HostSyncHealthTracker
        get() = connectionStore.hostSyncHealthTracker

    /** Observable per-host business sync health map for Home & Diagnostics UI. */
    public val hostSyncHealthFlow: StateFlow<Map<String, HostSyncHealth>>
        get() = connectionStore.hostSyncHealthTracker.hostsFlow

    /**
     * Monotonic connect generation for the latest handshake attempt on [connectionStore].
     * Bridges (e.g. iOS AsyncStream observer) compare incoming [ConnectionState.connectGeneration]
     * against this watermark so stale pre-handshake snapshots can never flip a newly-online host offline.
     */
    public fun currentConnectGeneration(): Long = connectionStore.currentConnectGeneration()

    private val hostReconnectSupervisor = HostReconnectSupervisor(
        scope = scope,
        dispatcher = workDispatcher,
        tracker = hostSyncHealthTracker,
        canProbe = combine(connectionStore.state, isAppInForegroundState) { conn, isForeground ->
            isForeground && conn.isDeviceNetworkReachable && !conn.isNetworkingSuspended
        },
        clockMs = { deadlineClockMs() },
        probe = { hostId, budget ->
            // A running handshake already asks the host, so this waits for its answer first.
            withTimeoutOrNull(budget.remainingMs()) { connectionStore.state.first { !it.isConnecting } }
            // A direct connection only knows its own computer, so its answer says nothing about another one.
            val canAsk = connectionStore.state.value.activeHost?.let {
                it.channel == RemoteConnectionChannel.CLOUD_RELAY || it.instanceId == hostId
            } != false
            if (canAsk && !budget.isExhausted() && hostSyncHealthTracker.snapshot(hostId).reconnecting) {
                connectionStore.probeHostReachabilityInternal(
                    allowCrossHostFallback = false,
                    verifyEndToEnd = true,
                    deferOfflineTransition = true,
                    targetHostId = hostId,
                    deadlineBudget = budget,
                    prioritizeSelectedTargetOnly = true,
                )
            }
        },
    ).also { supervisor ->
        hostSyncHealthTracker.onReconnectStarted = { hostId -> if (!isVerificationMode) supervisor.start(hostId) }
        hostSyncHealthTracker.onHostReachable = { hostId -> recheckPendingApprovals(hostId) }
    }

    public val conversationSyncStore: ConversationSyncStore = ConversationSyncStore(
        scope = scope,
        projectionStorage = projectionStorage,
        onSummaryTransitions = ::handleSummaryTransitions,
        preferencesStore = preferencesStore,
    ).also { store ->
        approvalSyncCoordinator.hasApprovalPush = { it in store.approvalPushHosts.value }
        store.approvalSyncCoordinator = approvalSyncCoordinator
        store.hostSyncHealthTracker = connectionStore.hostSyncHealthTracker
        store.onForegroundViewedActivitySettled = { summary ->
            markConversationViewedInternal(cascadeId = summary.cascadeId, forceRemoteSync = true)
        }
        approvalSyncCoordinator.onImmediateVerificationNeeded = { verifyHostId ->
            scheduleBoundedRunningApprovalCatchUp(
                reason = CatchUpReason.KNOWN_APPROVAL_REVERIFY,
                targetHostId = verifyHostId,
                maxItems = 6,
            )
        }
    }

    private val conversationListRecoveryJob: Job = ConversationListRecovery(
        scope = scope,
        failedListStartedAtMs = conversationSyncStore.state.map { it.failedListStartedAtByHostKey },
        signsOfLife = { hostKey -> connectionStore.heartbeatArbiter.signsOfLife(hostKey.removePrefix(HOST_KEY_PREFIX)) },
        isRefreshAllowed = { hostKey -> connectionStore.state.map { canRepeatFailedList(it, hostKey) } },
        refresh = ::repeatFailedList,
        onStopped = { e -> connectionStore.recordDiagnosticEvent("list-recovery-stopped", e.message ?: "unknown") },
    ).start()

    /** Only computers on screen are worth the traffic. Switching to another one refreshes it anyway. */
    private fun canRepeatFailedList(conn: ConnectionState, hostKey: String): Boolean {
        val isOnScreen = when (val scope = conn.selectedHostScope) {
            is AgentsHostFilterScope.LocalHost -> HOST_KEY_PREFIX + scope.id == hostKey
            AgentsHostFilterScope.AllHosts -> true
            AgentsHostFilterScope.AntigravityCloud -> false
        }
        // A refresh that outlives the removal of its computer must not make the app ask that one again.
        val isListed = HOST_KEY_PREFIX + conn.activeHost?.instanceId == hostKey ||
            conn.availableRelayInstances.any { HOST_KEY_PREFIX + it.uuid == hostKey } ||
            conn.knownHosts.any { HOST_KEY_PREFIX + it.instanceId == hostKey }
        return isOnScreen && isListed && !isVerificationMode && !conn.isNetworkingSuspended && conn.isDeviceNetworkReachable &&
            conn.hasPairedBackend && !conn.isConnecting && !conn.requiresCloudSignIn
    }

    /** Leaves the online state of the computer alone: a background attempt is no reason to call it offline. */
    private suspend fun repeatFailedList(hostKey: String) {
        val hostId = hostKey.removePrefix(HOST_KEY_PREFIX)
        val client = connectionStore.activeClient() ?: return
        val conn = connectionStore.state.value
        val activeHost = conn.activeHost ?: return
        val name = conn.availableRelayInstances.firstOrNull { it.uuid == hostId }?.name
            ?: conn.knownHosts.firstOrNull { it.instanceId == hostId }?.hostname
            ?: activeHost.hostname
        val hasList = try {
            pullListInBackground(
                client = client,
                hostId = hostId,
                hostName = name,
                fallbackHost = activeHost,
                capturedHostGen = hostSwitchGeneration,
                includeJetboxSnapshot = !conversationSyncStore.hasHealthySummaryStreamForTarget(hostId),
            )
        } catch (e: AntigravityRpcError.Unauthorized) {
            handleSummaryStreamError(e)
            throw e
        }
        if (hasList && !isListMissing(hostId)) {
            failedPeerSyncKeys.update { it - peerSyncKey(hostId) }
            recordVerifiedList(hostId)
        }
    }

    private suspend fun recordVerifiedList(hostId: String) {
        val nowMs = currentTimeMillis()
        hostSyncHealthTracker.recordSummaryVerified(hostId = hostId, fromCache = false, nowMs = nowMs)
        approvalSyncCoordinator.onSummaryBatchReceived(
            hostId = hostId,
            summaries = conversationSyncStore.state.value.summaries.filter {
                !it.isCloud && (it.originInstanceUuid.isNullOrBlank() || it.originInstanceUuid == hostId)
            },
            generation = hostSyncHealthTracker.currentGeneration(hostId),
            source = ApprovalDiscoverySource.SUMMARY_RPC,
            nowMs = nowMs,
        )
    }

    /** Returns whether the conversation list arrived, or no longer matters because the user moved on. */
    private suspend fun pullListInBackground(
        client: AntigravityKmpRpcClient,
        hostId: String,
        hostName: String,
        fallbackHost: RemoteHostInstance,
        capturedHostGen: Long,
        includeJetboxSnapshot: Boolean,
    ): Boolean {
        val host = connectionStore.state.value.knownHosts.firstOrNull { it.instanceId == hostId }
            ?: fallbackHost.copy(instanceId = hostId, hostname = hostName)
        val result = conversationSyncStore.refreshWorkspacesAndSummaries(
            client = client,
            host = host,
            hostScope = AgentsHostFilterScope.LocalHost(id = hostId, name = hostName),
            skipRelayListRefresh = true,
            includeJetboxSnapshot = includeJetboxSnapshot,
        )
        if (hostSwitchGeneration != capturedHostGen) return true
        if (result.succeededInstanceUuids.isEmpty()) return false
        lastBackendActivityAtMs = currentTimeMillis()
        // The user may have picked another computer during the download, so ask for the selection now.
        reconcileSelectedProjectForScope(connectionStore.state.value.selectedHostScope)
        settingsStore.syncConversationPermissionPresetsFromSummaries(conversationSyncStore.state.value.summaries)
        return !isListMissing(hostId)
    }

    private fun isListMissing(hostId: String): Boolean =
        HOST_KEY_PREFIX + hostId in conversationSyncStore.state.value.failedListStartedAtByHostKey

    public val chatStore: CascadeChatDomainStore = CascadeChatDomainStore(
        projectionStorage = projectionStorage,
        preferencesStore = preferencesStore,
        onCapabilityError = ::reportCapabilityError,
        onActiveCascadeChanged = { cid ->
            conversationSyncStore.setActiveViewedCascadeId(cid)
        },
        workDispatcher = workDispatcher,
        language = ::appLanguage,
        computerName = ::conversationComputerName,
    ).also { store ->
        store.summaryCacheMetadataProvider = { cid ->
            val summary = conversationSyncStore.state.value.summaries.firstOrNull {
                it.cascadeId == cid || AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, cid)
            }
            if (summary != null) {
                CascadeChatDomainStore.SummaryCacheMetadata(
                    status = summary.status,
                    isUnread = summary.isUnread,
                    isPinned = summary.isPinned,
                    isArchived = summary.isArchived,
                    isOriginHostOffline = !isHostOnlineForSummary(summary),
                )
            } else {
                null
            }
        }
        projectionStorage.setProtectedCascadeIdsProvider {
            store.protectedHighValueCascadeIds()
        }
        connectionStore.taskScheduler = taskScheduler
    }

    /**
     * Handles OS memory pressure (`0` normal, `1` moderate, `2` critical) by dropping rebuildable
     * caches first (markdown AST, embed resources) and running value-tiered step-window trimming
     * while protecting Running, Waiting, Unread, Active, and Pending Outbox sessions.
     */
    public fun handleMemoryPressure(levelCode: Int) {
        val level = MemoryPressureLevel.fromCode(levelCode)
        if (level != MemoryPressureLevel.NORMAL) {
            scope.launch(workDispatcher) {
                try {
                    embedResourceCacheMutex.withLock {
                        embedResourceCache.clear()
                    }
                    orchestrationStore.trimSwarmCache(
                        protectedCascadeIds = chatStore.protectedHighValueCascadeIds(),
                        pressureLevel = level,
                    )
                } catch (c: CancellationException) {
                    throw c
                } catch (_: Throwable) {
                    // Best-effort rebuildable cache cleanup under memory pressure.
                }
            }
        }
        chatStore.enforceMemoryBudget(level)
    }

    public fun protectedHighValueCascadeIds(): Set<String> =
        chatStore.protectedHighValueCascadeIds()

    public val workspaceStore: WorkspaceAndAutomationStore = WorkspaceAndAutomationStore(
        preferencesStore = preferencesStore,
        onCapabilityError = ::reportCapabilityError,
        language = ::appLanguage,
        computerName = ::automationComputerName,
    )

    public val reviewStore: ReviewAndVcsStore = ReviewAndVcsStore(
        onCapabilityError = ::reportCapabilityError,
        language = ::appLanguage,
        failureWithoutClient = { connectionStore.state.value.failureWithoutClient },
        computerName = ::conversationComputerName,
    )

    public val turnChangesStore: TurnChangesStore = TurnChangesStore(
        language = ::appLanguage,
        computerName = ::conversationComputerName,
    )

    public val turnChangesState: StateFlow<TurnChangesState>
        get() = turnChangesStore.state

    public val orchestrationStore: OrchestrationAndSideChannelStore = OrchestrationAndSideChannelStore(
        onCapabilityError = ::reportCapabilityError,
        language = ::appLanguage,
        computerName = ::conversationComputerName,
    )

    public val settingsStore: SettingsAndCustomizationStore = SettingsAndCustomizationStore(
        preferencesStore = preferencesStore,
        onCapabilityError = ::reportCapabilityError,
    )

    public var isVerificationMode: Boolean = false
        set(value) {
            field = value
            chatStore.isVerificationMode = value
            settingsStore.persistPreferences = !value
            if (value) endLaunchDataWait()
        }

    private enum class LaunchData { OFFLINE_CACHE, STORED_COMPUTERS }

    private val missingLaunchData = MutableStateFlow(LaunchData.entries.toSet())
    private val _isLaunchDataReady = MutableStateFlow(false)

    /**
     * What is stored on the phone is read: Home can be shown as it will stay. Says nothing about a connection, and never
     * goes back to false. The launch picture lies over Home until then.
     */
    public val isLaunchDataReady: StateFlow<Boolean> = _isLaunchDataReady.asStateFlow()

    /** The two halves end in any order: returning to the app can restore the computers before the cache is read. */
    private fun onLaunchDataRead(part: LaunchData) {
        if (missingLaunchData.updateAndGet { it - part }.isEmpty()) _isLaunchDataReady.value = true
    }

    /** Nothing more is coming, whatever went wrong: the launch picture must not wait for it. */
    public fun endLaunchDataWait() {
        _isLaunchDataReady.value = true
    }

    public val isInteractiveDemoMode: Boolean
        get() = connectionStore.state.value.isDemoMode

    /**
     * Made-up data for pictures and tests, which has to look the same every time: the clock stands and nothing moves. The
     * offline demo asks no computer either ([isVerificationMode]), but it moves and goes on like the real app.
     */
    public val isPictureMode: Boolean
        get() = isVerificationMode && !isInteractiveDemoMode

    /**
     * Enters Offline Interactive Demo Mode seeded with rich sample projects, conversations,
     * structured questions, implementation plan, and turn diffs — zero network activity required.
     * Ideal for first-time exploration and App Store / Google Play review without a paired PC.
     */
    public fun enterInteractiveDemoMode() {
        chatStore.flushPendingDraftPersistence()
        EsddVerificationFixtures.seedCoordinator(this, isDemoMode = true)
        chatStore.setHomeDraftInputText("")
        chatStore.setDraftInputText("")
        workspaceStore.clearComposerChips()
    }

    /**
     * A new conversation of the offline demo, for a message written on Home: in [project], or in none, on this computer or in
     * the cloud. Returns its id; the message itself goes the usual way, through [sendMessage].
     */
    public fun startDemoConversation(title: String, project: ProjectWorkspace?, isCloud: Boolean): String {
        val now = currentTimeMillis()
        val cascadeId = "demo-$now"
        val noProject = AntigravityCloudDetector.NO_PROJECT_DISPLAY_NAME
        conversationSyncStore.upsertSummary(
            CascadeSummary(
                cascadeId = cascadeId,
                title = title,
                projectSlug = project?.id ?: if (isCloud) "cloud:$noProject" else noProject,
                workspaceUri = project?.workspaceUri.orEmpty(),
                branchName = project?.activeBranch.orEmpty(),
                status = CortexStepStatus.DONE,
                stepCount = 0,
                updatedAtEpochMs = now,
                isCloud = isCloud,
                originInstanceUuid = project?.originInstanceUuid
                    ?: connectionStore.state.value.activeHost?.instanceId?.takeUnless { isCloud },
                originHostName = project?.hostName
                    ?: connectionStore.state.value.activeHost?.hostname?.takeUnless { isCloud },
            ),
        )
        return cascadeId
    }

    /** Where nothing is at work, a message to the demo gets the one answer there is: that nobody reads it. */
    private fun answerInDemo(cascadeId: String) {
        val now = currentTimeMillis()
        val summary = conversationSyncStore.state.value.summaries.firstOrNull { it.cascadeId == cascadeId } ?: return
        if (summary.isEffectivelyRunning || approvalSyncCoordinator.isSummaryWaitingForApproval(summary)) return
        val words = OfflineDemo.replyWords(appLanguage())
        val stepCount = chatStore.appendLocally(cascadeId) { index -> OfflineDemo.reply(cascadeId, index, words, atEpochMs = now) }
        conversationSyncStore.upsertSummary(
            summary.copy(
                status = CortexStepStatus.DONE,
                stepCount = stepCount,
                lastMessagePreview = words,
                updatedAtEpochMs = now,
            ),
        )
    }

    /**
     * An answer to a request where no computer is there to say what became of it. The conversation gets it, and so does its
     * row: Home would go on asking otherwise.
     */
    public fun answerRequestLocally(
        cascadeId: String,
        stepIndex: Int,
        approved: Boolean,
        waitingInteractionKey: String? = null,
    ) {
        chatStore.resolveWaitingInteractionLocally(cascadeId, stepIndex, approved, waitingInteractionKey)
        val chat = chatStore.state.value
        val waitsForMore = chat.stepsByCascadeId[cascadeId].orEmpty().any { it.isWaitingForUser } ||
            !chat.pendingSubagentWaitingStepsByCascadeId[cascadeId].isNullOrEmpty()
        if (!waitsForMore) settleRequestInList(cascadeId, approved)
    }

    private fun settleRequestInList(cascadeId: String, approved: Boolean) = settleInList(
        cascadeId = cascadeId,
        status = if (approved) CortexStepStatus.IN_PROGRESS else CortexStepStatus.CANCELLED,
        subtitle = if (approved) "Running" else "Denied · Awaiting instructions",
    )

    private fun settleInList(cascadeId: String, status: CortexStepStatus, subtitle: String) {
        val summary = conversationSyncStore.state.value.summaries.firstOrNull {
            it.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, cascadeId)
        } ?: return
        val isTerminalErrorOrCancel = status == CortexStepStatus.ERROR || status == CortexStepStatus.CANCELLED
        conversationSyncStore.upsertSummary(
            summary.copy(
                status = status,
                statusSubtitle = subtitle,
                pendingInteractionTitle = null,
                pendingWaitingSteps = emptyList(),
                blockedSubagentCount = 0,
                notFullyIdle = if (isTerminalErrorOrCancel) false else summary.notFullyIdle,
                hasActivity = if (isTerminalErrorOrCancel) false else summary.hasActivity,
                hasRunningSubagents = if (isTerminalErrorOrCancel) false else summary.hasRunningSubagents,
                backgroundTaskCount = if (isTerminalErrorOrCancel) 0 else summary.backgroundTaskCount,
                updatedAtEpochMs = currentTimeMillis(),
            ),
        )
    }

    /** The demo's lists are as new as they get. The ring turns for a moment, as with a computer that answers at once. */
    private suspend fun isPulledWithoutComputer(): Boolean {
        if (!isVerificationMode) return false
        delay(DEMO_PULL_MS)
        return true
    }

    /**
     * Cleanly exits Offline Interactive Demo Mode, clearing sample fixtures and restoring
     * live networking readiness so the user can pair a real Desktop or Cloud Relay host.
     */
    @Throws(Throwable::class)
    public suspend fun exitInteractiveDemoMode() {
        isVerificationMode = false
        disconnectAndClearCredentials()
    }

    /**
     * Before anything is paired, for the scanner: signing out and leaving the demo stop the monitor.
     * Twin of Swift's `startNetworkPathMonitoringIfNeeded`.
     */
    public fun startNetworkMonitoring() {
        if (isVerificationMode || connectionStore.state.value.isNetworkingSuspended) return
        connectionStore.startNetworkMonitoring()
    }

    private fun clearInteractiveDemoStateBeforeLiveConnect() {
        if (!isVerificationMode && !connectionStore.state.value.isDemoMode) return
        isVerificationMode = false
        conversationSyncStore.clear()
        clearViewedSyncTrackers()
        chatStore.clear()
        workspaceStore.exitFixtureMode()
        settingsStore.resetLiveCustomizationsCatalog()
        connectionStore.clearDemoState()
    }

    public val connectionState: StateFlow<ConnectionState>
        get() = connectionStore.state

    /** Publish health-only changes to native consumers without starting another probe or subscription. */
    public val connectionPresentation: Flow<ConnectionPresentation>
        get() = combine(connectionState, hostSyncHealthFlow) { connection, health ->
            val states = health.mapValues { (id, _) ->
                val scope = if (id == "cloud") AgentsHostFilterScope.AntigravityCloud
                else AgentsHostFilterScope.LocalHost(id, "")
                connection.displaySyncState(scope, health).label
            }
            ConnectionPresentation(connection, states)
        }.distinctUntilChanged()

    /**
     * What is shown of every computer, by [statusKey]. Whatever decides something asks [ConnectionState.displaySyncState].
     * Starts with the first screen that reads it: the iPhone app has its own twin and never does.
     */
    public val hostStatuses: StateFlow<Map<String, HostStatusShown>> by lazy {
        val presenter = HostStatusPresenter(
            scope = scope,
            inputs = combine(connectionState, hostSyncHealthFlow, isAppInForegroundState) { connection, health, isForeground ->
                if (isForeground) connection.hostStatusInputs(health, isVerificationMode) else null
            },
            clockMs = { deadlineClockMs() },
            onStopped = { e -> connectionStore.recordDiagnosticEvent("host-status-stopped", e.message ?: "unknown") },
        )
        presenter.start()
        presenter.shown
    }

    public val syncState: StateFlow<ConversationSyncState>
        get() = conversationSyncStore.state

    private val _lastRecordedErrorCode = MutableStateFlow<String?>(null)
    public val lastRecordedErrorCode: StateFlow<String?> = _lastRecordedErrorCode.asStateFlow()

    private val _lastRecordedErrorEpochMs = MutableStateFlow<Long?>(null)
    public val lastRecordedErrorEpochMs: StateFlow<Long?> = _lastRecordedErrorEpochMs.asStateFlow()

    public fun isSummaryStreamHealthy(): Boolean =
        conversationSyncStore.state.value.isStreamHealthy

    public fun isUsingShortPollingFallback(): Boolean =
        conversationSyncStore.state.value.isUsingShortPollingFallback

    public fun hasActiveSummaryStream(): Boolean =
        conversationSyncStore.hasActiveSummaryStream()

    /**
     * Ensures the managed `JetboxSubscribeToSummaries` push stream is active whenever a paired host
     * is online and networking is foregrounded. Safe to call repeatedly from iOS or Android recovery
     * paths: does NOT tear down an already-running stream unless [forceRestart] is `true`.
     */
    @Throws(Throwable::class)
    public suspend fun ensureSummaryStreamRunning(forceRestart: Boolean = false): Boolean {
        if (isVerificationMode) return false
        val conn = connectionStore.state.value
        if (conn.isNetworkingSuspended || !conn.isDeviceNetworkReachable || !conn.hasPairedBackend) return false
        val host = conn.activeHost ?: return false
        if (!conn.isConnected || !host.isOnline) return false
        val client = connectionStore.activeClient() ?: return false
        if (!forceRestart && conversationSyncStore.hasActiveSummaryStream()) {
            return true
        }
        summaryStreamEnabled = true
        startManagedSummaryStream(client, host)
        return true
    }

    /**
     * Stops any active summary push stream (e.g. when the host platform detects device network loss
     * so KMP never retries sockets in airplane mode).
     */
    public fun stopSummaryStream() {
        conversationSyncStore.stopSummarySubscriptionStream()
    }

    private val firstPageDeadline = FirstPageDeadline()
    private val chatOpenTimeline = ChatOpenTimeline()

    public fun recordChatOpenStage(cascadeId: String, stage: String) {
        chatOpenTimeline.mark(cascadeId, stage)
        if (stage == "visible") {
            connectionStore.launchResumeTimeline.markMilestone(
                stage = LaunchResumeTimeline.STAGE_CHAT_FIRST_CONTENT,
                targetHostId = connectionStore.state.value.activeHost?.instanceId,
            )
        }
    }

    public fun recordChatOpenCompleteness(cascadeId: String, completeness: CascadeTimelineCompleteness) {
        chatOpenTimeline.markCompleteness(cascadeId, completeness)
    }

    public fun recordChatOpenLeave(cascadeId: String) {
        chatOpenTimeline.markLeave(cascadeId)
    }

    public fun chatOpenTimelineSnapshots(): List<ChatOpenTimelineSnapshot> =
        chatOpenTimeline.snapshots()

    public fun chatContentRevision(cascadeId: String): Long =
        chatStore.contentRevision(cascadeId)

    public fun chatHistoryGeneration(cascadeId: String): Long =
        chatStore.historyEpochVersion(cascadeId)

    public fun evaluateChatTimelineCompleteness(cascadeId: String): CascadeTimelineCompleteness {
        val st = chatStore.state.value
        val steps = st.stepsByCascadeId[cascadeId].orEmpty()
        val displayItems = st.displayItemsByCascadeId[cascadeId]
            ?: dev.antigravity.shared.model.CascadeDisplayItem.buildDisplayItems(steps)
        val summary = conversationSyncStore.state.value.summaries.firstOrNull {
            it.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, cascadeId)
        }
        val settled = cascadeId !in st.inFlightForegroundSyncCascadeIds &&
            !(st.activeCascadeId == cascadeId && st.isSyncingLatestSteps)
        return CascadeStep.evaluateTimelineCompleteness(
            steps = steps,
            displayItems = displayItems,
            knownTotalStepCount = summary?.stepCount ?: 0,
            isRemoteSyncSettled = settled,
            pendingOptimisticStepIndices = st.pendingOptimisticStepIndicesByCascadeId[cascadeId].orEmpty(),
            subagentWaitingSteps = st.pendingSubagentWaitingStepsByCascadeId[cascadeId].orEmpty(),
        )
    }

    public fun chatConsistencyDiagnosticSummary(cascadeId: String): ChatConsistencyDiagnosticSummary {
        val summary = conversationSyncStore.state.value.summaries.firstOrNull {
            it.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, cascadeId)
        }
        return chatStore.diagnosticSummary(
            cascadeId = cascadeId,
            knownTotalStepCount = summary?.stepCount ?: 0,
        )
    }

    /**
     * Dual-stack native bridge entrypoint for revision-checked, semantics-governed commits
     * (e.g. Swift gap-only hydration, interval-scoped earlier page commits, or authoritative rollback).
     */
    public fun commitStepsFromNativeBridge(
        cascadeId: String,
        steps: List<CascadeStep>,
        writeSemantics: StepWriteSemantics,
        approvedInterval: StepInterval? = null,
        totalLengthHint: Int? = null,
        expectedHistoryGeneration: Long? = null,
        readSource: ChatStepReadSource? = null,
    ): StepCommitOutcome = if (writeSemantics == StepWriteSemantics.ROLLBACK) {
        chatStore.applyAuthoritativeRollback(
            cascadeId = cascadeId,
            truncatedSteps = steps,
            newTotalLength = totalLengthHint ?: CascadeStep.coveredStepExtent(steps),
        )
    } else {
        chatStore.commitStepUpdate(
            cascadeId = cascadeId,
            incomingSteps = steps,
            writeSemantics = writeSemantics,
            approvedInterval = approvedInterval,
            totalLengthHint = totalLengthHint,
            expectedHistoryGeneration = expectedHistoryGeneration,
            readSource = readSource,
        )
    }

    public fun recordChatOpenStageDetails(
        cascadeId: String,
        stage: String,
        source: String? = null,
        sharedTaskId: Long? = null,
    ) {
        chatOpenTimeline.mark(cascadeId, stage, source = source, sharedTaskId = sharedTaskId)
    }

    private fun isHostCircuitOpenForTarget(targetUuid: String?): Boolean {
        val hostKey = activeSchedulerHostKey(targetUuid)
        if (isCircuitOpenOverrideForTesting?.invoke(hostKey) == true) return true
        if (!targetUuid.isNullOrBlank() && isCircuitOpenOverrideForTesting?.invoke(targetUuid) == true) return true
        val nowMs = currentTimeMillis()
        val targetId = targetUuid?.takeIf { it.isNotBlank() } ?: hostKey
        return connectionStore.heartbeatArbiter.effectiveCircuitState(targetId, nowMs) == HostCircuitState.CIRCUIT_OPEN
    }

    private fun scheduleDeferredWireRepair(
        client: AntigravityKmpRpcClient,
        cascadeId: String,
        candidateSteps: List<CascadeStep>,
        expectedGeneration: Long,
        targetUuid: String?,
        isCloud: Boolean,
        fallbackProjectSlug: String,
        fallbackWorkspaceUri: String,
    ) {
        if (candidateSteps.isEmpty()) return
        val existingJob = activeWireRepairJobsByCascadeId.value[cascadeId]
        if (existingJob?.isActive == true) {
            existingJob.cancel()
        }
        val job = scope.launch(workDispatcher) {
            try {
                recordChatOpenStage(cascadeId, "repairStart")
                if (backgroundWireRepairDelayMsForTesting > 0L) {
                    delay(backgroundWireRepairDelayMsForTesting)
                }
                if (backgroundWireRepairFailForTesting) {
                    throw AntigravityRpcError.HttpError(504, "Simulated deferred repair failure")
                }
                val repairBudget = OperationDeadlineBudget(
                    kind = OperationDeadlineKind.BACKGROUND_WIRE_REPAIR,
                    clockMs = deadlineClockMs,
                )
                val deltaRepaired = client.repairDeferredWireSteps(
                    steps = candidateSteps,
                    cascadeId = cascadeId,
                    instanceUuidOverride = targetUuid,
                    allowCrossHostFailover = isCloud,
                    allowNonCriticalRepair = true,
                    deadlineBudget = repairBudget,
                    requestPriority = SchedulerPriority.P3_RUNNING_PRELOAD,
                )
                if (deltaRepaired.isNotEmpty()) {
                    val patched = chatStore.applyRepairedStepsPatch(
                        cascadeId = cascadeId,
                        repairedDeltaSteps = deltaRepaired,
                        expectedGeneration = expectedGeneration,
                    )
                    if (patched) {
                        val currentSteps = chatStore.state.value.stepsByCascadeId[cascadeId].orEmpty()
                        if (currentSteps.isNotEmpty()) {
                            _liveChatUpdates.tryEmit(
                                AgentStateLiveUpdate(
                                    cascadeId = cascadeId,
                                    steps = currentSteps,
                                    totalLength = CascadeStep.coveredStepExtent(currentSteps),
                                    runStatus = derivedTerminalRunStatus(currentSteps),
                                    isSnapshotComplete = false,
                                ),
                            )
                            conversationSyncStore.applyHydratedStepsMetadata(
                                host = connectionStore.state.value.activeHost,
                                cascadeId = cascadeId,
                                steps = currentSteps,
                                persist = false,
                                isCloudHint = isCloud,
                                defaultProjectSlug = fallbackProjectSlug,
                                defaultWorkspaceUri = fallbackWorkspaceUri,
                            )
                        }
                    }
                }
                recordChatOpenStage(cascadeId, "repairDone")
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Bounded background repair failure must NEVER clear or disturb already-rendered first-screen content.
                recordChatOpenStage(cascadeId, "repairDone")
            } finally {
                activeWireRepairJobsByCascadeId.update { prev ->
                    if (prev[cascadeId] === coroutineContext[Job]) prev - cascadeId else prev
                }
            }
        }
        activeWireRepairJobsByCascadeId.update { it + (cascadeId to job) }
    }

    /** Starts an anonymized launch (`cold_launch`) or resume (`foreground_resume`, `deep_link`, etc.) timeline session. */
    public fun beginLaunchOrResumeSession(
        triggerLabel: String,
        targetHostId: String? = null,
        cacheState: String = LaunchResumeTimeline.UNKNOWN,
    ): String {
        val trigger = LaunchResumeTrigger.fromLabel(triggerLabel)
        val gen = connectionStore.state.value.connectGeneration
        val resolvedTarget = targetHostId ?: connectionStore.state.value.activeHost?.instanceId
        return connectionStore.launchResumeTimeline.beginSession(
            trigger = trigger,
            connectGeneration = gen,
            targetHostId = resolvedTarget,
            cacheState = cacheState,
        )
    }

    /** Records a canonical launch/resume milestone, optionally carrying a platform-side relative monotonic offset. */
    public fun markLaunchResumeMilestone(
        stage: String,
        targetHostId: String? = null,
        platformRelativeOffsetMs: Long? = null,
    ) {
        connectionStore.launchResumeTimeline.markMilestone(
            stage = stage,
            connectGeneration = connectionStore.state.value.connectGeneration,
            targetHostId = targetHostId ?: connectionStore.state.value.activeHost?.instanceId,
            platformRelativeOffsetMs = platformRelativeOffsetMs,
        )
    }

    /** Records auxiliary hydration completion (workspaces, projects, models, permissions, automations). */
    public fun recordLaunchResumeHydration(
        domain: String,
        succeeded: Boolean,
        errorTag: String? = null,
    ) {
        connectionStore.launchResumeTimeline.recordHydrationDone(
            domain = domain,
            succeeded = succeeded,
            errorTag = errorTag,
        )
    }

    public fun launchResumeTimelineSnapshot(): LaunchResumeSessionSnapshot? =
        connectionStore.launchResumeTimeline.latestSnapshot()
    public fun connectionDiagnosticsReport(): String {
        val base = connectionStore.formatDiagnosticsReport(
            isStreamHealthy = conversationSyncStore.state.value.isStreamHealthy,
            isUsingShortPollingFallback = conversationSyncStore.state.value.isUsingShortPollingFallback,
            summaryStreamLine = conversationSyncStore.formatSummaryStreamCountersForDiagnostics(),
        )
        val schedulerLine = taskScheduler.formatCompactLineUnsafe()
        val backpressureLine = streamBackpressureController.diagnosticsSnapshotUnsafe().formatCompactLine()
        val activeCid = chatStore.state.value.activeCascadeId
        val consistencyLine = if (activeCid.isNotBlank()) {
            "Chat state ${chatConsistencyDiagnosticSummary(activeCid).formatCompact()}"
        } else {
            ""
        }
        val connSnap = connectionStore.state.value
        val selectedTargetId = (connSnap.selectedHostScope as? AgentsHostFilterScope.LocalHost)?.id
            ?.takeIf { it.isNotBlank() }
        val client = connectionStore.activeClientSnapshotForDiagnostics()
        val approvalDiagLines = approvalSyncCoordinator.formatDiagnosticsLines(
            hostHealthTracker = hostSyncHealthTracker,
            selectedHostId = selectedTargetId,
            activeHostId = connSnap.activeHost?.instanceId,
            resolvedHostId = client?.currentResolvedInstanceUuidSnapshot() ?: client?.host?.instanceId,
            streamHostId = connectionStore.activeSummaryStreamTargetHostId,
        )
        return buildString {
            append(base)
            if (base.isNotEmpty() && !base.endsWith("\n")) append("\n")
            for (line in approvalDiagLines) {
                appendLine(line)
            }
            val opens = chatOpenTimeline.report()
            if (opens.isNotEmpty()) appendLine(opens)
            if (consistencyLine.isNotEmpty()) appendLine(consistencyLine)
            append(schedulerLine)
            append("\n")
            append(backpressureLine)
            if (pendingChecks.value.isNotEmpty()) {
                append("\nApproval checks: pending=${pendingChecks.value.size} checking=${verificationInFlight.value.size}")
            }
        }
    }

    /**
     * Unified approval projection shared by Home cards, Home count, Sidebar badges, and Activity views.
     */
    public fun waitingApprovalSummaries(
        hostScope: AgentsHostFilterScope = connectionStore.state.value.selectedHostScope,
        excludedCascadeIds: Set<String> = emptySet(),
    ): List<CascadeSummary> {
        val scoped = conversationSyncStore.state.value.summaries.filter { summary ->
            summaryMatchesHostScope(summary, hostScope)
        }
        return approvalSyncCoordinator.waitingApprovalSummaries(
            summaries = scoped,
            excludedCascadeIds = excludedCascadeIds,
        )
    }

    /**
     * Unified Home `Unread` projection matching `SidebarTaskStatusHelper.isUnreadConversation`
     * (`isUnread`, not archived, not waiting for approval, and not running/pending/background-working).
     * Includes both completed (`DONE`/`UNSPECIFIED`) and failed (`ERROR`/`CANCELLED`) unread turns,
     * sorted most recently updated first. Zero network I/O — pure in-memory O(S) projection.
     */
    public fun unreadHomeSummaries(
        hostScope: AgentsHostFilterScope = connectionStore.state.value.selectedHostScope,
        waitingCascadeIds: Set<String>? = null,
        excludedCascadeIds: Set<String> = emptySet(),
        failedSendCascadeIds: Set<String> = emptySet(),
        retryingSendCascadeIds: Set<String> = emptySet(),
    ): List<CascadeSummary> {
        val waitingIds = waitingCascadeIds ?: waitingApprovalSummaries(
            hostScope = hostScope,
            excludedCascadeIds = excludedCascadeIds,
        ).mapTo(HashSet()) { it.cascadeId }
        return conversationSyncStore.state.value.summaries
            .asSequence()
            .filter { summary ->
                !summary.isArchived &&
                    summary.cascadeId !in excludedCascadeIds &&
                    summary.cascadeId !in waitingIds &&
                    !isUnsentLocalNewConversation(summary.cascadeId) &&
                    summaryMatchesHostScope(summary, hostScope) &&
                    SidebarTaskStatusHelper.isUnreadConversation(
                        summary = summary,
                        hasFailedSend = summary.cascadeId in failedSendCascadeIds,
                        isRetryingSend = summary.cascadeId in retryingSendCascadeIds,
                    )
            }
            .sortedByDescending { it.updatedAtEpochMs }
            .toList()
    }

    /**
     * Evaluates and returns the live [HostSyncHealth] for [hostId] (or the currently selected/active host).
     */
    public fun hostSyncHealth(hostId: String? = null): HostSyncHealth {
        val conn = connectionStore.state.value
        val targetHost = hostId?.trim()?.takeIf { it.isNotEmpty() }
            ?: (conn.selectedHostScope as? AgentsHostFilterScope.LocalHost)?.id?.takeIf { it.isNotBlank() }
            ?: conn.activeHost?.instanceId?.takeIf { it.isNotBlank() && it != "unpaired" }
            ?: if (conn.selectedHostScope == AgentsHostFilterScope.AntigravityCloud) "cloud" else "default-host"
        val hasRunning = conversationSyncStore.state.value.summaries.any { s ->
            !s.isArchived &&
                (s.status == CortexStepStatus.IN_PROGRESS || s.status == CortexStepStatus.PENDING) &&
                (targetHost == "cloud" && s.isCloud || targetHost != "cloud" && (s.originInstanceUuid.isNullOrBlank() || s.originInstanceUuid == targetHost))
        }
        return hostSyncHealthTracker.evaluateStaleness(
            hostId = targetHost,
            hasRunningConversations = hasRunning,
        )
    }

    public fun recordHomeRenderedApprovals(
        renderedCascadeIds: Set<String>,
        hostId: String? = null,
    ) {
        val conn = connectionStore.state.value
        val targetHost = hostId?.trim()?.takeIf { it.isNotEmpty() }
            ?: (conn.selectedHostScope as? AgentsHostFilterScope.LocalHost)?.id?.takeIf { it.isNotBlank() }
            ?: conn.activeHost?.instanceId?.takeIf { it.isNotBlank() && it != "unpaired" }
            ?: "default-host"
        approvalSyncCoordinator.recordHomeRenderedApprovals(
            hostId = targetHost,
            renderedCascadeIds = renderedCascadeIds,
        )
    }

    /**
     * Lightweight foreground catch-up for brief (<12s) background transitions so approvals produced
     * while the user briefly switched apps are still discovered immediately on return.
     */
    @Throws(Throwable::class)
    public suspend fun onForegroundLightweightCatchUp() {
        if (isVerificationMode) return
        val conn = connectionStore.state.value
        if (!conn.hasPairedBackend || !conn.isDeviceNetworkReachable || conn.isNetworkingSuspended) return
        withContext(workDispatcher) {
            try {
                runBoundedRunningApprovalCatchUp(
                    reason = CatchUpReason.FOREGROUND_RECOVERY,
                    maxItems = 6,
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                // Non-fatal lightweight catch-up; debt remains recorded for next retry.
            }
        }
    }

    public fun scheduleBoundedRunningApprovalCatchUp(
        reason: CatchUpReason = CatchUpReason.RUNNING_STALE_CHECK,
        targetHostId: String? = null,
        maxItems: Int = 6,
    ) {
        if (isVerificationMode) return
        if (boundedApprovalCatchUpJob?.isActive == true) {
            val existing = pendingCatchUpRerun
            val isHigherPriority = existing == null ||
                reason == CatchUpReason.KNOWN_APPROVAL_REVERIFY ||
                reason == CatchUpReason.FOREGROUND_RECOVERY
            if (isHigherPriority) {
                pendingCatchUpRerun = reason to targetHostId
            }
            return
        }
        boundedApprovalCatchUpJob = scope.launch(workDispatcher) {
            try {
                runBoundedRunningApprovalCatchUp(
                    reason = reason,
                    targetHostId = targetHostId,
                    maxItems = maxItems,
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                // Non-fatal background catch-up; failures remain queued with adaptive backoff.
            } finally {
                val queued = pendingCatchUpRerun
                pendingCatchUpRerun = null
                if (queued != null && !isVerificationMode && activeInteractiveRequestCount.value == 0) {
                    scheduleBoundedRunningApprovalCatchUp(
                        reason = queued.first,
                        targetHostId = queued.second,
                        maxItems = maxItems,
                    )
                }
            }
        }
    }

    /**
     * Executes prioritized, strictly bounded tail/delta step verification for non-open `RUNNING`
     * and stale `WAITING` conversations on [targetHostId] (never full `offset = 0` fetches).
     */
    @Throws(Throwable::class)
    public suspend fun runBoundedRunningApprovalCatchUp(
        reason: CatchUpReason = CatchUpReason.RUNNING_STALE_CHECK,
        targetHostId: String? = null,
        maxItems: Int = 6,
    ): Int {
        if (isVerificationMode) return 0
        if (activeInteractiveRequestCount.value > 0) return 0
        val conn = connectionStore.state.value
        if (!conn.hasPairedBackend || !conn.isDeviceNetworkReachable || conn.isNetworkingSuspended) return 0
        val client = connectionStore.activeClient() ?: return 0
        val resolvedHostId = targetHostId?.trim()?.takeIf { it.isNotEmpty() }
            ?: (conn.selectedHostScope as? AgentsHostFilterScope.LocalHost)?.id?.takeIf { it.isNotBlank() }
            ?: conn.activeHost?.instanceId?.takeIf { it.isNotBlank() && it != "unpaired" }
            ?: return 0
        if (resolvedHostId == "cloud") return 0
        val generation = hostSyncHealthTracker.currentGeneration(resolvedHostId)
        // Drain one recovery in the owning job. A full batch plus an unrelated failed row must
        // never launch a fresh recovery that starts again at the same first six conversations.
        val pass = ApprovalCatchUpPass(connectionStore.heartbeatArbiter.currentGeneration)
        val limit = maxItems.coerceAtLeast(1)
        var verified = 0
        do {
            val previousSize = pass.attempted.size
            val batchVerified = runApprovalCatchUpBatch(client, reason, resolvedHostId, limit, generation, pass)
            verified += batchVerified
            if (batchVerified == 0 || pass.deferred.value || pass.attempted.size - previousSize < limit) break
        } while (
            activeInteractiveRequestCount.value == 0 &&
            pass.connectionGeneration == connectionStore.heartbeatArbiter.currentGeneration &&
            connectionStore.activeClient() === client &&
            hostSyncHealthTracker.currentGeneration(resolvedHostId) == generation &&
            approvalSyncCoordinator.state.value.conversationsByKey.values.any {
                it.hostId == resolvedHostId && it.catchUpState == ConversationCatchUpState.QUEUED &&
                    it.cascadeId !in pass.attempted
            }
        )
        return verified
    }

    // Shared by Android and iOS. The iOS adapter disables the foreground heartbeat, so a
    // heartbeat tick cannot be the only way to discover a step that changed in place.
    // Like conversation list recovery, this observer must never hold its caller's scope open.
    private val quietApprovalWatch = scope.launch(Job(), start = CoroutineStart.LAZY) {
        try {
            watchRunningApprovals()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Throwable) {
            connectionStore.recordDiagnosticEvent("approval-watch-stopped", failure::class.simpleName ?: "error")
        }
    }.also { job -> scope.coroutineContext[Job]?.invokeOnCompletion { job.cancel() } }

    private suspend fun watchRunningApprovals() {
        // Stop the timer itself as soon as this host delivers a decoded summary frame.
        combine(connectionState, isAppInForegroundState, conversationSyncStore.approvalPushHosts) { conn, foreground, live ->
            if (!foreground || !conn.isConnected || !conn.isDeviceNetworkReachable ||
                conn.isNetworkingSuspended || conn.requiresCloudSignIn || !conn.hasPairedBackend
            ) null else when (val selected = conn.selectedHostScope) {
                AgentsHostFilterScope.AntigravityCloud -> null
                is AgentsHostFilterScope.LocalHost -> selected.id
                AgentsHostFilterScope.AllHosts -> conn.activeHost?.instanceId
            }?.takeUnless { it in live }
        }.distinctUntilChanged().collectLatest { hostId ->
            if (hostId.isNullOrBlank() || hostId == "unpaired") return@collectLatest
            while (currentCoroutineContext().isActive) {
                syncState.first { state ->
                    state.summaries.any { row ->
                        !row.isArchived && !row.isCloud && row.stepCount > 0 &&
                            (row.originInstanceUuid.isNullOrBlank() || row.originInstanceUuid == hostId) &&
                            (row.status == CortexStepStatus.IN_PROGRESS || row.status == CortexStepStatus.PENDING)
                    }
                }
                // One reader per selected host. Do not enqueue missed ticks behind slow requests.
                delay(1_000L)
                if (isVerificationMode || boundedApprovalCatchUpJob?.isActive == true ||
                    catchUpConcurrency.availablePermits == 0 || activeInteractiveRequestCount.value > 0 ||
                    activeForegroundSyncCount.value > 0 || connectionStore.heartbeatArbiter.hasUnaryStall(hostId)
                ) continue
                val client = connectionStore.activeClient() ?: continue
                val item = approvalSyncCoordinator.nextQuietTail(hostId, syncState.value.summaries) ?: continue
                try {
                    runApprovalCatchUpBatch(
                        client, item.reason, hostId, 1, hostSyncHealthTracker.currentGeneration(hostId),
                        ApprovalCatchUpPass(connectionStore.heartbeatArbiter.currentGeneration), quietCheck = item,
                    )
                } catch (cancelled: CancellationException) {
                    // A preempted read must not stop discovery for the rest of the session.
                    currentCoroutineContext().ensureActive()
                } catch (failure: Exception) {
                    connectionStore.recordDiagnosticEvent("approval-watch-failed", failure::class.simpleName ?: "error")
                }
            }
        }
    }

    private class ApprovalCatchUpPass(val connectionGeneration: Long) {
        val attempted = mutableSetOf<String>()
        val deferred = MutableStateFlow(false)
    }

    private suspend fun runApprovalCatchUpBatch(
        client: AntigravityKmpRpcClient,
        reason: CatchUpReason,
        resolvedHostId: String,
        maxItems: Int,
        generation: Long,
        pass: ApprovalCatchUpPass,
        quietCheck: ApprovalCatchUpPlanItem? = null,
    ): Int {
        val conn = connectionStore.state.value
        if (!conn.hasPairedBackend || !conn.isDeviceNetworkReachable || conn.isNetworkingSuspended) return 0
        if (isHostCircuitOpenForTarget(resolvedHostId)) return 0
        val summaries = conversationSyncStore.state.value.summaries
        val plan = if (quietCheck != null) listOf(quietCheck) else approvalSyncCoordinator.planCatchUpBatch(
            attempted = pass.attempted,
            hostId = resolvedHostId,
            activeCascadeId = chatStore.state.value.activeCascadeId.takeIf { it.isNotBlank() },
            summaries = summaries,
            reason = reason,
            maxItems = maxItems,
        )
        if (plan.isEmpty()) {
            val remainingQueued = approvalSyncCoordinator.state.value.conversationsByKey.values.count {
                it.hostId == resolvedHostId &&
                    (it.catchUpState == ConversationCatchUpState.QUEUED || it.catchUpState == ConversationCatchUpState.FAILED)
            }
            val currentHealth = hostSyncHealthTracker.snapshot(resolvedHostId)
            if (remainingQueued == 0 && (currentHealth.pendingCatchUpCount > 0 || currentHealth.staleConversationCount > 0)) {
                hostSyncHealthTracker.updateConversationCounts(
                    hostId = resolvedHostId,
                    pendingCatchUpCount = 0,
                    staleConversationCount = 0,
                    hasRunningConversations = summaries.any {
                        !it.isArchived && (it.status == CortexStepStatus.IN_PROGRESS || it.status == CortexStepStatus.PENDING)
                    },
                )
            }
            return 0
        }

        plan.mapTo(pass.attempted) { it.cascadeId }
        if (quietCheck == null) hostSyncHealthTracker.recordSyncStarted(resolvedHostId, generation = generation)
        val arbiter = connectionStore.heartbeatArbiter
        suspend fun stillCurrent(): Boolean = connectionStore.activeClient() === client &&
            pass.connectionGeneration == arbiter.currentGeneration &&
            generation == hostSyncHealthTracker.currentGeneration(resolvedHostId)
        val transientFailures = MutableStateFlow<Map<String, String>>(emptyMap())
        val verifiedCount = coroutineScope {
            plan.map { item ->
                async(workDispatcher) {
                    catchUpConcurrency.withPermit {
                        val summary = summaries.firstOrNull {
                            it.cascadeId == item.cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, item.cascadeId)
                        }
                        if (summary?.isCloud == true) return@withPermit 0
                        val itemHost = summary?.originInstanceUuid?.takeIf { it.isNotBlank() } ?: item.hostId
                        if (!stillCurrent() || connectionStore.state.value.isNetworkingSuspended) return@withPermit 0
                        // Recheck after the permit. Keep debt queued for the next pass, without counting a failure.
                        if (item.shouldDefer(
                                foregroundBusy = activeForegroundSyncCount.value > 0 || activeInteractiveRequestCount.value > 0,
                                stalled = arbiter.hasUnaryStall(itemHost),
                                waiting = summary?.status == CortexStepStatus.WAITING || summary?.status == CortexStepStatus.BLOCKED,
                            )
                        ) {
                            pass.deferred.value = true
                            return@withPermit 0
                        }
                        if (isHostCircuitOpenForTarget(itemHost)) return@withPermit 0
                        if (quietCheck != null) {
                            // A stream frame or another pass may have verified this tail while we waited.
                            if (!isAppInForegroundState.value || arbiter.isAuthExpired ||
                                approvalSyncCoordinator.nextQuietTail(itemHost, syncState.value.summaries) != item
                            ) return@withPermit 0
                            approvalSyncCoordinator.recordQuietTailCheck(item)
                        }
                        val targetContext = TargetContext(
                            accountId = conn.activeAuthUser.takeIf { it.isNotBlank() } ?: "default",
                            hostId = itemHost,
                            generation = generation,
                            cascadeId = item.cascadeId,
                            requestPurpose = RequestPurpose.APPROVAL_DISCOVERY,
                        )
                        val catchUpBudget = OperationDeadlineBudget(
                            kind = OperationDeadlineKind.HISTORY_PAGE_LOAD,
                            totalBudgetMs = 6_000L,
                            singleStageCapMs = 6_000L,
                            uxHintAfterMs = null,
                            clockMs = deadlineClockMs,
                        )
                        val itemPriority = if (summary?.status == CortexStepStatus.WAITING) {
                            SchedulerPriority.P2_ESSENTIAL_SYNC
                        } else {
                            SchedulerPriority.P3_RUNNING_PRELOAD
                        }
                        val attemptStartMs = currentTimeMillis()
                        try {
                            val endIndex = item.fetchStartIndex + item.fetchCount
                            val steps = withContext(RequestPurposeContext(RequestPurpose.APPROVAL_DISCOVERY, targetContext)) {
                                client.fetchTrajectoryStepsProtobuf(
                                    cascadeId = item.cascadeId,
                                    startIndex = item.fetchStartIndex,
                                    endIndex = endIndex,
                                    instanceUuidOverride = itemHost.takeIf { it != "default-host" && it != "cloud" },
                                    allowCrossHostFailover = false,
                                    allowNonCriticalRepair = false,
                                    repairUnknownSteps = false,
                                    perCallTimeoutMs = 6_000L,
                                    deadlineBudget = catchUpBudget,
                                    requestPriority = itemPriority,
                                    readIntent = DiagnosticReadIntent.PRELOAD,
                                )
                            }
                            val elapsedMs = (currentTimeMillis() - attemptStartMs).coerceAtLeast(0L)
                            // Validate host generation before committing so stale responses never pollute another host.
                            if (!stillCurrent()) return@withPermit 0

                            hostSyncHealthTracker.recordTargetRpcSuccess(targetContext)
                            approvalSyncCoordinator.onStepPageReceived(
                                hostId = itemHost,
                                cascadeId = item.cascadeId,
                                steps = steps,
                                coveredStartIndex = item.fetchStartIndex,
                                coveredEndExclusive = maxOf(endIndex, CascadeStep.coveredStepExtent(steps)),
                                totalStepCount = maxOf(summary?.stepCount ?: 0, endIndex),
                                isSnapshotComplete = item.fetchStartIndex == 0 && endIndex >= (summary?.stepCount ?: 0),
                                generation = generation,
                                source = ApprovalDiscoverySource.BOUNDED_CATCHUP,
                            )
                            conversationSyncStore.applyHydratedStepsMetadata(
                                host = conn.activeHost,
                                cascadeId = item.cascadeId,
                                steps = steps,
                                persist = true,
                                isCloudHint = false,
                                coveredStartIndex = item.fetchStartIndex,
                                coveredEndExclusive = maxOf(endIndex, CascadeStep.coveredStepExtent(steps)),
                                isSnapshotComplete = item.fetchStartIndex == 0 && endIndex >= (summary?.stepCount ?: 0),
                            )
                            approvalSyncCoordinator.recordCatchUpOutcome(
                                hostId = itemHost,
                                cascadeId = item.cascadeId,
                                succeeded = true,
                                queueWaitMs = elapsedMs,
                            )
                            1
                        } catch (ce: CancellationException) {
                            throw ce
                        } catch (err: Throwable) {
                            if (!stillCurrent()) return@withPermit 0
                            val isAuth = err is AntigravityRpcError.Unauthorized ||
                                (err is AntigravityRpcError.HttpError && (err.statusCode == 401 || err.statusCode == 403))
                            val isTunnel = ProtocolCompatibilityEngine.isInstanceNotRegisteredError(err)
                            val failLabel = when {
                                isAuth -> "auth-invalid"
                                isTunnel -> "tunnel-unavailable"
                                err is AntigravityRpcError.HttpError -> "http-${err.statusCode}"
                                else -> err::class.simpleName ?: "rpc-error"
                            }
                            approvalSyncCoordinator.recordCatchUpOutcome(
                                hostId = itemHost,
                                cascadeId = item.cascadeId,
                                succeeded = false,
                                failureReason = failLabel,
                            )
                            if (isAuth || isTunnel) {
                                hostSyncHealthTracker.recordSyncFailure(
                                    hostId = itemHost,
                                    reason = failLabel,
                                    isTunnelUnavailable = isTunnel,
                                    isAuthInvalidated = isAuth,
                                    generation = generation,
                                )
                            } else {
                                transientFailures.update { it + (itemHost to failLabel) }
                            }
                            0
                        }
                    }
                }
            }.awaitAll().sum()
        }

        if (!stillCurrent()) return verifiedCount
        val remaining = approvalSyncCoordinator.state.value.conversationsByKey.values.filter {
            it.hostId == resolvedHostId &&
                (it.catchUpState == ConversationCatchUpState.QUEUED || it.catchUpState == ConversationCatchUpState.FAILED)
        }
        val remainingQueued = remaining.size
        // An unsupported method or one unsuccessful batch is not evidence of a stalled path.
        if (verifiedCount == 0 && remainingQueued > 0 && arbiter.hasUnaryStall(resolvedHostId)) {
            hostSyncHealthTracker.updateConversationCounts(
                resolvedHostId, remainingQueued, remainingQueued, hasRunningConversations = true,
            )
        }
        if (verifiedCount == 0) {
            // Several reads failing in one pass are one failed attempt, not proof that the host is down.
            transientFailures.value.forEach { (failedHost, failLabel) ->
                hostSyncHealthTracker.recordSyncFailure(hostId = failedHost, reason = failLabel, generation = generation)
            }
        } else {
            // A conversation that failed once is retried on its own; it counts against the host only if it fails again.
            val unverifiedCount = remaining.count {
                it.catchUpState == ConversationCatchUpState.QUEUED || it.consecutiveFailures >= 2
            }
            hostSyncHealthTracker.recordApprovalVerified(
                hostId = resolvedHostId,
                fromCache = false,
                pendingCatchUpCount = unverifiedCount,
                staleConversationCount = unverifiedCount,
                generation = generation,
            )
        }
        return verifiedCount
    }

    /** Notifies the shared SmartHeartbeat scheduler whether the host picker UI is currently open. */
    public fun setHostPickerVisible(visible: Boolean) {
        connectionStore.heartbeatArbiter.setHostPickerOpen(visible)
    }

    /** Records observed progress on an active conversation for Clock 3 (session sync watchdog). */
    public fun recordActiveChatProgress(cascadeId: String) {
        connectionStore.heartbeatArbiter.recordActiveChatProgress(cascadeId)
    }

    /**
     * Evaluates the unified 3-clock SmartHeartbeat decision (Relay topology, Target Desktop
     * liveness, and active session sync watchdog). Shared by both Android's KMP loop and iOS's
     * single Swift foreground loop so both platforms follow one decision engine.
     */
    public fun evaluateSmartHeartbeatDecision(
        isReadingActiveChat: Boolean = false,
    ): SmartHeartbeatDecision {
        val conn = connectionStore.state.value
        val activeHost = conn.activeHost
        val selectedLocalId = (conn.selectedHostScope as? AgentsHostFilterScope.LocalHost)?.id
            ?.takeIf { it.isNotBlank() }
        val hostId = selectedLocalId ?: activeHost?.instanceId ?: "default"
        val channel = activeHost?.channel ?: RemoteConnectionChannel.CLOUD_RELAY
        val syncSnapshot = conversationSyncStore.state.value
        val activeChatId = chatStore.state.value.activeCascadeId.takeIf { it.isNotBlank() }
        val activeChatSummary = activeChatId?.let { cid ->
            syncSnapshot.summaries.firstOrNull { it.cascadeId == cid }
        }
        val activeChatRunningOrWaiting = activeChatSummary?.status in setOf(
            CortexStepStatus.IN_PROGRESS,
            CortexStepStatus.PENDING,
            CortexStepStatus.WAITING,
            CortexStepStatus.BLOCKED,
        )
        val hasAnyActiveTask = hasActiveLiveTasks()
        val activityProfile = when {
            activeChatRunningOrWaiting || hasAnyActiveTask -> ActivitySilenceProfile.ACTIVE_RUNNING_OR_WAITING
            isReadingActiveChat || activeChatId != null -> ActivitySilenceProfile.STATIC_READING
            else -> ActivitySilenceProfile.GENERAL_IDLE
        }
        val networkProfile = HeartbeatNetworkProfile.fromLink(
            isExpensiveOrConstrained = conn.isNetworkExpensiveOrConstrained,
            ewmaRttMs = conn.lastPingLatencyMs?.toLong(),
        )
        return connectionStore.heartbeatArbiter.evaluateNextSchedule(
            hostId = hostId,
            channel = channel,
            networkProfile = networkProfile,
            isMeteredOrConstrained = conn.isNetworkExpensiveOrConstrained,
            isLowPowerMode = powerStateProvider.isLowPowerModeEnabled,
            isStreamHealthy = syncSnapshot.isStreamHealthy,
            activityProfile = activityProfile,
            hasActiveRunningChat = activeChatRunningOrWaiting,
            activeChatId = activeChatId,
        )
    }

    /**
     * Feeds an active idle-probe outcome back into Mars-inspired interval learning.
     * Guarded inside `SmartHeartbeatCoordinator` against offline hosts, excluded samples, and
     * passive-traffic inflation.
     */
    public fun recordSmartHeartbeatIdleProbeOutcome(
        isSuccess: Boolean,
        elapsedSinceLastRealEvidenceMs: Long,
        requiredIdleWindowMs: Long,
        isExcludedSample: Boolean = false,
    ) {
        val conn = connectionStore.state.value
        val selectedLocalId = (conn.selectedHostScope as? AgentsHostFilterScope.LocalHost)?.id
            ?.takeIf { it.isNotBlank() }
        val hostId = selectedLocalId ?: conn.activeHost?.instanceId ?: return
        val networkProfile = HeartbeatNetworkProfile.fromLink(
            isExpensiveOrConstrained = conn.isNetworkExpensiveOrConstrained,
            ewmaRttMs = conn.lastPingLatencyMs?.toLong(),
        )
        connectionStore.heartbeatArbiter.recordIdleProbeOutcome(
            hostId = hostId,
            profile = networkProfile,
            isMeteredOrConstrained = conn.isNetworkExpensiveOrConstrained,
            isSuccess = isSuccess,
            elapsedSinceLastRealEvidenceMs = elapsedSinceLastRealEvidenceMs,
            requiredIdleWindowMs = requiredIdleWindowMs,
            isExcludedSample = isExcludedSample,
        )
    }

    /** Returns all runtime-discovered per-host [HostCapabilityProfile] snapshots from the active KMP client. */
    @Throws(Throwable::class)
    public suspend fun allHostCapabilityProfiles(): Map<String, HostCapabilityProfile> =
        withContext(workDispatcher) {
            connectionStore.activeClient()?.allCapabilityProfiles().orEmpty()
        }

    /** Returns `true` when KMP's active transport client currently observes weak-network EWMA RTT / congestion. */
    @Throws(Throwable::class)
    public suspend fun isWeakNetworkLink(): Boolean =
        withContext(workDispatcher) {
            connectionStore.activeClient()?.isWeakNetworkLink() ?: false
        }

    /**
     * Turns on active hop probing for slow or failed Cloud Relay requests. Request timings are
     * always recorded; probing sends up to three extra small reads, so host apps enable it only on
     * non-store builds.
     */
    public fun setRelaySegmentProbeEnabled(enabled: Boolean) {
        RelayNetworkTrace.shared.isSegmentProbeEnabled = enabled
    }

    public fun hasActiveBackendClient(): Boolean =
        connectionStore.hasActiveBackendClient()

    @Throws(Throwable::class)
    public suspend fun resetTransportConnectionPool(
        reason: String = "reconnect",
        force: Boolean = false,
    ) {
        withContext(workDispatcher) {
            connectionStore.activeClient()?.resetTransportConnectionPool(reason = reason, force = force)
        }
    }

    public val chatState: StateFlow<CascadeChatState>
        get() = chatStore.state

    /**
     * Custom workspace/global/plugin skills eligible for the `/` slash command picker.
     * Suppresses offline ESDD fixture skills on live paired hosts until real host customizations hydrate.
     */
    public fun effectiveCustomSkillsForSlashMenu(): List<SkillSummary> {
        val conn = connectionStore.state.value
        val settings = settingsStore.state.value
        val isLive = !isVerificationMode && (conn.hasPairedBackend || conn.isConnected)
        if (isLive && !settings.hasLiveCustomizationsCatalog) {
            return emptyList()
        }
        return settings.customizations.skills
    }

    /** The commands and skills this phone knows by name. */
    public fun knownCommands(): KnownCommands {
        val settings = settingsStore.state.value
        return KnownCommands.of(
            SlashCommandItem.commands(
                isRemoteAgent = false,
                customSkills = effectiveCustomSkillsForSlashMenu(),
                liveCommands = settings.liveSlashCommands,
            ),
        )
    }

    public fun filteredSlashCommands(
        draft: String,
        isRemoteAgent: Boolean,
        isNewConversation: Boolean = false,
    ): List<SlashCommandItem> = SlashCommandItem.filterForDraft(
        draft = draft,
        isRemoteAgent = isRemoteAgent,
        customSkills = effectiveCustomSkillsForSlashMenu(),
        isNewConversation = isNewConversation,
        liveCommands = if (isRemoteAgent || isVerificationMode) null else settingsStore.state.value.liveSlashCommands,
    )

    private fun resolvedSlashCommandsScopeKey(
        workspaceUris: List<String> = emptyList(),
        instanceUuidOverride: String? = null,
    ): Pair<String, List<String>> {
        val cleanedUris = workspaceUris
            .map { it.trim() }
            .filter { it.isNotEmpty() && !AntigravityCloudDetector.isCloudWorkspaceUri(it) }
            .distinct()
            .sorted()
            .ifEmpty {
                conversationSyncStore.state.value.workspaces
                    .map { it.workspaceUri.trim() }
                    .filter { it.isNotEmpty() && !AntigravityCloudDetector.isCloudWorkspaceUri(it) }
                    .distinct()
                    .take(4)
                    .sorted()
            }
        val targetHostKey = instanceUuidOverride?.trim()?.takeIf { it.isNotEmpty() }
            ?: connectionStore.state.value.activeHost?.instanceId.orEmpty()
        return "$targetHostKey|${cleanedUris.joinToString(",")}" to cleanedUris
    }

    private class SlashCatalogEntry(
        val hostKey: String,
        val commands: List<SlashCommandItem>,
        val syncedAtMs: Long,
        val isIncomplete: Boolean,
        /** Skills the phone knew here and the computer doesn't have any more. A message in the box may still ask for one. */
        val goneSkills: List<SlashCommandItem>,
    )

    private class SlashRefreshFlight(
        val scopeKey: String,
        val hostGeneration: Long,
        val force: Boolean,
        val partials: StateFlow<List<SlashCommandItem>?>,
        val result: Deferred<List<SlashCommandItem>?>,
    )

    /**
     * Returns `true` when the active `/` catalog is missing/empty, was fetched for a different
     * host/workspace scope, had an incomplete primary discovery (`GetSlashCommands` or
     * `GetAllSkills` failed), or exceeded the 60s freshness window.
     */
    public fun needsSlashCommandsRefresh(
        workspaceUris: List<String> = emptyList(),
        instanceUuidOverride: String? = null,
    ): Boolean {
        if (isVerificationMode) return false
        val current = settingsStore.state.value.liveSlashCommands
        if (current.isNullOrEmpty()) return true
        val (scopeKey, _) = resolvedSlashCommandsScopeKey(
            workspaceUris = workspaceUris,
            instanceUuidOverride = instanceUuidOverride,
        )
        if (lastSlashCommandsScopeKey != scopeKey) return true
        if (lastSlashCommandsIncomplete) return true
        return freshSlashCatalog(scopeKey) == null
    }

    /** Returns `true` when the most recent slash-command fetch had a partial primary RPC failure. */
    public fun isLastSlashCommandsFetchIncomplete(): Boolean = lastSlashCommandsIncomplete

    /** True until every primary discovery RPC has succeeded for this host and workspace. */
    public fun isSlashCatalogIncomplete(
        workspaceUris: List<String> = emptyList(),
        instanceUuidOverride: String? = null,
    ): Boolean {
        val (scopeKey, _) = resolvedSlashCommandsScopeKey(
            workspaceUris = workspaceUris,
            instanceUuidOverride = instanceUuidOverride,
        )
        return slashCatalogByScopeKey.value[scopeKey]?.isIncomplete ?: true
    }

    /**
     * Refreshes live Desktop slash commands from upstream `GetSlashCommands`, `GetAllSkills`,
     * `GetAllWorkflows`, and `ListMcpPrompts` (throttled per host/workspace unless [force] is `true`).
     *
     * Skills can be several MB, so only [userInitiated] (the user opened the list) or [force] asks the computer.
     * Without them this is [showSavedSlashCommands].
     */
    @Throws(Throwable::class)
    public suspend fun refreshSlashCommands(
        workspaceUris: List<String> = emptyList(),
        cascadeId: String? = null,
        instanceUuidOverride: String? = null,
        force: Boolean = false,
        userInitiated: Boolean = false,
    ): List<SlashCommandItem>? = refreshSlashCommandsWithProgress(
        workspaceUris = workspaceUris,
        cascadeId = cascadeId,
        instanceUuidOverride = instanceUuidOverride,
        force = force,
        userInitiated = userInitiated,
        onPartialCommands = null,
    )

    /**
     * [refreshSlashCommands] with progress. Catalogs are kept per host and workspace:
     * - a catalog younger than 60s is shown without a request;
     * - otherwise the best known list is shown at once and live results are added to it as they arrive.
     *
     * Callers of the same scope share one refresh. It belongs to the coordinator, so closing the popup
     * does not throw away a half-finished skill download.
     */
    @Throws(Throwable::class)
    public suspend fun refreshSlashCommandsWithProgress(
        workspaceUris: List<String> = emptyList(),
        cascadeId: String? = null,
        instanceUuidOverride: String? = null,
        force: Boolean = false,
        userInitiated: Boolean = false,
        onPartialCommands: ((List<SlashCommandItem>) -> Unit)? = null,
    ): List<SlashCommandItem>? {
        if (isVerificationMode) return null
        val (scopeKey, cleanedUris) = resolvedSlashCommandsScopeKey(
            workspaceUris = workspaceUris,
            instanceUuidOverride = instanceUuidOverride,
        )
        val capturedGen = hostSwitchGeneration
        slashMenuScopeKey = scopeKey
        val client = connectionStore.activeClient()?.takeIf { userInitiated || force }
            ?: return showSavedSlashCommands(workspaceUris, instanceUuidOverride)
        if (!force) {
            freshSlashCatalog(scopeKey)?.let { fresh ->
                if (mayPublishSlashScope(scopeKey)) lastSlashCommandsIncomplete = false
                publishSlashCommands(scopeKey, fresh.commands)
                syncSlashRefreshingFlag()
                return fresh.commands
            }
        }
        val lastKnown = lastKnownSlashCommands(scopeKey, cleanedUris)
        if (lastSlashCommandsScopeKey != scopeKey) publishSlashCommands(scopeKey, lastKnown)
        if (!force &&
            lastSlashCommandsFailedScopeKey == scopeKey &&
            lastSlashCommandsFailedSyncMs > 0L &&
            (slashCatalogClockMs() - lastSlashCommandsFailedSyncMs) < SLASH_FAILURE_COOLDOWN_MS
        ) {
            return settingsStore.state.value.liveSlashCommands
        }
        val flight = joinOrStartSlashRefresh(
            client = client,
            scopeKey = scopeKey,
            hostGeneration = capturedGen,
            workspaceUris = cleanedUris,
            cascadeId = cascadeId,
            instanceUuidOverride = instanceUuidOverride,
            force = force,
            userInitiated = userInitiated,
            lastKnown = lastKnown,
        )
        syncSlashRefreshingFlag()
        return try {
            coroutineScope {
                val partialRelay = onPartialCommands?.let { callback ->
                    launch { flight.partials.collect { partial -> if (partial != null) callback(partial) } }
                }
                try {
                    flight.result.await()
                } finally {
                    partialRelay?.cancel()
                }
            }
        } catch (e: CancellationException) {
            // Only a disconnect cancels the shared refresh; a cancelled caller still ends here.
            currentCoroutineContext().ensureActive()
            settingsStore.state.value.liveSlashCommands
        }
    }

    private suspend fun joinOrStartSlashRefresh(
        client: AntigravityKmpRpcClient,
        scopeKey: String,
        hostGeneration: Long,
        workspaceUris: List<String>,
        cascadeId: String?,
        instanceUuidOverride: String?,
        force: Boolean,
        userInitiated: Boolean,
        lastKnown: List<SlashCommandItem>?,
    ): SlashRefreshFlight = slashRefreshMutex.withLock {
        slashRefreshFlights.value.firstOrNull {
            it.scopeKey == scopeKey &&
                it.hostGeneration == hostGeneration &&
                it.result.isActive &&
                (it.force || !force)
        } ?: startSlashRefresh(
            client = client,
            scopeKey = scopeKey,
            hostGeneration = hostGeneration,
            workspaceUris = workspaceUris,
            cascadeId = cascadeId,
            instanceUuidOverride = instanceUuidOverride,
            force = force,
            userInitiated = userInitiated,
            lastKnown = lastKnown,
        )
    }

    private fun startSlashRefresh(
        client: AntigravityKmpRpcClient,
        scopeKey: String,
        hostGeneration: Long,
        workspaceUris: List<String>,
        cascadeId: String?,
        instanceUuidOverride: String?,
        force: Boolean,
        userInitiated: Boolean,
        lastKnown: List<SlashCommandItem>?,
    ): SlashRefreshFlight {
        val startedAtMs = slashCatalogClockMs()
        val hostKey = scopeKey.substringBefore('|')
        val sanitizedCascadeId = cascadeId?.trim()?.takeIf {
            it.isNotEmpty() && !it.startsWith("cas-") && !it.startsWith("cascade-new-")
        }
        val base = lastKnown ?: SlashCommandCatalog.coldStartBase()
        val partials = MutableStateFlow(lastKnown)
        val settings = settingsStore.state.value
        val result = scope.async(workDispatcher, start = CoroutineStart.LAZY) {
            val discovery = client.fetchSlashCommandsDetailed(
                workspaceUris = workspaceUris,
                cascadeId = sanitizedCascadeId,
                instanceUuidOverride = instanceUuidOverride,
                userInitiated = userInitiated,
                forceFreshRead = force,
                modelId = settings.resolvedSelectedModelId,
                isModelAlias = settings.resolvedSelectedIsModelAlias,
                onPartialCommands = { partial ->
                    if (hostSwitchGeneration == hostGeneration) {
                        val shown = settingsStore.state.value.liveSlashCommands
                            .takeIf { lastSlashCommandsScopeKey == scopeKey }
                        val merged = SlashCommandCatalog.mergePartial(base = shown ?: base, partial = partial)
                        partials.value = merged
                        publishSlashCommands(scopeKey, merged)
                    }
                },
            )
            ensureActive()
            val usable = discovery.commands?.takeIf { it.isNotEmpty() }
            val isComplete = usable != null && !discovery.hasPartialPrimaryFailure
            val newerCatalog = slashCatalogByScopeKey.value[scopeKey]
                ?.takeIf { !it.isIncomplete && it.syncedAtMs > startedAtMs }
            if (!isComplete && newerCatalog != null) return@async usable

            val completedAt = slashCatalogClockMs()
            val commands = if (isComplete) usable else usable?.let { SlashCommandCatalog.mergePartial(base, it) }
            if (commands != null) {
                val goneBefore = slashCatalogByScopeKey.value[scopeKey]?.goneSkills.orEmpty()
                rememberSlashCatalog(
                    scopeKey = scopeKey,
                    entry = SlashCatalogEntry(
                        hostKey = hostKey,
                        commands = commands,
                        syncedAtMs = completedAt,
                        isIncomplete = !isComplete,
                        goneSkills = if (isComplete) {
                            MissingSkill.goneFrom(before = lastKnown.orEmpty() + goneBefore, now = commands)
                        } else {
                            goneBefore
                        },
                    ),
                )
            }
            if (isComplete && hostKey.isNotBlank()) {
                cachedSlashCommandsByHostId.update { it + (hostKey to usable.orEmpty()) }
            }
            if (hostSwitchGeneration == hostGeneration) {
                if (isComplete) {
                    if (lastSlashCommandsFailedScopeKey == scopeKey) clearSlashFailure()
                } else {
                    lastSlashCommandsFailedScopeKey = scopeKey
                    lastSlashCommandsFailedSyncMs = completedAt
                }
                if (mayPublishSlashScope(scopeKey)) lastSlashCommandsIncomplete = !isComplete
                if (commands != null) publishSlashCommands(scopeKey, commands)
            }
            usable
        }
        val flight = SlashRefreshFlight(
            scopeKey = scopeKey,
            hostGeneration = hostGeneration,
            force = force,
            partials = partials,
            result = result,
        )
        slashRefreshFlights.update { it + flight }
        result.invokeOnCompletion {
            slashRefreshFlights.update { flights -> flights - flight }
            syncSlashRefreshingFlag()
        }
        result.start()
        return flight
    }

    /**
     * Shows the best `/` list known without asking the computer, for example when the message box gets focus or
     * before the connection is there. A list that belongs to another repository is replaced.
     */
    @Throws(Throwable::class)
    public suspend fun showSavedSlashCommands(
        workspaceUris: List<String> = emptyList(),
        instanceUuidOverride: String? = null,
    ): List<SlashCommandItem>? {
        if (isVerificationMode) return null
        val (scopeKey, cleanedUris) = resolvedSlashCommandsScopeKey(
            workspaceUris = workspaceUris,
            instanceUuidOverride = instanceUuidOverride,
        )
        slashMenuScopeKey = scopeKey
        syncSlashRefreshingFlag()
        val shown = settingsStore.state.value.liveSlashCommands
        if (!shown.isNullOrEmpty() && lastSlashCommandsScopeKey == scopeKey) return shown
        publishSlashCommands(scopeKey, lastKnownSlashCommands(scopeKey, cleanedUris))
        return settingsStore.state.value.liveSlashCommands
    }

    private suspend fun lastKnownSlashCommands(scopeKey: String, workspaceUris: List<String>): List<SlashCommandItem>? =
        slashCatalogByScopeKey.value[scopeKey]?.commands
            ?: cachedSlashCommandsByHostId.value[scopeKey.substringBefore('|')]
                ?.let(SlashCommandCatalog::reusableInOtherWorkspace)
            ?: savedSlashCommands(scopeKey, workspaceUris)

    /**
     * The whole list when the computer itself gave it a few minutes ago at most, here or in another folder. An older one,
     * and one the phone kept from an earlier run, says too little about now: a message with a skill waits for the
     * computer's answer then.
     */
    private fun slashCommandsGivenLately(scopeKey: String): List<SlashCommandItem>? {
        val catalogs = slashCatalogByScopeKey.value
        val nowMs = slashCatalogClockMs()
        fun SlashCatalogEntry.isRecentEnough() = !isIncomplete && nowMs - syncedAtMs < SKILL_LIST_TRUSTED_MS
        catalogs[scopeKey]?.let { here -> return here.commands.takeIf { here.isRecentEnough() } }
        val hostKey = scopeKey.substringBefore('|').ifBlank { return null }
        return catalogs.values
            .filter { it.hostKey == hostKey && it.isRecentEnough() }
            .maxByOrNull { it.syncedAtMs }
            ?.let { SlashCommandCatalog.reusableInOtherWorkspace(it.commands) }
    }

    /** What `/` can show before the computer answers: the static commands and the skills saved on the phone. */
    private suspend fun savedSlashCommands(scopeKey: String, workspaceUris: List<String>): List<SlashCommandItem>? =
        skillInventoryCache.bestKnownSlashCommands(scopeKey.substringBefore('|'), workspaceUris)
            ?.let { SlashCommandCatalog.mergePartial(base = SlashCommandCatalog.coldStartBase(), partial = it) }

    private fun freshSlashCatalog(scopeKey: String): SlashCatalogEntry? =
        slashCatalogByScopeKey.value[scopeKey]?.takeIf {
            !it.isIncomplete && (slashCatalogClockMs() - it.syncedAtMs) < SLASH_CATALOG_FRESH_MS
        }

    private fun rememberSlashCatalog(scopeKey: String, entry: SlashCatalogEntry) {
        slashCatalogByScopeKey.update { catalogs ->
            val kept = if (catalogs.size >= MAX_SLASH_CATALOG_SCOPES && scopeKey !in catalogs) {
                catalogs - catalogs.minBy { it.value.syncedAtMs }.key
            } else {
                catalogs
            }
            kept + (scopeKey to entry)
        }
    }

    private fun mayPublishSlashScope(scopeKey: String): Boolean =
        slashMenuScopeKey.let { it == null || it == scopeKey }

    private fun publishSlashCommands(scopeKey: String, commands: List<SlashCommandItem>?) {
        if (!mayPublishSlashScope(scopeKey)) return
        lastSlashCommandsScopeKey = scopeKey
        if (settingsStore.state.value.liveSlashCommands != commands) {
            settingsStore.setLiveSlashCommands(commands)
        }
    }

    private fun syncSlashRefreshingFlag() {
        fun isRefreshingVisibleScope() = slashRefreshFlights.value.any {
            it.result.isActive && it.hostGeneration == hostSwitchGeneration && mayPublishSlashScope(it.scopeKey)
        }
        // A refresh can finish on another thread between the check and the write: check again after writing.
        do {
            val isRefreshing = isRefreshingVisibleScope()
            settingsStore.setRefreshingSlashCommands(isRefreshing)
        } while (isRefreshing != isRefreshingVisibleScope())
    }

    private fun clearSlashFailure() {
        lastSlashCommandsFailedScopeKey = null
        lastSlashCommandsFailedSyncMs = 0L
    }

    /** Forgets which scope the `/` list shows, but keeps the per-scope catalogs. */
    private fun resetSlashMenuState() {
        lastSlashCommandsScopeKey = null
        slashMenuScopeKey = null
        lastSlashCommandsIncomplete = false
        clearSlashFailure()
        syncSlashRefreshingFlag()
    }

    private suspend fun evictSlashCatalogs(hostKeys: Set<String>) {
        cachedSlashCommandsByHostId.update { it - hostKeys }
        slashCatalogByScopeKey.update { catalogs -> catalogs.filterValues { it.hostKey !in hostKeys } }
        skillInventoryCache.forgetHosts(hostKeys)
    }

    /**
     * Prepares what `@`, Files, Folders, and `/` show first, when the composer gets focus, so the popups open with
     * content. `/` only shows what is saved on the phone. Best effort: does nothing for cloud chats, offline hosts,
     * or a weak network, and errors surface when the user opens the list.
     */
    @Throws(Throwable::class)
    public suspend fun prewarmComposerContext(
        workspaceUri: String? = null,
        isCloudSession: Boolean = false,
        instanceUuidOverride: String? = null,
    ) {
        if (isVerificationMode || isCloudSession) return
        val conn = connectionStore.state.value
        if (!conn.isConnected || conn.isNetworkingSuspended || !conn.isDeviceNetworkReachable) return
        val targetUuid = instanceUuidOverride?.trim()?.takeIf { it.isNotEmpty() }
        if (targetUuid != null && !conn.isLocalHostOnline(targetUuid, null)) return
        if (!currentNetworkBudget().allowBackgroundPreload) return
        val workspaceUris = listOfNotNull(workspaceUri?.trim()?.takeIf { it.isNotEmpty() })
        try {
            coroutineScope {
                launch {
                    val root = resolveWorkspaceBrowseRootUri(workspaceUri, targetUuid) ?: return@launch
                    browseMentionDirectory(
                        directoryPath = "",
                        workspaceRootUri = root,
                        isCloudSession = false,
                        instanceUuidOverride = targetUuid,
                        forceRefresh = false,
                        isPrewarm = true,
                        onCachedResult = null,
                    )
                }
                launch { showSavedSlashCommands(workspaceUris, targetUuid) }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            // Speculative work: the interactive open repeats the request and shows the error.
        }
    }

    /**
     * True when the computer must be asked for its skills before [message] is sent: the user picked a skill, or
     * the message starts with a command the phone does not know. A `/word` further on is mostly a path like
     * `/tmp`, so it only counts while the list is loading anyway: then it may be a skill typed by hand.
     */
    private fun needsSkillsForSend(
        message: String,
        liveCommands: List<SlashCommandItem>?,
        hasSkillOrWorkflowChip: Boolean,
    ): Boolean {
        if (hasSkillOrWorkflowChip && liveCommands.isNullOrEmpty()) return true
        val isLoading = settingsStore.state.value.isRefreshingSlashCommands
        return SlashCommandPromptEncoder.containsUnknownSlashCommand(
            message = if (isLoading) message else message.trimStart().takeWhile { !it.isWhitespace() },
            knownSlashCommands = liveCommands.orEmpty() + SlashCommandItem.allCommands,
        )
    }

    private suspend fun resolveKnownSlashCommandsForSend(
        message: String,
        attachments: List<ComposerAttachmentChip>,
        isCloud: Boolean,
        workspaceUri: String,
        cascadeId: String?,
        instanceUuidOverride: String?,
        allowHydration: Boolean,
    ): List<SlashCommandItem> {
        val hasSkillOrWorkflowChip = attachments.any {
            it.kind == ComposerAttachmentChip.Kind.SKILL || it.kind == ComposerAttachmentChip.Kind.WORKFLOW
        }
        if (!hasSkillOrWorkflowChip && !SlashCommandPromptEncoder.containsPotentialSlashCommand(message)) {
            return emptyList()
        }

        val targetHostKey = instanceUuidOverride?.trim()?.takeIf { it.isNotEmpty() }
            ?: connectionStore.state.value.activeHost?.instanceId?.trim().orEmpty()
        var liveCommands: List<SlashCommandItem>? = if (isCloud || isVerificationMode) {
            null
        } else {
            settingsStore.state.value.liveSlashCommands
                ?: targetHostKey.takeIf { it.isNotEmpty() }?.let { hostKey ->
                    cachedSlashCommandsByHostId.value[hostKey]
                        ?: savedSlashCommands(hostKey, listOf(workspaceUri.trim()).filter { it.isNotEmpty() })
                }
        }

        if (allowHydration &&
            needsSkillsForSend(message, liveCommands, hasSkillOrWorkflowChip) &&
            !isCloud &&
            !isVerificationMode &&
            connectionStore.activeClient() != null
        ) {
            val alreadyLoaded = liveCommands
            liveCommands = withTimeoutOrNull(2_000L) {
                try {
                    refreshSlashCommands(
                        workspaceUris = workspaceUri.takeIf { it.isNotBlank() }?.let(::listOf).orEmpty(),
                        cascadeId = cascadeId?.takeIf {
                            it.isNotBlank() && !it.startsWith("cas-") && !it.startsWith("cascade-new-")
                        },
                        instanceUuidOverride = instanceUuidOverride,
                        force = false,
                        userInitiated = true,
                    )
                } catch (c: CancellationException) {
                    throw c
                } catch (_: Throwable) {
                    null
                }
            } ?: alreadyLoaded
        }

        val combined = SlashCommandItem.commands(
            isRemoteAgent = isCloud,
            customSkills = effectiveCustomSkillsForSlashMenu(),
            isNewConversation = false,
            liveCommands = liveCommands,
        )
        return combined + SlashCommandItem.allCommands
    }

    /**
     * The first skill of a message that the computer doesn't know any more. Null when it knows them all, and when it
     * can't say in time: then the message goes out as it is.
     *
     * @param hasWaited the message lay on the phone until the computer was there. Its skill may have gone meanwhile, so it
     *   waits for the computer's answer too.
     */
    private suspend fun findMissingSkill(
        message: String,
        attachments: List<ComposerAttachmentChip>,
        workspaceUri: String,
        cascadeId: String,
        instanceUuidOverride: String?,
        hasWaited: Boolean = false,
    ): String? {
        val client = connectionStore.activeClient()
        if (isVerificationMode || client == null) return null
        val (scopeKey, workspaceUris) = resolvedSlashCommandsScopeKey(
            workspaceUris = listOf(workspaceUri),
            instanceUuidOverride = instanceUuidOverride,
        )
        val lastKnown = lastKnownSlashCommands(scopeKey, workspaceUris)
        val goneSkills = slashCatalogByScopeKey.value[scopeKey]?.goneSkills.orEmpty()
        val names = MissingSkill.namesIn(message, attachments, known = lastKnown.orEmpty() + goneSkills)
        fun firstMissing(commands: List<SlashCommandItem>) =
            names.firstOrNull { !MissingSkill.isKnown(it, commands + SlashCommandItem.allCommands) }
        if (names.isEmpty()) return null
        val recent = slashCatalogByScopeKey.value[scopeKey]
            ?.takeIf { slashCatalogClockMs() - it.syncedAtMs < SLASH_CATALOG_FRESH_MS }
        // Skills can be several MB: a computer that couldn't say a moment ago isn't asked again for every message.
        if (recent != null && (recent.isIncomplete || firstMissing(recent.commands) == null)) return null

        val given = if (hasWaited) null else slashCommandsGivenLately(scopeKey)
        val flight = joinOrStartSlashRefresh(
            client = client,
            scopeKey = scopeKey,
            hostGeneration = hostSwitchGeneration,
            workspaceUris = workspaceUris,
            cascadeId = cascadeId,
            instanceUuidOverride = instanceUuidOverride,
            force = true,
            userInitiated = true,
            lastKnown = lastKnown,
        )
        // The list is read again beside the message, which doesn't wait for it.
        if (given != null && firstMissing(given) == null) return null
        withTimeoutOrNull(SKILL_CHECK_TIMEOUT_MS) {
            try {
                flight.result.await()
            } catch (_: Throwable) {
                currentCoroutineContext().ensureActive()
                // The message itself meets the same error and shows it.
            }
        }
        val answer = freshSlashCatalog(scopeKey)?.takeIf { it !== recent && it.commands.isNotEmpty() }
        return answer?.let { firstMissing(it.commands) }
    }

    public fun filteredMentionCandidates(
        query: String,
        isCloudSession: Boolean,
        workspaceUri: String = "",
        hostSearchFiles: List<dev.antigravity.shared.model.WorkspaceFileSearchItem> = emptyList(),
        activeCascadeId: String = chatStore.state.value.activeCascadeId,
        browseFilter: dev.antigravity.shared.model.MentionBrowseCategory? = null,
        maxPerSection: Int = 12,
    ): List<dev.antigravity.shared.model.ContextCandidateItem> {
        val conn = connectionStore.state.value
        val settings = settingsStore.state.value
        val isLive = !isVerificationMode && (conn.hasPairedBackend || conn.isConnected)
        val liveRules = if (isLive && !settings.hasLiveCustomizationsCatalog) {
            emptyList()
        } else {
            settings.customizations.rules
        }
        val livePlugins = if (isLive && !settings.hasLiveCustomizationsCatalog) {
            emptyList()
        } else {
            settings.customizations.plugins
        }
        val indexedFiles = if (isCloudSession) {
            emptyList()
        } else {
            val allWorkspaces = conversationSyncStore.state.value.workspaces
            val targetWs = workspaceUri.trim()
            val matching = if (targetWs.isNotEmpty()) {
                allWorkspaces.filter { it.workspaceUri.equals(targetWs, ignoreCase = true) }
            } else {
                allWorkspaces
            }
            (matching.ifEmpty { allWorkspaces }).flatMap { it.indexedFiles }
        }
        val fixtures = if (isVerificationMode) {
            workspaceStore.state.value.contextCandidates
        } else {
            emptyList()
        }
        return dev.antigravity.shared.model.MentionContextEngine.buildCandidates(
            query = query,
            isCloudSession = isCloudSession,
            hostSearchFiles = hostSearchFiles,
            workspaceIndexedFiles = indexedFiles,
            workspaceUri = workspaceUri,
            rules = liveRules,
            conversations = conversationSyncStore.state.value.summaries.filterNot {
                isUnsentLocalNewConversation(it.cascadeId)
            },
            plugins = livePlugins,
            fixtureCandidates = fixtures,
            activeCascadeId = activeCascadeId,
            browseFilter = browseFilter,
            maxPerSection = maxPerSection,
        )
    }

    public fun resolveWorkspaceBrowseRootUri(
        workspaceUri: String?,
        instanceUuidOverride: String? = null,
    ): String? {
        val cleanedWs = workspaceUri?.trim().orEmpty()
        if (cleanedWs.startsWith("cloud://")) return null
        if (cleanedWs.isNotEmpty()) return cleanedWs
        val targetInstanceUuid = instanceUuidOverride?.trim()?.takeIf { it.isNotEmpty() }
        return collectLocalWorkspaceRootsForMention(targetInstanceUuid).singleOrNull()?.first
    }

    @Throws(Throwable::class)
    public suspend fun browseWorkspaceDirectoryForMention(
        directoryPath: String = "",
        workspaceRootUri: String? = null,
        isCloudSession: Boolean = false,
        instanceUuidOverride: String? = null,
        forceRefresh: Boolean = false,
    ): dev.antigravity.shared.model.WorkspaceFileSearchResult? = browseMentionDirectory(
        directoryPath = directoryPath,
        workspaceRootUri = workspaceRootUri,
        isCloudSession = isCloudSession,
        instanceUuidOverride = instanceUuidOverride,
        forceRefresh = forceRefresh,
        isPrewarm = false,
        onCachedResult = null,
    )

    /**
     * [browseWorkspaceDirectoryForMention] that first hands the last known listing to [onCachedResult], so
     * Files & Folders open with content while the refresh runs. A failed refresh keeps those rows and
     * returns them with the error.
     */
    @Throws(Throwable::class)
    public suspend fun browseWorkspaceDirectoryForMentionWithProgress(
        directoryPath: String = "",
        workspaceRootUri: String? = null,
        isCloudSession: Boolean = false,
        instanceUuidOverride: String? = null,
        forceRefresh: Boolean = false,
        onCachedResult: (dev.antigravity.shared.model.WorkspaceFileSearchResult) -> Unit,
    ): dev.antigravity.shared.model.WorkspaceFileSearchResult? = browseMentionDirectory(
        directoryPath = directoryPath,
        workspaceRootUri = workspaceRootUri,
        isCloudSession = isCloudSession,
        instanceUuidOverride = instanceUuidOverride,
        forceRefresh = forceRefresh,
        isPrewarm = false,
        onCachedResult = onCachedResult,
    )

    private suspend fun browseMentionDirectory(
        directoryPath: String,
        workspaceRootUri: String?,
        isCloudSession: Boolean,
        instanceUuidOverride: String?,
        forceRefresh: Boolean,
        isPrewarm: Boolean,
        onCachedResult: ((dev.antigravity.shared.model.WorkspaceFileSearchResult) -> Unit)?,
    ): dev.antigravity.shared.model.WorkspaceFileSearchResult? {
        if (isVerificationMode || isCloudSession) {
            return null
        }
        val cleanedDir = directoryPath.trim()
        val cleanedRoot = workspaceRootUri?.trim().orEmpty()
        if (cleanedDir.startsWith("cloud://") || cleanedRoot.startsWith("cloud://")) {
            return null
        }
        val client = connectionStore.activeClient() ?: return null
        val targetInstanceUuid = instanceUuidOverride?.trim()?.takeIf { it.isNotEmpty() }
        val effectiveRoot = cleanedRoot.ifEmpty { cleanedDir }.ifEmpty {
            val knownLocalWorkspaces = collectLocalWorkspaceRootsForMention(targetInstanceUuid)
            when (knownLocalWorkspaces.size) {
                0 -> return null
                1 -> knownLocalWorkspaces[0].first
                else -> return dev.antigravity.shared.model.WorkspaceFileSearchResult(
                    files = workspaceRootFolderItems(knownLocalWorkspaces),
                )
            }
        }
        val effectiveDir = cleanedDir.ifEmpty { effectiveRoot }
        if (onCachedResult == null) {
            return withContext(Dispatchers.Default) {
                client.browseWorkspaceDirectory(
                    directoryPath = effectiveDir,
                    workspaceRootUri = effectiveRoot,
                    instanceUuidOverride = instanceUuidOverride,
                    forceRefresh = forceRefresh,
                    isPrewarm = isPrewarm,
                )
            }
        }
        return relayingProgress(onCachedResult) { relay ->
            client.browseWorkspaceDirectoryWithProgress(
                directoryPath = effectiveDir,
                workspaceRootUri = effectiveRoot,
                instanceUuidOverride = instanceUuidOverride,
                forceRefresh = forceRefresh,
                onCachedResult = relay,
            )
        }
    }

    @Throws(Throwable::class)
    public suspend fun searchWorkspaceFilesForMention(
        query: String,
        workspaceUri: String? = null,
        isCloudSession: Boolean = false,
        instanceUuidOverride: String? = null,
        limit: Int = 20,
    ): dev.antigravity.shared.model.WorkspaceFileSearchResult {
        if (isVerificationMode || isCloudSession) {
            return dev.antigravity.shared.model.WorkspaceFileSearchResult.empty
        }
        val cleanedWs = workspaceUri?.trim().orEmpty()
        if (cleanedWs.startsWith("cloud://")) {
            return dev.antigravity.shared.model.WorkspaceFileSearchResult.empty
        }
        val client = connectionStore.activeClient()
            ?: return dev.antigravity.shared.model.WorkspaceFileSearchResult.empty
        val targetInstanceUuid = instanceUuidOverride?.trim()?.takeIf { it.isNotEmpty() }
        val knownLocalWorkspaces: List<Pair<String, String>> = if (cleanedWs.isEmpty()) {
            collectLocalWorkspaceRootsForMention(targetInstanceUuid)
        } else {
            emptyList()
        }
        val effectiveWorkspaceUri = cleanedWs.takeIf { it.isNotEmpty() }
            ?: knownLocalWorkspaces.singleOrNull()?.first
        val result = withContext(Dispatchers.Default) {
            client.searchWorkspaceFiles(
                query = query,
                workspaceUri = effectiveWorkspaceUri,
                limit = limit,
                instanceUuidOverride = instanceUuidOverride,
            )
        }
        if (result.files.isEmpty()) {
            val rootFolders = matchingWorkspaceRootFolders(knownLocalWorkspaces, query, limit)
            if (rootFolders.isNotEmpty()) {
                return dev.antigravity.shared.model.WorkspaceFileSearchResult(files = rootFolders)
            }
        }
        return result
    }

    /**
     * [searchWorkspaceFilesForMention] for the open `@` list: hands every known row to [onPartialResult]
     * at once and again after each host answer. The returned result is the final list.
     * See [AntigravityKmpRpcClient.searchWorkspaceFilesWithProgress].
     */
    @Throws(Throwable::class)
    public suspend fun searchWorkspaceFilesForMentionWithProgress(
        query: String,
        workspaceUri: String? = null,
        isCloudSession: Boolean = false,
        instanceUuidOverride: String? = null,
        limit: Int = 20,
        previousFiles: List<dev.antigravity.shared.model.WorkspaceFileSearchItem> = emptyList(),
        typingDebounceMs: Long = 0L,
        onPartialResult: (dev.antigravity.shared.model.WorkspaceFileSearchResult) -> Unit,
    ): dev.antigravity.shared.model.WorkspaceFileSearchResult {
        val cleanedWs = workspaceUri?.trim().orEmpty()
        if (isVerificationMode || isCloudSession || cleanedWs.startsWith("cloud://")) {
            return dev.antigravity.shared.model.WorkspaceFileSearchResult.empty
        }
        val client = connectionStore.activeClient()
            ?: return dev.antigravity.shared.model.WorkspaceFileSearchResult.empty
        val targetInstanceUuid = instanceUuidOverride?.trim()?.takeIf { it.isNotEmpty() }
        val knownLocalWorkspaces = if (cleanedWs.isEmpty()) {
            collectLocalWorkspaceRootsForMention(targetInstanceUuid)
        } else {
            emptyList()
        }
        // Without one workspace to search, the project folders themselves are the first rows.
        val rootFolders = matchingWorkspaceRootFolders(knownLocalWorkspaces, query, limit)
        val leadingFolders = if (knownLocalWorkspaces.size > 1) rootFolders else emptyList()
        if (leadingFolders.isNotEmpty()) {
            onPartialResult(dev.antigravity.shared.model.WorkspaceFileSearchResult(files = leadingFolders))
        }
        fun withLeadingFolders(result: dev.antigravity.shared.model.WorkspaceFileSearchResult) = result.copy(
            files = dev.antigravity.shared.model.MentionContextEngine.mergeSearchFiles(
                shown = leadingFolders,
                incoming = result.files,
            ),
        )
        val result = relayingProgress(onPartialResult) { relay ->
            client.searchWorkspaceFilesWithProgress(
                query = query,
                workspaceUri = cleanedWs.ifEmpty { knownLocalWorkspaces.singleOrNull()?.first },
                limit = limit,
                instanceUuidOverride = instanceUuidOverride,
                previousFiles = previousFiles,
                typingDebounceMs = typingDebounceMs,
                onPartialResult = { relay(withLeadingFolders(it)) },
            )
        }
        return if (result.files.isEmpty() && rootFolders.isNotEmpty()) {
            dev.antigravity.shared.model.WorkspaceFileSearchResult(files = rootFolders)
        } else {
            withLeadingFolders(result)
        }
    }

    /**
     * Runs [block] off the main thread and delivers its progress to [onProgress] in the caller's context,
     * in order. A cancelled caller (closed popup, next keystroke) gets nothing more.
     */
    private suspend fun <P, R> relayingProgress(
        onProgress: (P) -> Unit,
        block: suspend (relay: (P) -> Unit) -> R,
    ): R = coroutineScope {
        val progress = Channel<P>(Channel.CONFLATED)
        val work = async(Dispatchers.Default) {
            try {
                block { progress.trySend(it) }
            } finally {
                progress.close()
            }
        }
        for (item in progress) onProgress(item)
        work.await()
    }

    private fun matchingWorkspaceRootFolders(
        workspaces: List<Pair<String, String>>,
        query: String,
        limit: Int,
    ): List<dev.antigravity.shared.model.WorkspaceFileSearchItem> {
        val q = query.trim().lowercase()
        return workspaceRootFolderItems(workspaces)
            .filter { q.isEmpty() || it.displayName.lowercase().contains(q) || it.path.lowercase().contains(q) }
            .take(limit.coerceIn(1, 50))
    }

    private fun workspaceRootFolderItems(
        workspaces: List<Pair<String, String>>,
    ): List<dev.antigravity.shared.model.WorkspaceFileSearchItem> = workspaces.map { (uri, label) ->
        val cleanName = label.trim().trimEnd('/').ifEmpty {
            uri.removePrefix("file://").trimEnd('/').substringAfterLast('/').ifEmpty { uri }
        }
        val path = dev.antigravity.shared.model.RemoteFolderPathUtils.fileUriToPath(uri)
            .trimEnd('/')
            .ifEmpty { cleanName }
            .let { "$it/" }
        dev.antigravity.shared.model.WorkspaceFileSearchItem(
            path = path,
            displayName = "$cleanName/",
            uri = uri,
            isDirectory = true,
            isRecent = false,
        )
    }

    private fun collectLocalWorkspaceRootsForMention(targetInstanceUuid: String?): List<Pair<String, String>> {
        val seenUris = linkedSetOf<String>()
        val results = mutableListOf<Pair<String, String>>()
        fun addIfEligible(uriRaw: String, nameRaw: String, isCloud: Boolean, originUuid: String?) {
            val uri = uriRaw.trim()
            if (isCloud || uri.isEmpty() || uri.startsWith("cloud://")) return
            if (targetInstanceUuid != null) {
                val origin = originUuid?.trim().orEmpty()
                if (origin.isNotEmpty() && !origin.equals(targetInstanceUuid, ignoreCase = true)) return
            }
            if (seenUris.add(uri.lowercase())) {
                results.add(uri to nameRaw.trim())
            }
        }
        for (ws in conversationSyncStore.state.value.workspaces) {
            addIfEligible(ws.workspaceUri, ws.displayName, ws.isCloud, ws.originInstanceUuid)
        }
        for (proj in workspaceStore.state.value.projects) {
            if (proj.isNoProject) continue
            addIfEligible(
                uriRaw = proj.workspaceUri,
                nameRaw = proj.name,
                isCloud = proj.runtime == dev.antigravity.shared.model.ProjectRuntimeTarget.CLOUD,
                originUuid = proj.originInstanceUuid,
            )
        }
        return results
    }

    @Throws(Throwable::class)
    public suspend fun refreshCustomizations(): CustomizationsCatalog {
        val client = connectionStore.activeClient() ?: return settingsStore.state.value.customizations
        if (client.capabilityProfile().isMethodKnownUnsupported("GetCustomizationsCatalog")) {
            return settingsStore.state.value.customizations
        }
        return refreshCustomizations(
            workspaceUri = null,
            instanceUuidOverride = null,
            isCloudProject = false,
            probeIfOffline = false,
        )
    }

    public fun dismissCapabilityError() {
        _currentActionFeedback.value?.takeIf { it.kind == ActionFeedbackKind.NOTICE }?.let { dismissActionFeedback(id = it.id) }
        clearToldCapabilityErrors()
        workspaceStore.clearCapabilityError()
    }

    /** What a notice has said is over with it. */
    private fun clearToldCapabilityErrors() {
        workspaceStore.clearToldCapabilityError()
        reviewStore.clearCapabilityError()
        orchestrationStore.clearCapabilityError()
        settingsStore.clearCapabilityError()
    }

    public fun presentCapabilityNotice(message: String) {
        val trimmed = message.trim()
        if (trimmed.isEmpty() || isVerificationMode) return
        postActionFeedback(ActionFeedback.notice(id = nextActionFeedbackId("notice"), message = trimmed))
    }

    private fun appLanguage(): AppLanguage = settingsStore.state.value.appearance.language

    /** The computer a conversation runs on, for a sentence about it. Empty when it has no name. */
    private fun conversationComputerName(cascadeId: String): String {
        val summary = conversationSyncStore.state.value.summaries.firstOrNull {
            it.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, cascadeId)
        }
        return connectionStore.state.value.conversationComputerName(
            isInCloud = isSummaryCloudRuntime(cascadeId, summary),
            originInstanceUuid = summary?.originInstanceUuid,
            originHostName = summary?.originHostName,
            language = appLanguage(),
        )
    }

    /** The computer an automation or a project belongs to, for a sentence about it. No id: the connected one. */
    private fun automationComputerName(instanceUuid: String?): String =
        connectionStore.state.value.conversationComputerName(
            isInCloud = instanceUuid == DirectOnePlatformCodec.CLOUD_TRIGGER_ORIGIN_UUID,
            originInstanceUuid = instanceUuid,
            originHostName = null,
            language = appLanguage(),
        )

    /** For where nothing else says what went wrong with an automation. Its page and the list say it themselves. */
    public fun presentAutomationActionError(automationId: String) {
        val message = workspaceStore.state.value.automationActionError(automationId) ?: return
        workspaceStore.clearCapabilityError()
        presentCapabilityNotice(message)
    }

    private fun reportCapabilityError(message: String) {
        presentCapabilityNotice(message)
    }

    private fun failedConversationWrite(cascadeId: String, en: String, zh: String): FailedWrite {
        val language = appLanguage()
        return FailedWrite(language.t(en, zh), conversationComputerName(cascadeId), language)
    }

    private fun reportFailedWrite(cascadeId: String, en: String, zh: String, error: Throwable) {
        reportFailedWrite(failedConversationWrite(cascadeId, en, zh), error)
    }

    private fun reportFailedWrite(failed: FailedWrite, error: Throwable) {
        val isCloudRelay = connectionStore.state.value.activeHost?.channel == RemoteConnectionChannel.CLOUD_RELAY
        reportCapabilityError(
            ComputerFailureWords.couldnt(failed.couldnt, error, failed.computer, failed.language, isCloudRelay),
        )
    }

    public fun postActionFeedback(
        feedback: ActionFeedback,
        onAction: (() -> Unit)? = null,
    ) {
        val replaced = _currentActionFeedback.value
        val replacesNotice = replaced?.kind == ActionFeedbackKind.NOTICE
        if (feedback.tone == ActionFeedbackTone.ERROR && !feedback.isAgain) isLastFailureFelt = false
        unfeltActionFeedback = feelOf(feedback, replaced)?.let { feedback.id to it }
        _currentActionFeedback.value = feedback
        currentActionFeedbackHandler = onAction
        // Not for the next notice: its own error is in the store already.
        if (replacesNotice && feedback.kind != ActionFeedbackKind.NOTICE) clearToldCapabilityErrors()
        restartActionFeedbackTimer()
    }

    /** `FAILED` for a try that didn't work, `WORKED` for what takes the place of its own ring. The others are only seen. */
    private fun feelOf(feedback: ActionFeedback, replaced: ActionFeedback?): ActionFeedbackFeel? = when (feedback.tone) {
        ActionFeedbackTone.ERROR -> ActionFeedbackFeel.FAILED.takeIf { !isLastFailureFelt && isThere(feedback.needs) }
        ActionFeedbackTone.SUCCESS ->
            ActionFeedbackFeel.WORKED.takeIf { replaced?.tone == ActionFeedbackTone.PROGRESS && replaced.kind == feedback.kind }
        ActionFeedbackTone.NEUTRAL, ActionFeedbackTone.PROGRESS -> null
    }

    private fun isThere(need: ActionFeedbackNeed): Boolean = when (need) {
        ActionFeedbackNeed.NOTHING -> true
        ActionFeedbackNeed.NETWORK -> isVerificationMode || connectionStore.state.value.isDeviceNetworkReachable
        ActionFeedbackNeed.COMPUTER -> isComputerThere
    }

    /** Without the computer an act is no try: the line that says why it can't work now comes without a buzz. */
    public val isComputerThere: Boolean
        get() = isVerificationMode || connectionStore.state.value.isConnected

    /**
     * How the toast [id] ends its act, once. Asked for when the toast is seen: under a sheet it waits, and a screen that is
     * made again, after a rotation, doesn't play it a second time. Swift twin: `feelToastNow`.
     */
    public fun takeActionFeedbackFeel(id: String): ActionFeedbackFeel? {
        val feel = unfeltActionFeedback?.takeIf { it.first == id }?.second ?: return null
        unfeltActionFeedback = null
        if (feel == ActionFeedbackFeel.FAILED) isLastFailureFelt = true
        return feel
    }

    /** TalkBack or VoiceOver. While it is on, a toast with a button stays until it is closed. */
    public fun setScreenReaderOn(isOn: Boolean) {
        if (isScreenReaderOn == isOn) return
        isScreenReaderOn = isOn
        restartActionFeedbackTimer()
    }

    /** A sheet covers the toast: it waits, and has its whole time once the sheet is closed. */
    public fun setActionFeedbackHeld(isHeld: Boolean) {
        if (isActionFeedbackHeld == isHeld) return
        isActionFeedbackHeld = isHeld
        restartActionFeedbackTimer()
    }

    private fun restartActionFeedbackTimer() {
        actionFeedbackDismissJob?.cancel()
        actionFeedbackDismissJob = null
        val feedback = _currentActionFeedback.value ?: return
        val dismissMs = feedback.dismissAfterMs(isScreenReaderOn)
        if (!actionFeedbackAutoDismissEnabled || isActionFeedbackHeld || dismissMs == null) return
        actionFeedbackDismissJob = scope.launch {
            try {
                kotlinx.coroutines.delay(dismissMs)
                dismissActionFeedback(id = feedback.id)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Best-effort timer dismissal; never crash host scope
            }
        }
    }

    public fun dismissActionFeedback(id: String? = null) {
        val current = _currentActionFeedback.value
        if (id != null && current?.id != id) return
        actionFeedbackDismissJob?.cancel()
        actionFeedbackDismissJob = null
        _currentActionFeedback.value = null
        currentActionFeedbackHandler = null
        if (current?.kind == ActionFeedbackKind.NOTICE) clearToldCapabilityErrors()
    }

    public fun invokeCurrentActionFeedbackAction() {
        val handler = currentActionFeedbackHandler
        dismissActionFeedback()
        handler?.invoke()
    }

    public fun notifyConversationIdCopied(cascadeId: String) {
        if (cascadeId.isBlank()) return
        postActionFeedback(ActionFeedback.idCopied(id = nextActionFeedbackId("copy")))
    }

    private fun nextActionFeedbackId(prefix: String): String {
        val rev = ++nextActionFeedbackRevision
        return "$prefix-$rev"
    }

    internal fun schedulePendingActionFeedback(operationKey: String, feedback: ActionFeedback) {
        cancelPendingActionFeedback(operationKey)
        val delayMs = actionFeedbackPendingDelayMs
        pendingActionFeedbackJobs[operationKey] = scope.launch {
            try {
                if (delayMs > 0L) {
                    kotlinx.coroutines.delay(delayMs)
                }
                pendingActionFeedbackJobs.remove(operationKey)
                postActionFeedback(feedback)
                val hold = CompletableDeferred<Unit>()
                pendingActionFeedbackHold = hold
                try {
                    kotlinx.coroutines.delay(ActionFeedback.PENDING_SPINNER_HOLD_MS)
                } finally {
                    hold.complete(Unit)
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Best-effort pending spinner; never crash host scope
            }
        }
    }

    internal fun cancelPendingActionFeedback(operationKey: String) {
        pendingActionFeedbackJobs.remove(operationKey)?.cancel()
    }

    /** What came of an operation. It takes the place of the ring once that was there long enough to be seen. */
    internal suspend fun postActionResult(feedback: ActionFeedback, onAction: (() -> Unit)? = null) {
        if (_currentActionFeedback.value?.tone == ActionFeedbackTone.PROGRESS) pendingActionFeedbackHold?.join()
        postActionFeedback(feedback, onAction)
    }

    /** @param namesTheAnswer says that the computer didn't answer, or answered with an error, instead of only "Try again". */
    private fun resolveActionFailureReason(error: Throwable?, namesTheAnswer: Boolean = false): Pair<String, String> {
        val activeHost = connectionStore.state.value.activeHost
        val hostName = activeHost?.hostname?.trim()?.takeIf { it.isNotEmpty() }
        if (namesTheAnswer && error is AntigravityRpcError.HttpError && error.isUnconfirmedWrite) {
            return ComputerFailureWords.sentence(error, hostName, AppLanguage.ENGLISH) to
                ComputerFailureWords.sentence(error, hostName, AppLanguage.ZH_HANS)
        }
        // A rejected sign-in makes the computer look offline too, and signing in again is what helps.
        val failure = error?.let { SheetListFailure.from(it, activeHost?.channel) }
        if (failure?.kind == SheetListFailure.Kind.SIGN_IN) return failure.reasons(hostName)
        val isOffline = when {
            activeHost?.isOnline == false -> true
            error == null -> !connectionStore.state.value.isConnected
            ProtocolCompatibilityEngine.isInstanceNotRegisteredError(error) -> true
            else -> {
                val msg = error.message.orEmpty().lowercase()
                msg.contains("offline") ||
                    msg.contains("not connected") ||
                    msg.contains("connection refused") ||
                    msg.contains("timed out")
            }
        }
        val isUnimplemented = error != null && ProtocolCompatibilityEngine.isMethodUnimplementedError(error)
        return ActionFeedback.resolveFailureReason(
            hostName = hostName,
            isHostOffline = isOffline,
            isMethodUnimplemented = isUnimplemented,
            otherwise = failure?.takeIf { namesTheAnswer }?.reasons(hostName) ?: ActionFeedback.TRY_AGAIN,
        )
    }

    private fun SheetListFailure.reasons(hostName: String?): Pair<String, String> {
        // The whole sentence is too long for a toast.
        if (kind == SheetListFailure.Kind.SIGN_IN && !isHostRefusal) {
            return HostRemovalFailure.SignInExpired.reasonEn to HostRemovalFailure.SignInExpired.reasonZh
        }
        return message(hostName.orEmpty(), AppLanguage.ENGLISH) to message(hostName.orEmpty(), AppLanguage.ZH_HANS)
    }

    /** Takes the uncommitted changes in a file back. When the computer doesn't do it, one toast says why, with Retry. */
    public fun revertFileChanges(cascadeId: String, filePath: String) {
        revertFileChanges(cascadeId, filePath, isAgain = false)
    }

    private fun revertFileChanges(cascadeId: String, filePath: String, isAgain: Boolean) {
        scope.launch {
            val refusal = try {
                val client = awaitActiveClientIfConnecting()
                if (client == null && !isVerificationMode) {
                    null
                } else {
                    reviewStore.discardFile(client = client, cascadeId = cascadeId, filePath = filePath) ?: return@launch
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                e
            }
            val (reasonEn, reasonZh) = resolveActionFailureReason(refusal, namesTheAnswer = true)
            val failed = ActionFeedback.failedRevertFile(
                id = nextActionFeedbackId("revert-file-fail"),
                filePath = filePath,
                reasonEn = reasonEn,
                reasonZh = reasonZh,
            ).copy(isAgain = isAgain)
            // An action whose answer got lost may have worked, so that one is only told as it is.
            val mayHaveWorked = refusal is AntigravityRpcError.HttpError && refusal.isUnconfirmedWrite
            postActionFeedback(
                if (mayHaveWorked) failed.copy(textEn = reasonEn, textZh = reasonZh) else failed,
                onAction = { revertFileChanges(cascadeId, filePath, isAgain = true) },
            )
        }
    }

    @Throws(Throwable::class)
    public suspend fun hydratePersistedDeliveryState(): Boolean = withContext(workDispatcher) {
        hydratePersistedDeliveryState(nowMs = currentTimeMillis())
    }

    internal suspend fun hydratePersistedDeliveryState(nowMs: Long): Boolean {
        val persistedQueued = runCatching { projectionStorage.loadQueuedMessages() }.getOrDefault(emptyList())
        if (persistedQueued.isNotEmpty()) {
            orchestrationStore.restorePersistedQueuedMessages(persistedQueued)
        }
        val hasFreshOutbox = chatStore.hydratePersistedDeliveryState(nowMs = nowMs)
        val failedMap = chatStore.state.value.lastFailedSendByCascadeId
        if (failedMap.isNotEmpty()) {
            for ((cid, failed) in failedMap) {
                val existing = conversationSyncStore.state.value.summaries.firstOrNull { it.cascadeId == cid }
                if (existing != null && existing.status != CortexStepStatus.ERROR) {
                    conversationSyncStore.upsertSummary(
                        existing.copy(
                            status = CortexStepStatus.ERROR,
                            statusSubtitle = failedSendSubtitle(failed.errorMessage),
                            updatedAtEpochMs = maxOf(existing.updatedAtEpochMs, failed.failedAtEpochMs),
                        )
                    )
                }
            }
        }
        if (hasFreshOutbox && !isVerificationMode) {
            scheduleOutboxAutoReplay()
        }
        return hasFreshOutbox
    }

    @Throws(Throwable::class)
    public suspend fun hydrateOfflineCache() {
        withContext(workDispatcher) {
            try {
                hydrateOfflineCacheInternal()
            } finally {
                onLaunchDataRead(LaunchData.OFFLINE_CACHE)
            }
        }
    }

    private suspend fun hydrateOfflineCacheInternal() {
        conversationSyncStore.hydrateFromCache()
        hydratePersistedDeliveryState()
        val summaries = conversationSyncStore.state.value.summaries
        if (summaries.isEmpty()) return
        // Disk-hydrated cache snapshots predate the live session; require SWR revalidation on
        // first open so cold launch never serves stale cached messages via 0-RTT as if completed.
        chatStore.markAllFreshnessStaleForRevalidation()
        val idsToWarm = buildList {
            val maxWarmCount = 24
            val activeCid = chatStore.state.value.activeCascadeId
            if (activeCid.isNotBlank() && summaries.any { it.cascadeId == activeCid }) {
                add(activeCid)
            }
            for (s in summaries) {
                if (!s.isArchived &&
                    (s.status == CortexStepStatus.IN_PROGRESS ||
                        s.status == CortexStepStatus.PENDING ||
                        s.status == CortexStepStatus.WAITING ||
                        s.status == CortexStepStatus.BLOCKED) &&
                    s.cascadeId !in this
                ) {
                    add(s.cascadeId)
                }
                if (size >= maxWarmCount) break
            }
            for (s in summaries) {
                if (!s.isArchived && s.isPinned && s.cascadeId !in this) add(s.cascadeId)
                if (size >= maxWarmCount) break
            }
            for (s in summaries) {
                if (s.needsTitleHydration && s.cascadeId !in this) add(s.cascadeId)
                if (size >= maxWarmCount) break
            }
            for (s in summaries) {
                if (!s.isArchived && s.cascadeId !in this) add(s.cascadeId)
                if (size >= maxWarmCount) break
            }
        }
        val warmed = chatStore.warmCachedSteps(idsToWarm)
        if (warmed.isNotEmpty()) {
            conversationSyncStore.markStepsCached(warmed.keys)
            val host = connectionStore.state.value.activeHost
            for ((cid, steps) in warmed) {
                val summary = conversationSyncStore.state.value.summaries.firstOrNull { it.cascadeId == cid }
                if (summary != null && summary.needsTitleHydration) {
                    conversationSyncStore.applyHydratedStepsMetadata(
                        host = host,
                        cascadeId = cid,
                        steps = steps,
                        persist = host != null,
                    )
                }
            }
        }
    }

    @Throws(Throwable::class)
    public suspend fun connectDirectLan(
        endpointUrlString: String,
        csrfToken: String,
        certSha256: String? = null,
        hostName: String = "Desktop",
        isRestoringSavedSession: Boolean = false,
        startSummaryStream: Boolean = true,
    ): BackendHandshakeResult = withContext(workDispatcher) {
        clearInteractiveDemoStateBeforeLiveConnect()
        val handshake = connectionStore.connectDirectLan(
            endpointUrlString = endpointUrlString,
            csrfToken = csrfToken,
            certSha256 = certSha256,
            hostName = hostName,
            isRestoringSavedSession = isRestoringSavedSession,
        )
        onHandshakeSucceeded(handshake, startSummaryStream)
        handshake
    }

    @Throws(Throwable::class)
    public suspend fun connectCloudRelay(
        relayUrlString: String,
        sessionCookie: String,
        authUser: String? = null,
        resolvedInstanceUuid: String? = null,
        relayApiKey: String? = null,
        hostName: String = "Antigravity Desktop",
        isRestoringSavedSession: Boolean = false,
        strictTargetMatch: Boolean = false,
        startSummaryStream: Boolean = true,
    ): BackendHandshakeResult = withContext(workDispatcher) {
        clearInteractiveDemoStateBeforeLiveConnect()
        val handshake = connectionStore.connectCloudRelay(
            relayUrlString = relayUrlString,
            sessionCookie = sessionCookie,
            authUser = authUser,
            resolvedInstanceUuid = resolvedInstanceUuid,
            relayApiKey = relayApiKey,
            hostName = hostName,
            isRestoringSavedSession = isRestoringSavedSession,
            strictTargetMatch = strictTargetMatch,
        )
        onHandshakeSucceeded(handshake, startSummaryStream)
        handshake
    }

    @Throws(Throwable::class)
    public suspend fun connectWithPairingUri(
        rawUri: String,
        fallbackCookie: String = "",
        startSummaryStream: Boolean = true,
    ): BackendHandshakeResult = withContext(workDispatcher) {
        clearInteractiveDemoStateBeforeLiveConnect()
        val handshake = connectionStore.connectWithPairingUri(rawUri, fallbackCookie)
        onHandshakeSucceeded(handshake, startSummaryStream)
        handshake
    }

    /** A pairing link that was scanned, typed or opened outside the app. False when it didn't connect, which is said then. */
    @Throws(Throwable::class)
    public suspend fun openPairingLink(rawUri: String): Boolean = try {
        connectWithPairingUri(rawUri)
        true
    } catch (error: CancellationException) {
        throw error
    } catch (error: Throwable) {
        sayPairingLinkFailed(error, addressOf(rawUri)) { openPairingLink(rawUri) }
        false
    }

    private val _pairingLinkQuestion = MutableStateFlow<PairingLinkQuestion?>(null)

    /** A link from outside the app that waits for a yes. */
    public val pairingLinkQuestion: StateFlow<PairingLinkQuestion?> = _pairingLinkQuestion.asStateFlow()

    /**
     * A pairing link came from another app or a web page. Anybody can make one, so it asks first, and until
     * [connectAskedLink] nothing is sent and nothing changes. A computer of the relay that is paired already opens at once.
     */
    @Throws(Throwable::class)
    public suspend fun receivePairingLink(rawUri: String) {
        val question = PairingLinkQuestion.of(rawUri)
        when {
            question == null -> sayPairingLinkFailed(connectionStore.refuseLink(rawUri)) {}
            connectionStore.isLinkToPairedComputer(rawUri) -> connectOpenedLink(rawUri)
            else -> _pairingLinkQuestion.value = question
        }
    }

    /** No to [pairingLinkQuestion]. */
    public fun forgetAskedLink() {
        _pairingLinkQuestion.value = null
    }

    /** Yes to [pairingLinkQuestion]. It goes on when the page that asked is gone. */
    public fun connectAskedLink() {
        val link = _pairingLinkQuestion.getAndUpdate { null }?.link ?: return
        scope.launch { connectOpenedLink(link) }
    }

    private suspend fun connectOpenedLink(rawUri: String) {
        try {
            withContext(workDispatcher) {
                clearInteractiveDemoStateBeforeLiveConnect()
                onHandshakeSucceeded(connectionStore.connectWithOpenedLink(rawUri), startSummaryStream = true)
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            sayPairingLinkFailed(error, addressOf(rawUri)) { connectOpenedLink(rawUri) }
            goOnWithTheComputerBefore()
        }
    }

    /** It was not connected when the link came, so nothing else tries it now. */
    private suspend fun goOnWithTheComputerBefore() {
        val connection = connectionStore.state.value
        if (!connection.hasPairedBackend || connection.isConnected || connection.isConnecting) return
        try {
            restoreSavedSession()
        } catch (error: CancellationException) {
            throw error
        } catch (_: Throwable) {
            // The connection says itself that the computer is offline, and tries again.
        }
    }

    /**
     * Why a link didn't connect, in the words of the page to pair on: by that page while nothing is paired, else in a toast.
     * Its Retry does [again].
     *
     * @param address where the link leads. Without one it says "your computer".
     */
    public fun sayPairingLinkFailed(error: Throwable, address: String? = null, again: suspend () -> Unit) {
        if (error is CancellationException) return
        val note = ConnectionErrorWords.note(error)
        val connection = connectionStore.state.value
        if (!connection.hasPairedBackend && !connection.errorText.isNullOrBlank()) return
        fun words(language: AppLanguage) =
            ConnectionErrorWords.pairingInToast(note, address, connection.isDeviceNetworkReachable, language)
        postActionFeedback(
            ActionFeedback.failedPairingLink(
                id = nextActionFeedbackId("pairing-link"),
                textEn = words(AppLanguage.ENGLISH),
                textZh = words(AppLanguage.ZH_HANS),
                canRetry = !ConnectionErrorWords.isForeignCode(note) && !ConnectionErrorWords.isSignInMissing(note),
            ),
            onAction = {
                scope.launch {
                    try {
                        again()
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (failure: Throwable) {
                        sayPairingLinkFailed(failure, address, again)
                    }
                }
            },
        )
    }

    private fun addressOf(pairingLink: String): String? = PairingLinkQuestion.of(pairingLink)?.address

    private val restoreCoalesceMutex = Mutex()
    private var inFlightRestoreDeferred: kotlinx.coroutines.Deferred<BackendHandshakeResult?>? = null
    private val foregroundRecoveryMutex = Mutex()
    private var inFlightForegroundRecoveryDeferred: kotlinx.coroutines.Deferred<Unit>? = null
    private var inFlightForegroundRecoveryStrength: Int = 0

    @Throws(Throwable::class)
    public suspend fun restoreSavedSession(startSummaryStream: Boolean = true): BackendHandshakeResult? =
        withContext(workDispatcher) {
            restoreSavedSessionCoalesced(startSummaryStream = startSummaryStream, isBackgroundRecovery = false)
        }

    private suspend fun restoreSavedSessionCoalesced(
        startSummaryStream: Boolean = true,
        isBackgroundRecovery: Boolean = false,
    ): BackendHandshakeResult? {
        val (deferred, isOwner) = restoreCoalesceMutex.withLock {
            val existing = inFlightRestoreDeferred
            if (existing != null && existing.isActive) {
                existing to false
            } else {
                val created = scope.async(workDispatcher) {
                    try {
                        restoreSavedSessionInternal(
                            startSummaryStream = startSummaryStream,
                            isBackgroundRecovery = isBackgroundRecovery,
                        )
                    } finally {
                        // Without credentials, or when something can't be read, there is nothing more to wait for.
                        onLaunchDataRead(LaunchData.STORED_COMPUTERS)
                    }
                }
                inFlightRestoreDeferred = created
                created to true
            }
        }
        return try {
            deferred.await()
        } finally {
            if (isOwner) {
                restoreCoalesceMutex.withLock {
                    if (inFlightRestoreDeferred === deferred) {
                        inFlightRestoreDeferred = null
                    }
                }
            }
        }
    }

    private suspend fun restoreSavedSessionInternal(
        startSummaryStream: Boolean = true,
        isBackgroundRecovery: Boolean = false,
    ): BackendHandshakeResult? {
        if (!isBackgroundRecovery) {
            conversationSyncStore.hydrateFromCache()
            hydratePersistedDeliveryState()
            val cacheTag = if (conversationSyncStore.state.value.summaries.isNotEmpty() ||
                connectionStore.state.value.knownHosts.isNotEmpty()
            ) {
                "hit"
            } else {
                "miss"
            }
            if (connectionStore.launchResumeTimeline.currentSessionId() == null) {
                beginLaunchOrResumeSession(
                    triggerLabel = LaunchResumeTrigger.COLD_LAUNCH.label,
                    targetHostId = connectionStore.state.value.activeHost?.instanceId,
                    cacheState = cacheTag,
                )
            }
            if (cacheTag == "hit") {
                markLaunchResumeMilestone(LaunchResumeTimeline.STAGE_FIRST_CONTENT)
            }
        }
        val handshake = try {
            connectionStore.restoreSavedSessionInternal(
                strictTargetMatchOverride = null,
                isBackgroundRecovery = isBackgroundRecovery,
                onStoredHostsRead = { onLaunchDataRead(LaunchData.STORED_COMPUTERS) },
            ) ?: return null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            if (startSummaryStream && connectionStore.state.value.hasPairedBackend) {
                summaryStreamEnabled = true
                startForegroundConnectivityLoopIfNeeded()
            }
            throw e
        }
        onHandshakeSucceeded(handshake, startSummaryStream)
        return handshake
    }

    public fun beginOptimisticConnectingSession(
        hostName: String,
        channel: RemoteConnectionChannel,
        endpointUrlString: String,
        instanceId: String? = null,
        isRestoringSaved: Boolean = false,
    ) {
        if (isVerificationMode) return
        connectionStore.beginOptimisticConnectingSession(
            hostName = hostName,
            channel = channel,
            endpointUrlString = endpointUrlString,
            instanceId = instanceId,
            isRestoringSaved = isRestoringSaved,
        )
    }

    public fun cancelPendingConnectionAttempt() {
        connectionStore.cancelPendingConnectionAttempt()
    }

    public fun lastHandshakeDiagnostic(): String =
        connectionStore.currentHandshakeDiagnostic()

    private fun activeLocalOriginInstanceUuid(): String? {
        val raw = connectionStore.state.value.activeHost?.instanceId?.trim().orEmpty()
        return raw.takeIf { it.isNotEmpty() && it != "unpaired" && it != "auto" }
    }

    private fun localProjectMatchesHost(
        project: ProjectWorkspace,
        targetInstanceUuid: String?,
        targetHostName: String?,
    ): Boolean {
        if (project.runtime == ProjectRuntimeTarget.CLOUD) return false
        val projUuid = project.originInstanceUuid?.trim().orEmpty()
        val reqUuid = targetInstanceUuid?.trim().orEmpty()
        if (projUuid.isNotEmpty() && reqUuid.isNotEmpty()) {
            return projUuid == reqUuid
        }
        val projHost = project.hostName.trim()
        val reqHost = targetHostName?.trim().orEmpty()
        if (projHost.isNotEmpty() && reqHost.isNotEmpty() && projHost != "Cloud") {
            return projHost == reqHost
        }
        return projUuid.isEmpty()
    }

    /**
     * Resolves a target [ProjectWorkspace] for a new/draft conversation without allowing an unscoped
     * `"Recents"` / `"No Project"` slug (or same-name repo) to borrow another host's or runtime's bucket.
     */
    public fun resolveTargetProjectForDraft(
        projectSlug: String,
        workspaceUri: String = "",
        isCloud: Boolean? = null,
        originInstanceUuid: String? = null,
        originHostName: String? = null,
    ): ProjectWorkspace? {
        val conn = connectionStore.state.value
        val activeHost = conn.activeHost
        val hostScope = conn.selectedHostScope
        val allProjects = (workspaceStore.state.value.projects + conversationSyncStore.state.value.projects)
            .distinctBy { it.id }
        val trimmedSlug = projectSlug.trim()
        val trimmedWorkspace = workspaceUri.trim()

        val targetLocalUuid = originInstanceUuid?.trim()?.takeIf { it.isNotEmpty() && it != "unpaired" && it != "auto" }
            ?: (hostScope as? AgentsHostFilterScope.LocalHost)?.id?.trim()?.takeIf { it.isNotEmpty() && it != "unpaired" && it != "auto" }
            ?: activeLocalOriginInstanceUuid()
        val targetLocalHostName = originHostName?.trim()?.takeIf { it.isNotEmpty() && it != "Cloud" }
            ?: (hostScope as? AgentsHostFilterScope.LocalHost)?.name?.trim()?.takeIf { it.isNotEmpty() }
            ?: activeHost?.hostname?.trim().orEmpty()

        val lowerSlug = trimmedSlug.lowercase()
        val isExplicitHostScoped = lowerSlug.startsWith("host:")
        val isExplicitCloudScoped = lowerSlug.startsWith("cloud:")
        val isNoProjSlug = trimmedSlug.isNotEmpty() && AntigravityCloudDetector.isNoProjectSlug(trimmedSlug)

        if (isExplicitHostScoped || isExplicitCloudScoped) {
            return allProjects.firstOrNull { it.id == trimmedSlug }
        }

        if (isNoProjSlug) {
            val wantCloud = isCloud ?: (hostScope is AgentsHostFilterScope.AntigravityCloud)
            return if (wantCloud) {
                allProjects.firstOrNull { it.isNoProject && it.runtime == ProjectRuntimeTarget.CLOUD }
            } else {
                allProjects.firstOrNull {
                    it.isNoProject && localProjectMatchesHost(it, targetLocalUuid, targetLocalHostName)
                }
            }
        }

        val namedCandidates = allProjects.filterNot { it.isNoProject }
        val runtimeFiltered = if (isCloud != null) {
            namedCandidates.filter { (it.runtime == ProjectRuntimeTarget.CLOUD) == isCloud }
        } else {
            namedCandidates
        }

        if (trimmedWorkspace.isNotEmpty()) {
            runtimeFiltered.firstOrNull {
                it.workspaceUri == trimmedWorkspace &&
                    (it.runtime == ProjectRuntimeTarget.CLOUD || localProjectMatchesHost(it, targetLocalUuid, targetLocalHostName))
            }?.let { return it }
            runtimeFiltered.firstOrNull { it.workspaceUri == trimmedWorkspace }?.let { return it }
        }

        if (trimmedSlug.isEmpty()) return null

        val preferScopedLocal = isCloud == false ||
            (isCloud == null && (hostScope is AgentsHostFilterScope.LocalHost || !originInstanceUuid.isNullOrBlank()))
        if (preferScopedLocal) {
            runtimeFiltered.firstOrNull {
                (it.id == trimmedSlug || it.name.equals(trimmedSlug, ignoreCase = true)) &&
                    localProjectMatchesHost(it, targetLocalUuid, targetLocalHostName)
            }?.let { return it }
        }

        if (isCloud == true || (isCloud == null && hostScope is AgentsHostFilterScope.AntigravityCloud)) {
            runtimeFiltered.firstOrNull {
                it.runtime == ProjectRuntimeTarget.CLOUD &&
                    (it.id == trimmedSlug || it.name.equals(trimmedSlug, ignoreCase = true))
            }?.let { return it }
        }

        runtimeFiltered.firstOrNull { it.id == trimmedSlug }?.let { return it }
        runtimeFiltered.firstOrNull {
            it.name.equals(trimmedSlug, ignoreCase = true) &&
                localProjectMatchesHost(it, targetLocalUuid, targetLocalHostName)
        }?.let { return it }
        return runtimeFiltered.firstOrNull { it.name.equals(trimmedSlug, ignoreCase = true) }
    }

    /**
     * Creates an optimistic local conversation draft without prematurely firing `startConversation`
     * while the initial backend handshake is still connecting. The first `sendMessage(..., isOptimisticDraft = true)`
     * call lazily promotes the draft to a real backend cascade ID once connected.
     */
    public fun createLocalDraftConversation(
        workspaceUri: String = "",
        projectSlug: String = "",
        title: String = "New Conversation",
        isCloud: Boolean? = null,
        cloudProjectId: String? = null,
        originInstanceUuid: String? = null,
        originHostName: String? = null,
        branchName: String? = null,
        localProjectId: String? = null,
    ): String {
        val draftId = "cascade-new-${dev.antigravity.shared.protocol.currentTimeMillis()}"
        val conn = connectionStore.state.value
        val activeHost = conn.activeHost
        val hostScope = conn.selectedHostScope
        val allProjects = (workspaceStore.state.value.projects + conversationSyncStore.state.value.projects)
            .distinctBy { it.id }
        val trimmedSlug = projectSlug.trim()
        val trimmedWorkspace = workspaceUri.trim()

        val targetLocalUuid = originInstanceUuid?.trim()?.takeIf { it.isNotEmpty() && it != "unpaired" && it != "auto" }
            ?: (hostScope as? AgentsHostFilterScope.LocalHost)?.id?.trim()?.takeIf { it.isNotEmpty() && it != "unpaired" && it != "auto" }
            ?: activeLocalOriginInstanceUuid()
        val targetLocalHostName = originHostName?.trim()?.takeIf { it.isNotEmpty() && it != "Cloud" }
            ?: (hostScope as? AgentsHostFilterScope.LocalHost)?.name?.trim()?.takeIf { it.isNotEmpty() }
            ?: activeHost?.hostname?.trim().orEmpty()

        val directMatched = resolveTargetProjectForDraft(
            projectSlug = trimmedSlug,
            workspaceUri = trimmedWorkspace,
            isCloud = isCloud,
            originInstanceUuid = originInstanceUuid,
            originHostName = originHostName,
        )
        val selectedProjectIdInStore = workspaceStore.state.value.selectedProjectId.trim()
        val isBlankExplicitNoProject = trimmedSlug.isBlank() &&
            directMatched == null &&
            AntigravityCloudDetector.isExplicitNoProjectSelection(selectedProjectIdInStore)
        val scopedBlankFallback = if (trimmedSlug.isBlank() && directMatched == null && !isBlankExplicitNoProject) {
            val scopedNamed = allProjects.filter { proj ->
                !proj.isNoProject &&
                    (isCloud == null || (proj.runtime == ProjectRuntimeTarget.CLOUD) == isCloud) &&
                    projectMatchesHostScope(proj, hostScope)
            }
            val matchedSelected = selectedProjectIdInStore.takeIf { it.isNotEmpty() }?.let { selId ->
                scopedNamed.firstOrNull { it.id == selId }
                    ?: scopedNamed.firstOrNull {
                        val strippedSel = AntigravityCloudDetector.stripProjectScopePrefix(selId)
                        it.name.equals(strippedSel, ignoreCase = true)
                    }
            }
            matchedSelected
                ?: scopedNamed.firstOrNull {
                    it.runtime == ProjectRuntimeTarget.CLOUD || localProjectMatchesHost(it, targetLocalUuid, targetLocalHostName)
                }
                ?: scopedNamed.firstOrNull()
        } else {
            null
        }
        val matchedProject = directMatched ?: scopedBlankFallback
        val rawResolvedProject = trimmedSlug.ifBlank {
            matchedProject?.id ?: AntigravityCloudDetector.NO_PROJECT_DISPLAY_NAME
        }
        val isUnassigned = (matchedProject?.isNoProject == true) ||
            (matchedProject == null && AntigravityCloudDetector.isNoProjectSlug(rawResolvedProject))
        val resolvedIsCloud = isCloud
            ?: ((matchedProject?.runtime == ProjectRuntimeTarget.CLOUD)
                || AntigravityCloudDetector.isCloudWorkspaceUri(trimmedWorkspace)
                || rawResolvedProject.lowercase().startsWith("cloud:")
                || (matchedProject == null && hostScope is AgentsHostFilterScope.AntigravityCloud))
        val canonicalProject = when {
            isUnassigned && (rawResolvedProject.lowercase().startsWith("cloud:") || resolvedIsCloud) ->
                "cloud:${AntigravityCloudDetector.NO_PROJECT_DISPLAY_NAME}"
            isUnassigned && matchedProject != null -> matchedProject.id
            isUnassigned -> AntigravityCloudDetector.NO_PROJECT_DISPLAY_NAME
            matchedProject != null -> matchedProject.id
            else -> rawResolvedProject
        }
        val resolvedWorkspace = if (isUnassigned) {
            ""
        } else {
            trimmedWorkspace.ifBlank {
                matchedProject?.workspaceUri
                    ?: allProjects.firstOrNull { it.id == canonicalProject }?.workspaceUri.orEmpty()
            }
        }
        val resolvedCloudProjectId = if (isUnassigned) {
            null
        } else {
            AntigravityCloudDetector.nonSentinelCloudProjectId(cloudProjectId)
                ?: AntigravityCloudDetector.nonSentinelCloudProjectId(matchedProject?.cloudProjectId)
        }
        val resolvedLocalProjectId = if (isUnassigned || resolvedIsCloud) {
            null
        } else {
            localProjectId?.takeIf { it.isNotBlank() && !AntigravityCloudDetector.isNoProjectSlug(it) }
                ?: matchedProject?.localProjectId
        }
        val resolvedOriginUuid = originInstanceUuid?.takeIf { it.isNotBlank() && it != "unpaired" && it != "auto" }
            ?: if (resolvedIsCloud) {
                matchedProject?.takeIf { it.runtime == ProjectRuntimeTarget.CLOUD }?.originInstanceUuid
            } else {
                matchedProject?.originInstanceUuid?.takeIf { it.isNotBlank() } ?: targetLocalUuid
            }
        val resolvedOriginHostName = originHostName?.takeIf { it.isNotBlank() }
            ?: if (resolvedIsCloud) {
                "Antigravity"
            } else {
                matchedProject?.hostName?.takeIf { it.isNotBlank() && it != "Cloud" }
                    ?: targetLocalHostName.takeIf { it.isNotBlank() }
                    ?: activeHost?.hostname
            }
        val resolvedBranch = if (isUnassigned) {
            ""
        } else {
            val cachedRepoBranch = if (!resolvedIsCloud && resolvedWorkspace.isNotBlank()) {
                workspaceStore.cachedRepoBranches(resolvedWorkspace, resolvedOriginUuid)
                    ?.currentBranchName
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() }
            } else {
                null
            }
            branchName?.trim()?.takeIf { it.isNotEmpty() }
                ?: cachedRepoBranch
                ?: matchedProject?.activeBranch?.trim()?.takeIf { it.isNotEmpty() }
                ?: ""
        }
        val autoPin = workspaceStore.state.value.displayOptions.autoPinOnMessage
        conversationSyncStore.upsertSummary(
            CascadeSummary(
                cascadeId = draftId,
                title = title,
                projectSlug = canonicalProject,
                workspaceUri = resolvedWorkspace,
                branchName = resolvedBranch,
                status = CortexStepStatus.UNSPECIFIED,
                stepCount = 0,
                currentStepIndex = 0,
                totalSteps = 0,
                statusSubtitle = "New conversation",
                isPinned = autoPin,
                isCloud = resolvedIsCloud,
                cloudProjectId = resolvedCloudProjectId,
                localProjectId = resolvedLocalProjectId,
                originInstanceUuid = resolvedOriginUuid,
                originHostName = resolvedOriginHostName,
                updatedAtEpochMs = dev.antigravity.shared.protocol.currentTimeMillis(),
                hasResolvedTitle = true,
                hasAuthoritativeAnnotations = autoPin,
            ),
        )
        if (autoPin) {
            conversationSyncStore.recordPendingPinOverride(draftId, isPinned = true)
        }
        if (resolvedIsCloud) {
            knownCloudCascadeIds.update { it + draftId }
        }
        chatStore.setActiveCascade(draftId)
        return draftId
    }

    public data class MaterializedPendingDraft(
        public val cascadeId: String,
        public val messageBody: String,
        public val workspaceUri: String,
        public val isCloud: Boolean,
        public val cloudProjectId: String?,
        public val localProjectId: String?,
        public val originInstanceUuid: String?,
    )

    public fun pairedLocalHosts(): List<RemoteHostInstance> {
        val conn = connectionStore.state.value
        val selectedLocalId = (conn.selectedHostScope as? AgentsHostFilterScope.LocalHost)?.id
        val authoritativeRelayIds = if (conn.activeHost?.channel == RemoteConnectionChannel.CLOUD_RELAY &&
            conn.availableRelayInstances.isNotEmpty()
        ) {
            conn.availableRelayInstances.mapTo(HashSet()) { it.uuid }
        } else {
            emptySet()
        }
        val filtered = conn.knownHosts
            .filter { host ->
                host.instanceId != "unpaired" &&
                    host.instanceId != "antigravity-cloud" &&
                    !host.hostname.equals("cloud", ignoreCase = true) &&
                    (authoritativeRelayIds.isEmpty() ||
                        host.channel != RemoteConnectionChannel.CLOUD_RELAY ||
                        host.instanceId in authoritativeRelayIds ||
                        host.instanceId == conn.activeHost?.instanceId ||
                        (selectedLocalId != null && host.instanceId == selectedLocalId))
            }
            .distinctBy { it.instanceId }
        if (filtered.isNotEmpty()) return filtered
        val active = conn.activeHost
        if (active != null &&
            active.instanceId != "unpaired" &&
            active.instanceId != "antigravity-cloud" &&
            !active.hostname.equals("cloud", ignoreCase = true) &&
            (authoritativeRelayIds.isEmpty() ||
                active.channel != RemoteConnectionChannel.CLOUD_RELAY ||
                active.instanceId in authoritativeRelayIds)
        ) {
            return listOf(active)
        }
        return emptyList()
    }

    /**
     * Instantly opens an unsent `/automation` draft conversation without triggering any RPCs,
     * `StartCascade`, or `summaries` mutation until the user taps Send on an online target device.
     */
    public fun openAutomationPromptDraft(
        prompt: String = "",
        projectSlug: String? = null,
    ): PendingDraftConversation {
        val trimmedRaw = prompt.trim()
        val strippedBody = when {
            trimmedRaw.equals("/automation", ignoreCase = true) -> ""
            trimmedRaw.lowercase().startsWith("/automation ") -> trimmedRaw.drop("/automation ".length).trim()
            else -> trimmedRaw
        }
        val initialBody = strippedBody.ifEmpty { DEFAULT_AUTOMATION_GUIDED_PROMPT }

        val conn = connectionStore.state.value
        val localHosts = pairedLocalHosts()
        val selectedHost: Pair<String?, String> = when (val scope = conn.selectedHostScope) {
            is AgentsHostFilterScope.LocalHost -> {
                val matched = localHosts.firstOrNull {
                    it.instanceId == scope.id || it.hostname.equals(scope.name, ignoreCase = true)
                }
                if (matched != null) {
                    matched.instanceId to matched.hostname
                } else {
                    scope.id.takeIf { it.isNotBlank() } to scope.name.ifBlank { conn.activeHost?.hostname ?: "Desktop" }
                }
            }
            AgentsHostFilterScope.AllHosts,
            AgentsHostFilterScope.AntigravityCloud,
            -> {
                val activeLocal = conn.activeHost?.takeIf {
                    it.instanceId != "unpaired" &&
                        it.instanceId != "antigravity-cloud" &&
                        !it.hostname.equals("cloud", ignoreCase = true)
                }
                val fallback = activeLocal?.takeIf { conn.isLocalHostOnline(it.instanceId, it.hostname) }
                    ?: localHosts.firstOrNull { conn.isLocalHostOnline(it.instanceId, it.hostname) }
                    ?: activeLocal
                    ?: localHosts.firstOrNull()
                fallback?.instanceId to (fallback?.hostname ?: "Desktop")
            }
        }
        val targetInstanceUuid = selectedHost.first?.takeIf { it.isNotBlank() }
        val targetHostName = selectedHost.second.ifBlank { "Desktop" }
        val hostScopeForProjects = if (targetInstanceUuid != null) {
            AgentsHostFilterScope.LocalHost(targetInstanceUuid, targetHostName)
        } else {
            AgentsHostFilterScope.AllHosts
        }

        val allLocalProjects = (workspaceStore.state.value.projects + conversationSyncStore.state.value.projects)
            .distinctBy { it.id }
            .filter { proj ->
                proj.runtime != ProjectRuntimeTarget.CLOUD &&
                    !proj.isNoProject &&
                    (localHosts.size <= 1 || projectMatchesHostScope(proj, hostScopeForProjects))
            }
        val explicitSlug = projectSlug?.trim().orEmpty()
        val matchedProject = if (explicitSlug.isNotEmpty() && !AntigravityCloudDetector.isNoProjectSlug(explicitSlug)) {
            allLocalProjects.firstOrNull { it.id == explicitSlug || it.name.equals(explicitSlug, ignoreCase = true) }
        } else {
            null
        }

        val draft = PendingDraftConversation(
            projectId = matchedProject?.id ?: AntigravityCloudDetector.NO_PROJECT_DISPLAY_NAME,
            projectName = matchedProject?.name ?: AntigravityCloudDetector.NO_PROJECT_DISPLAY_NAME,
            workspaceUri = matchedProject?.workspaceUri.orEmpty(),
            isCloud = false,
            cloudProjectId = null,
            originInstanceUuid = targetInstanceUuid ?: matchedProject?.originInstanceUuid,
            originHostName = targetHostName,
            localProjectId = matchedProject?.localProjectId,
            title = "New Automation",
            workflowCommand = "/automation",
            defaultGuidedPrompt = DEFAULT_AUTOMATION_GUIDED_PROMPT,
        )
        workspaceStore.clearComposerChips()
        stopLiveChatStream()
        chatStore.setPendingDraftConversation(
            draft = draft,
            workflowCommand = "/automation",
            draftText = initialBody,
        )
        return draft
    }

    /**
     * The page [cascadeId] stands for as long as nothing was sent from it: the draft (blank), or a new conversation that
     * only this phone knows.
     */
    public fun openUnsentConversation(cascadeId: String = chatStore.state.value.activeCascadeId): PendingDraftConversation? {
        if (cascadeId.isBlank()) return chatStore.state.value.pendingDraftConversation
        if (!isUnsentLocalNewConversation(cascadeId)) return null
        val sync = conversationSyncStore.state.value
        val summary = sync.summaries.firstOrNull { it.cascadeId == cascadeId } ?: return null
        val project = (workspaceStore.state.value.projects + sync.projects).firstOrNull { it.id == summary.projectSlug }
        return PendingDraftConversation(
            projectId = summary.projectSlug,
            projectName = project?.name ?: AntigravityCloudDetector.stripProjectScopePrefix(summary.projectSlug),
            workspaceUri = summary.workspaceUri,
            isCloud = isSummaryCloudRuntime(cascadeId, summary),
            cloudProjectId = summary.cloudProjectId,
            originInstanceUuid = summary.originInstanceUuid,
            originHostName = summary.originHostName,
            localProjectId = summary.localProjectId,
            title = summary.title,
        )
    }

    /** The draft keeps where it goes for itself, a new conversation in the row it already has. */
    private fun retargetOpenPage(target: PendingDraftConversation) {
        val cascadeId = chatStore.state.value.activeCascadeId
        if (cascadeId.isBlank()) {
            chatStore.updatePendingDraftConversation { target }
            return
        }
        val summary = conversationSyncStore.state.value.summaries.firstOrNull { it.cascadeId == cascadeId } ?: return
        val isSameProject = summary.projectSlug == target.projectId && summary.isCloud == target.isCloud
        knownCloudCascadeIds.update { if (target.isCloud) it + cascadeId else it - cascadeId }
        if (!target.isCloud) conversationSyncStore.forgetCloudId(cascadeId)
        conversationSyncStore.upsertSummary(
            summary.copy(
                projectSlug = target.projectId,
                workspaceUri = target.workspaceUri,
                branchName = if (isSameProject) summary.branchName else checkedOutBranch(target),
                isCloud = target.isCloud,
                cloudProjectId = target.cloudProjectId,
                localProjectId = target.localProjectId,
                originInstanceUuid = target.originInstanceUuid,
                originHostName = target.originHostName,
            ),
        )
    }

    private fun checkedOutBranch(target: PendingDraftConversation): String {
        if (target.workspaceUri.isBlank()) return ""
        val cached = if (target.isCloud) {
            null
        } else {
            workspaceStore.cachedRepoBranches(target.workspaceUri, target.originInstanceUuid)?.currentBranchName
        }
        val project = (workspaceStore.state.value.projects + conversationSyncStore.state.value.projects)
            .firstOrNull { it.id == target.projectId }
        return (cached?.ifBlank { null } ?: project?.activeBranch).orEmpty().trim()
    }

    public fun updatePendingDraftProject(projectSlug: String) {
        val open = openUnsentConversation() ?: return
        // What ran in the cloud has no computer to stay on.
        val current = if (open.isCloud) {
            open.copy(originInstanceUuid = activeLocalOriginInstanceUuid(), originHostName = connectionStore.state.value.activeHost?.hostname)
        } else {
            open
        }
        val trimmed = projectSlug.trim()
        if (trimmed.isEmpty() || AntigravityCloudDetector.isNoProjectSlug(trimmed)) {
            retargetOpenPage(
                current.copy(
                    projectId = AntigravityCloudDetector.NO_PROJECT_DISPLAY_NAME,
                    projectName = AntigravityCloudDetector.NO_PROJECT_DISPLAY_NAME,
                    workspaceUri = "",
                    isCloud = false,
                    cloudProjectId = null,
                    localProjectId = null,
                ),
            )
            return
        }
        val isCloudSlug = trimmed.lowercase().startsWith("cloud:")
        val match = resolveTargetProjectForDraft(
            projectSlug = trimmed,
            isCloud = if (isCloudSlug) true else null,
            originInstanceUuid = current.originInstanceUuid,
            originHostName = current.originHostName,
        )
        retargetOpenPage(
            if (match != null && !match.isNoProject) {
                val isCloudProj = match.runtime == ProjectRuntimeTarget.CLOUD
                (if (isCloudProj) open else current).copy(
                    projectId = match.id,
                    projectName = match.name,
                    workspaceUri = match.workspaceUri,
                    isCloud = isCloudProj,
                    cloudProjectId = if (isCloudProj) match.cloudProjectId else null,
                    localProjectId = if (isCloudProj) null else match.localProjectId,
                )
            } else {
                current.copy(
                    projectId = trimmed,
                    projectName = trimmed,
                    workspaceUri = "",
                    isCloud = isCloudSlug,
                    cloudProjectId = null,
                    localProjectId = null,
                )
            },
        )
    }

    /**
     * Switches the target device of the page nobody has written in yet synchronously (zero network calls)
     * and resets its selected project to `No Project` if it does not belong to the new host.
     */
    public fun updatePendingDraftHost(instanceId: String, hostname: String) {
        val current = openUnsentConversation() ?: return
        val trimmedId = instanceId.trim()
        val trimmedName = hostname.trim().ifEmpty { current.originHostName ?: "Desktop" }
        val localHosts = pairedLocalHosts()
        val newHostScope = AgentsHostFilterScope.LocalHost(trimmedId, trimmedName)

        val allProjects = (workspaceStore.state.value.projects + conversationSyncStore.state.value.projects)
            .distinctBy { it.id }
        val existingProject = if (!AntigravityCloudDetector.isNoProjectSlug(current.projectId)) {
            allProjects.firstOrNull { it.id == current.projectId || it.name == current.projectName }
        } else {
            null
        }
        val keepExistingProject = existingProject != null &&
            existingProject.runtime != ProjectRuntimeTarget.CLOUD &&
            (localHosts.size <= 1 || projectMatchesHostScope(existingProject, newHostScope))

        retargetOpenPage(
            current.copy(
                originInstanceUuid = trimmedId.takeIf { it.isNotEmpty() },
                originHostName = trimmedName,
                isCloud = false,
                projectId = if (keepExistingProject) current.projectId else AntigravityCloudDetector.NO_PROJECT_DISPLAY_NAME,
                projectName = if (keepExistingProject) current.projectName else AntigravityCloudDetector.NO_PROJECT_DISPLAY_NAME,
                workspaceUri = if (keepExistingProject) current.workspaceUri else "",
                cloudProjectId = null,
                localProjectId = if (keepExistingProject) current.localProjectId else null,
            ),
        )
    }

    /**
     * Retry on a page that wasn't sent yet. Over the relay its list says it fastest; without one, or without an answer, the
     * connection is tried. The page goes on saying what is wrong, so a failure only has to be written down.
     */
    @Throws(Throwable::class)
    public suspend fun lookForUnsentPageComputer() {
        val conn = connectionStore.state.value
        if (conn.activeHost?.channel == RemoteConnectionChannel.CLOUD_RELAY && conn.isDeviceNetworkReachable) {
            val listed = recordingFailure { refreshAvailableRelayHosts(verifyEndToEnd = false) }
            if (listed != null) return
        }
        recordingFailure { reconnectNow() }
    }

    private suspend fun <T> recordingFailure(look: suspend () -> T): T? = try {
        look()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        connectionStore.recordDiagnosticEvent("unsent-page-retry-failed", e.message ?: "unknown")
        null
    }

    public fun discardPendingDraftConversation() {
        val chat = chatStore.state.value
        if (chat.pendingDraftConversation == null) return
        chatStore.discardPendingDraftConversation()
        workspaceStore.clearComposerChips()
    }

    /**
     * Removes unsent local draft conversations (`cascade-new-*` / `cas-<8hex>`) that have no sent
     * messages so abandoned blank drafts never linger in memory, drawers, or cached projections.
     */
    public fun discardUnsentEmptyLocalDrafts(excludingCascadeId: String? = null) {
        val candidates = buildSet {
            conversationSyncStore.state.value.summaries
                .filter { it.cascadeId != excludingCascadeId && isUnsentLocalNewConversation(it.cascadeId) }
                .forEach { add(it.cascadeId) }
            val activeCid = chatStore.state.value.activeCascadeId
            if (activeCid.isNotBlank() &&
                activeCid != excludingCascadeId &&
                isUnsentLocalNewConversation(activeCid)
            ) {
                add(activeCid)
            }
        }
        if (candidates.isEmpty()) return
        for (draftId in candidates) {
            conversationSyncStore.removeSummary(draftId)
            chatStore.removeLocalDraftState(draftId)
        }
        knownCloudCascadeIds.update { it - candidates }
        optimisticSendActiveUntilMsByCascadeId.update { it - candidates }
    }

    public fun isPendingDraftTargetHostOnline(
        draft: PendingDraftConversation? = chatStore.state.value.pendingDraftConversation,
    ): Boolean {
        val target = draft ?: return true
        if (isVerificationMode) return true
        val conn = connectionStore.state.value
        if (!conn.hasPairedBackend && !conn.isConnected) return true
        if (!conn.isDeviceNetworkReachable) return false
        if (target.isCloud) {
            return conn.isHostScopeOnline(AgentsHostFilterScope.AntigravityCloud)
        }
        return conn.isLocalHostOnline(
            instanceId = target.originInstanceUuid,
            hostname = target.originHostName ?: conn.activeHost?.hostname,
        )
    }

    public fun materializePendingDraftForSend(
        rawText: String,
        attachments: List<ComposerAttachmentChip> = emptyList(),
    ): MaterializedPendingDraft? {
        val chatSnapshot = chatStore.state.value
        val draft = chatSnapshot.pendingDraftConversation ?: return null
        if (!isPendingDraftTargetHostOnline(draft)) {
            return null
        }
        val trimmed = rawText.trim()
        val combinedText = PromptCapsule.messageOf(draft.workflowCommand, trimmed)
        if (combinedText.isEmpty() && attachments.isEmpty()) {
            return null
        }
        val pastedTexts = attachments.mapNotNull { it.decodedPromptTextItem() }
        val assembledPrompt = LongText.assemblePrompt(typedText = combinedText, pastedTexts = pastedTexts)
        val messageBody = when {
            // The pasted texts travel as attachments, and the send puts them in front of the words.
            assembledPrompt.hasPastedTexts -> assembledPrompt.typedText
            combinedText.isNotEmpty() -> combinedText
            else -> filesOnlyPrompt(attachments)
        }
        val isDefaultGuided = trimmed == draft.defaultGuidedPrompt
        val effectiveTitle = if (trimmed.isNotEmpty() && !isDefaultGuided && draft.title == "New Automation") {
            trimmed.take(48)
        } else {
            draft.title
        }
        val cascadeId = createLocalDraftConversation(
            workspaceUri = draft.workspaceUri,
            projectSlug = draft.projectId,
            title = effectiveTitle,
            isCloud = draft.isCloud,
            cloudProjectId = draft.cloudProjectId,
            originInstanceUuid = draft.originInstanceUuid,
            originHostName = if (draft.isCloud) "Antigravity" else draft.originHostName,
            localProjectId = if (draft.isCloud) null else draft.localProjectId,
        )
        return MaterializedPendingDraft(
            cascadeId = cascadeId,
            messageBody = messageBody,
            workspaceUri = draft.workspaceUri,
            isCloud = draft.isCloud,
            cloudProjectId = draft.cloudProjectId,
            localProjectId = if (draft.isCloud) null else draft.localProjectId,
            originInstanceUuid = draft.originInstanceUuid,
        )
    }

    /**
     * Determines accurately whether a conversation targets Antigravity Cloud vs a paired local Mac/PC,
     * preventing same-name Cloud projects from hijacking concrete local `file://` workspaces.
     */
    public fun isSummaryCloudRuntime(cascadeId: String, summary: CascadeSummary?): Boolean {
        val effectiveSummary = summary ?: if (cascadeId.isNotBlank()) {
            conversationSyncStore.state.value.summaries.firstOrNull {
                it.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, cascadeId)
            }
        } else {
            null
        }
        if (effectiveSummary?.isCloud == true) return true
        val uri = effectiveSummary?.workspaceUri.orEmpty()
        if (AntigravityCloudDetector.isCloudWorkspaceUri(uri, cascadeId = cascadeId)) {
            return true
        }
        if (effectiveSummary != null &&
            uri.startsWith("file://") &&
            !AntigravityCloudDetector.isPlaygroundScratchUri(uri)
        ) {
            return false
        }
        if (cascadeId.isNotBlank()) {
            val bareId = AntigravityCloudDetector.bareCascadeIdentifier(cascadeId)
            val knownIds = knownCloudCascadeIds.value
            if (cascadeId in knownIds || bareId in knownIds || conversationSyncStore.isKnownCloudCascadeId(cascadeId)) {
                return true
            }
        }
        if (effectiveSummary == null) {
            conversationSyncStore.sentConversationRuntime(cascadeId)?.let { return it.isCloud }
        }
        val allProjects = (workspaceStore.state.value.projects + conversationSyncStore.state.value.projects)
            .distinctBy { it.id }
        if (effectiveSummary == null) {
            if (connectionStore.state.value.selectedHostScope is AgentsHostFilterScope.AntigravityCloud) {
                return true
            }
            val selectedProjId = workspaceStore.state.value.selectedProjectId
            if (selectedProjId.isNotBlank() && !AntigravityCloudDetector.isNoProjectSlug(selectedProjId)) {
                allProjects.firstOrNull { !it.isNoProject && (it.id == selectedProjId || it.name == selectedProjId) }?.let {
                    if (it.runtime == ProjectRuntimeTarget.CLOUD) return true
                }
            }
            return false
        }
        val cpid = effectiveSummary.cloudProjectId
        if (!cpid.isNullOrBlank()) {
            allProjects.firstOrNull { it.cloudProjectId == cpid || it.id == cpid }?.let {
                return it.runtime == ProjectRuntimeTarget.CLOUD
            }
        }
        if (uri.isNotBlank()) {
            allProjects.firstOrNull { it.workspaceUri.equals(uri, ignoreCase = true) }?.let {
                return it.runtime == ProjectRuntimeTarget.CLOUD
            }
        }
        if (effectiveSummary.projectSlug.isNotBlank()) {
            val slugMatches = allProjects.filter {
                it.id == effectiveSummary.projectSlug || it.name.equals(effectiveSummary.projectSlug, ignoreCase = true)
            }
            if (slugMatches.size == 1) {
                return slugMatches[0].runtime == ProjectRuntimeTarget.CLOUD
            }
            return false
        }
        return false
    }

    @Throws(Throwable::class)
    public suspend fun probeHostReachability(
        allowCrossHostFallback: Boolean = true,
        verifyEndToEnd: Boolean = false,
    ): HostReachabilityProbeResult = withContext(workDispatcher) {
        probeHostReachabilityInternal(
            allowCrossHostFallback = allowCrossHostFallback,
            verifyEndToEnd = verifyEndToEnd,
            deferOfflineTransition = false,
        )
    }

    @Throws(Throwable::class)
    public suspend fun probeHostReachability(
        allowCrossHostFallback: Boolean,
        verifyEndToEnd: Boolean,
        deferOfflineTransition: Boolean,
    ): HostReachabilityProbeResult = probeHostReachabilityInternal(
        allowCrossHostFallback = allowCrossHostFallback,
        verifyEndToEnd = verifyEndToEnd,
        deferOfflineTransition = deferOfflineTransition,
    )

    @Throws(Throwable::class)
    public suspend fun isRelayInstanceKnownLive(instanceUuid: String): Boolean {
        val clean = instanceUuid.trim()
        if (clean.isEmpty()) return false
        return connectionStore.activeClient()?.isRelayInstanceKnownLive(clean) == true
    }

    internal suspend fun probeHostReachabilityInternal(
        allowCrossHostFallback: Boolean = true,
        verifyEndToEnd: Boolean = false,
        deferOfflineTransition: Boolean = false,
        deadlineBudget: OperationDeadlineBudget? = null,
        prioritizeSelectedTargetOnly: Boolean = false,
    ): HostReachabilityProbeResult {
        val hadClientBefore = connectionStore.hasActiveBackendClient()
        val previousHostId = connectionStore.state.value.activeHost?.instanceId
        relayTopologyEpoch.update { it + 1L }
        val result = connectionStore.probeHostReachabilityInternal(
            allowCrossHostFallback = allowCrossHostFallback,
            verifyEndToEnd = verifyEndToEnd,
            deferOfflineTransition = deferOfflineTransition,
            deadlineBudget = deadlineBudget,
            prioritizeSelectedTargetOnly = prioritizeSelectedTargetOnly,
        )
        val nowMs = currentTimeMillis()
        if (result.availableRelayInstances.isNotEmpty()) {
            lastRelayTopologyProbeAtMs = nowMs
            relayTopologyEpoch.update { it + 1L }
        }
        if (result.isSelectedHostOnline) {
            consecutiveSyncFailures = 0
            lastBackendActivityAtMs = nowMs
            val client = connectionStore.activeClient()
            val host = connectionStore.state.value.activeHost
            val selectedHostChanged = previousHostId != null &&
                host?.instanceId != null &&
                previousHostId != host.instanceId
            val streamNeedsStart = !hadClientBefore ||
                !conversationSyncStore.hasActiveSummaryStream() ||
                selectedHostChanged
            if (summaryStreamEnabled && streamNeedsStart && client != null && host != null && host.isOnline) {
                startManagedSummaryStream(client, host)
            }
        }
        return result
    }

    /**
     * Lightweight, throttled Cloud Relay `ListInstances` refresh for UI entry points
     * (host switcher menu, sidebar drawer, passive Settings entry) so peer statuses stay fresh
     * without duplicating probes during rapid navigation.
     */
    @Throws(Throwable::class)
    public suspend fun refreshAvailableRelayHostsIfStale(
        minIntervalMs: Long = 5_000L,
        verifyEndToEnd: Boolean = false,
    ): HostReachabilityProbeResult? {
        if (isVerificationMode) return null
        val conn = connectionStore.state.value
        if (conn.isNetworkingSuspended || !conn.isDeviceNetworkReachable) return null
        if (conn.activeHost?.channel != RemoteConnectionChannel.CLOUD_RELAY) return null
        if (conn.isConnecting || conn.isRefreshingRelayHosts) return null
        val nowMs = currentTimeMillis()
        if (lastRelayTopologyProbeAtMs > 0L && (nowMs - lastRelayTopologyProbeAtMs) < minIntervalMs) {
            return null
        }
        return refreshAvailableRelayHosts(verifyEndToEnd = verifyEndToEnd)
    }

    /**
     * Triggers a throttled, coalesced conversation refresh when the sidebar drawer opens if
     * the previous sync was incomplete (e.g. `GetAllCascadeTrajectories` timed out), no summaries
     * are loaded yet, or the last complete sync is older than [minIntervalMs].
     */
    @Throws(Throwable::class)
    public suspend fun refreshConversationsForDrawerIfNeeded(
        minIntervalMs: Long = 8_000L,
    ): Boolean {
        if (isVerificationMode) return false
        val conn = connectionStore.state.value
        if (conn.isNetworkingSuspended || !conn.hasPairedBackend || !conn.isDeviceNetworkReachable) return false
        if (conn.isConnecting || conversationSyncStore.state.value.isRefreshing) return false
        if (connectionStore.activeClient() == null) return false
        val syncSnapshot = conversationSyncStore.state.value
        val nowMs = currentTimeMillis()
        val isStale = lastFullSyncAtMs == 0L || (nowMs - lastFullSyncAtMs) >= minIntervalMs
        if (!syncSnapshot.hasIncompleteSummarySync && syncSnapshot.summaries.isNotEmpty() && !isStale) {
            return false
        }
        refreshWorkspacesAndSummaries(skipRelayListRefresh = false, userInitiated = true)
        return true
    }

    /**
     * Probes Cloud Relay hosts end-to-end (mirroring iOS `refreshAvailableRelayHosts`) so Settings
     * and Home always display live ground-truth online/offline status instead of stale metadata.
     */
    @Throws(Throwable::class)
    public suspend fun refreshAvailableRelayHosts(verifyEndToEnd: Boolean = true): HostReachabilityProbeResult? {
        if (isVerificationMode) return null
        val conn = connectionStore.state.value
        if (conn.isNetworkingSuspended || !conn.isDeviceNetworkReachable) return null
        if (connectionStore.activeClient() == null) return null
        if (conn.isRefreshingRelayHosts) return null
        connectionStore.setRefreshingRelayHosts(true)
        return try {
            val previousHostId = conn.activeHost?.instanceId
            val allowCrossHost = conn.selectedHostScope !is AgentsHostFilterScope.LocalHost
            val shouldDeferOffline = !verifyEndToEnd &&
                conn.isConnected &&
                conn.activeHost?.isOnline == true &&
                conn.activeHost.channel == RemoteConnectionChannel.CLOUD_RELAY
            var probe = probeHostReachabilityInternal(
                allowCrossHostFallback = allowCrossHost,
                verifyEndToEnd = verifyEndToEnd,
                deferOfflineTransition = shouldDeferOffline,
            )
            if (!probe.isSelectedHostOnline && shouldDeferOffline) {
                if (softOfflineConfirmDelayMs > 0L) {
                    delay(softOfflineConfirmDelayMs)
                }
                val confirmConn = connectionStore.state.value
                if (!confirmConn.isNetworkingSuspended && confirmConn.isDeviceNetworkReachable) {
                    probe = probeHostReachabilityInternal(
                        allowCrossHostFallback = allowCrossHost,
                        verifyEndToEnd = false,
                        deferOfflineTransition = false,
                    )
                    if (probe.isSelectedHostOnline) {
                        connectionStore.recordDiagnosticEvent(
                            code = "soft-offline-absorbed",
                            detail = "Transient passive refresh DISCONNECTED blip absorbed on recheck",
                        )
                    }
                }
            }
            val updatedConn = connectionStore.state.value
            val client = connectionStore.activeClient()
            val host = updatedConn.activeHost
            val selectedHostChanged = previousHostId != null &&
                host?.instanceId != null &&
                previousHostId != host.instanceId
            if (summaryStreamEnabled && probe.isSelectedHostOnline && client != null && host != null && host.isOnline) {
                if (!conversationSyncStore.hasActiveSummaryStream() || selectedHostChanged) {
                    startManagedSummaryStream(client, host)
                }
            } else if (!probe.isSelectedHostOnline) {
                conversationSyncStore.stopSummarySubscriptionStream()
            }
            probe
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            null
        } finally {
            connectionStore.setRefreshingRelayHosts(false)
        }
    }

    /**
     * Permanently deletes an offline host from Google Cloud Relay (`ApiService/DeleteInstance`)
     * and prunes it from persisted local caches. A failure is shown to the user before it is rethrown.
     */
    @Throws(Throwable::class)
    public suspend fun deleteOfflineHost(instanceUuid: String): Boolean = deleteOfflineHost(instanceUuid, isAgain = false)

    private suspend fun deleteOfflineHost(instanceUuid: String, isAgain: Boolean): Boolean = withContext(workDispatcher) {
        val cleanId = instanceUuid.trim()
        val preDeleteConn = connectionStore.state.value
        val targetHostnames = linkedSetOf<String>()
        preDeleteConn.knownHosts.firstOrNull { it.instanceId == cleanId }?.hostname?.trim()
            ?.takeIf { it.isNotEmpty() }?.let { targetHostnames.add(it) }
        preDeleteConn.availableRelayInstances.firstOrNull { it.uuid == cleanId }?.name?.trim()
            ?.takeIf { it.isNotEmpty() }?.let { targetHostnames.add(it) }
        val deleted = try {
            connectionStore.deleteOfflineHost(
                instanceUuid = cleanId,
                isVerificationMode = isVerificationMode,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            reportHostRemovalFailure(cleanId, hostName = targetHostnames.firstOrNull().orEmpty(), error = e, isAgain = isAgain)
            throw e
        }
        if (deleted && cleanId.isNotEmpty()) {
            purgeDeletedHostStateAndCaches(
                instanceUuids = setOf(cleanId),
                hostnames = targetHostnames,
            )
        }
        deleted
    }

    /** Posted as action feedback: `errorText` describes the connection and the next good sync clears it. */
    private fun reportHostRemovalFailure(instanceUuid: String, hostName: String, error: Throwable, isAgain: Boolean) {
        postActionFeedback(
            ActionFeedback.failedHostRemoval(
                id = nextActionFeedbackId("remove-host-fail"),
                hostName = hostName,
                failure = hostRemovalFailure(error),
            ).copy(isAgain = isAgain),
            onAction = {
                scope.launch {
                    try {
                        deleteOfflineHost(instanceUuid, isAgain = true)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Throwable) {
                        // Already reported by the call above.
                    }
                }
            },
        )
    }

    /**
     * Calls `ApiService/DeleteInstance` on Cloud Relay and prunes KMP's local host cache
     * (used by iOS `KmpCoreEngineAdapter`).
     */
    @Throws(Throwable::class)
    public suspend fun deleteRelayInstance(instanceUuid: String): Unit = withContext(workDispatcher) {
        if (isVerificationMode) return@withContext
        val cleanId = instanceUuid.trim()
        val preDeleteConn = connectionStore.state.value
        val targetHostnames = linkedSetOf<String>()
        preDeleteConn.knownHosts.firstOrNull { it.instanceId == cleanId }?.hostname?.trim()
            ?.takeIf { it.isNotEmpty() }?.let { targetHostnames.add(it) }
        preDeleteConn.availableRelayInstances.firstOrNull { it.uuid == cleanId }?.name?.trim()
            ?.takeIf { it.isNotEmpty() }?.let { targetHostnames.add(it) }
        connectionStore.deleteRelayInstance(cleanId)
        if (cleanId.isNotEmpty()) {
            purgeDeletedHostStateAndCaches(
                instanceUuids = setOf(cleanId),
                hostnames = targetHostnames,
            )
        }
    }

    private suspend fun purgeDeletedHostStateAndCaches(
        instanceUuids: Set<String>,
        hostnames: Set<String> = emptySet(),
    ) {
        val cleanUuids = instanceUuids.map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        if (cleanUuids.isEmpty() && hostnames.isEmpty()) return
        workspaceStore.forgetUnavailableAutomationHosts(cleanUuids)
        val postConn = connectionStore.state.value
        val remainingHostnames = linkedSetOf<String>()
        for (h in postConn.knownHosts) {
            val name = h.hostname.trim()
            if (name.isNotEmpty()) remainingHostnames.add(name)
        }
        for (inst in postConn.availableRelayInstances) {
            val name = inst.name.trim()
            if (name.isNotEmpty()) remainingHostnames.add(name)
        }

        val pruned = conversationSyncStore.purgeHostData(
            instanceUuids = cleanUuids,
            hostnames = hostnames,
            remainingHostnames = remainingHostnames,
        )
        workspaceStore.pruneHostData(
            instanceUuids = cleanUuids,
            hostnames = hostnames,
            remainingHostnames = remainingHostnames,
        )

        val hostKeysToUnbind = linkedSetOf<String>()
        hostKeysToUnbind.addAll(pruned.purgedHostKeys)
        for (uuid in cleanUuids) {
            hostKeysToUnbind.add("host:$uuid")
            hostKeysToUnbind.add(uuid)
        }
        var unbindCarriedCascades = false
        for (key in hostKeysToUnbind) {
            chatStore.unbindHostAndPurgeCache(
                hostScopeKey = key,
                cascadeIds = if (!unbindCarriedCascades) pruned.purgedCascadeIds else emptySet(),
            )
            unbindCarriedCascades = true
        }
        if (!unbindCarriedCascades && pruned.purgedCascadeIds.isNotEmpty()) {
            chatStore.unbindHostAndPurgeCache(
                hostScopeKey = "",
                cascadeIds = pruned.purgedCascadeIds,
            )
        }

        val keysToEvict = cleanUuids + hostKeysToUnbind
        if (keysToEvict.isNotEmpty()) {
            evictSlashCatalogs(keysToEvict.toSet())
            cachedPermissionsByHostId.update { it - keysToEvict }
            consecutiveLightTimeoutsByHostKey.update { it - keysToEvict }
            backgroundProjectIndexJobsByHostKey.update { map ->
                for (k in keysToEvict) map[k]?.cancel()
                map - keysToEvict
            }
            auxiliaryMetadataJobByHostKey.update { map ->
                for (k in keysToEvict) map[k]?.cancel()
                map - keysToEvict
            }
        }
        reconcileSelectedProjectForScope(connectionStore.state.value.selectedHostScope)
    }

    private suspend fun pruneOrphanedCloudRelayHostsIfAuthoritative(
        listedInstances: List<RelayInstanceInfo>,
    ) {
        val authoritativeInstances = connectionStore.withoutRemovedHosts(listedInstances)
        if (authoritativeInstances.isEmpty()) return
        val conn = connectionStore.state.value
        if (conn.activeHost?.channel != RemoteConnectionChannel.CLOUD_RELAY) return
        val authoritativeUuids = authoritativeInstances.map { it.uuid.trim() }.filter { it.isNotEmpty() }.toSet()
        if (authoritativeUuids.isEmpty()) return
        val authoritativeHostnames = authoritativeInstances.map { it.name.trim() }.filter { it.isNotEmpty() }.toSet()
        val directHosts = conn.knownHosts.filter { it.channel != RemoteConnectionChannel.CLOUD_RELAY }
        val directIds = directHosts.map { it.instanceId.trim() }.filter { it.isNotEmpty() }.toSet()
        val directHostnames = directHosts.map { it.hostname.trim() }.filter { it.isNotEmpty() }.toSet()

        connectionStore.pruneOrphanedCloudRelayKnownHosts(authoritativeUuids)

        val pruned = conversationSyncStore.pruneOrphanedCloudRelayHosts(
            authoritativeRelayUuids = authoritativeUuids,
            authoritativeRelayHostnames = authoritativeHostnames,
            activeDirectHostIds = directIds,
            activeDirectHostnames = directHostnames,
        )

        fun isProtectedDirectOrDefault(uuid: String, hostname: String): Boolean {
            if (uuid in directIds || uuid == "unpaired" || uuid == "antigravity-cloud") return true
            if (uuid.startsWith("direct-", ignoreCase = true) ||
                uuid.startsWith("lan-", ignoreCase = true) ||
                uuid.startsWith("local-", ignoreCase = true)
            ) {
                return true
            }
            return hostname.isNotEmpty() && hostname in directHostnames
        }

        val wsState = workspaceStore.state.value
        val wsOrphanUuids = linkedSetOf<String>()
        for (proj in wsState.projects) {
            if (proj.runtime == ProjectRuntimeTarget.CLOUD) continue
            val u = proj.originInstanceUuid?.trim().orEmpty()
            val h = proj.hostName.trim()
            if (u.isNotEmpty() && u !in authoritativeUuids && !isProtectedDirectOrDefault(u, h)) {
                wsOrphanUuids.add(u)
            }
        }
        for (auto in wsState.automations) {
            val u = auto.originInstanceUuid?.trim().orEmpty()
            if (u.isNotEmpty() && u !in authoritativeUuids && !isProtectedDirectOrDefault(u, "")) {
                wsOrphanUuids.add(u)
            }
        }

        val allOrphanUuids = pruned.purgedInstanceUuids + wsOrphanUuids
        if (allOrphanUuids.isEmpty() &&
            pruned.purgedHostKeys.isEmpty() &&
            pruned.purgedCascadeIds.isEmpty()
        ) {
            return
        }
        workspaceStore.pruneHostData(
            instanceUuids = allOrphanUuids,
            remainingHostnames = authoritativeHostnames + directHostnames,
        )
        val hostKeysToUnbind = linkedSetOf<String>()
        hostKeysToUnbind.addAll(pruned.purgedHostKeys)
        for (uuid in allOrphanUuids) {
            hostKeysToUnbind.add("host:$uuid")
            hostKeysToUnbind.add(uuid)
        }
        var unbindCarriedCascades = false
        for (key in hostKeysToUnbind) {
            chatStore.unbindHostAndPurgeCache(
                hostScopeKey = key,
                cascadeIds = if (!unbindCarriedCascades) pruned.purgedCascadeIds else emptySet(),
            )
            unbindCarriedCascades = true
        }
        if (!unbindCarriedCascades && pruned.purgedCascadeIds.isNotEmpty()) {
            chatStore.unbindHostAndPurgeCache(
                hostScopeKey = "",
                cascadeIds = pruned.purgedCascadeIds,
            )
        }
        val keysToEvict = allOrphanUuids + hostKeysToUnbind
        if (keysToEvict.isNotEmpty()) {
            evictSlashCatalogs(keysToEvict.toSet())
            cachedPermissionsByHostId.update { it - keysToEvict }
            consecutiveLightTimeoutsByHostKey.update { it - keysToEvict }
        }
        reconcileSelectedProjectForScope(connectionStore.state.value.selectedHostScope)
    }

    /**
     * Immediately resets exponential backoff, probes end-to-end reachability, refreshes workspaces &
     * summaries, and restarts push streams (Android/KMP parity with iOS `reconnectNow`).
     */
    @Throws(Throwable::class)
    public suspend fun reconnectNow(): Boolean = reconnectNowInternal(userInitiated = true)

    /**
     * What Retry in a sheet does while the computer is offline: [reconnectNow] for somebody who may go before it has ended.
     * The sheet can be closed, or load anew as soon as the computer is back, and the reconnect still runs to its end.
     */
    @Throws(Throwable::class)
    public suspend fun retryConnection(): Boolean = reconnectInBackground(alsoWithoutNetwork = true).await()

    internal suspend fun reconnectNowInternal(userInitiated: Boolean): Boolean = withContext(workDispatcher) {
        if (isVerificationMode) return@withContext true
        val conn = connectionStore.state.value
        if (!conn.hasPairedBackend) return@withContext false
        // Who taps Retry may know better than what the system said last.
        if (!userInitiated && !conn.isDeviceNetworkReachable) return@withContext false
        if (!userInitiated &&
            conn.requiresCloudSignIn &&
            (conn.activeHost == null || conn.activeHost.channel == RemoteConnectionChannel.CLOUD_RELAY)
        ) {
            return@withContext false
        }

        connectionStore.resetReconnectAttempt()
        consecutiveSyncFailures = 0

        if (connectionStore.activeClient() == null) {
            return@withContext try {
                val restored = restoreSavedSessionInternal(
                    startSummaryStream = true,
                    isBackgroundRecovery = !userInitiated,
                )
                restored?.isSelectedHostOnline == true ||
                    (restored?.isCloudReachable == true &&
                        connectionStore.state.value.selectedHostScope !is AgentsHostFilterScope.LocalHost)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                startForegroundConnectivityLoopIfNeeded()
                false
            }
        }

        val isOnlineRelayHandoff = !userInitiated &&
            conn.activeHost?.channel == RemoteConnectionChannel.CLOUD_RELAY &&
            conn.isConnected &&
            conn.activeHost.isOnline
        if (userInitiated || !isOnlineRelayHandoff) {
            connectionStore.activeClient()?.resetTransportConnectionPool(
                reason = if (userInitiated) "reconnectNow" else "network_handoff",
                force = userInitiated,
            )
        }
        val allowCrossHost = conn.selectedHostScope !is AgentsHostFilterScope.LocalHost
        var probe = try {
            probeHostReachabilityInternal(
                allowCrossHostFallback = allowCrossHost,
                verifyEndToEnd = !isOnlineRelayHandoff,
                deferOfflineTransition = isOnlineRelayHandoff,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            startForegroundConnectivityLoopIfNeeded()
            return@withContext false
        }
        if (!probe.isSelectedHostOnline && isOnlineRelayHandoff) {
            if (softOfflineConfirmDelayMs > 0L) {
                delay(softOfflineConfirmDelayMs)
            }
            val confirmConn = connectionStore.state.value
            if (confirmConn.isNetworkingSuspended || !confirmConn.isDeviceNetworkReachable) {
                return@withContext false
            }
            probe = try {
                probeHostReachabilityInternal(
                    allowCrossHostFallback = allowCrossHost,
                    verifyEndToEnd = false,
                    deferOfflineTransition = false,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                startForegroundConnectivityLoopIfNeeded()
                return@withContext false
            }
            if (probe.isSelectedHostOnline) {
                connectionStore.recordDiagnosticEvent(
                    code = "soft-offline-absorbed",
                    detail = "Transient network-handoff DISCONNECTED blip absorbed on recheck",
                )
            }
        }

        if (!probe.isSelectedHostOnline) {
            conversationSyncStore.stopSummarySubscriptionStream()
            if (probe.isCloudReachable) {
                try {
                    refreshWorkspacesAndSummaries(
                        hostScope = AgentsHostFilterScope.AntigravityCloud,
                        skipRelayListRefresh = true,
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    // Best-effort Cloud summary refresh when local Macs are offline.
                }
                try {
                    replayPendingOutbox()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    // Best-effort Cloud outbox replay.
                }
                try {
                    flushPendingMarkReadRecords()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    // Best-effort pending mark-read flush.
                }
                resyncActiveConversationAfterRecovery(forceLiveStreamRestart = true)
                startForegroundConnectivityLoopIfNeeded()
                return@withContext connectionStore.state.value.selectedHostScope !is AgentsHostFilterScope.LocalHost
            }
            startForegroundConnectivityLoopIfNeeded()
            return@withContext false
        }

        val client = connectionStore.activeClient()
        val host = connectionStore.state.value.activeHost
        if (client != null && host != null) {
            startManagedSummaryStream(client, host)
        }
        try {
            refreshWorkspacesAndSummaries(skipRelayListRefresh = true)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            // Best-effort post-reconnect sync; reachability already verified.
        }
        try {
            replayPendingOutbox()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            // Best-effort outbox replay.
        }
        try {
            flushPendingMarkReadRecords()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            // Best-effort pending mark-read flush.
        }
        resyncActiveConversationAfterRecovery(forceLiveStreamRestart = true)
        startForegroundConnectivityLoopIfNeeded()
        connectionStore.state.value.isConnected
    }

    /**
     * The pull on Home and in the sidebar. Returns when the list is new, when it failed (a toast says so), or at once
     * while the computer is offline: the ring goes back, and the phone goes on looking for the computer.
     * Swift twin: `refreshFromHomePull`, `refreshFromDrawerPull`.
     */
    @Throws(CancellationException::class)
    public suspend fun refreshFromPull(list: PulledList) {
        refreshFromPull(list, isAgain = false)
    }

    private suspend fun refreshFromPull(list: PulledList, isAgain: Boolean) {
        if (isPulledWithoutComputer()) return
        val scopeAtStart = connectionStore.state.value.selectedHostScope
        val isOnline = when (list) {
            PulledList.HOME -> true
            PulledList.SIDEBAR -> connectionStore.state.value.let { it.isConnected || it.isCloudOnline }
        }
        if (!isOnline || isShownOffline(scopeAtStart)) {
            reconnectInBackground()
            return
        }
        val isNew = try {
            if (list == PulledList.HOME) refreshAvailableRelayHosts(verifyEndToEnd = true)
            refreshWorkspacesAndSummaries(skipRelayListRefresh = list == PulledList.HOME, userInitiated = true)
                .hasReached(scopeAtStart, connectionStore.state.value.activeHost)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            false
        }
        // An offline computer says so in its own capsule.
        if (isNew || connectionStore.state.value.selectedHostScope != scopeAtStart || isShownOffline(scopeAtStart)) return
        postFailedRefresh(isAgain) { refreshFromPull(list, isAgain = true) }
    }

    /**
     * Pulling Automations. A list on the page stays, and a toast says that it isn't new. An empty page, or one that needs a
     * new sign-in, says itself what is wrong. Swift twin: `refreshAutomationsFromPull`.
     */
    @Throws(Throwable::class)
    public suspend fun refreshAutomationsFromPull() {
        refreshAutomationsFromPull(isAgain = false)
    }

    private suspend fun refreshAutomationsFromPull(isAgain: Boolean) {
        if (isPulledWithoutComputer()) return
        val connection = connectionStore.state.value
        if (!connection.hasPairedBackend && !connection.isConnected) return
        val scopeAtStart = connection.selectedHostScope
        if (isShownOffline(scopeAtStart)) {
            val reconnect = reconnectInBackground()
            if (automationsAfterReconnect?.isActive != true) {
                automationsAfterReconnect = launchAfterPull { if (reconnect.await()) refreshAutomations(silent = true) }
            }
            return
        }
        var isToldByToast = false
        readAutomations(silent = false, onFailureBesideList = { isToldByToast = true })
        val isAboutThisList = connectionStore.state.value.selectedHostScope == scopeAtStart && !isShownOffline(scopeAtStart)
        if (isToldByToast && isAboutThisList) postFailedRefresh(isAgain) { refreshAutomationsFromPull(isAgain = true) }
    }

    /** Pulling Artifacts. The sheet says itself, in its last row, that it failed. Swift twin: `refreshArtifactsFromPull`. */
    @Throws(Throwable::class)
    public suspend fun refreshArtifactsFromPull(cascadeId: String) {
        val connection = connectionStore.state.value
        val state = conversationSyncStore.state.value.summaries.firstOrNull { it.cascadeId == cascadeId }
            ?.let { connection.displaySyncState(it, hostSyncHealthFlow.value, isVerificationMode) }
            ?: connection.displaySyncState(connection.selectedHostScope, hostSyncHealthFlow.value, isVerificationMode)
        if (state == HostBusinessSyncState.UNAVAILABLE) {
            reconnectInBackground()
            return
        }
        refreshConversationOverview(cascadeId)
    }

    /**
     * Pulling the computers in Settings. Their list comes from the relay, also while a computer is offline. A toast says that
     * it didn't come. Without a network, or when a new sign-in is needed, the page says so already.
     */
    @Throws(CancellationException::class)
    public suspend fun refreshHostsFromPull() {
        refreshHostsFromPull(isAgain = false)
    }

    private suspend fun refreshHostsFromPull(isAgain: Boolean) {
        val connection = connectionStore.state.value
        if (isVerificationMode || !connection.hasPairedBackend || !connection.isDeviceNetworkReachable) return
        // The list is on its way already.
        if (connection.isRefreshingRelayHosts) return
        if (refreshAvailableRelayHosts(verifyEndToEnd = true) == null) {
            val isSaidOnPage = connectionStore.state.value.let { !it.isDeviceNetworkReachable || it.requiresCloudSignIn }
            if (!isSaidOnPage) postFailedRefresh(isAgain) { refreshHostsFromPull(isAgain = true) }
            return
        }
        try {
            refreshWorkspacesAndSummaries(skipRelayListRefresh = true, userInitiated = true)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            // The computers are new. Home and the sidebar say it themselves when their own lists aren't.
        }
    }

    /**
     * Pulling the open conversation. While its computer is offline the header says so: the ring goes back at once, and the new
     * messages come when the computer is back. Swift twin: `performPullToRefresh`.
     */
    @Throws(Throwable::class)
    public suspend fun refreshConversationFromPull(cascadeId: String) {
        if (isPulledWithoutComputer()) return
        if (chatStore.state.value.lastFailedSendByCascadeId[cascadeId] == null) chatStore.clearStepLoadError()
        if (isPulledConversationOnline(cascadeId)) {
            readPulledConversation(cascadeId)
            return
        }
        if (conversationAfterReconnect?.isActive == true) return
        conversationAfterReconnect = launchAfterPull {
            val isOverRelay = connectionStore.state.value.activeHost?.channel == RemoteConnectionChannel.CLOUD_RELAY
            // The relay's list is quick and enough when the computer has just come back.
            if (isOverRelay) refreshAvailableRelayHosts(verifyEndToEnd = false)
            if (!isPulledConversationOnline(cascadeId)) reconnectInBackground().await()
            // Another conversation can be open by now, and its pull has joined this one.
            val open = chatStore.state.value.activeCascadeId
            if (isPulledConversationOnline(open)) readPulledConversation(open)
        }
    }

    private fun isPulledConversationOnline(cascadeId: String): Boolean {
        val connection = connectionStore.state.value
        if (!connection.hasPairedBackend) return true
        val summary = routingSummary(cascadeId)
        return if (isSummaryCloudRuntime(cascadeId, summary)) {
            connection.isHostScopeOnline(AgentsHostFilterScope.AntigravityCloud)
        } else {
            isHostOnlineForSummary(summary)
        }
    }

    private suspend fun readPulledConversation(cascadeId: String) {
        val summary = routingSummary(cascadeId)
        refreshLatestSteps(
            cascadeId = cascadeId,
            knownStepCount = summary?.stepCount ?: 0,
            isCloud = isSummaryCloudRuntime(cascadeId, summary),
            instanceUuidOverride = summary?.originInstanceUuid,
        )
    }

    private fun isShownOffline(hostScope: AgentsHostFilterScope): Boolean = connectionStore.state.value
        .displaySyncState(hostScope, hostSyncHealthFlow.value, isVerificationMode) == HostBusinessSyncState.UNAVAILABLE

    private fun postFailedRefresh(isAgain: Boolean, again: suspend () -> Unit) {
        postActionFeedback(ActionFeedback.failedRefresh(id = nextActionFeedbackId("refresh")).copy(isAgain = isAgain)) {
            scope.launch { again() }
        }
    }

    private fun launchAfterPull(block: suspend () -> Unit): Job = scope.launch {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            // The page says it: `stepLoadErrorText`, `automationsLoadError`.
        }
    }

    /**
     * The ring is gone at once, so the next pull can come at once: it joins the reconnect that is still running.
     * Without a network a pull asks nobody. Only who taps Retry may know better than the system ([retryConnection]).
     */
    private fun reconnectInBackground(alsoWithoutNetwork: Boolean = false): Deferred<Boolean> =
        pulledReconnect?.takeIf { it.isActive } ?: scope.async {
            try {
                (alsoWithoutNetwork || connectionStore.state.value.isDeviceNetworkReachable) && reconnectNow()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // The computer's capsule says what is wrong.
                false
            }
        }.also { pulledReconnect = it }

    @Throws(Throwable::class)
    public suspend fun refreshWorkspacesAndSummaries(
        hostScope: AgentsHostFilterScope? = null,
        skipRelayListRefresh: Boolean = false,
        forceInvalidateTargetCache: Boolean = false,
        awaitLocalProjectIndex: Boolean = false,
        includeJetboxSnapshot: Boolean? = null,
        persistShardsAsync: Boolean = false,
        /** The user asked for this refresh, so it must reach a computer the app is holding back from. */
        userInitiated: Boolean = false,
    ): FederatedWorkspaceSyncResult = withContext(workDispatcher) {
        if (userInitiated) resumePausedHosts(hostScope)
        refreshWorkspacesAndSummariesInternal(
            hostScope = hostScope,
            skipRelayListRefresh = skipRelayListRefresh,
            forceInvalidateTargetCache = forceInvalidateTargetCache,
            awaitLocalProjectIndex = awaitLocalProjectIndex,
            includeJetboxSnapshot = includeJetboxSnapshot,
            persistShardsAsync = persistShardsAsync,
            userInitiated = userInitiated,
        )
    }

    private fun resumePausedHosts(hostScope: AgentsHostFilterScope?) {
        when (val scope = hostScope ?: connectionStore.state.value.selectedHostScope) {
            is AgentsHostFilterScope.LocalHost -> connectionStore.notifyExplicitUserReconnect(hostId = scope.id)
            AgentsHostFilterScope.AllHosts -> connectionStore.notifyExplicitUserReconnect(hostId = null)
            AgentsHostFilterScope.AntigravityCloud -> Unit
        }
    }

    /** Attach one local observer to this refresh and its children, never to unrelated requests. */
    @Throws(Throwable::class)
    public suspend fun traceScopedRefresh(
        hostScope: AgentsHostFilterScope,
        skipRelayListRefresh: Boolean,
        userInitiated: Boolean,
        onStage: (String) -> Unit,
    ): FederatedWorkspaceSyncResult = withContext(workDispatcher + ScopedRefreshTrace(onStage)) {
        if (userInitiated) resumePausedHosts(hostScope)
        refreshWorkspacesAndSummariesInternal(
            hostScope = hostScope,
            skipRelayListRefresh = skipRelayListRefresh,
            userInitiated = userInitiated,
        )
    }

    private suspend fun refreshWorkspacesAndSummariesInternal(
        hostScope: AgentsHostFilterScope? = null,
        skipRelayListRefresh: Boolean = false,
        forceInvalidateTargetCache: Boolean = false,
        awaitLocalProjectIndex: Boolean = false,
        includeJetboxSnapshot: Boolean? = null,
        persistShardsAsync: Boolean = false,
        activeSwitchId: String? = null,
        expectedSwitchGeneration: Long? = null,
        userInitiated: Boolean = false,
    ): FederatedWorkspaceSyncResult {
        val client = connectionStore.activeClient()
            ?: throw AntigravityRpcError.HttpError(503, "No active backend connection")
        val connState = connectionStore.state.value
        val activeHost = connState.activeHost
            ?: throw AntigravityRpcError.HttpError(503, "No active paired host")
        val effectiveScope = hostScope ?: connState.selectedHostScope
        val effectiveHost = when (effectiveScope) {
            is AgentsHostFilterScope.LocalHost -> {
                connState.knownHosts.firstOrNull {
                    it.instanceId == effectiveScope.id || it.hostname == effectiveScope.name
                } ?: activeHost.copy(
                    instanceId = effectiveScope.id,
                    hostname = effectiveScope.name.ifBlank { activeHost.hostname },
                )
            }
            else -> activeHost
        }
        val capturedSwitchGen = expectedSwitchGeneration ?: hostSwitchGeneration
        val syncStartedAtMs = currentTimeMillis()
        val topologyEpochAtStart = relayTopologyEpoch.value
        if (forceInvalidateTargetCache) {
            val scopedTargetUuid = (effectiveScope as? AgentsHostFilterScope.LocalHost)?.id?.takeIf { it.isNotBlank() }
            if (scopedTargetUuid != null) {
                client.invalidateReadMicroCache(targetUuid = scopedTargetUuid)
            } else if (effectiveScope !is AgentsHostFilterScope.AntigravityCloud) {
                client.invalidateReadMicroCache()
            }
        }
        if (!skipRelayListRefresh && effectiveScope is AgentsHostFilterScope.AntigravityCloud) {
            connectionStore.clearDirectCloudNegativeCacheAndResetClient()
        }
        val effectiveTargetUuid = (effectiveScope as? AgentsHostFilterScope.LocalHost)?.id?.takeIf { it.isNotBlank() }
        val resolvedIncludeJetbox = includeJetboxSnapshot
            ?: (userInitiated || !(effectiveHost.channel == RemoteConnectionChannel.CLOUD_RELAY &&
                effectiveTargetUuid != null &&
                conversationSyncStore.hasHealthySummaryStreamForTarget(effectiveTargetUuid)))
        val forceProjectIndexRefresh = userInitiated || forceInvalidateTargetCache
        val fetchStartMono = deviceSwitchTelemetry.nowMs()
        val result = try {
            if (effectiveHost.channel == RemoteConnectionChannel.CLOUD_RELAY &&
                effectiveScope is AgentsHostFilterScope.AllHosts
            ) {
                refreshMultiHostActiveFirst(
                    client = client,
                    connState = connState,
                    activeHost = effectiveHost,
                    effectiveScope = effectiveScope,
                    skipRelayListRefresh = skipRelayListRefresh,
                    includeJetboxSnapshot = includeJetboxSnapshot,
                    forceLocalProjectIndexRefresh = forceProjectIndexRefresh,
                    userInitiated = userInitiated,
                )
            } else {
                conversationSyncStore.refreshWorkspacesAndSummaries(
                    client = client,
                    host = effectiveHost,
                    hostScope = effectiveScope,
                    skipRelayListRefresh = skipRelayListRefresh,
                    includeJetboxSnapshot = resolvedIncludeJetbox,
                    awaitLocalProjectIndex = awaitLocalProjectIndex,
                    persistShardsAsync = persistShardsAsync,
                    forceLocalProjectIndexRefresh = forceProjectIndexRefresh,
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            if (ProtocolCompatibilityEngine.isInstanceNotRegisteredError(e)) {
                val shouldConfirmViaStreamGuard = effectiveHost.channel == RemoteConnectionChannel.CLOUD_RELAY &&
                    effectiveHost.instanceId.isNotBlank() &&
                    (client.isRelayInstanceKnownLive(effectiveHost.instanceId) || effectiveHost.isOnline)
                if (shouldConfirmViaStreamGuard) {
                    handleSummaryStreamError(e)
                } else {
                    if (effectiveHost.instanceId.isNotBlank()) {
                        client.markRelayInstancesDisconnected(setOf(effectiveHost.instanceId))
                    }
                    connectionStore.markInstanceOffline(
                        instanceUuid = effectiveHost.instanceId,
                        errorMessage = ProtocolCompatibilityEngine.formatUserFacingRpcError(e),
                        failureStartedAtMs = syncStartedAtMs,
                    )
                    wakeOfflineRecoveryLoopIfNeeded()
                }
            } else if (ConnectionDomainStore.isBackendOfflineError(e)) {
                consecutiveSyncFailures += 1
                val baseThreshold = ConnectionPowerPolicy.offlineFailureThreshold(effectiveHost.channel, e)
                val hasActiveRelayPushStream = effectiveHost.channel == RemoteConnectionChannel.CLOUD_RELAY &&
                    conversationSyncStore.state.value.isStreamHealthy &&
                    e is AntigravityRpcError.HttpError &&
                    e.statusCode == 504
                val threshold = if (hasActiveRelayPushStream) maxOf(baseThreshold, 3) else baseThreshold
                if (consecutiveSyncFailures >= threshold) {
                    if (effectiveScope is AgentsHostFilterScope.LocalHost && effectiveHost.instanceId.isNotBlank()) {
                        // Single-target LocalHost failure MUST mark ONLY that target offline —
                        // NEVER contaminate peer Desktop hosts or wipe Direct Cloud.
                        connectionStore.markInstanceOffline(
                            instanceUuid = effectiveHost.instanceId,
                            errorMessage = ProtocolCompatibilityEngine.formatUserFacingRpcError(e),
                            failureStartedAtMs = syncStartedAtMs,
                        )
                    } else {
                        connectionStore.markAllChannelHostsOffline(
                            error = e,
                            preserveCloudOnline = effectiveHost.channel == RemoteConnectionChannel.CLOUD_RELAY &&
                                effectiveScope is AgentsHostFilterScope.LocalHost,
                            failureStartedAtMs = syncStartedAtMs,
                        )
                    }
                    wakeOfflineRecoveryLoopIfNeeded()
                }
            }
            throw e
        }

        if (effectiveHost.channel == RemoteConnectionChannel.CLOUD_RELAY) {
            connectionStore.recordDirectCloudNegativeCacheIfObserved(client)
            if (result.availableRelayInstances.isNotEmpty() || result.cloudSucceeded) {
                val shouldSyncRelayList = !skipRelayListRefresh || relayTopologyEpoch.value == topologyEpochAtStart
                if (!skipRelayListRefresh && result.availableRelayInstances.isNotEmpty()) {
                    lastRelayTopologyProbeAtMs = currentTimeMillis()
                    relayTopologyEpoch.update { it + 1L }
                }
                if (shouldSyncRelayList) {
                    connectionStore.syncRelayInstances(
                        instances = result.availableRelayInstances,
                        latencyMs = result.latencyMs,
                        succeededInstanceUuids = result.succeededInstanceUuids,
                        allowCrossHostPromotion = effectiveScope !is AgentsHostFilterScope.LocalHost,
                        cloudSucceeded = result.cloudSucceeded,
                    )
                    if (!skipRelayListRefresh && result.availableRelayInstances.isNotEmpty()) {
                        pruneOrphanedCloudRelayHostsIfAuthoritative(result.availableRelayInstances)
                    }
                } else if (result.cloudSucceeded) {
                    connectionStore.syncRelayInstances(
                        instances = emptyList(),
                        latencyMs = result.latencyMs,
                        succeededInstanceUuids = result.succeededInstanceUuids,
                        allowCrossHostPromotion = effectiveScope !is AgentsHostFilterScope.LocalHost,
                        cloudSucceeded = true,
                    )
                }
            }
            if (effectiveScope is AgentsHostFilterScope.LocalHost && result.succeededInstanceUuids.isEmpty()) {
                val hasRelayListEvidence = result.availableRelayInstances.isNotEmpty()
                val relayStillReachable = !hasRelayListEvidence || result.availableRelayInstances.any {
                    (it.uuid == effectiveHost.instanceId ||
                        (effectiveHost.hostname.isNotBlank() && it.matchesRotatedFamily(effectiveHost.hostname))) &&
                        it.status.isReachable
                }
                if (hasRelayListEvidence && !relayStillReachable) {
                    connectionStore.markInstanceOffline(
                        instanceUuid = effectiveHost.instanceId,
                        errorMessage = "${effectiveHost.hostname} is currently offline.",
                        failureStartedAtMs = syncStartedAtMs,
                    )
                    wakeOfflineRecoveryLoopIfNeeded()
                } else if (hasRelayListEvidence) {
                    consecutiveSyncFailures += 1
                    val baseThreshold = ConnectionPowerPolicy.offlineFailureThreshold(
                        effectiveHost.channel,
                        AntigravityRpcError.HttpError(504, "Sync timed out"),
                    )
                    val hasActiveRelayPushStream = effectiveHost.channel == RemoteConnectionChannel.CLOUD_RELAY &&
                        conversationSyncStore.state.value.isStreamHealthy
                    val threshold = if (hasActiveRelayPushStream) maxOf(baseThreshold, 3) else baseThreshold
                    if (consecutiveSyncFailures >= threshold) {
                        connectionStore.markInstanceOffline(
                            instanceUuid = effectiveHost.instanceId,
                            errorMessage = "${effectiveHost.hostname} is currently offline.",
                            failureStartedAtMs = syncStartedAtMs,
                        )
                        wakeOfflineRecoveryLoopIfNeeded()
                    }
                }
            } else if (result.succeededInstanceUuids.isEmpty() &&
                !result.cloudSucceeded &&
                result.availableRelayInstances.isNotEmpty() &&
                result.availableRelayInstances.all { !it.status.isReachable }
            ) {
                connectionStore.markAllChannelHostsOffline(
                    errorMessage = "No reachable Antigravity Desktop instances online",
                    failureStartedAtMs = syncStartedAtMs,
                )
                wakeOfflineRecoveryLoopIfNeeded()
            } else {
                consecutiveSyncFailures = 0
                val now = currentTimeMillis()
                lastBackendActivityAtMs = now
                if (!conversationSyncStore.state.value.hasIncompleteSummarySync) {
                    if (effectiveScope is AgentsHostFilterScope.AntigravityCloud) {
                        lastCloudActiveSyncAtMs = now
                    } else {
                        lastFullSyncAtMs = now
                    }
                }
            }
        } else {
            consecutiveSyncFailures = 0
            val now = currentTimeMillis()
            lastBackendActivityAtMs = now
            lastFullSyncAtMs = now
            connectionStore.markBackendConnected(latencyMs = result.latencyMs)
        }

        if (activeSwitchId != null) {
            deviceSwitchTelemetry.recordSpan(
                switchId = activeSwitchId,
                name = "scoped_summary_workspace_sync",
                startedAtMonotonicMs = fetchStartMono,
                parallelGroup = "remote_sync",
                reuseMode = if (skipRelayListRefresh) DeviceSwitchReuseMode.REUSED else DeviceSwitchReuseMode.NEW,
                blocking = false,
                outcome = if (result.succeededInstanceUuids.isNotEmpty() || result.cloudSucceeded) "ok" else "partial",
            )
        }

        val isSwitchGenerationStillCurrent = (hostSwitchGeneration == capturedSwitchGen)
        if (!isSwitchGenerationStillCurrent) {
            if (activeSwitchId != null) {
                deviceSwitchTelemetry.incrementCounters(activeSwitchId, staleDrops = 1)
            }
            return result
        }

        reconcileSelectedProjectForScope(effectiveScope)
        val currentSummariesAfterRefresh = conversationSyncStore.state.value.summaries
        val syncNowMs = currentTimeMillis()
        for (verifiedUuid in result.succeededInstanceUuids) {
            if (verifiedUuid.isNotBlank() && !isListMissing(verifiedUuid)) recordVerifiedList(verifiedUuid)
        }
        if (result.cloudSucceeded) {
            hostSyncHealthTracker.recordSummaryVerified(hostId = "cloud", fromCache = false, nowMs = syncNowMs)
            approvalSyncCoordinator.onSummaryBatchReceived(
                hostId = "cloud",
                summaries = currentSummariesAfterRefresh.filter { it.isCloud },
                generation = hostSyncHealthTracker.currentGeneration("cloud"),
                source = ApprovalDiscoverySource.SUMMARY_RPC,
                nowMs = syncNowMs,
            )
        } else if (effectiveHost.channel != RemoteConnectionChannel.CLOUD_RELAY && effectiveHost.instanceId.isNotBlank()) {
            hostSyncHealthTracker.recordSummaryVerified(hostId = effectiveHost.instanceId, fromCache = false, nowMs = syncNowMs)
            approvalSyncCoordinator.onSummaryBatchReceived(
                hostId = effectiveHost.instanceId,
                summaries = currentSummariesAfterRefresh,
                generation = hostSyncHealthTracker.currentGeneration(effectiveHost.instanceId),
                source = ApprovalDiscoverySource.SUMMARY_RPC,
                nowMs = syncNowMs,
            )
        }
        val targetHostForCatchUp = when (effectiveScope) {
            AgentsHostFilterScope.AntigravityCloud -> null
            is AgentsHostFilterScope.LocalHost -> effectiveScope.id.takeIf { it.isNotBlank() }
            AgentsHostFilterScope.AllHosts -> effectiveHost.instanceId.takeIf { it.isNotBlank() && it != "unpaired" }
        }
        val allowAutoBackgroundCatchUp = enableForegroundHeartbeatLoop || conversationSyncStore.hasActiveSummaryStream()
        if (allowAutoBackgroundCatchUp && targetHostForCatchUp != null &&
            currentSummariesAfterRefresh.any {
                !it.isArchived &&
                    !it.isCloud &&
                    (it.originInstanceUuid.isNullOrBlank() || it.originInstanceUuid == targetHostForCatchUp) &&
                    (it.status == CortexStepStatus.IN_PROGRESS || it.status == CortexStepStatus.PENDING || it.status == CortexStepStatus.WAITING || it.status == CortexStepStatus.BLOCKED)
            }
        ) {
            scheduleBoundedRunningApprovalCatchUp(
                reason = CatchUpReason.RUNNING_STEP_DELTA,
                targetHostId = targetHostForCatchUp,
            )
        }
        settingsStore.syncConversationPermissionPresetsFromSummaries(currentSummariesAfterRefresh)
        conversationSyncStore.resetSettledEmptyTitles()
        scheduleConversationPreload()
        if (!awaitLocalProjectIndex && !isVerificationMode) {
            val targetLocalUuids: List<String?> = if (effectiveHost.channel == RemoteConnectionChannel.CLOUD_RELAY) {
                when (effectiveScope) {
                    is AgentsHostFilterScope.LocalHost -> {
                        if (effectiveHost.instanceId in result.succeededInstanceUuids) listOf(effectiveHost.instanceId) else emptyList()
                    }
                    AgentsHostFilterScope.AllHosts -> result.succeededInstanceUuids.take(2)
                    AgentsHostFilterScope.AntigravityCloud -> emptyList()
                }
            } else {
                listOf(null)
            }
            if (targetLocalUuids.isNotEmpty()) {
                scheduleBackgroundLocalProjectIndexHydration(
                    client = client,
                    host = effectiveHost,
                    targetInstanceUuids = targetLocalUuids,
                    expectedSwitchGeneration = capturedSwitchGen,
                    switchId = activeSwitchId,
                    forceRefresh = forceProjectIndexRefresh,
                )
            }
        }
        val connAfterSync = connectionStore.state.value
        val canQueryLocalMetadataAfterSync =
            connAfterSync.activeHost?.channel != RemoteConnectionChannel.CLOUD_RELAY ||
                connAfterSync.isConnected ||
                connAfterSync.hasAnyOnlineLocalHost
        if (!isVerificationMode && connAfterSync.userDisplayName == null && canQueryLocalMetadataAfterSync) {
            scope.launch {
                try {
                    if (hostSwitchGeneration != capturedSwitchGen) return@launch
                    refreshUserProfile()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    // Best-effort profile refresh; greeting falls back cleanly without failing sync.
                }
            }
        }
        if (!isVerificationMode && !settingsStore.state.value.localPermissionSyncedFromHost && canQueryLocalMetadataAfterSync) {
            scope.launch {
                try {
                    if (hostSwitchGeneration != capturedSwitchGen) return@launch
                    refreshPermissionSettings(instanceUuidOverride = effectiveTargetUuid)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    // Best-effort permissions sync; Settings refreshes again on open.
                }
            }
        }
        return result
    }

    private fun scheduleBackgroundLocalProjectIndexHydration(
        client: AntigravityKmpRpcClient,
        host: RemoteHostInstance,
        targetInstanceUuids: List<String?>,
        expectedSwitchGeneration: Long,
        switchId: String?,
        forceRefresh: Boolean = false,
    ) {
        val accountKey = connectionStore.state.value.activeAuthUser.ifBlank { "default" }
        for (targetUuid in targetInstanceUuids) {
            val hostKey = if (targetUuid.isNullOrBlank()) "host:${host.instanceId}" else "host:$targetUuid"
            val existingJob = backgroundProjectIndexJobsByHostKey.value[hostKey]
            if (existingJob?.isActive == true) {
                if (!forceRefresh) continue
                existingJob.cancel()
            }
            val job = scope.launch {
                val spanStart = deviceSwitchTelemetry.nowMs()
                conversationSyncStore.setHydratingMetadataForHost(hostKey, true)
                var outcome = "ok"
                try {
                    val descriptor = ScheduledTaskDescriptor(
                        intent = SchedulerTaskIntent.LIST_OR_PROJECT_METADATA,
                        rpcMethod = "EnsureLocalProjectIndex",
                        accountKey = accountKey,
                        hostKey = hostKey,
                        consumer = "background-project-index",
                    )
                    val refreshed = taskScheduler.execute(descriptor) {
                        client.refreshLocalProjectIndexInBackground(
                            instanceUuidOverride = targetUuid,
                            forceRefresh = forceRefresh,
                        )
                    }
                    if (refreshed && hostSwitchGeneration == expectedSwitchGeneration) {
                        val effectiveUuid = targetUuid ?: host.instanceId
                        val currentState = conversationSyncStore.state.value
                        val currentWorkspaces = currentState.workspaces.filter { ws ->
                            !ws.isCloud && (targetUuid == null || ws.originInstanceUuid == targetUuid || ws.originInstanceUuid == null)
                        }
                        val currentSummaries = currentState.summaries.filter { s ->
                            !s.isCloud && (targetUuid == null || s.originInstanceUuid == targetUuid || s.originInstanceUuid == null)
                        }
                        val knownHostName = connectionStore.state.value.knownHosts
                            .firstOrNull { it.instanceId == effectiveUuid }
                            ?.hostname
                            ?.takeIf { it.isNotBlank() }
                            ?: host.hostname
                        val scopedHostNames = if (effectiveUuid.isNotBlank()) {
                            mapOf(effectiveUuid to knownHostName)
                        } else {
                            emptyMap()
                        }
                        val enrichedWorkspaces = client.enrichWorkspacesFromCachedLocalProjects(
                            workspaces = currentWorkspaces,
                            defaultInstanceUuid = effectiveUuid,
                            hostNamesByInstanceUuid = scopedHostNames,
                        )
                        val enrichedSummaries = if (currentSummaries.isNotEmpty()) {
                            client.enrichLocalSummariesFromCache(
                                summaries = currentSummaries,
                                defaultInstanceUuid = effectiveUuid,
                            )
                        } else {
                            emptyList()
                        }
                        if (hostSwitchGeneration == expectedSwitchGeneration &&
                            (enrichedWorkspaces.isNotEmpty() || enrichedSummaries.isNotEmpty())
                        ) {
                            conversationSyncStore.applyBackgroundEnrichedWorkspaces(
                                hostKey = hostKey,
                                host = host,
                                enrichedWorkspaces = enrichedWorkspaces,
                                enrichedSummaries = enrichedSummaries,
                            )
                            reconcileSelectedProjectForScope(connectionStore.state.value.selectedHostScope)
                        }
                    }
                    if (switchId != null && hostSwitchGeneration == expectedSwitchGeneration) {
                        deviceSwitchTelemetry.recordAuxiliaryCompleted(switchId)
                    }
                } catch (e: CancellationException) {
                    outcome = "cancelled"
                    throw e
                } catch (_: SchedulerRejectedException) {
                    outcome = "shed"
                } catch (_: Throwable) {
                    outcome = "error"
                } finally {
                    conversationSyncStore.setHydratingMetadataForHost(hostKey, false)
                    backgroundProjectIndexJobsByHostKey.update { map ->
                        if (map[hostKey] === coroutineContext[Job]) map - hostKey else map
                    }
                    if (switchId != null) {
                        deviceSwitchTelemetry.recordSpan(
                            switchId = switchId,
                            name = "background_local_project_index",
                            startedAtMonotonicMs = spanStart,
                            parallelGroup = "background_metadata",
                            reuseMode = DeviceSwitchReuseMode.NEW,
                            blocking = false,
                            outcome = outcome,
                        )
                    }
                }
            }
            backgroundProjectIndexJobsByHostKey.update { it + (hostKey to job) }
        }
    }

    // syncSteps / forceSyncSteps / refreshLatestSteps intentionally do NOT hop to workDispatcher up front:
    // CascadeChatDomainStore.syncSteps must mark the cascade in-flight synchronously on the caller (UI
    // de-dupe guards read it right after launching), then it offloads fetch/decode to workDispatcher itself.
    @Throws(Throwable::class)
    public suspend fun syncSteps(
        cascadeId: String,
        knownStepCount: Int = 0,
        isCloud: Boolean = false,
        instanceUuidOverride: String? = null,
    ): List<CascadeStep> = syncStepsInternal(
        cascadeId = cascadeId,
        knownStepCount = knownStepCount,
        isCloud = isCloud,
        instanceUuidOverride = instanceUuidOverride,
        forceRefresh = false,
    )

    @Throws(Throwable::class)
    public suspend fun forceSyncSteps(
        cascadeId: String,
        knownStepCount: Int = 0,
        isCloud: Boolean = false,
        instanceUuidOverride: String? = null,
    ): List<CascadeStep> = syncStepsInternal(
        cascadeId = cascadeId,
        knownStepCount = knownStepCount,
        isCloud = isCloud,
        instanceUuidOverride = instanceUuidOverride,
        forceRefresh = true,
        showLatestSyncIndicator = false,
    )

    @Throws(Throwable::class)
    public suspend fun refreshLatestSteps(
        cascadeId: String,
        knownStepCount: Int = 0,
        isCloud: Boolean = false,
        instanceUuidOverride: String? = null,
    ): List<CascadeStep> = syncStepsInternal(
        cascadeId = cascadeId,
        knownStepCount = knownStepCount,
        isCloud = isCloud,
        instanceUuidOverride = instanceUuidOverride,
        forceRefresh = false,
        bypassIdleCache = true,
        preferTailOnly = true,
        showLatestSyncIndicator = true,
    )

    /**
     * Explicitly loads full conversation history (`stepOffset = 0`) for a tail-hydrated
     * conversation when the user requests earlier messages.
     */
    @Throws(Throwable::class)
    public suspend fun loadFullHistory(
        cascadeId: String,
        knownStepCount: Int = 0,
        isCloud: Boolean = false,
        instanceUuidOverride: String? = null,
    ): List<CascadeStep> = syncStepsInternal(
        cascadeId = cascadeId,
        knownStepCount = knownStepCount,
        isCloud = isCloud,
        instanceUuidOverride = instanceUuidOverride,
        forceRefresh = true,
        bypassIdleCache = true,
        preferTailOnly = false,
        allowFullHistory = true,
        showLatestSyncIndicator = false,
    )

    internal fun buildHistoryPagingTransport(
        budgetOverride: OperationDeadlineBudget? = null,
        isSpeculativeOverride: Boolean? = null,
    ): ChatHistoryPagingTransport = object : ChatHistoryPagingTransport {
        override suspend fun currentScope(
            cascadeId: String,
            instanceUuidOverride: String?,
            isCloud: Boolean,
        ): ChatPagingScopeKey {
            val conn = connectionStore.state.value
            val client = connectionStore.activeClient()
            val summary = routingSummary(cascadeId)
            val resolvedCloud = isCloud || isSummaryCloudRuntime(cascadeId, summary)
            val resolvedTargetUuid = resolveLiveRelayTargetUuid(
                rawUuid = instanceUuidOverride ?: summary?.originInstanceUuid,
                hintHostName = summary?.originHostName,
                conn = conn,
            )
            val activeHost = conn.activeHost
            val channelLabel = when {
                resolvedCloud -> "direct-cloud"
                activeHost?.channel == RemoteConnectionChannel.CLOUD_RELAY -> "cloud-relay"
                else -> "direct-lan"
            }
            return ChatPagingScopeKey(
                accountKey = client?.readAccountContextHash()?.takeIf { it.isNotEmpty() } ?: "default",
                channel = channelLabel,
                hostId = resolvedTargetUuid
                    ?: activeHost?.instanceId?.trim()?.takeIf { it.isNotEmpty() }
                    ?: activeHost?.endpointUrl
                    ?: "default-host",
                cascadeId = cascadeId,
                connectionGeneration = hostSwitchGeneration + relayOfflineEpoch.value,
                dataVersion = chatStore.historyEpochVersion(cascadeId),
            )
        }

        override suspend fun currentNetworkTier(): NetworkQualityTier = currentNetworkBudget().tier

        override suspend fun currentEnvironmentState(cascadeId: String, isCloud: Boolean): ChatPagingEnvironmentState {
            val conn = connectionStore.state.value
            val budget = currentNetworkBudget()
            val summary = routingSummary(cascadeId)
            val resolvedCloud = isCloud || isSummaryCloudRuntime(cascadeId, summary)
            val isStreaming = summary?.status == CortexStepStatus.IN_PROGRESS ||
                (liveChatStreamCascadeId == cascadeId && liveChatStreamJob?.isActive == true &&
                    chatStore.state.value.stepsByCascadeId[cascadeId]?.lastOrNull()?.status == CortexStepStatus.IN_PROGRESS)
            val client = connectionStore.activeClient()
            val recSteps = client?.networkQualityTracker?.effectiveStepWindow(
                requestedSteps = budget.historyPageSteps,
                budget = budget,
                isPreload = false,
                cascadeId = cascadeId,
            ) ?: budget.historyPageSteps
            return ChatPagingEnvironmentState(
                networkTier = budget.tier,
                adjacentPagePrefetchDepth = budget.adjacentPagePrefetchDepth,
                recommendedRemotePageSteps = recSteps.coerceAtLeast(5),
                isNetworkReachable = conn.isDeviceNetworkReachable && !conn.isNetworkingSuspended && conn.isConnected,
                isLowPowerMode = powerStateProvider.isLowPowerModeEnabled,
                isThermalThrottled = powerStateProvider.isThermalThrottled,
                isMemoryUnderPressure = powerStateProvider.isMemoryUnderPressure,
                isCircuitBreakerOpen = streamBackpressureController.diagnosticsSnapshotUnsafe().isBackpressureActive,
                enableSpeculativePreload = ConnectionPowerPolicy.enableSpeculativePreload,
                isCascadeStreaming = isStreaming,
                isCloudSession = resolvedCloud,
                isVerificationMode = isVerificationMode,
                isAppInForeground = isAppInForegroundState.value,
                isInitialStepsLoading = false,
                isAwaitingHistoricalPrefix = false,
                isPullRefreshing = false,
            )
        }

        override suspend fun currentRecommendedPageSize(cascadeId: String): Int {
            val budget = currentNetworkBudget()
            val client = connectionStore.activeClient()
            return client?.networkQualityTracker?.effectiveStepWindow(
                requestedSteps = budget.historyPageSteps,
                budget = budget,
                isPreload = false,
                cascadeId = cascadeId,
            ) ?: budget.historyPageSteps
        }

        override suspend fun currentEstimatedBytesPerStep(cascadeId: String): Long =
            connectionStore.activeClient()?.networkQualityTracker?.currentEwmaBytesPerStep(cascadeId)
                ?: AdaptiveNetworkQualityTracker.DEFAULT_BYTES_PER_STEP

        override fun cachedRangeSteps(cascadeId: String): List<CascadeStep> =
            chatStore.cachedRangeSteps(cascadeId)

        override fun visibleSteps(cascadeId: String): List<CascadeStep> =
            chatStore.state.value.stepsByCascadeId[cascadeId].orEmpty()

        override fun recordStepsInRangeCache(cascadeId: String, steps: List<CascadeStep>) {
            chatStore.recordConfirmedStepsInRangeCache(
                cascadeId = cascadeId,
                steps = steps,
                allowOverwriteSameOrLowerRichness = false,
            )
        }

        override fun currentContentRevision(cascadeId: String): Long =
            chatStore.contentRevision(cascadeId)

        override fun currentHistoryGeneration(cascadeId: String): Long =
            chatStore.historyEpochVersion(cascadeId)

        override fun applyApprovedEarlierPageToVisibleTimeline(
            cascadeId: String,
            pageSteps: List<CascadeStep>,
            approvedInterval: StepInterval,
            expectedHistoryGeneration: Long?,
            knownTotalStepCount: Int,
            triggerSource: ChatHistoryTriggerSource,
        ): List<CascadeStep> {
            val readSource = when (triggerSource) {
                ChatHistoryTriggerSource.POST_ENTRY_IDLE -> ChatStepReadSource.EARLIER_PAGE_IDLE_PREFETCH
                ChatHistoryTriggerSource.SCROLL_PROGRESS -> ChatStepReadSource.EARLIER_PAGE_SCROLL_PREFETCH
                ChatHistoryTriggerSource.EXPLICIT_TOP_OR_RETRY -> ChatStepReadSource.EARLIER_PAGE_EXPLICIT
            }
            val commit = chatStore.commitStepUpdate(
                cascadeId = cascadeId,
                incomingSteps = pageSteps,
                writeSemantics = StepWriteSemantics.EARLIER_PAGE,
                approvedInterval = approvedInterval,
                totalLengthHint = null,
                expectedHistoryGeneration = expectedHistoryGeneration,
                readSource = readSource,
                keepLoadingWhileBackfillingOlder = false,
            )
            return commit.visibleSteps
        }

        override fun applyMergedStepsToVisibleTimeline(
            cascadeId: String,
            mergedSteps: List<CascadeStep>,
            knownTotalStepCount: Int,
        ): List<CascadeStep> {
            val commit = chatStore.commitStepUpdate(
                cascadeId = cascadeId,
                incomingSteps = mergedSteps,
                writeSemantics = StepWriteSemantics.EARLIER_PAGE,
                approvedInterval = null,
                totalLengthHint = null,
                expectedHistoryGeneration = chatStore.historyEpochVersion(cascadeId),
                readSource = ChatStepReadSource.EARLIER_PAGE_EXPLICIT,
                keepLoadingWhileBackfillingOlder = false,
            )
            return commit.visibleSteps.ifEmpty { mergedSteps }
        }

        override fun onExplicitLoadingStateChanged(cascadeId: String, isLoading: Boolean) {
            chatStore.setLoadingEarlierHistory(cascadeId, isLoading)
            if (isLoading) {
                activeForegroundSyncCount.update { it + 1 }
            } else {
                activeForegroundSyncCount.update { (it - 1).coerceAtLeast(0) }
            }
        }

        override fun onPrefetchLoadingStateChanged(cascadeId: String, isPrefetching: Boolean) {
            chatStore.setPrefetchingEarlierHistory(cascadeId, isPrefetching)
        }

        override fun onHistoryPaginationTopStateChanged(cascadeId: String, topState: HistoryPaginationTopState) {
            chatStore.setHistoryPaginationTopState(cascadeId, topState)
        }

        override suspend fun fetchBoundedRange(
            scope: ChatPagingScopeKey,
            interval: dev.antigravity.shared.model.StepInterval,
            knownStepCount: Int,
            isCloud: Boolean,
            instanceUuidOverride: String?,
            priority: ReadRequestPriority,
            graceMs: Long,
        ): List<CascadeStep> {
            val summary = routingSummary(scope.cascadeId)
            val resolvedCloud = isCloud || isSummaryCloudRuntime(scope.cascadeId, summary)
            // HARD INVARIANT: Never fabricate total step count from `beforeStepIndex`!
            // Pass strictly authoritative known total (0 when unknown).
            val authoritativeKnownTotal = maxOf(knownStepCount, summary?.stepCount ?: 0)
            val client = connectionStore.activeClient()
                ?: throw AntigravityRpcError.HttpError(503, "Selected Antigravity Desktop host is offline")
            client.operationTrace.recordCacheLookup(CacheLookupTier.MISS)
            val conn = connectionStore.state.value
            val resolvedTargetUuid = resolveLiveRelayTargetUuid(
                rawUuid = instanceUuidOverride ?: summary?.originInstanceUuid,
                hintHostName = summary?.originHostName,
                conn = conn,
            )
            val isExplicit = priority.rank <= ReadRequestPriority.P1_ACTIVE_CHAT.rank
            val isSpeculativeStage = isSpeculativeOverride ?: !isExplicit
            val budget = budgetOverride ?: OperationDeadlineBudget(
                kind = OperationDeadlineKind.HISTORY_PAGE_LOAD,
                clockMs = deadlineClockMs,
            )
            return withContext(workDispatcher) {
                val uxHintJob = if (!isSpeculativeStage) {
                    budget.uxHintAfterMs?.let { hintDelayMs ->
                        launch {
                            delay(hintDelayMs)
                            if (budget.shouldShowUxHint()) {
                                _historyPageUxHintActiveByCascadeId.update { it + scope.cascadeId }
                            }
                        }
                    }
                } else {
                    null
                }
                try {
                    val queueStartMs = deadlineClockMs()
                    if (isExplicit) {
                        preemptNonTargetPreloads(keepCascadeId = scope.cascadeId, targetCascadeId = scope.cascadeId)
                    }
                    val queueMs = (deadlineClockMs() - queueStartMs).coerceAtLeast(0L)
                    if (queueMs > 0L) {
                        budget.recordQueueWait(queueMs)
                    }
                    val isCloudRelay = conn.activeHost?.channel == RemoteConnectionChannel.CLOUD_RELAY
                    val hostKey = activeSchedulerHostKey(resolvedTargetUuid)
                    var effectiveStartIndex = interval.startIndex
                    val effectiveEndExclusive = interval.endIndexExclusive

                    suspend fun executeBoundedPageStage(
                        startIdx: Int,
                        endIdxExclusive: Int,
                        isShrinkRetry: Boolean,
                    ): List<CascadeStep> {
                        val stageTimeoutMs = budget.nextStageTimeoutMs()
                        if (stageTimeoutMs <= 0L) {
                            throw AntigravityRpcError.HttpError(
                                statusCode = 504,
                                body = "History page deadline budget exhausted (${budget.totalBudgetMs}ms)",
                            )
                        }
                        val attemptStartMs = deadlineClockMs()
                        try {
                            val boxed = withTransferTimeoutOrNull(stageTimeoutMs, MAX_PAGE_TRANSFER_MS) {
                                PageSliceBox(
                                    client.fetchBoundedHistoryPage(
                                        cascadeId = scope.cascadeId,
                                        startIndex = startIdx,
                                        endIndexExclusive = endIdxExclusive,
                                        knownStepCount = authoritativeKnownTotal,
                                        isCloud = resolvedCloud,
                                        instanceUuidOverride = resolvedTargetUuid,
                                        perCallTimeoutMs = stageTimeoutMs,
                                        priority = priority,
                                        dataVersion = scope.dataVersion,
                                        graceMs = graceMs,
                                        maxTransferMs = MAX_PAGE_TRANSFER_MS,
                                    ),
                                )
                            }
                            if (boxed == null) {
                                currentCoroutineContext().ensureActive()
                                val elapsedAttemptMs = (deadlineClockMs() - attemptStartMs).coerceAtLeast(0L)
                                budget.recordAttempt(
                                    attemptMs = elapsedAttemptMs,
                                    stageTimeoutMs = stageTimeoutMs,
                                    isShrinkRetry = isShrinkRetry,
                                    succeeded = false,
                                    failureTag = "stage-timeout",
                                )
                                throw AntigravityRpcError.HttpError(
                                    statusCode = 504,
                                    body = "History page timed out after ${stageTimeoutMs}ms",
                                )
                            }
                            val elapsedAttemptMs = (deadlineClockMs() - attemptStartMs).coerceAtLeast(0L)
                            budget.recordAttempt(
                                attemptMs = elapsedAttemptMs,
                                stageTimeoutMs = stageTimeoutMs,
                                isShrinkRetry = isShrinkRetry,
                                succeeded = true,
                            )
                            consecutiveLightTimeoutsByHostKey.update { it - hostKey }
                            return boxed.steps
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Throwable) {
                            val elapsedAttemptMs = (deadlineClockMs() - attemptStartMs).coerceAtLeast(0L)
                            val alreadyRecordedTimeout = e is AntigravityRpcError.HttpError &&
                                e.statusCode == 504 &&
                                e.message?.contains("History page timed out after") == true
                            if (!alreadyRecordedTimeout) {
                                val failureTag = when {
                                    OperationDeadlineBudget.isTunnelUnavailableError(e) -> "tunnel-unavailable"
                                    OperationDeadlineBudget.isCircuitOpenError(e) -> "circuit-open"
                                    OperationDeadlineBudget.isTimeoutLikeError(e) -> "timeout"
                                    else -> "error"
                                }
                                budget.recordAttempt(
                                    attemptMs = elapsedAttemptMs,
                                    stageTimeoutMs = stageTimeoutMs,
                                    isShrinkRetry = isShrinkRetry,
                                    succeeded = false,
                                    failureTag = failureTag,
                                )
                            }
                            throw e
                        }
                    }

                    val slice = try {
                        executeBoundedPageStage(
                            startIdx = effectiveStartIndex,
                            endIdxExclusive = effectiveEndExclusive,
                            isShrinkRetry = false,
                        )
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Throwable) {
                        val isTunnelUnavailable = OperationDeadlineBudget.isTunnelUnavailableError(e)
                        val isCircuitOpen = OperationDeadlineBudget.isCircuitOpenError(e) ||
                            (isCircuitOpenOverrideForTesting?.invoke(hostKey) == true)
                        val isTimeoutLike = OperationDeadlineBudget.isTimeoutLikeError(e)
                        val requestedSpan = effectiveEndExclusive - effectiveStartIndex
                        val compactSpan = if (requestedSpan > 10) {
                            (requestedSpan / 2).coerceAtLeast(5)
                        } else {
                            requestedSpan
                        }
                        if (isTimeoutLike || isTunnelUnavailable || isCircuitOpen) {
                            val isTargetHealthy = !isTunnelUnavailable &&
                                !isCircuitOpen &&
                                (!isCloudRelay ||
                                    resolvedTargetUuid.isNullOrBlank() ||
                                    conn.isLocalHostOnline(resolvedTargetUuid, summary?.originHostName) ||
                                    conn.isConnected)
                            val consecutiveTimeouts = consecutiveLightTimeoutsByHostKey.value[hostKey] ?: 0
                            val decision = budget.consumeShrinkRetry(
                                requestedStepCount = requestedSpan,
                                shrunkStepCount = compactSpan,
                                isTargetHealthy = isTargetHealthy,
                                isTunnelUnavailable = isTunnelUnavailable,
                                isCircuitOpen = isCircuitOpen,
                                isSpeculativePreload = isSpeculativeStage,
                                consecutiveLightTimeouts = consecutiveTimeouts,
                            )
                            if (isTimeoutLike && decision.allowed && decision.nextStageTimeoutMs > 0L) {
                                effectiveStartIndex = (effectiveEndExclusive - compactSpan).coerceAtLeast(0)
                                executeBoundedPageStage(
                                    startIdx = effectiveStartIndex,
                                    endIdxExclusive = effectiveEndExclusive,
                                    isShrinkRetry = true,
                                )
                            } else {
                                throw e
                            }
                        } else {
                            throw e
                        }
                    }
                    lastBackendActivityAtMs = currentTimeMillis()
                    if (slice.isEmpty()) {
                        return@withContext emptyList()
                    }
                    // Defensive check: refuse unbounded offset=0 full dumps rather than silently accepting them.
                    val existingNow = chatStore.state.value.stepsByCascadeId[scope.cascadeId].orEmpty()
                    val anchorAtBoundary = existingNow.firstOrNull { it.stepIndex == effectiveEndExclusive }
                    val expectedOffsetInSlice = effectiveEndExclusive - effectiveStartIndex
                    val matchesRequestedOffset = anchorAtBoundary != null &&
                        expectedOffsetInSlice in slice.indices &&
                        isStepBoundaryAnchorMatch(anchorAtBoundary, slice[expectedOffsetInSlice])
                    val matchesZeroOffset = anchorAtBoundary != null &&
                        effectiveEndExclusive in slice.indices &&
                        isStepBoundaryAnchorMatch(anchorAtBoundary, slice[effectiveEndExclusive])
                    val serverIgnoredOffset = effectiveStartIndex > 0 && when {
                        matchesRequestedOffset -> false
                        matchesZeroOffset -> true
                        else -> slice.firstOrNull()?.stepIndex == 0 && slice.size > (effectiveEndExclusive - effectiveStartIndex) + 2
                    }
                    if (serverIgnoredOffset) {
                        throw AntigravityRpcError.HttpError(
                            501,
                            "Host ignored bounded history range [$effectiveStartIndex..$effectiveEndExclusive); refusing unbounded fallback",
                        )
                    }
                    // Preserve any valid extra tail steps already delivered by a legacy tail-bounded response
                    // in the Range Cache without overwriting already-repaired existing tail steps.
                    val existingIndices = existingNow.mapTo(hashSetOf()) { it.stepIndex }
                    val extraBoundedSteps = slice.filter {
                        it.stepIndex >= effectiveEndExclusive && it.stepIndex !in existingIndices
                    }
                    if (extraBoundedSteps.isNotEmpty()) {
                        chatStore.recordConfirmedStepsInRangeCache(scope.cascadeId, extraBoundedSteps)
                    }
                    slice.filter { it.stepIndex in effectiveStartIndex until effectiveEndExclusive }
                } finally {
                    uxHintJob?.cancel()
                    _historyPageUxHintActiveByCascadeId.update { it - scope.cascadeId }
                    _lastHistoryPageDeadlineTelemetry.value = budget.telemetrySnapshot()
                }
            }
        }
    }

    private val historyPagingTransport: ChatHistoryPagingTransport by lazy {
        buildHistoryPagingTransport()
    }

    /** Evaluates a low-frequency quantized viewport scroll, post-entry idle, or explicit top/retry
     * update using the shared monotonic-clock [ChatHistoryPagingPolicy] and synchronizes the unified
     * [HistoryPaginationTopState] into [chatStore].
     */
    public fun evaluateHistoryScrollPaging(
        scope: ChatPagingScopeKey,
        viewport: ViewportScrollSignals,
        steps: StepWindowMetrics,
        localWindow: LocalDisplayWindowMetrics,
        env: ChatPagingEnvironmentState,
        triggerSource: ChatHistoryTriggerSource = ChatHistoryTriggerSource.SCROLL_PROGRESS,
    ): ChatHistoryPagingDecision {
        val decision = historyPagingEngine.evaluateScrollUpdate(
            scope = scope,
            viewport = viewport,
            steps = steps,
            localWindow = localWindow,
            env = env,
            triggerSource = triggerSource,
        )
        chatStore.setHistoryPaginationTopState(scope.cascadeId, decision.topState)
        return decision
    }

    /**
     * Promotes an already in-flight silent background prefetch for [cascadeId] to active user-waiting
     * top loading (`LOADING_REMOTE`) with ZERO duplicate RPCs and immediate reveal upon arrival.
     */
    public fun promoteInFlightHistoryPrefetch(
        cascadeId: String,
        beforeStepIndex: Int? = null,
        revealOnCompletion: Boolean = true,
    ): HistoryPrefetchPromotionResult {
        val result = historyPagingEngine.promoteInFlightPrefetchToUserWaiting(
            cascadeId = cascadeId,
            beforeStepIndex = beforeStepIndex,
            revealOnCompletion = revealOnCompletion,
        )
        chatStore.setHistoryPaginationTopState(cascadeId, result.topState)
        return result
    }

    /** Begins tracking a local history expansion (`<= 150ms` stays `IDLE`, `> 150ms` at top -> `LOADING_LOCAL_DELAYED`). */
    public fun beginLocalHistoryExpand(
        scope: ChatPagingScopeKey,
        isAtTopBoundary: Boolean = true,
    ): HistoryPaginationTopState {
        val state = historyPagingEngine.beginLocalHistoryExpand(scope, isAtTopBoundary)
        chatStore.setHistoryPaginationTopState(scope.cascadeId, state)
        return state
    }

    /** Polls the 150ms delayed loading threshold for an in-progress local history expansion. */
    public fun pollLocalHistoryExpandDelay(
        scope: ChatPagingScopeKey,
        isAtTopBoundary: Boolean = true,
    ): HistoryPaginationTopState {
        val state = historyPagingEngine.pollLocalHistoryExpandDelay(scope, isAtTopBoundary)
        chatStore.setHistoryPaginationTopState(scope.cascadeId, state)
        return state
    }

    /** Completes a local history expansion and clears any delayed loading indicator. */
    public fun completeLocalHistoryExpand(
        scope: ChatPagingScopeKey,
    ): HistoryPaginationTopState {
        val state = historyPagingEngine.completeLocalHistoryExpand(scope)
        chatStore.setHistoryPaginationTopState(scope.cascadeId, state)
        return state
    }

    /** Returns the current unified [HistoryPaginationTopState] for [cascadeId]. */
    public fun currentHistoryPaginationTopState(cascadeId: String): HistoryPaginationTopState =
        chatStore.state.value.historyPaginationTopStateFor(cascadeId)

    /**
     * Unified single entry point for all 3 history paging triggers (`POST_ENTRY_IDLE`,
     * `SCROLL_PROGRESS`, `EXPLICIT_TOP_OR_RETRY`).
     */
    @Throws(Throwable::class)
    public suspend fun requestEarlierHistoryPage(
        request: ChatHistoryPageRequest,
    ): ChatHistoryPageOutcome {
        val enrichedRequest = if (request.operationId != null && request.startContentRevision != null) {
            request
        } else {
            request.copy(
                operationId = request.operationId ?: OperationDiagnosticTrace.shared.nextOperationId(),
                startContentRevision = request.startContentRevision ?: chatStore.contentRevision(request.cascadeId),
            )
        }
        val outcome = historyPagingEngine.requestEarlierHistoryPage(
            request = enrichedRequest,
            transport = historyPagingTransport,
        )
        if (outcome.source == ChatHistoryPageSource.RANGE_CACHE_HIT) {
            connectionStore.activeClient()?.operationTrace?.recordCacheLookup(CacheLookupTier.L1_MEMORY)
        }
        if (outcome.appliedToVisibleTimeline && outcome.steps.isNotEmpty()) {
            val summary = conversationSyncStore.state.value.summaries.firstOrNull {
                it.cascadeId == request.cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, request.cascadeId)
            }
            chatStore.persistLiveStepsSnapshot(
                cascadeId = request.cascadeId,
                steps = outcome.steps,
                summaryUpdatedAtEpochMs = summary?.updatedAtEpochMs ?: 0L,
                contentRevision = outcome.contentRevision,
                writeSemantics = StepWriteSemantics.EARLIER_PAGE,
                expectedHistoryGeneration = outcome.historyGeneration,
            )
        } else if (!outcome.appliedToVisibleTimeline && outcome.pageSteps.isNotEmpty()) {
            // Persist speculative prefetched ranges asynchronously with coalescing so pages survive
            // app kill/backgrounding and become 0-RTT disk hits on re-entry without touching visible UI.
            val summary = conversationSyncStore.state.value.summaries.firstOrNull {
                it.cascadeId == request.cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, request.cascadeId)
            }
            val stepsToPersist = outcome.pageSteps
            val rev = outcome.contentRevision
            val gen = outcome.historyGeneration
            scope.launch {
                try {
                    chatStore.persistLiveStepsSnapshot(
                        cascadeId = request.cascadeId,
                        steps = stepsToPersist,
                        summaryUpdatedAtEpochMs = summary?.updatedAtEpochMs ?: 0L,
                        coalesceWindowMs = 250L,
                        contentRevision = rev,
                        writeSemantics = StepWriteSemantics.EARLIER_PAGE,
                        expectedHistoryGeneration = gen,
                    )
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Throwable) {
                    // Best-effort speculative disk persistence; RAM range cache stays intact.
                }
            }
        }
        return outcome
    }

    /**
     * Speculatively prefetches one bounded earlier history page directly into the range cache
     * (`applyToVisibleTimeline = false`) without dumping items into a scrolling list.
     */
    @Throws(Throwable::class)
    public suspend fun prefetchEarlierHistoryPageToCache(
        cascadeId: String,
        beforeStepIndex: Int,
        pageSize: Int = 0,
        knownStepCount: Int = 0,
        isCloud: Boolean = false,
        instanceUuidOverride: String? = null,
        triggerSource: ChatHistoryTriggerSource = ChatHistoryTriggerSource.SCROLL_PROGRESS,
    ): ChatHistoryPageOutcome = requestEarlierHistoryPage(
        ChatHistoryPageRequest(
            cascadeId = cascadeId,
            beforeStepIndex = beforeStepIndex,
            pageSize = pageSize,
            knownStepCount = knownStepCount,
            isCloud = isCloud,
            instanceUuidOverride = instanceUuidOverride,
            triggerSource = triggerSource,
            applyToVisibleTimeline = false,
        ),
    )

    /**
     * Reveals an already-cached earlier page `[max(0, beforeStepIndex - pageSize), beforeStepIndex)`
     * from range cache into the visible timeline with 0 network RPCs.
     */
    public fun revealCachedEarlierHistoryPage(
        cascadeId: String,
        beforeStepIndex: Int,
        pageSize: Int,
        knownStepCount: Int = 0,
    ): List<CascadeStep> = historyPagingEngine.revealCachedEarlierPage(
        transport = historyPagingTransport,
        cascadeId = cascadeId,
        beforeStepIndex = beforeStepIndex,
        pageSize = pageSize,
        knownStepCount = knownStepCount,
    )

    /** Cancels active speculative prefetch waiters for [cascadeId] without cancelling shared P1 waiters. */
    public fun cancelSpeculativeHistoryPrefetch(
        cascadeId: String,
        reason: String = "reversed_or_switched",
    ) {
        historyPagingEngine.cancelSpeculativePrefetch(cascadeId, reason)
    }

    /** Clears a paused failure boundary for [cascadeId] (e.g. after manual retry or network recovery). */
    public fun clearHistoryPagingFailureBoundary(cascadeId: String) {
        historyPagingEngine.policy.clearFailureBoundary(cascadeId)
    }

    /**
     * Returns the oldest absolute server step index contiguously cached in local range cache walking
     * backward from [beforeStepIndex], stopping at the first uncached gap.
     */
    public fun cachedContiguousFloorBefore(cascadeId: String, beforeStepIndex: Int): Int =
        chatStore.cachedContiguousFloorBefore(cascadeId, beforeStepIndex)

    /** Returns the sorted disjoint `[startIndex, endIndexExclusive)` intervals cached for [cascadeId]. */
    public fun cachedCoveredIntervals(cascadeId: String): List<dev.antigravity.shared.model.StepInterval> =
        chatStore.cachedCoveredIntervals(cascadeId)

    /**
     * Multi-host active-first non-blocking summary publication for Cloud Relay `AllHosts` scope.
     *
     * When 2+ reachable hosts exist, refreshes and publishes the active host immediately without
     * waiting for slow/offline peer hosts in a blocking `awaitAll`, then fans out peer hosts and
     * Cloud asynchronously so slow peers never stall active-host summaries, scrolling, or editing.
     */
    private suspend fun refreshMultiHostActiveFirst(
        client: AntigravityKmpRpcClient,
        connState: ConnectionState,
        activeHost: RemoteHostInstance,
        effectiveScope: AgentsHostFilterScope,
        skipRelayListRefresh: Boolean,
        includeJetboxSnapshot: Boolean?,
        forceLocalProjectIndexRefresh: Boolean = false,
        userInitiated: Boolean = false,
    ): FederatedWorkspaceSyncResult {
        // A healthy push stream already carries incremental updates; skip repeat snapshots on
        // automatic background refreshes, but let explicit user-initiated Retry/pull-to-refresh
        // fetch an authoritative snapshot so stale cached conversations are pruned cleanly.
        fun needsSnapshot(uuid: String): Boolean =
            includeJetboxSnapshot ?: (userInitiated || !conversationSyncStore.hasHealthySummaryStreamForTarget(uuid))
        val knownReachable = client.currentCachedRelayInstances()
            .ifEmpty { connState.availableRelayInstances }
            .filter { it.status.isReachable }
        if (knownReachable.size < 2) {
            return conversationSyncStore.refreshWorkspacesAndSummaries(
                client = client,
                host = activeHost,
                hostScope = effectiveScope,
                skipRelayListRefresh = skipRelayListRefresh,
                forceLocalProjectIndexRefresh = forceLocalProjectIndexRefresh,
            )
        }
        val activeTarget = knownReachable.firstOrNull { it.uuid == activeHost.instanceId }
            ?: knownReachable.first()
        val activeTargetHost = connState.knownHosts.firstOrNull { it.instanceId == activeTarget.uuid }
            ?: activeHost.copy(instanceId = activeTarget.uuid, hostname = activeTarget.name)
        val activeLocalResult = conversationSyncStore.refreshWorkspacesAndSummaries(
            client = client,
            host = activeTargetHost,
            hostScope = AgentsHostFilterScope.LocalHost(id = activeTarget.uuid, name = activeTarget.name),
            skipRelayListRefresh = skipRelayListRefresh,
            includeJetboxSnapshot = needsSnapshot(activeTarget.uuid),
            forceLocalProjectIndexRefresh = forceLocalProjectIndexRefresh,
        )
        val latestInstances = activeLocalResult.availableRelayInstances.ifEmpty { knownReachable }
        val liveReachable = latestInstances.filter { it.status.isReachable }
        val primaryResult: FederatedWorkspaceSyncResult
        val primaryUuid: String
        if (activeLocalResult.succeededInstanceUuids.isEmpty() &&
            liveReachable.none { it.uuid == activeTarget.uuid } &&
            liveReachable.isNotEmpty()
        ) {
            val promoted = liveReachable.first()
            val promotedHost = connState.knownHosts.firstOrNull { it.instanceId == promoted.uuid }
                ?: activeHost.copy(instanceId = promoted.uuid, hostname = promoted.name)
            val promotedRes = conversationSyncStore.refreshWorkspacesAndSummaries(
                client = client,
                host = promotedHost,
                hostScope = AgentsHostFilterScope.LocalHost(id = promoted.uuid, name = promoted.name),
                skipRelayListRefresh = true,
                includeJetboxSnapshot = needsSnapshot(promoted.uuid),
                forceLocalProjectIndexRefresh = forceLocalProjectIndexRefresh,
            )
            primaryResult = promotedRes.copy(availableRelayInstances = latestInstances)
            primaryUuid = promoted.uuid
        } else {
            primaryResult = activeLocalResult
            primaryUuid = activeTarget.uuid
        }
        val peerTargets = liveReachable.filter { it.uuid != primaryUuid }
        val cloudSyncsInBackground = launchNonBlockingPeerAndCloudSummaryPublishes(
            client = client,
            fallbackHost = activeHost,
            peerTargets = peerTargets,
            effectiveScope = effectiveScope,
            capturedHostGen = hostSwitchGeneration,
            // Only a user-driven refresh restarts work that is still running for a slow peer.
            replaceRunning = !skipRelayListRefresh,
            needsSnapshot = ::needsSnapshot,
        )
        // A host that failed last time counts as not synced until it answers, so the caller keeps trying.
        val failedKeys = failedPeerSyncKeys.value
        return primaryResult.copy(
            backgroundSyncInstanceUuids = peerTargets.map { it.uuid }.filterNot { peerSyncKey(it) in failedKeys },
            cloudSyncsInBackground = cloudSyncsInBackground && CLOUD_PEER_SYNC_KEY !in failedKeys,
        )
    }

    private fun peerSyncKey(instanceUuid: String): String = "peer:$instanceUuid"

    /** Returns whether Cloud is being refreshed in the background too. */
    private fun launchNonBlockingPeerAndCloudSummaryPublishes(
        client: AntigravityKmpRpcClient,
        fallbackHost: RemoteHostInstance,
        peerTargets: List<RelayInstanceInfo>,
        effectiveScope: AgentsHostFilterScope,
        capturedHostGen: Long,
        replaceRunning: Boolean,
        needsSnapshot: (String) -> Boolean,
    ): Boolean {
        fun isAlreadyRunning(key: String): Boolean =
            !replaceRunning && activePeerSyncJobsByKey.value[key]?.isActive == true

        fun registerPeerJob(key: String, job: Job) {
            var replaced: Job? = null
            activePeerSyncJobsByKey.update { current ->
                replaced = current[key]
                current + (key to job)
            }
            replaced?.cancel()
            job.invokeOnCompletion {
                activePeerSyncJobsByKey.update { current ->
                    if (current[key] === job) current - key else current
                }
            }
        }

        /** Runs [publish] and tries once more when it fails, because the caller treats this host as handled. */
        fun launchPublish(key: String, isStillNeeded: () -> Boolean = { true }, publish: suspend () -> Boolean) {
            if (isAlreadyRunning(key)) return
            val job = scope.launch(workDispatcher) {
                try {
                    if (hostSwitchGeneration != capturedHostGen) return@launch
                    var succeeded = publish()
                    if (!succeeded) {
                        delay(PEER_SYNC_RETRY_DELAY_MS)
                        if (hostSwitchGeneration != capturedHostGen) return@launch
                        succeeded = !isStillNeeded() || publish()
                    }
                    if (hostSwitchGeneration != capturedHostGen) return@launch
                    failedPeerSyncKeys.update { if (succeeded) it - key else it + key }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    // A slow or offline host must never block the active host or mark it offline.
                    failedPeerSyncKeys.update { it + key }
                    if (e is AntigravityRpcError.Unauthorized) handleSummaryStreamError(e)
                }
            }
            registerPeerJob(key, job)
        }

        for (peer in peerTargets) {
            suspend fun publishPeer(): Boolean {
                try {
                    return pullListInBackground(
                        client = client,
                        hostId = peer.uuid,
                        hostName = peer.name,
                        fallbackHost = fallbackHost,
                        capturedHostGen = capturedHostGen,
                        includeJetboxSnapshot = needsSnapshot(peer.uuid),
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (e: AntigravityRpcError.Unauthorized) {
                    throw e
                } catch (_: Throwable) {
                    return false
                }
            }
            launchPublish(peerSyncKey(peer.uuid), isStillNeeded = { isListMissing(peer.uuid) }) { publishPeer() }
        }

        if (connectionStore.state.value.requiresCloudSignIn) return false
        launchPublish(CLOUD_PEER_SYNC_KEY) {
            try {
                val cloudResult = conversationSyncStore.refreshWorkspacesAndSummaries(
                    client = client,
                    host = fallbackHost,
                    hostScope = AgentsHostFilterScope.AntigravityCloud,
                    skipRelayListRefresh = true,
                )
                if (cloudResult.cloudSucceeded && hostSwitchGeneration == capturedHostGen) {
                    lastBackendActivityAtMs = currentTimeMillis()
                    reconcileSelectedProjectForScope(effectiveScope)
                }
                cloudResult.cloudSucceeded || cloudResult.cloudWarmingUp
            } catch (e: CancellationException) {
                throw e
            } catch (e: AntigravityRpcError.Unauthorized) {
                throw e
            } catch (_: Throwable) {
                false
            }
        }
        return true
    }

    internal fun activePeerSyncJobKeysForTesting(): Set<String> = activePeerSyncJobsByKey.value.keys

    private fun cancelPeerSummaryRefreshJobs() {
        val jobs = activePeerSyncJobsByKey.value.values.toList()
        activePeerSyncJobsByKey.value = emptyMap()
        failedPeerSyncKeys.value = emptySet()
        for (job in jobs) {
            job.cancel()
        }
    }

    /**
     * Cancels in-flight earlier-history pagination attempts and stale shrink retries when the
     * user leaves a foreground chat page or backgrounds the app. Subsequent host recovery belongs
     * strictly to the unified connection scheduler.
     */
    public fun cancelInFlightEarlierHistoryPages(cascadeId: String? = null) {
        val jobsToCancel = mutableListOf<Job>()
        activeEarlierPageJobsByCascadeId.update { current ->
            if (cascadeId == null) {
                current.values.forEach { jobsToCancel.addAll(it) }
                emptyMap()
            } else {
                current[cascadeId]?.let { jobsToCancel.addAll(it) }
                current - cascadeId
            }
        }
        _historyPageUxHintActiveByCascadeId.update { current ->
            if (cascadeId == null) emptySet() else current - cascadeId
        }
        for (job in jobsToCancel) {
            job.cancel()
        }
    }

    private class PageSliceBox(val steps: List<CascadeStep>)

    /**
     * Loads strictly one bounded preceding history slice `[startIndex, endIndexExclusive)` ending at
     * or before [beforeStepIndex] for on-demand scroll-up pagination.
     *
     * Governed by a single monotonic [OperationDeadlineBudget] (`HISTORY_PAGE_LOAD`: 6s stage cap,
     * 9s total budget, 3.5s UX retry hint) and routed through the unified [historyPagingEngine]
     * so concurrent idle/scroll/manual requests coalesce onto a single RPC, promote speculative
     * prefetches to P1 priority, never fall back to [loadFullHistory] (`0..N`), preserve cached
     * content on failure, and never mark a host offline on UX hint or budget exhaustion.
     */
    @Throws(Throwable::class)
    public suspend fun loadEarlierHistoryPage(
        cascadeId: String,
        beforeStepIndex: Int,
        pageSize: Int = 0,
        knownStepCount: Int = 0,
        isCloud: Boolean = false,
        instanceUuidOverride: String? = null,
    ): List<CascadeStep> = loadEarlierHistoryPageInternal(
        cascadeId = cascadeId,
        beforeStepIndex = beforeStepIndex,
        pageSize = pageSize,
        knownStepCount = knownStepCount,
        isCloud = isCloud,
        instanceUuidOverride = instanceUuidOverride,
        isSpeculativePreload = false,
        budgetOverride = null,
    )

    /** Native clients with their own timeline need the accepted page, not a later store snapshot. */
    @Throws(Throwable::class)
    public suspend fun loadEarlierHistorySlice(
        cascadeId: String,
        beforeStepIndex: Int,
        pageSize: Int,
        knownStepCount: Int,
        isCloud: Boolean,
        instanceUuidOverride: String?,
    ): List<CascadeStep> = loadEarlierHistoryPageInternal(
        cascadeId, beforeStepIndex, pageSize, knownStepCount, isCloud, instanceUuidOverride,
        returnPageOnly = true,
    )

    internal suspend fun loadEarlierHistoryPageInternal(
        cascadeId: String,
        beforeStepIndex: Int,
        pageSize: Int = 0,
        knownStepCount: Int = 0,
        isCloud: Boolean = false,
        instanceUuidOverride: String? = null,
        isSpeculativePreload: Boolean = false,
        budgetOverride: OperationDeadlineBudget? = null,
        returnPageOnly: Boolean = false,
    ): List<CascadeStep> {
        if (cascadeId.isBlank() || beforeStepIndex <= 0) {
            return if (returnPageOnly) emptyList() else chatStore.state.value.stepsByCascadeId[cascadeId].orEmpty()
        }
        val ownerJob = currentCoroutineContext()[Job]
        if (ownerJob != null) {
            activeEarlierPageJobsByCascadeId.update { current ->
                current + (cascadeId to (current[cascadeId].orEmpty() + ownerJob))
            }
        }
        return try {
            val transport = if (budgetOverride != null || isSpeculativePreload) {
                buildHistoryPagingTransport(
                    budgetOverride = budgetOverride,
                    isSpeculativeOverride = isSpeculativePreload,
                )
            } else {
                historyPagingTransport
            }
            val deliveryScope = if (returnPageOnly) {
                transport.currentScope(cascadeId, instanceUuidOverride, isCloud)
            } else null
            val outcome = historyPagingEngine.requestEarlierHistoryPage(
                request = ChatHistoryPageRequest(
                    cascadeId = cascadeId,
                    beforeStepIndex = beforeStepIndex,
                    pageSize = pageSize,
                    knownStepCount = knownStepCount,
                    isCloud = isCloud,
                    instanceUuidOverride = instanceUuidOverride,
                    triggerSource = ChatHistoryTriggerSource.EXPLICIT_TOP_OR_RETRY,
                    applyToVisibleTimeline = true,
                    operationId = OperationDiagnosticTrace.shared.nextOperationId(),
                    startContentRevision = chatStore.contentRevision(cascadeId),
                ),
                transport = transport,
            )
            if (outcome.appliedToVisibleTimeline && outcome.steps.isNotEmpty()) {
                val summary = conversationSyncStore.state.value.summaries.firstOrNull {
                    it.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, cascadeId)
                }
                chatStore.persistLiveStepsSnapshot(
                    cascadeId = cascadeId,
                    steps = outcome.steps,
                    summaryUpdatedAtEpochMs = summary?.updatedAtEpochMs ?: 0L,
                    contentRevision = outcome.contentRevision,
                    writeSemantics = StepWriteSemantics.EARLIER_PAGE,
                    expectedHistoryGeneration = outcome.historyGeneration,
                )
            }
            if (returnPageOnly) {
                val current = transport.currentScope(cascadeId, instanceUuidOverride, isCloud)
                val stale = current != deliveryScope || outcome.historyGeneration != current.dataVersion
                val start = (beforeStepIndex - pageSize.coerceAtLeast(0)).coerceAtLeast(0)
                val page = if (stale) emptyList() else outcome.pageSteps.filter { it.stepIndex in start until beforeStepIndex }
                if (page.isEmpty()) {
                    connectionStore.recordDiagnosticEvent(
                        code = "history-page-empty",
                        detail = "source=${outcome.source} stale=$stale approved=${outcome.pageSteps.size} before=$beforeStepIndex",
                    )
                }
                page
            } else {
                chatStore.state.value.stepsByCascadeId[cascadeId].orEmpty().ifEmpty { outcome.steps }
            }
        } finally {
            if (ownerJob != null) {
                activeEarlierPageJobsByCascadeId.update { current ->
                    val remaining = current[cascadeId].orEmpty() - ownerJob
                    if (remaining.isEmpty()) current - cascadeId else current + (cascadeId to remaining)
                }
            }
        }
    }

    private fun isStepBoundaryAnchorMatch(cached: CascadeStep, remote: CascadeStep): Boolean {
        val typeMatches = cached.type == remote.type ||
            (cached.isGenericToolStep && remote.isGenericToolStep) ||
            (cached.type == CortexStepType.UNSPECIFIED && cached.rawTypeName != null && cached.rawTypeName == remote.rawTypeName)
        if (!typeMatches) return false
        if (cached.createdAtEpochMs > 0L && remote.createdAtEpochMs > 0L) {
            return kotlin.math.abs(cached.createdAtEpochMs - remote.createdAtEpochMs) <= 2_000L
        }
        return when (cached.type) {
            CortexStepType.USER_INPUT ->
                !cached.userInput.isNullOrBlank() && cached.userInput == remote.userInput
            CortexStepType.VIEW_FILE, CortexStepType.LIST_DIRECTORY, CortexStepType.VIEW_CONTENT_CHUNK ->
                !cached.viewFile?.fileUri.isNullOrBlank() && cached.viewFile?.fileUri == remote.viewFile?.fileUri
            CortexStepType.CODE_ACTION ->
                !cached.codeAction?.targetFileUri.isNullOrBlank() && cached.codeAction?.targetFileUri == remote.codeAction?.targetFileUri
            CortexStepType.RUN_COMMAND ->
                !cached.runCommand?.commandLine.isNullOrBlank() && cached.runCommand?.commandLine == remote.runCommand?.commandLine
            CortexStepType.SEARCH ->
                !cached.search?.query.isNullOrBlank() && cached.search?.query == remote.search?.query
            CortexStepType.TASK_BOUNDARY ->
                !cached.taskBoundary?.taskName.isNullOrBlank() && cached.taskBoundary?.taskName == remote.taskBoundary?.taskName
            CortexStepType.PLANNER_RESPONSE, CortexStepType.NOTIFY_USER -> {
                val cachedResp = cached.plannerResponse?.response.orEmpty()
                val remoteResp = remote.plannerResponse?.response.orEmpty()
                if (cachedResp.isNotEmpty()) {
                    remoteResp.startsWith(cachedResp.take(24))
                } else {
                    val cachedThinking = cached.plannerResponse?.thinking.orEmpty()
                    val remoteThinking = remote.plannerResponse?.thinking.orEmpty()
                    cachedThinking.isNotEmpty() && remoteThinking.startsWith(cachedThinking.take(24))
                }
            }
            else -> {
                val cachedSummary = cached.fallbackSummary?.trim().orEmpty()
                val remoteSummary = remote.fallbackSummary?.trim().orEmpty()
                cachedSummary.isNotEmpty() && cachedSummary == remoteSummary
            }
        }
    }

    public fun hasCachedSteps(cascadeId: String): Boolean =
        chatStore.hasCachedSteps(cascadeId)

    /**
     * Seeds cached trajectory steps into KMP memory (used by iOS on cold start so
     * `tryFetchIncrementalBinaryDelta` runs on the very first sync instead of re-fetching 0..N).
     */
    public fun seedCachedSteps(cascadeId: String, steps: List<CascadeStep>) {
        chatStore.seedCachedSteps(cascadeId, steps)
    }

    /**
     * Fetches a binary Protobuf step slice starting at [startIndex] without requiring full-history
     * cross-bridge serialization. Used by iOS cold-start and incremental delta sync to fetch only
     * newly added tail steps (`existingSteps.size - 1 .. N`).
     */
    @Throws(Throwable::class)
    public suspend fun fetchBinaryStepDelta(
        cascadeId: String,
        startIndex: Int,
        knownStepCount: Int = 0,
        instanceUuidOverride: String? = null,
    ): List<CascadeStep> = withContext(workDispatcher) {
        if (cascadeId.isBlank() || startIndex < 0) return@withContext emptyList()
        val client = connectionStore.activeClient() ?: return@withContext emptyList()
        val conn = connectionStore.state.value
        val summary = routingSummary(cascadeId)
        val resolvedTargetUuid = resolveLiveRelayTargetUuid(
            rawUuid = instanceUuidOverride ?: summary?.originInstanceUuid,
            hintHostName = summary?.originHostName,
            conn = conn,
        )
        if (client.isBinaryProtobufStepsUnsupported(resolvedTargetUuid)) return@withContext emptyList()
        activeForegroundSyncCount.update { it + 1 }
        try {
            preemptNonTargetPreloads(keepCascadeId = cascadeId)
            val steps = client.fetchTrajectoryStepsProtobuf(
                cascadeId = cascadeId,
                startIndex = startIndex,
                endIndex = knownStepCount,
                instanceUuidOverride = resolvedTargetUuid,
                allowCrossHostFailover = false,
                readIntent = DiagnosticReadIntent.REFRESH,
            )
            lastBackendActivityAtMs = currentTimeMillis()
            steps.filter { it.stepIndex >= startIndex }
        } finally {
            activeForegroundSyncCount.update { (it - 1).coerceAtLeast(0) }
        }
    }

    private class StaleStreamReconnectCancel : CancellationException("Stale StreamAgentStateUpdates reconnect")

    private class LiveStreamAttemptMonitor(
        val attemptStartedMs: Long,
    ) {
        @kotlin.concurrent.Volatile
        var receivedAnyFrame: Boolean = false

        @kotlin.concurrent.Volatile
        var lastMeaningfulUpdateMs: Long = attemptStartedMs

        @kotlin.concurrent.Volatile
        var lastGapCatchUpMs: Long = 0L

        @kotlin.concurrent.Volatile
        var watchdogTriggeredReconnect: Boolean = false

        @kotlin.concurrent.Volatile
        var watchdogRecoveredSteps: Boolean = false

        @kotlin.concurrent.Volatile
        var unauthorizedError: AntigravityRpcError.Unauthorized? = null
    }

    /**
     * Starts real-time frame-by-frame synchronization for the active conversation [cascadeId].
     *
     * Uses `StreamAgentStateUpdates` server-streaming when supported by the host to deliver
     * instant token/step/status updates with zero polling delay, pairs it with an active-turn
     * stall watchdog + fast binary tail-delta catch-up so Desktop errors / server restarts are
     * never masked by a silent or half-open stream, and automatically falls back to incremental
     * delta polling while a turn is active on legacy hosts.
     */
    public fun startLiveChatStream(
        cascadeId: String,
        isCloud: Boolean = false,
        instanceUuidOverride: String? = null,
    ) {
        // An open iOS chat can still get a new id. Sends use [startLiveChatStreamInternal] instead:
        // sending to a chat does not open it.
        if (!enableForegroundHeartbeatLoop) markChatOpened(cascadeId)
        startLiveChatStreamInternal(
            cascadeId = cascadeId,
            isCloud = isCloud,
            instanceUuidOverride = instanceUuidOverride,
            forceRestart = false,
        )
    }

    /**
     * Marks [cascadeId] as the chat the user is looking at. The iOS store calls this whenever a chat
     * opens, as Android calls `setActiveCascade`: it can show a cached chat without a step sync and
     * without a live stream, so nothing else would tell the shared code. Starts no request itself.
     */
    public fun markChatOpened(cascadeId: String) {
        if (isVerificationMode || cascadeId.isBlank() || isOptimisticLocalDraftId(cascadeId)) return
        if (AntigravityCloudDetector.matchesCascadeIdentifier(chatStore.state.value.activeCascadeId, cascadeId)) return
        chatStore.setActiveCascade(cascadeId)
    }

    internal fun startLiveChatStreamInternal(
        cascadeId: String,
        isCloud: Boolean = false,
        instanceUuidOverride: String? = null,
        forceRestart: Boolean = false,
    ) {
        if (isVerificationMode ||
            cascadeId.isBlank() ||
            isOptimisticLocalDraftId(cascadeId)
        ) return
        val summaryAtStart = routingSummary(cascadeId)
        val isDefiniteLocalFileSummary = summaryAtStart != null &&
            !summaryAtStart.isCloud &&
            summaryAtStart.workspaceUri.startsWith("file://") &&
            !AntigravityCloudDetector.isPlaygroundScratchUri(summaryAtStart.workspaceUri)
        val effectiveCloudHint = !isDefiniteLocalFileSummary && (isCloud || cascadeId in knownCloudCascadeIds.value)
        if (effectiveCloudHint) {
            knownCloudCascadeIds.update { it + cascadeId }
        }
        if (!forceRestart &&
            liveChatStreamCascadeId == cascadeId &&
            liveChatStreamJob?.isActive == true &&
            (liveChatStreamIsCloud || !effectiveCloudHint)
        ) return
        val previousStreamCascadeId = liveChatStreamCascadeId
        liveChatStreamEpoch.update { it + 1L }
        stopLiveChatStreamOnly()
        if (previousStreamCascadeId != null && previousStreamCascadeId != cascadeId) {
            cancelInFlightEarlierHistoryPages(cascadeId = previousStreamCascadeId)
        }

        liveChatStreamCascadeId = cascadeId
        liveChatStreamIsCloud = effectiveCloudHint
        liveChatStreamInstanceUuidOverride = instanceUuidOverride
        suspendedLiveChatTarget = null
        recordChatOpenStageDetails(cascadeId, "streamStart", source = "stream")
        liveChatStreamJob = scope.launch {
            var lastPersistedSteps: List<CascadeStep>? = null
            try {
                preemptNonTargetPreloads(keepCascadeId = cascadeId)
                var consecutiveStreamFailures = 0
                var consecutiveFallbackPollFailures = 0
                var lastPersistedCount = chatStore.state.value.stepsByCascadeId[cascadeId]?.size ?: 0
                var lastPersistMs = currentTimeMillis()

                while (isActive) {
                    val conn = connectionStore.state.value
                    val client = connectionStore.activeClient()
                    val summary = routingSummary(cascadeId)
                    val isSummaryDefiniteLocalFile = summary != null &&
                        !summary.isCloud &&
                        summary.workspaceUri.startsWith("file://") &&
                        !AntigravityCloudDetector.isPlaygroundScratchUri(summary.workspaceUri)
                    val resolvedIsCloud = !isSummaryDefiniteLocalFile && (
                        effectiveCloudHint ||
                            cascadeId in knownCloudCascadeIds.value ||
                            (summary != null && isSummaryCloud(summary))
                        )
                    val canRunDirectCloudStream = resolvedIsCloud &&
                        client?.canUseDirectOnePlatformCloud() == true
                    val rawTargetUuid = instanceUuidOverride ?: summary?.originInstanceUuid
                    val targetUuid = resolveLiveRelayTargetUuid(
                        rawUuid = rawTargetUuid,
                        hintHostName = summary?.originHostName,
                        conn = conn,
                    )
                    val canRunPeerRelayStream = !resolvedIsCloud &&
                        conn.activeHost?.channel == RemoteConnectionChannel.CLOUD_RELAY &&
                        targetUuid != null &&
                        conn.availableRelayInstances.any { it.uuid == targetUuid && it.status.isReachable }
                    if (client == null ||
                        (!conn.isConnected && !canRunDirectCloudStream && !canRunPeerRelayStream) ||
                        conn.isNetworkingSuspended ||
                        !conn.isDeviceNetworkReachable
                    ) {
                        delay(1_000L)
                        continue
                    }

                    if (!resolvedIsCloud && summary != null && !isSummaryHostReachable(summary, conn)) {
                        delay(2_000L)
                        continue
                    }

                    val channel = conn.activeHost?.channel ?: RemoteConnectionChannel.DIRECT_HOST
                    val isRelay = channel == RemoteConnectionChannel.CLOUD_RELAY
                    if (isRelay && !resolvedIsCloud && summary != null && conversationSyncStore.state.value.isStreamHealthy) {
                        val existingStepsNow = chatStore.state.value.stepsByCascadeId[cascadeId].orEmpty()
                        val coveredExtentNow = CascadeStep.coveredStepExtent(existingStepsNow.filterNot { it.isOptimisticLocal })
                        val knownStepsNow = maxOf(summary.stepCount, coveredExtentNow)
                        val summaryActiveNow = summary.isEffectivelyRunning ||
                            summary.status == CortexStepStatus.WAITING ||
                            summary.status == CortexStepStatus.BLOCKED
                        val optimisticActiveNow = (optimisticSendActiveUntilMsByCascadeId.value[cascadeId] ?: 0L) > currentTimeMillis()
                        val hasPendingOptimisticNow = chatStore.isAwaitingUserTurn(cascadeId)
                        val stepsRunningNow = existingStepsNow.any {
                            it.isQueuedInOutbox ||
                                it.status == CortexStepStatus.IN_PROGRESS ||
                                it.status == CortexStepStatus.PENDING ||
                                it.status == CortexStepStatus.WAITING ||
                                it.status == CortexStepStatus.BLOCKED
                        }
                        val hasSubagentWaitingNow = !chatStore.state.value.pendingSubagentWaitingStepsByCascadeId[cascadeId].isNullOrEmpty()
                        val hasServerQueuedNow = orchestrationStore.queuedMessagesFor(cascadeId).any { it.isServerBacked }
                        val hasUnseenServerSteps = summary.stepCount > coveredExtentNow
                        val isSettledIdleLargeRelayChat = knownStepsNow >= CLOUD_RELAY_IDLE_STREAM_DEFER_MIN_STEPS &&
                            existingStepsNow.isNotEmpty() &&
                            !summaryActiveNow &&
                            !optimisticActiveNow &&
                            !hasPendingOptimisticNow &&
                            !stepsRunningNow &&
                            !hasSubagentWaitingNow &&
                            !hasServerQueuedNow &&
                            !hasUnseenServerSteps
                        if (isSettledIdleLargeRelayChat) {
                            // StreamAgentStateUpdates has no stepOffset on the wire and dumps the full
                            // 0..N trajectory snapshot (10-20+ MB on mega-chats) on open. Keep the
                            // tunnel quiet while viewing a settled idle chat; JetboxSubscribeToSummaries
                            // or any user send immediately wakes the loop when a new turn begins.
                            delay(1_500L)
                            continue
                        }
                    }
                    val isLowPower = powerStateProvider.isLowPowerModeEnabled
                    val profile = client.capabilityProfile(targetUuid)
                    val canUseAgentStateStream = !profile.isMethodKnownUnsupported("StreamAgentStateUpdates") &&
                        consecutiveStreamFailures < 3

                    if (canUseAgentStateStream) {
                        var streamUnsupported = false
                        val monitor = LiveStreamAttemptMonitor(attemptStartedMs = currentTimeMillis())
                        val activeStallPollMs = liveStreamActiveStallPollMsOverride ?: run {
                            val base = if (isRelay) 8_000L else 2_500L
                            if (isLowPower) (base * 3L) / 2L else base
                        }
                        val idleCatchUpPollMs = liveStreamIdleCatchUpPollMsOverride ?: run {
                            val base = if (isRelay) 20_000L else 12_000L
                            if (isLowPower) (base * 3L) / 2L else base
                        }
                        val initialFrameTimeoutMs = liveStreamInitialFrameTimeoutMsOverride ?: run {
                            val base = if (isRelay) 12_000L else 8_000L
                            if (isLowPower) (base * 3L) / 2L else base
                        }
                        try {
                            val seedSteps = chatStore.confirmedServerSteps(cascadeId)
                            coroutineScope {
                                val streamCollectorJob = launch {
                                    client.streamAgentStateUpdates(
                                        cascadeId = cascadeId,
                                        isCloud = resolvedIsCloud,
                                        instanceUuidOverride = targetUuid,
                                        initialSteps = seedSteps,
                                    ).collect { update ->
                                        val nowMs = currentTimeMillis()
                                        if (!monitor.receivedAnyFrame) {
                                            recordChatOpenStageDetails(cascadeId, "streamFirstFrame", source = "stream")
                                        }
                                        monitor.receivedAnyFrame = true
                                        consecutiveStreamFailures = 0
                                        lastBackendActivityAtMs = nowMs
                                        connectionStore.heartbeatArbiter.recordActiveChatProgress(cascadeId, nowMs)
                                        if (!resolvedIsCloud) {
                                            client.recordEffectiveDesktopStreamActivity(targetUuid)
                                            val liveTarget = targetUuid?.takeIf { it.isNotBlank() }
                                                ?: connectionStore.state.value.activeHost?.instanceId
                                            if (!liveTarget.isNullOrBlank() &&
                                                !connectionStore.state.value.isLocalHostOnline(liveTarget, null)
                                            ) {
                                                connectionStore.markInstanceOnline(instanceUuid = liveTarget)
                                            }
                                        }
                                        val prevSteps = chatStore.state.value.stepsByCascadeId[cascadeId].orEmpty()
                                        val prevSubagentWaitings = chatStore.state.value.pendingSubagentWaitingStepsByCascadeId[cascadeId].orEmpty()
                                        val prevSummary = conversationSyncStore.state.value.summaries
                                            .firstOrNull { it.cascadeId == cascadeId }
                                        val prevSummaryStatus = prevSummary?.status
                                        val prevSummaryStepCount = prevSummary?.stepCount ?: 0
                                        if (update.steps.isNotEmpty()) {
                                            chatStore.applyLiveSteps(
                                                cascadeId = cascadeId,
                                                steps = update.steps,
                                                totalLengthHint = update.totalLength,
                                                isSnapshotComplete = update.isSnapshotComplete,
                                                writeSemantics = if (update.isSnapshotComplete) {
                                                    StepWriteSemantics.TAIL_REFRESH
                                                } else {
                                                    StepWriteSemantics.LIVE_DELTA
                                                },
                                                readSource = ChatStepReadSource.LIVE_STREAM_DELTA,
                                            )
                                            chatStore.flushResolvedFailedSendDiskCleanup(cascadeId)
                                        }
                                        if (update.hasWaitingStepsUpdate) {
                                            chatStore.applySubagentWaitingSteps(
                                                cascadeId = cascadeId,
                                                waitingSteps = update.pendingWaitingSteps,
                                            )
                                        }
                                        var pendingAgentMessagesChanged = false
                                        if (update.hasPendingAgentMessagesUpdate) {
                                            val serverSteers = update.pendingAgentMessages.filter { it.isSteerNextInvocation }
                                            val serverQueued = update.pendingAgentMessages.filter { it.isQueuedWhenIdle }
                                            val steersChanged = chatStore.applyServerPendingSteerMessages(cascadeId, serverSteers)
                                            val queuedChanged = reconcileServerQueuedMessagesFromStream(
                                                cascadeId = cascadeId,
                                                serverQueued = serverQueued,
                                                isCloud = resolvedIsCloud,
                                                instanceUuidOverride = targetUuid,
                                            )
                                            pendingAgentMessagesChanged = steersChanged || queuedChanged
                                        }
                                        val effectiveSteps = chatStore.state.value.stepsByCascadeId[cascadeId].orEmpty()
                                            .ifEmpty { update.steps }
                                        val currentSubagentWaitings = chatStore.state.value.pendingSubagentWaitingStepsByCascadeId[cascadeId].orEmpty()
                                        val waitingChanged = currentSubagentWaitings != prevSubagentWaitings
                                        val stepsChanged = effectiveSteps.isNotEmpty() && effectiveSteps != prevSteps
                                        val stillRunningAfterFrame = reconcileLiveRunStatusAndOptimisticWindow(
                                            cascadeId = cascadeId,
                                            steps = effectiveSteps,
                                            runStatus = update.runStatus,
                                            pendingWaitingSteps = currentSubagentWaitings,
                                            hasWaitingStepsUpdate = update.hasWaitingStepsUpdate,
                                        )
                                        if (stepsChanged || waitingChanged || pendingAgentMessagesChanged || !stillRunningAfterFrame) {
                                            monitor.lastMeaningfulUpdateMs = nowMs
                                        }
                                        val effectiveExtent = CascadeStep.coveredStepExtent(effectiveSteps)
                                        if (update.steps.isNotEmpty() && CascadeStep.coveredStepExtent(update.steps) == effectiveExtent &&
                                            effectiveExtent >= (update.totalLength ?: 0)
                                        ) {
                                            lastChatFrame = Triple(cascadeId, targetUuid, nowMs)
                                        }
                                        val prevExtent = CascadeStep.coveredStepExtent(prevSteps)
                                        val emittedUpdate = if (effectiveSteps.isNotEmpty() && effectiveSteps != update.steps) {
                                            update.copy(
                                                steps = effectiveSteps,
                                                totalLength = maxOf(update.totalLength ?: 0, effectiveExtent),
                                                isSnapshotComplete = update.isSnapshotComplete && !chatStore.hasPendingOptimisticUserTurn(cascadeId),
                                                pendingWaitingSteps = currentSubagentWaitings,
                                            )
                                        } else if (update.pendingWaitingSteps != currentSubagentWaitings) {
                                            update.copy(pendingWaitingSteps = currentSubagentWaitings)
                                        } else {
                                            update
                                        }
                                        val nextSummary = conversationSyncStore.state.value.summaries
                                            .firstOrNull { it.cascadeId == cascadeId }
                                        val statusChanged = nextSummary?.status != prevSummaryStatus
                                        val totalAdvanced = (emittedUpdate.totalLength ?: 0) > maxOf(prevExtent, prevSummaryStepCount)
                                        if (stepsChanged || waitingChanged || pendingAgentMessagesChanged || update.hasPendingAgentMessagesUpdate || statusChanged || totalAdvanced || update.isSnapshotComplete) {
                                            _liveChatUpdates.tryEmit(emittedUpdate)
                                        }

                                        if (effectiveSteps.isNotEmpty() &&
                                            ((emittedUpdate.isSnapshotComplete && !stillRunningAfterFrame) ||
                                                lastPersistedSteps == null ||
                                                effectiveSteps.size != lastPersistedCount ||
                                                (nowMs - lastPersistMs) >= 2_500L)
                                        ) {
                                            lastPersistedSteps = effectiveSteps
                                            lastPersistedCount = effectiveSteps.size
                                            lastPersistMs = nowMs
                                            val updatedSummary = conversationSyncStore.state.value.summaries
                                                .firstOrNull { it.cascadeId == cascadeId }
                                            runCatching {
                                                chatStore.persistLiveStepsSnapshot(
                                                    cascadeId = cascadeId,
                                                    steps = effectiveSteps,
                                                    summaryUpdatedAtEpochMs = updatedSummary?.updatedAtEpochMs ?: nowMs,
                                                    coalesceWindowMs = if (stillRunningAfterFrame) 1_000L else 0L,
                                                )
                                            }
                                        }

                                        // Reactive gap catch-up: if the stream reports a higher totalLength than delivered
                                        // OR flips runStatus to terminal (IDLE/ERROR/CANCELLED) while the latest turn still
                                        // has no reply or error step, immediately pull the missing tail steps.
                                        val reportedTotalLength = update.totalLength
                                        val hasStepGap = reportedTotalLength != null && reportedTotalLength > effectiveExtent
                                        val terminalRunWithoutOutcome = isTerminalRunStatusString(update.runStatus) &&
                                            !CascadeStep.hasTerminalTurnOutcome(effectiveSteps) &&
                                            effectiveSteps.any { it.type == CortexStepType.USER_INPUT }
                                        if ((hasStepGap || terminalRunWithoutOutcome) &&
                                            (nowMs - monitor.lastGapCatchUpMs) >= 1_000L
                                        ) {
                                            monitor.lastGapCatchUpMs = nowMs
                                            val caughtUp = runCatching {
                                                performLiveTailCatchUp(
                                                    client = client,
                                                    cascadeId = cascadeId,
                                                    isCloud = resolvedIsCloud,
                                                    targetUuid = targetUuid,
                                                    knownStepCount = maxOf(
                                                        reportedTotalLength ?: 0,
                                                        conversationSyncStore.state.value.summaries
                                                            .firstOrNull { it.cascadeId == cascadeId }?.stepCount ?: 0,
                                                    ),
                                                )
                                            }.getOrElse { err ->
                                                if (err is CancellationException) throw err
                                                if (err is AntigravityRpcError.Unauthorized) throw err
                                                null
                                            }
                                            if (!caughtUp.isNullOrEmpty() && caughtUp != effectiveSteps) {
                                                chatStore.applyLiveSteps(
                                                    cascadeId = cascadeId,
                                                    steps = caughtUp,
                                                    writeSemantics = StepWriteSemantics.TAIL_REFRESH,
                                                    readSource = ChatStepReadSource.LIVE_WATCHDOG_CATCH_UP,
                                                )
                                                chatStore.flushResolvedFailedSendDiskCleanup(cascadeId)
                                                reconcileLiveRunStatusAndOptimisticWindow(
                                                    cascadeId = cascadeId,
                                                    steps = caughtUp,
                                                    runStatus = derivedTerminalRunStatus(caughtUp) ?: update.runStatus,
                                                )
                                                monitor.lastMeaningfulUpdateMs = currentTimeMillis()
                                                lastPersistedSteps = caughtUp
                                                lastPersistedCount = caughtUp.size
                                                lastPersistMs = monitor.lastMeaningfulUpdateMs
                                                _liveChatUpdates.tryEmit(
                                                    AgentStateLiveUpdate(
                                                        cascadeId = cascadeId,
                                                        steps = caughtUp,
                                                        totalLength = CascadeStep.coveredStepExtent(caughtUp),
                                                        runStatus = derivedTerminalRunStatus(caughtUp) ?: update.runStatus,
                                                        isSnapshotComplete = true,
                                                    )
                                                )
                                                runCatching {
                                                    chatStore.persistLiveStepsSnapshot(
                                                        cascadeId = cascadeId,
                                                        steps = caughtUp,
                                                        contentRevision = chatStore.contentRevision(cascadeId),
                                                        writeSemantics = StepWriteSemantics.TAIL_REFRESH,
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }

                                val watchdogJob = launch {
                                    while (isActive && streamCollectorJob.isActive) {
                                        delay(activeStallPollMs)
                                        if (!isActive || !streamCollectorJob.isActive) break
                                        val activelyRunning = isConversationActivelyRunning(cascadeId)
                                        val stallThresholdMs = if (activelyRunning) activeStallPollMs else idleCatchUpPollMs
                                        val nowMs = currentTimeMillis()
                                        if ((nowMs - monitor.lastMeaningfulUpdateMs) >= stallThresholdMs) {
                                            val catchUpStartedMs = currentTimeMillis()
                                            val latestKnownCount = conversationSyncStore.state.value.summaries
                                                .firstOrNull { it.cascadeId == cascadeId }?.stepCount ?: 0
                                            val caughtUp = try {
                                                performLiveTailCatchUp(
                                                    client = client,
                                                    cascadeId = cascadeId,
                                                    isCloud = resolvedIsCloud,
                                                    targetUuid = targetUuid,
                                                    knownStepCount = latestKnownCount,
                                                )
                                            } catch (e: CancellationException) {
                                                throw e
                                            } catch (e: AntigravityRpcError.Unauthorized) {
                                                monitor.unauthorizedError = e
                                                streamCollectorJob.cancel(StaleStreamReconnectCancel())
                                                break
                                            } catch (_: Throwable) {
                                                null
                                            }
                                            // If the live stream itself delivered meaningful updates while
                                            // performLiveTailCatchUp was in flight over VPN, the stream is
                                            // alive — never kill it as stale.
                                            val streamDeliveredDuringCatchUp = monitor.lastMeaningfulUpdateMs > catchUpStartedMs
                                            val latestStepsNow = chatStore.state.value.stepsByCascadeId[cascadeId].orEmpty()
                                            val currentExtent = CascadeStep.coveredStepExtent(latestStepsNow)
                                            val caughtUpExtent = caughtUp?.let { CascadeStep.coveredStepExtent(it) } ?: 0
                                            val currentTerminal = CascadeStep.latestTurnTerminalStatus(latestStepsNow)
                                            val caughtUpTerminal = caughtUp?.let { CascadeStep.latestTurnTerminalStatus(it) }
                                            val newlyReachedTerminal = caughtUpTerminal != null && currentTerminal == null
                                            val tailProgressed = !caughtUp.isNullOrEmpty() && (
                                                caughtUpExtent > currentExtent ||
                                                    newlyReachedTerminal ||
                                                    (caughtUp.size >= latestStepsNow.size && caughtUp.lastOrNull() != latestStepsNow.lastOrNull())
                                                )
                                            val reachedTerminal = !caughtUp.isNullOrEmpty() &&
                                                CascadeStep.hasTerminalTurnOutcome(caughtUp)
                                            if (!streamDeliveredDuringCatchUp && (tailProgressed || (activelyRunning && reachedTerminal))) {
                                                val resolvedSteps = caughtUp!!
                                                val derivedRun = derivedTerminalRunStatus(resolvedSteps)
                                                chatStore.applyLiveSteps(
                                                    cascadeId = cascadeId,
                                                    steps = resolvedSteps,
                                                    writeSemantics = StepWriteSemantics.TAIL_REFRESH,
                                                    readSource = ChatStepReadSource.LIVE_WATCHDOG_CATCH_UP,
                                                )
                                                chatStore.flushResolvedFailedSendDiskCleanup(cascadeId)
                                                reconcileLiveRunStatusAndOptimisticWindow(
                                                    cascadeId = cascadeId,
                                                    steps = resolvedSteps,
                                                    runStatus = derivedRun,
                                                )
                                                lastPersistedSteps = resolvedSteps
                                                lastPersistedCount = resolvedSteps.size
                                                lastPersistMs = currentTimeMillis()
                                                _liveChatUpdates.tryEmit(
                                                    AgentStateLiveUpdate(
                                                        cascadeId = cascadeId,
                                                        steps = resolvedSteps,
                                                        totalLength = CascadeStep.coveredStepExtent(resolvedSteps),
                                                        runStatus = derivedRun,
                                                        isSnapshotComplete = true,
                                                    )
                                                )
                                                runCatching {
                                                    chatStore.persistLiveStepsSnapshot(
                                                        cascadeId = cascadeId,
                                                        steps = resolvedSteps,
                                                        contentRevision = chatStore.contentRevision(cascadeId),
                                                        writeSemantics = StepWriteSemantics.TAIL_REFRESH,
                                                    )
                                                }
                                                monitor.watchdogTriggeredReconnect = true
                                                monitor.watchdogRecoveredSteps = true
                                                streamCollectorJob.cancel(StaleStreamReconnectCancel())
                                                break
                                            }
                                            monitor.lastMeaningfulUpdateMs = currentTimeMillis()
                                        }
                                        if (activelyRunning &&
                                            !monitor.receivedAnyFrame &&
                                            (currentTimeMillis() - monitor.attemptStartedMs) >= initialFrameTimeoutMs
                                        ) {
                                            monitor.watchdogTriggeredReconnect = true
                                            monitor.watchdogRecoveredSteps = false
                                            streamCollectorJob.cancel(StaleStreamReconnectCancel())
                                            break
                                        }
                                    }
                                }

                                streamCollectorJob.join()
                                watchdogJob.cancel()
                            }

                            monitor.unauthorizedError?.let { throw it }

                            // Clean EOF or watchdog reconnect: persist latest snapshot and wait briefly before reconnect if still active
                            val latestSteps = chatStore.state.value.stepsByCascadeId[cascadeId].orEmpty()
                            if (latestSteps.isNotEmpty() && latestSteps != lastPersistedSteps) {
                                lastPersistedSteps = latestSteps
                                lastPersistedCount = latestSteps.size
                                runCatching {
                                    chatStore.persistLiveStepsSnapshot(
                                        cascadeId = cascadeId,
                                        steps = latestSteps,
                                        contentRevision = chatStore.contentRevision(cascadeId),
                                        writeSemantics = StepWriteSemantics.TAIL_REFRESH,
                                    )
                                }
                            }
                            if (!isActive) break
                            val isStillRunning = isConversationActivelyRunning(cascadeId)
                            if (monitor.watchdogTriggeredReconnect) {
                                // Only reset the shared streaming HTTP/2 pool when the socket never
                                // delivered a single frame (genuine half-open VPN/CG-NAT socket).
                                // When this stream already received frames, reopening StreamAgentStateUpdates
                                // directly avoids tearing down the healthy JetboxSubscribeToSummaries push stream.
                                if (!monitor.receivedAnyFrame) {
                                    try {
                                        client.resetTransportConnectionPool(
                                            reason = "live_stream_stall",
                                            force = false,
                                            includeStreaming = true,
                                            includeUnary = false,
                                        )
                                    } catch (cancelErr: CancellationException) {
                                        throw cancelErr
                                    } catch (_: Throwable) {
                                    }
                                }
                                if (monitor.watchdogRecoveredSteps) {
                                    consecutiveStreamFailures = 0
                                    delay(if (isStillRunning) 300L else 2_000L)
                                } else {
                                    consecutiveStreamFailures += 1
                                    delay(if (isStillRunning) 500L else 2_500L)
                                }
                            } else if (monitor.receivedAnyFrame) {
                                delay(if (isStillRunning) 400L else 2_500L)
                            } else {
                                consecutiveStreamFailures += 1
                                delay(if (isStillRunning) 600L else 3_000L)
                            }
                            continue
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: AntigravityRpcError.Unauthorized) {
                            break
                        } catch (_: TransportConnectionDeadException) {
                            // Only the phone's connection was replaced. Reopen at once; the host did not fail.
                            delay(REPLACED_CONNECTION_REOPEN_DELAY_MS)
                            continue
                        } catch (e: Throwable) {
                            if (ProtocolCompatibilityEngine.isMethodUnimplementedError(e)) {
                                streamUnsupported = true
                            } else if (isRelay && resolvedIsCloud && !client.shouldFallbackCloudToDesktopRelay()) {
                                // `streamAgentStateUpdates` already exhausted its 3x exponential-backoff retries.
                                consecutiveStreamFailures = 3
                            } else {
                                consecutiveStreamFailures += 1
                            }
                        }
                        if (!streamUnsupported && consecutiveStreamFailures < 3) {
                            try {
                                client.resetTransportConnectionPool(
                                    reason = "live_stream_error",
                                    force = false,
                                    includeStreaming = true,
                                    includeUnary = false,
                                )
                            } catch (cancelErr: CancellationException) {
                                throw cancelErr
                            } catch (_: Throwable) {
                            }
                            delay(minOf(4_000L, 600L * consecutiveStreamFailures))
                            continue
                        }
                    }

                    // Legacy host or fallback path: fast incremental delta polling ONLY while actively running
                    // (or periodic fallback when summary stream is unhealthy).
                    val currentSummary = conversationSyncStore.state.value.summaries.firstOrNull { it.cascadeId == cascadeId }
                    val isRunning = isConversationActivelyRunning(cascadeId)
                    val pollIntervalMs: Long? = if (isRunning) {
                        (ConnectionPowerPolicy.activeStreamingStepPollIntervalSeconds(
                            channel = channel,
                            isLowPowerMode = isLowPower,
                        ) * 1000.0).toLong()
                    } else {
                        ConnectionPowerPolicy.idleChatFallbackStepPollIntervalSeconds(
                            isStreamHealthy = conversationSyncStore.state.value.isStreamHealthy,
                            isLowPowerMode = isLowPower,
                        )?.let { (it * 1000.0).toLong() }
                    }

                    if (pollIntervalMs == null) {
                        // Idle chat with healthy summary push stream: stay quiescent until summary wakes or stream restarts
                        delay(3_000L)
                        continue
                    }

                    delay(pollIntervalMs)
                    if (!isActive) break
                    try {
                        val synced = syncStepsInternal(
                            cascadeId = cascadeId,
                            knownStepCount = currentSummary?.stepCount ?: 0,
                            isCloud = resolvedIsCloud,
                            instanceUuidOverride = targetUuid,
                            forceRefresh = false,
                            bypassIdleCache = true,
                            preferTailOnly = true,
                            selectAsActive = false,
                        )
                        consecutiveFallbackPollFailures = 0
                        if (synced.isNotEmpty()) {
                            // Once fallback polling succeeds (VPN/network stabilized), allow re-upgrading
                            // back to real-time StreamAgentStateUpdates on the next turn.
                            if (consecutiveStreamFailures >= 3) {
                                consecutiveStreamFailures = 0
                            }
                            _liveChatUpdates.tryEmit(
                                AgentStateLiveUpdate(
                                    cascadeId = cascadeId,
                                    steps = synced,
                                    totalLength = CascadeStep.coveredStepExtent(synced),
                                    runStatus = derivedTerminalRunStatus(synced),
                                    isSnapshotComplete = true,
                                )
                            )
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: AntigravityRpcError.Unauthorized) {
                        break
                    } catch (_: Throwable) {
                        consecutiveFallbackPollFailures += 1
                        if (isRelay && resolvedIsCloud && !client.shouldFallbackCloudToDesktopRelay()) {
                            // Keep retrying with bounded backoff while a turn is actively running so a single
                            // transient Direct Cloud hiccup never kills the live progress loop permanently.
                            if (!isConversationActivelyRunning(cascadeId) || consecutiveFallbackPollFailures >= 5) {
                                break
                            }
                            delay(minOf(10_000L, 1_500L * consecutiveFallbackPollFailures))
                            continue
                        }
                        // Back off cleanly on transient poll errors
                        delay(minOf(6_000L, 1_500L * consecutiveFallbackPollFailures))
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Never propagate background live-stream exceptions across Kotlin/Native boundaries.
            } finally {
                withContext(NonCancellable) {
                    val finalSteps = chatStore.state.value.stepsByCascadeId[cascadeId].orEmpty()
                    if (finalSteps.isNotEmpty() && finalSteps != lastPersistedSteps) {
                        val updatedSummary = conversationSyncStore.state.value.summaries
                            .firstOrNull { it.cascadeId == cascadeId }
                        runCatching {
                            chatStore.persistLiveStepsSnapshot(
                                cascadeId = cascadeId,
                                steps = finalSteps,
                                summaryUpdatedAtEpochMs = updatedSummary?.updatedAtEpochMs ?: currentTimeMillis(),
                            )
                        }
                    }
                }
            }
        }
    }

    private suspend fun performLiveTailCatchUp(
        client: AntigravityKmpRpcClient,
        cascadeId: String,
        isCloud: Boolean,
        targetUuid: String?,
        knownStepCount: Int,
    ): List<CascadeStep> {
        val existing = chatStore.confirmedServerSteps(cascadeId)
        val tailStart = when {
            isCloud -> null
            CascadeStep.hasContiguousStepRange(existing) -> 0
            else -> CascadeStep.sparseTailStart(existing, knownStepCount)
        }
        if (tailStart != null && !client.isBinaryProtobufStepsUnsupported(targetUuid) &&
            knownStepCount.toLong() - existing.last().stepIndex <= 24L
        ) {
            val baseIndex = existing.first().stepIndex
            val lastIndex = existing.last().stepIndex
            // Anchor 2 steps back (or back to the earliest non-terminal step) so both an optimistic
            // local USER_INPUT at the tail AND any earlier async/background IN_PROGRESS step are refreshed.
            val defaultAnchorPos = maxOf(0, existing.size - 2)
            val minBacktrackPos = maxOf(tailStart, existing.size - AntigravityKmpRpcClient.MAX_LIVE_NON_TERMINAL_BACKTRACK)
            val earliestNonTerminalPos = CascadeStep.earliestNonTerminalStepIndex(
                existing.subList(minBacktrackPos, existing.size),
            ).let { if (it < 0) -1 else minBacktrackPos + it }
            val anchorPos = if (earliestNonTerminalPos in minBacktrackPos until defaultAnchorPos) {
                earliestNonTerminalPos
            } else {
                defaultAnchorPos
            }
            val anchorIndex = existing[anchorPos].stepIndex
            val delta = try {
                client.fetchTrajectoryStepsProtobuf(
                    cascadeId = cascadeId,
                    startIndex = anchorIndex,
                    endIndex = maxOf(knownStepCount, lastIndex + 17),
                    instanceUuidOverride = targetUuid,
                    allowCrossHostFailover = false,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: AntigravityRpcError.Unauthorized) {
                throw e
            } catch (_: Throwable) {
                emptyList()
            }
            if (delta.isNotEmpty()) {
                val firstDelta = delta.first()
                val matchesAnchor = isWatchdogStepAnchorMatch(existing[anchorPos], firstDelta)
                val looksLikeFullUnfiltered = anchorIndex > 0 && (
                    (baseIndex == 0 &&
                        delta.size >= existing.size &&
                        isWatchdogStepAnchorMatch(existing[0], firstDelta) &&
                        (!matchesAnchor || delta.size > existing.size)) ||
                        (baseIndex > 0 &&
                            delta.size >= lastIndex + 1 &&
                            !matchesAnchor)
                    )
                if (looksLikeFullUnfiltered) {
                    return delta.mapIndexed { idx, step ->
                        if (step.stepIndex == idx) step else step.copy(stepIndex = idx)
                    }
                }
                val chronologyRegressed = delta.size >= 2 &&
                    anchorPos > 0 &&
                    existing[anchorPos - 1].createdAtEpochMs > 1_000_000_000_000L &&
                    delta[1].createdAtEpochMs > 1_000_000_000_000L &&
                    delta[1].createdAtEpochMs + 60_000L < existing[anchorPos - 1].createdAtEpochMs
                if (!chronologyRegressed && matchesAnchor) {
                    return CascadeStep.canonicalizeSteps(
                        ArrayList<CascadeStep>(anchorPos + delta.size).apply {
                            addAll(existing.subList(0, anchorPos))
                            addAll(delta)
                        }
                    )
                }
            }
        }
        val preserveTail = existing.isNotEmpty() || knownStepCount >= 100
        return syncStepsInternal(
            cascadeId = cascadeId,
            knownStepCount = knownStepCount,
            isCloud = isCloud,
            instanceUuidOverride = targetUuid,
            forceRefresh = !preserveTail,
            bypassIdleCache = true,
            preferTailOnly = preserveTail,
            selectAsActive = false,
        )
    }

    private fun isWatchdogStepAnchorMatch(cached: CascadeStep, remote: CascadeStep): Boolean {
        val typeMatches = cached.type == remote.type ||
            (cached.isGenericToolStep && remote.isGenericToolStep) ||
            (cached.type == CortexStepType.UNSPECIFIED && cached.rawTypeName != null && cached.rawTypeName == remote.rawTypeName)
        if (!typeMatches) return false
        if (cached.createdAtEpochMs > 1_000L && remote.createdAtEpochMs > 1_000L) {
            return kotlin.math.abs(cached.createdAtEpochMs - remote.createdAtEpochMs) <= 2_000L
        }
        return when (cached.type) {
            CortexStepType.USER_INPUT -> !cached.userInput.isNullOrBlank() && cached.userInput == remote.userInput
            CortexStepType.VIEW_FILE, CortexStepType.LIST_DIRECTORY, CortexStepType.VIEW_CONTENT_CHUNK ->
                !cached.viewFile?.fileUri.isNullOrBlank() && cached.viewFile?.fileUri == remote.viewFile?.fileUri
            CortexStepType.CODE_ACTION ->
                !cached.codeAction?.targetFileUri.isNullOrBlank() && cached.codeAction?.targetFileUri == remote.codeAction?.targetFileUri
            CortexStepType.RUN_COMMAND ->
                !cached.runCommand?.commandLine.isNullOrBlank() && cached.runCommand?.commandLine == remote.runCommand?.commandLine
            CortexStepType.SEARCH ->
                !cached.search?.query.isNullOrBlank() && cached.search?.query == remote.search?.query
            CortexStepType.TASK_BOUNDARY ->
                !cached.taskBoundary?.taskName.isNullOrBlank() && cached.taskBoundary?.taskName == remote.taskBoundary?.taskName
            CortexStepType.PLANNER_RESPONSE, CortexStepType.NOTIFY_USER -> {
                val cachedResp = cached.plannerResponse?.response.orEmpty()
                val remoteResp = remote.plannerResponse?.response.orEmpty()
                if (cachedResp.isNotEmpty()) {
                    remoteResp.startsWith(cachedResp.take(24))
                } else {
                    val cachedThinking = cached.plannerResponse?.thinking.orEmpty()
                    val remoteThinking = remote.plannerResponse?.thinking.orEmpty()
                    cachedThinking.isNotEmpty() && remoteThinking.startsWith(cachedThinking.take(24))
                }
            }
            else -> {
                val cachedSummary = cached.fallbackSummary?.trim().orEmpty()
                val remoteSummary = remote.fallbackSummary?.trim().orEmpty()
                cachedSummary.isNotEmpty() && cachedSummary == remoteSummary
            }
        }
    }

    private fun isTerminalRunStatusString(runStatus: String?): Boolean {
        val upper = runStatus?.uppercase().orEmpty()
        if (upper.isEmpty()) return false
        return upper.contains("IDLE") ||
            upper.contains("DONE") ||
            upper.contains("COMPLETED") ||
            upper.contains("ERROR") ||
            upper.contains("FAIL") ||
            upper.contains("CANCEL")
    }

    private fun derivedTerminalRunStatus(steps: List<CascadeStep>): String? =
        when (CascadeStep.latestTurnTerminalStatus(steps)) {
            CortexStepStatus.ERROR -> "CASCADE_RUN_STATUS_ERROR"
            CortexStepStatus.CANCELLED -> "CASCADE_RUN_STATUS_CANCELLED"
            CortexStepStatus.DONE -> "CASCADE_RUN_STATUS_IDLE"
            else -> null
        }

    private fun reconcileLiveRunStatusAndOptimisticWindow(
        cascadeId: String,
        steps: List<CascadeStep>,
        runStatus: String? = null,
        totalLengthHint: Int? = null,
        isCloudHint: Boolean = false,
        defaultProjectSlug: String = "",
        defaultWorkspaceUri: String = "",
        pendingWaitingSteps: List<CascadeStep> = emptyList(),
        hasWaitingStepsUpdate: Boolean = false,
    ): Boolean {
        val withinOptimistic = (optimisticSendActiveUntilMsByCascadeId.value[cascadeId] ?: 0L) > currentTimeMillis()
        val unconfirmedOptimisticIndices = chatStore.state.value.pendingOptimisticStepIndicesByCascadeId[cascadeId].orEmpty()
        val isRunning = conversationSyncStore.reconcileLiveRunStatus(
            cascadeId = cascadeId,
            steps = steps,
            runStatus = runStatus,
            totalLengthHint = totalLengthHint,
            isCloudHint = isCloudHint,
            defaultProjectSlug = defaultProjectSlug,
            defaultWorkspaceUri = defaultWorkspaceUri,
            withinOptimisticSendWindow = withinOptimistic,
            pendingWaitingSteps = pendingWaitingSteps,
            hasWaitingStepsUpdate = hasWaitingStepsUpdate,
            ignoringOptimisticStepIndices = unconfirmedOptimisticIndices,
        )
        val hasWaiting = CascadeStep.activeMainWaitingSteps(steps, unconfirmedOptimisticIndices).isNotEmpty() ||
            pendingWaitingSteps.any { it.isWaitingForUser }
        if (!isRunning || hasWaiting || CascadeStep.hasTerminalTurnOutcome(steps)) {
            optimisticSendActiveUntilMsByCascadeId.update { it - cascadeId }
        }
        return isRunning
    }

    public val activeLiveChatStreamCascadeId: String?
        get() = if (liveChatStreamJob?.isActive == true) liveChatStreamCascadeId else null

    /** True when another chat took over the live stream after [streamEpochAtSend], so a slow send must not take it back. */
    private fun didAnotherChatTakeStream(cascadeId: String, streamEpochAtSend: Long): Boolean {
        if (liveChatStreamEpoch.value == streamEpochAtSend) return false
        val streaming = activeLiveChatStreamCascadeId ?: return false
        return !AntigravityCloudDetector.matchesCascadeIdentifier(streaming, cascadeId)
    }

    private fun stopLiveChatStreamOnly() {
        liveChatStreamJob?.cancel()
        liveChatStreamJob = null
        lastChatFrame = null
        liveChatStreamCascadeId = null
        liveChatStreamIsCloud = false
        liveChatStreamInstanceUuidOverride = null
        suspendedLiveChatTarget = null
    }

    public fun trimHistorySubscription(cascadeId: String, keepFrom: Int) {
        if (liveChatStreamCascadeId != cascadeId || liveChatStreamJob?.isActive != true || liveChatStreamIsCloud) return
        scope.launch {
            if (liveChatStreamCascadeId != cascadeId || connectionStore.state.value.isNetworkingSuspended) return@launch
            try {
                connectionStore.activeClient()?.trimHistorySubscription(cascadeId, keepFrom)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: Exception) {
                connectionStore.recordDiagnosticEvent("history-trim-failed", error::class.simpleName ?: "unknown")
            }
        }
    }

    public fun stopLiveChatStream() {
        liveChatStreamEpoch.update { it + 1L }
        closeLiveChatStream()
    }

    private fun closeLiveChatStream() {
        val exitingCascadeId = liveChatStreamCascadeId
        stopLiveChatStreamOnly()
        if (exitingCascadeId != null) {
            cancelInFlightEarlierHistoryPages(cascadeId = exitingCascadeId)
        }
    }

    internal suspend fun stopAndJoinLiveChatStream() {
        val activeJob = liveChatStreamJob
        stopLiveChatStream()
        activeJob?.cancelAndJoin()
    }

    private fun hasTerminalTurnOutcomeAfterLastUser(steps: List<CascadeStep>): Boolean =
        CascadeStep.hasTerminalTurnOutcome(steps)

    private fun isConversationActivelyRunning(cascadeId: String): Boolean {
        val summary = conversationSyncStore.state.value.summaries.firstOrNull { it.cascadeId == cascadeId }
        val steps = chatStore.state.value.stepsByCascadeId[cascadeId].orEmpty()
        val terminalTurnStatus = CascadeStep.latestTurnTerminalStatus(steps)
        if (terminalTurnStatus == CortexStepStatus.ERROR || terminalTurnStatus == CortexStepStatus.CANCELLED) {
            return false
        }
        if (summary?.status == CortexStepStatus.ERROR ||
            summary?.status == CortexStepStatus.CANCELLED ||
            summary?.status == CortexStepStatus.WAITING ||
            summary?.status == CortexStepStatus.BLOCKED
        ) {
            return false
        }
        val nowMs = currentTimeMillis()
        val optimisticUntil = optimisticSendActiveUntilMsByCascadeId.value[cascadeId] ?: 0L
        val withinOptimistic = optimisticUntil > nowMs &&
            steps.none { it.isQueuedInOutbox } &&
            !chatStore.state.value.lastFailedSendByCascadeId.containsKey(cascadeId)
        val summarySettledIdle = summary?.status == CortexStepStatus.DONE ||
            summary?.status == CortexStepStatus.UNSPECIFIED
        val hasActiveTrailing = if (summarySettledIdle && !withinOptimistic) {
            CascadeStep.hasFreshActiveTrailingStep(steps, nowEpochMs = nowMs)
        } else {
            CascadeStep.hasActiveTrailingStep(steps)
        }
        if (hasActiveTrailing) {
            return true
        }
        if (hasTerminalTurnOutcomeAfterLastUser(steps)) {
            return false
        }
        if (summary?.status == CortexStepStatus.IN_PROGRESS) {
            return true
        }
        if (summary?.status == CortexStepStatus.PENDING && steps.none { it.isQueuedInOutbox }) {
            return true
        }
        return withinOptimistic
    }

    public fun isUnsentLocalNewConversation(cascadeId: String): Boolean {
        if (cascadeId.isBlank()) return true
        if (!chatStore.isUnsentLocalNewConversation(cascadeId)) return false
        val optimisticUntil = optimisticSendActiveUntilMsByCascadeId.value[cascadeId] ?: 0L
        if (optimisticUntil > currentTimeMillis()) return false
        val summary = conversationSyncStore.state.value.summaries.firstOrNull { it.cascadeId == cascadeId }
        if (summary != null && (
                summary.stepCount > 0 ||
                    summary.status == CortexStepStatus.IN_PROGRESS ||
                    summary.status == CortexStepStatus.PENDING ||
                    summary.status == CortexStepStatus.ERROR
                )
        ) {
            return false
        }
        return true
    }

    /**
     * [selectAsActive] marks [cascadeId] as the chat on screen. Reads the app asked for do that; reads
     * that KMP starts by itself must not, because the user may have opened another chat meanwhile.
     */
    private suspend fun syncStepsInternal(
        cascadeId: String,
        knownStepCount: Int,
        isCloud: Boolean,
        instanceUuidOverride: String?,
        forceRefresh: Boolean,
        bypassIdleCache: Boolean = forceRefresh,
        preferTailOnly: Boolean = true,
        allowFullHistory: Boolean = false,
        showLatestSyncIndicator: Boolean = false,
        selectAsActive: Boolean = true,
    ): List<CascadeStep> {
        var hasStoreTakenOver = false
        return try {
            syncStepsMarkingChat(
                cascadeId = cascadeId,
                knownStepCount = knownStepCount,
                isCloud = isCloud,
                instanceUuidOverride = instanceUuidOverride,
                forceRefresh = forceRefresh,
                bypassIdleCache = bypassIdleCache,
                preferTailOnly = preferTailOnly,
                allowFullHistory = allowFullHistory,
                showLatestSyncIndicator = showLatestSyncIndicator,
                selectAsActive = selectAsActive,
                onStoreRead = { hasStoreTakenOver = true },
            )
        } catch (e: CancellationException) {
            // The store clears the marks of the reads it runs. Cancelled before that, nobody else would.
            if (!hasStoreTakenOver) chatStore.clearLoadingStateUnlessReading(cascadeId)
            throw e
        }
    }

    private suspend fun syncStepsMarkingChat(
        cascadeId: String,
        knownStepCount: Int,
        isCloud: Boolean,
        instanceUuidOverride: String?,
        forceRefresh: Boolean,
        bypassIdleCache: Boolean,
        preferTailOnly: Boolean,
        allowFullHistory: Boolean,
        showLatestSyncIndicator: Boolean,
        selectAsActive: Boolean,
        onStoreRead: () -> Unit,
    ): List<CascadeStep> {
        if (selectAsActive) {
            chatStore.setActiveCascade(cascadeId, markSyncingLatest = showLatestSyncIndicator)
        } else if (showLatestSyncIndicator) {
            chatStore.setSyncingLatestSteps(cascadeId, true)
        }
        if (cascadeId.isBlank() || isOptimisticLocalDraftId(cascadeId)) {
            chatStore.clearLoadingState(cascadeId)
            return chatStore.state.value.stepsByCascadeId[cascadeId].orEmpty()
        }
        val client = connectionStore.activeClient()
        if (client == null) {
            val conn = connectionStore.state.value
            val cached = chatStore.loadCachedSteps(cascadeId)
            if (cached.isNotEmpty()) {
                conversationSyncStore.applyHydratedStepsMetadata(
                    host = conn.activeHost,
                    cascadeId = cascadeId,
                    steps = cached,
                    persist = false,
                )
                val stillConnectingForUnanswered = conn.isConnecting &&
                    CascadeStep.hasUnansweredLatestUserTurn(cached)
                chatStore.setLoadingSteps(cascadeId, stillConnectingForUnanswered)
                if (!conn.isConnecting) {
                    chatStore.setSyncingLatestSteps(cascadeId, false)
                }
                return cached
            }
            if (conn.isConnecting) {
                chatStore.setLoadingSteps(cascadeId, true)
                return emptyList()
            }
            if (conn.hasPairedBackend) {
                val summary = routingSummary(cascadeId)
                val isBrandNewEmpty = cascadeId !in workerRoutes.value && (cascadeId.startsWith("cascade-new-") ||
                    (summary != null && summary.stepCount == 0 && summary.needsTitleHydration))
                if (!isBrandNewEmpty) {
                    val offlineMsg = when {
                        !conn.isDeviceNetworkReachable ->
                            "No internet connection and this conversation has not been cached on this device yet."
                        isCloud ->
                            "All paired Antigravity Desktop hosts are currently offline and this conversation has not been cached on this device yet."
                        else -> {
                            val hostLabel = summary?.originHostName ?: conn.activeHost?.hostname ?: "Antigravity Desktop"
                            "$hostLabel is currently offline and this conversation has not been cached on this device yet."
                        }
                    }
                    chatStore.clearLoadingState(cascadeId)
                    chatStore.setStepLoadErrorFor(cascadeId, offlineMsg)
                    throw AntigravityRpcError.HttpError(503, offlineMsg)
                }
            }
            chatStore.clearLoadingState(cascadeId)
            return emptyList()
        }
        val summary = routingSummary(cascadeId)
        val isDefiniteLocalFileSummary = summary != null &&
            !summary.isCloud &&
            summary.workspaceUri.startsWith("file://") &&
            !AntigravityCloudDetector.isPlaygroundScratchUri(summary.workspaceUri)
        val resolvedCloud = !isDefiniteLocalFileSummary && (isCloud || isSummaryCloudRuntime(cascadeId, summary))
        if (!resolvedCloud && summary != null) {
            var connNow = connectionStore.state.value
            if (connNow.hasPairedBackend && !isSummaryHostReachable(summary, connNow)) {
                val cached = chatStore.loadCachedSteps(cascadeId)
                if (cached.isNotEmpty() && !forceRefresh) {
                    conversationSyncStore.applyHydratedStepsMetadata(
                        host = connNow.activeHost,
                        cascadeId = cascadeId,
                        steps = cached,
                        persist = false,
                    )
                    chatStore.clearLoadingState(cascadeId)
                    chatStore.setStepLoadErrorFor(cascadeId, null)
                    return cached
                }
                // Before short-circuiting a locally cached "offline" peer Mac on Cloud Relay,
                // run a lightweight `ListInstances` probe (throttled when automatic, immediate on explicit retry)
                // so a recently woken/reconnected Mac heals seamlessly instead of staying trapped offline.
                if (client.channel == RemoteConnectionChannel.CLOUD_RELAY &&
                    connNow.isDeviceNetworkReachable &&
                    !isVerificationMode
                ) {
                    runCatching {
                        refreshAvailableRelayHostsIfStale(
                            minIntervalMs = if (forceRefresh) 0L else OFFLINE_HOST_RECHECK_MIN_INTERVAL_MS,
                            verifyEndToEnd = false,
                        )
                    }.onFailure { err ->
                        if (err is CancellationException) throw err
                    }
                    connNow = connectionStore.state.value
                }
                if (!isSummaryHostReachable(summary, connNow)) {
                    if (cached.isNotEmpty()) {
                        conversationSyncStore.applyHydratedStepsMetadata(
                            host = connNow.activeHost,
                            cascadeId = cascadeId,
                            steps = cached,
                            persist = false,
                        )
                        chatStore.clearLoadingState(cascadeId)
                        chatStore.setStepLoadErrorFor(cascadeId, null)
                        return cached
                    }
                    val isBrandNewEmpty = cascadeId !in workerRoutes.value && (cascadeId.startsWith("cascade-new-") ||
                        (summary.stepCount == 0 && summary.needsTitleHydration))
                    if (!isBrandNewEmpty) {
                        val offlineMsg = if (!connNow.isDeviceNetworkReachable) {
                            "No internet connection and this conversation has not been cached on this device yet."
                        } else {
                            val hostLabel = summary.originHostName?.takeIf { it.isNotBlank() }
                                ?: connNow.activeHost?.hostname
                                ?: "Antigravity Desktop"
                            "$hostLabel is currently offline and this conversation has not been cached on this device yet."
                        }
                        chatStore.clearLoadingState(cascadeId)
                        chatStore.setStepLoadErrorFor(cascadeId, offlineMsg)
                        throw AntigravityRpcError.HttpError(503, offlineMsg)
                    }
                    chatStore.clearLoadingState(cascadeId)
                    return emptyList()
                }
            }
        }
        if (resolvedCloud) {
            knownCloudCascadeIds.update {
                it + cascadeId + AntigravityCloudDetector.bareCascadeIdentifier(cascadeId)
            }
            if (client.channel == RemoteConnectionChannel.CLOUD_RELAY) {
                client.seedRelayState(cloudConversationIds = listOf(cascadeId))
            }
        }
        val allProjects = (workspaceStore.state.value.projects + conversationSyncStore.state.value.projects)
            .distinctBy { it.id }
        val selectedProjId = workspaceStore.state.value.selectedProjectId
        val fallbackProj = if (AntigravityCloudDetector.isNoProjectSlug(selectedProjId)) {
            null
        } else {
            allProjects.firstOrNull { !it.isNoProject && (it.id == selectedProjId || it.name == selectedProjId) }
                ?: allProjects.firstOrNull { !it.isNoProject && (it.runtime == ProjectRuntimeTarget.CLOUD) == resolvedCloud }
        }
        val sentRuntime = if (summary == null) conversationSyncStore.sentConversationRuntime(cascadeId) else null
        val fallbackProjectSlug = summary?.projectSlug
            ?: sentRuntime?.projectSlug?.takeIf { it.isNotBlank() }
            ?: fallbackProj?.id.orEmpty()
        val fallbackWorkspaceUri = summary?.workspaceUri
            ?: sentRuntime?.workspaceUri?.takeIf { it.isNotBlank() }
            ?: fallbackProj?.workspaceUri.orEmpty()

        val resolvedTargetUuid = if (resolvedCloud) {
            instanceUuidOverride
        } else {
            resolveLiveRelayTargetUuid(
                rawUuid = instanceUuidOverride ?: summary?.originInstanceUuid,
                hintHostName = summary?.originHostName,
                conn = connectionStore.state.value,
            )
        }
        val effectiveKnownCount = maxOf(knownStepCount, summary?.stepCount ?: 0)
        val cachedStepsBeforeSync = chatStore.confirmedServerSteps(cascadeId)
        val cachedExtentBeforeSync = CascadeStep.coveredStepExtent(cachedStepsBeforeSync)
        val effectiveKnownFloor = maxOf(effectiveKnownCount, cachedExtentBeforeSync)
        val stepCountKnowledge = when {
            effectiveKnownFloor > 0 -> StepCountKnowledge.KNOWN_POSITIVE
            cascadeId !in workerRoutes.value && summary != null &&
                summary.stepCount == 0 &&
                !conversationSyncStore.state.value.hasIncompleteSummarySync &&
                cachedStepsBeforeSync.isEmpty() -> StepCountKnowledge.EXPLICITLY_EMPTY
            else -> StepCountKnowledge.UNKNOWN
        }
        client.isHostCircuitOpenCheck = { target -> isHostCircuitOpenForTarget(target) }
        val openCtx = chatOpenTimeline.currentOpenContext(cascadeId)
        fun newBudget() = OperationDeadlineBudget(
            kind = OperationDeadlineKind.CHAT_FIRST_OPEN,
            totalBudgetMs = firstOpenBudgetTotalMsOverrideForTesting
                ?: OperationDeadlineKind.CHAT_FIRST_OPEN.defaultTotalBudgetMs,
            uxHintAfterMs = firstOpenUxHintAfterMsOverrideForTesting
                ?: OperationDeadlineKind.CHAT_FIRST_OPEN.defaultUxHintAfterMs,
            clockMs = deadlineClockMs,
        )
        val firstOpenBudget = when {
            allowFullHistory -> null
            openCtx == null || cachedStepsBeforeSync.isNotEmpty() -> newBudget()
            else -> firstPageDeadline.acquire(
                selection = openCtx.selectionGeneration,
                host = resolvedTargetUuid,
                generation = connectionStore.heartbeatArbiter.currentGeneration,
                retry = showLatestSyncIndicator || (selectAsActive && forceRefresh),
                create = ::newBudget,
            )
        }
        if (firstOpenBudget?.isExhausted() == true && !selectAsActive) {
            // Do not erase the failed-read card or restart its spinner for a watchdog tick.
            throw AntigravityRpcError.HttpError(504, "Client timeout: first page deadline exhausted")
        }
        val uxHintDelayMs = firstOpenBudget?.uxHintAfterMs
        val slowHintJob: Job? = if (uxHintDelayMs != null && uxHintDelayMs > 0L) {
            scope.launch {
                try {
                    delay(uxHintDelayMs)
                    val hasReadableNow = chatStore.state.value.stepsByCascadeId[cascadeId].orEmpty()
                        .any { it.hasReadableConversationText }
                    if (!hasReadableNow) recordChatOpenStage(cascadeId, "budgetHint")
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    // Best-effort: it only writes down that the first page came late.
                }
            }
        } else {
            null
        }
        val shouldPreemptTargetPreload = resolvedCloud || effectiveKnownFloor >= 50
        activeForegroundSyncCount.update { it + 1 }
        return try {
            val preemptedTarget = preemptNonTargetPreloads(
                keepCascadeId = if (shouldPreemptTargetPreload) null else cascadeId,
                targetCascadeId = cascadeId,
            )
            var latestPageRunStatus: String? = null
            var latestPageTotalLength: Int? = null
            var lastEmittedPartialSteps: List<CascadeStep>? = null
            var didEmitPartial = false
            recordChatOpenStage(cascadeId, "sync")
            val isWithinOptimisticSendWindow = (optimisticSendActiveUntilMsByCascadeId.value[cascadeId] ?: 0L) > currentTimeMillis()
            onStoreRead()
            val steps = chatStore.syncSteps(
                client = client,
                cascadeId = cascadeId,
                knownStepCount = effectiveKnownCount,
                isCloud = resolvedCloud,
                instanceUuidOverride = resolvedTargetUuid,
                summaryStatus = summary?.status,
                summaryUpdatedAtEpochMs = summary?.updatedAtEpochMs ?: 0L,
                forceRefresh = forceRefresh,
                bypassIdleCache = bypassIdleCache || forceRefresh || preemptedTarget,
                hasIncompleteSummarySync = conversationSyncStore.state.value.hasIncompleteSummarySync,
                preferTailOnly = preferTailOnly,
                allowFullHistory = allowFullHistory,
                showLatestSyncIndicator = showLatestSyncIndicator,
                preserveEmptyLoadError = !selectAsActive && !forceRefresh && !showLatestSyncIndicator,
                isWithinOptimisticSendWindow = isWithinOptimisticSendWindow,
                suppressTransientTimeoutBanner = conversationSyncStore.state.value.isStreamHealthy,
                deadlineBudget = firstOpenBudget,
                stepCountKnowledge = stepCountKnowledge,
                parentOpId = openCtx?.openId,
                selectionGeneration = openCtx?.selectionGeneration,
                deferNonCriticalWireRepair = !allowFullHistory,
                onDeferredRepairCandidates = { candidates, syncGen ->
                    scheduleDeferredWireRepair(
                        client = client,
                        cascadeId = cascadeId,
                        candidateSteps = candidates,
                        expectedGeneration = syncGen,
                        targetUuid = resolvedTargetUuid,
                        isCloud = resolvedCloud,
                        fallbackProjectSlug = fallbackProjectSlug,
                        fallbackWorkspaceUri = fallbackWorkspaceUri,
                    )
                },
                onOpenStage = { stage, source, sharedTaskId ->
                    recordChatOpenStageDetails(cascadeId, stage, source = source, sharedTaskId = sharedTaskId)
                },
                onPartialSteps = { partial ->
                    if (partial.isNotEmpty() && partial != lastEmittedPartialSteps) {
                        didEmitPartial = true
                        recordChatOpenStage(cascadeId, "partial")
                        lastEmittedPartialSteps = partial
                        val effectiveRun = derivedTerminalRunStatus(partial) ?: latestPageRunStatus
                        val effectiveTotal = maxOf(
                            effectiveKnownCount,
                            maxOf(CascadeStep.coveredStepExtent(partial), latestPageTotalLength ?: 0),
                        )
                        reconcileLiveRunStatusAndOptimisticWindow(
                            cascadeId = cascadeId,
                            steps = partial,
                            runStatus = effectiveRun,
                            totalLengthHint = effectiveTotal,
                            isCloudHint = resolvedCloud,
                            defaultProjectSlug = fallbackProjectSlug,
                            defaultWorkspaceUri = fallbackWorkspaceUri,
                        )
                        _liveChatUpdates.tryEmit(
                            AgentStateLiveUpdate(
                                cascadeId = cascadeId,
                                steps = partial,
                                totalLength = effectiveTotal,
                                runStatus = effectiveRun,
                                isSnapshotComplete = false,
                            )
                        )
                    }
                },
                onPartialStatus = { pageStatus, pageTotal ->
                    latestPageTotalLength = pageTotal ?: latestPageTotalLength
                    val mappedRun = when (pageStatus) {
                        CortexStepStatus.IN_PROGRESS, CortexStepStatus.PENDING -> "CASCADE_RUN_STATUS_RUNNING"
                        CortexStepStatus.WAITING, CortexStepStatus.BLOCKED -> "CASCADE_RUN_STATUS_WAITING"
                        CortexStepStatus.CANCELLED -> "CASCADE_RUN_STATUS_CANCELLED"
                        CortexStepStatus.ERROR -> "CASCADE_RUN_STATUS_ERROR"
                        CortexStepStatus.DONE -> "CASCADE_RUN_STATUS_IDLE"
                        else -> null
                    }
                    if (mappedRun != null) {
                        latestPageRunStatus = mappedRun
                    }
                    if (mappedRun != null || pageTotal != null) {
                        val existingPartial = chatStore.state.value.stepsByCascadeId[cascadeId].orEmpty()
                        reconcileLiveRunStatusAndOptimisticWindow(
                            cascadeId = cascadeId,
                            steps = existingPartial,
                            runStatus = mappedRun,
                            totalLengthHint = pageTotal,
                            isCloudHint = resolvedCloud,
                            defaultProjectSlug = fallbackProjectSlug,
                            defaultWorkspaceUri = fallbackWorkspaceUri,
                        )
                        if (mappedRun != null) {
                            _liveChatUpdates.tryEmit(
                                AgentStateLiveUpdate(
                                    cascadeId = cascadeId,
                                    steps = existingPartial,
                                    totalLength = maxOf(
                                        effectiveKnownCount,
                                        maxOf(CascadeStep.coveredStepExtent(existingPartial), pageTotal ?: 0),
                                    ),
                                    runStatus = mappedRun,
                                    isSnapshotComplete = false,
                                )
                            )
                        }
                    }
                },
            )
            if (steps.isNotEmpty() && !didEmitPartial && cachedStepsBeforeSync.isEmpty()) {
                recordChatOpenStage(cascadeId, "partialMissed")
            }
            recordChatOpenStage(cascadeId, "merged")
            val syncCompleteness = evaluateChatTimelineCompleteness(cascadeId)
            if (syncCompleteness.isRemoteCaughtUp) {
                recordChatOpenStage(cascadeId, ChatOpenTimeline.STAGE_REMOTE_CONFIRMED_CAUGHT_UP)
            }
            lastBackendActivityAtMs = currentTimeMillis()
            if (steps.isNotEmpty() || latestPageRunStatus != null) {
                reconcileLiveRunStatusAndOptimisticWindow(
                    cascadeId = cascadeId,
                    steps = steps,
                    runStatus = derivedTerminalRunStatus(steps) ?: latestPageRunStatus,
                    totalLengthHint = latestPageTotalLength,
                    isCloudHint = resolvedCloud,
                    defaultProjectSlug = fallbackProjectSlug,
                    defaultWorkspaceUri = fallbackWorkspaceUri,
                )
            }
            conversationSyncStore.applyHydratedStepsMetadata(
                host = connectionStore.state.value.activeHost,
                cascadeId = cascadeId,
                steps = steps,
                persist = true,
                isCloudHint = resolvedCloud,
                defaultProjectSlug = fallbackProjectSlug,
                defaultWorkspaceUri = fallbackWorkspaceUri,
            )
            if (steps.isNotEmpty() && firstOpenBudget != null) firstPageDeadline.complete(firstOpenBudget)
            recordChatOpenStage(cascadeId, "latestSynced")
            steps
        } catch (e: CancellationException) {
            recordChatOpenStage(cascadeId, "cancelled")
            throw e
        } catch (e: Throwable) {
            if (firstOpenBudget?.isExhausted() == true) {
                recordChatOpenStage(cascadeId, "budgetExpired")
            } else {
                recordChatOpenStage(cascadeId, "error")
            }
            if (e is AntigravityRpcError.Unauthorized &&
                connectionStore.state.value.activeHost?.channel == RemoteConnectionChannel.CLOUD_RELAY
            ) {
                connectionStore.markAllChannelHostsOffline(error = e)
            } else if (!resolvedCloud) {
                val targetUuid = instanceUuidOverride ?: summary?.originInstanceUuid
                if (CascadeChatDomainStore.isLocalHostOfflineSyncError(e)) {
                    val connSnapshot = connectionStore.state.value
                    val resolvedTargetUuid = targetUuid?.takeIf { it.isNotBlank() } ?: connSnapshot.activeHost?.instanceId
                    val stillKnownLive = connSnapshot.activeHost?.channel == RemoteConnectionChannel.CLOUD_RELAY &&
                        !resolvedTargetUuid.isNullOrBlank() &&
                        client.isRelayInstanceKnownLive(resolvedTargetUuid)
                    if (stillKnownLive) {
                        // A stream-drop or unconfirmed local sync error on a known-live Relay host must NOT
                        // immediately poison cachedRelayInstances or flip the UI Offline; confirm via debounced probe.
                        handleSummaryStreamError(e)
                    } else {
                        if (!targetUuid.isNullOrBlank()) {
                            client.markRelayInstancesDisconnected(setOf(targetUuid))
                        }
                        connectionStore.markInstanceOffline(
                            instanceUuid = targetUuid,
                            errorMessage = ProtocolCompatibilityEngine.formatUserFacingRpcError(e),
                        )
                        wakeOfflineRecoveryLoopIfNeeded()
                    }
                } else if (connectionStore.state.value.activeHost?.channel == RemoteConnectionChannel.DIRECT_HOST &&
                    ConnectionDomainStore.isBackendOfflineError(e) &&
                    !OperationDeadlineBudget.isTimeoutLikeError(e)
                ) {
                    // Never mark a host offline directly on operation deadline/timeout (P0-2 invariant);
                    // only explicit connection-refused/reset/offline errors flip Direct LAN offline.
                    connectionStore.markAllChannelHostsOffline(error = e)
                    wakeOfflineRecoveryLoopIfNeeded()
                }
            }
            throw e
        } finally {
            slowHintJob?.cancel()
            firstOpenBudget?.let { _lastFirstOpenDeadlineTelemetry.value = it.telemetrySnapshot() }
            activeForegroundSyncCount.update { (it - 1).coerceAtLeast(0) }
        }
    }

    /**
     * Background-safe step preloader exported to both Android and iOS (SKIE).
     * Never mutates `activeCascadeId`, `isLoadingSteps`, or `stepLoadErrorText`.
     */
    @Throws(Throwable::class)
    public suspend fun preloadSteps(
        cascadeId: String,
        knownStepCount: Int = 0,
        isCloud: Boolean = false,
        instanceUuidOverride: String? = null,
        requireRemoteRefresh: Boolean = false,
    ): List<CascadeStep> = withContext(workDispatcher) {
        val client = connectionStore.activeClient()
            ?: return@withContext chatStore.loadCachedSteps(cascadeId)
        if (!requireRemoteRefresh && activeInteractiveRequestCount.value > 0) {
            return@withContext chatStore.loadCachedSteps(cascadeId)
        }
        val budget = currentNetworkBudget()
        if (!requireRemoteRefresh && (!budget.allowBackgroundPreload || client.isWeakNetworkLink())) {
            // Pause background silent preloads during weak-network/high-RTT VPN congestion
            // so 100% of tunnel bandwidth remains reserved for active chat and message sends.
            return@withContext chatStore.loadCachedSteps(cascadeId)
        }
        val preloadWindow = client.networkQualityTracker.effectiveStepWindow(
            requestedSteps = budget.completedUnreadPreloadSteps.coerceAtLeast(15),
            budget = budget,
            isPreload = true,
        )
        val steps = if (!isCloud && preloadWindow > 0 && knownStepCount > preloadWindow) {
            val startIdx = (knownStepCount - preloadWindow).coerceAtLeast(0)
            val preloadDescriptor = ScheduledTaskDescriptor(
                intent = SchedulerTaskIntent.RUNNING_INCREMENTAL_PRELOAD,
                rpcMethod = "StreamAgentStateUpdates",
                hostKey = activeSchedulerHostKey(instanceUuidOverride),
                cascadeId = cascadeId,
                consumer = "ios-background-preloader",
                estimatedBytes = preloadWindow.toLong() * client.networkQualityTracker.currentEwmaBytesPerStep(cascadeId),
                generation = hostSyncHealthTracker.currentGeneration(activeSchedulerHostKey(instanceUuidOverride)),
            )
            val tailSlice = try {
                taskScheduler.execute(preloadDescriptor) {
                    client.fetchBoundedHistoryPage(
                        cascadeId = cascadeId,
                        startIndex = startIdx,
                        endIndexExclusive = knownStepCount,
                        knownStepCount = knownStepCount,
                        isCloud = false,
                        instanceUuidOverride = instanceUuidOverride,
                        isSpeculativePreload = true,
                        priority = ReadRequestPriority.P3_PRELOAD,
                    )
                }
            } catch (_: SchedulerRejectedException) {
                return@withContext chatStore.loadCachedSteps(cascadeId)
            }
            if (tailSlice.isNotEmpty()) {
                chatStore.applyLiveSteps(
                    cascadeId = cascadeId,
                    steps = tailSlice,
                    keepLoadingWhileBackfillingOlder = false,
                    totalLengthHint = maxOf(knownStepCount, CascadeStep.coveredStepExtent(tailSlice)),
                    isSnapshotComplete = startIdx == 0,
                )
            }
            tailSlice
        } else {
            chatStore.preloadSteps(
                client = client,
                cascadeId = cascadeId,
                knownStepCount = knownStepCount,
                isCloud = isCloud,
                instanceUuidOverride = instanceUuidOverride,
                requireRemoteRefresh = requireRemoteRefresh,
            )
        }
        conversationSyncStore.applyHydratedStepsMetadata(
            host = connectionStore.state.value.activeHost,
            cascadeId = cascadeId,
            steps = steps,
            persist = autoPreloadConversations,
        )
        steps
    }

    /**
     * Aligned 1:1 with Antigravity Web Remote Control: sidebar, search, and chat header titles
     * never render a per-row `"Loading..."` spinner when a summary lacks a server title.
     * Untitled server conversations immediately display `"Untitled conversation"` and upgrade
     * silently whenever a summary push, foreground open, or background preload resolves a title.
     */
    public fun isSummaryTitleLoading(summary: CascadeSummary): Boolean = false

    /**
     * Returns the user-facing display title for [summary], replacing placeholder `"New Conversation"`
     * on unloaded server conversations immediately with `"Untitled conversation"` (matching
     * Antigravity Web), and naming what this phone created in the language of the app.
     */
    public fun displayTitleForSummary(summary: CascadeSummary): String {
        val language = settingsStore.state.value.appearance.language
        if (summary.cascadeId.startsWith("cascade-new-")) {
            return shownTitle(summary.title.ifBlank { CascadeSummaryTitleResolver.PLACEHOLDER_TITLE }, language)
        }
        if (summary.needsTitleHydration) {
            return CascadeSummaryTitleResolver.UNTITLED_FALLBACK
        }
        return shownTitle(summary.title, language)
    }

    /**
     * Enqueues a visible conversation at the front of the background preload queue so scrolling
     * through long project lists silently hydrates titles and caches lightweight steps.
     */
    public fun prioritizeConversationPreload(cascadeId: String) {
        prioritizeConversationPreloads(listOf(cascadeId))
    }

    /**
     * Batches visible conversation preload requests (e.g. from drawer scroll-idle coalescing)
     * into a single scheduling pass instead of repeating full summary scans per visible row.
     */
    public fun prioritizeConversationPreloads(cascadeIds: List<String>) {
        if (!autoPreloadConversations || isVerificationMode || cascadeIds.isEmpty()) return
        val candidateIds = buildList(cascadeIds.size) {
            val seen = HashSet<String>(cascadeIds.size)
            for (cid in cascadeIds) {
                if (cid.isNotBlank() && !cid.startsWith("cascade-new-") && seen.add(cid)) {
                    add(cid)
                }
            }
        }
        if (candidateIds.isEmpty()) return

        val conn = connectionStore.state.value
        val sync = conversationSyncStore.state.value
        val targetSet = candidateIds.toHashSet()
        val summaryById = HashMap<String, CascadeSummary>(targetSet.size)
        for (summary in sync.summaries) {
            if (summary.cascadeId in targetSet) {
                summaryById[summary.cascadeId] = summary
                if (summaryById.size == targetSet.size) break
            }
        }
        if (summaryById.isEmpty()) return

        val isCloudRelay = conn.activeHost?.channel == RemoteConnectionChannel.CLOUD_RELAY
        val syncBudget = when {
            conn.isNetworkConstrained -> NetworkQualityBudget.forTier(NetworkQualityTier.WEAK)
            conn.isNetworkExpensive || conn.isNetworkExpensiveOrConstrained -> NetworkQualityBudget.forTier(NetworkQualityTier.CELLULAR_5G)
            else -> NetworkQualityBudget.forTier(NetworkQualityTier.NORMAL_WIFI)
        }
        val canWarmRelayLocalSteps = !powerStateProvider.isLowPowerModeEnabled &&
            !conn.isNetworkExpensiveOrConstrained
        val activeUuid = conn.activeHost?.instanceId
        val stepsById = chatStore.state.value.stepsByCascadeId
        val eligibleIds = buildList(candidateIds.size) {
            for (cascadeId in candidateIds) {
                val summary = summaryById[cascadeId] ?: continue
                if (isCloudRelay) {
                    if (isSummaryCloud(summary) || !isSummaryHostReachable(summary, conn)) continue
                    if (!syncBudget.allowBackgroundPreload && summary.stepCount > MAX_CLOUD_RELAY_PRELOAD_STEP_COUNT) continue
                    val isActiveHostLocal = summary.originInstanceUuid == null || summary.originInstanceUuid == activeUuid
                    if (!canWarmRelayLocalSteps && (!summary.needsTitleHydration || !isActiveHostLocal)) continue
                }
                val existingSteps = stepsById[cascadeId].orEmpty()
                val hasUpToDateCachedSteps = existingSteps.isNotEmpty() &&
                    (summary.stepCount <= 0 || CascadeStep.coveredStepExtent(existingSteps) >= summary.stepCount)
                if ((!summary.needsTitleHydration || cascadeId in sync.settledEmptyTitleCascadeIds) && hasUpToDateCachedSteps) continue
                add(cascadeId)
            }
        }
        if (eligibleIds.isEmpty()) return
        scheduleConversationPreload(priorityCascadeIds = eligibleIds)
    }

    private fun scheduleDeferredConversationPreload(
        untilMs: Long,
        priorityCascadeIds: List<String>,
        expectedGeneration: Long,
    ) {
        if (priorityCascadeIds.isNotEmpty()) {
            deferredPreloadPriorityIds.update { prev ->
                (priorityCascadeIds + prev).filter { it.isNotBlank() }.distinct().take(16)
            }
        }
        val delayMs = (untilMs - currentTimeMillis() + 50L).coerceIn(1L, 60_000L)
        deferredPreloadScheduleJob?.cancel()
        deferredPreloadScheduleJob = scope.launch(workDispatcher) {
            try {
                delay(delayMs)
                if (hostSwitchGeneration != expectedGeneration) return@launch
                if (connectionStore.state.value.isNetworkingSuspended) return@launch
                val pending = deferredPreloadPriorityIds.getAndUpdate { emptyList() }
                scheduleConversationPreload(priorityCascadeIds = pending)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Best-effort deferred preload scheduling.
            }
        }
    }

    /**
     * Schedules priority-ordered, resource-aware background smart preloading (P1–P5):
     * - P1: WAITING / PENDING_APPROVAL, COMPLETED + UNREAD, FAILED + UNREAD
     * - P2: RUNNING (summary-coalesced bounded refresh rate-limited by tier interval, no live streams)
     * - P3: Visible sidebar rows (`priorityCascadeIds`) and unresolved titles in expanded projects
     * - P4: Recent read conversations when network & device are idle
     * - P5: Archived conversations (skipped)
     *
     * Large chats are no longer blanket-skipped by `stepCount > 120`; instead they preload a
     * strictly bounded recent tail governed by per-preload and per-minute byte budgets.
     */
    public fun scheduleConversationPreload(priorityCascadeIds: List<String> = emptyList()) {
        if (!autoPreloadConversations || isVerificationMode || !ConnectionPowerPolicy.enableSpeculativePreload) return
        val conn = connectionStore.state.value
        if (!conn.isConnected || conn.isNetworkingSuspended || !conn.isDeviceNetworkReachable) return
        if (powerStateProvider.isLowPowerModeEnabled ||
            powerStateProvider.isThermalThrottled ||
            powerStateProvider.isMemoryUnderPressure ||
            uiBusyForPreload.value
        ) {
            return
        }

        val isCloudRelay = conn.activeHost?.channel == RemoteConnectionChannel.CLOUD_RELAY
        val activeHostUuid = conn.activeHost?.instanceId
        val syncBudget = when {
            conn.isNetworkConstrained -> NetworkQualityBudget.forTier(NetworkQualityTier.WEAK)
            conn.isNetworkExpensive || conn.isNetworkExpensiveOrConstrained -> NetworkQualityBudget.forTier(NetworkQualityTier.CELLULAR_5G)
            else -> NetworkQualityBudget.forTier(NetworkQualityTier.NORMAL_WIFI)
        }
        if (!syncBudget.allowBackgroundPreload) return

        val nowMs = currentTimeMillis()
        val quietUntilMs = maxOf(coldStartSettlingUntilMs, recoveryPreloadQuietUntilMs)
        if (nowMs < quietUntilMs) {
            scheduleDeferredConversationPreload(
                untilMs = quietUntilMs,
                priorityCascadeIds = priorityCascadeIds,
                expectedGeneration = hostSwitchGeneration,
            )
            return
        }
        deferredPreloadScheduleJob?.cancel()
        deferredPreloadScheduleJob = null
        val drainedDeferredIds = deferredPreloadPriorityIds.getAndUpdate { emptyList() }
        val effectivePriorityIds = if (drainedDeferredIds.isEmpty()) {
            priorityCascadeIds
        } else {
            (priorityCascadeIds + drainedDeferredIds).filter { it.isNotBlank() }.distinct()
        }
        val priorityCascadeIds = effectivePriorityIds

        val maxHydrateCount = if (isCloudRelay) syncBudget.maxPreloadCandidates.coerceAtMost(4) else MAX_BACKGROUND_HYDRATE_COUNT
        val maxCandidateCount = if (isCloudRelay) syncBudget.maxPreloadCandidates else maxOf(syncBudget.maxPreloadCandidates, MAX_RECENT_STEP_PRELOAD_COUNT)
        val collapsedIds = workspaceStore.state.value.collapsedProjectIds
        val sync = conversationSyncStore.state.value
        val existingStepsById = chatStore.state.value.stepsByCascadeId

        fun isRelayPreloadEligible(s: CascadeSummary): Boolean {
            if (s.isArchived) return false
            if (!isCloudRelay) return isSummaryHostReachable(s, conn)
            // Never open speculative background Cloud streams (`StreamAgentStateUpdates`): Cloud
            // conversations hydrate directly via 1-hop `aicode.clients6.google.com/GetConversation`
            // even when all paired Desktop Macs are offline.
            if (isSummaryCloud(s) || !isSummaryHostReachable(s, conn)) return false
            if (syncBudget.allowBackgroundPreload) return true
            if (!s.needsTitleHydration) return false
            return s.originInstanceUuid == null || s.originInstanceUuid == activeHostUuid
        }

        fun isP1HighPriority(s: CascadeSummary): Boolean =
            s.status == CortexStepStatus.WAITING ||
                s.status == CortexStepStatus.BLOCKED ||
                (s.isUnread && (s.status == CortexStepStatus.DONE || s.status == CortexStepStatus.UNSPECIFIED || s.status == CortexStepStatus.ERROR))

        fun isP2Running(s: CascadeSummary): Boolean =
            s.status == CortexStepStatus.IN_PROGRESS || s.status == CortexStepStatus.PENDING

        // Fast-path: when a background worker is already active and the caller is bumping visible
        // priority rows on scroll idle, prepend eligible priority IDs in O(K).
        if (preloadWorkerJob?.isActive == true && priorityCascadeIds.isNotEmpty()) {
            val prioritySet = priorityCascadeIds.toHashSet()
            val summaryById = HashMap<String, CascadeSummary>(prioritySet.size).also { map ->
                for (s in sync.summaries) {
                    if (s.cascadeId in prioritySet) {
                        map[s.cascadeId] = s
                        if (map.size == prioritySet.size) break
                    }
                }
            }
            val accepted = buildList(priorityCascadeIds.size) {
                val seen = HashSet<String>(priorityCascadeIds.size)
                for (id in priorityCascadeIds) {
                    if (id.isNotBlank() && !id.startsWith("cascade-new-") && seen.add(id)) {
                        val summary = summaryById[id] ?: continue
                        if (!isRelayPreloadEligible(summary)) continue
                        add(id)
                    }
                }
            }
            if (accepted.isEmpty()) return
            scope.launch {
                try {
                    preloadMutex.withLock {
                        for (cid in accepted.asReversed()) {
                            preloadQueue.remove(cid)
                            preloadQueue.addFirst(cid)
                        }
                        if (preloadWorkerJob?.isActive == true) return@withLock
                        preloadWorkerJob = scope.launch {
                            try {
                                runPreloadWorkers()
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Throwable) {
                                // Never allow background preloader failures to crash the app.
                            }
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                }
            }
            return
        }

        val candidates = buildList {
            val seen = mutableSetOf<String>()
            fun addIfEligible(id: String): Boolean {
                if (size >= maxCandidateCount + maxHydrateCount) return false
                if (id.isBlank() || id.startsWith("cascade-new-") || !seen.add(id)) return false
                val summary = sync.summaries.firstOrNull { it.cascadeId == id } ?: return false
                if (!isRelayPreloadEligible(summary)) return false
                add(id)
                return true
            }
            // P1: WAITING / PENDING_APPROVAL, COMPLETED + UNREAD, FAILED + UNREAD
            val p1Candidates = sync.summaries.filter { s ->
                isRelayPreloadEligible(s) && isP1HighPriority(s)
            }.sortedByDescending { it.updatedAtEpochMs }
            for (s in p1Candidates.take(maxCandidateCount)) {
                addIfEligible(s.cascadeId)
            }
            // P2: RUNNING (bounded summary-coalesced refresh, rate-limited by tier interval)
            val p2Candidates = sync.summaries.filter { s ->
                isRelayPreloadEligible(s) && isP2Running(s) && s.cascadeId != chatStore.state.value.activeCascadeId
            }.sortedByDescending { it.updatedAtEpochMs }
            for (s in p2Candidates.take(maxCandidateCount)) {
                addIfEligible(s.cascadeId)
            }
            // P3: Visible sidebar rows (`priorityCascadeIds`) + unresolved titles in expanded projects
            for (cid in priorityCascadeIds) addIfEligible(cid)
            val unresolvedExpanded = sync.summaries.filter { s ->
                !s.isArchived && s.needsTitleHydration &&
                    s.cascadeId !in sync.settledEmptyTitleCascadeIds &&
                    s.projectSlug !in collapsedIds &&
                    isRelayPreloadEligible(s)
            }
            for (s in unresolvedExpanded.take(maxHydrateCount)) {
                addIfEligible(s.cascadeId)
            }
            // P4: Recent read conversations when network & device are idle
            val recentExpanded = sync.summaries.filter { s ->
                !s.isArchived &&
                    s.projectSlug !in collapsedIds &&
                    existingStepsById[s.cascadeId].isNullOrEmpty() &&
                    isRelayPreloadEligible(s)
            }.sortedByDescending { it.updatedAtEpochMs }
            for (s in recentExpanded.take(maxCandidateCount)) {
                addIfEligible(s.cascadeId)
            }
            if (isCloudRelay && size < maxCandidateCount) {
                val remaining = maxCandidateCount - size
                val recentCollapsed = sync.summaries.filter { s ->
                    !s.isArchived &&
                        s.projectSlug in collapsedIds &&
                        existingStepsById[s.cascadeId].isNullOrEmpty() &&
                        isRelayPreloadEligible(s)
                }.sortedByDescending { it.updatedAtEpochMs }
                for (s in recentCollapsed.take(remaining)) {
                    addIfEligible(s.cascadeId)
                }
            }
            if (!isCloudRelay) {
                val unresolvedCollapsed = sync.summaries.filter { s ->
                    !s.isArchived && s.needsTitleHydration &&
                        s.cascadeId !in sync.settledEmptyTitleCascadeIds &&
                        s.projectSlug in collapsedIds &&
                        isSummaryHostReachable(s, conn)
                }
                for (s in unresolvedCollapsed.take(maxHydrateCount)) {
                    addIfEligible(s.cascadeId)
                }
            }
        }
        if (candidates.isEmpty()) return

        scope.launch {
            try {
                preloadMutex.withLock {
                    for (cid in candidates) {
                        if (cid !in preloadQueue) {
                            preloadQueue.addLast(cid)
                        }
                    }
                    if (preloadWorkerJob?.isActive == true) return@withLock
                    preloadWorkerJob = scope.launch {
                        try {
                            runPreloadWorkers()
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Throwable) {
                            // Never allow background preloader failures to crash the app.
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Best-effort scheduling
            }
        }
    }

    private fun stopConversationPreload() {
        deferredPreloadScheduleJob?.cancel()
        deferredPreloadScheduleJob = null
        deferredPreloadPriorityIds.value = emptyList()
        preloadWorkerJob?.cancel()
        preloadWorkerJob = null
        scope.launch {
            try {
                val activeJobs = preloadMutex.withLock {
                    completedPreloadedVersionByCascadeId.clear()
                    runningPreloadLastFetchedAtMs.clear()
                    val snapshot = activePreloadJobsByCascadeId.values.toList()
                    activePreloadJobsByCascadeId.clear()
                    snapshot
                }
                for (job in activeJobs) {
                    job.cancel()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Best-effort cleanup
            }
        }
    }

    /**
     * Immediately cancels in-flight background preload HTTP transfers for conversations other than
     * [keepCascadeId] so foreground chat opening gets 100% of relay/LAN bandwidth and Desktop CPU.
     */
    private suspend fun preemptNonTargetPreloads(
        keepCascadeId: String?,
        targetCascadeId: String? = null,
    ): Boolean {
        val jobsToCancel = preloadMutex.withLock {
            val active = activePreloadJobsByCascadeId.entries
                .filter { (cid, job) -> cid != keepCascadeId && job.isActive }
                .map { it.key to it.value }
            for ((cid, _) in active) {
                activePreloadJobsByCascadeId.remove(cid)
                preloadAttemptedAtMs.remove(cid)
                if (cid != targetCascadeId) {
                    preloadQueue.remove(cid)
                    preloadQueue.addFirst(cid)
                }
            }
            active
        }
        var cancelledTarget = false
        for ((cid, job) in jobsToCancel) {
            if (cid == targetCascadeId) cancelledTarget = true
            job.cancel()
        }
        taskScheduler.preemptQueuedSpeculative(
            hostKey = activeSchedulerHostKey(),
            keepCascadeId = keepCascadeId,
        )
        if (targetCascadeId != null && taskScheduler.recordPreloadConsumedByUser(targetCascadeId)) {
            OperationDiagnosticTrace.shared.recordPreloadOutcome(PreloadDiagnosticOutcome.USEFUL_HIT)
        }
        return cancelledTarget
    }

    private suspend fun runPreloadWorkers() {
        val conn = connectionStore.state.value
        val initialBudget = currentNetworkBudget()
        if (!initialBudget.allowBackgroundPreload) return
        val maxConcurrency = if (conn.activeHost?.channel == RemoteConnectionChannel.CLOUD_RELAY) {
            initialBudget.relayPreloadConcurrency.coerceIn(0, 1)
        } else if (
            powerStateProvider.isLowPowerModeEnabled ||
            powerStateProvider.isThermalThrottled ||
            powerStateProvider.isMemoryUnderPressure ||
            conn.isNetworkExpensiveOrConstrained
        ) {
            1
        } else {
            2
        }
        if (maxConcurrency <= 0) return
        coroutineScope {
            repeat(maxConcurrency) {
                launch {
                    while (isActive) {
                        if (activeForegroundSyncCount.value > 0) {
                            activeForegroundSyncCount.first { it == 0 }
                        }
                        if (uiBusyForPreload.value) {
                            uiBusyForPreload.first { !it }
                        }
                        if (!isDeviceResourceIdleForPreload()) {
                            val nowLoopMs = currentTimeMillis()
                            val quietUntilMs = maxOf(coldStartSettlingUntilMs, recoveryPreloadQuietUntilMs)
                            if (nowLoopMs < quietUntilMs) {
                                scheduleDeferredConversationPreload(
                                    untilMs = quietUntilMs,
                                    priorityCascadeIds = emptyList(),
                                    expectedGeneration = hostSwitchGeneration,
                                )
                            }
                            break
                        }
                        val nextId = preloadMutex.withLock {
                            if (preloadQueue.isEmpty()) null else preloadQueue.removeFirst()
                        } ?: break
                        val liveConn = connectionStore.state.value
                        if (!liveConn.isConnected || liveConn.isNetworkingSuspended || !liveConn.isDeviceNetworkReachable) {
                            break
                        }
                        val childJob = launch(start = CoroutineStart.LAZY) {
                            preloadSingleConversation(nextId)
                        }
                        val preemptedBeforeStart = preloadMutex.withLock {
                            if ((activeForegroundSyncCount.value > 0 || uiBusyForPreload.value) &&
                                chatStore.state.value.activeCascadeId != nextId
                            ) {
                                preloadQueue.remove(nextId)
                                preloadQueue.addFirst(nextId)
                                true
                            } else {
                                activePreloadJobsByCascadeId[nextId] = childJob
                                false
                            }
                        }
                        if (preemptedBeforeStart) {
                            childJob.cancel()
                            continue
                        }
                        childJob.start()
                        try {
                            childJob.join()
                        } finally {
                            withContext(NonCancellable) {
                                preloadMutex.withLock {
                                    if (activePreloadJobsByCascadeId[nextId] === childJob) {
                                        activePreloadJobsByCascadeId.remove(nextId)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private suspend fun preloadSingleConversation(cascadeId: String) {
        val summary = conversationSyncStore.state.value.summaries.firstOrNull { it.cascadeId == cascadeId } ?: return
        val conn = connectionStore.state.value
        if (summary.isArchived || !isSummaryHostReachable(summary, conn)) return
        val nowMs = currentTimeMillis()
        if (!isDeviceResourceIdleForPreload(nowMs)) return
        val budget = currentNetworkBudget()
        if (!budget.allowBackgroundPreload) return
        val client = connectionStore.activeClient() ?: return

        val isCompletedOrFailedUnread = summary.isUnread &&
            (summary.status == CortexStepStatus.DONE ||
                summary.status == CortexStepStatus.UNSPECIFIED ||
                summary.status == CortexStepStatus.ERROR)
        val isRunningBackground = summary.status == CortexStepStatus.IN_PROGRESS ||
            summary.status == CortexStepStatus.PENDING
        val isWaitingApproval = summary.status == CortexStepStatus.WAITING ||
            summary.status == CortexStepStatus.BLOCKED
        val completedVersionKey = "${summary.stepCount}|${summary.updatedAtEpochMs}|${summary.status.name}"

        val currentHostGen = hostSwitchGeneration
        val skipPreload = preloadMutex.withLock {
            if (unreadablePreloadHostGeneration != currentHostGen) {
                unreadablePreloadCascadeIds.clear()
                unreadablePreloadHostGeneration = currentHostGen
            }
            when {
                cascadeId in unreadablePreloadCascadeIds -> true
                isCompletedOrFailedUnread && completedPreloadedVersionByCascadeId[cascadeId] == completedVersionKey -> true
                isRunningBackground -> {
                    val lastRunningAt = runningPreloadLastFetchedAtMs[cascadeId]
                    if (lastRunningAt != null && (nowMs - lastRunningAt) < budget.runningMinRefreshIntervalMs) {
                        true
                    } else {
                        runningPreloadLastFetchedAtMs[cascadeId] = nowMs
                        false
                    }
                }
                else -> {
                    val prev = preloadAttemptedAtMs[cascadeId]
                    if (prev != null && (nowMs - prev) < PRELOAD_RETRY_COOLDOWN_MS) {
                        true
                    } else {
                        preloadAttemptedAtMs[cascadeId] = nowMs
                        false
                    }
                }
            }
        }
        if (skipPreload) return

        val desiredSteps = when {
            isCompletedOrFailedUnread || isWaitingApproval -> budget.completedUnreadPreloadSteps
            isRunningBackground -> budget.runningPreloadSteps
            else -> minOf(budget.completedUnreadPreloadSteps, 20)
        }
        val scaledWindow = client.networkQualityTracker.effectiveStepWindow(
            requestedSteps = desiredSteps,
            budget = budget,
            isPreload = true,
        )
        if (scaledWindow <= 0 || !client.networkQualityTracker.canAffordPreload(scaledWindow, budget, nowMs)) {
            return
        }

        val isCloud = isSummaryCloud(summary)
        val shouldMarkHydrating = summary.needsTitleHydration
        if (shouldMarkHydrating) {
            conversationSyncStore.markHydrating(cascadeId)
        }
        try {
            val resolvedTargetUuid = if (isCloud) {
                summary.originInstanceUuid
            } else {
                resolveLiveRelayTargetUuid(
                    rawUuid = summary.originInstanceUuid,
                    hintHostName = summary.originHostName,
                    conn = conn,
                )
            }
            val preloadIntent = if (isRunningBackground) {
                SchedulerTaskIntent.RUNNING_INCREMENTAL_PRELOAD
            } else {
                SchedulerTaskIntent.WAITING_OR_COMPLETED_UNREAD_PREP
            }
            val preloadDescriptor = ScheduledTaskDescriptor(
                intent = preloadIntent,
                rpcMethod = if (!isCloud && summary.stepCount > scaledWindow) "StreamAgentStateUpdates" else "GetCascadeTrajectorySteps",
                hostKey = activeSchedulerHostKey(resolvedTargetUuid),
                cascadeId = cascadeId,
                consumer = "background-preloader",
                estimatedBytes = scaledWindow.toLong() * client.networkQualityTracker.currentEwmaBytesPerStep(cascadeId),
                generation = currentHostGen,
            )
            val steps: List<CascadeStep> = try {
                taskScheduler.execute(preloadDescriptor) {
                    if (!isCloud && summary.stepCount > scaledWindow) {
                        // Bounded recent-tail preload for large conversations (e.g. 3,701-step Completed+Unread
                        // or Running chat): fetches ONLY [total - scaledWindow, total), NEVER full history,
                        // and strictly preserves unread state and existing cached intervals.
                        val startIdx = (summary.stepCount - scaledWindow).coerceAtLeast(0)
                        val tailSlice = client.fetchBoundedHistoryPage(
                            cascadeId = cascadeId,
                            startIndex = startIdx,
                            endIndexExclusive = summary.stepCount,
                            knownStepCount = summary.stepCount,
                            isCloud = false,
                            instanceUuidOverride = resolvedTargetUuid,
                            isSpeculativePreload = true,
                            priority = ReadRequestPriority.P3_PRELOAD,
                        )
                        if (tailSlice.isNotEmpty()) {
                            chatStore.applyLiveSteps(
                                cascadeId = cascadeId,
                                steps = tailSlice,
                                keepLoadingWhileBackfillingOlder = false,
                                totalLengthHint = maxOf(summary.stepCount, CascadeStep.coveredStepExtent(tailSlice)),
                                isSnapshotComplete = startIdx == 0,
                            )
                            chatStore.persistLiveStepsSnapshot(
                                cascadeId = cascadeId,
                                steps = chatStore.state.value.stepsByCascadeId[cascadeId].orEmpty().ifEmpty { tailSlice },
                                summaryUpdatedAtEpochMs = summary.updatedAtEpochMs,
                            )
                        }
                        tailSlice
                    } else {
                        var loaded = chatStore.preloadSteps(
                            client = client,
                            cascadeId = cascadeId,
                            knownStepCount = summary.stepCount,
                            isCloud = isCloud,
                            instanceUuidOverride = resolvedTargetUuid,
                            requireRemoteRefresh = isRunningBackground || isCompletedOrFailedUnread,
                        )
                        if (loaded.isNotEmpty() &&
                            shouldMarkHydrating &&
                            activeForegroundSyncCount.value == 0 &&
                            chatStore.state.value.activeCascadeId != cascadeId &&
                            CascadeSummaryTitleResolver.deriveTitleFromSteps(loaded) == null
                        ) {
                            loaded = chatStore.preloadSteps(
                                client = client,
                                cascadeId = cascadeId,
                                knownStepCount = summary.stepCount,
                                isCloud = isCloud,
                                instanceUuidOverride = resolvedTargetUuid,
                                requireRemoteRefresh = true,
                            )
                        }
                        loaded
                    }
                }
            } catch (_: SchedulerRejectedException) {
                OperationDiagnosticTrace.shared.recordPreloadOutcome(PreloadDiagnosticOutcome.SKIPPED_BUDGET)
                return
            }
            if (hostSwitchGeneration != currentHostGen || !connectionStore.state.value.isConnected) {
                return
            }
            if (steps.isNotEmpty()) {
                val estimatedBytes = steps.sumOf { s ->
                    val resp = s.plannerResponse?.response?.length ?: 0
                    val thought = s.plannerResponse?.thinking?.length ?: 0
                    val user = s.userInput?.length ?: 0
                    val cmd = (s.runCommand?.outputPreview?.length ?: 0) + (s.runCommand?.commandLine?.length ?: 0)
                    (resp + thought + user + cmd + 512).toLong()
                }
                client.networkQualityTracker.recordPreloadBytes(estimatedBytes, currentTimeMillis())
                client.networkQualityTracker.recordPayloadBytesPerStep(
                    payloadBytes = estimatedBytes,
                    stepCount = steps.size,
                    cascadeId = cascadeId,
                )
                taskScheduler.recordPreloadCompleted(cascadeId, estimatedBytes)
                OperationDiagnosticTrace.shared.recordPreloadOutcome(PreloadDiagnosticOutcome.FETCHED)
                if (isCompletedOrFailedUnread) {
                    preloadMutex.withLock {
                        completedPreloadedVersionByCascadeId[cascadeId] = completedVersionKey
                    }
                }
                // Apply hydrated metadata silently (never marks unread chats read or triggers duplicate alerts).
                conversationSyncStore.applyHydratedStepsMetadata(
                    host = conn.activeHost,
                    cascadeId = cascadeId,
                    steps = steps,
                    persist = true,
                )
            } else if (shouldMarkHydrating) {
                conversationSyncStore.markSettledEmptyTitle(cascadeId)
            }
        } catch (e: CancellationException) {
            withContext(NonCancellable) {
                preloadMutex.withLock {
                    preloadAttemptedAtMs.remove(cascadeId)
                    if (isRunningBackground) {
                        runningPreloadLastFetchedAtMs.remove(cascadeId)
                    }
                }
            }
            throw e
        } catch (e: Throwable) {
            val isUnreadableOnHost = ProtocolCompatibilityEngine.isTrajectoryNotFoundError(e) ||
                (e is AntigravityRpcError.HttpError && e.statusCode == 500)
            if (isUnreadableOnHost) {
                withContext(NonCancellable) {
                    preloadMutex.withLock {
                        if (unreadablePreloadHostGeneration != currentHostGen) {
                            unreadablePreloadCascadeIds.clear()
                            unreadablePreloadHostGeneration = currentHostGen
                        }
                        unreadablePreloadCascadeIds.add(cascadeId)
                    }
                }
            }
            // Settle cleanly so the row does not spin indefinitely; preserve any existing cache intact.
            if (shouldMarkHydrating) {
                conversationSyncStore.markSettledEmptyTitle(cascadeId)
            }
        } finally {
            if (shouldMarkHydrating) {
                conversationSyncStore.clearHydrating(cascadeId)
            }
        }
    }

    private fun isSummaryCloud(summary: CascadeSummary): Boolean =
        isSummaryCloudRuntime(summary.cascadeId, summary)

    private fun resolveLiveRelayTargetUuid(
        rawUuid: String?,
        hintHostName: String?,
        conn: ConnectionState,
    ): String? {
        if (conn.activeHost?.channel != RemoteConnectionChannel.CLOUD_RELAY) return rawUuid
        val instances = conn.availableRelayInstances
        if (instances.isEmpty()) return rawUuid
        val trimmedUuid = rawUuid?.trim().orEmpty()
        val trimmedHint = hintHostName?.trim().orEmpty()
        if (trimmedUuid.isNotEmpty()) {
            val exact = instances.firstOrNull { it.uuid == trimmedUuid }
            if (exact != null) {
                if (exact.status.isReachable) return exact.uuid
                val exactName = exact.name.trim()
                val rotatedByExactName = if (exactName.isNotEmpty()) {
                    instances.firstOrNull {
                        it.uuid != exact.uuid && it.status.isReachable &&
                            it.matchesRotatedFamily(exactName)
                    }
                } else {
                    null
                }
                if (rotatedByExactName != null) return rotatedByExactName.uuid
                if (trimmedHint.isNotEmpty() && !trimmedHint.equals(exactName, ignoreCase = true)) {
                    val rotatedByHint = instances.firstOrNull {
                        it.uuid != exact.uuid && it.status.isReachable &&
                            it.matchesRotatedFamily(trimmedHint)
                    }
                    if (rotatedByHint != null) return rotatedByHint.uuid
                }
                return exact.uuid
            }
        }
        if (trimmedHint.isNotEmpty()) {
            val byName = instances.firstOrNull {
                it.status.isReachable && (it.name == trimmedHint || it.sameHostFamily(trimmedHint))
            }
            if (byName != null) return byName.uuid
        }
        return rawUuid
    }

    private fun isSummaryHostReachable(summary: CascadeSummary, conn: ConnectionState): Boolean {
        if (!conn.isDeviceNetworkReachable) return false
        if (summary.isCloud) {
            return conn.isHostScopeOnline(AgentsHostFilterScope.AntigravityCloud)
        }
        return conn.isLocalHostOnline(
            instanceId = summary.originInstanceUuid,
            hostname = summary.originHostName,
        )
    }

    public fun isLocalHostOnline(instanceId: String?, hostname: String?): Boolean =
        connectionStore.state.value.isLocalHostOnline(instanceId, hostname)

    public fun isHostScopeOnline(scope: AgentsHostFilterScope = connectionStore.state.value.selectedHostScope): Boolean =
        connectionStore.state.value.isHostScopeOnline(scope)

    @Throws(Throwable::class)
    public suspend fun startConversation(
        workspaceUri: String,
        initialPrompt: String = "",
        modelId: String = "MODEL_PLACEHOLDER_M37",
        cloudProjectId: String? = null,
        isCloud: Boolean = false,
        instanceUuidOverride: String? = null,
        localProjectId: String? = null,
    ): String = withContext(workDispatcher) {
        val client = connectionStore.activeClient()
            ?: throw AntigravityRpcError.HttpError(503, "No active backend connection")
        val resolvedLocalProjectId = if (isCloud || !cloudProjectId.isNullOrBlank()) {
            null
        } else {
            localProjectId?.takeIf { it.isNotBlank() }
                ?: resolveLocalProjectIdFromStores(workspaceUri = workspaceUri, instanceUuid = instanceUuidOverride)
        }
        val createdId = chatStore.startConversation(
            client = client,
            workspaceUri = workspaceUri,
            initialPrompt = initialPrompt,
            modelId = modelId,
            cloudProjectId = cloudProjectId,
            isCloud = isCloud,
            instanceUuidOverride = instanceUuidOverride,
            localProjectId = resolvedLocalProjectId,
        )
        if (initialPrompt.isNotBlank()) {
            notifyUserTaskDispatched()
        }
        if (createdId.isNotBlank() && workspaceStore.state.value.displayOptions.autoPinOnMessage) {
            conversationSyncStore.setPinned(createdId, isPinned = true, recordOverride = true)
            if (!isVerificationMode && !createdId.startsWith("cas-") && !createdId.startsWith("cascade-new-")) {
                dispatchAutoPinWriteToBackend(
                    cascadeId = createdId,
                    instanceUuidOverride = instanceUuidOverride,
                    previousPinned = false,
                )
            }
        }
        createdId
    }

    private fun resolveLocalProjectIdFromStores(
        cascadeId: String = "",
        workspaceUri: String = "",
        instanceUuid: String? = null,
    ): String? {
        if (cascadeId.isNotBlank()) {
            val sumMatch = conversationSyncStore.state.value.summaries.firstOrNull {
                !it.isCloud &&
                    (it.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, cascadeId))
            }?.localProjectId?.takeIf { it.isNotBlank() }
            if (sumMatch != null) return sumMatch
        }
        val cleanUri = workspaceUri.trim().trimEnd('/').lowercase()
        if (cleanUri.isEmpty()) return null
        val allProjects = workspaceStore.state.value.projects + conversationSyncStore.state.value.projects
        return allProjects.firstOrNull { proj ->
            proj.runtime != ProjectRuntimeTarget.CLOUD &&
                !proj.localProjectId.isNullOrBlank() &&
                proj.workspaceUri.trim().trimEnd('/').equals(cleanUri, ignoreCase = true) &&
                (instanceUuid.isNullOrBlank() || proj.originInstanceUuid.isNullOrBlank() || proj.originInstanceUuid == instanceUuid)
        }?.localProjectId
            ?: conversationSyncStore.state.value.summaries.firstOrNull { s ->
                !s.isCloud &&
                    !s.localProjectId.isNullOrBlank() &&
                    s.workspaceUri.trim().trimEnd('/').equals(cleanUri, ignoreCase = true) &&
                    (instanceUuid.isNullOrBlank() || s.originInstanceUuid.isNullOrBlank() || s.originInstanceUuid == instanceUuid)
            }?.localProjectId
    }

    /**
     * Remembers what a send knew about the conversation it just created, so code that finds no
     * summary for it yet doesn't guess Cloud vs local from global selection, which may be stale.
     * See [ConversationSyncStore.SentConversationRuntime].
     */
    private fun rememberSentConversationRuntime(
        cascadeId: String,
        workspaceUri: String,
        projectWorkspaceUri: String,
        isCloud: Boolean,
        branchName: String = "",
        cloudProjectId: String?,
        localProjectId: String?,
        originInstanceUuid: String?,
    ) {
        val wantedUris = listOf(workspaceUri, projectWorkspaceUri)
            .map { it.trim().trimEnd('/').lowercase() }
            .filter { it.isNotEmpty() }
            .distinct()
        val allProjects = (workspaceStore.state.value.projects + conversationSyncStore.state.value.projects)
            .distinctBy { it.id }
            .filter { !it.isNoProject && (it.runtime == ProjectRuntimeTarget.CLOUD) == isCloud }
        val project = allProjects.firstOrNull { !localProjectId.isNullOrBlank() && it.localProjectId == localProjectId }
            ?: allProjects.firstOrNull { !cloudProjectId.isNullOrBlank() && it.cloudProjectId == cloudProjectId }
            ?: wantedUris.firstNotNullOfOrNull { uri ->
                allProjects.firstOrNull { proj ->
                    proj.workspaceUri.trim().trimEnd('/').equals(uri, ignoreCase = true) &&
                        (isCloud || originInstanceUuid.isNullOrBlank() || proj.originInstanceUuid.isNullOrBlank() ||
                            proj.originInstanceUuid == originInstanceUuid)
                }
            }
        val resolvedBranch = branchName.trim().takeIf { it.isNotEmpty() }
            ?: if (!isCloud && projectWorkspaceUri.isNotBlank()) {
                workspaceStore.cachedRepoBranches(projectWorkspaceUri, originInstanceUuid)?.currentBranchName?.trim()?.takeIf { it.isNotEmpty() }
            } else {
                null
            }
            ?: project?.activeBranch?.trim().orEmpty()
        conversationSyncStore.rememberSentConversationRuntime(
            cascadeId = cascadeId,
            runtime = ConversationSyncStore.SentConversationRuntime(
                isCloud = isCloud,
                workspaceUri = workspaceUri.ifBlank { project?.workspaceUri.orEmpty() },
                projectSlug = project?.id.orEmpty(),
                branchName = resolvedBranch,
                cloudProjectId = (cloudProjectId ?: project?.cloudProjectId)?.takeIf { it.isNotBlank() },
                localProjectId = (localProjectId ?: project?.localProjectId)?.takeIf { it.isNotBlank() },
                originInstanceUuid = originInstanceUuid?.takeIf { it.isNotBlank() },
            ),
        )
    }

    public fun isHostOnlineForSummary(summary: CascadeSummary?): Boolean {
        val conn = connectionStore.state.value
        if (!conn.hasPairedBackend) return true
        if (!conn.isDeviceNetworkReachable) return false
        if (summary == null) return conn.isConnected && (conn.activeHost?.isOnline == true)
        return isSummaryHostReachable(summary, conn)
    }

    /**
     * Whether queued Outbox user messages in the given conversation can be replayed right now
     * (controlling the inline "Queued · Retrying…" + "Send now" affordance vs offline waiting state).
     *
     * Resolves the conversation's specific target host (Cloud vs local Desktop instance) rather than
     * checking only the global `activeHost.isOnline`, so an offline local PC behind an online Cloud
     * Relay never falsely displays "Retrying…" / "Send now".
     */
    public fun canReplayQueuedMessageNow(
        cascadeId: String = chatStore.state.value.activeCascadeId,
        summary: CascadeSummary? = conversationSyncStore.state.value.summaries.firstOrNull { it.cascadeId == cascadeId },
        isCloudOverride: Boolean? = null,
    ): Boolean {
        val conn = connectionStore.state.value
        if (!conn.hasPairedBackend || !conn.isDeviceNetworkReachable) {
            return false
        }
        val resolvedIsCloud = isCloudOverride ?: isSummaryCloudRuntime(cascadeId, summary)
        if (resolvedIsCloud) {
            return conn.isHostScopeOnline(AgentsHostFilterScope.AntigravityCloud)
        }
        if (!conn.isConnected) {
            return false
        }
        return isHostOnlineForSummary(summary)
    }

    public fun clearStreamingIdleGrace(cascadeId: String? = null) {
        if (cascadeId != null &&
            _streamingIdleGraceState.value.cascadeId != cascadeId &&
            lastObservedRawStreamingCascadeId != cascadeId
        ) {
            return
        }
        streamingIdleGraceJob?.cancel()
        streamingIdleGraceJob = null
        lastObservedRawStreamingCascadeId = null
        if (_streamingIdleGraceState.value.cascadeId != null || _streamingIdleGraceState.value.deadlineEpochMs != 0L) {
            _streamingIdleGraceState.value = StreamingIdleGraceState()
        }
    }

    internal fun canAbsorbTransientIdleBlip(cascadeId: String): Boolean {
        if (cascadeId.isBlank()) return false
        val conn = connectionStore.state.value
        val isLiveRuntime = !isVerificationMode && (conn.hasPairedBackend || conn.isConnected || conn.isCloudOnline)
        if (!isLiveRuntime && !enableStreamingHysteresisInVerificationMode) return false
        if (isTurnManuallyCancelled(cascadeId)) return false
        val summary = conversationSyncStore.state.value.summaries.firstOrNull { it.cascadeId == cascadeId }
        if (summary != null) {
            if (summary.status == CortexStepStatus.ERROR ||
                summary.status == CortexStepStatus.CANCELLED ||
                summary.status == CortexStepStatus.WAITING ||
                summary.status == CortexStepStatus.BLOCKED ||
                summary.pendingWaitingSteps.isNotEmpty()
            ) {
                return false
            }
            if (conn.hasPairedBackend && !isHostOnlineForSummary(summary)) {
                return false
            }
        } else if (conn.hasPairedBackend && !conn.isConnected) {
            return false
        }
        val steps = chatStore.state.value.stepsByCascadeId[cascadeId].orEmpty()
        if (steps.isEmpty() || steps.any { it.isQueuedInOutbox }) return false
        if (chatStore.state.value.lastFailedSendByCascadeId.containsKey(cascadeId)) return false
        if (!chatStore.state.value.pendingSubagentWaitingStepsByCascadeId[cascadeId].isNullOrEmpty()) return false
        return CascadeStep.endsOnCompletedMidTurnEvidenceStep(steps)
    }

    private fun computeRawIsCascadeActivelyStreaming(cascadeId: String, nowMs: Long): Boolean {
        val summary = conversationSyncStore.state.value.summaries.firstOrNull { it.cascadeId == cascadeId }
        val steps = chatStore.state.value.stepsByCascadeId[cascadeId].orEmpty()
        val conn = connectionStore.state.value
        val hasQueuedOutbox = steps.any { it.isQueuedInOutbox }
        val terminalTurnStatus = CascadeStep.latestTurnTerminalStatus(steps)
        if (terminalTurnStatus == CortexStepStatus.ERROR || terminalTurnStatus == CortexStepStatus.CANCELLED) {
            return false
        }
        if (summary != null) {
            if (summary.status == CortexStepStatus.ERROR ||
                summary.status == CortexStepStatus.CANCELLED ||
                summary.status == CortexStepStatus.WAITING ||
                summary.status == CortexStepStatus.BLOCKED
            ) {
                return false
            }
        }
        val optimisticUntil = optimisticSendActiveUntilMsByCascadeId.value[cascadeId] ?: 0L
        val hasInFlightSendNow = chatStore.hasInFlightSend(cascadeId)
        val withinOptimistic = (optimisticUntil > nowMs || hasInFlightSendNow) &&
            steps.isNotEmpty() &&
            !hasQueuedOutbox &&
            !chatStore.state.value.lastFailedSendByCascadeId.containsKey(cascadeId) &&
            !hasTerminalTurnOutcomeAfterLastUser(steps)
        val summarySettledIdle = summary?.status == CortexStepStatus.DONE ||
            summary?.status == CortexStepStatus.UNSPECIFIED
        val hasActiveTrailing = if (summarySettledIdle && !withinOptimistic) {
            CascadeStep.hasFreshActiveTrailingStep(steps, nowEpochMs = nowMs)
        } else {
            CascadeStep.hasActiveTrailingStep(steps)
        }
        if (hasActiveTrailing) {
            return true
        }
        if (summary != null) {
            if (summary.status == CortexStepStatus.PENDING) {
                if (!isHostOnlineForSummary(summary) || steps.isEmpty() || hasQueuedOutbox) {
                    return false
                }
                return true
            }
            if (summary.status == CortexStepStatus.IN_PROGRESS) {
                if (conn.hasPairedBackend && !isHostOnlineForSummary(summary)) {
                    return false
                }
                return steps.isNotEmpty() && !hasQueuedOutbox
            }
        }
        return withinOptimistic
    }

    public fun reconcileStreamingIdleHysteresis(cascadeId: String) {
        if (cascadeId.isBlank()) {
            clearStreamingIdleGrace()
            return
        }
        if (lastObservedRawStreamingCascadeId != null && lastObservedRawStreamingCascadeId != cascadeId) {
            clearStreamingIdleGrace()
        }
        val nowMs = streamingHysteresisClockMs()
        val rawStreaming = computeRawIsCascadeActivelyStreaming(cascadeId, nowMs)
        if (rawStreaming) {
            lastObservedRawStreamingCascadeId = cascadeId
            if (streamingIdleGraceJob != null || _streamingIdleGraceState.value.cascadeId != null) {
                streamingIdleGraceJob?.cancel()
                streamingIdleGraceJob = null
                _streamingIdleGraceState.value = StreamingIdleGraceState()
            }
            return
        }
        if (lastObservedRawStreamingCascadeId != cascadeId || !canAbsorbTransientIdleBlip(cascadeId)) {
            clearStreamingIdleGrace()
            return
        }
        val currentGrace = _streamingIdleGraceState.value
        if (currentGrace.cascadeId != cascadeId) {
            val durationMs = streamingIdleGraceDurationMs.coerceAtLeast(0L)
            if (durationMs <= 0L) {
                clearStreamingIdleGrace()
                return
            }
            val deadline = nowMs + durationMs
            _streamingIdleGraceState.value = StreamingIdleGraceState(cascadeId = cascadeId, deadlineEpochMs = deadline)
            streamingIdleGraceJob?.cancel()
            streamingIdleGraceJob = scope.launch {
                try {
                    delay(durationMs)
                    val latest = _streamingIdleGraceState.value
                    if (latest.cascadeId == cascadeId && latest.deadlineEpochMs == deadline) {
                        clearStreamingIdleGrace(cascadeId)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    clearStreamingIdleGrace(cascadeId)
                }
            }
        } else if (nowMs >= currentGrace.deadlineEpochMs) {
            clearStreamingIdleGrace(cascadeId)
        }
    }

    public fun isCascadeActivelyStreaming(cascadeId: String): Boolean {
        val nowMs = streamingHysteresisClockMs()
        val raw = computeRawIsCascadeActivelyStreaming(cascadeId, nowMs)
        if (raw) {
            lastObservedRawStreamingCascadeId = cascadeId
        }
        return raw
    }

    /**
     * Display-only streaming state with bounded `running -> idle` anti-flicker hysteresis (~1.8s)
     * for visual chat surfaces (plan card, running work-group header/rail, composer Stop/Queue chrome,
     * and previous assistant message action bar). Operational logic (queued-message flush, paging,
     * sync, send delivery strategy) must read raw [isCascadeActivelyStreaming].
     */
    public fun isCascadeStreamingForDisplay(cascadeId: String): Boolean {
        reconcileStreamingIdleHysteresis(cascadeId)
        val nowMs = streamingHysteresisClockMs()
        if (computeRawIsCascadeActivelyStreaming(cascadeId, nowMs)) {
            return true
        }
        val grace = _streamingIdleGraceState.value
        return grace.cascadeId == cascadeId &&
            nowMs < grace.deadlineEpochMs &&
            canAbsorbTransientIdleBlip(cascadeId)
    }

    private suspend fun awaitActiveClientIfConnecting(maxWaitMs: Long = 8_000L): AntigravityKmpRpcClient? {
        connectionStore.activeClient()?.let { return it }
        if (isVerificationMode || !connectionStore.state.value.isConnecting) return null
        withTimeoutOrNull(maxWaitMs) {
            connectionStore.state.first { state ->
                !state.isConnecting || state.isConnected
            }
        }
        return connectionStore.activeClient()
    }

    /**
     * `true` when [cascadeId] is actively streaming model/tool execution (and NOT paused at a waiting
     * approval/question gate), so mid-turn Steer vs Queue composer controls should be shown.
     */
    public fun isMidTurnStreamingForComposer(cascadeId: String): Boolean {
        if (!isCascadeActivelyStreaming(cascadeId)) return false
        val steps = chatStore.state.value.stepsByCascadeId[cascadeId].orEmpty()
        return steps.none { it.isWaitingForUser }
    }

    public fun isMidTurnStreamingForComposerDisplay(cascadeId: String): Boolean {
        if (!isCascadeStreamingForDisplay(cascadeId)) return false
        val steps = chatStore.state.value.stepsByCascadeId[cascadeId].orEmpty()
        return steps.none { it.isWaitingForUser }
    }

    public fun enqueueFollowUpMessage(
        cascadeId: String,
        text: String,
        attachments: List<ComposerAttachmentChip> = emptyList(),
        draftParts: List<ComposerDraftPart> = emptyList(),
    ): QueuedMessageItem? {
        val effectiveCid = cascadeId.ifBlank { chatStore.state.value.activeCascadeId }
        val enqueued = orchestrationStore.enqueueFollowUp(
            text = text,
            attachments = attachments,
            cascadeId = effectiveCid,
            draftParts = draftParts,
        )
        if (enqueued != null) {
            notifyUserTaskDispatched()
            persistQueuedMessagesAsync()
            // Queued from the composer as it came back, the refused message is in the queue and no longer failed.
            if (refusedInComposer.matching(effectiveCid, text, attachments) != null) {
                scope.launch {
                    try {
                        dismissFailedSendInternal(effectiveCid)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Throwable) {
                        connectionStore.recordDiagnosticEvent("dismiss-queued-failed-send", e.message ?: "unknown")
                    }
                }
            }
            if (shouldSyncQueuedMessageToServer(effectiveCid)) {
                dispatchServerQueuedMessageAsync(enqueued, effectiveCid)
            }
        }
        return enqueued
    }

    public fun updateQueuedMessage(
        id: String,
        newText: String,
        draftParts: List<ComposerDraftPart>? = null,
    ) {
        val existing = orchestrationStore.state.value.queuedMessages.firstOrNull { it.id == id }
        val targetCid = existing?.cascadeId?.ifBlank { chatStore.state.value.activeCascadeId }.orEmpty()
        orchestrationStore.updateQueuedMessage(id = id, newText = newText, draftParts = draftParts)
        persistQueuedMessagesAsync()
        if (existing != null && targetCid.isNotBlank() && shouldSyncQueuedMessageMutationToServer(existing, targetCid)) {
            if (newText.trim().isEmpty() && existing.attachments.isEmpty()) {
                suppressAndDeleteServerQueuedItem(existing, targetCid)
            } else {
                syncServerQueueSuffixAsync(cascadeId = targetCid, startingAtLocalId = id)
            }
        }
    }

    public fun moveQueuedMessage(cascadeId: String, from: Int, to: Int) {
        val effectiveCid = cascadeId.ifBlank { chatStore.state.value.activeCascadeId }
        val before = orchestrationStore.queuedMessagesFor(effectiveCid)
        orchestrationStore.moveQueuedMessage(cascadeId = effectiveCid, from = from, to = to)
        persistQueuedMessagesAsync()
        if (from != to &&
            before.size >= 2 &&
            from in before.indices &&
            to in before.indices &&
            shouldSyncQueuedMessageToServer(effectiveCid)
        ) {
            val serverBackedCount = before.count { it.isServerBacked || it.id in inFlightServerQueueIds.value }
            if (serverBackedCount >= 2) {
                syncServerQueueSuffixAsync(cascadeId = effectiveCid, startingAtIndex = minOf(from, to))
            }
        }
    }

    public fun reinsertQueuedMessage(item: QueuedMessageItem, cascadeId: String, index: Int) {
        orchestrationStore.reinsertQueuedMessage(item = item, cascadeId = cascadeId, index = index)
        persistQueuedMessagesAsync()
    }

    public fun removeQueuedMessage(id: String) {
        val existing = orchestrationStore.state.value.queuedMessages.firstOrNull { it.id == id }
        val targetCid = existing?.cascadeId?.ifBlank { chatStore.state.value.activeCascadeId }.orEmpty()
        val wasEditing = orchestrationStore.state.value.editingQueuedMessageId == id
        val heldForCascade = if (targetCid.isNotBlank()) heldForEditServerQueueIdsByCascadeId.value[targetCid].orEmpty() else emptySet()
        val wasHeld = id in heldForCascade
        orchestrationStore.removeQueuedMessage(id = id)
        persistQueuedMessagesAsync()
        if (existing != null && targetCid.isNotBlank() && !wasHeld && shouldSyncQueuedMessageMutationToServer(existing, targetCid)) {
            suppressAndDeleteServerQueuedItem(existing, targetCid)
        }
        if (targetCid.isNotBlank() && (wasEditing || wasHeld)) {
            val remainingHeld = heldForCascade - id
            clearHeldForEditQueueIds(targetCid)
            if (remainingHeld.isNotEmpty() && shouldSyncQueuedMessageToServer(targetCid)) {
                reEnqueueHeldQueueItemsAsync(cascadeId = targetCid, heldIds = remainingHeld)
            }
        }
    }

    public fun beginEditingQueuedMessage(id: String): QueuedMessageItem? {
        val prevEditingId = orchestrationStore.state.value.editingQueuedMessageId
        if (prevEditingId == id) {
            return orchestrationStore.state.value.queuedMessages.firstOrNull { it.id == id }
        }
        if (prevEditingId != null) {
            cancelEditingQueuedMessage()
        }
        val item = orchestrationStore.beginEditingQueuedMessage(id = id) ?: return null
        val targetCid = item.cascadeId.ifBlank { chatStore.state.value.activeCascadeId }
        if (targetCid.isNotBlank() && shouldSyncQueuedMessageToServer(targetCid)) {
            withdrawServerQueueSuffixForEdit(cascadeId = targetCid, startingAtLocalId = item.id)
        }
        return item
    }

    public fun commitEditingQueuedMessage(
        newText: String,
        attachments: List<ComposerAttachmentChip>? = null,
        id: String? = null,
        draftParts: List<ComposerDraftPart>? = null,
    ): QueuedMessageEditOutcome {
        val targetId = id ?: orchestrationStore.state.value.editingQueuedMessageId
        val existing = targetId?.let { tid -> orchestrationStore.state.value.queuedMessages.firstOrNull { it.id == tid } }
        val targetCid = existing?.cascadeId?.ifBlank { chatStore.state.value.activeCascadeId }.orEmpty()
        val heldForCascade = if (targetCid.isNotBlank()) heldForEditServerQueueIdsByCascadeId.value[targetCid].orEmpty() else emptySet()
        val outcome = orchestrationStore.commitEditingQueuedMessage(
            newText = newText,
            attachments = attachments,
            id = id,
            draftParts = draftParts,
        )
        if (targetCid.isNotBlank() && heldForCascade.isNotEmpty()) {
            clearHeldForEditQueueIds(targetCid)
        }
        persistQueuedMessagesAsync()
        when (outcome) {
            is QueuedMessageEditOutcome.Unsent -> {
                scheduleUnsentTombstoneAutoDismiss(outcome.tombstone.id)
                val wasHeld = existing != null && existing.id in heldForCascade
                if (existing != null && targetCid.isNotBlank() && !wasHeld && shouldSyncQueuedMessageMutationToServer(existing, targetCid)) {
                    suppressAndDeleteServerQueuedItem(existing, targetCid)
                }
                val remainingHeld = if (existing != null) heldForCascade - existing.id else heldForCascade
                if (targetCid.isNotBlank() && remainingHeld.isNotEmpty() && shouldSyncQueuedMessageToServer(targetCid)) {
                    reEnqueueHeldQueueItemsAsync(cascadeId = targetCid, heldIds = remainingHeld)
                }
            }
            is QueuedMessageEditOutcome.Updated -> {
                val shouldSync = existing != null && targetCid.isNotBlank() && (
                    existing.id in heldForCascade ||
                        heldForCascade.isNotEmpty() ||
                        shouldSyncQueuedMessageMutationToServer(existing, targetCid)
                    ) && shouldSyncQueuedMessageToServer(targetCid)
                if (shouldSync) {
                    syncServerQueueSuffixAsync(
                        cascadeId = targetCid,
                        startingAtLocalId = outcome.item.id,
                        includeLocalIds = heldForCascade + outcome.item.id,
                    )
                }
            }
            QueuedMessageEditOutcome.None -> {
                if (targetCid.isNotBlank() && heldForCascade.isNotEmpty() && shouldSyncQueuedMessageToServer(targetCid)) {
                    reEnqueueHeldQueueItemsAsync(cascadeId = targetCid, heldIds = heldForCascade)
                }
            }
        }
        return outcome
    }

    public fun cancelEditingQueuedMessage() {
        val editingId = orchestrationStore.state.value.editingQueuedMessageId
        val editingItem = editingId?.let { eid -> orchestrationStore.state.value.queuedMessages.firstOrNull { it.id == eid } }
        val targetCid = editingItem?.cascadeId?.ifBlank { chatStore.state.value.activeCascadeId }.orEmpty()
        orchestrationStore.cancelEditingQueuedMessage()
        if (targetCid.isNotBlank()) {
            val held = heldForEditServerQueueIdsByCascadeId.value[targetCid].orEmpty()
            if (held.isNotEmpty()) {
                clearHeldForEditQueueIds(targetCid)
                if (shouldSyncQueuedMessageToServer(targetCid)) {
                    reEnqueueHeldQueueItemsAsync(cascadeId = targetCid, heldIds = held)
                }
            }
        }
    }

    public fun unsendQueuedMessage(id: String): UnsentQueuedTombstone? {
        val existing = orchestrationStore.state.value.queuedMessages.firstOrNull { it.id == id }
        val targetCid = existing?.cascadeId?.ifBlank { chatStore.state.value.activeCascadeId }.orEmpty()
        val wasEditing = orchestrationStore.state.value.editingQueuedMessageId == id
        val heldForCascade = if (targetCid.isNotBlank()) heldForEditServerQueueIdsByCascadeId.value[targetCid].orEmpty() else emptySet()
        val wasHeld = id in heldForCascade
        val tombstone = orchestrationStore.unsendQueuedMessage(id = id)
        if (tombstone != null) {
            persistQueuedMessagesAsync()
            scheduleUnsentTombstoneAutoDismiss(tombstone.id)
            if (existing != null && targetCid.isNotBlank() && !wasHeld && shouldSyncQueuedMessageMutationToServer(existing, targetCid)) {
                suppressAndDeleteServerQueuedItem(existing, targetCid)
            }
            if (targetCid.isNotBlank() && (wasEditing || wasHeld)) {
                val remainingHeld = heldForCascade - id
                clearHeldForEditQueueIds(targetCid)
                if (remainingHeld.isNotEmpty() && shouldSyncQueuedMessageToServer(targetCid)) {
                    reEnqueueHeldQueueItemsAsync(cascadeId = targetCid, heldIds = remainingHeld)
                }
            }
        }
        return tombstone
    }

    private fun clearHeldForEditQueueIds(cascadeId: String) {
        heldForEditServerQueueIdsByCascadeId.update { prev ->
            if (cascadeId !in prev) prev else prev - cascadeId
        }
    }

    /**
     * Immediately withdraws [startingAtLocalId] and any trailing server-backed queued items from
     * PC / Cloud via `DeleteAgentMessage` while the user edits in place so the server cannot
     * prematurely consume a stale version or let later queued items jump ahead.
     */
    private fun withdrawServerQueueSuffixForEdit(
        cascadeId: String,
        startingAtLocalId: String,
    ) {
        val itemsForCascade = orchestrationStore.queuedMessagesFor(cascadeId)
        val startIdx = itemsForCascade.indexOfFirst { it.id == startingAtLocalId }
        if (startIdx < 0) return
        val serverBackedSuffix = itemsForCascade.subList(startIdx, itemsForCascade.size)
            .filter { it.isServerBacked || it.id in inFlightServerQueueIds.value }
        if (serverBackedSuffix.isEmpty()) return

        val heldIds = serverBackedSuffix.map { it.id }.toSet()
        heldForEditServerQueueIdsByCascadeId.update { prev ->
            prev + (cascadeId to (prev[cascadeId].orEmpty() + heldIds))
        }
        val serverIdsToDelete = mutableListOf<String>()
        for (entry in serverBackedSuffix) {
            val srvId = entry.serverMessageId?.trim()?.takeIf { it.isNotEmpty() }
            val cliId = entry.clientMessageId?.trim()?.takeIf { it.isNotEmpty() }
            if (srvId != null) {
                pendingDeletedServerQueueIds.update { it + srvId }
                serverIdsToDelete.add(srvId)
            }
            if (cliId != null) {
                pendingDeletedClientQueueIds.update { it + cliId }
            }
            orchestrationStore.markQueuedMessageLocalFallback(localId = entry.id)
        }
        persistQueuedMessagesAsync()
        if (serverIdsToDelete.isEmpty()) return
        scope.launch(workDispatcher) {
            queueServerMutationMutex.withLock {
                val summary = routingSummary(cascadeId)
                val resolvedCloud = isSummaryCloudRuntime(cascadeId, summary)
                for (srvId in serverIdsToDelete) {
                    runCatching {
                        deleteServerAgentMessage(
                            cascadeId = cascadeId,
                            messageId = srvId,
                            isCloud = resolvedCloud,
                            instanceUuidOverride = summary?.originInstanceUuid,
                        )
                    }
                }
            }
        }
    }

    private fun reEnqueueHeldQueueItemsAsync(
        cascadeId: String,
        heldIds: Set<String>,
    ) {
        if (heldIds.isEmpty()) return
        val itemsForCascade = orchestrationStore.queuedMessagesFor(cascadeId)
        val firstHeldIdx = itemsForCascade.indexOfFirst { it.id in heldIds }
        if (firstHeldIdx < 0) return
        syncServerQueueSuffixAsync(
            cascadeId = cascadeId,
            startingAtIndex = firstHeldIdx,
            includeLocalIds = heldIds,
        )
    }

    private fun persistQueuedMessagesAsync() {
        val snapshot = orchestrationStore.state.value.queuedMessages
        scope.launch(workDispatcher) {
            try {
                persistQueuedMessagesMutex.withLock {
                    projectionStorage.saveQueuedMessages(snapshot)
                }
            } catch (c: CancellationException) {
                throw c
            } catch (_: Throwable) {
                // Best-effort local persistence; never crash caller.
            }
        }
    }

    private fun shouldSyncQueuedMessageToServer(cascadeId: String): Boolean {
        if (isVerificationMode || cascadeId.isBlank() || isOptimisticLocalDraftId(cascadeId)) return false
        val conn = connectionStore.state.value
        if (!conn.isDeviceNetworkReachable) return false
        if (!conn.isConnected && !conn.hasPairedBackend) return false
        val summary = routingSummary(cascadeId)
        val resolvedCloud = isSummaryCloudRuntime(cascadeId, summary)
        if (conn.hasPairedBackend) {
            val hostOnline = if (resolvedCloud) {
                conn.isHostScopeOnline(AgentsHostFilterScope.AntigravityCloud)
            } else {
                isHostOnlineForSummary(summary)
            }
            if (!hostOnline) return false
        }
        return true
    }

    private fun shouldSyncQueuedMessageMutationToServer(
        item: QueuedMessageItem,
        cascadeId: String,
    ): Boolean = (item.isServerBacked || item.id in inFlightServerQueueIds.value) &&
        shouldSyncQueuedMessageToServer(cascadeId)

    private fun dispatchServerQueuedMessageAsync(
        item: QueuedMessageItem,
        cascadeId: String,
    ) {
        inFlightServerQueueIds.update { it + item.id }
        scope.launch(workDispatcher) {
            try {
                val summary = routingSummary(cascadeId)
                val resolvedCloud = isSummaryCloudRuntime(cascadeId, summary)
                val ok = sendQueuedFollowUpToServer(
                    cascadeId = cascadeId,
                    text = item.text,
                    attachments = item.attachments,
                    clientMessageId = item.clientMessageId,
                    isCloud = resolvedCloud,
                    cloudProjectId = summary?.cloudProjectId,
                    instanceUuidOverride = summary?.originInstanceUuid,
                    draftParts = item.draftParts,
                )
                if (ok) {
                    val stillExists = orchestrationStore.state.value.queuedMessages.any { it.id == item.id }
                    if (stillExists) {
                        orchestrationStore.markQueuedMessageDispatchedToServer(localId = item.id)
                        persistQueuedMessagesAsync()
                    } else {
                        item.clientMessageId?.takeIf { it.isNotBlank() }?.let { cid ->
                            pendingDeletedClientQueueIds.update { it + cid }
                        }
                    }
                } else {
                    orchestrationStore.markQueuedMessageLocalFallback(localId = item.id)
                    persistQueuedMessagesAsync()
                }
            } catch (c: CancellationException) {
                throw c
            } catch (_: Throwable) {
                orchestrationStore.markQueuedMessageLocalFallback(localId = item.id)
                persistQueuedMessagesAsync()
            } finally {
                inFlightServerQueueIds.update { it - item.id }
            }
        }
    }

    private fun suppressAndDeleteServerQueuedItem(
        item: QueuedMessageItem,
        cascadeId: String,
    ) {
        val srvId = item.serverMessageId?.trim()?.takeIf { it.isNotEmpty() }
        val cliId = item.clientMessageId?.trim()?.takeIf { it.isNotEmpty() }
        if (srvId != null) {
            pendingDeletedServerQueueIds.update { it + srvId }
        }
        if (cliId != null) {
            pendingDeletedClientQueueIds.update { it + cliId }
        }
        if (srvId != null) {
            scope.launch(workDispatcher) {
                try {
                    val summary = routingSummary(cascadeId)
                    val resolvedCloud = isSummaryCloudRuntime(cascadeId, summary)
                    deleteServerAgentMessage(
                        cascadeId = cascadeId,
                        messageId = srvId,
                        isCloud = resolvedCloud,
                        instanceUuidOverride = summary?.originInstanceUuid,
                    )
                } catch (c: CancellationException) {
                    throw c
                } catch (e: Throwable) {
                    connectionStore.recordDiagnosticEvent("delete-queued-message-failed", e.message ?: "unknown")
                }
            }
        }
    }

    private fun syncServerQueueSuffixAsync(
        cascadeId: String,
        startingAtLocalId: String? = null,
        startingAtIndex: Int? = null,
        includeLocalIds: Set<String> = emptySet(),
    ) {
        scope.launch(workDispatcher) {
            queueServerMutationMutex.withLock {
                try {
                    val currentItems = orchestrationStore.queuedMessagesFor(cascadeId)
                    val startIdx = when {
                        startingAtLocalId != null -> currentItems.indexOfFirst { it.id == startingAtLocalId }
                        startingAtIndex != null -> startingAtIndex
                        else -> 0
                    }
                    if (startIdx < 0 || startIdx >= currentItems.size) return@withLock
                    val suffix = currentItems.subList(startIdx, currentItems.size)
                        .filter { it.isServerBacked || it.id in inFlightServerQueueIds.value || it.id in includeLocalIds }
                    if (suffix.isEmpty()) return@withLock
                    val summary = routingSummary(cascadeId)
                    val resolvedCloud = isSummaryCloudRuntime(cascadeId, summary)
                    val oldServerIdsToDelete = mutableListOf<String>()
                    for (entry in suffix) {
                        val oldServerId = entry.serverMessageId?.trim()?.takeIf { it.isNotEmpty() }
                        val oldClientId = entry.clientMessageId?.trim()?.takeIf { it.isNotEmpty() }
                        val newClientId = "msg-queued-${entry.id}-r${currentTimeMillis()}"
                        inFlightServerQueueIds.update { it + entry.id }
                        if (oldServerId != null) {
                            pendingDeletedServerQueueIds.update { it + oldServerId }
                        }
                        if (oldClientId != null) {
                            pendingDeletedClientQueueIds.update { it + oldClientId }
                        }
                        // Update local clientMessageId BEFORE sending so any live StreamAgentStateUpdates
                        // echo arriving before the unary HTTP response reconciles in place without duplicates.
                        orchestrationStore.replaceQueuedMessageIdentity(
                            localId = entry.id,
                            newClientMessageId = newClientId,
                            newServerMessageId = null,
                            dispatchedToServer = true,
                        )
                        try {
                            val ok = sendQueuedFollowUpToServer(
                                cascadeId = cascadeId,
                                text = entry.text,
                                attachments = entry.attachments,
                                clientMessageId = newClientId,
                                isCloud = resolvedCloud,
                                cloudProjectId = summary?.cloudProjectId,
                                instanceUuidOverride = summary?.originInstanceUuid,
                                draftParts = entry.draftParts,
                            )
                            if (ok) {
                                if (oldServerId != null) {
                                    oldServerIdsToDelete.add(oldServerId)
                                }
                            } else {
                                orchestrationStore.replaceQueuedMessageIdentity(
                                    localId = entry.id,
                                    newClientMessageId = oldClientId ?: newClientId,
                                    newServerMessageId = oldServerId,
                                    dispatchedToServer = oldServerId != null,
                                )
                            }
                        } catch (t: Throwable) {
                            orchestrationStore.replaceQueuedMessageIdentity(
                                localId = entry.id,
                                newClientMessageId = oldClientId ?: newClientId,
                                newServerMessageId = oldServerId,
                                dispatchedToServer = oldServerId != null,
                            )
                            throw t
                        } finally {
                            inFlightServerQueueIds.update { it - entry.id }
                        }
                    }
                    persistQueuedMessagesAsync()
                    for (oldServerId in oldServerIdsToDelete) {
                        runCatching {
                            deleteServerAgentMessage(
                                cascadeId = cascadeId,
                                messageId = oldServerId,
                                isCloud = resolvedCloud,
                                instanceUuidOverride = summary?.originInstanceUuid,
                            )
                        }
                    }
                } catch (c: CancellationException) {
                    throw c
                } catch (e: Throwable) {
                    connectionStore.recordDiagnosticEvent("reorder-edit-queued-sync-failed", e.message ?: "unknown")
                }
            }
        }
    }

    private fun reconcileServerQueuedMessagesFromStream(
        cascadeId: String,
        serverQueued: List<PendingAgentMessage>,
        isCloud: Boolean,
        instanceUuidOverride: String?,
    ): Boolean {
        val currentServerIds = serverQueued.mapNotNullTo(HashSet()) { it.id.trim().takeIf(String::isNotEmpty) }
        val currentClientIds = serverQueued.mapNotNullTo(HashSet()) { it.clientMessageId?.trim()?.takeIf(String::isNotEmpty) }

        // If an item was deleted locally while its initial WHEN_IDLE send was still in-flight,
        // and the server just echoed its real message id, fire DeleteAgentMessage now to clean it up on PC.
        val suppressedClients = pendingDeletedClientQueueIds.value
        for (srv in serverQueued) {
            val srvId = srv.id.trim()
            val cliId = srv.clientMessageId?.trim()
            if (srvId.isNotEmpty() && cliId != null && cliId in suppressedClients && srvId !in pendingDeletedServerQueueIds.value) {
                pendingDeletedServerQueueIds.update { it + srvId }
                scope.launch(workDispatcher) {
                    runCatching {
                        deleteServerAgentMessage(
                            cascadeId = cascadeId,
                            messageId = srvId,
                            isCloud = isCloud,
                            instanceUuidOverride = instanceUuidOverride,
                        )
                    }
                }
            }
        }

        // Clear suppression entries once the server confirms they are gone.
        pendingDeletedServerQueueIds.update { prev -> prev.filterTo(HashSet()) { it in currentServerIds } }
        pendingDeletedClientQueueIds.update { prev -> prev.filterTo(HashSet()) { it in currentClientIds } }

        val heldIds = heldForEditServerQueueIdsByCascadeId.value[cascadeId].orEmpty()
        val changed = orchestrationStore.reconcileServerPendingQueuedMessages(
            cascadeId = cascadeId,
            serverMessages = serverQueued,
            inFlightLocalIds = inFlightServerQueueIds.value + heldIds,
            suppressedServerIds = pendingDeletedServerQueueIds.value,
            suppressedClientIds = pendingDeletedClientQueueIds.value,
        )
        if (changed) {
            persistQueuedMessagesAsync()
        }
        return changed
    }

    /**
     * Dispatches a single queued follow-up message directly to the host with
     * `MESSAGE_DELIVERY_STRATEGY_WHEN_IDLE` so PC Desktop / Antigravity Browser / Cloud hold and
     * synchronize it across devices without creating a premature confirmed timeline bubble.
     */
    @Throws(Throwable::class)
    public suspend fun sendQueuedFollowUpToServer(
        cascadeId: String,
        text: String,
        attachments: List<ComposerAttachmentChip> = emptyList(),
        clientMessageId: String? = null,
        modelId: String = settingsStore.state.value.effectiveModelIdFor(cascadeId),
        effort: ThinkingEffortLevel = settingsStore.state.value.effectiveEffortFor(cascadeId),
        mode: CascadeExecutionMode = settingsStore.state.value.selectedMode,
        agentPersona: String = settingsStore.state.value.selectedAgentPersona,
        isCloud: Boolean? = null,
        cloudProjectId: String? = null,
        permissionPreset: AgentPermissionPreset? = null,
        instanceUuidOverride: String? = null,
        draftParts: List<ComposerDraftPart> = emptyList(),
    ): Boolean {
        val targetCid = cascadeId.trim()
        if (isVerificationMode || targetCid.isEmpty() || isOptimisticLocalDraftId(targetCid)) return false
        val client = connectionStore.activeClient() ?: return false
        val summary = routingSummary(targetCid)
        val resolvedCloud = isCloud ?: isSummaryCloudRuntime(targetCid, summary)
        val pinnedTarget = if (resolvedCloud) {
            instanceUuidOverride?.trim()?.takeIf { it.isNotEmpty() }
        } else {
            instanceUuidOverride?.trim()?.takeIf { it.isNotEmpty() }
                ?: summary?.originInstanceUuid?.trim()?.takeIf { it.isNotEmpty() }
                ?: connectionStore.state.value.activeHost?.instanceId?.trim()?.takeIf { it.isNotEmpty() }
        }
        if (!resolvedCloud) {
            val profile = client.capabilityProfile(pinnedTarget)
            val stripped = profile.strippedFieldsByMethod["SendUserCascadeMessage"].orEmpty()
            if ("deliveryStrategy" in stripped || "delivery_strategy" in stripped) {
                return false
            }
        }
        val matchedModel = settingsStore.state.value.models.firstOrNull { it.containsModelId(modelId) }
        val resolvedModelId = matchedModel?.resolvedModelId(effort) ?: modelId
        val resolvedIsAlias = matchedModel?.resolvedIsModelAlias(effort) ?: !resolvedModelId.startsWith("MODEL_")
        val resolvedPermission = permissionPreset
            ?: effectivePermissionPresetFor(cascadeId = targetCid, isRemote = resolvedCloud)
        val knownSlash = resolveKnownSlashCommandsForSend(
            message = text,
            attachments = attachments,
            isCloud = resolvedCloud,
            workspaceUri = summary?.workspaceUri.orEmpty(),
            cascadeId = targetCid,
            instanceUuidOverride = pinnedTarget,
            allowHydration = false,
        )
        client.sendUserCascadeMessage(
            cascadeId = targetCid,
            message = text,
            attachments = attachments,
            modelId = resolvedModelId,
            effort = effort,
            mode = mode,
            agentPersona = agentPersona,
            isCloud = resolvedCloud,
            permissionPreset = resolvedPermission,
            instanceUuidOverride = pinnedTarget,
            isModelAlias = resolvedIsAlias,
            deliveryStrategy = MessageDeliveryStrategy.WHEN_IDLE,
            clientMessageId = clientMessageId,
            knownSlashCommands = knownSlash,
            draftParts = draftParts,
        )
        return true
    }

    /**
     * Deletes a server-queued or pending Steer message via `DeleteAgentMessage` on Desktop or Cloud.
     */
    @Throws(Throwable::class)
    public suspend fun deleteServerAgentMessage(
        cascadeId: String,
        messageId: String,
        isCloud: Boolean? = null,
        instanceUuidOverride: String? = null,
    ): Boolean {
        val cleanCid = cascadeId.trim()
        val cleanMsgId = messageId.trim()
        if (isVerificationMode || cleanCid.isEmpty() || cleanMsgId.isEmpty()) return false
        val client = connectionStore.activeClient() ?: return false
        val summary = routingSummary(cleanCid)
        val resolvedCloud = isCloud ?: isSummaryCloudRuntime(cleanCid, summary)
        val targetUuid = instanceUuidOverride?.trim()?.takeIf { it.isNotEmpty() }
            ?: summary?.originInstanceUuid?.trim()?.takeIf { it.isNotEmpty() }
        client.deleteAgentMessage(
            cascadeId = cleanCid,
            messageId = cleanMsgId,
            isCloud = resolvedCloud,
            instanceUuidOverride = targetUuid,
        )
        return true
    }

    /**
     * Removes an ephemeral "Unsent · Re-edit" tombstone and restores its text underneath any
     * existing composer draft (never overwriting what the user is currently typing).
     */
    public fun reEditUnsentQueuedMessage(
        tombstoneId: String,
        cascadeId: String = chatStore.state.value.activeCascadeId,
    ): UnsentQueuedTombstone? {
        val tombstone = orchestrationStore.reEditUnsentTombstone(tombstoneId) ?: return null
        cancelUnsentTombstoneAutoDismiss(tombstone.id)
        val targetCid = cascadeId.ifBlank { tombstone.cascadeId.ifBlank { chatStore.state.value.activeCascadeId } }
        val activeCid = chatStore.state.value.activeCascadeId
        if (targetCid == activeCid || targetCid.isBlank()) {
            val currentDraft = chatStore.draftOf(targetCid)
            val (restoredDraft, aboveAttachments) = currentDraft.restoring(
                message = tombstone.text,
                userInputItems = if (tombstone.draftParts.isNotEmpty()) {
                    ComposerDraft.of(tombstone.draftParts).toUserInputItems()
                } else {
                    emptyList()
                },
                attachments = tombstone.attachments,
                known = knownCommands(),
            )
            chatStore.setDraft(targetCid, restoredDraft)
            for (chip in aboveAttachments) {
                workspaceStore.addComposerChip(chip)
            }
        } else {
            for (chip in tombstone.attachments.filter { it.isAboveTextAttachment }) {
                workspaceStore.addComposerChip(chip)
            }
        }
        return tombstone
    }

    public fun dismissUnsentQueuedTombstone(tombstoneId: String): Boolean {
        cancelUnsentTombstoneAutoDismiss(tombstoneId)
        return orchestrationStore.dismissUnsentTombstone(tombstoneId)
    }

    public fun clearUnsentQueuedTombstones(cascadeId: String = chatStore.state.value.activeCascadeId) {
        orchestrationStore.clearUnsentTombstones(cascadeId = cascadeId)
        pruneInactiveUnsentTombstoneAutoDismissJobs()
    }

    private fun scheduleUnsentTombstoneAutoDismiss(tombstoneId: String) {
        cancelUnsentTombstoneAutoDismiss(tombstoneId)
        val delayMs = unsentTombstoneAutoDismissDelayMs
        if (delayMs <= 0L) return
        val job = scope.launch {
            try {
                delay(delayMs)
                orchestrationStore.dismissUnsentTombstone(tombstoneId)
                val currentJob = coroutineContext[Job]
                unsentTombstoneDismissJobs.update { prev ->
                    if (prev[tombstoneId] == currentJob) prev - tombstoneId else prev
                }
            } catch (c: CancellationException) {
                throw c
            } catch (_: Throwable) {
                // Best-effort ephemeral UI cleanup; never propagate uncaught exceptions.
            }
        }
        unsentTombstoneDismissJobs.update { it + (tombstoneId to job) }
    }

    private fun cancelUnsentTombstoneAutoDismiss(tombstoneId: String) {
        var existing: Job? = null
        unsentTombstoneDismissJobs.update { prev ->
            existing = prev[tombstoneId]
            if (existing == null) prev else prev - tombstoneId
        }
        existing?.cancel()
    }

    private fun pruneInactiveUnsentTombstoneAutoDismissJobs() {
        val activeIds = orchestrationStore.state.value.unsentQueuedTombstones
            .asSequence()
            .map { it.id }
            .toHashSet()
        var staleJobs: List<Job> = emptyList()
        unsentTombstoneDismissJobs.update { prev ->
            if (prev.isEmpty()) {
                staleJobs = emptyList()
                prev
            } else {
                val stale = mutableListOf<Job>()
                val remaining = LinkedHashMap<String, Job>(prev.size)
                for ((id, job) in prev) {
                    if (id in activeIds) {
                        remaining[id] = job
                    } else {
                        stale.add(job)
                    }
                }
                staleJobs = stale
                if (stale.isEmpty()) prev else remaining
            }
        }
        staleJobs.forEach { it.cancel() }
    }

    private fun cancelAllUnsentTombstoneAutoDismissJobs() {
        var jobs: List<Job> = emptyList()
        unsentTombstoneDismissJobs.update { prev ->
            jobs = prev.values.toList()
            emptyMap()
        }
        jobs.forEach { it.cancel() }
    }

    public fun queuedSlotsFor(cascadeId: String = chatStore.state.value.activeCascadeId): List<QueuedMessageSlot> =
        orchestrationStore.queuedSlotsFor(cascadeId = cascadeId)

    public fun isEditingQueuedMessage(cascadeId: String = chatStore.state.value.activeCascadeId): Boolean =
        orchestrationStore.isEditingQueuedMessage(cascadeId = cascadeId)

    private val refusedInComposer by lazy {
        RefusedMessageInComposer(chatStore, workspaceStore, ::knownCommands, orchestrationStore::isEditingQueuedMessage)
    }

    private fun optimisticSendWindowMs(isCloud: Boolean): Long =
        if (isCloud) 150_000L else 90_000L

    @Throws(Throwable::class)
    public suspend fun sendMessage(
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
        permissionPreset: AgentPermissionPreset? = null,
        instanceUuidOverride: String? = null,
        isOptimisticDraft: Boolean = false,
        localProjectId: String? = null,
        deliveryStrategy: MessageDeliveryStrategy = MessageDeliveryStrategy.UNSPECIFIED,
        preserveDraftInput: Boolean = false,
        clientMessageId: String? = null,
        selectedBranchName: String? = null,
        createNewWorktree: Boolean = false,
        draftParts: List<ComposerDraftPart> = emptyList(),
    ): SendMessageOutcome {
        val streamEpochAtSend = liveChatStreamEpoch.value
        // Sent from the composer as it came back, it is the refused message again and not a second one.
        val refusedMessage = if (preserveDraftInput) null else refusedInComposer.matching(cascadeId, message, attachments)
        if (cascadeId.isNotBlank()) {
            clearNotificationStateForCascade(cascadeId)
        }
        if (message.isNotBlank() || attachments.isNotEmpty()) {
            notifyUserTaskDispatched()
        }
        val effectiveIsCloud = isCloud || !cloudProjectId.isNullOrBlank()
        val optimisticWindowMs = optimisticSendWindowMs(effectiveIsCloud)
        val autoPinEnabled = workspaceStore.state.value.displayOptions.autoPinOnMessage
        val preSendSummary = if (cascadeId.isNotBlank()) {
            routingSummary(cascadeId)
        } else {
            null
        }
        val wasAlreadyPinnedOnServer = !isOptimisticDraft &&
            !cascadeId.startsWith("cas-") &&
            !cascadeId.startsWith("cascade-new-") &&
            (preSendSummary?.isPinned == true)
        val effectiveLocalProjectId = if (effectiveIsCloud) {
            null
        } else {
            localProjectId?.takeIf { it.isNotBlank() }
                ?: resolveLocalProjectIdFromStores(
                    cascadeId = cascadeId,
                    workspaceUri = workspaceUri,
                    instanceUuid = instanceUuidOverride,
                )
        }
        val isBrandNewConversation = isOptimisticDraft ||
            cascadeId.isBlank() ||
            cascadeId.startsWith("cas-") ||
            cascadeId.startsWith("cascade-new-")
        val pendingDraftPermissionOverride: AgentPermissionPreset? = if (isBrandNewConversation) {
            val s = settingsStore.state.value
            val explicitDraft = if (effectiveIsCloud) s.draftRemotePermissionOverride else s.draftLocalPermissionOverride
            val fromDraftKey = cascadeId.takeIf { it.isNotBlank() }?.let { s.conversationPermissionPresets[it] }
            val candidate = explicitDraft ?: fromDraftKey ?: permissionPreset
            val globalPreset = s.permissionPresetFor(isRemote = effectiveIsCloud)
            candidate?.resolveForRuntime(isRemote = effectiveIsCloud)?.takeIf { it != globalPreset }
        } else {
            null
        }
        val resolvedPermissionPreset = permissionPreset
            ?: effectivePermissionPresetFor(cascadeId = cascadeId.ifBlank { null }, isRemote = effectiveIsCloud)
        if (cascadeId.isNotBlank()) {
            if (effectiveIsCloud) {
                knownCloudCascadeIds.update { it + cascadeId }
            }
            if (autoPinEnabled) {
                conversationSyncStore.setPinned(cascadeId, isPinned = true, recordOverride = true)
            }
            optimisticSendActiveUntilMsByCascadeId.update { it + (cascadeId to (currentTimeMillis() + optimisticWindowMs)) }
            conversationSyncStore.protectSummaryTemporarily(cascadeId, ttlMs = optimisticWindowMs)
        }
        val immediateClient = connectionStore.activeClient()
        val shouldAwaitClient = immediateClient == null &&
            !isVerificationMode &&
            connectionStore.state.value.isConnecting
        val isReachable = connectionStore.state.value.isDeviceNetworkReachable
        val matchedModel = settingsStore.state.value.models.firstOrNull { it.containsModelId(modelId) }
        val resolvedModelId = matchedModel?.resolvedModelId(effort) ?: modelId
        val resolvedIsAlias = matchedModel?.resolvedIsModelAlias(effort) ?: !resolvedModelId.startsWith("MODEL_")
        val existingSummary = if (cascadeId.isNotBlank()) {
            conversationSyncStore.state.value.summaries.firstOrNull {
                it.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, cascadeId)
            }
        } else {
            null
        }
        if (!effectiveIsCloud) {
            activeLocalSendCount.update { it + 1 }
        }
        // Always pin an explicit target host UUID for local-host sends (never persist null into the
        // DurableOutbox) so a message queued for offline Host A can NEVER leak onto online Host B.
        val connAtSend = connectionStore.state.value
        val pinnedLocalInstanceUuid: String? = if (effectiveIsCloud) {
            instanceUuidOverride?.trim()?.takeIf { it.isNotEmpty() }
        } else {
            instanceUuidOverride?.trim()?.takeIf { it.isNotEmpty() }
                ?: preSendSummary?.originInstanceUuid?.trim()?.takeIf { it.isNotEmpty() }
                ?: (connAtSend.selectedHostScope as? AgentsHostFilterScope.LocalHost)?.id?.trim()?.takeIf { it.isNotEmpty() }
                ?: connAtSend.activeHost?.instanceId?.trim()?.takeIf { it.isNotEmpty() }
        }
        val trimmedSelectedBranch = selectedBranchName?.trim()?.takeIf { it.isNotEmpty() }
        val cachedBranchesAtSend = if (!effectiveIsCloud && workspaceUri.isNotBlank()) {
            workspaceStore.cachedRepoBranches(workspaceUri, pinnedLocalInstanceUuid)
                ?: workspaceStore.cachedRepoBranches(workspaceUri, instanceUuidOverride)
        } else {
            null
        }
        val currentCheckoutBranch = cachedBranchesAtSend?.currentBranchName
            ?: resolveActiveBranchForWorkspace(workspaceUri, pinnedLocalInstanceUuid)
        val resolvedWorktreeBaseBranch: String? = if (isBrandNewConversation && !effectiveIsCloud && workspaceUri.isNotBlank()) {
            val shouldCreateWorktree = createNewWorktree || (
                trimmedSelectedBranch != null &&
                    !currentCheckoutBranch.isNullOrBlank() &&
                    trimmedSelectedBranch != currentCheckoutBranch.trim()
                )
            if (shouldCreateWorktree) {
                trimmedSelectedBranch ?: currentCheckoutBranch ?: "main"
            } else {
                null
            }
        } else {
            null
        }
        val isUnassignedSend = workspaceUri.isBlank() && cloudProjectId.isNullOrBlank() && effectiveLocalProjectId.isNullOrBlank()
        val effectiveSentBranchName = if (isUnassignedSend) {
            ""
        } else {
            trimmedSelectedBranch
                ?: preSendSummary?.branchName?.trim()?.takeIf { it.isNotEmpty() }
                ?: currentCheckoutBranch?.trim()?.takeIf { it.isNotEmpty() }
                ?: ""
        }
        val effectiveWorkspaceUriForSend = if (
            resolvedWorktreeBaseBranch != null && (isVerificationMode || immediateClient == null)
        ) {
            val slug = resolvedWorktreeBaseBranch.replace(Regex("[^A-Za-z0-9._-]+"), "-").trim('-').ifEmpty { "worktree" }
            "${workspaceUri.trimEnd('/')}-wt/$slug"
        } else {
            workspaceUri
        }
        var allocatedWorktreeDirUri: String? = null
        val knownSlashCommandsForSend = resolveKnownSlashCommandsForSend(
            message = message,
            attachments = attachments,
            isCloud = effectiveIsCloud,
            workspaceUri = effectiveWorkspaceUriForSend,
            cascadeId = cascadeId,
            instanceUuidOverride = pinnedLocalInstanceUuid,
            allowHydration = true,
        )
        val interactiveCascadeId = cascadeId.takeIf { it.isNotBlank() }
        activeInteractiveRequestCount.update { it + 1 }
        val outcome = try {
            chatStore.sendMessageWithDeferredClient(
            client = immediateClient,
            cascadeId = cascadeId,
            message = message,
            workspaceUri = effectiveWorkspaceUriForSend,
            attachments = attachments,
            modelId = resolvedModelId,
            effort = effort,
            mode = mode,
            agentPersona = agentPersona,
            isCloud = effectiveIsCloud,
            cloudProjectId = cloudProjectId,
            localProjectId = if (resolvedWorktreeBaseBranch != null) null else effectiveLocalProjectId,
            permissionPreset = resolvedPermissionPreset,
            instanceUuidOverride = pinnedLocalInstanceUuid,
            isDeviceNetworkReachable = isReachable,
            isOptimisticDraft = isOptimisticDraft,
            isVerificationMode = isVerificationMode,
            isModelAlias = resolvedIsAlias,
            knownStepCount = existingSummary?.stepCount ?: 0,
            deliveryStrategy = deliveryStrategy,
            preserveDraftInput = preserveDraftInput,
            knownSlashCommands = knownSlashCommandsForSend,
            onCascadeIdAllocated = { oldId, newId ->
                if (newId.isNotBlank() && newId != oldId) {
                    conversationSyncStore.replaceCascadeId(oldId, newId)
                    rememberSentConversationRuntime(
                        cascadeId = newId,
                        workspaceUri = allocatedWorktreeDirUri ?: effectiveWorkspaceUriForSend,
                        projectWorkspaceUri = workspaceUri,
                        isCloud = effectiveIsCloud,
                        branchName = effectiveSentBranchName,
                        cloudProjectId = cloudProjectId,
                        localProjectId = if (resolvedWorktreeBaseBranch != null) null else effectiveLocalProjectId,
                        originInstanceUuid = pinnedLocalInstanceUuid,
                    )
                    orchestrationStore.migrateCascadeId(oldId, newId)
                    settingsStore.migrateConversationModelSelection(oldId, newId)
                    optimisticSendActiveUntilMsByCascadeId.update { prev ->
                        val carried = prev[oldId] ?: (currentTimeMillis() + optimisticWindowMs)
                        (prev - oldId) + (newId to carried)
                    }
                    if (effectiveIsCloud || oldId in knownCloudCascadeIds.value) {
                        knownCloudCascadeIds.update { (it - oldId) + newId }
                    }
                    val migratedSummary = conversationSyncStore.state.value.summaries
                        .firstOrNull { it.cascadeId == newId }
                    if (migratedSummary != null && !isVerificationMode) {
                        scope.launch {
                            try {
                                conversationSyncStore.persistHostShardForSummary(
                                    host = connectionStore.state.value.activeHost,
                                    summary = migratedSummary,
                                )
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Throwable) {
                                // Best-effort host shard persistence after cascade ID allocation.
                            }
                        }
                    }
                }
            },
            onInFlightSendReadyForStream = { readyCid ->
                optimisticSendActiveUntilMsByCascadeId.update { it + (readyCid to (currentTimeMillis() + optimisticWindowMs)) }
                conversationSyncStore.protectSummaryTemporarily(readyCid, ttlMs = optimisticWindowMs)
                if (!didAnotherChatTakeStream(readyCid, streamEpochAtSend)) {
                    startLiveChatStreamInternal(
                        cascadeId = readyCid,
                        isCloud = effectiveIsCloud,
                        instanceUuidOverride = instanceUuidOverride,
                    )
                }
            },
            clientMessageId = clientMessageId ?: refusedMessage?.clientMessageId,
            createWorktreeBaseBranch = if (!isVerificationMode && immediateClient != null) resolvedWorktreeBaseBranch else null,
            onWorktreeCreated = { createdWorktree ->
                allocatedWorktreeDirUri = createdWorktree.worktreeDirUri
                workspaceStore.invalidateRepoBranches(workspaceUri, instanceUuidOverride)
                scope.launch {
                    try {
                        refreshRepoBranches(
                            repoUri = workspaceUri,
                            instanceUuidOverride = instanceUuidOverride,
                            forceRefresh = true,
                        )
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Throwable) {
                        // Best-effort refresh after creating a new worktree.
                    }
                }
            },
            draftPermissionOverrideToSync = pendingDraftPermissionOverride,
            draftParts = draftParts,
            findMissingSkill = if (effectiveIsCloud) {
                null
            } else {
                {
                    findMissingSkill(
                        message = message,
                        attachments = attachments,
                        workspaceUri = effectiveWorkspaceUriForSend,
                        cascadeId = cascadeId,
                        instanceUuidOverride = pinnedLocalInstanceUuid,
                    )
                }
            },
            resolveClient = if (shouldAwaitClient) ({ awaitActiveClientIfConnecting() }) else null,
            isDeviceNetworkReachableProvider = { connectionStore.state.value.isDeviceNetworkReachable },
            onBeforeNetworkDispatch = {
                preemptNonTargetPreloads(
                    keepCascadeId = interactiveCascadeId,
                    targetCascadeId = interactiveCascadeId,
                )
            },
        )
        } finally {
            activeInteractiveRequestCount.update { (it - 1).coerceAtLeast(0) }
            if (!effectiveIsCloud) {
                activeLocalSendCount.update { (it - 1).coerceAtLeast(0) }
            }
        }
        withContext(workDispatcher) {
            applySendMessageOutcome(
                originalCascadeId = cascadeId,
                outcome = outcome,
                isCloud = effectiveIsCloud,
                instanceUuidOverride = instanceUuidOverride,
                autoPinEnabled = autoPinEnabled,
                shouldSyncAutoPin = autoPinEnabled && !wasAlreadyPinnedOnServer,
                previousPinned = wasAlreadyPinnedOnServer,
                draftPermissionOverrideToSync = pendingDraftPermissionOverride,
            )
        }
        if (!preserveDraftInput && outcome.wasRefused) refusedInComposer.putBack(outcome.resolvedCascadeId)
        if (isInteractiveDemoMode) answerInDemo(outcome.resolvedCascadeId)
        return outcome
    }

    /**
     * Mid-turn Steer (`MESSAGE_DELIVERY_STRATEGY_NEXT_INVOCATION`): dispatches the user's message
     * immediately so the backend injects it before the next model invocation without hard-killing
     * the currently running tool call.
     */
    @Throws(Throwable::class)
    public suspend fun steerMessage(
        cascadeId: String,
        message: String,
        workspaceUri: String = "",
        attachments: List<ComposerAttachmentChip> = emptyList(),
        modelId: String = settingsStore.state.value.effectiveModelIdFor(cascadeId),
        effort: ThinkingEffortLevel = settingsStore.state.value.effectiveEffortFor(cascadeId),
        mode: CascadeExecutionMode = settingsStore.state.value.selectedMode,
        agentPersona: String = settingsStore.state.value.selectedAgentPersona,
        isCloud: Boolean = false,
        cloudProjectId: String? = null,
        permissionPreset: AgentPermissionPreset? = null,
        instanceUuidOverride: String? = null,
        preserveDraftInput: Boolean = false,
        draftParts: List<ComposerDraftPart> = emptyList(),
    ): SendMessageOutcome = sendMessage(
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
        permissionPreset = permissionPreset,
        instanceUuidOverride = instanceUuidOverride,
        isOptimisticDraft = false,
        deliveryStrategy = MessageDeliveryStrategy.NEXT_INVOCATION,
        preserveDraftInput = preserveDraftInput,
        draftParts = draftParts,
    )

    /**
     * Promotes a queued follow-up item out of the local queue and immediately dispatches it:
     * uses `MESSAGE_DELIVERY_STRATEGY_NEXT_INVOCATION` (Steer) if the conversation is currently
     * streaming, or standard immediate delivery if the conversation is already idle.
     * Always preserves any in-progress text in the composer draft.
     */
    @Throws(Throwable::class)
    public suspend fun steerQueuedMessage(
        queuedId: String,
        cascadeId: String = chatStore.state.value.activeCascadeId,
        workspaceUri: String = "",
        modelId: String = settingsStore.state.value.effectiveModelIdFor(cascadeId),
        effort: ThinkingEffortLevel = settingsStore.state.value.effectiveEffortFor(cascadeId),
        mode: CascadeExecutionMode = settingsStore.state.value.selectedMode,
        agentPersona: String = settingsStore.state.value.selectedAgentPersona,
        isCloud: Boolean? = null,
        cloudProjectId: String? = null,
        permissionPreset: AgentPermissionPreset? = null,
        instanceUuidOverride: String? = null,
    ): SendMessageOutcome? {
        val queued = orchestrationStore.takeQueuedMessage(queuedId) ?: return null
        persistQueuedMessagesAsync()
        val targetCid = queued.cascadeId.ifBlank { cascadeId.ifBlank { chatStore.state.value.activeCascadeId } }
        val summary = routingSummary(targetCid)
        val resolvedCloud = isCloud ?: isSummaryCloudRuntime(targetCid, summary)
        val strategy = if (isCascadeActivelyStreaming(targetCid)) {
            MessageDeliveryStrategy.NEXT_INVOCATION
        } else {
            MessageDeliveryStrategy.UNSPECIFIED
        }
        val oldServerId = queued.serverMessageId?.trim()?.takeIf { it.isNotEmpty() }
        val oldClientId = queued.clientMessageId?.trim()?.takeIf { it.isNotEmpty() }
        if (oldServerId != null) pendingDeletedServerQueueIds.update { it + oldServerId }
        if (oldClientId != null && queued.isServerBacked) pendingDeletedClientQueueIds.update { it + oldClientId }
        return try {
            val outcome = sendMessage(
                cascadeId = targetCid,
                message = queued.text,
                workspaceUri = workspaceUri.ifBlank { summary?.workspaceUri.orEmpty() },
                attachments = queued.attachments,
                modelId = modelId,
                effort = effort,
                mode = mode,
                agentPersona = agentPersona,
                isCloud = resolvedCloud,
                cloudProjectId = cloudProjectId ?: summary?.cloudProjectId,
                permissionPreset = permissionPreset ?: effectivePermissionPresetFor(cascadeId = targetCid, isRemote = resolvedCloud),
                instanceUuidOverride = instanceUuidOverride ?: summary?.originInstanceUuid,
                isOptimisticDraft = false,
                deliveryStrategy = strategy,
                preserveDraftInput = true,
                draftParts = queued.draftParts,
            )
            if (oldServerId != null) {
                runCatching {
                    deleteServerAgentMessage(
                        cascadeId = targetCid,
                        messageId = oldServerId,
                        isCloud = resolvedCloud,
                        instanceUuidOverride = instanceUuidOverride ?: summary?.originInstanceUuid,
                    )
                }
            }
            outcome
        } catch (c: CancellationException) {
            if (oldServerId != null) pendingDeletedServerQueueIds.update { it - oldServerId }
            if (oldClientId != null) pendingDeletedClientQueueIds.update { it - oldClientId }
            orchestrationStore.reinsertQueuedMessage(item = queued, cascadeId = targetCid, index = 0)
            persistQueuedMessagesAsync()
            throw c
        } catch (e: Throwable) {
            if (oldServerId != null) pendingDeletedServerQueueIds.update { it - oldServerId }
            if (oldClientId != null) pendingDeletedClientQueueIds.update { it - oldClientId }
            orchestrationStore.reinsertQueuedMessage(item = queued, cascadeId = targetCid, index = 0)
            persistQueuedMessagesAsync()
            throw e
        }
    }

    /**
     * Immediately dispatches all queued follow-up messages for [cascadeId] in order ("Send now").
     * Pauses without sending while the user is actively editing a queued message for [cascadeId].
     */
    @Throws(Throwable::class)
    public suspend fun steerAllQueuedMessages(
        cascadeId: String = chatStore.state.value.activeCascadeId,
        workspaceUri: String = "",
        modelId: String = settingsStore.state.value.effectiveModelIdFor(cascadeId),
        effort: ThinkingEffortLevel = settingsStore.state.value.effectiveEffortFor(cascadeId),
        mode: CascadeExecutionMode = settingsStore.state.value.selectedMode,
        agentPersona: String = settingsStore.state.value.selectedAgentPersona,
        isCloud: Boolean? = null,
        cloudProjectId: String? = null,
        permissionPreset: AgentPermissionPreset? = null,
        instanceUuidOverride: String? = null,
    ): List<SendMessageOutcome> {
        val targetCid = cascadeId.ifBlank { chatStore.state.value.activeCascadeId }
        if (targetCid.isBlank() || orchestrationStore.isEditingQueuedMessage(targetCid)) {
            return emptyList()
        }
        clearUnsentQueuedTombstones(targetCid)
        val outcomes = mutableListOf<SendMessageOutcome>()
        while (true) {
            if (orchestrationStore.isEditingQueuedMessage(targetCid)) break
            val next = orchestrationStore.dequeueNextFollowUp(targetCid) ?: break
            persistQueuedMessagesAsync()
            val summary = routingSummary(targetCid)
            val resolvedCloud = isCloud ?: isSummaryCloudRuntime(targetCid, summary)
            val strategy = if (isCascadeActivelyStreaming(targetCid)) {
                MessageDeliveryStrategy.NEXT_INVOCATION
            } else {
                MessageDeliveryStrategy.UNSPECIFIED
            }
            val oldServerId = next.serverMessageId?.trim()?.takeIf { it.isNotEmpty() }
            val oldClientId = next.clientMessageId?.trim()?.takeIf { it.isNotEmpty() }
            if (oldServerId != null) pendingDeletedServerQueueIds.update { it + oldServerId }
            if (oldClientId != null && next.isServerBacked) pendingDeletedClientQueueIds.update { it + oldClientId }
            try {
                val outcome = sendMessage(
                    cascadeId = targetCid,
                    message = next.text,
                    workspaceUri = workspaceUri.ifBlank { summary?.workspaceUri.orEmpty() },
                    attachments = next.attachments,
                    modelId = modelId,
                    effort = effort,
                    mode = mode,
                    agentPersona = agentPersona,
                    isCloud = resolvedCloud,
                    cloudProjectId = cloudProjectId ?: summary?.cloudProjectId,
                    permissionPreset = permissionPreset ?: effectivePermissionPresetFor(cascadeId = targetCid, isRemote = resolvedCloud),
                    instanceUuidOverride = instanceUuidOverride ?: summary?.originInstanceUuid,
                    isOptimisticDraft = false,
                    deliveryStrategy = strategy,
                    preserveDraftInput = true,
                    draftParts = next.draftParts,
                )
                if (oldServerId != null) {
                    runCatching {
                        deleteServerAgentMessage(
                            cascadeId = targetCid,
                            messageId = oldServerId,
                            isCloud = resolvedCloud,
                            instanceUuidOverride = instanceUuidOverride ?: summary?.originInstanceUuid,
                        )
                    }
                }
                outcomes.add(outcome)
            } catch (c: CancellationException) {
                if (oldServerId != null) pendingDeletedServerQueueIds.update { it - oldServerId }
                if (oldClientId != null) pendingDeletedClientQueueIds.update { it - oldClientId }
                orchestrationStore.reinsertQueuedMessage(item = next, cascadeId = targetCid, index = 0)
                persistQueuedMessagesAsync()
                throw c
            } catch (e: Throwable) {
                if (oldServerId != null) pendingDeletedServerQueueIds.update { it - oldServerId }
                if (oldClientId != null) pendingDeletedClientQueueIds.update { it - oldClientId }
                orchestrationStore.reinsertQueuedMessage(item = next, cascadeId = targetCid, index = 0)
                persistQueuedMessagesAsync()
                throw e
            }
        }
        return outcomes
    }

    /**
     * Automatically flushes the next queued follow-up for [cascadeId] once the turn becomes idle
     * and the target host is online, without disturbing any in-progress draft in the composer.
     * Pauses drain while a queued message for [cascadeId] is being edited in place.
     */
    @Throws(Throwable::class)
    public suspend fun flushNextQueuedMessageIfIdle(
        cascadeId: String = chatStore.state.value.activeCascadeId,
        workspaceUri: String = "",
        modelId: String = settingsStore.state.value.effectiveModelIdFor(cascadeId),
        effort: ThinkingEffortLevel = settingsStore.state.value.effectiveEffortFor(cascadeId),
        mode: CascadeExecutionMode = settingsStore.state.value.selectedMode,
        agentPersona: String = settingsStore.state.value.selectedAgentPersona,
        isCloud: Boolean? = null,
        cloudProjectId: String? = null,
        permissionPreset: AgentPermissionPreset? = null,
        instanceUuidOverride: String? = null,
    ): SendMessageOutcome? {
        val targetCid = cascadeId.ifBlank { chatStore.state.value.activeCascadeId }
        if (targetCid.isBlank() || isCascadeActivelyStreaming(targetCid)) return null
        if (orchestrationStore.isEditingQueuedMessage(targetCid)) return null
        if (chatStore.hasInFlightSend(targetCid)) return null
        val chatSnap = chatStore.state.value
        if (chatSnap.pendingWaitingStepsFor(targetCid).isNotEmpty()) return null
        if (chatSnap.retryingOutboxByCascadeId.containsKey(targetCid) ||
            chatSnap.lastFailedSendByCascadeId.containsKey(targetCid) ||
            chatSnap.stepsByCascadeId[targetCid].orEmpty().any { it.isQueuedInOutbox }
        ) return null
        val connState = connectionStore.state.value
        if (!connState.isDeviceNetworkReachable) return null
        val summary = conversationSyncStore.state.value.summaries.firstOrNull {
            it.cascadeId == targetCid || AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, targetCid)
        }
        if (summary?.status == CortexStepStatus.WAITING ||
            summary?.status == CortexStepStatus.BLOCKED ||
            summary?.status == CortexStepStatus.PENDING ||
            summary?.status == CortexStepStatus.ERROR
        ) return null
        val resolvedCloud = isCloud ?: isSummaryCloudRuntime(targetCid, summary)
        if (!isVerificationMode && connState.hasPairedBackend) {
            val hostOnline = if (resolvedCloud) {
                connState.isHostScopeOnline(AgentsHostFilterScope.AntigravityCloud)
            } else {
                isHostOnlineForSummary(summary)
            }
            if (!hostOnline) return null
        }
        clearUnsentQueuedTombstones(targetCid)
        val next = orchestrationStore.dequeueNextLocalFollowUp(
            cascadeId = targetCid,
            excludedIds = inFlightServerQueueIds.value + heldForEditServerQueueIdsByCascadeId.value[targetCid].orEmpty(),
        ) ?: return null
        persistQueuedMessagesAsync()
        return sendMessage(
            cascadeId = targetCid,
            message = next.text,
            workspaceUri = workspaceUri.ifBlank { summary?.workspaceUri.orEmpty() },
            attachments = next.attachments,
            modelId = modelId,
            effort = effort,
            mode = mode,
            agentPersona = agentPersona,
            isCloud = resolvedCloud,
            cloudProjectId = cloudProjectId ?: summary?.cloudProjectId,
            permissionPreset = permissionPreset ?: effectivePermissionPresetFor(cascadeId = targetCid, isRemote = resolvedCloud),
            instanceUuidOverride = instanceUuidOverride ?: summary?.originInstanceUuid,
            isOptimisticDraft = false,
            deliveryStrategy = MessageDeliveryStrategy.UNSPECIFIED,
            preserveDraftInput = true,
            clientMessageId = next.clientMessageId ?: "msg-queued-${next.id}",
            draftParts = next.draftParts,
        )
    }

    @Throws(Throwable::class)
    public suspend fun retryLastFailedMessage(cascadeId: String): SendMessageOutcome? {
        val effectiveCid = cascadeId.ifBlank { chatStore.state.value.activeCascadeId }
        val failed = chatStore.state.value.lastFailedSendByCascadeId[effectiveCid] ?: return null
        val streamEpochAtSend = liveChatStreamEpoch.value
        val retryWindowMs = optimisticSendWindowMs(failed.isCloud)
        if (effectiveCid.isNotBlank()) {
            optimisticSendActiveUntilMsByCascadeId.update { it + (effectiveCid to (currentTimeMillis() + retryWindowMs)) }
            conversationSyncStore.protectSummaryTemporarily(effectiveCid, ttlMs = retryWindowMs)
        }
        val isInComposer = refusedInComposer.isUnchanged(effectiveCid)
        if (isInComposer) refusedInComposer.take(effectiveCid)
        val client = awaitActiveClientIfConnecting()
        val isReachable = connectionStore.state.value.isDeviceNetworkReachable
        val outcome = chatStore.retryLastFailedSend(
            client = client,
            cascadeId = effectiveCid,
            isDeviceNetworkReachable = isReachable,
            isVerificationMode = isVerificationMode,
            onInFlightSendReadyForStream = { readyCid ->
                optimisticSendActiveUntilMsByCascadeId.update { it + (readyCid to (currentTimeMillis() + retryWindowMs)) }
                conversationSyncStore.protectSummaryTemporarily(readyCid, ttlMs = retryWindowMs)
                if (!didAnotherChatTakeStream(readyCid, streamEpochAtSend)) {
                    startLiveChatStreamInternal(
                        cascadeId = readyCid,
                        isCloud = failed.isCloud,
                        instanceUuidOverride = failed.instanceUuidOverride,
                    )
                }
            },
            findMissingSkill = { request ->
                if (request.isCloud) {
                    null
                } else {
                    findMissingSkill(
                        message = request.message,
                        attachments = request.attachments,
                        workspaceUri = request.workspaceUri,
                        cascadeId = request.cascadeId,
                        instanceUuidOverride = request.instanceUuidOverride,
                    )
                }
            },
        ) ?: return null
        applySendMessageOutcome(
            originalCascadeId = effectiveCid,
            outcome = outcome,
            isCloud = failed.isCloud,
            instanceUuidOverride = failed.instanceUuidOverride,
        )
        if (isInComposer && outcome.wasRefused) refusedInComposer.putBack(outcome.resolvedCascadeId)
        return outcome
    }

    /**
     * Dismisses/deletes a persisted failed-send record and its unsent user bubble for [cascadeId].
     * Removes orphan unmaterialized local draft summaries when no messages remain.
     */
    @Throws(Throwable::class)
    public suspend fun dismissFailedSend(cascadeId: String): Boolean = withContext(workDispatcher) {
        dismissFailedSendInternal(cascadeId)
    }

    /**
     * Puts the words, the commands and the chips of the message that wasn't sent back into the box, and only then takes
     * it out of the conversation. [draftOnScreen] is what the box holds right now, the saved draft may be older.
     */
    @Throws(Throwable::class)
    public suspend fun editFailedSend(
        cascadeId: String,
        draftOnScreen: String? = null,
        draftObjectOnScreen: ComposerDraft? = null,
    ): EditedFailedSend? = withContext(workDispatcher) {
        val chat = chatStore.state.value
        val failed = chat.lastFailedSendByCascadeId[cascadeId] ?: return@withContext null
        val known = knownCommands().including(MissingSkill.nameIn(failed.errorMessage))
        val currentBoxDraft = draftObjectOnScreen ?: run {
            val stored = chatStore.draftOf(cascadeId)
            if (draftOnScreen == null || stored.plainText == draftOnScreen) stored else ComposerDraft.plain(draftOnScreen)
        }
        val (restoredDraft, aboveAttachments) = currentBoxDraft.restoring(
            message = failed.composerText,
            userInputItems = if (failed.draftParts.isNotEmpty()) ComposerDraft.of(failed.draftParts).toUserInputItems() else emptyList(),
            attachments = failed.attachments,
            known = known,
        )
        chatStore.setDraft(cascadeId, restoredDraft)
        aboveAttachments.forEach(workspaceStore::addComposerChip)
        val isConversationGone = dismissFailedSendInternal(cascadeId)
        if (!isConversationGone) return@withContext EditedFailedSend(text = restoredDraft.plainText, isConversationGone = false)

        val (restoredHome, _) = chat.homeDraft.restoring(
            message = restoredDraft.plainText,
            userInputItems = restoredDraft.toUserInputItems(),
            known = known,
        )
        chatStore.setHomeDraft(restoredHome)
        chatStore.removeDraftForCascade(cascadeId)
        chatStore.setDraft(ComposerDraft.EMPTY)
        EditedFailedSend(text = restoredHome.plainText, isConversationGone = true)
    }

    private suspend fun dismissFailedSendInternal(cascadeId: String): Boolean {
        val effectiveCid = cascadeId.ifBlank { chatStore.state.value.activeCascadeId }
        if (effectiveCid.isBlank()) return false
        val existingSummary = conversationSyncStore.state.value.summaries.firstOrNull { it.cascadeId == effectiveCid }
        val shouldRemoveDraft = chatStore.dismissFailedSend(effectiveCid)
        if (shouldRemoveDraft) {
            conversationSyncStore.removeSummary(effectiveCid)
            chatStore.removeLocalDraftState(effectiveCid)
            knownCloudCascadeIds.update { it - effectiveCid }
            optimisticSendActiveUntilMsByCascadeId.update { it - effectiveCid }
            if (existingSummary != null) {
                conversationSyncStore.persistSummaryShard(connectionStore.state.value.activeHost, existingSummary)
            }
            return true
        }
        clearFailedSendStatus(effectiveCid)
        return false
    }

    /** The failure is settled, so the conversation is no longer marked as failed in the list. */
    private suspend fun clearFailedSendStatus(cascadeId: String) {
        val failed = conversationSyncStore.state.value.summaries
            .firstOrNull { it.cascadeId == cascadeId && it.status == CortexStepStatus.ERROR } ?: return
        val restored = failed.copy(status = CortexStepStatus.DONE, statusSubtitle = "Idle")
        conversationSyncStore.upsertSummary(restored)
        conversationSyncStore.persistSummaryShard(connectionStore.state.value.activeHost, restored)
    }

    /**
     * Retries a turn that terminated with a Desktop `CORTEX_STEP_TYPE_ERROR_MESSAGE` step,
     * preserving the user's current composer draft and matching Antigravity Desktop's Retry CTA.
     */
    @Throws(Throwable::class)
    public suspend fun retryErrorTurn(
        cascadeId: String,
        errorStepIndex: Int = -1,
        workspaceUri: String = "",
        modelId: String = settingsStore.state.value.effectiveModelIdFor(cascadeId),
        effort: ThinkingEffortLevel = settingsStore.state.value.effectiveEffortFor(cascadeId),
        mode: CascadeExecutionMode = settingsStore.state.value.selectedMode,
        agentPersona: String = settingsStore.state.value.selectedAgentPersona,
        isCloud: Boolean = false,
        cloudProjectId: String? = null,
        permissionPreset: AgentPermissionPreset? = null,
        instanceUuidOverride: String? = null,
    ): SendMessageOutcome {
        val effectiveCid = cascadeId.ifBlank { chatStore.state.value.activeCascadeId }
        val steps = chatStore.state.value.stepsByCascadeId[effectiveCid].orEmpty()
        val resolvedErrorIdx = if (errorStepIndex >= 0) {
            errorStepIndex
        } else {
            steps.lastOrNull { it.isErrorMessageStep || it.status == CortexStepStatus.ERROR }?.stepIndex
                ?: (steps.lastOrNull()?.stepIndex ?: 0)
        }
        val retryPrompt = CascadeStep.resolveErrorTurnRetryPrompt(steps, resolvedErrorIdx)
        val summary = conversationSyncStore.state.value.summaries.firstOrNull { it.cascadeId == effectiveCid }
        val resolvedCloud = isCloud || (summary != null && isSummaryCloud(summary)) || effectiveCid in knownCloudCascadeIds.value
        val resolvedWorkspace = workspaceUri.ifBlank { summary?.workspaceUri.orEmpty() }
        val resolvedCloudProjectId = cloudProjectId ?: summary?.cloudProjectId
        val resolvedLocalProjectId = if (resolvedCloud) null else summary?.localProjectId
        val resolvedInstanceUuid = instanceUuidOverride ?: summary?.originInstanceUuid
        val preservedDraft = chatStore.state.value.draftInputText
        return try {
            sendMessage(
                cascadeId = effectiveCid,
                message = retryPrompt,
                workspaceUri = resolvedWorkspace,
                attachments = emptyList(),
                modelId = modelId,
                effort = effort,
                mode = mode,
                agentPersona = agentPersona,
                isCloud = resolvedCloud,
                cloudProjectId = resolvedCloudProjectId,
                permissionPreset = permissionPreset,
                instanceUuidOverride = resolvedInstanceUuid,
                isOptimisticDraft = false,
                localProjectId = resolvedLocalProjectId,
                preserveDraftInput = true,
            )
        } finally {
            if (preservedDraft.isNotEmpty() && chatStore.state.value.draftInputText.isEmpty()) {
                chatStore.setDraftInputText(preservedDraft)
            }
        }
    }

    private suspend fun applySendMessageOutcome(
        originalCascadeId: String,
        outcome: SendMessageOutcome,
        isCloud: Boolean,
        instanceUuidOverride: String?,
        autoPinEnabled: Boolean = false,
        shouldSyncAutoPin: Boolean = false,
        previousPinned: Boolean = false,
        draftPermissionOverrideToSync: AgentPermissionPreset? = null,
    ) {
        if (outcome.endedByDeliveryCheck) {
            optimisticSendActiveUntilMsByCascadeId.update { it - originalCascadeId }
            if (outcome.dispatchedLive) clearFailedSendStatus(originalCascadeId)
            scheduleOutboxAutoReplay()
            return
        }
        if (outcome.resolvedCascadeId.isNotBlank() && outcome.resolvedCascadeId != originalCascadeId) {
            conversationSyncStore.replaceCascadeId(originalCascadeId, outcome.resolvedCascadeId)
            orchestrationStore.migrateCascadeId(originalCascadeId, outcome.resolvedCascadeId)
            settingsStore.migrateConversationModelSelection(originalCascadeId, outcome.resolvedCascadeId)
            optimisticSendActiveUntilMsByCascadeId.update { prev ->
                val carried = prev[originalCascadeId]
                val next = prev - originalCascadeId
                if (carried != null) next + (outcome.resolvedCascadeId to carried) else next
            }
            if (isCloud || originalCascadeId in knownCloudCascadeIds.value) {
                knownCloudCascadeIds.update { (it - originalCascadeId) + outcome.resolvedCascadeId }
            }
        }
        val effectiveCid = outcome.resolvedCascadeId.ifBlank { originalCascadeId }
        if (draftPermissionOverrideToSync != null && effectiveCid.isNotBlank()) {
            settingsStore.recordConversationPermissionOverride(effectiveCid, draftPermissionOverrideToSync)
            if (originalCascadeId.isNotBlank() && originalCascadeId != effectiveCid) {
                settingsStore.recordConversationPermissionOverride(originalCascadeId, null)
            }
            conversationSyncStore.setPermissionPreset(effectiveCid, draftPermissionOverrideToSync)
            settingsStore.clearDraftPermissionOverride(isRemote = isCloud)
        }
        if (effectiveCid.isNotBlank()) {
            if (isCloud) {
                knownCloudCascadeIds.update { it + effectiveCid }
            }
            if (autoPinEnabled) {
                conversationSyncStore.recordPendingPinOverride(effectiveCid, isPinned = true)
            }
            val optimisticWindowMs = optimisticSendWindowMs(isCloud)
            conversationSyncStore.protectSummaryTemporarily(effectiveCid, ttlMs = optimisticWindowMs)
            if (outcome.dispatchedLive) {
                optimisticSendActiveUntilMsByCascadeId.update { it + (effectiveCid to (currentTimeMillis() + optimisticWindowMs)) }
            } else {
                optimisticSendActiveUntilMsByCascadeId.update { it - effectiveCid - originalCascadeId }
            }
        }
        val existingSummary = conversationSyncStore.state.value.summaries.firstOrNull { it.cascadeId == effectiveCid }
        if (existingSummary != null) {
            val basePinned = existingSummary.isPinned || autoPinEnabled
            val baseAuth = existingSummary.hasAuthoritativeAnnotations || autoPinEnabled || draftPermissionOverrideToSync != null
            val basePerm = draftPermissionOverrideToSync ?: existingSummary.permissionPreset
            val updatedSummary = when {
                outcome.dispatchedLive -> existingSummary.copy(
                    status = CortexStepStatus.IN_PROGRESS,
                    statusSubtitle = "Running...",
                    updatedAtEpochMs = currentTimeMillis(),
                    isPinned = basePinned,
                    permissionPreset = basePerm,
                    hasAuthoritativeAnnotations = baseAuth,
                )
                outcome.queuedInOutbox -> existingSummary.copy(
                    status = CortexStepStatus.PENDING,
                    statusSubtitle = "Queued · Will send when back online",
                    updatedAtEpochMs = currentTimeMillis(),
                    isPinned = basePinned,
                    permissionPreset = basePerm,
                    hasAuthoritativeAnnotations = baseAuth,
                )
                !isVerificationMode && !outcome.errorMessage.isNullOrBlank() -> existingSummary.copy(
                    status = CortexStepStatus.ERROR,
                    statusSubtitle = failedSendSubtitle(outcome.errorMessage),
                    updatedAtEpochMs = currentTimeMillis(),
                    isPinned = basePinned,
                    permissionPreset = basePerm,
                    hasAuthoritativeAnnotations = baseAuth,
                )
                autoPinEnabled && !existingSummary.isPinned -> existingSummary.copy(
                    isPinned = true,
                    permissionPreset = basePerm,
                    hasAuthoritativeAnnotations = true,
                )
                else -> existingSummary
            }
            if (updatedSummary != existingSummary) {
                conversationSyncStore.upsertSummary(updatedSummary)
                if (!isVerificationMode && (outcome.queuedInOutbox || (!outcome.dispatchedLive && !outcome.errorMessage.isNullOrBlank()))) {
                    val hostSnapshot = connectionStore.state.value.activeHost
                    scope.launch {
                        try {
                            conversationSyncStore.persistSummaryShard(hostSnapshot, updatedSummary)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Throwable) {
                            // Best-effort offline shard persistence.
                        }
                    }
                }
            }
            if (!isVerificationMode && (outcome.dispatchedLive || outcome.queuedInOutbox)) {
                scope.launch {
                    try {
                        conversationSyncStore.persistHostShardForSummary(
                            host = connectionStore.state.value.activeHost,
                            summary = updatedSummary,
                        )
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Throwable) {
                        // Best-effort host shard persistence after send dispatch.
                    }
                }
            }
        }
        if (draftPermissionOverrideToSync != null &&
            outcome.dispatchedLive &&
            !outcome.didSyncDraftPermissionBeforeSend &&
            !isVerificationMode &&
            effectiveCid.isNotBlank() &&
            !effectiveCid.startsWith("cas-") &&
            !effectiveCid.startsWith("cascade-new-")
        ) {
            dispatchConversationPermissionAnnotationWrite(
                cascadeId = effectiveCid,
                preset = draftPermissionOverrideToSync,
                instanceUuidOverride = instanceUuidOverride ?: existingSummary?.originInstanceUuid,
            )
        }
        if (shouldSyncAutoPin &&
            outcome.dispatchedLive &&
            !isVerificationMode &&
            effectiveCid.isNotBlank() &&
            !effectiveCid.startsWith("cas-") &&
            !effectiveCid.startsWith("cascade-new-")
        ) {
            dispatchAutoPinWriteToBackend(
                cascadeId = effectiveCid,
                instanceUuidOverride = instanceUuidOverride ?: existingSummary?.originInstanceUuid,
                previousPinned = previousPinned,
            )
        }
        if (outcome.dispatchedLive) {
            consecutiveSyncFailures = 0
            lastBackendActivityAtMs = currentTimeMillis()
            streamErrorProbeJob?.cancel()
            streamErrorProbeJob = null
            if (!isCloud && !isVerificationMode) {
                val conn = connectionStore.state.value
                val targetUuid = instanceUuidOverride ?: existingSummary?.originInstanceUuid
                val needsHeal = conn.hasPairedBackend && (
                    !conn.isConnected ||
                        conn.activeHost?.isOnline != true ||
                        (!targetUuid.isNullOrBlank() && !conn.isLocalHostOnline(instanceId = targetUuid, hostname = null))
                    )
                if (needsHeal) {
                    connectionStore.markInstanceOnline(instanceUuid = targetUuid)
                }
            }
        }
        val shouldEnsurePostSendLiveStream = (outcome.dispatchedLive || !outcome.hostOfflineDetected) &&
            effectiveCid.isNotBlank() &&
            !isOptimisticLocalDraftId(effectiveCid) &&
            !isVerificationMode
        val isActiveOrStreamedCascade = liveChatStreamCascadeId == effectiveCid ||
            liveChatStreamCascadeId == originalCascadeId ||
            chatStore.state.value.activeCascadeId == effectiveCid
        if (shouldEnsurePostSendLiveStream && isActiveOrStreamedCascade) {
            // Start or reset StreamAgentStateUpdates immediately on a fresh post-send connection
            // (including brand-new conversations and transient 502/503/504 errors where the server
            // may have accepted the turn before the gateway timed out).
            startLiveChatStreamInternal(
                cascadeId = effectiveCid,
                isCloud = isCloud || effectiveCid in knownCloudCascadeIds.value || (existingSummary != null && isSummaryCloud(existingSummary)),
                instanceUuidOverride = instanceUuidOverride ?: existingSummary?.originInstanceUuid ?: liveChatStreamInstanceUuidOverride,
                forceRestart = true,
            )
        }
        if (!isCloud && outcome.hostOfflineDetected) {
            connectionStore.markInstanceOffline(
                instanceUuid = instanceUuidOverride ?: existingSummary?.originInstanceUuid,
                errorMessage = outcome.errorMessage,
            )
            wakeOfflineRecoveryLoopIfNeeded()
        }
        scheduleOutboxAutoReplay()
    }

    private val outboxReplayLoop = OutboxReplayLoop(
        scope = scope,
        failedSends = chatStore.state.map { it.lastFailedSendByCascadeId }.distinctUntilChanged(),
        backoffDelaysMs = { outboxBackoffDelaysMs.ifEmpty { OutboxRetryPolicy.BACKOFF_DELAYS_MS } },
        // Returning to the foreground hydrates the queue and starts the loop again.
        isPaused = { connectionStore.state.value.isNetworkingSuspended },
        look = chatStore::lookAtOutbox,
        replayDue = ::replayDueOutboxEntries,
        onReplayFailed = { error ->
            connectionStore.recordDiagnosticEvent(
                code = "outbox-replay-failed",
                detail = error.message ?: error::class.simpleName.orEmpty(),
            )
        },
    )

    private fun scheduleOutboxAutoReplay() {
        if (!isVerificationMode) outboxReplayLoop.request()
    }

    private suspend fun replayDueOutboxEntries() {
        val pending = projectionStorage.loadPendingOutbox().filter { it.kind == OutboxPayloadKind.USER_MESSAGE }
        val conn = connectionStore.state.value
        val needsLocalRecoveryProbe = conn.isDeviceNetworkReachable &&
            connectionStore.activeClient() != null &&
            pending.any { entry ->
                !entry.isCloud && (
                    !conn.isConnected ||
                        if (!entry.instanceUuidOverride.isNullOrBlank()) {
                            !conn.isLocalHostOnline(instanceId = entry.instanceUuidOverride, hostname = null)
                        } else {
                            conn.activeHost?.isOnline == false
                        }
                    )
            }
        if (needsLocalRecoveryProbe) {
            try {
                connectionStore.probeHostReachability(allowCrossHostFallback = false, verifyEndToEnd = false)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Host still offline. The replay below keeps its messages waiting and says why.
            }
        }
        val cfg = settingsStore.state.value
        replayPendingOutboxInternal(
            modelId = cfg.selectedModelId,
            effort = cfg.selectedEffort,
            mode = cfg.selectedMode,
            promotePersistentFailureToRetry = false,
            incrementRetryOnSkippedUnreachable = true,
            respectRetrySchedule = true,
        )
    }

    // Keep the original target, never a decision or a replayable write.
    private val pendingChecks = MutableStateFlow<Map<String, PendingApprovalCheck>>(emptyMap())
    public val pendingApprovalChecks: StateFlow<Map<String, PendingApprovalCheck>> = pendingChecks.asStateFlow()
    private val verificationPermits = Semaphore(2)
    private val verificationInFlight = MutableStateFlow<Set<String>>(emptySet())
    private val checkRounds = MutableStateFlow<Map<String, Any>>(emptyMap())
    private val checkProgress = MutableStateFlow<Map<String, ApprovalCheckProgress>>(emptyMap())

    /** Progress of the read-only checks for [pendingApprovalChecks], by conversation. */
    public val approvalCheckProgress: StateFlow<Map<String, ApprovalCheckProgress>> = checkProgress.asStateFlow()

    @Throws(Throwable::class)
    public suspend fun checkApprovalStep(
        cascadeId: String,
        sourceCascadeId: String,
        index: Int,
        origin: String?,
        isCloud: Boolean,
    ): CascadeStep? = withContext(workDispatcher) {
        if (index !in 0 until Int.MAX_VALUE || sourceCascadeId.isBlank()) return@withContext null
        val client = connectionStore.activeClient() ?: return@withContext null
        val pending = pendingChecks.value[cascadeId]
        val namedOwner = origin?.takeIf { it.isNotBlank() }
        // Without a named owner a decision goes to the pinned or connected host, so that is the one to ask.
        val owner = namedOwner ?: if (!isCloud && client.channel == RemoteConnectionChannel.CLOUD_RELAY) {
            client.pinnedInstanceForCascade(sourceCascadeId) ?: client.currentResolvedInstanceUuid() ?: return@withContext null
        } else {
            null
        }
        if (pending != null && (pending.host != namedOwner || pending.cloud != isCloud ||
                pending.step.effectiveApprovalTargetCascadeId != sourceCascadeId ||
                (pending.step.sourceStepIndex ?: pending.step.stepIndex) != index)
        ) return@withContext null
        val knownCount = syncState.value.summaries.firstOrNull {
            it.cascadeId == sourceCascadeId && it.originInstanceUuid == owner
        }?.stepCount ?: 0
        val isWeakLink = client.isWeakNetworkLink(owner)
        val checkTotalBudgetMs = if (isWeakLink) 18_000L else 10_000L
        val firstStageCapMs = if (isWeakLink) 11_000L else 6_000L
        val checkBudget = OperationDeadlineBudget(
            kind = OperationDeadlineKind.HISTORY_PAGE_LOAD,
            totalBudgetMs = checkTotalBudgetMs,
            singleStageCapMs = firstStageCapMs,
            uxHintAfterMs = null,
            clockMs = deadlineClockMs,
        )
        val canFallbackUnaryTail = !isCloud && knownCount > index && (knownCount - index) <= 16
        val streamTimeoutMs = if (canFallbackUnaryTail) {
            checkBudget.nextStageTimeoutMs(firstStageCapMs).coerceAtLeast(1_000L)
        } else {
            checkBudget.remainingMs().coerceAtLeast(1_000L)
        }
        val fetchedSteps = verificationPermits.withPermit {
            try {
                client.fetchBoundedHistoryPage(
                    cascadeId = sourceCascadeId,
                    startIndex = index,
                    endIndexExclusive = index + 1,
                    instanceUuidOverride = owner,
                    isCloud = isCloud,
                    perCallTimeoutMs = streamTimeoutMs,
                    knownStepCount = if (index > 0) knownCount else 0,
                    requireExactOwner = true,
                    readIntent = DiagnosticReadIntent.REFRESH,
                    priority = ReadRequestPriority.P0_INTERACTIVE,
                    dataVersion = currentTimeMillis(),
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (auth: AntigravityRpcError.Unauthorized) {
                throw auth
            } catch (err: Throwable) {
                val isOwnerMismatchOrOffline = (err is AntigravityRpcError.HttpError && (err.statusCode == 409 || err.statusCode == 503)) ||
                    ProtocolCompatibilityEngine.isInstanceNotRegisteredError(err)
                val targetHostForCircuit = owner ?: if (isCloud) "cloud" else client.host.instanceId
                val remainingMs = checkBudget.remainingMs()
                if (!canFallbackUnaryTail || isOwnerMismatchOrOffline || isHostCircuitOpenForTarget(targetHostForCircuit) || remainingMs < 1_500L) {
                    throw err
                }
                client.fetchTrajectoryStepsProtobuf(
                    cascadeId = sourceCascadeId,
                    startIndex = index,
                    endIndex = minOf(knownCount, index + 16),
                    instanceUuidOverride = owner,
                    allowCrossHostFailover = false,
                    allowNonCriticalRepair = false,
                    repairUnknownSteps = false,
                    perCallTimeoutMs = remainingMs,
                    deadlineBudget = checkBudget,
                    requestPriority = SchedulerPriority.P0_INTERACTIVE_CRITICAL,
                    readIntent = DiagnosticReadIntent.REFRESH,
                    confirmedTotalSteps = knownCount,
                )
            }
        }
        val answeringHost = owner ?: if (isCloud) "cloud" else client.host.instanceId
        hostSyncHealthTracker.recordTargetRpcSuccess(
            TargetContext(
                hostId = answeringHost,
                generation = hostSyncHealthTracker.currentGeneration(answeringHost),
                cascadeId = sourceCascadeId,
                requestPurpose = RequestPurpose.APPROVAL_VERIFY,
            ),
        )
        val live = fetchedSteps.singleOrNull { it.stepIndex == index && it.cascadeId == sourceCascadeId }
            ?: return@withContext null
        if (connectionStore.activeClient() !== client || !live.hasDefinitiveApprovalState()) return@withContext null
        lastWaitingStepRead.value = WaitingStepRead(namedOwner, live, currentTimeMillis()).takeIf { live.isWaitingForUser }
        if (pending != null) {
            if (pendingChecks.value[cascadeId] !== pending || !pending.step.sameApprovalSlot(live)) return@withContext null
            val summary = syncState.value.summaries.firstOrNull { it.cascadeId == cascadeId }
            if (summary?.originInstanceUuid?.takeIf { it.isNotBlank() }?.let { it != owner } == true) return@withContext null
            val original = pending.step
            val hostId = owner ?: if (isCloud) "cloud" else client.host.instanceId
            if (!original.isSubagentWaitingStep) {
                approvalSyncCoordinator.onStepPageReceived(
                    hostId, cascadeId, listOf(live), index, index + 1,
                    generation = hostSyncHealthTracker.currentGeneration(hostId),
                    accountId = connectionStore.state.value.activeAuthUser.ifBlank { "default" },
                    trajectoryRevision = summary?.trajectoryId ?: original.sourceTrajectoryId,
                )
            }
            val current = waitingStepForConversation(cascadeId, original.stepIndex)
            if (current == null || original.samePendingAction(current)) {
                if (!original.isSubagentWaitingStep) {
                    val local = chatState.value.stepsByCascadeId[cascadeId]?.firstOrNull { it.stepIndex == index }
                    if (local == null || local.isWaitingForUser) chatStore.applyLiveSteps(cascadeId, listOf(live))
                } else if (!live.isWaitingForUser) {
                    val remaining = chatState.value.pendingSubagentWaitingStepsByCascadeId[cascadeId].orEmpty()
                        .filterNot { it.waitingInteractionKey == original.waitingInteractionKey }
                    chatStore.applySubagentWaitingSteps(cascadeId, remaining)
                }
                if (!live.isWaitingForUser) {
                    val key = current?.waitingInteractionKey ?: original.waitingInteractionKey
                    conversationSyncStore.clearResolvedWaitingStep(cascadeId, key)
                }
            }
            pendingChecks.update { if (it[cascadeId] === pending) it - cascadeId else it }
        }
        live
    }

    /** The stored status can be out of date. Asks this exact host once before a decision is refused. */
    private suspend fun isHostOnlineNow(hostId: String, hostName: String?): Boolean {
        try {
            connectionStore.probeHostReachabilityInternal(allowCrossHostFallback = false, targetHostId = hostId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: AntigravityRpcError.Unauthorized) {
            throw e
        } catch (_: Throwable) {
            // The probe stored what it learned; the status below decides.
        }
        return connectionStore.state.value.isLocalHostOnline(instanceId = hostId, hostname = hostName)
    }

    public fun requestApprovalCheck(cascadeId: String) {
        scheduleApprovalCheck(cascadeId, ApprovalCheckTrigger.MANUAL)
    }

    private fun PendingApprovalCheck.targetHostId(): String? =
        host ?: if (cloud) "cloud" else connectionStore.state.value.activeHost?.instanceId

    /** Asks a host that is reachable again what became of the decisions it did not acknowledge. */
    private fun recheckPendingApprovals(hostId: String) {
        if (!enableForegroundHeartbeatLoop || isVerificationMode) return
        pendingChecks.value.filterValues { it.targetHostId() == hostId }.keys
            .forEach { scheduleApprovalCheck(it, ApprovalCheckTrigger.HOST_RECOVERED) }
    }

    /** A few bounded reads, further and further apart, so a weak network settles by itself without a retry storm. */
    private suspend fun approvalCheckDelaysMs(trigger: ApprovalCheckTrigger): List<Long> {
        val retries = if (connectionStore.activeClient()?.isWeakNetworkLink() == true) {
            listOf(2_500L, 6_000L, 10_000L, 20_000L)
        } else {
            listOf(1_500L, 4_500L, 10_000L, 20_000L)
        }
        return when (trigger) {
            ApprovalCheckTrigger.MANUAL -> listOf(0L)
            ApprovalCheckTrigger.AFTER_SUBMIT -> retries
            ApprovalCheckTrigger.HOST_RECOVERED -> listOf(0L) + retries
        }
    }

    private fun scheduleApprovalCheck(cascadeId: String, trigger: ApprovalCheckTrigger) {
        val original = pendingChecks.value[cascadeId] ?: return
        // One automatic round at a time per conversation: an older one stops at its next step.
        val round = Any()
        if (trigger != ApprovalCheckTrigger.MANUAL) checkRounds.update { it + (cascadeId to round) }
        fun isSuperseded() = trigger != ApprovalCheckTrigger.MANUAL && checkRounds.value[cascadeId] !== round
        fun isPending() = pendingChecks.value[cascadeId] === original
        // An automatic round stays quiet, unless a reason from the user's own check is on screen: that one is kept up to date.
        fun report(failure: ApprovalCheckFailure) {
            if (!isPending()) return
            checkProgress.update {
                if (trigger == ApprovalCheckTrigger.MANUAL || it[cascadeId]?.failure != null) {
                    it + (cascadeId to ApprovalCheckProgress(failure = failure))
                } else {
                    it
                }
            }
        }
        scope.launch {
            try {
                for (baseDelayMs in approvalCheckDelaysMs(trigger)) {
                    if (baseDelayMs > 0L) delay(OperationBudgetPolicy.jitteredDelayMs(baseDelayMs))
                    // A read that started before the host dropped may still be running. Its failure must not end this round.
                    if (trigger != ApprovalCheckTrigger.MANUAL) {
                        verificationInFlight.first { original.step.waitingInteractionKey !in it }
                    }
                    val conn = connectionStore.state.value
                    if (!isPending() || isSuperseded() || !isAppInForegroundState.value || conn.isNetworkingSuspended) return@launch
                    val hostId = original.targetHostId()
                    // A host that dropped is asked again as soon as it answers. See [recheckPendingApprovals].
                    if (!conn.isDeviceNetworkReachable || (hostId != null && hostSyncHealthTracker.snapshot(hostId).reconnecting)) {
                        report(ApprovalCheckFailure.HOST_UNREACHABLE)
                        return@launch
                    }
                    if (hostId != null && isHostCircuitOpenForTarget(hostId)) {
                        report(ApprovalCheckFailure.HOST_UNREACHABLE)
                        continue
                    }
                    try {
                        val didAsk = runPendingApprovalCheck(cascadeId)
                        if (!isPending()) return@launch
                        if (didAsk) report(ApprovalCheckFailure.NO_RESULT)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Throwable) {
                        // Preserve the unresolved gate. Never start another write or an unbounded retry loop.
                        report(error.toApprovalCheckFailure())
                        if (error is AntigravityRpcError.Unauthorized) {
                            chatStore.setStepLoadError(ProtocolCompatibilityEngine.formatUserFacingRpcError(error))
                            return@launch
                        }
                        if (ProtocolCompatibilityEngine.isInstanceNotRegisteredError(error)) return@launch
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Throwable) {
                // Keep unresolved gate safe on unexpected errors outside per-attempt loop.
                report(ApprovalCheckFailure.OTHER)
            }
        }
    }

    @Throws(Throwable::class)
    public suspend fun checkPendingApproval(cascadeId: String) {
        runPendingApprovalCheck(cascadeId)
    }

    /** Returns false when nothing was asked: no check is pending, or the same one is already running. */
    private suspend fun runPendingApprovalCheck(cascadeId: String): Boolean {
        val pending = pendingChecks.value[cascadeId] ?: return false
        val key = pending.step.waitingInteractionKey
        verificationInFlight.update {
            if (key in it) return false
            it + key
        }
        checkProgress.update { it + (cascadeId to ApprovalCheckProgress(isChecking = true, failure = it[cascadeId]?.failure)) }
        try {
            checkApprovalStep(
                cascadeId, pending.step.effectiveApprovalTargetCascadeId,
                pending.step.sourceStepIndex ?: pending.step.stepIndex, pending.host, pending.cloud,
            )
        } finally {
            checkProgress.update {
                val lastFailure = it[cascadeId]?.failure
                if (lastFailure != null && pendingChecks.value[cascadeId] === pending) {
                    it + (cascadeId to ApprovalCheckProgress(failure = lastFailure))
                } else {
                    it - cascadeId
                }
            }
            verificationInFlight.update { it - key }
        }
        return true
    }

    /**
     * Applies a decision taken on a notification or Live Update. [requestId] names the request that was
     * shown there (see [ApprovalRequestReference]). When that exact request is no longer waiting,
     * nothing else is touched and this throws, so the caller can tell the user.
     */
    @Throws(Throwable::class)
    public suspend fun resolveShownApproval(
        cascadeId: String,
        requestId: String?,
        decision: InteractionDecision,
    ): CascadeUserInteractionPayload {
        val summary = syncState.value.summaries.firstOrNull {
            it.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, cascadeId)
        }
        val resolvedCid = summary?.cascadeId ?: cascadeId
        try {
            val step = ApprovalRequestReference.decode(requestId)?.let { findShownApproval(resolvedCid, it, summary, decision) }
                ?: throw AntigravityRpcError.InteractionRejected(AppNotes.REQUEST_IS_OVER)
            return resolveWaitingInteraction(
                cascadeId = resolvedCid,
                stepIndex = step.stepIndex,
                decision = decision,
                workspaceUri = summary?.workspaceUri,
                instanceUuidOverride = summary?.originInstanceUuid,
                stepOverride = step,
                failIfAlreadySettled = true,
            )
        } catch (e: AntigravityRpcError.Unauthorized) {
            // No screen is open to show this, so the app has to know that it must ask for a new sign-in.
            handleSummaryStreamError(e)
            throw e
        }
    }

    private suspend fun findShownApproval(
        cascadeId: String,
        reference: ApprovalRequestReference,
        summary: CascadeSummary?,
        decision: InteractionDecision,
    ): CascadeStep? {
        val known = knownStepsOf(cascadeId, summary)
        // One copy that says otherwise means that some copy is old, and only the host knows which.
        known.firstOrNull(reference::matches)
            ?.takeIf { known.none(reference::isContradictedBy) }
            ?.takeUnless { decision !is InteractionDecision.Reject && onlyTheHostCanConfirm(it, summary?.originInstanceUuid) }
            ?.let { return it }
        val live = checkApprovalStep(
            cascadeId = cascadeId,
            sourceCascadeId = reference.targetCascadeId,
            index = reference.stepIndex,
            origin = summary?.originInstanceUuid,
            isCloud = isSummaryCloudRuntime(cascadeId, summary),
        ) ?: return null
        val current = reference.asListedBy(cascadeId, live)
        if (reference.matches(current)) return current
        showCurrentRequest(cascadeId, current)
        return null
    }

    /**
     * Puts [current], which the host waits for now, in place of the copies of its step on this device. A refused
     * decision asks the user to look again, and that only helps when the screen then shows the current request.
     */
    private fun showCurrentRequest(cascadeId: String, current: CascadeStep) {
        if (!current.isWaitingForUser) return
        val reference = ApprovalRequestReference.of(current)
        chatStore.unreadApprovalRequest.remember(cascadeId, current)
        fun refreshed(copies: List<CascadeStep>) = copies.map { copy ->
            if (!reference.waitsAtSameStepAs(copy)) {
                copy
            } else {
                current.copy(
                    stepIndex = copy.stepIndex,
                    subagentRole = copy.subagentRole,
                    subagentTypeName = copy.subagentTypeName,
                )
            }
        }
        val chat = chatStore.state.value
        if (current.isSubagentWaitingStep) {
            chatStore.applySubagentWaitingSteps(
                cascadeId,
                refreshed(chat.pendingSubagentWaitingStepsByCascadeId[cascadeId].orEmpty()),
            )
        } else if (chat.stepsByCascadeId[cascadeId].orEmpty().any(reference::waitsAtSameStepAs)) {
            chatStore.applyLiveSteps(cascadeId, listOf(current))
        }
        conversationSyncStore.updateSummaries { summaries ->
            summaries.map {
                if (it.cascadeId == cascadeId) it.copy(pendingWaitingSteps = refreshed(it.pendingWaitingSteps)) else it
            }
        }
    }

    /** Every copy on this device of the steps that wait in the conversation. */
    private fun knownStepsOf(cascadeId: String, summary: CascadeSummary?): List<CascadeStep> {
        val chat = chatStore.state.value
        return chat.stepsByCascadeId[cascadeId].orEmpty() +
            chat.pendingSubagentWaitingStepsByCascadeId[cascadeId].orEmpty() +
            summary?.pendingWaitingSteps.orEmpty()
    }

    /**
     * Whether an Allow given outside the app needs an answer from the host that the later check does not ask
     * for, because it leaves out weak links.
     */
    private suspend fun onlyTheHostCanConfirm(shown: CascadeStep, origin: String?): Boolean =
        !shown.isComparedByHost() && connectionStore.activeClient()?.isWeakNetworkLink(origin) == true

    /** Whether anything already read from the host shows something else at the step of [expected]. */
    private fun knowsAnotherRequest(
        hostId: String,
        cascadeId: String,
        summary: CascadeSummary?,
        expected: CascadeStep,
    ): Boolean {
        val reference = ApprovalRequestReference.of(expected)
        return knownStepsOf(cascadeId, summary).any(reference::isContradictedBy) ||
            approvalSyncCoordinator.contradicts(reference, hostId, cascadeId)
    }

    /** The host's last answer to a read of one waiting step. */
    private class WaitingStepRead(val origin: String?, val step: CascadeStep, val atEpochMs: Long)

    private val lastWaitingStepRead = MutableStateFlow<WaitingStepRead?>(null)

    /**
     * What the host says about the step of [expected]: the answer that the lookup of the request got a moment
     * ago, or a new one. Either one counts for this decision only.
     */
    private suspend fun readBeforeDeciding(
        cascadeId: String,
        expected: CascadeStep,
        stepIndex: Int,
        origin: String?,
        isCloud: Boolean,
    ): CascadeStep? {
        val source = expected.effectiveApprovalTargetCascadeId
        val index = expected.sourceStepIndex ?: stepIndex
        val read = lastWaitingStepRead.getAndUpdate { null }?.takeIf {
            it.origin == origin?.takeIf(String::isNotBlank) && it.step.cascadeId == source && it.step.stepIndex == index &&
                currentTimeMillis() - it.atEpochMs in 0L..STEP_READ_REUSE_MS
        }
        if (read != null) return read.step
        return try {
            checkApprovalStep(cascadeId, source, index, origin, isCloud)
        } finally {
            lastWaitingStepRead.value = null
        }
    }

    /** Answer of the pre-check; [step] is null when the host replied without a usable step. */
    private class ApprovalPrecheck(val step: CascadeStep?)

    /**
     * [failIfAlreadySettled] reports a request the host has already settled as an error instead of
     * treating it as done: the decision was not applied, and only the caller can say so.
     */
    @Throws(Throwable::class)
    public suspend fun resolveWaitingInteraction(
        cascadeId: String,
        stepIndex: Int,
        decision: InteractionDecision,
        workspaceUri: String? = null,
        instanceUuidOverride: String? = null,
        stepOverride: CascadeStep? = null,
        failIfAlreadySettled: Boolean = false,
    ): CascadeUserInteractionPayload {
        val targetCid = cascadeId.ifBlank { chatStore.state.value.activeCascadeId }
        if (pendingChecks.value.containsKey(targetCid)) {
            throw AntigravityRpcError.InteractionRejected(AppNotes.PREVIOUS_ANSWER_UNCHECKED)
        }
        var resolvedStepIndex = stepIndex
        var resolvedStepOverride = stepOverride
        val summary = syncState.value.summaries.firstOrNull {
            it.cascadeId == targetCid || AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, targetCid)
        }
        val resolvedCloud = isSummaryCloudRuntime(targetCid, summary)
        val resolvedOrigin = instanceUuidOverride ?: summary?.originInstanceUuid
        if (!instanceUuidOverride.isNullOrBlank() && !summary?.originInstanceUuid.isNullOrBlank() &&
            instanceUuidOverride != summary?.originInstanceUuid
        ) throw AntigravityRpcError.HttpError(409, "Approval host changed")
        val approvalHostId = resolvedOrigin?.takeIf { it.isNotBlank() }
            ?: if (resolvedCloud) "cloud" else connectionStore.state.value.activeHost?.instanceId ?: "default-host"
        val approvalGen = hostSyncHealthTracker.currentGeneration(approvalHostId)
        val approvalVerifyTargetContext = TargetContext(
            accountId = connectionStore.state.value.activeAuthUser.takeIf { it.isNotBlank() } ?: "default",
            hostId = approvalHostId,
            generation = approvalGen,
            cascadeId = targetCid.takeIf { it.isNotBlank() },
            requestPurpose = RequestPurpose.APPROVAL_VERIFY,
        )
        // A caller that names a step may act on that step only, never on whatever else is waiting.
        val requiresExactStep = stepOverride == null && stepIndex >= 0 && targetCid.isNotBlank()
        if (resolvedStepOverride == null && targetCid.isNotBlank()) {
            val subagentWaitings = chatStore.state.value.pendingSubagentWaitingStepsByCascadeId[targetCid].orEmpty()
            val summaryWaitings = summary?.pendingWaitingSteps.orEmpty()
            val cached = chatStore.state.value.stepsByCascadeId[targetCid].orEmpty()
            val exactCached = cached.firstOrNull {
                it.stepIndex == resolvedStepIndex && it.requestedInteraction != null
            } ?: subagentWaitings.firstOrNull {
                it.stepIndex == resolvedStepIndex && it.effectiveRequestedInteraction != null
            } ?: summaryWaitings.firstOrNull {
                it.stepIndex == resolvedStepIndex && it.effectiveRequestedInteraction != null
            } ?: (subagentWaitings.asReversed() + summaryWaitings.asReversed()).firstOrNull {
                !requiresExactStep && it.isWaitingForUser && it.effectiveRequestedInteraction != null
            }
            if (exactCached != null && exactCached.isSubagentWaitingStep) {
                resolvedStepIndex = exactCached.stepIndex
                resolvedStepOverride = exactCached
            } else if (exactCached == null) {
                val singleStepHit = if (resolvedStepIndex >= 0) {
                    try {
                        withContext(RequestPurposeContext(RequestPurpose.APPROVAL_VERIFY, approvalVerifyTargetContext)) {
                            checkApprovalStep(
                                cascadeId = targetCid,
                                sourceCascadeId = targetCid,
                                index = resolvedStepIndex,
                                origin = resolvedOrigin,
                                isCloud = resolvedCloud,
                            )
                        }
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (_: Throwable) {
                        null
                    }
                } else {
                    null
                }
                if (singleStepHit != null && singleStepHit.effectiveRequestedInteraction != null) {
                    resolvedStepIndex = singleStepHit.stepIndex
                    resolvedStepOverride = singleStepHit
                } else {
                    val refreshed = try {
                        forceSyncSteps(
                            cascadeId = targetCid,
                            knownStepCount = summary?.stepCount ?: 0,
                            isCloud = resolvedCloud,
                            instanceUuidOverride = resolvedOrigin,
                        )
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (_: Throwable) {
                        cached
                    }
                    val matched = refreshed.firstOrNull {
                        it.stepIndex == resolvedStepIndex && it.requestedInteraction != null
                    } ?: refreshed.takeUnless { requiresExactStep }?.let { steps ->
                        steps.lastOrNull {
                            (it.status == CortexStepStatus.WAITING || it.status == CortexStepStatus.BLOCKED) &&
                                it.requestedInteraction != null
                        } ?: steps.lastOrNull { it.requestedInteraction != null }
                    }
                    if (matched != null) {
                        resolvedStepIndex = matched.stepIndex
                        resolvedStepOverride = matched
                    }
                }
            }
        }
        val client = connectionStore.activeClient()
        if (client == null && !isVerificationMode && connectionStore.state.value.hasPairedBackend) {
            val refusal = AntigravityRpcError.InteractionRejected(AppNotes.RECONNECT_TO_ANSWER)
            // Refused before the request was claimed, so nobody else says on its card why the tap did nothing.
            (resolvedStepOverride ?: waitingStepForConversation(targetCid, resolvedStepIndex))?.let { step ->
                chatStore.showApprovalFailure(targetCid, CascadeChatState.approvalStateKey(targetCid, step), refusal)
            }
            throw refusal
        }
        if (requiresExactStep) {
            resolvedStepOverride = requireOnlyWaitingStepAt(targetCid, stepIndex)
                ?: resolvedStepOverride?.takeIf { it.isWaitingForUser }
                ?: throw AntigravityRpcError.InteractionRejected(AppNotes.REQUEST_IS_OVER)
        }
        val initialStepForLock = resolvedStepOverride ?: waitingStepForConversation(targetCid, resolvedStepIndex)
        val preClaimedApprovalKey = initialStepForLock?.let { step ->
            chatStore.tryBeginApprovalSubmission(targetCid, step, decision)
                ?: throw AntigravityRpcError.InteractionRejected(AppNotes.ANSWER_ON_ITS_WAY)
        }
        var isHandedToChatStore = false
        try {
            return withInteractivePriority(targetCid.takeIf { it.isNotBlank() }) {
                // Pre-execution approval freshness validation (P0-5):
                // - Denials (`InteractionDecision.Reject`) and interactive questions (`ASK_QUESTION` /
                //   `ELICITATION`) never execute a mutated command and dispatch immediately with zero
                //   preflight read.
                // - On weak / degraded links (`isWeakLink == true`), any approval step that already
                //   carries complete interaction metadata (including `RUN_COMMAND` with non-empty
                //   `proposedCommandLine`) dispatches `HandleCascadeUserInteraction` directly with the
                //   20s+ interactive write budget — matching Antigravity 2.42.0 — because Desktop
                //   atomically binds `(cascadeId, trajectoryId, stepIndex, submittedCommandLine)` and
                //   rejects stale steps cleanly with `input not registered`.
                // - On healthy links, unverified steps run a fast 1-step `checkApprovalStep` (~1 KB)
                //   on the dedicated `APPROVAL` fast-lane so already-resolved gates are caught before
                //   writing without ever touching heavy 48-step `forceSyncSteps`.
                // - That check may hold the decision for `APPROVAL_PRECHECK_MAX_WAIT_MS` at most. With no
                //   answer by then, the link is treated like a weak one: a complete command is sent and
                //   Desktop has the final say. An answer that disagrees still refuses the decision.
                if (!isVerificationMode && client != null && targetCid.isNotBlank()) {
                    if (!resolvedCloud && !resolvedOrigin.isNullOrBlank()) {
                        val connSnapshot = connectionStore.state.value
                        if (connSnapshot.hasPairedBackend &&
                            connSnapshot.availableRelayInstances.isNotEmpty() &&
                            !connSnapshot.isLocalHostOnline(instanceId = resolvedOrigin, hostname = summary?.originHostName) &&
                            !isHostOnlineNow(resolvedOrigin, summary?.originHostName)
                        ) {
                            // Nothing was sent, so the decision stays available. A 503 would read as "result unknown".
                            throw AntigravityRpcError.InteractionRejected(
                                "${summary?.originHostName ?: "Your computer"} is offline. Your decision was not sent.",
                            )
                        }
                    }
                    val isRejectDecision = decision is InteractionDecision.Reject
                    val expectedStepBeforeRefresh = resolvedStepOverride
                    // Then nothing excuses the decision from the check: not a recent read, a weak link or a slow host.
                    val mayHaveChanged = expectedStepBeforeRefresh != null &&
                        knowsAnotherRequest(approvalHostId, targetCid, summary, expectedStepBeforeRefresh)
                    val precheckMaxWaitMs = if (mayHaveChanged) Long.MAX_VALUE else APPROVAL_PRECHECK_MAX_WAIT_MS
                    val expectedKind = expectedStepBeforeRefresh?.effectiveRequestedInteraction?.kind
                    val isQuestionOrElicitation = expectedKind == RequestedInteraction.MemberKind.ASK_QUESTION ||
                        expectedKind == RequestedInteraction.MemberKind.ELICITATION
                    if (!isRejectDecision && !isQuestionOrElicitation && expectedStepBeforeRefresh != null &&
                        chatStore.unreadApprovalRequest.covers(targetCid, expectedStepBeforeRefresh)
                    ) {
                        throw AntigravityRpcError.InteractionRejected(AppNotes.REQUEST_CHANGED)
                    }
                    val isWeakLink = client.isWeakNetworkLink(resolvedOrigin)
                    val freshLiveWindowMs = if (isWeakLink) 15_000L else 10_000L
                    val isLiveStreamFresh = lastChatFrame?.let { frame ->
                        frame.first == targetCid &&
                            liveChatStreamCascadeId == targetCid &&
                            liveChatStreamJob?.isActive == true &&
                            (currentTimeMillis() - frame.third) in 0L..freshLiveWindowMs
                    } == true
                    if (!isRejectDecision && !isQuestionOrElicitation &&
                        expectedStepBeforeRefresh != null && !resolvedCloud &&
                        client.channel == RemoteConnectionChannel.CLOUD_RELAY &&
                        expectedKind == RequestedInteraction.MemberKind.RUN_COMMAND
                    ) {
                        val proposedCommandLine = expectedStepBeforeRefresh.effectiveRequestedInteraction
                            ?.runCommand?.proposedCommandLine?.trim()?.takeIf { it.isNotEmpty() }
                            ?: expectedStepBeforeRefresh.runCommand?.commandLine?.trim()?.takeIf { it.isNotEmpty() }
                        val isCommandFreshlyLiveVerified = !mayHaveChanged && ((
                            !expectedStepBeforeRefresh.isSubagentWaitingStep && (
                                (isLiveStreamFresh && chatState.value.stepsByCascadeId[targetCid]?.firstOrNull {
                                    it.stepIndex == resolvedStepIndex
                                }?.let { expectedStepBeforeRefresh.samePendingAction(it) } == true) ||
                                    approvalSyncCoordinator.isStepFreshlyVerifiedFromLiveSteps(
                                        hostId = approvalHostId,
                                        cascadeId = targetCid,
                                        stepIndex = resolvedStepIndex,
                                        expectedStep = expectedStepBeforeRefresh,
                                        maxAgeMs = freshLiveWindowMs,
                                    )
                                )
                            ) || (isWeakLink && proposedCommandLine != null))
                        var preflightFailure: Throwable? = null
                        val precheck = if (isCommandFreshlyLiveVerified) {
                            null
                        } else {
                            withTimeoutOrNull(precheckMaxWaitMs) {
                                val step = try {
                                    withContext(RequestPurposeContext(RequestPurpose.APPROVAL_VERIFY, approvalVerifyTargetContext)) {
                                        readBeforeDeciding(
                                            targetCid, expectedStepBeforeRefresh, resolvedStepIndex, resolvedOrigin, isCloud = false,
                                        )
                                    }
                                } catch (ce: CancellationException) {
                                    throw ce
                                } catch (auth: AntigravityRpcError.Unauthorized) {
                                    throw auth
                                } catch (err: Throwable) {
                                    preflightFailure = err
                                    null
                                }
                                ApprovalPrecheck(step)
                            }
                        }
                        val sendsWithoutPrecheck = isCommandFreshlyLiveVerified ||
                            (precheck == null && proposedCommandLine != null)
                        if (!sendsWithoutPrecheck) {
                            val live = precheck?.step ?: run {
                                val preflightHttp = preflightFailure as? AntigravityRpcError.HttpError
                                val isTimeout = precheck == null || preflightHttp?.statusCode == 504 ||
                                    (preflightFailure?.message?.contains("timed out", ignoreCase = true) == true)
                                val detail = if (isTimeout) {
                                    "Could not verify the pending command (host timed out). Tap Allow to retry."
                                } else {
                                    "Could not verify the pending command"
                                }
                                throw AntigravityRpcError.InteractionRejected(detail)
                            }
                            if (!expectedStepBeforeRefresh.samePendingAction(live)) {
                                if (!live.isWaitingForUser) {
                                    approvalSyncCoordinator.onStepPageReceived(
                                        hostId = approvalHostId,
                                        cascadeId = targetCid,
                                        steps = listOf(live),
                                        coveredStartIndex = live.stepIndex,
                                        coveredEndExclusive = live.stepIndex + 1,
                                        totalStepCount = maxOf(summary?.stepCount ?: 0, live.stepIndex + 1),
                                        generation = approvalGen,
                                        source = ApprovalDiscoverySource.BOUNDED_CATCHUP,
                                    )
                                    conversationSyncStore.clearStepConfirmedWaiting(targetCid)
                                    conversationSyncStore.clearResolvedWaitingStep(
                                        cascadeId = targetCid,
                                        waitingInteractionKey = expectedStepBeforeRefresh.waitingInteractionKey,
                                        approved = live.status != CortexStepStatus.CANCELLED,
                                    )
                                    throw AntigravityRpcError.HttpError(
                                        409,
                                        APPROVAL_ALREADY_RESOLVED,
                                    )
                                }
                                showCurrentRequest(
                                    targetCid,
                                    ApprovalRequestReference.of(expectedStepBeforeRefresh).asListedBy(targetCid, live),
                                )
                                throw AntigravityRpcError.HttpError(409, "The approval changed. Review the current request on Desktop.")
                            }
                        }
                    } else if (!isRejectDecision && !isQuestionOrElicitation &&
                        expectedStepBeforeRefresh != null &&
                        (!expectedStepBeforeRefresh.isSubagentWaitingStep || mayHaveChanged || !expectedStepBeforeRefresh.isComparedByHost())
                    ) {
                        // A recent read is only enough where the host would notice that its request has changed since.
                        val isFreshlyVerified = !mayHaveChanged && (
                            (isWeakLink && expectedStepBeforeRefresh.effectiveRequestedInteraction != null) ||
                                expectedStepBeforeRefresh.isComparedByHost() && (
                                    isLiveStreamFresh ||
                                        approvalSyncCoordinator.isStepFreshlyVerified(
                                            hostId = approvalHostId,
                                            cascadeId = targetCid,
                                            stepIndex = resolvedStepIndex,
                                            maxAgeMs = freshLiveWindowMs,
                                        )
                                    )
                            )
                        if (!isFreshlyVerified) {
                            // The host compares the command it is sent, so only a decision that carries the
                            // exact command may go out without an answer. Anything else waits for one.
                            val maySendUnconfirmed = expectedKind == RequestedInteraction.MemberKind.RUN_COMMAND &&
                                expectedStepBeforeRefresh.hasProposedCommand() && !mayHaveChanged
                            val liveStep = try {
                                withTimeoutOrNull(if (maySendUnconfirmed) APPROVAL_PRECHECK_MAX_WAIT_MS else Long.MAX_VALUE) {
                                    withContext(RequestPurposeContext(RequestPurpose.APPROVAL_VERIFY, approvalVerifyTargetContext)) {
                                        readBeforeDeciding(
                                            targetCid, expectedStepBeforeRefresh, resolvedStepIndex, resolvedOrigin, resolvedCloud,
                                        )
                                    }
                                }
                            } catch (ce: CancellationException) {
                                throw ce
                            } catch (auth: AntigravityRpcError.Unauthorized) {
                                throw auth
                            } catch (_: Throwable) {
                                null
                            }
                            if (liveStep == null && !maySendUnconfirmed) {
                                throw AntigravityRpcError.InteractionRejected(
                                    "Could not verify the pending request. Tap Allow to retry.",
                                )
                            }
                            if (liveStep != null && !liveStep.isWaitingForUser) {
                                val staleKey = expectedStepBeforeRefresh.waitingInteractionKey
                                if (!expectedStepBeforeRefresh.isSubagentWaitingStep) {
                                    approvalSyncCoordinator.onStepPageReceived(
                                        hostId = approvalHostId,
                                        cascadeId = targetCid,
                                        steps = listOf(liveStep),
                                        coveredStartIndex = liveStep.stepIndex,
                                        coveredEndExclusive = liveStep.stepIndex + 1,
                                        totalStepCount = maxOf(summary?.stepCount ?: 0, liveStep.stepIndex + 1),
                                        generation = approvalGen,
                                        source = ApprovalDiscoverySource.BOUNDED_CATCHUP,
                                    )
                                }
                                conversationSyncStore.clearStepConfirmedWaiting(targetCid)
                                conversationSyncStore.clearResolvedWaitingStep(
                                    cascadeId = targetCid,
                                    waitingInteractionKey = staleKey,
                                    approved = liveStep.status != CortexStepStatus.CANCELLED,
                                )
                                throw AntigravityRpcError.HttpError(
                                    409,
                                    APPROVAL_ALREADY_RESOLVED,
                                )
                            }
                            if (liveStep != null && liveStep.isWaitingForUser) {
                                val current = ApprovalRequestReference.of(expectedStepBeforeRefresh).asListedBy(targetCid, liveStep)
                                if (ApprovalRequestReference.isAnotherRequest(expectedStepBeforeRefresh, liveStep)) {
                                    showCurrentRequest(targetCid, current)
                                    throw AntigravityRpcError.HttpError(
                                        409,
                                        "The pending approval changed on Desktop; please review the updated request.",
                                    )
                                }
                                if (liveStep.effectiveRequestedInteraction != null) resolvedStepOverride = current
                            }
                        }
                    }
                }
                if (connectionStore.activeClient() !== client || targetCid in pendingChecks.value) {
                    throw AntigravityRpcError.InteractionRejected(AppNotes.REQUEST_NOT_FRESH)
                }
                val summaryTrajectoryId = summary?.trajectoryId
                val expected = resolvedStepOverride ?: waitingStepForConversation(targetCid, resolvedStepIndex)
                val submissionIdentity = expected?.let { step ->
                    ApprovalIdentity(
                        accountId = connectionStore.state.value.activeAuthUser.takeIf { it.isNotBlank() } ?: "default",
                        hostId = approvalHostId,
                        cascadeId = targetCid,
                        stepIndex = resolvedStepIndex,
                        interactionKey = step.waitingInteractionKey,
                        trajectoryRevision = summaryTrajectoryId ?: step.sourceTrajectoryId,
                        isSubagent = step.isSubagentWaitingStep,
                        subagentCascadeId = step.sourceCascadeId?.takeIf { it.isNotBlank() && it != targetCid },
                    )
                }
                val writeContext = TargetContext(
                    accountId = connectionStore.state.value.activeAuthUser.takeIf { it.isNotBlank() } ?: "default",
                    hostId = approvalHostId,
                    generation = approvalGen,
                    cascadeId = targetCid.takeIf { it.isNotBlank() },
                    requestPurpose = RequestPurpose.INTERACTIVE_WRITE,
                )
                val resolvedClaimed = preClaimedApprovalKey != null &&
                    expected != null &&
                    CascadeChatState.approvalStateKey(targetCid, expected) == preClaimedApprovalKey
                var alreadySettled: Throwable? = null
                isHandedToChatStore = true
                val dispatched = try {
                    withContext(RequestPurposeContext(RequestPurpose.INTERACTIVE_WRITE, writeContext)) {
                        chatStore.resolveWaitingInteraction(
                            client = client,
                            cascadeId = cascadeId,
                            stepIndex = resolvedStepIndex,
                            decision = decision,
                            workspaceUri = workspaceUri,
                            instanceUuidOverride = resolvedOrigin,
                            stepOverride = resolvedStepOverride,
                            summaryTrajectoryId = summaryTrajectoryId,
                            isCloud = resolvedCloud,
                            submissionAlreadyClaimed = resolvedClaimed,
                            onAlreadySettled = { alreadySettled = it },
                        )
                    }
                } catch (error: Throwable) {
                    if (client != null && connectionStore.activeClient() === client && expected != null && submissionIdentity != null) {
                        if (error.isUncertainApproval() && expected.effectiveRequestedInteraction?.kind != RequestedInteraction.MemberKind.ASK_QUESTION &&
                            expected.effectiveRequestedInteraction?.kind != RequestedInteraction.MemberKind.ELICITATION
                        ) {
                            approvalSyncCoordinator.markSubmissionResultUnknown(
                                identity = submissionIdentity,
                                reason = if (error is AntigravityRpcError.HttpError) "http-${error.statusCode}" else "unconfirmed",
                            )
                            val check = PendingApprovalCheck(expected, resolvedOrigin?.takeIf { it.isNotBlank() }, resolvedCloud)
                            checkProgress.update { it - targetCid }
                            pendingChecks.update { it + (targetCid to check) }
                            if (enableForegroundHeartbeatLoop) scheduleApprovalCheck(targetCid, ApprovalCheckTrigger.AFTER_SUBMIT)
                        } else {
                            approvalSyncCoordinator.markSubmissionFailedPreExecution(submissionIdentity, reason = "rejected")
                        }
                    }
                    throw error
                }
                if (targetCid.isNotBlank()) {
                    val resolvedKey = resolvedStepOverride?.waitingInteractionKey
                        ?: "${dispatched.cascadeId}|${dispatched.effectiveTrajectoryId}|${dispatched.stepIndex}"
                    val remainingWaitings = waitingStepsForConversation(targetCid)
                        .filterNot { it.waitingInteractionKey == resolvedKey }
                    if (remainingWaitings.isEmpty()) {
                        clearNotificationStateForCascade(targetCid)
                        conversationSyncStore.clearStepConfirmedWaiting(targetCid)
                    }
                    if (submissionIdentity != null) {
                        approvalSyncCoordinator.markSubmissionConfirmed(submissionIdentity)
                        hostSyncHealthTracker.recordApprovalVerified(
                            hostId = approvalHostId,
                            fromCache = false,
                            generation = approvalGen,
                        )
                    }
                    conversationSyncStore.clearResolvedWaitingStep(
                        cascadeId = targetCid,
                        waitingInteractionKey = resolvedKey,
                        targetCascadeId = dispatched.cascadeId,
                        approved = decision !is InteractionDecision.Reject,
                        remainingWaitingSteps = remainingWaitings,
                    )
                    if (waitingStepsForConversation(targetCid).isEmpty()) {
                        clearNotificationStateForCascade(targetCid)
                        conversationSyncStore.clearStepConfirmedWaiting(targetCid)
                    }
                }
                alreadySettled?.takeIf { failIfAlreadySettled }?.let { throw it }
                dispatched
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            // The chat store reports its own failures. Before that point, this is the only one who can.
            if (!isHandedToChatStore && preClaimedApprovalKey != null) {
                chatStore.showApprovalFailure(targetCid, preClaimedApprovalKey, e)
            }
            throw e
        } finally {
            if (preClaimedApprovalKey != null) {
                chatStore.endApprovalSubmission(preClaimedApprovalKey)
            }
        }
    }

    /**
     * UE v3 Simple composer action while waiting on an approval gate:
     * denies the pending approval ([InteractionDecision.Reject]) and sends the user's message
     * telling the agent what to do instead.
     */
    @Throws(Throwable::class)
    public suspend fun denyPendingApprovalAndSendMessage(
        cascadeId: String,
        message: String,
        waitingStepIndex: Int? = null,
        stepOverride: CascadeStep? = null,
        workspaceUri: String = "",
        attachments: List<ComposerAttachmentChip> = emptyList(),
        modelId: String = settingsStore.state.value.effectiveModelIdFor(cascadeId),
        effort: ThinkingEffortLevel = settingsStore.state.value.effectiveEffortFor(cascadeId),
        mode: CascadeExecutionMode = settingsStore.state.value.selectedMode,
        agentPersona: String = settingsStore.state.value.selectedAgentPersona,
        isCloud: Boolean? = null,
        cloudProjectId: String? = null,
        permissionPreset: AgentPermissionPreset? = null,
        instanceUuidOverride: String? = null,
        preserveDraftInput: Boolean = false,
    ): SendMessageOutcome {
        val targetCid = cascadeId.ifBlank { chatStore.state.value.activeCascadeId }
        val summary = syncState.value.summaries.firstOrNull {
            it.cascadeId == targetCid || AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, targetCid)
        }
        val resolvedCloud = isCloud ?: isSummaryCloudRuntime(targetCid, summary)
        val resolvedWorkspaceUri = workspaceUri.ifBlank { summary?.workspaceUri.orEmpty() }
        val resolvedOrigin = instanceUuidOverride ?: summary?.originInstanceUuid
        val waitingStep = stepOverride ?: waitingStepForConversation(
            cascadeId = targetCid,
            preferredStepIndex = waitingStepIndex,
        )
        if (waitingStep != null && waitingStep.isWaitingForUser && waitingStep.effectiveRequestedInteraction != null) {
            resolveWaitingInteraction(
                cascadeId = targetCid,
                stepIndex = waitingStep.stepIndex,
                decision = InteractionDecision.Reject,
                workspaceUri = resolvedWorkspaceUri.takeIf { it.isNotBlank() },
                instanceUuidOverride = resolvedOrigin,
                stepOverride = waitingStep,
            )
        }
        return sendMessage(
            cascadeId = targetCid,
            message = message,
            workspaceUri = resolvedWorkspaceUri,
            attachments = attachments,
            modelId = modelId,
            effort = effort,
            mode = mode,
            agentPersona = agentPersona,
            isCloud = resolvedCloud,
            cloudProjectId = cloudProjectId ?: summary?.cloudProjectId,
            permissionPreset = permissionPreset,
            instanceUuidOverride = resolvedOrigin,
            isOptimisticDraft = false,
            deliveryStrategy = MessageDeliveryStrategy.UNSPECIFIED,
            preserveDraftInput = preserveDraftInput,
        )
    }

    /** The main agent and a subagent can both wait at the same number; then the number identifies neither. */
    private fun requireOnlyWaitingStepAt(cascadeId: String, stepIndex: Int): CascadeStep? {
        val summaryWaitings = syncState.value.summaries.firstOrNull {
            it.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, cascadeId)
        }?.pendingWaitingSteps.orEmpty()
        val chat = chatStore.state.value
        val waiting = (
            chat.stepsByCascadeId[cascadeId].orEmpty() +
                chat.pendingSubagentWaitingStepsByCascadeId[cascadeId].orEmpty() +
                summaryWaitings
            )
            .filter { it.stepIndex == stepIndex && it.isWaitingForUser && it.effectiveRequestedInteraction != null }
            .distinctBy { it.waitingInteractionKey }
        if (waiting.size > 1) {
            throw AntigravityRpcError.InteractionRejected(
                "Several requests are waiting. Open the conversation to review them.",
            )
        }
        return waiting.firstOrNull()
    }

    private fun isQuestionWaitingStep(step: CascadeStep?): Boolean {
        val kind = step?.effectiveRequestedInteraction?.kind ?: return false
        return kind == dev.antigravity.shared.model.RequestedInteraction.MemberKind.ASK_QUESTION ||
            kind == dev.antigravity.shared.model.RequestedInteraction.MemberKind.ELICITATION
    }

    /**
     * All distinct active waiting steps for [cascadeId] across main-trajectory loaded steps,
     * subagent waiting overlays, and summary metadata, preferring richer loaded/extra copies.
     */
    public fun waitingStepsForConversation(cascadeId: String): List<CascadeStep> {
        if (cascadeId.isBlank()) return emptyList()
        val subagents = chatStore.state.value.pendingSubagentWaitingStepsByCascadeId[cascadeId].orEmpty()
            .filter { it.isWaitingForUser }
        val loadedSteps = chatStore.state.value.stepsByCascadeId[cascadeId].orEmpty()
        val activeMain = CascadeStep.activeMainWaitingSteps(loadedSteps)
        val summary = syncState.value.summaries.firstOrNull {
            it.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, cascadeId)
        }
        val summaryWaitings = summary?.pendingWaitingSteps.orEmpty().filter { ws ->
            ws.isWaitingForUser && !CascadeStep.isResolvedOrSupersededMainWaitingStep(ws, loadedSteps)
        }
        val byKey = linkedMapOf<String, CascadeStep>()
        fun upsert(step: CascadeStep) {
            val key = step.waitingInteractionKey
            val existing = byKey[key]
            if (existing == null || (existing.requestedInteraction == null && step.requestedInteraction != null)) {
                byKey[key] = step
            }
        }
        activeMain.forEach(::upsert)
        summaryWaitings.forEach(::upsert)
        subagents.forEach(::upsert)
        return byKey.values.toList()
    }

    public fun waitingStepForConversation(
        cascadeId: String,
        preferredStepIndex: Int? = null,
    ): CascadeStep? {
        if (cascadeId.isBlank()) return null
        val subagents = chatStore.state.value.pendingSubagentWaitingStepsByCascadeId[cascadeId].orEmpty()
        val steps = chatStore.state.value.stepsByCascadeId[cascadeId].orEmpty()
        val summary = syncState.value.summaries.firstOrNull {
            it.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, cascadeId)
        }
        val summaryWaitings = summary?.pendingWaitingSteps.orEmpty().filter { ws ->
            ws.isWaitingForUser && !CascadeStep.isResolvedOrSupersededMainWaitingStep(ws, steps)
        }

        if (preferredStepIndex != null && preferredStepIndex >= 0) {
            subagents.lastOrNull { it.stepIndex == preferredStepIndex && it.isWaitingForUser }?.let { return it }
            steps.lastOrNull { it.stepIndex == preferredStepIndex && it.isWaitingForUser }?.let { return it }
            summaryWaitings.lastOrNull { it.stepIndex == preferredStepIndex && it.isWaitingForUser }?.let { return it }
        }
        subagents.lastOrNull { it.isWaitingForUser }?.let { return it }
        steps.lastOrNull { it.isWaitingForUser && it.effectiveRequestedInteraction != null }?.let { return it }
        steps.lastOrNull { it.isWaitingForUser }?.let { return it }
        return summaryWaitings.lastOrNull { it.isWaitingForUser }
    }

    public fun isWaitingConversationQuestionOnly(summary: CascadeSummary): Boolean {
        val allWaitings = waitingStepsForConversation(summary.cascadeId)
        if (allWaitings.isEmpty()) return false
        return allWaitings.all(::isQuestionWaitingStep)
    }

    public fun waitingApprovalPreview(summary: CascadeSummary): String? {
        waitingStepForConversation(summary.cascadeId)?.let { step ->
            WaitingInteractionPreviewFormatter.formatPreview(step)?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
        }
        return summary.pendingInteractionTitle?.trim()?.takeIf { it.isNotEmpty() }
    }

    /**
     * Optional test hook overriding a single batch approval attempt while preserving
     * parallel dispatch and the one-time silent transport-error retry wrapper.
     */
    public var batchApprovalItemHandlerForTesting: (suspend (BatchApprovalTarget) -> BatchApprovalItemOutcome)? = null

    private fun riskForStep(step: CascadeStep?, summary: CascadeSummary?): ApprovalRiskClassification {
        if (isQuestionWaitingStep(step)) {
            return ApprovalRiskClassification(level = ApprovalRiskLevel.STANDARD, reason = "")
        }
        val stepPreview = step?.let { WaitingInteractionPreviewFormatter.formatPreview(it)?.trim().orEmpty() }.orEmpty()
        val (preview, _) = if (summary != null) {
            extractBatchApprovalCommandLine(
                step = step,
                summary = summary,
                previewFallback = stepPreview.ifEmpty { waitingApprovalPreview(summary).orEmpty() },
            )
        } else {
            val cmd = step?.runCommand?.commandLine?.trim()?.takeIf { it.isNotEmpty() }
                ?: step?.effectiveRequestedInteraction?.runCommand?.proposedCommandLine?.trim()?.takeIf { it.isNotEmpty() }
                ?: stepPreview
            cmd to (step?.effectiveRequestedInteraction?.kind == dev.antigravity.shared.model.RequestedInteraction.MemberKind.RUN_COMMAND)
        }
        if (preview.isEmpty()) {
            return ApprovalRiskClassification(level = ApprovalRiskLevel.STANDARD, reason = "")
        }
        return ApprovalRiskClassifier.classify(preview)
    }

    public fun isWaitingApprovalHighRisk(summary: CascadeSummary): Boolean {
        if (isWaitingConversationQuestionOnly(summary)) return false
        val approvableSteps = waitingStepsForConversation(summary.cascadeId).filterNot(::isQuestionWaitingStep)
        if (approvableSteps.isEmpty()) {
            val previewText = waitingApprovalPreview(summary).orEmpty()
            val (commandOrPreview, _) = extractBatchApprovalCommandLine(
                step = null,
                summary = summary,
                previewFallback = previewText,
            )
            if (commandOrPreview.isEmpty()) return false
            return ApprovalRiskClassifier.classify(commandOrPreview).level == ApprovalRiskLevel.HIGH
        }
        return approvableSteps.any { riskForStep(it, summary).level == ApprovalRiskLevel.HIGH }
    }

    /**
     * Builds the oldest-first snapshot of pending conversations for Home batch approval.
     * High-risk commands carry an explicit risk reason; question-only rows remain for manual reply.
     */
    public fun buildBatchApprovalItems(summaries: List<CascadeSummary>): List<BatchApprovalItem> {
        return summaries
            .sortedBy { it.updatedAtEpochMs }
            .map { summary ->
                val allWaitings = waitingStepsForConversation(summary.cascadeId)
                val approvableSteps = allWaitings.filterNot(::isQuestionWaitingStep)
                val isQuestionOnly = allWaitings.isNotEmpty() && approvableSteps.isEmpty()
                val step = approvableSteps.lastOrNull() ?: waitingStepForConversation(summary.cascadeId)
                val previewText = step?.let { WaitingInteractionPreviewFormatter.formatPreview(it)?.trim().orEmpty() }
                    ?.takeIf { it.isNotEmpty() }
                    ?: waitingApprovalPreview(summary).orEmpty()
                val (commandOrPreview, isCommand) = extractBatchApprovalCommandLine(
                    step = step,
                    summary = summary,
                    previewFallback = previewText,
                )
                val classification = if (!isQuestionOnly) {
                    val stepClassifications = approvableSteps.map { riskForStep(it, summary) }
                    stepClassifications.firstOrNull { it.level == ApprovalRiskLevel.HIGH }
                        ?: if (commandOrPreview.isNotEmpty()) {
                            ApprovalRiskClassifier.classify(commandOrPreview)
                        } else {
                            stepClassifications.lastOrNull()
                                ?: ApprovalRiskClassification(level = ApprovalRiskLevel.STANDARD, reason = "")
                        }
                } else {
                    ApprovalRiskClassification(
                        level = ApprovalRiskLevel.STANDARD,
                        reason = "",
                    )
                }
                val riskReason = if (!isQuestionOnly && classification.level == ApprovalRiskLevel.HIGH) {
                    classification.reason
                } else {
                    null
                }
                val stepSnapshots = approvableSteps.map { ws ->
                    val wsPreviewFallback = WaitingInteractionPreviewFormatter.formatPreview(ws)?.trim().orEmpty()
                    val (wsPreview, _) = extractBatchApprovalCommandLine(
                        step = ws,
                        summary = summary,
                        previewFallback = wsPreviewFallback,
                    )
                    BatchApprovalStepSnapshot(
                        waitingInteractionKey = ws.waitingInteractionKey,
                        stepIndex = ws.stepIndex,
                        expectedCommandPreview = wsPreview,
                        isSubagent = ws.isSubagentWaitingStep,
                        sourceCascadeId = ws.sourceCascadeId,
                    )
                }
                BatchApprovalItem(
                    cascadeId = summary.cascadeId,
                    title = displayTitleForSummary(summary),
                    stepIndex = step?.stepIndex,
                    commandPreview = commandOrPreview,
                    isCommandPreview = isCommand,
                    isQuestionOnly = isQuestionOnly,
                    riskLevel = classification.level,
                    riskReason = riskReason,
                    isPreselected = !isQuestionOnly && classification.level != ApprovalRiskLevel.HIGH,
                    updatedAtEpochMs = summary.updatedAtEpochMs,
                    opensPage = step?.effectiveRequestedInteraction?.opensPage == true,
                    pendingSteps = stepSnapshots,
                )
            }
    }

    /**
     * Resolves a pending approval for [cascadeId] directly from the Home screen without navigating
     * into the conversation. Returns `true` when approved/denied, or `false` when the pending
     * interaction requires manual reply (e.g. `ASK_QUESTION`) or could not be resolved.
     */
    @Throws(Throwable::class)
    public suspend fun resolveHomeApproval(
        cascadeId: String,
        allow: Boolean,
        preferredStepIndex: Int? = null,
        biometricVerified: Boolean = false,
        stepOverride: CascadeStep? = null,
        decisionOverride: InteractionDecision? = null,
    ): Boolean {
        val targetCid = cascadeId.trim()
        if (targetCid.isEmpty()) return false
        val summary = syncState.value.summaries.firstOrNull {
            it.cascadeId == targetCid || AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, targetCid)
        }
        val resolvedCid = summary?.cascadeId ?: targetCid
        if (stepOverride == null && preferredStepIndex != null && preferredStepIndex >= 0) {
            requireOnlyWaitingStepAt(resolvedCid, preferredStepIndex)
        }
        val existingStep = stepOverride ?: waitingStepForConversation(resolvedCid, preferredStepIndex = preferredStepIndex)
            ?.takeIf { preferredStepIndex == null || preferredStepIndex < 0 || it.stepIndex == preferredStepIndex }
        if (isQuestionWaitingStep(existingStep)) {
            return false
        }
        if (!isVerificationMode && connectionStore.activeClient() == null) return false
        if (isVerificationMode) {
            val stepIdx = existingStep?.stepIndex ?: preferredStepIndex ?: (summary?.currentStepIndex ?: 0)
            chatStore.resolveWaitingInteractionLocally(resolvedCid, stepIndex = stepIdx, approved = allow)
            val resolvedKey = existingStep?.waitingInteractionKey ?: "$resolvedCid||$stepIdx"
            val remaining = waitingStepsForConversation(resolvedCid)
                .filterNot { it.waitingInteractionKey == resolvedKey }
            if (remaining.isEmpty()) {
                settleRequestInList(resolvedCid, approved = allow)
            } else {
                conversationSyncStore.clearResolvedWaitingStep(
                    cascadeId = resolvedCid,
                    waitingInteractionKey = resolvedKey,
                    targetCascadeId = existingStep?.effectiveApprovalTargetCascadeId,
                    approved = allow,
                    remainingWaitingSteps = remaining,
                )
            }
            return true
        }
        val resolvedStep = existingStep ?: run {
            val isCloud = isSummaryCloudRuntime(resolvedCid, summary)
            val singleStepHit = if (preferredStepIndex != null && preferredStepIndex >= 0) {
                try {
                    checkApprovalStep(
                        cascadeId = resolvedCid,
                        sourceCascadeId = resolvedCid,
                        index = preferredStepIndex,
                        origin = summary?.originInstanceUuid,
                        isCloud = isCloud,
                    )?.takeIf { it.isWaitingForUser }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Throwable) {
                    null
                }
            } else {
                null
            }
            singleStepHit ?: run {
                val refreshed = try {
                    forceSyncSteps(
                        cascadeId = resolvedCid,
                        knownStepCount = summary?.stepCount ?: 0,
                        isCloud = isCloud,
                        instanceUuidOverride = summary?.originInstanceUuid,
                    )
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Throwable) {
                    emptyList()
                }
                if (preferredStepIndex != null && preferredStepIndex >= 0) {
                    refreshed.lastOrNull { it.stepIndex == preferredStepIndex && it.isWaitingForUser }
                } else {
                    refreshed.lastOrNull { it.isWaitingForUser && it.effectiveRequestedInteraction != null }
                        ?: refreshed.lastOrNull { it.isWaitingForUser }
                }
            }
        } ?: return false
        if (isQuestionWaitingStep(resolvedStep)) {
            return false
        }
        val decision = decisionOverride ?: when {
            !allow -> InteractionDecision.Reject
            biometricVerified -> InteractionDecision.AllowWithBiometric
            else -> InteractionDecision.AllowOnce
        }
        try {
            resolveWaitingInteraction(
                cascadeId = resolvedCid,
                stepIndex = resolvedStep.stepIndex,
                decision = decision,
                workspaceUri = summary?.workspaceUri,
                instanceUuidOverride = summary?.originInstanceUuid,
                stepOverride = resolvedStep,
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (err: Throwable) {
            if (ProtocolCompatibilityEngine.isInteractionInputNotRegisteredError(err)) {
                return true
            }
            throw err
        }
        return true
    }

    private suspend fun resolveSingleBatchStep(
        resolvedCid: String,
        step: CascadeStep?,
        expectedStepIndex: Int?,
        summary: CascadeSummary?,
    ): BatchApprovalItemOutcome {
        if (isQuestionWaitingStep(step)) return BatchApprovalItemOutcome.SkippedQuestion
        val decision = homeBatchApprovalDecision(step, riskForStep(step, summary).level)
        return try {
            val approved = resolveHomeApproval(
                cascadeId = resolvedCid,
                allow = true,
                preferredStepIndex = step?.stepIndex ?: expectedStepIndex,
                biometricVerified = false,
                stepOverride = step,
                decisionOverride = decision,
            )
            if (approved) {
                BatchApprovalItemOutcome.Approved
            } else {
                BatchApprovalItemOutcome.Failed("Could not approve pending action")
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Throwable) {
            if (pendingChecks.value.containsKey(resolvedCid)) return BatchApprovalItemOutcome.Checking
            val raw = ProtocolCompatibilityEngine.formatUserFacingRpcError(e)
            BatchApprovalItemOutcome.Failed(raw.takeIf { it.isNotBlank() } ?: "Approval failed")
        }
    }

    private suspend fun resolveBatchApprovalItemOnce(
        target: BatchApprovalTarget,
    ): BatchApprovalItemOutcome {
        batchApprovalItemHandlerForTesting?.let { testHandler ->
            return testHandler(target)
        }
        val targetCid = target.cascadeId.trim()
        if (targetCid.isEmpty()) {
            return BatchApprovalItemOutcome.Failed("Missing conversation identifier")
        }
        val summary = syncState.value.summaries.firstOrNull {
            it.cascadeId == targetCid || AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, targetCid)
        }
        val resolvedCid = summary?.cascadeId ?: targetCid

        if (pendingChecks.value.containsKey(resolvedCid)) return BatchApprovalItemOutcome.Checking
        val liveWaitings = waitingStepsForConversation(resolvedCid)
        val liveApprovable = liveWaitings.filterNot(::isQuestionWaitingStep)
        val currentStep = liveApprovable.lastOrNull() ?: waitingStepForConversation(resolvedCid)
        if (!isVerificationMode && (currentStep == null || target.expectedStepIndex == null)) {
            return BatchApprovalItemOutcome.Changed
        }
        if (liveWaitings.isNotEmpty() && liveApprovable.isEmpty()) {
            return BatchApprovalItemOutcome.SkippedQuestion
        }
        if (isQuestionWaitingStep(currentStep)) {
            return BatchApprovalItemOutcome.SkippedQuestion
        }

        if (target.expectedSteps.size > 1) {
            val liveByKey = liveApprovable.associateBy { it.waitingInteractionKey }
            val matchedSteps = mutableListOf<CascadeStep>()
            for (snap in target.expectedSteps) {
                val live = liveByKey[snap.waitingInteractionKey]
                    ?: liveApprovable.singleOrNull { it.stepIndex == snap.stepIndex && it.isSubagentWaitingStep == snap.isSubagent }
                    ?: continue
                val expectedSnapPreview = snap.expectedCommandPreview.trim()
                if (expectedSnapPreview.isNotEmpty() && summary != null) {
                    val liveSnapPreview = extractBatchApprovalCommandLine(
                        step = live,
                        summary = summary,
                        previewFallback = WaitingInteractionPreviewFormatter.formatPreview(live)?.trim().orEmpty(),
                    ).first.trim()
                    if (liveSnapPreview != expectedSnapPreview) {
                        return BatchApprovalItemOutcome.Changed
                    }
                }
                matchedSteps.add(live)
            }
            if (matchedSteps.isEmpty()) {
                return BatchApprovalItemOutcome.Changed
            }
            val stepSemaphore = Semaphore(permits = 4)
            val outcomes = coroutineScope {
                matchedSteps.map { step ->
                    async {
                        stepSemaphore.withPermit {
                            resolveSingleBatchStep(
                                resolvedCid = resolvedCid,
                                step = step,
                                expectedStepIndex = step.stepIndex,
                                summary = summary,
                            )
                        }
                    }
                }.awaitAll()
            }
            outcomes.firstOrNull { it == BatchApprovalItemOutcome.Checking }?.let { return it }
            outcomes.firstOrNull { it is BatchApprovalItemOutcome.Failed }?.let { return it }
            outcomes.firstOrNull { it == BatchApprovalItemOutcome.Changed }?.let { return it }
            val stillWaiting = waitingStepsForConversation(resolvedCid)
            if (stillWaiting.isNotEmpty()) {
                return if (stillWaiting.all(::isQuestionWaitingStep)) {
                    BatchApprovalItemOutcome.SkippedQuestion
                } else {
                    BatchApprovalItemOutcome.Changed
                }
            }
            return BatchApprovalItemOutcome.Approved
        }

        if (target.expectedStepIndex != null) {
            if (currentStep == null || currentStep.stepIndex != target.expectedStepIndex) {
                return BatchApprovalItemOutcome.Changed
            }
        }

        val expectedPreview = target.expectedCommandPreview.trim()
        if (expectedPreview.isNotEmpty() && summary != null) {
            val latestPreview = extractBatchApprovalCommandLine(
                step = currentStep,
                summary = summary,
                previewFallback = currentStep?.let { WaitingInteractionPreviewFormatter.formatPreview(it)?.trim().orEmpty() }
                    ?.takeIf { it.isNotEmpty() }
                    ?: waitingApprovalPreview(summary).orEmpty(),
            ).first.trim()
            if (latestPreview != expectedPreview) {
                return BatchApprovalItemOutcome.Changed
            }
        }

        val outcome = resolveSingleBatchStep(
            resolvedCid = resolvedCid,
            step = currentStep,
            expectedStepIndex = currentStep?.stepIndex ?: target.expectedStepIndex,
            summary = summary,
        )
        if (outcome == BatchApprovalItemOutcome.Approved) {
            val stillWaiting = waitingStepsForConversation(resolvedCid)
            if (stillWaiting.isNotEmpty() && stillWaiting.all(::isQuestionWaitingStep)) {
                return BatchApprovalItemOutcome.SkippedQuestion
            }
        }
        return outcome
    }

    /**
     * Verifies that the target conversation's pending step index and command preview have not
     * changed since snapshot, then approves it through the same single-Allow path without changing
     * `activeCascadeId`. No automatic retry: failed rows expose an explicit per-row Retry action.
     */
    @Throws(Throwable::class)
    public suspend fun resolveBatchApprovalItem(
        target: BatchApprovalTarget,
    ): BatchApprovalItemOutcome = resolveBatchApprovalItemOnce(target)

    /**
     * Resolves each [BatchApprovalTarget] in parallel (up to [maxConcurrency], default 4)
     * without switching `activeCascadeId`, invoking [onItemResolved] as soon as each item lands.
     */
    @Throws(Throwable::class)
    public suspend fun resolveBatchApprovals(
        targets: List<BatchApprovalTarget>,
        maxConcurrency: Int = 4,
        onItemResolved: ((cascadeId: String, outcome: BatchApprovalItemOutcome) -> Unit)? = null,
    ): Map<String, BatchApprovalItemOutcome> {
        if (targets.isEmpty()) return emptyMap()
        return withInteractivePriority(cascadeId = null) {
        val semaphore = Semaphore(permits = maxConcurrency.coerceAtLeast(1))
        val resultsMutex = Mutex()
        val results = LinkedHashMap<String, BatchApprovalItemOutcome>(targets.size)
        coroutineScope {
            targets.map { target ->
                async {
                    val outcome = semaphore.withPermit {
                        resolveBatchApprovalItem(target)
                    }
                    resultsMutex.withLock {
                        results[target.cascadeId] = outcome
                        onItemResolved?.invoke(target.cascadeId, outcome)
                    }
                }
            }.awaitAll()
        }
        results
        }
    }

    /**
     * The person stopped this turn. What it had asked for may still stand there until its computer answers. A message
     * since then begins another turn, also when it was written on the computer.
     */
    public fun isTurnManuallyCancelled(cascadeId: String): Boolean {
        val stop = manualStops.value.entries.firstOrNull {
            it.key == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier(it.key, cascadeId)
        } ?: return false
        val before = stop.value ?: return true
        val now = lastMessageIndex(cascadeId) ?: return true
        return now <= before
    }

    private fun lastMessageIndex(cascadeId: String): Int? =
        chatStore.state.value.stepsByCascadeId[cascadeId]?.lastOrNull { it.type == CortexStepType.USER_INPUT }?.stepIndex

    private fun forgetManualStop(cascadeId: String) = manualStops.update { prev ->
        prev.filterKeys { it != cascadeId && !AntigravityCloudDetector.matchesCascadeIdentifier(it, cascadeId) }
    }

    /** Stop, for whoever looks at the screen. When the computer doesn't take it, a notice says so and the turn goes on. */
    @Throws(CancellationException::class)
    public suspend fun stopConversation(cascadeId: String, instanceUuidOverride: String? = null) {
        try {
            cancelActiveTurn(cascadeId, instanceUuidOverride)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            forgetManualStop(cascadeId)
            reportFailedWrite(cascadeId, "stop the conversation", "停止对话", e)
        }
    }

    @Throws(Throwable::class)
    public suspend fun cancelActiveTurn(
        cascadeId: String,
        instanceUuidOverride: String? = null,
    ) {
        if (cascadeId.isNotBlank()) {
            clearStreamingIdleGrace(cascadeId)
            // One the computer hasn't confirmed can still get another number: it would look like a newer message.
            val last = lastMessageIndex(cascadeId)?.takeUnless { chatStore.state.value.isPendingOptimisticStep(cascadeId, it) }
            manualStops.update { it + (cascadeId to last) }
            lastNotifiedSignatureByCascadeId.update { prev ->
                prev.filterKeys { k -> k != cascadeId && !AntigravityCloudDetector.matchesCascadeIdentifier(k, cascadeId) }
            }
        }
        optimisticSendActiveUntilMsByCascadeId.update { it - cascadeId }
        if (cascadeId.isNotBlank()) {
            clearUnsentQueuedTombstones(cascadeId)
        }
        val isRelayCancel = connectionStore.state.value.activeHost?.channel == RemoteConnectionChannel.CLOUD_RELAY
        val resolvedCancelOrigin = if (!isRelayCancel) {
            instanceUuidOverride
        } else {
            instanceUuidOverride?.takeIf { it.isNotBlank() }
                ?: syncState.value.summaries.firstOrNull {
                    it.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, cascadeId)
                }?.originInstanceUuid?.takeIf { it.isNotBlank() }
                ?: (connectionStore.state.value.selectedHostScope as? AgentsHostFilterScope.LocalHost)?.id?.takeIf { it.isNotBlank() }
        }
        withInteractivePriority(cascadeId.takeIf { it.isNotBlank() }) {
            chatStore.cancelActiveTurn(
                client = connectionStore.activeClient(),
                cascadeId = cascadeId,
                instanceUuidOverride = resolvedCancelOrigin,
            )
        }
        // Otherwise the computer says that the turn has ended.
        if (isVerificationMode) settleInList(cascadeId, CortexStepStatus.CANCELLED, STOPPED_SUBTITLE)
    }

    public fun setAppForeground(isForeground: Boolean) {
        isAppInForegroundState.value = isForeground
    }

    public fun clearNotificationStateForCascade(cascadeId: String) {
        if (cascadeId.isBlank()) return
        forgetManualStop(cascadeId)
        lastNotifiedSignatureByCascadeId.update { prev ->
            prev.filterKeys { k -> k != cascadeId && !AntigravityCloudDetector.matchesCascadeIdentifier(k, cascadeId) }
        }
    }

    private fun handleSummaryTransitions(
        transitions: List<SummaryStatusTransition>,
        isInitialSync: Boolean,
    ) {
        if (transitions.isNotEmpty()) {
            val updatedSummaries = transitions.map { it.updated }
            chatStore.syncSubagentWaitingStepsFromSummaries(updatedSummaries)
            chatStore.reconcileSupersededCachedWaitingSteps(updatedSummaries)
            val activeCidForPreload = chatStore.state.value.activeCascadeId
            val stepsByIdForPreload = chatStore.state.value.stepsByCascadeId
            val newlyUnreadPreloadIds = mutableListOf<String>()
            for ((previous, updated) in transitions) {
                val cid = updated.cascadeId
                if (cid.isBlank()) continue
                val wasActive = previous?.status == CortexStepStatus.IN_PROGRESS ||
                    previous?.status == CortexStepStatus.PENDING
                val isTurnEnded = updated.status == CortexStepStatus.DONE ||
                    updated.status == CortexStepStatus.CANCELLED ||
                    updated.status == CortexStepStatus.ERROR ||
                    updated.status == CortexStepStatus.UNSPECIFIED
                if (wasActive && isTurnEnded) {
                    clearUnsentQueuedTombstones(cid)
                }
                val isRunningOrWaiting = updated.status == CortexStepStatus.IN_PROGRESS ||
                    updated.status == CortexStepStatus.PENDING ||
                    updated.status == CortexStepStatus.WAITING ||
                    updated.status == CortexStepStatus.BLOCKED
                val stepAdvanced = updated.stepCount > (previous?.stepCount ?: 0)
                val missingApproval = (updated.status == CortexStepStatus.WAITING || updated.status == CortexStepStatus.BLOCKED) &&
                    previous?.status != updated.status && updated.pendingWaitingSteps.none { it.isWaitingForUser }
                val allowAutoStreamCatchUp = enableForegroundHeartbeatLoop || conversationSyncStore.hasActiveSummaryStream()
                val pushCovered = updated.originInstanceUuid?.let(approvalSyncCoordinator.hasApprovalPush) == true
                if (!isVerificationMode && allowAutoStreamCatchUp && !updated.isArchived && !updated.isCloud && isRunningOrWaiting &&
                    ((stepAdvanced && !pushCovered) || missingApproval)
                ) {
                    scheduleBoundedRunningApprovalCatchUp(
                        reason = CatchUpReason.RUNNING_STEP_DELTA,
                        targetHostId = updated.originInstanceUuid,
                    )
                }
                val isNonActiveConversation = cid != activeCidForPreload &&
                    !AntigravityCloudDetector.matchesCascadeIdentifier(cid, activeCidForPreload)
                if (!isVerificationMode && !isInitialSync && !updated.isArchived && isNonActiveConversation && updated.isUnread) {
                    val existingSteps = stepsByIdForPreload[cid].orEmpty()
                    val existingExtent = CascadeStep.coveredStepExtent(existingSteps)
                    val becameUnreadOrAdvanced = previous?.isUnread != true || stepAdvanced || updated.updatedAtEpochMs > (previous?.updatedAtEpochMs ?: 0L)
                    if (becameUnreadOrAdvanced && (existingSteps.isEmpty() || updated.stepCount > existingExtent || previous?.isUnread != true)) {
                        newlyUnreadPreloadIds.add(cid)
                    }
                }
            }
            if (newlyUnreadPreloadIds.isNotEmpty()) {
                scheduleConversationPreload(priorityCascadeIds = newlyUnreadPreloadIds)
            }
        }
        if (isVerificationMode || isInitialSync || transitions.isEmpty()) return
        val appearance = settingsStore.state.value.appearance
        if (!appearance.notificationsEnabled) return
        val inForeground = isAppInForegroundState.value
        val activeCid = chatStore.state.value.activeCascadeId

        for ((previous, updated) in transitions) {
            if (updated.isArchived) continue
            val cid = updated.cascadeId
            if (cid.isBlank()) continue
            val effectivePrevStatus = previous?.status ?: if (
                updated.status == CortexStepStatus.WAITING || updated.status == CortexStepStatus.BLOCKED
            ) {
                CortexStepStatus.IN_PROGRESS
            } else {
                continue
            }

            val wasManual = isTurnManuallyCancelled(cid)
            if (wasManual && (
                updated.status == CortexStepStatus.CANCELLED ||
                    updated.status == CortexStepStatus.DONE ||
                    updated.status == CortexStepStatus.UNSPECIFIED
                )
            ) {
                forgetManualStop(cid)
            }

            val prevWaitingKeys = previous?.pendingWaitingSteps?.map { it.waitingInteractionKey }.orEmpty()
            val updatedWaitingKeys = updated.pendingWaitingSteps.map { it.waitingInteractionKey }
            val hasNewWaitingInteraction = updatedWaitingKeys.isNotEmpty() && updatedWaitingKeys != prevWaitingKeys

            val shouldNotify = NotificationTransitionPolicy.shouldNotify(
                previousStatus = effectivePrevStatus,
                newStatus = updated.status,
                wasManuallyCancelled = wasManual,
                notificationsEnabled = appearance.notificationsEnabled,
                suppressManualStopNotification = appearance.suppressManualStopNotification,
                hasNewWaitingInteraction = hasNewWaitingInteraction,
            )
            if (!shouldNotify) {
                if (updated.status != CortexStepStatus.WAITING && updated.status != CortexStepStatus.BLOCKED) {
                    lastNotifiedSignatureByCascadeId.update { prev ->
                        prev.filterKeys { k -> k != cid && !AntigravityCloudDetector.matchesCascadeIdentifier(k, cid) }
                    }
                }
                continue
            }

            val isViewingThisChat = inForeground &&
                activeCid.isNotBlank() &&
                (activeCid == cid || AntigravityCloudDetector.matchesCascadeIdentifier(activeCid, cid))
            if (isViewingThisChat) continue

            val waitingStep = chatStore.state.value.pendingWaitingStepsFor(cid).lastOrNull()
                ?: updated.pendingWaitingSteps.lastOrNull { it.isWaitingForUser }
            val pendingPreview = waitingStep?.let { WaitingInteractionPreviewFormatter.formatPreview(it) }
                ?: updated.pendingInteractionTitle?.takeIf { it.isNotBlank() }

            val waitingKeySig = waitingStep?.waitingInteractionKey.orEmpty()
            val signature = "${updated.status.name}|${updated.stepCount}|$waitingKeySig|${pendingPreview.orEmpty()}"
            if (lastNotifiedSignatureByCascadeId.value[cid] == signature) {
                continue
            }
            lastNotifiedSignatureByCascadeId.update { it + (cid to signature) }

            val resolvedStepIndex = waitingStep?.stepIndex ?: maxOf(1, updated.currentStepIndex)
            val resolvedTotalSteps = maxOf(updated.totalSteps, resolvedStepIndex)
            val seq = notificationEventSeq.updateAndGet { it + 1L }
            val event = ConversationNotificationEvent(
                id = "notif-$cid-$seq",
                cascadeId = cid,
                title = updated.title.ifBlank { "Agent task" },
                previousStatus = effectivePrevStatus,
                newStatus = updated.status,
                stepIndex = resolvedStepIndex,
                totalSteps = resolvedTotalSteps,
                pendingActionPreview = pendingPreview,
                isApproval = updated.status == CortexStepStatus.WAITING || updated.status == CortexStepStatus.BLOCKED,
                approvalRequestId = waitingStep?.takeIf { it.isWaitingForUser }?.let { ApprovalRequestReference.of(it).encoded },
            )
            _notificationEvents.tryEmit(event)
        }
    }

    /**
     * Fetches the affected-file preview for undoing a user message at [userStepIndex]
     * (rewinding the trajectory to `userStepIndex - 1`, matching Antigravity Browser).
     */
    @Throws(Throwable::class)
    public suspend fun fetchRevertPreviewForUserMessage(
        cascadeId: String,
        userStepIndex: Int,
        isCloudOverride: Boolean? = null,
        instanceUuidOverride: String? = null,
    ): RevertPreviewResult {
        val targetCascadeId = cascadeId.ifBlank { chatStore.state.value.activeCascadeId }
        val summary = syncState.value.summaries.firstOrNull { it.cascadeId == targetCascadeId }
        val resolvedIsCloud = isCloudOverride ?: isSummaryCloudRuntime(targetCascadeId, summary)
        val resolvedOriginUuid = instanceUuidOverride ?: summary?.originInstanceUuid
        return chatStore.fetchRevertPreview(
            client = connectionStore.activeClient(),
            cascadeId = targetCascadeId,
            stepIndex = userStepIndex - 1,
            isCloud = resolvedIsCloud,
            instanceUuidOverride = resolvedOriginUuid,
        )
    }

    /**
     * Undoes a user message at [userStepIndex] (sending `stepIndex = userStepIndex - 1` to
     * `LanguageServerService/RevertToCascadeStep` on Desktop or
     * `JetskiRemoteAgentProxyService/RevertCascadeToStep` on Cloud), restores the message text
     * into the composer draft for immediate edit-and-resend, and optimistically marks any running
     * summary idle with full rollback on failure.
     */
    @Throws(Throwable::class)
    public suspend fun revertToUserMessage(
        cascadeId: String,
        userStepIndex: Int,
        conversationOnly: Boolean = false,
        restoredDraftText: String? = null,
        isCloudOverride: Boolean? = null,
        instanceUuidOverride: String? = null,
        longTextLimit: Int = LongText.DEFAULT_LIMIT,
    ): Boolean {
        val targetCascadeId = cascadeId.ifBlank { chatStore.state.value.activeCascadeId }
        val summary = syncState.value.summaries.firstOrNull { it.cascadeId == targetCascadeId }
        val resolvedIsCloud = isCloudOverride ?: isSummaryCloudRuntime(targetCascadeId, summary)
        val resolvedOriginUuid = instanceUuidOverride ?: summary?.originInstanceUuid
        val targetStep = chatStore.state.value.stepsByCascadeId[targetCascadeId]
            ?.firstOrNull { it.stepIndex == userStepIndex }
        val rawPromptToRestore = restoredDraftText ?: targetStep?.userInput
        val split = LongText.split(
            promptText = rawPromptToRestore,
            userInputItems = targetStep?.userInputItems.orEmpty(),
            columns = LongText.DEFAULT_COLUMNS,
            limit = longTextLimit,
        )
        val promptToRestore = if (split.hasCards) split.bubblePromptText else rawPromptToRestore
        val addedCardChipIds = mutableListOf<String>()
        if (split.hasCards) {
            val baseMs = currentTimeMillis()
            split.cards.forEachIndexed { idx, card ->
                val chipId = "paste-revert-$baseMs-$idx"
                workspaceStore.addComposerChip(ComposerAttachmentChip.pastedText(id = chipId, text = card.text))
                addedCardChipIds.add(chipId)
            }
        }
        val previousSummaryStatus = summary?.status
        val shouldMarkIdle = previousSummaryStatus == CortexStepStatus.IN_PROGRESS ||
            previousSummaryStatus == CortexStepStatus.PENDING
        optimisticSendActiveUntilMsByCascadeId.update { it - targetCascadeId }
        if (shouldMarkIdle) {
            conversationSyncStore.updateSummaries { list ->
                list.map { item ->
                    if (item.cascadeId == targetCascadeId) item.copy(status = CortexStepStatus.DONE) else item
                }
            }
        }
        val succeeded = chatStore.revertToStep(
            client = connectionStore.activeClient(),
            cascadeId = targetCascadeId,
            stepIndex = userStepIndex - 1,
            conversationOnly = conversationOnly,
            restoredDraftText = promptToRestore,
            isCloud = resolvedIsCloud,
            instanceUuidOverride = resolvedOriginUuid,
        )
        if (!succeeded) {
            for (chipId in addedCardChipIds) {
                workspaceStore.removeComposerChip(chipId)
            }
            if (shouldMarkIdle) {
                val statusToRestore = previousSummaryStatus ?: CortexStepStatus.IN_PROGRESS
                conversationSyncStore.updateSummaries { list ->
                    list.map { item ->
                        if (item.cascadeId == targetCascadeId) item.copy(status = statusToRestore) else item
                    }
                }
            }
        }
        return succeeded
    }

    public fun dismissForkWarning() {
        chatStore.dismissForkWarning()
    }

    /**
     * Forks [cascadeId] from assistant step [forkAtStepIndex] into a new independent conversation
     * using `LanguageServerService/ForkConversation` (Desktop/Relay) or
     * `JetskiRemoteAgentProxyService/ForkConversation` (Cloud Direct), matching Antigravity Browser 2.38.0.
     *
     * On success, inserts an immediate summary stub for `result.newCascadeId`, pre-seeds forked steps,
     * and launches a background refresh so authoritative server metadata syncs cleanly.
     */
    @Throws(Throwable::class)
    public suspend fun forkConversation(
        cascadeId: String,
        forkAtStepIndex: Int,
        target: ForkConversationTarget = ForkConversationTarget.CURRENT_WORKSPACE,
        isCloudOverride: Boolean? = null,
        instanceUuidOverride: String? = null,
    ): ForkConversationResult? {
        val targetCascadeId = cascadeId.ifBlank { chatStore.state.value.activeCascadeId }.trim()
        if (targetCascadeId.isEmpty()) return null
        val summary = syncState.value.summaries.firstOrNull {
            it.cascadeId == targetCascadeId ||
                AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, targetCascadeId)
        }
        val resolvedIsCloud = isCloudOverride ?: isSummaryCloudRuntime(targetCascadeId, summary)
        val resolvedOriginUuid = instanceUuidOverride ?: summary?.originInstanceUuid
        val sourceWorkspaceUris = listOfNotNull(
            summary?.workspaceUri?.trim()?.takeIf { it.isNotEmpty() },
        )
        val result = chatStore.forkConversation(
            client = connectionStore.activeClient(),
            cascadeId = targetCascadeId,
            forkAtStepIndex = forkAtStepIndex,
            target = target,
            sourceWorkspaceUris = sourceWorkspaceUris,
            isCloud = resolvedIsCloud,
            instanceUuidOverride = resolvedOriginUuid,
        ) ?: return null

        val newId = result.newCascadeId.trim()
        if (newId.isEmpty()) return null

        val nowMs = currentTimeMillis()
        val resolvedWorkspaceUri = result.newWorkspaceUri.ifBlank { summary?.workspaceUri.orEmpty() }
        val resolvedProjectSlug = result.newWorkspaceName.ifBlank {
            summary?.projectSlug?.takeIf { it.isNotBlank() }
                ?: resolvedWorkspaceUri.substringAfterLast('/').ifBlank { "Workspace" }
        }
        val baseTitle = summary?.title?.trim()?.takeIf { it.isNotEmpty() } ?: "Forked Conversation"
        val stubSummary = CascadeSummary(
            cascadeId = newId,
            title = baseTitle,
            projectSlug = resolvedProjectSlug,
            workspaceUri = resolvedWorkspaceUri,
            branchName = summary?.branchName.orEmpty().ifBlank { "main" },
            status = CortexStepStatus.DONE,
            stepCount = (if (result.forkedAtStepIndex >= 0) result.forkedAtStepIndex + 1 else (forkAtStepIndex + 1)).coerceAtLeast(1),
            updatedAtEpochMs = nowMs,
            statusSubtitle = "Forked conversation",
            isUnread = false,
            modelLabel = summary?.modelLabel
                ?: settingsStore.state.value.selectedModel?.displayName
                ?: settingsStore.state.value.selectedModelId,
            isCloud = resolvedIsCloud,
            cloudProjectId = if (resolvedIsCloud) {
                result.newProjectId.ifBlank { summary?.cloudProjectId.orEmpty() }.takeIf { it.isNotBlank() }
            } else {
                summary?.cloudProjectId
            },
            localProjectId = if (!resolvedIsCloud) {
                result.newProjectId.ifBlank { summary?.localProjectId.orEmpty() }.takeIf { it.isNotBlank() }
            } else {
                summary?.localProjectId
            },
            originInstanceUuid = resolvedOriginUuid,
            originHostName = summary?.originHostName,
            lastUserViewTimeEpochMs = nowMs,
            permissionPreset = summary?.permissionPreset,
        )
        conversationSyncStore.updateSummaries { existing ->
            if (existing.any { it.cascadeId == newId || AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, newId) }) {
                existing
            } else {
                listOf(stubSummary) + existing
            }
        }
        if (resolvedIsCloud) {
            knownCloudCascadeIds.update { it + newId }
        }
        if (!isVerificationMode) {
            scope.launch {
                try {
                    refreshWorkspacesAndSummaries()
                } catch (c: CancellationException) {
                    throw c
                } catch (_: Throwable) {
                    // Best-effort refresh; optimistic stub is already visible.
                }
            }
        }
        return result
    }

    public fun feedbackForStep(cascadeId: String, stepIndex: Int): MessageFeedbackKind? =
        chatStore.state.value.feedbackForStep("$cascadeId-$stepIndex")

    /**
     * Toggles thumbs-up / thumbs-down feedback for an assistant response step and dispatches
     * best-effort `RecordAnalyticsEvent` (`agent_response_feedback_submitted`) on live Desktop hosts.
     */
    @Throws(Throwable::class)
    public suspend fun submitStepFeedback(
        cascadeId: String,
        stepIndex: Int,
        feedback: MessageFeedbackKind,
        modelName: String? = null,
        executionId: String = "",
        isCloudOverride: Boolean? = null,
        instanceUuidOverride: String? = null,
    ): MessageFeedbackKind? {
        val targetCascadeId = cascadeId.ifBlank { chatStore.state.value.activeCascadeId }
        val summary = syncState.value.summaries.firstOrNull { it.cascadeId == targetCascadeId }
        val resolvedIsCloud = isCloudOverride ?: isSummaryCloudRuntime(targetCascadeId, summary)
        val resolvedOriginUuid = instanceUuidOverride ?: summary?.originInstanceUuid
        val step = chatStore.state.value.stepsByCascadeId[targetCascadeId]
            ?.firstOrNull { it.stepIndex == stepIndex }
        val resolvedModelName = modelName?.takeIf { it.isNotBlank() }
            ?: step?.recordedModelId?.takeIf { it.isNotBlank() }
            ?: settingsStore.state.value.selectedModelId
        return chatStore.submitStepFeedback(
            client = connectionStore.activeClient(),
            cascadeId = targetCascadeId,
            stepIndex = stepIndex,
            feedback = feedback,
            modelName = resolvedModelName,
            executionId = executionId,
            isCloud = resolvedIsCloud,
            instanceUuidOverride = resolvedOriginUuid,
        )
    }

    /**
     * Sets or clears explicit assistant step feedback (used by Swift bridge to stay 1:1 synchronized).
     */
    @Throws(Throwable::class)
    public suspend fun setStepFeedback(
        cascadeId: String,
        stepIndex: Int,
        feedback: MessageFeedbackKind?,
        modelName: String,
        executionId: String,
        isCloud: Boolean,
        instanceUuidOverride: String? = null,
    ) {
        val targetCascadeId = cascadeId.ifBlank { chatStore.state.value.activeCascadeId }
        val resolvedModelName = modelName.ifBlank {
            chatStore.state.value.stepsByCascadeId[targetCascadeId]
                ?.firstOrNull { it.stepIndex == stepIndex }
                ?.recordedModelId
                ?.takeIf { it.isNotBlank() }
                ?: settingsStore.state.value.selectedModelId
        }
        chatStore.setStepFeedback(
            client = connectionStore.activeClient(),
            cascadeId = targetCascadeId,
            stepIndex = stepIndex,
            feedback = feedback,
            modelName = resolvedModelName,
            executionId = executionId,
            isCloud = isCloud,
            instanceUuidOverride = instanceUuidOverride,
        )
    }

    @Throws(Throwable::class)
    public suspend fun replayPendingOutbox(
        modelId: String = "MODEL_PLACEHOLDER_M37",
        effort: ThinkingEffortLevel = ThinkingEffortLevel.HIGH,
        mode: CascadeExecutionMode = CascadeExecutionMode.PLANNING,
    ): OutboxReplayResult = withContext(workDispatcher) {
        replayPendingOutboxInternal(
            modelId = modelId,
            effort = effort,
            mode = mode,
            promotePersistentFailureToRetry = false,
            respectRetrySchedule = false,
        ).also { scheduleOutboxAutoReplay() }
    }

    @Throws(Throwable::class)
    public suspend fun replayPendingOutboxNow(
        modelId: String = settingsStore.state.value.selectedModelId,
        effort: ThinkingEffortLevel = settingsStore.state.value.selectedEffort,
        mode: CascadeExecutionMode = settingsStore.state.value.selectedMode,
    ): OutboxReplayResult = withContext(workDispatcher) {
        replayPendingOutboxInternal(
            modelId = modelId,
            effort = effort,
            mode = mode,
            promotePersistentFailureToRetry = true,
        ).also { scheduleOutboxAutoReplay() }
    }

    internal suspend fun replayPendingOutboxInternal(
        modelId: String,
        effort: ThinkingEffortLevel,
        mode: CascadeExecutionMode,
        promotePersistentFailureToRetry: Boolean,
        incrementRetryOnSkippedUnreachable: Boolean = false,
        respectRetrySchedule: Boolean = false,
    ): OutboxReplayResult {
        val client = connectionStore.activeClient()
        if (client == null && !incrementRetryOnSkippedUnreachable && !promotePersistentFailureToRetry) {
            return OutboxReplayResult(0)
        }
        val matchedModel = settingsStore.state.value.models.firstOrNull { it.containsModelId(modelId) }
        val resolvedModelId = matchedModel?.resolvedModelId(effort) ?: modelId
        val resolvedIsAlias = matchedModel?.resolvedIsModelAlias(effort) ?: !resolvedModelId.startsWith("MODEL_")
        val autoPinEnabled = workspaceStore.state.value.displayOptions.autoPinOnMessage
        val effectiveDelays = outboxBackoffDelaysMs.ifEmpty { OutboxRetryPolicy.BACKOFF_DELAYS_MS }
        val maxRetries = effectiveDelays.size.coerceAtLeast(1)
        var migratedWasOfflineDraft = false
        val migratedCascadeIds = LinkedHashMap<String, String>()
        val knownSlashCommandsForReplay = SlashCommandItem.commands(
            isRemoteAgent = false,
            customSkills = effectiveCustomSkillsForSlashMenu(),
            isNewConversation = false,
            liveCommands = if (isVerificationMode) null else settingsStore.state.value.liveSlashCommands,
        ) + SlashCommandItem.allCommands
        val replayed = chatStore.replayPendingOutbox(
            client = client,
            modelId = resolvedModelId,
            effort = effort,
            mode = mode,
            isModelAlias = resolvedIsAlias,
            promotePersistentFailureToRetry = promotePersistentFailureToRetry,
            incrementRetryOnSkippedUnreachable = incrementRetryOnSkippedUnreachable,
            respectRetrySchedule = respectRetrySchedule,
            maxAutoRetries = maxRetries,
            backoffDelaysMs = effectiveDelays,
            knownSlashCommands = knownSlashCommandsForReplay,
            findMissingSkill = { entry ->
                if (entry.isCloud) {
                    null
                } else {
                    findMissingSkill(
                        message = entry.messageText.orEmpty(),
                        attachments = entry.attachments,
                        workspaceUri = entry.workspaceUri,
                        cascadeId = entry.cascadeId,
                        instanceUuidOverride = entry.instanceUuidOverride,
                        hasWaited = true,
                    )
                }
            },
            shouldReplayEntry = { entry ->
                val liveConn = connectionStore.state.value
                if (!liveConn.isDeviceNetworkReachable) {
                    false
                } else if (entry.isCloud) {
                    !liveConn.hasPairedBackend || liveConn.isHostScopeOnline(AgentsHostFilterScope.AntigravityCloud)
                } else {
                    if (!liveConn.hasPairedBackend) {
                        true
                    } else {
                        val resolvedTargetUuid = entry.instanceUuidOverride?.trim()?.takeIf { it.isNotEmpty() }
                            ?: conversationSyncStore.state.value.summaries.firstOrNull {
                                it.cascadeId == entry.cascadeId ||
                                    AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, entry.cascadeId)
                            }?.originInstanceUuid?.trim()?.takeIf { it.isNotEmpty() }
                        if (resolvedTargetUuid != null) {
                            liveConn.isLocalHostOnline(instanceId = resolvedTargetUuid, hostname = null)
                        } else {
                            liveConn.isConnected && liveConn.activeHost?.isOnline != false
                        }
                    }
                }
            },
            unreachableReasonForEntry = { entry ->
                val liveConn = connectionStore.state.value
                when {
                    !liveConn.isDeviceNetworkReachable -> "No internet connection"
                    entry.isCloud -> "Antigravity Cloud is unreachable"
                    else -> {
                        val hostLabel = liveConn.availableRelayInstances
                            .firstOrNull { it.uuid == entry.instanceUuidOverride }?.name
                            ?: liveConn.activeHost?.hostname
                            ?: "Desktop host"
                        "$hostLabel is offline"
                    }
                }
            },
            onCascadeMigrated = { oldId, newId, isCloud ->
                if (oldId.isNotBlank() && newId.isNotBlank() && oldId != newId) {
                    migratedCascadeIds[oldId] = newId
                }
                if (oldId.startsWith("cas-") || oldId.startsWith("cascade-new-")) {
                    migratedWasOfflineDraft = true
                }
                conversationSyncStore.replaceCascadeId(oldId, newId)
                orchestrationStore.migrateCascadeId(oldId, newId)
                settingsStore.migrateConversationModelSelection(oldId, newId)
                if (isCloud || oldId in knownCloudCascadeIds.value) {
                    knownCloudCascadeIds.update { (it - oldId) + newId }
                }
            },
            onEntryReplayed = { cid, isCloud ->
                if (isCloud) {
                    knownCloudCascadeIds.update { it + cid }
                }
                val replayWindowMs = optimisticSendWindowMs(isCloud)
                conversationSyncStore.protectSummaryTemporarily(cid, ttlMs = replayWindowMs)
                optimisticSendActiveUntilMsByCascadeId.update { it + (cid to (currentTimeMillis() + replayWindowMs)) }
                val existing = conversationSyncStore.state.value.summaries.firstOrNull { it.cascadeId == cid }
                val shouldPinReplayed = autoPinEnabled || (migratedWasOfflineDraft && existing?.isPinned == true)
                if (existing != null) {
                    conversationSyncStore.upsertSummary(
                        existing.copy(
                            status = CortexStepStatus.IN_PROGRESS,
                            statusSubtitle = "Running...",
                            updatedAtEpochMs = currentTimeMillis(),
                            isPinned = existing.isPinned || shouldPinReplayed,
                            hasAuthoritativeAnnotations = existing.hasAuthoritativeAnnotations || shouldPinReplayed,
                        )
                    )
                }
                if (shouldPinReplayed &&
                    !isVerificationMode &&
                    cid.isNotBlank() &&
                    !cid.startsWith("cas-") &&
                    !cid.startsWith("cascade-new-")
                ) {
                    conversationSyncStore.recordPendingPinOverride(cid, isPinned = true)
                    dispatchAutoPinWriteToBackend(
                        cascadeId = cid,
                        instanceUuidOverride = existing?.originInstanceUuid,
                        previousPinned = false,
                    )
                }
                if (!isVerificationMode && chatStore.state.value.activeCascadeId == cid) {
                    startLiveChatStream(cid)
                }
            },
            onEntryFailedPermanently = { failed ->
                val existing = conversationSyncStore.state.value.summaries.firstOrNull { it.cascadeId == failed.cascadeId }
                if (existing != null) {
                    val failedSummary = existing.copy(
                        status = CortexStepStatus.ERROR,
                        statusSubtitle = failedSendSubtitle(failed.errorMessage),
                        updatedAtEpochMs = maxOf(existing.updatedAtEpochMs, failed.failedAtEpochMs),
                    )
                    conversationSyncStore.upsertSummary(failedSummary)
                    if (!isVerificationMode) {
                        conversationSyncStore.persistSummaryShard(connectionStore.state.value.activeHost, failedSummary)
                    }
                }
            },
        )
        return OutboxReplayResult(
            replayedCount = replayed,
            migratedCascadeIds = migratedCascadeIds.toMap(),
        )
    }

    @Throws(Throwable::class)
    public suspend fun listAutomations(
        includeAllOnlineLocalHosts: Boolean = true,
        targetInstanceUuid: String? = null,
    ): List<AutomationItem>? =
        withContext(workDispatcher) {
            val client = awaitActiveClientIfConnecting() ?: return@withContext null
            client.listAutomations(
                includeAllOnlineLocalHosts = includeAllOnlineLocalHosts,
                targetInstanceUuid = targetInstanceUuid,
            )
        }

    /**
     * Like [listAutomations], but also names the hosts whose automations could not be read.
     *
     * @param isUserWaiting asks also while a host recovers, as the client does
     */
    @Throws(Throwable::class)
    public suspend fun loadAutomations(
        includeAllOnlineLocalHosts: Boolean = true,
        targetInstanceUuid: String? = null,
        isUserWaiting: Boolean = false,
    ): AutomationListResult? =
        withContext(workDispatcher) {
            val client = awaitActiveClientIfConnecting() ?: return@withContext null
            client.loadAutomations(
                includeAllOnlineLocalHosts = includeAllOnlineLocalHosts,
                targetInstanceUuid = targetInstanceUuid,
                isUserWaiting = isUserWaiting,
            )
        }

    @Throws(Throwable::class)
    public suspend fun createAutomationRemote(
        displayName: String,
        prompt: String,
        cronExpression: String,
        projectSlug: String,
        projectId: String? = null,
        allProjects: Boolean = false,
        modelArg: String? = null,
        description: String = "",
        enableImmediately: Boolean = true,
        instanceUuidOverride: String? = null,
    ): AutomationItem? =
        withContext(workDispatcher) {
            val client = awaitActiveClientIfConnecting() ?: return@withContext null
            val readGeneration = workspaceStore.state.value.automationsReadGeneration
            client.createAutomationStructured(
                displayName = displayName,
                prompt = prompt,
                cronExpression = cronExpression,
                projectSlug = projectSlug,
                projectId = projectId,
                allProjects = allProjects,
                modelArg = modelArg,
                description = description,
                enableImmediately = enableImmediately,
                instanceUuidOverride = instanceUuidOverride,
            ).also { created ->
                created.setupIssue?.let { workspaceStore.reportAutomationSetupIssue(it, readGeneration) }
            }
        }

    @Throws(Throwable::class)
    public suspend fun triggerAutomationNowRemote(
        automationId: String,
        instanceUuidOverride: String? = null,
    ): Boolean =
        withContext(workDispatcher) {
            val client = awaitActiveClientIfConnecting() ?: return@withContext false
            client.triggerAutomationNow(
                automationId = automationId,
                instanceUuidOverride = instanceUuidOverride,
            )
            true
        }

    @Throws(Throwable::class)
    public suspend fun fetchSidecarRunRecords(
        sidecarId: String,
        instanceUuidOverride: String? = null,
    ): List<dev.antigravity.shared.model.AutomationRunRecord>? =
        withContext(workDispatcher) {
            val client = awaitActiveClientIfConnecting() ?: return@withContext null
            client.fetchSidecarRunRecords(
                sidecarId = sidecarId,
                instanceUuidOverride = instanceUuidOverride,
            )
        }

    /**
     * Triggers an automation immediately at P0 priority and runs a targeted single-automation
     * fast poll, then refreshes conversation summaries quietly once the new run is recorded.
     */
    @Throws(Throwable::class)
    public suspend fun runAutomationNow(
        automationId: String,
        followUpPollDelaysMs: List<Long> = WorkspaceAndAutomationStore.DEFAULT_RUN_NOW_POLL_DELAYS_MS,
        originInstanceUuid: String? = null,
    ) {
        notifyUserTaskDispatched()
        val rpc = if (isVerificationMode) null else connectionStore.activeClient()
        workspaceStore.runAutomationNow(
            client = rpc,
            automationId = automationId,
            followUpPollDelaysMs = followUpPollDelaysMs,
            originInstanceUuid = originInstanceUuid,
            onRunDetected = {
                try {
                    refreshWorkspacesAndSummaries(skipRelayListRefresh = true)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    // Best-effort background summary refresh after automation run starts
                }
            },
        )
    }

    @Throws(Throwable::class)
    public suspend fun retryAutomationRun(
        automationId: String,
        runId: String,
        followUpPollDelaysMs: List<Long> = WorkspaceAndAutomationStore.DEFAULT_RUN_NOW_POLL_DELAYS_MS,
        originInstanceUuid: String? = null,
    ) {
        notifyUserTaskDispatched()
        val rpc = if (isVerificationMode) null else connectionStore.activeClient()
        workspaceStore.retryAutomationRun(
            client = rpc,
            automationId = automationId,
            runId = runId,
            followUpPollDelaysMs = followUpPollDelaysMs,
            originInstanceUuid = originInstanceUuid,
            onRunDetected = {
                try {
                    refreshWorkspacesAndSummaries(skipRelayListRefresh = true)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    // Best-effort background summary refresh after automation retry starts
                }
            },
        )
    }

    @Throws(Throwable::class)
    public suspend fun refreshAutomations(
        silent: Boolean = false,
        includeAllOnlineLocalHosts: Boolean? = null,
    ): List<AutomationItem> = readAutomations(silent, includeAllOnlineLocalHosts)

    private suspend fun readAutomations(
        silent: Boolean,
        includeAllOnlineLocalHosts: Boolean? = null,
        onFailureBesideList: (() -> Unit)? = null,
    ): List<AutomationItem> = withContext(workDispatcher) {
        val client = awaitActiveClientIfConnecting()
        val scope = connectionStore.state.value.selectedHostScope
        val effectiveAllHosts = includeAllOnlineLocalHosts
            ?: (scope !is AgentsHostFilterScope.LocalHost)
        val scopedInstanceUuid = if (!effectiveAllHosts && scope is AgentsHostFilterScope.LocalHost) {
            scope.id.trim().takeIf { it.isNotEmpty() && it != "unpaired" && it != "auto" }
        } else {
            null
        }
        workspaceStore.readAutomations(
            client = client,
            silent = silent,
            includeAllOnlineLocalHosts = effectiveAllHosts,
            targetInstanceUuid = scopedInstanceUuid,
            onFailureBesideList = onFailureBesideList,
        )
    }

    private val namedAutomations = NamedAutomationsReader(
        known = { workspaceStore.state.value.automations },
        readAtMs = { workspaceStore.automationsReadAtMs(it) },
        ask = { readAutomationsOf(it, isUserWaiting = false) },
        lookedAt = workspaceStore.repliesLookedAt,
    )

    /**
     * The computer whose automations the replies of a conversation speak of: the one the conversation runs on, the active
     * one when it doesn't say. Null while none is known.
     */
    public fun automationsComputerOf(
        cascadeId: String,
        summary: CascadeSummary? = routingSummary(cascadeId),
    ): String? = if (isSummaryCloudRuntime(cascadeId, summary)) {
        DirectOnePlatformCodec.CLOUD_TRIGGER_ORIGIN_UUID
    } else {
        summary?.originInstanceUuid?.trim()?.ifEmpty { null } ?: connectionStore.state.value.activeHost?.instanceId
    }

    /**
     * For a conversation whose turn has ended, or whose computer is back: asks that computer for its automations when a
     * reply names one that isn't known here ([NamedAutomationsReader]).
     */
    @Throws(CancellationException::class)
    public suspend fun readAutomationsNamedInReplies(cascadeId: String) {
        val connection = connectionStore.state.value
        val summary = routingSummary(cascadeId)
        val isReachable = connection.hasPairedBackend && !isVerificationMode && !connection.isNetworkingSuspended &&
            isHostOnlineForSummary(summary)
        if (!isReachable || isCascadeActivelyStreaming(cascadeId)) return
        val computer = automationsComputerOf(cascadeId, summary) ?: return
        val steps = chatStore.state.value.stepsByCascadeId[cascadeId].orEmpty()
        // A question to the user is in the middle of a turn, not at its end.
        if (steps.any { it.isWaitingForUser }) return
        val generation = connectionStore.heartbeatArbiter.currentGeneration
        val selection = chatOpenTimeline.currentOpenContext(cascadeId)?.selectionGeneration
        val originalChat = chatStore.state.value.activeCascadeId
        val stillViewing = {
            connectionStore.heartbeatArbiter.currentGeneration == generation &&
                chatStore.state.value.activeCascadeId == originalChat &&
                (originalChat.isBlank() || originalChat == cascadeId) &&
                chatOpenTimeline.currentOpenContext(cascadeId)?.selectionGeneration == selection &&
                automationsComputerOf(cascadeId) == computer
        }
        if (!stillViewing()) return
        try {
            withContext(workDispatcher) { namedAutomations.look(steps, computer) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            postFailedAutomations(computer, stillViewing)
        }
    }

    /** Said once. Only who taps Retry asks again. */
    private fun postFailedAutomations(computer: String, stillViewing: () -> Boolean, isAgain: Boolean = false) {
        if (!stillViewing()) return
        postActionFeedback(ActionFeedback.failedAutomations(id = nextActionFeedbackId("automations")).copy(isAgain = isAgain)) {
            scope.launch {
                try {
                    if (stillViewing() && !readAutomationsOf(computer, isUserWaiting = true)) {
                        postFailedAutomations(computer, stillViewing, isAgain = true)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    postFailedAutomations(computer, stillViewing, isAgain = true)
                }
            }
        }
    }

    private suspend fun readAutomationsOf(computer: String, isUserWaiting: Boolean): Boolean = withContext(workDispatcher) {
        val connection = connectionStore.state.value
        if (connection.isNetworkingSuspended || !connection.isDeviceNetworkReachable) return@withContext false
        val client = awaitActiveClientIfConnecting() ?: return@withContext false
        workspaceStore.readAutomationsOf(
            client = client,
            computer = computer,
            isActiveComputer = computer == connection.activeHost?.instanceId,
            isUserWaiting = isUserWaiting,
        )
    }

    @Throws(Throwable::class)
    public suspend fun listCloudTriggerOptions(): CloudTriggerAuthState? = withContext(workDispatcher) {
        val client = awaitActiveClientIfConnecting() ?: return@withContext null
        client.listCloudTriggerOptions()
    }

    @Throws(Throwable::class)
    public suspend fun renewCloudTriggerCredentials(
        triggerIds: List<String> = emptyList(),
    ): CloudTriggerRenewCredentialsResult? = withContext(workDispatcher) {
        val client = awaitActiveClientIfConnecting() ?: return@withContext null
        client.renewCloudTriggerCredentials(triggerIds = triggerIds)
    }

    @Throws(Throwable::class)
    public suspend fun beginCloudTriggerOAuthAuthorization(optionId: String? = null): String? {
        cloudTriggerOAuthPollJob?.cancel()
        cloudTriggerOAuthPollJob = null
        val client = awaitActiveClientIfConnecting()
        return workspaceStore.beginCloudTriggerOAuthAuthorization(
            client = client,
            optionId = optionId,
        )
    }

    public fun resumeCloudTriggerOAuthPollingIfAwaiting() {
        if (!workspaceStore.state.value.isAwaitingCloudTriggerOAuthReturn) return
        if (cloudTriggerOAuthPollJob?.isActive == true) return
        cloudTriggerOAuthPollJob = scope.launch {
            try {
                val client = awaitActiveClientIfConnecting() ?: return@launch
                val effectiveAllHosts = connectionStore.state.value.selectedHostScope !is AgentsHostFilterScope.LocalHost
                workspaceStore.pollCloudTriggerOAuthCompletion(
                    client = client,
                    includeAllOnlineLocalHosts = effectiveAllHosts,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // OAuth polling errors are surfaced via workspaceStore state.
            }
        }
    }

    public fun cancelCloudTriggerOAuthPolling() {
        cloudTriggerOAuthPollJob?.cancel()
        cloudTriggerOAuthPollJob = null
    }

    @Throws(Throwable::class)
    public suspend fun renewAllCloudTriggerCredentials(): CloudTriggerRenewCredentialsResult? {
        val client = awaitActiveClientIfConnecting() ?: return null
        val effectiveAllHosts = connectionStore.state.value.selectedHostScope !is AgentsHostFilterScope.LocalHost
        return workspaceStore.renewCloudTriggerCredentials(
            client = client,
            triggerIds = emptyList(),
            includeAllOnlineLocalHosts = effectiveAllHosts,
        )
    }

    public fun clearCloudTriggerAuthNotice() {
        workspaceStore.clearCloudTriggerAuthNotice()
    }

    /**
     * Verifies that a remote mutating action targeting [expectedInstanceUuid] (or Cloud when [isCloud])
     * has an unambiguous, non-conflicting target binding and will never cross-fire onto a different host.
     */
    public fun verifyMutationTargetBinding(
        expectedInstanceUuid: String? = null,
        isCloud: Boolean = false,
    ): Boolean {
        if (isVerificationMode) return true
        val conn = connectionStore.state.value
        if (!conn.hasPairedBackend) return true
        if (!conn.isDeviceNetworkReachable) return false
        if (isCloud) {
            return conn.isCloudOnline && !conn.requiresCloudSignIn
        }
        val resolvedTarget = expectedInstanceUuid?.takeIf { it.isNotBlank() }
            ?: (conn.selectedHostScope as? AgentsHostFilterScope.LocalHost)?.id?.takeIf { it.isNotBlank() }
            ?: conn.activeHost?.instanceId?.takeIf { it.isNotBlank() && it != "unpaired" }
            ?: run {
                deviceSwitchTelemetry.latestRecord()?.let {
                    deviceSwitchTelemetry.incrementCounters(it.switchId, wrongTargetBlocked = 1)
                }
                return false
            }
        if (conn.selectedHostScope is AgentsHostFilterScope.LocalHost &&
            conn.selectedHostScope.id != resolvedTarget &&
            expectedInstanceUuid.isNullOrBlank()
        ) {
            deviceSwitchTelemetry.latestRecord()?.let {
                deviceSwitchTelemetry.incrementCounters(it.switchId, wrongTargetBlocked = 1)
            }
            return false
        }
        return conn.isLocalHostOnline(resolvedTarget, null)
    }

    @Throws(Throwable::class)
    public suspend fun switchToRelayInstance(instance: RelayInstanceInfo) {
        val generation = ++hostSwitchGeneration
        postConnectSyncJob?.cancel()
        postConnectSyncJob = null
        hostSwitchJob?.cancel()
        hostSwitchJob = null
        streamErrorProbeJob?.cancel()
        streamErrorProbeJob = null
        connectionStore.switchToRelayInstance(instance)
        val localScope = AgentsHostFilterScope.LocalHost(instance.uuid, instance.name)
        restoreOrIsolatePerHostMetadata(localScope)
        reconcileSelectedProjectForScope(localScope, isHostScopeSwitch = true)
        val client = connectionStore.activeClient()
        val host = connectionStore.state.value.activeHost
        val selectionGen = connectionStore.currentSelectionGeneration()
        val hostKey = "host:${instance.uuid}"
        val freshEvidenceAge = connectionStore.freshTargetEvidenceAgeMs(instance.uuid)
        if (freshEvidenceAge != null) {
            connectionStore.updateTargetSwitchStatus(
                isSwitchingHost = false,
                clearVerifying = true,
                targetVerificationState = HostTargetVerificationState.VerifiedReused(
                    hostKey = hostKey,
                    evidenceAgeMs = freshEvidenceAge,
                    selectionGeneration = selectionGen,
                ),
                expectedSelectionGeneration = selectionGen,
            )
        } else if (host != null && !host.isOnline) {
            connectionStore.updateTargetSwitchStatus(
                isSwitchingHost = false,
                clearVerifying = true,
                targetVerificationState = HostTargetVerificationState.UnverifiedOffline(
                    hostKey = hostKey,
                    lastConfirmedOnlineAtEpochMs = connectionStore.lastConfirmedOnlineAtEpochMs(instance.uuid),
                    reason = "${instance.name} is offline",
                    selectionGeneration = selectionGen,
                ),
                expectedSelectionGeneration = selectionGen,
            )
        }
        if (summaryStreamEnabled && client != null && host != null && host.isOnline) {
            startManagedSummaryStream(client, host)
            launchGuardedAuxiliaryMetadataTasks(
                targetScope = localScope,
                targetInstanceUuid = instance.uuid,
                expectedSwitchGeneration = generation,
                switchId = null,
            )
        } else {
            settingsStore.markPermissionsHostDisconnected()
            conversationSyncStore.stopSummarySubscriptionStream()
        }
        if (summaryStreamEnabled) {
            startForegroundConnectivityLoopIfNeeded()
        }
    }

    /**
     * Synchronizes host filter scope selection from a platform shell (e.g. iOS `AntigravitySessionStore`)
     * without launching a duplicate KMP refresh, reconciling the managed summary stream diff when the
     * effective Cloud Relay stream target set changed.
     */
    public fun syncSelectedHostScope(targetScope: AgentsHostFilterScope) {
        val previousScope = connectionStore.state.value.selectedHostScope
        if (previousScope == targetScope) return
        val selectionGen = connectionStore.selectHostScope(targetScope, persistSynchronously = false)
        restoreOrIsolatePerHostMetadata(targetScope)
        scope.launch {
            try {
                connectionStore.persistSelectedHostScopePreference(targetScope, expectedSelectionGeneration = selectionGen)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Best-effort host scope preference persistence.
            }
        }
        if (!summaryStreamEnabled) return
        scope.launch {
            try {
                val conn = connectionStore.state.value
                val client = connectionStore.activeClient() ?: return@launch
                val host = conn.activeHost ?: return@launch
                if (conn.selectionGeneration == selectionGen && conn.selectedHostScope == targetScope &&
                    !conn.isNetworkingSuspended && conn.isDeviceNetworkReachable &&
                    host.channel == RemoteConnectionChannel.CLOUD_RELAY
                ) {
                    if (targetScope is AgentsHostFilterScope.AntigravityCloud) {
                        conversationSyncStore.stopSummarySubscriptionStream()
                    } else if (conn.isConnected && host.isOnline) {
                        startManagedSummaryStream(client, host)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Best-effort summary stream target reconciliation after scope sync.
            }
        }
    }

    public fun selectHostScope(targetScope: AgentsHostFilterScope) {
        selectHostScope(
            targetScope = targetScope,
            entryPoint = DeviceSwitchEntryPoint.PROGRAMMATIC,
            clickedAtMonotonicMs = deviceSwitchTelemetry.nowMs(),
            forceRefresh = false,
        )
    }

    public fun selectHostScope(
        targetScope: AgentsHostFilterScope,
        entryPoint: DeviceSwitchEntryPoint,
        clickedAtMonotonicMs: Long = deviceSwitchTelemetry.nowMs(),
        forceRefresh: Boolean = false,
    ) {
        val connBefore = connectionStore.state.value
        val previousScope = connBefore.selectedHostScope
        val sameTargetAlreadyBound = previousScope == targetScope && (
            targetScope !is AgentsHostFilterScope.LocalHost ||
                connBefore.activeHost?.instanceId == targetScope.id
            )
        if (sameTargetAlreadyBound && !forceRefresh && !isVerificationMode) {
            reconcileSelectedProjectForScope(targetScope, isHostScopeSwitch = false)
            return
        }

        val (cacheLayer, cacheAgeMs) = conversationSyncStore.cacheStateForScope(targetScope)
        val selectionGen = connectionStore.selectHostScope(targetScope, persistSynchronously = false)
        val hostKey = DeviceSwitchTelemetryRecorder.scopeHostKey(targetScope)
        if (previousScope != targetScope) workspaceStore.resetAutomationReadStatus()

        // Immediately isolate/restore per-host metadata so Host A's permissions or slash commands never flash on Host B.
        restoreOrIsolatePerHostMetadata(targetScope)

        // Synchronously align local activeHost for LocalHost switches to eliminate the split-state window
        // where `selectedHostScope == B` while `activeHost == A`, and advance arbiter generation for A->B->A safety.
        val resolvedImmediateTargetInstance: RelayInstanceInfo? = if (
            targetScope is AgentsHostFilterScope.LocalHost &&
            connBefore.activeHost?.channel == RemoteConnectionChannel.CLOUD_RELAY
        ) {
            resolveRelayTargetInstance(connBefore, targetScope).also { targetInst ->
                connectionStore.bindLocalActiveHostImmediately(targetInst, expectedSelectionGeneration = selectionGen)
            }
        } else {
            null
        }

        val switchId = deviceSwitchTelemetry.startSwitch(
            selectionGeneration = selectionGen,
            connectionGeneration = connectionStore.currentArbiterGeneration(),
            cacheVersion = conversationSyncStore.state.value.summaryRevisionByHostKey[hostKey] ?: 0L,
            entryPoint = entryPoint,
            accountKey = connBefore.activeAuthUser,
            fromScope = previousScope,
            toScope = targetScope,
            cacheLayer = cacheLayer,
            cacheAgeMs = cacheAgeMs,
            clickedAtMonotonicMs = clickedAtMonotonicMs,
        )

        reconcileSelectedProjectForScope(targetScope, isHostScopeSwitch = (previousScope != targetScope))

        // Local context handover is already complete: publish non-blocking interactive readiness on frame 0.
        deviceSwitchTelemetry.recordSelectionVisible(switchId)
        if (cacheLayer != DeviceSwitchCacheLayer.NONE) {
            deviceSwitchTelemetry.recordFirstContent(switchId)
        }
        deviceSwitchTelemetry.recordInteractiveReady(switchId)

        // Serialize scope preference persistence off the click path with generation guard so late A writes never overwrite B.
        scope.launch {
            try {
                val persistStart = deviceSwitchTelemetry.nowMs()
                val committed = connectionStore.persistSelectedHostScopePreference(
                    scope = targetScope,
                    expectedSelectionGeneration = selectionGen,
                )
                deviceSwitchTelemetry.recordSpan(
                    switchId = switchId,
                    name = "persist_selected_host_scope",
                    startedAtMonotonicMs = persistStart,
                    parallelGroup = "local_persistence",
                    reuseMode = DeviceSwitchReuseMode.NEW,
                    blocking = false,
                    outcome = if (committed) "ok" else "stale_dropped",
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Best-effort host scope preference persistence.
            }
        }

        if (isVerificationMode) {
            connectionStore.updateTargetSwitchStatus(
                isSwitchingHost = false,
                clearVerifying = true,
                targetVerificationState = HostTargetVerificationState.VerifiedFresh(
                    hostKey = hostKey,
                    verifiedAtMonotonicMs = deviceSwitchTelemetry.nowMs(),
                    selectionGeneration = selectionGen,
                ),
                expectedSelectionGeneration = selectionGen,
            )
            deviceSwitchTelemetry.recordRemoteReady(switchId)
            deviceSwitchTelemetry.recordLatestReady(switchId)
            return
        }

        val connState = connectionStore.state.value
        if (!connState.hasPairedBackend && !connState.isConnected) return

        // Evaluate immediate fresh end-to-end evidence (strictly separate from weak relay ListInstances).
        val immediateVerificationState: HostTargetVerificationState = when (targetScope) {
            is AgentsHostFilterScope.LocalHost -> {
                val freshAge = connectionStore.freshTargetEvidenceAgeMs(targetScope.id)
                when {
                    connState.requiresCloudSignIn && connState.activeHost?.channel == RemoteConnectionChannel.CLOUD_RELAY ->
                        HostTargetVerificationState.AuthRequired(hostKey, selectionGen)
                    freshAge != null -> {
                        deviceSwitchTelemetry.recordRemoteReady(switchId, reusedEvidenceAgeMs = freshAge)
                        HostTargetVerificationState.VerifiedReused(hostKey, freshAge, selectionGen)
                    }
                    resolvedImmediateTargetInstance != null && !resolvedImmediateTargetInstance.status.isReachable ->
                        HostTargetVerificationState.UnverifiedOffline(
                            hostKey = hostKey,
                            lastConfirmedOnlineAtEpochMs = connectionStore.lastConfirmedOnlineAtEpochMs(targetScope.id),
                            reason = "${targetScope.name} is currently offline",
                            selectionGeneration = selectionGen,
                        )
                    else -> HostTargetVerificationState.Verifying(hostKey, selectionGen)
                }
            }
            AgentsHostFilterScope.AntigravityCloud -> when {
                connState.requiresCloudSignIn -> HostTargetVerificationState.AuthRequired(hostKey, selectionGen)
                connState.isCloudOnline -> {
                    deviceSwitchTelemetry.recordRemoteReady(switchId, reusedEvidenceAgeMs = 0L)
                    HostTargetVerificationState.VerifiedReused(hostKey, 0L, selectionGen)
                }
                else -> HostTargetVerificationState.Verifying(hostKey, selectionGen)
            }
            AgentsHostFilterScope.AllHosts -> {
                if (connState.requiresCloudSignIn && connState.activeHost?.channel == RemoteConnectionChannel.CLOUD_RELAY) {
                    HostTargetVerificationState.AuthRequired(hostKey, selectionGen)
                } else {
                    HostTargetVerificationState.Verifying(hostKey, selectionGen)
                }
            }
        }
        val verifyingId = if (immediateVerificationState is HostTargetVerificationState.Verifying) {
            (targetScope as? AgentsHostFilterScope.LocalHost)?.id ?: hostKey
        } else {
            null
        }
        connectionStore.updateTargetSwitchStatus(
            isSwitchingHost = false,
            verifyingTargetHostId = verifyingId,
            clearVerifying = verifyingId == null,
            targetVerificationState = immediateVerificationState,
            expectedSelectionGeneration = selectionGen,
        )

        val generation = ++hostSwitchGeneration
        val stalePostConnect = postConnectSyncJob
        postConnectSyncJob = null
        stalePostConnect?.cancel()
        val staleHostSwitch = hostSwitchJob
        staleHostSwitch?.cancel()
        streamErrorProbeJob?.cancel()
        streamErrorProbeJob = null

        // Launch decoupled background verification & incremental sync WITHOUT joining stale jobs!
        // Generation checks ensure late/cancelled old jobs can never commit UI state or clear newer state.
        hostSwitchJob = scope.launch {
            try {
                if (!isActive || hostSwitchGeneration != generation || !connectionStore.state.value.hasPairedBackend) {
                    deviceSwitchTelemetry.markCancelled(switchId, "superseded_before_start")
                    return@launch
                }
                val client = connectionStore.activeClient() ?: return@launch
                val liveConn = connectionStore.state.value

                if (targetScope is AgentsHostFilterScope.AntigravityCloud &&
                    liveConn.activeHost?.channel == RemoteConnectionChannel.CLOUD_RELAY
                ) {
                    connectionStore.clearDirectCloudNegativeCacheAndResetClient()
                    conversationSyncStore.stopSummarySubscriptionStream()
                } else if (targetScope is AgentsHostFilterScope.LocalHost &&
                    liveConn.activeHost?.channel == RemoteConnectionChannel.CLOUD_RELAY
                ) {
                    val targetInstance = resolveRelayTargetInstance(liveConn, targetScope)
                    val bindStart = deviceSwitchTelemetry.nowMs()
                    val bound = client.setTargetRelayInstance(targetInstance.uuid, targetInstance.name) {
                        hostSwitchGeneration == generation
                    }
                    if (!bound) {
                        deviceSwitchTelemetry.markCancelled(switchId, "superseded_before_bind")
                        return@launch
                    }
                    deviceSwitchTelemetry.recordSpan(
                        switchId = switchId,
                        name = "bind_relay_target",
                        startedAtMonotonicMs = bindStart,
                        parallelGroup = "target_bind",
                        reuseMode = DeviceSwitchReuseMode.REUSED,
                        blocking = false,
                    )
                    hostSyncHealthTracker.advanceGeneration(targetInstance.uuid, markSyncing = true)
                    approvalSyncCoordinator.markHostCatchUpDebt(targetInstance.uuid, reason = "host-switched")
                    if (!isActive || hostSwitchGeneration != generation || !connectionStore.state.value.hasPairedBackend) {
                        deviceSwitchTelemetry.markCancelled(switchId, "superseded_after_bind")
                        return@launch
                    }
                    val nextHost = connectionStore.state.value.activeHost
                    if (summaryStreamEnabled && nextHost != null && nextHost.isOnline) {
                        val subStart = deviceSwitchTelemetry.nowMs()
                        val reusedStream = startManagedSummaryStream(client, nextHost)
                        deviceSwitchTelemetry.incrementCounters(
                            switchId,
                            subscriptionReused = if (reusedStream) 1 else 0,
                            subscriptionCreated = if (reusedStream) 0 else 1,
                        )
                        deviceSwitchTelemetry.recordSpan(
                            switchId = switchId,
                            name = "summary_stream_reconcile",
                            startedAtMonotonicMs = subStart,
                            parallelGroup = "stream_sub",
                            reuseMode = if (reusedStream) DeviceSwitchReuseMode.REUSED else DeviceSwitchReuseMode.NEW,
                            blocking = false,
                        )
                    } else {
                        conversationSyncStore.stopSummarySubscriptionStream()
                    }
                } else if (targetScope is AgentsHostFilterScope.AllHosts &&
                    liveConn.activeHost?.channel == RemoteConnectionChannel.CLOUD_RELAY
                ) {
                    val nextHost = liveConn.activeHost
                    if (summaryStreamEnabled && nextHost != null && (nextHost.isOnline || liveConn.hasAnyOnlineLocalHost)) {
                        val subStart = deviceSwitchTelemetry.nowMs()
                        val reusedStream = startManagedSummaryStream(client, nextHost)
                        deviceSwitchTelemetry.incrementCounters(
                            switchId,
                            subscriptionReused = if (reusedStream) 1 else 0,
                            subscriptionCreated = if (reusedStream) 0 else 1,
                        )
                        deviceSwitchTelemetry.recordSpan(
                            switchId = switchId,
                            name = "summary_stream_reconcile",
                            startedAtMonotonicMs = subStart,
                            parallelGroup = "stream_sub",
                            reuseMode = if (reusedStream) DeviceSwitchReuseMode.REUSED else DeviceSwitchReuseMode.NEW,
                            blocking = false,
                        )
                    }
                }

                if (!isActive || hostSwitchGeneration != generation || !connectionStore.state.value.hasPairedBackend) {
                    deviceSwitchTelemetry.markCancelled(switchId, "superseded_before_sync")
                    return@launch
                }

                val targetUuid = (targetScope as? AgentsHostFilterScope.LocalHost)?.id
                val targetAlreadyKnown = targetUuid != null && client.hasKnownRelayInstance(targetUuid)
                val targetCurrentlyOnline = targetUuid != null && connectionStore.state.value.isLocalHostOnline(targetUuid, null)
                val shouldSkipRelayList = !forceRefresh && targetAlreadyKnown && targetCurrentlyOnline
                val hasHealthyStream = targetUuid != null && conversationSyncStore.hasHealthySummaryStreamForTarget(targetUuid)

                val syncResult = refreshWorkspacesAndSummariesInternal(
                    hostScope = targetScope,
                    skipRelayListRefresh = shouldSkipRelayList,
                    forceInvalidateTargetCache = forceRefresh,
                    awaitLocalProjectIndex = false,
                    includeJetboxSnapshot = !hasHealthyStream,
                    persistShardsAsync = true,
                    activeSwitchId = switchId,
                    expectedSwitchGeneration = generation,
                )

                if (!isActive || hostSwitchGeneration != generation) {
                    deviceSwitchTelemetry.markCancelled(switchId, "superseded_after_sync")
                    return@launch
                }

                val remoteVerified = when (targetScope) {
                    is AgentsHostFilterScope.LocalHost -> {
                        val activeNow = connectionStore.state.value.activeHost
                        (activeNow?.channel != RemoteConnectionChannel.CLOUD_RELAY && syncResult.succeededInstanceUuids.isNotEmpty()) ||
                            targetScope.id in syncResult.succeededInstanceUuids ||
                            (activeNow != null && activeNow.instanceId in syncResult.succeededInstanceUuids)
                    }
                    AgentsHostFilterScope.AntigravityCloud -> syncResult.cloudSucceeded || syncResult.cloudProjects.isNotEmpty()
                    AgentsHostFilterScope.AllHosts -> syncResult.succeededInstanceUuids.isNotEmpty() || syncResult.cloudSucceeded
                }
                if (remoteVerified) {
                    val nowMono = deviceSwitchTelemetry.nowMs()
                    connectionStore.updateTargetSwitchStatus(
                        isSwitchingHost = false,
                        clearVerifying = true,
                        targetVerificationState = HostTargetVerificationState.VerifiedFresh(
                            hostKey = hostKey,
                            verifiedAtMonotonicMs = nowMono,
                            selectionGeneration = selectionGen,
                        ),
                        expectedSelectionGeneration = selectionGen,
                    )
                    deviceSwitchTelemetry.recordFirstContent(switchId, nowMono)
                    deviceSwitchTelemetry.recordRemoteReady(switchId, atMonotonicMs = nowMono)
                    deviceSwitchTelemetry.recordLatestReady(switchId, nowMono)
                } else {
                    val latestConn = connectionStore.state.value
                    val nextVerState = if (latestConn.requiresCloudSignIn) {
                        HostTargetVerificationState.AuthRequired(hostKey, selectionGen)
                    } else {
                        HostTargetVerificationState.UnverifiedOffline(
                            hostKey = hostKey,
                            lastConfirmedOnlineAtEpochMs = targetUuid?.let { connectionStore.lastConfirmedOnlineAtEpochMs(it) },
                            reason = latestConn.errorText ?: "${(targetScope as? AgentsHostFilterScope.LocalHost)?.name ?: "Host"} unavailable",
                            selectionGeneration = selectionGen,
                        )
                    }
                    connectionStore.updateTargetSwitchStatus(
                        isSwitchingHost = false,
                        clearVerifying = true,
                        targetVerificationState = nextVerState,
                        expectedSelectionGeneration = selectionGen,
                    )
                }

                if (isActive && hostSwitchGeneration == generation) {
                    launchGuardedAuxiliaryMetadataTasks(
                        targetScope = targetScope,
                        targetInstanceUuid = targetUuid,
                        expectedSwitchGeneration = generation,
                        switchId = switchId,
                    )
                }
                if (summaryStreamEnabled) {
                    startForegroundConnectivityLoopIfNeeded()
                }
            } catch (e: CancellationException) {
                deviceSwitchTelemetry.markCancelled(switchId, "cancelled")
                throw e
            } catch (e: AntigravityRpcError.Unauthorized) {
                if (hostSwitchGeneration == generation) {
                    connectionStore.updateTargetSwitchStatus(
                        isSwitchingHost = false,
                        clearVerifying = true,
                        targetVerificationState = HostTargetVerificationState.AuthRequired(hostKey, selectionGen),
                        expectedSelectionGeneration = selectionGen,
                    )
                }
            } catch (e: Throwable) {
                if (hostSwitchGeneration == generation) {
                    val targetUuid = (targetScope as? AgentsHostFilterScope.LocalHost)?.id
                    connectionStore.updateTargetSwitchStatus(
                        isSwitchingHost = false,
                        clearVerifying = true,
                        targetVerificationState = HostTargetVerificationState.UnverifiedOffline(
                            hostKey = hostKey,
                            lastConfirmedOnlineAtEpochMs = targetUuid?.let { connectionStore.lastConfirmedOnlineAtEpochMs(it) },
                            reason = ProtocolCompatibilityEngine.formatUserFacingRpcError(e),
                            selectionGeneration = selectionGen,
                        ),
                        expectedSelectionGeneration = selectionGen,
                    )
                }
            }
        }
    }

    private fun resolveRelayTargetInstance(
        connState: ConnectionState,
        targetScope: AgentsHostFilterScope.LocalHost,
    ): RelayInstanceInfo {
        val matchedRelay = connState.availableRelayInstances.firstOrNull {
            it.uuid == targetScope.id || it.name == targetScope.name
        }
        val matchedHost = connState.knownHosts.firstOrNull {
            it.instanceId == targetScope.id || it.hostname == targetScope.name
        }
        val initiallyOnline = connState.availableRelayInstances.isEmpty() && (matchedHost?.isOnline == true)
        return matchedRelay ?: RelayInstanceInfo(
            uuid = matchedHost?.instanceId ?: targetScope.id,
            name = matchedHost?.hostname ?: targetScope.name,
            version = matchedHost?.version.orEmpty(),
            status = if (initiallyOnline) {
                RelayInstanceStatus.CONNECTED
            } else {
                RelayInstanceStatus.DISCONNECTED
            },
        )
    }

    private fun restoreOrIsolatePerHostMetadata(targetScope: AgentsHostFilterScope) {
        val targetHostId = when (targetScope) {
            is AgentsHostFilterScope.LocalHost -> targetScope.id
            AgentsHostFilterScope.AntigravityCloud -> "cloud"
            AgentsHostFilterScope.AllHosts -> connectionStore.state.value.activeHost?.instanceId.orEmpty()
        }
        settingsStore.setLiveSlashCommands(cachedSlashCommandsByHostId.value[targetHostId])
        resetSlashMenuState()
        if (targetScope is AgentsHostFilterScope.LocalHost) {
            val cachedPerms = cachedPermissionsByHostId.value[targetHostId]
            if (cachedPerms != null) {
                settingsStore.applySyncedPermissionSnapshot(cachedPerms)
            } else {
                settingsStore.markPermissionsHostDisconnected()
            }
        }
    }

    private fun launchGuardedAuxiliaryMetadataTasks(
        targetScope: AgentsHostFilterScope,
        targetInstanceUuid: String?,
        expectedSwitchGeneration: Long,
        switchId: String?,
    ) {
        val hostKey = DeviceSwitchTelemetryRecorder.scopeHostKey(targetScope)
        auxiliaryMetadataJobByHostKey.value[hostKey]?.cancel()
        val job = scope.launch {
            val auxStart = deviceSwitchTelemetry.nowMs()
            try {
                if (!isActive || hostSwitchGeneration != expectedSwitchGeneration) return@launch
                val latestConn = connectionStore.state.value
                val shouldRefreshModels = (targetScope is AgentsHostFilterScope.AntigravityCloud &&
                    latestConn.isCloudOnline && !latestConn.requiresCloudSignIn) ||
                    (targetScope !is AgentsHostFilterScope.AntigravityCloud &&
                        (latestConn.isConnected || latestConn.hasAnyOnlineLocalHost || latestConn.isCloudOnlyOnline))
                val accountKey = latestConn.activeAuthUser.ifBlank { "default" }
                if (shouldRefreshModels) {
                    try {
                        taskScheduler.execute(
                            ScheduledTaskDescriptor(
                                intent = SchedulerTaskIntent.LIST_OR_PROJECT_METADATA,
                                rpcMethod = "RefreshModelCatalog",
                                accountKey = accountKey,
                                hostKey = hostKey,
                                consumer = "host-switch-aux",
                            ),
                        ) {
                            if (hostSwitchGeneration == expectedSwitchGeneration) {
                                refreshModelCatalog(forceRefresh = false)
                            }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Throwable) {
                        // Best-effort model catalog alignment on host scope switch.
                    }
                }
                if (targetScope is AgentsHostFilterScope.LocalHost &&
                    targetInstanceUuid != null &&
                    hostSwitchGeneration == expectedSwitchGeneration &&
                    connectionStore.state.value.isLocalHostOnline(targetInstanceUuid, targetScope.name)
                ) {
                    val hasCachedPerms = cachedPermissionsByHostId.value[targetInstanceUuid] != null
                    if (!hasCachedPerms) {
                        try {
                            taskScheduler.execute(
                                ScheduledTaskDescriptor(
                                    intent = SchedulerTaskIntent.LIST_OR_PROJECT_METADATA,
                                    rpcMethod = "RefreshPermissionSettings",
                                    accountKey = accountKey,
                                    hostKey = hostKey,
                                    consumer = "host-switch-aux",
                                ),
                            ) {
                                if (hostSwitchGeneration == expectedSwitchGeneration) {
                                    refreshPermissionSettings(instanceUuidOverride = targetInstanceUuid)
                                }
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Throwable) {
                            // Best-effort permission settings sync on host switch.
                        }
                    }
                }
                if (switchId != null && hostSwitchGeneration == expectedSwitchGeneration) {
                    deviceSwitchTelemetry.recordAuxiliaryCompleted(switchId)
                    deviceSwitchTelemetry.recordSpan(
                        switchId = switchId,
                        name = "auxiliary_metadata_tasks",
                        startedAtMonotonicMs = auxStart,
                        parallelGroup = "background_metadata",
                        reuseMode = DeviceSwitchReuseMode.NEW,
                        blocking = false,
                    )
                }
            } finally {
                auxiliaryMetadataJobByHostKey.update { map ->
                    if (map[hostKey] === coroutineContext[Job]) map - hostKey else map
                }
            }
        }
        auxiliaryMetadataJobByHostKey.update { it + (hostKey to job) }
    }

    internal suspend fun awaitPendingHostScopeJobs() {
        awaitBackgroundSyncJobsForTesting()
    }

    /**
     * Records an explicit user project selection for the active host scope and persists it across
     * cold launches, offline restores, and Cloud Relay reconnects.
     */
    public fun selectProjectForCurrentScope(projectId: String) {
        val trimmed = projectId.trim()
        val normalized = if (AntigravityCloudDetector.isExplicitNoProjectSelection(trimmed)) {
            AntigravityCloudDetector.NO_PROJECT_DISPLAY_NAME
        } else {
            trimmed
        }
        workspaceStore.selectProject(
            projectId = normalized,
            hostScope = connectionStore.state.value.selectedHostScope,
            persist = true,
            isFallback = false,
        )
    }

    public fun setHomeBranchSelection(
        projectId: String,
        branchName: String,
        createNewWorktree: Boolean,
    ) {
        workspaceStore.setHomeBranchSelection(
            projectId = projectId,
            branchName = branchName,
            createNewWorktree = createNewWorktree,
        )
    }

    public fun clearHomeBranchSelection(projectId: String) {
        workspaceStore.clearHomeBranchSelection(projectId)
    }

    /**
     * Fetches Git branches for a single local repository on demand (`GetRepoInfos`) with TTL caching
     * and in-flight deduplication. Cloud workspaces are skipped because Direct Cloud has no branch-list RPC.
     */
    @Throws(Throwable::class)
    public suspend fun refreshRepoBranches(
        repoUri: String,
        instanceUuidOverride: String? = null,
        forceRefresh: Boolean = false,
        freshTtlMs: Long = RepoBranchesSnapshot.DEFAULT_CACHE_FRESH_TTL_MS,
    ): RepoBranchesSnapshot? = workspaceStore.fetchRepoBranches(
        client = connectionStore.activeClient(),
        repoUri = repoUri,
        instanceUuidOverride = instanceUuidOverride,
        forceRefresh = forceRefresh,
        freshTtlMs = freshTtlMs,
        isVerificationMode = isVerificationMode,
        failureWithoutClient = connectionStore.state.value.failureWithoutClient,
    )?.also { snapshot ->
        conversationSyncStore.syncProjectBranchMetadataFromSnapshot(
            snapshot = snapshot,
            instanceUuid = instanceUuidOverride,
        )
    }

    /**
     * Starts a periodic background refresh loop for a single selected local repository's branch catalog.
     * Automatically cancels any previous repo's loop when switching projects or sheets.
     */
    public fun startPeriodicRepoBranchRefresh(
        repoUri: String,
        instanceUuidOverride: String? = null,
        intervalMs: Long = RepoBranchesSnapshot.DEFAULT_PERIODIC_REFRESH_INTERVAL_MS,
        immediateIfStale: Boolean = true,
    ) {
        val trimmedUri = repoUri.trim()
        if (isVerificationMode || trimmedUri.isEmpty() || AntigravityCloudDetector.isCloudWorkspaceUri(trimmedUri) || intervalMs <= 0L) {
            stopPeriodicRepoBranchRefresh()
            return
        }
        val key = RepoBranchesSnapshot.cacheKey(trimmedUri, instanceUuidOverride)
        if (activePeriodicBranchRepoKey == key &&
            activePeriodicBranchIntervalMs == intervalMs &&
            repoBranchPeriodicRefreshJob?.isActive == true
        ) {
            return
        }
        stopPeriodicRepoBranchRefresh()
        activePeriodicBranchRepoKey = key
        activePeriodicBranchIntervalMs = intervalMs
        repoBranchPeriodicRefreshJob = scope.launch {
            try {
                if (immediateIfStale &&
                    connectionStore.state.value.isDeviceNetworkReachable &&
                    !connectionStore.state.value.isConnecting &&
                    activeInteractiveRequestCount.value == 0
                ) {
                    val targetOnline = instanceUuidOverride.isNullOrBlank() ||
                        connectionStore.state.value.isLocalHostOnline(instanceId = instanceUuidOverride, hostname = null)
                    if (targetOnline) {
                        refreshRepoBranches(
                            repoUri = trimmedUri,
                            instanceUuidOverride = instanceUuidOverride,
                            forceRefresh = false,
                            freshTtlMs = RepoBranchesSnapshot.DEFAULT_CACHE_FRESH_TTL_MS,
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Errors are captured in workspaceStore.state.repoBranchFailureByKey.
            }
            while (isActive) {
                delay(intervalMs)
                if (!isActive) break
                val conn = connectionStore.state.value
                val activeClient = connectionStore.activeClient()
                if (!isAppInForegroundState.value ||
                    conn.isNetworkingSuspended ||
                    !conn.isDeviceNetworkReachable ||
                    !conn.isConnected ||
                    conn.isConnecting ||
                    activeInteractiveRequestCount.value > 0 ||
                    activeClient == null ||
                    activeClient.isWeakNetworkLink(instanceUuidOverride)
                ) {
                    continue
                }
                if (!instanceUuidOverride.isNullOrBlank() &&
                    !conn.isLocalHostOnline(instanceId = instanceUuidOverride, hostname = null)
                ) {
                    continue
                }
                try {
                    refreshRepoBranches(
                        repoUri = trimmedUri,
                        instanceUuidOverride = instanceUuidOverride,
                        forceRefresh = false,
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    // Preserve cached branches on transient periodic refresh failures.
                }
            }
        }
    }

    public fun stopPeriodicRepoBranchRefresh() {
        repoBranchPeriodicRefreshJob?.cancel()
        repoBranchPeriodicRefreshJob = null
        activePeriodicBranchRepoKey = null
        activePeriodicBranchIntervalMs = 0L
    }

    /**
     * Creates an isolated Git worktree from [baseBranchName] via `LanguageServerService/CreateWorktree`
     * and refreshes the repository branch cache.
     */
    @Throws(Throwable::class)
    public suspend fun createWorktreeForBranch(
        repoUri: String,
        baseBranchName: String,
        repoPath: String? = null,
        worktreeName: String? = null,
        promptText: String? = null,
        instanceUuidOverride: String? = null,
    ): CreateWorktreeResult {
        val client = connectionStore.activeClient()
            ?: throw AntigravityRpcError.HttpError(503, "Host not connected.")
        val result = client.createWorktree(
            repoUri = repoUri,
            baseBranchName = baseBranchName,
            repoPath = repoPath,
            worktreeName = worktreeName,
            promptText = promptText,
            instanceUuidOverride = instanceUuidOverride,
        )
        workspaceStore.invalidateRepoBranches(repoUri, instanceUuidOverride)
        return result
    }

    private fun resolveActiveBranchForWorkspace(
        workspaceUri: String,
        instanceUuidOverride: String?,
    ): String? {
        val target = AntigravityCloudDetector.normalizeWorkspaceUri(workspaceUri, isCloud = false).lowercase()
        val combined = workspaceStore.state.value.projects + conversationSyncStore.state.value.projects
        return combined.firstOrNull { project ->
            project.runtime != ProjectRuntimeTarget.CLOUD &&
                !project.isNoProject &&
                AntigravityCloudDetector.normalizeWorkspaceUri(project.workspaceUri, isCloud = false).lowercase() == target &&
                (instanceUuidOverride.isNullOrBlank() ||
                    project.originInstanceUuid.isNullOrBlank() ||
                    project.originInstanceUuid.equals(instanceUuidOverride, ignoreCase = true))
        }?.activeBranch?.trim()?.takeIf { it.isNotEmpty() }
    }

    public fun reconcileSelectedProjectForScope(
        targetScope: AgentsHostFilterScope,
        isHostScopeSwitch: Boolean = false,
    ) {
        val currentId = workspaceStore.state.value.selectedProjectId
        if (AntigravityCloudDetector.isExplicitNoProjectSelection(currentId)) {
            if (currentId != AntigravityCloudDetector.NO_PROJECT_DISPLAY_NAME) {
                workspaceStore.selectProject(
                    projectId = AntigravityCloudDetector.NO_PROJECT_DISPLAY_NAME,
                    hostScope = targetScope,
                    persist = false,
                    isFallback = false,
                )
            }
            return
        }
        val connState = connectionStore.state.value
        val isCloudOnlyAllHosts = targetScope is AgentsHostFilterScope.AllHosts && connState.isCloudOnlyOnline
        val combined = (workspaceStore.state.value.projects + conversationSyncStore.state.value.projects)
            .distinctBy { it.id }
        val scopedNonEmpty = combined.filter { project ->
            !project.isNoProject && conversationSyncStore.projectMatchesHostScope(
                project = project,
                hostScope = targetScope,
                knownLocalHosts = connState.knownHosts,
                activeHost = connState.activeHost,
            )
        }

        fun findMatchingProject(rawId: String): ProjectWorkspace? {
            val trimmed = rawId.trim()
            if (trimmed.isEmpty() || AntigravityCloudDetector.isNoProjectSlug(trimmed)) return null
            scopedNonEmpty.firstOrNull { it.id == trimmed }?.let { return it }
            val wantCloud = trimmed.lowercase().startsWith("cloud:")
            val stripped = AntigravityCloudDetector.stripProjectScopePrefix(trimmed)
            if (stripped.isEmpty()) return null
            val runtimeMatches = scopedNonEmpty.filter {
                (it.runtime == ProjectRuntimeTarget.CLOUD) == wantCloud &&
                    it.name.equals(stripped, ignoreCase = true)
            }
            if (runtimeMatches.size == 1) return runtimeMatches[0]
            if (!trimmed.lowercase().startsWith("host:") && !wantCloud) {
                val nameMatches = scopedNonEmpty.filter { it.name.equals(stripped, ignoreCase = true) }
                if (nameMatches.size == 1) return nameMatches[0]
            }
            return null
        }

        val currentMatched = findMatchingProject(currentId)
        val isFallback = workspaceStore.isUsingFallbackProjectSelection()
        val currentUsableInScope = currentMatched != null &&
            (!isCloudOnlyAllHosts || currentMatched.runtime == ProjectRuntimeTarget.CLOUD || (!isFallback && !isHostScopeSwitch)) &&
            !(isFallback && connState.isStrandedDefaultProject(currentMatched, targetScope))
        if (!isHostScopeSwitch && !isFallback && currentUsableInScope && currentMatched != null) {
            if (currentMatched.id != currentId) {
                workspaceStore.selectProject(
                    projectId = currentMatched.id,
                    hostScope = targetScope,
                    persist = false,
                    isFallback = false,
                )
            }
            return
        }

        val persistedId = workspaceStore.persistedProjectIdForScope(targetScope)
        if (!persistedId.isNullOrBlank()) {
            if (AntigravityCloudDetector.isExplicitNoProjectSelection(persistedId)) {
                workspaceStore.selectProject(
                    projectId = AntigravityCloudDetector.NO_PROJECT_DISPLAY_NAME,
                    hostScope = targetScope,
                    persist = false,
                    isFallback = false,
                )
                return
            }
            val persistedMatch = findMatchingProject(persistedId)
            if (persistedMatch != null &&
                (!isCloudOnlyAllHosts || persistedMatch.runtime == ProjectRuntimeTarget.CLOUD)
            ) {
                workspaceStore.selectProject(
                    projectId = persistedMatch.id,
                    hostScope = targetScope,
                    persist = false,
                    isFallback = false,
                )
                return
            }
        }

        if (currentUsableInScope && currentMatched != null) {
            if (currentMatched.id != currentId) {
                workspaceStore.selectProject(
                    projectId = currentMatched.id,
                    hostScope = targetScope,
                    persist = false,
                    isFallback = isFallback,
                )
            }
            return
        }

        workspaceStore.selectProject(
            projectId = connState.defaultProject(scopedNonEmpty, targetScope)?.id.orEmpty(),
            hostScope = targetScope,
            persist = false,
            isFallback = true,
        )
    }

    private fun clearDeliveredNotificationsForRead(cascadeIds: Collection<String>) {
        val hook = onMarkReadNotificationClear ?: return
        val seen = LinkedHashSet<String>()
        for (rawId in cascadeIds) {
            val cid = rawId.trim()
            if (cid.isNotEmpty() && seen.add(cid)) {
                runCatching { hook(cid) }
            }
        }
    }

    private val lastSyncedViewedMarkerByCascadeId = MutableStateFlow<Map<String, Pair<Long, Int>>>(emptyMap())
    private val openedWhileRunningCascadeIds = MutableStateFlow<Set<String>>(emptySet())

    private fun clearViewedSyncTrackers() {
        lastSyncedViewedMarkerByCascadeId.value = emptyMap()
        openedWhileRunningCascadeIds.value = emptySet()
    }

    /**
     * Tracks which conversation is currently visible on screen so replies settling while the user
     * is actively reading that chat stay read and synchronize `lastUserViewTime` back to the host.
     */
    public fun setForegroundViewedCascadeId(cascadeId: String?) {
        val nextId = cascadeId?.trim()?.takeIf { it.isNotEmpty() }
        val previousId = conversationSyncStore.currentForegroundViewedCascadeId()
        conversationSyncStore.setForegroundViewedCascadeId(nextId)

        if (nextId != null) {
            val nextSummary = conversationSyncStore.state.value.summaries.firstOrNull {
                it.cascadeId == nextId || AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, nextId)
            }
            if (nextSummary?.isEffectivelyRunning == true) {
                openedWhileRunningCascadeIds.update { it + nextSummary.cascadeId }
            }
        }

        if (previousId != null &&
            (nextId == null || (previousId != nextId && !AntigravityCloudDetector.matchesCascadeIdentifier(previousId, nextId)))
        ) {
            val prevSummary = conversationSyncStore.state.value.summaries.firstOrNull {
                it.cascadeId == previousId || AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, previousId)
            }
            val canonicalPrev = prevSummary?.cascadeId ?: previousId
            val wasOpenedRunning = openedWhileRunningCascadeIds.value.any {
                it == canonicalPrev || AntigravityCloudDetector.matchesCascadeIdentifier(it, canonicalPrev)
            }
            if (wasOpenedRunning) {
                openedWhileRunningCascadeIds.update { prev ->
                    prev.filterNot { it == canonicalPrev || AntigravityCloudDetector.matchesCascadeIdentifier(it, canonicalPrev) }.toSet()
                }
            }
            if (prevSummary != null &&
                !prevSummary.isEffectivelyRunning &&
                prevSummary.status != CortexStepStatus.WAITING &&
                prevSummary.status != CortexStepStatus.BLOCKED &&
                (prevSummary.isUnread || wasOpenedRunning)
            ) {
                markConversationViewedInternal(cascadeId = canonicalPrev, forceRemoteSync = true)
            }
        }
    }

    /**
     * Marks an opened conversation as viewed locally and synchronizes read state back to the host
     * across both Cloud Relay and Direct LAN (plus Direct OnePlatform Cloud), clearing any delivered
     * notification for that conversation.
     */
    public fun markConversationViewed(cascadeId: String) {
        markConversationViewedInternal(cascadeId = cascadeId, forceRemoteSync = false)
    }

    internal fun markConversationViewedInternal(
        cascadeId: String,
        forceRemoteSync: Boolean,
    ) {
        val trimmed = cascadeId.trim()
        if (trimmed.isEmpty() || chatStore.isUnsentLocalNewConversation(trimmed)) return
        val existing = conversationSyncStore.state.value.summaries.firstOrNull {
            it.cascadeId == trimmed || AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, trimmed)
        }
        val canonicalId = existing?.cascadeId ?: trimmed
        clearDeliveredNotificationsForRead(listOf(canonicalId))
        if (existing == null) return
        if (!forceRemoteSync && !existing.isUnread) return

        val markerUpdatedAt = existing.updatedAtEpochMs
        val markerStepCount = existing.stepCount
        if (forceRemoteSync && !existing.isUnread) {
            val prevSynced = lastSyncedViewedMarkerByCascadeId.value[canonicalId]
            if (prevSynced != null && prevSynced.first >= markerUpdatedAt && prevSynced.second >= markerStepCount) {
                return
            }
        }

        val record = applyViewedReadLocally(canonicalId = canonicalId, existing = existing)
        if (isVerificationMode || canonicalId.startsWith("cas-")) {
            conversationSyncStore.clearPendingMarkRead(canonicalId)
            return
        }
        scope.launch {
            try {
                dispatchViewedReadRemoteSync(
                    canonicalId = canonicalId,
                    existing = existing,
                    record = record,
                    markerUpdatedAt = markerUpdatedAt,
                    markerStepCount = markerStepCount,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Handled inside dispatchViewedReadRemoteSync; guard background coroutine boundary.
            }
        }
    }

    /**
     * Marks [cascadeId] as viewed locally and synchronizes `lastUserViewTime` back to the host.
     * Unlike [markRead], an explicit host refusal (such as a legacy Direct LAN 404 lacking
     * `UpdateConversationAnnotations`) drops the pending retry record while preserving local read state.
     */
    @Throws(Throwable::class)
    public suspend fun syncConversationViewed(
        cascadeId: String,
        instanceUuidOverride: String? = null,
    ): MarkReadOutcome {
        val trimmed = cascadeId.trim()
        if (trimmed.isEmpty() || chatStore.isUnsentLocalNewConversation(trimmed)) return MarkReadOutcome.CONFIRMED
        val existing = conversationSyncStore.state.value.summaries.firstOrNull {
            it.cascadeId == trimmed || AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, trimmed)
        }
        val canonicalId = existing?.cascadeId ?: trimmed
        clearDeliveredNotificationsForRead(listOf(canonicalId))
        val effectiveExisting = existing?.let {
            if (instanceUuidOverride != null && it.originInstanceUuid == null) {
                it.copy(originInstanceUuid = instanceUuidOverride)
            } else {
                it
            }
        }
        val record = applyViewedReadLocally(
            canonicalId = canonicalId,
            existing = effectiveExisting,
            instanceUuidOverride = instanceUuidOverride,
        )
        if (isVerificationMode || canonicalId.startsWith("cas-")) {
            conversationSyncStore.clearPendingMarkRead(canonicalId)
            return MarkReadOutcome.CONFIRMED
        }
        return dispatchViewedReadRemoteSync(
            canonicalId = canonicalId,
            existing = effectiveExisting,
            record = record,
            markerUpdatedAt = effectiveExisting?.updatedAtEpochMs ?: record.baselineUpdatedAtEpochMs,
            markerStepCount = effectiveExisting?.stepCount ?: record.baselineStepCount,
        )
    }

    private fun applyViewedReadLocally(
        canonicalId: String,
        existing: CascadeSummary?,
        instanceUuidOverride: String? = null,
    ): PendingMarkReadRecord {
        val nowMs = currentTimeMillis()
        val record = conversationSyncStore.applyPendingMarkReadLocally(
            cascadeId = canonicalId,
            nowMs = nowMs,
            instanceUuidOverride = instanceUuidOverride ?: existing?.originInstanceUuid,
        )
        val updatedSummary = conversationSyncStore.state.value.summaries.firstOrNull {
            it.cascadeId == canonicalId || AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, canonicalId)
        }
        val activeHost = connectionStore.state.value.activeHost
        if (updatedSummary != null && !isVerificationMode) {
            scope.launch(workDispatcher) {
                runCatching { conversationSyncStore.persistSummaryShard(activeHost, updatedSummary) }
            }
        }
        return record
    }

    private suspend fun dispatchViewedReadRemoteSync(
        canonicalId: String,
        existing: CascadeSummary?,
        record: PendingMarkReadRecord,
        markerUpdatedAt: Long,
        markerStepCount: Int,
    ): MarkReadOutcome {
        val conn = connectionStore.state.value
        val hostOnline = existing?.let(::isHostOnlineForSummary) ?: (conn.isConnected || conn.isCloudOnline)
        val canReach = conn.isDeviceNetworkReachable &&
            !conn.isNetworkingSuspended &&
            hostOnline &&
            (conn.isConnected || ((existing?.isCloud == true || AntigravityCloudDetector.isCloudWorkspaceUri("", canonicalId)) && conn.isCloudOnline))
        if (!canReach) return MarkReadOutcome.QUEUED_PENDING
        return try {
            val client = awaitActiveClientIfConnecting() ?: return MarkReadOutcome.QUEUED_PENDING
            client.setCascadeUnread(
                cascadeId = canonicalId,
                isUnread = false,
                updatedAtEpochMs = maxOf(existing?.updatedAtEpochMs ?: 0L, record.baselineUpdatedAtEpochMs).takeIf { it > 0L },
                instanceUuidOverride = record.instanceUuidOverride ?: existing?.originInstanceUuid,
            )
            conversationSyncStore.clearPendingMarkRead(canonicalId)
            lastSyncedViewedMarkerByCascadeId.update { prev ->
                prev + (canonicalId to (maxOf(markerUpdatedAt, record.baselineUpdatedAtEpochMs) to maxOf(markerStepCount, record.baselineStepCount)))
            }
            MarkReadOutcome.CONFIRMED
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            if (isExplicitHostRefusalForMarkRead(e)) {
                // Legacy hosts (e.g. Direct LAN 404) do not support UpdateConversationAnnotations:
                // drop the pending retry record while preserving local read state.
                conversationSyncStore.clearPendingMarkRead(canonicalId)
                MarkReadOutcome.REFUSED
            } else {
                // Transient/offline/timeout errors leave the persisted PendingMarkReadRecord for flushPendingMarkReadRecords().
                MarkReadOutcome.QUEUED_PENDING
            }
        }
    }

    public fun markAllConversationsRead() {
        val unreadTargets = conversationSyncStore.state.value.summaries.filter { it.isUnread }
        conversationSyncStore.markAllRead()
        if (unreadTargets.isNotEmpty()) {
            val nowMs = currentTimeMillis()
            if (!isVerificationMode) {
                for (target in unreadTargets) {
                    if (!target.cascadeId.startsWith("cas-")) {
                        conversationSyncStore.applyPendingMarkReadLocally(
                            cascadeId = target.cascadeId,
                            nowMs = nowMs,
                            instanceUuidOverride = target.originInstanceUuid,
                        )
                    }
                }
            }
            clearDeliveredNotificationsForRead(unreadTargets.map { it.cascadeId })
            dispatchUnreadBatchRemoteWrite(targets = unreadTargets, isUnread = false)
        }
    }

    /**
     * Marks the given Home Unread conversations as read immediately (optimistic local update +
     * batched remote sync grouped per host) and shows a single Undo toast (`"Marked N as read · Undo"`).
     * Tapping Undo restores `isUnread = true` locally and syncs back remotely.
     */
    public fun markHomeUnreadReadWithUndo(targets: List<CascadeSummary>) {
        val uniqueTargets = targets
            .filter { it.cascadeId.isNotBlank() && it.isUnread }
            .distinctBy { it.cascadeId }
        if (uniqueTargets.isEmpty()) return
        val ids = uniqueTargets.map { it.cascadeId }
        val gen = ++unreadBatchWriteGeneration

        conversationSyncStore.setUnreadBatch(cascadeIds = ids, isUnread = false, recordOverride = true)
        if (!isVerificationMode) {
            val nowMs = currentTimeMillis()
            for (target in uniqueTargets) {
                if (!target.cascadeId.startsWith("cas-")) {
                    conversationSyncStore.applyPendingMarkReadLocally(
                        cascadeId = target.cascadeId,
                        nowMs = nowMs,
                        instanceUuidOverride = target.originInstanceUuid,
                    )
                }
            }
        }
        clearDeliveredNotificationsForRead(ids)
        dispatchUnreadBatchRemoteWrite(targets = uniqueTargets, isUnread = false, expectedGeneration = gen)

        val feedbackId = "mark-all-read-${++nextActionFeedbackRevision}"
        postActionFeedback(
            feedback = ActionFeedback.markedAllRead(
                id = feedbackId,
                count = uniqueTargets.size,
            ),
            onAction = {
                val undoGen = ++unreadBatchWriteGeneration
                conversationSyncStore.setUnreadBatch(cascadeIds = ids, isUnread = true, recordOverride = true)
                dispatchUnreadBatchRemoteWrite(targets = uniqueTargets, isUnread = true, expectedGeneration = undoGen)
            },
        )
    }

    @Throws(Throwable::class)
    public suspend fun setConversationsUnreadBatch(
        cascadeIds: List<String>,
        isUnread: Boolean,
        instanceUuidOverride: String? = null,
    ) {
        val cleanIds = cascadeIds.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (cleanIds.isEmpty()) return
        val currentSummaries = conversationSyncStore.state.value.summaries
        val summaryById = currentSummaries.associateBy { it.cascadeId }
        val matchedById = buildMap<String, CascadeSummary> {
            for (cid in cleanIds) {
                val match = summaryById[cid] ?: currentSummaries.firstOrNull {
                    AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, cid)
                }
                if (match != null) put(cid, match)
            }
        }
        val updatedAtById = buildMap {
            for (cid in cleanIds) {
                matchedById[cid]?.updatedAtEpochMs?.let { put(cid, it) }
            }
        }
        conversationSyncStore.setUnreadBatch(cascadeIds = cleanIds, isUnread = isUnread, recordOverride = true)
        if (!isUnread) {
            if (!isVerificationMode) {
                val nowMs = currentTimeMillis()
                for (cid in cleanIds) {
                    if (!cid.startsWith("cas-")) {
                        conversationSyncStore.applyPendingMarkReadLocally(
                            cascadeId = matchedById[cid]?.cascadeId ?: cid,
                            nowMs = nowMs,
                            instanceUuidOverride = instanceUuidOverride ?: matchedById[cid]?.originInstanceUuid,
                        )
                    }
                }
            }
            clearDeliveredNotificationsForRead(cleanIds)
        }
        if (isVerificationMode) return
        val client = awaitActiveClientIfConnecting() ?: return
        try {
            client.setCascadesUnreadBatch(
                cascadeIds = cleanIds,
                isUnread = isUnread,
                updatedAtByCascadeId = updatedAtById,
                instanceUuidOverride = instanceUuidOverride,
            )
            if (!isUnread) {
                for (cid in cleanIds) {
                    conversationSyncStore.clearPendingMarkRead(cid)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            if (!isUnread && isExplicitHostRefusalForMarkRead(e)) {
                for (cid in cleanIds) {
                    conversationSyncStore.clearPendingMarkRead(cid)
                }
            }
            throw e
        }
    }

    private fun dispatchUnreadBatchRemoteWrite(
        targets: List<CascadeSummary>,
        isUnread: Boolean,
        expectedGeneration: Long? = null,
    ) {
        if (isVerificationMode || targets.isEmpty()) return
        val conn = connectionStore.state.value
        val canDispatch = conn.isConnected || conn.hasPairedBackend || (targets.any { it.isCloud } && conn.isCloudOnline)
        if (!canDispatch) return
        scope.launch {
            try {
                if (expectedGeneration != null && unreadBatchWriteGeneration != expectedGeneration) return@launch
                val client = awaitActiveClientIfConnecting() ?: return@launch
                // Group by origin host UUID so Desktop / Cloud Relay sends only 1 batched RPC per host.
                val grouped = targets.groupBy { summary ->
                    if (summary.isCloud) "__cloud__" else summary.originInstanceUuid.orEmpty()
                }
                for ((groupKey, items) in grouped) {
                    if (expectedGeneration != null && unreadBatchWriteGeneration != expectedGeneration) return@launch
                    val ids = items.map { it.cascadeId }.filterNot { it.startsWith("cas-") }
                    if (ids.isEmpty()) continue
                    val updatedAtMap = items.associate { it.cascadeId to it.updatedAtEpochMs }
                    val hostUuid = if (groupKey == "__cloud__" || groupKey.isBlank()) null else groupKey
                    try {
                        client.setCascadesUnreadBatch(
                            cascadeIds = ids,
                            isUnread = isUnread,
                            updatedAtByCascadeId = updatedAtMap,
                            instanceUuidOverride = hostUuid,
                        )
                        if (!isUnread) {
                            for (id in ids) {
                                conversationSyncStore.clearPendingMarkRead(id)
                            }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Throwable) {
                        if (!isUnread && isExplicitHostRefusalForMarkRead(e)) {
                            for (id in ids) {
                                conversationSyncStore.clearPendingMarkRead(id)
                            }
                        }
                        // Transient/offline errors keep PendingMarkReadRecords persisted for next reconnect.
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Best-effort remote sync; local read state remains consistent and refreshes on next sync.
            }
        }
    }

    public fun setAutoPinOnMessage(enabled: Boolean) {
        workspaceStore.updateDisplayOptions { it.copy(autoPinOnMessage = enabled) }
    }

    @Throws(Throwable::class)
    public suspend fun setConversationPinned(
        cascadeId: String,
        isPinned: Boolean,
        instanceUuidOverride: String? = null,
    ) {
        if (cascadeId.isBlank()) return
        val existing = conversationSyncStore.state.value.summaries.firstOrNull {
            it.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, cascadeId)
        }
        val previousPinned = existing?.isPinned ?: !isPinned
        val resolvedUuid = instanceUuidOverride ?: existing?.originInstanceUuid
        conversationSyncStore.setPinned(cascadeId, isPinned = isPinned, recordOverride = true)
        if (isVerificationMode) return
        val client = awaitActiveClientIfConnecting() ?: return
        try {
            client.pinCascade(
                cascadeId = cascadeId,
                isPinned = isPinned,
                instanceUuidOverride = resolvedUuid,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            conversationSyncStore.clearPendingPinOverride(cascadeId)
            conversationSyncStore.setPinned(cascadeId, isPinned = previousPinned, recordOverride = false)
            throw e
        }
    }

    private fun dispatchAutoPinWriteToBackend(
        cascadeId: String,
        instanceUuidOverride: String?,
        previousPinned: Boolean,
    ) {
        scope.launch {
            try {
                val client = awaitActiveClientIfConnecting() ?: return@launch
                performLiveCapabilityWrite(
                    client = client,
                    capability = HostCapability.CONVERSATION_ANNOTATIONS,
                    failed = failedConversationWrite(cascadeId, "pin the conversation", "置顶对话"),
                    onUnsupported = ::reportCapabilityError,
                    rollback = {
                        conversationSyncStore.clearPendingPinOverride(cascadeId)
                        conversationSyncStore.setPinned(cascadeId, isPinned = previousPinned, recordOverride = false)
                    },
                ) { rpc ->
                    rpc.pinCascade(
                        cascadeId = cascadeId,
                        isPinned = true,
                        instanceUuidOverride = instanceUuidOverride,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                reportFailedWrite(cascadeId, "pin the conversation", "置顶对话", e)
            }
        }
    }

    private fun dispatchConversationPermissionAnnotationWrite(
        cascadeId: String,
        preset: AgentPermissionPreset?,
        instanceUuidOverride: String?,
    ) {
        scope.launch {
            val failed = failedConversationWrite(cascadeId, "update this conversation’s permissions", "更新当前对话的权限")
            try {
                val client = awaitActiveClientIfConnecting() ?: return@launch
                performLiveCapabilityWrite(
                    client = client,
                    capability = HostCapability.CONVERSATION_ANNOTATIONS,
                    failed = failed,
                    onUnsupported = ::reportCapabilityError,
                    rollback = {
                        settingsStore.recordConversationPermissionOverride(cascadeId, null)
                        conversationSyncStore.setPermissionPreset(cascadeId, null)
                    },
                ) { rpc ->
                    rpc.setConversationPermissionPresetAnnotation(
                        cascadeId = cascadeId,
                        preset = preset,
                        instanceUuidOverride = instanceUuidOverride,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                reportFailedWrite(failed, e)
            }
        }
    }

    private fun listedConversation(cascadeId: String): CascadeSummary? =
        conversationSyncStore.state.value.summaries.firstOrNull {
            it.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, cascadeId)
        }

    public fun toggleConversationPinned(cascadeId: String) {
        val existing = listedConversation(cascadeId)
        setConversationPinned(cascadeId, nextPinned = !(existing?.isPinned ?: false), known = existing)
    }

    /** @param known the conversation as it was when the user acted: a refreshed list may have dropped it since. */
    private fun setConversationPinned(cascadeId: String, nextPinned: Boolean, known: CascadeSummary?, isAgain: Boolean = false) {
        val existing = listedConversation(cascadeId) ?: known
        val previousPinned = !nextPinned
        val onUndo: (() -> Unit)? = if (nextPinned) {
            { setConversationPinned(cascadeId, nextPinned = false, known = existing) }
        } else {
            null
        }
        conversationSyncStore.setPinned(cascadeId, isPinned = nextPinned, recordOverride = true)
        val conn = connectionStore.state.value
        val needsHostConfirm = !isVerificationMode && (conn.isConnected || conn.hasPairedBackend)
        if (!needsHostConfirm) {
            postActionFeedback(
                ActionFeedback.confirmedPin(
                    id = nextActionFeedbackId("pin"),
                    isPinned = nextPinned,
                ),
                onAction = onUndo,
            )
            return
        }
        val opKey = "pin:$cascadeId"
        schedulePendingActionFeedback(
            operationKey = opKey,
            feedback = ActionFeedback.pendingPin(
                id = nextActionFeedbackId("pin-pending"),
                isPinning = nextPinned,
            ),
        )
        scope.launch {
            try {
                val client = awaitActiveClientIfConnecting()
                if (client == null) {
                    cancelPendingActionFeedback(opKey)
                    conversationSyncStore.clearPendingPinOverride(cascadeId)
                    conversationSyncStore.setPinned(cascadeId, isPinned = previousPinned, recordOverride = false)
                    val (reasonEn, reasonZh) = resolveActionFailureReason(null)
                    postActionResult(
                        ActionFeedback.failedPin(
                            id = nextActionFeedbackId("pin-fail"),
                            isPinning = nextPinned,
                            reasonEn = reasonEn,
                            reasonZh = reasonZh,
                        ).copy(isAgain = isAgain),
                        onAction = { setConversationPinned(cascadeId, nextPinned = nextPinned, known = existing, isAgain = true) },
                    )
                    return@launch
                }
                client.pinCascade(
                    cascadeId = cascadeId,
                    isPinned = nextPinned,
                    instanceUuidOverride = existing?.originInstanceUuid,
                )
                cancelPendingActionFeedback(opKey)
                postActionResult(
                    ActionFeedback.confirmedPin(
                        id = nextActionFeedbackId("pin"),
                        isPinned = nextPinned,
                    ),
                    onAction = onUndo,
                )
            } catch (e: kotlinx.coroutines.CancellationException) {
                cancelPendingActionFeedback(opKey)
                throw e
            } catch (e: Throwable) {
                cancelPendingActionFeedback(opKey)
                conversationSyncStore.clearPendingPinOverride(cascadeId)
                conversationSyncStore.setPinned(cascadeId, isPinned = previousPinned, recordOverride = false)
                val (reasonEn, reasonZh) = resolveActionFailureReason(e)
                postActionResult(
                    ActionFeedback.failedPin(
                        id = nextActionFeedbackId("pin-fail"),
                        isPinning = nextPinned,
                        reasonEn = reasonEn,
                        reasonZh = reasonZh,
                    ).copy(isAgain = isAgain),
                    onAction = { setConversationPinned(cascadeId, nextPinned = nextPinned, known = existing, isAgain = true) },
                )
            }
        }
    }

    public fun isProjectPinned(projectId: String): Boolean =
        workspaceStore.isProjectPinned(projectId)

    public fun toggleProjectPinned(projectId: String) {
        workspaceStore.toggleProjectPinned(projectId = projectId, persist = !isVerificationMode)
    }

    @Throws(Throwable::class)
    public suspend fun renameConversationRemote(
        cascadeId: String,
        newTitle: String,
        instanceUuidOverride: String? = null,
    ) {
        val trimmed = newTitle.trim()
        if (cascadeId.isBlank() || trimmed.isEmpty()) return
        val existing = conversationSyncStore.state.value.summaries.firstOrNull {
            it.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, cascadeId)
        }
        val resolvedUuid = instanceUuidOverride ?: existing?.originInstanceUuid
        conversationSyncStore.renameConversation(cascadeId, trimmed)
        if (isVerificationMode) return
        val client = awaitActiveClientIfConnecting() ?: return
        try {
            client.renameCascade(
                cascadeId = cascadeId,
                newTitle = trimmed,
                instanceUuidOverride = resolvedUuid,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            if (existing != null) {
                conversationSyncStore.upsertSummary(existing)
            }
            throw e
        }
    }

    public fun renameConversation(cascadeId: String, newTitle: String) {
        val trimmed = newTitle.trim()
        if (cascadeId.isBlank() || trimmed.isEmpty()) return
        val existing = conversationSyncStore.state.value.summaries.firstOrNull {
            it.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, cascadeId)
        }
        conversationSyncStore.renameConversation(cascadeId, trimmed)
        val conn = connectionStore.state.value
        val canDispatch = conn.isConnected || conn.hasPairedBackend || (existing?.isCloud == true && conn.isCloudOnline)
        if (!isVerificationMode && existing != null && canDispatch) {
            scope.launch {
                try {
                    val client = awaitActiveClientIfConnecting() ?: return@launch
                    performLiveCapabilityWrite(
                        client = client,
                        capability = HostCapability.CONVERSATION_ANNOTATIONS,
                        failed = failedConversationWrite(cascadeId, "rename the conversation", "重命名对话"),
                        onUnsupported = ::reportCapabilityError,
                        rollback = { conversationSyncStore.upsertSummary(existing) },
                    ) { rpc ->
                        rpc.renameCascade(
                            cascadeId = cascadeId,
                            newTitle = trimmed,
                            instanceUuidOverride = existing.originInstanceUuid,
                        )
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    reportFailedWrite(cascadeId, "rename the conversation", "重命名对话", e)
                }
            }
        }
    }

    /** Optional platform callback invoked to clear delivered alert notifications when a conversation is marked read. */
    public var onMarkReadNotificationClear: ((cascadeId: String) -> Unit)? = null

    /** Optional platform callback: the computer refused to mark a conversation as read, so it is unread again. */
    public var onMarkReadRefused: ((cascadeId: String) -> Unit)? = null

    private fun revertRefusedMarkRead(cascadeId: String) {
        conversationSyncStore.revertMarkReadToUnread(cascadeId)
        runCatching { onMarkReadRefused?.invoke(cascadeId) }
    }

    /**
     * Classifies whether a mark-read write error represents an explicit host refusal
     * (permission, capability unsupported, or non-transient 4xx rejection) rather than
     * a network timeout, offline state, or connection loss.
     */
    public fun isExplicitHostRefusalForMarkRead(error: Throwable): Boolean {
        if (ProtocolCompatibilityEngine.isInstanceNotRegisteredError(error)) return false
        when (error) {
            is AntigravityRpcError.Unauthorized -> return true
            is AntigravityRpcError.InteractionRejected -> return true
            is AntigravityRpcError.HttpError -> {
                if (ProtocolCompatibilityEngine.isMethodUnimplementedError(error)) {
                    return true
                }
                return error.statusCode in 400..499 && error.statusCode != 408 && error.statusCode != 429
            }
            else -> {
                if (ProtocolCompatibilityEngine.isMethodUnimplementedError(error)) {
                    return true
                }
            }
        }
        if (ConnectionDomainStore.isBackendOfflineError(error)) return false
        return false
    }

    /**
     * Idempotently marks [cascadeId] as read (`isUnread = false`). Never toggles back to unread.
     *
     * Persists a durable pending mark-read record that survives syncs and app restarts until the
     * host confirms the write, a newer reply arrives, or the host explicitly refuses the write.
     * Network timeouts and offline states keep the conversation read and retry on next reconnect.
     */
    @Throws(Throwable::class)
    public suspend fun markRead(
        cascadeId: String,
        instanceUuidOverride: String? = null,
        nowEpochMs: Long = currentTimeMillis(),
        emitErrors: Boolean = false,
    ): MarkReadOutcome {
        val trimmed = cascadeId.trim()
        if (trimmed.isEmpty()) return MarkReadOutcome.REFUSED
        val record = conversationSyncStore.applyPendingMarkReadLocally(
            cascadeId = trimmed,
            nowMs = nowEpochMs,
            instanceUuidOverride = instanceUuidOverride,
        )
        runCatching { onMarkReadNotificationClear?.invoke(record.cascadeId) }
        if (isVerificationMode) return MarkReadOutcome.CONFIRMED

        val conn = connectionStore.state.value
        val existing = conversationSyncStore.state.value.summaries.firstOrNull {
            it.cascadeId == record.cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, record.cascadeId)
        }
        val canReachBackend = conn.isDeviceNetworkReachable &&
            !conn.isNetworkingSuspended &&
            (conn.isConnected || (existing?.isCloud == true && conn.isCloudOnline))
        if (!canReachBackend) return MarkReadOutcome.QUEUED_PENDING

        val client = connectionStore.activeClient() ?: return MarkReadOutcome.QUEUED_PENDING
        return try {
            client.setCascadeUnread(
                cascadeId = record.cascadeId,
                isUnread = false,
                updatedAtEpochMs = record.baselineUpdatedAtEpochMs.takeIf { it > 0L },
                instanceUuidOverride = record.instanceUuidOverride,
            )
            conversationSyncStore.clearPendingMarkRead(record.cascadeId)
            MarkReadOutcome.CONFIRMED
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            if (isExplicitHostRefusalForMarkRead(e)) {
                revertRefusedMarkRead(record.cascadeId)
                if (emitErrors) {
                    reportFailedWrite(record.cascadeId, "mark the conversation as read", "把对话标为已读", e)
                }
                MarkReadOutcome.REFUSED
            } else {
                // Transient network/timeout/offline error: keep persisted pending record for next reconnect.
                MarkReadOutcome.QUEUED_PENDING
            }
        }
    }

    /**
     * Flushes persisted offline mark-read records once a backend connection is available.
     * Drops records confirmed by the host or superseded by a newer reply; reverts only on explicit host refusal.
     */
    @Throws(Throwable::class)
    public suspend fun flushPendingMarkReadRecords(): Int {
        if (isVerificationMode) return 0
        val pending = conversationSyncStore.pendingMarkReadSnapshot()
        if (pending.isEmpty()) return 0
        val conn = connectionStore.state.value
        if (!conn.isDeviceNetworkReachable || conn.isNetworkingSuspended) return 0
        val client = connectionStore.activeClient() ?: return 0

        var flushedCount = 0
        val summaries = conversationSyncStore.state.value.summaries
        for (record in pending) {
            val existing = summaries.firstOrNull {
                it.cascadeId == record.cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, record.cascadeId)
            }
            if (existing != null && record.isSupersededBy(existing)) {
                conversationSyncStore.clearPendingMarkRead(record.cascadeId)
                continue
            }
            val canReachForRecord = conn.isConnected || (existing?.isCloud == true && conn.isCloudOnline)
            if (!canReachForRecord) continue
            try {
                client.setCascadeUnread(
                    cascadeId = record.cascadeId,
                    isUnread = false,
                    updatedAtEpochMs = record.baselineUpdatedAtEpochMs.takeIf { it > 0L },
                    instanceUuidOverride = record.instanceUuidOverride ?: existing?.originInstanceUuid,
                )
                conversationSyncStore.clearPendingMarkRead(record.cascadeId)
                flushedCount += 1
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                if (isExplicitHostRefusalForMarkRead(e)) {
                    revertRefusedMarkRead(record.cascadeId)
                }
                // Transient/offline errors leave the record persisted for the next reconnect.
            }
        }
        return flushedCount
    }

    @Throws(Throwable::class)
    public suspend fun setConversationUnread(
        cascadeId: String,
        isUnread: Boolean,
        instanceUuidOverride: String? = null,
    ) {
        if (cascadeId.isBlank()) return
        val existing = conversationSyncStore.state.value.summaries.firstOrNull {
            it.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, cascadeId)
        }
        val previousUnread = existing?.isUnread ?: !isUnread
        val resolvedUuid = instanceUuidOverride ?: existing?.originInstanceUuid
        conversationSyncStore.setUnread(cascadeId = cascadeId, isUnread = isUnread, recordOverride = true)
        if (!isUnread) {
            clearDeliveredNotificationsForRead(listOf(existing?.cascadeId ?: cascadeId))
        }
        if (isVerificationMode) return
        val client = awaitActiveClientIfConnecting() ?: return
        try {
            client.setCascadeUnread(
                cascadeId = cascadeId,
                isUnread = isUnread,
                updatedAtEpochMs = existing?.updatedAtEpochMs,
                instanceUuidOverride = resolvedUuid,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            conversationSyncStore.clearPendingUnreadOverride(cascadeId)
            if (existing != null) {
                conversationSyncStore.upsertSummary(existing)
            } else {
                conversationSyncStore.setUnread(cascadeId = cascadeId, isUnread = previousUnread, recordOverride = false)
            }
            throw e
        }
    }

    public fun toggleConversationUnread(cascadeId: String) {
        val existing = listedConversation(cascadeId)
        setConversationUnreadWithFeedback(cascadeId, nextUnread = !(existing?.isUnread ?: false), known = existing)
    }

    /** Marking as read says so, with Undo. Marking as unread shows in the row itself. */
    private fun setConversationUnreadWithFeedback(
        cascadeId: String,
        nextUnread: Boolean,
        known: CascadeSummary?,
        isAgain: Boolean = false,
    ) {
        val existing = listedConversation(cascadeId) ?: known
        conversationSyncStore.setUnread(cascadeId = cascadeId, isUnread = nextUnread, recordOverride = true)
        if (!nextUnread) {
            clearDeliveredNotificationsForRead(listOf(existing?.cascadeId ?: cascadeId))
            postActionFeedback(
                ActionFeedback.markedRead(id = nextActionFeedbackId("mark-read")),
                onAction = { setConversationUnreadWithFeedback(cascadeId, nextUnread = true, known = existing) },
            )
        }
        val conn = connectionStore.state.value
        val canDispatch = conn.isConnected || conn.hasPairedBackend || (existing?.isCloud == true && conn.isCloudOnline)
        if (isVerificationMode || existing == null || !canDispatch) return
        fun putBack(error: Throwable?) {
            conversationSyncStore.clearPendingUnreadOverride(cascadeId)
            conversationSyncStore.setUnread(cascadeId, isUnread = !nextUnread, recordOverride = false)
            val (reasonEn, reasonZh) = resolveActionFailureReason(error)
            postActionFeedback(
                ActionFeedback.failedUnread(
                    id = nextActionFeedbackId("unread-fail"),
                    isUnread = nextUnread,
                    reasonEn = reasonEn,
                    reasonZh = reasonZh,
                ).copy(isAgain = isAgain),
                onAction = { setConversationUnreadWithFeedback(cascadeId, nextUnread = nextUnread, known = existing, isAgain = true) },
            )
        }
        scope.launch {
            try {
                val client = awaitActiveClientIfConnecting() ?: return@launch putBack(error = null)
                client.setCascadeUnread(
                    cascadeId = cascadeId,
                    isUnread = nextUnread,
                    updatedAtEpochMs = existing.updatedAtEpochMs,
                    instanceUuidOverride = existing.originInstanceUuid,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                putBack(error = e)
            }
        }
    }

    /**
     * Stops an agent, or else a background task, of a conversation. It doesn't belong to the page it was tapped on:
     * going back at once must not call the request off. What the computer refuses runs again in the list, and is told.
     */
    public fun stopBackgroundTask(cascadeId: String, backgroundTaskId: String?, subagentId: String?) {
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                val client = if (isVerificationMode) null else awaitActiveClientIfConnecting()
                if (client == null && !isVerificationMode) {
                    val language = appLanguage()
                    reportCapabilityError(UeWords.isOffline(UeWords.theComputer(language), language))
                    return@launch
                }
                when {
                    !subagentId.isNullOrBlank() -> orchestrationStore.stopSubagent(client, cascadeId, subagentId)
                    !backgroundTaskId.isNullOrBlank() -> orchestrationStore.cancelBackgroundTask(client, cascadeId, backgroundTaskId)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                reportFailedWrite(cascadeId, "stop the task", "停止任务", e)
            }
        }
    }

    /**
     * Shows the project at once and creates it on the computer. The sheet it was asked in is closed by then, so it doesn't
     * belong to it: a project the computer refuses is taken back, and that is told.
     */
    public fun createProject(draft: NewProjectDraft) {
        workspaceStore.updateNewProjectDraft { draft }
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                val client = if (isVerificationMode) null else awaitActiveClientIfConnecting()
                workspaceStore.createProject(client = client, draft = draft)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                val language = appLanguage()
                val couldnt = language.t("create the project", "创建项目")
                reportFailedWrite(FailedWrite(couldnt, automationComputerName(instanceUuid = null), language), e)
            }
        }
    }

    public fun stopConversation(cascadeId: String) {
        if (cascadeId.isBlank()) return
        val existing = conversationSyncStore.state.value.summaries.firstOrNull {
            it.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, cascadeId)
        }
        conversationSyncStore.markConversationCancelled(cascadeId)
        val conn = connectionStore.state.value
        val canDispatch = conn.isConnected || conn.hasPairedBackend || (existing?.isCloud == true && conn.isCloudOnline)
        scope.launch {
            try {
                if (isVerificationMode || !canDispatch) {
                    chatStore.cancelActiveTurn(client = null, cascadeId = cascadeId)
                    if (isVerificationMode) settleInList(cascadeId, CortexStepStatus.CANCELLED, STOPPED_SUBTITLE)
                    return@launch
                }
                val client = awaitActiveClientIfConnecting()
                if (client == null) {
                    chatStore.cancelActiveTurn(client = null, cascadeId = cascadeId)
                    return@launch
                }
                performLiveCapabilityWrite(
                    client = client,
                    capability = HostCapability.BACKGROUND_TASK_CONTROL,
                    failed = failedConversationWrite(cascadeId, "stop the conversation", "停止对话"),
                    onUnsupported = ::reportCapabilityError,
                    rollback = {
                        if (existing != null) {
                            conversationSyncStore.upsertSummary(existing)
                        }
                    },
                ) { rpc ->
                    chatStore.cancelActiveTurn(
                        client = rpc,
                        cascadeId = cascadeId,
                        instanceUuidOverride = existing?.originInstanceUuid,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                reportFailedWrite(cascadeId, "stop the conversation", "停止对话", e)
            }
        }
    }

    @Throws(Throwable::class)
    public suspend fun setConversationArchivedRemote(
        cascadeId: String,
        isArchived: Boolean,
        instanceUuidOverride: String? = null,
    ) {
        if (cascadeId.isBlank()) return
        val existing = conversationSyncStore.state.value.summaries.firstOrNull {
            it.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, cascadeId)
        }
        val resolvedUuid = instanceUuidOverride ?: existing?.originInstanceUuid
        conversationSyncStore.setArchived(cascadeId = cascadeId, isArchived = isArchived)
        if (isVerificationMode) return
        val client = awaitActiveClientIfConnecting() ?: return
        try {
            client.archiveCascade(
                cascadeId = cascadeId,
                isArchived = isArchived,
                instanceUuidOverride = resolvedUuid,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            if (existing != null) {
                conversationSyncStore.upsertSummary(existing)
            }
            throw e
        }
    }

    public fun setConversationArchived(cascadeId: String, isArchived: Boolean) {
        setConversationArchived(cascadeId, isArchived = isArchived, known = null)
    }

    /** @param known the conversation as it was before it was archived: Undo brings it back as it was, pinned or not. */
    private fun setConversationArchived(cascadeId: String, isArchived: Boolean, known: CascadeSummary?, isAgain: Boolean = false) {
        val listed = listedConversation(cascadeId)
        val existing = listed ?: known?.copy(isArchived = !isArchived)
        val onUndo: (() -> Unit)? = if (isArchived) {
            { setConversationArchived(cascadeId, isArchived = false, known = existing) }
        } else {
            null
        }
        conversationSyncStore.setArchived(cascadeId = cascadeId, isArchived = isArchived, recordOverride = true)
        if (!isArchived && known != null) {
            conversationSyncStore.restoreUnarchived(listed = listed, known = known)
        }
        val conn = connectionStore.state.value
        val canDispatch = conn.isConnected || conn.hasPairedBackend || (existing?.isCloud == true && conn.isCloudOnline)
        val needsHostConfirm = !isVerificationMode && existing != null && canDispatch
        if (!needsHostConfirm) {
            postActionFeedback(
                ActionFeedback.confirmedArchive(
                    id = nextActionFeedbackId("archive"),
                    isArchived = isArchived,
                ),
                onAction = onUndo,
            )
            return
        }
        val opKey = "archive:$cascadeId"
        schedulePendingActionFeedback(
            operationKey = opKey,
            feedback = ActionFeedback.pendingArchive(
                id = nextActionFeedbackId("archive-pending"),
                isArchiving = isArchived,
            ),
        )
        scope.launch {
            try {
                val client = awaitActiveClientIfConnecting()
                if (client == null) {
                    cancelPendingActionFeedback(opKey)
                    conversationSyncStore.clearPendingArchiveOverride(cascadeId)
                    conversationSyncStore.upsertSummary(existing)
                    val (reasonEn, reasonZh) = resolveActionFailureReason(null)
                    postActionResult(
                        ActionFeedback.failedArchive(
                            id = nextActionFeedbackId("archive-fail"),
                            isArchiving = isArchived,
                            reasonEn = reasonEn,
                            reasonZh = reasonZh,
                        ).copy(isAgain = isAgain),
                        onAction = { setConversationArchived(cascadeId, isArchived = isArchived, known = existing, isAgain = true) },
                    )
                    return@launch
                }
                client.archiveCascade(
                    cascadeId = cascadeId,
                    isArchived = isArchived,
                    instanceUuidOverride = existing.originInstanceUuid,
                )
                cancelPendingActionFeedback(opKey)
                postActionResult(
                    ActionFeedback.confirmedArchive(
                        id = nextActionFeedbackId("archive"),
                        isArchived = isArchived,
                    ),
                    onAction = onUndo,
                )
            } catch (e: kotlinx.coroutines.CancellationException) {
                cancelPendingActionFeedback(opKey)
                throw e
            } catch (e: Throwable) {
                cancelPendingActionFeedback(opKey)
                conversationSyncStore.clearPendingArchiveOverride(cascadeId)
                conversationSyncStore.upsertSummary(existing)
                val (reasonEn, reasonZh) = resolveActionFailureReason(e)
                postActionResult(
                    ActionFeedback.failedArchive(
                        id = nextActionFeedbackId("archive-fail"),
                        isArchiving = isArchived,
                        reasonEn = reasonEn,
                        reasonZh = reasonZh,
                    ).copy(isAgain = isAgain),
                    onAction = { setConversationArchived(cascadeId, isArchived = isArchived, known = existing, isAgain = true) },
                )
            }
        }
    }

    public fun archiveConversation(cascadeId: String) {
        setConversationArchived(cascadeId = cascadeId, isArchived = true)
    }

    @Throws(Throwable::class)
    public suspend fun deleteConversationRemote(
        cascadeId: String,
        instanceUuidOverride: String? = null,
    ) {
        if (cascadeId.isBlank()) return
        val existing = conversationSyncStore.state.value.summaries.firstOrNull {
            it.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, cascadeId)
        }
        val resolvedUuid = instanceUuidOverride ?: existing?.originInstanceUuid
        conversationSyncStore.deleteConversation(cascadeId)
        chatStore.removeDraftForCascade(cascadeId)
        chatStore.dismissFailedSend(cascadeId, includingQueued = true)
        if (isVerificationMode) return
        val client = awaitActiveClientIfConnecting() ?: return
        try {
            client.deleteCascade(
                cascadeId = cascadeId,
                instanceUuidOverride = resolvedUuid,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            if (existing != null) {
                conversationSyncStore.upsertSummary(existing)
            }
            throw e
        }
    }

    public fun deleteConversation(cascadeId: String) {
        val existing = conversationSyncStore.state.value.summaries.firstOrNull {
            it.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, cascadeId)
        }
        // Its computer is known only as long as the conversation is in the list.
        val deletion = failedConversationWrite(cascadeId, "delete the conversation", "删除对话")
        conversationSyncStore.deleteConversation(cascadeId)
        chatStore.removeDraftForCascade(cascadeId)
        scope.launch {
            chatStore.dismissFailedSend(cascadeId, includingQueued = true)
        }
        val conn = connectionStore.state.value
        val canDispatch = conn.isConnected || conn.hasPairedBackend || (existing?.isCloud == true && conn.isCloudOnline)
        if (!isVerificationMode && existing != null && canDispatch) {
            scope.launch {
                try {
                    val client = awaitActiveClientIfConnecting() ?: return@launch
                    performLiveCapabilityWrite(
                        client = client,
                        capability = HostCapability.CONVERSATION_ANNOTATIONS,
                        failed = deletion,
                        onUnsupported = ::reportCapabilityError,
                        rollback = { conversationSyncStore.upsertSummary(existing) },
                    ) { rpc ->
                        rpc.deleteCascade(
                            cascadeId = cascadeId,
                            instanceUuidOverride = existing.originInstanceUuid,
                        )
                    }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    reportFailedWrite(deletion, e)
                }
            }
        }
    }

    /**
     * Deletes an automation (local Desktop sidecar or Cloud trigger) and immediately refreshes
     * both automations and conversation summaries so deleted Cloud Trigger conversations are
     * evicted from search/home instead of lingering in cache.
     */
    @Throws(Throwable::class)
    public suspend fun deleteAutomation(automationId: String, originInstanceUuid: String? = null) {
        val target = workspaceStore.state.value.automations.automationOn(originInstanceUuid, automationId)
        val origin = originInstanceUuid ?: target?.originInstanceUuid.orEmpty()
        val rpc = if (isVerificationMode) null else connectionStore.activeClient()
        workspaceStore.deleteAutomation(client = rpc, automationId = automationId, originInstanceUuid = origin)
        if (isVerificationMode || rpc == null) return
        // If `workspaceStore.deleteAutomation` rolled back on RPC failure, skip post-delete sync.
        if (workspaceStore.state.value.automations.automationOn(origin, automationId) != null) return
        val isCloudTrigger = target != null && DirectOnePlatformCodec.isCloudTriggerAutomationId(
            automationId = target.id,
            originInstanceUuid = target.originInstanceUuid,
        )
        if (isCloudTrigger) {
            val linkedCid = target.lastRunCascadeId?.trim().orEmpty()
            if (linkedCid.isNotEmpty()) {
                conversationSyncStore.removeSummary(linkedCid)
            }
        }
        try {
            refreshAutomations(silent = true)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            // Best-effort post-delete automation list refresh
        }
        try {
            refreshWorkspacesAndSummaries(
                hostScope = if (isCloudTrigger) AgentsHostFilterScope.AntigravityCloud else null,
                skipRelayListRefresh = true,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            // Best-effort post-delete conversation list refresh
        }
    }

    private val liveRunTracking = MutableStateFlow(LiveRunTracking())

    /**
     * Returns true when at least one non-archived conversation on a currently reachable host
     * (or any conversation in offline ESDD verification mode) is actively running or awaiting approval.
     */
    public fun hasActiveLiveTasks(): Boolean {
        val summaries = conversationSyncStore.state.value.summaries
        return summaries.any { summary ->
            !summary.isArchived &&
                (isVerificationMode || isHostOnlineForSummary(summary)) &&
                (
                    summary.status == CortexStepStatus.WAITING ||
                        summary.status == CortexStepStatus.BLOCKED ||
                        summary.status == CortexStepStatus.IN_PROGRESS ||
                        summary.status == CortexStepStatus.PENDING
                    )
        }
    }

    internal fun hasActiveCloudLiveTasks(): Boolean {
        val summaries = conversationSyncStore.state.value.summaries
        return summaries.any { summary ->
            !summary.isArchived &&
                summary.isCloud &&
                (isVerificationMode || isHostOnlineForSummary(summary)) &&
                (
                    summary.status == CortexStepStatus.WAITING ||
                        summary.status == CortexStepStatus.BLOCKED ||
                        summary.status == CortexStepStatus.IN_PROGRESS ||
                        summary.status == CortexStepStatus.PENDING
                    )
        }
    }

    /**
     * Returns true when active live tasks require full local+cloud polling at [ConnectionPowerPolicy.activeLiveSyncIntervalSeconds]
     * (Direct LAN, unhealthy summary push stream, or multi-host Cloud Relay exceeding the 2-stream cap).
     * When Cloud Relay has a healthy `JetboxSubscribeToSummaries` push stream covering all reachable local hosts,
     * active local runs receive real-time push deltas without firing heavy 10s `GetAllCascadeTrajectories` snapshots.
     */
    internal fun needsActiveLocalFullSyncPolling(
        isRelay: Boolean,
        streamHealthy: Boolean,
        reachableLocalCount: Int,
    ): Boolean {
        if (!hasActiveLiveTasks()) return false
        if (!isRelay) return true
        return !streamHealthy || reachableLocalCount > 2
    }

    /**
     * Performs a lightweight summary reconciliation for active live progress surfaces
     * (Android `AgentProgressForegroundService` and iOS Dynamic Island background grace window)
     * and returns the refreshed [LiveProgressSnapshot].
     */
    @Throws(Throwable::class)
    public suspend fun refreshActiveLiveProgressIfNeeded(): LiveProgressSnapshot? {
        if (isVerificationMode) return liveProgressSnapshot()
        val conn = connectionStore.state.value
        if (!conn.hasPairedBackend || !conn.isDeviceNetworkReachable || connectionStore.activeClient() == null) {
            return liveProgressSnapshot()
        }
        val activeHost = conn.activeHost
        try {
            if (conn.isConnected && activeHost?.isOnline == true) {
                refreshWorkspacesAndSummaries(skipRelayListRefresh = true)
            } else if (conn.isCloudOnline && !conn.requiresCloudSignIn) {
                refreshWorkspacesAndSummaries(
                    hostScope = AgentsHostFilterScope.AntigravityCloud,
                    skipRelayListRefresh = true,
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            // Best-effort live progress reconciliation; preserve last known snapshot on transient hiccup.
        }
        return liveProgressSnapshot()
    }

    /**
     * Clears the "completed while away" counter once the user returns to the foreground app,
     * keeping currently active runs on reachable hosts tracked so future background transitions stay accurate.
     */
    public fun markLiveTasksAcknowledged() {
        val summaries = conversationSyncStore.state.value.summaries
        val activeNow = summaries.filter {
            !it.isArchived &&
                (isVerificationMode || isHostOnlineForSummary(it)) &&
                (
                    it.status == CortexStepStatus.WAITING ||
                        it.status == CortexStepStatus.BLOCKED ||
                        it.isEffectivelyRunning
                    )
        }.map { it.cascadeId }.toSet()
        val nowMs = currentTimeMillis()
        liveRunTracking.update { it.acknowledge(activeNow, nowMs) }
    }

    public fun liveProgressSnapshot(): LiveProgressSnapshot? {
        val summaries = conversationSyncStore.state.value.summaries
        if (summaries.isEmpty()) return null

        val nonArchived = summaries.filter { !it.isArchived }
        val eligible = if (isVerificationMode) {
            nonArchived
        } else {
            nonArchived.filter { isHostOnlineForSummary(it) }
        }
        val waitingSummaries = eligible.filter {
            it.status == CortexStepStatus.WAITING || it.status == CortexStepStatus.BLOCKED
        }
        val runningSummaries = eligible.filter {
            it.isEffectivelyRunning
        }

        val nowMs = currentTimeMillis()
        val activeNowIds = (waitingSummaries + runningSummaries).map { it.cascadeId }.toSet()
        val summaryById = eligible.associateBy { it.cascadeId }
        val tracking = liveRunTracking.updateAndGet { previous ->
            previous.observe(activeNowIds, nowMs) { finishedId ->
                summaryById[finishedId]?.let { it.status != CortexStepStatus.CANCELLED } == true
            }
        }

        if (!isVerificationMode && eligible.isEmpty()) {
            return null
        }

        val completedCount = tracking.completedWhileAway.count { summaryById.containsKey(it) }
            .let { trackedDone ->
                if (trackedDone > 0) {
                    trackedDone
                } else if (isVerificationMode) {
                    eligible.count {
                        it.isUnread && (it.status == CortexStepStatus.DONE || it.status == CortexStepStatus.UNSPECIFIED)
                    }
                } else {
                    0
                }
            }

        val activeId = chatStore.state.value.activeCascadeId
        val target = if (isVerificationMode) {
            eligible.firstOrNull { it.cascadeId == activeId }
                ?: waitingSummaries.firstOrNull()
                ?: runningSummaries.firstOrNull()
                ?: eligible.firstOrNull()
                ?: summaries.first()
        } else {
            waitingSummaries.firstOrNull { it.cascadeId == activeId }
                ?: waitingSummaries.firstOrNull()
                ?: runningSummaries.firstOrNull { it.cascadeId == activeId }
                ?: runningSummaries.firstOrNull()
                ?: eligible.firstOrNull { it.cascadeId in tracking.completedWhileAway }
                ?: eligible.firstOrNull { it.cascadeId == activeId }
                ?: eligible.firstOrNull()
                ?: summaries.first()
        }

        val steps = chatStore.state.value.stepsByCascadeId[target.cascadeId].orEmpty()
        val waitingStep = steps.lastOrNull { it.status == CortexStepStatus.WAITING || it.status == CortexStepStatus.BLOCKED }
        val taskBoundary = steps.lastOrNull { (it.taskBoundary?.totalCount ?: 0) > 0 }?.taskBoundary
            ?: steps.lastOrNull { it.taskBoundary != null }?.taskBoundary

        val phase = when {
            waitingStep != null || target.status == CortexStepStatus.WAITING || target.status == CortexStepStatus.BLOCKED ->
                LiveProgressPhase.WAITING_APPROVAL
            target.isEffectivelyRunning ->
                LiveProgressPhase.RUNNING
            else ->
                LiveProgressPhase.COMPLETED
        }

        // The card's text and its Deny must be about the same request.
        val shownRequest = waitingStep ?: target.pendingWaitingSteps.lastOrNull { it.isWaitingForUser }
        val shownRequestText = shownRequest?.let { WaitingInteractionPreviewFormatter.formatPreview(it) }

        val hasTaskBoundaryTotal = (taskBoundary?.totalCount ?: 0) > 0
        val hasSummaryDeterminateTotal = target.totalSteps > target.currentStepIndex && target.totalSteps > 0
        val (currentStep, totalSteps) = when {
            hasTaskBoundaryTotal -> {
                val total = taskBoundary!!.totalCount.coerceAtLeast(1)
                val current = taskBoundary.completedCount.coerceIn(0, total)
                current to total
            }
            hasSummaryDeterminateTotal -> {
                target.currentStepIndex.coerceAtLeast(1) to target.totalSteps
            }
            else -> {
                // Open-ended execution: no fixed step total exists; emit `totalSteps = 0`.
                val executed = (if (target.stepCount > 0) target.stepCount else target.currentStepIndex).coerceAtLeast(1)
                executed to 0
            }
        }
        val startedAtMs = tracking.startedAtMs(target.cascadeId)
        val elapsedSeconds = parseElapsedSeconds(taskBoundary?.elapsedLabel).let { parsed ->
            if (parsed > 0) parsed else if (startedAtMs > 0L) ((nowMs - startedAtMs) / 1000L).toInt().coerceAtLeast(1) else 0
        }

        val multiAgentItems = eligible
            .sortedWith(
                compareBy<CascadeSummary> {
                    when {
                        it.status == CortexStepStatus.WAITING || it.status == CortexStepStatus.BLOCKED -> 0
                        it.isEffectivelyRunning -> 1
                        else -> 2
                    }
                }
            )
            .take(4)
            .map { summary ->
                val itemPhase = when {
                    summary.status == CortexStepStatus.WAITING || summary.status == CortexStepStatus.BLOCKED ->
                        LiveProgressPhase.WAITING_APPROVAL
                    summary.isEffectivelyRunning ->
                        LiveProgressPhase.RUNNING
                    else ->
                        LiveProgressPhase.COMPLETED
                }
                val trailing = when (itemPhase) {
                    LiveProgressPhase.WAITING_APPROVAL -> "Approve"
                    LiveProgressPhase.UNREAD -> "New reply"
                    LiveProgressPhase.FAILED -> "Failed"
                    LiveProgressPhase.COMPLETED ->
                        if (summary.totalAdditions == 0 && summary.totalDeletions == 0) {
                            "Done"
                        } else {
                            "+${summary.totalAdditions} -${summary.totalDeletions}"
                        }
                    LiveProgressPhase.RUNNING -> when {
                        summary.isBackgroundWorking -> {
                            val bgCount = summary.effectiveRunningBackgroundTaskCount
                            if (bgCount == 1) "1 task" else "$bgCount tasks"
                        }
                        summary.totalSteps > summary.currentStepIndex && summary.totalSteps > 0 ->
                            "${summary.currentStepIndex}/${summary.totalSteps}"
                        else -> "Running"
                    }
                }
                LiveProgressAgentSummary(
                    id = summary.cascadeId,
                    title = summary.title,
                    subtitle = "${summary.projectSlug} · ${summary.originHostName ?: "Desktop"}",
                    phase = itemPhase,
                    trailingLabel = trailing,
                )
            }

        return LiveProgressSnapshot(
            cascadeId = target.cascadeId,
            cascadeTitle = target.title,
            hostName = target.originHostName ?: connectionStore.state.value.activeHost?.hostname ?: "Desktop",
            workspaceName = target.projectSlug.ifBlank { "workspace" },
            branchName = target.branchName.ifBlank { "main" },
            phase = phase,
            currentStepIndex = currentStep,
            totalSteps = totalSteps,
            activeToolAction = target.statusSubtitle.ifBlank { taskBoundary?.taskStatus ?: target.status.displayBadgeText },
            pendingApprovalCommand = shownRequestText ?: target.pendingInteractionTitle,
            pendingApprovalRequestId = shownRequest?.takeIf { shownRequestText != null }
                ?.let { ApprovalRequestReference.of(it).encoded },
            elapsedSeconds = elapsedSeconds,
            additions = target.totalAdditions,
            deletions = target.totalDeletions,
            multiAgentItems = multiAgentItems,
            runningTaskCount = runningSummaries.size,
            waitingTaskCount = waitingSummaries.size,
            completedTaskCount = completedCount,
            startedAtEpochMs = startedAtMs,
            lastUpdatedAtEpochMs = nowMs,
        )
    }

    public fun projectMatchesHostScope(
        project: ProjectWorkspace,
        hostScope: AgentsHostFilterScope = connectionStore.state.value.selectedHostScope,
    ): Boolean {
        val connState = connectionStore.state.value
        return conversationSyncStore.projectMatchesHostScope(
            project = project,
            hostScope = hostScope,
            knownLocalHosts = connState.knownHosts,
            activeHost = connState.activeHost,
        )
    }

    public fun summaryMatchesHostScope(
        summary: CascadeSummary,
        hostScope: AgentsHostFilterScope = connectionStore.state.value.selectedHostScope,
    ): Boolean {
        val connState = connectionStore.state.value
        return conversationSyncStore.summaryMatchesHostScope(
            summary = summary,
            hostScope = hostScope,
            knownLocalHosts = connState.knownHosts,
            activeHost = connState.activeHost,
        )
    }

    public fun filteredProjects(
        hostScope: AgentsHostFilterScope = connectionStore.state.value.selectedHostScope,
        excludeNoProject: Boolean = true,
    ): List<ProjectWorkspace> {
        val connState = connectionStore.state.value
        val combined = (workspaceStore.state.value.projects + conversationSyncStore.state.value.projects)
            .distinctBy { it.id }
        return combined.filter { project ->
            if (excludeNoProject && project.isNoProject) return@filter false
            conversationSyncStore.projectMatchesHostScope(
                project = project,
                hostScope = hostScope,
                knownLocalHosts = connState.knownHosts,
                activeHost = connState.activeHost,
            )
        }
    }

    public fun filteredSummaries(
        quickFilter: AgentsQuickFilter = AgentsQuickFilter.ALL,
        searchQuery: String = "",
        includeArchived: Boolean = false,
    ): List<CascadeSummary> {
        val connState = connectionStore.state.value
        return conversationSyncStore.filteredSummaries(
            hostScope = connState.selectedHostScope,
            quickFilter = quickFilter,
            searchQuery = searchQuery,
            includeArchived = includeArchived,
            knownLocalHosts = connState.knownHosts,
            activeHost = connState.activeHost,
        )
    }

    public fun parseMarkdown(markdown: String): List<MarkdownBlock> =
        chatStore.parseMarkdown(markdown)

    public fun markPullRequestOpenedExternally(pr: GitHubPullRequestInfo) {
        externallyOpenedPrKeys.update { it + pr.canonicalKey }
    }

    @Throws(Throwable::class)
    public suspend fun checkForAppUpdate(
        currentVersion: String,
        channel: AppDistributionChannel,
        iosAppStoreId: String = "",
        forceRefresh: Boolean = false,
    ): AppUpdateCheckResult = withContext(workDispatcher) {
        if (isVerificationMode) {
            val normalized = SemanticVersionComparator.normalize(currentVersion).ifEmpty { currentVersion.trim() }
            val result = AppUpdateCheckResult(
                status = AppUpdateStatus.UP_TO_DATE,
                currentVersion = normalized,
                latestVersion = normalized,
                releasePageUrl = PocketIonAppMetadata.GITHUB_RELEASES_URL,
                sourceLabel = "GitHub Releases",
            )
            _latestAppUpdateResult.value = result
            return@withContext result
        }
        val result = effectiveAppReleaseUpdateChecker.checkForUpdate(
            currentVersion = currentVersion,
            channel = channel,
            iosAppStoreId = iosAppStoreId,
            forceRefresh = forceRefresh,
        )
        if (result.status != AppUpdateStatus.FAILED) {
            _latestAppUpdateResult.value = result
        }
        result
    }

    @Throws(Throwable::class)
    public suspend fun resolveGitHubPullRequests(
        pullRequests: List<GitHubPullRequestInfo>,
        forceRefresh: Boolean = false,
    ): List<GitHubPullRequestInfo> = withContext(workDispatcher) {
        if (pullRequests.isEmpty()) return@withContext emptyList()
        if (isVerificationMode) {
            return@withContext pullRequests.map { orchestrationStore.state.value.resolvedPullRequest(it) }
        }
        val resolved = effectiveGithubPrStatusClient.resolveAll(
            pullRequests = pullRequests,
            forceRefresh = forceRefresh,
        )
        orchestrationStore.recordResolvedPullRequests(resolved)
        resolved.map { orchestrationStore.state.value.resolvedPullRequest(it) }
    }

    @Throws(Throwable::class)
    public suspend fun refreshConversationOverview(
        cascadeId: String,
        forceRefreshPullRequests: Boolean = true,
    ): ConversationOverviewSnapshot {
        val activeSteps = chatStore.state.value.stepsByCascadeId[cascadeId].orEmpty()
        val extractedFromSteps = extractPullRequestsFromSteps(activeSteps)
        if (!isVerificationMode) {
            val client = connectionStore.activeClient()
            reviewStore.hydrateFromStepsIfEmpty(activeSteps)
            val matchedSummary = conversationSyncStore.state.value.summaries.firstOrNull {
                it.cascadeId == cascadeId ||
                    AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, cascadeId)
            }
            val (artifacts, diffs) = coroutineScope {
                val artifactsDeferred = async {
                    reviewStore.refreshArtifacts(
                        client = client,
                        cascadeId = cascadeId,
                        fallbackSteps = activeSteps,
                    )
                }
                val diffsDeferred = async {
                    reviewStore.refreshTurnDiff(
                        client = client,
                        cascadeId = cascadeId,
                        fallbackSteps = activeSteps,
                        instanceUuidOverride = matchedSummary?.originInstanceUuid,
                        isCloudHint = matchedSummary?.isCloud == true,
                    ).ifEmpty {
                        FilePatchDiff.synthesizeFromSteps(activeSteps)
                    }
                }
                artifactsDeferred.await() to diffsDeferred.await()
            }
            reviewStore.state.value.logLoadFailures()
            // The user has opened another conversation meanwhile: this is about the one before.
            if (!reviewStore.state.value.belongsTo(cascadeId)) return orchestrationStore.state.value.overview
            val allExtractedPrs = collectUniquePullRequests(
                extractedFromSteps,
                extractPullRequestsFromArtifacts(artifacts),
            )
            val snapshot = ConversationOverviewSnapshot(
                goals = emptyList(),
                activeSubagents = emptyList(),
                backgroundTasks = emptyList(),
                linkedPullRequests = allExtractedPrs,
                changedFilesCount = diffs.size,
                totalAdditions = diffs.sumOf { it.additions.coerceAtLeast(0) },
                totalDeletions = diffs.sumOf { it.deletions.coerceAtLeast(0) },
                modifiedFiles = diffs.map { it.filePath },
                artifacts = artifacts,
                documentLinks = emptyList(),
            )
            orchestrationStore.updateLiveOverview(snapshot)
            val allPrs = collectUniquePullRequests(
                orchestrationStore.state.value.overview.linkedPullRequests,
                allExtractedPrs,
            )
            if (allPrs.isNotEmpty()) {
                resolveGitHubPullRequests(allPrs, forceRefresh = forceRefreshPullRequests)
            }
        }
        return orchestrationStore.state.value.overview
    }

    /** The sheet only says that the computer answered with an error. What it said is in the diagnostics. */
    private fun ReviewAndVcsState.logLoadFailures() {
        artifactsLoadFailure?.let {
            connectionStore.recordDiagnosticEvent("Artifacts.failed", "kind=${it.kind} ${it.detail}")
        }
        turnDiffLoadFailure?.let {
            connectionStore.recordDiagnosticEvent("Diff.failed", "kind=${it.kind} ${it.detail}")
        }
    }

    /**
     * Scope key isolating per-turn Changed Files caches by signed-in account and target host/cloud.
     */
    public fun turnChangesScopeKey(cascadeId: String): String {
        val conn = connectionStore.state.value
        val matched = conversationSyncStore.state.value.summaries.firstOrNull {
            it.cascadeId == cascadeId ||
                AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, cascadeId)
        }
        val hostPart = when {
            matched?.isCloud == true -> "cloud"
            !matched?.originInstanceUuid.isNullOrBlank() -> matched!!.originInstanceUuid!!.trim()
            else -> conn.activeHost?.instanceId?.trim()?.ifEmpty { "default" } ?: "default"
        }
        return "${conn.activeAuthUser}|$hostPart"
    }

    /**
     * Returns `true` when the computer hosting [cascadeId] is currently known to be offline.
     */
    public fun isConversationHostKnownOffline(cascadeId: String): Boolean {
        if (isVerificationMode) return false
        val conn = connectionStore.state.value
        if (!conn.isDeviceNetworkReachable) return true
        val matched = conversationSyncStore.state.value.summaries.firstOrNull {
            it.cascadeId == cascadeId ||
                AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, cascadeId)
        }
        if (matched?.isCloud == true) {
            return conn.hasPairedBackend && !conn.isCloudOnline && !conn.isConnected
        }
        val originUuid = matched?.originInstanceUuid?.trim()?.takeIf { it.isNotEmpty() }
        if (originUuid != null) {
            val relayInstance = conn.availableRelayInstances.firstOrNull { it.uuid == originUuid }
            if (relayInstance != null) {
                return relayInstance.status != dev.antigravity.shared.protocol.RelayInstanceStatus.CONNECTED
            }
        }
        return conn.hasPairedBackend && !conn.isConnected
    }

    /**
     * Lazily requests `GetTurnDiff(stats_only = true)` for one ended turn, strictly serialized and
     * cached in [turnChangesStore] (never touches [reviewStore]).
     */
    public fun requestTurnChangesSummary(
        cascadeId: String,
        stepIndex: Int,
        forceRefresh: Boolean = false,
    ) {
        if (isVerificationMode || cascadeId.isBlank() || stepIndex < 0) return
        val scopeKey = turnChangesScopeKey(cascadeId)
        val matched = conversationSyncStore.state.value.summaries.firstOrNull {
            it.cascadeId == cascadeId ||
                AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, cascadeId)
        }
        scope.launch {
            try {
                val client = connectionStore.activeClient() ?: return@launch
                turnChangesStore.fetchSummaryIfNeeded(
                    scopeKey = scopeKey,
                    cascadeId = cascadeId,
                    stepIndex = stepIndex,
                    client = client,
                    instanceUuidOverride = matched?.originInstanceUuid,
                    isCloudHint = matched?.isCloud == true,
                    forceRefresh = forceRefresh,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Handled internally inside TurnChangesStore; never crash background scope.
            }
        }
    }

    /**
     * Opens the turn-scoped Review page for [summary], optionally focused on [focusFileUri].
     *
     * - If the turn's diff is already cached in memory, opens immediately even while offline.
     * - If nothing is cached and the computer is known offline, stays in the conversation,
     *   shows `<Computer> is offline` under the card, turns `Review` into `Retry`, and returns `false`.
     * - Otherwise sets [TurnChangesState.activeReviewScope], starts loading (prioritizing [focusFileUri]
     *   via `file_uris` first, then the rest), and returns `true`.
     */
    public fun openTurnDiffReview(
        summary: TurnChangesSummary,
        focusFileUri: String? = null,
    ): Boolean {
        val scopeKey = turnChangesScopeKey(summary.cascadeId)
        val summaryKey = TurnChangesKey(scopeKey, summary.cascadeId, summary.requestStepIndex)
        val hasCached = turnChangesStore.state.value.hasCachedFullDiff(
            scopeKey = scopeKey,
            cascadeId = summary.cascadeId,
            stepIndex = summary.reviewStepIndex,
        )
        if (!hasCached && isConversationHostKnownOffline(summary.cascadeId)) {
            val compName = conversationComputerName(summary.cascadeId)
                ?.takeIf { it.isNotBlank() }
                ?: UeWords.thisComputer(appLanguage())
            turnChangesStore.showOfflineNotice(summaryKey, compName)
            return false
        }
        val reviewScope = TurnDiffReviewScope(
            cascadeId = summary.cascadeId,
            summary = summary,
            initialFocusFileUri = focusFileUri,
        )
        turnChangesStore.clearOfflineNotices(summary.cascadeId)
        turnChangesStore.setActiveReviewScope(reviewScope)
        if (!isVerificationMode) {
            scope.launch {
                try {
                    loadScopedTurnDiff(scope = reviewScope, forceRefresh = false)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    // Handled internally inside TurnChangesStore; never crash background scope.
                }
            }
        }
        return true
    }

    public fun clearTurnDiffReviewScope() {
        turnChangesStore.setActiveReviewScope(null)
    }

    @Throws(Throwable::class)
    public suspend fun loadScopedTurnDiff(
        scope: TurnDiffReviewScope,
        forceRefresh: Boolean = false,
    ) {
        if (isVerificationMode) return
        val client = connectionStore.activeClient()
        val scopeKey = turnChangesScopeKey(scope.cascadeId)
        val matched = conversationSyncStore.state.value.summaries.firstOrNull {
            it.cascadeId == scope.cascadeId ||
                AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, scope.cascadeId)
        }
        turnChangesStore.loadTurnDiffForReview(
            scopeKey = scopeKey,
            scope = scope,
            client = client,
            instanceUuidOverride = matched?.originInstanceUuid,
            isCloudHint = matched?.isCloud == true,
            forceRefresh = forceRefresh,
        )
    }

    public fun allowTurnChangesRetry(cascadeId: String? = null) {
        val scopeKey = cascadeId?.let { turnChangesScopeKey(it) }
        turnChangesStore.allowRetryAfterReconnectOrReopen(scopeKey = scopeKey, cascadeId = cascadeId)
    }

    /**
     * Starts an implementation plan from either its inline turn card or the Plan Review page.
     *
     * Invariants (`prompts/turn-cards.md`):
     * - Two taps send at most one answer (`tryBeginProceedPlan` atomic guard).
     * - Resolves ONLY a waiting step with `asksOnlyForReview` (and `!isSubagentWaitingStep`).
     *   A command or file permission waiting beside the plan is NEVER approved here.
     * - Falls back to sending `"Approved. Please proceed with the implementation plan."` while
     *   preserving any unsent composer draft when no `asksOnlyForReview` step is pending.
     * - Returns `true` if the proceed action was applied, `false` if skipped as duplicate/no-op.
     */
    @Throws(Throwable::class)
    public suspend fun proceedArtifactPlan(
        cascadeId: String,
        artifactPath: String,
    ): Boolean {
        val targetPath = artifactPath.trim().ifEmpty { "/brain/implementation_plan.md" }
        if (!reviewStore.tryBeginProceedPlan(targetPath)) return false
        val activeSteps = chatState.value.stepsByCascadeId[cascadeId] ?: chatState.value.activeSteps
        val waitingStep = activeSteps.lastOrNull { it.asksOnlyForReview && !it.isSubagentWaitingStep }
        if (isVerificationMode) {
            if (isInteractiveDemoMode && waitingStep != null) {
                answerRequestLocally(
                    cascadeId = cascadeId,
                    stepIndex = waitingStep.stepIndex,
                    approved = true,
                    waitingInteractionKey = waitingStep.waitingInteractionKey,
                )
            }
            reviewStore.proceedPlan(targetPath)
            return true
        }
        val activeSummary = conversationSyncStore.state.value.summaries.firstOrNull {
            it.cascadeId == cascadeId ||
                AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, cascadeId)
        }
        val settingsState = settingsStore.state.value
        try {
            notifyUserTaskDispatched()
            var isApplied = true
            if (cascadeId.isNotBlank() && waitingStep != null) {
                isApplied = try {
                    resolveWaitingInteraction(
                        cascadeId = cascadeId,
                        stepIndex = waitingStep.stepIndex,
                        decision = InteractionDecision.AllowOnce,
                        workspaceUri = activeSummary?.workspaceUri,
                        instanceUuidOverride = activeSummary?.originInstanceUuid,
                        stepOverride = waitingStep,
                        failIfAlreadySettled = true,
                    )
                    true
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    if (!ProtocolCompatibilityEngine.isInteractionInputNotRegisteredError(e)) throw e
                    false
                }
            } else if (cascadeId.isNotBlank()) {
                sendMessage(
                    cascadeId = cascadeId,
                    message = "Approved. Please proceed with the implementation plan.",
                    workspaceUri = activeSummary?.workspaceUri.orEmpty(),
                    modelId = settingsState.selectedModelId,
                    effort = settingsState.selectedEffort,
                    mode = settingsState.selectedMode,
                    agentPersona = settingsState.selectedAgentPersona,
                    isCloud = activeSummary?.isCloud == true,
                    cloudProjectId = activeSummary?.cloudProjectId,
                    instanceUuidOverride = activeSummary?.originInstanceUuid,
                    localProjectId = if (activeSummary?.isCloud == true) null else activeSummary?.localProjectId,
                    preserveDraftInput = true,
                )
            }
            reviewStore.proceedPlan(targetPath)
            return isApplied
        } catch (e: CancellationException) {
            reviewStore.clearProceedingPlan(targetPath)
            throw e
        } catch (t: Throwable) {
            reviewStore.clearProceedingPlan(targetPath)
            throw t
        }
    }

    /**
     * Zero-network L1 projection of any cached Swarm board for [cascadeId].
     */
    @Throws(Throwable::class)
    public suspend fun activateSwarmForConversation(cascadeId: String) {
        if (isVerificationMode) return
        orchestrationStore.activateSwarmForConversation(cascadeId)
    }

    /**
     * Strictly lazy-loaded `/swarm` board refresh backed by `OrchestrationAndSideChannelStore`'s
     * bounded LRU + monotonic-TTL cache and per-`cascadeId` in-flight coalescing.
     *
     * Never called on chat open or message stream ticks — only triggered when the user opens
     * the Swarm UI / Activity sheet Swarm tab or taps Refresh.
     */
    @Throws(Throwable::class)
    public suspend fun refreshSwarmBoard(
        cascadeId: String,
        forceRefresh: Boolean = false,
    ): SwarmBoardPayload? = withContext(workDispatcher) {
        val cleanId = cascadeId.trim()
        if (cleanId.isEmpty()) return@withContext null
        if (isVerificationMode) {
            return@withContext orchestrationStore.state.value.swarmBoard
        }
        val activeSteps = chatStore.state.value.stepsByCascadeId[cleanId].orEmpty()
        val matchedSummary = routingSummary(cleanId)
        val isRunning = matchedSummary?.status == CortexStepStatus.IN_PROGRESS ||
            matchedSummary?.status == CortexStepStatus.PENDING ||
            activeSteps.any { it.status == CortexStepStatus.IN_PROGRESS || it.status == CortexStepStatus.PENDING }
        val brainHints = collectBrainPathHintsForSwarm(cleanId, activeSteps)
        val workspaceUri = matchedSummary?.workspaceUri?.takeIf { it.isNotBlank() }
        val isCloudHint = matchedSummary?.isCloud == true || cleanId in knownCloudCascadeIds.value
        val client = awaitActiveClientIfConnecting()
        if (client == null) {
            val orchestration = orchestrationStore.state.value
            orchestrationStore.recordSwarmBoardFailure(cleanId, connectionStore.state.value.failureWithoutClient)
            return@withContext orchestration.swarmBoard.takeIf { orchestration.swarmBoardCascadeId == cleanId }
        }

        orchestrationStore.refreshSwarmBoard(
            cascadeId = cleanId,
            isConversationRunning = isRunning,
            forceRefresh = forceRefresh,
            protectedCascadeIds = chatStore.protectedHighValueCascadeIds(),
            channel = client.channel,
        ) {
            client.fetchSwarmBoard(
                cascadeId = cleanId,
                isCloudHint = isCloudHint,
                isConversationRunning = isRunning,
                instanceUuidOverride = matchedSummary?.originInstanceUuid,
                workspaceUri = workspaceUri,
                brainPathHints = brainHints,
            )
        }
    }

    private fun collectBrainPathHintsForSwarm(
        cascadeId: String,
        steps: List<CascadeStep>,
    ): List<String> {
        val hints = linkedSetOf<String>()
        for (artifact in reviewStore.state.value.artifacts) {
            if (artifact.artifactPath.contains("/brain/", ignoreCase = true)) {
                hints.add(artifact.artifactPath)
            }
        }
        for (step in steps) {
            step.codeAction?.targetFileUri?.takeIf { it.contains("/brain/", ignoreCase = true) }?.let { hints.add(it) }
            step.viewFile?.fileUri?.takeIf { it.contains("/brain/", ignoreCase = true) }?.let { hints.add(it) }
            step.plannerResponse?.response?.let { prose ->
                val idx = prose.indexOf("/brain/")
                if (idx > 0) {
                    val start = prose.lastIndexOfAny(charArrayOf('(', '"', '\'', ' ', '\n', '`'), startIndex = idx)
                        .let { if (it < 0) 0 else it + 1 }
                    val end = prose.indexOfAny(charArrayOf(')', '"', '\'', ' ', '\n', '`'), startIndex = idx)
                        .let { if (it < 0) prose.length else it }
                    val candidate = prose.substring(start, end).trim()
                    if (candidate.contains("/brain/")) {
                        hints.add(candidate)
                    }
                }
            }
            if (hints.size >= 4) break
        }
        if (hints.isEmpty()) {
            for ((otherId, otherSteps) in chatStore.state.value.stepsByCascadeId) {
                if (otherId == cascadeId) continue
                for (step in otherSteps) {
                    val uri = step.codeAction?.targetFileUri ?: step.viewFile?.fileUri
                    if (uri != null && uri.contains("/brain/", ignoreCase = true)) {
                        hints.add(uri)
                        break
                    }
                }
                if (hints.isNotEmpty()) break
            }
        }
        return hints.toList()
    }

    @Throws(Throwable::class)
    public suspend fun refreshTrackedPullRequestStatuses(forceRefresh: Boolean = false) {
        if (isVerificationMode) return
        val opened = externallyOpenedPrKeys.value
        if (opened.isNotEmpty()) {
            externallyOpenedPrKeys.value = emptySet()
        }
        effectiveGithubPrStatusClient.invalidateMutableEntries(extraKeys = opened)

        val activeCid = chatStore.state.value.activeCascadeId
        val activeSteps = if (activeCid.isNotEmpty()) {
            chatStore.state.value.stepsByCascadeId[activeCid].orEmpty()
        } else {
            emptyList()
        }
        val tracked = collectUniquePullRequests(
            orchestrationStore.state.value.resolvedPullRequests.values.toList(),
            orchestrationStore.state.value.overview.linkedPullRequests,
            extractPullRequestsFromSteps(activeSteps),
            extractPullRequestsFromArtifacts(reviewStore.state.value.artifacts),
        )
        if (tracked.isEmpty()) return
        val candidates = if (forceRefresh) {
            tracked
        } else {
            tracked.filter { pr ->
                val state = pr.normalizedState
                state == "OPEN" || state == "DRAFT" || state == "UNKNOWN" || pr.canonicalKey in opened
            }
        }
        if (candidates.isEmpty()) return
        resolveGitHubPullRequests(candidates, forceRefresh = forceRefresh)
    }

    private fun extractPullRequestsFromSteps(steps: List<CascadeStep>): List<GitHubPullRequestInfo> {
        if (steps.isEmpty()) return emptyList()
        val seen = linkedSetOf<String>()
        val results = mutableListOf<GitHubPullRequestInfo>()
        fun addPr(pr: GitHubPullRequestInfo) {
            if (seen.add(pr.canonicalKey)) {
                results.add(pr)
            }
        }
        for (step in steps) {
            val prose = step.plannerResponse?.response.orEmpty()
            if (prose.isNotBlank()) {
                for (pr in AntigravityMarkdownParser.extractGitHubPRLinks(prose)) {
                    addPr(pr)
                }
            }
            val bookmark = step.codeAction?.parsedUrlArtifact
            if (bookmark != null) {
                for (pr in AntigravityMarkdownParser.extractGitHubPRLinks(bookmark.url)) {
                    val seededTitle = bookmark.title.trim().takeIf { it.isNotEmpty() && !UrlArtifactBookmark.isValidHttpUrl(it) }
                    addPr(if (seededTitle != null) pr.copy(title = seededTitle) else pr)
                }
            }
        }
        return results
    }

    private fun extractPullRequestsFromArtifacts(artifacts: List<ArtifactSnapshot>): List<GitHubPullRequestInfo> {
        if (artifacts.isEmpty()) return emptyList()
        val seen = linkedSetOf<String>()
        val results = mutableListOf<GitHubPullRequestInfo>()
        for (artifact in artifacts) {
            if (artifact.kind != ArtifactKind.URL_BOOKMARK || !artifact.isUserVisibleArtifact) continue
            val bookmark = UrlArtifactBookmark.parse(
                content = artifact.content,
                artifactPath = artifact.artifactPath,
                fallbackTitleOverride = artifact.title,
            ) ?: continue
            for (pr in AntigravityMarkdownParser.extractGitHubPRLinks(bookmark.url)) {
                if (seen.add(pr.canonicalKey)) {
                    val seededTitle = bookmark.title.trim().takeIf { it.isNotEmpty() && !UrlArtifactBookmark.isValidHttpUrl(it) }
                    results.add(if (seededTitle != null) pr.copy(title = seededTitle) else pr)
                }
            }
        }
        return results
    }

    private fun collectUniquePullRequests(vararg lists: List<GitHubPullRequestInfo>): List<GitHubPullRequestInfo> {
        val seen = linkedSetOf<String>()
        val out = mutableListOf<GitHubPullRequestInfo>()
        for (list in lists) {
            for (pr in list) {
                if (seen.add(pr.canonicalKey)) {
                    out.add(pr)
                }
            }
        }
        return out
    }

    public fun onBackground() {
        chatStore.flushPendingDraftPersistence()
        isAppInForegroundState.value = false
        lastBackgroundedAtMs = currentTimeMillis()
        val activeStreamTarget = liveChatStreamCascadeId
            ?.takeIf { it.isNotBlank() && liveChatStreamJob?.isActive == true }
            ?.let { Triple(it, liveChatStreamIsCloud, liveChatStreamInstanceUuidOverride) }
        val activeChatIdToFlush = chatStore.state.value.activeCascadeId
            .takeIf { it.isNotBlank() && !isOptimisticLocalDraftId(it) }
        val activeStepsToFlush = activeChatIdToFlush?.let {
            chatStore.state.value.stepsByCascadeId[it]?.takeIf { s -> s.isNotEmpty() }
        }
        if (activeChatIdToFlush != null && activeStepsToFlush != null && !isVerificationMode) {
            val summaryTs = conversationSyncStore.state.value.summaries
                .firstOrNull { it.cascadeId == activeChatIdToFlush }?.updatedAtEpochMs ?: currentTimeMillis()
            scope.launch {
                try {
                    chatStore.flushPendingCoalescedStepDiskWrites()
                    chatStore.persistLiveStepsSnapshot(
                        cascadeId = activeChatIdToFlush,
                        steps = activeStepsToFlush,
                        summaryUpdatedAtEpochMs = summaryTs,
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    // Best-effort background step cache flush.
                }
            }
        } else if (!isVerificationMode) {
            scope.launch {
                try {
                    chatStore.flushPendingCoalescedStepDiskWrites()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                }
            }
        }
        stopForegroundConnectivityLoop()
        stopConversationPreload()
        historyPagingEngine.cancelAllSpeculativePrefetches(reason = "app_backgrounded")
        // Not an app-side stop: a resume that is still running has to bring this stream back.
        closeLiveChatStream()
        cancelInFlightEarlierHistoryPages(cascadeId = null)
        cancelPeerSummaryRefreshJobs()
        suspendedLiveChatTarget = activeStreamTarget
        conversationSyncStore.stopSummarySubscriptionStream()
        connectionStore.activeSummaryStreamTargetHostId = null
        val bgHostId = (connectionStore.state.value.selectedHostScope as? AgentsHostFilterScope.LocalHost)?.id
            ?.takeIf { it.isNotBlank() }
            ?: connectionStore.state.value.activeHost?.instanceId?.takeIf { it.isNotBlank() && it != "unpaired" }
        if (bgHostId != null) {
            approvalSyncCoordinator.markHostCatchUpDebt(bgHostId, reason = "app-background")
        }
        connectionStore.onBackground()
        chatStore.clearLoadingState()
    }

    @Throws(Throwable::class)
    public suspend fun onForeground() {
        onForeground(requireStrongVerify = false, triggerLabel = LaunchResumeTrigger.FOREGROUND_RESUME.label)
    }

    @Throws(Throwable::class)
    public suspend fun onForeground(
        requireStrongVerify: Boolean = false,
        triggerLabel: String = LaunchResumeTrigger.FOREGROUND_RESUME.label,
    ) {
        isAppInForegroundState.value = true
        val wasSuspended = connectionStore.state.value.isNetworkingSuspended
        connectionStore.onForeground()
        val requestedStrength = if (requireStrongVerify) 2 else 1
        withContext(workDispatcher) {
            // Coalesce compatible concurrent foreground recoveries (e.g. cold-start prewarm + onStart
            // or deep-link + scene activation). Weak recovery never satisfies a stronger caller.
            var shouldRunStrongUpgrade = false
            val existingToAwait = foregroundRecoveryMutex.withLock {
                val active = inFlightForegroundRecoveryDeferred
                if (active != null && active.isActive) {
                    if (requestedStrength > inFlightForegroundRecoveryStrength) {
                        shouldRunStrongUpgrade = true
                    }
                    active
                } else {
                    val created = scope.async(workDispatcher) {
                        onForegroundInternal(
                            wasSuspended = wasSuspended,
                            requireStrongVerify = requireStrongVerify,
                            triggerLabel = triggerLabel,
                        )
                    }
                    inFlightForegroundRecoveryDeferred = created
                    inFlightForegroundRecoveryStrength = requestedStrength
                    created
                }
            }
            try {
                existingToAwait.await()
            } finally {
                foregroundRecoveryMutex.withLock {
                    if (inFlightForegroundRecoveryDeferred === existingToAwait) {
                        inFlightForegroundRecoveryDeferred = null
                        inFlightForegroundRecoveryStrength = 0
                    }
                }
            }
            if (shouldRunStrongUpgrade) {
                onForeground(requireStrongVerify = true, triggerLabel = triggerLabel)
            }
        }
    }

    private suspend fun onForegroundInternal(
        wasSuspended: Boolean = true,
        requireStrongVerify: Boolean = false,
        triggerLabel: String = LaunchResumeTrigger.FOREGROUND_RESUME.label,
    ) {
        val backgroundedAt = lastBackgroundedAtMs
        lastBackgroundedAtMs = null
        val backgroundElapsedMs = backgroundedAt?.let { (currentTimeMillis() - it).coerceAtLeast(0L) } ?: Long.MAX_VALUE
        markLiveTasksAcknowledged()
        if (isVerificationMode) return

        // If a cold-start `restoreSavedSession` is already running in-flight, share it instead of
        // spawning a parallel handshake on `MainActivity.onStart()`.
        val inFlightRestore = restoreCoalesceMutex.withLock { inFlightRestoreDeferred?.takeIf { it.isActive } }
        if (inFlightRestore != null) {
            runCatching { inFlightRestore.await() }
            return
        }

        val conn = connectionStore.state.value
        val client = connectionStore.activeClient()
        val host = conn.activeHost
        val isBriefOnlineResume = !requireStrongVerify &&
            backgroundElapsedMs < briefBackgroundResumeWindowMs &&
            conn.isConnected &&
            host?.isOnline == true &&
            conn.isDeviceNetworkReachable

        val effectiveTrigger = if (isBriefOnlineResume && !wasSuspended) {
            LaunchResumeTrigger.BRIEF_ACTIVE.label
        } else {
            triggerLabel
        }
        val cacheState = if (conversationSyncStore.state.value.summaries.isNotEmpty() || conn.knownHosts.isNotEmpty()) {
            "hit"
        } else {
            "miss"
        }
        beginLaunchOrResumeSession(
            triggerLabel = effectiveTrigger,
            targetHostId = host?.instanceId,
            cacheState = cacheState,
        )
        if (cacheState == "hit") {
            markLaunchResumeMilestone(LaunchResumeTimeline.STAGE_FIRST_CONTENT)
        }
        if (client != null) {
            connectionStore.launchResumeTimeline.recordClientReady(
                origin = "reused",
                connectGeneration = conn.connectGeneration,
            )
        }

        if (client != null && conn.isDeviceNetworkReachable) {
            // A connection may have died while the app was away. Find out now, not on the user's next tap.
            scope.launch { client.warmTransport() }
        }

        if (backgroundElapsedMs >= 15_000L) {
            chatStore.markAllFreshnessStaleForRevalidation()
        }
        try {
            hydratePersistedDeliveryState()
        } catch (c: CancellationException) {
            throw c
        } catch (_: Throwable) {
            // Non-fatal delivery state hydration on foreground resume.
        }

        val openedPrs = externallyOpenedPrKeys.value
        if (openedPrs.isNotEmpty()) {
            externallyOpenedPrKeys.value = emptySet()
        }
        effectiveGithubPrStatusClient.invalidateMutableEntries(extraKeys = openedPrs)
        scope.launch {
            try {
                refreshTrackedPullRequestStatuses(forceRefresh = openedPrs.isNotEmpty())
            } catch (c: CancellationException) {
                throw c
            } catch (_: Throwable) {
                // Non-fatal background refresh of GitHub PR pills.
            }
        }

        val foregroundCascadeId = chatStore.state.value.activeCascadeId
            .ifBlank { suspendedLiveChatTarget?.first.orEmpty() }
        val shouldShowForegroundSync = foregroundCascadeId.isNotBlank() &&
            !isOptimisticLocalDraftId(foregroundCascadeId) &&
            conn.hasPairedBackend &&
            conn.isDeviceNetworkReachable
        if (shouldShowForegroundSync) {
            chatStore.setSyncingLatestSteps(foregroundCascadeId, true)
        }

        val nowForegroundMs = currentTimeMillis()
        try {
            // Never unconditionally tear down a healthy connection pool based solely on background
            // duration or `wasSuspended`! Keep the existing client and verify target reachability
            // first; reset only the affected pool if a genuine transport error occurs.
            if (client != null && conn.hasPairedBackend && conn.isDeviceNetworkReachable) {
                if (wasSuspended) {
                    // Defer speculative background preloads briefly while foreground verification &
                    // active chat catch-up settle.
                    recoveryPreloadQuietUntilMs = maxOf(
                        recoveryPreloadQuietUntilMs,
                        nowForegroundMs + kotlin.random.Random.nextLong(2_000L, 4_000L),
                    )
                }
                scheduleProactiveCloudRenewalIfStale()
            }

            if (!enableForegroundHeartbeatLoop) {
                if (client != null && host != null && conn.isConnected) {
                    if (!conversationSyncStore.hasActiveSummaryStream()) {
                        startManagedSummaryStream(client, host)
                    }
                    scheduleBoundedRunningApprovalCatchUp(reason = CatchUpReason.FOREGROUND_RECOVERY)
                    if (activeForegroundSyncCount.value == 0) {
                        resyncActiveConversationAfterRecovery(forceLiveStreamRestart = wasSuspended || !conversationSyncStore.state.value.isStreamHealthy)
                    }
                    scope.launch(workDispatcher) {
                        try {
                            replayPendingOutbox()
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Throwable) {
                        }
                    }
                    if (connectionStore.shouldAdmitHostRequest(host.instanceId, isInteractiveOrEssential = false)) {
                        scheduleConversationPreload()
                    }
                } else if (client != null && host != null && conn.isCloudOnline) {
                    if (activeForegroundSyncCount.value == 0) {
                        resyncActiveConversationAfterRecovery(forceLiveStreamRestart = wasSuspended)
                    }
                    scope.launch(workDispatcher) {
                        try {
                            replayPendingOutbox()
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Throwable) {
                        }
                    }
                }
                return
            }

            if (!conn.hasPairedBackend || conn.isConnecting) {
                return
            }

            if (client == null) {
                val awaitingCloudSignIn = conn.requiresCloudSignIn &&
                    (host == null || host.channel == RemoteConnectionChannel.CLOUD_RELAY)
                if (conn.isDeviceNetworkReachable && !awaitingCloudSignIn) {
                    try {
                        restoreSavedSessionCoalesced(startSummaryStream = true)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Throwable) {
                        startForegroundConnectivityLoopIfNeeded()
                    }
                }
                return
            }

            if (!conn.isDeviceNetworkReachable) {
                return
            }

            // Brief healthy active return (never suspended, live stream healthy, fresh target evidence):
            // reuse existing healthy client & stream without re-handshaking or refreshing all resources.
            val streamHealthy = conversationSyncStore.state.value.isStreamHealthy
            if (isBriefOnlineResume && !wasSuspended && streamHealthy && host != null) {
                connectionStore.launchResumeTimeline.recordTargetVerified(
                    source = "fresh_evidence",
                    targetHostId = host.instanceId,
                    evidenceAgeMs = if (lastBackendActivityAtMs > 0L) (nowForegroundMs - lastBackendActivityAtMs).coerceAtLeast(0L) else null,
                    connectedLatencySource = "fresh_evidence",
                    connectGeneration = conn.connectGeneration,
                )
                connectionStore.launchResumeTimeline.recordOnlinePublished(
                    connectedLatencySource = "fresh_evidence",
                    targetHostId = host.instanceId,
                    connectGeneration = conn.connectGeneration,
                )
                if (foregroundCascadeId.isNotBlank() && !isOptimisticLocalDraftId(foregroundCascadeId)) {
                    resyncActiveConversationAfterRecovery(forceLiveStreamRestart = false)
                }
                startForegroundConnectivityLoopIfNeeded()
                return
            }

            val allowCrossHost = conn.selectedHostScope !is AgentsHostFilterScope.LocalHost
            val isRelayHost = host?.channel == RemoteConnectionChannel.CLOUD_RELAY
            val shouldDeferForegroundOffline = isRelayHost && conn.isConnected && host?.isOnline == true
            val foregroundBudget = OperationDeadlineBudget(
                kind = if (requireStrongVerify) {
                    OperationDeadlineKind.USER_MANUAL_RECONNECT
                } else {
                    OperationDeadlineKind.FOREGROUND_LIGHTWEIGHT_VERIFY
                },
            )
            var probe = try {
                probeHostReachabilityInternal(
                    allowCrossHostFallback = allowCrossHost,
                    verifyEndToEnd = requireStrongVerify || wasSuspended || !isBriefOnlineResume,
                    deferOfflineTransition = shouldDeferForegroundOffline,
                    deadlineBudget = foregroundBudget,
                    prioritizeSelectedTargetOnly = true,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                // Only reset the unary pool when an actual transport/socket error occurred and budget remains.
                val (cat, _) = OperationDiagnosticTrace.classifyThrowable(e)
                if (cat == DiagnosticFailureCategory.TRANSPORT_ERROR && foregroundBudget.remainingMs() >= 1_500L) {
                    client.resetTransportConnectionPool(
                        reason = "foreground-transport-error",
                        force = false,
                        includeStreaming = false,
                        includeUnary = true,
                    )
                    try {
                        probeHostReachabilityInternal(
                            allowCrossHostFallback = allowCrossHost,
                            verifyEndToEnd = true,
                            deferOfflineTransition = shouldDeferForegroundOffline,
                            deadlineBudget = foregroundBudget,
                            prioritizeSelectedTargetOnly = true,
                        )
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (_: Throwable) {
                        null
                    }
                } else {
                    null
                }
            }
            if (probe != null && !probe.isSelectedHostOnline && shouldDeferForegroundOffline &&
                foregroundBudget.remainingMs() > softOfflineConfirmDelayMs + 800L
            ) {
                if (softOfflineConfirmDelayMs > 0L) {
                    delay(softOfflineConfirmDelayMs)
                }
                val confirmConn = connectionStore.state.value
                if (!confirmConn.isNetworkingSuspended && confirmConn.isDeviceNetworkReachable) {
                    probe = try {
                        probeHostReachabilityInternal(
                            allowCrossHostFallback = allowCrossHost,
                            verifyEndToEnd = false,
                            deferOfflineTransition = false,
                            deadlineBudget = foregroundBudget,
                            prioritizeSelectedTargetOnly = true,
                        )
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Throwable) {
                        probe
                    }
                    if (probe?.isSelectedHostOnline == true) {
                        connectionStore.recordDiagnosticEvent(
                            code = "soft-offline-absorbed",
                            detail = "Transient foreground-resume DISCONNECTED blip absorbed on recheck",
                        )
                    }
                }
            }

            val updatedConn = connectionStore.state.value
            val activeHost = updatedConn.activeHost
            if (probe?.isSelectedHostOnline == true && activeHost != null && activeHost.isOnline) {
                startManagedSummaryStream(client, activeHost)
                scheduleBoundedRunningApprovalCatchUp(reason = CatchUpReason.FOREGROUND_RECOVERY)
                // P0-4: Prioritize current open chat catch-up BEFORE full workspace/summary sync or outbox replay!
                if (foregroundCascadeId.isNotBlank() && !isOptimisticLocalDraftId(foregroundCascadeId)) {
                    resyncActiveConversationAfterRecovery(forceLiveStreamRestart = wasSuspended || !conversationSyncStore.state.value.isStreamHealthy)
                }
                val shouldSkipRedundantFullSync = isBriefOnlineResume &&
                    !conversationSyncStore.state.value.hasIncompleteSummarySync &&
                    lastFullSyncAtMs > 0L &&
                    (currentTimeMillis() - lastFullSyncAtMs) < briefResumeSkipFullSyncMs &&
                    !probe.relayTopologyChanged
                if (!shouldSkipRedundantFullSync) {
                    val hasCachedSummariesAndStream = conversationSyncStore.state.value.summaries.isNotEmpty() &&
                        conversationSyncStore.hasActiveSummaryStream()
                    if (hasCachedSummariesAndStream) {
                        // Live summary stream already delivers incremental deltas in ~500ms;
                        // reconcile full workspace/summary catalog off the blocking foreground path.
                        scope.launch(workDispatcher) {
                            try {
                                refreshWorkspacesAndSummaries(skipRelayListRefresh = true)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Throwable) {
                                // Keep live connection state; periodic loop will reconcile.
                            }
                        }
                    } else {
                        try {
                            refreshWorkspacesAndSummaries(skipRelayListRefresh = true)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Throwable) {
                            // Keep live connection state; periodic loop will reconcile.
                        }
                    }
                }
                // Replay pending outbox off the critical path so it never blocks home/chat interactivity.
                scope.launch(workDispatcher) {
                    try {
                        replayPendingOutbox()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Throwable) {
                        // Best-effort outbox replay on foreground resume.
                    }
                }
                if (connectionStore.shouldAdmitHostRequest(activeHost.instanceId, isInteractiveOrEssential = false)) {
                    scheduleConversationPreload()
                    scheduleQuietBackgroundAutomationsRefresh()
                }
                scheduleBoundedRunningApprovalCatchUp(reason = CatchUpReason.FOREGROUND_RECOVERY)
            } else if (probe?.isCloudReachable == true) {
                conversationSyncStore.stopSummarySubscriptionStream()
                if (foregroundCascadeId.isNotBlank() && !isOptimisticLocalDraftId(foregroundCascadeId)) {
                    resyncActiveConversationAfterRecovery(forceLiveStreamRestart = wasSuspended)
                }
                try {
                    refreshWorkspacesAndSummaries(
                        hostScope = AgentsHostFilterScope.AntigravityCloud,
                        skipRelayListRefresh = true,
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    // Keep Cloud online state; periodic loop will reconcile.
                }
                scope.launch(workDispatcher) {
                    try {
                        replayPendingOutbox()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Throwable) {
                        // Best-effort Cloud outbox replay on foreground resume.
                    }
                }
            } else {
                conversationSyncStore.stopSummarySubscriptionStream()
            }
            startForegroundConnectivityLoopIfNeeded()
        } finally {
            if (shouldShowForegroundSync && !connectionStore.state.value.isConnecting) {
                chatStore.setSyncingLatestSteps(foregroundCascadeId, false)
            }
        }
    }

    private suspend fun resyncActiveConversationAfterRecovery(forceLiveStreamRestart: Boolean) {
        if (enableForegroundHeartbeatLoop) {
            pendingChecks.value.keys.forEach { scheduleApprovalCheck(it, ApprovalCheckTrigger.HOST_RECOVERED) }
        }
        val suspended = suspendedLiveChatTarget
        val streamEpochAtStart = liveChatStreamEpoch.value
        val streamedCidAtStart = activeLiveChatStreamCascadeId
        val viewedCidAtStart = chatStore.state.value.activeCascadeId
        val activeCid = viewedCidAtStart.ifBlank { suspended?.first.orEmpty() }
        if (activeCid.isBlank()) {
            suspendedLiveChatTarget = null
            return
        }
        if (isOptimisticLocalDraftId(activeCid)) {
            chatStore.clearLoadingState(activeCid)
            suspendedLiveChatTarget = null
            return
        }
        val summary = conversationSyncStore.state.value.summaries.firstOrNull {
            it.cascadeId == activeCid || AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, activeCid)
        }
        val resolvedIsCloud = (suspended?.takeIf { it.first == activeCid }?.second == true) ||
            isSummaryCloudRuntime(activeCid, summary)
        val rawTargetUuid = summary?.originInstanceUuid ?: suspended?.takeIf { it.first == activeCid }?.third
        val targetUuid = resolveLiveRelayTargetUuid(
            rawUuid = rawTargetUuid,
            hintHostName = summary?.originHostName,
            conn = connectionStore.state.value,
        )
        try {
            // Same read as `refreshLatestSteps`, but it must not select the chat again: the user may
            // have opened another one since it was picked above.
            val synced = syncStepsInternal(
                cascadeId = activeCid,
                knownStepCount = summary?.stepCount ?: 0,
                isCloud = resolvedIsCloud,
                instanceUuidOverride = targetUuid,
                forceRefresh = false,
                bypassIdleCache = true,
                preferTailOnly = true,
                showLatestSyncIndicator = true,
                selectAsActive = viewedCidAtStart.isBlank(),
            )
            if (synced.isNotEmpty()) {
                markLaunchResumeMilestone(LaunchResumeTimeline.STAGE_CHAT_FIRST_CONTENT, targetUuid)
                markLaunchResumeMilestone(LaunchResumeTimeline.STAGE_LATEST_READY, targetUuid)
                val derivedRun = derivedTerminalRunStatus(synced)
                val syncedWaitings = CascadeStep.activeMainWaitingSteps(synced)
                _liveChatUpdates.tryEmit(
                    AgentStateLiveUpdate(
                        cascadeId = activeCid,
                        steps = synced,
                        totalLength = CascadeStep.coveredStepExtent(synced),
                        runStatus = derivedRun,
                        isSnapshotComplete = true,
                        pendingWaitingSteps = syncedWaitings,
                        hasWaitingStepsUpdate = true,
                    )
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            // Handled within chatStore state
        }
        // The read above can take seconds. There is one live stream, so restarting it for a chat the
        // user has left would take it from the chat they are looking at now. A changed epoch means the app
        // started or stopped the stream meanwhile, for example because the user went back to Home.
        if (liveChatStreamEpoch.value != streamEpochAtStart ||
            hasMovedToAnotherChat(from = activeCid, streamedCidAtStart = streamedCidAtStart)
        ) {
            if (suspendedLiveChatTarget === suspended) suspendedLiveChatTarget = null
            return
        }
        val shouldRestartLiveStream = forceLiveStreamRestart &&
            (suspended?.first == activeCid || liveChatStreamCascadeId == activeCid || activeCid.isNotBlank())
        if (shouldRestartLiveStream) {
            startLiveChatStreamInternal(
                cascadeId = activeCid,
                isCloud = resolvedIsCloud,
                instanceUuidOverride = targetUuid,
                forceRestart = true,
            )
        } else {
            suspendedLiveChatTarget = null
        }
    }

    /** `true` when another chat (or none) is viewed now, or a stream that was not running before is on another chat. */
    private fun hasMovedToAnotherChat(from: String, streamedCidAtStart: String?): Boolean {
        val viewedCid = chatStore.state.value.activeCascadeId
        if (!AntigravityCloudDetector.matchesCascadeIdentifier(viewedCid, from)) return true
        val streamedCid = activeLiveChatStreamCascadeId ?: return false
        return streamedCid != streamedCidAtStart &&
            !AntigravityCloudDetector.matchesCascadeIdentifier(streamedCid, from)
    }

    @Throws(Throwable::class)
    public suspend fun disconnectAndClearCredentials() {
        withContext(workDispatcher) {
            disconnectAndClearCredentialsInternal()
        }
    }

    private suspend fun disconnectAndClearCredentialsInternal() {
        pendingChecks.value = emptyMap()
        checkProgress.value = emptyMap()
        checkRounds.value = emptyMap()
        hostReconnectSupervisor.stopAll()
        isVerificationMode = false
        hostSwitchGeneration += 1L
        lastRelayTopologyProbeAtMs = 0L
        relayTopologyEpoch.update { it + 1L }
        outboxReplayLoop.cancel()
        cancelAllUnsentTombstoneAutoDismissJobs()
        cloudTriggerOAuthPollJob?.cancel()
        cloudTriggerOAuthPollJob = null
        val activePostConnect = postConnectSyncJob
        postConnectSyncJob = null
        activePostConnect?.cancelAndJoin()
        val activeBackfill = cloudBackfillJob
        cloudBackfillJob = null
        activeBackfill?.cancelAndJoin()
        val activeHostSwitch = hostSwitchJob
        hostSwitchJob = null
        activeHostSwitch?.cancelAndJoin()
        backgroundProjectIndexJobsByHostKey.value.values.forEach { it.cancel() }
        backgroundProjectIndexJobsByHostKey.value = emptyMap()
        auxiliaryMetadataJobByHostKey.value.values.forEach { it.cancel() }
        auxiliaryMetadataJobByHostKey.value = emptyMap()
        slashRefreshFlights.value.forEach { it.result.cancelAndJoin() }
        cachedSlashCommandsByHostId.value = emptyMap()
        slashCatalogByScopeKey.value = emptyMap()
        skillInventoryCache.clear()
        resetSlashMenuState()
        cachedPermissionsByHostId.value = emptyMap()
        deviceSwitchTelemetry.clear()
        stopForegroundConnectivityLoop()
        stopConversationPreload()
        historyPagingEngine.cancelAllSpeculativePrefetches(reason = "disconnected")
        stopLiveChatStream()
        cancelInFlightEarlierHistoryPages(cascadeId = null)
        cancelPeerSummaryRefreshJobs()
        val activePreloads = preloadMutex.withLock {
            preloadQueue.clear()
            preloadAttemptedAtMs.clear()
            unreadablePreloadCascadeIds.clear()
            unreadablePreloadHostGeneration = hostSwitchGeneration
            val snapshot = activePreloadJobsByCascadeId.values.toList()
            activePreloadJobsByCascadeId.clear()
            snapshot
        }
        for (job in activePreloads) {
            job.cancel()
        }
        optimisticSendActiveUntilMsByCascadeId.value = emptyMap()
        knownCloudCascadeIds.value = emptySet()
        conversationSyncStore.clear()
        clearViewedSyncTrackers()
        chatStore.clear(clearPersistedDrafts = true)
        cancelAllUnsentTombstoneAutoDismissJobs()
        heldForEditServerQueueIdsByCascadeId.value = emptyMap()
        pendingDeletedServerQueueIds.value = emptySet()
        pendingDeletedClientQueueIds.value = emptySet()
        inFlightServerQueueIds.value = emptySet()
        orchestrationStore.clearAllUnsentTombstones()
        orchestrationStore.clearSwarmCache()
        workspaceStore.clearPersistedSelectedProjects()
        dismissCapabilityError()
        settingsStore.resetModelCatalogForSignOut()
        settingsStore.resetCustomizations()
        workspaceStore.resetCloudTriggerAuthState()
        workspaceStore.resetAutomationReadStatus()
        stopPeriodicRepoBranchRefresh()
        workspaceStore.resetRepoBranchesCache()
        connectionStore.disconnectAndClearCredentials()
    }

    @Throws(Throwable::class)
    public suspend fun close() {
        quietApprovalWatch.cancelAndJoin()
        hostSwitchGeneration += 1L
        clearStreamingIdleGrace()
        outboxReplayLoop.cancel()
        cancelAllUnsentTombstoneAutoDismissJobs()
        cloudTriggerOAuthPollJob?.cancel()
        cloudTriggerOAuthPollJob = null
        stopPeriodicRepoBranchRefresh()
        postConnectSyncJob?.cancel()
        postConnectSyncJob = null
        cloudBackfillJob?.cancel()
        cloudBackfillJob = null
        hostSwitchJob?.cancel()
        hostSwitchJob = null
        chatStore.closeDraftPersistence()
        stopForegroundConnectivityLoop()
        stopConversationPreload()
        historyPagingEngine.close()
        stopLiveChatStream()
        cancelInFlightEarlierHistoryPages(cascadeId = null)
        cancelPeerSummaryRefreshJobs()
        conversationSyncStore.stopSummarySubscriptionStream()
        connectionStore.close()
        conversationListRecoveryJob.cancel()
        scope.cancel()
    }

    internal suspend fun awaitBackgroundSyncJobsForTesting() {
        while (
            cloudBackfillJob?.isActive == true ||
            postConnectSyncJob?.isActive == true ||
            hostSwitchJob?.isActive == true
        ) {
            cloudBackfillJob?.join()
            postConnectSyncJob?.join()
            hostSwitchJob?.join()
        }
    }

    @Throws(Throwable::class)
    public suspend fun refreshModelCatalog(
        forceRefresh: Boolean = false,
        preferCloudOverride: Boolean? = null,
        userInitiated: Boolean = false,
    ): LiveModelCatalogResult? =
        withContext(workDispatcher) {
            val conn = connectionStore.state.value
            if (isVerificationMode && !conn.hasPairedBackend) {
                return@withContext null
            }
            val canQueryCloudDirect = conn.activeHost?.channel == RemoteConnectionChannel.CLOUD_RELAY &&
                conn.isDeviceNetworkReachable &&
                conn.isCloudOnline &&
                !conn.requiresCloudSignIn
            if (!forceRefresh &&
                !userInitiated &&
                conn.activeHost?.channel == RemoteConnectionChannel.CLOUD_RELAY &&
                !conn.isConnected &&
                !conn.hasAnyOnlineLocalHost &&
                !canQueryCloudDirect
            ) {
                return@withContext null
            }
            val preferCloud = preferCloudOverride
                ?: (conn.selectedHostScope is AgentsHostFilterScope.AntigravityCloud || conn.isCloudOnlyOnline)
            val client = connectionStore.activeClient() ?: return@withContext null
            val scopeKey = buildModelCatalogScopeKey(conn, preferCloud)
            settingsStore.refreshModelCatalog(
                client = client,
                forceRefresh = forceRefresh,
                preferCloud = preferCloud,
                userInitiated = userInitiated,
                scopeKey = scopeKey,
            )
        }

    private fun buildModelCatalogScopeKey(conn: ConnectionState, preferCloud: Boolean): String {
        val account = conn.activeAuthUser.trim().ifEmpty { "default" }
        val hostPart = if (preferCloud) {
            "cloud"
        } else {
            conn.activeHost?.instanceId?.trim()?.ifEmpty { "default" } ?: "default"
        }
        return "$account|$hostPart"
    }

    /**
     * Resolves the effective permission preset for a conversation (or new-conversation draft),
     * combining per-conversation overrides (`annotations.permissionPreset` / in-memory draft) with
     * the synced global `This Computer` / `Remote` preset.
     */
    public fun effectivePermissionPresetFor(
        cascadeId: String?,
        isRemote: Boolean,
    ): AgentPermissionPreset {
        val cid = cascadeId?.trim().orEmpty()
        val summaryOverride = if (cid.isNotEmpty()) {
            conversationSyncStore.state.value.summaries.firstOrNull {
                it.cascadeId == cid || AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, cid)
            }?.permissionPreset
        } else {
            null
        }
        return settingsStore.state.value.effectivePermissionPresetFor(
            cascadeId = cid.ifEmpty { null },
            isRemote = isRemote,
            summaryOverride = summaryOverride,
        )
    }

    private fun resolveTargetOnlineDesktopForPermissions(
        instanceUuidOverride: String? = null,
    ): Pair<String?, String?>? {
        val conn = connectionStore.state.value
        val activeHost = conn.activeHost ?: return null
        if (activeHost.channel != RemoteConnectionChannel.CLOUD_RELAY) {
            return if (conn.isConnected || activeHost.isOnline) {
                (instanceUuidOverride ?: activeHost.instanceId.takeIf { it.isNotBlank() && it != "unpaired" }) to activeHost.hostname
            } else {
                null
            }
        }
        val reachable = conn.availableRelayInstances.filter { it.status.isReachable }
        if (!instanceUuidOverride.isNullOrBlank()) {
            val matched = reachable.firstOrNull { it.uuid == instanceUuidOverride }
            if (matched != null) return matched.uuid to matched.name
        }
        val scopedLocal = conn.selectedHostScope as? AgentsHostFilterScope.LocalHost
        if (scopedLocal != null) {
            val matched = reachable.firstOrNull {
                it.uuid == scopedLocal.id || it.name == scopedLocal.name || it.sameHostFamily(scopedLocal.name)
            }
            if (matched != null) return matched.uuid to matched.name
            if (activeHost.isOnline && activeHost.instanceId == scopedLocal.id) {
                return activeHost.instanceId to activeHost.hostname
            }
            return null
        }
        val activeMatch = reachable.firstOrNull { it.uuid == activeHost.instanceId }
            ?: reachable.firstOrNull()
        if (activeMatch != null) return activeMatch.uuid to activeMatch.name
        if (conn.isConnected && activeHost.isOnline && activeHost.instanceId.isNotBlank() && activeHost.instanceId != "unpaired") {
            return activeHost.instanceId to activeHost.hostname
        }
        return null
    }

    /**
     * Fetches synced global `This Computer` (`JetboxReadUserConfig` / `JetboxSubscribeToState`) and
     * `Remote` (`GetPermissionSettings`) permission presets from the paired Desktop host.
     */
    @Throws(Throwable::class)
    public suspend fun refreshPermissionSettings(
        instanceUuidOverride: String? = null,
    ): SyncedPermissionSettingsSnapshot? = withContext(workDispatcher) {
        refreshPermissionSettingsInternal(instanceUuidOverride = instanceUuidOverride)
    }

    private suspend fun refreshPermissionSettingsInternal(
        instanceUuidOverride: String? = null,
    ): SyncedPermissionSettingsSnapshot? {
        val conn = connectionStore.state.value
        if (isVerificationMode && !conn.hasPairedBackend) {
            return null
        }
        val target = resolveTargetOnlineDesktopForPermissions(instanceUuidOverride)
        if (target == null) {
            settingsStore.markPermissionsHostDisconnected()
            return null
        }
        val client = connectionStore.activeClient() ?: run {
            settingsStore.markPermissionsHostDisconnected()
            return null
        }
        val capturedGen = hostSwitchGeneration
        val cacheHostId = target.first?.takeIf { it.isNotBlank() }
            ?: connectionStore.state.value.activeHost?.instanceId?.takeIf { it.isNotBlank() }
        val snapshot = settingsStore.refreshPermissionSettingsFromHostInternal(
            client = client,
            instanceUuidOverride = target.first,
            originHostName = target.second,
            onAccepted = { acceptedSnapshot ->
                if (cacheHostId != null) {
                    cachedPermissionsByHostId.update { it + (cacheHostId to acceptedSnapshot) }
                }
            },
        )
        if (hostSwitchGeneration != capturedGen) {
            restoreOrIsolatePerHostMetadata(connectionStore.state.value.selectedHostScope)
        }
        return snapshot
    }

    /**
     * Updates the global `This Computer` (`isRemote = false`) or `Remote` (`isRemote = true`)
     * permission preset and syncs it to the paired Desktop host (`JetboxWriteState` / `UpdatePermissionSettings`).
     */
    @Throws(Throwable::class)
    public suspend fun updateGlobalPermissionPreset(
        preset: AgentPermissionPreset,
        isRemote: Boolean,
        instanceUuidOverride: String? = null,
    ): PermissionPresetWriteResult = withContext(workDispatcher) {
        val conn = connectionStore.state.value
        val isLiveMode = !isVerificationMode && (conn.hasPairedBackend || conn.isConnected)
        val target = if (isLiveMode) resolveTargetOnlineDesktopForPermissions(instanceUuidOverride) else null
        val client = if (isLiveMode) connectionStore.activeClient() else null
        val cacheHostId = target?.first?.takeIf { it.isNotBlank() }
            ?: instanceUuidOverride?.takeIf { it.isNotBlank() }
            ?: conn.activeHost?.instanceId?.takeIf { it.isNotBlank() }
        settingsStore.updateGlobalPermissionPresetInternal(
            client = client,
            preset = preset,
            isRemote = isRemote,
            instanceUuidOverride = target?.first ?: instanceUuidOverride,
            isHostOnline = target != null,
            isLiveMode = isLiveMode,
            hostName = (conn.knownHosts + listOfNotNull(conn.activeHost))
                .firstOrNull { it.instanceId == cacheHostId && !it.instanceId.startsWith("cloud-") }?.hostname,
            onCommitted = { current ->
                if (cacheHostId != null) {
                    cachedPermissionsByHostId.update { prev ->
                        val existing = prev[cacheHostId]
                        val updated = SyncedPermissionSettingsSnapshot(
                            localPreset = if (!isRemote) {
                                current.localPermissionPreset
                            } else {
                                existing?.localPreset ?: current.localPermissionPreset
                            },
                            remotePreset = if (isRemote) {
                                current.remotePermissionPreset
                            } else {
                                existing?.remotePreset ?: current.remotePermissionPreset
                            },
                            localSyncedFromHost = (!isRemote && isLiveMode) ||
                                (existing?.localSyncedFromHost == true) ||
                                current.localPermissionSyncedFromHost,
                            remoteSyncedFromHost = (isRemote && isLiveMode) ||
                                (existing?.remoteSyncedFromHost == true) ||
                                current.remotePermissionSyncedFromHost,
                            hostInstanceId = cacheHostId,
                            hostName = target?.second?.takeIf { it.isNotBlank() }
                                ?: existing?.hostName
                                ?: current.syncedPermissionHostName,
                        )
                        prev + (cacheHostId to updated)
                    }
                }
            },
        )
    }

    /**
     * Updates the per-conversation (or draft) permission preset without mutating global Settings.
     * Existing conversations write `UpdateConversationAnnotations(annotations.permissionPreset)` with rollback on error.
     */
    @Throws(Throwable::class)
    public suspend fun updateConversationPermissionPreset(
        cascadeId: String?,
        preset: AgentPermissionPreset,
        isRemote: Boolean,
        instanceUuidOverride: String? = null,
    ): PermissionPresetWriteResult = withContext(workDispatcher) {
        val conn = connectionStore.state.value
        val isLiveMode = !isVerificationMode && (conn.hasPairedBackend || conn.isConnected)
        val cid = cascadeId?.trim().orEmpty()
        val summary = if (cid.isNotEmpty()) {
            conversationSyncStore.state.value.summaries.firstOrNull {
                it.cascadeId == cid || AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, cid)
            }
        } else {
            null
        }
        val client = if (isLiveMode) connectionStore.activeClient() else null
        settingsStore.updateConversationPermissionPreset(
            client = client,
            cascadeId = cid.ifEmpty { null },
            preset = preset,
            isRemote = isRemote,
            instanceUuidOverride = instanceUuidOverride ?: summary?.originInstanceUuid,
            isLiveMode = isLiveMode,
            hostName = conversationComputerName(cid),
            onOptimisticApply = { targetCid, overridePreset ->
                conversationSyncStore.setPermissionPreset(targetCid, overridePreset)
            },
        )
    }

    /**
     * Fetches remote customizations/plugins directly via KMP RPC (used by iOS `KmpCoreEngineAdapter`
     * and Android `refreshCustomizations`).
     */
    @Throws(Throwable::class)
    public suspend fun fetchCustomizationsCatalog(
        workspaceUris: List<String> = emptyList(),
        instanceUuidOverride: String? = null,
        skillRead: SkillRead = SkillRead.OPENED,
        onPartialCatalog: ((CustomizationsCatalog) -> Unit)? = null,
    ): CustomizationsCatalog = withContext(workDispatcher) {
        val client = connectionStore.activeClient()
            ?: throw AntigravityRpcError.HttpError(503, "No connected Antigravity Desktop host.")
        client.fetchCustomizationsCatalog(
            workspaceUris = workspaceUris,
            instanceUuidOverride = instanceUuidOverride,
            skillRead = skillRead,
            onPartialCatalog = onPartialCatalog,
        )
    }

    /**
     * Fetches Cloud Remote Plugins directly via KMP Direct OnePlatform RPC (`ListPlugins` + `ListInstalledPlugins`).
     */
    @Throws(Throwable::class)
    public suspend fun fetchCloudCustomizationsCatalog(): CustomizationsCatalog = withContext(workDispatcher) {
        val client = connectionStore.activeClient()
            ?: throw AntigravityRpcError.HttpError(503, "No connected Antigravity Cloud session.")
        client.fetchCloudCustomizationsCatalog()
    }

    private sealed interface CustomizationsDesktopTarget {
        data class Cloud(
            val hostName: String = "Cloud",
        ) : CustomizationsDesktopTarget

        data class Online(
            val instanceUuid: String?,
            val hostName: String,
        ) : CustomizationsDesktopTarget

        data class Connecting(
            val hostName: String?,
        ) : CustomizationsDesktopTarget

        data class Offline(
            val hostName: String?,
            val message: String,
            val canProbe: Boolean = true,
        ) : CustomizationsDesktopTarget
    }

    private fun resolveCustomizationsDesktopTarget(
        conn: ConnectionState,
        client: AntigravityKmpRpcClient?,
        explicitInstanceUuid: String?,
    ): CustomizationsDesktopTarget {
        val isCloudScope = explicitInstanceUuid == null && conn.selectedHostScope == AgentsHostFilterScope.AntigravityCloud
        if (!conn.hasPairedBackend) {
            return CustomizationsDesktopTarget.Offline(
                hostName = if (isCloudScope) "Cloud" else null,
                message = if (isCloudScope) PluginWords.cloudRequiresSignIn(appLanguage()) else PluginWords.notPaired(appLanguage()),
                canProbe = false,
            )
        }
        if (!conn.isDeviceNetworkReachable) {
            return CustomizationsDesktopTarget.Offline(
                hostName = if (isCloudScope) "Cloud" else null,
                message = PluginWords.noInternet(appLanguage()),
                canProbe = false,
            )
        }
        val activeChannel = client?.channel ?: conn.activeHost?.channel
        if (activeChannel == RemoteConnectionChannel.CLOUD_RELAY && conn.requiresCloudSignIn) {
            return CustomizationsDesktopTarget.Offline(
                hostName = if (isCloudScope) "Cloud" else null,
                message = PluginWords.signInExpired(appLanguage()),
                canProbe = false,
            )
        }
        if (isCloudScope) {
            if (activeChannel != RemoteConnectionChannel.CLOUD_RELAY) {
                return CustomizationsDesktopTarget.Offline(
                    hostName = "Cloud",
                    message = PluginWords.cloudRequiresSignIn(appLanguage()),
                    canProbe = false,
                )
            }
            if (client == null) {
                return if (conn.isConnecting) {
                    CustomizationsDesktopTarget.Connecting(hostName = "Cloud")
                } else {
                    CustomizationsDesktopTarget.Offline(
                        hostName = "Cloud",
                        message = PluginWords.cloudRequiresSignIn(appLanguage()),
                        canProbe = true,
                    )
                }
            }
            if (conn.isConnecting && !conn.isConnected) {
                return CustomizationsDesktopTarget.Connecting(hostName = "Cloud")
            }
            return CustomizationsDesktopTarget.Cloud(hostName = "Cloud")
        }
        if (client == null) {
            if (conn.isConnecting) {
                return CustomizationsDesktopTarget.Connecting(
                    hostName = conn.activeHost?.hostname?.takeIf { it.isNotBlank() },
                )
            }
            return CustomizationsDesktopTarget.Offline(
                hostName = conn.activeHost?.hostname?.takeIf { it.isNotBlank() },
                message = PluginWords.notPaired(appLanguage()),
                canProbe = true,
            )
        }

        val fallbackHostName = conn.activeHost?.hostname?.takeIf { it.isNotBlank() } ?: client.host.hostname
        if (conn.isConnecting && !conn.isConnected) {
            val activeIsSyntheticCloud = conn.activeHost?.instanceId?.startsWith("cloud-") == true
            val selectedScope = conn.selectedHostScope
            val pendingHostName = when {
                explicitInstanceUuid != null ->
                    conn.availableRelayInstances.firstOrNull { it.uuid == explicitInstanceUuid }?.name?.takeIf { it.isNotBlank() }
                        ?: conn.knownHosts.firstOrNull { it.instanceId == explicitInstanceUuid }?.hostname?.takeIf { it.isNotBlank() }
                        ?: fallbackHostName
                selectedScope is AgentsHostFilterScope.LocalHost ->
                    conn.availableRelayInstances.firstOrNull { it.uuid == selectedScope.id }?.name?.takeIf { it.isNotBlank() }
                        ?: selectedScope.name.takeIf { it.isNotBlank() }
                        ?: fallbackHostName
                activeIsSyntheticCloud -> null
                else -> fallbackHostName
            }
            return CustomizationsDesktopTarget.Connecting(hostName = pendingHostName)
        }
        if (activeChannel != RemoteConnectionChannel.CLOUD_RELAY) {
            if (conn.isConnected && (conn.activeHost?.isOnline != false)) {
                return CustomizationsDesktopTarget.Online(
                    instanceUuid = explicitInstanceUuid,
                    hostName = fallbackHostName,
                )
            }
            if (conn.isConnecting) {
                return CustomizationsDesktopTarget.Connecting(hostName = fallbackHostName)
            }
            return CustomizationsDesktopTarget.Offline(
                hostName = fallbackHostName,
                message = PluginWords.computerOffline(appLanguage()),
                canProbe = true,
            )
        }

        val allInstances = conn.availableRelayInstances
        val activeIsSyntheticCloud = conn.activeHost?.instanceId?.startsWith("cloud-") == true

        if (explicitInstanceUuid != null) {
            val matchedById = allInstances.firstOrNull { it.uuid == explicitInstanceUuid }
            val knownHostName = matchedById?.name?.takeIf { it.isNotBlank() }
                ?: conn.knownHosts.firstOrNull { it.instanceId == explicitInstanceUuid }?.hostname?.takeIf { it.isNotBlank() }
                ?: fallbackHostName
            val reachable = conn.resolveReachableRelayInstance(explicitInstanceUuid, knownHostName)
            if (reachable != null) {
                return CustomizationsDesktopTarget.Online(
                    instanceUuid = reachable.uuid,
                    hostName = reachable.name.ifBlank { knownHostName },
                )
            }
            if (allInstances.isEmpty() && conn.isLocalHostOnline(explicitInstanceUuid, knownHostName)) {
                return CustomizationsDesktopTarget.Online(
                    instanceUuid = explicitInstanceUuid,
                    hostName = knownHostName,
                )
            }
            if (conn.isConnecting) {
                return CustomizationsDesktopTarget.Connecting(hostName = knownHostName)
            }
            return CustomizationsDesktopTarget.Offline(
                hostName = knownHostName,
                message = PluginWords.computerOffline(appLanguage()),
                canProbe = true,
            )
        }

        return when (val scope = conn.selectedHostScope) {
            is AgentsHostFilterScope.LocalHost -> {
                val matchedById = allInstances.firstOrNull { it.uuid == scope.id }
                val displayName = matchedById?.name?.takeIf { it.isNotBlank() } ?: scope.name
                val reachable = conn.resolveReachableRelayInstance(scope.id, displayName)
                if (reachable != null) {
                    CustomizationsDesktopTarget.Online(
                        instanceUuid = reachable.uuid,
                        hostName = reachable.name.ifBlank { displayName },
                    )
                } else if (allInstances.isEmpty() && conn.isLocalHostOnline(scope.id, displayName) && !activeIsSyntheticCloud) {
                    CustomizationsDesktopTarget.Online(
                        instanceUuid = scope.id,
                        hostName = displayName,
                    )
                } else if (conn.isConnecting) {
                    CustomizationsDesktopTarget.Connecting(hostName = displayName)
                } else {
                    CustomizationsDesktopTarget.Offline(
                        hostName = displayName,
                        message = PluginWords.computerOffline(appLanguage()),
                        canProbe = true,
                    )
                }
            }
            else -> {
                val preferredReachable = conn.resolveReachableRelayInstance(
                    instanceId = conn.activeHost?.instanceId?.takeIf { !activeIsSyntheticCloud },
                    hostname = conn.activeHost?.hostname?.takeIf { !activeIsSyntheticCloud },
                ) ?: allInstances.firstOrNull { it.status.isReachable }
                if (preferredReachable != null) {
                    CustomizationsDesktopTarget.Online(
                        instanceUuid = preferredReachable.uuid,
                        hostName = preferredReachable.name.ifBlank { fallbackHostName },
                    )
                } else if (conn.hasAnyOnlineLocalHost && !activeIsSyntheticCloud) {
                    val onlineHost = conn.activeHost?.takeIf {
                        it.isOnline && it.instanceId != "unpaired" && !it.instanceId.startsWith("cloud-")
                    } ?: conn.knownHosts.firstOrNull {
                        it.isOnline && it.instanceId != "unpaired" &&
                            it.instanceId != "antigravity-cloud" && !it.instanceId.startsWith("cloud-")
                    }
                    CustomizationsDesktopTarget.Online(
                        instanceUuid = onlineHost?.instanceId?.takeIf { it.isNotBlank() },
                        hostName = onlineHost?.hostname?.takeIf { it.isNotBlank() } ?: fallbackHostName,
                    )
                } else if (conn.isConnecting) {
                    CustomizationsDesktopTarget.Connecting(
                        hostName = if (activeIsSyntheticCloud) null else fallbackHostName,
                    )
                } else {
                    CustomizationsDesktopTarget.Offline(
                        hostName = null,
                        message = PluginWords.noComputerOnline(appLanguage()),
                        canProbe = true,
                    )
                }
            }
        }
    }

    /**
     * Resolves the target Desktop host (or Cloud when `selectedHostScope == AntigravityCloud`)
     * and loads real remote installed plugins / custom agents for either global Customizations
     * (`workspaceUri == null`) or a single project (`workspaceUri != null`).
     *
     * When `probeIfOffline` is `true` (e.g. user tapped Retry / Refresh), probes live host reachability
     * before giving up with a disconnected card so stale cached host status cannot block plugin loading.
     */
    @Throws(Throwable::class)
    public suspend fun refreshCustomizations(
        workspaceUri: String? = null,
        instanceUuidOverride: String? = null,
        isCloudProject: Boolean = false,
        probeIfOffline: Boolean = false,
        skillRead: SkillRead = if (probeIfOffline) SkillRead.REFRESH else SkillRead.OPENED,
    ): CustomizationsCatalog {
        val cleanedUri = workspaceUri?.trim()?.takeIf { it.isNotEmpty() }
        val scopeKey = if (cleanedUri == null) "global" else "project:$cleanedUri"

        if (isVerificationMode && !connectionStore.state.value.hasPairedBackend) {
            return settingsStore.state.value.customizations
        }

        if (isCloudProject || (cleanedUri != null && AntigravityCloudDetector.isCloudWorkspaceUri(cleanedUri))) {
            settingsStore.setCustomizationsDisconnected(
                scopeKey = scopeKey,
                hostName = "Cloud",
                message = PluginWords.cloudProject(appLanguage()),
            )
            return CustomizationsCatalog.empty
        }

        val explicitInstanceUuid = instanceUuidOverride?.trim()?.takeIf { it.isNotEmpty() }
        var conn = connectionStore.state.value
        var client = connectionStore.activeClient()
        var target = resolveCustomizationsDesktopTarget(conn, client, explicitInstanceUuid)

        if (target is CustomizationsDesktopTarget.Offline && target.canProbe && probeIfOffline) {
            settingsStore.setCustomizationsLoading(
                scopeKey = scopeKey,
                hostName = target.hostName,
            )
            try {
                if (client == null) {
                    reconnectNow()
                } else {
                    val allowCrossHost = explicitInstanceUuid == null &&
                        conn.selectedHostScope !is AgentsHostFilterScope.LocalHost &&
                        conn.selectedHostScope != AgentsHostFilterScope.AntigravityCloud
                    probeHostReachability(
                        allowCrossHostFallback = allowCrossHost,
                        verifyEndToEnd = true,
                    )
                }
            } catch (c: CancellationException) {
                throw c
            } catch (_: Throwable) {
                // Fall through to re-evaluate live state after probe failure.
            }
            conn = connectionStore.state.value
            client = connectionStore.activeClient()
            target = resolveCustomizationsDesktopTarget(conn, client, explicitInstanceUuid)
        }

        when (val resolved = target) {
            is CustomizationsDesktopTarget.Cloud -> {
                if (skillRead == SkillRead.SAVED_ONLY) {
                    return settingsStore.state.value.customizations
                }
                val activeClient = client ?: run {
                    settingsStore.setCustomizationsDisconnected(
                        scopeKey = scopeKey,
                        hostName = resolved.hostName,
                        message = PluginWords.cloudRequiresSignIn(appLanguage()),
                    )
                    return CustomizationsCatalog.empty
                }
                return settingsStore.refreshCloudCustomizations(
                    client = activeClient,
                    scopeKey = scopeKey,
                    hostName = resolved.hostName,
                )
            }
            is CustomizationsDesktopTarget.Connecting -> {
                val existingSettings = settingsStore.state.value
                val alreadySettledDisconnected = !probeIfOffline &&
                    existingSettings.customizationsLoadPhase == CustomizationsLoadPhase.DISCONNECTED &&
                    existingSettings.customizationsScopeKey == scopeKey
                if (alreadySettledDisconnected) {
                    return existingSettings.customizations
                }
                settingsStore.setCustomizationsLoading(
                    scopeKey = scopeKey,
                    hostName = resolved.hostName,
                )
                return settingsStore.state.value.customizations
            }
            is CustomizationsDesktopTarget.Offline -> {
                settingsStore.setCustomizationsDisconnected(
                    scopeKey = scopeKey,
                    hostName = resolved.hostName,
                    message = resolved.message,
                )
                return CustomizationsCatalog.empty
            }
            is CustomizationsDesktopTarget.Online -> {
                val activeClient = client ?: run {
                    settingsStore.setCustomizationsDisconnected(
                        scopeKey = scopeKey,
                        hostName = resolved.hostName,
                        message = PluginWords.notPaired(appLanguage()),
                    )
                    return CustomizationsCatalog.empty
                }
                val workspaceUris = cleanedUri?.let { listOf(it) } ?: emptyList()
                return settingsStore.refreshCustomizations(
                    client = activeClient,
                    workspaceUris = workspaceUris,
                    scopeKey = scopeKey,
                    hostName = resolved.hostName,
                    instanceUuidOverride = resolved.instanceUuid,
                    skillRead = skillRead,
                )
            }
        }
    }

    @Throws(Throwable::class)
    public suspend fun togglePlugin(
        pluginId: String,
        isEnabled: Boolean,
        instanceUuidOverride: String? = null,
    ) {
        val rpc = if (isVerificationMode) null else connectionStore.activeClient()
        settingsStore.togglePlugin(
            client = rpc,
            pluginId = pluginId,
            isEnabled = isEnabled,
            instanceUuidOverride = instanceUuidOverride,
        )
    }

    @Throws(Throwable::class)
    public suspend fun refreshUserProfile(): String? {
        val conn = connectionStore.state.value
        if (isVerificationMode && !conn.hasPairedBackend) {
            return conn.userDisplayName
        }
        if (conn.activeHost?.channel == RemoteConnectionChannel.CLOUD_RELAY &&
            !conn.isConnected &&
            !conn.hasAnyOnlineLocalHost
        ) {
            return conn.userDisplayName
        }
        val client = connectionStore.activeClient() ?: return conn.userDisplayName
        val profile = client.fetchUserProfile()
        if (profile?.displayName != null) {
            connectionStore.setUserDisplayName(profile.displayName, persist = !isVerificationMode)
        }
        connectionStore.publishReportedHostVersion(client)
        return connectionStore.state.value.userDisplayName
    }

    @Throws(Throwable::class)
    public suspend fun revealProjectInFinder(projectId: String): Boolean {
        val project = (workspaceStore.state.value.projects + conversationSyncStore.state.value.projects)
            .firstOrNull { it.id == projectId || it.name == projectId }
            ?: return false
        if (project.runtime == ProjectRuntimeTarget.CLOUD ||
            project.isNoProject ||
            project.workspaceUri.isBlank()
        ) {
            return false
        }
        val client = connectionStore.activeClient() ?: return false
        client.openWorkspaceInFinder(project.workspaceUri)
        return true
    }

    private fun startManagedSummaryStream(
        client: AntigravityKmpRpcClient,
        host: RemoteHostInstance,
        forceRestart: Boolean = false,
    ): Boolean {
        val relayTargets: List<Pair<String, String>> = if (host.channel == RemoteConnectionChannel.CLOUD_RELAY) {
            val conn = connectionStore.state.value
            val reachable = conn.availableRelayInstances.filter { it.status.isReachable }
            when (val scope = conn.selectedHostScope) {
                AgentsHostFilterScope.AntigravityCloud -> {
                    conversationSyncStore.stopSummarySubscriptionStream()
                    return false
                }
                is AgentsHostFilterScope.LocalHost -> {
                    val exact = reachable.firstOrNull {
                        it.uuid == scope.id || it.name == scope.name || it.sameHostFamily(scope.name)
                    }
                    when {
                        exact != null -> listOf(exact.uuid to exact.name)
                        scope.id.isNotBlank() && scope.id != "unpaired" ->
                            listOf(scope.id to scope.name.ifBlank { host.hostname })
                        host.isOnline && host.instanceId.isNotBlank() && host.instanceId != "unpaired" ->
                            listOf(host.instanceId to host.hostname)
                        else -> emptyList()
                    }
                }
                else -> {
                    if (reachable.isNotEmpty()) {
                        reachable
                            .sortedWith(
                                compareByDescending<RelayInstanceInfo> { it.uuid == host.instanceId }
                                    .thenBy { it.uuid }
                            )
                            .take(2)
                            .map { it.uuid to it.name }
                    } else if (host.isOnline && host.instanceId.isNotBlank() && host.instanceId != "unpaired") {
                        listOf(host.instanceId to host.hostname)
                    } else {
                        emptyList()
                    }
                }
            }
        } else {
            emptyList()
        }
        connectionStore.activeSummaryStreamTargetHostId = relayTargets.firstOrNull()?.first
            ?: if (host.channel == RemoteConnectionChannel.DIRECT_HOST) host.instanceId.takeIf { it.isNotBlank() } else null
        return conversationSyncStore.startSummarySubscriptionStream(
            client = client,
            host = host,
            relayTargets = relayTargets,
            onStreamActivity = {
                lastBackendActivityAtMs = currentTimeMillis()
            },
            onTargetStreamActivity = { targetUuid ->
                val liveTarget = targetUuid?.takeIf { it.isNotBlank() } ?: host.instanceId
                if (liveTarget.isNotBlank() &&
                    liveTarget != "unpaired" &&
                    !connectionStore.state.value.isLocalHostOnline(liveTarget, null)
                ) {
                    connectionStore.markInstanceOnline(instanceUuid = liveTarget)
                }
            },
            onStreamError = { err ->
                handleSummaryStreamError(err)
            },
            onShortPollingFallbackChanged = { degraded ->
                if (degraded) {
                    connectionStore.recordDiagnosticEvent(
                        code = "stream-fallback-http-poll",
                        detail = "Summary push stream degraded; using unary HTTP short-polling fallback",
                    )
                    startForegroundConnectivityLoopIfNeeded()
                } else {
                    connectionStore.recordDiagnosticEvent(
                        code = "stream-recovered",
                        detail = "Summary push stream recovered from HTTP short-polling fallback",
                    )
                }
            },
            onStreamReconnected = { targetUuid ->
                triggerActiveConversationSilentCatchUp(
                    reason = "stream-reconnect",
                    targetUuid = targetUuid,
                )
                scheduleBoundedRunningApprovalCatchUp(
                    reason = CatchUpReason.STREAM_RECONNECT,
                    targetHostId = targetUuid,
                )
            },
            forceRestart = forceRestart,
        )
    }

    @kotlin.concurrent.Volatile
    private var lastStreamReconnectCatchUpAtMs: Long = 0L

    private fun triggerActiveConversationSilentCatchUp(
        reason: String,
        targetUuid: String?,
    ) {
        if (isVerificationMode) return
        val conn = connectionStore.state.value
        if (conn.isNetworkingSuspended || !conn.isDeviceNetworkReachable || !conn.isConnected) return
        val activeId = chatStore.state.value.activeCascadeId.trim()
        if (activeId.isEmpty() || activeId.startsWith("cas-")) return
        if (activeId in chatStore.state.value.inFlightForegroundSyncCascadeIds) return
        val summary = conversationSyncStore.state.value.summaries.firstOrNull { it.cascadeId == activeId }
        if (targetUuid != null && summary?.originInstanceUuid != null && summary.originInstanceUuid != targetUuid) {
            return
        }
        val nowMs = currentTimeMillis()
        if ((nowMs - lastStreamReconnectCatchUpAtMs) < 3_000L) return
        lastStreamReconnectCatchUpAtMs = nowMs
        connectionStore.recordDiagnosticEvent(
            code = "stream-reconnect-catchup",
            detail = "Silent delta catch-up for active conversation after $reason",
        )
        scope.launch {
            try {
                syncStepsInternal(
                    cascadeId = activeId,
                    knownStepCount = summary?.stepCount ?: 0,
                    isCloud = summary?.isCloud ?: false,
                    instanceUuidOverride = summary?.originInstanceUuid ?: targetUuid,
                    forceRefresh = false,
                    bypassIdleCache = true,
                    preferTailOnly = true,
                    showLatestSyncIndicator = false,
                    selectAsActive = false,
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                // Silent best-effort catch-up must never flash an error banner.
            }
        }
    }

    private fun handleSummaryStreamError(error: Throwable) {
        if (isVerificationMode) return
        if (!ConnectionDomainStore.isBackendOfflineError(error)) return
        val conn = connectionStore.state.value
        if (conn.isNetworkingSuspended || !conn.isDeviceNetworkReachable || !conn.hasPairedBackend) return
        val nowMs = currentTimeMillis()
        if ((nowMs - lastStreamErrorProbeAtMs) < 5_000L) return
        lastStreamErrorProbeAtMs = nowMs

        connectionStore.recordDiagnosticEvent(
            code = "stream-drop",
            detail = error.message ?: error::class.simpleName ?: "summary stream error",
        )

        val generation = hostSwitchGeneration
        streamErrorProbeJob?.cancel()
        streamErrorProbeJob = scope.launch {
            try {
                val isAuthError = error is AntigravityRpcError.Unauthorized
                if (!isAuthError && streamErrorDebounceMs > 0L) {
                    // Always settle briefly (including on INSTANCE_NOT_REGISTERED / tunnel drops) so
                    // Desktop's ~1.2-1.5s WebChannel drain/reconnect cycle does not flash red Offline.
                    delay(streamErrorDebounceMs)
                    if (!isActive || hostSwitchGeneration != generation) return@launch
                    val refreshedConn = connectionStore.state.value
                    if (refreshedConn.isNetworkingSuspended || !refreshedConn.isDeviceNetworkReachable) return@launch
                    // If the push stream already reconnected, live backend traffic arrived, a local send
                    // is currently in flight on the tunnel, or the stream already degraded cleanly into
                    // HTTP short-polling fallback, skip the competing probe so sends never flap offline.
                    val syncSnapshot = conversationSyncStore.state.value
                    if (lastBackendActivityAtMs > nowMs ||
                        activeLocalSendCount.value > 0 ||
                        syncSnapshot.isStreamHealthy ||
                        syncSnapshot.isUsingShortPollingFallback
                    ) {
                        return@launch
                    }
                }
                val currentConn = connectionStore.state.value
                val allowCrossHost = currentConn.selectedHostScope !is AgentsHostFilterScope.LocalHost
                val isRelay = currentConn.activeHost?.channel == RemoteConnectionChannel.CLOUD_RELAY
                val isUnregistered = ProtocolCompatibilityEngine.isInstanceNotRegisteredError(error)
                // On explicit INSTANCE_NOT_REGISTERED, verify end-to-end (which already absorbs
                // 1-shot WebChannel reconnects); on passive transport/timeout stream drops, use
                // lightweight ListInstances so degraded cellular streaming stays ONLINE for unary
                // HTTP short-polling fallback.
                val shouldDeferOffline = !isAuthError && isRelay
                var probe = probeHostReachabilityInternal(
                    allowCrossHostFallback = allowCrossHost,
                    verifyEndToEnd = isUnregistered,
                    deferOfflineTransition = shouldDeferOffline,
                )
                if (hostSwitchGeneration != generation) return@launch
                if (!probe.isSelectedHostOnline && shouldDeferOffline) {
                    // Progressive 2-stage confirmation (~7.5s + probe RTTs ≈ 9s) so Desktop's
                    // 5-7s Cloud Relay WebChannel reconnects are absorbed silently without
                    // flashing Offline, locking the composer, or tearing down streams.
                    val stage1DelayMs = softOfflineConfirmDelayMs
                    if (stage1DelayMs > 0L) {
                        delay(stage1DelayMs)
                    }
                    if (!isActive || hostSwitchGeneration != generation) return@launch
                    val stage1Conn = connectionStore.state.value
                    if (stage1Conn.isNetworkingSuspended || !stage1Conn.isDeviceNetworkReachable) return@launch
                    probe = probeHostReachabilityInternal(
                        allowCrossHostFallback = allowCrossHost,
                        verifyEndToEnd = isUnregistered,
                        deferOfflineTransition = stage1DelayMs > 0L,
                    )
                    if (hostSwitchGeneration != generation) return@launch
                    if (probe.isSelectedHostOnline) {
                        connectionStore.recordDiagnosticEvent(
                            code = "soft-offline-absorbed",
                            detail = "Host recovered on first confirmation probe after stream drop",
                        )
                        return@launch
                    }
                    if (stage1DelayMs > 0L) {
                        val stage2DelayMs = minOf(softOfflineConfirmDelayMs * 2L, 5_000L)
                        delay(stage2DelayMs)
                        if (!isActive || hostSwitchGeneration != generation) return@launch
                        val stage2Conn = connectionStore.state.value
                        if (stage2Conn.isNetworkingSuspended || !stage2Conn.isDeviceNetworkReachable) return@launch
                        probe = probeHostReachabilityInternal(
                            allowCrossHostFallback = allowCrossHost,
                            verifyEndToEnd = isUnregistered,
                            deferOfflineTransition = false,
                        )
                        if (hostSwitchGeneration != generation) return@launch
                        if (probe.isSelectedHostOnline) {
                            connectionStore.recordDiagnosticEvent(
                                code = "soft-offline-absorbed",
                                detail = "Host recovered on second confirmation probe after stream drop",
                            )
                            return@launch
                        }
                    }
                    connectionStore.recordDiagnosticEvent(
                        code = "host-offline-confirmed",
                        detail = "Host confirmed offline after progressive stream-drop confirmation",
                    )
                }
                if (!probe.isSelectedHostOnline) {
                    relayTopologyEpoch.update { it + 1L }
                    relayOfflineEpoch.update { it + 1L }
                    val pendingPostSync = postConnectSyncJob
                    postConnectSyncJob = null
                    pendingPostSync?.cancel()
                    if (pendingPostSync != null) {
                        withTimeoutOrNull(250L) { pendingPostSync.join() }
                    }
                    conversationSyncStore.stopSummarySubscriptionStream()
                    wakeOfflineRecoveryLoopIfNeeded()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // probeHostReachability already reconciled offline state when applicable.
                if (hostSwitchGeneration == generation) {
                    startForegroundConnectivityLoopIfNeeded()
                }
            } finally {
                if (hostSwitchGeneration == generation) {
                    streamErrorProbeJob = null
                }
            }
        }
    }

    private fun handleNetworkRecovered() {
        if (isVerificationMode || !enableForegroundHeartbeatLoop) return
        if (connectionStore.state.value.isConnecting) return
        val recoveredFromNoNetwork = connectionStore.lastNetworkRecoveryWasFromNoNetwork
        // The old connections usually died with the old network, so find out before the first request does.
        scope.launch { connectionStore.activeClient()?.warmTransport() }
        networkPathReconnectJob?.cancel()
        networkPathReconnectJob = scope.launch {
            try {
                if (networkHandoffSettleMs > 0L) {
                    delay(networkHandoffSettleMs)
                }
                if (!isActive) return@launch
                val conn = connectionStore.state.value
                if (conn.isConnecting ||
                    conn.isNetworkingSuspended ||
                    !conn.isDeviceNetworkReachable ||
                    (conn.requiresCloudSignIn && (conn.activeHost == null || conn.activeHost.channel == RemoteConnectionChannel.CLOUD_RELAY))
                ) {
                    return@launch
                }
                val currentFp = connectionStore.currentNetworkFingerprint()
                if (!recoveredFromNoNetwork &&
                    networkHandoffSettleMs > 0L &&
                    currentFp != null &&
                    currentFp == connectionStore.lastSettledNetworkFingerprint
                ) {
                    connectionStore.recordDiagnosticEvent(
                        code = "network-handoff-absorbed",
                        detail = "Transient interface bounce settled back to $currentFp",
                    )
                    return@launch
                }
                connectionStore.lastSettledNetworkFingerprint = currentFp
                reconnectNowInternal(userInitiated = false)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                startForegroundConnectivityLoopIfNeeded()
            }
        }
    }

    private fun stopForegroundConnectivityLoop() {
        networkPathReconnectJob?.cancel()
        networkPathReconnectJob = null
        streamErrorProbeJob?.cancel()
        streamErrorProbeJob = null
        proactiveCookieRenewalJob?.cancel()
        proactiveCookieRenewalJob = null
        connectivityHeartbeatJob?.cancel()
        connectivityHeartbeatJob = null
    }

    /**
     * Proactively refreshes Google Cloud Relay session cookies via the platform headless browser when
     * foregrounded & network-reachable under either condition:
     * 1. Any auth cookie is within [cookieExpiryLeadTimeMs] (**1 hour**) of its known `Expires`/`Max-Age`
     *    timestamp (bounded by [proactiveExpiryRetryCooldownMs] to avoid spin on short-TTL cookies).
     * 2. The in-memory rotating cookie (`__Secure-1PSIDTS` / `SIDCC`) is older than
     *    [proactiveCookieRenewalIntervalMs] (**12 minutes**) to preempt Google's server-side rotation window.
     * Zero background activity; non-fatal on failure (401/403 reactive renewal remains the fallback).
     */
    @Throws(Throwable::class)
    public suspend fun renewCloudSessionIfStale(force: Boolean = false): SilentCookieRenewalResult? =
        withContext(workDispatcher) {
            renewCloudSessionIfStaleInternal(force = force)
        }

    private suspend fun renewCloudSessionIfStaleInternal(force: Boolean = false): SilentCookieRenewalResult? {
        if (isVerificationMode) return null
        val renewer = liveCookieProvider ?: return null
        val conn = connectionStore.state.value
        if (!conn.hasPairedBackend ||
            conn.isNetworkingSuspended ||
            !conn.isDeviceNetworkReachable ||
            conn.requiresCloudSignIn ||
            conn.activeHost?.channel != RemoteConnectionChannel.CLOUD_RELAY
        ) {
            return null
        }
        val client = connectionStore.activeClient() ?: return null
        val intervalMs = proactiveCookieRenewalIntervalMs.coerceAtLeast(1_000L)
        val leadTimeMs = cookieExpiryLeadTimeMs.coerceAtLeast(1_000L)
        val expiryRetryCooldownMs = proactiveExpiryRetryCooldownMs.coerceAtLeast(1_000L)
        val originPrefix = RemoteHostInstance.parseRemoteControlTarget(
            conn.activeHost.endpointUrl,
        )?.relayOrigin ?: SapisidHashGenerator.DEFAULT_ORIGIN
        return proactiveCookieRenewalMutex.withLock {
            val nowMs = currentTimeMillis()
            val freshAtMs = client.lastCookieFreshEpochMs()
            val elapsedSinceFresh = nowMs - freshAtMs
            val elapsedSinceAttempt = if (lastProactiveCookieRenewalAttemptAtMs > 0L) {
                nowMs - lastProactiveCookieRenewalAttemptAtMs
            } else {
                Long.MAX_VALUE
            }
            val clientExpiryMs = client.earliestCookieExpiryEpochMs()
            val jarExpiryMs = try {
                renewer.earliestAuthCookieExpiryEpochMs(originPrefix)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                null
            }
            val earliestExpiryMs = listOfNotNull(clientExpiryMs, jarExpiryMs).minOrNull()
            val isExpiringWithinLeadTime = earliestExpiryMs != null && (earliestExpiryMs - nowMs) <= leadTimeMs
            val dueByExpiryLead = isExpiringWithinLeadTime && elapsedSinceAttempt >= expiryRetryCooldownMs
            val dueByRotationKeepAlive = elapsedSinceFresh >= intervalMs && elapsedSinceAttempt >= intervalMs
            if (!force && !dueByExpiryLead && !dueByRotationKeepAlive) {
                return@withLock null
            }
            val renewalReason = when {
                force -> "forced-keepalive"
                dueByExpiryLead -> "expiring-within-1h"
                else -> "proactive-keepalive"
            }
            lastProactiveCookieRenewalAttemptAtMs = nowMs
            val outcome = try {
                renewer.renewSessionSilently(
                    originUrl = originPrefix,
                    reason = renewalReason,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                null
            } ?: return@withLock null
            val renewedCookie = outcome.cookieHeader?.trim()?.takeIf { it.isNotEmpty() }
            if (outcome.requiresInteractiveSignIn || renewedCookie == null) {
                return@withLock null
            }
            val applied = client.applyRenewedSession(
                cookieHeader = renewedCookie,
                relayApiKey = outcome.relayApiKey,
                authUser = outcome.authUser,
                earliestCookieExpiresAtEpochMs = outcome.earliestCookieExpiresAtEpochMs,
            )
            val newApiKey = outcome.relayApiKey?.trim()?.takeIf { it.isNotEmpty() }
            if (applied && newApiKey != null) {
                try {
                    val saved = secretStore.loadCredentials()
                    if (saved != null && saved.channel == RemoteConnectionChannel.CLOUD_RELAY && saved.relayApiKey != newApiKey) {
                        secretStore.saveCredentials(
                            saved.copy(relayApiKey = newApiKey).sanitizedForCloudRelayStorage(stripSessionCookie = true),
                        )
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    // Best-effort API key persistence; cookies stay exclusively in browser Cookie Jar & memory.
                }
            }
            if (applied) outcome else null
        }
    }

    private fun scheduleProactiveCloudRenewalIfStale() {
        if (isVerificationMode || liveCookieProvider == null) return
        if (proactiveCookieRenewalJob?.isActive == true) return
        val conn = connectionStore.state.value
        if (!conn.hasPairedBackend ||
            conn.isNetworkingSuspended ||
            !conn.isDeviceNetworkReachable ||
            conn.requiresCloudSignIn ||
            conn.activeHost?.channel != RemoteConnectionChannel.CLOUD_RELAY
        ) {
            return
        }
        proactiveCookieRenewalJob = scope.launch {
            try {
                renewCloudSessionIfStale(force = false)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Non-fatal proactive keep-alive; never disrupt active foreground connectivity.
            } finally {
                proactiveCookieRenewalJob = null
            }
        }
    }

    /**
     * Ensures the foreground offline recovery backoff loop wakes immediately when a host transitions
     * offline outside the heartbeat loop (e.g. send/sync failure or stream drop), instead of staying
     * asleep for up to 15-50s on the online heartbeat timer or stalling if the loop was inactive.
     */
    private fun wakeOfflineRecoveryLoopIfNeeded() {
        if (isVerificationMode || !enableForegroundHeartbeatLoop) return
        val conn = connectionStore.state.value
        if (conn.isNetworkingSuspended ||
            !conn.isDeviceNetworkReachable ||
            !conn.hasPairedBackend ||
            (conn.requiresCloudSignIn && (conn.activeHost == null || conn.activeHost.channel == RemoteConnectionChannel.CLOUD_RELAY))
        ) {
            return
        }
        if (conn.isConnected && conn.activeHost?.isOnline == true) return
        if (isSleepingInOnlineHeartbeat) {
            connectivityHeartbeatJob?.cancel()
            connectivityHeartbeatJob = null
        }
        startForegroundConnectivityLoopIfNeeded()
    }

    private fun startForegroundConnectivityLoopIfNeeded() {
        if (isVerificationMode || !enableForegroundHeartbeatLoop) return
        if (connectivityHeartbeatJob?.isActive == true) return
        val initialConn = connectionStore.state.value
        if (initialConn.isNetworkingSuspended ||
            !initialConn.isDeviceNetworkReachable ||
            !initialConn.hasPairedBackend ||
            (initialConn.requiresCloudSignIn && (initialConn.activeHost == null || initialConn.activeHost.channel == RemoteConnectionChannel.CLOUD_RELAY))
        ) {
            return
        }

        connectivityHeartbeatJob = scope.launch {
            var incompleteSyncBackoffAttempt = 0
            try {
                while (isActive) {
                    val conn = connectionStore.state.value
                    if (isVerificationMode ||
                        conn.isNetworkingSuspended ||
                        !conn.isDeviceNetworkReachable ||
                        !conn.hasPairedBackend
                    ) {
                        break
                    }
                    val activeHost = conn.activeHost ?: break
                    val isLowPower = powerStateProvider.isLowPowerModeEnabled
                    val isOnline = conn.isConnected && activeHost.isOnline

                    if (isOnline) {
                        val streamHealthy = conversationSyncStore.state.value.isStreamHealthy
                        val isRelay = activeHost.channel == RemoteConnectionChannel.CLOUD_RELAY
                        val reachableLocalCount = conn.availableRelayInstances.count { it.status.isReachable }
                        val hasIncompleteSync = conversationSyncStore.state.value.hasIncompleteSummarySync
                        if (!hasIncompleteSync) {
                            incompleteSyncBackoffAttempt = 0
                        }
                        val needsFastLocalSync = needsActiveLocalFullSyncPolling(
                            isRelay = isRelay,
                            streamHealthy = streamHealthy,
                            reachableLocalCount = reachableLocalCount,
                        )
                        val needsFastCloudSync = isRelay &&
                            conn.isCloudOnline &&
                            !conn.requiresCloudSignIn &&
                            hasActiveCloudLiveTasks()
                        val needsFastActivePoll = needsFastLocalSync || needsFastCloudSync || hasIncompleteSync
                        val preSleepDecision = evaluateSmartHeartbeatDecision(
                            isReadingActiveChat = chatStore.state.value.activeCascadeId.isNotBlank(),
                        )
                        val baseHeartbeatSec = if (isRelay) {
                            ConnectionPowerPolicy.relayTopologyHeartbeatIntervalSeconds(
                                isLowPowerMode = isLowPower,
                                isExpensiveNetwork = conn.isNetworkExpensiveOrConstrained,
                                isHostPickerOpen = connectionStore.heartbeatArbiter.isHostPickerOpen,
                            )
                        } else {
                            ConnectionPowerPolicy.onlineHeartbeatIntervalSeconds(
                                channel = activeHost.channel,
                                isLowPowerMode = isLowPower,
                                isExpensiveNetwork = conn.isNetworkExpensiveOrConstrained,
                                isStreamHealthy = streamHealthy,
                            )
                        }
                        val activeSyncSec = ConnectionPowerPolicy.activeLiveSyncIntervalSeconds(
                            channel = activeHost.channel,
                            isLowPowerMode = isLowPower,
                        )
                        val incompleteBackoffSec = if (hasIncompleteSync) {
                            val step = incompleteSyncBackoffAttempt.coerceIn(0, 4)
                            (10.0 * (1 shl step)).coerceAtMost(60.0)
                        } else {
                            activeSyncSec
                        }
                        val smartNextDelaySec = if (preSleepDecision.nextDelayMs in 1_000L..600_000L) {
                            preSleepDecision.nextDelayMs / 1_000.0
                        } else {
                            baseHeartbeatSec
                        }
                        val heartbeatSec = when {
                            needsFastLocalSync || needsFastCloudSync -> minOf(baseHeartbeatSec, activeSyncSec)
                            hasIncompleteSync -> minOf(baseHeartbeatSec, incompleteBackoffSec)
                            preSleepDecision.kind == HeartbeatDecisionKind.SKIP_PASSIVE_FRESH &&
                                preSleepDecision.nextDelayMs in 1_000L..180_000L ->
                                preSleepDecision.nextDelayMs / 1_000.0
                            else -> maxOf(baseHeartbeatSec.coerceAtMost(smartNextDelaySec), smartNextDelaySec.coerceAtMost(120.0))
                        }
                        val referenceActivityMs = if (needsFastLocalSync) {
                            lastFullSyncAtMs
                        } else if (hasIncompleteSync) {
                            maxOf(lastFullSyncAtMs, lastBackendActivityAtMs)
                        } else if (needsFastCloudSync) {
                            maxOf(lastFullSyncAtMs, lastCloudActiveSyncAtMs)
                        } else if (isRelay) {
                            lastRelayTopologyProbeAtMs
                        } else {
                            lastBackendActivityAtMs
                        }
                        val elapsedSec = if (referenceActivityMs > 0L) {
                            ((currentTimeMillis() - referenceActivityMs).coerceAtLeast(0L)) / 1000.0
                        } else {
                            heartbeatSec
                        }
                        val minSleepFloorSec = if (hasIncompleteSync) incompleteBackoffSec.coerceAtMost(10.0) else 2.0
                        val sleepSec = if (!needsFastActivePoll && preSleepDecision.kind == HeartbeatDecisionKind.SKIP_PASSIVE_FRESH) {
                            (preSleepDecision.nextDelayMs / 1_000.0).coerceAtLeast(minSleepFloorSec)
                        } else {
                            (heartbeatSec - elapsedSec).coerceAtLeast(minSleepFloorSec)
                        }
                        isSleepingInOnlineHeartbeat = true
                        try {
                            delay((sleepSec * 1_000.0).toLong())
                        } finally {
                            isSleepingInOnlineHeartbeat = false
                        }
                        if (!isActive) break

                        val liveConn = connectionStore.state.value
                        if (liveConn.isNetworkingSuspended ||
                            !liveConn.isDeviceNetworkReachable ||
                            !liveConn.hasPairedBackend ||
                            (liveConn.requiresCloudSignIn && (liveConn.activeHost == null || liveConn.activeHost.channel == RemoteConnectionChannel.CLOUD_RELAY))
                        ) {
                            break
                        }
                        if (!liveConn.isConnected || liveConn.activeHost?.isOnline != true) {
                            continue
                        }

                        val nowLowPower = powerStateProvider.isLowPowerModeEnabled
                        val syncSnapshot = conversationSyncStore.state.value
                        val nowStreamHealthy = syncSnapshot.isStreamHealthy
                        val nowReachableLocalCount = liveConn.availableRelayInstances.count { it.status.isReachable }
                        val nowNeedsFastLocalSync = needsActiveLocalFullSyncPolling(
                            isRelay = isRelay,
                            streamHealthy = nowStreamHealthy,
                            reachableLocalCount = nowReachableLocalCount,
                        )
                        val nowNeedsFastCloudSync = isRelay &&
                            liveConn.isCloudOnline &&
                            !liveConn.requiresCloudSignIn &&
                            hasActiveCloudLiveTasks()
                        val onlineFullSyncSec = ConnectionPowerPolicy.onlineFullSyncIntervalSeconds(
                            channel = activeHost.channel,
                            isLowPowerMode = nowLowPower,
                        )
                        val activeLiveSyncSec = ConnectionPowerPolicy.activeLiveSyncIntervalSeconds(
                            channel = activeHost.channel,
                            isLowPowerMode = nowLowPower,
                        )
                        val localFullSyncSec = if (nowNeedsFastLocalSync) activeLiveSyncSec else onlineFullSyncSec
                        val elapsedSinceFullSyncMs = currentTimeMillis() - lastFullSyncAtMs
                        val elapsedSinceCloudSyncMs = currentTimeMillis() - maxOf(lastFullSyncAtMs, lastCloudActiveSyncAtMs)
                        val needsFullSync = !nowStreamHealthy ||
                            syncSnapshot.hasIncompleteSummarySync ||
                            elapsedSinceFullSyncMs >= (localFullSyncSec * 1_000.0).toLong()
                        val needsCloudOnlyActiveSync = !needsFullSync &&
                            nowNeedsFastCloudSync &&
                            elapsedSinceCloudSyncMs >= (activeLiveSyncSec * 1_000.0).toLong()
                        val allowCrossHost = liveConn.selectedHostScope !is AgentsHostFilterScope.LocalHost
                        val decision = evaluateSmartHeartbeatDecision(
                            isReadingActiveChat = chatStore.state.value.activeCascadeId.isNotBlank(),
                        )
                        if (decision.triggerReason == "discovery-backoff") continue
                        if (decision.kind == HeartbeatDecisionKind.SKIP_PASSIVE_FRESH &&
                            !needsFullSync &&
                            !needsCloudOnlyActiveSync
                        ) {
                            val nowSkipMs = currentTimeMillis()
                            lastBackendActivityAtMs = nowSkipMs
                            if (isRelay) {
                                lastRelayTopologyProbeAtMs = nowSkipMs
                            }
                            continue
                        }
                        if (decision.shouldVerifySessionSync) {
                            val stalledCid = chatStore.state.value.activeCascadeId
                            val stalledSummary = syncSnapshot.summaries.firstOrNull { it.cascadeId == stalledCid }
                            val fresh = stalledSummary?.status == CortexStepStatus.IN_PROGRESS &&
                                hasFreshRunningTail(stalledCid, stalledSummary.originInstanceUuid, stalledSummary.stepCount)
                            if (stalledCid.isNotBlank() && !fresh) {
                                scope.launch {
                                    try {
                                        syncStepsInternal(
                                            cascadeId = stalledCid,
                                            knownStepCount = stalledSummary?.stepCount ?: 0,
                                            isCloud = stalledSummary?.isCloud == true,
                                            instanceUuidOverride = stalledSummary?.originInstanceUuid,
                                            forceRefresh = false,
                                            selectAsActive = false,
                                        )
                                    } catch (e: CancellationException) {
                                        throw e
                                    } catch (_: Throwable) {
                                    }
                                }
                            }
                            if (!decision.shouldProbeTargetLiveness &&
                                !decision.shouldRefreshRelayList &&
                                !needsFullSync &&
                                !needsCloudOnlyActiveSync
                            ) {
                                continue
                            }
                        }

                        val verifyTargetE2e = decision.shouldProbeTargetLiveness &&
                            decision.kind == HeartbeatDecisionKind.PROBE_TARGET_E2E
                        val probeBudgetMs = if (verifyTargetE2e) {
                            AntigravityKmpRpcClient.DEFAULT_EXPLICIT_PROBE_BUDGET_MS
                        } else {
                            OperationBudgetPolicy.LIGHTWEIGHT_PROBE_DEADLINE_MS
                        }
                        try {
                            val probeCtx = NetworkOperationContext(
                                logicalOpId = (connectionStore.activeClient()?.operationTrace ?: dev.antigravity.shared.protocol.OperationDiagnosticTrace.shared).nextOperationId(),
                                intent = SchedulerTaskIntent.ESSENTIAL_SUMMARY_SYNC,
                                originalTargetHostId = activeHost.instanceId,
                                actualTargetHostId = activeHost.instanceId,
                                monotonicDeadlineMs = currentTimeMillis() + probeBudgetMs,
                                maxAttempts = OperationBudgetPolicy.LIGHTWEIGHT_PROBE_MAX_ATTEMPTS,
                                probeSource = WorkspaceProbeSource.HEARTBEAT,
                            )
                            var probe = withNetworkOperationContext(probeCtx) {
                                probeHostReachabilityInternal(
                                    allowCrossHostFallback = allowCrossHost,
                                    verifyEndToEnd = verifyTargetE2e,
                                    deferOfflineTransition = isRelay,
                                )
                            }
                            if (!probe.isSelectedHostOnline && isRelay) {
                                if (softOfflineConfirmDelayMs > 0L) {
                                    delay(softOfflineConfirmDelayMs)
                                }
                                if (!isActive) break
                                val confirmConn = connectionStore.state.value
                                if (confirmConn.isNetworkingSuspended ||
                                    !confirmConn.isDeviceNetworkReachable ||
                                    !confirmConn.hasPairedBackend
                                ) {
                                    break
                                }
                                val recheckCtx = probeCtx.copy(
                                    monotonicDeadlineMs = currentTimeMillis() + probeBudgetMs,
                                    probeSource = WorkspaceProbeSource.OFFLINE_RECHECK,
                                )
                                probe = withNetworkOperationContext(recheckCtx) {
                                    probeHostReachabilityInternal(
                                        allowCrossHostFallback = allowCrossHost,
                                        verifyEndToEnd = verifyTargetE2e,
                                        deferOfflineTransition = false,
                                    )
                                }
                                if (probe.isSelectedHostOnline) {
                                    connectionStore.recordDiagnosticEvent(
                                        code = "soft-offline-absorbed",
                                        detail = "Transient heartbeat DISCONNECTED blip absorbed on recheck",
                                    )
                                } else {
                                    connectionStore.recordDiagnosticEvent(
                                        code = "host-offline-confirmed",
                                        detail = "Host confirmed offline on heartbeat recheck",
                                    )
                                }
                            }
                            if (verifyTargetE2e) {
                                recordSmartHeartbeatIdleProbeOutcome(
                                    isSuccess = probe.isSelectedHostOnline,
                                    elapsedSinceLastRealEvidenceMs = decision.elapsedSinceLastRealEvidenceMs,
                                    requiredIdleWindowMs = decision.requiredIdleWindowMs,
                                    isExcludedSample = decision.probeSource == dev.antigravity.shared.protocol.ProbeSource.ANOMALY,
                                )
                            }
                            if (isRelay && probe.availableRelayInstances.isNotEmpty()) {
                                lastRelayTopologyProbeAtMs = currentTimeMillis()
                            }
                            if (!probe.isSelectedHostOnline) {
                                val selectedLocal = liveConn.selectedHostScope as? AgentsHostFilterScope.LocalHost
                                val activeMatchesSelected = selectedLocal == null ||
                                    liveConn.activeHost?.instanceId == selectedLocal.id
                                if (activeMatchesSelected) {
                                    conversationSyncStore.stopSummarySubscriptionStream()
                                }
                                continue
                            }
                            // Only reset consecutiveSyncFailures on end-to-end verification (not weak ListInstances)
                            if (verifyTargetE2e || !isRelay) {
                                consecutiveSyncFailures = 0
                            }
                            lastBackendActivityAtMs = currentTimeMillis()

                            val client = connectionStore.activeClient()
                            val refreshedHost = connectionStore.state.value.activeHost
                            val isUsingShortPollingFallback = conversationSyncStore.state.value.isUsingShortPollingFallback
                            if (client != null && refreshedHost != null) {
                                if (probe.relayTopologyChanged || (!nowStreamHealthy && !isUsingShortPollingFallback)) {
                                    startManagedSummaryStream(client, refreshedHost)
                                }
                                if (probe.relayTopologyChanged || needsFullSync) {
                                    val syncResult = refreshWorkspacesAndSummaries(skipRelayListRefresh = true)
                                    if (conversationSyncStore.state.value.hasIncompleteSummarySync) {
                                        incompleteSyncBackoffAttempt = (incompleteSyncBackoffAttempt + 1).coerceAtMost(4)
                                    } else if (syncResult != null) {
                                        incompleteSyncBackoffAttempt = 0
                                        consecutiveSyncFailures = 0
                                    }
                                } else if (needsCloudOnlyActiveSync) {
                                    refreshWorkspacesAndSummaries(
                                        hostScope = AgentsHostFilterScope.AntigravityCloud,
                                        skipRelayListRefresh = true,
                                    )
                                }
                                if (hasActiveLiveTasks()) {
                                    scheduleBoundedRunningApprovalCatchUp(
                                        reason = CatchUpReason.RUNNING_STALE_CHECK,
                                        targetHostId = (liveConn.selectedHostScope as? AgentsHostFilterScope.LocalHost)?.id
                                            ?: refreshedHost.instanceId,
                                    )
                                }
                            }
                            if (activeHost.channel == RemoteConnectionChannel.CLOUD_RELAY) {
                                scheduleProactiveCloudRenewalIfStale()
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Throwable) {
                            if (verifyTargetE2e) {
                                recordSmartHeartbeatIdleProbeOutcome(
                                    isSuccess = false,
                                    elapsedSinceLastRealEvidenceMs = decision.elapsedSinceLastRealEvidenceMs,
                                    requiredIdleWindowMs = decision.requiredIdleWindowMs,
                                    isExcludedSample = e is AntigravityRpcError.Unauthorized ||
                                        (e is AntigravityRpcError.HttpError && e.saysNothingAboutHost) ||
                                        (e is AntigravityRpcError.HttpError && e.statusCode == 429),
                                )
                            }
                            if (ConnectionDomainStore.isBackendOfflineError(e)) {
                                consecutiveSyncFailures += 1
                                val threshold = ConnectionPowerPolicy.offlineFailureThreshold(activeHost.channel, e)
                                if (consecutiveSyncFailures >= threshold) {
                                    val selectedLocal = liveConn.selectedHostScope as? AgentsHostFilterScope.LocalHost
                                    if (selectedLocal != null && selectedLocal.id != activeHost.instanceId) {
                                        connectionStore.markInstanceOffline(
                                            instanceUuid = selectedLocal.id,
                                            errorMessage = ProtocolCompatibilityEngine.formatUserFacingRpcError(e),
                                        )
                                    } else {
                                        connectionStore.markAllChannelHostsOffline(error = e)
                                        conversationSyncStore.stopSummarySubscriptionStream()
                                    }
                                }
                            }
                        }
                    } else {
                        if (activeHost.channel == RemoteConnectionChannel.CLOUD_RELAY && conn.requiresCloudSignIn) {
                            break
                        }
                        val hasActiveCloudTasks = conn.isCloudOnline && !conn.requiresCloudSignIn && hasActiveLiveTasks()
                        val attempt = connectionStore.currentReconnectAttempt()
                        connectionStore.heartbeatArbiter.incrementOfflineBackoffAttempt(activeHost.instanceId)
                        val baseDelaySec = ConnectionPowerPolicy.offlineBackoffDelaySeconds(
                            attempt = attempt,
                            isLowPowerMode = isLowPower,
                            applyJitter = true,
                        )
                        val delaySec = if (hasActiveCloudTasks) {
                            minOf(
                                baseDelaySec,
                                ConnectionPowerPolicy.activeLiveSyncIntervalSeconds(
                                    channel = activeHost.channel,
                                    isLowPowerMode = isLowPower,
                                ),
                            )
                        } else {
                            baseDelaySec
                        }
                        connectionStore.recordScheduledOfflineRetry(attempt = attempt, delaySeconds = delaySec)
                        delay((delaySec * 1_000.0).toLong())
                        if (!isActive) break

                        val liveConn = connectionStore.state.value
                        if (liveConn.isNetworkingSuspended ||
                            !liveConn.isDeviceNetworkReachable ||
                            !liveConn.hasPairedBackend ||
                            (liveConn.requiresCloudSignIn && (liveConn.activeHost == null || liveConn.activeHost.channel == RemoteConnectionChannel.CLOUD_RELAY))
                        ) {
                            break
                        }
                        if (liveConn.isConnected && liveConn.activeHost?.isOnline == true) {
                            continue
                        }

                        val client = connectionStore.activeClient()
                        if (client == null) {
                            val restored = try {
                                restoreSavedSessionInternal(
                                    startSummaryStream = true,
                                    isBackgroundRecovery = true,
                                )
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Throwable) {
                                null
                            }
                            if (restored?.isSelectedHostOnline != true) {
                                connectionStore.incrementReconnectAttempt()
                            }
                            continue
                        }

                        val allowCrossHost = liveConn.selectedHostScope !is AgentsHostFilterScope.LocalHost
                        val recovered = try {
                            val probe = probeHostReachability(
                                allowCrossHostFallback = allowCrossHost,
                                verifyEndToEnd = true,
                            )
                            if (probe.isSelectedHostOnline) {
                                val nextHost = connectionStore.state.value.activeHost
                                if (nextHost != null) {
                                    startManagedSummaryStream(client, nextHost)
                                }
                                try {
                                    refreshWorkspacesAndSummaries(skipRelayListRefresh = true)
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (_: Throwable) {
                                    // Best-effort post-recovery refresh.
                                }
                                try {
                                    replayPendingOutbox()
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (_: Throwable) {
                                    // Best-effort post-recovery outbox replay.
                                }
                                scheduleConversationPreload()
                                resyncActiveConversationAfterRecovery(forceLiveStreamRestart = true)
                                true
                            } else {
                                if (probe.isCloudReachable) {
                                    val nowLowPower = powerStateProvider.isLowPowerModeEnabled
                                    val cloudSyncSec = if (hasActiveLiveTasks()) {
                                        ConnectionPowerPolicy.activeLiveSyncIntervalSeconds(
                                            channel = activeHost.channel,
                                            isLowPowerMode = nowLowPower,
                                        )
                                    } else {
                                        ConnectionPowerPolicy.onlineFullSyncIntervalSeconds(
                                            channel = activeHost.channel,
                                            isLowPowerMode = nowLowPower,
                                        )
                                    }
                                    val needsCloudSync = (currentTimeMillis() - lastFullSyncAtMs) >= (cloudSyncSec * 1_000.0).toLong()
                                    if (needsCloudSync) {
                                        try {
                                            refreshWorkspacesAndSummaries(
                                                hostScope = AgentsHostFilterScope.AntigravityCloud,
                                                skipRelayListRefresh = true,
                                            )
                                        } catch (e: CancellationException) {
                                            throw e
                                        } catch (_: Throwable) {
                                            // Best-effort periodic Cloud sync while local Macs remain offline.
                                        }
                                    }
                                    if (projectionStorage.loadPendingOutbox().isNotEmpty()) {
                                        try {
                                            replayPendingOutbox()
                                        } catch (e: CancellationException) {
                                            throw e
                                        } catch (_: Throwable) {
                                            // Best-effort Cloud outbox replay.
                                        }
                                    }
                                    if (activeHost.channel == RemoteConnectionChannel.CLOUD_RELAY) {
                                        scheduleProactiveCloudRenewalIfStale()
                                    }
                                }
                                false
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Throwable) {
                            if (e is AntigravityRpcError.Unauthorized) {
                                // Stop noisy 401 retries until the user signs in again.
                                repeat(ConnectionPowerPolicy.offlineBackoffScheduleSeconds.size) {
                                    connectionStore.incrementReconnectAttempt()
                                }
                            }
                            false
                        }
                        if (!recovered) {
                            connectionStore.incrementReconnectAttempt()
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Never allow background connectivity heartbeat failures to crash the app.
            } finally {
                connectivityHeartbeatJob = null
            }
        }
    }

    private suspend fun onHandshakeSucceeded(
        handshake: BackendHandshakeResult,
        startSummaryStream: Boolean,
    ) {
        summaryStreamEnabled = startSummaryStream
        val host = connectionStore.state.value.activeHost ?: return
        quietApprovalWatch.start()
        val nowMs = currentTimeMillis()
        val hasAnyReachableBackend = handshake.isSelectedHostOnline || handshake.isCloudReachable
        consecutiveSyncFailures = 0
        if (handshake.availableRelayInstances.isNotEmpty()) {
            lastRelayTopologyProbeAtMs = nowMs
            relayTopologyEpoch.update { it + 1L }
        }
        conversationSyncStore.applyHandshake(host, handshake)
        if (host.channel == RemoteConnectionChannel.CLOUD_RELAY &&
            handshake.availableRelayInstances.isNotEmpty()
        ) {
            pruneOrphanedCloudRelayHostsIfAuthoritative(handshake.availableRelayInstances)
        }
        if (handshake.summaries.isNotEmpty()) {
            markLaunchResumeMilestone(LaunchResumeTimeline.STAGE_SUMMARY_FIRST_FRAME, host.instanceId)
        }
        if (handshake.workspaces.isNotEmpty()) {
            recordLaunchResumeHydration("workspaces", succeeded = true)
        }
        if (hasAnyReachableBackend) {
            lastBackendActivityAtMs = nowMs
            if (handshake.initialSyncCompleted && !conversationSyncStore.state.value.hasIncompleteSummarySync) {
                lastFullSyncAtMs = nowMs
            }
        }
        reconcileSelectedProjectForScope(connectionStore.state.value.selectedHostScope)
        conversationSyncStore.resetSettledEmptyTitles()
        val client = connectionStore.activeClient()
        cloudBackfillJob?.cancel()
        cloudBackfillJob = null
        postConnectSyncJob?.cancel()
        postConnectSyncJob = null
        if (client != null && host.channel == RemoteConnectionChannel.CLOUD_RELAY) {
            cloudBackfillJob = scope.launch {
                try {
                    conversationSyncStore.backfillRemainingCloudPagesIfNeeded(client = client, host = host)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    // Best-effort background Cloud conversation pagination backfill.
                }
            }
        }
        if (client != null && hasAnyReachableBackend) {
            if (startSummaryStream && handshake.isSelectedHostOnline) {
                startManagedSummaryStream(client, host)
            }
            if (enablePostConnectHydration) {
                val launchPostConnectMetadata: () -> Unit = {
                    val admitAux = connectionStore.shouldAdmitHostRequest(host.instanceId, isInteractiveOrEssential = false)
                    if (admitAux) {
                        scheduleQuietBackgroundAutomationsRefresh(force = workspaceStore.state.value.automations.isEmpty())
                    }
                    val hasLocalHostForMetadata =
                        host.channel != RemoteConnectionChannel.CLOUD_RELAY ||
                            handshake.isSelectedHostOnline ||
                            connectionStore.state.value.hasAnyOnlineLocalHost
                    if (hasLocalHostForMetadata && admitAux) {
                        scope.launch {
                            try {
                                refreshModelCatalog()
                                recordLaunchResumeHydration("models", succeeded = true)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Throwable) {
                                val (cat, _) = OperationDiagnosticTrace.classifyThrowable(e)
                                recordLaunchResumeHydration("models", succeeded = false, errorTag = cat.label)
                            }
                        }
                        scope.launch {
                            try {
                                refreshUserProfile()
                                recordLaunchResumeHydration("userProfile", succeeded = true)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Throwable) {
                                val (cat, _) = OperationDiagnosticTrace.classifyThrowable(e)
                                recordLaunchResumeHydration("userProfile", succeeded = false, errorTag = cat.label)
                            }
                        }
                        scope.launch {
                            try {
                                refreshPermissionSettings()
                                recordLaunchResumeHydration("permissions", succeeded = true)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Throwable) {
                                val (cat, _) = OperationDiagnosticTrace.classifyThrowable(e)
                                recordLaunchResumeHydration("permissions", succeeded = false, errorTag = cat.label)
                            }
                        }
                        if (host.channel != RemoteConnectionChannel.CLOUD_RELAY) {
                            scope.launch {
                                try {
                                    refreshCustomizations(skillRead = SkillRead.SAVED_ONLY)
                                    recordLaunchResumeHydration("customizations", succeeded = true)
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Throwable) {
                                    val (cat, _) = OperationDiagnosticTrace.classifyThrowable(e)
                                    recordLaunchResumeHydration("customizations", succeeded = false, errorTag = cat.label)
                                }
                            }
                        }
                    } else if (host.channel == RemoteConnectionChannel.CLOUD_RELAY &&
                        connectionStore.state.value.isCloudOnline &&
                        !connectionStore.state.value.requiresCloudSignIn
                    ) {
                        scope.launch {
                            try {
                                refreshModelCatalog()
                                recordLaunchResumeHydration("models", succeeded = true)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Throwable) {
                                val (cat, _) = OperationDiagnosticTrace.classifyThrowable(e)
                                recordLaunchResumeHydration("models", succeeded = false, errorTag = cat.label)
                            }
                        }
                    }
                    scope.launch {
                        try {
                            val liveConn = connectionStore.state.value
                            if (liveConn.isConnected || liveConn.isCloudOnline) {
                                if (projectionStorage.loadPendingOutbox().isNotEmpty()) {
                                    val settings = settingsStore.state.value
                                    replayPendingOutbox(
                                        modelId = settings.selectedModelId,
                                        effort = settings.selectedEffort,
                                        mode = settings.selectedMode,
                                    )
                                }
                                if (conversationSyncStore.pendingMarkReadSnapshot().isNotEmpty()) {
                                    flushPendingMarkReadRecords()
                                }
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Throwable) {
                            // Best-effort outbox & pending mark-read replay after reconnect; never crash process.
                        }
                    }
                }
                if (host.channel == RemoteConnectionChannel.CLOUD_RELAY &&
                    (!handshake.initialSyncCompleted ||
                        conversationSyncStore.state.value.hasIncompleteSummarySync ||
                        (handshake.summaries.isEmpty() && handshake.workspaces.isEmpty()))
                ) {
                    val activeScope = if (handshake.isSelectedHostOnline) {
                        connectionStore.state.value.selectedHostScope
                    } else {
                        AgentsHostFilterScope.AntigravityCloud
                    }
                    val generation = hostSwitchGeneration
                    val topologyEpochAtLaunch = relayTopologyEpoch.value
                    val offlineEpoch = relayOfflineEpoch.value
                    postConnectSyncJob?.cancel()
                    postConnectSyncJob = scope.launch {
                        try {
                            if (!isActive || hostSwitchGeneration != generation || relayOfflineEpoch.value != offlineEpoch) return@launch
                            val synced = conversationSyncStore.refreshWorkspacesAndSummaries(
                                client = client,
                                host = host,
                                hostScope = activeScope,
                                skipRelayListRefresh = true,
                            )
                            if (synced.summaries.isNotEmpty()) {
                                markLaunchResumeMilestone(LaunchResumeTimeline.STAGE_SUMMARY_FIRST_FRAME, host.instanceId)
                            }
                            if (synced.workspaces.isNotEmpty()) {
                                recordLaunchResumeHydration("workspaces", succeeded = true)
                            }
                            if (!isActive || hostSwitchGeneration != generation || relayOfflineEpoch.value != offlineEpoch) return@launch
                            val liveScope = connectionStore.state.value.selectedHostScope
                            val latestRelayInstances = client.currentCachedRelayInstances().ifEmpty { synced.availableRelayInstances }
                            if (!isActive || hostSwitchGeneration != generation || relayOfflineEpoch.value != offlineEpoch) return@launch
                            if (relayTopologyEpoch.value == topologyEpochAtLaunch) {
                                if (latestRelayInstances.isNotEmpty() || synced.cloudSucceeded) {
                                    connectionStore.syncRelayInstances(
                                        instances = latestRelayInstances,
                                        latencyMs = synced.latencyMs,
                                        succeededInstanceUuids = synced.succeededInstanceUuids,
                                        allowCrossHostPromotion = liveScope !is AgentsHostFilterScope.LocalHost,
                                        cloudSucceeded = synced.cloudSucceeded,
                                    )
                                }
                                if (activeScope is AgentsHostFilterScope.LocalHost && synced.succeededInstanceUuids.isEmpty()) {
                                    val relayStillReachable = latestRelayInstances.any {
                                        (it.uuid == host.instanceId || it.name == host.hostname) && it.status.isReachable
                                    }
                                    if (!relayStillReachable) {
                                        if (connectionStore.state.value.activeHost?.isOnline == true) {
                                            handleSummaryStreamError(
                                                AntigravityRpcError.HttpError(503, "${host.hostname} is currently offline."),
                                            )
                                        } else {
                                            connectionStore.markInstanceOffline(
                                                instanceUuid = host.instanceId,
                                                errorMessage = "${host.hostname} is currently offline.",
                                            )
                                            wakeOfflineRecoveryLoopIfNeeded()
                                        }
                                    }
                                } else if (synced.succeededInstanceUuids.isEmpty() &&
                                    !synced.cloudSucceeded &&
                                    latestRelayInstances.isNotEmpty() &&
                                    latestRelayInstances.all { !it.status.isReachable }
                                ) {
                                    if (connectionStore.state.value.activeHost?.isOnline == true) {
                                        handleSummaryStreamError(
                                            AntigravityRpcError.HttpError(503, "No reachable Antigravity Desktop instances online"),
                                        )
                                    } else {
                                        connectionStore.markAllChannelHostsOffline(
                                            errorMessage = "No reachable Antigravity Desktop instances online",
                                        )
                                        wakeOfflineRecoveryLoopIfNeeded()
                                    }
                                }
                            } else if (synced.cloudSucceeded) {
                                connectionStore.syncRelayInstances(
                                    instances = emptyList(),
                                    latencyMs = synced.latencyMs,
                                    succeededInstanceUuids = synced.succeededInstanceUuids,
                                    allowCrossHostPromotion = liveScope !is AgentsHostFilterScope.LocalHost,
                                    cloudSucceeded = true,
                                )
                            }
                            reconcileSelectedProjectForScope(connectionStore.state.value.selectedHostScope)
                            scheduleConversationPreload()
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Throwable) {
                            if (hostSwitchGeneration == generation &&
                                relayTopologyEpoch.value == topologyEpochAtLaunch &&
                                ProtocolCompatibilityEngine.isInstanceNotRegisteredError(e)
                            ) {
                                if (connectionStore.state.value.activeHost?.isOnline == true) {
                                    handleSummaryStreamError(e)
                                } else {
                                    if (host.instanceId.isNotBlank()) {
                                        client.markRelayInstancesDisconnected(setOf(host.instanceId))
                                    }
                                    connectionStore.markInstanceOffline(
                                        instanceUuid = host.instanceId,
                                        errorMessage = ProtocolCompatibilityEngine.formatUserFacingRpcError(e),
                                    )
                                    wakeOfflineRecoveryLoopIfNeeded()
                                }
                            }
                        } finally {
                            // Launch non-critical post-connect metadata only after deferred workspace/summary
                            // sync settles so projects & conversations never compete on the single Desktop tunnel.
                            if (isActive && hostSwitchGeneration == generation && relayOfflineEpoch.value == offlineEpoch) {
                                launchPostConnectMetadata()
                            }
                        }
                    }
                } else {
                    if (handshake.isSelectedHostOnline) {
                        scheduleConversationPreload()
                    }
                    launchPostConnectMetadata()
                }
            }
        }
        if (host.channel == RemoteConnectionChannel.CLOUD_RELAY && hasAnyReachableBackend) {
            scheduleProactiveCloudRenewalIfStale()
        }
        if (startSummaryStream) {
            startForegroundConnectivityLoopIfNeeded()
        }
    }

    private val embedResourceCacheMutex = Mutex()
    private val embedResourceCache = LinkedHashMap<String, ResolvedEmbedResource>()

    /**
     * Resolves an inline `data:` URI, `http(s)://` URL, or host-local `file://` image/artifact URI
     * with a bounded in-memory cache and live backend RPC fallback (`ReadFile` / `ReadArtifactFile` /
     * `GetArtifactSnapshots` / `GetRevisionArtifact`).
     *
     * @throws EmbedSignInException if it can't be had because the sign-in was refused.
     */
    @Throws(Throwable::class)
    public suspend fun resolveEmbedResource(
        uri: String,
        cascadeId: String? = null,
    ): ResolvedEmbedResource? = withContext(workDispatcher) {
        resolveEmbedResourceInternal(uri = uri, cascadeId = cascadeId)
    }

    /**
     * Fetches the next 2 MB byte chunk of a truncated remote file starting at [offset]
     * strictly on [workDispatcher] (never blocking the main thread).
     */
    @Throws(Throwable::class)
    public suspend fun fetchEmbedResourceChunk(
        uri: String,
        offset: Long,
        cascadeId: String? = null,
    ): ResolvedEmbedResource? = withContext(workDispatcher) {
        val trimmed = uri.trim()
        if (trimmed.isEmpty() || offset <= 0L) return@withContext null
        val conn = connectionStore.state.value
        if (conn.isNetworkingSuspended || !conn.isDeviceNetworkReachable) return@withContext null
        val client = connectionStore.activeClient() ?: return@withContext null
        val effectiveCascadeId = cascadeId?.takeIf { it.isNotBlank() } ?: chatStore.state.value.activeCascadeId
        val originUuid = conversationSyncStore.state.value.summaries
            .firstOrNull { it.cascadeId == effectiveCascadeId }
            ?.originInstanceUuid
        try {
            client.fetchRemoteArtifactResource(
                uri = trimmed,
                cascadeId = effectiveCascadeId,
                instanceUuidOverride = originUuid,
                startOffset = offset,
                maxBytesOverride = ResolvedEmbedResource.TEXT_PREVIEW_CHUNK_BYTES,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * Fetches the next 2 MB chunk for [current] using `current.nextByteOffset`, merges the decoded
     * text off the main thread on [workDispatcher], and updates the in-memory embed cache.
     */
    @Throws(Throwable::class)
    public suspend fun loadMoreEmbedResource(
        current: ResolvedEmbedResource,
        cascadeId: String? = null,
    ): ResolvedEmbedResource? = withContext(workDispatcher) {
        if (!current.hasMoreRemoteBytes) return@withContext null
        val nextOffset = current.nextByteOffset ?: return@withContext null
        val chunk = fetchEmbedResourceChunk(
            uri = current.uri,
            offset = nextOffset,
            cascadeId = cascadeId,
        ) ?: return@withContext null
        val mergedText = when {
            current.textContent != null && chunk.textContent != null -> current.textContent + chunk.textContent
            chunk.textContent != null -> chunk.textContent
            else -> current.textContent
        }
        val merged = current.copy(
            textContent = mergedText,
            binaryData = null,
            isTruncated = chunk.isTruncated,
            nextByteOffset = chunk.nextByteOffset,
        )
        cacheResolvedEmbedResource(current.uri, merged)
        merged
    }

    private suspend fun resolveEmbedResourceInternal(
        uri: String,
        cascadeId: String? = null,
    ): ResolvedEmbedResource? {
        val trimmed = uri.trim()
        if (trimmed.isEmpty()) return null

        val cacheKey = ResolvedEmbedResource.normalizePath(trimmed).ifEmpty { trimmed }
        val targetBase = cacheKey.trimEnd('/').substringAfterLast('/').lowercase()
        embedResourceCacheMutex.withLock {
            embedResourceCache[cacheKey]?.let { return it }
            embedResourceCache[trimmed]?.let { return it }
            if (targetBase.isNotEmpty()) {
                val baseMatches = embedResourceCache.values.filter {
                    it.normalizedPath.trimEnd('/').substringAfterLast('/').lowercase() == targetBase
                }
                if (baseMatches.size == 1 || (baseMatches.isNotEmpty() && (cacheKey.contains("/brain/") || cacheKey.contains("/.gemini/")))) {
                    return baseMatches.first()
                }
            }
        }

        // Tier 1b: Harvest directly from active conversation steps & artifact snapshots (works offline & over Cloud Relay)
        val effectiveCascadeId = cascadeId?.takeIf { it.isNotBlank() } ?: chatStore.state.value.activeCascadeId
        lookupEmbedInLocalTrajectory(trimmed, cacheKey, targetBase, effectiveCascadeId)?.let { localHit ->
            cacheResolvedEmbedResource(trimmed, localHit)
            return localHit
        }

        val lower = trimmed.lowercase()
        if (lower.startsWith("data:")) {
            val decoded = ResolvedEmbedResource.decodeDataUri(trimmed) ?: return null
            cacheResolvedEmbedResource(trimmed, decoded)
            return decoded
        }

        if (lower.startsWith("https://") || lower.startsWith("http://")) {
            return ResolvedEmbedResource(
                uri = trimmed,
                normalizedPath = trimmed,
                mimeType = ResolvedEmbedResource.inferredMimeType(trimmed),
                textContent = null,
                binaryData = null,
                source = EmbedResourceSource.DIRECT_NETWORK,
            )
        }

        val conn = connectionStore.state.value
        if (conn.isNetworkingSuspended || !conn.isDeviceNetworkReachable) return null
        val client = connectionStore.activeClient() ?: return null
        val originUuid = conversationSyncStore.state.value.summaries
            .firstOrNull { it.cascadeId == effectiveCascadeId }
            ?.originInstanceUuid
        val fetched = try {
            client.fetchRemoteArtifactResource(
                uri = trimmed,
                cascadeId = effectiveCascadeId,
                instanceUuidOverride = originUuid,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (_: AntigravityRpcError.Unauthorized) {
            throw EmbedSignInException(isHostRefusal = client.channel != RemoteConnectionChannel.CLOUD_RELAY)
        } catch (_: Throwable) {
            null
        } ?: return null
        cacheResolvedEmbedResource(trimmed, fetched)
        return fetched
    }

    private fun lookupEmbedInLocalTrajectory(
        rawUri: String,
        normalizedTarget: String,
        targetBase: String,
        cascadeId: String,
    ): ResolvedEmbedResource? {
        fun matchesPath(candidateRaw: String): Boolean {
            val norm = ResolvedEmbedResource.normalizePath(candidateRaw)
            if (norm == normalizedTarget) return true
            if (targetBase.isEmpty()) return false
            val candBase = norm.trimEnd('/').substringAfterLast('/').lowercase()
            if (candBase != targetBase) return false
            return !normalizedTarget.startsWith("/") ||
                normalizedTarget.contains("/brain/") ||
                normalizedTarget.contains("/.gemini/") ||
                norm.endsWith("/$normalizedTarget")
        }

        val matchedArtifact = reviewStore.state.value.artifacts.firstOrNull {
            it.content.isNotEmpty() && matchesPath(it.artifactPath)
        }
        if (matchedArtifact != null) {
            return ResolvedEmbedResource(
                uri = rawUri,
                normalizedPath = normalizedTarget,
                mimeType = ResolvedEmbedResource.inferredMimeType(rawUri),
                textContent = matchedArtifact.content,
                binaryData = matchedArtifact.content.encodeToByteArray(),
                source = EmbedResourceSource.ARTIFACT_SNAPSHOT,
            )
        }

        val chatState = chatStore.state.value
        val stepLists = buildList {
            chatState.stepsByCascadeId[cascadeId]?.let { add(it) }
            val activeCid = chatState.activeCascadeId
            if (activeCid.isNotEmpty() && activeCid != cascadeId) {
                chatState.stepsByCascadeId[activeCid]?.let { add(it) }
            }
        }
        for (steps in stepLists) {
            for (step in steps.asReversed()) {
                val ca = step.codeAction
                val caContent = ca?.fileContent
                if (ca != null && !caContent.isNullOrEmpty() && matchesPath(ca.targetFileUri)) {
                    return ResolvedEmbedResource(
                        uri = rawUri,
                        normalizedPath = normalizedTarget,
                        mimeType = ResolvedEmbedResource.inferredMimeType(rawUri),
                        textContent = caContent,
                        binaryData = caContent.encodeToByteArray(),
                        source = EmbedResourceSource.TRAJECTORY_STEP,
                    )
                }
                val vf = step.viewFile
                val vfContent = vf?.fileContent
                if (vf != null && !vfContent.isNullOrEmpty() && matchesPath(vf.fileUri)) {
                    return ResolvedEmbedResource(
                        uri = rawUri,
                        normalizedPath = normalizedTarget,
                        mimeType = ResolvedEmbedResource.inferredMimeType(rawUri),
                        textContent = vfContent,
                        binaryData = vfContent.encodeToByteArray(),
                        source = EmbedResourceSource.TRAJECTORY_STEP,
                    )
                }
            }
        }
        return null
    }

    private suspend fun cacheResolvedEmbedResource(rawUri: String, resource: ResolvedEmbedResource) {
        embedResourceCacheMutex.withLock {
            if (embedResourceCache.size >= 48) {
                val oldestKey = embedResourceCache.keys.firstOrNull()
                if (oldestKey != null) embedResourceCache.remove(oldestKey)
            }
            val key = resource.normalizedPath.ifEmpty { rawUri }
            embedResourceCache[key] = resource
        }
    }

    @Throws(Throwable::class)
    public suspend fun repairStepDetailIfNeeded(
        stepIndex: Int,
        cascadeId: String = chatStore.state.value.activeCascadeId,
    ): CascadeStep? = repairStepDetailWithReason(
        stepIndex = stepIndex,
        cascadeId = cascadeId,
        reason = StepDetailRepairReason.USER_EXPANDED_TOOL,
    )

    /**
     * Repairs a single step's missing tool/approval detail with explicit priority & deferral:
     * - [StepDetailRepairReason.APPROVAL_VERIFICATION] and [StepDetailRepairReason.USER_EXPANDED_TOOL]
     *   execute immediately (approvals are always verified before user action).
     * - [StepDetailRepairReason.DEFERRED_TOOL_DETAIL] defers when no readable body has rendered yet
     *   while a foreground tail sync is active so readable body text paints first.
     */
    @Throws(Throwable::class)
    public suspend fun repairStepDetailWithReason(
        stepIndex: Int,
        cascadeId: String = chatStore.state.value.activeCascadeId,
        reason: StepDetailRepairReason = StepDetailRepairReason.DEFERRED_TOOL_DETAIL,
    ): CascadeStep? {
        if (isVerificationMode || cascadeId.isBlank() || stepIndex < 0) return null
        if (reason == StepDetailRepairReason.DEFERRED_TOOL_DETAIL) {
            val completeness = evaluateChatTimelineCompleteness(cascadeId)
            val isSyncInFlight = cascadeId in chatStore.state.value.inFlightForegroundSyncCascadeIds
            if (isSyncInFlight && !completeness.hasReadableBody) {
                return null
            }
        }
        val client = connectionStore.activeClient() ?: return null
        val summary = conversationSyncStore.state.value.summaries.firstOrNull { it.cascadeId == cascadeId }
        chatStore.setRepairingStepDetail(cascadeId, isRepairing = true, reason = reason)
        return try {
            val repaired = client.fetchSingleStepDetailJson(
                cascadeId = cascadeId,
                stepIndex = stepIndex,
                instanceUuidOverride = summary?.originInstanceUuid,
                allowCrossHostFailover = summary?.isCloud == true,
            ) ?: return null
            chatStore.replaceRepairedStep(cascadeId, repaired, reason = reason)
            repaired
        } finally {
            chatStore.setRepairingStepDetail(cascadeId, isRepairing = false)
        }
    }

    private fun parseElapsedSeconds(rawLabel: String?): Int {
        if (rawLabel.isNullOrBlank()) return 0
        var total = 0
        for (token in rawLabel.trim().split(' ')) {
            when {
                token.endsWith("h") -> total += (token.dropLast(1).toIntOrNull() ?: 0) * 3600
                token.endsWith("m") -> total += (token.dropLast(1).toIntOrNull() ?: 0) * 60
                token.endsWith("s") -> total += token.dropLast(1).toIntOrNull() ?: 0
            }
        }
        return total
    }

    public companion object {
        public const val DEFAULT_UNSENT_TOMBSTONE_TTL_MS: Long = 5_000L
        public const val DEFAULT_AUTOMATION_GUIDED_PROMPT: String =
            "Guide me through creating an automated task"
        private const val MAX_BACKGROUND_HYDRATE_COUNT: Int = 32
        private const val MAX_RECENT_STEP_PRELOAD_COUNT: Int = 8
        private const val MAX_CLOUD_RELAY_RECENT_STEP_PRELOAD_COUNT: Int = 12
        internal const val MAX_CLOUD_RELAY_PRELOAD_STEP_COUNT: Int = 120
        private const val CLOUD_RELAY_IDLE_STREAM_DEFER_MIN_STEPS: Int = 200
        private const val PRELOAD_RETRY_COOLDOWN_MS: Long = 30_000L
        private const val MAX_SLASH_CATALOG_SCOPES: Int = 12
        private const val SLASH_CATALOG_FRESH_MS: Long = 60_000L
        private const val SKILL_LIST_TRUSTED_MS: Long = 5 * 60_000L
        private const val SKILL_CHECK_TIMEOUT_MS: Long = 2_000L
        private const val SLASH_FAILURE_COOLDOWN_MS: Long = 1_500L
        private const val OFFLINE_HOST_RECHECK_MIN_INTERVAL_MS: Long = 5_000L
        private const val PEER_SYNC_RETRY_DELAY_MS: Long = 10_000L
        private const val HOST_KEY_PREFIX: String = "host:"
        private const val CLOUD_PEER_SYNC_KEY: String = "cloud"
        private const val APPROVAL_PRECHECK_MAX_WAIT_MS: Long = 2_500L

        /** How long an Allow is held off a request that replaced another one, so a double tap can't reach it. */
        internal const val UNREAD_REQUEST_HOLD_MS: Long = 1_000L

        /** Only long enough to pass an answer on from the lookup of a request to the decision about it. */
        private const val STEP_READ_REUSE_MS: Long = 2_000L

        /** Pause before reopening a stream whose connection was replaced. The guard limits how often that happens. */
        private const val REPLACED_CONNECTION_REOPEN_DELAY_MS: Long = 300L

        /**
         * Longest a page may keep downloading, as long as data keeps arriving. Prefetches get the same time,
         * because someone who scrolls up joins the prefetch that is already running.
         */
        private const val MAX_PAGE_TRANSFER_MS: Long = 25_000L
        public const val DEFAULT_PROACTIVE_COOKIE_RENEWAL_INTERVAL_MS: Long = 12L * 60L * 1_000L
        public const val DEFAULT_COOKIE_EXPIRY_LEAD_TIME_MS: Long = 60L * 60L * 1_000L
        public const val DEFAULT_EXPIRY_RETRY_COOLDOWN_MS: Long = 5L * 60L * 1_000L

        private const val DEMO_PULL_MS = 600L
        private const val STOPPED_SUBTITLE = "Stopped"

        public fun createEsddVerificationCoordinator(): AntigravityCoreCoordinator =
            EsddVerificationFixtures.createVerificationCoordinator()
    }
}
