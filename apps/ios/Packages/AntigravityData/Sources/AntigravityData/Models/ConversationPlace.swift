import Foundation

/// The computer in "Where it runs" (`v2-ios-chat-location`, `v2-and-chat-location`): whether it can be reached, in words.
/// Kotlin twin: `ConversationPlace.kt`.
public struct ConversationPlace: Sendable, Equatable {
    public enum State: Sendable, Equatable {
        case online
        case reconnecting
        case offline
    }

    public var state: State
    public var isCloud: Bool
    /// When it could last be reached. `nil`: nobody knows.
    public var lastSeen: Date?

    public init(state: State, isCloud: Bool, lastSeen: Date? = nil) {
        self.state = state
        self.isCloud = isCloud
        self.lastSeen = lastSeen
    }

    public var showsReconnect: Bool {
        state != .online
    }

    /// "Online · This computer", "Offline · Last seen 2h ago". Made when it is shown, so the time never gets old.
    public func statusText(
        now: Date = Date(),
        timeZone: TimeZone = .current,
        _ language: AppLanguage,
        style: PocketIonTime.Style = .line
    ) -> String {
        let parts: [String?] = switch state {
        case .online:
            [PocketIonWords.online(language), isCloud ? nil : PocketIonWords.thisComputer(language)]
        case .reconnecting:
            [PocketIonWords.reconnecting(language)]
        case .offline:
            [
                PocketIonWords.offline(language),
                Self.lastSeen(now: now, [lastSeen]).map {
                    PocketIonWords.lastSeen(
                        PocketIonTime.ago($0, now: now, timeZone: timeZone, style: style, language), language
                    )
                },
            ]
        }
        return parts.compactMap { $0 }.joined(separator: SheetRowLine.separator)
    }

    /// The newest of what we know: when the relay last heard from the computer, and when it last answered this phone.
    /// A time that is missing or in the future counts as not known.
    public static func lastSeen(now: Date = Date(), _ candidates: [Date?]) -> Date? {
        candidates.compactMap { $0 }.filter { PocketIonTime.isKnown($0, now: now) }.max()
    }

    /// A path or a branch that may break after "/", "\" and "-", so that all of it can be shown. Only for the text on the
    /// screen: what is copied and what is read aloud is the raw value.
    public static func breakable(_ raw: String) -> String {
        var shown = ""
        var rest = raw[...]
        while let character = rest.popFirst() {
            shown.append(character)
            guard breaksAfter.contains(character), let next = rest.first,
                  !breaksAfter.contains(next), !next.isWhitespace, !next.unicodeScalars.starts(with: [zeroWidthSpace])
            else { continue }
            shown.unicodeScalars.append(zeroWidthSpace)
        }
        return shown
    }

    private static let breaksAfter: Set<Character> = ["/", "\\", "-"]
    private static let zeroWidthSpace: Unicode.Scalar = "\u{200B}"
}
