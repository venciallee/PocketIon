package dev.antigravity.android.ui.automations

import dev.antigravity.android.ui.time.PageNow
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.AutomationItem
import dev.antigravity.shared.model.AutomationRunRecord
import dev.antigravity.shared.model.AutomationRunStatus
import dev.antigravity.shared.model.UeTime
import dev.antigravity.shared.model.UeWords
import dev.antigravity.shared.model.localizedTitle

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
