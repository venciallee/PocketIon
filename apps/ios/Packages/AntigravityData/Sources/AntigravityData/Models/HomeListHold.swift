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
