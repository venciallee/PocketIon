import Foundation

/// What happened, as far as you can feel it. A plain tap isn't here: it is silent.
///
/// One per act. `AntigravityHaptics` plays it, the store says when: `AntigravitySessionStore.onFeel`.
public enum PocketIonFeel: String, CaseIterable, Sendable {
    /// Another value: a switch, a segment, a step of a slider.
    case changed
    /// A message is on its way, a run was stopped, speaking started or ended.
    case sent
    /// It worked, after you waited.
    case worked
    /// It failed: the line with Retry appears.
    case failed
    /// Something needs you while the app is open.
    case needsYou

    /// What the end of an act feels like. What was there before a wait shows was no wait: you see it, and feel nothing.
    ///
    /// - Parameter waited: seconds since the tap
    public static func end(worked: Bool, waited: TimeInterval) -> PocketIonFeel? {
        guard worked else { return .failed }
        return waited >= PocketIonSpec.Wait.show ? .worked : nil
    }

    /// What runs now was started by the Retry of an act that failed.
    @TaskLocal static var isTryingAgain = false

    /// Runs what Retry does. It is the same act, so when it fails again and the first time was felt, nothing is.
    @MainActor public static func tryingAgain(_ act: () -> Void) {
        $isTryingAgain.withValue(true) { act() }
    }
}

/// The time a wait is measured with. A test sets its own.
struct WaitClock: Sendable {
    /// Seconds, from any start. It never goes back.
    var now: @MainActor () -> TimeInterval
    /// Ends early when its task is cancelled.
    var sleep: @MainActor (_ seconds: TimeInterval) async -> Void

    static let system = WaitClock(
        now: { ProcessInfo.processInfo.systemUptime },
        sleep: { seconds in
            guard seconds > 0 else { return }
            try? await Task.sleep(for: .seconds(seconds))
        }
    )
}
