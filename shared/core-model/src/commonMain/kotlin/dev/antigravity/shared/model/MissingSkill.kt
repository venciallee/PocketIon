package dev.antigravity.shared.model

/**
 * A skill that was picked for a message and is gone from the computer by the time the message goes out. The message
 * then stays on the phone, says what couldn't be found and can be edited.
 */
public object MissingSkill {
    /**
     * The skills [message] asks for, written as in the message: the ones on chips and every `/name` that the phone
     * [known] as a skill of the user. Another `/word` was typed by hand and may be a path.
     */
    public fun namesIn(
        message: String,
        attachments: List<ComposerAttachmentChip>,
        known: List<SlashCommandItem>,
    ): List<String> {
        val onChips = attachments
            .filter { it.kind == ComposerAttachmentChip.Kind.SKILL }
            .map { it.label.trim().removePrefix("@") }
        val userSkills = known.filter(::isUserSkill)
        val typed = UserPromptCapsuleParser.commandRanges(message, KnownCommands.of(userSkills))
            .map { message.substring(it) }
            .filter { isKnown(it, userSkills) }
        return (onChips + typed).filter { key(it).isNotEmpty() }.distinct()
    }

    /** The user's skills that were there [before] and aren't there [now]. */
    public fun goneFrom(before: List<SlashCommandItem>, now: List<SlashCommandItem>): List<SlashCommandItem> =
        before.filter { isUserSkill(it) && !isKnown(it.command, now) }.distinctBy { key(it.command) }

    /** Whether one of [commands] goes by [name], with or without its slash. */
    public fun isKnown(name: String, commands: List<SlashCommandItem>): Boolean {
        val wanted = key(name)
        return commands.any { item ->
            key(item.command) == wanted || key(item.wireName.orEmpty()) == wanted || item.aliases.any { key(it) == wanted }
        }
    }

    /** What is kept with the message that wasn't sent. English, like every reason that is kept. */
    public fun reason(name: String): String = UeWords.couldntFind(name, AppLanguage.ENGLISH)

    /** The name in a [reason] made here, null when the message failed for something else. */
    public fun nameIn(reason: String?): String? {
        val start = UeWords.couldntFind("", AppLanguage.ENGLISH)
        return reason?.takeIf { it.startsWith(start) }?.removePrefix(start)?.trim()?.takeIf { it.isNotEmpty() }
    }

    private fun isUserSkill(item: SlashCommandItem): Boolean = item.isSkillSection && !item.isBuiltInSkill

    private fun key(name: String): String = name.trim().removePrefix("/").lowercase()
}
