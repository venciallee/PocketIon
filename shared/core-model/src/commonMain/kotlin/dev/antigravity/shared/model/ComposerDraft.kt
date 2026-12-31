package dev.antigravity.shared.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * A named item that stands inside a composer sentence as one atomic word: a command, skill, workflow,
 * plugin, MCP prompt, file or folder on the computer, rule, or conversation.
 *
 * Mirrors Swift `ComposerNameRef` 1:1.
 */
@Serializable
public data class ComposerNameRef(
    public val kind: PromptCapsuleKind,
    public val label: String,
    public val address: String = "",
    public val scopeKind: ContextScopeKind? = null,
) {
    /** Display capsule shared with sent message bubbles (`UserPromptCapsuleParser`). */
    public val capsule: PromptCapsule
        get() = PromptCapsule(
            kind = kind,
            label = label,
            rawToken = copyToken,
            targetUri = address.takeIf { it.isNotBlank() },
            scopeKind = scopeKind,
        )

    /** Leading glyph and colour (the only chromatic part of the inline capsule). */
    public val glyph: PromptCapsuleGlyph
        get() = capsule.glyph

    /** True for slash commands, workflows, skills, and MCP prompts invoked with `/name`. */
    public val isCommandOrSkill: Boolean
        get() = kind == PromptCapsuleKind.SLASH_COMMAND || kind == PromptCapsuleKind.SKILL

    /** Plain text used for Copy, Cut, fallback serialization, and legacy interop (`/plan`, `@bucket.go`). */
    public val copyToken: String
        get() = when (kind) {
            PromptCapsuleKind.SLASH_COMMAND -> if (label.startsWith("/")) label else "/$label"
            PromptCapsuleKind.SKILL -> "/" + label.removePrefix("/")
            else -> "@" + label.removePrefix("@")
        }

    /** Spoken description for TalkBack / VoiceOver (`"/plan, command"`, `"bucket.go, file"`). */
    public fun spokenName(language: AppLanguage): String = capsule.spokenName(language)

    /** Converts this inline name to an ordered [UserInputItem] matching server-returned steps. */
    public fun toUserInputItem(): UserInputItem {
        val resolvedScope = scopeKind ?: defaultScopeKind(kind)
        val wireLabel = when (kind) {
            PromptCapsuleKind.SLASH_COMMAND -> label.removePrefix("/")
            else -> label
        }
        return UserInputItem.scope(
            kind = resolvedScope,
            label = wireLabel,
            targetUri = address.takeIf { it.isNotBlank() },
        )
    }

    public companion object {
        public fun defaultScopeKind(kind: PromptCapsuleKind): ContextScopeKind = when (kind) {
            PromptCapsuleKind.SLASH_COMMAND -> ContextScopeKind.SLASH_COMMAND
            PromptCapsuleKind.SKILL -> ContextScopeKind.SKILL
            PromptCapsuleKind.FILE -> ContextScopeKind.FILE
            PromptCapsuleKind.FOLDER -> ContextScopeKind.DIRECTORY
            PromptCapsuleKind.RULE -> ContextScopeKind.RULE
            PromptCapsuleKind.CONVERSATION -> ContextScopeKind.CONVERSATION
            PromptCapsuleKind.PLUGIN -> ContextScopeKind.PLUGIN
            PromptCapsuleKind.MCP -> ContextScopeKind.MCP_PROMPT
            PromptCapsuleKind.REPOSITORY -> ContextScopeKind.REPOSITORY
            PromptCapsuleKind.GOOGLE_DRIVE -> ContextScopeKind.GOOGLE_DRIVE
            PromptCapsuleKind.BROWSER -> ContextScopeKind.BROWSER_PAGE
            PromptCapsuleKind.TERMINAL -> ContextScopeKind.TERMINAL
            PromptCapsuleKind.CONSOLE -> ContextScopeKind.CONSOLE_LOG
            PromptCapsuleKind.LINK -> ContextScopeKind.LINK
            PromptCapsuleKind.KNOWLEDGE -> ContextScopeKind.KNOWLEDGE
            PromptCapsuleKind.ACTIVITY -> ContextScopeKind.USER_ACTIVITY
            PromptCapsuleKind.DYNAMIC_CONTEXT -> ContextScopeKind.DYNAMIC_CONTEXT
            PromptCapsuleKind.CODE -> ContextScopeKind.CODE_CONTEXT
            PromptCapsuleKind.QUOTE -> ContextScopeKind.QUOTE
            PromptCapsuleKind.MENTION -> ContextScopeKind.UNKNOWN
        }

        public fun fromSlashCommand(item: SlashCommandItem): ComposerNameRef {
            val isSkill = item.isSkillSection
            val cleanCommand = item.command.trim().let { if (it.startsWith("/")) it else "/$it" }
            val label = if (isSkill) cleanCommand.removePrefix("/") else cleanCommand
            val address = item.definitionPath?.trim()?.takeIf { it.isNotEmpty() }
                ?: item.wireName?.trim()?.takeIf { it.isNotEmpty() }
                ?: cleanCommand.removePrefix("/")
            return ComposerNameRef(
                kind = if (isSkill) PromptCapsuleKind.SKILL else PromptCapsuleKind.SLASH_COMMAND,
                label = label,
                address = address,
                scopeKind = if (isSkill) ContextScopeKind.SKILL else ContextScopeKind.SLASH_COMMAND,
            )
        }

        public fun fromCommandToken(
            token: String,
            known: KnownCommands = KnownCommands.BUILT_IN,
        ): ComposerNameRef? {
            val capsule = PromptCapsule.ofCommand(token, known) ?: return null
            val isSkill = capsule.kind == PromptCapsuleKind.SKILL
            return ComposerNameRef(
                kind = capsule.kind,
                label = capsule.label,
                address = capsule.label.removePrefix("/"),
                scopeKind = if (isSkill) ContextScopeKind.SKILL else ContextScopeKind.SLASH_COMMAND,
            )
        }

        public fun fromMentionCandidate(
            candidate: ContextCandidateItem,
            workspaceUri: String,
        ): ComposerNameRef {
            val chip = MentionContextEngine.toAttachmentChip(candidate, workspaceUri)
            return fromAttachmentChip(chip) ?: ComposerNameRef(
                kind = PromptCapsuleKind.FILE,
                label = candidate.title.trim().removePrefix("@"),
                address = candidate.targetUri.orEmpty(),
                scopeKind = ContextScopeKind.FILE,
            )
        }

        public fun fromAttachmentChip(
            chip: ComposerAttachmentChip,
            known: KnownCommands = KnownCommands.BUILT_IN,
        ): ComposerNameRef? {
            if (!chip.isInlineName) return null
            val capsule = UserPromptCapsuleParser.fromComposerChip(chip)
            val resolvedKind = if (capsule.kind == PromptCapsuleKind.SLASH_COMMAND && known.isSkill(capsule.label)) {
                PromptCapsuleKind.SKILL
            } else {
                capsule.kind
            }
            val label = if (resolvedKind == PromptCapsuleKind.SKILL) {
                capsule.label.removePrefix("/")
            } else {
                capsule.label
            }
            return ComposerNameRef(
                kind = resolvedKind,
                label = label,
                address = chip.targetUri.orEmpty(),
                scopeKind = defaultScopeKind(resolvedKind),
            )
        }

        public fun fromUserInputItem(
            item: UserInputItem,
            known: KnownCommands = KnownCommands.BUILT_IN,
        ): ComposerNameRef? {
            val capsule = item.toPromptCapsule() ?: return null
            val resolvedKind = if (capsule.kind == PromptCapsuleKind.SLASH_COMMAND && known.isSkill(capsule.label)) {
                PromptCapsuleKind.SKILL
            } else {
                capsule.kind
            }
            val label = if (resolvedKind == PromptCapsuleKind.SKILL) {
                capsule.label.removePrefix("/")
            } else {
                capsule.label
            }
            return ComposerNameRef(
                kind = resolvedKind,
                label = label,
                address = item.targetUri.orEmpty(),
                scopeKind = item.scopeKind ?: defaultScopeKind(resolvedKind),
            )
        }

        public fun fromPromptCapsule(capsule: PromptCapsule): ComposerNameRef = ComposerNameRef(
            kind = capsule.kind,
            label = capsule.label,
            address = capsule.targetUri.orEmpty(),
            scopeKind = capsule.scopeKind ?: defaultScopeKind(capsule.kind),
        )
    }
}

