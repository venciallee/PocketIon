import XCTest
@testable import AntigravityData

final class MessageDeliveryConsistencyTests: XCTestCase {

    private let tinyPngBase64 = "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII="

    @MainActor
    private func makeTestStore(hostId: String = "demo-mac-1") -> AntigravitySessionStore {
        let host = RemoteHostInstance(
            instanceId: hostId,
            hostname: "demo-mac",
            endpointURL: URL(string: "http://127.0.0.1:42100")!,
            isOnline: true
        )
        let store = AntigravitySessionStore(
            activeHost: host,
            projectionStore: LocalProjectionStore(
                storageDirectory: FileManager.default.temporaryDirectory
                    .appendingPathComponent("msg-consistency-\(UUID().uuidString)")
            ),
            secretStore: InMemorySecretStore(),
            preferencesStore: InMemoryPreferencesStore(),
            createInitialRPCClient: false
        )
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        return store
    }

    private func makeUserStep(
        cascadeId: String,
        stepIndex: Int,
        text: String?,
        media: [StepMediaAttachment] = [],
        mentions: [String] = [],
        clientMessageId: String? = nil,
        serverMessageId: String? = nil,
        deliveryStrategy: MessageDeliveryStrategy = .unspecified
    ) -> CascadeStep {
        CascadeStep(
            cascadeId: cascadeId,
            stepIndex: stepIndex,
            type: .userInput,
            status: .done,
            userInput: text,
            attachedMentions: mentions,
            attachedMedia: media,
            deliveryStrategy: deliveryStrategy,
            clientMessageId: clientMessageId,
            serverMessageId: serverMessageId
        )
    }

    private func makeAssistantStep(
        cascadeId: String,
        stepIndex: Int,
        text: String,
        status: CortexStepStatus = .done
    ) -> CascadeStep {
        CascadeStep(
            cascadeId: cascadeId,
            stepIndex: stepIndex,
            type: .plannerResponse,
            status: status,
            plannerResponse: PlannerResponsePayload(response: text)
        )
    }

    // MARK: - T01: Plain text send

    @MainActor
    func testT01_PlainTextSendReconcilesToSingleMessageWithStableDisplayId() {
        let store = makeTestStore()
        let cid = "cas-t01"
        let base = [
            makeUserStep(cascadeId: cid, stepIndex: 0, text: "Initial"),
            makeAssistantStep(cascadeId: cid, stepIndex: 1, text: "Ready")
        ]
        store.stepsByCascadeId[cid] = base
        store.confirmedServerStepsByCascadeId[cid] = base
        store.activeCascadeId = cid

        store.composerDraftText = "Explain the reconciler"
        XCTAssertTrue(store.sendCurrentDraft(bypassStreamingQueue: true))

        let optimistic = store.stepsByCascadeId[cid]?.last
        XCTAssertEqual(optimistic?.isOptimisticLocal, true)
        let originalDisplayId = optimistic?.displayId
        let originalClientId = optimistic?.clientMessageId
        XCTAssertNotNil(originalClientId)

        let remoteAfterEcho = base + [
            makeUserStep(cascadeId: cid, stepIndex: 2, text: "Explain the reconciler"),
            makeAssistantStep(cascadeId: cid, stepIndex: 3, text: "Here is how it works")
        ]
        let merged = store.mergeRemoteStepsPreservingOptimisticTurn(cascadeId: cid, remoteSteps: remoteAfterEcho)
        let matches = merged.filter { $0.type == .userInput && $0.userInput == "Explain the reconciler" }
        XCTAssertEqual(matches.count, 1)
        XCTAssertEqual(matches.first?.stepIndex, 2)
        XCTAssertEqual(matches.first?.displayId, originalDisplayId, "Confirmed message must retain original displayId")
        XCTAssertEqual(matches.first?.clientMessageId, originalClientId)
        XCTAssertEqual(matches.first?.isOptimisticLocal, false)
        XCTAssertTrue(store.pendingOptimisticTurnsByCascadeId[cid]?.isEmpty ?? true)
    }

    // MARK: - T02: Image + text send & image-only Steer

    @MainActor
    func testRepro_T02_ImageOnlySteerReconcilesWithoutDuplicateAtTail() {
        let store = makeTestStore()
        let cid = "cas-repro-image-steer"
        let initialSteps = [
            makeUserStep(cascadeId: cid, stepIndex: 0, text: "Start task"),
            CascadeStep(cascadeId: cid, stepIndex: 1, type: .runCommand, status: .inProgress)
        ]
        store.stepsByCascadeId[cid] = initialSteps
        store.confirmedServerStepsByCascadeId[cid] = initialSteps
        store.activeCascadeId = cid

        let imageChip = ComposerAttachmentChip(
            kind: .imageScreenshot,
            label: "photo.png",
            targetUri: "",
            mimeType: "image/png",
            inlineBase64Data: tinyPngBase64
        )
        store.composerDraftText = ""
        store.composerAttachments = [imageChip]
        XCTAssertTrue(
            store.sendCurrentDraft(
                bypassStreamingQueue: true,
                deliveryStrategyOverride: .nextInvocation
            )
        )

        let remoteWithEcho = [
            initialSteps[0],
            CascadeStep(cascadeId: cid, stepIndex: 1, type: .runCommand, status: .done),
            makeUserStep(
                cascadeId: cid,
                stepIndex: 2,
                text: "",
                media: [
                    StepMediaAttachment(
                        id: "srv-photo-2",
                        label: "media_0.png",
                        mimeType: "image/png",
                        uri: "file:///tmp/media_0.png"
                    )
                ]
            ),
            makeAssistantStep(cascadeId: cid, stepIndex: 3, text: "Reviewed photo")
        ]
        let merged = store.mergeRemoteStepsPreservingOptimisticTurn(
            cascadeId: cid,
            remoteSteps: remoteWithEcho
        )
        let userStepsAfterZero = merged.filter { $0.type == .userInput && $0.stepIndex > 0 }
        XCTAssertEqual(userStepsAfterZero.count, 1)
        XCTAssertEqual(userStepsAfterZero.first?.stepIndex, 2)
        XCTAssertEqual(userStepsAfterZero.first?.deliveryStrategy, .nextInvocation)
        XCTAssertTrue(userStepsAfterZero.first?.attachedMedia.contains(where: { $0.hasInlineVisualData }) ?? false)
    }

    // MARK: - T03: Multi-image send

    @MainActor
    func testT03_MultiImageMessageReconcilesAsSingleCompleteMessage() {
        let store = makeTestStore()
        let cid = "cas-t03"
        let base = [makeUserStep(cascadeId: cid, stepIndex: 0, text: "Hi")]
        store.stepsByCascadeId[cid] = base
        store.confirmedServerStepsByCascadeId[cid] = base
        store.activeCascadeId = cid

        store.composerDraftText = "Compare these three diagrams"
        store.composerAttachments = [
            ComposerAttachmentChip(kind: .imageScreenshot, label: "a.png", targetUri: "", mimeType: "image/png", inlineBase64Data: tinyPngBase64),
            ComposerAttachmentChip(kind: .imageScreenshot, label: "b.png", targetUri: "", mimeType: "image/png", inlineBase64Data: tinyPngBase64),
            ComposerAttachmentChip(kind: .imageScreenshot, label: "c.png", targetUri: "", mimeType: "image/png", inlineBase64Data: tinyPngBase64)
        ]
        XCTAssertTrue(store.sendCurrentDraft(bypassStreamingQueue: true))

        let remote = base + [
            makeUserStep(
                cascadeId: cid,
                stepIndex: 1,
                text: "Compare these three diagrams",
                media: [
                    StepMediaAttachment(id: "s1", label: "a.png", mimeType: "image/png", uri: "file:///tmp/a.png"),
                    StepMediaAttachment(id: "s2", label: "b.png", mimeType: "image/png", uri: "file:///tmp/b.png"),
                    StepMediaAttachment(id: "s3", label: "c.png", mimeType: "image/png", uri: "file:///tmp/c.png")
                ]
            )
        ]
        let merged = store.mergeRemoteStepsPreservingOptimisticTurn(cascadeId: cid, remoteSteps: remote)
        let matches = merged.filter { $0.userInput == "Compare these three diagrams" }
        XCTAssertEqual(matches.count, 1)
        XCTAssertEqual(matches.first?.attachedMedia.count, 3)
        XCTAssertEqual(matches.first?.attachedMedia.filter(\.hasInlineVisualData).count, 3)
    }

    // MARK: - T04: Two intentional identical text sends MUST both remain (INV-04)

