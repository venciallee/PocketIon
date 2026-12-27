import Foundation

// When an automation runs, in the language of the app. Computers describe it in English, and the next time in the zone of
// whoever asked. So the words are made here from the schedule itself, each time they are shown.

/// How a time of the day is written.
public enum AutomationClock: Sendable {
    /// `14:30`, in a list.
    case list
    /// `2:30 PM` in English, on the page of one automation and in its form.
    case page

    public func time(hour: Int, minute: Int, _ language: AppLanguage) -> String {
        let short = String(format: "%02d:%02d", hour, minute)
        switch self {
        case .list: return short
        case .page: return language.t(AutomationSchedule.timeLabel(hour: hour, minute: minute), short)
        }
    }
}

/// The next time an automation runs, as people say it.
public enum AutomationNextRun: Equatable, Sendable {
    public enum Day: Equatable, Sendable {
        case today, tonight, tomorrow
        /// Within a week. `0` is Sunday.
        case weekday(Int)
        /// Later than that.
        case date(month: Int, day: Int)
    }

    /// Within the hour.
    case inMinutes(Int)
    case at(Day, hour: Int, minute: Int)

    private static let secondsPerMinute = 60.0
    private static let secondsPerHour = 3_600.0
    /// A run in the evening or before this hour is tonight.
    private static let nightEnds = 5
    private static let eveningBegins = 19
    private static let daysInWeek = 7

    /// `nil` when `cron` never runs or can't be read. Days begin and times are read in `zone`.
    public init?(cron: String, after now: Date, in zone: TimeZone = .current) {
        guard let next = AutomationScheduleCodec.nextFireDate(from: cron, after: now, in: zone) else { return nil }
        self.init(at: next, after: now, in: zone)
    }

    init(at next: Date, after now: Date, in zone: TimeZone) {
        let wait = next.timeIntervalSince(now)
        if wait > 0, wait < Self.secondsPerHour {
            self = .inMinutes(max(1, Int((wait / Self.secondsPerMinute).rounded(.up))))
            return
        }
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = zone
        let parts = calendar.dateComponents([.month, .day, .hour, .minute, .weekday], from: next)
        let days = calendar.dateComponents(
            [.day], from: calendar.startOfDay(for: now), to: calendar.startOfDay(for: next)
        ).day ?? 0
        let hour = parts.hour ?? 0
        let day: Day = switch days {
        case 0: hour >= Self.eveningBegins || hour < Self.nightEnds ? .tonight : .today
        case 1: hour < Self.nightEnds ? .tonight : .tomorrow
        case 2..<Self.daysInWeek: .weekday((parts.weekday ?? 1) - 1)
        default: .date(month: parts.month ?? 1, day: parts.day ?? 1)
        }
        self = .at(day, hour: hour, minute: parts.minute ?? 0)
    }

    /// `Tonight, 22:00`. `isInSentence`: `tonight, 22:00`, after other words. Names of days and months stay as they are.
    public func text(_ language: AppLanguage, clock: AutomationClock, isInSentence: Bool = false) -> String {
        func word(_ english: String, _ chinese: String) -> String {
            language.t(isInSentence ? english.lowercased() : english, chinese)
        }
        switch self {
        case .inMinutes(let minutes):
            return language.t("\(word("In", "")) \(minutes)m", "\(minutes) 分钟后")
        case .at(let day, let hour, let minute):
            let time = clock.time(hour: hour, minute: minute, language)
            let name = switch day {
            case .today: word("Today", "今天")
            case .tonight: word("Tonight", "今晚")
            case .tomorrow: word("Tomorrow", "明天")
            case .weekday(let weekday): AutomationScheduleCodec.weekdayName(weekday, language)
            case .date(let month, let day): Self.date(month: month, day: day, language)
            }
            return language.t("\(name), \(time)", "\(name) \(time)")
        }
    }

    private static func date(month: Int, day: Int, _ language: AppLanguage) -> String {
        var calendar = Calendar(identifier: .gregorian)
        calendar.locale = Locale(identifier: "en_US_POSIX")
        return language.t("\(calendar.shortMonthSymbols[month - 1]) \(day)", "\(month)月\(day)日")
    }
}

public extension AutomationItem {
    private var hasCron: Bool {
        !cronExpression.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
    }

    /// The zone its times are meant in, `nil` when nobody said it. It stands in front of the schedule. The cloud sends it on its own.
    var zoneId: String? {
        let explicit = AutomationScheduleCodec.extractExplicitTimeZoneIdentifier(from: cronExpression)
        if !explicit.isEmpty { return explicit }
        let sent = timezoneLabel.trimmingCharacters(in: .whitespacesAndNewlines)
        return TimeZone(identifier: sent) == nil ? nil : sent
    }

    /// For its row in a list: `Daily at 02:00 · ledger-svc · Flash`.
    func rowText(for language: AppLanguage) -> String {
        AutomationListPresentation.rowSubtitle(
            scheduleSummary: scheduleSummary,
            projectSlug: projectSlug,
            schedule: hasCron ? AutomationScheduleCodec.humanReadableSchedule(from: cronExpression, language: language) : nil
        )
        .components(separatedBy: " · ")
        .map { Self.hostWord($0, language) }
        .joined(separator: " · ")
    }

    /// For its page: `Daily at 2:00 AM`. `nil` when the computer sent no schedule, only words for it.
    func scheduleText(for language: AppLanguage) -> String? {
        guard hasCron else { return nil }
        return AutomationScheduleCodec.humanReadableSchedule(from: cronExpression, language: language, clock: .page)
    }

    /// After `Next run`: `tonight, 2:00 AM (GMT+8)`, in the time zone the automation runs in. `nil` when nobody knows it.
    func nextRunText(for language: AppLanguage, after now: Date) -> String? {
        guard hasCron else { return hostNextRunText(language) }
        let schedule = AutomationSchedule(cron: cronExpression, zoneId: zoneId)
        let zone = TimeZone(identifier: schedule.zoneId) ?? .current
        guard let runsAt = AutomationScheduleCodec.nextFireDate(from: cronExpression, after: now, in: zone) else { return nil }
        let next = AutomationNextRun(at: runsAt, after: now, in: zone)
        let text = next.text(language, clock: .page, isInSentence: true)
        if case .inMinutes = next { return text }
        // The clocks may change until then.
        let label = schedule.zoneLabel(at: runsAt)
        return language.t("\(text) (\(label))", "\(text)（\(label)）")
    }

    /// Without a schedule there is only what the computer wrote, in English. Its words for a state are no time.
    private func hostNextRunText(_ language: AppLanguage) -> String? {
        let text = nextRunText.trimmingCharacters(in: .whitespacesAndNewlines)
        guard language == .english, text.contains(where: \.isNumber) else { return nil }
        return text
    }

    /// Words computers send in place of a schedule or a project.
    static func hostWord(_ word: String, _ language: AppLanguage) -> String {
        switch word {
        case "Always On", "Always on": PocketIonWords.alwaysOn(language)
        case "All projects": language.t("All projects", "所有项目")
        case "Scheduled": language.t("Scheduled", "定时")
        case "Event trigger": language.t("Event trigger", "事件触发")
        case "Background listener": language.t("Background listener", "后台监听")
        case "Custom schedule": language.t("Custom schedule", "自定义时间")
        default: word
        }
    }
}
