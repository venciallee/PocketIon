import Foundation

struct WatchTranscriptPage: Sendable, Equatable {
    var messages: [WatchChatBubbleItem] = []
    var window: WatchHistoryWindow
    /// Work after the last message of the page.
    var trailingWork: WatchWorkLine?
    var liveStep: WatchStepLine?
}

/// Turns conversation steps into what the Watch shows: messages, and two lines for the work between them.
///
/// The iPhone's own items decide what is a message and what is work (`CascadeDisplayItem`, `TurnFoldPolicy`), so a
/// short remark that folds into the work there folds here too. Work never counts as a message of a page.
struct WatchTranscriptProjector {
    static let pageSize = 10
    static let maxMessageCharacters = 800

    /// How much of a message to send. List rows carry a short preview; an open chat gets the text.
    struct TextLimit {
        let user: Int
        let reply: Int

        static let preview = TextLimit(user: 140, reply: 180)
        static let chat = TextLimit(user: maxMessageCharacters, reply: maxMessageCharacters)
    }

    /// iPhone's outbox state, used to mark messages that have not reached the computer.
    struct Delivery {
        var failedSendText: String?
        var isRetryingOutbox = false
        var queuedReason = "No network"
        var followUpMessages: [QueuedMessageItem] = []
        var followUpQueuedReason = "after this turn"
    }

    var delivery = Delivery()
    var voice = WatchStepVoice()
    /// The last turn runs or waits for the person. Its remarks stay where they are.
    var isLastTurnOpen = false
    /// The agent works right now.
    var isWorking = false

    // MARK: - Pages

    /// The page that ends at `before`, or at the end, from steps without a gap.
    /// Returns `nil` when the step right before the cursor is not here.
    func page(in steps: [CascadeStep], before: Int?, limit: Int = pageSize) -> WatchTranscriptPage? {
        let (sent, waiting) = separatingWaiting(steps)
        let ordered = CascadeStep.canonicalizeSteps(sent)
        guard let end = before ?? ordered.last.map({ $0.stepIndex + 1 }) else { return nil }
        let run = Self.run(in: ordered, before: end)
        guard let start = run.first?.stepIndex else { return nil }
        var page = page(
            of: run, covering: start..<end, isLatest: before == nil,
            isFollowedByReply: Self.isReplyNext(in: ordered, from: end), limit: limit
        )
        if before == nil {
            page.messages += waitingMessages(waiting, limit: TextLimit.chat.user)
                + followUpBubbles(sent: ordered, limit: TextLimit.chat.user)
        }
        return page
    }

    // MARK: - What has not reached the computer

    /// Takes out what still waits to be sent. The iPhone numbers such a message after what it has of the conversation, and
    /// that can be nothing at all, so the number says nothing about its place: it is the last thing said.
    private func separatingWaiting(_ steps: [CascadeStep]) -> (sent: [CascadeStep], waiting: [CascadeStep]) {
        let failed = failedStep(in: steps)
        var sent: [CascadeStep] = []
        var waiting: [CascadeStep] = []
        for step in steps {
            let isWaiting = step.type == .userInput && (step.isQueuedInOutbox
                || (delivery.isRetryingOutbox && step.status == .pending) || step == failed)
            if isWaiting { waiting.append(step) } else { sent.append(step) }
        }
        guard !waiting.isEmpty else { return (steps, []) }
        // The copy the computer sent back is here before the iPhone takes its own away.
        waiting.removeAll { mine in
            guard mine != failed, let words = Self.trimmed(mine.userInput) else { return false }
            return sent.contains {
                $0.type == .userInput && $0.createdAt >= mine.createdAt && Self.trimmed($0.userInput) == words
            }
        }
        return (sent, waiting.sorted { $0.createdAt < $1.createdAt })
    }

    /// Only its words are known. The same words may have been said before, and those did arrive.
    private func failedStep(in steps: [CascadeStep]) -> CascadeStep? {
        guard let words = Self.trimmed(delivery.failedSendText) else { return nil }
        return steps.reversed().filter { $0.type == .userInput && Self.trimmed($0.userInput) == words }
            .max { $0.createdAt < $1.createdAt }
    }

