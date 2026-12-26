import XCTest
@testable import AntigravityData

/// The same cases as `ConversationPlaceTest.kt`.
final class ConversationPlaceTests: XCTestCase {
    private let now = Date(timeIntervalSince1970: 1_773_135_000)
    private let utc = TimeZone(secondsFromGMT: 0)!

    private func hoursAgo(_ hours: Double) -> Date { now.addingTimeInterval(-hours * 3_600) }

    private func text(
        _ place: ConversationPlace,
        _ language: AppLanguage = .english,
        style: PocketIonTime.Style = .line
    ) -> String {
        place.statusText(now: now, timeZone: utc, language, style: style)
    }

    func testOnline() {
        let here = ConversationPlace(state: .online, isCloud: false, lastSeen: hoursAgo(1))
        XCTAssertEqual(text(here), "Online · This computer")
        XCTAssertEqual(text(here, .zhHans), "在线 · 这台电脑")
        XCTAssertEqual(text(ConversationPlace(state: .online, isCloud: true)), "Online")
        XCTAssertFalse(here.showsReconnect)
    }

    func testOfflineSaysWhenItWasLastSeen() {
        let away = ConversationPlace(state: .offline, isCloud: false, lastSeen: hoursAgo(2))
        XCTAssertEqual(text(away), "Offline · Last seen 2h ago")
        XCTAssertEqual(text(away, .zhHans), "离线 · 2 小时前在线")
        XCTAssertEqual(text(away, style: .voice), "Offline · Last seen 2 hours ago")
        XCTAssertEqual(
            text(ConversationPlace(state: .offline, isCloud: false, lastSeen: hoursAgo(30))),
            "Offline · Last seen yesterday"
        )
        XCTAssertTrue(away.showsReconnect)
    }

    func testOfflineAloneWhenNobodyKnowsSinceWhen() {
        for unknown in [nil, Date(timeIntervalSince1970: 0), hoursAgo(-1)] {
            let away = ConversationPlace(state: .offline, isCloud: false, lastSeen: unknown)
            XCTAssertEqual(text(away), "Offline")
            XCTAssertEqual(text(away, .zhHans), "离线")
        }
    }

    func testReconnecting() {
        let place = ConversationPlace(state: .reconnecting, isCloud: false, lastSeen: hoursAgo(1))
        XCTAssertEqual(text(place), "Reconnecting")
        XCTAssertEqual(text(place, .zhHans), "正在重连")
        XCTAssertTrue(place.showsReconnect)
    }

    func testLastSeenIsTheNewestTimeWeKnow() {
        let zero = Date(timeIntervalSince1970: 0)
        XCTAssertEqual(
            ConversationPlace.lastSeen(now: now, [hoursAgo(2), hoursAgo(1), nil, zero, hoursAgo(-1)]),
            hoursAgo(1)
        )
        XCTAssertNil(ConversationPlace.lastSeen(now: now, [nil, zero]))
    }

    func testALongBranchBreaksAndLosesNothing() {
        let branch = "feature/payments-ledger-rate-limiter-with-token-bucket-retry"
        XCTAssertEqual(branch.count, 60)
        let shown = ConversationPlace.breakable(branch)
        XCTAssertEqual(shown.replacingOccurrences(of: "\u{200B}", with: ""), branch)
        XCTAssertTrue(shown.hasPrefix("feature/\u{200B}payments-\u{200B}ledger-\u{200B}"))
        XCTAssertFalse(shown.hasSuffix("\u{200B}"))
    }

    func testBreaksOnlyWhereSomethingFollows() {
        XCTAssertEqual(ConversationPlace.breakable("a//b"), "a//\u{200B}b")
        XCTAssertEqual(ConversationPlace.breakable("src/"), "src/")
        XCTAssertEqual(ConversationPlace.breakable("~\\code\\ledger"), "~\\\u{200B}code\\\u{200B}ledger")
        XCTAssertEqual(ConversationPlace.breakable("a- b"), "a- b")
        XCTAssertEqual(ConversationPlace.breakable("a/\u{200B}b"), "a/\u{200B}b")
        XCTAssertEqual(ConversationPlace.breakable("main"), "main")
        XCTAssertEqual(ConversationPlace.breakable(""), "")
    }
}
