import SwiftUI
import AntigravityData

/// State `UE06_AUTOMATIONS`: Automations Hub (UE v2 Board `118` / `v2-ios-automations.png`).
/// Preserves shipped Local & Cloud Automations, Always-On sidecars, OAuth consent/expiry banners,
/// and natural-language prompt creation using Stage 1+2 PocketIon v2 Design System primitives.
public struct AutomationsViewController: View {
    @Bindable public var store: AntigravitySessionStore
    public var onSelectTab: ((ShellTab) -> Void)?
    public var onOpenDisplayOptions: (() -> Void)?
    public var onOpenSidebar: (() -> Void)?
    public var onOpenAutomationDetail: ((String) -> Void)?

    public struct ScheduledAutomationCardModel: Identifiable {
        public let id: String
        public var title: String
        public var subtitle: String
        public let cardAccessibilityId: String
    }

    private enum AutomationSectionFilter: String, CaseIterable, Identifiable {
        case all = "All"
        case scheduled = "Scheduled"
        case alwaysOn = "Always On"
        case paused = "Paused"

        var id: String { rawValue }

        func localizedTitle(for lang: AppLanguage) -> String {
            switch self {
            case .all: return lang.t("All", "全部")
            case .scheduled: return lang.t("Scheduled", "定时")
            case .alwaysOn: return lang.t("Always On", "常驻")
            case .paused: return lang.t("Paused", "已暂停")
            }
        }
    }

    private var lang: AppLanguage { store.appearancePreferences.language }
    @Environment(\.openURL) private var openURL
    @Environment(\.scenePhase) private var scenePhase
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    @State private var quickPromptText: String = ""
    @State private var isPausedResumed: Bool = false
    @State private var isShowingEditorSheet: Bool = false
    @State private var isShowingGoogleSignIn: Bool = false
    @State private var sectionFilter: AutomationSectionFilter = .all
    @State private var deletingAutomation: AutomationItem? = nil
    /// The card whose Retry runs.
    @State private var retriedContent: PageContent? = nil

    @State private var scheduledAutomations: [ScheduledAutomationCardModel] = [
        ScheduledAutomationCardModel(
            id: "auto-nightly-audit",
            title: "Nightly dependency audit",
            subtitle: "Daily at 02:00 · ledger-svc · Flash",
            cardAccessibilityId: "automation-card-nightly"
        ),
        ScheduledAutomationCardModel(
            id: "auto-standup-summary",
            title: "Standup summary",
            subtitle: "Weekdays at 09:30 · Flash",
            cardAccessibilityId: "automation-card-standup"
        )
    ]

    public init(
        store: AntigravitySessionStore,
        onSelectTab: ((ShellTab) -> Void)? = nil,
        onOpenDisplayOptions: (() -> Void)? = nil,
        onOpenSidebar: (() -> Void)? = nil,
        onOpenAutomationDetail: ((String) -> Void)? = nil
    ) {
        self.store = store
        self.onSelectTab = onSelectTab
        self.onOpenDisplayOptions = onOpenDisplayOptions
        self.onOpenSidebar = onOpenSidebar
        self.onOpenAutomationDetail = onOpenAutomationDetail
    }

    private var isLiveMode: Bool {
        !store.isVerificationMode || store.isLiveBackendConnected
    }

    private var isAuthExpired: Bool {
        !store.isConnectingToBackend
            && store.connectionLifecyclePhase != .connecting
            && (store.isAutomationsAuthExpired
                || store.isCloudReauthRequired
                || store.connectionStatusText == "Google Sign-In Expired")
    }

    private var sectionCounts: (scheduled: Int, alwaysOn: Int, paused: Int) {
        guard isLiveMode else { return (scheduledAutomations.count, 0, isPausedResumed ? 0 : 1) }
        return (store.scheduledAutomations.count, store.alwaysOnAutomations.count, store.pausedAutomations.count)
    }

    private var showsFilters: Bool {
        let counts = sectionCounts
        return AutomationListPresentation.showsFilters(
            scheduledCount: counts.scheduled,
            alwaysOnCount: counts.alwaysOn,
            pausedCount: counts.paused
        )
    }

    /// A filter for each kind there is; without filters the page always shows everything.
    private var visibleFilterOptions: [AutomationSectionFilter] {
        let counts = sectionCounts
        return [.all]
            + (counts.scheduled > 0 ? [.scheduled] : [])
            + (counts.alwaysOn > 0 ? [.alwaysOn] : [])
            + (counts.paused > 0 ? [.paused] : [])
    }

    private var activeFilter: AutomationSectionFilter {
        showsFilters && visibleFilterOptions.contains(sectionFilter) ? sectionFilter : .all
    }

    /// Which computer the list belongs to, with the dot that says whether it can be reached.
    private var hostLabel: (name: String, slot: PocketIonAccentSlot) {
        guard isLiveMode else { return hostLabel(store.activeHost.hostname, isOnline: true) }
        let pairedHosts = store.pairedLocalHosts
        let onlineHosts = pairedHosts.filter {
            store.isLocalHostOnline(instanceId: $0.instanceId, hostname: $0.hostname)
        }
        if case .localHost(let id, let name) = store.selectedHostScope {
            let displayName = name.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
                ? store.activeHost.hostname
                : name
            let isOnline = store.isLocalHostOnline(instanceId: id, hostname: displayName)
            return hostLabel(displayName, isOnline: isOnline)
        }
        if pairedHosts.count > 1 && !store.isCloudOnlyConnected {
            return hostLabel(lang.t("All hosts", "全部主机"), isOnline: !onlineHosts.isEmpty)
        }
        let isActiveHostOnline = store.isLocalHostOnline(
            instanceId: store.activeHost.instanceId,
            hostname: store.activeHost.hostname
        )
        if isActiveHostOnline { return hostLabel(store.activeHost.hostname, isOnline: true) }
        if let online = onlineHosts.first { return hostLabel(online.hostname, isOnline: true) }
        if store.isCloudOnlyConnected { return hostLabel(lang.t("Cloud", "云端"), isOnline: true) }
        return hostLabel(store.activeHost.hostname, isOnline: false)
    }

