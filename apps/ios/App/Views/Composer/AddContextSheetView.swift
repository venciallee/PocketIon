import SwiftUI
import AntigravityData

/// State `UE08_ADD_CONTEXT`: Unified Add Context popover & adaptive sheet aligned with Antigravity Web.
///
/// - **ESDD Verification / Showcase mode** (`store.isVerificationMode == true`):
///   - `startExpanded == false` renders the canonical anchored popover (`docs/ue/ios/ios-add-context.png`).
///   - `startExpanded == true` renders the multi-select verification fixture picker.
/// - **Live mode** (`store.isVerificationMode == false`):
///   - Clean categorized native sheet offering:
///     - Device media uploads (`Photos` + `Device Files` ≤ 8 MB)
///     - Remote Control workspace `Files` & `Folder` drill-down backed by live `SearchWorkspaceFiles` RPC
///       + `ws.indexedFiles` (hidden on Cloud sessions)
///     - `Mentions` (`@`) & `Actions` (`/`) that directly trigger the composer's live floating popups
///     - `Browser` quick workflow pill (`/browser`)
///     - `Drive` (only shown on Remote Control sessions when the official Google Drive plugin is enabled
///       on the host, inserting `@drive:`; hidden when unconfigured and on Cloud sessions).
public struct AddContextSheetView: View {
    public enum CategoryTile: String, CaseIterable, Identifiable, Sendable {
        case files = "Files"
        case folder = "Folder"
        case mentions = "Mentions"
        case actions = "Actions"
        case skills = "Skills"

        public var id: String { rawValue }

        public var iconName: String {
            switch self {
            case .files: return "doc"
            case .folder: return "folder"
            case .mentions: return "at"
            case .actions: return "bolt"
            case .skills: return "cube"
            }
        }

        public func localizedTitle(for lang: AppLanguage) -> String {
            switch self {
            case .files: return lang.t("Files", "文件")
            case .folder: return lang.t("Folder", "文件夹")
            case .mentions: return lang.t("Mentions", "引用")
            case .actions: return lang.t("Actions", "快捷指令")
            case .skills: return lang.t("Skills", "技能")
            }
        }

        public var testId: String {
            switch self {
            case .files: return "tile-files"
            case .folder: return "tile-folder"
            case .mentions: return "tile-mentions"
            case .actions: return "tile-actions"
            case .skills: return "tile-skills"
            }
        }
    }

    private enum LiveWorkspaceDrilldown: String, Equatable {
        case files
        case folder

        var candidateCategory: ContextCategory {
            switch self {
            case .files: return .files
            case .folder: return .folder
            }
        }

        func localizedTitle(for lang: AppLanguage) -> String {
            switch self {
            case .files: return lang.t("Workspace Files", "工作区文件")
            case .folder: return lang.t("Workspace Folders", "工作区文件夹")
            }
        }

        func searchPlaceholder(for lang: AppLanguage) -> String {
            switch self {
            case .files: return lang.t("Search host files...", "搜索主机文件...")
            case .folder: return lang.t("Search host folders...", "搜索主机文件夹...")
            }
        }
    }

    private struct ContextRowSpec: Identifiable {
        let id: String
        let section: String
        let category: CategoryTile
        let iconName: String
        let title: String
        let subtitle: String
        let isMonospacedTitle: Bool
        let usesPlusAffordance: Bool
        let testId: String
    }

    @Bindable public var store: AntigravitySessionStore
    public var isCloudSession: Bool
    public var isNewConversationContext: Bool?
    public var workspaceUri: String
    public var instanceUuidOverride: String?
    public var onAddLabels: (([String]) -> Void)?
    public var onAttachChips: (([ComposerAttachmentChip]) -> Void)?
    public var onPickPhotos: (() -> Void)?
    public var onPickDeviceFile: (() -> Void)?
    public var onTriggerMentions: ((String) -> Void)?
    public var onTriggerActions: (() -> Void)?
    public var onActivateBrowserWorkflow: (() -> Void)?
    public var onOpenDriveSetup: (() -> Void)?
    public var onOpenModel: (() -> Void)?
    public var onOpenPermissions: (() -> Void)?
    public var onDismiss: (() -> Void)?

