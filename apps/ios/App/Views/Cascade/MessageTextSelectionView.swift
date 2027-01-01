import SwiftUI
import AntigravityData
#if canImport(UIKit)
import UIKit
#endif

/// Full-screen presentation payload for reading, scrolling, and partially selecting a chat message.
internal struct MessageTextSelectionPresentation: Identifiable, Equatable {
    let id = UUID()
    let text: String
    let allowsQuote: Bool
}

/// Full-screen scrollable text selection surface for any chat message (assistant reply, user prompt,
/// or side-question message).
///
/// Uses a single native scrolling read-only `UITextView` on iOS so long messages render in full without
/// truncation, scroll smoothly at native frame rate (including drag-to-edge auto-scroll while moving
/// selection handles), and expose native partial selection handles plus a `Quote` action in the system
/// edit menu when quoting is supported.
internal struct MessageTextSelectionView: View {
    let text: String
    let onClose: () -> Void
    var onQuote: ((String) -> Void)? = nil

    @Environment(\.appLanguage) private var lang
    @State private var selectedText: String = ""
    @State private var didCopy: Bool = false
    @State private var copyResetTask: Task<Void, Never>? = nil
    @State private var sharedText: String? = nil

    private var trimmedSelection: String {
        selectedText.trimmingCharacters(in: .whitespacesAndNewlines)
    }

    /// Operates on the actively selected passage when present, falling back to the full message.
    private var activeText: String {
        trimmedSelection.isEmpty ? text : trimmedSelection
    }

    var body: some View {
        PocketIonFullScreenFrame(
            title: PocketIonWords.selectText(lang),
            swipeToClose: .bar,
            closeIdentifier: "btn-message-select-close",
            shareIdentifier: "btn-message-select-share",
            accessibilityIdentifier: "sheet-message-text-selection",
            onClose: onClose,
            onShare: { sharedText = activeText },
            bottomBar: {
                PocketIonFullScreenTextActions(
                    language: lang,
                    didCopy: didCopy,
                    copyIdentifier: "btn-message-select-copy",
                    onCopy: copyActiveText,
                    quoteIdentifier: "btn-message-select-quote",
                    onQuote: onQuote.map { quote in
                        { commitQuote(activeText, using: quote) }
                    }
                )
            }
        ) {
            #if canImport(UIKit)
            SelectableMessageTextView(
                text: text,
                quoteMenuTitle: onQuote == nil ? nil : PocketIonWords.quote(lang),
                selectedText: $selectedText,
                onQuoteAction: { passage in
                    if let onQuote {
                        commitQuote(passage, using: onQuote)
                    }
                }
            )
            #else
            ScrollView {
                Text(text)
                    .pocketIonFont(.body)
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .multilineTextAlignment(.leading)
                    .fixedSize(horizontal: false, vertical: true)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .textSelection(.enabled)
                    .padding(.horizontal, PocketIonSpacing.s20)
                    .padding(.top, TopBarPolicy.contentTop())
                    .padding(.bottom, PocketIonSpacing.s20)
            }
            #endif
        }
        .sharesText($sharedText)
        .onDisappear {
            copyResetTask?.cancel()
            copyResetTask = nil
        }
    }

    private func copyActiveText() {
        MarkdownClipboardHelper.copyText(activeText)
        didCopy = true
        copyResetTask?.cancel()
        copyResetTask = Task { @MainActor in
            try? await Task.sleep(nanoseconds: 1_500_000_000)
            guard !Task.isCancelled else { return }
            didCopy = false
        }
    }

    private func commitQuote(_ passage: String, using quote: (String) -> Void) {
        let cleaned = passage.trimmingCharacters(in: .whitespacesAndNewlines)
        if !cleaned.isEmpty {
            quote(cleaned)
        }
        onClose()
    }
}

#if canImport(UIKit)
@MainActor
private final class SelectableMessageUITextView: UITextView {
    var quoteMenuTitle: String?
    var onQuoteAction: ((String) -> Void)?
    var hasUserInteracted = false

    override func safeAreaInsetsDidChange() {
        super.safeAreaInsetsDidChange()
        alignToTopIfUninteracted()
    }

    override func layoutSubviews() {
        super.layoutSubviews()
        alignToTopIfUninteracted()
    }

