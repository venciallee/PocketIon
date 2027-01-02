import Foundation
import Testing
@testable import AntigravityData

/// A message whose answer was lost: it may have reached the host, or not. Only finding it there settles that.
/// The shared Kotlin rules are covered by `UnconfirmedSendTest`.
@Suite("Unconfirmed messages")
@MainActor
struct UnconfirmedSendTests {
    private let cascadeId = "22222222-3333-4444-5555-666666666666"
    private let projection = LocalProjectionStore(
        storageDirectory: FileManager.default.temporaryDirectory
            .appendingPathComponent("unconfirmed-send-\(UUID().uuidString)", isDirectory: true)
    )

    private func makeStore() -> AntigravitySessionStore {
        let store = AntigravitySessionStore.makeLiveStore(
            projectionStore: projection,
            secretStore: InMemorySecretStore(),
            preferencesStore: InMemoryPreferencesStore(),
            kmpEngine: nil
        )
        store.hasPairedBackend = true
        store.isDeviceNetworkReachable = false
        store.activeCascadeId = cascadeId
        return store
    }

    private func work(_ index: Int) -> CascadeStep {
        CascadeStep(
            cascadeId: cascadeId,
            stepIndex: index,
            type: .plannerResponse,
            status: .done,
            createdAt: Date(timeIntervalSince1970: 1_700_000_000 + Double(index)),
            plannerResponse: PlannerResponsePayload(response: "Working on step \(index)")
        )
    }

    private func user(_ index: Int, _ text: String, id: String? = nil, media: [StepMediaAttachment] = []) -> CascadeStep {
        CascadeStep(
            cascadeId: cascadeId,
            stepIndex: index,
            type: .userInput,
            status: .done,
            createdAt: Date(timeIntervalSince1970: 1_700_000_000 + Double(index)),
            userInput: text,
            attachedMedia: media,
            clientMessageId: id
        )
    }

    private func unconfirmed(_ text: String, bubbleAt stepIndex: Int = 5, after baseline: Int = 4) -> PersistedFailedSendRecord {
        PersistedFailedSendRecord(
            cascadeId: cascadeId,
            stepIndex: stepIndex,
            message: text,
            errorMessage: "Request timed out",
            attemptCount: 0,
            failedAt: Date().addingTimeInterval(-60),
            clientMessageId: "msg-lost",
            deliveryStateCode: SendDeliveryState.unknownPendingReconciliation.rawValue,
            baselineMaxStepIndex: baseline
        )
    }

    /// The host had steps 0 to 4 when the message was sent.
    private func givenUnconfirmed(_ text: String = "Run the tests", known: ClosedRange<Int> = 0...4) async -> AntigravitySessionStore {
        await projection.saveProjectedSteps(known.map(work), for: cascadeId)
        await projection.saveFailedSend(unconfirmed(text))
        let store = makeStore()
        await store.hydratePersistedDeliveryState()
        return store
    }

    private func receive(_ steps: [CascadeStep], in store: AntigravitySessionStore) {
        store.applyKmpLiveChatUpdate(KmpLiveChatUpdate(
            cascadeId: cascadeId,
            steps: steps,
            totalLength: (steps.map(\.stepIndex).max() ?? -1) + 1,
            isSnapshotComplete: true
        ))
    }

    private func shownTexts(_ store: AntigravitySessionStore) -> [String] {
        (store.stepsByCascadeId[cascadeId] ?? []).compactMap(\.userInput).filter { !$0.isEmpty }
    }

    @Test("Progress on the host does not hide a message that may be lost")
    func progressIsNoAnswer() async {
        let store = await givenUnconfirmed()
        defer { store.suspendNetworkingForBackground() }

        receive((5...9).map(work), in: store)

        #expect(store.lastFailedSendByCascadeId[cascadeId]?.message == "Run the tests")
        #expect(shownTexts(store) == ["Run the tests"])
    }

    @Test("Progress saved before a restart does not hide it either")
    func progressOnDiskIsNoAnswer() async {
        let store = await givenUnconfirmed(known: 0...9)
        defer { store.suspendNetworkingForBackground() }

        #expect(store.lastFailedSendByCascadeId[cascadeId]?.message == "Run the tests")
        #expect(await projection.loadFailedSends().count == 1)
    }

    @Test("Newer steps that skip the place of the message are no answer")
    func skippedStepsAreNoAnswer() async {
        let store = await givenUnconfirmed()
        defer { store.suspendNetworkingForBackground() }

        receive((60...80).map(work), in: store)

        #expect(store.hasFailedSend(for: cascadeId))
        #expect(shownTexts(store) == ["Run the tests"])
    }

    @Test("The message showing up in the conversation settles it")
    func messageSettlesIt() async {
        let store = await givenUnconfirmed()
        defer { store.suspendNetworkingForBackground() }

        receive([work(5), user(6, "Run the tests"), work(7)], in: store)

        #expect(!store.hasFailedSend(for: cascadeId))
        #expect(shownTexts(store) == ["Run the tests"])
    }

