import AntigravityData
import SwiftUI

/// Puts its views beside each other and goes on to the next line where one has no room. Each line is centred.
internal struct ComposerChipFlow: Layout {
    var spacing: CGFloat = PocketIonSpec.Distance.inline

    private struct Line {
        var places: [(index: Int, x: CGFloat, size: CGSize)] = []
        var width: CGFloat = 0
        var height: CGFloat = 0
    }

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let lines = lines(in: proposal.width ?? .infinity, of: subviews)
        let height = lines.map(\.height).reduce(0, +) + spacing * CGFloat(max(0, lines.count - 1))
        let needed = lines.map(\.width).max() ?? 0
        let width = proposal.width.flatMap { $0.isFinite ? $0 : nil } ?? needed
        return CGSize(width: width, height: height)
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        var top = bounds.minY
        for line in lines(in: bounds.width, of: subviews) {
            for place in line.places {
                subviews[place.index].place(
                    at: CGPoint(x: bounds.minX + place.x, y: top + line.height / 2),
                    anchor: .leading,
                    proposal: ProposedViewSize(place.size)
                )
            }
            top += line.height + spacing
        }
    }

    private func lines(in width: CGFloat, of subviews: Subviews) -> [Line] {
        var lines: [Line] = []
        for index in subviews.indices {
            let wanted = subviews[index].sizeThatFits(.unspecified)
            // Wider than a whole line: it gets the line and shortens its name.
            let size = wanted.width <= width
                ? wanted
                : subviews[index].sizeThatFits(ProposedViewSize(width: width, height: nil))
            var line = lines.popLast() ?? Line()
            if !line.places.isEmpty, line.width + spacing + size.width > width {
                lines.append(line)
                line = Line()
            }
            let x = line.places.isEmpty ? 0 : line.width + spacing
            line.places.append((index: index, x: x, size: size))
            line.width = x + size.width
            line.height = max(line.height, size.height)
            lines.append(line)
        }
        return lines
    }
}

/// What is added to a message, on as many lines as it needs. Beyond `PocketIonSpec.Limit.chipLines` they scroll, so the
/// text and the buttons keep their room, and the newest comes into view when `count` grows.
internal struct ComposerChipLines<Chips: View>: View {
    let count: Int
    @ViewBuilder let chips: Chips

    @State private var isTooHigh = false

    var body: some View {
        ScrollViewReader { scroll in
            HeightLimit(height: ComposerChipLinesSize.highest + 2 * ComposerChipLinesSize.touchMargin) {
                ScrollView(.vertical) {
                    ComposerChipFlow { chips }
                        .onGeometryChange(for: Bool.self) { $0.size.height > ComposerChipLinesSize.highest } action: { isTooHigh = $0 }
                        .padding(ComposerChipLinesSize.touchMargin)
                        .id(ComposerChipLinesSize.allChips)
                }
                .scrollDisabled(!isTooHigh)
                // Many files come faster than they are laid out. The end stays in view while the lines grow, and where the
                // reader had scrolled up, the scroll view goes there as soon as it knows its new height.
                .defaultScrollAnchor(.bottom, for: .sizeChanges)
                .onScrollGeometryChange(for: CGFloat.self, of: \.contentSize.height) { before, now in
                    if now > before { showNewest(scroll) }
                }
                .scrollDismissesKeyboard(.never)
            }
            .padding(-ComposerChipLinesSize.touchMargin)
            .onChange(of: count) { before, now in
                guard now > before else { return }
                // One that finds room on the last line changes no height. It has its place only after this update.
                Task { @MainActor in showNewest(scroll) }
            }
        }
    }

    /// At once: the next file would stop an animation halfway.
    private func showNewest(_ scroll: ScrollViewProxy) {
        var atOnce = Transaction()
        atOnce.disablesAnimations = true
        withTransaction(atOnce) { scroll.scrollTo(ComposerChipLinesSize.allChips, anchor: .bottom) }
    }
}

private enum ComposerChipLinesSize {
    static let allChips = "all chips"
    /// Half of the next line shows that there are more.
    static let highest = CGFloat(PocketIonSpec.Limit.chipLines) * (PocketIonSpec.Button.chip + PocketIonSpec.Distance.inline)
        + PocketIonSpec.Button.chip / 2
    /// The ✕ of a chip can be touched this far outside the chip, and a scroll view gets no touches outside itself.
    static let touchMargin = (PocketIonMetrics.minTouchTargetPt - PocketIonSpec.Button.chip) / 2
}

/// As high as its one view wants to be, but not higher than `height`.
private struct HeightLimit: Layout {
    let height: CGFloat

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let wanted = subviews[0].sizeThatFits(ProposedViewSize(width: proposal.width, height: nil))
        return CGSize(width: wanted.width, height: min(wanted.height, height))
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        subviews[0].place(at: bounds.origin, proposal: ProposedViewSize(bounds.size))
    }
}