    /// An online computer is just its name; only a missing one gets a word and a colour.
    private func hostLabel(_ name: String, isOnline: Bool) -> (name: String, slot: PocketIonAccentSlot) {
        let shown = name.isEmpty ? lang.t("Host", "主机") : name
        guard !isOnline else { return (shown, .emerald) }
        return (lang.t("\(shown) · Offline", "\(shown) · 离线"), .amber)
    }

    @ViewBuilder
    private var hostAccessory: some View {
        if showsHostScopeSwitcher {
            hostScopeSwitcherMenu
        } else {
            PocketIonHostLabel(hostLabel.name, slot: hostLabel.slot)
        }
    }

    private var showsHostScopeSwitcher: Bool {
        isLiveMode && store.pairedLocalHosts.count > 1
    }

    private var hasMultiOriginAutomations: Bool {
        guard isLiveMode else { return false }
        let distinctOrigins = Set(
            store.automations.compactMap { item -> String? in
                let origin = item.originInstanceUuid?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
                return origin.isEmpty ? nil : origin
            }
        )
        return distinctOrigins.count > 1 || (store.selectedHostScope == .allHosts && store.pairedLocalHosts.count > 1)
    }

    private func hostDisplayName(for item: AutomationItem) -> String? {
        guard let origin = item.originInstanceUuid?.trimmingCharacters(in: .whitespacesAndNewlines),
              !origin.isEmpty else {
            return nil
        }
        if origin == DirectOnePlatformCodec.cloudTriggerOriginUuid {
            return lang.t("Cloud", "云端")
        }
        return store.automationHostName(originInstanceUuid: origin)
    }

    public var body: some View {
        ScrollView(.vertical, showsIndicators: false) {
            VStack(alignment: .leading, spacing: PocketIonSpacing.sectionGap) {
                if isLiveMode {
                    liveAutomationsBody
                } else {
                    if showsFilters { filterPillsStrip }
                    createWithPromptCard
                    verificationScheduledSection
                    verificationPausedSection
                }
            }
            .padding(.horizontal, PocketIonSpacing.s16)
            .padding(.top, PocketIonSpacing.s10)
            .padding(.bottom, PocketIonSpacing.s28)
            .antigravityPullToRefreshStyle()
        }
        .scrollBounceBehavior(.always, axes: .vertical)
        .antigravitySoftTopScrollEdge()
        .safeAreaInset(edge: .top, spacing: 0) {
            pageBar
        }
        .antigravityRefreshable {
            await store.refreshAutomationsFromPull()
        }
        .background(AntigravityTheme.canvasObsidian.ignoresSafeArea())
        .pageNow()
        .task {
            guard isLiveMode else { return }
            store.selectedTab = .automations
            await store.refreshAutomations(silent: !store.automations.isEmpty)
        }
        .onChange(of: store.selectedHostScope) { _, _ in
            guard isLiveMode, store.selectedTab == .automations else { return }
            Task {
                await store.refreshAutomations(silent: !store.automations.isEmpty)
            }
        }
        .onChange(of: store.activeHost.instanceId) { _, _ in
            guard isLiveMode, store.selectedTab == .automations else { return }
            Task {
                await store.refreshAutomations(silent: !store.automations.isEmpty)
            }
        }
        .onChange(of: store.isLiveBackendConnected) { oldConnected, newConnected in
            guard isLiveMode, !oldConnected, newConnected, store.selectedTab == .automations else { return }
            Task {
                await store.refreshAutomations(silent: !store.automations.isEmpty)
            }
        }
        .onChange(of: store.activeRoute) { oldRoute, newRoute in
            guard isLiveMode, store.selectedTab == .automations else { return }
            if oldRoute != .tabRoot && newRoute == .tabRoot {
                Task {
                    await store.refreshAutomations(silent: !store.automations.isEmpty)
                }
            }
        }
        .onChange(of: scenePhase) { _, newPhase in
            guard isLiveMode, newPhase == .active else { return }
            store.handleForegroundReturnForCloudTriggerOAuth()
        }
        .task(id: store.cloudTriggerAuthNotice) {
            guard let notice = store.cloudTriggerAuthNotice,
                  !notice.isEmpty,
                  !store.cloudTriggerAuthNoticeIsError else { return }
            try? await Task.sleep(nanoseconds: 6_000_000_000)
            if !Task.isCancelled && store.cloudTriggerAuthNotice == notice {
                store.clearCloudTriggerAuthNotice()
            }
        }
        .sheet(isPresented: $isShowingEditorSheet) {
            AutomationEditorSheetView(
                store: store,
                initialPromptSeed: quickPromptText,
                onDismiss: { isShowingEditorSheet = false }
            )
            .pocketIonModalSheetPresentation(preset: .largeOnly)
        }
        .automationSignInSheet(isPresented: $isShowingGoogleSignIn, store: store)
        .alert(
            lang.t("Delete Task", "删除任务"),
            isPresented: Binding(
                get: { deletingAutomation != nil },
                set: { if !$0 { deletingAutomation = nil } }
            ),
            presenting: deletingAutomation
        ) { target in
            Button(lang.t("Delete", "删除"), role: .destructive) {
                store.deleteAutomation(target.id)
                deletingAutomation = nil
            }
            Button(lang.t("Cancel", "取消"), role: .cancel) {
                deletingAutomation = nil
            }
        } message: { target in
            Text(
                lang.t(
                    "Are you sure you want to delete \"\(target.title)\"? Existing conversation history will remain intact.",
                    "确定要删除“\(target.title)”吗？已有对话记录将保留。"
                )
            )
        }
    }

