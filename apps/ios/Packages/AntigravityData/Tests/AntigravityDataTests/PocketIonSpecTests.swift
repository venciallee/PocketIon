// Made from specs/ue/ue-spec.json by scripts/render-ue-spec.py. Don't edit: change the JSON and run the script.

import Foundation
import XCTest
@testable import AntigravityData

final class PocketIonSpecTests: XCTestCase {
    func testAgo() {
        let cases: [(Int, Int, Int, PocketIonTime.Style, AppLanguage, String)] = [
            (1773134970, 1773135000, 0, .row, .english, "now"),
            (1773134970, 1773135000, 0, .row, .zhHans, "刚刚"),
            (1773134970, 1773135000, 0, .line, .english, "just now"),
            (1773134970, 1773135000, 0, .line, .zhHans, "刚刚"),
            (1773134970, 1773135000, 0, .voice, .english, "just now"),
            (1773134970, 1773135000, 0, .voice, .zhHans, "刚刚"),
            (1773135060, 1773135000, 0, .row, .english, "now"),
            (1773135060, 1773135000, 0, .row, .zhHans, "刚刚"),
            (1773135060, 1773135000, 0, .line, .english, "just now"),
            (1773135060, 1773135000, 0, .line, .zhHans, "刚刚"),
            (1773135060, 1773135000, 0, .voice, .english, "just now"),
            (1773135060, 1773135000, 0, .voice, .zhHans, "刚刚"),
            (1773134940, 1773135000, 0, .row, .english, "1m"),
            (1773134940, 1773135000, 0, .row, .zhHans, "1 分钟前"),
            (1773134940, 1773135000, 0, .line, .english, "1m ago"),
            (1773134940, 1773135000, 0, .line, .zhHans, "1 分钟前"),
            (1773134940, 1773135000, 0, .voice, .english, "1 minute ago"),
            (1773134940, 1773135000, 0, .voice, .zhHans, "1 分钟前"),
            (1773134700, 1773135000, 0, .row, .english, "5m"),
            (1773134700, 1773135000, 0, .row, .zhHans, "5 分钟前"),
            (1773134700, 1773135000, 0, .line, .english, "5m ago"),
            (1773134700, 1773135000, 0, .line, .zhHans, "5 分钟前"),
            (1773134700, 1773135000, 0, .voice, .english, "5 minutes ago"),
            (1773134700, 1773135000, 0, .voice, .zhHans, "5 分钟前"),
            (1773131400, 1773135000, 0, .row, .english, "1h"),
            (1773131400, 1773135000, 0, .row, .zhHans, "1 小时前"),
            (1773131400, 1773135000, 0, .line, .english, "1h ago"),
            (1773131400, 1773135000, 0, .line, .zhHans, "1 小时前"),
            (1773131400, 1773135000, 0, .voice, .english, "1 hour ago"),
            (1773131400, 1773135000, 0, .voice, .zhHans, "1 小时前"),
            (1773101400, 1773135000, 0, .row, .english, "9h"),
            (1773101400, 1773135000, 0, .row, .zhHans, "9 小时前"),
            (1773101400, 1773135000, 0, .line, .english, "9h ago"),
            (1773101400, 1773135000, 0, .line, .zhHans, "9 小时前"),
            (1773101400, 1773135000, 0, .voice, .english, "9 hours ago"),
            (1773101400, 1773135000, 0, .voice, .zhHans, "9 小时前"),
            (1773100200, 1773135000, 0, .row, .english, "9h"),
            (1773100200, 1773135000, 0, .row, .zhHans, "9 小时前"),
            (1773100200, 1773135000, 0, .line, .english, "9h ago"),
            (1773100200, 1773135000, 0, .line, .zhHans, "9 小时前"),
            (1773100200, 1773135000, 0, .voice, .english, "9 hours ago"),
            (1773100200, 1773135000, 0, .voice, .zhHans, "9 小时前"),
            (1773090000, 1773135000, 0, .row, .english, "Yesterday"),
            (1773090000, 1773135000, 0, .row, .zhHans, "昨天"),
            (1773090000, 1773135000, 0, .line, .english, "yesterday"),
            (1773090000, 1773135000, 0, .line, .zhHans, "昨天"),
            (1773090000, 1773135000, 0, .voice, .english, "yesterday"),
            (1773090000, 1773135000, 0, .voice, .zhHans, "昨天"),
            (1773043200, 1773135000, 0, .row, .english, "Yesterday"),
            (1773043200, 1773135000, 0, .row, .zhHans, "昨天"),
            (1773043200, 1773135000, 0, .line, .english, "yesterday"),
            (1773043200, 1773135000, 0, .line, .zhHans, "昨天"),
            (1773043200, 1773135000, 0, .voice, .english, "yesterday"),
            (1773043200, 1773135000, 0, .voice, .zhHans, "昨天"),
            (1773100200, 1773101400, 0, .row, .english, "20m"),
            (1773100200, 1773101400, 0, .row, .zhHans, "20 分钟前"),
            (1773100200, 1773101400, 0, .line, .english, "20m ago"),
            (1773100200, 1773101400, 0, .line, .zhHans, "20 分钟前"),
            (1773100200, 1773101400, 0, .voice, .english, "20 minutes ago"),
            (1773100200, 1773101400, 0, .voice, .zhHans, "20 分钟前"),
            (1773010800, 1773135000, 0, .row, .english, "2d"),
            (1773010800, 1773135000, 0, .row, .zhHans, "2 天前"),
            (1773010800, 1773135000, 0, .line, .english, "2d ago"),
            (1773010800, 1773135000, 0, .line, .zhHans, "2 天前"),
            (1773010800, 1773135000, 0, .voice, .english, "2 days ago"),
            (1773010800, 1773135000, 0, .voice, .zhHans, "2 天前"),
            (1772618400, 1773135000, 0, .row, .english, "6d"),
            (1772618400, 1773135000, 0, .row, .zhHans, "6 天前"),
            (1772618400, 1773135000, 0, .line, .english, "6d ago"),
            (1772618400, 1773135000, 0, .line, .zhHans, "6 天前"),
            (1772618400, 1773135000, 0, .voice, .english, "6 days ago"),
            (1772618400, 1773135000, 0, .voice, .zhHans, "6 天前"),
            (1772532000, 1773135000, 0, .row, .english, "Mar 3"),
            (1772532000, 1773135000, 0, .row, .zhHans, "3月3日"),
            (1772532000, 1773135000, 0, .line, .english, "Mar 3"),
            (1772532000, 1773135000, 0, .line, .zhHans, "3月3日"),
            (1772532000, 1773135000, 0, .voice, .english, "March 3"),
            (1772532000, 1773135000, 0, .voice, .zhHans, "3月3日"),
            (1767607200, 1773135000, 0, .row, .english, "Jan 5"),
            (1767607200, 1773135000, 0, .row, .zhHans, "1月5日"),
            (1767607200, 1773135000, 0, .line, .english, "Jan 5"),
            (1767607200, 1773135000, 0, .line, .zhHans, "1月5日"),
            (1767607200, 1773135000, 0, .voice, .english, "January 5"),
            (1767607200, 1773135000, 0, .voice, .zhHans, "1月5日"),
            (1766138400, 1773135000, 0, .row, .english, "Dec 19, 2025"),
            (1766138400, 1773135000, 0, .row, .zhHans, "2025年12月19日"),
            (1766138400, 1773135000, 0, .line, .english, "Dec 19, 2025"),
            (1766138400, 1773135000, 0, .line, .zhHans, "2025年12月19日"),
            (1766138400, 1773135000, 0, .voice, .english, "December 19, 2025"),
            (1766138400, 1773135000, 0, .voice, .zhHans, "2025年12月19日"),
            (1709208000, 1773135000, 0, .row, .english, "Feb 29, 2024"),
            (1709208000, 1773135000, 0, .row, .zhHans, "2024年2月29日"),
            (1709208000, 1773135000, 0, .line, .english, "Feb 29, 2024"),
            (1709208000, 1773135000, 0, .line, .zhHans, "2024年2月29日"),
            (1709208000, 1773135000, 0, .voice, .english, "February 29, 2024"),
            (1709208000, 1773135000, 0, .voice, .zhHans, "2024年2月29日"),
            (1772989200, 1773135000, 28800, .row, .english, "Yesterday"),
            (1772989200, 1773135000, 28800, .row, .zhHans, "昨天"),
            (1772989200, 1773135000, 28800, .line, .english, "yesterday"),
            (1772989200, 1773135000, 28800, .line, .zhHans, "昨天"),
            (1772989200, 1773135000, 28800, .voice, .english, "yesterday"),
            (1772989200, 1773135000, 28800, .voice, .zhHans, "昨天"),
            (1772982000, 1773135000, 28800, .row, .english, "2d"),
            (1772982000, 1773135000, 28800, .row, .zhHans, "2 天前"),
            (1772982000, 1773135000, 28800, .line, .english, "2d ago"),
            (1772982000, 1773135000, 28800, .line, .zhHans, "2 天前"),
            (1772982000, 1773135000, 28800, .voice, .english, "2 days ago"),
            (1772982000, 1773135000, 28800, .voice, .zhHans, "2 天前"),
            (1773025200, 1773135000, -25200, .row, .english, "2d"),
            (1773025200, 1773135000, -25200, .row, .zhHans, "2 天前"),
            (1773025200, 1773135000, -25200, .line, .english, "2d ago"),
            (1773025200, 1773135000, -25200, .line, .zhHans, "2 天前"),
            (1773025200, 1773135000, -25200, .voice, .english, "2 days ago"),
            (1773025200, 1773135000, -25200, .voice, .zhHans, "2 天前"),
        ]
        for (then, now, offset, style, language, expected) in cases {
            XCTAssertEqual(PocketIonTime.ago(thenSeconds: then, nowSeconds: now, utcOffsetSeconds: offset, style: style, language), expected)
        }
    }

