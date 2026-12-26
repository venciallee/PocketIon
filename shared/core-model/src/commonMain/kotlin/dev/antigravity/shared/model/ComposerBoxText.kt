package dev.antigravity.shared.model

/**
 * What the box shows of a draft: the commands at its start that were [picked] from a list are chips, [text] is the rest.
 * The draft itself keeps them as words, so it is saved, sent and queued like a typed one and none of them gets lost.
 */
public data class ComposerBoxText(
    public val picked: List<String>,
    public val text: String,
) {
    /** The whole draft, with [text] behind the chips. */
    public fun draft(text: String = this.text): String = picked.joinToString("") { "$it " } + text

    /** The draft after the chip of [command] was removed. */
    public fun draftWithout(command: String): String = copy(picked = picked.filter { it != command }).draft()

    /** The box after [item] was picked from the list for the `/name` at the end of the draft. */
    public fun picking(item: SlashCommandItem): ComposerBoxText =
        of(draft = SlashCommandItem.applySelection(item, draft()), picked = (picked + item.command).map { it.lowercase() }.toSet())

    /**
     * The box with a [message] back under its text. The commands of the message that are [known] become chips, unless
     * the box has one already ([hasCommand]): then they stay words in front of the message. A message that the box
     * begins with is there already.
     */
    public fun restoring(
        message: String,
        known: KnownCommands,
        hasCommand: Boolean = picked.isNotEmpty(),
    ): ComposerBoxText {
        val trimmed = message.trim()
        val draft = draft()
        if (draft.startsWith(trimmed) && draft.getOrNull(trimmed.length)?.isWhitespace() != false) return this
        val commands = if (hasCommand) {
            emptyList()
        } else {
            UserPromptCapsuleParser.leadingSlashCommandRanges(trimmed).takeWhile { trimmed.substring(it) in known }
        }
        val words = trimmed.substring(commands.lastOrNull()?.let { it.last + 1 } ?: 0)
        return ComposerBoxText(
            picked = picked + commands.map(trimmed::substring),
            text = UnsentQueuedTombstone.mergeIntoDraft(existingDraft = text, restoredText = words),
        )
    }

    public companion object {
        /** Takes [draft] apart. A command that isn't one of [picked] was typed by hand and stays text. */
        public fun of(draft: String, picked: Set<String>): ComposerBoxText {
            val chips = mutableListOf<String>()
            var start = 0
            while (true) {
                val end = draft.indexOf(' ', startIndex = start)
                val word = draft.substring(start, maxOf(start, end))
                if (word.isEmpty() || word.lowercase() !in picked || word in chips) break
                chips += word
                start = end + 1
            }
            return ComposerBoxText(picked = chips, text = draft.substring(start))
        }
    }
}
