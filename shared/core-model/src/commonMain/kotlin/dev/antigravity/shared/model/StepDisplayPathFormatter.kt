package dev.antigravity.shared.model

/**
 * Parsed metadata for an Antigravity agent step file under `…/brain/<id>/…/steps/<N>/<file>`.
 */
public data class AgentStepFileReference(
    public val fileName: String,
    public val stepNumber: Int,
)

/**
 * Structured parts for formatting a file read step row (verb regular, object medium, optional meta).
 */
public data class ReadStepDisplayParts(
    public val verb: String,
    public val objectText: String,
    public val metaSuffix: String?,
    public val isAgentStepFile: Boolean,
)

/**
 * Shared display-path formatting and sanitization for chat process rows, tool summaries,
 * and command lines (`v2-ds-process-weight`).
 *
 * Parity with iOS `StepDisplayPathFormatter` in `AntigravityData`:
 * - Never render a raw `file://` URL or `/Users/<name>` / `/home/<name>` home path.
 * - Workspace files render relative to the workspace root.
 * - Files outside the workspace collapse the user's home prefix to `~/…`.
 * - Agent brain step files (`…/brain/<id>/…/steps/52/output.txt`) render as
 *   `"Read output.txt · step 52"` (zh: `"读取 output.txt · 第 52 步"`).
 */
public object StepDisplayPathFormatter {

    private val inlinePathRegex = Regex(
        pattern = """file://[^\s"'`<>)\]]+|(?<![A-Za-z0-9_~])/(?:Users|home)/[^/\s"'`<>)\]]+(?:/[^\s"'`<>)\]]*)?""",
        option = RegexOption.IGNORE_CASE,
    )

    public fun cleanDisplayPath(
        raw: String,
        workspacePath: String? = null,
    ): String {
        val stripped = stripFileSchemeAndDecode(raw)
        if (stripped.isEmpty()) return ""

        if (!workspacePath.isNullOrBlank()) {
            val cleanWorkspace = stripFileSchemeAndDecode(workspacePath).trimEnd('/')
            if (cleanWorkspace.isNotEmpty()) {
                if (stripped == cleanWorkspace) return "."
                val prefix = "$cleanWorkspace/"
                if (stripped.startsWith(prefix)) {
                    return stripped.removePrefix(prefix)
                }
            }
        }

        return collapseHomeDirectoryPrefix(stripped)
    }

    public fun parseAgentStepFile(raw: String): AgentStepFileReference? {
        val stripped = stripFileSchemeAndDecode(raw)
        if (stripped.isEmpty()) return null
        val components = stripped.split('/').filter { it.isNotEmpty() }
        if (components.size < 5) return null

        val brainIdx = components.indexOfFirst { it.equals("brain", ignoreCase = true) }
        if (brainIdx < 0 || brainIdx + 1 >= components.size) return null

        for (idx in (brainIdx + 2) until (components.size - 2)) {
            if (components[idx].equals("steps", ignoreCase = true)) {
                val stepNum = components[idx + 1].toIntOrNull()
                if (stepNum != null && stepNum >= 0) {
                    val fileName = components.last().trim()
                    if (fileName.isNotEmpty()) {
                        return AgentStepFileReference(fileName = fileName, stepNumber = stepNum)
                    }
                }
            }
        }
        return null
    }

    public fun formatAgentStepFileLabel(
        raw: String,
        isChinese: Boolean = false,
    ): String? {
        val ref = parseAgentStepFile(raw) ?: return null
        return if (isChinese) {
            "读取 ${ref.fileName} · 第 ${ref.stepNumber} 步"
        } else {
            "Read ${ref.fileName} · step ${ref.stepNumber}"
        }
    }

    public fun formatReadStepParts(
        uri: String,
        fallbackFileName: String,
        isDirectory: Boolean = false,
        workspacePath: String? = null,
        isChinese: Boolean = false,
    ): ReadStepDisplayParts {
        val agentRef = parseAgentStepFile(uri)
        if (agentRef != null) {
            return ReadStepDisplayParts(
                verb = if (isChinese) "读取" else "Read",
                objectText = agentRef.fileName,
                metaSuffix = if (isChinese) "第 ${agentRef.stepNumber} 步" else "step ${agentRef.stepNumber}",
                isAgentStepFile = true,
            )
        }
        val cleaned = cleanDisplayPath(uri, workspacePath = workspacePath)
        val target = cleaned.ifEmpty { cleanDisplayPath(fallbackFileName, workspacePath = workspacePath) }
        val verb = when {
            isDirectory -> if (isChinese) "列出" else "Listed"
            else -> if (isChinese) "读取" else "Read"
        }
        return ReadStepDisplayParts(
            verb = verb,
            objectText = target,
            metaSuffix = null,
            isAgentStepFile = false,
        )
    }

    public fun sanitizeDisplayText(
        text: String,
        workspacePath: String? = null,
        isChinese: Boolean = false,
    ): String {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return text

        if (!trimmed.contains(' ')) {
            formatAgentStepFileLabel(trimmed, isChinese = isChinese)?.let { return it }
        }

        val matches = inlinePathRegex.findAll(text).toList()
        if (matches.isEmpty()) return text

        val sb = StringBuilder(text.length)
        var cursor = 0
        for (match in matches) {
            if (match.range.first > cursor) {
                sb.append(text.substring(cursor, match.range.first))
            }
            val token = match.value
            val isWholeString = match.range.first == 0 && match.range.last == text.lastIndex
            val replacement = if (isWholeString) {
                formatAgentStepFileLabel(token, isChinese = isChinese)
                    ?: cleanDisplayPath(token, workspacePath = workspacePath)
            } else {
                cleanDisplayPath(token, workspacePath = workspacePath)
            }
            sb.append(replacement)
            cursor = match.range.last + 1
        }
        if (cursor < text.length) {
            sb.append(text.substring(cursor))
        }
        return sb.toString()
    }

    private fun stripFileSchemeAndDecode(raw: String): String {
        var s = raw.trim()
        if (s.startsWith("file://", ignoreCase = true)) {
            s = s.substring("file://".length)
        }
        return percentDecodeUtf8(s)
    }

    private fun collapseHomeDirectoryPrefix(path: String): String {
        for (root in listOf("/Users/", "/home/")) {
            if (path.startsWith(root)) {
                val afterRoot = path.substring(root.length)
                val slashIdx = afterRoot.indexOf('/')
                return if (slashIdx >= 0) {
                    val remainder = afterRoot.substring(slashIdx + 1)
                    if (remainder.isEmpty()) "~" else "~/$remainder"
                } else if (afterRoot.isNotEmpty()) {
                    "~"
                } else {
                    path
                }
            }
        }
        return path
    }

    private fun percentDecodeUtf8(input: String): String {
        if (!input.contains('%')) return input
        val bytes = ByteArray(input.length * 4)
        var outLen = 0
        var i = 0
        while (i < input.length) {
            val c = input[i]
            if (c == '%' && i + 2 < input.length) {
                val hi = input[i + 1].digitToIntOrNull(16)
                val lo = input[i + 2].digitToIntOrNull(16)
                if (hi != null && lo != null) {
                    bytes[outLen++] = ((hi shl 4) or lo).toByte()
                    i += 3
                    continue
                }
            }
            val encoded = c.toString().encodeToByteArray()
            for (b in encoded) {
                bytes[outLen++] = b
            }
            i += 1
        }
        return bytes.decodeToString(0, outLen)
    }
}
