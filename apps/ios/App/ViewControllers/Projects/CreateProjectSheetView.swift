import SwiftUI
import AntigravityData

/// State `UE05_CREATE_PROJECT` (Board 024): New Project modal sheet.
///
/// Device targeting rules:
/// - 0 online desktop hosts -> never shows a fake hostname; selects Cloud if available,
///   otherwise displays an explicit offline notice and disables submission.
/// - 1 online desktop host  -> shows the actual device hostname and selects it by default
///   (unless opened while scoped to Cloud).
/// - N online desktop hosts -> defaults to one online host and exposes a host switcher in Source.
///
/// Honest RPC capabilities:
/// - Desktop mode: Remote folder picker (`ReadDir` / `StatUri` / `CreateDirectory`) + manual path + Name.
///   Unsupported Desktop `Clone from GitHub` & `New worktree` options are hidden.
/// - Cloud mode: Optional GitHub repository or Google Drive folder resource + Name.
public struct CreateProjectSheetView: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Bindable public var store: AntigravitySessionStore
    public var isPresentedAsNativeSheet: Bool
    public var onDismiss: (() -> Void)?

    private var lang: AppLanguage { store.appearancePreferences.language }

    private struct GitHubRepoRowModel: Identifiable {
        let id: String
        let fullName: String
        let metadata: String
        let defaultSlug: String
        let accessibilityId: String
    }

    @State private var runsOn: ProjectRuntimeTarget
    @State private var selectedHostId: String?
    @State private var sourceKind: ProjectSourceKind
    @State private var repoSearchQuery: String = ""
    @State private var selectedRepoId: String
    @State private var projectName: String
    @State private var lastAutoFilledName: String = ""
    @State private var localFolderPath: String = ""
    @State private var showFolderPicker: Bool = false
    @State private var driveFolderURL: String = ""

    private let verificationRepositories: [GitHubRepoRowModel] = [
        GitHubRepoRowModel(
            id: "demo-org/ledger-svc",
            fullName: "demo-org/ledger-svc",
            metadata: "Private · Go",
            defaultSlug: "ledger-svc",
            accessibilityId: "repo-row-ledger-svc"
        ),
        GitHubRepoRowModel(
            id: "demo-org/web-console",
            fullName: "demo-org/web-console",
            metadata: "Private · TypeScript",
            defaultSlug: "web-console",
            accessibilityId: "repo-row-web-console"
        ),
        GitHubRepoRowModel(
            id: "demo-org/design-tokens",
            fullName: "demo-org/design-tokens",
            metadata: "Public",
            defaultSlug: "design-tokens",
            accessibilityId: "repo-row-design-tokens"
        )
    ]

    private var targetResolution: NewProjectTargetResolution {
        store.resolveNewProjectTargets()
    }

    private var selectedOnlineHost: NewProjectOnlineHost? {
        if let selectedHostId,
           let match = targetResolution.onlineHosts.first(where: { $0.instanceId == selectedHostId }) {
            return match
        }
        return targetResolution.defaultHost ?? targetResolution.onlineHosts.first
    }

    private var effectiveRunsOn: ProjectRuntimeTarget? {
        guard targetResolution.hasAnyAvailableTarget else { return nil }
        if runsOn == .cloud {
            return targetResolution.isCloudAvailable ? .cloud : .macBookPro
        }
        if !targetResolution.onlineHosts.isEmpty {
            return .macBookPro
        }
        return targetResolution.isCloudAvailable ? .cloud : nil
    }

    private var repositories: [GitHubRepoRowModel] {
        guard !store.isVerificationMode else { return verificationRepositories }
        return store.availableGitHubRepos.map { repo in
            let slug = repo.fullName.split(separator: "/").last.map(String.init) ?? repo.fullName
            return GitHubRepoRowModel(
                id: repo.id,
                fullName: repo.fullName,
                metadata: repo.visibilityLabel,
                defaultSlug: slug,
                accessibilityId: "repo-row-\(slug)"
            )
        }
    }

    private var derivedNameFromFolderPath: String {
        let trimmed = localFolderPath
            .trimmingCharacters(in: .whitespacesAndNewlines)
            .trimmingCharacters(in: CharacterSet(charactersIn: "/\\"))
        guard !trimmed.isEmpty else { return "" }
        let normalized = trimmed.replacingOccurrences(of: "\\", with: "/")
        return normalized.split(separator: "/").last.map(String.init) ?? ""
    }

    private var effectiveSubmittedName: String {
        let trimmed = projectName.trimmingCharacters(in: .whitespacesAndNewlines)
        if !trimmed.isEmpty { return trimmed }
        if effectiveRunsOn == .macBookPro {
            return derivedNameFromFolderPath
        }
        return ""
    }

    private var canSubmit: Bool {
        guard targetResolution.hasAnyAvailableTarget else { return false }
        if store.isVerificationMode { return true }
        return !effectiveSubmittedName.isEmpty
    }

    public init(
        store: AntigravitySessionStore,
        isPresentedAsNativeSheet: Bool = false,
        onDismiss: (() -> Void)? = nil
    ) {
        self.store = store
        self.isPresentedAsNativeSheet = isPresentedAsNativeSheet
        self.onDismiss = onDismiss
        let resolution = store.resolveNewProjectTargets()
        let initialRuntime = resolution.defaultRuntime ?? .cloud
        self._runsOn = State(initialValue: initialRuntime)
        self._selectedHostId = State(initialValue: resolution.defaultHost?.instanceId)

        self._sourceKind = State(initialValue: .noResource)
        self._selectedRepoId = State(initialValue: "")
        if store.isVerificationMode {
            self._projectName = State(initialValue: "ledger-svc")
            self._lastAutoFilledName = State(initialValue: "ledger-svc")
        } else {
            self._projectName = State(initialValue: "")
        }
    }

    public var body: some View {
        Group {
            if isPresentedAsNativeSheet {
                VStack(spacing: 0) {
                    headerBar
                        .padding(.top, PocketIonSpacing.s14)
                        .padding(.bottom, PocketIonSpacing.s10)

                    ScrollView(.vertical, showsIndicators: false) {
                        formContent
                            .padding(.horizontal, PocketIonSpacing.s16)
                            .padding(.top, PocketIonSpacing.s4)
                            .padding(.bottom, PocketIonSpacing.s24)
                    }
                    .antigravitySoftVerticalScrollEdges()

                    pinnedSubmitBar
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
                .antigravityLiquidGlassSheetSurface(isNativeSheet: true)
            } else {
                ZStack(alignment: .bottom) {
                    AntigravityTheme.canvasObsidian
                        .overlay(AntigravityTheme.sheetScrimOverlay)
                        .ignoresSafeArea()

                    VStack(spacing: 0) {
                        Capsule()
                            .fill(AntigravityTheme.sheetHandle)
                            .frame(width: 36, height: 5)
                            .padding(.top, PocketIonSpacing.s10)

                        headerBar
                            .padding(.top, PocketIonSpacing.s6)
                            .padding(.bottom, PocketIonSpacing.s8)

                        ScrollView(.vertical, showsIndicators: false) {
                            formContent
                                .padding(.horizontal, PocketIonSpacing.s16)
                                .padding(.top, PocketIonSpacing.s4)
                                .padding(.bottom, PocketIonSpacing.s20)
                        }

                        pinnedSubmitBar
                    }
                    .frame(maxWidth: .infinity)
                    .background(
                        UnevenRoundedRectangle(
                            topLeadingRadius: PocketIonRadii.sheet,
                            bottomLeadingRadius: 0,
                            bottomTrailingRadius: 0,
                            topTrailingRadius: PocketIonRadii.sheet,
                            style: .continuous
                        )
                        .fill(AntigravityTheme.surfaceSheet)
                    )
                    .overlay(
                        UnevenRoundedRectangle(
                            topLeadingRadius: PocketIonRadii.sheet,
                            bottomLeadingRadius: 0,
                            bottomTrailingRadius: 0,
                            topTrailingRadius: PocketIonRadii.sheet,
                            style: .continuous
                        )
                        .strokeBorder(AntigravityTheme.glassHairline, lineWidth: 1)
                    )
                    .padding(.top, PocketIonSpacing.s14)
                }
                .background(AntigravityTheme.canvasObsidian.ignoresSafeArea())
            }
        }
        .onChange(of: targetResolution) { _, updated in
            reconcileSelection(with: updated)
        }
        .onChange(of: selectedHostId) { oldValue, newValue in
            if oldValue != nil && oldValue != newValue {
                localFolderPath = ""
                let curName = projectName.trimmingCharacters(in: .whitespacesAndNewlines)
                if !lastAutoFilledName.isEmpty && curName == lastAutoFilledName {
                    projectName = ""
                    lastAutoFilledName = ""
                }
            }
        }
        .sheet(isPresented: $showFolderPicker) {
            RemoteFolderPickerSheetView(
                store: store,
                targetHostId: selectedOnlineHost?.instanceId,
                targetHostName: selectedOnlineHost?.displayName ?? "",
                initialPath: localFolderPath,
                onSelectFolder: { pickedPath in
                    localFolderPath = pickedPath
                    let derived = RemoteFolderPathUtils.basename(of: pickedPath)
                    let currentTrimmed = projectName.trimmingCharacters(in: .whitespacesAndNewlines)
                    if !derived.isEmpty && derived != "/" && (currentTrimmed.isEmpty || currentTrimmed == lastAutoFilledName) {
                        projectName = derived
                        lastAutoFilledName = derived
                    }
                    showFolderPicker = false
                },
                onDismiss: {
                    showFolderPicker = false
                }
            )
            .pocketIonModalSheetPresentation(preset: .largeOnly)
        }
    }

    private var formContent: some View {
        VStack(alignment: .leading, spacing: PocketIonSpacing.s14) {
            runsOnSection

            if let activeTarget = effectiveRunsOn {
                if activeTarget == .cloud {
                    VStack(alignment: .leading, spacing: PocketIonSpacing.s14) {
                        cloudSourceSection
                        projectNameStackedCard
                    }
                    .transition(.opacity)
                } else {
                    VStack(alignment: .leading, spacing: PocketIonSpacing.s14) {
                        desktopSourceSection
                        projectNameStackedCard
                    }
                    .transition(.opacity)
                }
            }
        }
        .animation(AntigravityMotion.disclosure(reduceMotion: reduceMotion), value: effectiveRunsOn)
    }

    private func reconcileSelection(with resolution: NewProjectTargetResolution) {
        if let selectedHostId,
           !resolution.onlineHosts.contains(where: { $0.instanceId == selectedHostId }) {
            self.selectedHostId = resolution.defaultHost?.instanceId
        } else if selectedHostId == nil {
            self.selectedHostId = resolution.defaultHost?.instanceId
        }

        if runsOn == .macBookPro && resolution.onlineHosts.isEmpty && resolution.isCloudAvailable {
            runsOn = .cloud
        } else if runsOn == .cloud && !resolution.isCloudAvailable && !resolution.onlineHosts.isEmpty {
            runsOn = .macBookPro
        }
    }

    // MARK: - 1. Header Bar (Board 024: neutral 40pt Cancel pill + centered "New project")

    private var headerBar: some View {
        PocketIonSheetHeaderBar(
            title: lang.t("New project", "新建项目"),
            horizontalPadding: PocketIonSpacing.s16,
            leading: {
                PocketIonSheetNestedPillButton(
                    PocketIonWords.cancel(lang),
                    foregroundColor: AntigravityTheme.inkReading,
                    height: 40,
                    accessibilityIdentifier: "btn-cancel-project"
                ) {
                    onDismiss?()
                }
            },
            trailing: {
                EmptyView()
            }
        )
    }

    // MARK: - 2. Runs on (Board 024: 2-segment pill or honest Cloud-only / Offline state)

    private var runsOnSection: some View {
        let resolution = targetResolution
        let activeTarget = effectiveRunsOn

        return VStack(alignment: .leading, spacing: PocketIonSpacing.s14) {
            PocketIonSectionEyebrow(lang.t("Runs on", "运行环境"))

            if !resolution.hasAnyAvailableTarget {
                offlineUnavailableCard
            } else if resolution.onlineHosts.isEmpty {
                PocketIonSheetNestedCard {
                    PocketIonListRow(
                        leading: .badge(systemName: "cloud.fill", slot: .ionBlue),
                        title: PocketIonWords.cloud(lang),
                        subtitle: lang.t("No computers online", "没有在线的电脑")
                    ) {
                        PocketIonStatusChip(
                            PocketIonWords.online(lang),
                            slot: .emerald,
                            showsDot: true
                        )
                    }
                }
                .accessibilityIdentifier("seg-runs-on-cloud")
            } else {
                let desktopLabel = PocketIonComputerWords.label(selectedOnlineHost?.displayName, lang)
                HStack(spacing: PocketIonSpacing.s2) {
                    runtimeSegmentButton(
                        title: desktopLabel,
                        isSelected: activeTarget == .macBookPro,
                        accessibilityId: "seg-runs-on-local"
                    ) {
                        withAnimation(AntigravityMotion.pressFeedback(reduceMotion: reduceMotion)) {
                            runsOn = .macBookPro
                            if selectedHostId == nil {
                                selectedHostId = resolution.defaultHost?.instanceId
                            }
                        }
                    }

                    if resolution.isCloudAvailable {
                        runtimeSegmentButton(
                            title: PocketIonWords.cloud(lang),
                            isSelected: activeTarget == .cloud,
                            accessibilityId: "seg-runs-on-cloud"
                        ) {
                            withAnimation(AntigravityMotion.pressFeedback(reduceMotion: reduceMotion)) {
                                runsOn = .cloud
                            }
                        }
                    }
                }
                .padding(3)
                .background(AntigravityTheme.surfaceEffortTrack, in: Capsule())
            }
        }
    }

    private func runtimeSegmentButton(
        title: String,
        isSelected: Bool,
        accessibilityId: String,
        action: @escaping () -> Void
    ) -> some View {
        Button {
            guard !isSelected else { return }
            AntigravityHaptics.selection()
            action()
        } label: {
            Text(title)
                .pocketIonFont(.footnote, maxPointSize: 16)
                .fontWeight(isSelected ? .semibold : .medium)
                .foregroundStyle(isSelected ? AntigravityTheme.inkReading : AntigravityTheme.inkSecondary)
                .lineLimit(1)
                .truncationMode(.tail)
                .padding(.horizontal, PocketIonSpacing.s10)
                .frame(maxWidth: .infinity)
                .frame(height: 32)
                .background {
                    if isSelected {
                        Capsule()
                            .fill(AntigravityTheme.surfaceActiveTabSlot)
                            .overlay(
                                Capsule()
                                    .strokeBorder(AntigravityTheme.glassControlBorder, lineWidth: 1)
                            )
                    }
                }
                .contentShape(Capsule())
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(isSelected ? .isSelected : [])
        .accessibilityIdentifier(accessibilityId)
    }

    private var offlineUnavailableCard: some View {
        PocketIonSheetNestedCard {
            PocketIonListRow(
                leading: .badge(systemName: "wifi.slash", slot: .coral),
                title: lang.t("No computer or Cloud online", "没有在线的电脑或云端"),
                titleLines: 2,
                subtitle: lang.t(
                    "Connect a computer or sign in to Cloud first.",
                    "请先连接电脑或登录云端。"
                ),
                subtitleLineLimit: 2
            )
        }
        .accessibilityIdentifier("banner-no-online-targets")
    }

    // MARK: - 3A. Desktop Source (Board 024 honest RPC set: Remote Folder Picker + optional Device Switcher + manual path)

    private var desktopSourceSection: some View {
        let hostName = selectedOnlineHost?.displayName
        let trimmedFolder = localFolderPath.trimmingCharacters(in: .whitespacesAndNewlines)

        return VStack(alignment: .leading, spacing: PocketIonSpacing.s14) {
            PocketIonSectionEyebrow(lang.t("Source", "来源"))

            PocketIonSheetNestedCard {
                if targetResolution.canSwitchLocalHosts {
                    Menu {
                        ForEach(targetResolution.onlineHosts) { host in
                            Button {
                                AntigravityHaptics.selection()
                                selectedHostId = host.instanceId
                                runsOn = .macBookPro
                            } label: {
                                if host.instanceId == selectedOnlineHost?.instanceId {
                                    Label(PocketIonComputerWords.label(host.displayName, lang), systemImage: "checkmark")
                                } else {
                                    Text(PocketIonComputerWords.label(host.displayName, lang))
                                }
                            }
                            .accessibilityIdentifier("host-option-\(host.instanceId)")
                        }
                    } label: {
                        PocketIonListRow(
                            leading: .badge(systemName: "laptopcomputer", slot: .neutral),
                            title: lang.t("Computer", "电脑"),
                            trailingValue: PocketIonComputerWords.label(hostName, lang)
                        ) {
                            Image(systemName: "chevron.up.chevron.down")
                                .font(.system(size: PocketIonMetrics.IconSize.inline - 2, weight: .semibold))
                                .foregroundStyle(AntigravityTheme.inkMuted)
                        }
                    }
                    .buttonStyle(.plain)
                    .accessibilityIdentifier("btn-switch-desktop-host")

                    PocketIonInsetDivider()
                }

                Button {
                    AntigravityHaptics.selection()
                    showFolderPicker = true
                } label: {
                    PocketIonListRow(
                        leading: .badge(systemName: "folder.fill", slot: .neutral),
                        title: trimmedFolder.isEmpty
                            ? PocketIonComputerWords.fill(lang.t("Folder on {name}", "{name} 上的文件夹"), hostName, lang)
                            : RemoteFolderPathUtils.basename(of: trimmedFolder),
                        subtitle: trimmedFolder.isEmpty
                            ? lang.t("Browse folders or create one", "浏览或新建文件夹")
                            : trimmedFolder,
                        subtitleIsMonospaced: !trimmedFolder.isEmpty,
                        showsChevron: true
                    )
                }
                .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.99, pressedOpacity: 0.82))
                .accessibilityIdentifier("btn-browse-folder")

                PocketIonInsetDivider()

                HStack(spacing: PocketIonSpacing.s8) {
                    TextField(
                        PocketIonComputerWords.fill(
                            lang.t("/path/to/folder on {name}", "{name} 上的文件夹完整路径"),
                            hostName,
                            lang
                        ),
                        text: $localFolderPath
                    )
                    .pocketIonFont(.subhead, maxPointSize: 18)
                    .monospaced()
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .tint(AntigravityTheme.inkReading)
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled(true)
                    .accessibilityIdentifier("input-local-folder-path")

                    if !trimmedFolder.isEmpty {
                        Button {
                            AntigravityHaptics.selection()
                            localFolderPath = ""
                        } label: {
                            Image(systemName: "xmark")
                                .font(.system(size: PocketIonMetrics.IconSize.inline, weight: .medium))
                                .foregroundStyle(AntigravityTheme.inkMuted)
                                .frame(width: 28, height: PocketIonMetrics.minTouchTargetPt, alignment: .trailing)
                                .contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)
                        .accessibilityLabel(lang.t("Clear folder path", "清除文件夹路径"))
                        .accessibilityIdentifier("btn-clear-local-folder-path")
                    }
                }
                .padding(.horizontal, PocketIonSpacing.s16)
                .frame(minHeight: PocketIonSpacing.listRowHeightSingle)
            }
        }
    }

    // MARK: - 3B. Cloud Source (Board 024 nested card: GitHub / Google Drive optional)

    private var cloudSourceSection: some View {
        VStack(alignment: .leading, spacing: PocketIonSpacing.s14) {
            PocketIonSectionEyebrow(lang.t("Source · optional", "来源 · 可选")) {
                if sourceKind != .noResource {
                    Button {
                        AntigravityHaptics.selection()
                        sourceKind = .noResource
                        selectedRepoId = ""
                        driveFolderURL = ""
                    } label: {
                        Text(lang.t("Clear", "清除"))
                            .pocketIonFont(.footnoteSemibold, maxPointSize: 15)
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                    }
                    .buttonStyle(.plain)
                    .accessibilityIdentifier("btn-clear-resource")
                }
            }

            PocketIonSheetNestedCard {
                Button {
                    AntigravityHaptics.selection()
                    withAnimation(AntigravityMotion.disclosure(reduceMotion: reduceMotion)) {
                        sourceKind = (sourceKind == .githubRepo) ? .noResource : .githubRepo
                    }
                } label: {
                    PocketIonListRow(
                        leading: .badge(systemName: "arrow.triangle.branch", slot: .neutral),
                        title: "GitHub",
                        subtitle: selectedRepoId.isEmpty
                            ? lang.t("Mount a repository", "挂载代码仓库")
                            : selectedRepoId,
                        subtitleIsMonospaced: !selectedRepoId.isEmpty
                    ) {
                        if sourceKind == .githubRepo {
                            Image(systemName: "checkmark")
                                .font(.system(size: PocketIonMetrics.IconSize.inline, weight: .bold))
                                .foregroundStyle(AntigravityTheme.inkReading)
                        }
                    }
                }
                .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.99, pressedOpacity: 0.82))
                .accessibilityIdentifier("source-card-github")

                PocketIonInsetDivider()

                Button {
                    AntigravityHaptics.selection()
                    withAnimation(AntigravityMotion.disclosure(reduceMotion: reduceMotion)) {
                        sourceKind = (sourceKind == .driveFolder) ? .noResource : .driveFolder
                    }
                } label: {
                    PocketIonListRow(
                        leading: .badge(systemName: "folder.fill", slot: .neutral),
                        title: "Google Drive",
                        subtitle: driveFolderURL.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
                            ? lang.t("Mount a Drive folder", "挂载 Drive 文件夹")
                            : driveFolderURL
                    ) {
                        if sourceKind == .driveFolder {
                            Image(systemName: "checkmark")
                                .font(.system(size: PocketIonMetrics.IconSize.inline, weight: .bold))
                                .foregroundStyle(AntigravityTheme.inkReading)
                        }
                    }
                }
                .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.99, pressedOpacity: 0.82))
                .accessibilityIdentifier("source-card-drive")
            }

            if sourceKind == .githubRepo {
                cloudGitHubPicker
            } else if sourceKind == .driveFolder {
                cloudDriveURLField
            }
        }
    }

    @ViewBuilder
    private var cloudGitHubPicker: some View {
        if repositories.isEmpty {
            PocketIonSheetNestedCard {
                PocketIonListRow(
                    leading: .bareSymbol(systemName: "arrow.triangle.branch", color: AntigravityTheme.inkSecondary),
                    title: lang.t("No GitHub repos connected", "暂未连接 GitHub 仓库")
                ) {
                    if let url = URL(string: "https://github.com/settings/installations") {
                        Link(lang.t("Configure", "去配置"), destination: url)
                            .pocketIonFont(.footnoteSemibold, maxPointSize: 15)
                            .foregroundStyle(PocketIonAccentSlot.ionBlue.textColor)
                    }
                }
            }
        } else {
            VStack(alignment: .leading, spacing: PocketIonSpacing.s8) {
                HStack(spacing: PocketIonSpacing.s8) {
                    Image(systemName: "magnifyingglass")
                        .font(.system(size: PocketIonMetrics.IconSize.inline + 1, weight: .medium))
                        .foregroundStyle(AntigravityTheme.inkMuted)
                    TextField(lang.t("Search repositories", "搜索仓库"), text: $repoSearchQuery)
                        .pocketIonFont(.subhead, maxPointSize: 18)
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .tint(AntigravityTheme.inkReading)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled(true)
                }
                .padding(.horizontal, PocketIonSpacing.s14)
                .frame(minHeight: PocketIonMetrics.minTouchTargetPt)
                .pocketIonGlassNestedSurface(.sheetNestedControl, in: Capsule())
                .accessibilityIdentifier("repo-search-input")

                let repoQuery = repoSearchQuery.trimmingCharacters(in: .whitespacesAndNewlines)
                let normalizedRepoQuery = repoQuery.lowercased()
                let visibleRepos = repositories.filter { repo in
                    normalizedRepoQuery.isEmpty || repo.fullName.lowercased().contains(normalizedRepoQuery)
                }

                PocketIonSheetNestedCard {
                    LazyVStack(spacing: 0) {
                        if visibleRepos.isEmpty {
                            Text(PocketIonWords.noMatches(repoQuery, lang))
                                .pocketIonFont(.footnote, maxPointSize: 16)
                                .foregroundStyle(AntigravityTheme.inkSecondary)
                                .padding(.horizontal, PocketIonSpacing.s16)
                                .frame(maxWidth: .infinity, minHeight: 48, alignment: .leading)
                        } else {
                            ForEach(Array(visibleRepos.enumerated()), id: \.element.id) { index, repo in
                                let isSelected = (selectedRepoId == repo.id)
                                Button {
                                    AntigravityHaptics.selection()
                                    if isSelected {
                                        selectedRepoId = ""
                                    } else {
                                        selectedRepoId = repo.id
                                        let currentTrimmed = projectName.trimmingCharacters(in: .whitespacesAndNewlines)
                                        if currentTrimmed.isEmpty || currentTrimmed == lastAutoFilledName {
                                            projectName = repo.defaultSlug
                                            lastAutoFilledName = repo.defaultSlug
                                        }
                                    }
                                } label: {
                                    PocketIonListRow(
                                        title: repo.fullName,
                                        subtitle: repo.metadata
                                    ) {
                                        if isSelected {
                                            Image(systemName: "checkmark")
                                                .font(.system(size: PocketIonMetrics.IconSize.inline, weight: .bold))
                                                .foregroundStyle(AntigravityTheme.inkReading)
                                        }
                                    }
                                }
                                .buttonStyle(.plain)
                                .accessibilityIdentifier(repo.accessibilityId)

                                if index < visibleRepos.count - 1 {
                                    PocketIonInsetDivider(leadingInset: PocketIonSpacing.s16)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private var cloudDriveURLField: some View {
        PocketIonSheetNestedCard(cornerRadius: PocketIonRadii.card) {
            TextField(
                lang.t("Google Drive folder link", "粘贴 Google Drive 文件夹链接"),
                text: $driveFolderURL
            )
            .pocketIonFont(.subhead, maxPointSize: 18)
            .foregroundStyle(AntigravityTheme.inkReading)
            .tint(AntigravityTheme.inkReading)
            .textInputAutocapitalization(.never)
            .autocorrectionDisabled(true)
            .padding(.horizontal, PocketIonSpacing.s16)
            .frame(minHeight: 48)
            .accessibilityIdentifier("input-drive-url")
        }
    }

    // MARK: - 4. Stacked Name Solid Card (Board 024: 13pt label + 16pt field)

    private var projectNameStackedCard: some View {
        PocketIonGroupedCard {
            VStack(alignment: .leading, spacing: PocketIonSpacing.s4) {
                Text(lang.t("Name", "名称"))
                    .pocketIonFont(.footnote, maxPointSize: 16)
                    .foregroundStyle(AntigravityTheme.inkSecondary)

                TextField(
                    derivedNameFromFolderPath.isEmpty
                        ? lang.t("Project name", "输入项目名称")
                        : derivedNameFromFolderPath,
                    text: $projectName
                )
                .pocketIonFont(.callout, maxPointSize: 20)
                .foregroundStyle(AntigravityTheme.inkReading)
                .tint(AntigravityTheme.inkReading)
                .textInputAutocapitalization(.never)
                .autocorrectionDisabled(true)
                .accessibilityIdentifier("input-project-name")
            }
            .padding(.horizontal, PocketIonSpacing.s16)
            .padding(.vertical, PocketIonSpacing.s10)
        }
        .overlay(
            RoundedRectangle(cornerRadius: PocketIonRadii.card, style: .continuous)
                .strokeBorder(AntigravityTheme.hairlineStrong, lineWidth: 1)
                .allowsHitTesting(false)
        )
    }

    // MARK: - 5. Pinned Bottom Monochrome CTA (Board 024: 50pt inverted monochrome capsule)

    private var pinnedSubmitBar: some View {
        PocketIonCapsuleButton(
            lang.t("Create project", "创建项目"),
            role: .prominent,
            size: .large,
            isFullWidth: true,
            accessibilityIdentifier: "btn-submit-create-project"
        ) {
            submitProject()
        }
        .disabled(!canSubmit)
        .padding(.horizontal, PocketIonSpacing.s16)
        .padding(.top, PocketIonSpacing.s12)
        .padding(.bottom, PocketIonSpacing.s16)
    }

    private func submitProject() {
        guard let activeTarget = effectiveRunsOn else { return }
        if !store.isVerificationMode {
            let isCloud = (activeTarget == .cloud)
            let chosenRepo = (isCloud && sourceKind == .githubRepo)
                ? store.availableGitHubRepos.first(where: { $0.id == selectedRepoId })
                : nil
            let trimmedDrive = driveFolderURL.trimmingCharacters(in: .whitespacesAndNewlines)
            let driveLinks = (isCloud && sourceKind == .driveFolder && !trimmedDrive.isEmpty)
                ? [trimmedDrive]
                : []
            _ = store.createNewProject(
                name: effectiveSubmittedName,
                runtime: activeTarget,
                source: isCloud ? sourceKind : .noResource,
                selectedRepo: chosenRepo,
                branchWorktree: "",
                targetHostId: isCloud ? nil : selectedOnlineHost?.instanceId,
                targetHostName: isCloud ? nil : selectedOnlineHost?.displayName,
                localFolderPath: isCloud ? "" : localFolderPath.trimmingCharacters(in: .whitespacesAndNewlines),
                driveResourceLinks: driveLinks
            )
        }
        onDismiss?()
    }
}
