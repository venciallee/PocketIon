package dev.antigravity.shared.model

import kotlin.math.abs

private const val SECONDS_PER_MINUTE = 60L
private const val MINUTES_PER_HOUR = 60
private const val MILLIS_PER_SECOND = 1_000L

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
 * When an automation runs, in the language of the app. Computers describe it in English, and the next time in the zone of
 * whoever asked. So the words are made here from the schedule itself, each time they are shown.
 *
 * Mirrored by `AutomationScheduleWords.swift`.
 */
public object AutomationScheduleWords {
    private val sundayFirst = listOf(
        "Sun" to "周日", "Mon" to "周一", "Tue" to "周二", "Wed" to "周三", "Thu" to "周四", "Fri" to "周五", "Sat" to "周六",
    )
    private val plurals = listOf("Sundays", "Mondays", "Tuesdays", "Wednesdays", "Thursdays", "Fridays", "Saturdays")
    private val workdays = (1..5).toSet()
    private val weekend = setOf(0, 6)

    /** `Daily at 02:00`, `每天 02:00`. A schedule there are no words for stays as the computer wrote it, without its zone. */
    public fun of(cron: String, language: AppLanguage, clock: AutomationClock = AutomationClock.LIST): String {
        val schedule = AutomationCron.of(cron)
        if (schedule.isEmpty) return language.t("Custom schedule", "自定义时间")
        return words(schedule, language, clock) ?: schedule.text
    }

    /** `GMT+8`, `GMT+5:30`, `GMT-3`. */
    public fun zone(offsetSeconds: Int): String {
        val minutes = offsetSeconds / SECONDS_PER_MINUTE.toInt()
        val rest = abs(minutes) % MINUTES_PER_HOUR
        val tail = if (rest == 0) "" else ":${rest.toString().padStart(2, '0')}"
        return "GMT${if (minutes < 0) "-" else "+"}${abs(minutes) / MINUTES_PER_HOUR}$tail"
    }

    /** `Mon`, `周一`. `0` is Sunday. */
    internal fun weekday(day: Int, language: AppLanguage): String = sundayFirst[day].let { (en, zh) -> language.t(en, zh) }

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

    private fun words(schedule: AutomationCron, language: AppLanguage, clock: AutomationClock): String? {
        val any = AutomationCron.ANY
        val fields = schedule.fields
        if (!schedule.isWhole || fields[AutomationCron.DATE] != any || fields[AutomationCron.MONTH] != any) return null
        val hourField = fields[AutomationCron.HOUR]
        val isEveryDay = fields[AutomationCron.WEEKDAY] == any
        if (hourField == any && isEveryDay) return withinTheHour(fields[AutomationCron.MINUTE], language)
        if (hourField.startsWith("*/") && isEveryDay) {
            val step = hourField.drop(2).toIntOrNull() ?: return null
            return language.t("Every ${step}h", "每 $step 小时")
        }
        val minute = fields[AutomationCron.MINUTE].toIntOrNull()?.takeIf { it in 0..59 } ?: return null
        val hour = hourField.toIntOrNull()?.takeIf { it in 0..23 } ?: return null
        val days = if (isEveryDay) language.t("Daily", "每天") else runDays(schedule.weekdays ?: return null, language)
        val time = clock.time(hour, minute, language)
        return language.t("$days at $time", "$days $time")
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

    /** `Weekdays`, `Mondays`, `Mon, Wed`. */
    private fun runDays(days: Set<Int>, language: AppLanguage): String {
        if (days == workdays) return language.t("Weekdays", "工作日")
        if (days == weekend) return language.t("Weekends", "周末")
        days.singleOrNull()?.let { return language.t(plurals[it], "每${weekday(it, language)}") }
        // The week begins on Monday, as in the form.
        val names = days.sortedBy { (it + 6) % 7 }.map { weekday(it, language) }
        return language.t(names.joinToString(", "), "每" + names.joinToString("、"))
    }
}

/** The next time an automation runs, as people say it. */
internal sealed interface AutomationNextRun {
    /** Within the hour. */
    data class InMinutes(val minutes: Int) : AutomationNextRun

    /** [offsetSeconds] is the distance from Greenwich at that time. Until then the clocks may change. */
    data class At(val day: Day, val hour: Int, val minute: Int, val offsetSeconds: Int) : AutomationNextRun

    sealed interface Day {
        data object Today : Day
        data object Tonight : Day
        data object Tomorrow : Day

        /** Within a week. `0` is Sunday. */
        data class Weekday(val weekday: Int) : Day

        /** Later than that. */
        data class Date(val month: Int, val date: Int) : Day
    }

