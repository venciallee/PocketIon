package dev.antigravity.android.ui

import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.InteractionDecision
import dev.antigravity.shared.protocol.ProtocolCompatibilityEngine
import kotlinx.coroutines.CancellationException

/** Answers the request [step] waits with. False when it was settled before, on the computer: this answer changed nothing. */
internal suspend fun AntigravityCoreCoordinator.answerWaitingStep(
    cascadeId: String,
    step: CascadeStep,
    decision: InteractionDecision,
    summary: CascadeSummary?,
): Boolean = try {
    resolveWaitingInteraction(
        cascadeId = cascadeId,
        stepIndex = step.stepIndex,
        decision = decision,
        workspaceUri = summary?.workspaceUri,
        instanceUuidOverride = summary?.originInstanceUuid,
        stepOverride = step,
        failIfAlreadySettled = true,
    )
    true
} catch (e: CancellationException) {
    throw e
} catch (e: Throwable) {
    if (!ProtocolCompatibilityEngine.isInteractionInputNotRegisteredError(e)) throw e
    false
}

/** Whether an answer that threw is known to have failed. While its conversation has to be checked, it may have arrived. */
internal fun AntigravityCoreCoordinator.hasAnswerFailed(cascadeId: String): Boolean =
    isComputerThere && cascadeId !in pendingApprovalChecks.value
