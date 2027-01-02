import AntigravityData
import Foundation

public enum WatchEarlierLoad: Equatable, Sendable {
    case loading
    case failed(WatchDetailFailure)
}

/// Messages of the conversation that is open: the latest page, earlier pages, and what was just sent.
extension WatchAppStore {
    private static let earlierRetryDelay: Duration = .seconds(2)
    private static let scrollCheckInterval: Duration = .milliseconds(50)
    private static let longestScrollWait: Duration = .seconds(4)

    var canReachPhone: Bool {
        isVerificationMode ? verifyLinkStateOverride != .phoneUnreachable : isPhoneReachable
    }

    public func hasEarlierMessages(for cascadeId: String) -> Bool {
        transcripts[cascadeId]?.earlierCursor != nil
    }

    /// Merges a loaded conversation into the list row and, while it is open, into its transcript.
    public func applyHydratedSessionDetail(_ detail: WatchSessionSnapshot, stamp: Int? = nil) {
        let cascadeId = detail.cascadeId
        if openCascadeIds.contains(cascadeId) {
            transcripts[cascadeId] = (transcripts[cascadeId] ?? WatchTranscript()).applyingLatest(detail)
            detailStamps[cascadeId] = stamp
        }
        if detail.hasHydratedDetails { detailFailureByCascadeId[cascadeId] = nil }
        guard let idx = snapshot.sessions.firstIndex(where: { $0.cascadeId == cascadeId }) else {
            if openCascadeIds.contains(cascadeId) { guestSessions[cascadeId] = detail }
            return
        }
        var row: WatchSessionSnapshot
        (readMarks, row) = readMarks.received(detail, from: Date())
        if row.recentMessages.isEmpty { row.recentMessages = snapshot.sessions[idx].recentMessages }
        snapshot.sessions[idx] = row
        if isSceneActive { markOpenConversationRead() }
        persistCachedSnapshot()
    }

    /// Opening it puts the dot out, here and on every other device. `isOpening`: also when it was called unread again
    /// after it was read.
    func markOpenConversationRead(isOpening: Bool = false) {
        guard let cascadeId = focusedCascadeId,
              let idx = snapshot.sessions.firstIndex(where: { $0.cascadeId == cascadeId }),
              snapshot.sessions[idx].hasUnread,
              [.done, .error].contains(snapshot.sessions[idx].status),
              isOpening || readMarks.isNews(snapshot.sessions[idx]) else { return }
        readMarks = readMarks.reading(snapshot.sessions[idx])
        snapshot.sessions[idx].hasUnread = false
        persistCachedSnapshot()
        sendWaitingReadMarks()
    }

    /// Right after launch the connection to iPhone is not up yet, so this is called again once it is.
    func sendWaitingReadMarks() {
        for (cascadeId, stepIndex) in readMarks.waiting
        where sendCommand(WatchRemoteCommand(kind: .markRead, cascadeId: cascadeId, stepIndex: stepIndex)) {
            readMarks = readMarks.sent(cascadeId, at: Date())
        }
    }

