import Foundation

extension AntigravitySessionStore {
    private static let maxTurnChangesSummaries = 128
    private static let maxScopedTurnDiffs = 16

    /// Scope key isolating per-turn Changed Files caches by signed-in account and target host/cloud.
    public func turnChangesScopeKey(for cascadeId: String) -> String {
        let matched = summaries.first {
            $0.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier($0.cascadeId, cascadeId)
        } ?? activeSummary
        let hostPart: String
        if matched?.isCloud == true {
            hostPart = "cloud"
        } else if let origin = matched?.originInstanceUuid?.trimmingCharacters(in: .whitespacesAndNewlines), !origin.isEmpty {
            hostPart = origin
        } else {
            let activeId = activeHost.instanceId.trimmingCharacters(in: .whitespacesAndNewlines)
            hostPart = activeId.isEmpty ? "default" : activeId
        }
        return "\(activeAuthUser)|\(hostPart)"
    }

    public func turnChangesSummary(for cascadeId: String, stepIndex: Int) -> TurnChangesSummary? {
        let key = TurnChangesKey(
            scopeKey: turnChangesScopeKey(for: cascadeId),
            cascadeId: cascadeId,
            stepIndex: stepIndex
        )
        if case .loaded(let summary) = turnChangesSummaries[key] {
            return summary
        }
        return nil
    }

    /// O(1) amortized lookup for the turn-changes anchor attached to `stepId`, memoized per
    /// `(cascadeId, stepCount, lastStepIndex, isRunning)` so scrolling never rescans steps.
    public func turnChangesAnchor(
        forStepId stepId: String,
        cascadeId: String,
        isRunning: Bool,
        isReadOnly: Bool = false
    ) -> TurnChangesAnchor? {
        guard !isReadOnly else { return nil }
        let cid = cascadeId.isEmpty ? activeCascadeId : cascadeId
        let steps = untrackedStepsSnapshot(for: cid)
        let key = (cid, steps.count, steps.last?.stepIndex ?? -1, isRunning)
        if cachedTurnAnchorsKey != key {
            let resolved = TurnChangesAnchorResolver.resolve(
                steps: steps,
                isConversationRunning: isRunning,
                isReadOnly: isReadOnly
            )
            var byId: [String: TurnChangesAnchor] = [:]
            byId.reserveCapacity(resolved.count)
            for anchor in resolved {
                byId[anchor.anchorStepId] = anchor
            }
            cachedTurnAnchorsKey = key
            cachedTurnAnchorsByStepId = byId
        }
        return cachedTurnAnchorsByStepId[stepId]
    }

    /// Resolves the deliverable cards (documents, HTML pages, links, waiting plan) anchored under `stepId`.
    /// Zero network calls: derives from live steps, `activeArtifacts`, and `conversationOverview.pullRequests`.
    public func turnDeliverablesSlot(
        forStepId stepId: String,
        cascadeId: String,
        isRunning: Bool,
        isReadOnly: Bool = false
    ) -> TurnDeliverablesSlot? {
        guard !isReadOnly else { return nil }
        let cid = cascadeId.isEmpty ? activeCascadeId : cascadeId
        let steps = untrackedStepsSnapshot(for: cid)
        let prefix = "\(cid)|"
        let proceeding = Set(proceedingPlanKeys.compactMap { $0.hasPrefix(prefix) ? String($0.dropFirst(prefix.count)) : nil })
        let proceeded = Set(proceededPlanKeys.compactMap { $0.hasPrefix(prefix) ? String($0.dropFirst(prefix.count)) : nil })
        let offlineComputer: String? = isConversationHostKnownOffline(for: cid)
            ? openConversationComputerName(appearancePreferences.language)
            : nil
        let mergedOverviewPullRequests: [GitHubPullRequestInfo] =
            conversationOverview.pullRequests + Array(resolvedPullRequestsByKey.values)
        let slots = TurnDeliverableResolver.resolve(
            steps: steps,
            remoteArtifacts: activeArtifacts,
            overviewPullRequests: mergedOverviewPullRequests,
            projectRoot: activeSummary?.workspaceUri ?? selectedWorkspaceUri,
            isConversationRunning: isRunning,
            isReadOnly: isReadOnly,
            planCommentCount: planComments.count,
            proceedingPlanPaths: proceeding,
            proceededPlanPaths: proceeded,
            offlineComputerName: offlineComputer,
            language: appearancePreferences.language
        )
        return slots[stepId]
    }

