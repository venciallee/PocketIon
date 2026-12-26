import SwiftUI
import AntigravityData
#if canImport(UIKit)
import UIKit
#endif

/// State `UE03_CONTEXT_MENU_PIN` (Board 023): what a long press on a conversation shows, and what can be done with it.
public struct ConversationContextPreviewMenu: View {
    @Bindable public var store: AntigravitySessionStore
    public var targetCascadeId: String
    public var onDismiss: (() -> Void)?

    @State private var isRenameAlertPresented: Bool = false
    @State private var renameDraftTitle: String = ""
    @State private var isDeleteConfirmPresented: Bool = false

    public init(
        store: AntigravitySessionStore,
        targetCascadeId: String = "cas-flaky-settlement",
        onDismiss: (() -> Void)? = nil
    ) {
        self.store = store
        self.targetCascadeId = targetCascadeId
        self.onDismiss = onDismiss
    }

    private var lang: AppLanguage {
        store.appearancePreferences.language
    }

    private var targetSummary: CascadeSummary? {
        store.summaries.first(where: { $0.cascadeId == targetCascadeId })
    }

    private var targetTitle: String {
        if let summary = targetSummary {
            return store.displayTitle(for: summary)
        }
        return lang.t("Conversation", "对话")
    }

    private var targetProject: ProjectWorkspace? {
        guard let summary = targetSummary else { return nil }
        let summaryIsCloud = store.isSummaryCloudRuntime(summary)
        return store.projects.first(where: { proj in
            !proj.isNoProject
                && (proj.runtime == .cloud) == summaryIsCloud
                && (proj.id == summary.projectSlug || proj.name == summary.projectSlug)
        })
    }

    private var isPinned: Bool {
        targetSummary?.isPinned ?? false
    }

    private var isUnread: Bool {
        targetSummary?.isUnread ?? false
    }

    private var isArchived: Bool {
        targetSummary?.isArchived ?? false
    }

    private var isActive: Bool {
        guard let summary = targetSummary else { return false }
        return summary.isEffectivelyRunning || summary.status == .waiting || summary.status == .blocked
    }

    private var placeLabel: String? {
        if let project = targetProject { return project.name }
        guard let slug = targetSummary?.projectSlug, !AntigravityCloudDetector.isExplicitNoProjectSelection(slug) else {
            return nil
        }
        return slug
    }

    public var body: some View {
        PocketIonModalSheet(
            .short,
            header: .title(lang.t("Conversation", "对话")),
            identifiers: .init(close: "btn-close-context-preview"),
            onClose: onDismiss
        ) {
            if let targetSummary {
                ConversationContextPreviewCardView(
                    summary: targetSummary,
                    title: targetTitle,
                    placeLabel: placeLabel,
                    isAnimated: !store.isVerificationMode,
                    lang: lang
                )
            }

            ForEach(menuGroups) { group in
                PocketIonSheetSection {
                    ForEach(group.items) { item in
                        menuRowButton(
                            title: item.localizedLabel(isChinese: lang == .zhHans),
                            symbol: item.iconKey.sfSymbolName,
                            isDestructive: item.isDestructive,
                            accessibilityId: contextMenuAccessibilityId(for: item.id)
                        ) {
                            handleContextMenuAction(item.id)
                        }
                    }
                }
            }
        }
        .accessibilityIdentifier("sheet-context-preview")
        .alert(lang.t("Rename conversation", "重命名对话"), isPresented: $isRenameAlertPresented) {
            TextField(lang.t("Conversation name", "对话名称"), text: $renameDraftTitle)
            Button(lang.t("Cancel", "取消"), role: .cancel) {}
            Button(lang.t("Save", "保存")) {
                let trimmed = renameDraftTitle.trimmingCharacters(in: .whitespacesAndNewlines)
                if !trimmed.isEmpty {
                    store.renameCascade(targetCascadeId, newTitle: trimmed)
                }
                onDismiss?()
            }
            .disabled(renameDraftTitle.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
        }
        .pocketIonConfirmDialog(
            isPresented: $isDeleteConfirmPresented,
            title: lang.t("Delete conversation?", "删除此对话？"),
            message: lang.t(
                "\"\(targetTitle)\" will be permanently deleted.",
                "“\(targetTitle)”将被永久删除，无法恢复。"
            ),
            confirmTitle: lang.t("Delete", "删除"),
            confirmRole: .destructive,
            cancelTitle: lang.t("Cancel", "取消"),
            onConfirm: {
                store.deleteCascade(targetCascadeId)
                onDismiss?()
            }
        )
    }

    // MARK: - What can be done

    private var menuGroups: [ConversationMenuGroup] {
        ConversationMenuModel.build(
            surface: .list,
            conversation: targetSummary,
            host: store.activeHost,
            isRunningOverride: isActive,
            isPersistedOverride: !targetCascadeId.isEmpty
        )
    }

    private func contextMenuAccessibilityId(for id: ConversationMenuItemID) -> String {
        switch id {
        case .stop: return "menu-action-stop"
        case .pinToggle: return "menu-action-pin"
        case .unreadToggle: return "menu-action-unread"
        case .rename: return "menu-action-rename"
        case .copyID: return "menu-action-copy-id"
        case .archiveToggle: return "menu-action-archive"
        case .delete: return "menu-action-delete"
        default: return "menu-action-\(id.rawValue)"
        }
    }

    private func handleContextMenuAction(_ id: ConversationMenuItemID) {
        switch id {
        case .stop:
            store.stopCascadeStreaming(targetCascadeId)
            onDismiss?()
        case .pinToggle:
            store.togglePinCascade(targetCascadeId)
            onDismiss?()
        case .unreadToggle:
            store.toggleUnreadCascade(targetCascadeId)
            onDismiss?()
        case .rename:
            renameDraftTitle = targetTitle
            isRenameAlertPresented = true
        case .copyID:
            #if canImport(UIKit)
            UIPasteboard.general.string = targetCascadeId
            #endif
            store.notifyConversationIdCopied(targetCascadeId)
            onDismiss?()
        case .archiveToggle:
            store.setCascadeArchived(targetCascadeId, isArchived: !isArchived)
            onDismiss?()
        case .delete:
            isDeleteConfirmPresented = true
        default:
            break
        }
    }

    private func menuRowButton(
        title: String,
        symbol: String,
        isDestructive: Bool,
        accessibilityId: String,
        action: @escaping () -> Void
    ) -> some View {
        Button {
            if isDestructive {
                AntigravityHaptics.softImpact()
            } else {
                AntigravityHaptics.selection()
            }
            action()
        } label: {
            PocketIonListRow(
                leading: .bareSymbol(
                    systemName: symbol,
                    color: isDestructive ? PocketIonAccentSlot.coral.textColor : AntigravityTheme.inkSecondary
                ),
                title: title,
                titleColor: isDestructive ? PocketIonAccentSlot.coral.textColor : AntigravityTheme.inkReading,
                titleWeight: .regular
            )
        }
        .buttonStyle(.pocketIonRow)
        .accessibilityIdentifier(accessibilityId)
    }
}
