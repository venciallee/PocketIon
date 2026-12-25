import Foundation
import Testing
@testable import AntigravityData

/// Events only: no web view, no network, nobody signs in. The same cases as `CloudRelaySignInPageTest.kt`.
struct CloudRelaySignInPageTests {
    private typealias Stage = CloudRelaySignInPage.Stage
    private typealias Event = CloudRelaySignInPage.Event

    private let relay = "antigravity.google.com"
    private let google = "accounts.google.com"
    private let company = "login.example.com"
    private static let uuid = "0f0f0f0f-1a1a-2b2b-3c3c-4d4d4d4d4d4d"

    /// Plays events, each at its time.
    private func after(_ events: [(TimeInterval, Event)]) -> CloudRelaySignInPage {
        events.reduce(CloudRelaySignInPage(startHost: relay, now: 0)) { page, step in page.on(step.1, now: step.0) }
    }

    private var onGoogle: [(TimeInterval, Event)] {
        [(0.1, .started(relay)), (0.2, .started(google)), (0.9, .committed(google)), (1.2, .loaded(google))]
    }

    @Test func opensThenSaysThatItIsStillOpening() {
        let page = after([(0.1, .started(relay))])
        #expect(page.stage(0) == .opening)
        #expect(page.nextChange(after: 0.1) == 5)
        #expect(page.stage(4.999) == .opening)
        #expect(page.stage(5) == .stillOpening)
        #expect(page.nextChange(after: 5) == nil)
    }

    @Test func aRestartWithoutAnErrorKeepsTheClock() {
        let page = after([(0.1, .started(relay)), (3, .stopped), (3.1, .started(relay))])
        #expect(page.stage(5) == .stillOpening)
    }

    @Test func googleAndACompanysOwnSignInAreThePage() {
        #expect(after(onGoogle).stage(1.2) == .page)
        let page = after(onGoogle + [(9, .started(company)), (9.4, .committed(company))])
        #expect(page.stage(9.4) == .page)
        #expect(page.nextChange(after: 9.4) == nil)
    }

    @Test func aReloadOfThePageKeepsIt() {
        let page = after(onGoogle + [(9, .started(google))])
        #expect(page.stage(9) == .page)
        #expect(page.stage(60) == .page)
    }

    @Test func signedInAsSoonAsTheWayBackBeginsAndLaterWithContinue() {
        let page = after(onGoogle + [(20, .cookies(areThere: true)), (20.5, .started(relay))])
        #expect(page.stage(20.5) == .signedIn)
        #expect(page.nextChange(after: 20.5) == 26.5)

        let there = page.on(.committed(relay), now: 20.6).on(.loaded(relay), now: 21).on(.cookies(areThere: true), now: 21.1)
        #expect(there.stage(26.499) == .signedIn)
        #expect(there.stage(26.5) == .signedInContinue)
        #expect(there.nextChange(after: 26.5) == nil)
    }

    @Test func cookiesCountOnlyOnTheRelay() {
        #expect(after(onGoogle + [(2, .cookies(areThere: true))]).stage(60) == .page)
        #expect(after([(0.1, .cookies(areThere: true)), (0.2, .started(relay))]).stage(0.2) == .opening)
    }

    @Test func oldCookiesAreForgottenWhenGoogleAsks() {
        let onRelay = after([(0.1, .started(relay)), (0.5, .committed(relay)), (0.6, .cookies(areThere: true))])
        #expect(onRelay.stage(0.6) == .signedIn)
        let leaving = onRelay.on(.started(google), now: 0.7)
        #expect(leaving.stage(0.7) == .opening)
        let asked = leaving.on(.committed(google), now: 0.9)
        #expect(asked.stage(0.9) == .page)
        #expect(asked.on(.started(relay), now: 30).stage(30) == .returning)
    }

    @Test func theComputersPageShowsOnlyWhenNothingElseHelps() {
        let page = after([(0.1, .started(relay)), (0.5, .committed(relay))])
        #expect(page.stage(3.6) == .opening)
        let loaded = page.on(.loaded(relay), now: 1)
        #expect(loaded.nextChange(after: 1) == 4)
        #expect(loaded.stage(3.999) == .opening)
        #expect(loaded.stage(4) == .page)
        // Cookies that come after all take over.
        #expect(loaded.on(.cookies(areThere: true), now: 8).stage(8) == .signedIn)
    }

