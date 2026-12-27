package dev.antigravity.android.ui.automations

import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.AutomationClock
import dev.antigravity.shared.model.AutomationItem
import dev.antigravity.shared.model.AutomationListPresentation
import dev.antigravity.shared.model.AutomationScheduleWords
import dev.antigravity.shared.model.AutomationSectionKind
import dev.antigravity.shared.model.ZoneClock
import dev.antigravity.shared.model.zoneId
import dev.antigravity.shared.protocol.DirectOnePlatformCodec
import java.util.TimeZone

/** How often an automation runs. [wire] is the word the shared store keeps for it. */
internal enum class AutomationCadence(val wire: String) {
    DAILY("Every day"),
    WEEKDAYS("Weekdays"),
    WEEKLY("Every week"),
    HOURLY("Every hour"),
}

/**
 * The Schedule line of New and Edit Automation. [cadence] is `null` for a cron the form has no words for (every 15
 * minutes, the first of the month): such a schedule is shown as the host wrote it and kept until a cadence is picked.
 */
internal data class AutomationSchedule(
    val cadence: AutomationCadence?,
    val hour: Int = DEFAULT_HOUR,
    val minute: Int = 0,
    /** Cron day of the week, `0` is Sunday. Only used by [AutomationCadence.WEEKLY]. */
    val weekday: Int = MONDAY,
    /** `CRON_TZ` of the automation; the phone's own zone for a new one. */
    val zoneId: String = TimeZone.getDefault().id,
) : java.io.Serializable {
    /** `9:15 AM`, or only `:15` for a run every hour. This is what the store keeps. */
    val timeLabel: String
        get() = timeLabel(AppLanguage.ENGLISH)

    /** The same for the form, in the language of the app. */
    fun timeLabel(language: AppLanguage): String =
        if (cadence == AutomationCadence.HOURLY) minuteLabel(minute) else AutomationClock.PAGE.time(hour, minute, language)

    fun toCron(): String? {
        val fields = when (cadence) {
            AutomationCadence.HOURLY -> "$minute * * * *"
            AutomationCadence.DAILY -> "$minute $hour * * *"
            AutomationCadence.WEEKDAYS -> "$minute $hour * * 1-5"
            AutomationCadence.WEEKLY -> "$minute $hour * * $weekday"
            null -> return null
        }
        return "CRON_TZ=$zoneId $fields"
    }

    companion object {
        const val DEFAULT_HOUR = 9
        const val MONDAY = 1
        private const val CRON_FIELD_COUNT = 5
        private const val DAYS_IN_WEEK = 7
        private val ZONE_PREFIXES = listOf("CRON_TZ=", "TZ=")

        fun of(automation: AutomationItem): AutomationSchedule =
            if (automation.cronExpression.isNotBlank()) {
                fromCron(automation.cronExpression, automation.zoneId)
            } else {
                fromLabels(automation.repeatsLabel, automation.timeLabel)
            }

        /** [knownZone] is the zone of a schedule that doesn't name one itself. */
        fun fromCron(cron: String, knownZone: String? = null): AutomationSchedule {
            val tokens = cron.trim().split(Regex("\\s+"))
            val prefix = ZONE_PREFIXES.firstOrNull { tokens.first().startsWith(it) }
            val zone = prefix?.let { tokens.first().removePrefix(it) }?.takeIf { it.isNotEmpty() }
                ?: knownZone ?: TimeZone.getDefault().id
            val fields = if (prefix != null) tokens.drop(1) else tokens
            val custom = AutomationSchedule(cadence = null, zoneId = zone)
            if (fields.size != CRON_FIELD_COUNT || fields[2] != "*" || fields[3] != "*") return custom
            val minute = fields[0].toIntOrNull()?.takeIf { it in 0..59 } ?: return custom
            val day = fields[4]
            if (fields[1] == "*") {
                return if (day == "*") AutomationSchedule(AutomationCadence.HOURLY, minute = minute, zoneId = zone) else custom
            }
            val hour = fields[1].toIntOrNull()?.takeIf { it in 0..23 } ?: return custom
            val weekday = day.toIntOrNull()?.takeIf { it in 0..DAYS_IN_WEEK }
            return when {
                day == "*" -> AutomationSchedule(AutomationCadence.DAILY, hour, minute, zoneId = zone)
                day == "1-5" -> AutomationSchedule(AutomationCadence.WEEKDAYS, hour, minute, zoneId = zone)
                weekday != null -> AutomationSchedule(AutomationCadence.WEEKLY, hour, minute, weekday % DAYS_IN_WEEK, zone)
                else -> custom
            }
        }

        /** Hosts that send no cron still describe it: `Every week · 9:00 AM`. */
        private fun fromLabels(repeats: String, time: String): AutomationSchedule {
            val words = repeats.lowercase()
            val cadence = when {
                "hour" in words -> AutomationCadence.HOURLY
                "weekday" in words -> AutomationCadence.WEEKDAYS
                "week" in words -> AutomationCadence.WEEKLY
                else -> AutomationCadence.DAILY
            }
            val (hour, minute) = parseTime(time) ?: (DEFAULT_HOUR to 0)
            return AutomationSchedule(cadence, hour, minute)
        }

        internal fun parseTime(label: String): Pair<Int, Int>? {
            val match = Regex("""(\d{1,2}):(\d{2})\s*([AaPp][Mm])?""").find(label) ?: return null
            val (rawHour, rawMinute, half) = match.destructured
            val base = rawHour.toInt()
            val hour = when (half.uppercase()) {
                "AM" -> base % 12
                "PM" -> base % 12 + 12
                else -> base
            }
            val minute = rawMinute.toInt()
            return if (hour in 0..23 && minute in 0..59) hour to minute else null
        }

        fun minuteLabel(minute: Int): String = ":${minute.toString().padStart(2, '0')}"
    }
}

