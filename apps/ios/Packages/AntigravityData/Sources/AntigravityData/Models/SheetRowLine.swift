import Foundation

/// The second line of a row, in pieces with " · " between them. A state is a coloured word in it, never a pill: what is
/// shaped like a pill can be tapped. Kotlin has the same in `SheetRowLine.kt`.
public struct SheetRowLine: Sendable, Equatable {
    public struct Part: Sendable, Equatable {
        public let text: String
        public let tone: Tone

        public init(_ text: String, tone: Tone = .quiet) {
            self.text = text
            self.tone = tone
        }
    }

    public enum Tone: Sendable, Equatable {
        /// Secondary text.
        case quiet
        /// A command: secondary text in mono, 12.
        case command
        /// Amber text: it waits for you.
        case needsYou
        /// Coral text.
        case failed
    }

    public static let separator = " · "

    public let parts: [Part]

    public init(_ parts: [Part]) {
        self.parts = parts
    }

    public init(_ text: String, tone: Tone = .quiet) {
        self.init([Part(text, tone: tone)])
    }

    /// All of it as one text, for VoiceOver and for tests.
    public var text: String {
        parts.map(\.text).joined(separator: Self.separator)
    }
}

extension String {
    /// The first line that says something, without the spaces around it.
    var firstFilledLine: String? {
        split(whereSeparator: \.isNewline)
            .lazy
            .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
            .first { !$0.isEmpty }
    }
}

extension Date {
    /// Two clocks are never quite the same: up to a minute ahead of the phone's is now. Further ahead, or 0, isn't a
    /// time anybody told us.
    func isKnownPast(_ now: Date) -> Bool {
        timeIntervalSince1970 > 1 && timeIntervalSince(now) <= 60
    }
}
