package dev.antigravity.shared.model

/**
 * Pure rules that keep the `/` list usable while live Desktop discovery is still running.
 *
 * Discovery arrives in pieces (built-in commands and MCP prompts first, the multi-MB skill list last).
 * A piece is never a full catalog, so it only adds to what is already on screen; only the finished
 * catalog may remove rows.
 */
public object SlashCommandCatalog {

    /**
     * Adds a partial discovery result to [base]: known commands are refreshed in place and new ones are
     * appended, so rows on screen neither disappear nor move.
     */
    public fun mergePartial(
        base: List<SlashCommandItem>,
        partial: List<SlashCommandItem>,
    ): List<SlashCommandItem> {
        if (base.isEmpty()) return partial
        if (partial.isEmpty()) return base
        val merged = base.toMutableList()
        val indexByCommand = mutableMapOf<String, Int>()
        base.forEachIndexed { index, item ->
            val key = item.command.lowercase()
            if (key !in indexByCommand) indexByCommand[key] = index
        }
        for (item in partial) {
            val key = item.command.lowercase()
            val existingIndex = indexByCommand[key]
            if (existingIndex == null) {
                indexByCommand[key] = merged.size
                merged.add(item)
            } else {
                merged[existingIndex] = item.fillingMissingWireFieldsFrom(merged[existingIndex])
            }
        }
        return merged
    }

    /**
     * Part of a host's catalog that is still valid in another workspace on the same host: skills and
     * workflows that live inside a repository are dropped; built-in, global, plugin, and MCP entries stay.
     */
    public fun reusableInOtherWorkspace(commands: List<SlashCommandItem>): List<SlashCommandItem> =
        commands.filterNot(::isWorkspaceScoped)

    /**
     * Rows to build on when a host's catalog was never loaded. The menu shows the static catalog until
     * then, so the first partial result extends that list instead of replacing it with two or three rows.
     */
    public fun coldStartBase(): List<SlashCommandItem> = SlashCommandItem.allCommands

    /**
     * True when the `/` popup must stay open with a loading row: the user typed a query with no match
     * yet, and discovery may still deliver one.
     */
    public fun isAwaitingMatches(
        draft: String,
        hasMatches: Boolean,
        isRefreshing: Boolean,
    ): Boolean {
        if (hasMatches || !isRefreshing) return false
        val context = SlashCommandItem.activeSlashContext(draft) ?: return false
        return context.query.isNotEmpty()
    }

    private fun isWorkspaceScoped(item: SlashCommandItem): Boolean {
        val scope = item.scopeLabel?.trim().orEmpty()
        if (scope.equals("Workspace", ignoreCase = true)) return true
        val path = item.definitionPath?.trim().orEmpty()
        if (path.isEmpty()) return false
        val hasGenericScope = scope.isEmpty() ||
            scope.equals("Skill", ignoreCase = true) ||
            scope.equals("Workflow", ignoreCase = true)
        return hasGenericScope &&
            !path.contains("/.gemini/", ignoreCase = true) &&
            !path.contains("/builtin/", ignoreCase = true)
    }

    private fun SlashCommandItem.fillingMissingWireFieldsFrom(previous: SlashCommandItem): SlashCommandItem = copy(
        definitionPath = definitionPath?.takeIf { it.isNotBlank() } ?: previous.definitionPath,
        modelFacingText = modelFacingText?.takeIf { it.isNotBlank() } ?: previous.modelFacingText,
        slashCommandType = slashCommandType?.takeIf { it.isNotBlank() } ?: previous.slashCommandType,
        wireName = wireName?.takeIf { it.isNotBlank() } ?: previous.wireName,
    )
}
