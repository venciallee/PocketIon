import SwiftUI
import AntigravityData

/// Opaque, size-bounded preview card used by iOS `.contextMenu { ... } preview: { ... }`
/// for chat messages (`CascadeChatViewController` and `SideQuestionSheetView`).
///
/// Filling the preview view edge-to-edge with the semantic opaque surface (`surfaceCard` for
/// assistant prose, `surfaceBubble` for user prompts) lets UIKit apply its native OS-generation
/// corner clipping and shadow without transparent text ghosting over the blurred navigation bar
/// or underlying timeline cells.
internal struct ChatMessageContextPreviewCard: View {
    enum Style {
        case assistant
        case user
    }

    let style: Style
    let text: String

    var body: some View {
        switch style {
        case .assistant:
            Text(text)
                .pocketIonFont(.subhead, maxPointSize: 18)
                .lineSpacing(3.5)
                .foregroundStyle(AntigravityTheme.inkReading)
                .multilineTextAlignment(.leading)
                .lineLimit(ChatMessageContextPreviewFormatter.defaultAssistantMaxLines)
                .truncationMode(.tail)
                .fixedSize(horizontal: false, vertical: true)
                .padding(.horizontal, PocketIonSpacing.s16)
                .padding(.vertical, PocketIonSpacing.s14)
                .frame(width: 328, alignment: .leading)
                .background(AntigravityTheme.surfaceCard)
                .accessibilityIdentifier("chat-context-preview-assistant")

        case .user:
            Text(text)
                .pocketIonFont(.subhead, maxPointSize: 18)
                .lineSpacing(3.5)
                .foregroundStyle(AntigravityTheme.inkReading)
                .multilineTextAlignment(.leading)
                .lineLimit(ChatMessageContextPreviewFormatter.defaultUserMaxLines)
                .truncationMode(.tail)
                .fixedSize(horizontal: false, vertical: true)
                .padding(.horizontal, PocketIonSpacing.s14)
                .padding(.vertical, PocketIonSpacing.s10)
                .frame(maxWidth: 300, alignment: .leading)
                .background(AntigravityTheme.surfaceBubble)
                .accessibilityIdentifier("chat-context-preview-user")
        }
    }
}

/// Compact opaque card preview for grouped list rows, section headers, and embed headers
/// whose in-place background is transparent (provided by a parent card or canvas).
internal struct CompactContextPreviewCard: View {
    let title: TimedText
    var subtitle: TimedText? = nil
    var subtitleIsMonospaced: Bool = false
    var systemImage: String? = nil
    var accentSlot: PocketIonAccentSlot? = nil

    var body: some View {
        HStack(spacing: PocketIonSpacing.s12) {
            if let systemImage {
                if let accentSlot {
                    AntigravityIconBadge(systemName: systemImage, slot: accentSlot)
                } else {
                    Image(systemName: systemImage)
                        .font(.system(size: PocketIonMetrics.IconSize.row, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .frame(width: 24, height: 24)
                }
            }

            VStack(alignment: .leading, spacing: PocketIonSpacing.s2) {
                title
                    .pocketIonFont(.calloutSemibold, maxPointSize: 19)
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .lineLimit(2)
                    .truncationMode(.tail)

                if let subtitle, !subtitle.isEmpty {
                    subtitle
                        .pocketIonFont(subtitleIsMonospaced ? .monoSmall : .footnote, maxPointSize: 15)
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .lineLimit(2)
                        .truncationMode(.middle)
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
        }
        .padding(.horizontal, PocketIonSpacing.s16)
        .padding(.vertical, PocketIonSpacing.s14)
        .frame(width: 312, alignment: .leading)
        .background(AntigravityTheme.surfaceCard)
        // A preview is outside its page and doesn't get the clock of it.
        .pageNow()
    }
}

extension CompactContextPreviewCard {
    init(
        title: String,
        subtitle: String? = nil,
        subtitleIsMonospaced: Bool = false,
        systemImage: String? = nil,
        accentSlot: PocketIonAccentSlot? = nil
    ) {
        self.init(
            title: TimedText([title], nil, .english),
            subtitle: subtitle.map { TimedText([$0], nil, .english) },
            subtitleIsMonospaced: subtitleIsMonospaced,
            systemImage: systemImage,
            accentSlot: accentSlot
        )
    }
}
