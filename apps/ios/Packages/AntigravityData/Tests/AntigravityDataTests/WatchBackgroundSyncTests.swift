import Foundation
import Testing
@testable import AntigravityData

/// What the Watch gets from an iPhone that is in the background, offline, or refused by the server.
@MainActor
@Suite("Watch conversation loading")
struct WatchDetailLoadingTests {
    @Test("Opening a conversation loads its messages wherever the iPhone app is", arguments: [false, true])
    func loadsMessages(phoneInBackground: Bool) async throws {
        let fixture = await WatchSyncFixture(
            steps: WatchSyncFixture.turns(6), preview: "one line", phoneInBackground: phoneInBackground
        )

        let reply = await fixture.store.watchDetail(for: fixture.cascadeId)

        #expect(reply.failure == nil)
        let detail = try #require(reply.detail)
        #expect(detail.hasHydratedDetails)
        #expect(detail.recentMessages.map(\.text) == ["Q0", "A1", "Q2", "A3", "Q4", "A5"])
        #expect(detail.historyWindow == WatchHistoryWindow(startStepIndex: 0, endStepIndexExclusive: 6))
        #expect(await fixture.engine.tailReads == 1)
    }

    @Test("A failed load is reported, not shown as an empty conversation", arguments: [nil, "one line"])
    func reportsFailure(preview: String?) async throws {
        let fixture = await WatchSyncFixture(steps: WatchSyncFixture.turns(6), preview: preview)
        await fixture.engine.failReads(with: .httpError(statusCode: 504, body: "timeout"))

        let reply = await fixture.store.watchDetail(for: fixture.cascadeId)

        #expect(reply.failure == .temporary)
        #expect(reply.detail?.hasHydratedDetails == false)
    }

    @Test("An expired sign-in is named, so the Watch does not retry it")
    func reportsSignIn() async {
        let fixture = await WatchSyncFixture(steps: WatchSyncFixture.turns(6))
        await fixture.engine.failReads(with: .unauthorized("expired"))

        let reply = await fixture.store.watchDetail(for: fixture.cascadeId)

        #expect(reply.failure == .signInRequired)
        #expect(WatchDetailFailure.signInRequired.allowsAutomaticRetry == false)
        #expect(WatchDetailFailure.temporary.allowsAutomaticRetry)
    }

    @Test("No network on the iPhone is reported without a request")
    func reportsPhoneOffline() async {
        let fixture = await WatchSyncFixture(steps: WatchSyncFixture.turns(6))
        fixture.store.isDeviceNetworkReachable = false

        let reply = await fixture.store.watchDetail(for: fixture.cascadeId)

        #expect(reply.failure == .phoneOffline)
        #expect(await fixture.engine.tailReads == 0)
    }

    @Test("A list row that only has a preview line still asks for its messages")
    func previewIsNotHydrated() async throws {
        let fixture = await WatchSyncFixture(steps: WatchSyncFixture.turns(6), preview: "one line")

        let row = try #require(WatchCompanionProjector.project(from: fixture.store).sessions.first)

        #expect(row.recentMessages.map(\.text) == ["one line"])
        #expect(row.hasHydratedDetails == false)
    }
}

@MainActor
@Suite("Watch earlier messages")
struct WatchEarlierHistoryTests {
    @Test("Earlier messages arrive ten at a time until the first one")
    func pagesToTheStart() async throws {
        let fixture = await WatchSyncFixture(steps: WatchSyncFixture.turns(45), phoneInBackground: true)
        let latest = try #require(await fixture.store.watchDetail(for: fixture.cascadeId).detail)
        #expect(latest.recentMessages.map(\.text) == (35..<45).map { $0 % 2 == 0 ? "Q\($0)" : "A\($0)" })

        var transcript = WatchTranscript().applyingLatest(latest)
        var pages = 0
        while let cursor = transcript.earlierCursor, pages < 10 {
            let reply = await fixture.store.watchEarlierHistory(for: fixture.cascadeId, beforeStepIndex: cursor)
            #expect(reply.failure == nil)
            let page = try #require(reply.detail)
            #expect(page.recentMessages.count <= 10)
            transcript = transcript.applyingEarlier(page, requestedBefore: cursor)
            pages += 1
        }

        #expect(transcript.messages.count == 45)
        #expect(transcript.messages.first?.text == "Q0")
        #expect(transcript.messages.compactMap(\.stepIndex) == Array(0..<45))
        #expect(transcript.earlierCursor == nil)
    }