    // MARK: - 1. Page Bar (UE v2-ds-pages: sidebar, title, plus)

    private func triggerOpenAutomationDetail(_ id: String) {
        AntigravityHaptics.selection()
        if let onOpenAutomationDetail {
            onOpenAutomationDetail(id)
        } else {
            store.openAutomationDetail(id)
        }
    }

    private var pageBar: some View {
        PocketIonPageBar(
            title: lang.t("Automations", "自动化"),
            keepsButtonsBesideSystemBar: true
        ) {
            AntigravityGlassIconButton(
                systemImage: "sidebar.left",
                diameter: PocketIonMetrics.GlassControl.iconButtonSize,
                iconSize: PocketIonMetrics.IconSize.toolbar,
                accessibilityLabel: lang.t("Open sidebar", "打开侧边栏"),
                accessibilityIdentifier: PocketIonAccessibilityID.Home.sidebarButton
            ) {
                if let onOpenSidebar {
                    onOpenSidebar()
                } else {
                    store.isSidebarPresented = true
                }
            }
        } trailing: {
            AntigravityGlassIconButton(
                systemImage: "plus",
                diameter: PocketIonMetrics.GlassControl.iconButtonSize,
                iconSize: PocketIonMetrics.IconSize.toolbar - 1,
                accessibilityLabel: lang.t("New Automation", "新建自动化"),
                accessibilityIdentifier: "btn-automations-new"
            ) {
                isShowingEditorSheet = true
            }
        }
    }

    // MARK: - 2. Inline Filter Pills & Create with Prompt Card

