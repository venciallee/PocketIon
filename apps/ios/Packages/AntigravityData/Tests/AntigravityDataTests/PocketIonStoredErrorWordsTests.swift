import XCTest
@testable import AntigravityData

/// Kotlin twin: `StoredErrorWordsTest`.
final class PocketIonStoredErrorWordsTests: XCTestCase {
    private let en = AppLanguage.english
    private let zh = AppLanguage.zhHans

    private func why(
        _ note: String?,
        _ language: AppLanguage = .english,
        computer: String? = "MacBook Pro",
        isCloudRelay: Bool = false
    ) -> String? {
        PocketIonStoredErrorWords.why(note, computer: computer, language, isCloudRelay: isCloudRelay)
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
        XCTAssertEqual(why("dev-mac is offline. Your decision was not sent."), "dev-mac is offline")
        XCTAssertEqual(why("dev-mac is currently offline.", zh), "dev-mac 已离线")
        XCTAssertEqual(
            why("dev-mac is currently offline. Ensure Remote Control is enabled on that machine."),
            "dev-mac is offline"
        )
        XCTAssertEqual(
            why("Your computer is offline. Your decision was not sent.", zh, computer: nil),
            "你的电脑已离线"
        )
        XCTAssertEqual(
            why("All paired Antigravity Desktop hosts are currently offline and this conversation has not been cached on this device yet."),
            "MacBook Pro is offline"
        )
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
        XCTAssertEqual(
            why("Antigravity Cloud denied access (403) while loading: no", computer: "Cloud"),
            PocketIonWords.googleSignInExpired(en)
        )
    }

    func testOverTheRelayItIsTheGoogleSignInThatRanOut() {
        for language in [en, zh] {
            for note in ["HTTP 401", "HTTP 401: Unauthorized", "Unauthorized (401/403)"] {
                XCTAssertEqual(why(note, language, isCloudRelay: true), PocketIonWords.googleSignInExpired(language), note)
            }
        }
        XCTAssertEqual(
            PocketIonStoredErrorWords.line("Approval failed: HTTP 401", computer: "MacBook Pro", en, isCloudRelay: true),
            "Couldn’t answer the request · \(PocketIonWords.googleSignInExpired(en))"
        )
    }

    func testEveryNoteOfTheAppIsSaidInTheWordsOfTheScreen() {
        // The second half is written by the shared code.
        let notes = PocketIonAppNotes.all + [
            "Failed to load trajectory steps", "Check the previous approval before submitting again",
            "Refresh the pending action before continuing", "Reconnect to check the pending action",
            "This request is no longer waiting. Open the conversation to review it.",
            "Approval already in progress", "Send already in progress",
            "Waiting to verify delivery on host before retrying",
        ]
        for note in notes {
            for language in [en, zh] {
                for whole in [note, "Approval failed: \(note)", "Failed to send message: \(note)"] {
                    let said = line(whole, language)
                    XCTAssertFalse(said.isEmpty || said.contains(note), "\(whole) -> \(said)")
                    for wrong in ["host", "Desktop", "server", "verify", "pending"] {
                        XCTAssertFalse(said.contains(wrong), "\(whole) -> \(said)")
                    }
                }
            }
        }
        XCTAssertEqual(
            line("Approval failed: \(PocketIonAppNotes.requestChanged)", zh),
            "无法回应这条请求 · 请求已变化，请查看后再决定。"
        )
        XCTAssertEqual(why(PocketIonAppNotes.reconnectToAnswer), "Reconnect, then answer it")
        XCTAssertEqual(why("HTTP 503: \(PocketIonAppNotes.checkingArrival)", zh), "正在确认是否已送达，然后再重新发送")
        XCTAssertEqual(why(PocketIonAppNotes.cloudUnreachable, zh), "云端没有回应")
        XCTAssertEqual(why("Step 12 not found in 11111111-2222-4333-8444-555555555555"), "It no longer waits for an answer")
        XCTAssertNil(why(PocketIonAppNotes.notCompleted))
    }

    func testTheLineIsNeverEmptyWhenSomethingFailed() {
        for note in ["Unknown error", "Forbidden", PocketIonAppNotes.notCompleted, PocketIonAppNotes.stepsNotLoaded] {
            XCTAssertEqual(line(note), "Couldn’t load the messages", note)
        }
        XCTAssertEqual(line(" "), "")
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
        let database = "The database is offline, run the migration first"
        XCTAssertEqual(why("HTTP 500: \(database)"), database)
        XCTAssertEqual(why("HTTP 500: \(database)", zh), database)
        // A sentence that is made for the screen already.
        let ready = "Couldn’t fork the conversation · MacBook Pro is offline"
        XCTAssertEqual(why(ready), ready)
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

    func testOnlyThatTheComputerIsAwayIsSaidOnce() {
        for note in [
            "Could not load trajectory steps. Tap Retry to reload.",
            "MacBook Pro is offline",
        ] {
            XCTAssertTrue(PocketIonStoredErrorWords.saysOnlyThatTheComputerIsAway(note), note)
        }
        for note in [
            nil, "", "HTTP 401: Unauthorized", "disk is full",
            "Approval failed: MacBook Pro is offline",
            "Failed to send message: MacBook Pro is offline",
            "MacBook Pro is offline. Your decision was not sent.",
        ] {
            XCTAssertFalse(PocketIonStoredErrorWords.saysOnlyThatTheComputerIsAway(note), note ?? "nil")
        }
    }
}
