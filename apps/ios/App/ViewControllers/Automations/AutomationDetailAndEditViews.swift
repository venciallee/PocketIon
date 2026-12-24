import SwiftUI
import AntigravityData

/// State `UE06B_AUTOMATION_DETAIL`: Automation detail screen (UE v2 Board `119` / `v2-ios-automation-detail.png`).
/// Consumes centralized PocketIon v2 Stage 1 + Stage 2 Design System tokens, badges, rows, and glass chrome.
public struct AutomationDetailView: View {
    @Bindable public var store: AntigravitySessionStore
    public var automationId: String?
    public var onBack: (() -> Void)?
    public var onEdit: ((String) -> Void)?

    @Environment(\.antigravityDuoLayoutProfile) private var duoLayout
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var isPresentingEditSheet: Bool = false
    @State private var isLeavingAfterDelete = false
    @State private var isShowingDeleteConfirm: Bool = false
    @State private var isShowingAllRuns: Bool = false

    public init(
        store: AntigravitySessionStore,
        automationId: String? = nil,
        onBack: (() -> Void)? = nil,
        onEdit: ((String) -> Void)? = nil
    ) {
        self.store = store
        self.automationId = automationId
        self.onBack = onBack
        self.onEdit = onEdit
    }

    private var resolvedItem: AutomationItem? {
        // Never fall back to a different automation: "Run Now" and "Delete" act on what is shown here.
        if let automationId {
            return store.automations.first(where: { $0.id == automationId })
        }
        return store.selectedAutomation
    }

    private var lang: AppLanguage { store.appearancePreferences.language }

    private func isPaused(_ item: AutomationItem) -> Bool {
        item.section == .paused || !item.isEnabled
    }

    private func displayScheduleTitle(for item: AutomationItem) -> String {
        if item.section == .alwaysOn {
            return lang.t("Always on", "常驻运行")
        }
        let base = item.repeatsLabel.trimmingCharacters(in: .whitespacesAndNewlines)
        let time = item.timeLabel.trimmingCharacters(in: .whitespacesAndNewlines)
        if base.isEmpty {
            return time.isEmpty ? lang.t("Scheduled", "定时触发") : time
        }
        let lower = base.lowercased()
        let alreadyHasTimeOrCadence = base.contains("·")
            || base.contains(":")
            || lower.contains("am")
            || lower.contains("pm")
            || lower.contains("hour")
            || (lower.hasPrefix("every ") && (lower.hasSuffix("m") || lower.hasSuffix("h")))
            || lower.contains("always")
            || lower.contains("event")
            || lower.contains("custom")
            || lower == "scheduled"
        if alreadyHasTimeOrCadence || time.isEmpty {
            return base
        }
        if lower == "daily" || lower == "every day" {
            return lang.t("Daily at \(time)", "每天 \(time)")
        }
        return "\(base) · \(time)"
    }

    private func displayAgentTitle(for item: AutomationItem) -> String {
        let model = (item.modelLabel?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty == false)
            ? item.modelLabel!
            : store.selectedModelConfig.displayName
        let scope = item.allProjects
            ? lang.t("All projects", "所有项目")
            : (item.projectSlug.isEmpty || item.projectSlug.caseInsensitiveCompare("This computer") == .orderedSame
                ? lang.t("This computer", "此电脑")
                : item.projectSlug)
        return "\(model) · \(scope)"
    }

    private func displayNextRunCaption(for item: AutomationItem) -> String {
        if isPaused(item) || item.nextRunText == "Paused" {
            return lang.t("Paused · toggle Active to resume scheduled runs", "已暂停 · 开启开关以恢复定时运行")
        }
        if item.section == .alwaysOn {
            return lang.t("Listening continuously for matching events", "持续监听匹配事件并自动触发")
        }
        let trimmed = item.nextRunText.trimmingCharacters(in: .whitespacesAndNewlines)
        if trimmed.isEmpty {
            return lang.t("Scheduled on connected host", "已按计划部署到当前主机")
        }
        let tz = item.timezoneLabel.trimmingCharacters(in: .whitespacesAndNewlines)
        let hasTz = tz.isEmpty
            || trimmed.contains("(")
            || trimmed.contains("GMT")
            || trimmed.contains("PDT")
            || trimmed.contains("UTC")
        if hasTz {
            return lang.t("Next run \(trimmed)", "下次运行：\(trimmed)")
        }
        return lang.t("Next run \(trimmed) \(tz)", "下次运行：\(trimmed) \(tz)")
    }

    private func openEdit(for item: AutomationItem) {
        AntigravityHaptics.selection()
        if let onEdit {
            onEdit(item.id)
        } else {
            isPresentingEditSheet = true
        }
    }

