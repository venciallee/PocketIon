import Foundation
import Testing
@testable import AntigravityData

/// A clock that only moves when the test moves it. It rings the alarms that are due on the way.
@MainActor
private final class SetClock {
    private(set) var now = 0.0
    private var alarms: [(at: Double, ring: @MainActor () -> Void)] = []

    func motion(isStaged: Bool = false) -> LaunchMotion {
        LaunchMotion(isStaged: isStaged, now: { self.now }, alarm: { self.alarms.append((self.now + $0, $1)) })
    }

    func move(to time: Double) {
        while let next = alarms.indices.filter({ alarms[$0].at <= time }).min(by: { alarms[$0].at < alarms[$1].at }) {
            let alarm = alarms.remove(at: next)
            now = max(now, alarm.at)
            alarm.ring()
        }
        now = max(now, time)
    }

    /// The main thread was busy until `time`: every alarm on the way rings late.
    func stall(until time: Double) {
        now = max(now, time)
        move(to: time)
    }
}

@MainActor
@Suite("Launch: when it goes, what it shows, and that nothing stays behind")
struct LaunchMotionTests {
    private let screen = CGRect(x: 0, y: 0, width: 390, height: 844)
    private let amber = LaunchTint.own(red: 0.76, green: 0.48, blue: 0.05, opacity: 1)
    private let green = LaunchTint.own(red: 0.1, green: 0.53, blue: 0.33, opacity: 1)

    private let clock = SetClock()

    private func started(
        page: LaunchPage = .home,
        startedInBackground: Bool = false,
        reduceMotion: Bool = false,
        isStaged: Bool = false,
        rows: Int = 0
    ) -> LaunchMotion {
        let launch = clock.motion(isStaged: isStaged)
        launch.measured(screen: screen, origin: .zero, startRadius: 24.6, startLine: 6.6)
        launch.start(page: page, startedInBackground: startedInBackground, reduceMotion: reduceMotion)
        launch.firstPicture()
        launch.report(LaunchMark(order: 0, x: 130, y: 78, kind: .icon), tint: green, owner: UUID())
        for row in 0..<rows {
            launch.report(
                LaunchMark(order: row + 1, x: 41, y: 240 + 57 * Double(row), kind: .icon),
                tint: amber,
                owner: UUID()
            )
        }
        return launch
    }

    /// The ions whose marks are not there yet.
    private func onTheirWay(_ launch: LaunchMotion) -> [Int] {
        guard let flight = launch.flight else { return [] }
        return flight.ions
            .filter { flight.markScale(of: $0.owner, sinceGo: launch.time - flight.go) == 0 }
            .map(\.number)
    }

    // MARK: When it goes

    @Test(arguments: [(0.05, 0.3), (0.5, 0.5)])
    func itGoesWithTheDataButNotBeforeTheFirstRound(ready: Double, go: Double) {
        let launch = started()
        clock.move(to: ready - 0.001)
        #expect(launch.isWaiting)
        clock.move(to: ready)
        launch.dataReady()
        if ready < go {
            clock.move(to: go - 0.001)
            #expect(launch.isWaiting)
            #expect(launch.go == nil)
        }
        clock.move(to: go + 0.001)
        #expect(!launch.isWaiting)
        #expect(launch.cover == .opening)
        #expect(abs((launch.go ?? 0) - go) < 0.002)
    }

    @Test
    func withoutTheDataItGoesAfter800() {
        let launch = started()
        clock.move(to: 0.799)
        #expect(launch.isWaiting)
        clock.move(to: 0.801)
        #expect(launch.cover == .opening)
        #expect(abs((launch.go ?? 0) - 0.8) < 0.002)
    }

    @Test
    func dataThatWasThereBeforeTheFirstPictureCounts() {
        let launch = clock.motion()
        launch.dataReady()
        clock.move(to: 0.1)
        launch.start(page: .home, startedInBackground: false, reduceMotion: false)
        launch.firstPicture()
        #expect(launch.readyAt == 0)
        clock.move(to: 0.402)
        #expect(launch.cover == .opening)
    }