/** Every half hour, and whatever time the automation already has. */
internal fun automationTimeChoices(schedule: AutomationSchedule): List<Pair<Int, Int>> =
    ((0 until 24).flatMap { listOf(it to 0, it to 30) } + (schedule.hour to schedule.minute))
        .distinct()
        .sortedBy { (hour, minute) -> hour * 60 + minute }

/** Quarter hours for an hourly run, and the minute it already has. */
internal fun automationMinuteChoices(schedule: AutomationSchedule): List<Int> =
    (listOf(0, 15, 30, 45) + schedule.minute).distinct().sorted()

/** `GMT+8`, `GMT+5:30`, `GMT-3`. */
internal fun shortZoneLabel(zoneId: String, atEpochMs: Long): String =
    AutomationScheduleWords.zone(zoneClock(zoneId)(atEpochMs / 1_000))

/** The clocks of [zoneId], or the phone's own for none and for one the phone doesn't know. Java would take GMT for that one. */
internal fun zoneClock(zoneId: String?): ZoneClock {
    val known = zoneId?.let { TimeZone.getTimeZone(it) }?.takeIf { it.id != "GMT" || zoneId == "GMT" }
    val zone = known ?: TimeZone.getDefault()
    return { epochSeconds -> zone.getOffset(epochSeconds * 1_000) / 1_000 }
}

private const val AUTOMATION_NAME_MAX_LENGTH = 48

/** The name that is saved: what was typed, or the start of the first line of the instructions. */
internal fun effectiveAutomationName(typed: String, instructions: String): String =
    typed.trim().ifEmpty {
        instructions.trim().lineSequence().first().trim().take(AUTOMATION_NAME_MAX_LENGTH).trimEnd()
    }

/** Which files a run starts in. The slugs are the ones the host stores. */
internal object AutomationProjectSlug {
    const val NONE = "This Computer"
    const val ALL = "All projects"

    fun isNone(slug: String): Boolean = slug.isBlank() || AutomationListPresentation.namesNoProject(slug)

    fun isAll(slug: String): Boolean = slug.equals(ALL, ignoreCase = true)
}

/** What the Project menu offers above the projects themselves. */
internal data class AutomationProjectChoices(val offersNone: Boolean, val offersAll: Boolean) {
    companion object {
        /** The cloud has no way to open an automation to every project. */
        fun forNew(isCloud: Boolean) = AutomationProjectChoices(offersNone = true, offersAll = !isCloud)

        /**
         * A saved automation can't have its project taken away, and the cloud can't open one to every project: neither
         * is sent on save. So Edit only shows the choice the automation already has.
         */
        fun forEdit(original: AutomationItem?): AutomationProjectChoices {
            val slug = original?.projectSlug.orEmpty()
            return AutomationProjectChoices(
                offersNone = AutomationProjectSlug.isNone(slug),
                offersAll = original?.isCloudAutomation != true || AutomationProjectSlug.isAll(slug),
            )
        }
    }
}

internal val AutomationItem.isCloudAutomation: Boolean
    get() = DirectOnePlatformCodec.isCloudTriggerAutomationId(id, originInstanceUuid)

/** Saving writes a schedule, which would turn one that listens for events into a timed job. A paused one still listens. */
internal val AutomationItem.isStartedByEvents: Boolean
    get() = section == AutomationSectionKind.ALWAYS_ON || !isScheduleBuiltin
