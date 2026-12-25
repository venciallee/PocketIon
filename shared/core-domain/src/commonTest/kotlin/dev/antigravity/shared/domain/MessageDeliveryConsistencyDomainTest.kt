package dev.antigravity.shared.domain

import dev.antigravity.shared.model.AttachmentMatchSignature
import dev.antigravity.shared.model.CascadeDisplayItem
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CascadeTimelineRow
import dev.antigravity.shared.model.ComposerAttachmentChip
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.MessageDeliveryStrategy
import dev.antigravity.shared.model.MessageIdentity
import dev.antigravity.shared.model.PlannerResponsePayload
import dev.antigravity.shared.model.StepMediaAttachment
import dev.antigravity.shared.model.StepMergeSource
import dev.antigravity.shared.model.ViewFilePayload
import dev.antigravity.shared.platform.InMemoryPreferencesStore
import dev.antigravity.shared.protocol.MessageDeliveryAnomalyKind
import dev.antigravity.shared.protocol.MessageDeliveryDiagnostics
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Full P0/P1 regression matrix (T01–T25) + 50-seed randomized out-of-order fuzz tests for
 * `MessageEchoReconciler`, `CascadeChatDomainStore`, and `MessageDeliveryDiagnostics`.
 */
class MessageDeliveryConsistencyDomainTest {

    private val tinyPngBase64 =
        "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII="

    private fun makeStore(): CascadeChatDomainStore = CascadeChatDomainStore(
        projectionStorage = InMemoryProjectionStorage(),
        preferencesStore = InMemoryPreferencesStore(),
    )

    private fun userStep(
        cascadeId: String,
        stepIndex: Int,
        text: String?,
        media: List<StepMediaAttachment> = emptyList(),
        mentions: List<String> = emptyList(),
        clientMessageId: String? = null,
        serverMessageId: String? = null,
        localDisplayId: String? = null,
        deliveryStrategy: MessageDeliveryStrategy = MessageDeliveryStrategy.UNSPECIFIED,
        isOptimisticLocal: Boolean = false,
    ): CascadeStep = CascadeStep(
        cascadeId = cascadeId,
        stepIndex = stepIndex,
        type = CortexStepType.USER_INPUT,
        status = CortexStepStatus.DONE,
        userInput = text,
        attachedMentions = mentions,
        attachedMedia = media,
        deliveryStrategy = deliveryStrategy,
        clientMessageId = clientMessageId,
        serverMessageId = serverMessageId,
        localDisplayId = localDisplayId,
        isOptimisticLocal = isOptimisticLocal,
    )

    private fun assistantStep(
        cascadeId: String,
        stepIndex: Int,
        text: String,
        status: CortexStepStatus = CortexStepStatus.DONE,
    ): CascadeStep = CascadeStep(
        cascadeId = cascadeId,
        stepIndex = stepIndex,
        type = CortexStepType.PLANNER_RESPONSE,
        status = status,
        plannerResponse = PlannerResponsePayload(response = text),
    )

    // T01: Plain text send reconciles in place with stable displayId across UI items/rows
    @Test
    fun t01_plainTextSendReconcilesToSingleMessageWithStableDisplayId() {
        val cid = "cas-kmp-t01"
        val base = listOf(userStep(cid, 0, "Initial"), assistantStep(cid, 1, "Ready"))
        val localStep = userStep(
            cascadeId = cid,
            stepIndex = 2,
            text = "Explain reconciler",
            clientMessageId = "msg-t01",
            localDisplayId = "msg-t01",
            isOptimisticLocal = true,
        )
        val pending = PendingMessageRecord(
            identity = MessageIdentity(
                clientMessageId = "msg-t01",
                cascadeId = cid,
                createdAtMs = 1_000L,
                sendSequence = 1L,
                localDisplayId = "msg-t01",
            ),
            baselineMaxStepIndex = 1,
            preExistingUserStepIndices = setOf(0),
            normalizedPrompt = "explain reconciler",
            attachmentSignature = AttachmentMatchSignature.fromStep(localStep),
            isBrandNewSession = false,
            step = localStep,
            expiresAtEpochMs = 91_000L,
        )
        val beforeRowId = CascadeTimelineRow.SingleStep(localStep, isTrailingItem = true).id
        val beforeItemId = CascadeDisplayItem.Single(localStep).id

        val res = MessageEchoReconciler.reconcile(
            cascadeId = cid,
            confirmedServerSteps = base + listOf(
                userStep(cid, 2, "Explain reconciler"),
                assistantStep(cid, 3, "Done"),
            ),
            pendingMessages = listOf(pending),
            confirmedMappings = emptyMap(),
            source = StepMergeSource.STREAM_DELTA,
            nowMs = 2_000L,
        )
        val matched = res.presentationSteps.filter { it.userInput == "Explain reconciler" }
        assertEquals(1, matched.size)
        assertEquals(2, matched.first().stepIndex)
        assertEquals("msg-t01", matched.first().displayId)
        assertFalse(matched.first().isOptimisticLocal)
        assertEquals(beforeRowId, CascadeTimelineRow.SingleStep(matched.first(), isTrailingItem = false).id)
        assertEquals(beforeItemId, CascadeDisplayItem.Single(matched.first()).id)
        assertTrue(res.remainingPending.isEmpty())
    }

