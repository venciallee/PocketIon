import Observation
import os
import XCTest
@testable import AntigravityData

final class TurnChangesTests: XCTestCase {

    func testFormattingWordsForOneTwoTwentyOneAndThousandInEnglishAndChinese() {
        XCTAssertEqual(TurnChangesFormatting.formatFilesChanged(1, .english), "1 file changed")
        XCTAssertEqual(TurnChangesFormatting.formatFilesChanged(2, .english), "2 files changed")
        XCTAssertEqual(TurnChangesFormatting.formatFilesChanged(21, .english), "21 files changed")
        XCTAssertEqual(TurnChangesFormatting.formatFilesChanged(1_000, .english), "1,000 files changed")

        XCTAssertEqual(TurnChangesFormatting.formatFilesChanged(1, .zhHans), "已更改 1 个文件")
        XCTAssertEqual(TurnChangesFormatting.formatFilesChanged(2, .zhHans), "已更改 2 个文件")
        XCTAssertEqual(TurnChangesFormatting.formatFilesChanged(21, .zhHans), "已更改 21 个文件")
        XCTAssertEqual(TurnChangesFormatting.formatFilesChanged(1_000, .zhHans), "已更改 1,000 个文件")

        XCTAssertEqual(TurnChangesFormatting.formatAdditions(1_818), "+1,818")
        XCTAssertEqual(TurnChangesFormatting.formatDeletions(43), "\u{2212}43")
        XCTAssertEqual(
            TurnChangesFormatting.formatTurnReviewSubtitle(fileCount: 21, additions: 1_818, deletions: 43, language: .english),
            "21 files · +1,818 \u{2212}43"
        )
        XCTAssertEqual(
            TurnChangesFormatting.formatAccessibilityHeader(fileCount: 21, additions: 1_818, deletions: 43, language: .english),
            "21 files changed, 1,818 additions, 43 deletions"
        )
        XCTAssertEqual(
            TurnChangesFormatting.formatAccessibilityFileRow(
                fileName: "ratelimit.go",
                folder: "internal/middleware/",
                additions: 412,
                deletions: 9,
                hasLineCounts: true,
                language: .english
            ),
            "ratelimit.go, internal/middleware, 412 additions, 9 deletions"
        )
    }

    func testParseTurnChangesSummaryExcludesArtifactFilesAndPreservesStats() {
        let response: [String: JSONValue] = [
            "turnStartIndex": .int(4),
            "turnEndIndexExclusive": .int(10),
            "fileDiffs": .object([
                "file:///Users/dev/ledger-svc/internal/middleware/ratelimit.go": .object([
                    "additions": .int(412),
                    "deletions": .int(9),
                    "isArtifactFile": .bool(false)
                ]),
                "file:///Users/dev/.gemini/brain/cas-1/plan.md": .object([
                    "additions": .int(60),
                    "deletions": .int(12),
                    "isArtifactFile": .bool(true)
                ]),
                "file:///Users/dev/ledger-svc/router.go": .object([
                    "additions": .int(24),
                    "deletions": .int(8),
                    "isArtifactFile": .bool(false)
                ])
            ])
        ]

        let summary = AntigravityRPCClient.parseTurnChangesSummary(
            from: response,
            cascadeId: "cas-1",
            requestStepIndex: 4
        )
        XCTAssertEqual(summary.turnStartIndex, 4)
        XCTAssertEqual(summary.turnEndIndexExclusive, 10)
        XCTAssertEqual(summary.fileCount, 2)
        XCTAssertEqual(summary.totalAdditions, 436)
        XCTAssertEqual(summary.totalDeletions, 17)
        XCTAssertFalse(summary.files.contains { $0.fileName == "plan.md" })

        let artifactOnlyResponse: [String: JSONValue] = [
            "turnStartIndex": .int(2),
            "fileDiffs": .object([
                "file:///Users/dev/.gemini/brain/cas-1/walkthrough.md": .object([
                    "additions": .int(30),
                    "deletions": .int(0),
                    "isArtifactFile": .bool(true)
                ])
            ])
        ]
        let empty = AntigravityRPCClient.parseTurnChangesSummary(
            from: artifactOnlyResponse,
            cascadeId: "cas-1",
            requestStepIndex: 2
        )
        XCTAssertTrue(empty.isEmpty)
        XCTAssertEqual(empty.totalAdditions, 0)
    }

