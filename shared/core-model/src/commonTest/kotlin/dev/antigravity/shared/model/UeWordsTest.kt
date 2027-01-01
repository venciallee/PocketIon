package dev.antigravity.shared.model

import kotlin.test.Test
import kotlin.test.assertEquals

/** Swift twin: `PocketIonWordsTests`. */
class UeWordsTest {
    private val en = AppLanguage.ENGLISH
    private val zh = AppLanguage.ZH_HANS

    @Test
    fun aSpaceStandsBetweenChineseAndLatin() {
        assertEquals("已复制路径", UeWords.copied("路径", zh))
        assertEquals("已复制 1.2.3 (45)", UeWords.copied("1.2.3 (45)", zh))
        assertEquals("无法刷新云端", UeWords.couldnt("刷新云端", zh))
        assertEquals("还没有 Swarm", UeWords.noneYet("Swarm", zh))
        assertEquals("还没有 Swarm", UeWords.noneYet(" Swarm", zh))
        assertEquals("14:05 在线", UeWords.lastSeen("14:05", zh))
        assertEquals("2 小时前在线", UeWords.lastSeen("2 小时前", zh))
    }

    @Test
    fun englishStaysAsItIs() {
        assertEquals("1.2.3 (45) copied", UeWords.copied("1.2.3 (45)", en))
        assertEquals("No Swarm yet", UeWords.noneYet("Swarm", en))
    }

    @Test
    fun selectTextMatchesBilingualSpec() {
        assertEquals("Select text", UeWords.selectText(en))
        assertEquals("选择文本", UeWords.selectText(zh))
    }
}