    /// Loads the page above the oldest message. Tries once more by itself, then waits for the user.
    public func loadEarlierMessages(for cascadeId: String, isRetry: Bool = false) {
        guard let cursor = transcripts[cascadeId]?.earlierCursor,
              earlierLoads[cascadeId] == nil || isRetry,
              earlierLoads[cascadeId] != .loading,
              canReachPhone else { return }
        let nextGen = (earlierLoadGenerationByCascadeId[cascadeId] ?? 0) &+ 1
        earlierLoadGenerationByCascadeId[cascadeId] = nextGen
        earlierLoads[cascadeId] = .loading
        Task { @MainActor [weak self] in
            guard let self else { return }
            var (ack, failure) = await self.fetchSessionDetail(cascadeId, before: cursor)
            if failure?.allowsAutomaticRetry == true,
               self.canReachPhone,
               self.earlierLoadGenerationByCascadeId[cascadeId] == nextGen {
                try? await Task.sleep(for: Self.earlierRetryDelay)
                guard self.canReachPhone,
                      self.earlierLoadGenerationByCascadeId[cascadeId] == nextGen,
                      self.earlierLoads[cascadeId] == .loading else { return }
                (ack, failure) = await self.fetchSessionDetail(cascadeId, before: cursor)
            }
            guard self.earlierLoadGenerationByCascadeId[cascadeId] == nextGen,
                  self.transcripts[cascadeId] != nil else { return }
            if let failure {
                self.earlierLoads[cascadeId] = self.canReachPhone ? .failed(failure) : nil
                return
            }
            await self.waitForScrollToStop()
            guard self.earlierLoadGenerationByCascadeId[cascadeId] == nextGen,
                  let transcript = self.transcripts[cascadeId] else { return }
            guard let page = ack.sessionDetail else {
                self.earlierLoads[cascadeId] = .failed(.temporary)
                return
            }
            let updated = transcript.applyingEarlier(page, requestedBefore: cursor)
            if updated.earlierCursor == transcript.earlierCursor {
                self.earlierLoads[cascadeId] = transcript.earlierCursor == cursor ? .failed(.temporary) : nil
                return
            }
            self.earlierLoads[cascadeId] = nil
            self.transcripts[cascadeId] = updated
        }
    }

    /// A scroll that is still moving ignores corrections to its position, so text added above it would
    /// push away what is being read.
    func waitForScrollToStop() async {
        let deadline = ContinuousClock.now + Self.longestScrollWait
        while isChatScrolling, ContinuousClock.now < deadline {
            guard (try? await Task.sleep(for: Self.scrollCheckInterval)) != nil else { return }
        }
    }

    func echoSentMessage(_ bubble: WatchChatBubbleItem, in cascadeId: String) {
        transcripts[cascadeId] = transcripts[cascadeId]?.movingToLatest().appendingEcho(bubble, at: Date())
    }

    /// Leaves the older messages being read when the conversation has moved on past them.
    func showLatestMessages(for cascadeId: String) {
        guard let transcript = transcripts[cascadeId], transcript.hasNewerPage else { return }
        earlierLoadGenerationByCascadeId[cascadeId] = (earlierLoadGenerationByCascadeId[cascadeId] ?? 0) &+ 1
        transcripts[cascadeId] = transcript.movingToLatest()
        earlierLoads[cascadeId] = nil
    }

    /// Conversations on the navigation path, including one behind its changes or walkthrough.
    var openCascadeIds: Set<String> {
        Set(navigationPath.compactMap { route in
            switch route {
            case .chat(let cid), .artifact(let cid), .changes(let cid): return cid
            case .devices: return nil
            }
        })
    }

    /// Lets go of what was read once the conversation is closed.
    func dropClosedTranscripts() {
        let open = openCascadeIds
        guard !transcripts.isEmpty || !earlierLoads.isEmpty || !guestSessions.isEmpty || !questionAnswers.isEmpty else { return }
        guestSessions = guestSessions.filter { open.contains($0.key) }
        questionAnswers = questionAnswers.filter { open.contains($0.key) }
        transcripts = transcripts.filter { open.contains($0.key) }
        earlierLoads = earlierLoads.filter { open.contains($0.key) }
        earlierLoadGenerationByCascadeId = earlierLoadGenerationByCascadeId.filter { open.contains($0.key) }
        detailStamps = detailStamps.filter { open.contains($0.key) }
    }

    func fetchSessionDetail(
        _ cascadeId: String,
        before cursor: Int? = nil
    ) async -> (WatchCommandAck, WatchDetailFailure?) {
        if isVerificationMode { return await verificationHistoryReply(before: cursor) }
        let ack = await sendLiveCommandWithReply(
            WatchRemoteCommand(kind: .fetchSessionDetail, cascadeId: cascadeId, beforeStepIndex: cursor),
            timeoutSeconds: 15
        )
        return (ack, ack.detailFailure ?? (ack.sessionDetail == nil ? .temporary : nil))
    }

