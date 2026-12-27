package dev.antigravity.shared.model

/** How a time of the day is written. */
public enum class AutomationClock {
    /** `14:30`, in a list. */
    LIST,

    /** `2:30 PM` in English, on the page of one automation and in its form. */
    PAGE,
    ;

    public fun time(hour: Int, minute: Int, language: AppLanguage): String {
        val minutes = minute.toString().padStart(2, '0')
        val short = "${hour.toString().padStart(2, '0')}:$minutes"
        if (this == LIST) return short
        val half = if (hour < NOON) "AM" else "PM"
        return language.t("${(hour + NOON - 1) % NOON + 1}:$minutes $half", short)
    }

    private companion object {
        const val NOON = 12
    }
}

/**
 * When an automation runs, in the language of the app. Computers describe it in English, so the words are made here from the
 * schedule itself each time they are shown.
 *
 * Mirrored by `AutomationScheduleWords.swift`.
 */
public object AutomationScheduleWords {
    private const val CRON_FIELDS = 5
    private val sundayFirst = listOf(
        "Sun" to "周日", "Mon" to "周一", "Tue" to "周二", "Wed" to "周三", "Thu" to "周四", "Fri" to "周五", "Sat" to "周六",
    )
    private val plurals = listOf("Sundays", "Mondays", "Tuesdays", "Wednesdays", "Thursdays", "Fridays", "Saturdays")
    private val workdays = (1..5).toSet()
    private val weekend = setOf(0, 6)

    /** `Daily at 02:00`, `每天 02:00`. Null when [cron] is none, or one there are no words for. */
    public fun of(cron: String, language: AppLanguage, clock: AutomationClock = AutomationClock.LIST): String? {
        val fields = cron.trim().split(Regex("\\s+")).filterNot { it.startsWith("CRON_TZ=") || it.startsWith("TZ=") }
        if (fields.size != CRON_FIELDS || fields[2] != "*" || fields[3] != "*") return null
        val (minuteField, hourField) = fields
        val dayField = fields[4]
        if (hourField == "*" && dayField == "*") return withinTheHour(minuteField, language)
        if (hourField.startsWith("*/") && dayField == "*") {
            val step = hourField.drop(2).toIntOrNull() ?: return null
            return language.t("Every ${step}h", "每 $step 小时")
        }
        val minute = minuteField.toIntOrNull()?.takeIf { it in 0..59 } ?: return null
        val hour = hourField.toIntOrNull()?.takeIf { it in 0..23 } ?: return null
        val days = runDays(dayField, language) ?: return null
        val time = clock.time(hour, minute, language)
        return language.t("$days at $time", "$days $time")
    }

    /** What a computer writes for the next run, `Tonight, 22:00`: `今晚 22:00` in Chinese. Null when it is no time. */
    public fun nextRun(sent: String, language: AppLanguage): String? {
        val text = sent.trim()
        if (language == AppLanguage.ENGLISH) return text.ifEmpty { null }
        val day = text.substringBefore(", ", missingDelimiterValue = "")
        val time = text.substringAfter(", ").trim()
        val word = when (day) {
            "Today" -> "今天"
            "Tonight" -> "今晚"
            "Tomorrow" -> "明天"
            else -> sundayFirst.firstOrNull { it.first == day }?.second
        } ?: return null
        return "$word $time"
    }

    /** Words computers send in place of a schedule or a project. */
    internal fun hostWord(word: String, language: AppLanguage): String = when (word) {
        "Always On", "Always on" -> UeWords.alwaysOn(language)
        "All projects" -> language.t("All projects", "所有项目")
        "Scheduled" -> language.t("Scheduled", "定时")
        "Event trigger" -> language.t("Event trigger", "事件触发")
        "Background listener" -> language.t("Background listener", "后台监听")
        "Custom schedule" -> language.t("Custom schedule", "自定义时间")
        else -> word
    }

    private fun withinTheHour(minuteField: String, language: AppLanguage): String? {
        if (minuteField.startsWith("*/")) {
            val step = minuteField.drop(2).toIntOrNull() ?: return null
            return language.t("Every ${step}m", "每 $step 分钟")
        }
        val minute = minuteField.toIntOrNull()?.takeIf { it in 0..59 } ?: return null
        if (minute == 0) return language.t("Hourly", "每小时")
        return language.t("Hourly at :${minute.toString().padStart(2, '0')}", "每小时第 $minute 分钟")
    }

    /** `Daily`, `Weekdays`, `Mondays` for the weekday field of a cron expression. */
    private fun runDays(field: String, language: AppLanguage): String? {
        if (field == "*") return language.t("Daily", "每天")
        val days = weekdays(field) ?: return null
        if (days == workdays) return language.t("Weekdays", "工作日")
        if (days == weekend) return language.t("Weekends", "周末")
        days.singleOrNull()?.let { return language.t(plurals[it], "每${sundayFirst[it].second}") }
        // The week begins on Monday, as in the form.
        val names = days.sortedBy { (it + 6) % 7 }.map { sundayFirst[it] }
        return language.t(names.joinToString(", ") { it.first }, "每" + names.joinToString("、") { it.second })
    }

    /** `1-5`, `MON,WED`, `0`. Sunday is `0`, and `7` too. */
    private fun weekdays(field: String): Set<Int>? {
        val days = field.split(",").flatMap { part ->
            val ends = part.split("-").map { weekday(it) ?: return null }
            when (ends.size) {
                1 -> ends
                2 -> (ends[0]..ends[1]).toList()
                else -> return null
            }
        }
        return days.map { it % 7 }.toSet().takeIf { it.isNotEmpty() }
    }

    private fun weekday(text: String): Int? =
        text.toIntOrNull()?.takeIf { it in 0..7 }
            ?: sundayFirst.indexOfFirst { it.first.equals(text, ignoreCase = true) }.takeIf { it >= 0 }
}

/** For its row in a list: `Daily at 02:00 · ledger-svc · Flash`. */
public fun AutomationItem.rowText(language: AppLanguage): String =
    AutomationListPresentation.rowSubtitle(
        scheduleSummary = scheduleSummary,
        projectSlug = projectSlug,
        schedule = AutomationScheduleWords.of(cronExpression, language),
    ).split(" · ").joinToString(" · ") { AutomationScheduleWords.hostWord(it, language) }

/** For its page: `Daily at 2:00 AM`. Without a schedule that can be read it is what the computer wrote. */
public fun AutomationItem.scheduleText(language: AppLanguage): String =
    AutomationScheduleWords.of(cronExpression, language, AutomationClock.PAGE)
        ?: AutomationScheduleWords.hostWord(repeatsLabel.ifBlank { scheduleSummary }.trim(), language)
