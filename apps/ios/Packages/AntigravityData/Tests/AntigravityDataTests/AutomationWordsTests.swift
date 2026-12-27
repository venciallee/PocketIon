import Foundation
import Testing
@testable import AntigravityData

@Suite("When an automation runs, in the language of the app")
struct AutomationWordsTests {
    /// Friday, 20 November 2026, 08:30 in Shanghai.
    private let now = Date(timeIntervalSince1970: 1_795_134_600)

    @Test("How often it runs", arguments: [
        ("0 2 * * *", "Daily at 02:00", "每天 02:00"),
        ("CRON_TZ=Asia/Shanghai 30 9 * * 1-5", "Weekdays at 09:30", "工作日 09:30"),
        ("0 8 * * 0,6", "Weekends at 08:00", "周末 08:00"),
        ("0 9 * * 1", "Mondays at 09:00", "每周一 09:00"),
        ("0 9 * * 7", "Sundays at 09:00", "每周日 09:00"),
        ("0 9 * * 0,3,1", "Mon, Wed, Sun at 09:00", "每周一、周三、周日 09:00"),
        ("0 * * * *", "Hourly", "每小时"),
        ("15 * * * *", "Hourly at :15", "每小时第 15 分钟"),
        ("*/15 * * * *", "Every 15m", "每 15 分钟"),
        ("* * * * *", "* * * * *", "* * * * *"),
        ("1,31 * * * *", "1,31 * * * *", "1,31 * * * *"),
        ("0 */2 * * *", "Every 2h", "每 2 小时"),
        ("0 9 1 * *", "0 9 1 * *", "0 9 1 * *"),
        ("0 9 * 6 *", "0 9 * 6 *", "0 9 * 6 *"),
        ("0 9 * * FOO", "0 9 * * FOO", "0 9 * * FOO"),
        ("0 9 * * 1#2", "0 9 * * 1#2", "0 9 * * 1#2"),
        ("99 9 * * *", "99 9 * * *", "99 9 * * *"),
        ("0 24 * * *", "0 24 * * *", "0 24 * * *"),
        ("99 * * * *", "99 * * * *", "99 * * * *"),
        ("*/x * * * *", "*/x * * * *", "*/x * * * *"),
        ("0 */x * * *", "0 */x * * *", "0 */x * * *"),
        ("@daily", "@daily", "@daily"),
        ("", "Custom schedule", "自定义时间"),
    ])
    func schedule(cron: String, english: String, chinese: String) {
        #expect(AutomationScheduleCodec.humanReadableSchedule(from: cron) == english)
        #expect(AutomationScheduleCodec.humanReadableSchedule(from: cron, language: .zhHans) == chinese)
    }

    @Test("A row begins with the time, whatever the computer called it", arguments: [
        ("ledger-svc · Daily at 02:00 · Flash", "ledger-svc", "Daily at 02:00 · ledger-svc · Flash", "每天 02:00 · ledger-svc · Flash"),
        // The shared engine leaves out "at".
        ("This Computer · Daily 02:00 · Flash", "This Computer", "Daily at 02:00 · Flash", "每天 02:00 · Flash"),
        ("All projects · Daily 02:00 · Flash", "All projects", "Daily at 02:00 · All projects · Flash", "每天 02:00 · 所有项目 · Flash"),
        ("", "ledger-svc", "Daily at 02:00", "每天 02:00"),
    ])
    func row(summary: String, project: String, english: String, chinese: String) {
        let item = automation(cron: "CRON_TZ=Asia/Shanghai 0 2 * * *", summary: summary, project: project)
        #expect(item.rowText(for: .english) == english)
        #expect(item.rowText(for: .zhHans) == chinese)
    }

    @Test("Without a schedule the computer's words stay, only those the app knows are its own")
    func rowOfAnEvent() {
        let event = automation(cron: "", summary: "web-console · On PR opened · Hydrogen", project: "web-console")
        #expect(event.rowText(for: .zhHans) == "On PR opened · web-console · Hydrogen")
        #expect(event.scheduleText(for: .zhHans) == nil)
        let listener = automation(cron: "", summary: "This Computer · Always On · Background listener", project: "This Computer")
        #expect(listener.rowText(for: .zhHans) == "常驻运行 · 后台监听")
    }

