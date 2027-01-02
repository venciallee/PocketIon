import Foundation
import os
import AntigravityData
#if canImport(AntigravityShared)
@preconcurrency import AntigravityShared
#endif

/// Main-app bridge connecting `AntigravitySessionStore` to the Kotlin Multiplatform
/// `AntigravityShared.xcframework` (`Ktor Darwin` + `SKIE` + `AntigravityCoreCoordinator`).
///
/// Only compiled into the `Antigravity` iOS application target (never into WidgetKit or Share Extensions).
public final class KmpCoreEngineAdapter: AntigravityKmpEnginePort, @unchecked Sendable {

    #if canImport(AntigravityShared)
    private static let logger = Logger(subsystem: "com.thousandtimes.pocketion", category: "KmpCoreEngineAdapter")
    private let coordinator: AntigravityShared.AntigravityCoreCoordinator

    public init(coordinator: AntigravityShared.AntigravityCoreCoordinator) {
        self.coordinator = coordinator
    }

    public static func makeDefault() -> (any AntigravityKmpEnginePort)? {
        // Swift `AntigravitySessionStore.networkMonitor` is the single authoritative `NWPathMonitor`
        // on iOS (since `createCoordinatorWithSyncPorts` runs with `enableForegroundHeartbeatLoop = false`).
        // Passing `NoopNetworkReachabilityMonitor()` eliminates dual-monitor races and prevents a second
        // monitor from emitting stale `isConnected = false` snapshots right after Swift recovers.
        let coordinator = AntigravitySharedFacade.shared.createCoordinatorWithSyncPorts(
            secretStore: KmpKeychainSecretStore(),
            networkMonitor: AntigravityShared.NoopNetworkReachabilityMonitor(),
            powerStateProvider: KmpPowerStateAdapter(),
            preferencesStore: KmpUserDefaultsPreferencesAdapter(),
            liveCookieProvider: KmpWebKitCookieProvider(),
            fileBlobStore: KmpDiskFileBlobStore()
        )
        // Segment diagnostics send up to three extra read-only requests after a slow request, so it stays off on App Store builds.
        coordinator.setRelaySegmentProbeEnabled(
            enabled: AntigravityData.PocketIonAppMetadata.detectDistributionChannel() != .iosAppStore
        )
        return KmpCoreEngineAdapter(coordinator: coordinator)
    }

    public var engineName: String {
        "KMP-Ktor-Darwin-SKIE (\(AntigravitySharedFacade.shared.CORE_VERSION))"
    }

    public func connectDirectLan(
        endpointURLString: String,
        csrfToken: String,
        certSHA256: String?,
        hostName: String,
        isRestoringSavedSession: Bool
    ) async throws -> AntigravityData.BackendHandshakeResult {
        do {
            let result = try await coordinator.connectDirectLan(
                endpointUrlString: endpointURLString,
                csrfToken: csrfToken,
                certSha256: certSHA256,
                hostName: hostName,
                isRestoringSavedSession: isRestoringSavedSession,
                startSummaryStream: true
            )
            return KmpModelConverters.toSwiftHandshake(result)
        } catch {
            throw KmpModelConverters.mapKmpError(error)
        }
    }

    public func connectCloudRelay(
        relayURLString: String,
        sessionCookie: String,
        authUser: String?,
        resolvedInstanceUuid: String?,
        relayApiKey: String?,
        hostName: String,
        isRestoringSavedSession: Bool,
        strictTargetMatch: Bool
    ) async throws -> AntigravityData.BackendHandshakeResult {
        if !sessionCookie.isEmpty {
            CloudRelayLiveCookieCache.shared.update(sessionCookie)
        }
        do {
            let result = try await coordinator.connectCloudRelay(
                relayUrlString: relayURLString,
                sessionCookie: sessionCookie,
                authUser: authUser,
                resolvedInstanceUuid: resolvedInstanceUuid,
                relayApiKey: relayApiKey,
                hostName: hostName,
                isRestoringSavedSession: isRestoringSavedSession,
                strictTargetMatch: strictTargetMatch,
                startSummaryStream: true
            )
            return KmpModelConverters.toSwiftHandshake(result)
        } catch {
            throw KmpModelConverters.mapKmpError(error)
        }
    }

    public func probeHostReachability(
        allowCrossHostFallback: Bool
    ) async throws -> AntigravityData.HostReachabilityProbeResult {
        try await probeHostReachability(
            allowCrossHostFallback: allowCrossHostFallback,
            verifyEndToEnd: false
        )
    }

    public func probeHostReachability(
        allowCrossHostFallback: Bool,
        verifyEndToEnd: Bool
    ) async throws -> AntigravityData.HostReachabilityProbeResult {
        try await probeHostReachability(
            allowCrossHostFallback: allowCrossHostFallback,
            verifyEndToEnd: verifyEndToEnd,
            deferOfflineTransition: false
        )
    }

    public func probeHostReachability(
        allowCrossHostFallback: Bool,
        verifyEndToEnd: Bool,
        deferOfflineTransition: Bool
    ) async throws -> AntigravityData.HostReachabilityProbeResult {
        do {
            let result = try await coordinator.probeHostReachability(
                allowCrossHostFallback: allowCrossHostFallback,
                verifyEndToEnd: verifyEndToEnd,
                deferOfflineTransition: deferOfflineTransition
            )
            return KmpModelConverters.toSwiftProbeResult(result)
        } catch {
            throw KmpModelConverters.mapKmpError(error)
        }
    }

    public func isRelayInstanceKnownLive(_ instanceUuid: String) async -> Bool {
        let known = try? await coordinator.isRelayInstanceKnownLive(instanceUuid: instanceUuid)
        return known?.boolValue ?? false
    }

    public func refreshWorkspacesAndSummaries(
        hostScope: AntigravityData.AgentsHostFilterScope,
        skipRelayListRefresh: Bool
    ) async throws -> AntigravityData.KmpFederatedSyncResult {
        do {
            let kmpScope = KmpModelConverters.toKmpHostScope(hostScope)
            if let stage = DrawerRefreshContext.stage {
                let result = try await coordinator.traceScopedRefresh(
                    hostScope: kmpScope,
                    skipRelayListRefresh: skipRelayListRefresh,
                    userInitiated: DrawerRefreshContext.isUserInitiated,
                    onStage: { event in stage(event) }
                )
                return KmpModelConverters.toSwiftFederatedSync(result)
            }
            let result = try await coordinator.refreshWorkspacesAndSummaries(
                hostScope: kmpScope,
                skipRelayListRefresh: skipRelayListRefresh,
                forceInvalidateTargetCache: false,
                awaitLocalProjectIndex: false,
                includeJetboxSnapshot: nil,
                persistShardsAsync: false,
                userInitiated: DrawerRefreshContext.isUserInitiated
            )
            return KmpModelConverters.toSwiftFederatedSync(result)
        } catch {
            throw KmpModelConverters.mapKmpError(error)
        }
    }

    public func syncSteps(
        cascadeId: String,
        knownStepCount: Int,
        isCloud: Bool,
        instanceUuidOverride: String?
    ) async throws -> [AntigravityData.CascadeStep] {
        do {
            let steps = try await coordinator.syncSteps(
                cascadeId: cascadeId,
                knownStepCount: Int32(knownStepCount),
                isCloud: isCloud,
                instanceUuidOverride: instanceUuidOverride
            )
            return steps.map(KmpModelConverters.toSwiftStep)
        } catch {
            throw KmpModelConverters.mapKmpError(error)
        }
    }

    public func forceSyncSteps(
        cascadeId: String,
        knownStepCount: Int,
        isCloud: Bool,
        instanceUuidOverride: String?
    ) async throws -> [AntigravityData.CascadeStep] {
        do {
            let steps = try await coordinator.forceSyncSteps(
                cascadeId: cascadeId,
                knownStepCount: Int32(knownStepCount),
                isCloud: isCloud,
                instanceUuidOverride: instanceUuidOverride
            )
            return steps.map(KmpModelConverters.toSwiftStep)
        } catch {
            throw KmpModelConverters.mapKmpError(error)
        }
    }

    public func refreshLatestSteps(
        cascadeId: String,
        knownStepCount: Int,
        isCloud: Bool,
        instanceUuidOverride: String?
    ) async throws -> [AntigravityData.CascadeStep] {
        do {
            let steps = try await coordinator.refreshLatestSteps(
                cascadeId: cascadeId,
                knownStepCount: Int32(knownStepCount),
                isCloud: isCloud,
                instanceUuidOverride: instanceUuidOverride
            )
            return steps.map(KmpModelConverters.toSwiftStep)
        } catch {
            throw KmpModelConverters.mapKmpError(error)
        }
    }

    public func loadEarlierHistoryPage(
        cascadeId: String,
        beforeStepIndex: Int,
        pageSize: Int,
        knownStepCount: Int,
        isCloud: Bool,
        instanceUuidOverride: String?
    ) async throws -> [AntigravityData.CascadeStep] {
        do {
            let steps = try await coordinator.loadEarlierHistorySlice(
                cascadeId: cascadeId,
                beforeStepIndex: Int32(beforeStepIndex),
                pageSize: Int32(pageSize),
                knownStepCount: Int32(knownStepCount),
                isCloud: isCloud,
                instanceUuidOverride: instanceUuidOverride
            )
            return steps.map(KmpModelConverters.toSwiftStep)
        } catch {
            throw KmpModelConverters.mapKmpError(error)
        }
    }

    public func prefetchEarlierHistoryPageToCache(
        cascadeId: String,
        beforeStepIndex: Int,
        pageSize: Int,
        knownStepCount: Int,
        isCloud: Bool,
        instanceUuidOverride: String?,
        isPostEntryIdle: Bool
    ) async throws -> [AntigravityData.CascadeStep] {
        do {
            let outcome = try await coordinator.prefetchEarlierHistoryPageToCache(
                cascadeId: cascadeId,
                beforeStepIndex: Int32(beforeStepIndex),
                pageSize: Int32(pageSize),
                knownStepCount: Int32(knownStepCount),
                isCloud: isCloud,
                instanceUuidOverride: instanceUuidOverride,
                triggerSource: isPostEntryIdle ? .postEntryIdle : .scrollProgress
            )
            return outcome.pageSteps.map(KmpModelConverters.toSwiftStep)
        } catch {
            throw KmpModelConverters.mapKmpError(error)
        }
    }

    public func cancelSpeculativeHistoryPrefetch(
        cascadeId: String,
        reason: String
    ) {
        coordinator.cancelSpeculativeHistoryPrefetch(
            cascadeId: cascadeId,
            reason: reason
        )
    }

    public func fetchBinaryStepDelta(
        cascadeId: String,
        startIndex: Int,
        knownStepCount: Int,
        instanceUuidOverride: String?
    ) async throws -> [AntigravityData.CascadeStep] {
        do {
            let steps = try await coordinator.fetchBinaryStepDelta(
                cascadeId: cascadeId,
                startIndex: Int32(startIndex),
                knownStepCount: Int32(knownStepCount),
                instanceUuidOverride: instanceUuidOverride
            )
            return steps.map(KmpModelConverters.toSwiftStep)
        } catch {
            throw KmpModelConverters.mapKmpError(error)
        }
    }

    public func preloadSteps(
        cascadeId: String,
        knownStepCount: Int,
        isCloud: Bool,
        instanceUuidOverride: String?,
        requireRemoteRefresh: Bool
    ) async throws -> [AntigravityData.CascadeStep] {
        do {
            let steps = try await coordinator.preloadSteps(
                cascadeId: cascadeId,
                knownStepCount: Int32(knownStepCount),
                isCloud: isCloud,
                instanceUuidOverride: instanceUuidOverride,
                requireRemoteRefresh: requireRemoteRefresh
            )
            return steps.map(KmpModelConverters.toSwiftStep)
        } catch {
            throw KmpModelConverters.mapKmpError(error)
        }
    }

