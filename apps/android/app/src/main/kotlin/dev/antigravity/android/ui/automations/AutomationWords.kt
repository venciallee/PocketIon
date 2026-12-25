package dev.antigravity.android.ui.automations

import dev.antigravity.android.ui.time.PageNow
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.AutomationItem
import dev.antigravity.shared.model.AutomationRunRecord
import dev.antigravity.shared.model.AutomationRunStatus
import dev.antigravity.shared.model.UeTime
import dev.antigravity.shared.model.localizedTitle

/** What the computer says about a run, in the app's language. A word that isn't known here is shown as it came. */
internal fun automationWord(word: String, language: AppLanguage): String {
    val name = word.trim()
    AutomationRunStatus.entries.firstOrNull { it.displayTitle == name }?.let { return it.localizedTitle(language) }
    return when (name) {
        "Ran" -> language.t("Ran", "已运行")
        "Paused" -> language.t("Paused", "已暂停")
        "Created" -> language.t("Created", "已创建")
        "Resumed" -> language.t("Resumed", "已恢复")
        "Triggered" -> language.t("Triggered", "已触发")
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
