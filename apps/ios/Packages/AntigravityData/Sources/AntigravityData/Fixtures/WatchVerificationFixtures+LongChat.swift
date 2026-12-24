import Foundation

extension WatchVerificationFixtures {
    private static let longChatMessageCount = 34

    /// A conversation several pages long, for checking scrolling and loading earlier messages.
    public static func makeLongChatPage(before cursor: Int?) -> WatchSessionSnapshot {
        let end = cursor ?? longChatMessageCount
        let start = max(0, end - WatchTranscriptProjector.pageSize)
        return WatchSessionSnapshot(
            cascadeId: rateLimiterCascadeId,
            title: "Rate limiter",
            status: .running,
            currentStepIndex: 6,
            totalSteps: 7,
            statusSubtitle: "Running",
            hostId: "macbook-pro",
            hostName: "MacBook Pro",
            recentMessages: (start..<end).map(longChatMessage),
            historyWindow: WatchHistoryWindow(startStepIndex: start, endStepIndexExclusive: end)
        )
    }

    private static func longChatMessage(at index: Int) -> WatchChatBubbleItem {
        let isUser = index.isMultiple(of: 2)
        let isLong = index == longChatMessageCount - 3
        let reply = "Reply \(index). Ran the load test again and compared p99 with the last run."
        return WatchChatBubbleItem(
            id: "\(isUser ? "u" : "a")-\(index)",
            isUser: isUser,
            text: isUser ? "Question \(index)" : (isLong ? reply + "\n\nThe limiter holds at 1000/s, and the queue drains in under a second…" : reply),
            stepIndex: index,
            isTruncated: isLong
        )
    }
}