    @Test("The page of one automation reads like its form")
    func page() {
        let item = automation(cron: "CRON_TZ=Asia/Shanghai 0 14 * * *")
        #expect(item.scheduleText(for: .english) == "Daily at 2:00 PM")
        #expect(item.scheduleText(for: .zhHans) == "每天 14:00")
        #expect(AutomationSchedule(cron: item.cronExpression).timeLabel(for: .english) == "2:00 PM")
        #expect(AutomationSchedule(cron: item.cronExpression).timeLabel(for: .zhHans) == "14:00")
        // What the store keeps stays readable for `AutomationSchedule(automation:)`.
        #expect(AutomationSchedule(cron: item.cronExpression).timeLabel == "2:00 PM")
    }

    @Test("The next run, inside a sentence", arguments: [
        ("0 2 * * *", "tonight, 2:00 AM (GMT+8)", "今晚 02:00（GMT+8）"),
        ("0 14 * * *", "today, 2:00 PM (GMT+8)", "今天 14:00（GMT+8）"),
        ("0 22 * * *", "tonight, 10:00 PM (GMT+8)", "今晚 22:00（GMT+8）"),
        ("0 8 * * *", "tomorrow, 8:00 AM (GMT+8)", "明天 08:00（GMT+8）"),
        ("0 9 * * 1", "Mon, 9:00 AM (GMT+8)", "周一 09:00（GMT+8）"),
        ("0 9 1 * *", "Dec 1, 9:00 AM (GMT+8)", "12月1日 09:00（GMT+8）"),
        ("0 9 * * *", "in 30m", "30 分钟后"),
    ])
    func nextRun(fields: String, english: String, chinese: String) {
        let item = automation(cron: "CRON_TZ=Asia/Shanghai \(fields)")
        #expect(item.nextRunText(for: .english, after: now) == english)
        #expect(item.nextRunText(for: .zhHans, after: now) == chinese)
    }

    @Test("The next run is told in the zone the automation runs in, not in the phone's")
    func nextRunInItsOwnZone() {
        // 08:30 in Shanghai is 16:30 of the day before in Los Angeles.
        let item = automation(cron: "CRON_TZ=America/Los_Angeles 0 9 * * *")
        #expect(item.nextRunText(for: .english, after: now) == "tomorrow, 9:00 AM (GMT-8)")
    }

    @Test("The zone behind the next run is the one at that time, not the one of now", arguments: [
        ("30 2 * * *", "Mon, 2:30 AM (GMT-7)"),
        ("30 3 * * *", "tonight, 3:30 AM (GMT-7)"),
        ("30 1 * * *", "tonight, 1:30 AM (GMT-8)"),
    ])
    func nextRunAfterTheClocksChange(fields: String, english: String) {
        // 13 March 2027, 12:00 in Los Angeles. Summer time begins in the night after it, so 2:30 is skipped once.
        let noon = Date(timeIntervalSince1970: 1_804_968_000)
        #expect(automation(cron: "CRON_TZ=America/Los_Angeles \(fields)").nextRunText(for: .english, after: noon) == english)
    }

    @Test("The cloud sends the zone on its own: the next run is told in it, and the form keeps it")
    func zoneBesideTheSchedule() {
        let item = automation(cron: "0 9 * * *", zone: "America/Los_Angeles")
        #expect(item.nextRunText(for: .english, after: now) == "tomorrow, 9:00 AM (GMT-8)")
        #expect(AutomationSchedule(automation: item).zoneId == "America/Los_Angeles")
        #expect(automation(cron: "CRON_TZ=UTC 0 9 * * *", zone: "America/Los_Angeles").zoneId == "UTC")
        #expect(automation(cron: "0 9 * * *", zone: "Somewhere").zoneId == nil)
    }

    @Test("A word for a state is no time", arguments: ["Scheduled", "Active (Cloud)", "Listening", ""])
    func nextRunUnknown(text: String) {
        #expect(automation(cron: "", next: text).nextRunText(for: .english, after: now) == nil)
        #expect(automation(cron: "", next: text).nextRunText(for: .zhHans, after: now) == nil)
    }

    private func automation(
        cron: String, summary: String = "", project: String = "ledger-svc", next: String = "Tonight, 02:00", zone: String = ""
    ) -> AutomationItem {
        AutomationItem(
            id: "a1", title: "Nightly audit", projectSlug: project, scheduleSummary: summary, section: .scheduled,
            nextRunText: next, lastRunText: "", cronExpression: cron, timezoneLabel: zone
        )
    }
}