    @MainActor
    func testT04_TwoIdenticalIntentionalTextSendsAreBothPreservedOneToOne() {
        let store = makeTestStore()
        let cid = "cas-t04"
        let base = [makeUserStep(cascadeId: cid, stepIndex: 0, text: "Init")]
        store.stepsByCascadeId[cid] = base
        store.confirmedServerStepsByCascadeId[cid] = base
        store.activeCascadeId = cid

        store.composerDraftText = "继续"
        XCTAssertTrue(store.sendCurrentDraft(bypassStreamingQueue: true))
        let firstClientId = store.pendingOptimisticTurnsByCascadeId[cid]?[0].clientMessageId

        store.composerDraftText = "继续"
        XCTAssertTrue(store.sendCurrentDraft(bypassStreamingQueue: true))
        let secondClientId = store.pendingOptimisticTurnsByCascadeId[cid]?[1].clientMessageId

        XCTAssertNotEqual(firstClientId, secondClientId, "Two intentional sends must get distinct clientMessageIds")

        // Server echoes first "继续" at Step 1; second "继续" must remain pending
        let afterFirstEcho = store.mergeRemoteStepsPreservingOptimisticTurn(
            cascadeId: cid,
            remoteSteps: base + [makeUserStep(cascadeId: cid, stepIndex: 1, text: "继续")]
        )
        let afterFirstMatches = afterFirstEcho.filter { $0.userInput == "继续" }
        XCTAssertEqual(afterFirstMatches.count, 2, "Second identical user send must NOT be dropped when first echoes")
        XCTAssertEqual(store.pendingOptimisticTurnsByCascadeId[cid]?.count, 1)

        // Server echoes second "继续" at Step 3 -> 1-to-1 binding: A -> Step 1, B -> Step 3
        let afterSecondEcho = store.mergeRemoteStepsPreservingOptimisticTurn(
            cascadeId: cid,
            remoteSteps: base + [
                makeUserStep(cascadeId: cid, stepIndex: 1, text: "继续"),
                makeAssistantStep(cascadeId: cid, stepIndex: 2, text: "Step 1 done"),
                makeUserStep(cascadeId: cid, stepIndex: 3, text: "继续")
            ]
        )
        let finalMatches = afterSecondEcho.filter { $0.userInput == "继续" }
        XCTAssertEqual(finalMatches.count, 2)
        XCTAssertEqual(finalMatches[0].stepIndex, 1)
        XCTAssertEqual(finalMatches[0].clientMessageId, firstClientId)
        XCTAssertEqual(finalMatches[1].stepIndex, 3)
        XCTAssertEqual(finalMatches[1].clientMessageId, secondClientId)
        XCTAssertTrue(store.pendingOptimisticTurnsByCascadeId[cid]?.isEmpty ?? true)
    }

    // MARK: - T05: Two intentional identical image+text sends MUST both remain (INV-04)

    @MainActor
    func testT05_TwoIdenticalImageAndTextSendsBothPreserved() {
        let store = makeTestStore()
        let cid = "cas-t05"
        let base = [makeUserStep(cascadeId: cid, stepIndex: 0, text: "Init")]
        store.stepsByCascadeId[cid] = base
        store.confirmedServerStepsByCascadeId[cid] = base
        store.activeCascadeId = cid

        let chip = ComposerAttachmentChip(kind: .imageScreenshot, label: "ui.png", targetUri: "", mimeType: "image/png", inlineBase64Data: tinyPngBase64)
        store.composerDraftText = "Check this"
        store.composerAttachments = [chip]
        XCTAssertTrue(store.sendCurrentDraft(bypassStreamingQueue: true))

        store.composerDraftText = "Check this"
        store.composerAttachments = [chip]
        XCTAssertTrue(store.sendCurrentDraft(bypassStreamingQueue: true))

        let remote = base + [
            makeUserStep(cascadeId: cid, stepIndex: 1, text: "Check this", media: [StepMediaAttachment(id: "s1", label: "ui.png", mimeType: "image/png", uri: "file:///1.png")]),
            makeAssistantStep(cascadeId: cid, stepIndex: 2, text: "Done 1"),
            makeUserStep(cascadeId: cid, stepIndex: 3, text: "Check this", media: [StepMediaAttachment(id: "s2", label: "ui.png", mimeType: "image/png", uri: "file:///2.png")])
        ]
        let merged = store.mergeRemoteStepsPreservingOptimisticTurn(cascadeId: cid, remoteSteps: remote)
        let matches = merged.filter { $0.userInput == "Check this" }
        XCTAssertEqual(matches.count, 2)
        XCTAssertNotEqual(matches[0].displayId, matches[1].displayId)
    }

    // MARK: - T06 & T07: HTTP before Stream vs Stream before HTTP

    @MainActor
    func testT06_T07_HttpBeforeStreamAndStreamBeforeHttpConvergeToSingleMessage() {
        // T06: HTTP accepted first, Stream echo arrives later
        let storeA = makeTestStore()
        let cidA = "cas-t06"
        let baseA = [makeUserStep(cascadeId: cidA, stepIndex: 0, text: "Start")]
        storeA.stepsByCascadeId[cidA] = baseA
        storeA.confirmedServerStepsByCascadeId[cidA] = baseA
        storeA.activeCascadeId = cidA
        storeA.composerDraftText = "Order test"
        XCTAssertTrue(storeA.sendCurrentDraft(bypassStreamingQueue: true))
        let clientIdA = storeA.pendingOptimisticTurnsByCascadeId[cidA]?.first?.clientMessageId ?? ""
        storeA.messageDeliveryDiagnostics.recordSendAccepted(clientMessageId: clientIdA, cascadeId: cidA)
        let resA = storeA.mergeRemoteStepsPreservingOptimisticTurn(
            cascadeId: cidA,
            remoteSteps: baseA + [makeUserStep(cascadeId: cidA, stepIndex: 1, text: "Order test")]
        )
        XCTAssertEqual(resA.filter { $0.userInput == "Order test" }.count, 1)

        // T07: Stream echo confirms BEFORE HTTP response (even if HTTP later errors/times out)
        let storeB = makeTestStore()
        let cidB = "cas-t07"
        let baseB = [makeUserStep(cascadeId: cidB, stepIndex: 0, text: "Start")]
        storeB.stepsByCascadeId[cidB] = baseB
        storeB.confirmedServerStepsByCascadeId[cidB] = baseB
        storeB.activeCascadeId = cidB
        storeB.composerDraftText = "Order test"
        XCTAssertTrue(storeB.sendCurrentDraft(bypassStreamingQueue: true))
        let clientIdB = storeB.pendingOptimisticTurnsByCascadeId[cidB]?.first?.clientMessageId ?? ""
        let resB = storeB.mergeRemoteStepsPreservingOptimisticTurn(
            cascadeId: cidB,
            remoteSteps: baseB + [makeUserStep(cascadeId: cidB, stepIndex: 1, text: "Order test")]
        )
        XCTAssertEqual(resB.filter { $0.userInput == "Order test" }.count, 1)
        XCTAssertTrue(storeB.isClientMessageConfirmed(clientIdB, for: cidB))
        // Late duplicate send with same clientMessageId is suppressed
        storeB.composerDraftText = "Order test"
        XCTAssertFalse(storeB.sendCurrentDraft(bypassStreamingQueue: true, clientMessageIdOverride: clientIdB))
    }

    // MARK: - T08: 100x duplicate Stream echo idempotency

    @MainActor
    func testT08_HundredDuplicateStreamEchoesStayIdempotent() {
        let store = makeTestStore()
        let cid = "cas-t08"
        let base = [makeUserStep(cascadeId: cid, stepIndex: 0, text: "Init")]
        store.stepsByCascadeId[cid] = base
        store.confirmedServerStepsByCascadeId[cid] = base
        store.activeCascadeId = cid

        store.composerDraftText = "Idempotent ping"
        XCTAssertTrue(store.sendCurrentDraft(bypassStreamingQueue: true))
        let expectedDisplayId = store.stepsByCascadeId[cid]?.last?.displayId

        let echoSteps = base + [
            makeUserStep(cascadeId: cid, stepIndex: 1, text: "Idempotent ping"),
            makeAssistantStep(cascadeId: cid, stepIndex: 2, text: "Pong")
        ]
        var lastMerged: [CascadeStep] = []
        for _ in 0..<100 {
            lastMerged = store.mergeRemoteStepsPreservingOptimisticTurn(
                cascadeId: cid,
                remoteSteps: echoSteps,
                source: .streamDelta
            )
        }
        let matches = lastMerged.filter { $0.userInput == "Idempotent ping" }
        XCTAssertEqual(matches.count, 1)
        XCTAssertEqual(matches.first?.displayId, expectedDisplayId)
        XCTAssertTrue(store.pendingOptimisticTurnsByCascadeId[cid]?.isEmpty ?? true)
    }