    @Test
    func theClockStartsWhenTheFirstPictureHasBeenDrawn() {
        let launch = clock.motion()
        launch.start(page: .home, startedInBackground: false, reduceMotion: false)
        launch.dataReady()
        clock.move(to: 0.25)
        launch.firstPicture()
        #expect(launch.time == 0)
        clock.move(to: 0.549)
        #expect(launch.isWaiting)
        clock.move(to: 0.552)
        #expect(launch.cover == .opening)
        #expect(abs((launch.go ?? 0) - 0.3) < 0.003)
    }

    @Test
    func nothingStaysOverThePageWhenNoPictureEverComes() {
        let launch = clock.motion()
        launch.start(page: .home, startedInBackground: false, reduceMotion: false)
        launch.dataReady()
        clock.move(to: 1.599)
        #expect(launch.isWaiting)
        clock.move(to: 1.601)
        #expect(!launch.isOverlayShown)
        expectNothingLeft(launch)
    }

    /// A busy phone rings the alarm late and only then draws the picture. The ring still turns once before it goes.
    @Test
    func aLateFirstPictureIsNotCutShort() {
        let launch = clock.motion()
        launch.start(page: .home, startedInBackground: false, reduceMotion: false)
        clock.stall(until: 3)
        launch.dataReady()
        #expect(launch.isWaiting)
        clock.move(to: 3.016)
        launch.firstPicture()
        #expect(launch.time == 0)
        clock.move(to: 3.315)
        #expect(launch.isWaiting)
        clock.move(to: 3.318)
        #expect(launch.cover == .opening)
        clock.move(to: 4.4)
        expectNothingLeft(launch)
    }

    // MARK: What it shows

    @Test
    func anotherPageOnTopFadesWithTheData() {
        let launch = started(page: .other)
        #expect(launch.show == .fade)
        #expect(launch.waitingIon == nil)
        clock.move(to: 0.05)
        launch.dataReady()
        #expect(launch.cover == .fading(since: 0.05))
        #expect(launch.flight == nil)
        clock.move(to: 0.26)
        #expect(!launch.isOverlayShown)
    }

    /// A notification or a link that starts the app opens its page a moment after Home. The same times as in
    /// `LaunchMotionTest.kt`.
    @Test
    func aPageThatComesBeforeGoFadesWithTheDataAndNotWithTheRing() {
        let launch = started()
        #expect(launch.show == .open)
        clock.move(to: 0.1)
        launch.dataReady()
        launch.pageChanged(to: .other)
        #expect(launch.show == .fade)
        #expect(launch.cover == .fading(since: 0.1))
        #expect(launch.flight == nil)
        #expect(launch.waitingIon == nil)
        clock.move(to: 0.301)
        #expect(!launch.isOverlayShown)
        clock.move(to: 1)
        #expect(!launch.isOverlayShown)
        expectNothingLeft(launch)
    }

    /// The same times as in `LaunchMotionTest.kt`.
    @Test
    func itOpensAfterAllWhenHomeIsBackBeforeItGoes() {
        let launch = started()
        clock.move(to: 0.05)
        launch.pageChanged(to: .other)
        #expect(launch.show == .fade)
        clock.move(to: 0.1)
        launch.pageChanged(to: .home)
        launch.dataReady()
        clock.move(to: 0.299)
        #expect(launch.isWaiting)
        #expect(launch.waitingIon?.tint == green)
        clock.move(to: 0.301)
        #expect(launch.show == .open)
        #expect(launch.cover == .opening)
        #expect(launch.flight?.ions.map(\.number) == [0])
    }

    @Test
    func aPictureThatStandsStillFadesWhateverPageComes() {
        let launch = started(page: .other)
        clock.move(to: 0.05)
        launch.pageChanged(to: .home)
        #expect(launch.show == .fade)
        launch.dataReady()
        #expect(launch.cover == .fading(since: 0.05))
    }

    @Test
    func reduceMotionFades() {
        let launch = started(reduceMotion: true, rows: 3)
        #expect(launch.show == .fade)
        clock.move(to: 0.05)
        launch.dataReady()
        #expect(launch.cover == .fading(since: 0.05))
        #expect(launch.flight == nil)
    }

