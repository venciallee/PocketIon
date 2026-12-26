import SwiftUI
import Observation
import AntigravityData
#if canImport(UIKit)
import UIKit
#endif

public typealias AntigravityShellController = AntigravityRootContainerView

/// Primary bottom navigation tabs in the Floating Liquid Glass Tab Bar.
public enum ShellTab: String, CaseIterable, Sendable, Identifiable {
    case agents
    case automations
    case settings

    public var id: String { rawValue }

    public var title: String {
        switch self {
        case .agents:      return "Agents"
        case .automations: return "Automations"
        case .settings:    return "Settings"
        }
    }

    public func localizedTitle(for language: AppLanguage) -> String {
        switch self {
        case .agents:      return language.t("Agents", "代理")
        case .automations: return language.t("Automations", "自动化")
        case .settings:    return language.t("Settings", "设置")
        }
    }

    public var symbolName: String {
        switch self {
        case .agents:      return "bubble.left"
        case .automations: return "clock.arrow.circlepath"
        case .settings:    return "slider.horizontal.3"
        }
    }

    public var fabSymbolName: String {
        switch self {
        case .agents:      return "pencil"
        case .automations: return "plus"
        case .settings:    return "qrcode.viewfinder"
        }
    }

    public init(primaryTab: PrimaryTab) {
        switch primaryTab {
        case .agents:      self = .agents
        case .automations: self = .automations
        case .settings:    self = .settings
        }
    }

    public var defaultFABAccessibilityId: String {
        switch self {
        case .agents:      return "fab-compose"
        case .automations: return "fab-add-automation"
        case .settings:    return "fab-pair-host"
        }
    }
}

/// Signature UE01 / UE06 global bottom navigation chrome:
/// Left Floating Liquid Glass 3-Tab Capsule (`Agents` | `Automations` | `Settings`)
/// + Detached Right `56×56pt` Periwinkle (`AntigravityTheme.accentPeriwinkle`) Circular FAB.
public struct AntigravityFloatingTabBar: View {
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.appLanguage) private var lang

    public let selectedTab: ShellTab
    public let tabBarAccessibilityId: String
    public let fabAccessibilityId: String
    public var onSelectTab: (ShellTab) -> Void
    public var onTapFAB: () -> Void

    public init(
        selectedTab: ShellTab,
        tabBarAccessibilityId: String = "floating-tab-bar",
        fabAccessibilityId: String? = nil,
        onSelectTab: @escaping (ShellTab) -> Void = { _ in },
        onTapFAB: @escaping () -> Void = {}
    ) {
        self.selectedTab = selectedTab
        self.tabBarAccessibilityId = tabBarAccessibilityId
        self.fabAccessibilityId = fabAccessibilityId ?? selectedTab.defaultFABAccessibilityId
        self.onSelectTab = onSelectTab
        self.onTapFAB = onTapFAB
    }

    public var body: some View {
        let inactiveTabForeground: Color = colorScheme == .dark
            ? AntigravityTheme.inkLabel
            : AntigravityTheme.inkSecondary

        HStack(spacing: 12) {
            // Left: Floating Liquid Glass 3-Tab Capsule
            HStack(spacing: 2) {
                ForEach(ShellTab.allCases) { tab in
                    let isSelected = (tab == selectedTab)
                    Button {
                        onSelectTab(tab)
                    } label: {
                        VStack(spacing: 3) {
                            Image(systemName: tab.symbolName)
                                .font(.system(size: 17, weight: .semibold))
                            Text(tab.localizedTitle(for: lang))
                                .font(.system(size: 11, weight: isSelected ? .semibold : .medium))
                                .lineLimit(1)
                        }
                        .foregroundStyle(
                            isSelected
                                ? AntigravityTheme.accentPeriwinkle
                                : inactiveTabForeground
                        )
                        .frame(maxWidth: .infinity, minHeight: 52)
                        .background(
                            Group {
                                if isSelected {
                                    Capsule()
                                        .fill(AntigravityTheme.surfaceActiveTabSlot)
                                }
                            }
                        )
                        .contentShape(Capsule())
                    }
                    .buttonStyle(.plain)
                    .accessibilityIdentifier("tab-item-\(tab.rawValue)")
                }
            }
            .padding(4)
            .frame(height: 60)
            .background(
                ZStack {
                    Capsule()
                        .fill(.ultraThinMaterial)
                    Capsule()
                        .fill(AntigravityTheme.surfaceGlassTab.opacity(0.90))
                }
            )
            .overlay(
                Capsule()
                    .strokeBorder(AntigravityTheme.glassHairline, lineWidth: 1)
            )
            .shadow(color: AntigravityTheme.glassShadow, radius: 18, x: 0, y: 8)
            .accessibilityElement(children: .contain)
            .accessibilityIdentifier(tabBarAccessibilityId)

            // Right: Detached 56x56pt Periwinkle Circular FAB
            Button {
                onTapFAB()
            } label: {
                Image(systemName: selectedTab.fabSymbolName)
                    .font(.system(size: selectedTab == .automations ? 22 : 19, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.inkOnPrimaryCTA)
                    .frame(width: 56, height: 56)
                    .background(
                        Circle()
                            .fill(AntigravityTheme.accentPeriwinkle)
                    )
                    .shadow(color: AntigravityTheme.glassShadow, radius: 14, x: 0, y: 6)
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier(fabAccessibilityId)
        }
        .padding(.horizontal, 16)
        .padding(.top, 6)
        .padding(.bottom, 6)
    }
}

/// Full-bleed card row `ButtonStyle` ensuring 100% solid pixel hit-testing across
/// text, spacers, and padding on both iOS Simulator (`DeviceHub` mouse clicks) and physical touch,
/// with instant tactile press feedback and zero `PlainButtonStyle` transparent dead zones.
public struct AntigravityInteractiveRowButtonStyle: ButtonStyle {
    public init() {}

    public func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(
                AntigravityTheme.surfaceCard
                    .overlay(AntigravityTheme.inkReading.opacity(configuration.isPressed ? 0.09 : 0.0))
            )
            .contentShape(Rectangle())
    }
}

/// Adaptive shell container (`AntigravityShellController`) routing all 20 UE v2.1 flows
/// via Sidebar-First IA or rendering deterministic isolated ESDD verification scenes (`UE01`..`UE15`).
public struct AntigravityRootContainerView: View {
    @Bindable public var store: AntigravitySessionStore
    @Binding public var activeVerifyCase: ESDDVerifySceneCase?
    public var activeShowcaseCase: ShowcaseSceneCase?

