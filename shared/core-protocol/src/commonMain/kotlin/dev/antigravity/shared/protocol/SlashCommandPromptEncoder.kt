package dev.antigravity.shared.protocol

import dev.antigravity.shared.model.ComposerAttachmentChip
import dev.antigravity.shared.model.ComposerNameRef
import dev.antigravity.shared.model.PromptCapsuleKind
import dev.antigravity.shared.model.RemoteFolderPathUtils
import dev.antigravity.shared.model.SlashCommandCategory
import dev.antigravity.shared.model.SlashCommandExecutionKind
import dev.antigravity.shared.model.SlashCommandItem
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

/**
 * Result of tokenizing a user prompt around known `/command` and skill invocations into
 * upstream `exa.cortex_pb.TextOrScopeItem` JSON objects.
 */
public data class EncodedSlashCommandPrompt(
    public val items: List<JsonObject>,
    public val matchedCommandNamesLowercase: Set<String>,
)

/**
 * Pure KMP encoder converting inline `/command` and `/skill` tokens plus attached
 * `SKILL`/`WORKFLOW` chips into structured `SlashCommandScopeItem` JSON entries for
 * `SendUserCascadeMessage.items` (matching Antigravity Desktop `language_server`).
 */
public object SlashCommandPromptEncoder {
    private val TRAILING_PUNCTUATION: Set<Char> = setOf(',', '.', ';', '!', '?', ')', ']', '}')

    /**
     * Fast pre-check returning `true` when [message] contains at least one candidate single-segment
     * `/token` at start-of-string or immediately after whitespace (rejecting paths like `/a/b` or `foo/bar`).
     */
    public fun containsPotentialSlashCommand(message: String): Boolean =
        candidateTokens(message).any()

    /**
     * True when [message] holds a `/token` that is in none of [knownSlashCommands], e.g. a skill whose
     * catalog is still loading.
     */
    public fun containsUnknownSlashCommand(
        message: String,
        knownSlashCommands: List<SlashCommandItem>,
    ): Boolean {
        val known = knownSlashCommands
            .flatMapTo(mutableSetOf()) { item -> (item.aliases + item.command).map { it.lowercase() } }
        return candidateTokens(message).any { token ->
            val name = token.lowercase()
            name !in known && name.trimEnd { it in TRAILING_PUNCTUATION } !in known
        }
    }

    private fun candidateTokens(message: String): Sequence<String> = sequence {
        var i = 0
        while (i < message.length) {
            if (message[i] == '/' && (i == 0 || message[i - 1].isWhitespace())) {
                var end = i + 1
                while (end < message.length && !message[end].isWhitespace()) {
                    end += 1
                }
                val token = message.substring(i, end)
                if (token.length >= 2 && token.indexOf('/', startIndex = 1) < 0) {
                    yield(token)
                }
                i = end
            } else {
                i += 1
            }
        }
    }