    @Test("Long runs of tool steps are crossed in one request, within a limit")
    func crossesToolSteps() async throws {
        let fixture = await WatchSyncFixture(steps: WatchSyncFixture.turns(6, every: 40))

        let reply = await fixture.store.watchEarlierHistory(for: fixture.cascadeId, beforeStepIndex: 240)

        let page = try #require(reply.detail)
        #expect(page.recentMessages.map(\.text) == ["Q4", "A5"])
        #expect(page.historyWindow?.startStepIndex == 140)
        #expect(await fixture.engine.earlierReads.count == 5)
    }

    @Test("A tail with only tool steps is searched back to the last message")
    func findsMessageBehindToolSteps() async throws {
        let fixture = await WatchSyncFixture(steps: WatchSyncFixture.turns(2, every: 40))

        let detail = try #require(await fixture.store.watchDetail(for: fixture.cascadeId).detail)

        #expect(detail.recentMessages.map(\.text) == ["Q0", "A1"])
        #expect(detail.historyWindow == WatchHistoryWindow(startStepIndex: 0, endStepIndexExclusive: 80))
    }

    @Test("A refresh carries the open conversation once, then only when it changes")
    func refreshSendsChangesOnly() async throws {
        let fixture = await WatchSyncFixture(steps: WatchSyncFixture.turns(12), loadsStepsOnPhone: true)
        let store = fixture.store
        let first = try #require(store.refreshedWatchDetail(for: fixture.cascadeId, knownStamp: nil, snapshotBytes: 40_000))
        #expect(first.detail.recentMessages.count == 10)
        #expect(store.refreshedWatchDetail(for: fixture.cascadeId, knownStamp: first.stamp, snapshotBytes: 40_000) == nil)

        store.stepsByCascadeId[fixture.cascadeId] = WatchSyncFixture.turns(13)(fixture.cascadeId)

        let second = try #require(store.refreshedWatchDetail(for: fixture.cascadeId, knownStamp: first.stamp, snapshotBytes: 40_000))
        #expect(second.detail.recentMessages.last?.text == "Q12")
        #expect(store.refreshedWatchDetail(for: nil, knownStamp: nil, snapshotBytes: 0) == nil)
    }

    @Test("Paging back does not change what the iPhone has open")
    func leavesPhoneTimelineAlone() async throws {
        let fixture = await WatchSyncFixture(steps: WatchSyncFixture.turns(45))
        _ = await fixture.store.watchDetail(for: fixture.cascadeId)
        let before = fixture.store.stepsByCascadeId[fixture.cascadeId]?.map(\.stepIndex)

        _ = await fixture.store.watchEarlierHistory(for: fixture.cascadeId, beforeStepIndex: 25)

        #expect(fixture.store.stepsByCascadeId[fixture.cascadeId]?.map(\.stepIndex) == before)
    }

    @Test("A page cut short on the way skips no messages")
    func shrunkPageLeavesNoHole() async throws {
        let fixture = await WatchSyncFixture(steps: WatchSyncFixture.turns(30, every: 2))
        await fixture.engine.shrinkEarlierPages(to: 7)

        var seen: [Int] = []
        var cursor = 60
        while cursor > 0 {
            let detail = try #require(
                await fixture.store.watchEarlierHistory(for: fixture.cascadeId, beforeStepIndex: cursor).detail
            )
            seen = detail.recentMessages.compactMap(\.stepIndex) + seen
            cursor = try #require(detail.historyWindow?.startStepIndex)
        }