    @Test
    func aSecondActivationShowsNothing() {
        let launch = started()
        launch.dataReady()
        clock.move(to: 2)
        #expect(!launch.isOverlayShown)
        launch.wentToBackground()
        launch.start(page: .home, startedInBackground: false, reduceMotion: false)
        clock.move(to: 5)
        #expect(!launch.isOverlayShown)
        #expect(launch.flight == nil)
        #expect(launch.startedAt == 0)
    }

    @Test
    func startedInTheBackgroundShowsNothing() {
        let launch = started(startedInBackground: true, rows: 2)
        #expect(launch.show == .nothing)
        #expect(!launch.isOverlayShown)
        clock.move(to: 3)
        #expect(!launch.isOverlayShown)
        #expect(launch.flight == nil)
    }

    /// An answer from the Lock Screen starts the app without a window. It is opened later, and by then it is running.
    @Test
    func whoOpensAnAppThatHasWorkedWithoutAWindowSeesHomeAtOnce() {
        let launch = clock.motion()
        launch.worksWithoutWindow()
        #expect(launch.isWaiting)
        clock.move(to: 40)
        launch.start(page: .home, startedInBackground: false, reduceMotion: false, isDataReady: true)
        #expect(launch.show == .nothing)
        #expect(!launch.isOverlayShown)
        expectNothingLeft(launch)
    }

    /// A refresh in the background doesn't read what is stored: the picture stays until that is there, and only fades.
    @Test
    func withoutTheDataItFadesInsteadOfShowingAnEmptyHome() {
        let launch = clock.motion()
        launch.worksWithoutWindow()
        launch.start(page: .home, startedInBackground: false, reduceMotion: false, isDataReady: false)
        #expect(launch.show == .fade)
        launch.firstPicture()
        clock.move(to: 0.05)
        #expect(launch.isWaiting)
        launch.dataReady()
        #expect(launch.cover == .fading(since: 0.05))
    }

    @Test
    func workInTheBackgroundAfterTheStartChangesNothing() {
        let launch = started()
        launch.worksWithoutWindow()
        launch.dataReady()
        clock.move(to: 0.301)
        #expect(launch.cover == .opening)
    }

    @Test
    func verifyShowcaseAndUITestsShowNothingFromTheFirstPicture() {
        #expect(!clock.motion(isStaged: true).isOverlayShown)
        let launch = started(isStaged: true)
        #expect(launch.show == .nothing)
        #expect(!launch.isOverlayShown)

        #expect(LaunchMotion.isUITest(["ANTIGRAVITY_UITEST_RESET_STATE": "1"]))
        #expect(LaunchMotion.isUITest(["ANTIGRAVITY_UITEST_SKIP_TCC_PROMPT": "1"]))
        #expect(!LaunchMotion.isUITest([:]))
        #expect(!LaunchMotion.isUITest(["ANTIGRAVITY_BACKEND_URL": "http://127.0.0.1:8787"]))
    }

    // MARK: The ions

    @Test(arguments: [(0, 1), (1, 2), (3, 4), (5, 4)])
    func atMostFourIons(rows: Int, ions: Int) throws {
        let launch = started(rows: rows)
        launch.dataReady()
        clock.move(to: 0.301)
        let flight = try #require(launch.flight)
        #expect(flight.ions.map(\.number) == Array(0..<ions))
        #expect(flight.ions.first?.tint == green)
        #expect(onTheirWay(launch) == Array(0..<ions))
        // A row without an ion is there from the start.
        #expect(flight.markScale(of: UUID(), sinceGo: 0) == 1)
    }

    @Test
    func withoutTheComputerTheRowsStillGetThree() {
        let launch = clock.motion()
        launch.measured(screen: screen, origin: .zero, startRadius: 24.6, startLine: 6.6)
        launch.start(page: .home, startedInBackground: false, reduceMotion: false)
        launch.firstPicture()
        for row in 1...5 {
            launch.report(LaunchMark(order: row, x: 41, y: 200 + 57 * Double(row), kind: .icon), tint: amber, owner: UUID())
        }
        launch.dataReady()
        clock.move(to: 0.301)
        #expect(launch.flight?.ions.map(\.number) == [1, 2, 3])
    }