    /**
     * Tokenizes [message] around matched `/command` tokens from [knownSlashCommands] (excluding
     * `CLIENT_ACTION` and `POCKET_ION` commands) into interleaved `{"text": ...}` and
     * `{"item": {"slashCommand": {"info": {...}}}}` JSON objects.
     *
     * If no command matches, returns a single `[{"text": message}]` entry unchanged.
     */
    public fun encode(
        message: String,
        knownSlashCommands: List<SlashCommandItem>,
    ): EncodedSlashCommandPrompt {
        val lookup = buildLookupMap(knownSlashCommands)
        if (lookup.isEmpty() || message.isEmpty()) {
            return EncodedSlashCommandPrompt(
                items = listOf(buildJsonObject { put("text", message) }),
                matchedCommandNamesLowercase = emptySet(),
            )
        }

        val outItems = mutableListOf<JsonObject>()
        val matchedNames = mutableSetOf<String>()
        var cursor = 0
        var i = 0

        while (i < message.length) {
            if (message[i] == '/' && (i == 0 || message[i - 1].isWhitespace())) {
                var tokenEnd = i + 1
                while (tokenEnd < message.length && !message[tokenEnd].isWhitespace()) {
                    tokenEnd += 1
                }
                val rawToken = message.substring(i, tokenEnd)
                if (rawToken.length >= 2 && rawToken.indexOf('/', startIndex = 1) < 0) {
                    val exactKey = rawToken.substring(1).lowercase()
                    var matched = lookup[exactKey]
                    var matchedEnd = tokenEnd
                    if (matched == null) {
                        var trimmedEnd = tokenEnd
                        while (trimmedEnd > i + 1 && message[trimmedEnd - 1] in TRAILING_PUNCTUATION) {
                            trimmedEnd -= 1
                        }
                        if (trimmedEnd < tokenEnd && trimmedEnd > i + 1) {
                            val candidateKey = message.substring(i + 1, trimmedEnd).lowercase()
                            val candidate = lookup[candidateKey]
                            if (candidate != null) {
                                matched = candidate
                                matchedEnd = trimmedEnd
                            }
                        }
                    }
                    if (matched != null) {
                        if (i > cursor) {
                            outItems.add(buildJsonObject { put("text", message.substring(cursor, i)) })
                        }
                        outItems.add(buildSlashCommandScopeItem(matched))
                        matchedNames.add(message.substring(i + 1, matchedEnd).lowercase())
                        matchedNames.add(matched.command.trim().removePrefix("/").lowercase())
                        matched.wireName?.trim()?.removePrefix("/")?.lowercase()?.takeIf { it.isNotEmpty() }?.let {
                            matchedNames.add(it)
                        }
                        cursor = matchedEnd
                        i = matchedEnd
                        continue
                    }
                }
                i = tokenEnd
            } else {
                i += 1
            }
        }

        if (matchedNames.isEmpty()) {
            return EncodedSlashCommandPrompt(
                items = listOf(buildJsonObject { put("text", message) }),
                matchedCommandNamesLowercase = emptySet(),
            )
        }

        if (cursor < message.length) {
            outItems.add(buildJsonObject { put("text", message.substring(cursor)) })
        }

        return EncodedSlashCommandPrompt(
            items = outItems,
            matchedCommandNamesLowercase = matchedNames,
        )
    }

    /**
     * Builds a single `TextOrScopeItem` JSON object representing [item] as a `SlashCommandScopeItem`.
     */
    public fun buildSlashCommandScopeItem(item: SlashCommandItem): JsonObject {
        val wireName = item.wireName?.trim()?.removePrefix("/")?.takeIf { it.isNotEmpty() }
            ?: item.command.trim().removePrefix("/")
        val slashType = item.slashCommandType?.trim()?.takeIf { it.isNotEmpty() }
            ?: if (item.isSkillSection) "SLASH_COMMAND_TYPE_SKILL" else "SLASH_COMMAND_TYPE_SYSTEM"
        val resolvedText = item.resolvedModelFacingText()
        val defPath = item.definitionPath?.trim()?.takeIf { it.isNotEmpty() }
        val displayName = item.title.trim().takeIf { it.isNotEmpty() }
        return buildScopeItemJson(
            wireName = wireName,
            slashType = slashType,
            modelFacingText = resolvedText,
            definitionPath = defPath,
            displayName = displayName,
        )
    }

