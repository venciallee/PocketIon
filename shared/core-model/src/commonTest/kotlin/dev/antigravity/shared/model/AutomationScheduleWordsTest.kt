package dev.antigravity.shared.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class AutomationScheduleWordsTest {

    private val en = AppLanguage.ENGLISH
    private val zh = AppLanguage.ZH_HANS

    @Test
    fun aScheduleIsSaidInTheLanguageOfTheApp() {
        val said = mapOf(
            "0 2 * * *" to ("Daily at 02:00" to "每天 02:00"),
            "CRON_TZ=Asia/Shanghai 30 9 * * 1-5" to ("Weekdays at 09:30" to "工作日 09:30"),
            "0 9 * * MON-FRI" to ("Weekdays at 09:00" to "工作日 09:00"),
            "0 9 * * 6,0" to ("Weekends at 09:00" to "周末 09:00"),
            "0 9 * * 7" to ("Sundays at 09:00" to "每周日 09:00"),
            "0 9 * * 0,3,1" to ("Mon, Wed, Sun at 09:00" to "每周一、周三、周日 09:00"),
            "0 * * * *" to ("Hourly" to "每小时"),
            "5 * * * *" to ("Hourly at :05" to "每小时第 5 分钟"),
            "*/15 * * * *" to ("Every 15m" to "每 15 分钟"),
            "0 */6 * * *" to ("Every 6h" to "每 6 小时"),
        )
        said.forEach { (cron, words) ->
            assertEquals(words.first, AutomationScheduleWords.of(cron, en), cron)
            assertEquals(words.second, AutomationScheduleWords.of(cron, zh), cron)
        }
    }

    @Test
    fun aScheduleWithoutWordsIsNotGuessed() {
        for (cron in listOf("", "Scheduled", "0 9 1 * *", "0 9 * 6 *", "0 9 * * FOO", "99 9 * * *", "0 9 * * 1#2")) {
            assertNull(AutomationScheduleWords.of(cron, en), cron)
        }
    }

    @Test
    fun thePageOfOneAutomationHasTheClockOfItsForm() {
        val nightly = item(cron = "0 0 * * *", summary = "ledger-svc · Daily 00:00 · Flash")
        assertEquals("Daily at 12:00 AM", nightly.scheduleText(en))
        assertEquals("每天 00:00", nightly.scheduleText(zh))
        assertEquals("Weekdays at 1:05 PM", item(cron = "5 13 * * 1-5").scheduleText(en))
        assertEquals("Every week · 9:00 AM", item(cron = "").copy(repeatsLabel = "Every week · 9:00 AM").scheduleText(zh))
    }

    @Test
    fun aRowNamesTimeProjectAndModelInOneLanguage() {
        val nightly = item(cron = "0 2 * * *", summary = "ledger-svc · Daily 02:00 · Flash")
        assertEquals("Daily at 02:00 · ledger-svc · Flash", nightly.rowText(en))
        assertEquals("每天 02:00 · ledger-svc · Flash", nightly.rowText(zh))
        assertEquals("常驻运行 · ledger-svc", item(cron = "", summary = "ledger-svc · Always On").rowText(zh))
        assertEquals("On PR opened · ledger-svc", item(cron = "", summary = "ledger-svc · On PR opened").rowText(zh))
    }

    @Test
    fun theNextRunIsNoEnglishInTheChineseApp() {
        assertEquals("今晚 02:00", AutomationScheduleWords.nextRun("Tonight, 02:00", zh))
        assertEquals("明天 09:00", AutomationScheduleWords.nextRun("Tomorrow, 09:00", zh))
        assertEquals("周一 09:00", AutomationScheduleWords.nextRun("Mon, 09:00", zh))
        assertNull(AutomationScheduleWords.nextRun("Scheduled", zh))
        assertEquals("Mon, 09:00", AutomationScheduleWords.nextRun("Mon, 09:00", en))
    }

    private fun item(cron: String, summary: String = "") = AutomationItem(
        id = "auto-1",
        title = "Nightly audit",
        projectSlug = "ledger-svc",
        scheduleSummary = summary,
        section = AutomationSectionKind.SCHEDULED,
        nextRunText = "",
        lastRunText = "",
        cronExpression = cron,
    )
}
