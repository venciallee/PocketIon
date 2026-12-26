import Foundation

/// Work iPhone does on behalf of the Watch. None of it may disturb what is open on iPhone.
extension AntigravitySessionStore {
    public struct WatchDetailReply: Sendable, Equatable {
        public let detail: WatchSessionSnapshot?
        public let failure: WatchDetailFailure?
    }

    /// Steps asked for at a time, and how many times, to fill one page of messages.
    private static let watchHistoryFetchSize = 20
    private static let watchHistoryFetchLimit = 5
    private static let watchHistoryTimeBudget: Duration = .seconds(6)

    /// Loads the latest messages for the Watch. On failure `detail` still carries what iPhone has,
    /// marked as not loaded.
    public func watchDetail(for cascadeId: String) async -> WatchDetailReply {
        var failure = await hydrateStepsForWatchDetail(cascadeId: cascadeId)
        guard var detail = WatchCompanionProjector.projectSessionDetail(cascadeId: cascadeId, from: self) else {
            return WatchDetailReply(detail: nil, failure: failure)
        }
        // A long run of tool calls can fill the whole tail. Go back until there is something to read.
        if failure == nil, detail.recentMessages.isEmpty, let window = detail.historyWindow, window.hasEarlier {
            do {
                let page = try await watchHistoryPage(for: cascadeId, before: window.startStepIndex)
                detail.recentMessages = page.messages
                detail.historyWindow?.startStepIndex = page.window.startStepIndex
                detail = WatchConnectivityCodec.compactSessionDetailForWire(detail)
            } catch {
                failure = WatchDetailFailure(error)
            }
        }
        detail.hasHydratedDetails = failure == nil
        return WatchDetailReply(detail: detail, failure: failure)
    }

    /// Loads the page of messages before `beforeStepIndex`. iPhone's own timeline is left as it is.
    public func watchEarlierHistory(for cascadeId: String, beforeStepIndex: Int) async -> WatchDetailReply {
        guard beforeStepIndex > 0,
              let summary = summaryForWatch(cascadeId),
              var detail = WatchCompanionProjector.projectSessionDetail(cascadeId: summary.cascadeId, from: self) else {
            return WatchDetailReply(detail: nil, failure: .temporary)
        }
        if let blocked = await prepareWatchRead(of: summary) {
            return WatchDetailReply(detail: nil, failure: blocked)
        }
        do {
            let page = try await watchHistoryPage(for: summary.cascadeId, before: beforeStepIndex)
            detail.recentMessages = page.messages
            detail.historyWindow = page.window
            detail.artifactSummary = nil
            detail.changes = nil
            detail.pendingApproval = nil
            return WatchDetailReply(detail: WatchConnectivityCodec.compactSessionDetailForWire(detail), failure: nil)
        } catch {
            recordConnectionDiagnostic(code: "watch-history", detail: "error=\(DrawerRefreshJournal.failure(error))")
            return WatchDetailReply(detail: nil, failure: WatchDetailFailure(error))
        }
    }

    /// The open conversation, sent along with a Watch refresh. `nil` when the Watch already has it,
    /// or when it does not fit; the Watch then asks for it separately.
    public func refreshedWatchDetail(
        for cascadeId: String?,
        knownStamp: Int?,
        snapshotBytes: Int
    ) -> (detail: WatchSessionSnapshot, stamp: Int)? {
        guard let cascadeId, stepsByCascadeId[cascadeId]?.isEmpty == false else { return nil }
        let room = min(
            WatchConnectivityCodec.maxRefreshReplyBytes - snapshotBytes,
            WatchConnectivityCodec.maxRefreshDetailBytes
        )
        guard let whole = WatchCompanionProjector.projectSessionDetail(cascadeId: cascadeId, from: self, maxBytes: .max),
              let detail = WatchConnectivityCodec.trimmingOldestMessages(of: whole, toFit: room) else { return nil }
        let stamp = detail.hashValue
        return stamp == knownStamp ? nil : (detail, stamp)
    }

