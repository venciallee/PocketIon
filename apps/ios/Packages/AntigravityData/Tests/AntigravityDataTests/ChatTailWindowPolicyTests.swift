import Foundation
import Observation
import Testing
@testable import AntigravityData

struct ChatTailWindowPolicyTests {
    @Test
    func initialOpenSlicesLastPageAndAppendsNeverEvictTopItem() {
        let initialIds = (0..<80).map { "item-\($0)" }
        let initial = ChatTailWindowPolicy.resolve(
            itemIds: initialIds,
            anchoredTopItemId: nil,
            anchoredHiddenPrefixCount: 0,
            previousTotalCount: 0,
            pageSize: 60,
            disableWindowing: false
        )
        #expect(initial.hiddenPrefixCount == 20)
        #expect(initial.nextAnchoredTopItemId == "item-20")
        #expect(initial.nextAnchoredHiddenPrefixCount == 20)
        #expect(!initial.didBackfillHistoryPrepend)

        // User sends a message + assistant streams 15 new items at the tail.
        let afterSendIds = (0..<96).map { "item-\($0)" }
        let afterSend = ChatTailWindowPolicy.resolve(
            itemIds: afterSendIds,
            anchoredTopItemId: initial.nextAnchoredTopItemId,
            anchoredHiddenPrefixCount: initial.nextAnchoredHiddenPrefixCount,
            previousTotalCount: initialIds.count,
            pageSize: 60,
            disableWindowing: false
        )
        #expect(afterSend.hiddenPrefixCount == 20)
        #expect(afterSend.nextAnchoredTopItemId == "item-20")
        #expect(afterSend.nextAnchoredHiddenPrefixCount == 20)
        #expect(!afterSend.didBackfillHistoryPrepend)
    }

    @Test
    func historyBackfillPrependReanchorsToTailAndFlagsBackfill() {
        let optimisticOnly = ["cas-1-80-user"]
        let initial = ChatTailWindowPolicy.resolve(
            itemIds: optimisticOnly,
            anchoredTopItemId: nil,
            anchoredHiddenPrefixCount: 0,
            previousTotalCount: 0,
            pageSize: 60,
            disableWindowing: false
        )
        #expect(initial.hiddenPrefixCount == 0)
        #expect(initial.nextAnchoredTopItemId == "cas-1-80-user")
        #expect(!initial.didBackfillHistoryPrepend)

        let hydrated = (0..<80).map { "cas-1-\($0)-assistant" } + ["cas-1-80-user"]
        let afterBackfill = ChatTailWindowPolicy.resolve(
            itemIds: hydrated,
            anchoredTopItemId: initial.nextAnchoredTopItemId,
            anchoredHiddenPrefixCount: initial.nextAnchoredHiddenPrefixCount,
            previousTotalCount: optimisticOnly.count,
            pageSize: 60,
            disableWindowing: false
        )
        #expect(afterBackfill.didBackfillHistoryPrepend)
        #expect(afterBackfill.hiddenPrefixCount == 21)
        #expect(afterBackfill.nextAnchoredTopItemId == "cas-1-21-assistant")
    }

    @Test
    func historyBackfillAbovePopulatedViewportPreservesAnchorWithoutJump() {
        let initialTail = (60..<80).map { "cas-1-\($0)-assistant" }
        let initial = ChatTailWindowPolicy.resolve(
            itemIds: initialTail,
            anchoredTopItemId: nil,
            anchoredHiddenPrefixCount: 0,
            previousTotalCount: 0,
            pageSize: 60,
            disableWindowing: false
        )
        #expect(initial.hiddenPrefixCount == 0)
        #expect(initial.nextAnchoredTopItemId == "cas-1-60-assistant")

        // Full earlier history (60 items) backfills above an already populated 20-item viewport.
        let hydrated = (0..<80).map { "cas-1-\($0)-assistant" }
        let afterBackfill = ChatTailWindowPolicy.resolve(
            itemIds: hydrated,
            anchoredTopItemId: initial.nextAnchoredTopItemId,
            anchoredHiddenPrefixCount: initial.nextAnchoredHiddenPrefixCount,
            previousTotalCount: initialTail.count,
            pageSize: 60,
            disableWindowing: false
        )
        #expect(!afterBackfill.didBackfillHistoryPrepend)
        #expect(afterBackfill.hiddenPrefixCount == 60)
        #expect(afterBackfill.nextAnchoredTopItemId == "cas-1-60-assistant")
        #expect(afterBackfill.nextAnchoredHiddenPrefixCount == 60)
    }