    public var body: some View {
        Group {
            if let item = resolvedItem {
                ScrollView(.vertical, showsIndicators: false) {
                    VStack(alignment: .leading, spacing: PocketIonSpacing.s12) {
                        Text(item.title)
                            .pocketIonFont(.title1, maxPointSize: 34)
                            .foregroundStyle(AntigravityTheme.inkReading)
                            .padding(.horizontal, PocketIonSpacing.s4)
                            .accessibilityAddTraits(.isHeader)
                            .accessibilityIdentifier("automation-detail-title")

                        controlsRow(for: item)
                        actionFeedback(for: item)
                        metadataCard(for: item)

                        Text(displayNextRunCaption(for: item))
                            .pocketIonFont(.footnote, maxPointSize: 16)
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                            .padding(.horizontal, PocketIonSpacing.s4)

                        instructionsSection(for: item)
                        recentRunsSection(for: item)
                    }
                    .padding(.horizontal, PocketIonSpacing.s16)
                    .padding(.top, PocketIonSpacing.s4)
                    .padding(.bottom, PocketIonSpacing.s28)
                }
                .antigravitySoftTopScrollEdge()
                .safeAreaInset(edge: .top, spacing: 0) {
                    topNavBar(for: item)
                }
                .toolbar {
                    if duoLayout.usesVerticalSystemBar {
                        ToolbarItem(placement: .primaryAction) {
                            Button {
                                openEdit(for: item)
                            } label: {
                                Label(lang.t("Edit", "编辑"), systemImage: "pencil")
                            }
                            .accessibilityIdentifier("toolbar-edit-automation")
                        }
                        .antigravityDuoToolbarVisibilityPriority(.high)

                        ToolbarItem(placement: .primaryAction) {
                            Button {
                                store.triggerAutomationNow(item.id)
                            } label: {
                                Label(lang.t("Run Now", "立即运行"), systemImage: "play")
                            }
                            .accessibilityIdentifier("toolbar-run-automation")
                        }
                        .antigravityDuoToolbarVisibilityPriority(.automatic)

                        #if ANTIGRAVITY_IOS27_SDK && os(iOS)
                        if #available(iOS 27.0, *) {
                            ToolbarOverflowMenu {
                                automationOverflowMenuActions(for: item)
                            }
                        } else {
                            ToolbarItem(placement: .primaryAction) {
                                Menu {
                                    automationOverflowMenuActions(for: item)
                                } label: {
                                    Label(lang.t("Actions", "更多操作"), systemImage: "ellipsis")
                                }
                            }
                        }
                        #else
                        ToolbarItem(placement: .primaryAction) {
                            Menu {
                                automationOverflowMenuActions(for: item)
                            } label: {
                                Label(lang.t("Actions", "更多操作"), systemImage: "ellipsis")
                            }
                        }
                        #endif
                    }
                }
                .sheet(isPresented: $isPresentingEditSheet) {
                    AutomationEditSheetView(
                        store: store,
                        automationId: item.id,
                        onDismiss: {
                            isPresentingEditSheet = false
                        },
                        onDeleted: {
                            isPresentingEditSheet = false
                            isLeavingAfterDelete = true
                            navigateBack()
                        }
                    )
                    .pocketIonModalSheetPresentation(preset: .largeOnly)
                }
                .alert(
                    lang.t("Delete Task", "删除任务"),
                    isPresented: $isShowingDeleteConfirm
                ) {
                    Button(lang.t("Delete", "删除"), role: .destructive) {
                        isLeavingAfterDelete = true
                        store.deleteAutomation(item.id)
                        navigateBack()
                    }
                    Button(lang.t("Cancel", "取消"), role: .cancel) {}
                } message: {
                    Text(
                        lang.t(
                            "Are you sure you want to delete \"\(item.title)\"? Existing conversation history will remain intact.",
                            "确定要删除“\(item.title)”吗？已有对话记录将保留。"
                        )
                    )
                }
            } else if isLeavingAfterDelete {
                Color.clear
            } else {
                VStack(spacing: PocketIonSpacing.s12) {
                    Spacer()
                    PocketIonStateCard(
                        systemImage: "clock.badge.exclamationmark",
                        slot: .neutral,
                        title: lang.t("Automation not found", "未找到该自动化任务"),
                        message: lang.t(
                            "This automation may have been deleted on another device.",
                            "该自动化任务可能已在其他设备上删除。"
                        )
                    )
                    .padding(.horizontal, PocketIonSpacing.s16)
                    Spacer()
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                .safeAreaInset(edge: .top, spacing: 0) {
                    AntigravityFloatingBackBar(
                        backAccessibilityLabel: lang.t("Back", "返回"),
                        backAccessibilityIdentifier: "btn-back-automations",
                        horizontalPadding: PocketIonSpacing.s16,
                        onBack: navigateBack
                    ) {
                        EmptyView()
                    }
                }
            }
        }
        .background(AntigravityTheme.canvasObsidian.ignoresSafeArea())
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("automation-detail-screen")
    }

    private func navigateBack() {
        if let onBack {
            onBack()
        } else {
            store.selectedTab = .automations
            store.activeRoute = .tabRoot
        }
    }

    @ViewBuilder
    private func automationOverflowMenuActions(for item: AutomationItem) -> some View {
        let paused = isPaused(item)
        Section {
            Button {
                if paused {
                    store.resumeAutomation(item.id)
                } else {
                    store.pauseAutomation(item.id)
                }
            } label: {
                Label(
                    paused ? lang.t("Resume", "恢复") : lang.t("Pause", "暂停"),
                    systemImage: paused ? "play.circle" : "pause.circle"
                )
            }
            .accessibilityIdentifier("toolbar-pause-automation")

            if item.section == .alwaysOn {
                Button {
                    store.restartAutomation(item.id)
                } label: {
                    Label(lang.t("Restart", "重启"), systemImage: "arrow.clockwise")
                }
            }
        }

        Section {
            Button(role: .destructive) {
                isShowingDeleteConfirm = true
            } label: {
                Label(lang.t("Delete", "删除"), systemImage: "trash")
            }
            .accessibilityIdentifier("toolbar-delete-automation")
        }
    }