    @Test func stuckCountsFromTheEndOfTheLoadAlsoWhenItIsStillOpening() {
        let page = after([(0.1, .started(relay)), (4, .committed(relay)), (4.5, .loaded(relay))])
        #expect(page.nextChange(after: 4.5) == 5)
        #expect(page.stage(5) == .stillOpening)
        #expect(page.nextChange(after: 5) == 7.5)
        #expect(page.stage(7.5) == .page)
    }

    @Test func theWayToGoogleStaysCoveredUntilItIsThere() {
        let shown = after([(0.1, .started(relay)), (0.5, .committed(relay)), (1, .loaded(relay))])
        #expect(shown.stage(9) == .page)
        let leaving = shown.on(.started(google), now: 9)
        #expect(leaving.stage(9) == .opening)
        // The cover came back, so it waits anew.
        #expect(leaving.nextChange(after: 9) == 14)
        #expect(leaving.on(.committed(google), now: 9.5).stage(9.5) == .page)
    }

    @Test func backFromGoogleItDoesntSayOpeningGoogle() {
        let back = after(onGoogle + [(30, .started(relay))])
        #expect(back.stage(30) == .returning)
        #expect(back.stage(35) == .stillOpening)
        #expect(back.on(.stopped, now: 30.5).stage(30.5) == .page)
    }

    @Test func anErrorThenRetry() {
        let page = after([(0.1, .started(relay)), (15, .failed(code: " -1001 "))])
        #expect(page.stage(60) == .unreachable)
        #expect(page.failure?.code == "-1001")
        #expect(page.nextChange(after: 15) == nil)

        let again = page.on(.retry, now: 60)
        #expect(again.stage(60) == .opening)
        #expect(again.nextChange(after: 60) == 65)
        #expect(again.failure == nil)
    }

    @Test func itTriesAgainByItself() {
        let page = after(onGoogle + [(2, .started(google)), (9, .failed(code: "ERR_CONNECTION_RESET"))])
        #expect(page.failure?.code == "ERR_CONNECTION_RESET")
        let again = page.on(.started(google), now: 20)
        #expect(again.stage(20) == .opening)
        #expect(again.on(.committed(google), now: 20.5).stage(20.5) == .page)
    }

    @Test func theBrowsersOwnErrorPageIsNeverShown() {
        let page = after([
            (0.1, .started(relay)), (0.5, .failed(code: "-2")), (0.51, .committed(google)), (0.52, .loaded(google)),
        ])
        #expect(page.stage(0.6) == .unreachable)
        #expect(page.address == relay)
    }

    @Test func anEmptyPageIsNoPage() {
        let page = after([(0.1, .committed(nil)), (0.2, .committed(" ")), (0.3, .loaded(nil))])
        #expect(page.stage(0.3) == .opening)
    }

    @Test func continueWithoutCookiesShowsTheRelaysPage() {
        let page = after(onGoogle + [(20, .cookies(areThere: true)), (20.1, .committed(relay)), (27, .nothingToContinue)])
        #expect(page.stage(27) == .page)
        #expect(page.on(.cookies(areThere: true), now: 28).stage(28) == .signedIn)
        #expect(page.on(.started(relay), now: 28).stage(28) == .returning)
    }

    @Test func anotherAccountStartsFromTheBeginning() {
        let page = after(onGoogle + [(5, .cookies(areThere: true)), (6, .reset)])
        #expect(page == CloudRelaySignInPage(startHost: relay, now: 6))
        #expect(page.stage(6) == .opening)
    }

    @Test func theAddressIsThePages() {
        #expect(CloudRelaySignInPage(startHost: "G.co", now: 0).address == "g.co")
        #expect(after([(0.1, .started(relay))]).address == relay)
        let page = after(onGoogle)
        #expect(page.address == google)
        // Not where a link leads: what stands there is still Google's page.
        let leaving = page.on(.started(company), now: 9)
        #expect(leaving.address == google)
        #expect(leaving.on(.committed("Login.Example.com"), now: 9.1).address == company)
    }