    // MARK: - T09: HTTP 504 after server already received does not duplicate or downgrade

    @MainActor
    func testT09_Http504IsAmbiguousAndAlreadyConfirmedMessageNeverDuplicatesOrDowngrades() {
        let err504 = AntigravityRPCError.httpError(statusCode: 504, body: "Gateway Timeout")
        XCTAssertTrue(
            AntigravitySessionStore.isAmbiguousMidFlightSendFailure(err504, isDeviceNetworkReachable: true),
            "HTTP 504 must be classified as delivery-outcome-unknown"
        )
        let store = makeTestStore()
        let cid = "cas-t09"
        let base = [makeUserStep(cascadeId: cid, stepIndex: 0, text: "Base")]
        store.stepsByCascadeId[cid] = base
        store.confirmedServerStepsByCascadeId[cid] = base
        store.activeCascadeId = cid

        store.composerDraftText = "Deploy fix"
        XCTAssertTrue(store.sendCurrentDraft(bypassStreamingQueue: true, clientMessageIdOverride: "msg-504-stable"))

        // Echo confirms the turn via stream/reconcile probe
        let merged = store.mergeRemoteStepsPreservingOptimisticTurn(
            cascadeId: cid,
            remoteSteps: base + [makeUserStep(cascadeId: cid, stepIndex: 1, text: "Deploy fix")]
        )
        XCTAssertEqual(merged.filter { $0.userInput == "Deploy fix" }.count, 1)
        XCTAssertTrue(store.isClientMessageConfirmed("msg-504-stable", for: cid))

        // Attempting blind resend with same clientMessageId is suppressed
        store.composerDraftText = "Deploy fix"
        XCTAssertFalse(store.sendCurrentDraft(bypassStreamingQueue: true, clientMessageIdOverride: "msg-504-stable"))
    }

    // MARK: - T10 & T21: Single in-flight guard per clientMessageId across concurrent triggers

    @MainActor
    func testT10_T21_ConcurrentRetryTriggersNeverCreateDuplicateInFlightSends() {
        let store = makeTestStore()
        let cid = "cas-t10"
        store.activeCascadeId = cid
        store.inFlightClientMessageIds.insert("msg-inflight-1")

        store.composerDraftText = "Offline reconnect message"
        let launchedSecond = store.sendCurrentDraft(
            bypassStreamingQueue: true,
            clientMessageIdOverride: "msg-inflight-1"
        )
        XCTAssertFalse(launchedSecond, "Second concurrent send for an already in-flight clientMessageId must be suppressed")
        XCTAssertGreaterThanOrEqual(store.messageDeliveryDiagnostics.countersSnapshot().retrySuppressed, 1)
        XCTAssertGreaterThanOrEqual(
            store.messageDeliveryDiagnostics.countersSnapshot().anomaliesByKind[.concurrentSendSameId] ?? 0,
            1
        )
    }

    // MARK: - T11 & T12: Exit+reenter & Kill+restore reconcile cleanly with no duplicates

    func testT11_T12_ExitReenterAndKillRestoreReconcilePendingAgainstConfirmedHistory() {
        let cid = "cas-t11-12"
        let diag = MessageDeliveryDiagnostics()
        let localStep = CascadeStep(
            cascadeId: cid,
            stepIndex: 5,
            type: .userInput,
            status: .done,
            userInput: "Resume after kill",
            clientMessageId: "msg-persisted-1",
            localDisplayId: "msg-persisted-1",
            isOptimisticLocal: true
        )
        let pending = PendingMessageRecord(
            identity: MessageIdentity(
                clientMessageId: "msg-persisted-1",
                hostId: "demo-mac-1",
                cascadeId: cid,
                createdAtMs: 1_000,
                sendSequence: 1,
                localDisplayId: "msg-persisted-1"
            ),
            baselineMaxStepIndex: 4,
            preExistingUserStepIndices: [0, 2],
            normalizedPrompt: "resume after kill",
            attachmentSignature: .fromStep(localStep),
            isBrandNewSession: false,
            deliveryState: .unknownPendingReconciliation,
            step: localStep,
            expiresAt: Date(timeIntervalSince1970: 1) // Even past normal TTL, UNKNOWN/FAILED pending is held for recovery!
        )

        // Restore before server echo arrives: pending survives kill/restore (INV-09)
        let restoredBeforeEcho = MessageEchoReconciler.reconcile(
            cascadeId: cid,
            confirmedServerSteps: (0...4).map { idx in
                idx % 2 == 0
                    ? makeUserStep(cascadeId: cid, stepIndex: idx, text: "Old \(idx)")
                    : makeAssistantStep(cascadeId: cid, stepIndex: idx, text: "Ans \(idx)")
            },
            pendingMessages: [pending],
            confirmedMappings: [:],
            source: .diskCache,
            hostId: "demo-mac-1",
            now: Date(timeIntervalSince1970: 500),
            diagnostics: diag
        )
        XCTAssertEqual(restoredBeforeEcho.presentationSteps.filter { $0.userInput == "Resume after kill" }.count, 1)
        XCTAssertEqual(restoredBeforeEcho.remainingPending.count, 1)

        // Server catches up with Step 5: reconciles into 1 confirmed step
        let afterServerSync = MessageEchoReconciler.reconcile(
            cascadeId: cid,
            confirmedServerSteps: restoredBeforeEcho.confirmedServerSteps + [
                makeUserStep(cascadeId: cid, stepIndex: 5, text: "Resume after kill")
            ],
            pendingMessages: restoredBeforeEcho.remainingPending,
            confirmedMappings: restoredBeforeEcho.confirmedMappings,
            source: .reconnectCatchup,
            hostId: "demo-mac-1",
            now: Date(timeIntervalSince1970: 501),
            diagnostics: diag
        )
        XCTAssertEqual(afterServerSync.presentationSteps.filter { $0.userInput == "Resume after kill" }.count, 1)
        XCTAssertTrue(afterServerSync.remainingPending.isEmpty)
        XCTAssertEqual(afterServerSync.presentationSteps.last?.displayId, "msg-persisted-1")
    }

    // MARK: - T13 & T14: Scroll-up history page during send & late history page preserves tail

    func testT13_SendDuringScrollUpHistoryPaginationNeverDropsOrDuplicatesLatestMessage() {
        let cid = "cas-t13"
        let tail = (180...214).map { idx in
            idx == 180 ? makeUserStep(cascadeId: cid, stepIndex: idx, text: "Old 180")
                : makeAssistantStep(cascadeId: cid, stepIndex: idx, text: "Reply \(idx)")
        }
        let pendingStep = CascadeStep(
            cascadeId: cid,
            stepIndex: 215,
            type: .userInput,
            status: .done,
            userInput: "New while paging",
            clientMessageId: "msg-t13",
            localDisplayId: "msg-t13",
            isOptimisticLocal: true
        )
        let pending = PendingMessageRecord(
            identity: MessageIdentity(clientMessageId: "msg-t13", cascadeId: cid, createdAtMs: 1_000, sendSequence: 1),
            baselineMaxStepIndex: 214,
            preExistingUserStepIndices: [180],
            normalizedPrompt: "new while paging",
            attachmentSignature: .fromStep(pendingStep),
            isBrandNewSession: false,
            step: pendingStep,
            expiresAt: Date(timeIntervalSince1970: 91)
        )

        // T3: Stream confirms Step 215 first
        let confirmedAtT3 = MessageEchoReconciler.reconcile(
            cascadeId: cid,
            confirmedServerSteps: tail + [makeUserStep(cascadeId: cid, stepIndex: 215, text: "New while paging")],
            pendingMessages: [pending],
            confirmedMappings: [:],
            source: .streamDelta,
            now: Date(timeIntervalSince1970: 2)
        )
        XCTAssertEqual(confirmedAtT3.confirmedServerSteps.last?.stepIndex, 215)
        XCTAssertTrue(confirmedAtT3.remainingPending.isEmpty)

        // T5: Earlier history page [120..179] started at T0 returns LATE
        let oldPage = (120...179).map { idx in
            makeAssistantStep(cascadeId: cid, stepIndex: idx, text: "History \(idx)")
        }
        let (mergedServer, tailPreserved) = MessageEchoReconciler.mergeServerSteps(
            existingConfirmed: confirmedAtT3.confirmedServerSteps,
            incomingSteps: oldPage,
            source: .historyPage
        )
        XCTAssertTrue(tailPreserved)
        XCTAssertEqual(mergedServer.first?.stepIndex, 120)
        XCTAssertEqual(mergedServer.last?.stepIndex, 215)

        let afterLatePage = MessageEchoReconciler.reconcile(
            cascadeId: cid,
            confirmedServerSteps: mergedServer,
            pendingMessages: confirmedAtT3.remainingPending,
            confirmedMappings: confirmedAtT3.confirmedMappings,
            source: .historyPage,
            now: Date(timeIntervalSince1970: 3)
        )
        let matches = afterLatePage.presentationSteps.filter { $0.userInput == "New while paging" }
        XCTAssertEqual(matches.count, 1)
        XCTAssertEqual(matches.first?.displayId, "msg-t13")
        XCTAssertEqual(matches.first?.isOptimisticLocal, false)
    }

