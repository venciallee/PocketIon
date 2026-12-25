// Made from specs/ue/ue-spec.json by scripts/render-ue-spec.py. Don't edit: change the JSON and run the script.

package dev.antigravity.shared.model

import kotlin.test.Test
import kotlin.test.assertEquals

class UeSpecTest {
    private class Case(val then: Long, val now: Long, val offset: Int, val style: UeTime.Style, val language: AppLanguage, val expected: String)

    @Test
    fun ago() {
        listOf(
            Case(1773134970L, 1773135000L, 0, UeTime.Style.ROW, AppLanguage.ENGLISH, "now"),
            Case(1773134970L, 1773135000L, 0, UeTime.Style.ROW, AppLanguage.ZH_HANS, "刚刚"),
            Case(1773134970L, 1773135000L, 0, UeTime.Style.LINE, AppLanguage.ENGLISH, "just now"),
            Case(1773134970L, 1773135000L, 0, UeTime.Style.LINE, AppLanguage.ZH_HANS, "刚刚"),
            Case(1773134970L, 1773135000L, 0, UeTime.Style.VOICE, AppLanguage.ENGLISH, "just now"),
            Case(1773134970L, 1773135000L, 0, UeTime.Style.VOICE, AppLanguage.ZH_HANS, "刚刚"),
            Case(1773135060L, 1773135000L, 0, UeTime.Style.ROW, AppLanguage.ENGLISH, "now"),
            Case(1773135060L, 1773135000L, 0, UeTime.Style.ROW, AppLanguage.ZH_HANS, "刚刚"),
            Case(1773135060L, 1773135000L, 0, UeTime.Style.LINE, AppLanguage.ENGLISH, "just now"),
            Case(1773135060L, 1773135000L, 0, UeTime.Style.LINE, AppLanguage.ZH_HANS, "刚刚"),
            Case(1773135060L, 1773135000L, 0, UeTime.Style.VOICE, AppLanguage.ENGLISH, "just now"),
            Case(1773135060L, 1773135000L, 0, UeTime.Style.VOICE, AppLanguage.ZH_HANS, "刚刚"),
            Case(1773134940L, 1773135000L, 0, UeTime.Style.ROW, AppLanguage.ENGLISH, "1m"),
            Case(1773134940L, 1773135000L, 0, UeTime.Style.ROW, AppLanguage.ZH_HANS, "1 分钟前"),
            Case(1773134940L, 1773135000L, 0, UeTime.Style.LINE, AppLanguage.ENGLISH, "1m ago"),
            Case(1773134940L, 1773135000L, 0, UeTime.Style.LINE, AppLanguage.ZH_HANS, "1 分钟前"),
            Case(1773134940L, 1773135000L, 0, UeTime.Style.VOICE, AppLanguage.ENGLISH, "1 minute ago"),
            Case(1773134940L, 1773135000L, 0, UeTime.Style.VOICE, AppLanguage.ZH_HANS, "1 分钟前"),
            Case(1773134700L, 1773135000L, 0, UeTime.Style.ROW, AppLanguage.ENGLISH, "5m"),
            Case(1773134700L, 1773135000L, 0, UeTime.Style.ROW, AppLanguage.ZH_HANS, "5 分钟前"),
            Case(1773134700L, 1773135000L, 0, UeTime.Style.LINE, AppLanguage.ENGLISH, "5m ago"),
            Case(1773134700L, 1773135000L, 0, UeTime.Style.LINE, AppLanguage.ZH_HANS, "5 分钟前"),
            Case(1773134700L, 1773135000L, 0, UeTime.Style.VOICE, AppLanguage.ENGLISH, "5 minutes ago"),
            Case(1773134700L, 1773135000L, 0, UeTime.Style.VOICE, AppLanguage.ZH_HANS, "5 分钟前"),
            Case(1773131400L, 1773135000L, 0, UeTime.Style.ROW, AppLanguage.ENGLISH, "1h"),
            Case(1773131400L, 1773135000L, 0, UeTime.Style.ROW, AppLanguage.ZH_HANS, "1 小时前"),
            Case(1773131400L, 1773135000L, 0, UeTime.Style.LINE, AppLanguage.ENGLISH, "1h ago"),
            Case(1773131400L, 1773135000L, 0, UeTime.Style.LINE, AppLanguage.ZH_HANS, "1 小时前"),
            Case(1773131400L, 1773135000L, 0, UeTime.Style.VOICE, AppLanguage.ENGLISH, "1 hour ago"),
            Case(1773131400L, 1773135000L, 0, UeTime.Style.VOICE, AppLanguage.ZH_HANS, "1 小时前"),
            Case(1773101400L, 1773135000L, 0, UeTime.Style.ROW, AppLanguage.ENGLISH, "9h"),
            Case(1773101400L, 1773135000L, 0, UeTime.Style.ROW, AppLanguage.ZH_HANS, "9 小时前"),
            Case(1773101400L, 1773135000L, 0, UeTime.Style.LINE, AppLanguage.ENGLISH, "9h ago"),
            Case(1773101400L, 1773135000L, 0, UeTime.Style.LINE, AppLanguage.ZH_HANS, "9 小时前"),
            Case(1773101400L, 1773135000L, 0, UeTime.Style.VOICE, AppLanguage.ENGLISH, "9 hours ago"),
            Case(1773101400L, 1773135000L, 0, UeTime.Style.VOICE, AppLanguage.ZH_HANS, "9 小时前"),
            Case(1773100200L, 1773135000L, 0, UeTime.Style.ROW, AppLanguage.ENGLISH, "9h"),
            Case(1773100200L, 1773135000L, 0, UeTime.Style.ROW, AppLanguage.ZH_HANS, "9 小时前"),
            Case(1773100200L, 1773135000L, 0, UeTime.Style.LINE, AppLanguage.ENGLISH, "9h ago"),
            Case(1773100200L, 1773135000L, 0, UeTime.Style.LINE, AppLanguage.ZH_HANS, "9 小时前"),
            Case(1773100200L, 1773135000L, 0, UeTime.Style.VOICE, AppLanguage.ENGLISH, "9 hours ago"),
            Case(1773100200L, 1773135000L, 0, UeTime.Style.VOICE, AppLanguage.ZH_HANS, "9 小时前"),
            Case(1773090000L, 1773135000L, 0, UeTime.Style.ROW, AppLanguage.ENGLISH, "Yesterday"),
            Case(1773090000L, 1773135000L, 0, UeTime.Style.ROW, AppLanguage.ZH_HANS, "昨天"),
            Case(1773090000L, 1773135000L, 0, UeTime.Style.LINE, AppLanguage.ENGLISH, "yesterday"),
            Case(1773090000L, 1773135000L, 0, UeTime.Style.LINE, AppLanguage.ZH_HANS, "昨天"),
            Case(1773090000L, 1773135000L, 0, UeTime.Style.VOICE, AppLanguage.ENGLISH, "yesterday"),
            Case(1773090000L, 1773135000L, 0, UeTime.Style.VOICE, AppLanguage.ZH_HANS, "昨天"),
            Case(1773043200L, 1773135000L, 0, UeTime.Style.ROW, AppLanguage.ENGLISH, "Yesterday"),
            Case(1773043200L, 1773135000L, 0, UeTime.Style.ROW, AppLanguage.ZH_HANS, "昨天"),
            Case(1773043200L, 1773135000L, 0, UeTime.Style.LINE, AppLanguage.ENGLISH, "yesterday"),
            Case(1773043200L, 1773135000L, 0, UeTime.Style.LINE, AppLanguage.ZH_HANS, "昨天"),
            Case(1773043200L, 1773135000L, 0, UeTime.Style.VOICE, AppLanguage.ENGLISH, "yesterday"),
            Case(1773043200L, 1773135000L, 0, UeTime.Style.VOICE, AppLanguage.ZH_HANS, "昨天"),
            Case(1773100200L, 1773101400L, 0, UeTime.Style.ROW, AppLanguage.ENGLISH, "20m"),
            Case(1773100200L, 1773101400L, 0, UeTime.Style.ROW, AppLanguage.ZH_HANS, "20 分钟前"),
            Case(1773100200L, 1773101400L, 0, UeTime.Style.LINE, AppLanguage.ENGLISH, "20m ago"),
            Case(1773100200L, 1773101400L, 0, UeTime.Style.LINE, AppLanguage.ZH_HANS, "20 分钟前"),
            Case(1773100200L, 1773101400L, 0, UeTime.Style.VOICE, AppLanguage.ENGLISH, "20 minutes ago"),
            Case(1773100200L, 1773101400L, 0, UeTime.Style.VOICE, AppLanguage.ZH_HANS, "20 分钟前"),
            Case(1773010800L, 1773135000L, 0, UeTime.Style.ROW, AppLanguage.ENGLISH, "2d"),
            Case(1773010800L, 1773135000L, 0, UeTime.Style.ROW, AppLanguage.ZH_HANS, "2 天前"),
            Case(1773010800L, 1773135000L, 0, UeTime.Style.LINE, AppLanguage.ENGLISH, "2d ago"),
            Case(1773010800L, 1773135000L, 0, UeTime.Style.LINE, AppLanguage.ZH_HANS, "2 天前"),
            Case(1773010800L, 1773135000L, 0, UeTime.Style.VOICE, AppLanguage.ENGLISH, "2 days ago"),
            Case(1773010800L, 1773135000L, 0, UeTime.Style.VOICE, AppLanguage.ZH_HANS, "2 天前"),
            Case(1772618400L, 1773135000L, 0, UeTime.Style.ROW, AppLanguage.ENGLISH, "6d"),
            Case(1772618400L, 1773135000L, 0, UeTime.Style.ROW, AppLanguage.ZH_HANS, "6 天前"),
            Case(1772618400L, 1773135000L, 0, UeTime.Style.LINE, AppLanguage.ENGLISH, "6d ago"),
            Case(1772618400L, 1773135000L, 0, UeTime.Style.LINE, AppLanguage.ZH_HANS, "6 天前"),
            Case(1772618400L, 1773135000L, 0, UeTime.Style.VOICE, AppLanguage.ENGLISH, "6 days ago"),
            Case(1772618400L, 1773135000L, 0, UeTime.Style.VOICE, AppLanguage.ZH_HANS, "6 天前"),
            Case(1772532000L, 1773135000L, 0, UeTime.Style.ROW, AppLanguage.ENGLISH, "Mar 3"),
            Case(1772532000L, 1773135000L, 0, UeTime.Style.ROW, AppLanguage.ZH_HANS, "3月3日"),
            Case(1772532000L, 1773135000L, 0, UeTime.Style.LINE, AppLanguage.ENGLISH, "Mar 3"),
            Case(1772532000L, 1773135000L, 0, UeTime.Style.LINE, AppLanguage.ZH_HANS, "3月3日"),
            Case(1772532000L, 1773135000L, 0, UeTime.Style.VOICE, AppLanguage.ENGLISH, "March 3"),
            Case(1772532000L, 1773135000L, 0, UeTime.Style.VOICE, AppLanguage.ZH_HANS, "3月3日"),
            Case(1767607200L, 1773135000L, 0, UeTime.Style.ROW, AppLanguage.ENGLISH, "Jan 5"),
            Case(1767607200L, 1773135000L, 0, UeTime.Style.ROW, AppLanguage.ZH_HANS, "1月5日"),
            Case(1767607200L, 1773135000L, 0, UeTime.Style.LINE, AppLanguage.ENGLISH, "Jan 5"),
            Case(1767607200L, 1773135000L, 0, UeTime.Style.LINE, AppLanguage.ZH_HANS, "1月5日"),
            Case(1767607200L, 1773135000L, 0, UeTime.Style.VOICE, AppLanguage.ENGLISH, "January 5"),
            Case(1767607200L, 1773135000L, 0, UeTime.Style.VOICE, AppLanguage.ZH_HANS, "1月5日"),
            Case(1766138400L, 1773135000L, 0, UeTime.Style.ROW, AppLanguage.ENGLISH, "Dec 19, 2025"),
            Case(1766138400L, 1773135000L, 0, UeTime.Style.ROW, AppLanguage.ZH_HANS, "2025年12月19日"),
            Case(1766138400L, 1773135000L, 0, UeTime.Style.LINE, AppLanguage.ENGLISH, "Dec 19, 2025"),
            Case(1766138400L, 1773135000L, 0, UeTime.Style.LINE, AppLanguage.ZH_HANS, "2025年12月19日"),
            Case(1766138400L, 1773135000L, 0, UeTime.Style.VOICE, AppLanguage.ENGLISH, "December 19, 2025"),
            Case(1766138400L, 1773135000L, 0, UeTime.Style.VOICE, AppLanguage.ZH_HANS, "2025年12月19日"),
            Case(1709208000L, 1773135000L, 0, UeTime.Style.ROW, AppLanguage.ENGLISH, "Feb 29, 2024"),
            Case(1709208000L, 1773135000L, 0, UeTime.Style.ROW, AppLanguage.ZH_HANS, "2024年2月29日"),
            Case(1709208000L, 1773135000L, 0, UeTime.Style.LINE, AppLanguage.ENGLISH, "Feb 29, 2024"),
            Case(1709208000L, 1773135000L, 0, UeTime.Style.LINE, AppLanguage.ZH_HANS, "2024年2月29日"),
            Case(1709208000L, 1773135000L, 0, UeTime.Style.VOICE, AppLanguage.ENGLISH, "February 29, 2024"),
            Case(1709208000L, 1773135000L, 0, UeTime.Style.VOICE, AppLanguage.ZH_HANS, "2024年2月29日"),
            Case(1772989200L, 1773135000L, 28800, UeTime.Style.ROW, AppLanguage.ENGLISH, "Yesterday"),
            Case(1772989200L, 1773135000L, 28800, UeTime.Style.ROW, AppLanguage.ZH_HANS, "昨天"),
            Case(1772989200L, 1773135000L, 28800, UeTime.Style.LINE, AppLanguage.ENGLISH, "yesterday"),
            Case(1772989200L, 1773135000L, 28800, UeTime.Style.LINE, AppLanguage.ZH_HANS, "昨天"),
            Case(1772989200L, 1773135000L, 28800, UeTime.Style.VOICE, AppLanguage.ENGLISH, "yesterday"),
            Case(1772989200L, 1773135000L, 28800, UeTime.Style.VOICE, AppLanguage.ZH_HANS, "昨天"),
            Case(1772982000L, 1773135000L, 28800, UeTime.Style.ROW, AppLanguage.ENGLISH, "2d"),
            Case(1772982000L, 1773135000L, 28800, UeTime.Style.ROW, AppLanguage.ZH_HANS, "2 天前"),
            Case(1772982000L, 1773135000L, 28800, UeTime.Style.LINE, AppLanguage.ENGLISH, "2d ago"),
            Case(1772982000L, 1773135000L, 28800, UeTime.Style.LINE, AppLanguage.ZH_HANS, "2 天前"),
            Case(1772982000L, 1773135000L, 28800, UeTime.Style.VOICE, AppLanguage.ENGLISH, "2 days ago"),
            Case(1772982000L, 1773135000L, 28800, UeTime.Style.VOICE, AppLanguage.ZH_HANS, "2 天前"),
            Case(1773025200L, 1773135000L, -25200, UeTime.Style.ROW, AppLanguage.ENGLISH, "2d"),
            Case(1773025200L, 1773135000L, -25200, UeTime.Style.ROW, AppLanguage.ZH_HANS, "2 天前"),
            Case(1773025200L, 1773135000L, -25200, UeTime.Style.LINE, AppLanguage.ENGLISH, "2d ago"),
            Case(1773025200L, 1773135000L, -25200, UeTime.Style.LINE, AppLanguage.ZH_HANS, "2 天前"),
            Case(1773025200L, 1773135000L, -25200, UeTime.Style.VOICE, AppLanguage.ENGLISH, "2 days ago"),
            Case(1773025200L, 1773135000L, -25200, UeTime.Style.VOICE, AppLanguage.ZH_HANS, "2 天前"),
        ).forEach { assertEquals(it.expected, UeTime.ago(it.then * 1_000L, it.now * 1_000L, it.offset, it.language, it.style)) }
    }

