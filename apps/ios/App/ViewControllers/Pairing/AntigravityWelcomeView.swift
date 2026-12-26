import SwiftUI
import AntigravityData
#if canImport(UIKit)
import UIKit
#endif

/// Clean first-launch Welcome screen (`AntigravityWelcomeView`) displayed when no host is paired yet.
/// Matches UE v2 Boards `006_iOS_Get_Started`, `007_iOS_连接远程主机`, `008_iOS_登录过期`, and `009_iOS_连接中`
/// using centralized Stage 1 + Stage 2 Design System tokens, components, and motion presets.
public struct AntigravityWelcomeView: View {
    private enum WelcomeModalSheet: String, Identifiable {
        case qrScanner
        case googleSignIn

        var id: String { rawValue }
    }

    private struct PendingCloudSignInPayload {
        let targetRelayURL: String
        let cookieHeader: String
        let finalURL: String?
        let authUser: String?
        let relayApiKey: String?
    }

    @Bindable public var store: AntigravitySessionStore
    public var onConnected: (() -> Void)?
    public var onModalPresentationChanged: ((Bool) -> Void)?

    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var pendingRelayURL: String = ""
    @State private var pendingScannedQRCode: String? = nil
    @State private var pendingCloudSignInPayload: PendingCloudSignInPayload? = nil
    @State private var isShowingConnectSheet: Bool = false
    @State private var connectSheetDragOffset: CGFloat = 0
    @State private var isShowingSettingsSheet: Bool = false
    @State private var activeModalSheet: WelcomeModalSheet? = nil
    @State private var shouldClearGoogleCookiesOnSignIn: Bool = false
    @State private var isErrorBannerExpanded: Bool = true
    #if canImport(UIKit)
    @State private var popGestureHandler = InteractivePopGestureHandler()
    #endif

    public init(
        store: AntigravitySessionStore,
        initialShowConnectSheet: Bool = false,
        onConnected: (() -> Void)? = nil,
        onModalPresentationChanged: ((Bool) -> Void)? = nil
    ) {
        self.store = store
        self._isShowingConnectSheet = State(initialValue: initialShowConnectSheet)
        self.onConnected = onConnected
        self.onModalPresentationChanged = onModalPresentationChanged
    }

    private var lang: AppLanguage {
        store.appearancePreferences.language
    }

    private var isCheckingOrConnecting: Bool {
        !store.isInitialSessionCheckComplete || store.isConnectingToBackend
    }

    private var hasRelayRetryAction: Bool {
        !store.lastScannedRelayURL.isEmpty && (
            store.connectionStatusText.contains("Expired")
                || !(store.connectionErrorText ?? "").isEmpty
        )
    }

    private var isSessionExpired: Bool {
        !store.isConnectingToBackend
            && store.connectionLifecyclePhase != .connecting
            && (store.isCloudReauthRequired
                || store.connectionStatusText.contains("Expired")
                || (store.connectionErrorText?.lowercased().contains("unauthorized") ?? false)
                || (store.connectionErrorText?.lowercased().contains("expired") ?? false))
    }

    private var expiredHostDisplayName: String {
        let activeName = store.activeHost.hostname.trimmingCharacters(in: .whitespacesAndNewlines)
        if !activeName.isEmpty && activeName.lowercased() != "desktop" {
            return activeName
        }
        if let parsed = RemoteHostInstance.parseRemoteControlTarget(store.lastScannedRelayURL) {
            return RemoteHostInstance.friendlyPlaceholderHostName(
                from: parsed.instanceId,
                channel: .cloudRelay
            )
        }
        return lang.t("your remote host", "远程主机")
    }

    private var hasErrorDetailForConnectSheet: Bool {
        if isSessionExpired {
            return true
        }
        return !(store.connectionErrorText?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ?? true)
    }

    public var body: some View {
        NavigationStack {
            withInteractivePopGesture(
                welcomeRootContent
                    .toolbar(.hidden, for: .navigationBar)
            )
            .navigationDestination(isPresented: $isShowingSettingsSheet) {
                withInteractivePopGesture(
                    RemotePairingViewController(
                        store: store,
                        onConnected: {
                            isShowingSettingsSheet = false
                            onConnected?()
                        },
                        onBack: {
                            isShowingSettingsSheet = false
                        },
                        onModalPresentationChanged: onModalPresentationChanged
                    )
                    .toolbar(.hidden, for: .navigationBar)
                    .navigationBarBackButtonHidden(true)
                )
            }
        }
    }

