import Foundation

/// Live network quality + per-host circuit snapshot bridged from KMP's
/// `AdaptiveNetworkQualityTracker` & `SmartHeartbeatCoordinator` so iOS and Android produce
/// identical window, concurrency, and probe decisions.
public struct KmpNetworkQualitySnapshot: Sendable, Equatable {
    public let tier: NetworkQualityTier
    public let controlEwmaRttMs: Int64
    public let controlRttSampleCount: Int
    public let ttfbEwmaMs: Int64
    public let throughputBytesPerSec: Int64
    public let timeoutRate: Double
    public let isTunnelDegraded: Bool
    public let circuitStateLabel: String
    public let budget: NetworkQualityBudget

    public var isCircuitOpen: Bool {
        circuitStateLabel == "circuit-open"
    }

    public init(
        tier: NetworkQualityTier,
        controlEwmaRttMs: Int64,
        controlRttSampleCount: Int,
        ttfbEwmaMs: Int64,
        throughputBytesPerSec: Int64,
        timeoutRate: Double,
        isTunnelDegraded: Bool,
        circuitStateLabel: String,
        budget: NetworkQualityBudget
    ) {
        self.tier = tier
        self.controlEwmaRttMs = controlEwmaRttMs
        self.controlRttSampleCount = controlRttSampleCount
        self.ttfbEwmaMs = ttfbEwmaMs
        self.throughputBytesPerSec = throughputBytesPerSec
        self.timeoutRate = timeoutRate
        self.isTunnelDegraded = isTunnelDegraded
        self.circuitStateLabel = circuitStateLabel
        self.budget = budget
    }
}

/// Strict fallback classification when KMP returns nil/empty or throws.
/// ONLY `.capabilityUnsupported` may attempt a verified Swift RPC fallback — `.emptyData` and
/// `.temporaryFailure` must NEVER trigger redundant duplicate Swift RPCs on top of KMP.
public enum KmpRpcFallbackReason: String, Sendable, Equatable {
    case emptyData = "EMPTY_DATA"
    case temporaryFailure = "TEMPORARY_FAILURE"
    case capabilityUnsupported = "CAPABILITY_UNSUPPORTED"

    public var allowsSwiftRpcFallback: Bool {
        self == .capabilityUnsupported
    }
}

/// Three-state result of `AntigravityKmpEnginePort.markRead(...)` mirroring KMP `MarkReadOutcome`.
/// Callers must clear Swift's persisted pending mark-read record ONLY on `.confirmed`, keep it
/// persisted on `.queuedPending`, and revert to unread on `.refused`.
public enum KmpMarkReadOutcome: String, Sendable, Equatable {
    case confirmed = "CONFIRMED"
    case queuedPending = "QUEUED_PENDING"
    case refused = "REFUSED"
}

/// Unified 3-clock SmartHeartbeat scheduling decision bridged from Shared KMP `SmartHeartbeatCoordinator`.
public struct SmartHeartbeatDecisionSnapshot: Sendable, Equatable {
    public let kindLabel: String
    public let nextDelayMs: Int64
    public let learnedIntervalSec: Int
    public let effectiveIntervalSec: Int
    public let triggerReason: String
    public let probeSourceLabel: String
    public let generation: Int64
    public let shouldRefreshRelayList: Bool
    public let shouldProbeTargetLiveness: Bool
    public let shouldVerifySessionSync: Bool
    public let requiredIdleWindowMs: Int64
    public let elapsedSinceLastRealEvidenceMs: Int64

    public var isSkipPassiveFresh: Bool { kindLabel == "skip-passive-fresh" }
    public var isProbeTargetE2e: Bool { kindLabel == "probe-target-e2e" }
    public var isProbeRelayListOnly: Bool { kindLabel == "probe-relay-list" }
    public var isVerifySessionStall: Bool { kindLabel == "verify-session-stall" }

    public init(
        kindLabel: String,
        nextDelayMs: Int64,
        learnedIntervalSec: Int,
        effectiveIntervalSec: Int,
        triggerReason: String,
        probeSourceLabel: String,
        generation: Int64,
        shouldRefreshRelayList: Bool = false,
        shouldProbeTargetLiveness: Bool = false,
        shouldVerifySessionSync: Bool = false,
        requiredIdleWindowMs: Int64 = 0,
        elapsedSinceLastRealEvidenceMs: Int64 = 0
    ) {
        self.kindLabel = kindLabel
        self.nextDelayMs = nextDelayMs
        self.learnedIntervalSec = learnedIntervalSec
        self.effectiveIntervalSec = effectiveIntervalSec
        self.triggerReason = triggerReason
        self.probeSourceLabel = probeSourceLabel
        self.generation = generation
        self.shouldRefreshRelayList = shouldRefreshRelayList
        self.shouldProbeTargetLiveness = shouldProbeTargetLiveness
        self.shouldVerifySessionSync = shouldVerifySessionSync
        self.requiredIdleWindowMs = requiredIdleWindowMs
        self.elapsedSinceLastRealEvidenceMs = elapsedSinceLastRealEvidenceMs
    }
}

/// Outcome returned by `AntigravityKmpEnginePort.sendMessage(...)` after KMP Durable Outbox + Ktor RPC dispatch.
public struct KmpSendMessageResult: Sendable, Equatable {
    public let resolvedCascadeId: String
    public let dispatchedLive: Bool
    public let queuedInOutbox: Bool
    public let errorMessage: String?
    public let hostOfflineDetected: Bool
    /// The answer was lost or could not be checked, so the host may have the message.
    public let deliveryOutcomeUnknown: Bool
    /// Nothing was sent, because the check before a retry found the message on the host or could not tell.
    public let endedByDeliveryCheck: Bool

    public init(
        resolvedCascadeId: String,
        dispatchedLive: Bool,
        queuedInOutbox: Bool,
        errorMessage: String? = nil,
        hostOfflineDetected: Bool = false,
        deliveryOutcomeUnknown: Bool = false,
        endedByDeliveryCheck: Bool = false
    ) {
        self.resolvedCascadeId = resolvedCascadeId
        self.dispatchedLive = dispatchedLive
        self.queuedInOutbox = queuedInOutbox
        self.errorMessage = errorMessage
        self.hostOfflineDetected = hostOfflineDetected
        self.deliveryOutcomeUnknown = deliveryOutcomeUnknown
        self.endedByDeliveryCheck = endedByDeliveryCheck
    }
}

/// Outcome returned by `AntigravityKmpEnginePort.replayPendingOutboxWithMigrations(...)`, including any
/// optimistic draft ID (`cas-*`) -> server `cascadeId` migrations so iOS can migrate active chats in place.
public struct KmpOutboxReplayResult: Sendable, Equatable {
    public let replayedCount: Int
    public let migratedCascadeIds: [String: String]

    public init(replayedCount: Int, migratedCascadeIds: [String: String] = [:]) {
        self.replayedCount = replayedCount
        self.migratedCascadeIds = migratedCascadeIds
    }
}

/// Snapshot of a single in-flight/queued outbox entry undergoing exponential backoff retries in KMP.
public struct KmpOutboxRetryInfo: Sendable, Equatable {
    public let cascadeId: String
    public let stepIndex: Int
    public let attemptCount: Int
    public let maxAttempts: Int
    public let nextRetryAt: Date?
    public let isRetryingNow: Bool
    public let lastErrorMessage: String?

    public init(
        cascadeId: String,
        stepIndex: Int,
        attemptCount: Int,
        maxAttempts: Int = 4,
        nextRetryAt: Date? = nil,
        isRetryingNow: Bool = false,
        lastErrorMessage: String? = nil
    ) {
        self.cascadeId = cascadeId
        self.stepIndex = stepIndex
        self.attemptCount = attemptCount
        self.maxAttempts = maxAttempts
        self.nextRetryAt = nextRetryAt
        self.isRetryingNow = isRetryingNow
        self.lastErrorMessage = lastErrorMessage
    }
}

/// Real-time snapshot of KMP `CascadeChatDomainStore` delivery state (outbox retry progress,
/// persisted failed sends, and background optimistic-ID migrations) bridged to Swift.
public struct KmpChatDeliveryStateSnapshot: Sendable, Equatable {
    public let pendingOutboxCount: Int
    public let failedSendsByCascadeId: [String: PersistedFailedSendRecord]
    public let retryingByCascadeId: [String: KmpOutboxRetryInfo]
    public let migratedCascadeIds: [String: String]

    public init(
        pendingOutboxCount: Int = 0,
        failedSendsByCascadeId: [String: PersistedFailedSendRecord] = [:],
        retryingByCascadeId: [String: KmpOutboxRetryInfo] = [:],
        migratedCascadeIds: [String: String] = [:]
    ) {
        self.pendingOutboxCount = pendingOutboxCount
        self.failedSendsByCascadeId = failedSendsByCascadeId
        self.retryingByCascadeId = retryingByCascadeId
        self.migratedCascadeIds = migratedCascadeIds
    }
}

/// Federated workspace + summary sync result returned by `AntigravityKmpEnginePort.refreshWorkspacesAndSummaries(...)`.
public struct KmpFederatedSyncResult: Sendable, Equatable {
    public let workspaces: [WorkspaceInfo]
    public let summaries: [CascadeSummary]
    public let cloudProjects: [ProjectWorkspace]
    public let cloudWarmingUp: Bool
    public let availableRelayInstances: [RelayInstanceInfo]
    public let succeededInstanceUuids: [String]
    public let cloudSucceeded: Bool
    public let latencyMs: Int
    public let hasMoreCloudPages: Bool
    public let authoritativeSummaryInstanceUuids: [String]?
    public let authoritativeWorkspaceInstanceUuids: [String]?
    /// Hosts the shared core refreshes in the background after returning. Absent here, but not missing.
    public let backgroundSyncInstanceUuids: [String]
    /// Same as `backgroundSyncInstanceUuids`, for Cloud.
    public let cloudSyncsInBackground: Bool

