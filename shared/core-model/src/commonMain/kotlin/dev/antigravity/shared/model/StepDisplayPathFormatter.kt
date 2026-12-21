package dev.antigravity.shared.model

/**
 * Single-sentence process step presentation matching Antigravity desktop (`v2-ds-process-weight`).
 * When [monoCommandFallback] is non-null (a `run_command` without `toolSummary`), the UI renders
 * `"Ran "` (zh `"运行 "`) followed by [monoCommandFallback] in monospace.
 */
public data class StepSentence(
    public val text: String,
    public val monoCommandFallback: String? = null,
)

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
        if (brainIdx < 0) return null

        val searchStart = brainIdx + 2
        val searchEnd = components.size - 2
        if (searchStart >= searchEnd) return null

        for (idx in searchStart until searchEnd) {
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
        if (ref.fileName == "output.txt") return if (isChinese) "读取之前命令的输出" else "Read an earlier command’s output"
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
            if (agentRef.fileName == "output.txt") return ReadStepDisplayParts(
                verb = if (isChinese) "读取" else "Read",
                objectText = if (isChinese) "之前命令的输出" else "an earlier command’s output",
                metaSuffix = null, isAgentStepFile = true,
            )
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
            isDirectory -> if (isChinese) "浏览" else "Explored"
            else -> if (isChinese) "读取" else "Read"
        }
        return ReadStepDisplayParts(
            verb = verb,
            objectText = target,
            metaSuffix = null,
            isAgentStepFile = false,
        )
    }

    /**
     * Formats a step into one plain grey sentence (`v2-ds-process-weight` & `v2-ds-turn-expanded`):
     * our verb (`Ran` / `Read` / `Edited` / `Searched` / `Explored` / `Thought for Ns`;
     * zh `运行` / `读取` / `编辑` / `搜索` / `浏览` / `思考 Ns`) + the tool's summary/target.
     * Fallback when a `run_command` has no `toolSummary`: `"Ran "` + command in mono.
     */
    public fun outputSource(step: CascadeStep, steps: List<CascadeStep>): String? {
        if (step.activityLabel != null) return null
        val ref = parseAgentStepFile(step.viewFile?.fileUri ?: return null) ?: return null
        if (ref.fileName != "output.txt" || ref.stepNumber >= step.stepIndex) return null
        val command = steps.lastOrNull { it.cascadeId == step.cascadeId && it.stepIndex == ref.stepNumber }?.runCommand ?: return null
        return formatCommandOutputSource(command.commandLine)
    }

    /** O(1) lookup variant backed by a precomputed `stepIndex -> CascadeStep` map for list rendering. */
    public fun outputSource(step: CascadeStep, stepsByIndex: Map<Int, CascadeStep>): String? {
        if (step.activityLabel != null) return null
        val ref = parseAgentStepFile(step.viewFile?.fileUri ?: return null) ?: return null
        if (ref.fileName != "output.txt" || ref.stepNumber >= step.stepIndex) return null
        val matched = stepsByIndex[ref.stepNumber] ?: return null
        if (matched.cascadeId != step.cascadeId) return null
        val command = matched.runCommand ?: return null
        return formatCommandOutputSource(command.commandLine)
    }

    private fun formatCommandOutputSource(commandLine: String): String? {
        val words = commandLine.trim().split(Regex("\\s+"), limit = 3)
        val name = words.first().substringAfterLast('/')
        if (name.isBlank() || !name.all { it.isLetterOrDigit() || it in "._-" }) return null
        val sub = words.getOrNull(1)
        return if (name in listOf("go", "git", "gh", "swift", "npm", "cargo") && sub != null &&
            !sub.startsWith("-") && sub.all { it.isLetter() || it == '-' }) "$name $sub".take(32) else name.take(32)
    }

    public fun stepSentence(
        step: CascadeStep,
        workspacePath: String? = null,
        isChinese: Boolean = false,
    ): StepSentence {
        val cmd = step.runCommand
        if (cmd != null) {
            val rawSummary = (step.activityLabel ?: cmd.summary)?.trim()
            if (!rawSummary.isNullOrEmpty() && rawSummary != cmd.commandLine.trim()) {
                val cleanSummary = sanitizeDisplayText(
                    text = rawSummary,
                    workspacePath = workspacePath,
                    isChinese = isChinese,
                )
                if (cleanSummary.startsWith("Watch ", ignoreCase = true)) {
                    val target = cleanSummary.drop(6)
                    val active = step.status == CortexStepStatus.IN_PROGRESS || step.status == CortexStepStatus.PENDING
                    return StepSentence(text = when {
                        active -> if (isChinese) "正在监听 $target…" else "Watching $target…"
                        cmd.isFailedExit -> if (isChinese) "监听 $target" else "Watch $target"
                        else -> if (isChinese) "已监听 $target" else "Watched $target"
                    })
                }
                if (step.status == CortexStepStatus.IN_PROGRESS || step.status == CortexStepStatus.PENDING) {
                    if (step.toolAction != null || cleanSummary.startsWith("Running ", true)) return StepSentence(cleanSummary)
                    return StepSentence(if (isChinese) "正在运行 $cleanSummary" else "Running $cleanSummary")
                }
                val verb = if (isChinese) "运行" else "Ran"
                val lower = cleanSummary.lowercase()
                val alreadyPrefixed = if (isChinese) {
                    cleanSummary.startsWith("运行")
                } else {
                    lower.startsWith("ran ") || lower == "ran"
                }
                val sentence = if (alreadyPrefixed) cleanSummary else "$verb $cleanSummary"
                return StepSentence(text = sentence)
            }
            val words = sanitizeDisplayText(cmd.commandLine, workspacePath, isChinese)
                .trim().split(Regex("\\s+"))
            val safe = words.takeWhile { word ->
                '=' !in word && "://" !in word && !word.startsWith("--") &&
                    word !in listOf("-p", "-H", "-u", "&&", "||", "|", ";")
            }.joinToString(" ")
            if (safe.isBlank()) return StepSentence(text = if (isChinese) "终端操作" else "Terminal action")
            val short = safe.take(32).trimEnd { it.isHighSurrogate() } +
                if (safe.length > 32 || safe != words.joinToString(" ")) "…" else ""
            val live = step.status == CortexStepStatus.IN_PROGRESS || step.status == CortexStepStatus.PENDING
            val verb = if (live) (if (isChinese) "正在运行" else "Running") else (if (isChinese) "运行" else "Ran")
            return StepSentence(text = "$verb $short", monoCommandFallback = short)
        }

        if (step.activityLabel != null && step.codeAction == null) {
            return StepSentence(sanitizeDisplayText(step.activityLabel.orEmpty(), workspacePath, isChinese))
        }
        val ca = step.codeAction
        if (ca != null) {
            val rawPath = ca.targetFileUri.ifEmpty { ca.fileName }
            val cleanTarget = if (ca.hasResolvedFilePath) {
                cleanDisplayPath(rawPath, workspacePath = workspacePath)
            } else {
                ""
            }
            val target = cleanTarget.ifEmpty { cleanDisplayPath(ca.fileName, workspacePath = workspacePath) }
            if (target.isEmpty()) {
                return StepSentence(text = if (isChinese) "编辑文件" else "Edited file")
            }
            return StepSentence(text = if (isChinese) "编辑 $target" else "Edited $target")
        }

        val vf = step.viewFile
        if (vf != null) {
            if (step.type == CortexStepType.LIST_DIRECTORY) {
                val rawPath = vf.fileUri.ifEmpty { vf.fileName }
                val target = cleanDisplayPath(rawPath, workspacePath = workspacePath)
                if (target.isEmpty()) {
                    return StepSentence(text = if (isChinese) "浏览工作区" else "Explored workspace")
                }
                return StepSentence(text = if (isChinese) "浏览 $target" else "Explored $target")
            }
            formatAgentStepFileLabel(vf.fileUri, isChinese = isChinese)?.let {
                return StepSentence(text = it)
            }
            val rawPath = vf.fileUri.ifEmpty { vf.fileName }
            val cleanTarget = cleanDisplayPath(rawPath, workspacePath = workspacePath)
            val target = cleanTarget.ifEmpty { cleanDisplayPath(vf.fileName, workspacePath = workspacePath) }
            if (target.isEmpty()) {
                return StepSentence(text = if (isChinese) "读取文件" else "Read file")
            }
            return StepSentence(text = if (isChinese) "读取 $target" else "Read $target")
        }

        val sc = step.search
        if (sc != null) {
            val cleanQuery = sanitizeDisplayText(
                text = sc.query.trim(),
                workspacePath = workspacePath,
                isChinese = isChinese,
            )
            if (cleanQuery.isEmpty()) {
                return StepSentence(text = if (isChinese) "搜索工作区" else "Searched workspace")
            }
            return StepSentence(text = if (isChinese) "搜索 $cleanQuery" else "Searched $cleanQuery")
        }

        if (step.type == CortexStepType.READ_URL_CONTENT) {
            val rawUrl = step.plannerResponse?.response?.trim().orEmpty()
            val cleanUrl = sanitizeDisplayText(rawUrl, workspacePath = workspacePath, isChinese = isChinese)
            if (cleanUrl.isEmpty()) {
                return StepSentence(text = if (isChinese) "读取网页" else "Read web page")
            }
            return StepSentence(text = if (isChinese) "读取 $cleanUrl" else "Read $cleanUrl")
        }

        if (step.type == CortexStepType.BROWSER_SUBAGENT) {
            val raw = (step.plannerResponse?.response ?: step.displayToolSummary ?: "").trim()
            val clean = sanitizeDisplayText(raw, workspacePath = workspacePath, isChinese = isChinese)
            if (clean.isEmpty()) {
                return StepSentence(text = if (isChinese) "浏览网页" else "Explored web page")
            }
            return StepSentence(text = if (isChinese) "浏览 $clean" else "Explored $clean")
        }

        val thinking = step.plannerResponse?.thinking?.trim()
        if (!thinking.isNullOrEmpty()) {
            val seconds = step.plannerResponse?.thinkingDurationSeconds?.toInt() ?: 0
            return if (seconds > 0) {
                StepSentence(text = if (isChinese) "思考 ${seconds}s" else "Thought for ${seconds}s")
            } else {
                StepSentence(text = if (isChinese) "思考" else "Thought")
            }
        }

        val rawSummary = step.displayToolSummary?.trim()
        if (!rawSummary.isNullOrEmpty()) {
            val cleanSummary = sanitizeDisplayText(
                text = rawSummary,
                workspacePath = workspacePath,
                isChinese = isChinese,
            )
            return StepSentence(text = cleanSummary)
        }

        return StepSentence(text = if (isChinese) "执行工具" else "Ran tool")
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

public fun CascadeStep.stepSentence(
    workspacePath: String? = null,
    isChinese: Boolean = false,
): StepSentence = StepDisplayPathFormatter.stepSentence(
    step = this,
    workspacePath = workspacePath,
    isChinese = isChinese,
)
