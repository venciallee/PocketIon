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
    @Environment(\.antigravityDuoLayoutProfile) private var duoLayout
    @Environment(\.openURL) private var openURL
    @Environment(\.requestReview) private var requestReview
    @State private var pendingRelayURL: String = ""
    @State private var pendingScannedQRCode: String? = nil
    @State private var pendingCloudSignInPayload: PendingCloudSignInPayload? = nil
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
        let isNoInternet = !isDemoMode && store.hasPairedBackend && !store.isDeviceNetworkReachable
        let display = store.displaySyncState(for: store.selectedHostScope)
        let isCloudOnlyOnline = !store.isVerificationMode && store.selectedHostScope == .allHosts && store.isCloudOnlyConnected
        let isOnlineConnected = !isDemoMode && !isCloudOnlyOnline &&
            (store.isVerificationMode || ((store.hasPairedBackend || store.isLiveBackendConnected) && display != .unavailable))
        let isOfflinePaired = !store.isVerificationMode && store.hasPairedBackend && !isOnlineConnected && !isCloudOnlyOnline
        let isGoogleAuthExpired = !store.isConnectingToBackend
            && !store.isSwitchingHost
            && store.connectionLifecyclePhase != .connecting
            && store.activeHost.channel == .cloudRelay
            && (store.isCloudReauthRequired
                || store.connectionStatusText.contains("Expired")
                || (store.connectionErrorText?.lowercased().contains("unauthorized") ?? false))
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
            if isOnlineConnected || isCloudOnlyOnline {
                return store.selectedDeviceStatusSlot
            }
            return .coral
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
        let hostSubtitleValue: String = {
            if store.isSwitchingHost {
                return lang.t("Switching…", "切换中…")
            }
            if store.isConnectingToBackend {
                return lang.t("Connecting…", "连接中…")
            }
            if conn.isDemoMode {
                return lang.t("Offline Demo", "离线演示")
            }
            if conn.isOnlineConnected {
                let state = store.displaySyncState(for: store.selectedHostScope)
                return "\(store.selectedDeviceTitle(lang)) · \(state.hostStatusText(lang))"
            }
            if conn.isCloudOnlyOnline {
                return "Antigravity Cloud · \(store.displaySyncState(for: .allHosts).hostStatusText(lang))"
            }
            if conn.isNoInternet {
                return lang.t("No Internet", "无网络")
            }
            if conn.isOfflinePaired {
                return conn.isGoogleAuthExpired
                    ? lang.t("Sign-in expired", "登录已过期")
                    : lang.t("\(store.selectedDeviceTitle(lang)) · Offline", "\(store.selectedDeviceTitle(lang)) · 离线")
            }
            return lang.t("Not Connected", "未连接")
        }()
        let hostLeadingSymbol: String = conn.isDemoMode
            ? "play.circle.fill"
            : (conn.isOnlineConnected
                ? "laptopcomputer"
                : (conn.isCloudOnlyOnline
                    ? "cloud.fill"
                    : (conn.isOfflinePaired
                        ? (conn.isGoogleAuthExpired ? "person.crop.circle.badge.exclamationmark" : "wifi.slash")
                        : "qrcode")))
        let activePermissionSummary = store.permissionPreset(isRemote: false).localizedTitle(for: lang)
        let notificationsSummary = store.appearancePreferences.notificationsEnabled
            ? lang.t("On", "已开启")
            : lang.t("Off", "已关闭")
        let midTurnSummary = store.appearancePreferences.queuedMessageDeliveryStrategy == .nextInvocation
            ? lang.t("Steer now", "立即插话")
            : lang.t("Queue", "排队等待")

        ScrollView(.vertical, showsIndicators: false) {
            VStack(alignment: .leading, spacing: PocketIonSpacing.s10) {
                // Conditional 1-line safe recovery strip only when disconnected / auth expired
                if conn.isGoogleAuthExpired || conn.isOfflinePaired || conn.isNoInternet || conn.isUnpaired {
                    settingsConnectionRecoveryStrip(conn: conn)
                }

                // 1. Preferences (`Appearance`, `Language`, `Notifications & live progress` — UE v2-ds-settings-3)
                PocketIonSectionEyebrow(lang.t("Preferences", "偏好设置"))
                PocketIonGroupedCard {
                    settingsNavigationRow(
                        title: lang.t("Appearance", "外观"),
                        value: store.appearancePreferences.appearanceMode.localizedTitle(for: lang),
                        leading: .badge(systemName: "circle.lefthalf.filled", slot: .violet),
                        accessibilityId: "row-settings-appearance"
                    ) {
                        activeSubpage = .appearance
                    }

                    PocketIonInsetDivider()

                    settingsNavigationRow(
                        title: lang.t("Language", "语言"),
                        value: lang.displayLabel,
                        leading: .badge(systemName: "globe", slot: .cyan),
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

                // 2. Agent (`Permissions`, `Mid-turn messages` — UE v2-ds-settings-3)
                PocketIonSectionEyebrow(lang.t("Agent", "代理"))
                    .padding(.top, PocketIonSpacing.s2)
                PocketIonGroupedCard {
                    settingsNavigationRow(
                        title: lang.t("Permissions", "权限策略"),
                        value: activePermissionSummary,
                        leading: .badge(systemName: "checkmark.shield.fill", slot: .ionBlue),
                        accessibilityId: "row-settings-permissions"
                    ) {
                        activeSubpage = .permissions
                    }

                    PocketIonInsetDivider()

                    settingsNavigationRow(
                        title: lang.t("Mid-turn messages", "运行中消息"),
                        value: midTurnSummary,
                        leading: .badge(systemName: "clock.arrow.circlepath", slot: .ionBlue),
                        accessibilityId: "row-settings-midturn"
                    ) {
                        activeSubpage = .midTurn
                    }
                }

                // 3. System (`Hosts & Connection`, `Versions`, `Help & about` — UE v2-ds-settings-3)
                PocketIonSectionEyebrow(lang.t("System", "系统"))
                    .padding(.top, PocketIonSpacing.s2)
                PocketIonGroupedCard {
                    Button {
                        AntigravityHaptics.selection()
                        activeSubpage = .hosts
                    } label: {
                        hostsRootSummaryRow(
                            symbol: hostLeadingSymbol,
                            slot: conn.heroSlot,
                            subtitle: hostSubtitleValue
                        )
                    }
                    .buttonStyle(.plain)
                    .accessibilityIdentifier("row-settings-hosts")

                    PocketIonInsetDivider()

                    settingsVersionsRow
                }

                aboutPocketIonEntryCard
                    .padding(.top, PocketIonSpacing.s2)

                // 5. Third-party independence disclaimer footer (Boards 121–123)
                Text(
                    lang.t(
                        "Independent client for Antigravity · not affiliated with Google",
                        "Antigravity 的独立第三方客户端 · 与 Google 无关联"
                    )
                )
                .pocketIonFont(.caption1, maxPointSize: 14)
                .foregroundStyle(AntigravityTheme.inkMuted)
                .multilineTextAlignment(.center)
                .frame(maxWidth: .infinity)
                .padding(.top, PocketIonSpacing.s4)
            }
            .padding(.horizontal, PocketIonSpacing.s16)
            .padding(.top, PocketIonSpacing.s4)
            .padding(.bottom, PocketIonSpacing.s28)
            .antigravityPullToRefreshStyle()
        }
        .antigravityRefreshable {
            if store.hasPairedBackend && !store.isVerificationMode {
                await store.refreshAvailableRelayHosts(verifyEndToEnd: true)
            }
            await store.reconnectNow(userInitiated: true)
            await store.refreshPermissionSettings()
        }
        .antigravitySoftTopScrollEdge()
        .safeAreaInset(edge: .top, spacing: 0) {
            settingsRootTopBar
        }
        .toolbar {
            if duoLayout.usesVerticalSystemBar {
                ToolbarItem(placement: .primaryAction) {
                    Button {
                        presentModalSheet(.qrScanner)
                    } label: {
                        Label(lang.t("Scan QR", "扫码配对"), systemImage: "qrcode.viewfinder")
                    }
                    .accessibilityIdentifier("toolbar-settings-scan-qr")
                }
                .antigravityDuoToolbarVisibilityPriority(.high)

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
                    .pocketIonModalSheetPresentation(preset: .compactLarge)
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
                .pocketIonModalSheetPresentation(preset: .largeOnly)
            case .versionsGuide:
                DesktopCompatUpdateGuideSheet(
                    assessment: store.desktopVersionCompatibility,
                    hostName: store.activeHost.hostname,
                    appVersion: appShortVersion,
                    lang: lang,
                    onRetryCheck: {
                        Task { await store.refreshHostCapabilitiesFromClient() }
                    }
                )
                .pocketIonModalSheetPresentation(preset: .compactLarge)
            }
        }
    }

    // MARK: - Top Bars (Boards 121–127)

    @ViewBuilder
    private var settingsRootTopBar: some View {
        if !duoLayout.usesVerticalSystemBar {
            AntigravityGlassEffectGroup(spacing: PocketIonSpacing.s8) {
                HStack(spacing: PocketIonSpacing.s8) {
                    AntigravityBackButton(
                        diameter: PocketIonMetrics.GlassControl.iconButtonSize,
                        accessibilityLabel: lang.t("Back", "返回"),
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

                    Text(lang.t("Settings", "设置"))
                        .pocketIonFont(.title1, maxPointSize: 30)
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .padding(.leading, PocketIonSpacing.s4)
                        .lineLimit(1)
                        .accessibilityAddTraits(.isHeader)

                    Spacer(minLength: PocketIonSpacing.s8)

                    AntigravityGlassCapsuleButton(
                        title: lang.t("Scan QR", "扫码配对"),
                        leadingSystemImage: "qrcode",
                        foregroundColor: PocketIonAccentSlot.ionBlue.textColor,
                        glassTint: PocketIonAccentSlot.ionBlue.swatchColor.opacity(0.16),
                        height: 40,
                        accessibilityIdentifier: "btn-scan-new-qr"
                    ) {
                        AntigravityHaptics.selection()
                        presentModalSheet(.qrScanner)
                    }
                }
            }
            .padding(.horizontal, PocketIonSpacing.s16)
            .padding(.top, PocketIonSpacing.s6)
            .padding(.bottom, PocketIonSpacing.s6)
            .antigravityTopChromeBackdrop(fadeHeight: 6)
        }
    }

    @ViewBuilder
    private func subpageCenteredTopBar(title: String, onBack: @escaping () -> Void) -> some View {
        if !duoLayout.usesVerticalSystemBar {
            ZStack {
                Text(title)
                    .pocketIonFont(.headline, maxPointSize: 20)
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .lineLimit(1)
                    .padding(.horizontal, 56)
                    .accessibilityAddTraits(.isHeader)

                HStack {
                    AntigravityBackButton(
                        diameter: PocketIonMetrics.GlassControl.iconButtonSize,
                        accessibilityLabel: lang.t("Back", "返回"),
                        accessibilityIdentifier: "btn-settings-subpage-back",
                        action: onBack
                    )
                    Spacer()
                }
            }
            .padding(.horizontal, PocketIonSpacing.s16)
            .padding(.top, PocketIonSpacing.s6)
            .padding(.bottom, PocketIonSpacing.s6)
            .antigravityTopChromeBackdrop(fadeHeight: 6)
        }
    }

    // MARK: - Root Rows & Recovery Strip

    private func hostsRootSummaryRow(
        symbol: String,
        slot: PocketIonAccentSlot,
        subtitle: String
    ) -> some View {
        HStack(spacing: 0) {
            AntigravityIconBadge(systemName: symbol, slot: slot)
                .padding(.trailing, PocketIonSpacing.rowLeadToTextGap)

            VStack(alignment: .leading, spacing: PocketIonSpacing.s2) {
                Text(lang.t("Hosts & Connection", "主机与连接"))
                    .pocketIonFont(.calloutSemibold, maxPointSize: 20)
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .lineLimit(1)

                HStack(spacing: PocketIonSpacing.s6) {
                    PocketIonStatusDot(slot: slot, diameter: 7)
                    Text(subtitle)
                        .pocketIonFont(.footnote, maxPointSize: 16)
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .lineLimit(1)
                        .truncationMode(.tail)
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
        .padding(.trailing, PocketIonSpacing.rowTrailingInset)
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
            AntigravityHaptics.selection()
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
            HStack(spacing: PocketIonSpacing.s10) {
                Image(systemName: conn.isGoogleAuthExpired ? "exclamationmark.triangle.fill" : (conn.isUnpaired ? "qrcode" : "wifi.slash"))
                    .font(.system(size: PocketIonMetrics.IconSize.badge, weight: .semibold))
                    .foregroundStyle(slot.glyphColor)
                Text(
                    conn.isGoogleAuthExpired
                        ? lang.t("Google sign-in expired · Tap to sign in again", "Google 登录已过期 · 点击重新登录")
                        : (conn.isNoInternet
                            ? lang.t("No internet connection · Tap to inspect diagnostics", "无网络连接 · 点击查看诊断")
                            : (conn.isUnpaired
                                ? lang.t("Not paired yet · Tap to scan desktop QR code", "尚未配对主机 · 点击扫码配对")
                                : lang.t("Host offline · Tap to retry or switch host", "主机当前离线 · 点击重试或切换主机")))
                )
                .pocketIonFont(.footnote, maxPointSize: 16)
                .foregroundStyle(slot.textColor)
                .lineLimit(2)
                .multilineTextAlignment(.leading)
                Spacer(minLength: PocketIonSpacing.s6)
                Image(systemName: "chevron.right")
                    .font(.system(size: PocketIonMetrics.IconSize.inline - 2, weight: .semibold))
                    .foregroundStyle(slot.glyphColor.opacity(0.8))
            }
            .padding(.horizontal, PocketIonSpacing.s14)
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
            AntigravityHaptics.selection()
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
            AntigravityHaptics.selection()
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
            case .hosts: return lang.t("Hosts & Connection", "主机与连接")
            case .appearance: return lang.t("Appearance", "外观")
            case .language: return lang.t("Language", "语言")
            case .permissions: return lang.t("Permissions", "权限策略")
            case .notifications: return lang.t("Notifications", "通知与实时进度")
            case .midTurn: return lang.t("Mid-turn messages", "运行中消息")
            }
        }()

        ScrollView(.vertical, showsIndicators: false) {
            VStack(alignment: .leading, spacing: subpage == .hosts ? PocketIonSpacing.s12 : PocketIonSpacing.s14) {
                switch subpage {
                case .hosts:
                    hostsAndDiagnosticsContent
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
            .padding(.top, PocketIonSpacing.s4)
            .padding(.bottom, PocketIonSpacing.s28)
            .antigravityPullToRefreshStyle()
        }
        .antigravityRefreshable {
            if subpage == .hosts {
                if store.hasPairedBackend && !store.isVerificationMode {
                    await store.refreshAvailableRelayHosts(verifyEndToEnd: true)
                }
                await store.reconnectNow(userInitiated: true)
            } else if subpage == .permissions {
                await store.refreshPermissionSettings()
            }
        }
        .antigravitySoftTopScrollEdge()
        .background(AntigravityTheme.canvasObsidian.ignoresSafeArea())
        .safeAreaInset(edge: .top, spacing: 0) {
            subpageCenteredTopBar(title: title) {
                activeSubpage = nil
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
                    AntigravityHaptics.selection()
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
        if store.isConnectingToBackend || store.isSwitchingHost || isDemoMode || isGoogleAuthExpired || (store.connectionErrorText?.isEmpty == false) {
            hostsTransientStatusBanner(conn: conn)
        }

        // 1. Hosts Section Eyebrow
        PocketIonSectionEyebrow(lang.t("Hosts", "主机")) {
            Button {
                AntigravityHaptics.selection()
                Task {
                    await store.refreshAvailableRelayHosts(verifyEndToEnd: true)
                }
            } label: {
                HStack(spacing: PocketIonSpacing.s4) {
                    if store.isRefreshingRelayHosts {
                        PocketIonRingSpinner(
                            isLoading: true,
                            size: PocketIonMetrics.Progress.inlineRingSize - 2,
                            tint: AntigravityTheme.inkSecondary
                        )
                        Text(lang.t("Refreshing…", "刷新中…"))
                    } else {
                        Text(lang.t("Pull to refresh", "下拉刷新"))
                    }
                }
                .pocketIonFont(.footnote, maxPointSize: 15)
                .foregroundStyle(AntigravityTheme.inkSecondary)
            }
            .buttonStyle(.plain)
            .disabled(store.isRefreshingRelayHosts)
            .accessibilityIdentifier("btn-refresh-hosts")
        }

        // 2. Unified Grouped Hosts Card (Board 124 1:1)
        PocketIonGroupedCard {
            if displayedHosts.isEmpty && !store.isCloudOnlyConnected && !store.isVerificationMode {
                PocketIonListRow(
                    leading: .badge(systemName: "qrcode", slot: .neutral),
                    title: lang.t("Not Connected", "未连接"),
                    subtitle: lang.t("Open Antigravity → Remote Control to pair", "打开电脑端 Antigravity → 远程控制扫码配对")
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
                        AntigravityHaptics.selection()
                        withAnimation(AntigravityMotion.disclosure(reduceMotion: reduceMotion)) {
                            showAllHosts.toggle()
                        }
                    } label: {
                        HStack(spacing: PocketIonSpacing.s6) {
                            Text(
                                showAllHosts
                                    ? lang.t("Show less", "收起离线主机")
                                    : lang.t("Show all (\(hostSlice.totalCount))", "显示全部 (\(hostSlice.totalCount))")
                            )
                            .pocketIonFont(.footnote, maxPointSize: 15)
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                            Image(systemName: showAllHosts ? "chevron.up" : "chevron.down")
                                .font(.system(size: 11, weight: .semibold))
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
                    AntigravityHaptics.selection()
                    withAnimation(AntigravityMotion.selectionPill(reduceMotion: reduceMotion)) {
                        store.selectHostScope(.antigravityCloud)
                    }
                } label: {
                    let cloudState = store.displaySyncState(for: .antigravityCloud)
                    let cloudSubtitle: String = {
                        if !store.isDeviceNetworkReachable {
                            return lang.t("Remote · No internet", "云端 · 无网络")
                        }
                        if store.activeHost.channel == .cloudRelay && store.isCloudReauthRequired {
                            return lang.t("Remote · Sign-in required", "云端 · 需要登录")
                        }
                        if store.activeHost.channel == .cloudRelay && !store.isCloudOnline {
                            return lang.t("Remote · Offline", "云端 · 离线")
                        }
                        if cloudState != .fresh { return cloudState.hostStatusText(lang) }
                        return lang.t("Remote · Online", "云端 · 在线")
                    }()
                    PocketIonListRow(
                        leading: .badge(systemName: "cloud.fill", slot: cloudState.hostStatusSlot(cloud: true)),
                        title: "Antigravity Cloud",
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
        .alert(
            pendingDeleteHost.map { lang.t("Remove \"\($0.name)\"?", "移除「\($0.name)」？") } ?? "",
            isPresented: Binding(
                get: { pendingDeleteHost != nil },
                set: { if !$0 { pendingDeleteHost = nil } }
            ),
            presenting: pendingDeleteHost
        ) { target in
            Button(lang.t("Remove", "移除"), role: .destructive) {
                pendingDeleteHost = nil
                if store.isVerificationMode {
                    deletedVerificationHostIds.insert(target.uuid)
                }
                Task {
                    await store.deleteOfflineHost(instanceUuid: target.uuid)
                }
            }
            Button(lang.t("Cancel", "取消"), role: .cancel) {
                pendingDeleteHost = nil
            }
        } message: { target in
            Text(
                store.directHost(instanceId: target.uuid) != nil
                    ? lang.t(
                        "Removes this computer and its cached conversations from this device. To add it back, scan its QR code again.",
                        "将从这台设备上移除该电脑及其缓存的会话。如需重新添加，请再次扫描它的二维码。"
                    )
                    : lang.t(
                        "Removes this offline computer from your account's Remote Control list. It will reappear automatically if you turn Remote Control back on.",
                        "将从账号的远程控制列表中移除这台离线电脑。如果之后在该电脑重新开启远程控制，它会自动重新出现。"
                    )
            )
        }

        // 3. Actions Grouped Card: Scan New QR + Connection Diagnostics
        PocketIonGroupedCard {
            Button {
                AntigravityHaptics.selection()
                presentModalSheet(.qrScanner)
            } label: {
                PocketIonListRow(
                    leading: .badge(systemName: "qrcode", slot: .neutral),
                    title: lang.t("Scan New QR", "扫描新二维码"),
                    subtitle: lang.t("Pair another Mac or PC", "配对另一台 Mac 或 PC"),
                    showsChevron: true
                )
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier("btn-scan-new-qr")

            PocketIonInsetDivider()

            Button {
                AntigravityHaptics.selection()
                withAnimation(AntigravityMotion.disclosure(reduceMotion: reduceMotion)) {
                    isDiagnosticsExpanded.toggle()
                }
            } label: {
                let diagnosticsSubtitle: String = {
                    if store.isUsingShortPollingFallback {
                        return lang.t("HTTP polling fallback active", "当前使用 HTTP 短链轮询兜底")
                    }
                    let report = store.connectionDiagnosticsReport().trimmingCharacters(in: .whitespacesAndNewlines)
                    return report.isEmpty
                        ? lang.t("No recent connection events", "暂无近期连接事件")
                        : lang.t("Tap to inspect recent events", "点击查看近期连接事件")
                }()
                PocketIonListRow(
                    leading: .badge(systemName: "info.circle.fill", slot: .neutral),
                    title: lang.t("Connection Diagnostics", "连接诊断"),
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
                VStack(alignment: .leading, spacing: PocketIonSpacing.s10) {
                    let report = store.connectionDiagnosticsReport()
                    Text(report.isEmpty ? lang.t("No recent connection events.", "暂无近期连接事件。") : report)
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
                                lang.t("Reconnect", "立即重连"),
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
                            didCopyDiagnostics ? lang.t("Copied", "已复制") : lang.t("Copy Report", "复制诊断报告"),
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
                .padding(.bottom, PocketIonSpacing.s14)
                .transition(.opacity)
            }
        }

        // 4. Sign Out & Disconnect Full-Width Destructive Capsule CTA (Board 124)
        if store.hasPairedBackend || store.isLiveBackendConnected || store.isVerificationMode {
            PocketIonCapsuleButton(
                store.isInteractiveDemoMode
                    ? lang.t("Exit Offline Demo Mode", "退出离线演示模式")
                    : lang.t("Sign Out & Disconnect", "退出登录并断开连接"),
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
            .padding(.top, PocketIonSpacing.s2)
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
        let state: HostBusinessSyncState = store.isVerificationMode
            ? (inst.status.isReachable ? .fresh : .unavailable)
            : store.displaySyncState(for: .localHost(id: inst.uuid, name: inst.name))
        let isInstOnline = state != .unavailable
        let isRefreshingThisHost = store.isRefreshingHost(instanceId: inst.uuid, hostname: inst.name)
        let isDeletingThisHost = store.deletingHostIds.contains(inst.uuid)
        let isRemovable = !isInstOnline && !isDeletingThisHost && store.canRemoveOfflineHost(instanceId: inst.uuid)
        let hostSymbol = inst.name.lowercased().contains("imac") ? "desktopcomputer" : "laptopcomputer"
        let subtitle: String = isDeletingThisHost
            ? lang.t("Removing…", "正在移除…")
            : (isInstOnline && state != .fresh ? state.hostStatusText(lang) : isInstOnline
                ? (isSelected
                    ? lang.t("This Computer · Connected", "本机电脑 · 已连接")
                    : lang.t("This Computer · Online", "本机电脑 · 在线"))
                : lang.t("Paired Mac/PC offline · Connect to sync", "配对电脑离线 · 连接后可同步"))

        HStack(spacing: 0) {
            Button {
                AntigravityHaptics.selection()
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
                    leading: .badge(systemName: hostSymbol, slot: state.hostStatusSlot()),
                    title: inst.name,
                    subtitle: subtitle
                ) {
                    if isDeletingThisHost || isRefreshingThisHost {
                        PocketIonRingSpinner(
                            isLoading: true,
                            size: PocketIonMetrics.Progress.inlineRingSize,
                            tint: AntigravityTheme.brandRingStroke
                        )
                    } else if isSelected {
                        Image(systemName: "checkmark")
                            .font(.system(size: PocketIonMetrics.IconSize.inline + 1, weight: .semibold))
                            .foregroundStyle(AntigravityTheme.inkReading)
                    } else if !isInstOnline {
                        PocketIonStatusChip(lang.t("Offline", "离线"), slot: .neutral)
                    }
                }
            }
            .buttonStyle(.plain)
            .disabled(isDeletingThisHost)
            .accessibilityIdentifier("settings-host-\(inst.uuid)")
            .accessibilityAddTraits(isSelected ? [.isSelected] : [])

            if isRemovable {
                Button {
                    AntigravityHaptics.selection()
                    pendingDeleteHost = inst
                } label: {
                    Image(systemName: "trash")
                        .font(.system(size: 14, weight: .medium))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .frame(width: 44, height: 44)
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .padding(.trailing, PocketIonSpacing.s6)
                .accessibilityLabel(lang.t("Remove \(inst.name)", "移除 \(inst.name)"))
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
                    Label(lang.t("Remove Offline Host", "移除离线主机"), systemImage: "trash")
                }
            }
        } preview: {
            CompactContextPreviewCard(
                title: inst.name,
                subtitle: subtitle,
                systemImage: hostSymbol,
                accentSlot: state.hostStatusSlot()
            )
        }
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
        VStack(alignment: .leading, spacing: PocketIonSpacing.s10) {
            HStack(spacing: PocketIonSpacing.s10) {
                if store.isConnectingToBackend || store.isSwitchingHost {
                    PocketIonRingSpinner(
                        isLoading: true,
                        size: PocketIonMetrics.Progress.inlineRingSize,
                        tint: slot.glyphColor
                    )
                } else {
                    Image(systemName: conn.isGoogleAuthExpired ? "person.crop.circle.badge.exclamationmark" : "exclamationmark.triangle.fill")
                        .font(.system(size: PocketIonMetrics.IconSize.badge, weight: .semibold))
                        .foregroundStyle(slot.glyphColor)
                }

                VStack(alignment: .leading, spacing: PocketIonSpacing.s2) {
                    Text(
                        store.isSwitchingHost
                            ? lang.t("Switching host…", "正在切换主机…")
                            : (store.isConnectingToBackend
                                ? lang.t("Connecting to Antigravity…", "正在连接 Antigravity…")
                                : (conn.isDemoMode
                                    ? lang.t("Offline Demo Mode", "离线演示模式")
                                    : (conn.isGoogleAuthExpired
                                        ? lang.t("Google sign-in expired", "Google 登录已过期")
                                        : lang.t("Connection issue", "连接异常"))))
                    )
                    .pocketIonFont(.subheadSemibold, maxPointSize: 17)
                    .foregroundStyle(AntigravityTheme.inkReading)

                    if let errorText = store.connectionErrorText, !errorText.isEmpty {
                        Text(errorText)
                            .pocketIonFont(.footnote, maxPointSize: 15)
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                            .fixedSize(horizontal: false, vertical: true)
                    } else if store.isConnectingToBackend || store.isSwitchingHost {
                        Text(AppLocalizationFormatter.localizeConnectionStatus(store.connectionStatusText, language: lang))
                            .pocketIonFont(.footnote, maxPointSize: 15)
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                    }
                }
                Spacer(minLength: 0)
            }

            if store.isConnectingToBackend || store.isSwitchingHost {
                PocketIonCapsuleButton(
                    lang.t("Cancel", "取消"),
                    role: .secondary,
                    size: .compact,
                    isFullWidth: true,
                    accessibilityIdentifier: "btn-cancel-connecting"
                ) {
                    store.cancelPendingConnectionAttempt()
                }
            } else if conn.isGoogleAuthExpired {
                PocketIonCapsuleButton(
                    lang.t("Sign in with Google", "使用 Google 登录"),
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
                    lang.t("Exit Demo & Pair", "退出演示并配对"),
                    role: .prominent,
                    size: .regular,
                    isFullWidth: true,
                    accessibilityIdentifier: "btn-settings-exit-demo"
                ) {
                    Task { await store.exitInteractiveDemoMode() }
                }
            }
        }
        .padding(PocketIonSpacing.s14)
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
        let isRemoteTab = selectedPermissionsScopeRemote
        let selectedPreset = store.permissionPreset(isRemote: isRemoteTab)
        let presets = AgentPermissionPreset.availablePresets(isRemote: isRemoteTab)
        let defaultPreset = AgentPermissionPreset.defaultPreset(isRemote: isRemoteTab)
        let isLivePaired = !store.isVerificationMode && !store.isInteractiveDemoMode && (store.hasPairedBackend || store.isLiveBackendConnected)
        let onlineDesktop = store.resolveOnlineDesktopTargetForPermissions()
        let isHostOnlineForSync = !isLivePaired || onlineDesktop != nil
        let isUpdating = store.isSyncingPermissions || (isRemoteTab ? store.isUpdatingRemotePermission : store.isUpdatingLocalPermission)
        let syncedHostName = store.syncedPermissionHostName ?? onlineDesktop?.hostName ?? (store.activeHost.hostname.isEmpty ? lang.t("Desktop", "桌面端") : store.activeHost.hostname)

        let topSubtitle: String = {
            if isLivePaired && !isHostOnlineForSync {
                return lang.t("Paired Mac/PC offline · Connect to sync", "配对电脑离线 · 连接后可同步")
            }
            if isUpdating {
                return lang.t("Syncing with \(syncedHostName)…", "正在与 \(syncedHostName) 同步…")
            }
            return lang.t(
                "Synced with \(syncedHostName) · default for new conversations",
                "已与 \(syncedHostName) 同步 · 新对话的默认权限策略"
            )
        }()

        Text(topSubtitle)
            .pocketIonFont(.footnote, maxPointSize: 16)
            .foregroundStyle(isLivePaired && !isHostOnlineForSync ? PocketIonAccentSlot.amber.textColor : AntigravityTheme.inkSecondary)
            .padding(.horizontal, PocketIonSpacing.s4)

        AntigravitySegmentedPill(
            options: PermissionScopeTab.allCases,
            selected: isRemoteTab ? .cloud : .local,
            minItemHeight: 32,
            cornerRadius: 19,
            label: { tab in
                tab == .local
                    ? lang.t("This Mac/PC", "本机电脑")
                    : lang.t("Cloud", "云端")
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
                let nextIsSelected = (idx + 1 < presets.count) && (selectedPreset == presets[idx + 1])
                let isDefault = (preset == defaultPreset)
                let slot = permissionAccentSlot(for: preset)

                Button {
                    AntigravityHaptics.selection()
                    Task {
                        _ = await store.updateGlobalPermissionPreset(preset, isRemote: isRemoteTab)
                    }
                } label: {
                    PocketIonListRow(
                        leading: .badge(systemName: preset.semanticIcon.sfSymbolName, slot: slot),
                        title: preset.localizedTitle(for: lang),
                        subtitle: preset.localizedSummaryDescription(for: lang)
                    ) {
                        HStack(spacing: PocketIonSpacing.s8) {
                            if isDefault && !isSelected {
                                PocketIonStatusChip(lang.t("Default", "默认"), slot: .neutral)
                            }
                            if isSelected {
                                Image(systemName: "checkmark")
                                    .font(.system(size: PocketIonMetrics.IconSize.inline + 1, weight: .semibold))
                                    .foregroundStyle(AntigravityTheme.inkReading)
                            }
                        }
                    }
                    .pocketIonSelectableRowBackground(
                        isSelected: isSelected,
                        tintSlot: preset == .turbo ? .amber : nil
                    )
                }
                .buttonStyle(.plain)
                .accessibilityIdentifier(PocketIonAccessibilityID.Settings.permissionPreset(preset.rawValue, isRemote: isRemoteTab))
                .accessibilityAddTraits(isSelected ? [.isSelected] : [])

                if idx < presets.count - 1 {
                    PocketIonInsetDivider(isHidden: isSelected || nextIsSelected)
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
                    .pocketIonFont(.caption1, maxPointSize: 15)
                    .foregroundStyle(PocketIonAccentSlot.amber.textColor)
                    .fixedSize(horizontal: false, vertical: true)
                Spacer(minLength: PocketIonSpacing.s4)
                if isHostOnlineForSync {
                    Button {
                        Task { await store.refreshPermissionSettings() }
                    } label: {
                        Text(lang.t("Retry", "重试"))
                            .pocketIonFont(.footnoteSemibold, maxPointSize: 15)
                            .foregroundStyle(PocketIonAccentSlot.ionBlue.textColor)
                    }
                    .buttonStyle(.plain)
                }
            }
            .padding(.horizontal, PocketIonSpacing.s12)
            .padding(.vertical, PocketIonSpacing.s10)
            .background(
                RoundedRectangle(cornerRadius: PocketIonRadii.codeBlock, style: .continuous)
                    .fill(PocketIonAccentSlot.amber.softCarrierFill)
            )
            .accessibilityIdentifier("settings-permissions-sync-error")
        }

        Text(
            lang.t(
                "Auto runs only on your own Mac/PC. Changing this here also changes Antigravity on \(syncedHostName).",
                "Auto 仅在你的本地 Mac/PC 上可用。在此修改将同步更新 \(syncedHostName) 上的 Antigravity 权限设置。"
            )
        )
        .pocketIonFont(.footnote, maxPointSize: 16)
        .foregroundStyle(AntigravityTheme.inkSecondary)
        .padding(.horizontal, PocketIonSpacing.s4)
    }

    private func permissionAccentSlot(for preset: AgentPermissionPreset) -> PocketIonAccentSlot {
        switch preset {
        case .requestReview, .defaultPolicy: return .emerald
        case .auto: return .ionBlue
        case .turbo: return .amber
        case .inheritGlobal: return .neutral
        }
    }

    // MARK: - Board 126: Appearance (`v2-ios-settings-appearance.png`)

    private var appearanceSubpageContent: some View {
        let currentMode = store.appearancePreferences.appearanceMode
        let orderedModes: [AppAppearanceMode] = [.system, .light, .dark]

        return VStack(alignment: .leading, spacing: PocketIonSpacing.s14) {
            // 3 Tall Theme Preview Cards (`System | Light | Dark` per Board 126)
            HStack(spacing: PocketIonSpacing.s10) {
                ForEach(orderedModes) { mode in
                    let isSelected = (currentMode == mode)
                    Button {
                        AntigravityHaptics.selection()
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
                    .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.97))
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
                    "跟随系统或锁定深色 / 浅色模式。Obsidian 深色与 Ion Porcelain 瓷白浅色共享同一套强调色槽位。"
                )
            )
            .pocketIonFont(.footnote, maxPointSize: 16)
            .foregroundStyle(AntigravityTheme.inkSecondary)
            .padding(.horizontal, PocketIonSpacing.s4)
        }
    }

    private func paletteColor(_ rgb: PocketIonPalette.RGB) -> Color {
        Color(red: rgb.r, green: rgb.g, blue: rgb.b, opacity: rgb.a)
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

                RoundedRectangle(cornerRadius: 9, style: .continuous)
                    .fill(blockFill)
                    .frame(height: 30)

                RoundedRectangle(cornerRadius: 9, style: .continuous)
                    .fill(blockFill)
                    .frame(height: 30)

                Spacer(minLength: 0)

                Capsule()
                    .fill(blockFill)
                    .frame(height: 22)
            }
            .padding(.horizontal, PocketIonSpacing.s10)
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

        return VStack(alignment: .leading, spacing: PocketIonSpacing.s14) {
            // 1. Alerts Card
            PocketIonGroupedCard {
                PocketIonListRow(
                    leading: .badge(systemName: "bell.fill", slot: .coral),
                    title: lang.t("Approvals & results", "审批与完成提醒"),
                    subtitle: lang.t("Needs you, finished, or failed", "等待审批、运行完成或出错时提醒")
                ) {
                    Toggle("", isOn: $store.appearancePreferences.notificationsEnabled)
                        .labelsHidden()
                        .tint(AntigravityTheme.switchOn)
                        .accessibilityLabel(lang.t("Approvals and results", "审批与完成提醒"))
                        .accessibilityIdentifier("toggle-notifications-enabled")
                        .onChange(of: store.appearancePreferences.notificationsEnabled) { _, _ in
                            store.saveAppearancePreferences()
                            NotificationCoordinator.shared.requestAuthorizationIfNeeded(preferences: store.appearancePreferences)
                        }
                }

                PocketIonInsetDivider()

                PocketIonListRow(
                    leading: .badge(systemName: "bell.fill", slot: .neutral),
                    title: lang.t("Quiet on manual stop", "手动停止时静默"),
                    subtitle: lang.t("Skip alert when you stop a run yourself", "主动停止运行时跳过通知")
                ) {
                    Toggle("", isOn: $store.appearancePreferences.suppressManualStopNotification)
                        .labelsHidden()
                        .tint(AntigravityTheme.switchOn)
                        .disabled(!alertsEnabled)
                        .accessibilityLabel(lang.t("Quiet on manual stop", "手动停止时静默"))
                        .accessibilityIdentifier("toggle-notifications-suppress-manual-stop")
                        .onChange(of: store.appearancePreferences.suppressManualStopNotification) { _, _ in
                            store.saveAppearancePreferences()
                        }
                }
                .opacity(alertsEnabled ? 1.0 : 0.45)
            }
            .accessibilityElement(children: .contain)
            .accessibilityIdentifier("card-notifications-preferences")

            // 2. Live Progress Card (Shared App Group UserDefaults synced with PocketIonLiveActivity)
            PocketIonSectionEyebrow(lang.t("Live progress", "实时进度"))

            PocketIonGroupedCard {
                PocketIonListRow(
                    leading: .custom(
                        AnyView(
                            AntigravityIconBadge(slot: .neutral) {
                                AntigravityBrandMonochromeMark(
                                    tint: PocketIonAccentSlot.neutral.glyphColor,
                                    size: 13
                                )
                            }
                        )
                    ),
                    title: lang.t("Live Activities", "实时活动"),
                    subtitle: lang.t("Lock Screen & Dynamic Island", "锁屏与灵动岛实时进度")
                ) {
                    Toggle(
                        "",
                        isOn: Binding(
                            get: { liveActivitiesEnabled },
                            set: { next in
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
                                AntigravityBrandMonochromeMark(
                                    tint: PocketIonAccentSlot.neutral.glyphColor,
                                    size: 13
                                )
                            }
                        )
                    ),
                    title: lang.t("Show commands", "灵动岛显示命令"),
                    subtitle: lang.t("Dynamic Island only, never Lock Screen", "仅在灵动岛显示，锁屏始终隐藏")
                ) {
                    Toggle(
                        "",
                        isOn: Binding(
                            get: { showCommandInDynamicIsland },
                            set: { next in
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

    // MARK: - Mid-Turn Messages Dedicated Subpage

    private var midTurnMessagesSubpageContent: some View {
        let selected = store.appearancePreferences.queuedMessageDeliveryStrategy == .nextInvocation
            ? MessageDeliveryStrategy.nextInvocation
            : MessageDeliveryStrategy.whenIdle
        let options: [(MessageDeliveryStrategy, String, PocketIonAccentSlot)] = [
            (.whenIdle, "clock.arrow.circlepath", .ionBlue),
            (.nextInvocation, "bolt.fill", .amber)
        ]

        return VStack(alignment: .leading, spacing: PocketIonSpacing.s14) {
            Text(
                lang.t(
                    "Default when you send while the agent is running. Long-press Send to pick the other one for a single message.",
                    "代理运行时发送消息的默认行为。长按发送按钮可为单条消息临时切换另一种方式。"
                )
            )
            .pocketIonFont(.footnote, maxPointSize: 16)
            .foregroundStyle(AntigravityTheme.inkSecondary)
            .padding(.horizontal, PocketIonSpacing.s4)

            PocketIonGroupedCard {
                ForEach(Array(options.enumerated()), id: \.element.0) { idx, entry in
                    let strategy = entry.0
                    let isSelected = (selected == strategy)
                    let nextIsSelected = (idx + 1 < options.count) && (selected == options[idx + 1].0)
                    Button {
                        AntigravityHaptics.selection()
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

    private var settingsVersionsRow: some View {
        let assessment = store.desktopVersionCompatibility
        let appVer = Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String ?? "1.0"
        let subtitle: String = {
            switch assessment.settingsStatus {
            case .compatible:
                return lang.t(
                    "Antigravity \(assessment.serverVersion ?? "–") · app \(appVer)",
                    "Antigravity \(assessment.serverVersion ?? "–") · 手机端 \(appVer)"
                )
            case .updatePC:
                return lang.t(
                    "Antigravity \(assessment.serverVersion ?? "–") · recommended \(assessment.range.maxVerifiedDesktopVersion)",
                    "Antigravity \(assessment.serverVersion ?? "–") · 建议 \(assessment.range.maxVerifiedDesktopVersion)"
                )
            case .updateApp:
                return lang.t(
                    "Antigravity \(assessment.serverVersion ?? "–") · newer than tested",
                    "Antigravity \(assessment.serverVersion ?? "–") · 高于已验证版本"
                )
            case .checkVersions:
                return lang.t("Antigravity version unknown", "桌面端版本未知")
            }
        }()
        let statusLabel: String = {
            switch assessment.settingsStatus {
            case .compatible: return lang.t("Compatible", "兼容")
            case .updatePC: return lang.t("Update PC", "升级电脑端")
            case .updateApp: return lang.t("Update app", "更新手机端")
            case .checkVersions: return lang.t("Check versions", "检查版本")
            }
        }()
        let statusColor: Color = {
            switch assessment.settingsStatus {
            case .compatible: return PocketIonAccentSlot.emerald.textColor
            case .updatePC: return PocketIonAccentSlot.amber.textColor
            case .updateApp: return AntigravityTheme.inkReading
            case .checkVersions: return AntigravityTheme.inkSecondary
            }
        }()
        return Button {
            AntigravityHaptics.selection()
            presentModalSheet(.versionsGuide)
        } label: {
            PocketIonListRow(
                leading: .badge(systemName: "info.circle.fill", slot: .neutral),
                title: lang.t("Versions", "版本兼容"),
                subtitle: subtitle
            ) {
                HStack(spacing: 6) {
                    if assessment.settingsStatus == .compatible {
                        Image(systemName: "checkmark")
                            .font(.system(size: PocketIonMetrics.IconSize.inline - 2, weight: .semibold))
                            .foregroundStyle(statusColor)
                            .accessibilityHidden(true)
                    } else if assessment.settingsStatus == .updatePC {
                        PocketIonStatusDot(slot: .amber, diameter: 7)
                    }
                    Text(statusLabel)
                        .font(.system(size: 13.5, weight: .semibold))
                        .foregroundStyle(statusColor)
                        .lineLimit(1)
                    Image(systemName: "chevron.right")
                        .font(.system(size: PocketIonMetrics.IconSize.inline - 2, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.inkMuted)
                }
            }
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier("row-settings-versions")
    }

    private var settingsFeedbackEnvironment: FeedbackEnvironmentSnapshot {
        GitHubFeedbackService.currentEnvironmentSnapshot(for: store)
    }

    private var aboutPocketIonEntryCard: some View {
        let hasUpdate = store.latestAppUpdateResult?.isUpdateAvailable == true
        let githubService = GitHubFeedbackService.shared
        return VStack(alignment: .leading, spacing: PocketIonSpacing.s10) {
            PocketIonSectionEyebrow(lang.t("Help & about", "帮助与关于"))

            PocketIonGroupedCard {
                settingsNavigationRow(
                    title: lang.t("Feedback", "问题反馈"),
                    value: "/feedback",
                    leading: .badge(systemName: "ellipsis.message.fill", slot: .cyan),
                    accessibilityId: "row-settings-feedback"
                ) {
                    presentModalSheet(.feedbackIssue)
                }

                if let handle = githubService.connectedHandle, githubService.isConnected {
                    PocketIonInsetDivider()
                    HStack(spacing: PocketIonSpacing.s12) {
                        AntigravityIconBadge(systemName: "person.crop.circle.badge.checkmark", slot: .emerald)
                        VStack(alignment: .leading, spacing: 2) {
                            Text(lang.t("GitHub account", "已连接 GitHub"))
                                .pocketIonFont(.subhead, maxPointSize: 16)
                                .fontWeight(.medium)
                                .foregroundStyle(AntigravityTheme.inkReading)
                            Text("@\(handle)")
                                .pocketIonFont(.caption1, maxPointSize: 13)
                                .foregroundStyle(AntigravityTheme.inkSecondary)
                        }
                        Spacer()
                        Button(role: .destructive) {
                            AntigravityHaptics.lightImpact()
                            githubService.disconnect()
                        } label: {
                            Text(lang.t("Disconnect", "断开"))
                                .pocketIonFont(.caption1, maxPointSize: 13)
                                .fontWeight(.semibold)
                                .foregroundStyle(PocketIonAccentSlot.coral.textColor)
                                .padding(.horizontal, PocketIonSpacing.s10)
                                .padding(.vertical, PocketIonSpacing.s6)
                                .background(PocketIonAccentSlot.coral.softCarrierFill, in: Capsule())
                        }
                        .buttonStyle(.plain)
                        .accessibilityIdentifier("btn-settings-github-disconnect")
                    }
                    .padding(.horizontal, PocketIonSpacing.s14)
                    .padding(.vertical, PocketIonSpacing.s10)
                }

                PocketIonInsetDivider()

                Button {
                    AntigravityHaptics.selection()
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
                            AntigravityIconBadge(slot: .neutral) {
                                AntigravityBrandMonochromeMark(
                                    tint: PocketIonAccentSlot.neutral.glyphColor,
                                    size: 13
                                )
                            }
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
        PocketIonModalSheet(
            title: lang.t("Rate PocketIon", "喜欢 PocketIon 吗？"),
            onClose: { activeModalSheet = nil }
        ) {
            VStack(spacing: PocketIonSpacing.s14) {
                AntigravityBrandAppIconView(size: 56, cornerRadius: 14)

                Text(lang.t(
                    "PocketIon is currently in pre-release / TestFlight. You can support the open-source project with a Star on GitHub or try the system rating prompt.",
                    "PocketIon 目前处于预览 / TestFlight 阶段。欢迎在 GitHub 点亮 Star 支持开源项目，或唤起系统内评分窗口。"
                ))
                .pocketIonFont(.footnote, maxPointSize: 16)
                .foregroundStyle(AntigravityTheme.inkSecondary)
                .multilineTextAlignment(.center)
                .fixedSize(horizontal: false, vertical: true)

                PocketIonCapsuleButton(
                    lang.t("Star PocketIon on GitHub", "前往 GitHub 点亮 Star"),
                    systemImage: "star.fill",
                    role: .prominent,
                    size: .large,
                    isFullWidth: true,
                    accessibilityIdentifier: "btn-about-rate-github"
                ) {
                    activeModalSheet = nil
                    if let url = URL(string: PocketIonAppMetadata.githubRepoURLString) {
                        openURL(url)
                    }
                }

                PocketIonCapsuleButton(
                    lang.t("In-App Rating Prompt", "唤起系统评分"),
                    role: .secondary,
                    size: .regular,
                    isFullWidth: true,
                    accessibilityIdentifier: "btn-about-rate-storekit"
                ) {
                    activeModalSheet = nil
                    requestReview()
                }
            }
        }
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
                    lang.t("Copy Diagnostics", "复制诊断报告"),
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
                    ? lang.t("Exit Demo Mode", "退出演示模式")
                    : lang.t("Sign Out & Disconnect", "退出登录并断开"),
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
            let ok = await activeStore.connectCloudRelay(
                relayURLString: effectiveURL,
                sessionCookie: payload.cookieHeader,
                authUser: payload.authUser,
                relayApiKey: payload.relayApiKey,
                ignoreCachedRelayApiKey: (payload.relayApiKey?.isEmpty == false)
            )
            if ok {
                onConnectedCallback?()
            }
        }
    }

    private func handleScannedQRValue(_ raw: String) {
        let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return }
        store.connectionErrorText = nil
        if RemoteHostInstance.isDirectLANPairingURI(trimmed) {
            Task {
                let ok = await store.connectWithPairingURI(trimmed, fallbackCookie: "")
                if ok {
                    onConnected?()
                }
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
            let ok = await store.connectCloudRelay(
                relayURLString: effectiveURL,
                sessionCookie: cached.cookie,
                authUser: cached.authUser
            )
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
