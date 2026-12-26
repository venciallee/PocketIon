import SwiftUI

/// The texts of a row and the value at the right. The value goes under the texts when the title would be cut beside it.
///
/// Three subviews: the texts with their line limit, the value, and the texts without a limit, which are only measured.
struct PocketIonRowValueLayout: Layout {
    private var gap: CGFloat { PocketIonSpacing.rowTextToTrailingGap }
    private var lineGap: CGFloat { PocketIonSpacing.s4 }

    private struct Plan {
        let texts: CGSize
        let value: CGSize
        let isBelow: Bool
        let size: CGSize
    }

    private func plan(_ proposal: ProposedViewSize, _ subviews: Subviews) -> Plan {
        let value = subviews[1].sizeThatFits(.unspecified)
        let width = proposal.width ?? subviews[0].sizeThatFits(.unspecified).width + gap + value.width
        let beside = ProposedViewSize(width: max(0, width - gap - value.width), height: nil)
        let texts = subviews[0].sizeThatFits(beside)
        guard subviews[2].sizeThatFits(beside).height > texts.height + 1 else {
            return Plan(
                texts: texts, value: value, isBelow: false,
                size: CGSize(width: width, height: max(texts.height, value.height))
            )
        }
        let wide = subviews[0].sizeThatFits(.init(width: width, height: nil))
        return Plan(
            texts: wide, value: value, isBelow: true,
            size: CGSize(width: width, height: wide.height + lineGap + value.height)
        )
    }

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        guard subviews.count == 3 else { return subviews.first?.sizeThatFits(proposal) ?? .zero }
        return plan(proposal, subviews).size
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        guard subviews.count == 3 else {
            subviews.first?.place(at: bounds.origin, proposal: proposal)
            return
        }
        let plan = plan(.init(width: bounds.width, height: nil), subviews)
        let texts = ProposedViewSize(width: plan.isBelow ? bounds.width : bounds.width - gap - plan.value.width, height: nil)
        if plan.isBelow {
            subviews[0].place(at: bounds.origin, proposal: texts)
            subviews[1].place(at: CGPoint(x: bounds.minX, y: bounds.maxY), anchor: .bottomLeading, proposal: .unspecified)
        } else {
            subviews[0].place(at: CGPoint(x: bounds.minX, y: bounds.midY), anchor: .leading, proposal: texts)
            subviews[1].place(at: CGPoint(x: bounds.maxX, y: bounds.midY), anchor: .trailing, proposal: .unspecified)
        }
        subviews[2].place(at: bounds.origin, proposal: texts)
    }
}

extension AttributedString {
    /// For a row that can't be picked: it is muted as a whole.
    var withoutColors: AttributedString {
        var plain = self
        plain.foregroundColor = nil
        return plain
    }
}