    /// The computer answers while its ion is on the way: the ion takes the color of the dot it turns into.
    @Test
    func aMarkKeepsItsIonWhenItChangesItsLookOnTheWay() throws {
        let launch = clock.motion()
        launch.measured(screen: screen, origin: .zero, startRadius: 24.6, startLine: 6.6)
        launch.start(page: .home, startedInBackground: false, reduceMotion: false)
        launch.firstPicture()
        let computer = UUID()
        launch.report(LaunchMark(order: 0, x: 130, y: 78, kind: .icon), tint: .ring, owner: computer)
        launch.report(LaunchMark(order: 1, x: 41, y: 240, kind: .dot), tint: amber, owner: UUID())
        launch.dataReady()
        clock.move(to: 0.34)
        let before = try #require(launch.flight)

        launch.report(LaunchMark(order: 0, x: 999, y: 999, kind: .dot), tint: green, owner: computer)
        launch.report(LaunchMark(order: 1, x: 41, y: 200, kind: .dot), tint: green, owner: UUID())
        let after = try #require(launch.flight)
        #expect(after.ions.map(\.tint) == [green, amber])
        #expect(after.ions.map(\.kind) == [.dot, .dot])
        #expect(after.ions.map(\.owner) == before.ions.map(\.owner))
        #expect(after.ions.map(\.landsAt) == before.ions.map(\.landsAt))
        #expect(after.ions.map(\.x) == before.ions.map(\.x))
    }

    @Test
    func aComputerThatIsOnlyThereAfterTheDataGrowsFromThenOn() throws {
        let launch = clock.motion()
        launch.measured(screen: screen, origin: .zero, startRadius: 24.6, startLine: 6.6)
        launch.start(page: .home, startedInBackground: false, reduceMotion: false)
        launch.firstPicture()
        clock.move(to: 0.29)
        launch.dataReady()
        launch.report(LaunchMark(order: 0, x: 130, y: 78, kind: .dot), tint: green, owner: UUID())
        let late = try #require(launch.waitingIon).late
        #expect(abs(late - (0.29 - PocketIonSpec.Motion.Launch.ionFrom)) < 0.000_1)
        clock.move(to: 0.301)
        let flight = try #require(launch.flight)
        let ion = try #require(flight.ions.first)
        #expect(ion.late == late)
        #expect(flight.ring.ionScale(0, 0.291, landsAt: ion.landsAt, late: late) < 0.1)
        #expect(flight.ring.ionScale(0, 0.45, landsAt: ion.landsAt, late: late) == 1)
    }

    @Test
    func aComputerThatWasThereBeforeTheFirstPictureIsNotLate() {
        let launch = clock.motion()
        launch.start(page: .home, startedInBackground: false, reduceMotion: false)
        clock.move(to: 0.7)
        launch.report(LaunchMark(order: 0, x: 130, y: 78, kind: .dot), tint: green, owner: UUID())
        launch.firstPicture()
        #expect(launch.waitingIon?.late == 0)
    }

    @Test
    func welcomeHasNone() throws {
        let launch = started(page: .welcome, rows: 2)
        #expect(launch.waitingIon == nil)
        launch.dataReady()
        clock.move(to: 0.301)
        #expect(launch.cover == .opening)
        #expect(try #require(launch.flight).ions.isEmpty)
    }

    @Test
    func theComputersIonTakesItsColorWhileItWaits() {
        let launch = started()
        #expect(launch.waitingIon?.tint == green)
        let owner = UUID()
        launch.report(LaunchMark(order: 1, x: 41, y: 240, kind: .dot), tint: amber, owner: owner)
        #expect(launch.waitingIon?.tint == green)
        launch.withdraw(owner: owner)
        launch.dataReady()
        clock.move(to: 0.301)
        #expect(launch.flight?.ions.map(\.number) == [0])
        #expect(launch.waitingIon == nil)
    }

