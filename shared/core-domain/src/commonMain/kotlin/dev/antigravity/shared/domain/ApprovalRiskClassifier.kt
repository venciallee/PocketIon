package dev.antigravity.shared.domain

import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.ComputerWords
import dev.antigravity.shared.model.InteractionDecision
import dev.antigravity.shared.model.RequestedInteraction
import dev.antigravity.shared.model.StoredErrorWords
import dev.antigravity.shared.protocol.InteractionBuilder

/**
 * Risk tier for a pending agent command approval.
 * Parity with iOS `WatchApprovalRiskLevel` in `AntigravityData`.
 */
public enum class ApprovalRiskLevel {
    LOW,
    STANDARD,
    HIGH,
}

public data class ApprovalRiskClassification(
    public val level: ApprovalRiskLevel,
    public val reason: String,
)

/**
 * Deterministic command risk classifier shared by Android and KMP callers,
 * matching iOS `WatchApprovalRiskClassifier` token-for-token.
 */
public object ApprovalRiskClassifier {
    private val highRiskTokens: List<String> = listOf(
        "rm ", "rm\t", "rmdir", "sudo ", "git push", "--force", " -f ", "reset --hard",
        "clean -f", "chmod ", "chown ", "curl ", "wget ", "| sh", "| bash", "| zsh",
        "dd ", "mkfs", "kill ", "pkill ", "drop table", "truncate ", "migrate",
        "deploy", "publish", "brew install", "pip install", "npm install", "npm i ",
        "yarn add", "pnpm add", "docker rm", "docker rmi", "kubectl delete",
        "kubectl apply", "terraform apply", "terraform destroy", "eval ", "> /", ">> /",
        "gh pr merge", "--delete-branch",
    )

    private val shellMetaTokens: List<String> = listOf(
        ";", "&&", "||", "|", ">", "<", "`", "$(",
    )

    private val safeReadOnlyOrTestPrefixes: List<String> = listOf(
        "pytest", "python -m pytest", "python3 -m pytest",
        "swift test", "go test", "cargo test", "npm test", "pnpm test", "yarn test",
        "gradle test", "./gradlew test", "jest", "vitest",
        "git status", "git diff", "git log", "git branch", "git show",
        "ls", "pwd", "rg ", "grep ", "cat ", "head ", "tail ", "wc ", "which ",
        "ruff check", "eslint", "swiftlint", "ktlint", "golangci-lint",
    )

    public fun classify(commandLine: String): ApprovalRiskClassification {
        val normalized = commandLine
            .replace("\n", " ")
            .trim()
            .lowercase()

        if (normalized.isEmpty()) {
            return ApprovalRiskClassification(
                level = ApprovalRiskLevel.STANDARD,
                reason = "Requires confirmation",
            )
        }

        if (normalized.contains("gh pr merge")) {
            val reason = if (normalized.contains("--delete-branch")) {
                "Merges into main · deletes the branch"
            } else {
                "Merges a pull request"
            }
            return ApprovalRiskClassification(
                level = ApprovalRiskLevel.HIGH,
                reason = reason,
            )
        }

        if (normalized == "rm" || highRiskTokens.any { normalized.contains(it) }) {
            return ApprovalRiskClassification(
                level = ApprovalRiskLevel.HIGH,
                reason = "Destructive, privileged, or external mutation",
            )
        }

        val containsShellChaining = shellMetaTokens.any { normalized.contains(it) }
        if (!containsShellChaining) {
            for (prefix in safeReadOnlyOrTestPrefixes) {
                if (
                    normalized == prefix ||
                    normalized.startsWith("$prefix ") ||
                    (prefix.endsWith(" ") && normalized.startsWith(prefix))
                ) {
                    return ApprovalRiskClassification(
                        level = ApprovalRiskLevel.LOW,
                        reason = "Read-only or local test command",
                    )
                }
            }
        }

        return ApprovalRiskClassification(
            level = ApprovalRiskLevel.STANDARD,
            reason = "Executes command in workspace",
        )
    }

