import Foundation
import Testing
@testable import AntigravityData

/// Kotlin has the same cases in `AlertWordsTest.kt`.
@Suite("AlertWordsTests")
struct AlertWordsTests {
    private let en = AppLanguage.english
    private let zh = AppLanguage.zhHans

    @Test func conversation() {
        #expect(AlertWords.deleteConversation(en) == AlertWords(
            title: "Delete conversation?", message: "This conversation will be permanently deleted.", action: "Delete"
        ))
        #expect(AlertWords.deleteConversation(zh) == AlertWords(
            title: "删除此对话？", message: "此对话将被永久删除，无法恢复。", action: "删除"
        ))
    }

    @Test func automation() {
        #expect(AlertWords.deleteAutomation(name: " Nightly tests ", language: en) == AlertWords(
            title: "Delete automation?",
            message: "“Nightly tests” won’t run again, the conversations it started stay.",
            action: "Delete"
        ))
        #expect(AlertWords.deleteAutomation(name: "每晚测试", language: zh) == AlertWords(
            title: "删除此自动化？", message: "“每晚测试”将不再运行，它创建的对话会保留。", action: "删除"
        ))
        #expect(
            AlertWords.deleteAutomation(name: "", language: en).message
                == "It won’t run again, the conversations it started stay."
        )
        #expect(AlertWords.deleteAutomation(name: " ", language: zh).message == "它将不再运行，它创建的对话会保留。")
    }

    @Test func computer() {
        #expect(AlertWords.removeComputer(name: "MacBook Pro", isPaired: true, language: en) == AlertWords(
            title: "Remove “MacBook Pro”?",
            message: "Its conversations go from this device too, and only its QR code brings it back.",
            action: "Remove"
        ))
        #expect(AlertWords.removeComputer(name: "MacBook Pro", isPaired: true, language: zh) == AlertWords(
            title: "移除「MacBook Pro」？",
            message: "它在这台设备上缓存的对话会一并移除，重新添加需要再次扫描它的二维码。",
            action: "移除"
        ))
        #expect(
            AlertWords.removeComputer(name: "MacBook Pro", isPaired: false, language: en).message
                == "It leaves your account’s Remote Control list until you turn on Remote Control there again."
        )
        #expect(
            AlertWords.removeComputer(name: "MacBook Pro", isPaired: false, language: zh).message
                == "它会从账号的远程控制列表中移除，在该电脑上重新开启远程控制后会再次出现。"
        )
        #expect(AlertWords.removeComputer(name: " ", isPaired: false, language: en).title == "Remove this computer?")
        #expect(AlertWords.removeComputer(name: "", isPaired: false, language: zh).title == "移除这台电脑？")
    }

    @Test func file() {
        #expect(AlertWords.revertFile(path: "internal/limits/limiter.go", language: en) == AlertWords(
            title: "Revert file changes?", message: "Uncommitted changes in limiter.go will be lost.", action: "Revert"
        ))
        #expect(AlertWords.revertFile(path: "limiter.go", language: zh) == AlertWords(
            title: "还原文件更改？", message: "limiter.go 中未提交的更改将会丢失。", action: "还原"
        ))
        #expect(AlertWords.revertFile(path: "internal/limits//", language: en).message == "Uncommitted changes in limits will be lost.")
        #expect(AlertWords.revertFile(path: "", language: en).message == "Uncommitted changes in this file will be lost.")
        #expect(AlertWords.revertFile(path: "/", language: zh).message == "此文件中未提交的更改将会丢失。")
    }

    @Test func message() {
        #expect(AlertWords.revertConversation(en) == AlertWords(
            title: "Revert conversation to this message?",
            message: "This message and everything after it will be removed, and its text goes back to the composer.",
            action: "Revert"
        ))
        #expect(AlertWords.revertConversation(zh) == AlertWords(
            title: "回退对话到此消息？", message: "此消息及之后的内容将被移除，它的文字会回到输入框。", action: "回退"
        ))
    }

    @Test func everyTitleAsksAndEveryMessageIsOneSentence() {
        for language in [en, zh] {
            let all = [
                AlertWords.deleteConversation(language),
                AlertWords.deleteAutomation(name: "Nightly tests", language: language),
                AlertWords.removeComputer(name: "Studio", isPaired: true, language: language),
                AlertWords.removeComputer(name: "Studio", isPaired: false, language: language),
                AlertWords.revertFile(path: "limiter", language: language),
                AlertWords.revertConversation(language),
            ]
            for words in all {
                #expect(words.title.hasSuffix(language == zh ? "？" : "?"), "\(words.title)")
                #expect(words.message.filter { $0 == "." || $0 == "。" }.count == 1, "\(words.message)")
            }
        }
    }
}
