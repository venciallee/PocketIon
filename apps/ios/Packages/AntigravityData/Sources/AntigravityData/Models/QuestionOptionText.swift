import Foundation

/// An option of a question as the agent wrote it, split into what a row shows. `raw` is the answer.
public struct QuestionOptionText: Hashable, Sendable {
    public let raw: String
    public let title: String
    public let subtitle: String?
    public let isRecommended: Bool

    private static let recommendedRemarks = [
        "(Recommended)",
        "[Recommended]",
        "· Recommended",
        "（推荐）",
        "(推荐)",
        "【推荐】",
        "· 推荐",
    ]
    private static let separators = ["\n", " — ", " – ", " - "]

    public init(_ raw: String) {
        self.raw = raw
        var words = raw
        var isRecommended = false
        for remark in Self.recommendedRemarks {
            guard let range = words.range(of: remark, options: .caseInsensitive) else { continue }
            isRecommended = true
            words.removeSubrange(range)
        }
        words = words.trimmingCharacters(in: .whitespacesAndNewlines)
        let parts = Self.separators.lazy.compactMap { Self.split(words, at: $0) }.first
        let title = parts?.title ?? words
        self.title = title.isEmpty ? raw : title
        subtitle = parts?.subtitle
        self.isRecommended = isRecommended
    }

    /// The options the agent would take come first, the others keep their order.
    public static func recommendedFirst(_ options: [String]) -> [QuestionOptionText] {
        let all = options.map(QuestionOptionText.init)
        return all.filter(\.isRecommended) + all.filter { !$0.isRecommended }
    }

    private static func split(_ words: String, at separator: String) -> (title: String, subtitle: String)? {
        guard let range = words.range(of: separator) else { return nil }
        let title = words[..<range.lowerBound].trimmingCharacters(in: .whitespacesAndNewlines)
        let subtitle = words[range.upperBound...].trimmingCharacters(in: .whitespacesAndNewlines)
        return title.isEmpty || subtitle.isEmpty ? nil : (title, subtitle)
    }
}