    /**
     * Formats a batch approval failure reason into a concise single-line detail for the Home row.
     * [computer] is the name of the one that was asked. Empty when nobody knows why.
     */
    public fun conciseFailureReason(
        rawReason: String,
        computer: String?,
        language: AppLanguage,
        isCloudRelay: Boolean = false,
    ): String {
        val trimmed = rawReason.trim()
        val noAnswer = ComputerWords.didntAnswer(computer, language).trimEnd('.', '。')
        if (trimmed.isEmpty()) return noAnswer
        val lower = trimmed.lowercase()
        val isHostNoAnswer = lower.contains("timed out") ||
            lower.contains("timeout") ||
            lower.contains("504") ||
            lower.contains("didn't answer") ||
            lower.contains("didn’t answer") ||
            lower.contains("did not answer") ||
            lower.contains("did not respond") ||
            lower.contains("could not connect") ||
            lower.contains("unable to reach") ||
            lower.contains("unreachable") ||
            lower.contains("connection refused") ||
            lower.contains("network connection was lost")
        if (isHostNoAnswer) return noAnswer
        val firstLine = trimmed.lineSequence().firstOrNull()?.trim().orEmpty().ifEmpty { trimmed }
        return StoredErrorWords.why(firstLine, computer, language, isCloudRelay).orEmpty().removeSuffix(".").removeSuffix("。")
    }
}

/**
 * Default decision for Home one-tap `Approve` / `Approve all`.
 *
 * Uses conversation-scoped allowance (`PERMISSION_SCOPE_CONVERSATION`) for non-high-risk
 * requests whose wire schema supports scoped grants (e.g. `FILE_PERMISSION`, `PERMISSION`,
 * `EXECUTE_URL`, `DOWNLOAD_URL`), never promoting Home taps to global `AlwaysAllow`.
 * Commands, MCP tools, unrecognized kinds, and high-risk requests stay `AllowOnce`.
 */
public fun homeBatchApprovalDecision(
    step: CascadeStep?,
    riskLevel: ApprovalRiskLevel,
): InteractionDecision {
    val requested = step?.effectiveRequestedInteraction ?: return InteractionDecision.AllowOnce
    if (riskLevel == ApprovalRiskLevel.HIGH) return InteractionDecision.AllowOnce
    return if (InteractionBuilder.supportsWireScope(requested)) {
        InteractionDecision.AllowInConversation
    } else {
        InteractionDecision.AllowOnce
    }
}

/**
 * Snapshot of one waiting step inside a conversation captured when Home `Approve` is tapped.
 */
public data class BatchApprovalStepSnapshot(
    public val waitingInteractionKey: String,
    public val stepIndex: Int,
    public val expectedCommandPreview: String,
    public val isSubagent: Boolean = false,
    public val sourceCascadeId: String? = null,
)

/**
 * Snapshot of a single pending item resolved by Home one-tap Approve all.
 */
public data class BatchApprovalItem(
    public val cascadeId: String,
    public val title: String,
    public val stepIndex: Int?,
    public val commandPreview: String,
    public val isCommandPreview: Boolean,
    public val isQuestionOnly: Boolean,
    public val riskLevel: ApprovalRiskLevel,
    public val riskReason: String?,
    public val isPreselected: Boolean,
    public val updatedAtEpochMs: Long,
    public val opensPage: Boolean = false,
    public val pendingSteps: List<BatchApprovalStepSnapshot> = emptyList(),
) {
    public fun toTarget(): BatchApprovalTarget = BatchApprovalTarget(
        cascadeId = cascadeId,
        expectedStepIndex = stepIndex,
        expectedCommandPreview = commandPreview,
        expectedSteps = pendingSteps,
    )
}

/**
 * Immutable snapshot passed to batch resolution so the store can verify the pending
 * step index and command have not changed before dispatching the allow RPC.
 */
public data class BatchApprovalTarget(
    public val cascadeId: String,
    public val expectedStepIndex: Int?,
    public val expectedCommandPreview: String,
    public val expectedSteps: List<BatchApprovalStepSnapshot> = emptyList(),
)

/**
 * Outcome for a single item in a batch approval run.
 */
public sealed interface BatchApprovalItemOutcome {
    public data object Approved : BatchApprovalItemOutcome
    public data object Checking : BatchApprovalItemOutcome
    public data object Changed : BatchApprovalItemOutcome
    public data object SkippedQuestion : BatchApprovalItemOutcome
    public data class Failed(public val message: String) : BatchApprovalItemOutcome
}

internal fun extractBatchApprovalCommandLine(
    step: CascadeStep?,
    summary: CascadeSummary,
    previewFallback: String,
): Pair<String, Boolean> {
    val cmd = step?.runCommand?.commandLine?.trim()?.takeIf { it.isNotEmpty() }
        ?: step?.effectiveRequestedInteraction?.runCommand?.proposedCommandLine?.trim()?.takeIf { it.isNotEmpty() }
    if (cmd != null) {
        return cmd to true
    }
    val isRunCommandKind = step?.effectiveRequestedInteraction?.kind == RequestedInteraction.MemberKind.RUN_COMMAND
    val resolvedPreview = previewFallback.trim().ifEmpty {
        summary.pendingInteractionTitle?.trim().orEmpty()
    }
    return resolvedPreview to isRunCommandKind
}
