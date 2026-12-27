import CoreGraphics

/// Where the light on a grey bar is: from a little left of it to a little right, in one round.
public enum SkeletonShimmerPath {
    public struct Step: Equatable, Sendable {
        /// The share of the round.
        public let at: Double
        /// Grey, light, grey: always on the bar.
        public let locations: [Double]
    }

    private static let from = -0.35
    private static let length = 1.70
    private static let halfWidth = 0.25

    public static let start = CGPoint(x: 0, y: 0.2)
    private static let endInPoints = CGPoint(x: 1, y: 0.8)

    /// Between these steps every edge of the light moves evenly, so nothing has to be worked out for each frame.
    public static let steps: [Step] = [
        from, -halfWidth, 0, halfWidth, 1 - halfWidth, 1, 1 + halfWidth, from + length
    ].map { Step(at: ($0 - from) / length, locations: locations(center: $0)) }

    static func locations(center: Double) -> [Double] {
        [center - halfWidth, center, center + halfWidth].map { min(max($0, 0), 1) }
    }

    /// Core Animation tilts a gradient with the shape of its layer. This end gives the light the angle it has in points.
    public static func end(in size: CGSize) -> CGPoint {
        guard size.width > 0, size.height > 0 else { return endInPoints }
        let across = (endInPoints.x - start.x) * size.width * size.width
        let down = (endInPoints.y - start.y) * size.height * size.height
        let length = (endInPoints.x - start.x) * across + (endInPoints.y - start.y) * down
        let slope = CGPoint(x: across / length, y: down / length)
        let square = slope.x * slope.x + slope.y * slope.y
        return CGPoint(x: start.x + slope.x / square, y: start.y + slope.y / square)
    }
}