    @Test
    fun clockAndTook() {
        assertEquals("0:00", UeTime.clock(0L))
        assertEquals("0:42", UeTime.clock(42L))
        assertEquals("6:12", UeTime.clock(372L))
        assertEquals("59:59", UeTime.clock(3599L))
        assertEquals("1:04:09", UeTime.clock(3849L))
        assertEquals("0s", UeTime.took(0L, AppLanguage.ENGLISH))
        assertEquals("0 秒", UeTime.took(0L, AppLanguage.ZH_HANS))
        assertEquals("0 seconds", UeTime.took(0L, AppLanguage.ENGLISH, UeTime.Style.VOICE))
        assertEquals("0 秒", UeTime.took(0L, AppLanguage.ZH_HANS, UeTime.Style.VOICE))
        assertEquals("1s", UeTime.took(1L, AppLanguage.ENGLISH))
        assertEquals("1 秒", UeTime.took(1L, AppLanguage.ZH_HANS))
        assertEquals("1 second", UeTime.took(1L, AppLanguage.ENGLISH, UeTime.Style.VOICE))
        assertEquals("1 秒", UeTime.took(1L, AppLanguage.ZH_HANS, UeTime.Style.VOICE))
        assertEquals("42s", UeTime.took(42L, AppLanguage.ENGLISH))
        assertEquals("42 秒", UeTime.took(42L, AppLanguage.ZH_HANS))
        assertEquals("42 seconds", UeTime.took(42L, AppLanguage.ENGLISH, UeTime.Style.VOICE))
        assertEquals("42 秒", UeTime.took(42L, AppLanguage.ZH_HANS, UeTime.Style.VOICE))
        assertEquals("1m", UeTime.took(60L, AppLanguage.ENGLISH))
        assertEquals("1 分钟", UeTime.took(60L, AppLanguage.ZH_HANS))
        assertEquals("1 minute", UeTime.took(60L, AppLanguage.ENGLISH, UeTime.Style.VOICE))
        assertEquals("1 分钟", UeTime.took(60L, AppLanguage.ZH_HANS, UeTime.Style.VOICE))
        assertEquals("6m", UeTime.took(372L, AppLanguage.ENGLISH))
        assertEquals("6 分钟", UeTime.took(372L, AppLanguage.ZH_HANS))
        assertEquals("6 minutes", UeTime.took(372L, AppLanguage.ENGLISH, UeTime.Style.VOICE))
        assertEquals("6 分钟", UeTime.took(372L, AppLanguage.ZH_HANS, UeTime.Style.VOICE))
        assertEquals("1h", UeTime.took(3600L, AppLanguage.ENGLISH))
        assertEquals("1 小时", UeTime.took(3600L, AppLanguage.ZH_HANS))
        assertEquals("1 hour", UeTime.took(3600L, AppLanguage.ENGLISH, UeTime.Style.VOICE))
        assertEquals("1 小时", UeTime.took(3600L, AppLanguage.ZH_HANS, UeTime.Style.VOICE))
        assertEquals("1h 4m", UeTime.took(3849L, AppLanguage.ENGLISH))
        assertEquals("1 小时 4 分钟", UeTime.took(3849L, AppLanguage.ZH_HANS))
        assertEquals("1 hour 4 minutes", UeTime.took(3849L, AppLanguage.ENGLISH, UeTime.Style.VOICE))
        assertEquals("1 小时 4 分钟", UeTime.took(3849L, AppLanguage.ZH_HANS, UeTime.Style.VOICE))
        assertEquals("2h", UeTime.took(7200L, AppLanguage.ENGLISH))
        assertEquals("2 小时", UeTime.took(7200L, AppLanguage.ZH_HANS))
        assertEquals("2 hours", UeTime.took(7200L, AppLanguage.ENGLISH, UeTime.Style.VOICE))
        assertEquals("2 小时", UeTime.took(7200L, AppLanguage.ZH_HANS, UeTime.Style.VOICE))
    }