    @Test("A message sent behind another failed one is found although its bubble was one place later")
    func messageBehindAnotherFailureSettles() async {
        await projection.saveProjectedSteps((Array(0...4) + [8, 9]).map(work), for: cascadeId)
        await projection.saveFailedSend(unconfirmed("Run the tests", bubbleAt: 6))
        let store = makeStore()
        defer { store.suspendNetworkingForBackground() }
        await store.hydratePersistedDeliveryState()

        #expect(store.hasFailedSend(for: cascadeId))
        let known = store.confirmedServerSteps(for: cascadeId)
        let failed = store.lastFailedSendByCascadeId[cascadeId]
        #expect(failed.map { store.isFailedMessage($0, in: cascadeId, amongHostSteps: known + [user(5, "Run the tests")]) } == true)

        receive([user(5, "Run the tests"), work(6), work(7)], in: store)

        #expect(!store.hasFailedSend(for: cascadeId))
        #expect(shownTexts(store) == ["Run the tests"])
    }

    @Test("The message showing up in an older page settles it")
    func olderPageSettlesIt() async {
        let store = await givenUnconfirmed()
        defer { store.suspendNetworkingForBackground() }
        receive((60...80).map(work), in: store)

        let page = (40...59).map { $0 == 45 ? user($0, "Run the tests") : work($0) }
        store.commitStepsWithSemantics(
            cascadeId: cascadeId,
            incoming: page,
            semantics: .earlierPage(approvedRange: StepInterval(startInclusive: 40, endExclusive: 60)),
            persistToDisk: false
        )

        #expect(!store.hasFailedSend(for: cascadeId))
        #expect(shownTexts(store) == ["Run the tests"])
    }

    @Test("After a restart, an earlier message with the same text is not mistaken for it")
    func earlierMessageIsNoAnswer() async {
        let sentBefore = Date().addingTimeInterval(-90)
        func recent(_ step: CascadeStep) -> CascadeStep {
            var copy = step
            copy.createdAt = sentBefore
            return copy
        }
        await projection.saveProjectedSteps((60...80).map { recent(work($0)) }, for: cascadeId)
        await projection.saveFailedSend(unconfirmed("Run the tests", bubbleAt: 81, after: 80))
        let store = makeStore()
        defer { store.suspendNetworkingForBackground() }
        await store.hydratePersistedDeliveryState()

        receive((0...80).map { recent($0 == 45 ? user($0, "Run the tests") : work($0)) }, in: store)

        #expect(store.hasFailedSend(for: cascadeId))
        #expect(shownTexts(store) == ["Run the tests", "Run the tests"])
    }

    @Test("Another message that contains the same words is not mistaken for it")
    func otherMessageIsNoAnswer() async {
        let store = await givenUnconfirmed("Continue")
        defer { store.suspendNetworkingForBackground() }

        receive([work(5), user(6, "Continue with the docs", id: "msg-later"), work(7)], in: store)

        #expect(store.lastFailedSendByCascadeId[cascadeId]?.message == "Continue")
        #expect(shownTexts(store).filter { $0 == "Continue" }.count == 1)
    }

