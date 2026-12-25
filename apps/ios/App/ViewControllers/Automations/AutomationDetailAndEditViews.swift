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
                ? PocketIonWords.thisComputer(lang)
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
            return PocketIonComputerWords.fill(
                lang.t("Scheduled on {name}", "已在 {name} 上排期"),
                store.automationComputerName(item),
                lang
            )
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
                    VStack(alignment: .leading, spacing: PocketIonSpacing.sectionGap) {
                        VStack(alignment: .leading, spacing: PocketIonSpacing.s12) {
                            Text(item.title)
                                .pocketIonFont(.title1, maxPointSize: 34)
                                .foregroundStyle(AntigravityTheme.inkReading)
                                .accessibilityAddTraits(.isHeader)
                                .accessibilityIdentifier("automation-detail-title")

                            controlsRow(for: item)
                            actionFeedback(for: item)
                            metadataCard(for: item)

                            Text(displayNextRunCaption(for: item))
                                .pocketIonFont(.footnote, maxPointSize: 16)
                                .foregroundStyle(AntigravityTheme.inkSecondary)
                        }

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
                    lang.t("Delete automation", "删除自动化"),
                    isPresented: $isShowingDeleteConfirm
                ) {
                    Button(PocketIonWords.delete(lang), role: .destructive) {
                        isLeavingAfterDelete = true
                        store.deleteAutomation(item.id)
                        navigateBack()
                    }
                    Button(PocketIonWords.cancel(lang), role: .cancel) {}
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
                Label(PocketIonWords.delete(lang), systemImage: "trash")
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
                PocketIonComputerWords.fill(
                    lang.t(
                        "{name} accepted this run but hasn’t reported it yet. It shows up under Runs once it starts.",
                        "{name} 已接受本次运行，但还没有上报。开始后会显示在运行记录中。"
                    ),
                    store.automationComputerName(item),
                    lang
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
                    subtitle: lang.t("Agent", "Agent"),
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

            PocketIonGroupedCard {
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
            ? PocketIonComputerWords.fill(
                lang.t("Waiting for {name} to record this run…", "正在等待 {name} 记录这次运行…"),
                store.automationComputerName(item),
                lang
            )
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
                    PocketIonWords.retry(lang),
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
                            Label(PocketIonWords.retry(lang), systemImage: "arrow.clockwise")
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

    /// The slug the host stores for an automation outside of projects.
    private static let noProjectSlug = "This Computer"
    private static let allProjectsSlug = "All projects"
    /// Started by events: there is no schedule to edit, and saving would replace the events with one.
    private let isEventAutomation: Bool
    private let isCloudAutomation: Bool
    private let originalProjectSlug: String

    @State private var nameText: String
    @State private var promptText: String
    @State private var selectedProjectSlug: String
    @State private var schedule: AutomationSchedule
    @State private var selectedModelArg: String?
    @State private var selectedModelLabel: String
    @State private var isShowingDeleteConfirm: Bool = false
    @State private var isSaving: Bool = false
    @State private var saveError: String? = nil
    @State private var isShowingSignIn: Bool = false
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
        self.isEventAutomation = target.map { $0.section == .alwaysOn || !$0.isScheduleBuiltin } ?? false
        self.isCloudAutomation = target?.originInstanceUuid == DirectOnePlatformCodec.cloudTriggerOriginUuid
        self.originalProjectSlug = initialProject

        let enabledModels = store.availableModels.filter { !$0.isDisabled }
        let savedModel = target?.modelArg?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        let rawModelLabel = target?.modelLabel?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        let modelName = savedModel.isEmpty ? rawModelLabel : savedModel
        let matchedModel = enabledModels.first(where: {
            $0.modelId.caseInsensitiveCompare(modelName) == .orderedSame
                || $0.displayName.caseInsensitiveCompare(modelName) == .orderedSame
                || $0.canonicalDisplayName.caseInsensitiveCompare(modelName) == .orderedSame
        })
        // A model the phone doesn't know is kept as the host wrote it, or saving would quietly switch to the default.
        let initialModelArg: String? = savedModel.isEmpty ? matchedModel?.modelId : savedModel
        let initialModelLabel: String = matchedModel?.displayName
            ?? (modelName.isEmpty ? store.selectedModelConfig.displayName : modelName)

        self._nameText = State(initialValue: initialName)
        self._promptText = State(initialValue: initialPrompt)
        self._selectedProjectSlug = State(initialValue: initialProject)
        self._schedule = State(
            initialValue: target.map(AutomationSchedule.init(automation:)) ?? AutomationSchedule(cadence: .daily)
        )
        self._selectedModelArg = State(initialValue: initialModelArg)
        self._selectedModelLabel = State(initialValue: initialModelLabel)
    }

    private var lang: AppLanguage { store.appearancePreferences.language }

    private var targetAutomationId: String {
        automationId ?? store.selectedAutomationId
    }

    private var original: AutomationItem? {
        store.automations.first { $0.id == targetAutomationId }
    }

    private var runsIn: AgentsHostFilterScope { store.automationScope(of: original) }

    private var canSave: Bool {
        !isSaving && !isEventAutomation && !promptText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
    }

    private static func isNoProject(_ slug: String) -> Bool {
        slug.isEmpty || AutomationListPresentation.namesNoProject(slug)
    }

    /// The host has no way to take a project off again, so "None" is only there for an automation without one.
    private var offersNoProject: Bool { Self.isNoProject(originalProjectSlug) }

    /// The cloud can't be told "all projects" either.
    private var offersAllProjects: Bool { !isCloudAutomation || originalProjectSlug == Self.allProjectsSlug }

    private var projectDisplayLabel: String {
        if Self.isNoProject(selectedProjectSlug) {
            return lang.t("None", "无")
        }
        return selectedProjectSlug == Self.allProjectsSlug ? lang.t("All projects", "所有项目") : selectedProjectSlug
    }

    private var selectableProjects: [String] {
        let names = store.automationProjects(in: runsIn).map(\.name)
        let known = names.isEmpty && store.isVerificationMode ? ["ledger-svc", "web-console"] : names
        let selected = selectedProjectSlug
        let isSelectedListed = Self.isNoProject(selected)
            || selected == Self.allProjectsSlug
            || known.contains(selected)
        return isSelectedListed ? known : [selected] + known
    }

    private var enabledModels: [CascadeModelConfig] {
        store.availableModels.filter { !$0.isDisabled }
    }

    public var body: some View {
        PocketIonModalSheet(
            title: lang.t("Edit Automation", "编辑自动化"),
            isPresentedAsNativeSheet: true,
            contentHorizontalPadding: PocketIonSpacing.s16,
            contentSpacing: PocketIonSpacing.sectionGap,
            isPage: true,
            leading: {
                PocketIonSheetNestedPillButton(
                    PocketIonWords.cancel(lang),
                    horizontalPadding: PocketIonSpacing.s16,
                    height: 40,
                    accessibilityIdentifier: "btn-cancel-automation-edit"
                ) {
                    closeSheet()
                }
            },
            trailing: {
                PocketIonSheetNestedPillButton(
                    isSaving ? lang.t("Saving…", "保存中…") : lang.t("Save", "保存"),
                    foregroundColor: canSave ? AntigravityTheme.monochromeCTAForeground : AntigravityTheme.inkMuted,
                    isProminent: canSave,
                    horizontalPadding: PocketIonSpacing.s16,
                    height: 40,
                    accessibilityIdentifier: "btn-save-automation-edit"
                ) {
                    Task { await saveChanges() }
                }
                .disabled(!canSave)
            },
            content: {
                if let saveError {
                    AutomationSaveErrorBanner(
                        message: saveError,
                        lang: lang,
                        onSignIn: store.automationsNeedSignIn ? { isShowingSignIn = true } : nil
                    )
                }

                AutomationInstructionsSection(
                    lang: lang,
                    text: $promptText,
                    isFocused: $isInstructionsFocused,
                    accessibilityIdentifier: "field-automation-prompt"
                )
                .disabled(isEventAutomation)

                if isEventAutomation {
                    eventSection
                } else {
                    AutomationScheduleSection(
                        lang: lang,
                        schedule: $schedule,
                        customLabel: original?.repeatsLabel ?? "",
                        repeatIdentifier: "picker-automation-repeat",
                        timeIdentifier: "picker-automation-time"
                    )
                }

                PocketIonPageSection(lang.t("Options", "选项")) {
                    PocketIonGroupedCard {
                        // The cloud picks the model itself, and an automation started by events has none to show.
                        if !isCloudAutomation && !isEventAutomation {
                            modelMenu
                            PocketIonInsetDivider()
                        }
                        projectMenu
                        PocketIonInsetDivider()
                        AutomationNameRow(
                            lang: lang,
                            text: $nameText,
                            accessibilityIdentifier: "field-automation-name"
                        )
                    }
                    .disabled(isEventAutomation)

                    PocketIonPageNote(
                        isEventAutomation
                            ? AutomationFormText.eventNote(lang: lang)
                            : AutomationFormText.runNote(host: store.automationHostName(of: runsIn), lang: lang)
                    )
                }

                PocketIonCapsuleButton(
                    lang.t("Delete automation", "删除自动化"),
                    role: .destructive,
                    size: .regular,
                    isFullWidth: true,
                    accessibilityIdentifier: "btn-delete-automation"
                ) {
                    isShowingDeleteConfirm = true
                }
            },
            footer: { EmptyView() }
        )
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("automation-edit-sheet")
        .alert(lang.t("Delete automation?", "删除自动化？"), isPresented: $isShowingDeleteConfirm) {
            Button(PocketIonWords.delete(lang), role: .destructive) {
                store.deleteAutomation(targetAutomationId)
                if let onDeleted {
                    onDeleted()
                } else {
                    closeSheet()
                }
            }
            Button(PocketIonWords.cancel(lang), role: .cancel) {}
        } message: {
            Text(
                lang.t(
                    "This removes \"\(nameText)\". Existing run conversations remain intact.",
                    "这将移除“\(nameText)”。已有运行记录对应的对话仍将保留。"
                )
            )
        }
        .automationSignInSheet(isPresented: $isShowingSignIn, store: store) { saveError = nil }
    }

    /// An automation started by events has no time to pick.
    private var eventSection: some View {
        PocketIonPageSection(lang.t("Schedule", "时间安排")) {
            PocketIonGroupedCard {
                PocketIonListRow(
                    leading: .badge(systemName: "bolt.fill", slot: .emerald),
                    title: lang.t("Always on", "常驻运行"),
                    subtitle: lang.t("Runs on matching events on your computer", "电脑上发生匹配事件时运行")
                )
            }
        }
        .accessibilityIdentifier("label-automation-trigger")
    }

    private var modelMenu: some View {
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
    }

    private var projectMenu: some View {
        Menu {
            if offersNoProject {
                projectOption(Self.noProjectSlug, title: lang.t("None", "无"))
            }
            if offersAllProjects {
                projectOption(Self.allProjectsSlug, title: lang.t("All projects", "所有项目"))
            }
            if !selectableProjects.isEmpty {
                Divider()
                ForEach(selectableProjects, id: \.self) { slug in
                    projectOption(slug, title: slug)
                }
            }
        } label: {
            PocketIonListRow(
                leading: .badge(systemName: "folder.fill", slot: .neutral),
                title: lang.t("Project", "项目"),
                trailingValue: projectDisplayLabel,
                showsChevron: !isEventAutomation,
                minHeight: PocketIonSpacing.streamCardMinHeight
            )
        }
        .accessibilityIdentifier("picker-automation-project")
    }

    private func projectOption(_ slug: String, title: String) -> some View {
        AutomationMenuChoice(title: title, isSelected: projectDisplayLabel == title) {
            selectedProjectSlug = slug
        }
    }

    private func saveChanges() async {
        guard canSave else { return }
        guard let existing = original else {
            saveError = lang.t("This automation is no longer on the computer.", "电脑上已没有这个自动化任务。")
            return
        }
        isSaving = true
        saveError = nil
        defer { isSaving = false }

        let id = targetAutomationId
        let slug = selectedProjectSlug
        let matchedLocalId = isCloudAutomation ? nil : store.automationProjects(in: runsIn).first(where: {
            $0.name == slug || $0.id == slug
        })?.localProjectId
        let didSave = await store.updateAutomation(
            automationId: id,
            displayName: AutomationFormText.effectiveName(typed: nameText, instructions: promptText),
            prompt: promptText,
            cronExpression: schedule.savedCron(replacing: existing),
            projectSlug: slug,
            projectId: matchedLocalId ?? (existing.projectSlug == slug ? existing.projectId : nil),
            allProjects: slug == Self.allProjectsSlug,
            modelArg: selectedModelArg
        )
        // The verification scenes have no host to save to.
        guard didSave || store.isVerificationMode else {
            saveError = store.automationsErrorText ?? PocketIonWords.couldnt(lang.t("save the automation", "保存自动化"), lang)
            return
        }
        if let idx = store.automations.firstIndex(where: { $0.id == id }) {
            if let cadence = schedule.cadence {
                store.automations[idx].repeatsLabel = "\(cadence.rawValue) · \(schedule.timeLabel)"
                store.automations[idx].timeLabel = schedule.timeLabel
            }
            store.automations[idx].modelLabel = selectedModelLabel
        }
        closeSheet()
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