    // T02 & T17: Image-only Steer with synthetic prompt reconciles without duplicating at tail
    @Test
    fun t02_t17_imageOnlySteerReconcilesWithoutDuplicate() {
        val cid = "cas-kmp-t02"
        val localPhoto = StepMediaAttachment(
            id = "local-photo-0",
            label = "photo.png",
            mimeType = "image/png",
            inlineBase64Data = tinyPngBase64,
        )
        val localStep = userStep(
            cascadeId = cid,
            stepIndex = 2,
            text = "Inspect attached context: photo.png",
            media = listOf(localPhoto),
            mentions = listOf("photo.png"),
            clientMessageId = "msg-t02-steer",
            localDisplayId = "msg-t02-steer",
            deliveryStrategy = MessageDeliveryStrategy.NEXT_INVOCATION,
            isOptimisticLocal = true,
        )
        val pending = PendingMessageRecord(
            identity = MessageIdentity(clientMessageId = "msg-t02-steer", cascadeId = cid, createdAtMs = 1_000L, sendSequence = 1L),
            baselineMaxStepIndex = 1,
            preExistingUserStepIndices = setOf(0),
            normalizedPrompt = "inspect attached context: photo.png",
            attachmentSignature = AttachmentMatchSignature.fromStep(localStep),
            isBrandNewSession = false,
            step = localStep,
            expiresAtEpochMs = 301_000L,
        )
        val server = listOf(
            userStep(cid, 0, "Start"),
            assistantStep(cid, 1, "Working"),
            userStep(
                cascadeId = cid,
                stepIndex = 2,
                text = "",
                media = listOf(StepMediaAttachment(id = "srv-0", label = "media_0.png", mimeType = "image/png", uri = "file:///tmp/m0.png")),
            ),
            assistantStep(cid, 3, "Inspected"),
        )
        val res = MessageEchoReconciler.reconcile(
            cascadeId = cid,
            confirmedServerSteps = server,
            pendingMessages = listOf(pending),
            confirmedMappings = emptyMap(),
            source = StepMergeSource.STREAM_DELTA,
            nowMs = 3_000L,
        )
        val userTurnsAfterZero = res.presentationSteps.filter { it.type == CortexStepType.USER_INPUT && it.stepIndex > 0 }
        assertEquals(1, userTurnsAfterZero.size)
        assertEquals(2, userTurnsAfterZero.first().stepIndex)
        assertEquals(MessageDeliveryStrategy.NEXT_INVOCATION, userTurnsAfterZero.first().deliveryStrategy)
        assertTrue(userTurnsAfterZero.first().attachedMedia.any { it.hasInlineVisualData })
        assertTrue(res.remainingPending.isEmpty())
    }

    // T03: Multi-image message reconciles as one complete message preserving all previews
    @Test
    fun t03_multiImageMessageReconcilesAsSingleCompleteMessage() {
        val cid = "cas-kmp-t03"
        val localMedia = listOf("a.png", "b.png", "c.png").mapIndexed { i, name ->
            StepMediaAttachment(id = "loc-$i", label = name, mimeType = "image/png", inlineBase64Data = tinyPngBase64)
        }
        val localStep = userStep(
            cascadeId = cid,
            stepIndex = 1,
            text = "Compare diagrams",
            media = localMedia,
            clientMessageId = "msg-t03",
            localDisplayId = "msg-t03",
            isOptimisticLocal = true,
        )
        val pending = PendingMessageRecord(
            identity = MessageIdentity(clientMessageId = "msg-t03", cascadeId = cid, createdAtMs = 1_000L, sendSequence = 1L),
            baselineMaxStepIndex = 0,
            preExistingUserStepIndices = setOf(0),
            normalizedPrompt = "compare diagrams",
            attachmentSignature = AttachmentMatchSignature.fromStep(localStep),
            isBrandNewSession = false,
            step = localStep,
            expiresAtEpochMs = 91_000L,
        )
        val remote = listOf(
            userStep(cid, 0, "Hi"),
            userStep(
                cascadeId = cid,
                stepIndex = 1,
                text = "Compare diagrams",
                media = listOf("a.png", "b.png", "c.png").mapIndexed { i, name ->
                    StepMediaAttachment(id = "srv-$i", label = name, mimeType = "image/png", uri = "file:///tmp/$name")
                },
            ),
        )
        val res = MessageEchoReconciler.reconcile(
            cascadeId = cid,
            confirmedServerSteps = remote,
            pendingMessages = listOf(pending),
            confirmedMappings = emptyMap(),
            source = StepMergeSource.TAIL_PAGE,
            nowMs = 2_000L,
        )
        val matches = res.presentationSteps.filter { it.userInput == "Compare diagrams" }
        assertEquals(1, matches.size)
        assertEquals(3, matches.first().attachedMedia.size)
        assertEquals(3, matches.first().attachedMedia.count { it.hasInlineVisualData })
    }

