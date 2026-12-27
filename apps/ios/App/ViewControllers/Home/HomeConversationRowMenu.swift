import SwiftUI
import AntigravityData
#if canImport(UIKit)
import UIKit
#endif

/// What a Home row's menu asks for before it acts. The page keeps it, not the row: a row leaves its list as soon as
/// its run ends or it is read, and would take an open dialog with it.
enum HomeConversationDialog: Equatable {
    case rename(cascadeId: String, title: String)
    case delete(cascadeId: String)
}

/// Long-press on a Home row (UE `v2-ios-menu-home`): a preview of the conversation and the shared menu under it.
struct HomeConversationRowMenu: ViewModifier {
    let store: AntigravitySessionStore
    let summary: CascadeSummary
    let placeLabel: String
    @Binding var dialog: HomeConversationDialog?

    /// The width of a Home card on the design's `402` screen; a narrower screen makes it smaller.
    private static let previewWidth: CGFloat = 370

    private var lang: AppLanguage { store.appearancePreferences.language }
    private var cascadeId: String { summary.cascadeId }
    private var title: String { store.displayTitle(for: summary) }

    private var isActive: Bool {
        summary.isEffectivelyRunning || summary.status == .waiting || summary.status == .blocked
    }

    func body(content: Content) -> some View {
        content.contextMenu {
            menu
        } preview: {
            ConversationContextPreviewCardView(
                summary: summary,
                needsYou: store.approvalSyncCoordinator.isSummaryWaitingForApproval(summary),
                title: title,
                placeLabel: placeLabel,
                isAnimated: !store.isVerificationMode,
                lang: lang
            )
            .frame(idealWidth: Self.previewWidth, maxWidth: Self.previewWidth)
        }
    }

    private var menu: some View {
        ConversationMenuView(
            groups: ConversationMenuModel.build(
                surface: .list,
                conversation: summary,
                host: store.activeHost,
                isRunningOverride: isActive
            ),
            isChinese: lang == .zhHans,
            onStop: {
                AntigravityHaptics.sent()
                store.stopCascadeStreaming(cascadeId)
            },
            onPinToggle: { store.togglePinCascade(cascadeId) },
            onUnreadToggle: { store.toggleUnreadCascade(cascadeId) },
            onRename: { dialog = .rename(cascadeId: cascadeId, title: title) },
            onCopyID: {
                #if canImport(UIKit)
                UIPasteboard.general.string = cascadeId
                #endif
                store.notifyConversationIdCopied(cascadeId)
            },
            onArchiveToggle: { store.setCascadeArchived(cascadeId, isArchived: !summary.isArchived) },
            onDelete: { dialog = .delete(cascadeId: cascadeId) }
        )
    }
}

/// Rename and Delete for the rows of one page. `isFront` is false while a sheet with rows of its own covers the page.
struct HomeConversationDialogs: ViewModifier {
    let store: AntigravitySessionStore
    @Binding var dialog: HomeConversationDialog?
    var isFront: Bool = true

    @State private var draftTitle = ""

    private var lang: AppLanguage { store.appearancePreferences.language }
    private var trimmedDraft: String { draftTitle.trimmingCharacters(in: .whitespacesAndNewlines) }

    private var renameTarget: String? {
        guard isFront, case .rename(let cascadeId, _) = dialog else { return nil }
        return cascadeId
    }

    private var deleteTarget: String? {
        guard isFront, case .delete(let cascadeId) = dialog else { return nil }
        return cascadeId
    }

    func body(content: Content) -> some View {
        content
            .onChange(of: dialog) { _, new in
                if case .rename(_, let title) = new { draftTitle = title }
            }
            .alert(
                PocketIonWords.renameConversation(lang),
                isPresented: Binding(get: { renameTarget != nil }, set: { if !$0 { dialog = nil } }),
                presenting: renameTarget
            ) { cascadeId in
                TextField(PocketIonWords.conversationName(lang), text: $draftTitle)
                Button(PocketIonWords.cancel(lang), role: .cancel) {}
                Button(lang.t("Save", "保存")) {
                    guard !trimmedDraft.isEmpty else { return }
                    store.renameCascade(cascadeId, newTitle: trimmedDraft)
                }
                .disabled(trimmedDraft.isEmpty)
            }
            .pocketIonAlert(
                Binding(get: { deleteTarget }, set: { if $0 == nil { dialog = nil } }),
                language: lang,
                words: { _ in .deleteConversation(lang) },
                onConfirm: { store.deleteCascade($0) }
            )
    }
}
