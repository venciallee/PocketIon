import Foundation
import Observation

/// The color of an ion until it turns into its mark on Home.
public enum LaunchTint: Equatable, Sendable {
    /// The mark's own. sRGB, 0 to 1.
    case own(red: Double, green: Double, blue: Double, opacity: Double)
    /// Of the ring a computer has while the phone still tries it. The ion lies on the launch color, so it takes the phone's
    /// appearance like that one, and not the app's.
    case ring
}

/// The computer's ion in the gap of the ring while it waits.
public struct LaunchWaitingIon: Equatable, Sendable {
    public let tint: LaunchTint
    /// How much later than usual it grows: Home with its computer can come after the first picture.
    public let late: Double
}

/// Everything that is known at go and doesn't change any more: the ring, and which ion lands where and when.
public struct LaunchFlight: Equatable, Sendable {
    public struct Ion: Equatable, Sendable {
        /// The view that shows the mark: rows can still change places on the way.
        public let owner: UUID
        /// Its place on the ring: 0 is only ever the computer's, then the rows from the top.
        public let number: Int
        public fileprivate(set) var kind: LaunchMarkKind
        public fileprivate(set) var tint: LaunchTint
        /// Seconds since the first picture.
        public let landsAt: Double
        /// The mark, from the middle of the screen.
        public let x: Double
        public let y: Double
        /// As in `LaunchWaitingIon`. 0 for a row.
        public let late: Double
    }

    public let ring: LaunchRing
    public let go: Double
    /// Go for Home and its marks, on the clock of `LaunchMotion`: earlier by the time a picture of SwiftUI needs to the
    /// screen. Core Animation's own don't have that way, and a mark would come after its ion.
    public let goAt: Double
    /// The middle of the screen in the page's own space. The page grows out of it.
    public let middle: CGPoint
    public fileprivate(set) var ions: [Ion]

    /// 0 until the mark's ion has arrived. A mark without an ion is there from the start.
    public func markScale(of owner: UUID, sinceGo: Double) -> Double {
        guard let ion = ions.first(where: { $0.owner == owner }) else { return 1 }
        return LaunchPlan.markScale(ion.kind, sinceLanding: go + sinceGo - ion.landsAt)
    }
}

/// The app's first second: the launch picture over the first page, when it goes and what is still on its way.
///
/// It decides, `LaunchPlan` has the numbers, `LaunchOverlay` draws. It runs once in the life of the process and holds
/// nothing afterwards.
@MainActor
@Observable
public final class LaunchMotion {
    /// Seconds on a clock that only goes forward. Core Animation has the same one.
    public typealias Clock = @MainActor () -> Double
    /// Calls back after so many seconds.
    public typealias Alarm = @MainActor (Double, @escaping @MainActor () -> Void) -> Void

    /// What is over the page.
    public enum Cover: Equatable, Sendable {
        /// The launch picture, waiting for the stored data.
        case waiting
        /// The ring opens it.
        case opening
        /// All of it fades, from this moment on.
        case fading(since: Double)
        case gone
    }

    /// What this start shows. It follows the page on top until go: a notification or a link can put another one there.
    public private(set) var show: LaunchShow = .nothing
    public private(set) var cover: Cover
    /// From go until everything stands still, only while the ring opens the page.
    public private(set) var flight: LaunchFlight?
    /// The computer's ion until go. Nil without a computer on the page.
    public private(set) var waitingIon: LaunchWaitingIon?

    @ObservationIgnored public private(set) var page: LaunchPage = .home
    /// On the clock.
    @ObservationIgnored public private(set) var startedAt: Double?
    /// These two in seconds since `startedAt`.
    @ObservationIgnored public private(set) var readyAt: Double?
    @ObservationIgnored public private(set) var go: Double?

    private struct Reported {
        let mark: LaunchMark
        let tint: LaunchTint
    }

    /// The app draws a frame in one, the system puts it on the screen with the next.
    private static let framesToScreen = 2.0