    public func scopedTurnDiffState(for scope: TurnDiffReviewScope) -> ScopedTurnDiffState {
        let key = TurnChangesKey(
            scopeKey: turnChangesScopeKey(for: scope.cascadeId),
            cascadeId: scope.cascadeId,
            stepIndex: scope.turnStepIndex
        )
        return scopedTurnDiffs[key] ?? ScopedTurnDiffState()
    }

    public func isTurnChangesExpanded(cascadeId: String, stepIndex: Int) -> Bool {
        let key = TurnChangesKey(
            scopeKey: turnChangesScopeKey(for: cascadeId),
            cascadeId: cascadeId,
            stepIndex: stepIndex
        )
        return expandedTurnChangesKeys.contains(key)
    }

    public func toggleTurnChangesExpanded(cascadeId: String, stepIndex: Int) {
        let key = TurnChangesKey(
            scopeKey: turnChangesScopeKey(for: cascadeId),
            cascadeId: cascadeId,
            stepIndex: stepIndex
        )
        if expandedTurnChangesKeys.contains(key) {
            expandedTurnChangesKeys.remove(key)
        } else {
            expandedTurnChangesKeys.insert(key)
        }
    }

    public func turnChangesOfflineNoticeComputer(for cascadeId: String, stepIndex: Int) -> String? {
        let key = TurnChangesKey(
            scopeKey: turnChangesScopeKey(for: cascadeId),
            cascadeId: cascadeId,
            stepIndex: stepIndex
        )
        return turnChangesOfflineNoticeByKey[key]
    }

    public func isConversationHostKnownOffline(for cascadeId: String) -> Bool {
        if isVerificationMode { return false }
        if !isDeviceNetworkReachable { return true }
        let matched = summaries.first {
            $0.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier($0.cascadeId, cascadeId)
        } ?? activeSummary
        if matched?.isCloud == true {
            return hasPairedBackend && !isCloudOnline && !isLiveBackendConnected
        }
        if let origin = matched?.originInstanceUuid?.trimmingCharacters(in: .whitespacesAndNewlines), !origin.isEmpty,
           let relayInstance = availableRelayInstances.first(where: { $0.uuid == origin }) {
            return relayInstance.status != .connected
        }
        return hasPairedBackend && !isLiveBackendConnected && rpcClient == nil
    }

    /// Seeds a loaded summary directly (for deterministic previews, fixtures, and tests).
    public func seedTurnChangesSummary(
        _ summary: TurnChangesSummary,
        diffs: [FilePatchDiff]? = nil
    ) {
        let scopeKey = turnChangesScopeKey(for: summary.cascadeId)
        let key = TurnChangesKey(scopeKey: scopeKey, cascadeId: summary.cascadeId, stepIndex: summary.requestStepIndex)
        storeTurnChangesEntry(.loaded(summary), for: key)
        if let diffs {
            let reviewKey = TurnChangesKey(scopeKey: scopeKey, cascadeId: summary.cascadeId, stepIndex: summary.reviewStepIndex)
            storeScopedTurnDiff(
                ScopedTurnDiffState(diffs: diffs, isLoading: false, loadedFullTurn: true, failure: nil),
                for: reviewKey
            )
        }
    }

    /// Allows failed summary entries for `cascadeId` (or all conversations) to retry once after
    /// the computer comes back online or the conversation is reopened.
    public func allowTurnChangesRetry(for cascadeId: String? = nil) {
        let scopeKey = cascadeId.map { turnChangesScopeKey(for: $0) }
        let filteredSummaries = turnChangesSummaries.filter { key, entry in
            guard case .failed = entry else { return true }
            let scopeMatches = scopeKey == nil || key.scopeKey == scopeKey
            let cidMatches = cascadeId == nil || key.cascadeId == cascadeId
            return !(scopeMatches && cidMatches)
        }
        if filteredSummaries.count != turnChangesSummaries.count {
            turnChangesSummaries = filteredSummaries
        }
        if let cascadeId {
            let filteredNotices = turnChangesOfflineNoticeByKey.filter { $0.key.cascadeId != cascadeId }
            if filteredNotices.count != turnChangesOfflineNoticeByKey.count {
                turnChangesOfflineNoticeByKey = filteredNotices
            }
        } else if !turnChangesOfflineNoticeByKey.isEmpty {
            turnChangesOfflineNoticeByKey.removeAll()
        }
    }