    // T04 & T05: Two intentional consecutive identical text / image+text sends MUST both remain
    @Test
    fun t04_t05_twoIntentionalIdenticalSendsPreservedOneToOne() {
        val cid = "cas-kmp-t04-05"
        val img = StepMediaAttachment(id = "loc-img", label = "cap.png", mimeType = "image/png", inlineBase64Data = tinyPngBase64)
        val s1 = userStep(cid, 1, "继续", media = listOf(img), clientMessageId = "msg-a", localDisplayId = "msg-a", isOptimisticLocal = true)
        val s2 = userStep(cid, 2, "继续", media = listOf(img), clientMessageId = "msg-b", localDisplayId = "msg-b", isOptimisticLocal = true)
        val p1 = PendingMessageRecord(
            identity = MessageIdentity(clientMessageId = "msg-a", cascadeId = cid, createdAtMs = 1_000L, sendSequence = 1L),
            baselineMaxStepIndex = 0, preExistingUserStepIndices = setOf(0), normalizedPrompt = "继续",
            attachmentSignature = AttachmentMatchSignature.fromStep(s1), isBrandNewSession = false, step = s1, expiresAtEpochMs = 91_000L,
        )
        val p2 = PendingMessageRecord(
            identity = MessageIdentity(clientMessageId = "msg-b", cascadeId = cid, createdAtMs = 1_001L, sendSequence = 2L),
            baselineMaxStepIndex = 0, preExistingUserStepIndices = setOf(0), normalizedPrompt = "继续",
            attachmentSignature = AttachmentMatchSignature.fromStep(s2), isBrandNewSession = false, step = s2, expiresAtEpochMs = 91_000L,
        )

        // First echo arrives -> A binds to Step 1, B remains pending
        val step1Res = MessageEchoReconciler.reconcile(
            cascadeId = cid,
            confirmedServerSteps = listOf(
                userStep(cid, 0, "Init"),
                userStep(cid, 1, "继续", media = listOf(StepMediaAttachment(id = "srv-1", label = "cap.png", mimeType = "image/png", uri = "file:///1.png"))),
            ),
            pendingMessages = listOf(p1, p2),
            confirmedMappings = emptyMap(),
            source = StepMergeSource.STREAM_DELTA,
            nowMs = 2_000L,
        )
        assertEquals(2, step1Res.presentationSteps.count { it.userInput == "继续" })
        assertEquals(1, step1Res.remainingPending.size)
        assertEquals("msg-b", step1Res.remainingPending.first().clientMessageId)

        // Second echo arrives at Step 3 -> B binds to Step 3
        val step2Res = MessageEchoReconciler.reconcile(
            cascadeId = cid,
            confirmedServerSteps = listOf(
                userStep(cid, 0, "Init"),
                userStep(cid, 1, "继续", media = listOf(StepMediaAttachment(id = "srv-1", label = "cap.png", mimeType = "image/png", uri = "file:///1.png"))),
                assistantStep(cid, 2, "OK"),
                userStep(cid, 3, "继续", media = listOf(StepMediaAttachment(id = "srv-2", label = "cap.png", mimeType = "image/png", uri = "file:///2.png"))),
            ),
            pendingMessages = step1Res.remainingPending,
            confirmedMappings = step1Res.confirmedMappings,
            source = StepMergeSource.STREAM_DELTA,
            nowMs = 3_000L,
        )
        val finalContinues = step2Res.presentationSteps.filter { it.userInput == "继续" }
        assertEquals(2, finalContinues.size)
        assertEquals("msg-a", finalContinues[0].clientMessageId)
        assertEquals("msg-b", finalContinues[1].clientMessageId)
        assertNotEquals(finalContinues[0].displayId, finalContinues[1].displayId)
        assertTrue(step2Res.remainingPending.isEmpty())
    }

    // T06, T07, T08, T09: Order independence, 100x duplicate echo idempotency, and confirmed resend suppression
    @Test
    fun t06_t07_t08_t09_orderIndependenceHundredEchoesAndConfirmedResendSuppression() = runTest {
        val store = makeStore()
        val cid = "cas-kmp-t06-09"
        val base = listOf(userStep(cid, 0, "Base"), assistantStep(cid, 1, "Ready"))
        store.applyLiveSteps(cid, base, source = StepMergeSource.FULL_SNAPSHOT)

        // Send while offline-queued so pending record & clientMessageId exist in store
        val outcome1 = store.sendMessage(
            client = null,
            cascadeId = cid,
            message = "Deploy fix",
            isDeviceNetworkReachable = false,
            clientMessageId = "msg-stable-09",
        )
        assertTrue(outcome1.queuedInOutbox)

        // Simulate 100 duplicate Stream echoes arriving before any HTTP response
        val echo = base + listOf(userStep(cid, 2, "Deploy fix"), assistantStep(cid, 3, "Deployed"))
        repeat(100) {
            store.applyLiveSteps(cid, echo, source = StepMergeSource.STREAM_DELTA)
        }
        val activeSteps = store.state.value.stepsByCascadeId[cid].orEmpty()
        assertEquals(1, activeSteps.count { it.userInput == "Deploy fix" })
        assertTrue(store.isClientMessageConfirmed("msg-stable-09", cid))

        // Retrying the same clientMessageId after echo confirmation must suppress resend and return success
        val suppressedOutcome = store.sendMessage(
            client = null,
            cascadeId = cid,
            message = "Deploy fix",
            isDeviceNetworkReachable = false,
            clientMessageId = "msg-stable-09",
        )
        assertTrue(suppressedOutcome.dispatchedLive)
        assertFalse(suppressedOutcome.queuedInOutbox)
        assertEquals(1, store.state.value.stepsByCascadeId[cid].orEmpty().count { it.userInput == "Deploy fix" })
    }

    // T10, T11, T12, T21: Offline/kill recovery preserves pending and reconciles cleanly
    @Test
    fun t10_t11_t12_t21_killRestoreReconcilesUnknownPendingAndPreservesInput() {
        val cid = "cas-kmp-t12"
        val localStep = userStep(cid, 5, "Survive kill", clientMessageId = "msg-kill-1", localDisplayId = "msg-kill-1", isOptimisticLocal = true)
        val pending = PendingMessageRecord(
            identity = MessageIdentity(clientMessageId = "msg-kill-1", hostId = "demo-host", cascadeId = cid, createdAtMs = 1_000L, sendSequence = 1L),
            baselineMaxStepIndex = 4,
            preExistingUserStepIndices = setOf(0, 2),
            normalizedPrompt = "survive kill",
            attachmentSignature = AttachmentMatchSignature.fromStep(localStep),
            isBrandNewSession = false,
            deliveryState = SendDeliveryState.UNKNOWN_PENDING_RECONCILIATION,
            step = localStep,
            expiresAtEpochMs = 1_000L, // Past TTL -> still held because deliveryState is UNKNOWN
        )
        val base = (0..4).map { idx -> if (idx % 2 == 0) userStep(cid, idx, "Old $idx") else assistantStep(cid, idx, "Ans $idx") }
        val restored = MessageEchoReconciler.reconcile(
            cascadeId = cid,
            confirmedServerSteps = base,
            pendingMessages = listOf(pending),
            confirmedMappings = emptyMap(),
            source = StepMergeSource.DISK_CACHE,
            hostId = "demo-host",
            nowMs = 500_000L,
        )
        assertEquals(1, restored.presentationSteps.count { it.userInput == "Survive kill" })
        assertEquals(1, restored.remainingPending.size)

        val synced = MessageEchoReconciler.reconcile(
            cascadeId = cid,
            confirmedServerSteps = base + userStep(cid, 5, "Survive kill"),
            pendingMessages = restored.remainingPending,
            confirmedMappings = restored.confirmedMappings,
            source = StepMergeSource.RECONNECT_CATCHUP,
            hostId = "demo-host",
            nowMs = 501_000L,
        )
        assertEquals(1, synced.presentationSteps.count { it.userInput == "Survive kill" })
        assertEquals("msg-kill-1", synced.presentationSteps.last().displayId)
        assertTrue(synced.remainingPending.isEmpty())
    }