    func testRepro_T14_EarlierHistoryPagePreservesNewerConfirmedTail() {
        let cid = "cas-repro-paging"
        let confirmedTail = (151...216).map { idx in
            idx == 215
                ? makeUserStep(cascadeId: cid, stepIndex: idx, text: "Latest user prompt")
                : makeAssistantStep(cascadeId: cid, stepIndex: idx, text: "Reply \(idx)")
        }
        let earlierPage = (100...150).map { idx in
            makeAssistantStep(cascadeId: cid, stepIndex: idx, text: "Older \(idx)")
        }

        let mergedConfirmed = AntigravitySessionStore.mergeConfirmedServerPrefix(
            existingConfirmed: confirmedTail,
            incoming: earlierPage
        )
        XCTAssertEqual(mergedConfirmed.first?.stepIndex, 100)
        XCTAssertEqual(mergedConfirmed.last?.stepIndex, 216, "Earlier history page must never wipe newer confirmed tail")
        XCTAssertTrue(mergedConfirmed.contains(where: { $0.stepIndex == 215 && $0.userInput == "Latest user prompt" }))
    }

    // MARK: - T15 & T16: Device switch & session switch isolation (INV-08)

    func testT15_T16_DeviceAndSessionScopePreventCrossContamination() {
        let cidA = "cas-session-A"
        let cidB = "cas-session-B"
        let mappingHostA = ConfirmedMessageMapping(
            clientMessageId: "msg-host-a",
            accountScope: "acct-1",
            hostId: "host-A",
            cascadeId: cidA,
            serverStepIndex: 1,
            localDisplayId: "msg-host-a",
            normalizedPrompt: "hello"
        )
        // Host B has step 1 with same text "hello" -> must NOT inherit Host A's displayId
        let resHostB = MessageEchoReconciler.reconcile(
            cascadeId: cidA,
            confirmedServerSteps: [makeUserStep(cascadeId: cidA, stepIndex: 1, text: "hello")],
            pendingMessages: [],
            confirmedMappings: ["msg-host-a": mappingHostA],
            source: .tailPage,
            accountScope: "acct-1",
            hostId: "host-B"
        )
        XCTAssertNil(resHostB.presentationSteps.first?.localDisplayId, "Host A mapping must not contaminate Host B")

        // Session B has independent state from Session A
        let resSessionB = MessageEchoReconciler.reconcile(
            cascadeId: cidB,
            confirmedServerSteps: [makeUserStep(cascadeId: cidB, stepIndex: 1, text: "hello")],
            pendingMessages: [],
            confirmedMappings: [:],
            source: .tailPage,
            accountScope: "acct-1",
            hostId: "host-A"
        )
        XCTAssertEqual(resSessionB.presentationSteps.count, 1)
        XCTAssertEqual(resSessionB.presentationSteps.first?.cascadeId, cidB)
    }

    // MARK: - T17 & T18: Mid-turn Steer & Queue after this turn

    @MainActor
    func testT17_T18_SteerAndQueuedMessagesNeverDoubleDisplay() {
        let store = makeTestStore()
        let cid = "cas-t17-18"
        let base = [
            makeUserStep(cascadeId: cid, stepIndex: 0, text: "Run build"),
            CascadeStep(cascadeId: cid, stepIndex: 1, type: .runCommand, status: .inProgress)
        ]
        store.summaries = [
            CascadeSummary(
                cascadeId: cid,
                title: "Build",
                projectSlug: "sample-svc",
                workspaceUri: "file:///Users/dev/sample-svc",
                branchName: "main",
                status: .inProgress,
                stepCount: 2,
                currentStepIndex: 2,
                totalSteps: 2,
                updatedAt: Date()
            )
        ]
        store.stepsByCascadeId[cid] = base
        store.confirmedServerStepsByCascadeId[cid] = base
        store.activeCascadeId = cid

        // T18: Queue after this turn
        store.appearancePreferences.queuedMessageDeliveryStrategy = .whenIdle
        store.composerDraftText = "After build, run tests"
        XCTAssertTrue(store.sendCurrentDraft())
        XCTAssertEqual(store.queuedMessages.count, 1)
        let queuedItem = store.queuedMessages[0]
        // Promote queued item to Steer -> removed from queuedMessages and assigned deterministic clientMessageId
        store.steerOrSendQueuedMessage(id: queuedItem.id)
        XCTAssertTrue(store.queuedMessages.isEmpty)
        let steered = store.stepsByCascadeId[cid]?.last
        XCTAssertEqual(steered?.clientMessageId, "msg-queued-\(queuedItem.id)")
        XCTAssertEqual(steered?.deliveryStrategy, .nextInvocation)

        // Server echoes steered turn -> reconciled in place with strategy preserved
        let merged = store.mergeRemoteStepsPreservingOptimisticTurn(
            cascadeId: cid,
            remoteSteps: base + [makeUserStep(cascadeId: cid, stepIndex: 2, text: "After build, run tests")]
        )
        let matches = merged.filter { $0.userInput == "After build, run tests" }
        XCTAssertEqual(matches.count, 1)
        XCTAssertEqual(matches.first?.deliveryStrategy, .nextInvocation)
        XCTAssertEqual(matches.first?.clientMessageId, "msg-queued-\(queuedItem.id)")
    }

    // MARK: - T19: Local image preview preserved while server omits inline bytes, then upgraded smoothly

    func testT19_LocalImagePreviewPreservedUntilServerAssetReadyWithoutDuplication() {
        let cid = "cas-t19"
        let localAttachment = StepMediaAttachment(
            id: "local-img-0",
            label: "design.png",
            mimeType: "image/png",
            inlineBase64Data: tinyPngBase64
        )
        let localStep = CascadeStep(
            cascadeId: cid,
            stepIndex: 1,
            type: .userInput,
            status: .done,
            userInput: "Check design",
            attachedMedia: [localAttachment],
            clientMessageId: "msg-t19",
            localDisplayId: "msg-t19",
            isOptimisticLocal: true
        )
        let pending = PendingMessageRecord(
            identity: MessageIdentity(clientMessageId: "msg-t19", cascadeId: cid, createdAtMs: 1_000, sendSequence: 1),
            baselineMaxStepIndex: 0,
            preExistingUserStepIndices: [0],
            normalizedPrompt: "check design",
            attachmentSignature: .fromStep(localStep),
            isBrandNewSession: false,
            step: localStep,
            expiresAt: Date(timeIntervalSince1970: 91)
        )

        // Phase 1: Server echoes step WITHOUT inline bytes yet
        let serverWithoutBytes = makeUserStep(
            cascadeId: cid,
            stepIndex: 1,
            text: "Check design",
            media: [StepMediaAttachment(id: "srv-img-1", label: "design.png", mimeType: "image/png", uri: "file:///tmp/design.png")]
        )
        let phase1 = MessageEchoReconciler.reconcile(
            cascadeId: cid,
            confirmedServerSteps: [makeUserStep(cascadeId: cid, stepIndex: 0, text: "Start"), serverWithoutBytes],
            pendingMessages: [pending],
            confirmedMappings: [:],
            source: .streamDelta,
            now: Date(timeIntervalSince1970: 2)
        )
        let stepP1 = phase1.presentationSteps.first(where: { $0.stepIndex == 1 })
        XCTAssertEqual(stepP1?.attachedMedia.count, 1)
        XCTAssertEqual(stepP1?.attachedMedia.first?.id, "local-img-0", "Stable local attachment id prevents UI image reload")
        XCTAssertEqual(stepP1?.attachedMedia.first?.inlineBase64Data, tinyPngBase64)

        // Phase 2: Server later delivers remote bytes -> smoothly upgrades without duplicating attachment
        let serverWithBytes = makeUserStep(
            cascadeId: cid,
            stepIndex: 1,
            text: "Check design",
            media: [StepMediaAttachment(id: "srv-img-1", label: "design.png", mimeType: "image/png", inlineBase64Data: tinyPngBase64, uri: "file:///tmp/design.png")]
        )
        let phase2 = MessageEchoReconciler.reconcile(
            cascadeId: cid,
            confirmedServerSteps: [makeUserStep(cascadeId: cid, stepIndex: 0, text: "Start"), serverWithBytes],
            pendingMessages: phase1.remainingPending,
            confirmedMappings: phase1.confirmedMappings,
            source: .streamDelta,
            now: Date(timeIntervalSince1970: 3)
        )
        let stepP2 = phase2.presentationSteps.first(where: { $0.stepIndex == 1 })
        XCTAssertEqual(stepP2?.attachedMedia.count, 1)
        XCTAssertEqual(stepP2?.displayId, "msg-t19")
    }

