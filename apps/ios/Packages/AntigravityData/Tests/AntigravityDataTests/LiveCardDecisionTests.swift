import Foundation
import Testing
@testable import AntigravityData

/// What a live card shows between a tap on Allow, Deny or Stop and the computer's answer.
@Suite("Live card decisions")
struct LiveCardDecisionTests {
    private typealias CardState = AntigravityActivityAttributes.ContentState

    private let now = Date(timeIntervalSince1970: 1_750_000_000)

    private func waitingCard(
        cascadeId: String = "cas-a",
        stepIndex: Int? = 12,
        requestId: String? = "request-a",
        rows: [AntigravityActivityAttributes.AgentSummaryItem]? = nil
    ) -> CardState {
        CardState(
            statusRaw: CortexStepStatus.waiting.jsonName,
            currentStepIndex: 4,
            totalSteps: 7,
            activeToolAction: "Needs approval",
            pendingApprovalStepIndex: stepIndex,
            pendingApprovalRequestId: requestId,
            waitingTaskCount: 1,
            focusTitle: "Add rate limiter",
            focusCascadeId: cascadeId,
            topAgents: rows,
            hasPendingCommandApproval: true
        )
    }

    private func runningCard(cascadeId: String = "cas-a") -> CardState {
        CardState(
            statusRaw: CortexStepStatus.inProgress.jsonName,
            currentStepIndex: 4,
            totalSteps: 7,
            activeToolAction: "Running the tests",
            runningTaskCount: 1,
            focusCascadeId: cascadeId
        )
    }

    private func decision(
        _ action: AntigravityActivityAttributes.UserActionKind = .approve,
        stepIndex: Int? = 12,
        requestId: String? = "request-a"
    ) -> LiveCardDecision {
        LiveCardDecision(cascadeId: "cas-a", stepIndex: stepIndex, requestId: requestId, action: action)
    }

    @Test("The card says the answer is on its way and takes the buttons off", arguments: [
        (AntigravityActivityAttributes.UserActionKind.approve, "Allowing…", "正在允许…"),
        (.deny, "Denying…", "正在拒绝…"),
        (.stop, "Stopping…", "正在停止…")
    ])
    func sendingShowsProgressWithoutButtons(
        action: AntigravityActivityAttributes.UserActionKind,
        english: String,
        chinese: String
    ) {
        let card = decision(action).applied(to: waitingCard(), isChinese: false, now: now)

        #expect(card.processingAction == action)
        #expect(!card.canAnswerRequest)
        #expect(card.tapStatus(isChinese: false) == .sending(english))
        #expect(card.tapStatus(isChinese: true) == .sending(chinese))
        #expect(card.lockScreenDetailSubtitle(hostName: "Host", isChinese: false) == english)
    }

    @Test("A tap never shows as allowed before the computer confirmed it")
    func sendingIsNotShownAsAllowed() {
        let card = decision().applied(to: waitingCard(), isChinese: false, now: now)

        #expect(card.isJustAllowed != true)
        #expect(card.phase == .waitingApproval)
    }

    @Test("A rebuilt card keeps the progress text, also when the list already says running")
    func sendingSurvivesARebuild() {
        let card = decision().applied(to: runningCard(), isChinese: false, now: now)

        #expect(card.tapStatus(isChinese: false) == .sending("Allowing…"))
    }

    @Test("Another conversation, or a newer request, is left alone")
    func otherCardsAreUnchanged() {
        let other = waitingCard(cascadeId: "cas-b")
        let newerRequest = waitingCard(stepIndex: 15, requestId: "request-b")
        let newerStep = waitingCard(stepIndex: 15, requestId: nil)

        for shown in [decision(), decision().failed(at: now)] {
            #expect(shown.applied(to: other, isChinese: false, now: now) == other)
            #expect(shown.applied(to: newerRequest, isChinese: false, now: now) == newerRequest)
            #expect(shown.applied(to: newerStep, isChinese: false, now: now) == newerStep)
        }
    }

