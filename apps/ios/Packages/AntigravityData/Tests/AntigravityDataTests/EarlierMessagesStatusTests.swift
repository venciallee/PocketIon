import Foundation
import Testing
@testable import AntigravityData

/// Kotlin twin: `EarlierMessagesStatusTest`.
struct EarlierMessagesStatusTests {
    /// A conversation whose clock the test sets. Starts at 5 s, so that a time of 0 can't pass by accident.
    private struct Load {
        static let start: Int64 = 5_000
        var phase: HistoryPaginationPhase
        var offersMore = false
        var clock = EarlierMessagesClock()

        init(_ phase: HistoryPaginationPhase, offersMore: Bool = false, began: Int64? = nil) {
            self.phase = phase
            self.offersMore = offersMore
            clock = clock.following(phase, nowMs: Self.start, began: began.map { Self.start + $0 })
        }

        mutating func turns(into next: HistoryPaginationPhase, at ms: Int64) {
            phase = next
            clock = clock.following(next, nowMs: Self.start + ms)
        }

        func at(_ ms: Int64) -> EarlierMessagesStatus {
            clock.status(phase, offersMore: offersMore, nowMs: Self.start + ms)
        }

        func nextChange(at ms: Int64) -> Int64? {
            clock.nextChange(inMsFrom: Self.start + ms).map { ms + $0 }
        }
    }

    @Test(arguments: [HistoryPaginationPhase.loadingRemote, .loadingLocalDelayed])
    func aLoadSaysMoreTheLongerItTakes(phase: HistoryPaginationPhase) {
        let load = Load(phase)
        #expect(load.at(200) == .nothing)
        #expect(load.at(400) == .ring)
        #expect(load.at(1_900) == .ring)
        #expect(load.at(2_100) == .getting)
        #expect(load.at(9_900) == .getting)
        #expect(load.at(10_100) == .slow)
        #expect(load.at(60_000) == .slow)
    }

    @Test
    func itAsksToBeLookedAtWhenSomethingChanges() {
        let load = Load(.loadingRemote)
        #expect(load.nextChange(at: 0) == 300)
        #expect(load.nextChange(at: 300) == 2_000)
        #expect(load.nextChange(at: 2_000) == 10_000)
        #expect(load.nextChange(at: 10_000) == nil)
        #expect(Load(.idle).nextChange(at: 0) == nil)
    }

    @Test
    func aLocalLoadCountsFromItsStartAndGoesOnAsARemoteOne() {
        var load = Load(.loadingLocalDelayed, began: -150)
        #expect(load.at(150) == .ring)
        load.turns(into: .loadingRemote, at: 1_000)
        #expect(load.at(1_800) == .ring)
        #expect(load.at(1_850) == .getting)
    }

