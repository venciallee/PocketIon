import Foundation
import Observation

/// What stands on top of the oldest message (`v2-ds-top-of-list`). Kotlin twin: `EarlierMessagesStatus.kt`.
public enum EarlierMessagesStatus: String, Sendable, Equatable, CaseIterable {
    /// Nothing to say, or it has only just begun.
    case nothing
    /// It works: a ring, no word.
    case ring
    /// For more than 2 s: the ring and what it does.
    case getting
    /// For more than 10 s: the ring and why it takes long.
    case slow
    /// There is more, and a tap gets it.
    case more
    /// A tap tries again.
    case failed
    /// What the phone has stays. Nothing to tap.
    case offline
    case beginning

    public var isWorking: Bool { self == .ring || self == .getting || self == .slow }

    /// What it says next to its glyph. nil: no word. `computer` is the one the conversation is on.
    public func words(computer: String, language: AppLanguage) -> String? {
        switch self {
        case .nothing, .ring: return nil
        case .getting: return language.t("Getting earlier messages", "正在获取更早消息")
        case .slow: return language.t("Slow connection", "网络较慢")
        case .more: return language.t("Earlier messages", "更早消息")
        case .failed: return PocketIonWords.couldnt(language.t("load earlier messages", "加载更早消息"), language)
        case .offline:
            let name = computer.trimmingCharacters(in: .whitespacesAndNewlines)
            return name.isEmpty ? PocketIonWords.offline(language) : PocketIonWords.isOffline(name, language)
        case .beginning: return language.t("Beginning", "最早的消息")
        }
    }

    /// What is read aloud. The ring alone says what it does.
    public func voice(computer: String, language: AppLanguage) -> String? {
        switch self {
        case .ring: return Self.getting.words(computer: computer, language: language)
        case .failed:
            return words(computer: computer, language: language).map {
                $0 + language.t(", ", "，") + PocketIonWords.retry(language)
            }
        default: return words(computer: computer, language: language)
        }
    }
}

/// When a load of earlier messages says something: quick work says nothing, then a ring, then words. The two loading
/// phases share one clock. All times are monotonic milliseconds.
public struct EarlierMessagesClock: Sendable, Equatable {
    public let startedAtMs: Int64?
    public let endedAtMs: Int64?

    public init(startedAtMs: Int64? = nil, endedAtMs: Int64? = nil) {
        self.startedAtMs = startedAtMs
        self.endedAtMs = endedAtMs
    }

    private static let show = Int64(PocketIonSpec.Wait.show * 1_000)
    private static let say = Int64(PocketIonSpec.Wait.say * 1_000)
    private static let wayOut = Int64(PocketIonSpec.Wait.wayOut * 1_000)
    private static let ringHeldUntil = show + Int64(PocketIonSpec.Wait.hold * 1_000)

    /// The clock after a look at `phase`. `began` is when the load began, if that was before anybody looked.
    public func following(_ phase: HistoryPaginationPhase, nowMs: Int64, began: Int64? = nil) -> EarlierMessagesClock {
        if phase.isLoading {
            if startedAtMs != nil, endedAtMs == nil { return self }
            // The ring of the load before is still there: this one takes it over.
            if isRingHeld(nowMs) { return EarlierMessagesClock(startedAtMs: nowMs - Self.show) }
            return EarlierMessagesClock(startedAtMs: min(nowMs, began ?? nowMs))
        }
        guard startedAtMs != nil, isRingHeld(nowMs) else { return EarlierMessagesClock() }
        return EarlierMessagesClock(startedAtMs: startedAtMs, endedAtMs: endedAtMs ?? nowMs)
    }

    /// What to show now. `offersMore`: while nothing loads, a tap can get more.
    public func status(_ phase: HistoryPaginationPhase, offersMore: Bool, nowMs: Int64) -> EarlierMessagesStatus {
        if phase.isLoading {
            let waited = startedAtMs.map { nowMs - $0 } ?? 0
            if waited < Self.show { return .nothing }
            if waited < Self.say { return .ring }
            return waited < Self.wayOut ? .getting : .slow
        }
        if isRingHeld(nowMs) { return .ring }
        switch phase {
        case .retryableError: return .failed
        case .offlineCachedOnly: return .offline
        case .exhaustedEarliest: return .beginning
        case .idle, .loadingLocalDelayed, .loadingRemote: return offersMore ? .more : .nothing
        }
    }

    /// How long until `status` changes by itself. nil: it stays until the phase changes.
    public func nextChange(inMsFrom nowMs: Int64) -> Int64? {
        guard let startedAtMs else { return nil }
        let waited = nowMs - startedAtMs
        let changes = endedAtMs == nil ? [Self.show, Self.say, Self.wayOut] : [Self.ringHeldUntil]
        return changes.first { waited < $0 }.map { $0 - waited }
    }

    /// A ring that was shown stays for a moment, so that it never flickers.
    private func isRingHeld(_ nowMs: Int64) -> Bool {
        guard let startedAtMs else { return false }
        return (endedAtMs ?? nowMs) - startedAtMs >= Self.show && nowMs - startedAtMs < Self.ringHeldUntil
    }
}

private extension HistoryPaginationPhase {
    var isLoading: Bool { self == .loadingLocalDelayed || self == .loadingRemote }
}

/// Looks at the clock again exactly when what it says changes. It lives next to the list, not in the row: a row that is
/// scrolled away or made again would start to wait from zero.
@MainActor
@Observable
public final class EarlierMessagesTimer {
    private var clock = EarlierMessagesClock()
    private var nowMs: Int64
    @ObservationIgnored private var conversation: String?
    @ObservationIgnored private let monotonicNowMs: @MainActor () -> Int64
    @ObservationIgnored private let sleep: @MainActor (Int64) async throws -> Void

    public init(
        monotonicNowMs: @escaping @MainActor () -> Int64 = { ReadRequestCoordinator.defaultMonotonicClockMs() },
        sleep: @escaping @MainActor (Int64) async throws -> Void = { try await Task.sleep(for: .milliseconds($0)) }
    ) {
        self.monotonicNowMs = monotonicNowMs
        self.sleep = sleep
        self.nowMs = monotonicNowMs()
    }

    public func status(_ phase: HistoryPaginationPhase, offersMore: Bool) -> EarlierMessagesStatus {
        clock.status(phase, offersMore: offersMore, nowMs: nowMs)
    }

    /// Runs until nothing changes by itself any more. Call it again, and cancel the old call, when the phase changes.
    public func follow(_ phase: HistoryPaginationPhase, in conversation: String, began: Int64? = nil) async {
        if self.conversation != conversation {
            // Nothing of the conversation before stays.
            self.conversation = conversation
            clock = EarlierMessagesClock()
        }
        look(at: phase, nowMs: monotonicNowMs(), began: began)
        while let wait = clock.nextChange(inMsFrom: nowMs) {
            do { try await sleep(wait) } catch { return }
            guard !Task.isCancelled else { return }
            // A sleep can end a moment early. The time it was meant to end counts, or the last word would be missed.
            look(at: phase, nowMs: max(monotonicNowMs(), nowMs + wait), began: nil)
        }
    }

    private func look(at phase: HistoryPaginationPhase, nowMs: Int64, began: Int64?) {
        self.nowMs = nowMs
        clock = clock.following(phase, nowMs: nowMs, began: began)
    }
}