    // T13 & T14: Late history pagination never overwrites newer confirmed tail or duplicates messages
    @Test
    fun t13_t14_lateHistoryPagePreservesNewerConfirmedTail() {
        val cid = "cas-kmp-t13-14"
        val tail = (180..215).map { idx ->
            if (idx == 215) userStep(cid, idx, "Latest prompt") else assistantStep(cid, idx, "Work $idx")
        }
        val oldPage = (120..179).map { idx -> assistantStep(cid, idx, "Older $idx") }
        val (merged, tailPreserved) = MessageEchoReconciler.mergeServerSteps(
            existingConfirmed = tail,
            incomingSteps = oldPage,
            source = StepMergeSource.HISTORY_PAGE,
        )
        assertTrue(tailPreserved)
        assertEquals(120, merged.first().stepIndex)
        assertEquals(215, merged.last().stepIndex)
        assertEquals(1, merged.count { it.userInput == "Latest prompt" })
    }

    // T15 & T16: Cross-host & cross-session isolation
    @Test
    fun t15_t16_crossHostAndCrossSessionIsolation() {
        val cid = "cas-shared-id"
        val mappingA = ConfirmedMessageMapping(
            clientMessageId = "msg-host-a",
            accountScope = "acct-1",
            hostId = "host-A",
            cascadeId = cid,
            serverStepIndex = 1,
            localDisplayId = "msg-host-a",
            normalizedPrompt = "hello",
        )
        val resHostB = MessageEchoReconciler.reconcile(
            cascadeId = cid,
            confirmedServerSteps = listOf(userStep(cid, 1, "hello")),
            pendingMessages = emptyList(),
            confirmedMappings = mapOf("msg-host-a" to mappingA),
            source = StepMergeSource.TAIL_PAGE,
            accountScope = "acct-1",
            hostId = "host-B",
        )
        assertNull(resHostB.presentationSteps.first().localDisplayId)
    }

    // T18: Queued message promoted with deterministic clientMessageId matches once
    @Test
    fun t18_queuedMessageDeterministicClientIdReconcilesOnce() = runTest {
        val store = makeStore()
        val cid = "cas-kmp-t18"
        val base = listOf(userStep(cid, 0, "Build"))
        store.applyLiveSteps(cid, base, source = StepMergeSource.FULL_SNAPSHOT)
        val queuedClientId = "msg-queued-q1"
        store.sendMessage(
            client = null,
            cascadeId = cid,
            message = "Run tests after",
            isDeviceNetworkReachable = false,
            clientMessageId = queuedClientId,
        )
        store.applyLiveSteps(
            cid,
            base + userStep(cid, 1, "Run tests after"),
            source = StepMergeSource.STREAM_DELTA,
        )
        val steps = store.state.value.stepsByCascadeId[cid].orEmpty()
        assertEquals(1, steps.count { it.userInput == "Run tests after" })
        assertEquals(queuedClientId, steps.last().clientMessageId)
    }

    // T19: Local image preview preserved while server omits inline bytes
    @Test
    fun t19_localImagePreviewPreservedWithoutDuplication() {
        val cid = "cas-kmp-t19"
        val localAttachment = StepMediaAttachment(id = "loc-img-0", label = "design.png", mimeType = "image/png", inlineBase64Data = tinyPngBase64)
        val localStep = userStep(cid, 1, "Review", media = listOf(localAttachment), clientMessageId = "msg-t19", localDisplayId = "msg-t19", isOptimisticLocal = true)
        val pending = PendingMessageRecord(
            identity = MessageIdentity(clientMessageId = "msg-t19", cascadeId = cid, createdAtMs = 1_000L, sendSequence = 1L),
            baselineMaxStepIndex = 0, preExistingUserStepIndices = setOf(0), normalizedPrompt = "review",
            attachmentSignature = AttachmentMatchSignature.fromStep(localStep), isBrandNewSession = false, step = localStep, expiresAtEpochMs = 91_000L,
        )
        val phase1 = MessageEchoReconciler.reconcile(
            cascadeId = cid,
            confirmedServerSteps = listOf(
                userStep(cid, 0, "Init"),
                userStep(cid, 1, "Review", media = listOf(StepMediaAttachment(id = "srv-1", label = "design.png", mimeType = "image/png", uri = "file:///design.png"))),
            ),
            pendingMessages = listOf(pending),
            confirmedMappings = emptyMap(),
            source = StepMergeSource.STREAM_DELTA,
            nowMs = 2_000L,
        )
        val s1 = phase1.presentationSteps.first { it.stepIndex == 1 }
        assertEquals(1, s1.attachedMedia.size)
        assertEquals("loc-img-0", s1.attachedMedia.first().id)
        assertEquals(tinyPngBase64, s1.attachedMedia.first().inlineBase64Data)
    }

