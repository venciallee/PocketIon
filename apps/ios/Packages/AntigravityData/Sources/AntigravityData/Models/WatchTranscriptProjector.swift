import Foundation

struct WatchTranscriptPage: Sendable, Equatable {
    var messages: [WatchChatBubbleItem]
    var window: WatchHistoryWindow

    func prepending(_ earlier: WatchTranscriptPage) -> WatchTranscriptPage {
        WatchTranscriptPage(
            messages: earlier.messages + messages,
            window: WatchHistoryWindow(
                startStepIndex: earlier.window.startStepIndex,
                endStepIndexExclusive: window.endStepIndexExclusive
            )
        )
    }
}

/// Turns conversation steps into Watch messages.
enum WatchTranscriptProjector {
    static let pageSize = 10
    static let maxMessageCharacters = 800

    /// How much of a message to send. List rows carry a short preview; an open chat gets the text.
    struct TextLimit {
        let user: Int
        let reply: Int
        let keepsLineBreaks: Bool

        static let preview = TextLimit(user: 140, reply: 180, keepsLineBreaks: false)
        static let chat = TextLimit(user: maxMessageCharacters, reply: maxMessageCharacters, keepsLineBreaks: true)
    }

    /// iPhone's outbox state, used to mark messages that have not reached the computer.
    struct Delivery {
        var failedSendText: String?
        var isRetryingOutbox = false
        var queuedReason = "No network"
    }

    /// The last `count` steps that `make` turns into something, in their order. It reads from the end and stops there.
    static func newest<T>(_ count: Int, of steps: [CascadeStep], _ make: (CascadeStep) -> T?) -> [T] {
        var newestFirst: [T] = []
        for step in CascadeStep.canonicalizeSteps(steps).reversed() {
            guard newestFirst.count < count else { break }
            if let made = make(step) { newestFirst.append(made) }
        }
        return newestFirst.reversed()
    }

    /// Reads back from `before` (or the end) while steps are consecutive, up to `limit` messages.
    /// Returns `nil` when the step right before the cursor is not here.
    static func page(
        in steps: [CascadeStep],
        before: Int?,
        limit: Int = pageSize,
        delivery: Delivery = Delivery()
    ) -> WatchTranscriptPage? {
        let ordered = CascadeStep.canonicalizeSteps(steps)
        guard let end = before ?? ordered.last.map({ $0.stepIndex + 1 }) else { return nil }
        var start = end
        var newestFirst: [WatchChatBubbleItem] = []
        for step in ordered.reversed() where step.stepIndex < end {
            guard step.stepIndex == start - 1, newestFirst.count < limit else { break }
            start = step.stepIndex
            if let bubble = bubble(for: step, limit: .chat, delivery: delivery) { newestFirst.append(bubble) }
        }
        guard start < end else { return nil }
        return WatchTranscriptPage(
            messages: newestFirst.reversed(),
            window: WatchHistoryWindow(startStepIndex: start, endStepIndexExclusive: end)
        )
    }

    /// Reads what the server returned for a range. A slow or large read is retried with fewer steps,
    /// so the page only reaches back to the oldest step that did arrive.
    static func page(
        covering range: Range<Int>,
        with steps: [CascadeStep],
        limit: Int,
        delivery: Delivery = Delivery()
    ) -> WatchTranscriptPage {
        var newestFirst: [WatchChatBubbleItem] = []
        let returned = steps.map(\.stepIndex).filter(range.contains)
        var start = returned.min() ?? range.upperBound
        for step in CascadeStep.canonicalizeSteps(steps).reversed() where range.contains(step.stepIndex) {
            guard let bubble = bubble(for: step, limit: .chat, delivery: delivery) else { continue }
            newestFirst.append(bubble)
            if newestFirst.count == limit {
                start = step.stepIndex
                break
            }
        }
        return WatchTranscriptPage(
            messages: newestFirst.reversed(),
            window: WatchHistoryWindow(startStepIndex: start, endStepIndexExclusive: range.upperBound)
        )
    }

    static func bubble(for step: CascadeStep, limit: TextLimit, delivery: Delivery) -> WatchChatBubbleItem? {
        if step.type == .userInput {
            guard let text = trimmed(step.userInput) else { return nil }
            let state: WatchQueuedDeliveryState?
            if trimmed(delivery.failedSendText) == text {
                state = .failed
            } else if step.isQueuedInOutbox || (delivery.isRetryingOutbox && step.status == .pending) {
                state = .queued
            } else {
                state = nil
            }
            let cut = cut(text, to: limit.user)
            return WatchChatBubbleItem(
                id: "u-\(step.stepIndex)",
                isUser: true,
                text: cut.text,
                deliveryState: state,
                queuedReason: state == .queued ? delivery.queuedReason : nil,
                queuedAt: state != nil ? step.createdAt : nil,
                stepIndex: step.stepIndex,
                isTruncated: cut.isTruncated
            )
        }
        guard step.type == .plannerResponse || step.type == .notifyUser,
              let response = trimmed(step.plannerResponse?.response) else { return nil }
        let text = limit.keepsLineBreaks ? response : response.replacingOccurrences(of: "\n", with: " ")
        let cut = cut(text, to: limit.reply)
        return WatchChatBubbleItem(
            id: "a-\(step.stepIndex)",
            isUser: false,
            text: cut.text,
            stepIndex: step.stepIndex,
            isTruncated: cut.isTruncated
        )
    }

    private static func trimmed(_ text: String?) -> String? {
        guard let text = text?.trimmingCharacters(in: .whitespacesAndNewlines), !text.isEmpty else { return nil }
        return text
    }

    private static func cut(_ text: String, to limit: Int) -> (text: String, isTruncated: Bool) {
        text.count > limit ? (String(text.prefix(limit)) + "…", true) : (text, false)
    }
}
