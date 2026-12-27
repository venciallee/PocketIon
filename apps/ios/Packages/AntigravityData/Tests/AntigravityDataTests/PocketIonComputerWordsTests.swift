import XCTest
@testable import AntigravityData

/// Kotlin twin: `ComputerWordsTest.kt`.
final class PocketIonComputerWordsTests: XCTestCase {
    private let en = AppLanguage.english
    private let zh = AppLanguage.zhHans

    func testAStandInIsNoName() {
        let standIns: [String?] = [
            nil, "", "  ", "Desktop", "Antigravity Desktop", "Desktop host", "PC", "local", "桌面端", "Offline · Desktop",
        ]
        for raw in standIns {
            XCTAssertNil(PocketIonComputerWords.name(raw), "raw: \(raw ?? "nil")")
            XCTAssertEqual(PocketIonComputerWords.label(raw, en), "This computer")
            XCTAssertEqual(PocketIonComputerWords.label(raw, zh), "这台电脑")
        }
        XCTAssertEqual(PocketIonComputerWords.name(" MacBook Pro.local "), "MacBook Pro")
        XCTAssertEqual(PocketIonComputerWords.label("Antigravity Cloud", zh), "云端")
        XCTAssertEqual(PocketIonComputerWords.label("云端", en), "Cloud")
    }

    func testAConnectingComputerIsStillCalledByItsName() {
        let line = AppLocalizationFormatter.localizeConnectionStatus("Connecting · MacBook Pro", language: zh)
        XCTAssertEqual(line, "正在连接 · MacBook Pro")
        XCTAssertEqual(PocketIonComputerWords.label(line, zh), "MacBook Pro")
    }

    func testThePermissionNoteUsesTheNamesOfTheRows() {
        for language in [en, zh] {
            let note = PocketIonWords.autoIsLocal(language)
            for preset in [AgentPermissionPreset.auto, .requestReview, .turbo] {
                let name = preset.localizedTitle(for: language)
                XCTAssertTrue(note.contains(name), "\(name) is missing in: \(note)")
            }
        }
        XCTAssertEqual(PocketIonWords.autoIsLocal(en), "Auto is local-only: Cloud offers Request Review or Turbo.")
    }

    func testSentencesSayTheNameOrYourComputer() {
        XCTAssertEqual(PocketIonComputerWords.isOffline("MacBook Pro", en), "MacBook Pro is offline")
        XCTAssertEqual(PocketIonComputerWords.isOffline("MacBook Pro", zh), "MacBook Pro 已离线")
        XCTAssertEqual(PocketIonComputerWords.isOffline("Desktop", en), "Your computer is offline")
        XCTAssertEqual(PocketIonComputerWords.isOffline(nil, zh), "你的电脑已离线")
        XCTAssertEqual(PocketIonComputerWords.didntAnswer("Cloud", zh), "云端没有回应。")
        XCTAssertEqual(PocketIonComputerWords.answeredWithError("Cloud", zh), "云端返回了错误。")
        XCTAssertEqual(PocketIonComputerWords.signInAgain(nil, en), "Sign in again on your computer, then retry.")
        XCTAssertEqual(PocketIonComputerWords.signInAgain("桌面端", zh), "请在你的电脑上重新登录，然后重试。")
        XCTAssertEqual(PocketIonComputerWords.refusedAccess("书房的电脑", zh), "书房的电脑拒绝了访问")
        XCTAssertEqual(PocketIonComputerWords.refusedAccess(nil, en), "Your computer refused access")
        XCTAssertEqual(PocketIonComputerWords.connectingTo("MacBook Pro", en), "Connecting to MacBook Pro")
        XCTAssertEqual(PocketIonComputerWords.connectingTo("Desktop", zh), "正在连接你的电脑")
        XCTAssertEqual(PocketIonComputerWords.addInAntigravity(nil, en), "Add them in Antigravity on your computer.")
        XCTAssertEqual(PocketIonComputerWords.addInAntigravity(nil, zh), "请在你的电脑的 Antigravity 中添加。")
    }

    func testFillKeepsTheSpaceOnlyWhereOneBelongs() {
        let install = "请在 {name} 上的 Antigravity 中安装插件。"
        XCTAssertEqual(PocketIonComputerWords.fill(install, "MacBook Pro", zh), "请在 MacBook Pro 上的 Antigravity 中安装插件。")
        XCTAssertEqual(PocketIonComputerWords.fill(install, nil, zh), "请在你的电脑上的 Antigravity 中安装插件。")
        XCTAssertEqual(PocketIonComputerWords.fill("与 Antigravity {name} 同步", nil, zh), "与 Antigravity 你的电脑同步")
        XCTAssertEqual(
            PocketIonComputerWords.fill("Runs on {name}. {name} must be on.", nil, en),
            "Runs on your computer. Your computer must be on."
        )
        XCTAssertEqual(PocketIonComputerWords.fill("No computer here", "MacBook Pro", en), "No computer here")
    }

    func testThePluginCardNamesWhatIsWrong() {
        XCTAssertEqual(PocketIonPluginWords.noInternet(en), "No internet connection. Reconnect to see your plugins.")
        XCTAssertEqual(PocketIonPluginWords.noInternet(zh), "无网络连接，联网后即可查看插件。")
        XCTAssertEqual(PocketIonPluginWords.signInExpired(zh), PocketIonWords.googleSignInExpired(zh))
        XCTAssertEqual(PocketIonPluginWords.disconnectedTitle("MacBook Pro", en), "MacBook Pro is offline")
        XCTAssertEqual(PocketIonPluginWords.disconnectedTitle(nil, en), "Not connected")
        XCTAssertEqual(PocketIonPluginWords.disconnectedTitle("Cloud", zh), "插件在你的电脑上")
        XCTAssertEqual(
            PocketIonPluginWords.unsupportedTitle("Antigravity Desktop", en),
            "Your computer can’t list its plugins yet"
        )
        XCTAssertEqual(PocketIonPluginWords.unsupportedTitle(nil, zh), "你的电脑暂时无法列出插件")
    }
}