    func testAnchorResolverRespectsRunningStoppedReadOnlyAndEditGating() {
        let cid = "cas-turn-ios"
        let steps: [CascadeStep] = [
            CascadeStep(cascadeId: cid, stepIndex: 0, type: .userInput, status: .done, userInput: "Add limiter"),
            CascadeStep(
                cascadeId: cid,
                stepIndex: 1,
                type: .codeAction,
                status: .done,
                codeAction: CodeActionPayload(targetFileUri: "file:///workspace/ratelimit.go", description: "Add limiter", additions: 12, deletions: 3)
            ),
            CascadeStep(
                cascadeId: cid,
                stepIndex: 2,
                type: .plannerResponse,
                status: .done,
                plannerResponse: PlannerResponsePayload(response: "Done.")
            ),
            CascadeStep(cascadeId: cid, stepIndex: 3, type: .userInput, status: .done, userInput: "Read config"),
            CascadeStep(cascadeId: cid, stepIndex: 4, type: .viewFile, status: .done),
            CascadeStep(
                cascadeId: cid,
                stepIndex: 5,
                type: .plannerResponse,
                status: .done,
                plannerResponse: PlannerResponsePayload(response: "Looks good.")
            )
        ]

        let whileRunning = TurnChangesAnchorResolver.resolve(steps: steps, isConversationRunning: true)
        XCTAssertEqual(whileRunning.count, 1)
        XCTAssertEqual(whileRunning[0].anchorStepId, steps[2].id)
        XCTAssertEqual(whileRunning[0].queryStepIndex, 2)
        XCTAssertTrue(whileRunning[0].hasEditOrCommand)

        let whileIdle = TurnChangesAnchorResolver.resolve(steps: steps, isConversationRunning: false)
        XCTAssertEqual(whileIdle.count, 2)
        XCTAssertTrue(whileIdle[0].hasEditOrCommand)
        XCTAssertFalse(whileIdle[1].hasEditOrCommand)

        let readOnly = TurnChangesAnchorResolver.resolve(steps: steps, isConversationRunning: false, isReadOnly: true)
        XCTAssertTrue(readOnly.isEmpty)
    }

    @MainActor
    func testTurnChangesStoreNeverMutatesActiveTurnDiffs() {
        let store = AntigravitySessionStore(
            activeHost: RemoteHostInstance(
                instanceId: "test-host-turn-changes",
                hostname: "Dev Mac",
                channel: .cloudRelay,
                endpointURL: URL(string: "https://example.invalid/r/test-host-turn-changes")!,
                isOnline: true
            ),
            createInitialRPCClient: false
        )
        XCTAssertTrue(store.activeTurnDiffs.isEmpty)

        let summary = TurnChangesSummary(
            cascadeId: "cas-iso",
            requestStepIndex: 4,
            turnStartIndex: 4,
            files: [
                TurnChangeFileSummary(uri: "file:///workspace/ratelimit.go", additions: 12, deletions: 3)
            ]
        )
        let scopedDiff = FilePatchDiff(
            turnNumber: 1,
            filePath: "file:///workspace/ratelimit.go",
            additions: 12,
            deletions: 3,
            compareScope: .turn,
            lines: []
        )
        store.seedTurnChangesSummary(summary, diffs: [scopedDiff])

        XCTAssertEqual(store.turnChangesSummary(for: "cas-iso", stepIndex: 4)?.fileCount, 1)
        XCTAssertTrue(store.activeTurnDiffs.isEmpty, "Per-turn card state must never mutate activeTurnDiffs")
    }