    @Test
    func aQuickLoadShowsNoRing() {
        var load = Load(.loadingRemote)
        load.turns(into: .idle, at: 250)
        for ms in [Int64(250), 400, 900] { #expect(load.at(ms) == .nothing) }
        #expect(load.nextChange(at: 250) == nil)
    }

    @Test(arguments: [
        (HistoryPaginationPhase.idle, EarlierMessagesStatus.more), (.retryableError, .failed),
        (.offlineCachedOnly, .offline), (.exhaustedEarliest, .beginning),
    ])
    func aRingThatShowsStaysHalfASecond(phase: HistoryPaginationPhase, then: EarlierMessagesStatus) {
        var load = Load(.loadingRemote, offersMore: true)
        load.turns(into: phase, at: 350)
        #expect(load.at(350) == .ring)
        #expect(load.at(799) == .ring)
        #expect(load.nextChange(at: 350) == 800)
        #expect(load.at(800) == then)
    }

    @Test
    func wordsLeaveAtOnce() {
        var load = Load(.loadingRemote)
        load.turns(into: .retryableError, at: 2_050)
        #expect(load.at(2_050) == .failed)
        #expect(load.nextChange(at: 2_050) == nil)
    }

    @Test
    func theNextLoadTakesOverARingThatIsStillThere() {
        var load = Load(.loadingRemote)
        load.turns(into: .idle, at: 400)
        load.turns(into: .loadingRemote, at: 600)
        for ms in [Int64(600), 850, 2_200] { #expect(load.at(ms) == .ring) }
        #expect(load.at(2_300) == .getting)
    }

    @Test
    func aRetryStartsFromTheBeginning() {
        var load = Load(.retryableError)
        #expect(load.at(0) == .failed)
        load.turns(into: .loadingRemote, at: 5_000)
        #expect(load.at(5_200) == .nothing)
        #expect(load.at(5_400) == .ring)
    }

    @Test
    func withoutMoreToGetTheIdlePlaceIsEmpty() {
        #expect(Load(.idle).at(0) == .nothing)
        #expect(Load(.idle, offersMore: true).at(0) == .more)
    }

    @Test
    func aPhaseIsShownBeforeTheClockHasSeenIt() {
        let clock = EarlierMessagesClock()
        #expect(clock.status(.loadingRemote, offersMore: true, nowMs: 9_000) == .nothing)
        #expect(clock.status(.retryableError, offersMore: true, nowMs: 9_000) == .failed)
    }

    @Test
    func whatItSays() {
        func both(_ status: EarlierMessagesStatus) -> [String?] {
            [AppLanguage.english, .zhHans].map { status.words(computer: "MacBook Pro", language: $0) }
        }
        #expect(both(.nothing) == [nil, nil])
        #expect(both(.ring) == [nil, nil])
        #expect(both(.getting) == ["Getting earlier messages", "正在获取更早消息"])
        #expect(both(.slow) == ["Slow connection", "网络较慢"])
        #expect(both(.more) == ["Earlier messages", "更早消息"])
        #expect(both(.failed) == ["Couldn’t load earlier messages", "无法加载更早消息"])
        #expect(both(.offline) == ["Earlier messages aren’t on this phone", "更早的消息不在这部手机上"])
        #expect(both(.beginning) == ["Beginning", "最早的消息"])
        #expect(EarlierMessagesStatus.offline.words(computer: " ", language: .english) == "Earlier messages aren’t on this phone")
    }

    @Test
    func whatIsReadAloud() {
        #expect(EarlierMessagesStatus.nothing.voice(computer: "", language: .english) == nil)
        #expect(EarlierMessagesStatus.ring.voice(computer: "", language: .english) == "Getting earlier messages")
        #expect(EarlierMessagesStatus.ring.voice(computer: "", language: .zhHans) == "正在获取更早消息")
        #expect(EarlierMessagesStatus.failed.voice(computer: "", language: .english) == "Couldn’t load earlier messages, Retry")
        #expect(EarlierMessagesStatus.failed.voice(computer: "", language: .zhHans) == "无法加载更早消息，重试")
    }

    @MainActor
    private final class FakeTime {
        var now: Int64 = 7_000
        var waits: [Int64] = []
        var onWait: (Int64) -> Void = { _ in }
    }

    @Test @MainActor
    func theTimerLooksExactlyWhenSomethingChanges() async {
        let time = FakeTime()
        var seen: [EarlierMessagesStatus] = []
        var timer: EarlierMessagesTimer?
        let made = EarlierMessagesTimer(monotonicNowMs: { time.now }, sleep: { wait in
            time.waits.append(wait)
            if let timer { seen.append(timer.status(.loadingRemote, offersMore: false)) }
            // The system wakes it a millisecond early: the word must come all the same.
            time.now += wait - 1
        })
        timer = made
        await made.follow(.loadingRemote, in: "one")
        #expect(time.waits.first == 300)
        #expect(seen == [.nothing, .ring, .getting])
        #expect(made.status(.loadingRemote, offersMore: false) == .slow)
    }

    @Test @MainActor
    func anotherConversationStartsFromTheBeginning() async {
        let time = FakeTime()
        let timer = EarlierMessagesTimer(monotonicNowMs: { time.now }, sleep: { wait in
            time.now += wait
            if time.now >= 7_300 { throw CancellationError() }
        })
        await timer.follow(.loadingRemote, in: "one")
        time.now += 100
        await timer.follow(.loadingRemote, in: "one")
        #expect(timer.status(.loadingRemote, offersMore: false) == .ring)
        await timer.follow(.loadingRemote, in: "two")
        #expect(timer.status(.loadingRemote, offersMore: false) == .nothing)
    }

    @Test @MainActor
    func aCancelledTimerChangesNothing() async {
        let time = FakeTime()
        let timer = EarlierMessagesTimer(monotonicNowMs: { time.now }, sleep: { _ in throw CancellationError() })
        await timer.follow(.loadingRemote, in: "one")
        #expect(timer.status(.loadingRemote, offersMore: false) == .nothing)
    }
}