    public var effectiveAuthoritativeSummaryInstanceUuids: [String] {
        authoritativeSummaryInstanceUuids ?? succeededInstanceUuids
    }

    public var effectiveAuthoritativeWorkspaceInstanceUuids: [String] {
        authoritativeWorkspaceInstanceUuids ?? succeededInstanceUuids
    }

    public init(
        workspaces: [WorkspaceInfo],
        summaries: [CascadeSummary],
        cloudProjects: [ProjectWorkspace] = [],
        cloudWarmingUp: Bool = false,
        availableRelayInstances: [RelayInstanceInfo] = [],
        succeededInstanceUuids: [String] = [],
        cloudSucceeded: Bool = false,
        latencyMs: Int = 0,
        hasMoreCloudPages: Bool = false,
        authoritativeSummaryInstanceUuids: [String]? = nil,
        authoritativeWorkspaceInstanceUuids: [String]? = nil,
        backgroundSyncInstanceUuids: [String] = [],
        cloudSyncsInBackground: Bool = false
    ) {
        self.workspaces = workspaces
        self.summaries = summaries
        self.cloudProjects = cloudProjects
        self.cloudWarmingUp = cloudWarmingUp
        self.availableRelayInstances = availableRelayInstances
        self.succeededInstanceUuids = succeededInstanceUuids
        self.cloudSucceeded = cloudSucceeded
        self.latencyMs = latencyMs
        self.hasMoreCloudPages = hasMoreCloudPages
        self.authoritativeSummaryInstanceUuids = authoritativeSummaryInstanceUuids
        self.authoritativeWorkspaceInstanceUuids = authoritativeWorkspaceInstanceUuids
        self.backgroundSyncInstanceUuids = backgroundSyncInstanceUuids
        self.cloudSyncsInBackground = cloudSyncsInBackground
    }
}

/// Snapshot of KMP `ConnectionDomainStore.state` bridged to Swift so iOS UI & recovery loops
/// stay in lockstep with KMP's live online/offline reachability and `availableRelayInstances`.
public struct KmpConnectionStateSnapshot: Sendable, Equatable {
    public let hasPairedBackend: Bool
    public let isConnected: Bool
    public let isCloudOnline: Bool
    public let isConnecting: Bool
    public let requiresCloudSignIn: Bool
    public let statusText: String?
    public let errorText: String?
    public let activeHostInstanceId: String?
    public let activeHostName: String?
    public let activeHostIsOnline: Bool
    public let isCloudRelay: Bool
    public let availableRelayInstances: [RelayInstanceInfo]
    public let lastPingLatencyMs: Int?
    public let connectGeneration: Int64
    public let statusByHost: [String: HostBusinessSyncState]

    public init(
        hasPairedBackend: Bool,
        isConnected: Bool,
        isCloudOnline: Bool = false,
        isConnecting: Bool,
        requiresCloudSignIn: Bool = false,
        statusText: String? = nil,
        errorText: String? = nil,
        activeHostInstanceId: String? = nil,
        activeHostName: String? = nil,
        activeHostIsOnline: Bool = false,
        isCloudRelay: Bool = false,
        availableRelayInstances: [RelayInstanceInfo] = [],
        lastPingLatencyMs: Int? = nil,
        connectGeneration: Int64 = 0,
        statusByHost: [String: HostBusinessSyncState] = [:]
    ) {
        self.hasPairedBackend = hasPairedBackend
        self.isConnected = isConnected
        self.isCloudOnline = isCloudOnline
        self.isConnecting = isConnecting
        self.requiresCloudSignIn = requiresCloudSignIn
        self.statusText = statusText
        self.errorText = errorText
        self.activeHostInstanceId = activeHostInstanceId
        self.activeHostName = activeHostName
        self.activeHostIsOnline = activeHostIsOnline
        self.isCloudRelay = isCloudRelay
        self.availableRelayInstances = availableRelayInstances
        self.lastPingLatencyMs = lastPingLatencyMs
        self.connectGeneration = connectGeneration
        self.statusByHost = statusByHost
    }
}

/// Incremental real-time step and status update delivered by KMP `StreamAgentStateUpdates` or progressive sync.
public struct KmpLiveChatUpdate: Sendable, Equatable {
    public let cascadeId: String
    public let steps: [CascadeStep]
    public let totalLength: Int?
    public let runStatus: String?
    public let isSnapshotComplete: Bool
    public let pendingWaitingSteps: [CascadeStep]
    public let hasWaitingStepsUpdate: Bool
    public let pendingAgentMessages: [PendingAgentMessage]
    public let hasPendingAgentMessagesUpdate: Bool

    public init(
        cascadeId: String,
        steps: [CascadeStep],
        totalLength: Int? = nil,
        runStatus: String? = nil,
        isSnapshotComplete: Bool = false,
        pendingWaitingSteps: [CascadeStep] = [],
        hasWaitingStepsUpdate: Bool = false,
        pendingAgentMessages: [PendingAgentMessage] = [],
        hasPendingAgentMessagesUpdate: Bool = false
    ) {
        self.cascadeId = cascadeId
        self.steps = steps
        self.totalLength = totalLength
        self.runStatus = runStatus
        self.isSnapshotComplete = isSnapshotComplete
        self.pendingWaitingSteps = pendingWaitingSteps
        self.hasWaitingStepsUpdate = hasWaitingStepsUpdate
        self.pendingAgentMessages = pendingAgentMessages
        self.hasPendingAgentMessagesUpdate = hasPendingAgentMessagesUpdate
    }
}

/// How old a saved skill list may be before the computer is asked again. The download is several MB.
public enum SkillRead: Sendable, Equatable {
    /// Uses what is saved and never asks the computer.
    case savedOnly
    /// The user opened a page that shows skills.
    case opened
    /// The user asked for a refresh.
    case refresh
}

/// Dependency-inverted pure-Swift port for delegating core connection, conversation sync,
/// adaptive binary-first trajectory step loading (Binary Protobuf default + runtime JSON ceiling learning), and PC-side core interactions
/// (`StartCascade`, `SendUserCascadeMessage`, `HandleCascadeUserInteraction`, `CancelCascadeInvocation`)
/// to the Kotlin Multiplatform `AntigravityShared.xcframework` (`Ktor Darwin` + `SKIE` + `AntigravityCoreCoordinator`).
///
/// Keeping this protocol in `AntigravityData` ensures `PocketIonLiveActivity` (WidgetKit 30MB limit)
/// and `PocketIonShare` extensions never link the Kotlin/Native binary, while the main `PocketIon.app`
/// injects `KmpCoreEngineAdapter` at launch.
public protocol AntigravityKmpEnginePort: Sendable {
    var engineName: String { get }

    func connectDirectLan(
        endpointURLString: String,
        csrfToken: String,
        certSHA256: String?,
        hostName: String,
        isRestoringSavedSession: Bool
    ) async throws -> BackendHandshakeResult

    func connectCloudRelay(
        relayURLString: String,
        sessionCookie: String,
        authUser: String?,
        resolvedInstanceUuid: String?,
        relayApiKey: String?,
        hostName: String,
        isRestoringSavedSession: Bool,
        strictTargetMatch: Bool
    ) async throws -> BackendHandshakeResult

    func probeHostReachability(allowCrossHostFallback: Bool) async throws -> HostReachabilityProbeResult
    func probeHostReachability(allowCrossHostFallback: Bool, verifyEndToEnd: Bool) async throws -> HostReachabilityProbeResult
    func probeHostReachability(
        allowCrossHostFallback: Bool,
        verifyEndToEnd: Bool,
        deferOfflineTransition: Bool
    ) async throws -> HostReachabilityProbeResult

    func isRelayInstanceKnownLive(_ instanceUuid: String) async -> Bool
    func deleteRelayInstance(instanceUuid: String) async throws

    func refreshWorkspacesAndSummaries(
        hostScope: AgentsHostFilterScope,
        skipRelayListRefresh: Bool
    ) async throws -> KmpFederatedSyncResult

    func syncSteps(
        cascadeId: String,
        knownStepCount: Int,
        isCloud: Bool,
        instanceUuidOverride: String?
    ) async throws -> [CascadeStep]

    func forceSyncSteps(
        cascadeId: String,
        knownStepCount: Int,
        isCloud: Bool,
        instanceUuidOverride: String?
    ) async throws -> [CascadeStep]

    func refreshLatestSteps(
        cascadeId: String,
        knownStepCount: Int,
        isCloud: Bool,
        instanceUuidOverride: String?
    ) async throws -> [CascadeStep]

    func loadEarlierHistoryPage(
        cascadeId: String,
        beforeStepIndex: Int,
        pageSize: Int,
        knownStepCount: Int,
        isCloud: Bool,
        instanceUuidOverride: String?
    ) async throws -> [CascadeStep]

    /// Background-safe earlier history page for Apple Watch that works while iOS foreground
    /// networking is suspended without mutating iPhone's visible timeline or loading indicators.
    func loadWatchEarlierHistoryPage(
        cascadeId: String,
        beforeStepIndex: Int,
        pageSize: Int,
        knownStepCount: Int,
        isCloud: Bool,
        instanceUuidOverride: String?
    ) async throws -> [CascadeStep]

    /// Cache-only speculative earlier-history prefetch into KMP's range cache without mutating
    /// KMP's visible timeline state. Returns the newly prefetched steps for the requested window.
    func prefetchEarlierHistoryPageToCache(
        cascadeId: String,
        beforeStepIndex: Int,
        pageSize: Int,
        knownStepCount: Int,
        isCloud: Bool,
        instanceUuidOverride: String?,
        isPostEntryIdle: Bool
    ) async throws -> [CascadeStep]

    /// Cancels speculative prefetch waiters in KMP without cancelling shared explicit P1 waiters.
    func cancelSpeculativeHistoryPrefetch(
        cascadeId: String,
        reason: String
    )

