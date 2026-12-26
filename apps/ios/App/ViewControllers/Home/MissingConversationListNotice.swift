import AntigravityData
import SwiftUI

/// Says that the conversations on screen are old or missing, so an empty list is not taken for the truth.
struct MissingConversationListNotice: View {
    let store: AntigravitySessionStore
    let lang: AppLanguage

    var body: some View {
        HStack(spacing: PocketIonSpacing.s8) {
            Circle()
                .fill(AntigravityTheme.statusError)
                .frame(width: 7, height: 7)
                .accessibilityHidden(true)
            Text(PocketIonWords.couldnt(lang.t("load conversations", "加载对话"), lang))
                .font(.footnote.weight(.medium))
                .foregroundStyle(AntigravityTheme.textPrimary)
                .frame(maxWidth: .infinity, alignment: .leading)
            let isWorking = store.isReloadingSelectedConversationList
            Button {
                Task { await store.reloadMissingConversationList() }
            } label: {
                // The word keeps its room under the ring, so the button keeps its size.
                Text(PocketIonWords.retry(lang))
                    .font(.footnote.weight(.semibold))
                    .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                    .opacity(isWorking ? 0 : 1)
                    .overlay {
                        if isWorking { PocketIonRingSpinner(tint: AntigravityTheme.accentPeriwinkle) }
                    }
                    .padding(.horizontal, PocketIonSpacing.s12)
                    .frame(minHeight: PocketIonMetrics.minTouchTargetPt)
                    .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .allowsHitTesting(!isWorking)
            .accessibilityLabel(PocketIonWords.retry(lang))
            .accessibilityValue(isWorking ? PocketIonWords.loading(lang.t("conversations", "对话"), lang) : "")
            .accessibilityIdentifier("btn-missing-conversation-list-retry")
        }
        .padding(.leading, PocketIonSpacing.s14)
        .frame(minHeight: 44)
        .background(AntigravityTheme.surfaceCard)
        .clipShape(RoundedRectangle(cornerRadius: PocketIonRadii.card, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: PocketIonRadii.card, style: .continuous)
                .strokeBorder(AntigravityTheme.statusError.opacity(0.35), lineWidth: 1)
        )
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("missing-conversation-list-notice")
    }
}

/// Watches the store by itself, so that a refresh does not redraw the whole drawer.
struct DrawerMissingConversationListNotice: View {
    let store: AntigravitySessionStore
    let lang: AppLanguage

    var body: some View {
        if store.isSelectedConversationListMissing {
            MissingConversationListNotice(store: store, lang: lang)
                .padding(.horizontal, PocketIonSpacing.s16)
                .padding(.vertical, PocketIonSpacing.s8)
        }
    }
}
