import Foundation

/// Reads a conversation for the Watch: older steps, and the files it made. What is open on the iPhone stays as it is.
extension AntigravitySessionStore {
    /// Steps asked for at a time, and how many times, to fill one page of messages.
    private static let watchHistoryFetchSize = 20
    private static let watchHistoryFetchLimit = 5
    private static let lastTurnFetchLimit = 2
    private static let watchHistoryTimeBudget: Duration = .seconds(6)

    /// How the iPhone tells this conversation to the Watch.
    func watchTranscriptProjector(for summary: CascadeSummary, phoneOnline: Bool, hostName: String) -> WatchTranscriptProjector {
        let cascadeId = summary.cascadeId
        let phase = AntigravityActivityAttributes.Phase(of: summary)
        let language = appearancePreferences.language
        return WatchTranscriptProjector(
            delivery: WatchTranscriptProjector.Delivery(
                failedSendText: lastFailedSendByCascadeId[cascadeId]?.message,
                isRetryingOutbox: retryingOutboxByCascadeId[cascadeId] != nil,
                queuedReason: phoneOnline
                    ? PocketIonWords.whatOffline(hostName, language)
                    : language.t("No network", "无网络"),
                followUpMessages: queuedMessages.filter { $0.cascadeId == cascadeId },
                followUpQueuedReason: language.t("after this turn", "本轮结束后")
            ),
            voice: WatchStepVoice(isChinese: language == .zhHans, workspacePath: summary.workspaceUri),
            isLastTurnOpen: phase == .running || phase == .waitingApproval,
            isWorking: phase == .running
        )
    }

    /// The Watch opens on the last turn. Long work can fill all that is here of it, so this goes back to where the
    /// turn began, or at least until there is something to read.
    func addingStartOfLastTurn(to detail: WatchSessionSnapshot) async throws -> WatchSessionSnapshot {
        guard let window = detail.historyWindow, window.hasEarlier,
              !detail.recentMessages.contains(where: \.isUser) else { return detail }
        let isBare = detail.recentMessages.isEmpty
        let page: WatchTranscriptPage
        do {
            page = try await watchHistoryPage(
                for: detail.cascadeId,
                before: window.startStepIndex,
                maxFetches: isBare ? Self.watchHistoryFetchLimit : Self.lastTurnFetchLimit,
                isEnough: { page in
                    page.messages.contains(where: \.isUser)
                        && (!isBare || page.messages.count >= WatchTranscriptProjector.pageSize)
                }
            )
        } catch {
            // What is here can be read. The Watch asks for the rest by itself.
            guard isBare else { return detail }
            throw error
        }
        return WatchConnectivityCodec.compactSessionDetailForWire(detail.prepending(page))
    }

    /// Lets something that is only nice to have finish, without holding up the messages.
    func waitBriefly(for work: Task<Void, Never>, atMost budget: Duration = .seconds(2)) async {
        let (ended, continuation) = AsyncStream<Void>.makeStream()
        let watch = Task {
            await work.value
            continuation.yield()
        }
        let timer = Task {
            try? await Task.sleep(for: budget)
            continuation.yield()
        }
        for await _ in ended { break }
        timer.cancel()
        watch.cancel()
    }

    /// Walks back from `cursor` until a page is full, using steps already on iPhone first.
    /// Stops early when the time or request limit is reached; throws only if nothing was read.
    func watchHistoryPage(
        for cascadeId: String,
        before cursor: Int,
        maxFetches: Int = watchHistoryFetchLimit,
        isEnough: (WatchTranscriptPage) -> Bool = { $0.messages.count >= WatchTranscriptProjector.pageSize }
    ) async throws -> WatchTranscriptPage {
        let generation = hostSwitchGeneration
        let clock = ContinuousClock()
        let deadline = clock.now + Self.watchHistoryTimeBudget
        let projector = summaries.first { $0.cascadeId == cascadeId }.map {
            watchTranscriptProjector(for: $0, phoneOnline: true, hostName: "")
        } ?? WatchTranscriptProjector()
        let onPhone = CascadeStep.canonicalizeSteps(stepsByCascadeId[cascadeId] ?? [])
        let isFollowedByReply = WatchTranscriptProjector.isReplyNext(in: onPhone, from: cursor)
        var steps: [CascadeStep] = []
        var start = cursor
        var page = WatchTranscriptPage(window: WatchHistoryWindow(startStepIndex: cursor, endStepIndexExclusive: cursor))
        var fetches = 0
        while start > 0, !isEnough(page) {
            let local = WatchTranscriptProjector.run(in: onPhone, before: start)
            if let first = local.first?.stepIndex {
                steps = local + steps
                start = first
            } else {
                guard fetches < maxFetches, fetches == 0 || clock.now < deadline else { break }
                fetches += 1
                let range = max(0, start - Self.watchHistoryFetchSize)..<start
                let remaining = clock.now.duration(to: deadline)
                let remainingSeconds = max(
                    2.0,
                    Double(remaining.components.seconds) + Double(remaining.components.attoseconds) / 1e18
                )
                do {
                    let read = try await fetchWatchHistory(
                        cascadeId: cascadeId,
                        range: range,
                        timeoutSeconds: remainingSeconds
                    )
                    guard hostSwitchGeneration == generation else { throw CancellationError() }
                    let found = CascadeStep.canonicalizeSteps(read).filter { range.contains($0.stepIndex) }
                    // A slow or large read is retried with fewer steps, so it reaches back to the oldest one that came.
                    start = found.first?.stepIndex ?? start
                    steps = found + steps
                } catch {
                    guard start < cursor, hostSwitchGeneration == generation else { throw error }
                    break
                }
            }
            page = projector.page(of: steps, covering: start..<cursor, isLatest: false, isFollowedByReply: isFollowedByReply)
        }
        return page
    }

