package dev.antigravity.shared.model

/**
 * Summary entry for a single non-artifact file modified during a conversation turn,
 * returned by `GetTurnDiff(stats_only = true)`.
 */
public data class TurnChangeFileSummary(
    public val uri: String,
    public val additions: Int = 0,
    public val deletions: Int = 0,
    public val hasLineCounts: Boolean = additions > 0 || deletions > 0,
) {
    /** Normalized local/workspace path without `file://` scheme or fragment. */
    public val normalizedPath: String
        get() = normalizeTurnChangeUri(uri)

    /** Project-relative display path when [projectRoot] is known, otherwise [normalizedPath]. */
    public fun displayPath(projectRoot: String? = null): String =
        relativeTurnChangePath(normalizedPath, projectRoot)

    /** File basename (never truncated in the changed-files list). */
    public val fileName: String
        get() {
            val cleaned = normalizedPath.trimEnd('/')
            val slash = cleaned.lastIndexOf('/')
            return if (slash >= 0 && slash + 1 < cleaned.length) cleaned.substring(slash + 1) else cleaned
        }

    /**
     * Parent directory relative to [projectRoot], always ending with `/` when non-empty
     * (empty string for top-level files).
     */
    public fun relativeFolder(projectRoot: String? = null): String {
        val rel = displayPath(projectRoot).trimEnd('/')
        val slash = rel.lastIndexOf('/')
        if (slash <= 0) return ""
        return rel.substring(0, slash + 1)
    }

    public companion object {
        internal fun normalizeTurnChangeUri(raw: String): String {
            var cleaned = raw.trim()
            val hashIdx = cleaned.indexOf('#')
            if (hashIdx > 0) {
                cleaned = cleaned.substring(0, hashIdx)
            }
            if (cleaned.startsWith("file://", ignoreCase = true)) {
                cleaned = cleaned.removePrefix("file://").removePrefix("FILE://")
                if (cleaned.startsWith("localhost/")) {
                    cleaned = cleaned.removePrefix("localhost")
                }
            }
            cleaned = cleaned.replace("%20", " ").replace("\\", "/")
            return cleaned
        }

        internal fun relativeTurnChangePath(path: String, projectRoot: String?): String {
            val cleaned = path.trim()
            val rawRoot = projectRoot?.trim()?.takeIf { it.isNotEmpty() } ?: return cleaned.trimStart('/')
            val normRoot = normalizeTurnChangeUri(rawRoot).trimEnd('/')
            if (normRoot.isEmpty()) return cleaned.trimStart('/')
            val prefix = "$normRoot/"
            if (cleaned.startsWith(prefix)) {
                return cleaned.removePrefix(prefix)
            }
            val cleanedNoSlash = cleaned.trimStart('/')
            val rootNoSlash = normRoot.trimStart('/')
            val prefixNoSlash = "$rootNoSlash/"
            if (cleanedNoSlash.startsWith(prefixNoSlash)) {
                return cleanedNoSlash.removePrefix(prefixNoSlash)
            }
            return cleanedNoSlash
        }
    }
}

/**
 * Lightweight per-turn changed files summary returned by `GetTurnDiff(stats_only = true)`.
 *
 * Excludes all `is_artifact_file == true` entries. Stored independently from conversation-wide
 * `ReviewAndVcsState.diffs` so the chat card never mutates Artifacts / Conversation Changes.
 */
public data class TurnChangesSummary(
    public val cascadeId: String,
    public val requestStepIndex: Int,
    public val turnStartIndex: Int = requestStepIndex,
    public val turnEndIndexExclusive: Int = 0,
    public val files: List<TurnChangeFileSummary> = emptyList(),
    public val totalAdditions: Int = files.sumOf { it.additions },
    public val totalDeletions: Int = files.sumOf { it.deletions },
) {
    public val fileCount: Int get() = files.size
    public val isEmpty: Boolean get() = files.isEmpty()

    /**
     * Step index to send when fetching full file contents for this turn (`GetTurnDiff`).
     * Prefers [turnStartIndex] when > 0, falling back to [requestStepIndex] so turn 0
     * never serializes as proto3 default `0` (unset).
     */
    public val reviewStepIndex: Int
        get() = when {
            turnStartIndex > 0 -> turnStartIndex
            requestStepIndex > 0 -> requestStepIndex
            else -> turnStartIndex.coerceAtLeast(0)
        }
}

/**
 * Scope passed to `TurnDiffReviewScreen` / `TurnDiffReviewViewController` when opened from
 * a turn's Changed Files card (`Review` or tapping a specific file).
 */
public data class TurnDiffReviewScope(
    public val cascadeId: String,
    public val summary: TurnChangesSummary,
    public val initialFocusFileUri: String? = null,
) {
    public val turnStepIndex: Int get() = summary.reviewStepIndex
}

/**
 * Anchor describing one completed turn eligible for a per-turn Changed Files card.
 */
