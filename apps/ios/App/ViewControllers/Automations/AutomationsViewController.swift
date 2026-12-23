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
        public var nextRunText: String
        public var lastRunText: String
        public var needsReview: Bool
        public let cardAccessibilityId: String
        public let playAccessibilityId: String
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
    @State private var editingAutomation: AutomationItem? = nil
    @State private var sectionFilter: AutomationSectionFilter = .all
    @State private var deletingAutomation: AutomationItem? = nil
    @State private var isPullRefreshing: Bool = false

    @State private var scheduledAutomations: [ScheduledAutomationCardModel] = [
        ScheduledAutomationCardModel(
            id: "auto-nightly-audit",
            title: "Nightly dependency audit",
            subtitle: "Daily at 2:00 AM · next tonight",
            nextRunText: "Tonight, 02:00",
            lastRunText: "Succeeded · 22h ago",
            needsReview: false,
            cardAccessibilityId: "automation-card-nightly",
            playAccessibilityId: "btn-run-nightly"
        ),
        ScheduledAutomationCardModel(
            id: "auto-weekly-flaky",
            title: "Weekly flaky-test report",
            subtitle: "Mondays at 9:00 AM",
            nextRunText: "Mon, 09:00",
            lastRunText: "Needs review · 2d",
            needsReview: true,
            cardAccessibilityId: "automation-card-flaky",
            playAccessibilityId: "btn-run-flaky"
        ),
        ScheduledAutomationCardModel(
            id: "auto-standup-summary",
            title: "Standup summary",
            subtitle: "Weekdays at 9:30 AM · web-console",
            nextRunText: "Tomorrow, 09:30",
            lastRunText: "Succeeded · 6h ago",
            needsReview: false,
            cardAccessibilityId: "automation-card-standup",
            playAccessibilityId: "btn-run-standup"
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

    private var visibleFilterOptions: [AutomationSectionFilter] {
        let hasAlwaysOn = isLiveMode ? !store.alwaysOnAutomations.isEmpty : true
        return hasAlwaysOn
            ? [.all, .scheduled, .alwaysOn, .paused]
            : [.all, .scheduled, .paused]
    }

    private var runningHostLabel: (text: String, isOffline: Bool) {
        guard isLiveMode else {
            return (lang.t("Running on MacBook Pro", "运行主机：MacBook Pro"), false)
        }
        let pairedHosts = store.pairedLocalHosts
        let onlineLocalCount = pairedHosts.filter {
            store.isLocalHostOnline(instanceId: $0.instanceId, hostname: $0.hostname)
        }.count
        switch store.selectedHostScope {
        case .localHost(let scopeId, let scopeName):
            let displayName = scopeName.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
                ? (store.activeHost.hostname.isEmpty ? lang.t("Host", "主机") : store.activeHost.hostname)
                : scopeName
            let isOnline = store.isLocalHostOnline(instanceId: scopeId, hostname: displayName)
            if isOnline {
                return (lang.t("Running on \(displayName)", "运行主机：\(displayName)"), false)
            }
            return (lang.t("\(displayName) offline", "\(displayName) 已离线"), true)
        case .allHosts:
            if pairedHosts.count > 1 {
                if onlineLocalCount > 0 {
                    return (
                        lang.t("All hosts · \(onlineLocalCount) online", "全部主机 · \(onlineLocalCount) 台在线"),
                        false
                    )
                }
                if store.isCloudOnlyConnected {
                    return (lang.t("Running on Cloud", "运行主机：云端"), false)
                }
                return (lang.t("All hosts offline", "全部主机已离线"), true)
            }
        case .antigravityCloud:
            if onlineLocalCount > 0 && pairedHosts.count > 1 {
                return (
                    lang.t("All hosts · \(onlineLocalCount) online", "全部主机 · \(onlineLocalCount) 台在线"),
                    false
                )
            }
            if store.isCloudOnline || store.isCloudOnlyConnected {
                return (lang.t("Running on Cloud", "运行主机：云端"), false)
            }
        }
        let activeHostOnline = store.isLocalHostOnline(
            instanceId: store.activeHost.instanceId,
            hostname: store.activeHost.hostname
        )
        let fallbackOnlineHost = activeHostOnline
            ? nil
            : pairedHosts.first(where: {
                store.isLocalHostOnline(instanceId: $0.instanceId, hostname: $0.hostname)
            })
        if let onlineName = activeHostOnline ? store.activeHost.hostname : fallbackOnlineHost?.hostname,
           !onlineName.isEmpty {
            return (lang.t("Running on \(onlineName)", "运行主机：\(onlineName)"), false)
        }
        if store.isCloudOnlyConnected {
            return (lang.t("Running on Cloud", "运行主机：云端"), false)
        }
        let host = store.activeHost.hostname.isEmpty ? lang.t("Host", "主机") : store.activeHost.hostname
        return (lang.t("\(host) offline", "\(host) 已离线"), true)
    }

    private var showsHostScopeSwitcher: Bool {
        isLiveMode && store.pairedLocalHosts.count > 1
    }

    private var activeHostScopeChipLabel: String {
        switch store.selectedHostScope {
        case .allHosts:
            return lang.t("All hosts", "全部主机")
        case .antigravityCloud:
            return lang.t("Cloud", "云端")
        case .localHost(_, let name):
            let trimmed = name.trimmingCharacters(in: .whitespacesAndNewlines)
            return trimmed.isEmpty ? lang.t("Host", "主机") : trimmed
        }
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
        if let inst = store.availableRelayInstances.first(where: { $0.uuid == origin }), !inst.name.isEmpty {
            return inst.name
        }
        if let host = store.pairedLocalHosts.first(where: { $0.instanceId == origin }), !host.hostname.isEmpty {
            return host.hostname
        }
        if store.activeHost.instanceId == origin, !store.activeHost.hostname.isEmpty {
            return store.activeHost.hostname
        }
        return nil
    }

    public var body: some View {
        ScrollView(.vertical, showsIndicators: false) {
            VStack(alignment: .leading, spacing: PocketIonSpacing.s14) {
                Text(lang.t("Automations", "自动化"))
                    .pocketIonFont(.title1, maxPointSize: 34)
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .padding(.horizontal, PocketIonSpacing.s4)
                    .accessibilityAddTraits(.isHeader)

                if isLiveMode {
                    liveAutomationsBody
                } else {
                    filterPillsStrip
                    createWithPromptCard
                    verificationScheduledSection
                    verificationAlwaysOnSection
                    verificationPausedSection
                }
            }
            .padding(.horizontal, PocketIonSpacing.s16)
            .padding(.top, PocketIonSpacing.s4)
            .padding(.bottom, PocketIonSpacing.s28)
            .antigravityPullToRefreshStyle()
        }
        .scrollBounceBehavior(.always, axes: .vertical)
        .antigravitySoftTopScrollEdge()
        .safeAreaInset(edge: .top, spacing: 0) {
            topFloatingToolbar
        }
        .antigravityRefreshable {
            isPullRefreshing = true
            defer { isPullRefreshing = false }
            await store.refreshAutomationsFromPull()
        }
        .background(AntigravityTheme.canvasObsidian.ignoresSafeArea())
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
                editingItem: editingAutomation,
                initialPromptSeed: quickPromptText,
                onRequestSignIn: {
                    isShowingEditorSheet = false
                    isShowingGoogleSignIn = true
                },
                onDismiss: {
                    isShowingEditorSheet = false
                    editingAutomation = nil
                }
            )
            .pocketIonModalSheetPresentation(preset: .largeOnly)
        }
        .sheet(isPresented: $isShowingGoogleSignIn) {
            let targetURL = store.lastScannedRelayURL.isEmpty
                ? store.activeHost.endpointURL.absoluteString
                : store.lastScannedRelayURL
            CloudRelaySignInSheet(
                targetRelayURLString: targetURL.isEmpty ? SAPISIDHashGenerator.defaultOrigin : targetURL,
                clearExistingSession: true,
                onAuthenticated: { cookieHeader, finalURL, detectedAuthUser, detectedRelayApiKey in
                    let effectiveURL = RemoteHostInstance.resolveEffectiveRelayTarget(
                        scannedInput: targetURL,
                        webViewFinalURL: finalURL
                    )
                    store.beginCloudRelayReauthReconnect(targetRelayURLString: effectiveURL)
                    isShowingGoogleSignIn = false
                    Task {
                        let ok = await store.connectCloudRelay(
                            relayURLString: effectiveURL,
                            sessionCookie: cookieHeader,
                            authUser: detectedAuthUser,
                            relayApiKey: detectedRelayApiKey,
                            ignoreCachedRelayApiKey: (detectedRelayApiKey?.isEmpty == false)
                        )
                        if ok {
                            await store.refreshAutomations()
                        }
                    }
                },
                onDismiss: {
                    isShowingGoogleSignIn = false
                }
            )
        }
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

    // MARK: - 1. Floating Glass Top Bar (Board 118: Sidebar Left + Plus Right)

    private func triggerOpenAutomationDetail(_ id: String) {
        AntigravityHaptics.selection()
        if let onOpenAutomationDetail {
            onOpenAutomationDetail(id)
        } else {
            store.openAutomationDetail(id)
        }
    }

    private var topFloatingToolbar: some View {
        AntigravityGlassEffectGroup(spacing: PocketIonSpacing.s8) {
            HStack(spacing: PocketIonSpacing.s8) {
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

                Spacer(minLength: PocketIonSpacing.s8)

                AntigravityGlassIconButton(
                    systemImage: "plus",
                    diameter: PocketIonMetrics.GlassControl.iconButtonSize,
                    iconSize: PocketIonMetrics.IconSize.toolbar - 1,
                    accessibilityLabel: lang.t("New Automation", "新建自动化"),
                    accessibilityIdentifier: "btn-automations-new"
                ) {
                    editingAutomation = nil
                    isShowingEditorSheet = true
                }
            }
        }
        .padding(.horizontal, PocketIonSpacing.s12)
        .padding(.top, PocketIonSpacing.s6)
        .padding(.bottom, PocketIonSpacing.s6)
    }

    // MARK: - 2. Inline Filter Pills & Create with Prompt Card

    private var filterPillsStrip: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: PocketIonSpacing.s8) {
                ForEach(visibleFilterOptions) { option in
                    PocketIonFilterPill(
                        option.localizedTitle(for: lang),
                        isSelected: sectionFilter == option,
                        accessibilityIdentifier: "filter-automation-\(option.rawValue.lowercased().replacingOccurrences(of: " ", with: "-"))"
                    ) {
                        withAnimation(AntigravityMotion.selectionPill(reduceMotion: reduceMotion)) {
                            sectionFilter = option
                        }
                    }
                }

                if showsHostScopeSwitcher {
                    hostScopeSwitcherMenu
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
            HStack(spacing: PocketIonSpacing.s4) {
                Image(systemName: "desktopcomputer")
                    .font(.system(size: 12, weight: .semibold))
                Text(activeHostScopeChipLabel)
                    .pocketIonFont(.footnote, maxPointSize: 15)
                    .lineLimit(1)
                Image(systemName: "chevron.down")
                    .font(.system(size: 10, weight: .semibold))
            }
            .foregroundStyle(
                store.selectedHostScope == .allHosts
                    ? AntigravityTheme.inkSecondary
                    : AntigravityTheme.inkReading
            )
            .padding(.horizontal, PocketIonSpacing.s12)
            .padding(.vertical, PocketIonSpacing.s6)
            .background(
                Capsule(style: .continuous)
                    .fill(AntigravityTheme.surfaceElevated)
            )
            .overlay(
                Capsule(style: .continuous)
                    .strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1)
            )
        }
        .accessibilityIdentifier("automations-host-scope-picker")
    }

    private var createWithPromptCard: some View {
        let trimmed = quickPromptText.trimmingCharacters(in: .whitespacesAndNewlines)
        return PocketIonGroupedCard {
            VStack(alignment: .leading, spacing: PocketIonSpacing.s4) {
                Text(lang.t("Create with Prompt", "用提示词创建"))
                    .pocketIonFont(.caption1, maxPointSize: 15)
                    .foregroundStyle(AntigravityTheme.inkSecondary)

                HStack(spacing: PocketIonSpacing.s8) {
                    TextField(
                        lang.t("Every weekday at 9, summarize…", "每个工作日 9 点汇总变更…"),
                        text: $quickPromptText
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

                    if !trimmed.isEmpty || !isLiveMode {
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
            .padding(.horizontal, PocketIonSpacing.s14)
            .padding(.vertical, PocketIonSpacing.s10)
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
        if (sectionFilter == .all || sectionFilter == .scheduled) && !scheduledAutomations.isEmpty {
            VStack(alignment: .leading, spacing: PocketIonSpacing.s10) {
                PocketIonSectionEyebrow(lang.t("Scheduled · \(scheduledAutomations.count)", "定时运行 · \(scheduledAutomations.count)")) {
                    Text(runningHostLabel.text)
                        .pocketIonFont(.footnote, maxPointSize: 15)
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .lineLimit(1)
                }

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
    private var verificationAlwaysOnSection: some View {
        if sectionFilter == .alwaysOn {
            VStack(alignment: .leading, spacing: PocketIonSpacing.s10) {
                PocketIonSectionEyebrow(lang.t("Always on · 1", "常驻运行 · 1"))

                PocketIonGroupedCard {
                    Button {
                        triggerOpenAutomationDetail("auto-triage-pr")
                    } label: {
                        PocketIonListRow(
                            leading: .badge(systemName: "bolt.fill", slot: .emerald),
                            title: "Triage new pull requests",
                            subtitle: "On PR opened · web-console",
                            showsChevron: true
                        )
                    }
                    .buttonStyle(.plain)
                    .accessibilityIdentifier("automation-card-always-on")
                }
            }
        }
    }

    @ViewBuilder
    private var verificationPausedSection: some View {
        if (sectionFilter == .all || sectionFilter == .paused) && !isPausedResumed {
            VStack(alignment: .leading, spacing: PocketIonSpacing.s10) {
                PocketIonSectionEyebrow(lang.t("Paused · 1", "已暂停 · 1"))

                PocketIonGroupedCard {
                    PocketIonListRow(
                        leading: .badge(systemName: "clock.fill", slot: .neutral),
                        title: "Bundle size watch",
                        subtitle: "Weekdays at 8:00 AM · web-console"
                    ) {
                        PocketIonCapsuleButton(
                            lang.t("Resume", "恢复"),
                            role: .secondary,
                            size: .compact,
                            accessibilityIdentifier: "btn-resume-paused"
                        ) {
                            withAnimation(AntigravityMotion.disclosure(reduceMotion: reduceMotion)) {
                                isPausedResumed = true
                            }
                        }
                    }
                }
            }
        }
    }

    // MARK: - 4. Live Backend Automations View (Board 118 + Shipped Cloud / Always-On Parity)

    @ViewBuilder
    private var liveAutomationsBody: some View {
        if let err = store.automationsErrorText, !err.isEmpty {
            automationErrorBanner(err)
        } else if showsUnavailableHostsNotice {
            automationErrorBanner(
                unavailableHostsMessage,
                needsSignIn: !store.signInRequiredAutomationHostNames.isEmpty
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
                    systemImage: "bolt.slash.fill",
                    slot: .amber,
                    title: lang.t("Pair a Host to Use Automations", "配对主机以使用自动化"),
                    message: lang.t(
                        "Connect to Antigravity Desktop in Settings to view, create, and trigger scheduled Automations.",
                        "请在“设置”中连接 Antigravity 桌面端，以查看、创建和触发定时自动化任务。"
                    ),
                    actionTitle: lang.t("Open Settings", "打开设置"),
                    actionRole: .prominent
                ) {
                    onSelectTab?(.settings)
                }
            } else {
                if showsHostScopeSwitcher {
                    HStack {
                        hostScopeSwitcherMenu
                        Spacer(minLength: 0)
                    }
                }
                createWithPromptCard

                if store.isLoadingAutomations && !isPullRefreshing {
                    syncingIndicatorRow
                } else if store.hasCompleteAutomationList {
                    emptyAutomationsCard
                } else if !store.hasLoadedAutomations {
                    if (store.automationsErrorText ?? "").isEmpty { notLoadedRow }
                } else if !store.offlineAutomationHostNames.isEmpty {
                    offlineHostsRow
                }
            }
        } else {
            filterPillsStrip
            createWithPromptCard

            if store.isLoadingAutomations && !isPullRefreshing {
                syncingIndicatorRow
            }

            let showScheduled = (sectionFilter == .all || sectionFilter == .scheduled) && !store.scheduledAutomations.isEmpty
            let showAlwaysOn = (sectionFilter == .all || sectionFilter == .alwaysOn) && !store.alwaysOnAutomations.isEmpty
            let showPaused = (sectionFilter == .all || sectionFilter == .paused) && !store.pausedAutomations.isEmpty

            if !showScheduled && !showAlwaysOn && !showPaused {
                PocketIonGroupedCard {
                    PocketIonListRow(
                        title: lang.t("No \(sectionFilter.rawValue.lowercased()) automations.", "暂无\(sectionFilter.localizedTitle(for: lang))自动化任务。")
                    ) {
                        PocketIonCapsuleButton(
                            lang.t("Show All", "显示全部"),
                            role: .secondary,
                            size: .compact
                        ) {
                            sectionFilter = .all
                        }
                    }
                }
            }

            if showScheduled {
                let hostMeta = runningHostLabel
                VStack(alignment: .leading, spacing: PocketIonSpacing.s10) {
                    PocketIonSectionEyebrow(lang.t("Scheduled · \(store.scheduledAutomations.count)", "定时运行 · \(store.scheduledAutomations.count)")) {
                        Text(hostMeta.text)
                            .pocketIonFont(.footnote, maxPointSize: 15)
                            .foregroundStyle(hostMeta.isOffline ? PocketIonAccentSlot.amber.textColor : AntigravityTheme.inkSecondary)
                            .lineLimit(1)
                    }

                    PocketIonGroupedCard {
                        ForEach(Array(store.scheduledAutomations.enumerated()), id: \.element.id) { idx, item in
                            liveScheduledRow(item)
                            if idx < store.scheduledAutomations.count - 1 {
                                PocketIonInsetDivider()
                            }
                        }
                    }
                }
            }

            if showAlwaysOn {
                VStack(alignment: .leading, spacing: PocketIonSpacing.s10) {
                    PocketIonSectionEyebrow(lang.t("Always on · \(store.alwaysOnAutomations.count)", "常驻运行 · \(store.alwaysOnAutomations.count)"))

                    PocketIonGroupedCard {
                        ForEach(Array(store.alwaysOnAutomations.enumerated()), id: \.element.id) { idx, item in
                            liveAlwaysOnRow(item)
                            if idx < store.alwaysOnAutomations.count - 1 {
                                PocketIonInsetDivider()
                            }
                        }
                    }
                }
            }

            if showPaused {
                VStack(alignment: .leading, spacing: PocketIonSpacing.s10) {
                    PocketIonSectionEyebrow(lang.t("Paused · \(store.pausedAutomations.count)", "已暂停 · \(store.pausedAutomations.count)"))

                    PocketIonGroupedCard {
                        ForEach(Array(store.pausedAutomations.enumerated()), id: \.element.id) { idx, item in
                            livePausedRow(item)
                            if idx < store.pausedAutomations.count - 1 {
                                PocketIonInsetDivider()
                            }
                        }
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

    private var notLoadedRow: some View {
        PocketIonGroupedCard {
            PocketIonListRow(
                title: lang.t("Automations haven't loaded yet", "自动化任务尚未加载"),
                subtitle: lang.t("Waiting for a connection to the host.", "正在等待与主机建立连接。")
            ) {
                PocketIonCapsuleButton(lang.t("Retry", "重试"), role: .secondary, size: .compact) {
                    Task { await store.refreshAutomations() }
                }
            }
        }
        .accessibilityIdentifier("automations-not-loaded")
    }

    private var offlineHostsRow: some View {
        let names = store.offlineAutomationHostNames
        return PocketIonGroupedCard {
            PocketIonListRow(
                title: lang.t("No automations to show", "暂无可显示的自动化任务"),
                subtitle: lang.t(
                    "Can't read automations on \(names.joined(separator: ", ")) while offline.",
                    "\(names.joined(separator: "、")) 离线，无法读取其自动化任务。"
                )
            )
        }
        .accessibilityIdentifier("automations-hosts-offline")
    }

    private var emptyAutomationsCard: some View {
        PocketIonStateCard(
            systemImage: "clock.fill",
            slot: .violet,
            title: lang.t("No automations yet", "暂无自动化任务"),
            message: lang.t(
                "Run a prompt on a schedule, like a morning summary of yesterday's changes. Runs show up here.",
                "按计划定时执行提示词，例如每天早上汇总昨天的变更。运行记录将显示在此处。"
            ),
            actionTitle: lang.t("New Automation", "新建自动化"),
            actionSystemImage: "plus",
            actionRole: .prominent
        ) {
            editingAutomation = nil
            isShowingEditorSheet = true
        }
        .accessibilityIdentifier("btn-empty-new-automation")
    }

    private var syncingIndicatorRow: some View {
        HStack(spacing: PocketIonSpacing.s8) {
            PocketIonRingSpinner(
                isLoading: true,
                size: PocketIonMetrics.Progress.inlineRingSize,
                tint: AntigravityTheme.brandRingStroke
            )
            Text(lang.t("Syncing automations…", "正在同步自动化任务…"))
                .pocketIonFont(.footnote, maxPointSize: 15)
                .foregroundStyle(AntigravityTheme.inkSecondary)
        }
        .padding(.horizontal, PocketIonSpacing.s4)
        .accessibilityIdentifier("automations-syncing-indicator")
    }

    private func compactScheduleSubtitle(for item: AutomationItem) -> String {
        let base: String = {
            let trimmed = item.scheduleSummary.trimmingCharacters(in: .whitespacesAndNewlines)
            if !trimmed.isEmpty { return trimmed }
            let next = item.nextRunText.trimmingCharacters(in: .whitespacesAndNewlines)
            if !next.isEmpty && next != "Paused" {
                return lang.t("Next: \(next)", "下次：\(next)")
            }
            return item.projectSlug
        }()
        if hasMultiOriginAutomations,
           let hostName = hostDisplayName(for: item),
           !hostName.isEmpty,
           !base.localizedCaseInsensitiveContains(hostName) {
            return "\(base) · \(hostName)"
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
                subtitle: compactScheduleSubtitle(for: item),
                showsChevron: true
            ) {
                if item.needsReview {
                    PocketIonStatusDot(slot: .amber, diameter: 7)
                }
            }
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
                title: item.title,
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
                subtitle: compactScheduleSubtitle(for: item),
                showsChevron: true
            )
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
                title: item.title,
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
                    title: item.title,
                    subtitle: compactScheduleSubtitle(for: item)
                ) {
                    PocketIonCapsuleButton(
                        lang.t("Resume", "恢复"),
                        role: .secondary,
                        size: .compact,
                        accessibilityIdentifier: "toggle-automation-\(item.id)"
                    ) {
                        store.resumeAutomation(item.id)
                    }
                }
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
                title: item.title,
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
                isBusy ? lang.t("Refreshing…", "正在关联…") : lang.t("Connect", "关联"),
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
                isBusy ? lang.t("Refreshing…", "刷新中…") : lang.t("Refresh", "刷新凭证"),
                role: .secondary,
                size: .compact,
                isLoading: isBusy,
                accessibilityIdentifier: "btn-cloud-trigger-renew-credentials"
            ) {
                Task { await store.renewAllCloudTriggerCredentials() }
            }
            .disabled(isBusy)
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
        return HStack(alignment: .center, spacing: PocketIonSpacing.s10) {
            Image(systemName: icon)
                .font(.system(size: PocketIonMetrics.IconSize.badge, weight: .semibold))
                .foregroundStyle(slot.glyphColor)

            Text(localizedCloudTriggerNotice(notice))
                .pocketIonFont(.footnote, maxPointSize: 16)
                .foregroundStyle(AntigravityTheme.inkReading)
                .fixedSize(horizontal: false, vertical: true)
                .frame(maxWidth: .infinity, alignment: .leading)

            Button {
                store.clearCloudTriggerAuthNotice()
            } label: {
                Image(systemName: "xmark")
                    .font(.system(size: PocketIonMetrics.IconSize.inline - 1, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.inkMuted)
                    .frame(width: 28, height: 28)
            }
            .buttonStyle(.plain)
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
        .accessibilityIdentifier("banner-cloud-trigger-auth-notice")
    }

    private func createInlineAutomation() {
        let trimmed = quickPromptText.trimmingCharacters(in: .whitespacesAndNewlines)
        let title = trimmed.isEmpty ? "Weekday morning summary" : trimmed
        let projectLabel = store.selectedProject?.name.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        let subtitle = projectLabel.isEmpty
            ? "Weekdays at 9:00 AM"
            : "Weekdays at 9:00 AM · \(projectLabel)"
        let newCard = ScheduledAutomationCardModel(
            id: "auto-\(scheduledAutomations.count + 1)",
            title: title,
            subtitle: subtitle,
            nextRunText: "Tomorrow, 09:00",
            lastRunText: "Scheduled · Ready",
            needsReview: false,
            cardAccessibilityId: "automation-card-custom-\(scheduledAutomations.count + 1)",
            playAccessibilityId: "btn-run-custom-\(scheduledAutomations.count + 1)"
        )
        scheduledAutomations.insert(newCard, at: 0)
        quickPromptText = ""
    }
}

// MARK: - Unified v2 Create / Edit Automation Sheet (Board 120)

private struct AutomationEditorSheetView: View {
    @Bindable var store: AntigravitySessionStore
    let editingItem: AutomationItem?
    let onRequestSignIn: () -> Void
    let onDismiss: () -> Void

    private var lang: AppLanguage { store.appearancePreferences.language }

    private enum TriggerFrequency: String, CaseIterable, Identifiable {
        case daily = "Every day"
        case weekdays = "Weekdays"
        case weekly = "Every week"
        case hourly = "Every hour"

        var id: String { rawValue }

        func localizedTitle(for lang: AppLanguage) -> String {
            switch self {
            case .daily: return lang.t("Every day", "每天")
            case .weekdays: return lang.t("Weekdays", "工作日")
            case .weekly: return lang.t("Every week", "每周")
            case .hourly: return lang.t("Every hour", "每小时")
            }
        }
    }

    private struct TimeSlot: Hashable, Identifiable {
        let hour: Int
        let minute: Int

        var id: Int { hour * 60 + minute }

        var label: String {
            let period = hour < 12 ? "AM" : "PM"
            let displayHour = (hour % 12 == 0) ? 12 : (hour % 12)
            return String(format: "%d:%02d %@", displayHour, minute, period)
        }
    }

    private static let weekdayItems: [(Int, String, String)] = [
        (1, "Mon", "周一"), (2, "Tue", "周二"), (3, "Wed", "周三"),
        (4, "Thu", "周四"), (5, "Fri", "周五"), (6, "Sat", "周六"), (0, "Sun", "周日")
    ]

    private static let defaultProjectToken = "__default__"
    private static let allProjectsToken = "__all__"

    @State private var displayName: String
    @State private var promptText: String
    @State private var frequency: TriggerFrequency
    @State private var selectedHour: Int
    @State private var selectedMinute: Int
    @State private var selectedWeekday: Int
    @State private var selectedProjectToken: String
    @State private var selectedModelArg: String?
    @State private var selectedModelLabel: String
    @State private var isSubmitting: Bool = false
    @State private var submitError: String? = nil
    @FocusState private var isInstructionsFocused: Bool

    init(
        store: AntigravitySessionStore,
        editingItem: AutomationItem?,
        initialPromptSeed: String = "",
        onRequestSignIn: @escaping () -> Void = {},
        onDismiss: @escaping () -> Void
    ) {
        self.store = store
        self.editingItem = editingItem
        self.onRequestSignIn = onRequestSignIn
        self.onDismiss = onDismiss

        var initName = ""
        var initPrompt = ""
        var initFrequency: TriggerFrequency = .daily
        var initHour = 9
        var initMinute = 0
        var initWeekday = 1
        var initProjectToken = Self.defaultProjectToken
        let initModelArg: String? = nil
        var initModelLabel = store.selectedModelConfig.displayName

        if let item = editingItem {
            initName = item.title
            initPrompt = item.prompt.isEmpty ? item.title : item.prompt
            if let badge = item.modelLabel, !badge.isEmpty {
                initModelLabel = badge
            }
            if item.allProjects {
                initProjectToken = Self.allProjectsToken
            } else if !item.projectSlug.isEmpty
                && item.projectSlug != "This Computer"
                && item.projectSlug != "This computer"
                && item.projectSlug != "All projects" {
                initProjectToken = item.projectSlug
            }

            let (_, expr) = AutomationScheduleCodec.splitCronAndTimeZone(item.cronExpression)
            let parts = expr.split(whereSeparator: { $0.isWhitespace }).map(String.init)
            if parts.count == 5 {
                let minF = parts[0], hourF = parts[1], dowF = parts[4]
                if hourF == "*", let m = Int(minF) {
                    initFrequency = .hourly
                    initMinute = m
                } else if let m = Int(minF), let h = Int(hourF) {
                    initMinute = m
                    initHour = h
                    if dowF == "1-5" {
                        initFrequency = .weekdays
                    } else if let wd = Int(dowF), (0...7).contains(wd) {
                        initFrequency = .weekly
                        initWeekday = wd == 7 ? 0 : wd
                    } else {
                        initFrequency = .daily
                    }
                }
            }
        } else {
            let trimmedSeed = initialPromptSeed.trimmingCharacters(in: .whitespacesAndNewlines)
            if !trimmedSeed.isEmpty {
                let parsed = AutomationScheduleCodec.parseNaturalLanguagePrompt(trimmedSeed)
                initName = parsed.displayName
                initPrompt = parsed.prompt
                let (_, expr) = AutomationScheduleCodec.splitCronAndTimeZone(parsed.cronExpression)
                let parts = expr.split(whereSeparator: { $0.isWhitespace }).map(String.init)
                if parts.count == 5 {
                    if parts[1] == "*", let m = Int(parts[0]) {
                        initFrequency = .hourly
                        initMinute = m
                    } else if let m = Int(parts[0]), let h = Int(parts[1]) {
                        initMinute = m
                        initHour = h
                        if parts[4] == "1-5" {
                            initFrequency = .weekdays
                        } else if let wd = Int(parts[4]), (0...7).contains(wd) {
                            initFrequency = .weekly
                            initWeekday = wd == 7 ? 0 : wd
                        } else {
                            initFrequency = .daily
                        }
                    }
                }
            }
        }

        _displayName = State(initialValue: initName)
        _promptText = State(initialValue: initPrompt)
        _frequency = State(initialValue: initFrequency)
        _selectedHour = State(initialValue: initHour)
        _selectedMinute = State(initialValue: initMinute)
        _selectedWeekday = State(initialValue: initWeekday)
        _selectedProjectToken = State(initialValue: initProjectToken)
        _selectedModelArg = State(initialValue: initModelArg)
        _selectedModelLabel = State(initialValue: initModelLabel)
    }

    private var localProjects: [ProjectWorkspace] {
        store.projects.filter { $0.runtime != .cloud && !$0.isNoProject }
    }

    private var activeHostDisplayName: String {
        let trimmed = store.activeHost.hostname.trimmingCharacters(in: .whitespacesAndNewlines)
        return trimmed.isEmpty ? lang.t("Desktop", "桌面端") : trimmed
    }

    private var targetDisplayLabel: String {
        if selectedProjectToken == Self.defaultProjectToken {
            return lang.t("This computer", "此电脑")
        }
        if selectedProjectToken == Self.allProjectsToken {
            return lang.t("All projects", "所有项目")
        }
        return selectedProjectToken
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

    private var timeSlots: [TimeSlot] {
        var set = Set<TimeSlot>()
        for h in 0..<24 {
            set.insert(TimeSlot(hour: h, minute: 0))
            set.insert(TimeSlot(hour: h, minute: 30))
        }
        set.insert(TimeSlot(hour: selectedHour, minute: selectedMinute))
        return set.sorted { $0.id < $1.id }
    }

    private var currentTimeLabel: String {
        if frequency == .hourly {
            return String(format: ":%02d", selectedMinute)
        }
        return TimeSlot(hour: selectedHour, minute: selectedMinute).label
    }

    private var computedCronExpression: String {
        let tzId = TimeZone.current.identifier
        switch frequency {
        case .hourly:
            return "CRON_TZ=\(tzId) \(selectedMinute) * * * *"
        case .daily:
            return "CRON_TZ=\(tzId) \(selectedMinute) \(selectedHour) * * *"
        case .weekdays:
            return "CRON_TZ=\(tzId) \(selectedMinute) \(selectedHour) * * 1-5"
        case .weekly:
            return "CRON_TZ=\(tzId) \(selectedMinute) \(selectedHour) * * \(selectedWeekday)"
        }
    }

    private var resolvedProjectParams: (slug: String, projectId: String?, allProjects: Bool) {
        if selectedProjectToken == Self.allProjectsToken {
            return ("All projects", nil, true)
        }
        if selectedProjectToken == Self.defaultProjectToken {
            return ("This Computer", nil, false)
        }
        let matchedLocalId = localProjects.first(where: { $0.name == selectedProjectToken })?.localProjectId
        let preservedId = matchedLocalId ?? ((editingItem?.projectSlug == selectedProjectToken) ? editingItem?.projectId : nil)
        return (selectedProjectToken, preservedId, false)
    }

    private var hasValidPrompt: Bool {
        !promptText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
    }

    private var canSubmit: Bool {
        !isSubmitting && hasValidPrompt
    }

    var body: some View {
        PocketIonModalSheet(
            title: editingItem == nil ? lang.t("New Automation", "新建自动化") : lang.t("Edit Automation", "编辑自动化"),
            isPresentedAsNativeSheet: true,
            contentHorizontalPadding: PocketIonSpacing.s14,
            contentSpacing: PocketIonSpacing.s14,
            leading: {
                PocketIonSheetNestedPillButton(
                    lang.t("Cancel", "取消"),
                    height: 40
                ) {
                    onDismiss()
                }
            },
            trailing: {
                PocketIonSheetNestedPillButton(
                    isSubmitting
                        ? lang.t("Saving…", "保存中…")
                        : (editingItem == nil ? lang.t("Create", "创建") : lang.t("Save", "保存")),
                    foregroundColor: canSubmit ? AntigravityTheme.inkReading : AntigravityTheme.inkMuted,
                    height: 40,
                    accessibilityIdentifier: "btn-automation-editor-submit"
                ) {
                    Task { await submit() }
                }
                .disabled(!canSubmit)
            },
            content: {
            if let err = submitError, !err.isEmpty {
                submitErrorBanner(err)
            }

            // 1. Name Card
            PocketIonGroupedCard {
                VStack(alignment: .leading, spacing: PocketIonSpacing.s4) {
                    Text(lang.t("Name", "名称"))
                        .pocketIonFont(.caption1, maxPointSize: 15)
                        .foregroundStyle(AntigravityTheme.inkSecondary)

                    TextField(lang.t("Untitled", "未命名"), text: $displayName)
                        .pocketIonFont(.callout, maxPointSize: 19)
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .tint(AntigravityTheme.accentPeriwinkle)
                        .lineLimit(1)
                }
                .padding(.horizontal, PocketIonSpacing.s14)
                .padding(.vertical, PocketIonSpacing.s10)
            }

            // 2. Host / Model / Project Glass-Nested Group Card (Board 120)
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
                        Text(lang.t("\(store.selectedModelConfig.displayName) (Default)", "\(store.selectedModelConfig.displayName)（默认）"))
                    }
                    Divider()
                    let enabledModels = store.availableModels.filter { !$0.isDisabled }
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

                PocketIonInsetDivider()

                Menu {
                    Button(lang.t("This computer", "此电脑")) {
                        selectedProjectToken = Self.defaultProjectToken
                    }
                    Button(lang.t("All projects", "所有项目")) {
                        selectedProjectToken = Self.allProjectsToken
                    }
                    if !localProjects.isEmpty {
                        Divider()
                        ForEach(localProjects) { proj in
                            Button(proj.name) {
                                selectedProjectToken = proj.name
                            }
                        }
                    }
                } label: {
                    PocketIonListRow(
                        leading: .badge(systemName: "folder.fill", slot: .neutral),
                        title: lang.t("Project", "项目"),
                        trailingValue: targetDisplayLabel,
                        showsChevron: true,
                        minHeight: PocketIonSpacing.streamCardMinHeight
                    )
                }
            }

            Text(lang.t("Uses your local files and tools. Schedules only.", "使用本地文件与工具，仅支持定时调度。"))
                .pocketIonFont(.footnote, maxPointSize: 16)
                .foregroundStyle(AntigravityTheme.inkSecondary)
                .padding(.horizontal, PocketIonSpacing.s4)

            // 3. Trigger Section
            PocketIonSectionEyebrow(lang.t("Trigger", "触发方式"))

            PocketIonSheetNestedCard {
                VStack(alignment: .leading, spacing: PocketIonSpacing.s12) {
                    HStack(spacing: PocketIonSpacing.s8) {
                        Image(systemName: "clock")
                            .font(.system(size: PocketIonMetrics.IconSize.row, weight: .medium))
                            .foregroundStyle(AntigravityTheme.inkReading)
                        Text(lang.t("Scheduled", "定时执行"))
                            .pocketIonFont(.calloutSemibold, maxPointSize: 19)
                            .foregroundStyle(AntigravityTheme.inkReading)
                    }

                    HStack(spacing: PocketIonSpacing.s8) {
                        Menu {
                            ForEach(TriggerFrequency.allCases) { option in
                                Button {
                                    frequency = option
                                } label: {
                                    if frequency == option {
                                        Label(option.localizedTitle(for: lang), systemImage: "checkmark")
                                    } else {
                                        Text(option.localizedTitle(for: lang))
                                    }
                                }
                            }
                        } label: {
                            schedulePickerPillLabel(frequency.localizedTitle(for: lang))
                        }

                        Text(lang.t("at", "于"))
                            .pocketIonFont(.subhead, maxPointSize: 17)
                            .foregroundStyle(AntigravityTheme.inkSecondary)

                        Menu {
                            if frequency == .hourly {
                                ForEach(Array(Set([0, 15, 30, 45, selectedMinute])).sorted(), id: \.self) { m in
                                    Button(String(format: ":%02d", m)) {
                                        selectedMinute = m
                                    }
                                }
                            } else {
                                ForEach(timeSlots) { slot in
                                    Button(slot.label) {
                                        selectedHour = slot.hour
                                        selectedMinute = slot.minute
                                    }
                                }
                            }
                        } label: {
                            schedulePickerPillLabel(currentTimeLabel)
                        }

                        Text(timeZoneShortLabel)
                            .pocketIonFont(.footnote, maxPointSize: 15)
                            .foregroundStyle(AntigravityTheme.inkSecondary)

                        Spacer(minLength: 0)
                    }

                    if frequency == .weekly {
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
                .padding(.horizontal, PocketIonSpacing.s16)
                .padding(.vertical, PocketIonSpacing.s14)
            }

            // 4. Instructions Field Card
            PocketIonGroupedCard(isHighlighted: isInstructionsFocused) {
                VStack(alignment: .leading, spacing: PocketIonSpacing.s4) {
                    Text(lang.t("Instructions", "执行指令"))
                        .pocketIonFont(.caption1, maxPointSize: 15)
                        .foregroundStyle(AntigravityTheme.inkSecondary)

                    TextField(
                        lang.t(
                            "What should the agent do on each run?",
                            "希望 Agent 在每次运行时做什么？"
                        ),
                        text: $promptText,
                        axis: .vertical
                    )
                    .lineLimit(3...8)
                    .pocketIonFont(.callout, maxPointSize: 19)
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .tint(AntigravityTheme.accentPeriwinkle)
                    .lineSpacing(3)
                    .focused($isInstructionsFocused)
                }
                .padding(.horizontal, PocketIonSpacing.s14)
                .padding(.vertical, PocketIonSpacing.s10)
            }

            Text(lang.t("Each run opens a new conversation.", "每次运行都会开启新对话。"))
                .pocketIonFont(.footnote, maxPointSize: 16)
                .foregroundStyle(AntigravityTheme.inkSecondary)
                .padding(.horizontal, PocketIonSpacing.s4)
        }, footer: {
            EmptyView()
        })
    }

    private func schedulePickerPillLabel(_ title: String) -> some View {
        HStack(spacing: PocketIonSpacing.s6) {
            Text(title)
                .pocketIonFont(.subheadSemibold, maxPointSize: 17)
                .foregroundStyle(AntigravityTheme.inkReading)
                .lineLimit(1)
            Image(systemName: "chevron.down")
                .font(.system(size: PocketIonMetrics.IconSize.inline - 1, weight: .semibold))
                .foregroundStyle(AntigravityTheme.inkSecondary)
        }
        .padding(.horizontal, PocketIonSpacing.s12)
        .frame(height: PocketIonMetrics.Button.compactHeight)
        .pocketIonGlassNestedSurface(.sheetNestedControl, in: Capsule())
    }

    private func submitErrorBanner(_ err: String) -> some View {
        let authExpired = store.isAutomationsAuthExpired && store.activeHost.channel == .cloudRelay
        let slot: PocketIonAccentSlot = .coral
        return HStack(spacing: PocketIonSpacing.s10) {
            Image(systemName: authExpired ? "person.crop.circle.badge.exclamationmark" : "exclamationmark.triangle.fill")
                .foregroundStyle(slot.glyphColor)
            Text(err)
                .pocketIonFont(.footnote, maxPointSize: 15)
                .foregroundStyle(AntigravityTheme.inkReading)
                .fixedSize(horizontal: false, vertical: true)
            Spacer(minLength: PocketIonSpacing.s4)
            if authExpired {
                PocketIonCapsuleButton(
                    lang.t("Sign In", "重新登录"),
                    role: .prominent,
                    size: .compact
                ) {
                    onRequestSignIn()
                }
            }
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

    private func submit() async {
        guard canSubmit else { return }
        isSubmitting = true
        submitError = nil
        defer { isSubmitting = false }

        let trimmedPrompt = promptText.trimmingCharacters(in: .whitespacesAndNewlines)
        let rawTitle = displayName.trimmingCharacters(in: .whitespacesAndNewlines)
        let effectiveTitle: String = {
            if !rawTitle.isEmpty && rawTitle.caseInsensitiveCompare("Untitled") != .orderedSame {
                return rawTitle
            }
            let firstLine = trimmedPrompt.split(separator: "\n").first.map(String.init) ?? trimmedPrompt
            return String(firstLine.prefix(48))
        }()

        let target = resolvedProjectParams
        let humanSched = AutomationScheduleCodec.humanReadableSchedule(from: computedCronExpression)
        let desc = "\(humanSched): \(trimmedPrompt)"

        let success: Bool
        if let existing = editingItem {
            success = await store.updateAutomation(
                automationId: existing.id,
                displayName: effectiveTitle,
                prompt: trimmedPrompt,
                cronExpression: computedCronExpression,
                projectSlug: target.slug,
                projectId: target.projectId,
                allProjects: target.allProjects,
                modelArg: selectedModelArg,
                description: desc
            )
        } else {
            success = await store.createAutomation(
                displayName: effectiveTitle,
                prompt: trimmedPrompt,
                cronExpression: computedCronExpression,
                projectSlug: target.slug,
                projectId: target.projectId,
                allProjects: target.allProjects,
                modelArg: selectedModelArg,
                description: desc,
                enableImmediately: true
            )
        }
        if success {
            onDismiss()
        } else {
            submitError = store.automationsErrorText ?? lang.t("Failed to save automation.", "保存自动化任务失败。")
        }
    }
}