    func testTurnDeliverablesOrderingCapExclusionsAndProceedStates() {
        let cid = "cas-deliv"
        let steps: [CascadeStep] = [
            CascadeStep(cascadeId: cid, stepIndex: 0, type: .userInput, status: .done, userInput: "Ship tenant limits"),
            CascadeStep(
                cascadeId: cid, stepIndex: 1, type: .codeAction, status: .done,
                codeAction: CodeActionPayload(targetFileUri: "/brain/reports/latency.html", description: "Edit", additions: 10, deletions: 0, isArtifactFile: true)
            ),
            CascadeStep(
                cascadeId: cid, stepIndex: 2, type: .codeAction, status: .done,
                codeAction: CodeActionPayload(targetFileUri: "/brain/walkthrough.md", description: "Edit", additions: 5, deletions: 0, isArtifactFile: true)
            ),
            CascadeStep(
                cascadeId: cid, stepIndex: 3, type: .codeAction, status: .done,
                codeAction: CodeActionPayload(targetFileUri: "/brain/implementation_plan.md", description: "Edit", additions: 20, deletions: 0, isArtifactFile: true)
            ),
            CascadeStep(
                cascadeId: cid, stepIndex: 4, type: .codeAction, status: .done,
                codeAction: CodeActionPayload(targetFileUri: "/brain/embedded.html", description: "Edit", additions: 4, deletions: 0, isArtifactFile: true)
            ),
            CascadeStep(
                cascadeId: cid, stepIndex: 5, type: .codeAction, status: .done,
                codeAction: CodeActionPayload(targetFileUri: "/brain/task.md", description: "Edit", additions: 2, deletions: 0, isArtifactFile: true)
            ),
            CascadeStep(
                cascadeId: cid, stepIndex: 6, type: .codeAction, status: .done,
                codeAction: CodeActionPayload(targetFileUri: "/brain/scratch/tmp.md", description: "Edit", additions: 2, deletions: 0, isArtifactFile: true)
            ),
            CascadeStep(
                cascadeId: cid, stepIndex: 7, type: .plannerResponse, status: .done,
                plannerResponse: PlannerResponsePayload(
                    response: "Ready. <agent-embed src=\"file:///brain/embedded.html\"></agent-embed> https://github.com/acme/ledger-svc/pull/42",
                    referencedFiles: ["/brain/implementation_plan.md", "middleware/ratelimit.go"]
                )
            )
        ]
        let remote: [ArtifactSnapshot] = [
            ArtifactSnapshot(artifactPath: "/brain/reports/latency.html", title: "Latency report", summary: "", kind: .generativeUIHTML, content: "<html/>"),
            ArtifactSnapshot(artifactPath: "/brain/walkthrough.md", title: "walkthrough.md", summary: "Tests, load test", kind: .walkthrough, content: "# W", version: 1),
            ArtifactSnapshot(artifactPath: "/brain/implementation_plan.md", title: "implementation_plan.md", summary: "Bucket plan", kind: .implementationPlan, content: "# P", requestFeedback: true, version: 1),
            ArtifactSnapshot(artifactPath: "/brain/embedded.html", title: "Embedded", summary: "", kind: .generativeUIHTML, content: "<html/>"),
            ArtifactSnapshot(artifactPath: "/brain/task.md", title: "Tasks", summary: "", kind: .taskList, content: "- [x]"),
            ArtifactSnapshot(artifactPath: "/brain/scratch/tmp.md", title: "Tmp", summary: "", kind: .implementationPlan, content: "tmp")
        ]
        let prs = [
            GitHubPullRequestInfo(
                ownerRepo: "acme/ledger-svc",
                number: 42,
                title: "Rate limits per tenant",
                state: .open,
                checksSummary: "",
                url: "https://github.com/acme/ledger-svc/pull/42",
                additions: 0,
                deletions: 0
            )
        ]

        let slot = TurnDeliverableResolver.resolve(
            steps: steps,
            remoteArtifacts: remote,
            overviewPullRequests: prs,
            projectRoot: "/brain",
            language: .english
        )[steps[7].id]

        XCTAssertNotNil(slot)
        XCTAssertEqual(slot?.visibleCards.count, 3)
        XCTAssertEqual(slot?.overflowCount, 1)
        XCTAssertEqual(slot?.allCards.map(\.title), ["Implementation plan", "Walkthrough", "Latency report", "Rate limits per tenant"])
        XCTAssertEqual(slot?.allCards[0].planState, .waitingProceed)
        XCTAssertEqual(slot?.allCards[0].actionLabel, "Proceed")
        XCTAssertTrue(slot?.allCards[0].showsTitleChevron == true)
        XCTAssertEqual(slot?.allCards[2].secondLine.text, "reports/latency.html")
        XCTAssertEqual(slot?.allCards[3].glyph, .prOpen)
        XCTAssertEqual(slot?.allCards[3].secondLine.text, "Open · acme/ledger-svc #42")
        XCTAssertEqual(slot?.allCards[3].secondLine.parts.first?.tone, .open)
        XCTAssertEqual(slot?.allCards[3].accessibilityLabel, "Rate limits per tenant, pull request 42, open, acme/ledger-svc")

        // Offline switches waiting plan to Open with "<Computer> is offline"
        let offlineSlot = TurnDeliverableResolver.resolve(
            steps: steps,
            remoteArtifacts: remote,
            overviewPullRequests: prs,
            projectRoot: "/brain",
            offlineComputerName: "MacBook Pro",
            language: .english
        )[steps[7].id]
        XCTAssertEqual(offlineSlot?.visibleCards[0].planState, .offlineOpen)
        XCTAssertEqual(offlineSlot?.visibleCards[0].secondLine.text, "MacBook Pro is offline")
        XCTAssertEqual(offlineSlot?.visibleCards[0].actionLabel, "Open")
    }