    func testClockAndTook() {
        XCTAssertEqual(PocketIonTime.clock(0), "0:00")
        XCTAssertEqual(PocketIonTime.clock(42), "0:42")
        XCTAssertEqual(PocketIonTime.clock(372), "6:12")
        XCTAssertEqual(PocketIonTime.clock(3599), "59:59")
        XCTAssertEqual(PocketIonTime.clock(3849), "1:04:09")
        XCTAssertEqual(PocketIonTime.took(0, .english), "0s")
        XCTAssertEqual(PocketIonTime.took(0, .zhHans), "0 秒")
        XCTAssertEqual(PocketIonTime.took(0, style: .voice, .english), "0 seconds")
        XCTAssertEqual(PocketIonTime.took(0, style: .voice, .zhHans), "0 秒")
        XCTAssertEqual(PocketIonTime.took(1, .english), "1s")
        XCTAssertEqual(PocketIonTime.took(1, .zhHans), "1 秒")
        XCTAssertEqual(PocketIonTime.took(1, style: .voice, .english), "1 second")
        XCTAssertEqual(PocketIonTime.took(1, style: .voice, .zhHans), "1 秒")
        XCTAssertEqual(PocketIonTime.took(42, .english), "42s")
        XCTAssertEqual(PocketIonTime.took(42, .zhHans), "42 秒")
        XCTAssertEqual(PocketIonTime.took(42, style: .voice, .english), "42 seconds")
        XCTAssertEqual(PocketIonTime.took(42, style: .voice, .zhHans), "42 秒")
        XCTAssertEqual(PocketIonTime.took(60, .english), "1m")
        XCTAssertEqual(PocketIonTime.took(60, .zhHans), "1 分钟")
        XCTAssertEqual(PocketIonTime.took(60, style: .voice, .english), "1 minute")
        XCTAssertEqual(PocketIonTime.took(60, style: .voice, .zhHans), "1 分钟")
        XCTAssertEqual(PocketIonTime.took(372, .english), "6m")
        XCTAssertEqual(PocketIonTime.took(372, .zhHans), "6 分钟")
        XCTAssertEqual(PocketIonTime.took(372, style: .voice, .english), "6 minutes")
        XCTAssertEqual(PocketIonTime.took(372, style: .voice, .zhHans), "6 分钟")
        XCTAssertEqual(PocketIonTime.took(3600, .english), "1h")
        XCTAssertEqual(PocketIonTime.took(3600, .zhHans), "1 小时")
        XCTAssertEqual(PocketIonTime.took(3600, style: .voice, .english), "1 hour")
        XCTAssertEqual(PocketIonTime.took(3600, style: .voice, .zhHans), "1 小时")
        XCTAssertEqual(PocketIonTime.took(3849, .english), "1h 4m")
        XCTAssertEqual(PocketIonTime.took(3849, .zhHans), "1 小时 4 分钟")
        XCTAssertEqual(PocketIonTime.took(3849, style: .voice, .english), "1 hour 4 minutes")
        XCTAssertEqual(PocketIonTime.took(3849, style: .voice, .zhHans), "1 小时 4 分钟")
        XCTAssertEqual(PocketIonTime.took(7200, .english), "2h")
        XCTAssertEqual(PocketIonTime.took(7200, .zhHans), "2 小时")
        XCTAssertEqual(PocketIonTime.took(7200, style: .voice, .english), "2 hours")
        XCTAssertEqual(PocketIonTime.took(7200, style: .voice, .zhHans), "2 小时")
    }

