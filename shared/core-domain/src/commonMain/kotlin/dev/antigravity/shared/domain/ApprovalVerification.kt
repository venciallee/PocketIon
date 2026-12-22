package dev.antigravity.shared.domain

import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.RequestedInteraction
import dev.antigravity.shared.protocol.AntigravityRpcError
import dev.antigravity.shared.protocol.ProtocolCompatibilityEngine

/** An unacknowledged decision is never a reason to issue a second write. */
internal fun Throwable.isUncertainApproval(): Boolean = when (this) {
    is AntigravityRpcError.HttpError -> statusCode in setOf(408, 502, 503, 504) ||
        ProtocolCompatibilityEngine.isInstanceNotRegisteredError(this)
    is AntigravityRpcError.Unauthorized, is AntigravityRpcError.InvalidEndpoint,
    is AntigravityRpcError.InteractionRejected -> false
    else -> true
}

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

public data class PendingApprovalCheck(
    public val step: CascadeStep,
    public val host: String?,
    public val cloud: Boolean,
)