    func testExtractedPullRequestIsUnknownUntilResolvedAndRendersAllFiveStates() {
        let cid = "cas-pr-states"
        let steps: [CascadeStep] = [
            CascadeStep(cascadeId: cid, stepIndex: 0, type: .userInput, status: .done, userInput: "Ship PRs"),
            CascadeStep(
                cascadeId: cid, stepIndex: 1, type: .codeAction, status: .done,
                codeAction: CodeActionPayload(
                    targetFileUri: "/brain/Rate limits.url.json",
                    description: "Bookmark PR",
                    additions: 2,
                    deletions: 0,
                    isArtifactFile: true,
                    fileContent: #"{"url":"https://github.com/acme/pocketion/pull/42","title":"Rate limits per tenant"}"#,
                    isUserFacingArtifact: true
                )
            ),
            CascadeStep(
                cascadeId: cid, stepIndex: 2, type: .plannerResponse, status: .done,
                plannerResponse: PlannerResponsePayload(
                    response: [
                        "https://github.com/acme/pocketion/pull/41",
                        "https://github.com/acme/pocketion/pull/40",
                        "https://github.com/acme/pocketion/pull/38",
                        "https://github.com/acme/pocketion/pull/37",
                        "https://github.com/acme/pocketion/pull/36",
                    ].joined(separator: " ")
                )
            ),
        ]

        // 1. Before GitHub answers: every extracted PR is .unknown with no state word.
        let unresolved = TurnDeliverableResolver.resolve(
            steps: steps,
            remoteArtifacts: [],
            overviewPullRequests: [],
            language: .english
        )[steps[2].id]!.allCards
        XCTAssertEqual(unresolved.count, 6)
        XCTAssertEqual(unresolved[0].glyph, .prUnknown)
        XCTAssertEqual(unresolved[0].pullRequest?.state, .unknown)
        XCTAssertEqual(unresolved[0].pullRequest?.checksSummary, "")
        XCTAssertEqual(unresolved[0].secondLine.text, "acme/pocketion #42")
        XCTAssertEqual(unresolved[0].accessibilityLabel, "Rate limits per tenant, pull request 42, acme/pocketion")
        // Unnamed PR shows number once (in title only).
        XCTAssertEqual(unresolved[5].title, "Pull request #36")
        XCTAssertEqual(unresolved[5].secondLine.text, "acme/pocketion")
        XCTAssertEqual(unresolved[5].accessibilityLabel, "Pull request 36, acme/pocketion")

        // 2. All five states + unnamed open PR + trailing unknown does not overwrite merged.
        let resolved: [GitHubPullRequestInfo] = [
            GitHubPullRequestInfo(ownerRepo: "acme/pocketion", number: 42, title: "Rate limits per tenant", state: .open, checksSummary: "", url: "https://github.com/acme/pocketion/pull/42"),
            GitHubPullRequestInfo(ownerRepo: "acme/pocketion", number: 41, title: "Retry with a delay", state: .merged, checksSummary: "", url: "https://github.com/acme/pocketion/pull/41"),
            GitHubPullRequestInfo(ownerRepo: "acme/pocketion", number: 40, title: "Limits in the config", state: .draft, checksSummary: "", url: "https://github.com/acme/pocketion/pull/40"),
            GitHubPullRequestInfo(ownerRepo: "acme/pocketion", number: 38, title: "One bucket for all", state: .closed, checksSummary: "", url: "https://github.com/acme/pocketion/pull/38"),
            GitHubPullRequestInfo(ownerRepo: "acme/pocketion", number: 37, title: "Pending lookup", state: .unknown, checksSummary: "", url: "https://github.com/acme/pocketion/pull/37"),
            GitHubPullRequestInfo(ownerRepo: "acme/pocketion", number: 36, title: "", state: .open, checksSummary: "", url: "https://github.com/acme/pocketion/pull/36"),
            GitHubPullRequestInfo(ownerRepo: "acme/pocketion", number: 41, title: "", state: .unknown, checksSummary: "", url: "https://github.com/acme/pocketion/pull/41"),
        ]
        let en = TurnDeliverableResolver.resolve(
            steps: steps,
            remoteArtifacts: [],
            overviewPullRequests: resolved,
            language: .english
        )[steps[2].id]!.allCards
        XCTAssertEqual(en[0].glyph, .prOpen)
        XCTAssertEqual(en[0].secondLine.text, "Open · acme/pocketion #42")
        XCTAssertEqual(en[0].secondLine.parts.first?.tone, .open)
        XCTAssertEqual(en[1].glyph, .prMerged)
        XCTAssertEqual(en[1].secondLine.text, "Merged · acme/pocketion #41")
        XCTAssertEqual(en[1].secondLine.parts.first?.tone, .merged)
        XCTAssertEqual(en[1].accessibilityLabel, "Retry with a delay, pull request 41, merged, acme/pocketion")
        XCTAssertEqual(en[2].glyph, .prDraft)
        XCTAssertEqual(en[2].secondLine.text, "Draft · acme/pocketion #40")
        XCTAssertEqual(en[2].secondLine.parts.first?.tone, .secondary)
        XCTAssertEqual(en[3].glyph, .prClosed)
        XCTAssertEqual(en[3].secondLine.text, "Closed · acme/pocketion #38")
        XCTAssertEqual(en[3].secondLine.parts.first?.tone, .failed)
        XCTAssertEqual(en[4].glyph, .prUnknown)
        XCTAssertEqual(en[4].secondLine.text, "acme/pocketion #37")
        XCTAssertEqual(en[5].title, "Pull request #36")
        XCTAssertEqual(en[5].secondLine.text, "Open · acme/pocketion")

        let zh = TurnDeliverableResolver.resolve(
            steps: steps,
            remoteArtifacts: [],
            overviewPullRequests: resolved,
            language: .zhHans
        )[steps[2].id]!.allCards
        XCTAssertEqual(zh[0].secondLine.text, "已提交 · acme/pocketion #42")
        XCTAssertEqual(zh[1].secondLine.text, "已合入 · acme/pocketion #41")
        XCTAssertEqual(zh[2].secondLine.text, "草稿 · acme/pocketion #40")
        XCTAssertEqual(zh[3].secondLine.text, "已关闭 · acme/pocketion #38")
        XCTAssertEqual(zh[4].secondLine.text, "acme/pocketion #37")
        XCTAssertEqual(zh[5].title, "拉取请求 #36")
        XCTAssertEqual(zh[5].secondLine.text, "已提交 · acme/pocketion")
    }