    func testATimeThatIsMissingOrInTheFutureShowsNothing() {
        func shown(_ then: Int, _ now: Int, _ style: PocketIonTime.Style) -> String? {
            PocketIonTime.agoOrNil(Date(timeIntervalSince1970: Double(then)), now: Date(timeIntervalSince1970: Double(now)), timeZone: TimeZone(secondsFromGMT: 0)!, style: style, .english)
        }
        XCTAssertNil(PocketIonTime.agoOrNil(nil, .english))
        XCTAssertNil(PocketIonTime.agoOrNil(.distantPast, .english))
        XCTAssertNil(PocketIonTime.agoOrNil(.distantFuture, .english))
        XCTAssertEqual(shown(0, 1773135000, .line), nil)
        XCTAssertEqual(shown(-86400, 1773135000, .line), nil)
        XCTAssertEqual(shown(1773135060, 1773135000, .line), "just now")
        XCTAssertEqual(shown(1773135061, 1773135000, .line), nil)
        XCTAssertEqual(shown(1773100200, 1773101400, .line), "20m ago")
        XCTAssertEqual(shown(1773134970, 1773135000, .line), "just now")
        XCTAssertEqual(shown(1773134970, 1773135060, .line), "1m ago")
        XCTAssertEqual(PocketIonTime.tookOrNil(milliseconds: nil, .english), nil)
        XCTAssertEqual(PocketIonTime.tookOrNil(milliseconds: nil, .zhHans), nil)
        XCTAssertEqual(PocketIonTime.tookOrNil(milliseconds: -1, .english), nil)
        XCTAssertEqual(PocketIonTime.tookOrNil(milliseconds: -1, .zhHans), nil)
        XCTAssertEqual(PocketIonTime.tookOrNil(milliseconds: 0, .english), nil)
        XCTAssertEqual(PocketIonTime.tookOrNil(milliseconds: 0, .zhHans), nil)
        XCTAssertEqual(PocketIonTime.tookOrNil(milliseconds: 450, .english), "1s")
        XCTAssertEqual(PocketIonTime.tookOrNil(milliseconds: 450, .zhHans), "1 秒")
        XCTAssertEqual(PocketIonTime.tookOrNil(milliseconds: 2400, .english), "2s")
        XCTAssertEqual(PocketIonTime.tookOrNil(milliseconds: 2400, .zhHans), "2 秒")
        XCTAssertEqual(PocketIonTime.tookOrNil(milliseconds: 59999, .english), "59s")
        XCTAssertEqual(PocketIonTime.tookOrNil(milliseconds: 59999, .zhHans), "59 秒")
        XCTAssertEqual(PocketIonTime.tookOrNil(milliseconds: 372000, .english), "6m")
        XCTAssertEqual(PocketIonTime.tookOrNil(milliseconds: 372000, .zhHans), "6 分钟")
    }

