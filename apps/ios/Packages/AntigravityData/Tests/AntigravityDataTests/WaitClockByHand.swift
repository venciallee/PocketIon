import Foundation
@testable import AntigravityData

/// A clock that a test sets: a wait of ten seconds takes none.
@MainActor
final class WaitClockByHand {
    private var time: TimeInterval = 0
    private var sleepers: [UUID: (until: TimeInterval, wake: CheckedContinuation<Void, Never>)] = [:]

    var clock: WaitClock {
        WaitClock(now: { self.time }, sleep: { await self.sleep($0) })
    }

    /// Lets whoever waits get as far as the clock, goes on by `seconds`, and lets those run whose time has come.
    func advance(_ seconds: TimeInterval) async {
        await settle()
        time += seconds
        // Sums of tenths are a little short sometimes.
        for (id, sleeper) in sleepers where sleeper.until <= time + 0.000_001 { wake(id, sleeper.wake) }
        await settle()
    }

    func settle() async {
        for _ in 0..<50 { await Task.yield() }
    }

    private func sleep(_ seconds: TimeInterval) async {
        guard seconds > 0, !Task.isCancelled else { return }
        let id = UUID()
        await withTaskCancellationHandler {
            await withCheckedContinuation { sleepers[id] = (time + seconds, $0) }
        } onCancel: {
            Task { @MainActor in
                if let sleeper = self.sleepers[id] { self.wake(id, sleeper.wake) }
            }
        }
    }

    private func wake(_ id: UUID, _ continuation: CheckedContinuation<Void, Never>) {
        sleepers[id] = nil
        continuation.resume()
    }
}