        #expect(seen == Array(stride(from: 0, to: 60, by: 2)))
    }

    @Test("A refresh that has no room for the changes leaves the open conversation as it is")
    func refreshNeverDropsChanges() async throws {
        let long = String(repeating: "word ", count: 160)
        let fixture = await WatchSyncFixture(
            steps: { cascadeId in
                (0..<10).map {
                    CascadeStep(cascadeId: cascadeId, stepIndex: $0, type: .plannerResponse, status: .done,
                                plannerResponse: PlannerResponsePayload(response: long))
                }
            },
            loadsStepsOnPhone: true
        )
        let whole = try #require(fixture.store.refreshedWatchDetail(for: fixture.cascadeId, knownStamp: nil, snapshotBytes: 0))
        #expect(whole.detail.recentMessages.count == 10)

        let full = WatchConnectivityCodec.maxRefreshReplyBytes
        #expect(fixture.store.refreshedWatchDetail(for: fixture.cascadeId, knownStamp: nil, snapshotBytes: full - 200) == nil)
    }

    @Test("A failed page is reported and keeps the place to retry from")
    func reportsFailedPage() async {
        let fixture = await WatchSyncFixture(steps: WatchSyncFixture.turns(45))
        await fixture.engine.failReads(with: .httpError(statusCode: 504, body: "timeout"))

        let reply = await fixture.store.watchEarlierHistory(for: fixture.cascadeId, beforeStepIndex: 25)

        #expect(reply.failure == .temporary)
        #expect(reply.detail == nil)
    }

    @Test("Earlier history uses the background-safe Watch loader and looks up unlisted conversations on cold wake")
    func usesBackgroundWatchLoaderAndRecoversMissingSummary() async throws {
        let fixture = await WatchSyncFixture(steps: WatchSyncFixture.turns(45), phoneInBackground: true)
        fixture.store.summaries = []

        let reply = await fixture.store.watchEarlierHistory(for: fixture.cascadeId, beforeStepIndex: 25)

        #expect(reply.failure == nil)
        let page = try #require(reply.detail)
        #expect(page.recentMessages.compactMap(\.stepIndex) == Array(15..<25))
        #expect(await fixture.engine.watchEarlierReads.isEmpty == false)
    }
}

@MainActor
@Suite("Watch approval after a lost reply")
struct WatchApprovalSettlementTests {
    private func press(_ fixture: WatchSyncFixture, allow: Bool = true) async -> WatchApprovalOutcome {
        await fixture.store.resolveApprovalFromWatch(
            fixture.cascadeId, requestId: fixture.requestId(), allow: allow,
            decision: allow ? .allowWithFaceID : .reject, settleDelay: .zero
        )
    }

    @Test("A press that did not land can be pressed again", arguments: [false, true])
    func retriesAfterLostWrite(phoneInBackground: Bool) async {
        let fixture = await WatchSyncFixture(
            steps: WatchSyncFixture.waitingCommand(), status: .waiting,
            loadsStepsOnPhone: true, phoneInBackground: phoneInBackground
        )
        await fixture.engine.failNextApprovalWrite(landing: false)

        #expect(await press(fixture) == .notSent)
        #expect(await fixture.engine.approvalWrites == 1)
        #expect(await press(fixture) == .resolved)
        #expect(await fixture.engine.approvalWrites == 2)
    }

    @Test("A press that did land is never sent twice", arguments: [false, true])
    func neverRepeatsLandedWrite(phoneInBackground: Bool) async {
        let fixture = await WatchSyncFixture(
            steps: WatchSyncFixture.waitingCommand(), status: .waiting,
            loadsStepsOnPhone: true, phoneInBackground: phoneInBackground
        )
        await fixture.engine.failNextApprovalWrite(landing: true)

        #expect(await press(fixture) == .alreadySettled)
        #expect(await press(fixture) != .resolved)
        #expect(await fixture.engine.approvalWrites == 1)
    }

    @Test("While the result cannot be read, nothing is sent and the Watch says so")
    func staysUnconfirmedWhileUnreadable() async {
        let fixture = await WatchSyncFixture(
            steps: WatchSyncFixture.waitingCommand(), status: .waiting,
            loadsStepsOnPhone: true, phoneInBackground: true
        )
        await fixture.engine.failNextApprovalWrite(landing: false)
        await fixture.engine.failReads(with: .httpError(statusCode: 504, body: "timeout"))

        #expect(await press(fixture) == .unconfirmed)
        #expect(await press(fixture) == .unconfirmed)
        #expect(await fixture.engine.approvalWrites == 1)
    }

