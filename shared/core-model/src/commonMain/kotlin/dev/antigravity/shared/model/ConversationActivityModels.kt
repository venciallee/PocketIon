package dev.antigravity.shared.model

import kotlinx.serialization.Serializable

/**
 * Top-level tab inside the unified Activity Sheet (Swarm + Background Tasks).
 * When a conversation only has background tasks (no active Swarm), the sheet omits
 * the segmented tab control and presents [TASKS] directly.
 */
@Serializable(with = ConversationActivityTabSerializer::class)
public enum class ConversationActivityTab {
    TASKS,
    SWARM,
}

public object ConversationActivityTabSerializer : ResilientEnumSerializer<ConversationActivityTab>(
    serialName = "dev.antigravity.shared.model.ConversationActivityTab",
    entriesProvider = { ConversationActivityTab.entries },
    fallbackProvider = { ConversationActivityTab.TASKS },
)

@Serializable(with = ActivityTaskKindSerializer::class)
public enum class ActivityTaskKind {
    SHELL,
    SUBAGENT,
    WORKFLOW,
    BACKGROUND,
}

public object ActivityTaskKindSerializer : ResilientEnumSerializer<ActivityTaskKind>(
    serialName = "dev.antigravity.shared.model.ActivityTaskKind",
    entriesProvider = { ActivityTaskKind.entries },
    fallbackProvider = { ActivityTaskKind.BACKGROUND },
)

/**
 * Unified, human-readable item rendered in the Background Tasks list and
 * drill-down detail screen (Bash / Subagent / Workflow / Background Process).
 */
@Serializable
public data class ConversationActivityTask(
    public val id: String,
    public val kind: ActivityTaskKind,
    public val title: String,
    public val status: CortexStepStatus,
    public val commandText: String? = null,
    public val outputText: String? = null,
    public val cwd: String? = null,
    public val exitCode: Int? = null,
    /** The computer's own text, `4/7` or `2m`. What we measured is [durationMs]. */
    public val durationLabel: String? = null,
    public val stepIndex: Int? = null,
    public val modelLabel: String? = null,
    public val waitingApprovalTitle: String? = null,
    public val subagentId: String? = null,
    public val backgroundTaskId: String? = null,
    public val canStop: Boolean = false,
    public val durationMs: Int? = null,
    /** Where the clock of a running task counts from. `0` when that isn't known. */
    public val startedAtEpochMs: Long = 0L,
    /** `0` when it isn't known, or while it runs. */
    public val finishedAtEpochMs: Long = 0L,
) {
    public val isWaiting: Boolean
        get() = status == CortexStepStatus.WAITING || status == CortexStepStatus.BLOCKED

    public val isRunning: Boolean
        get() = status == CortexStepStatus.IN_PROGRESS || status == CortexStepStatus.PENDING

    public val isFinished: Boolean
        get() = !isWaiting && !isRunning

    public fun kindDisplayTitle(language: AppLanguage): String = when (kind) {
        ActivityTaskKind.SHELL -> "Shell"
        ActivityTaskKind.SUBAGENT -> language.t("Subagent", "子代理")
        ActivityTaskKind.WORKFLOW -> language.t("Workflow", "工作流")
        ActivityTaskKind.BACKGROUND -> language.t("Background", "后台任务")
    }

    public fun detailNavigationTitle(language: AppLanguage): String = when (kind) {
        ActivityTaskKind.SHELL -> "Bash"
        ActivityTaskKind.SUBAGENT -> language.t("Subagent", "子代理")
        ActivityTaskKind.WORKFLOW -> language.t("Workflow", "工作流")
        ActivityTaskKind.BACKGROUND -> language.t("Task", "任务详情")
    }

    /**
     * `42s` when it is over, otherwise the computer's own text. A length measured while it still runs would stand still, so
     * there the clock counts from [startedAtEpochMs].
     */
    public fun durationText(language: AppLanguage): String? {
        val computersText = durationLabel?.trim()?.takeIf { it.isNotEmpty() }
        return if (isRunning) computersText else UeTime.tookOrNull(durationMs?.toLong(), language) ?: computersText
    }

    public fun subtitleLine(language: AppLanguage): String {
        val parts = mutableListOf(kindDisplayTitle(language))
        if (isWaiting) {
            parts.add(language.t("Needs approval", "等待审批"))
        } else if (isRunning) {
            val dur = durationText(language).orEmpty()
            if (dur.isNotEmpty() && !dur.equals("running", ignoreCase = true)) {
                parts.add(language.t("Running $dur", "运行中 $dur"))
            } else {
                parts.add(language.t("Running", "运行中"))
            }
        } else {
            durationText(language)?.let { parts.add(it) }
            if (exitCode != null) {
                parts.add(language.t("exit $exitCode", "退出码 $exitCode"))
            } else if (status == CortexStepStatus.ERROR) {
                parts.add(language.t("Failed", "失败"))
            } else if (status == CortexStepStatus.CANCELLED) {
                parts.add(language.t("Stopped", "已停止"))
            }
        }
        return parts.joinToString(" · ")
    }
}

