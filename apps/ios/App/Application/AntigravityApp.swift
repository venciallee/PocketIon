import SwiftUI
import AntigravityData
#if canImport(UIKit)
import UIKit
#endif

@main
public struct AntigravityApp: App {
    @Environment(\.scenePhase) private var scenePhase
    @State private var store: AntigravitySessionStore
    @State private var activeVerifyCase: ESDDVerifySceneCase?
    @State private var activeShowcaseCase: ShowcaseSceneCase?
    @State private var launchAppearanceOverride: AppAppearanceMode?
    /// Once in the life of the process, whatever window asks for it.
    @State private var launch: LaunchMotion

    public init() {
        let initSignpost = AntigravityPerfSignpost.begin(AntigravityPerfSignpost.appLaunchInit)
        defer { AntigravityPerfSignpost.end(AntigravityPerfSignpost.appLaunchInit, initSignpost) }
        let launchCase = DebugSceneFactory.launchVerifyCase()
        let showcaseCase = DebugSceneFactory.launchShowcaseCase()
        let isSettingsVerify = DebugSceneFactory.isVerifySettingsLaunch()
        let appearanceOverride = DebugSceneFactory.launchAppearanceOverride()
        if launchCase != nil || showcaseCase != nil || isSettingsVerify {
            PageNow.standsAt = AntigravitySessionStore.verificationNow
        }
        let initialStore: AntigravitySessionStore
        if let launchCase {
            initialStore = AntigravitySessionStore.makeESDDVerificationStore()
            initialStore.configureForVerifyScene(launchCase)
        } else if let showcaseCase {
            switch showcaseCase {
            case .richMediaStress:
                initialStore = AntigravitySessionStore.makeRichMediaStressVerificationStore()
            case .markdownPreviewStress:
                initialStore = AntigravitySessionStore.makeMarkdownPreviewStressVerificationStore()
            case .stepsRailRunning:
                initialStore = AntigravitySessionStore.makeStepsRailVerificationStore(mode: .running)
            case .stepsRailDone:
                initialStore = AntigravitySessionStore.makeStepsRailVerificationStore(mode: .done)
            case .stepsRailOpen:
                initialStore = AntigravitySessionStore.makeStepsRailVerificationStore(mode: .open)
            case .stepsRailWaiting:
                initialStore = AntigravitySessionStore.makeStepsRailVerificationStore(mode: .waiting)
            case .activitySwarm:
                initialStore = AntigravitySessionStore.makeSwarmVerificationStore()
            case .tableGroups:
                initialStore = AntigravitySessionStore.makeTablesVerificationStore(mode: .groups)
            case .tableWide:
                initialStore = AntigravitySessionStore.makeTablesVerificationStore(mode: .wide)
            case .tableNames:
                initialStore = AntigravitySessionStore.makeTablesVerificationStore(mode: .names)
            case .sidebarPinned, .sidebarOffline, .sidebarFolded:
                initialStore = AntigravitySessionStore.makeSidebarVerificationStore(
                    isOffline: showcaseCase == .sidebarOffline,
                    isFolded: showcaseCase == .sidebarFolded
                )
            default:
                initialStore = AntigravitySessionStore.makeESDDVerificationStore()
            }
            initialStore.isInitialSessionCheckComplete = true
            showcaseCase.prepare(initialStore)
            if showcaseCase == .liveActivityLive || showcaseCase.isSheet || showcaseCase.isConversationSheet {
                initialStore.configureForVerifyScene(.chatAndComposer)
            }
            showcaseCase.setUpArtifacts(in: initialStore)
            showcaseCase.setUpConversationSheet(in: initialStore)
        } else if isSettingsVerify {
            initialStore = AntigravitySessionStore.makeESDDVerificationStore()
            initialStore.selectedTab = .agents
            initialStore.activeRoute = .pairingSettings
            initialStore.isInitialSessionCheckComplete = true
        } else {
            if ProcessInfo.processInfo.environment["ANTIGRAVITY_UITEST_RESET_STATE"] == "1" {
                let defaults = UserDefaults.standard
                defaults.removeObject(forKey: "antigravity.ios.composerDrafts.v1")
                defaults.removeObject(forKey: "antigravity.ios.selectedProjectByScope.v1")
                defaults.removeObject(forKey: "antigravity.ios.permissionPreset.local")
                defaults.removeObject(forKey: "antigravity.ios.permissionPreset.remote")
                defaults.removeObject(forKey: "antigravity.kmp.composerDrafts.v1")
                // Without this, a test can pass on the name that an earlier test saved.
                defaults.removeObject(forKey: "antigravity.userDisplayName.v1")
                // The on-disk projection cache (Swift LocalProjectionStore and KMP kmp_storage) also
                // survives a relaunch. A summary cached by the previous test, or by the previous
                // iteration of the same test, can then win over the mock server's fresh one (the mock's
                // clock only moves forward), so a run the server reports as RUNNING shows as idle and a
                // follow-up that should queue is sent at once. Each UI test starts from an empty cache.
                let fm = FileManager.default
                for base in [
                    fm.urls(for: .applicationSupportDirectory, in: .userDomainMask).first,
                    fm.urls(for: .cachesDirectory, in: .userDomainMask).first,
                ].compactMap({ $0 }) {
                    try? fm.removeItem(at: base.appendingPathComponent("AntigravityProjections", isDirectory: true))
                }
            }
            initialStore = AntigravitySessionStore.makeLiveStore()
            Self.attachLiveWebKitCookieBridge(to: initialStore)
            initialStore.prepareFastLaunchSessionState()
            // On a busy machine a test comes too late for the two seconds of a toast.
            if ProcessInfo.processInfo.environment["ANTIGRAVITY_UITEST_KEEP_TOASTS"] == "1" {
                initialStore.actionFeedbackAutoDismissEnabled = false
            }
        }
        if let appearanceOverride {
            initialStore.appearancePreferences.appearanceMode = appearanceOverride
        }
        if launchCase != nil || showcaseCase != nil, let language = DebugSceneFactory.launchLanguageOverride() {
            initialStore.appearancePreferences.language = language
        }
        initialStore.onFeel = { AntigravityHaptics.play($0) }
        self._store = State(initialValue: initialStore)
        self._activeVerifyCase = State(initialValue: launchCase)
        self._activeShowcaseCase = State(initialValue: showcaseCase)
        self._launchAppearanceOverride = State(initialValue: appearanceOverride)
        let launch = LaunchMotion(
            isStaged: launchCase != nil || showcaseCase != nil || initialStore.isVerificationMode
                || LaunchMotion.isUITest(ProcessInfo.processInfo.environment)
        )
        self._launch = State(initialValue: launch)
        LaunchMotion.ofThisProcess = launch
        if launchCase == nil && showcaseCase == nil && !isSettingsVerify {
            initialStore.onMarkReadNotificationClear = { cascadeId in
                NotificationCoordinator.shared.clearDeliveredNotifications(forCascadeId: cascadeId)
            }
            NotificationCoordinator.shared.attachEarly(store: initialStore)
            LiveActivityCoordinator.shared.attach(store: initialStore)
            LiveActivityCoordinator.shared.registerBackgroundExpiryRefreshTask()
            WatchConnectivityBridge.shared.activateEarly(store: initialStore)
        }
    }

