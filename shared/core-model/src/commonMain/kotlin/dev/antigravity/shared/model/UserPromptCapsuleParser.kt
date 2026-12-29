package dev.antigravity.shared.model

import kotlinx.serialization.Serializable

/**
 * Semantic category for all 29 `exa.codeium_common_pb.ContextScopeItem` `oneof scope_item` cases
 * (plus structured sub-forms of `text_block` and `slash_command`), forward-compatible via
 * [ContextScopeKindSerializer].
 */
@Serializable(with = ContextScopeKindSerializer::class)
public enum class ContextScopeKind {
    FILE,
    DIRECTORY,
    REPOSITORY,
    CODE_CONTEXT,
    CCI_WITH_SUBRANGE,
    REPOSITORY_PATH,
    SLACK,
    GITHUB,
    FILE_LINE_RANGE,
    TEXT_BLOCK,
    QUOTE,
    SIDE_QUESTION,
    CODE_BLOCK,
    MCP_APP,
    JIRA,
    GOOGLE_DRIVE,
    CONSOLE_LOG,
    DOM_ELEMENT,
    RECIPE,
    KNOWLEDGE,
    RULE,
    MCP_RESOURCE,
    BROWSER_PAGE,
    BROWSER_CODE_BLOCK,
    BROWSER_TEXT,
    CONVERSATION,
    USER_ACTIVITY,
    TERMINAL,
    MCP_PROMPT,
    SLASH_COMMAND,
    SKILL,
    DYNAMIC_CONTEXT,
    LINK,
    PLUGIN,
    UNKNOWN,
    ;

    public fun toPromptCapsuleKind(): PromptCapsuleKind = when (this) {
        FILE, FILE_LINE_RANGE -> PromptCapsuleKind.FILE
        DIRECTORY, REPOSITORY_PATH -> PromptCapsuleKind.FOLDER
        REPOSITORY -> PromptCapsuleKind.REPOSITORY
        CODE_CONTEXT, CCI_WITH_SUBRANGE, CODE_BLOCK, DOM_ELEMENT, BROWSER_CODE_BLOCK -> PromptCapsuleKind.CODE
        QUOTE, TEXT_BLOCK, BROWSER_TEXT -> PromptCapsuleKind.QUOTE
        CONVERSATION, SIDE_QUESTION -> PromptCapsuleKind.CONVERSATION
        RULE -> PromptCapsuleKind.RULE
        TERMINAL -> PromptCapsuleKind.TERMINAL
        CONSOLE_LOG -> PromptCapsuleKind.CONSOLE
        BROWSER_PAGE -> PromptCapsuleKind.BROWSER
        GOOGLE_DRIVE -> PromptCapsuleKind.GOOGLE_DRIVE
        LINK, GITHUB, JIRA, SLACK -> PromptCapsuleKind.LINK
        KNOWLEDGE, RECIPE -> PromptCapsuleKind.KNOWLEDGE
        PLUGIN -> PromptCapsuleKind.PLUGIN
        MCP_RESOURCE, MCP_APP, MCP_PROMPT -> PromptCapsuleKind.MCP
        USER_ACTIVITY -> PromptCapsuleKind.ACTIVITY
        SLASH_COMMAND -> PromptCapsuleKind.SLASH_COMMAND
        SKILL -> PromptCapsuleKind.SKILL
        DYNAMIC_CONTEXT -> PromptCapsuleKind.DYNAMIC_CONTEXT
        UNKNOWN -> PromptCapsuleKind.MENTION
    }
}

public object ContextScopeKindSerializer : ResilientEnumSerializer<ContextScopeKind>(
    serialName = "dev.antigravity.shared.model.ContextScopeKind",
    entriesProvider = { ContextScopeKind.entries },
    fallbackProvider = { ContextScopeKind.UNKNOWN },
)

/**
 * Ordered inline chunk from `CortexStepUserInput.items` (`repeated TextOrScopeItem`).
 * Either a plain text run (`scopeKind == null`) or a typed `ContextScopeItem` reference
 * (`scopeKind != null`).
 */
@Serializable
public data class UserInputItem(
    public val text: String? = null,
    public val scopeKind: ContextScopeKind? = null,
    public val label: String? = null,
    public val targetUri: String? = null,
    public val secondaryLabel: String? = null,
) {
    public val isText: Boolean
        get() = scopeKind == null

    public val isScopeItem: Boolean
        get() = scopeKind != null

    public val plainText: String
        get() = if (isText) {
            text.orEmpty()
        } else {
            val kind = scopeKind?.toPromptCapsuleKind()
            val webUrl = targetUri?.trim()?.takeIf {
                it.startsWith("https://", ignoreCase = true) || it.startsWith("http://", ignoreCase = true)
            }
            if (webUrl != null && (kind == PromptCapsuleKind.LINK || kind == PromptCapsuleKind.BROWSER || kind == PromptCapsuleKind.GOOGLE_DRIVE)) {
                webUrl
            } else {
                val clean = label?.trim().orEmpty()
                if (clean.isEmpty()) "" else if (scopeKind == ContextScopeKind.SLASH_COMMAND) clean else "@$clean"
            }
        }

    public fun toPromptCapsule(): PromptCapsule? {
        val kind = scopeKind ?: return null
        val capsuleKind = kind.toPromptCapsuleKind()
        val display = label?.trim().orEmpty().ifEmpty { secondaryLabel?.trim().orEmpty() }
        if (display.isEmpty()) return null
        val normalizedLabel = if (capsuleKind == PromptCapsuleKind.SLASH_COMMAND && !display.startsWith("/")) {
            "/$display"
        } else {
            display
        }
        return PromptCapsule(
            kind = capsuleKind,
            label = normalizedLabel,
            rawToken = targetUri?.takeIf { it.isNotBlank() } ?: normalizedLabel,
            targetUri = targetUri?.takeIf { it.isNotBlank() },
            scopeKind = kind,
        )
    }

    public companion object {
        public fun text(value: String): UserInputItem = UserInputItem(text = value)

        public fun scope(
            kind: ContextScopeKind,
            label: String,
            targetUri: String? = null,
            secondaryLabel: String? = null,
        ): UserInputItem = UserInputItem(
            scopeKind = kind,
            label = label,
            targetUri = targetUri?.takeIf { it.isNotBlank() },
            secondaryLabel = secondaryLabel?.takeIf { it.isNotBlank() },
        )
    }
}

