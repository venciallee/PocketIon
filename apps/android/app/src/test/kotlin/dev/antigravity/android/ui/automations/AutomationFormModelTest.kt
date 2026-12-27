package dev.antigravity.android.ui.automations

import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.AutomationItem
import dev.antigravity.shared.model.AutomationProjectChange
import dev.antigravity.shared.model.AutomationSectionKind
import dev.antigravity.shared.model.ProjectWorkspace
import dev.antigravity.shared.protocol.DirectOnePlatformCodec
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AutomationFormModelTest {

    private val zone = "Asia/Shanghai"

    private fun automation(cron: String = "", repeats: String = "", time: String = "") = AutomationItem(
        id = "auto-1",
        title = "Weekly report",
        projectSlug = "ledger-svc",
        scheduleSummary = "",
        section = AutomationSectionKind.SCHEDULED,
        nextRunText = "",
        lastRunText = "",
        cronExpression = cron,
        repeatsLabel = repeats,
        timeLabel = time,
    )

    @Test
    fun `only a project that did change is sent to the computer`() {
        val projects = listOf(
            ProjectWorkspace(id = "p2", name = "web-console", pathDisplay = "", workspaceUri = "", localProjectId = "local-2"),
        )
        val local = automation()
        assertNull(projectChange(local, "ledger-svc", projects))
        assertEquals(AutomationProjectChange(projectId = "local-2"), projectChange(local, "web-console", projects))
        assertEquals(AutomationProjectChange(allProjects = true), projectChange(local, AutomationProjectSlug.ALL, projects))
        assertNull(projectChange(local, AutomationProjectSlug.NONE, projects))
        val cloud = local.copy(originInstanceUuid = DirectOnePlatformCodec.CLOUD_TRIGGER_ORIGIN_UUID)
        assertNull(projectChange(cloud, "web-console", projects))
    }

    @Test
    fun `every cadence survives a round trip through cron`() {
        val schedules = listOf(
            AutomationSchedule(AutomationCadence.DAILY, 2, 0, zoneId = zone),
            AutomationSchedule(AutomationCadence.WEEKDAYS, 9, 30, zoneId = zone),
            AutomationSchedule(AutomationCadence.WEEKLY, 17, 45, weekday = 5, zoneId = zone),
            AutomationSchedule(AutomationCadence.HOURLY, minute = 15, zoneId = zone),
        )
        schedules.forEach { schedule ->
            assertEquals(schedule, AutomationSchedule.fromCron(schedule.toCron().orEmpty()))
        }
    }

    @Test
    fun `an automation that runs weekly opens as weekly, not as daily`() {
        val schedule = AutomationSchedule.of(automation(cron = "CRON_TZ=$zone 0 9 * * 1", repeats = "Every day"))
        assertEquals(AutomationSchedule(AutomationCadence.WEEKLY, 9, 0, weekday = 1, zoneId = zone), schedule)
    }

    @Test
    fun `Sunday is 0 and 7`() {
        assertEquals(0, AutomationSchedule.fromCron("0 9 * * 7").weekday)
        assertEquals(0, AutomationSchedule.fromCron("0 9 * * 0").weekday)
    }

    @Test
    fun `a cron the form has no words for is kept, not rewritten`() {
        listOf("*/15 * * * *", "0 9 1 * *", "0 9 * 6 *", "0 9,17 * * *", "0 9 * * 1,3", "61 9 * * *", "0 25 * * *", "@daily", "")
            .forEach { cron ->
                val schedule = AutomationSchedule.fromCron(cron)
                assertNull(cron, schedule.cadence)
                assertNull(cron, schedule.toCron())
            }
    }

    @Test
    fun `without a cron the words of the host decide`() {
        val weekly = AutomationSchedule.of(automation(repeats = "Every week", time = "5:30 PM"))
        assertEquals(AutomationCadence.WEEKLY, weekly.cadence)
        assertEquals(17 to 30, weekly.hour to weekly.minute)
        assertEquals(AutomationCadence.WEEKDAYS, AutomationSchedule.of(automation(repeats = "Weekdays")).cadence)
        assertEquals(AutomationCadence.HOURLY, AutomationSchedule.of(automation(repeats = "Every hour")).cadence)
        assertEquals(AutomationCadence.DAILY, AutomationSchedule.of(automation()).cadence)
    }

    @Test
    fun `times read and write as twelve hours`() {
        fun label(hour: Int, minute: Int) = AutomationSchedule(AutomationCadence.DAILY, hour, minute, zoneId = zone).timeLabel
        assertEquals("12:00 AM", label(0, 0))
        assertEquals("12:05 PM", label(12, 5))
        assertEquals("9:00 AM", label(9, 0))
        assertEquals(0 to 0, AutomationSchedule.parseTime("12:00 AM"))
        assertEquals(12 to 5, AutomationSchedule.parseTime("12:05 pm"))
        assertEquals(21 to 40, AutomationSchedule.parseTime("21:40"))
        assertNull(AutomationSchedule.parseTime("25:00"))
        assertNull(AutomationSchedule.parseTime("soon"))
    }

    @Test
    fun `the form shows the time in the language of the app and stores it in one`() {
        val afternoon = AutomationSchedule(AutomationCadence.DAILY, 14, 0, zoneId = zone)
        assertEquals("2:00 PM", afternoon.timeLabel(AppLanguage.ENGLISH))
        assertEquals("14:00", afternoon.timeLabel(AppLanguage.ZH_HANS))
        assertEquals("2:00 PM", afternoon.timeLabel)
    }

    @Test
    fun `an automation of the cloud keeps the zone that came beside its schedule`() {
        val cloud = automation(cron = "0 9 * * *").copy(timezoneLabel = "America/Los_Angeles")
        assertEquals("America/Los_Angeles", AutomationSchedule.of(cloud).zoneId)
        assertEquals("UTC", AutomationSchedule.of(cloud.copy(timezoneLabel = "UTC")).zoneId)
        assertEquals(TimeZone.getDefault().id, AutomationSchedule.of(cloud.copy(timezoneLabel = "GMT+8:00")).zoneId)
        assertEquals(zone, AutomationSchedule.of(cloud.copy(cronExpression = "CRON_TZ=$zone 0 9 * * *")).zoneId)
    }

    @Test
    fun `a zone the phone does not know is the phone's own, not Greenwich`() {
        val before = TimeZone.getDefault()
        try {
            TimeZone.setDefault(TimeZone.getTimeZone(zone))
            assertEquals(8 * 3_600, zoneClock("Mars/Olympus")(1_766_000_000L))
            assertEquals(8 * 3_600, zoneClock(null)(1_766_000_000L))
            assertEquals(0, zoneClock("UTC")(1_766_000_000L))
        } finally {
            TimeZone.setDefault(before)
        }
    }

    @Test
    fun `the time it already has is one of the choices`() {
        val odd = AutomationSchedule(AutomationCadence.DAILY, 9, 10, zoneId = zone)
        val times = automationTimeChoices(odd)
        assertEquals(49, times.size)
        assertEquals(times.indexOf(9 to 0) + 1, times.indexOf(9 to 10))
        assertEquals(48, automationTimeChoices(odd.copy(minute = 30)).size)
        assertEquals(listOf(0, 10, 15, 30, 45), automationMinuteChoices(odd))
    }

    @Test
    fun `the zone is said as an offset`() {
        val winter = 1_766_000_000_000L
        assertEquals("GMT+8", shortZoneLabel("Asia/Shanghai", winter))
        assertEquals("GMT+5:30", shortZoneLabel("Asia/Kolkata", winter))
        assertEquals("GMT-3:30", shortZoneLabel("America/St_Johns", winter))
        assertEquals("GMT+0", shortZoneLabel("UTC", winter))
    }

    @Test
    fun `an empty name takes the first line of the instructions`() {
        assertEquals("Audit", effectiveAutomationName("  Audit ", "Check go.mod"))
        assertEquals("Check go.mod", effectiveAutomationName(" ", "\n Check go.mod \nThen open a PR"))
        val long = "Check every module for known vulnerabilities and outdated versions"
        assertEquals(long.take(48).trimEnd(), effectiveAutomationName("", long))
    }

    @Test
    fun `no project and every project are not names of projects`() {
        assertTrue(AutomationProjectSlug.isNone(""))
        assertTrue(AutomationProjectSlug.isNone(AutomationProjectSlug.NONE))
        assertFalse(AutomationProjectSlug.isNone("ledger-svc"))
        assertTrue(AutomationProjectSlug.isAll("all projects"))
        assertFalse(AutomationProjectSlug.isAll("ledger-svc"))
    }

    @Test
    fun `Edit only offers what can be saved, New offers everything`() {
        val cloud = DirectOnePlatformCodec.CLOUD_TRIGGER_ORIGIN_UUID
        val item = automation()
        fun choices(slug: String, origin: String? = null) =
            AutomationProjectChoices.forEdit(item.copy(projectSlug = slug, originInstanceUuid = origin))

        assertEquals(AutomationProjectChoices(offersNone = true, offersAll = true), AutomationProjectChoices.forNew(isCloud = false))
        assertEquals(AutomationProjectChoices(offersNone = false, offersAll = true), choices("ledger-svc"))
        assertEquals(AutomationProjectChoices(offersNone = true, offersAll = true), choices(AutomationProjectSlug.NONE))
        assertEquals(AutomationProjectChoices(offersNone = false, offersAll = false), choices("ledger-svc", cloud))
        assertEquals(AutomationProjectChoices(offersNone = false, offersAll = true), choices("All projects", cloud))
    }

    @Test
    fun `what listens for events is told apart from a schedule`() {
        val scheduled = automation()
        assertFalse(scheduled.isStartedByEvents)
        assertTrue(scheduled.copy(section = AutomationSectionKind.ALWAYS_ON).isStartedByEvents)
        assertTrue(scheduled.copy(section = AutomationSectionKind.PAUSED, isScheduleBuiltin = false).isStartedByEvents)
        assertFalse(scheduled.copy(section = AutomationSectionKind.PAUSED).isStartedByEvents)
    }
}