    @MainActor
    static func attachLiveWebKitCookieBridge(to targetStore: AntigravitySessionStore) {
        targetStore.liveCookieReader = { targetOrigin in
            let host = URL(string: targetOrigin)?.host ?? "antigravity.google.com"
            return await CloudRelayCookieExtractor.readGoogleCookieHeader(
                forHost: host,
                allowColdWebKitWakeup: false
            )
        }
        targetStore.liveCookieSetter = { originURLString, setCookieHeaders in
            CloudRelayLiveCookieCache.shared.applySetCookies(setCookieHeaders)
            Task(priority: .utility) { @MainActor in
                guard CloudRelayCookieExtractor.hasActiveWebKitSession else { return }
                await CloudRelayCookieExtractor.applySetCookieHeaders(
                    originURLString: originURLString,
                    setCookieHeaders: setCookieHeaders
                )
            }
        }
        targetStore.liveCookieSeeder = { originURLString, cookieHeader in
            CloudRelayLiveCookieCache.shared.update(cookieHeader)
            Task(priority: .utility) { @MainActor in
                guard CloudRelayCookieExtractor.hasActiveWebKitSession else { return }
                await CloudRelayCookieExtractor.seedCookieHeader(
                    originURLString: originURLString,
                    cookieHeader: cookieHeader
                )
            }
        }
        targetStore.liveCookieCleaner = {
            await CloudRelayCookieExtractor.clearGoogleCookies()
        }
        targetStore.liveSessionRenewer = { originURLString, reason in
            await CloudRelayHeadlessSessionRenewer.shared.renewSession(
                originURLString: originURLString,
                reason: reason
            )
        }
    }

