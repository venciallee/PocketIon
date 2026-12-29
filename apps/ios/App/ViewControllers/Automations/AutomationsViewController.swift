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
    /// Its id and its computer (`AntigravitySessionStore.automation(_:originInstanceUuid:)`).
    public var onOpenAutomationDetail: ((String, String?) -> Void)?

    public struct ScheduledAutomationCardModel: Identifiable {
        public let id: String
        public var title: String
        public let cron: String
        /// The project and the model, after the time.
        public let details: [String]
        public let cardAccessibilityId: String

        func subtitle(_ language: AppLanguage) -> String {
            ([AutomationScheduleCodec.humanReadableSchedule(from: cron, language: language)] + details)
                .joined(separator: " · ")
        }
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
            case .alwaysOn: return PocketIonWords.alwaysOn(lang)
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
    /// The grey rows have the room: automations that came in the meantime wait with them.
    @State private var isShowingBars = false
    @State private var sectionFilter: AutomationSectionFilter = .all
    @State private var deletingAutomation: AutomationItem? = nil
    /// The card whose Retry runs.
    @State private var retriedContent: PageContent? = nil

    @State private var scheduledAutomations: [ScheduledAutomationCardModel] = [
        ScheduledAutomationCardModel(
            id: "auto-nightly-audit",
            title: "Nightly dependency audit",
            cron: "0 2 * * *",
            details: ["ledger-svc", "Flash"],
            cardAccessibilityId: "automation-card-nightly"
        ),
        ScheduledAutomationCardModel(
            id: "auto-standup-summary",
            title: "Standup summary",
            cron: "30 9 * * 1-5",
            details: ["Flash"],
            cardAccessibilityId: "automation-card-standup"
        )
    ]

    public init(
        store: AntigravitySessionStore,
        onSelectTab: ((ShellTab) -> Void)? = nil,
        onOpenDisplayOptions: (() -> Void)? = nil,
        onOpenSidebar: (() -> Void)? = nil,
        onOpenAutomationDetail: ((String, String?) -> Void)? = nil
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
            return hostLabel(PocketIonWords.allComputers(lang), isOnline: !onlineHosts.isEmpty)
        }
        let isActiveHostOnline = store.isLocalHostOnline(
            instanceId: store.activeHost.instanceId,
            hostname: store.activeHost.hostname
        )
        if isActiveHostOnline { return hostLabel(store.activeHost.hostname, isOnline: true) }
        if let online = onlineHosts.first { return hostLabel(online.hostname, isOnline: true) }
        if store.isCloudOnlyConnected { return hostLabel(PocketIonWords.cloud(lang), isOnline: true) }
        return hostLabel(store.activeHost.hostname, isOnline: false)
    }

    /// An online computer is just its name; only a missing one gets a word and a colour.
    private func hostLabel(_ name: String, isOnline: Bool) -> (name: String, slot: PocketIonAccentSlot) {
        let shown = PocketIonComputerWords.label(name, lang)
        guard !isOnline else { return (shown, .emerald) }
        return ("\(shown) · \(PocketIonWords.offline(lang))", .amber)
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
            return PocketIonWords.cloud(lang)
        }
        return store.automationHostName(originInstanceUuid: origin).map { PocketIonComputerWords.label($0, lang) }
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
            .padding(.top, TopBarPolicy.contentTop())
            .padding(.bottom, PocketIonSpacing.s32)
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
            // An error stays until it is closed.
            guard store.cloudTriggerAuthNotice != nil, !store.cloudTriggerAuthNoticeIsError else { return }
            try? await Task.sleep(for: .milliseconds(PocketIonSpec.Toast.notice))
            guard !Task.isCancelled else { return }
            store.clearCloudTriggerAuthNotice()
        }
        .sheet(isPresented: $isShowingEditorSheet) {
            AutomationEditorSheetView(
                store: store,
                initialPromptSeed: quickPromptText,
                onDismiss: { isShowingEditorSheet = false }
            )
        }
        .googleSignInSheet(isPresented: $isShowingGoogleSignIn, store: store)
        .pocketIonAlert(
            $deletingAutomation,
            language: lang,
            words: { .deleteAutomation(name: $0.title, language: lang) },
            onConfirm: { store.deleteAutomation($0) }
        )
    }

    // MARK: - 1. Page Bar (UE v2-ds-pages: sidebar, title, plus)

    private func triggerOpenAutomationDetail(_ item: AutomationItem) {
        triggerOpenAutomationDetail(item.id, originInstanceUuid: item.originInstanceUuid ?? "")
    }

    private func triggerOpenAutomationDetail(_ id: String, originInstanceUuid: String?) {
        if let onOpenAutomationDetail {
            onOpenAutomationDetail(id, originInstanceUuid)
        } else {
            store.openAutomationDetail(id, originInstanceUuid: originInstanceUuid)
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
                iconSize: PocketIonMetrics.GlassControl.iconGlyphSize,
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
                iconSize: PocketIonMetrics.GlassControl.iconGlyphSize,
                accessibilityLabel: PocketIonWords.newAutomation(lang),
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
        if store.selectedHostScope != scope { AntigravityHaptics.changed() }
        store.scheduleHostScopeSwitchFromMenu(scope, entryPoint: .automationsPicker)
    }

    private var hostScopeSwitcherMenu: some View {
        Menu {
            Button {
                selectHostScopeDeferred(.allHosts)
            } label: {
                if store.selectedHostScope == .allHosts {
                    Label(PocketIonWords.allComputers(lang), systemImage: "checkmark")
                } else {
                    Text(PocketIonWords.allComputers(lang))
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
                let name = PocketIonComputerWords.label(host.hostname, lang)
                let statusSuffix = isOnline ? "" : lang.t(" (\(PocketIonWords.offline(lang)))", "（\(PocketIonWords.offline(lang))）")
                Button {
                    selectHostScopeDeferred(.localHost(id: host.instanceId, name: host.hostname))
                } label: {
                    if isSelected {
                        Label(name + statusSuffix, systemImage: "checkmark")
                    } else {
                        Text(name + statusSuffix)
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
                Text(lang.t("Create with a prompt", "用提示词创建"))
                    .pocketIonFont(.footnote, maxPointSize: PocketIonRowText.subtitle)
                    .foregroundStyle(AntigravityTheme.inkSecondary)

                HStack(spacing: PocketIonSpacing.s8) {
                    TextField(
                        lang.t("Every weekday at 9, summarize…", "每个工作日 9 点汇总变更…"),
                        text: $quickPromptText,
                        prompt: Text(lang.t("Every weekday at 9, summarize…", "每个工作日 9 点汇总变更…"))
                            .foregroundStyle(AntigravityTheme.inkMuted)
                    )
                    .pocketIonFont(.callout, maxPointSize: PocketIonRowText.title)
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
                            triggerOpenAutomationDetail(item.id, originInstanceUuid: nil)
                        } label: {
                            PocketIonListRow(
                                leading: .badge(systemName: "clock.fill", slot: .violet),
                                title: item.title,
                                subtitle: item.subtitle(lang),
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
                        subtitle: "\(AutomationScheduleCodec.humanReadableSchedule(from: "0 8 * * 1-5", language: lang)) · web-console"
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
        PocketIonCapsuleButton(
            lang.t("Resume", "恢复"),
            role: .secondary,
            size: .compact,
            accessibilityIdentifier: accessibilityIdentifier,
            action: action
        )
    }

    // MARK: - 4. Live Backend Automations View (Board 118 + Shipped Cloud / Always-On Parity)

    @ViewBuilder
    private var liveAutomationsBody: some View {
        let content = pageContent
        // The card below says why the list is not here. The same thing twice on a page reads like two problems.
        let hasFailureCard = content == .refused || content == .offline || content == .failed
        let isAboutAnAction = store.automationsErrorAutomationId != nil
        if let err = store.automationsErrorText, !err.isEmpty, isAboutAnAction || !hasFailureCard {
            automationErrorBanner(err)
        } else if showsUnavailableHostsNotice, !hasFailureCard {
            automationErrorBanner(
                unavailableHostsMessage,
                needsSignIn: !store.signInRequiredAutomationHostNames.isEmpty
            )
        }

        if let issue = store.automationSetupIssue {
            PocketIonStatusBanner(
                title: issue.message(in: lang, computer: setupIssueComputerName(issue)),
                tone: .warning,
                language: lang,
                accessibilityIdentifier: "banner-automation-setup-issue",
                onDismiss: store.dismissAutomationSetupIssue
            )
        }

        if let notice = store.cloudTriggerAuthNotice, !notice.isEmpty {
            PocketIonStatusBanner(
                title: localizedCloudTriggerNotice(notice),
                tone: store.cloudTriggerAuthNoticeIsError ? .error : .warning,
                language: lang,
                accessibilityIdentifier: "banner-cloud-trigger-auth-notice",
                onDismiss: store.clearCloudTriggerAuthNotice
            )
        }

        if store.cloudTriggerAuthState.needsOAuthConsent(for: store.automations) {
            cloudTriggerOAuthConsentBanner
        } else {
            let expiry = CloudTriggerAuthState.credentialExpiryStatus(for: store.automations)
            if expiry != .none {
                cloudTriggerCredentialExpiryBanner(status: expiry)
            }
        }

        if store.automations.isEmpty || isShowingBars {
            if !store.hasPairedBackend && !store.isLiveBackendConnected {
                PocketIonStateCard(
                    systemImage: "desktopcomputer",
                    slot: .neutral,
                    title: PocketIonWords.noneYet(lang.t("computer", "电脑"), lang),
                    message: lang.t(
                        "Connect one to see and start automations.",
                        "连接电脑后即可查看和启动自动化。"
                    ),
                    actionTitle: lang.t("Open settings", "打开设置")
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
                    says: PocketIonComputerWords.connectingTo(computers([]), lang),
                    wayOut: (PocketIonWords.retry(lang), retryLoad),
                    isShowing: $isShowingBars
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

    /// Empty when the list doesn't say where it runs.
    private func setupIssueComputerName(_ issue: AutomationSetupIssue) -> String {
        store.automations.first { $0.id == issue.automationId }.map(store.automationComputerName) ?? ""
    }

    private var showsUnavailableHostsNotice: Bool {
        let hasUnreadHosts = !store.unavailableAutomationHostNames.isEmpty
            || !store.signInRequiredAutomationHostNames.isEmpty
        return hasUnreadHosts && !store.isUnavailableAutomationsNoticeDismissed
    }

    private var unavailableHostsMessage: String {
        let signInNames = store.signInRequiredAutomationHostNames
        if !signInNames.isEmpty {
            return sentence(
                lang.t(
                    "Sign in to Google again to load automations on {name}.",
                    "请重新登录 Google，以加载 {name} 上的自动化。"
                ),
                about: signInNames
            )
        }
        return sentence(
            lang.t(
                "Couldn’t refresh automations on {name}. Showing the last known list.",
                "无法刷新 {name} 上的自动化，当前显示上次的结果。"
            ),
            about: store.unavailableAutomationHostNames
        )
    }

    /// All these computers in one sentence. Empty when none has a name.
    private func joined(_ computers: [String]) -> String {
        let known = computers.compactMap(PocketIonComputerWords.name)
        let others = known.isEmpty || known.count == computers.count ? [] : [lang.t("another computer", "另一台电脑")]
        return (known + others).joined(separator: lang.t(", ", "、"))
    }

    private func sentence(_ sentence: String, about computers: [String]) -> String {
        PocketIonComputerWords.fill(sentence, joined(computers), lang)
    }

    private var pageContent: PageContent {
        // A computer the app has no way to can't say that it is offline.
        let hasNoWay = !store.hasLoadedAutomations && !store.isLiveBackendConnected && !store.isConnectingNow
        return PageContent.of(
            hasContent: !store.automations.isEmpty,
            answered: store.hasCompleteAutomationList,
            offline: !store.offlineAutomationHostNames.isEmpty || hasNoWay,
            failure: loadFailure
        ).orStays(retriedContent)
    }

    private var loadFailure: SheetListFailure? {
        if !store.signInRequiredAutomationHostNames.isEmpty || store.isAutomationsAuthExpired {
            return SheetListFailure(kind: .signIn, isHostRefusal: store.activeHost.channel != .cloudRelay)
        }
        if let failure = store.automationsLoadFailure { return failure }
        let hasSilentHost = store.didLastAutomationsReadFail || !store.unavailableAutomationHostNames.isEmpty
        return hasSilentHost ? SheetListFailure(kind: .noAnswer) : nil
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

    /// Without names it is the one computer the page is about. Empty when that has none, or when there is more than one.
    private func computers(_ names: [String]) -> String {
        guard names.isEmpty else { return joined(names) }
        if case .localHost(let id, let name) = store.selectedHostScope {
            return store.resolvedHostName(forInstanceUuid: id, fallback: name)
        }
        return store.pairedLocalHosts.count > 1 ? "" : store.activeHost.hostname
    }

    /// No automations to show: why, or what comes here.
    @ViewBuilder
    private func stateCard(_ content: PageContent) -> some View {
        switch content {
        case .offline where store.offlineAutomationHostNames.count > 1:
            PocketIonStateCard(
                systemImage: "wifi.slash",
                slot: .neutral,
                title: PocketIonWords.couldnt(whatLoads, lang),
                message: joined(store.offlineAutomationHostNames).isEmpty
                    ? lang.t("Your computers are offline.", "你的电脑都已离线。")
                    : sentence(lang.t("{name} are offline.", "{name} 已离线。"), about: store.offlineAutomationHostNames),
                actionTitle: PocketIonWords.retry(lang),
                isWorking: retriedContent != nil,
                onAction: retryLoad
            )
            .accessibilityIdentifier("automations-hosts-offline")
        case .refused, .offline, .failed:
            let isSignIn = loadFailure?.kind == .signIn
            let names = if content == .offline {
                store.offlineAutomationHostNames
            } else {
                isSignIn ? store.signInRequiredAutomationHostNames : store.unavailableAutomationHostNames
            }
            LoadFailedCard(
                store: store,
                content: content,
                computer: computers(names),
                what: whatLoads,
                failure: loadFailure,
                isWorking: retriedContent != nil,
                onRetry: retryLoad
            )
            .accessibilityIdentifier(
                content == .offline
                    ? "automations-hosts-offline"
                    : isSignIn ? "automations-refused-card" : "automations-not-loaded"
            )
        case .empty:
            PocketIonStateCard(
                systemImage: "clock.fill",
                slot: .violet,
                title: PocketIonWords.noneYet(lang.t("automations", "自动化"), lang),
                message: lang.t("Say what should run, and when.", "说说要做什么、什么时候做。"),
                actionTitle: PocketIonWords.newAutomation(lang),
                actionIdentifier: "btn-empty-new-automation"
            ) {
                isShowingEditorSheet = true
            }
        case .content, .noMatches, .bars:
            EmptyView()
        }
    }

    private var whatLoads: String { lang.t("load automations", "加载自动化") }

    private func compactScheduleSubtitle(for item: AutomationItem) -> TimedText {
        if item.needsReview, item.section != .scheduled, !item.lastRunText.isEmpty {
            return TimedText([item.localizedLastRunText(for: lang)], item.lastRunAt, lang)
        }
        return TimedText([scheduleSubtitle(for: item)], nil, lang)
    }

    private func scheduleSubtitle(for item: AutomationItem) -> String {
        let base: String = {
            let summary = item.rowText(for: lang)
            if !summary.isEmpty { return summary }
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
            triggerOpenAutomationDetail(item)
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
                store.triggerAutomationNow(item)
            } label: {
                Label(PocketIonWords.runNow(lang), systemImage: "play")
            }
            Button {
                store.pauseAutomation(item)
            } label: {
                Label(lang.t("Pause", "暂停"), systemImage: "pause.circle")
            }
            Divider()
            Button(role: .destructive) {
                deletingAutomation = item
            } label: {
                Label(PocketIonWords.delete(lang), systemImage: "trash")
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
            triggerOpenAutomationDetail(item)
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
                store.restartAutomation(item)
            } label: {
                Label(lang.t("Restart", "重启"), systemImage: "arrow.clockwise")
            }
            Button {
                store.pauseAutomation(item)
            } label: {
                Label(lang.t("Pause", "暂停"), systemImage: "pause.circle")
            }
            Divider()
            Button(role: .destructive) {
                deletingAutomation = item
            } label: {
                Label(PocketIonWords.delete(lang), systemImage: "trash")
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
                triggerOpenAutomationDetail(item)
            } label: {
                PocketIonListRow(
                    leading: .badge(systemName: "clock.fill", slot: .neutral),
                    title: item.title
                ) {
                    resumeButton(accessibilityIdentifier: "toggle-automation-\(item.id)") {
                        store.resumeAutomation(item)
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
                store.resumeAutomation(item)
            } label: {
                Label(lang.t("Resume", "恢复"), systemImage: "play.circle")
            }
            Divider()
            Button(role: .destructive) {
                deletingAutomation = item
            } label: {
                Label(PocketIonWords.delete(lang), systemImage: "trash")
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

    // MARK: - 5. Banners

    private func automationErrorBanner(_ message: String, needsSignIn: Bool = false) -> some View {
        let authExpired = (isAuthExpired || needsSignIn) && store.activeHost.channel == .cloudRelay
        return PocketIonStatusBanner(
            title: message,
            tone: .error,
            language: lang,
            accessibilityIdentifier: "automations-error-banner",
            actionTitle: authExpired ? lang.t("Sign in", "重新登录") : PocketIonWords.retry(lang),
            actionIdentifier: authExpired ? "btn-automations-sign-in" : "btn-retry-automations",
            isActionWorking: !authExpired && store.isLoadingAutomations,
            onAction: {
                if authExpired {
                    isShowingGoogleSignIn = true
                } else {
                    Task { await store.refreshAutomations() }
                }
            },
            onDismiss: store.dismissAutomationsError
        )
    }

    private func localizedCloudTriggerNotice(_ raw: String) -> String {
        switch raw {
        case "Account connection was not completed.":
            return lang.t("Account connection was not completed.", "账号关联尚未完成。")
        case "Failed to refresh credentials":
            return PocketIonWords.couldnt(lang.t("refresh credentials", "刷新凭证"), lang)
        case "OAuth authorization URL is not available for remote automations.":
            return lang.t(
                "Couldn’t open the sign-in page for Cloud automations. Retry later.",
                "无法打开云端自动化的授权页面。请稍后重试，或在网页端完成关联。"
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
                    "Connect an account for \(enNames) so the agent can run automations while you’re offline.",
                    "关联 \(zhNames) 账号，以便在你离线时运行云端自动化。"
                )
            }
            return lang.t(
                "Connect an account so the agent can run automations while you’re offline.",
                "关联账号，以便在你离线时运行云端自动化。"
            )
        }()
        return PocketIonStatusBanner(
            title: message,
            tone: .info,
            language: lang,
            accessibilityIdentifier: "banner-cloud-trigger-oauth-consent",
            actionTitle: lang.t("Connect", "关联"),
            actionIdentifier: "btn-cloud-trigger-oauth-connect",
            isActionWorking: store.isAuthorizingCloudTriggers,
            onAction: {
                Task {
                    if let url = await store.beginCloudTriggerOAuthAuthorization() {
                        openURL(url)
                    }
                }
            }
        )
    }

    private func cloudTriggerCredentialExpiryBanner(status: TriggerCredentialExpiryStatus) -> some View {
        let isExpired = status == .expired
        return PocketIonStatusBanner(
            title: isExpired
                ? lang.t("Credentials for one or more automations have expired.", "一个或多个云端自动化的凭证已过期。")
                : lang.t("Credentials for one or more automations expire in less than a week.", "一个或多个云端自动化的凭证将在一周内过期。"),
            tone: isExpired ? .error : .warning,
            language: lang,
            accessibilityIdentifier: "banner-cloud-trigger-credential-expiry",
            actionTitle: lang.t("Refresh", "刷新凭证"),
            actionIdentifier: "btn-cloud-trigger-renew-credentials",
            isActionWorking: store.isRenewingTriggerCredentials,
            onAction: { Task { await store.renewAllCloudTriggerCredentials() } }
        )
    }

    private func createInlineAutomation() {
        let trimmed = quickPromptText.trimmingCharacters(in: .whitespacesAndNewlines)
        let title = trimmed.isEmpty ? "Weekday morning summary" : trimmed
        let projectLabel = store.selectedProject?.name.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        let newCard = ScheduledAutomationCardModel(
            id: "auto-\(scheduledAutomations.count + 1)",
            title: title,
            cron: "0 9 * * 1-5",
            details: projectLabel.isEmpty ? [] : [projectLabel],
            cardAccessibilityId: "automation-card-custom-\(scheduledAutomations.count + 1)"
        )
        scheduledAutomations.insert(newCard, at: 0)
        quickPromptText = ""
    }
}