    @ViewBuilder
    private func withInteractivePopGesture<Content: View>(_ content: Content) -> some View {
        #if canImport(UIKit)
        content.antigravityInteractivePopGesture(
            handler: popGestureHandler,
            stackDepth: isShowingSettingsSheet ? 1 : 0,
            allowsInteractivePop: isShowingSettingsSheet,
            onPopFallback: {
                withAnimation(AntigravityMotion.navigationPop(reduceMotion: reduceMotion)) {
                    isShowingSettingsSheet = false
                }
            }
        )
        #else
        content
        #endif
    }

    private var welcomeRootContent: some View {
        let backgroundContentOpacity: Double = isShowingConnectSheet ? 0.35 : 1.0

        return ZStack {
            AntigravityTheme.canvasObsidian.ignoresSafeArea()

            // Subtle upper ambient Ion Blue radial aura (Boards 006, 007, 009; suppressed in 008 expired state)
            if !isSessionExpired {
                VStack(spacing: 0) {
                    RadialGradient(
                        colors: [
                            PocketIonAccentSlot.ionBlue.swatchColor.opacity(colorScheme == .dark ? 0.10 : 0.06),
                            Color.clear
                        ],
                        center: .center,
                        startRadius: 0,
                        endRadius: 270
                    )
                    .frame(height: 520)
                    .padding(.horizontal, -80)
                    .offset(y: -120)
                    Spacer(minLength: 0)
                }
                .ignoresSafeArea()
                .allowsHitTesting(false)
            }

            // Centered Hero Stack (optical balance aligned with Board 006 ~24% top)
            VStack(spacing: 0) {
                Spacer(minLength: PocketIonSpacing.s48)

                VStack(spacing: PocketIonSpacing.s20) {
                    TurningBrandRing(isTurning: isCheckingOrConnecting) { angle in
                        AntigravityBrandVectorBadge(
                            size: PocketIonSpec.Tile.welcome,
                            cornerRadius: 20,
                            ringRotation: angle
                        )
                    }

                    VStack(spacing: PocketIonSpacing.s10) {
                        Text("PocketIon")
                            .pocketIonFont(.largeTitle, maxPointSize: 38)
                            .tracking(-0.64)
                            .foregroundStyle(AntigravityTheme.inkReading)
                            .multilineTextAlignment(.center)

                        Text(lang.t(
                            "Your Personal Dev Agent with Antigravity.",
                            "使用 Antigravity 成为你的个人开发助理。"
                        ))
                        .pocketIonFont(.headline, maxPointSize: 22)
                        .fontWeight(.medium)
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .multilineTextAlignment(.center)
                        .lineSpacing(PocketIonSpacing.s4)
                        .frame(maxWidth: 320)

                        Text(lang.t(
                            "Connect to Antigravity on your Mac or PC to continue your sessions.",
                            "连接电脑端的 Antigravity，随时继续你的会话。"
                        ))
                        .pocketIonFont(.subhead, maxPointSize: 18)
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .multilineTextAlignment(.center)
                        .lineSpacing(PocketIonSpacing.s4)
                        .frame(maxWidth: 304)
                    }

                    heroActionArea
                        .padding(.top, 18)
                }
                .padding(.horizontal, PocketIonSpacing.s24)

                Spacer(minLength: 96)
            }
            .opacity(backgroundContentOpacity)
            .animation(AntigravityMotion.sheetScrimFade(reduceMotion: reduceMotion), value: isShowingConnectSheet)

            // Bottom-Left Floating Liquid Glass Settings Gear Button (Board 006 / 009)
            VStack {
                Spacer()
                HStack {
                    AntigravityGlassIconButton(
                        systemImage: "gearshape.fill",
                        diameter: PocketIonMetrics.GlassControl.iconButtonSize,
                        iconSize: PocketIonMetrics.IconSize.toolbar,
                        iconWeight: .medium,
                        iconTint: AntigravityTheme.inkReading,
                        accessibilityLabel: lang.t("Settings", "设置"),
                        accessibilityIdentifier: "btn-welcome-settings"
                    ) {
                        isShowingSettingsSheet = true
                    }

                    Spacer()
                }
                .padding(.leading, PocketIonSpacing.s20)
                .padding(.bottom, PocketIonSpacing.s16)
            }
            .opacity(backgroundContentOpacity)
            .animation(AntigravityMotion.sheetScrimFade(reduceMotion: reduceMotion), value: isShowingConnectSheet)

            // Floating "Connect to Remote Host" Liquid Glass Overlay Card (Boards 007 & 008)
            if isShowingConnectSheet {
                AntigravityTheme.sheetScrimOverlay
                    .ignoresSafeArea()
                    .contentShape(Rectangle())
                    .onTapGesture {
                        dismissConnectSheet()
                    }
                    .transition(.opacity)
                    .accessibilityIdentifier("welcome-connect-scrim")
                    .zIndex(10)

                VStack {
                    Spacer()
                    connectRemoteHostCard
                        .offset(y: max(0, connectSheetDragOffset))
                        .gesture(
                            DragGesture(minimumDistance: 8, coordinateSpace: .local)
                                .onChanged { value in
                                    if value.translation.height > 0 {
                                        connectSheetDragOffset = value.translation.height
                                    }
                                }
                                .onEnded { value in
                                    let projectedExtra = value.predictedEndTranslation.height - value.translation.height
                                    let shouldDismiss = value.translation.height > 88 || projectedExtra > 120
                                    if shouldDismiss {
                                        let velocity = min(max(projectedExtra / 120.0, 0.0), 10.0)
                                        dismissConnectSheet(initialVelocity: velocity)
                                    } else {
                                        withAnimation(AntigravityMotion.sheetDismiss(reduceMotion: reduceMotion)) {
                                            connectSheetDragOffset = 0
                                        }
                                    }
                                }
                        )
                }
                .padding(.horizontal, PocketIonSpacing.s10)
                .padding(.bottom, PocketIonSpacing.s10)
                .transition(
                    reduceMotion
                        ? .opacity
                        : .move(edge: .bottom).combined(with: .opacity)
                )
                .zIndex(11)
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("welcome-screen")
        .onChange(of: store.isConnectingToBackend) { _, connecting in
            if connecting && isShowingConnectSheet {
                dismissConnectSheet()
            }
        }
        .onChange(of: store.connectionStatusText) { _, newStatus in
            if newStatus.contains("Expired"),
               !store.hasPairedBackend,
               !store.lastScannedRelayURL.isEmpty,
               activeModalSheet == nil {
                dismissConnectSheet()
                pendingRelayURL = store.lastScannedRelayURL
                shouldClearGoogleCookiesOnSignIn = false
                presentModalSheet(.googleSignIn)
            }
        }
        .onDisappear {
            onModalPresentationChanged?(false)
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
                    clearExistingSession: shouldClearGoogleCookiesOnSignIn,
                    hostDisplayName: store.signInComputerName(relayURL: targetRelayURL),
                    onAuthenticated: { cookieHeader, finalURL, detectedAuthUser, detectedRelayApiKey in
                        // Defer flipping `store.hasPairedBackend = true` until `onDismiss` fires so
                        // `AntigravityRootContainerView` never destroys this presenting view while
                        // UIKit is still dismissing the sheet (which can orphan a touch-blocking modal layer).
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
                        shouldClearGoogleCookiesOnSignIn = false
                        activeModalSheet = nil
                    },
                    onDismiss: {
                        pendingCloudSignInPayload = nil
                        shouldClearGoogleCookiesOnSignIn = false
                        activeModalSheet = nil
                    }
                )
            }
        }
    }