    public var body: some Scene {
        WindowGroup {
            AntigravityRootContainerView(
                store: store,
                activeVerifyCase: $activeVerifyCase,
                activeShowcaseCase: activeShowcaseCase
            )
                .background(AntigravityTheme.canvasObsidian.ignoresSafeArea())
                #if DEBUG
                .modifier(LaunchWitness(launch: launch, store: store))
                #endif
                .environment(launch)
                .environment(\.appLanguage, store.appearancePreferences.language)
                .environment(\.pocketIonToastStore, store)
                .environment(\.locale, Locale(identifier: store.appearancePreferences.language.localeIdentifier))
                .knowsCommands(of: store)
                .preferredColorScheme(resolvedColorScheme)
                .onAppear {
                    applyUIKitWindowInterfaceStyle(resolvedColorScheme)
                    #if DEBUG
                    DebugFeelLog.startIfAsked()
                    #endif
                }
                .onChange(of: resolvedColorScheme) { _, newScheme in
                    applyUIKitWindowInterfaceStyle(newScheme)
                }
                .task {
                    store.startHostStatusUpdates()
                    await performInitialLaunchTask()
                }
                .modifier(WatchCompanionSyncModifier(store: store, isVerifyMode: activeVerifyCase != nil || activeShowcaseCase != nil))
                .modifier(WatchHostConnectivitySyncModifier(store: store, isVerifyMode: activeVerifyCase != nil || activeShowcaseCase != nil))
                .onChange(of: store.hasPairedBackend) { _, isPaired in
                    if isPaired { takePendingShares() }
                }
                .onChange(of: scenePhase) { oldPhase, newPhase in
                    handleScenePhaseChange(from: oldPhase, to: newPhase)
                }
                #if canImport(UIKit)
                .onReceive(NotificationCenter.default.publisher(for: UIApplication.protectedDataWillBecomeUnavailableNotification)) { _ in
                    guard activeVerifyCase == nil && activeShowcaseCase == nil else { return }
                    store.isAppInForeground = false
                    ShortBackgroundGraceCoordinator.shared.cancel(store: store)
                    LiveActivityCoordinator.shared.stopBackgroundLiveSync(
                        markPaused: true,
                        invokeSuspend: true,
                        allowWhenForeground: true,
                        fallbackSuspend: { store.suspendNetworkingForBackground() }
                    )
                }
                .onReceive(NotificationCenter.default.publisher(for: UIApplication.didReceiveMemoryWarningNotification)) { _ in
                    AntigravityImageCache.clearAll()
                    MarkdownASTCache.clearAll()
                    MarkdownInlineBuilder.clearCache()
                    SwiftUIInlinePillTextBuilder.clearCache()
                    UIKitInlineAttributedBuilder.clearCache()
                    store.handleMemoryWarning()
                }
                #endif
                .onOpenURL { url in
                    handleOpenURL(url)
                }
        }
    }

