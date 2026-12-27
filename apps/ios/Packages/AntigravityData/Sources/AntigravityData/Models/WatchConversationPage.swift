import Foundation

/// A tap on one of the choices of a question.
public struct WatchQuestionAnswer: Sendable, Equatable, Hashable {
    public var question: WatchQuestion
    public var option: WatchQuestionOption
    /// The iPhone named this question as answered. Until then the answer is only on its way.
    public var isAnswered: Bool

    public init(question: WatchQuestion, option: WatchQuestionOption, isAnswered: Bool = false) {
        self.question = question
        self.option = option
        self.isAnswered = isAnswered
    }
}

/// A conversation on the Watch from top to bottom: what is said where. How it looks is for the views.
public struct WatchConversationPage: Sendable, Equatable {
    /// The line over a reply: what it did, or what it waits for.
    public enum Head: Sendable, Equatable {
        case work(WatchWorkLine)
        case need(WatchNeed)
        /// The Watch can't reach the agent. What is here stays readable.
        case cut(WatchLinkState)
    }

    public enum Content: Sendable, Equatable {
        case own(WatchChatBubbleItem)
        case reply(WatchChatBubbleItem, head: Head?)
        /// A line without a reply under it.
        case line(Head, text: String?)
        /// Only the computer takes the answer.
        case onComputer(WatchNeed)
        /// The turn ended with an error, in its words. `retry` is what to say to go on.
        case problem(String, retry: String)
        case question(WatchQuestion, sending: WatchQuestionOption?)
        case answered(WatchQuestionAnswer)
    }

    public struct Item: Sendable, Equatable, Identifiable {
        public var id: String
        public var content: Content

    }

    /// A stretch of work ends with its reply, and the next one begins a little lower.
    public func beginsTurn(at index: Int) -> Bool {
        guard index > 0, index < items.count, case .reply = items[index - 1].content else { return false }
        switch items[index].content {
        case .own(let message): return !message.isOnItsWay
        // What was allowed or denied belongs to the same stretch.
        case .reply(_, head: .work(let work)?): return work.ask == nil
        default: return true
        }
    }

    /// What it does right now.
    public enum Live: Sendable, Equatable {
        case step(String)
        case working
        case sending
    }

    /// The control beside Back.
    public enum Control: Sendable, Equatable {
        case reply
        case review(WatchPendingApproval)
        case answer(requestId: String)
        /// More than the Watch can ask for.
        case onIPhone
        /// No way to answer from here now.
        case cut
    }

    public var items: [Item] = []
    /// Under the latest reply, once the work is done.
    public var files: WatchFileList?
    /// 3 of 5 done, over the live line.
    public var progress: WatchPlanProgress?
    public var live: Live?
    public var control: Control = .reply
    /// Where to start reading. `nil` opens at the end.
    public var openingId: String?
    /// The first message that hasn't been sent. The files belong to the reply before it.
    public var firstWaitingId: String?
}

public extension WatchConversationPage {
    init(
        session: WatchSessionSnapshot,
        messages: [WatchChatBubbleItem],
        link: WatchLinkState,
        answer: WatchQuestionAnswer? = nil
    ) {
        let answered = answer.flatMap { Self.isStillNews($0, among: messages) ? $0 : nil }
        // The iPhone may say that the question is gone before it says that the answer arrived. Until then nobody knows.
        let asksSomething = session.question != nil || session.pendingApproval != nil
        let unconfirmed = answer.flatMap { $0.isAnswered || asksSomething ? nil : $0.question }
        let isWaiting = (session.status == .waitingApproval || unconfirmed != nil) && answered == nil
        let isRunning = (session.status == .running && unconfirmed == nil) || answered != nil
        let question = isWaiting ? session.question ?? unconfirmed : nil
        let need = isWaiting ? session.need ?? session.pendingApproval.map { _ in WatchNeed(kind: .approval) } : nil

        items = messages.map(Self.item)
        // What is still on its way from the Watch stays below everything the conversation says.
        let end = messages.lastIndex { !$0.isOnItsWay }.map { $0 + 1 } ?? 0
        firstWaitingId = end < messages.count ? messages[end].id : nil
        let isReplyLast = end > 0 && !messages[end - 1].isUser

        var ending: [Item] = []
        if question == nil, let head = Self.status(link: link, need: need) {
            if isReplyLast, case .reply(let message, _) = items[end - 1].content {
                items[end - 1].content = .reply(message, head: head)
            } else {
                let words = link.isOk && need?.kind == .approval ? session.pendingApproval?.detailSummary : nil
                ending.append(Item(id: ItemID.status, content: .line(head, text: words)))
            }
        } else if !isWaiting, !isRunning, let work = session.trailingWork {
            ending += Self.lastWork(work, after: messages)
        }
        if let question {
            ending.append(Item(id: ItemID.question, content: .question(question, sending: answer?.sending(question))))
        } else if let need, need.kind == .onComputer {
            ending.append(Item(id: ItemID.computer, content: .onComputer(need)))
        } else if let need, need.kind == .question, link.isOk {
            ending.append(Item(id: ItemID.status, content: .line(.need(need), text: nil)))
        }
        if let answered { ending.append(Item(id: ItemID.question, content: .answered(answered))) }
        items.insert(contentsOf: ending, at: end)

        if isRunning, link.isOk, messages.last?.isOnItsWay != true {
            live = Self.live(session, last: messages.last, isAnswered: answered != nil)
            if live != .sending, answered == nil { progress = session.plan ?? session.trailingWork?.plan }
        }
        if !isRunning, question == nil, isReplyLast { files = session.shownFiles }
        control = Self.control(session, question: question, need: need, link: link)
        openingId = Self.opening(ending, last: messages.last)
    }

