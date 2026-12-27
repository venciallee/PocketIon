package dev.antigravity.android.ui.automations

import dev.antigravity.android.ui.time.PageNow
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.AutomationItem
import dev.antigravity.shared.model.AutomationRunRecord
import dev.antigravity.shared.model.AutomationRunStatus
import dev.antigravity.shared.model.AutomationSectionKind
import dev.antigravity.shared.model.ComputerWords
import dev.antigravity.shared.model.UeTime
import dev.antigravity.shared.model.UeWords
import dev.antigravity.shared.model.localizedTitle
import dev.antigravity.shared.model.nextRunText

/** What the computer says about a run, in the app's language. A reason or another text of it stays as it came: `错误 · timed out`. */
internal fun automationWord(text: String, language: AppLanguage): String =
    text.split(DOT).joinToString(DOT) { runWord(it, language) }

private const val DOT = " · "

private fun runWord(word: String, language: AppLanguage): String {
    val name = word.trim()
    AutomationRunStatus.entries.firstOrNull { it.displayTitle == name }?.let { return it.localizedTitle(language) }
    return when (name) {
        "Ran" -> language.t("Ran", "已运行")
        "Paused" -> language.t("Paused", "已暂停")
        "Created" -> language.t("Created", "已创建")
        "Resumed" -> language.t("Resumed", "已恢复")
        "Error" -> language.t("Error", "错误")
        "Starting..." -> UeWords.starting(language)
        "Restarting..." -> language.t("Restarting…", "正在重启…")
        AutomationItem.AWAITING_RUN_REPORT_TEXT -> language.t("Triggered", "已触发")
        else -> word
    }
}

/** `Succeeded · 3h ago`, or only the word when the computer didn't say when. */
internal fun automationRunTitle(
    run: AutomationRunRecord,
    now: PageNow,
    language: AppLanguage,
    style: UeTime.Style = UeTime.Style.LINE,
): String = now.after(automationWord(run.status.displayTitle, language), run.atEpochMs, language, style)

/** `Needs review · 2d ago` for the last run of an automation. */
internal fun automationLastRun(
    item: AutomationItem,
    now: PageNow,
    language: AppLanguage,
    style: UeTime.Style = UeTime.Style.LINE,
): String = now.after(automationWord(item.lastRunText, language), item.lastRunAtEpochMs, language, style)

/** `Next run tonight, 2:00 AM (GMT+8)`. Null when nobody knows when that is. */
internal fun automationNextRun(item: AutomationItem, nowMs: Long, language: AppLanguage): String? =
    item.nextRunText(language, nowMs, ::zoneClock)?.let { language.t("Next run $it", "下次运行 $it") }

/** Under the schedule of one automation: when it runs next, or why no time is known. */
internal fun automationNextRunLine(item: AutomationItem, computerName: String?, nowMs: Long, language: AppLanguage): String = when {
    item.section == AutomationSectionKind.PAUSED || item.nextRunText == "Paused" ->
        language.t("Paused · toggle Active to resume scheduled runs", "已暂停 · 开启开关以恢复定时运行")
    item.section == AutomationSectionKind.ALWAYS_ON ->
        language.t("Listening continuously for matching events", "持续监听匹配事件并自动触发")
    else -> automationNextRun(item, nowMs, language)
        ?: ComputerWords.fill(language.t("Scheduled on {name}", "已在 {name} 上排期"), computerName, language)
}
