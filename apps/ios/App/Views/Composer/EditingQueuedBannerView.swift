import SwiftUI
import AntigravityData

// MARK: - Composer In-Place Queued Edit Banner (PocketIon UE v3)

/// Compact inline banner rendered inside the expanded floating Liquid Glass composer
/// when editing a queued message in place (`docs/ue/ios/v2-ios-queued-edit.png`).
///
/// Layout contract (`v2_screens_b.py` `edit_bar('ios')`):
/// - Compact `28pt` row above the text input (same vertical slot as attachment chips).
/// - Leading `13pt` pencil icon + `"Editing queued message"` (`"正在编辑排队消息"`) in `13pt` `inkSecondary`.
/// - Trailing `✕` cancel button (`inkSecondary`, generous hit area) returning the edited bubble to its
///   dimmed state without mutating the queued text.
/// - While visible, the composer's Send button morphs to a checkmark (`✓`) to save in place; saving
///   an empty draft unsends the queued item.
public struct EditingQueuedBannerView: View, Equatable {
    public let lang: AppLanguage
    public let horizontalPadding: CGFloat
    public let onCancel: () -> Void

    public init(
        lang: AppLanguage,
        horizontalPadding: CGFloat = PocketIonSpacing.s6,
        onCancel: @escaping () -> Void
    ) {
        self.lang = lang
        self.horizontalPadding = horizontalPadding
        self.onCancel = onCancel
    }

    nonisolated public static func == (lhs: EditingQueuedBannerView, rhs: EditingQueuedBannerView) -> Bool {
        lhs.lang == rhs.lang && lhs.horizontalPadding == rhs.horizontalPadding
    }

    public var body: some View {
        HStack(spacing: PocketIonSpacing.s8) {
            Image(systemName: "pencil")
                .font(.system(size: PocketIonMetrics.IconSize.inline, weight: .medium))
                .foregroundStyle(AntigravityTheme.inkSecondary)
                .accessibilityHidden(true)

            Text(lang.t("Editing queued message", "正在编辑排队消息"))
                .pocketIonFont(.footnote, maxPointSize: 15)
                .foregroundStyle(AntigravityTheme.inkSecondary)
                .lineLimit(1)

            Spacer(minLength: PocketIonSpacing.s8)

            Button {
                AntigravityHaptics.selection()
                onCancel()
            } label: {
                Image(systemName: "xmark")
                    .font(.system(size: 13, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .frame(width: 28, height: 28)
                    .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityLabel(lang.t("Cancel editing", "取消编辑"))
            .accessibilityIdentifier("btn-cancel-editing-queued")
        }
        .frame(minHeight: 28)
        .padding(.horizontal, horizontalPadding)
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("composer-editing-queued-banner")
    }
}

// MARK: - Composer Draft Helpers for Re-edit & In-Place Save

/// Pure text helpers for PocketIon v3 queued message editing and `Unsent · Re-edit` flows.
public enum QueuedDraftTextHelper {
    /// Appends re-edited unsent text *under* any existing composer draft, never overwriting it.
    /// Matches `v2_queue.py`: "Re-edit puts the text back into the composer — added under a draft, never over it."
    public static func appendingReeditedText(_ unsentText: String, to existingDraft: String) -> String {
        let trimmedUnsent = unsentText.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmedUnsent.isEmpty else { return existingDraft }
        let trimmedExisting = existingDraft.trimmingCharacters(in: .whitespacesAndNewlines)
        if trimmedExisting.isEmpty {
            return unsentText
        }
        return "\(existingDraft)\n\(unsentText)"
    }
}
