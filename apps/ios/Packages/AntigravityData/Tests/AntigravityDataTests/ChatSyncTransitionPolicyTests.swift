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
    func floatingPillWaitsAsLongAsTheData() {
        #expect(ChatFloatingPillHysteresisPolicy.showDelaySeconds == PocketIonSpec.Wait.show)
        #expect(ChatFloatingPillHysteresisPolicy.minVisibleSeconds == PocketIonSpec.Wait.hold)
    }

    @Test
    func floatingPillHysteresisOnlyDelaysWhenCachedContentIsVisible() {
        #expect(ChatFloatingPillHysteresisPolicy.shouldDelayShow(hasVisibleContent: true, isVerificationMode: false))
        #expect(ChatFloatingPillHysteresisPolicy.shouldEnforceMinDwell(hasVisibleContent: true, isVerificationMode: false))
        #expect(!ChatFloatingPillHysteresisPolicy.shouldDelayShow(hasVisibleContent: false, isVerificationMode: false))
        #expect(!ChatFloatingPillHysteresisPolicy.shouldEnforceMinDwell(hasVisibleContent: false, isVerificationMode: false))
        #expect(!ChatFloatingPillHysteresisPolicy.shouldDelayShow(hasVisibleContent: true, isVerificationMode: true))

        // Cold open (empty canvas) must show target pill synchronously without waiting on delayed state.
        #expect(
            ChatFloatingPillHysteresisPolicy.effectivePill(
                targetPill: "Loading conversation...",
                hysteresisDisplayedPill: nil,
                hasVisibleContent: false,
                isVerificationMode: false
            ) == "Loading conversation..."
        )
        // Cached content defers to hysteresis state so syncs shorter than `Wait.show` stay silent.
        #expect(
            ChatFloatingPillHysteresisPolicy.effectivePill(
                targetPill: "Syncing latest messages...",
                hysteresisDisplayedPill: nil,
                hasVisibleContent: true,
                isVerificationMode: false
            ) == nil
        )
        #expect(
            ChatFloatingPillHysteresisPolicy.effectivePill(
                targetPill: "Syncing latest messages...",
                hysteresisDisplayedPill: "Syncing latest messages...",
                hasVisibleContent: true,
                isVerificationMode: false
            ) == "Syncing latest messages..."
        )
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
}