    @Test
    func ionsFlyInTheWindowAndThePageGrowsInItsOwnSpace() throws {
        let launch = clock.motion()
        // The page begins 59 below the top edge of the screen.
        launch.measured(screen: screen, origin: CGPoint(x: 0, y: 59), startRadius: 24.6, startLine: 6.6)
        launch.start(page: .home, startedInBackground: false, reduceMotion: false)
        launch.firstPicture()
        launch.report(LaunchMark(order: 0, x: 41, y: 242, kind: .dot), tint: green, owner: UUID())
        launch.dataReady()
        clock.move(to: 0.301)
        let flight = try #require(launch.flight)
        #expect(flight.middle == CGPoint(x: 195, y: 363))
        #expect(flight.ions.first?.x == -154)
        #expect(flight.ions.first?.y == -180)
    }

    /// The ring runs on Core Animation's clock. Home and its marks follow the same one, however late they are drawn
    /// first, and early by the two frames until they are seen.
    @Test(arguments: [60.0, 120])
    func homeAndItsMarksRunOnTheRingsClock(framesPerSecond: Double) throws {
        clock.move(to: 7)
        let launch = clock.motion()
        launch.start(page: .home, startedInBackground: false, reduceMotion: false)
        launch.firstPicture(frameLength: 1 / framesPerSecond)
        launch.dataReady()
        clock.move(to: 7.301)
        let flight = try #require(launch.flight)
        #expect(abs(flight.goAt - (7.3 - 2 / framesPerSecond)) < 0.002)
        #expect(LaunchPlan.progress(at: flight.goAt - 1, goAt: flight.goAt) == 0)
        #expect(abs(LaunchPlan.progress(at: flight.goAt + 0.065, goAt: flight.goAt) - 0.065) < 0.000_1)
        #expect(LaunchPlan.progress(at: flight.goAt + 5, goAt: flight.goAt) == 1)
    }

    @Test
    func aMarkThatChangedPlacesCountsOnce() {
        let launch = started()
        let first = UUID()
        let second = UUID()
        launch.report(LaunchMark(order: 1, x: 41, y: 240, kind: .dot), tint: amber, owner: first)
        launch.report(LaunchMark(order: 2, x: 41, y: 300, kind: .dot), tint: green, owner: second)
        // The first row leaves, the second takes its place.
        launch.report(LaunchMark(order: 1, x: 41, y: 240, kind: .dot), tint: green, owner: second)
        launch.withdraw(owner: first)
        launch.dataReady()
        clock.move(to: 0.301)
        #expect(launch.flight?.ions.map(\.number) == [0, 1])
        #expect(launch.flight?.ions.last?.owner == second)
        #expect(launch.flight?.ions.last?.tint == green)
    }

    @Test
    func everyIonsLastPointIsItsMarks() throws {
        let edges: [(Double, Double)] = [(0, 0), (195, 0), (390, 0), (390, 422), (390, 844), (195, 844), (0, 844), (0, 422)]
        for (x, y) in edges {
            let clock = SetClock()
            let launch = clock.motion()
            launch.measured(screen: screen, origin: .zero, startRadius: 24.6, startLine: 6.6)
            launch.start(page: .home, startedInBackground: false, reduceMotion: false)
            launch.firstPicture()
            for order in 0...3 {
                launch.report(LaunchMark(order: order, x: x, y: y, kind: .dot), tint: amber, owner: UUID())
            }
            launch.dataReady()
            clock.move(to: 0.301)
            let flight = try #require(launch.flight)
            #expect(flight.ions.count == 4)
            for (n, ion) in flight.ions.enumerated() {
                let last = flight.ring.ion(n, ion.landsAt, x: ion.x, y: ion.y, landsAt: ion.landsAt)
                let scale = LaunchPlan.homeScale(ion.landsAt - flight.go)
                #expect(abs(last.x - (x - 195) * scale) < 0.6, "ion \(n) to \(x), \(y)")
                #expect(abs(last.y - (y - 422) * scale) < 0.6, "ion \(n) to \(x), \(y)")
                #expect(flight.ring.ionScale(n, ion.landsAt, landsAt: ion.landsAt) == 0)
                #expect(flight.markScale(of: ion.owner, sinceGo: ion.landsAt - flight.go - 0.001) == 0)
                #expect(abs(flight.markScale(of: ion.owner, sinceGo: ion.landsAt - flight.go + 0.000_1) - 1) < 0.01)
            }
        }
    }

    // MARK: How it ends

