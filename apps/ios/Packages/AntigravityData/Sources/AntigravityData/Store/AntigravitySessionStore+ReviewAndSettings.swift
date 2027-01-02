import Foundation
import os

/// Embed & artifact resolution, Implementation Plan & Turn Diff review, Git VCS, customizations, preferences, and extension bridges.
extension AntigravitySessionStore {
    private static let permissionLogger = Logger(subsystem: "dev.antigravity.data", category: "Permissions")

    // MARK: - Embed & Artifact Resource Resolution (`<agent-embed>`, `file:///` Images & HTML Widgets)

    public func harvestEmbedResources(from steps: [CascadeStep]) {
        guard !steps.isEmpty else { return }
        if !isVerificationMode && steps.count > 40 {
            let snapshot = steps
            Task { [weak self] in
                let extracted = await Task.detached(priority: .utility) {
                    SessionProjectionEngine.extractEmbedResources(from: snapshot)
                }.value
                guard !extracted.isEmpty else { return }
                await MainActor.run {
                    guard let self else { return }
                    for res in extracted {
                        if self.resolvedEmbedCache[res.normalizedPath]?.textContent != res.textContent {
                            self.storeResolvedEmbedInCache(res)
                        }
                    }
                }
            }
            return
        }
        for step in steps {
            if let ca = step.codeAction, let content = ca.fileContent, !content.isEmpty {
                let norm = ResolvedEmbedResource.normalizePath(ca.targetFileUri)
                if resolvedEmbedCache[norm]?.textContent != content {
                    let res = ResolvedEmbedResource(
                        uri: ca.targetFileUri,
                        normalizedPath: norm,
                        mimeType: ResolvedEmbedResource.inferredMimeType(for: ca.targetFileUri),
                        textContent: content,
                        binaryData: Data(content.utf8),
                        source: .trajectoryStep
                    )
                    storeResolvedEmbedInCache(res)
                }
            }
            if let vf = step.viewFile, let content = vf.fileContent, !content.isEmpty {
                let norm = ResolvedEmbedResource.normalizePath(vf.fileUri)
                if resolvedEmbedCache[norm]?.textContent != content {
                    let res = ResolvedEmbedResource(
                        uri: vf.fileUri,
                        normalizedPath: norm,
                        mimeType: ResolvedEmbedResource.inferredMimeType(for: vf.fileUri),
                        textContent: content,
                        binaryData: Data(content.utf8),
                        source: .trajectoryStep
                    )
                    storeResolvedEmbedInCache(res)
                }
            }
        }
    }

    public func harvestEmbedResources(from artifacts: [ArtifactSnapshot]) {
        for artifact in artifacts where !artifact.content.isEmpty {
            let norm = ResolvedEmbedResource.normalizePath(artifact.artifactPath)
            let res = ResolvedEmbedResource(
                uri: artifact.artifactPath,
                normalizedPath: norm,
                mimeType: ResolvedEmbedResource.inferredMimeType(for: artifact.artifactPath),
                textContent: artifact.content,
                binaryData: Data(artifact.content.utf8),
                source: .artifactSnapshot
            )
            storeResolvedEmbedInCache(res)
        }
    }

    internal func storeResolvedEmbedInCache(_ resource: ResolvedEmbedResource) {
        if resolvedEmbedCache.count >= 64, resolvedEmbedCache[resource.normalizedPath] == nil {
            if let firstKey = resolvedEmbedCache.keys.first {
                resolvedEmbedCache.removeValue(forKey: firstKey)
            }
        }
        resolvedEmbedCache[resource.normalizedPath] = resource
    }

    public func cachedEmbedResource(for uri: String) -> ResolvedEmbedResource? {
        let norm = ResolvedEmbedResource.normalizePath(uri)
        if let exact = resolvedEmbedCache[norm] {
            return exact
        }
        let targetBase = (norm as NSString).lastPathComponent.lowercased()
        guard !targetBase.isEmpty else { return nil }
        let byBaseMatches = resolvedEmbedCache.values.filter {
            ($0.normalizedPath as NSString).lastPathComponent.lowercased() == targetBase
        }
        // Match `/brain/<id>/<filename>` across host home directory prefixes, or unique basename / suffix match
        if norm.contains("/brain/") || norm.contains("/.gemini/") {
            if let first = byBaseMatches.first {
                return first
            }
        }
        if byBaseMatches.count == 1 {
            return byBaseMatches.first
        }
        if !norm.hasPrefix("/") {
            if let suffixHit = byBaseMatches.first(where: { $0.normalizedPath.hasSuffix("/\(norm)") }) {
                return suffixHit
            }
        }
        return nil
    }

    /// 4-tier resolver for `<agent-embed src="...">` HTML widgets, SVGs, and `file:///` images:
    /// 1. In-memory trajectory & artifact snapshot cache (works offline & over Cloud Relay)
    /// 2. Inline `data:` URI decoding
    /// 3. Direct `http://`/`https://` URL pass-through
    /// 4. Remote host / Companion Bridge / Desktop `GetArtifactSnapshots` / `GetRevisionArtifact` RPC
    public func resolveEmbedResource(
        uri: String,
        cascadeId: String? = nil
    ) async -> ResolvedEmbedResource? {
        try? await loadEmbedResource(uri: uri, cascadeId: cascadeId)
    }

    /// `resolveEmbedResource`, for a place that tells the reason of a failure. Throws `EmbedSignInRefusal` if the
    /// file can't be had because the sign-in was refused, and `CancellationError` if it was called off.
    public func loadEmbedResource(
        uri: String,
        cascadeId: String? = nil
    ) async throws -> ResolvedEmbedResource? {
        let trimmed = uri.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return nil }

        // Tier 1: Local trajectory & artifact cache
        if let cached = cachedEmbedResource(for: trimmed) {
            return cached
        }

        // Tier 2: Inline `data:` URI
        if trimmed.lowercased().hasPrefix("data:"),
           let decoded = ResolvedEmbedResource.decodeDataURI(trimmed) {
            storeResolvedEmbedInCache(decoded)
            return decoded
        }

        // Tier 3: Direct HTTP(S) URL
        let lower = trimmed.lowercased()
        if lower.hasPrefix("https://") || lower.hasPrefix("http://") {
            let direct = ResolvedEmbedResource(
                uri: trimmed,
                normalizedPath: trimmed,
                mimeType: ResolvedEmbedResource.inferredMimeType(for: trimmed),
                textContent: nil,
                binaryData: nil,
                source: .directNetwork
            )
            return direct
        }

        // Tier 4: Live backend RPC fetch (prefer KMP engine for fresh Cloud Relay cookies & Direct Cloud ReadFile, then Swift fallback)
        guard (hasPairedBackend || isLiveBackendConnected),
              isDeviceNetworkReachable,
              !isNetworkingSuspended else {
            return nil
        }

        let effectiveCascadeId = cascadeId ?? activeCascadeId
        let refusal: EmbedSignInRefusal = activeHost.channel == .cloudRelay ? .google : .host
        var isRefusedByEngine = false
        // The engine has the fresher sign-in: what it couldn't find for another reason isn't a matter of the sign-in.
        var isEngineSignedIn = false
        if let engine = kmpEngine {
            do {
                if let kmpFetched = try await engine.resolveEmbedResource(
                    uri: trimmed,
                    cascadeId: effectiveCascadeId
                ) {
                    storeResolvedEmbedInCache(kmpFetched)
                    return kmpFetched
                }
                isEngineSignedIn = engine.hasActiveBackendClient
            } catch AntigravityRPCError.unauthorized {
                isRefusedByEngine = true
            } catch {
                try Task.checkCancellation()
            }
        }