    @MainActor
    func testApproveArtifactPlanDoubleTapSendsOnceAndDoesNotApproveCommand() {
        let store = AntigravitySessionStore(
            activeHost: RemoteHostInstance(
                instanceId: "test-host-turn-changes",
                hostname: "Dev Mac",
                channel: .cloudRelay,
                endpointURL: URL(string: "https://example.invalid/r/test-host-turn-changes")!,
                isOnline: true
            ),
            createInitialRPCClient: false
        )
        store.activeCascadeId = "cas-plan-guard"
        let first = store.approveArtifactPlan(artifactPath: "/brain/implementation_plan.md", navigateBackToChat: false)
        let second = store.approveArtifactPlan(artifactPath: "/brain/implementation_plan.md", navigateBackToChat: false)
        XCTAssertTrue(first)
        XCTAssertFalse(second, "Double tap on Proceed must be ignored after first submission")
    }

    func testTurnChangesListLayoutMetricsAvoidsTwoPassOvershootAndQuantizesFadeEdges() {
        let maxHeight = Double(PocketIonSpec.Changes.list) // 274

        // 0..4 standard rows compute exact natural height before measurement (no nil -> 274pt jump)
        XCTAssertEqual(TurnChangesListLayoutMetrics.initialViewportHeight(fileCount: 0, isAccessibilityText: false, maxHeight: maxHeight), 0)
        XCTAssertEqual(TurnChangesListLayoutMetrics.initialViewportHeight(fileCount: 1, isAccessibilityText: false, maxHeight: maxHeight), 60)
        XCTAssertEqual(TurnChangesListLayoutMetrics.initialViewportHeight(fileCount: 2, isAccessibilityText: false, maxHeight: maxHeight), 121)
        XCTAssertEqual(TurnChangesListLayoutMetrics.initialViewportHeight(fileCount: 3, isAccessibilityText: false, maxHeight: maxHeight), 182)
        XCTAssertEqual(TurnChangesListLayoutMetrics.initialViewportHeight(fileCount: 4, isAccessibilityText: false, maxHeight: maxHeight), 243)
        XCTAssertEqual(TurnChangesListLayoutMetrics.initialViewportHeight(fileCount: 5, isAccessibilityText: false, maxHeight: maxHeight), maxHeight)
        XCTAssertEqual(TurnChangesListLayoutMetrics.initialViewportHeight(fileCount: 21, isAccessibilityText: false, maxHeight: maxHeight), maxHeight)

        // Accessibility Dynamic Type clamps smoothly at maxHeight
        XCTAssertEqual(TurnChangesListLayoutMetrics.initialViewportHeight(fileCount: 1, isAccessibilityText: true, maxHeight: maxHeight), 96)
        XCTAssertEqual(TurnChangesListLayoutMetrics.initialViewportHeight(fileCount: 3, isAccessibilityText: true, maxHeight: maxHeight), maxHeight)

        // Resolved viewport height:
        // - 1 file unmeasured -> 60pt (matches standard 60pt row with zero jump)
        XCTAssertEqual(
            TurnChangesListLayoutMetrics.resolvedViewportHeight(fileCount: 1, measuredContentHeight: 0, isAccessibilityText: false, maxHeight: maxHeight),
            60
        )
        // - 1 file wrapped to 78pt -> uses measured 78pt
        XCTAssertEqual(
            TurnChangesListLayoutMetrics.resolvedViewportHeight(fileCount: 1, measuredContentHeight: 78, isAccessibilityText: false, maxHeight: maxHeight),
            78
        )
        // - 5+ files always stay locked at maxHeight even if LazyVStack reports partial height
        XCTAssertEqual(
            TurnChangesListLayoutMetrics.resolvedViewportHeight(fileCount: 5, measuredContentHeight: 120, isAccessibilityText: false, maxHeight: maxHeight),
            maxHeight
        )

        // Fade edges: non-overflowing list never shows fade masks
        XCTAssertEqual(
            TurnChangesListLayoutMetrics.fadeEdges(contentHeight: 60, viewportHeight: 60, scrollOffsetY: 0, maxHeight: maxHeight),
            .none
        )
        // Overflowing list transitions cleanly across top, middle, and bottom
        XCTAssertEqual(
            TurnChangesListLayoutMetrics.fadeEdges(contentHeight: 420, viewportHeight: maxHeight, scrollOffsetY: 0, maxHeight: maxHeight),
            TurnChangesScrollFadeEdges(showTop: false, showBottom: true)
        )
        XCTAssertEqual(
            TurnChangesListLayoutMetrics.fadeEdges(contentHeight: 420, viewportHeight: maxHeight, scrollOffsetY: 40, maxHeight: maxHeight),
            TurnChangesScrollFadeEdges(showTop: true, showBottom: true)
        )
        XCTAssertEqual(
            TurnChangesListLayoutMetrics.fadeEdges(contentHeight: 420, viewportHeight: maxHeight, scrollOffsetY: 420 - maxHeight, maxHeight: maxHeight),
            TurnChangesScrollFadeEdges(showTop: true, showBottom: false)
        )
    }

