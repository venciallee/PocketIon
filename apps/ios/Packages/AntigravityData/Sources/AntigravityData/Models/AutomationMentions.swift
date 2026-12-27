import Foundation

/// Which automations a reply speaks of. No step says yet which one it made, so its text has to tell.
public enum AutomationMentions {
    /// The ones of `automations` that `prose` names by title or id. Two computers can have one with the same name and even
    /// the same id, so only those of the computer the reply came from count. Which one that is, is only asked when a name
    /// was found.
    ///
    /// - Parameter originInstanceUuid: the computer of the conversation. `activeInstanceUuid` stands for it when it is
    ///   empty, and for an automation that doesn't say where it runs.
    public static func named(
        in prose: String,
        from automations: [AutomationItem],
        originInstanceUuid: @autoclosure () -> String?,
        activeInstanceUuid: @autoclosure () -> String,
        maxCount: Int = 2
    ) -> [AutomationItem] {
        let candidates = allNamed(in: prose, from: automations)
        guard !candidates.isEmpty else { return [] }
        let active = activeInstanceUuid()
        let computer = instance(originInstanceUuid(), orActive: active)
        var found: [AutomationItem] = []
        for item in candidates where instance(item.originInstanceUuid, orActive: active) == computer {
            if found.count < maxCount, !found.contains(where: { $0.id == item.id }) { found.append(item) }
        }
        return found
    }

    /// The same on whatever computer they run.
    static func allNamed(in prose: String, from automations: [AutomationItem]) -> [AutomationItem] {
        guard !prose.isEmpty, !automations.isEmpty else { return [] }
        let prose = prose.lowercased()
        return automations.filter { item in
            let title = item.title.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
            return (item.id.count >= leastIdLength && says(item.id.lowercased(), in: prose))
                || (title.count >= leastTitleLength && says(title, in: prose))
        }
    }

    /// As words of its own: `Sync` is not named by "synchronized".
    private static func says(_ name: String, in prose: String) -> Bool {
        guard let first = name.first, let last = name.last else { return false }
        var from = prose.startIndex
        while let found = prose.range(of: name, options: .literal, range: from..<prose.endIndex) {
            let before = found.lowerBound > prose.startIndex ? prose[prose.index(before: found.lowerBound)] : nil
            let after = found.upperBound < prose.endIndex ? prose[found.upperBound] : nil
            if !isOneWord(before, first), !isOneWord(last, after) { return true }
            from = prose.index(after: found.lowerBound)
        }
        return false
    }

    /// Chinese puts nothing between its words, so its characters never go on with a name.
    private static func isOneWord(_ left: Character?, _ right: Character?) -> Bool {
        [left, right].allSatisfy { character in
            guard let character, let scalar = character.unicodeScalars.first else { return false }
            return (character.isLetter || character.isNumber) && scalar.value < firstOfEastAsia
        }
    }

    private static let firstOfEastAsia: UInt32 = 0x2E80

    /// What `named` finds, without those an earlier reply named already: there is one card for each automation, never one
    /// further down.
    public static func newlyNamed(
        in prose: String,
        stepIndex: Int,
        automations: [AutomationItem],
        originInstanceUuid: @autoclosure () -> String?,
        activeInstanceUuid: @autoclosure () -> String,
        steps: () -> [CascadeStep]
    ) -> [AutomationItem] {
        let found = named(
            in: prose, from: automations, originInstanceUuid: originInstanceUuid(), activeInstanceUuid: activeInstanceUuid()
        )
        guard !found.isEmpty else { return [] }
        let earlier = steps().filter { $0.stepIndex < stepIndex }.compactMap(\.finalReplyText)
        return found.filter { item in !earlier.contains { !allNamed(in: $0, from: [item]).isEmpty } }
    }

    private static func instance(_ id: String?, orActive active: String) -> String {
        let id = id?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        return id.isEmpty ? active : id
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