    /**
     * Builds an enriched `SlashCommandScopeItem` JSON object for an inline [ComposerNameRef]
     * (command, skill, workflow, or MCP prompt), looking up live wire metadata from [knownSlashCommands].
     */
    public fun buildNameSlashCommandScopeItem(
        ref: ComposerNameRef,
        knownSlashCommands: List<SlashCommandItem> = emptyList(),
    ): JsonObject? {
        val labelName = ref.label.trim().removePrefix("/").removePrefix("@").trim()
        val rawAddr = ref.address.trim()
        val cmdName = labelName.ifEmpty { rawAddr.removePrefix("/").trim() }
        if (cmdName.isEmpty()) return null

        val lookup = buildLookupMap(knownSlashCommands)
        val matched = lookup[cmdName.lowercase()]
            ?: rawAddr.takeIf { it.isNotEmpty() && !it.contains('/') }?.lowercase()?.let { lookup[it] }
        val wireName = matched?.wireName?.trim()?.removePrefix("/")?.takeIf { it.isNotEmpty() }
            ?: matched?.command?.trim()?.removePrefix("/")?.takeIf { it.isNotEmpty() }
            ?: cmdName
        val slashType = matched?.slashCommandType?.trim()?.takeIf { it.isNotEmpty() }
            ?: if (ref.kind == PromptCapsuleKind.SKILL || matched?.isSkillSection == true) {
                "SLASH_COMMAND_TYPE_SKILL"
            } else {
                "SLASH_COMMAND_TYPE_SYSTEM"
            }
        val defPath = matched?.definitionPath?.trim()?.takeIf { it.isNotEmpty() }
            ?: normalizePathLikeUri(rawAddr)
        val resolvedText = matched?.resolvedModelFacingText()
            ?: if (slashType == "SLASH_COMMAND_TYPE_SKILL" && !defPath.isNullOrBlank()) {
                "<SKILL>The user requested you read and use the \"$wireName\" skill. The path to the skill file is:\n$defPath</SKILL>"
            } else {
                null
            }
        val displayName = matched?.title?.trim()?.takeIf { it.isNotEmpty() }
            ?: labelName.takeIf { it.isNotEmpty() }

        return buildScopeItemJson(
            wireName = wireName,
            slashType = slashType,
            modelFacingText = resolvedText,
            definitionPath = defPath,
            displayName = displayName,
        )
    }

    /**
     * Builds an enriched `SlashCommandScopeItem` JSON object for an attached `SKILL` or `WORKFLOW`
     * chip, returning `null` if the command was already encoded inline (deduplication).
     */
    public fun buildAttachmentSlashCommandScopeItem(
        chip: ComposerAttachmentChip,
        knownSlashCommands: List<SlashCommandItem> = emptyList(),
        alreadyIncludedCommandNamesLowercase: Set<String> = emptySet(),
    ): JsonObject? {
        val labelName = chip.label.trim().removePrefix("/").removePrefix("@").trim()
        val rawUri = chip.targetUri?.trim().orEmpty()
        val cmdName = labelName.ifEmpty { rawUri.removePrefix("/").trim() }
        if (cmdName.isEmpty()) return null

        val lookup = buildLookupMap(knownSlashCommands)
        val matched = lookup[cmdName.lowercase()]
        val wireName = matched?.wireName?.trim()?.removePrefix("/")?.takeIf { it.isNotEmpty() }
            ?: matched?.command?.trim()?.removePrefix("/")?.takeIf { it.isNotEmpty() }
            ?: cmdName

        if (cmdName.lowercase() in alreadyIncludedCommandNamesLowercase ||
            wireName.lowercase() in alreadyIncludedCommandNamesLowercase
        ) {
            return null
        }

        val slashType = matched?.slashCommandType?.trim()?.takeIf { it.isNotEmpty() }
            ?: if (chip.kind == ComposerAttachmentChip.Kind.SKILL || matched?.isSkillSection == true) {
                "SLASH_COMMAND_TYPE_SKILL"
            } else {
                "SLASH_COMMAND_TYPE_SYSTEM"
            }
        val defPath = matched?.definitionPath?.trim()?.takeIf { it.isNotEmpty() }
            ?: normalizePathLikeUri(rawUri)
        val resolvedText = matched?.resolvedModelFacingText()
            ?: if (slashType == "SLASH_COMMAND_TYPE_SKILL" && !defPath.isNullOrBlank()) {
                "<SKILL>The user requested you read and use the \"$wireName\" skill. The path to the skill file is:\n$defPath</SKILL>"
            } else {
                null
            }
        val displayName = matched?.title?.trim()?.takeIf { it.isNotEmpty() }
            ?: labelName.takeIf { it.isNotEmpty() }

        return buildScopeItemJson(
            wireName = wireName,
            slashType = slashType,
            modelFacingText = resolvedText,
            definitionPath = defPath,
            displayName = displayName,
        )
    }