    @MainActor
    private func performInitialLaunchTask() async {
        let ttfdSignpost = AntigravityPerfSignpost.begin(AntigravityPerfSignpost.appLaunchTTFD)
        defer { AntigravityPerfSignpost.end(AntigravityPerfSignpost.appLaunchTTFD, ttfdSignpost) }
        guard activeVerifyCase == nil && activeShowcaseCase == nil && !store.isVerificationMode else {
            store.isInitialSessionCheckComplete = true
            store.isLaunchDataReady = true
            return
        }
        defer {
            store.isInitialSessionCheckComplete = true
        }
        let env = ProcessInfo.processInfo.environment
        #if DEBUG
        await DebugSceneFactory.leaveSharedFiles(environment: env)
        #endif
        let hasEnvEndpoint = !(env["ANTIGRAVITY_RELAY_URL"] ?? "").isEmpty
            || !(env["ANTIGRAVITY_BACKEND_URL"] ?? "").isEmpty
        // Prioritize KMP bring-up at `.userInitiated` only when restoring a paired host or env target;
        // on fresh unpaired installs, run at `.utility` so Kotlin/Native GC init never contends with Frame 0 layout.
        let kmpBootPriority: TaskPriority = (store.hasPairedBackend || hasEnvEndpoint) ? .userInitiated : .utility
        let kmpInitTask: Task<(any AntigravityKmpEnginePort)?, Never>? = (store.kmpEngine == nil)
            ? Task.detached(priority: kmpBootPriority) {
                KmpCoreEngineAdapter.makeDefault()
            }
            : nil

        // Load non-critical preferences concurrently; defer App Group & Companion XPC
        // services slightly past Frame 0 so they never contend with initial launch or handshake start.
        let activeStore = store
        let appearanceOverride = launchAppearanceOverride
        #if canImport(UIKit)
        let isForegroundAtLaunch = (UIApplication.shared.applicationState != .background)
        #else
        let isForegroundAtLaunch = (scenePhase != .background)
        #endif
        // Set foreground flag synchronously BEFORE disk hydration / network handshake fires
        // `.onChange` bursts, while yielding Frame 0 before querying ActivityKit XPC (`Activity.activities`).
        activeStore.isAppInForeground = isForegroundAtLaunch
        await Task.yield()
        LiveActivityCoordinator.shared.setAppForeground(isForegroundAtLaunch, store: activeStore)
        Task(priority: .utility) {
            await activeStore.loadPersistedV233Preferences()
            if let appearanceOverride {
                activeStore.appearancePreferences.appearanceMode = appearanceOverride
            }
            try? await Task.sleep(for: .milliseconds(400))
            NotificationCoordinator.shared.attach(store: activeStore)
            WatchConnectivityBridge.shared.attach(store: activeStore)
        }
        // The launch picture goes with what the phone has stored, before anything is asked of the network.
        let saved = hasEnvEndpoint ? nil : await store.hydrateForLaunch()
        if let relayURL = env["ANTIGRAVITY_RELAY_URL"], !relayURL.isEmpty {
            let cookie = env["ANTIGRAVITY_RELAY_COOKIE"] ?? ""
            let authUser = env["ANTIGRAVITY_AUTHUSER"]
            let relayApiKey = env[SAPISIDHashGenerator.relayApiKeyEnvVarName]
            if store.kmpEngine == nil, let kmpInitTask {
                store.kmpEngine = await kmpInitTask.value
            }
            _ = await store.connectCloudRelay(
                relayURLString: relayURL,
                sessionCookie: cookie,
                authUser: authUser,
                relayApiKey: relayApiKey,
                hostName: env["ANTIGRAVITY_HOST_NAME"] ?? "Antigravity Desktop"
            )
            await store.consumePendingLiveActivityActions()
        } else if let backendURL = env["ANTIGRAVITY_BACKEND_URL"], !backendURL.isEmpty {
            let csrf = env["ANTIGRAVITY_CSRF_TOKEN"] ?? ""
            let sha256 = env["ANTIGRAVITY_CERT_SHA256"]
            if store.kmpEngine == nil, let kmpInitTask {
                store.kmpEngine = await kmpInitTask.value
            }
            _ = await store.connectDirectLAN(
                endpointURLString: backendURL,
                csrfToken: csrf,
                certSHA256: sha256,
                hostName: env["ANTIGRAVITY_HOST_NAME"] ?? "Desktop"
            )
            await store.consumePendingLiveActivityActions()
        } else if let saved {
            takePendingShares()
            let launchCacheState = (!store.summaries.isEmpty || !store.hosts.isEmpty) ? "hit" : "miss"
            _ = store.launchResumeTimeline.beginSession(
                trigger: .coldLaunch,
                connectGeneration: Int(store.hostSwitchGeneration),
                targetHostId: saved.resolvedInstanceUuid ?? store.activeHost.instanceId,
                cacheState: launchCacheState
            )
            _ = store.launchResumeTimeline.markMilestone(LaunchResumeTimeline.stageCredentialsReady)
            if launchCacheState == "hit" {
                _ = store.launchResumeTimeline.markMilestone(LaunchResumeTimeline.stageFirstContent)
                _ = store.launchResumeTimeline.markMilestone(LaunchResumeTimeline.stageInteractive)
            }
            if saved.channel == .cloudRelay,
               let savedCookie = saved.sessionCookie,
               SAPISIDHashGenerator.hasRequiredGoogleAuthCookies(savedCookie) {
                CloudRelayLiveCookieCache.shared.update(savedCookie)
            }
            if store.kmpEngine == nil, let kmpInitTask {
                store.kmpEngine = await kmpInitTask.value
            }
            store.kmpEngine?.beginLaunchOrResumeSession(
                triggerLabel: LaunchResumeTrigger.coldLaunch.rawValue,
                targetHostId: saved.resolvedInstanceUuid ?? store.activeHost.instanceId,
                cacheState: launchCacheState
            )
            let connected = await store.connectSavedCredentials(saved)
            // Safety fallback: if Keychain cookie hit 401 before WebKit was woken, check WKWebsiteDataStore once.
            if !connected,
               saved.channel == .cloudRelay,
               store.isCloudReauthRequired,
               !CloudRelayCookieExtractor.hasActiveWebKitSession {
                let targetHost = RemoteHostInstance.parseRemoteControlTarget(saved.endpointURLString)
                    .flatMap { URL(string: $0.relayOrigin)?.host } ?? "antigravity.google.com"
                if let webKitCookie = await CloudRelayCookieExtractor.readGoogleCookieHeader(
                    forHost: targetHost,
                    allowColdWebKitWakeup: true,
                    allowEmptyCookieWarmup: true
                ),
                   SAPISIDHashGenerator.hasRequiredGoogleAuthCookies(webKitCookie),
                   webKitCookie != saved.sessionCookie {
                    var refreshed = saved
                    refreshed.sessionCookie = webKitCookie
                    _ = await store.connectSavedCredentials(refreshed)
                }
            }
            await store.consumePendingLiveActivityActions()
        } else if store.kmpEngine == nil, let kmpInitTask {
            Task(priority: .utility) {
                if activeStore.kmpEngine == nil {
                    activeStore.kmpEngine = await kmpInitTask.value
                }
            }
        }
    }

