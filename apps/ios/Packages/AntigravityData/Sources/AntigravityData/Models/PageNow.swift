import Combine
import Foundation
import Observation
#if canImport(UIKit) && !os(watchOS)
import UIKit
#endif

/// The time now for one page, so that "5m ago" counts on without a sync. The page has this one timer and its rows
/// have none. It stands still until `start()` and after `stop()`: a page runs it only while it is in front.
@MainActor
@Observable
public final class PageNow {
    public private(set) var now: Date
    public private(set) var timeZone: TimeZone

    @ObservationIgnored private let clock: @MainActor () -> Date
    @ObservationIgnored private let currentTimeZone: @MainActor () -> TimeZone
    @ObservationIgnored private let sleep: @MainActor (TimeInterval) async throws -> Void
    @ObservationIgnored private var minutes: Task<Void, Never>?
    @ObservationIgnored private var clockChanges: [AnyCancellable] = []

    public init(
        clock: @escaping @MainActor () -> Date = { Date() },
        timeZone: @escaping @MainActor () -> TimeZone = { .current },
        sleep: @escaping @MainActor (TimeInterval) async throws -> Void = { try await Task.sleep(for: .seconds($0)) }
    ) {
        self.clock = clock
        self.currentTimeZone = timeZone
        self.sleep = sleep
        self.now = clock()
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
        clockChanges = Self.clockChangeNames.map { name in
            NotificationCenter.default.publisher(for: name)
                .receive(on: DispatchQueue.main)
                .sink { [weak self] _ in self?.read() }
        }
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
        now = clock()
        timeZone = currentTimeZone()
    }

    private static var clockChangeNames: [Notification.Name] {
        #if canImport(UIKit) && !os(watchOS)
        [UIApplication.significantTimeChangeNotification, .NSSystemTimeZoneDidChange]
        #else
        [.NSSystemClockDidChange, .NSSystemTimeZoneDidChange]
        #endif
    }
}