    func fetchBinaryStepDelta(
        cascadeId: String,
        startIndex: Int,
        knownStepCount: Int,
        instanceUuidOverride: String?
    ) async throws -> [CascadeStep]

    func preloadSteps(
        cascadeId: String,
        knownStepCount: Int,
        isCloud: Bool,
        instanceUuidOverride: String?,
        requireRemoteRefresh: Bool
    ) async throws -> [CascadeStep]

    /// Tells the shared code which chat is open now. A chat shown from cache may need neither a step
    /// sync nor a live stream, so neither of those says it.
    func markChatOpened(cascadeId: String)

    var supportsNativeLiveChatStream: Bool { get }
    func startLiveChatStream(
        cascadeId: String,
        isCloud: Bool,
        instanceUuidOverride: String?
    )
    func historyExpansion(windowSize: Int, hiddenAtEdge: Int) -> Int?
    func trimHistorySubscription(cascadeId: String, keepFrom: Int)
    func stopLiveChatStream()
    func liveChatUpdatesStream() -> AsyncStream<KmpLiveChatUpdate>

    func startConversation(
        workspaceUri: String,
        initialPrompt: String,
        modelId: String,
        cloudProjectId: String?,
        isCloud: Bool,
        instanceUuidOverride: String?
    ) async throws -> String

    func startConversation(
        workspaceUri: String,
        initialPrompt: String,
        modelId: String,
        cloudProjectId: String?,
        isCloud: Bool,
        instanceUuidOverride: String?,
        localProjectId: String?
    ) async throws -> String

    func sendMessage(
        cascadeId: String,
        message: String,
        workspaceUri: String,
        attachments: [ComposerAttachmentChip],
        modelId: String,
        effort: ThinkingEffortLevel,
        mode: CascadeExecutionMode,
        agentPersona: String,
        isCloud: Bool,
        cloudProjectId: String?,
        permissionPreset: AgentPermissionPreset?,
        instanceUuidOverride: String?,
        isOptimisticDraft: Bool
    ) async throws -> KmpSendMessageResult

    func sendMessage(
        cascadeId: String,
        message: String,
        workspaceUri: String,
        attachments: [ComposerAttachmentChip],
        modelId: String,
        effort: ThinkingEffortLevel,
        mode: CascadeExecutionMode,
        agentPersona: String,
        isCloud: Bool,
        cloudProjectId: String?,
        permissionPreset: AgentPermissionPreset?,
        instanceUuidOverride: String?,
        isOptimisticDraft: Bool,
        localProjectId: String?,
        deliveryStrategy: MessageDeliveryStrategy
    ) async throws -> KmpSendMessageResult

    func sendMessage(
        cascadeId: String,
        message: String,
        workspaceUri: String,
        attachments: [ComposerAttachmentChip],
        modelId: String,
        effort: ThinkingEffortLevel,
        mode: CascadeExecutionMode,
        agentPersona: String,
        isCloud: Bool,
        cloudProjectId: String?,
        permissionPreset: AgentPermissionPreset?,
        instanceUuidOverride: String?,
        isOptimisticDraft: Bool,
        localProjectId: String?,
        deliveryStrategy: MessageDeliveryStrategy,
        clientMessageId: String?
    ) async throws -> KmpSendMessageResult

    var validatesRelayCommandBeforeWrite: Bool { get }
    func checkApprovalStep(cascadeId: String, sourceCascadeId: String, index: Int, origin: String?, isCloud: Bool) async throws -> CascadeStep?

    func resolveWaitingInteraction(
        step: CascadeStep,
        decision: InteractionDecision,
        workspaceUri: String?,
        instanceUuidOverride: String?
    ) async throws -> CascadeUserInteractionPayload

    func cancelActiveTurn(
        cascadeId: String,
        instanceUuidOverride: String?
    ) async throws

    func replayPendingOutbox(
        modelId: String,
        effort: ThinkingEffortLevel,
        mode: CascadeExecutionMode
    ) async -> Int

    func replayPendingOutboxWithMigrations(
        modelId: String,
        effort: ThinkingEffortLevel,
        mode: CascadeExecutionMode
    ) async -> KmpOutboxReplayResult

    func replayPendingOutboxNow(
        modelId: String,
        effort: ThinkingEffortLevel,
        mode: CascadeExecutionMode
    ) async -> KmpOutboxReplayResult

    func dismissFailedSend(cascadeId: String) async -> Bool

    func hydratePersistedDeliveryState() async -> Bool

    func chatDeliveryStateUpdatesStream() -> AsyncStream<KmpChatDeliveryStateSnapshot>

    func listAutomations(includeAllOnlineLocalHosts: Bool) async throws -> [AutomationItem]?

    func listAutomations(includeAllOnlineLocalHosts: Bool, targetInstanceUuid: String?) async throws -> [AutomationItem]?

    /// Like `listAutomations`, but also names the hosts whose automations could not be read.
    /// `isUserWaiting` asks also while a host recovers. A quiet read is left out then.
    func loadAutomations(
        includeAllOnlineLocalHosts: Bool,
        targetInstanceUuid: String?,
        isUserWaiting: Bool
    ) async throws -> AutomationListResult?

    func createAutomation(
        displayName: String,
        prompt: String,
        cronExpression: String,
        projectSlug: String,
        projectId: String?,
        allProjects: Bool,
        modelArg: String?,
        description: String,
        enableImmediately: Bool,
        instanceUuidOverride: String?
    ) async throws -> AutomationItem?

    func triggerAutomationNow(
        automationId: String,
        instanceUuidOverride: String?
    ) async throws -> Bool

    func fetchSidecarRunRecords(
        sidecarId: String,
        instanceUuidOverride: String?
    ) async throws -> [AutomationRunRecord]?

    func listCloudTriggerOptions() async throws -> CloudTriggerAuthState?

    func renewCloudTriggerCredentials(triggerIds: [String]) async throws -> CloudTriggerRenewCredentialsResult?

    func sendQueuedFollowUpToServer(
        cascadeId: String,
        text: String,
        attachments: [ComposerAttachmentChip],
        clientMessageId: String?,
        modelId: String,
        effort: ThinkingEffortLevel,
        mode: CascadeExecutionMode,
        agentPersona: String,
        isCloud: Bool,
        cloudProjectId: String?,
        permissionPreset: AgentPermissionPreset?,
        instanceUuidOverride: String?
    ) async throws -> Bool

    func deleteServerAgentMessage(
        cascadeId: String,
        messageId: String,
        isCloud: Bool,
        instanceUuidOverride: String?
    ) async throws -> Bool

    func reapOrphanedServerQueuedMessages(
        cascadeId: String,
        clientMessageId: String?,
        text: String,
        attachmentCount: Int,
        isCloud: Bool,
        instanceUuidOverride: String?
    ) async throws -> Int

    func switchToRelayInstance(_ instance: RelayInstanceInfo) async throws

    func syncSelectedHostScope(_ scope: AgentsHostFilterScope)

    func summaryUpdatesStream() -> AsyncStream<[CascadeSummary]>

    /// Real-time stream of KMP `ConversationSyncState.workspaces` changes (including background
    /// `ListProjects`/`ReadProject` local project rename enrichment).
    func workspaceUpdatesStream() -> AsyncStream<[WorkspaceInfo]>

    /// Real-time stream of KMP `ConnectionState` changes (`isConnected`, `activeHost`, `availableRelayInstances`).
    func connectionStateUpdatesStream() -> AsyncStream<KmpConnectionStateSnapshot>

    /// Keys (`host:<uuid>`) of the computers whose conversation list did not arrive when last asked for.
    var failedConversationListHostKeys: Set<String> { get }

    /// Monotonic KMP connect generation watermark used to discard stale buffered pre-handshake snapshots.
    var currentConnectGeneration: Int64 { get }

    /// Authoritative liveness of KMP's underlying `JetboxSubscribeToSummaries` push stream.
    var isSummaryStreamHealthy: Bool { get }

    /// `true` when KMP's summary push stream degraded after repeated weak-network failures
    /// and unary HTTP short-polling fallback is actively keeping conversations synced.
    var isUsingShortPollingFallback: Bool { get }

    /// Secret-redacted connection stability diagnostic report from KMP.
    var connectionDiagnosticsReport: String { get }
    func bindSwarmWorker(workerId: String, workerName: String, desktopUuid: String, hostName: String?)
    func recordChatOpenStage(cascadeId: String, stage: String)
    func beginLaunchOrResumeSession(triggerLabel: String, targetHostId: String?, cacheState: String)
    func markLaunchResumeMilestone(stage: String, targetHostId: String?, platformRelativeOffsetMs: Int64?)
    func recordLaunchResumeHydration(domain: String, succeeded: Bool, errorTag: String?)

    /// Evaluates the shared 3-clock SmartHeartbeat decision from KMP's `SmartHeartbeatCoordinator`.
    func evaluateSmartHeartbeatDecision(isReadingActiveChat: Bool) -> SmartHeartbeatDecisionSnapshot?

    /// Feeds an active idle-probe outcome back into KMP's Mars-inspired interval learner.
    func recordSmartHeartbeatIdleProbeOutcome(
        isSuccess: Bool,
        elapsedSinceLastRealEvidenceMs: Int64,
        requiredIdleWindowMs: Int64,
        isExcludedSample: Bool
    )

    /// Notifies KMP's shared scheduler whether the host picker UI is currently open.
    func setHostPickerVisible(_ visible: Bool)

    /// Records observed progress on an active conversation for Clock 3 (session sync watchdog).
    func recordActiveChatProgress(cascadeId: String)

    /// Runtime-discovered per-host capability profiles observed by the active KMP transport client.
    func allCapabilityProfiles() async -> [String: HostCapabilityProfile]

    /// `true` when KMP's active transport client observes weak-network EWMA RTT / congestion.
    func isWeakNetworkLink() async -> Bool

