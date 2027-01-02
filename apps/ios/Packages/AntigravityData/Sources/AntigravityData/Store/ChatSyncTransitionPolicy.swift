import Foundation

/// Scenario-tiered timeline transition classification for `CascadeChatViewController`.
///
/// Separates smooth tail-sync / cold-entry transitions from strict zero-animation redlines
/// (top-prepend history paging, active streaming growth, cascade switch, verification mode,
/// and Reduce Motion) so visual continuity never fights 120Hz scroll inertia or anchor locking.
public enum ChatTimelineTransitionMode: Equatable, Sendable {
    /// Strict 0ms atomic commit (top prepend, cascade switch, streaming delta, Reduce Motion, or verification).
    case atomicNoAnimation
    /// First non-empty content arriving onto an empty canvas: anchor bottom first, then fade in gently.
    case coldContentFadeIn
    /// 1...5 newly appended tail rows while pinned to bottom: GPU-only fade+rise on new cells + smooth scroll glide.
    case tailAppend(insertedIds: [String])
    /// >5 newly appended tail rows while pinned to bottom: single subtle cross-dissolve instead of spring stacking.
    case batchCrossDissolve

    public static let maxIndividualTailAnimatedItems: Int = 5

    public static func classify(
        didSwitchCascade: Bool,
        isInPlaceMigration: Bool,
        isTopPrepend: Bool,
        previousContentIds: [String],
        newContentIds: [String],
        isAutoScrollPinnedToBottom: Bool,
        isUserDragging: Bool,
        isActivelyStreamingTailGrowth: Bool,
        isVerificationMode: Bool,
        reduceMotion: Bool
    ) -> ChatTimelineTransitionMode {
        if isVerificationMode || isTopPrepend || isUserDragging {
            return .atomicNoAnimation
        }
        if previousContentIds.isEmpty && !newContentIds.isEmpty {
            return .coldContentFadeIn
        }
        if didSwitchCascade && !isInPlaceMigration {
            return .atomicNoAnimation
        }
        if reduceMotion || !isAutoScrollPinnedToBottom || isActivelyStreamingTailGrowth {
            return .atomicNoAnimation
        }
        guard !previousContentIds.isEmpty, !newContentIds.isEmpty else {
            return .atomicNoAnimation
        }

        // Only animate pure tail appends where the previous prefix stayed anchored at the top.
        let prevSet = Set(previousContentIds)
        let insertedTailIds = newContentIds.filter { !prevSet.contains($0) }
        guard !insertedTailIds.isEmpty else {
            return .atomicNoAnimation
        }

        // Ensure inserted rows are genuinely at the tail (after the last surviving old row),
        // never mid-list evidence group expansions or top prepends.
        let lastSurvivingOldIdx = newContentIds.lastIndex(where: { prevSet.contains($0) }) ?? -1
        let firstInsertedIdx = newContentIds.firstIndex(where: { !prevSet.contains($0) }) ?? 0
        guard firstInsertedIdx > lastSurvivingOldIdx else {
            return .atomicNoAnimation
        }

        if insertedTailIds.count <= maxIndividualTailAnimatedItems {
            return .tailAppend(insertedIds: insertedTailIds)
        }
        return .batchCrossDissolve
    }

    /// True when `ChatTimelineViewController.update` should suppress immediate bottom snapping during
    /// `performWithoutAnimation { layoutIfNeeded() }` so `animateTailAppendTransition` glides smoothly
    /// from the pre-apply `contentOffset.y` to the new bottom edge instead of animating a 0pt no-op.
    public func shouldDeferPreCommitBottomSnap(
        shouldSnapToBottomAfterApply: Bool,
        isRefreshControlSettling: Bool
    ) -> Bool {
        guard shouldSnapToBottomAfterApply, !isRefreshControlSettling else { return false }
        if case .tailAppend = self {
            return true
        }
        return false
    }

    /// True when steady-state tail following should remain exclusively owned by the UIKit
    /// `ChatTimelineViewController` (preventing SwiftUI's `onChange(of: streamingFollowSignature)` from
    /// issuing a redundant unanimated `scrollToBottom` that cancels `.tailAppend` spring glides, fights
    /// turn-end fold anchoring, and doubles `layoutIfNeeded()` work on every streaming chunk).
    public static func shouldDelegateTailFollowToUIKitController(
        hasUIKitTimelineController: Bool,
        isStaticFixture: Bool,
        didBackfillHistoryPrepend: Bool,
        hasSettledInitialScroll: Bool
    ) -> Bool {
        hasUIKitTimelineController
            && !isStaticFixture
            && !didBackfillHistoryPrepend
            && hasSettledInitialScroll
    }
}

