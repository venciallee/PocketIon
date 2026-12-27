#if canImport(ActivityKit) && !ANTIGRAVITY_LIVE_ACTIVITY_EXTENSION
import ActivityKit
import AntigravityData
import SwiftUI
import UIKit

/// The mark of the Dynamic Island in each state and size, beside the same mark without a notice. "Something new" raises
/// the notice. Only for pictures and UI tests (`--ui-showcase UE13E_ISLAND_NOTICE`), with made-up conversations.
///
/// With `playsLive` (`UE13F_ISLAND_NOTICE_LIVE`) a real Live Activity goes through `IslandNoticeStory` as soon as the app
/// has left the screen: that is how to look at the island on an iPhone, and to record it.
struct IslandNoticeShowcaseView: View {
    private typealias Phase = AntigravityActivityAttributes.Phase

    private static let phases: [Phase] = [.waitingApproval, .unread, .failed, .running, .completed]
    private static let sizes: [CGFloat] = [18, 22, 28]

    var playsLive = false

    @State private var notice = 0
    @State private var liveStatus = "pending"

    var body: some View {
        VStack(alignment: .leading, spacing: PocketIonSpacing.s16) {
            ForEach(Self.sizes, id: \.self) { size in
                row("connected", size)
                row("offline", size, isOffline: true)
            }
            Button("Something new") {
                // A UI test goes on after a tap only when nothing moves any more. This way it sees all of the round.
                Task {
                    try? await Task.sleep(for: .seconds(1.5))
                    notice += 1
                }
            }
                .accessibilityIdentifier("btn-island-notice")
                .accessibilityValue("\(notice)")
            if playsLive {
                Text(liveStatus)
                    .accessibilityIdentifier("showcase-live-activity-status")
            }
        }
        .padding(PocketIonSpacing.s16)
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
        .background(Color.black.ignoresSafeArea())
        .environment(\.colorScheme, .dark)
        .task {
            if playsLive { await IslandNoticeStory.play { liveStatus = $0 } }
        }
    }

    private func row(_ look: String, _ size: CGFloat, isOffline: Bool = false) -> some View {
        HStack(spacing: PocketIonSpacing.s12) {
            ForEach(Self.phases, id: \.self) { phase in
                HStack(spacing: PocketIonSpacing.s4) {
                    PocketIonLiveStatusMark(phase: phase, size: size, isOfflineOrStale: isOffline)
                        .overlay { anchor("still-\(look)-\(phase.rawValue)-\(Int(size))") }
                    PocketIonLiveStatusMark(phase: phase, size: size, isOfflineOrStale: isOffline, notice: notice)
                        .overlay { anchor("notice-\(look)-\(phase.rawValue)-\(Int(size))") }
                }
            }
        }
    }

    /// Where a mark is, for the UI test that reads its colours. The mark itself is hidden from accessibility.
    private func anchor(_ identifier: String) -> some View {
        Color.clear
            .allowsHitTesting(false)
            .accessibilityElement()
            .accessibilityIdentifier(identifier)
    }
}

/// A real Live Activity in which one thing after the other happens, through the same queue and the same
/// `buildContentState` as in the app. The ring goes round five times and never in between.
/// All of it in less than 30 seconds: then the system stops an app that isn't on the screen.
@MainActor
private enum IslandNoticeStory {
    private struct Scene {
        var items: [LiveQueueItem]
        var seconds: Double = 3
        /// Asks for attention like a real request: the system opens the island by itself.
        var alerts = false
        var isStale = false
    }