    @Test("An answer to a new request is sent even when an older one has just been settled")
    func olderCheckDoesNotSwallowNewRequest() async throws {
        let fixture = await WatchSyncFixture(
            steps: WatchSyncFixture.waitingCommand(), status: .waiting, loadsStepsOnPhone: true
        )
        await fixture.engine.failNextApprovalWrite(landing: true)
        await fixture.engine.failReads(with: .httpError(statusCode: 504, body: "timeout"))
        #expect(await press(fixture) == .unconfirmed)

        await fixture.engine.failReads(with: nil)
        let next = try #require(WatchSyncFixture.waitingCommand(at: 5)(fixture.cascadeId).first)
        await fixture.engine.append(next)
        fixture.store.stepsByCascadeId[fixture.cascadeId]?.append(next)

        let outcome = await fixture.store.resolveApprovalFromWatch(
            fixture.cascadeId, requestId: fixture.requestId(WatchSyncFixture.waitingCommand(at: 5)), allow: true,
            decision: .allowWithFaceID, settleDelay: .zero
        )
        #expect(outcome == .resolved)
        #expect(await fixture.engine.approvalWrites == 2)
    }

    @Test("A second press never reaches another command that took the same step", arguments: [false, true])
    func neverAnswersReplacedRequest(allow: Bool) async throws {
        let fixture = await WatchSyncFixture(
            steps: WatchSyncFixture.waitingCommand(), status: .waiting, loadsStepsOnPhone: true
        )
        await fixture.engine.failNextApprovalWrite(landing: false)
        await fixture.engine.failReads(with: .httpError(statusCode: 504, body: "timeout"))
        #expect(await press(fixture, allow: allow) == .unconfirmed)

        let other = try #require(WatchSyncFixture.waitingCommand(at: 3, "rm -rf build")(fixture.cascadeId).first)
        await fixture.engine.replaceStep(with: other)
        await fixture.engine.failReads(with: nil)

        #expect(await press(fixture, allow: allow) == .alreadySettled)
        #expect(await press(fixture, allow: allow) == .notSent)
        #expect(await fixture.engine.approvalWrites == 1)
    }

    @Test("A press that does not name its request is not sent")
    func refusesUnnamedRequest() async {
        let fixture = await WatchSyncFixture(
            steps: WatchSyncFixture.waitingCommand(), status: .waiting, loadsStepsOnPhone: true
        )
        let outcome = await fixture.store.resolveApprovalFromWatch(
            fixture.cascadeId, requestId: nil, allow: true, decision: .allowWithFaceID, settleDelay: .zero
        )
        #expect(outcome == .notSent)
        #expect(await fixture.engine.approvalWrites == 0)
    }

    @Test("Proceed answers a plan and never runs a command that waits in its place")
    func proceedAnswersOnlyPlans() async {
        let plan = await WatchSyncFixture(steps: WatchSyncFixture.waitingPlan(), status: .waiting, loadsStepsOnPhone: true)
        #expect(await plan.store.proceedPlanFromWatch(plan.cascadeId, preferredStepIndex: 3, settleDelay: .zero) == .resolved)
        #expect(await plan.engine.approvalWrites == 1)

        let command = await WatchSyncFixture(
            steps: WatchSyncFixture.waitingCommand(), status: .waiting, loadsStepsOnPhone: true
        )
        #expect(await command.store.proceedPlanFromWatch(command.cascadeId, preferredStepIndex: 3, settleDelay: .zero) == .notSent)
        #expect(await command.engine.approvalWrites == 0)
    }

    @Test("An expired sign-in is named instead of checking forever")
    func namesExpiredSignIn() async {
        let fixture = await WatchSyncFixture(
            steps: WatchSyncFixture.waitingCommand(), status: .waiting, loadsStepsOnPhone: true
        )
        await fixture.engine.failNextApprovalWrite(landing: false)
        await fixture.engine.failReads(with: .unauthorized("expired"))

        #expect(await press(fixture).refusal == .signIn)
    }

    @Test("The Watch's own refresh settles it while the iPhone is in the background")
    func refreshSettles() async {
        let fixture = await WatchSyncFixture(
            steps: WatchSyncFixture.waitingCommand(), status: .waiting,
            loadsStepsOnPhone: true, phoneInBackground: true
        )
        await fixture.engine.failNextApprovalWrite(landing: true)
        await fixture.engine.failReads(with: .httpError(statusCode: 504, body: "timeout"))
        #expect(await press(fixture) == .unconfirmed)

        await fixture.engine.failReads(with: nil)
        await fixture.store.refreshForWatchSync(focusCascadeId: fixture.cascadeId)

        #expect(fixture.store.approvalNeedsCheck(fixture.cascadeId) == false)
        #expect(await fixture.engine.approvalWrites == 1)
    }
}