/// Counts newly arrived readable conversational messages at the tail while the user is reading
/// earlier history (`!isAutoScrollPinnedToBottom`), ignoring internal tool-call / thinking steps
/// so the scroll-to-bottom capsule never inflates with noisy step counts.
public enum ChatUnreadTailCounter: Sendable {
    public static let maxDisplayCount: Int = 9

    public static func isReadableConversationalMessage(_ step: CascadeStep) -> Bool {
        switch step.type {
        case .userInput:
            let text = step.userInput?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
            return !text.isEmpty || !step.attachedMedia.isEmpty || !step.attachedMentions.isEmpty
        case .plannerResponse, .notifyUser:
            let prose = step.plannerResponse?.response.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
            return !prose.isEmpty
        case .errorMessage:
            return true
        default:
            return step.isErrorMessageStep || step.showsStepError
        }
    }

    /// Stable IDs of readable conversational messages currently present in `steps`.
    public static func readableMessageKeys(in steps: [CascadeStep]) -> [String] {
        steps.compactMap { step in
            isReadableConversationalMessage(step) ? step.displayId : nil
        }
    }

    /// Computes how many new readable tail messages arrived between `previousSteps` and `newSteps`.
    /// Returns `0` when pinned to bottom, switching conversations, or prepending older history.
    public static func computeUnreadTailDelta(
        previousSteps: [CascadeStep],
        newSteps: [CascadeStep],
        isPinnedToBottom: Bool,
        isSameCascade: Bool
    ) -> Int {
        guard isSameCascade, !isPinnedToBottom, !previousSteps.isEmpty, !newSteps.isEmpty else {
            return 0
        }
        let prevMaxStepIndex = previousSteps.lazy.map(\.stepIndex).max() ?? -1
        // Count either brand-new tail steps (`stepIndex > prevMaxStepIndex`) or a previously
        // thinking-only tail planner step whose prose just materialized at `stepIndex == prevMaxStepIndex`.
        // The index comes first: this runs for every piece of a streamed answer, and reading all messages is dear.
        return newSteps.lazy.filter { step in
            step.stepIndex >= prevMaxStepIndex
                && isReadableConversationalMessage(step)
                && !previousSteps.reversed().contains {
                    $0.displayId == step.displayId && isReadableConversationalMessage($0)
                }
        }.count
    }

    /// Concise localized label for the expanded scroll-to-bottom capsule.
    public static func formattedBadgeLabel(count: Int, isChinese: Bool) -> String? {
        guard count > 0 else { return nil }
        let display = count > maxDisplayCount ? "\(maxDisplayCount)+" : "\(count)"
        return isChinese ? "\(display) 条新消息" : "\(display) new"
    }
}

/// Pure viewport geometry and blank-screen recovery policy for `ChatTimelineViewController`.
///
/// Guards against two UIKit `UICollectionView` blank-viewport hazards:
/// 1. Computing short-conversation top room before `contentSize.height` has been measured (`<= 0.5`),
///    which otherwise inflates `contentInset.top` to the full viewport height and pushes `contentOffset.y`
///    above `y = 0` so zero cells intersect `collectionView.bounds`.
/// 2. Returning early on the `renderFingerprint` fast-path (or after returning from a pushed screen / sheet)
///    when the mounted collection view has non-empty items yet zero visible cells, unmeasured content size,
///    or an out-of-range scroll offset.
public enum ChatTimelineViewportPolicy: Sendable {
    public static func topRoomInset(
        hasItems: Bool,
        boundsHeight: Double,
        contentHeight: Double,
        bottomInset: Double,
        safeTopInset: Double
    ) -> Double {
        guard hasItems,
              boundsHeight.isFinite, boundsHeight > 0.5,
              contentHeight.isFinite, contentHeight > 0.5,
              bottomInset.isFinite, safeTopInset.isFinite else {
            return 0
        }
        return boundsHeight - bottomInset - contentHeight - safeTopInset
    }

    public static func needsBlankViewportRecovery(
        hasItems: Bool,
        isAttachedToWindow: Bool,
        boundsHeight: Double,
        contentHeight: Double,
        visibleItemCount: Int,
        contentOffsetY: Double,
        minOffsetY: Double,
        maxOffsetY: Double,
        collectionAlpha: Double
    ) -> Bool {
        guard hasItems, isAttachedToWindow, boundsHeight.isFinite, boundsHeight > 0.5 else {
            return false
        }
        if !collectionAlpha.isFinite || collectionAlpha < 0.99 {
            return true
        }
        if !contentHeight.isFinite || contentHeight <= 0.5 {
            return true
        }
        if visibleItemCount == 0 {
            return true
        }
        if !contentOffsetY.isFinite || !minOffsetY.isFinite || !maxOffsetY.isFinite {
            return true
        }
        let lowerBound = min(minOffsetY, maxOffsetY)
        let upperBound = max(minOffsetY, maxOffsetY)
        return contentOffsetY < lowerBound - 1.0 || contentOffsetY > upperBound + 1.0
    }
}