    @Environment(LaunchMotion.self) private var launch: LaunchMotion?
    @Environment(\.layoutDirection) private var layoutDirection
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.appLanguage) private var lang
    @Environment(\.antigravityDesignProfile) private var designProfile
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.horizontalSizeClass) private var horizontalSizeClass
    @Environment(\.openURL) private var openURL
    @State private var selectedTab: ShellTab
    @State private var activeModalSheet: ModalSheetDestination?
    @State private var isOnboardingModalPresented: Bool = false
    @State private var navigationPath: [ShellPushDestination] = []
    @State private var splitColumnVisibility: NavigationSplitViewVisibility = .all
    @State private var activeInspectorDestination: WorkbenchInspectorDestination? = nil
    @State private var settingsScannerTriggered: Bool = false
    @State private var drawerMotion = SidebarDrawerMotionState()
    @State private var shellWidth: CGFloat = 393.0
    #if canImport(UIKit)
    @State private var popGestureHandler = InteractivePopGestureHandler()
    @State private var sidebarGestureHandler = SidebarDrawerGestureHandler()
    #endif

    private enum ModalSheetDestination: String, Identifiable {
        case displayOptions
        case createProject
        case contextMenuPreview

        var id: String { rawValue }
    }

    private enum ShellPushDestination: Hashable {
        case cascadeChat
        case automationDetail(String)
        case rulesAndSkills
        case settings
        case aboutPocketIon
        case aboutFeatures
        case aboutLicenses
        case planReview
        case turnDiffReview
    }

    private enum WorkbenchInspectorDestination: Equatable {
        case planReview
        case turnDiffReview
    }

    private var isExpandedWorkbench: Bool {
        horizontalSizeClass == .regular && !store.isVerificationMode
    }

    public init(
        store: AntigravitySessionStore,
        activeVerifyCase: Binding<ESDDVerifySceneCase?>,
        activeShowcaseCase: ShowcaseSceneCase? = nil
    ) {
        self.store = store
        self._activeVerifyCase = activeVerifyCase
        self.activeShowcaseCase = activeShowcaseCase
        self._selectedTab = State(initialValue: ShellTab(primaryTab: store.selectedTab))
    }

    public var body: some View {
        Group {
            if let verifyCase = activeVerifyCase {
                isolatedESDDSceneView(for: verifyCase)
            } else if let showcaseCase = activeShowcaseCase {
                isolatedShowcaseSceneView(for: showcaseCase)
            } else {
                interactiveNavigationView
            }
        }
        .antigravityDesignProfileAuto()
        .antigravityDuoLayoutProfileAuto()
        .launchedPage(launchPage, isDataReady: store.isLaunchDataReady)
        .background(AntigravityTheme.canvasObsidian.ignoresSafeArea())
        .overlay { LaunchOverlay(page: launchPage, isDataReady: store.isLaunchDataReady) }
        .onChange(of: store.activeRoute) { _, newRoute in
            if activeVerifyCase == nil {
                syncNavigationPath(from: newRoute)
            }
        }
        .onChange(of: store.selectedTab) { _, newPrimaryTab in
            let mapped = ShellTab(primaryTab: newPrimaryTab)
            if selectedTab != mapped {
                selectedTab = mapped
            }
        }
        .onChange(of: selectedTab) { _, newTab in
            switch newTab {
            case .agents:      store.selectedTab = .agents
            case .automations: store.selectedTab = .automations
            case .settings:    store.selectedTab = .settings
            }
        }
    }

    /// The page on top, for the launch: its ring only opens Home and Welcome.
    private var launchPage: LaunchPage {
        if activeVerifyCase != nil || activeShowcaseCase != nil { return .other }
        if shouldShowWelcomeShell { return .welcome }
        let isHome = store.activeRoute == .tabRoot && selectedTab != .automations && store.presentedSheet == nil
        return isHome ? .home : .other
    }

    // MARK: - Interactive Navigation Shell

    private var shouldShowWelcomeShell: Bool {
        if isOnboardingModalPresented {
            return true
        }
        return !store.isVerificationMode && !store.hasPairedBackend && !store.isLiveBackendConnected
    }

    @ViewBuilder
    private var interactiveNavigationView: some View {
        if shouldShowWelcomeShell {
            AntigravityWelcomeView(
                store: store,
                onConnected: {
                    if case .cascadeChat(let cid) = store.activeRoute, !cid.isEmpty {
                        selectedTab = .agents
                    } else {
                        store.activeRoute = .tabRoot
                        selectedTab = .agents
                    }
                },
                onModalPresentationChanged: { isPresented in
                    isOnboardingModalPresented = isPresented
                }
            )
        } else {
            pairedShellView
        }
    }

    private var drawerWidth: CGFloat {
        min(PocketIonSpacing.drawerWidthPt, max(shellWidth, 300.0) * 0.83)
    }

    private var inspectorPresentedBinding: Binding<Bool> {
        Binding(
            get: { isExpandedWorkbench && activeInspectorDestination != nil },
            set: { isPresented in
                if !isPresented && activeInspectorDestination != nil {
                    activeInspectorDestination = nil
                    if store.activeRoute == .planReview || store.activeRoute == .turnDiffReview {
                        store.activeRoute = .cascadeChat(store.activeCascadeId)
                    }
                }
            }
        )
    }

    @ViewBuilder
    private var detailNavigationStack: some View {
        NavigationStack(path: $navigationPath) {
            withInteractivePopGesture(
                tabRootContentView
                    .antigravityDuoNavigationBarVisibility()
            )
            .navigationDestination(for: ShellPushDestination.self) { destination in
                withInteractivePopGesture(
                    pushedDestinationView(for: destination)
                        .antigravityDuoNavigationBarVisibility(hidesBackButtonWhenHorizontal: true)
                )
            }
        }
        .background(AntigravityTheme.canvasObsidian.ignoresSafeArea())
    }

    @ViewBuilder
    private func sidebarPanelView(isDocked: Bool, isVisible: Bool = true) -> some View {
        AgentsSidebarDrawerPanelView(
            store: store,
            isVisible: isVisible,
            onClose: {
                if isDocked {
                    withAnimation(AntigravityMotion.disclosure(reduceMotion: reduceMotion)) {
                        splitColumnVisibility = .detailOnly
                    }
                } else {
                    closeSidebarDrawer()
                }
            },
            onNewConversation: {
                store.discardPendingDraftConversation()
                store.discardUnsentEmptyLocalDrafts()
                if !isDocked { closeSidebarDrawer() }
                activeInspectorDestination = nil
                navigationPath.removeAll()
                selectedTab = .agents
                store.activeRoute = .tabRoot
            },
            onOpenAutomations: {
                store.discardPendingDraftConversation()
                store.discardUnsentEmptyLocalDrafts()
                if !isDocked { closeSidebarDrawer() }
                activeInspectorDestination = nil
                navigationPath.removeAll()
                selectedTab = .automations
                store.activeRoute = .tabRoot
            },
            onOpenCustomizations: {
                store.discardPendingDraftConversation()
                store.discardUnsentEmptyLocalDrafts()
                if !isDocked { closeSidebarDrawer() }
                activeInspectorDestination = nil
                store.openGlobalCustomizations()
            },
            onOpenSettings: {
                store.discardPendingDraftConversation()
                store.discardUnsentEmptyLocalDrafts()
                if !isDocked { closeSidebarDrawer() }
                activeInspectorDestination = nil
                store.activeRoute = .pairingSettings
            },
            onOpenDisplayOptions: {
                activeModalSheet = .displayOptions
            },
            onOpenNewProject: {
                activeModalSheet = .createProject
            },
            onSelectProject: { slug in
                if !isDocked { closeSidebarDrawer() }
                activeInspectorDestination = nil
                navigationPath.removeAll()
                selectedTab = .agents
                store.selectProject(slug)
            },
            onOpenProjectCustomizations: { slug in
                store.discardPendingDraftConversation()
                store.discardUnsentEmptyLocalDrafts()
                if !isDocked { closeSidebarDrawer() }
                activeInspectorDestination = nil
                store.openProjectCustomizations(projectId: slug)
            },
            onOpenConversation: { convId in
                if !isDocked { closeSidebarDrawer() }
                activeInspectorDestination = nil
                selectedTab = .agents
                openOrCreateConversation(convId, defaultProjectSlug: store.selectedProjectId)
            }
        )
    }

    @ViewBuilder
    private var workbenchInspectorContent: some View {
        switch activeInspectorDestination {
        case .planReview:
            ImplementationPlanReviewViewController(store: store)
        case .turnDiffReview:
            TurnDiffReviewViewController(store: store)
        case .none:
            EmptyView()
        }
    }

    @ViewBuilder
    private var pairedShellView: some View {
        Group {
            if isExpandedWorkbench {
                NavigationSplitView(columnVisibility: $splitColumnVisibility) {
                    sidebarPanelView(isDocked: true, isVisible: splitColumnVisibility != .detailOnly)
                        .navigationSplitViewColumnWidth(min: 220, ideal: 248, max: 276)
                        .toolbar(.hidden, for: .navigationBar)
                } detail: {
                    detailNavigationStack
                        .inspector(isPresented: inspectorPresentedBinding) {
                            workbenchInspectorContent
                                .inspectorColumnWidth(min: 320, ideal: 380, max: 440)
                                .background(AntigravityTheme.canvasObsidian.ignoresSafeArea())
                        }
                }
                .navigationSplitViewStyle(.balanced)
                .background(AntigravityTheme.canvasObsidian.ignoresSafeArea())
            } else {
                ZStack(alignment: .leading) {
                    detailNavigationStack

                    // Slide-over Left Sidebar Drawer (`UE01B`) — driven directly on UIKit `CALayer`
                    // transforms and `UIViewPropertyAnimator` springs so 120Hz drags and open/close
                    // settles trigger zero SwiftUI `View Transform`, `LazyVStack`, or iOS 26+ Liquid
                    // Glass `GlassEffectLayout` re-evaluations per frame.
                    SidebarDrawerOverlayMountHost(
                        store: store,
                        motion: drawerMotion,
                        drawerWidth: drawerWidth,
                        layoutDirection: layoutDirection,
                        colorScheme: colorScheme,
                        designProfile: designProfile,
                        onTapScrim: {
                            closeSidebarDrawer()
                        }
                    ) { isPanelVisible in
                        sidebarPanelView(isDocked: false, isVisible: isPanelVisible)
                    }
                    .ignoresSafeArea()
                    .zIndex(50)
                }
            }
        }
        .onGeometryChange(for: CGFloat.self) { proxy in
            proxy.size.width
        } action: { newWidth in
            if newWidth > 0, abs(shellWidth - newWidth) > 0.5 {
                shellWidth = newWidth
            }
        }
        .background {
            SidebarDrawerPresentationObserverView(store: store) { isPresented in
                guard !drawerMotion.isDragging else { return }
                guard drawerMotion.targetPresented != isPresented else { return }
                dismissKeyboard()
                if isPresented {
                    animateDrawerOpen(fromCurrentProgress: drawerMotion.isMounted)
                } else {
                    animateDrawerClosed()
                }
            }
            #if canImport(UIKit)
            SidebarDrawerGestureHostView(
                store: store,
                handler: sidebarGestureHandler,
                isExpandedWorkbench: isExpandedWorkbench,
                canOpenBySwipe: canOpenSidebarBySwipe,
                currentProgress: { drawerMotion.liveVisualProgress },
                onDragBegan: { startProgress in
                    handleSidebarDragBegan(startProgress)
                },
                onDragChanged: { progress in
                    handleSidebarDragChanged(progress)
                },
                onDragEnded: { shouldOpen, horizontalVelocityPtPerSec, drawerWidthPt, releaseProgress in
                    handleSidebarDragEnded(
                        shouldOpen: shouldOpen,
                        horizontalVelocityPtPerSec: horizontalVelocityPtPerSec,
                        drawerWidthPt: drawerWidthPt,
                        releaseProgress: releaseProgress
                    )
                }
            )
            #endif
        }
        .overlay(alignment: .top) {
            ShellCompatibilityNoticeOverlay(
                store: store,
                lang: lang,
                reduceMotion: reduceMotion
            )
        }
        .overlay(alignment: .bottom) {
            ShellActionFeedbackOverlay(
                store: store,
                lang: lang,
                reduceMotion: reduceMotion
            )
        }
        .onAppear {
            var transaction = Transaction()
            transaction.disablesAnimations = true
            withTransaction(transaction) {
                syncNavigationPath(from: store.activeRoute)
                drawerMotion.targetPresented = store.isSidebarPresented
                drawerMotion.isAnimatingClose = false
                if store.isSidebarPresented {
                    drawerMotion.progress = 1.0
                    drawerMotion.isSettledClosed = false
                    drawerMotion.isMounted = true
                } else {
                    drawerMotion.progress = 0.0
                    drawerMotion.isSettledClosed = true
                }
            }
            #if canImport(UIKit)
            drawerMotion.overlayController?.syncImmediate(
                progress: drawerMotion.progress,
                isSettledClosed: drawerMotion.isSettledClosed
            )
            #endif
            if !store.isSidebarPresented {
                scheduleIdleDrawerPrewarmIfNeeded()
            }
            #if canImport(UIKit)
            if !store.isVerificationMode {
                scheduleIdleKeyboardPrewarmIfNeeded()
            }
            #endif
        }
        .onChange(of: navigationPath) { oldPath, newPath in
            if oldPath != newPath {
                dismissKeyboard()
            }
            syncActiveRoute(from: newPath)
        }
        .onChange(of: activeInspectorDestination) { _, newDestination in
            guard isExpandedWorkbench else { return }
            withAnimation(AntigravityMotion.disclosure(reduceMotion: reduceMotion)) {
                splitColumnVisibility = (newDestination != nil) ? .detailOnly : .all
            }
        }
        .onChange(of: horizontalSizeClass) { _, newClass in
            let nowExpanded = (newClass == .regular && !store.isVerificationMode)
            if nowExpanded {
                closeSidebarDrawer(immediate: true, unmount: true)
                if navigationPath.last == .planReview {
                    navigationPath.removeLast()
                    activeInspectorDestination = .planReview
                } else if navigationPath.last == .turnDiffReview {
                    navigationPath.removeLast()
                    activeInspectorDestination = .turnDiffReview
                }
            } else {
                if let pendingInspector = activeInspectorDestination {
                    activeInspectorDestination = nil
                    switch pendingInspector {
                    case .planReview:
                        if navigationPath.last != .planReview {
                            navigationPath.append(.planReview)
                        }
                    case .turnDiffReview:
                        if navigationPath.last != .turnDiffReview {
                            navigationPath.append(.turnDiffReview)
                        }
                    }
                }
                if !store.isSidebarPresented {
                    scheduleIdleDrawerPrewarmIfNeeded()
                }
            }
        }
        .background {
            Color.clear
                .frame(width: 0, height: 0)
                .sheet(item: $store.presentedSheet) { modal in
                    switch modal {
                    case .conversationOverview:
                        ConversationOverviewSheetView(store: store)
                    case .sideQuestion:
                        SideQuestionSheetView(store: store)
                    case .swarmBoard(let stepIndex):
                        SwarmBoardSheetView(store: store, stepIndex: stepIndex)
                            .antigravityLiquidGlassSheet(detents: [.medium, .large], dragIndicator: .visible)
                    case .activityCenter(let initialTab, let initialTaskId):
                        ConversationActivitySheetView(
                            store: store,
                            initialTab: initialTab,
                            initialTaskId: initialTaskId
                        )
                        .antigravityLiquidGlassSheet(detents: [.medium, .large], dragIndicator: .visible)
                    case .richArtifactViewer(let artifactPath):
                        RichArtifactViewerSheet(store: store, artifactPath: artifactPath)
                    case .fileDiffPreview(let filePath, let stepIndex):
                        SingleFileDiffSheetView(store: store, filePath: filePath, stepIndex: stepIndex)
                    case .commandOutput(
                        let commandLine,
                        let output,
                        let exitCode,
                        let durationMs,
                        let hostLabel,
                        let isRunning
                    ):
                        CommandOutputFullScreenSheetView(
                            commandLine: commandLine,
                            output: output,
                            exitCode: exitCode,
                            durationMs: durationMs,
                            hostLabel: hostLabel,
                            isRunning: isRunning,
                            lang: store.appearancePreferences.language,
                            onDismiss: { store.presentedSheet = nil }
                        )
                        .pocketIonModalSheetPresentation(preset: .largeOnly)
                    case .customizationsSettings:
                        CustomizationsSettingsView(store: store, scope: .global)
                    case .feedbackIssue(let initialTitle):
                        FeedbackIssueSheetView(
                            initialTitle: initialTitle,
                            environment: GitHubFeedbackService.currentEnvironmentSnapshot(for: store),
                            language: store.appearancePreferences.language,
                            onCompleted: { outcome in
                                if store.activeRoute == .tabRoot {
                                    store.homeDraftText = ""
                                } else {
                                    store.composerDraftText = ""
                                }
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
                            onClose: { store.presentedSheet = nil }
                        )
                        .pocketIonModalSheetPresentation(preset: .largeOnly)
                    case .automationEdit(let automationId):
                        AutomationEditSheetView(
                            store: store,
                            automationId: automationId,
                            onDismiss: { store.presentedSheet = nil }
                        )
                        .pocketIonModalSheetPresentation(preset: .largeOnly)
                    case .permissionsPreset:
                        PermissionsSheetView(
                            store: store,
                            isRemoteOverride: store.activeRoute == .tabRoot
                                ? store.isHomeSelectedProjectCloud
                                : store.isActiveSessionCloud,
                            isGlobalSettings: store.activeRoute == .tabRoot,
                            conversationCascadeId: store.activeRoute == .tabRoot ? "" : store.activeCascadeId,
                            onDismiss: { store.presentedSheet = nil }
                        )
                        .antigravityLiquidGlassSheet(detents: [.medium, .large], dragIndicator: .visible)
                    case .slashMenu:
                        SlashCommandMenuOverlayView(
                            store: store,
                            showHomeBackdrop: false,
                            onDismiss: { store.presentedSheet = nil }
                        )
                        .antigravityLiquidGlassSheet(detents: [.medium, .large], dragIndicator: .visible)
                    case .modelAndMode, .modelConfigPicker:
                        ModelAndModeSheetView(
                            store: store,
                            isPresentedAsNativeSheet: true,
                            conversationCascadeId: store.activeRoute == .tabRoot ? nil : store.activeCascadeId,
                            onDismiss: { store.presentedSheet = nil }
                        )
                        .antigravityLiquidGlassSheet(detents: [.fraction(0.80), .large], dragIndicator: .visible)
                    case .addContext, .fileMentionPicker:
                        AddContextSheetView(
                            store: store,
                            startExpanded: true,
                            showHomeBackdrop: false,
                            isPresentedAsNativeSheet: true,
                            isCloudSession: store.activeSummary?.isCloud ?? (store.selectedHostScope == .antigravityCloud),
                            isNewConversationContext: store.activeRoute == .tabRoot,
                            workspaceUri: store.activeSummary?.workspaceUri ?? store.selectedWorkspaceUri,
                            instanceUuidOverride: store.activeSummary?.originInstanceUuid,
                            onDismiss: { store.presentedSheet = nil }
                        )
                    case .displayOptions:
                        DisplayOptionsSheetView(
                            store: store,
                            isPresentedAsNativeSheet: true,
                            onDismiss: { store.presentedSheet = nil }
                        )
                        .pocketIonModalSheetPresentation(preset: .custom([.fraction(0.72), .large]))
                    case .createProject:
                        CreateProjectSheetView(
                            store: store,
                            isPresentedAsNativeSheet: true,
                            onDismiss: { store.presentedSheet = nil }
                        )
                        .pocketIonModalSheetPresentation(preset: .largeOnly)
                    case .contextMenuPreview(let cid):
                        ConversationContextPreviewMenu(
                            store: store,
                            targetCascadeId: cid.isEmpty ? "cas-flaky-settlement" : cid,
                            onDismiss: { store.presentedSheet = nil }
                        )
                        .pocketIonModalSheetPresentation(preset: .mediumLarge)
                    case .permissionGate(let stepIndex):
                        InteractionGateSheetController(store: store, mode: .permissionGate, stepIndex: stepIndex)
                    case .askQuestion(let stepIndex):
                        StructuredQuestionCardView(
                            store: store,
                            stepIndex: stepIndex,
                            isPresentedAsNativeSheet: true
                        )
                        .antigravityLiquidGlassSheet(detents: [.medium, .large], dragIndicator: .visible)
                    case .newCascadeSheet:
                        StructuredQuestionCardView(
                            store: store,
                            isPresentedAsNativeSheet: true
                        )
                        .antigravityLiquidGlassSheet(detents: [.medium, .large], dragIndicator: .visible)
                    }
                }
        }
        .background {
            Color.clear
                .frame(width: 0, height: 0)
                .sheet(isPresented: $store.isPresentingCloudReauthSheet) {
                    let targetURL = store.lastScannedRelayURL.isEmpty
                        ? store.activeHost.endpointURL.absoluteString
                        : store.lastScannedRelayURL
                    CloudRelaySignInSheet(
                        targetRelayURLString: targetURL.isEmpty ? SAPISIDHashGenerator.defaultOrigin : targetURL,
                        clearExistingSession: store.shouldClearCookiesOnNextCloudReauth,
                        hostDisplayName: store.signInComputerName(relayURL: targetURL),
                        onAuthenticated: { cookieHeader, finalURL, detectedAuthUser, detectedRelayApiKey in
                            let effectiveURL = RemoteHostInstance.resolveEffectiveRelayTarget(
                                scannedInput: targetURL,
                                webViewFinalURL: finalURL
                            )
                            store.beginCloudRelayReauthReconnect(targetRelayURLString: effectiveURL)
                            store.isPresentingCloudReauthSheet = false
                            Task {
                                _ = await store.connectCloudRelay(
                                    relayURLString: effectiveURL,
                                    sessionCookie: cookieHeader,
                                    authUser: detectedAuthUser,
                                    relayApiKey: detectedRelayApiKey,
                                    ignoreCachedRelayApiKey: (detectedRelayApiKey?.isEmpty == false)
                                )
                            }
                        },
                        onDismiss: {
                            store.isPresentingCloudReauthSheet = false
                        }
                    )
                }
        }
        .sheet(item: $activeModalSheet) { sheet in
            switch sheet {
            case .displayOptions:
                DisplayOptionsSheetView(
                    store: store,
                    isPresentedAsNativeSheet: true,
                    onDismiss: { activeModalSheet = nil }
                )
                .pocketIonModalSheetPresentation(preset: .custom([.fraction(0.72), .large]))
            case .createProject:
                CreateProjectSheetView(
                    store: store,
                    isPresentedAsNativeSheet: true,
                    onDismiss: { activeModalSheet = nil }
                )
                .pocketIonModalSheetPresentation(preset: .largeOnly)
            case .contextMenuPreview:
                ConversationContextPreviewMenu(
                    store: store,
                    onDismiss: { activeModalSheet = nil }
                )
                .pocketIonModalSheetPresentation(preset: .mediumLarge)
            }
        }
    }

    private var canPopNavigation: Bool {
        !navigationPath.isEmpty
    }

    private var canOpenSidebarBySwipe: Bool {
        guard !canPopNavigation else { return false }
        guard activeModalSheet == nil, store.presentedSheet == nil else { return false }
        return true
    }

    private func dismissKeyboard() {
        #if canImport(UIKit)
        dismissActiveKeyboard()
        #endif
    }

    #if canImport(UIKit)
    /// Warms UIKit's in-process keyboard pipeline (`UITextEffectsWindow`, `UIKeyboardLayoutStar`
    /// locale plist, `UIAssistantBarButtonItemProvider` symbols, and dictation availability) once
    /// per app process during post-launch idle time so the user's first tap on the composer avoids
    /// a ~288ms synchronous main-thread stall before the keyboard even begins to rise.
    private func scheduleIdleKeyboardPrewarmIfNeeded() {
        guard !KeyboardPipelinePrewarmer.hasPrewarmed,
              !store.isVerificationMode,
              !ProcessInfo.processInfo.arguments.contains("--ui-verify"),
              !ProcessInfo.processInfo.arguments.contains("--ui-showcase") else {
            return
        }
        Task { @MainActor in
            await launch?.untilDone()
            // A drawer or sheet that is open at that moment must not cost the warm-up: try again a little later.
            for delay in [850, 1_500, 3_000, 6_000] {
                try? await Task.sleep(for: .milliseconds(delay))
                guard !Task.isCancelled,
                      !store.isVerificationMode,
                      !KeyboardPipelinePrewarmer.hasPrewarmed else {
                    return
                }
                guard !drawerMotion.isDragging,
                      !drawerMotion.targetPresented,
                      activeModalSheet == nil,
                      store.presentedSheet == nil else {
                    continue
                }
                // The default run-loop mode is paused while a finger is scrolling, so this never lands mid-scroll.
                RunLoop.main.perform(inModes: [.default]) {
                    MainActor.assumeIsolated { KeyboardPipelinePrewarmer.prewarmIfNeeded() }
                }
            }
        }
    }
    #endif

    private func scheduleIdleDrawerPrewarmIfNeeded() {
        guard !isExpandedWorkbench, !store.isVerificationMode, !drawerMotion.isMounted else { return }
        guard drawerMotion.idlePrewarmTask == nil else { return }
        drawerMotion.idlePrewarmTask = Task { @MainActor in
            await launch?.untilDone()
            try? await Task.sleep(for: .milliseconds(450))
            guard !Task.isCancelled,
                  !isExpandedWorkbench,
                  !store.isVerificationMode,
                  !drawerMotion.isMounted,
                  !store.isSidebarPresented,
                  !drawerMotion.isDragging else {
                drawerMotion.idlePrewarmTask = nil
                return
            }
            var prewarmTransaction = Transaction()
            prewarmTransaction.disablesAnimations = true
            withTransaction(prewarmTransaction) {
                drawerMotion.progress = 0.0
                drawerMotion.isSettledClosed = true
                drawerMotion.isMounted = true
            }
            drawerMotion.idlePrewarmTask = nil
        }
    }

    private func openSidebarDrawer() {
        dismissKeyboard()
        if isExpandedWorkbench {
            withAnimation(AntigravityMotion.disclosure(reduceMotion: reduceMotion)) {
                splitColumnVisibility = (splitColumnVisibility == .detailOnly) ? .all : .detailOnly
            }
            return
        }
        drawerMotion.targetPresented = true
        #if canImport(UIKit)
        sidebarGestureHandler.isDrawerOpen = true
        #endif
        animateDrawerOpen(
            fromCurrentProgress: drawerMotion.isMounted,
            commitStoreOnCompletion: true
        )
    }

    private func closeSidebarDrawer(immediate: Bool = false, unmount: Bool = false) {
        dismissKeyboard()
        drawerMotion.targetPresented = false
        #if canImport(UIKit)
        sidebarGestureHandler.isDrawerOpen = false
        #endif
        if immediate {
            if store.isSidebarPresented {
                store.isSidebarPresented = false
            }
            drawerMotion.idlePrewarmTask?.cancel()
            drawerMotion.idlePrewarmTask = nil
            drawerMotion.animationGeneration &+= 1
            drawerMotion.isAnimatingClose = false
            drawerMotion.progress = 0.0
            drawerMotion.isSettledClosed = true
            #if canImport(UIKit)
            drawerMotion.overlayController?.syncImmediate(progress: 0.0, isSettledClosed: true)
            #endif
            if unmount && drawerMotion.isMounted {
                var resetTransaction = Transaction()
                resetTransaction.disablesAnimations = true
                withTransaction(resetTransaction) {
                    drawerMotion.isMounted = false
                }
            }
        } else {
            animateDrawerClosed(commitStoreOnCompletion: true)
        }
    }

    private func animateDrawerOpen(
        fromCurrentProgress: Bool,
        initialVelocity: CGFloat = 0.0,
        commitStoreOnCompletion: Bool = false
    ) {
        drawerMotion.idlePrewarmTask?.cancel()
        drawerMotion.idlePrewarmTask = nil
        drawerMotion.animationGeneration &+= 1
        let gen = drawerMotion.animationGeneration
        drawerMotion.targetPresented = true
        drawerMotion.isAnimatingClose = false
        let commitOpenState: @MainActor () -> Void = {
            guard commitStoreOnCompletion,
                  drawerMotion.animationGeneration == gen,
                  drawerMotion.targetPresented,
                  !drawerMotion.isDragging else { return }
            if !store.isSidebarPresented {
                store.isSidebarPresented = true
            }
        }
        if !drawerMotion.isMounted {
            drawerMotion.progress = 0.0
            drawerMotion.isSettledClosed = false
            drawerMotion.pendingOpenAnimation = (gen, initialVelocity, reduceMotion, commitStoreOnCompletion)
            var mountTransaction = Transaction()
            mountTransaction.disablesAnimations = true
            withTransaction(mountTransaction) {
                drawerMotion.isMounted = true
            }
            Task { @MainActor in
                guard drawerMotion.animationGeneration == gen,
                      drawerMotion.targetPresented,
                      !drawerMotion.isDragging else { return }
                #if canImport(UIKit)
                if let overlay = drawerMotion.overlayController,
                   drawerMotion.pendingOpenAnimation?.generation == gen {
                    drawerMotion.pendingOpenAnimation = nil
                    drawerMotion.progress = 1.0
                    overlay.animate(
                        toOpen: true,
                        initialVelocity: initialVelocity,
                        reduceMotion: reduceMotion
                    ) { finished in
                        if finished {
                            commitOpenState()
                        }
                    }
                    return
                }
                #else
                drawerMotion.pendingOpenAnimation = nil
                withAnimation(AntigravityMotion.drawerOpen(reduceMotion: reduceMotion)) {
                    drawerMotion.progress = 1.0
                } completion: {
                    commitOpenState()
                }
                #endif
            }
        } else {
            drawerMotion.isSettledClosed = false
            let liveProgress = drawerMotion.liveVisualProgress
            if fromCurrentProgress || liveProgress < 0.999 {
                #if canImport(UIKit)
                if let overlay = drawerMotion.overlayController {
                    drawerMotion.progress = 1.0
                    overlay.animate(
                        toOpen: true,
                        initialVelocity: initialVelocity,
                        reduceMotion: reduceMotion
                    ) { finished in
                        if finished {
                            commitOpenState()
                        }
                    }
                    return
                }
                #endif
                let animation = abs(initialVelocity) > 0.05
                    ? AntigravityMotion.drawerSettle(
                        initialVelocity: initialVelocity,
                        isClosing: false,
                        reduceMotion: reduceMotion
                    )
                    : AntigravityMotion.drawerOpen(reduceMotion: reduceMotion)
                withAnimation(animation) {
                    drawerMotion.progress = 1.0
                } completion: {
                    commitOpenState()
                }
            } else {
                commitOpenState()
            }
        }
    }

    private func animateDrawerClosed(
        initialVelocity: CGFloat = 0.0,
        commitStoreOnCompletion: Bool = false
    ) {
        drawerMotion.targetPresented = false
        guard drawerMotion.isMounted else {
            drawerMotion.isAnimatingClose = false
            drawerMotion.isSettledClosed = true
            if commitStoreOnCompletion && store.isSidebarPresented {
                store.isSidebarPresented = false
            }
            return
        }
        // Never clip an already-running close animation if a redundant close signal arrives.
        if drawerMotion.isAnimatingClose && drawerMotion.progress <= 0.001 {
            return
        }
        drawerMotion.animationGeneration &+= 1
        let gen = drawerMotion.animationGeneration
        let liveProgress = drawerMotion.liveVisualProgress
        if liveProgress <= 0.001 {
            drawerMotion.isAnimatingClose = false
            drawerMotion.progress = 0.0
            drawerMotion.isSettledClosed = true
            #if canImport(UIKit)
            drawerMotion.overlayController?.syncImmediate(progress: 0.0, isSettledClosed: true)
            #endif
            if commitStoreOnCompletion && store.isSidebarPresented {
                store.isSidebarPresented = false
            }
            return
        }
        drawerMotion.isAnimatingClose = true
        #if canImport(UIKit)
        if let overlay = drawerMotion.overlayController {
            drawerMotion.progress = 0.0
            overlay.animate(
                toOpen: false,
                initialVelocity: initialVelocity,
                reduceMotion: reduceMotion
            ) { finished in
                guard finished,
                      drawerMotion.animationGeneration == gen,
                      !drawerMotion.targetPresented,
                      !drawerMotion.isDragging else { return }
                drawerMotion.isAnimatingClose = false
                drawerMotion.progress = 0.0
                drawerMotion.isSettledClosed = true
                overlay.syncImmediate(progress: 0.0, isSettledClosed: true)
                if commitStoreOnCompletion && store.isSidebarPresented {
                    store.isSidebarPresented = false
                }
            }
            return
        }
        #endif
        let animation = abs(initialVelocity) > 0.05
            ? AntigravityMotion.drawerSettle(
                initialVelocity: initialVelocity,
                isClosing: true,
                reduceMotion: reduceMotion
            )
            : AntigravityMotion.drawerClose(reduceMotion: reduceMotion)
        withAnimation(animation) {
            drawerMotion.progress = 0.0
        } completion: {
            if drawerMotion.animationGeneration == gen
                && !drawerMotion.targetPresented
                && !drawerMotion.isDragging
                && drawerMotion.progress <= 0.001 {
                drawerMotion.isAnimatingClose = false
                drawerMotion.progress = 0.0
                drawerMotion.isSettledClosed = true
                if commitStoreOnCompletion && store.isSidebarPresented {
                    store.isSidebarPresented = false
                }
            }
        }
    }

    private func handleSidebarDragBegan(_ startProgress: CGFloat) {
        drawerMotion.idlePrewarmTask?.cancel()
        drawerMotion.idlePrewarmTask = nil
        if drawerMotion.dragSignpost == nil {
            drawerMotion.dragSignpost = AntigravityPerfSignpost.begin(AntigravityPerfSignpost.drawerDragSession)
        }
        dismissKeyboard()
        drawerMotion.animationGeneration &+= 1
        drawerMotion.isAnimatingClose = false
        drawerMotion.isDragging = true
        drawerMotion.isSettledClosed = false
        if !drawerMotion.isMounted {
            drawerMotion.progress = startProgress
            var beginTransaction = Transaction()
            beginTransaction.disablesAnimations = true
            withTransaction(beginTransaction) {
                drawerMotion.isMounted = true
            }
        } else {
            #if canImport(UIKit)
            let snapped = drawerMotion.overlayController?.beginInteractiveDrag(fallbackProgress: startProgress) ?? startProgress
            drawerMotion.progress = snapped
            #else
            drawerMotion.progress = startProgress
            #endif
        }
    }

    private func handleSidebarDragChanged(_ progress: CGFloat) {
        guard drawerMotion.isDragging else { return }
        drawerMotion.progress = progress
        #if canImport(UIKit)
        drawerMotion.overlayController?.setInteractiveProgress(progress)
        #endif
    }

    private func handleSidebarDragEnded(
        shouldOpen: Bool,
        horizontalVelocityPtPerSec: CGFloat,
        drawerWidthPt: CGFloat,
        releaseProgress: CGFloat
    ) {
        if let activeSignpost = drawerMotion.dragSignpost {
            AntigravityPerfSignpost.end(AntigravityPerfSignpost.drawerDragSession, activeSignpost)
            drawerMotion.dragSignpost = nil
        }
        let currentProgress = min(max(releaseProgress, 0.0), 1.0)
        let targetProgress: CGFloat = shouldOpen ? 1.0 : 0.0
        let springVelocity = AntigravityMotion.normalizedDrawerSpringVelocity(
            horizontalVelocityPtPerSec: horizontalVelocityPtPerSec,
            drawerWidthPt: drawerWidthPt,
            currentProgress: currentProgress,
            targetProgress: targetProgress
        )
        drawerMotion.isDragging = false
        drawerMotion.targetPresented = shouldOpen
        #if canImport(UIKit)
        sidebarGestureHandler.isDrawerOpen = shouldOpen
        #endif
        if shouldOpen {
            AntigravityHaptics.softImpact()
            animateDrawerOpen(
                fromCurrentProgress: true,
                initialVelocity: springVelocity,
                commitStoreOnCompletion: true
            )
        } else {
            animateDrawerClosed(
                initialVelocity: springVelocity,
                commitStoreOnCompletion: true
            )
        }
    }

    @ViewBuilder
    private var tabRootContentView: some View {
        switch selectedTab {
        case .agents, .settings:
            AgentsHomeViewController(
                store: store,
                onSelectTab: { tab in selectedTab = tab },
                onOpenSidebar: {
                    openSidebarDrawer()
                },
                onOpenDisplayOptions: { activeModalSheet = .displayOptions },
                onOpenNewProject: { activeModalSheet = .createProject },
                onOpenContextMenuPreview: { activeModalSheet = .contextMenuPreview },
                onOpenConversation: { convId in
                    openOrCreateConversation(convId, defaultProjectSlug: store.selectedProjectId)
                },
                onOpenSettings: {
                    store.activeRoute = .pairingSettings
                }
            )
        case .automations:
            AutomationsViewController(
                store: store,
                onSelectTab: { tab in selectedTab = tab },
                onOpenDisplayOptions: { activeModalSheet = .displayOptions },
                onOpenSidebar: {
                    openSidebarDrawer()
                },
                onOpenAutomationDetail: { autoId in
                    store.openAutomationDetail(autoId)
                }
            )
        }
    }

    @ViewBuilder
    private func pushedDestinationView(for destination: ShellPushDestination) -> some View {
        switch destination {
        case .cascadeChat:
            CascadeChatViewController(
                store: store,
                onBack: {
                    popTopDestination()
                }
            )
        case .automationDetail(let automationId):
            AutomationDetailView(
                store: store,
                automationId: automationId,
                onBack: {
                    popTopDestination()
                }
            )
        case .rulesAndSkills:
            CustomizationsSettingsView(
                store: store,
                scope: store.customizationsPresentationScope,
                onBack: {
                    popTopDestination()
                }
            )
        case .settings:
            settingsDestinationView
        case .aboutPocketIon:
            AboutPocketIonView(
                store: store,
                onOpenFeatures: {
                    navigationPath.append(.aboutFeatures)
                },
                onOpenLicenses: {
                    navigationPath.append(.aboutLicenses)
                },
                onBack: {
                    popTopDestination()
                }
            )
        case .aboutFeatures:
            AboutFeaturesView(
                store: store,
                onBack: {
                    popTopDestination()
                }
            )
        case .aboutLicenses:
            OpenSourceLicensesView(
                store: store,
                onBack: {
                    popTopDestination()
                }
            )
        case .planReview:
            ImplementationPlanReviewViewController(store: store)
        case .turnDiffReview:
            TurnDiffReviewViewController(store: store)
        }
    }

    @ViewBuilder
    private func withInteractivePopGesture<Content: View>(_ content: Content) -> some View {
        #if canImport(UIKit)
        content.antigravityInteractivePopGesture(
            handler: popGestureHandler,
            stackDepth: navigationPath.count,
            allowsInteractivePop: canPopNavigation,
            onPopFallback: {
                withAnimation(AntigravityMotion.navigationPop(reduceMotion: reduceMotion)) {
                    popTopDestination()
                }
            }
        )
        #else
        content
        #endif
    }

    private func popTopDestination() {
        dismissKeyboard()
        if !navigationPath.isEmpty {
            navigationPath.removeLast()
        } else {
            store.activeRoute = .tabRoot
        }
    }

    private func syncNavigationPath(from newRoute: AntigravityNavigationRoute) {
        switch newRoute {
        case .tabRoot:
            activeInspectorDestination = nil
            if !navigationPath.isEmpty {
                navigationPath.removeAll()
            }
        case .pairingSettings:
            activeInspectorDestination = nil
            if navigationPath.last == .settings
                || navigationPath.last == .aboutPocketIon
                || navigationPath.last == .aboutFeatures
                || navigationPath.last == .aboutLicenses {
                return
            }
            if let existingIndex = navigationPath.lastIndex(of: .settings) {
                navigationPath.removeSubrange((existingIndex + 1)...)
            } else if navigationPath.contains(.cascadeChat) {
                navigationPath.append(.settings)
            } else {
                navigationPath = [.settings]
            }
        case .cascadeChat:
            activeInspectorDestination = nil
            if navigationPath.last == .cascadeChat {
                return
            }
            if let existingIndex = navigationPath.lastIndex(of: .cascadeChat) {
                navigationPath.removeSubrange((existingIndex + 1)...)
            } else if case .automationDetail = navigationPath.last {
                navigationPath.append(.cascadeChat)
            } else {
                navigationPath = [.cascadeChat]
            }
        case .automationDetail(let aid):
            activeInspectorDestination = nil
            let target = ShellPushDestination.automationDetail(aid)
            if navigationPath.last == target {
                return
            }
            navigationPath = [target]
        case .rulesAndSkills:
            activeInspectorDestination = nil
            if navigationPath.last == .rulesAndSkills {
                return
            }
            if let existingIndex = navigationPath.lastIndex(of: .rulesAndSkills) {
                navigationPath.removeSubrange((existingIndex + 1)...)
            } else if navigationPath.contains(.cascadeChat) {
                navigationPath.append(.rulesAndSkills)
            } else {
                navigationPath = [.rulesAndSkills]
            }
        case .planReview:
            if isExpandedWorkbench {
                if navigationPath.last != .cascadeChat {
                    navigationPath = [.cascadeChat]
                }
                activeInspectorDestination = .planReview
                return
            }
            if navigationPath.last == .planReview {
                return
            }
            if let chatIdx = navigationPath.lastIndex(of: .cascadeChat) {
                var updated = Array(navigationPath.prefix(through: chatIdx))
                updated.append(.planReview)
                navigationPath = updated
            } else {
                navigationPath = [.cascadeChat, .planReview]
            }
        case .turnDiffReview:
            if isExpandedWorkbench {
                if navigationPath.last != .cascadeChat {
                    navigationPath = [.cascadeChat]
                }
                activeInspectorDestination = .turnDiffReview
                return
            }
            if navigationPath.last == .turnDiffReview {
                return
            }
            if let chatIdx = navigationPath.lastIndex(of: .cascadeChat) {
                var updated = Array(navigationPath.prefix(through: chatIdx))
                updated.append(.turnDiffReview)
                navigationPath = updated
            } else {
                navigationPath = [.cascadeChat, .turnDiffReview]
            }
        }
    }

    private func syncActiveRoute(from path: [ShellPushDestination]) {
        if !path.contains(.cascadeChat) {
            if store.activeCascadeId.isEmpty {
                store.discardPendingDraftConversation()
            }
            store.discardUnsentEmptyLocalDrafts()
        }
        switch path.last {
        case .none:
            if store.activeRoute != .tabRoot {
                store.activeRoute = .tabRoot
            }
        case .cascadeChat:
            if case .cascadeChat = store.activeRoute {
                // Keep exact activeCascadeId while already on the conversation route.
            } else {
                store.activeRoute = .cascadeChat(store.activeCascadeId)
            }
        case .automationDetail(let aid):
            if store.activeRoute != .automationDetail(aid) {
                store.activeRoute = .automationDetail(aid)
            }
        case .rulesAndSkills:
            if store.activeRoute != .rulesAndSkills {
                store.activeRoute = .rulesAndSkills
            }
        case .settings, .aboutPocketIon, .aboutFeatures, .aboutLicenses:
            if store.activeRoute != .pairingSettings {
                store.activeRoute = .pairingSettings
            }
        case .planReview:
            if store.activeRoute != .planReview {
                store.activeRoute = .planReview
            }
        case .turnDiffReview:
            if store.activeRoute != .turnDiffReview {
                store.activeRoute = .turnDiffReview
            }
        }
    }

    private var settingsDestinationView: some View {
        RemotePairingViewController(
            store: store,
            externalScannerTrigger: $settingsScannerTriggered,
            onConnected: {
                if case .cascadeChat(let cid) = store.activeRoute, !cid.isEmpty {
                    selectedTab = .agents
                } else {
                    navigationPath.removeAll()
                    selectedTab = .agents
                    store.activeRoute = .tabRoot
                }
            },
            onBack: {
                popTopDestination()
            },
            onOpenAbout: {
                navigationPath.append(.aboutPocketIon)
            }
        )
        .background(AntigravityTheme.canvasObsidian.ignoresSafeArea())
    }

    private func openOrCreateConversation(_ rawId: String, defaultProjectSlug: String) {
        if rawId == "new-conversation" || rawId.hasPrefix("new-") {
            let slug: String = {
                if rawId.hasPrefix("new-") && rawId != "new-conversation" {
                    return String(rawId.dropFirst(4))
                }
                if !defaultProjectSlug.isEmpty {
                    return defaultProjectSlug
                }
                return store.isVerificationMode
                    ? "ledger-svc"
                    : AntigravityCloudDetector.noProjectDisplayName
            }()
            _ = store.createConversationInProject(slug)
            return
        }
        let mappedId: String = {
            switch rawId {
            case "conv-rate-limiter", "proj-conv-rate-limiter": return "cas-rate-limiter"
            case "conv-flaky-settlement", "proj-conv-flaky-batch": return "cas-flaky-settlement"
            case "conv-upgrade-go", "proj-conv-upgrade-go": return "cas-upgrade-go"
            case "conv-release-checklist": return "cas-release-checklist"
            default: return rawId
            }
        }()
        store.selectCascade(mappedId)
    }

    // MARK: - Isolated Deterministic ESDD Scenes (All 19 UE v2.1 Boards)

    @ViewBuilder
    private func isolatedESDDSceneView(for verifyCase: ESDDVerifySceneCase) -> some View {
        AntigravityDuoVerifySceneHost(
            verifyCase: verifyCase,
            store: store,
            sidebarBuilder: {
                sidebarPanelView(isDocked: true)
            },
            rawSceneBuilder: {
                rawIsolatedESDDSceneView(for: verifyCase)
            }
        )
    }

    @ViewBuilder
    private func rawIsolatedESDDSceneView(for verifyCase: ESDDVerifySceneCase) -> some View {
        switch verifyCase {
        case .agentsHome:
            AgentsHomeViewController(store: store)
        case .sidebarDrawer:
            AgentsSidebarDrawerView(store: store, showWelcomeBackdrop: true)
        case .displayOptions:
            DisplayOptionsSheetView(store: store)
        case .contextMenuPin:
            ConversationContextPreviewMenu(store: store)
        case .createProject:
            CreateProjectSheetView(store: store)
        case .automations:
            AutomationsViewController(store: store)
        case .automationDetail:
            AutomationDetailView(store: store)
        case .automationEdit:
            AutomationEditSheetView(store: store)
        case .chatAndComposer:
            CascadeChatViewController(store: store)
        case .permissionsPreset:
            PermissionsPresetPopoverView(store: store, showHomeBackdrop: true)
        case .addContext:
            AddContextSheetView(store: store, startExpanded: false, showHomeBackdrop: true)
        case .slashMenu:
            SlashCommandMenuOverlayView(store: store, showHomeBackdrop: true)
        case .modelAndMode:
            ModelAndModeSheetView(store: store)
        case .structuredQuestion:
            StructuredQuestionCardView(store: store)
        case .planReview:
            ImplementationPlanReviewViewController(store: store)
        case .turnDiffReview:
            TurnDiffReviewViewController(store: store)
        case .liveActivitySpec:
            AntigravityLiveActivitySpecShowcaseView(store: store)
        case .rulesAndSkills:
            CustomizationsSettingsView(store: store, projectName: "ledger-svc")
        case .settings:
            RemotePairingViewController(store: store)
        }
    }

    @ViewBuilder
    private func isolatedShowcaseSceneView(for showcaseCase: ShowcaseSceneCase) -> some View {
        switch showcaseCase {
        case .welcome, .welcomeConnecting:
            AntigravityWelcomeView(store: store)
        case .signInOpening:
            SignInShowcaseScene(stage: .opening)
        case .signInSlow:
            SignInShowcaseScene(stage: .stillOpening)
        case .signInPage:
            SignInShowcaseScene(stage: .page)
        case .signInReturning:
            SignInShowcaseScene(stage: .returning)
        case .signInDone:
            SignInShowcaseScene(stage: .signedIn)
        case .signInContinue:
            SignInShowcaseScene(stage: .signedInContinue)
        case .signInError:
            SignInShowcaseScene(stage: .unreachable)
        case .connectHost:
            AntigravityWelcomeView(store: store, initialShowConnectSheet: true)
        case .pairQR, .pairQRForeign, .pairQROffline, .pairQRBackOnline, .pairQRNoCamera,
             .pairQRNoCameraOffline, .linkExpired:
            PairingShowcaseScene(store: store, showcaseCase: showcaseCase)
        case .globalSearch:
            AgentsHomeViewController(store: store, initialShowGlobalSearch: true)
        case .hostStatus:
            HostStatusShowcaseView(lang: store.appearancePreferences.language)
        case .sidebarPinned, .sidebarOffline, .sidebarFolded:
            AgentsSidebarDrawerView(store: store, showWelcomeBackdrop: true)
        case .conversationOverview, .artifactsEmpty, .artifactsFailed:
            SheetShowcaseScene(store: store) { ConversationOverviewSheetView(store: store) }
        case .artifactsLoading:
            SheetShowcaseScene(store: store) { ConversationOverviewSheetView(store: store, showcase: .loading) }
        case .artifactsOffline:
            SheetShowcaseScene(store: store) { ConversationOverviewSheetView(store: store, showcase: .offline) }
        case .sheetSearch:
            SheetShowcaseScene(store: store) { SheetShowcaseSearch() }
        case .sheetForm:
            SheetShowcaseScene(store: store) { SheetShowcaseForm(name: "") }
        case .sheetFormTyped:
            SheetShowcaseScene(store: store) { SheetShowcaseForm(name: "feat/rate-limit") }
        case .sheetFormPages:
            SheetShowcaseScene(store: store) { SheetShowcaseFormPages() }
        case .sheetFew:
            SheetShowcaseScene(store: store) { SheetShowcaseFew(loads: false) }
        case .sheetFewLoads:
            SheetShowcaseScene(store: store) { SheetShowcaseFew(loads: true) }
        case .sheetShort:
            SheetShowcaseScene(store: store) { SheetShowcaseShort(hasPinned: false) }
        case .sheetShortPinned:
            SheetShowcaseScene(store: store) { SheetShowcaseShort(hasPinned: true) }
        case .modelUsage:
            ModelAndModeSheetView(store: store, initialShowUsagePage: true)
        case .liveActivityLive:
            LiveActivityShowcaseScene(store: store)
        case .widgets:
            PocketIonWidgetSpecShowcaseView()
        case .islandNotice:
            IslandNoticeShowcaseView()
        case .islandNoticeLive:
            IslandNoticeShowcaseView(playsLive: true)
        case .activitySwarm:
            SwarmBoardSheetView(store: store, stepIndex: 0)
        case .richMediaStress, .markdownPreviewStress, .stepsRailRunning, .stepsRailDone, .stepsRailOpen, .stepsRailWaiting,
             .tableGroups, .tableWide, .tableNames,
             .newAutomation, .newAutomationOffline, .newAutomationNoInternet,
             .newConversation, .newConversationOffline, .newConversationOneComputer:
            CascadeChatViewController(store: store)
        case .topOfList:
            EarlierMessagesShowcase(language: store.appearancePreferences.language)
        case .topBar:
            TopBarShowcaseView(store: store)
        case .artifactPage:
            RichArtifactViewerSheet(store: store, artifactPath: ShowcaseSceneCase.webPage.artifactPath)
        }
    }
}

