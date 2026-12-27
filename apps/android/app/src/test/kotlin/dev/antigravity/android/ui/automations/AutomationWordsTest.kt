package dev.antigravity.android.ui.automations

import dev.antigravity.android.ui.time.PageNow
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.AutomationItem
import dev.antigravity.shared.model.AutomationRunRecord
import dev.antigravity.shared.model.AutomationRunStatus
import dev.antigravity.shared.model.AutomationSectionKind
import dev.antigravity.shared.model.UeTime
import org.junit.Assert.assertEquals
import org.junit.Test

class AutomationWordsTest {

    private val now = PageNow(nowMs = 1_790_000_000_000L, utcOffsetSeconds = 0)

    private fun run(status: AutomationRunStatus, atEpochMs: Long) =
        AutomationRunRecord(id = "run-1", status = status, summary = "2 patch bumps", atEpochMs = atEpochMs)

    @Test
    fun aRunSaysHowItWentAndWhen() {
        val done = run(AutomationRunStatus.SUCCEEDED, now.nowMs - 3 * 3_600_000)
        assertEquals("Succeeded · 3h ago", automationRunTitle(done, now, AppLanguage.ENGLISH))
        assertEquals("成功 · 3 小时前", automationRunTitle(done, now, AppLanguage.ZH_HANS))
        assertEquals("Succeeded · 3 hours ago", automationRunTitle(done, now, AppLanguage.ENGLISH, UeTime.Style.VOICE))

        val starting = run(AutomationRunStatus.STARTING, now.nowMs)
        assertEquals("Starting · just now", automationRunTitle(starting, now, AppLanguage.ENGLISH))
        assertEquals("正在启动 · 刚刚", automationRunTitle(starting, now, AppLanguage.ZH_HANS))
    }

    @Test
    fun aRunWithoutATimeSaysOnlyHowItWent() {
        val failed = run(AutomationRunStatus.FAILED, 0L)
        assertEquals("Failed", automationRunTitle(failed, now, AppLanguage.ENGLISH))
        assertEquals("失败", automationRunTitle(failed, now, AppLanguage.ZH_HANS))
    }

    @Test
    fun theLastRunIsShownInTheLanguageOfTheAppAndUnknownWordsAsTheyCame() {
        fun item(text: String, atEpochMs: Long) = AutomationItem(
            id = "auto-1", title = "Nightly audit", projectSlug = "ledger-svc", scheduleSummary = "",
            section = AutomationSectionKind.ALWAYS_ON, nextRunText = "", lastRunText = text, lastRunAtEpochMs = atEpochMs,
        )
        val twoDays = now.nowMs - 2 * 86_400_000L
        assertEquals("Needs review · 2d ago", automationLastRun(item("Needs review", twoDays), now, AppLanguage.ENGLISH))
        assertEquals("待审查 · 2 天前", automationLastRun(item("Needs review", twoDays), now, AppLanguage.ZH_HANS))
        assertEquals("错误 · no such file", automationLastRun(item("Error · no such file", 0L), now, AppLanguage.ZH_HANS))
        assertEquals("", automationLastRun(item("", 0L), now, AppLanguage.ZH_HANS))
    }

    @Test
    fun everyWordOfARunHasItsChinese() {
        val chinese = mapOf(
            "Succeeded" to "成功", "Needs review" to "待审查", "Failed" to "失败", "Starting" to "正在启动", "Running" to "运行中",
            "Ran" to "已运行", "Paused" to "已暂停", "Created" to "已创建", "Resumed" to "已恢复", "Triggered" to "已触发",
        )
        for ((english, word) in chinese) {
            assertEquals(english, automationWord(english, AppLanguage.ENGLISH))
            assertEquals(word, automationWord(english, AppLanguage.ZH_HANS))
        }
        assertEquals(AutomationRunStatus.entries.map { it.displayTitle }.toSet() - chinese.keys, emptySet<String>())
        assertEquals("Exited with 1", automationWord("Exited with 1", AppLanguage.ZH_HANS))
    }

    /** The same lines as `TimesFromOnePlaceTests.lastRunWords` on iPhone. */
    @Test
    fun theWordsOnBothSidesOfADotAreTranslatedAndAReasonStaysAsItCame() {
        assertEquals("Error · timed out", automationWord("Error · timed out", AppLanguage.ENGLISH))
        assertEquals("错误 · timed out", automationWord("Error · timed out", AppLanguage.ZH_HANS))
        assertEquals("失败 · 待审查", automationWord("Failed · Needs review", AppLanguage.ZH_HANS))
        assertEquals("Sidecar is disabled", automationWord("Sidecar is disabled", AppLanguage.ZH_HANS))
        assertEquals("正在重启…", automationWord("Restarting...", AppLanguage.ZH_HANS))
    }

    /** The same words as `displayNextRunCaption` on iPhone. */
    @Test
    fun aPageSaysWhenItsAutomationRunsNextOrWhyNoTimeIsKnown() {
        // 1_790_000_000 is Monday, 21 September 2026, 22:13 in Shanghai.
        val daily = AutomationItem(
            id = "auto-1", title = "Nightly audit", projectSlug = "ledger-svc", scheduleSummary = "",
            section = AutomationSectionKind.SCHEDULED, nextRunText = "Scheduled", lastRunText = "",
            cronExpression = "CRON_TZ=Asia/Shanghai 0 2 * * *",
        )
        fun says(item: AutomationItem, english: String, chinese: String) {
            assertEquals(english, automationNextRunLine(item, "Studio Mac", now.nowMs, AppLanguage.ENGLISH))
            assertEquals(chinese, automationNextRunLine(item, "Studio Mac", now.nowMs, AppLanguage.ZH_HANS))
        }
        says(daily, "Next run tonight, 2:00 AM (GMT+8)", "下次运行 今晚 02:00（GMT+8）")
        says(daily.copy(cronExpression = ""), "Scheduled on Studio Mac", "已在 Studio Mac 上排期")
        says(
            daily.copy(section = AutomationSectionKind.PAUSED),
            "Paused · toggle Active to resume scheduled runs",
            "已暂停 · 开启开关以恢复定时运行",
        )
        says(
            daily.copy(section = AutomationSectionKind.ALWAYS_ON, cronExpression = ""),
            "Listening continuously for matching events",
            "持续监听匹配事件并自动触发",
        )
    }
}
