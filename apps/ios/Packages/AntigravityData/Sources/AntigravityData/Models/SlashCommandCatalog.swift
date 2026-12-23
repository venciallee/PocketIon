import Foundation

/// Pure rules that keep the `/` list usable while live Desktop discovery is still running.
///
/// Discovery arrives in pieces (built-in commands and MCP prompts first, the multi-MB skill list last).
/// A piece is never a full catalog, so it only adds to what is already on screen; only the finished
/// catalog may remove rows. Swift mirror of the shared KMP `SlashCommandCatalog`.
public enum SlashCommandCatalog {

    /// Adds a partial discovery result to `base`: known commands are refreshed in place and new ones are
    /// appended, so rows on screen neither disappear nor move.
    public static func mergePartial(
        base: [SlashCommandItem],
        partial: [SlashCommandItem]
    ) -> [SlashCommandItem] {
        guard !base.isEmpty else { return partial }
        var merged = base
        var indexByCommand: [String: Int] = [:]
        for (index, item) in base.enumerated() where indexByCommand[item.command.lowercased()] == nil {
            indexByCommand[item.command.lowercased()] = index
        }
        for item in partial {
            let key = item.command.lowercased()
            if let index = indexByCommand[key] {
                merged[index] = fillingMissingWireFields(of: item, from: merged[index])
            } else {
                indexByCommand[key] = merged.count
                merged.append(item)
            }
        }
        return merged
    }

    /// Part of a host's catalog that is still valid in another workspace on the same host: skills and
    /// workflows that live inside a repository are dropped; built-in, global, plugin, and MCP entries stay.
    public static func reusableInOtherWorkspace(_ commands: [SlashCommandItem]) -> [SlashCommandItem] {
        commands.filter { !isWorkspaceScoped($0) }
    }

    /// Rows to build on when a host's catalog was never loaded. The menu shows the static catalog until
    /// then, so the first partial result extends that list instead of replacing it with two or three rows.
    public static var coldStartBase: [SlashCommandItem] { SlashCommandItem.allCommands }

    /// True when the `/` popup must stay open with a loading row: the user typed a query with no match
    /// yet, and discovery may still deliver one.
    public static func isAwaitingMatches(draft: String, hasMatches: Bool, isRefreshing: Bool) -> Bool {
        guard !hasMatches, isRefreshing,
              let context = SlashCommandItem.activeSlashContext(in: draft) else {
            return false
        }
        return !context.query.isEmpty
    }

    private static func isWorkspaceScoped(_ item: SlashCommandItem) -> Bool {
        let scope = item.scopeLabel?.trimmingCharacters(in: .whitespacesAndNewlines).lowercased() ?? ""
        if scope == "workspace" { return true }
        let path = item.definitionPath?.trimmingCharacters(in: .whitespacesAndNewlines).lowercased() ?? ""
        guard !path.isEmpty, ["", "skill", "workflow"].contains(scope) else { return false }
        return !path.contains("/.gemini/") && !path.contains("/builtin/")
    }

    private static func fillingMissingWireFields(
        of item: SlashCommandItem,
        from previous: SlashCommandItem
    ) -> SlashCommandItem {
        func isBlank(_ value: String?) -> Bool {
            value?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty != false
        }
        var filled = item
        if isBlank(filled.definitionPath) { filled.definitionPath = previous.definitionPath }
        if isBlank(filled.modelFacingText) { filled.modelFacingText = previous.modelFacingText }
        if isBlank(filled.slashCommandType) { filled.slashCommandType = previous.slashCommandType }
        if isBlank(filled.wireName) { filled.wireName = previous.wireName }
        return filled
    }
}