    /// Without a place in the conversation: a page that comes later replaces them.
    private func waitingMessages(_ steps: [CascadeStep], limit: Int) -> [WatchChatBubbleItem] {
        steps.compactMap { step in
            guard var message = ownMessage(step, limit: limit) else { return nil }
            message.id = "waiting-\(step.stepIndex)"
            message.stepIndex = nil
            let isFailed = Self.trimmed(delivery.failedSendText) == Self.trimmed(step.userInput)
            message.deliveryState = isFailed ? .failed : .queued
            message.queuedReason = isFailed ? nil : delivery.queuedReason
            message.queuedAt = step.createdAt
            return message
        }
    }

    /// Mid-turn follow-up messages waiting on iPhone/server for the active turn to finish.
    private func followUpBubbles(sent: [CascadeStep], limit: Int) -> [WatchChatBubbleItem] {
        guard !delivery.followUpMessages.isEmpty else { return [] }
        let ordered = delivery.followUpMessages.sorted { lhs, rhs in
            if lhs.slotOrder != rhs.slotOrder { return lhs.slotOrder < rhs.slotOrder }
            return lhs.createdAt < rhs.createdAt
        }
        return ordered.compactMap { item in
            let trimmedText = Self.trimmed(item.text)
            guard trimmedText != nil || !item.attachments.isEmpty else { return nil }
            let clientId = Self.trimmed(item.clientMessageId)
            let alreadyInSent = sent.contains { step in
                guard step.type == .userInput else { return false }
                if let clientId, Self.trimmed(step.clientMessageId) == clientId { return true }
                if let trimmedText, step.createdAt >= item.createdAt, Self.trimmed(step.userInput) == trimmedText {
                    return true
                }
                return false
            }
            guard !alreadyInSent else { return nil }
            let text = trimmedText ?? PersistedFailedSendRecord.filesOnlyPrompt(item.attachments)
            let isCut = text.count > limit
            let isLong = text.count > Self.shortReply || text.contains("\n")
            return WatchChatBubbleItem(
                id: "followup-\(item.id)",
                isUser: true,
                text: isCut ? String(text.prefix(limit)) + "…" : text,
                deliveryState: .queued,
                queuedReason: delivery.followUpQueuedReason,
                queuedAt: item.createdAt,
                isTruncated: isCut,
                wordCount: isLong ? Self.wordCount(of: text) : nil,
                lineCount: isLong ? text.split(separator: "\n", omittingEmptySubsequences: false).count : nil
            )
        }
    }

    /// Steps before `end` without a gap, oldest first.
    static func run(in ordered: [CascadeStep], before end: Int) -> ArraySlice<CascadeStep> {
        let last = ordered.lastIndex { $0.stepIndex < end } ?? -1
        guard last >= 0, ordered[last].stepIndex == end - 1 else { return [] }
        var first = last
        while first > 0, ordered[first - 1].stepIndex == ordered[first].stepIndex - 1 { first -= 1 }
        return ordered[first...last]
    }

    /// True when the turn goes on after `end` with something the agent says. False too when the iPhone doesn't
    /// have those steps: a remark shown once too often is better than one that is missing.
    static func isReplyNext(in ordered: [CascadeStep], from end: Int) -> Bool {
        var expected = end
        for step in ordered where step.stepIndex >= end {
            guard step.stepIndex == expected, step.type != .userInput else { return false }
            if step.type == .plannerResponse || step.type == .notifyUser,
               trimmed(step.plannerResponse?.response) != nil { return true }
            expected += 1
        }
        return false
    }

    /// The last `limit` messages of `steps`, which is everything there is in `range`.
    func page(
        of steps: some BidirectionalCollection<CascadeStep>,
        covering range: Range<Int>,
        isLatest: Bool,
        isFollowedByReply: Bool = false,
        limit: Int = pageSize
    ) -> WatchTranscriptPage {
        let recent = Self.lastTurns(limit + 1, of: steps)
        let start = recent.count < steps.count ? recent.first?.stepIndex ?? range.lowerBound : range.lowerBound
        var found = messages(in: recent, isLatest: isLatest, isFollowedByReply: isFollowedByReply, text: .chat)
        var window = WatchHistoryWindow(startStepIndex: start, endStepIndexExclusive: range.upperBound)
        if found.messages.count > limit {
            // The work before a message belongs to it, so the page begins right after the message before that.
            let cut = found.messages.count - limit
            if let previous = found.messages[cut - 1].stepIndex { window.startStepIndex = previous + 1 }
            found.messages.removeFirst(cut)
        }
        return WatchTranscriptPage(
            messages: found.messages,
            window: window,
            trailingWork: found.trailingWork,
            liveStep: found.liveStep
        )
    }