    /// Why nothing came, and whether another try can help from here: Couldn’t load · Retry
    func loadFailureWords(_ failure: WatchDetailFailure?, in cascadeId: String) -> (reason: String, canRetry: Bool) {
        switch failure {
        case .signInRequired: return (PocketIonWords.signInOnIPhone(language), false)
        case .phoneOffline: return (PocketIonWords.iPhoneNoNetwork(language), true)
        case .hostOffline:
            let name = session(for: cascadeId)?.hostName ?? ""
            return (name.isEmpty ? PocketIonWords.couldntLoad(language) : PocketIonWords.whatOffline(name, language), true)
        case .temporary, nil: return (PocketIonWords.couldntLoad(language), true)
        }
    }

    // MARK: - Verification (`--watch-long-chat`, `--watch-long-chat-fails`, `--watch-quick-history`)

    func openVerificationLongChatIfRequested() {
        let arguments = CommandLine.arguments
        let fails = arguments.contains("--watch-long-chat-fails")
        guard fails || arguments.contains("--watch-long-chat") else { return }
        verificationEarlierFailures = fails ? 2 : 0
        applyHydratedSessionDetail(WatchVerificationFixtures.makeLongChatPage(before: nil))
    }

    private func verificationHistoryReply(before cursor: Int?) async -> (WatchCommandAck, WatchDetailFailure?) {
        if let sampleConversation { return await sampleReply(from: sampleConversation, before: cursor) }
        let isQuick = CommandLine.arguments.contains("--watch-quick-history")
        try? await Task.sleep(for: .milliseconds(isQuick ? 60 : 400))
        if verificationEarlierFailures > 0 {
            verificationEarlierFailures -= 1
            return (WatchCommandAck(accepted: false, detailFailure: .temporary), .temporary)
        }
        let page = WatchVerificationFixtures.makeLongChatPage(before: cursor)
        return (WatchCommandAck(accepted: true, sessionDetail: page), nil)
    }
}

// MARK: - Boards (`--watch-scene chat-history`)

extension WatchAppStore {
    private static let sampleDelay: Duration = .milliseconds(400)
    /// Long enough to see the page before.
    private static let sampleNewsDelay: Duration = .milliseconds(1500)
    private static let longestSample: Duration = .seconds(600)

    /// Rings turn in a recording of a board. Otherwise they stand still, so that a test finds a page at rest.
    static let showsSampleMotion = CommandLine.arguments.contains("--watch-moves")

    func openSampleConversation(_ cascadeId: String) {
        guard let name = Self.launchArgument("--watch-scene"),
              let sample = WatchVerificationFixtures.sampleConversation(named: name) else { return }
        sampleConversation = sample
        if let latest = sample.latest { applyHydratedSessionDetail(latest) }
        if let answered = sample.answered { questionAnswers[cascadeId] = answered }
        if sample.earlier == .fails { verificationEarlierFailures = 2 }
        if let news = sample.news {
            Task { [weak self] in
                try? await Task.sleep(for: Self.sampleNewsDelay)
                self?.applyHydratedSessionDetail(news)
            }
        }
    }

    private func sampleReply(
        from sample: WatchSampleConversation, before cursor: Int?
    ) async -> (WatchCommandAck, WatchDetailFailure?) {
        try? await Task.sleep(for: sample.earlier == .never && cursor != nil ? Self.longestSample : Self.sampleDelay)
        if verificationEarlierFailures > 0 {
            verificationEarlierFailures -= 1
            return (WatchCommandAck(accepted: false, detailFailure: .temporary), .temporary)
        }
        let page = sample.pages.first { $0.historyWindow?.endStepIndexExclusive == cursor }
        guard let page else { return (WatchCommandAck(accepted: false, detailFailure: sample.failure), sample.failure) }
        return (WatchCommandAck(accepted: true, sessionDetail: page), nil)
    }
}
