package dev.antigravity.shared.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The table of `AutomationWordsTests.swift`: both phones say the same. */
class AutomationScheduleWordsTest {

    private val en = AppLanguage.ENGLISH
    private val zh = AppLanguage.ZH_HANS

    /** Friday, 20 November 2026, 08:30 in Shanghai. */
    private val nowMs = 1_795_134_600_000L

    private val shanghai = hours(8)

    /** Pacific time, which ends summer time on 1 November 2026 and begins it on 14 March 2027, both at 2 in the morning. */
    private val losAngeles: ZoneClock = { at -> (if (at in 1_793_523_600L until 1_805_018_400L) -8 else -7) * 3_600 }

    private fun hours(offset: Int): ZoneClock = { offset * 3_600 }

    private fun clockOf(zoneId: String?): ZoneClock = when (zoneId) {
        "Asia/Shanghai" -> shanghai
        "America/Los_Angeles" -> losAngeles
        "UTC" -> hours(0)
        // The phone's own.
        else -> hours(2)
    }

    private fun AutomationItem.nextRun(language: AppLanguage, atMs: Long = nowMs): String? =
        nextRunText(language, atMs, ::clockOf)

    @Test
    fun howOftenItRuns() {
        val said = listOf(
            Triple("0 2 * * *", "Daily at 02:00", "每天 02:00"),
            Triple("CRON_TZ=Asia/Shanghai 30 9 * * 1-5", "Weekdays at 09:30", "工作日 09:30"),
            Triple("0 9 * * MON-FRI", "Weekdays at 09:00", "工作日 09:00"),
            Triple("0 8 * * 0,6", "Weekends at 08:00", "周末 08:00"),
            Triple("0 9 * * 1", "Mondays at 09:00", "每周一 09:00"),
            Triple("0 9 * * 7", "Sundays at 09:00", "每周日 09:00"),
            Triple("0 9 * * 0,3,1", "Mon, Wed, Sun at 09:00", "每周一、周三、周日 09:00"),
            Triple("0 * * * *", "Hourly", "每小时"),
            Triple("15 * * * *", "Hourly at :15", "每小时第 15 分钟"),
            Triple("5 * * * *", "Hourly at :05", "每小时第 5 分钟"),
            Triple("*/15 * * * *", "Every 15m", "每 15 分钟"),
            Triple("0 */2 * * *", "Every 2h", "每 2 小时"),
            Triple("CRON_TZ=UTC 0 9 1 * *", "0 9 1 * *", "0 9 1 * *"),
            Triple("", "Custom schedule", "自定义时间"),
        )
        for ((cron, english, chinese) in said) {
            assertEquals(english, AutomationScheduleWords.of(cron, en), cron)
            assertEquals(chinese, AutomationScheduleWords.of(cron, zh), cron)
        }
    }

    @Test
    fun aScheduleThereAreNoWordsForIsNotGuessed() {
        for (cron in listOf("0 9 1 * *", "0 9 * 6 *", "0 9 * * FOO", "99 9 * * *", "0 9 * * 1#2", "* * * * *", "@daily")) {
            assertEquals(cron, AutomationScheduleWords.of(cron, en), cron)
        }
    }

    @Test
    fun aRowBeginsWithTheTimeWhateverTheComputerCalledIt() {
        fun row(summary: String, project: String, english: String, chinese: String) {
            val item = item(cron = "CRON_TZ=Asia/Shanghai 0 2 * * *", summary = summary, project = project)
            assertEquals(english, item.rowText(en))
            assertEquals(chinese, item.rowText(zh))
        }
        row("ledger-svc · Daily at 02:00 · Flash", "ledger-svc", "Daily at 02:00 · ledger-svc · Flash", "每天 02:00 · ledger-svc · Flash")
        // The shared engine leaves out "at".
        row("This Computer · Daily 02:00 · Flash", "This Computer", "Daily at 02:00 · Flash", "每天 02:00 · Flash")
        row("All projects · Daily 02:00 · Flash", "All projects", "Daily at 02:00 · All projects · Flash", "每天 02:00 · 所有项目 · Flash")
        row("", "ledger-svc", "Daily at 02:00", "每天 02:00")
    }

    @Test
    fun aMonthlyRunIsNotCalledDailyInItsRow() {
        val monthly = item(cron = "0 9 1 * *", summary = "ledger-svc · Daily 09:00 · Flash")
        assertEquals("0 9 1 * * · ledger-svc · Flash", monthly.rowText(en))
    }

    @Test
    fun withoutAScheduleOnlyTheWordsTheAppKnowsAreItsOwn() {
        val event = item(cron = "", summary = "web-console · On PR opened · Hydrogen", project = "web-console")
        assertEquals("On PR opened · web-console · Hydrogen", event.rowText(zh))
        val listener = item(cron = "", summary = "This Computer · Always On · Background listener", project = "This Computer")
        assertEquals("常驻运行 · 后台监听", listener.rowText(zh))
    }

