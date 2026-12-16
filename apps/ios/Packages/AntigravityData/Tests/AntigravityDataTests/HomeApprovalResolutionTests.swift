import XCTest
@testable import AntigravityData

@MainActor
final class HomeApprovalResolutionTests: XCTestCase {

    func testResolvesSingleApprovalAndDenialWithoutSwitchingActiveCascade() async {
        let store = AntigravitySessionStore.makeESDDVerificationStore()
        store.activeCascadeId = "cas-rate-limiter"

        guard let flakySummary = store.summaries.first(where: { $0.cascadeId == "cas-flaky-settlement" }) else {
            XCTFail("Expected cas-flaky-settlement in ESDD verification fixtures")
            return
        }
        XCTAssertFalse(store.isWaitingConversationQuestionOnly(flakySummary))
        XCTAssertNotNil(store.waitingApprovalPreview(for: flakySummary))

        let denied = await store.resolveWaitingApprovalForConversation("cas-flaky-settlement", allow: false)
        XCTAssertTrue(denied)
        XCTAssertEqual(store.activeCascadeId, "cas-rate-limiter")

        let updatedFlaky = store.summaries.first(where: { $0.cascadeId == "cas-flaky-settlement" })
        XCTAssertEqual(updatedFlaky?.status, .cancelled)
        XCTAssertNil(updatedFlaky?.pendingInteractionTitle)

        let approved = await store.resolveWaitingApprovalForConversation("cas-rate-limiter", allow: true)
        XCTAssertTrue(approved)

        let updatedRate = store.summaries.first(where: { $0.cascadeId == "cas-rate-limiter" })
        XCTAssertEqual(updatedRate?.status, .done)
        XCTAssertNil(updatedRate?.pendingInteractionTitle)
    }

    func testSkipsAskQuestionOnlyConversationOnDirectApprove() async {
        let store = AntigravitySessionStore.makeESDDVerificationStore()
        guard let auditSummary = store.summaries.first(where: { $0.cascadeId == "cas-audit-log-admin" }) else {
            XCTFail("Expected cas-audit-log-admin in ESDD verification fixtures")
            return
        }
        XCTAssertTrue(store.isWaitingConversationQuestionOnly(auditSummary))
        let resolved = await store.resolveWaitingApprovalForConversation("cas-audit-log-admin", allow: true)
        XCTAssertFalse(resolved)
    }