    private func clearTurnChangesOfflineNotice(for key: TurnChangesKey) {
        guard turnChangesOfflineNoticeByKey[key] != nil else { return }
        turnChangesOfflineNoticeByKey.removeValue(forKey: key)
    }

    private var canUseKmpTurnDiff: Bool {
        guard let engineRef = kmpEngine else { return false }
        return engineRef.supportsNativeTurnDiff && engineRef.hasActiveBackendClient
    }

    private var canLoadTurnDiff: Bool {
        canUseKmpTurnDiff || rpcClient != nil
    }

    /// Enqueues a lightweight `GetTurnDiff(stats_only = true)` fetch for one ended turn.
    /// Serialized one turn at a time; never mutates `activeTurnDiffs`; never synthesizes from steps.
    public func requestTurnChangesSummary(
        cascadeId: String,
        stepIndex: Int,
        forceRefresh: Bool = false
    ) {
        guard !isVerificationMode, !cascadeId.isEmpty, stepIndex >= 0 else { return }
        guard canLoadTurnDiff else { return }
        let scopeKey = turnChangesScopeKey(for: cascadeId)
        let key = TurnChangesKey(scopeKey: scopeKey, cascadeId: cascadeId, stepIndex: stepIndex)
        if !forceRefresh {
            if turnChangesSummaries[key] != nil { return }
        }
        if inFlightTurnChangesKeys.contains(key) || turnChangesFetchQueue.contains(where: { $0.key == key }) {
            return
        }
        let matched = summaries.first {
            $0.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier($0.cascadeId, cascadeId)
        } ?? activeSummary
        turnChangesFetchQueue.append((
            key: key,
            cascadeId: cascadeId,
            stepIndex: stepIndex,
            instanceUuid: matched?.originInstanceUuid,
            isCloud: matched?.isCloud == true
        ))
        startTurnChangesQueueIfNeeded()
    }

    private func startTurnChangesQueueIfNeeded() {
        guard turnChangesQueueTask == nil else { return }
        turnChangesQueueTask = Task { @MainActor [weak self] in
            defer { self?.turnChangesQueueTask = nil }
            while let self, !self.turnChangesFetchQueue.isEmpty {
                let item = self.turnChangesFetchQueue.removeFirst()
                if self.turnChangesSummaries[item.key] != nil { continue }
                guard self.canLoadTurnDiff else { continue }
                self.inFlightTurnChangesKeys.insert(item.key)
                defer { self.inFlightTurnChangesKeys.remove(item.key) }
                do {
                    let summary = try await self.fetchTurnChangesViaKmpOrSwift(
                        cascadeId: item.cascadeId,
                        stepIndex: item.stepIndex,
                        instanceUuidOverride: item.instanceUuid,
                        isCloudHint: item.isCloud
                    )
                    self.storeTurnChangesEntry(.loaded(summary), for: item.key)
                    self.clearTurnChangesOfflineNotice(for: item.key)
                } catch is CancellationError {
                    if Task.isCancelled {
                        return
                    }
                    self.storeTurnChangesEntry(.failed, for: item.key)
                } catch {
                    self.storeTurnChangesEntry(.failed, for: item.key)
                }
            }
        }
    }