    @Test
    @MainActor
    func composerDraftPersistenceCoalescesKeystrokesAndFlushesOnSwitch() {
        let prefs = InMemoryPreferencesStore()
        let store = AntigravitySessionStore.makeLiveStore(preferencesStore: prefs)
        store.activeCascadeId = "cas-alpha"

        // Rapid keystrokes update in-memory draft immediately without synchronous UserDefaults JSON writes.
        store.composerDraftText = "H"
        store.composerDraftText = "He"
        store.composerDraftText = "Hello"
        #expect(store.savedDraft(forCascadeId: "cas-alpha") == "Hello")
        #expect(prefs.string(forKey: AntigravitySessionStore.composerDraftsDefaultsKey) == nil)

        // Switching conversations synchronously flushes the debounced draft to preferences.
        store.activeCascadeId = "cas-beta"
        let persistedRaw = prefs.string(forKey: AntigravitySessionStore.composerDraftsDefaultsKey)
        #expect(persistedRaw != nil)
        #expect(persistedRaw?.contains("Hello") == true)

        // Clearing a draft flushes immediately without waiting for debounce.
        store.activeCascadeId = "cas-alpha"
        store.composerDraftText = ""
        #expect(prefs.string(forKey: AntigravitySessionStore.composerDraftsDefaultsKey) == nil)
    }

    @Test
    func expandOlderPagePullsAnchorEarlierAndKeepsItStableAcrossTailAppends() {
        let ids = (0..<140).map { "item-\($0)" }
        let expanded1 = ChatTailWindowPolicy.expandOlderPage(
            itemIds: ids,
            currentHiddenPrefixCount: 80,
            pageSize: 60
        )
        #expect(expanded1.hiddenPrefixCount == 20)
        #expect(expanded1.anchoredTopItemId == "item-20")

        let expanded2 = ChatTailWindowPolicy.expandOlderPage(
            itemIds: ids,
            currentHiddenPrefixCount: expanded1.hiddenPrefixCount,
            pageSize: 60
        )
        #expect(expanded2.hiddenPrefixCount == 0)
        #expect(expanded2.anchoredTopItemId == "item-0")

        let afterAppend = ChatTailWindowPolicy.resolve(
            itemIds: ids + ["item-140", "item-141"],
            anchoredTopItemId: expanded2.anchoredTopItemId,
            anchoredHiddenPrefixCount: expanded2.hiddenPrefixCount,
            previousTotalCount: ids.count,
            pageSize: 60,
            disableWindowing: false
        )
        #expect(afterAppend.hiddenPrefixCount == 0)
        #expect(afterAppend.nextAnchoredTopItemId == "item-0")
    }

    @Test
    func revertShrinkingListReanchorsGracefully() {
        let fullIds = (0..<90).map { "item-\($0)" }
        let revertedIds = (0..<25).map { "item-\($0)" }
        let resolved = ChatTailWindowPolicy.resolve(
            itemIds: revertedIds,
            anchoredTopItemId: "item-30",
            anchoredHiddenPrefixCount: 30,
            previousTotalCount: fullIds.count,
            pageSize: 60,
            disableWindowing: false
        )
        #expect(resolved.hiddenPrefixCount == 0)
        #expect(resolved.nextAnchoredTopItemId == "item-0")
        #expect(!resolved.didBackfillHistoryPrepend)
    }

