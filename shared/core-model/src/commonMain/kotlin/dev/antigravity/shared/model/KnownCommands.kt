package dev.antigravity.shared.model

/**
 * The names that can be called with `/name`. They tell a skill from a command, and a command in the middle of a
 * sentence from a path.
 */
public data class KnownCommands(
    private val skills: Set<String>,
    private val others: Set<String>,
) {
    public operator fun contains(name: String): Boolean = key(name).let { it in skills || it in others }

    public fun isSkill(name: String): Boolean = key(name) in skills

    /** The same with one more [name], for a skill that is gone from the computer. */
    public fun including(name: String?): KnownCommands =
        if (name == null || name in this) this else copy(others = others + key(name))

    public companion object {
        /** What can be called as long as the computer hasn't said more. */
        public val BUILT_IN: KnownCommands by lazy { of(emptyList()) }

        /** The [commands] of the computer and those of Antigravity. What the app does by itself is never sent. */
        public fun of(commands: List<SlashCommandItem>): KnownCommands {
            val (skills, others) = (commands + SlashCommandItem.allCommands)
                .filter { it.executionKind != SlashCommandExecutionKind.CLIENT_ACTION && !it.isPocketIonSection }
                .partition { it.isSkillSection }
            return KnownCommands(skills = names(skills), others = names(others))
        }

        private fun names(commands: List<SlashCommandItem>): Set<String> =
            commands.flatMapTo(mutableSetOf()) { item -> (item.aliases + item.command + item.wireName.orEmpty()).map(::key) } - ""

        private fun key(name: String): String = name.trim().removePrefix("/").lowercase()
    }
}