    /// Live KMP network quality & per-host circuit snapshot (RTT, TTFB, timeout rate, tunnel degraded, budget).
    func currentNetworkQualitySnapshot(targetHostId: String?) async -> KmpNetworkQualitySnapshot?

    /// Per-host 4-state circuit breaker admission check (`HEALTHY` / `SHEDDING` / `CIRCUIT_OPEN` / `HALF_OPEN`).
    func shouldAdmitRequest(hostId: String?, isInteractiveOrEssential: Bool) -> Bool

    /// Current anonymized circuit state label for `hostId` (`"healthy"`, `"shedding"`, `"circuit-open"`, `"half-open"`).
    func hostCircuitStateLabel(hostId: String?) -> String

    /// Explicit user reconnect signal transitioning `CIRCUIT_OPEN -> HALF_OPEN` for immediate E2E probe.
    func notifyExplicitUserReconnect(hostId: String?)

    /// Indicates whether the KMP engine natively handles these auxiliary metadata RPCs so Swift
    /// distinguishes `EMPTY_DATA` / `TEMPORARY_FAILURE` from `CAPABILITY_UNSUPPORTED`.
    var supportsNativeModelCatalog: Bool { get }
    var supportsNativeRepoBranches: Bool { get }
    var supportsNativeAutomations: Bool { get }
    var supportsNativeUserProfile: Bool { get }
    var supportsNativeTurnDiff: Bool { get }
    var supportsNativeBackgroundTaskList: Bool { get }

    /// Notifies KMP of OS memory pressure (`0` normal, `1` moderate, `2` critical) so rebuildable
    /// caches drop first and value-tiered step-window trimming runs without evicting Running/Unread.
    func handleMemoryPressure(levelCode: Int)

    /// Indicates whether the KMP `ConnectionDomainStore` currently holds an initialized transport client.
    /// When `false` after an interrupted/timed-out handshake, iOS recovery paths must re-establish via
    /// `restoreSavedBackendSession()` instead of probing a nil KMP client.
    var hasActiveBackendClient: Bool { get }

    func onBackground()
    func onForeground() async
    func ensureSummaryStreamRunning(forceRestart: Bool) async -> Bool
    func stopSummaryStream()
    func resetTransportConnectionPool(reason: String, force: Bool) async
    func renewCloudSessionIfStale(force: Bool) async -> Bool
    func disconnectAndClearCredentials() async

    /// Fetches the real signed-in user's greeting display name via KMP `GetUserStatus` (`refreshUserProfile`).
    func fetchUserDisplayName() async -> String?

    /// Fetches the live account model catalog, disabled/tier-locked models, and quota via KMP
    /// (`GetUserStatus` / `GetCascadeModelConfigData` / `GetCascadeModelConfigs` / `GetAvailableModels` / Cloud `ListAvailableModels`).
    func fetchModelCatalog(forceRefresh: Bool) async -> AntigravityRPCClient.LiveModelCatalogResult?
    func fetchModelCatalog(forceRefresh: Bool, preferCloud: Bool) async -> AntigravityRPCClient.LiveModelCatalogResult?
    func fetchModelCatalog(
        forceRefresh: Bool,
        preferCloud: Bool,
        userInitiated: Bool
    ) async -> AntigravityRPCClient.LiveModelCatalogResult?

    /// Checks for a newer PocketIon release via KMP (iTunes Lookup for App Store, GitHub Releases for TestFlight/dev).
    func checkForAppUpdate(
        currentVersion: String,
        channel: AppDistributionChannel,
        iosAppStoreId: String,
        forceRefresh: Bool
    ) async -> AppUpdateCheckResult?

    /// Resolves live GitHub Pull Request states (`OPEN` / `DRAFT` / `MERGED` / `CLOSED`) via KMP.
    func resolveGitHubPullRequests(
        _ pullRequests: [GitHubPullRequestInfo],
        forceRefresh: Bool
    ) async -> [GitHubPullRequestInfo]

    /// Resolves a host-local `file://` image/artifact URI, `data:` URI, or remote resource via KMP
    /// (`ReadFile` / `ReadArtifactFile` / `GetArtifactSnapshots` / `GetRevisionArtifact`).
    /// Throws `AntigravityRPCError.unauthorized` if it can't be had because the sign-in was refused.
    func resolveEmbedResource(
        uri: String,
        cascadeId: String?
    ) async throws -> ResolvedEmbedResource?

    /// Fetches the next 2 MB byte chunk of a truncated remote file starting at `offset` via KMP `ReadFile`.
    func fetchEmbedResourceChunk(
        uri: String,
        offset: Int64,
        cascadeId: String?
    ) async -> ResolvedEmbedResource?

    /// Strictly lazy-loaded `/swarm` board refresh backed by KMP's bounded LRU + monotonic-TTL cache.
    func refreshSwarmBoard(
        cascadeId: String,
        forceRefresh: Bool
    ) async -> SwarmBoardPayload?

    /// Why the last `refreshSwarmBoard` of this conversation didn't get an answer. `nil`: it got one, with a swarm or without.
    func swarmBoardFailure(cascadeId: String) async -> SheetListFailure?

    /// Zero-network L1 projection when activating a conversation's cached Swarm board.
    func activateSwarmForConversation(cascadeId: String) async

    /// Marks a Pull Request as opened externally so foreground return forces a fresh status check.
    func markPullRequestOpenedExternally(_ pullRequest: GitHubPullRequestInfo)

    /// Indicates whether the KMP engine natively synchronizes conversation pin state to Cloud/Desktop.
    var supportsNativePinSync: Bool { get }

    /// Indicates whether the KMP engine owns a real durable outbox (`CascadeChatDomainStore`) so Swift
    /// must not shadow or retain duplicate entries in `outbox_queue.json`.
    var supportsNativeDurableOutbox: Bool { get }

    /// Synchronizes `autoPinOnMessage` preference into the shared KMP coordinator.
    func setAutoPinOnMessage(_ enabled: Bool)

    /// Updates and synchronizes conversation pin state via the shared KMP coordinator.
    func pinConversation(
        cascadeId: String,
        isPinned: Bool,
        instanceUuidOverride: String?
    ) async throws

    /// Renames a conversation via the shared KMP coordinator.
    func renameConversation(
        cascadeId: String,
        newTitle: String,
        instanceUuidOverride: String?
    ) async throws

    /// Synchronizes conversation read/unread state via the shared KMP coordinator.
    func setConversationUnread(
        cascadeId: String,
        isUnread: Bool,
        instanceUuidOverride: String?
    ) async throws

    /// Synchronizes batched conversation read/unread state via the shared KMP coordinator.
    func setConversationsUnreadBatch(
        cascadeIds: [String],
        isUnread: Bool,
        instanceUuidOverride: String?
    ) async throws

    /// Updates which conversation is currently visible in the foreground so replies settling while
    /// open stay read and sync `lastUserViewTime` back to the host.
    func setForegroundViewedCascadeId(_ cascadeId: String?)

    /// Marks an opened/viewed conversation as read in KMP and syncs `lastUserViewTime` to the host
    /// without reverting local read state on legacy host refusal.
    func syncConversationViewed(
        cascadeId: String,
        instanceUuidOverride: String?
    ) async throws -> KmpMarkReadOutcome

    /// Idempotently marks a conversation read via the shared KMP coordinator.
    func markRead(
        cascadeId: String,
        instanceUuidOverride: String?
    ) async throws -> KmpMarkReadOutcome

    /// Archives or unarchives a conversation via the shared KMP coordinator.
    func setConversationArchived(
        cascadeId: String,
        isArchived: Bool,
        instanceUuidOverride: String?
    ) async throws

    /// Permanently deletes a conversation via the shared KMP coordinator.
    func deleteConversation(
        cascadeId: String,
        instanceUuidOverride: String?
    ) async throws

    /// Indicates whether the KMP engine natively fetches and toggles remote Customizations/Plugins.
    var supportsNativeCustomizations: Bool { get }

    /// Fetches real remote installed plugins and custom agents via KMP (`GetAllPlugins` + `GetAllCustomAgentConfigs`).
    func fetchCustomizationsCatalog(
        workspaceUris: [String],
        instanceUuidOverride: String?
    ) async throws -> CustomizationsCatalog

    /// `fetchCustomizationsCatalog` with a limit on how old its skills may be. `onPartialCatalog` gets the page
    /// with saved skills (or none) while a new skill list, which can be several MB, still downloads.
    func fetchCustomizationsCatalog(
        workspaceUris: [String],
        instanceUuidOverride: String?,
        skillRead: SkillRead,
        onPartialCatalog: (@Sendable (CustomizationsCatalog) -> Void)?
    ) async throws -> CustomizationsCatalog

    /// Fetches Cloud Remote Plugins via KMP Direct OnePlatform (`ListPlugins` + `ListInstalledPlugins`).
    func fetchCloudCustomizationsCatalog() async throws -> CustomizationsCatalog

    /// The `/` list with the skills saved on the phone. Asks no computer, so it also works without a connection.
    func savedSlashCommands(workspaceUris: [String], instanceUuidOverride: String?) async -> [SlashCommandItem]?

    /// Fetches live Desktop slash commands via KMP (`GetSlashCommands` + `GetAllSkills` + `GetAllWorkflows` + `ListMcpPrompts`).
    func fetchSlashCommands(
        workspaceUris: [String],
        cascadeId: String?,
        instanceUuidOverride: String?
    ) async throws -> [SlashCommandItem]?

    /// Fetches live Desktop slash commands via KMP with optional interactive priority (`userInitiated`).
    func fetchSlashCommands(
        workspaceUris: [String],
        cascadeId: String?,
        instanceUuidOverride: String?,
        userInitiated: Bool
    ) async throws -> [SlashCommandItem]?