    @ObservationIgnored private let isStaged: Bool
    @ObservationIgnored private let now: Clock
    @ObservationIgnored private let alarm: Alarm
    @ObservationIgnored private var isPictureDrawn = false
    @ObservationIgnored private var isDataReady = false
    @ObservationIgnored private var hasWorkedWithoutWindow = false
    /// The ring turns while it waits. A picture that was only going to fade from the start stands still.
    @ObservationIgnored private var isTurning = false
    @ObservationIgnored private var picture = LaunchRing(startRadius: 0, startLine: 0, reach: 0, go: nil)
    /// The middle of the screen, and where the page begins. Both in the window, like the marks.
    @ObservationIgnored private var middle = CGPoint.zero
    @ObservationIgnored private var origin = CGPoint.zero
    @ObservationIgnored private var frameLength = 0.0
    @ObservationIgnored private var reported: [UUID: Reported] = [:]
    /// When the computer's mark was on the page for the first time.
    @ObservationIgnored private var computerCameAt: Double?
    @ObservationIgnored private var settlers: [CheckedContinuation<Void, Never>] = []
    @ObservationIgnored private var idlers: [CheckedContinuation<Void, Never>] = []
    @ObservationIgnored private var held: (@MainActor () -> Void)?

    /// `isStaged`: verify and showcase scenes and UI tests. They never see it.
    public init(
        isStaged: Bool = false,
        now: @escaping Clock = { ProcessInfo.processInfo.systemUptime },
        alarm: @escaping Alarm = LaunchMotion.sleep
    ) {
        self.isStaged = isStaged
        self.now = now
        self.alarm = alarm
        cover = isStaged ? .gone : .waiting
    }

    /// UI tests set one of these two. An address of a computer in the environment alone is not a test.
    nonisolated public static func isUITest(_ environment: [String: String]) -> Bool {
        environment["ANTIGRAVITY_UITEST_RESET_STATE"] == "1" || environment["ANTIGRAVITY_UITEST_SKIP_TCC_PROMPT"] == "1"
    }

    public static func sleep(_ seconds: Double, then call: @escaping @MainActor () -> Void) {
        Task { @MainActor in
            // Never cancelled, so there is nothing to catch.
            try? await Task.sleep(for: .seconds(seconds))
            call()
        }
    }

    // MARK: What the overlay and Home ask

    /// The overlay is in the tree.
    public var isOverlayShown: Bool { cover != .gone }

    /// Before go. From go on Home takes the finger.
    public var isWaiting: Bool { cover == .waiting }

    /// Seconds since the first picture.
    public var time: Double { startedAt.map { now() - $0 } ?? 0 }

    /// Waits for go. False: nothing was shown, or it is long over.
    public func untilGo() async -> Bool {
        guard isWaiting else { return false }
        await withCheckedContinuation { settlers.append($0) }
        return show != .nothing
    }

    /// Waits until everything stands still; at once when nothing was shown. Work that keeps the main thread busy, like
    /// warming up the keyboard, would stop Home and its marks in the middle of their way.
    public func untilDone() async {
        guard !isDone else { return }
        await withCheckedContinuation { idlers.append($0) }
    }

    /// Does `work` now, or as soon as everything stands still while a launch is on the screen. Of several pieces of work
    /// only the last one is done, so this is for work that writes down how things are now.
    public func whenDone(_ work: @escaping @MainActor () -> Void) {
        guard startedAt != nil, !isDone else {
            work()
            return
        }
        held = work
    }

    private var isDone: Bool { cover == .gone && flight == nil }

    // MARK: What happens

    /// The app works although nobody has opened it: an answer from the Lock Screen or the Watch, a refresh in the
    /// background. Who opens it afterwards finds it running.
    public func worksWithoutWindow() {
        hasWorkedWithoutWindow = true
    }