/**
 * Aggregated, immutable activity snapshot for a single conversation combining:
 * - Shell commands (`RUN_COMMAND`), subagents (`SUBAGENT_INVOCATION` / `BROWSER_SUBAGENT`),
 *   dynamic workflows (`DYNAMIC_WORKFLOW`), and live `overview.backgroundTasks` / `overview.activeSubagents`
 * - Active `/swarm` board (`SwarmBoardPayload`) when present.
 */
@Serializable
public data class ConversationActivitySnapshot(
    public val tasks: List<ConversationActivityTask> = emptyList(),
    public val swarmBoard: SwarmBoardPayload? = null,
) {
    public val waitingTasks: List<ConversationActivityTask>
        get() = tasks.filter { it.isWaiting }

    public val runningTasks: List<ConversationActivityTask>
        get() = tasks.filter { it.isRunning }

    public val activeTasks: List<ConversationActivityTask>
        get() = waitingTasks + runningTasks

    public val finishedTasks: List<ConversationActivityTask>
        get() = tasks.filter { it.isFinished }

    public val hasTasks: Boolean
        get() = tasks.isNotEmpty()

    public val hasSwarm: Boolean
        get() = swarmBoard != null &&
            (swarmBoard.members.isNotEmpty() || swarmBoard.posts.isNotEmpty())

    public val hasAnyActivity: Boolean
        get() = hasTasks || hasSwarm

    public val showsTabSwitcher: Boolean
        get() = hasTasks && hasSwarm

    public val swarmMemberCount: Int
        get() = swarmBoard?.members?.size ?: 0

    public val activeSwarmMemberCount: Int
        get() = swarmBoard?.members?.count {
            it.status == CortexStepStatus.IN_PROGRESS ||
                it.status == CortexStepStatus.PENDING ||
                it.status == CortexStepStatus.WAITING ||
                it.status == CortexStepStatus.BLOCKED
        } ?: 0

    public val waitingSwarmMemberCount: Int
        get() = swarmBoard?.members?.count {
            it.status == CortexStepStatus.WAITING || it.status == CortexStepStatus.BLOCKED
        } ?: 0

    public val activeCount: Int
        get() = activeTasks.size + activeSwarmMemberCount

    public val waitingCount: Int
        get() = waitingTasks.size + waitingSwarmMemberCount

    /**
     * Compact numeric count shown inside the top-bar circular activity badge.
     */
    public val badgeCount: Int
        get() = if (hasTasks) tasks.size else swarmMemberCount

    /**
     * Completion progress fraction in `0.0..1.0` for the circular progress ring in the top-bar capsule.
     */
    public val completionFraction: Double
        get() {
            val total = tasks.size + swarmMemberCount
            if (total <= 0) return 0.0
            val finished = finishedTasks.size + (swarmMemberCount - activeSwarmMemberCount)
            return (finished.toDouble() / total.toDouble()).coerceIn(0.08, 1.0)
        }

    public val defaultTab: ConversationActivityTab
        get() = when {
            hasSwarm && !hasTasks -> ConversationActivityTab.SWARM
            !hasSwarm -> ConversationActivityTab.TASKS
            waitingSwarmMemberCount > 0 && waitingTasks.isEmpty() -> ConversationActivityTab.SWARM
            else -> ConversationActivityTab.TASKS
        }

    public companion object {
        public val empty: ConversationActivitySnapshot = ConversationActivitySnapshot()

        public fun build(
            steps: List<CascadeStep>,
            overview: ConversationOverviewSnapshot = ConversationOverviewSnapshot(),
            fallbackSwarmBoard: SwarmBoardPayload? = null,
            supportsStopSubagent: Boolean = false,
            supportsCancelBackgroundTask: Boolean = false,
        ): ConversationActivitySnapshot {
            val collectedTasks = mutableListOf<ConversationActivityTask>()
            val seenCommandIds = mutableSetOf<String>()
            val seenSubagentIds = mutableSetOf<String>()
            val seenWorkflowIds = mutableSetOf<String>()
            var resolvedSwarmBoard: SwarmBoardPayload? = null

            // Iterate newest-first so most recent commands & subagents appear at the top.
            for (step in steps.asReversed()) {
                step.swarmBoard?.let { board ->
                    if (resolvedSwarmBoard == null) {
                        resolvedSwarmBoard = board
                    } else if (resolvedSwarmBoard?.posts.isNullOrEmpty() && board.posts.isNotEmpty()) {
                        resolvedSwarmBoard = resolvedSwarmBoard?.copy(posts = board.posts)
                    }
                }

                step.runCommand?.let { cmd ->
                    val dedupeKey = cmd.commandId.trim().ifEmpty { "step-${step.stepIndex}" }
                    if (seenCommandIds.add(dedupeKey)) {
                        val rawCmd = cmd.commandLine.ifBlank { cmd.proposedCommandLine.orEmpty() }.trim()
                        val effectiveStatus = resolveCommandStatus(step.status, cmd.exitCode)
                        collectedTasks.add(
                            ConversationActivityTask(
                                id = "cmd-$dedupeKey",
                                kind = ActivityTaskKind.SHELL,
                                title = formatCommandTitle(
                                    fallbackSummary = step.fallbackSummary,
                                    commandLine = rawCmd,
                                ),
                                status = effectiveStatus,
                                commandText = rawCmd.takeIf { it.isNotEmpty() },
                                outputText = cmd.outputPreview?.trim()?.takeIf { it.isNotEmpty() },
                                cwd = cmd.cwd.trim().takeIf { it.isNotEmpty() },
                                exitCode = cmd.exitCode,
                                durationMs = cmd.durationMs,
                                // A command that had to be allowed first began later, and nobody says when.
                                startedAtEpochMs = if (step.requestedInteraction == null) step.createdAtEpochMs else 0L,
                                stepIndex = step.stepIndex,
                                waitingApprovalTitle = if (effectiveStatus == CortexStepStatus.WAITING || effectiveStatus == CortexStepStatus.BLOCKED) {
                                    step.requestedInteraction?.rawSummary
                                } else {
                                    null
                                },
                                canStop = false,
                                finishedAtEpochMs = finishedAt(step, cmd.durationMs),
                            ),
                        )
                    }
                }

                step.subagent?.let { sub ->
                    val dedupeKey = sub.subagentId.trim().ifEmpty { "sub-step-${step.stepIndex}" }
                    if (seenSubagentIds.add(dedupeKey)) {
                        val effectiveStatus = if (sub.status != CortexStepStatus.UNSPECIFIED) sub.status else step.status
                        val isActive = effectiveStatus == CortexStepStatus.IN_PROGRESS ||
                            effectiveStatus == CortexStepStatus.PENDING ||
                            effectiveStatus == CortexStepStatus.WAITING ||
                            effectiveStatus == CortexStepStatus.BLOCKED
                        collectedTasks.add(
                            ConversationActivityTask(
                                id = "sub-$dedupeKey",
                                kind = ActivityTaskKind.SUBAGENT,
                                title = sub.role.trim().ifEmpty { sub.typeName.trim().ifEmpty { "Subagent" } },
                                status = effectiveStatus,
                                commandText = buildString {
                                    append("invoke_subagent(type=\"")
                                    append(sub.typeName)
                                    append("\", role=\"")
                                    append(sub.role)
                                    if (sub.modelLabel.isNotBlank()) {
                                        append("\", model=\"")
                                        append(sub.modelLabel)
                                    }
                                    append("\")")
                                },
                                outputText = sub.summary.trim().takeIf { it.isNotEmpty() },
                                stepIndex = step.stepIndex,
                                modelLabel = sub.modelLabel.trim().takeIf { it.isNotEmpty() },
                                waitingApprovalTitle = sub.waitingApprovalTitle?.trim()?.takeIf { it.isNotEmpty() },
                                subagentId = sub.subagentId,
                                canStop = isActive && supportsStopSubagent,
                                startedAtEpochMs = step.createdAtEpochMs,
                                finishedAtEpochMs = finishedAt(step),
                            ),
                        )
                    }
                }

                step.dynamicWorkflow?.let { wf ->
                    val dedupeKey = wf.workflowId.trim().ifEmpty { "wf-step-${step.stepIndex}" }
                    if (seenWorkflowIds.add(dedupeKey)) {
                        val phasesPreview = wf.phases.joinToString("\n") { p ->
                            val mark = if (p.isCompleted) "[done]" else if (p.isActive) "[running]" else "[pending]"
                            "$mark ${p.name}"
                        }.trim()
                        collectedTasks.add(
                            ConversationActivityTask(
                                id = "wf-$dedupeKey",
                                kind = ActivityTaskKind.WORKFLOW,
                                title = wf.description.trim().ifEmpty { wf.currentPhase.ifBlank { "Dynamic Workflow" } },
                                status = step.status,
                                commandText = wf.pythonScript.trim().takeIf { it.isNotEmpty() },
                                outputText = phasesPreview.takeIf { it.isNotEmpty() },
                                durationLabel = "${wf.completedAgents}/${wf.totalAgents.coerceAtLeast(1)}",
                                stepIndex = step.stepIndex,
                                canStop = false,
                                startedAtEpochMs = step.createdAtEpochMs,
                                finishedAtEpochMs = finishedAt(step),
                            ),
                        )
                    }
                }
            }

            // Merge live overview subagents not already represented in steps.
            for (sub in overview.activeSubagents) {
                val dedupeKey = sub.subagentId.trim()
                if (dedupeKey.isNotEmpty() && seenSubagentIds.add(dedupeKey)) {
                    val isActive = sub.status == CortexStepStatus.IN_PROGRESS ||
                        sub.status == CortexStepStatus.PENDING ||
                        sub.status == CortexStepStatus.WAITING ||
                        sub.status == CortexStepStatus.BLOCKED
                    collectedTasks.add(
                        ConversationActivityTask(
                            id = "sub-$dedupeKey",
                            kind = ActivityTaskKind.SUBAGENT,
                            title = sub.role.trim().ifEmpty { sub.typeName.ifBlank { "Subagent" } },
                            status = sub.status,
                            commandText = "invoke_subagent(type=\"${sub.typeName}\", role=\"${sub.role}\")",
                            outputText = sub.summary.trim().takeIf { it.isNotEmpty() },
                            modelLabel = sub.modelLabel.trim().takeIf { it.isNotEmpty() },
                            waitingApprovalTitle = sub.waitingApprovalTitle?.trim()?.takeIf { it.isNotEmpty() },
                            subagentId = sub.subagentId,
                            canStop = isActive && supportsStopSubagent,
                        ),
                    )
                }
            }

            // Merge live overview background tasks (e.g., ListBackgroundTasks RPC).
            for (bg in overview.backgroundTasks) {
                val dedupeKey = bg.id.trim()
                if (dedupeKey.isNotEmpty() && seenCommandIds.add(dedupeKey)) {
                    val isActive = bg.status == CortexStepStatus.IN_PROGRESS ||
                        bg.status == CortexStepStatus.PENDING ||
                        bg.status == CortexStepStatus.WAITING ||
                        bg.status == CortexStepStatus.BLOCKED
                    collectedTasks.add(
                        ConversationActivityTask(
                            id = "bg-$dedupeKey",
                            kind = ActivityTaskKind.BACKGROUND,
                            title = bg.title.trim().ifEmpty { formatCommandTitle(null, bg.commandOrKind) },
                            status = bg.status,
                            commandText = bg.commandOrKind.trim().takeIf { it.isNotEmpty() },
                            durationLabel = bg.elapsedLabel.trim().takeIf { it.isNotEmpty() },
                            backgroundTaskId = bg.id,
                            canStop = isActive && supportsCancelBackgroundTask,
                        ),
                    )
                }
            }

            // Preserve waiting -> running -> finished ordering while keeping newest-first within each group.
            val ordered = buildList(collectedTasks.size) {
                collectedTasks.filterTo(this) { it.isWaiting }
                collectedTasks.filterTo(this) { it.isRunning }
                collectedTasks.filterTo(this) { it.isFinished }
            }

            val finalBoard = when {
                fallbackSwarmBoard != null &&
                    (fallbackSwarmBoard.members.isNotEmpty() || fallbackSwarmBoard.posts.isNotEmpty()) ->
                    fallbackSwarmBoard
                resolvedSwarmBoard != null -> resolvedSwarmBoard
                else -> fallbackSwarmBoard
            }
            return ConversationActivitySnapshot(
                tasks = ordered,
                swarmBoard = finalBoard,
            )
        }

        /** The computer says when a step ended, or how long its command took. That helps only when we know when it began. */
        private fun finishedAt(step: CascadeStep, durationMs: Int? = null): Long = when {
            step.completedAtEpochMs > 0L -> step.completedAtEpochMs
            step.requestedInteraction == null && step.createdAtEpochMs > 0L && durationMs != null && durationMs > 0 ->
                step.createdAtEpochMs + durationMs
            else -> 0L
        }

        private fun resolveCommandStatus(stepStatus: CortexStepStatus, exitCode: Int?): CortexStepStatus {
            if (stepStatus != CortexStepStatus.UNSPECIFIED) return stepStatus
            return when {
                exitCode == null -> CortexStepStatus.DONE
                exitCode == 0 -> CortexStepStatus.DONE
                else -> CortexStepStatus.ERROR
            }
        }

        public fun formatCommandTitle(fallbackSummary: String?, commandLine: String): String {
            val cleanSummary = fallbackSummary?.trim().orEmpty()
            if (cleanSummary.isNotEmpty() && !cleanSummary.contains("\n") && cleanSummary.length <= 100) {
                return cleanSummary
            }
            val firstLine = commandLine
                .lineSequence()
                .map { it.trim() }
                .firstOrNull { it.isNotEmpty() && !it.startsWith("#") }
                .orEmpty()
            if (firstLine.isEmpty()) return "Shell command"
            return if (firstLine.length > 96) firstLine.take(95) + "…" else firstLine
        }

        public fun extractMentions(text: String): List<String> {
            val matches = MENTION_REGEX.findAll(text)
            val result = linkedSetOf<String>()
            for (m in matches) {
                m.groupValues.getOrNull(1)?.takeIf { it.isNotEmpty() }?.let { result.add(it) }
            }
            return result.toList()
        }

        private val MENTION_REGEX = Regex("""@([A-Za-z0-9][A-Za-z0-9_-]{0,23})""")
    }
}
