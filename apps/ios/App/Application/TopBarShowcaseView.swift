import SwiftUI
import AntigravityData

/// Every kind of page bar under each other, for the pictures and the measurements of `UE18_TOP_BAR`.
/// Made-up data; nothing here does anything when tapped.
struct TopBarShowcaseView: View {
    let store: AntigravitySessionStore

    private var lang: AppLanguage { store.appearancePreferences.language }

    var body: some View {
        ScrollView {
            VStack(spacing: PocketIonSpec.Distance.edge) {
                sample(1) {
                    PocketIonPageBar(title: lang.t("Settings", "设置"), keepsButtonsBesideSystemBar: true) { back }
                }
                sample(2) {
                    PocketIonPageBar(title: "Features & What's New", keepsButtonsBesideSystemBar: true) {
                        back
                    } trailing: {
                        twoButtons
                    }
                }
                sample(3) {
                    PocketIonPageBar(title: "开源许可与致谢", keepsButtonsBesideSystemBar: true) {
                        back
                    } trailing: {
                        twoButtons
                    }
                }
                sample(4) {
                    PocketIonPageBar(
                        title: lang.t("Rate limiter plan", "限流方案"),
                        subtitle: lang.t("Add a rate limiter to transfers", "给转账接口加限流"),
                        keepsButtonsBesideSystemBar: true
                    ) {
                        back
                    } trailing: {
                        button("square.and.arrow.up", lang.t("Share", "分享"))
                    }
                }
                sample(5) {
                    PocketIonPageBar(title: "", keepsButtonsBesideSystemBar: true) { back } trailing: { twoButtons }
                }
                sample(6) {
                    PocketIonPageBar(titleStaysInBar: true, keepsButtonsBesideSystemBar: true, backdropFadeHeight: 0) {
                        PocketIonGlassHostPillLabel(name: "Demo-Mac", shown: .init(.online), isInteractive: false, lang: lang)
                            .frame(maxWidth: .infinity)
                    } leading: {
                        button("sidebar.left", lang.t("Open sidebar", "打开侧边栏"))
                    } trailing: {
                        button("magnifyingglass", PocketIonWords.searchConversations(lang))
                    }
                }
                sample(7) { conversationBar(isOffline: false) }
                sample(8) { conversationBar(isOffline: true) }
            }
            .padding(.vertical, PocketIonSpec.Distance.edge)
        }
        .background(AntigravityTheme.canvasObsidian.ignoresSafeArea())
    }

    /// The bars are measured by this container; the ids inside stay their own.
    private func sample(_ number: Int, @ViewBuilder bar: () -> some View) -> some View {
        bar()
            .accessibilityElement(children: .contain)
            .accessibilityIdentifier("top-bar-sample-\(number)")
    }

    private var back: some View {
        AntigravityBackButton(
            diameter: PocketIonMetrics.GlassControl.iconButtonSize,
            accessibilityLabel: lang.t("Back", "返回"),
            accessibilityIdentifier: "top-bar-back",
            action: {}
        )
    }

    private var twoButtons: some View {
        HStack(spacing: PocketIonSpec.Distance.inline) {
            button("pencil", PocketIonWords.edit(lang))
            button("ellipsis", lang.t("More", "更多"))
        }
    }

    private func button(_ systemImage: String, _ label: String) -> some View {
        AntigravityGlassIconButton(
            systemImage: systemImage,
            diameter: PocketIonMetrics.GlassControl.iconButtonSize,
            iconSize: PocketIonMetrics.GlassControl.iconGlyphSize,
            accessibilityLabel: label,
            accessibilityIdentifier: "top-bar-\(systemImage)",
            action: {}
        )
    }

    private func conversationBar(isOffline: Bool) -> some View {
        PocketIonPageBar(keepsButtonsBesideSystemBar: true) {
            VStack(alignment: .leading, spacing: PocketIonSpec.Distance.lines) {
                PocketIonPageBarName(lang.t("Add a rate limiter to the transfers endpoint", "给转账接口加一个令牌桶限流"))
                HStack(spacing: PocketIonSpacing.s4) {
                    if isOffline { PocketIonStatusDot(slot: .coral, diameter: 7) }
                    Text("ledger-svc · main")
                        .pocketIonPageBarDetailFont()
                        .foregroundStyle(
                            isOffline ? PocketIonAccentSlot.coral.textColor : AntigravityTheme.inkSecondary
                        )
                        .lineLimit(1)
                }
            }
        } leading: {
            back
        } trailing: {
            button("ellipsis", PocketIonWords.moreOptions(lang))
        }
    }
}