    @MainActor
    func testOpenTurnDiffReviewAndAllowRetryDoNotEmitSpuriousOfflineNoticeMutations() {
        let store = AntigravitySessionStore(
            activeHost: RemoteHostInstance(
                instanceId: "test-host-review-obs",
                hostname: "Dev Mac",
                channel: .cloudRelay,
                endpointURL: URL(string: "https://example.invalid/r/test-host-review-obs")!,
                isOnline: true
            ),
            createInitialRPCClient: false
        )
        store.isDeviceNetworkReachable = true
        store.isLiveBackendConnected = true
        let summary = TurnChangesSummary(
            cascadeId: "cas-obs",
            requestStepIndex: 3,
            turnStartIndex: 3,
            files: [
                TurnChangeFileSummary(uri: "file:///workspace/app.swift", additions: 8, deletions: 5)
            ]
        )
        let diff = FilePatchDiff(
            turnNumber: 1,
            filePath: "file:///workspace/app.swift",
            additions: 8,
            deletions: 5,
            compareScope: .turn,
            lines: []
        )
        store.seedTurnChangesSummary(summary, diffs: [diff])

        let offlineNoticeMutated = OSAllocatedUnfairLock(initialState: false)
        withObservationTracking {
            _ = store.turnChangesOfflineNoticeComputer(for: "cas-obs", stepIndex: 3)
        } onChange: {
            offlineNoticeMutated.withLock { $0 = true }
        }

        let opened = store.openTurnDiffReview(summary: summary, focusFileUri: nil)
        XCTAssertTrue(opened)
        XCTAssertFalse(
            offlineNoticeMutated.withLock { $0 },
            "Opening Review when no offline notice exists must not emit an @Observable mutation on turnChangesOfflineNoticeByKey"
        )

        let retryMutated = OSAllocatedUnfairLock(initialState: false)
        withObservationTracking {
            _ = store.turnChangesOfflineNoticeComputer(for: "cas-obs", stepIndex: 3)
        } onChange: {
            retryMutated.withLock { $0 = true }
        }
        store.allowTurnChangesRetry(for: "cas-obs")
        XCTAssertFalse(
            retryMutated.withLock { $0 },
            "No-op allowTurnChangesRetry must not emit an @Observable mutation on turnChangesOfflineNoticeByKey"
        )
    }
}


