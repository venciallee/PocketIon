import Foundation
import Testing
@testable import AntigravityData

/// Parity with `AutomationFormModelTest.kt`.
@Suite("Automation schedule")
struct AutomationScheduleTests {
    private let zone = "Asia/Shanghai"

    private func automation(cron: String = "", repeats: String = "Every day", time: String = "") -> AutomationItem {
        AutomationItem(
            id: "auto-001",
            title: "Nightly dependency audit",
            projectSlug: "ledger-svc",
            scheduleSummary: "",
            section: .scheduled,
            nextRunText: "",
            lastRunText: "",
            needsReview: false,
            isRunningNow: false,
            cronExpression: cron,
            repeatsLabel: repeats,
            timeLabel: time
        )
    }

    @Test("Every cadence survives a round trip through cron")
    func roundTrip() throws {
        let schedules = [
            AutomationSchedule(cadence: .daily, hour: 2, minute: 0, zoneId: zone),
            AutomationSchedule(cadence: .weekdays, hour: 9, minute: 30, zoneId: zone),
            AutomationSchedule(cadence: .weekly, hour: 17, minute: 45, weekday: 5, zoneId: zone),
            AutomationSchedule(cadence: .hourly, minute: 15, zoneId: zone)
        ]
        for schedule in schedules {
            let cron = try #require(schedule.cron)
            #expect(AutomationSchedule(cron: cron) == schedule)
        }
    }

    @Test("The cron wins over the host's words, so Wednesdays stay weekly")
    func cronWinsOverLabel() {
        let schedule = AutomationSchedule(
            automation: automation(cron: "CRON_TZ=\(zone) 0 9 * * 3", repeats: "Wednesdays at 09:00", time: "9:00 AM")
        )
        #expect(schedule == AutomationSchedule(cadence: .weekly, hour: 9, minute: 0, weekday: 3, zoneId: zone))
    }

    @Test("Sunday is 0, whether the host writes 0 or 7", arguments: ["0 9 * * 0", "0 9 * * 7"])
    func sunday(cron: String) {
        #expect(AutomationSchedule(cron: cron).weekday == 0)
    }

    @Test(
        "A cron the form has no words for is left alone",
        arguments: ["*/15 * * * *", "0 9 1 * *", "0 9 * 1 *", "0 */2 * * *", "0 9 * * 0,6", "0 * * * 1", "99 9 * * *", "nonsense", ""]
    )
    func customCron(cron: String) {
        let schedule = AutomationSchedule(cron: cron)
        #expect(schedule.cadence == nil)
        #expect(schedule.cron == nil)
    }

    @Test("Hosts that send no cron still describe it")
    func labels() {
        let weekly = AutomationSchedule(automation: automation(repeats: "Every week", time: "5:30 PM"))
        #expect(weekly.cadence == .weekly)
        #expect(weekly.hour == 17)
        #expect(weekly.minute == 30)
        #expect(AutomationSchedule(automation: automation(repeats: "Weekdays")).cadence == .weekdays)
        #expect(AutomationSchedule(automation: automation(repeats: "Every hour")).cadence == .hourly)
        #expect(AutomationSchedule(automation: automation()).cadence == .daily)
    }

    @Test("An untouched schedule is saved exactly as the host wrote it")
    func savedCronKeepsUntouched() {
        let original = automation(cron: "0 9 * * 1")
        let untouched = AutomationSchedule(automation: original)
        #expect(untouched.savedCron(replacing: original) == "0 9 * * 1")

        var moved = untouched
        moved.hour = 10
        moved.zoneId = zone
        #expect(moved.savedCron(replacing: original) == "CRON_TZ=\(zone) 0 10 * * 1")

        let custom = automation(cron: "*/15 * * * *")
        #expect(AutomationSchedule(automation: custom).savedCron(replacing: custom) == "*/15 * * * *")
    }

    @Test("A run every hour only has a minute")
    func hourlyTime() {
        #expect(AutomationSchedule(cadence: .hourly, minute: 15).timeLabel == ":15")
        #expect(AutomationSchedule(cadence: .daily, hour: 9, minute: 15).timeLabel == "9:15 AM")
    }

    @Test("The saved model is read as the host wrote it")
    func savedModel() {
        let start = ["0 9 * * *", "agentapi", "new-conversation"]
        #expect(AutomationScheduleCodec.modelArgument(in: start + ["--model=house-model-7", "--", "Go"]) == "house-model-7")
        #expect(AutomationScheduleCodec.modelArgument(in: start + ["--model", "house-model-7", "--", "Go"]) == "house-model-7")
        #expect(AutomationScheduleCodec.modelArgument(in: start + ["--", "--model=not-a-flag"]) == nil)
        #expect(AutomationScheduleCodec.modelArgument(in: start + ["--model", "--", "Go"]) == nil)
    }

    @Test("Times read as on a twelve hour clock")
    func times() {
        #expect(AutomationSchedule.timeLabel(hour: 0, minute: 0) == "12:00 AM")
        #expect(AutomationSchedule.timeLabel(hour: 12, minute: 5) == "12:05 PM")
        #expect(AutomationSchedule.timeLabel(hour: 9, minute: 0) == "9:00 AM")
        #expect(AutomationSchedule.parseTime("12:00 AM")?.hour == 0)
        #expect(AutomationSchedule.parseTime("12:05 pm")?.hour == 12)
        #expect(AutomationSchedule.parseTime("21:40")?.minute == 40)
        #expect(AutomationSchedule.parseTime("Always on") == nil)
        #expect(AutomationSchedule.parseTime("25:00") == nil)
    }

    @Test("The zone is short and follows the automation, not the phone")
    func zoneLabels() {
        let date = Date(timeIntervalSince1970: 1_768_000_000)
        #expect(AutomationSchedule(cadence: .daily, zoneId: "Asia/Shanghai").zoneLabel(at: date) == "GMT+8")
        #expect(AutomationSchedule(cadence: .daily, zoneId: "Asia/Kolkata").zoneLabel(at: date) == "GMT+5:30")
        #expect(AutomationSchedule(cadence: .daily, zoneId: "America/Sao_Paulo").zoneLabel(at: date) == "GMT-3")
    }
}