    /// Opens the turn-scoped Review page for `summary`, optionally focusing `focusFileUri`.
    ///
    /// - If the turn's diff is already cached in memory, opens immediately even while offline.
    /// - If nothing is cached and the computer is known offline, stays in the conversation,
    ///   records `<Computer> is offline` under the card, turns `Review` into `Retry`, and returns `false`.
    @discardableResult
    public func openTurnDiffReview(
        summary: TurnChangesSummary,
        focusFileUri: String? = nil
    ) -> Bool {
        let scopeKey = turnChangesScopeKey(for: summary.cascadeId)
        let summaryKey = TurnChangesKey(scopeKey: scopeKey, cascadeId: summary.cascadeId, stepIndex: summary.requestStepIndex)
        let reviewKey = TurnChangesKey(scopeKey: scopeKey, cascadeId: summary.cascadeId, stepIndex: summary.reviewStepIndex)
        let hasCached = !(scopedTurnDiffs[reviewKey]?.diffs.isEmpty ?? true)
        if !hasCached && isConversationHostKnownOffline(for: summary.cascadeId) {
            let computer = openConversationComputerName(appearancePreferences.language)
            if turnChangesOfflineNoticeByKey[summaryKey] != computer {
                turnChangesOfflineNoticeByKey[summaryKey] = computer
            }
            return false
        }
        let scope = TurnDiffReviewScope(
            cascadeId: summary.cascadeId,
            summary: summary,
            initialFocusFileUri: focusFileUri
        )
        clearTurnChangesOfflineNotice(for: summaryKey)
        activeTurnDiffReviewScope = scope
        activeRoute = .turnDiffReview
        if !isVerificationMode {
            Task { @MainActor [weak self] in
                await self?.loadScopedTurnDiff(for: scope, forceRefresh: false)
            }
        }
        return true
    }

    public func clearTurnDiffReviewScope() {
        activeTurnDiffReviewScope = nil
    }

    /// Two-stage isolated diff loader for a single turn:
    /// 1. When `scope.initialFocusFileUri` is set and the full turn is not yet cached, requests
    ///    `GetTurnDiff(stepIndex, fileUris: [focusUri])` first so the tapped file renders immediately.
    /// 2. Then requests the rest of the turn (`fileUris: []`) and merges in host order.
    /// Never mutates `activeTurnDiffs`.
    public func loadScopedTurnDiff(
        for scope: TurnDiffReviewScope,
        forceRefresh: Bool = false
    ) async {
        guard !isVerificationMode else { return }
        let scopeKey = turnChangesScopeKey(for: scope.cascadeId)
        let reviewKey = TurnChangesKey(scopeKey: scopeKey, cascadeId: scope.cascadeId, stepIndex: scope.turnStepIndex)
        let summaryKey = TurnChangesKey(scopeKey: scopeKey, cascadeId: scope.cascadeId, stepIndex: scope.summary.requestStepIndex)
        let existing = scopedTurnDiffs[reviewKey]
        if !forceRefresh, let existing, existing.loadedFullTurn, !existing.diffs.isEmpty {
            clearTurnChangesOfflineNotice(for: summaryKey)
            return
        }
        guard canLoadTurnDiff else { return }

        var loadingState = existing ?? ScopedTurnDiffState()
        loadingState.isLoading = true
        loadingState.failure = nil
        storeScopedTurnDiff(loadingState, for: reviewKey)

        let matched = summaries.first {
            $0.cascadeId == scope.cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier($0.cascadeId, scope.cascadeId)
        } ?? activeSummary
        let isCloud = matched?.isCloud == true
        let instanceUuid = matched?.originInstanceUuid
        let focusUri = scope.initialFocusFileUri?.trimmingCharacters(in: .whitespacesAndNewlines)

        do {
            // Stage 1: Prioritize the tapped file via `file_uris`.
            if let focusUri, !focusUri.isEmpty, !(existing?.loadedFullTurn ?? false) {
                let focused: [FilePatchDiff]?
                do {
                    focused = try await fetchTurnDiffViaKmpOrSwift(
                        cascadeId: scope.cascadeId,
                        turnNumber: nil,
                        compareMode: .turn,
                        instanceUuidOverride: instanceUuid,
                        stepIndex: scope.turnStepIndex,
                        isCloudHint: isCloud,
                        fileUris: [focusUri]
                    )
                } catch is CancellationError {
                    throw CancellationError()
                } catch {
                    guard Self.isScopedDiffFilterCapabilityError(error) else {
                        throw error
                    }
                    focused = nil
                }
                if let focused, !focused.isEmpty {
                    var partial = scopedTurnDiffs[reviewKey] ?? ScopedTurnDiffState()
                    partial.diffs = Self.mergeScopedTurnDiffs(
                        existing: partial.diffs,
                        incoming: focused,
                        orderedUris: scope.summary.files.map(\.uri)
                    )
                    partial.isLoading = true
                    partial.failure = nil
                    storeScopedTurnDiff(partial, for: reviewKey)
                    clearTurnChangesOfflineNotice(for: summaryKey)
                }
            }

            try Task.checkCancellation()

            // Stage 2: Load the rest of the turn.
            let fullDiffs = try await fetchTurnDiffViaKmpOrSwift(
                cascadeId: scope.cascadeId,
                turnNumber: nil,
                compareMode: .turn,
                instanceUuidOverride: instanceUuid,
                stepIndex: scope.turnStepIndex,
                isCloudHint: isCloud,
                fileUris: []
            )
            storeScopedTurnDiff(
                ScopedTurnDiffState(diffs: fullDiffs, isLoading: false, loadedFullTurn: true, failure: nil),
                for: reviewKey
            )
            clearTurnChangesOfflineNotice(for: summaryKey)
        } catch is CancellationError {
            if var prev = scopedTurnDiffs[reviewKey] {
                prev.isLoading = false
                storeScopedTurnDiff(prev, for: reviewKey)
            }
        } catch {
            var failed = scopedTurnDiffs[reviewKey] ?? ScopedTurnDiffState()
            failed.isLoading = false
            failed.failure = DiffLoadFailure.from(
                error,
                unsupportedMessage: activeHostCapabilities.userFacingUnsupportedMessage(
                    for: .turnDiff,
                    language: appearancePreferences.language,
                    computer: openConversationComputerName(appearancePreferences.language)
                ),
                computer: openConversationComputerName(appearancePreferences.language),
                channel: activeHost.channel,
                language: appearancePreferences.language
            )
            storeScopedTurnDiff(failed, for: reviewKey)
        }
    }