    /// Progressive & diagnostic variant returning partial primary-failure state and streaming partial updates.
    func fetchSlashCommandsDetailed(
        workspaceUris: [String],
        cascadeId: String?,
        instanceUuidOverride: String?,
        userInitiated: Bool,
        onPartialCommands: (@Sendable ([SlashCommandItem]) -> Void)?
    ) async throws -> AntigravityRPCClient.SlashCommandDiscoveryResult

    /// `fetchSlashCommandsDetailed` that may answer from the engine's per-workspace catalog when it is
    /// younger than 60s; `force == true` always asks the host.
    func fetchSlashCommandsDetailed(
        workspaceUris: [String],
        cascadeId: String?,
        instanceUuidOverride: String?,
        force: Bool,
        userInitiated: Bool,
        onPartialCommands: (@Sendable ([SlashCommandItem]) -> Void)?
    ) async throws -> AntigravityRPCClient.SlashCommandDiscoveryResult

    /// Toggles an installed plugin's enabled state on hosts supporting `TogglePlugin`.
    func togglePlugin(
        pluginId: String,
        isEnabled: Bool,
        instanceUuidOverride: String?
    ) async throws

    /// Dispatches assistant response thumbs-up / thumbs-down feedback via the shared KMP coordinator.
    func submitStepFeedback(
        cascadeId: String,
        stepIndex: Int,
        feedback: MessageFeedbackKind?,
        modelName: String,
        executionId: String,
        isCloud: Bool,
        instanceUuidOverride: String?
    ) async throws

    /// Forks a conversation at `forkAtStepIndex` via the shared KMP coordinator.
    func forkConversation(
        cascadeId: String,
        forkAtStepIndex: Int,
        target: ForkConversationTarget,
        isCloud: Bool,
        instanceUuidOverride: String?
    ) async throws -> ForkConversationResult?

    /// Fetches Git branches for a single local repository on demand (`GetRepoInfos`).
    func fetchRepoBranches(
        repoUri: String,
        instanceUuidOverride: String?,
        forceRefresh: Bool
    ) async throws -> RepoBranchesSnapshot?

    /// Why the last `fetchRepoBranches` brought nothing. `nil`: it did, or the folder has no repository.
    func repoBranchFailure(repoUri: String, instanceUuid: String?) -> SheetListFailure?

    /// Fetches lightweight per-turn changed-file statistics via KMP (`GetTurnDiff(stats_only = true)`).
    func getTurnChanges(
        cascadeId: String,
        stepIndex: Int,
        instanceUuidOverride: String?,
        isCloudHint: Bool
    ) async throws -> TurnChangesSummary

    /// Fetches full file diffs for a conversation or scoped turn via KMP (`GetTrajectoryFileDiffs` / `GetTurnDiff`).
    func getTurnDiff(
        cascadeId: String,
        turnNumber: Int?,
        compareMode: DiffCompareMode,
        instanceUuidOverride: String?,
        stepIndex: Int?,
        isCloudHint: Bool,
        fileUris: [String]
    ) async throws -> [FilePatchDiff]

    /// Lists active background tasks for `conversationId` via KMP (`ListBackgroundTasks`).
    func listRunningTasks(
        conversationId: String,
        instanceUuid: String?
    ) async throws -> [BackgroundTaskItem]

    /// Creates an isolated Git worktree from `baseBranchName` (`CreateWorktree`).
    func createWorktree(
        repoUri: String,
        baseBranchName: String,
        promptText: String?,
        instanceUuidOverride: String?
    ) async throws -> CreateWorktreeResult?

    /// Searches workspace files on the paired Desktop host (`SearchWorkspaceFiles`).
    func searchWorkspaceFiles(
        query: String,
        workspaceUri: String?,
        isCloudSession: Bool,
        instanceUuidOverride: String?,
        limit: Int
    ) async throws -> WorkspaceFileSearchResult

    /// Browses immediate directories and files of a workspace directory (`ReadDir`).
    func browseWorkspaceDirectory(
        directoryPath: String,
        workspaceRootUri: String?,
        isCloudSession: Bool,
        instanceUuidOverride: String?,
        forceRefresh: Bool
    ) async throws -> WorkspaceFileSearchResult?

    /// `searchWorkspaceFiles` that reports known rows at once and more as each host answer arrives.
    /// Failed searches keep the known rows next to the error.
    func searchWorkspaceFilesWithProgress(
        query: String,
        workspaceUri: String?,
        isCloudSession: Bool,
        instanceUuidOverride: String?,
        limit: Int,
        previousFiles: [WorkspaceFileSearchItem],
        typingDebounceMs: Int,
        onPartialResult: @escaping @Sendable (WorkspaceFileSearchResult) -> Void
    ) async throws -> WorkspaceFileSearchResult

    /// `browseWorkspaceDirectory` that reports the last known listing at once, then refreshes it.
    func browseWorkspaceDirectoryWithProgress(
        directoryPath: String,
        workspaceRootUri: String?,
        isCloudSession: Bool,
        instanceUuidOverride: String?,
        forceRefresh: Bool,
        onCachedResult: @escaping @Sendable (WorkspaceFileSearchResult) -> Void
    ) async throws -> WorkspaceFileSearchResult?

    /// Indicates whether the KMP engine natively synchronizes global and per-conversation permission settings.
    var supportsNativePermissionSync: Bool { get }

    /// Fetches synced `This Computer` (`JetboxReadUserConfig`/`JetboxSubscribeToState`) and
    /// `Remote` (`GetPermissionSettings`) permission presets from the paired Desktop host.
    func fetchSyncedPermissionSettings(
        instanceUuidOverride: String?
    ) async throws -> SyncedPermissionSettingsSnapshot?

    /// The language the engine puts its own failures into (`PermissionPresetWriteResult.errorMessage`).
    func setAppLanguage(_ language: AppLanguage)

    /// Writes the synced global permission preset (`JetboxWriteState` / `UpdatePermissionSettings`).
    func updateGlobalPermissionPreset(
        _ preset: AgentPermissionPreset,
        isRemote: Bool,
        instanceUuidOverride: String?
    ) async throws -> PermissionPresetWriteResult

    /// Updates a conversation's `annotations.permissionPreset` via `UpdateConversationAnnotations`.
    func updateConversationPermissionPreset(
        cascadeId: String?,
        preset: AgentPermissionPreset,
        isRemote: Bool,
        instanceUuidOverride: String?
    ) async throws -> PermissionPresetWriteResult

    /// Zero-secret stage-by-stage diagnostic breadcrumb from the active or latest KMP handshake attempt.
    var lastHandshakeDiagnostic: String { get }

    /// Cancels any in-flight KMP handshake coroutine and resets connecting state immediately.
    func cancelPendingConnectionAttempt()
}

public extension AntigravityKmpEnginePort {
    var validatesRelayCommandBeforeWrite: Bool { false }
    func checkApprovalStep(cascadeId: String, sourceCascadeId: String, index: Int, origin: String?, isCloud: Bool) async throws -> CascadeStep? { nil }

    func loadEarlierHistoryPage(
        cascadeId: String,
        beforeStepIndex: Int,
        pageSize: Int,
        knownStepCount: Int,
        isCloud: Bool,
        instanceUuidOverride: String?
    ) async throws -> [CascadeStep] {
        try await forceSyncSteps(
            cascadeId: cascadeId,
            knownStepCount: knownStepCount,
            isCloud: isCloud,
            instanceUuidOverride: instanceUuidOverride
        )
    }

    func loadWatchEarlierHistoryPage(
        cascadeId: String,
        beforeStepIndex: Int,
        pageSize: Int,
        knownStepCount: Int,
        isCloud: Bool,
        instanceUuidOverride: String?
    ) async throws -> [CascadeStep] {
        try await loadEarlierHistoryPage(
            cascadeId: cascadeId,
            beforeStepIndex: beforeStepIndex,
            pageSize: pageSize,
            knownStepCount: knownStepCount,
            isCloud: isCloud,
            instanceUuidOverride: instanceUuidOverride
        )
    }

    func prefetchEarlierHistoryPageToCache(
        cascadeId: String,
        beforeStepIndex: Int,
        pageSize: Int,
        knownStepCount: Int,
        isCloud: Bool,
        instanceUuidOverride: String?,
        isPostEntryIdle: Bool
    ) async throws -> [CascadeStep] {
        _ = isPostEntryIdle
        return try await loadEarlierHistoryPage(
            cascadeId: cascadeId,
            beforeStepIndex: beforeStepIndex,
            pageSize: pageSize,
            knownStepCount: knownStepCount,
            isCloud: isCloud,
            instanceUuidOverride: instanceUuidOverride
        )
    }

