import Foundation

/// What `TurnFoldPolicy.fold` is told about a conversation (`v2-ds-chat-type`, "When a turn ends").
public struct TurnFoldInput: Equatable, Sendable {
    /// Leave the last turn as it is: it is running, or it ended while the reader was in the middle of it.
    public var isTrailingTurnActive: Bool
    /// Up to this step the last turn stays folded as it was (a background task woke the agent).
    public var foldedThroughStepIndex: Int?
    /// Earlier turns that ended while the reader was in the middle of them.
    public var heldTurnKeys: Set<String>

    /// Every turn is over and nothing is held: a conversation nobody has open.
    public static let allFinished = TurnFoldInput()

    public init(
        isTrailingTurnActive: Bool = false,
        foldedThroughStepIndex: Int? = nil,
        heldTurnKeys: Set<String> = []
    ) {
        self.isTrailingTurnActive = isTrailingTurnActive
        self.foldedThroughStepIndex = foldedThroughStepIndex
        self.heldTurnKeys = heldTurnKeys
    }

    func fold(_ items: [CascadeDisplayItem]) -> [CascadeDisplayItem] {
        TurnFoldPolicy.fold(
            items,
            isTrailingTurnActive: isTrailingTurnActive,
            foldedThroughStepIndex: foldedThroughStepIndex,
            heldTurnKeys: heldTurnKeys
        )
    }
}

/// Folded display items together with what they were made from, so the fold runs once per change.
public struct FoldedTimeline: Sendable {
    /// The plain display items (`CascadeDisplayItem.buildDisplayItems`).
    public let source: [CascadeDisplayItem]
    public let input: TurnFoldInput
    /// `source` with finished turns folded; the same array storage when nothing folds.
    public let items: [CascadeDisplayItem]
    /// `items` for the moment the running turn ends, made ahead off the main actor: the fold then lands in the same
    /// update that ends the turn, without work on the main actor.
    private let itemsWhenOver: [CascadeDisplayItem]?

    public init(source: [CascadeDisplayItem], input: TurnFoldInput, preparesEnd: Bool = false) {
        let items = input.fold(source)
        self.init(
            source: source,
            input: input,
            items: items,
            itemsWhenOver: preparesEnd && input.isTrailingTurnActive
                ? TurnFoldInput(heldTurnKeys: input.heldTurnKeys).fold(items)
                : nil
        )
    }

    private init(
        source: [CascadeDisplayItem],
        input: TurnFoldInput,
        items: [CascadeDisplayItem],
        itemsWhenOver: [CascadeDisplayItem]?
    ) {
        self.source = source
        self.input = input
        self.items = items
        self.itemsWhenOver = itemsWhenOver
    }

    /// The same items for a new state. Folds what is folded already, so older turns pass through untouched.
    func refolded(for input: TurnFoldInput) -> FoldedTimeline {
        if input == self.input { return self }
        if let itemsWhenOver, input == TurnFoldInput(heldTurnKeys: self.input.heldTurnKeys) {
            return FoldedTimeline(source: source, input: input, items: itemsWhenOver, itemsWhenOver: nil)
        }
        return FoldedTimeline(source: source, input: input, items: input.fold(items), itemsWhenOver: nil)
    }

    /// O(1): `true` when `source` still is the array `displayItems` holds.
    func isMade(from displayItems: [CascadeDisplayItem]) -> Bool {
        guard source.count == displayItems.count else { return false }
        return source.withUnsafeBufferPointer { a in
            displayItems.withUnsafeBufferPointer { b in a.baseAddress == b.baseAddress }
        }
    }

    /// The timeline after messages were added at the end of `source` (an optimistic send), without folding again.
    /// `nil` when this timeline was not made from `previous`.
    func appendingTail(of displayItems: [CascadeDisplayItem], from previous: [CascadeDisplayItem]) -> FoldedTimeline? {
        guard isMade(from: previous), displayItems.count >= previous.count else { return nil }
        return FoldedTimeline(
            source: displayItems,
            input: input,
            items: items + displayItems[previous.count...],
            itemsWhenOver: nil
        )
    }

    /// O(1) incremental update when only the trailing standalone reply grew in prose/thinking text.
    /// Avoids re-running `TurnFoldPolicy.fold` (twice, including `itemsWhenOver`) over the full
    /// conversation on every streamed chunk while preserving bit-identical output.
    internal func updatingTrailingSingleStep(
        _ updatedStep: CascadeStep,
        previousSource: [CascadeDisplayItem],
        input: TurnFoldInput
    ) -> FoldedTimeline? {
        guard input == self.input,
              isMade(from: previousSource),
              case .single(let oldSourceStep)? = source.last,
              oldSourceStep.stepIndex == updatedStep.stepIndex,
              updatedStep.onlyAddsText(to: oldSourceStep),
              case .single(let oldItemStep)? = items.last,
              oldItemStep.stepIndex == updatedStep.stepIndex else {
            return nil
        }
        var nextSource = source
        nextSource[nextSource.count - 1] = .single(updatedStep)
        var nextItems = items
        nextItems[nextItems.count - 1] = .single(updatedStep)
        let nextItemsWhenOver: [CascadeDisplayItem]?
        if let existingWhenOver = itemsWhenOver,
           case .single(let oldOverStep)? = existingWhenOver.last,
           oldOverStep.stepIndex == updatedStep.stepIndex {
            var copy = existingWhenOver
            copy[copy.count - 1] = .single(updatedStep)
            nextItemsWhenOver = copy
        } else {
            nextItemsWhenOver = nil
        }
        return FoldedTimeline(
            source: nextSource,
            input: input,
            items: nextItems,
            itemsWhenOver: nextItemsWhenOver
        )
    }
}

