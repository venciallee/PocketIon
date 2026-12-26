package dev.antigravity.shared.model

/**
 * The second line of a row, in pieces with " · " between them. A state is a coloured word in it, never a pill: what is
 * shaped like a pill can be tapped. Swift has the same in `SheetRowLine.swift`.
 */
public data class SheetRowLine(public val parts: List<Part>) {
    public constructor(text: String, tone: Tone = Tone.QUIET) : this(listOf(Part(text, tone)))

    public data class Part(public val text: String, public val tone: Tone = Tone.QUIET)

    public enum class Tone {
        /** Secondary text. */
        QUIET,

        /** A command: secondary text in mono, 12. */
        COMMAND,

        /** Amber text: it waits for you. */
        NEEDS_YOU,

        /** Coral text. */
        FAILED,
    }

    /** All of it as one text, for reading aloud and for tests. */
    public val text: String
        get() = parts.joinToString(SEPARATOR) { it.text }

    public companion object {
        public const val SEPARATOR: String = " · "
    }
}
