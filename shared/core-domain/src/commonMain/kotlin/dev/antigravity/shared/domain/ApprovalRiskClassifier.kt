package dev.antigravity.shared.domain

import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.RequestedInteraction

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
     * Returns true when a batch approval failure message represents a transient transport/network error
     * eligible for one silent retry.
     */
    public fun isRetryableTransportError(message: String): Boolean {
        val lower = message.trim().lowercase()
        if (lower.isEmpty()) return false
        val nonRetryableTokens = listOf(
            "400", "401", "403", "404", "unauthorized", "forbidden",
            "schema", "unsupported", "missing conversation", "invalid",
        )
        if (nonRetryableTokens.any { lower.contains(it) }) {
            return false
        }
        val transportTokens = listOf(
            "timed out", "timeout", "504", "503", "502", "network",
            "offline", "unreachable", "connection", "reset", "refused",
            "eof", "broken pipe", "socket", "didn't answer", "didn’t answer",
            "did not answer", "did not respond", "could not connect",
            "unable to reach", "dns", "lost", "transport", "host unavailable",
        )
        return transportTokens.any { lower.contains(it) }
    }

    /**
     * Formats a batch approval failure reason into a concise single-line detail for the Home row.
     */
    public fun conciseFailureReason(rawReason: String, isChinese: Boolean = false): String {
        val trimmed = rawReason.trim()
        if (trimmed.isEmpty()) {
            return if (isChinese) "主机未响应" else "host didn’t answer"
        }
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
        if (isHostNoAnswer) {
            return if (isChinese) "主机未响应" else "host didn’t answer"
        }
        val firstLine = trimmed.lineSequence().firstOrNull()?.trim().orEmpty().ifEmpty { trimmed }
        return if (firstLine.endsWith(".")) firstLine.dropLast(1) else firstLine
    }
}

/**
 * Snapshot of a single pending item presented in the Approve All sheet.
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
) {
    public fun toTarget(): BatchApprovalTarget = BatchApprovalTarget(
        cascadeId = cascadeId,
        expectedStepIndex = stepIndex,
        expectedCommandPreview = commandPreview,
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
)

/**
 * Outcome for a single item in a batch approval run.
 */
public sealed interface BatchApprovalItemOutcome {
    public data object Approved : BatchApprovalItemOutcome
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