    // MARK: - Hero Action Area (Boards 006, 008, 009)

    @ViewBuilder
    private var heroActionArea: some View {
        if isCheckingOrConnecting {
            // The ring of the tile above turns: who it connects to, and Cancel.
            VStack(spacing: PocketIonSpacing.s14) {
                UsualRingUnderStillMark()

                Text(
                    store.isConnectingToBackend
                        ? CloudRelaySignInWords.connectingTo(store.connectingComputerName, lang)
                        : lang.t("Checking saved connection…", "正在检查已保存的连接…")
                )
                .pocketIonFont(.subhead, maxPointSize: 18)
                .foregroundStyle(AntigravityTheme.inkSecondary)
                .multilineTextAlignment(.center)
                .lineLimit(2)

                if store.isConnectingToBackend {
                    Button {
                        store.cancelPendingConnectionAttempt()
                    } label: {
                        Text(PocketIonWords.cancel(lang))
                            .pocketIonFont(.subheadSemibold, maxPointSize: 18)
                            .foregroundStyle(AntigravityTheme.inkReading)
                            .padding(.horizontal, 18)
                            .frame(minHeight: PocketIonMetrics.minTouchTargetPt)
                            .contentShape(Capsule())
                    }
                    .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.96, pressedOpacity: 0.80))
                    .accessibilityIdentifier("btn-welcome-cancel-connecting")
                }
            }
            .frame(minHeight: 52)
        } else {
            VStack(spacing: PocketIonSpacing.s14) {
                if isSessionExpired {
                    // Board 008: Borderless Coral "Session expired" pill (auth failure -> red)
                    Button {
                        presentConnectSheet()
                    } label: {
                        HStack(spacing: PocketIonSpacing.s6) {
                            Image(systemName: "exclamationmark.circle.fill")
                                .font(.system(size: PocketIonMetrics.IconSize.badge, weight: .semibold))
                            Text(lang.t("Session expired", "登录已过期"))
                                .pocketIonFont(.chrome, maxPointSize: 16)
                                .lineLimit(1)
                        }
                        .foregroundStyle(PocketIonAccentSlot.coral.textColor)
                        .padding(.horizontal, PocketIonSpacing.s14)
                        .frame(height: PocketIonMetrics.FilterPill.height)
                        .background(
                            Capsule()
                                .fill(PocketIonAccentSlot.coral.softCarrierFill)
                        )
                    }
                    .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.96, pressedOpacity: 0.85))
                    .accessibilityIdentifier("badge-welcome-session-expired")
                } else if !isShowingConnectSheet,
                          let errorText = store.connectionErrorText,
                          !errorText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                    welcomeErrorBannerCard(
                        title: errorText,
                        detailText: nil,
                        showsRetryButton: CloudRelaySignInUXPolicy.shouldShowDirectRetryOnWelcome(
                            hasLastScannedRelayURL: !store.lastScannedRelayURL.isEmpty,
                            isSessionExpired: isSessionExpired,
                            errorText: errorText
                        )
                    )
                    .frame(maxWidth: 320, alignment: .leading)
                }

                // Hide the background Get Started pill while the expired Connect sheet is covering the screen (Board 008)
                if !(isSessionExpired && isShowingConnectSheet) {
                    PocketIonCapsuleButton(
                        lang.t("Get Started", "开始使用"),
                        role: .prominent,
                        size: .large,
                        accessibilityIdentifier: "btn-welcome-get-started"
                    ) {
                        presentConnectSheet()
                    }
                    .frame(minWidth: 196)
                }
            }
        }
    }

    // MARK: - Inline Collapsible Coral Error Card (Board 008)

    private func welcomeErrorBannerCard(
        title: String,
        detailText: String?,
        showsRetryButton: Bool
    ) -> some View {
        let hasDetail = detailText.map { !$0.isEmpty } ?? false
        return VStack(alignment: .leading, spacing: PocketIonSpacing.s8) {
            Button {
                withAnimation(AntigravityMotion.disclosure(reduceMotion: reduceMotion)) {
                    isErrorBannerExpanded.toggle()
                }
            } label: {
                HStack(alignment: .center, spacing: PocketIonSpacing.s8) {
                    Image(systemName: "exclamationmark.triangle.fill")
                        .font(.system(size: PocketIonMetrics.IconSize.badge, weight: .semibold))
                        .foregroundStyle(PocketIonAccentSlot.coral.textColor)
                        .accessibilityHidden(true)

                    Text(title)
                        .pocketIonFont(.footnoteSemibold, maxPointSize: 16)
                        .foregroundStyle(PocketIonAccentSlot.coral.textColor)
                        .multilineTextAlignment(.leading)
                        .lineLimit(isErrorBannerExpanded ? nil : 2)
                        .fixedSize(horizontal: false, vertical: true)

                    Spacer(minLength: PocketIonSpacing.s4)

                    Image(systemName: "chevron.down")
                        .font(.system(size: PocketIonMetrics.IconSize.inline, weight: .semibold))
                        .foregroundStyle(PocketIonAccentSlot.coral.textColor)
                        .rotationEffect(.degrees(isErrorBannerExpanded ? 180 : 0))
                        .animation(AntigravityMotion.chevronRotate(reduceMotion: reduceMotion), value: isErrorBannerExpanded)
                        .accessibilityHidden(true)
                }
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)

            if isErrorBannerExpanded {
                if hasDetail, let detailText {
                    Text(detailText)
                        .pocketIonFont(.monoSmall, maxPointSize: 14)
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .multilineTextAlignment(.leading)
                        .fixedSize(horizontal: false, vertical: true)
                }

                if showsRetryButton {
                    PocketIonCapsuleButton(
                        lang.t("Retry Connection", "重试连接"),
                        systemImage: "arrow.clockwise",
                        role: .secondary,
                        size: .compact,
                        accessibilityIdentifier: "btn-welcome-retry-connection"
                    ) {
                        store.connectionErrorText = nil
                        let retryTarget = store.lastScannedRelayURL
                        Task {
                            await initiateCloudRelayConnection(targetInput: retryTarget)
                        }
                    }
                }
            }
        }
        .padding(.horizontal, PocketIonSpacing.s12)
        .padding(.vertical, PocketIonSpacing.s10)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(
            RoundedRectangle(cornerRadius: PocketIonSpacing.s16, style: .continuous)
                .fill(PocketIonAccentSlot.coral.softCarrierFill)
        )
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("welcome-error-banner")
    }

    // MARK: - Floating "Connect to Remote Host" Liquid Glass Card (Boards 007 & 008)

    private var connectRemoteHostCard: some View {
        let showGoogleSignInFirst = isSessionExpired || hasRelayRetryAction
        let cardShape = RoundedRectangle(cornerRadius: PocketIonRadii.compactSheet, style: .continuous)
        let errorCardTitle: String = isSessionExpired
            ? lang.t(
                "Google sign-in for \(expiredHostDisplayName) expired",
                "\(expiredHostDisplayName) 的 Google 登录已过期"
            )
            : (store.connectionErrorText ?? lang.t("Connection failed", "连接失败"))
        let errorCardDetail: String? = {
            if isSessionExpired {
                let raw = store.connectionErrorText?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
                if !raw.isEmpty {
                    return raw
                }
                return lang.t("relay 401 · Google session expired", "relay 401 · Google 会话已过期")
            }
            return nil
        }()

        return VStack(spacing: PocketIonSpacing.s14) {
            // Grabber handle (36x5pt per Board 007/008)
            Capsule()
                .fill(AntigravityTheme.inkMuted.opacity(0.55))
                .frame(width: 36, height: 5)
                .accessibilityHidden(true)

            VStack(spacing: PocketIonSpacing.s10) {
                Text(lang.t("Connect to Remote Host", "连接远程主机"))
                    .pocketIonFont(.title2, maxPointSize: 25)
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .multilineTextAlignment(.center)
                    .padding(.top, PocketIonSpacing.s4)

                let whatToDo = showGoogleSignInFirst
                    ? lang.t(
                        "Sign in with Google again, or scan a new QR code.",
                        "请重新登录 Google，或扫描新的配对二维码。"
                    )
                    : RemoteControlPairingGuide.welcome(lang)
                Text(whatToDo)
                    .accessibilityLabel(RemoteControlPairingGuide.spoken(whatToDo))
                    .pocketIonFont(.subhead, maxPointSize: 17)
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .multilineTextAlignment(.center)
                    .lineSpacing(PocketIonSpacing.s4)
                    .padding(.horizontal, PocketIonSpacing.s8)
            }

            // Board 008: Inline collapsible Coral error card inside the Connect sheet
            if hasErrorDetailForConnectSheet {
                welcomeErrorBannerCard(
                    title: errorCardTitle,
                    detailText: errorCardDetail,
                    showsRetryButton: !store.lastScannedRelayURL.isEmpty
                )
            }

            if showGoogleSignInFirst {
                // Board 008 action stack: Monochrome Primary Google Sign-In + Well Secondary QR Code
                VStack(spacing: PocketIonSpacing.s10) {
                    PocketIonCapsuleButton(
                        lang.t("Sign in with Google", "使用 Google 登录"),
                        role: .prominent,
                        size: .large,
                        isFullWidth: true,
                        accessibilityIdentifier: "btn-welcome-google-signin"
                    ) {
                        dismissConnectSheet()
                        pendingRelayURL = store.lastScannedRelayURL
                        shouldClearGoogleCookiesOnSignIn = false
                        presentModalSheet(.googleSignIn)
                    }

                    PocketIonCapsuleButton(
                        lang.t("Pair via QR Code", "扫描二维码配对"),
                        systemImage: "qrcode",
                        role: .secondary,
                        size: .large,
                        isFullWidth: true,
                        accessibilityIdentifier: "btn-welcome-scan-qr"
                    ) {
                        dismissConnectSheet()
                        presentModalSheet(.qrScanner)
                    }
                }
            } else {
                // Board 007 action stack: Monochrome Primary QR Code + bright inkReading Offline Demo
                VStack(spacing: PocketIonSpacing.s6) {
                    PocketIonCapsuleButton(
                        lang.t("Pair via QR Code", "扫描二维码配对"),
                        systemImage: "qrcode",
                        role: .prominent,
                        size: .large,
                        isFullWidth: true,
                        accessibilityIdentifier: "btn-welcome-scan-qr"
                    ) {
                        dismissConnectSheet()
                        presentModalSheet(.qrScanner)
                    }

                    Button {
                        dismissConnectSheet()
                        store.enterInteractiveDemoMode()
                        onConnected?()
                    } label: {
                        Text(lang.t("Try Offline Demo", "体验离线演示模式"))
                            .pocketIonFont(.subheadSemibold, maxPointSize: 18)
                            .foregroundStyle(AntigravityTheme.inkReading)
                            .frame(maxWidth: .infinity, minHeight: PocketIonMetrics.Button.regularHeight)
                            .contentShape(Capsule())
                    }
                    .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.97, pressedOpacity: 0.82))
                    .accessibilityIdentifier("btn-welcome-demo")
                }
            }
        }
        .padding(.top, PocketIonSpacing.s10)
        .padding(.horizontal, 18)
        .padding(.bottom, 18)
        .frame(maxWidth: .infinity)
        .antigravityLiquidGlassPopover(cornerRadius: PocketIonRadii.compactSheet)
        .clipShape(cardShape)
        .accessibilityElement(children: .contain)
        .accessibilityAddTraits(.isModal)
        .accessibilityIdentifier("sheet-connect-remote-host")
    }

    // MARK: - Helpers

    private func presentConnectSheet() {
        connectSheetDragOffset = 0
        withAnimation(AntigravityMotion.sheetPresent(reduceMotion: reduceMotion)) {
            isShowingConnectSheet = true
        }
    }

    private func dismissConnectSheet(initialVelocity: CGFloat = 0) {
        withAnimation(AntigravityMotion.sheetDismiss(initialVelocity: initialVelocity, reduceMotion: reduceMotion)) {
            isShowingConnectSheet = false
            connectSheetDragOffset = 0
        }
    }

    private func presentModalSheet(_ sheet: WelcomeModalSheet) {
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
        let parsed = RemoteHostInstance.parseRemoteControlTarget(effectiveURL)
        let displayHost = RemoteHostInstance.friendlyPlaceholderHostName(
            from: parsed?.instanceId,
            channel: .cloudRelay
        )
        activeStore.beginOptimisticConnectingSession(
            hostName: displayHost,
            channel: .cloudRelay,
            endpointURLString: effectiveURL,
            instanceId: parsed?.instanceId,
            deepLinkedConversationId: parsed?.conversationId
        )
        onConnectedCallback?()
        Task {
            let ok = await activeStore.connectCloudRelay(
                relayURLString: effectiveURL,
                sessionCookie: payload.cookieHeader,
                authUser: payload.authUser,
                relayApiKey: payload.relayApiKey,
                ignoreCachedRelayApiKey: (payload.relayApiKey?.isEmpty == false)
            )
            if ok {
                AntigravityHaptics.worked()
                onConnectedCallback?()
            } else if activeStore.connectionErrorText != nil {
                AntigravityHaptics.failed()
            }
        }
    }

    private func handleScannedQRValue(_ raw: String) {
        let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return }
        store.connectionErrorText = nil
        if RemoteHostInstance.isDirectLANPairingURI(trimmed) {
            let activeStore = store
            let onConnectedCallback = onConnected
            if let comps = URLComponents(string: trimmed),
               let targetURL = comps.queryItems?.first(where: { $0.name == "url" })?.value {
                let name = comps.queryItems?.first(where: { $0.name == "name" })?.value ?? "Desktop"
                activeStore.beginOptimisticConnectingSession(
                    hostName: name,
                    channel: .directHost,
                    endpointURLString: targetURL
                )
                onConnectedCallback?()
            }
            Task {
                let ok = await activeStore.connectWithPairingURI(trimmed, fallbackCookie: "")
                if ok {
                    onConnectedCallback?()
                } else if activeStore.connectionErrorText != nil {
                    AntigravityHaptics.failed()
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
            if CloudRelaySignInUXPolicy.shouldAutoPresentSignInAfterDirectRetryFailure(
                statusText: store.connectionStatusText,
                errorText: store.connectionErrorText
            ) {
                shouldClearGoogleCookiesOnSignIn = false
                presentModalSheet(.googleSignIn)
            } else if store.connectionErrorText != nil {
                AntigravityHaptics.failed()
            }
            return
        }

        shouldClearGoogleCookiesOnSignIn = false
        presentModalSheet(.googleSignIn)
    }
}