    // MARK: - T20: Another device sends same text simultaneously -> never delete real message

    func testT20_OtherDeviceSendingSameTextPreservesBothRealMessages() {
        let cid = "cas-t20"
        let localStep = CascadeStep(
            cascadeId: cid,
            stepIndex: 2,
            type: .userInput,
            status: .done,
            userInput: "status",
            clientMessageId: "msg-phone-1",
            localDisplayId: "msg-phone-1",
            isOptimisticLocal: true
        )
        let pending = PendingMessageRecord(
            identity: MessageIdentity(clientMessageId: "msg-phone-1", cascadeId: cid, createdAtMs: 1_000, sendSequence: 1),
            baselineMaxStepIndex: 1,
            preExistingUserStepIndices: [0],
            normalizedPrompt: "status",
            attachmentSignature: .fromStep(localStep),
            isBrandNewSession: false,
            step: localStep,
            expiresAt: Date(timeIntervalSince1970: 91)
        )

        // Desktop sent "status" (Step 2) AND Phone sent "status" (Step 4)
        let serverSteps = [
            makeUserStep(cascadeId: cid, stepIndex: 0, text: "Start"),
            makeAssistantStep(cascadeId: cid, stepIndex: 1, text: "Ready"),
            makeUserStep(cascadeId: cid, stepIndex: 2, text: "status", clientMessageId: "msg-desktop-9"),
            makeAssistantStep(cascadeId: cid, stepIndex: 3, text: "OK 1"),
            makeUserStep(cascadeId: cid, stepIndex: 4, text: "status", clientMessageId: "msg-phone-1")
        ]
        let res = MessageEchoReconciler.reconcile(
            cascadeId: cid,
            confirmedServerSteps: serverSteps,
            pendingMessages: [pending],
            confirmedMappings: [:],
            source: .tailPage,
            now: Date(timeIntervalSince1970: 2)
        )
        let statusSteps = res.presentationSteps.filter { $0.userInput == "status" }
        XCTAssertEqual(statusSteps.count, 2, "Must preserve both Desktop and Phone messages")
        XCTAssertEqual(statusSteps[0].stepIndex, 2)
        XCTAssertEqual(statusSteps[1].stepIndex, 4)
        XCTAssertEqual(statusSteps[1].displayId, "msg-phone-1")
    }

    // MARK: - T22: Stale disk cache arriving after live data never regresses confirmed steps (INV-07)

    func testT22_StaleDiskCacheNeverOverwritesFresherLiveServerSteps() {
        let cid = "cas-t22"
        let freshLive = [
            makeUserStep(cascadeId: cid, stepIndex: 10, text: "Live prompt"),
            makeAssistantStep(cascadeId: cid, stepIndex: 11, text: "Fresh live final answer", status: .done)
        ]
        let staleDisk = [
            makeUserStep(cascadeId: cid, stepIndex: 10, text: "Live prompt"),
            makeAssistantStep(cascadeId: cid, stepIndex: 11, text: "Stale partial stream...", status: .inProgress)
        ]
        let (merged, tailPreserved) = MessageEchoReconciler.mergeServerSteps(
            existingConfirmed: freshLive,
            incomingSteps: staleDisk,
            source: .diskCache
        )
        XCTAssertTrue(tailPreserved)
        XCTAssertEqual(merged.count, 2)
        XCTAssertEqual(merged[1].status, .done)
        XCTAssertEqual(merged[1].plannerResponse?.response, "Fresh live final answer")
    }

    // MARK: - T23: Production incident repro (inflated baseline + image/text + agent work)

    @MainActor
    func testRepro_T23_InflatedBaselineDoesNotDuplicateImageTextMessageAfterAgentWork() {
        let store = makeTestStore()
        let cid = "11111111-2222-3333-4444-555555555555"

        let tailSteps: [CascadeStep] = (166...214).map { idx in
            idx == 166
                ? makeUserStep(cascadeId: cid, stepIndex: idx, text: "Earlier turn")
                : makeAssistantStep(cascadeId: cid, stepIndex: idx, text: "Work \(idx)")
        }
        store.summaries = [
            CascadeSummary(
                cascadeId: cid,
                title: "Long Session",
                projectSlug: "sample-svc",
                workspaceUri: "file:///Users/dev/sample-svc",
                branchName: "main",
                status: .done,
                stepCount: 218, // Stale summary count > actual confirmed max index (214)
                currentStepIndex: 218,
                totalSteps: 218,
                updatedAt: Date()
            )
        ]
        store.stepsByCascadeId[cid] = tailSteps
        store.confirmedServerStepsByCascadeId[cid] = tailSteps
        store.activeCascadeId = cid

        let imageChip = ComposerAttachmentChip(
            kind: .imageScreenshot,
            label: "screenshot.png",
            targetUri: "",
            mimeType: "image/png",
            inlineBase64Data: tinyPngBase64
        )
        store.composerDraftText = "Please inspect this screenshot"
        store.composerAttachments = [imageChip]
        XCTAssertTrue(store.sendCurrentDraft(bypassStreamingQueue: true))

        var remoteAfterWork = tailSteps
        remoteAfterWork.append(
            makeUserStep(
                cascadeId: cid,
                stepIndex: 215,
                text: "Please inspect this screenshot",
                media: [
                    StepMediaAttachment(
                        id: "srv-img-215",
                        label: "screenshot.png",
                        mimeType: "image/png",
                        uri: "file:///tmp/screenshot.png"
                    )
                ],
                mentions: ["screenshot.png"]
            )
        )
        for idx in 216...220 {
            remoteAfterWork.append(
                CascadeStep(
                    cascadeId: cid,
                    stepIndex: idx,
                    type: .viewFile,
                    status: .done,
                    viewFile: ViewFilePayload(fileUri: "file:///Users/dev/sample-svc/File\(idx).swift")
                )
            )
        }

        let merged = store.mergeRemoteStepsPreservingOptimisticTurn(
            cascadeId: cid,
            remoteSteps: remoteAfterWork
        )
        let matchingUserSteps = merged.filter { step in
            step.type == .userInput && step.userInput == "Please inspect this screenshot"
        }
        XCTAssertEqual(matchingUserSteps.count, 1)
        XCTAssertEqual(matchingUserSteps.first?.stepIndex, 215)
        XCTAssertFalse(matchingUserSteps.first?.attachedMedia.isEmpty ?? true)
    }

    // MARK: - T24: Draft cascade ID migration preserves stable displayId & clientMessageId

    @MainActor
    func testT24_NewSessionDraftIdMigrationPreservesMessageIdentity() {
        let store = makeTestStore()
        let draftId = "cas-local-draft-123"
        let serverId = "aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee"
        store.activeCascadeId = draftId
        store.composerDraftText = "Bootstrap new feature"
        XCTAssertTrue(store.sendCurrentDraft(bypassStreamingQueue: true))

        let originalClientId = store.stepsByCascadeId[draftId]?.first?.clientMessageId
        let originalDisplayId = store.stepsByCascadeId[draftId]?.first?.displayId
        XCTAssertNotNil(originalClientId)

        store.migrateCascadeSession(from: draftId, to: serverId)
        XCTAssertNil(store.pendingOptimisticTurnsByCascadeId[draftId])
        XCTAssertEqual(store.pendingOptimisticTurnsByCascadeId[serverId]?.first?.clientMessageId, originalClientId)

        let merged = store.mergeRemoteStepsPreservingOptimisticTurn(
            cascadeId: serverId,
            remoteSteps: [makeUserStep(cascadeId: serverId, stepIndex: 0, text: "Bootstrap new feature")]
        )
        XCTAssertEqual(merged.count, 1)
        XCTAssertEqual(merged.first?.displayId, originalDisplayId)
        XCTAssertEqual(merged.first?.clientMessageId, originalClientId)
    }

    // MARK: - T25: 3701-step long session bounded tail + pagination never pollutes bounds or triggers full pull (INV-10)

