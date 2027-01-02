package dev.antigravity.android.core.platform

import dev.antigravity.shared.model.ConversationNotificationEvent
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.LiveActionRejectionReason
import dev.antigravity.shared.model.LiveProgressPhase
import dev.antigravity.shared.model.LiveProgressSnapshot
import dev.antigravity.shared.model.LiveQueue
import dev.antigravity.shared.model.LiveQueueGroup
import dev.antigravity.shared.model.LiveQueueItem
import dev.antigravity.shared.model.LiveQueueState
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class AndroidLiveUpdateQueueTest {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private fun sampleItem(
        id: String,
        group: LiveQueueGroup,
        title: String = "Task $id",
        updatedAtMs: Long = 1_700_000_000_000L,
        stepIndex: Int = 4,
        totalSteps: Int = 7,
        pendingStepIndex: Int? = if (group == LiveQueueGroup.NEEDS_YOU) 5 else null,
        pendingCommand: String? = if (group == LiveQueueGroup.NEEDS_YOU) "npm test -- --watch=false" else null,
        isUnread: Boolean = group == LiveQueueGroup.UNREAD || group == LiveQueueGroup.FAILED,
    ): LiveQueueItem = LiveQueueItem(
        cascadeId = id,
        title = title,
        group = group,
        status = when (group) {
            LiveQueueGroup.NEEDS_YOU -> CortexStepStatus.WAITING
            LiveQueueGroup.RUNNING -> CortexStepStatus.IN_PROGRESS
            LiveQueueGroup.FAILED -> CortexStepStatus.ERROR
            LiveQueueGroup.UNREAD -> CortexStepStatus.DONE
        },
        updatedAtEpochMs = updatedAtMs,
        hostName = "Studio-Mac",
        workspaceName = "ledger-svc",
        branchName = "main",
        currentStepIndex = stepIndex,
        totalSteps = totalSteps,
        pendingApprovalStepIndex = pendingStepIndex,
        pendingApprovalCommand = pendingCommand,
        activeToolAction = if (group == LiveQueueGroup.RUNNING) "Running tests" else "",
        isHostOnline = true,
        isUnread = isUnread,
    )

    @Test
    fun legacyLiveProgressSnapshotJsonDecodesCleanlyWithDefaults() {
        val legacyJson = """
            {
              "cascadeId": "legacy-1",
              "cascadeTitle": "Migrate schema",
              "hostName": "Studio-Mac",
              "workspaceName": "core-api",
              "branchName": "main",
              "phase": "RUNNING",
              "currentStepIndex": 2,
              "totalSteps": 5,
              "activeToolAction": "Editing"
            }
        """.trimIndent()

        val decoded = json.decodeFromString<LiveProgressSnapshot>(legacyJson)
        assertEquals("legacy-1", decoded.cascadeId)
        assertEquals(0, decoded.focusIndex)
        assertEquals(1, decoded.queueCount)
        assertEquals(0, decoded.unreadCount)
        assertEquals(0L, decoded.finishedAtEpochMs)
        assertFalse(decoded.isJustRead)
        assertEquals(0L, decoded.shownAtEpochMs)
        assertNull(decoded.frontCascadeId)
        assertNull(decoded.frontPhase)
        assertEquals(0, decoded.frontCurrentStepIndex)
        assertEquals(0, decoded.frontTotalSteps)
        assertEquals(0, decoded.frontWaitingTaskCount)
        assertEquals(0, decoded.frontRunningTaskCount)
        assertNull(decoded.pendingApprovalStepIndex)
        assertNull(decoded.pendingApprovalRequestId)
    }

    @Test
    fun resilientPhaseEnumHandlesUnreadFailedAndUnknownValues() {
        val unreadEncoded = json.encodeToString(LiveProgressPhase.UNREAD)
        val failedEncoded = json.encodeToString(LiveProgressPhase.FAILED)
        assertEquals(LiveProgressPhase.UNREAD, json.decodeFromString<LiveProgressPhase>(unreadEncoded))
        assertEquals(LiveProgressPhase.FAILED, json.decodeFromString<LiveProgressPhase>(failedEncoded))
        assertEquals(LiveProgressPhase.RUNNING, json.decodeFromString<LiveProgressPhase>("\"FUTURE_PHASE\""))
    }

    @Test
    fun settledPhasesNeverBecomeStale() {
        val now = 1_700_000_999_000L
        val base = LiveProgressSnapshot(
            cascadeId = "c-1",
            cascadeTitle = "Check build",
            hostName = "Studio-Mac",
            workspaceName = "core-api",
            branchName = "main",
            phase = LiveProgressPhase.UNREAD,
            currentStepIndex = 7,
            totalSteps = 7,
            activeToolAction = "",
            isStale = true,
            lastUpdatedAtEpochMs = 1_700_000_000_000L,
        )
        assertFalse(base.copy(phase = LiveProgressPhase.UNREAD).isStaleAt(now))
        assertFalse(base.copy(phase = LiveProgressPhase.FAILED).isStaleAt(now))
        assertFalse(base.copy(phase = LiveProgressPhase.COMPLETED).isStaleAt(now))
        assertFalse(base.copy(phase = LiveProgressPhase.RUNNING, isJustRead = true).isStaleAt(now))
        assertTrue(base.copy(phase = LiveProgressPhase.RUNNING, isJustRead = false).isStaleAt(now))
    }

    @Test
    fun buttonMatrixOrderAndAuthRequirementsStrictlyMatchSpec() {
        val base = LiveProgressSnapshot(
            cascadeId = "c-wait",
            cascadeTitle = "Add rate limiter",
            hostName = "Studio-Mac",
            workspaceName = "ledger-svc",
            branchName = "main",
            phase = LiveProgressPhase.WAITING_APPROVAL,
            currentStepIndex = 4,
            totalSteps = 7,
            activeToolAction = "Run command",
            pendingApprovalCommand = "cargo test --all",
            pendingApprovalRequestId = "request-1",
            focusIndex = 0,
            queueCount = 3,
            frontPhase = LiveProgressPhase.WAITING_APPROVAL,
            frontWaitingTaskCount = 1,
        )

        // WAITING_APPROVAL, queueCount > 1 -> Next (1/3) · Deny · Allow (Allow ONLY in 3rd slot)
        val waitMulti = AndroidLiveUpdateBuilder.buildRenderSpec(base, isChinese = false)
        assertEquals(3, waitMulti.actions.size)
        assertEquals(listOf(LiveUpdateActionSlot.NEXT, LiveUpdateActionSlot.DENY, LiveUpdateActionSlot.ALLOW), waitMulti.actions.map { it.slot })
        assertEquals("Next (1/3)", waitMulti.actions[0].label)
        assertFalse(waitMulti.actions[0].requiresAuthentication)
        assertFalse(waitMulti.actions[1].requiresAuthentication)
        assertTrue(waitMulti.actions[2].requiresAuthentication)
        assertEquals("ledger-svc · Studio-Mac", waitMulti.subText)
        assertFalse(waitMulti.usesCustomRemoteViews)
        assertFalse(waitMulti.isColorized)

        // WAITING_APPROVAL, queueCount == 1 -> Deny · Allow · Open
        val waitSingle = AndroidLiveUpdateBuilder.buildRenderSpec(base.copy(queueCount = 1), isChinese = false)
        assertEquals(listOf(LiveUpdateActionSlot.DENY, LiveUpdateActionSlot.ALLOW, LiveUpdateActionSlot.OPEN), waitSingle.actions.map { it.slot })
        assertTrue(waitSingle.actions[1].requiresAuthentication)

        // Unknown request -> no Deny, because it could refuse another one. Allow still never follows Next directly.
        val unknownRequest = base.copy(pendingApprovalRequestId = null)
        assertEquals(
            listOf(LiveUpdateActionSlot.NEXT, LiveUpdateActionSlot.OPEN, LiveUpdateActionSlot.ALLOW),
            AndroidLiveUpdateBuilder.buildRenderSpec(unknownRequest, isChinese = false).actions.map { it.slot },
        )
        assertEquals(
            listOf(LiveUpdateActionSlot.ALLOW, LiveUpdateActionSlot.OPEN),
            AndroidLiveUpdateBuilder.buildRenderSpec(unknownRequest.copy(queueCount = 1), isChinese = false).actions.map { it.slot },
        )

        // RUNNING, queueCount > 1 -> Next (2/3) · Stop
        val runMulti = AndroidLiveUpdateBuilder.buildRenderSpec(
            base.copy(phase = LiveProgressPhase.RUNNING, focusIndex = 1, queueCount = 3),
            isChinese = false,
        )
        assertEquals(listOf(LiveUpdateActionSlot.NEXT, LiveUpdateActionSlot.STOP), runMulti.actions.map { it.slot })
        assertEquals("Next (2/3)", runMulti.actions[0].label)

        // RUNNING, queueCount == 1 -> Stop
        val runSingle = AndroidLiveUpdateBuilder.buildRenderSpec(
            base.copy(phase = LiveProgressPhase.RUNNING, focusIndex = 0, queueCount = 1),
            isChinese = false,
        )
        assertEquals(listOf(LiveUpdateActionSlot.STOP), runSingle.actions.map { it.slot })

        // UNREAD, queueCount > 1 -> Next (3/3) · Mark read (auth required on Mark read, not Next)
        val unreadMulti = AndroidLiveUpdateBuilder.buildRenderSpec(
            base.copy(
                phase = LiveProgressPhase.UNREAD,
                focusIndex = 2,
                queueCount = 3,
                finishedAtEpochMs = 1_700_000_000_000L,
            ),
            isChinese = false,
        )
        assertEquals(listOf(LiveUpdateActionSlot.NEXT, LiveUpdateActionSlot.MARK_READ), unreadMulti.actions.map { it.slot })
        assertEquals("Next (3/3)", unreadMulti.actions[0].label)
        assertEquals("Mark read", unreadMulti.actions[1].label)
        assertFalse(unreadMulti.actions[0].requiresAuthentication)
        assertTrue(unreadMulti.actions[1].requiresAuthentication)

        // FAILED, queueCount == 1 -> Mark read
        val failedSingle = AndroidLiveUpdateBuilder.buildRenderSpec(
            base.copy(
                phase = LiveProgressPhase.FAILED,
                focusIndex = 0,
                queueCount = 1,
                frontPhase = LiveProgressPhase.FAILED,
                frontWaitingTaskCount = 0,
                waitingTaskCount = 0,
                runningTaskCount = 0,
                finishedAtEpochMs = 1_700_000_000_000L,
            ),
            isChinese = false,
        )
        assertEquals(listOf(LiveUpdateActionSlot.MARK_READ), failedSingle.actions.map { it.slot })
        assertTrue(failedSingle.actions[0].requiresAuthentication)

        // isJustRead == true -> 0 buttons
        val justRead = AndroidLiveUpdateBuilder.buildRenderSpec(
            base.copy(
                phase = LiveProgressPhase.COMPLETED,
                isJustRead = true,
                frontPhase = null,
                frontWaitingTaskCount = 0,
                waitingTaskCount = 0,
                runningTaskCount = 0,
            ),
            isChinese = false,
        )
        assertTrue(justRead.actions.isEmpty())
    }

    @Test
    fun bilingualCopySegmentsChipPromotionAndLockScreenPrivacy() {
        val finishedAt = 1_700_000_123_000L

        // Flipped to UNREAD while front is WAITING_APPROVAL -> chip STILL shows Approve, stays promoted
        val flippedUnread = LiveProgressSnapshot(
            cascadeId = "c-unread",
            cascadeTitle = "Fix flaky CI retry",
            hostName = "Studio-Mac",
            workspaceName = "pocketion",
            branchName = "main",
            phase = LiveProgressPhase.UNREAD,
            currentStepIndex = 7,
            totalSteps = 7,
            activeToolAction = "Secret reply text that must never appear",
            focusIndex = 1,
            queueCount = 2,
            unreadCount = 1,
            finishedAtEpochMs = finishedAt,
            frontCascadeId = "c-wait",
            frontPhase = LiveProgressPhase.WAITING_APPROVAL,
            frontWaitingTaskCount = 1,
            waitingTaskCount = 1,
        )
        val flippedEn = AndroidLiveUpdateBuilder.buildRenderSpec(flippedUnread, isChinese = false)
        assertEquals("New reply", flippedEn.subtitle)
        assertEquals("New reply", flippedEn.publicSubtitle)
        assertFalse(flippedEn.subtitle.contains("Secret reply"))
        assertFalse(flippedEn.publicSubtitle.contains("Secret reply"))
        assertEquals("Needs you", flippedEn.chipText)
        assertTrue(flippedEn.requestPromotedOngoing)
        assertTrue(flippedEn.isOngoing)
        assertEquals(finishedAt, flippedEn.showWhenEpochMs)
        assertTrue(flippedEn.segmentColors.all { it == AndroidLiveUpdateBuilder.COLOR_DONE })

        val flippedZh = AndroidLiveUpdateBuilder.buildRenderSpec(flippedUnread, isChinese = true)
        assertEquals("新回复", flippedZh.subtitle)
        assertEquals("需要确认", flippedZh.chipText)
        assertEquals("下一个 (2/2)", flippedZh.actions[0].label)
        assertEquals("标为已读", flippedZh.actions[1].label)

        // Unread-only queue -> NO promoted ongoing, NO ongoing, NO chip (Android 16 Live Update policy)
        val unreadOnly = flippedUnread.copy(
            frontCascadeId = "c-unread",
            frontPhase = LiveProgressPhase.UNREAD,
            frontWaitingTaskCount = 0,
            frontRunningTaskCount = 0,
            waitingTaskCount = 0,
            runningTaskCount = 0,
        )
        val unreadOnlySpec = AndroidLiveUpdateBuilder.buildRenderSpec(unreadOnly, isChinese = false)
        assertNull(unreadOnlySpec.chipText)
        assertFalse(unreadOnlySpec.requestPromotedOngoing)
        assertFalse(unreadOnlySpec.isOngoing)
        assertFalse(unreadOnlySpec.hasActiveWork)

        // Failed card -> all segments filled, last segment Coral, earlier Ion Blue, ZH/EN body
        val failedSpecEn = AndroidLiveUpdateBuilder.buildRenderSpec(
            unreadOnly.copy(phase = LiveProgressPhase.FAILED, frontPhase = LiveProgressPhase.FAILED),
            isChinese = false,
        )
        assertEquals("Failed", failedSpecEn.subtitle)
        assertEquals(AndroidLiveUpdateBuilder.COLOR_ERROR, failedSpecEn.segmentColors.last())
        assertTrue(failedSpecEn.segmentColors.dropLast(1).all { it == AndroidLiveUpdateBuilder.COLOR_RUNNING })
        assertNull(failedSpecEn.chipText)
        assertFalse(failedSpecEn.requestPromotedOngoing)

        val failedSpecZh = AndroidLiveUpdateBuilder.buildRenderSpec(
            unreadOnly.copy(phase = LiveProgressPhase.FAILED, frontPhase = LiveProgressPhase.FAILED),
            isChinese = true,
        )
        assertEquals("失败", failedSpecZh.subtitle)
        assertEquals("失败", failedSpecZh.publicSubtitle)

        // Just-read card -> all Emerald segments, 0 buttons, "Read" / "已读"
        val readEn = AndroidLiveUpdateBuilder.buildRenderSpec(
            unreadOnly.copy(phase = LiveProgressPhase.COMPLETED, isJustRead = true, frontPhase = null),
            isChinese = false,
        )
        assertEquals("Read", readEn.subtitle)
        assertTrue(readEn.actions.isEmpty())
        assertTrue(readEn.segmentColors.all { it == AndroidLiveUpdateBuilder.COLOR_DONE })
        assertFalse(readEn.requestPromotedOngoing)
        assertNull(readEn.chipText)

        val readZh = AndroidLiveUpdateBuilder.buildRenderSpec(
            unreadOnly.copy(phase = LiveProgressPhase.COMPLETED, isJustRead = true, frontPhase = null),
            isChinese = true,
        )
        assertEquals("已读", readZh.subtitle)
    }

    @Test
    fun aComputerWithoutANameIsNeverCalledDesktopAndDoneIsOneWord() {
        val done = LiveProgressSnapshot(
            cascadeId = "c-done",
            cascadeTitle = "Add rate limiter",
            hostName = "Studio-Mac",
            workspaceName = "ledger-svc",
            branchName = "main",
            phase = LiveProgressPhase.COMPLETED,
            currentStepIndex = 7,
            totalSteps = 7,
            activeToolAction = "",
        )
        val named = AndroidLiveUpdateBuilder.buildRenderSpec(done, isChinese = false)
        assertEquals("Studio-Mac · Done", named.subtitle)
        assertEquals("Studio-Mac · Done", named.publicSubtitle)
        val changed = done.copy(additions = 12, deletions = 3)
        assertEquals("Studio-Mac · Done · +12 -3", AndroidLiveUpdateBuilder.buildRenderSpec(changed, isChinese = false).subtitle)
        val several = done.copy(completedTaskCount = 3)
        assertEquals("Studio-Mac · 3 项已完成", AndroidLiveUpdateBuilder.buildRenderSpec(several, isChinese = true).subtitle)

        listOf("", "Desktop").forEach { hostName ->
            val english = AndroidLiveUpdateBuilder.buildRenderSpec(done.copy(hostName = hostName), isChinese = false)
            assertEquals("ledger-svc · This computer", english.subText)
            assertEquals("This computer · Done", english.subtitle)
            val chinese = AndroidLiveUpdateBuilder.buildRenderSpec(done.copy(hostName = hostName), isChinese = true)
            assertEquals("ledger-svc · 这台电脑", chinese.subText)
            assertEquals("这台电脑 · 已完成", chinese.publicSubtitle)
        }
    }

    @Test
    fun aWaitingConversationIsCalledTheSameOnTheLockScreenAsOnThePage() {
        val waiting = LiveProgressSnapshot(
            cascadeId = "c-wait",
            cascadeTitle = "Add rate limiter",
            hostName = "Studio-Mac",
            workspaceName = "ledger-svc",
            branchName = "main",
            phase = LiveProgressPhase.WAITING_APPROVAL,
            currentStepIndex = 4,
            totalSteps = 7,
            activeToolAction = "Run command",
        )
        assertEquals("Add rate limiter · Needs approval", AndroidLiveUpdateBuilder.buildRenderSpec(waiting, isChinese = false).publicTitle)
        assertEquals("Add rate limiter · 需要确认", AndroidLiveUpdateBuilder.buildRenderSpec(waiting, isChinese = true).publicTitle)
    }

    @Test
    fun pendingIntentHelpersGenerateUniqueUrisAndRequestCodesPerConversation() {
        val uriA = AndroidLiveUpdateBuilder.actionDataUriString(AndroidLiveUpdateBuilder.ACTION_MARK_READ, "conv/alpha 1")
        val uriB = AndroidLiveUpdateBuilder.actionDataUriString(AndroidLiveUpdateBuilder.ACTION_MARK_READ, "conv/beta 2")
        val uriNextA = AndroidLiveUpdateBuilder.actionDataUriString(AndroidLiveUpdateBuilder.ACTION_NEXT, "conv/alpha 1")

        assertTrue(uriA.startsWith("pocketion://live-action/"))
        assertFalse(uriA.contains(" "))
        assertNotEquals(uriA, uriB)
        assertNotEquals(uriA, uriNextA)

        // Two requests of one conversation, or an old notification's Deny would refuse the newer request.
        val denyFirst = AndroidLiveUpdateBuilder.actionDataUriString(AndroidLiveUpdateBuilder.ACTION_DENY, "conv/alpha 1", "alpha||4|a|b,c")
        val denySecond = AndroidLiveUpdateBuilder.actionDataUriString(AndroidLiveUpdateBuilder.ACTION_DENY, "conv/alpha 1", "alpha||4|d|b,c")
        assertNotEquals(denyFirst, denySecond)
        assertFalse(denyFirst.contains("|"))

        val rcA1 = AndroidLiveUpdateBuilder.actionRequestCode(AndroidLiveUpdateBuilder.ACTION_MARK_READ, "conv/alpha 1")
        val rcA2 = AndroidLiveUpdateBuilder.actionRequestCode(AndroidLiveUpdateBuilder.ACTION_MARK_READ, "conv/alpha 1")
        val rcB = AndroidLiveUpdateBuilder.actionRequestCode(AndroidLiveUpdateBuilder.ACTION_MARK_READ, "conv/beta 2")
        val rcNextA = AndroidLiveUpdateBuilder.actionRequestCode(AndroidLiveUpdateBuilder.ACTION_NEXT, "conv/alpha 1")

        assertEquals(rcA1, rcA2)
        assertTrue(rcA1 > 0)
        assertNotEquals(rcA1, rcB)
        assertNotEquals(rcA1, rcNextA)
    }

    @Test
    fun nextAdvancesOfflineWithoutChangingUnreadFlags() {
        val tempDir: File = Files.createTempDirectory("live-queue-pr3-test").toFile()
        try {
            val store = AndroidLiveQueueStore(tempDir)
            val t0 = 1_700_000_000_000L
            val initial = LiveQueue.updateFromItems(
                previous = LiveQueueState(),
                candidateItems = listOf(
                    sampleItem("wait-1", LiveQueueGroup.NEEDS_YOU, updatedAtMs = t0),
                    sampleItem("unread-1", LiveQueueGroup.UNREAD, updatedAtMs = t0 - 1_000L, isUnread = true),
                ),
                nowEpochMs = t0,
            )
            assertTrue(store.save(initial))
            assertEquals("wait-1", initial.focusCascadeId)

            val advanced = store.advanceNext(nowEpochMs = t0 + 2_000L)
            assertNotNull(advanced)
            assertEquals("unread-1", advanced!!.focusCascadeId)
            assertTrue(advanced.items.first { it.cascadeId == "unread-1" }.isUnread)

            val snap = AndroidLiveQueuePolicy.toLiveProgressSnapshot(advanced, nowEpochMs = t0 + 2_000L)!!
            assertEquals("unread-1", snap.cascadeId)
            assertEquals(LiveProgressPhase.UNREAD, snap.phase)
            assertEquals(1, snap.focusIndex)
            assertEquals(2, snap.queueCount)
            assertEquals("wait-1", snap.frontCascadeId)
            assertEquals(LiveProgressPhase.WAITING_APPROVAL, snap.frontPhase)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun markReadEnforcesLateTapGuardAndDelaysForRemainingVsLastItem() {
        val t0 = 1_700_000_000_000L
        val state = LiveQueue.updateFromItems(
            previous = LiveQueueState(),
            candidateItems = listOf(
                sampleItem("unread-1", LiveQueueGroup.UNREAD, updatedAtMs = t0),
                sampleItem("unread-2", LiveQueueGroup.UNREAD, updatedAtMs = t0 - 5_000L),
            ),
            nowEpochMs = t0,
        )

        // < 700ms -> ignored
        val tooSoon = AndroidLiveQueuePolicy.evaluateMarkRead(
            state = state,
            cascadeId = "unread-1",
            shownAtEpochMs = t0,
            nowEpochMs = t0 + 699L,
        )
        assertTrue(tooSoon is LiveQueueMarkReadOutcome.Ignored)
        assertEquals(LiveActionRejectionReason.LATE_TAP_TOO_SOON, (tooSoon as LiveQueueMarkReadOutcome.Ignored).reason)

        // >= 700ms with another item remaining -> short pause, emerald Read card
        val firstRead = AndroidLiveQueuePolicy.evaluateMarkRead(
            state = state,
            cascadeId = "unread-1",
            shownAtEpochMs = t0,
            nowEpochMs = t0 + 700L,
        ) as LiveQueueMarkReadOutcome.Applied
        assertTrue(firstRead.justReadSnapshot.isJustRead)
        assertEquals(AndroidLiveQueuePolicy.MARK_READ_NEXT_CARD_DELAY_MS, firstRead.followUpDelayMs)
        assertFalse(firstRead.shouldCancelAfterDelay)
        assertEquals("unread-2", firstRead.nextSnapshot?.cascadeId)
        assertFalse(firstRead.remainingHasActiveWork)

        // Mark last remaining item read -> short pause, then cancel
        val lastRead = AndroidLiveQueuePolicy.evaluateMarkRead(
            state = firstRead.remainingState,
            cascadeId = "unread-2",
            shownAtEpochMs = t0 + 1_500L,
            nowEpochMs = t0 + 2_500L,
        ) as LiveQueueMarkReadOutcome.Applied
        assertTrue(lastRead.justReadSnapshot.isJustRead)
        assertEquals(AndroidLiveQueuePolicy.MARK_READ_LAST_ITEM_CANCEL_DELAY_MS, lastRead.followUpDelayMs)
        assertTrue(lastRead.shouldCancelAfterDelay)
        assertNull(lastRead.nextSnapshot)
    }

    @Test
    fun cardNamesTheRequestOfTheConversationItShows() {
        val now = 1_700_000_000_000L
        val state = LiveQueueState(
            items = listOf(
                sampleItem("wait-1", LiveQueueGroup.NEEDS_YOU).copy(pendingApprovalRequestId = "request-1"),
                sampleItem("wait-2", LiveQueueGroup.NEEDS_YOU).copy(pendingApprovalRequestId = "request-2"),
            ),
            focusCascadeId = "wait-2",
            shownAtEpochMs = now,
        )

        val shown = AndroidLiveQueuePolicy.toLiveProgressSnapshot(state, nowEpochMs = now)

        assertEquals("wait-2", shown?.cascadeId)
        assertEquals("request-2", shown?.pendingApprovalRequestId)
    }

    @Test
    fun denyAndStopRespectGuardAndAdvanceToRemainingQueueItems() {
        val t0 = 1_700_000_000_000L
        val state = LiveQueue.updateFromItems(
            previous = LiveQueueState(),
            candidateItems = listOf(
                sampleItem("wait-1", LiveQueueGroup.NEEDS_YOU, updatedAtMs = t0, pendingStepIndex = 5),
                sampleItem("unread-1", LiveQueueGroup.UNREAD, updatedAtMs = t0 - 1_000L),
            ),
            nowEpochMs = t0,
        )

        // Step mismatch -> rejected
        val mismatch = AndroidLiveQueuePolicy.evaluateDeny(
            state = state,
            cascadeId = "wait-1",
            stepIndex = 4,
            shownAtEpochMs = t0,
            nowEpochMs = t0 + 1_000L,
        )
        assertTrue(mismatch is LiveQueueTargetedActionOutcome.Ignored)
        assertEquals(LiveActionRejectionReason.STEP_MISMATCH, (mismatch as LiveQueueTargetedActionOutcome.Ignored).reason)

        // Valid deny -> advances to unread-1 with remainingHasActiveWork == false (demotes to normal notification)
        val acceptedDeny = AndroidLiveQueuePolicy.evaluateDeny(
            state = state,
            cascadeId = "wait-1",
            stepIndex = 5,
            shownAtEpochMs = t0,
            nowEpochMs = t0 + 1_000L,
        ) as LiveQueueTargetedActionOutcome.Accepted
        assertEquals("unread-1", acceptedDeny.nextSnapshot?.cascadeId)
        assertFalse(acceptedDeny.remainingHasActiveWork)

        // Stop < 700ms -> rejected
        val runningState = LiveQueue.updateFromItems(
            previous = LiveQueueState(),
            candidateItems = listOf(
                sampleItem("run-1", LiveQueueGroup.RUNNING, updatedAtMs = t0),
                sampleItem("unread-1", LiveQueueGroup.UNREAD, updatedAtMs = t0 - 1_000L),
            ),
            nowEpochMs = t0,
        )
        val tooSoonStop = AndroidLiveQueuePolicy.evaluateStop(
            state = runningState,
            cascadeId = "run-1",
            shownAtEpochMs = t0,
            nowEpochMs = t0 + 200L,
        )
        assertTrue(tooSoonStop is LiveQueueTargetedActionOutcome.Ignored)

        val acceptedStop = AndroidLiveQueuePolicy.evaluateStop(
            state = runningState,
            cascadeId = "run-1",
            shownAtEpochMs = t0,
            nowEpochMs = t0 + 900L,
        ) as LiveQueueTargetedActionOutcome.Accepted
        assertEquals("unread-1", acceptedStop.nextSnapshot?.cascadeId)
        assertFalse(acceptedStop.remainingHasActiveWork)
    }

    @Test
    fun lifecycleTransitionsCoverDemotionUnreadBackgroundPromotionAndAlertSuppression() {
        val t0 = 1_700_000_000_000L
        val runningItem = sampleItem("c-1", LiveQueueGroup.RUNNING, updatedAtMs = t0)
        val unreadItem = sampleItem("c-1", LiveQueueGroup.UNREAD, updatedAtMs = t0 + 5_000L)

        // 1. Running -> finished while in background -> demote FGS to normal notification + alert once
        val unreadState = LiveQueue.updateFromItems(
            previous = LiveQueueState(items = listOf(runningItem), focusCascadeId = "c-1"),
            candidateItems = listOf(unreadItem),
            nowEpochMs = t0 + 5_000L,
        )
        val demoteDecision = AndroidLiveQueuePolicy.decidePresentation(
            state = unreadState,
            wasForegroundServiceActive = true,
            isDismissed = false,
            previousItems = listOf(runningItem),
            nowEpochMs = t0 + 5_000L,
        )
        assertEquals(LiveQueuePresentationMode.DEMOTE_TO_NORMAL_NOTIFICATION, demoteDecision.mode)
        assertTrue(demoteDecision.shouldAlertSound)
        assertFalse(demoteDecision.shouldKeepBackgroundSync)

        // 2. Backgrounding with ONLY unread -> POST_NORMAL_NOTIFICATION (never starts FGS)
        val bgUnreadDecision = AndroidLiveQueuePolicy.decidePresentation(
            state = unreadState,
            wasForegroundServiceActive = false,
            isDismissed = false,
            previousItems = emptyList(),
            nowEpochMs = t0 + 6_000L,
        )
        assertEquals(LiveQueuePresentationMode.POST_NORMAL_NOTIFICATION, bgUnreadDecision.mode)
        assertFalse(bgUnreadDecision.shouldKeepBackgroundSync)

        // 3. New waiting/running arrives -> promotes back to FGS
        val waitingState = LiveQueue.updateFromItems(
            previous = unreadState,
            candidateItems = listOf(
                sampleItem("c-2", LiveQueueGroup.NEEDS_YOU, updatedAtMs = t0 + 7_000L),
                unreadItem,
            ),
            nowEpochMs = t0 + 7_000L,
        )
        val promoteDecision = AndroidLiveQueuePolicy.decidePresentation(
            state = waitingState,
            wasForegroundServiceActive = false,
            isDismissed = false,
            previousItems = unreadState.items,
            nowEpochMs = t0 + 7_000L,
        )
        assertEquals(LiveQueuePresentationMode.START_OR_UPDATE_FOREGROUND, promoteDecision.mode)
        assertTrue(promoteDecision.shouldAlertSound)
        assertTrue(promoteDecision.shouldKeepBackgroundSync)

        // 4. Duplicate finish status alert suppressed when background queue card is active
        val finishEvent = ConversationNotificationEvent(
            id = "notif-c-1",
            cascadeId = "c-1",
            title = "Task c-1",
            previousStatus = CortexStepStatus.IN_PROGRESS,
            newStatus = CortexStepStatus.DONE,
            isApproval = false,
        )
        assertTrue(
            AndroidLiveQueuePolicy.shouldSuppressDuplicateStatusAlert(
                event = finishEvent,
                isAppInForeground = false,
                isQueueCardActive = true,
                queueState = unreadState,
            ),
        )
        assertFalse(
            AndroidLiveQueuePolicy.shouldSuppressDuplicateStatusAlert(
                event = finishEvent,
                isAppInForeground = true,
                isQueueCardActive = true,
                queueState = unreadState,
            ),
        )

        // When queue is at MAX_ITEMS (9), a 10th conversation NOT in the queue still posts its finish alert.
        val fullQueue = LiveQueue.updateFromItems(
            previous = LiveQueueState(),
            candidateItems = (1..9).map { idx ->
                sampleItem("q-$idx", LiveQueueGroup.UNREAD, updatedAtMs = t0 + idx * 1_000L)
            },
            nowEpochMs = t0 + 10_000L,
        )
        assertFalse(
            AndroidLiveQueuePolicy.shouldSuppressDuplicateStatusAlert(
                event = finishEvent.copy(cascadeId = "overflow-10"),
                isAppInForeground = false,
                isQueueCardActive = true,
                queueState = fullQueue,
            ),
        )
        assertTrue(
            AndroidLiveQueuePolicy.shouldSuppressDuplicateStatusAlert(
                event = finishEvent.copy(cascadeId = "q-1"),
                isAppInForeground = false,
                isQueueCardActive = true,
                queueState = fullQueue,
            ),
        )
    }

    @Test
    fun swipeDismissalStaysSuppressedUntilSomethingNewNeedsYouOrFinishes() {
        val t0 = 1_700_000_000_000L
        val tracker = LiveQueueDismissTracker()
        val initial = LiveQueue.updateFromItems(
            previous = LiveQueueState(),
            candidateItems = listOf(
                sampleItem("run-1", LiveQueueGroup.RUNNING, updatedAtMs = t0),
                sampleItem("unread-1", LiveQueueGroup.UNREAD, updatedAtMs = t0 - 2_000L),
            ),
            nowEpochMs = t0,
        )

        tracker.recordDismissedQueue(initial)
        // Same queue stays suppressed
        assertTrue(tracker.isSuppressed(initial))

        // Running item finishes into UNREAD -> wakes card back up!
        val finished = LiveQueue.updateFromItems(
            previous = initial,
            candidateItems = listOf(
                sampleItem("run-1", LiveQueueGroup.UNREAD, updatedAtMs = t0 + 5_000L),
                sampleItem("unread-1", LiveQueueGroup.UNREAD, updatedAtMs = t0 - 2_000L),
            ),
            nowEpochMs = t0 + 5_000L,
        )
        assertFalse(tracker.isSuppressed(finished))

        // Re-dismiss and verify clear() resets suppression on app open
        tracker.recordDismissedQueue(finished)
        assertTrue(tracker.isSuppressed(finished))
        tracker.clear()
        assertFalse(tracker.isSuppressed(finished))
    }

    @Test
    fun notLiveCopyNoChipNoProgressNextFirstAndMixedUnreadStayIntact() {
        val syncedAt = 1_700_000_000_000L
        val now = syncedAt + 9 * 60_000L

        val base = LiveProgressSnapshot(
            cascadeId = "c-run",
            cascadeTitle = "Dark mode for settings",
            hostName = "Cloud",
            workspaceName = "pocketion",
            branchName = "main",
            phase = LiveProgressPhase.RUNNING,
            currentStepIndex = 4,
            totalSteps = 7,
            activeToolAction = "Running the tests",
            runningTaskCount = 2,
            waitingTaskCount = 2,
            isStale = true,
            lastUpdatedAtEpochMs = syncedAt,
            focusIndex = 2,
            queueCount = 6,
            unreadCount = 2,
            frontCascadeId = "c-wait",
            frontPhase = LiveProgressPhase.WAITING_APPROVAL,
            frontWaitingTaskCount = 2,
            frontRunningTaskCount = 2,
        )

        // 1. Running, steps known -> "Not live · 4 of 7" / "未实时同步 · 4/7", Next (3/6) first, no chip/progress
        val runEn = AndroidLiveUpdateBuilder.buildRenderSpec(base, isChinese = false, nowEpochMs = now)
        assertTrue(runEn.isStale)
        assertEquals("Not live · 4 of 7", runEn.subtitle)
        assertEquals("Not live · 4 of 7", runEn.publicSubtitle)
        assertNull(runEn.chipText)
        assertEquals("", runEn.shortCriticalText)
        assertFalse(runEn.requestPromotedOngoing)
        assertFalse(runEn.isOngoing)
        assertFalse(runEn.hasActiveWork)
        assertEquals(0, runEn.totalSegments)
        assertTrue(runEn.segmentColors.isEmpty())
        assertEquals(syncedAt, runEn.showWhenEpochMs)
        assertEquals(listOf(LiveUpdateActionSlot.NEXT), runEn.actions.map { it.slot })
        assertEquals("Next (3/6)", runEn.actions[0].label)
        assertFalse(runEn.actions[0].requiresAuthentication)

        val runZh = AndroidLiveUpdateBuilder.buildRenderSpec(base, isChinese = true, nowEpochMs = now)
        assertEquals("未实时同步 · 4/7", runZh.subtitle)
        assertEquals("下一个 (3/6)", runZh.actions[0].label)

        // 2. Running, no steps known -> "Not live" / "未实时同步"
        val noSteps = base.copy(currentStepIndex = 0, totalSteps = 0, focusIndex = 3)
        assertEquals("Not live", AndroidLiveUpdateBuilder.buildRenderSpec(noSteps, isChinese = false, nowEpochMs = now).subtitle)
        assertEquals("未实时同步", AndroidLiveUpdateBuilder.buildRenderSpec(noSteps, isChinese = true, nowEpochMs = now).subtitle)

        // 3. Needs you -> "Not live · Needs approval" / "未实时同步 · 需要确认", no Deny/Allow, Next stays
        val waiting = base.copy(
            cascadeId = "c-wait",
            cascadeTitle = "Add rate limiter",
            phase = LiveProgressPhase.WAITING_APPROVAL,
            pendingApprovalCommand = "vegeta attack",
            pendingApprovalRequestId = "req-1",
            focusIndex = 0,
        )
        val waitEn = AndroidLiveUpdateBuilder.buildRenderSpec(waiting, isChinese = false, nowEpochMs = now)
        assertEquals("Not live · Needs approval", waitEn.subtitle)
        assertEquals("Add rate limiter", waitEn.publicTitle)
        assertEquals(listOf(LiveUpdateActionSlot.NEXT), waitEn.actions.map { it.slot })
        assertFalse(waitEn.hasDenyAction)
        assertFalse(waitEn.requiresBiometricApprovalAction)
        assertEquals("未实时同步 · 需要确认", AndroidLiveUpdateBuilder.buildRenderSpec(waiting, isChinese = true, nowEpochMs = now).subtitle)

        // 4. Only one card, Not live -> 0 buttons
        val singleStale = AndroidLiveUpdateBuilder.buildRenderSpec(base.copy(queueCount = 1, focusIndex = 0), isChinese = false, nowEpochMs = now)
        assertTrue(singleStale.actions.isEmpty())

        // 5. Mixed queue, stale, focused on Unread -> keeps New reply, Mark read + Next, emerald bar, NO chip/promoted ongoing
        val finishedAt = now - 5 * 60_000L
        val mixedUnread = base.copy(
            cascadeId = "c-unread",
            phase = LiveProgressPhase.UNREAD,
            focusIndex = 4,
            finishedAtEpochMs = finishedAt,
        )
        val unreadSpec = AndroidLiveUpdateBuilder.buildRenderSpec(mixedUnread, isChinese = false, nowEpochMs = now)
        assertFalse(unreadSpec.isStale)
        assertEquals("New reply", unreadSpec.subtitle)
        assertNull(unreadSpec.chipText)
        assertFalse(unreadSpec.requestPromotedOngoing)
        assertFalse(unreadSpec.isOngoing)
        assertEquals(finishedAt, unreadSpec.showWhenEpochMs)
        assertEquals(listOf(LiveUpdateActionSlot.NEXT, LiveUpdateActionSlot.MARK_READ), unreadSpec.actions.map { it.slot })
        assertTrue(unreadSpec.segmentColors.all { it == AndroidLiveUpdateBuilder.COLOR_DONE })
    }

    @Test
    fun nextFromNotLiveProducesSyncingWithoutActionButtonsUntilAnswer() {
        val syncedAt = 1_700_000_000_000L
        val now = syncedAt + 9 * 60_000L
        val state = LiveQueueState(
            items = listOf(
                sampleItem("wait-1", LiveQueueGroup.NEEDS_YOU, updatedAtMs = syncedAt)
                    .copy(pendingApprovalRequestId = "req-1"),
                sampleItem("run-1", LiveQueueGroup.RUNNING, updatedAtMs = syncedAt),
                sampleItem("unread-1", LiveQueueGroup.UNREAD, updatedAtMs = now - 5 * 60_000L),
            ),
            focusCascadeId = "wait-1",
            shownAtEpochMs = syncedAt,
            updatedAtEpochMs = syncedAt,
        )

        // Syncing on Needs you -> "Syncing" / "正在同步", Next only, no chip, no progress, keeps syncedAt
        val waitSyncing = AndroidLiveQueuePolicy.toSyncingSnapshot(state, syncedAtEpochMs = syncedAt, nowEpochMs = now)!!
        val waitSpecEn = AndroidLiveUpdateBuilder.buildRenderSpec(waitSyncing, isChinese = false, nowEpochMs = now)
        assertFalse(waitSpecEn.isStale)
        assertEquals("Syncing", waitSpecEn.subtitle)
        assertEquals("Syncing", waitSpecEn.publicSubtitle)
        assertNull(waitSpecEn.chipText)
        assertEquals("", waitSpecEn.shortCriticalText)
        assertFalse(waitSpecEn.requestPromotedOngoing)
        assertTrue(waitSpecEn.isOngoing)
        assertTrue(waitSpecEn.segmentColors.isEmpty())
        assertEquals(syncedAt, waitSpecEn.showWhenEpochMs)
        assertEquals(listOf(LiveUpdateActionSlot.NEXT), waitSpecEn.actions.map { it.slot })
        assertEquals("正在同步", AndroidLiveUpdateBuilder.buildRenderSpec(waitSyncing, isChinese = true, nowEpochMs = now).subtitle)

        // Syncing flipped onto Unread -> keeps "New reply" and [Next, Mark read], still no chip until answer
        val unreadFocused = state.copy(focusCascadeId = "unread-1")
        val unreadSyncing = AndroidLiveQueuePolicy.toSyncingSnapshot(unreadFocused, syncedAtEpochMs = syncedAt, nowEpochMs = now)!!
        val unreadSpec = AndroidLiveUpdateBuilder.buildRenderSpec(unreadSyncing, isChinese = false, nowEpochMs = now)
        assertEquals("New reply", unreadSpec.subtitle)
        assertNull(unreadSpec.chipText)
        assertFalse(unreadSpec.requestPromotedOngoing)
        assertEquals(listOf(LiveUpdateActionSlot.NEXT, LiveUpdateActionSlot.MARK_READ), unreadSpec.actions.map { it.slot })

        // Timeout / offline fallback -> toStaleSnapshot returns Not live with preserved syncedAt
        val fallback = AndroidLiveQueuePolicy.toStaleSnapshot(state, syncedAtEpochMs = syncedAt, nowEpochMs = now)!!
        val fallbackSpec = AndroidLiveUpdateBuilder.buildRenderSpec(fallback, isChinese = false, nowEpochMs = now)
        assertTrue(fallbackSpec.isStale)
        assertEquals("Not live · Needs approval", fallbackSpec.subtitle)
        assertEquals(syncedAt, fallbackSpec.showWhenEpochMs)
        assertEquals(listOf(LiveUpdateActionSlot.NEXT), fallbackSpec.actions.map { it.slot })
    }
}