    /// Without a flight Home has its full size, its badge doesn't turn and every mark is there.
    private func expectNothingLeft(_ launch: LaunchMotion) {
        #expect(launch.flight == nil)
        #expect(launch.waitingIon == nil)
    }

    @Test
    func theOverlayLeavesAndThenHomeStandsStill() {
        let launch = started(rows: 3)
        launch.dataReady()
        clock.move(to: 0.301)
        #expect(onTheirWay(launch) == [0, 1, 2, 3])
        clock.move(to: 0.99)
        #expect(launch.isOverlayShown)
        clock.move(to: 1.01)
        #expect(!launch.isOverlayShown)
        #expect(launch.flight != nil)
        #expect(onTheirWay(launch).isEmpty)
        clock.move(to: 1.31)
        expectNothingLeft(launch)
    }

    @Test
    func aPageChangeInTheMiddleEndsItAtOnceAndTheRestFades() {
        let launch = started(rows: 3)
        launch.dataReady()
        clock.move(to: 0.45)
        #expect(onTheirWay(launch).contains(1))
        launch.pageChanged(to: .other)
        expectNothingLeft(launch)
        #expect(launch.cover == .fading(since: 0.45))
        clock.move(to: 0.64)
        #expect(launch.isOverlayShown)
        clock.move(to: 0.66)
        #expect(!launch.isOverlayShown)
        launch.pageChanged(to: .home)
        clock.move(to: 3)
        expectNothingLeft(launch)
        #expect(!launch.isOverlayShown)
    }

    @Test(arguments: [0.1, 0.45, 1.1])
    func goingToTheBackgroundInTheMiddleEndsAllOfItAtOnce(time: Double) {
        let launch = started(rows: 3)
        launch.dataReady()
        clock.move(to: time)
        launch.wentToBackground()
        #expect(!launch.isOverlayShown)
        expectNothingLeft(launch)
        clock.move(to: 3)
        #expect(!launch.isOverlayShown)
        expectNothingLeft(launch)
    }

    // MARK: Home settles

    @Test
    func atLaunchHomeSettlesAtGo() async {
        let launch = started()
        launch.dataReady()
        let settled = Task { await launch.untilGo() }
        await Task.yield()
        clock.move(to: 0.301)
        #expect(await settled.value)
        // Coming back from another page: Home waits its usual moment.
        #expect(await launch.untilGo() == false)
    }

    @Test
    func homeKeepsItsUsualMomentWhenNothingWasShown() async {
        #expect(await clock.motion(isStaged: true).untilGo() == false)

        let launch = clock.motion()
        let settled = Task { await launch.untilGo() }
        await Task.yield()
        launch.start(page: .home, startedInBackground: true, reduceMotion: false)
        #expect(await settled.value == false)
    }

    // MARK: What has to wait until all of it is over

    private enum End: CaseIterable { case byItself, anotherPage, anotherPageAfterTheOverlay, background, neverAPicture }

    @Test(arguments: End.allCases)
    private func heavyWorkWaitsUntilEverythingStandsStill(end: End) async {
        let launch = clock.motion()
        launch.measured(screen: screen, origin: .zero, startRadius: 24.6, startLine: 6.6)
        launch.start(page: .home, startedInBackground: false, reduceMotion: false)
        var isIdle = false
        let idle = Task {
            await launch.untilDone()
            isIdle = true
        }
        /// Everything on the main actor that can go on does.
        func expect(_ idleNow: Bool, at time: Double) async {
            clock.move(to: time)
            for _ in 0..<5 { await Task.yield() }
            #expect(isIdle == idleNow, "at \(time)")
        }

        await expect(false, at: 0)
        if end != .neverAPicture {
            launch.firstPicture()
            launch.dataReady()
        }
        switch end {
        case .byItself:
            // The overlay is away at 1.0, the last mark still springs.
            await expect(false, at: 1.05)
            await expect(true, at: 1.301)
        case .anotherPage:
            await expect(false, at: 0.5)
            launch.pageChanged(to: .other)
            await expect(false, at: 0.69)
            await expect(true, at: 0.701)
        case .anotherPageAfterTheOverlay:
            await expect(false, at: 1.05)
            launch.pageChanged(to: .other)
            await expect(true, at: 1.05)
        case .background:
            await expect(false, at: 0.5)
            launch.wentToBackground()
            await expect(true, at: 0.5)
        case .neverAPicture:
            await expect(false, at: 1.59)
            await expect(true, at: 1.601)
        }
        await idle.value
    }

