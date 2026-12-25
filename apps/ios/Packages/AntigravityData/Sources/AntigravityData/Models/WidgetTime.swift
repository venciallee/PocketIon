import Foundation

/// Times in widgets and complications. The system draws their entries ahead, so a text is made for the date of its
/// entry and never for the moment it is drawn.
public enum WidgetTime {
    /// `workshop offline · 4m ago`, or only the words when the time isn't known.
    public static func line(
        _ words: String, since start: Date?, at date: Date, timeZone: TimeZone = .current,
        style: PocketIonTime.Style = .line, _ language: AppLanguage
    ) -> String {
        guard let ago = PocketIonTime.agoOrNil(start, now: date, timeZone: timeZone, style: style, language) else {
            return words
        }
        return "\(words) · \(ago)"
    }

    /// Since when a computer is offline. The app only knows when it heard from the computer shortly before, and that
    /// time then stays until the computer is back. nil when nobody knows: a widget then says "offline" and no more.
    public static func offlineSince(
        isOnline: Bool, wasOnline: Bool, knownSince: Date?, lastHeardAt: Date?, now: Date
    ) -> Date? {
        if isOnline { return nil }
        if !wasOnline { return knownSince }
        guard let lastHeardAt, now.timeIntervalSince(lastHeardAt) <= 2 * PocketIonTime.every else { return nil }
        return lastHeardAt
    }

    /// `start` and each minute after it before `end`: one entry for each text a time can have.
    public static func entryDates(from start: Date, to end: Date) -> [Date] {
        guard end > start else { return [start] }
        return Array(stride(from: start, to: end, by: PocketIonTime.every))
    }
}