    private static func isScopedDiffFilterCapabilityError(_ error: Error) -> Bool {
        if ProtocolCompatibilityEngine.isMethodUnimplementedError(error) {
            return true
        }
        if case let AntigravityRPCError.httpError(code, body) = error,
           code == 400,
           let unknownField = ProtocolCompatibilityEngine.extractUnknownProtoFieldName(from: body)?.lowercased(),
           unknownField == "fileuris" || unknownField == "file_uris" {
            return true
        }
        return false
    }

    private func fetchTurnChangesViaKmpOrSwift(
        cascadeId: String,
        stepIndex: Int,
        instanceUuidOverride: String?,
        isCloudHint: Bool
    ) async throws -> TurnChangesSummary {
        let engineRef = kmpEngine
        let clientRef = rpcClient
        if let engineRef, engineRef.supportsNativeTurnDiff, engineRef.hasActiveBackendClient {
            do {
                return try await engineRef.getTurnChanges(
                    cascadeId: cascadeId,
                    stepIndex: stepIndex,
                    instanceUuidOverride: instanceUuidOverride,
                    isCloudHint: isCloudHint
                )
            } catch is CancellationError {
                throw CancellationError()
            } catch {
                let reason = Self.classifyKmpFallbackReason(
                    hasKmpEngine: true,
                    kmpSupportsCapability: true,
                    kmpHasActiveClient: engineRef.hasActiveBackendClient,
                    returnedEmptyOrNil: false,
                    error: error
                )
                guard reason.allowsSwiftRpcFallback, let clientRef else {
                    throw error
                }
                return try await clientRef.getTurnChanges(
                    cascadeId: cascadeId,
                    stepIndex: stepIndex,
                    instanceUuidOverride: instanceUuidOverride,
                    isCloudHint: isCloudHint
                )
            }
        }
        guard let clientRef else {
            throw AntigravityRPCError.httpError(statusCode: 503, body: "Host not connected.")
        }
        return try await clientRef.getTurnChanges(
            cascadeId: cascadeId,
            stepIndex: stepIndex,
            instanceUuidOverride: instanceUuidOverride,
            isCloudHint: isCloudHint
        )
    }

