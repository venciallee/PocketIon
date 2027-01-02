import Foundation
import Testing
@testable import AntigravityData

struct ChatSyncTransitionPolicyTests {
    private let cascadeId = "cas-sync-transition-demo"

    private func makeUserStep(index: Int, text: String = "Synthetic prompt") -> CascadeStep {
        CascadeStep(
            cascadeId: cascadeId,
            stepIndex: index,
            type: .userInput,
            status: .done,
            createdAt: Date(timeIntervalSince1970: 1_700_000_000 + Double(index)),
            userInput: text
        )
    }

    private func makeReplyStep(index: Int, response: String, thinking: String? = nil) -> CascadeStep {
        CascadeStep(
            cascadeId: cascadeId,
            stepIndex: index,
            type: .plannerResponse,
            status: .done,
            createdAt: Date(timeIntervalSince1970: 1_700_000_000 + Double(index)),
            plannerResponse: PlannerResponsePayload(
                response: response,
                thinking: thinking
            )
        )
    }

    private func makeToolStep(index: Int) -> CascadeStep {
        CascadeStep(
            cascadeId: cascadeId,
            stepIndex: index,
            type: .runCommand,
            status: .done,
            createdAt: Date(timeIntervalSince1970: 1_700_000_000 + Double(index)),
            runCommand: RunCommandPayload(commandId: "cmd-\(index)", commandLine: "echo ok", cwd: "/Users/dev/demo")
        )
    }

    @Test
    func classifyReturnsColdFadeInWhenFirstContentArrivesOnEmptyCanvas() {
        let mode = ChatTimelineTransitionMode.classify(
            didSwitchCascade: false,
            isInPlaceMigration: false,
            isTopPrepend: false,
            previousContentIds: [],
            newContentIds: ["row-0", "row-1"],
            isAutoScrollPinnedToBottom: true,
            isUserDragging: false,
            isActivelyStreamingTailGrowth: false,
            isVerificationMode: false,
            reduceMotion: false
        )
        #expect(mode == .coldContentFadeIn)
    }

    @Test
    func classifyReturnsTailAppendForOneToFiveNewTailItemsAndBatchDissolveAboveFive() {
        let smallAppend = ChatTimelineTransitionMode.classify(
            didSwitchCascade: false,
            isInPlaceMigration: false,
            isTopPrepend: false,
            previousContentIds: ["row-0", "row-1"],
            newContentIds: ["row-0", "row-1", "row-2", "row-3"],
            isAutoScrollPinnedToBottom: true,
            isUserDragging: false,
            isActivelyStreamingTailGrowth: false,
            isVerificationMode: false,
            reduceMotion: false
        )
        #expect(smallAppend == .tailAppend(insertedIds: ["row-2", "row-3"]))

        let batchAppend = ChatTimelineTransitionMode.classify(
            didSwitchCascade: false,
            isInPlaceMigration: false,
            isTopPrepend: false,
            previousContentIds: ["row-0"],
            newContentIds: ["row-0", "row-1", "row-2", "row-3", "row-4", "row-5", "row-6"],
            isAutoScrollPinnedToBottom: true,
            isUserDragging: false,
            isActivelyStreamingTailGrowth: false,
            isVerificationMode: false,
            reduceMotion: false
        )
        #expect(batchAppend == .batchCrossDissolve)
    }

