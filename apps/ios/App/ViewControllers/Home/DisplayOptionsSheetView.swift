import SwiftUI
import AntigravityData

/// Display options of the list of conversations (`UE02_DISPLAY_OPTIONS`). Every choice applies when it is tapped.
public struct DisplayOptionsSheetView: View {
    @Bindable public var store: AntigravitySessionStore
    public var onDismiss: (() -> Void)?

    public typealias GroupByOption = DisplayGroupBy
    public typealias ConversationSortField = AntigravityData.ConversationSortField

    public enum SortOrderDirection: String, CaseIterable, Identifiable {
        case newestFirst = "Newest First"
        case oldestFirst = "Oldest First"

        public var id: String { rawValue }

        public func localizedTitle(for language: AppLanguage) -> String {
            switch self {
            case .newestFirst: return language.t("Newest", "最新优先")
            case .oldestFirst: return language.t("Oldest", "最早优先")
            }
        }
    }

    public init(store: AntigravitySessionStore, onDismiss: (() -> Void)? = nil) {
        self.store = store
        self.onDismiss = onDismiss
    }

    private var lang: AppLanguage {
        store.appearancePreferences.language
    }

    private var currentSortDirection: SortOrderDirection {
        store.displayOptions.newestFirst ? .newestFirst : .oldestFirst
    }

    private var autoPinBinding: Binding<Bool> {
        Binding(
            get: { store.displayOptions.autoPinOnMessage },
            set: { newValue in
                AntigravityHaptics.selection()
                store.updateDisplayOptions { $0.autoPinOnMessage = newValue }
            }
        )
    }

    private var archivedOnlyBinding: Binding<Bool> {
        Binding(
            get: { store.displayOptions.archivedOnly },
            set: { newValue in
                AntigravityHaptics.selection()
                store.updateDisplayOptions { $0.archivedOnly = newValue }
            }
        )
    }

    private func localizedSortProjectsOrder(_ raw: String) -> String {
        switch raw {
        case "Custom Order": return lang.t("Custom Order", "自定义顺序")
        case "Alphabetical": return lang.t("Alphabetical", "按字母排序")
        default: return raw
        }
    }

    private func localizedFilterScope(_ raw: String) -> String {
        switch raw {
        case "All conversations": return lang.t("All", "全部")
        case "Active only": return lang.t("Active only", "仅进行中")
        default: return raw
        }
    }

    private func compactSortFieldLabel(_ field: ConversationSortField) -> String {
        switch field {
        case .lastUpdated: return lang.t("Updated", "最近更新")
        case .dateCreated: return lang.t("Created", "创建时间")
        case .title: return lang.t("Title", "标题")
        }
    }

    private func compactGroupByLabel(_ option: GroupByOption) -> String {
        switch option {
        case .project: return lang.t("Project", "项目")
        case .host: return lang.t("Computer", "电脑")
        case .none: return lang.t("None", "不分组")
        }
    }

    public var body: some View {
        PocketIonModalSheet(
            .short,
            header: .title(lang.t("Display options", "显示选项")),
            action: .init(lang.t("Reset", "重置")) {
                AntigravityHaptics.selection()
                store.resetDisplayOptions()
            },
            identifiers: .init(close: "sheet-done-btn", action: "sheet-reset-btn"),
            onClose: onDismiss
        ) {
            groupBy
            sortBy
            options
            PocketIonSheetSection { markAllAsRead }
        }
        .accessibilityIdentifier("display-options-sheet")
        .onDisappear {
            if !store.isVerificationMode {
                store.isSortPopoverPresented = false
            }
        }
    }

    // MARK: - Sections

    private var groupBy: some View {
        VStack(alignment: .leading, spacing: PocketIonPopupSpec.underTitle) {
            PocketIonSectionEyebrow(lang.t("Group by", "分组方式"))
            PocketIonSheetTabs(
                GroupByOption.allCases.map { option in
                    .init(option, identifier: PocketIonAccessibilityID.DisplayOptions.groupOption(option.rawValue)) { _ in
                        compactGroupByLabel(option)
                    }
                },
                selection: Binding(
                    get: { store.displayOptions.groupBy },
                    set: { next in store.updateDisplayOptions { $0.groupBy = next } }
                ),
                identifier: PocketIonAccessibilityID.DisplayOptions.groupByRow
            )
        }
    }

