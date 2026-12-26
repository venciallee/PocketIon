import AntigravityData
import SwiftUI
#if canImport(UIKit)
import UIKit
#endif

/// Puts its views beside each other and goes on to the next line where one has no room. Each line is centred.
internal struct ComposerChipFlow: Layout {
    var spacing: CGFloat = PocketIonSpec.Distance.inline
    /// Trailing above a message of yours.
    var alignment: HorizontalAlignment = .leading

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
            let start = alignment == .trailing ? bounds.maxX - line.width : bounds.minX
            for place in line.places {
                subviews[place.index].place(
                    at: CGPoint(x: start + place.x, y: top + line.height / 2),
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

#if canImport(UIKit)
/// Goes behind the composer's text field and makes the `/command` and the `@name` that are being typed blue. It only
/// changes how these letters are drawn, so the text, the cursor, undo and Chinese input stay as they are.
internal struct TypedTokenColor: UIViewRepresentable {
    let text: String

    func makeUIView(context: Context) -> TypedTokenColorView { TypedTokenColorView() }

    func updateUIView(_ view: TypedTokenColorView, context: Context) {
        view.colorTokensSoon()
    }
}

internal final class TypedTokenColorView: UIView {
    private weak var textView: UITextView?

    override init(frame: CGRect) {
        super.init(frame: frame)
        isUserInteractionEnabled = false
        isAccessibilityElement = false
        NotificationCenter.default.addObserver(
            self,
            selector: #selector(textChanged(_:)),
            name: UITextView.textDidChangeNotification,
            object: nil
        )
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) { fatalError("Only made in code") }

    override func didMoveToWindow() {
        super.didMoveToWindow()
        colorTokensSoon()
    }

    @objc private func textChanged(_ note: Notification) {
        guard let changed = note.object as? UITextView, changed === composerTextView() else { return }
        colorTokens()
    }

    /// The field gets a text that the app sets only after this view was updated.
    func colorTokensSoon() {
        DispatchQueue.main.async { [weak self] in self?.colorTokens() }
    }

    private func colorTokens() {
        guard let textView = composerTextView(),
              let layout = textView.textLayoutManager,
              let content = layout.textContentManager else { return }
        layout.removeRenderingAttribute(.foregroundColor, for: layout.documentRange)
        let text = textView.text ?? ""
        let color = UIColor(PocketIonAccentSlot.ionBlue.textColor)
        for token in UserPromptCapsuleParser.typedTokenRanges(text) {
            let place = NSRange(token, in: text)
            guard let start = content.location(content.documentRange.location, offsetBy: place.location),
                  let end = content.location(start, offsetBy: place.length),
                  let range = NSTextRange(location: start, end: end) else { continue }
            layout.addRenderingAttribute(.foregroundColor, value: color, for: range)
        }
    }

    /// The nearest text view around this one, which is the field this view stands behind.
    private func composerTextView() -> UITextView? {
        if let textView, textView.window != nil, textView.window === window { return textView }
        var around = superview
        while let current = around {
            if let found = Self.editableTextView(in: current) {
                textView = found
                return found
            }
            around = current.superview
        }
        return nil
    }

    private static func editableTextView(in view: UIView) -> UITextView? {
        if let textView = view as? UITextView, textView.isEditable { return textView }
        for child in view.subviews {
            if let found = editableTextView(in: child) { return found }
        }
        return nil
    }
}
#endif
