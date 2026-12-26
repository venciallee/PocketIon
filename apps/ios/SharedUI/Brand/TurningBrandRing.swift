import AntigravityData
import SwiftUI

/// Turns the ring of a mark or a tile, one round after the other: `content` gives the angle to `ringRotation`.
/// With Reduce Motion the ring stands still, then `UsualRingUnderStillMark` says that something works.
///
/// Every round is an animation of its own and starts when the one before has ended. So a ring that has to stop finishes
/// its round and stands where it began, and nothing keeps running when the view goes.
public struct TurningBrandRing<Content: View>: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    private let isTurning: Bool
    private let content: (Angle) -> Content
    @State private var degrees: Double = 0

    public init(isTurning: Bool = true, @ViewBuilder content: @escaping (Angle) -> Content) {
        self.isTurning = isTurning
        self.content = content
    }

    public var body: some View {
        content(.degrees(degrees))
            .task(id: isTurning && !reduceMotion) {
                guard isTurning, !reduceMotion else { return }
                await turn()
            }
    }

    private func turn() async {
        let round = PocketIonSpec.Motion.SignIn.round
        let curve = PocketIonSpec.Motion.Curve.turn
        while !Task.isCancelled {
            withAnimation(.timingCurve(curve[0], curve[1], curve[2], curve[3], duration: round)) {
                degrees += 360
            }
            // Only a cancelled task throws here, and the loop ends with it.
            try? await Task.sleep(for: .seconds(round))
        }
    }
}