    func cancelSpeculativeHistoryPrefetch(
        cascadeId: String,
        reason: String
    ) {
        _ = cascadeId
        _ = reason
    }
    var lastHandshakeDiagnostic: String { "" }
    func cancelPendingConnectionAttempt() {}
    var supportsNativePinSync: Bool { false }
    var supportsNativeDurableOutbox: Bool { false }
    var supportsNativeCustomizations: Bool { false }
    var supportsNativePermissionSync: Bool { false }
    func setAppLanguage(_ language: AppLanguage) { _ = language }
    func fetchSyncedPermissionSettings(
        instanceUuidOverride: String?
    ) async throws -> SyncedPermissionSettingsSnapshot? { nil }
    func updateGlobalPermissionPreset(
        _ preset: AgentPermissionPreset,
        isRemote: Bool,
        instanceUuidOverride: String?
    ) async throws -> PermissionPresetWriteResult {
        PermissionPresetWriteResult(succeeded: false)
    }
    func updateConversationPermissionPreset(
        cascadeId: String?,
        preset: AgentPermissionPreset,
        isRemote: Bool,
        instanceUuidOverride: String?
    ) async throws -> PermissionPresetWriteResult {
        PermissionPresetWriteResult(succeeded: false)
    }
    func fetchCustomizationsCatalog(
        workspaceUris: [String],
        instanceUuidOverride: String?
    ) async throws -> CustomizationsCatalog {
        CustomizationsCatalog.empty
    }
    func fetchCustomizationsCatalog(
        workspaceUris: [String],
        instanceUuidOverride: String?,
        skillRead: SkillRead,
        onPartialCatalog: (@Sendable (CustomizationsCatalog) -> Void)?
    ) async throws -> CustomizationsCatalog {
        try await fetchCustomizationsCatalog(workspaceUris: workspaceUris, instanceUuidOverride: instanceUuidOverride)
    }
    func fetchCloudCustomizationsCatalog() async throws -> CustomizationsCatalog {
        CustomizationsCatalog(isCloudCatalog: true)
    }
    func savedSlashCommands(workspaceUris: [String], instanceUuidOverride: String?) async -> [SlashCommandItem]? {
        nil
    }
    func fetchSlashCommands(
        workspaceUris: [String],
        cascadeId: String?,
        instanceUuidOverride: String?
    ) async throws -> [SlashCommandItem]? {
        nil
    }
    func fetchSlashCommands(
        workspaceUris: [String],
        cascadeId: String?,
        instanceUuidOverride: String?,
        userInitiated: Bool
    ) async throws -> [SlashCommandItem]? {
        _ = userInitiated
        return try await fetchSlashCommands(
            workspaceUris: workspaceUris,
            cascadeId: cascadeId,
            instanceUuidOverride: instanceUuidOverride
        )
    }
    func fetchSlashCommandsDetailed(
        workspaceUris: [String],
        cascadeId: String?,
        instanceUuidOverride: String?,
        userInitiated: Bool,
        onPartialCommands: (@Sendable ([SlashCommandItem]) -> Void)?
    ) async throws -> AntigravityRPCClient.SlashCommandDiscoveryResult {
        _ = onPartialCommands
        let cmds = try await fetchSlashCommands(
            workspaceUris: workspaceUris,
            cascadeId: cascadeId,
            instanceUuidOverride: instanceUuidOverride,
            userInitiated: userInitiated
        )
        return AntigravityRPCClient.SlashCommandDiscoveryResult(
            commands: cmds,
            hasPartialPrimaryFailure: cmds == nil
        )
    }
    func fetchSlashCommandsDetailed(
        workspaceUris: [String],
        cascadeId: String?,
        instanceUuidOverride: String?,
        force: Bool,
        userInitiated: Bool,
        onPartialCommands: (@Sendable ([SlashCommandItem]) -> Void)?
    ) async throws -> AntigravityRPCClient.SlashCommandDiscoveryResult {
        _ = force
        return try await fetchSlashCommandsDetailed(
            workspaceUris: workspaceUris,
            cascadeId: cascadeId,
            instanceUuidOverride: instanceUuidOverride,
            userInitiated: userInitiated,
            onPartialCommands: onPartialCommands
        )
    }
    func togglePlugin(
        pluginId: String,
        isEnabled: Bool,
        instanceUuidOverride: String?
    ) async throws {}
    func searchWorkspaceFiles(
        query: String,
        workspaceUri: String?,
        isCloudSession: Bool,
        instanceUuidOverride: String?,
        limit: Int
    ) async throws -> WorkspaceFileSearchResult {
        .empty
    }
    func browseWorkspaceDirectory(
        directoryPath: String,
        workspaceRootUri: String?,
        isCloudSession: Bool,
        instanceUuidOverride: String?,
        forceRefresh: Bool
    ) async throws -> WorkspaceFileSearchResult? {
        nil
    }
    func searchWorkspaceFilesWithProgress(
        query: String,
        workspaceUri: String?,
        isCloudSession: Bool,
        instanceUuidOverride: String?,
        limit: Int,
        previousFiles: [WorkspaceFileSearchItem],
        typingDebounceMs: Int,
        onPartialResult: @escaping @Sendable (WorkspaceFileSearchResult) -> Void
    ) async throws -> WorkspaceFileSearchResult {
        if typingDebounceMs > 0 { try await Task.sleep(for: .milliseconds(typingDebounceMs)) }
        return try await searchWorkspaceFiles(
            query: query,
            workspaceUri: workspaceUri,
            isCloudSession: isCloudSession,
            instanceUuidOverride: instanceUuidOverride,
            limit: limit
        )
    }
    func browseWorkspaceDirectoryWithProgress(
        directoryPath: String,
        workspaceRootUri: String?,
        isCloudSession: Bool,
        instanceUuidOverride: String?,
        forceRefresh: Bool,
        onCachedResult: @escaping @Sendable (WorkspaceFileSearchResult) -> Void
    ) async throws -> WorkspaceFileSearchResult? {
        try await browseWorkspaceDirectory(
            directoryPath: directoryPath,
            workspaceRootUri: workspaceRootUri,
            isCloudSession: isCloudSession,
            instanceUuidOverride: instanceUuidOverride,
            forceRefresh: forceRefresh
        )
    }
    func setAutoPinOnMessage(_ enabled: Bool) {}
    func pinConversation(
        cascadeId: String,
        isPinned: Bool,
        instanceUuidOverride: String?
    ) async throws {}
    func renameConversation(
        cascadeId: String,
        newTitle: String,
        instanceUuidOverride: String?
    ) async throws {}
    func setConversationUnread(
        cascadeId: String,
        isUnread: Bool,
        instanceUuidOverride: String?
    ) async throws {}
    func setConversationsUnreadBatch(
        cascadeIds: [String],
        isUnread: Bool,
        instanceUuidOverride: String?
    ) async throws {
        for cid in cascadeIds {
            try await setConversationUnread(
                cascadeId: cid,
                isUnread: isUnread,
                instanceUuidOverride: instanceUuidOverride
            )
        }
    }
    func setForegroundViewedCascadeId(_ cascadeId: String?) {}
    func syncConversationViewed(
        cascadeId: String,
        instanceUuidOverride: String?
    ) async throws -> KmpMarkReadOutcome {
        try await setConversationUnread(
            cascadeId: cascadeId,
            isUnread: false,
            instanceUuidOverride: instanceUuidOverride
        )
        return .confirmed
    }
    func markRead(
        cascadeId: String,
        instanceUuidOverride: String?
    ) async throws -> KmpMarkReadOutcome {
        try await setConversationUnread(
            cascadeId: cascadeId,
            isUnread: false,
            instanceUuidOverride: instanceUuidOverride
        )
        return .confirmed
    }
    func setConversationArchived(
        cascadeId: String,
        isArchived: Bool,
        instanceUuidOverride: String?
    ) async throws {}
    func deleteConversation(
        cascadeId: String,
        instanceUuidOverride: String?
    ) async throws {}
    func submitStepFeedback(
        cascadeId: String,
        stepIndex: Int,
        feedback: MessageFeedbackKind?,
        modelName: String,
        executionId: String,
        isCloud: Bool,
        instanceUuidOverride: String?
    ) async throws {}
    func forkConversation(
        cascadeId: String,
        forkAtStepIndex: Int,
        target: ForkConversationTarget,
        isCloud: Bool,
        instanceUuidOverride: String?
    ) async throws -> ForkConversationResult? { nil }
    func fetchRepoBranches(
        repoUri: String,
        instanceUuidOverride: String?,
        forceRefresh: Bool
    ) async throws -> RepoBranchesSnapshot? { nil }
    func repoBranchFailure(repoUri: String, instanceUuid: String?) -> SheetListFailure? { nil }
    func getTurnChanges(
        cascadeId: String,
        stepIndex: Int,
        instanceUuidOverride: String?,
        isCloudHint: Bool
    ) async throws -> TurnChangesSummary {
        TurnChangesSummary(cascadeId: cascadeId, requestStepIndex: stepIndex)
    }
    func getTurnDiff(
        cascadeId: String,
        turnNumber: Int?,
        compareMode: DiffCompareMode,
        instanceUuidOverride: String?,
        stepIndex: Int?,
        isCloudHint: Bool,
        fileUris: [String]
    ) async throws -> [FilePatchDiff] { [] }
    func listRunningTasks(
        conversationId: String,
        instanceUuid: String?
    ) async throws -> [BackgroundTaskItem] { [] }
    func createWorktree(
        repoUri: String,
        baseBranchName: String,
        promptText: String?,
        instanceUuidOverride: String?
    ) async throws -> CreateWorktreeResult? { nil }
    func fetchUserDisplayName() async -> String? { nil }
    func fetchModelCatalog(forceRefresh: Bool) async -> AntigravityRPCClient.LiveModelCatalogResult? { nil }
    func fetchModelCatalog(forceRefresh: Bool, preferCloud: Bool) async -> AntigravityRPCClient.LiveModelCatalogResult? {
        await fetchModelCatalog(forceRefresh: forceRefresh)
    }
    func fetchModelCatalog(
        forceRefresh: Bool,
        preferCloud: Bool,
        userInitiated: Bool
    ) async -> AntigravityRPCClient.LiveModelCatalogResult? {
        await fetchModelCatalog(forceRefresh: forceRefresh, preferCloud: preferCloud)
    }
    func checkForAppUpdate(
        currentVersion: String,
        channel: AppDistributionChannel,
        iosAppStoreId: String,
        forceRefresh: Bool
    ) async -> AppUpdateCheckResult? { nil }
    func resolveGitHubPullRequests(
        _ pullRequests: [GitHubPullRequestInfo],
        forceRefresh: Bool
    ) async -> [GitHubPullRequestInfo] { [] }
    func markPullRequestOpenedExternally(_ pullRequest: GitHubPullRequestInfo) {}