    private struct WorkspaceBreadcrumb: Identifiable, Equatable {
        let id: String
        let label: String
        let targetPath: String
        let clearsRoot: Bool
    }

    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.antigravityDesignProfile) private var designProfile
    @State private var searchQuery: String = ""
    @State private var activeCategoryFilter: CategoryTile? = nil
    @State private var selectedItemIds: Set<String>
    @State private var isExpandedToPicker: Bool
    @State private var liveWorkspaceDrilldown: LiveWorkspaceDrilldown? = nil
    @State private var liveSearchResult: WorkspaceFileSearchResult = .empty
    /// The search that ended last. Only its result says that nothing is there.
    @State private var endedSearchKey: String? = nil
    @State private var searchRetryNonce: Int = 0
    /// The card whose Retry runs, and why it is there: the first files of the new search come without a reason.
    @State private var retriedContent: PageContent? = nil
    @State private var retriedFailure: SheetListFailure? = nil
    /// The grey rows have the room: files that came in the meantime wait with them.
    @State private var isShowingBars: Bool = false
    @State private var consumedRetryNonce: Int = 0
    @State private var activeBrowseRootUri: String = ""
    @State private var currentBrowsePath: String = ""
    @State private var isUsingDirectoryBrowse: Bool = false
    @State private var directoryEntries: [WorkspaceFileSearchItem] = []
    @State private var liveSelectedIds: Set<String> = []
    @State private var liveSelectedCandidatesById: [String: ContextCandidateItem] = [:]
    @State private var menuContentHeight: CGFloat = 0

    public var showHomeBackdrop: Bool
    public var isPresentedAsNativeSheet: Bool

    private var lang: AppLanguage { store.appearancePreferences.language }

    private var isGoogleDriveEnabled: Bool {
        MentionAutocompleteEngine.hasGoogleDrivePluginEnabled(in: store.customizations.plugins)
    }

    private var hostDisplayName: String {
        let raw = store.activeHost.hostname.trimmingCharacters(in: .whitespacesAndNewlines)
        return raw.isEmpty ? lang.t("Desktop", "桌面设备") : raw
    }

    /// The computer is online unless we know better; a missing one gets the amber dot, like in the top bar.
    private var hostSlot: PocketIonAccentSlot {
        store.isLocalHostOnline(
            instanceId: instanceUuidOverride ?? store.activeHost.instanceId,
            hostname: store.activeHost.hostname
        ) ? .emerald : .amber
    }

    /// The menu is as tall as what it offers; browsing files needs the room.
    private var sheetPresentation: PocketIonFittedSheetPresentation {
        let needsRoom = store.isVerificationMode || liveWorkspaceDrilldown != nil
        let menuHeight = menuContentHeight > 0 ? menuContentHeight : estimatedMenuHeight
        return PocketIonFittedSheetPresentation(
            contentHeight: Self.menuHeaderHeight + menuHeight,
            expandedDetents: needsRoom ? [.fraction(0.80), .large] : nil
        )
    }

    private static let menuHeaderHeight = PocketIonSpacing.s14 + PocketIonMetrics.GlassControl.iconButtonSize

    /// Used for the first frame only, before the menu has been measured.
    private var estimatedMenuHeight: CGFloat {
        let hasTiles = onPickPhotos != nil || onPickDeviceFile != nil
        let toolRows: CGFloat = isCloudSession ? 3 : (isGoogleDriveEnabled ? 6 : 5)
        let sectionTitle: CGFloat = 26
        return PocketIonSpacing.s16
            + (hasTiles ? 52 + PocketIonSpacing.sectionGap : 0)
            + (isCloudSession ? 0 : sectionTitle)
            + toolRows * (PocketIonSpacing.listRowHeightSubtitle + 1)
            + PocketIonSpacing.sectionGap + sectionTitle + PocketIonSpacing.streamCardMinHeight
            + PocketIonSpacing.s20
    }

    private func localizedSectionTitle(_ section: String) -> String {
        switch section {
        case "FILES & FOLDERS": return lang.t("FILES & FOLDERS", "文件与文件夹")
        case "MENTIONS": return lang.t("MENTIONS", "引用")
        case "ACTIONS & SKILLS": return lang.t("ACTIONS & SKILLS", "指令与技能")
        default: return section
        }
    }

    private let verificationRows: [ContextRowSpec] = [
        ContextRowSpec(
            id: "ratelimit.go",
            section: "FILES & FOLDERS",
            category: .files,
            iconName: "doc",
            title: "ratelimit.go",
            subtitle: "internal/middleware · changed this turn",
            isMonospacedTitle: true,
            usesPlusAffordance: false,
            testId: "ctx-row-ratelimit"
        ),
        ContextRowSpec(
            id: "load/",
            section: "FILES & FOLDERS",
            category: .folder,
            iconName: "folder",
            title: "load/",
            subtitle: "Folder · 3 files",
            isMonospacedTitle: true,
            usesPlusAffordance: false,
            testId: "ctx-row-load-folder"
        ),
        ContextRowSpec(
            id: "idempotency-payouts",
            section: "MENTIONS",
            category: .mentions,
            iconName: "bubble.left",
            title: "Idempotency keys for payouts",
            subtitle: "Conversation · ledger-svc",
            isMonospacedTitle: false,
            usesPlusAffordance: false,
            testId: "ctx-row-idempotency"
        ),
        ContextRowSpec(
            id: "terminal-last-test",
            section: "MENTIONS",
            category: .mentions,
            iconName: "terminal",
            title: "Terminal · last test run",
            subtitle: "Output · 214 lines",
            isMonospacedTitle: false,
            usesPlusAffordance: false,
            testId: "ctx-row-terminal"
        ),
        ContextRowSpec(
            id: "/plan",
            section: "ACTIONS & SKILLS",
            category: .actions,
            iconName: "slash.circle",
            title: "/plan",
            subtitle: "Action · explore first, then draft a reviewable plan",
            isMonospacedTitle: true,
            usesPlusAffordance: true,
            testId: "ctx-row-plan"
        ),
        ContextRowSpec(
            id: "go-testing",
            section: "ACTIONS & SKILLS",
            category: .skills,
            iconName: "cube",
            title: "go-testing",
            subtitle: "Skill · table-driven tests, -race, golden files",
            isMonospacedTitle: false,
            usesPlusAffordance: false,
            testId: "ctx-row-go-testing"
        )
    ]

    public init(
        store: AntigravitySessionStore,
        startExpanded: Bool = false,
        showHomeBackdrop: Bool = true,
        isPresentedAsNativeSheet: Bool = false,
        isCloudSession: Bool = false,
        isNewConversationContext: Bool? = nil,
        workspaceUri: String = "",
        instanceUuidOverride: String? = nil,
        onAddLabels: (([String]) -> Void)? = nil,
        onAttachChips: (([ComposerAttachmentChip]) -> Void)? = nil,
        onPickPhotos: (() -> Void)? = nil,
        onPickDeviceFile: (() -> Void)? = nil,
        onTriggerMentions: ((String) -> Void)? = nil,
        onTriggerActions: (() -> Void)? = nil,
        onActivateBrowserWorkflow: (() -> Void)? = nil,
        onOpenDriveSetup: (() -> Void)? = nil,
        onOpenModel: (() -> Void)? = nil,
        onOpenPermissions: (() -> Void)? = nil,
        onDismiss: (() -> Void)? = nil
    ) {
        self.store = store
        self.showHomeBackdrop = showHomeBackdrop
        self.isPresentedAsNativeSheet = isPresentedAsNativeSheet
        self.isCloudSession = isCloudSession
        self.isNewConversationContext = isNewConversationContext
        self.workspaceUri = workspaceUri
        self.instanceUuidOverride = instanceUuidOverride
        self.onAddLabels = onAddLabels
        self.onAttachChips = onAttachChips
        self.onPickPhotos = onPickPhotos
        self.onPickDeviceFile = onPickDeviceFile
        self.onTriggerMentions = onTriggerMentions
        self.onTriggerActions = onTriggerActions
        self.onActivateBrowserWorkflow = onActivateBrowserWorkflow
        self.onOpenDriveSetup = onOpenDriveSetup
        self.onOpenModel = onOpenModel
        self.onOpenPermissions = onOpenPermissions
        self.onDismiss = onDismiss
        self._isExpandedToPicker = State(initialValue: startExpanded)
        if store.isVerificationMode {
            self._selectedItemIds = State(initialValue: ["ratelimit.go", "idempotency-payouts", "go-testing"])
        } else {
            self._selectedItemIds = State(initialValue: [])
        }
    }

    private func filteredVerificationRows(in section: String) -> [ContextRowSpec] {
        let q = searchQuery.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        return verificationRows.filter { row in
            guard row.section == section else { return false }
            if let cat = activeCategoryFilter, row.category != cat {
                return false
            }
            guard !q.isEmpty else { return true }
            return row.title.lowercased().contains(q) || row.subtitle.lowercased().contains(q)
        }
    }

    private var effectiveBrowseRootUri: String {
        if !activeBrowseRootUri.isEmpty {
            return activeBrowseRootUri
        }
        return store.resolveWorkspaceBrowseRootUri(
            workspaceUri: workspaceUri,
            instanceUuidOverride: instanceUuidOverride
        ) ?? ""
    }

    private var normalizedBrowseRootPath: String {
        guard !effectiveBrowseRootUri.isEmpty else { return "" }
        var p = RemoteFolderPathUtils.fileUriToPath(effectiveBrowseRootUri)
        while p.count > 1 && p.hasSuffix("/") { p.removeLast() }
        return p
    }

    private var isSearchQueryEmpty: Bool {
        searchQuery.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
    }

    private var canNavigateUpDirectory: Bool {
        guard isSearchQueryEmpty, isUsingDirectoryBrowse else { return false }
        if !activeBrowseRootUri.isEmpty {
            return true
        }
        guard !currentBrowsePath.isEmpty else { return false }
        return currentBrowsePath != normalizedBrowseRootPath
    }

    private var workspaceBreadcrumbs: [WorkspaceBreadcrumb] {
        guard isSearchQueryEmpty, isUsingDirectoryBrowse, canNavigateUpDirectory else { return [] }
        var crumbs: [WorkspaceBreadcrumb] = []
        let rootPath = normalizedBrowseRootPath
        if !activeBrowseRootUri.isEmpty {
            crumbs.append(
                WorkspaceBreadcrumb(
                    id: "root-workspaces",
                    label: lang.t("Workspaces", "工作区"),
                    targetPath: "",
                    clearsRoot: true
                )
            )
        }
        if !rootPath.isEmpty {
            let rootName = RemoteFolderPathUtils.basename(of: rootPath)
            crumbs.append(
                WorkspaceBreadcrumb(
                    id: "root:\(rootPath)",
                    label: rootName.isEmpty ? "/" : rootName,
                    targetPath: activeBrowseRootUri.isEmpty ? "" : rootPath,
                    clearsRoot: false
                )
            )
            let prefix = rootPath == "/" ? "/" : "\(rootPath)/"
            if currentBrowsePath.hasPrefix(prefix) {
                let relative = String(currentBrowsePath.dropFirst(prefix.count))
                let segments = relative.split(separator: "/").map(String.init)
                var running = rootPath == "/" ? "" : rootPath
                for segment in segments {
                    running = "\(running)/\(segment)"
                    crumbs.append(
                        WorkspaceBreadcrumb(
                            id: "dir:\(running)",
                            label: segment,
                            targetPath: running,
                            clearsRoot: false
                        )
                    )
                }
            }
        }
        return crumbs
    }

    private var liveWorkspaceCandidates: [ContextCandidateItem] {
        guard let drilldown = liveWorkspaceDrilldown else { return [] }
        return store.filteredMentionCandidates(
            for: searchQuery,
            isCloudSession: false,
            workspaceUri: effectiveBrowseRootUri.isEmpty ? workspaceUri : effectiveBrowseRootUri,
            hostSearchFiles: liveSearchResult.files,
            maxPerSection: 50
        ).filter { $0.category == drilldown.candidateCategory }
    }

    private func directoryCandidate(from item: WorkspaceFileSearchItem) -> ContextCandidateItem {
        let normPath = item.path.trimmingCharacters(in: .whitespacesAndNewlines)
        let category: ContextCategory = item.isDirectory ? .folder : .files
        let fallbackTitle = normPath.split(separator: "/").last.map(String.init) ?? normPath
        let title = item.displayName.isEmpty ? fallbackTitle : item.displayName
        let dirPart = (normPath as NSString).deletingLastPathComponent
        let dirSubtitle = dirPart.isEmpty ? normPath : dirPart
        let resolvedWs = effectiveBrowseRootUri.isEmpty ? workspaceUri : effectiveBrowseRootUri
        let resolvedUri: String = {
            if !item.uri.isEmpty { return item.uri }
            if normPath.hasPrefix("/") { return "file://\(normPath)" }
            if !resolvedWs.isEmpty && !resolvedWs.hasPrefix("cloud://") {
                let base = resolvedWs
                    .replacingOccurrences(of: "file://", with: "")
                    .trimmingCharacters(in: CharacterSet(charactersIn: "/"))
                return "file:///\(base)/\(normPath)"
            }
            return "antigravity://file/\(normPath)"
        }()
        return ContextCandidateItem(
            id: "file:\(normPath)",
            category: category,
            title: title,
            subtitle: item.isRecent ? "Recently opened · \(dirSubtitle)" : dirSubtitle,
            chipLabel: "@\(title)",
            targetUri: resolvedUri,
            isRecent: item.isRecent
        )
    }

    private func currentBrowsedFolderCandidate() -> ContextCandidateItem? {
        guard !currentBrowsePath.isEmpty else { return nil }
        let rootPath = normalizedBrowseRootPath
        let prefix = rootPath == "/" ? "/" : "\(rootPath)/"
        let relBase: String = (!rootPath.isEmpty && currentBrowsePath.hasPrefix(prefix))
            ? String(currentBrowsePath.dropFirst(prefix.count))
            : RemoteFolderPathUtils.basename(of: currentBrowsePath)
        guard !relBase.isEmpty else { return nil }
        let name = RemoteFolderPathUtils.basename(of: currentBrowsePath)
        let item = WorkspaceFileSearchItem(
            path: "\(relBase)/",
            displayName: "\(name)/",
            uri: RemoteFolderPathUtils.pathToFileUri(currentBrowsePath),
            isDirectory: true,
            isRecent: false
        )
        return directoryCandidate(from: item)
    }

    private func resetWorkspaceBrowseState() {
        activeBrowseRootUri = ""
        currentBrowsePath = ""
        isUsingDirectoryBrowse = false
        directoryEntries = []
        liveSearchResult = .empty
    }

    private func showDirectoryListing(_ listing: WorkspaceFileSearchResult) {
        isUsingDirectoryBrowse = true
        directoryEntries = listing.files
        liveSearchResult = listing
    }

    private func navigateIntoDirectory(_ item: WorkspaceFileSearchItem) {
        var nextPath = RemoteFolderPathUtils.fileUriToPath(item.uri)
        while nextPath.count > 1 && nextPath.hasSuffix("/") { nextPath.removeLast() }
        guard !nextPath.isEmpty else { return }
        AntigravityHaptics.selection()
        withAnimation(AntigravityMotion.sheetSubpage(reduceMotion: reduceMotion)) {
            if effectiveBrowseRootUri.isEmpty {
                activeBrowseRootUri = item.uri
            }
            currentBrowsePath = nextPath
            directoryEntries = []
            liveSearchResult = .empty
        }
    }

    private func navigateUpDirectory() {
        let rootPath = normalizedBrowseRootPath
        withAnimation(AntigravityMotion.sheetSubpage(reduceMotion: reduceMotion)) {
            directoryEntries = []
            liveSearchResult = .empty
            if currentBrowsePath.isEmpty || currentBrowsePath == rootPath {
                activeBrowseRootUri = ""
                currentBrowsePath = ""
                return
            }
            let parent = RemoteFolderPathUtils.parentPath(of: currentBrowsePath) ?? ""
            if parent.isEmpty || parent == rootPath || (!rootPath.isEmpty && !parent.hasPrefix(rootPath)) {
                currentBrowsePath = activeBrowseRootUri.isEmpty ? "" : rootPath
            } else {
                currentBrowsePath = parent
            }
        }
    }

    private var liveWorkspaceSearchTaskKey: String {
        guard let drilldown = liveWorkspaceDrilldown else { return "idle" }
        return "\(drilldown.rawValue)|\(workspaceUri)|\(activeBrowseRootUri)|\(currentBrowsePath)|\(instanceUuidOverride ?? "")|\(searchQuery)|\(searchRetryNonce)|\(isComputerOffline)"
    }

    private var isComputerOffline: Bool {
        store.hasPairedBackend
            && !store.isConnectingNow
            && !store.isLocalHostOnline(
                instanceId: instanceUuidOverride ?? store.activeHost.instanceId,
                hostname: store.activeHost.hostname
            )
    }

    private func workspacePageContent(hasItems: Bool) -> PageContent {
        PageContent.of(
            hasContent: hasItems,
            answered: endedSearchKey == liveWorkspaceSearchTaskKey && !isComputerOffline,
            isSearching: !isSearchQueryEmpty,
            offline: isComputerOffline,
            failure: liveSearchResult.failure
        ).orStays(retriedContent)
    }

    private func searchWorkspaceAgain(_ content: PageContent) {
        retriedContent = content == .bars ? nil : content
        retriedFailure = liveSearchResult.failure
        Task {
            store.askAgainNow(instanceId: instanceUuidOverride)
            if isComputerOffline { await store.reconnectNow(userInitiated: true) }
            searchRetryNonce += 1
        }
    }

    public var body: some View {
        if isPresentedAsNativeSheet {
            modeBody.pageNow().modifier(sheetPresentation)
        } else {
            modeBody.pageNow()
        }
    }

    @ViewBuilder
    private var modeBody: some View {
        if store.isVerificationMode {
            if !isExpandedToPicker {
                anchoredAddContextPopover
            } else {
                verificationMultiSelectPickerBody
            }
        } else {
            liveAdaptiveSheetBody
        }
    }

    // MARK: - Live Mode: PocketIon v2 Floating Liquid Glass Sheet (UE `v2-ios-sheet-context`)

    private var liveAdaptiveSheetBody: some View {
        VStack(spacing: 0) {
            if !isPresentedAsNativeSheet {
                Spacer(minLength: PocketIonSpacing.s16)
            }

            VStack(spacing: 0) {
                if !isPresentedAsNativeSheet {
                    Capsule()
                        .fill(AntigravityTheme.sheetHandle)
                        .frame(width: 36, height: 5)
                        .padding(.top, PocketIonSpacing.s8)
                        .padding(.bottom, PocketIonSpacing.s4)
                }

                // 3-Column Header Bar (Back on workspace drilldown + Centered Title + 44pt Close)
                PocketIonSheetHeaderBar(
                    title: liveWorkspaceDrilldown?.localizedTitle(for: lang)
                        ?? lang.t("Add Context", "添加上下文"),
                    horizontalPadding: PocketIonSpacing.s16,
                    leading: {
                        if liveWorkspaceDrilldown != nil {
                            PocketIonSheetNestedIconButton(
                                systemImage: "chevron.left",
                                diameter: PocketIonMetrics.GlassControl.iconButtonSize,
                                iconSize: 15,
                                iconWeight: .semibold,
                                iconTint: AntigravityTheme.inkReading,
                                accessibilityLabel: canNavigateUpDirectory
                                    ? lang.t("Parent folder", "上一级目录")
                                    : lang.t("Back", "返回"),
                                accessibilityIdentifier: "btn-add-context-back"
                            ) {
                                if canNavigateUpDirectory {
                                    AntigravityHaptics.selection()
                                    navigateUpDirectory()
                                } else {
                                    withAnimation(AntigravityMotion.sheetSubpage(reduceMotion: reduceMotion)) {
                                        liveWorkspaceDrilldown = nil
                                        searchQuery = ""
                                        resetWorkspaceBrowseState()
                                    }
                                }
                            }
                        }
                    },
                    trailing: {
                        PocketIonSheetNestedIconButton(
                            systemImage: "xmark",
                            diameter: PocketIonMetrics.GlassControl.iconButtonSize,
                            iconSize: 15,
                            iconWeight: .bold,
                            iconTint: AntigravityTheme.inkReading,
                            accessibilityLabel: lang.t("Close", "关闭"),
                            accessibilityIdentifier: PocketIonAccessibilityID.AddContext.close
                        ) {
                            dismissSheet()
                        }
                    }
                )
                .padding(.top, isPresentedAsNativeSheet ? PocketIonSpacing.s14 : PocketIonSpacing.s4)

                if let drilldown = liveWorkspaceDrilldown {
                    liveWorkspacePickerContent(for: drilldown)
                        .padding(.top, PocketIonSpacing.s8)
                } else {
                    liveMenuRootContent
                }
            }
            .background(isPresentedAsNativeSheet ? Color.clear : AntigravityTheme.surfaceFloatingSheet)
            .clipShape(
                RoundedRectangle(
                    cornerRadius: isPresentedAsNativeSheet ? 0 : PocketIonRadii.sheet,
                    style: .continuous
                )
            )
            // The menu runs to the bottom of the sheet: its own margin clears the home indicator.
            .ignoresSafeArea(
                .container,
                edges: isPresentedAsNativeSheet && liveWorkspaceDrilldown == nil ? .bottom : []
            )
        }
        .antigravityLiquidGlassSheetSurface(isNativeSheet: isPresentedAsNativeSheet)
        .background(isPresentedAsNativeSheet ? Color.clear : AntigravityTheme.canvasObsidian)
        .task(id: "prewarm|\(isCloudSession)|\(effectiveBrowseRootUri)|\(instanceUuidOverride ?? "")") {
            guard !store.isVerificationMode,
                  !isCloudSession,
                  store.isLiveBackendConnected,
                  liveWorkspaceDrilldown == nil else {
                return
            }
            let resolvedRoot = effectiveBrowseRootUri
            guard !resolvedRoot.isEmpty else { return }
            _ = await store.browseWorkspaceDirectoryForMention(
                directoryPath: "",
                workspaceRootUri: resolvedRoot,
                isCloudSession: false,
                instanceUuidOverride: instanceUuidOverride,
                forceRefresh: false
            )
            guard !Task.isCancelled else { return }
            await store.prewarmComposerContext(
                workspaceUri: workspaceUri,
                isCloudSession: false,
                instanceUuidOverride: instanceUuidOverride
            )
        }
        .task(id: liveWorkspaceSearchTaskKey) {
            guard liveWorkspaceDrilldown != nil, !isCloudSession else { return }
            let key = liveWorkspaceSearchTaskKey
            defer {
                if !Task.isCancelled {
                    endedSearchKey = key
                    if searchRetryNonce == consumedRetryNonce {
                        retriedContent = nil
                        retriedFailure = nil
                    }
                }
            }
            let trimmedQuery = searchQuery.trimmingCharacters(in: .whitespacesAndNewlines)
            let forceRefresh = searchRetryNonce != consumedRetryNonce
            consumedRetryNonce = searchRetryNonce
            let resolvedRoot = effectiveBrowseRootUri

            if trimmedQuery.isEmpty {
                let browseRes = await store.browseWorkspaceDirectoryForMention(
                    directoryPath: currentBrowsePath,
                    workspaceRootUri: resolvedRoot.isEmpty ? nil : resolvedRoot,
                    isCloudSession: false,
                    instanceUuidOverride: instanceUuidOverride,
                    forceRefresh: forceRefresh,
                    onCachedResult: showDirectoryListing
                )
                guard !Task.isCancelled else { return }
                if let browseRes {
                    showDirectoryListing(browseRes)
                    return
                }
                // Host does not support ReadDir (or no local workspace root yet): fall back to flat SearchFiles
                isUsingDirectoryBrowse = false
                directoryEntries = []
                let fallbackRes = await store.searchWorkspaceFilesForMention(
                    query: "",
                    workspaceUri: resolvedRoot.isEmpty ? workspaceUri : resolvedRoot,
                    isCloudSession: false,
                    instanceUuidOverride: instanceUuidOverride,
                    limit: 50,
                    onPartialResult: { liveSearchResult = $0 }
                )
                guard !Task.isCancelled else { return }
                liveSearchResult = fallbackRes
                return
            }

            let result = await store.searchWorkspaceFilesForMention(
                query: searchQuery,
                workspaceUri: resolvedRoot.isEmpty ? workspaceUri : resolvedRoot,
                isCloudSession: false,
                instanceUuidOverride: instanceUuidOverride,
                limit: 50,
                previousFiles: liveSearchResult.files,
                typingDebounceMs: 180,
                onPartialResult: { liveSearchResult = $0 }
            )
            guard !Task.isCancelled else { return }
            liveSearchResult = result
        }
    }

    private var liveMenuRootContent: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: PocketIonSpacing.sectionGap) {
                // 1. Mobile-Native Device Media & File Uploads (available in both Cloud & Remote Control)
                if onPickPhotos != nil || onPickDeviceFile != nil {
                    HStack(spacing: PocketIonSpacing.s10) {
                        if let onPickPhotos {
                            PocketIonSheetActionTile(
                                systemImage: "photo.fill",
                                slot: .coral,
                                title: lang.t("Photos", "相册"),
                                accessibilityIdentifier: PocketIonAccessibilityID.AddContext.pickPhotos,
                                action: onPickPhotos
                            )
                            .accessibilityLabel(lang.t("Choose images from Photos", "从相册选择图片"))
                        }

                        if let onPickDeviceFile {
                            PocketIonSheetActionTile(
                                systemImage: "paperclip",
                                slot: .cyan,
                                title: lang.t("Device Files", "本地文件"),
                                accessibilityIdentifier: PocketIonAccessibilityID.AddContext.attachDeviceFile,
                                action: onPickDeviceFile
                            )
                            .accessibilityLabel(lang.t("Attach file or media from device", "从设备附加文档或媒体"))
                        }
                    }
                }

                // 2. Workspace & tools
                VStack(alignment: .leading, spacing: PocketIonSpacing.s8) {
                    if !isCloudSession {
                        PocketIonSectionEyebrow(lang.t("Workspace & tools", "工作区与工具")) {
                            PocketIonHostLabel(hostDisplayName, slot: hostSlot)
                        }
                    }

                    let isBrowserAttached =
                        store.composerWorkflowCommand?.trimmingCharacters(in: .whitespacesAndNewlines) == "/browser"

                    PocketIonSheetNestedCard(cornerRadius: PocketIonRadii.groupInSheet) {
                        if !isCloudSession {
                            liveMenuActionRow(
                                icon: "doc.text.fill",
                                slot: .violet,
                                title: lang.t("Files", "文件"),
                                subtitle: lang.t("Browse workspace files", "浏览工作区文件"),
                                testId: PocketIonAccessibilityID.AddContext.files
                            ) {
                                AntigravityHaptics.selection()
                                withAnimation(AntigravityMotion.sheetSubpage(reduceMotion: reduceMotion)) {
                                    searchQuery = ""
                                    resetWorkspaceBrowseState()
                                    liveWorkspaceDrilldown = .files
                                }
                            }

                            PocketIonInsetDivider()

                            liveMenuActionRow(
                                icon: "folder.fill",
                                slot: .neutral,
                                title: lang.t("Folder", "文件夹"),
                                subtitle: lang.t("Attach a workspace directory", "附加工作区目录"),
                                testId: PocketIonAccessibilityID.AddContext.folder
                            ) {
                                AntigravityHaptics.selection()
                                withAnimation(AntigravityMotion.sheetSubpage(reduceMotion: reduceMotion)) {
                                    searchQuery = ""
                                    resetWorkspaceBrowseState()
                                    liveWorkspaceDrilldown = .folder
                                }
                            }

                            PocketIonInsetDivider()
                        }

                        liveMenuActionRow(
                            icon: "at",
                            slot: .ionBlue,
                            title: lang.t("Mentions", "引用"),
                            subtitle: isCloudSession
                                ? lang.t("Rules & past conversations", "规则与历史对话")
                                : lang.t("Rules, conversations & plugins", "规则、历史对话与插件"),
                            testId: PocketIonAccessibilityID.AddContext.mentions
                        ) {
                            AntigravityHaptics.selection()
                            if let onTriggerMentions {
                                onTriggerMentions("@")
                            } else {
                                store.composerDraftText = MentionAutocompleteEngine.appendMentionTrigger(
                                    toDraft: store.composerDraftText,
                                    token: "@"
                                )
                                dismissSheet()
                            }
                        }

                        PocketIonInsetDivider()

                        liveMenuActionRow(
                            icon: "slash.circle.fill",
                            slot: .cyan,
                            title: lang.t("Actions", "快捷指令"),
                            subtitle: isCloudSession
                                ? lang.t("Commands & built-in skills", "指令与内置技能")
                                : lang.t("Commands, skills & workflows", "指令、技能与工作流"),
                            testId: PocketIonAccessibilityID.AddContext.actions
                        ) {
                            AntigravityHaptics.selection()
                            if let onTriggerActions {
                                onTriggerActions()
                            } else {
                                store.isSlashPopupDismissedManually = false
                                if let prepared = MentionAutocompleteEngine.prepareSlashTriggerDraft(forDraft: store.composerDraftText) {
                                    store.composerDraftText = prepared
                                }
                                dismissSheet()
                            }
                        }

                        PocketIonInsetDivider()

                        liveMenuActionRow(
                            icon: "globe",
                            slot: .emerald,
                            title: lang.t("Browser", "浏览器"),
                            subtitle: lang.t("Adds /browser to your message", "在消息中添加 /browser"),
                            opensPage: false,
                            isAdded: isBrowserAttached,
                            testId: PocketIonAccessibilityID.AddContext.browser
                        ) {
                            AntigravityHaptics.selection()
                            if let onActivateBrowserWorkflow {
                                onActivateBrowserWorkflow()
                            } else {
                                store.composerWorkflowCommand = "/browser"
                                dismissSheet()
                            }
                        }

                        if !isCloudSession && isGoogleDriveEnabled {
                            PocketIonInsetDivider()

                            liveMenuActionRow(
                                icon: "externaldrive.fill",
                                slot: .violet,
                                title: lang.t("Drive", "云端硬盘"),
                                subtitle: lang.t("Search Google Drive with @drive:", "使用 @drive: 搜索云端硬盘文件"),
                                testId: PocketIonAccessibilityID.AddContext.drive
                            ) {
                                AntigravityHaptics.selection()
                                if let onTriggerMentions {
                                    onTriggerMentions("@drive:")
                                } else {
                                    store.composerDraftText = MentionAutocompleteEngine.appendMentionTrigger(
                                        toDraft: store.composerDraftText,
                                        token: "@drive:"
                                    )
                                    dismissSheet()
                                }
                            }
                        }
                    }
                }

                // 3. New conversations / This conversation — Permission quick access (Model moved into composer chip)
                AddContextConversationConfigCard(
                    store: store,
                    isCloudSession: isCloudSession,
                    isNewConversationContext: isNewConversationContext ?? (showHomeBackdrop || store.activeRoute == .tabRoot),
                    lang: lang,
                    onOpenPermissions: {
                        AntigravityHaptics.selection()
                        if let onOpenPermissions {
                            onOpenPermissions()
                        } else {
                            dismissSheet()
                            Task { @MainActor in
                                try? await Task.sleep(for: .milliseconds(160))
                                store.presentedSheet = .permissionsPreset
                            }
                        }
                    }
                )
            }
            .padding(.horizontal, PocketIonSpacing.s16)
            .padding(.top, PocketIonSpacing.s16)
            .padding(.bottom, PocketIonSpacing.s20)
            .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { menuContentHeight = $0 }
        }
        .scrollBounceBehavior(.basedOnSize)
        .antigravitySoftVerticalScrollEdges()
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier(PocketIonAccessibilityID.AddContext.liveMenu)
    }

    /// `opensPage` rows end in an arrow. A row that adds something shows a check once it has.
    private func liveMenuActionRow(
        icon: String,
        slot: PocketIonAccentSlot,
        title: String,
        subtitle: String,
        opensPage: Bool = true,
        isAdded: Bool = false,
        testId: String,
        action: @escaping () -> Void
    ) -> some View {
        Button(action: action) {
            PocketIonListRow(
                leading: .badge(systemName: icon, slot: slot),
                title: title,
                subtitle: subtitle,
                showsChevron: opensPage
            ) {
                if isAdded {
                    Image(systemName: "checkmark")
                        .font(.system(size: PocketIonMetrics.IconSize.badge, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .accessibilityHidden(true)
                }
            }
        }
        .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.99, pressedOpacity: 0.85))
        .accessibilityValue(isAdded ? lang.t("Added", "已添加") : "")
        .accessibilityIdentifier(testId)
    }

    @ViewBuilder
    private func nothingInWorkspace(
        _ content: PageContent,
        whatLoads: String,
        failure: SheetListFailure?
    ) -> some View {
        switch content {
        case .refused, .offline, .failed:
            LoadFailedCard(
                store: store,
                content: content,
                computer: hostDisplayName,
                what: whatLoads,
                failure: failure,
                place: .sheet,
                isWorking: retriedContent != nil,
                retryIdentifier: "btn-ctx-workspace-retry"
            ) {
                searchWorkspaceAgain(content)
            }
            .accessibilityIdentifier("ctx-workspace-error-card")
        case .empty, .noMatches:
            // The banner above says that this computer can't list its files, which is not the same as nothing there.
            if (liveSearchResult.unsupportedMessage ?? "").isEmpty { nothingInWorkspaceCard }
        case .content, .bars:
            EmptyView()
        }
    }

    /// Nothing fits the search, or nothing is in the folder.
    @ViewBuilder
    private var nothingInWorkspaceCard: some View {
        let query = searchQuery.trimmingCharacters(in: .whitespacesAndNewlines)
        Group {
            if !query.isEmpty {
                PocketIonStateCard(
                    title: PocketIonWords.noMatches(query, lang),
                    actionTitle: PocketIonWords.clearSearch(lang),
                    place: .sheet,
                    actionIdentifier: "btn-clear-search"
                ) {
                    searchQuery = ""
                }
            } else if liveWorkspaceDrilldown == .folder {
                let folder = isUsingDirectoryBrowse ? currentBrowsedFolderCandidate() : nil
                let isSelected = folder.map { liveSelectedIds.contains($0.id) } == true
                PocketIonStateCard(
                    title: lang.t("No subfolders here", "这里没有子文件夹"),
                    message: folder == nil ? nil : PocketIonWords.folderItselfCanBeUsed(lang),
                    actionTitle: folder == nil
                        ? nil
                        : (isSelected
                            ? lang.t("Selected current folder", "已选择当前文件夹")
                            : lang.t("Select this folder", "选择当前文件夹")),
                    place: .sheet,
                    actionIdentifier: "btn-ctx-select-current-folder"
                ) {
                    if let folder { toggleCandidateSelection(folder) }
                }
            } else {
                PocketIonStateCard(
                    title: lang.t("This folder is empty", "此文件夹为空"),
                    message: workspaceBreadcrumbs.isEmpty ? nil : PocketIonWords.pickAnotherFolderAbove(lang),
                    place: .sheet
                )
            }
        }
        .accessibilityIdentifier("ctx-workspace-empty-state")
    }

    private func liveWorkspacePickerContent(for drilldown: LiveWorkspaceDrilldown) -> some View {
        let browsingDir = isSearchQueryEmpty && isUsingDirectoryBrowse
        let browseFolders: [WorkspaceFileSearchItem] = browsingDir
            ? directoryEntries.filter(\.isDirectory)
            : []
        let browseFiles: [WorkspaceFileSearchItem] = (browsingDir && drilldown == .files)
            ? directoryEntries.filter { !$0.isDirectory }
            : []
        let candidates = browsingDir ? [] : liveWorkspaceCandidates
        let hasItems = browsingDir
            ? (!browseFolders.isEmpty || !browseFiles.isEmpty)
            : !candidates.isEmpty
        let content = workspacePageContent(hasItems: hasItems)
        let failure = liveSearchResult.failure ?? retriedFailure
        let whatLoads = lang.t("load files", "加载文件")
        let crumbs = workspaceBreadcrumbs

        return VStack(spacing: 0) {
            AntigravityLiquidGlassSearchField(
                text: $searchQuery,
                placeholder: drilldown.searchPlaceholder(for: lang),
                inputAccessibilityIdentifier: "context-search-input",
                clearAccessibilityLabel: lang.t("Clear search", "清除搜索内容")
            )
            .padding(.horizontal, 16)
            .padding(.top, 4)

            if !crumbs.isEmpty {
                ScrollViewReader { proxy in
                    ScrollView(.horizontal, showsIndicators: false) {
                        HStack(spacing: PocketIonSpacing.s4) {
                            ForEach(Array(crumbs.enumerated()), id: \.element.id) { idx, crumb in
                                if idx > 0 {
                                    Image(systemName: "chevron.right")
                                        .font(.system(size: 10, weight: .semibold))
                                        .foregroundStyle(AntigravityTheme.inkMuted)
                                        .accessibilityHidden(true)
                                }
                                let isLast = (idx == crumbs.count - 1)
                                Button {
                                    guard !isLast else { return }
                                    AntigravityHaptics.selection()
                                    withAnimation(AntigravityMotion.sheetSubpage(reduceMotion: reduceMotion)) {
                                        if crumb.clearsRoot {
                                            activeBrowseRootUri = ""
                                        }
                                        currentBrowsePath = crumb.targetPath
                                        directoryEntries = []
                                        liveSearchResult = .empty
                                    }
                                } label: {
                                    Text(crumb.label)
                                        .pocketIonFont(.monoSmall, maxPointSize: 15)
                                        .fontWeight(isLast ? .semibold : .regular)
                                        .foregroundStyle(
                                            isLast
                                                ? AntigravityTheme.monochromeCTAForeground
                                                : AntigravityTheme.inkSecondary
                                        )
                                        .padding(.horizontal, PocketIonSpacing.s10)
                                        .frame(height: 30)
                                        .background(
                                            Capsule()
                                                .fill(
                                                    isLast
                                                        ? AntigravityTheme.monochromeCTABackground
                                                        : AntigravityTheme.surfaceWell
                                                )
                                        )
                                        .contentShape(Capsule())
                                }
                                .buttonStyle(.plain)
                                .id(crumb.id)
                                .accessibilityIdentifier("ctx-dir-breadcrumb-\(idx)")
                            }
                        }
                        .padding(.horizontal, PocketIonSpacing.s16)
                        .padding(.vertical, PocketIonSpacing.s2)
                    }
                    .padding(.top, PocketIonSpacing.s8)
                    .onChange(of: currentBrowsePath) { _, _ in
                        if let lastId = crumbs.last?.id {
                            withAnimation(AntigravityMotion.disclosure(reduceMotion: reduceMotion)) {
                                proxy.scrollTo(lastId, anchor: .trailing)
                            }
                        }
                    }
                }
                .accessibilityIdentifier("ctx-dir-breadcrumbs")
            }

            if let unsupported = liveSearchResult.unsupportedMessage, !unsupported.isEmpty {
                HStack(spacing: 8) {
                    Image(systemName: "info.circle")
                        .font(.system(size: 13, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.statusWaiting)
                    Text(unsupported)
                        .font(.system(size: 12))
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .lineLimit(2)
                }
                .padding(.horizontal, 12)
                .padding(.vertical, 8)
                .frame(maxWidth: .infinity, alignment: .leading)
                .background(AntigravityTheme.statusWaiting.opacity(0.12), in: RoundedRectangle(cornerRadius: 12, style: .continuous))
                .padding(.horizontal, 16)
                .padding(.top, 10)
                .accessibilityIdentifier("ctx-workspace-unsupported-banner")
            } else if hasItems && !isShowingBars && failure != nil {
                LoadFailedLine(
                    text: PocketIonWords.couldnt(whatLoads, lang),
                    isWorking: retriedContent != nil,
                    retryIdentifier: "btn-ctx-workspace-retry"
                ) {
                    searchWorkspaceAgain(content)
                }
                .padding(.horizontal, PocketIonSpacing.s16)
                .padding(.top, PocketIonSpacing.s10)
                .accessibilityIdentifier("ctx-workspace-error-banner")
            }

            ScrollView {
                VStack(alignment: .leading, spacing: 8) {
                    if !hasItems {
                        EmptyView()
                    } else if browsingDir {
                        let totalRows = browseFolders.count + browseFiles.count
                        PocketIonSheetNestedCard(cornerRadius: PocketIonRadii.groupInSheet) {
                            LazyVStack(spacing: 0) {
                                ForEach(Array(browseFolders.enumerated()), id: \.element.path) { idx, dirItem in
                                    if drilldown == .files {
                                        liveDirectoryNavigationRow(dirItem)
                                    } else {
                                        liveBrowsableFolderCandidateRow(dirItem)
                                    }
                                    if idx < totalRows - 1 {
                                        PocketIonInsetDivider()
                                    }
                                }
                                ForEach(Array(browseFiles.enumerated()), id: \.element.path) { idx, fileItem in
                                    let candidate = directoryCandidate(from: fileItem)
                                    liveCandidateRow(candidate)
                                    if browseFolders.count + idx < totalRows - 1 {
                                        PocketIonInsetDivider()
                                    }
                                }
                            }
                        }
                    } else {
                        PocketIonSheetNestedCard(cornerRadius: PocketIonRadii.groupInSheet) {
                            LazyVStack(spacing: 0) {
                                ForEach(Array(candidates.enumerated()), id: \.element.id) { idx, item in
                                    liveCandidateRow(item)
                                    if idx < candidates.count - 1 {
                                        PocketIonInsetDivider()
                                    }
                                }
                            }
                        }
                    }
                }
                .padding(.horizontal, PocketIonSpacing.s16)
                .padding(.vertical, PocketIonSpacing.s12)
            }
            .antigravitySoftVerticalScrollEdges()
            .opacity(isShowingBars ? 0 : 1)
            .overlay(alignment: .top) {
                if !hasItems || isShowingBars {
                    PocketIonLoadingContent(
                        isLoading: content == .bars,
                        says: PocketIonWords.connectingTo(hostDisplayName, lang),
                        wayOut: (PocketIonWords.retry(lang), { searchWorkspaceAgain(content) }),
                        isShowing: $isShowingBars
                    ) {
                        PocketIonSheetNestedCard(cornerRadius: PocketIonRadii.groupInSheet) {
                            PocketIonSkeletonListCard(
                                label: drilldown == .folder ? lang.t("folders", "文件夹") : lang.t("files", "文件"),
                                lines: 2,
                                hasLead: true,
                                isInBox: false,
                                identifier: "ctx-workspace-loading"
                            )
                        }
                    } content: {
                        nothingInWorkspace(content, whatLoads: whatLoads, failure: failure)
                    }
                    .padding(.horizontal, PocketIonSpacing.s16)
                    .padding(.vertical, PocketIonSpacing.s12)
                }
            }

            PocketIonInsetDivider(leadingInset: 0)

            HStack {
                Text(lang.t("\(liveSelectedIds.count) selected", "已选 \(liveSelectedIds.count) 项"))
                    .pocketIonFont(.subheadSemibold, maxPointSize: 17)
                    .foregroundStyle(AntigravityTheme.inkSecondary)

                Spacer()

                PocketIonCapsuleButton(
                    liveSelectedIds.isEmpty
                        ? lang.t("Done", "完成")
                        : lang.t("Add to message", "添加到消息"),
                    role: .prominent,
                    size: .regular,
                    accessibilityIdentifier: "btn-add-to-message"
                ) {
                    AntigravityHaptics.lightImpact()
                    commitLiveWorkspaceSelection()
                }
            }
            .padding(.horizontal, PocketIonSpacing.s16)
            .padding(.vertical, PocketIonSpacing.s12)
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("add-context-workspace-picker")
    }

    private func toggleCandidateSelection(_ item: ContextCandidateItem) {
        AntigravityHaptics.selection()
        withAnimation(AntigravityMotion.selectionPill(reduceMotion: reduceMotion)) {
            if liveSelectedIds.contains(item.id) {
                liveSelectedIds.remove(item.id)
                liveSelectedCandidatesById.removeValue(forKey: item.id)
            } else {
                liveSelectedIds.insert(item.id)
                liveSelectedCandidatesById[item.id] = item
            }
        }
    }

    private func liveDirectoryNavigationRow(_ item: WorkspaceFileSearchItem) -> some View {
        let cleanName = item.displayName.trimmingCharacters(in: CharacterSet(charactersIn: "/"))
        let displayTitle = cleanName.isEmpty ? item.displayName : cleanName
        return Button {
            navigateIntoDirectory(item)
        } label: {
            PocketIonListRow(
                leading: .fileIcon(path: displayTitle, isDirectory: true),
                title: displayTitle,
                subtitle: nil,
                showsChevron: true,
                minHeight: PocketIonSpacing.listRowHeightSingle
            )
        }
        .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.99, pressedOpacity: 0.85))
        .accessibilityIdentifier("ctx-dir-\(item.path)")
    }

    private func liveBrowsableFolderCandidateRow(_ dirItem: WorkspaceFileSearchItem) -> some View {
        let item = directoryCandidate(from: dirItem)
        let isSelected = liveSelectedIds.contains(item.id)
        let cleanName = dirItem.displayName.trimmingCharacters(in: CharacterSet(charactersIn: "/"))
        return HStack(spacing: 0) {
            Button {
                toggleCandidateSelection(item)
            } label: {
                PocketIonListRow(
                    leading: .fileIcon(path: item.title, isDirectory: true),
                    title: item.title,
                    subtitle: item.subtitle.isEmpty ? nil : item.subtitle,
                    subtitleIsMonospaced: true,
                    showsChevron: false,
                    minHeight: PocketIonSpacing.listRowHeightSingle
                ) {
                    if isSelected {
                        ZStack {
                            Circle()
                                .fill(AntigravityTheme.monochromeCTABackground)
                                .frame(width: 24, height: 24)
                            Image(systemName: "checkmark")
                                .font(.system(size: 11, weight: .bold))
                                .foregroundStyle(AntigravityTheme.monochromeCTAForeground)
                        }
                    } else {
                        Circle()
                            .stroke(AntigravityTheme.inkSecondary.opacity(0.45), lineWidth: 1.5)
                            .frame(width: 24, height: 24)
                    }
                }
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier("ctx-row-\(item.id)")

            Button {
                navigateIntoDirectory(dirItem)
            } label: {
                Image(systemName: "chevron.right")
                    .font(.system(size: 13, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.inkMuted)
                    .frame(width: 44, height: PocketIonSpacing.listRowHeightSingle)
                    .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityLabel(lang.t("Open \(cleanName)", "打开 \(cleanName)"))
            .accessibilityIdentifier("btn-ctx-open-dir-\(item.id)")
        }
    }

    private func liveCandidateRow(_ item: ContextCandidateItem) -> some View {
        let isSelected = liveSelectedIds.contains(item.id)
        return Button {
            toggleCandidateSelection(item)
        } label: {
            PocketIonListRow(
                leading: .fileIcon(path: item.title, isDirectory: item.category == .folder),
                title: item.title,
                subtitleIsMonospaced: true,
                showsChevron: false,
                minHeight: PocketIonSpacing.listRowHeightSingle
            ) {
                if isSelected {
                    ZStack {
                        Circle()
                            .fill(AntigravityTheme.monochromeCTABackground)
                            .frame(width: 24, height: 24)
                        Image(systemName: "checkmark")
                            .font(.system(size: 11, weight: .bold))
                            .foregroundStyle(AntigravityTheme.monochromeCTAForeground)
                    }
                } else {
                    Circle()
                        .stroke(AntigravityTheme.inkSecondary.opacity(0.45), lineWidth: 1.5)
                        .frame(width: 24, height: 24)
                }
            }
            .subtitle(item.timedSubtitle(lang))
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier("ctx-row-\(item.id)")
    }

    private func commitLiveWorkspaceSelection() {
        let selectedItems = liveSelectedIds.compactMap { liveSelectedCandidatesById[$0] }
            .sorted { $0.title.localizedCaseInsensitiveCompare($1.title) == .orderedAscending }
        let chips = selectedItems.map { candidate in
            MentionAutocompleteEngine.toAttachmentChip(
                candidate: candidate,
                workspaceUri: workspaceUri
            )
        }
        if !chips.isEmpty {
            if let onAttachChips {
                onAttachChips(chips)
            } else {
                for chip in chips where !store.composerAttachments.contains(where: { $0.id == chip.id || $0.label == chip.label }) {
                    store.composerAttachments.append(chip)
                }
            }
            onAddLabels?(chips.map(\.label))
        }
        dismissSheet()
    }

    // MARK: - ESDD Verification / Showcase Mode (`UE08_ADD_CONTEXT`)

    /// Official anchored `Add Context` popover (`docs/ue/ios/ios-add-context.png`).
    private var anchoredAddContextPopover: some View {
        ZStack(alignment: .bottom) {
            Group {
                if showHomeBackdrop {
                    VStack {
                        Spacer()
                        Text(store.homeAddContextBackdropGreetingText)
                            .font(.system(size: 30, weight: .bold))
                            .multilineTextAlignment(.center)
                            .foregroundStyle(AntigravityTheme.textPrimary.opacity(0.32))
                            .padding(.bottom, 120)
                        Spacer()
                    }
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                    .background(AntigravityTheme.canvasObsidian.ignoresSafeArea())
                } else {
                    Color.black.opacity(0.45).ignoresSafeArea()
                }
            }
            .contentShape(Rectangle())
            .onTapGesture {
                dismissSheet()
            }

            VStack(alignment: .leading, spacing: 12) {
                VStack(alignment: .leading, spacing: 2) {
                    Text(lang.t("Add Context", "添加上下文"))
                        .font(.system(size: 13.5, weight: .medium))
                        .foregroundStyle(AntigravityTheme.textSecondary)
                        .padding(.horizontal, 18)
                        .padding(.top, 16)
                        .padding(.bottom, 8)

                    if let onPickPhotos {
                        popoverCategoryRow(icon: "photo.on.rectangle.angled", tone: .coral, title: lang.t("Photos", "相册"), trailingLabel: nil, testId: PocketIonAccessibilityID.AddContext.photos) {
                            onPickPhotos()
                        }
                    }
                    popoverCategoryRow(icon: "doc.text.fill", tone: .violet, title: lang.t("Files", "文件"), trailingLabel: nil, testId: PocketIonAccessibilityID.AddContext.files) {
                        withAnimation(AntigravityMotion.disclosure(reduceMotion: reduceMotion)) {
                            activeCategoryFilter = .files
                            isExpandedToPicker = true
                        }
                    }
                    popoverCategoryRow(icon: "folder.fill", tone: .neutral, title: lang.t("Folder", "文件夹"), trailingLabel: nil, testId: PocketIonAccessibilityID.AddContext.folder) {
                        withAnimation(AntigravityMotion.disclosure(reduceMotion: reduceMotion)) {
                            activeCategoryFilter = .folder
                            isExpandedToPicker = true
                        }
                    }
                    popoverCategoryRow(icon: "at", tone: .ionBlue, title: lang.t("Mentions", "引用"), trailingLabel: nil, testId: PocketIonAccessibilityID.AddContext.mentions) {
                        withAnimation(AntigravityMotion.disclosure(reduceMotion: reduceMotion)) {
                            activeCategoryFilter = .mentions
                            isExpandedToPicker = true
                        }
                    }
                    popoverCategoryRow(icon: "slash.circle.fill", tone: .cyan, title: lang.t("Actions", "快捷指令"), trailingLabel: nil, testId: PocketIonAccessibilityID.AddContext.actions) {
                        withAnimation(AntigravityMotion.disclosure(reduceMotion: reduceMotion)) {
                            activeCategoryFilter = .actions
                            isExpandedToPicker = true
                        }
                    }
                    popoverCategoryRow(icon: "externaldrive.fill", tone: .violet, title: lang.t("Drive", "云端硬盘"), trailingLabel: lang.t("Set up", "去配置"), testId: PocketIonAccessibilityID.AddContext.drive) {
                        dismissSheet()
                        store.openGlobalCustomizations()
                    }
                }
                .padding(.bottom, 10)
                .frame(width: 274)
                .antigravityLiquidGlassPopover(cornerRadius: 24)
                .padding(.leading, 14)
                .accessibilityElement(children: .contain)
                .accessibilityIdentifier("add-context-popover")

                if showHomeBackdrop {
                    dockedBackdropComposerBar(language: lang)
                        .padding(.horizontal, 14)
                        .padding(.bottom, 10)
                }
            }
        }
        .background((showHomeBackdrop ? AntigravityTheme.canvasObsidian : Color.clear).ignoresSafeArea())
    }

    private func popoverCategoryRow(
        icon: String,
        tone: AntigravityIconTone,
        title: String,
        trailingLabel: String?,
        testId: String,
        action: @escaping () -> Void
    ) -> some View {
        Button(action: action) {
            HStack(spacing: 12) {
                AntigravityIconBadge(systemName: icon, tone: tone)
                Text(title)
                    .font(.system(size: 16.5, weight: .regular))
                    .foregroundStyle(AntigravityTheme.textPrimary)
                Spacer()
                if let trailingLabel {
                    Text(trailingLabel)
                        .font(.system(size: 13.5, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .padding(.horizontal, 9)
                        .padding(.vertical, 3.5)
                        .background(AntigravityTheme.surfaceElevated, in: Capsule())
                }
            }
            .padding(.horizontal, 16)
            .frame(minHeight: 48)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier(testId)
    }

    private var verificationMultiSelectPickerBody: some View {
        VStack(spacing: 0) {
            if !isPresentedAsNativeSheet {
                Spacer(minLength: 18)
            }

            VStack(spacing: 0) {
                if !isPresentedAsNativeSheet {
                    Capsule()
                        .fill(AntigravityTheme.sheetHandle)
                        .frame(width: 38, height: 5)
                        .padding(.top, 10)
                        .padding(.bottom, 6)
                }

                // Header Bar
                ZStack {
                    Text(lang.t("Add Context", "添加上下文"))
                        .font(.system(size: 17.5, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.inkReading)

                    HStack {
                        Spacer()
                        AntigravityGlassIconButton(
                            systemImage: "xmark",
                            diameter: 36,
                            iconSize: 13.5,
                            iconWeight: .semibold,
                            iconTint: AntigravityTheme.inkReading,
                            accessibilityLabel: lang.t("Close", "关闭"),
                            accessibilityIdentifier: PocketIonAccessibilityID.AddContext.close
                        ) {
                            dismissSheet()
                        }
                    }
                }
                .padding(.horizontal, 16)
                .padding(.top, isPresentedAsNativeSheet ? 16 : 0)

                // Liquid Glass Capsule Search Bar
                AntigravityLiquidGlassSearchField(
                    text: $searchQuery,
                    placeholder: lang.t("Search files, folders, skills...", "搜索文件、文件夹、技能..."),
                    inputAccessibilityIdentifier: "context-search-input",
                    clearAccessibilityLabel: lang.t("Clear search", "清除搜索内容")
                )
                .padding(.horizontal, 16)
                .padding(.top, 10)

                // 5 Category Tiles
                HStack(spacing: 8) {
                    ForEach(CategoryTile.allCases) { tile in
                        let isSelected = activeCategoryFilter == tile
                        Button {
                            AntigravityHaptics.selection()
                            withAnimation(AntigravityMotion.selectionPill(reduceMotion: reduceMotion)) {
                                activeCategoryFilter = (activeCategoryFilter == tile) ? nil : tile
                            }
                        } label: {
                            VStack(spacing: 6) {
                                Image(systemName: tile.iconName)
                                    .font(.system(size: 18, weight: .medium))
                                    .foregroundStyle(isSelected ? AntigravityTheme.accentPeriwinkle : AntigravityTheme.inkReading)
                                Text(tile.localizedTitle(for: lang))
                                    .font(.system(size: 12, weight: .medium))
                                    .foregroundStyle(isSelected ? AntigravityTheme.accentPeriwinkle : AntigravityTheme.inkLabel)
                                    .lineLimit(1)
                            }
                            .frame(maxWidth: .infinity, minHeight: 62)
                            .background(
                                isSelected ? AntigravityTheme.surfaceSheetSelectionWash : Color.clear,
                                in: RoundedRectangle(cornerRadius: 16, style: .continuous)
                            )
                            .antigravityGlassSheetCard(cornerRadius: 16)
                            .overlay(
                                RoundedRectangle(cornerRadius: 16, style: .continuous)
                                    .strokeBorder(
                                        isSelected ? AntigravityTheme.accentPeriwinkle : Color.clear,
                                        lineWidth: isSelected ? 1.5 : 0
                                    )
                            )
                        }
                        .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.96))
                        .accessibilityIdentifier(tile.testId)
                    }
                }
                .padding(.horizontal, 16)
                .padding(.top, 12)

                // Grouped Sections ScrollView
                ScrollView {
                    VStack(alignment: .leading, spacing: 14) {
                        ForEach(["FILES & FOLDERS", "MENTIONS", "ACTIONS & SKILLS"], id: \.self) { sectionTitle in
                            let rows = filteredVerificationRows(in: sectionTitle)
                            if !rows.isEmpty {
                                VStack(alignment: .leading, spacing: 6) {
                                    Text(localizedSectionTitle(sectionTitle))
                                        .font(.system(size: 11.5, weight: .semibold))
                                        .tracking(0.6)
                                        .foregroundStyle(AntigravityTheme.inkSecondary)
                                        .padding(.horizontal, 4)

                                    LazyVStack(spacing: 0) {
                                        ForEach(Array(rows.enumerated()), id: \.element.id) { idx, row in
                                            contextRowButton(row)
                                            if idx < rows.count - 1 {
                                                Divider()
                                                    .overlay(AntigravityTheme.subtleDivider)
                                                    .padding(.leading, 44)
                                            }
                                        }
                                    }
                                    .clipShape(RoundedRectangle(cornerRadius: PocketIonRadii.card, style: .continuous))
                                    .antigravityGlassSheetCard(cornerRadius: PocketIonRadii.card)
                                }
                            }
                        }
                    }
                    .padding(.horizontal, 16)
                    .padding(.vertical, 14)
                }
                .antigravitySoftVerticalScrollEdges()

                // Sticky Bottom Footer
                Divider()
                    .overlay(AntigravityTheme.subtleDivider)

                HStack {
                    Text(lang.t("\(selectedItemIds.count) selected", "已选 \(selectedItemIds.count) 项"))
                        .font(.system(size: 15, weight: .medium))
                        .foregroundStyle(AntigravityTheme.inkSecondary)

                    Spacer()

                    Button {
                        AntigravityHaptics.lightImpact()
                        commitVerificationSelection()
                    } label: {
                        Text(lang.t("Add to message", "添加到消息"))
                            .font(.system(size: 15.5, weight: .bold))
                            .foregroundStyle(AntigravityTheme.inkOnPrimaryCTA)
                            .padding(.horizontal, 24)
                            .frame(minHeight: 46)
                            .background(AntigravityTheme.accentPeriwinkle, in: Capsule())
                    }
                    .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.96))
                    .accessibilityIdentifier("btn-add-to-message")
                }
                .padding(.horizontal, 18)
                .padding(.vertical, 12)
            }
            .background(isPresentedAsNativeSheet ? Color.clear : AntigravityTheme.surfaceSheet)
            .clipShape(
                RoundedRectangle(
                    cornerRadius: isPresentedAsNativeSheet ? 0 : 28,
                    style: .continuous
                )
            )
        }
        .antigravityLiquidGlassSheetSurface(isNativeSheet: isPresentedAsNativeSheet)
        .background(isPresentedAsNativeSheet ? Color.clear : AntigravityTheme.canvasObsidian)
    }

    private func contextRowButton(_ row: ContextRowSpec) -> some View {
        let isSelected = selectedItemIds.contains(row.id)
        return Button {
            withAnimation(AntigravityMotion.selectionPill(reduceMotion: reduceMotion)) {
                if isSelected {
                    selectedItemIds.remove(row.id)
                } else {
                    selectedItemIds.insert(row.id)
                }
            }
        } label: {
            HStack(spacing: 12) {
                if row.category == .files || row.category == .folder {
                    AntigravityFileIconView(
                        path: row.subtitle.isEmpty ? row.title : row.subtitle,
                        isDirectory: row.category == .folder,
                        size: 22
                    )
                } else {
                    Image(systemName: row.iconName)
                        .font(.system(size: 15, weight: .regular))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .frame(width: 22)
                }

                VStack(alignment: .leading, spacing: 2) {
                    Text(row.title)
                        .font(
                            row.isMonospacedTitle
                                ? .system(size: 14.5, weight: .medium, design: .monospaced)
                                : .system(size: 15, weight: .medium)
                        )
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .lineLimit(1)
                    Text(row.subtitle)
                        .font(.system(size: 12.5))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .lineLimit(1)
                }

                Spacer()

                if isSelected {
                    ZStack {
                        Circle()
                            .fill(AntigravityTheme.accentPeriwinkle)
                            .frame(width: 24, height: 24)
                        Image(systemName: "checkmark")
                            .font(.system(size: 11, weight: .bold))
                            .foregroundStyle(AntigravityTheme.inkOnPrimaryCTA)
                    }
                } else if row.usesPlusAffordance {
                    Image(systemName: "plus")
                        .font(.system(size: 16, weight: .regular))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .frame(width: 24, height: 24)
                } else {
                    Circle()
                        .stroke(AntigravityTheme.inkSecondary.opacity(0.45), lineWidth: 1.5)
                        .frame(width: 24, height: 24)
                }
            }
            .padding(.horizontal, 14)
            .frame(minHeight: 54)
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier(row.testId)
    }

    private func commitVerificationSelection() {
        let labels = verificationRows
            .filter { selectedItemIds.contains($0.id) }
            .map { row in
                row.category == .files ? "@\(row.title)" : row.title
            }
        if selectedItemIds.contains("ratelimit.go") {
            store.attachFileMention("internal/middleware/ratelimit.go")
        }
        onAddLabels?(labels)
        dismissSheet()
    }

    private func dismissSheet() {
        if let onDismiss {
            onDismiss()
        } else {
            store.currentRoute = .chatAndComposer
        }
    }
}

/// Isolated leaf view for the `This conversation` section (`Permission` quick access;
/// Model selection lives directly in the expanded composer chip per `v2-ds-composer-model`).
private struct AddContextConversationConfigCard: View {
    let store: AntigravitySessionStore
    let isCloudSession: Bool
    let isNewConversationContext: Bool
    let lang: AppLanguage
    let onOpenPermissions: () -> Void

    private var activePermissionPreset: AgentPermissionPreset {
        if isNewConversationContext {
            return store.permissionPreset(isRemote: isCloudSession)
        }
        return store.effectivePermissionPreset(
            for: store.activeCascadeId,
            isRemoteOverride: isCloudSession
        )
    }

    var body: some View {
        let preset = activePermissionPreset

        VStack(alignment: .leading, spacing: PocketIonSpacing.s14) {
            PocketIonSectionEyebrow(
                isNewConversationContext
                    ? lang.t("New conversations", "新对话默认")
                    : lang.t("This conversation", "当前对话")
            )

            PocketIonSheetNestedCard(cornerRadius: PocketIonRadii.groupInSheet) {
                Button(action: onOpenPermissions) {
                    PocketIonListRow(
                        leading: .badge(
                            systemName: preset.semanticIcon.sfSymbolName,
                            slot: preset.semanticIcon.accentSlot
                        ),
                        title: lang.t("Permission", "权限"),
                        trailingValue: preset.localizedTitle(for: lang),
                        showsChevron: true,
                        minHeight: PocketIonSpacing.streamCardMinHeight
                    )
                }
                .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.99, pressedOpacity: 0.85))
                .accessibilityIdentifier(PocketIonAccessibilityID.AddContext.permission)
            }
        }
    }
}
