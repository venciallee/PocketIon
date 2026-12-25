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
            PocketIonCapsuleButton(
                lang.t("Retry", "重试"),
                role: .secondary,
                size: .compact,
                isLoading: store.isReloadingSelectedConversationList,
                // ui-standard-allow: ios-word only read aloud, the ring says it to the eye
                workingLabel: lang.t("Loading conversations", "正在加载会话"),
                accessibilityIdentifier: "btn-missing-conversation-list-retry"
            ) {
                Task { await store.reloadMissingConversationList() }
            }
        }
        .padding(.leading, PocketIonSpacing.s14)
        .padding(.trailing, PocketIonSpacing.s4)
        .padding(.vertical, PocketIonSpacing.s4)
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