@MainActor
@Suite("Watch reply")
struct WatchReplyTests {
    private let chip = ComposerAttachmentChip(
        id: "f1", kind: .fileMention, label: "notes.md", targetUri: "file:///w/notes.md"
    )

    @Test("A Watch reply leaves the draft and attachments being written on the iPhone alone")
    func keepsPhoneDraft() async throws {
        let fixture = await WatchSyncFixture(steps: WatchSyncFixture.turns(4), loadsStepsOnPhone: true)
        fixture.store.selectCascade(fixture.cascadeId)
        fixture.store.composerDraftText = "half-typed on iPhone"
        fixture.store.composerAttachments = [chip]

        let accepted = fixture.store.sendReplyFromWatch("reply from watch", to: fixture.cascadeId, messageId: "cmd-1")

        #expect(accepted)
        let sent = await fixture.waitUntilSent()
        #expect(sent.map(\.text) == ["reply from watch"])
        #expect(sent.first?.attachmentCount == 0)
        #expect(sent.first?.clientMessageId == "watch-cmd-1")
        #expect(fixture.store.composerDraftText == "half-typed on iPhone")
        #expect(fixture.store.composerAttachments == [chip])
    }

    @Test("Replying to another conversation does not move the iPhone off the one that is open")
    func keepsPhoneScreen() async throws {
        let fixture = await WatchSyncFixture(steps: WatchSyncFixture.turns(4), loadsStepsOnPhone: true)
        var open = fixture.summary
        open.cascadeId = "open-on-phone"
        fixture.store.summaries.append(open)
        fixture.store.stepsByCascadeId["open-on-phone"] = WatchSyncFixture.turns(2)("open-on-phone")
        fixture.store.selectCascade("open-on-phone")
        fixture.store.composerDraftText = "half-typed on iPhone"
        fixture.store.composerAttachments = [chip]
        let route = fixture.store.activeRoute
        let scrollNonce = fixture.store.userScrollToBottomNonce

        #expect(fixture.store.sendReplyFromWatch("reply from watch", to: fixture.cascadeId, messageId: "cmd-2"))

        #expect(await fixture.waitUntilSent().map(\.cascadeId) == [fixture.cascadeId])
        #expect(fixture.store.activeCascadeId == "open-on-phone")
        #expect(fixture.store.activeRoute == route)
        #expect(fixture.store.userScrollToBottomNonce == scrollNonce)
        #expect(fixture.store.composerDraftText == "half-typed on iPhone")
        #expect(fixture.store.composerAttachments == [chip])
        #expect(fixture.store.stepsByCascadeId["open-on-phone"]?.count == 2)
    }

    @Test("A reply while the agent is working goes out now, not into a queue only an open iPhone empties")
    func sendsWhileRunning() async {
        let fixture = await WatchSyncFixture(
            steps: { cascadeId in
                WatchSyncFixture.turns(3)(cascadeId) + [
                    CascadeStep(cascadeId: cascadeId, stepIndex: 3, type: .generic, status: .inProgress, fallbackSummary: "tool"),
                ]
            },
            status: .inProgress, loadsStepsOnPhone: true, phoneInBackground: true
        )

        #expect(fixture.store.sendReplyFromWatch("use staging", to: fixture.cascadeId, messageId: "cmd-3"))

        let sent = await fixture.waitUntilSent()
        #expect(sent.map(\.text) == ["use staging"])
        #expect(sent.first?.strategy == .nextInvocation)
        #expect(fixture.store.queuedMessages.isEmpty)
    }

    @Test("The same Watch message delivered twice is sent once")
    func ignoresRepeat() async throws {
        let fixture = await WatchSyncFixture(steps: WatchSyncFixture.turns(4), loadsStepsOnPhone: true)

        #expect(fixture.store.sendReplyFromWatch("reply", to: fixture.cascadeId, messageId: "cmd-4"))
        #expect(fixture.store.sendReplyFromWatch("reply", to: fixture.cascadeId, messageId: "cmd-4"))

        _ = await fixture.waitUntilSent()
        try await Task.sleep(for: .milliseconds(200))
        #expect(await fixture.engine.sent.count == 1)
    }

