import Foundation
import Testing
@testable import AntigravityData

@Suite("CommandOutputWordsTests")
struct CommandOutputWordsTests {
    private let en = AppLanguage.english
    private let zh = AppLanguage.zhHans

    @Test func titleIsWhatTheStepSays() {
        let command = "\n  go test ./... \\\n  -race"
        #expect(CommandOutputWords.title(sentence: " Ran the race tests\n", commandLine: command, language: en) == "Ran the race tests")
        #expect(CommandOutputWords.title(sentence: " ", commandLine: command, language: en) == "go test ./... \\")
        #expect(CommandOutputWords.title(sentence: "", commandLine: " \n", language: en) == "Command")
        #expect(CommandOutputWords.title(sentence: "", commandLine: "", language: zh) == "命令")
    }

    @Test func howItEnded() {
        func words(_ exitCode: Int?, _ durationMs: Int?, isRunning: Bool = false, _ language: AppLanguage) -> String? {
            CommandOutputWords.howItEnded(exitCode: exitCode, durationMs: durationMs, isRunning: isRunning, language: language)
        }
        #expect(words(0, 124_000, en) == "Finished in 2m")
        #expect(words(1, 124_000, en) == "Finished in 2m · exit 1")
        #expect(words(2, nil, en) == "Failed · exit 2")
        #expect(words(2, nil, zh) == "失败 · 退出码 2")
        #expect(words(nil, nil, en) == nil)
        #expect(words(0, nil, en) == nil)
        #expect(words(nil, 124_000, isRunning: true, zh) == "运行中…")
    }
}
