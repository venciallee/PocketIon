import SwiftUI
import StoreKit
import AntigravityData
#if canImport(UIKit)
import UIKit
#endif

/// Shared App Group UserDefaults keys synchronized with `PocketIonLiveActivity` and `LiveActivityCoordinator`.
private enum LiveActivitySettingsStorage {
    static let enabledKey = "pocketion.live_activities.enabled.v1"
    static let showCommandInIslandKey = "pocketion.live_activities.show_command_in_island.v1"

    private static var defaults: UserDefaults {
        UserDefaults(suiteName: SharedAppGroupBridge.appGroupSuiteName) ?? .standard
    }

    static func isLiveActivitiesEnabled(fallback: Bool = true) -> Bool {
        let store = defaults
        guard store.object(forKey: enabledKey) != nil else { return fallback }
        return store.bool(forKey: enabledKey)
    }

    static func setLiveActivitiesEnabled(_ value: Bool) {
        defaults.set(value, forKey: enabledKey)
    }

    static func isShowCommandInIslandEnabled() -> Bool {
        let store = defaults
        guard store.object(forKey: showCommandInIslandKey) != nil else { return false }
        return store.bool(forKey: showCommandInIslandKey)
    }

    static func setShowCommandInIslandEnabled(_ value: Bool) {
        defaults.set(value, forKey: showCommandInIslandKey)
    }
}

/// Settings Root & Subpages (UE v2 Boards `121`–`127`: Settings ZH/Porcelain Light/EN,
/// Hosts & Connection, Permissions, Appearance, Notifications & Live Progress, Language, Mid-Turn).
/// Consumes centralized PocketIon v2 Stage 1 + Stage 2 Design System primitives.
public struct RemotePairingViewController: View {
    private enum PairingModalSheet: String, Identifiable {
        case qrScanner
        case googleSignIn
        case rateFallback
        case feedbackIssue
        case versionsGuide

        var id: String { rawValue }
    }

    private enum SettingsSubpage: String, Hashable, Identifiable {
        case hosts
        case notebookLM
        case appearance
        case language
        case permissions
        case notifications
        case midTurn

        var id: String { rawValue }
    }

    private enum PermissionScopeTab: String, CaseIterable, Hashable {
        case local
        case cloud
    }

    private struct PendingCloudSignInPayload {
        let targetRelayURL: String
        let cookieHeader: String
        let finalURL: String?
        let authUser: String?
        let relayApiKey: String?
    }

    @Bindable public var store: AntigravitySessionStore
    public var externalScannerTrigger: Binding<Bool>?
    public var onConnected: (() -> Void)?
    public var onBack: (() -> Void)?
    public var onDismiss: (() -> Void)?
    public var onOpenAbout: (() -> Void)?
    public var onModalPresentationChanged: ((Bool) -> Void)?

    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize
    @Environment(\.antigravityDuoLayoutProfile) private var duoLayout
    @Environment(\.openURL) private var openURL
    @Environment(\.requestReview) private var requestReview
    @State private var pendingRelayURL: String = ""
    @State private var pendingScannedQRCode: String? = nil
    @State private var pendingCloudSignInPayload: PendingCloudSignInPayload? = nil
    @State private var pendingOpenQRScannerAfterSheetDismiss: Bool = false
    @State private var activeModalSheet: PairingModalSheet? = nil
    @State private var selectedPermissionsScopeRemote: Bool = false
    @State private var isDiagnosticsExpanded: Bool = false
    @State private var showAllHosts: Bool = false
    @State private var pendingDeleteHost: RelayInstanceInfo? = nil
    @State private var deletedVerificationHostIds: Set<String> = []
    @State private var didCopyDiagnostics: Bool = false
    @State private var isShowingAboutLocal: Bool = false
    @State private var activeSubpage: SettingsSubpage? = nil
    @State private var liveActivitiesEnabled: Bool = true
    @State private var showCommandInDynamicIsland: Bool = false
    @State private var didLoadLiveActivityDefaults: Bool = false

    public init(
        store: AntigravitySessionStore,
        externalScannerTrigger: Binding<Bool>? = nil,
        onConnected: (() -> Void)? = nil,
        onBack: (() -> Void)? = nil,
        onDismiss: (() -> Void)? = nil,
        onOpenAbout: (() -> Void)? = nil,
        onModalPresentationChanged: ((Bool) -> Void)? = nil
    ) {
        self.store = store
        self.externalScannerTrigger = externalScannerTrigger
        self.onConnected = onConnected
        self.onBack = onBack
        self.onDismiss = onDismiss
        self.onOpenAbout = onOpenAbout
        self.onModalPresentationChanged = onModalPresentationChanged
    }

    private var displayedHosts: [RelayInstanceInfo] {
        let hosts = store.settingsHosts
        if !hosts.isEmpty {
            return hosts
        }
        if store.isVerificationMode {
            let defaults = [
                RelayInstanceInfo(
                    uuid: "macbook-pro-local",
                    name: "MacBook Pro",
                    version: "2.39.0",
                    supportsChunking: true,
                    status: .connected
                ),
                RelayInstanceInfo(
                    uuid: "studio-pc-local",
                    name: "studio-pc",
                    version: "2.38.0",
                    supportsChunking: true,
                    status: .disconnected
                )
            ].filter { !deletedVerificationHostIds.contains($0.uuid) }
            return RelayInstanceInfo.sortForDisplay(defaults)
        }
        return []
    }

    private var lang: AppLanguage {
        store.appearancePreferences.language
    }

    private var appShortVersion: String {
        (Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String) ?? "0.1.0"
    }

    private var distributionChannel: AppDistributionChannel {
        PocketIonAppMetadata.detectDistributionChannel()
    }

    /// What the page says about the selected computer. It waits like the capsule, so nothing flashes for a short loss.
    private var currentConnectionSnapshot: (
        isDemoMode: Bool,
        isNoInternet: Bool,
        isOnlineConnected: Bool,
        isCloudOnlyOnline: Bool,
        isOfflinePaired: Bool,
        isGoogleAuthExpired: Bool,
        isUnpaired: Bool,
        heroSlot: PocketIonAccentSlot
    ) {
        let isDemoMode = store.isInteractiveDemoMode
        let shown = store.shownHostStatus(for: store.selectedHostScope)
        // Pictures and the first pairing have no computer whose state could be shown.
        let followsComputer = store.hasPairedBackend && !store.isVerificationMode
        let isNoInternet = !isDemoMode && store.hasPairedBackend
            && (followsComputer ? shown.reason == .noNetwork : !store.isDeviceNetworkReachable)
        let isCloudOnlyOnline = !store.isVerificationMode && store.selectedHostScope == .allHosts && store.showsCloudOnly
        let isOnlineConnected = !isDemoMode && !isCloudOnlyOnline &&
            (store.isVerificationMode || ((store.hasPairedBackend || store.isLiveBackendConnected) && shown.state != .offline))
        let isOfflinePaired = !store.isVerificationMode && store.hasPairedBackend && !isOnlineConnected && !isCloudOnlyOnline
        let isTrying = followsComputer
            ? shown.state == .trying
            : store.isConnectingToBackend || store.isSwitchingHost || store.connectionLifecyclePhase == .connecting
        let isSignInRefused = store.connectionStatusText.contains("Expired")
            || (store.connectionErrorText?.lowercased().contains("unauthorized") ?? false)
        let isSignInLost = followsComputer && store.isCloudReauthRequired
            ? shown.reason == .signIn
            // A refusal that only the text of an error tells is never hidden.
            : shown.reason == .signIn || store.isCloudReauthRequired || isSignInRefused
        let isGoogleAuthExpired = !isTrying && store.activeHost.channel == .cloudRelay && isSignInLost
        let isUnpaired = !store.isVerificationMode
            && !isDemoMode
            && !store.hasPairedBackend
            && !isOnlineConnected
            && !isCloudOnlyOnline
            && !isOfflinePaired
        let heroSlot: PocketIonAccentSlot = {
            if isDemoMode || isUnpaired {
                return .ionBlue
            }
            return store.selectedDeviceStatusSlot
        }()
        return (
            isDemoMode,
            isNoInternet,
            isOnlineConnected,
            isCloudOnlyOnline,
            isOfflinePaired,
            isGoogleAuthExpired,
            isUnpaired,
            heroSlot
        )
    }

