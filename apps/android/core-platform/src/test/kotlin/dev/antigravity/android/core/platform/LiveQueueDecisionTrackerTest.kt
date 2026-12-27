package dev.antigravity.android.core.platform

import dev.antigravity.shared.domain.ApprovalRequestReference
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.LiveProgressPhase
import dev.antigravity.shared.model.LiveProgressSnapshot
import dev.antigravity.shared.model.LiveQueueActionKind
import dev.antigravity.shared.model.LiveQueueGroup
import dev.antigravity.shared.model.LiveQueueItem
import dev.antigravity.shared.model.LiveQueueState
import dev.antigravity.shared.model.RunCommandPayload
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the live card shows between a tap on Deny or Stop and the computer's answer. */
class LiveQueueDecisionTrackerTest {

    private val now = 1_750_000_000_000L
    private val tracker = LiveQueueDecisionTracker()
    private val deny = LiveQueueTap("cas-a", LiveQueueActionKind.DENY, stepIndex = 12, requestId = "request-a")
    private val stop = LiveQueueTap("cas-a", LiveQueueActionKind.STOP)

    private fun waitingCard(
        cascadeId: String = "cas-a",
        stepIndex: Int? = 12,
        requestId: String? = "request-a",
        queueCount: Int = 1,
    ) = LiveProgressSnapshot(
        cascadeId = cascadeId,
        cascadeTitle = "Add rate limiter",
        hostName = "MacBook Pro",
        workspaceName = "ledger-svc",
        branchName = "main",
        phase = LiveProgressPhase.WAITING_APPROVAL,
        currentStepIndex = 4,
        totalSteps = 7,
        activeToolAction = "",
        pendingApprovalCommand = "npm test",
        waitingTaskCount = 1,
        lastUpdatedAtEpochMs = now,
        queueCount = queueCount,
        frontCascadeId = cascadeId,
        frontPhase = LiveProgressPhase.WAITING_APPROVAL,
        frontWaitingTaskCount = 1,
        pendingApprovalStepIndex = stepIndex,
        pendingApprovalRequestId = requestId,
    )

    private fun waitingItem(requestId: String? = "request-a", stepIndex: Int? = 12) = LiveQueueItem(
        cascadeId = "cas-a",
        group = LiveQueueGroup.NEEDS_YOU,
        pendingApprovalStepIndex = stepIndex,
        pendingApprovalRequestId = requestId,
        updatedAtEpochMs = now,
    )

    /** The id of one command at step 12. The list often does not know the [folder] that the full step has. */
    private fun commandId(folder: String, command: String = "npm test") = ApprovalRequestReference.of(
        CascadeStep(
            cascadeId = "cas-a",
            stepIndex = 12,
            type = CortexStepType.RUN_COMMAND,
            status = CortexStepStatus.WAITING,
            runCommand = RunCommandPayload(commandId = "c", commandLine = command, cwd = folder),
        ),
    ).encoded

    private fun render(card: LiveProgressSnapshot, isChinese: Boolean = false, atMs: Long = now) =
        AndroidLiveUpdateBuilder.buildRenderSpec(
            snapshot = tracker.applyTo(card, nowEpochMs = atMs),
            isChinese = isChinese,
            nowEpochMs = now,
        )

    @Test
    fun `a tap shows progress and takes the answer buttons off`() {
        assertTrue(tracker.begin(deny))

        val spec = render(waitingCard())
        assertEquals("Denying…", spec.subtitle)
        assertEquals("Denying…", spec.publicSubtitle)
        assertEquals("Add rate limiter", spec.publicTitle)
        assertEquals("Sending", spec.chipText)
        assertTrue(spec.actions.isEmpty())
        assertEquals("正在拒绝…", render(waitingCard(), isChinese = true).subtitle)
        assertEquals(
            listOf(LiveUpdateActionSlot.NEXT),
            render(waitingCard(queueCount = 3)).actions.map { it.slot },
        )
    }

    @Test
    fun `a second tap on the same request is ignored until the first has ended`() {
        assertFalse(tracker.isSending(deny))
        assertTrue(tracker.begin(deny))
        assertTrue(tracker.isSending(deny))
        assertFalse(tracker.begin(deny))

        tracker.fail(deny, nowEpochMs = now)
        assertFalse(tracker.isSending(deny))
        assertTrue(tracker.begin(deny))
    }

    @Test
    fun `a newer request can be answered while the older answer is on its way`() {
        val newer = deny.copy(stepIndex = 15, requestId = "request-b")
        assertTrue(tracker.begin(deny))
        assertFalse(tracker.isSending(newer))
        assertTrue(tracker.begin(newer))

        // The late result of the first tap must not touch the second one.
        tracker.fail(deny, nowEpochMs = now)
        tracker.clear(deny)
        assertTrue(tracker.isSending(newer))
        assertEquals("Denying…", render(waitingCard(stepIndex = 15, requestId = "request-b")).subtitle)
    }