    @Test
    func classifyEnforcesZeroAnimationRedlines() {
        // Top prepend (history pagination)
        let prepend = ChatTimelineTransitionMode.classify(
            didSwitchCascade: false,
            isInPlaceMigration: false,
            isTopPrepend: true,
            previousContentIds: ["row-10", "row-11"],
            newContentIds: ["row-8", "row-9", "row-10", "row-11"],
            isAutoScrollPinnedToBottom: false,
            isUserDragging: false,
            isActivelyStreamingTailGrowth: false,
            isVerificationMode: false,
            reduceMotion: false
        )
        #expect(prepend == .atomicNoAnimation)

        // Mid-list expansion (evidence group opened in the middle)
        let midInsert = ChatTimelineTransitionMode.classify(
            didSwitchCascade: false,
            isInPlaceMigration: false,
            isTopPrepend: false,
            previousContentIds: ["row-0", "group-1", "row-2"],
            newContentIds: ["row-0", "group-1", "group-1-step-1", "row-2"],
            isAutoScrollPinnedToBottom: true,
            isUserDragging: false,
            isActivelyStreamingTailGrowth: false,
            isVerificationMode: false,
            reduceMotion: false
        )
        #expect(midInsert == .atomicNoAnimation)

        // Streaming tick, Reduce Motion, verification mode, unpinned history reading, dragging
        let streaming = ChatTimelineTransitionMode.classify(
            didSwitchCascade: false,
            isInPlaceMigration: false,
            isTopPrepend: false,
            previousContentIds: ["row-0"],
            newContentIds: ["row-0", "row-1"],
            isAutoScrollPinnedToBottom: true,
            isUserDragging: false,
            isActivelyStreamingTailGrowth: true,
            isVerificationMode: false,
            reduceMotion: false
        )
        let reduced = ChatTimelineTransitionMode.classify(
            didSwitchCascade: false,
            isInPlaceMigration: false,
            isTopPrepend: false,
            previousContentIds: ["row-0"],
            newContentIds: ["row-0", "row-1"],
            isAutoScrollPinnedToBottom: true,
            isUserDragging: false,
            isActivelyStreamingTailGrowth: false,
            isVerificationMode: false,
            reduceMotion: true
        )
        let verification = ChatTimelineTransitionMode.classify(
            didSwitchCascade: false,
            isInPlaceMigration: false,
            isTopPrepend: false,
            previousContentIds: [],
            newContentIds: ["row-0"],
            isAutoScrollPinnedToBottom: true,
            isUserDragging: false,
            isActivelyStreamingTailGrowth: false,
            isVerificationMode: true,
            reduceMotion: false
        )
        let unpinned = ChatTimelineTransitionMode.classify(
            didSwitchCascade: false,
            isInPlaceMigration: false,
            isTopPrepend: false,
            previousContentIds: ["row-0"],
            newContentIds: ["row-0", "row-1"],
            isAutoScrollPinnedToBottom: false,
            isUserDragging: false,
            isActivelyStreamingTailGrowth: false,
            isVerificationMode: false,
            reduceMotion: false
        )
        #expect(streaming == .atomicNoAnimation)
        #expect(reduced == .atomicNoAnimation)
        #expect(verification == .atomicNoAnimation)
        #expect(unpinned == .atomicNoAnimation)
    }

    @Test
    func unreadTailCounterCountsOnlyReadableTailMessagesAndIgnoresToolsAndPrepends() {
        let initial = [
            makeUserStep(index: 10, text: "Check sync flicker"),
            makeReplyStep(index: 11, response: "", thinking: "Inspecting code...")
        ]
        let updated = [
            // Older prepended history step must NOT count as unread tail message
            makeUserStep(index: 5, text: "Earlier message"),
            makeUserStep(index: 10, text: "Check sync flicker"),
            // Same trailing index whose prose just materialized counts as 1
            makeReplyStep(index: 11, response: "Found 4 root causes.", thinking: "Inspecting code..."),
            // Internal tool call must NOT inflate unread badge
            makeToolStep(index: 12),
            // New tail assistant message counts as +1
            makeReplyStep(index: 13, response: "Ready to implement.")
        ]

        let unpinnedDelta = ChatUnreadTailCounter.computeUnreadTailDelta(
            previousSteps: initial,
            newSteps: updated,
            isPinnedToBottom: false,
            isSameCascade: true
        )
        #expect(unpinnedDelta == 2)

        let pinnedDelta = ChatUnreadTailCounter.computeUnreadTailDelta(
            previousSteps: initial,
            newSteps: updated,
            isPinnedToBottom: true,
            isSameCascade: true
        )
        #expect(pinnedDelta == 0)

        let switchedDelta = ChatUnreadTailCounter.computeUnreadTailDelta(
            previousSteps: initial,
            newSteps: updated,
            isPinnedToBottom: false,
            isSameCascade: false
        )
        #expect(switchedDelta == 0)
    }

    @Test
    func unreadBadgeLabelFormatsLocalizedCountsWithNinePlusCap() {
        #expect(ChatUnreadTailCounter.formattedBadgeLabel(count: 0, isChinese: false) == nil)
        #expect(ChatUnreadTailCounter.formattedBadgeLabel(count: 1, isChinese: false) == "1 new")
        #expect(ChatUnreadTailCounter.formattedBadgeLabel(count: 12, isChinese: false) == "9+ new")
        #expect(ChatUnreadTailCounter.formattedBadgeLabel(count: 2, isChinese: true) == "2 条新消息")
        #expect(ChatUnreadTailCounter.formattedBadgeLabel(count: 10, isChinese: true) == "9+ 条新消息")
    }

