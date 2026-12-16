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

// MARK: - Legacy Sheet Stub (Deprecated in PocketIon UE v3)

/// Legacy modal sheet stub retained solely so `ChatComposerView.swift` compiles cleanly
/// until coordinator wires `QueuedInlineBubblesView` directly into `CascadeChatViewController.swift`
/// and removes `.queuedMessages` from `ChatComposerView.swift`.
///
/// PocketIon UE v3 removes the queued sheet, `"Queued · N"` pill, index numbers, `"Next"` badge,
/// Steer chip, drag grips, reorder, help text, and Clear all in favor of inline dimmed bubbles at
/// the end of the chat stream (`QueuedInlineBubblesView` + `EditingQueuedBannerView`).
@available(*, deprecated, message: "PocketIon UE v3 renders queued messages inline via QueuedInlineBubblesView. Remove .queuedMessages sheet wiring from ChatComposerView.")
public struct QueuedMessagesSheetView: View {
    @Bindable public var store: AntigravitySessionStore
    public var cascadeId: String
    public var onEditItem: ((String) -> Void)?
    public var onDismiss: (() -> Void)?

    public init(
        store: AntigravitySessionStore,
        cascadeId: String,
        onEditItem: ((String) -> Void)? = nil,
        onDismiss: (() -> Void)? = nil
    ) {
        self.store = store
        self.cascadeId = cascadeId
        self.onEditItem = onEditItem
        self.onDismiss = onDismiss
    }

    private var lang: AppLanguage { store.appearancePreferences.language }

    private var items: [QueuedMessageItem] {
        guard !cascadeId.isEmpty else { return [] }
        return store.queuedMessages.filter { $0.cascadeId == cascadeId }
    }

    private var captionState: QueuedInlineCaptionState {
        let isHostOnline = !store.hasPairedBackend || store.isSummaryHostOnline(store.activeSummary)
        if store.isDeviceNetworkReachable && isHostOnline {
            return .online
        }
        let host = store.activeSummary?.originHostName?.trimmingCharacters(in: .whitespacesAndNewlines)
            ?? store.activeHost.hostname.trimmingCharacters(in: .whitespacesAndNewlines)
        return .offline(hostName: host)
    }

    /// Retained deprecated signature for source compatibility during UE v3 migration.
    public static func preferredDetentHeight(
        for items: [QueuedMessageItem],
        measuredChromeHeight: CGFloat? = nil,
        measuredRowHeights: [String: CGFloat] = [:]
    ) -> CGFloat {
        let chromeHeight = measuredChromeHeight ?? 96
        guard !items.isEmpty else { return 216 }
        let estimatedRows = CGFloat(items.count) * 64
        return min(max((chromeHeight + estimatedRows).rounded(.up), 216), 520)
    }

    public var body: some View {
        ScrollView {
            QueuedInlineBubblesView(
                items: items,
                captionState: captionState,
                lang: lang,
                onEdit: { item in
                    onEditItem?(item.id)
                },
                onUnsend: { item in
                    store.removeQueuedMessage(id: item.id)
                },
                onSendNow: {
                    let ids = items.map(\.id)
                    for id in ids {
                        store.steerOrSendQueuedMessage(id: id)
                    }
                    onDismiss?()
                },
                onReedit: { _ in }
            )
            .padding(.horizontal, PocketIonSpacing.s16)
            .padding(.vertical, PocketIonSpacing.s20)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
        .antigravityLiquidGlassSheetSurface(isNativeSheet: true)
        .pocketIonModalSheetPresentation(
            preset: .custom([.height(Self.preferredDetentHeight(for: items)), .large])
        )
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("queued-messages-sheet")
        .onChange(of: items.isEmpty) { _, isEmpty in
            if isEmpty {
                onDismiss?()
            }
        }
    }
}