    internal func fetchTurnDiffViaKmpOrSwift(
        cascadeId: String,
        turnNumber: Int?,
        compareMode: DiffCompareMode,
        instanceUuidOverride: String?,
        stepIndex: Int?,
        isCloudHint: Bool,
        fileUris: [String] = []
    ) async throws -> [FilePatchDiff] {
        let engineRef = kmpEngine
        let clientRef = rpcClient
        if let engineRef, engineRef.supportsNativeTurnDiff, engineRef.hasActiveBackendClient {
            do {
                return try await engineRef.getTurnDiff(
                    cascadeId: cascadeId,
                    turnNumber: turnNumber,
                    compareMode: compareMode,
                    instanceUuidOverride: instanceUuidOverride,
                    stepIndex: stepIndex,
                    isCloudHint: isCloudHint,
                    fileUris: fileUris
                )
            } catch is CancellationError {
                throw CancellationError()
            } catch {
                let reason = Self.classifyKmpFallbackReason(
                    hasKmpEngine: true,
                    kmpSupportsCapability: true,
                    kmpHasActiveClient: engineRef.hasActiveBackendClient,
                    returnedEmptyOrNil: false,
                    error: error
                )
                guard reason.allowsSwiftRpcFallback, let clientRef else {
                    throw error
                }
                return try await clientRef.getTurnDiff(
                    cascadeId: cascadeId,
                    turnNumber: turnNumber,
                    compareMode: compareMode,
                    instanceUuidOverride: instanceUuidOverride,
                    stepIndex: stepIndex,
                    isCloudHint: isCloudHint,
                    fileUris: fileUris
                )
            }
        }
        guard let clientRef else {
            throw AntigravityRPCError.httpError(statusCode: 503, body: "Host not connected.")
        }
        return try await clientRef.getTurnDiff(
            cascadeId: cascadeId,
            turnNumber: turnNumber,
            compareMode: compareMode,
            instanceUuidOverride: instanceUuidOverride,
            stepIndex: stepIndex,
            isCloudHint: isCloudHint,
            fileUris: fileUris
        )
    }

    private func storeTurnChangesEntry(_ entry: TurnChangesEntry, for key: TurnChangesKey) {
        turnChangesSummaries[key] = entry
        turnChangesSummaryOrder.removeAll(where: { $0 == key })
        turnChangesSummaryOrder.append(key)
        while turnChangesSummaryOrder.count > Self.maxTurnChangesSummaries {
            let evicted = turnChangesSummaryOrder.removeFirst()
            turnChangesSummaries.removeValue(forKey: evicted)
        }
    }

    private func storeScopedTurnDiff(_ state: ScopedTurnDiffState, for key: TurnChangesKey) {
        scopedTurnDiffs[key] = state
        scopedTurnDiffOrder.removeAll(where: { $0 == key })
        scopedTurnDiffOrder.append(key)
        while scopedTurnDiffOrder.count > Self.maxScopedTurnDiffs {
            let evicted = scopedTurnDiffOrder.removeFirst()
            scopedTurnDiffs.removeValue(forKey: evicted)
        }
    }

    private static func mergeScopedTurnDiffs(
        existing: [FilePatchDiff],
        incoming: [FilePatchDiff],
        orderedUris: [String]
    ) -> [FilePatchDiff] {
        var byPath: [String: FilePatchDiff] = [:]
        var insertionOrder: [String] = []
        for item in existing + incoming {
            if byPath[item.filePath] == nil {
                insertionOrder.append(item.filePath)
            }
            byPath[item.filePath] = item
        }
        guard !orderedUris.isEmpty else {
            return insertionOrder.compactMap { byPath[$0] }
        }
        var ordered: [FilePatchDiff] = []
        var used: Set<String> = []
        for uri in orderedUris {
            if let key = insertionOrder.first(where: { !used.contains($0) && FilePatchDiff.matchesFilePath($0, uri) }),
               let diff = byPath[key] {
                ordered.append(diff)
                used.insert(key)
            }
        }
        for key in insertionOrder where !used.contains(key) {
            if let diff = byPath[key] {
                ordered.append(diff)
            }
        }
        return ordered
    }
}