    @Test("A reply to a new conversation still arrives after the server gives it its final id")
    func followsNewId() async {
        let fixture = await WatchSyncFixture(steps: WatchSyncFixture.turns(4), loadsStepsOnPhone: true)
        fixture.store.migratedCascadeIdByDraftId["cas-temporary"] = fixture.cascadeId

        #expect(fixture.store.sendReplyFromWatch("reply", to: "cas-temporary", messageId: "cmd-7"))

        #expect(await fixture.waitUntilSent().map(\.cascadeId) == [fixture.cascadeId])
    }

    @Test("A task started on the Watch leaves the iPhone draft, attachments and screen alone")
    func newTaskKeepsPhoneComposer() async {
        let fixture = await WatchSyncFixture(steps: WatchSyncFixture.turns(4), loadsStepsOnPhone: true)
        fixture.store.selectCascade(fixture.cascadeId)
        fixture.store.composerDraftText = "half-typed on iPhone"
        fixture.store.composerAttachments = [chip]

        let taskId = fixture.store.createTaskFromWatch("check the logs", title: "Check the logs")

        #expect(taskId != fixture.cascadeId)
        let sent = await fixture.waitUntilSent()
        #expect(sent.map(\.text) == ["check the logs"])
        #expect(sent.first?.attachmentCount == 0)
        #expect(fixture.store.activeCascadeId == fixture.cascadeId)
        #expect(fixture.store.composerDraftText == "half-typed on iPhone")
        #expect(fixture.store.composerAttachments == [chip])
    }

    @Test("A task started on the Watch keeps a new conversation that is being written on the iPhone")
    func newTaskKeepsUnsentConversation() async {
        let fixture = await WatchSyncFixture(steps: WatchSyncFixture.turns(4), loadsStepsOnPhone: true)
        let unsent = fixture.store.createConversationInProject("w", title: "New")
        fixture.store.composerDraftText = "half-typed on iPhone"

        #expect(fixture.store.createTaskFromWatch("check the logs", title: "Check the logs") != nil)

        #expect(fixture.store.activeCascadeId == unsent)
        #expect(fixture.store.summaries.contains { $0.cascadeId == unsent })
        #expect(fixture.store.composerDraftText == "half-typed on iPhone")
    }

    @Test("A task started on the Watch keeps a queued message that is being edited on the iPhone")
    func newTaskKeepsQueuedEdit() async {
        let fixture = await WatchSyncFixture(steps: WatchSyncFixture.turns(4), loadsStepsOnPhone: true)
        fixture.store.selectCascade(fixture.cascadeId)
        fixture.store.editingQueuedMessageId = "queued-1"
        fixture.store.preEditQueuedComposerDraft = ComposerDraft.plain("draft before the edit")
        fixture.store.composerDraftText = "edited text"
        fixture.store.activeArtifacts = [
            ArtifactSnapshot(artifactPath: "/brain/plan.md", title: "Plan", summary: "", kind: .implementationPlan, content: "x")
        ]

        #expect(fixture.store.createTaskFromWatch("check the logs", title: "Check the logs") != nil)

        #expect(fixture.store.editingQueuedMessageId == "queued-1")
        #expect(fixture.store.preEditQueuedComposerDraft == ComposerDraft.plain("draft before the edit"))
        #expect(fixture.store.composerDraftText == "edited text")
        #expect(fixture.store.activeArtifacts.count == 1)
    }

    @Test("An iPhone screen command is not run by a task started on the Watch")
    func newTaskRunsNoScreenCommand() async throws {
        let fixture = await WatchSyncFixture(steps: WatchSyncFixture.turns(4), loadsStepsOnPhone: true)
        let screenCommand = try #require(SlashCommandItem.allCommands.first { $0.executionKind == .clientAction })
        #expect(fixture.store.createTaskFromWatch(screenCommand.command, title: "Command") == nil)
        #expect(fixture.store.summaries.count == 1)
    }