    private func topNavBar(for item: AutomationItem) -> some View {
        AntigravityFloatingBackBar(
            backAccessibilityLabel: lang.t("Back", "返回"),
            backAccessibilityIdentifier: "btn-back-automations",
            horizontalPadding: PocketIonSpacing.s16,
            onBack: navigateBack
        ) {
            AntigravityGlassEffectGroup(spacing: PocketIonSpacing.s8) {
                HStack(spacing: PocketIonSpacing.s8) {
                    AntigravityGlassIconButton(
                        systemImage: "pencil",
                        diameter: PocketIonMetrics.GlassControl.iconButtonSize,
                        iconSize: PocketIonMetrics.IconSize.badge,
                        accessibilityLabel: lang.t("Edit", "编辑"),
                        accessibilityIdentifier: "btn-edit-automation"
                    ) {
                        openEdit(for: item)
                    }

                    Menu {
                        automationOverflowMenuActions(for: item)
                    } label: {
                        Image(systemName: "ellipsis")
                            .font(.system(size: PocketIonMetrics.IconSize.badge, weight: .semibold))
                            .foregroundStyle(AntigravityTheme.inkReading)
                            .frame(
                                width: PocketIonMetrics.GlassControl.iconButtonSize,
                                height: PocketIonMetrics.GlassControl.iconButtonSize
                            )
                            .antigravityLiquidGlass(in: Circle(), isInteractive: true)
                            .contentShape(Circle())
                    }
                    .accessibilityLabel(lang.t("More", "更多操作"))
                    .accessibilityIdentifier("btn-detail-overflow-automation")
                }
            }
        }
    }

    private func controlsRow(for item: AutomationItem) -> some View {
        let paused = isPaused(item)
        let isStarting = item.recentRuns.first?.status == .starting
        return HStack(spacing: PocketIonSpacing.s10) {
            HStack(spacing: PocketIonSpacing.s10) {
                Toggle(
                    isOn: Binding(
                        get: { !paused },
                        set: { active in
                            AntigravityHaptics.selection()
                            if active {
                                store.resumeAutomation(item.id)
                            } else {
                                store.pauseAutomation(item.id)
                            }
                        }
                    )
                ) {
                    EmptyView()
                }
                .labelsHidden()
                .tint(AntigravityTheme.switchOn)
                .accessibilityLabel(paused ? lang.t("Resume automation", "恢复自动化") : lang.t("Pause automation", "暂停自动化"))
                .accessibilityIdentifier("btn-automation-pause-toggle")

                Text(paused ? lang.t("Paused", "已暂停") : lang.t("Active", "运行中"))
                    .pocketIonFont(.subheadSemibold, maxPointSize: 18)
                    .foregroundStyle(paused ? AntigravityTheme.inkSecondary : AntigravityTheme.inkReading)
                    .accessibilityIdentifier("automation-detail-status-badge")
            }

            Spacer(minLength: PocketIonSpacing.s8)

            PocketIonCapsuleButton(
                item.isRunningNow
                    ? (isStarting ? lang.t("Starting…", "正在启动…") : lang.t("Running…", "运行中…"))
                    : lang.t("Run Now", "立即运行"),
                systemImage: "play",
                role: .prominent,
                size: .regular,
                isLoading: item.isRunningNow,
                accessibilityIdentifier: "btn-automation-run-now"
            ) {
                store.triggerAutomationNow(item.id)
            }
            .disabled(item.isRunningNow)
        }
    }

    @ViewBuilder
    private func actionFeedback(for item: AutomationItem) -> some View {
        if let error = store.automationActionError(for: item.id), !error.isEmpty {
            feedbackRow(error, systemImage: "exclamationmark.triangle.fill", slot: .coral)
                .accessibilityIdentifier("automation-detail-error")
        } else if item.isAwaitingRunReport {
            feedbackRow(
                lang.t(
                    "The host accepted this run but hasn't reported it yet. It will appear under Runs once it starts.",
                    "主机已接受本次运行，但尚未上报记录。开始执行后会显示在下方运行记录中。"
                ),
                systemImage: "clock.fill",
                slot: .amber
            )
            .accessibilityIdentifier("automation-detail-awaiting-run")
        }
    }

    private func feedbackRow(_ text: String, systemImage: String, slot: PocketIonAccentSlot) -> some View {
        HStack(alignment: .top, spacing: PocketIonSpacing.s10) {
            Image(systemName: systemImage)
                .font(.system(size: PocketIonMetrics.IconSize.inline, weight: .semibold))
                .foregroundStyle(slot.glyphColor)
                .accessibilityHidden(true)
            Text(text)
                .pocketIonFont(.footnote, maxPointSize: 16)
                .foregroundStyle(AntigravityTheme.inkReading)
                .fixedSize(horizontal: false, vertical: true)
            Spacer(minLength: 0)
        }
        .padding(PocketIonSpacing.s12)
        .background(
            RoundedRectangle(cornerRadius: PocketIonRadii.card, style: .continuous)
                .fill(slot.softCarrierFill)
        )
        .accessibilityElement(children: .combine)
    }