    @MainActor
    private func handleScenePhaseChange(from oldPhase: ScenePhase, to newPhase: ScenePhase) {
        guard activeVerifyCase == nil && activeShowcaseCase == nil else { return }
        switch newPhase {
        case .inactive:
            // Transitioning out of active foreground (Home swipe / app switch / screen lock):
            // request the Dynamic Island Live Activity while SpringBoard still allows foreground requests.
            if oldPhase == .active {
                store.isAppInForeground = false
                LiveActivityCoordinator.shared.setAppForeground(false, store: store)
            }
        case .background:
            launch.wentToBackground()
            store.isAppInForeground = false
            LiveActivityCoordinator.shared.setAppForeground(false, store: store)
            WatchConnectivityBridge.shared.sync(with: store, immediate: true)
            LiveActivityCoordinator.shared.beginBackgroundLiveSyncIfNeeded(store: store) {
                ShortBackgroundGraceCoordinator.shared.schedule(store: store)
            }
        case .active:
            // User entered/returned to the app: cancel any pending short-background suspension
            // so quick app switches (<12s) keep warm HTTP/2 connections & streams alive.
            ShortBackgroundGraceCoordinator.shared.cancel(store: store)
            store.isAppInForeground = true
            LiveActivityCoordinator.shared.setAppForeground(true, store: store)
            applyUIKitWindowInterfaceStyle(resolvedColorScheme)
            // The share sheet cannot open the app itself, so what it left is picked up here.
            if store.isInitialSessionCheckComplete { takePendingShares() }
            if case .cascadeChat(let cid) = store.activeRoute, !cid.isEmpty {
                if store.isUnsentLocalNewConversation(cid) {
                    store.isLoadingSteps = false
                    store.isSyncingLatestSteps = false
                } else {
                    let isEmpty = (store.stepsByCascadeId[cid] ?? []).isEmpty
                    if isEmpty {
                        store.isLoadingSteps = true
                    }
                    let returnedFromBackground = oldPhase == .background
                        || store.isNetworkingSuspended
                        || !store.isLiveBackendConnected
                    if returnedFromBackground
                        && (store.hasPairedBackend || store.isLiveBackendConnected)
                        && store.isDeviceNetworkReachable {
                        store.isSyncingLatestSteps = true
                    }
                    // While networking is suspended or foreground resume is resetting the transport pool,
                    // `resumeNetworkingFromForeground()` below performs the single post-restore sync,
                    // so never fire a doomed duplicate sync here.
                    if !store.isNetworkingSuspended
                        && !store.isResumingForegroundNetworking
                        && (!store.hasActiveStepSync(for: cid) || returnedFromBackground || store.isSyncingLatestSteps) {
                        store.syncStepsForCascade(
                            cid,
                            pollUntilIdle: true,
                            forceRefresh: isEmpty,
                            showLatestSyncIndicator: store.isSyncingLatestSteps || returnedFromBackground
                        )
                    }
                }
            }
            guard store.isNetworkingSuspended
                    || (store.isInitialSessionCheckComplete && !store.isConnectingToBackend && store.hasPairedBackend && !store.isLiveBackendConnected) else {
                WatchConnectivityBridge.shared.sync(with: store, immediate: true, force: true)
                if oldPhase == .inactive
                    && store.isInitialSessionCheckComplete
                    && !store.isConnectingToBackend
                    && store.hasPairedBackend
                    && store.activeHost.channel == .cloudRelay {
                    let activeStore = store
                    Task {
                        await activeStore.refreshAvailableRelayHostsIfStale(
                            minIntervalSeconds: 5.0,
                            verifyEndToEnd: false
                        )
                    }
                }
                return
            }
            let activeStore = store
            Task {
                await activeStore.resumeNetworkingFromForeground()
                await activeStore.consumePendingLiveActivityActions()
                LiveActivityCoordinator.shared.setAppForeground(true, store: activeStore)
                WatchConnectivityBridge.shared.sync(with: activeStore, immediate: true, force: true)
            }
        @unknown default:
            break
        }
    }

    @MainActor
    private func takePendingShares() {
        let activeStore = store
        Task { await activeStore.consumePendingShares() }
    }