        guard let client = rpcClient else {
            if isRefusedByEngine { throw refusal }
            return nil
        }
        let originUuid = summaries.first(where: { $0.cascadeId == effectiveCascadeId })?.originInstanceUuid
        do {
            if let fetched = try await client.fetchRemoteArtifactResource(
                uri: trimmed,
                cascadeId: effectiveCascadeId,
                instanceUuidOverride: originUuid
            ) {
                storeResolvedEmbedInCache(fetched)
                return fetched
            }
        } catch AntigravityRPCError.unauthorized {
            if !isEngineSignedIn { throw refusal }
        }
        return nil
    }

    /// Fetches the next 2 MB byte chunk for a truncated remote text/code resource using
    /// `current.nextByteOffset`, merges text off the main thread, and updates the in-memory cache.
    public func loadMoreEmbedResource(
        for current: ResolvedEmbedResource,
        cascadeId: String? = nil
    ) async -> ResolvedEmbedResource? {
        guard current.hasMoreRemoteBytes,
              let nextOffset = current.nextByteOffset,
              nextOffset > 0 else {
            return nil
        }
        guard (hasPairedBackend || isLiveBackendConnected),
              isDeviceNetworkReachable,
              !isNetworkingSuspended else {
            return nil
        }
        let effectiveCascadeId = cascadeId ?? activeCascadeId
        let engineRef = kmpEngine
        let clientRef = rpcClient
        let originUuid = summaries.first(where: { $0.cascadeId == effectiveCascadeId })?.originInstanceUuid
        let targetUri = current.uri

        let chunk: ResolvedEmbedResource? = await Task.detached(priority: .userInitiated) {
            if let engineRef,
               let kmpChunk = await engineRef.fetchEmbedResourceChunk(
                   uri: targetUri,
                   offset: nextOffset,
                   cascadeId: effectiveCascadeId
               ) {
                return kmpChunk
            }
            if let clientRef {
                return try? await clientRef.fetchRemoteArtifactResource(
                    uri: targetUri,
                    cascadeId: effectiveCascadeId,
                    instanceUuidOverride: originUuid,
                    startOffset: nextOffset,
                    maxBytesOverride: ResolvedEmbedResource.textPreviewChunkBytes
                )
            }
            return nil
        }.value

        guard let chunk else { return nil }
        let merged = await Task.detached(priority: .userInitiated) {
            let combinedText: String? = {
                switch (current.textContent, chunk.textContent) {
                case let (a?, b?): return a + b
                case let (nil, b?): return b
                case let (a?, nil): return a
                case (nil, nil): return nil
                }
            }()
            return ResolvedEmbedResource(
                uri: current.uri,
                normalizedPath: current.normalizedPath,
                mimeType: current.mimeType,
                textContent: combinedText,
                binaryData: nil,
                source: current.source,
                isTruncated: chunk.isTruncated,
                nextByteOffset: chunk.nextByteOffset
            )
        }.value
        storeResolvedEmbedInCache(merged)
        return merged
    }

    public func updateDisplayOptions(_ transform: (inout AgentDisplayOptions) -> Void) {
        var updated = displayOptions
        transform(&updated)
        guard updated != displayOptions else { return }
        displayOptions = updated
        kmpEngine?.setAutoPinOnMessage(updated.autoPinOnMessage)
        hasModifiedDisplayOptionsInSession = true
        guard !isVerificationMode else { return }
        let opts = displayOptions
        let storeRef = projectionStore
        Task {
            await storeRef.saveDisplayOptions(opts)
        }
    }

    public func resetDisplayOptions() {
        displayOptions = AgentDisplayOptions()
        kmpEngine?.setAutoPinOnMessage(displayOptions.autoPinOnMessage)
        hasModifiedDisplayOptionsInSession = true
        guard !isVerificationMode else { return }
        let opts = displayOptions
        let storeRef = projectionStore
        Task {
            await storeRef.saveDisplayOptions(opts)
        }
    }

    public func markAllConversationsAsRead() {
        let targets = summaries.filter { $0.isUnread }
        applyUnreadBatchLocally(targets: targets, isUnread: false)
        dispatchUnreadBatchRemoteSync(targets: targets, isUnread: false, expectedGeneration: nil)
    }

    /// Marks the given Home Unread conversations as read immediately (optimistic local update +
    /// batched per-host remote sync) and posts a single Undo toast (`"Marked N as read · Undo"`).
    /// Tapping Undo restores `isUnread = true` locally and syncs back remotely.
    public func markHomeUnreadAsReadWithUndo(_ targets: [CascadeSummary]) {
        var seen = Set<String>()
        let uniqueTargets = targets.filter { !$0.cascadeId.isEmpty && $0.isUnread && seen.insert($0.cascadeId).inserted }
        guard !uniqueTargets.isEmpty else { return }

        unreadBatchWriteGeneration &+= 1
        let gen = unreadBatchWriteGeneration
        applyUnreadBatchLocally(targets: uniqueTargets, isUnread: false)
        dispatchUnreadBatchRemoteSync(targets: uniqueTargets, isUnread: false, expectedGeneration: gen)

        postActionFeedback(
            .markedAllRead(count: uniqueTargets.count),
            onAction: { [weak self] in
                guard let self else { return }
                self.unreadBatchWriteGeneration &+= 1
                let undoGen = self.unreadBatchWriteGeneration
                self.applyUnreadBatchLocally(targets: uniqueTargets, isUnread: true)
                self.dispatchUnreadBatchRemoteSync(targets: uniqueTargets, isUnread: true, expectedGeneration: undoGen)
            }
        )
    }

    internal func applyUnreadBatchLocally(targets: [CascadeSummary], isUnread: Bool) {
        let targetIds = Set(targets.map(\.cascadeId))
        guard !targetIds.isEmpty else { return }
        let now = Date()
        for cid in targetIds {
            recordPendingUnreadOverride(cascadeId: cid, isUnread: isUnread)
            // It would mark the conversation as read again with the next list.
            if isUnread {
                clearPendingMarkRead(cascadeId: cid)
                clearConfirmedReadGuard(cascadeId: cid)
            }
        }
        // A refreshed list can name a cloud conversation by its full id where the tap still had the short one.
        let bareTargetIds = Set(targetIds.filter { $0.contains("/") }.map(AntigravityCloudDetector.bareCascadeIdentifier))
        var clearedNotificationIds = Set<String>()
        for idx in summaries.indices {
            let cid = summaries[idx].cascadeId
            let isTarget = targetIds.contains(cid) || (cid.contains("/")
                ? targetIds.contains(AntigravityCloudDetector.bareCascadeIdentifier(cid))
                : bareTargetIds.contains(cid))
            guard isTarget else { continue }
            if isUnread {
                locallyViewedAtByCascadeId.removeValue(forKey: cid)
            } else {
                let viewedAt = max(now, summaries[idx].updatedAt)
                locallyViewedAtByCascadeId[cid] = viewedAt
                if clearedNotificationIds.insert(cid).inserted {
                    onMarkReadNotificationClear?(cid)
                }
            }
            summaries[idx].isUnread = isUnread
            if isUnread {
                summaries[idx].isMarkedAsUnread = true
            }
            summaries[idx].hasAuthoritativeAnnotations = true
            if hasPairedBackend || isLiveBackendConnected {
                summaries[idx].statusSubtitle = AntigravityRPCClient.buildLiveStatusSubtitle(
                    status: summaries[idx].status,
                    stepCount: summaries[idx].stepCount,
                    isUnread: isUnread,
                    isBackgroundWorking: summaries[idx].isBackgroundWorking,
                    backgroundTaskCount: summaries[idx].backgroundTaskCount,
                    hasRunningSubagents: summaries[idx].hasRunningSubagents
                )
            }
        }
        if !isUnread {
            for cid in targetIds where !clearedNotificationIds.contains(cid) {
                let matchedAlready = clearedNotificationIds.contains {
                    AntigravityCloudDetector.matchesCascadeIdentifier($0, cid)
                }
                if !matchedAlready, clearedNotificationIds.insert(cid).inserted {
                    onMarkReadNotificationClear?(cid)
                }
            }
        }
        let snapshot = summaries
        let storeRef = projectionStore
        Task {
            await storeRef.saveProjectedSummaries(snapshot)
        }
    }

    private func dispatchUnreadBatchRemoteSync(
        targets: [CascadeSummary],
        isUnread: Bool,
        expectedGeneration: Int?
    ) {
        guard !isVerificationMode, !targets.isEmpty else { return }
        let syncItems = targets.filter { !$0.cascadeId.hasPrefix("cas-") }
        guard !syncItems.isEmpty else { return }
        if !isUnread {
            let now = Date()
            for item in syncItems {
                _ = applyPendingMarkReadLocally(
                    cascadeId: item.cascadeId,
                    now: now,
                    instanceUuidOverride: item.originInstanceUuid
                )
            }
        }
        let canSync = hasPairedBackend || isLiveBackendConnected || (targets.contains(where: \.isCloud) && isCloudOnline)
        guard canSync else { return }
        let clientRef = rpcClient
        let engineRef = kmpEngine

        Task { [weak self] in
            if let expectedGeneration, let self, self.unreadBatchWriteGeneration != expectedGeneration {
                return
            }
            // Group by origin host UUID so Desktop / Cloud Relay sends only 1 batched RPC per host.
            let grouped = Dictionary(grouping: syncItems) { summary -> String in
                summary.isCloud ? "__cloud__" : (summary.originInstanceUuid ?? "")
            }
            for (groupKey, items) in grouped {
                if let expectedGeneration, let self, self.unreadBatchWriteGeneration != expectedGeneration {
                    return
                }
                let ids = items.map(\.cascadeId)
                let updatedAtMap = Dictionary(uniqueKeysWithValues: items.map { ($0.cascadeId, $0.updatedAt) })
                let hostUuid = (groupKey == "__cloud__" || groupKey.isEmpty) ? nil : groupKey
                let cloudIds: Set<String> = groupKey == "__cloud__" ? Set(ids) : []
                do {
                    if let engineRef, engineRef.supportsNativePinSync {
                        try await engineRef.setConversationsUnreadBatch(
                            cascadeIds: ids,
                            isUnread: isUnread,
                            instanceUuidOverride: hostUuid
                        )
                        if !isUnread, let self {
                            let confirmedNow = Date()
                            let confirmedMap = Dictionary(uniqueKeysWithValues: items.map {
                                ($0.cascadeId, max(confirmedNow, $0.updatedAt))
                            })
                            self.confirmServerViewedTimes(confirmedMap, now: confirmedNow)
                        }
                    } else if let activeClient = self?.rpcClient ?? clientRef {
                        let confirmedById = try await activeClient.setCascadesUnreadBatch(
                            cascadeIds: ids,
                            isUnread: isUnread,
                            updatedAtByCascadeId: updatedAtMap,
                            instanceUuidOverride: hostUuid,
                            cloudCascadeIds: cloudIds
                        )
                        if !isUnread, !confirmedById.isEmpty {
                            self?.confirmServerViewedTimes(confirmedById)
                        }
                    }
                    if !isUnread, let self {
                        for cid in ids {
                            self.clearPendingMarkRead(cascadeId: cid)
                        }
                    }
                } catch {
                    if !isUnread, let self, Self.isExplicitHostRefusalForMarkRead(error) {
                        for cid in ids {
                            self.clearPendingMarkRead(cascadeId: cid)
                        }
                    }
                    await self?.refreshHostCapabilitiesFromClient()
                }
            }
        }
    }


    // MARK: - Implementation Plan Review Actions (`UE11`)

    @discardableResult
    public func addPlanComment(
        targetFilePath: String = "settlement/settlement_test.go",
        quotedSpan: String = "remove the package-level clk variable",
        body: String
    ) -> PlanInlineComment? {
        let trimmed = body.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return nil }
        let comment = PlanInlineComment(
            authorInitials: "WL",
            authorName: "You",
            statusLabel: "Pending",
            targetFilePath: targetFilePath,
            quotedSpan: quotedSpan,
            body: trimmed
        )
        planComments.append(comment)
        return comment
    }

    public func sendPlanCommentsToAgent() {
        guard !planComments.isEmpty else { return }
        notifyUserTaskDispatched()
        for idx in planComments.indices {
            planComments[idx].statusLabel = "Sent"
        }
        let commentsSnapshot = planComments
        let cid = activeCascadeId
        if let idx = summaries.firstIndex(where: { $0.cascadeId == "cas-flaky-settlement" }) {
            summaries[idx].status = .inProgress
            summaries[idx].statusSubtitle = "Running · Addressing \(commentsSnapshot.count) plan comments"
            summaries[idx].isUnread = false
        }
        activeRoute = .cascadeChat(cid)

        let entry = OutboxEntry(
            cascadeId: cid,
            kind: .planComments,
            messageText: "Sent \(commentsSnapshot.count) plan review comments"
        )
        sendReviewComments(entry) { client in
            try await client.sendPlanReviewComments(cascadeId: cid, comments: commentsSnapshot)
        }
    }

    /// They stay in the outbox until the computer has them, and Retry sends the same ones.
    private func sendReviewComments(
        _ entry: OutboxEntry,
        send: @escaping @Sendable (AntigravityRPCClient) async throws -> Void
    ) {
        let clientRef = rpcClient
        let storeRef = projectionStore
        let isLive = isLiveBackendActive
        Task { [weak self] in
            await storeRef.enqueueOutbox(entry)
            guard let clientRef else {
                await storeRef.removeOutboxEntry(id: entry.id)
                return
            }
            do {
                try await send(clientRef)
                await self?.refreshHostCapabilitiesFromClient()
                await storeRef.removeOutboxEntry(id: entry.id)
            } catch {
                guard isLive else {
                    await storeRef.removeOutboxEntry(id: entry.id)
                    return
                }
                guard let self else { return }
                await self.handleLiveCapabilityWriteError(
                    error,
                    capability: .turnDiff,
                    what: ("send your comments", "发送评论"),
                    computer: self.conversationComputerName(of: entry.cascadeId),
                    retry: { [weak self] in self?.sendReviewComments(entry, send: send) }
                )
            }
        }
    }

    /// The pause that approving a plan answers. Another action that waits does not count.
    public var pendingPlanReviewStep: CascadeStep? {
        pendingWaitingSteps(for: activeCascadeId).last { $0.asksOnlyForReview && !$0.isSubagentWaitingStep }
    }

    @discardableResult
    public func approveArtifactPlan(
        artifactPath: String = "/brain/implementation_plan.md",
        navigateBackToChat: Bool = true
    ) -> Bool {
        let cid = activeCascadeId
        let pathKey = TurnDeliverableResolver.normalizePathKey(artifactPath)
        guard !pathKey.isEmpty else { return false }
        let scopedKey = "\(cid)|\(pathKey)"
        if proceedingPlanKeys.contains(scopedKey) || proceededPlanKeys.contains(scopedKey) {
            return false
        }
        proceedingPlanKeys.insert(scopedKey)
        if let idx = activeArtifacts.firstIndex(where: { TurnDeliverableResolver.normalizePathKey($0.artifactPath) == pathKey }) {
            activeArtifacts[idx].requestFeedback = false
            activeArtifacts[idx].summary = "Approved · \(planComments.count) comments addressed"
        }
        // Only the plan was reviewed. An action that waits separately keeps waiting in the chat.
        if let planReview = pendingPlanReviewStep {
            resolveWaitingStep(stepIndex: planReview.stepIndex, decision: .allowOnce)
        } else if isLiveApprovalTarget {
            sendMessageKeepingDraft("Approved. Please proceed with the implementation plan.")
        }
        proceedingPlanKeys.remove(scopedKey)
        proceededPlanKeys.insert(scopedKey)
        if navigateBackToChat {
            activeRoute = .cascadeChat(activeCascadeId)
        }
        return true
    }

    // MARK: - Turn Diff Line-Level Review Actions (`UE12`)

    public func selectNextDiffFile() {
        guard !activeTurnDiffs.isEmpty else { return }
        selectedDiffFileIndex = (selectedDiffFileIndex + 1) % activeTurnDiffs.count
    }

    public func selectPreviousDiffFile() {
        guard !activeTurnDiffs.isEmpty else { return }
        selectedDiffFileIndex = (selectedDiffFileIndex - 1 + activeTurnDiffs.count) % activeTurnDiffs.count
    }

    public func addDiffComment(filePath: String, lineNumber: Int, text: String) {
        let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return }
        diffComments.append(
            DiffLineComment(filePath: filePath, lineNumber: lineNumber, body: trimmed, sentToAgent: false)
        )
    }

    public func submitDiffLineComment(sendImmediately: Bool) {
        let trimmed = activeLineCommentDraft.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return }
        let path: String
        let line: Int
        if let resolvedPath = currentDiffFile?.filePath, !resolvedPath.isEmpty {
            path = resolvedPath
            line = selectedDiffLineNumber ?? 1
        } else if isVerificationMode {
            path = "middleware/ratelimit.go"
            line = selectedDiffLineNumber ?? 29
        } else {
            return
        }
        let comment = DiffLineComment(
            filePath: path,
            lineNumber: line,
            body: trimmed,
            sentToAgent: sendImmediately
        )
        diffComments.append(comment)
        activeLineCommentDraft = ""

        if sendImmediately {
            let cid = activeCascadeId
            sendReviewComments(OutboxEntry(cascadeId: cid, kind: .diffComments, messageText: comment.body)) { client in
                try await client.sendDiffReviewComments(cascadeId: cid, comments: [comment])
            }
        }
    }

    public func toggleDiffFileViewed() {
        guard activeTurnDiffs.indices.contains(selectedDiffFileIndex) else { return }
        activeTurnDiffs[selectedDiffFileIndex].isReviewed.toggle()
    }

    public func acceptCurrentDiffFile() {
        guard activeTurnDiffs.indices.contains(selectedDiffFileIndex) else { return }
        activeTurnDiffs.remove(at: selectedDiffFileIndex)
        if activeTurnDiffs.isEmpty {
            selectedDiffFileIndex = 0
            activeRoute = .cascadeChat(activeCascadeId)
        } else {
            selectedDiffFileIndex = min(selectedDiffFileIndex, activeTurnDiffs.count - 1)
        }
    }

    public func acceptPatchFile(_ filePath: String) {
        if let idx = activeTurnDiffs.firstIndex(where: { $0.filePath == filePath }) {
            selectedDiffFileIndex = idx
            acceptCurrentDiffFile()
        }
    }

    public func revertCurrentDiffHunk() {
        guard let current = currentDiffFile else { return }
        let cid = activeCascadeId
        let clientRef = rpcClient
        let isLive = isLiveBackendActive
        Task { [weak self] in
            guard let clientRef else { return }
            do {
                try await clientRef.revertDiffHunk(
                    cascadeId: cid,
                    filePath: current.filePath,
                    hunkHeader: current.hunkHeader
                )
                await self?.refreshHostCapabilitiesFromClient()
            } catch {
                guard let self, isLive else { return }
                await self.handleLiveCapabilityWriteError(
                    error,
                    capability: .turnDiff,
                    what: ("revert this change", "还原这处更改"),
                    computer: self.conversationComputerName(of: cid)
                )
            }
        }
    }

    private func revertDiffFile(_ filePath: String) {
        guard let idx = activeTurnDiffs.firstIndex(where: { $0.filePath == filePath }) else { return }
        selectedDiffFileIndex = idx
        revertCurrentDiffFile()
    }

    public func revertCurrentDiffFile() {
        guard activeTurnDiffs.indices.contains(selectedDiffFileIndex) else { return }
        let removedIdx = selectedDiffFileIndex
        let removed = activeTurnDiffs.remove(at: removedIdx)
        let previousRoute = activeRoute
        if let sumIdx = summaries.firstIndex(where: { $0.cascadeId == activeCascadeId }) {
            summaries[sumIdx].totalAdditions = max(0, summaries[sumIdx].totalAdditions - removed.additions)
            summaries[sumIdx].totalDeletions = max(0, summaries[sumIdx].totalDeletions - removed.deletions)
        }
        if activeTurnDiffs.isEmpty {
            selectedDiffFileIndex = 0
            activeRoute = .cascadeChat(activeCascadeId)
        } else {
            selectedDiffFileIndex = min(selectedDiffFileIndex, activeTurnDiffs.count - 1)
        }
        let cid = activeCascadeId
        let clientRef = rpcClient
        let isLive = isLiveBackendActive
        Task { [weak self] in
            guard let clientRef else { return }
            do {
                try await clientRef.revertDiffHunk(cascadeId: cid, filePath: removed.filePath, hunkHeader: nil)
                await self?.refreshHostCapabilitiesFromClient()
            } catch {
                guard let self, isLive else { return }
                if !self.activeTurnDiffs.contains(where: { $0.filePath == removed.filePath }) {
                    let restoreIdx = min(removedIdx, self.activeTurnDiffs.count)
                    self.activeTurnDiffs.insert(removed, at: restoreIdx)
                    self.selectedDiffFileIndex = restoreIdx
                    if let sumIdx = self.summaries.firstIndex(where: { $0.cascadeId == cid }) {
                        self.summaries[sumIdx].totalAdditions += removed.additions
                        self.summaries[sumIdx].totalDeletions += removed.deletions
                    }
                    self.activeRoute = previousRoute
                }
                await self.handleLiveCapabilityWriteError(
                    error,
                    capability: .turnDiff,
                    what: ("revert \((removed.filePath as NSString).lastPathComponent)", "还原 \((removed.filePath as NSString).lastPathComponent)"),
                    computer: self.conversationComputerName(of: cid),
                    retry: { [weak self] in self?.revertDiffFile(removed.filePath) }
                )
            }
        }
    }

    public func acceptAllTurnDiffs() {
        activeTurnDiffs.removeAll()
        selectedDiffFileIndex = 0
        activeRoute = .cascadeChat(activeCascadeId)
    }

    // MARK: - Antigravity 2.0 (v2.33) Capabilities (P0 - P2) & Live Permissions Sync

    /// Returns the effective permission preset for a conversation or new-conversation draft:
    /// 1. Explicit per-conversation override (`conversationPermissionPresets[cid]` or `summary.permissionPreset`),
    /// 2. Explicit new-conversation draft override (`draftLocalPermissionOverride` / `draftRemotePermissionOverride`),
    /// 3. Synced global preset (`permissionPreset(isRemote:)`).
    public func effectivePermissionPreset(
        for cascadeId: String? = nil,
        isRemoteOverride: Bool? = nil
    ) -> AgentPermissionPreset {
        let isRemote = isRemoteOverride ?? isActiveSessionCloud
        let cid = (cascadeId ?? activeCascadeId).trimmingCharacters(in: .whitespacesAndNewlines)
        let isDraftCid = cid.isEmpty || cid.hasPrefix("cas-") || cid.hasPrefix("cascade-new-")
        if !cid.isEmpty {
            let summaryOverride = summaries.first(where: {
                $0.cascadeId == cid || AntigravityCloudDetector.matchesCascadeIdentifier($0.cascadeId, cid)
            })?.permissionPreset
            if let explicit = conversationPermissionPresets[cid] ?? summaryOverride,
               explicit != .inheritGlobal {
                return explicit.resolvedForRuntime(isRemote: isRemote)
            }
        }
        if isDraftCid {
            let draft = isRemote ? draftRemotePermissionOverride : draftLocalPermissionOverride
            if let draft, draft != .inheritGlobal {
                return draft.resolvedForRuntime(isRemote: isRemote)
            }
        }
        return permissionPreset(isRemote: isRemote)
    }

    /// Returns `true` when the active conversation or draft explicitly overrides its global Settings preset.
    public func hasConversationPermissionOverride(
        for cascadeId: String? = nil,
        isRemoteOverride: Bool? = nil
    ) -> Bool {
        let isRemote = isRemoteOverride ?? isActiveSessionCloud
        let cid = (cascadeId ?? activeCascadeId).trimmingCharacters(in: .whitespacesAndNewlines)
        let globalPreset = permissionPreset(isRemote: isRemote)
        let explicit: AgentPermissionPreset?
        if !cid.isEmpty {
            let summaryOverride = summaries.first(where: {
                $0.cascadeId == cid || AntigravityCloudDetector.matchesCascadeIdentifier($0.cascadeId, cid)
            })?.permissionPreset
            explicit = conversationPermissionPresets[cid] ?? summaryOverride
        } else {
            explicit = isRemote ? draftRemotePermissionOverride : draftLocalPermissionOverride
        }
        guard let explicit, explicit != .inheritGlobal else { return false }
        return explicit.resolvedForRuntime(isRemote: isRemote) != globalPreset
    }

    /// Ingests authoritative `annotations.permissionPreset` values from live summary updates.
    public func syncConversationPermissionPresetsFromSummaries(_ items: [CascadeSummary]) {
        for summary in items {
            guard summary.hasAuthoritativeAnnotations || summary.permissionPreset != nil else { continue }
            if let incoming = summary.permissionPreset, incoming != .inheritGlobal {
                conversationPermissionPresets[summary.cascadeId] = incoming
            } else if summary.hasAuthoritativeAnnotations {
                conversationPermissionPresets.removeValue(forKey: summary.cascadeId)
            }
        }
    }

    public func markPermissionsHostDisconnected() {
        isSyncingPermissions = false
        localPermissionSyncedFromHost = false
        remotePermissionSyncedFromHost = false
    }

    public func resolveOnlineDesktopTargetForPermissions(
        instanceUuidOverride: String? = nil
    ) -> (instanceUuid: String?, hostName: String)? {
        if activeHost.channel != .cloudRelay {
            guard isLiveBackendConnected || activeHost.isOnline else { return nil }
            let uuid = instanceUuidOverride
                ?? ((activeHost.instanceId.isEmpty || activeHost.instanceId == "unpaired") ? nil : activeHost.instanceId)
            return (uuid, activeHost.hostname)
        }
        let reachable = availableRelayInstances.filter(\.status.isReachable)
        if let override = instanceUuidOverride, !override.isEmpty,
           let matched = reachable.first(where: { $0.uuid == override }) {
            return (matched.uuid, matched.name)
        }
        if case .localHost(let selectedId, let selectedName) = selectedHostScope {
            if let matched = reachable.first(where: {
                $0.uuid == selectedId || $0.name == selectedName || $0.sameHostFamily(as: selectedName)
            }) {
                return (matched.uuid, matched.name)
            }
            if activeHost.isOnline && activeHost.instanceId == selectedId {
                return (activeHost.instanceId, activeHost.hostname)
            }
            return nil
        }
        if let activeMatch = reachable.first(where: { $0.uuid == activeHost.instanceId }) ?? reachable.first {
            return (activeMatch.uuid, activeMatch.name)
        }
        if isLiveBackendConnected && activeHost.isOnline && !activeHost.instanceId.isEmpty && activeHost.instanceId != "unpaired" {
            return (activeHost.instanceId, activeHost.hostname)
        }
        return nil
    }

    /// Applies a fetched `SyncedPermissionSettingsSnapshot` into store state and persists last-known local cache.
    public func applySyncedPermissionSnapshot(_ snapshot: SyncedPermissionSettingsSnapshot) {
        if snapshot.localSyncedFromHost, let rawLocal = snapshot.localPreset {
            let resolvedLocal = rawLocal.resolvedForRuntime(isRemote: false)
            localPermissionPreset = resolvedLocal
            appearancePreferences.globalPermissionPreset = resolvedLocal
            appearancePreferences.terminalSandboxEnabled = resolvedLocal.usesTerminalSandbox
            if !isVerificationMode {
                preferencesStore.set(resolvedLocal.rawValue, forKey: Self.localPermissionDefaultsKey)
                saveAppearancePreferences()
            }
            localPermissionSyncedFromHost = true
        }
        if snapshot.remoteSyncedFromHost, let rawRemote = snapshot.remotePreset {
            let resolvedRemote = rawRemote.resolvedForRuntime(isRemote: true)
            remotePermissionPreset = resolvedRemote
            if !isVerificationMode {
                preferencesStore.set(resolvedRemote.rawValue, forKey: Self.remotePermissionDefaultsKey)
            }
            remotePermissionSyncedFromHost = true
        }
        if let name = snapshot.hostName, !name.isEmpty {
            syncedPermissionHostName = name
        }
        if snapshot.localSyncedFromHost || snapshot.remoteSyncedFromHost {
            permissionSyncError = nil
        }
        isSyncingPermissions = false
    }

    /// Pulls synced global `This Computer` (`JetboxReadUserConfig`/`JetboxSubscribeToState`) and
    /// `Remote` (`GetPermissionSettings`) presets from the paired Desktop host.
    public func refreshPermissionSettings(instanceUuidOverride: String? = nil) async {
        guard !isInteractiveDemoMode && (hasPairedBackend || isLiveBackendConnected) else { return }
        guard let target = resolveOnlineDesktopTargetForPermissions(instanceUuidOverride: instanceUuidOverride) else {
            markPermissionsHostDisconnected()
            return
        }
        guard kmpEngine != nil || rpcClient != nil else {
            markPermissionsHostDisconnected()
            return
        }
        guard inFlightPermissionWrites == 0 else {
            isSyncingPermissions = false
            return
        }
        let epochBeforeRead = permissionWriteEpoch
        isSyncingPermissions = true
        permissionSyncError = nil
        do {
            let snapshot: SyncedPermissionSettingsSnapshot?
            if let engine = kmpEngine, engine.supportsNativePermissionSync {
                snapshot = try await engine.fetchSyncedPermissionSettings(instanceUuidOverride: target.instanceUuid)
            } else if let client = rpcClient {
                snapshot = try await client.fetchSyncedPermissionSettings(
                    instanceUuidOverride: target.instanceUuid,
                    originHostName: target.hostName
                )
            } else {
                snapshot = nil
            }
            guard inFlightPermissionWrites == 0, permissionWriteEpoch == epochBeforeRead else {
                isSyncingPermissions = false
                return
            }
            if let snapshot {
                applySyncedPermissionSnapshot(snapshot)
            } else {
                isSyncingPermissions = false
            }
        } catch is CancellationError {
            isSyncingPermissions = false
        } catch {
            isSyncingPermissions = false
            permissionSyncError = PocketIonComputerFailureWords.couldnt(
                appearancePreferences.language.t("load the permissions", "加载权限"),
                error,
                why: failureSentence(error, capability: .permissionPreset, computer: target.hostName),
                language: appearancePreferences.language
            )
            Self.permissionLogger.error("Not loaded: \(ProtocolCompatibilityEngine.formatUserFacingRpcError(error))")
        }
    }

    /// Says that a choice wasn't saved. What the computer answered is for the log: nobody can do anything with "HTTP 500".
    private func reportPermissionNotSaved(_ words: String?, answer: String?) -> String {
        Self.permissionLogger.error("Not saved: \(answer ?? "no reason")")
        let said = words ?? PocketIonWords.couldntSavePermissions(appearancePreferences.language)
        permissionSyncError = said
        return said
    }

    /// The same for an error. The reason is only told when it says what to do: sign in again, update Antigravity, or look
    /// whether it worked. Kotlin has the same rule in `FailedWrite.withoutReason`.
    private func reportPermissionNotSaved(
        _ error: Error,
        capability: HostCapability,
        couldnt what: String,
        computer: String?
    ) async {
        let why = failureSentence(error, capability: capability, computer: computer)
        let words: String? = if ProtocolCompatibilityEngine.isMethodUnimplementedError(error) {
            why
        } else if SheetListFailure.from(error)?.kind == .signIn || PocketIonComputerFailureWords.isUnconfirmedWrite(error) {
            PocketIonComputerFailureWords.couldnt(what, error, why: why, language: appearancePreferences.language)
        } else {
            nil
        }
        let said = reportPermissionNotSaved(words, answer: ProtocolCompatibilityEngine.formatUserFacingRpcError(error))
        await handleLiveCapabilityWriteError(error, notice: said)
    }

    /// Updates global `This Computer` (`isRemote = false`) or `Remote` (`isRemote = true`) permission preset.
    /// In live mode, syncs to the paired Desktop host (`JetboxWriteState` / `UpdatePermissionSettings`) and
    /// rolls back with a transparent inline error if unpaired, offline, or the host rejects the write.
    @discardableResult
    public func updateGlobalPermissionPreset(
        _ preset: AgentPermissionPreset,
        isRemote: Bool,
        instanceUuidOverride: String? = nil
    ) async -> Bool {
        let resolved = preset.resolvedForRuntime(isRemote: isRemote)
        if isVerificationMode || isInteractiveDemoMode {
            setActivePermissionPreset(resolved, isRemoteOverride: isRemote)
            permissionSyncError = nil
            return true
        }
        guard hasPairedBackend || isLiveBackendConnected else {
            presentCompatibilityNotice(reportPermissionNotSaved(
                PocketIonWords.permissionsNeedPairing(appearancePreferences.language),
                answer: "unpaired"
            ))
            return false
        }
        guard let target = resolveOnlineDesktopTargetForPermissions(instanceUuidOverride: instanceUuidOverride),
              (kmpEngine != nil || rpcClient != nil) else {
            presentCompatibilityNotice(reportPermissionNotSaved(
                PocketIonWords.permissionsNeedComputer(appearancePreferences.language),
                answer: "offline"
            ))
            return false
        }

        permissionWriteEpoch &+= 1
        inFlightPermissionWrites += 1
        defer {
            inFlightPermissionWrites = max(0, inFlightPermissionWrites - 1)
            permissionWriteEpoch &+= 1
        }

        let previousLocal = localPermissionPreset
        let previousRemote = remotePermissionPreset
        let previousAppearance = appearancePreferences

        permissionSyncError = nil
        if isRemote {
            remotePermissionPreset = resolved
            isUpdatingRemotePermission = true
        } else {
            localPermissionPreset = resolved
            appearancePreferences.globalPermissionPreset = resolved
            appearancePreferences.terminalSandboxEnabled = resolved.usesTerminalSandbox
            isUpdatingLocalPermission = true
        }

        do {
            if let engine = kmpEngine, engine.supportsNativePermissionSync {
                engine.setAppLanguage(appearancePreferences.language)
                let res = try await engine.updateGlobalPermissionPreset(
                    resolved,
                    isRemote: isRemote,
                    instanceUuidOverride: target.instanceUuid
                )
                if !res.succeeded {
                    if isRemote {
                        remotePermissionPreset = previousRemote
                        isUpdatingRemotePermission = false
                    } else {
                        localPermissionPreset = previousLocal
                        appearancePreferences = previousAppearance
                        isUpdatingLocalPermission = false
                    }
                    presentCompatibilityNotice(reportPermissionNotSaved(res.errorMessage, answer: res.detail))
                    return false
                }
            } else if let client = rpcClient {
                if isRemote {
                    try await client.writeRemotePermissionPreset(resolved, instanceUuidOverride: target.instanceUuid)
                } else {
                    try await client.writeLocalPermissionPreset(resolved, instanceUuidOverride: target.instanceUuid)
                }
                await refreshHostCapabilitiesFromClient()
            }

            if isRemote {
                draftRemotePermissionOverride = nil
                isUpdatingRemotePermission = false
                remotePermissionSyncedFromHost = true
                preferencesStore.set(resolved.rawValue, forKey: Self.remotePermissionDefaultsKey)
            } else {
                draftLocalPermissionOverride = nil
                isUpdatingLocalPermission = false
                localPermissionSyncedFromHost = true
                preferencesStore.set(resolved.rawValue, forKey: Self.localPermissionDefaultsKey)
                saveAppearancePreferences()
            }
            syncedPermissionHostName = target.hostName
            permissionSyncError = nil
            return true
        } catch is CancellationError {
            if isRemote {
                remotePermissionPreset = previousRemote
                isUpdatingRemotePermission = false
            } else {
                localPermissionPreset = previousLocal
                appearancePreferences = previousAppearance
                isUpdatingLocalPermission = false
            }
            return false
        } catch {
            if isRemote {
                remotePermissionPreset = previousRemote
                isUpdatingRemotePermission = false
            } else {
                localPermissionPreset = previousLocal
                appearancePreferences = previousAppearance
                isUpdatingLocalPermission = false
            }
            await reportPermissionNotSaved(
                error,
                capability: .permissionPreset,
                couldnt: appearancePreferences.language.t("save the permissions", "保存权限"),
                computer: target.hostName
            )
            return false
        }
    }

    /// Selects a per-conversation permission preset (or new-conversation draft override) without mutating global Settings.
    /// Existing conversations write `UpdateConversationAnnotations(annotations.permissionPreset)` with rollback on error.
    @discardableResult
    public func updateConversationPermissionPreset(
        _ preset: AgentPermissionPreset,
        for cascadeId: String? = nil,
        isRemoteOverride: Bool? = nil
    ) async -> Bool {
        let isRemote = isRemoteOverride ?? isActiveSessionCloud
        let resolved = preset.resolvedForRuntime(isRemote: isRemote)
        let cid = (cascadeId ?? activeCascadeId).trimmingCharacters(in: .whitespacesAndNewlines)
        let globalPreset = permissionPreset(isRemote: isRemote)
        let nextOverride: AgentPermissionPreset? = (resolved == globalPreset) ? nil : resolved

        let isDraft = cid.isEmpty || cid.hasPrefix("cas-") || cid.hasPrefix("cascade-new-")
        if isDraft {
            if isRemote {
                draftRemotePermissionOverride = nextOverride
            } else {
                draftLocalPermissionOverride = nextOverride
            }
            if !cid.isEmpty {
                if let nextOverride {
                    conversationPermissionPresets[cid] = nextOverride
                } else {
                    conversationPermissionPresets.removeValue(forKey: cid)
                }
                if let idx = summaries.firstIndex(where: { $0.cascadeId == cid }) {
                    summaries[idx].permissionPreset = nextOverride
                }
            }
            if let engine = kmpEngine, engine.supportsNativePermissionSync {
                _ = try? await engine.updateConversationPermissionPreset(
                    cascadeId: cid.isEmpty ? nil : cid,
                    preset: resolved,
                    isRemote: isRemote,
                    instanceUuidOverride: nil
                )
            }
            permissionSyncError = nil
            return true
        }

        let previousOverride = conversationPermissionPresets[cid]
        let summaryIdx = summaries.firstIndex(where: {
            $0.cascadeId == cid || AntigravityCloudDetector.matchesCascadeIdentifier($0.cascadeId, cid)
        })
        let previousSummaryPreset = summaryIdx.map { summaries[$0].permissionPreset } ?? nil
        let targetOriginUuid = summaryIdx.flatMap { summaries[$0].originInstanceUuid }

        if let nextOverride {
            conversationPermissionPresets[cid] = nextOverride
        } else {
            conversationPermissionPresets.removeValue(forKey: cid)
        }
        if let summaryIdx {
            summaries[summaryIdx].permissionPreset = nextOverride
            summaries[summaryIdx].hasAuthoritativeAnnotations = true
        }

        let isLive = !isVerificationMode && (hasPairedBackend || isLiveBackendConnected)
        guard isLive, (kmpEngine != nil || rpcClient != nil) else {
            return true
        }

        do {
            if let engine = kmpEngine, engine.supportsNativePermissionSync {
                engine.setAppLanguage(appearancePreferences.language)
                let res = try await engine.updateConversationPermissionPreset(
                    cascadeId: cid,
                    preset: resolved,
                    isRemote: isRemote,
                    instanceUuidOverride: targetOriginUuid
                )
                if !res.succeeded {
                    if let previousOverride {
                        conversationPermissionPresets[cid] = previousOverride
                    } else {
                        conversationPermissionPresets.removeValue(forKey: cid)
                    }
                    if let summaryIdx {
                        summaries[summaryIdx].permissionPreset = previousSummaryPreset
                    }
                    presentCompatibilityNotice(reportPermissionNotSaved(res.errorMessage, answer: res.detail))
                    return false
                }
            } else if let client = rpcClient {
                try await client.setConversationPermissionPresetAnnotation(
                    cascadeId: cid,
                    preset: nextOverride,
                    instanceUuidOverride: targetOriginUuid
                )
                await refreshHostCapabilitiesFromClient()
            }
            permissionSyncError = nil
            return true
        } catch is CancellationError {
            if let previousOverride {
                conversationPermissionPresets[cid] = previousOverride
            } else {
                conversationPermissionPresets.removeValue(forKey: cid)
            }
            if let summaryIdx {
                summaries[summaryIdx].permissionPreset = previousSummaryPreset
            }
            return false
        } catch {
            if let previousOverride {
                conversationPermissionPresets[cid] = previousOverride
            } else {
                conversationPermissionPresets.removeValue(forKey: cid)
            }
            if let summaryIdx {
                summaries[summaryIdx].permissionPreset = previousSummaryPreset
            }
            await reportPermissionNotSaved(
                error,
                capability: .conversationAnnotations,
                couldnt: appearancePreferences.language.t("update this conversation’s permissions", "更新当前对话的权限"),
                computer: summaryIdx.flatMap { summaries[$0].originHostName }
            )
            return false
        }
    }

    public func setConversationPermissionPreset(_ preset: AgentPermissionPreset, for cascadeId: String? = nil) {
        let cid = cascadeId ?? activeCascadeId
        let previousPreset = conversationPermissionPresets[cid]
        if preset == .inheritGlobal {
            conversationPermissionPresets.removeValue(forKey: cid)
        } else {
            conversationPermissionPresets[cid] = preset
        }
        let isLive = !isVerificationMode && (hasPairedBackend || isLiveBackendConnected)
        let clientRef = rpcClient
        if !cid.isEmpty, let clientRef {
            Task { [weak self] in
                do {
                    try await clientRef.setConversationPermissionPreset(cascadeId: cid, preset: preset)
                    await self?.refreshHostCapabilitiesFromClient()
                } catch {
                    guard let self, isLive else { return }
                    if let previousPreset {
                        self.conversationPermissionPresets[cid] = previousPreset
                    } else {
                        self.conversationPermissionPresets.removeValue(forKey: cid)
                    }
                    await self.handleLiveCapabilityWriteError(
                        error,
                        capability: .permissionPreset,
                        what: ("update this conversation’s permissions", "更新当前对话的权限"),
                        computer: self.conversationComputerName(of: cid),
                        retry: { [weak self] in self?.setConversationPermissionPreset(preset, for: cid) }
                    )
                }
            }
        }
    }

    public func addPermissionRule(_ rule: PermissionRuleEntry) {
        if !permissionRules.contains(where: { $0.formattedRule == rule.formattedRule && $0.list == rule.list }) {
            permissionRules.append(rule)
        }
    }

    public func removePermissionRule(id: String) {
        permissionRules.removeAll { $0.id == id }
    }

    // MARK: - Persistent Sidebar Collapse & Appearance Preferences

    public static let pinnedSectionCollapseId: String = "__pinned__"

    public var isPinnedSectionCollapsed: Bool {
        isProjectCollapsed(Self.pinnedSectionCollapseId)
    }

    public func togglePinnedSectionCollapsedPersisted() {
        toggleProjectCollapsedPersisted(Self.pinnedSectionCollapseId)
    }

    public func isProjectCollapsed(_ projectId: String) -> Bool {
        appearancePreferences.collapsedProjectIds.contains(projectId)
    }

    public func toggleProjectCollapsedPersisted(_ projectId: String) {
        if appearancePreferences.collapsedProjectIds.contains(projectId) {
            appearancePreferences.collapsedProjectIds.remove(projectId)
        } else {
            appearancePreferences.collapsedProjectIds.insert(projectId)
        }
        if let idx = projects.firstIndex(where: { $0.id == projectId }) {
            projects[idx].isExpandedInHome = !appearancePreferences.collapsedProjectIds.contains(projectId)
        }
        if !isVerificationMode {
            saveAppearancePreferences()
        }
    }

    public func isProjectPinned(_ projectId: String) -> Bool {
        appearancePreferences.pinnedProjectIds.contains(projectId)
    }

    public func toggleProjectPinnedPersisted(_ projectId: String) {
        guard !projectId.isEmpty else { return }
        if appearancePreferences.pinnedProjectIds.contains(projectId) {
            appearancePreferences.pinnedProjectIds.remove(projectId)
        } else {
            appearancePreferences.pinnedProjectIds.insert(projectId)
        }
        if !isVerificationMode {
            saveAppearancePreferences()
        }
    }

    public func setAppearanceMode(_ mode: AppAppearanceMode) {
        hasModifiedAppearanceModeInSession = true
        appearancePreferences.appearanceMode = mode
        preferencesStore.set(mode.rawValue, forKey: Self.appearanceModeDefaultsKey)
        saveAppearancePreferences()
    }

    public func setAppLanguage(_ language: AppLanguage) {
        hasModifiedLanguageInSession = true
        appearancePreferences.language = language
        if !isVerificationMode {
            preferencesStore.set(language.rawValue, forKey: Self.appLanguageDefaultsKey)
            saveAppearancePreferences()
            Task.detached(priority: .utility) {
                SharedAppGroupLanguageStore.save(language)
            }
        }
    }

    public func saveAppearancePreferences() {
        let snapshot = appearancePreferences
        preferencesStore.set(snapshot.appearanceMode.rawValue, forKey: Self.appearanceModeDefaultsKey)
        preferencesStore.set(snapshot.language.rawValue, forKey: Self.appLanguageDefaultsKey)
        let storeRef = projectionStore
        let isVerify = isVerificationMode
        let previous = appearancePreferencesSaveTask
        previous?.cancel()
        appearancePreferencesSaveTask = Task {
            await previous?.value
            guard !Task.isCancelled else { return }
            await storeRef.saveAppearancePreferences(snapshot)
            guard !Task.isCancelled else { return }
            if !isVerify {
                SharedAppGroupLanguageStore.save(snapshot.language)
            }
        }
    }

    public func loadPersistedV233Preferences() async {
        if var prefs = await projectionStore.loadAppearancePreferences() {
            if isVerificationMode {
                prefs.collapsedProjectIds = []
                prefs.pinnedProjectIds = []
            }
            if hasModifiedAppearanceModeInSession {
                prefs.appearanceMode = appearancePreferences.appearanceMode
            } else {
                preferencesStore.set(prefs.appearanceMode.rawValue, forKey: Self.appearanceModeDefaultsKey)
            }
            if hasModifiedLanguageInSession {
                prefs.language = appearancePreferences.language
            } else if let savedLangRaw = preferencesStore.string(forKey: Self.appLanguageDefaultsKey) {
                prefs.language = AppLanguage.fromTag(savedLangRaw)
            } else {
                preferencesStore.set(prefs.language.rawValue, forKey: Self.appLanguageDefaultsKey)
            }
            if preferencesStore.string(forKey: Self.localPermissionDefaultsKey) != nil {
                prefs.globalPermissionPreset = localPermissionPreset
                prefs.terminalSandboxEnabled = localPermissionPreset.usesTerminalSandbox
            } else if prefs.globalPermissionPreset != .inheritGlobal {
                localPermissionPreset = prefs.globalPermissionPreset
                preferencesStore.set(localPermissionPreset.rawValue, forKey: Self.localPermissionDefaultsKey)
            }
            appearancePreferences = prefs
            if !isVerificationMode {
                let syncedLanguage = prefs.language
                Task.detached(priority: .utility) {
                    SharedAppGroupLanguageStore.save(syncedLanguage)
                }
            }
            for idx in projects.indices {
                projects[idx].isExpandedInHome = !prefs.collapsedProjectIds.contains(projects[idx].id)
            }
        }
        if !isVerificationMode, !hasModifiedDisplayOptionsInSession,
           let savedDisplayOptions = await projectionStore.loadDisplayOptions() {
            displayOptions = savedDisplayOptions
            kmpEngine?.setAutoPinOnMessage(savedDisplayOptions.autoPinOnMessage)
        }
        if !isVerificationMode, let cachedEntry = await projectionStore.loadModelCatalogEntry(), !hasLiveModelCatalog {
            modelCatalogScopeKey = cachedEntry.scopeKey
            lastModelCatalogSyncedAt = cachedEntry.syncedAt
            applyModelCatalogResult(cachedEntry.result, markFreshForSession: false)
        }
        if let quota = await projectionStore.loadUsageQuota() {
            usageQuota = quota
        }
    }


    // MARK: - Live Artifacts, Diff Hydration & Git VCS (Stage / Unstage / Discard / Commit / Push / Quote)

    public func repairStepDetailIfNeeded(
        stepIndex: Int,
        cascadeId: String? = nil
    ) async -> CascadeStep? {
        guard !isVerificationMode, stepIndex >= 0 else { return nil }
        let cid = cascadeId ?? activeCascadeId
        guard !cid.isEmpty,
              (hasPairedBackend || isLiveBackendConnected),
              isDeviceNetworkReachable,
              !isNetworkingSuspended,
              let client = rpcClient else {
            return nil
        }
        let summary = summaries.first(where: { $0.cascadeId == cid })
        guard let repaired = await client.fetchSingleStepDetailJSON(
            cascadeId: cid,
            stepIndex: stepIndex,
            instanceUuidOverride: summary?.originInstanceUuid,
            allowCrossHostFailover: summary?.isCloud == true
        ) else {
            return nil
        }
        var current = stepsByCascadeId[cid] ?? activeSteps
        if let idx = current.firstIndex(where: { $0.stepIndex == stepIndex }) {
            current[idx] = repaired
            stepsByCascadeId[cid] = current
            if !isVerificationMode && current.count > 40 && displayItemsCacheByCascadeId[cid] != nil {
                scheduleOffMainChatProjection(
                    cascadeId: cid,
                    steps: current,
                    includeEmbedHarvest: false,
                    applyStepsToStore: false
                )
            } else {
                displayItemsCacheByCascadeId[cid] = nil
                displayItemsRevisionByCascadeId[cid] = (displayItemsRevisionByCascadeId[cid] ?? 0) &+ 1
            }
        }
        return repaired
    }

    public var effectiveLiveTurnDiffs: [FilePatchDiff] {
        if !activeTurnDiffs.isEmpty {
            return activeTurnDiffs
        }
        guard !isVerificationMode else { return [] }
        let cid = activeCascadeId
        let steps = activeSteps
        let mergeRev = stepMergeRevisionByCascadeId[cid] ?? 0
        if cachedSynthesizedDiffsKey.cascadeId == cid
            && cachedSynthesizedDiffsKey.stepCount == steps.count
            && cachedSynthesizedDiffsKey.mergeRev == mergeRev {
            return cachedSynthesizedDiffs
        }
        let synthesized = FilePatchDiff.synthesizeFromSteps(steps)
        cachedSynthesizedDiffsKey = (cid, steps.count, mergeRev)
        cachedSynthesizedDiffs = synthesized
        return synthesized
    }

    public func hydrateLiveTurnDiffsFromStepsIfEmpty(for cascadeId: String? = nil) {
        guard !isVerificationMode, activeTurnDiffs.isEmpty else { return }
        let cid = cascadeId ?? activeCascadeId
        let steps = cid.isEmpty ? activeSteps : (stepsByCascadeId[cid] ?? activeSteps)
        let synthesized = FilePatchDiff.synthesizeFromSteps(steps)
        guard !synthesized.isEmpty else { return }
        activeTurnDiffs = synthesized
        applyPendingSelectedDiffFileSelection()
    }

    private func applyPendingSelectedDiffFileSelection() {
        if let requested = pendingSelectedDiffFilePath,
           let matched = activeTurnDiffs.firstIndex(where: { FilePatchDiff.matchesFilePath($0.filePath, requested) }) {
            selectedDiffFileIndex = matched
            pendingSelectedDiffFilePath = nil
        } else {
            selectedDiffFileIndex = min(max(0, selectedDiffFileIndex), max(0, activeTurnDiffs.count - 1))
        }
    }

    private func showArtifacts(remote: [ArtifactSnapshot], steps: [CascadeStep]) {
        let artifacts = ArtifactSnapshot.mergeUserVisible(remote: remote, steps: steps)
        activeArtifacts = artifacts
        harvestEmbedResources(from: artifacts)
        if !artifacts.contains(where: { $0.artifactPath == selectedArtifactPath }) {
            selectedArtifactPath = artifacts.first?.artifactPath ?? ""
        }
    }

    /// A request that failed keeps the artifacts that are there and says why. A computer without this list has none of
    /// its own: only those of the steps.
    private func applyArtifacts(_ answer: Result<[ArtifactSnapshot], any Error>, steps: [CascadeStep]) {
        switch answer {
        case .success(let snapshots):
            artifactsLoadFailure = nil
            hasReadArtifacts = true
            showArtifacts(remote: snapshots, steps: steps)
        case .failure(let error) where SheetListFailure.isCancellation(error):
            break
        case .failure(let error):
            let failure = SheetListFailure.from(error, channel: activeHost.channel)
            artifactsLoadFailure = failure
            hasReadArtifacts = failure == nil
            // The sheet only says that the computer answered with an error. What it said is in the diagnostics.
            if let failure {
                recordConnectionDiagnostic(code: "Artifacts.failed", detail: "kind=\(failure.kind) \(failure.detail)")
            }
            showArtifacts(remote: failure == nil ? [] : activeArtifacts, steps: steps)
        }
    }

    /// Clears all per-conversation artifacts, turn diff, and overview state so switching to or creating
    /// another conversation never leaks stale rows or errors from the previous chat.
    internal func resetConversationReviewAndOverviewState() {
        activeArtifacts = []
        selectedArtifactPath = ""
        planComments = []
        conversationOverview = ConversationOverviewSnapshot()
        activeTurnDiffs = []
        turnDiffLoadFailure = nil
        artifactsLoadFailure = nil
        hasReadArtifacts = false
        selectedDiffFileIndex = 0
        selectedDiffTurn = 0
        pendingSelectedDiffFilePath = nil
        lastLiveTurnDiffFetchedCascadeId = ""
        lastLiveTurnDiffFetchedAt = 0
        artifactsOwnerCascadeId = ""
    }

    public func loadLiveArtifactsAndDiffs(
        for cascadeId: String? = nil,
        includeArtifacts: Bool = true,
        forceRefresh: Bool = false
    ) async {
        guard !isVerificationMode else { return }
        let cid = cascadeId ?? activeCascadeId
        guard !cid.isEmpty else { return }
        if Self.isOptimisticLocalDraftId(cid) {
            resetConversationReviewAndOverviewState()
            hasReadArtifacts = true
            return
        }
        if !artifactsOwnerCascadeId.isEmpty,
           artifactsOwnerCascadeId != cid,
           !AntigravityCloudDetector.matchesCascadeIdentifier(artifactsOwnerCascadeId, cid) {
            resetConversationReviewAndOverviewState()
        }
        artifactsOwnerCascadeId = cid
        let fallbackSteps = stepsByCascadeId[cid] ?? activeSteps
        let engineRef = kmpEngine
        let kmpCanLoadTurnDiff = (engineRef?.supportsNativeTurnDiff ?? false)
            && (engineRef?.hasActiveBackendClient ?? false)
        let clientRef = rpcClient
        guard kmpCanLoadTurnDiff || clientRef != nil else {
            if includeArtifacts {
                // Nothing was asked: what is there stays, with what the steps add, and none isn't "none".
                artifactsLoadFailure = failureWithoutClient
                showArtifacts(remote: activeArtifacts, steps: fallbackSteps)
            }
            hydrateLiveTurnDiffsFromStepsIfEmpty(for: cid)
            recordConnectionDiagnostic(code: "Diff.skipped", detail: "noClient files=\(activeTurnDiffs.count)")
            return
        }

        let nowUptime = ProcessInfo.processInfo.systemUptime
        if !forceRefresh,
           !includeArtifacts,
           turnDiffLoadFailure == nil,
           !activeTurnDiffs.isEmpty,
           lastLiveTurnDiffFetchedCascadeId == cid,
           (nowUptime - lastLiveTurnDiffFetchedAt) < 15.0 {
            applyPendingSelectedDiffFileSelection()
            return
        }

        isLoadingTurnDiffs = true
        turnDiffLoadFailure = nil
        defer { isLoadingTurnDiffs = false }

        let matchedSummary = summaries.first(where: {
            $0.cascadeId == cid || AntigravityCloudDetector.matchesCascadeIdentifier($0.cascadeId, cid)
        }) ?? activeSummary
        let isCloudConversation = matchedSummary?.isCloud == true
        let cloudLatestTurnStepIndex: Int? = isCloudConversation
            ? fallbackSteps.last(where: { $0.type == .userInput })?.stepIndex
            : nil
        let targetTurnNumber = diffCompareMode == .turn && selectedDiffTurn > 0 ? selectedDiffTurn : nil
        let targetCompareMode = diffCompareMode
        let targetInstanceUuid = matchedSummary?.originInstanceUuid
        let started = ProcessInfo.processInfo.systemUptime
        recordConnectionDiagnostic(code: "Diff.start", detail: "cloud=\(isCloudConversation) steps=\(fallbackSteps.count)")
        var outcome = "cancelled"
        defer {
            let elapsed = Int((ProcessInfo.processInfo.systemUptime - started) * 1000)
            let lines = activeTurnDiffs.reduce(0) { $0 + $1.lines.count }
            recordConnectionDiagnostic(
                code: "Diff.end",
                detail: "\(outcome) files=\(activeTurnDiffs.count) lines=\(lines) elapsedMs=\(elapsed)"
            )
        }

        // Run `GetArtifactSnapshots` and `GetTurnDiff` concurrently so Artifacts + Diff loading
        // never pays a serial 2x RPC waterfall.
        async let remoteArtifactsTask: Result<[ArtifactSnapshot], any Error>? = {
            guard includeArtifacts, let clientRef else { return nil }
            do {
                return .success(
                    try await clientRef.getArtifactSnapshots(
                        cascadeId: cid,
                        instanceUuidOverride: targetInstanceUuid
                    )
                )
            } catch {
                return .failure(error)
            }
        }()

        do {
            let diffs = try await fetchTurnDiffViaKmpOrSwift(
                cascadeId: cid,
                turnNumber: targetTurnNumber,
                compareMode: targetCompareMode,
                instanceUuidOverride: targetInstanceUuid,
                stepIndex: cloudLatestTurnStepIndex,
                isCloudHint: isCloudConversation
            )
            let artifactsAnswer = await remoteArtifactsTask
            guard !Task.isCancelled, activeCascadeId == cid else { return }
            if let artifactsAnswer {
                applyArtifacts(artifactsAnswer, steps: fallbackSteps)
            } else if includeArtifacts, clientRef == nil {
                artifactsLoadFailure = failureWithoutClient
                showArtifacts(remote: activeArtifacts, steps: fallbackSteps)
            }
            outcome = diffs.isEmpty ? "remoteEmpty" : "remote"
            if !diffs.isEmpty {
                activeTurnDiffs = diffs
                lastLiveTurnDiffFetchedCascadeId = cid
                lastLiveTurnDiffFetchedAt = ProcessInfo.processInfo.systemUptime
            } else {
                let synthesized = FilePatchDiff.synthesizeFromSteps(fallbackSteps)
                if !synthesized.isEmpty || (hasPairedBackend || isLiveBackendConnected) {
                    activeTurnDiffs = synthesized
                }
            }
            applyPendingSelectedDiffFileSelection()
            await refreshHostCapabilitiesFromClient()
        } catch is CancellationError {
            _ = await remoteArtifactsTask
            return
        } catch {
            let artifactsAnswer = await remoteArtifactsTask
            guard !Task.isCancelled, activeCascadeId == cid else { return }
            if let artifactsAnswer {
                applyArtifacts(artifactsAnswer, steps: fallbackSteps)
            } else if includeArtifacts, clientRef == nil {
                artifactsLoadFailure = failureWithoutClient
                showArtifacts(remote: activeArtifacts, steps: fallbackSteps)
            }
            turnDiffLoadFailure = DiffLoadFailure.from(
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
            outcome = "failed kind=\(turnDiffLoadFailure?.kind.rawValue ?? "other") \(turnDiffLoadFailure?.detail ?? "")"
            if activeTurnDiffs.isEmpty {
                let synthesized = FilePatchDiff.synthesizeFromSteps(fallbackSteps)
                if !synthesized.isEmpty {
                    activeTurnDiffs = synthesized
                }
            }
            applyPendingSelectedDiffFileSelection()
            await refreshHostCapabilitiesFromClient()
        }
    }

    public func setDiffCompareMode(_ mode: DiffCompareMode) {
        diffCompareMode = mode
        if !isVerificationMode && (hasPairedBackend || isLiveBackendConnected) {
            Task { [weak self] in
                await self?.loadLiveArtifactsAndDiffs(forceRefresh: true)
            }
        }
    }

    private func setDiffFileStaged(_ filePath: String, isStaged: Bool) {
        guard let idx = activeTurnDiffs.firstIndex(where: { $0.filePath == filePath && $0.isStaged != isStaged }) else { return }
        toggleStageDiffFile(at: idx)
    }

    private func discardDiffFile(_ filePath: String) {
        guard let idx = activeTurnDiffs.firstIndex(where: { $0.filePath == filePath }) else { return }
        discardDiffFile(at: idx)
    }

    public func toggleStageDiffFile(at index: Int? = nil) {
        let idx = index ?? selectedDiffFileIndex
        guard activeTurnDiffs.indices.contains(idx) else { return }
        let previousStaged = activeTurnDiffs[idx].isStaged
        activeTurnDiffs[idx].isStaged.toggle()
        let filePath = activeTurnDiffs[idx].filePath
        let nowStaged = activeTurnDiffs[idx].isStaged
        let cid = activeCascadeId
        let isLive = !isVerificationMode && (hasPairedBackend || isLiveBackendConnected)
        guard let clientRef = rpcClient else { return }
        Task { [weak self] in
            do {
                if nowStaged {
                    try await clientRef.gitStageFile(cascadeId: cid, filePath: filePath)
                } else {
                    try await clientRef.gitUnstageFile(cascadeId: cid, filePath: filePath)
                }
                await self?.refreshHostCapabilitiesFromClient()
            } catch {
                guard let self, isLive else { return }
                if let revertIdx = self.activeTurnDiffs.firstIndex(where: { $0.filePath == filePath }) {
                    self.activeTurnDiffs[revertIdx].isStaged = previousStaged
                }
                let fileName = (filePath as NSString).lastPathComponent
                await self.handleLiveCapabilityWriteError(
                    error,
                    capability: .gitVcs,
                    what: (nowStaged ? "stage \(fileName)" : "unstage \(fileName)", nowStaged ? "暂存 \(fileName)" : "取消暂存 \(fileName)"),
                    computer: self.conversationComputerName(of: cid),
                    retry: { [weak self] in self?.setDiffFileStaged(filePath, isStaged: nowStaged) }
                )
            }
        }
    }

    public func discardDiffFile(at index: Int? = nil) {
        let idx = index ?? selectedDiffFileIndex
        guard activeTurnDiffs.indices.contains(idx) else { return }
        let removed = activeTurnDiffs.remove(at: idx)
        let previousSelected = selectedDiffFileIndex
        selectedDiffFileIndex = min(selectedDiffFileIndex, max(0, activeTurnDiffs.count - 1))
        let cid = activeCascadeId
        let isLive = !isVerificationMode && (hasPairedBackend || isLiveBackendConnected)
        guard let clientRef = rpcClient else { return }
        Task { [weak self] in
            do {
                try await clientRef.gitDiscardFile(cascadeId: cid, filePath: removed.filePath)
                await self?.refreshHostCapabilitiesFromClient()
            } catch {
                guard let self, isLive else { return }
                if !self.activeTurnDiffs.contains(where: { $0.filePath == removed.filePath }) {
                    let restoreIdx = min(idx, self.activeTurnDiffs.count)
                    self.activeTurnDiffs.insert(removed, at: restoreIdx)
                    self.selectedDiffFileIndex = min(previousSelected, max(0, self.activeTurnDiffs.count - 1))
                }
                await self.handleLiveCapabilityWriteError(
                    error,
                    capability: .gitVcs,
                    what: ("revert \((removed.filePath as NSString).lastPathComponent)", "还原 \((removed.filePath as NSString).lastPathComponent)"),
                    computer: self.conversationComputerName(of: cid),
                    retry: { [weak self] in self?.discardDiffFile(removed.filePath) }
                )
            }
        }
    }

    public func commitDiffChanges() async -> GitCommitResult? {
        let message = gitCommitDraft.message.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !message.isEmpty else { return nil }
        let draft = gitCommitDraft
        let cid = activeCascadeId
        let branch = activeSummary?.branchName ?? "main"
        return await performLiveCapabilityWrite(
            capability: .gitVcs,
            what: ("commit the changes", "提交更改"),
            computer: conversationComputerName(of: cid),
            offlineResult: {
                GitCommitResult(
                    commitSha: String(UUID().uuidString.prefix(7)).lowercased(),
                    commitMessage: message,
                    branchName: branch,
                    pushed: false
                )
            },
            remote: { client in
                try await client.gitCommitChanges(cascadeId: cid, draft: draft)
            },
            onSuccess: { result in
                self.lastCommitResult = result
                self.gitCommitDraft.message = ""
                if draft.includeUnstaged {
                    self.activeTurnDiffs.removeAll()
                } else {
                    self.activeTurnDiffs.removeAll(where: \.isStaged)
                }
                self.selectedDiffFileIndex = 0
            }
        )
    }

    public func pushCurrentDiffBranch() async -> Bool {
        let cid = activeCascadeId
        let branch = activeSummary?.branchName ?? "main"
        return await performLiveCapabilityWrite(
            capability: .gitVcs,
            what: ("push the branch", "推送分支"),
            computer: conversationComputerName(of: cid),
            offlineResult: { true },
            remote: { client in
                try await client.gitPushBranch(cascadeId: cid, branchName: branch)
            },
            onSuccess: { pushed in
                if pushed, var last = self.lastCommitResult {
                    last.pushed = true
                    self.lastCommitResult = last
                }
            }
        ) ?? false
    }

    public func quoteDiffLinesToComposer(filePath: String, startLine: Int, endLine: Int, snippet: String) {
        let fileName = (filePath as NSString).lastPathComponent
        let rangeLabel = startLine == endLine ? "L\(startLine)" : "L\(startLine)-L\(endLine)"
        let chip = ComposerAttachmentChip(
            kind: .codeQuote,
            label: "\(fileName):\(rangeLabel)",
            targetUri: "\(filePath)#\(rangeLabel)"
        )
        if !composerAttachments.contains(where: { $0.targetUri == chip.targetUri }) {
            composerAttachments.append(chip)
        }
        let cleanSnippet = snippet.trimmingCharacters(in: .whitespacesAndNewlines)
        if !cleanSnippet.isEmpty {
            let prefix = composerDraftText.isEmpty ? "" : "\n"
            composerDraftText += "\(prefix)Regarding `\(fileName):\(rangeLabel)`:\n```\n\(cleanSnippet)\n```\n"
        }
        activeRoute = .cascadeChat(activeCascadeId)
    }

    public func addImageRegionComment(_ comment: ImageRegionComment) {
        imageRegionComments.append(comment)
    }


    // MARK: - Customizations Hub (Lightweight Remote Plugins & Project Rules/Skills)

    public func openGlobalCustomizations() {
        customizationsPresentationScope = .global
        activeRoute = .rulesAndSkills
    }

    public func openProjectCustomizations(projectId: String) {
        selectProject(projectId)
        let project = projects.first(where: { $0.id == projectId || $0.name == projectId })
            ?? selectedProject
        let isCloud = project?.runtime == .cloud
            || (project.map { AntigravityCloudDetector.isCloudWorkspaceURI($0.workspaceUri) } ?? false)
        customizationsPresentationScope = .project(
            projectId: project?.id ?? projectId,
            projectName: project?.name ?? projectId,
            workspaceUri: project?.workspaceUri,
            originInstanceUuid: project?.originInstanceUuid,
            isCloud: isCloud
        )
        activeRoute = .rulesAndSkills
    }

    private enum CustomizationsDesktopTarget {
        case cloud(hostName: String)
        case online(instanceUuid: String?, hostName: String)
        case connecting(hostName: String?)
        case offline(hostName: String?, message: String, canProbe: Bool)
    }

    private var isCustomizationsBackendConnecting: Bool {
        if isConnectingToBackend {
            return true
        }
        if case .connecting = connectionLifecyclePhase {
            return true
        }
        return false
    }

    private var hasReadyKmpCustomizationsEngine: Bool {
        guard let engine = kmpEngine, engine.supportsNativeCustomizations else { return false }
        return engine.hasActiveBackendClient
    }

    private func resolveCustomizationsDesktopTarget(
        explicitInstanceUuid: String?
    ) -> CustomizationsDesktopTarget {
        let hasReadyKmpEngine = hasReadyKmpCustomizationsEngine
        let isCloudScope = explicitInstanceUuid == nil && selectedHostScope == .antigravityCloud
        guard hasPairedBackend || isLiveBackendConnected else {
            return .offline(
                hostName: isCloudScope ? "Cloud" : nil,
                message: isCloudScope
                    ? PocketIonPluginWords.cloudRequiresSignIn(appearancePreferences.language)
                    : PocketIonPluginWords.notPaired(appearancePreferences.language),
                canProbe: false
            )
        }
        guard isDeviceNetworkReachable else {
            return .offline(
                hostName: isCloudScope ? "Cloud" : nil,
                message: PocketIonPluginWords.noInternet(appearancePreferences.language),
                canProbe: false
            )
        }
        if activeHost.channel == .cloudRelay && isCloudReauthRequired {
            return .offline(
                hostName: isCloudScope ? "Cloud" : nil,
                message: PocketIonPluginWords.signInExpired(appearancePreferences.language),
                canProbe: false
            )
        }
        if isCloudScope {
            if activeHost.channel != .cloudRelay {
                return .offline(
                    hostName: "Cloud",
                    message: PocketIonPluginWords.cloudRequiresSignIn(appearancePreferences.language),
                    canProbe: false
                )
            }
            if !hasReadyKmpEngine && rpcClient == nil {
                if isCustomizationsBackendConnecting {
                    return .connecting(hostName: "Cloud")
                }
                return .offline(
                    hostName: "Cloud",
                    message: PocketIonPluginWords.cloudRequiresSignIn(appearancePreferences.language),
                    canProbe: hasPairedBackend
                )
            }
            if isCustomizationsBackendConnecting && !isLiveBackendConnected {
                return .connecting(hostName: "Cloud")
            }
            return .cloud(hostName: "Cloud")
        }
        let fallbackHostName = activeHost.hostname.trimmingCharacters(in: .whitespacesAndNewlines)
        if !hasReadyKmpEngine && rpcClient == nil {
            if isCustomizationsBackendConnecting {
                return .connecting(hostName: fallbackHostName.isEmpty ? nil : fallbackHostName)
            }
            return .offline(
                hostName: fallbackHostName.isEmpty ? nil : fallbackHostName,
                message: PocketIonPluginWords.notPaired(appearancePreferences.language),
                canProbe: hasPairedBackend
            )
        }
        if isCustomizationsBackendConnecting && !isLiveBackendConnected {
            let pendingHostName: String? = {
                if let explicitId = explicitInstanceUuid,
                   let match = availableRelayInstances.first(where: { $0.uuid == explicitId })?.name
                    .trimmingCharacters(in: .whitespacesAndNewlines),
                   !match.isEmpty {
                    return match
                }
                if case .localHost(let id, let name) = selectedHostScope {
                    let match = availableRelayInstances.first(where: { $0.uuid == id })?.name
                        .trimmingCharacters(in: .whitespacesAndNewlines)
                    let display = (match?.isEmpty == false) ? match! : name
                    return display.isEmpty ? nil : display
                }
                if activeHost.instanceId.hasPrefix("cloud-") {
                    return nil
                }
                return fallbackHostName.isEmpty ? nil : fallbackHostName
            }()
            return .connecting(hostName: pendingHostName)
        }
        if activeHost.channel != .cloudRelay {
            if isLiveBackendConnected && activeHost.isOnline {
                return .online(
                    instanceUuid: explicitInstanceUuid,
                    hostName: fallbackHostName.isEmpty ? activeHost.hostname : fallbackHostName
                )
            }
            if isCustomizationsBackendConnecting {
                return .connecting(hostName: fallbackHostName.isEmpty ? nil : fallbackHostName)
            }
            return .offline(
                hostName: fallbackHostName.isEmpty ? nil : fallbackHostName,
                message: PocketIonPluginWords.computerOffline(appearancePreferences.language),
                canProbe: true
            )
        }

        let allInstances = availableRelayInstances
        let activeIsSyntheticCloud = activeHost.instanceId.hasPrefix("cloud-")

        if let explicitId = explicitInstanceUuid {
            let matchedById = allInstances.first(where: { $0.uuid == explicitId })
            let knownName: String = {
                if let name = matchedById?.name.trimmingCharacters(in: .whitespacesAndNewlines), !name.isEmpty {
                    return name
                }
                if let hostName = hosts.first(where: { $0.instanceId == explicitId })?.hostname.trimmingCharacters(in: .whitespacesAndNewlines),
                   !hostName.isEmpty {
                    return hostName
                }
                return fallbackHostName
            }()
            if let reachable = resolveReachableRelayInstance(instanceId: explicitId, hostname: knownName) {
                return .online(
                    instanceUuid: reachable.uuid,
                    hostName: reachable.name.isEmpty ? knownName : reachable.name
                )
            }
            if allInstances.isEmpty && isLocalHostOnline(instanceId: explicitId, hostname: knownName) {
                return .online(instanceUuid: explicitId, hostName: knownName)
            }
            if isCustomizationsBackendConnecting {
                return .connecting(hostName: knownName.isEmpty ? nil : knownName)
            }
            return .offline(
                hostName: knownName.isEmpty ? nil : knownName,
                message: PocketIonPluginWords.computerOffline(appearancePreferences.language),
                canProbe: true
            )
        }

        switch selectedHostScope {
        case .localHost(let id, let name):
            let matchedById = allInstances.first(where: { $0.uuid == id })
            let displayName = (matchedById?.name.isEmpty == false) ? matchedById!.name : name
            if let reachable = resolveReachableRelayInstance(instanceId: id, hostname: displayName) {
                return .online(
                    instanceUuid: reachable.uuid,
                    hostName: reachable.name.isEmpty ? displayName : reachable.name
                )
            }
            if allInstances.isEmpty && isLocalHostOnline(instanceId: id, hostname: displayName) && !activeIsSyntheticCloud {
                return .online(instanceUuid: id, hostName: displayName)
            }
            if isCustomizationsBackendConnecting {
                return .connecting(hostName: displayName)
            }
            return .offline(
                hostName: displayName,
                message: PocketIonPluginWords.computerOffline(appearancePreferences.language),
                canProbe: true
            )

        case .antigravityCloud:
            return .cloud(hostName: "Cloud")

        case .allHosts:
            let preferredReachable = resolveReachableRelayInstance(
                instanceId: activeIsSyntheticCloud ? nil : activeHost.instanceId,
                hostname: activeIsSyntheticCloud ? nil : activeHost.hostname
            ) ?? allInstances.first(where: \.status.isReachable)
            if let preferredReachable {
                return .online(
                    instanceUuid: preferredReachable.uuid,
                    hostName: preferredReachable.name.isEmpty ? fallbackHostName : preferredReachable.name
                )
            }
            if hasAnyOnlineLocalHost && !activeIsSyntheticCloud {
                let onlineHost: RemoteHostInstance? = {
                    if activeHost.isOnline && activeHost.instanceId != "unpaired" && !activeHost.instanceId.hasPrefix("cloud-") {
                        return activeHost
                    }
                    return hosts.first(where: {
                        $0.isOnline && $0.instanceId != "unpaired"
                            && $0.instanceId != "antigravity-cloud"
                            && !$0.instanceId.hasPrefix("cloud-")
                    })
                }()
                let resolvedId = onlineHost?.instanceId.trimmingCharacters(in: .whitespacesAndNewlines)
                let resolvedName = onlineHost?.hostname.trimmingCharacters(in: .whitespacesAndNewlines)
                return .online(
                    instanceUuid: (resolvedId?.isEmpty == false) ? resolvedId : nil,
                    hostName: (resolvedName?.isEmpty == false) ? resolvedName! : fallbackHostName
                )
            }
            if isCustomizationsBackendConnecting {
                return .connecting(hostName: activeIsSyntheticCloud ? nil : (fallbackHostName.isEmpty ? nil : fallbackHostName))
            }
            return .offline(
                hostName: nil,
                message: PocketIonPluginWords.noComputerOnline(appearancePreferences.language),
                canProbe: true
            )
        }
    }

    /// Compact signature representing the effective Desktop/Cloud host reachability for `scope`.
    /// Used by `CustomizationsSettingsView` so the Plugins page automatically reloads whenever
    /// the target host finishes connecting, comes online, rotates UUID, or changes scope.
    public func customizationsConnectivityKey(for scope: CustomizationsPresentationScope) -> String {
        let scopeKey = scope.scopeKey
        if case .project(_, _, let wsUri, _, let isCloud) = scope,
           isCloud || (wsUri.map { AntigravityCloudDetector.isCloudWorkspaceURI($0) } ?? false) {
            return "\(scopeKey)|cloud"
        }
        var explicitInstanceUuid: String? = nil
        if case .project(_, _, _, let originUuid, _) = scope {
            let cleaned = originUuid?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
            if !cleaned.isEmpty {
                explicitInstanceUuid = cleaned
            }
        }
        let targetState: String
        switch resolveCustomizationsDesktopTarget(explicitInstanceUuid: explicitInstanceUuid) {
        case .cloud:
            targetState = "online:cloud"
        case .online(let instanceUuid, let hostName):
            targetState = "online:\(instanceUuid ?? hostName)"
        case .connecting(let hostName):
            targetState = "connecting:\(hostName ?? "")"
        case .offline(let hostName, _, _):
            targetState = "offline:\(hostName ?? "")"
        }
        return "\(scopeKey)|\(targetState)"
    }

    /// `skillRead` limits how old the page's skills may be; without it, a refresh (`probeIfOffline`) asks the
    /// computer and an open uses a recent saved list.
    public func refreshCustomizations(
        scope: CustomizationsPresentationScope? = nil,
        probeIfOffline: Bool = false,
        skillRead: SkillRead? = nil
    ) async {
        let effectiveScope = scope ?? customizationsPresentationScope
        let scopeKey = effectiveScope.scopeKey

        if isVerificationMode && !hasPairedBackend {
            customizationsLoadPhase = .loaded
            isRefreshingCustomizations = false
            return
        }

        // A read for the plugins page wins over one that only shows what is saved, which only the engine has.
        let isForPage = skillRead != .savedOnly
        let hasEngine = kmpEngine?.supportsNativeCustomizations == true && kmpEngine?.hasActiveBackendClient == true
        if !isForPage, runningPluginsPageReads > 0 || !hasEngine { return }
        let earlierPageReads = startedPluginsPageReads
        if isForPage {
            startedPluginsPageReads += 1
            runningPluginsPageReads += 1
        }
        defer { if isForPage { runningPluginsPageReads -= 1 } }
        func mayShow() -> Bool { isForPage || startedPluginsPageReads == earlierPageReads }

        if case .project(_, _, let wsUri, _, let isCloud) = effectiveScope,
           isCloud || (wsUri.map { AntigravityCloudDetector.isCloudWorkspaceURI($0) } ?? false) {
            customizations = .empty
            customizationsLoadPhase = .disconnected
            customizationsHostName = "Cloud"
            customizationsScopeKey = scopeKey
            customizationsErrorMessage = PocketIonPluginWords.cloudProject(appearancePreferences.language)
            isRefreshingCustomizations = false
            return
        }

        var explicitInstanceUuid: String?
        var workspaceUris: [String] = []
        if case .project(_, _, let wsUri, let originUuid, _) = effectiveScope {
            if let cleanedUri = wsUri?.trimmingCharacters(in: .whitespacesAndNewlines),
               !cleanedUri.isEmpty,
               !AntigravityCloudDetector.isCloudWorkspaceURI(cleanedUri) {
                workspaceUris = [cleanedUri]
            }
            if let cleanedOrigin = originUuid?.trimmingCharacters(in: .whitespacesAndNewlines),
               !cleanedOrigin.isEmpty {
                explicitInstanceUuid = cleanedOrigin
            }
        }

        var target = resolveCustomizationsDesktopTarget(explicitInstanceUuid: explicitInstanceUuid)
        if case .offline(let offlineHostName, _, let canProbe) = target,
           canProbe,
           probeIfOffline {
            customizationsLoadPhase = .loading
            customizationsErrorMessage = nil
            if let offlineHostName, !offlineHostName.isEmpty {
                customizationsHostName = offlineHostName
            }
            customizationsScopeKey = scopeKey
            isRefreshingCustomizations = true
            await reconnectNow(userInitiated: true)
            target = resolveCustomizationsDesktopTarget(explicitInstanceUuid: explicitInstanceUuid)
        }

        let isCloudTarget: Bool
        let targetInstanceUuid: String?
        let targetHostName: String
        switch target {
        case .cloud(let cloudHostName):
            if !isForPage { return }
            isCloudTarget = true
            targetInstanceUuid = nil
            targetHostName = cloudHostName

        case .connecting(let pendingHostName):
            let alreadySettledDisconnected = !probeIfOffline
                && customizationsLoadPhase == .disconnected
                && customizationsScopeKey == scopeKey
            if alreadySettledDisconnected {
                return
            }
            let scopeOrHostChanged = customizationsScopeKey != scopeKey
                || (pendingHostName != nil && customizationsHostName != pendingHostName)
            if scopeOrHostChanged {
                customizations = .empty
                customizationsFailure = nil
            }
            customizationsLoadPhase = .loading
            customizationsErrorMessage = nil
            if let pendingHostName, !pendingHostName.isEmpty {
                customizationsHostName = pendingHostName
            }
            customizationsScopeKey = scopeKey
            isRefreshingCustomizations = true
            return

        case .offline(let offlineHostName, let message, _):
            if needsGoogleSignIn && isDeviceNetworkReachable {
                customizationsFailure = failureWithoutClient
            } else if customizationsScopeKey != scopeKey || customizationsHostName != offlineHostName
                || customizationsFailure?.isGoogleSignIn == true {
                customizationsFailure = nil
            }
            customizations = .empty
            customizationsLoadPhase = .disconnected
            customizationsHostName = offlineHostName
            customizationsScopeKey = scopeKey
            customizationsErrorMessage = message
            isRefreshingCustomizations = false
            return

        case .online(let resolvedUuid, let resolvedHostName):
            isCloudTarget = false
            targetInstanceUuid = resolvedUuid
            targetHostName = resolvedHostName
        }

        let scopeOrHostChanged = customizationsScopeKey != scopeKey || customizationsHostName != targetHostName
        if scopeOrHostChanged {
            customizations = .empty
            customizationsFailure = nil
        }
        customizationsLoadPhase = .loading
        customizationsErrorMessage = nil
        customizationsHostName = targetHostName
        customizationsScopeKey = scopeKey
        isRefreshingCustomizations = true

        do {
            let fetched: CustomizationsCatalog
            if isCloudTarget {
                if let engine = kmpEngine, engine.supportsNativeCustomizations, engine.hasActiveBackendClient {
                    fetched = try await engine.fetchCloudCustomizationsCatalog()
                } else if let client = rpcClient {
                    fetched = try await client.fetchCloudCustomizationsCatalog()
                } else {
                    customizations = .empty
                    customizationsLoadPhase = .disconnected
                    customizationsErrorMessage = PocketIonPluginWords.cloudRequiresSignIn(appearancePreferences.language)
                    isRefreshingCustomizations = false
                    return
                }
            } else if let engine = kmpEngine, engine.supportsNativeCustomizations, engine.hasActiveBackendClient {
                fetched = try await engine.fetchCustomizationsCatalog(
                    workspaceUris: workspaceUris,
                    instanceUuidOverride: targetInstanceUuid,
                    skillRead: skillRead ?? (probeIfOffline ? .refresh : .opened),
                    onPartialCatalog: { [weak self] partial in
                        Task { @MainActor [weak self] in
                            guard let self, isForPage || self.startedPluginsPageReads == earlierPageReads else { return }
                            self.showPartialCustomizations(partial, scopeKey: scopeKey, hostName: targetHostName)
                        }
                    }
                )
            } else if let client = rpcClient {
                fetched = try await client.fetchCustomizationsCatalog(
                    workspaceUris: workspaceUris,
                    instanceUuidOverride: targetInstanceUuid
                )
            } else {
                customizations = .empty
                customizationsLoadPhase = .disconnected
                customizationsErrorMessage = PocketIonPluginWords.notPaired(appearancePreferences.language)
                isRefreshingCustomizations = false
                return
            }
            guard mayShow() else { return }
            customizations = fetched
            customizationsLoadPhase = .loaded
            customizationsErrorMessage = nil
            customizationsFailure = nil
            isRefreshingCustomizations = false
            hasLiveCustomizationsCatalog = true
            await refreshHostCapabilitiesFromClient()
        } catch is CancellationError {
            if mayShow() { isRefreshingCustomizations = false }
        } catch {
            guard mayShow() else { return }
            let isUnimplemented = ProtocolCompatibilityEngine.isMethodUnimplementedError(error)
            customizations = .empty
            customizationsFailure = SheetListFailure.from(
                error,
                channel: isCloudTarget ? .cloudRelay : connectionChannel(of: targetInstanceUuid)
            )
            customizationsLoadPhase = isUnimplemented ? .unsupported : .error
            customizationsErrorMessage = isUnimplemented
                ? PocketIonPluginWords.unsupported(appearancePreferences.language)
                : failureSentence(error, capability: .customizationsCatalog, computer: targetHostName)
            isRefreshingCustomizations = false
            await refreshHostCapabilitiesFromClient()
        }
    }

    /// Shows the plugins while the skills still load.
    private func showPartialCustomizations(_ partial: CustomizationsCatalog, scopeKey: String, hostName: String) {
        guard isRefreshingCustomizations,
              customizationsScopeKey == scopeKey,
              customizationsHostName == hostName else { return }
        customizations = partial
        hasLiveCustomizationsCatalog = true
    }

    private func resolvedSlashCommandsScopeKey(
        workspaceUris: [String] = [],
        instanceUuidOverride: String? = nil
    ) -> (scopeKey: String, hostKey: String, cleanedUris: [String]) {
        let cleanedUris: [String] = {
            let explicit = Array(
                Set(
                    workspaceUris
                        .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
                        .filter { !$0.isEmpty && !AntigravityCloudDetector.isCloudWorkspaceURI($0) }
                )
            ).sorted()
            if !explicit.isEmpty { return explicit }
            return Array(
                Set(
                    workspaces
                        .map { $0.workspaceUri.trimmingCharacters(in: .whitespacesAndNewlines) }
                        .filter { !$0.isEmpty && !AntigravityCloudDetector.isCloudWorkspaceURI($0) }
                        .prefix(4)
                )
            ).sorted()
        }()
        let hostKey = (instanceUuidOverride?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty == false)
            ? instanceUuidOverride!.trimmingCharacters(in: .whitespacesAndNewlines)
            : activeHost.instanceId
        return (scopeKey: "\(hostKey)|\(cleanedUris.joined(separator: ","))", hostKey: hostKey, cleanedUris: cleanedUris)
    }

    /// Returns `true` when the live `/` catalog is unhydrated/empty, was fetched for a different
    /// host/workspace scope, had a partial primary discovery failure (`GetSlashCommands` or
    /// `GetAllSkills` failed), or exceeded the 60s freshness window.
    public func needsSlashCommandsRefresh(
        workspaceUris: [String] = [],
        instanceUuidOverride: String? = nil
    ) -> Bool {
        guard !isVerificationMode else { return false }
        return !hasFreshSlashCommands(
            scopeKey: resolvedSlashCommandsScopeKey(
                workspaceUris: workspaceUris,
                instanceUuidOverride: instanceUuidOverride
            ).scopeKey
        )
    }

    private func hasFreshSlashCommands(scopeKey: String) -> Bool {
        guard liveSlashCommands?.isEmpty == false,
              lastSlashCommandsScopeKey == scopeKey,
              !lastSlashCommandsIncomplete,
              let lastDate = lastSlashCommandsFetchDate else {
            return false
        }
        return Date().timeIntervalSince(lastDate) < 60.0
    }

    /// True when the last slash-command fetch failed or was incomplete and live skills are still missing/stale.
    public var canRetrySlashCommandsDiscovery: Bool {
        guard !isVerificationMode, !isRefreshingSlashCommands else { return false }
        guard hasPairedBackend || isLiveBackendConnected else { return false }
        return (liveSlashCommands?.isEmpty != false && lastSlashCommandsFailedDate != nil) || lastSlashCommandsIncomplete
    }

    /// Refreshes live Desktop slash commands from upstream `GetSlashCommands`, `GetAllSkills`,
    /// `GetAllWorkflows`, and `ListMcpPrompts` (throttled per host/workspace unless `force == true`).
    ///
    /// Skills can be several MB, so only `userInitiated` (the user opened the list) or `force` asks the computer.
    /// Without them this shows what is saved on the phone.
    ///
    /// The best known list is shown at once and live results are added to it as they arrive; only the
    /// finished catalog replaces it. Callers of the same scope share one refresh, which belongs to the
    /// store: closing the popup does not throw away a half-finished skill download.
    public func refreshSlashCommands(
        workspaceUris: [String] = [],
        cascadeId: String? = nil,
        instanceUuidOverride: String? = nil,
        force: Bool = false,
        userInitiated: Bool = false
    ) async {
        guard !isVerificationMode else { return }
        let resolved = resolvedSlashCommandsScopeKey(
            workspaceUris: workspaceUris,
            instanceUuidOverride: instanceUuidOverride
        )
        let scopeKey = resolved.scopeKey
        slashMenuScopeKey = scopeKey
        syncSlashRefreshingFlag()
        if !force, hasFreshSlashCommands(scopeKey: scopeKey) { return }

        let request = SlashRefreshRequest(
            scopeKey: scopeKey,
            hostKey: resolved.hostKey,
            hostGeneration: hostSwitchGeneration,
            workspaceUris: resolved.cleanedUris,
            cascadeId: {
                guard let raw = cascadeId?.trimmingCharacters(in: .whitespacesAndNewlines),
                      !raw.isEmpty,
                      !raw.hasPrefix("cas-"),
                      !raw.hasPrefix("cascade-new-") else {
                    return nil
                }
                return raw
            }(),
            instanceUuidOverride: instanceUuidOverride,
            force: force,
            userInitiated: userInitiated
        )
        if lastSlashCommandsScopeKey != scopeKey, mayPublishSlashCommands(for: request) {
            liveSlashCommands = cachedSlashCommandsByHostId[resolved.hostKey]
                .map(SlashCommandCatalog.reusableInOtherWorkspace)
            lastSlashCommandsScopeKey = scopeKey
            lastSlashCommandsFetchDate = nil
            lastSlashCommandsIncomplete = false
        }
        guard userInitiated || force else {
            await showSavedSlashCommands(for: request)
            return
        }
        let failureCooldownSeconds: TimeInterval = 1.5
        if !force,
           lastSlashCommandsFailedScopeKey == scopeKey,
           let lastFailedDate = lastSlashCommandsFailedDate,
           Date().timeIntervalSince(lastFailedDate) < failureCooldownSeconds {
            return
        }
        let hasLiveEngine = (kmpEngine?.supportsNativeCustomizations == true && kmpEngine?.hasActiveBackendClient == true)
        if !hasLiveEngine {
            await showSavedSlashCommands(for: request)
            guard rpcClient != nil else { return }
        }

        let running = slashRefreshFlights.first {
            $0.request.scopeKey == scopeKey
                && $0.request.hostGeneration == hostSwitchGeneration
                && ($0.request.force || !force)
        }
        if let running {
            await running.task?.value
            return
        }
        let flight = SlashRefreshFlight(request: request)
        slashRefreshFlights.append(flight)
        syncSlashRefreshingFlag()
        let task = Task { [weak self] in
            await self?.runSlashRefresh(flight)
            self?.finishSlashRefresh(flight)
        }
        flight.task = task
        await task.value
    }

    /// Fills an empty `/` list with the skills saved on the phone, for example before the connection is there.
    private func showSavedSlashCommands(for request: SlashRefreshRequest) async {
        guard liveSlashCommands?.isEmpty != false,
              let saved = await kmpEngine?.savedSlashCommands(
                  workspaceUris: request.workspaceUris,
                  instanceUuidOverride: request.hostKey
              ),
              liveSlashCommands?.isEmpty != false else { return }
        showPartialSlashCommands(saved, for: request)
    }

    private func runSlashRefresh(_ flight: SlashRefreshFlight) async {
        let request = flight.request
        let onPartial: @Sendable ([SlashCommandItem]) -> Void = { [weak self, weak flight] partial in
            guard !partial.isEmpty else { return }
            Task { @MainActor [weak self, weak flight] in
                guard let self, let flight, !flight.isFinished else { return }
                self.showPartialSlashCommands(partial, for: flight.request)
            }
        }
        let result: AntigravityRPCClient.SlashCommandDiscoveryResult
        do {
            if let engine = kmpEngine, engine.supportsNativeCustomizations, engine.hasActiveBackendClient {
                result = try await engine.fetchSlashCommandsDetailed(
                    workspaceUris: request.workspaceUris,
                    cascadeId: request.cascadeId,
                    instanceUuidOverride: request.instanceUuidOverride,
                    force: request.force,
                    userInitiated: request.userInitiated,
                    onPartialCommands: onPartial
                )
            } else if let client = rpcClient {
                result = try await client.fetchSlashCommandsDetailed(
                    workspaceUris: request.workspaceUris,
                    cascadeId: request.cascadeId,
                    instanceUuidOverride: request.instanceUuidOverride,
                    userInitiated: request.userInitiated,
                    modelId: selectedModelConfig.resolvedModelId(),
                    isModelAlias: selectedModelConfig.resolvedIsModelAlias(),
                    onPartialCommands: onPartial
                )
            } else {
                result = AntigravityRPCClient.SlashCommandDiscoveryResult(commands: nil, hasPartialPrimaryFailure: true)
            }
        } catch is CancellationError {
            return
        } catch {
            // Best-effort read; keep the rows already shown and let `/` offer Retry.
            result = AntigravityRPCClient.SlashCommandDiscoveryResult(commands: nil, hasPartialPrimaryFailure: true)
        }
        flight.isFinished = true
        guard !Task.isCancelled, hostSwitchGeneration == request.hostGeneration else { return }

        let usable = result.commands?.isEmpty == false ? result.commands : nil
        let isComplete = usable != nil && !result.hasPartialPrimaryFailure
        let isShown = lastSlashCommandsScopeKey == request.scopeKey
        if !isComplete, isShown, !lastSlashCommandsIncomplete,
           let newerDate = lastSlashCommandsFetchDate, newerDate > flight.startedAt {
            return
        }
        let completedAt = Date()
        if isComplete {
            if lastSlashCommandsFailedScopeKey == request.scopeKey { clearSlashFailure() }
            if !request.hostKey.isEmpty { cachedSlashCommandsByHostId[request.hostKey] = usable }
        } else {
            lastSlashCommandsFailedScopeKey = request.scopeKey
            lastSlashCommandsFailedDate = completedAt
        }
        guard mayPublishSlashCommands(for: request) else { return }
        lastSlashCommandsIncomplete = !isComplete
        if let usable {
            if isComplete {
                lastSlashCommandsScopeKey = request.scopeKey
                liveSlashCommands = usable
            } else {
                showPartialSlashCommands(usable, for: request)
            }
            lastSlashCommandsFetchDate = completedAt
        }
    }

    private func finishSlashRefresh(_ flight: SlashRefreshFlight) {
        flight.isFinished = true
        slashRefreshFlights.removeAll { $0 === flight }
        syncSlashRefreshingFlag()
    }

    /// Adds discovery results that are not a full catalog to the rows on screen.
    private func showPartialSlashCommands(_ partial: [SlashCommandItem], for request: SlashRefreshRequest) {
        guard hostSwitchGeneration == request.hostGeneration, mayPublishSlashCommands(for: request) else { return }
        let shown = lastSlashCommandsScopeKey == request.scopeKey ? liveSlashCommands : nil
        let merged = SlashCommandCatalog.mergePartial(
            base: shown ?? SlashCommandCatalog.coldStartBase,
            partial: partial
        )
        lastSlashCommandsScopeKey = request.scopeKey
        if merged != liveSlashCommands { liveSlashCommands = merged }
    }

    private func mayPublishSlashCommands(for request: SlashRefreshRequest) -> Bool {
        guard slashMenuScopeKey == nil || slashMenuScopeKey == request.scopeKey else { return false }
        return matchesSlashCommandsActiveHost(
            trimmedOverride: request.instanceUuidOverride?.trimmingCharacters(in: .whitespacesAndNewlines)
        )
    }

    private func syncSlashRefreshingFlag() {
        let isRefreshing = slashRefreshFlights.contains {
            $0.request.hostGeneration == hostSwitchGeneration && mayPublishSlashCommands(for: $0.request)
        }
        if isRefreshingSlashCommands != isRefreshing { isRefreshingSlashCommands = isRefreshing }
    }

    private func clearSlashFailure() {
        lastSlashCommandsFailedScopeKey = nil
        lastSlashCommandsFailedDate = nil
    }

    /// Forgets which scope the `/` list shows. `cancelsRefreshes` also stops running downloads (sign-out, disconnect).
    internal func resetSlashMenuState(cancelsRefreshes: Bool = false) {
        slashMenuScopeKey = nil
        lastSlashCommandsScopeKey = nil
        lastSlashCommandsFetchDate = nil
        lastSlashCommandsIncomplete = false
        clearSlashFailure()
        if cancelsRefreshes {
            for flight in slashRefreshFlights {
                flight.isFinished = true
                flight.task?.cancel()
            }
            slashRefreshFlights.removeAll()
        }
        syncSlashRefreshingFlag()
    }

    private func matchesSlashCommandsActiveHost(trimmedOverride: String?) -> Bool {
        if let override = trimmedOverride, !override.isEmpty {
            if activeHost.instanceId == override { return true }
            if case .localHost(let selectedId, _) = selectedHostScope, selectedId == override {
                return true
            }
            if selectedHostScope == .allHosts { return true }
            return false
        }
        return true
    }

    public func restartMcpServer(_ serverName: String) {
        let previousServer = customizations.mcpServers.first(where: { $0.name == serverName })
        if let idx = customizations.mcpServers.firstIndex(where: { $0.name == serverName }) {
            customizations.mcpServers[idx].state = .connected
            customizations.mcpServers[idx].errorMessage = nil
        }
        let isLive = !isVerificationMode && (hasPairedBackend || isLiveBackendConnected)
        guard let clientRef = rpcClient else { return }
        Task { [weak self] in
            do {
                try await clientRef.restartMcpServer(serverName: serverName)
                await self?.refreshHostCapabilitiesFromClient()
            } catch {
                guard let self, isLive else { return }
                if let prev = previousServer,
                   let idx = self.customizations.mcpServers.firstIndex(where: { $0.name == serverName }) {
                    self.customizations.mcpServers[idx] = prev
                }
                await self.handleLiveCapabilityWriteError(
                    error,
                    capability: .customizationsCatalog,
                    what: ("restart \(serverName)", "重启 \(serverName)"),
                    computer: self.customizationsHostName,
                    retry: { [weak self] in self?.restartMcpServer(serverName) }
                )
            }
        }
    }

    public func togglePlugin(_ pluginId: String, isEnabled: Bool) {
        let previousPlugin = customizations.plugins.first(where: { $0.id == pluginId })
        if let idx = customizations.plugins.firstIndex(where: { $0.id == pluginId }) {
            customizations.plugins[idx].isEnabled = isEnabled
        }
        let isLive = !isVerificationMode && (hasPairedBackend || isLiveBackendConnected)
        let engineRef = hasReadyKmpCustomizationsEngine ? kmpEngine : nil
        let clientRef = rpcClient
        guard engineRef != nil || clientRef != nil else { return }
        Task { [weak self] in
            do {
                if let engineRef {
                    try await engineRef.togglePlugin(
                        pluginId: pluginId,
                        isEnabled: isEnabled,
                        instanceUuidOverride: nil
                    )
                } else if let clientRef {
                    try await clientRef.togglePlugin(
                        pluginId: pluginId,
                        isEnabled: isEnabled,
                        instanceUuidOverride: nil
                    )
                }
                await self?.refreshHostCapabilitiesFromClient()
            } catch {
                guard let self, isLive else { return }
                if let prev = previousPlugin,
                   let idx = self.customizations.plugins.firstIndex(where: { $0.id == pluginId }) {
                    self.customizations.plugins[idx] = prev
                }
                let name = previousPlugin?.name ?? pluginId
                await self.handleLiveCapabilityWriteError(
                    error,
                    capability: .customizationsCatalog,
                    what: (isEnabled ? "turn on \(name)" : "turn off \(name)", isEnabled ? "开启 \(name)" : "关闭 \(name)"),
                    computer: self.customizationsHostName,
                    retry: { [weak self] in self?.togglePlugin(pluginId, isEnabled: isEnabled) }
                )
            }
        }
    }

    public func installPlugin(_ pluginId: String) {
        let previousPlugin = customizations.plugins.first(where: { $0.id == pluginId })
        if let idx = customizations.plugins.firstIndex(where: { $0.id == pluginId }) {
            customizations.plugins[idx].isInstalled = true
            customizations.plugins[idx].isEnabled = true
        }
        let snapshot = customizations
        let storeRef = projectionStore
        let isLive = !isVerificationMode && (hasPairedBackend || isLiveBackendConnected)
        let clientRef = rpcClient
        Task { [weak self] in
            await storeRef.saveCustomizations(snapshot)
            guard let clientRef else { return }
            do {
                try await clientRef.installMarketplacePlugin(pluginId: pluginId)
                await self?.refreshHostCapabilitiesFromClient()
            } catch {
                guard let self, isLive else { return }
                if let prev = previousPlugin,
                   let idx = self.customizations.plugins.firstIndex(where: { $0.id == pluginId }) {
                    self.customizations.plugins[idx] = prev
                    await storeRef.saveCustomizations(self.customizations)
                }
                await self.handleLiveCapabilityWriteError(
                    error,
                    capability: .customizationsCatalog,
                    what: ("install \(previousPlugin?.name ?? pluginId)", "安装 \(previousPlugin?.name ?? pluginId)"),
                    computer: self.customizationsHostName,
                    retry: { [weak self] in self?.installPlugin(pluginId) }
                )
            }
        }
    }


    // MARK: - Live Activity & Share Extension Shared Bridge Reconciliation

    public func consumePendingLiveActivityActions() async {
        let actions = await SharedAppGroupBridge.shared.drainLiveActivityActions()
        guard !actions.isEmpty else { return }
        let now = Date()
        for action in actions {
            // Never replay stale queued actions from a long-past session.
            guard now.timeIntervalSince(action.createdAt) <= 600 else { continue }
            switch action.kind {
            case .approveWithFaceID, .deny:
                // A queued decision does not say which request it was taken on, and another one may be
                // waiting by now. The conversation still shows the request, so it is decided there.
                break
            case .stopTurn:
                _ = await cancelCascadeStreamingFromLiveActivity(action.cascadeId)
            case .markRead:
                _ = await markRead(action.cascadeId, emitErrors: false)
            case .next:
                break
            }
        }
    }

    /// Evaluates NotificationPolicy on a status transition and emits a local notification payload when eligible.
    public func evaluateNotificationTransition(
        cascadeId: String,
        title: String,
        previousStatus: CortexStepStatus,
        newStatus: CortexStepStatus,
        stepCount: Int = 1,
        pendingActionPreview: String? = nil
    ) {
        guard !isVerificationMode else { return }
        let wasManualStop = isTurnManuallyCancelled(cascadeId)
        if wasManualStop && (newStatus == .cancelled || newStatus == .done || newStatus == .unspecified) {
            forgetManualStop(of: cascadeId)
        }
        guard NotificationPolicy.shouldNotify(
            previousStatus: previousStatus,
            newStatus: newStatus,
            wasManuallyCancelled: wasManualStop,
            preferences: appearancePreferences
        ) else {
            if newStatus != .waiting && newStatus != .blocked {
                lastNotifiedAlertSignatureByCascadeId.removeValue(forKey: cascadeId)
            }
            return
        }

        let summary = summaries.first(where: {
            $0.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier($0.cascadeId, cascadeId)
        })
        let isApproval = (newStatus == .waiting || newStatus == .blocked)
        // The text and the Allow button must be about the same request.
        let waitingStep = isApproval ? newestWaitingStep(forCascadeId: cascadeId) : nil
        let resolvedPreview: String? = [
            waitingStep.flatMap { WaitingInteractionPreviewFormatter.formatPreview(step: $0) },
            pendingActionPreview,
            summary?.pendingInteractionTitle
        ]
            .compactMap { $0?.trimmingCharacters(in: .whitespacesAndNewlines) }
            .first(where: { !$0.isEmpty })

        let signature = "\(newStatus.jsonName)|\(stepCount)|\(resolvedPreview ?? "")"
        if lastNotifiedAlertSignatureByCascadeId[cascadeId] == signature {
            return
        }
        lastNotifiedAlertSignatureByCascadeId[cascadeId] = signature

        let language = appearancePreferences.language
        let body: String
        switch newStatus {
        case .waiting, .blocked:
            if let resolvedPreview, !resolvedPreview.isEmpty {
                body = language.t("Needs approval: \(resolvedPreview)", "需要确认：\(resolvedPreview)")
            } else {
                body = language.t("\(title) needs your approval or an answer", "\(title) 需要你确认或回答")
            }
        case .done, .unspecified:
            body = language.t("Agent finished working on \(title)", "\(title) 已完成")
        case .error:
            body = language.t("\(title) failed", "\(title) 失败")
        default:
            body = language.t("Status updated in \(title)", "\(title) 状态已更新")
        }
        let eventId = UUID().uuidString
        let resolvedStepIndex = waitingStep?.stepIndex ?? max(1, summary?.currentStepIndex ?? stepCount)
        let resolvedTotalSteps = max(summary?.totalSteps ?? 1, resolvedStepIndex)
        let structuredEvent = LocalNotificationEvent(
            id: eventId,
            cascadeId: cascadeId,
            title: title,
            body: body,
            newStatus: newStatus,
            isApproval: isApproval,
            stepIndex: resolvedStepIndex,
            totalSteps: resolvedTotalSteps,
            pendingActionPreview: resolvedPreview,
            approvalStep: waitingStep
        )
        lastNotificationEvent = (id: eventId, title: title, body: body, cascadeId: cascadeId)
        onLocalNotificationEvent?(structuredEvent)
    }

    internal func isActivelyViewingCascadeInForeground(_ cascadeId: String) -> Bool {
        guard isAppInForeground else { return false }
        if case .cascadeChat(let openId) = activeRoute, !openId.isEmpty {
            return openId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier(openId, cascadeId)
        }
        return false
    }

    internal func processSummaryNotificationTransitions(
        _ transitions: [(previous: CascadeSummary?, updated: CascadeSummary)]
    ) {
        guard !isVerificationMode, !transitions.isEmpty else { return }
        feelRequestsElsewhere(transitions)
        for item in transitions {
            let updated = item.updated
            guard !updated.isArchived else { continue }
            let cid = updated.cascadeId
            guard !cid.isEmpty else { continue }
            let prevStatus: CortexStepStatus
            if let previous = item.previous {
                guard previous.status != updated.status else { continue }
                prevStatus = previous.status
            } else {
                guard updated.status == .waiting || updated.status == .blocked else { continue }
                prevStatus = .inProgress
            }
            if isActivelyViewingCascadeInForeground(cid) {
                continue
            }
            evaluateNotificationTransition(
                cascadeId: cid,
                title: updated.title,
                previousStatus: prevStatus,
                newStatus: updated.status,
                stepCount: updated.stepCount,
                pendingActionPreview: updated.pendingInteractionTitle
            )
        }
    }

}

/// What one `/` catalog refresh was asked to load.
internal struct SlashRefreshRequest: Sendable {
    let scopeKey: String
    let hostKey: String
    let hostGeneration: UInt64
    let workspaceUris: [String]
    let cascadeId: String?
    let instanceUuidOverride: String?
    let force: Bool
    let userInitiated: Bool
}

/// One running `/` catalog refresh, shared by every caller that asks for the same scope.
@MainActor
internal final class SlashRefreshFlight {
    let request: SlashRefreshRequest
    let startedAt = Date()
    var isFinished = false
    var task: Task<Void, Never>?

    init(request: SlashRefreshRequest) {
        self.request = request
    }
}
