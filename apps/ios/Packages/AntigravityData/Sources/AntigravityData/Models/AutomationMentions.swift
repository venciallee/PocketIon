import Foundation

/// Which automations a reply speaks of. No step says yet which one it made, so its text has to tell.
public enum AutomationMentions {
    /// The ones of `automations` that `prose` names by title or id.
    public static func named(in prose: String, from automations: [AutomationItem], maxCount: Int = 2) -> [AutomationItem] {
        guard !prose.isEmpty, !automations.isEmpty else { return [] }
        let prose = prose.lowercased()
        var found: [AutomationItem] = []
        for item in automations where found.count < maxCount && !found.contains(where: { $0.id == item.id }) {
            let title = item.title.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
            let isNamed = (item.id.count >= leastIdLength && prose.contains(item.id.lowercased()))
                || (title.count >= leastTitleLength && prose.contains(title))
            if isNamed { found.append(item) }
        }
        return found
    }

    /// Without those an earlier reply named already: there is one card for each automation, never one further down.
    public static func newlyNamed(
        in prose: String,
        stepIndex: Int,
        automations: [AutomationItem],
        steps: () -> [CascadeStep]
    ) -> [AutomationItem] {
        let found = named(in: prose, from: automations)
        guard !found.isEmpty else { return [] }
        let earlier = steps().filter { $0.stepIndex < stepIndex }.compactMap(\.finalReplyText)
        return found.filter { item in !earlier.contains { !named(in: $0, from: [item]).isEmpty } }
    }

    /// Whether `prose` speaks of something that runs again and again, by itself. It may name an automation nobody here
    /// knows yet.
    public static func speaksOfOne(_ prose: String) -> Bool {
        prose.range(of: words, options: [.regularExpression, .caseInsensitive]) != nil
    }

    /// A shorter id or title is a word like any other.
    private static let leastIdLength = 6
    private static let leastTitleLength = 4

    private static let words = [
        #"\b(automations?|scheduled?|schedules|cron|hourly|daily|nightly|weekly|monthly)\b"#,
        #"\bevery (hour|day|night|morning|evening|week|weekday|month|mon|tues|wednes|thurs|fri|satur|sun|\d)"#,
        "自动化|定时|每天|每日|每晚|每周|每月|每小时|每个工作日|每隔",
    ].joined(separator: "|")
}

public extension CascadeStep {
    /// What the agent said in this step, when it is a reply and has any text.
    var finalReplyText: String? {
        guard type == .plannerResponse || type == .notifyUser,
              let text = plannerResponse?.response, !text.isEmpty else { return nil }
        return text
    }
}