/// Starts the real showcase Live Activity and exposes its outcome to `AntigravityShowcaseUITests`
/// through an invisible accessibility element.
private struct LiveActivityShowcaseScene: View {
    let store: AntigravitySessionStore
    @State private var status = "pending"

    var body: some View {
        CascadeChatViewController(store: store)
            .overlay(alignment: .bottom) {
                Color.clear
                    .frame(width: 1, height: 1)
                    .accessibilityElement()
                    .accessibilityIdentifier("showcase-live-activity-status")
                    .accessibilityLabel(status)
            }
            .task {
                status = await LiveActivityCoordinator.shared.startShowcaseDemoActivity()
            }
    }
}

/// Hosts isolated `--ui-verify` scenes inside the real iPhone Duo adaptive container when running
/// on iPhone Duo (unfolded Regular workbench `NavigationSplitView` + trailing `.inspector`, or
/// outer/vertical-bar `NavigationStack` so `.toolbar` items render in the iOS 27 side bar), while
/// remaining a zero-overhead pass-through on standard compact iPhones.
private struct AntigravityDuoVerifySceneHost<Sidebar: View, RawScene: View>: View {
    let verifyCase: ESDDVerifySceneCase
    @Bindable var store: AntigravitySessionStore
    @ViewBuilder let sidebarBuilder: () -> Sidebar
    @ViewBuilder let rawSceneBuilder: () -> RawScene

