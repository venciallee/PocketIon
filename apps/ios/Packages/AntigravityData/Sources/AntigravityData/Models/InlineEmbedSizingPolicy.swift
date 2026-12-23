import Foundation

/// Resolved inline display height and truncation state for an embedded HTML/SVG/web card.
public struct InlineEmbedHeightMetrics: Sendable, Equatable {
    public let displayHeight: Int
    public let isTruncated: Bool

    public init(displayHeight: Int, isTruncated: Bool) {
        self.displayHeight = displayHeight
        self.isTruncated = isTruncated
    }
}

/// Pure Swift 6 parity implementation of `shared/core-markdown`'s `InlineEmbedSizingPolicy`
/// (extension-safe: zero UIKit/WebKit imports).
///
/// Caps inline cards at roughly 1/3 of the viewport height (bounded by sensible ergonomics across
/// compact landscape/folded viewports, standard phones, and expanded tablet workbenches) while
/// letting shorter widgets shrink to their measured content height without bottom fade masks.
public enum InlineEmbedSizingPolicy: Sendable {
    public static let viewportHeightFraction: Double = 1.0 / 3.0
    public static let defaultMinInlineHeight: Int = 140
    public static let truncationTolerance: Int = 4

    public static let compactMinCap: Int = 180
    public static let compactMaxCap: Int = 260
    public static let compactFallbackCap: Int = 200

    public static let standardMinCap: Int = 240
    public static let standardMaxCap: Int = 420
    public static let standardFallbackCap: Int = 284

    public static let expandedMinCap: Int = 280
    public static let expandedMaxCap: Int = 480
    public static let expandedFallbackCap: Int = 380

    public static let placeholderMinHeight: Int = 180
    public static let placeholderMaxHeight: Int = 260
    public static let maxMeasuredContentHeight: Int = 4000

    /// A video whose proportions nobody knows (yet).
    public static let unknownVideoHeight: Int = 168

    /// Computes the maximum inline body height (in logical pt) for the given viewport height.
    public static func maxInlineHeight(
        viewportHeight: Double,
        isCompactVertical: Bool = false,
        isExpandedWorkbench: Bool = false
    ) -> Int {
        guard viewportHeight.isFinite, viewportHeight > 0 else {
            if isCompactVertical { return compactFallbackCap }
            if isExpandedWorkbench { return expandedFallbackCap }
            return standardFallbackCap
        }
        let target = Int((viewportHeight * viewportHeightFraction).rounded())
        if isCompactVertical {
            return min(compactMaxCap, max(compactMinCap, target))
        }
        if isExpandedWorkbench {
            return min(expandedMaxCap, max(expandedMinCap, target))
        }
        return min(standardMaxCap, max(standardMinCap, target))
    }

    /// Streaming/loading placeholder and uncached initial WebView height chosen close to the
    /// target cap to minimize layout jump once the widget reports its measured height.
    public static func placeholderHeight(maxInlineHeight: Int) -> Int {
        let safeMax = max(defaultMinInlineHeight, maxInlineHeight)
        let scaled = Int((Double(safeMax) * 0.78).rounded())
        let ideal = min(placeholderMaxHeight, max(placeholderMinHeight, scaled))
        return max(defaultMinInlineHeight, min(safeMax, ideal))
    }

    /// Resolves the inline container height and whether the bottom truncation fade should appear.
    public static func resolveDisplayHeight(
        measuredHeight: Double?,
        maxInlineHeight: Int,
        minInlineHeight: Int = defaultMinInlineHeight
    ) -> InlineEmbedHeightMetrics {
        let safeMin = max(40, minInlineHeight)
        let safeMax = max(safeMin, maxInlineHeight)
        guard let measuredHeight, measuredHeight.isFinite, measuredHeight >= 40 else {
            return InlineEmbedHeightMetrics(
                displayHeight: placeholderHeight(maxInlineHeight: safeMax),
                isTruncated: false
            )
        }
        let clamped = min(safeMax, max(safeMin, Int(ceil(measuredHeight))))
        let isTruncated = measuredHeight > Double(safeMax + truncationTolerance)
        return InlineEmbedHeightMetrics(
            displayHeight: clamped,
            isTruncated: isTruncated
        )
    }

    /// How tall a video is at this width: as its own proportions say, within the limits of a page.
    /// `aspectRatio` is its width divided by its height, or nil if unknown.
    public static func videoHeight(width: Double, aspectRatio: Double?, maxInlineHeight: Int) -> Int {
        guard let aspectRatio, aspectRatio.isFinite, aspectRatio > 0, width.isFinite, width > 0 else {
            return unknownVideoHeight
        }
        return resolveDisplayHeight(
            measuredHeight: max(Double(defaultMinInlineHeight), width / aspectRatio),
            maxInlineHeight: maxInlineHeight
        ).displayHeight
    }
}