/**
 * Single ordered segment of a [ComposerDraft]: either plain [Text] or an atomic inline [Name].
 */
@Serializable
public sealed interface ComposerDraftPart {
    @Serializable
    @SerialName("text")
    public data class Text(public val value: String) : ComposerDraftPart

    @Serializable
    @SerialName("name")
    public data class Name(public val ref: ComposerNameRef) : ComposerDraftPart
}

/**
 * Active `/query` or `@query` token currently being typed at the cursor.
 * [range] uses half-open indices `[start, endExclusive)` in the active text coordinate system.
 */
public sealed interface ActiveComposerTrigger {
    public val query: String
    public val start: Int
    public val endExclusive: Int

    public data class Slash(
        override val query: String,
        override val start: Int,
        override val endExclusive: Int,
    ) : ActiveComposerTrigger

    public data class Mention(
        override val query: String,
        override val start: Int,
        override val endExclusive: Int,
    ) : ActiveComposerTrigger
}

/**
 * An inline name anchored at `[start, endExclusive)` inside a flattened [InlineTextSnapshot].
 */
public data class AnchoredComposerName(
    public val start: Int,
    public val endExclusive: Int,
    public val ref: ComposerNameRef,
)

/**
 * Flattened inline-text projection of a [ComposerDraft] where each [ComposerDraftPart.Name]
 * occupies its display [ComposerNameRef.label] at an explicit [AnchoredComposerName] span.
 * Used by Android `BasicTextField` + `VisualTransformation`.
 */
public data class InlineTextSnapshot(
    public val text: String,
    public val spans: List<AnchoredComposerName>,
)

/**
 * Result of applying an edit, pick, insert, or selection snap in [InlineTextSnapshot] coordinates.
 */
public data class InlineEditResult(
    public val draft: ComposerDraft,
    public val snapshot: InlineTextSnapshot,
    public val selectionStart: Int,
    public val selectionEnd: Int,
)

/**
 * Attachment-slot projection of a [ComposerDraft] where each [ComposerDraftPart.Name]
 * occupies a single `\uFFFC` (`ATTACHMENT_CHAR`) code unit.
 * Mirrors iOS TextKit 2 `NSTextAttachment` storage 1:1.
 */
public data class AttachmentSlotSnapshot(
    public val text: String,
    public val namesByOffset: Map<Int, ComposerNameRef>,
)

/**
 * Result of editing in attachment-slot coordinates.
 */
public data class AttachmentEditResult(
    public val draft: ComposerDraft,
    public val cursor: Int,
)

/**
 * Single ordered draft model shared across KMP/Android and Swift/iOS:
 * an ordered list of [ComposerDraftPart.Text] and [ComposerDraftPart.Name] parts.
 *
 * Replaces `ComposerBoxText`, `pickedCommandsByDraft`, and `composerWorkflowCommand`.
 */
