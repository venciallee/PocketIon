import XCTest
@testable import AntigravityData

final class LiveActivityPayloadAndLayoutTests: XCTestCase {

    // MARK: - 1. Backward Compatibility & Resilient Decoding

    func testLegacyContentStateJSONWithoutNewOptionalFieldsDecodesCleanly() throws {
        // Legacy v1 ContentState payload missing all Live Queue PR 2 optional fields.
        let legacyJSON = """
        {
          "statusRaw": "CORTEX_STEP_STATUS_IN_PROGRESS",
          "currentStepIndex": 4,
          "totalSteps": 7,
          "activeToolAction": "Running the tests",
          "elapsedSeconds": 161,
          "additions": 42,
          "deletions": 8,
          "runningTaskCount": 1,
          "waitingTaskCount": 0,
          "focusTitle": "Add rate limiter",
          "focusCascadeId": "cas-legacy-1"
        }
        """

        let decoded = try JSONDecoder().decode(
            AntigravityActivityAttributes.ContentState.self,
            from: Data(legacyJSON.utf8)
        )

        XCTAssertEqual(decoded.phase, .running)
        XCTAssertEqual(decoded.effectiveFrontPhase, .running)
        XCTAssertEqual(decoded.effectiveFrontCascadeId(fallback: "fallback"), "cas-legacy-1")
        XCTAssertEqual(decoded.effectiveIslandFallbackCascadeId(fallback: "fallback"), "cas-legacy-1")
        XCTAssertEqual(decoded.effectiveFocusWorkspaceName(fallback: "ledger-svc"), "ledger-svc")
        XCTAssertEqual(decoded.effectiveFocusHostName(fallback: "MacBook Pro"), "MacBook Pro")
        XCTAssertEqual(decoded.effectiveQueueCount, 1)
        XCTAssertEqual(decoded.effectiveFocusIndex, 0)
        XCTAssertEqual(decoded.effectiveUnreadCount, 0)
        XCTAssertNil(decoded.focusWorkspaceName)
        XCTAssertNil(decoded.focusHostName)
        XCTAssertNil(decoded.finishedAt)
        XCTAssertNil(decoded.isJustRead)
        XCTAssertNil(decoded.shownAt)
        XCTAssertNil(decoded.frontCascadeId)
        XCTAssertNil(decoded.frontPhase)
        XCTAssertNil(decoded.noticeCount)
    }

    func testUnknownFuturePhaseAndActionKindDecodeSafely() throws {
        let unknownPhaseJSON = Data("\"future_unknown_phase_v99\"".utf8)
        let decoded = try JSONDecoder().decode(AntigravityActivityAttributes.Phase.self, from: unknownPhaseJSON)
        XCTAssertEqual(decoded, .completed)

        let unreadJSON = Data("\"unread\"".utf8)
        let decodedUnread = try JSONDecoder().decode(AntigravityActivityAttributes.Phase.self, from: unreadJSON)
        XCTAssertEqual(decodedUnread, .unread)

        let unknownActionJSON = Data("\"future_action_v99\"".utf8)
        let decodedAction = try JSONDecoder().decode(AntigravityActivityAttributes.UserActionKind.self, from: unknownActionJSON)
        XCTAssertEqual(decodedAction, .next)

        // AgentSummaryItem with unknown future phase string must also decode without throwing.
        let agentJSON = """
        {
          "id": "cas-future",
          "title": "Future agent state",
          "subtitle": "MacBook Pro · paused",
          "phase": "scheduled_paused_v5",
          "trailingLabel": "Paused"
        }
        """
        let agent = try JSONDecoder().decode(
            AntigravityActivityAttributes.AgentSummaryItem.self,
            from: Data(agentJSON.utf8)
        )
        XCTAssertEqual(agent.phase, .completed)
    }

    // MARK: - 2. ActivityKit < 4 KB Payload Budget

