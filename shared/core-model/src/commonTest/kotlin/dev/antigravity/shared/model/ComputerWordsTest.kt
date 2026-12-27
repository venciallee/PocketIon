package dev.antigravity.shared.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Swift twin: `PocketIonComputerWordsTests.swift`. */
class ComputerWordsTest {
    private val en = AppLanguage.ENGLISH
    private val zh = AppLanguage.ZH_HANS

    @Test
    fun aStandInIsNoName() {
        for (raw in listOf(null, "", "  ", "Desktop", "Antigravity Desktop", "Desktop host", "PC", "local", "桌面端", "Offline · Desktop")) {
            assertNull(ComputerWords.name(raw), "raw: $raw")
            assertEquals("This computer", ComputerWords.label(raw, en))
            assertEquals("这台电脑", ComputerWords.label(raw, zh))
        }
        assertEquals("MacBook Pro", ComputerWords.name(" MacBook Pro.local "))
        assertEquals("云端", ComputerWords.label("Antigravity Cloud", zh))
        assertEquals("Cloud", ComputerWords.label("云端", en))
    }

    @Test
    fun sentencesSayTheNameOrYourComputer() {
        assertEquals("MacBook Pro is offline", ComputerWords.isOffline("MacBook Pro", en))
        assertEquals("MacBook Pro 已离线", ComputerWords.isOffline("MacBook Pro", zh))
        assertEquals("Your computer is offline", ComputerWords.isOffline("Desktop", en))
        assertEquals("你的电脑已离线", ComputerWords.isOffline(null, zh))
        assertEquals("云端没有回应。", ComputerWords.didntAnswer("Cloud", zh))
        assertEquals("云端返回了错误。", ComputerWords.answeredWithError("Cloud", zh))
        assertEquals("Sign in again on your computer, then retry.", ComputerWords.signInAgain(null, en))
        assertEquals("请在你的电脑上重新登录，然后重试。", ComputerWords.signInAgain("桌面端", zh))
        assertEquals("书房的电脑拒绝了访问", ComputerWords.refusedAccess("书房的电脑", zh))
        assertEquals("Your computer refused access", ComputerWords.refusedAccess(null, en))
        assertEquals("Connecting to MacBook Pro", ComputerWords.connectingTo("MacBook Pro", en))
        assertEquals("正在连接你的电脑", ComputerWords.connectingTo("Desktop", zh))
        assertEquals("Add them in Antigravity on your computer.", ComputerWords.addInAntigravity(null, en))
        assertEquals("请在你的电脑的 Antigravity 中添加。", ComputerWords.addInAntigravity(null, zh))
    }

    @Test
    fun fillKeepsTheSpaceOnlyWhereOneBelongs() {
        val install = "请在 {name} 上的 Antigravity 中安装插件。"
        assertEquals("请在 MacBook Pro 上的 Antigravity 中安装插件。", ComputerWords.fill(install, "MacBook Pro", zh))
        assertEquals("请在你的电脑上的 Antigravity 中安装插件。", ComputerWords.fill(install, null, zh))
        assertEquals("与 Antigravity 你的电脑同步", ComputerWords.fill("与 Antigravity {name} 同步", null, zh))
        assertEquals("Runs on your computer. Your computer must be on.", ComputerWords.fill("Runs on {name}. {name} must be on.", null, en))
        assertEquals("No computer here", ComputerWords.fill("No computer here", "MacBook Pro", en))
    }

    @Test
    fun thePluginCardNamesWhatIsWrong() {
        assertEquals("MacBook Pro is offline", PluginWords.disconnectedTitle("MacBook Pro", en))
        assertEquals("Not connected", PluginWords.disconnectedTitle(null, en))
        assertEquals("插件在你的电脑上", PluginWords.disconnectedTitle("Cloud", zh))
        assertEquals("Your computer can’t list its plugins yet", PluginWords.unsupportedTitle("Antigravity Desktop", en))
        assertEquals("你的电脑暂时无法列出插件", PluginWords.unsupportedTitle(null, zh))
    }

    @Test
    fun aSentenceAboutSeveralComputersNamesThem() {
        val isAway = "{name} 离线"
        assertEquals("Mac Studio, Cloud can’t be read", ComputerWords.fillAll("{name} can’t be read", listOf("Mac Studio", "Antigravity Cloud"), en))
        assertEquals("Mac Studio、云端离线", ComputerWords.fillAll(isAway, listOf("Mac Studio.local", "Antigravity Cloud"), zh))
        assertEquals("Mac Studio、另一台电脑离线", ComputerWords.fillAll(isAway, listOf("Desktop", "Mac Studio"), zh))
        assertEquals("Your computer is away", ComputerWords.fillAll("{name} is away", listOf("Desktop", ""), en))
    }

    @Test
    fun onlyTheCloudIsCloud() {
        for (raw in listOf("Cloud", "云端", "Antigravity Cloud")) assertEquals(true, ComputerWords.isCloud(raw), raw)
        for (raw in listOf(null, "", "Desktop", "Cloud Mac")) assertEquals(false, ComputerWords.isCloud(raw), "$raw")
    }
}