    @Test("A kept failure does not make a finished conversation load again")
    func keptFailureCostsNothing() async {
        let store = await givenUnconfirmed(known: 0...9)
        defer { store.suspendNetworkingForBackground() }
        let updatedAt = Date(timeIntervalSince1970: 1_700_000_100)
        let summary = CascadeSummary(
            cascadeId: cascadeId,
            title: "Demo",
            projectSlug: "demo",
            workspaceUri: "file:///Users/dev/demo",
            branchName: "main",
            status: .done,
            stepCount: 10,
            currentStepIndex: 10,
            totalSteps: 10,
            updatedAt: updatedAt,
            statusSubtitle: "Idle"
        )
        store.stepCacheValidatedAtByCascadeId[cascadeId] = Date()
        store.syncedStepsMarkerByCascadeId[cascadeId] = (stepCount: 10, updatedAt: updatedAt)
        let shown = store.stepsByCascadeId[cascadeId] ?? []

        #expect(shownTexts(store) == ["Run the tests"])
        #expect(store.isIdleCachedTrajectoryFresh(cascadeId: cascadeId, cachedSteps: shown, summary: summary))

        var grown = summary
        grown.stepCount = 11
        #expect(
            !store.isIdleCachedTrajectoryFresh(cascadeId: cascadeId, cachedSteps: shown, summary: grown),
            "the bubble must not pass for the new step of the host"
        )
    }

    @Test("A brand-new conversation's first message (step 0) settles on hydration when host steps exist")
    func brandNewFirstMessageSettlesOnHydration() async {
        let firstMsg = PersistedFailedSendRecord(
            cascadeId: cascadeId,
            stepIndex: 0,
            message: "Apple Watch spinner is stuck",
            errorMessage: "Request timed out",
            attemptCount: 0,
            failedAt: Date().addingTimeInterval(-60),
            clientMessageId: "msg-first",
            deliveryStateCode: SendDeliveryState.unknownPendingReconciliation.rawValue,
            baselineMaxStepIndex: -1
        )
        await projection.saveProjectedSteps([user(0, "Apple Watch spinner is stuck"), work(1)], for: cascadeId)
        await projection.saveFailedSend(firstMsg)
        let store = makeStore()
        defer { store.suspendNetworkingForBackground() }

        await store.hydratePersistedDeliveryState()

        #expect(!store.hasFailedSend(for: cascadeId))
        #expect(await projection.loadFailedSends().isEmpty)
    }

    @Test("A brand-new conversation's first message (step 0) settles when earlier page loads step 0")
    func brandNewFirstMessageSettlesOnEarlierPage() async {
        let firstMsg = PersistedFailedSendRecord(
            cascadeId: cascadeId,
            stepIndex: 0,
            message: "Apple Watch spinner is stuck",
            errorMessage: "Request timed out",
            attemptCount: 0,
            failedAt: Date().addingTimeInterval(-60),
            clientMessageId: "msg-first",
            deliveryStateCode: SendDeliveryState.unknownPendingReconciliation.rawValue,
            baselineMaxStepIndex: -1
        )
        await projection.saveFailedSend(firstMsg)
        let store = makeStore()
        defer { store.suspendNetworkingForBackground() }
        await store.hydratePersistedDeliveryState()

        receive((40...79).map(work), in: store)
        #expect(store.hasFailedSend(for: cascadeId))

        let firstPage = [user(0, "Apple Watch spinner is stuck")] + (1...39).map(work)
        store.commitStepsWithSemantics(
            cascadeId: cascadeId,
            incoming: firstPage,
            semantics: .earlierPage(approvedRange: StepInterval(startInclusive: 0, endExclusive: 40)),
            persistToDisk: false
        )

        #expect(!store.hasFailedSend(for: cascadeId))
        #expect(shownTexts(store) == ["Apple Watch spinner is stuck"])
    }

    @Test("When KMP settles a tracked failed send, iOS removes the local failed bubble and error summary")
    func kmpSettlementCleansUpBubbleAndSummary() async {
        let store = await givenUnconfirmed()
        defer { store.suspendNetworkingForBackground() }
        store.summaries = [
            CascadeSummary(
                cascadeId: cascadeId,
                title: "Demo",
                projectSlug: "demo",
                workspaceUri: "file:///Users/dev/demo",
                branchName: "main",
                status: .error,
                stepCount: 80,
                currentStepIndex: 80,
                totalSteps: 80,
                updatedAt: Date(),
                statusSubtitle: AntigravitySessionStore.failedSendSubtitle(for: "Request timed out")
            )
        ]
        store.kmpTrackedFailedSendCascadeIds.insert(cascadeId)

        store.applyKmpChatDeliveryStateSnapshot(
            KmpChatDeliveryStateSnapshot(
                pendingOutboxCount: 0,
                failedSendsByCascadeId: [:],
                retryingByCascadeId: [:]
            )
        )

        #expect(!store.hasFailedSend(for: cascadeId))
        #expect(shownTexts(store).isEmpty)
        #expect(store.summaries.first?.status == .done)
    }

    @Test("Image-only failed send settles when host user step carries media")
    func imageOnlyFailedSendSettles() async {
        let photoChip = ComposerAttachmentChip(
            id: "chip-1",
            kind: .imageScreenshot,
            label: "photo.jpg",
            targetUri: "attachment://photo/chip-1/photo.jpg",
            mimeType: "image/jpeg"
        )
        let failed = PersistedFailedSendRecord(
            cascadeId: cascadeId,
            stepIndex: 0,
            message: "",
            attachments: [photoChip],
            errorMessage: "Request timed out",
            attemptCount: 0,
            failedAt: Date().addingTimeInterval(-60),
            clientMessageId: "msg-photo-only",
            deliveryStateCode: SendDeliveryState.unknownPendingReconciliation.rawValue,
            baselineMaxStepIndex: -1
        )
        let hostSteps = [
            user(
                0,
                "",
                media: [StepMediaAttachment(id: "srv-1", label: "uploaded_media_123.jpg", mimeType: "image/jpeg")]
            ),
            work(1),
        ]

        #expect(AntigravitySessionStore.isFailedSendResolvedByServerSteps(failed: failed, confirmedServerSteps: hostSteps))
    }

    @Test("First uncovered gap detects skipped step 0 when only tail slice is loaded")
    func firstUncoveredGapDetectsSkippedStepZero() {
        let tail = (40...79).map(work)
        let gap = AntigravitySessionStore.firstUncoveredGap(since: 0, in: tail, upTo: 80)
        #expect(gap == StepInterval(startInclusive: 0, endExclusive: 40))

        let full = (0...9).map(work)
        #expect(AntigravitySessionStore.firstUncoveredGap(since: 5, in: full, upTo: 10) == nil)
    }
}
