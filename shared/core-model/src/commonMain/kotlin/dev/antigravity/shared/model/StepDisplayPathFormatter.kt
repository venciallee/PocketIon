package dev.antigravity.shared.model

/**
 * Single-sentence process step presentation matching Steps v4 (`v2-ds-steps-rail`).
 *
 * Structured into [verb] (grey 400 / body 500 live), [objectText] (one step brighter 500;
 * monospace `0.9em` ONLY when [monoCommandFallback] is non-null), and optional [metaSuffix] (muted).
 * [text] always holds the complete flat sentence for accessibility, full-screen titles, and tests.
 */
public data class StepSentence(
    public val text: String,
    public val monoCommandFallback: String? = null,
    public val verb: String = text,
    public val objectText: String? = null,
    public val metaSuffix: String? = null,
) {
    public companion object {
        /** A pull request, an issue, a branch or a file, as an agent names them in its own sentence. */
        private val nameInSummary = Regex(
            """\bPR #\d+|#\d+\b|\b(?:feat|feature|fix|bugfix|hotfix|chore|refactor|docs|test|perf|release)/[\w./-]*\w|""" +
                """[\w@-][\w@./-]*\.[A-Za-z][A-Za-z0-9]{0,7}\b(?![./\w])""",
        )

        /** The words around a name are never shortened, so a long sentence stays in one piece and ends in "…". */
        private const val LONGEST_AROUND_NAME = 28

        /** The agent's own sentence. The name in it stands out, like the one behind a verb of ours; [text] stays as it was. */
        public fun fromSummary(summary: String): StepSentence {
            val name = nameInSummary.find(summary) ?: return StepSentence(text = summary)
            if (!summary.substring(0, name.range.first).endsWith(' ')) return StepSentence(text = summary)
            val before = summary.substring(0, name.range.first).dropLast(1)
            val after = summary.substring(name.range.last + 1)
            if (before.isEmpty() || before.length + after.length > LONGEST_AROUND_NAME) return StepSentence(text = summary)
            return StepSentence(
                text = summary,
                verb = before,
                objectText = name.value,
                metaSuffix = after.takeIf { it.isNotEmpty() },
            )
        }

        public fun fromParts(
            verb: String,
            objectText: String? = null,
            metaSuffix: String? = null,
            monoCommandFallback: String? = null,
        ): StepSentence {
            val cleanObj = objectText?.takeIf { it.isNotEmpty() }
            val cleanMeta = metaSuffix?.takeIf { it.isNotEmpty() }
            val joined = buildString {
                append(verb)
                if (cleanObj != null) {
                    if (verb.isNotEmpty() && !verb.endsWith(" ")) append(' ')
                    append(cleanObj)
                }
                if (cleanMeta != null) {
                    append(cleanMeta)
                }
            }
            return StepSentence(
                text = joined,
                monoCommandFallback = monoCommandFallback,
                verb = verb,
                objectText = cleanObj,
                metaSuffix = cleanMeta,
            )
        }
    }
}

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

    /**
     * Steps v4 "Names, not paths": extracts the bare file name (or `dir/` for folders) from any
     * path, including paths outside the workspace or home directory (e.g. `/tmp/worktree/.../bucket.go`
     * -> `bucket.go`). Full paths remain in detail sheets via [cleanDisplayPath].
     */
    public fun shortDisplayName(
        raw: String,
        isDirectory: Boolean = false,
    ): String {
        val stripped = stripFileSchemeAndDecode(raw).trim()
        if (stripped.isEmpty()) return ""
        val trimmed = stripped.trimEnd('/', '\\')
        if (trimmed.isEmpty()) return "/"
        if (trimmed == ".") return if (isDirectory) "./" else "."
        val lastSlash = maxOf(trimmed.lastIndexOf('/'), trimmed.lastIndexOf('\\'))
        val base = if (lastSlash >= 0) trimmed.substring(lastSlash + 1).trim() else trimmed
        if (base.isEmpty()) return ""
        return if (isDirectory) "$base/" else base
    }

    /**
     * Extracts just the host name from a URL for Steps v4 web-read rows
     * (e.g. `https://docs.github.com/en/rest/issues` -> `docs.github.com`).
     */
    public fun shortHostName(rawUrl: String): String {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) return ""
        val schemeIdx = trimmed.indexOf("://")
        val afterScheme = if (schemeIdx >= 0) trimmed.substring(schemeIdx + 3) else trimmed
        val authEnd = afterScheme.indexOfAny(charArrayOf('/', '?', '#')).let {
            if (it >= 0) afterScheme.substring(0, it) else afterScheme
        }
        val withoutUser = authEnd.substringAfterLast('@')
        val host = if (withoutUser.startsWith("[")) {
            withoutUser
        } else {
            withoutUser.substringBefore(':')
        }.trim()
        return host.ifEmpty { trimmed }
    }

    /**
     * Formats a concise output-source step sentence for reading an earlier command's `output.txt`
     * on the Steps v4 rail (matching live/done tense).
     */
    public fun outputSourceSentence(
        source: String,
        isLive: Boolean = false,
        isChinese: Boolean = false,
    ): StepSentence {
        val cleanSource = source.trim()
        return if (isChinese) {
            val verb = if (isLive) "正在读取" else "读取"
            StepSentence.fromParts(verb = verb, objectText = cleanSource, metaSuffix = " 的输出")
        } else {
            val verb = if (isLive) "Reading the output of" else "Read the output of"
            StepSentence.fromParts(verb = verb, objectText = cleanSource)
        }
    }

    /**
     * Concise ask title for the amber `Waiting for you · <ask>` tail row on the Steps v4 rail.
     */
    public fun waitingAskTitle(
        step: CascadeStep,
        isChinese: Boolean = false,
    ): String {
        val req = step.effectiveRequestedInteraction
        return when (req?.kind) {
            RequestedInteraction.MemberKind.RUN_COMMAND ->
                if (isChinese) "运行命令" else "Run a command"
            RequestedInteraction.MemberKind.FILE_PERMISSION ->
                if (isChinese) "访问文件" else "File access"
            RequestedInteraction.MemberKind.PERMISSION ->
                permissionAskTitle(req.permission?.action.orEmpty(), isChinese)
            RequestedInteraction.MemberKind.MCP ->
                if (isChinese) "调用 MCP 工具" else "Run an MCP tool"
            RequestedInteraction.MemberKind.ASK_QUESTION,
            RequestedInteraction.MemberKind.ELICITATION ->
                if (isChinese) "回答问题" else "Answer a question"
            RequestedInteraction.MemberKind.EXECUTE_URL,
            RequestedInteraction.MemberKind.DOWNLOAD_URL,
            RequestedInteraction.MemberKind.OPEN_BROWSER_URL,
            RequestedInteraction.MemberKind.READ_URL_CONTENT ->
                if (isChinese) "打开网页" else "Open a URL"
            RequestedInteraction.MemberKind.BROWSER_UPLOAD ->
                if (isChinese) "上传文件" else "Upload a file"
            RequestedInteraction.MemberKind.WORKFLOW_SCRIPT ->
                if (isChinese) "运行工作流" else "Run a workflow"
            else ->
                if (step.type == CortexStepType.RUN_COMMAND) {
                    if (isChinese) "运行命令" else "Run a command"
                } else {
                    if (isChinese) "需要确认" else "Approve action"
                }
        }
    }

    /** The line and the panel under it name the same thing: compare [ApprovalDisplayFormatter.permissionQuestionTitle]. */
    private fun permissionAskTitle(action: String, isChinese: Boolean): String = when (action.trim().lowercase()) {
        "command", "unsandboxed" -> if (isChinese) "运行命令" else "Run a command"
        "write_file", "edit_file" -> if (isChinese) "写入文件" else "Write a file"
        "read_file" -> if (isChinese) "读取文件" else "Read a file"
        "list_dir" -> if (isChinese) "访问文件夹" else "Open a folder"
        "delete_file" -> if (isChinese) "删除文件" else "Delete a file"
        "create_directory" -> if (isChinese) "创建文件夹" else "Create a folder"
        "mcp", "mcp_tool", "use_mcp_tool", "mcp_tool_call" -> if (isChinese) "调用 MCP 工具" else "Run an MCP tool"
        "read_url", "execute_url", "read_url_content" -> if (isChinese) "打开网页" else "Open a URL"
        else -> if (isChinese) "授予权限" else "Grant permission"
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
        isLive: Boolean = false,
    ): String? {
        val ref = parseAgentStepFile(raw) ?: return null
        if (ref.fileName == "output.txt") {
            return when {
                isLive && isChinese -> "正在读取之前命令的输出"
                isLive -> "Reading an earlier command’s output"
                isChinese -> "读取之前命令的输出"
                else -> "Read an earlier command’s output"
            }
        }
        return when {
            isLive && isChinese -> "正在读取 ${ref.fileName} · 第 ${ref.stepNumber} 步"
            isLive -> "Reading ${ref.fileName} · step ${ref.stepNumber}"
            isChinese -> "读取 ${ref.fileName} · 第 ${ref.stepNumber} 步"
            else -> "Read ${ref.fileName} · step ${ref.stepNumber}"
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
        if (step.isErrorMessageStep) {
            val presentation = step.resolveErrorPresentation()
            val singleLine = (presentation.headline ?: presentation.shortReason ?: presentation.detail)
                ?.replace("\r\n", " ")
                ?.replace("\n", " ")
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
            val code = presentation.errorCode?.trim()?.takeIf { it.isNotEmpty() }
            val summary = when {
                code != null && singleLine != null ->
                    if (singleLine.contains(code, ignoreCase = true)) singleLine else "$code · $singleLine"
                singleLine != null -> singleLine
                code != null ->
                    if (isChinese) "$code · 已重试的瞬时错误" else "$code · Transient error (retried)"
                else ->
                    if (isChinese) "已重试的瞬时错误" else "Transient error (retried)"
            }
            return StepSentence(text = summary)
        }
        val isLive = step.status == CortexStepStatus.IN_PROGRESS || step.status == CortexStepStatus.PENDING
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
                    return StepSentence(text = when {
                        isLive -> if (isChinese) "正在监听 $target…" else "Watching $target…"
                        cmd.isFailedExit -> if (isChinese) "监听 $target" else "Watch $target"
                        else -> if (isChinese) "已监听 $target" else "Watched $target"
                    })
                }
                val firstChar = cleanSummary.firstOrNull()
                val looksLikeFullSentence = firstChar != null && (firstChar.isUpperCase() || firstChar.code >= 0x4E00)
                if (isLive) {
                    if (step.toolAction != null || looksLikeFullSentence || cleanSummary.startsWith("Running ", true)) {
                        return StepSentence.fromSummary(cleanSummary)
                    }
                    return StepSentence.fromSummary(if (isChinese) "正在运行 $cleanSummary" else "Running $cleanSummary")
                }
                val verb = if (isChinese) "运行" else "Ran"
                val lower = cleanSummary.lowercase()
                val alreadyPrefixed = if (isChinese) {
                    cleanSummary.startsWith("运行") || looksLikeFullSentence
                } else {
                    lower.startsWith("ran ") || lower == "ran" || looksLikeFullSentence
                }
                val sentence = if (alreadyPrefixed) cleanSummary else "$verb $cleanSummary"
                return StepSentence.fromSummary(sentence)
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
            val verb = if (isLive) (if (isChinese) "正在运行" else "Running") else (if (isChinese) "运行" else "Ran")
            return StepSentence.fromParts(verb = verb, objectText = short, monoCommandFallback = short)
        }

        step.mcpToolCall?.let { mcp ->
            val meta = mcp.serverName.trim().takeIf { it.isNotEmpty() }?.let { " · $it" }
            step.activityLabel?.let { label ->
                return StepSentence.fromParts(verb = sanitizeDisplayText(label, workspacePath, isChinese), metaSuffix = meta)
            }
            val verb = if (isLive) (if (isChinese) "正在运行" else "Running") else (if (isChinese) "运行" else "Ran")
            val tool = mcp.toolName.trim().ifEmpty { if (isChinese) "工具" else "tool" }
            return StepSentence.fromParts(verb = verb, objectText = tool, metaSuffix = meta)
        }

        if (step.activityLabel != null && step.codeAction == null) {
            return StepSentence.fromSummary(sanitizeDisplayText(step.activityLabel.orEmpty(), workspacePath, isChinese))
        }
        val ca = step.codeAction
        if (ca != null) {
            val rawPath = ca.targetFileUri.ifEmpty { ca.fileName }
            val shortName = if (ca.hasResolvedFilePath) {
                shortDisplayName(rawPath)
            } else {
                ""
            }
            val target = shortName.ifEmpty { shortDisplayName(ca.fileName) }
            val verb = if (isLive) (if (isChinese) "正在编辑" else "Editing") else (if (isChinese) "编辑" else "Edited")
            if (target.isEmpty()) {
                return StepSentence(text = if (isLive) (if (isChinese) "正在编辑文件" else "Editing file") else (if (isChinese) "编辑文件" else "Edited file"))
            }
            return StepSentence.fromParts(verb = verb, objectText = target)
        }

        val vf = step.viewFile
        if (vf != null) {
            if (step.type == CortexStepType.LIST_DIRECTORY) {
                val rawPath = vf.fileUri.ifEmpty { vf.fileName }
                val target = shortDisplayName(rawPath, isDirectory = true)
                val verb = if (isLive) (if (isChinese) "正在浏览" else "Exploring") else (if (isChinese) "浏览" else "Explored")
                if (target.isEmpty()) {
                    return StepSentence(text = if (isLive) (if (isChinese) "正在浏览项目" else "Exploring the project") else (if (isChinese) "浏览项目" else "Explored the project"))
                }
                return StepSentence.fromParts(verb = verb, objectText = target)
            }
            parseAgentStepFile(vf.fileUri)?.let { ref ->
                if (ref.fileName == "output.txt") {
                    val label = when {
                        isLive && isChinese -> "正在读取之前命令的输出"
                        isLive -> "Reading an earlier command’s output"
                        isChinese -> "读取之前命令的输出"
                        else -> "Read an earlier command’s output"
                    }
                    return StepSentence(text = label)
                }
                val verb = if (isLive) (if (isChinese) "正在读取" else "Reading") else (if (isChinese) "读取" else "Read")
                val meta = if (isChinese) " · 第 ${ref.stepNumber} 步" else " · step ${ref.stepNumber}"
                return StepSentence.fromParts(verb = verb, objectText = ref.fileName, metaSuffix = meta)
            }
            val rawPath = vf.fileUri.ifEmpty { vf.fileName }
            val shortName = shortDisplayName(rawPath)
            val target = shortName.ifEmpty { shortDisplayName(vf.fileName) }
            val verb = if (isLive) (if (isChinese) "正在读取" else "Reading") else (if (isChinese) "读取" else "Read")
            if (target.isEmpty()) {
                return StepSentence(text = if (isLive) (if (isChinese) "正在读取文件" else "Reading file") else (if (isChinese) "读取文件" else "Read file"))
            }
            return StepSentence.fromParts(verb = verb, objectText = target)
        }

        val sc = step.search
        if (sc != null) {
            val cleanQuery = sanitizeDisplayText(
                text = sc.query.trim(),
                workspacePath = workspacePath,
                isChinese = isChinese,
            )
            if (cleanQuery.isEmpty()) {
                return StepSentence(
                    text = if (isLive) {
                        if (isChinese) "正在搜索项目" else "Searching the project"
                    } else {
                        if (isChinese) "搜索项目" else "Searched the project"
                    },
                )
            }
            val verb = if (isLive) {
                if (isChinese) "正在搜索" else "Searching for"
            } else {
                if (isChinese) "搜索" else "Searched for"
            }
            return StepSentence.fromParts(verb = verb, objectText = "“$cleanQuery”")
        }

        if (step.type == CortexStepType.READ_URL_CONTENT) {
            val rawUrl = step.plannerResponse?.response?.trim().orEmpty()
            val host = shortHostName(rawUrl)
            val verb = if (isLive) (if (isChinese) "正在读取" else "Reading") else (if (isChinese) "读取" else "Read")
            if (host.isEmpty()) {
                return StepSentence(text = if (isLive) (if (isChinese) "正在读取网页" else "Reading web page") else (if (isChinese) "读取网页" else "Read web page"))
            }
            return StepSentence.fromParts(verb = verb, objectText = host)
        }

        if (step.type == CortexStepType.BROWSER_SUBAGENT) {
            val raw = (step.plannerResponse?.response ?: step.displayToolSummary ?: "").trim()
            val clean = if (raw.contains("://")) shortHostName(raw) else sanitizeDisplayText(raw, workspacePath = workspacePath, isChinese = isChinese)
            val verb = if (isLive) (if (isChinese) "正在浏览" else "Exploring") else (if (isChinese) "浏览" else "Explored")
            if (clean.isEmpty()) {
                return StepSentence(text = if (isLive) (if (isChinese) "正在浏览网页" else "Exploring web page") else (if (isChinese) "浏览网页" else "Explored web page"))
            }
            return StepSentence.fromParts(verb = verb, objectText = clean)
        }

        val sub = step.subagent
        if (sub != null || step.type == CortexStepType.SUBAGENT_INVOCATION) {
            val role = sub?.role?.trim()?.takeIf { it.isNotEmpty() }
                ?: sub?.typeName?.trim()?.takeIf { it.isNotEmpty() }
                ?: if (isChinese) "子 Agent" else "subagent"
            val verb = if (isLive) (if (isChinese) "正在运行" else "Running") else (if (isChinese) "运行" else "Ran")
            return StepSentence.fromParts(verb = verb, objectText = role)
        }

        val thinking = step.plannerResponse?.thinking?.trim()
        if (!thinking.isNullOrEmpty()) {
            if (isLive) {
                return StepSentence(text = if (isChinese) "正在思考" else "Thinking")
            }
            val seconds = step.plannerResponse?.thinkingDurationSeconds?.toLong() ?: 0L
            return if (seconds > 0L) {
                val language = if (isChinese) AppLanguage.ZH_HANS else AppLanguage.ENGLISH
                StepSentence(text = UeWords.thoughtFor(UeTime.took(seconds, language), language))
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
            return StepSentence.fromSummary(cleanSummary)
        }

        return StepSentence(
            text = if (isLive) {
                if (isChinese) "正在执行工具" else "Running tool"
            } else {
                if (isChinese) "执行工具" else "Ran tool"
            },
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

public fun CascadeStep.stepSentence(
    workspacePath: String? = null,
    isChinese: Boolean = false,
): StepSentence = StepDisplayPathFormatter.stepSentence(
    step = this,
    workspacePath = workspacePath,
    isChinese = isChinese,
)
