import CoreGraphics
import Testing
@testable import AntigravityData

@Suite("The light on a grey bar")
struct SkeletonShimmerPathTests {
    /// How the bar was drawn when it worked out its gradient for every frame.
    private func byFrame(_ share: Double) -> [Double] {
        let center = -0.35 + share * 1.70
        return [center - 0.25, center, center + 0.25].map { max(0, min(1, $0)) }
    }

    /// What Core Animation shows between two steps.
    private func shown(_ share: Double) -> [Double] {
        let steps = SkeletonShimmerPath.steps
        guard let next = steps.firstIndex(where: { $0.at >= share }), next > 0 else { return steps[0].locations }
        let (from, to) = (steps[next - 1], steps[next])
        let part = (share - from.at) / (to.at - from.at)
        return zip(from.locations, to.locations).map { $0 + ($1 - $0) * part }
    }

    @Test("A few steps give the same picture at every moment of the round")
    func sameAsByFrame() {
        for frame in 0...360 {
            let share = Double(frame) / 360
            for (left, right) in zip(shown(share), byFrame(share)) {
                #expect(abs(left - right) < 0.000_001, "\(share)")
            }
        }
    }

    @Test("The steps cover one round, in order")
    func oneRound() {
        let times = SkeletonShimmerPath.steps.map(\.at)
        #expect(times == times.sorted())
        #expect(times.first == 0)
        #expect(abs((times.last ?? 0) - 1) < 0.000_001)
    }

    /// In a gradient layer the colour of a point is its place along start to end, measured in shares of the layer.
    @Test("The light leans as much as in a gradient that is measured in points", arguments: [
        CGSize(width: 220, height: 12), CGSize(width: 34, height: 34), CGSize(width: 90, height: 160),
    ])
    func sameAngle(size: CGSize) {
        let start = SkeletonShimmerPath.start
        let end = SkeletonShimmerPath.end(in: size)
        let layer = CGPoint(x: end.x - start.x, y: end.y - start.y)
        let inPoints = CGPoint(x: size.width, y: 0.6 * size.height)
        for (x, y) in [(0.0, 0.0), (0.5, 0.5), (1.0, 0.0), (0.2, 0.9), (1.0, 1.0)] {
            let point = CGPoint(x: x - start.x, y: y - start.y)
            let layerShare = (point.x * layer.x + point.y * layer.y) / (layer.x * layer.x + layer.y * layer.y)
            let pointsShare = (point.x * size.width * inPoints.x + point.y * size.height * inPoints.y)
                / (inPoints.x * inPoints.x + inPoints.y * inPoints.y)
            #expect(abs(layerShare - pointsShare) < 0.000_001)
        }
    }

    @Test("A bar without a size yet has a direction all the same")
    func noSize() {
        #expect(SkeletonShimmerPath.end(in: .zero) == CGPoint(x: 1, y: 0.8))
    }
}