    @MainActor
    private func handleOpenURL(_ url: URL) {
        if let sceneCase = DebugSceneFactory.resolveDeepLink(url) {
            let deepLinkAppearance = DebugSceneFactory.resolveDeepLinkAppearance(url)
            if !store.isVerificationMode {
                PageNow.standsAt = AntigravitySessionStore.verificationNow
                let verifyStore = AntigravitySessionStore.makeESDDVerificationStore()
                verifyStore.configureForVerifyScene(sceneCase)
                if let deepLinkAppearance {
                    verifyStore.appearancePreferences.appearanceMode = deepLinkAppearance
                }
                store = verifyStore
            } else {
                store.configureForVerifyScene(sceneCase)
                if let deepLinkAppearance {
                    store.appearancePreferences.appearanceMode = deepLinkAppearance
                }
            }
            launchAppearanceOverride = deepLinkAppearance
            activeVerifyCase = sceneCase
            activeShowcaseCase = nil
            return
        }
        if let showcaseCase = DebugSceneFactory.resolveShowcaseDeepLink(url) {
            let deepLinkAppearance = DebugSceneFactory.resolveDeepLinkAppearance(url)
            PageNow.standsAt = AntigravitySessionStore.verificationNow
            let showcaseStore: AntigravitySessionStore
            switch showcaseCase {
            case .richMediaStress:
                showcaseStore = AntigravitySessionStore.makeRichMediaStressVerificationStore()
            case .markdownPreviewStress:
                showcaseStore = AntigravitySessionStore.makeMarkdownPreviewStressVerificationStore()
            case .stepsRailRunning:
                showcaseStore = AntigravitySessionStore.makeStepsRailVerificationStore(mode: .running)
            case .stepsRailDone:
                showcaseStore = AntigravitySessionStore.makeStepsRailVerificationStore(mode: .done)
            case .stepsRailOpen:
                showcaseStore = AntigravitySessionStore.makeStepsRailVerificationStore(mode: .open)
            case .stepsRailWaiting:
                showcaseStore = AntigravitySessionStore.makeStepsRailVerificationStore(mode: .waiting)
            case .activitySwarm:
                showcaseStore = AntigravitySessionStore.makeSwarmVerificationStore()
            case .tableGroups:
                showcaseStore = AntigravitySessionStore.makeTablesVerificationStore(mode: .groups)
            case .tableWide:
                showcaseStore = AntigravitySessionStore.makeTablesVerificationStore(mode: .wide)
            case .tableNames:
                showcaseStore = AntigravitySessionStore.makeTablesVerificationStore(mode: .names)
            case .sidebarPinned, .sidebarOffline, .sidebarFolded:
                showcaseStore = AntigravitySessionStore.makeSidebarVerificationStore(
                    isOffline: showcaseCase == .sidebarOffline,
                    isFolded: showcaseCase == .sidebarFolded
                )
            default:
                showcaseStore = AntigravitySessionStore.makeESDDVerificationStore()
            }
            showcaseCase.prepare(showcaseStore)
            if let deepLinkAppearance {
                showcaseStore.appearancePreferences.appearanceMode = deepLinkAppearance
            }
            store = showcaseStore
            launchAppearanceOverride = deepLinkAppearance
            activeVerifyCase = nil
            activeShowcaseCase = showcaseCase
            return
        }
        if let scheme = url.scheme?.lowercased(),
           (scheme == "pocketion" || scheme == "pocketagy" || scheme == "antigravity"),
           let host = url.host?.lowercased() {
            let pathId = url.path.trimmingCharacters(in: CharacterSet(charactersIn: "/"))
            switch host {
            case "share":
                takePendingShares()
                return
            case "cascade", "c":
                ShortBackgroundGraceCoordinator.shared.cancel(store: store)
                store.isAppInForeground = true
                LiveActivityCoordinator.shared.setAppForeground(true, store: store)
                if !pathId.isEmpty {
                    NotificationCoordinator.shared.clearDeliveredNotifications(forCascadeId: pathId)
                    store.selectCascade(pathId, prioritizeLatestRefresh: true)
                }
                resumeForegroundNetworkingIfNeededAfterDeepLink()
                return
            case "changes", "diff":
                ShortBackgroundGraceCoordinator.shared.cancel(store: store)
                store.isAppInForeground = true
                LiveActivityCoordinator.shared.setAppForeground(true, store: store)
                if !pathId.isEmpty {
                    store.selectCascade(pathId)
                }
                store.activeRoute = .turnDiffReview
                resumeForegroundNetworkingIfNeededAfterDeepLink()
                return
            case "artifact", "plan":
                ShortBackgroundGraceCoordinator.shared.cancel(store: store)
                store.isAppInForeground = true
                LiveActivityCoordinator.shared.setAppForeground(true, store: store)
                if !pathId.isEmpty {
                    store.selectCascade(pathId)
                }
                store.activeRoute = .planReview
                resumeForegroundNetworkingIfNeededAfterDeepLink()
                return
            default:
                break
            }
        }
        let rawURL = url.absoluteString
        if RemoteHostInstance.isDirectLANPairingURI(rawURL)
            || RemoteHostInstance.parseRemoteControlTarget(rawURL) != nil {
            activeVerifyCase = nil
            launchAppearanceOverride = nil
            if store.isVerificationMode {
                let liveStore = AntigravitySessionStore.makeLiveStore()
                Self.attachLiveWebKitCookieBridge(to: liveStore)
                liveStore.isInitialSessionCheckComplete = true
                liveStore.isLaunchDataReady = true
                store = liveStore
            }
            let activeStore = store
            if RemoteHostInstance.isDirectLANPairingURI(rawURL),
               let comps = URLComponents(string: rawURL),
               let targetURL = comps.queryItems?.first(where: { $0.name == "url" })?.value {
                let name = comps.queryItems?.first(where: { $0.name == "name" })?.value ?? "Desktop"
                activeStore.beginOptimisticConnectingSession(
                    hostName: name,
                    channel: .directHost,
                    endpointURLString: targetURL
                )
            } else if let target = RemoteHostInstance.parseRemoteControlTarget(rawURL) {
                let displayHost = RemoteHostInstance.friendlyPlaceholderHostName(
                    from: target.instanceId,
                    channel: .cloudRelay
                )
                activeStore.beginOptimisticConnectingSession(
                    hostName: displayHost,
                    channel: .cloudRelay,
                    endpointURLString: target.canonicalRelayURLString,
                    instanceId: target.instanceId,
                    deepLinkedConversationId: target.conversationId
                )
            }
            Task {
                if activeStore.kmpEngine == nil {
                    activeStore.kmpEngine = await Task.detached(priority: .userInitiated) {
                        KmpCoreEngineAdapter.makeDefault()
                    }.value
                }
                let webCookie = await CloudRelayCookieExtractor.readGoogleCookieHeader() ?? ""
                let ok = await activeStore.feelConnecting {
                    await activeStore.connectWithPairingURI(rawURL, fallbackCookie: webCookie)
                }
                if ok {
                    if case .cascadeChat = activeStore.activeRoute {
                        // Keep deep-linked conversation open (`?p=c%2F<cascadeId>`)
                    } else {
                        activeStore.activeRoute = .tabRoot
                    }
                } else if activeStore.hasPairedBackend {
                    activeStore.activeRoute = .pairingSettings
                }
            }
        }
    }