    func testTrimmedForActivityKitPayloadKeepsWorstCaseStrictlyUnder4096Bytes() throws {
        let longTitle = String(repeating: "Refactor distributed token bucket rate limiter middleware ", count: 12)
        let longCommand = String(repeating: "vegeta attack -rate=2000/s -duration=30s -targets=/tmp/targets.txt && ", count: 15)
        let longSubtitle = String(repeating: "MacBook Pro · 4 of 7 done · needs approval ", count: 12)
        let now = Date(timeIntervalSince1970: 1_750_000_000)

        let trailingLabel = String(repeating: "Mark read ", count: 8)
        let hostName = String(repeating: "MacBook-Pro-Studio-", count: 8)
        let bloatedAgents: [AntigravityActivityAttributes.AgentSummaryItem] = (0..<6).map { idx in
            let phase: AntigravityActivityAttributes.Phase
            if idx == 0 {
                phase = .waitingApproval
            } else if idx == 1 {
                phase = .running
            } else {
                phase = .unread
            }
            let finishedAt = now.addingTimeInterval(-Double(idx * 60))
            return AntigravityActivityAttributes.AgentSummaryItem(
                id: "cas-bloated-\(idx)",
                title: longTitle,
                subtitle: longSubtitle,
                phase: phase,
                trailingLabel: trailingLabel,
                currentStepIndex: 4,
                totalSteps: 7,
                isCloud: idx % 2 == 1,
                hostName: hostName,
                finishedAt: finishedAt,
                isJustRead: false,
                shownAt: now
            )
        }

        let bloatedState = AntigravityActivityAttributes.ContentState(
            statusRaw: CortexStepStatus.waiting.jsonName,
            currentStepIndex: 4,
            totalSteps: 7,
            activeToolAction: longSubtitle,
            pendingApprovalCommand: longCommand,
            pendingApprovalStepIndex: 42,
            pendingApprovalRequestId: String(repeating: "request-", count: 12),
            elapsedSeconds: 372,
            additions: 1240,
            deletions: 318,
            runningTaskCount: 2,
            waitingTaskCount: 1,
            completedTaskCount: 0,
            startedAt: now.addingTimeInterval(-372),
            focusTitle: longTitle,
            focusCascadeId: "cas-bloated-0",
            actionFeedback: longSubtitle,
            actionFeedbackIsError: false,
            preferredLanguageCode: "zh-Hans",
            topAgents: bloatedAgents,
            showCommandInDynamicIsland: true,
            hasPendingCommandApproval: true,
            isJustAllowed: false,
            focusWorkspaceName: String(repeating: "enterprise-ledger-service-", count: 10),
            focusHostName: String(repeating: "MacBook-Pro-16-Engineering-", count: 10),
            focusIndex: 0,
            queueCount: 6,
            unreadCount: 3,
            finishedAt: now.addingTimeInterval(-120),
            isJustRead: false,
            shownAt: now,
            frontCascadeId: "cas-bloated-0",
            frontPhase: .waitingApproval,
            frontCurrentStepIndex: 4,
            frontTotalSteps: 7,
            activeToolActionIsMonospaced: true,
            processingAction: .approve,
            noticeCount: 1_234_567
        )

        let encoder = JSONEncoder()
        let rawBytes = try encoder.encode(bloatedState).count
        XCTAssertGreaterThan(rawBytes, AntigravityActivityAttributes.ContentState.maxPayloadBytes)

        let trimmed = bloatedState.trimmedForActivityKitPayload()
        let trimmedBytes = try encoder.encode(trimmed).count
        XCTAssertLessThan(trimmedBytes, AntigravityActivityAttributes.ContentState.maxPayloadBytes)
        XCTAssertLessThanOrEqual(trimmed.topAgents?.count ?? 0, LiveActivityLayoutBudget.lockScreenGroupedMaxRows)
        XCTAssertEqual(trimmed.noticeCount, 1_234_567, "A long title must not make the island go round")

        let decoded = try JSONDecoder().decode(AntigravityActivityAttributes.ContentState.self, from: encoder.encode(trimmed))
        XCTAssertEqual(decoded, trimmed)
    }

    func testTapKeepsTheNoticeAndANewOneIsWorthAnUpdate() {
        let state = AntigravityActivityAttributes.ContentState(
            statusRaw: CortexStepStatus.waiting.jsonName,
            currentStepIndex: 4,
            totalSteps: 7,
            activeToolAction: "Needs approval",
            hasPendingCommandApproval: true,
            noticeCount: 3
        )
        for action in [AntigravityActivityAttributes.UserActionKind.approve, .deny, .stop, .markRead] {
            XCTAssertEqual(state.applyingUserAction(action, isChinese: false, rpcSucceeded: true).noticeCount, 3, "\(action)")
        }
        var next = state
        next.noticeCount = 4
        XCTAssertFalse(state.semanticBroadcastEquals(next))
    }

