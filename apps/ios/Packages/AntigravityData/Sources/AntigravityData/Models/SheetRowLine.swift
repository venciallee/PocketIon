import Foundation

/// The second line of a row, in pieces with " · " between them. A state is a coloured word in it, never a pill: what is
/// shaped like a pill can be tapped. Kotlin has the same in `SheetRowLine.kt`.
public struct SheetRowLine: Sendable, Equatable, Hashable {
    public struct Part: Sendable, Equatable, Hashable {
        public let text: String
        public let tone: Tone

        public init(_ text: String, tone: Tone = .quiet) {
            self.text = text
            self.tone = tone
        }
    }

    public enum Tone: Sendable, Equatable, Hashable {
        /// Secondary text.
        case quiet
        /// A command: secondary text in mono, 12.
        case command
        /// Secondary text (e.g. Draft pull request state).
        case secondary
        /// Emerald text (e.g. Open pull request state).
        case open
        /// Violet text (e.g. Merged pull request state).
        case merged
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