    private func metadataCard(for item: AutomationItem) -> some View {
        PocketIonGroupedCard {
            Button {
                openEdit(for: item)
            } label: {
                PocketIonListRow(
                    leading: .badge(
                        systemName: item.section == .alwaysOn ? "bolt.fill" : "clock.fill",
                        slot: .neutral
                    ),
                    title: displayScheduleTitle(for: item),
                    subtitle: item.section == .alwaysOn
                        ? lang.t("Trigger", "触发方式")
                        : lang.t("Schedule", "定时计划"),
                    showsChevron: true
                )
            }
            .buttonStyle(.plain)

            PocketIonInsetDivider()

            Button {
                openEdit(for: item)
            } label: {
                PocketIonListRow(
                    leading: .badge(systemName: "sparkles", slot: .neutral),
                    title: displayAgentTitle(for: item),
                    subtitle: lang.t("Agent", "智能体"),
                    showsChevron: true
                )
            }
            .buttonStyle(.plain)
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("automation-detail-schedule-card")
    }

    private func instructionsSection(for item: AutomationItem) -> some View {
        VStack(alignment: .leading, spacing: PocketIonSpacing.s12) {
            PocketIonSectionEyebrow(lang.t("Instructions", "执行指令")) {
                Button {
                    openEdit(for: item)
                } label: {
                    Text(lang.t("Edit", "编辑"))
                        .pocketIonFont(.footnote, maxPointSize: 16)
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                }
                .buttonStyle(.plain)
            }

            PocketIonGroupedCard(cornerRadius: PocketIonRadii.card + 2) {
                Text(item.prompt)
                    .pocketIonFont(.subhead, maxPointSize: 19)
                    .foregroundStyle(AntigravityTheme.inkLabel)
                    .lineSpacing(3.5)
                    .fixedSize(horizontal: false, vertical: true)
                    .padding(.horizontal, PocketIonSpacing.s20)
                    .padding(.vertical, PocketIonSpacing.s14)
                    .frame(maxWidth: .infinity, alignment: .leading)
            }
            .accessibilityIdentifier("automation-detail-prompt-card")
        }
    }

    private func recentRunsSection(for item: AutomationItem) -> some View {
        let runs = item.recentRuns
        let visibleRuns = isShowingAllRuns ? runs : Array(runs.prefix(3))
        return VStack(alignment: .leading, spacing: PocketIonSpacing.s12) {
            PocketIonSectionEyebrow(lang.t("Runs · \(runs.count)", "运行记录 · \(runs.count)")) {
                if runs.count > 3 {
                    Button {
                        AntigravityHaptics.selection()
                        withAnimation(AntigravityMotion.disclosure(reduceMotion: reduceMotion)) {
                            isShowingAllRuns.toggle()
                        }
                    } label: {
                        Text(isShowingAllRuns ? lang.t("Show less", "收起") : lang.t("All runs", "全部记录"))
                            .pocketIonFont(.footnote, maxPointSize: 16)
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                    }
                    .buttonStyle(.plain)
                } else if !runs.isEmpty {
                    Text(lang.t("All runs", "全部记录"))
                        .pocketIonFont(.footnote, maxPointSize: 16)
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                }
            }

            PocketIonGroupedCard {
                if runs.isEmpty {
                    PocketIonListRow(
                        leading: .bareSymbol(systemName: "clock", color: AntigravityTheme.inkMuted),
                        title: lang.t("No runs yet", "暂无运行记录"),
                        subtitle: lang.t("Tap Run Now or wait for the next trigger.", "点击“立即运行”或等待下次触发")
                    )
                    .accessibilityElement(children: .combine)
                    .accessibilityIdentifier("automation-recent-runs-empty")
                } else {
                    ForEach(Array(visibleRuns.enumerated()), id: \.element.id) { idx, run in
                        recentRunRow(run, for: item)
                        if idx < visibleRuns.count - 1 {
                            PocketIonInsetDivider()
                        }
                    }
                }
            }
        }
    }

    @ViewBuilder
    private func recentRunRow(_ run: AutomationRunRecord, for item: AutomationItem) -> some View {
        let localizedTime = AppLocalizationFormatter.localizeRelativeTime(run.relativeTimeLabel, language: lang)
            .trimmingCharacters(in: .whitespacesAndNewlines)
        let rowHeader = localizedTime.isEmpty
            ? run.status.localizedTitle(for: lang)
            : localizedTime
        let summaryText = (run.status == .starting && run.summaryText == "Waiting for host to record this run…")
            ? lang.t("Waiting for host to record this run…", "已派发主机，等待运行记录落盘…")
            : run.summaryText
        let targetCascadeId = run.cascadeId?.trimmingCharacters(in: .whitespacesAndNewlines)
        let hasLinkedConversation = (targetCascadeId?.isEmpty == false)

        let leading: PocketIonRowLeading = {
            switch run.status {
            case .succeeded:
                return .bareSymbol(systemName: "checkmark", color: PocketIonAccentSlot.emerald.glyphColor, size: PocketIonMetrics.IconSize.inline)
            case .needsReview:
                return .statusDot(slot: .amber, diameter: 9)
            case .failed:
                return .bareSymbol(systemName: "xmark", color: PocketIonAccentSlot.coral.glyphColor, size: PocketIonMetrics.IconSize.inline)
            case .starting, .running:
                return .spinner(isAnimated: true, tint: AntigravityTheme.brandRingStroke)
            }
        }()

        let rowView = PocketIonListRow(
            leading: leading,
            title: rowHeader,
            subtitle: summaryText,
            showsChevron: run.status != .failed || hasLinkedConversation
        ) {
            if run.status == .failed && !hasLinkedConversation {
                PocketIonCapsuleButton(
                    lang.t("Retry", "重试"),
                    role: .glass,
                    size: .compact,
                    accessibilityIdentifier: "btn-retry-run-\(run.id)"
                ) {
                    store.retryAutomationRun(automationId: item.id, runId: run.id)
                }
            }
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("automation-run-row-\(run.id)")

        if let cid = targetCascadeId, !cid.isEmpty {
            let rowButton = Button {
                AntigravityHaptics.selection()
                store.selectCascade(cid)
            } label: {
                rowView
            }
            .buttonStyle(.plain)

            if run.status == .failed {
                rowButton
                    .contentShape(
                        .contextMenuPreview,
                        RoundedRectangle(cornerRadius: PocketIonRadii.card, style: .continuous)
                    )
                    .contextMenu {
                        Button {
                            store.retryAutomationRun(automationId: item.id, runId: run.id)
                        } label: {
                            Label(lang.t("Retry", "重试"), systemImage: "arrow.clockwise")
                        }
                    } preview: {
                        CompactContextPreviewCard(
                            title: rowHeader,
                            subtitle: summaryText,
                            systemImage: "exclamationmark.triangle.fill",
                            accentSlot: .coral
                        )
                    }
            } else {
                rowButton
            }
        } else {
            rowView
        }
    }
}

/// State `UE06C_AUTOMATION_EDIT`: Edit Automation floating Liquid Glass sheet (UE v2 Board `120` / `v2-ios-automation-edit.png`).
/// Consumes `PocketIonModalSheet`, `PocketIonSheetNestedCard`, and Stage 1 tokens (zero hardcoded hexes/radii/springs).
public struct AutomationEditSheetView: View {
    @Bindable public var store: AntigravitySessionStore
    public var automationId: String?
    public var onDismiss: (() -> Void)?
    public var onDeleted: (() -> Void)?
    @Environment(\.dismiss) private var dismiss

    private let repeatOptions = ["Every hour", "Every day", "Weekdays", "Every week"]
    private static let weekdayItems: [(Int, String, String)] = [
        (1, "Mon", "周一"), (2, "Tue", "周二"), (3, "Wed", "周三"),
        (4, "Thu", "周四"), (5, "Fri", "周五"), (6, "Sat", "周六"), (0, "Sun", "周日")
    ]
    private let isAlwaysOnAutomation: Bool

    @State private var nameText: String
    @State private var promptText: String
    @State private var selectedProjectSlug: String
    @State private var selectedRepeat: String
    @State private var selectedTimeLabel: String
    @State private var selectedWeekday: Int = 1
    @State private var selectedModelArg: String?
    @State private var selectedModelLabel: String
    @State private var isShowingDeleteConfirm: Bool = false
    @FocusState private var isInstructionsFocused: Bool

    public init(
        store: AntigravitySessionStore,
        automationId: String? = nil,
        onDismiss: (() -> Void)? = nil,
        onDeleted: (() -> Void)? = nil
    ) {
        self.store = store
        self.automationId = automationId
        self.onDismiss = onDismiss
        self.onDeleted = onDeleted

        let target = (automationId.flatMap { id in store.automations.first(where: { $0.id == id }) })
            ?? store.selectedAutomation
        let initialName = target?.title ?? ""
        let initialPrompt = target?.prompt ?? ""
        let initialProject = target?.projectSlug ?? ""
        self.isAlwaysOnAutomation = (target?.section == .alwaysOn)
        let initialRepeat: String = {
            let raw = target?.repeatsLabel.lowercased() ?? "every day"
            if raw.contains("hour") { return "Every hour" }
            if raw.contains("weekday") { return "Weekdays" }
            if raw.contains("week") { return "Every week" }
            return "Every day"
        }()
        let initialTime = target?.timeLabel.isEmpty == false ? (target?.timeLabel ?? "2:00 AM") : "2:00 AM"
        let normalizedTime = initialTime == "02:00" ? "2:00 AM" : initialTime

        let enabledModels = store.availableModels.filter { !$0.isDisabled }
        let rawModelLabel = target?.modelLabel?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        let matchedModel = enabledModels.first(where: {
            $0.modelId.caseInsensitiveCompare(rawModelLabel) == .orderedSame
                || $0.displayName.caseInsensitiveCompare(rawModelLabel) == .orderedSame
                || $0.canonicalDisplayName.caseInsensitiveCompare(rawModelLabel) == .orderedSame
        })
        let initialModelArg: String? = matchedModel?.modelId
        let initialModelLabel: String = matchedModel?.displayName ?? (rawModelLabel.isEmpty ? store.selectedModelConfig.displayName : rawModelLabel)

        self._nameText = State(initialValue: initialName)
        self._promptText = State(initialValue: initialPrompt)
        self._selectedProjectSlug = State(initialValue: initialProject)
        self._selectedRepeat = State(initialValue: initialRepeat)
        self._selectedTimeLabel = State(initialValue: normalizedTime)
        self._selectedModelArg = State(initialValue: initialModelArg)
        self._selectedModelLabel = State(initialValue: initialModelLabel)
    }

    private var lang: AppLanguage { store.appearancePreferences.language }

    private func localizedRepeatLabel(_ opt: String) -> String {
        switch opt {
        case "Every hour": return lang.t("Every hour", "每小时")
        case "Every day": return lang.t("Every day", "每天")
        case "Weekdays": return lang.t("Weekdays", "工作日")
        case "Every week": return lang.t("Every week", "每周")
        default: return opt
        }
    }

    private var targetAutomationId: String {
        automationId ?? store.selectedAutomationId
    }

    private var activeHostDisplayName: String {
        let trimmed = store.activeHost.hostname.trimmingCharacters(in: .whitespacesAndNewlines)
        return trimmed.isEmpty ? lang.t("Desktop", "桌面端") : trimmed
    }

    private var selectableProjects: [String] {
        let names = store.projects.filter { !$0.isNoProject }.map(\.name).filter { !$0.isEmpty }
        if names.isEmpty {
            if !selectedProjectSlug.isEmpty {
                return [selectedProjectSlug]
            }
            return store.isVerificationMode ? ["ledger-svc", "web-console"] : []
        }
        return (selectedProjectSlug.isEmpty || names.contains(selectedProjectSlug))
            ? names
            : ([selectedProjectSlug] + names)
    }

    private var enabledModels: [CascadeModelConfig] {
        store.availableModels.filter { !$0.isDisabled }
    }

    private var timeZoneShortLabel: String {
        let offsetSec = TimeZone.current.secondsFromGMT()
        let hours = offsetSec / 3600
        let mins = abs(offsetSec % 3600) / 60
        if mins == 0 {
            return hours >= 0 ? "GMT+\(hours)" : "GMT\(hours)"
        }
        return String(format: "GMT%+d:%02d", hours, mins)
    }

    private var parsedHourMinute: (hour: Int, minute: Int) {
        let trimmed = selectedTimeLabel.trimmingCharacters(in: .whitespacesAndNewlines).uppercased()
        let isPM = trimmed.hasSuffix("PM")
        let isAM = trimmed.hasSuffix("AM")
        let numeric = trimmed
            .replacingOccurrences(of: "AM", with: "")
            .replacingOccurrences(of: "PM", with: "")
            .trimmingCharacters(in: .whitespaces)
        let parts = numeric.split(separator: ":")
        guard let rawHour = parts.first.flatMap({ Int($0) }) else { return (2, 0) }
        let minute = parts.count > 1 ? (Int(parts[1]) ?? 0) : 0
        var hour = rawHour
        if isPM && hour < 12 { hour += 12 }
        if isAM && hour == 12 { hour = 0 }
        return (min(max(hour, 0), 23), min(max(minute, 0), 59))
    }

    private var cronForSelection: String {
        let tzId = TimeZone.current.identifier
        let (hour, minute) = parsedHourMinute
        switch selectedRepeat {
        case "Every hour": return "CRON_TZ=\(tzId) \(minute) * * * *"
        case "Weekdays": return "CRON_TZ=\(tzId) \(minute) \(hour) * * 1-5"
        case "Every week": return "CRON_TZ=\(tzId) \(minute) \(hour) * * \(selectedWeekday)"
        default: return "CRON_TZ=\(tzId) \(minute) \(hour) * * *"
        }
    }

    private var timeOptions: [String] {
        let defaults = ["12:00 AM", "2:00 AM", "3:00 AM", "8:00 AM", "9:00 AM", "9:30 AM", "12:00 PM", "6:00 PM", "9:00 PM"]
        if defaults.contains(selectedTimeLabel) {
            return defaults
        }
        return [selectedTimeLabel] + defaults
    }

    public var body: some View {
        PocketIonModalSheet(
            title: lang.t("Edit Automation", "编辑自动化"),
            isPresentedAsNativeSheet: true,
            contentHorizontalPadding: PocketIonSpacing.s14,
            contentSpacing: PocketIonSpacing.s14,
            leading: {
                PocketIonSheetNestedPillButton(
                    lang.t("Cancel", "取消"),
                    height: 40,
                    accessibilityIdentifier: "btn-cancel-automation-edit"
                ) {
                    closeSheet()
                }
            },
            trailing: {
                PocketIonSheetNestedPillButton(
                    lang.t("Save", "保存"),
                    height: 40,
                    accessibilityIdentifier: "btn-save-automation-edit"
                ) {
                    saveChanges()
                }
            },
            content: {
            // 1. Name Field Card
            PocketIonGroupedCard {
                VStack(alignment: .leading, spacing: PocketIonSpacing.s4) {
                    Text(lang.t("Name", "名称"))
                        .pocketIonFont(.footnote, maxPointSize: 16)
                        .foregroundStyle(AntigravityTheme.inkSecondary)

                    TextField(lang.t("Automation name", "自动化名称"), text: $nameText)
                        .pocketIonFont(.callout, maxPointSize: 19)
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .tint(AntigravityTheme.accentPeriwinkle)
                        .accessibilityIdentifier("field-automation-name")
                }
                .padding(.horizontal, PocketIonSpacing.s14)
                .padding(.vertical, PocketIonSpacing.s10)
            }

            // 2. Host / Model / Project Glass-Nested Group Card (Board 120 `r=22pt`)
            PocketIonSheetNestedCard {
                PocketIonListRow(
                    leading: .badge(systemName: "laptopcomputer", slot: .emerald),
                    title: lang.t("This computer", "此电脑"),
                    trailingValue: activeHostDisplayName,
                    showsChevron: false,
                    minHeight: PocketIonSpacing.streamCardMinHeight
                )

                PocketIonInsetDivider()

                Menu {
                    Button {
                        selectedModelArg = nil
                        selectedModelLabel = store.selectedModelConfig.displayName
                    } label: {
                        let defaultTitle = lang.t(
                            "\(store.selectedModelConfig.displayName) (Default)",
                            "\(store.selectedModelConfig.displayName)（默认）"
                        )
                        if selectedModelArg == nil {
                            Label(defaultTitle, systemImage: "checkmark")
                        } else {
                            Text(defaultTitle)
                        }
                    }
                    Divider()
                    ForEach(enabledModels) { model in
                        Button {
                            selectedModelArg = model.modelId
                            selectedModelLabel = model.displayName
                        } label: {
                            if selectedModelArg == model.modelId {
                                Label(model.displayName, systemImage: "checkmark")
                            } else {
                                Text(model.displayName)
                            }
                        }
                    }
                } label: {
                    PocketIonListRow(
                        leading: .badge(systemName: "sparkles", slot: .neutral),
                        title: lang.t("Model", "模型"),
                        trailingValue: selectedModelLabel,
                        showsChevron: true,
                        minHeight: PocketIonSpacing.streamCardMinHeight
                    )
                }
                .accessibilityIdentifier("picker-automation-model")

                PocketIonInsetDivider()

                Menu {
                    ForEach(selectableProjects, id: \.self) { slug in
                        Button {
                            selectedProjectSlug = slug
                        } label: {
                            if slug == selectedProjectSlug {
                                Label(slug, systemImage: "checkmark")
                            } else {
                                Text(slug)
                            }
                        }
                    }
                } label: {
                    PocketIonListRow(
                        leading: .badge(systemName: "folder.fill", slot: .neutral),
                        title: lang.t("Project", "项目"),
                        trailingValue: selectedProjectSlug.isEmpty ? lang.t("This computer", "此电脑") : selectedProjectSlug,
                        showsChevron: true,
                        minHeight: PocketIonSpacing.streamCardMinHeight
                    )
                }
                .accessibilityIdentifier("picker-automation-project")
            }

            Text(
                isAlwaysOnAutomation
                    ? lang.t("Runs continuously on matching host events.", "在主机匹配事件发生时持续触发运行。")
                    : lang.t("Uses your local files and tools. Schedules only.", "使用本地文件与工具，仅支持定时调度。")
            )
            .pocketIonFont(.footnote, maxPointSize: 16)
            .foregroundStyle(AntigravityTheme.inkSecondary)
            .padding(.horizontal, PocketIonSpacing.s4)

            // 3. Trigger Section
            PocketIonSectionEyebrow(lang.t("Trigger", "触发方式"))

            PocketIonSheetNestedCard {
                VStack(alignment: .leading, spacing: PocketIonSpacing.s12) {
                    HStack(spacing: PocketIonSpacing.s8) {
                        Image(systemName: isAlwaysOnAutomation ? "bolt.fill" : "clock")
                            .font(.system(size: PocketIonMetrics.IconSize.badge, weight: .medium))
                            .foregroundStyle(AntigravityTheme.inkReading)
                        Text(isAlwaysOnAutomation ? lang.t("Always on", "常驻运行") : lang.t("Scheduled", "定时执行"))
                            .pocketIonFont(.calloutSemibold, maxPointSize: 19)
                            .foregroundStyle(AntigravityTheme.inkReading)
                    }
                    .accessibilityIdentifier("label-automation-trigger")

                    if !isAlwaysOnAutomation {
                        HStack(spacing: PocketIonSpacing.s8) {
                            Menu {
                                ForEach(repeatOptions, id: \.self) { opt in
                                    Button {
                                        selectedRepeat = opt
                                    } label: {
                                        if selectedRepeat == opt {
                                            Label(localizedRepeatLabel(opt), systemImage: "checkmark")
                                        } else {
                                            Text(localizedRepeatLabel(opt))
                                        }
                                    }
                                }
                            } label: {
                                schedulePickerPillLabel(localizedRepeatLabel(selectedRepeat))
                            }
                            .accessibilityIdentifier("repeat-pill-\(selectedRepeat.lowercased().replacingOccurrences(of: " ", with: "-"))")

                            if selectedRepeat != "Every hour" {
                                Text(lang.t("at", "于"))
                                    .pocketIonFont(.subhead, maxPointSize: 17)
                                    .foregroundStyle(AntigravityTheme.inkSecondary)

                                Menu {
                                    ForEach(timeOptions, id: \.self) { t in
                                        Button {
                                            selectedTimeLabel = t
                                        } label: {
                                            if selectedTimeLabel == t {
                                                Label(t, systemImage: "checkmark")
                                            } else {
                                                Text(t)
                                            }
                                        }
                                    }
                                } label: {
                                    schedulePickerPillLabel(selectedTimeLabel)
                                }
                                .accessibilityIdentifier("picker-automation-time")
                            }

                            Text(timeZoneShortLabel)
                                .pocketIonFont(.footnote, maxPointSize: 15)
                                .foregroundStyle(AntigravityTheme.inkSecondary)
                                .lineLimit(1)

                            Spacer(minLength: 0)
                        }

                        if selectedRepeat == "Every week" {
                            HStack(spacing: PocketIonSpacing.s6) {
                                ForEach(Self.weekdayItems, id: \.0) { dayNum, enLabel, zhLabel in
                                    let active = (selectedWeekday == dayNum)
                                    Button {
                                        AntigravityHaptics.selection()
                                        selectedWeekday = dayNum
                                    } label: {
                                        Text(lang.t(enLabel, zhLabel))
                                            .pocketIonFont(.caption1Bold, maxPointSize: 14)
                                            .foregroundStyle(active ? AntigravityTheme.pillActiveForeground : AntigravityTheme.inkSecondary)
                                            .frame(maxWidth: .infinity, minHeight: 30)
                                            .background(
                                                Capsule()
                                                    .fill(active ? AntigravityTheme.pillActiveBackground : AntigravityTheme.surfaceWell)
                                            )
                                    }
                                    .buttonStyle(.plain)
                                }
                            }
                        }
                    }
                }
                .padding(.horizontal, PocketIonSpacing.s16)
                .padding(.vertical, PocketIonSpacing.s14)
            }

            // 4. Instructions Field Card (focused border highlight per Board 120)
            PocketIonGroupedCard(isHighlighted: isInstructionsFocused) {
                VStack(alignment: .leading, spacing: PocketIonSpacing.s4) {
                    Text(lang.t("Instructions", "执行指令"))
                        .pocketIonFont(.footnote, maxPointSize: 16)
                        .foregroundStyle(AntigravityTheme.inkSecondary)

                    TextField(
                        lang.t("What should this automation do?", "此自动化任务需要做什么？"),
                        text: $promptText,
                        axis: .vertical
                    )
                    .lineLimit(3...8)
                    .pocketIonFont(.callout, maxPointSize: 19)
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .tint(AntigravityTheme.accentPeriwinkle)
                    .lineSpacing(3)
                    .focused($isInstructionsFocused)
                    .accessibilityIdentifier("field-automation-prompt")
                }
                .padding(.horizontal, PocketIonSpacing.s14)
                .padding(.vertical, PocketIonSpacing.s10)
            }

            Text(lang.t("Each run opens a new conversation.", "每次运行都会开启新对话。"))
                .pocketIonFont(.footnote, maxPointSize: 16)
                .foregroundStyle(AntigravityTheme.inkSecondary)
                .padding(.horizontal, PocketIonSpacing.s4)

            // Destructive Delete CTA (preserves delete action & UI test anchor)
            PocketIonCapsuleButton(
                lang.t("Delete Automation", "删除自动化任务"),
                role: .destructive,
                size: .regular,
                accessibilityIdentifier: "btn-delete-automation"
            ) {
                isShowingDeleteConfirm = true
            }
            .frame(maxWidth: .infinity)
        }, footer: {
            EmptyView()
        })
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("automation-edit-sheet")
        .alert(lang.t("Delete Automation?", "删除自动化任务？"), isPresented: $isShowingDeleteConfirm) {
            Button(lang.t("Delete", "删除"), role: .destructive) {
                store.deleteAutomation(targetAutomationId)
                if let onDeleted {
                    onDeleted()
                } else {
                    closeSheet()
                }
            }
            Button(lang.t("Cancel", "取消"), role: .cancel) {}
        } message: {
            Text(
                lang.t(
                    "This removes \"\(nameText)\". Existing run conversations remain intact.",
                    "这将移除“\(nameText)”。已有运行记录对应的对话仍将保留。"
                )
            )
        }
    }

    private func schedulePickerPillLabel(_ title: String) -> some View {
        HStack(spacing: PocketIonSpacing.s6) {
            Text(title)
                .pocketIonFont(.subheadSemibold, maxPointSize: 17)
                .foregroundStyle(AntigravityTheme.inkReading)
                .lineLimit(1)
            Image(systemName: "chevron.down")
                .font(.system(size: PocketIonMetrics.IconSize.inline - 3, weight: .semibold))
                .foregroundStyle(AntigravityTheme.inkSecondary)
        }
        .padding(.horizontal, PocketIonSpacing.s12)
        .frame(height: PocketIonMetrics.Button.compactHeight)
        .background(Capsule().fill(AntigravityTheme.surfaceSheetChip))
    }

    private func saveChanges() {
        let id = targetAutomationId
        let repeatsCombined = "\(selectedRepeat) · \(selectedTimeLabel)"
        let matchedLocalId = store.projects.first(where: {
            $0.runtime != .cloud && !$0.isNoProject && ($0.name == selectedProjectSlug || $0.id == selectedProjectSlug)
        })?.localProjectId
        Task {
            _ = await store.updateAutomation(
                automationId: id,
                displayName: nameText,
                prompt: promptText,
                cronExpression: cronForSelection,
                projectSlug: selectedProjectSlug,
                projectId: matchedLocalId,
                modelArg: selectedModelArg
            )
            if let idx = store.automations.firstIndex(where: { $0.id == id }) {
                store.automations[idx].repeatsLabel = repeatsCombined
                store.automations[idx].timeLabel = selectedTimeLabel
                store.automations[idx].modelLabel = selectedModelLabel
            }
            closeSheet()
        }
    }

    private func closeSheet() {
        store.presentedSheet = nil
        if let onDismiss {
            onDismiss()
        } else {
            dismiss()
        }
    }
}