    // MARK: - 3. Layout Budgets & Bilingual Copy Bounds (EN & ZH at 393pt and 430pt)

    func testExpandedBottomAndLockScreenHeightBudgetsStayWithinHIGLimits() {
        // Expanded `.bottom`: consistent 77pt height, strictly <= 81pt HIG cap.
        XCTAssertEqual(LiveActivityLayoutBudget.expandedBottomCardHeight, 77)
        XCTAssertLessThanOrEqual(
            LiveActivityLayoutBudget.expandedBottomCardHeight,
            LiveActivityLayoutBudget.expandedBottomMaxHeight
        )

        // Expanded `.bottom` internal vertical stack:
        // title (18pt) + headerSpacing (1pt) + subtitle (15pt) + stackSpacing (8pt) + actionButton (30pt) = 72pt <= 77pt <= 81pt.
        let expandedContentHeight = 18.0 + 1.0 + 15.0 + 8.0 + LiveActivityLayoutBudget.expandedActionButtonHeight
        XCTAssertLessThanOrEqual(expandedContentHeight, LiveActivityLayoutBudget.expandedBottomCardHeight)
        XCTAssertLessThanOrEqual(expandedContentHeight, LiveActivityLayoutBudget.expandedBottomMaxHeight)

        // Lock Screen single-unread card (no progress bar):
        // top+bottom padding (28pt) + header row (34pt) + spacing (10pt) + action row (34pt) = 106pt <= 160pt.
        let singleUnreadHeight = 28.0 + 34.0 + 10.0 + LiveActivityLayoutBudget.lockScreenSingleActionButtonHeight
        XCTAssertLessThanOrEqual(singleUnreadHeight, LiveActivityLayoutBudget.lockScreenMaxHeight)
        XCTAssertLessThanOrEqual(abs(singleUnreadHeight - LiveActivityLayoutBudget.lockScreenSingleUnreadTargetHeight), 4.0)

        // Lock Screen 3-row grouped card:
        // vertical padding (20pt) + header (17pt) + headerBottomPad (4pt) + 3*rows (114pt) + 2*dividers (2pt) = 157pt <= 160pt.
        let grouped3RowHeight = 20.0
            + LiveActivityLayoutBudget.lockScreenGroupedHeaderHeight
            + 4.0
            + Double(LiveActivityLayoutBudget.lockScreenGroupedMaxRows) * LiveActivityLayoutBudget.lockScreenGroupedRowHeight
            + Double(LiveActivityLayoutBudget.lockScreenGroupedMaxRows - 1) * 1.0
        XCTAssertEqual(grouped3RowHeight, 157)
        XCTAssertLessThanOrEqual(grouped3RowHeight, LiveActivityLayoutBudget.lockScreenMaxHeight)
    }

    func testBilingualCopyAndCompactTrailingGlyphBudgetsAt393And430() {
        let widths = [393.0, 430.0]
        let now = Date(timeIntervalSince1970: 1_750_000_000)

        let groupedState = AntigravityActivityAttributes.ContentState(
            statusRaw: AntigravityActivityAttributes.Phase.unread.rawValue,
            currentStepIndex: 4,
            totalSteps: 7,
            activeToolAction: "New reply",
            runningTaskCount: 1,
            waitingTaskCount: 1,
            focusTitle: "Fix flaky retry test",
            focusCascadeId: "cas-unread",
            focusWorkspaceName: "ledger-svc",
            focusHostName: "MacBook Pro",
            focusIndex: 2,
            queueCount: 3,
            unreadCount: 1,
            finishedAt: now.addingTimeInterval(-300),
            frontCascadeId: "cas-wait",
            frontPhase: .waitingApproval
        )

        // Compact & Minimal follow the front of the queue even when flipped to unread.
        XCTAssertEqual(groupedState.effectiveFrontPhase, .waitingApproval)
        XCTAssertEqual(groupedState.effectiveFrontCascadeId(fallback: "x"), "cas-wait")
        XCTAssertEqual(groupedState.effectiveIslandFallbackCascadeId(fallback: "x"), "cas-wait")

        // Portfolio headers for EN and ZH stay concise enough for a single line at 393pt and 430pt.
        let enHeader = groupedState.portfolioSummaryLabel(isChinese: false)
        let zhHeader = groupedState.portfolioSummaryLabel(isChinese: true)
        XCTAssertEqual(enHeader, "1 needs you · 1 running · 1 unread")
        XCTAssertEqual(zhHeader, "1 项等你处理 · 1 项运行中 · 1 项未读")

        for width in widths {
            let bannerInnerWidth = width - 32.0 - 28.0 // horizontal margins + card padding
            // Worst-case single-line width estimate for header (12pt font, ~6.5pt EN / ~12pt ZH per char)
            XCTAssertLessThan(Double(enHeader?.count ?? 0) * 6.5, bannerInnerWidth)
            XCTAssertLessThan(Double(zhHeader?.count ?? 0) * 12.0, bannerInnerWidth)
        }

        // Unread compact trailing count is strictly <= 3 glyphs (52.33pt HIG budget).
        let unreadFrontState = AntigravityActivityAttributes.ContentState(
            statusRaw: AntigravityActivityAttributes.Phase.unread.rawValue,
            currentStepIndex: 0,
            totalSteps: 0,
            activeToolAction: "New reply",
            unreadCount: 3,
            frontCascadeId: "cas-unread",
            frontPhase: .unread
        )
        XCTAssertEqual(unreadFrontState.compactTrailingText(isChinese: false), "3")
        XCTAssertEqual(unreadFrontState.compactTrailingText(isChinese: true), "3")
        XCTAssertLessThanOrEqual((unreadFrontState.compactTrailingText(isChinese: false) ?? "").count, 3)
    }

