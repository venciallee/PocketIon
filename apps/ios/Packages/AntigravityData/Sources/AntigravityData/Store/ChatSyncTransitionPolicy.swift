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
}

/// Board 154 hysteresis rules for the chat top floating sync pill (`AntigravityFloatingLoadingPill`).
///
/// - When cached messages are already visible, a sync shorter than `Wait.show` remains completely silent;
///   once shown, the pill dwells for at least `Wait.hold` so it never flashes in and out.
/// - When the canvas is empty (cold open) or verification mode is active, the pill shows and
///   dismisses synchronously so the user never stares at an unexplained blank viewport.
public enum ChatFloatingPillHysteresisPolicy: Sendable {
    public static let showDelaySeconds: Double = PocketIonSpec.Wait.show
    public static let minVisibleSeconds: Double = PocketIonSpec.Wait.hold

    public static func shouldDelayShow(
        hasVisibleContent: Bool,
        isVerificationMode: Bool
    ) -> Bool {
        hasVisibleContent && !isVerificationMode
    }

    public static func shouldEnforceMinDwell(
        hasVisibleContent: Bool,
        isVerificationMode: Bool
    ) -> Bool {
        hasVisibleContent && !isVerificationMode
    }

    /// Resolves the synchronous pill to render without waiting for an async hysteresis task.
    /// Cold-open empty canvases and verification mode render `targetPill` immediately so the user
    /// never sees a blank viewport; cached-content syncs defer to `hysteresisDisplayedPill`.
    public static func effectivePill<Pill>(
        targetPill: Pill?,
        hysteresisDisplayedPill: Pill?,
        hasVisibleContent: Bool,
        isVerificationMode: Bool
    ) -> Pill? {
        if !shouldDelayShow(hasVisibleContent: hasVisibleContent, isVerificationMode: isVerificationMode) {
            return targetPill
        }
        return hysteresisDisplayedPill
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
        let prevMaxStepIndex = previousSteps.map(\.stepIndex).max() ?? -1
        let prevReadableIds = Set(readableMessageKeys(in: previousSteps))
        var delta = 0
        for step in newSteps where isReadableConversationalMessage(step) {
            if prevReadableIds.contains(step.displayId) {
                continue
            }
            // Count either brand-new tail steps (`stepIndex > prevMaxStepIndex`) or a previously
            // thinking-only tail planner step whose prose just materialized at `stepIndex == prevMaxStepIndex`.
            if step.stepIndex >= prevMaxStepIndex {
                delta += 1
            }
        }
        return delta
    }

    /// Concise localized label for the expanded scroll-to-bottom capsule.
    public static func formattedBadgeLabel(count: Int, isChinese: Bool) -> String? {
        guard count > 0 else { return nil }
        let display = count > maxDisplayCount ? "\(maxDisplayCount)+" : "\(count)"
        return isChinese ? "\(display) 条新消息" : "\(display) new"
    }
}