    // T20: Other device sends identical text simultaneously -> both preserved
    @Test
    fun t20_otherDeviceSimultaneousSameTextBothPreserved() {
        val cid = "cas-kmp-t20"
        val localStep = userStep(cid, 2, "status", clientMessageId = "msg-phone", localDisplayId = "msg-phone", isOptimisticLocal = true)
        val pending = PendingMessageRecord(
            identity = MessageIdentity(clientMessageId = "msg-phone", cascadeId = cid, createdAtMs = 1_000L, sendSequence = 1L),
            baselineMaxStepIndex = 1, preExistingUserStepIndices = setOf(0), normalizedPrompt = "status",
            attachmentSignature = AttachmentMatchSignature.fromStep(localStep), isBrandNewSession = false, step = localStep, expiresAtEpochMs = 91_000L,
        )
        val res = MessageEchoReconciler.reconcile(
            cascadeId = cid,
            confirmedServerSteps = listOf(
                userStep(cid, 0, "Start"),
                assistantStep(cid, 1, "Ready"),
                userStep(cid, 2, "status", clientMessageId = "msg-desktop"),
                assistantStep(cid, 3, "OK"),
                userStep(cid, 4, "status", clientMessageId = "msg-phone"),
            ),
            pendingMessages = listOf(pending),
            confirmedMappings = emptyMap(),
            source = StepMergeSource.TAIL_PAGE,
            nowMs = 2_000L,
        )
        val matches = res.presentationSteps.filter { it.userInput == "status" }
        assertEquals(2, matches.size)
        assertEquals(2, matches[0].stepIndex)
        assertEquals(4, matches[1].stepIndex)
        assertEquals("msg-phone", matches[1].displayId)
    }

    // T22: Stale disk cache never overwrites fresher live data
    @Test
    fun t22_staleDiskCacheNeverRegressesConfirmedSteps() = runTest {
        val store = makeStore()
        val cid = "cas-kmp-t22"
        store.applyLiveSteps(
            cid,
            listOf(
                userStep(cid, 10, "Live prompt"),
                assistantStep(cid, 11, "Final live answer", CortexStepStatus.DONE),
            ),
            source = StepMergeSource.TAIL_PAGE,
        )
        store.seedCachedSteps(
            cid,
            listOf(
                userStep(cid, 10, "Live prompt"),
                assistantStep(cid, 11, "Stale partial...", CortexStepStatus.IN_PROGRESS),
            ),
        )
        val steps = store.confirmedServerSteps(cid)
        assertEquals(CortexStepStatus.DONE, steps.last().status)
        assertEquals("Final live answer", steps.last().plannerResponse?.response)
    }

    // T23: Production incident repro — inflated baseline + image/text + agent work
    @Test
    fun t23_inflatedBaselineDoesNotDuplicateImageTextMessageAfterAgentWork() = runTest {
        val store = makeStore()
        val cid = "cas-kmp-t23"
        val tail = (166..214).map { idx ->
            if (idx == 166) userStep(cid, idx, "Earlier") else assistantStep(cid, idx, "Work $idx")
        }
        store.applyLiveSteps(cid, tail, source = StepMergeSource.TAIL_PAGE)

        val chip = ComposerAttachmentChip(
            id = "chip-1",
            kind = ComposerAttachmentChip.Kind.IMAGE_SCREENSHOT,
            label = "screenshot.png",
            mimeType = "image/png",
            inlinePayload = tinyPngBase64,
        )
        store.sendMessage(
            client = null,
            cascadeId = cid,
            message = "Inspect this screenshot",
            attachments = listOf(chip),
            knownStepCount = 218, // Stale inflated summary count > confirmed max (214)
            isDeviceNetworkReachable = false,
        )

        val remoteAfterWork = tail + listOf(
            userStep(
                cascadeId = cid,
                stepIndex = 215,
                text = "Inspect this screenshot",
                mentions = listOf("screenshot.png"),
                media = listOf(StepMediaAttachment(id = "srv-215", label = "screenshot.png", mimeType = "image/png", uri = "file:///tmp/screenshot.png")),
            ),
            CascadeStep(
                cascadeId = cid,
                stepIndex = 216,
                type = CortexStepType.VIEW_FILE,
                status = CortexStepStatus.DONE,
                viewFile = ViewFilePayload(fileUri = "file:///Users/dev/sample-svc/App.kt"),
            ),
        )
        store.applyLiveSteps(cid, remoteAfterWork, source = StepMergeSource.STREAM_DELTA)
        val matches = store.state.value.stepsByCascadeId[cid].orEmpty().filter {
            it.type == CortexStepType.USER_INPUT && it.userInput == "Inspect this screenshot"
        }
        assertEquals(1, matches.size)
        assertEquals(215, matches.first().stepIndex)
        assertTrue(matches.first().attachedMedia.any { it.hasInlineVisualData })
    }

    // T24: Draft cascade ID migration preserves clientMessageId & displayId
    @Test
    fun t24_draftCascadeMigrationPreservesMessageIdentity() = runTest {
        val store = makeStore()
        val draftId = "cas-local-draft-kmp"
        val serverId = "aaaaaaaa-bbbb-cccc-dddd-ffffffffffff"
        store.sendMessage(
            client = null,
            cascadeId = draftId,
            message = "Bootstrap feature",
            isOptimisticDraft = true,
            isDeviceNetworkReachable = false,
            clientMessageId = "msg-draft-24",
        )
        store.migrateLocalSteps(draftId, serverId)
        store.applyLiveSteps(serverId, listOf(userStep(serverId, 0, "Bootstrap feature")), source = StepMergeSource.STREAM_DELTA)
        val steps = store.state.value.stepsByCascadeId[serverId].orEmpty()
        assertEquals(1, steps.size)
        assertEquals("msg-draft-24", steps.first().displayId)
        assertEquals("msg-draft-24", steps.first().clientMessageId)
    }