    /// Short last messages for a list row, shown until the open chat has its own page.
    func preview(of steps: [CascadeStep], count: Int) -> [WatchChatBubbleItem] {
        let (sent, waiting) = separatingWaiting(steps)
        let ordered = CascadeStep.canonicalizeSteps(sent)
        let recent = Self.lastTurns(count, of: ordered)
        let shown = (messages(in: recent, isLatest: true, text: .preview).messages
            + waitingMessages(waiting, limit: TextLimit.preview.user)
            + followUpBubbles(sent: ordered, limit: TextLimit.preview.user)).suffix(count)
        return shown.enumerated().map { index, message in
            var short = message
            short.rows = nil
            short.text = Self.withoutRows(message.text)
            // Only the last ones are on the screen while the page loads.
            if index < shown.count - 2 { short.work = nil }
            return short
        }
    }

    /// Enough turns for `count` messages: each has at least the one it begins with.
    private static func lastTurns(_ count: Int, of steps: some BidirectionalCollection<CascadeStep>) -> [CascadeStep] {
        var turns = 0
        var first = steps.endIndex
        while first > steps.startIndex, turns < count {
            first = steps.index(before: first)
            if steps[first].type == .userInput, trimmed(steps[first].userInput) != nil { turns += 1 }
        }
        return Array(steps[first...])
    }

    // MARK: - Messages and work

    private struct Found {
        var messages: [WatchChatBubbleItem] = []
        var trailingWork: WatchWorkLine?
        var liveStep: WatchStepLine?
    }

    private func messages(
        in steps: [CascadeStep],
        isLatest: Bool,
        isFollowedByReply: Bool = false,
        text limit: TextLimit
    ) -> Found {
        // An earlier page can end in the middle of a turn. A stand-in for the rest of it folds the remarks at its
        // end as they are folded in the whole turn.
        let follower = isLatest || !isFollowedByReply ? nil : steps.last.map(Self.follower(of:))
        let items = TurnFoldPolicy.fold(
            CascadeDisplayItem.buildDisplayItems(from: steps + [follower].compactMap { $0 }),
            isTrailingTurnActive: isLatest && isLastTurnOpen
        )
        var found = Found()
        var work = WatchWorkProjector(voice: voice)
        for item in items {
            switch item {
            case .evidenceGroup(_, let group, let metadata):
                work.add(group: group, metadata: metadata)
            case .single(let step) where step.stepIndex == follower?.stepIndex:
                found.trailingWork = work.line(endsInReply: false)
            case .single(let step):
                guard var message = bubble(for: step, limit: limit) else {
                    work.add(step)
                    continue
                }
                message.work = work.line(endsInReply: !message.isUser)
                found.messages.append(message)
                work = WatchWorkProjector(voice: voice)
            }
        }
        guard follower == nil else { return found }
        guard isLatest, isWorking else {
            found.trailingWork = work.line(endsInReply: false)
            return found
        }
        found.liveStep = work.liveStep(last: steps.last)
        found.trailingWork = work.planProgress().map { WatchWorkLine(plan: $0) }
        return found
    }

    private static func follower(of step: CascadeStep) -> CascadeStep {
        CascadeStep(
            cascadeId: step.cascadeId, stepIndex: step.stepIndex + 1, type: .plannerResponse, status: .done,
            plannerResponse: PlannerResponsePayload(response: "…")
        )
    }

    // MARK: - One message