/**
 * Semantic category for `/` slash command and `@` context mention capsules rendered inside
 * user prompt bubbles and the composer strip.
 */
@Serializable(with = PromptCapsuleKindSerializer::class)
public enum class PromptCapsuleKind {
    SLASH_COMMAND,
    SKILL,
    CONVERSATION,
    FILE,
    FOLDER,
    REPOSITORY,
    CODE,
    QUOTE,
    RULE,
    PLUGIN,
    MCP,
    TERMINAL,
    CONSOLE,
    BROWSER,
    GOOGLE_DRIVE,
    LINK,
    KNOWLEDGE,
    ACTIVITY,
    DYNAMIC_CONTEXT,
    MENTION,
}

public object PromptCapsuleKindSerializer : ResilientEnumSerializer<PromptCapsuleKind>(
    serialName = "dev.antigravity.shared.model.PromptCapsuleKind",
    entriesProvider = { PromptCapsuleKind.entries },
    fallbackProvider = { PromptCapsuleKind.MENTION },
)

/**
 * Single parsed `/` command or `@` context capsule.
 */
@Serializable
public data class PromptCapsule(
    public val kind: PromptCapsuleKind,
    public val label: String,
    public val rawToken: String = label,
    public val targetUri: String? = null,
    public val scopeKind: ContextScopeKind? = null,
) {
    /** What stands in front of the name. It is the same before and after the computer has the message. */
    public val glyph: PromptCapsuleGlyph
        get() = when (kind) {
            PromptCapsuleKind.SKILL -> PromptCapsuleGlyph.SKILL
            PromptCapsuleKind.PLUGIN -> PromptCapsuleGlyph.PLUGIN
            PromptCapsuleKind.BROWSER -> PromptCapsuleGlyph.BROWSER
            PromptCapsuleKind.FILE, PromptCapsuleKind.FOLDER -> PromptCapsuleGlyph.FILE
            PromptCapsuleKind.SLASH_COMMAND -> commandGlyph()
            else -> PromptCapsuleGlyph.OTHER
        }

    /** A name nobody knows may be a workflow or a prompt of a server, so only what is known as a skill looks like one. */
    private fun commandGlyph(): PromptCapsuleGlyph = when {
        label.trim().removePrefix("/").equals("automation", ignoreCase = true) -> PromptCapsuleGlyph.AUTOMATION
        label.trim().removePrefix("/").equals("browser", ignoreCase = true) -> PromptCapsuleGlyph.BROWSER
        KnownCommands.BUILT_IN.isSkill(label) -> PromptCapsuleGlyph.SKILL
        else -> PromptCapsuleGlyph.COMMAND
    }

    /** The web URL this capsule opens when tapped, if [targetUri] is an `http://` or `https://` address. */
    public val webUrl: String?
        get() {
            val raw = targetUri?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            return if (raw.startsWith("https://", ignoreCase = true) || raw.startsWith("http://", ignoreCase = true)) {
                raw
            } else {
                null
            }
        }

    /** The name for the middle of a sentence. It is one word, so no line ends behind a `-` or a `/` in it. */
    public val unbrokenLabel: String
        get() = label.replace("-", "-$WORD_JOINER").replace("/", "/$WORD_JOINER")

    /** What is read aloud: the name, then what it is. */
    public fun spokenName(language: AppLanguage): String = when (kind) {
        PromptCapsuleKind.SLASH_COMMAND ->
            if (glyph == PromptCapsuleGlyph.SKILL) UeWords.skill(label, language) else UeWords.command(label, language)
        PromptCapsuleKind.SKILL -> UeWords.skill(label, language)
        PromptCapsuleKind.PLUGIN -> UeWords.plugin(label, language)
        PromptCapsuleKind.FILE -> UeWords.file(label, language)
        PromptCapsuleKind.FOLDER -> UeWords.folder(label, language)
        else -> label
    }

    public companion object {
        /** Keeps what stands before and behind it on the same line. */
        public const val WORD_JOINER: String = "\u2060"

        /** The chip of a command that was picked for the whole message, null without one. */
        public fun ofCommand(command: String?, known: KnownCommands = KnownCommands.BUILT_IN): PromptCapsule? {
            val name = command?.trim()?.removePrefix("/").orEmpty()
            return if (name.isEmpty()) null else called("/$name", known)
        }

        /** The `/name` in [token]. A skill goes by its name alone, as it does when the computer sends the message back. */
        internal fun called(token: String, known: KnownCommands): PromptCapsule =
            if (known.isSkill(token)) {
                PromptCapsule(kind = PromptCapsuleKind.SKILL, label = token.removePrefix("/"), rawToken = token)
            } else {
                PromptCapsule(kind = PromptCapsuleKind.SLASH_COMMAND, label = token, rawToken = token)
            }

        /** What goes out when [command] was picked for the whole message and [text] was typed. */
        public fun messageOf(command: String?, text: String): String {
            val picked = command?.trim().orEmpty()
            return when {
                picked.isEmpty() || text.startsWith(picked, ignoreCase = true) -> text
                text.isEmpty() -> picked
                else -> "$picked $text"
            }
        }
    }
}

/** The glyph in front of a chip's name, the only thing on it that has a colour. */
public enum class PromptCapsuleGlyph {
    /** A clock, violet. */
    AUTOMATION,

    /** A sparkle, cyan. */
    SKILL,

    /** A puzzle piece, cyan. */
    PLUGIN,

    /** A globe, green. */
    BROWSER,

    /** A terminal in ink. */
    COMMAND,

    /** The icon of the file or folder in its own colours. */
    FILE,