    @Test
    @MainActor
    func cachedEmbedResourceIsSynchronouslyReadableForFrameZeroSeeding() {
        let store = AntigravitySessionStore.makeESDDVerificationStore()
        let pngData = Data([0x89, 0x50, 0x4E, 0x47])
        let resource = ResolvedEmbedResource(
            uri: "file:///Users/dev/demo-repo/screenshots/preview.png",
            normalizedPath: "/Users/dev/demo-repo/screenshots/preview.png",
            mimeType: "image/png",
            textContent: nil,
            binaryData: pngData,
            source: .remoteHost
        )
        store.storeResolvedEmbedInCache(resource)

        let hit = store.cachedEmbedResource(for: "file:///Users/dev/demo-repo/screenshots/preview.png")
        #expect(hit?.binaryData == pngData)
        #expect(hit?.mimeType == "image/png")
    }

    @Test
    func markdownInlineFastPathSkipsPillTextKitForPlainAndRichTextWithoutPills() {
        let plainParagraph = AntigravityMarkdownParser.parse("Hello **bold** *italic* [docs](https://example.com) ~~old~~.")
        if case .paragraph(_, let inlines) = plainParagraph.first {
            #expect(!MarkdownInline.requiresPillLayoutManager(inlines))
            let cache: [[MarkdownInline]: Int] = [inlines: 1]
            #expect(cache[inlines] == 1)
        } else {
            Issue.record("Expected paragraph block")
        }

        let codeParagraph = AntigravityMarkdownParser.parse("Run `swift test` to verify.")
        if case .paragraph(_, let inlines) = codeParagraph.first {
            #expect(MarkdownInline.requiresPillLayoutManager(inlines))
        } else {
            Issue.record("Expected paragraph block with inline code")
        }

        let nestedCodeLink = AntigravityMarkdownParser.parse("Open **[`App.swift`](file:///Users/dev/demo/App.swift)** now.")
        if case .paragraph(_, let inlines) = nestedCodeLink.first {
            #expect(MarkdownInline.requiresPillLayoutManager(inlines))
        } else {
            Issue.record("Expected paragraph block with nested inline code")
        }

        let kbdParagraph = AntigravityMarkdownParser.parse("Press <kbd>Cmd</kbd> to search.")
        if case .paragraph(_, let inlines) = kbdParagraph.first {
            #expect(MarkdownInline.requiresPillLayoutManager(inlines))
        } else {
            Issue.record("Expected paragraph block with keyboard key")
        }
    }

    @Test
    func topPrependAnchorIgnoresMidListEvidenceGroupExpansionAndAnchorsTrueTopPrepend() {
        let beforeExpand = ["user-1", "group-1", "assistant-1", "user-2", "assistant-2"]
        let expandedSteps = (0..<16).map { "group-1-step-\($0)" }
        let afterExpand = ["user-1", "group-1"] + expandedSteps + ["assistant-1", "user-2", "assistant-2"]

        // User is scrolled up viewing user-1, group-1, and assistant-1. Expanding group-1 pushes
        // assistant-1 down by +16 indices, but the topmost visible content row (user-1) did NOT move.
        // Anchor MUST be nil so the scroll view never jumps down to chase assistant-1.
        #expect(
            ChatTailWindowPolicy.resolveTopPrependAnchorId(
                previousContentIds: beforeExpand,
                newContentIds: afterExpand,
                visibleOrderedContentIds: ["user-1", "group-1", "assistant-1"],
                isAutoScrollPinnedToBottom: false
            ) == nil
        )