    /// The overlay appears for the first time. Only the first call counts. `isDataReady`: Home has what is stored.
    public func start(page: LaunchPage, startedInBackground: Bool, reduceMotion: Bool, isDataReady: Bool = false) {
        guard startedAt == nil else { return }
        startedAt = now()
        self.page = page
        show = LaunchShow.of(
            isFirst: true,
            startedInBackground: startedInBackground || hasWorkedWithoutWindow,
            isStaged: isStaged,
            page: page,
            reduceMotion: reduceMotion
        )
        // Not all of that work reads what is stored. Without it Home would first be there without its lists.
        if show == .nothing, hasWorkedWithoutWindow, !startedInBackground, !isStaged, !isDataReady { show = .fade }
        guard show != .nothing else {
            end()
            return
        }
        isTurning = show == .open
        updateWaitingIon()
        watchForPicture(rounds: 2)
    }

    /// The first picture has been drawn, and time starts to count. That can take a while at a cold start: the ring
    /// begins to turn now, not somewhere on its way. `frameLength`: of this screen, in seconds.
    public func firstPicture(frameLength: Double = 1.0 / 60) {
        guard startedAt != nil, go == nil, !isPictureDrawn else { return }
        isPictureDrawn = true
        self.frameLength = frameLength
        startedAt = now()
        if isDataReady { readyAt = 0 }
        advance()
    }

    /// The launch picture's own ring, and the screen it stands in the middle of. `origin` is where the page begins on
    /// it, below the status bar.
    public func measured(screen: CGRect, origin: CGPoint, startRadius: Double, startLine: Double) {
        middle = CGPoint(x: screen.midX, y: screen.midY)
        self.origin = origin
        picture = LaunchRing(
            startRadius: startRadius,
            startLine: startLine,
            reach: hypot(screen.width, screen.height) / 2,
            go: nil,
            startsAfter: PocketIonSpec.Motion.Launch.ringAfter
        )
    }

    /// The stored data is there and Home has its new layout.
    public func dataReady() {
        guard !isDataReady else { return }
        isDataReady = true
        guard startedAt != nil, go == nil else { return }
        readyAt = time
        advance()
    }

    /// Before go another page only changes what is shown at go: it fades with the data, and opens after all if Home is
    /// back by then. After go it ends the motion: what is still on its way is there at once.
    public func pageChanged(to page: LaunchPage) {
        guard page != self.page else { return }
        self.page = page
        updateWaitingIon()
        if isWaiting, isTurning {
            show = page == .other ? .fade : .open
            advance()
        }
        guard flight != nil else { return }
        flight = nil
        if cover == .opening { cover = .fading(since: time) }
        advance()
    }

    public func wentToBackground() {
        guard startedAt != nil, isOverlayShown || flight != nil else { return }
        end()
    }

    /// A mark on Home says where it is. `owner` is the view, because rows can change places before go. After go only its
    /// look can change, not its place.
    public func report(_ mark: LaunchMark, tint: LaunchTint, owner: UUID) {
        if isWaiting {
            if mark.order == 0, computerCameAt == nil { computerCameAt = isPictureDrawn ? time : 0 }
            reported[owner] = Reported(mark: mark, tint: tint)
            updateWaitingIon()
        } else if var flight, let ion = flight.ions.firstIndex(where: { $0.owner == owner }),
                  flight.ions[ion].kind != mark.kind || flight.ions[ion].tint != tint {
            flight.ions[ion].kind = mark.kind
            flight.ions[ion].tint = tint
            self.flight = flight
        }
    }

    /// The mark left the page or the part of it that can be seen.
    public func withdraw(owner: UUID) {
        guard reported.removeValue(forKey: owner) != nil else { return }
        updateWaitingIon()
    }

    // MARK: The clock

