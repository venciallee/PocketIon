package dev.antigravity.shared.domain

import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.RequestedInteraction
import dev.antigravity.shared.protocol.AntigravityRpcError
import dev.antigravity.shared.protocol.ProtocolCompatibilityEngine

/** An unacknowledged decision is never a reason to issue a second write. */
internal fun Throwable.isUncertainApproval(): Boolean = when (this) {
    is AntigravityRpcError.HttpError -> !isNotSent && (statusCode in setOf(408, 502, 503, 504) ||
        ProtocolCompatibilityEngine.isInstanceNotRegisteredError(this))
    is AntigravityRpcError.Unauthorized, is AntigravityRpcError.InvalidEndpoint,
    is AntigravityRpcError.InteractionRejected -> false
    else -> true
}

internal const val APPROVAL_ALREADY_RESOLVED: String = "This approval was already resolved on Desktop."

internal fun CascadeStep.sameApprovalSlot(other: CascadeStep): Boolean =
    effectiveApprovalTargetCascadeId == other.effectiveApprovalTargetCascadeId &&
        (sourceStepIndex ?: stepIndex) == (other.sourceStepIndex ?: other.stepIndex) &&
        (sourceTrajectoryId.isNullOrBlank() || other.sourceTrajectoryId.isNullOrBlank() ||
            sourceTrajectoryId == other.sourceTrajectoryId)

internal fun CascadeStep.samePendingAction(other: CascadeStep): Boolean {
    if (!sameApprovalSlot(other) || !other.isWaitingForUser) return false
    val expected = effectiveRequestedInteraction ?: return false
    val actual = other.effectiveRequestedInteraction ?: return false
    if (expected.kind != actual.kind) return false
    val command = expected.runCommand?.proposedCommandLine ?: runCommand?.commandLine
    val live = actual.runCommand?.proposedCommandLine ?: other.runCommand?.commandLine
    return if (command != null || live != null) {
        val folder = knownWorkingDirectory()
        val liveFolder = other.knownWorkingDirectory()
        !command.isNullOrBlank() && command == live && (folder == null || liveFolder == null || folder == liveFolder)
    } else {
        expected == actual
    }
}

/** What the decoders fill in when a host does not name the folder, as in a conversation list. */
private val FOLDERS_FOR_UNKNOWN = setOf("~", "/workspace")

/** The folder the command runs in, or null where the host did not say. */
internal fun CascadeStep.knownWorkingDirectory(): String? =
    listOf(effectiveRequestedInteraction?.runCommand?.cwd, runCommand?.cwd)
        .firstOrNull { !it.isNullOrBlank() && it.trim() !in FOLDERS_FOR_UNKNOWN }?.trim()

internal fun CascadeStep.hasProposedCommand(): Boolean =
    !effectiveRequestedInteraction?.runCommand?.proposedCommandLine.isNullOrBlank() || !runCommand?.commandLine.isNullOrBlank()

/** Whether the host itself refuses an Allow for this request once it waits for another: it is sent what was shown. */
internal fun CascadeStep.isComparedByHost(): Boolean = when (effectiveRequestedInteraction?.kind) {
    RequestedInteraction.MemberKind.RUN_COMMAND -> hasProposedCommand()
    RequestedInteraction.MemberKind.ASK_QUESTION, RequestedInteraction.MemberKind.ELICITATION -> true
    else -> false
}

internal fun CascadeStep.hasDefinitiveApprovalState(): Boolean =
    isWaitingForUser || status == CortexStepStatus.DONE ||
        status == CortexStepStatus.CANCELLED || status == CortexStepStatus.ERROR

/** Why the last check the user asked for did not settle an unconfirmed approval. */
public enum class ApprovalCheckFailure {
    HOST_UNREACHABLE,
    SIGN_IN_REQUIRED,
    TIMED_OUT,

    /** The host answered, but not yet with the outcome of this request. */
    NO_RESULT,
    OTHER,
}

/** What the "Check status" control of one conversation shows. */
public data class ApprovalCheckProgress(
    public val isChecking: Boolean = false,
    public val failure: ApprovalCheckFailure? = null,
)

internal enum class ApprovalCheckTrigger { MANUAL, AFTER_SUBMIT, HOST_RECOVERED }

internal fun Throwable.toApprovalCheckFailure(): ApprovalCheckFailure = when {
    this is AntigravityRpcError.Unauthorized -> ApprovalCheckFailure.SIGN_IN_REQUIRED
    ProtocolCompatibilityEngine.isInstanceNotRegisteredError(this) -> ApprovalCheckFailure.HOST_UNREACHABLE
    this is AntigravityRpcError.HttpError -> when (statusCode) {
        401, 403 -> ApprovalCheckFailure.SIGN_IN_REQUIRED
        408, 504 -> ApprovalCheckFailure.TIMED_OUT
        502, 503 -> ApprovalCheckFailure.HOST_UNREACHABLE
        else -> ApprovalCheckFailure.OTHER
    }
    else -> ApprovalCheckFailure.OTHER
}

public data class PendingApprovalCheck(
    public val step: CascadeStep,
    public val host: String?,
    public val cloud: Boolean,
)