    @Test
    fun `a request is recognized in the short and in the full version of its step`() {
        val short = commandId(folder = "")
        val full = commandId(folder = "/Users/dev/ledger-svc")
        assertNotEquals(short, full)
        val tap = deny.copy(requestId = short)
        assertTrue(tracker.begin(tap))

        assertEquals("Denying…", render(waitingCard(requestId = full)).subtitle)
        assertFalse(tracker.begin(tap.copy(requestId = full)))
        val another = waitingCard(requestId = commandId(folder = "", command = "rm -r build"))
        assertEquals(another, tracker.applyTo(another, nowEpochMs = now))
    }

    @Test
    fun `a rebuilt card keeps the progress text when the list already says running`() {
        tracker.begin(deny)

        val rebuilt = waitingCard().copy(
            phase = LiveProgressPhase.RUNNING,
            frontPhase = LiveProgressPhase.RUNNING,
            pendingApprovalStepIndex = null,
            pendingApprovalRequestId = null,
        )
        val spec = render(rebuilt)
        assertEquals("Denying…", spec.subtitle)
        assertFalse(spec.hasStopAction)
    }

    @Test
    fun `another conversation or a newer request is left alone`() {
        val others = listOf(
            waitingCard(cascadeId = "cas-b"),
            waitingCard(stepIndex = 15, requestId = "request-b"),
            waitingCard(stepIndex = 15, requestId = null),
        )
        tracker.begin(deny)
        others.forEach { assertEquals(it, tracker.applyTo(it, nowEpochMs = now)) }

        tracker.fail(deny, nowEpochMs = now)
        others.forEach { assertEquals(it, tracker.applyTo(it, nowEpochMs = now)) }
    }

    @Test
    fun `a failure brings the buttons back and says what to do`() {
        tracker.begin(deny)
        tracker.fail(deny, nowEpochMs = now)

        val spec = render(waitingCard())
        assertEquals("Couldn’t deny · Open the app to retry", spec.subtitle)
        assertEquals("Couldn’t deny · Open the app to retry", spec.publicSubtitle)
        assertTrue(spec.hasDenyAction)
        assertEquals("无法拒绝 · 打开应用重试", render(waitingCard(), isChinese = true).subtitle)
    }

    @Test
    fun `the failure text goes away after a minute or once the request is gone`() {
        tracker.begin(deny)
        tracker.fail(deny, nowEpochMs = now)
        val card = waitingCard()

        assertEquals(card, tracker.applyTo(card, nowEpochMs = now + LiveQueueDecisionTracker.FAILURE_VISIBLE_MS))
        val running = card.copy(phase = LiveProgressPhase.RUNNING)
        assertEquals(running, tracker.applyTo(running, nowEpochMs = now))
    }

    @Test
    fun `a failed stop is not silent`() {
        val running = waitingCard().copy(
            phase = LiveProgressPhase.RUNNING,
            frontPhase = LiveProgressPhase.RUNNING,
            pendingApprovalCommand = null,
            pendingApprovalStepIndex = null,
            pendingApprovalRequestId = null,
        )
        assertTrue(tracker.begin(stop))
        assertEquals("Stopping…", render(running).subtitle)

        tracker.fail(stop, nowEpochMs = now)
        val spec = render(running)
        assertEquals("Couldn’t stop · Open the app to retry", spec.subtitle)
        assertTrue(spec.hasStopAction)
    }

    @Test
    fun `a confirmed answer leaves nothing behind`() {
        tracker.begin(deny)
        tracker.clear(deny)

        val card = waitingCard()
        assertEquals(card, tracker.applyTo(card, nowEpochMs = now))
        assertNull(tracker.applyTo(card, nowEpochMs = now).processingAction)
    }

    @Test
    fun `a card that is no longer live does not claim to be sending`() {
        tracker.begin(deny)

        val spec = render(waitingCard().copy(isStale = true))
        assertEquals("Not live in background · Tap to check", spec.subtitle)
    }

    @Test
    fun `a confirmed deny only removes the answered request from the latest queue`() {
        val arrivedMeanwhile = LiveQueueItem(
            cascadeId = "cas-c",
            group = LiveQueueGroup.NEEDS_YOU,
            updatedAtEpochMs = now + 1,
        )
        fun conversationsAfterDeny(vararg items: LiveQueueItem): List<String> =
            AndroidLiveQueuePolicy.afterConfirmedDecision(
                state = LiveQueueState(items = items.toList(), focusCascadeId = items.first().cascadeId),
                tap = deny,
                nowEpochMs = now + 2,
            ).remainingState.items.map { it.cascadeId }

        assertEquals(listOf("cas-c"), conversationsAfterDeny(arrivedMeanwhile, waitingItem()))
        assertEquals(listOf("cas-a"), conversationsAfterDeny(waitingItem().copy(group = LiveQueueGroup.RUNNING)))
        assertEquals(listOf("cas-a"), conversationsAfterDeny(waitingItem(requestId = "request-b", stepIndex = 15)))
        assertEquals(listOf("cas-a"), conversationsAfterDeny(waitingItem(requestId = null, stepIndex = 15)))
    }

    @Test
    fun `read is shown briefly before the card moves on`() {
        assertEquals(400L, AndroidLiveQueuePolicy.MARK_READ_NEXT_CARD_DELAY_MS)
        assertEquals(1_000L, AndroidLiveQueuePolicy.MARK_READ_LAST_ITEM_CANCEL_DELAY_MS)
    }
}