    @Test
    fun aTimeThatIsMissingOrInTheFutureShowsNothing() {
        fun shown(then: Long, now: Long): String? = UeTime.agoOrNull(then * 1_000L, now * 1_000L, 0, AppLanguage.ENGLISH, UeTime.Style.LINE)
        assertEquals(null, UeTime.agoOrNull(null, 1L, 0, AppLanguage.ENGLISH))
        assertEquals(null, shown(0L, 1773135000L))
        assertEquals(null, shown(-86400L, 1773135000L))
        assertEquals("just now", shown(1773135060L, 1773135000L))
        assertEquals(null, shown(1773135061L, 1773135000L))
        assertEquals("20m ago", shown(1773100200L, 1773101400L))
        assertEquals("just now", shown(1773134970L, 1773135000L))
        assertEquals("1m ago", shown(1773134970L, 1773135060L))
        assertEquals(null, UeTime.tookOrNull(null, AppLanguage.ENGLISH))
        assertEquals(null, UeTime.tookOrNull(null, AppLanguage.ZH_HANS))
        assertEquals(null, UeTime.tookOrNull(-1L, AppLanguage.ENGLISH))
        assertEquals(null, UeTime.tookOrNull(-1L, AppLanguage.ZH_HANS))
        assertEquals(null, UeTime.tookOrNull(0L, AppLanguage.ENGLISH))
        assertEquals(null, UeTime.tookOrNull(0L, AppLanguage.ZH_HANS))
        assertEquals("1s", UeTime.tookOrNull(450L, AppLanguage.ENGLISH))
        assertEquals("1 秒", UeTime.tookOrNull(450L, AppLanguage.ZH_HANS))
        assertEquals("2s", UeTime.tookOrNull(2400L, AppLanguage.ENGLISH))
        assertEquals("2 秒", UeTime.tookOrNull(2400L, AppLanguage.ZH_HANS))
        assertEquals("59s", UeTime.tookOrNull(59999L, AppLanguage.ENGLISH))
        assertEquals("59 秒", UeTime.tookOrNull(59999L, AppLanguage.ZH_HANS))
        assertEquals("6m", UeTime.tookOrNull(372000L, AppLanguage.ENGLISH))
        assertEquals("6 分钟", UeTime.tookOrNull(372000L, AppLanguage.ZH_HANS))
    }

