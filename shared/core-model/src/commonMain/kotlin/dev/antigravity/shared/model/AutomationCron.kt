package dev.antigravity.shared.model

private const val SECONDS_PER_MINUTE = 60L
private const val SECONDS_PER_HOUR = 3_600L
internal const val SECONDS_PER_DAY: Long = 86_400L
private const val DAYS_PER_WEEK = 7

/** 1970-01-01 was a Thursday. */
private const val WEEKDAY_OF_DAY_ZERO = 4L

/** Four years and a day: whoever runs on 29 February is found too. */
private const val DAYS_AHEAD = 1_461L

/** No zone moves its clocks by more than this at once. */
private const val LONGEST_CLOCK_CHANGE = 2 * SECONDS_PER_HOUR

/** How far the clocks of a zone are from UTC at a moment, both in seconds. */
public typealias ZoneClock = (epochSeconds: Long) -> Int

/** A schedule as computers store it: `CRON_TZ=Asia/Shanghai 0 2 * * *`. */
internal class AutomationCron private constructor(val zoneId: String?, val fields: List<String>) {

    val isEmpty: Boolean get() = fields.isEmpty()

    /** The schedule without its zone, for one there are no words for. */
    val text: String get() = fields.joinToString(" ")

    val isWhole: Boolean get() = fields.size == FIELDS

    /** The days of the week it names, `0` is Sunday. Null when the field can't be read. */
    val weekdays: Set<Int>? by lazy(LazyThreadSafetyMode.NONE) {
        val numbers = dayNames.foldIndexed(fields[WEEKDAY].uppercase()) { day, field, name -> field.replace(name, "$day") }
        values(numbers, 0..DAYS_PER_WEEK)?.map { it % DAYS_PER_WEEK }?.toSet()
    }

    /** The first moment after [now] it names, in seconds. Null when it never comes, or can't be read. */
    fun next(now: Long, clock: ZoneClock): Long? {
        if (!isWhole) return null
        val minutes = values(fields[MINUTE], 0..59) ?: return null
        val hours = values(fields[HOUR], 0..23) ?: return null
        val dates = values(fields[DATE], 1..31) ?: return null
        val months = values(fields[MONTH], 1..12) ?: return null
        val weekdays = weekdays ?: return null

        fun runsOn(day: Long): Boolean {
            val (_, month, date) = UeTime.civil(day)
            val isWeekday = weekdayOf(day) in weekdays
            return month in months && when (ANY) {
                fields[DATE] -> isWeekday
                fields[WEEKDAY] -> date in dates
                else -> date in dates || isWeekday
            }
        }

        val localNow = now + clock(now)
        val today = localNow.floorDiv(SECONDS_PER_DAY)
        for (day in today..today + DAYS_AHEAD) {
            if (!runsOn(day)) continue
            for (hour in hours) for (minute in minutes) {
                val local = day * SECONDS_PER_DAY + hour * SECONDS_PER_HOUR + minute * SECONDS_PER_MINUTE
                if (local < localNow - LONGEST_CLOCK_CHANGE) continue
                moment(local, clock)?.takeIf { it > now }?.let { return it }
            }
        }
        return null
    }

    companion object {
        const val ANY: String = "*"
        const val MINUTE: Int = 0
        const val HOUR: Int = 1
        const val DATE: Int = 2
        const val MONTH: Int = 3
        const val WEEKDAY: Int = 4
        private const val FIELDS = 5
        private val zonePrefixes = listOf("CRON_TZ=", "TZ=")
        private val dayNames = listOf("SUN", "MON", "TUE", "WED", "THU", "FRI", "SAT")

        fun of(raw: String): AutomationCron {
            val parts = raw.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
            val prefix = zonePrefixes.firstOrNull { parts.firstOrNull()?.startsWith(it) == true }
                ?: return AutomationCron(zoneId = null, fields = parts)
            return AutomationCron(zoneId = parts.first().removePrefix(prefix).ifEmpty { null }, fields = parts.drop(1))
        }

        fun weekdayOf(day: Long): Int = (day + WEEKDAY_OF_DAY_ZERO).mod(DAYS_PER_WEEK)

        /** When the clocks of a zone show [local]. Null when they skip it, the first of the two when they show it twice. */
        private fun moment(local: Long, clock: ZoneClock): Long? =
            listOf(local - SECONDS_PER_DAY, local + SECONDS_PER_DAY)
                .map { local - clock(it) }
                .filter { it + clock(it) == local }
                .minOrNull()

        /** The numbers of one field: `*`, `5`, `1-5`, `1,3`, each also with a step, as in `0-30/10`. */
        private fun values(field: String, range: IntRange): List<Int>? =
            field.split(",").flatMap { part ->
                val span = part.substringBefore("/")
                val hasStep = '/' in part
                val every = (if (hasStep) part.substringAfter("/").toIntOrNull() else 1)?.takeIf { it > 0 } ?: return null
                val ends = if (span == ANY) {
                    listOf(range.first, range.last)
                } else {
                    span.split("-").map { end -> end.toIntOrNull()?.takeIf { it in range } ?: return null }
                }
                val last = ends.getOrNull(1) ?: if (hasStep) range.last else ends.first()
                if (ends.size > 2 || ends.first() > last) return null
                (ends.first()..last).step(every)
            }.distinct().sorted()
    }
}
