import SwiftUI
import AntigravityData
#if canImport(UIKit)
import UIKit
#endif

/// Native passage-selection sheet for quoting any part (or all) of an assistant reply.
///
/// Uses a single read-only `UITextView` with native iOS selection handles and a custom
/// `editMenu(for:suggestedActions:)` "Quote" action, keeping the main chat timeline free of
/// per-paragraph `UITextInteraction` scroll overhead.
public struct ReplyQuoteSheetView: View {
    @Bindable private var store: AntigravitySessionStore
    private let replyText: String
    @State private var selectedExcerpt: String = ""
    @Environment(\.dismiss) private var dismiss

    public init(store: AntigravitySessionStore, replyText: String) {
        self.store = store
        self.replyText = replyText
    }

    private var lang: AppLanguage { store.appearancePreferences.language }

    private var trimmedSelection: String {
        selectedExcerpt.trimmingCharacters(in: .whitespacesAndNewlines)
    }

    private var hasSelection: Bool {
        !trimmedSelection.isEmpty
    }

    private func commitQuote(_ explicitPassage: String? = nil) {
        let passage = (explicitPassage ?? (hasSelection ? trimmedSelection : replyText))
            .trimmingCharacters(in: .whitespacesAndNewlines)
        if !passage.isEmpty {
            store.quoteReplyToComposer(passage)
        }
        store.presentedSheet = nil
        dismiss()
    }

    public var body: some View {
        PocketIonModalSheet(
            .list,
            header: .title(PocketIonWords.quote(lang)),
            state: .content,
            identifiers: .init(close: "btn_close_reply_quote"),
            onClose: {
                store.presentedSheet = nil
                dismiss()
            }
        ) {
            VStack(alignment: .leading, spacing: PocketIonSpacing.s12) {
                Text(PocketIonWords.selectTextToQuote(lang))
                    .pocketIonFont(.footnote)
                    .foregroundStyle(AntigravityTheme.inkSecondary)

                #if canImport(UIKit)
                SelectableQuoteTextView(
                    text: replyText,
                    quoteMenuTitle: PocketIonWords.quote(lang),
                    selectedText: $selectedExcerpt,
                    onQuoteAction: { passage in
                        commitQuote(passage)
                    }
                )
                .accessibilityIdentifier("field_reply_quote_selectable")
                #else
                Text(replyText)
                    .pocketIonFont(.body)
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .textSelection(.enabled)
                    .frame(maxWidth: .infinity, alignment: .leading)
                #endif
            }
        } pinned: {
            PocketIonSheetPinnedButton(
                hasSelection ? PocketIonWords.quoteSelection(lang) : PocketIonWords.quoteAll(lang),
                isFilled: true,
                accessibilityIdentifier: "btn_confirm_reply_quote"
            ) {
                commitQuote()
            }
        }
        .accessibilityIdentifier("sheet_reply_quote")
    }
}

#if canImport(UIKit)
@MainActor
private final class SelectableQuoteUITextView: UITextView {
    var quoteMenuTitle: String = "Quote"
    var onQuoteAction: ((String) -> Void)?

    override func editMenu(
        for textRange: UITextRange,
        suggestedActions: [UIMenuElement]
    ) -> UIMenu? {
        guard let raw = text(in: textRange)?.trimmingCharacters(in: .whitespacesAndNewlines),
              !raw.isEmpty else {
            return super.editMenu(for: textRange, suggestedActions: suggestedActions)
        }
        let quoteAction = UIAction(
            title: quoteMenuTitle,
            image: UIImage(systemName: "text.quote")
        ) { [weak self] _ in
            self?.onQuoteAction?(raw)
        }
        return UIMenu(children: [quoteAction] + suggestedActions)
    }
}

private struct SelectableQuoteTextView: UIViewRepresentable {
    let text: String
    let quoteMenuTitle: String
    @Binding var selectedText: String
    let onQuoteAction: (String) -> Void

    @Environment(\.colorScheme) private var colorScheme

    func makeCoordinator() -> Coordinator {
        Coordinator(selectedText: $selectedText)
    }

    func makeUIView(context: Context) -> SelectableQuoteUITextView {
        let tv = SelectableQuoteUITextView()
        tv.isEditable = false
        tv.isSelectable = true
        tv.isScrollEnabled = false
        tv.backgroundColor = .clear
        tv.textContainerInset = .zero
        tv.textContainer.lineFragmentPadding = 0
        tv.adjustsFontForContentSizeCategory = true
        tv.dataDetectorTypes = []
        tv.delegate = context.coordinator
        tv.setContentCompressionResistancePriority(.defaultLow, for: .horizontal)
        tv.setContentHuggingPriority(.required, for: .vertical)
        applyStyle(to: tv)
        return tv
    }

    func updateUIView(_ uiView: SelectableQuoteUITextView, context: Context) {
        uiView.quoteMenuTitle = quoteMenuTitle
        uiView.onQuoteAction = onQuoteAction
        if uiView.text != text {
            uiView.text = text
        }
        applyStyle(to: uiView)
    }

    func sizeThatFits(
        _ proposal: ProposedViewSize,
        uiView: SelectableQuoteUITextView,
        context: Context
    ) -> CGSize? {
        let width = proposal.width ?? UIScreen.main.bounds.width - 32
        let fitted = uiView.sizeThatFits(CGSize(width: max(1, width), height: .greatestFiniteMagnitude))
        return CGSize(width: width, height: ceil(fitted.height))
    }

    private func applyStyle(to tv: SelectableQuoteUITextView) {
        let trait = UITraitCollection(userInterfaceStyle: colorScheme == .dark ? .dark : .light)
        let baseFont = UIFont.preferredFont(forTextStyle: .body)
        tv.font = baseFont
        tv.textColor = AntigravityTheme.inkReadingUIColor.resolvedColor(with: trait)
        tv.tintColor = AntigravityTheme.accentPeriwinkleUIColor.resolvedColor(with: trait)
    }

    @MainActor
    final class Coordinator: NSObject, UITextViewDelegate {
        @Binding private var selectedText: String

        init(selectedText: Binding<String>) {
            _selectedText = selectedText
        }

        func textViewDidChangeSelection(_ textView: UITextView) {
            let range = textView.selectedRange
            let extracted: String
            if range.length > 0,
               let full = textView.text,
               let swiftRange = Range(range, in: full) {
                extracted = String(full[swiftRange]).trimmingCharacters(in: .whitespacesAndNewlines)
            } else {
                extracted = ""
            }
            if selectedText != extracted {
                DispatchQueue.main.async { [weak self] in
                    self?.selectedText = extracted
                }
            }
        }
    }
}
#endif
