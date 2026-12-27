import XCTest
@testable import AntigravityData

/// Kotlin twin: `ConnectionErrorWordsTest`.
final class PocketIonConnectionErrorWordsTests: XCTestCase {
    private let en = AppLanguage.english
    private let zh = AppLanguage.zhHans

    private func pairing(
        _ note: String?,
        _ language: AppLanguage = .english,
        computer: String? = "MacBook Pro",
        isOnline: Bool = true
    ) -> String {
        PocketIonConnectionErrorWords.pairing(note, computer: computer, isDeviceNetworkReachable: isOnline, language)
    }

    private func reason(_ note: String?, _ language: AppLanguage = .english) -> String {
        PocketIonConnectionErrorWords.reason(note, isDeviceNetworkReachable: true, requiresCloudSignIn: false, language)
    }

    func testAFailedPairingSaysWhichComputerAndWhy() {
        let cases = [
            ("Connection failed: Could not connect to the server.", PocketIonWords.pairingNoAnswer(en)),
            ("Cloud Relay handshake failed: The request timed out.", PocketIonWords.pairingNoAnswer(en)),
            ("Cloud Relay error (504): upstream", PocketIonWords.pairingNoAnswer(en)),
            ("Authentication rejected (401/403): check x-codeium-csrf-token. no", PocketIonWords.pairingRefused(en)),
            ("Cloud Relay error (400): instance not registered", PocketIonWords.pairingOffline(en)),
            ("Cloud Relay error (503): no reachable instance", PocketIonWords.pairingOffline(en)),
            ("Cloud Relay error (503): try later", PocketIonWords.relayUnavailable(en)),
        ]
        for (note, why) in cases {
            XCTAssertEqual(pairing(note), "Couldn’t connect to MacBook Pro · \(why)", note)
        }
        XCTAssertEqual(
            pairing("Connection failed: refused", zh),
            "无法连接 MacBook Pro · 它没有回应。请确认已开启 Remote Control，然后重试。"
        )
        XCTAssertEqual(
            pairing("Connection failed: refused", zh, computer: "Antigravity Desktop", isOnline: false),
            "无法连接你的电脑 · 无网络连接"
        )
        XCTAssertEqual(pairing("Something else", computer: nil), "Couldn’t connect to your computer")
    }

    func testNobodySpeaksOfARetryThatIsNotUnderWay() {
        for note in ["Connection refused", "Cloud Relay error (503): ", "Cloud Relay error (500): boom", "Connection failed", ""] {
            for language in [en, zh] {
                let said = pairing(note, language)
                for wrong in ["interrupted", "正在自动重试", "等待网络恢复", "HTTP", "50"] {
                    XCTAssertFalse(said.contains(wrong), "\(note) -> \(said)")
                }
            }
        }
    }

    func testAMissingSignInIsNoFailureOfTheComputer() {
        let note = "Google Sign-In required: sign in once to pair with MacBook Pro."
        XCTAssertTrue(PocketIonConnectionErrorWords.isSignInMissing(note))
        XCTAssertEqual(pairing(note), "Sign in to Google to connect")
        XCTAssertEqual(pairing(note, zh), "登录 Google 后才能连接")

        let expired = "Google session unauthorized: please sign in again. (HTTP 401)"
        XCTAssertFalse(PocketIonConnectionErrorWords.isSignInMissing(expired))
        XCTAssertEqual(pairing(expired), PocketIonWords.googleSignInExpired(en))
    }

    func testAForeignCodeIsCalledOneAndItsLinkStaysOffTheScreen() {
        for note in ["Invalid endpoint URL: ftp://example.org/x", "Invalid Remote Control QR link: hello"] {
            for language in [en, zh] {
                let foreign = PairingScan.Notice.foreignCode.text(language)
                XCTAssertEqual(pairing(note, language), foreign)
                XCTAssertEqual(reason(note, language), foreign)
            }
        }
    }

    func testAPairedComputerKeepsItsReason() {
        XCTAssertEqual(
            reason("Antigravity Cloud state sync failed after retrying. Pull to refresh to retry."),
            "Couldn’t refresh Cloud"
        )
        XCTAssertEqual(reason("Cloud state sync failed", zh), "无法刷新云端")
        XCTAssertEqual(reason("instance not registered"), "Computer offline or Remote Control off")
    }
}