    @Environment(\.antigravityDuoLayoutProfile) private var duoLayout
    @State private var splitVisibility: NavigationSplitViewVisibility = .all

    private var needsVerticalBarNavigationHost: Bool {
        switch verifyCase {
        case .chatAndComposer, .automationDetail, .rulesAndSkills, .settings:
            return true
        default:
            return false
        }
    }

    var body: some View {
        if duoLayout.isExpandedWorkbench {
            switch verifyCase {
            case .agentsHome:
                NavigationSplitView(columnVisibility: $splitVisibility) {
                    sidebarBuilder()
                        .navigationSplitViewColumnWidth(min: 220, ideal: 248, max: 276)
                        .toolbar(.hidden, for: .navigationBar)
                } detail: {
                    NavigationStack {
                        AgentsHomeViewController(store: store)
                            .antigravityDuoNavigationBarVisibility()
                    }
                }
                .navigationSplitViewStyle(.balanced)
            case .chatAndComposer:
                NavigationSplitView(columnVisibility: $splitVisibility) {
                    sidebarBuilder()
                        .navigationSplitViewColumnWidth(min: 220, ideal: 248, max: 276)
                        .toolbar(.hidden, for: .navigationBar)
                } detail: {
                    NavigationStack {
                        CascadeChatViewController(store: store)
                            .antigravityDuoNavigationBarVisibility()
                    }
                }
                .navigationSplitViewStyle(.balanced)
            case .turnDiffReview:
                NavigationSplitView(columnVisibility: .constant(.detailOnly)) {
                    sidebarBuilder()
                        .navigationSplitViewColumnWidth(min: 220, ideal: 248, max: 276)
                        .toolbar(.hidden, for: .navigationBar)
                } detail: {
                    NavigationStack {
                        CascadeChatViewController(store: store)
                            .antigravityDuoNavigationBarVisibility()
                    }
                    .inspector(isPresented: .constant(true)) {
                        TurnDiffReviewViewController(store: store)
                            .inspectorColumnWidth(min: 320, ideal: 380, max: 440)
                            .background(AntigravityTheme.canvasObsidian.ignoresSafeArea())
                    }
                }
                .navigationSplitViewStyle(.balanced)
            default:
                if duoLayout.usesVerticalSystemBar && needsVerticalBarNavigationHost {
                    NavigationStack {
                        rawSceneBuilder()
                            .antigravityDuoNavigationBarVisibility()
                    }
                } else {
                    rawSceneBuilder()
                }
            }
        } else if duoLayout.usesVerticalSystemBar && needsVerticalBarNavigationHost {
            NavigationStack {
                rawSceneBuilder()
                    .antigravityDuoNavigationBarVisibility()
            }
        } else if verifyCase == .settings {
            NavigationStack {
                rawSceneBuilder()
                    .toolbar(.hidden, for: .navigationBar)
            }
        } else {
            rawSceneBuilder()
        }
    }
}