    /// Says why a Watch read cannot start, or gets the transport ready when iPhone is in the background.
    func prepareWatchRead(of summary: CascadeSummary) async -> WatchDetailFailure? {
        guard isDeviceNetworkReachable else { return .phoneOffline }
        guard hasPairedBackend else { return .temporary }
        guard isSummaryHostOnline(summary) else { return .hostOffline }
        if isNetworkingSuspended {
            await ensureBackgroundActionTransportReady(reason: "watch-detail")
        }
        return nil
    }

    func watchDelivery(for cascadeId: String, phoneOnline: Bool, hostName: String) -> WatchTranscriptProjector.Delivery {
        WatchTranscriptProjector.Delivery(
            failedSendText: lastFailedSendByCascadeId[cascadeId]?.message,
            isRetryingOutbox: retryingOutboxByCascadeId[cascadeId] != nil,
            queuedReason: phoneOnline ? "\(hostName) offline" : "No network"
        )
    }

    /// Walks back from `cursor` until a page is full, using steps already on iPhone first.
    /// Stops early when the time or request limit is reached; throws only if nothing was read.
    private func watchHistoryPage(for cascadeId: String, before cursor: Int) async throws -> WatchTranscriptPage {
        let generation = hostSwitchGeneration
        let clock = ContinuousClock()
        let deadline = clock.now + Self.watchHistoryTimeBudget
        var page = WatchTranscriptPage(
            messages: [],
            window: WatchHistoryWindow(startStepIndex: cursor, endStepIndexExclusive: cursor)
        )
        var fetches = 0
        while page.window.hasEarlier, page.messages.count < WatchTranscriptProjector.pageSize {
            let start = page.window.startStepIndex
            let missing = WatchTranscriptProjector.pageSize - page.messages.count
            if let local = WatchTranscriptProjector.page(
                in: stepsByCascadeId[cascadeId] ?? [], before: start, limit: missing
            ) {
                page = page.prepending(local)
                continue
            }
            guard fetches < Self.watchHistoryFetchLimit, fetches == 0 || clock.now < deadline else { break }
            fetches += 1
            let range = max(0, start - Self.watchHistoryFetchSize)..<start
            do {
                let steps = try await fetchWatchHistory(cascadeId: cascadeId, range: range)
                guard hostSwitchGeneration == generation else { throw CancellationError() }
                page = page.prepending(WatchTranscriptProjector.page(covering: range, with: steps, limit: missing))
            } catch {
                guard start < cursor, hostSwitchGeneration == generation else { throw error }
                break
            }
        }
        return page
    }