    /** The icon of its kind, grey. */
    OTHER,
}

/**
 * Inline run inside a parsed user prompt bubble.
 */
public sealed interface UserPromptInlineSegment {
    public data class Text(public val value: String) : UserPromptInlineSegment
    public data class Capsule(public val capsule: PromptCapsule) : UserPromptInlineSegment
}

/**
 * Result of parsing a user prompt's raw text and `attachedMentions` into inline capsule segments
 * plus deduplicated remaining attachment chips.
 */
public data class ParsedUserPrompt(
    public val segments: List<UserPromptInlineSegment>,
    public val remainingChips: List<PromptCapsule>,
) {
    public val hasInlineCapsules: Boolean
        get() = segments.any { it is UserPromptInlineSegment.Capsule }

    public val hasWebLinks: Boolean
        get() = segments.any { it is UserPromptInlineSegment.Capsule && it.capsule.webUrl != null }

    /** The message as it is shown. */
    public val accessibilityText: String
        get() = joined { it.label }

    /** The message as it can be sent again: `/name` calls a command or a skill, web links keep their URL, and `@name` stands for anything else. */
    public val copyText: String
        get() = joined { capsule ->
            when (capsule.kind) {
                PromptCapsuleKind.SLASH_COMMAND -> capsule.label
                PromptCapsuleKind.SKILL -> "/" + capsule.label.removePrefix("/")
                PromptCapsuleKind.LINK,
                PromptCapsuleKind.BROWSER,
                PromptCapsuleKind.GOOGLE_DRIVE,
                -> capsule.webUrl ?: ("@" + capsule.label)
                else -> "@" + capsule.label
            }
        }

    private fun joined(name: (PromptCapsule) -> String): String = segments.joinToString("") { segment ->
        when (segment) {
            is UserPromptInlineSegment.Text -> segment.value
            is UserPromptInlineSegment.Capsule -> name(segment.capsule)
        }
    }
}

/**
 * Linear-time parser that turns structured `CortexStepUserInput.items` (or fallback leading `/command`
 * tokens and inline `@[kind:"label"]` / `@mention` references) in user messages into structured
 * inline capsules, while deduplicating any matching entries in `attachedMentions`.
 */
public object UserPromptCapsuleParser {

    private val explicitPrefixes: List<Pair<String, PromptCapsuleKind>> = listOf(
        "@conversation:" to PromptCapsuleKind.CONVERSATION,
        "@rule:" to PromptCapsuleKind.RULE,
        "@file:" to PromptCapsuleKind.FILE,
        "@folder:" to PromptCapsuleKind.FOLDER,
        "@dir:" to PromptCapsuleKind.FOLDER,
        "@directory:" to PromptCapsuleKind.FOLDER,
        "@repo:" to PromptCapsuleKind.REPOSITORY,
        "@repository:" to PromptCapsuleKind.REPOSITORY,
        "@plugin:" to PromptCapsuleKind.PLUGIN,
        "@mcp:" to PromptCapsuleKind.MCP,
        "@terminal:" to PromptCapsuleKind.TERMINAL,
        "@console:" to PromptCapsuleKind.CONSOLE,
        "@skill:" to PromptCapsuleKind.SKILL,
        "@workflow:" to PromptCapsuleKind.KNOWLEDGE,
        "@knowledge:" to PromptCapsuleKind.KNOWLEDGE,
        "@drive:" to PromptCapsuleKind.GOOGLE_DRIVE,
        "@link:" to PromptCapsuleKind.LINK,
        "@browser:" to PromptCapsuleKind.BROWSER,
        "@quote:" to PromptCapsuleKind.QUOTE,
        "@code:" to PromptCapsuleKind.CODE,
    )

    private fun mayContainInlineCapsuleSyntax(text: String): Boolean {
        var idx = 0
        val len = text.length
        while (idx < len && (text[idx] == ' ' || text[idx] == '\t')) {
            idx += 1
        }
        if (idx < len && text[idx] == '/') return true
        return text.indexOf('@', startIndex = idx) >= 0 || mayCallCommand(text, from = idx)
    }

    /** Whether a `/` stands behind a blank somewhere. */
    private fun mayCallCommand(text: String, from: Int): Boolean {
        var slash = text.indexOf('/', startIndex = from)
        while (slash > 0 && !text[slash - 1].isWhitespace()) slash = text.indexOf('/', startIndex = slash + 1)
        return slash >= 0
    }