/// Decides when the turns of the open conversation fold. Pure state, one value for the one open conversation:
///
/// - A turn folds when it ends, unless the reader is in the middle of it (part of its work is open, or the list is
///   scrolled up). Then it stays as it is until the conversation is opened again.
/// - When the agent goes on in a turn that had ended (a background task woke it), what was folded stays folded and the
///   new work shows below; when that ends, there is again one line and the newest answer.
struct TurnFoldTracker: Sendable {
    private(set) var cascadeId = ""
    private(set) var input = TurnFoldInput.allFinished
    /// Grows whenever timelines folded before may be out of date.
    private(set) var generation: UInt64 = 0
    private(set) var isTurnRunning = false
    /// The last turn ended while the reader was in the middle of it: it folds the next time the conversation opens.
    private(set) var isTrailingTurnHeld = false

    /// The reader opens a conversation: nothing is held any more. `shown` is what was folded before, if anything: when
    /// the turn is running, that much of it stays folded.
    mutating func open(cascadeId: String, isTurnRunning: Bool, shown: FoldedTimeline?) {
        self.cascadeId = cascadeId
        self.isTurnRunning = isTurnRunning
        isTrailingTurnHeld = false
        generation &+= 1
        input = TurnFoldInput(isTrailingTurnActive: isTurnRunning)
        if isTurnRunning, let shown {
            input.foldedThroughStepIndex = shown.input.isTrailingTurnActive
                ? shown.input.foldedThroughStepIndex
                : TurnFoldPolicy.trailingTurnLastStepIndex(in: shown.items)
        }
    }

    /// The same conversation got its real id (a local draft was confirmed).
    mutating func migrate(to cascadeId: String) {
        self.cascadeId = cascadeId
    }

    /// The last turn runs, or runs again. Changes nothing on screen: the part that was folded stays folded.
    mutating func turnDidRun(shown: [CascadeDisplayItem]) {
        guard !isTurnRunning else { return }
        isTurnRunning = true
        keepTrailingTurn(as: shown)
    }

    /// The last turn is over: it folds now, or the next time the conversation opens.
    mutating func turnDidEnd(isReaderInTurn: Bool) {
        guard isTurnRunning else { return }
        isTurnRunning = false
        if isReaderInTurn { isTrailingTurnHeld = true }
        if !isTrailingTurnHeld { releaseTrailingTurn() }
    }

    /// Input for the items that replace `shown`. While the reader is in the middle of the last turn, new steps must not
    /// fold it, not even when they start the next turn.
    mutating func inputForNextItems(shown: [CascadeDisplayItem], isReaderInTurn: Bool) -> TurnFoldInput {
        guard isReaderInTurn || isTrailingTurnHeld, !shown.isEmpty else { return input }
        keepTrailingTurn(as: shown)
        var next = input
        if next.foldedThroughStepIndex == nil {
            next.heldTurnKeys.insert(TurnFoldPolicy.trailingTurnKey(in: shown))
        }
        return next
    }

    /// `next` replaces `shown` on screen; `heldTurnKeys` came from `inputForNextItems`. When `next` begins a new turn, the
    /// last one is held for good if the reader was in the middle of it, and what was kept for it no longer applies.
    mutating func didReplace(shown: [CascadeDisplayItem], with next: [CascadeDisplayItem], heldTurnKeys: Set<String>) {
        guard input.isTrailingTurnActive, !shown.isEmpty, Self.beginsTurn(next, after: shown) else { return }
        let key = TurnFoldPolicy.trailingTurnKey(in: shown)
        if heldTurnKeys.contains(key) {
            input.heldTurnKeys.insert(key)
        }
        isTrailingTurnHeld = false
        input.foldedThroughStepIndex = nil
        // The new turn may be over already.
        if !isTurnRunning { releaseTrailingTurn() }
    }

    private mutating func keepTrailingTurn(as shown: [CascadeDisplayItem]) {
        guard !input.isTrailingTurnActive else { return }
        input.isTrailingTurnActive = true
        input.foldedThroughStepIndex = TurnFoldPolicy.trailingTurnLastStepIndex(in: shown)
    }

    private mutating func releaseTrailingTurn() {
        input.isTrailingTurnActive = false
        input.foldedThroughStepIndex = nil
        generation &+= 1
    }

    /// `true` when the last turn of `next` is not the last turn of `shown`. Loading older history can give a turn its
    /// question (`headTurnKey` becomes the real key), and a short tail can lack it: both are still the same turn.
    private static func beginsTurn(_ next: [CascadeDisplayItem], after shown: [CascadeDisplayItem]) -> Bool {
        let nextKey = TurnFoldPolicy.trailingTurnKey(in: next)
        let shownKey = TurnFoldPolicy.trailingTurnKey(in: shown)
        guard nextKey != shownKey, nextKey != TurnFoldPolicy.headTurnKey else { return false }
        guard shownKey == TurnFoldPolicy.headTurnKey,
              let lastShown = TurnFoldPolicy.trailingTurnLastStepIndex(in: shown),
              let question = questionStepIndex(ofLastTurnIn: next) else {
            return true
        }
        return question > lastShown
    }

    /// Step index of the confirmed message that began the last turn, or `nil` when it is not loaded.
    static func questionStepIndex(ofLastTurnIn items: [CascadeDisplayItem]) -> Int? {
        for item in items.reversed() {
            if case .single(let step) = item, step.type == .userInput, !step.isQueuedInOutbox { return step.stepIndex }
        }
        return nil
    }
}
