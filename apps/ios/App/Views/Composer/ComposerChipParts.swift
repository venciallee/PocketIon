import AntigravityData
import SwiftUI
#if canImport(UIKit)
import UIKit
#endif

#if canImport(UIKit)
/// Goes behind the composer's text field and makes the `/command` and the `@name` that are being typed blue. It only
/// changes how these letters are drawn, so the text, the cursor, undo and Chinese input stay as they are.
internal struct TypedTokenColor: UIViewRepresentable {
    let text: String
    let known: KnownCommands

    func makeUIView(context: Context) -> TypedTokenColorView { TypedTokenColorView() }

    func updateUIView(_ view: TypedTokenColorView, context: Context) {
        view.known = known
        view.colorTokensSoon()
    }
}

internal final class TypedTokenColorView: UIView {
    var known = KnownCommands.builtIn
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
        for token in UserPromptCapsuleParser.typedTokenRanges(text, known: known) {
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