    /** [known] tells a skill from a command, and a command further on in the message from a path. */
    public fun parse(
        promptText: String?,
        attachedMentions: List<String> = emptyList(),
        userInputItems: List<UserInputItem> = emptyList(),
        known: KnownCommands = KnownCommands.BUILT_IN,
    ): ParsedUserPrompt {
        if (userInputItems.isNotEmpty()) {
            return parseFromStructuredItems(userInputItems, attachedMentions, known)
        }
        val text = promptText.orEmpty()
        if (text.isEmpty() && attachedMentions.isEmpty()) {
            return ParsedUserPrompt(segments = emptyList(), remainingChips = emptyList())
        }
        if (attachedMentions.isEmpty() && !mayContainInlineCapsuleSyntax(text)) {
            return ParsedUserPrompt(
                segments = listOf(UserPromptInlineSegment.Text(text)),
                remainingChips = emptyList(),
            )
        }
        val consumedKeys = mutableSetOf<String>()

        fun recordConsumed(capsule: PromptCapsule) {
            consumedKeys.addAll(normalizationKeys(capsule.rawToken))
            consumedKeys.addAll(normalizationKeys(capsule.label))
            capsule.targetUri?.let { consumedKeys.addAll(normalizationKeys(it)) }
        }

        val segments = mutableListOf<UserPromptInlineSegment>()
        if (text.isNotEmpty()) {
            var idx = 0
            val len = text.length

            // Preserve any leading horizontal whitespace before checking leading /commands
            while (idx < len && (text[idx] == ' ' || text[idx] == '\t')) {
                idx += 1
            }
            val leadingWs = if (idx > 0) text.substring(0, idx) else ""
            var consumedAnySlash = false

            // 1. Parse leading /command (or composable chain `/plan /grill-me ...`)
            var scan = idx
            while (scan < len && text[scan] == '/') {
                val tokenEnd = findWhitespaceEnd(text, scan)
                val token = text.substring(scan, tokenEnd)
                if (!isValidSlashCommandToken(token)) {
                    break
                }
                if (!consumedAnySlash && leadingWs.isNotEmpty()) {
                    appendTextSegment(segments, leadingWs)
                }
                consumedAnySlash = true
                val capsule = PromptCapsule.called(token, known)
                segments.add(UserPromptInlineSegment.Capsule(capsule))
                recordConsumed(capsule)
                scan = tokenEnd

                // Look ahead for chained `/command` separated only by horizontal spaces
                var wsEnd = scan
                while (wsEnd < len && (text[wsEnd] == ' ' || text[wsEnd] == '\t')) {
                    wsEnd += 1
                }
                if (wsEnd > scan && wsEnd < len && text[wsEnd] == '/') {
                    val nextEnd = findWhitespaceEnd(text, wsEnd)
                    val nextToken = text.substring(wsEnd, nextEnd)
                    if (isValidSlashCommandToken(nextToken)) {
                        appendTextSegment(segments, text.substring(scan, wsEnd))
                        scan = wsEnd
                        continue
                    }
                }
                break
            }

            val bodyStart = if (consumedAnySlash) scan else 0

            // Prepare known attached mention candidates (longest first) for safe inline @mention matching
            val knownMentionMatchers: List<Pair<String, PromptCapsule>> = attachedMentions
                .mapNotNull { raw ->
                    val trimmed = raw.trim()
                    if (trimmed.isEmpty() || trimmed.startsWith("/")) return@mapNotNull null
                    val capsule = classifyChip(trimmed)
                    if (capsule.kind == PromptCapsuleKind.SLASH_COMMAND || capsule.kind == PromptCapsuleKind.SKILL) return@mapNotNull null
                    val matchTarget = if (trimmed.startsWith("@")) trimmed else "@${capsule.label}"
                    matchTarget to capsule
                }
                .distinctBy { it.first.lowercase() }
                .sortedByDescending { it.first.length }

            // 2. Scan remaining body for known `/command`, `@[kind:"label"]`, explicit `@prefix:name`, and known `@mention`
            val plainBuffer = StringBuilder()
            fun flushPlain() {
                if (plainBuffer.isNotEmpty()) {
                    appendTextSegment(segments, plainBuffer.toString())
                    plainBuffer.setLength(0)
                }
            }

            var i = bodyStart
            while (i < len) {
                val ch = text[i]
                val commandEnd = if (ch == '/') knownCommandEnd(text, i, known) else null
                if (commandEnd != null) {
                    flushPlain()
                    val capsule = PromptCapsule.called(text.substring(i, commandEnd), known)
                    segments.add(UserPromptInlineSegment.Capsule(capsule))
                    recordConsumed(capsule)
                    i = commandEnd
                    continue
                }
                if (ch == '@') {
                    // 2a. Structured `@[kind:"label"]` / `@[kind:label]` / `@[label]`
                    if (i + 1 < len && text[i + 1] == '[') {
                        val bracketMatch = tryParseBracketMention(text, i)
                        if (bracketMatch != null) {
                            flushPlain()
                            segments.add(UserPromptInlineSegment.Capsule(bracketMatch.capsule))
                            recordConsumed(bracketMatch.capsule)
                            i = bracketMatch.nextIndex
                            continue
                        }
                    }

                    // 2b. Check boundary so emails (`user@example.com`) are never matched
                    if (isMentionBoundary(text, i)) {
                        val prefixMatch = tryParseExplicitPrefixMention(text, i)
                        if (prefixMatch != null) {
                            flushPlain()
                            segments.add(UserPromptInlineSegment.Capsule(prefixMatch.capsule))
                            recordConsumed(prefixMatch.capsule)
                            i = prefixMatch.nextIndex
                            continue
                        }

                        val knownMatch = tryMatchKnownMention(text, i, knownMentionMatchers)
                        if (knownMatch != null) {
                            flushPlain()
                            segments.add(UserPromptInlineSegment.Capsule(knownMatch.capsule))
                            recordConsumed(knownMatch.capsule)
                            i = knownMatch.nextIndex
                            continue
                        }
                    }
                }
                plainBuffer.append(ch)
                i += 1
            }
            flushPlain()
        }

        // 3. Deduplicate attachedMentions against inline capsules and against each other
        val remainingChips = deduplicateRemainingChips(attachedMentions, consumedKeys)

        return ParsedUserPrompt(
            segments = segments,
            remainingChips = remainingChips,
        )
    }

    private fun parseFromStructuredItems(
        items: List<UserInputItem>,
        attachedMentions: List<String>,
        known: KnownCommands,
    ): ParsedUserPrompt {
        val segments = mutableListOf<UserPromptInlineSegment>()
        val consumedKeys = mutableSetOf<String>()

        fun recordConsumed(capsule: PromptCapsule) {
            consumedKeys.addAll(normalizationKeys(capsule.rawToken))
            consumedKeys.addAll(normalizationKeys(capsule.label))
            capsule.targetUri?.let { consumedKeys.addAll(normalizationKeys(it)) }
        }

        var atStartBeforeAnyCapsule = true
        for (item in items) {
            if (item.isScopeItem) {
                val sent = item.toPromptCapsule() ?: continue
                val isSkill = sent.kind == PromptCapsuleKind.SLASH_COMMAND && known.isSkill(sent.label)
                val capsule = if (isSkill) PromptCapsule.called(sent.label, known) else sent
                segments.add(UserPromptInlineSegment.Capsule(capsule))
                recordConsumed(capsule)
                atStartBeforeAnyCapsule = false
            } else {
                val chunk = item.text.orEmpty()
                if (chunk.isEmpty()) continue
                if (atStartBeforeAnyCapsule && mayContainInlineCapsuleSyntax(chunk)) {
                    val sub = parse(promptText = chunk, known = known)
                    for (seg in sub.segments) {
                        when (seg) {
                            is UserPromptInlineSegment.Text -> appendTextSegment(segments, seg.value)
                            is UserPromptInlineSegment.Capsule -> {
                                segments.add(seg)
                                recordConsumed(seg.capsule)
                                atStartBeforeAnyCapsule = false
                            }
                        }
                    }
                    if (chunk.any { !it.isWhitespace() }) {
                        atStartBeforeAnyCapsule = false
                    }
                } else {
                    appendTextSegment(segments, chunk)
                    if (chunk.any { !it.isWhitespace() }) {
                        atStartBeforeAnyCapsule = false
                    }
                }
            }
        }

        val remainingChips = deduplicateRemainingChips(attachedMentions, consumedKeys)
        return ParsedUserPrompt(segments = segments, remainingChips = remainingChips)
    }