    private func bubble(for step: CascadeStep, limit: TextLimit) -> WatchChatBubbleItem? {
        if step.type == .userInput { return ownMessage(step, limit: limit.user) }
        guard step.type == .plannerResponse || step.type == .notifyUser,
              let response = Self.trimmed(step.plannerResponse?.response) else { return nil }
        let reply = WatchReplyProjector.reply(from: response, maxCharacters: limit.reply)
        guard !reply.text.isEmpty else { return nil }
        return WatchChatBubbleItem(
            id: "a-\(step.stepIndex)",
            isUser: false,
            text: reply.text,
            stepIndex: step.stepIndex,
            isTruncated: reply.isTruncated,
            rows: reply.rows.isEmpty ? nil : reply.rows,
            wordCount: response.count > Self.shortReply ? Self.wordCount(of: response) : nil
        )
    }

    private func ownMessage(_ step: CascadeStep, limit: Int) -> WatchChatBubbleItem? {
        let sent = Self.sentAlong(step.attachedMedia)
        let raw = Self.trimmed(step.userInput)
        guard raw != nil || !sent.isEmpty else { return nil }
        let prompt = UserPromptCapsuleParser.parse(
            promptText: raw, attachedMentions: step.attachedMentions, userInputItems: step.userInputItems
        )
        let names = prompt.segments.compactMap(Self.name(in:))
        let text = names.isEmpty ? raw ?? "" : prompt.segments.map { Self.name(in: $0) ?? Self.words(in: $0) }.joined()
        let isCut = text.count > limit
        let isLong = text.count > Self.shortReply || text.contains("\n")
        return WatchChatBubbleItem(
            id: "u-\(step.stepIndex)",
            isUser: true,
            text: isCut ? String(text.prefix(limit)) + "…" : text,
            stepIndex: step.stepIndex,
            isTruncated: isCut,
            rows: sent.isEmpty ? nil : sent,
            names: names.isEmpty ? nil : names,
            wordCount: isLong ? Self.wordCount(of: text) : nil,
            lineCount: isLong ? text.split(separator: "\n", omittingEmptySubsequences: false).count : nil
        )
    }

    // MARK: - Words

    /// A message this short always shows whole, so nobody asks for its length.
    private static let shortReply = 120

    private static func trimmed(_ text: String?) -> String? {
        guard let text = text?.trimmingCharacters(in: .whitespacesAndNewlines), !text.isEmpty else { return nil }
        return text
    }

    static func withoutRows(_ text: String) -> String {
        guard text.contains(WatchReplyRow.placeholder) else { return text }
        return text.components(separatedBy: "\n\n").filter { $0 != WatchReplyRow.placeholder }.joined(separator: "\n\n")
    }

    /// /plan, @limiter.go, @ratelimit/
    private static func name(in segment: UserPromptInlineSegment) -> String? {
        guard case .capsule(let capsule) = segment else { return nil }
        let label = WatchNameFormatter.shortName(ofPath: capsule.label) ?? capsule.label
        switch capsule.kind {
        case .slashCommand, .skill: return label.hasPrefix("/") ? label : "/\(label)"
        case .folder: return "@\(label)" + (label.hasSuffix("/") ? "" : "/")
        default: return label.hasPrefix("@") ? label : "@\(label)"
        }
    }

    private static func words(in segment: UserPromptInlineSegment) -> String {
        if case .text(let words) = segment { return words }
        return ""
    }

    /// Pictures as one line, every file on its own.
    private static func sentAlong(_ media: [StepMediaAttachment]) -> [WatchReplyRow] {
        let pictures = media.filter(\.isImage)
        let picture = WatchFileCard(path: "", name: pictures.first?.label ?? "", kind: .image, fileCount: pictures.count)
        return (pictures.isEmpty ? [] : [WatchReplyRow(kind: .file, file: picture)])
            + media.filter { !$0.isImage }.map {
                WatchReplyRow(kind: .file, file: WatchFileProjector.card(path: $0.label, title: $0.label))
            }
    }

    /// Words, and characters where the language doesn't separate words.
    static func wordCount(of text: String) -> Int {
        var count = 0
        var isInWord = false
        for scalar in text.unicodeScalars {
            if scalar.properties.isIdeographic {
                count += 1
                isInWord = false
            } else if scalar.properties.isAlphabetic || scalar.properties.numericType != nil {
                if !isInWord { count += 1 }
                isInWord = true
            } else if scalar != "'" && scalar != "’" && scalar != "-" {
                isInWord = false
            }
        }
        return count
    }
}
