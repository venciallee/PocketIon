import SwiftUI
import AntigravityData

/// New project as a sheet of its own. The folder opens inside it. Home's Project sheet has the same two pages.
public struct CreateProjectSheetView: View {
    @Bindable public var store: AntigravitySessionStore
    public var onDismiss: (() -> Void)?

    @State private var path: [RemoteFolderRequest] = []
    @State private var pickedFolder: String?

    public init(store: AntigravitySessionStore, onDismiss: (() -> Void)? = nil) {
        self.store = store
        self.onDismiss = onDismiss
    }

    public var body: some View {
        PocketIonSheetStack(path: $path) {
            NewProjectPage(
                store: store,
                wayOut: .cancel,
                pickedFolder: $pickedFolder,
                onChooseFolder: { path.append($0) },
                onDismiss: { onDismiss?() }
            )
        } destination: { request in
            RemoteFolderPickerPage(store: store, request: request) { folder in
                pickedFolder = folder
                path.removeLast()
            }
        }
    }
}

/// State `UE05_CREATE_PROJECT` (Board 024): the New project form, a page of a sheet.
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
struct NewProjectPage: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Bindable var store: AntigravitySessionStore
    let wayOut: PocketIonSheetWayOut
    /// Set by the folder page when it goes back.
    @Binding var pickedFolder: String?
    let onChooseFolder: (RemoteFolderRequest) -> Void
    let onDismiss: () -> Void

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

    /// Something typed that closing would lose.
    private var isDirty: Bool {
        let name = projectName.trimmingCharacters(in: .whitespacesAndNewlines)
        return (!name.isEmpty && name != lastAutoFilledName)
            || !localFolderPath.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            || !driveFolderURL.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
    }

    init(
        store: AntigravitySessionStore,
        wayOut: PocketIonSheetWayOut,
        pickedFolder: Binding<String?>,
        onChooseFolder: @escaping (RemoteFolderRequest) -> Void,
        onDismiss: @escaping () -> Void
    ) {
        self.store = store
        self.wayOut = wayOut
        self._pickedFolder = pickedFolder
        self.onChooseFolder = onChooseFolder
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

    var body: some View {
        PocketIonModalSheet(
            .form,
            header: .title(PocketIonWords.newProject(lang), wayOut: wayOut),
            action: .init(lang.t("Create", "创建"), isEnabled: canSubmit) { submitProject() },
            isDirty: isDirty,
            identifiers: .init(cancel: "btn-cancel-project", action: "btn-submit-create-project"),
            onClose: onDismiss
        ) {
            formContent
        }
        .accessibilityIdentifier("create-project-page")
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
        .onChange(of: pickedFolder) { _, picked in
            if let picked { take(folder: picked) }
        }
    }

    private func chooseFolder() {
        onChooseFolder(
            RemoteFolderRequest(
                hostId: selectedOnlineHost?.instanceId,
                hostName: selectedOnlineHost?.displayName ?? "",
                path: localFolderPath,
                keepsTypedText: isDirty
            )
        )
    }

    private func take(folder: String) {
        localFolderPath = folder
        let derived = RemoteFolderPathUtils.basename(of: folder)
        let currentTrimmed = projectName.trimmingCharacters(in: .whitespacesAndNewlines)
        if !derived.isEmpty && derived != "/" && (currentTrimmed.isEmpty || currentTrimmed == lastAutoFilledName) {
            projectName = derived
            lastAutoFilledName = derived
        }
        pickedFolder = nil
    }

    private var formContent: some View {
        VStack(alignment: .leading, spacing: PocketIonSpacing.sectionGap) {
            runsOnSection

            if let activeTarget = effectiveRunsOn {
                if activeTarget == .cloud {
                    VStack(alignment: .leading, spacing: PocketIonSpacing.sectionGap) {
                        cloudSourceSection
                        projectNameStackedCard
                    }
                    .transition(.opacity)
                } else {
                    VStack(alignment: .leading, spacing: PocketIonSpacing.sectionGap) {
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

    // MARK: - Where it runs

    private var runsOnSection: some View {
        let resolution = targetResolution
        let activeTarget = effectiveRunsOn

        return VStack(alignment: .leading, spacing: PocketIonSpacing.s8) {
            PocketIonSectionEyebrow(lang.t("Runs on", "运行环境"))

            if !resolution.hasAnyAvailableTarget {
                PocketIonStateCard(
                    title: lang.t("No computer is online", "没有在线的电脑"),
                    message: lang.t("Turn one on, or sign in to Cloud.", "请打开一台电脑，或登录云端。"),
                    place: .sheet
                )
                .accessibilityIdentifier("banner-no-online-targets")
            } else if resolution.onlineHosts.isEmpty {
                PocketIonSheetSection {
                    PocketIonListRow(
                        leading: .badge(systemName: "cloud.fill", slot: .ionBlue),
                        title: PocketIonWords.cloud(lang),
                        subtitle: lang.t("Online · No computer online", "在线 · 没有在线的电脑"),
                        subtitleDot: .emerald
                    )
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
                .padding(PocketIonSpacing.s2)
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
            AntigravityHaptics.changed()
            action()
        } label: {
            Text(title)
                .pocketIonFont(.footnote, maxPointSize: 16)
                .fontWeight(isSelected ? .semibold : .medium)
                .foregroundStyle(isSelected ? AntigravityTheme.inkReading : AntigravityTheme.inkSecondary)
                .lineLimit(1)
                .truncationMode(.tail)
                .padding(.horizontal, PocketIonSpacing.s12)
                .frame(maxWidth: .infinity)
                .frame(minHeight: PocketIonSpec.Button.chip)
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

    // MARK: - A folder on the computer

    private var desktopSourceSection: some View {
        let hostName = selectedOnlineHost?.displayName
        let trimmedFolder = localFolderPath.trimmingCharacters(in: .whitespacesAndNewlines)

        return VStack(alignment: .leading, spacing: PocketIonSpacing.s8) {
            PocketIonSectionEyebrow(lang.t("Source", "来源"))

            PocketIonSheetSection {
                if targetResolution.canSwitchLocalHosts {
                    Menu {
                        ForEach(targetResolution.onlineHosts) { host in
                            Button {
                                if host.instanceId != selectedOnlineHost?.instanceId { AntigravityHaptics.changed() }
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

                }

                Button {
                    chooseFolder()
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
                .buttonStyle(.pocketIonRow)
                .accessibilityIdentifier("btn-browse-folder")

                HStack(spacing: PocketIonSpacing.s8) {
                    let placeholder = PocketIonComputerWords.fill(
                        lang.t("/path/to/folder on {name}", "{name} 上的文件夹完整路径"),
                        hostName,
                        lang
                    )
                    TextField(
                        placeholder,
                        text: $localFolderPath,
                        prompt: Text(placeholder).foregroundStyle(AntigravityTheme.inkMuted)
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
                .pocketIonSheetRow(lines: 1, hasIcon: false)
            }
        }
    }

    // MARK: - What Cloud starts from

    private var cloudSourceSection: some View {
        VStack(alignment: .leading, spacing: PocketIonSpacing.s8) {
            PocketIonSectionEyebrow(PocketIonWords.sourceOptional(lang)) {
                if sourceKind != .noResource {
                    Button {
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

            PocketIonSheetSection {
                Button {
                    AntigravityHaptics.changed()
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
                .buttonStyle(.pocketIonRow)
                .accessibilityIdentifier("source-card-github")

                Button {
                    AntigravityHaptics.changed()
                    withAnimation(AntigravityMotion.disclosure(reduceMotion: reduceMotion)) {
                        sourceKind = (sourceKind == .driveFolder) ? .noResource : .driveFolder
                    }
                } label: {
                    PocketIonListRow(
                        leading: .badge(systemName: "folder.fill", slot: .neutral),
                        title: "Google Drive",
                        subtitle: driveFolderURL.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
                            ? PocketIonWords.mountDrive(lang)
                            : driveFolderURL
                    ) {
                        if sourceKind == .driveFolder {
                            Image(systemName: "checkmark")
                                .font(.system(size: PocketIonMetrics.IconSize.inline, weight: .bold))
                                .foregroundStyle(AntigravityTheme.inkReading)
                        }
                    }
                }
                .buttonStyle(.pocketIonRow)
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
            PocketIonSheetSection {
                PocketIonListRow(
                    leading: .bareSymbol(systemName: "arrow.triangle.branch", color: AntigravityTheme.inkSecondary),
                    title: PocketIonWords.noRepositories(lang)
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
                    let placeholder = lang.t("Search repositories", "搜索仓库")
                    TextField(
                        placeholder,
                        text: $repoSearchQuery,
                        prompt: Text(placeholder).foregroundStyle(AntigravityTheme.inkMuted)
                    )
                        .pocketIonFont(.subhead, maxPointSize: 18)
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .tint(AntigravityTheme.inkReading)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled(true)
                }
                .padding(.horizontal, PocketIonSpacing.s16)
                .frame(minHeight: PocketIonMetrics.minTouchTargetPt)
                .pocketIonGlassNestedSurface(.sheetNestedControl, in: Capsule())
                .accessibilityIdentifier("repo-search-input")

                let repoQuery = repoSearchQuery.trimmingCharacters(in: .whitespacesAndNewlines)
                let normalizedRepoQuery = repoQuery.lowercased()
                let visibleRepos = repositories.filter { repo in
                    normalizedRepoQuery.isEmpty || repo.fullName.lowercased().contains(normalizedRepoQuery)
                }

                PocketIonSheetSection {
                    Group {
                        if visibleRepos.isEmpty {
                            Text(PocketIonWords.noMatches(repoQuery, lang))
                                .pocketIonFont(.footnote, maxPointSize: PocketIonRowText.subtitle)
                                .foregroundStyle(AntigravityTheme.inkSecondary)
                                .frame(maxWidth: .infinity, alignment: .leading)
                                .pocketIonSheetRow(lines: 1, hasIcon: false)
                        } else {
                            ForEach(visibleRepos) { repo in
                                let isSelected = (selectedRepoId == repo.id)
                                Button {
                                    AntigravityHaptics.changed()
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
                            }
                        }
                    }
                }
            }
        }
    }

    private var cloudDriveURLField: some View {
        let placeholder = lang.t("Google Drive folder link", "Google Drive 文件夹链接")
        return PocketIonSheetSection {
            TextField(
                placeholder,
                text: $driveFolderURL,
                prompt: Text(placeholder).foregroundStyle(AntigravityTheme.inkMuted)
            )
            .pocketIonFont(.subhead, maxPointSize: 18)
            .foregroundStyle(AntigravityTheme.inkReading)
            .tint(AntigravityTheme.inkReading)
            .textInputAutocapitalization(.never)
            .autocorrectionDisabled(true)
            .accessibilityIdentifier("input-drive-url")
            .pocketIonSheetRow(lines: 1, hasIcon: false)
        }
    }

    // MARK: - Name

    private var projectNameStackedCard: some View {
        PocketIonSheetSection {
            VStack(alignment: .leading, spacing: PocketIonSpacing.s4) {
                Text(lang.t("Name", "名称"))
                    .pocketIonFont(.footnote, maxPointSize: PocketIonRowText.subtitle)
                    .foregroundStyle(AntigravityTheme.inkSecondary)

                let placeholder = derivedNameFromFolderPath.isEmpty
                    ? lang.t("Project name", "项目名称")
                    : derivedNameFromFolderPath
                TextField(
                    placeholder,
                    text: $projectName,
                    prompt: Text(placeholder).foregroundStyle(AntigravityTheme.inkMuted)
                )
                .pocketIonFont(.callout, maxPointSize: 20)
                .foregroundStyle(AntigravityTheme.inkReading)
                .tint(AntigravityTheme.inkReading)
                .textInputAutocapitalization(.never)
                .autocorrectionDisabled(true)
                .accessibilityIdentifier("input-project-name")
            }
            .pocketIonSheetRow(hasIcon: false)
        }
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
        onDismiss()
    }
}
