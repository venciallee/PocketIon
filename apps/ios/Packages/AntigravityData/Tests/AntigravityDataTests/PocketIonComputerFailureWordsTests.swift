import XCTest
@testable import AntigravityData

/// Kotlin twin: `ComputerFailureWordsTest.kt`.
final class PocketIonComputerFailureWordsTests: XCTestCase {
    private struct Said: LocalizedError {
        let errorDescription: String?
    }

    private func en(_ error: Error, computer: String? = "MacBook Pro", isCloudRelay: Bool = false) -> String {
        PocketIonComputerFailureWords.sentence(error, computer: computer, language: .english, isCloudRelay: isCloudRelay)
    }

    private func zh(_ error: Error, computer: String? = "MacBook Pro") -> String {
        PocketIonComputerFailureWords.sentence(error, computer: computer, language: .zhHans)
    }

    private func http(_ statusCode: Int, _ body: String) -> AntigravityRPCError {
        .httpError(statusCode: statusCode, body: body)
    }

    func testARefusalIsAlwaysCalledOne() {
        let expired = AntigravityRPCError.unauthorized("Unauthorized")
        XCTAssertEqual(en(expired, isCloudRelay: true), "Your Google sign-in has expired. Sign in again, then retry.")
        XCTAssertEqual(en(expired), "MacBook Pro refused this device. Check the pairing token or pair again.")
        XCTAssertEqual(zh(expired, computer: nil), "你的电脑拒绝了这台设备。请检查配对令牌或重新配对。")
        XCTAssertEqual(en(http(403, "forbidden")), "MacBook Pro refused access")
        XCTAssertEqual(zh(http(401, "")), "MacBook Pro 拒绝了访问")
        XCTAssertEqual(en(AntigravityRPCError.interactionRejectedDetail(" ")), "MacBook Pro refused this action")
        XCTAssertEqual(en(AntigravityRPCError.interactionRejected), "MacBook Pro refused this action")
    }

    func testSaysThatTheComputerIsOfflineOrDidntAnswer() {
        XCTAssertEqual(en(http(503, "Selected Antigravity Desktop host is offline")), "MacBook Pro is offline")
        XCTAssertEqual(zh(http(400, #"[9,"instance not registered"]"#)), "MacBook Pro 已离线")
        XCTAssertEqual(en(http(504, "deadline exceeded")), "MacBook Pro didn’t answer.")
        XCTAssertEqual(en(http(500, ""), computer: "Desktop"), "Your computer answered with an error.")
        XCTAssertEqual(zh(http(502, "<html>Bad gateway</html>"), computer: nil), "你的电脑返回了错误。")
        XCTAssertEqual(en(Said(errorDescription: "Connection reset by peer")), "MacBook Pro didn’t answer.")
        XCTAssertEqual(en(URLError(.timedOut)), "MacBook Pro didn’t answer.")
        XCTAssertEqual(zh(AntigravityRPCError.invalidEndpoint), "暂时无法连接 MacBook Pro")
        XCTAssertEqual(zh(AntigravityRPCError.invalidEndpoint, computer: nil), "暂时无法连接你的电脑")
    }

    func testPassesOnWhatTheComputerSaidWithoutTheCode() {
        XCTAssertEqual(en(AntigravityRPCError.interactionRejectedDetail("Sidecar is disabled")), "Sidecar is disabled")
        XCTAssertEqual(en(http(500, #"{"message":"disk is full"}"#)), "disk is full")
        XCTAssertEqual(en(Said(errorDescription: "Plan is empty")), "Plan is empty")
        XCTAssertNil(PocketIonComputerFailureWords.computersOwnWords(http(502, "<html>Bad gateway</html>")))
        XCTAssertNil(PocketIonComputerFailureWords.computersOwnWords(http(500, #"[2,"Unknown Error."]"#)))
        for note in ["HTTP 403 [GetTurnDiff]", "HTTP 401 [GetTurnDiff]: ", "ProxyCommand/GetTurnDiff: unauthorized"] {
            XCTAssertNil(PocketIonComputerFailureWords.computersOwnWords(AntigravityRPCError.unauthorized(note)), note)
        }
        XCTAssertEqual(
            PocketIonComputerFailureWords.computersOwnWords(
                AntigravityRPCError.unauthorized(#"HTTP 401 [ListPlugins u=0 key=none ck=-]: [16,"The token was revoked"]"#)
            ),
            "The token was revoked"
        )
    }

    /// Foundation words an error without a message as "The operation couldn’t be completed. (… error 1.)".
    func testNeverShowsTheCodeFoundationMakesUp() {
        struct Silent: Error {}
        XCTAssertEqual(en(Silent()), "MacBook Pro didn’t answer.")
        XCTAssertEqual(zh(NSError(domain: "demo", code: 7)), "MacBook Pro 没有回应。")
        XCTAssertNil(PocketIonComputerFailureWords.computersOwnWords(AntigravityRPCError.unauthorized("Unauthorized (401/403).")))
    }
}
