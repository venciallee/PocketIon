import XCTest
@testable import AntigravityData

/// Kotlin twin: `StoredErrorWordsTest`.
final class PocketIonStoredErrorWordsTests: XCTestCase {
    private let en = AppLanguage.english
    private let zh = AppLanguage.zhHans

    private func why(_ note: String?, _ language: AppLanguage = .english, computer: String? = "MacBook Pro") -> String? {
        PocketIonStoredErrorWords.why(note, computer: computer, language)
    }

    private func line(_ note: String?, _ language: AppLanguage = .english) -> String {
        PocketIonStoredErrorWords.line(note, computer: "MacBook Pro", language)
    }

    func testAReasonNamesTheComputer() {
        XCTAssertEqual(why("Host is offline"), "MacBook Pro is offline")
        XCTAssertEqual(why("Host is offline", zh), "MacBook Pro 已离线")
        XCTAssertEqual(why("HTTP 503: Selected Antigravity Desktop host is offline"), "MacBook Pro is offline")
        XCTAssertEqual(
            why("Antigravity Desktop is offline or disconnected. Ensure it is open.", zh, computer: nil),
            "你的电脑已离线"
        )
        // The note knows which computer was asked.
        XCTAssertEqual(why("dev-mac is offline"), "dev-mac is offline")
        XCTAssertEqual(
            why("Request timed out (504). Check whether it arrived before retrying."),
            "MacBook Pro didn’t answer"
        )
        XCTAssertEqual(why("HTTP 504", zh), "MacBook Pro 没有回应")
    }

    func testTheRequestKeepsItsLineWithoutAReason() {
        XCTAssertEqual(why("Host offline (failed after 5 retries)"), "MacBook Pro is offline")
        XCTAssertEqual(why("Send timed out while reconnecting"), "It waited too long")
        XCTAssertEqual(
            PocketIonStoredErrorWords.unanswered("Could not approve pending action", computer: "MacBook Pro", en),
            "Couldn’t answer the request"
        )
        XCTAssertEqual(
            PocketIonStoredErrorWords.unanswered("Host is offline", computer: "MacBook Pro", zh),
            "无法回应这条请求 · MacBook Pro 已离线"
        )
        XCTAssertEqual(
            PocketIonStoredErrorWords.unanswered("HTTP 403", computer: "MacBook Pro", en),
            "Couldn’t answer the request · MacBook Pro refused access"
        )
    }

    func testARefusalStaysARefusal() {
        for code in [401, 403] {
            XCTAssertEqual(why("HTTP \(code)"), "MacBook Pro refused access")
            XCTAssertEqual(why("HTTP \(code): forbidden", zh), "MacBook Pro 拒绝了访问")
            XCTAssertEqual(why("HTTP \(code)", computer: "Cloud"), PocketIonWords.googleSignInExpired(en))
        }
        XCTAssertEqual(why("Unauthorized (401/403)"), "MacBook Pro refused access")
    }

    func testNoCodeAndNoHostReachesTheScreen() {
        let notes = [
            "HTTP 500", "HTTP 500: Unknown error",
            "HTTP 404: This conversation was not found on this host (session not found).",
            "This conversation was not found on this host. Tap Retry or start a new chat.",
            "HTTP 409: The approval changed. Review the current request on Desktop.",
            "HTTP 409: Approval host changed",
            "Could not verify the pending command (host timed out). Tap Allow to retry.",
            "This approval was already resolved on Desktop.",
        ]
        for note in notes {
            for language in [en, zh] {
                let said = why(note, language) ?? ""
                for wrong in ["HTTP", "host", "Desktop", "session", "chat"] {
                    XCTAssertFalse(said.contains(wrong), "\(note) -> \(said)")
                }
                XCTAssertFalse(said.isEmpty, note)
            }
        }
        XCTAssertEqual(why(notes[2], zh), "MacBook Pro 上已经没有这个对话")
        XCTAssertEqual(why(notes.last), "Already answered on MacBook Pro")
    }

    func testWhatTheComputerWroteStays() {
        XCTAssertEqual(why("HTTP 500: disk is full"), "disk is full")
        XCTAssertEqual(why("disk is full", zh), "disk is full")
        XCTAssertNil(why(nil))
        XCTAssertNil(why("Message dispatch failed"))
        XCTAssertNil(why("Could not approve pending action"))
    }

    func testTheLineSaysWhatDidntWork() {
        XCTAssertEqual(line("Failed to send message: No internet connection"), "Couldn’t send · No internet connection")
        XCTAssertEqual(line("Failed to send message: No internet connection", zh), "无法发送 · 无网络连接")
        XCTAssertEqual(line("Failed to send message."), "Couldn’t send")
        XCTAssertEqual(line("Approval failed: disk is full"), "Couldn’t answer the request · disk is full")
        XCTAssertEqual(line("Approval failed: HTTP 504", zh), "无法回应这条请求 · MacBook Pro 没有回应")
        XCTAssertEqual(line("Could not load trajectory steps. Tap Retry to reload."), "Couldn’t load the messages")
        XCTAssertEqual(line("Could not load trajectory steps. Tap Retry to reload.", zh), "无法加载消息")
    }
}
