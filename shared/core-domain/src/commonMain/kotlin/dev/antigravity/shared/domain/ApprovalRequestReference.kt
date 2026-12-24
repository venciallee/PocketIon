package dev.antigravity.shared.domain

import dev.antigravity.shared.model.AntigravityCloudDetector
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.RequestedInteraction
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
        return hasSameSlot(other) && step.hasDefinitiveApprovalState() &&
            (!step.isWaitingForUser || namesAnotherActionThan(other))
    }

    /** Whether [step] waits where this request does, for whatever reason. */
    internal fun waitsAtSameStepAs(step: CascadeStep): Boolean = step.isWaitingForUser && hasSameSlot(of(step))

    private fun showsSameRequest(other: ApprovalRequestReference): Boolean =
        hasSameSlot(other) && actionDigest == other.actionDigest && hasSameDetails(other)

    private fun hasSameSlot(other: ApprovalRequestReference): Boolean =
        stepIndex == other.stepIndex && hasSameAsker(other)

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
        !hasSameDetails(other) || sharesOnlyItsKindWith(other)

    /** Both say what they are for, but in terms that can't be compared. */
    private fun sharesOnlyItsKindWith(other: ApprovalRequestReference): Boolean {
        val mine = detailDigests.drop(KIND_DETAILS)
        val theirs = other.detailDigests.drop(KIND_DETAILS)
        return mine.any { it.isNotEmpty() } && theirs.any { it.isNotEmpty() } &&
            mine.zip(theirs).none { (a, b) -> a.isNotEmpty() && b.isNotEmpty() }
    }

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

        /** How many of the details, from the first, only name the kind of request. */
        private const val KIND_DETAILS = 1

        public fun of(step: CascadeStep): ApprovalRequestReference = ApprovalRequestReference(
            targetCascadeId = step.effectiveApprovalTargetCascadeId,
            trajectoryId = if (step.isSubagentWaitingStep) step.sourceTrajectoryId?.trim().orEmpty() else "",
            stepIndex = step.sourceStepIndex ?: step.stepIndex,
            actionDigest = digestOfShownAction(step),
            detailDigests = digestsOfDetails(step),
        )

        /**
         * Whether [live] is certainly not the request that [expected] describes. Unlike [matches], this leaves
         * out the preview, because the same request can be summarized in more than one way.
         */
        internal fun isAnotherRequest(expected: CascadeStep, live: CascadeStep): Boolean =
            of(expected).namesAnotherActionThan(of(live))

        /**
         * Whether both ids name one request. The id from a summary can hold fewer details than the one from the
         * full step.
         */
        public fun nameSameRequest(first: String, second: String): Boolean {
            if (first == second) return true
            val one = decode(first) ?: return false
            val other = decode(second) ?: return false
            return one.hasSameSlot(other) && !one.namesAnotherActionThan(other)
        }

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

        /**
         * Everything that makes a different request, the kind first; empty where the host did not say. Every
         * kind needs a detail here: without one, another request of that kind can't be told apart.
         */
        private fun digestsOfDetails(step: CascadeStep): List<String> {
            val request = step.effectiveRequestedInteraction
            return listOf(
                request?.kind?.name,
                commandOf(step),
                step.knownWorkingDirectory(),
                request?.permission?.action,
                request?.permission?.target,
                request?.permission?.takeIf { it.action == "search" }?.reason,
                nameOf(request?.mcpServerName, step.mcpToolCall?.serverName),
                nameOf(request?.mcpToolName, step.mcpToolCall?.toolName),
                step.mcpToolCall?.argumentsPreview?.takeIf { it.trim() != "{}" },
                request?.executeUrl?.url,
                request?.workflowScript?.pythonScript,
                request?.filePermission?.absolutePathUri?.trim()?.removePrefix("file://")?.trimEnd('/'),
                request?.downloadUrl?.url,
                request?.browserUpload?.fileNames?.joinToString("\n"),
                request?.askQuestion?.question,
                textOfPlainRequest(step),
            ).map { detail -> detail?.trim()?.takeIf { it.isNotEmpty() }?.let { digest(it, DETAIL_DIGEST_LENGTH) }.orEmpty() }
        }

        private fun digest(text: String, length: Int): String = text.encodeUtf8().sha256().hex().take(length)

        /** What the decoders fill in when a host does not name the server or the tool. */
        private val NAMES_FOR_UNKNOWN = setOf("mcp-server", "invoke_tool", "mcp", "tool")

        private fun nameOf(requested: String?, called: String?): String? =
            listOf(requested, called).firstOrNull { !it.isNullOrBlank() && it.trim() !in NAMES_FOR_UNKNOWN }

        /** The host's own words, for the kinds of request that have nothing but them. */
        private fun textOfPlainRequest(step: CascadeStep): String? = step.requestedInteraction?.takeIf {
            it.kind != RequestedInteraction.MemberKind.MCP && it.runCommand == null && it.permission == null &&
                it.filePermission == null && it.askQuestion == null && it.executeUrl == null &&
                it.downloadUrl == null && it.browserUpload == null && it.workflowScript == null
        }?.rawSummary

        private fun commandOf(step: CascadeStep): String? = listOf(
            step.effectiveRequestedInteraction?.runCommand?.proposedCommandLine,
            step.runCommand?.proposedCommandLine,
            step.runCommand?.commandLine,
        ).firstOrNull { !it.isNullOrBlank() }
    }
}
