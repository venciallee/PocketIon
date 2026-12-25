import Combine
import Foundation
import Observation

/// The time now for one page, so that "5m ago" counts on without a sync. The page has this one timer and its rows
/// have none. It stands still until `start()` and after `stop()`: a page runs it only while it is in front.
@MainActor
@Observable
public final class PageNow {
    /// The time a scene for pictures stands at, that of its made-up data, so that "1h" is the same on every picture.
    /// The app sets it before it makes such a scene. nil: the phone's clock.
    public static var standsAt: Date?

    public var now: Date { Self.standsAt ?? lastRead }
    public private(set) var timeZone: TimeZone

    private var lastRead: Date

    @ObservationIgnored private let clock: @MainActor () -> Date
    @ObservationIgnored private let currentTimeZone: @MainActor () -> TimeZone
    @ObservationIgnored private let sleep: @MainActor (TimeInterval) async throws -> Void
    @ObservationIgnored private var minutes: Task<Void, Never>?
    @ObservationIgnored private var clockChanges: [AnyCancellable] = []

    public init(
        clock: @escaping @MainActor () -> Date = { PageNow.standsAt ?? Date() },
        timeZone: @escaping @MainActor () -> TimeZone = { .current },
        sleep: @escaping @MainActor (TimeInterval) async throws -> Void = { try await Task.sleep(for: .seconds($0)) }
    ) {
        self.clock = clock
        self.currentTimeZone = timeZone
        self.sleep = sleep
        self.lastRead = clock()
        self.timeZone = timeZone()
    }

    public func start() {
        read()
        guard minutes == nil else { return }
        minutes = Task { [weak self, sleep] in
            while (try? await sleep(PocketIonTime.every)) != nil, !Task.isCancelled {
                guard let self else { return }
                self.read()
            }
        }
        clockChanges = [Notification.Name.NSSystemClockDidChange, .NSSystemTimeZoneDidChange].map { name in
            NotificationCenter.default.publisher(for: name)
                .receive(on: DispatchQueue.main)
                .sink { [weak self] _ in self?.read() }
        }
    }

    /// The phone says that a new day has begun or that its clock was set. A page that is away reads the time in `start()`.
    public func clockChanged() {
        guard minutes != nil else { return }
        read()
    }

    public func stop() {
        minutes?.cancel()
        minutes = nil
        clockChanges = []
    }

    /// The text for a time on this page. nil when there is no time to show.
    public func ago(_ then: Date?, _ style: PocketIonTime.Style, _ language: AppLanguage) -> String? {
        guard let then else { return nil }
        // What happened since the last minute is measured at the clock, or it would lie in the future.
        return PocketIonTime.agoOrNil(then, now: then > now ? clock() : now, timeZone: timeZone, style: style, language)
    }

    private func read() {
        lastRead = clock()
        timeZone = currentTimeZone()
    }
}