    @Test("A reply that fails later shows its error only in its own conversation")
    func failureStaysInItsConversation() async {
        let fixture = await WatchSyncFixture(steps: WatchSyncFixture.turns(4), loadsStepsOnPhone: true)
        var open = fixture.summary
        open.cascadeId = "open-on-phone"
        fixture.store.summaries.append(open)
        fixture.store.stepsByCascadeId["open-on-phone"] = WatchSyncFixture.turns(2)("open-on-phone")
        fixture.store.selectCascade("open-on-phone")
        fixture.store.stepLoadErrorText = nil
        await fixture.engine.failSends(with: .httpError(statusCode: 400, body: "rejected"))

        #expect(fixture.store.sendReplyFromWatch("reply", to: fixture.cascadeId, messageId: "cmd-8"))
        for _ in 0..<100 where fixture.store.lastFailedSendByCascadeId[fixture.cascadeId] == nil {
            try? await Task.sleep(for: .milliseconds(20))
        }

        #expect(fixture.store.lastFailedSendByCascadeId[fixture.cascadeId] != nil)
        #expect(fixture.store.stepLoadErrorText == nil)
    }

    @Test("A reply to another conversation does not stop updates of the one open on the iPhone", arguments: [false, true])
    func openConversationKeepsUpdating(startsTask: Bool) async {
        let fixture = await WatchSyncFixture(steps: WatchSyncFixture.turns(4), status: .inProgress, loadsStepsOnPhone: true)
        var open = fixture.summary
        open.cascadeId = "open-on-phone"
        fixture.store.summaries.append(open)
        fixture.store.stepsByCascadeId["open-on-phone"] = WatchSyncFixture.turns(2)("open-on-phone")
        fixture.store.selectCascade("open-on-phone")
        #expect(fixture.store.activeStepSyncCascadeId == "open-on-phone")

        if startsTask {
            #expect(fixture.store.createTaskFromWatch("check the logs", title: "Check the logs") != nil)
        } else {
            #expect(fixture.store.sendReplyFromWatch("reply", to: fixture.cascadeId, messageId: "cmd-11"))
        }
        _ = await fixture.waitUntilSent()
        try? await Task.sleep(for: .milliseconds(100))

        #expect(fixture.store.activeCascadeId == "open-on-phone")
        #expect(fixture.store.activeStepSyncCascadeId == "open-on-phone")
    }

    @Test("An approval in another conversation does not stop updates of the one open on the iPhone")
    func approvalKeepsOpenConversationUpdating() async {
        let fixture = await WatchSyncFixture(
            steps: WatchSyncFixture.waitingCommand(), status: .waiting, loadsStepsOnPhone: true
        )
        var open = fixture.summary
        open.cascadeId = "open-on-phone"
        open.status = .inProgress
        fixture.store.summaries.append(open)
        fixture.store.stepsByCascadeId["open-on-phone"] = WatchSyncFixture.turns(2)("open-on-phone")
        fixture.store.selectCascade("open-on-phone")
        #expect(fixture.store.activeStepSyncCascadeId == "open-on-phone")

        let outcome = await fixture.store.resolveApprovalFromWatch(
            fixture.cascadeId, requestId: fixture.requestId(), allow: true,
            decision: .allowWithFaceID, settleDelay: .zero
        )

        #expect(outcome == .resolved)
        #expect(fixture.store.activeStepSyncCascadeId == "open-on-phone")
    }

    @Test("A reply that arrives keeps the error shown in the conversation open on the iPhone")
    func replyKeepsOtherError() async {
        let fixture = await WatchSyncFixture(steps: WatchSyncFixture.turns(4), loadsStepsOnPhone: true)
        fixture.store.activeCascadeId = "open-on-phone"
        fixture.store.activeRoute = .cascadeChat("open-on-phone")
        fixture.store.stepLoadErrorText = "Not sent"

        #expect(fixture.store.sendReplyFromWatch("reply", to: fixture.cascadeId, messageId: "cmd-12"))
        await fixture.store.finishPendingSends()
        try? await Task.sleep(for: .milliseconds(100))

        #expect(await fixture.engine.sent.count == 1)
        #expect(fixture.store.stepLoadErrorText == "Not sent")
    }

    @Test("After a reply, opening the conversation still loads what came before it")
    func replyDoesNotPassForHistory() async throws {
        let fixture = await WatchSyncFixture(steps: WatchSyncFixture.turns(12))
        #expect(fixture.store.sendReplyFromWatch("use staging", to: fixture.cascadeId, messageId: "cmd-9"))

        let detail = try #require(await fixture.store.watchDetail(for: fixture.cascadeId).detail)

        #expect(detail.recentMessages.contains { $0.text == "A11" })
        #expect(detail.recentMessages.last?.text == "use staging")
    }