    public var body: some View {
        let conn = currentConnectionSnapshot
        let shown = store.shownHostStatus(for: store.selectedHostScope)
        let hostTitle = conn.isCloudOnlyOnline ? PocketIonWords.cloud(lang) : store.selectedDeviceTitle(lang)
        let hostSubtitleValue: String = {
            if shown.state == .trying, shown.reason == .none {
                return "\(PocketIonWords.connecting(lang))…"
            }
            if store.isConnectingToBackend, !store.hasPairedBackend {
                return "\(PocketIonWords.connecting(lang))…"
            }
            if conn.isDemoMode {
                return lang.t("Offline demo", "离线演示")
            }
            if conn.isUnpaired {
                return PocketIonWords.notConnected(lang)
            }
            if shown.reason == .noNetwork {
                return PocketIonWords.noNetwork(lang)
            }
            if shown.state == .offline, conn.isGoogleAuthExpired {
                return PocketIonWords.signInNeeded(lang)
            }
            return "\(hostTitle) · \(shown.hostStatusWord(lang) ?? PocketIonWords.online(lang))"
        }()
        // The word waits, what is read aloud doesn't. The capsule does the same.
        let spokenHostSubtitle = shown.state == .catchingUp ? "\(hostTitle) · \(shown.hostStatusText(lang))" : hostSubtitleValue
        // The computer keeps its icon while offline; the colour says the state.
        let hostBadge: AntigravityIconBadge<AnyView> = {
            let slot = conn.heroSlot
            if conn.isDemoMode { return AntigravityIconBadge(systemName: "play.circle.fill", slot: slot) }
            if conn.isUnpaired { return AntigravityIconBadge(systemName: "qrcode", slot: slot) }
            if conn.isCloudOnlyOnline { return AntigravityIconBadge(systemName: "cloud.fill", slot: slot) }
            return shown.state == .offline && conn.isGoogleAuthExpired
                ? AntigravityIconBadge(systemName: "person.crop.circle.badge.exclamationmark", slot: slot)
                : AntigravityIconBadge(glyph: .laptop, slot: slot)
        }()
        let activePermissionSummary = store.permissionPreset(isRemote: false).localizedTitle(for: lang)
        let notificationsSummary = store.appearancePreferences.notificationsEnabled
            ? lang.t("On", "已开启")
            : lang.t("Off", "已关闭")
        let midTurnSummary = store.appearancePreferences.queuedMessageDeliveryStrategy == .nextInvocation
            ? lang.t("Steer now", "立即插话")
            : lang.t("Queue", "排队等待")

        ScrollView(.vertical, showsIndicators: false) {
            VStack(alignment: .leading, spacing: PocketIonSpacing.sectionGap) {
                // Conditional 1-line safe recovery strip only when disconnected / auth expired
                if conn.isGoogleAuthExpired || conn.isOfflinePaired || conn.isNoInternet || conn.isUnpaired {
                    settingsConnectionRecoveryStrip(conn: conn)
                }

                // 1. Preferences (`Appearance`, `Language`, `Notifications & live progress` — UE v2-ds-settings-3)
                PocketIonPageSection(lang.t("Preferences", "偏好设置")) {
                    PocketIonGroupedCard {
                        settingsNavigationRow(
                            title: lang.t("Appearance", "外观"),
                            value: store.appearancePreferences.appearanceMode.localizedTitle(for: lang),
                            leading: .badge(glyph: .contrast, slot: .violet),
                            accessibilityId: "row-settings-appearance"
                        ) {
                            activeSubpage = .appearance
                        }

                        PocketIonInsetDivider()

                        settingsNavigationRow(
                            title: lang.t("Language", "语言"),
                            value: lang.displayLabel,
                            leading: .badge(glyph: .globe, slot: .cyan),
                            accessibilityId: "row-settings-language"
                        ) {
                            activeSubpage = .language
                        }

                        PocketIonInsetDivider()

                        settingsNavigationRow(
                            title: lang.t("Notifications & live progress", "通知与实时进度"),
                            value: notificationsSummary,
                            leading: .badge(systemName: "bell.fill", slot: .coral),
                            accessibilityId: "row-settings-notifications"
                        ) {
                            activeSubpage = .notifications
                        }
                    }
                }

                // 2. Agent (`Permissions`, `Mid-turn messages` — UE v2-ds-settings-3)
                PocketIonPageSection(lang.t("Agent", "Agent")) {
                    PocketIonGroupedCard {
                        settingsNavigationRow(
                            title: lang.t("Permissions", "权限"),
                            value: conn.isUnpaired ? PocketIonWords.notConnected(lang) : activePermissionSummary,
                            leading: .badge(systemName: "checkmark.shield.fill", slot: conn.isUnpaired ? .neutral : .ionBlue),
                            accessibilityId: "row-settings-permissions"
                        ) {
                            activeSubpage = .permissions
                        }
                        .opacity(conn.isUnpaired ? 0.62 : 1.0)

                        PocketIonInsetDivider()

                        settingsNavigationRow(
                            title: lang.t("Mid-turn messages", "运行中消息"),
                            value: midTurnSummary,
                            leading: .badge(glyph: .queue, slot: .ionBlue),
                            accessibilityId: "row-settings-midturn"
                        ) {
                            activeSubpage = .midTurn
                        }
                    }
                }

                // 3. System (`Hosts & Connection`, `Versions`, `Help & about` — UE v2-ds-settings-3)
                PocketIonPageSection(lang.t("System", "系统")) {
                    PocketIonGroupedCard {
                        Button {
                            activeSubpage = .hosts
                        } label: {
                            hostsRootSummaryRow(
                                badge: hostBadge,
                                slot: conn.heroSlot,
                                subtitle: hostSubtitleValue,
                                spokenSubtitle: spokenHostSubtitle
                            )
                        }
                        .buttonStyle(.plain)
                        .accessibilityIdentifier("row-settings-hosts")

                        PocketIonInsetDivider()

                        Button {
                            activeSubpage = .notebookLM
                        } label: {
                            PocketIonListRow(
                                leading: .badge(systemName: "book.closed.fill", slot: .ionBlue),
                                title: PocketIonWords.notebookApp(lang),
                                subtitle: NotebookLmService.shared.connectedEmail ?? PocketIonWords.notConnected(lang),
                                showsChevron: true
                            )
                        }
                        .buttonStyle(.plain)
                        .accessibilityIdentifier("row-settings-notebooklm")

                        PocketIonInsetDivider()

                        settingsVersionsRow(isUnpaired: conn.isUnpaired)
                    }
                }

                aboutPocketIonEntryCard

                // 5. Third-party independence disclaimer footer (Boards 121–123)
                Text(
                    lang.t(
                        "Independent client for Antigravity · not affiliated with Google",
                        "Antigravity 的独立第三方客户端 · 与 Google 无关联"
                    )
                )
                .pocketIonFont(.caption1, maxPointSize: PocketIonRowText.caption)
                .foregroundStyle(AntigravityTheme.inkSecondary)
                .multilineTextAlignment(.center)
                .frame(maxWidth: .infinity)
            }
            .padding(.horizontal, PocketIonSpacing.s16)
            .padding(.top, TopBarPolicy.contentTop())
            .padding(.bottom, PocketIonSpacing.s32)
        }
        .antigravitySoftTopScrollEdge()
        .safeAreaInset(edge: .top, spacing: 0) {
            settingsBar
        }
        .toolbar {
            if duoLayout.usesVerticalSystemBar {
                if store.hasPairedBackend && !store.isVerificationMode {
                    ToolbarItem(placement: .primaryAction) {
                        Button {
                            Task {
                                await store.refreshAvailableRelayHosts(verifyEndToEnd: true)
                                await store.refreshPermissionSettings()
                            }
                        } label: {
                            Label(lang.t("Refresh", "刷新"), systemImage: "arrow.clockwise")
                        }
                        .disabled(store.isRefreshingRelayHosts)
                        .accessibilityIdentifier("toolbar-settings-refresh-hosts")
                    }
                    .antigravityDuoToolbarVisibilityPriority(.automatic)
                }

                if store.hasPairedBackend || store.isLiveBackendConnected || store.isVerificationMode {
                    #if ANTIGRAVITY_IOS27_SDK && os(iOS)
                    if #available(iOS 27.0, *) {
                        ToolbarOverflowMenu {
                            settingsOverflowMenuActions
                        }
                    } else {
                        ToolbarItem(placement: .primaryAction) {
                            Menu {
                                settingsOverflowMenuActions
                            } label: {
                                Label(lang.t("More", "更多"), systemImage: "ellipsis")
                            }
                        }
                    }
                    #else
                    ToolbarItem(placement: .primaryAction) {
                        Menu {
                            settingsOverflowMenuActions
                        } label: {
                            Label(lang.t("More", "更多"), systemImage: "ellipsis")
                        }
                    }
                    #endif
                }
            }
        }
        .background(AntigravityTheme.canvasObsidian.ignoresSafeArea())
        .task {
            if !didLoadLiveActivityDefaults {
                didLoadLiveActivityDefaults = true
                liveActivitiesEnabled = LiveActivitySettingsStorage.isLiveActivitiesEnabled(
                    fallback: store.appearancePreferences.liveUpdatesEnabled
                )
                showCommandInDynamicIsland = LiveActivitySettingsStorage.isShowCommandInIslandEnabled()
            }
            if store.hasPairedBackend
                && !store.isVerificationMode
                && !store.isConnectingToBackend
                && store.activeHost.channel == .cloudRelay {
                await store.refreshAvailableRelayHosts(verifyEndToEnd: false)
            }
            if !store.isVerificationMode && (store.hasPairedBackend || store.isLiveBackendConnected) {
                await store.refreshPermissionSettings()
            }
        }
        .onChange(of: externalScannerTrigger?.wrappedValue ?? false) { _, triggered in
            if triggered {
                presentModalSheet(.qrScanner)
                externalScannerTrigger?.wrappedValue = false
            }
        }
        .onChange(of: activeSubpage) { _, newValue in
            if newValue != .hosts {
                showAllHosts = false
            }
            onModalPresentationChanged?(newValue != nil || activeModalSheet != nil)
        }
        .onDisappear {
            onModalPresentationChanged?(false)
        }
        .navigationDestination(item: $activeSubpage) { subpage in
            settingsSubpageView(for: subpage)
        }
        .navigationDestination(isPresented: $isShowingAboutLocal) {
            AboutPocketIonView(
                store: store,
                onBack: { isShowingAboutLocal = false }
            )
        }
        .sheet(
            item: $activeModalSheet,
            onDismiss: {
                handleModalSheetDismissed()
            }
        ) { sheet in
            switch sheet {
            case .qrScanner:
                RemoteControlQRScannerSheet(
                    store: store,
                    onScannedQR: { scannedValue in
                        pendingScannedQRCode = scannedValue
                        activeModalSheet = nil
                    },
                    onDismiss: {
                        pendingScannedQRCode = nil
                        activeModalSheet = nil
                    }
                )
            case .googleSignIn:
                let targetRelayURL = pendingRelayURL.isEmpty ? SAPISIDHashGenerator.defaultOrigin : pendingRelayURL
                CloudRelaySignInSheet(
                    targetRelayURLString: targetRelayURL,
                    clearExistingSession: store.shouldClearCookiesOnNextCloudReauth,
                    hostDisplayName: store.signInComputerName(relayURL: targetRelayURL),
                    onAuthenticated: { cookieHeader, finalURL, detectedAuthUser, detectedRelayApiKey in
                        // Defer connect + root/navigation transition until `onDismiss` fires so
                        // UIKit completes sheet teardown cleanly before the presenter can unmount.
                        let effectiveURL = RemoteHostInstance.resolveEffectiveRelayTarget(
                            scannedInput: targetRelayURL,
                            webViewFinalURL: finalURL
                        )
                        store.beginCloudRelayReauthReconnect(targetRelayURLString: effectiveURL)
                        pendingCloudSignInPayload = PendingCloudSignInPayload(
                            targetRelayURL: pendingRelayURL,
                            cookieHeader: cookieHeader,
                            finalURL: finalURL,
                            authUser: detectedAuthUser,
                            relayApiKey: detectedRelayApiKey
                        )
                        activeModalSheet = nil
                    },
                    onDismiss: {
                        pendingCloudSignInPayload = nil
                        activeModalSheet = nil
                    }
                )
            case .rateFallback:
                rateFallbackSheet
            case .feedbackIssue:
                FeedbackIssueSheetView(
                    initialTitle: nil,
                    environment: settingsFeedbackEnvironment,
                    language: lang,
                    onCompleted: { outcome in
                        switch outcome {
                        case .posted(let issue):
                            store.postActionFeedback(.feedbackPosted(issueNumber: issue.number)) {
                                if let url = URL(string: issue.htmlURL) {
                                    openURL(url)
                                }
                            }
                        case .openedInBrowser(let bodyCopiedSeparately):
                            if bodyCopiedSeparately {
                                store.postActionFeedback(.feedbackBodyCopied())
                            }
                        }
                    },
                    onClose: { activeModalSheet = nil }
                )
            case .versionsGuide:
                DesktopCompatUpdateGuideSheet(
                    assessment: store.desktopVersionCompatibility,
                    hostName: store.activeHost.hostname,
                    appVersion: appShortVersion,
                    lang: lang,
                    onRetryCheck: {
                        Task { await store.refreshHostCapabilitiesFromClient() }
                    },
                    onCopied: { store.postActionFeedback(.copied()) },
                    isUnpaired: currentConnectionSnapshot.isUnpaired,
                    onScanQR: {
                        pendingOpenQRScannerAfterSheetDismiss = true
                    }
                )
            }
        }
    }

    // MARK: - Top Bars (Boards 121–127)

    /// Scan QR lives in Hosts & Connection, where a host is added; the page's own bar is Back and the title.
    private var settingsBar: some View {
        PocketIonPageBar(title: lang.t("Settings", "设置")) {
            AntigravityBackButton(
                diameter: PocketIonMetrics.GlassControl.iconButtonSize,
                accessibilityLabel: PocketIonWords.back(lang),
                accessibilityIdentifier: "btn-settings-back"
            ) {
                if let onBack {
                    onBack()
                } else if let onDismiss {
                    onDismiss()
                } else {
                    store.activeRoute = .tabRoot
                }
            }
        }
    }

    // MARK: - Root Rows & Recovery Strip

    private func hostsRootSummaryRow(
        badge: AntigravityIconBadge<AnyView>,
        slot: PocketIonAccentSlot,
        subtitle: String,
        spokenSubtitle: String
    ) -> some View {
        HStack(spacing: 0) {
            badge
                .padding(.trailing, PocketIonSpacing.rowLeadToTextGap)

            VStack(alignment: .leading, spacing: PocketIonSpacing.s2) {
                Text(PocketIonWords.computers(lang))
                    .pocketIonFont(.calloutSemibold, maxPointSize: PocketIonRowText.title)
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .lineLimit(PocketIonRowText.lines(1, at: dynamicTypeSize))

                HStack(spacing: PocketIonSpacing.s6) {
                    PocketIonStatusDot(slot: slot, diameter: 7)
                    Text(subtitle)
                        .pocketIonFont(.footnote, maxPointSize: PocketIonRowText.subtitle)
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .lineLimit(PocketIonRowText.lines(1, at: dynamicTypeSize))
                        .truncationMode(.tail)
                        .accessibilityLabel(spokenSubtitle)
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)

            Image(systemName: "chevron.right")
                .font(.system(size: PocketIonMetrics.IconSize.inline - 2, weight: .semibold))
                .foregroundStyle(AntigravityTheme.inkMuted)
                .flipsForRightToLeftLayoutDirection(true)
                .padding(.leading, PocketIonSpacing.rowTextToTrailingGap)
                .accessibilityHidden(true)
        }
        .padding(.leading, PocketIonSpacing.rowLeadingInset)
        .padding(.trailing, PocketIonSpacing.pageRowTrailingInset)
        .padding(.vertical, PocketIonSpacing.s8)
        .frame(minHeight: PocketIonSpacing.listRowHeightSubtitle)
        .contentShape(Rectangle())
    }

    private func settingsConnectionRecoveryStrip(
        conn: (
            isDemoMode: Bool,
            isNoInternet: Bool,
            isOnlineConnected: Bool,
            isCloudOnlyOnline: Bool,
            isOfflinePaired: Bool,
            isGoogleAuthExpired: Bool,
            isUnpaired: Bool,
            heroSlot: PocketIonAccentSlot
        )
    ) -> some View {
        let slot: PocketIonAccentSlot = conn.isUnpaired ? .ionBlue : .coral
        return Button {
            if conn.isGoogleAuthExpired {
                let targetURL = store.lastScannedRelayURL.isEmpty
                    ? store.activeHost.endpointURL.absoluteString
                    : store.lastScannedRelayURL
                pendingRelayURL = targetURL
                presentModalSheet(.googleSignIn)
            } else if conn.isUnpaired {
                presentModalSheet(.qrScanner)
            } else {
                activeSubpage = .hosts
            }
        } label: {
            HStack(spacing: PocketIonSpacing.s8) {
                Image(systemName: conn.isGoogleAuthExpired ? "exclamationmark.triangle.fill" : (conn.isUnpaired ? "qrcode" : "wifi.slash"))
                    .font(.system(size: PocketIonMetrics.IconSize.badge, weight: .semibold))
                    .foregroundStyle(slot.glyphColor)
                Text(
                    conn.isGoogleAuthExpired
                        ? lang.t("Google sign-in expired · Tap to sign in again", "Google 登录已过期 · 点击重新登录")
                        : (conn.isNoInternet
                            ? lang.t("No internet connection · Tap to inspect diagnostics", "无网络连接 · 点击查看诊断")
                            : (conn.isUnpaired
                                ? lang.t("Not paired yet · Tap to scan the QR code on your computer", "尚未配对电脑 · 点击扫描电脑上的二维码")
                                : PocketIonComputerWords.fill(
                                    lang.t("{name} is offline · Tap to retry or switch computer", "{name} 已离线 · 点击重试或切换电脑"),
                                    store.selectedComputerName,
                                    lang
                                )))
                )
                .pocketIonFont(.footnote, maxPointSize: PocketIonRowText.subtitle)
                .foregroundStyle(slot.textColor)
                .lineLimit(dynamicTypeSize > .large ? nil : 2)
                .multilineTextAlignment(.leading)
                Spacer(minLength: PocketIonSpacing.s6)
                Image(systemName: "chevron.right")
                    .font(.system(size: PocketIonMetrics.IconSize.inline - 2, weight: .semibold))
                    .foregroundStyle(slot.glyphColor.opacity(0.8))
            }
            .padding(.horizontal, PocketIonSpacing.s16)
            .padding(.vertical, PocketIonSpacing.s12)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(
                RoundedRectangle(cornerRadius: PocketIonRadii.card, style: .continuous)
                    .fill(slot.softCarrierFill)
            )
            .overlay(
                RoundedRectangle(cornerRadius: PocketIonRadii.card, style: .continuous)
                    .strokeBorder(slot.swatchColor.opacity(0.30), lineWidth: 1)
            )
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier("banner-settings-connection-alert")
    }

    private func settingsExternalLinkRow(
        title: String,
        urlString: String,
        leading: PocketIonRowLeading,
        accessibilityId: String
    ) -> some View {
        Button {
            if let url = URL(string: urlString) {
                openURL(url)
            }
        } label: {
            PocketIonListRow(
                leading: leading,
                title: title,
                minHeight: PocketIonSpacing.streamCardMinHeight
            ) {
                Image(systemName: "arrow.up.right")
                    .font(.system(size: PocketIonMetrics.IconSize.inline, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.inkMuted)
                    .accessibilityHidden(true)
            }
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier(accessibilityId)
    }

    private func settingsNavigationRow(
        title: String,
        value: String,
        statusDotSlot: PocketIonAccentSlot? = nil,
        leading: PocketIonRowLeading,
        accessibilityId: String,
        action: @escaping () -> Void
    ) -> some View {
        Button {
            action()
        } label: {
            PocketIonListRow(
                leading: leading,
                title: title,
                trailingValue: value,
                showsChevron: true,
                minHeight: PocketIonSpacing.streamCardMinHeight
            ) {
                if let statusDotSlot {
                    PocketIonStatusDot(slot: statusDotSlot, diameter: 7)
                }
            }
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier(accessibilityId)
    }

    // MARK: - Subpage Router (Boards 124–127)

    @ViewBuilder
    private func settingsSubpageView(for subpage: SettingsSubpage) -> some View {
        let title: String = {
            switch subpage {
            case .hosts: return PocketIonWords.computers(lang)
            case .notebookLM: return PocketIonWords.notebookApp(lang)
            case .appearance: return lang.t("Appearance", "外观")
            case .language: return lang.t("Language", "语言")
            case .permissions: return lang.t("Permissions", "权限")
            case .notifications: return lang.t("Notifications", "通知与实时进度")
            case .midTurn: return lang.t("Mid-turn messages", "运行中消息")
            }
        }()

        ScrollView(.vertical, showsIndicators: false) {
            VStack(alignment: .leading, spacing: subpage == .hosts ? PocketIonSpacing.s8 : PocketIonSpacing.s12) {
                switch subpage {
                case .hosts:
                    hostsAndDiagnosticsContent
                case .notebookLM:
                    NotebookLmSettingsView(language: lang)
                case .appearance:
                    appearanceSubpageContent
                case .language:
                    languageSelectionSubpageContent
                case .permissions:
                    permissionsSubpageContent
                case .notifications:
                    notificationsSubpageContent
                case .midTurn:
                    midTurnMessagesSubpageContent
                }
            }
            .padding(.horizontal, PocketIonSpacing.s16)
            .padding(.top, TopBarPolicy.contentTop())
            .padding(.bottom, PocketIonSpacing.s32)
            .antigravityPullToRefreshStyle(isEnabled: subpage == .hosts)
        }
        // Only a list can be pulled. The computers are the one list in Settings.
        .antigravityRefreshable(isEnabled: subpage == .hosts) {
            await store.refreshHostsFromPull()
        }
        .antigravitySoftTopScrollEdge()
        .background(AntigravityTheme.canvasObsidian.ignoresSafeArea())
        .safeAreaInset(edge: .top, spacing: 0) {
            // The subpages hide the system's bar, also the vertical one, so Back is always here.
            PocketIonPageBar(title: title, keepsButtonsBesideSystemBar: true) {
                AntigravityBackButton(
                    diameter: PocketIonMetrics.GlassControl.iconButtonSize,
                    accessibilityLabel: PocketIonWords.back(lang),
                    accessibilityIdentifier: "btn-settings-subpage-back"
                ) {
                    activeSubpage = nil
                }
            }
        }
        .toolbar(.hidden, for: .navigationBar)
        .navigationBarBackButtonHidden(true)
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("settings-subpage-\(subpage.rawValue)")
    }

    // MARK: - Language Subpage

    private var languageSelectionSubpageContent: some View {
        let languages = AppLanguage.allCases
        return PocketIonGroupedCard {
            ForEach(Array(languages.enumerated()), id: \.element.id) { index, option in
                let isSelected = (lang == option)
                let nextIsSelected = (index + 1 < languages.count) && (lang == languages[index + 1])
                Button {
                    if !isSelected { AntigravityHaptics.changed() }
                    withAnimation(AntigravityMotion.selectionPill(reduceMotion: reduceMotion)) {
                        store.setAppLanguage(option)
                    }
                } label: {
                    PocketIonListRow(title: option.displayLabel) {
                        if isSelected {
                            Image(systemName: "checkmark")
                                .font(.system(size: PocketIonMetrics.IconSize.inline + 1, weight: .semibold))
                                .foregroundStyle(AntigravityTheme.inkReading)
                        }
                    }
                    .pocketIonSelectableRowBackground(isSelected: isSelected)
                }
                .buttonStyle(.plain)
                .accessibilityIdentifier("btn-lang-\(option.rawValue)")
                .accessibilityAddTraits(isSelected ? [.isSelected] : [])

                if index < languages.count - 1 {
                    PocketIonInsetDivider(
                        leadingInset: PocketIonSpacing.s16,
                        isHidden: isSelected || nextIsSelected
                    )
                }
            }
        }
    }

    // MARK: - Board 124: Hosts & Connection (`v2-ios-settings-host.png`)

    @ViewBuilder
    private var hostsAndDiagnosticsContent: some View {
        // The page keeps a title 8 from its box; between two sections this comes on top.
        let untilNextSection = PocketIonSpacing.sectionGap - PocketIonSpacing.s8
        let conn = currentConnectionSnapshot
        let isDemoMode = conn.isDemoMode
        let isOfflinePaired = conn.isOfflinePaired
        let isGoogleAuthExpired = conn.isGoogleAuthExpired
        let isCloudSelected: Bool = {
            if case .antigravityCloud = store.selectedHostScope {
                return true
            }
            return conn.isCloudOnlyOnline
        }()

        // Conditional connecting / reauth / demo banner when not in steady online state
        let isLossTooShortToShow = store.isHostLossTooShortToShow(for: store.selectedHostScope)
        let hasSomethingToSay = store.isConnectingToBackend || store.isSwitchingHost || store.connectionErrorText?.isEmpty == false
        if isDemoMode || isGoogleAuthExpired || (hasSomethingToSay && !isLossTooShortToShow) {
            hostsTransientStatusBanner(conn: conn)
                .padding(.bottom, untilNextSection)
        }

        // 1. Hosts Section Eyebrow
        PocketIonSectionEyebrow(PocketIonWords.computers(lang)) {
            HostsRefreshButton(store: store, lang: lang)
        }

        // 2. Unified Grouped Hosts Card (Board 124 1:1)
        PocketIonGroupedCard {
            if displayedHosts.isEmpty && !store.isCloudOnlyConnected && !store.isVerificationMode {
                PocketIonListRow(
                    leading: .badge(systemName: "qrcode", slot: .neutral),
                    title: PocketIonWords.notConnected(lang),
                    subtitle: RemoteControlPairingGuide.fullPath
                )
                .accessibilityElement(children: .ignore)
                .accessibilityLabel(
                    "\(PocketIonWords.notConnected(lang)), \(RemoteControlPairingGuide.spoken(RemoteControlPairingGuide.fullPath))"
                )
            } else {
                let allSortedHosts = displayedHosts
                let selectedLocalId: String? = {
                    guard !isCloudSelected else { return nil }
                    if case let .localHost(filterId, _) = store.selectedHostScope {
                        return filterId
                    }
                    return store.activeHost.instanceId
                }()
                let hostSlice = RelayInstanceInfo.partitionCollapsed(
                    allSortedHosts,
                    showAll: showAllHosts,
                    mustIncludeUuid: selectedLocalId
                )
                let hosts = hostSlice.visible
                ForEach(Array(hosts.enumerated()), id: \.element.id) { idx, inst in
                    let isSelected = isLocalHostSelected(inst, isCloudSelected: isCloudSelected)
                    let nextIsSelected: Bool = (idx + 1 < hosts.count)
                        ? isLocalHostSelected(hosts[idx + 1], isCloudSelected: isCloudSelected)
                        : (hostSlice.canCollapse ? false : isCloudSelected)
                    hostGroupedRow(inst: inst, isSelected: isSelected)
                    PocketIonInsetDivider(isHidden: isSelected || nextIsSelected)
                }

                if hostSlice.canCollapse {
                    Button {
                        withAnimation(AntigravityMotion.disclosure(reduceMotion: reduceMotion)) {
                            showAllHosts.toggle()
                        }
                    } label: {
                        HStack(spacing: PocketIonSpacing.s6) {
                            Text(
                                showAllHosts
                                    ? lang.t("Show less", "收起离线电脑")
                                    : lang.t("Show all (\(hostSlice.totalCount))", "显示全部 (\(hostSlice.totalCount))")
                            )
                            .pocketIonFont(.footnote, maxPointSize: PocketIonRowText.subtitle)
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                            Image(systemName: showAllHosts ? "chevron.up" : "chevron.down")
                                .font(.system(size: PocketIonMetrics.IconSize.inline, weight: .semibold))
                                .foregroundStyle(AntigravityTheme.inkMuted)
                            Spacer(minLength: 0)
                        }
                        .padding(.horizontal, PocketIonSpacing.s16)
                        .padding(.vertical, PocketIonSpacing.s12)
                        .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .accessibilityIdentifier("btn-toggle-all-hosts")
                    PocketIonInsetDivider(isHidden: isCloudSelected)
                }

                // Antigravity Cloud Row (Board 124)
                Button {
                    if !isCloudSelected { AntigravityHaptics.changed() }
                    withAnimation(AntigravityMotion.selectionPill(reduceMotion: reduceMotion)) {
                        store.selectHostScope(.antigravityCloud)
                    }
                } label: {
                    let cloudStatus = store.shownHostStatus(for: .antigravityCloud)
                    let cloudSubtitle: String = {
                        switch cloudStatus.reason {
                        case .noNetwork: return PocketIonWords.noNetwork(lang)
                        case .signIn: return PocketIonWords.signInNeeded(lang)
                        case .none, .reconnecting: break
                        }
                        if cloudStatus.state == .offline, store.activeHost.channel == .cloudRelay {
                            return PocketIonWords.offline(lang)
                        }
                        return cloudStatus.hostStatusWord(lang) ?? PocketIonWords.online(lang)
                    }()
                    PocketIonListRow(
                        leading: .badge(systemName: "cloud.fill", slot: cloudStatus.hostStatusSlot()),
                        title: PocketIonWords.cloud(lang),
                        subtitle: cloudSubtitle
                    ) {
                        if isCloudSelected {
                            Image(systemName: "checkmark")
                                .font(.system(size: PocketIonMetrics.IconSize.inline + 1, weight: .semibold))
                                .foregroundStyle(AntigravityTheme.inkReading)
                        }
                    }
                    .pocketIonSelectableRowBackground(isSelected: isCloudSelected)
                }
                .buttonStyle(.plain)
                .accessibilityIdentifier("settings-host-cloud")
                .accessibilityAddTraits(isCloudSelected ? [.isSelected] : [])
            }
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("qr-viewfinder")
        .pocketIonAlert(
            $pendingDeleteHost,
            language: lang,
            words: {
                .removeComputer(
                    name: $0.name,
                    isPaired: store.directHost(instanceId: $0.uuid) != nil,
                    language: lang
                )
            },
            onConfirm: { target in
                if store.isVerificationMode {
                    deletedVerificationHostIds.insert(target.uuid)
                }
                Task {
                    await store.deleteOfflineHost(instanceUuid: target.uuid)
                }
            }
        )

        // 3. Actions Grouped Card: Scan New QR + Connection Diagnostics
        PocketIonGroupedCard {
            Button {
                presentModalSheet(.qrScanner)
            } label: {
                PocketIonListRow(
                    leading: .badge(systemName: "qrcode", slot: .neutral),
                    title: lang.t("Scan new QR", "扫描新二维码"),
                    subtitle: lang.t("Pair another computer", "配对另一台电脑"),
                    showsChevron: true
                )
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier("btn-scan-new-qr")

            PocketIonInsetDivider()

            Button {
                withAnimation(AntigravityMotion.disclosure(reduceMotion: reduceMotion)) {
                    isDiagnosticsExpanded.toggle()
                }
            } label: {
                let diagnosticsSubtitle: String = {
                    if store.isUsingShortPollingFallback {
                        return lang.t("Using a slower connection · Tap to inspect", "正在使用较慢的连接 · 点击查看")
                    }
                    let report = store.connectionDiagnosticsReport().trimmingCharacters(in: .whitespacesAndNewlines)
                    return report.isEmpty
                        ? PocketIonWords.noConnectionEvents(lang)
                        : lang.t("Tap to inspect recent events", "点击查看近期连接事件")
                }()
                PocketIonListRow(
                    leading: .badge(systemName: "info.circle.fill", slot: .neutral),
                    title: lang.t("Connection diagnostics", "连接诊断"),
                    subtitle: diagnosticsSubtitle,
                    showsChevron: !isDiagnosticsExpanded
                ) {
                    if isDiagnosticsExpanded {
                        Image(systemName: "chevron.down")
                            .font(.system(size: PocketIonMetrics.IconSize.inline - 2, weight: .semibold))
                            .foregroundStyle(AntigravityTheme.inkMuted)
                    }
                }
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier("btn-connection-diagnostics-toggle")

            if isDiagnosticsExpanded {
                VStack(alignment: .leading, spacing: PocketIonSpacing.s8) {
                    let report = store.connectionDiagnosticsReport()
                    Text(report.isEmpty ? PocketIonWords.noConnectionEvents(lang) : report)
                        .pocketIonFont(.monoSmall, maxPointSize: 14)
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .textSelection(.enabled)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .padding(PocketIonSpacing.s12)
                        .background(
                            RoundedRectangle(cornerRadius: PocketIonRadii.codeBlock, style: .continuous)
                                .fill(AntigravityTheme.surfaceCode)
                        )
                        .accessibilityIdentifier("connection-diagnostics-report")

                    HStack {
                        if isOfflinePaired && !isGoogleAuthExpired {
                            PocketIonCapsuleButton(
                                PocketIonWords.reconnect(lang),
                                systemImage: "arrow.clockwise",
                                role: .secondary,
                                size: .compact,
                                accessibilityIdentifier: "btn-retry-connection"
                            ) {
                                Task { await store.reconnectNow(userInitiated: true) }
                            }
                        }
                        Spacer(minLength: 0)
                        PocketIonCapsuleButton(
                            didCopyDiagnostics ? lang.t("Copied", "已复制") : lang.t("Copy report", "复制诊断报告"),
                            systemImage: didCopyDiagnostics ? "checkmark" : "doc.on.doc",
                            role: .secondary,
                            size: .compact,
                            accessibilityIdentifier: "btn-copy-connection-diagnostics"
                        ) {
                            #if canImport(UIKit)
                            UIPasteboard.general.string = report
                            #endif
                            didCopyDiagnostics = true
                            Task {
                                try? await Task.sleep(nanoseconds: 1_500_000_000)
                                didCopyDiagnostics = false
                            }
                        }
                    }
                }
                .padding(.horizontal, PocketIonSpacing.s16)
                .padding(.bottom, PocketIonSpacing.s16)
                .transition(.opacity)
            }
        }
        .padding(.top, untilNextSection)

        // 4. Sign Out & Disconnect Full-Width Destructive Capsule CTA (Board 124)
        if store.hasPairedBackend || store.isLiveBackendConnected || store.isVerificationMode {
            PocketIonCapsuleButton(
                store.isInteractiveDemoMode
                    ? lang.t("Exit offline demo mode", "退出离线演示模式")
                    : lang.t("Sign out & disconnect", "退出登录并断开连接"),
                role: .destructive,
                size: .large,
                isFullWidth: true,
                accessibilityIdentifier: "btn-disconnect-host"
            ) {
                Task {
                    if store.isInteractiveDemoMode {
                        await store.exitInteractiveDemoMode()
                    } else {
                        await CloudRelayCookieExtractor.clearGoogleCookies()
                        await store.disconnectBackendAndClearKeychain()
                    }
                }
            }
            .padding(.top, untilNextSection)
        }
    }

    private func isLocalHostSelected(_ inst: RelayInstanceInfo, isCloudSelected: Bool) -> Bool {
        guard !isCloudSelected else { return false }
        if case let .localHost(filterId, _) = store.selectedHostScope {
            return filterId == inst.uuid
        }
        return store.activeHost.instanceId == inst.uuid
    }

    @ViewBuilder
    private func hostGroupedRow(inst: RelayInstanceInfo, isSelected: Bool) -> some View {
        let shown: HostStatusShown = store.isVerificationMode
            ? HostStatusShown(inst.status.isReachable ? .online : .offline)
            : store.shownHostStatus(for: .localHost(id: inst.uuid, name: inst.name))
        let isInstOnline = shown.state != .offline
        let statusWord = shown.hostStatusWord(lang)
        let isRefreshingThisHost = store.isRefreshingHost(instanceId: inst.uuid, hostname: inst.name)
        let isDeletingThisHost = store.deletingHostIds.contains(inst.uuid)
        // What is shown can be behind what is known. A computer that is back already must not be removed.
        let isGone = store.isVerificationMode || store.displaySyncState(for: .localHost(id: inst.uuid, name: inst.name)) == .unavailable
        let isRemovable = !isInstOnline && isGone && !isDeletingThisHost && store.canRemoveOfflineHost(instanceId: inst.uuid)
        let isDesktopMac = inst.name.lowercased().contains("imac")
        let hostLeading: PocketIonRowLeading = isDesktopMac
            ? .badge(systemName: "desktopcomputer", slot: shown.hostStatusSlot())
            : .badge(glyph: .laptop, slot: shown.hostStatusSlot())
        let subtitle: String = isDeletingThisHost
            ? lang.t("Removing…", "正在移除…")
            : (isInstOnline
                ? statusWord ?? PocketIonWords.online(lang)
                : PocketIonWords.offlineConnect(lang))

        HStack(spacing: 0) {
            Button {
                if !isSelected { AntigravityHaptics.changed() }
                if store.isVerificationMode {
                    withAnimation(AntigravityMotion.selectionPill(reduceMotion: reduceMotion)) {
                        store.selectHostScope(.localHost(id: inst.uuid, name: inst.name))
                    }
                } else {
                    Task {
                        let connected: Bool
                        if let directHost = store.directHost(instanceId: inst.uuid) {
                            connected = await store.switchActiveHost(directHost)
                        } else {
                            connected = await store.switchToRelayInstance(inst)
                        }
                        if connected || (store.hasPairedBackend && store.activeHost.instanceId == inst.uuid) {
                            onConnected?()
                        }
                    }
                }
            } label: {
                PocketIonListRow(
                    leading: hostLeading,
                    title: PocketIonComputerWords.label(inst.name, lang),
                    subtitle: subtitle
                ) {
                    if isDeletingThisHost || isRefreshingThisHost {
                        PocketIonRingSpinner(
                            isLoading: true,
                            size: PocketIonSpec.Ring.row,
                            tint: AntigravityTheme.brandRingStroke
                        )
                    } else if isSelected {
                        Image(systemName: "checkmark")
                            .font(.system(size: PocketIonMetrics.IconSize.inline + 1, weight: .semibold))
                            .foregroundStyle(AntigravityTheme.inkReading)
                    }
                }
            }
            .buttonStyle(.plain)
            .disabled(isDeletingThisHost)
            .accessibilityIdentifier("settings-host-\(inst.uuid)")
            .accessibilityAddTraits(isSelected ? [.isSelected] : [])

            if isRemovable {
                Button {
                    pendingDeleteHost = inst
                } label: {
                    Image(systemName: "trash")
                        .font(.system(size: PocketIonMetrics.IconSize.badge, weight: .medium))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .frame(width: 44, height: 44)
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .padding(.trailing, PocketIonSpacing.s6)
                .accessibilityLabel(PocketIonWords.removeWhat(PocketIonComputerWords.label(inst.name, lang), lang))
                .accessibilityIdentifier("btn-delete-host-\(inst.uuid)")
            }
        }
        .pocketIonSelectableRowBackground(isSelected: isSelected)
        .contentShape(
            .contextMenuPreview,
            RoundedRectangle(cornerRadius: PocketIonRadii.card, style: .continuous)
        )
        .contextMenu {
            if isRemovable {
                Button(role: .destructive) {
                    pendingDeleteHost = inst
                } label: {
                    Label(lang.t("Remove computer", "移除电脑"), systemImage: "trash")
                }
            }
        } preview: {
            CompactContextPreviewCard(
                title: inst.name,
                subtitle: subtitle,
                systemImage: isDesktopMac ? "desktopcomputer" : "laptopcomputer",
                accentSlot: shown.hostStatusSlot()
            )
        }
    }

    /// What the banner says, and why where that adds something.
    private func bannerWords(
        isDemoMode: Bool,
        isGoogleAuthExpired: Bool,
        isOfflinePaired: Bool
    ) -> (title: String, detail: String?) {
        let computer = store.selectedComputerName
        if store.isSwitchingHost { return (lang.t("Switching computer…", "正在切换电脑…"), nil) }
        if store.isConnectingToBackend { return (PocketIonComputerWords.connectingTo(computer, lang), nil) }
        if isDemoMode { return (lang.t("Offline demo mode", "离线演示模式"), nil) }
        if isGoogleAuthExpired {
            return (
                lang.t("Google sign-in expired", "Google 登录已过期"),
                lang.t("Sign in with Google again to restore sync", "请重新登录 Google 以恢复同步")
            )
        }
        let reason = store.connectionErrorReason(lang)
        guard isOfflinePaired, store.isDeviceNetworkReachable else { return (reason, nil) }
        let saysTheSame = reason == PocketIonComputerWords.isOffline(nil, lang)
        return (PocketIonComputerWords.isOffline(computer, lang), saysTheSame ? nil : reason)
    }

    @ViewBuilder
    private func hostsTransientStatusBanner(
        conn: (
            isDemoMode: Bool,
            isNoInternet: Bool,
            isOnlineConnected: Bool,
            isCloudOnlyOnline: Bool,
            isOfflinePaired: Bool,
            isGoogleAuthExpired: Bool,
            isUnpaired: Bool,
            heroSlot: PocketIonAccentSlot
        )
    ) -> some View {
        let slot: PocketIonAccentSlot = (conn.isGoogleAuthExpired || store.connectionErrorText != nil) ? .coral : .ionBlue
        let words = bannerWords(
            isDemoMode: conn.isDemoMode,
            isGoogleAuthExpired: conn.isGoogleAuthExpired,
            isOfflinePaired: conn.isOfflinePaired
        )
        VStack(alignment: .leading, spacing: PocketIonSpacing.s8) {
            HStack(spacing: PocketIonSpacing.s8) {
                if store.isConnectingToBackend || store.isSwitchingHost {
                    PocketIonRingSpinner(
                        isLoading: true,
                        size: PocketIonSpec.Ring.inline,
                        tint: slot.glyphColor
                    )
                } else {
                    Image(systemName: conn.isGoogleAuthExpired ? "person.crop.circle.badge.exclamationmark" : "exclamationmark.triangle.fill")
                        .font(.system(size: PocketIonMetrics.IconSize.badge, weight: .semibold))
                        .foregroundStyle(slot.glyphColor)
                }

                VStack(alignment: .leading, spacing: PocketIonSpacing.s2) {
                    Text(words.title)
                        .pocketIonFont(.subheadSemibold, maxPointSize: PocketIonRowText.title)
                        .foregroundStyle(AntigravityTheme.inkReading)

                    if let detail = words.detail {
                        Text(detail)
                            .pocketIonFont(.footnote, maxPointSize: PocketIonRowText.subtitle)
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                            .fixedSize(horizontal: false, vertical: true)
                    }
                }
                Spacer(minLength: 0)
            }

            if store.isConnectingToBackend || store.isSwitchingHost {
                PocketIonCapsuleButton(
                    PocketIonWords.cancel(lang),
                    role: .secondary,
                    size: .compact,
                    isFullWidth: true,
                    accessibilityIdentifier: "btn-cancel-connecting"
                ) {
                    store.cancelPendingConnectionAttempt()
                }
            } else if conn.isGoogleAuthExpired {
                PocketIonCapsuleButton(
                    PocketIonWords.signInToGoogle(lang),
                    role: .prominent,
                    size: .regular,
                    isFullWidth: true,
                    accessibilityIdentifier: "btn-settings-google-reauth"
                ) {
                    let targetURL = store.lastScannedRelayURL.isEmpty
                        ? store.activeHost.endpointURL.absoluteString
                        : store.lastScannedRelayURL
                    pendingRelayURL = targetURL
                    presentModalSheet(.googleSignIn)
                }
            } else if conn.isDemoMode {
                PocketIonCapsuleButton(
                    PocketIonWords.exitDemo(lang),
                    role: .prominent,
                    size: .regular,
                    isFullWidth: true,
                    accessibilityIdentifier: "btn-settings-exit-demo"
                ) {
                    Task { await store.exitInteractiveDemoMode() }
                }
            }
        }
        .padding(PocketIonSpacing.s16)
        .background(
            RoundedRectangle(cornerRadius: PocketIonRadii.card, style: .continuous)
                .fill(slot.softCarrierFill)
        )
        .overlay(
            RoundedRectangle(cornerRadius: PocketIonRadii.card, style: .continuous)
                .strokeBorder(slot.swatchColor.opacity(0.28), lineWidth: 1)
        )
    }

    // MARK: - Board 125: Permissions (`v2-ios-settings-permissions.png` — Clean Scope Switching)

    @ViewBuilder
    private var permissionsSubpageContent: some View {
        if currentConnectionSnapshot.isUnpaired {
            PocketIonStateCard(
                systemImage: "checkmark.shield.fill",
                slot: .neutral,
                title: PocketIonWords.notConnected(lang),
                message: PocketIonWords.permissionsNeedPairing(lang),
                actionTitle: PocketIonWords.scanQrCode(lang),
                actionIdentifier: "btn-permissions-scan-qr"
            ) {
                presentModalSheet(.qrScanner)
            }
            .accessibilityIdentifier("permissions-unpaired-state")
        } else {
            let isRemoteTab = selectedPermissionsScopeRemote
            let selectedPreset = store.permissionPreset(isRemote: isRemoteTab)
            let presets = AgentPermissionPreset.availablePresets(isRemote: isRemoteTab)
            let defaultPreset = AgentPermissionPreset.defaultPreset(isRemote: isRemoteTab)
            let isLivePaired = !store.isVerificationMode && !store.isInteractiveDemoMode && (store.hasPairedBackend || store.isLiveBackendConnected)
            let onlineDesktop = store.resolveOnlineDesktopTargetForPermissions()
            let isHostOnlineForSync = !isLivePaired || onlineDesktop != nil
            let isUpdating = store.isSyncingPermissions || (isRemoteTab ? store.isUpdatingRemotePermission : store.isUpdatingLocalPermission)
            let syncedHostName = store.syncedPermissionHostName ?? onlineDesktop?.hostName ?? store.activeHost.hostname

            let topSubtitle: String = {
                if isLivePaired && !isHostOnlineForSync {
                    return PocketIonComputerWords.fill(
                        lang.t("{name} is offline · Connect to sync", "{name} 已离线 · 连接后同步"),
                        syncedHostName,
                        lang
                    )
                }
                if isUpdating {
                    return PocketIonComputerWords.fill(lang.t("Syncing with {name}…", "正在与 {name} 同步…"), syncedHostName, lang)
                }
                return PocketIonComputerWords.fill(
                    lang.t("Synced with {name} · default for new conversations", "已与 {name} 同步 · 新对话默认策略"),
                    syncedHostName,
                    lang
                )
            }()

            Text(topSubtitle)
                .pocketIonFont(.footnote, maxPointSize: PocketIonRowText.subtitle)
                .foregroundStyle(isLivePaired && !isHostOnlineForSync ? PocketIonAccentSlot.amber.textColor : AntigravityTheme.inkSecondary)

            AntigravitySegmentedPill(
                options: PermissionScopeTab.allCases,
                selected: isRemoteTab ? .cloud : .local,
                minItemHeight: 32,
                cornerRadius: PocketIonSpec.Sheet.tabs / 2,
                label: { tab in
                    tab == .local
                        ? PocketIonWords.thisComputer(lang)
                        : PocketIonWords.cloud(lang)
                },
                accessibilityId: { tab in
                    tab == .local ? "settings-permissions-scope-local" : "settings-permissions-scope-remote"
                },
                onSelect: { tab in
                    selectedPermissionsScopeRemote = (tab == .cloud)
                }
            )

            PocketIonGroupedCard {
                ForEach(Array(presets.enumerated()), id: \.element.id) { idx, preset in
                    let isSelected = (selectedPreset == preset)

                    Button {
                        if !isSelected { AntigravityHaptics.changed() }
                        Task {
                            _ = await store.updateGlobalPermissionPreset(preset, isRemote: isRemoteTab)
                        }
                    } label: {
                        PermissionPresetRow(preset: preset, isSelected: isSelected, isDefault: preset == defaultPreset)
                    }
                    .buttonStyle(.plain)
                    .accessibilityIdentifier(PocketIonAccessibilityID.Settings.permissionPreset(preset.rawValue, isRemote: isRemoteTab))
                    .accessibilityAddTraits(isSelected ? [.isSelected] : [])

                    if idx < presets.count - 1 {
                        PocketIonInsetDivider()
                    }
                }
            }
            .opacity(isLivePaired && !isHostOnlineForSync ? 0.62 : 1.0)
            .accessibilityElement(children: .contain)
            .accessibilityIdentifier("card-default-permissions")

            if let syncError = store.permissionSyncError, !syncError.isEmpty {
                HStack(alignment: .center, spacing: PocketIonSpacing.s8) {
                    Image(systemName: "exclamationmark.triangle.fill")
                        .font(.system(size: PocketIonMetrics.IconSize.inline))
                        .foregroundStyle(PocketIonAccentSlot.amber.glyphColor)
                    Text(syncError)
                        .pocketIonFont(.caption1, maxPointSize: PocketIonRowText.caption)
                        .foregroundStyle(PocketIonAccentSlot.amber.textColor)
                        .fixedSize(horizontal: false, vertical: true)
                    Spacer(minLength: PocketIonSpacing.s4)
                    if isHostOnlineForSync {
                        Button {
                            Task { await store.refreshPermissionSettings() }
                        } label: {
                            Text(PocketIonWords.retry(lang))
                                .pocketIonFont(.footnoteSemibold, maxPointSize: PocketIonRowText.subtitle)
                                .foregroundStyle(PocketIonAccentSlot.ionBlue.textColor)
                        }
                        .buttonStyle(.plain)
                    }
                }
                .padding(.horizontal, PocketIonSpacing.s12)
                .padding(.vertical, PocketIonSpacing.s12)
                .background(
                    RoundedRectangle(cornerRadius: PocketIonRadii.codeBlock, style: .continuous)
                        .fill(PocketIonAccentSlot.amber.softCarrierFill)
                )
                .accessibilityIdentifier("settings-permissions-sync-error")
            }

            Text(
                PocketIonComputerWords.fill(
                    lang.t(
                        "Auto runs only on your own computer. Changing this here also changes Antigravity on {name}.",
                        "Auto 仅在你自己的电脑上可用。在此更改会同步更新 {name} 上的 Antigravity 设置。"
                    ),
                    syncedHostName,
                    lang
                )
            )
            .pocketIonFont(.footnote, maxPointSize: PocketIonRowText.subtitle)
            .foregroundStyle(AntigravityTheme.inkSecondary)
        }
    }

    // MARK: - Board 126: Appearance (`v2-ios-settings-appearance.png`)

    private var appearanceSubpageContent: some View {
        let currentMode = store.appearancePreferences.appearanceMode
        let orderedModes: [AppAppearanceMode] = [.system, .light, .dark]

        return VStack(alignment: .leading, spacing: PocketIonSpacing.s12) {
            // 3 Tall Theme Preview Cards (`System | Light | Dark` per Board 126)
            HStack(spacing: PocketIonSpacing.s8) {
                ForEach(orderedModes) { mode in
                    let isSelected = (currentMode == mode)
                    Button {
                        if !isSelected { AntigravityHaptics.changed() }
                        withAnimation(AntigravityMotion.selectionPill(reduceMotion: reduceMotion)) {
                            store.setAppearanceMode(mode)
                        }
                    } label: {
                        VStack(spacing: PocketIonSpacing.s8) {
                            appearanceLargePreviewCard(for: mode, isSelected: isSelected)

                            Text(mode.localizedTitle(for: lang))
                                .pocketIonFont(.subheadSemibold, maxPointSize: 18)
                                .foregroundStyle(AntigravityTheme.inkReading)
                                .lineLimit(1)

                            Group {
                                if isSelected {
                                    Image(systemName: "checkmark")
                                        .font(.system(size: PocketIonMetrics.IconSize.inline + 1, weight: .semibold))
                                        .foregroundStyle(AntigravityTheme.inkReading)
                                } else {
                                    Color.clear
                                }
                            }
                            .frame(height: 18)
                        }
                        .frame(maxWidth: .infinity)
                        .contentShape(Rectangle())
                    }
                    .buttonStyle(.pocketIonRow)
                    .accessibilityIdentifier(appearanceModeAccessibilityId(for: mode))
                    .accessibilityAddTraits(isSelected ? [.isSelected] : [])
                    .accessibilityValue(isSelected ? "selected" : "unselected")
                }
            }
            .accessibilityElement(children: .contain)
            .accessibilityIdentifier(PocketIonAccessibilityID.Settings.appearanceCard)

            Text(
                lang.t(
                    "Follow iOS or lock Dark / Light mode. Obsidian (dark) and Ion Porcelain (light) share the same accent slots.",
                    "跟随系统或锁定深色 / 浅色模式。Obsidian（深色）与 Ion Porcelain（浅色）使用同一套强调色。"
                )
            )
            .pocketIonFont(.footnote, maxPointSize: PocketIonRowText.subtitle)
            .foregroundStyle(AntigravityTheme.inkSecondary)
        }
    }

    private func paletteColor(_ rgb: PocketIonPalette.RGB) -> Color {
        rgb.swiftUIColor
    }

    @ViewBuilder
    private func appearanceLargePreviewCard(for mode: AppAppearanceMode, isSelected: Bool) -> some View {
        let shape = RoundedRectangle(cornerRadius: PocketIonRadii.card, style: .continuous)
        let darkCanvas = paletteColor(PocketIonPalette.canvasDark)
        let darkBubble = paletteColor(PocketIonPalette.bubbleDark)
        let darkInk = paletteColor(PocketIonPalette.inkDark)
        let lightCanvas = paletteColor(PocketIonPalette.canvasLight)
        let lightCard = paletteColor(PocketIonPalette.cardLight)
        let lightInk = paletteColor(PocketIonPalette.inkLight)

        let headerBarColor: Color = {
            switch mode {
            case .system: return AntigravityTheme.inkSecondary
            case .light: return lightInk
            case .dark: return darkInk
            }
        }()
        let blockFill: Color = {
            switch mode {
            case .system: return AntigravityTheme.inkMuted.opacity(0.35)
            case .light: return lightCard
            case .dark: return darkBubble
            }
        }()

        ZStack {
            switch mode {
            case .system:
                HStack(spacing: 0) {
                    lightCanvas
                    darkCanvas
                }
            case .light:
                lightCanvas
            case .dark:
                darkCanvas
            }

            VStack(alignment: .leading, spacing: PocketIonSpacing.s6) {
                Capsule()
                    .fill(headerBarColor)
                    .frame(maxWidth: .infinity)
                    .scaleEffect(x: 0.60, y: 1.0, anchor: .leading)
                    .frame(height: 10)

                // ui-standard-allow: ios-radius miniature theme preview drawing
                RoundedRectangle(cornerRadius: 9, style: .continuous)
                    .fill(blockFill)
                    .frame(height: 30)

                // ui-standard-allow: ios-radius miniature theme preview drawing
                RoundedRectangle(cornerRadius: 9, style: .continuous)
                    .fill(blockFill)
                    .frame(height: 30)

                Spacer(minLength: 0)

                Capsule()
                    .fill(blockFill)
                    .frame(height: 22)
            }
            .padding(.horizontal, PocketIonSpacing.s12)
            .padding(.vertical, PocketIonSpacing.s12)
        }
        .frame(height: 150)
        .clipShape(shape)
        .overlay(
            shape.strokeBorder(
                isSelected ? AntigravityTheme.inkReading : AntigravityTheme.cardBorder,
                lineWidth: isSelected ? 2 : 1
            )
        )
    }

    private func appearanceModeAccessibilityId(for mode: AppAppearanceMode) -> String {
        switch mode {
        case .system: return PocketIonAccessibilityID.Settings.appearanceSystem
        case .dark: return PocketIonAccessibilityID.Settings.appearanceDark
        case .light: return PocketIonAccessibilityID.Settings.appearanceLight
        }
    }

    // MARK: - Board 127: Notifications & Live Progress (`v2-ios-settings-notifications.png`)

    private var notificationsSubpageContent: some View {
        let alertsEnabled = store.appearancePreferences.notificationsEnabled

        return VStack(alignment: .leading, spacing: PocketIonSpacing.sectionGap) {
            // 1. Alerts Card
            PocketIonGroupedCard {
                PocketIonListRow(
                    leading: .badge(systemName: "bell.fill", slot: .coral),
                    title: lang.t("Approvals & results", "审批与完成提醒"),
                    subtitle: lang.t("Needs you, finished, or failed", "需要确认、运行完成或失败时提醒"),
                    subtitleLineLimit: 2
                ) {
                    Toggle("", isOn: $store.appearancePreferences.notificationsEnabled)
                        .labelsHidden()
                        .tint(AntigravityTheme.switchOn)
                        .accessibilityLabel(lang.t("Approvals and results", "审批与完成提醒"))
                        .accessibilityIdentifier("toggle-notifications-enabled")
                        .onChange(of: store.appearancePreferences.notificationsEnabled) { _, _ in
                            AntigravityHaptics.changed()
                            store.saveAppearancePreferences()
                            NotificationCoordinator.shared.requestAuthorizationIfNeeded(preferences: store.appearancePreferences)
                        }
                }

                PocketIonInsetDivider()

                PocketIonListRow(
                    leading: .badge(systemName: "bell.fill", slot: .neutral),
                    title: lang.t("Quiet on manual stop", "手动停止时不提醒"),
                    subtitle: lang.t("Skip alert when you stop a run yourself", "由你主动停止运行时不发送提醒"),
                    subtitleLineLimit: 2
                ) {
                    Toggle("", isOn: $store.appearancePreferences.suppressManualStopNotification)
                        .labelsHidden()
                        .tint(AntigravityTheme.switchOn)
                        .disabled(!alertsEnabled)
                        .accessibilityLabel(lang.t("Quiet on manual stop", "手动停止时不提醒"))
                        .accessibilityIdentifier("toggle-notifications-suppress-manual-stop")
                        .onChange(of: store.appearancePreferences.suppressManualStopNotification) { _, _ in
                            AntigravityHaptics.changed()
                            store.saveAppearancePreferences()
                        }
                }
                .opacity(alertsEnabled ? 1.0 : 0.45)
            }
            .accessibilityElement(children: .contain)
            .accessibilityIdentifier("card-notifications-preferences")

            // 2. Live Progress Card (Shared App Group UserDefaults synced with PocketIonLiveActivity)
            PocketIonPageSection(lang.t("Live progress", "实时进度")) {
                PocketIonGroupedCard {
                    PocketIonListRow(
                        leading: .custom(
                            AnyView(
                                AntigravityIconBadge(slot: .neutral) {
                                    AntigravityBrandMark(size: 16)
                                }
                            )
                        ),
                        title: lang.t("Live Activities", "实时活动"),
                        subtitle: lang.t("Lock Screen & Dynamic Island", "锁屏与灵动岛实时进度"),
                        subtitleLineLimit: 2
                    ) {
                        Toggle(
                            "",
                            isOn: Binding(
                                get: { liveActivitiesEnabled },
                                set: { next in
                                    AntigravityHaptics.changed()
                                    liveActivitiesEnabled = next
                                    LiveActivitySettingsStorage.setLiveActivitiesEnabled(next)
                                    store.appearancePreferences.liveUpdatesEnabled = next
                                    store.saveAppearancePreferences()
                                }
                            )
                        )
                        .labelsHidden()
                        .tint(AntigravityTheme.switchOn)
                        .accessibilityLabel(lang.t("Live Activities", "实时活动"))
                        .accessibilityIdentifier("toggle-live-activities-enabled")
                    }

                    PocketIonInsetDivider()

                    PocketIonListRow(
                        leading: .custom(
                            AnyView(
                                AntigravityIconBadge(slot: .neutral) {
                                    AntigravityBrandMark(size: 16)
                                }
                            )
                        ),
                        title: lang.t("Show commands", "灵动岛显示命令"),
                        subtitle: lang.t("Dynamic Island only, never Lock Screen", "仅在灵动岛显示，锁屏始终隐藏"),
                        subtitleLineLimit: 2
                    ) {
                        Toggle(
                            "",
                            isOn: Binding(
                                get: { showCommandInDynamicIsland },
                                set: { next in
                                    AntigravityHaptics.changed()
                                    showCommandInDynamicIsland = next
                                    LiveActivitySettingsStorage.setShowCommandInIslandEnabled(next)
                                }
                            )
                        )
                        .labelsHidden()
                        .tint(AntigravityTheme.switchOn)
                        .disabled(!liveActivitiesEnabled)
                        .accessibilityLabel(lang.t("Show commands in Dynamic Island", "在灵动岛显示命令"))
                        .accessibilityIdentifier("toggle-live-activities-show-commands")
                    }
                    .opacity(liveActivitiesEnabled ? 1.0 : 0.45)
                }
            }
        }
    }

    // MARK: - Mid-Turn Messages Dedicated Subpage

    private var midTurnMessagesSubpageContent: some View {
        let selected = store.appearancePreferences.queuedMessageDeliveryStrategy == .nextInvocation
            ? MessageDeliveryStrategy.nextInvocation
            : MessageDeliveryStrategy.whenIdle
        let options: [(MessageDeliveryStrategy, String, PocketIonAccentSlot)] = [
            (.whenIdle, "clock.arrow.circlepath", .ionBlue),
            (.nextInvocation, "bolt.fill", .amber)
        ]

        return VStack(alignment: .leading, spacing: PocketIonSpacing.s12) {
            Text(
                lang.t(
                    "Default when you send while the agent is running. Long-press Send to pick the other one for a single message.",
                    "Agent 运行时发送追问的默认方式；长按发送按钮可为单条消息切换另一种方式。"
                )
            )
            .pocketIonFont(.footnote, maxPointSize: PocketIonRowText.subtitle)
            .foregroundStyle(AntigravityTheme.inkSecondary)

            PocketIonGroupedCard {
                ForEach(Array(options.enumerated()), id: \.element.0) { idx, entry in
                    let strategy = entry.0
                    let isSelected = (selected == strategy)
                    let nextIsSelected = (idx + 1 < options.count) && (selected == options[idx + 1].0)
                    Button {
                        if !isSelected { AntigravityHaptics.changed() }
                        withAnimation(AntigravityMotion.selectionPill(reduceMotion: reduceMotion)) {
                            store.appearancePreferences.queuedMessageDeliveryStrategy = strategy
                            store.saveAppearancePreferences()
                        }
                    } label: {
                        PocketIonListRow(
                            leading: .badge(systemName: entry.1, slot: entry.2),
                            title: strategy.localizedTitle(for: lang),
                            subtitle: strategy.localizedDescription(for: lang)
                        ) {
                            if isSelected {
                                Image(systemName: "checkmark")
                                    .font(.system(size: PocketIonMetrics.IconSize.inline + 1, weight: .semibold))
                                    .foregroundStyle(AntigravityTheme.inkReading)
                            }
                        }
                        .pocketIonSelectableRowBackground(isSelected: isSelected)
                    }
                    .buttonStyle(.plain)
                    .accessibilityIdentifier("option-midturn-\(strategy == .nextInvocation ? "steer" : "queue")")
                    .accessibilityAddTraits(isSelected ? [.isSelected] : [])

                    if idx < options.count - 1 {
                        PocketIonInsetDivider(isHidden: isSelected || nextIsSelected)
                    }
                }
            }
            .accessibilityElement(children: .contain)
            .accessibilityIdentifier("card-midturn-messages-preferences")
        }
    }

    // MARK: - Help & About Section (Boards 121–123)

    private func settingsVersionsRow(isUnpaired: Bool) -> some View {
        let assessment = store.desktopVersionCompatibility
        // Which version it needs is in the sheet; the app's own is in About.
        let subtitle = assessment.serverVersion.map { "Antigravity \($0)" }
            ?? lang.t("Antigravity version unknown", "Antigravity 版本未知")
        let statusLabel: String = {
            switch assessment.settingsStatus {
            case .compatible: return lang.t("Compatible", "兼容")
            case .updatePC: return PocketIonWords.update(lang)
            case .updateApp: return PocketIonWords.updateApp(lang)
            case .checkVersions: return lang.t("Check versions", "检查版本")
            }
        }()
        // Colour only when something on the computer is missing; a match is a plain fact.
        let statusStyle: PocketIonTypography.Style = assessment.settingsStatus == .compatible ? .subhead : .subheadSemibold
        let statusColor: Color = {
            switch assessment.settingsStatus {
            case .updatePC: return PocketIonAccentSlot.amber.textColor
            case .updateApp: return AntigravityTheme.inkReading
            case .compatible, .checkVersions: return AntigravityTheme.inkSecondary
            }
        }()
        return Button {
            presentModalSheet(.versionsGuide)
        } label: {
            if isUnpaired {
                PocketIonListRow(
                    leading: .badge(systemName: "info.circle.fill", slot: .neutral),
                    title: PocketIonWords.versions(lang),
                    subtitle: PocketIonWords.notConnected(lang),
                    showsChevron: true
                )
            } else {
                PocketIonListRow(
                    leading: .badge(systemName: "info.circle.fill", slot: .neutral),
                    title: PocketIonWords.versions(lang),
                    subtitle: subtitle,
                    showsChevron: true
                ) {
                    Text(statusLabel)
                        .pocketIonFont(statusStyle, maxPointSize: statusStyle.basePointSize * PocketIonRowText.largest)
                        .foregroundStyle(statusColor)
                        .lineLimit(1)
                }
            }
        }
        .buttonStyle(.plain)
        .opacity(isUnpaired ? 0.62 : 1.0)
        .accessibilityIdentifier("row-settings-versions")
    }

    private var settingsFeedbackEnvironment: FeedbackEnvironmentSnapshot {
        GitHubFeedbackService.currentEnvironmentSnapshot(for: store)
    }

    private var aboutPocketIonEntryCard: some View {
        let hasUpdate = store.latestAppUpdateResult?.isUpdateAvailable == true
        let githubService = GitHubFeedbackService.shared
        return PocketIonPageSection(lang.t("Help & about", "帮助与关于")) {
            PocketIonGroupedCard {
                settingsNavigationRow(
                    title: lang.t("Feedback", "问题反馈"),
                    value: "",
                    leading: .badge(glyph: .chat, slot: .cyan),
                    accessibilityId: "row-settings-feedback"
                ) {
                    presentModalSheet(.feedbackIssue)
                }

                if let handle = githubService.connectedHandle, githubService.isConnected {
                    PocketIonInsetDivider()
                    HStack(spacing: PocketIonSpacing.s12) {
                        AntigravityIconBadge(systemName: "person.crop.circle.badge.checkmark", slot: .emerald)
                        VStack(alignment: .leading, spacing: PocketIonSpacing.s2) {
                            Text(lang.t("GitHub account", "已连接 GitHub"))
                                .pocketIonFont(.subhead, maxPointSize: 16)
                                .fontWeight(.medium)
                                .foregroundStyle(AntigravityTheme.inkReading)
                            Text("@\(handle)")
                                .pocketIonFont(.caption1, maxPointSize: PocketIonRowText.caption)
                                .foregroundStyle(AntigravityTheme.inkSecondary)
                        }
                        Spacer()
                        PocketIonCapsuleButton(
                            lang.t("Disconnect", "断开"),
                            role: .destructive,
                            size: .compact,
                            accessibilityIdentifier: "btn-settings-github-disconnect"
                        ) {
                            githubService.disconnect()
                        }
                    }
                    .padding(.horizontal, PocketIonSpacing.s16)
                    .padding(.vertical, PocketIonSpacing.s12)
                }

                PocketIonInsetDivider()

                Button {
                    handleRateTap()
                } label: {
                    PocketIonListRow(
                        leading: .badge(systemName: "star.fill", slot: .amber),
                        title: lang.t("Rate PocketIon", "去评分"),
                        showsChevron: true,
                        minHeight: PocketIonSpacing.streamCardMinHeight
                    )
                }
                .buttonStyle(.plain)
                .accessibilityIdentifier("row-settings-rate")

                PocketIonInsetDivider()

                settingsNavigationRow(
                    title: lang.t("About PocketIon", "关于 PocketIon"),
                    value: "v\(appShortVersion)",
                    statusDotSlot: hasUpdate ? .ionBlue : nil,
                    leading: .custom(
                        AnyView(
                            AntigravityBrandMark(size: 16)
                                .frame(
                                    width: PocketIonMetrics.IconBadge.width,
                                    height: PocketIonMetrics.IconBadge.height
                                )
                                .background(Capsule().fill(AntigravityTheme.surfaceWell))
                                .overlay(Capsule().strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1))
                        )
                    ),
                    accessibilityId: "row-settings-about"
                ) {
                    if let onOpenAbout {
                        onOpenAbout()
                    } else {
                        isShowingAboutLocal = true
                    }
                }
            }
        }
    }

    private func handleRateTap() {
        let appStoreId = PocketIonAppMetadata.configuredAppStoreId()
        if let reviewURLString = PocketIonAppMetadata.appStoreReviewURLString(appStoreId: appStoreId),
           let url = URL(string: reviewURLString) {
            openURL(url)
            return
        }
        if distributionChannel == .iosAppStore {
            requestReview()
            return
        }
        presentModalSheet(.rateFallback)
    }

    private var rateFallbackSheet: some View {
        PocketIonModalSheet(.short, header: .title(PocketIonWords.enjoying(lang))) {
            VStack(spacing: PocketIonSpacing.s12) {
                AntigravityBrandAppIconView(size: 56, cornerRadius: PocketIonRadii.iconBadge)
                    .accessibilityHidden(true)

                Text(lang.t(
                    "PocketIon is currently in pre-release / TestFlight. You can support the open-source project with a Star on GitHub or try the system rating prompt.",
                    "PocketIon 目前处于预览 / TestFlight 阶段。欢迎在 GitHub 点亮 Star 支持开源项目，或唤起系统内评分窗口。"
                ))
                .pocketIonFont(.footnote)
                .foregroundStyle(AntigravityTheme.inkSecondary)
                .multilineTextAlignment(.center)
                .fixedSize(horizontal: false, vertical: true)
            }
            .frame(maxWidth: .infinity)
        } pinned: {
            VStack(spacing: PocketIonSpec.Distance.underTitle) {
                PocketIonSheetPinnedButton(
                    lang.t("Star PocketIon on GitHub", "前往 GitHub 点亮 Star"),
                    isFilled: true,
                    accessibilityIdentifier: "btn-about-rate-github"
                ) {
                    activeModalSheet = nil
                    if let url = URL(string: PocketIonAppMetadata.githubRepoURLString) {
                        openURL(url)
                    }
                }
                PocketIonSheetPinnedButton(
                    lang.t("In-app rating prompt", "唤起系统评分"),
                    accessibilityIdentifier: "btn-about-rate-storekit"
                ) {
                    activeModalSheet = nil
                    requestReview()
                }
            }
        }
        .accessibilityIdentifier("sheet-rate-pocketion")
    }

    @ViewBuilder
    private var settingsOverflowMenuActions: some View {
        if store.hasPairedBackend && !store.isVerificationMode && !store.isInteractiveDemoMode {
            Button {
                let report = store.connectionDiagnosticsReport()
                #if canImport(UIKit)
                UIPasteboard.general.string = report
                #endif
                didCopyDiagnostics = true
                Task {
                    try? await Task.sleep(nanoseconds: 1_500_000_000)
                    didCopyDiagnostics = false
                }
            } label: {
                Label(
                    lang.t("Copy diagnostics", "复制诊断信息"),
                    systemImage: "doc.on.doc"
                )
            }
            .accessibilityIdentifier("toolbar-settings-copy-diagnostics")
        }

        Button(role: .destructive) {
            Task {
                if store.isInteractiveDemoMode {
                    await store.exitInteractiveDemoMode()
                } else {
                    await CloudRelayCookieExtractor.clearGoogleCookies()
                    await store.disconnectBackendAndClearKeychain()
                }
            }
        } label: {
            Label(
                store.isInteractiveDemoMode
                    ? lang.t("Exit offline demo mode", "退出离线演示模式")
                    : lang.t("Sign out & disconnect", "退出登录并断开连接"),
                systemImage: "rectangle.portrait.and.arrow.right"
            )
        }
        .accessibilityIdentifier("toolbar-settings-disconnect")
    }

    // MARK: - Modal Sheet & Cloud Relay Auth Lifecycle (Preserved Invariants)

    private func presentModalSheet(_ sheet: PairingModalSheet) {
        onModalPresentationChanged?(true)
        activeModalSheet = sheet
    }

    private func handleModalSheetDismissed() {
        if pendingOpenQRScannerAfterSheetDismiss {
            pendingOpenQRScannerAfterSheetDismiss = false
            presentModalSheet(.qrScanner)
            return
        }
        if activeModalSheet == nil {
            onModalPresentationChanged?(false)
        }
        if let scanned = pendingScannedQRCode {
            pendingScannedQRCode = nil
            handleScannedQRValue(scanned)
            return
        }
        if let auth = pendingCloudSignInPayload {
            pendingCloudSignInPayload = nil
            completeCloudRelayAuthentication(auth)
        }
    }

    private func completeCloudRelayAuthentication(_ payload: PendingCloudSignInPayload) {
        let effectiveURL = RemoteHostInstance.resolveEffectiveRelayTarget(
            scannedInput: payload.targetRelayURL,
            webViewFinalURL: payload.finalURL
        )
        let activeStore = store
        let onConnectedCallback = onConnected
        Task {
            let ok = await activeStore.feelConnecting {
                await activeStore.connectCloudRelay(
                    relayURLString: effectiveURL,
                    sessionCookie: payload.cookieHeader,
                    authUser: payload.authUser,
                    relayApiKey: payload.relayApiKey,
                    ignoreCachedRelayApiKey: (payload.relayApiKey?.isEmpty == false)
                )
            }
            if ok { onConnectedCallback?() }
        }
    }

    private func handleScannedQRValue(_ raw: String) {
        let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return }
        store.connectionErrorText = nil
        if RemoteHostInstance.isDirectLANPairingURI(trimmed) {
            Task {
                let ok = await store.feelConnecting {
                    await store.connectWithPairingURI(trimmed, fallbackCookie: "")
                }
                if ok { onConnected?() }
            }
            return
        }
        pendingRelayURL = trimmed
        Task {
            await initiateCloudRelayConnection(targetInput: trimmed)
        }
    }

    private func initiateCloudRelayConnection(targetInput: String) async {
        let target = targetInput.trimmingCharacters(in: .whitespacesAndNewlines)
        let effectiveURL = target.isEmpty ? SAPISIDHashGenerator.defaultOrigin : target

        let alreadyExpired = store.connectionStatusText.contains("Expired")
            || (store.connectionErrorText?.lowercased().contains("unauthorized") ?? false)
        if alreadyExpired {
            presentModalSheet(.googleSignIn)
            return
        }

        // 1. Reuse existing saved Keychain Google session cookie if already signed in and not expired
        if let cached = await store.loadSavedSessionCookie(), !cached.cookie.isEmpty {
            let ok = await store.feelConnecting(asksToSignIn: true) {
                await store.connectCloudRelay(
                    relayURLString: effectiveURL,
                    sessionCookie: cached.cookie,
                    authUser: cached.authUser
                )
            }
            if ok {
                onConnected?()
                return
            }
            // If cached Google session expired (401/403) or Relay API key failed verification (400/403),
            // automatically present Google Sign-In so WebView captures fresh verified credentials.
            if CloudRelaySignInUXPolicy.shouldAutoPresentSignInAfterDirectRetryFailure(
                statusText: store.connectionStatusText,
                errorText: store.connectionErrorText
            ) {
                presentModalSheet(.googleSignIn)
            }
            return
        }

        // 2. First-time pairing -> automatically present Google Sign-In sheet (`WKWebView`)
        presentModalSheet(.googleSignIn)
    }
}

/// `Pull to refresh` over the list of computers. A tap does the same.
private struct HostsRefreshButton: View {
    let store: AntigravitySessionStore
    let lang: AppLanguage
    @State private var showsRing = false

    var body: some View {
        let isWorking = store.isRefreshingRelayHosts
        let title = PocketIonWords.pullToRefresh(lang)
        let touchShape = Rectangle().pocketIonTouchTarget(height: PocketIonTypography.Style.footnote.lineHeight)
        Button {
            guard WorkingButton.takesTaps(isEnabled: true, isWorking: isWorking) else { return }
            Task { await store.refreshAvailableRelayHosts(verifyEndToEnd: true) }
        } label: {
            PocketIonWorkingLabel(showsRing: showsRing, tint: AntigravityTheme.inkSecondary) {
                Text(title)
                    .pocketIonFont(.footnote, maxPointSize: PocketIonRowText.subtitle)
                    .foregroundStyle(AntigravityTheme.inkSecondary)
            }
            .contentShape(touchShape)
        }
        .buttonStyle(AntigravityTactileButtonStyle())
        .pocketIonWorking(isWorking, showsRing: $showsRing, touchShape: touchShape)
        .accessibilityLabel(title)
        .accessibilityIdentifier("btn-refresh-hosts")
    }
}