    /// The widgets' file is written with the state of the moment, so the last one is enough.
    @Test(arguments: End.allCases)
    private func ofTheWorkThatIsHeldTheLastIsDoneOnceAtTheEnd(end: End) {
        let launch = clock.motion()
        launch.measured(screen: screen, origin: .zero, startRadius: 24.6, startLine: 6.6)
        launch.start(page: .home, startedInBackground: false, reduceMotion: false)
        var done: [String] = []
        launch.whenDone { done.append("first") }
        if end != .neverAPicture {
            launch.firstPicture()
            launch.dataReady()
        }
        clock.move(to: 0.5)
        launch.whenDone { done.append("last") }
        #expect(done.isEmpty)
        switch end {
        case .byItself:
            clock.move(to: 1.05)
            #expect(done.isEmpty)
        case .anotherPage:
            launch.pageChanged(to: .other)
            #expect(done.isEmpty)
        case .anotherPageAfterTheOverlay:
            clock.move(to: 1.05)
            launch.pageChanged(to: .other)
        case .background:
            launch.wentToBackground()
            #expect(done == ["last"])
        case .neverAPicture:
            clock.move(to: 1.59)
            #expect(done.isEmpty)
        }
        clock.move(to: 3)
        #expect(done == ["last"])
        launch.whenDone { done.append("later") }
        #expect(done == ["last", "later"])
    }

    @Test
    func nothingIsHeldWhenNoLaunchIsShown() {
        var done = 0
        // Before the first picture is even asked for, in a staged scene, and after a start in the background.
        clock.motion().whenDone { done += 1 }
        #expect(done == 1)
        started(isStaged: true).whenDone { done += 1 }
        #expect(done == 2)
        started(startedInBackground: true).whenDone { done += 1 }
        #expect(done == 3)
    }

    @Test
    func nothingWaitsForALaunchThatShowsNothingOrIsOver() async {
        await clock.motion(isStaged: true).untilDone()
        let launch = started()
        launch.dataReady()
        clock.move(to: 3)
        await launch.untilDone()
    }
}

@MainActor
@Suite("Launch: one flag says that the stored data is there")
struct LaunchDataReadyTests {
    private let instance = "3f2a9c51-0b7d-4e86-a1c4-5d9e7f206b13"

    private func store(
        secrets: InMemorySecretStore = InMemorySecretStore(),
        preferences: InMemoryPreferencesStore = InMemoryPreferencesStore(),
        directory: URL
    ) -> AntigravitySessionStore {
        AntigravitySessionStore.makeLiveStore(
            projectionStore: LocalProjectionStore(storageDirectory: directory),
            secretStore: secrets,
            networkMonitor: NoopNetworkReachabilityMonitor(),
            powerStateProvider: StaticPowerStateProvider(isLowPowerModeEnabled: false),
            preferencesStore: preferences
        )
    }

    private func temporaryDirectory() -> URL {
        FileManager.default.temporaryDirectory.appendingPathComponent("launch-data-\(UUID().uuidString)", isDirectory: true)
    }

    private var credentials: SavedBackendCredentials {
        SavedBackendCredentials(
            endpointURLString: "https://antigravity.google.com/r/\(instance)",
            channel: .cloudRelay,
            hostname: "MacBook Pro",
            sessionCookie: "SAPISID=test-cookie; SID=test-sid",
            authUser: "0",
            resolvedInstanceUuid: instance
        )
    }