    // T25: 3701-step long session keeps confirmed server bounds isolated from local pending turns
    @Test
    fun t25_long3701StepSessionIsolatesPendingFromServerBoundsAndHistoryPagination() = runTest {
        val store = makeStore()
        val cid = "cas-kmp-3701"
        val tail = (3651..3700).map { idx ->
            if (idx == 3651) userStep(cid, idx, "Earlier 3651") else assistantStep(cid, idx, "Work $idx")
        }
        store.applyLiveSteps(cid, tail, source = StepMergeSource.TAIL_PAGE)
        repeat(3) { i ->
            store.sendMessage(
                client = null,
                cascadeId = cid,
                message = "Queued $i",
                isDeviceNetworkReachable = false,
            )
        }
        val confirmed = store.confirmedServerSteps(cid)
        assertEquals(3700, confirmed.last().stepIndex)
        assertEquals(3701, CascadeStep.coveredStepExtent(confirmed))

        val earlier = (3601..3650).map { idx -> assistantStep(cid, idx, "Older $idx") }
        store.applyLiveSteps(cid, earlier, source = StepMergeSource.HISTORY_PAGE)
        val updatedConfirmed = store.confirmedServerSteps(cid)
        assertEquals(3601, updatedConfirmed.first().stepIndex)
        assertEquals(3700, updatedConfirmed.last().stepIndex)
        assertEquals(100, updatedConfirmed.size)
    }

    // Randomized 50-seed out-of-order fuzz test
    @Test
    fun randomizedOutOfOrderEventsAlwaysConvergeAcross50Seeds() {
        val cid = "cas-kmp-fuzz"
        val baseSteps = (180..214).map { idx ->
            if (idx == 180) userStep(cid, idx, "Seed") else assistantStep(cid, idx, "Work $idx")
        }
        val earlierPage = (140..179).map { idx -> assistantStep(cid, idx, "History $idx") }
        val staleCache = (180..214).map { idx ->
            if (idx == 180) userStep(cid, idx, "Seed") else assistantStep(cid, idx, "Stale $idx", CortexStepStatus.IN_PROGRESS)
        }
        val echoA = userStep(cid, 215, "continue")
        val workA = assistantStep(cid, 216, "Worked A")
        val echoB = userStep(cid, 217, "continue")
        val workB = assistantStep(cid, 218, "Worked B")

        val allEvents = listOf("history", "cache", "echoA", "workA", "tailAB", "reconnect", "dupEchoA")
        for (seed in 1L..50L) {
            var state = seed
            fun nextRng(): Long {
                state = state * 6364136223846793005L + 1442695040888963407L
                return state ushr 1
            }
            val shuffled = allEvents.toMutableList()
            for (i in shuffled.lastIndex downTo 1) {
                val j = (nextRng() % (i + 1)).toInt()
                val tmp = shuffled[i]
                shuffled[i] = shuffled[j]
                shuffled[j] = tmp
            }

            val sA = userStep(cid, 215, "continue", clientMessageId = "fa-$seed", localDisplayId = "fa-$seed", isOptimisticLocal = true)
            val sB = userStep(cid, 216, "continue", clientMessageId = "fb-$seed", localDisplayId = "fb-$seed", isOptimisticLocal = true)
            var pending = listOf(
                PendingMessageRecord(
                    identity = MessageIdentity(clientMessageId = "fa-$seed", cascadeId = cid, createdAtMs = 1_000L, sendSequence = 1L),
                    baselineMaxStepIndex = 214, preExistingUserStepIndices = setOf(180), normalizedPrompt = "continue",
                    attachmentSignature = AttachmentMatchSignature.fromStep(sA), isBrandNewSession = false, step = sA, expiresAtEpochMs = 91_000L,
                ),
                PendingMessageRecord(
                    identity = MessageIdentity(clientMessageId = "fb-$seed", cascadeId = cid, createdAtMs = 1_001L, sendSequence = 2L),
                    baselineMaxStepIndex = 214, preExistingUserStepIndices = setOf(180), normalizedPrompt = "continue",
                    attachmentSignature = AttachmentMatchSignature.fromStep(sB), isBrandNewSession = false, step = sB, expiresAtEpochMs = 91_000L,
                ),
            )
            var confirmed = baseSteps
            var mappings = emptyMap<String, ConfirmedMessageMapping>()

            for (ev in shuffled) {
                val (incoming, source, complete) = when (ev) {
                    "history" -> Triple(earlierPage, StepMergeSource.HISTORY_PAGE, false)
                    "cache" -> Triple(staleCache, StepMergeSource.DISK_CACHE, false)
                    "echoA" -> Triple(listOf(echoA), StepMergeSource.STREAM_DELTA, false)
                    "workA" -> Triple(listOf(echoA, workA), StepMergeSource.STREAM_DELTA, false)
                    "tailAB" -> Triple(baseSteps + listOf(echoA, workA, echoB, workB), StepMergeSource.TAIL_PAGE, true)
                    "reconnect" -> Triple(listOf(echoA, workA, echoB, workB), StepMergeSource.RECONNECT_CATCHUP, false)
                    else -> Triple(listOf(echoA), StepMergeSource.STREAM_DELTA, false)
                }
                val (mergedServer, _) = MessageEchoReconciler.mergeServerSteps(
                    existingConfirmed = confirmed,
                    incomingSteps = incoming,
                    source = source,
                    isSnapshotComplete = complete,
                )
                val res = MessageEchoReconciler.reconcile(
                    cascadeId = cid,
                    confirmedServerSteps = mergedServer,
                    pendingMessages = pending,
                    confirmedMappings = mappings,
                    source = source,
                    nowMs = 5_000L,
                )
                confirmed = res.confirmedServerSteps
                pending = res.remainingPending
                mappings = res.confirmedMappings

                val keys = res.presentationSteps.map { "${it.displayId}-${it.type.rawValue}" }
                assertEquals(keys.size, keys.toSet().size, "Seed $seed: duplicate UI displayId")
                assertEquals(2, res.presentationSteps.count { it.userInput == "continue" }, "Seed $seed")
            }

            assertTrue(pending.isEmpty(), "Seed $seed: pending must drain")
            assertEquals(140, confirmed.first().stepIndex, "Seed $seed")
            assertEquals(218, confirmed.last().stepIndex, "Seed $seed")
        }
    }