    private enum ItemID {
        static let status = "status"
        static let question = "question"
        static let computer = "computer"
        static let work = "work"
        static let problem = "problem"
    }

    /// On what it asks, else on the latest turn, its work first.
    private static func opening(_ ending: [Item], last: WatchChatBubbleItem?) -> String? {
        let asks = ending.first { ![ItemID.work, ItemID.problem].contains($0.id) }
        if let asks { return asks.id }
        if let last, !last.isUser { return last.id }
        // What wasn't sent is at the very end, and is what the row on Home spoke of.
        if last?.isWaitingToBeSent == true { return nil }
        return ending.first?.id
    }

    /// Work that ended without a reply: stopped, or failed.
    private static func lastWork(_ work: WatchWorkLine, after messages: [WatchChatBubbleItem]) -> [Item] {
        var items: [Item] = []
        if work.problem == nil || work.seconds != nil || work.lastStep != nil {
            items.append(Item(id: ItemID.work, content: .line(.work(work), text: nil)))
        }
        if let problem = work.problem {
            items.append(Item(id: ItemID.problem, content: .problem(problem, retry: retryWords(after: work, in: messages))))
        }
        return items
    }

    /// The same as Retry on the iPhone: the message again, unless the agent had already begun with it.
    private static func retryWords(after work: WatchWorkLine, in messages: [WatchChatBubbleItem]) -> String {
        guard work.lastStep == nil, let last = messages.last(where: { !$0.isOnItsWay }), last.isUser, !last.isTruncated,
              !last.text.isEmpty else { return "Continue" }
        return last.text
    }

    private static func item(_ message: WatchChatBubbleItem) -> Item {
        Item(id: message.id, content: message.isUser ? .own(message) : .reply(message, head: message.work.map(Head.work)))
    }

    /// The first line of the page. A question and what only the computer answers have a place of their own.
    private static func status(link: WatchLinkState, need: WatchNeed?) -> Head? {
        guard link.isOk else { return .cut(link) }
        switch need?.kind {
        case .approval, .plan, .subagents, .unnamed: return need.map(Head.need)
        case .question, .onComputer, nil: return nil
        }
    }

    /// An answer is shown until the agent has said something after it.
    private static func isStillNews(_ answer: WatchQuestionAnswer, among messages: [WatchChatBubbleItem]) -> Bool {
        answer.isAnswered && !messages.contains { ($0.stepIndex ?? -1) > answer.question.stepIndex }
    }

    private static func live(_ session: WatchSessionSnapshot, last: WatchChatBubbleItem?, isAnswered: Bool) -> Live {
        if isAnswered { return .working }
        // Shown before the iPhone has it.
        if let last, last.isUser, last.stepIndex == nil, last.deliveryState == nil { return .sending }
        return session.liveStep.map { .step($0.text) } ?? .working
    }

    private static func control(
        _ session: WatchSessionSnapshot,
        question: WatchQuestion?,
        need: WatchNeed?,
        link: WatchLinkState
    ) -> Control {
        if let question {
            guard link.isOk else { return .cut }
            return question.isAnsweredOnWatch ? .answer(requestId: question.requestId) : .onIPhone
        }
        guard let approval = session.pendingApproval, need != nil, need?.kind != .onComputer else { return .reply }
        return .review(approval)
    }
}

private extension WatchQuestionAnswer {
    func sending(_ question: WatchQuestion) -> WatchQuestionOption? {
        !isAnswered && self.question.requestId == question.requestId ? option : nil
    }
}

public extension WatchChatBubbleItem {
    /// Said on the Watch or on the iPhone, and not yet in the conversation.
    var isOnItsWay: Bool { isUser && (commandId != nil || isWaitingToBeSent) }

    /// The iPhone has it, and the computer doesn't.
    var isWaitingToBeSent: Bool { isUser && (deliveryState == .queued || deliveryState == .failed) }
}

public extension WatchSessionSnapshot {
    /// The files, or from an older iPhone what it sent of them.
    var shownFiles: WatchFileList? {
        if let files { return files.cards.isEmpty && files.failure == nil ? nil : files }
        var cards: [WatchFileCard] = []
        if let artifactSummary {
            let role: WatchFileRole = artifactSummary.primaryAction == .proceed ? .plan : .walkthrough
            cards.append(WatchFileCard(path: "", name: artifactSummary.title, kind: .markdown, role: role))
        }
        if let changes, changes.totalFiles > 0 {
            cards.append(WatchFileCard(
                path: "", name: "", kind: .changes, fileCount: changes.totalFiles,
                additions: changes.totalAdditions, deletions: changes.totalDeletions
            ))
        }
        return cards.isEmpty ? nil : WatchFileList(cards: cards)
    }

    /// A row of the list says little. What an open conversation has already loaded stays until it is loaded again.
    func keepingDetails(of loaded: WatchSessionSnapshot) -> WatchSessionSnapshot {
        guard !hasHydratedDetails, loaded.hasHydratedDetails else { return self }
        var next = self
        next.recentMessages = loaded.recentMessages
        next.artifactSummary = loaded.artifactSummary
        next.changes = loaded.changes
        next.files = files ?? loaded.files
        next.trailingWork = trailingWork ?? loaded.trailingWork
        if status == .running { next.liveStep = liveStep ?? loaded.liveStep }
        if status == .waitingApproval, need?.kind == .question { next.question = question ?? loaded.question }
        return next
    }
}