#if canImport(UIKit)
@MainActor
private protocol SidebarDrawerOverlayControlling: AnyObject {
    var liveVisualProgress: CGFloat { get }
    func beginInteractiveDrag(fallbackProgress: CGFloat) -> CGFloat
    func setInteractiveProgress(_ progress: CGFloat)
    func syncImmediate(progress: CGFloat, isSettledClosed: Bool)
    func animate(
        toOpen: Bool,
        initialVelocity: CGFloat,
        reduceMotion: Bool,
        completion: @escaping @MainActor (Bool) -> Void
    )
}
#endif

/// Motion state isolated from `AntigravityRootContainerView.body`.
/// Only `isMounted` is `@Observable` (flipped once on idle prewarm or cold open); per-frame
/// swipe progress and spring settles run imperatively on UIKit `CALayer` transforms so 120Hz
/// side-swipes trigger zero SwiftUI `body`, `View Transform`, or Liquid Glass layout updates.
@MainActor
@Observable
private final class SidebarDrawerMotionState {
    var isMounted: Bool = false
    @ObservationIgnored var progress: CGFloat = 0.0
    @ObservationIgnored var isDragging: Bool = false
    /// True once the kept-alive drawer has finished closing (or during idle prewarm) so the
    /// offscreen subtree is hidden from rendering, hit-testing, and accessibility without unmounting.
    @ObservationIgnored var isSettledClosed: Bool = true
    @ObservationIgnored var targetPresented: Bool = false
    @ObservationIgnored var isAnimatingClose: Bool = false
    @ObservationIgnored var animationGeneration: UInt64 = 0
    @ObservationIgnored var dragSignpost: AntigravityPerfSignpost.IntervalState? = nil
    @ObservationIgnored var idlePrewarmTask: Task<Void, Never>? = nil
    @ObservationIgnored var pendingOpenAnimation: (generation: UInt64, initialVelocity: CGFloat, reduceMotion: Bool, commitStoreOnCompletion: Bool)? = nil
    #if canImport(UIKit)
    @ObservationIgnored weak var overlayController: (any SidebarDrawerOverlayControlling)? = nil
    #endif

    var liveVisualProgress: CGFloat {
        #if canImport(UIKit)
        if let overlayController {
            return overlayController.liveVisualProgress
        }
        #endif
        return isMounted ? progress : 0.0
    }
}

private struct SidebarDrawerOverlayMountHost<PanelContent: View>: View {
    let store: AntigravitySessionStore
    let motion: SidebarDrawerMotionState
    let drawerWidth: CGFloat
    let layoutDirection: LayoutDirection
    let colorScheme: ColorScheme
    let designProfile: AntigravityDesignProfile
    let onTapScrim: () -> Void
    @ViewBuilder let panelContent: (Bool) -> PanelContent

    var body: some View {
        if motion.isMounted {
            // Keep `isPanelVisible` bound strictly to committed `store.isSidebarPresented` (never
            // `motion.isDragging`) so Frame 0 of an interactive swipe never triggers a synchronous
            // drawer `body` or snapshot recomputation while the finger is moving.
            let isPanelVisible = store.isSidebarPresented
            #if canImport(UIKit)
            SidebarDrawerOverlayRepresentable(
                store: store,
                motion: motion,
                isPanelVisible: isPanelVisible,
                drawerWidth: drawerWidth,
                layoutDirection: layoutDirection,
                colorScheme: colorScheme,
                designProfile: designProfile,
                onTapScrim: onTapScrim,
                panelContent: panelContent(isPanelVisible)
            )
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            #else
            ZStack(alignment: .leading) {
                Color.black.opacity(designProfile.drawerScrimOpacity(for: colorScheme))
                    .ignoresSafeArea()
                    .opacity(motion.isSettledClosed ? 0.0 : min(max(motion.progress, 0.0), 1.0))
                    .onTapGesture(perform: onTapScrim)
                panelContent(isPanelVisible)
                    .frame(width: drawerWidth)
                    .frame(maxHeight: .infinity)
                    .offset(x: (layoutDirection == .rightToLeft ? drawerWidth : -drawerWidth) * (1.0 - min(max(motion.progress, 0.0), 1.0)))
            }
            #endif
        }
    }
}

#if canImport(UIKit)
private struct SidebarDrawerOverlayRepresentable<PanelContent: View>: UIViewControllerRepresentable {
    let store: AntigravitySessionStore
    let motion: SidebarDrawerMotionState
    let isPanelVisible: Bool
    let drawerWidth: CGFloat
    let layoutDirection: LayoutDirection
    let colorScheme: ColorScheme
    let designProfile: AntigravityDesignProfile
    let onTapScrim: () -> Void
    let panelContent: PanelContent