    // Section 11: Diagnostics anonymization & report formatting
    @Test
    fun diagnosticsReportAnonymizesIdsAndTracksAnomalies() {
        val diag = MessageDeliveryDiagnostics()
        diag.recordCreate("raw-client-id-99", "raw-cascade-99", attachmentsCount = 1, baselineStepIndex = 214, nowMs = 1_000L)
        diag.recordOptimisticInsert("raw-client-id-99", "raw-cascade-99", displayId = "raw-display-99", nowMs = 1_003L)
        diag.recordSendStart("raw-client-id-99", "raw-cascade-99", attempt = 1, nowMs = 1_005L)
        diag.recordSendAccepted("raw-client-id-99", "raw-cascade-99", nowMs = 1_400L)
        diag.recordServerEcho("raw-cascade-99", serverStepIndex = 215, source = "stream", nowMs = 1_600L)
        diag.recordReconcile("raw-client-id-99", "raw-cascade-99", serverStepIndex = 215, matched = true, reason = "p3_strong", baselineStepIndex = 214, nowMs = 1_601L)
        diag.recordAnomaly(MessageDeliveryAnomalyKind.CONCURRENT_SEND_SAME_ID, cascadeId = "raw-cascade-99", clientMessageId = "raw-client-id-99", detail = "test", nowMs = 1_602L)

        val text = diag.formatReportLines(nowMs = 2_000L).joinToString("\n")
        assertTrue(text.contains("Message Delivery:"))
        assertTrue(text.contains("created=1"))
        assertTrue(text.contains("confirmed=1"))
        assertTrue(text.contains("concurrent_send_same_id=1"))
        assertFalse(text.contains("raw-client-id-99"))
        assertFalse(text.contains("raw-cascade-99"))
        assertFalse(text.contains("raw-display-99"))
        val fp = diag.saltedContentFingerprint("sensitive")
        assertNotNull(fp)
        assertFalse(fp.contains("sensitive"))
    }

    // Section 12: Media attachment identity stability across send/steer server echoes
    @Test
    fun mergeAttachmentListsPreservesLocalIdEvenWhenRemoteEchoesInlineDataAndUri() {
        val localPhoto = StepMediaAttachment(
            id = "local-chip-uuid-1",
            label = "photo-1.png",
            mimeType = "image/png",
            inlineBase64Data = "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII=",
            thumbnailBase64Data = null,
            uri = null,
        )
        val remoteEchoPhoto = StepMediaAttachment(
            id = "server-media-0",
            label = "photo-1.png",
            mimeType = "image/png",
            inlineBase64Data = "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/5+hHgAHggJ/PchI7wAAAABJRU5ErkJggg==",
            thumbnailBase64Data = "tiny-thumb",
            uri = "file:///Users/dev/demo/photo-1.png",
        )

        val merged = StepMediaAttachment.mergeAttachmentLists(
            remote = listOf(remoteEchoPhoto),
            local = listOf(localPhoto),
        )
        assertEquals(1, merged.size)
        assertEquals("local-chip-uuid-1", merged.first().id)
        assertEquals("file:///Users/dev/demo/photo-1.png", merged.first().uri)
        assertEquals("tiny-thumb", merged.first().thumbnailBase64Data)
    }

    // Section 13: Short prompts ("好" / "ok") on tail-loaded long chats never falsely retire against older turns
    @Test
    fun shortPromptOnTailLoadedChatSurvivesFullSnapshotAndEarlierHistoryContainingMatchingText() = runTest {
        val store = makeStore()
        val cid = "cas-kmp-short-prompt-tail"
        val tail = (160..199).map { idx ->
            when (idx) {
                165 -> userStep(cid, idx, "Investigate step 165")
                else -> assistantStep(cid, idx, "Reply $idx")
            }
        }
        store.applyLiveSteps(cid, tail, source = StepMergeSource.TAIL_PAGE)

        store.sendMessage(
            client = null,
            cascadeId = cid,
            message = "好",
            knownStepCount = 200,
            isDeviceNetworkReachable = false,
            clientMessageId = "msg-short-hao-1",
        )

        // Full snapshot 0..199 arrives from stream before step 200 ("好") is echoed by server.
        // Earlier unloaded steps include both a substring match ("好的，继续") and an exact historical "好".
        val fullPreEchoSnapshot = (0..199).map { idx ->
            when (idx) {
                12 -> userStep(cid, idx, "好的，继续排查")
                45 -> userStep(cid, idx, "好")
                90 -> userStep(cid, idx, "帮我把这个修好")
                165 -> userStep(cid, idx, "Investigate step 165")
                else -> assistantStep(cid, idx, "Reply $idx")
            }
        }
        store.applyLiveSteps(
            cascadeId = cid,
            steps = fullPreEchoSnapshot,
            totalLengthHint = 200,
            isSnapshotComplete = true,
            source = StepMergeSource.FULL_SNAPSHOT,
        )

        val stepsBeforeEcho = store.state.value.stepsByCascadeId[cid].orEmpty()
        assertEquals("好", stepsBeforeEcho.last().userInput, "Optimistic short prompt must stay visible at the tail")
        assertEquals("msg-short-hao-1", stepsBeforeEcho.last().clientMessageId)
        assertTrue(stepsBeforeEcho.last().isOptimisticLocal)
        assertTrue(store.hasPendingOptimisticUserTurn(cid))
        assertFalse(store.isClientMessageConfirmed("msg-short-hao-1", cid))

        // Once the server actually echoes step 200 ("好"), it confirms cleanly in place.
        val afterServerEcho = fullPreEchoSnapshot + userStep(cid, 200, "好")
        store.applyLiveSteps(
            cascadeId = cid,
            steps = afterServerEcho,
            totalLengthHint = 201,
            isSnapshotComplete = false,
            source = StepMergeSource.STREAM_DELTA,
        )
        val stepsAfterEcho = store.state.value.stepsByCascadeId[cid].orEmpty()
        assertEquals(200, stepsAfterEcho.last().stepIndex)
        assertEquals("好", stepsAfterEcho.last().userInput)
        assertEquals("msg-short-hao-1", stepsAfterEcho.last().displayId)
        assertFalse(stepsAfterEcho.last().isOptimisticLocal)
        assertFalse(store.hasPendingOptimisticUserTurn(cid))
        assertTrue(store.isClientMessageConfirmed("msg-short-hao-1", cid))
    }

