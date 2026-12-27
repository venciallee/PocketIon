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
        XCTAssertEqual(updatedRate?.status, .inProgress)
        XCTAssertNil(updatedRate?.pendingInteractionTitle)

        // What Home says of them now, in the app's language.
        XCTAssertEqual(CascadeSummary.note(in: updatedFlaky?.statusSubtitle ?? "", .zhHans), PocketIonWords.denied(.zhHans))
        XCTAssertEqual(CascadeSummary.work(in: updatedRate?.statusSubtitle ?? "", .zhHans), PocketIonWords.nowWorking(.zhHans))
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

    func testHomeRowRiskFlagMarksHighRiskOnlyAndExcludesQuestions() async {
        let store = AntigravitySessionStore.makeESDDVerificationStore()
        guard let rateSummary = store.summaries.first(where: { $0.cascadeId == "cas-rate-limiter" }),
              let auditSummary = store.summaries.first(where: { $0.cascadeId == "cas-audit-log-admin" }) else {
            XCTFail("Expected verification summaries")
            return
        }
        XCTAssertFalse(store.isWaitingApprovalHighRisk(for: rateSummary))
        XCTAssertFalse(store.isWaitingApprovalHighRisk(for: auditSummary))

        let riskySummary = CascadeSummary(
            cascadeId: "cas-home-risky-merge",
            title: "Ship rate limiter",
            projectSlug: "ledger-svc",
            workspaceUri: rateSummary.workspaceUri,
            branchName: "main",
            status: .waiting,
            stepCount: 10,
            currentStepIndex: 9,
            totalSteps: 10,
            updatedAt: rateSummary.updatedAt.addingTimeInterval(5),
            statusSubtitle: "Waiting for approval",
            isPinned: false,
            isArchived: false,
            isUnread: true,
            modelLabel: rateSummary.modelLabel,
            pendingInteractionTitle: "Merge PR #42 into main"
        )
        store.summaries.append(riskySummary)
        store.stepsByCascadeId["cas-home-risky-merge"] = [
            CascadeStep(
                cascadeId: "cas-home-risky-merge",
                stepIndex: 9,
                type: .runCommand,
                status: .waiting,
                runCommand: RunCommandPayload(
                    commandId: "cmd-home-risky",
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

        XCTAssertTrue(store.isWaitingApprovalHighRisk(for: riskySummary))
    }

    func testBatchResolveRunsUpToFourInParallelWithoutAutoRetry() async {
        let store = AntigravitySessionStore.makeESDDVerificationStore()
        var inFlight = 0
        var peakInFlight = 0
        var attemptsByCascade: [String: Int] = [:]

        store.batchApprovalItemHandlerForTesting = { target in
            inFlight += 1
            peakInFlight = max(peakInFlight, inFlight)
            let attempt = (attemptsByCascade[target.cascadeId] ?? 0) + 1
            attemptsByCascade[target.cascadeId] = attempt
            await Task.yield()
            await Task.yield()
            inFlight -= 1

            switch target.cascadeId {
            case "cas-timeout-fail":
                return .failed("504 Gateway Timeout")
            case "cas-forbidden-fail":
                return .failed("HTTP 403 forbidden")
            default:
                return .approved
            }
        }
        defer { store.batchApprovalItemHandlerForTesting = nil }

        let targets = [
            "cas-ok-1",
            "cas-ok-2",
            "cas-ok-3",
            "cas-ok-4",
            "cas-timeout-fail",
            "cas-forbidden-fail",
        ].map {
            BatchApprovalTarget(cascadeId: $0, expectedStepIndex: 1, expectedCommandPreview: "echo ok")
        }

        var resolvedOrder: [String] = []
        let outcomes = await store.resolveBatchApprovals(targets, maxConcurrency: 4) { cid, _ in
            resolvedOrder.append(cid)
        }

        XCTAssertLessThanOrEqual(peakInFlight, 4)
        XCTAssertGreaterThan(peakInFlight, 1, "Batch approvals should execute concurrently up to 4")
        XCTAssertEqual(resolvedOrder.count, targets.count)

        XCTAssertEqual(outcomes["cas-ok-1"], .approved)
        XCTAssertEqual(outcomes["cas-ok-4"], .approved)

        // Failed items must NOT auto-retry (surface Retry on the Home row instead)
        XCTAssertEqual(outcomes["cas-timeout-fail"], .failed("504 Gateway Timeout"))
        XCTAssertEqual(attemptsByCascade["cas-timeout-fail"], 1)

        XCTAssertEqual(outcomes["cas-forbidden-fail"], .failed("HTTP 403 forbidden"))
        XCTAssertEqual(attemptsByCascade["cas-forbidden-fail"], 1)

        XCTAssertEqual(
            AntigravitySessionStore.conciseBatchApprovalFailureReason("504 Gateway Timeout", computer: nil, .english),
            "Your computer didn’t answer"
        )
        XCTAssertEqual(
            AntigravitySessionStore.conciseBatchApprovalFailureReason("504 Gateway Timeout", computer: "MacBook Pro", .zhHans),
            "MacBook Pro 没有回应"
        )
        XCTAssertEqual(
            AntigravitySessionStore.conciseBatchApprovalFailureReason("HTTP 403 forbidden", computer: "MacBook Pro", .english),
            "MacBook Pro refused access"
        )
        XCTAssertEqual(
            AntigravitySessionStore.conciseBatchApprovalFailureReason("Could not approve", computer: "MacBook Pro", .english),
            "",
            "The row then says only that it failed"
        )
    }
}