@Serializable
public data class ComposerDraft(
    public val parts: List<ComposerDraftPart> = emptyList(),
) {
    public val isEmpty: Boolean
        get() = parts.isEmpty()

    public val isBlank: Boolean
        get() = parts.all { it is ComposerDraftPart.Text && it.value.isBlank() }

    public val hasNames: Boolean
        get() = parts.any { it is ComposerDraftPart.Name }

    public val names: List<ComposerNameRef>
        get() = parts.mapNotNull { (it as? ComposerDraftPart.Name)?.ref }

    /** Plain copyable text with names serialized as `/command` or `@name` in exact order. */
    public val plainText: String
        get() = parts.joinToString("") { part ->
            when (part) {
                is ComposerDraftPart.Text -> part.value
                is ComposerDraftPart.Name -> part.ref.copyToken
            }
        }

    /** Spoken description for TalkBack / VoiceOver (`"/plan, command Compare bucket.go, file"`). */
    public fun accessibilityText(language: AppLanguage): String = parts.joinToString("") { part ->
        when (part) {
            is ComposerDraftPart.Text -> part.value
            is ComposerDraftPart.Name -> part.ref.spokenName(language)
        }
    }

    /** Trims leading/trailing whitespace from outer text parts before sending, preserving all interior spacing. */
    public fun trimmedForSend(): ComposerDraft {
        if (parts.isEmpty()) return EMPTY
        val mutable = parts.toMutableList()
        while (mutable.isNotEmpty()) {
            val first = mutable.first() as? ComposerDraftPart.Text ?: break
            val t = first.value.trimStart()
            if (t.isEmpty()) {
                mutable.removeAt(0)
            } else {
                mutable[0] = ComposerDraftPart.Text(t)
                break
            }
        }
        while (mutable.isNotEmpty()) {
            val last = mutable.last() as? ComposerDraftPart.Text ?: break
            val t = last.value.trimEnd()
            if (t.isEmpty()) {
                mutable.removeAt(mutable.lastIndex)
            } else {
                mutable[mutable.lastIndex] = ComposerDraftPart.Text(t)
                break
            }
        }
        return of(mutable)
    }

    /** Converts this draft into ordered [UserInputItem] entries matching server trajectories. */
    public fun toUserInputItems(): List<UserInputItem> = parts.mapNotNull { part ->
        when (part) {
            is ComposerDraftPart.Text -> part.value.takeIf { it.isNotEmpty() }?.let(UserInputItem::text)
            is ComposerDraftPart.Name -> part.ref.toUserInputItem()
        }
    }

    /** Converts this draft directly into a [ParsedUserPrompt] with identical segment order. */
    public fun toParsedUserPrompt(): ParsedUserPrompt = ParsedUserPrompt(
        segments = parts.map { part ->
            when (part) {
                is ComposerDraftPart.Text -> UserPromptInlineSegment.Text(part.value)
                is ComposerDraftPart.Name -> UserPromptInlineSegment.Capsule(part.ref.capsule)
            }
        },
        remainingChips = emptyList(),
    )

    // -------------------------------------------------------------------------
    // Attachment-slot projection (1 char `\uFFFC` per Name)
    // -------------------------------------------------------------------------

    public fun toAttachmentSnapshot(): AttachmentSlotSnapshot {
        val sb = StringBuilder()
        val map = LinkedHashMap<Int, ComposerNameRef>()
        for (part in parts) {
            when (part) {
                is ComposerDraftPart.Text -> sb.append(part.value)
                is ComposerDraftPart.Name -> {
                    map[sb.length] = part.ref
                    sb.append(ATTACHMENT_CHAR)
                }
            }
        }
        return AttachmentSlotSnapshot(text = sb.toString(), namesByOffset = map)
    }

    public fun activeTriggerAtAttachmentCursor(cursor: Int): ActiveComposerTrigger? {
        val snap = toAttachmentSnapshot()
        return findActiveTrigger(snap.text, cursor, forbiddenOffsets = snap.namesByOffset.keys)
    }

    public fun pickingAtAttachmentRange(
        start: Int,
        endExclusive: Int,
        name: ComposerNameRef,
    ): AttachmentEditResult {
        val snap = toAttachmentSnapshot()
        val safeStart = start.coerceIn(0, snap.text.length)
        val safeEnd = endExclusive.coerceIn(safeStart, snap.text.length)
        val prefixDraft = sliceAttachment(snap, 0, safeStart)
        val suffixDraft = sliceAttachment(snap, safeEnd, snap.text.length)
        val suffixText = snap.text.substring(safeEnd)
        val needsSpaceAfter = !suffixText.startsWith(" ")
        val insertedParts = buildList {
            addAll(prefixDraft.parts)
            add(ComposerDraftPart.Name(name))
            if (needsSpaceAfter) {
                add(ComposerDraftPart.Text(" "))
            }
            addAll(suffixDraft.parts)
        }
        val nextDraft = of(insertedParts)
        val nextCursor = safeStart + 1 + 1 // past the Name + the space (new or existing)
        return AttachmentEditResult(nextDraft, nextCursor.coerceAtMost(nextDraft.toAttachmentSnapshot().text.length))
    }

    public fun insertingFromSheetAtAttachmentCursor(
        name: ComposerNameRef,
        cursor: Int?,
        wasTouched: Boolean,
    ): AttachmentEditResult {
        val snap = toAttachmentSnapshot()
        val insertAt = if (wasTouched && cursor != null) {
            cursor.coerceIn(0, snap.text.length)
        } else if (name.isCommandOrSkill) {
            leadingCommandInsertOffset(snap)
        } else {
            snap.text.length
        }
        val prefixDraft = sliceAttachment(snap, 0, insertAt)
        val suffixDraft = sliceAttachment(snap, insertAt, snap.text.length)
        val beforeChar = snap.text.getOrNull(insertAt - 1)
        val afterChar = snap.text.getOrNull(insertAt)
        val needsLeadingSpace = beforeChar != null && !beforeChar.isWhitespace()
        val needsTrailingSpace = afterChar == null || !afterChar.isWhitespace()
        val combined = buildList {
            addAll(prefixDraft.parts)
            if (needsLeadingSpace) add(ComposerDraftPart.Text(" "))
            add(ComposerDraftPart.Name(name))
            if (needsTrailingSpace) add(ComposerDraftPart.Text(" "))
            addAll(suffixDraft.parts)
        }
        val nextDraft = of(combined)
        val cursorAfter = insertAt + (if (needsLeadingSpace) 1 else 0) + 1 + 1
        return AttachmentEditResult(nextDraft, cursorAfter.coerceAtMost(nextDraft.toAttachmentSnapshot().text.length))
    }

    public fun committingTypedTokenAtAttachmentCursor(
        cursorAfterDelimiter: Int,
        known: KnownCommands,
        knownRefs: Map<String, ComposerNameRef> = emptyMap(),
    ): AttachmentEditResult? {
        val snap = toAttachmentSnapshot()
        if (cursorAfterDelimiter <= 1 || cursorAfterDelimiter > snap.text.length) return null
        val delimiter = snap.text[cursorAfterDelimiter - 1]
        if (delimiter != ' ' && delimiter != '\n') return null
        val wordEnd = cursorAfterDelimiter - 1
        var wordStart = wordEnd
        while (wordStart > 0 && !snap.text[wordStart - 1].isWhitespace() && snap.text[wordStart - 1] != ATTACHMENT_CHAR) {
            wordStart -= 1
        }
        if (wordStart >= wordEnd) return null
        val word = snap.text.substring(wordStart, wordEnd)
        val resolved = resolveTypedToken(word, known, knownRefs) ?: return null
        val prefix = sliceAttachment(snap, 0, wordStart)
        val suffix = sliceAttachment(snap, wordEnd, snap.text.length)
        val nextDraft = of(prefix.parts + ComposerDraftPart.Name(resolved) + suffix.parts)
        val nextCursor = wordStart + 1 + 1 // Name + delimiter
        return AttachmentEditResult(nextDraft, nextCursor)
    }

    public fun pastingAtAttachmentRange(
        pastedText: String,
        start: Int,
        endExclusive: Int,
        known: KnownCommands,
        knownRefs: Map<String, ComposerNameRef> = emptyMap(),
    ): AttachmentEditResult {
        val snap = toAttachmentSnapshot()
        val safeStart = start.coerceIn(0, snap.text.length)
        val safeEnd = endExclusive.coerceIn(safeStart, snap.text.length)
        val prefix = sliceAttachment(snap, 0, safeStart)
        val suffix = sliceAttachment(snap, safeEnd, snap.text.length)
        val pastedParts = parsePastedText(pastedText, known, knownRefs)
        val pastedLength = of(pastedParts).toAttachmentSnapshot().text.length
        val nextDraft = of(prefix.parts + pastedParts + suffix.parts)
        return AttachmentEditResult(nextDraft, safeStart + pastedLength)
    }

    public fun copyTextForAttachmentRange(start: Int, endExclusive: Int): String {
        val snap = toAttachmentSnapshot()
        val safeStart = start.coerceIn(0, snap.text.length)
        val safeEnd = endExclusive.coerceIn(safeStart, snap.text.length)
        return sliceAttachment(snap, safeStart, safeEnd).plainText
    }

    public fun removingNameAtAttachmentOffset(offset: Int): ComposerDraft {
        val snap = toAttachmentSnapshot()
        if (offset !in snap.namesByOffset) return this
        val prefix = sliceAttachment(snap, 0, offset)
        // Also collapse one trailing space right after the removed name if preceded by start or whitespace
        val hasTrailingSpace = snap.text.getOrNull(offset + 1) == ' '
        val precededByBoundary = offset == 0 || snap.text[offset - 1].isWhitespace()
        val suffixStart = if (hasTrailingSpace && precededByBoundary) offset + 2 else offset + 1
        val suffix = sliceAttachment(snap, suffixStart.coerceAtMost(snap.text.length), snap.text.length)
        return of(prefix.parts + suffix.parts)
    }

    // -------------------------------------------------------------------------
    // Inline-text projection (Name keeps its display label text + AnchoredComposerName)
    // -------------------------------------------------------------------------

    public fun toInlineTextSnapshot(): InlineTextSnapshot {
        val sb = StringBuilder()
        val spans = mutableListOf<AnchoredComposerName>()
        for (part in parts) {
            when (part) {
                is ComposerDraftPart.Text -> sb.append(part.value)
                is ComposerDraftPart.Name -> {
                    val start = sb.length
                    sb.append(part.ref.label)
                    spans.add(AnchoredComposerName(start = start, endExclusive = sb.length, ref = part.ref))
                }
            }
        }
        return InlineTextSnapshot(text = sb.toString(), spans = spans)
    }

    /**
     * Merges a restored/refused/answered/queued message underneath this draft without duplicating
     * if this draft already starts with that exact message.
     */
    public fun restoring(
        message: String,
        userInputItems: List<UserInputItem> = emptyList(),
        attachments: List<ComposerAttachmentChip> = emptyList(),
        known: KnownCommands = KnownCommands.BUILT_IN,
    ): Pair<ComposerDraft, List<ComposerAttachmentChip>> {
        val (restoredDraft, aboveAttachments) = fromMessage(
            message = message,
            userInputItems = userInputItems,
            attachments = attachments,
            known = known,
        )
        if (restoredDraft.isEmpty) return this to aboveAttachments
        val existingPlain = plainText.trim()
        val restoredPlain = restoredDraft.plainText.trim()
        if (existingPlain.isNotEmpty() && restoredPlain.isNotEmpty() &&
            existingPlain.startsWith(restoredPlain) &&
            existingPlain.getOrNull(restoredPlain.length)?.isWhitespace() != false
        ) {
            return this to aboveAttachments
        }
        if (isBlank) {
            return restoredDraft to aboveAttachments
        }
        val mergedParts = buildList {
            addAll(parts)
            val endsWithNewline = (parts.lastOrNull() as? ComposerDraftPart.Text)?.value?.endsWith('\n') == true
            if (!endsWithNewline) add(ComposerDraftPart.Text("\n"))
            addAll(restoredDraft.parts)
        }
        return of(mergedParts) to aboveAttachments
    }

    public companion object {
        public const val ATTACHMENT_CHAR: Char = '\uFFFC'

        public val EMPTY: ComposerDraft = ComposerDraft(emptyList())

        /** Normalizes [parts]: merges adjacent [ComposerDraftPart.Text] parts and drops empty text runs. */
        public fun of(parts: List<ComposerDraftPart>): ComposerDraft {
            if (parts.isEmpty()) return EMPTY
            val normalized = ArrayList<ComposerDraftPart>(parts.size)
            for (part in parts) {
                when (part) {
                    is ComposerDraftPart.Text -> {
                        if (part.value.isEmpty()) continue
                        val prev = normalized.lastOrNull()
                        if (prev is ComposerDraftPart.Text) {
                            normalized[normalized.lastIndex] = ComposerDraftPart.Text(prev.value + part.value)
                        } else {
                            normalized.add(part)
                        }
                    }
                    is ComposerDraftPart.Name -> normalized.add(part)
                }
            }
            return ComposerDraft(normalized)
        }

        public fun plain(text: String): ComposerDraft =
            if (text.isEmpty()) EMPTY else ComposerDraft(listOf(ComposerDraftPart.Text(text)))

        public fun fromAttachmentSnapshot(
            text: String,
            namesByOffset: Map<Int, ComposerNameRef>,
        ): ComposerDraft {
            if (text.isEmpty()) return EMPTY
            val parts = mutableListOf<ComposerDraftPart>()
            val buf = StringBuilder()
            for (i in text.indices) {
                val ref = namesByOffset[i]
                if (ref != null && text[i] == ATTACHMENT_CHAR) {
                    if (buf.isNotEmpty()) {
                        parts.add(ComposerDraftPart.Text(buf.toString()))
                        buf.setLength(0)
                    }
                    parts.add(ComposerDraftPart.Name(ref))
                } else if (text[i] != ATTACHMENT_CHAR) {
                    buf.append(text[i])
                }
            }
            if (buf.isNotEmpty()) {
                parts.add(ComposerDraftPart.Text(buf.toString()))
            }
            return of(parts)
        }

        public fun fromInlineTextSnapshot(snapshot: InlineTextSnapshot): ComposerDraft {
            if (snapshot.text.isEmpty()) return EMPTY
            if (snapshot.spans.isEmpty()) return plain(snapshot.text)
            val sorted = snapshot.spans.sortedBy { it.start }
            val parts = mutableListOf<ComposerDraftPart>()
            var cursor = 0
            for (span in sorted) {
                val s = span.start.coerceIn(cursor, snapshot.text.length)
                val e = span.endExclusive.coerceIn(s, snapshot.text.length)
                if (s > cursor) {
                    parts.add(ComposerDraftPart.Text(snapshot.text.substring(cursor, s)))
                }
                if (e > s) {
                    parts.add(ComposerDraftPart.Name(span.ref))
                }
                cursor = e
            }
            if (cursor < snapshot.text.length) {
                parts.add(ComposerDraftPart.Text(snapshot.text.substring(cursor)))
            }
            return of(parts)
        }

        /**
         * Reads an old saved draft (plain string + optional leading workflow/picked commands +
         * optional legacy attachments): commands at the start become names, inline mention
         * attachments go to the end, and above-text attachments stay in the returned list.
         */
        public fun fromLegacy(
            text: String,
            pickedCommands: Set<String> = emptySet(),
            workflowCommand: String? = null,
            legacyAttachments: List<ComposerAttachmentChip> = emptyList(),
            known: KnownCommands = KnownCommands.BUILT_IN,
        ): Pair<ComposerDraft, List<ComposerAttachmentChip>> {
            val parts = mutableListOf<ComposerDraftPart>()
            val seenLeadingLower = mutableSetOf<String>()

            // 1. Optional legacy workflowCommand at the very front
            val workflowRef = workflowCommand?.trim()?.takeIf { it.isNotEmpty() }
                ?.let { ComposerNameRef.fromCommandToken(it, known) }
            if (workflowRef != null) {
                parts.add(ComposerDraftPart.Name(workflowRef))
                seenLeadingLower.add(workflowRef.copyToken.lowercase())
            }

            // 2. Leading commands at the start of text
            var restStart = 0
            if (pickedCommands.isNotEmpty()) {
                val pickedLower = pickedCommands.map { it.lowercase() }.toSet()
                while (restStart < text.length) {
                    val spaceIdx = text.indexOf(' ', startIndex = restStart)
                    if (spaceIdx <= restStart) break
                    val word = text.substring(restStart, spaceIdx)
                    if (word.lowercase() !in pickedLower) break
                    val ref = ComposerNameRef.fromCommandToken(word, known) ?: break
                    if (seenLeadingLower.add(ref.copyToken.lowercase())) {
                        if (parts.isNotEmpty()) parts.add(ComposerDraftPart.Text(" "))
                        parts.add(ComposerDraftPart.Name(ref))
                    }
                    restStart = spaceIdx + 1
                }
            } else {
                // Old saved draft on disk: promote leading known `/command` tokens at the start to names
                val leadingRanges = UserPromptCapsuleParser.leadingSlashCommandRanges(text)
                val leadingKnown = leadingRanges.takeWhile { range ->
                    val token = text.substring(range)
                    token in known
                }
                if (leadingKnown.isNotEmpty()) {
                    for (range in leadingKnown) {
                        val token = text.substring(range)
                        val ref = ComposerNameRef.fromCommandToken(token, known) ?: continue
                        if (seenLeadingLower.add(ref.copyToken.lowercase())) {
                            if (parts.isNotEmpty()) parts.add(ComposerDraftPart.Text(" "))
                            parts.add(ComposerDraftPart.Name(ref))
                        }
                    }
                    val afterLast = leadingKnown.last().last + 1
                    restStart = if (afterLast < text.length && text[afterLast] == ' ') afterLast + 1 else afterLast
                }
            }

            val remainingText = text.substring(restStart)
            if (parts.isNotEmpty()) {
                parts.add(ComposerDraftPart.Text(" "))
            }
            if (remainingText.isNotEmpty()) {
                parts.add(ComposerDraftPart.Text(remainingText))
            }

            // 3. Separate inline mention attachments (go to end) vs above-text attachments (stay above)
            val aboveText = mutableListOf<ComposerAttachmentChip>()
            for (chip in legacyAttachments) {
                val ref = ComposerNameRef.fromAttachmentChip(chip, known)
                if (ref != null) {
                    val lastText = (parts.lastOrNull() as? ComposerDraftPart.Text)?.value
                    val needsSpace = parts.isNotEmpty() && (lastText == null || !lastText.last().isWhitespace())
                    if (needsSpace) parts.add(ComposerDraftPart.Text(" "))
                    parts.add(ComposerDraftPart.Name(ref))
                    parts.add(ComposerDraftPart.Text(" "))
                } else {
                    aboveText.add(chip)
                }
            }

            return of(parts) to aboveText
        }

        /**
         * Builds a [ComposerDraft] + above-text attachments from a sent/queued/failed message
         * (preferring structured [userInputItems] when present, falling back to [UserPromptCapsuleParser]).
         */
        public fun fromMessage(
            message: String,
            userInputItems: List<UserInputItem> = emptyList(),
            attachments: List<ComposerAttachmentChip> = emptyList(),
            known: KnownCommands = KnownCommands.BUILT_IN,
        ): Pair<ComposerDraft, List<ComposerAttachmentChip>> {
            val parts = mutableListOf<ComposerDraftPart>()
            val consumedAddresses = mutableSetOf<String>()
            val consumedLabels = mutableSetOf<String>()

            if (userInputItems.isNotEmpty()) {
                for (item in userInputItems) {
                    if (item.isScopeItem) {
                        val ref = ComposerNameRef.fromUserInputItem(item, known) ?: continue
                        parts.add(ComposerDraftPart.Name(ref))
                        if (ref.address.isNotBlank()) consumedAddresses.add(ref.address.lowercase())
                        consumedLabels.add(ref.label.lowercase())
                        consumedLabels.add(ref.copyToken.lowercase())
                    } else {
                        val t = item.text.orEmpty()
                        if (t.isNotEmpty()) parts.add(ComposerDraftPart.Text(t))
                    }
                }
            } else {
                val trimmed = message.trim()
                if (trimmed.isNotEmpty()) {
                    val parsed = UserPromptCapsuleParser.parse(
                        promptText = trimmed,
                        attachedMentions = attachments.filter { it.isInlineName }.map { it.label },
                        known = known,
                    )
                    for (seg in parsed.segments) {
                        when (seg) {
                            is UserPromptInlineSegment.Text -> parts.add(ComposerDraftPart.Text(seg.value))
                            is UserPromptInlineSegment.Capsule -> {
                                if ((seg.capsule.kind == PromptCapsuleKind.SLASH_COMMAND ||
                                        seg.capsule.kind == PromptCapsuleKind.SKILL) &&
                                    seg.capsule.rawToken !in known
                                ) {
                                    parts.add(ComposerDraftPart.Text(seg.capsule.rawToken))
                                    continue
                                }
                                val matchedChip = attachments.firstOrNull { chip ->
                                    chip.isInlineName && (
                                        chip.label.removePrefix("@").equals(seg.capsule.label, ignoreCase = true) ||
                                            chip.targetUri?.equals(seg.capsule.targetUri, ignoreCase = true) == true
                                        )
                                }
                                val ref = matchedChip?.let { ComposerNameRef.fromAttachmentChip(it, known) }
                                    ?: ComposerNameRef.fromPromptCapsule(seg.capsule)
                                parts.add(ComposerDraftPart.Name(ref))
                                if (ref.address.isNotBlank()) consumedAddresses.add(ref.address.lowercase())
                                consumedLabels.add(ref.label.lowercase())
                                consumedLabels.add(ref.copyToken.lowercase())
                            }
                        }
                    }
                }
            }

            val aboveText = mutableListOf<ComposerAttachmentChip>()
            for (chip in attachments) {
                val ref = ComposerNameRef.fromAttachmentChip(chip, known)
                if (ref != null) {
                    val alreadyInParts = (ref.address.isNotBlank() && ref.address.lowercase() in consumedAddresses) ||
                        ref.label.lowercase() in consumedLabels ||
                        ref.copyToken.lowercase() in consumedLabels
                    if (!alreadyInParts) {
                        val lastText = (parts.lastOrNull() as? ComposerDraftPart.Text)?.value
                        val needsSpace = parts.isNotEmpty() && (lastText == null || !lastText.last().isWhitespace())
                        if (needsSpace) parts.add(ComposerDraftPart.Text(" "))
                        parts.add(ComposerDraftPart.Name(ref))
                    }
                } else {
                    aboveText.add(chip)
                }
            }

            return of(parts) to aboveText
        }

        // ---------------------------------------------------------------------
        // Inline-text editing engine (Android BasicTextField)
        // ---------------------------------------------------------------------

        public fun activeTriggerInInlineText(
            snapshot: InlineTextSnapshot,
            cursor: Int,
        ): ActiveComposerTrigger? {
            if (cursor <= 0 || snapshot.text.isEmpty()) return null
            if (!snapshot.text.contains('/') && !snapshot.text.contains('@')) return null
            val occupied = if (snapshot.spans.isEmpty()) {
                emptySet()
            } else {
                HashSet<Int>(snapshot.spans.size * 4).apply {
                    for (span in snapshot.spans) {
                        for (i in span.start until span.endExclusive) add(i)
                    }
                }
            }
            return findActiveTrigger(snapshot.text, cursor, forbiddenOffsets = occupied)
        }

        public fun pickingInInlineText(
            snapshot: InlineTextSnapshot,
            start: Int,
            endExclusive: Int,
            name: ComposerNameRef,
        ): InlineEditResult {
            val safeStart = start.coerceIn(0, snapshot.text.length)
            val safeEnd = endExclusive.coerceIn(safeStart, snapshot.text.length)
            val suffixText = snapshot.text.substring(safeEnd)
            val needsSpace = !suffixText.startsWith(" ")
            val insertion = name.label + if (needsSpace) " " else ""
            val newText = snapshot.text.substring(0, safeStart) + insertion + suffixText
            val delta = insertion.length - (safeEnd - safeStart)
            val newSpans = mutableListOf<AnchoredComposerName>()
            for (span in snapshot.spans) {
                when {
                    span.endExclusive <= safeStart -> newSpans.add(span)
                    span.start >= safeEnd -> newSpans.add(span.copy(start = span.start + delta, endExclusive = span.endExclusive + delta))
                    else -> Unit // overlapped replaced trigger, dropped
                }
            }
            newSpans.add(AnchoredComposerName(start = safeStart, endExclusive = safeStart + name.label.length, ref = name))
            newSpans.sortBy { it.start }
            val nextSnapshot = InlineTextSnapshot(newText, newSpans)
            val nextCursor = (safeStart + name.label.length + 1).coerceAtMost(newText.length)
            return InlineEditResult(
                draft = fromInlineTextSnapshot(nextSnapshot),
                snapshot = nextSnapshot,
                selectionStart = nextCursor,
                selectionEnd = nextCursor,
            )
        }

        public fun insertingTextInInlineText(
            snapshot: InlineTextSnapshot,
            cursor: Int,
            insertion: String,
        ): InlineEditResult {
            val safeCursor = cursor.coerceIn(0, snapshot.text.length)
            if (insertion.isEmpty()) {
                return InlineEditResult(
                    draft = fromInlineTextSnapshot(snapshot),
                    snapshot = snapshot,
                    selectionStart = safeCursor,
                    selectionEnd = safeCursor,
                )
            }
            val snapped = snapInlineSelection(snapshot.spans, safeCursor, safeCursor, safeCursor, safeCursor).first
            val newText = snapshot.text.substring(0, snapped) + insertion + snapshot.text.substring(snapped)
            val delta = insertion.length
            val newSpans = snapshot.spans.map { span ->
                if (span.start >= snapped) {
                    span.copy(start = span.start + delta, endExclusive = span.endExclusive + delta)
                } else {
                    span
                }
            }
            val nextSnap = InlineTextSnapshot(newText, newSpans)
            val nextCursor = (snapped + delta).coerceIn(0, newText.length)
            return InlineEditResult(
                draft = fromInlineTextSnapshot(nextSnap),
                snapshot = nextSnap,
                selectionStart = nextCursor,
                selectionEnd = nextCursor,
            )
        }

        public fun insertingFromSheetInInlineText(
            snapshot: InlineTextSnapshot,
            cursor: Int?,
            wasTouched: Boolean,
            name: ComposerNameRef,
        ): InlineEditResult {
            val draft = fromInlineTextSnapshot(snapshot)
            val attachCursor = cursor?.let { inlineOffsetToAttachmentOffset(snapshot, it) }
            val result = draft.insertingFromSheetAtAttachmentCursor(name, attachCursor, wasTouched)
            val nextSnap = result.draft.toInlineTextSnapshot()
            val nextInlineCursor = attachmentOffsetToInlineOffset(nextSnap, result.cursor)
            return InlineEditResult(
                draft = result.draft,
                snapshot = nextSnap,
                selectionStart = nextInlineCursor,
                selectionEnd = nextInlineCursor,
            )
        }

        public fun copyTextInInlineText(
            snapshot: InlineTextSnapshot,
            start: Int,
            endExclusive: Int,
        ): String {
            val s = minOf(start, endExclusive).coerceIn(0, snapshot.text.length)
            val e = maxOf(start, endExclusive).coerceIn(s, snapshot.text.length)
            if (s == e) return ""
            val sb = StringBuilder()
            var cursor = s
            for (span in snapshot.spans.sortedBy { it.start }) {
                if (span.endExclusive <= s) continue
                if (span.start >= e) break
                if (span.start > cursor) {
                    sb.append(snapshot.text.substring(cursor, span.start))
                }
                sb.append(span.ref.copyToken)
                cursor = minOf(e, span.endExclusive)
            }
            if (cursor < e) {
                sb.append(snapshot.text.substring(cursor, e))
            }
            return sb.toString()
        }

        /**
         * Core atomic inline-text editor for Android `BasicTextField`:
         * - Pure selection changes snap out of any name's interior (Left/Right jumps over it; tap selects it; range expands to cover it).
         * - Any edit touching a name (e.g. Backspace right behind it) removes or replaces the entire name.
         * - Space or Return right after a known `/command` or `@name` (when `!isComposing`) converts it to a name.
         * - Multi-character paste (when `!isComposing`) converts known tokens into names.
         */
        public fun applyInlineEdit(
            previous: InlineTextSnapshot,
            previousSelectionStart: Int,
            previousSelectionEnd: Int,
            nextText: String,
            nextSelectionStart: Int,
            nextSelectionEnd: Int,
            isComposing: Boolean,
            known: KnownCommands,
            knownRefs: Map<String, ComposerNameRef> = emptyMap(),
        ): InlineEditResult {
            // 1. Pure selection / cursor movement (no text change)
            if (nextText == previous.text) {
                val (snappedStart, snappedEnd) = snapInlineSelection(
                    spans = previous.spans,
                    prevStart = previousSelectionStart,
                    prevEnd = previousSelectionEnd,
                    nextStart = nextSelectionStart,
                    nextEnd = nextSelectionEnd,
                )
                return InlineEditResult(
                    draft = fromInlineTextSnapshot(previous),
                    snapshot = previous,
                    selectionStart = snappedStart,
                    selectionEnd = snappedEnd,
                )
            }

            // 1b. Fast path for plain text without inline names during IME composition or single-char typing/backspace
            if (previous.spans.isEmpty()) {
                val safeNextStart = nextSelectionStart.coerceIn(0, nextText.length)
                val safeNextEnd = nextSelectionEnd.coerceIn(0, nextText.length)
                if (isComposing) {
                    return InlineEditResult(
                        draft = plain(nextText),
                        snapshot = InlineTextSnapshot(nextText, emptyList()),
                        selectionStart = safeNextStart,
                        selectionEnd = safeNextEnd,
                    )
                }
                if (previousSelectionStart == previousSelectionEnd &&
                    nextSelectionStart == nextSelectionEnd &&
                    nextText.length == previous.text.length + 1 &&
                    safeNextStart == previousSelectionStart + 1 &&
                    previousSelectionStart in 0..previous.text.length
                ) {
                    val inserted = nextText[previousSelectionStart]
                    if (inserted != ' ' && inserted != '\n' &&
                        previous.text.regionMatches(0, nextText, 0, previousSelectionStart) &&
                        previous.text.regionMatches(
                            previousSelectionStart,
                            nextText,
                            previousSelectionStart + 1,
                            previous.text.length - previousSelectionStart,
                        )
                    ) {
                        return InlineEditResult(
                            draft = plain(nextText),
                            snapshot = InlineTextSnapshot(nextText, emptyList()),
                            selectionStart = safeNextStart,
                            selectionEnd = safeNextEnd,
                        )
                    }
                }
                if (previousSelectionStart == previousSelectionEnd &&
                    nextSelectionStart == nextSelectionEnd &&
                    nextText.length == previous.text.length - 1 &&
                    safeNextStart == previousSelectionStart - 1 &&
                    safeNextStart in 0..nextText.length &&
                    previous.text.regionMatches(0, nextText, 0, safeNextStart) &&
                    previous.text.regionMatches(
                        previousSelectionStart,
                        nextText,
                        safeNextStart,
                        nextText.length - safeNextStart,
                    )
                ) {
                    return InlineEditResult(
                        draft = plain(nextText),
                        snapshot = InlineTextSnapshot(nextText, emptyList()),
                        selectionStart = safeNextStart,
                        selectionEnd = safeNextEnd,
                    )
                }
            }

            // 2. Compute minimal diff range [diffStart, oldDiffEnd) -> inserted text [diffStart, newDiffEnd)
            val oldText = previous.text
            var prefixLen = 0
            val minLen = minOf(oldText.length, nextText.length)
            while (prefixLen < minLen && oldText[prefixLen] == nextText[prefixLen]) {
                prefixLen += 1
            }
            var suffixLen = 0
            while (suffixLen < (minLen - prefixLen) &&
                oldText[oldText.length - 1 - suffixLen] == nextText[nextText.length - 1 - suffixLen]
            ) {
                suffixLen += 1
            }
            // Prefer attributing edit at previousSelection when ambiguous (e.g. deleting repeated letter)
            val prevMin = minOf(previousSelectionStart, previousSelectionEnd).coerceIn(0, oldText.length)
            val prevMax = maxOf(previousSelectionStart, previousSelectionEnd).coerceIn(prevMin, oldText.length)
            var oldDiffStart = prefixLen
            var oldDiffEnd = oldText.length - suffixLen
            var newDiffEnd = nextText.length - suffixLen
            if (oldDiffStart > prevMin && oldText.length > nextText.length && prevMin == prevMax && prevMin > 0) {
                val deletedLen = oldText.length - nextText.length
                val candidateStart = (prevMin - deletedLen).coerceAtLeast(0)
                if (oldText.removeRange(candidateStart, prevMin) == nextText) {
                    oldDiffStart = candidateStart
                    oldDiffEnd = prevMin
                    newDiffEnd = candidateStart
                }
            }
            val insertedText = nextText.substring(oldDiffStart, newDiffEnd)

            // 3. Expand edit range to consume any touched AnchoredComposerName atomically
            var expandedOldStart = oldDiffStart
            var expandedOldEnd = oldDiffEnd
            for (span in previous.spans) {
                val touchedByDeletion = oldDiffEnd > oldDiffStart && span.start < oldDiffEnd && span.endExclusive > oldDiffStart
                val touchedStrictlyInside = oldDiffEnd == oldDiffStart && oldDiffStart > span.start && oldDiffStart < span.endExclusive
                if (touchedByDeletion || touchedStrictlyInside) {
                    expandedOldStart = minOf(expandedOldStart, span.start)
                    expandedOldEnd = maxOf(expandedOldEnd, span.endExclusive)
                }
            }

            val replacementText = if (insertedText.isNotEmpty() && (expandedOldStart < oldDiffStart || expandedOldEnd > oldDiffEnd)) {
                val suffixOverlap = expandedOldEnd - oldDiffEnd
                val nextRepStart = expandedOldStart.coerceIn(0, nextText.length)
                val nextRepEnd = (newDiffEnd + suffixOverlap).coerceIn(nextRepStart, nextText.length)
                nextText.substring(nextRepStart, nextRepEnd)
            } else {
                insertedText
            }
            val finalText = oldText.substring(0, expandedOldStart) + replacementText + oldText.substring(expandedOldEnd)
            val delta = replacementText.length - (expandedOldEnd - expandedOldStart)
            val updatedSpans = mutableListOf<AnchoredComposerName>()
            for (span in previous.spans) {
                when {
                    span.endExclusive <= expandedOldStart -> updatedSpans.add(span)
                    span.start >= expandedOldEnd -> updatedSpans.add(
                        span.copy(start = span.start + delta, endExclusive = span.endExclusive + delta),
                    )
                    else -> Unit // consumed atomically
                }
            }
            val rawCursor = (expandedOldStart + replacementText.length).coerceIn(0, finalText.length)
            var resultSnap = InlineTextSnapshot(finalText, updatedSpans)
            var cursorStart = if (expandedOldStart != oldDiffStart || expandedOldEnd != oldDiffEnd) {
                rawCursor
            } else {
                nextSelectionStart.coerceIn(0, finalText.length)
            }
            var cursorEnd = if (expandedOldStart != oldDiffStart || expandedOldEnd != oldDiffEnd) {
                rawCursor
            } else {
                nextSelectionEnd.coerceIn(0, finalText.length)
            }

            // 4. While IME is composing Chinese/Pinyin, never turn anything into a name.
            if (!isComposing) {
                // 4a. Single space or Return after a known token -> commit to name
                if (replacementText.length == 1 && (replacementText[0] == ' ' || replacementText[0] == '\n') && cursorStart == cursorEnd) {
                    val committed = commitTypedTokenInInlineSnapshot(resultSnap, cursorStart, known, knownRefs)
                    if (committed != null) {
                        resultSnap = committed.snapshot
                        cursorStart = committed.selectionStart
                        cursorEnd = committed.selectionEnd
                    }
                } else if (replacementText.length > 1) {
                    // 4b. Multi-char paste: turn known `/command` and `@name` tokens inside pasted region into names
                    val pastedParts = parsePastedText(replacementText, known, knownRefs)
                    if (pastedParts.any { it is ComposerDraftPart.Name }) {
                        val pastedSnap = of(pastedParts).toInlineTextSnapshot()
                        val rebuiltText = finalText.substring(0, expandedOldStart) + pastedSnap.text + finalText.substring(expandedOldStart + replacementText.length)
                        val pasteDelta = pastedSnap.text.length - replacementText.length
                        val rebuiltSpans = mutableListOf<AnchoredComposerName>()
                        for (span in resultSnap.spans) {
                            when {
                                span.endExclusive <= expandedOldStart -> rebuiltSpans.add(span)
                                span.start >= expandedOldStart + replacementText.length -> rebuiltSpans.add(
                                    span.copy(start = span.start + pasteDelta, endExclusive = span.endExclusive + pasteDelta),
                                )
                                else -> Unit
                            }
                        }
                        for (pSpan in pastedSnap.spans) {
                            rebuiltSpans.add(
                                pSpan.copy(
                                    start = pSpan.start + expandedOldStart,
                                    endExclusive = pSpan.endExclusive + expandedOldStart,
                                ),
                            )
                        }
                        rebuiltSpans.sortBy { it.start }
                        resultSnap = InlineTextSnapshot(rebuiltText, rebuiltSpans)
                        val afterPaste = (expandedOldStart + pastedSnap.text.length).coerceIn(0, rebuiltText.length)
                        cursorStart = afterPaste
                        cursorEnd = afterPaste
                    }
                }
            }

            return InlineEditResult(
                draft = fromInlineTextSnapshot(resultSnap),
                snapshot = resultSnap,
                selectionStart = cursorStart,
                selectionEnd = cursorEnd,
            )
        }

        // ---------------------------------------------------------------------
        // Internal helpers
        // ---------------------------------------------------------------------

        private fun snapInlineSelection(
            spans: List<AnchoredComposerName>,
            prevStart: Int,
            prevEnd: Int,
            nextStart: Int,
            nextEnd: Int,
        ): Pair<Int, Int> {
            if (spans.isEmpty()) return nextStart to nextEnd
            // Collapsed cursor
            if (nextStart == nextEnd) {
                val pos = nextStart
                val hit = spans.firstOrNull { pos > it.start && pos < it.endExclusive } ?: return nextStart to nextEnd
                // Moved left from right edge -> jump to left edge
                if (prevStart == prevEnd && prevStart == hit.endExclusive) {
                    return hit.start to hit.start
                }
                // Moved right from left edge -> jump to right edge
                if (prevStart == prevEnd && prevStart == hit.start) {
                    return hit.endExclusive to hit.endExclusive
                }
                // Tapped inside -> select all of the name
                return hit.start to hit.endExclusive
            }
            // Range selection -> expand to cover any partially overlapped name
            var lo = minOf(nextStart, nextEnd)
            var hi = maxOf(nextStart, nextEnd)
            var changed = true
            while (changed) {
                changed = false
                for (span in spans) {
                    if (span.start < hi && span.endExclusive > lo) {
                        if (span.start < lo) {
                            lo = span.start
                            changed = true
                        }
                        if (span.endExclusive > hi) {
                            hi = span.endExclusive
                            changed = true
                        }
                    }
                }
            }
            return if (nextStart <= nextEnd) lo to hi else hi to lo
        }

        private fun commitTypedTokenInInlineSnapshot(
            snapshot: InlineTextSnapshot,
            cursorAfterDelimiter: Int,
            known: KnownCommands,
            knownRefs: Map<String, ComposerNameRef>,
        ): InlineEditResult? {
            if (cursorAfterDelimiter <= 1 || cursorAfterDelimiter > snapshot.text.length) return null
            val delimiter = snapshot.text[cursorAfterDelimiter - 1]
            if (delimiter != ' ' && delimiter != '\n') return null
            val wordEnd = cursorAfterDelimiter - 1
            // Ensure wordEnd doesn't overlap an existing span
            if (snapshot.spans.any { wordEnd > it.start && wordEnd <= it.endExclusive }) return null
            var wordStart = wordEnd
            while (wordStart > 0 && !snapshot.text[wordStart - 1].isWhitespace()) {
                if (snapshot.spans.any { (wordStart - 1) in it.start until it.endExclusive }) break
                wordStart -= 1
            }
            if (wordStart >= wordEnd) return null
            val word = snapshot.text.substring(wordStart, wordEnd)
            val ref = resolveTypedToken(word, known, knownRefs) ?: return null
            val newText = snapshot.text.substring(0, wordStart) + ref.label + snapshot.text.substring(wordEnd)
            val delta = ref.label.length - (wordEnd - wordStart)
            val newSpans = snapshot.spans.map { span ->
                if (span.start >= wordEnd) {
                    span.copy(start = span.start + delta, endExclusive = span.endExclusive + delta)
                } else {
                    span
                }
            }.toMutableList()
            newSpans.add(AnchoredComposerName(start = wordStart, endExclusive = wordStart + ref.label.length, ref = ref))
            newSpans.sortBy { it.start }
            val nextSnap = InlineTextSnapshot(newText, newSpans)
            val nextCursor = (wordStart + ref.label.length + 1).coerceAtMost(newText.length)
            return InlineEditResult(
                draft = fromInlineTextSnapshot(nextSnap),
                snapshot = nextSnap,
                selectionStart = nextCursor,
                selectionEnd = nextCursor,
            )
        }

        private fun findActiveTrigger(
            text: String,
            cursor: Int,
            forbiddenOffsets: Set<Int>,
        ): ActiveComposerTrigger? {
            val safeCursor = cursor.coerceIn(0, text.length)
            if (safeCursor == 0) return null
            // Walk back to start of word at cursor, stopping at whitespace or an existing inline name
            var start = safeCursor
            while (start > 0) {
                val prevIdx = start - 1
                if (prevIdx in forbiddenOffsets || text[prevIdx].isWhitespace() || text[prevIdx] == ATTACHMENT_CHAR) break
                start -= 1
            }
            if (start >= safeCursor) return null
            val first = text[start]
            if (first != '/' && first != '@') return null
            // Must be at start of text, after whitespace, or after an inline name
            if (start > 0) {
                val before = start - 1
                if (before !in forbiddenOffsets && !text[before].isWhitespace() && text[before] != ATTACHMENT_CHAR) {
                    return null
                }
            }
            // Extend end to end of word (so typing in middle of text highlights full token at cursor)
            var end = safeCursor
            while (end < text.length && end !in forbiddenOffsets && !text[end].isWhitespace() && text[end] != ATTACHMENT_CHAR) {
                end += 1
            }
            val tokenUpToCursor = text.substring(start, safeCursor)
            return if (first == '/') {
                // Reject paths containing a second `/`
                if (tokenUpToCursor.indexOf('/', startIndex = 1) >= 0) return null
                ActiveComposerTrigger.Slash(
                    query = text.substring(start + 1, safeCursor),
                    start = start,
                    endExclusive = end,
                )
            } else {
                ActiveComposerTrigger.Mention(
                    query = text.substring(start + 1, safeCursor),
                    start = start,
                    endExclusive = end,
                )
            }
        }

        private fun resolveTypedToken(
            word: String,
            known: KnownCommands,
            knownRefs: Map<String, ComposerNameRef>,
        ): ComposerNameRef? {
            if (word.length < 2) return null
            if (word.startsWith("/")) {
                if (word.indexOf('/', startIndex = 1) >= 0) return null
                val exact = knownRefs[word.lowercase()]
                if (exact != null) return exact
                if (word in known) return ComposerNameRef.fromCommandToken(word, known)
                return null
            }
            if (word.startsWith("@")) {
                val keyWithAt = word.lowercase()
                val keyWithoutAt = word.drop(1).lowercase()
                return knownRefs[keyWithAt] ?: knownRefs[keyWithoutAt]
            }
            return null
        }

        internal fun parsePastedText(
            text: String,
            known: KnownCommands,
            knownRefs: Map<String, ComposerNameRef>,
        ): List<ComposerDraftPart> {
            if (text.isEmpty()) return emptyList()
            val parts = mutableListOf<ComposerDraftPart>()
            val trailingPunct = setOf(',', '.', ';', '!', '?', ')', ']', '}')
            var i = 0
            var plainStart = 0
            while (i < text.length) {
                val ch = text[i]
                val atBoundary = i == 0 || text[i - 1].isWhitespace()
                if (atBoundary && (ch == '/' || ch == '@')) {
                    var end = i + 1
                    while (end < text.length && !text[end].isWhitespace()) end += 1
                    var candidateEnd = end
                    var resolved = resolveTypedToken(text.substring(i, candidateEnd), known, knownRefs)
                    if (resolved == null) {
                        while (candidateEnd > i + 1 && text[candidateEnd - 1] in trailingPunct) {
                            candidateEnd -= 1
                        }
                        if (candidateEnd > i + 1 && candidateEnd < end) {
                            resolved = resolveTypedToken(text.substring(i, candidateEnd), known, knownRefs)
                        }
                    }
                    if (resolved != null) {
                        if (i > plainStart) parts.add(ComposerDraftPart.Text(text.substring(plainStart, i)))
                        parts.add(ComposerDraftPart.Name(resolved))
                        plainStart = candidateEnd
                        i = candidateEnd
                        continue
                    }
                    i = end
                } else {
                    i += 1
                }
            }
            if (plainStart < text.length) {
                parts.add(ComposerDraftPart.Text(text.substring(plainStart)))
            }
            return parts
        }

        private fun sliceAttachment(
            snap: AttachmentSlotSnapshot,
            start: Int,
            endExclusive: Int,
        ): ComposerDraft {
            val subText = snap.text.substring(start, endExclusive)
            val subMap = LinkedHashMap<Int, ComposerNameRef>()
            for ((offset, ref) in snap.namesByOffset) {
                if (offset in start until endExclusive) {
                    subMap[offset - start] = ref
                }
            }
            return fromAttachmentSnapshot(subText, subMap)
        }

        private fun leadingCommandInsertOffset(snap: AttachmentSlotSnapshot): Int {
            var pos = 0
            var afterLastCommand = 0
            while (pos < snap.text.length) {
                if (snap.text[pos] == ' ' || snap.text[pos] == '\t') {
                    pos += 1
                    continue
                }
                val ref = snap.namesByOffset[pos]
                if (snap.text[pos] == ATTACHMENT_CHAR && ref != null && ref.isCommandOrSkill) {
                    pos += 1
                    afterLastCommand = pos
                    continue
                }
                break
            }
            return afterLastCommand
        }

        private fun inlineOffsetToAttachmentOffset(snapshot: InlineTextSnapshot, inlineOffset: Int): Int {
            var attachOffset = 0
            var i = 0
            val target = inlineOffset.coerceIn(0, snapshot.text.length)
            val sorted = snapshot.spans.sortedBy { it.start }
            for (span in sorted) {
                if (span.start >= target) break
                attachOffset += (span.start - i)
                if (target <= span.endExclusive) {
                    return attachOffset + if (target == span.endExclusive) 1 else 0
                }
                attachOffset += 1
                i = span.endExclusive
            }
            return attachOffset + (target - i)
        }

        private fun attachmentOffsetToInlineOffset(snapshot: InlineTextSnapshot, attachOffset: Int): Int {
            var remaining = attachOffset.coerceAtLeast(0)
            var inlinePos = 0
            val sorted = snapshot.spans.sortedBy { it.start }
            for (span in sorted) {
                val plainLen = span.start - inlinePos
                if (remaining <= plainLen) {
                    return inlinePos + remaining
                }
                remaining -= plainLen
                inlinePos = span.start
                if (remaining == 0) return inlinePos
                remaining -= 1
                inlinePos = span.endExclusive
            }
            return (inlinePos + remaining).coerceAtMost(snapshot.text.length)
        }
    }
}