    @Test("A failure brings the buttons back and says what to do", arguments: [
        (AntigravityActivityAttributes.UserActionKind.approve, "Couldn’t approve · Open the app to retry", "无法批准 · 打开应用重试"),
        (.deny, "Couldn’t deny · Open the app to retry", "无法拒绝 · 打开应用重试")
    ])
    func failureRestoresTheButtons(
        action: AntigravityActivityAttributes.UserActionKind,
        english: String,
        chinese: String
    ) {
        let sending = decision(action).applied(to: waitingCard(), isChinese: false, now: now)
        let failed = decision(action).failed(at: now)

        let card = failed.applied(to: sending, isChinese: false, now: now)
        #expect(card.processingAction == nil)
        #expect(card.canAnswerRequest)
        #expect(card.tapStatus(isChinese: false) == .failed(english))
        #expect(card.tapStatusInsteadOfButtons(isChinese: false) == nil)
        #expect(failed.applied(to: sending, isChinese: true, now: now).tapStatus(isChinese: true) == .failed(chinese))
    }

    @Test("The failure text goes away after a minute, or once the request is gone")
    func failureTextExpires() {
        let failed = decision().failed(at: now)
        let later = now.addingTimeInterval(LiveCardDecision.failureVisibleInterval)

        #expect(failed.applied(to: waitingCard(), isChinese: false, now: later) == waitingCard())
        #expect(failed.applied(to: runningCard(), isChinese: false, now: now) == runningCard())
    }

    @Test("A failed answer never leaves the card at Allowing, also when the request is gone")
    func failureAlwaysEndsTheProgress() {
        let sending = decision().applied(to: runningCard(), isChinese: false, now: now)

        #expect(decision().failed(at: now).applied(to: sending, isChinese: false, now: now) == runningCard())
    }

    @Test("A failed stop shows on the running card")
    func failedStopShowsWhileRunning() {
        let card = decision(.stop).failed(at: now).applied(to: runningCard(), isChinese: false, now: now)

        #expect(card.tapStatus(isChinese: false) == .failed("Couldn’t stop · Open the app to retry"))
    }

    @Test("The row of the same conversation shows the same text")
    func groupedRowFollows() {
        let rows = ["cas-a", "cas-b"].map { id in
            AntigravityActivityAttributes.AgentSummaryItem(
                id: id,
                title: id,
                subtitle: "Host · needs approval",
                phase: .waitingApproval,
                trailingLabel: "Review"
            )
        }
        let waiting = waitingCard(rows: rows)
        let expected: [(LiveCardDecision?, String)] = [
            (nil, "Host · needs approval"),
            (decision(), "Allowing…"),
            (decision().confirmed(at: now), "Allowed"),
            (decision(.deny).confirmed(at: now), "Denied"),
            (decision().failed(at: now), "Couldn’t approve · Open the app to retry")
        ]

        for (tap, subtitle) in expected {
            let card = tap?.applied(to: waiting, isChinese: false, now: now) ?? waiting
            #expect(rows.map { card.rowSubtitle($0, isChinese: false) } == [subtitle, "Host · needs approval"])
        }
    }

    @Test("A request is recognized in the short and in the full version of its step")
    func sameRequestWithMoreDetails() {
        let short = requestId(folder: nil)
        let full = requestId(folder: "/Users/dev/ledger-svc")
        let tap = decision(requestId: short)
        let card = waitingCard(requestId: full)

        #expect(short != full)
        #expect(!tap.applied(to: card, isChinese: false, now: now).canAnswerRequest)
        #expect(!tap.confirmed(at: now).applied(to: card, isChinese: false, now: now).canAnswerRequest)
        #expect(tap.failed(at: now).applied(to: card, isChinese: false, now: now).tapStatus(isChinese: false) != nil)
        #expect(tap.blocksTap(stepIndex: 12, requestId: full))
    }

