import Foundation

/// The stretch of steps a page of Watch messages was read from. Steps without a message, such as
/// tool calls, count too, so the Watch knows exactly where to continue.
public struct WatchHistoryWindow: Codable, Sendable, Equatable, Hashable {
    public var startStepIndex: Int
    public var endStepIndexExclusive: Int

    public init(startStepIndex: Int, endStepIndexExclusive: Int) {
        self.startStepIndex = startStepIndex
        self.endStepIndexExclusive = endStepIndexExclusive
    }

    public var hasEarlier: Bool { startStepIndex > 0 }
}

/// Messages the Watch keeps while a conversation is open. The latest page is refreshed in place
/// and earlier pages are added on top, so there is no limit on how far back it can go.
public struct WatchTranscript: Sendable, Equatable {
    /// Which end the last update touched. The screen holds the line being read against the other end.
    public enum Change: Sendable, Equatable {
        case latest
        case earlier
    }

    private struct Echo: Sendable, Equatable {
        let bubble: WatchChatBubbleItem
        let sentAt: Date
        /// Only a message at or after this step can be the confirmed copy.
        let afterStepIndex: Int
    }

    /// How long a sent message is shown before iPhone reports it.
    private static let echoLifetime: TimeInterval = 60

    public private(set) var messages: [WatchChatBubbleItem] = []
    public private(set) var lastChange: Change = .latest
    private var window: WatchHistoryWindow?
    /// The latest page when it does not connect to what is loaded, so steps in between are missing.
    private var newerPage: WatchSessionSnapshot?
    private var echoes: [Echo] = []

    public init() {}

    /// The conversation moved on so far that the latest page cannot be added to what is being read.
    public var hasNewerPage: Bool { newerPage != nil }

    /// Ask for messages before this step. `nil` once the first message is loaded.
    public var earlierCursor: Int? {
        guard let window, window.hasEarlier else { return nil }
        return window.startStepIndex
    }

    /// Takes in the latest page. One that does not connect is held until `movingToLatest()`.
    public func applyingLatest(_ detail: WatchSessionSnapshot) -> WatchTranscript {
        var next = self
        next.lastChange = .latest
        next.newerPage = nil
        if let old = window, !messages.isEmpty {
            // Without a range this is only a preview, for example after a failed load.
            guard let new = detail.historyWindow else { return self }
            guard new.startStepIndex <= old.endStepIndexExclusive else {
                next.newerPage = detail
                return next
            }
        }
        next.window = detail.historyWindow
        next.messages = detail.recentMessages
        if let old = window, let new = detail.historyWindow, new.startStepIndex >= old.startStepIndex,
           new.startStepIndex <= old.endStepIndexExclusive {
            var latest = detail.recentMessages
            // This page may begin in the middle of the work before its first message. What is here has all of it.
            if new.startStepIndex > old.startStepIndex, let first = latest.first,
               let work = messages.first(where: { $0.id == first.id })?.work {
                latest[0].work = work
            }
            next.messages = messages.filter { ($0.stepIndex ?? .max) < new.startStepIndex } + latest
            next.window?.startStepIndex = old.startStepIndex
        }
        next.echoes = echoes.filter { echo in !next.messages.contains { Self.confirms($0, echo) } }
        return next
    }

    /// Leaves the older messages for the latest page, when one is held.
    public func movingToLatest() -> WatchTranscript {
        guard let newerPage else { return self }
        var latest = WatchTranscript()
        latest.echoes = echoes
        return latest.applyingLatest(newerPage)
    }

    /// Adds a page on top. A reply for a place the transcript has since moved from is ignored.
    public func applyingEarlier(_ page: WatchSessionSnapshot, requestedBefore cursor: Int) -> WatchTranscript {
        guard let window, window.startStepIndex == cursor,
              let pageWindow = page.historyWindow, pageWindow.startStepIndex < cursor else {
            return self
        }
        var next = self
        if !page.recentMessages.isEmpty { next.lastChange = .earlier }
        next.messages = page.recentMessages + messages
        // The two pages may have cut one stretch of work in half.
        let seam = page.recentMessages.count
        if let work = page.trailingWork, next.messages.indices.contains(seam) {
            next.messages[seam].work = next.messages[seam].work.map(work.joined(with:)) ?? work
        }
        next.window?.startStepIndex = pageWindow.startStepIndex
        return next
    }

    /// Shows a message sent from the Watch until iPhone reports it back.
    public func appendingEcho(_ bubble: WatchChatBubbleItem, at date: Date) -> WatchTranscript {
        var next = self
        next.lastChange = .latest
        next.echoes.append(Echo(bubble: bubble, sentAt: date, afterStepIndex: window?.endStepIndexExclusive ?? 0))
        return next
    }

    public func removingEcho(id: String) -> WatchTranscript {
        var next = self
        next.echoes.removeAll { $0.bubble.id == id }
        return next
    }

    /// `preview` holds the last few messages from the list, which can be newer than the last page.
    public func displayMessages(preview: [WatchChatBubbleItem], now: Date = Date()) -> [WatchChatBubbleItem] {
        guard let window, !messages.isEmpty else { return preview.isEmpty ? messages : preview }
        // Showing newer messages right below would hide that some in between are missing.
        guard !hasNewerPage else { return messages }
        let newer = preview.filter { ($0.stepIndex ?? -1) >= window.endStepIndexExclusive }
        // What waits to be sent has no place yet, so it stays last until the conversation says it.
        let known = messages.filter { !$0.isWaitingToBeSent }
        var waiting = messages.filter(\.isWaitingToBeSent)
        waiting += preview.filter { mine in mine.isWaitingToBeSent && !waiting.contains { $0.id == mine.id } }
        waiting.removeAll { mine in newer.contains { $0.isUser && $0.text == mine.text } }
        let shown = known + newer + waiting
        let pending = echoes.filter { echo in
            now.timeIntervalSince(echo.sentAt) < Self.echoLifetime && !shown.contains { Self.confirms($0, echo) }
        }
        return shown + pending.map(\.bubble)
    }

    private static func confirms(_ message: WatchChatBubbleItem, _ echo: Echo) -> Bool {
        // The iPhone has taken it, also when the computer has to wait for it.
        let isNew = message.isWaitingToBeSent || (message.stepIndex ?? -1) >= echo.afterStepIndex
        guard message.isUser, isNew else { return false }
        let sent = echo.bubble.text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard message.isTruncated else { return message.text == sent }
        return sent.hasPrefix(message.text.dropLast())
    }
}