    @Test
    func trueAtOnceWhenThereIsNothingToWaitFor() {
        let directory = temporaryDirectory()
        defer { try? FileManager.default.removeItem(at: directory) }

        let withoutComputer = store(directory: directory)
        #expect(!withoutComputer.isLaunchDataReady)
        withoutComputer.prepareFastLaunchSessionState(environment: [:])
        #expect(withoutComputer.isLaunchDataReady)

        let direct = store(directory: directory)
        direct.prepareFastLaunchSessionState(environment: ["ANTIGRAVITY_BACKEND_URL": "http://127.0.0.1:18787"])
        #expect(direct.isLaunchDataReady)

        let relay = store(directory: directory)
        relay.prepareFastLaunchSessionState(
            environment: ["ANTIGRAVITY_RELAY_URL": "https://antigravity.google.com/r/\(instance)"]
        )
        #expect(relay.isLaunchDataReady)

        let verify = store(directory: directory)
        verify.isVerificationMode = true
        verify.prepareFastLaunchSessionState(environment: [:])
        #expect(verify.isLaunchDataReady)
    }

    @Test
    func withAComputerItWaitsForTheStoredData() async throws {
        let directory = temporaryDirectory()
        defer { try? FileManager.default.removeItem(at: directory) }
        let secrets = InMemorySecretStore()
        let preferences = InMemoryPreferencesStore()
        await secrets.saveCredentials(credentials)

        await LocalProjectionStore(storageDirectory: directory).saveHostProjections([
            HostProjectionSnapshot(
                hostKey: "host:\(instance)",
                instanceId: instance,
                hostname: "MacBook Pro",
                isCloud: false,
                summaries: [
                    CascadeSummary(
                        cascadeId: "cid-launch-1",
                        title: "Bundle size regression",
                        projectSlug: "ledger-svc",
                        workspaceUri: "file:///Users/alex/code/ledger-svc",
                        status: .done,
                        stepCount: 1,
                        originInstanceUuid: instance,
                        originHostName: "MacBook Pro"
                    ),
                ],
                projects: [
                    ProjectWorkspace(
                        id: "ledger-svc",
                        name: "ledger-svc",
                        pathDisplay: "~/code/ledger-svc",
                        workspaceUri: "file:///Users/alex/code/ledger-svc",
                        runtime: .macBookPro,
                        hostName: "MacBook Pro",
                        activeBranch: "main",
                        originInstanceUuid: instance
                    ),
                ]
            ),
        ])

        // The start before this one leaves the name of the computer behind.
        await store(secrets: secrets, preferences: preferences, directory: directory)
            .hydratePersistedHostProjectionsIfNeeded(savedCredentials: credentials)

        let cold = store(secrets: secrets, preferences: preferences, directory: directory)
        cold.prepareFastLaunchSessionState(environment: [:])
        #expect(cold.hasPairedBackend)
        #expect(!cold.isLaunchDataReady)
        // The computer's ion has the color of the ring from the first picture on, never of a computer nobody has asked.
        #expect(cold.shownHostStatus(for: cold.selectedHostScope).state == .trying)

        #expect(await cold.hydrateForLaunch() != nil)
        #expect(cold.isLaunchDataReady)
        #expect(cold.shownHostStatus(for: cold.selectedHostScope).state == .trying)
        cold.isDeviceNetworkReachable = false
        #expect(cold.shownHostStatus(for: cold.selectedHostScope).state == .offline)
        #expect(cold.summaries.map(\.cascadeId) == ["cid-launch-1"])
        let project = try #require(cold.defaultProject(in: cold.projects.filter { !$0.isNoProject }))
        #expect(project.name == "ledger-svc")
        #expect(project.defaultBranchName == "main")
    }

    @Test
    func itIsTrueAsWellWhenTheCredentialsAreGone() async {
        let directory = temporaryDirectory()
        defer { try? FileManager.default.removeItem(at: directory) }
        let secrets = InMemorySecretStore()
        let preferences = InMemoryPreferencesStore()
        await store(secrets: secrets, preferences: preferences, directory: directory)
            .hydratePersistedHostProjectionsIfNeeded(savedCredentials: credentials)

        let cold = store(secrets: secrets, preferences: preferences, directory: directory)
        cold.prepareFastLaunchSessionState(environment: [:])
        #expect(cold.hasPairedBackend)
        #expect(!cold.isLaunchDataReady)
        #expect(await cold.hydrateForLaunch() == nil)
        #expect(cold.isLaunchDataReady)
        #expect(!cold.hasPairedBackend)
    }
}