    static func play(report: (String) -> Void) async {
        guard ActivityAuthorizationInfo().areActivitiesEnabled else {
            return report("Live Activities are disabled for this app")
        }
        for old in Activity<AntigravityActivityAttributes>.activities {
            await old.end(nil, dismissalPolicy: .immediate)
        }
        let start = Date()
        var queue = LiveQueue.updateFromItems(previous: LiveQueueState(), candidateItems: [limiter(.running, step: 1)], now: start)
        let activity: Activity<AntigravityActivityAttributes>
        do {
            guard let state = LiveActivityCoordinator.shared.buildContentState(from: queue, store: nil, now: start) else {
                return report("No state for a queue with a conversation")
            }
            activity = try Activity.request(
                attributes: AntigravityActivityAttributes(
                    cascadeId: "cas-rate-limiter",
                    cascadeTitle: "Add rate limiter",
                    hostName: "MacBook Pro",
                    workspaceName: "ledger-svc",
                    branchName: "main"
                ),
                content: ActivityContent(state: state, staleDate: nil),
                pushType: nil
            )
        } catch {
            return report("Activity.request failed: \(error)")
        }
        report("active")

        while UIApplication.shared.applicationState != .background {
            try? await Task.sleep(for: .milliseconds(100))
            if Task.isCancelled { return }
        }
        let background = UIApplication.shared.beginBackgroundTask()
        defer { UIApplication.shared.endBackgroundTask(background) }

        for scene in scenes(from: start) {
            try? await Task.sleep(for: .seconds(scene.seconds))
            let now = Date()
            queue = LiveQueue.updateFromItems(previous: queue, candidateItems: scene.items, now: now)
            guard let state = LiveActivityCoordinator.shared.buildContentState(from: queue, store: nil, now: now) else { break }
            await activity.update(
                ActivityContent(state: state, staleDate: scene.isStale ? now : nil),
                alertConfiguration: scene.alerts
                    ? AlertConfiguration(title: "Needs approval", body: "Dark mode for settings", sound: .default)
                    : nil
            )
            report("notice \(queue.noticeCount)")
        }
        try? await Task.sleep(for: .seconds(2))
        await activity.end(nil, dismissalPolicy: .immediate)
    }

    private static func scenes(from start: Date) -> [Scene] {
        let steps = (2...9).map { Scene(items: [limiter(.running, step: $0)], seconds: $0 == 2 ? 2 : 0.4) }
        let reply = limiter(.unread, step: 9, at: start.addingTimeInterval(10))
        let second = limiter(.unread, step: 9, at: start.addingTimeInterval(20))
        return steps + [
            Scene(items: [reply], seconds: 2),                                                // 1: a reply
            Scene(items: [second], seconds: 3),                                               // 2: another one
            Scene(items: [settings(.running), second], seconds: 2.5),
            Scene(items: [settings(.running)], seconds: 1),                                   // Marked as read
            Scene(items: [settings(.needsYou, request: 4)], seconds: 2, alerts: true),        // 3: a request
            Scene(items: [settings(.needsYou, request: 6)], seconds: 4),                      // 4: another one
            Scene(items: [settings(.running)], seconds: 2.5),                                 // Allowed
            Scene(items: [settings(.failed, at: start.addingTimeInterval(30))], seconds: 2),  // 5: a failure
            Scene(items: [settings(.running)], seconds: 2.5, isStale: true),                  // The computer went offline
        ]
    }

    private static func limiter(_ group: LiveQueueGroup, step: Int, at date: Date = Date()) -> LiveQueueItem {
        LiveQueueItem(
            cascadeId: "cas-rate-limiter", title: "Add rate limiter", group: group, updatedAt: date,
            hostName: "MacBook Pro", workspaceName: "ledger-svc", currentStepIndex: step, totalSteps: 9
        )
    }

    private static func settings(_ group: LiveQueueGroup, request: Int? = nil, at date: Date = Date()) -> LiveQueueItem {
        LiveQueueItem(
            cascadeId: "cas-dark-settings", title: "Dark mode for settings", group: group, updatedAt: date,
            hostName: "MacBook Pro", workspaceName: "pocketion", currentStepIndex: 2, totalSteps: 5,
            pendingApprovalStepIndex: request
        )
    }
}
#endif