    // MARK: - 4. Not live, Compact Queue Count, Steps Done & Syncing (v2-ds-live-queue PR 3)

    func testCompactTrailingCountAlwaysMatchesEffectiveQueueCountLiveOrNotLive() {
        let now = Date(timeIntervalSince1970: 1_750_000_000)
        // Mixed queue: 2 waiting + 2 running + 2 unread = 6 cards total.
        let mixedOpenEnded = AntigravityActivityAttributes.ContentState(
            statusRaw: CortexStepStatus.inProgress.jsonName,
            currentStepIndex: 0,
            totalSteps: 0,
            activeToolAction: "Working",
            runningTaskCount: 2,
            waitingTaskCount: 2,
            queueCount: 6,
            unreadCount: 2,
            frontPhase: .running,
            syncedAt: now.addingTimeInterval(-540)
        )
        // Live without steps known -> "6" (all cards in queue, never "2" or "4").
        XCTAssertEqual(mixedOpenEnded.compactTrailingText(isChinese: false), "6")
        XCTAssertEqual(mixedOpenEnded.effectiveCompactTrailingText(isChinese: false, isStale: false), "6")
        // Not live -> "6" (matches 3/6 inside the card).
        XCTAssertEqual(mixedOpenEnded.effectiveCompactTrailingText(isChinese: false, isStale: true), "6")

        // Live with front steps that overflow 3 glyphs ("10/12") -> falls back to queue count "6".
        let overflowSteps = AntigravityActivityAttributes.ContentState(
            statusRaw: CortexStepStatus.inProgress.jsonName,
            currentStepIndex: 10,
            totalSteps: 12,
            activeToolAction: "Working",
            runningTaskCount: 2,
            waitingTaskCount: 2,
            queueCount: 6,
            unreadCount: 2,
            frontPhase: .running,
            frontCurrentStepIndex: 10,
            frontTotalSteps: 12
        )
        XCTAssertEqual(overflowSteps.compactTrailingText(isChinese: false), "6")

        // Live with <= 3 glyph front steps ("4/7") -> keeps "4/7"; Not live -> "6".
        let determinateMixed = AntigravityActivityAttributes.ContentState(
            statusRaw: CortexStepStatus.inProgress.jsonName,
            currentStepIndex: 4,
            totalSteps: 7,
            activeToolAction: "Running the tests",
            runningTaskCount: 2,
            waitingTaskCount: 2,
            queueCount: 6,
            unreadCount: 2,
            frontPhase: .running,
            frontCurrentStepIndex: 4,
            frontTotalSteps: 7
        )
        XCTAssertEqual(determinateMixed.compactTrailingText(isChinese: false), "4/7")
        XCTAssertEqual(determinateMixed.effectiveCompactTrailingText(isChinese: false, isStale: true), "6")

        // Not live with only ONE card -> nil (view draws nothing).
        let singleRunning = AntigravityActivityAttributes.ContentState(
            statusRaw: CortexStepStatus.inProgress.jsonName,
            currentStepIndex: 4,
            totalSteps: 7,
            activeToolAction: "Running the tests",
            runningTaskCount: 1,
            queueCount: 1,
            frontPhase: .running,
            frontCurrentStepIndex: 4,
            frontTotalSteps: 7
        )
        XCTAssertEqual(singleRunning.compactTrailingText(isChinese: false), "4/7")
        XCTAssertNil(singleRunning.effectiveCompactTrailingText(isChinese: false, isStale: true))

        // Unread-only queue never becomes Not live.
        let unreadOnly = AntigravityActivityAttributes.ContentState(
            statusRaw: AntigravityActivityAttributes.Phase.unread.rawValue,
            currentStepIndex: 0,
            totalSteps: 0,
            activeToolAction: "New reply",
            queueCount: 3,
            unreadCount: 3,
            frontPhase: .unread
        )
        XCTAssertEqual(unreadOnly.effectiveCompactTrailingText(isChinese: false, isStale: true), "3")
    }