    func makeUIViewController(context: Context) -> SidebarDrawerOverlayViewController<PanelContent> {
        let controller = SidebarDrawerOverlayViewController(
            panelContent: panelContent,
            isPanelVisible: isPanelVisible,
            colorScheme: colorScheme,
            drawerWidth: drawerWidth,
            isRTL: layoutDirection == .rightToLeft,
            scrimOpacity: designProfile.drawerScrimOpacity(for: colorScheme),
            shadowOpacity: designProfile.drawerShadowOpacity(for: colorScheme),
            designProfile: designProfile,
            initialProgress: motion.progress,
            initialSettledClosed: motion.isSettledClosed,
            onTapScrim: onTapScrim
        )
        motion.overlayController = controller
        if let pending = motion.pendingOpenAnimation {
            motion.pendingOpenAnimation = nil
            let gen = pending.generation
            let velocity = pending.initialVelocity
            let rm = pending.reduceMotion
            let commitStore = pending.commitStoreOnCompletion
            Task { @MainActor [weak controller] in
                await Task.yield()
                guard let controller,
                      motion.animationGeneration == gen,
                      motion.targetPresented,
                      !motion.isDragging else { return }
                motion.progress = 1.0
                controller.animate(
                    toOpen: true,
                    initialVelocity: velocity,
                    reduceMotion: rm
                ) { finished in
                    guard finished,
                          commitStore,
                          motion.animationGeneration == gen,
                          motion.targetPresented,
                          !motion.isDragging else { return }
                    if !store.isSidebarPresented {
                        store.isSidebarPresented = true
                    }
                }
            }
        }
        return controller
    }

    func updateUIViewController(
        _ uiViewController: SidebarDrawerOverlayViewController<PanelContent>,
        context: Context
    ) {
        motion.overlayController = uiViewController
        uiViewController.updateConfiguration(
            panelContent: panelContent,
            isPanelVisible: isPanelVisible,
            colorScheme: colorScheme,
            drawerWidth: drawerWidth,
            isRTL: layoutDirection == .rightToLeft,
            scrimOpacity: designProfile.drawerScrimOpacity(for: colorScheme),
            shadowOpacity: designProfile.drawerShadowOpacity(for: colorScheme),
            designProfile: designProfile,
            onTapScrim: onTapScrim
        )
    }

    static func dismantleUIViewController(
        _ uiViewController: SidebarDrawerOverlayViewController<PanelContent>,
        coordinator: ()
    ) {
        uiViewController.teardown()
    }
}

private final class SidebarDrawerOverlayContainerView: UIView {
    var isSettledClosed: Bool = true

    override func hitTest(_ point: CGPoint, with event: UIEvent?) -> UIView? {
        guard !isSettledClosed else { return nil }
        let hit = super.hitTest(point, with: event)
        return (hit === self) ? nil : hit
    }
}

@MainActor
private final class SidebarDrawerOverlayViewController<PanelContent: View>: UIViewController, SidebarDrawerOverlayControlling {
    private let overlayContainer = SidebarDrawerOverlayContainerView(frame: .zero)
    private let scrimView = UIView(frame: .zero)
    private let scrimDismissTargetView = UIView(frame: .zero)
    private let panelContainerView = UIView(frame: .zero)
    private let shadowStripLayer = CAGradientLayer()
    private let panelHostingController: UIHostingController<AnyView>

    private var isPanelVisible: Bool
    private var colorScheme: ColorScheme
    private var drawerWidth: CGFloat
    private var isRTL: Bool
    private var maxScrimOpacity: CGFloat
    private var maxShadowOpacity: CGFloat
    private var designProfile: AntigravityDesignProfile
    private var onTapScrim: () -> Void

    private var committedProgress: CGFloat
    private var isSettledClosed: Bool
    private var activeAnimator: UIViewPropertyAnimator?
    private var animationGeneration: UInt64 = 0

    init(
        panelContent: PanelContent,
        isPanelVisible: Bool,
        colorScheme: ColorScheme,
        drawerWidth: CGFloat,
        isRTL: Bool,
        scrimOpacity: Double,
        shadowOpacity: Double,
        designProfile: AntigravityDesignProfile,
        initialProgress: CGFloat,
        initialSettledClosed: Bool,
        onTapScrim: @escaping () -> Void
    ) {
        self.isPanelVisible = isPanelVisible
        self.colorScheme = colorScheme
        self.drawerWidth = drawerWidth
        self.isRTL = isRTL
        self.maxScrimOpacity = CGFloat(scrimOpacity)
        self.maxShadowOpacity = CGFloat(shadowOpacity)
        self.designProfile = designProfile
        self.committedProgress = min(max(initialProgress, 0.0), 1.0)
        self.isSettledClosed = initialSettledClosed
        self.onTapScrim = onTapScrim
        self.panelHostingController = UIHostingController(
            rootView: Self.wrappedRootView(panelContent, designProfile: designProfile)
        )
        super.init(nibName: nil, bundle: nil)
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) {
        fatalError("init(coder:) has not been implemented")
    }

    private static func wrappedRootView(
        _ content: PanelContent,
        designProfile: AntigravityDesignProfile
    ) -> AnyView {
        AnyView(
            content
                .environment(\.antigravityDesignProfile, designProfile)
                .accessibilityElement(children: .contain)
                .accessibilityIdentifier("sidebar-drawer-panel")
        )
    }

    override func loadView() {
        overlayContainer.backgroundColor = .clear
        overlayContainer.isSettledClosed = isSettledClosed
        self.view = overlayContainer
    }