    private var sortBy: some View {
        VStack(alignment: .leading, spacing: PocketIonPopupSpec.underTitle) {
            PocketIonSectionEyebrow(lang.t("Sort by", "排序方式")) { sortDirection }
            PocketIonSheetTabs(
                ConversationSortField.allCases.map { field in
                    .init(field, identifier: PocketIonAccessibilityID.DisplayOptions.sortOption(field.rawValue)) { _ in
                        compactSortFieldLabel(field)
                    }
                },
                selection: Binding(
                    get: { store.displayOptions.sortBy },
                    set: { next in store.updateDisplayOptions { $0.sortBy = next } }
                ),
                identifier: "row-sort-conversations"
            )
        }
    }

    private var sortDirection: some View {
        Button {
            AntigravityHaptics.selection()
            store.updateDisplayOptions { $0.newestFirst.toggle() }
        } label: {
            HStack(spacing: PocketIonSpacing.s4) {
                Image(systemName: store.displayOptions.newestFirst ? "arrow.down" : "arrow.up")
                    .font(.system(size: PocketIonMetrics.IconSize.inline - 2, weight: .semibold))
                Text(currentSortDirection.localizedTitle(for: lang))
                    .pocketIonFont(.caption1, maxPointSize: 14)
                    .fontWeight(.semibold)
            }
            .foregroundStyle(AntigravityTheme.inkReading)
            .padding(.horizontal, PocketIonSpacing.s10)
            .frame(height: 24)
            .background(AntigravityTheme.surfaceWell, in: Capsule())
            .contentShape(Rectangle().inset(by: -10))
        }
        .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.96, pressedOpacity: 0.80))
        .accessibilityIdentifier(store.displayOptions.newestFirst ? "sort-dir-newest" : "sort-dir-oldest")
    }

    private var options: some View {
        PocketIonSheetSection(lang.t("Options", "选项")) {
            PocketIonListRow(
                leading: .badge(systemName: "pin.fill", slot: .neutral),
                title: lang.t("Auto pin", "自动置顶"),
                subtitle: lang.t("Pin when you send a message", "发送消息后自动置顶")
            ) {
                Toggle("", isOn: autoPinBinding)
                    .labelsHidden()
                    .tint(AntigravityTheme.switchOn)
                    .accessibilityLabel(lang.t("Auto pin", "自动置顶"))
                    .accessibilityIdentifier("toggle-auto-pin")
            }

            PocketIonListRow(
                leading: .badge(systemName: "archivebox.fill", slot: .neutral),
                title: lang.t("Archived only", "仅显示已归档"),
                subtitle: lang.t("Show archived conversations", "只展示已归档的对话")
            ) {
                Toggle("", isOn: archivedOnlyBinding)
                    .labelsHidden()
                    .tint(AntigravityTheme.switchOn)
                    .accessibilityLabel(lang.t("Archived only", "仅显示已归档"))
                    .accessibilityIdentifier("toggle-archived-only")
            }

            Button {
                AntigravityHaptics.selection()
                let nextOrder = (store.displayOptions.sortProjectsOrder == "Custom Order")
                    ? "Alphabetical"
                    : "Custom Order"
                store.updateDisplayOptions { $0.sortProjectsOrder = nextOrder }
            } label: {
                PocketIonListRow(
                    leading: .bareSymbol(systemName: "list.bullet"),
                    title: lang.t("Sort projects", "项目排序"),
                    trailingValue: localizedSortProjectsOrder(store.displayOptions.sortProjectsOrder),
                    showsChevron: true
                )
            }
            .buttonStyle(.pocketIonRow)
            .accessibilityIdentifier("row-sort-projects")

            Button {
                AntigravityHaptics.selection()
                let nextFilter = (store.displayOptions.filterScopeLabel == "All conversations")
                    ? "Active only"
                    : "All conversations"
                store.updateDisplayOptions { $0.filterScopeLabel = nextFilter }
            } label: {
                PocketIonListRow(
                    leading: .bareSymbol(systemName: "line.3.horizontal.decrease"),
                    title: lang.t("Filter", "筛选"),
                    trailingValue: localizedFilterScope(store.displayOptions.filterScopeLabel),
                    showsChevron: true
                )
            }
            .buttonStyle(.pocketIonRow)
            .accessibilityIdentifier("row-filter-scope")
        }
    }

    private var markAllAsRead: some View {
        Button {
            AntigravityHaptics.selection()
            store.markAllConversationsAsRead()
        } label: {
            PocketIonListRow(
                leading: .badge(systemName: "checkmark", slot: .emerald),
                title: lang.t("Mark all as read", "全部标为已读"),
                trailingValue: lang.t("\(store.unreadCount) unread", "\(store.unreadCount) 条未读")
            )
        }
        .buttonStyle(.pocketIonRow)
        .accessibilityIdentifier("btn-mark-all-read")
    }
}
