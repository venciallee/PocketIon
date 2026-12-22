import SwiftUI
import AntigravityData
#if canImport(UIKit)
import UIKit
#endif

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
        guard let summary = targetSummary else { return false }
        return summary.isEffectivelyRunning || summary.status == .waiting || summary.status == .blocked
    }

    private var previewStatusDotColor: Color? {
        guard let summary = targetSummary else { return nil }
        if summary.status == .waiting || summary.status == .blocked {
            return PocketIonAccentSlot.amber.swatchColor
        }
        if summary.isEffectivelyRunning {
            return PocketIonAccentSlot.ionBlue.swatchColor
        }
        if summary.status == .error {
            return PocketIonAccentSlot.coral.swatchColor
        }
        return summary.isUnread ? PocketIonAccentSlot.emerald.swatchColor : nil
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
            if summary.status == .waiting || summary.status == .blocked {
                parts.append(lang.t("Needs you", "待你处理"))
            } else if summary.isBackgroundWorking {
                let bgCount = summary.effectiveRunningBackgroundTaskCount
                parts.append(
                    bgCount == 1
                        ? lang.t("1 task running", "1 个后台任务运行中")
                        : lang.t("\(bgCount) tasks running", "\(bgCount) 个后台任务运行中")
                )
            } else if summary.isEffectivelyRunning {
                parts.append(lang.t("Running", "运行中"))
            } else if summary.status == .error {
                parts.append(lang.t("Error", "出错"))
            } else if !summary.modelLabel.isEmpty {
                parts.append(summary.modelLabel)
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