    public func markChatOpened(cascadeId: String) {
        coordinator.markChatOpened(cascadeId: cascadeId)
    }

    public var supportsNativeLiveChatStream: Bool { true }

    public func startLiveChatStream(
        cascadeId: String,
        isCloud: Bool,
        instanceUuidOverride: String?
    ) {
        coordinator.startLiveChatStream(
            cascadeId: cascadeId,
            isCloud: isCloud,
            instanceUuidOverride: instanceUuidOverride
        )
    }

    public func historyExpansion(windowSize: Int, hiddenAtEdge: Int) -> Int? {
        Int(AntigravityShared.ChatViewportHistory.shared.expansion(
            windowSize: Int32(clamping: windowSize), hiddenAtEdge: Int32(clamping: hiddenAtEdge)
        ))
    }

    public func trimHistorySubscription(cascadeId: String, keepFrom: Int) {
        coordinator.trimHistorySubscription(cascadeId: cascadeId, keepFrom: Int32(clamping: keepFrom))
    }

    public func stopLiveChatStream() {
        coordinator.stopLiveChatStream()
    }

    public func liveChatUpdatesStream() -> AsyncStream<AntigravityData.KmpLiveChatUpdate> {
        return AsyncStream { continuation in
            let task = Task.detached(priority: .userInitiated) { [self] in
                for await update in self.coordinator.liveChatUpdates {
                    if Task.isCancelled { break }
                    let mappedSteps = update.steps.map(KmpModelConverters.toSwiftStep)
                    let mappedWaiting = update.pendingWaitingSteps.map(KmpModelConverters.toSwiftStep)
                    let mappedPending = update.pendingAgentMessages.map(KmpModelConverters.toSwiftPendingAgentMessage)
                    continuation.yield(
                        AntigravityData.KmpLiveChatUpdate(
                            cascadeId: update.cascadeId,
                            steps: mappedSteps,
                            totalLength: update.totalLength.map { Int($0.int32Value) },
                            runStatus: update.runStatus,
                            isSnapshotComplete: update.isSnapshotComplete,
                            pendingWaitingSteps: mappedWaiting,
                            hasWaitingStepsUpdate: update.hasWaitingStepsUpdate,
                            pendingAgentMessages: mappedPending,
                            hasPendingAgentMessagesUpdate: update.hasPendingAgentMessagesUpdate
                        )
                    )
                }
                continuation.finish()
            }
            continuation.onTermination = { _ in
                task.cancel()
            }
        }
    }

    public func startConversation(
        workspaceUri: String,
        initialPrompt: String,
        modelId: String,
        cloudProjectId: String?,
        isCloud: Bool,
        instanceUuidOverride: String?
    ) async throws -> String {
        try await startConversation(
            workspaceUri: workspaceUri,
            initialPrompt: initialPrompt,
            modelId: modelId,
            cloudProjectId: cloudProjectId,
            isCloud: isCloud,
            instanceUuidOverride: instanceUuidOverride,
            localProjectId: nil
        )
    }

    public func startConversation(
        workspaceUri: String,
        initialPrompt: String,
        modelId: String,
        cloudProjectId: String?,
        isCloud: Bool,
        instanceUuidOverride: String?,
        localProjectId: String?
    ) async throws -> String {
        do {
            return try await coordinator.startConversation(
                workspaceUri: workspaceUri,
                initialPrompt: initialPrompt,
                modelId: modelId,
                cloudProjectId: cloudProjectId,
                isCloud: isCloud,
                instanceUuidOverride: instanceUuidOverride,
                localProjectId: localProjectId
            )
        } catch {
            throw KmpModelConverters.mapKmpError(error)
        }
    }

