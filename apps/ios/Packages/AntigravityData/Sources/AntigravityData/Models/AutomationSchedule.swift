import Foundation

/// How often an automation runs. The raw value is the word the store keeps for it.
public enum AutomationCadence: String, CaseIterable, Identifiable, Sendable {
    case daily = "Every day"
    case weekdays = "Weekdays"
    case weekly = "Every week"
    case hourly = "Every hour"

    public var id: String { rawValue }
}

/// The Schedule line of New and Edit Automation. `cadence` is `nil` for a cron the form has no words for (every 15
/// minutes, the first of the month): such a schedule is shown as the host wrote it and kept until a cadence is picked.
///
/// Mirrors `AutomationSchedule` in `AutomationFormModel.kt`.
public struct AutomationSchedule: Equatable, Sendable {
    public var cadence: AutomationCadence?
    public var hour: Int
    public var minute: Int
    /// Cron day of the week, `0` is Sunday. Only used by `.weekly`.
    public var weekday: Int
    /// `CRON_TZ` of the automation; the phone's own zone for a new one.
    public var zoneId: String

    public static let defaultHour = 9
    public static let monday = 1
    private static let cronFieldCount = 5
    private static let daysInWeek = 7

    public init(
        cadence: AutomationCadence?,
        hour: Int = AutomationSchedule.defaultHour,
        minute: Int = 0,
        weekday: Int = AutomationSchedule.monday,
        zoneId: String = TimeZone.current.identifier
    ) {
        self.cadence = cadence
        self.hour = hour
        self.minute = minute
        self.weekday = weekday
        self.zoneId = zoneId
    }

    public init(automation: AutomationItem) {
        if automation.cronExpression.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            self.init(repeats: automation.repeatsLabel, time: automation.timeLabel)
        } else {
            self.init(cron: automation.cronExpression, zoneId: automation.zoneId)
        }
    }

    /// `zoneId`: the zone when the cron line names none, the phone's own when nobody said it.
    public init(cron rawCron: String, zoneId: String? = nil) {
        let explicitZone = AutomationScheduleCodec.extractExplicitTimeZoneIdentifier(from: rawCron)
        let zone = explicitZone.isEmpty ? (zoneId ?? TimeZone.current.identifier) : explicitZone
        let fields = AutomationScheduleCodec.splitCronAndTimeZone(rawCron).cron
            .split(whereSeparator: { $0.isWhitespace })
            .map(String.init)
        self.init(cadence: nil, zoneId: zone)

        guard fields.count == Self.cronFieldCount, fields[2] == "*", fields[3] == "*",
              let minute = Int(fields[0]), (0...59).contains(minute) else { return }
        let day = fields[4]
        if fields[1] == "*" {
            guard day == "*" else { return }
            self.init(cadence: .hourly, minute: minute, zoneId: zone)
            return
        }
        guard let hour = Int(fields[1]), (0...23).contains(hour) else { return }
        if day == "*" {
            self.init(cadence: .daily, hour: hour, minute: minute, zoneId: zone)
        } else if day == "1-5" {
            self.init(cadence: .weekdays, hour: hour, minute: minute, zoneId: zone)
        } else if let weekday = Int(day), (0...Self.daysInWeek).contains(weekday) {
            self.init(cadence: .weekly, hour: hour, minute: minute, weekday: weekday % Self.daysInWeek, zoneId: zone)
        }
    }

    /// Hosts that send no cron still describe it: `Every week · 9:00 AM`.
    private init(repeats: String, time: String) {
        let words = repeats.lowercased()
        let cadence: AutomationCadence = if words.contains("hour") {
            .hourly
        } else if words.contains("weekday") {
            .weekdays
        } else if words.contains("week") {
            .weekly
        } else {
            .daily
        }
        let start = Self.parseTime(time) ?? (Self.defaultHour, 0)
        self.init(cadence: cadence, hour: start.hour, minute: start.minute)
    }

    /// `nil` when the form has no words for the schedule.
    public var cron: String? {
        let fields: String
        switch cadence {
        case .hourly: fields = "\(minute) * * * *"
        case .daily: fields = "\(minute) \(hour) * * *"
        case .weekdays: fields = "\(minute) \(hour) * * 1-5"
        case .weekly: fields = "\(minute) \(hour) * * \(weekday)"
        case nil: return nil
        }
        return "CRON_TZ=\(zoneId) \(fields)"
    }

    /// What to save for `original`: its own cron as the host wrote it, until the schedule was changed.
    public func savedCron(replacing original: AutomationItem) -> String {
        let isUntouched = self == AutomationSchedule(automation: original)
        if isUntouched, !original.cronExpression.isEmpty { return original.cronExpression }
        return cron ?? original.cronExpression
    }

    /// `9:15 AM`, or only `:15` for a run every hour. This is what the store keeps.
    public var timeLabel: String { timeLabel(for: .english) }

    /// The same for the form, in the app's language.
    public func timeLabel(for language: AppLanguage) -> String {
        cadence == .hourly
            ? Self.minuteLabel(minute)
            : AutomationClock.page.time(hour: hour, minute: minute, language)
    }

    public static func minuteLabel(_ minute: Int) -> String { String(format: ":%02d", minute) }

    public static func timeLabel(hour: Int, minute: Int) -> String {
        let hourOnClock = hour % 12 == 0 ? 12 : hour % 12
        return String(format: "%d:%02d %@", hourOnClock, minute, hour < 12 ? "AM" : "PM")
    }

    /// Reads `9:00 AM`, `12:05 pm` and `21:40`.
    static func parseTime(_ label: String) -> (hour: Int, minute: Int)? {
        guard let match = label.firstMatch(of: /(\d{1,2}):(\d{2})\s*([AaPp][Mm])?/),
              let base = Int(match.1), let minute = Int(match.2) else { return nil }
        let hour = switch match.3?.uppercased() {
        case "AM": base % 12
        case "PM": base % 12 + 12
        default: base
        }
        return (0...23).contains(hour) && (0...59).contains(minute) ? (hour, minute) : nil
    }

    /// `GMT+8`, `GMT+5:30`, `GMT-3`.
    public func zoneLabel(at date: Date = Date()) -> String {
        let minutes = (TimeZone(identifier: zoneId) ?? .current).secondsFromGMT(for: date) / 60
        let rest = abs(minutes) % 60
        let tail = rest == 0 ? "" : String(format: ":%02d", rest)
        return "GMT\(minutes < 0 ? "-" : "+")\(abs(minutes) / 60)\(tail)"
    }
}