    func sendMessage(
        cascadeId: String,
        message: String,
        workspaceUri: String,
        attachments: [ComposerAttachmentChip],
        modelId: String,
        effort: ThinkingEffortLevel,
        mode: CascadeExecutionMode,
        agentPersona: String,
        isCloud: Bool,
        cloudProjectId: String?,
        permissionPreset: AgentPermissionPreset?,
        instanceUuidOverride: String?,
        isOptimisticDraft: Bool,
        localProjectId: String?,
        deliveryStrategy: MessageDeliveryStrategy
    ) async throws -> KmpSendMessageResult {
        _ = localProjectId
        _ = deliveryStrategy
        return try await sendMessage(
            cascadeId: cascadeId,
            message: message,
            workspaceUri: workspaceUri,
            attachments: attachments,
            modelId: modelId,
            effort: effort,
            mode: mode,
            agentPersona: agentPersona,
            isCloud: isCloud,
            cloudProjectId: cloudProjectId,
            permissionPreset: permissionPreset,
            instanceUuidOverride: instanceUuidOverride,
            isOptimisticDraft: isOptimisticDraft
        )
    }

    func sendMessage(
        cascadeId: String,
        message: String,
        workspaceUri: String,
        attachments: [ComposerAttachmentChip],
        modelId: String,
        effort: ThinkingEffortLevel,
        mode: CascadeExecutionMode,
        agentPersona: String,
        isCloud: Bool,
        cloudProjectId: String?,
        permissionPreset: AgentPermissionPreset?,
        instanceUuidOverride: String?,
        isOptimisticDraft: Bool,
        localProjectId: String?,
        deliveryStrategy: MessageDeliveryStrategy,
        clientMessageId: String?
    ) async throws -> KmpSendMessageResult {
        _ = clientMessageId
        return try await sendMessage(
            cascadeId: cascadeId,
            message: message,
            workspaceUri: workspaceUri,
            attachments: attachments,
            modelId: modelId,
            effort: effort,
            mode: mode,
            agentPersona: agentPersona,
            isCloud: isCloud,
            cloudProjectId: cloudProjectId,
            permissionPreset: permissionPreset,
            instanceUuidOverride: instanceUuidOverride,
            isOptimisticDraft: isOptimisticDraft,
            localProjectId: localProjectId,
            deliveryStrategy: deliveryStrategy
        )
    }

    func sendMessage(
        cascadeId: String,
        message: String,
        workspaceUri: String,
        attachments: [ComposerAttachmentChip],
        modelId: String,
        effort: ThinkingEffortLevel,
        mode: CascadeExecutionMode,
        agentPersona: String,
        isCloud: Bool,
        cloudProjectId: String?,
        permissionPreset: AgentPermissionPreset?,
        instanceUuidOverride: String?,
        isOptimisticDraft: Bool,
        localProjectId: String?,
        deliveryStrategy: MessageDeliveryStrategy,
        clientMessageId: String?,
        selectedBranchName: String?,
        createNewWorktree: Bool,
        draftParts: [ComposerDraftPart]
    ) async throws -> KmpSendMessageResult {
        _ = draftParts
        return try await sendMessage(
            cascadeId: cascadeId,
            message: message,
            workspaceUri: workspaceUri,
            attachments: attachments,
            modelId: modelId,
            effort: effort,
            mode: mode,
            agentPersona: agentPersona,
            isCloud: isCloud,
            cloudProjectId: cloudProjectId,
            permissionPreset: permissionPreset,
            instanceUuidOverride: instanceUuidOverride,
            isOptimisticDraft: isOptimisticDraft,
            localProjectId: localProjectId,
            deliveryStrategy: deliveryStrategy,
            clientMessageId: clientMessageId,
            selectedBranchName: selectedBranchName,
            createNewWorktree: createNewWorktree
        )
    }

    func sendMessage(
        cascadeId: String,
        message: String,
        workspaceUri: String,
        attachments: [ComposerAttachmentChip],
        modelId: String,
        effort: ThinkingEffortLevel,
        mode: CascadeExecutionMode,
        agentPersona: String,
        isCloud: Bool,
        cloudProjectId: String?,
        permissionPreset: AgentPermissionPreset?,
        instanceUuidOverride: String?,
        isOptimisticDraft: Bool,
        localProjectId: String?,
        deliveryStrategy: MessageDeliveryStrategy,
        clientMessageId: String?,
        draftParts: [ComposerDraftPart]
    ) async throws -> KmpSendMessageResult {
        try await sendMessage(
            cascadeId: cascadeId,
            message: message,
            workspaceUri: workspaceUri,
            attachments: attachments,
            modelId: modelId,
            effort: effort,
            mode: mode,
            agentPersona: agentPersona,
            isCloud: isCloud,
            cloudProjectId: cloudProjectId,
            permissionPreset: permissionPreset,
            instanceUuidOverride: instanceUuidOverride,
            isOptimisticDraft: isOptimisticDraft,
            localProjectId: localProjectId,
            deliveryStrategy: deliveryStrategy,
            clientMessageId: clientMessageId,
            selectedBranchName: nil,
            createNewWorktree: false,
            draftParts: draftParts
        )
    }

    func sendMessage(
        cascadeId: String,
        message: String,
        workspaceUri: String,
        attachments: [ComposerAttachmentChip],
        modelId: String,
        effort: ThinkingEffortLevel,
        mode: CascadeExecutionMode,
        agentPersona: String,
        isCloud: Bool,
        cloudProjectId: String?,
        permissionPreset: AgentPermissionPreset?,
        instanceUuidOverride: String?,
        isOptimisticDraft: Bool,
        localProjectId: String?,
        deliveryStrategy: MessageDeliveryStrategy,
        clientMessageId: String?,
        selectedBranchName: String?,
        createNewWorktree: Bool
    ) async throws -> KmpSendMessageResult {
        _ = selectedBranchName
        _ = createNewWorktree
        return try await sendMessage(
            cascadeId: cascadeId,
            message: message,
            workspaceUri: workspaceUri,
            attachments: attachments,
            modelId: modelId,
            effort: effort,
            mode: mode,
            agentPersona: agentPersona,
            isCloud: isCloud,
            cloudProjectId: cloudProjectId,
            permissionPreset: permissionPreset,
            instanceUuidOverride: instanceUuidOverride,
            isOptimisticDraft: isOptimisticDraft,
            localProjectId: localProjectId,
            deliveryStrategy: deliveryStrategy,
            clientMessageId: clientMessageId
        )
    }

    func sendMessage(
        cascadeId: String,
        message: String,
        workspaceUri: String,
        attachments: [ComposerAttachmentChip],
        modelId: String,
        effort: ThinkingEffortLevel,
        mode: CascadeExecutionMode,
        agentPersona: String,
        isCloud: Bool,
        cloudProjectId: String?,
        permissionPreset: AgentPermissionPreset?,
        instanceUuidOverride: String?,
        isOptimisticDraft: Bool,
        deliveryStrategy: MessageDeliveryStrategy
    ) async throws -> KmpSendMessageResult {
        try await sendMessage(
            cascadeId: cascadeId,
            message: message,
            workspaceUri: workspaceUri,
            attachments: attachments,
            modelId: modelId,
            effort: effort,
            mode: mode,
            agentPersona: agentPersona,
            isCloud: isCloud,
            cloudProjectId: cloudProjectId,
            permissionPreset: permissionPreset,
            instanceUuidOverride: instanceUuidOverride,
            isOptimisticDraft: isOptimisticDraft,
            localProjectId: nil,
            deliveryStrategy: deliveryStrategy
        )
    }

    func probeHostReachability(
        allowCrossHostFallback: Bool,
        verifyEndToEnd: Bool
    ) async throws -> HostReachabilityProbeResult {
        try await probeHostReachability(allowCrossHostFallback: allowCrossHostFallback)
    }

    func probeHostReachability(
        allowCrossHostFallback: Bool,
        verifyEndToEnd: Bool,
        deferOfflineTransition: Bool
    ) async throws -> HostReachabilityProbeResult {
        try await probeHostReachability(
            allowCrossHostFallback: allowCrossHostFallback,
            verifyEndToEnd: verifyEndToEnd
        )
    }

    func isRelayInstanceKnownLive(_ instanceUuid: String) async -> Bool {
        false
    }

    func deleteRelayInstance(instanceUuid: String) async throws {}

    func forceSyncSteps(
        cascadeId: String,
        knownStepCount: Int,
        isCloud: Bool,
        instanceUuidOverride: String?
    ) async throws -> [CascadeStep] {
        try await syncSteps(
            cascadeId: cascadeId,
            knownStepCount: knownStepCount,
            isCloud: isCloud,
            instanceUuidOverride: instanceUuidOverride
        )
    }

    func refreshLatestSteps(
        cascadeId: String,
        knownStepCount: Int,
        isCloud: Bool,
        instanceUuidOverride: String?
    ) async throws -> [CascadeStep] {
        try await forceSyncSteps(
            cascadeId: cascadeId,
            knownStepCount: knownStepCount,
            isCloud: isCloud,
            instanceUuidOverride: instanceUuidOverride
        )
    }

    func fetchBinaryStepDelta(
        cascadeId: String,
        startIndex: Int,
        knownStepCount: Int,
        instanceUuidOverride: String?
    ) async throws -> [CascadeStep] {
        []
    }

    func markChatOpened(cascadeId: String) {}

    var supportsNativeLiveChatStream: Bool { false }

    func startLiveChatStream(
        cascadeId: String,
        isCloud: Bool,
        instanceUuidOverride: String?
    ) {}

    func historyExpansion(windowSize: Int, hiddenAtEdge: Int) -> Int? { nil }
    func trimHistorySubscription(cascadeId: String, keepFrom: Int) {}
    func stopLiveChatStream() {}

    func liveChatUpdatesStream() -> AsyncStream<KmpLiveChatUpdate> {
        AsyncStream { $0.finish() }
    }