    @Test("A conversation the iPhone has not listed yet is looked up before a reply is refused")
    func looksUpUnlistedConversation() async {
        let fixture = await WatchSyncFixture(steps: WatchSyncFixture.turns(4), phoneInBackground: true)
        fixture.store.summaries = []

        await fixture.store.prepareReplyFromWatch(to: fixture.cascadeId)

        #expect(fixture.store.sendReplyFromWatch("reply", to: fixture.cascadeId, messageId: "cmd-10"))
    }

    @Test("A mid-turn Watch reply queued while the conversation is open on iPhone syncs back into Watch snapshots and detail")
    func midTurnOpenConversationQueuesAndSyncsBackToWatch() async throws {
        let fixture = await WatchSyncFixture(
            steps: { cascadeId in
                WatchSyncFixture.turns(3)(cascadeId) + [
                    CascadeStep(cascadeId: cascadeId, stepIndex: 3, type: .generic, status: .inProgress, fallbackSummary: "tool"),
                ]
            },
            status: .inProgress, loadsStepsOnPhone: true, phoneInBackground: false
        )
        fixture.store.selectCascade(fixture.cascadeId)
        fixture.store.appearancePreferences.queuedMessageDeliveryStrategy = .whenIdle

        var watchChangeCount = 0
        fixture.store.onWatchCompanionStateDidChange = { _ in
            watchChangeCount += 1
        }

        #expect(fixture.store.sendReplyFromWatch("太卡了吧", to: fixture.cascadeId, messageId: "cmd-open-1"))
        // Duplicate delivery with the same command id must not enqueue a second copy.
        #expect(fixture.store.sendReplyFromWatch("太卡了吧", to: fixture.cascadeId, messageId: "cmd-open-1"))

        let queued = fixture.store.queuedMessages.filter { $0.cascadeId == fixture.cascadeId }
        #expect(queued.count == 1)
        #expect(queued.first?.text == "太卡了吧")
        #expect(queued.first?.clientMessageId == "watch-cmd-open-1")
        #expect(watchChangeCount >= 1)

        // Both the Watch companion snapshot preview and full Watch detail must include the follow-up bubble.
        let snapshot = WatchCompanionProjector.project(from: fixture.store)
        let session = try #require(snapshot.sessions.first(where: { $0.cascadeId == fixture.cascadeId }))
        #expect(session.recentMessages.last?.text == "太卡了吧")
        #expect(session.recentMessages.last?.deliveryState == .queued)

        let detail = try #require(WatchCompanionProjector.projectSessionDetail(cascadeId: fixture.cascadeId, from: fixture.store))
        #expect(detail.recentMessages.last?.text == "太卡了吧")
        #expect(detail.recentMessages.last?.deliveryState == .queued)
    }

    @Test("Voice context hint surfaces recent Chinese user messages for Watch transcription")
    func voiceContextHintIncludesRecentChineseMessages() async {
        let fixture = await WatchSyncFixture(
            steps: { cascadeId in
                [
                    CascadeStep(cascadeId: cascadeId, stepIndex: 0, type: .userInput, status: .done, userInput: "现在输入有点卡顿，帮我看下原因"),
                    CascadeStep(cascadeId: cascadeId, stepIndex: 1, type: .userInput, status: .done, userInput: "帮我检查一下输入延迟"),
                ]
            },
            loadsStepsOnPhone: true
        )
        let hint = fixture.store.watchVoiceContextTextHint(for: fixture.cascadeId)
        #expect(hint?.contains("输入延迟") == true)
        #expect(VoiceLocaleResolver.inferLocaleTag(fromText: hint) == "zh-CN")
    }

    @Test("Nothing is accepted for a conversation the iPhone does not have")
    func rejectsUnknown() async {
        let fixture = await WatchSyncFixture(steps: WatchSyncFixture.turns(4))
        #expect(fixture.store.sendReplyFromWatch("reply", to: "missing", messageId: "cmd-5") == false)
        #expect(fixture.store.sendReplyFromWatch("  ", to: fixture.cascadeId, messageId: "cmd-6") == false)
    }
}