    func testTheFirstStateThatIsTrue() {
        XCTAssertEqual(PocketIonConversationState.of(needsYou: true, running: true, failed: true, unread: true, connected: true), .needsYou)
        XCTAssertEqual(PocketIonConversationState.of(needsYou: false, running: true, failed: true, unread: true, connected: true), .running)
        XCTAssertEqual(PocketIonConversationState.of(needsYou: false, running: false, failed: true, unread: true, connected: true), .failed)
        XCTAssertEqual(PocketIonConversationState.of(needsYou: false, running: false, failed: false, unread: true, connected: true), .unread)
        XCTAssertEqual(PocketIonConversationState.of(needsYou: false, running: false, failed: false, unread: false, connected: true), .read)
        XCTAssertEqual(PocketIonConversationState.of(needsYou: true, running: false, failed: false, unread: false, connected: false), .notConnected)
        XCTAssertEqual(PocketIonConversationState.of(needsYou: false, running: false, failed: false, unread: true, connected: false), .unread)
        XCTAssertEqual(PocketIonConversationState.needsYou.accent, .amber)
        XCTAssertEqual(PocketIonConversationState.running.accent, nil)
        XCTAssertEqual(PocketIonConversationState.failed.accent, .coral)
        XCTAssertEqual(PocketIonConversationState.unread.accent, .emerald)
        XCTAssertEqual(PocketIonConversationState.read.accent, nil)
        XCTAssertEqual(PocketIonConversationState.notConnected.accent, nil)
    }
}