    @MainActor
    func testT25_Long3701StepSessionSendAndPagingStayBoundedAndPreserveOptimisticSeparation() {
        let store = makeTestStore()
        let cid = "cas-long-3701"
        let tail = (3651...3700).map { idx in
            idx == 3651 ? makeUserStep(cascadeId: cid, stepIndex: idx, text: "Earlier 3651")
                : makeAssistantStep(cascadeId: cid, stepIndex: idx, text: "Work \(idx)")
        }
        store.stepsByCascadeId[cid] = tail
        store.confirmedServerStepsByCascadeId[cid] = tail
        store.activeCascadeId = cid

        // Send 3 local messages while tail is 3651..3700 -> confirmed server bounds MUST stay 3701!
        for i in 1...3 {
            store.composerDraftText = "Long session message \(i)"
            XCTAssertTrue(store.sendCurrentDraft(bypassStreamingQueue: true))
        }
        let confirmedOnly = store.confirmedServerSteps(for: cid)
        XCTAssertEqual(confirmedOnly.last?.stepIndex, 3700, "Optimistic turns must NEVER inflate server step bounds")
        XCTAssertEqual(CascadeStep.coveredStepExtent(in: confirmedOnly), 3701)

        // Earlier page [3601..3650] arrives concurrently with send -> stitches cleanly with zero tail loss
        let earlierPage = (3601...3650).map { idx in
            makeAssistantStep(cascadeId: cid, stepIndex: idx, text: "Earlier \(idx)")
        }
        let (mergedServer, tailPreserved) = MessageEchoReconciler.mergeServerSteps(
            existingConfirmed: confirmedOnly,
            incomingSteps: earlierPage,
            source: .historyPage
        )
        XCTAssertTrue(tailPreserved)
        XCTAssertEqual(mergedServer.first?.stepIndex, 3601)
        XCTAssertEqual(mergedServer.last?.stepIndex, 3700)
        XCTAssertEqual(mergedServer.count, 100, "Must only hold bounded paged window, never unbounded 0..3700")
    }

    // MARK: - Randomized Out-of-Order Event Fuzz Test (50 deterministic seeds)

    func testRandomizedOutOfOrderRpcStreamPagingCacheReconnectEventsAlwaysConverge() {
        let cid = "cas-fuzz"
        let baseSteps: [CascadeStep] = (180...214).map { idx in
            idx == 180
                ? makeUserStep(cascadeId: cid, stepIndex: idx, text: "Seed prompt")
                : makeAssistantStep(cascadeId: cid, stepIndex: idx, text: "Seed work \(idx)")
        }
        let earlierPage: [CascadeStep] = (140...179).map { idx in
            makeAssistantStep(cascadeId: cid, stepIndex: idx, text: "History \(idx)")
        }
        let staleCache: [CascadeStep] = (180...214).map { idx in
            idx == 180
                ? makeUserStep(cascadeId: cid, stepIndex: idx, text: "Seed prompt")
                : makeAssistantStep(cascadeId: cid, stepIndex: idx, text: "Stale \(idx)", status: .inProgress)
        }
        let echoA = makeUserStep(cascadeId: cid, stepIndex: 215, text: "continue")
        let workA = makeAssistantStep(cascadeId: cid, stepIndex: 216, text: "Worked A")
        let echoB = makeUserStep(cascadeId: cid, stepIndex: 217, text: "continue")
        let workB = makeAssistantStep(cascadeId: cid, stepIndex: 218, text: "Worked B")

        enum FuzzEvent {
            case historyPage
            case staleDiskCache
            case streamEchoA
            case streamWorkA
            case tailEchoAB
            case reconnectCatchup
            case duplicateEchoA
        }

        for seed in UInt64(1)...UInt64(50) {
            var rng = SeededRandom(seed: seed)
            let stepA = CascadeStep(
                cascadeId: cid, stepIndex: 215, type: .userInput, status: .done,
                userInput: "continue", clientMessageId: "fuzz-a-\(seed)", localDisplayId: "fuzz-a-\(seed)", isOptimisticLocal: true
            )
            let stepB = CascadeStep(
                cascadeId: cid, stepIndex: 216, type: .userInput, status: .done,
                userInput: "continue", clientMessageId: "fuzz-b-\(seed)", localDisplayId: "fuzz-b-\(seed)", isOptimisticLocal: true
            )
            var pending: [PendingMessageRecord] = [
                PendingMessageRecord(
                    identity: MessageIdentity(clientMessageId: "fuzz-a-\(seed)", cascadeId: cid, createdAtMs: 1_000, sendSequence: 1),
                    baselineMaxStepIndex: 214, preExistingUserStepIndices: [180], normalizedPrompt: "continue",
                    attachmentSignature: .fromStep(stepA), isBrandNewSession: false, step: stepA, expiresAt: Date(timeIntervalSince1970: 91)
                ),
                PendingMessageRecord(
                    identity: MessageIdentity(clientMessageId: "fuzz-b-\(seed)", cascadeId: cid, createdAtMs: 1_001, sendSequence: 2),
                    baselineMaxStepIndex: 214, preExistingUserStepIndices: [180], normalizedPrompt: "continue",
                    attachmentSignature: .fromStep(stepB), isBrandNewSession: false, step: stepB, expiresAt: Date(timeIntervalSince1970: 91)
                )
            ]
            var confirmed = baseSteps
            var mappings: [String: ConfirmedMessageMapping] = [:]

            var events: [FuzzEvent] = [
                .historyPage, .staleDiskCache, .streamEchoA, .streamWorkA, .tailEchoAB, .reconnectCatchup, .duplicateEchoA
            ]
            // Fisher-Yates shuffle with deterministic RNG
            for i in stride(from: events.count - 1, through: 1, by: -1) {
                let j = Int(rng.next() % UInt64(i + 1))
                events.swapAt(i, j)
            }

            for event in events {
                let (incoming, source, complete): ([CascadeStep], StepMergeSource, Bool) = {
                    switch event {
                    case .historyPage: return (earlierPage, .historyPage, false)
                    case .staleDiskCache: return (staleCache, .diskCache, false)
                    case .streamEchoA: return ([echoA], .streamDelta, false)
                    case .streamWorkA: return ([echoA, workA], .streamDelta, false)
                    case .tailEchoAB: return (baseSteps + [echoA, workA, echoB, workB], .tailPage, true)
                    case .reconnectCatchup: return ([echoA, workA, echoB, workB], .reconnectCatchup, false)
                    case .duplicateEchoA: return ([echoA], .streamDelta, false)
                    }
                }()

                let (mergedServer, _) = MessageEchoReconciler.mergeServerSteps(
                    existingConfirmed: confirmed,
                    incomingSteps: incoming,
                    source: source,
                    isSnapshotComplete: complete
                )
                let res = MessageEchoReconciler.reconcile(
                    cascadeId: cid,
                    confirmedServerSteps: mergedServer,
                    pendingMessages: pending,
                    confirmedMappings: mappings,
                    source: source,
                    now: Date(timeIntervalSince1970: 5)
                )
                confirmed = res.confirmedServerSteps
                pending = res.remainingPending
                mappings = res.confirmedMappings

                // Invariant at EVERY intermediate step: displayIds are unique and "continue" count is ALWAYS exactly 2
                let displayIds = res.presentationSteps.map { "\($0.displayId)-\($0.type.rawValue)" }
                XCTAssertEqual(displayIds.count, Set(displayIds).count, "Seed \(seed): duplicate UI displayId detected")
                XCTAssertEqual(
                    res.presentationSteps.filter { $0.userInput == "continue" }.count,
                    2,
                    "Seed \(seed): two intentional sends must always display as 2 (never 1 or 3)"
                )
            }

            // Final convergence assertions
            XCTAssertTrue(pending.isEmpty, "Seed \(seed): all pending turns must converge to confirmed")
            XCTAssertEqual(confirmed.first?.stepIndex, 140, "Seed \(seed): history page preserved")
            XCTAssertEqual(confirmed.last?.stepIndex, 218, "Seed \(seed): tail preserved")
            let finalContinues = confirmed.filter { $0.userInput == "continue" }
            XCTAssertEqual(finalContinues.count, 2, "Seed \(seed)")
            XCTAssertEqual(finalContinues[0].stepIndex, 215, "Seed \(seed)")
            XCTAssertEqual(finalContinues[1].stepIndex, 217, "Seed \(seed)")
        }
    }

    // MARK: - Section 11: Diagnostics Privacy & Report Formatting