        // Even when the expanded header itself is the topmost visible content row, its index stays unchanged.
        #expect(
            ChatTailWindowPolicy.resolveTopPrependAnchorId(
                previousContentIds: beforeExpand,
                newContentIds: afterExpand,
                visibleOrderedContentIds: ["group-1", "assistant-1"],
                isAutoScrollPinnedToBottom: false
            ) == nil
        )

        // Collapsing an expanded group also returns nil.
        #expect(
            ChatTailWindowPolicy.resolveTopPrependAnchorId(
                previousContentIds: afterExpand,
                newContentIds: beforeExpand,
                visibleOrderedContentIds: ["user-1", "group-1", "group-1-step-0"],
                isAutoScrollPinnedToBottom: false
            ) == nil
        )

        // True top prepend (loading older messages above the viewport) shifts the topmost visible
        // content row downward and MUST anchor it.
        let afterPrepend = ["older-1", "older-2"] + beforeExpand
        #expect(
            ChatTailWindowPolicy.resolveTopPrependAnchorId(
                previousContentIds: beforeExpand,
                newContentIds: afterPrepend,
                visibleOrderedContentIds: ["user-1", "group-1"],
                isAutoScrollPinnedToBottom: false
            ) == "user-1"
        )

        // Single-row top prepend (content-only IDs, excluding removed load-earlier sentinel) still anchors.
        let afterSinglePrepend = ["older-0"] + beforeExpand
        #expect(
            ChatTailWindowPolicy.resolveTopPrependAnchorId(
                previousContentIds: beforeExpand,
                newContentIds: afterSinglePrepend,
                visibleOrderedContentIds: ["user-1", "group-1"],
                isAutoScrollPinnedToBottom: false
            ) == "user-1"
        )

        // Never anchor when pinned to bottom.
        #expect(
            ChatTailWindowPolicy.resolveTopPrependAnchorId(
                previousContentIds: beforeExpand,
                newContentIds: afterPrepend,
                visibleOrderedContentIds: ["user-1", "group-1"],
                isAutoScrollPinnedToBottom: true
            ) == nil
        )
    }

    @Test
    @MainActor
    func timelineInteractionRevisionIncrementsMonotonicallyOnExpandCollapseAndFeedback() {
        let store = AntigravitySessionStore.makeESDDVerificationStore()
        let initial = store.timelineInteractionRevision

        store.toggleEvidenceGroupExpanded(groupId: "g-1")
        #expect(store.timelineInteractionRevision == initial + 1)

        store.toggleEvidenceGroupExpanded(groupId: "g-1")
        #expect(store.timelineInteractionRevision == initial + 2)

        store.revealEarlierEvidenceSteps(groupId: "g-1")
        #expect(store.timelineInteractionRevision == initial + 3)

        store.toggleTerminalOutputExpanded(stepId: "s-1")
        #expect(store.timelineInteractionRevision == initial + 4)

        store.toggleThinkingExpanded(stepId: "s-2")
        #expect(store.timelineInteractionRevision == initial + 5)

        let step = CascadeStep(
            cascadeId: "cas-1",
            stepIndex: 1,
            type: .plannerResponse,
            status: .done,
            createdAt: Date(),
            plannerResponse: PlannerResponsePayload(response: "Done")
        )
        store.toggleStepFeedback(for: step, kind: .positive)
        let afterPositive = store.timelineInteractionRevision
        #expect(afterPositive == initial + 6)
        // Switching positive -> negative keeps dictionary count == 1, yet still bumps revision.
        store.toggleStepFeedback(for: step, kind: .negative)
        #expect(store.timelineInteractionRevision == afterPositive + 1)
    }

    @Test
    @MainActor
    func activeSummaryDoesNotInvalidateObserversWhenUnrelatedSummaryMutates() {
        final class FlagBox: @unchecked Sendable {
            var value = false
        }

        let store = AntigravitySessionStore.makeESDDVerificationStore()
        let activeId = store.activeCascadeId
        #expect(!activeId.isEmpty)
        #expect(store.activeSummary?.cascadeId == activeId)

        let invalidatedOnUnrelated = FlagBox()
        withObservationTracking {
            _ = store.activeSummary
            _ = store.activeSubagentWaitingSteps
        } onChange: {
            invalidatedOnUnrelated.value = true
        }

        // Mutating an unrelated background conversation in `summaries` must NOT invalidate
        // active-chat observers reading `activeSummary` or `activeSubagentWaitingSteps`.
        let unrelated = CascadeSummary(
            cascadeId: "cas-unrelated-bg-update",
            title: "Background task",
            projectSlug: "demo-repo",
            workspaceUri: "file:///Users/dev/demo-repo",
            status: .inProgress,
            stepCount: 4,
            updatedAt: Date()
        )
        store.summaries = store.summaries + [unrelated]
        #expect(!invalidatedOnUnrelated.value)
        #expect(store.activeSummary?.cascadeId == activeId)

        // Updating the active conversation's own summary MUST invalidate observers cleanly.
        let invalidatedOnActive = FlagBox()
        withObservationTracking {
            _ = store.activeSummary
        } onChange: {
            invalidatedOnActive.value = true
        }
        var updated = store.summaries
        if let idx = updated.firstIndex(where: { $0.cascadeId == activeId }) {
            var modified = updated[idx]
            modified.stepCount += 1
            updated[idx] = modified
        }
        store.summaries = updated
        #expect(invalidatedOnActive.value)
        #expect(store.activeSummary?.cascadeId == activeId)

        // Switching `activeCascadeId` updates `activeSummary` immediately.
        store.activeCascadeId = "cas-unrelated-bg-update"
        #expect(store.activeSummary?.cascadeId == "cas-unrelated-bg-update")
    }

    @Test
    func stepPlanOverallStatusAndIsAllDoneMatchSemanticRules() {
        #expect(StepPlanPayload().overallStatus == .pending)
        #expect(!StepPlanPayload().isAllDone)

        let allDone = StepPlanPayload(steps: [
            StepPlanItem(title: "Step 1", status: .done),
            StepPlanItem(title: "Step 2", status: .done),
        ])
        #expect(allDone.overallStatus == .completed)
        #expect(allDone.isAllDone)

        let doneWithSkipped = StepPlanPayload(steps: [
            StepPlanItem(title: "Step 1", status: .done),
            StepPlanItem(title: "Optional step", status: .skipped),
        ])
        #expect(doneWithSkipped.overallStatus == .completed)
        #expect(!doneWithSkipped.isAllDone)

        let failedPlan = StepPlanPayload(steps: [
            StepPlanItem(title: "Step 1", status: .done),
            StepPlanItem(title: "Step 2", status: .failed),
            StepPlanItem(title: "Step 3", status: .inProgress),
        ])
        #expect(failedPlan.overallStatus == .failed)
        #expect(!failedPlan.isAllDone)

        let partialPlan = StepPlanPayload(steps: [
            StepPlanItem(title: "Step 1", status: .done),
            StepPlanItem(title: "Step 2", status: .pending),
        ])
        #expect(partialPlan.overallStatus == .inProgress)
        #expect(!partialPlan.isAllDone)

        let activePlan = StepPlanPayload(steps: [
            StepPlanItem(title: "Step 1", status: .inProgress),
            StepPlanItem(title: "Step 2", status: .pending),
        ])
        #expect(activePlan.overallStatus == .inProgress)
        #expect(!activePlan.isAllDone)

        let pendingOrSkipped = StepPlanPayload(steps: [
            StepPlanItem(title: "Step 1", status: .pending),
            StepPlanItem(title: "Step 2", status: .skipped),
        ])
        #expect(pendingOrSkipped.overallStatus == .pending)
        #expect(!pendingOrSkipped.isAllDone)
    }

    @Test
    func topPrependAnchorFallsBackToNearestSurvivingVisibleRowWhenTopRowDisappears() {
        let before = ["temp-top", "row-a", "row-b", "row-c"]
        // `temp-top` was replaced/re-grouped while older rows were prepended above `row-a`
        let after = ["older-1", "older-2", "row-a", "row-b", "row-c"]

        #expect(
            ChatTailWindowPolicy.resolveTopPrependAnchorId(
                previousContentIds: before,
                newContentIds: after,
                visibleOrderedContentIds: ["temp-top", "row-a", "row-b"],
                isAutoScrollPinnedToBottom: false
            ) == "row-a"
        )

        // If `temp-top` disappeared WITHOUT a top prepend (indices did not shift down), return nil (never jump).
        let afterNoPrepend = ["row-a", "row-b", "row-c"]
        #expect(
            ChatTailWindowPolicy.resolveTopPrependAnchorId(
                previousContentIds: before,
                newContentIds: afterNoPrepend,
                visibleOrderedContentIds: ["temp-top", "row-a", "row-b"],
                isAutoScrollPinnedToBottom: false
            ) == nil
        )
    }

    @Test
    func boundedHiddenSuffixTrimsFarTailUnderLargeHistoryAndRestoresOnScrollDown() {
        // 400 items total, user expanded all the way to hiddenPrefix = 0, reading far above bottom (distance = 4H)
        let trimmedNormal = ChatTailWindowPolicy.boundedHiddenSuffixCount(
            totalItemCount: 400,
            hiddenPrefixCount: 0,
            currentHiddenSuffixCount: 0,
            maxRenderedItems: 240,
            isPinnedToBottom: false,
            distanceFromBottomPts: 3_200,
            viewportHeightPts: 800
        )
        #expect(trimmedNormal == 160) // 400 - 160 = 240 rendered ceiling

        // Under memory pressure (maxRenderedItems = 120), trims more aggressively
        let trimmedPressured = ChatTailWindowPolicy.boundedHiddenSuffixCount(
            totalItemCount: 400,
            hiddenPrefixCount: 0,
            currentHiddenSuffixCount: 0,
            maxRenderedItems: 120,
            isPinnedToBottom: false,
            distanceFromBottomPts: 3_200,
            viewportHeightPts: 800
        )
        #expect(trimmedPressured == 280) // 400 - 280 = 120 rendered ceiling

        // When close to bottom (< 3H), do not trim yet
        let noTrimNearBottom = ChatTailWindowPolicy.boundedHiddenSuffixCount(
            totalItemCount: 400,
            hiddenPrefixCount: 0,
            currentHiddenSuffixCount: 0,
            maxRenderedItems: 240,
            isPinnedToBottom: false,
            distanceFromBottomPts: 1_200,
            viewportHeightPts: 800
        )
        #expect(noTrimNearBottom == 0)

        // When pinned to bottom, suffix is always 0
        #expect(
            ChatTailWindowPolicy.boundedHiddenSuffixCount(
                totalItemCount: 400,
                hiddenPrefixCount: 0,
                currentHiddenSuffixCount: 160,
                maxRenderedItems: 240,
                isPinnedToBottom: true,
                distanceFromBottomPts: 0,
                viewportHeightPts: 800
            ) == 0
        )

        // Scrolling back down smoothly expands newer pages
        #expect(ChatTailWindowPolicy.expandNewerPage(currentHiddenSuffixCount: 160, pageSize: 60) == 100)
        #expect(ChatTailWindowPolicy.expandNewerPage(currentHiddenSuffixCount: 40, pageSize: 60) == 0)
    }

    @Test
    func prependingEarlierHistoryThatShiftsTopEvidenceGroupIdNeverJumpsBackToTailWindow() {
        // Before merge: user expanded all the way to the top (hiddenPrefixCount == 0),
        // with a topmost `Worked for` evidence group keyed at step 528.
        let previousTotal = 95
        var afterIds = (0..<12).map { "earlier-\($0)" }
        afterIds.append("evidence-group-520") // absorbed earlier tool steps; old `evidence-group-528` ID disappeared
        afterIds.append(contentsOf: (1..<previousTotal).map { "item-\($0)" })

        // Active top-reveal merge must stay at the newly prepended top without snapping to last 60 items.
        let resolvedReveal = ChatTailWindowPolicy.resolve(
            itemIds: afterIds,
            anchoredTopItemId: "evidence-group-528",
            anchoredHiddenPrefixCount: 0,
            previousTotalCount: previousTotal,
            pageSize: 60,
            disableWindowing: false,
            revealPrependedPrefix: true
        )
        #expect(resolvedReveal.hiddenPrefixCount == 0)
        #expect(resolvedReveal.nextAnchoredTopItemId == "earlier-0")
        #expect(resolvedReveal.didBackfillHistoryPrepend == false)

        // Even outside an explicit top-reveal window, shifting a top evidence-group ID while
        // already expanded beyond `pageSize` must preserve the top instead of resetting to `count - 60`.
        let resolvedNonReveal = ChatTailWindowPolicy.resolve(
            itemIds: afterIds,
            anchoredTopItemId: "evidence-group-528",
            anchoredHiddenPrefixCount: 0,
            previousTotalCount: previousTotal,
            pageSize: 60,
            disableWindowing: false,
            revealPrependedPrefix: false
        )
        #expect(resolvedNonReveal.hiddenPrefixCount == 12)
        #expect(resolvedNonReveal.nextAnchoredTopItemId == "evidence-group-520")
        #expect(resolvedNonReveal.didBackfillHistoryPrepend == false)
    }
}
