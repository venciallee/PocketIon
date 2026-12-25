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
            Text(lang.t("Couldn't load conversations", "会话列表加载失败"))
                .font(.footnote.weight(.medium))
                .foregroundStyle(AntigravityTheme.textPrimary)
                .frame(maxWidth: .infinity, alignment: .leading)
            if store.isReloadingSelectedConversationList {
                ProgressView()
                    .controlSize(.small)
                    .padding(.horizontal, PocketIonSpacing.s12)
                    .accessibilityLabel(lang.t("Loading conversations", "正在加载会话"))
            } else {
                Button {
                    Task { await store.reloadMissingConversationList() }
                } label: {
                    Text(lang.t("Retry", "重试"))
                        .font(.footnote.weight(.semibold))
                        .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                        .padding(.horizontal, PocketIonSpacing.s12)
                        .frame(minHeight: 44)
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityIdentifier("btn-missing-conversation-list-retry")
            }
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