    func testDiagnosticsFormatReportAnonymizesIdsAndNeverLeaksRawContent() {
        let diag = MessageDeliveryDiagnostics()
        diag.recordCreate(clientMessageId: "secret-msg-raw-1", cascadeId: "secret-cascade-raw-1", attachmentsCount: 1, baselineStepIndex: 214, nowMs: 1_000)
        diag.recordOptimisticInsert(clientMessageId: "secret-msg-raw-1", cascadeId: "secret-cascade-raw-1", displayId: "secret-display-1", nowMs: 1_003)
        diag.recordSendStart(clientMessageId: "secret-msg-raw-1", cascadeId: "secret-cascade-raw-1", attempt: 1, nowMs: 1_006)
        diag.recordSendAccepted(clientMessageId: "secret-msg-raw-1", cascadeId: "secret-cascade-raw-1", nowMs: 1_532)
        diag.recordServerEcho(cascadeId: "secret-cascade-raw-1", serverStepIndex: 215, source: "stream", nowMs: 1_816)
        diag.recordReconcile(clientMessageId: "secret-msg-raw-1", cascadeId: "secret-cascade-raw-1", serverStepIndex: 215, matched: true, reason: "p3_strong_content_attachment", baselineStepIndex: 214, nowMs: 1_817)
        diag.recordMerge(
            cascadeId: "secret-cascade-raw-1",
            source: "history-page",
            revisionBefore: 1,
            revisionAfter: 2,
            confirmedBefore: 50,
            confirmedAfter: 100,
            pendingBefore: 0,
            pendingAfter: 0,
            tailPreserved: true,
            staleRejected: false,
            duplicateCandidates: 0,
            nowMs: 1_818
        )

        let report = diag.formatReportLines(nowMs: 2_000).joined(separator: "\n")
        XCTAssertTrue(report.contains("Message Delivery:"))
        XCTAssertTrue(report.contains("created=1"))
        XCTAssertTrue(report.contains("confirmed=1"))
        XCTAssertTrue(report.contains("Message Lifecycle"))
        XCTAssertTrue(report.contains("MessageMerge"))
        XCTAssertFalse(report.contains("secret-msg-raw-1"), "Raw clientMessageId must be anonymized")
        XCTAssertFalse(report.contains("secret-cascade-raw-1"), "Raw cascadeId must be anonymized")
        XCTAssertFalse(report.contains("secret-display-1"), "Raw displayId must be anonymized")
        let fp1 = diag.saltedContentFingerprint("hello")
        let fp2 = diag.saltedContentFingerprint("hello")
        XCTAssertNotNil(fp1)
        XCTAssertEqual(fp1, fp2)
        XCTAssertFalse(fp1!.contains("hello"))
    }

    // MARK: - Section 12: Send & Steer Timeline Identity and Media Stability

    func testTimelineRowIdStaysStableAcrossSteerStepIndexShiftsAndDraftMigration() {
        let draftCid = "cas-draft-steer"
        let serverCid = "uuid-server-steer"
        let optimisticSteer = CascadeStep(
            cascadeId: draftCid,
            stepIndex: 5,
            type: .userInput,
            status: .done,
            userInput: "Also check the photos",
            deliveryStrategy: .nextInvocation,
            clientMessageId: "msg-steer-stable",
            localDisplayId: "msg-steer-stable",
            isOptimisticLocal: true
        )
        let rowBefore = CascadeTimelineRow.singleStep(optimisticSteer, isTrailingItem: true)
        XCTAssertEqual(rowBefore.id, "msg-steer-stable-\(CortexStepType.userInput.rawValue)")

        // Simulate agent emitting intermediate tool steps while Steer shifts stepIndex 5 -> 7
        var shiftedPending = optimisticSteer
        shiftedPending.stepIndex = 7
        let rowShifted = CascadeTimelineRow.singleStep(shiftedPending, isTrailingItem: true)
        XCTAssertEqual(rowShifted.id, rowBefore.id)

        // Simulate draft cascadeId migration + server echo at stepIndex 8
        let confirmedSteer = CascadeStep(
            cascadeId: serverCid,
            stepIndex: 8,
            type: .userInput,
            status: .done,
            userInput: "Also check the photos",
            deliveryStrategy: .nextInvocation,
            clientMessageId: "msg-steer-stable",
            localDisplayId: "msg-steer-stable",
            isOptimisticLocal: false
        )
        let rowConfirmed = CascadeTimelineRow.singleStep(confirmedSteer, isTrailingItem: false)
        XCTAssertEqual(rowConfirmed.id, rowBefore.id)
    }

    func testMediaAttachmentMergePreservesLocalIdEvenWhenRemoteEchoesInlineDataAndUri() {
        let localPhoto = StepMediaAttachment(
            id: "local-chip-uuid-1",
            label: "photo-1.png",
            mimeType: "image/png",
            inlineBase64Data: "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII=",
            thumbnailBase64Data: nil,
            uri: nil
        )
        let remoteEchoPhoto = StepMediaAttachment(
            id: "server-media-0",
            label: "photo-1.png",
            mimeType: "image/png",
            inlineBase64Data: "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/5+hHgAHggJ/PchI7wAAAABJRU5ErkJggg==",
            thumbnailBase64Data: "tiny-thumb",
            uri: "file:///Users/dev/demo/photo-1.png"
        )

        let merged = StepMediaAttachment.mergeAttachmentLists(remote: [remoteEchoPhoto], local: [localPhoto])
        XCTAssertEqual(merged.count, 1)
        XCTAssertEqual(merged[0].id, "local-chip-uuid-1", "Local media id must survive echo so thumbnail views never remount")
        XCTAssertEqual(merged[0].uri, "file:///Users/dev/demo/photo-1.png")
        XCTAssertEqual(merged[0].thumbnailBase64Data, "tiny-thumb")
    }

    @MainActor
    func testMigrateCascadeSessionRecordsInPlaceMigrationSourceForZeroReloadTimeline() {
        let store = makeTestStore()
        let draftId = "cas-optimistic-1"
        let serverId = "server-uuid-1"
        store.stepsByCascadeId[draftId] = [
            CascadeStep(
                cascadeId: draftId,
                stepIndex: 0,
                type: .userInput,
                status: .done,
                userInput: "hello",
                clientMessageId: "msg-draft-1",
                localDisplayId: "msg-draft-1",
                isOptimisticLocal: true
            )
        ]
        store.activeCascadeId = draftId

        XCTAssertFalse(store.isInPlaceCascadeMigration(from: draftId, to: serverId))
        store.migrateCascadeSession(from: draftId, to: serverId)
        XCTAssertEqual(store.migratedSourceCascadeId(for: serverId), draftId)
        XCTAssertTrue(store.isInPlaceCascadeMigration(from: draftId, to: serverId))
        XCTAssertFalse(store.isInPlaceCascadeMigration(from: "other-chat", to: serverId))
    }

    @MainActor
    func testSendAndSteerOnTailHydratedSparseChatNeverFlashLoadingOrSyncingLatest() {
        let store = makeTestStore()
        let cid = "cas-sparse-tail-loading"
        let tailSteps: [CascadeStep] = [
            CascadeStep(
                cascadeId: cid,
                stepIndex: 40,
                type: .userInput,
                status: .done,
                userInput: "Earlier user message"
            ),
            CascadeStep(
                cascadeId: cid,
                stepIndex: 41,
                type: .plannerResponse,
                status: .done,
                plannerResponse: PlannerResponsePayload(response: "Earlier assistant reply")
            ),
            CascadeStep(
                cascadeId: cid,
                stepIndex: 43, // Intentional sparse gap at 42
                type: .plannerResponse,
                status: .done,
                plannerResponse: PlannerResponsePayload(response: "Follow-up reply after sparse step")
            )
        ]
        store.summaries = [
            CascadeSummary(
                cascadeId: cid,
                title: "Tail Hydrated Chat",
                projectSlug: "demo",
                workspaceUri: "file:///Users/dev/demo",
                branchName: "main",
                status: .done,
                stepCount: 44
            )
        ]
        store.stepsByCascadeId[cid] = tailSteps
        store.activeCascadeId = cid
        store.pendingPrioritizedRefreshCascadeId = cid
        store.isLoadingSteps = true
        store.isSyncingLatestSteps = true

        // 1. Send message clears stale loading/syncing & pendingPrioritizedRefreshCascadeId
        store.composerDraftText = "Check this"
        XCTAssertTrue(store.sendCurrentDraft(bypassStreamingQueue: true))
        XCTAssertNil(store.pendingPrioritizedRefreshCascadeId)
        XCTAssertFalse(store.isLoadingSteps, "Send on tail-hydrated sparse chat must clear isLoadingSteps")
        XCTAssertFalse(store.isSyncingLatestSteps, "Send must clear isSyncingLatestSteps")

        // 2. Post-send syncStepsForCascade must not re-flash loading or syncing latest
        store.pendingPrioritizedRefreshCascadeId = cid
        store.syncStepsForCascade(cid, pollUntilIdle: true, forceRefresh: false, showLatestSyncIndicator: true)
        XCTAssertFalse(store.isLoadingSteps, "Post-send sync must not flash isLoadingSteps on sparse tail")
        XCTAssertFalse(store.isSyncingLatestSteps, "Post-send sync must not flash isSyncingLatestSteps")
        XCTAssertNil(store.pendingPrioritizedRefreshCascadeId)

        // 3. Mid-turn Steer also keeps loading/syncing indicators suppressed
        store.composerDraftText = "Steer note"
        XCTAssertTrue(store.sendCurrentDraft(bypassStreamingQueue: true, deliveryStrategyOverride: .nextInvocation))
        store.syncStepsForCascade(cid, pollUntilIdle: true, forceRefresh: false, showLatestSyncIndicator: true)
        XCTAssertFalse(store.isLoadingSteps, "Post-steer sync must not flash isLoadingSteps")
        XCTAssertFalse(store.isSyncingLatestSteps, "Post-steer sync must not flash isSyncingLatestSteps")
    }