    private func fetchWatchHistory(cascadeId: String, range: Range<Int>) async throws -> [CascadeStep] {
        let summary = summaries.first { $0.cascadeId == cascadeId }
        let isCloud = resolveEffectiveCloudRuntime(for: cascadeId, summary: summary)
        let origin = isCloud
            ? summary?.originInstanceUuid
            : resolveLiveRelayTargetUuid(rawUuid: summary?.originInstanceUuid, hintHostName: summary?.originHostName)
        let steps: [CascadeStep]
        if let engine = kmpEngine {
            steps = try await engine.loadEarlierHistoryPage(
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
                instanceUuidOverride: origin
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

    /// Answers the request the Watch showed, named by `requestId`, and no other.
    public func resolveApprovalFromWatch(
        _ cascadeId: String,
        requestId: String?,
        allow: Bool,
        decision: InteractionDecision,
        settleDelay: Duration = .seconds(1)
    ) async -> WatchApprovalOutcome {
        guard let shown = ApprovalRequestReference(encoded: requestId) else { return .notSent }
        let cid = summaryForWatch(cascadeId)?.cascadeId ?? cascadeId
        return await answerFromWatch(shown, in: cid, settleDelay: settleDelay) {
            await self.resolveShownApproval(
                cid,
                requestId: requestId,
                allow: allow,
                biometricVerified: allow,
                decisionOverride: decision
            )
        }
    }

    /// Answers the question the Watch showed, named by `requestId`, and no other: with the exact words of one
    /// of its options, or with `ownWords`. Several questions, or several answers, are for the iPhone.
    public func answerQuestionFromWatch(
        _ cascadeId: String,
        requestId: String?,
        answers: [String],
        ownWords: String?,
        settleDelay: Duration = .seconds(1)
    ) async -> WatchApprovalOutcome {
        guard let shown = ApprovalRequestReference(encoded: requestId) else { return .notSent }
        let words = ownWords?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        guard answers.count == 1 || (answers.isEmpty && !words.isEmpty) else { return .notSent }
        let cid = summaryForWatch(cascadeId)?.cascadeId ?? cascadeId
        // Without a copy here the request is read from the computer, which names it by its words.
        if let asked = waitingStep(forCascadeId: cid, requestId: requestId)?.effectiveRequestedInteraction {
            guard let question = asked.askQuestion, question.questionCount == 1,
                  answers.isEmpty || !question.isMultiSelect && question.options.contains(answers[0]) else {
                return .notSent
            }
        }
        return await answerFromWatch(shown, in: cid, settleDelay: settleDelay) {
            await self.resolveShownApproval(
                cid,
                requestId: requestId,
                allow: true,
                decisionOverride: .answerQuestion(selectedOptions: answers, customWriteIn: answers.isEmpty ? words : nil)
            )
        }
    }

    /// Opens on the iPhone what was tapped on the Watch. A file needs the list of this conversation first; one
    /// that isn't in it leaves the conversation open.
    public func openFromWatch(_ cascadeId: String, target: WatchPhoneHandoffTarget, path: String?) {
        let cid = summaryForWatch(cascadeId)?.cascadeId ?? cascadeId
        selectCascade(cid)
        switch target {
        case .chat: activeRoute = .cascadeChat(cid)
        case .changes: activeRoute = .turnDiffReview
        case .artifact:
            guard let path, !path.isEmpty else {
                activeRoute = .planReview
                return
            }
            activeRoute = .cascadeChat(cid)
            Task {
                if !activeArtifacts.contains(where: { $0.artifactPath == path }) {
                    await loadLiveArtifactsAndDiffs(for: cid)
                }
                showFileFromWatch(path, in: cid)
            }
        }
    }

    func showFileFromWatch(_ path: String, in cid: String) {
        guard activeCascadeId == cid, activeRoute == .cascadeChat(cid) else { return }
        guard let file = activeArtifacts.first(where: { $0.artifactPath == path }) else {
            recordConnectionDiagnostic(code: "watch-open", detail: "file not in the list")
            return
        }
        selectedArtifactPath = file.artifactPath
        if file.kind == .implementationPlan, file.requestFeedback {
            activeRoute = .planReview
        } else {
            presentedSheet = .richArtifactViewer(artifactPath: file.artifactPath)
        }
    }

    /// Goes ahead with a plan. The Watch showed the plan and not the request behind it, so this answers a
    /// request for a review and never allows an action.
    public func proceedPlanFromWatch(
        _ cascadeId: String,
        preferredStepIndex: Int?,
        settleDelay: Duration = .seconds(1)
    ) async -> WatchApprovalOutcome {
        let cid = summaryForWatch(cascadeId)?.cascadeId ?? cascadeId
        guard let step = waitingStep(forCascadeId: cid, preferredStepIndex: preferredStepIndex) else { return .notSent }
        return await answerFromWatch(ApprovalRequestReference(step: step), in: cid, settleDelay: settleDelay) {
            // Looked up again: an action may have taken its place while an earlier press was read back.
            guard self.waitingStep(forCascadeId: cid, preferredStepIndex: preferredStepIndex)?.asksOnlyForReview == true else {
                return false
            }
            return await self.resolveWaitingApprovalForConversation(
                cid,
                allow: true,
                preferredStepIndex: preferredStepIndex,
                biometricVerified: true,
                decisionOverride: .allowWithFaceID
            )
        }
    }

    /// When an earlier press may already have landed, reads the result first, and only sends this press if
    /// its request is still waiting.
    private func answerFromWatch(
        _ request: ApprovalRequestReference,
        in cid: String,
        settleDelay: Duration,
        send: () async -> Bool
    ) async -> WatchApprovalOutcome {
        if let earlier = pendingApprovalChecks[cid]?.step {
            if let unread = await readBackApproval(in: cid) { return unread }
            // The earlier press may have been for another request; this one has not been answered then.
            if request.matches(earlier), !isStillWaiting(earlier, in: cid) { return .alreadySettled }
        }
        if await send() { return .resolved }
        guard let uncertain = pendingApprovalChecks[cid]?.step else { return .notSent }

        try? await Task.sleep(for: settleDelay)
        if let unread = await readBackApproval(in: cid) { return unread }
        return isStillWaiting(uncertain, in: cid) ? .notSent : .alreadySettled
    }

    /// Reads the result of an earlier press. Returns an outcome only while it is still unknown.
    private func readBackApproval(in cid: String) async -> WatchApprovalOutcome? {
        let error = await checkPendingApproval(cid, allowWhileSuspended: true)
        guard approvalNeedsCheck(cid) else { return nil }
        return error.map(WatchDetailFailure.init) == .signInRequired ? .signInRequired : .unconfirmed
    }

    /// Starts a task spoken on the Watch and returns its conversation id, or `nil` for a command
    /// that only makes sense on the iPhone screen.
    public func createTaskFromWatch(_ text: String, title: String) -> String? {
        guard SlashCommandItem.matchImmediateClientAction(for: text) == nil else { return nil }
        return keepingPhoneComposer {
            keepingPhoneConversation {
                createNewCascade(title: title, initialPrompt: text, keepingUnsentDraft: activeCascadeId)
                return activeCascadeId
            }
        }
    }

    /// Work on one conversation goes through the open one. Puts back the one the iPhone was showing,
    /// together with its loading state and updates.
    private func keepingPhoneConversation<Result>(_ work: () -> Result) -> Result {
        let openCascadeId = activeCascadeId
        let route = activeRoute
        let errorText = stepLoadErrorText
        let isLoading = isLoadingSteps
        let isSyncing = isSyncingLatestSteps
        let isPinnedToBottom = isAutoScrollPinnedToBottom
        let scrollNonce = userScrollToBottomNonce
        let wasUpdating = !openCascadeId.isEmpty && activeStepSyncCascadeId == openCascadeId
        let pollsUntilIdle = activeStepSyncPollsUntilIdle

        let result = work()

        activeCascadeId = openCascadeId
        activeRoute = route
        stepLoadErrorText = errorText
        isLoadingSteps = isLoading
        isSyncingLatestSteps = isSyncing
        isAutoScrollPinnedToBottom = isPinnedToBottom
        userScrollToBottomNonce = scrollNonce
        if wasUpdating, activeStepSyncCascadeId != openCascadeId {
            syncStepsForCascade(openCascadeId, pollUntilIdle: pollsUntilIdle)
        }
        return result
    }

    /// Sending goes through the iPhone composer. Hands it over empty and puts back what was there.
    private func keepingPhoneComposer<Result>(_ send: () -> Result) -> Result {
        let draft = composerDraftText
        let attachments = composerAttachments
        let workflow = composerWorkflowCommand
        let pendingDraft = pendingDraftConversation
        var result: Result?
        withSuppressedDraftPersistence {
            if pendingDraft != nil { pendingDraftConversation = nil }
            composerWorkflowCommand = nil
            composerAttachments = []
            result = send()
            composerDraftText = draft
            composerAttachments = attachments
            composerWorkflowCommand = workflow
            if pendingDraft != nil { pendingDraftConversation = pendingDraft }
        }
        return result!
    }

    /// iPhone may have just been woken and not know the conversation yet. Looks it up once.
    public func prepareReplyFromWatch(to cascadeId: String) async {
        guard summaryForWatch(cascadeId) == nil else { return }
        await refreshForWatchSync(focusCascadeId: cascadeId)
    }

    /// The conversation was opened on the Watch, which showed it up to `stepIndex`. A command can arrive late: what came
    /// after that step has not been read.
    @discardableResult
    public func markReadFromWatch(_ cascadeId: String, upToStep stepIndex: Int?) async -> Bool {
        await prepareReplyFromWatch(to: cascadeId)
        guard let summary = summaryForWatch(cascadeId) else { return false }
        let phase = AntigravityActivityAttributes.Phase(of: summary)
        guard phase == .unread || phase == .failed,
              max(summary.currentStepIndex, summary.totalSteps) <= stepIndex ?? .max else { return false }
        return await markRead(summary.cascadeId)
    }

    /// The Watch may still hold the temporary id a new conversation had before the server named it.
    public func currentCascadeId(for cascadeId: String) -> String {
        migratedCascadeIdByDraftId[cascadeId] ?? cascadeId
    }

    /// Waits until every message being sent now has reached the computer, failed or been queued.
    public func finishPendingSends() async {
        for send in inFlightSendTailByChainKey.values.map(\.task) { await send.value }
    }

    private func summaryForWatch(_ cascadeId: String) -> CascadeSummary? {
        let current = currentCascadeId(for: cascadeId)
        return summaries.first(where: { $0.cascadeId == current })
            ?? summaries.first(where: { AntigravityCloudDetector.matchesCascadeIdentifier($0.cascadeId, current) })
    }

    private func isStillWaiting(_ step: CascadeStep, in cid: String) -> Bool {
        waitingStep(forCascadeId: cid, requestId: ApprovalRequestReference(step: step).encoded) != nil
    }

    /// Reads back approvals whose result is unknown, at most two per Watch refresh.
    func settleApprovalsForWatchSync(focusCascadeId: String?) async {
        let ids = pendingApprovalChecks.keys.sorted { lhs, rhs in
            if (lhs == focusCascadeId) != (rhs == focusCascadeId) { return lhs == focusCascadeId }
            return lhs < rhs
        }
        for cid in ids.prefix(2) {
            await checkPendingApproval(cid, allowWhileSuspended: true)
        }
    }

    /// Sends a Watch reply without touching the conversation, draft or attachments open on iPhone.
    /// Returns `false` when nothing was sent or queued.
    public func sendReplyFromWatch(_ text: String, to cascadeId: String, messageId: String) -> Bool {
        let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty,
              let cascadeId = summaryForWatch(cascadeId)?.cascadeId,
              SlashCommandItem.matchImmediateClientAction(for: trimmed) == nil else {
            return false
        }
        let clientMessageId = "watch-\(messageId)"
        // Delivered twice, live and queued: the first one is already on its way.
        if inFlightClientMessageIds.contains(clientMessageId) { return true }
        let isOpenOnPhone = activeCascadeId == cascadeId
        let send = {
            self.activeCascadeId = cascadeId
            self.composerDraftText = trimmed
            // iPhone only empties its follow-up queue for the open conversation while the app is in
            // front, so a reply that would wait there is sent to the running agent instead.
            let queueWouldStall = !isOpenOnPhone || self.isNetworkingSuspended
            return self.sendCurrentDraft(
                deliveryStrategyOverride: queueWouldStall && self.isMidTurnStreamingForComposer ? .nextInvocation : nil,
                clientMessageIdOverride: clientMessageId
            )
        }
        return keepingPhoneComposer {
            isOpenOnPhone ? send() : keepingPhoneConversation(send)
        }
    }
}
