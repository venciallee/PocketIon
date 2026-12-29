import Foundation

/// Which rows a Home list shows while one of its two buttons is at work.
///
/// The store takes an approved (or read) conversation out of its list at once. The picture keeps the
/// row in its place until the whole list leaves, so nothing jumps under the finger.
public enum HomeListHold {
    /// The ids to show, in order.
    /// - Parameters:
    ///   - held: the list as it stood when the button was tapped.
    ///   - live: the list as the store has it now.
    ///   - kept: ids of `held` that stay although the store already took them out.
    /// - Returns: `held` in its old order without the rows that left for another reason, then
    ///   whatever is new in `live`.
    public static func displayOrder(held: [String], live: [String], kept: Set<String>) -> [String] {
        guard !held.isEmpty, !kept.isEmpty else { return live }
        let liveIds = Set(live)
        var shown = Set<String>()
        var order: [String] = []
        order.reserveCapacity(max(held.count, live.count))
        for id in held where liveIds.contains(id) || kept.contains(id) {
            if shown.insert(id).inserted { order.append(id) }
        }
        for id in live where shown.insert(id).inserted {
            order.append(id)
        }
        return order
    }
}

/// Lifecycle gate for Home's Approve button and retry batches.
///
/// Tracks the active button batch and invalidates prior batches when the host scope changes or the
/// Home view disappears so `isBatchInFlight` and `isBatchOnScreen` can never remain stuck disabled
/// across host switches, view transitions, or cancelled tasks.
public struct HomeApproveBatchGate: Sendable, Equatable {
    public private(set) var currentBatch: Int = 0
    public private(set) var clearedBatch: Int = 0
    public private(set) var activeButtonBatch: Int? = nil
    public private(set) var isBatchInFlight: Bool = false
    public private(set) var isBatchOnScreen: Bool = false

    public init() {}

    public mutating func beginBatch() -> Int {
        currentBatch += 1
        activeButtonBatch = currentBatch
        isBatchInFlight = true
        isBatchOnScreen = true
        return currentBatch
    }

    public mutating func beginRetry() -> Int {
        currentBatch += 1
        return currentBatch
    }

    public func isCurrent(_ batch: Int) -> Bool {
        batch > clearedBatch
    }

    public func isCurrentButtonBatch(_ batch: Int) -> Bool {
        batch > clearedBatch && activeButtonBatch == batch
    }

    @discardableResult
    public mutating func endRequests(batch: Int) -> Bool {
        guard isCurrentButtonBatch(batch) else { return false }
        isBatchInFlight = false
        return true
    }

    @discardableResult
    public mutating func finishLeaving(batch: Int, isButtonBatch: Bool) -> Bool {
        guard isCurrent(batch) else { return false }
        if isButtonBatch, activeButtonBatch == batch {
            isBatchOnScreen = false
            isBatchInFlight = false
            activeButtonBatch = nil
        }
        return true
    }

    /// Safety net when a batch task exits early (e.g. cancellation) without calling `finishLeaving`.
    public mutating func finishIfStuck(batch: Int) {
        guard activeButtonBatch == batch else { return }
        isBatchInFlight = false
        isBatchOnScreen = false
        activeButtonBatch = nil
    }

    /// Invalidates all prior batches on host switch or view disappearance.
    public mutating func resetForScopeOrViewChange() {
        clearedBatch = currentBatch
        activeButtonBatch = nil
        isBatchInFlight = false
        isBatchOnScreen = false
    }
}