    func testRiskClassifierPrechecksSafeCommandsAndUnchecksHighRiskAndQuestions() async {
        let low = WatchApprovalRiskClassifier.classify(commandLine: "go test ./internal/... -run TestSettle")
        XCTAssertEqual(low.level, .low)

        let standard = WatchApprovalRiskClassifier.classify(commandLine: "vegeta attack -rate=2000/s -duration=30s")
        XCTAssertEqual(standard.level, .standard)

        let highMerge = WatchApprovalRiskClassifier.classify(commandLine: "gh pr merge 42 --squash --delete-branch")
        XCTAssertEqual(highMerge.level, .high)
        XCTAssertTrue(highMerge.reason.contains("Merges into main"))

        let store = AntigravitySessionStore.makeESDDVerificationStore()
        guard let rateSummary = store.summaries.first(where: { $0.cascadeId == "cas-rate-limiter" }),
              let auditSummary = store.summaries.first(where: { $0.cascadeId == "cas-audit-log-admin" }) else {
            XCTFail("Expected rate-limiter and audit-log-admin in ESDD fixtures")
            return
        }

        let riskySummary = CascadeSummary(
            cascadeId: "cas-risky-merge",
            title: "Ship rate limiter",
            projectSlug: "ledger-svc",
            workspaceUri: rateSummary.workspaceUri,
            branchName: "main",
            status: .waiting,
            stepCount: 10,
            currentStepIndex: 9,
            totalSteps: 10,
            updatedAt: rateSummary.updatedAt.addingTimeInterval(10),
            relativeTimeLabel: "now",
            statusSubtitle: "Waiting for approval",
            isPinned: false,
            isArchived: false,
            isUnread: true,
            modelLabel: rateSummary.modelLabel,
            pendingInteractionTitle: "Approve command"
        )
        store.summaries.append(riskySummary)
        store.stepsByCascadeId["cas-risky-merge"] = [
            CascadeStep(
                cascadeId: "cas-risky-merge",
                stepIndex: 9,
                type: .runCommand,
                status: .waiting,
                runCommand: RunCommandPayload(
                    commandId: "cmd-risky-merge",
                    commandLine: "gh pr merge 42 --squash --delete-branch",
                    proposedCommandLine: "gh pr merge 42 --squash --delete-branch",
                    cwd: "~/code/ledger-svc"
                ),
                requestedInteraction: RequestedInteraction(
                    kind: .runCommand,
                    runCommand: RunCommandInteractionSpec(
                        proposedCommandLine: "gh pr merge 42 --squash --delete-branch",
                        cwd: "~/code/ledger-svc",
                        isDaemon: false
                    ),
                    rawMemberKey: "runCommand"
                )
            )
        ]

        let items = store.buildBatchApprovalItems(for: [riskySummary, rateSummary, auditSummary])
        // Oldest-first ordering: auditSummary -> rateSummary -> riskySummary
        XCTAssertEqual(items.map(\.cascadeId), ["cas-audit-log-admin", "cas-rate-limiter", "cas-risky-merge"])

        let questionItem = items[0]
        XCTAssertTrue(questionItem.isQuestionOnly)
        XCTAssertFalse(questionItem.isPreselected)

        let normalItem = items[1]
        XCTAssertFalse(normalItem.isQuestionOnly)
        XCTAssertEqual(normalItem.riskLevel, .standard)
        XCTAssertNil(normalItem.riskReason)
        XCTAssertTrue(normalItem.isPreselected)

        let riskyItem = items[2]
        XCTAssertFalse(riskyItem.isQuestionOnly)
        XCTAssertEqual(riskyItem.riskLevel, .high)
        XCTAssertNotNil(riskyItem.riskReason)
        XCTAssertFalse(riskyItem.isPreselected)
    }

    func testBatchResolvePreservesActiveCascadeAndDetectsChangedCommand() async {
        let store = AntigravitySessionStore.makeESDDVerificationStore()
        store.activeCascadeId = "cas-dark-mode-cloud"

        guard let rateSummary = store.summaries.first(where: { $0.cascadeId == "cas-rate-limiter" }),
              let flakySummary = store.summaries.first(where: { $0.cascadeId == "cas-flaky-settlement" }),
              let auditSummary = store.summaries.first(where: { $0.cascadeId == "cas-audit-log-admin" }) else {
            XCTFail("Expected verification summaries")
            return
        }

        let items = store.buildBatchApprovalItems(for: [rateSummary, flakySummary, auditSummary])
        guard let rateItem = items.first(where: { $0.cascadeId == "cas-rate-limiter" }),
              let flakyItem = items.first(where: { $0.cascadeId == "cas-flaky-settlement" }),
              let auditItem = items.first(where: { $0.cascadeId == "cas-audit-log-admin" }) else {
            XCTFail("Missing expected batch items")
            return
        }

        let staleRateTarget = BatchApprovalTarget(
            cascadeId: rateItem.cascadeId,
            expectedStepIndex: rateItem.stepIndex,
            expectedCommandPreview: "superseded command preview"
        )

        var activeIdsObserved: [String] = []
        let outcomes = await store.resolveBatchApprovals(
            [flakyItem.toTarget(), staleRateTarget, auditItem.toTarget()]
        ) { _, _ in
            activeIdsObserved.append(store.activeCascadeId)
        }

        XCTAssertEqual(outcomes["cas-flaky-settlement"], .approved)
        XCTAssertEqual(outcomes["cas-rate-limiter"], .changed)
        XCTAssertEqual(outcomes["cas-audit-log-admin"], .skippedQuestion)

        // activeCascadeId must never switch during batch approval
        XCTAssertEqual(store.activeCascadeId, "cas-dark-mode-cloud")
        XCTAssertTrue(activeIdsObserved.allSatisfy { $0 == "cas-dark-mode-cloud" })

        // Changed item remains pending for user review
        let unchangedRate = store.summaries.first(where: { $0.cascadeId == "cas-rate-limiter" })
        XCTAssertNotNil(unchangedRate?.pendingInteractionTitle)
    }
}