    @Test
    fun thePageOfOneAutomationReadsLikeItsForm() {
        val afternoon = item(cron = "CRON_TZ=Asia/Shanghai 0 14 * * *")
        assertEquals("Daily at 2:00 PM", afternoon.scheduleText(en))
        assertEquals("每天 14:00", afternoon.scheduleText(zh))
        assertEquals("Daily at 12:00 AM", item(cron = "0 0 * * *").scheduleText(en))
        assertEquals("Weekdays at 1:05 PM", item(cron = "5 13 * * 1-5").scheduleText(en))
        assertEquals("Every week · 9:00 AM", item(cron = "").copy(repeatsLabel = "Every week · 9:00 AM").scheduleText(zh))
    }

    @Test
    fun theNextRunInsideASentence() {
        val said = listOf(
            Triple("0 2 * * *", "tonight, 2:00 AM (GMT+8)", "今晚 02:00（GMT+8）"),
            Triple("0 14 * * *", "today, 2:00 PM (GMT+8)", "今天 14:00（GMT+8）"),
            Triple("0 22 * * *", "tonight, 10:00 PM (GMT+8)", "今晚 22:00（GMT+8）"),
            Triple("0 8 * * *", "tomorrow, 8:00 AM (GMT+8)", "明天 08:00（GMT+8）"),
            Triple("0 9 * * 1", "Mon, 9:00 AM (GMT+8)", "周一 09:00（GMT+8）"),
            Triple("0 9 1 * *", "Dec 1, 9:00 AM (GMT+8)", "12月1日 09:00（GMT+8）"),
            Triple("0 9 * * *", "in 30m", "30 分钟后"),
            Triple("*/20 * * * *", "in 10m", "10 分钟后"),
        )
        for ((fields, english, chinese) in said) {
            val item = item(cron = "CRON_TZ=Asia/Shanghai $fields")
            assertEquals(english, item.nextRun(en), fields)
            assertEquals(chinese, item.nextRun(zh), fields)
        }
    }

    @Test
    fun theNextRunIsToldInTheZoneTheAutomationRunsIn() {
        // 08:30 in Shanghai is 16:30 of the day before in Los Angeles, and 02:30 on this phone.
        assertEquals("tomorrow, 9:00 AM (GMT-8)", item(cron = "CRON_TZ=America/Los_Angeles 0 9 * * *").nextRun(en))
        assertEquals("today, 9:00 AM (GMT+2)", item(cron = "0 9 * * *").nextRun(en))
        // The cloud sends the zone beside the schedule.
        assertEquals("today, 9:00 AM (GMT+0)", item(cron = "0 9 * * *").copy(timezoneLabel = "UTC").nextRun(en))
    }

    @Test
    fun aTimeTheClocksSkipIsNotARun() {
        // 13 March 2027, 12:00 in Los Angeles. In the night after it 2:30 doesn't exist.
        val noon = 1_804_968_000_000L
        // Summer time has begun by then, so the zone is an hour nearer to Greenwich than it is now.
        assertEquals("Mon, 2:30 AM (GMT-7)", item(cron = "CRON_TZ=America/Los_Angeles 30 2 * * *").nextRun(en, atMs = noon))
        assertEquals("tonight, 3:30 AM (GMT-7)", item(cron = "CRON_TZ=America/Los_Angeles 30 3 * * *").nextRun(en, atMs = noon))
        assertEquals("tonight, 1:30 AM (GMT-8)", item(cron = "CRON_TZ=America/Los_Angeles 30 1 * * *").nextRun(en, atMs = noon))
    }

    @Test
    fun aWordForAStateOrAScheduleThatNeverRunsIsNoTime() {
        for (text in listOf("Scheduled", "Active (Cloud)", "Listening", "")) {
            assertNull(item(cron = "").copy(nextRunText = text).nextRun(en), text)
            assertNull(item(cron = "").copy(nextRunText = text).nextRun(zh), text)
        }
        for (cron in listOf("0 9 30 2 *", "/ 21 * * *", "0 25 * * *", "*/0 * * * *", "@daily")) {
            assertNull(item(cron = cron).nextRun(en), cron)
        }
    }

    @Test
    fun aZoneIsSaidAsItsDistanceFromGreenwich() {
        assertEquals("GMT+8", AutomationScheduleWords.zone(8 * 3_600))
        assertEquals("GMT+5:30", AutomationScheduleWords.zone(19_800))
        assertEquals("GMT-3:30", AutomationScheduleWords.zone(-12_600))
        assertEquals("GMT+0", AutomationScheduleWords.zone(0))
    }

    private fun item(cron: String, summary: String = "", project: String = "ledger-svc") = AutomationItem(
        id = "auto-1",
        title = "Nightly audit",
        projectSlug = project,
        scheduleSummary = summary,
        section = AutomationSectionKind.SCHEDULED,
        nextRunText = "Tonight, 02:00",
        lastRunText = "",
        cronExpression = cron,
    )
}
