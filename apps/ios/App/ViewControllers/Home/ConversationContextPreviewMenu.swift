import SwiftUI
import AntigravityData
#if canImport(UIKit)
import UIKit
#endif

/// Builds a client-side Markdown summary for a conversation without issuing additional RPCs.
enum ConversationSummaryExportBuilder {
    @MainActor
    static func markdown(
        for summary: CascadeSummary?,
        fallbackTitle: String,
        projectName: String?,
        language: AppLanguage,
        store: AntigravitySessionStore
    ) -> String {
        let title = summary.map { store.displayTitle(for: $0) } ?? fallbackTitle
        var lines: [String] = ["# \(title)"]

        var meta: [String] = []
        if let projectName, !projectName.isEmpty {
            meta.append(language.t("Project: \(projectName)", "项目：\(projectName)"))
        }
        if let summary {
            let statusText: String = {
                switch summary.status {
                case .waiting: return language.t("Needs you", "待你处理")
                case .inProgress, .pending: return language.t("Running", "运行中")
                case .done: return language.t("Done", "已完成")
                case .error: return language.t("Error", "出错")
                default: return language.t("Idle", "空闲")
                }
            }()
            meta.append(language.t("Status: \(statusText)", "状态：\(statusText)"))
            if !summary.modelLabel.isEmpty {
                meta.append(language.t("Model: \(summary.modelLabel)", "模型：\(summary.modelLabel)"))
            }
            if !summary.branchName.isEmpty {
                meta.append(language.t("Branch: `\(summary.branchName)`", "分支：`\(summary.branchName)`"))
            }
            if summary.totalAdditions > 0 || summary.totalDeletions > 0 {
                meta.append(language.t("Diff: +\(summary.totalAdditions) -\(summary.totalDeletions)", "变更：+\(summary.totalAdditions) -\(summary.totalDeletions)"))
            }
        }
        if !meta.isEmpty {
            lines.append("")
            lines.append(meta.joined(separator: " · "))
        }

        if let summary {
            if let pending = summary.pendingInteractionTitle?.trimmingCharacters(in: .whitespacesAndNewlines), !pending.isEmpty {
                lines.append("")
                lines.append("## \(language.t("Pending Action", "待确认操作"))")
                lines.append(pending)
            }
            if let preview = summary.lastMessagePreview?.trimmingCharacters(in: .whitespacesAndNewlines), !preview.isEmpty {
                lines.append("")
                lines.append("## \(language.t("Latest Summary", "最新摘要"))")
                lines.append(preview)
            } else if !summary.statusSubtitle.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                lines.append("")
                lines.append(summary.statusSubtitle)
            }
        }

        return lines.joined(separator: "\n")
    }

    #if canImport(UIKit)
    @MainActor
    static func presentShareSheet(markdown: String) {
        guard let windowScene = UIApplication.shared.connectedScenes
            .compactMap({ $0 as? UIWindowScene })
            .first(where: { $0.activationState == .foregroundActive })
            ?? UIApplication.shared.connectedScenes.compactMap({ $0 as? UIWindowScene }).first,
              let rootVC = windowScene.windows.first(where: { $0.isKeyWindow })?.rootViewController
            ?? windowScene.windows.first?.rootViewController else {
            UIPasteboard.general.string = markdown
            return
        }
        var presenter = rootVC
        while let presented = presenter.presentedViewController {
            presenter = presented
        }
        let activity = UIActivityViewController(activityItems: [markdown], applicationActivities: nil)
        if let popover = activity.popoverPresentationController {
            popover.sourceView = presenter.view
            popover.sourceRect = CGRect(
                x: presenter.view.bounds.midX,
                y: presenter.view.bounds.midY,
                width: 1,
                height: 1
            )
            popover.permittedArrowDirections = []
        }
        presenter.present(activity, animated: true)
    }
    #endif
}

/// Reusable Board 023 Conversation Context Preview Card (`r=24pt`, `surfaceCard`,
/// `34×28` leading brand monochrome mark + status dot, `16pt semibold` title,
/// `13pt` metadata subtitle, and concise body excerpt).
struct ConversationContextPreviewCardView: View {
    let title: String
    let metadataLine: String
    let excerpt: String?
    let statusDotColor: Color?

