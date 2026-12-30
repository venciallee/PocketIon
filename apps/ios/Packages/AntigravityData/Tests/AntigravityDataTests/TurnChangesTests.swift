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
        let store = AntigravitySessionStore()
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
}