    @MainActor
    private func resumeForegroundNetworkingIfNeededAfterDeepLink() {
        guard activeVerifyCase == nil && activeShowcaseCase == nil && !store.isVerificationMode else { return }
        guard store.isNetworkingSuspended
            || (store.isInitialSessionCheckComplete && !store.isConnectingToBackend && store.hasPairedBackend && !store.isLiveBackendConnected) else {
            return
        }
        let activeStore = store
        Task {
            await activeStore.resumeNetworkingFromForeground(requireStrongVerify: false, trigger: .deepLink)
            await activeStore.consumePendingLiveActivityActions()
            LiveActivityCoordinator.shared.setAppForeground(true, store: activeStore)
            WatchConnectivityBridge.shared.sync(with: activeStore, immediate: true)
        }
    }

    private var resolvedColorScheme: ColorScheme? {
        if let activeVerifyCase {
            if let overrideMode = launchAppearanceOverride {
                return colorScheme(for: overrideMode)
            }
            return activeVerifyCase == .liveActivitySpec ? .light : .dark
        }
        return colorScheme(for: store.appearancePreferences.appearanceMode)
    }

    private func colorScheme(for mode: AppAppearanceMode) -> ColorScheme? {
        switch mode {
        case .system:
            return nil
        case .dark:
            return .dark
        case .light:
            return .light
        }
    }

    private func applyUIKitWindowInterfaceStyle(_ scheme: ColorScheme?) {
        #if canImport(UIKit)
        let style: UIUserInterfaceStyle
        switch scheme {
        case .dark:
            style = .dark
        case .light:
            style = .light
        case nil:
            style = .unspecified
        @unknown default:
            style = .unspecified
        }
        for scene in UIApplication.shared.connectedScenes {
            guard let windowScene = scene as? UIWindowScene else { continue }
            for window in windowScene.windows where window.overrideUserInterfaceStyle != style {
                window.overrideUserInterfaceStyle = style
            }
        }
        #endif
    }
}

private struct WatchCompanionSyncModifier: ViewModifier {
    let store: AntigravitySessionStore
    let isVerifyMode: Bool

    func body(content: Content) -> some View {
        content
            .onChange(of: store.summaries) { _, _ in
                guard !isVerifyMode else { return }
                LiveActivityCoordinator.shared.sync(with: store)
                WatchConnectivityBridge.shared.sync(with: store)
            }
            .onChange(of: store.activeHost) { _, _ in
                guard !isVerifyMode else { return }
                WatchConnectivityBridge.shared.sync(with: store)
            }
            .onChange(of: store.selectedHostScope) { _, _ in
                guard !isVerifyMode else { return }
                WatchConnectivityBridge.shared.sync(with: store)
            }
            .onChange(of: store.activeTurnDiffs.count) { _, _ in
                guard !isVerifyMode else { return }
                WatchConnectivityBridge.shared.sync(with: store)
            }
            .onChange(of: store.activeRoute) { _, newRoute in
                guard !isVerifyMode else { return }
                if case .cascadeChat(let cid) = newRoute, !cid.isEmpty {
                    NotificationCoordinator.shared.clearDeliveredNotifications(forCascadeId: cid)
                }
            }
            .onChange(of: store.lastNotificationEvent?.id) { _, _ in
                guard !isVerifyMode else { return }
                NotificationCoordinator.shared.deliverIfNeeded(event: store.lastNotificationEvent, store: store)
                WatchConnectivityBridge.shared.sync(with: store, immediate: true)
            }
            .onContinueUserActivity(WatchConnectivityCodec.handoffActivityType) { activity in
                guard !isVerifyMode else { return }
                if let userInfo = activity.userInfo {
                    WatchConnectivityBridge.shared.handleHandoffUserInfo(userInfo, in: store)
                }
            }
    }
}

/// Keeps Apple Watch updated in real time whenever any paired host, Cloud Relay peer,
/// pairing status, or iPhone network reachability changes (split into its own `ViewModifier`
/// to keep Swift 6 type-checking fast).
private struct WatchHostConnectivitySyncModifier: ViewModifier {
    let store: AntigravitySessionStore
    let isVerifyMode: Bool