    /** `tonight, 10:00 PM`, after other words. Names of days and months keep their capital. */
    fun textInSentence(language: AppLanguage): String = when (this) {
        is InMinutes -> language.t("in ${minutes}m", "$minutes 分钟后")
        is At -> {
            val time = AutomationClock.PAGE.time(hour, minute, language)
            val name = when (day) {
                Day.Today -> language.t("today", "今天")
                Day.Tonight -> language.t("tonight", "今晚")
                Day.Tomorrow -> language.t("tomorrow", "明天")
                is Day.Weekday -> AutomationScheduleWords.weekday(day.weekday, language)
                is Day.Date -> language.t("${UeTime.months[day.month - 1]} ${day.date}", "${day.month}月${day.date}日")
            }
            language.t("$name, $time", "$name $time")
        }
    }

    companion object {
        private const val SECONDS_PER_HOUR = 3_600L

        /** A run in the evening or before this hour is tonight. */
        private const val NIGHT_ENDS = 5
        private const val EVENING_BEGINS = 19
        private const val DAYS_IN_WEEK = 7

        /** Null when [cron] never runs or can't be read. Days begin and times are read by [clock]. */
        fun of(cron: AutomationCron, now: Long, clock: ZoneClock): AutomationNextRun? {
            val next = cron.next(now, clock) ?: return null
            val wait = next - now
            if (wait < SECONDS_PER_HOUR) {
                return InMinutes(((wait + SECONDS_PER_MINUTE - 1) / SECONDS_PER_MINUTE).toInt())
            }
            val offsetSeconds = clock(next)
            val local = next + offsetSeconds
            val nextDay = local.floorDiv(SECONDS_PER_DAY)
            val minuteOfDay = (local.mod(SECONDS_PER_DAY) / SECONDS_PER_MINUTE).toInt()
            val hour = minuteOfDay / MINUTES_PER_HOUR
            val day = when (val days = nextDay - (now + clock(now)).floorDiv(SECONDS_PER_DAY)) {
                0L -> if (hour >= EVENING_BEGINS || hour < NIGHT_ENDS) Day.Tonight else Day.Today
                1L -> if (hour < NIGHT_ENDS) Day.Tonight else Day.Tomorrow
                else -> if (days < DAYS_IN_WEEK) {
                    Day.Weekday(AutomationCron.weekdayOf(nextDay))
                } else {
                    UeTime.civil(nextDay).let { (_, month, date) -> Day.Date(month, date) }
                }
            }
            return At(day, hour, minuteOfDay % MINUTES_PER_HOUR, offsetSeconds)
        }
    }
}

/**
 * The zone its times are meant in, null when nobody said it. It stands in front of the schedule. The cloud sends it on its own.
 */
public val AutomationItem.zoneId: String?
    get() = AutomationCron.of(cronExpression).zoneId ?: timezoneLabel.trim().takeIf { it == "UTC" || '/' in it }

/** For its row in a list: `Daily at 02:00 · ledger-svc · Flash`. */
public fun AutomationItem.rowText(language: AppLanguage): String =
    AutomationListPresentation.rowSubtitle(
        scheduleSummary = scheduleSummary,
        projectSlug = projectSlug,
        schedule = if (cronExpression.isBlank()) null else AutomationScheduleWords.of(cronExpression, language),
    ).split(" · ").joinToString(" · ") { AutomationScheduleWords.hostWord(it, language) }

/** For its page: `Daily at 2:00 AM`. Without a schedule it is what the computer wrote. */
public fun AutomationItem.scheduleText(language: AppLanguage): String =
    if (cronExpression.isBlank()) {
        AutomationScheduleWords.hostWord(repeatsLabel.ifBlank { scheduleSummary }.trim(), language)
    } else {
        AutomationScheduleWords.of(cronExpression, language, AutomationClock.PAGE)
    }

/**
 * After `Next run`: `tonight, 2:00 AM (GMT+8)`, in the time zone the automation runs in. Null when nobody knows it.
 * [clockOf] is asked for the zone, null stands for the phone's own.
 */
public fun AutomationItem.nextRunText(language: AppLanguage, nowMs: Long, clockOf: (zoneId: String?) -> ZoneClock): String? {
    if (cronExpression.isBlank()) return hostNextRunText(language)
    val now = nowMs.floorDiv(MILLIS_PER_SECOND)
    val next = AutomationNextRun.of(AutomationCron.of(cronExpression), now, clockOf(zoneId)) ?: return null
    val text = next.textInSentence(language)
    return when (next) {
        is AutomationNextRun.InMinutes -> text
        is AutomationNextRun.At -> {
            val label = AutomationScheduleWords.zone(next.offsetSeconds)
            language.t("$text ($label)", "$text（$label）")
        }
    }
}

/** Without a schedule there is only what the computer wrote, in English. Its words for a state are no time. */
private fun AutomationItem.hostNextRunText(language: AppLanguage): String? =
    nextRunText.trim().takeIf { text -> language == AppLanguage.ENGLISH && text.any(Char::isDigit) }