    @MainActor
    func testShortPromptOnTailLoadedBackgroundWorkingChatSurvivesPreEchoFullSnapshot() {
        let store = makeTestStore()
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.isVerificationMode = false
        let cid = "cas-ios-short-prompt-bg"
        let sixMinutesAgo = Date().addingTimeInterval(-360)

        // Tail-only load (160..199) on a conversation with a background task running and idle main turn.
        let tailSteps: [CascadeStep] = (160...199).map { idx in
            if idx == 165 {
                var s = makeUserStep(cascadeId: cid, stepIndex: idx, text: "Check step 165")
                s.createdAt = sixMinutesAgo
                return s
            }
            var s = makeAssistantStep(cascadeId: cid, stepIndex: idx, text: "Reply \(idx)")
            s.createdAt = sixMinutesAgo
            return s
        }
        store.summaries = [
            CascadeSummary(
                cascadeId: cid,
                title: "Long Chat With Background Task",
                projectSlug: "demo",
                workspaceUri: "file:///Users/dev/demo",
                branchName: "main",
                status: .done,
                stepCount: 200,
                notFullyIdle: true,
                backgroundTaskCount: 1
            )
        ]
        store.confirmedServerStepsByCascadeId[cid] = tailSteps
        store.stepsByCascadeId[cid] = tailSteps
        store.activeCascadeId = cid

        // User sends single-character prompt "好".
        store.composerDraftText = "好"
        XCTAssertTrue(store.sendCurrentDraft(bypassStreamingQueue: true, clientMessageIdOverride: "msg-ios-hao-1"))
        XCTAssertEqual(store.activeSteps.last?.userInput, "好")
        XCTAssertTrue(store.isCascadeStreaming)

        // Full 0..199 snapshot arrives before step 200 ("好") is echoed, containing earlier turns
        // with both substring ("好的，继续") and exact ("好") matches, plus IDLE runStatus.
        let preEchoFullSnapshot: [CascadeStep] = (0...199).map { idx in
            let s: CascadeStep
            switch idx {
            case 12:
                s = makeUserStep(cascadeId: cid, stepIndex: idx, text: "好的，继续排查")
            case 45:
                s = makeUserStep(cascadeId: cid, stepIndex: idx, text: "好")
            case 90:
                s = makeUserStep(cascadeId: cid, stepIndex: idx, text: "帮我修好问题")
            case 165:
                s = makeUserStep(cascadeId: cid, stepIndex: idx, text: "Check step 165")
            default:
                s = makeAssistantStep(cascadeId: cid, stepIndex: idx, text: "Reply \(idx)")
            }
            var dated = s
            dated.createdAt = sixMinutesAgo
            return dated
        }
        store.applyKmpLiveChatUpdate(
            KmpLiveChatUpdate(
                cascadeId: cid,
                steps: preEchoFullSnapshot,
                totalLength: 200,
                runStatus: "CASCADE_RUN_STATUS_IDLE",
                isSnapshotComplete: true
            )
        )

        // The optimistic "好" bubble and active running state MUST survive until the real echo arrives.
        XCTAssertEqual(store.activeSteps.last?.userInput, "好", "Pre-echo full snapshot must not drop optimistic short prompt")
        XCTAssertEqual(store.activeSteps.last?.clientMessageId, "msg-ios-hao-1")
        XCTAssertTrue(store.activeSteps.last?.isOptimisticLocal == true)
        XCTAssertTrue(store.hasPendingOptimisticUserTurn(for: cid))
        XCTAssertEqual(store.activeSummary?.status, .inProgress, "Optimistic running status must not flip back to idle")
        XCTAssertTrue(store.isCascadeStreaming)

        // Server echoes step 200 ("好") -> reconciles in place with stable displayId.
        var echoedStep = makeUserStep(cascadeId: cid, stepIndex: 200, text: "好")
        echoedStep.createdAt = Date()
        store.applyKmpLiveChatUpdate(
            KmpLiveChatUpdate(
                cascadeId: cid,
                steps: preEchoFullSnapshot + [echoedStep],
                totalLength: 201,
                runStatus: "CASCADE_RUN_STATUS_RUNNING",
                isSnapshotComplete: false
            )
        )
        XCTAssertEqual(store.activeSteps.last?.stepIndex, 200)
        XCTAssertEqual(store.activeSteps.last?.userInput, "好")
        XCTAssertEqual(store.activeSteps.last?.displayId, "msg-ios-hao-1")
        XCTAssertFalse(store.activeSteps.last?.isOptimisticLocal == true)
        XCTAssertFalse(store.hasPendingOptimisticUserTurn(for: cid))
    }

    // The baseline is a guess here, so only the last user steps of the host may be the echo of a pending message.
    func testAFailedMessageBeforeItDoesNotLetASentMessageTakeAnOlderStepWithTheSameText() {
        let cid = "cas-ios-failed-before-sent"
        func pending(_ id: String, _ text: String, sequence: Int64, state: SendDeliveryState) -> PendingMessageRecord {
            let step = makeUserStep(cascadeId: cid, stepIndex: 200, text: text, clientMessageId: id)
            return PendingMessageRecord(
                identity: MessageIdentity(clientMessageId: id, cascadeId: cid, createdAtMs: 1_000, sendSequence: sequence, localDisplayId: id),
                baselineMaxStepIndex: 199,
                preExistingUserStepIndices: [],
                normalizedPrompt: text,
                attachmentSignature: AttachmentMatchSignature.fromStep(step),
                isBrandNewSession: false,
                deliveryState: state,
                step: step,
                expiresAt: Date().addingTimeInterval(90)
            )
        }

        let result = MessageEchoReconciler.reconcile(
            cascadeId: cid,
            confirmedServerSteps: [
                makeUserStep(cascadeId: cid, stepIndex: 190, text: "ok"),
                makeAssistantStep(cascadeId: cid, stepIndex: 191, text: "Done"),
                makeUserStep(cascadeId: cid, stepIndex: 198, text: "ok")
            ],
            pendingMessages: [
                pending("msg-failed", "Fix the sign-in page", sequence: 1, state: .failed),
                pending("msg-sent", "ok", sequence: 2, state: .sending)
            ],
            confirmedMappings: [:],
            source: .streamDelta
        )

        XCTAssertEqual(result.confirmedMappings["msg-sent"]?.serverStepIndex, 198)
        XCTAssertEqual(result.remainingPending.map(\.clientMessageId), ["msg-failed"])
    }

    func testPromptCompatibleRejectsShortMidWordSubstringsWhileAllowingExactAndStandaloneTokens() {
        XCTAssertTrue(MessageEchoReconciler.promptCompatible(normalizedOptimistic: "好", remoteInput: "好"))
        XCTAssertTrue(MessageEchoReconciler.promptCompatible(normalizedOptimistic: "好", remoteInput: "@App.swift 好"))
        XCTAssertFalse(MessageEchoReconciler.promptCompatible(normalizedOptimistic: "好", remoteInput: "好的，继续"))
        XCTAssertFalse(MessageEchoReconciler.promptCompatible(normalizedOptimistic: "好", remoteInput: "帮我修好这个"))
        XCTAssertTrue(MessageEchoReconciler.promptCompatible(normalizedOptimistic: "ok", remoteInput: "ok"))
        XCTAssertTrue(MessageEchoReconciler.promptCompatible(normalizedOptimistic: "ok", remoteInput: "@App.swift ok"))
        XCTAssertFalse(MessageEchoReconciler.promptCompatible(normalizedOptimistic: "ok", remoteInput: "look at token"))
        XCTAssertTrue(MessageEchoReconciler.promptCompatible(normalizedOptimistic: "explain reconciler", remoteInput: "@App.swift explain reconciler please"))
    }
}

private struct SeededRandom {
    private var state: UInt64
    init(seed: UInt64) { self.state = seed == 0 ? 1 : seed }
    mutating func next() -> UInt64 {
        state = state &* 6364136223846793005 &+ 1442695040888963407
        return state
    }
}