    func body(content: Content) -> some View {
        content
            .onChange(of: store.hosts) { _, _ in
                guard !isVerifyMode else { return }
                LiveActivityCoordinator.shared.sync(with: store)
                WatchConnectivityBridge.shared.sync(with: store)
            }
            .onChange(of: store.availableRelayInstances) { _, _ in
                guard !isVerifyMode else { return }
                LiveActivityCoordinator.shared.sync(with: store)
                WatchConnectivityBridge.shared.sync(with: store)
            }
            .onChange(of: store.isLiveBackendConnected) { _, isOnline in
                guard !isVerifyMode else { return }
                if isOnline {
                    if let offset = store.launchResumeTimeline.markMilestone(
                        LaunchResumeTimeline.stageOnlineVisible,
                        targetHostId: store.activeHost.instanceId
                    ) {
                        store.kmpEngine?.markLaunchResumeMilestone(
                            stage: LaunchResumeTimeline.stageOnlineVisible,
                            targetHostId: store.activeHost.instanceId,
                            platformRelativeOffsetMs: Int64(offset)
                        )
                    }
                }
                LiveActivityCoordinator.shared.sync(with: store)
                WatchConnectivityBridge.shared.sync(with: store)
            }
            .onChange(of: store.isCloudOnline) { _, _ in
                guard !isVerifyMode else { return }
                LiveActivityCoordinator.shared.sync(with: store)
                WatchConnectivityBridge.shared.sync(with: store)
            }
            .onChange(of: store.isCloudReauthRequired) { _, _ in
                guard !isVerifyMode else { return }
                LiveActivityCoordinator.shared.sync(with: store)
                WatchConnectivityBridge.shared.sync(with: store)
            }
            .onChange(of: store.signInRefusedHostId) { _, _ in
                guard !isVerifyMode else { return }
                WatchConnectivityBridge.shared.sync(with: store)
            }
            .onChange(of: store.isDeviceNetworkReachable) { _, _ in
                guard !isVerifyMode else { return }
                LiveActivityCoordinator.shared.sync(with: store)
                WatchConnectivityBridge.shared.sync(with: store, immediate: true)
            }
            .onChange(of: store.hasPairedBackend) { _, _ in
                guard !isVerifyMode else { return }
                LiveActivityCoordinator.shared.sync(with: store)
                WatchConnectivityBridge.shared.sync(with: store)
            }
            .onChange(of: store.retryingOutboxByCascadeId.count) { _, _ in
                guard !isVerifyMode else { return }
                WatchConnectivityBridge.shared.sync(with: store)
            }
            .onChange(of: store.lastFailedSendByCascadeId.count) { _, _ in
                guard !isVerifyMode else { return }
                WatchConnectivityBridge.shared.sync(with: store, immediate: true)
            }
            .onChange(of: store.approvalFailureByKey.count) { _, _ in
                guard !isVerifyMode else { return }
                WatchConnectivityBridge.shared.sync(with: store, immediate: true)
            }
    }
}

/// Manages the brief background-task grant backing `AntigravitySessionStore.scheduleBackgroundSuspensionWithGrace`
/// so quick app switches (<12s) preserve warm HTTP/2 connections while longer background stays cleanly
/// suspend networking and end the OS background assertion.
@MainActor
private final class ShortBackgroundGraceCoordinator {
    static let shared = ShortBackgroundGraceCoordinator()
    #if canImport(UIKit)
    private var backgroundTaskId: UIBackgroundTaskIdentifier = .invalid
    #endif

    func schedule(store: AntigravitySessionStore) {
        #if canImport(UIKit)
        endTaskIfNeeded()
        let taskId = UIApplication.shared.beginBackgroundTask(withName: "PocketIonShortBackgroundGrace") {
            Task { @MainActor in
                if !store.isAppInForeground {
                    store.suspendNetworkingForBackground()
                }
                ShortBackgroundGraceCoordinator.shared.finish(store: store)
            }
        }
        guard taskId != .invalid else {
            store.suspendNetworkingForBackground()
            return
        }
        backgroundTaskId = taskId
        store.scheduleBackgroundSuspensionWithGrace {
            ShortBackgroundGraceCoordinator.shared.finish(store: store)
        }
        #else
        store.suspendNetworkingForBackground()
        #endif
    }

    func cancel(store: AntigravitySessionStore) {
        store.cancelPendingBackgroundSuspension()
        endTaskIfNeeded()
    }

    private func finish(store: AntigravitySessionStore) {
        if !store.isAppInForeground {
            WatchConnectivityBridge.shared.flushHeldBackPush()
        }
        endTaskIfNeeded()
    }

    private func endTaskIfNeeded() {
        #if canImport(UIKit)
        guard backgroundTaskId != .invalid else { return }
        let taskId = backgroundTaskId
        backgroundTaskId = .invalid
        UIApplication.shared.endBackgroundTask(taskId)
        #endif
    }
}