    private func alignToTopIfUninteracted() {
        guard !hasUserInteracted,
              bounds.height > 0,
              !isDragging,
              !isDecelerating,
              selectedRange.length == 0 else {
            return
        }
        let topY = -adjustedContentInset.top
        if abs(contentOffset.y - topY) > 0.5 {
            setContentOffset(CGPoint(x: 0, y: topY), animated: false)
        }
    }

    override func editMenu(
        for textRange: UITextRange,
        suggestedActions: [UIMenuElement]
    ) -> UIMenu? {
        guard let quoteMenuTitle,
              let onQuoteAction,
              let raw = text(in: textRange)?.trimmingCharacters(in: .whitespacesAndNewlines),
              !raw.isEmpty else {
            return super.editMenu(for: textRange, suggestedActions: suggestedActions)
        }
        let quoteAction = UIAction(
            title: quoteMenuTitle,
            image: UIImage(systemName: "text.quote")
        ) { _ in
            onQuoteAction(raw)
        }
        return UIMenu(children: [quoteAction] + suggestedActions)
    }
}

private struct SelectableMessageTextView: UIViewRepresentable {
    let text: String
    let quoteMenuTitle: String?
    @Binding var selectedText: String
    let onQuoteAction: (String) -> Void

    @Environment(\.colorScheme) private var colorScheme

    func makeCoordinator() -> Coordinator {
        Coordinator(selectedText: $selectedText)
    }

    func makeUIView(context: Context) -> SelectableMessageUITextView {
        let tv = SelectableMessageUITextView()
        tv.isEditable = false
        tv.isSelectable = true
        tv.isScrollEnabled = true
        tv.alwaysBounceVertical = true
        tv.backgroundColor = .clear
        tv.contentInsetAdjustmentBehavior = .automatic
        tv.textContainerInset = UIEdgeInsets(
            top: TopBarPolicy.contentTop(),
            left: PocketIonSpacing.s20,
            bottom: PocketIonSpacing.s20,
            right: PocketIonSpacing.s20
        )
        tv.textContainer.lineFragmentPadding = 0
        tv.adjustsFontForContentSizeCategory = true
        tv.dataDetectorTypes = []
        tv.delegate = context.coordinator
        tv.accessibilityIdentifier = "field-message-text-selection"
        tv.text = text
        tv.quoteMenuTitle = quoteMenuTitle
        tv.onQuoteAction = onQuoteAction
        applyStyle(to: tv, coordinator: context.coordinator)
        return tv
    }

    func updateUIView(_ uiView: SelectableMessageUITextView, context: Context) {
        uiView.quoteMenuTitle = quoteMenuTitle
        uiView.onQuoteAction = onQuoteAction
        if uiView.text != text {
            uiView.text = text
        }
        applyStyle(to: uiView, coordinator: context.coordinator)
    }

    private func applyStyle(to tv: SelectableMessageUITextView, coordinator: Coordinator) {
        guard coordinator.lastColorScheme != colorScheme else { return }
        coordinator.lastColorScheme = colorScheme
        let trait = UITraitCollection(userInterfaceStyle: colorScheme == .dark ? .dark : .light)
        let baseFont = UIFont.preferredFont(forTextStyle: .body)
        tv.font = baseFont
        tv.textColor = AntigravityTheme.inkReadingUIColor.resolvedColor(with: trait)
        tv.tintColor = AntigravityTheme.accentPeriwinkleUIColor.resolvedColor(with: trait)
    }

    @MainActor
    final class Coordinator: NSObject, UITextViewDelegate {
        @Binding private var selectedText: String
        var lastColorScheme: ColorScheme?

        init(selectedText: Binding<String>) {
            _selectedText = selectedText
        }

        func scrollViewWillBeginDragging(_ scrollView: UIScrollView) {
            if let tv = scrollView as? SelectableMessageUITextView {
                tv.hasUserInteracted = true
            }
        }

        func textViewDidChangeSelection(_ textView: UITextView) {
            let range = textView.selectedRange
            if range.length > 0, let tv = textView as? SelectableMessageUITextView {
                tv.hasUserInteracted = true
            }
            let extracted: String
            if range.length > 0,
               let full = textView.text,
               let swiftRange = Range(range, in: full) {
                extracted = String(full[swiftRange]).trimmingCharacters(in: .whitespacesAndNewlines)
            } else {
                extracted = ""
            }
            if selectedText != extracted {
                Task { @MainActor [weak self] in
                    self?.selectedText = extracted
                }
            }
        }
    }
}
#endif