public data class TurnChangesAnchor(
    /** Step index of the `USER_INPUT` starting this turn (or 0 if none preceded it). */
    public val turnStartStepIndex: Int,
    /** Last step index inside this turn. */
    public val turnLastStepIndex: Int,
    /** Step index passed to `GetTurnDiff(stats_only = true)` (non-zero whenever possible). */
    public val queryStepIndex: Int,
    /** Step ID under which the card renders (between its answer and footer actions). */
    public val anchorStepId: String,
    /** Step index of [anchorStepId]. */
    public val anchorStepIndex: Int,
    /** Whether the turn contains at least one edit or command step worth querying. */
    public val hasEditOrCommand: Boolean,
    /** Whether this is the latest turn in the conversation. */
    public val isLatestTurn: Boolean,
    /** Stable cache discriminator for this turn's final state. */
    public val turnKey: String,
)

/**
 * Pure turn-boundary resolver identifying which completed turns should query and display
 * a Changed Files card.
 */
public object TurnChangesAnchorResolver {
    /**
     * Resolves all ended turns in [steps] that are eligible to display a Changed Files card.
     *
     * Rules:
     * - Read-only conversations return empty (never shown, never queried).
     * - A turn is ended if it is not the latest turn, OR if the conversation is not running
     *   and no step in the trailing turn is actively `IN_PROGRESS` / `PENDING` / `WAITING`
     *   (turns ended by Stop or Error count as ended).
     * - Only turns containing at least one edit or command set [TurnChangesAnchor.hasEditOrCommand] = true.
     * - Anchors to the last renderable prose reply in the turn (or last non-user step if stopped/errored
     *   before producing prose).
     */
    public fun resolve(
        steps: List<CascadeStep>,
        isConversationRunning: Boolean,
        isReadOnly: Boolean = false,
    ): List<TurnChangesAnchor> {
        if (isReadOnly || steps.isEmpty()) return emptyList()

        // Partition steps into turns delimited by confirmed USER_INPUT steps.
        val turns = mutableListOf<List<CascadeStep>>()
        var current = mutableListOf<CascadeStep>()
        for (step in steps) {
            val isConfirmedUser = step.type == CortexStepType.USER_INPUT && !step.isQueuedInOutbox
            if (isConfirmedUser) {
                if (current.isNotEmpty()) {
                    turns.add(current)
                }
                current = mutableListOf(step)
            } else if (!step.isQueuedInOutbox) {
                current.add(step)
            }
        }
        if (current.isNotEmpty()) {
            turns.add(current)
        }
        if (turns.isEmpty()) return emptyList()

        val anchors = mutableListOf<TurnChangesAnchor>()
        val lastTurnIdx = turns.lastIndex
        for ((idx, turnSteps) in turns.withIndex()) {
            val isLatest = idx == lastTurnIdx
            val agentSteps = turnSteps.filter { it.type != CortexStepType.USER_INPUT }
            if (agentSteps.isEmpty()) continue

            val hasActiveStep = agentSteps.any { step ->
                !step.asksOnlyForReview && (
                    step.status == CortexStepStatus.IN_PROGRESS ||
                        step.status == CortexStepStatus.PENDING ||
                        step.status == CortexStepStatus.WAITING ||
                        step.isWaitingForUser
                    )
            }
            val hasPlanReviewPause = agentSteps.any { it.asksOnlyForReview }
            val isEnded = if (isLatest) (!isConversationRunning || hasPlanReviewPause) && !hasActiveStep else true
            if (!isEnded) continue

            val userStep = turnSteps.firstOrNull { it.type == CortexStepType.USER_INPUT }
            val turnStartIdx = userStep?.stepIndex ?: turnSteps.first().stepIndex
            val turnLastIdx = turnSteps.last().stepIndex
            // Prefer the USER_INPUT step index when > 0; for turn 0 fall back to turnLastIdx (> 0)
            // so proto3 `uint32 step_index` is never omitted as default 0.
            val queryStepIndex = when {
                turnStartIdx > 0 -> turnStartIdx
                turnLastIdx > 0 -> turnLastIdx
                else -> turnStartIdx.coerceAtLeast(0)
            }

            val hasEditOrCommand = agentSteps.any { stepHasEditOrCommand(it) }

            // Anchor under the last prose reply of the turn; if stopped/errored without prose,
            // anchor under the last renderable agent step.
            val lastProse = agentSteps.lastOrNull { step ->
                (step.type == CortexStepType.PLANNER_RESPONSE || step.type == CortexStepType.NOTIFY_USER) &&
                    !step.plannerResponse?.response.isNullOrBlank()
            }
            val anchorStep = lastProse ?: agentSteps.lastOrNull { it.hasRenderableChatContent } ?: continue

            val turnKey = buildString {
                append("s:")
                append(turnStartIdx)
                append('-')
                append(turnLastIdx)
                append(":c:")
                append(agentSteps.size)
            }

            anchors.add(
                TurnChangesAnchor(
                    turnStartStepIndex = turnStartIdx,
                    turnLastStepIndex = turnLastIdx,
                    queryStepIndex = queryStepIndex,
                    anchorStepId = anchorStep.id,
                    anchorStepIndex = anchorStep.stepIndex,
                    hasEditOrCommand = hasEditOrCommand,
                    isLatestTurn = isLatest,
                    turnKey = turnKey,
                ),
            )
        }
        return anchors
    }