    @Test("Another command at the same step is another request")
    func anotherCommandAtTheSameStep() {
        let card = waitingCard(requestId: requestId(command: "rm -r build", folder: nil))
        let tap = decision(requestId: requestId(folder: nil))

        #expect(tap.applied(to: card, isChinese: false, now: now) == card)
    }

    @Test("Only a second tap on the same request is ignored")
    func onlyTheSameRequestIsBlocked() {
        #expect(decision().blocksTap(stepIndex: 12, requestId: "request-a"))
        #expect(!decision().blocksTap(stepIndex: 15, requestId: "request-b"))
        #expect(!decision().failed(at: now).blocksTap(stepIndex: 12, requestId: "request-a"))
        #expect(!decision().confirmed(at: now).blocksTap(stepIndex: 12, requestId: "request-a"))
    }

    private func requestId(command: String = "npm test", folder: String?) -> String {
        ApprovalRequestReference(step: CascadeStep(
            cascadeId: "cas-a", stepIndex: 12, type: .runCommand, status: .waiting,
            runCommand: RunCommandPayload(
                commandId: "c", commandLine: command, proposedCommandLine: command, cwd: folder ?? ""
            )
        )).encoded
    }

    @Test("The confirmed answer replaces the progress text")
    func confirmedAnswerClearsProgress() {
        let sending = decision().applied(to: waitingCard(), isChinese: false, now: now)
        let allowed = sending.applyingUserAction(.approve, isChinese: false, rpcSucceeded: true)
        let denied = sending.applyingUserAction(.deny, isChinese: false, rpcSucceeded: true)

        #expect(allowed.tapStatus(isChinese: false) == .confirmed("Allowed"))
        #expect(denied.tapStatus(isChinese: false) == .confirmed("Denied"))
        #expect(allowed.tapStatusInsteadOfButtons(isChinese: false) == .confirmed("Allowed"))
    }

