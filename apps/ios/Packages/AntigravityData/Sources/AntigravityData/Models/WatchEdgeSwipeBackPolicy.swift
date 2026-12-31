import Foundation

/// Pure geometry decision for restoring leading-edge swipe-back on pushed watchOS views where
/// `.navigationBarBackButtonHidden(true)` disables the system interactive pop gesture.
public enum WatchEdgeSwipeBackPolicy: Sendable {
    /// Leading-edge band (in points) where a swipe-back gesture may originate.
    public static let edgeWidth: Double = 44
    /// Minimum horizontal travel required to commit a back navigation.
    public static let minimumTravel: Double = 36
    /// Minimum predicted horizontal travel (including flick velocity) to commit.
    public static let minimumPredictedTravel: Double = 44
    /// Maximum vertical-to-horizontal ratio so vertical scroll drags never accidentally pop.
    public static let maxVerticalRatio: Double = 0.7

    public static func shouldPop(
        startX: Double,
        dx: Double,
        dy: Double,
        predictedDx: Double
    ) -> Bool {
        guard startX >= 0, startX <= edgeWidth else { return false }
        guard dx >= minimumTravel, predictedDx >= minimumPredictedTravel else { return false }
        return abs(dy) <= dx * maxVerticalRatio
    }
}