    private fun deduplicateRemainingChips(
        attachedMentions: List<String>,
        consumedKeys: Set<String>,
    ): List<PromptCapsule> {
        val remainingChips = mutableListOf<PromptCapsule>()
        val seenRemaining = mutableSetOf<String>()
        for (raw in attachedMentions) {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) continue
            val capsule = classifyChip(trimmed)
            val keys = normalizationKeys(trimmed) + normalizationKeys(capsule.label) +
                (capsule.targetUri?.let { normalizationKeys(it) } ?: emptySet())
            if (keys.any { it in consumedKeys }) continue
            val dedupKey = "${capsule.kind.name}:${capsule.label.lowercase()}"
            if (seenRemaining.add(dedupKey)) {
                remainingChips.add(capsule)
            }
        }
        return remainingChips
    }

    /**
     * Classifies a raw chip label (from `attachedMentions` or composer) into a typed [PromptCapsule].
     * Never misclassifies multi-segment Unix absolute paths (`/Users/dev/Downloads/sample-folder`)
     * as `SLASH_COMMAND`.
     */
    public fun classifyChip(raw: String): PromptCapsule {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) {
            return PromptCapsule(kind = PromptCapsuleKind.MENTION, label = "", rawToken = raw)
        }
        if (trimmed.startsWith("/")) {
            if (isValidSlashCommandToken(trimmed)) {
                return PromptCapsule(kind = PromptCapsuleKind.SLASH_COMMAND, label = trimmed, rawToken = trimmed)
            }
            if (looksLikeAbsoluteUnixPath(trimmed)) {
                return classifyPathLikeToken(trimmed, rawToken = trimmed)
            }
        }
        val lower = trimmed.lowercase()
        if (lower.startsWith("skill · ") || lower.startsWith("skill:")) {
            val clean = trimmed.substringAfter("·").substringAfter(":").trim().ifEmpty { trimmed }
            return PromptCapsule(kind = PromptCapsuleKind.SKILL, label = clean, rawToken = trimmed)
        }
        if (lower.startsWith("workflow · ") || lower.startsWith("workflow:")) {
            val clean = trimmed.substringAfter("·").substringAfter(":").trim().ifEmpty { trimmed }
            return PromptCapsule(
                kind = PromptCapsuleKind.SLASH_COMMAND,
                label = cleanDisplayLabel(PromptCapsuleKind.SLASH_COMMAND, clean),
                rawToken = trimmed,
            )
        }

        for ((prefix, kind) in explicitPrefixes) {
            if (lower.startsWith(prefix)) {
                val payload = trimmed.substring(prefix.length).trim()
                val label = cleanDisplayLabel(kind, payload).ifEmpty { trimmed.removePrefix("@") }
                val uri = payload.takeIf { it.contains('/') || it.contains("://") }
                return PromptCapsule(kind = kind, label = label, rawToken = trimmed, targetUri = uri)
            }
        }

        val withoutAt = trimmed.removePrefix("@").trim()
        if (withoutAt.startsWith("file://", ignoreCase = true) || looksLikeAbsoluteUnixPath(withoutAt)) {
            return classifyPathLikeToken(withoutAt, rawToken = trimmed)
        }
        if (hasHttpScheme(withoutAt)) {
            return PromptCapsule(
                kind = PromptCapsuleKind.LINK,
                label = formatLinkDisplayLabel(withoutAt),
                rawToken = trimmed,
                targetUri = withoutAt,
            )
        }
        if (withoutAt.endsWith("/") && withoutAt.length > 1) {
            return PromptCapsule(
                kind = PromptCapsuleKind.FOLDER,
                label = cleanDisplayLabel(PromptCapsuleKind.FOLDER, withoutAt),
                rawToken = trimmed,
                targetUri = withoutAt.takeIf { it.dropLast(1).contains('/') },
            )
        }
        if (looksLikeFileReference(withoutAt)) {
            return PromptCapsule(
                kind = PromptCapsuleKind.FILE,
                label = cleanDisplayLabel(PromptCapsuleKind.FILE, withoutAt),
                rawToken = trimmed,
                targetUri = withoutAt.takeIf { '/' in it },
            )
        }
        return PromptCapsule(
            kind = PromptCapsuleKind.MENTION,
            label = withoutAt.ifEmpty { trimmed },
            rawToken = trimmed,
        )
    }

    private fun classifyPathLikeToken(pathOrUri: String, rawToken: String): PromptCapsule {
        val clean = pathOrUri.removePrefix("file://").trim()
        val hasTrailingSlash = clean.endsWith("/") && clean.length > 1
        return if (!hasTrailingSlash && looksLikeFileReference(clean)) {
            PromptCapsule(
                kind = PromptCapsuleKind.FILE,
                label = cleanDisplayLabel(PromptCapsuleKind.FILE, clean),
                rawToken = rawToken,
                targetUri = pathOrUri,
            )
        } else {
            PromptCapsule(
                kind = PromptCapsuleKind.FOLDER,
                label = cleanDisplayLabel(PromptCapsuleKind.FOLDER, clean),
                rawToken = rawToken,
                targetUri = pathOrUri,
            )
        }
    }

    /**
     * Maps a [ComposerAttachmentChip] into a [PromptCapsule] for consistent capsule rendering
     * across both composer and user message bubbles.
     */
    public fun fromComposerChip(chip: ComposerAttachmentChip): PromptCapsule {
        val trimmed = chip.label.trim()
        val kind = when (chip.kind) {
            ComposerAttachmentChip.Kind.CONVERSATION_MENTION -> PromptCapsuleKind.CONVERSATION
            ComposerAttachmentChip.Kind.FILE_MENTION,
            ComposerAttachmentChip.Kind.PDF_DOCUMENT,
            ComposerAttachmentChip.Kind.DIFF_QUOTE,
            -> PromptCapsuleKind.FILE
            ComposerAttachmentChip.Kind.FOLDER -> PromptCapsuleKind.FOLDER
            ComposerAttachmentChip.Kind.RULE_MENTION -> PromptCapsuleKind.RULE
            ComposerAttachmentChip.Kind.PLUGIN_MENTION -> PromptCapsuleKind.PLUGIN
            ComposerAttachmentChip.Kind.TERMINAL_LOG -> PromptCapsuleKind.TERMINAL
            ComposerAttachmentChip.Kind.SKILL -> PromptCapsuleKind.SKILL
            ComposerAttachmentChip.Kind.WORKFLOW -> PromptCapsuleKind.SLASH_COMMAND
            ComposerAttachmentChip.Kind.IMAGE_SCREENSHOT,
            ComposerAttachmentChip.Kind.AUDIO_CLIP,
            ComposerAttachmentChip.Kind.VIDEO_CLIP,
            ComposerAttachmentChip.Kind.PASTED_TEXT,
            -> PromptCapsuleKind.FILE
        }
        val stripped = stripKnownPrefix(trimmed)
        val name = if (kind == PromptCapsuleKind.SKILL) stripped.removePrefix("/") else stripped
        val cleanLabel = cleanDisplayLabel(kind, name).ifEmpty { trimmed.removePrefix("@") }
        return PromptCapsule(
            kind = kind,
            label = cleanLabel,
            rawToken = trimmed,
            targetUri = chip.targetUri?.takeIf { it.isNotBlank() },
        )
    }

    /**
     * Finds the ranges of leading valid `/command` tokens in a composer draft string, used to
     * accent-highlight slash commands in the composer input without altering cursor offsets.
     */
    public fun leadingSlashCommandRanges(draft: String): List<IntRange> {
        if (draft.isEmpty()) return emptyList()
        val ranges = mutableListOf<IntRange>()
        var scan = 0
        val len = draft.length
        while (scan < len && (draft[scan] == ' ' || draft[scan] == '\t')) {
            scan += 1
        }
        while (scan < len && draft[scan] == '/') {
            val end = findWhitespaceEnd(draft, scan)
            val token = draft.substring(scan, end)
            if (!isValidSlashCommandToken(token)) break
            ranges.add(scan until end)
            var wsEnd = end
            while (wsEnd < len && (draft[wsEnd] == ' ' || draft[wsEnd] == '\t')) {
                wsEnd += 1
            }
            if (wsEnd > end && wsEnd < len && draft[wsEnd] == '/') {
                scan = wsEnd
            } else {
                break
            }
        }
        return ranges
    }

    /** Every `/command` a [message] calls: the ones at its start, and the ones further on that are [known]. */
    public fun commandRanges(message: String, known: KnownCommands = KnownCommands.BUILT_IN): List<IntRange> {
        val ranges = leadingSlashCommandRanges(message).toMutableList()
        var slash = message.indexOf('/', startIndex = ranges.lastOrNull()?.let { it.last + 1 } ?: 0)
        while (slash >= 0) {
            val end = knownCommandEnd(message, slash, known)
            if (end != null) ranges.add(slash until end)
            slash = message.indexOf('/', startIndex = end ?: (slash + 1))
        }
        return ranges
    }

    /** Where a [known] `/command` at [start] ends. The mark behind it isn't part of it, as in the message that goes out. */
    private fun knownCommandEnd(text: String, start: Int, known: KnownCommands): Int? {
        if (start > 0 && !text[start - 1].isWhitespace()) return null
        var end = findWhitespaceEnd(text, start)
        if (text.substring(start, end) in known) return end
        while (end > start + 1 && text[end - 1] in ",.;!?)]}") end -= 1
        return end.takeIf { text.substring(start, it) in known }
    }

    /**
     * Everything that is blue while it is typed: each `/command`, the `/` or `/name` that is being typed right now, and
     * every `@name`. The same on both platforms.
     */
    public fun typedTokenRanges(draft: String, known: KnownCommands = KnownCommands.BUILT_IN): List<IntRange> {
        val commands = commandRanges(draft, known)
        val typedNow = SlashCommandItem.activeSlashContext(draft)?.let { it.tokenStartIndex until draft.length }
        return (commands.filter { it.first != typedNow?.first } + listOfNotNull(typedNow) + typedMentionRanges(draft))
    }

    private fun typedMentionRanges(draft: String): List<IntRange> {
        val ranges = mutableListOf<IntRange>()
        var index = draft.indexOf('@')
        while (index >= 0) {
            var end = index + 1
            if (index == 0 || draft[index - 1].isWhitespace()) {
                while (end < draft.length && isTypedMentionChar(draft[end])) end += 1
                ranges.add(index until end)
            }
            index = draft.indexOf('@', startIndex = end)
        }
        return ranges
    }

    private fun isTypedMentionChar(c: Char): Boolean = isAsciiWordChar(c) || c in "./:-"

    private data class InlineMatch(
        val capsule: PromptCapsule,
        val nextIndex: Int,
    )

    private fun tryParseBracketMention(text: String, start: Int): InlineMatch? {
        val len = text.length
        if (start + 2 >= len || text[start] != '@' || text[start + 1] != '[') return null
        var i = start + 2
        var inQuotes = false
        var escaped = false
        var closeBracket = -1
        while (i < len) {
            val c = text[i]
            if (c == '\n' || c == '\r') return null
            if (escaped) {
                escaped = false
            } else if (c == '\\' && inQuotes) {
                escaped = true
            } else if (c == '"') {
                inQuotes = !inQuotes
            } else if (c == ']' && !inQuotes) {
                closeBracket = i
                break
            }
            i += 1
        }
        if (closeBracket < 0) return null
        val inner = text.substring(start + 2, closeBracket).trim()
        if (inner.isEmpty()) return null
        val rawToken = text.substring(start, closeBracket + 1)

        val colonIdx = inner.indexOf(':')
        val (kind, rawPayload) = if (colonIdx > 0 && isAsciiKindWord(inner.substring(0, colonIdx))) {
            val kindWord = inner.substring(0, colonIdx).lowercase()
            val rest = inner.substring(colonIdx + 1).trim()
            mapBracketKind(kindWord) to unquote(rest)
        } else {
            val unquoted = unquote(inner)
            classifyChip(unquoted).kind to unquoted
        }

        val label = cleanDisplayLabel(kind, rawPayload)
        if (label.isEmpty()) return null
        val uri = rawPayload.takeIf { it.startsWith("/") || it.contains("://") }
        return InlineMatch(
            capsule = PromptCapsule(kind = kind, label = label, rawToken = rawToken, targetUri = uri),
            nextIndex = closeBracket + 1,
        )
    }

    private fun tryParseExplicitPrefixMention(text: String, start: Int): InlineMatch? {
        val remaining = text.substring(start)
        val remainingLower = remaining.lowercase()
        for ((prefix, kind) in explicitPrefixes) {
            if (!remainingLower.startsWith(prefix)) continue
            val payloadStart = start + prefix.length
            if (payloadStart >= text.length || text[payloadStart].isWhitespace()) return null
            var end = payloadStart
            while (end < text.length && !text[end].isWhitespace() && !isClosingBoundaryPunctuation(text[end])) {
                end += 1
            }
            while (end > payloadStart && text[end - 1] in ",.;:!?") {
                end -= 1
            }
            if (end <= payloadStart) return null
            val rawPayload = text.substring(payloadStart, end)
            val label = cleanDisplayLabel(kind, rawPayload)
            if (label.isEmpty()) return null
            val rawToken = text.substring(start, end)
            val uri = rawPayload.takeIf { it.startsWith("/") || it.contains("://") }
            return InlineMatch(
                capsule = PromptCapsule(kind = kind, label = label, rawToken = rawToken, targetUri = uri),
                nextIndex = end,
            )
        }
        return null
    }

    private fun tryMatchKnownMention(
        text: String,
        start: Int,
        knownMatchers: List<Pair<String, PromptCapsule>>,
    ): InlineMatch? {
        for ((target, capsule) in knownMatchers) {
            val end = start + target.length
            if (end > text.length) continue
            val slice = text.substring(start, end)
            if (!slice.equals(target, ignoreCase = true)) continue
            if (end < text.length && isAsciiWordChar(text[end])) continue
            return InlineMatch(
                capsule = capsule.copy(rawToken = slice),
                nextIndex = end,
            )
        }
        return null
    }

    private fun mapBracketKind(kindWord: String): PromptCapsuleKind = when (kindWord) {
        "conversation", "chat", "cascade", "side_question" -> PromptCapsuleKind.CONVERSATION
        "file", "file_line_range", "artifact" -> PromptCapsuleKind.FILE
        "folder", "dir", "directory", "repository_path" -> PromptCapsuleKind.FOLDER
        "repo", "repository" -> PromptCapsuleKind.REPOSITORY
        "code", "code_context", "cci_with_subrange", "code_block", "dom_element", "browser_code_block" -> PromptCapsuleKind.CODE
        "quote", "text_block", "browser_text" -> PromptCapsuleKind.QUOTE
        "rule" -> PromptCapsuleKind.RULE
        "plugin" -> PromptCapsuleKind.PLUGIN
        "mcp", "mcp_resource", "mcp_prompt", "mcp_app" -> PromptCapsuleKind.MCP
        "terminal" -> PromptCapsuleKind.TERMINAL
        "console", "console_log" -> PromptCapsuleKind.CONSOLE
        "browser", "browser_page" -> PromptCapsuleKind.BROWSER
        "drive", "google_drive" -> PromptCapsuleKind.GOOGLE_DRIVE
        "link", "github", "jira", "slack" -> PromptCapsuleKind.LINK
        "knowledge", "recipe", "workflow" -> PromptCapsuleKind.KNOWLEDGE
        "user_activity", "activity" -> PromptCapsuleKind.ACTIVITY
        "dynamic_context" -> PromptCapsuleKind.DYNAMIC_CONTEXT
        "skill" -> PromptCapsuleKind.SKILL
        "slash", "slash_command", "command" -> PromptCapsuleKind.SLASH_COMMAND
        else -> PromptCapsuleKind.MENTION
    }

    private fun cleanDisplayLabel(kind: PromptCapsuleKind, rawPayload: String): String {
        val trimmed = rawPayload.trim()
        if (trimmed.isEmpty()) return ""
        return when (kind) {
            PromptCapsuleKind.SLASH_COMMAND -> if (trimmed.startsWith("/")) trimmed else "/$trimmed"
            PromptCapsuleKind.FILE -> {
                val normalized = trimmed.removePrefix("file://").trimEnd('/')
                if ('/' in normalized) normalized.substringAfterLast('/') else normalized
            }
            PromptCapsuleKind.FOLDER -> {
                val normalized = trimmed.removePrefix("file://").trimEnd('/')
                val base = if ('/' in normalized) normalized.substringAfterLast('/') else normalized
                base.ifEmpty { trimmed }
            }
            PromptCapsuleKind.LINK -> formatLinkDisplayLabel(trimmed)
            else -> trimmed
        }
    }

    private fun hasHttpScheme(value: String): Boolean {
        val lower = value.lowercase()
        return lower.startsWith("https://") || lower.startsWith("http://")
    }

    public fun formatLinkDisplayLabel(url: String): String {
        val trimmed = url.trim()
        val withoutScheme = when {
            trimmed.startsWith("https://", ignoreCase = true) -> trimmed.substring(8)
            trimmed.startsWith("http://", ignoreCase = true) -> trimmed.substring(7)
            else -> trimmed
        }.removePrefix("www.").trimEnd('/')

        val cleanPath = withoutScheme.substringBefore('?').substringBefore('#')
        val segments = cleanPath.split('/').filter { it.isNotEmpty() }
        if (segments.isNotEmpty()) {
            val host = segments[0].lowercase()
            if (host == "github.com" && segments.size >= 5 &&
                (segments[3].equals("pull", ignoreCase = true) || segments[3].equals("issues", ignoreCase = true)) &&
                segments[4].all { it.isDigit() }
            ) {
                return "${segments[1]}/${segments[2]}#${segments[4]}"
            }
            if ((host.contains("gerrit") || host.endsWith("-review.googlesource.com")) && segments.size >= 4) {
                val plusIdx = segments.indexOf("+")
                if (plusIdx >= 0 && plusIdx + 1 < segments.size && segments[plusIdx + 1].all { it.isDigit() }) {
                    return "CL ${segments[plusIdx + 1]}"
                }
            }
            if (host == "chat.google.com" || host.endsWith(".chat.google.com")) {
                return "Google Chat"
            }
        }
        return if (withoutScheme.length <= 42) withoutScheme else withoutScheme.take(39) + "…"
    }

    private fun stripKnownPrefix(raw: String): String {
        val lower = raw.lowercase()
        for ((prefix, _) in explicitPrefixes) {
            if (lower.startsWith(prefix)) {
                return raw.substring(prefix.length).trim()
            }
        }
        if (lower.startsWith("skill · ") || lower.startsWith("workflow · ")) {
            return raw.substringAfter("·").trim()
        }
        return raw.removePrefix("@").trim()
    }

    private fun normalizationKeys(raw: String): Set<String> {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return emptySet()
        val out = mutableSetOf<String>()
        out.add(trimmed.lowercase())
        val stripped = stripKnownPrefix(trimmed)
        if (stripped.isNotEmpty()) {
            out.add(stripped.lowercase())
            out.add("@${stripped.lowercase()}")
            val normalizedPath = stripped.removePrefix("file://").trimEnd('/')
            if (normalizedPath.isNotEmpty()) {
                out.add(normalizedPath.lowercase())
                out.add("@${normalizedPath.lowercase()}")
            }
            if ('/' in normalizedPath) {
                val base = normalizedPath.substringAfterLast('/')
                if (base.isNotEmpty()) {
                    out.add(base.lowercase())
                    out.add("@${base.lowercase()}")
                    out.add("${base.lowercase()}/")
                }
            }
        }
        if (trimmed.startsWith("/") && isValidSlashCommandToken(trimmed)) {
            out.add(trimmed.removePrefix("/").lowercase())
        }
        return out
    }

    private fun appendTextSegment(segments: MutableList<UserPromptInlineSegment>, value: String) {
        if (value.isEmpty()) return
        val last = segments.lastOrNull()
        if (last is UserPromptInlineSegment.Text) {
            segments[segments.lastIndex] = UserPromptInlineSegment.Text(last.value + value)
        } else {
            segments.add(UserPromptInlineSegment.Text(value))
        }
    }

    private fun findWhitespaceEnd(text: String, start: Int): Int {
        var i = start
        while (i < text.length && !text[i].isWhitespace()) {
            i += 1
        }
        return i
    }

    private fun isValidSlashCommandToken(token: String): Boolean {
        if (token.length < 2 || token[0] != '/') return false
        val first = token[1]
        if (!((first in 'a'..'z') || (first in 'A'..'Z'))) return false
        var seenColon = false
        for (idx in 2 until token.length) {
            val c = token[idx]
            if (c == '/') return false
            if (c == ':') {
                if (seenColon || idx == token.lastIndex) return false
                seenColon = true
                continue
            }
            if (!(c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c == '_' || c == '-' || c == '.')) {
                return false
            }
        }
        return true
    }

    private fun looksLikeAbsoluteUnixPath(token: String): Boolean {
        if (token.length < 2 || token[0] != '/') return false
        val secondSlash = token.indexOf('/', startIndex = 1)
        return secondSlash > 1
    }

    private fun isMentionBoundary(text: String, index: Int): Boolean {
        if (index == 0) return true
        val prev = text[index - 1]
        return !isAsciiWordChar(prev) && prev != '.' && prev != '-' && prev != '+'
    }

    private fun isAsciiWordChar(c: Char): Boolean =
        c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c == '_'

    private fun isAsciiKindWord(s: String): Boolean =
        s.isNotEmpty() && s.all { it in 'a'..'z' || it in 'A'..'Z' || it == '_' || it == '-' }

    private fun isClosingBoundaryPunctuation(c: Char): Boolean =
        c in ")]}）】」』\"'，。、；：？！"

    private fun unquote(s: String): String {
        if (s.length >= 2 && s.first() == '"' && s.last() == '"') {
            return s.substring(1, s.length - 1)
                .replace("\\\"", "\"")
                .replace("\\\\", "\\")
        }
        return s
    }

    private fun looksLikeFileReference(name: String): Boolean {
        if (name.isEmpty()) return false
        val beforeLine = name.substringBefore('#').substringBefore(':')
        val base = beforeLine.substringAfterLast('/')
        if (base.isEmpty() || base.contains(' ')) return false
        val dot = base.lastIndexOf('.')
        if (dot <= 0 || dot >= base.lastIndex) return false
        val ext = base.substring(dot + 1)
        return ext.length in 1..10 && ext.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' }
    }
}