    override func viewDidLoad() {
        super.viewDidLoad()

        scrimView.backgroundColor = .black
        scrimView.isUserInteractionEnabled = true
        scrimView.isAccessibilityElement = false
        let scrimTap = UITapGestureRecognizer(target: self, action: #selector(handleScrimTap))
        scrimView.addGestureRecognizer(scrimTap)
        overlayContainer.addSubview(scrimView)

        scrimDismissTargetView.backgroundColor = .clear
        scrimDismissTargetView.isUserInteractionEnabled = true
        scrimDismissTargetView.accessibilityTraits = .button
        let stripTap = UITapGestureRecognizer(target: self, action: #selector(handleScrimTap))
        scrimDismissTargetView.addGestureRecognizer(stripTap)
        overlayContainer.addSubview(scrimDismissTargetView)

        panelContainerView.backgroundColor = UIColor(AntigravityTheme.surfaceSheet)
        panelContainerView.clipsToBounds = false
        overlayContainer.addSubview(panelContainerView)

        shadowStripLayer.locations = [0.0, 0.5, 1.0]
        panelContainerView.layer.addSublayer(shadowStripLayer)
        updateShadowGradientAppearance()

        addChild(panelHostingController)
        panelHostingController.safeAreaRegions = .container
        panelHostingController.view.backgroundColor = .clear
        panelHostingController.view.clipsToBounds = true
        panelContainerView.addSubview(panelHostingController.view)
        panelHostingController.didMove(toParent: self)

        applyVisibilityAndAccessibility()
        applyProgressImmediate(committedProgress)
    }

    override func viewDidLayoutSubviews() {
        super.viewDidLayoutSubviews()
        let bounds = overlayContainer.bounds
        guard bounds.width > 0, bounds.height > 0 else { return }

        let resolvedWidth = min(max(drawerWidth, 260.0), bounds.width)
        scrimView.frame = bounds

        let stripWidth = max(0, bounds.width - resolvedWidth)
        scrimDismissTargetView.frame = CGRect(
            x: isRTL ? 0.0 : resolvedWidth,
            y: 0.0,
            width: stripWidth,
            height: bounds.height
        )

        // Update bounds + center (never `frame`) so an active translation transform is preserved cleanly.
        panelContainerView.bounds = CGRect(x: 0.0, y: 0.0, width: resolvedWidth, height: bounds.height)
        panelContainerView.center = CGPoint(
            x: isRTL ? (bounds.width - resolvedWidth * 0.5) : (resolvedWidth * 0.5),
            y: bounds.height * 0.5
        )
        panelHostingController.view.frame = panelContainerView.bounds

        CATransaction.begin()
        CATransaction.setDisableActions(true)
        shadowStripLayer.frame = CGRect(
            x: isRTL ? -24.0 : resolvedWidth,
            y: 0.0,
            width: 24.0,
            height: bounds.height
        )
        CATransaction.commit()

        // Restore real window top/bottom safe areas because `.ignoresSafeArea()` on the
        // representable zeroes SwiftUI's inherited safe-area proposal on this container.
        if let windowInsets = view.window?.safeAreaInsets {
            let neededTop = max(0.0, windowInsets.top - view.safeAreaInsets.top)
            let neededBottom = max(0.0, windowInsets.bottom - view.safeAreaInsets.bottom)
            let desired = UIEdgeInsets(top: neededTop, left: 0.0, bottom: neededBottom, right: 0.0)
            if panelHostingController.additionalSafeAreaInsets != desired {
                panelHostingController.additionalSafeAreaInsets = desired
            }
        }

        if activeAnimator == nil {
            applyProgressImmediate(committedProgress)
        }
    }

    func updateConfiguration(
        panelContent: PanelContent,
        isPanelVisible: Bool,
        colorScheme: ColorScheme,
        drawerWidth: CGFloat,
        isRTL: Bool,
        scrimOpacity: Double,
        shadowOpacity: Double,
        designProfile: AntigravityDesignProfile,
        onTapScrim: @escaping () -> Void
    ) {
        let rootContentChanged = self.isPanelVisible != isPanelVisible
            || self.colorScheme != colorScheme
            || self.designProfile != designProfile
        let geometryChanged = abs(self.drawerWidth - drawerWidth) > 0.5 || self.isRTL != isRTL
        let appearanceChanged = abs(self.maxScrimOpacity - CGFloat(scrimOpacity)) > 0.001
            || abs(self.maxShadowOpacity - CGFloat(shadowOpacity)) > 0.001
            || self.isRTL != isRTL
        self.isPanelVisible = isPanelVisible
        self.colorScheme = colorScheme
        self.drawerWidth = drawerWidth
        self.isRTL = isRTL
        self.maxScrimOpacity = CGFloat(scrimOpacity)
        self.maxShadowOpacity = CGFloat(shadowOpacity)
        self.designProfile = designProfile
        self.onTapScrim = onTapScrim

        // Only replace `UIHostingController.rootView` when panel visibility or appearance
        // actually changed; live session updates flow directly via `@Observable store`.
        if rootContentChanged {
            panelHostingController.rootView = Self.wrappedRootView(panelContent, designProfile: designProfile)
        }

        if isViewLoaded {
            panelContainerView.backgroundColor = UIColor(AntigravityTheme.surfaceSheet)
            if appearanceChanged {
                updateShadowGradientAppearance()
                if activeAnimator == nil {
                    applyProgressImmediate(committedProgress)
                }
            }
            if geometryChanged {
                view.setNeedsLayout()
            }
        }
    }

    var liveVisualProgress: CGFloat {
        guard isViewLoaded else { return committedProgress }
        if activeAnimator != nil,
           let presentationLayer = panelContainerView.layer.presentation() {
            let tx = presentationLayer.affineTransform().tx
            let originX = slideOriginX
            if abs(originX) > 1.0 {
                let derived = 1.0 - (tx / originX)
                return min(max(derived, 0.0), 1.0)
            }
        }
        return committedProgress
    }

    func beginInteractiveDrag(fallbackProgress: CGFloat) -> CGFloat {
        animationGeneration &+= 1
        let startProgress = (activeAnimator != nil)
            ? liveVisualProgress
            : (isSettledClosed ? min(max(fallbackProgress, 0.0), 1.0) : committedProgress)
        stopActiveAnimator()
        isSettledClosed = false
        committedProgress = startProgress
        applyVisibilityAndAccessibility()
        applyProgressImmediate(startProgress)
        return startProgress
    }

    func setInteractiveProgress(_ progress: CGFloat) {
        let clamped = min(max(progress, 0.0), 1.0)
        if isSettledClosed {
            isSettledClosed = false
            applyVisibilityAndAccessibility()
        }
        committedProgress = clamped
        applyProgressImmediate(clamped)
    }

    func syncImmediate(progress: CGFloat, isSettledClosed: Bool) {
        animationGeneration &+= 1
        stopActiveAnimator()
        self.committedProgress = min(max(progress, 0.0), 1.0)
        self.isSettledClosed = isSettledClosed
        applyVisibilityAndAccessibility()
        applyProgressImmediate(self.committedProgress)
    }

    func animate(
        toOpen: Bool,
        initialVelocity: CGFloat,
        reduceMotion: Bool,
        completion: @escaping @MainActor (Bool) -> Void
    ) {
        animationGeneration &+= 1
        let gen = animationGeneration
        let startProgress = liveVisualProgress
        stopActiveAnimator()

        isSettledClosed = false
        applyVisibilityAndAccessibility()
        applyProgressImmediate(startProgress)

        let targetProgress: CGFloat = toOpen ? 1.0 : 0.0
        committedProgress = targetProgress

        let animator: UIViewPropertyAnimator
        if reduceMotion {
            animator = UIViewPropertyAnimator(
                duration: PocketIonMotionSpec.pageReduceMotionFadeDuration,
                curve: .easeOut
            )
        } else {
            let clampedVelocity = min(max(initialVelocity, -14.0), 14.0)
            let springBounce = toOpen ? max(0.0, 1.0 - PocketIonMotionSpec.drawerSpringDamping) : 0.0
            let timing = UISpringTimingParameters(
                duration: PocketIonMotionSpec.drawerSpringResponse,
                bounce: springBounce,
                initialVelocity: CGVector(dx: clampedVelocity, dy: 0.0)
            )
            animator = UIViewPropertyAnimator(duration: 0.0, timingParameters: timing)
        }

        let targetTransform = panelTransform(for: targetProgress)
        let targetScrimAlpha = maxScrimOpacity * targetProgress
        let targetShadowOpacity = Float(targetProgress)

        animator.addAnimations { [weak self] in
            guard let self else { return }
            self.panelContainerView.transform = targetTransform
            self.scrimView.alpha = targetScrimAlpha
        }
        animator.addCompletion { [weak self] position in
            Task { @MainActor in
                guard let self else { return }
                if self.activeAnimator === animator {
                    self.activeAnimator = nil
                }
                guard self.animationGeneration == gen else {
                    completion(false)
                    return
                }
                CATransaction.begin()
                CATransaction.setDisableActions(true)
                self.shadowStripLayer.opacity = targetShadowOpacity
                CATransaction.commit()
                completion(position == .end)
            }
        }

        // Sync gradient strip opacity on CA without forcing a SwiftUI re-render.
        let shadowAnim = CABasicAnimation(keyPath: "opacity")
        shadowAnim.fromValue = shadowStripLayer.presentation()?.opacity ?? shadowStripLayer.opacity
        shadowAnim.toValue = targetShadowOpacity
        shadowAnim.duration = toOpen ? 0.24 : 0.20
        shadowAnim.timingFunction = CAMediaTimingFunction(name: .easeOut)
        shadowStripLayer.opacity = targetShadowOpacity
        shadowStripLayer.add(shadowAnim, forKey: "drawerShadowOpacity")

        activeAnimator = animator
        animator.startAnimation()
    }

    func teardown() {
        animationGeneration &+= 1
        stopActiveAnimator()
    }

    private var slideOriginX: CGFloat {
        let width = panelContainerView.bounds.width > 0 ? panelContainerView.bounds.width : drawerWidth
        return isRTL ? width : -width
    }

    private func panelTransform(for progress: CGFloat) -> CGAffineTransform {
        let clamped = min(max(progress, 0.0), 1.0)
        return CGAffineTransform(translationX: slideOriginX * (1.0 - clamped), y: 0.0)
    }

    private func applyProgressImmediate(_ progress: CGFloat) {
        guard isViewLoaded else { return }
        let clamped = min(max(progress, 0.0), 1.0)
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        shadowStripLayer.removeAnimation(forKey: "drawerShadowOpacity")
        panelContainerView.transform = panelTransform(for: clamped)
        scrimView.alpha = isSettledClosed ? 0.0 : (maxScrimOpacity * clamped)
        shadowStripLayer.opacity = isSettledClosed ? 0.0 : Float(clamped)
        CATransaction.commit()
    }

    private func applyVisibilityAndAccessibility() {
        guard isViewLoaded else { return }
        overlayContainer.isSettledClosed = isSettledClosed
        scrimView.isHidden = isSettledClosed
        scrimDismissTargetView.isHidden = isSettledClosed
        scrimDismissTargetView.isAccessibilityElement = !isSettledClosed
        scrimDismissTargetView.accessibilityIdentifier = isSettledClosed ? nil : "sidebar-drawer-scrim"
        scrimDismissTargetView.accessibilityElementsHidden = isSettledClosed
        panelContainerView.isHidden = isSettledClosed
        panelContainerView.accessibilityElementsHidden = isSettledClosed
    }

    private func updateShadowGradientAppearance() {
        shadowStripLayer.startPoint = CGPoint(x: isRTL ? 1.0 : 0.0, y: 0.5)
        shadowStripLayer.endPoint = CGPoint(x: isRTL ? 0.0 : 1.0, y: 0.5)
        shadowStripLayer.colors = [
            UIColor.black.withAlphaComponent(maxShadowOpacity).cgColor,
            UIColor.black.withAlphaComponent(maxShadowOpacity * 0.35).cgColor,
            UIColor.clear.cgColor
        ]
    }

    private func stopActiveAnimator() {
        guard let animator = activeAnimator else { return }
        activeAnimator = nil
        animator.stopAnimation(true)
        if animator.state == .stopped {
            animator.finishAnimation(at: .current)
        }
    }

    @objc
    private func handleScrimTap() {
        guard !isSettledClosed else { return }
        onTapScrim()
    }
}
#endif

/// Zero-size leaf observer that isolates `store.isSidebarPresented` tracking from
/// `AntigravityRootContainerView.pairedShellView` so toggling the drawer never re-evaluates
/// `AgentsHomeViewController`, `ChatComposerView`, or `TextViewAdaptor`.
private struct SidebarDrawerPresentationObserverView: View {
    let store: AntigravitySessionStore
    let onPresentedChanged: (Bool) -> Void

    var body: some View {
        Color.clear
            .frame(width: 0, height: 0)
            .onChange(of: store.isSidebarPresented) { _, isPresented in
                onPresentedChanged(isPresented)
            }
    }
}

/// Isolated top notice overlay so `store.isSidebarPresented` and `store.compatibilityNoticeText`
/// changes only invalidate the banner overlay instead of the root shell container.
private struct ShellCompatibilityNoticeOverlay: View {
    let store: AntigravitySessionStore
    let lang: AppLanguage
    let reduceMotion: Bool

    var body: some View {
        let trimmedNotice = store.compatibilityNoticeText?
            .trimmingCharacters(in: .whitespacesAndNewlines)
        let visibleNotice = (!store.isVerificationMode && !store.isSidebarPresented && trimmedNotice?.isEmpty == false)
            ? trimmedNotice
            : nil

        ZStack(alignment: .top) {
            if let notice = visibleNotice {
                AntigravityTopNoticeBanner(
                    message: notice,
                    revision: store.compatibilityNoticeRevision,
                    dismissAccessibilityLabel: lang.t("Dismiss notice", "关闭提示"),
                    onDismiss: {
                        withAnimation(AntigravityMotion.disclosure(reduceMotion: reduceMotion)) {
                            store.dismissCompatibilityNotice()
                        }
                    },
                    onAutoDismiss: { finishedRevision in
                        withAnimation(AntigravityMotion.disclosure(reduceMotion: reduceMotion)) {
                            store.dismissCompatibilityNotice(matchingRevision: finishedRevision)
                        }
                    }
                )
                .padding(.horizontal, 14)
                .padding(.top, AntigravityTopNoticeBanner.defaultTopBarClearancePt)
                .transition(
                    reduceMotion
                        ? .opacity
                        : .move(edge: .top).combined(with: .opacity)
                )
            }
        }
        .animation(
            AntigravityMotion.disclosure(reduceMotion: reduceMotion),
            value: visibleNotice != nil
        )
    }
}

/// Isolated app-level result toast overlay rendered in Liquid Glass.
/// Positioned centered 10pt above the composer in chat, and above the bottom safe area elsewhere.
private struct ShellActionFeedbackOverlay: View {
    let store: AntigravitySessionStore
    let lang: AppLanguage
    let reduceMotion: Bool

    private var isInChat: Bool {
        if case .cascadeChat = store.activeRoute {
            return true
        }
        return false
    }

    private var bottomPadding: CGFloat {
        // 10pt above the floating composer in chat; clean clearance above bottom safe area elsewhere.
        isInChat ? 84 : 18
    }

    var body: some View {
        let feedback = store.currentActionFeedback
        ZStack(alignment: .bottom) {
            if let feedback {
                PocketIonToast(
                    feedback: feedback,
                    isChinese: lang == .zhHans,
                    onAction: {
                        store.invokeCurrentActionFeedbackAction()
                    },
                    onDismiss: {
                        withAnimation(AntigravityMotion.disclosure(reduceMotion: reduceMotion)) {
                            store.dismissActionFeedback(id: feedback.id)
                        }
                    }
                )
                .padding(.horizontal, 16)
                .padding(.bottom, bottomPadding)
                .transition(
                    reduceMotion
                        ? .opacity
                        : .move(edge: .bottom).combined(with: .opacity)
                )
            }
        }
        .animation(
            AntigravityMotion.disclosure(reduceMotion: reduceMotion),
            value: feedback?.id
        )
        .onChange(of: feedback?.id) { _, _ in
            #if canImport(UIKit)
            if let current = store.currentActionFeedback {
                let announcement = current.localizedText(isChinese: lang == .zhHans)
                UIAccessibility.post(notification: .announcement, argument: announcement)
            }
            #endif
        }
    }
}

#if canImport(UIKit)
@MainActor
private var lastActiveKeyboardDismissUptime: TimeInterval = 0

/// Resigns the active first responder and ends editing across windows; shared by shell gestures,
/// `InteractivePopGestureSupport`, and `CascadeChatViewController` with short-circuit deduplication
/// so back-navigation pop transitions never trigger redundant full-window `endEditing(true)` walks.
@MainActor
func dismissActiveKeyboard(in window: UIWindow? = nil) {
    let resignedResponder = UIApplication.shared.sendAction(
        #selector(UIResponder.resignFirstResponder),
        to: nil,
        from: nil,
        for: nil
    )
    let now = ProcessInfo.processInfo.systemUptime
    if resignedResponder {
        lastActiveKeyboardDismissUptime = now
        return
    }
    if (now - lastActiveKeyboardDismissUptime) < 0.15 {
        return
    }
    lastActiveKeyboardDismissUptime = now
    if let window {
        _ = window.endEditing(true)
    } else {
        for scene in UIApplication.shared.connectedScenes {
            guard let windowScene = scene as? UIWindowScene else { continue }
            for sceneWindow in windowScene.windows {
                _ = sceneWindow.endEditing(true)
            }
        }
    }
}

/// One-shot idle keyboard pipeline prewarmer. On iOS, the first `becomeFirstResponder()` in a
/// process synchronously loads keyplane plists, input-assistant SF Symbols, dictation availability,
/// and `UITextEffectsWindow` (~288ms on Simulator). Performing a single zero-frame offscreen
/// `becomeFirstResponder()` + immediate `resignFirstResponder()` inside `performWithoutAnimation`
/// during post-launch idle time primes those caches before the user's first tap without showing
/// any keyboard visually.
@MainActor
private enum KeyboardPipelinePrewarmer {
    static var hasPrewarmed: Bool = false

    static func prewarmIfNeeded() {
        guard !hasPrewarmed else { return }
        guard let keyWindow = activeKeyWindow() else { return }
        guard !hasActiveResponderOrPresentation(in: keyWindow) else { return }
        hasPrewarmed = true

        let probe = UITextField(frame: .zero)
        probe.alpha = 0.0
        probe.isHidden = true
        probe.isAccessibilityElement = false
        probe.accessibilityElementsHidden = true
        probe.autocorrectionType = .default

        UIView.performWithoutAnimation {
            keyWindow.addSubview(probe)
            _ = probe.becomeFirstResponder()
            _ = probe.resignFirstResponder()
            probe.removeFromSuperview()
        }
    }

    private static func activeKeyWindow() -> UIWindow? {
        for scene in UIApplication.shared.connectedScenes {
            guard let windowScene = scene as? UIWindowScene,
                  windowScene.activationState == .foregroundActive else { continue }
            if let key = windowScene.windows.first(where: { $0.isKeyWindow && !$0.isHidden }) {
                return key
            }
        }
        return nil
    }

    private static func hasActiveResponderOrPresentation(in window: UIWindow) -> Bool {
        if window.rootViewController?.presentedViewController != nil {
            return true
        }
        return containsFirstResponder(window)
    }

    private static func containsFirstResponder(_ view: UIView) -> Bool {
        if view.isFirstResponder { return true }
        for subview in view.subviews where containsFirstResponder(subview) {
            return true
        }
        return false
    }
}

/// Native UIKit `UIPanGestureRecognizer` coordinator enabling 1:1 interactive left-to-right
/// swipe-to-open and right-to-left swipe-to-close for the Left Sidebar Drawer (`UE01B`) across
/// all top-level sidebar screens without interfering with vertical scrolling, horizontal code
/// blocks, modal sheets, or pushed `<` back-navigation edge-swipe pops.
@MainActor
private final class SidebarDrawerGestureHandler: NSObject, UIGestureRecognizerDelegate {
    private static let leadingEdgeBandPt: CGFloat = 56.0

    private struct WeakPanRecognizer {
        weak var recognizer: UIPanGestureRecognizer?
    }

    private(set) weak var attachedView: UIView?
    private var dragStartProgress: CGFloat = 0.0
    private var dragStartTranslationX: CGFloat = 0.0
    private var trackedScrollPans: [WeakPanRecognizer] = []

    private lazy var panRecognizer: UIPanGestureRecognizer = {
        let pan = UIPanGestureRecognizer(target: self, action: #selector(handlePan(_:)))
        pan.maximumNumberOfTouches = 1
        pan.cancelsTouchesInView = true
        pan.delegate = self
        return pan
    }()

    var isDrawerOpen: Bool = false
    var canOpenBySwipe: Bool = true
    var currentProgress: (@MainActor () -> CGFloat)?
    var onDragBegan: (@MainActor (CGFloat) -> Void)?
    var onDragChanged: (@MainActor (CGFloat) -> Void)?
    var onDragEnded: (@MainActor (Bool, CGFloat, CGFloat, CGFloat) -> Void)?

    override init() {
        super.init()
    }

    func attach(to containerView: UIView) {
        if attachedView !== containerView {
            if let previousView = panRecognizer.view {
                previousView.removeGestureRecognizer(panRecognizer)
            }
            attachedView = containerView
        }
        if panRecognizer.view !== containerView {
            containerView.addGestureRecognizer(panRecognizer)
        }
    }

    func detach(from containerView: UIView?) {
        guard let containerView, attachedView === containerView else { return }
        if panRecognizer.view === containerView {
            containerView.removeGestureRecognizer(panRecognizer)
        }
        attachedView = nil
        trackedScrollPans.removeAll()
    }

    @objc
    private func handlePan(_ pan: UIPanGestureRecognizer) {
        guard let containerView = attachedView else { return }
        let bounds = containerView.bounds
        guard bounds.width > 0 else { return }

        let drawerWidth = min(PocketIonSpacing.drawerWidthPt, bounds.width * 0.83)
        let isRTL = containerView.effectiveUserInterfaceLayoutDirection == .rightToLeft
        let translation = pan.translation(in: containerView)
        let velocity = pan.velocity(in: containerView)
        let dx = isRTL ? -translation.x : translation.x
        let vx = isRTL ? -velocity.x : velocity.x

        switch pan.state {
        case .began:
            cancelTrackedScrollPans()
            let baseline = currentProgress?() ?? (isDrawerOpen ? 1.0 : 0.0)
            dragStartProgress = min(max(baseline, 0.0), 1.0)
            dragStartTranslationX = dx
            onDragBegan?(dragStartProgress)

        case .changed:
            let progress = CGFloat(
                SidebarDrawerGestureMath.dragProgress(
                    startProgress: Double(dragStartProgress),
                    translationX: Double(dx),
                    startTranslationX: Double(dragStartTranslationX),
                    drawerWidth: Double(drawerWidth)
                )
            )
            onDragChanged?(progress)

        case .ended:
            let progress = CGFloat(
                SidebarDrawerGestureMath.dragProgress(
                    startProgress: Double(dragStartProgress),
                    translationX: Double(dx),
                    startTranslationX: Double(dragStartTranslationX),
                    drawerWidth: Double(drawerWidth)
                )
            )
            let shouldOpen = SidebarDrawerGestureMath.shouldOpenAfterRelease(
                startProgress: Double(dragStartProgress),
                currentProgress: Double(progress),
                totalTranslationX: Double(dx),
                velocityX: Double(vx)
            )
            trackedScrollPans.removeAll()
            onDragEnded?(shouldOpen, vx, drawerWidth, progress)

        case .cancelled, .failed:
            let fallbackProgress = currentProgress?() ?? dragStartProgress
            trackedScrollPans.removeAll()
            onDragEnded?(dragStartProgress >= 0.5, 0.0, drawerWidth, fallbackProgress)

        default:
            break
        }
    }

    func gestureRecognizerShouldBegin(_ gestureRecognizer: UIGestureRecognizer) -> Bool {
        guard gestureRecognizer === panRecognizer,
              let containerView = attachedView else { return false }
        guard !hasActiveModalPresentation(in: containerView) else { return false }

        let bounds = containerView.bounds
        guard bounds.width > 0 else { return false }

        let location = panRecognizer.location(in: containerView)
        let translation = panRecognizer.translation(in: containerView)
        let velocity = panRecognizer.velocity(in: containerView)
        let isRTL = containerView.effectiveUserInterfaceLayoutDirection == .rightToLeft

        let dx = isRTL ? -translation.x : translation.x
        let vx = isRTL ? -velocity.x : velocity.x
        let dy = abs(translation.y)
        let vy = abs(velocity.y)

        // Require predominantly horizontal motion so vertical scrolling never triggers the drawer.
        if vy > max(abs(vx) * 0.85, 35.0) { return false }
        if dy > max(abs(dx) * 0.85, 12.0) { return false }

        let startPoint = CGPoint(x: location.x - translation.x, y: location.y - translation.y)
        let leadingStartX = isRTL ? (bounds.width - startPoint.x) : startPoint.x

        if isDrawerOpen {
            // Drawer is open: allow dragging toward the leading edge to close.
            guard dx < -2.0 || vx < -25.0 else { return false }
            if isEditingTextInput(in: containerView, at: startPoint) {
                return false
            }
            return true
        } else {
            // Drawer is closed: allow dragging from leading toward trailing edge to open.
            guard canOpenBySwipe else { return false }
            guard dx > 2.0 || vx > 25.0 else { return false }

            if leadingStartX <= Self.leadingEdgeBandPt {
                return true
            }

            if touchesInteractiveHorizontalControlOrText(in: containerView, at: startPoint) {
                return false
            }
            if touchesScrollableHorizontalScrollView(in: containerView, at: startPoint, isRTL: isRTL) {
                return false
            }
            return true
        }
    }

    func gestureRecognizer(
        _ gestureRecognizer: UIGestureRecognizer,
        shouldRecognizeSimultaneouslyWith otherGestureRecognizer: UIGestureRecognizer
    ) -> Bool {
        guard gestureRecognizer === panRecognizer,
              let containerView = attachedView,
              let otherPan = otherGestureRecognizer as? UIPanGestureRecognizer,
              let scrollView = otherPan.view as? UIScrollView else {
            return false
        }

        let bounds = containerView.bounds
        let isRTL = containerView.effectiveUserInterfaceLayoutDirection == .rightToLeft
        if !isDrawerOpen && canOpenBySwipe && panRecognizer.numberOfTouches > 0 && bounds.width > 0 {
            let loc = panRecognizer.location(in: containerView)
            let leadingX = isRTL ? (bounds.width - loc.x) : loc.x
            if leadingX <= Self.leadingEdgeBandPt {
                return false
            }
        }

        let canScrollHorizontally = scrollView.contentSize.width > scrollView.bounds.width + 1.0
        if canScrollHorizontally {
            let atLeadingEdge = isRTL
                ? (scrollView.contentOffset.x >= (scrollView.contentSize.width - scrollView.bounds.width + scrollView.adjustedContentInset.right - 1.0))
                : (scrollView.contentOffset.x <= (-scrollView.adjustedContentInset.left + 1.0))
            if !atLeadingEdge {
                return false
            }
        }

        trackedScrollPans.removeAll { $0.recognizer == nil || $0.recognizer === otherPan }
        trackedScrollPans.append(WeakPanRecognizer(recognizer: otherPan))
        return true
    }

    func gestureRecognizer(
        _ gestureRecognizer: UIGestureRecognizer,
        shouldBeRequiredToFailBy otherGestureRecognizer: UIGestureRecognizer
    ) -> Bool {
        guard gestureRecognizer === panRecognizer,
              let containerView = attachedView,
              !hasActiveModalPresentation(in: containerView),
              otherGestureRecognizer is UIPanGestureRecognizer else {
            return false
        }
        guard !isDrawerOpen && canOpenBySwipe && panRecognizer.numberOfTouches > 0 else { return false }

        let bounds = containerView.bounds
        guard bounds.width > 0 else { return false }
        let isRTL = containerView.effectiveUserInterfaceLayoutDirection == .rightToLeft
        let loc = panRecognizer.location(in: containerView)
        let leadingX = isRTL ? (bounds.width - loc.x) : loc.x
        return leadingX <= Self.leadingEdgeBandPt
    }

    private func cancelTrackedScrollPans() {
        for entry in trackedScrollPans {
            guard let scrollPan = entry.recognizer else { continue }
            if scrollPan.state == .began || scrollPan.state == .changed || scrollPan.state == .possible {
                scrollPan.isEnabled = false
                scrollPan.isEnabled = true
            }
        }
        trackedScrollPans.removeAll()
    }

    private func hasActiveModalPresentation(in view: UIView) -> Bool {
        guard let rootVC = view.window?.rootViewController else { return false }
        return hasPresentedViewController(in: rootVC)
    }

    private func hasPresentedViewController(in vc: UIViewController) -> Bool {
        if vc.presentedViewController != nil {
            return true
        }
        for child in vc.children {
            if hasPresentedViewController(in: child) {
                return true
            }
        }
        return false
    }

    private func isEditingTextInput(in containerView: UIView, at point: CGPoint) -> Bool {
        var current = containerView.hitTest(point, with: nil)
        while let view = current, view !== containerView {
            if (view is UITextField || view is UITextView) && view.isFirstResponder {
                return true
            }
            current = view.superview
        }
        return false
    }

    private func touchesInteractiveHorizontalControlOrText(in containerView: UIView, at point: CGPoint) -> Bool {
        var current = containerView.hitTest(point, with: nil)
        while let view = current, view !== containerView {
            if view is UISlider || view is UISwitch || view is UITextField || view is UITextView {
                return true
            }
            if let button = view as? UIButton, button.showsMenuAsPrimaryAction {
                return true
            }
            if view.interactions.contains(where: { $0 is UIContextMenuInteraction }) {
                return true
            }
            current = view.superview
        }
        return false
    }

    private func touchesScrollableHorizontalScrollView(
        in containerView: UIView,
        at point: CGPoint,
        isRTL: Bool
    ) -> Bool {
        var current = containerView.hitTest(point, with: nil)
        while let view = current, view !== containerView {
            if let scrollView = view as? UIScrollView,
               scrollView.isScrollEnabled,
               scrollView.contentSize.width > scrollView.bounds.width + 1.0 {
                let atLeadingEdge = isRTL
                    ? (scrollView.contentOffset.x >= (scrollView.contentSize.width - scrollView.bounds.width + scrollView.adjustedContentInset.right - 1.0))
                    : (scrollView.contentOffset.x <= (-scrollView.adjustedContentInset.left + 1.0))
                if !atLeadingEdge {
                    return true
                }
            }
            current = view.superview
        }
        return false
    }
}

/// Leaf wrapper isolating `store.isSidebarPresented` reads from `pairedShellView`
/// when synchronizing `SidebarDrawerGestureInstaller`.
private struct SidebarDrawerGestureHostView: View {
    let store: AntigravitySessionStore
    let handler: SidebarDrawerGestureHandler
    let isExpandedWorkbench: Bool
    let canOpenBySwipe: Bool
    let currentProgress: @MainActor () -> CGFloat
    let onDragBegan: @MainActor (CGFloat) -> Void
    let onDragChanged: @MainActor (CGFloat) -> Void
    let onDragEnded: @MainActor (Bool, CGFloat, CGFloat, CGFloat) -> Void

    var body: some View {
        SidebarDrawerGestureInstaller(
            handler: handler,
            isDrawerOpen: !isExpandedWorkbench && store.isSidebarPresented,
            canOpenBySwipe: !isExpandedWorkbench && canOpenBySwipe,
            currentProgress: currentProgress,
            onDragBegan: onDragBegan,
            onDragChanged: onDragChanged,
            onDragEnded: onDragEnded
        )
        .frame(width: 0, height: 0)
    }
}

private struct SidebarDrawerGestureInstaller: UIViewControllerRepresentable {
    let handler: SidebarDrawerGestureHandler
    let isDrawerOpen: Bool
    let canOpenBySwipe: Bool
    let currentProgress: @MainActor () -> CGFloat
    let onDragBegan: @MainActor (CGFloat) -> Void
    let onDragChanged: @MainActor (CGFloat) -> Void
    let onDragEnded: @MainActor (Bool, CGFloat, CGFloat, CGFloat) -> Void

    func makeUIViewController(context: Context) -> SidebarDrawerGestureAnchorViewController {
        syncHandler()
        return SidebarDrawerGestureAnchorViewController(handler: handler)
    }

    func updateUIViewController(_ uiViewController: SidebarDrawerGestureAnchorViewController, context: Context) {
        syncHandler()
        uiViewController.handler = handler
        uiViewController.configureContainerView()
    }

    static func dismantleUIViewController(_ uiViewController: SidebarDrawerGestureAnchorViewController, coordinator: ()) {
        uiViewController.detachHandler()
    }

    private func syncHandler() {
        handler.isDrawerOpen = isDrawerOpen
        handler.canOpenBySwipe = canOpenBySwipe
        handler.currentProgress = currentProgress
        handler.onDragBegan = onDragBegan
        handler.onDragChanged = onDragChanged
        handler.onDragEnded = onDragEnded
    }
}

@MainActor
private final class SidebarDrawerGestureAnchorViewController: UIViewController {
    var handler: SidebarDrawerGestureHandler
    private weak var lastAttachedView: UIView?

    init(handler: SidebarDrawerGestureHandler) {
        self.handler = handler
        super.init(nibName: nil, bundle: nil)
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) {
        fatalError("init(coder:) has not been implemented")
    }

    override func loadView() {
        let anchorView = UIView(frame: .zero)
        anchorView.backgroundColor = .clear
        anchorView.isUserInteractionEnabled = false
        anchorView.isAccessibilityElement = false
        anchorView.accessibilityElementsHidden = true
        self.view = anchorView
    }

    override func didMove(toParent parent: UIViewController?) {
        super.didMove(toParent: parent)
        configureContainerView()
    }

    override func viewWillAppear(_ animated: Bool) {
        super.viewWillAppear(animated)
        configureContainerView()
    }

    override func viewDidAppear(_ animated: Bool) {
        super.viewDidAppear(animated)
        configureContainerView()
        Task { @MainActor [weak self] in
            self?.configureContainerView()
        }
    }

    override func viewDidLayoutSubviews() {
        super.viewDidLayoutSubviews()
        configureContainerView()
    }

    func configureContainerView() {
        guard let containerView = resolveContainerView() else { return }
        if lastAttachedView === containerView && handler.attachedView === containerView {
            return
        }
        lastAttachedView = containerView
        handler.attach(to: containerView)
    }

    func detachHandler() {
        handler.detach(from: lastAttachedView)
        lastAttachedView = nil
    }

    private func resolveContainerView() -> UIView? {
        if let parentView = self.parent?.view {
            return parentView
        }
        if let rootView = self.view.window?.rootViewController?.view {
            return rootView
        }
        var current = self.view.superview
        var topMost: UIView?
        while let view = current {
            if view is UIWindow { break }
            topMost = view
            current = view.superview
        }
        return topMost
    }
}
#endif

