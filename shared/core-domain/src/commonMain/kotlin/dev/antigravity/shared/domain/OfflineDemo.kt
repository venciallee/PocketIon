package dev.antigravity.shared.domain

import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.ArtifactSnapshot
import dev.antigravity.shared.model.AutomationItem
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.CodeActionPayload
import dev.antigravity.shared.model.ContextCandidateCategory
import dev.antigravity.shared.model.ContextCandidateItem
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.PlannerResponsePayload
import dev.antigravity.shared.model.SwarmBoardPayload

/**
 * What the offline demo shows: the made-up data of the pictures, but its times end at [nowEpochMs] and go on from there,
 * every conversation has something in it, and files belong to their project.
 */
internal class OfflineDemo(nowEpochMs: Long) {
    private val shiftMs = nowEpochMs - EsddVerificationFixtures.BASE_NOW_EPOCH_MS // Only in the offline demo. no-prod-mock-leak: allow

    val summaries: List<CascadeSummary> =
        EsddVerificationFixtures.summaries.map { it.copy(updatedAtEpochMs = moved(it.updatedAtEpochMs)) }

    val automations: List<AutomationItem> = EsddVerificationFixtures.automations.map { automation -> // Only in the offline demo. no-prod-mock-leak: allow
        automation.copy(
            lastRunAtEpochMs = moved(automation.lastRunAtEpochMs),
            recentRuns = automation.recentRuns.map { it.copy(atEpochMs = moved(it.atEpochMs)) },
        )
    }

    val artifacts: List<ArtifactSnapshot> =
        EsddVerificationFixtures.artifacts.map { it.copy(updatedAtEpochMs = moved(it.updatedAtEpochMs)) }

    val swarmBoard: SwarmBoardPayload = EsddVerificationFixtures.swarmBoard.let { board -> // Only in the offline demo. no-prod-mock-leak: allow
        board.copy(posts = board.posts.map { it.copy(createdAtEpochMs = moved(it.createdAtEpochMs)) })
    }

    val contextCandidates: List<ContextCandidateItem> =
        EsddVerificationFixtures.contextCandidates.map { it.copy(isSelected = false, targetUri = LEDGER_URIS[it.id]) } +
            WEB_CONSOLE_CANDIDATES

    /** Short conversations for the rows that have none on the pictures, where nobody opens them. */
    fun stepsByCascade(written: Map<String, List<CascadeStep>>): Map<String, List<CascadeStep>> {
        val moved = written.mapValues { (_, steps) -> steps.map { moved(it) } }
        val missing = summaries.filter { it.cascadeId !in moved }.associate { it.cascadeId to shortConversation(it) }
        return moved + missing
    }

    private fun shortConversation(summary: CascadeSummary): List<CascadeStep> {
        val asked = CascadeStep(
            cascadeId = summary.cascadeId,
            stepIndex = 0,
            type = CortexStepType.USER_INPUT,
            status = CortexStepStatus.DONE,
            createdAtEpochMs = summary.updatedAtEpochMs - SHORT_TURN_MS,
            userInput = PROMPTS[summary.cascadeId] ?: summary.title,
        )
        val answered = reply(
            cascadeId = summary.cascadeId,
            stepIndex = 1,
            text = summary.lastMessagePreview.orEmpty().ifBlank { summary.title },
            atEpochMs = summary.updatedAtEpochMs,
        )
        if (summary.status != CortexStepStatus.IN_PROGRESS) return listOf(asked, answered)
        val atWork = CascadeStep(
            cascadeId = summary.cascadeId,
            stepIndex = 2,
            type = CortexStepType.CODE_ACTION,
            status = CortexStepStatus.IN_PROGRESS,
            createdAtEpochMs = summary.updatedAtEpochMs,
            codeAction = CodeActionPayload(
                targetFileUri = "${summary.workspaceUri}/$TOKENS_FILE",
                description = summary.title,
                additions = summary.totalAdditions,
                deletions = summary.totalDeletions,
            ),
        )
        return listOf(asked, answered, atWork)
    }

    private fun moved(step: CascadeStep): CascadeStep = step.copy(
        createdAtEpochMs = moved(step.createdAtEpochMs),
        completedAtEpochMs = moved(step.completedAtEpochMs),
        movedToBackgroundAtEpochMs = moved(step.movedToBackgroundAtEpochMs),
    )

    /** `0` says that there is no time, so it stays. */
    private fun moved(epochMs: Long): Long = if (epochMs > 0L) epochMs + shiftMs else epochMs

    companion object {
        private const val SHORT_TURN_MS = 240_000L
        private const val LEDGER = "file:///Users/dev/code/ledger-svc" // Only in the offline demo. no-prod-mock-leak: allow
        private const val WEB_CONSOLE = "cloud://acme/web-console"
        private const val TOKENS_FILE = "src/theme/tokens.ts"

        private val PROMPTS = mapOf(
            "cas-release-checklist" to "Go through the release checklist for v2.3 and write the walkthrough.",
            "cas-upgrade-go" to "Upgrade ledger-svc to Go 1.25 and fix whatever breaks.",
            "cas-dark-mode-cloud" to "Add dark mode to the settings page.",
            "cas-audit-bundle-size" to "Find out what makes the web bundle so big.",
            "cas-idempotency-payouts" to "Give payouts idempotency keys, so that a retry never pays twice.",
            "cas-pgx-v5-migration" to "Move the settlement store to pgx v5.",
        )

        private val LEDGER_URIS = mapOf(
            "ctx-ratelimit" to "$LEDGER/internal/middleware/ratelimit.go",
            "ctx-load-folder" to "$LEDGER/load",
        )

        private val WEB_CONSOLE_CANDIDATES = listOf(
            webConsoleFile("ctx-dark-mode-toggle", "src/pages/settings/DarkModeToggle.tsx"),
            webConsoleFile("ctx-tokens", TOKENS_FILE),
            ContextCandidateItem(
                id = "ctx-theme-folder",
                category = ContextCandidateCategory.FOLDER,
                title = "theme/",
                subtitle = "src",
                chipLabel = "@theme/",
                targetUri = "$WEB_CONSOLE/src/theme",
            ),
        )

        private fun webConsoleFile(id: String, path: String): ContextCandidateItem {
            val name = path.substringAfterLast('/')
            return ContextCandidateItem(
                id = id,
                category = ContextCandidateCategory.FILES,
                title = name,
                subtitle = path.substringBeforeLast('/'),
                chipLabel = "@$name",
                targetUri = "$WEB_CONSOLE/$path",
            )
        }

        /** Nobody works on a message here. Saying so is better than a message with nothing after it. */
        fun replyWords(language: AppLanguage): String = language.t(
            "This is the offline demo, so no agent works on your message.",
            "这里是离线演示，没有 Agent 处理你的消息。",
        )

        fun reply(cascadeId: String, stepIndex: Int, text: String, atEpochMs: Long): CascadeStep = CascadeStep(
            cascadeId = cascadeId,
            stepIndex = stepIndex,
            type = CortexStepType.PLANNER_RESPONSE,
            status = CortexStepStatus.DONE,
            createdAtEpochMs = atEpochMs,
            plannerResponse = PlannerResponsePayload(response = text),
        )
    }
}
