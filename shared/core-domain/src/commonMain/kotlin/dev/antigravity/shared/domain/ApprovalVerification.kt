package dev.antigravity.shared.domain

import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CortexStepStatus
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

/** The gate is gone, so there is no failed decision left to report. */
internal fun Throwable.isApprovalAlreadyResolved(): Boolean =
    this is AntigravityRpcError.HttpError && statusCode == 409 && body == APPROVAL_ALREADY_RESOLVED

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
        !command.isNullOrBlank() && command == live &&
            (expected.runCommand?.cwd ?: runCommand?.cwd) == (actual.runCommand?.cwd ?: other.runCommand?.cwd)
    } else {
        expected == actual
    }
}

internal fun CascadeStep.hasDefinitiveApprovalState(): Boolean =
    isWaitingForUser || status == CortexStepStatus.DONE ||
        status == CortexStepStatus.CANCELLED || status == CortexStepStatus.ERROR

public data class PendingApprovalCheck(
    public val step: CascadeStep,
    public val host: String?,
    public val cloud: Boolean,
)
