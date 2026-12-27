import SwiftUI

/// The two answers that last longer than one request. They share the line in halves. A title that is wider than its half
/// takes the room it needs, and with no room for both the second goes under the first, so none of them is cut.
internal struct ApprovalScopeRow: Layout {
    let spacing: CGFloat

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let wanted = subviews.map { $0.sizeThatFits(.unspecified).width }
        let width = proposal.width.flatMap { $0.isFinite ? $0 : nil }
            ?? wanted.reduce(0, +) + spacing * CGFloat(max(0, subviews.count - 1))
        let heights = heights(of: subviews, in: width)
        let height = widths(of: subviews, in: width) == nil
            ? heights.reduce(0, +)
            : heights.max() ?? 0
        return CGSize(width: width, height: height)
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        let widths = widths(of: subviews, in: bounds.width)
        var corner = bounds.origin
        for (index, height) in heights(of: subviews, in: bounds.width).enumerated() {
            let width = widths?[index] ?? bounds.width
            subviews[index].place(at: corner, proposal: ProposedViewSize(width: width, height: height))
            if widths == nil { corner.y += height } else { corner.x += width + spacing }
        }
    }

    /// `nil` when they don't fit on one line.
    private func widths(of subviews: Subviews, in width: CGFloat) -> [CGFloat]? {
        let count = CGFloat(subviews.count)
        let room = width - spacing * max(0, count - 1)
        let wanted = subviews.map { $0.sizeThatFits(.unspecified).width.rounded(.up) }
        let left = room - wanted.reduce(0, +)
        if left < 0 { return nil }
        if wanted.allSatisfy({ $0 <= room / count }) { return wanted.map { _ in room / count } }
        return wanted.map { $0 + left / count }
    }

    private func heights(of subviews: Subviews, in width: CGFloat) -> [CGFloat] {
        let widths = widths(of: subviews, in: width)
        return subviews.indices.map {
            subviews[$0].sizeThatFits(ProposedViewSize(width: widths?[$0] ?? width, height: nil)).height
        }
    }
}