    /** Extracts the lowercase `info.name` from a `SlashCommandScopeItem` JSON entry for deduplication. */
    public fun extractWireNameLowercase(scopeItem: JsonObject): String? {
        val itemObj = scopeItem["item"] as? JsonObject ?: return null
        val slashObj = itemObj["slashCommand"] as? JsonObject ?: return null
        val infoObj = slashObj["info"] as? JsonObject ?: return null
        val name = (infoObj["name"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
        return name.takeIf { it.isNotEmpty() }?.lowercase()
    }

    private fun buildScopeItemJson(
        wireName: String,
        slashType: String,
        modelFacingText: String?,
        definitionPath: String?,
        displayName: String?,
    ): JsonObject = buildJsonObject {
        put("item", buildJsonObject {
            put("slashCommand", buildJsonObject {
                put("info", buildJsonObject {
                    put("name", wireName)
                    put("type", slashType)
                    if (!modelFacingText.isNullOrBlank()) {
                        put("modelFacingText", modelFacingText)
                    }
                    if (!definitionPath.isNullOrBlank()) {
                        put("definitionPath", definitionPath)
                    }
                    if (!displayName.isNullOrBlank()) {
                        put("displayName", displayName)
                    }
                })
            })
        })
    }

    private fun buildLookupMap(knownSlashCommands: List<SlashCommandItem>): Map<String, SlashCommandItem> {
        if (knownSlashCommands.isEmpty()) return emptyMap()
        val lookup = mutableMapOf<String, SlashCommandItem>()

        fun register(rawKey: String?, candidate: SlashCommandItem) {
            val key = rawKey?.trim()?.removePrefix("/")?.lowercase().orEmpty()
            if (key.isEmpty()) return
            val existing = lookup[key]
            if (existing == null) {
                lookup[key] = candidate
            } else {
                val needsPath = existing.definitionPath.isNullOrBlank() && !candidate.definitionPath.isNullOrBlank()
                val needsText = existing.modelFacingText.isNullOrBlank() && !candidate.modelFacingText.isNullOrBlank()
                val needsType = existing.slashCommandType.isNullOrBlank() && !candidate.slashCommandType.isNullOrBlank()
                val needsWire = existing.wireName.isNullOrBlank() && !candidate.wireName.isNullOrBlank()
                if (needsPath || needsText || needsType || needsWire) {
                    lookup[key] = existing.copy(
                        definitionPath = existing.definitionPath?.takeIf { it.isNotBlank() } ?: candidate.definitionPath,
                        modelFacingText = existing.modelFacingText?.takeIf { it.isNotBlank() } ?: candidate.modelFacingText,
                        slashCommandType = existing.slashCommandType?.takeIf { it.isNotBlank() } ?: candidate.slashCommandType,
                        wireName = existing.wireName?.takeIf { it.isNotBlank() } ?: candidate.wireName,
                    )
                }
            }
        }

        for (item in knownSlashCommands) {
            if (item.executionKind == SlashCommandExecutionKind.CLIENT_ACTION) continue
            if (item.category == SlashCommandCategory.POCKET_ION) continue
            register(item.command, item)
            register(item.wireName, item)
            for (alias in item.aliases) {
                register(alias, item)
            }
        }
        return lookup
    }

    private fun normalizePathLikeUri(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        if (trimmed.startsWith("file://", ignoreCase = true)) {
            return RemoteFolderPathUtils.fileUriToPath(trimmed).takeIf { it.isNotBlank() && it != "/" }
        }
        if (trimmed.startsWith("/")) {
            return trimmed
        }
        if (trimmed.length >= 3 && trimmed[0].isLetter() && trimmed[1] == ':' && (trimmed[2] == '\\' || trimmed[2] == '/')) {
            return trimmed
        }
        return null
    }
}