    @Test func theAddressStaysWhenItCantBeReached() {
        let failed = after([(0.1, .started(relay)), (0.2, .started(google)), (15, .failed(code: "-1001"))])
        #expect(failed.address == google)
        // The load that was given up says so a moment later.
        #expect(failed.on(.stopped, now: 15.1).address == google)
        #expect(failed.on(.stopped, now: 15.1).stage(15.1) == .unreachable)
        // Retry begins with the first address, a load by itself with its own.
        #expect(failed.on(.retry, now: 20).address == relay)
        #expect(failed.on(.retry, now: 20).on(.started(google), now: 20.1).address == google)
        #expect(failed.on(.started(google), now: 20).address == google)
        // With a page there its address stays, whatever failed.
        #expect(after(onGoogle + [(9, .started(relay)), (24, .failed(code: "-1001"))]).address == google)
    }

    @Test func everythingButThePageHasACover() {
        #expect(Stage.allCases.filter { !$0.hasCover } == [.page])
    }

    @Test func words() {
        typealias Words = CloudRelaySignInWords
        #expect(Words.headline(.opening, .english) == "Opening Google")
        #expect(Words.line(.opening, computer: nil, .zhHans) == "可能需要几秒")
        #expect(Words.headline(.stillOpening, .zhHans) == "还在打开")
        #expect(Words.line(.stillOpening, computer: nil, .english) == "Check your network or your VPN.")
        #expect(Words.headline(.signedIn, .english) == "Signed in")
        #expect(Words.line(.signedIn, computer: "MacBook Pro", .english) == "Connecting to MacBook Pro")
        #expect(Words.line(.signedInContinue, computer: "MacBook Pro", .zhHans) == "正在连接 MacBook Pro")
        #expect(Words.headline(.returning, .english) == nil)
        #expect(Words.line(.returning, computer: "MacBook Pro", .english) == "Connecting to MacBook Pro")
        #expect(Words.headline(.unreachable, .english) == "Google can’t be reached")
        #expect(Words.line(.unreachable, computer: nil, .zhHans) == "请检查网络或 VPN，网络恢复后会自动重试")
        #expect(Words.code("-1001", .english) == "Code -1001")

        let buttons = Stage.allCases.reduce(into: [Stage: String]()) { $0[$1] = Words.button($1, .english) }
        #expect(buttons == [.signedInContinue: "Continue", .unreachable: "Retry"])
        #expect(Stage.allCases.filter { Words.note($0, .english) != nil } == [.opening, .stillOpening])
        for stage in Stage.allCases where stage.hasCover {
            #expect(Words.line(stage, computer: nil, .english) != nil)
            #expect(Words.line(stage, computer: nil, .zhHans) != nil)
        }
    }

    @Test func voiceOverSaysTheWordsAndTheButtonThatCame() {
        typealias Words = CloudRelaySignInWords
        #expect(Words.spoken(.signedInContinue, computer: "MacBook Pro", .english) == "Signed in, Connecting to MacBook Pro")
        #expect(Words.announcement(.signedIn, computer: "MacBook Pro", .english) == "Signed in, Connecting to MacBook Pro")
        // The words stay, so the button is what is new.
        #expect(
            Words.announcement(.signedInContinue, computer: "MacBook Pro", .english)
                == "Signed in, Connecting to MacBook Pro, Continue"
        )
        #expect(Words.announcement(.signedInContinue, computer: nil, .zhHans) == "已登录，正在连接你的电脑，继续")
        #expect(Words.announcement(.returning, computer: nil, .english) == "Connecting to your computer")
        #expect(Words.announcement(.page, computer: "MacBook Pro", .english) == nil)
        #expect(Words.spoken(.page, computer: "MacBook Pro", .english) == nil)
    }

    @Test func theComputerHasItsNameOrIsYours() {
        typealias Words = CloudRelaySignInWords
        #expect(Words.computerName(" Office iMac ") == "Office iMac")
        let standIns = [
            nil, "", " ", "auto", "unpaired", "Desktop", "cloud", "Antigravity", "Antigravity Desktop",
            Self.uuid, "\(Self.uuid)-v2",
        ]
        for name in standIns {
            #expect(Words.computerName(name) == nil, "\(name ?? "nil") is no name")
        }
        #expect(Words.connectingTo(Self.uuid, .english) == "Connecting to your computer")
        #expect(Words.connectingTo(nil, .zhHans) == "正在连接你的电脑")
        #expect(!Words.connectingTo("Antigravity Desktop", .english).contains("Antigravity"))
    }
}