    @Test("The lock screen and the watch also say that the computer took the answer", arguments: [
        (AntigravityActivityAttributes.UserActionKind.approve, "Allowed", "已允许"),
        (.deny, "Denied", "已拒绝"),
        (.stop, "Stopped", "已停止")
    ])
    func confirmedAnswerShowsOnTheLockScreen(
        action: AntigravityActivityAttributes.UserActionKind,
        english: String,
        chinese: String
    ) {
        let confirmed = decision(action).confirmed(at: now)

        #expect(confirmed.applied(to: runningCard(), isChinese: false, now: now)
            .lockScreenDetailSubtitle(hostName: "Host", isChinese: false) == english)
        #expect(confirmed.applied(to: runningCard(), isChinese: true, now: now)
            .lockScreenDetailSubtitle(hostName: "Host", isChinese: true) == chinese)
    }

    @Test("On the small card the word answers the tap, whatever the list says by now")
    func smallCardSaysAllowed() {
        for card in [waitingCard(), runningCard()] {
            let allowed = decision().confirmed(at: now).applied(to: card, isChinese: false, now: now)
            #expect(allowed.smallCardBadge(isChinese: false, isStale: false) == ("Allowed", true))
            #expect(allowed.smallCardBadge(isChinese: true, isStale: false) == ("已允许", true))
        }
        #expect(waitingCard().smallCardBadge(isChinese: false, isStale: false) == ("Needs you", false))
        #expect(waitingCard().smallCardBadge(isChinese: false, isStale: true) == ("Not live", false))
        #expect(waitingCard().smallCardBadge(isChinese: true, isStale: true) == ("未实时同步", false))
        #expect(runningCard().smallCardBadge(isChinese: false, isStale: false) == ("4/7", false))
        var syncing = runningCard()
        syncing.processingAction = .next
        #expect(syncing.smallCardBadge(isChinese: false, isStale: false) == ("Syncing", false))
        #expect(syncing.smallCardBadge(isChinese: true, isStale: false) == ("正在同步", false))
        let unread = CardState(
            statusRaw: AntigravityActivityAttributes.Phase.unread.rawValue,
            currentStepIndex: 0,
            totalSteps: 0,
            activeToolAction: "New reply",
            unreadCount: 1,
            processingAction: .next
        )
        #expect(unread.smallCardBadge(isChinese: false, isStale: true) == ("New reply", false))
        #expect(unread.tapStatus(isChinese: false) == nil)
        let sending = decision().applied(to: waitingCard(), isChinese: false, now: now)
        #expect(sending.smallCardBadge(isChinese: false, isStale: false) == ("Sending", false))
        var read = runningCard()
        read.isJustRead = true
        #expect(read.smallCardBadge(isChinese: false, isStale: false) == ("Read", true))
    }

    @Test("A refresh keeps the confirmed answer for four seconds", arguments: [
        (AntigravityActivityAttributes.UserActionKind.approve, "Allowed"),
        (.deny, "Denied"),
        (.stop, "Stopped")
    ])
    func confirmedAnswerSurvivesARefresh(action: AntigravityActivityAttributes.UserActionKind, label: String) {
        let confirmed = decision(action).confirmed(at: now)
        let refreshed = runningCard()

        #expect(!confirmed.isSending)
        #expect(confirmed.applied(to: refreshed, isChinese: false, now: now.addingTimeInterval(3.9))
            .tapStatus(isChinese: false) == .confirmed(label))
        #expect(confirmed.applied(to: refreshed, isChinese: false, now: now.addingTimeInterval(4)) == refreshed)
    }

    @Test("A new request in the same conversation is never shown as answered")
    func confirmedAnswerDoesNotCoverANewRequest() {
        let newRequest = waitingCard(stepIndex: nil, requestId: nil)

        #expect(decision().confirmed(at: now).applied(to: newRequest, isChinese: false, now: now) == newRequest)
    }

    @Test("A list that lags behind does not bring the answered buttons back", arguments: [
        AntigravityActivityAttributes.UserActionKind.approve, .deny
    ])
    func confirmedAnswerHoldsWhileTheListLags(action: AntigravityActivityAttributes.UserActionKind) {
        let card = decision(action).confirmed(at: now).applied(to: waitingCard(), isChinese: false, now: now)

        #expect(!card.canAnswerRequest)
    }

    @Test("Progress is an update the card must get")
    func progressIsNotSkippedAsUnchanged() {
        let card = waitingCard()

        #expect(!card.semanticBroadcastEquals(decision().applied(to: card, isChinese: false, now: now)))
    }

    @Test("A card saved by an older version still loads")
    func olderPayloadDecodes() throws {
        let data = try JSONEncoder().encode(waitingCard())
        let text = try #require(String(data: data, encoding: .utf8))

        #expect(!text.contains("processingAction"))
        #expect(try JSONDecoder().decode(CardState.self, from: data).processingAction == nil)
    }

    @Test("A card that is too large keeps its failure text")
    func trimmingKeepsTheFailureText() {
        let rows = (0..<3).map { index in
            AntigravityActivityAttributes.AgentSummaryItem(
                id: "cas-\(index)",
                title: String(repeating: "迁移账本", count: 40),
                subtitle: String(repeating: "正在执行", count: 40),
                phase: .running,
                trailingLabel: "1:00"
            )
        }
        let card = decision().failed(at: now).applied(to: waitingCard(rows: rows), isChinese: true, now: now)

        let trimmed = card.trimmedForActivityKitPayload(maxBytes: 900)

        #expect((trimmed.topAgents?.count ?? 0) < rows.count)
        #expect(trimmed.tapStatus(isChinese: true) == .failed("无法批准 · 打开应用重试"))
    }

    @Test("Read is shown briefly before the card moves on")
    func markReadPauses() {
        #expect(LiveQueueActivityPolicy.markReadNextCardDelay == 0.4)
        #expect(LiveQueueActivityPolicy.markReadLastItemEndDelay == 1.0)
    }
}