    public func sendMessage(
        cascadeId: String,
        message: String,
        workspaceUri: String,
        attachments: [AntigravityData.ComposerAttachmentChip],
        modelId: String,
        effort: AntigravityData.ThinkingEffortLevel,
        mode: AntigravityData.CascadeExecutionMode,
        agentPersona: String,
        isCloud: Bool,
        cloudProjectId: String?,
        permissionPreset: AntigravityData.AgentPermissionPreset?,
        instanceUuidOverride: String?,
        isOptimisticDraft: Bool
    ) async throws -> AntigravityData.KmpSendMessageResult {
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
            deliveryStrategy: .unspecified
        )
    }

    public func sendMessage(
        cascadeId: String,
        message: String,
        workspaceUri: String,
        attachments: [AntigravityData.ComposerAttachmentChip],
        modelId: String,
        effort: AntigravityData.ThinkingEffortLevel,
        mode: AntigravityData.CascadeExecutionMode,
        agentPersona: String,
        isCloud: Bool,
        cloudProjectId: String?,
        permissionPreset: AntigravityData.AgentPermissionPreset?,
        instanceUuidOverride: String?,
        isOptimisticDraft: Bool,
        localProjectId: String?,
        deliveryStrategy: AntigravityData.MessageDeliveryStrategy
    ) async throws -> AntigravityData.KmpSendMessageResult {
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
            clientMessageId: nil
        )
    }

    public func sendMessage(
        cascadeId: String,
        message: String,
        workspaceUri: String,
        attachments: [AntigravityData.ComposerAttachmentChip],
        modelId: String,
        effort: AntigravityData.ThinkingEffortLevel,
        mode: AntigravityData.CascadeExecutionMode,
        agentPersona: String,
        isCloud: Bool,
        cloudProjectId: String?,
        permissionPreset: AntigravityData.AgentPermissionPreset?,
        instanceUuidOverride: String?,
        isOptimisticDraft: Bool,
        localProjectId: String?,
        deliveryStrategy: AntigravityData.MessageDeliveryStrategy,
        clientMessageId: String?
    ) async throws -> AntigravityData.KmpSendMessageResult {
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
            createNewWorktree: false
        )
    }

    public func sendMessage(
        cascadeId: String,
        message: String,
        workspaceUri: String,
        attachments: [AntigravityData.ComposerAttachmentChip],
        modelId: String,
        effort: AntigravityData.ThinkingEffortLevel,
        mode: AntigravityData.CascadeExecutionMode,
        agentPersona: String,
        isCloud: Bool,
        cloudProjectId: String?,
        permissionPreset: AntigravityData.AgentPermissionPreset?,
        instanceUuidOverride: String?,
        isOptimisticDraft: Bool,
        localProjectId: String?,
        deliveryStrategy: AntigravityData.MessageDeliveryStrategy,
        clientMessageId: String?,
        selectedBranchName: String?,
        createNewWorktree: Bool,
        draftParts: [AntigravityData.ComposerDraftPart]
    ) async throws -> AntigravityData.KmpSendMessageResult {
        do {
            let kmpAttachments = attachments.map(KmpModelConverters.toKmpAttachment)
            let kmpDraftParts = draftParts.map(KmpModelConverters.toKmpDraftPart)
            let kmpEffort = KmpBridgeHelpers.shared.thinkingEffortFromCli(cliValue: effort.cliValue)
            let kmpMode = KmpBridgeHelpers.shared.executionModeFromIsPlanning(isPlanning: mode == .planning)
            let kmpPreset = KmpBridgeHelpers.shared.permissionPresetFromRaw(rawValue: permissionPreset?.rawValue)
            let kmpDelivery = KmpBridgeHelpers.shared.messageDeliveryStrategyFromRaw(rawValue: deliveryStrategy.protoWireName)

            let outcome = try await coordinator.sendMessage(
                cascadeId: cascadeId,
                message: message,
                workspaceUri: workspaceUri,
                attachments: kmpAttachments,
                modelId: modelId,
                effort: kmpEffort,
                mode: kmpMode,
                agentPersona: agentPersona,
                isCloud: isCloud,
                cloudProjectId: cloudProjectId,
                permissionPreset: kmpPreset,
                instanceUuidOverride: instanceUuidOverride,
                isOptimisticDraft: isOptimisticDraft,
                localProjectId: localProjectId,
                deliveryStrategy: kmpDelivery,
                preserveDraftInput: true,
                clientMessageId: clientMessageId,
                selectedBranchName: selectedBranchName,
                createNewWorktree: createNewWorktree,
                draftParts: kmpDraftParts
            )
            return AntigravityData.KmpSendMessageResult(
                resolvedCascadeId: outcome.resolvedCascadeId,
                dispatchedLive: outcome.dispatchedLive,
                queuedInOutbox: outcome.queuedInOutbox,
                errorMessage: outcome.errorMessage,
                hostOfflineDetected: outcome.hostOfflineDetected,
                deliveryOutcomeUnknown: outcome.deliveryOutcomeUnknown,
                endedByDeliveryCheck: outcome.endedByDeliveryCheck
            )
        } catch {
            throw KmpModelConverters.mapKmpError(error)
        }
    }

    public func sendMessage(
        cascadeId: String,
        message: String,
        workspaceUri: String,
        attachments: [AntigravityData.ComposerAttachmentChip],
        modelId: String,
        effort: AntigravityData.ThinkingEffortLevel,
        mode: AntigravityData.CascadeExecutionMode,
        agentPersona: String,
        isCloud: Bool,
        cloudProjectId: String?,
        permissionPreset: AntigravityData.AgentPermissionPreset?,
        instanceUuidOverride: String?,
        isOptimisticDraft: Bool,
        localProjectId: String?,
        deliveryStrategy: AntigravityData.MessageDeliveryStrategy,
        clientMessageId: String?,
        selectedBranchName: String?,
        createNewWorktree: Bool
    ) async throws -> AntigravityData.KmpSendMessageResult {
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
            selectedBranchName: selectedBranchName,
            createNewWorktree: createNewWorktree,
            draftParts: []
        )
    }

    public func sendQueuedFollowUpToServer(
        cascadeId: String,
        text: String,
        attachments: [AntigravityData.ComposerAttachmentChip],
        clientMessageId: String?,
        modelId: String,
        effort: AntigravityData.ThinkingEffortLevel,
        mode: AntigravityData.CascadeExecutionMode,
        agentPersona: String,
        isCloud: Bool,
        cloudProjectId: String?,
        permissionPreset: AntigravityData.AgentPermissionPreset?,
        instanceUuidOverride: String?,
        draftParts: [AntigravityData.ComposerDraftPart]
    ) async throws -> Bool {
        do {
            let kmpAttachments = attachments.map(KmpModelConverters.toKmpAttachment)
            let kmpDraftParts = draftParts.map(KmpModelConverters.toKmpDraftPart)
            let kmpEffort = KmpBridgeHelpers.shared.thinkingEffortFromCli(cliValue: effort.cliValue)
            let kmpMode = KmpBridgeHelpers.shared.executionModeFromIsPlanning(isPlanning: mode == .planning)
            let kmpPreset = KmpBridgeHelpers.shared.permissionPresetFromRaw(rawValue: permissionPreset?.rawValue)
            let ok = try await coordinator.sendQueuedFollowUpToServer(
                cascadeId: cascadeId,
                text: text,
                attachments: kmpAttachments,
                clientMessageId: clientMessageId,
                modelId: modelId,
                effort: kmpEffort,
                mode: kmpMode,
                agentPersona: agentPersona,
                isCloud: KotlinBoolean(bool: isCloud),
                cloudProjectId: cloudProjectId,
                permissionPreset: kmpPreset,
                instanceUuidOverride: instanceUuidOverride,
                draftParts: kmpDraftParts
            )
            return ok.boolValue
        } catch {
            throw KmpModelConverters.mapKmpError(error)
        }
    }

    public func sendQueuedFollowUpToServer(
        cascadeId: String,
        text: String,
        attachments: [AntigravityData.ComposerAttachmentChip],
        clientMessageId: String?,
        modelId: String,
        effort: AntigravityData.ThinkingEffortLevel,
        mode: AntigravityData.CascadeExecutionMode,
        agentPersona: String,
        isCloud: Bool,
        cloudProjectId: String?,
        permissionPreset: AntigravityData.AgentPermissionPreset?,
        instanceUuidOverride: String?
    ) async throws -> Bool {
        try await sendQueuedFollowUpToServer(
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
            instanceUuidOverride: instanceUuidOverride,
            draftParts: []
        )
    }

    public func deleteServerAgentMessage(
        cascadeId: String,
        messageId: String,
        isCloud: Bool,
        instanceUuidOverride: String?
    ) async throws -> Bool {
        do {
            let ok = try await coordinator.deleteServerAgentMessage(
                cascadeId: cascadeId,
                messageId: messageId,
                isCloud: KotlinBoolean(bool: isCloud),
                instanceUuidOverride: instanceUuidOverride
            )
            return ok.boolValue
        } catch {
            throw KmpModelConverters.mapKmpError(error)
        }
    }

    public func reapOrphanedServerQueuedMessages(
        cascadeId: String,
        clientMessageId: String?,
        text: String,
        attachmentCount: Int,
        isCloud: Bool,
        instanceUuidOverride: String?
    ) async throws -> Int {
        do {
            let deleted = try await coordinator.reapOrphanedServerQueuedMessages(
                cascadeId: cascadeId,
                clientMessageId: clientMessageId,
                text: text,
                attachmentCount: Int32(clamping: attachmentCount),
                isCloud: KotlinBoolean(bool: isCloud),
                instanceUuidOverride: instanceUuidOverride
            )
            return deleted.intValue
        } catch {
            throw KmpModelConverters.mapKmpError(error)
        }
    }

    public var validatesRelayCommandBeforeWrite: Bool { true }

    public func checkApprovalStep(cascadeId: String, sourceCascadeId: String, index: Int, origin: String?, isCloud: Bool) async throws -> AntigravityData.CascadeStep? {
        do {
            let step = try await coordinator.checkApprovalStep(cascadeId: cascadeId, sourceCascadeId: sourceCascadeId,
                index: Int32(index), origin: origin, isCloud: isCloud)
            return step.map(KmpModelConverters.toSwiftStep)
        } catch {
            throw KmpModelConverters.mapKmpError(error)
        }
    }

    public func resolveWaitingInteraction(
        step: AntigravityData.CascadeStep,
        decision: AntigravityData.InteractionDecision,
        workspaceUri: String?,
        instanceUuidOverride: String?
    ) async throws -> AntigravityData.CascadeUserInteractionPayload {
        do {
            let kmpStep = KmpModelConverters.toKmpStepForInteraction(step)
            let kmpDecision = KmpModelConverters.toKmpDecision(decision)
            let payload = try await coordinator.resolveWaitingInteraction(
                cascadeId: step.cascadeId,
                stepIndex: Int32(step.stepIndex),
                decision: kmpDecision,
                workspaceUri: workspaceUri,
                instanceUuidOverride: instanceUuidOverride,
                stepOverride: kmpStep,
                // The store settles the request itself and tells surfaces outside the app.
                failIfAlreadySettled: true
            )
            return KmpModelConverters.toSwiftInteractionPayload(payload)
        } catch {
            throw KmpModelConverters.mapKmpError(error)
        }
    }

    public func cancelActiveTurn(
        cascadeId: String,
        instanceUuidOverride: String?
    ) async throws {
        do {
            try await coordinator.cancelActiveTurn(
                cascadeId: cascadeId,
                instanceUuidOverride: instanceUuidOverride
            )
        } catch {
            throw KmpModelConverters.mapKmpError(error)
        }
    }

    public func replayPendingOutbox(
        modelId: String,
        effort: AntigravityData.ThinkingEffortLevel,
        mode: AntigravityData.CascadeExecutionMode
    ) async -> Int {
        let outcome = await replayPendingOutboxWithMigrations(modelId: modelId, effort: effort, mode: mode)
        return outcome.replayedCount
    }

    public func replayPendingOutboxWithMigrations(
        modelId: String,
        effort: AntigravityData.ThinkingEffortLevel,
        mode: AntigravityData.CascadeExecutionMode
    ) async -> AntigravityData.KmpOutboxReplayResult {
        let kmpEffort = KmpBridgeHelpers.shared.thinkingEffortFromCli(cliValue: effort.cliValue)
        let kmpMode = KmpBridgeHelpers.shared.executionModeFromIsPlanning(isPlanning: mode == .planning)
        let result = try? await coordinator.replayPendingOutbox(
            modelId: modelId,
            effort: kmpEffort,
            mode: kmpMode
        )
        let migrated: [String: String] = result?.migratedCascadeIds ?? [:]
        return AntigravityData.KmpOutboxReplayResult(
            replayedCount: Int(result?.replayedCount ?? 0),
            migratedCascadeIds: migrated
        )
    }

    public func replayPendingOutboxNow(
        modelId: String,
        effort: AntigravityData.ThinkingEffortLevel,
        mode: AntigravityData.CascadeExecutionMode
    ) async -> AntigravityData.KmpOutboxReplayResult {
        let kmpEffort = KmpBridgeHelpers.shared.thinkingEffortFromCli(cliValue: effort.cliValue)
        let kmpMode = KmpBridgeHelpers.shared.executionModeFromIsPlanning(isPlanning: mode == .planning)
        let result = try? await coordinator.replayPendingOutboxNow(
            modelId: modelId,
            effort: kmpEffort,
            mode: kmpMode
        )
        let migrated: [String: String] = result?.migratedCascadeIds ?? [:]
        return AntigravityData.KmpOutboxReplayResult(
            replayedCount: Int(result?.replayedCount ?? 0),
            migratedCascadeIds: migrated
        )
    }

    public func dismissFailedSend(cascadeId: String) async -> Bool {
        let removed = try? await coordinator.dismissFailedSend(cascadeId: cascadeId)
        return removed?.boolValue ?? false
    }

    public func hydratePersistedDeliveryState() async -> Bool {
        let hasPending = try? await coordinator.hydratePersistedDeliveryState()
        return hasPending?.boolValue ?? false
    }

    public func chatDeliveryStateUpdatesStream() -> AsyncStream<AntigravityData.KmpChatDeliveryStateSnapshot> {
        return AsyncStream { continuation in
            let task = Task.detached(priority: .userInitiated) { [self] in
                var lastYielded: AntigravityData.KmpChatDeliveryStateSnapshot? = nil
                for await chatState in self.coordinator.chatState {
                    if Task.isCancelled { break }
                    var failedMap: [String: AntigravityData.PersistedFailedSendRecord] = [:]
                    for (cid, req) in chatState.lastFailedSendByCascadeId {
                        failedMap[cid] = KmpModelConverters.toSwiftFailedSend(req)
                    }
                    var retryingMap: [String: AntigravityData.KmpOutboxRetryInfo] = [:]
                    for (cid, status) in chatState.retryingOutboxByCascadeId {
                        retryingMap[cid] = KmpModelConverters.toSwiftOutboxRetry(status)
                    }
                    let snapshot = AntigravityData.KmpChatDeliveryStateSnapshot(
                        pendingOutboxCount: Int(chatState.pendingOutboxCount),
                        failedSendsByCascadeId: failedMap,
                        retryingByCascadeId: retryingMap,
                        migratedCascadeIds: chatState.lastMigratedCascadeIds
                    )
                    if snapshot != lastYielded {
                        lastYielded = snapshot
                        continuation.yield(snapshot)
                    }
                }
                continuation.finish()
            }
            continuation.onTermination = { _ in
                task.cancel()
            }
        }
    }

    public func listAutomations(includeAllOnlineLocalHosts: Bool) async throws -> [AntigravityData.AutomationItem]? {
        try await listAutomations(includeAllOnlineLocalHosts: includeAllOnlineLocalHosts, targetInstanceUuid: nil)
    }

    public func listAutomations(
        includeAllOnlineLocalHosts: Bool,
        targetInstanceUuid: String?
    ) async throws -> [AntigravityData.AutomationItem]? {
        do {
            guard let kmpItems = try await coordinator.listAutomations(
                includeAllOnlineLocalHosts: includeAllOnlineLocalHosts,
                targetInstanceUuid: targetInstanceUuid
            ) else {
                return nil
            }
            return kmpItems.map(KmpModelConverters.toSwiftAutomation)
        } catch {
            throw KmpModelConverters.mapKmpError(error)
        }
    }

    public func loadAutomations(
        includeAllOnlineLocalHosts: Bool,
        targetInstanceUuid: String?,
        isUserWaiting: Bool
    ) async throws -> AntigravityData.AutomationListResult? {
        do {
            guard let kmpResult = try await coordinator.loadAutomations(
                includeAllOnlineLocalHosts: includeAllOnlineLocalHosts,
                targetInstanceUuid: targetInstanceUuid,
                isUserWaiting: isUserWaiting
            ) else {
                return nil
            }
            return AntigravityData.AutomationListResult(
                items: kmpResult.items.map(KmpModelConverters.toSwiftAutomation),
                unavailableHosts: kmpResult.unavailableHosts.map {
                    AntigravityData.UnavailableAutomationHost(
                        instanceUuid: $0.instanceUuid,
                        name: $0.name,
                        isOffline: $0.isOffline,
                        needsSignIn: $0.needsSignIn
                    )
                }
            )
        } catch {
            throw KmpModelConverters.mapKmpError(error)
        }
    }

    public func createAutomation(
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
    ) async throws -> AntigravityData.AutomationItem? {
        do {
            guard let kmpCreated = try await coordinator.createAutomationRemote(
                displayName: displayName,
                prompt: prompt,
                cronExpression: cronExpression,
                projectSlug: projectSlug,
                projectId: projectId,
                allProjects: allProjects,
                modelArg: modelArg,
                description: description,
                enableImmediately: enableImmediately,
                instanceUuidOverride: instanceUuidOverride
            ) else {
                return nil
            }
            return KmpModelConverters.toSwiftAutomation(kmpCreated)
        } catch {
            throw KmpModelConverters.mapKmpError(error)
        }
    }

    public func triggerAutomationNow(
        automationId: String,
        instanceUuidOverride: String?
    ) async throws -> Bool {
        do {
            let triggered = try await coordinator.triggerAutomationNowRemote(
                automationId: automationId,
                instanceUuidOverride: instanceUuidOverride
            )
            return triggered.boolValue
        } catch {
            throw KmpModelConverters.mapKmpError(error)
        }
    }

    public func fetchSidecarRunRecords(
        sidecarId: String,
        instanceUuidOverride: String?
    ) async throws -> [AntigravityData.AutomationRunRecord]? {
        do {
            guard let kmpRuns = try await coordinator.fetchSidecarRunRecords(
                sidecarId: sidecarId,
                instanceUuidOverride: instanceUuidOverride
            ) else {
                return nil
            }
            return kmpRuns.map(KmpModelConverters.toSwiftAutomationRunRecord)
        } catch {
            throw KmpModelConverters.mapKmpError(error)
        }
    }

    public func listCloudTriggerOptions() async throws -> AntigravityData.CloudTriggerAuthState? {
        do {
            guard let kmpState = try await coordinator.listCloudTriggerOptions() else {
                return nil
            }
            return KmpModelConverters.toSwiftCloudTriggerAuthState(kmpState)
        } catch {
            throw KmpModelConverters.mapKmpError(error)
        }
    }

    public func renewCloudTriggerCredentials(
        triggerIds: [String]
    ) async throws -> AntigravityData.CloudTriggerRenewCredentialsResult? {
        do {
            guard let kmpResult = try await coordinator.renewCloudTriggerCredentials(triggerIds: triggerIds) else {
                return nil
            }
            return KmpModelConverters.toSwiftCloudTriggerRenewResult(kmpResult)
        } catch {
            throw KmpModelConverters.mapKmpError(error)
        }
    }

    public func switchToRelayInstance(_ instance: AntigravityData.RelayInstanceInfo) async throws {
        let kmpInst = KmpModelConverters.toKmpRelayInstance(instance)
        do {
            try await coordinator.switchToRelayInstance(instance: kmpInst)
        } catch is CancellationError {
            throw CancellationError()
        } catch {
            throw KmpModelConverters.mapKmpError(error)
        }
    }

    public func deleteRelayInstance(instanceUuid: String) async throws {
        do {
            try await coordinator.deleteRelayInstance(instanceUuid: instanceUuid)
        } catch is CancellationError {
            throw CancellationError()
        } catch {
            throw KmpModelConverters.mapKmpError(error)
        }
    }

    public func syncSelectedHostScope(_ scope: AntigravityData.AgentsHostFilterScope) {
        let kmpScope = KmpModelConverters.toKmpHostScope(scope)
        coordinator.syncSelectedHostScope(targetScope: kmpScope)
    }

    public func summaryUpdatesStream() -> AsyncStream<[AntigravityData.CascadeSummary]> {
        return AsyncStream { continuation in
            let task = Task.detached(priority: .userInitiated) { [self] in
                var lastYieldedSummaries: [AntigravityData.CascadeSummary]? = nil
                for await syncState in self.coordinator.syncState {
                    if Task.isCancelled { break }
                    let mapped = syncState.summaries.map(KmpModelConverters.toSwiftSummary)
                    if !mapped.isEmpty && mapped != lastYieldedSummaries {
                        lastYieldedSummaries = mapped
                        continuation.yield(mapped)
                    }
                }
                continuation.finish()
            }
            continuation.onTermination = { _ in
                task.cancel()
            }
        }
    }

    public func workspaceUpdatesStream() -> AsyncStream<[AntigravityData.WorkspaceInfo]> {
        return AsyncStream { continuation in
            let task = Task.detached(priority: .userInitiated) { [self] in
                var lastYieldedWorkspaces: [AntigravityData.WorkspaceInfo]? = nil
                for await syncState in self.coordinator.syncState {
                    if Task.isCancelled { break }
                    let mapped = syncState.workspaces.map(KmpModelConverters.toSwiftWorkspace)
                    if !mapped.isEmpty && mapped != lastYieldedWorkspaces {
                        lastYieldedWorkspaces = mapped
                        continuation.yield(mapped)
                    }
                }
                continuation.finish()
            }
            continuation.onTermination = { _ in
                task.cancel()
            }
        }
    }

    public var failedConversationListHostKeys: Set<String> {
        Set(coordinator.syncState.value.failedListStartedAtByHostKey.keys)
    }

    private static func connectionSnapshotsSemanticallyEqual(
        _ lhs: AntigravityData.KmpConnectionStateSnapshot,
        _ rhs: AntigravityData.KmpConnectionStateSnapshot?
    ) -> Bool {
        guard let rhs else { return false }
        guard lhs.hasPairedBackend == rhs.hasPairedBackend,
              lhs.isConnected == rhs.isConnected,
              lhs.isCloudOnline == rhs.isCloudOnline,
              lhs.isConnecting == rhs.isConnecting,
              lhs.requiresCloudSignIn == rhs.requiresCloudSignIn,
              lhs.statusText == rhs.statusText,
              lhs.errorText == rhs.errorText,
              lhs.activeHostInstanceId == rhs.activeHostInstanceId,
              lhs.activeHostName == rhs.activeHostName,
              lhs.activeHostIsOnline == rhs.activeHostIsOnline,
              lhs.isCloudRelay == rhs.isCloudRelay,
              lhs.connectGeneration == rhs.connectGeneration,
              lhs.statusByHost == rhs.statusByHost,
              lhs.availableRelayInstances.count == rhs.availableRelayInstances.count else {
            return false
        }
        // Ignore heartbeat `updatedAt` and `lastPingLatencyMs`-only churn when topology & reachability are identical.
        for (a, b) in zip(lhs.availableRelayInstances, rhs.availableRelayInstances) {
            if a.uuid != b.uuid
                || a.name != b.name
                || a.version != b.version
                || a.supportsChunking != b.supportsChunking
                || a.status != b.status {
                return false
            }
        }
        return true
    }

    public func connectionStateUpdatesStream() -> AsyncStream<AntigravityData.KmpConnectionStateSnapshot> {
        return AsyncStream { continuation in
            let task = Task.detached(priority: .userInitiated) { [self] in
                var lastYielded: AntigravityData.KmpConnectionStateSnapshot? = nil
                for await update in self.coordinator.connectionPresentation {
                    let connState = update.connection
                    if Task.isCancelled { break }
                    let activeHost = connState.activeHost
                    let isRelay = activeHost.map {
                        KmpBridgeHelpers.shared.isCloudRelayChannel(channel: $0.channel)
                    } ?? false
                    let snapshot = AntigravityData.KmpConnectionStateSnapshot(
                        hasPairedBackend: connState.hasPairedBackend,
                        isConnected: connState.isConnected,
                        isCloudOnline: connState.isCloudOnline,
                        isConnecting: connState.isConnecting,
                        requiresCloudSignIn: connState.requiresCloudSignIn,
                        statusText: connState.statusText,
                        errorText: connState.errorText,
                        activeHostInstanceId: activeHost?.instanceId,
                        activeHostName: activeHost?.hostname,
                        activeHostIsOnline: activeHost?.isOnline ?? false,
                        isCloudRelay: isRelay,
                        availableRelayInstances: connState.availableRelayInstances.map(KmpModelConverters.toSwiftRelayInstance),
                        lastPingLatencyMs: connState.lastPingLatencyMs.map { Int($0.int32Value) },
                        connectGeneration: connState.connectGeneration,
                        statusByHost: update.statusByHost.compactMapValues { AntigravityData.HostBusinessSyncState(rawValue: $0) }
                    )
                    if !Self.connectionSnapshotsSemanticallyEqual(snapshot, lastYielded) {
                        lastYielded = snapshot
                        continuation.yield(snapshot)
                    }
                }
                continuation.finish()
            }
            continuation.onTermination = { _ in
                task.cancel()
            }
        }
    }

    public var currentConnectGeneration: Int64 {
        coordinator.currentConnectGeneration()
    }

    public var isSummaryStreamHealthy: Bool {
        coordinator.isSummaryStreamHealthy()
    }

    public var isUsingShortPollingFallback: Bool {
        coordinator.isUsingShortPollingFallback()
    }

    public func bindSwarmWorker(workerId: String, workerName: String, desktopUuid: String, hostName: String?) {
        coordinator.bindSwarmWorker(workerId: workerId, workerName: workerName, desktopUuid: desktopUuid, hostName: hostName)
    }

    public func recordChatOpenStage(cascadeId: String, stage: String) {
        coordinator.recordChatOpenStage(cascadeId: cascadeId, stage: stage)
    }

    public func beginLaunchOrResumeSession(triggerLabel: String, targetHostId: String?, cacheState: String) {
        _ = coordinator.beginLaunchOrResumeSession(
            triggerLabel: triggerLabel,
            targetHostId: targetHostId,
            cacheState: cacheState
        )
    }

    public func markLaunchResumeMilestone(stage: String, targetHostId: String?, platformRelativeOffsetMs: Int64?) {
        coordinator.markLaunchResumeMilestone(
            stage: stage,
            targetHostId: targetHostId,
            platformRelativeOffsetMs: platformRelativeOffsetMs.map { KotlinLong(value: $0) }
        )
    }

    public func recordLaunchResumeHydration(domain: String, succeeded: Bool, errorTag: String?) {
        coordinator.recordLaunchResumeHydration(
            domain: domain,
            succeeded: succeeded,
            errorTag: errorTag
        )
    }

    public var connectionDiagnosticsReport: String {
        coordinator.connectionDiagnosticsReport()
    }

    public var developerOptionsEnabled: Bool {
        coordinator.isDeveloperOptionsEnabled()
    }

    public var jankMonitorEnabled: Bool {
        coordinator.isJankMonitorEnabled()
    }

    public var relaySegmentProbeEnabled: Bool {
        coordinator.isRelaySegmentProbeEnabled()
    }

    public func setDeveloperOptionsEnabled(_ enabled: Bool) {
        coordinator.setDeveloperOptionsEnabled(enabled: enabled)
    }

    public func setJankMonitorEnabled(_ enabled: Bool) {
        coordinator.setJankMonitorEnabled(enabled: enabled)
    }

    public func setDeveloperRelaySegmentProbeEnabled(_ enabled: Bool) {
        coordinator.setDeveloperRelaySegmentProbeEnabled(enabled: enabled)
    }

    public func sessionTrafficSnapshot() -> AntigravityData.DeveloperSessionTrafficSnapshot {
        let snap = coordinator.sessionTrafficSnapshot()
        return AntigravityData.DeveloperSessionTrafficSnapshot(
            startedAtEpochMs: snap.startedAtEpochMs,
            uploadBytes: snap.uploadBytes,
            downloadBytes: snap.downloadBytes,
            requestCount: snap.requestCount,
            largeTransferCount: snap.largeTransferCount,
            maxRequestBytes: snap.maxRequestBytes,
            maxResponseBytes: snap.maxResponseBytes,
            byChannel: snap.byChannel.map {
                AntigravityData.DeveloperTrafficBucket(
                    key: $0.key,
                    uploadBytes: $0.uploadBytes,
                    downloadBytes: $0.downloadBytes,
                    requests: $0.requests
                )
            },
            byCategory: snap.byCategory.map {
                AntigravityData.DeveloperTrafficBucket(
                    key: $0.key,
                    uploadBytes: $0.uploadBytes,
                    downloadBytes: $0.downloadBytes,
                    requests: $0.requests
                )
            }
        )
    }

    public func resetSessionTrafficStats() {
        coordinator.resetSessionTrafficStats()
    }

    public func recentLargeTransferLines() -> [String] {
        coordinator.recentLargeTransferLines()
    }

    public func recentProtocolTraceEntries() -> [String] {
        coordinator.recentProtocolTraceEntries()
    }

    public func operationCacheCountersSnapshot() -> AntigravityData.DeveloperCacheHitCountersSnapshot {
        let snap = coordinator.operationCacheCountersSnapshot()
        return AntigravityData.DeveloperCacheHitCountersSnapshot(
            l1Hits: snap.l1Hits,
            l2Hits: snap.l2Hits,
            misses: snap.misses
        )
    }

    public func localProjectionCacheStats() async -> AntigravityData.DeveloperProjectionCacheStats {
        guard let snap = try? await coordinator.localProjectionCacheStats() else {
            return AntigravityData.DeveloperProjectionCacheStats()
        }
        return AntigravityData.DeveloperProjectionCacheStats(
            inMemoryStepSessions: Int(snap.inMemoryStepSessions),
            persistedStepSessions: Int(snap.persistedStepSessions),
            persistedStepBytes: snap.persistedStepBytes
        )
    }

    public func clearLocalCachesPreservingSession() async -> Int64 {
        (try? await coordinator.clearLocalCachesPreservingSession().reclaimedBytes) ?? 0
    }

    public func formatSanitizedDiagnosticBundle(
        appVersion: String,
        osVersion: String,
        memorySummary: String,
        jankReport: String,
        cacheSummary: String
    ) -> String {
        coordinator.formatSanitizedDiagnosticBundle(
            appVersion: appVersion,
            osVersion: osVersion,
            memorySummary: memorySummary,
            jankReport: jankReport,
            cacheSummary: cacheSummary
        )
    }

    public func evaluateSmartHeartbeatDecision(
        isReadingActiveChat: Bool
    ) -> AntigravityData.SmartHeartbeatDecisionSnapshot? {
        let decision = coordinator.evaluateSmartHeartbeatDecision(isReadingActiveChat: isReadingActiveChat)
        return AntigravityData.SmartHeartbeatDecisionSnapshot(
            kindLabel: decision.kind.label,
            nextDelayMs: decision.nextDelayMs,
            learnedIntervalSec: Int(decision.learnedIntervalSec),
            effectiveIntervalSec: Int(decision.effectiveIntervalSec),
            triggerReason: decision.triggerReason,
            probeSourceLabel: decision.probeSource.label,
            generation: decision.generation,
            shouldRefreshRelayList: decision.shouldRefreshRelayList,
            shouldProbeTargetLiveness: decision.shouldProbeTargetLiveness,
            shouldVerifySessionSync: decision.shouldVerifySessionSync,
            requiredIdleWindowMs: decision.requiredIdleWindowMs,
            elapsedSinceLastRealEvidenceMs: decision.elapsedSinceLastRealEvidenceMs
        )
    }

    public func recordSmartHeartbeatIdleProbeOutcome(
        isSuccess: Bool,
        elapsedSinceLastRealEvidenceMs: Int64,
        requiredIdleWindowMs: Int64,
        isExcludedSample: Bool
    ) {
        coordinator.recordSmartHeartbeatIdleProbeOutcome(
            isSuccess: isSuccess,
            elapsedSinceLastRealEvidenceMs: elapsedSinceLastRealEvidenceMs,
            requiredIdleWindowMs: requiredIdleWindowMs,
            isExcludedSample: isExcludedSample
        )
    }

    public func setHostPickerVisible(_ visible: Bool) {
        coordinator.setHostPickerVisible(visible: visible)
    }

    public func recordActiveChatProgress(cascadeId: String) {
        coordinator.recordActiveChatProgress(cascadeId: cascadeId)
    }

    public func allCapabilityProfiles() async -> [String: AntigravityData.HostCapabilityProfile] {
        guard let kmpMap = try? await coordinator.allHostCapabilityProfiles() else {
            return [:]
        }
        var result: [String: AntigravityData.HostCapabilityProfile] = [:]
        result.reserveCapacity(kmpMap.count)
        for (key, profile) in kmpMap {
            result[key] = KmpModelConverters.toSwiftHostCapabilityProfile(profile)
        }
        return result
    }

    public func isWeakNetworkLink() async -> Bool {
        let weak = try? await coordinator.isWeakNetworkLink()
        return weak?.boolValue ?? false
    }

    public func currentNetworkQualitySnapshot(
        targetHostId: String?
    ) async -> AntigravityData.KmpNetworkQualitySnapshot? {
        guard let telemetry = try? await coordinator.connectionStore.currentNetworkQualityTelemetry(
            targetHostId: targetHostId
        ) else {
            return nil
        }
        let tier = AntigravityData.NetworkQualityTier(rawValue: telemetry.tierName) ?? .normalWiFi
        let refreshSeconds: TimeInterval = telemetry.runningMinRefreshIntervalMs == Int64.max
            ? .infinity
            : TimeInterval(telemetry.runningMinRefreshIntervalMs) / 1_000.0
        let budget = AntigravityData.NetworkQualityBudget(
            tier: tier,
            initialWindowSteps: Int(telemetry.initialWindowSteps),
            historyPageSteps: Int(telemetry.historyPageSteps),
            completedUnreadPreloadSteps: Int(telemetry.completedUnreadPreloadSteps),
            runningPreloadSteps: Int(telemetry.runningPreloadSteps),
            maxPreloadCandidates: Int(telemetry.maxPreloadCandidates),
            relayPreloadConcurrency: Int(telemetry.relayPreloadConcurrency),
            runningMinRefreshIntervalSeconds: refreshSeconds,
            adjacentPagePrefetchDepth: Int(telemetry.adjacentPagePrefetchDepth),
            perPreloadMaxBytes: telemetry.perPreloadMaxBytes,
            perMinutePreloadMaxBytes: telemetry.perMinutePreloadMaxBytes,
            ordinaryReadConcurrency: Int(telemetry.ordinaryReadConcurrency),
            perDesktopBulkConcurrency: Int(telemetry.perDesktopBulkConcurrency)
        )
        return AntigravityData.KmpNetworkQualitySnapshot(
            tier: tier,
            controlEwmaRttMs: telemetry.controlEwmaRttMs,
            controlRttSampleCount: Int(telemetry.controlRttSampleCount),
            ttfbEwmaMs: telemetry.ttfbEwmaMs,
            throughputBytesPerSec: telemetry.throughputBytesPerSec,
            timeoutRate: telemetry.timeoutRate,
            isTunnelDegraded: telemetry.isTunnelDegraded,
            circuitStateLabel: telemetry.circuitStateLabel,
            budget: budget
        )
    }

    public func shouldAdmitRequest(hostId: String?, isInteractiveOrEssential: Bool) -> Bool {
        let nowMs = Int64(Date().timeIntervalSince1970 * 1_000.0)
        return coordinator.connectionStore.shouldAdmitHostRequest(
            hostId: hostId,
            isInteractiveOrEssential: isInteractiveOrEssential,
            nowMs: nowMs
        )
    }

    public func hostCircuitStateLabel(hostId: String?) -> String {
        let nowMs = Int64(Date().timeIntervalSince1970 * 1_000.0)
        return coordinator.connectionStore.hostCircuitState(hostId: hostId, nowMs: nowMs).label
    }

    public func notifyExplicitUserReconnect(hostId: String?) {
        let nowMs = Int64(Date().timeIntervalSince1970 * 1_000.0)
        coordinator.connectionStore.notifyExplicitUserReconnect(hostId: hostId, nowMs: nowMs)
    }

    public var supportsNativeModelCatalog: Bool { true }
    public var supportsNativeRepoBranches: Bool { true }
    public var supportsNativeAutomations: Bool { true }
    public var supportsNativeUserProfile: Bool { true }

    public func handleMemoryPressure(levelCode: Int) {
        coordinator.handleMemoryPressure(levelCode: Int32(levelCode))
    }

    public var hasActiveBackendClient: Bool {
        coordinator.hasActiveBackendClient()
    }

    public func onBackground() {
        coordinator.onBackground()
    }

    public func onForeground() async {
        try? await coordinator.onForeground()
    }

    public func ensureSummaryStreamRunning(forceRestart: Bool) async -> Bool {
        let active = try? await coordinator.ensureSummaryStreamRunning(forceRestart: forceRestart)
        return active?.boolValue ?? false
    }

    public func stopSummaryStream() {
        coordinator.stopSummaryStream()
    }

    public func resetTransportConnectionPool(reason: String, force: Bool) async {
        try? await coordinator.resetTransportConnectionPool(reason: reason, force: force)
    }

    public func renewCloudSessionIfStale(force: Bool) async -> Bool {
        let outcome = try? await coordinator.renewCloudSessionIfStale(force: force)
        return outcome?.cookieHeader != nil
    }

    public func disconnectAndClearCredentials() async {
        try? await coordinator.disconnectAndClearCredentials()
    }

    public func fetchUserDisplayName() async -> String? {
        do {
            return try await coordinator.refreshUserProfile()
        } catch {
            return nil
        }
    }

    public func fetchModelCatalog(
        forceRefresh: Bool
    ) async -> AntigravityData.AntigravityRPCClient.LiveModelCatalogResult? {
        await fetchModelCatalog(forceRefresh: forceRefresh, preferCloud: false)
    }

    public func fetchModelCatalog(
        forceRefresh: Bool,
        preferCloud: Bool
    ) async -> AntigravityData.AntigravityRPCClient.LiveModelCatalogResult? {
        await fetchModelCatalog(forceRefresh: forceRefresh, preferCloud: preferCloud, userInitiated: false)
    }

    public func fetchModelCatalog(
        forceRefresh: Bool,
        preferCloud: Bool,
        userInitiated: Bool
    ) async -> AntigravityData.AntigravityRPCClient.LiveModelCatalogResult? {
        let isCloudRelay = coordinator.connectionState.value.activeHost.map {
            KmpBridgeHelpers.shared.isCloudRelayChannel(channel: $0.channel)
        } ?? false
        do {
            guard let kmpResult = try await coordinator.refreshModelCatalog(
                forceRefresh: forceRefresh,
                preferCloudOverride: KotlinBoolean(bool: preferCloud),
                userInitiated: userInitiated
            ) else {
                return nil
            }
            return KmpModelConverters.toSwiftModelCatalog(kmpResult, isCloudRelay: isCloudRelay)
        } catch {
            let mapped = KmpModelConverters.mapKmpError(error)
            guard !AntigravityData.SheetListFailure.isCancellation(mapped) else { return nil }
            return AntigravityData.AntigravityRPCClient.LiveModelCatalogResult(
                models: [],
                isFromLiveServer: false,
                failure: AntigravityData.SheetListFailure.from(mapped, channel: isCloudRelay ? .cloudRelay : .directHost)
            )
        }
    }

    public func checkForAppUpdate(
        currentVersion: String,
        channel: AntigravityData.AppDistributionChannel,
        iosAppStoreId: String,
        forceRefresh: Bool
    ) async -> AntigravityData.AppUpdateCheckResult? {
        do {
            let result = try await coordinator.checkForAppUpdate(
                currentVersion: currentVersion,
                channel: KmpModelConverters.toKmpDistributionChannel(channel),
                iosAppStoreId: iosAppStoreId,
                forceRefresh: forceRefresh
            )
            return KmpModelConverters.toSwiftAppUpdateCheckResult(result)
        } catch {
            return nil
        }
    }

    public func resolveGitHubPullRequests(
        _ pullRequests: [AntigravityData.GitHubPullRequestInfo],
        forceRefresh: Bool
    ) async -> [AntigravityData.GitHubPullRequestInfo] {
        guard !pullRequests.isEmpty else { return [] }
        do {
            let kmpList = pullRequests.map(KmpModelConverters.toKmpPullRequest)
            let resolved = try await coordinator.resolveGitHubPullRequests(
                pullRequests: kmpList,
                forceRefresh: forceRefresh
            )
            return resolved.map(KmpModelConverters.toSwiftPullRequest)
        } catch {
            return []
        }
    }

    public func markPullRequestOpenedExternally(_ pullRequest: AntigravityData.GitHubPullRequestInfo) {
        coordinator.markPullRequestOpenedExternally(pr: KmpModelConverters.toKmpPullRequest(pullRequest))
    }

    public var supportsNativePinSync: Bool { true }
    public var supportsNativeDurableOutbox: Bool { true }

    public func setAutoPinOnMessage(_ enabled: Bool) {
        coordinator.setAutoPinOnMessage(enabled: enabled)
    }

    public func pinConversation(
        cascadeId: String,
        isPinned: Bool,
        instanceUuidOverride: String?
    ) async throws {
        do {
            try await coordinator.setConversationPinned(
                cascadeId: cascadeId,
                isPinned: isPinned,
                instanceUuidOverride: instanceUuidOverride
            )
        } catch {
            throw KmpModelConverters.mapKmpError(error)
        }
    }

    public func renameConversation(
        cascadeId: String,
        newTitle: String,
        instanceUuidOverride: String?
    ) async throws {
        do {
            try await coordinator.renameConversationRemote(
                cascadeId: cascadeId,
                newTitle: newTitle,
                instanceUuidOverride: instanceUuidOverride
            )
        } catch {
            throw KmpModelConverters.mapKmpError(error)
        }
    }

    public func setConversationUnread(
        cascadeId: String,
        isUnread: Bool,
        instanceUuidOverride: String?
    ) async throws {
        do {
            try await coordinator.setConversationUnread(
                cascadeId: cascadeId,
                isUnread: isUnread,
                instanceUuidOverride: instanceUuidOverride
            )
        } catch {
            throw KmpModelConverters.mapKmpError(error)
        }
    }

    public func setConversationsUnreadBatch(
        cascadeIds: [String],
        isUnread: Bool,
        instanceUuidOverride: String?
    ) async throws {
        do {
            try await coordinator.setConversationsUnreadBatch(
                cascadeIds: cascadeIds,
                isUnread: isUnread,
                instanceUuidOverride: instanceUuidOverride
            )
        } catch {
            throw KmpModelConverters.mapKmpError(error)
        }
    }

    public func setForegroundViewedCascadeId(_ cascadeId: String?) {
        coordinator.setForegroundViewedCascadeId(cascadeId: cascadeId)
    }

    public func syncConversationViewed(
        cascadeId: String,
        instanceUuidOverride: String?
    ) async throws -> KmpMarkReadOutcome {
        do {
            let outcome = try await coordinator.syncConversationViewed(
                cascadeId: cascadeId,
                instanceUuidOverride: instanceUuidOverride
            )
            switch outcome {
            case .confirmed:
                return .confirmed
            case .queuedPending:
                return .queuedPending
            case .refused:
                return .refused
            default:
                return .queuedPending
            }
        } catch {
            throw KmpModelConverters.mapKmpError(error)
        }
    }

    public func markRead(
        cascadeId: String,
        instanceUuidOverride: String?
    ) async throws -> KmpMarkReadOutcome {
        do {
            let outcome = try await coordinator.markRead(
                cascadeId: cascadeId,
                instanceUuidOverride: instanceUuidOverride,
                nowEpochMs: Int64(Date().timeIntervalSince1970 * 1000.0),
                emitErrors: false
            )
            switch outcome {
            case .confirmed:
                return .confirmed
            case .queuedPending:
                return .queuedPending
            case .refused:
                return .refused
            default:
                return .queuedPending
            }
        } catch {
            throw KmpModelConverters.mapKmpError(error)
        }
    }

    public func setConversationArchived(
        cascadeId: String,
        isArchived: Bool,
        instanceUuidOverride: String?
    ) async throws {
        do {
            try await coordinator.setConversationArchivedRemote(
                cascadeId: cascadeId,
                isArchived: isArchived,
                instanceUuidOverride: instanceUuidOverride
            )
        } catch {
            throw KmpModelConverters.mapKmpError(error)
        }
    }

    public func deleteConversation(
        cascadeId: String,
        instanceUuidOverride: String?
    ) async throws {
        do {
            try await coordinator.deleteConversationRemote(
                cascadeId: cascadeId,
                instanceUuidOverride: instanceUuidOverride
            )
        } catch {
            throw KmpModelConverters.mapKmpError(error)
        }
    }

    public var supportsNativeCustomizations: Bool { true }

    public func fetchCustomizationsCatalog(
        workspaceUris: [String],
        instanceUuidOverride: String?
    ) async throws -> AntigravityData.CustomizationsCatalog {
        try await fetchCustomizationsCatalog(
            workspaceUris: workspaceUris,
            instanceUuidOverride: instanceUuidOverride,
            skillRead: .opened,
            onPartialCatalog: nil
        )
    }

    public func fetchCustomizationsCatalog(
        workspaceUris: [String],
        instanceUuidOverride: String?,
        skillRead: AntigravityData.SkillRead,
        onPartialCatalog: (@Sendable (AntigravityData.CustomizationsCatalog) -> Void)?
    ) async throws -> AntigravityData.CustomizationsCatalog {
        let sharedRead: AntigravityShared.SkillRead = switch skillRead {
        case .savedOnly: .savedOnly
        case .opened: .opened
        case .refresh: .refresh
        }
        do {
            let catalog = try await coordinator.fetchCustomizationsCatalog(
                workspaceUris: workspaceUris,
                instanceUuidOverride: instanceUuidOverride,
                skillRead: sharedRead,
                onPartialCatalog: onPartialCatalog.map { callback in
                    { partial in
                        callback(KmpModelConverters.toSwiftCustomizationsCatalog(partial))
                    }
                }
            )
            return KmpModelConverters.toSwiftCustomizationsCatalog(catalog)
        } catch {
            throw KmpModelConverters.mapKmpError(error)
        }
    }

    public func fetchCloudCustomizationsCatalog() async throws -> AntigravityData.CustomizationsCatalog {
        do {
            let catalog = try await coordinator.fetchCloudCustomizationsCatalog()
            return KmpModelConverters.toSwiftCustomizationsCatalog(catalog)
        } catch {
            throw KmpModelConverters.mapKmpError(error)
        }
    }

    public func savedSlashCommands(
        workspaceUris: [String],
        instanceUuidOverride: String?
    ) async -> [AntigravityData.SlashCommandItem]? {
        do {
            return try await coordinator.showSavedSlashCommands(
                workspaceUris: workspaceUris,
                instanceUuidOverride: instanceUuidOverride
            ).map(Self.toSwiftSlashCommands)
        } catch {
            Self.logger.error("Reading the saved skill list failed: \(error.localizedDescription, privacy: .public)")
            return nil
        }
    }

    public func fetchSlashCommands(
        workspaceUris: [String],
        cascadeId: String?,
        instanceUuidOverride: String?
    ) async throws -> [AntigravityData.SlashCommandItem]? {
        try await fetchSlashCommands(
            workspaceUris: workspaceUris,
            cascadeId: cascadeId,
            instanceUuidOverride: instanceUuidOverride,
            userInitiated: false
        )
    }

    public func fetchSlashCommands(
        workspaceUris: [String],
        cascadeId: String?,
        instanceUuidOverride: String?,
        userInitiated: Bool
    ) async throws -> [AntigravityData.SlashCommandItem]? {
        try await fetchSlashCommandsDetailed(
            workspaceUris: workspaceUris,
            cascadeId: cascadeId,
            instanceUuidOverride: instanceUuidOverride,
            userInitiated: userInitiated,
            onPartialCommands: nil
        ).commands
    }

    public func fetchSlashCommandsDetailed(
        workspaceUris: [String],
        cascadeId: String?,
        instanceUuidOverride: String?,
        userInitiated: Bool,
        onPartialCommands: (@Sendable ([AntigravityData.SlashCommandItem]) -> Void)?
    ) async throws -> AntigravityData.AntigravityRPCClient.SlashCommandDiscoveryResult {
        try await fetchSlashCommandsDetailed(
            workspaceUris: workspaceUris,
            cascadeId: cascadeId,
            instanceUuidOverride: instanceUuidOverride,
            force: false,
            userInitiated: userInitiated,
            onPartialCommands: onPartialCommands
        )
    }

    public func fetchSlashCommandsDetailed(
        workspaceUris: [String],
        cascadeId: String?,
        instanceUuidOverride: String?,
        force: Bool,
        userInitiated: Bool,
        onPartialCommands: (@Sendable ([AntigravityData.SlashCommandItem]) -> Void)?
    ) async throws -> AntigravityData.AntigravityRPCClient.SlashCommandDiscoveryResult {
        do {
            let items = try await coordinator.refreshSlashCommandsWithProgress(
                workspaceUris: workspaceUris,
                cascadeId: cascadeId,
                instanceUuidOverride: instanceUuidOverride,
                force: force,
                userInitiated: userInitiated,
                onPartialCommands: onPartialCommands.map { callback in
                    { partial in
                        callback(Self.toSwiftSlashCommands(partial))
                    }
                }
            )
            let incomplete = coordinator.isSlashCatalogIncomplete(
                workspaceUris: workspaceUris,
                instanceUuidOverride: instanceUuidOverride
            )
            return AntigravityData.AntigravityRPCClient.SlashCommandDiscoveryResult(
                commands: items.map(Self.toSwiftSlashCommands),
                hasPartialPrimaryFailure: incomplete
            )
        } catch {
            throw KmpModelConverters.mapKmpError(error)
        }
    }

    private static func toSwiftSlashCommands(
        _ rawItems: [AntigravityShared.SlashCommandItem]
    ) -> [AntigravityData.SlashCommandItem] {
        let knownByLower = Dictionary(
            uniqueKeysWithValues: AntigravityData.SlashCommandItem.allCommands.map { ($0.command.lowercased(), $0) }
        )
        return rawItems.map { item in
            let lower = item.command.lowercased()
            let known = knownByLower[lower]
            let category: AntigravityData.SlashCommandCategory = {
                switch item.category {
                case .featured: return .featured
                case .appOnly: return .appOnly
                case .customSkill: return .customSkill
                case .pocketIon: return .pocketIon
                default: return .appAndCLI
                }
            }()
            let execKind: AntigravityData.SlashCommandExecutionKind = (item.executionKind == .clientAction)
                ? .clientAction
                : .promptPrefix
            let icon: AntigravityData.SemanticIcon = known?.icon
                ?? (category == .customSkill ? .commandCustomSkill : .commandWorkflow)
            return AntigravityData.SlashCommandItem(
                command: item.command,
                title: item.title,
                summary: item.summary,
                icon: icon,
                category: category,
                availableInRemoteAgent: item.availableInRemoteAgent,
                requiresPaidPlan: item.requiresPaidPlan,
                aliases: item.aliases,
                executionKind: execKind,
                availableInNewConversation: item.availableInNewConversation,
                scopeLabel: item.scopeLabel,
                isBuiltInSkill: item.isBuiltInSkill,
                slashCommandType: item.slashCommandType,
                definitionPath: item.definitionPath,
                modelFacingText: item.modelFacingText,
                wireName: item.wireName
            )
        }
    }

    public func searchWorkspaceFiles(
        query: String,
        workspaceUri: String?,
        isCloudSession: Bool,
        instanceUuidOverride: String?,
        limit: Int
    ) async throws -> AntigravityData.WorkspaceFileSearchResult {
        do {
            let result = try await coordinator.searchWorkspaceFilesForMention(
                query: query,
                workspaceUri: workspaceUri,
                isCloudSession: isCloudSession,
                instanceUuidOverride: instanceUuidOverride,
                limit: Int32(limit)
            )
            return Self.workspaceFileSearchResult(from: result)
        } catch {
            throw KmpModelConverters.mapKmpError(error)
        }
    }

    public func searchWorkspaceFilesWithProgress(
        query: String,
        workspaceUri: String?,
        isCloudSession: Bool,
        instanceUuidOverride: String?,
        limit: Int,
        previousFiles: [AntigravityData.WorkspaceFileSearchItem],
        typingDebounceMs: Int,
        onPartialResult: @escaping @Sendable (AntigravityData.WorkspaceFileSearchResult) -> Void
    ) async throws -> AntigravityData.WorkspaceFileSearchResult {
        do {
            let result = try await coordinator.searchWorkspaceFilesForMentionWithProgress(
                query: query,
                workspaceUri: workspaceUri,
                isCloudSession: isCloudSession,
                instanceUuidOverride: instanceUuidOverride,
                limit: Int32(limit),
                previousFiles: previousFiles.map { item in
                    AntigravityShared.WorkspaceFileSearchItem(
                        path: item.path,
                        displayName: item.displayName,
                        uri: item.uri,
                        isDirectory: item.isDirectory,
                        isRecent: item.isRecent,
                        arrivedLate: item.arrivedLate
                    )
                },
                typingDebounceMs: Int64(typingDebounceMs),
                onPartialResult: { partial in
                    onPartialResult(Self.workspaceFileSearchResult(from: partial))
                }
            )
            return Self.workspaceFileSearchResult(from: result)
        } catch {
            throw KmpModelConverters.mapKmpError(error)
        }
    }

    public func browseWorkspaceDirectory(
        directoryPath: String,
        workspaceRootUri: String?,
        isCloudSession: Bool,
        instanceUuidOverride: String?,
        forceRefresh: Bool
    ) async throws -> AntigravityData.WorkspaceFileSearchResult? {
        do {
            return try await coordinator.browseWorkspaceDirectoryForMention(
                directoryPath: directoryPath,
                workspaceRootUri: workspaceRootUri,
                isCloudSession: isCloudSession,
                instanceUuidOverride: instanceUuidOverride,
                forceRefresh: forceRefresh
            ).map(Self.workspaceFileSearchResult(from:))
        } catch {
            throw KmpModelConverters.mapKmpError(error)
        }
    }

    public func browseWorkspaceDirectoryWithProgress(
        directoryPath: String,
        workspaceRootUri: String?,
        isCloudSession: Bool,
        instanceUuidOverride: String?,
        forceRefresh: Bool,
        onCachedResult: @escaping @Sendable (AntigravityData.WorkspaceFileSearchResult) -> Void
    ) async throws -> AntigravityData.WorkspaceFileSearchResult? {
        do {
            return try await coordinator.browseWorkspaceDirectoryForMentionWithProgress(
                directoryPath: directoryPath,
                workspaceRootUri: workspaceRootUri,
                isCloudSession: isCloudSession,
                instanceUuidOverride: instanceUuidOverride,
                forceRefresh: forceRefresh,
                onCachedResult: { cached in
                    onCachedResult(Self.workspaceFileSearchResult(from: cached))
                }
            ).map(Self.workspaceFileSearchResult(from:))
        } catch {
            throw KmpModelConverters.mapKmpError(error)
        }
    }

    private static func workspaceFileSearchResult(
        from result: AntigravityShared.WorkspaceFileSearchResult
    ) -> AntigravityData.WorkspaceFileSearchResult {
        AntigravityData.WorkspaceFileSearchResult(
            files: result.files.map { item in
                AntigravityData.WorkspaceFileSearchItem(
                    path: item.path,
                    displayName: item.displayName,
                    uri: item.uri,
                    isDirectory: item.isDirectory,
                    isRecent: item.isRecent,
                    arrivedLate: item.arrivedLate
                )
            },
            isHostUnsupported: result.isHostUnsupported,
            unsupportedMessage: result.unsupportedMessage,
            errorMessage: result.errorMessage,
            failure: result.failure.map(KmpModelConverters.toSwiftListFailure)
        )
    }

    public func togglePlugin(
        pluginId: String,
        isEnabled: Bool,
        instanceUuidOverride: String?
    ) async throws {
        do {
            try await coordinator.togglePlugin(
                pluginId: pluginId,
                isEnabled: isEnabled,
                instanceUuidOverride: instanceUuidOverride
            )
        } catch {
            throw KmpModelConverters.mapKmpError(error)
        }
    }

    public func submitStepFeedback(
        cascadeId: String,
        stepIndex: Int,
        feedback: AntigravityData.MessageFeedbackKind?,
        modelName: String,
        executionId: String,
        isCloud: Bool,
        instanceUuidOverride: String?
    ) async throws {
        do {
            let kmpFeedback = feedback.map {
                KmpBridgeHelpers.shared.messageFeedbackKindFromWire(rawValue: $0.rawValue)
            }
            try await coordinator.setStepFeedback(
                cascadeId: cascadeId,
                stepIndex: Int32(stepIndex),
                feedback: kmpFeedback,
                modelName: modelName,
                executionId: executionId,
                isCloud: isCloud,
                instanceUuidOverride: instanceUuidOverride
            )
        } catch {
            throw KmpModelConverters.mapKmpError(error)
        }
    }

    public func forkConversation(
        cascadeId: String,
        forkAtStepIndex: Int,
        target: AntigravityData.ForkConversationTarget,
        isCloud: Bool,
        instanceUuidOverride: String?
    ) async throws -> AntigravityData.ForkConversationResult? {
        do {
            let kmpTarget = KmpBridgeHelpers.shared.forkConversationTargetFromWire(rawValue: target.rawValue)
            guard let res = try await coordinator.forkConversation(
                cascadeId: cascadeId,
                forkAtStepIndex: Int32(forkAtStepIndex),
                target: kmpTarget,
                isCloudOverride: KotlinBoolean(bool: isCloud),
                instanceUuidOverride: instanceUuidOverride
            ) else {
                if let errText = coordinator.chatState.value.stepLoadErrorText,
                   !errText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                    throw AntigravityRPCError.httpError(statusCode: 500, body: errText)
                }
                return nil
            }
            return AntigravityData.ForkConversationResult(
                newCascadeId: res.newCascadeId,
                newWorkspaceUri: res.newWorkspaceUri,
                newWorkspaceName: res.newWorkspaceName,
                forkedAtStepIndex: Int(res.forkedAtStepIndex),
                newProjectId: res.newProjectId,
                newEnvironmentId: res.newEnvironmentId,
                warnings: res.warnings
            )
        } catch {
            throw KmpModelConverters.mapKmpError(error)
        }
    }

    public func fetchRepoBranches(
        repoUri: String,
        instanceUuidOverride: String?,
        forceRefresh: Bool
    ) async throws -> AntigravityData.RepoBranchesSnapshot? {
        do {
            guard let snap = try await coordinator.refreshRepoBranches(
                repoUri: repoUri,
                instanceUuidOverride: instanceUuidOverride,
                forceRefresh: forceRefresh,
                freshTtlMs: Int64(AntigravityData.RepoBranchesSnapshot.defaultCacheFreshTTL * 1000)
            ) else {
                return nil
            }
            let branches = snap.branches.map { b in
                AntigravityData.RepoBranchInfo(
                    name: b.name,
                    isCurrentBranch: b.isCurrentBranch,
                    worktreePath: b.worktreePath,
                    lastCommitAgeLabel: b.lastCommitAgeLabel
                )
            }
            let fetchedAt = snap.fetchedAtEpochMs > 0
                ? Date(timeIntervalSince1970: TimeInterval(snap.fetchedAtEpochMs) / 1000.0)
                : Date()
            return AntigravityData.RepoBranchesSnapshot(
                repoUri: snap.repoUri,
                repoPath: snap.repoPath,
                repoName: snap.repoName,
                branches: branches,
                headCommit: snap.headCommit,
                fetchedAt: fetchedAt
            )
        } catch {
            throw KmpModelConverters.mapKmpError(error)
        }
    }

    public func repoBranchFailure(repoUri: String, instanceUuid: String?) -> AntigravityData.SheetListFailure? {
        coordinator.workspaceStore.repoBranchFailure(repoUri: repoUri, instanceUuid: instanceUuid)
            .map(KmpModelConverters.toSwiftListFailure)
    }

    public func createWorktree(
        repoUri: String,
        baseBranchName: String,
        promptText: String?,
        instanceUuidOverride: String?
    ) async throws -> AntigravityData.CreateWorktreeResult? {
        do {
            let res = try await coordinator.createWorktreeForBranch(
                repoUri: repoUri,
                baseBranchName: baseBranchName,
                repoPath: nil,
                worktreeName: nil,
                promptText: promptText,
                instanceUuidOverride: instanceUuidOverride
            )
            return AntigravityData.CreateWorktreeResult(
                worktreeDirUri: res.worktreeDirUri,
                worktreeName: res.worktreeName
            )
        } catch {
            throw KmpModelConverters.mapKmpError(error)
        }
    }

    public var supportsNativePermissionSync: Bool { true }

    public func fetchSyncedPermissionSettings(
        instanceUuidOverride: String?
    ) async throws -> AntigravityData.SyncedPermissionSettingsSnapshot? {
        do {
            guard let snapshot = try await coordinator.refreshPermissionSettings(
                instanceUuidOverride: instanceUuidOverride
            ) else {
                return nil
            }
            return KmpModelConverters.toSwiftPermissionSettingsSnapshot(snapshot)
        } catch {
            throw KmpModelConverters.mapKmpError(error)
        }
    }

    public func setAppLanguage(_ language: AntigravityData.AppLanguage) {
        coordinator.settingsStore.setAppLanguage(language: language.isChinese ? .zhHans : .english)
    }

    public func updateGlobalPermissionPreset(
        _ preset: AntigravityData.AgentPermissionPreset,
        isRemote: Bool,
        instanceUuidOverride: String?
    ) async throws -> AntigravityData.PermissionPresetWriteResult {
        do {
            guard let kmpPreset = KmpBridgeHelpers.shared.permissionPresetFromRaw(rawValue: preset.rawValue) else {
                return AntigravityData.PermissionPresetWriteResult(succeeded: false)
            }
            let res = try await coordinator.updateGlobalPermissionPreset(
                preset: kmpPreset,
                isRemote: isRemote,
                instanceUuidOverride: instanceUuidOverride
            )
            return AntigravityData.PermissionPresetWriteResult(
                succeeded: res.succeeded,
                errorMessage: res.errorMessage,
                isOffline: res.isOffline,
                detail: res.detail
            )
        } catch {
            throw KmpModelConverters.mapKmpError(error)
        }
    }

    public func updateConversationPermissionPreset(
        cascadeId: String?,
        preset: AntigravityData.AgentPermissionPreset,
        isRemote: Bool,
        instanceUuidOverride: String?
    ) async throws -> AntigravityData.PermissionPresetWriteResult {
        do {
            guard let kmpPreset = KmpBridgeHelpers.shared.permissionPresetFromRaw(rawValue: preset.rawValue) else {
                return AntigravityData.PermissionPresetWriteResult(succeeded: false)
            }
            let res = try await coordinator.updateConversationPermissionPreset(
                cascadeId: cascadeId,
                preset: kmpPreset,
                isRemote: isRemote,
                instanceUuidOverride: instanceUuidOverride
            )
            return AntigravityData.PermissionPresetWriteResult(
                succeeded: res.succeeded,
                errorMessage: res.errorMessage,
                isOffline: res.isOffline,
                detail: res.detail
            )
        } catch {
            throw KmpModelConverters.mapKmpError(error)
        }
    }

    public func resolveEmbedResource(
        uri: String,
        cascadeId: String?
    ) async throws -> AntigravityData.ResolvedEmbedResource? {
        do {
            guard let kmp = try await coordinator.resolveEmbedResource(
                uri: uri,
                cascadeId: cascadeId
            ) else {
                return nil
            }
            return KmpModelConverters.toSwiftResolvedEmbedResource(kmp)
        } catch {
            throw KmpModelConverters.mapKmpError(error)
        }
    }

    public func fetchEmbedResourceChunk(
        uri: String,
        offset: Int64,
        cascadeId: String?
    ) async -> AntigravityData.ResolvedEmbedResource? {
        guard let kmp = try? await coordinator.fetchEmbedResourceChunk(
            uri: uri,
            offset: offset,
            cascadeId: cascadeId
        ) else {
            return nil
        }
        return KmpModelConverters.toSwiftResolvedEmbedResource(kmp)
    }

    public func refreshSwarmBoard(
        cascadeId: String,
        forceRefresh: Bool
    ) async -> AntigravityData.SwarmBoardPayload? {
        guard let kmp = try? await coordinator.refreshSwarmBoard(
            cascadeId: cascadeId,
            forceRefresh: forceRefresh
        ) else {
            return nil
        }
        return KmpModelConverters.convertSwarmBoard(kmp)
    }

    public func swarmBoardFailure(cascadeId: String) async -> AntigravityData.SheetListFailure? {
        let state = coordinator.orchestrationStore.state.value
        guard state.swarmBoardCascadeId == cascadeId else { return nil }
        return state.swarmBoardFailure.map(KmpModelConverters.toSwiftListFailure)
    }

    public func activateSwarmForConversation(cascadeId: String) async {
        _ = try? await coordinator.activateSwarmForConversation(cascadeId: cascadeId)
    }

    public var lastHandshakeDiagnostic: String {
        coordinator.lastHandshakeDiagnostic()
    }

    public func cancelPendingConnectionAttempt() {
        coordinator.cancelPendingConnectionAttempt()
    }
    #else
    public static func makeDefault() -> (any AntigravityKmpEnginePort)? { nil }
    public var engineName: String { "Unavailable" }
    public var currentConnectGeneration: Int64 { 0 }

    public var isSummaryStreamHealthy: Bool { false }
    public var isUsingShortPollingFallback: Bool { false }
    public var connectionDiagnosticsReport: String { "" }
    public func beginLaunchOrResumeSession(triggerLabel: String, targetHostId: String?, cacheState: String) {}
    public func markLaunchResumeMilestone(stage: String, targetHostId: String?, platformRelativeOffsetMs: Int64?) {}
    public func recordLaunchResumeHydration(domain: String, succeeded: Bool, errorTag: String?) {}
    public func evaluateSmartHeartbeatDecision(isReadingActiveChat: Bool) -> AntigravityData.SmartHeartbeatDecisionSnapshot? { nil }
    public func recordSmartHeartbeatIdleProbeOutcome(isSuccess: Bool, elapsedSinceLastRealEvidenceMs: Int64, requiredIdleWindowMs: Int64, isExcludedSample: Bool) {}
    public func setHostPickerVisible(_ visible: Bool) {}
    public func recordActiveChatProgress(cascadeId: String) {}
    public func allCapabilityProfiles() async -> [String: AntigravityData.HostCapabilityProfile] { [:] }
    public func isWeakNetworkLink() async -> Bool { false }
    public func currentNetworkQualitySnapshot(targetHostId: String?) async -> AntigravityData.KmpNetworkQualitySnapshot? { nil }
    public func shouldAdmitRequest(hostId: String?, isInteractiveOrEssential: Bool) -> Bool { true }
    public func hostCircuitStateLabel(hostId: String?) -> String { "healthy" }
    public func notifyExplicitUserReconnect(hostId: String?) {}
    public var supportsNativeModelCatalog: Bool { false }
    public var supportsNativeRepoBranches: Bool { false }
    public var supportsNativeAutomations: Bool { false }
    public var supportsNativeUserProfile: Bool { false }
    public func handleMemoryPressure(levelCode: Int) {}
    public var hasActiveBackendClient: Bool { false }
    public func resolveEmbedResource(uri: String, cascadeId: String?) async throws -> AntigravityData.ResolvedEmbedResource? { nil }
    public func fetchEmbedResourceChunk(uri: String, offset: Int64, cascadeId: String?) async -> AntigravityData.ResolvedEmbedResource? { nil }
    public func refreshSwarmBoard(cascadeId: String, forceRefresh: Bool) async -> AntigravityData.SwarmBoardPayload? { nil }
    public func activateSwarmForConversation(cascadeId: String) async {}
    public var lastHandshakeDiagnostic: String { "" }
    public func cancelPendingConnectionAttempt() {}
    public func connectDirectLan(endpointURLString: String, csrfToken: String, certSHA256: String?, hostName: String, isRestoringSavedSession: Bool) async throws -> AntigravityData.BackendHandshakeResult { throw AntigravityRPCError.invalidEndpoint }
    public func connectCloudRelay(relayURLString: String, sessionCookie: String, authUser: String?, resolvedInstanceUuid: String?, relayApiKey: String?, hostName: String, isRestoringSavedSession: Bool, strictTargetMatch: Bool) async throws -> AntigravityData.BackendHandshakeResult { throw AntigravityRPCError.invalidEndpoint }
    public func probeHostReachability(allowCrossHostFallback: Bool) async throws -> AntigravityData.HostReachabilityProbeResult { throw AntigravityRPCError.invalidEndpoint }
    public func probeHostReachability(allowCrossHostFallback: Bool, verifyEndToEnd: Bool) async throws -> AntigravityData.HostReachabilityProbeResult { throw AntigravityRPCError.invalidEndpoint }
    public func probeHostReachability(allowCrossHostFallback: Bool, verifyEndToEnd: Bool, deferOfflineTransition: Bool) async throws -> AntigravityData.HostReachabilityProbeResult { throw AntigravityRPCError.invalidEndpoint }
    public func isRelayInstanceKnownLive(_ instanceUuid: String) async -> Bool { false }
    public func refreshWorkspacesAndSummaries(hostScope: AntigravityData.AgentsHostFilterScope, skipRelayListRefresh: Bool) async throws -> AntigravityData.KmpFederatedSyncResult { throw AntigravityRPCError.invalidEndpoint }
    public func syncSteps(cascadeId: String, knownStepCount: Int, isCloud: Bool, instanceUuidOverride: String?) async throws -> [AntigravityData.CascadeStep] { [] }
    public func preloadSteps(cascadeId: String, knownStepCount: Int, isCloud: Bool, instanceUuidOverride: String?, requireRemoteRefresh: Bool) async throws -> [AntigravityData.CascadeStep] { [] }
    public func startConversation(workspaceUri: String, initialPrompt: String, modelId: String, cloudProjectId: String?, isCloud: Bool, instanceUuidOverride: String?) async throws -> String { "" }
    public func sendMessage(cascadeId: String, message: String, workspaceUri: String, attachments: [AntigravityData.ComposerAttachmentChip], modelId: String, effort: AntigravityData.ThinkingEffortLevel, mode: AntigravityData.CascadeExecutionMode, agentPersona: String, isCloud: Bool, cloudProjectId: String?, permissionPreset: AntigravityData.AgentPermissionPreset?, instanceUuidOverride: String?, isOptimisticDraft: Bool) async throws -> AntigravityData.KmpSendMessageResult { KmpSendMessageResult(resolvedCascadeId: cascadeId, dispatchedLive: false, queuedInOutbox: false) }
    public func resolveWaitingInteraction(step: AntigravityData.CascadeStep, decision: AntigravityData.InteractionDecision, workspaceUri: String?, instanceUuidOverride: String?) async throws -> AntigravityData.CascadeUserInteractionPayload { throw AntigravityRPCError.interactionRejected }
    public func cancelActiveTurn(cascadeId: String, instanceUuidOverride: String?) async throws {}
    public func replayPendingOutbox(modelId: String, effort: AntigravityData.ThinkingEffortLevel, mode: AntigravityData.CascadeExecutionMode) async -> Int { 0 }
    public func replayPendingOutboxWithMigrations(modelId: String, effort: AntigravityData.ThinkingEffortLevel, mode: AntigravityData.CascadeExecutionMode) async -> AntigravityData.KmpOutboxReplayResult { KmpOutboxReplayResult(replayedCount: 0) }
    public func replayPendingOutboxNow(modelId: String, effort: AntigravityData.ThinkingEffortLevel, mode: AntigravityData.CascadeExecutionMode) async -> AntigravityData.KmpOutboxReplayResult { KmpOutboxReplayResult(replayedCount: 0) }
    public func dismissFailedSend(cascadeId: String) async -> Bool { false }
    public func hydratePersistedDeliveryState() async -> Bool { false }
    public func chatDeliveryStateUpdatesStream() -> AsyncStream<AntigravityData.KmpChatDeliveryStateSnapshot> { AsyncStream { $0.finish() } }
    public func listAutomations(includeAllOnlineLocalHosts: Bool) async throws -> [AntigravityData.AutomationItem]? { nil }
    public func listAutomations(includeAllOnlineLocalHosts: Bool, targetInstanceUuid: String?) async throws -> [AntigravityData.AutomationItem]? { nil }
    public func createAutomation(displayName: String, prompt: String, cronExpression: String, projectSlug: String, projectId: String?, allProjects: Bool, modelArg: String?, description: String, enableImmediately: Bool, instanceUuidOverride: String?) async throws -> AntigravityData.AutomationItem? { nil }
    public func triggerAutomationNow(automationId: String, instanceUuidOverride: String?) async throws -> Bool { false }
    public func fetchSidecarRunRecords(sidecarId: String, instanceUuidOverride: String?) async throws -> [AntigravityData.AutomationRunRecord]? { nil }
    public func listCloudTriggerOptions() async throws -> AntigravityData.CloudTriggerAuthState? { nil }
    public func renewCloudTriggerCredentials(triggerIds: [String]) async throws -> AntigravityData.CloudTriggerRenewCredentialsResult? { nil }
    public func switchToRelayInstance(_ instance: AntigravityData.RelayInstanceInfo) async throws {}
    public func deleteRelayInstance(instanceUuid: String) async throws {}
    public func syncSelectedHostScope(_ scope: AntigravityData.AgentsHostFilterScope) {}
    public func summaryUpdatesStream() -> AsyncStream<[AntigravityData.CascadeSummary]> { AsyncStream { $0.finish() } }
    public func workspaceUpdatesStream() -> AsyncStream<[AntigravityData.WorkspaceInfo]> { AsyncStream { $0.finish() } }
    public func onBackground() {}
    public func onForeground() async {}
    public func ensureSummaryStreamRunning(forceRestart: Bool) async -> Bool { false }
    public func stopSummaryStream() {}
    public func resetTransportConnectionPool(reason: String, force: Bool) async {}
    public func renewCloudSessionIfStale(force: Bool) async -> Bool { false }
    public func disconnectAndClearCredentials() async {}
    public func fetchUserDisplayName() async -> String? { nil }
    public func fetchModelCatalog(forceRefresh: Bool) async -> AntigravityData.AntigravityRPCClient.LiveModelCatalogResult? { nil }
    public func fetchModelCatalog(forceRefresh: Bool, preferCloud: Bool) async -> AntigravityData.AntigravityRPCClient.LiveModelCatalogResult? { nil }
    public func fetchModelCatalog(forceRefresh: Bool, preferCloud: Bool, userInitiated: Bool) async -> AntigravityData.AntigravityRPCClient.LiveModelCatalogResult? { nil }
    public func checkForAppUpdate(currentVersion: String, channel: AntigravityData.AppDistributionChannel, iosAppStoreId: String, forceRefresh: Bool) async -> AntigravityData.AppUpdateCheckResult? { nil }
    public func resolveGitHubPullRequests(_ pullRequests: [AntigravityData.GitHubPullRequestInfo], forceRefresh: Bool) async -> [AntigravityData.GitHubPullRequestInfo] { [] }
    public func markPullRequestOpenedExternally(_ pullRequest: AntigravityData.GitHubPullRequestInfo) {}
    #endif
}
