import XCTest
@testable import AntigravityData

final class TurnExpandedAndCommandTests: XCTestCase {

    func testCommandOutputTailSlicesLastSevenLinesAndCountsHiddenLinesAbove() {
        let empty = CommandOutputFormatter.computeTail(rawOutput: "")
        XCTAssertEqual(empty.totalLineCount, 0)
        XCTAssertEqual(empty.hiddenLineCount, 0)
        XCTAssertTrue(empty.tailLines.isEmpty)

        let short = CommandOutputFormatter.computeTail(rawOutput: "line 1\nline 2\nline 3\n")
        XCTAssertEqual(short.totalLineCount, 3)
        XCTAssertEqual(short.hiddenLineCount, 0)
        XCTAssertEqual(short.tailLines, ["line 1", "line 2", "line 3"])

        let raw214 = (1...214).map { "output line \($0)" }.joined(separator: "\n") + "\n"
        let longTail = CommandOutputFormatter.computeTail(rawOutput: raw214)
        XCTAssertEqual(longTail.totalLineCount, 214)
        XCTAssertEqual(longTail.hiddenLineCount, 207)
        XCTAssertEqual(longTail.tailLines.count, 7)
        XCTAssertEqual(longTail.tailLines.first, "output line 208")
        XCTAssertEqual(longTail.tailLines.last, "output line 214")

        // exit != 0 expands by default; exit == 0 starts collapsed; toggling inverts either state
        XCTAssertTrue(CommandOutputFormatter.shouldDefaultExpand(exitCode: 1))
        XCTAssertTrue(CommandOutputFormatter.shouldDefaultExpand(exitCode: 127))
        XCTAssertFalse(CommandOutputFormatter.shouldDefaultExpand(exitCode: 0))
        XCTAssertFalse(CommandOutputFormatter.shouldDefaultExpand(exitCode: nil))
        XCTAssertTrue(CommandOutputFormatter.isExpanded(exitCode: 1, isToggled: false))
        XCTAssertFalse(CommandOutputFormatter.isExpanded(exitCode: 1, isToggled: true))
        XCTAssertFalse(CommandOutputFormatter.isExpanded(exitCode: 0, isToggled: false))
        XCTAssertTrue(CommandOutputFormatter.isExpanded(exitCode: 0, isToggled: true))

        XCTAssertEqual(
            CommandOutputFormatter.formatMetadataLine(durationMs: 2400, totalLineCount: 214, isChinese: false),
            "2.4s · 214 lines"
        )
        XCTAssertEqual(
            CommandOutputFormatter.formatMetadataLine(durationMs: 2400, totalLineCount: 214, isChinese: true),
            "2.4s · 214 行"
        )
    }

    func testSummarySubtitleCopyFormatsStepsFilesAndCoralFailedCount() {
        let enWithFiles = CascadeEvidenceGroupMetadata.formatSummarySubtitleParts(
            stepCount: 7,
            filesChangedCount: 2,
            failedCommandCount: 0,
            isChinese: false
        )
        XCTAssertEqual(enWithFiles.baseText, "7 steps · 2 files changed")
        XCTAssertNil(enWithFiles.failedSuffix)

        let enNoFiles = CascadeEvidenceGroupMetadata.formatSummarySubtitleParts(
            stepCount: 4,
            filesChangedCount: 0,
            failedCommandCount: 0,
            isChinese: false
        )
        XCTAssertEqual(enNoFiles.baseText, "4 steps")
        XCTAssertNil(enNoFiles.failedSuffix)

        let enWithFailure = CascadeEvidenceGroupMetadata.formatSummarySubtitleParts(
            stepCount: 7,
            filesChangedCount: 2,
            failedCommandCount: 1,
            isChinese: false
        )
        XCTAssertEqual(enWithFailure.baseText, "7 steps · 2 files changed")
        XCTAssertEqual(enWithFailure.failedSuffix, " · 1 failed")

        let zhWithFilesAndFailure = CascadeEvidenceGroupMetadata.formatSummarySubtitleParts(
            stepCount: 7,
            filesChangedCount: 2,
            failedCommandCount: 1,
            isChinese: true
        )
        XCTAssertEqual(zhWithFilesAndFailure.baseText, "7 个步骤 · 改了 2 个文件")
        XCTAssertEqual(zhWithFilesAndFailure.failedSuffix, " · 1 项失败")
    }

    func testLongTurnCapsAtThirtyStepsWithShowMoreRowAndPreservesHostStartedAtClock() {
        let hostStart = Date(timeIntervalSince1970: 1_750_000_000)
        let steps: [CascadeStep] = (1...38).map { idx in
            CascadeStep(
                cascadeId: "cas-long-turn",
                stepIndex: idx,
                type: .runCommand,
                status: idx == 38 ? .inProgress : .done,
                createdAt: hostStart.addingTimeInterval(TimeInterval(idx)),
                runCommand: RunCommandPayload(
                    commandId: "cmd-\(idx)",
                    commandLine: "go test ./pkg/\(idx)",
                    cwd: "~/repo",
                    exitCode: idx == 5 ? 1 : (idx == 38 ? nil : 0)
                )
            )
        }

        let items = CascadeDisplayItem.buildDisplayItems(from: steps)
        guard case .evidenceGroup(let groupId, _, let meta) = items.first else {
            XCTFail("Expected single evidenceGroup item")
            return
        }
        XCTAssertEqual(meta.failedCommandCount, 1)

        // Turn clock anchors strictly to host trailing group startedAt (shows 11:29, never 0:01)
        let resolvedStart = CascadeDisplayItem.activeTurnStartedAt(in: items)
        XCTAssertEqual(resolvedStart, hostStart.addingTimeInterval(1))
        let simulatedNow = hostStart.addingTimeInterval(1 + 689)
        let elapsedSeconds = Int(simulatedNow.timeIntervalSince(resolvedStart!))
        XCTAssertEqual(CascadeEvidenceGroupMetadata.formatClockElapsedSeconds(elapsedSeconds), "11:29")

        // Capped at 30 steps + ShowMoreRow (8 remaining)
        let cappedRows = CascadeTimelineRow.flatten(
            items: items,
            expandedEvidenceGroupIds: [groupId],
            maxVisibleStepsPerGroup: CascadeTimelineRow.defaultMaxVisibleStepsPerGroup
        )
        XCTAssertEqual(cappedRows.count, 1 + 30 + 1)
        if case .evidenceShowMoreRow(let showGroupId, let hiddenCount) = cappedRows.last {
            XCTAssertEqual(showGroupId, groupId)
            XCTAssertEqual(hiddenCount, 8)
        } else {
            XCTFail("Expected trailing evidenceShowMoreRow")
        }

        // Once revealed, all 38 steps appear with no ShowMoreRow
        let fullRows = CascadeTimelineRow.flatten(
            items: items,
            expandedEvidenceGroupIds: [groupId],
            maxVisibleStepsPerGroup: CascadeTimelineRow.defaultMaxVisibleStepsPerGroup,
            fullyExpandedEvidenceGroupIds: [groupId]
        )
        XCTAssertEqual(fullRows.count, 1 + 38)
        if case .evidenceStepRow = fullRows.last {
            // Expected
        } else {
            XCTFail("Expected trailing evidenceStepRow when fully expanded")
        }
    }
}
