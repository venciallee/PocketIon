import Foundation

/// Classifies surviving items between two `UICollectionViewDiffableDataSource` snapshots into
/// mutually exclusive `reloadIds` and `reconfigureIds`.
///
/// UIKit's `NSDiffableDataSourceSnapshot.reconfigureItems(_:)` asserts
/// (`NSInternalInconsistencyException`) if `cellProvider` dequeues a cell using a different
/// `UICollectionView.CellRegistration` (reuse identifier) than the existing cell at that index
/// path — for example when a live-streaming assistant reply transitions from `.assistantMarkdown`
/// to `.assistantRichEmbed` after emitting `<agent-embed` or a Mermaid block, or when a step
/// enters/leaves `isWaitingForUser` (`.interactiveOrSpecial`). Any surviving item whose
/// `ReuseKind` changed MUST be routed to `reloadItems(_:)` so UIKit replaces the cell cleanly,
/// while same-kind payload updates stay on the fast in-place `reconfigureItems(_:)` path.
public struct CollectionSnapshotChangePlan<ID: Hashable & Sendable>: Equatable, Sendable {
    public let reloadIds: [ID]
    public let reconfigureIds: [ID]

    public var isEmpty: Bool {
        reloadIds.isEmpty && reconfigureIds.isEmpty
    }

    public init(reloadIds: [ID], reconfigureIds: [ID]) {
        self.reloadIds = reloadIds
        self.reconfigureIds = reconfigureIds
    }

    /// Computes disjoint, deduplicated `reloadIds` and `reconfigureIds` for `newIds`.
    ///
    /// - Parameters:
    ///   - newIds: Ordered item identifiers in the incoming snapshot (duplicates follow first-win).
    ///   - previousReuseKindById: Reuse kind used when each surviving item was last applied.
    ///   - newReuseKindById: Reuse kind for each item in the incoming snapshot.
    ///   - hasPayloadChanged: Returns `true` when a surviving same-kind item's payload changed.
    public static func plan<ReuseKind: Equatable>(
        newIds: [ID],
        previousReuseKindById: [ID: ReuseKind],
        newReuseKindById: [ID: ReuseKind],
        hasPayloadChanged: (ID) -> Bool
    ) -> CollectionSnapshotChangePlan<ID> {
        var reloadIds: [ID] = []
        var reconfigureIds: [ID] = []
        var seen: Set<ID> = Set(minimumCapacity: newIds.count)

        for id in newIds {
            guard seen.insert(id).inserted else { continue }
            guard let previousKind = previousReuseKindById[id] else {
                continue
            }
            guard let newKind = newReuseKindById[id] else {
                reloadIds.append(id)
                continue
            }
            if previousKind != newKind {
                reloadIds.append(id)
            } else if hasPayloadChanged(id) {
                reconfigureIds.append(id)
            }
        }

        return CollectionSnapshotChangePlan(
            reloadIds: reloadIds,
            reconfigureIds: reconfigureIds
        )
    }
}