    internal fun stepHasEditOrCommand(step: CascadeStep): Boolean {
        if (step.codeAction != null || step.runCommand != null) return true
        if (step.type == CortexStepType.CODE_ACTION ||
            step.type == CortexStepType.RUN_COMMAND ||
            step.type == CortexStepType.COMMAND_STATUS
        ) {
            return true
        }
        val tool = (step.mcpToolCall?.toolName ?: step.toolSummary)?.trim()?.lowercase().orEmpty()
        if (tool.isEmpty()) return false
        return tool.contains("write") ||
            tool.contains("edit") ||
            tool.contains("replace") ||
            tool.contains("patch") ||
            tool.contains("command") ||
            tool.contains("shell") ||
            tool.contains("bash") ||
            tool.contains("delete_file") ||
            tool.contains("apply_diff")
    }
}

/**
 * Shared EN/ZH formatting for the Turn Changed Files card, expanded file rows,
 * turn-scoped Review header, and VoiceOver/TalkBack labels.
 */
public object TurnChangesFormatting {
    public const val MINUS_SIGN: String = "\u2212"

    /** Formats a non-negative integer with ASCII comma thousands separators (`1,818`, `1,000`). */
    public fun formatNumber(value: Int): String {
        val safe = value.coerceAtLeast(0)
        val digits = safe.toString()
        if (digits.length <= 3) return digits
        val sb = StringBuilder(digits.length + digits.length / 3)
        var rem = digits.length % 3
        if (rem == 0) rem = 3
        sb.append(digits, 0, rem)
        var i = rem
        while (i < digits.length) {
            sb.append(',')
            sb.append(digits, i, i + 3)
            i += 3
        }
        return sb.toString()
    }

    /** `"21 files changed"` / `"1 file changed"` / `"1,000 files changed"` / `"已更改 21 个文件"`. */
    public fun formatFilesChanged(count: Int, language: AppLanguage): String {
        val safe = count.coerceAtLeast(0)
        val formatted = formatNumber(safe)
        return language.t(
            if (safe == 1) "$formatted file changed" else "$formatted files changed",
            "已更改 $formatted 个文件",
        )
    }

    public fun formatAdditions(additions: Int): String = "+${formatNumber(additions)}"

    public fun formatDeletions(deletions: Int): String = "$MINUS_SIGN${formatNumber(deletions)}"

    /** Second line on the turn-scoped review page: `"21 files · +1,818 −43"` / `"21 个文件 · +1,818 −43"`. */
    public fun formatTurnReviewSubtitle(
        fileCount: Int,
        additions: Int,
        deletions: Int,
        language: AppLanguage,
    ): String {
        val safe = fileCount.coerceAtLeast(0)
        val formatted = formatNumber(safe)
        val filesPart = language.t(
            if (safe == 1) "$formatted file" else "$formatted files",
            "$formatted 个文件",
        )
        return "$filesPart · ${formatAdditions(additions)} ${formatDeletions(deletions)}"
    }

    /** VoiceOver / TalkBack label for the card header line. */
    public fun formatAccessibilityHeader(
        fileCount: Int,
        additions: Int,
        deletions: Int,
        language: AppLanguage,
    ): String {
        val filesText = formatFilesChanged(fileCount, language)
        val addText = formatNumber(additions)
        val delText = formatNumber(deletions)
        return language.t(
            "$filesText, $addText ${if (additions == 1) "addition" else "additions"}, $delText ${if (deletions == 1) "deletion" else "deletions"}",
            "$filesText，新增 $addText 行，删除 $delText 行",
        )
    }

    /** VoiceOver / TalkBack value for expand state (`Collapsed` / `Expanded` · `已收起` / `已展开`). */
    public fun formatAccessibilityExpandState(expanded: Boolean, language: AppLanguage): String =
        if (expanded) language.t("Expanded", "已展开") else language.t("Collapsed", "已收起")

    /** VoiceOver / TalkBack label for one file row in the expanded list. */
    public fun formatAccessibilityFileRow(
        fileName: String,
        folder: String,
        additions: Int,
        deletions: Int,
        hasLineCounts: Boolean,
        language: AppLanguage,
    ): String {
        val cleanFolder = folder.trim().trimEnd('/')
        val parts = mutableListOf<String>()
        parts.add(fileName)
        if (cleanFolder.isNotEmpty()) parts.add(cleanFolder)
        if (hasLineCounts) {
            val addText = formatNumber(additions)
            val delText = formatNumber(deletions)
            parts.add(
                language.t(
                    "$addText ${if (additions == 1) "addition" else "additions"}, $delText ${if (deletions == 1) "deletion" else "deletions"}",
                    "新增 $addText 行，删除 $delText 行",
                ),
            )
        }
        return parts.joinToString(language.t(", ", "，"))
    }
}