    func startConversation(
        workspaceUri: String,
        initialPrompt: String,
        modelId: String,
        cloudProjectId: String?,
        isCloud: Bool,
        instanceUuidOverride: String?,
        localProjectId: String?
    ) async throws -> String {
        try await startConversation(
            workspaceUri: workspaceUri,
            initialPrompt: initialPrompt,
            modelId: modelId,
            cloudProjectId: cloudProjectId,
            isCloud: isCloud,
            instanceUuidOverride: instanceUuidOverride
        )
    }

    func sendMessage(
        cascadeId: String,
        message: String,
        workspaceUri: String,
        attachments: [ComposerAttachmentChip],
        modelId: String,
        effort: ThinkingEffortLevel,
        mode: CascadeExecutionMode,
        agentPersona: String,
        isCloud: Bool,
        cloudProjectId: String?,
        permissionPreset: AgentPermissionPreset?,
        instanceUuidOverride: String?,
        isOptimisticDraft: Bool,
        localProjectId: String?
    ) async throws -> KmpSendMessageResult {
        try await sendMessage(
            cascadeId: cascadeId,
            message: message,
            workspaceUri: workspaceUri,
            attachments: attachments,
            modelId: modelId,
            effort: effort,
            mode: mode,
            agentPersona: agentPersona,
            isCloud: isCloud,
            cloudProjectId: cloudProjectId,
            permissionPreset: permissionPreset,
            instanceUuidOverride: instanceUuidOverride,
            isOptimisticDraft: isOptimisticDraft,
            localProjectId: localProjectId,
            deliveryStrategy: .unspecified
        )
    }

    func workspaceUpdatesStream() -> AsyncStream<[WorkspaceInfo]> {
        AsyncStream { $0.finish() }
    }

    func connectionStateUpdatesStream() -> AsyncStream<KmpConnectionStateSnapshot> {
        AsyncStream { $0.finish() }
    }

    var failedConversationListHostKeys: Set<String> { [] }

    var currentConnectGeneration: Int64 { 0 }

    var isSummaryStreamHealthy: Bool { false }
    var isUsingShortPollingFallback: Bool { false }
    var connectionDiagnosticsReport: String { "" }
    func bindSwarmWorker(workerId: String, workerName: String, desktopUuid: String, hostName: String?) {}
    func recordChatOpenStage(cascadeId: String, stage: String) {}
    func beginLaunchOrResumeSession(triggerLabel: String, targetHostId: String?, cacheState: String) {}
    func markLaunchResumeMilestone(stage: String, targetHostId: String?, platformRelativeOffsetMs: Int64?) {}
    func recordLaunchResumeHydration(domain: String, succeeded: Bool, errorTag: String?) {}
    func evaluateSmartHeartbeatDecision(isReadingActiveChat: Bool) -> SmartHeartbeatDecisionSnapshot? { nil }
    func recordSmartHeartbeatIdleProbeOutcome(
        isSuccess: Bool,
        elapsedSinceLastRealEvidenceMs: Int64,
        requiredIdleWindowMs: Int64,
        isExcludedSample: Bool
    ) {}
    func setHostPickerVisible(_ visible: Bool) {}
    func recordActiveChatProgress(cascadeId: String) {}
    func allCapabilityProfiles() async -> [String: HostCapabilityProfile] { [:] }
    func isWeakNetworkLink() async -> Bool { false }
    func currentNetworkQualitySnapshot(targetHostId: String?) async -> KmpNetworkQualitySnapshot? { nil }
    func shouldAdmitRequest(hostId: String?, isInteractiveOrEssential: Bool) -> Bool { true }
    func hostCircuitStateLabel(hostId: String?) -> String { "healthy" }
    func notifyExplicitUserReconnect(hostId: String?) {}
    var supportsNativeModelCatalog: Bool { false }
    var supportsNativeRepoBranches: Bool { false }
    var supportsNativeAutomations: Bool { false }
    var supportsNativeUserProfile: Bool { false }
    var supportsNativeTurnDiff: Bool { false }
    var supportsNativeBackgroundTaskList: Bool { false }
    func handleMemoryPressure(levelCode: Int) {}
    var hasActiveBackendClient: Bool { true }
    func ensureSummaryStreamRunning(forceRestart: Bool) async -> Bool { false }
    func stopSummaryStream() {}
    func syncSelectedHostScope(_ scope: AgentsHostFilterScope) {}
    func resetTransportConnectionPool(reason: String, force: Bool) async {}
    func renewCloudSessionIfStale(force: Bool) async -> Bool { false }

    func preloadSteps(
        cascadeId: String,
        knownStepCount: Int,
        isCloud: Bool,
        instanceUuidOverride: String?,
        requireRemoteRefresh: Bool
    ) async throws -> [CascadeStep] {
        try await syncSteps(
            cascadeId: cascadeId,
            knownStepCount: knownStepCount,
            isCloud: isCloud,
            instanceUuidOverride: instanceUuidOverride
        )
    }

    func replayPendingOutboxWithMigrations(
        modelId: String,
        effort: ThinkingEffortLevel,
        mode: CascadeExecutionMode
    ) async -> KmpOutboxReplayResult {
        let count = await replayPendingOutbox(modelId: modelId, effort: effort, mode: mode)
        return KmpOutboxReplayResult(replayedCount: count, migratedCascadeIds: [:])
    }

    func replayPendingOutboxNow(
        modelId: String,
        effort: ThinkingEffortLevel,
        mode: CascadeExecutionMode
    ) async -> KmpOutboxReplayResult {
        await replayPendingOutboxWithMigrations(modelId: modelId, effort: effort, mode: mode)
    }

    func dismissFailedSend(cascadeId: String) async -> Bool {
        false
    }

    func hydratePersistedDeliveryState() async -> Bool {
        false
    }

    func chatDeliveryStateUpdatesStream() -> AsyncStream<KmpChatDeliveryStateSnapshot> {
        AsyncStream { $0.finish() }
    }

    func listAutomations(includeAllOnlineLocalHosts: Bool) async throws -> [AutomationItem]? {
        nil
    }

    func listAutomations(includeAllOnlineLocalHosts: Bool, targetInstanceUuid: String?) async throws -> [AutomationItem]? {
        _ = targetInstanceUuid
        return try await listAutomations(includeAllOnlineLocalHosts: includeAllOnlineLocalHosts)
    }

    func loadAutomations(
        includeAllOnlineLocalHosts: Bool,
        targetInstanceUuid: String?,
        isUserWaiting: Bool
    ) async throws -> AutomationListResult? {
        try await listAutomations(
            includeAllOnlineLocalHosts: includeAllOnlineLocalHosts,
            targetInstanceUuid: targetInstanceUuid
        ).map { AutomationListResult(items: $0) }
    }

    func createAutomation(
        displayName: String,
        prompt: String,
        cronExpression: String,
        projectSlug: String,
        projectId: String?,
        allProjects: Bool,
        modelArg: String?,
        description: String,
        enableImmediately: Bool,
        instanceUuidOverride: String?
    ) async throws -> AutomationItem? {
        nil
    }

    func triggerAutomationNow(
        automationId: String,
        instanceUuidOverride: String?
    ) async throws -> Bool {
        false
    }

    func fetchSidecarRunRecords(
        sidecarId: String,
        instanceUuidOverride: String?
    ) async throws -> [AutomationRunRecord]? {
        nil
    }

    func resolveEmbedResource(uri: String, cascadeId: String?) async throws -> ResolvedEmbedResource? {
        nil
    }

    func fetchEmbedResourceChunk(uri: String, offset: Int64, cascadeId: String?) async -> ResolvedEmbedResource? {
        nil
    }

    func refreshSwarmBoard(cascadeId: String, forceRefresh: Bool) async -> SwarmBoardPayload? {
        nil
    }

    func swarmBoardFailure(cascadeId: String) async -> SheetListFailure? {
        nil
    }

    func activateSwarmForConversation(cascadeId: String) async {}

    func listCloudTriggerOptions() async throws -> CloudTriggerAuthState? {
        nil
    }

    func renewCloudTriggerCredentials(triggerIds: [String]) async throws -> CloudTriggerRenewCredentialsResult? {
        nil
    }

    func sendQueuedFollowUpToServer(
        cascadeId: String,
        text: String,
        attachments: [ComposerAttachmentChip],
        clientMessageId: String?,
        modelId: String,
        effort: ThinkingEffortLevel,
        mode: CascadeExecutionMode,
        agentPersona: String,
        isCloud: Bool,
        cloudProjectId: String?,
        permissionPreset: AgentPermissionPreset?,
        instanceUuidOverride: String?,
        draftParts: [ComposerDraftPart]
    ) async throws -> Bool {
        _ = draftParts
        return try await sendQueuedFollowUpToServer(
            cascadeId: cascadeId,
            text: text,
            attachments: attachments,
            clientMessageId: clientMessageId,
            modelId: modelId,
            effort: effort,
            mode: mode,
            agentPersona: agentPersona,
            isCloud: isCloud,
            cloudProjectId: cloudProjectId,
            permissionPreset: permissionPreset,
            instanceUuidOverride: instanceUuidOverride
        )
    }

    func sendQueuedFollowUpToServer(
        cascadeId: String,
        text: String,
        attachments: [ComposerAttachmentChip],
        clientMessageId: String?,
        modelId: String,
        effort: ThinkingEffortLevel,
        mode: CascadeExecutionMode,
        agentPersona: String,
        isCloud: Bool,
        cloudProjectId: String?,
        permissionPreset: AgentPermissionPreset?,
        instanceUuidOverride: String?
    ) async throws -> Bool {
        false
    }

    func deleteServerAgentMessage(
        cascadeId: String,
        messageId: String,
        isCloud: Bool,
        instanceUuidOverride: String?
    ) async throws -> Bool {
        false
    }

    func reapOrphanedServerQueuedMessages(
        cascadeId: String,
        clientMessageId: String?,
        text: String,
        attachmentCount: Int,
        isCloud: Bool,
        instanceUuidOverride: String?
    ) async throws -> Int {
        0
    }
}