    var body: some View {
        VStack(alignment: .leading, spacing: PocketIonSpacing.s12) {
            HStack(alignment: .center, spacing: PocketIonSpacing.s12) {
                AntigravityBrandMonochromeMark(
                    tint: AntigravityTheme.inkReading,
                    size: 22,
                    statusDotColor: statusDotColor
                )
                .frame(
                    width: PocketIonSpacing.rowLeadSlotWidth,
                    height: PocketIonSpacing.rowLeadSlotHeight,
                    alignment: .center
                )

                VStack(alignment: .leading, spacing: PocketIonSpacing.s2) {
                    Text(title)
                        .pocketIonFont(.calloutSemibold, maxPointSize: 20)
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .lineLimit(2)

                    if !metadataLine.isEmpty {
                        Text(metadataLine)
                            .pocketIonFont(.footnote, maxPointSize: 16)
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                            .lineLimit(1)
                    }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
            }

            if let excerpt, !excerpt.isEmpty {
                Text(excerpt)
                    .pocketIonFont(.subhead, maxPointSize: 18)
                    .lineSpacing(3)
                    .foregroundStyle(AntigravityTheme.inkLabel)
                    .lineLimit(4)
                    .fixedSize(horizontal: false, vertical: true)
            }
        }
        .padding(PocketIonSpacing.s16)
        .background(
            RoundedRectangle(cornerRadius: PocketIonRadii.menu, style: .continuous)
                .fill(AntigravityTheme.surfaceCard)
        )
        .overlay(
            RoundedRectangle(cornerRadius: PocketIonRadii.menu, style: .continuous)
                .strokeBorder(AntigravityTheme.glassHairline, lineWidth: 1)
        )
        .accessibilityIdentifier("context-preview-card")
    }
}

/// State `UE03_CONTEXT_MENU_PIN` (Board 023): Long-Press Rich Context Preview & Glass Action Menu.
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
        guard let status = targetSummary?.status else { return false }
        return status == .inProgress || status == .pending || status == .waiting
    }

    private var previewStatusDotColor: Color? {
        guard let summary = targetSummary else { return nil }
        switch summary.status {
        case .waiting:
            return PocketIonAccentSlot.amber.swatchColor
        case .inProgress, .pending:
            return PocketIonAccentSlot.ionBlue.swatchColor
        case .error:
            return PocketIonAccentSlot.coral.swatchColor
        default:
            return summary.isUnread ? PocketIonAccentSlot.emerald.swatchColor : nil
        }
    }

    private var previewMetadataLine: String {
        var parts: [String] = []
        if let project = targetProject {
            parts.append(project.name)
        } else if let slug = targetSummary?.projectSlug,
                  !slug.isEmpty,
                  !AntigravityCloudDetector.isExplicitNoProjectSelection(slug) {
            parts.append(slug)
        }
        if let summary = targetSummary {
            switch summary.status {
            case .waiting:
                parts.append(lang.t("Needs you", "待你处理"))
            case .inProgress, .pending:
                parts.append(lang.t("Running", "运行中"))
            case .error:
                parts.append(lang.t("Error", "出错"))
            default:
                if !summary.modelLabel.isEmpty {
                    parts.append(summary.modelLabel)
                }
            }
            let rel = AppLocalizationFormatter.localizeRelativeTime(summary.relativeTimeLabel, language: lang)
            if !rel.isEmpty {
                parts.append(rel)
            }
        }
        return parts.joined(separator: " · ")
    }

    private var previewExcerpt: String? {
        guard let summary = targetSummary else { return nil }
        if let preview = summary.lastMessagePreview?.trimmingCharacters(in: .whitespacesAndNewlines),
           !preview.isEmpty {
            return preview
        }
        if let pending = summary.pendingInteractionTitle?.trimmingCharacters(in: .whitespacesAndNewlines),
           !pending.isEmpty {
            return pending
        }
        let subtitle = summary.statusSubtitle.trimmingCharacters(in: .whitespacesAndNewlines)
        return subtitle.isEmpty ? nil : subtitle
    }

    private var exportMarkdown: String {
        ConversationSummaryExportBuilder.markdown(
            for: targetSummary,
            fallbackTitle: targetTitle,
            projectName: targetProject?.name,
            language: lang,
            store: store
        )
    }

    public var body: some View {
        ZStack(alignment: .topLeading) {
            Rectangle()
                .fill(.ultraThinMaterial)
                .overlay(AntigravityTheme.sheetScrimOverlay)
                .ignoresSafeArea()
                .contentShape(Rectangle())
                .onTapGesture { onDismiss?() }

            ScrollView(.vertical, showsIndicators: false) {
                VStack(alignment: .leading, spacing: PocketIonSpacing.s12) {
                    ConversationContextPreviewCardView(
                        title: targetTitle,
                        metadataLine: previewMetadataLine,
                        excerpt: previewExcerpt,
                        statusDotColor: previewStatusDotColor
                    )

                    contextActionMenuCard
                }
                .padding(.horizontal, PocketIonSpacing.s16)
                .padding(.top, PocketIonSpacing.s24)
                .padding(.bottom, PocketIonSpacing.s24)
            }
        }
        .alert(lang.t("Rename conversation", "重命名会话"), isPresented: $isRenameAlertPresented) {
            TextField(lang.t("Conversation name", "会话名称"), text: $renameDraftTitle)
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
            title: lang.t("Delete conversation?", "删除此会话？"),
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

    // MARK: - Floating Glass Context Menu (250pt, r=22pt, leading icons, hairline group dividers)

    private var contextActionMenuCard: some View {
        let menuGroups = ConversationMenuModel.build(
            surface: .list,
            conversation: targetSummary,
            host: store.activeHost,
            isRunningOverride: isActive,
            isPersistedOverride: !targetCascadeId.isEmpty
        )
        return VStack(spacing: 0) {
            ForEach(Array(menuGroups.enumerated()), id: \.element.id) { groupIdx, group in
                if groupIdx > 0 {
                    hairline
                }
                ForEach(group.items) { item in
                    if item.id == .exportSummary {
                        ShareLink(item: exportMarkdown) {
                            HStack(spacing: PocketIonSpacing.s12) {
                                Image(systemName: item.iconKey.sfSymbolName)
                                    .font(.system(size: PocketIonMetrics.IconSize.row - 2, weight: .medium))
                                    .foregroundStyle(AntigravityTheme.inkReading)
                                    .frame(width: 20, alignment: .center)
                                    .accessibilityHidden(true)
                                Text(item.localizedLabel(isChinese: lang == .zhHans))
                                    .pocketIonFont(.callout, maxPointSize: 19)
                                    .foregroundStyle(AntigravityTheme.inkReading)
                                    .fixedSize(horizontal: false, vertical: true)
                                    .multilineTextAlignment(.leading)
                                Spacer(minLength: 0)
                            }
                            .padding(.horizontal, PocketIonSpacing.s16)
                            .padding(.vertical, PocketIonSpacing.s10)
                            .frame(minHeight: 44)
                            .contentShape(Rectangle())
                        }
                        .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.99, pressedOpacity: 0.78))
                        .accessibilityIdentifier("menu-action-export")
                    } else {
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
        .frame(width: 250)
        .antigravityLiquidGlassPopover(cornerRadius: PocketIonRadii.popover)
        .contextMenu {
            ConversationMenuView(
                groups: menuGroups,
                isChinese: lang == .zhHans,
                onStop: { handleContextMenuAction(.stop) },
                onPinToggle: { handleContextMenuAction(.pinToggle) },
                onUnreadToggle: { handleContextMenuAction(.unreadToggle) },
                onRename: { handleContextMenuAction(.rename) },
                onExportSummary: { handleContextMenuAction(.exportSummary) },
                onCopyID: { handleContextMenuAction(.copyID) },
                onArchiveToggle: { handleContextMenuAction(.archiveToggle) },
                onDelete: { handleContextMenuAction(.delete) }
            )
        }
    }

    private func contextMenuAccessibilityId(for id: ConversationMenuItemID) -> String {
        switch id {
        case .stop: return "menu-action-stop"
        case .pinToggle: return "menu-action-pin"
        case .unreadToggle: return "menu-action-unread"
        case .rename: return "menu-action-rename"
        case .exportSummary: return "menu-action-export"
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
        case .exportSummary:
            #if canImport(UIKit)
            ConversationSummaryExportBuilder.presentShareSheet(markdown: exportMarkdown)
            #endif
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

    private var hairline: some View {
        Rectangle()
            .fill(AntigravityTheme.subtleDivider)
            .frame(height: 0.5)
            .accessibilityHidden(true)
    }

    private func menuRowButton(
        title: String,
        symbol: String,
        isDestructive: Bool,
        accessibilityId: String,
        action: @escaping () -> Void
    ) -> some View {
        let fg = isDestructive ? PocketIonAccentSlot.coral.textColor : AntigravityTheme.inkReading
        return Button {
            if isDestructive {
                AntigravityHaptics.softImpact()
            } else {
                AntigravityHaptics.selection()
            }
            action()
        } label: {
            HStack(spacing: PocketIonSpacing.s12) {
                Image(systemName: symbol)
                    .font(.system(size: PocketIonMetrics.IconSize.row - 2, weight: .medium))
                    .foregroundStyle(fg)
                    .frame(width: 20, alignment: .center)
                    .accessibilityHidden(true)
                Text(title)
                    .pocketIonFont(.callout, maxPointSize: 19)
                    .foregroundStyle(fg)
                    .fixedSize(horizontal: false, vertical: true)
                    .multilineTextAlignment(.leading)
                Spacer(minLength: 0)
            }
            .padding(.horizontal, PocketIonSpacing.s16)
            .padding(.vertical, PocketIonSpacing.s10)
            .frame(minHeight: 44)
            .contentShape(Rectangle())
        }
        .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.99, pressedOpacity: 0.78))
        .accessibilityIdentifier(accessibilityId)
    }
}
