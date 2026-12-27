import Foundation
import Observation

extension LoadingPhase: Comparable {
    /// A later phase shows what the earlier ones do, and more.
    public static func < (left: LoadingPhase, right: LoadingPhase) -> Bool {
        (left.endsAt ?? .infinity) < (right.endsAt ?? .infinity)
    }
}

/// What stands in the place of something that is loaded.
public enum LoadingPlace: Sendable {
    /// It may be there in a moment: what was there before stays, or nothing shows.
    case asBefore
    /// Grey rows, or a ring.
    case bars
    case content
}

/// One wait and what may show of it by now: `run` while something is waited for, `finish` when it is there.
/// When what is waited for changes on the way, the wait goes on.
@MainActor
@Observable
public final class LoadingWait {
    public private(set) var phase: LoadingPhase = .nothing
    /// Counts the tries: with a new one `run` has to be called again.
    public private(set) var attempt = 0

    @ObservationIgnored private let clock: WaitClock
    @ObservationIgnored private var shownAt: TimeInterval?

    public convenience init() {
        self.init(clock: .system)
    }

    init(clock: WaitClock) {
        self.clock = clock
    }

    /// An answer that is quicker than the bars never meets them, and nothing holds it back.
    public func place(isLoading: Bool) -> LoadingPlace {
        guard phase == .nothing else { return .bars }
        return isLoading ? .asBefore : .content
    }

    /// Runs until its task is cancelled or the way out is there. What still shows doesn't go and come back.
    public func run() async {
        var waited = LoadingPhase.allCases.last { $0 < phase }?.endsAt ?? 0
        while !Task.isCancelled {
            let now = LoadingPhase.at(waited: waited)
            if shownAt == nil, now != .nothing { shownAt = clock.now() }
            if phase != now { phase = now }
            guard let end = now.endsAt else { return }
            await clock.sleep(end - waited)
            waited = end
        }
    }

    /// Takes it away, but not before it was there long enough to be seen.
    public func finish() async {
        guard phase != .nothing else { return }
        await clock.sleep(LoadingPhase.hold(shown: shownAt.map { clock.now() - $0 }))
        guard !Task.isCancelled else { return }
        shownAt = nil
        phase = .nothing
    }

    /// Retry: the ring stays, and the words and the way out come back when this try, too, takes long.
    public func startAgain() {
        phase = .shows
        attempt += 1
    }
}