    @Test
    fun emptyBaselinePendingShortPromptDoesNotMatchHistoricalTurnFromMinutesAgo() {
        val cid = "cas-kmp-empty-baseline-stale"
        val sixMinutesAgoMs = 1_760_000_000_000L
        val sendNowMs = sixMinutesAgoMs + 360_000L
        val localStep = userStep(
            cascadeId = cid,
            stepIndex = 200,
            text = "好",
            clientMessageId = "msg-fresh-hao",
            localDisplayId = "msg-fresh-hao",
            isOptimisticLocal = true,
        ).copy(createdAtEpochMs = sendNowMs)
        val pending = PendingMessageRecord(
            identity = MessageIdentity(
                clientMessageId = "msg-fresh-hao",
                cascadeId = cid,
                createdAtMs = sendNowMs,
                sendSequence = 1L,
                localDisplayId = "msg-fresh-hao",
            ),
            baselineMaxStepIndex = 199,
            preExistingUserStepIndices = emptySet(),
            normalizedPrompt = "好",
            attachmentSignature = AttachmentMatchSignature.fromStep(localStep),
            isBrandNewSession = false,
            step = localStep,
            expiresAtEpochMs = sendNowMs + 90_000L,
            baselineMinLoadedStepIndex = null,
            baselineFromConfirmedSteps = false,
        )
        val staleServerSteps = listOf(
            userStep(cid, 180, "好").copy(createdAtEpochMs = sixMinutesAgoMs),
            assistantStep(cid, 199, "Previous reply").copy(createdAtEpochMs = sixMinutesAgoMs + 5_000L),
        )

        val res = MessageEchoReconciler.reconcile(
            cascadeId = cid,
            confirmedServerSteps = staleServerSteps,
            pendingMessages = listOf(pending),
            confirmedMappings = emptyMap(),
            source = StepMergeSource.STREAM_DELTA,
            nowMs = sendNowMs + 500L,
        )
        assertEquals(1, res.remainingPending.size, "Stale historical turn 6m ago must not consume new pending send")
        assertEquals("msg-fresh-hao", res.presentationSteps.last().clientMessageId)
        assertEquals("好", res.presentationSteps.last().userInput)
        assertTrue(res.newlyConfirmedClientMessageIds.isEmpty())
    }

    @Test
    fun promptCompatibleRejectsShortMidWordSubstringsWhileAllowingExactAndStandaloneTokens() {
        assertTrue(MessageEchoReconciler.promptCompatible("好", "好"))
        assertTrue(MessageEchoReconciler.promptCompatible("好", "@App.kt 好"))
        assertFalse(MessageEchoReconciler.promptCompatible("好", "好的，继续"))
        assertFalse(MessageEchoReconciler.promptCompatible("好", "帮我修好这个"))
        assertTrue(MessageEchoReconciler.promptCompatible("ok", "ok"))
        assertTrue(MessageEchoReconciler.promptCompatible("ok", "@file.kt ok"))
        assertFalse(MessageEchoReconciler.promptCompatible("ok", "look at token"))
        assertTrue(MessageEchoReconciler.promptCompatible("explain reconciler", "@file.kt explain reconciler please"))
    }

    /** The baseline is a guess here, so only the last user steps of the host may be the echo of a pending message. */
    @Test
    fun aFailedMessageBeforeItDoesNotLetASentMessageTakeAnOlderStepWithTheSameText() {
        val cid = "cas-kmp-failed-before-sent"
        fun pending(id: String, text: String, sequence: Long, state: SendDeliveryState): PendingMessageRecord {
            val step = userStep(cid, 200, text, clientMessageId = id, localDisplayId = id, isOptimisticLocal = true)
            return PendingMessageRecord(
                identity = MessageIdentity(id, cascadeId = cid, createdAtMs = 1_000L, sendSequence = sequence, localDisplayId = id),
                baselineMaxStepIndex = 199,
                preExistingUserStepIndices = emptySet(),
                normalizedPrompt = text,
                attachmentSignature = AttachmentMatchSignature.fromStep(step),
                isBrandNewSession = false,
                deliveryState = state,
                step = step,
                expiresAtEpochMs = 90_000L,
            )
        }

        val result = MessageEchoReconciler.reconcile(
            cascadeId = cid,
            confirmedServerSteps = listOf(userStep(cid, 190, "ok"), assistantStep(cid, 191, "Done"), userStep(cid, 198, "ok")),
            pendingMessages = listOf(
                pending("msg-failed", "Fix the sign-in page", sequence = 1L, state = SendDeliveryState.FAILED),
                pending("msg-sent", "ok", sequence = 2L, state = SendDeliveryState.SENDING),
            ),
            confirmedMappings = emptyMap(),
            source = StepMergeSource.STREAM_DELTA,
            nowMs = 2_000L,
        )

        assertEquals(198, result.confirmedMappings["msg-sent"]?.serverStepIndex)
        assertEquals(listOf("msg-failed"), result.remainingPending.map { it.clientMessageId })
    }
}