    @Test
    fun theFirstStateThatIsTrue() {
        assertEquals(UeConversationState.NEEDS_YOU, UeConversationState.of(needsYou = true, running = true, failed = true, unread = true, connected = true))
        assertEquals(UeConversationState.RUNNING, UeConversationState.of(needsYou = false, running = true, failed = true, unread = true, connected = true))
        assertEquals(UeConversationState.FAILED, UeConversationState.of(needsYou = false, running = false, failed = true, unread = true, connected = true))
        assertEquals(UeConversationState.UNREAD, UeConversationState.of(needsYou = false, running = false, failed = false, unread = true, connected = true))
        assertEquals(UeConversationState.READ, UeConversationState.of(needsYou = false, running = false, failed = false, unread = false, connected = true))
        assertEquals(UeConversationState.NOT_CONNECTED, UeConversationState.of(needsYou = true, running = false, failed = false, unread = false, connected = false))
        assertEquals(UeConversationState.UNREAD, UeConversationState.of(needsYou = false, running = false, failed = false, unread = true, connected = false))
        assertEquals(UeConversationState.Accent.AMBER, UeConversationState.NEEDS_YOU.accent)
        assertEquals(null, UeConversationState.RUNNING.accent)
        assertEquals(UeConversationState.Accent.CORAL, UeConversationState.FAILED.accent)
        assertEquals(UeConversationState.Accent.EMERALD, UeConversationState.UNREAD.accent)
        assertEquals(null, UeConversationState.READ.accent)
        assertEquals(null, UeConversationState.NOT_CONNECTED.accent)
    }
}
