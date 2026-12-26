package dev.antigravity.shared.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Swift has the same cases in `AlertWordsTests.swift`. */
class AlertWordsTest {
    private val en = AppLanguage.ENGLISH
    private val zh = AppLanguage.ZH_HANS

    @Test
    fun conversation() {
        assertEquals(
            AlertWords("Delete conversation?", "This conversation will be permanently deleted.", "Delete"),
            AlertWords.deleteConversation(en),
        )
        assertEquals(
            AlertWords("删除此对话？", "此对话将被永久删除，无法恢复。", "删除"),
            AlertWords.deleteConversation(zh),
        )
    }

    @Test
    fun automation() {
        assertEquals(
            AlertWords("Delete automation?", "“Nightly tests” won’t run again, the conversations it started stay.", "Delete"),
            AlertWords.deleteAutomation(" Nightly tests ", en),
        )
        assertEquals(
            AlertWords("删除此自动化？", "“每晚测试”将不再运行，它创建的对话会保留。", "删除"),
            AlertWords.deleteAutomation("每晚测试", zh),
        )
        assertEquals("It won’t run again, the conversations it started stay.", AlertWords.deleteAutomation("", en).message)
        assertEquals("它将不再运行，它创建的对话会保留。", AlertWords.deleteAutomation(" ", zh).message)
    }

    @Test
    fun computer() {
        assertEquals(
            AlertWords(
                "Remove “MacBook Pro”?",
                "Its conversations go from this device too, and only its QR code brings it back.",
                "Remove",
            ),
            AlertWords.removeComputer("MacBook Pro", isPaired = true, en),
        )
        assertEquals(
            AlertWords("移除「MacBook Pro」？", "它在这台设备上缓存的对话会一并移除，重新添加需要再次扫描它的二维码。", "移除"),
            AlertWords.removeComputer("MacBook Pro", isPaired = true, zh),
        )
        assertEquals(
            "It leaves your account’s Remote Control list until you turn on Remote Control there again.",
            AlertWords.removeComputer("MacBook Pro", isPaired = false, en).message,
        )
        assertEquals(
            "它会从账号的 Remote Control 列表中移除，在该电脑上重新打开 Remote Control 后会再次出现。",
            AlertWords.removeComputer("MacBook Pro", isPaired = false, zh).message,
        )
        assertEquals("Remove this computer?", AlertWords.removeComputer(" ", isPaired = false, en).title)
        assertEquals("移除这台电脑？", AlertWords.removeComputer("", isPaired = false, zh).title)
    }

    @Test
    fun file() {
        assertEquals(
            AlertWords("Revert file changes?", "Uncommitted changes in limiter.go will be lost.", "Revert"),
            AlertWords.revertFile("internal/limits/limiter.go", en),
        )
        assertEquals(
            AlertWords("还原文件更改？", "limiter.go 中未提交的更改将会丢失。", "还原"),
            AlertWords.revertFile("limiter.go", zh),
        )
        assertEquals("Uncommitted changes in this file will be lost.", AlertWords.revertFile("", en).message)
        assertEquals("此文件中未提交的更改将会丢失。", AlertWords.revertFile("/", zh).message)
    }

    @Test
    fun message() {
        assertEquals(
            AlertWords(
                "Revert conversation to this message?",
                "This message and everything after it will be removed, and its text goes back to the composer.",
                "Revert",
            ),
            AlertWords.revertConversation(en),
        )
        assertEquals(
            AlertWords("回退对话到此消息？", "此消息及之后的内容将被移除，它的文字会回到输入框。", "回退"),
            AlertWords.revertConversation(zh),
        )
    }

    @Test
    fun everyTitleAsksAndEveryMessageIsOneSentence() {
        for (language in listOf(en, zh)) {
            val all = listOf(
                AlertWords.deleteConversation(language),
                AlertWords.deleteAutomation("Nightly tests", language),
                AlertWords.removeComputer("Studio", isPaired = true, language),
                AlertWords.removeComputer("Studio", isPaired = false, language),
                AlertWords.revertFile("limiter", language),
                AlertWords.revertConversation(language),
            )
            for (words in all) {
                assertTrue(words.title.endsWith(if (language == zh) "？" else "?"), words.title)
                assertEquals(1, words.message.count { it == '.' || it == '。' }, words.message)
            }
        }
    }
}
