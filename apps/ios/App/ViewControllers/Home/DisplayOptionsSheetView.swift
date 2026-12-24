import SwiftUI
import AntigravityData

/// State `UE02_DISPLAY_OPTIONS` (Board 022): Display Options modal sheet.
/// Uses PocketIon v2 glass-nested sheet controls, neutral 40pt header pills,
/// native-style segmented pills (`Group by`, `Sort by`), and Emerald (`#30D158`) toggles.
public struct DisplayOptionsSheetView: View {
    @Bindable public var store: AntigravitySessionStore
    public var isPresentedAsNativeSheet: Bool
    public var onDismiss: (() -> Void)?

    @Environment(\.accessibilityReduceMotion) private var reduceMotion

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

    public init(
        store: AntigravitySessionStore,
        initialSortPopoverPresented: Bool? = nil,
        isPresentedAsNativeSheet: Bool = false,
        onDismiss: (() -> Void)? = nil
    ) {
        self.store = store
        self.isPresentedAsNativeSheet = isPresentedAsNativeSheet
        self.onDismiss = onDismiss
        _ = initialSortPopoverPresented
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
        case .host: return lang.t("Host", "主机")
        case .none: return lang.t("None", "不分组")
        }
    }

    public var body: some View {
        Group {
            if isPresentedAsNativeSheet {
                nativeLiquidGlassSheetBody
            } else {
                ZStack(alignment: .bottom) {
                    AntigravityTheme.canvasObsidian
                        .overlay(AntigravityTheme.sheetScrimOverlay)
                        .ignoresSafeArea()
                        .contentShape(Rectangle())
                        .onTapGesture { onDismiss?() }

                    VStack(spacing: PocketIonSpacing.s12) {
                        Capsule()
                            .fill(AntigravityTheme.sheetHandle)
                            .frame(width: 36, height: 5)
                            .padding(.top, PocketIonSpacing.s10)

                        sheetHeaderBar

                        sheetSectionsContent
                            .padding(.horizontal, PocketIonSpacing.s16)
                            .padding(.bottom, PocketIonSpacing.s24)
                    }
                    .frame(maxWidth: .infinity)
                    .background(
                        UnevenRoundedRectangle(
                            topLeadingRadius: PocketIonRadii.sheet,
                            bottomLeadingRadius: 0,
                            bottomTrailingRadius: 0,
                            topTrailingRadius: PocketIonRadii.sheet,
                            style: .continuous
                        )
                        .fill(AntigravityTheme.surfaceSheet)
                    )
                    .overlay(
                        UnevenRoundedRectangle(
                            topLeadingRadius: PocketIonRadii.sheet,
                            bottomLeadingRadius: 0,
                            bottomTrailingRadius: 0,
                            topTrailingRadius: PocketIonRadii.sheet,
                            style: .continuous
                        )
                        .strokeBorder(AntigravityTheme.glassHairline, lineWidth: 1)
                    )
                    .ignoresSafeArea(edges: .bottom)
                }
            }
        }
        .onDisappear {
            if !store.isVerificationMode {
                store.isSortPopoverPresented = false
            }
        }
    }

    private var nativeLiquidGlassSheetBody: some View {
        VStack(spacing: 0) {
            sheetHeaderBar
                .padding(.top, PocketIonSpacing.s14)
                .padding(.bottom, PocketIonSpacing.s10)

            ScrollView(.vertical, showsIndicators: false) {
                sheetSectionsContent
                    .padding(.horizontal, PocketIonSpacing.s16)
                    .padding(.top, PocketIonSpacing.s4)
                    .padding(.bottom, PocketIonSpacing.s28)
            }
            .antigravitySoftVerticalScrollEdges()
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
        .antigravityLiquidGlassSheetSurface(isNativeSheet: true)
    }

    // MARK: - Header Bar (Board 022: neutral 40pt glass-nested Reset & Done pills)

    private var sheetHeaderBar: some View {
        PocketIonSheetHeaderBar(
            title: lang.t("Display options", "显示选项"),
            horizontalPadding: PocketIonSpacing.s16,
            leading: {
                PocketIonSheetNestedPillButton(
                    lang.t("Reset", "重置"),
                    foregroundColor: AntigravityTheme.inkReading,
                    height: 40,
                    accessibilityIdentifier: "sheet-reset-btn"
                ) {
                    store.resetDisplayOptions()
                }
            },
            trailing: {
                PocketIonSheetNestedPillButton(
                    lang.t("Done", "完成"),
                    foregroundColor: AntigravityTheme.inkReading,
                    height: 40,
                    accessibilityIdentifier: "sheet-done-btn"
                ) {
                    onDismiss?()
                }
            }
        )
    }

    // MARK: - Sections

    private var sheetSectionsContent: some View {
        VStack(alignment: .leading, spacing: PocketIonSpacing.s14) {
            VStack(alignment: .leading, spacing: PocketIonSpacing.s14) {
                PocketIonSectionEyebrow(lang.t("Group by", "分组方式"))

                segmentedControl(
                    options: GroupByOption.allCases,
                    selected: store.displayOptions.groupBy,
                    label: { compactGroupByLabel($0) },
                    accessibilityId: { PocketIonAccessibilityID.DisplayOptions.groupOption($0.rawValue) }
                ) { next in
                    store.updateDisplayOptions { $0.groupBy = next }
                }
                .accessibilityIdentifier(PocketIonAccessibilityID.DisplayOptions.groupByRow)
            }

            VStack(alignment: .leading, spacing: PocketIonSpacing.s14) {
                PocketIonSectionEyebrow(lang.t("Sort by", "排序方式")) {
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

                segmentedControl(
                    options: ConversationSortField.allCases,
                    selected: store.displayOptions.sortBy,
                    label: { compactSortFieldLabel($0) },
                    accessibilityId: { PocketIonAccessibilityID.DisplayOptions.sortOption($0.rawValue) }
                ) { next in
                    store.updateDisplayOptions { $0.sortBy = next }
                }
                .accessibilityIdentifier("row-sort-conversations")
            }

            VStack(alignment: .leading, spacing: PocketIonSpacing.s14) {
                PocketIonSectionEyebrow(lang.t("Options", "选项"))

                PocketIonSheetNestedCard {
                    PocketIonListRow(
                        leading: .badge(systemName: "pin.fill", slot: .neutral),
                        title: lang.t("Auto pin", "自动置顶"),
                        subtitle: lang.t("Pin when you send a message", "发送消息后自动置顶")
                    ) {
                        Toggle("", isOn: autoPinBinding)
                            .labelsHidden()
                            .tint(AntigravityTheme.switchOn)
                            .accessibilityIdentifier("toggle-auto-pin")
                    }

                    PocketIonInsetDivider()

                    PocketIonListRow(
                        leading: .badge(systemName: "archivebox.fill", slot: .neutral),
                        title: lang.t("Archived only", "仅显示已归档"),
                        subtitle: lang.t("Show archived conversations", "只展示已归档的对话")
                    ) {
                        Toggle("", isOn: archivedOnlyBinding)
                            .labelsHidden()
                            .tint(AntigravityTheme.switchOn)
                            .accessibilityIdentifier("toggle-archived-only")
                    }

                    PocketIonInsetDivider()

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
                    .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.99, pressedOpacity: 0.82))
                    .accessibilityIdentifier("row-sort-projects")

                    PocketIonInsetDivider()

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
                    .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.99, pressedOpacity: 0.82))
                    .accessibilityIdentifier("row-filter-scope")
                }
            }

            PocketIonSheetNestedCard {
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
                .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.99, pressedOpacity: 0.82))
                .accessibilityIdentifier("btn-mark-all-read")
            }
        }
    }

    // MARK: - Segmented Control (Board 022)

    private func segmentedControl<Option: Hashable>(
        options: [Option],
        selected: Option,
        label: @escaping (Option) -> String,
        accessibilityId: @escaping (Option) -> String,
        onSelect: @escaping (Option) -> Void
    ) -> some View {
        HStack(spacing: PocketIonSpacing.s2) {
            ForEach(options, id: \.self) { option in
                let isSelected = (option == selected)
                Button {
                    guard !isSelected else { return }
                    AntigravityHaptics.selection()
                    withAnimation(AntigravityMotion.pressFeedback(reduceMotion: reduceMotion)) {
                        onSelect(option)
                    }
                } label: {
                    Text(label(option))
                        .pocketIonFont(.footnote, maxPointSize: 16)
                        .fontWeight(isSelected ? .semibold : .medium)
                        .foregroundStyle(isSelected ? AntigravityTheme.inkReading : AntigravityTheme.inkSecondary)
                        .lineLimit(1)
                        .frame(maxWidth: .infinity)
                        .frame(height: 32)
                        .background {
                            if isSelected {
                                Capsule()
                                    .fill(AntigravityTheme.surfaceActiveTabSlot)
                                    .overlay(
                                        Capsule()
                                            .strokeBorder(AntigravityTheme.glassControlBorder, lineWidth: 1)
                                    )
                            }
                        }
                        .contentShape(Capsule())
                }
                .buttonStyle(.plain)
                .accessibilityAddTraits(isSelected ? .isSelected : [])
                .accessibilityIdentifier(accessibilityId(option))
            }
        }
        .padding(3)
        .background(AntigravityTheme.surfaceEffortTrack, in: Capsule())
        // Keep the control a container so a caller's `.accessibilityIdentifier` (e.g. `row-group-by`)
        // names the group instead of overwriting every option's own `group-opt-*` / `sort-opt-*` id.
        .accessibilityElement(children: .contain)
    }
}