    private func fetchWatchHistory(
        cascadeId: String,
        range: Range<Int>,
        timeoutSeconds: TimeInterval
    ) async throws -> [CascadeStep] {
        let summary = summaries.first { $0.cascadeId == cascadeId }
        let isCloud = resolveEffectiveCloudRuntime(for: cascadeId, summary: summary)
        let origin = isCloud
            ? summary?.originInstanceUuid
            : resolveLiveRelayTargetUuid(rawUuid: summary?.originInstanceUuid, hintHostName: summary?.originHostName)
        let steps: [CascadeStep]
        if let engine = kmpEngine {
            steps = try await engine.loadWatchEarlierHistoryPage(
                cascadeId: cascadeId,
                beforeStepIndex: range.upperBound,
                pageSize: range.count,
                knownStepCount: summary?.stepCount ?? 0,
                isCloud: isCloud,
                instanceUuidOverride: origin
            )
        } else if let client = rpcClient {
            steps = try await client.fetchBoundedHistoryPage(
                cascadeId: cascadeId,
                startIndex: range.lowerBound,
                endIndexExclusive: range.upperBound,
                knownStepCount: summary?.stepCount ?? 0,
                isCloud: isCloud,
                instanceUuidOverride: origin,
                timeoutSeconds: timeoutSeconds
            )
        } else {
            steps = []
        }
        // An empty answer for steps that exist is a failed read, not the start of the conversation.
        guard steps.contains(where: { range.contains($0.stepIndex) }) else {
            throw AntigravityRPCError.httpError(statusCode: 503, body: "No earlier messages returned")
        }
        return steps
    }

    // MARK: - Files

    /// Reads what the conversation made, open on the iPhone or not. A read that fails is kept as one that failed.
    func refreshWatchFiles(for cascadeId: String) async {
        guard !isVerificationMode, let client = rpcClient,
              let summary = summaries.first(where: { $0.cascadeId == cascadeId }) else { return }
        if await prepareWatchRead(of: summary) != nil { return }
        let origin = summary.isCloud
            ? summary.originInstanceUuid
            : resolveLiveRelayTargetUuid(rawUuid: summary.originInstanceUuid, hintHostName: summary.originHostName)
        let generation = hostSwitchGeneration
        let read: WatchFilesRead
        do {
            let artifacts = try await client.getArtifactSnapshots(cascadeId: cascadeId, instanceUuidOverride: origin)
            read = WatchFilesRead(artifacts: artifacts, failure: nil, stepCount: summary.stepCount)
        } catch {
            recordConnectionDiagnostic(code: "watch-files", detail: "error=\(DrawerRefreshJournal.failure(error))")
            read = WatchFilesRead(
                artifacts: watchFilesReadByCascadeId[cascadeId]?.artifacts ?? [],
                failure: WatchDetailFailure(error),
                stepCount: summary.stepCount
            )
        }
        guard hostSwitchGeneration == generation, !Task.isCancelled else { return }
        watchFilesReadByCascadeId[cascadeId] = read
    }

    /// Reads the files again once the conversation has moved on since the Watch got them.
    func refreshWatchFilesIfNeeded(for cascadeId: String) async {
        guard let summary = summaries.first(where: { $0.cascadeId == cascadeId }),
              AntigravityActivityAttributes.Phase(of: summary) != .running,
              summary.stepCount != watchFilesReadByCascadeId[cascadeId]?.stepCount else { return }
        await refreshWatchFiles(for: cascadeId)
    }

    /// `nil` when there is nothing, and nobody failed to find out.
    func watchFiles(for summary: CascadeSummary) -> WatchFileList? {
        let steps = CascadeStep.canonicalizeSteps(stepsByCascadeId[summary.cascadeId] ?? [])
        let read = watchFilesReadByCascadeId[summary.cascadeId]
        let isOpen = summary.cascadeId == activeCascadeId
        let remote = read?.artifacts ?? (isOpen ? activeArtifacts : [])
        let lastTurn = steps.lastIndex { $0.type == .userInput }.map { Array(steps[$0...]) } ?? steps
        let diffs = isOpen && !activeTurnDiffs.isEmpty ? activeTurnDiffs : FilePatchDiff.synthesizeFromSteps(lastTurn)
        return WatchFileProjector.files(
            from: ArtifactSnapshot.mergeUserVisible(remote: remote, steps: steps),
            changes: WatchFileProjector.changes(from: diffs),
            failure: read?.failure
        )
    }
}

extension WatchSessionSnapshot {
    /// With an earlier page on top. Work that the two pages cut in half is one line again.
    func prepending(_ page: WatchTranscriptPage) -> WatchSessionSnapshot {
        var whole = self
        whole.historyWindow?.startStepIndex = page.window.startStepIndex
        var messages = recentMessages
        if let work = page.trailingWork {
            if !messages.isEmpty {
                messages[0].work = messages[0].work.map(work.joined(with:)) ?? work
            } else if status != .running {
                whole.trailingWork = trailingWork.map(work.joined(with:)) ?? work
            }
        }
        whole.recentMessages = page.messages + messages
        return whole
    }
}

/// The files of a conversation as the computer named them, and how long the conversation was then.
struct WatchFilesRead: Sendable {
    let artifacts: [ArtifactSnapshot]
    let failure: WatchDetailFailure?
    let stepCount: Int
}