    func testExpandedStepCounterShowsCompletedSteps() {
        let running = AntigravityActivityAttributes.ContentState(
            statusRaw: CortexStepStatus.inProgress.jsonName,
            currentStepIndex: 4,
            totalSteps: 7,
            activeToolAction: "Running the tests"
        )
        XCTAssertEqual(running.expandedStepCounterLabel(isChinese: false), "4 of 7")
        XCTAssertEqual(running.expandedStepCounterLabel(isChinese: true), "4/7")

        let noSteps = AntigravityActivityAttributes.ContentState(
            statusRaw: CortexStepStatus.inProgress.jsonName,
            currentStepIndex: 0,
            totalSteps: 0,
            activeToolAction: "Working"
        )
        XCTAssertNil(noSteps.expandedStepCounterLabel(isChinese: false))
    }

    func testNotLiveSingleLineCopyAndGroupedHeaderInEnglishAndChinese() {
        let now = Date(timeIntervalSince1970: 1_750_000_000)
        let nineMinAgo = now.addingTimeInterval(-9 * 60)

        // 1. Running, steps known
        let runningSteps = AntigravityActivityAttributes.ContentState(
            statusRaw: CortexStepStatus.inProgress.jsonName,
            currentStepIndex: 4,
            totalSteps: 7,
            activeToolAction: "Running the tests",
            runningTaskCount: 1,
            syncedAt: nineMinAgo
        )
        XCTAssertEqual(runningSteps.notLiveLineParts(isChinese: false).formatted(age: "9m"), "Not live · 4 of 7, 9m ago")
        XCTAssertEqual(runningSteps.notLiveLineParts(isChinese: true).formatted(age: "9 分钟前"), "未实时同步 · 9 分钟前 4/7")
        XCTAssertEqual(
            runningSteps.lockScreenDetailSubtitle(hostName: "Cloud", isChinese: false, isStale: true, now: now),
            "Not live · 4 of 7, 9m ago"
        )
        XCTAssertEqual(
            runningSteps.lockScreenDetailSubtitle(hostName: "Cloud", isChinese: true, isStale: true, now: now),
            "未实时同步 · 9 分钟前 4/7"
        )

        // 2. Running, no steps known
        let runningNoSteps = AntigravityActivityAttributes.ContentState(
            statusRaw: CortexStepStatus.inProgress.jsonName,
            currentStepIndex: 0,
            totalSteps: 0,
            activeToolAction: "Working",
            runningTaskCount: 1,
            syncedAt: nineMinAgo
        )
        XCTAssertEqual(runningNoSteps.notLiveLineParts(isChinese: false).formatted(age: "9m"), "Not live · 9m ago")
        XCTAssertEqual(runningNoSteps.notLiveLineParts(isChinese: true).formatted(age: "9 分钟前"), "未实时同步 · 9 分钟前")

        // 3. Needs you
        let waiting = AntigravityActivityAttributes.ContentState(
            statusRaw: CortexStepStatus.waiting.jsonName,
            currentStepIndex: 4,
            totalSteps: 7,
            activeToolAction: "Needs approval",
            waitingTaskCount: 1,
            hasPendingCommandApproval: true,
            syncedAt: nineMinAgo
        )
        XCTAssertEqual(waiting.notLiveLineParts(isChinese: false).formatted(age: "9m"), "Not live · Needs approval, 9m ago")
        XCTAssertEqual(waiting.notLiveLineParts(isChinese: true).formatted(age: "9 分钟前"), "未实时同步 · 9 分钟前需要确认")
        XCTAssertEqual(
            waiting.lockScreenDetailSubtitle(hostName: "MacBook Pro", isChinese: false, isStale: true, now: now),
            "Not live · Needs approval, 9m ago"
        )
        XCTAssertEqual(
            waiting.lockScreenDetailSubtitle(hostName: "MacBook Pro", isChinese: true, isStale: true, now: now),
            "未实时同步 · 9 分钟前需要确认"
        )

        // 4. Old activity without syncedAt -> says only "Not live" / "未实时同步"
        let legacyNoSyncedAt = AntigravityActivityAttributes.ContentState(
            statusRaw: CortexStepStatus.inProgress.jsonName,
            currentStepIndex: 4,
            totalSteps: 7,
            activeToolAction: "Running the tests",
            runningTaskCount: 1,
            syncedAt: nil
        )
        XCTAssertNil(legacyNoSyncedAt.notLiveLineParts(isChinese: false).syncedAt)
        XCTAssertEqual(legacyNoSyncedAt.notLiveLineParts(isChinese: false).formatted(age: "9m"), "Not live")
        XCTAssertEqual(legacyNoSyncedAt.notLiveLineParts(isChinese: true).formatted(age: "9 分钟前"), "未实时同步")
        XCTAssertEqual(
            legacyNoSyncedAt.lockScreenDetailSubtitle(hostName: "Cloud", isChinese: false, isStale: true, now: now),
            "Not live"
        )

        // 5. After `›` (Syncing) -> "Syncing" / "正在同步" on active, nil on Unread/Failed
        var syncing = runningSteps
        syncing.processingAction = .next
        XCTAssertTrue(syncing.isSyncingFocus)
        XCTAssertEqual(syncing.tapStatus(isChinese: false), .sending("Syncing"))
        XCTAssertEqual(syncing.tapStatus(isChinese: true), .sending("正在同步"))

        // 6. Grouped Lock Screen header when Not live: never counts what runs or waits
        let mixedGrouped = AntigravityActivityAttributes.ContentState(
            statusRaw: CortexStepStatus.waiting.jsonName,
            currentStepIndex: 4,
            totalSteps: 7,
            activeToolAction: "Needs approval",
            runningTaskCount: 2,
            waitingTaskCount: 2,
            queueCount: 6,
            unreadCount: 2,
            frontPhase: .waitingApproval
        )
        XCTAssertEqual(mixedGrouped.portfolioSummaryLabel(isChinese: false, isStale: true), "Not live · 2 unread")
        XCTAssertEqual(mixedGrouped.portfolioSummaryLabel(isChinese: true, isStale: true), "未实时同步 · 2 项未读")

        let noUnreadGrouped = AntigravityActivityAttributes.ContentState(
            statusRaw: CortexStepStatus.waiting.jsonName,
            currentStepIndex: 4,
            totalSteps: 7,
            activeToolAction: "Needs approval",
            runningTaskCount: 2,
            waitingTaskCount: 2,
            queueCount: 4,
            unreadCount: 0,
            frontPhase: .waitingApproval
        )
        XCTAssertEqual(noUnreadGrouped.portfolioSummaryLabel(isChinese: false, isStale: true), "Not live")
        XCTAssertEqual(noUnreadGrouped.portfolioSummaryLabel(isChinese: true, isStale: true), "未实时同步")

        // Unread-only grouped header never becomes Not live
        let unreadGrouped = AntigravityActivityAttributes.ContentState(
            statusRaw: AntigravityActivityAttributes.Phase.unread.rawValue,
            currentStepIndex: 0,
            totalSteps: 0,
            activeToolAction: "New reply",
            runningTaskCount: 0,
            waitingTaskCount: 0,
            queueCount: 2,
            unreadCount: 2,
            frontPhase: .unread
        )
        XCTAssertEqual(unreadGrouped.portfolioSummaryLabel(isChinese: false, isStale: true), "2 unread")
        XCTAssertEqual(unreadGrouped.portfolioSummaryLabel(isChinese: true, isStale: true), "2 项未读")
    }
}