    @Test
    func tailAppendDefersPreCommitSnapOnlyWhenGlidingWithoutRefreshSettle() {
        let append = ChatTimelineTransitionMode.tailAppend(insertedIds: ["row-2"])
        #expect(append.shouldDeferPreCommitBottomSnap(shouldSnapToBottomAfterApply: true, isRefreshControlSettling: false))
        #expect(!append.shouldDeferPreCommitBottomSnap(shouldSnapToBottomAfterApply: true, isRefreshControlSettling: true))
        #expect(!append.shouldDeferPreCommitBottomSnap(shouldSnapToBottomAfterApply: false, isRefreshControlSettling: false))

        #expect(!ChatTimelineTransitionMode.atomicNoAnimation.shouldDeferPreCommitBottomSnap(shouldSnapToBottomAfterApply: true, isRefreshControlSettling: false))
        #expect(!ChatTimelineTransitionMode.batchCrossDissolve.shouldDeferPreCommitBottomSnap(shouldSnapToBottomAfterApply: true, isRefreshControlSettling: false))
        #expect(!ChatTimelineTransitionMode.coldContentFadeIn.shouldDeferPreCommitBottomSnap(shouldSnapToBottomAfterApply: true, isRefreshControlSettling: false))
    }

    @Test
    func steadyStateTailFollowDelegatesToUIKitControllerInsteadOfDoubleSnapping() {
        #expect(
            ChatTimelineTransitionMode.shouldDelegateTailFollowToUIKitController(
                hasUIKitTimelineController: true,
                isStaticFixture: false,
                didBackfillHistoryPrepend: false,
                hasSettledInitialScroll: true
            )
        )
        // Must NOT delegate when falling back to SwiftUI ScrollView, static fixture, initial settle, or history backfill.
        #expect(
            !ChatTimelineTransitionMode.shouldDelegateTailFollowToUIKitController(
                hasUIKitTimelineController: false,
                isStaticFixture: false,
                didBackfillHistoryPrepend: false,
                hasSettledInitialScroll: true
            )
        )
        #expect(
            !ChatTimelineTransitionMode.shouldDelegateTailFollowToUIKitController(
                hasUIKitTimelineController: true,
                isStaticFixture: true,
                didBackfillHistoryPrepend: false,
                hasSettledInitialScroll: true
            )
        )
        #expect(
            !ChatTimelineTransitionMode.shouldDelegateTailFollowToUIKitController(
                hasUIKitTimelineController: true,
                isStaticFixture: false,
                didBackfillHistoryPrepend: true,
                hasSettledInitialScroll: true
            )
        )
        #expect(
            !ChatTimelineTransitionMode.shouldDelegateTailFollowToUIKitController(
                hasUIKitTimelineController: true,
                isStaticFixture: false,
                didBackfillHistoryPrepend: false,
                hasSettledInitialScroll: false
            )
        )
    }

    @Test
    func topRoomInsetReturnsZeroWhenUnmeasuredOrEmptyToPreventBlankViewportDeadlock() {
        // Unmeasured contentSize (`0`) with non-empty items must never inflate top inset to full viewport height.
        #expect(
            ChatTimelineViewportPolicy.topRoomInset(
                hasItems: true,
                boundsHeight: 760,
                contentHeight: 0,
                bottomInset: 0,
                safeTopInset: 59
            ) == 0
        )
        #expect(
            ChatTimelineViewportPolicy.topRoomInset(
                hasItems: true,
                boundsHeight: 0,
                contentHeight: 300,
                bottomInset: 0,
                safeTopInset: 59
            ) == 0
        )
        #expect(
            ChatTimelineViewportPolicy.topRoomInset(
                hasItems: false,
                boundsHeight: 760,
                contentHeight: 300,
                bottomInset: 0,
                safeTopInset: 59
            ) == 0
        )
        // Measured short conversation pushes down cleanly.
        #expect(
            ChatTimelineViewportPolicy.topRoomInset(
                hasItems: true,
                boundsHeight: 760,
                contentHeight: 300,
                bottomInset: 0,
                safeTopInset: 59
            ) == 401
        )
        // Measured long conversation returns negative room (clamped to topContentInset by caller).
        #expect(
            ChatTimelineViewportPolicy.topRoomInset(
                hasItems: true,
                boundsHeight: 760,
                contentHeight: 2400,
                bottomInset: 0,
                safeTopInset: 59
            ) < 0
        )
    }

    @Test
    func blankViewportRecoveryDetectsZeroVisibleItemsZeroContentSizeAlphaDropAndStrandedOffset() {
        // Healthy mounted viewport does not trigger recovery.
        #expect(
            !ChatTimelineViewportPolicy.needsBlankViewportRecovery(
                hasItems: true,
                isAttachedToWindow: true,
                boundsHeight: 760,
                contentHeight: 2400,
                visibleItemCount: 8,
                contentOffsetY: 1640,
                minOffsetY: -113,
                maxOffsetY: 1640,
                collectionAlpha: 1
            )
        )
        // Detached or empty timelines do not trigger recovery.
        #expect(
            !ChatTimelineViewportPolicy.needsBlankViewportRecovery(
                hasItems: true,
                isAttachedToWindow: false,
                boundsHeight: 760,
                contentHeight: 0,
                visibleItemCount: 0,
                contentOffsetY: -760,
                minOffsetY: -113,
                maxOffsetY: 0,
                collectionAlpha: 1
            )
        )
        #expect(
            !ChatTimelineViewportPolicy.needsBlankViewportRecovery(
                hasItems: false,
                isAttachedToWindow: true,
                boundsHeight: 760,
                contentHeight: 0,
                visibleItemCount: 0,
                contentOffsetY: 0,
                minOffsetY: 0,
                maxOffsetY: 0,
                collectionAlpha: 1
            )
        )
        // Zero visible cells while non-empty triggers recovery.
        #expect(
            ChatTimelineViewportPolicy.needsBlankViewportRecovery(
                hasItems: true,
                isAttachedToWindow: true,
                boundsHeight: 760,
                contentHeight: 2400,
                visibleItemCount: 0,
                contentOffsetY: 1640,
                minOffsetY: -113,
                maxOffsetY: 1640,
                collectionAlpha: 1
            )
        )
        // Unmeasured content height while non-empty triggers recovery.
        #expect(
            ChatTimelineViewportPolicy.needsBlankViewportRecovery(
                hasItems: true,
                isAttachedToWindow: true,
                boundsHeight: 760,
                contentHeight: 0,
                visibleItemCount: 1,
                contentOffsetY: 0,
                minOffsetY: -113,
                maxOffsetY: 0,
                collectionAlpha: 1
            )
        )
        // Interrupted alpha drop triggers recovery.
        #expect(
            ChatTimelineViewportPolicy.needsBlankViewportRecovery(
                hasItems: true,
                isAttachedToWindow: true,
                boundsHeight: 760,
                contentHeight: 2400,
                visibleItemCount: 6,
                contentOffsetY: 1640,
                minOffsetY: -113,
                maxOffsetY: 1640,
                collectionAlpha: 0
            )
        )
        // Stranded contentOffset above minOffsetY triggers recovery.
        #expect(
            ChatTimelineViewportPolicy.needsBlankViewportRecovery(
                hasItems: true,
                isAttachedToWindow: true,
                boundsHeight: 760,
                contentHeight: 2400,
                visibleItemCount: 1,
                contentOffsetY: -760,
                minOffsetY: -113,
                maxOffsetY: 1640,
                collectionAlpha: 1
            )
        )
    }

    @Test
    @MainActor
    func dismissSheetAndNavigateDefersRouteUntilOnDismissAndNavigatesImmediatelyWithoutSheet() {
        let store = AntigravitySessionStore(
            activeHost: RemoteHostInstance(
                instanceId: "test-sheet-route-seq",
                hostname: "Dev Mac",
                channel: .cloudRelay,
                endpointURL: URL(string: "https://example.invalid/r/test-sheet-route-seq")!,
                isOnline: true
            ),
            createInitialRPCClient: false
        )
        store.activeCascadeId = "cas-seq"
        store.activeRoute = .cascadeChat("cas-seq")
        store.presentedSheet = .conversationOverview

        // Defers push until sheet dismissal completes.
        store.dismissSheetAndNavigate(to: .turnDiffReview)
        #expect(store.presentedSheet == nil)
        #expect(store.activeRoute == .cascadeChat("cas-seq"))
        #expect(store.pendingRouteAfterSheetDismiss == .turnDiffReview)

        // Opening another sheet before commit cancels stale pending navigation.
        store.presentedSheet = .activityCenter(initialTab: nil, initialTaskId: nil)
        #expect(store.pendingRouteAfterSheetDismiss == nil)

        // Queue again and commit via onDismiss.
        store.dismissSheetAndNavigate(to: .turnDiffReview)
        #expect(store.presentedSheet == nil)
        store.commitPendingRouteAfterSheetDismiss()
        #expect(store.activeRoute == .turnDiffReview)
        #expect(store.pendingRouteAfterSheetDismiss == nil)

        // Without an open sheet, navigates immediately.
        store.dismissSheetAndNavigate(to: .chatAndComposer)
        #expect(store.activeRoute == .cascadeChat("cas-seq"))
        #expect(store.pendingRouteAfterSheetDismiss == nil)
    }
}
