package dev.antigravity.shared.domain

import dev.antigravity.shared.model.AntigravityCloudDetector
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.WaitingInteractionPreviewFormatter
import okio.ByteString.Companion.encodeUtf8

/**
 * Names the exact request a notification or Live Update showed: who asked, at which step, and for what.
 * The surface sends it back, so a decision reaches that request or nothing at all. A step number alone
 * is not enough: the main agent and a subagent can both wait at the same number, and a rewind reuses it.
 */
public class ApprovalRequestReference private constructor(
    public val targetCascadeId: String,
    public val trajectoryId: String,
    public val stepIndex: Int,
    private val actionDigest: String,
    private val detailDigests: List<String>,
) {
    public val encoded: String
        get() = listOf(
            targetCascadeId,
            trajectoryId,
            stepIndex.toString(),
            actionDigest,
            detailDigests.joinToString(DETAIL_SEPARATOR),
        ).joinToString(SEPARATOR)

    public fun matches(step: CascadeStep): Boolean = step.isWaitingForUser && showsSameRequest(of(step))

    /** Whether [step] is proof that the step of this request has moved on: settled, or waiting for something else. */
    internal fun isContradictedBy(step: CascadeStep): Boolean {
        val other = of(step)
        return stepIndex == other.stepIndex && hasSameAsker(other) && step.hasDefinitiveApprovalState() &&
            (!step.isWaitingForUser || namesAnotherActionThan(other))
    }

    private fun showsSameRequest(other: ApprovalRequestReference): Boolean =
        stepIndex == other.stepIndex &&
            actionDigest == other.actionDigest &&
            hasSameDetails(other) &&
            hasSameAsker(other)

    private fun hasSameAsker(other: ApprovalRequestReference): Boolean =
        (targetCascadeId == other.targetCascadeId ||
            AntigravityCloudDetector.matchesCascadeIdentifier(targetCascadeId, other.targetCascadeId)) &&
            (trajectoryId.isEmpty() || other.trajectoryId.isEmpty() || trajectoryId == other.trajectoryId)

    /** A summary can leave out a detail that the full step has, so only two known values can differ. */
    private fun hasSameDetails(other: ApprovalRequestReference): Boolean =
        detailDigests.size == other.detailDigests.size && detailsKnownToBoth(other).all { (mine, theirs) -> mine == theirs }

    private fun detailsKnownToBoth(other: ApprovalRequestReference): List<Pair<String, String>> =
        detailDigests.zip(other.detailDigests).filter { (mine, theirs) -> mine.isNotEmpty() && theirs.isNotEmpty() }

    private fun namesAnotherActionThan(other: ApprovalRequestReference): Boolean =
        !hasSameDetails(other) ||
            (detailDigests.any { it.isNotEmpty() } &&
                other.detailDigests.any { it.isNotEmpty() } &&
                detailsKnownToBoth(other).isEmpty())

    /** Presents a step read from the asking conversation the way [ownerCascadeId] lists it. */
    internal fun asListedBy(ownerCascadeId: String, live: CascadeStep): CascadeStep =
        if (targetCascadeId == ownerCascadeId) {
            live
        } else {
            live.copy(
                cascadeId = ownerCascadeId,
                sourceCascadeId = targetCascadeId,
                sourceTrajectoryId = trajectoryId.ifEmpty { live.sourceTrajectoryId },
                sourceStepIndex = stepIndex,
            )
        }

    public companion object {
        private const val SEPARATOR = "|"
        private const val DETAIL_SEPARATOR = ","
        private const val ACTION_DIGEST_LENGTH = 32
        private const val DETAIL_DIGEST_LENGTH = 16

        public fun of(step: CascadeStep): ApprovalRequestReference = ApprovalRequestReference(
            targetCascadeId = step.effectiveApprovalTargetCascadeId,
            trajectoryId = if (step.isSubagentWaitingStep) step.sourceTrajectoryId?.trim().orEmpty() else "",
            stepIndex = step.sourceStepIndex ?: step.stepIndex,
            actionDigest = digestOfShownAction(step),
            detailDigests = digestsOfDetails(step),
        )

        /**
         * Whether [live] is certainly not the request that [expected] describes. Unlike [matches], this leaves
         * out the shown text, because the iOS app hands over steps that do not carry all of it.
         */
        internal fun isAnotherRequest(expected: CascadeStep, live: CascadeStep): Boolean =
            of(expected).namesAnotherActionThan(of(live))

        public fun decode(encoded: String?): ApprovalRequestReference? {
            val parts = encoded?.split(SEPARATOR) ?: return null
            if (parts.size < 5) return null
            val (trajectoryId, stepIndex, digest, details) = parts.takeLast(4)
            val target = parts.dropLast(4).joinToString(SEPARATOR)
            val index = stepIndex.toIntOrNull()?.takeIf { it >= 0 } ?: return null
            if (target.isBlank() || digest.length != ACTION_DIGEST_LENGTH) return null
            return ApprovalRequestReference(target, trajectoryId, index, digest, details.split(DETAIL_SEPARATOR))
        }

        private fun digestOfShownAction(step: CascadeStep): String {
            val kind = step.effectiveRequestedInteraction?.kind?.name.orEmpty()
            val shown = WaitingInteractionPreviewFormatter.formatPreview(step, includeSubagentRole = false).orEmpty()
            return digest("$kind\n$shown", ACTION_DIGEST_LENGTH)
        }

        /** What the preview leaves out although it makes a different request; empty where the host did not say. */
        private fun digestsOfDetails(step: CascadeStep): List<String> {
            val request = step.effectiveRequestedInteraction
            return listOf(
                commandOf(step),
                step.knownWorkingDirectory(),
                request?.permission?.action,
                request?.permission?.target,
                request?.mcpServerName,
                request?.mcpToolName,
                step.mcpToolCall?.argumentsPreview?.takeIf { it.trim() != "{}" },
                request?.executeUrl?.url,
                request?.workflowScript?.pythonScript,
            ).map { detail -> detail?.trim()?.takeIf { it.isNotEmpty() }?.let { digest(it, DETAIL_DIGEST_LENGTH) }.orEmpty() }
        }

        private fun digest(text: String, length: Int): String = text.encodeUtf8().sha256().hex().take(length)

        private fun commandOf(step: CascadeStep): String? = listOf(
            step.effectiveRequestedInteraction?.runCommand?.proposedCommandLine,
            step.runCommand?.proposedCommandLine,
            step.runCommand?.commandLine,
        ).firstOrNull { !it.isNullOrBlank() }

    }
}