    /// Does what is due and sets the alarm for what comes next. Safe to call at any time.
    private func advance() {
        guard isPictureDrawn else { return }
        let time = time
        guard let go else {
            let at = LaunchPlan.goAt(show: show, readyAt: readyAt)
            if time >= at { letGo(at: time) } else { wake(in: at - time) }
            return
        }
        switch cover {
        case .opening where LaunchPlan.isOpen(time - go): cover = .gone
        case .fading(let since) where LaunchPlan.fade(time - since) <= 0: cover = .gone
        default: break
        }
        if flight != nil, LaunchPlan.isDone(time - go) { flight = nil }
        letIdle()

        var next: [Double] = []
        if cover == .opening { next.append(go + PocketIonSpec.Motion.Launch.widen) }
        if case .fading(let since) = cover { next.append(since + PocketIonSpec.Motion.Launch.fade) }
        if flight != nil { next.append(go + LaunchPlan.done) }
        if let soonest = next.min() { wake(in: soonest - time) }
    }

    /// Should no picture ever come, nothing may stay over the page. A busy phone rings this alarm late and draws the
    /// picture right after it, so one round is not enough.
    private func watchForPicture(rounds: Int) {
        alarm(PocketIonSpec.Motion.Launch.latest) { [weak self] in
            guard let self, !isPictureDrawn, go == nil else { return }
            if rounds > 1 { watchForPicture(rounds: rounds - 1) } else { end() }
        }
    }

    private func wake(in seconds: Double) {
        alarm(max(seconds, 0.001)) { [weak self] in self?.advance() }
    }

    private func letGo(at time: Double) {
        go = time
        if show == .open {
            flight = makeFlight(go: time)
            cover = .opening
        } else {
            cover = .fading(since: time)
        }
        letSettle()
        advance()
    }

    private func makeFlight(go: Double) -> LaunchFlight {
        let ring = LaunchRing(
            startRadius: picture.startRadius,
            startLine: picture.startLine,
            reach: picture.reach,
            go: go,
            startsAfter: picture.startsAfter
        )
        let byOrder = Dictionary(reported.map { ($1.mark.order, $0) }, uniquingKeysWith: { first, _ in first })
        let marks = LaunchPlan.ions(byOrder.values.compactMap { reported[$0]?.mark }, page: page)
        let first = marks.first?.order == 0 ? 0 : 1
        let ions = marks.enumerated().compactMap { index, mark -> LaunchFlight.Ion? in
            let x = mark.x - middle.x
            let y = mark.y - middle.y
            guard let owner = byOrder[mark.order], let tint = reported[owner]?.tint,
                  let landsAt = ring.landsAt(x: x, y: y) else { return nil }
            return LaunchFlight.Ion(
                owner: owner,
                number: first + index,
                kind: mark.kind,
                tint: tint,
                landsAt: landsAt,
                x: x,
                y: y,
                late: mark.order == 0 ? computerLate : 0
            )
        }
        return LaunchFlight(
            ring: ring,
            go: go,
            goAt: (startedAt ?? 0) + go - Self.framesToScreen * frameLength,
            middle: CGPoint(x: middle.x - origin.x, y: middle.y - origin.y),
            ions: ions
        )
    }

    /// All of it is gone at once.
    private func end() {
        if go == nil { go = time }
        flight = nil
        cover = .gone
        letSettle()
        letIdle()
    }

    private func letIdle() {
        guard isDone else { return }
        let waiting = idlers
        idlers = []
        waiting.forEach { $0.resume() }
        let work = held
        held = nil
        work?()
    }

    private func letSettle() {
        reported = [:]
        if waitingIon != nil { waitingIon = nil }
        let waiting = settlers
        settlers = []
        waiting.forEach { $0.resume() }
    }

    private var computerLate: Double { max(0, (computerCameAt ?? 0) - PocketIonSpec.Motion.Launch.ionFrom) }

    private func updateWaitingIon() {
        let computer = page == .home ? reported.values.first { $0.mark.order == 0 } : nil
        let ion = computer.map { LaunchWaitingIon(tint: $0.tint, late: computerLate) }
        if waitingIon != ion { waitingIon = ion }
    }
}