    private var filterPillsStrip: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: PocketIonSpacing.s8) {
                ForEach(visibleFilterOptions) { option in
                    PocketIonFilterPill(
                        option.localizedTitle(for: lang),
                        isSelected: activeFilter == option,
                        accessibilityIdentifier: "filter-automation-\(option.rawValue.lowercased().replacingOccurrences(of: " ", with: "-"))"
                    ) {
                        withAnimation(AntigravityMotion.selectionPill(reduceMotion: reduceMotion)) {
                            sectionFilter = option
                        }
                    }
                }
            }
        }
    }

    private func selectHostScopeDeferred(_ scope: AgentsHostFilterScope) {
        store.scheduleHostScopeSwitchFromMenu(scope, entryPoint: .automationsPicker)
    }

    private var hostScopeSwitcherMenu: some View {
        Menu {
            Button {
                selectHostScopeDeferred(.allHosts)
            } label: {
                if store.selectedHostScope == .allHosts {
                    Label(lang.t("All hosts", "全部主机"), systemImage: "checkmark")
                } else {
                    Text(lang.t("All hosts", "全部主机"))
                }
            }

            Divider()

            ForEach(store.pairedLocalHosts) { host in
                let isSelected: Bool = {
                    if case .localHost(let id, _) = store.selectedHostScope {
                        return id == host.instanceId
                    }
                    return false
                }()
                let isOnline = store.isLocalHostOnline(instanceId: host.instanceId, hostname: host.hostname)
                let statusSuffix = isOnline ? "" : lang.t(" (Offline)", "（离线）")
                Button {
                    selectHostScopeDeferred(.localHost(id: host.instanceId, name: host.hostname))
                } label: {
                    if isSelected {
                        Label("\(host.hostname)\(statusSuffix)", systemImage: "checkmark")
                    } else {
                        Text("\(host.hostname)\(statusSuffix)")
                    }
                }
            }
        } label: {
            PocketIonHostLabel(hostLabel.name, slot: hostLabel.slot, isMenu: true)
                .contentShape(Rectangle())
        }
        .accessibilityIdentifier("automations-host-scope-picker")
    }

    private var createWithPromptCard: some View {
        let trimmed = quickPromptText.trimmingCharacters(in: .whitespacesAndNewlines)
        return PocketIonGroupedCard {
            VStack(alignment: .leading, spacing: PocketIonSpacing.s4) {
                Text(lang.t("Create with Prompt", "用提示词创建"))
                    .pocketIonFont(.footnote, maxPointSize: 16)
                    .foregroundStyle(AntigravityTheme.inkSecondary)

                HStack(spacing: PocketIonSpacing.s8) {
                    TextField(
                        lang.t("Every weekday at 9, summarize…", "每个工作日 9 点汇总变更…"),
                        text: $quickPromptText,
                        prompt: Text(lang.t("Every weekday at 9, summarize…", "每个工作日 9 点汇总变更…"))
                            .foregroundStyle(AntigravityTheme.inkMuted)
                    )
                    .pocketIonFont(.callout, maxPointSize: 19)
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .tint(AntigravityTheme.accentPeriwinkle)
                    .lineLimit(1)
                    .submitLabel(.go)
                    .onSubmit {
                        submitQuickPrompt()
                    }
                    .accessibilityIdentifier("automation-prompt-input")

                    if !trimmed.isEmpty {
                        PocketIonCapsuleButton(
                            lang.t("Create", "创建"),
                            role: .prominent,
                            size: .compact,
                            accessibilityIdentifier: "btn-create-automation-inline"
                        ) {
                            submitQuickPrompt()
                        }
                    }
                }
            }
            .padding(.horizontal, PocketIonSpacing.s16)
            .padding(.vertical, PocketIonSpacing.s12)
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("btn-automations-create-with-prompt")
    }

    private func submitQuickPrompt() {
        let trimmed = quickPromptText.trimmingCharacters(in: .whitespacesAndNewlines)
        if isLiveMode {
            store.openAutomationPromptDraft(prompt: trimmed)
            quickPromptText = ""
        } else {
            createInlineAutomation()
        }
    }

    // MARK: - 3. Verification / ESDD Fixture Sections (Board 118 1:1)

    @ViewBuilder
    private var verificationScheduledSection: some View {
        if (activeFilter == .all || activeFilter == .scheduled) && !scheduledAutomations.isEmpty {
            PocketIonPageSection(
                lang.t("Scheduled · \(scheduledAutomations.count)", "定时运行 · \(scheduledAutomations.count)"),
                trailing: { hostAccessory }
            ) {
                PocketIonGroupedCard {
                    ForEach(Array(scheduledAutomations.enumerated()), id: \.element.id) { idx, item in
                        Button {
                            triggerOpenAutomationDetail(item.id)
                        } label: {
                            PocketIonListRow(
                                leading: .badge(systemName: "clock.fill", slot: .violet),
                                title: item.title,
                                subtitle: item.subtitle,
                                showsChevron: true
                            )
                        }
                        .buttonStyle(.plain)
                        .accessibilityIdentifier(item.cardAccessibilityId)

                        if idx < scheduledAutomations.count - 1 {
                            PocketIonInsetDivider()
                        }
                    }
                }
            }
        }
    }

    @ViewBuilder
    private var verificationPausedSection: some View {
        if (activeFilter == .all || activeFilter == .paused) && !isPausedResumed {
            PocketIonPageSection(lang.t("Paused · 1", "已暂停 · 1")) {
                PocketIonGroupedCard {
                    PocketIonListRow(
                        leading: .badge(systemName: "clock.fill", slot: .neutral),
                        title: "Bundle size watch",
                        subtitle: "Weekdays at 08:00 · web-console"
                    ) {
                        resumeButton(accessibilityIdentifier: "btn-resume-paused") {
                            withAnimation(AntigravityMotion.disclosure(reduceMotion: reduceMotion)) {
                                isPausedResumed = true
                            }
                        }
                    }
                }
            }
        }
    }

    /// Paused is said by its section; the row only offers the way out of it.
    private func resumeButton(accessibilityIdentifier: String, action: @escaping () -> Void) -> some View {
        Button {
            AntigravityHaptics.selection()
            action()
        } label: {
            Text(lang.t("Resume", "恢复"))
                .pocketIonFont(.footnoteSemibold, maxPointSize: 16)
                .foregroundStyle(AntigravityTheme.inkReading)
                .lineLimit(1)
                .padding(.horizontal, PocketIonSpacing.s14)
                .frame(height: PocketIonMetrics.FilterPill.height)
                .background(Capsule().fill(AntigravityTheme.surfaceWell))
                .frame(minHeight: PocketIonMetrics.minTouchTargetPt)
                .contentShape(Rectangle())
        }
        .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.97, pressedOpacity: 0.86))
        .accessibilityIdentifier(accessibilityIdentifier)
    }

    // MARK: - 4. Live Backend Automations View (Board 118 + Shipped Cloud / Always-On Parity)

    @ViewBuilder
    private var liveAutomationsBody: some View {
        let content = pageContent
        if content == .refused || content == .offline || content == .failed {
            // The card below says it. The same thing twice on a page reads like two problems.
            EmptyView()
        } else if let err = store.automationsErrorText, !err.isEmpty {
            automationErrorBanner(err)
        } else if showsUnavailableHostsNotice {
            automationErrorBanner(
                unavailableHostsMessage,
                needsSignIn: !store.signInRequiredAutomationHostNames.isEmpty
            )
        }

        if let issue = store.automationSetupIssue {
            dismissibleNotice(
                issue.message(in: store.appearancePreferences.language),
                systemImage: "exclamationmark.triangle.fill",
                slot: .coral,
                accessibilityIdentifier: "banner-automation-setup-issue",
                onDismiss: store.dismissAutomationSetupIssue
            )
        }

        if let notice = store.cloudTriggerAuthNotice, !notice.isEmpty {
            cloudTriggerAuthNoticeBanner(notice, isError: store.cloudTriggerAuthNoticeIsError)
        }

        if store.cloudTriggerAuthState.needsOAuthConsent(for: store.automations) {
            cloudTriggerOAuthConsentBanner
        } else {
            let expiry = CloudTriggerAuthState.credentialExpiryStatus(for: store.automations)
            if expiry != .none {
                cloudTriggerCredentialExpiryBanner(status: expiry)
            }
        }

        if store.automations.isEmpty {
            if !store.hasPairedBackend && !store.isLiveBackendConnected {
                PocketIonStateCard(
                    systemImage: "desktopcomputer",
                    slot: .neutral,
                    title: lang.t("No computer yet", "还没有电脑"),
                    message: lang.t(
                        "Connect one to see and start automations.",
                        "连接电脑后即可查看和启动自动化。"
                    ),
                    actionTitle: lang.t("Open Settings", "打开设置")
                ) {
                    onSelectTab?(.settings)
                }
            } else {
                if showsHostScopeSwitcher {
                    hostScopeSwitcherMenu
                }
                createWithPromptCard

                PocketIonLoadingContent(
                    isLoading: content == .bars,
                    says: PocketIonWords.connectingTo(computers([]), lang),
                    wayOut: (PocketIonWords.retry(lang), retryLoad)
                ) {
                    PocketIonSkeletonListCard(
                        label: lang.t("automations", "自动化"),
                        lines: 2,
                        hasLead: true,
                        identifier: "automations-syncing-indicator"
                    )
                } content: {
                    stateCard(content)
                }
            }
        } else {
            if showsFilters { filterPillsStrip }
            createWithPromptCard

            let showScheduled = (activeFilter == .all || activeFilter == .scheduled) && !store.scheduledAutomations.isEmpty
            let showAlwaysOn = (activeFilter == .all || activeFilter == .alwaysOn) && !store.alwaysOnAutomations.isEmpty
            let showPaused = (activeFilter == .all || activeFilter == .paused) && !store.pausedAutomations.isEmpty

            if showScheduled {
                liveSection(
                    title: lang.t("Scheduled · \(store.scheduledAutomations.count)", "定时运行 · \(store.scheduledAutomations.count)"),
                    items: store.scheduledAutomations,
                    namesHost: true
                ) { liveScheduledRow($0) }
            }

            if showAlwaysOn {
                liveSection(
                    title: lang.t("Always on · \(store.alwaysOnAutomations.count)", "常驻运行 · \(store.alwaysOnAutomations.count)"),
                    items: store.alwaysOnAutomations,
                    namesHost: !showScheduled
                ) { liveAlwaysOnRow($0) }
            }

            if showPaused {
                liveSection(
                    title: lang.t("Paused · \(store.pausedAutomations.count)", "已暂停 · \(store.pausedAutomations.count)"),
                    items: store.pausedAutomations,
                    namesHost: !showScheduled && !showAlwaysOn
                ) { livePausedRow($0) }
            }
        }
    }

    /// The computer is named once, at the first section on the page.
    private func liveSection<Row: View>(
        title: String,
        items: [AutomationItem],
        namesHost: Bool,
        @ViewBuilder row: @escaping (AutomationItem) -> Row
    ) -> some View {
        PocketIonPageSection(title, trailing: { if namesHost { hostAccessory } }) {
            PocketIonGroupedCard {
                ForEach(Array(items.enumerated()), id: \.element.id) { idx, item in
                    row(item)
                    if idx < items.count - 1 {
                        PocketIonInsetDivider()
                    }
                }
            }
        }
    }

    private var showsUnavailableHostsNotice: Bool {
        let hasUnreadHosts = !store.unavailableAutomationHostNames.isEmpty
            || !store.signInRequiredAutomationHostNames.isEmpty
        return hasUnreadHosts && !store.isUnavailableAutomationsNoticeDismissed
    }

    private var unavailableHostsMessage: String {
        let signInNames = store.signInRequiredAutomationHostNames
        if !signInNames.isEmpty {
            return lang.t(
                "Sign in to Google again to load automations on \(signInNames.joined(separator: ", ")).",
                "请重新登录 Google，以加载 \(signInNames.joined(separator: "、")) 上的自动化任务。"
            )
        }
        let names = store.unavailableAutomationHostNames
        return lang.t(
            "Couldn't refresh automations on \(names.joined(separator: ", ")). Showing the last known list.",
            "未能刷新 \(names.joined(separator: "、")) 上的自动化任务，当前显示上次的结果。"
        )
    }

    private var pageContent: PageContent {
        // A computer the app has no way to can't say that it is offline.
        let hasNoWay = !store.hasLoadedAutomations && !store.isLiveBackendConnected && !store.isConnectingNow
        return PageContent.of(
            hasContent: !store.automations.isEmpty,
            answered: store.hasCompleteAutomationList,
            refused: !store.signInRequiredAutomationHostNames.isEmpty
                || store.isAutomationsAuthExpired
                || store.wereAutomationsRefused,
            offline: !store.offlineAutomationHostNames.isEmpty || hasNoWay,
            failed: store.didLastAutomationsReadFail || !store.unavailableAutomationHostNames.isEmpty
        ).orStays(retriedContent)
    }

    private func retryLoad() {
        let content = pageContent
        retriedContent = content == .bars ? nil : content
        Task {
            store.askAgainNow()
            await store.refreshAutomationsFromPull()
            retriedContent = nil
        }
    }

    /// Without names it is the one computer the page is about.
    private func computers(_ names: [String]) -> String {
        guard names.isEmpty else { return names.joined(separator: lang.t(", ", "、")) }
        if case .localHost(let id, let name) = store.selectedHostScope {
            return store.resolvedHostName(forInstanceUuid: id, fallback: name)
        }
        let name = store.activeHost.hostname
        return name.isEmpty ? lang.t("your computer", "你的电脑") : name
    }

    /// No automations to show: why, or what comes here.
    @ViewBuilder
    private func stateCard(_ content: PageContent) -> some View {
        switch content {
        case .refused:
            refusedCard
        case .offline:
            let names = store.offlineAutomationHostNames
            failedCard(
                systemImage: "wifi.slash",
                slot: .neutral,
                title: names.count > 1 ? couldntLoad : PocketIonWords.isOffline(computers(names), lang),
                message: names.count > 1 ? lang.t("\(computers(names)) are offline.", "\(computers(names)) 已离线。") : nil,
                identifier: "automations-hosts-offline"
            )
        case .failed:
            failedCard(
                systemImage: "exclamationmark.triangle.fill",
                slot: .coral,
                title: couldntLoad,
                message: PocketIonWords.didntAnswer(computers(store.unavailableAutomationHostNames), lang),
                identifier: "automations-not-loaded"
            )
        case .empty:
            PocketIonStateCard(
                systemImage: "clock.fill",
                slot: .violet,
                title: lang.t("No automations yet", "还没有自动化"),
                message: lang.t("Say what should run, and when.", "说说要做什么、什么时候做。"),
                actionTitle: lang.t("New automation", "新建自动化"),
                actionIdentifier: "btn-empty-new-automation"
            ) {
                isShowingEditorSheet = true
            }
        case .content, .noMatches, .bars:
            EmptyView()
        }
    }

    private var couldntLoad: String {
        PocketIonWords.couldnt(lang.t("load automations", "加载自动化"), lang)
    }

    /// Over the relay it is this phone's own Google sign-in that ran out, so the way back is here and not on the computer.
    private var refusedCard: some View {
        let signsInHere = store.activeHost.channel == .cloudRelay
        let refusing = computers(store.signInRequiredAutomationHostNames)
        return PocketIonStateCard(
            systemImage: "lock.fill",
            slot: .coral,
            title: PocketIonWords.refusedAccess(refusing, lang),
            message: signsInHere
                ? lang.t("Sign in to Google again to load automations.", "请重新登录 Google 以加载自动化。")
                : PocketIonWords.signInAgain(refusing, lang),
            actionTitle: signsInHere ? lang.t("Sign in to Google", "重新登录 Google") : PocketIonWords.retry(lang),
            isWorking: retriedContent != nil
        ) {
            if signsInHere {
                isShowingGoogleSignIn = true
            } else {
                retryLoad()
            }
        }
        .accessibilityIdentifier("automations-refused-card")
    }

    private func failedCard(
        systemImage: String,
        slot: PocketIonAccentSlot,
        title: String,
        message: String?,
        identifier: String
    ) -> some View {
        PocketIonStateCard(
            systemImage: systemImage,
            slot: slot,
            title: title,
            message: message,
            actionTitle: PocketIonWords.retry(lang),
            isWorking: retriedContent != nil,
            onAction: retryLoad
        )
        .accessibilityIdentifier(identifier)
    }

    private func compactScheduleSubtitle(for item: AutomationItem) -> TimedText {
        if item.needsReview, item.section != .scheduled, !item.lastRunText.isEmpty {
            return TimedText([item.localizedLastRunText(for: lang)], item.lastRunAt, lang)
        }
        return TimedText([scheduleSubtitle(for: item)], nil, lang)
    }

    private func scheduleSubtitle(for item: AutomationItem) -> String {
        let base: String = {
            let summary = AutomationListPresentation.rowSubtitle(
                scheduleSummary: item.scheduleSummary,
                projectSlug: item.projectSlug
            )
            if !summary.isEmpty { return summary }
            let next = item.nextRunText.trimmingCharacters(in: .whitespacesAndNewlines)
            if !next.isEmpty && next != "Paused" {
                return lang.t("Next: \(next)", "下次：\(next)")
            }
            return AutomationListPresentation.namesNoProject(item.projectSlug) ? "" : item.projectSlug
        }()
        // With several computers in one list, the row has to say which one; otherwise the section title does.
        if hasMultiOriginAutomations,
           let hostName = hostDisplayName(for: item),
           !hostName.isEmpty,
           !base.localizedCaseInsensitiveContains(hostName) {
            return base.isEmpty ? hostName : "\(base) · \(hostName)"
        }
        return base
    }

    private func liveScheduledRow(_ item: AutomationItem) -> some View {
        Button {
            triggerOpenAutomationDetail(item.id)
        } label: {
            PocketIonListRow(
                leading: item.isRunningNow
                    ? .spinner(isAnimated: true, tint: PocketIonAccentSlot.ionBlue.glyphColor)
                    : .badge(systemName: "clock.fill", slot: .violet),
                title: item.title,
                showsChevron: true
            ) {
                if item.needsReview {
                    PocketIonStatusDot(slot: .amber, diameter: 7)
                }
            }
            .subtitle(compactScheduleSubtitle(for: item))
        }
        .buttonStyle(.plain)
        .contentShape(
            .contextMenuPreview,
            RoundedRectangle(cornerRadius: PocketIonRadii.card, style: .continuous)
        )
        .contextMenu {
            Button {
                store.triggerAutomationNow(item.id)
            } label: {
                Label(lang.t("Run Now", "立即运行"), systemImage: "play")
            }
            Button {
                store.pauseAutomation(item.id)
            } label: {
                Label(lang.t("Pause", "暂停"), systemImage: "pause.circle")
            }
            Divider()
            Button(role: .destructive) {
                deletingAutomation = item
            } label: {
                Label(lang.t("Delete", "删除"), systemImage: "trash")
            }
        } preview: {
            CompactContextPreviewCard(
                title: TimedText([item.title], nil, lang),
                subtitle: compactScheduleSubtitle(for: item),
                systemImage: "clock.fill",
                accentSlot: .violet
            )
        }
        .accessibilityIdentifier("automation-card-\(item.id)")
    }

    private func liveAlwaysOnRow(_ item: AutomationItem) -> some View {
        Button {
            triggerOpenAutomationDetail(item.id)
        } label: {
            PocketIonListRow(
                leading: .badge(systemName: "bolt.fill", slot: item.needsReview ? .amber : .emerald),
                title: item.title,
                showsChevron: true
            )
            .subtitle(compactScheduleSubtitle(for: item))
        }
        .buttonStyle(.plain)
        .contentShape(
            .contextMenuPreview,
            RoundedRectangle(cornerRadius: PocketIonRadii.card, style: .continuous)
        )
        .contextMenu {
            Button {
                store.restartAutomation(item.id)
            } label: {
                Label(lang.t("Restart", "重启"), systemImage: "arrow.clockwise")
            }
            Button {
                store.pauseAutomation(item.id)
            } label: {
                Label(lang.t("Pause", "暂停"), systemImage: "pause.circle")
            }
            Divider()
            Button(role: .destructive) {
                deletingAutomation = item
            } label: {
                Label(lang.t("Delete", "删除"), systemImage: "trash")
            }
        } preview: {
            CompactContextPreviewCard(
                title: TimedText([item.title], nil, lang),
                subtitle: compactScheduleSubtitle(for: item),
                systemImage: "bolt.fill",
                accentSlot: item.needsReview ? .amber : .emerald
            )
        }
        .accessibilityIdentifier("automation-card-\(item.id)")
    }

    private func livePausedRow(_ item: AutomationItem) -> some View {
        HStack(spacing: 0) {
            Button {
                triggerOpenAutomationDetail(item.id)
            } label: {
                PocketIonListRow(
                    leading: .badge(systemName: "clock.fill", slot: .neutral),
                    title: item.title
                ) {
                    resumeButton(accessibilityIdentifier: "toggle-automation-\(item.id)") {
                        store.resumeAutomation(item.id)
                    }
                }
                .subtitle(compactScheduleSubtitle(for: item))
            }
            .buttonStyle(.plain)
        }
        .contentShape(
            .contextMenuPreview,
            RoundedRectangle(cornerRadius: PocketIonRadii.card, style: .continuous)
        )
        .contextMenu {
            Button {
                store.resumeAutomation(item.id)
            } label: {
                Label(lang.t("Resume", "恢复"), systemImage: "play.circle")
            }
            Divider()
            Button(role: .destructive) {
                deletingAutomation = item
            } label: {
                Label(lang.t("Delete", "删除"), systemImage: "trash")
            }
        } preview: {
            CompactContextPreviewCard(
                title: TimedText([item.title], nil, lang),
                subtitle: compactScheduleSubtitle(for: item),
                systemImage: "clock.fill",
                accentSlot: .neutral
            )
        }
        .accessibilityIdentifier("automation-card-\(item.id)")
    }

    // MARK: - 5. Live Cloud Trigger & Error Banners (Preserved in v2 DS Styling)

    private func automationErrorBanner(_ message: String, needsSignIn: Bool = false) -> some View {
        let authExpired = (isAuthExpired || needsSignIn) && store.activeHost.channel == .cloudRelay
        let slot: PocketIonAccentSlot = .coral
        return HStack(alignment: .top, spacing: PocketIonSpacing.s10) {
            Image(systemName: authExpired ? "person.crop.circle.badge.exclamationmark" : "exclamationmark.triangle.fill")
                .font(.system(size: PocketIonMetrics.IconSize.badge, weight: .semibold))
                .foregroundStyle(slot.glyphColor)
                .padding(.top, PocketIonSpacing.s2)

            VStack(alignment: .leading, spacing: PocketIonSpacing.s8) {
                Text(message)
                    .pocketIonFont(.footnote, maxPointSize: 16)
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .fixedSize(horizontal: false, vertical: true)

                if authExpired {
                    PocketIonCapsuleButton(
                        lang.t("Sign in to Google", "重新登录 Google"),
                        role: .prominent,
                        size: .compact
                    ) {
                        isShowingGoogleSignIn = true
                    }
                } else {
                    PocketIonCapsuleButton(
                        lang.t("Retry", "重试"),
                        role: .secondary,
                        size: .compact
                    ) {
                        Task { await store.refreshAutomations() }
                    }
                }
            }

            Spacer(minLength: PocketIonSpacing.s4)

            Button {
                store.dismissAutomationsError()
            } label: {
                Image(systemName: "xmark")
                    .font(.system(size: PocketIonMetrics.IconSize.inline - 1, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.inkMuted)
                    .frame(width: 28, height: 28)
            }
            .buttonStyle(.plain)
        }
        .padding(PocketIonSpacing.s12)
        .background(
            RoundedRectangle(cornerRadius: PocketIonRadii.card, style: .continuous)
                .fill(slot.softCarrierFill)
        )
        .overlay(
            RoundedRectangle(cornerRadius: PocketIonRadii.card, style: .continuous)
                .strokeBorder(slot.swatchColor.opacity(0.30), lineWidth: 1)
        )
    }

    private func localizedCloudTriggerNotice(_ raw: String) -> String {
        switch raw {
        case "Refreshed credentials for all automations.":
            return lang.t("Refreshed credentials for all automations.", "已刷新全部自动化任务的凭证。")
        case "Account connection was not completed.":
            return lang.t("Account connection was not completed.", "账号关联尚未完成。")
        case "Failed to refresh credentials":
            return lang.t("Failed to refresh credentials", "刷新凭证失败。")
        case "OAuth authorization URL is not available for remote automations.":
            return lang.t(
                "OAuth authorization URL is not available for remote automations.",
                "当前无法获取云端自动化授权链接，请稍后重试或在网页端完成关联。"
            )
        default:
            return raw
        }
    }

    private var cloudTriggerOAuthConsentBanner: some View {
        let pendingNames = store.cloudTriggerAuthState.pendingOptionNames(for: store.automations)
        let message: String = {
            if !pendingNames.isEmpty {
                let enNames = pendingNames.joined(separator: ", ")
                let zhNames = pendingNames.joined(separator: "、")
                return lang.t(
                    "Connect an account for \(enNames) so the agent can run automations while you're offline.",
                    "关联 \(zhNames) 账号，以便在你离线时运行云端自动化任务。"
                )
            }
            return lang.t(
                "Connect an account so the agent can run automations while you're offline.",
                "关联账号，以便在你离线时运行云端自动化任务。"
            )
        }()
        let isBusy = store.isAuthorizingCloudTriggers
        return HStack(alignment: .center, spacing: PocketIonSpacing.s10) {
            Image(systemName: "exclamationmark.triangle.fill")
                .font(.system(size: PocketIonMetrics.IconSize.badge, weight: .semibold))
                .foregroundStyle(PocketIonAccentSlot.amber.glyphColor)

            Text(message)
                .pocketIonFont(.footnote, maxPointSize: 16)
                .foregroundStyle(AntigravityTheme.inkReading)
                .fixedSize(horizontal: false, vertical: true)
                .frame(maxWidth: .infinity, alignment: .leading)

            PocketIonCapsuleButton(
                lang.t("Connect", "关联"),
                role: .secondary,
                size: .compact,
                isLoading: isBusy,
                accessibilityIdentifier: "btn-cloud-trigger-oauth-connect"
            ) {
                Task {
                    if let url = await store.beginCloudTriggerOAuthAuthorization() {
                        openURL(url)
                    }
                }
            }
            .disabled(isBusy)
            .accessibilityValue(isBusy ? lang.t("Refreshing…", "正在关联…") : "")
        }
        .padding(.horizontal, PocketIonSpacing.s12)
        .padding(.vertical, PocketIonSpacing.s10)
        .background(
            RoundedRectangle(cornerRadius: PocketIonRadii.card, style: .continuous)
                .fill(PocketIonAccentSlot.amber.softCarrierFill)
        )
        .overlay(
            RoundedRectangle(cornerRadius: PocketIonRadii.card, style: .continuous)
                .strokeBorder(PocketIonAccentSlot.amber.swatchColor.opacity(0.28), lineWidth: 1)
        )
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("banner-cloud-trigger-oauth-consent")
    }

    private func cloudTriggerCredentialExpiryBanner(status: TriggerCredentialExpiryStatus) -> some View {
        let isExpired = (status == .expired)
        let slot: PocketIonAccentSlot = isExpired ? .coral : .amber
        let message = isExpired
            ? lang.t("Credentials for one or more automations have expired.", "一个或多个云端自动化任务的凭证已过期。")
            : lang.t("Credentials for one or more automations expire in less than a week.", "一个或多个云端自动化任务的凭证将在一周内过期。")
        let isBusy = store.isRenewingTriggerCredentials
        return HStack(alignment: .center, spacing: PocketIonSpacing.s10) {
            Image(systemName: "exclamationmark.triangle.fill")
                .font(.system(size: PocketIonMetrics.IconSize.badge, weight: .semibold))
                .foregroundStyle(slot.glyphColor)

            Text(message)
                .pocketIonFont(.footnote, maxPointSize: 16)
                .foregroundStyle(AntigravityTheme.inkReading)
                .fixedSize(horizontal: false, vertical: true)
                .frame(maxWidth: .infinity, alignment: .leading)

            PocketIonCapsuleButton(
                lang.t("Refresh", "刷新凭证"),
                role: .secondary,
                size: .compact,
                isLoading: isBusy,
                accessibilityIdentifier: "btn-cloud-trigger-renew-credentials"
            ) {
                Task { await store.renewAllCloudTriggerCredentials() }
            }
            .disabled(isBusy)
            .accessibilityValue(isBusy ? lang.t("Refreshing…", "刷新中…") : "")
        }
        .padding(.horizontal, PocketIonSpacing.s12)
        .padding(.vertical, PocketIonSpacing.s10)
        .background(
            RoundedRectangle(cornerRadius: PocketIonRadii.card, style: .continuous)
                .fill(slot.softCarrierFill)
        )
        .overlay(
            RoundedRectangle(cornerRadius: PocketIonRadii.card, style: .continuous)
                .strokeBorder(slot.swatchColor.opacity(0.28), lineWidth: 1)
        )
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("banner-cloud-trigger-credential-expiry")
    }

    private func cloudTriggerAuthNoticeBanner(_ notice: String, isError: Bool) -> some View {
        let isSuccess = notice == "Refreshed credentials for all automations."
        let slot: PocketIonAccentSlot = isError ? .coral : (isSuccess ? .emerald : .amber)
        let icon = isError ? "exclamationmark.triangle.fill" : (isSuccess ? "checkmark.circle.fill" : "info.circle.fill")
        return dismissibleNotice(
            localizedCloudTriggerNotice(notice),
            systemImage: icon,
            slot: slot,
            accessibilityIdentifier: "banner-cloud-trigger-auth-notice",
            onDismiss: store.clearCloudTriggerAuthNotice
        )
    }

    /// A line in the list that the user can close.
    private func dismissibleNotice(
        _ text: String,
        systemImage: String,
        slot: PocketIonAccentSlot,
        accessibilityIdentifier: String,
        onDismiss: @escaping () -> Void
    ) -> some View {
        HStack(alignment: .center, spacing: PocketIonSpacing.s10) {
            Image(systemName: systemImage)
                .font(.system(size: PocketIonMetrics.IconSize.badge, weight: .semibold))
                .foregroundStyle(slot.glyphColor)

            Text(text)
                .pocketIonFont(.footnote, maxPointSize: 16)
                .foregroundStyle(AntigravityTheme.inkReading)
                .fixedSize(horizontal: false, vertical: true)
                .frame(maxWidth: .infinity, alignment: .leading)

            Button {
                onDismiss()
            } label: {
                Image(systemName: "xmark")
                    .font(.system(size: PocketIonMetrics.IconSize.inline - 1, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.inkMuted)
                    .frame(width: 28, height: 28)
            }
            .buttonStyle(.plain)
            .accessibilityLabel(lang.t("Dismiss", "关闭"))
        }
        .padding(.horizontal, PocketIonSpacing.s12)
        .padding(.vertical, PocketIonSpacing.s10)
        .background(
            RoundedRectangle(cornerRadius: PocketIonRadii.card, style: .continuous)
                .fill(slot.softCarrierFill)
        )
        .overlay(
            RoundedRectangle(cornerRadius: PocketIonRadii.card, style: .continuous)
                .strokeBorder(slot.swatchColor.opacity(0.28), lineWidth: 1)
        )
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier(accessibilityIdentifier)
    }

    private func createInlineAutomation() {
        let trimmed = quickPromptText.trimmingCharacters(in: .whitespacesAndNewlines)
        let title = trimmed.isEmpty ? "Weekday morning summary" : trimmed
        let projectLabel = store.selectedProject?.name.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        let subtitle = projectLabel.isEmpty
            ? "Weekdays at 09:00"
            : "Weekdays at 09:00 · \(projectLabel)"
        let newCard = ScheduledAutomationCardModel(
            id: "auto-\(scheduledAutomations.count + 1)",
            title: title,
            subtitle: subtitle,
            cardAccessibilityId: "automation-card-custom-\(scheduledAutomations.count + 1)"
        )
        scheduledAutomations.insert(newCard, at: 0)
        quickPromptText = ""
    }
}
