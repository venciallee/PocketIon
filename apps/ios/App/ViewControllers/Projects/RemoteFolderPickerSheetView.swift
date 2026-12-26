import SwiftUI
import AntigravityData

/// Native iOS Remote Folder Picker sheet for `CreateProjectSheetView` (Board 025).
///
/// Mirrors Antigravity Browser's `InteractiveFolderPicker` (`GetLocalUserInfo` -> `ReadDir` ->
/// `StatUri` -> `CreateDirectory`) using PocketIon v2 glass-nested sheet cards (`r=22pt`),
/// Board 005 Neutral `34×28pt` folder badges, inverted active mono capsule breadcrumbs,
/// Emerald `Show hidden folders` toggle card, and monochrome `Use this folder` CTA.
/// Omits N+1 child folder/file counts because `ReadDir` does not return them.
public struct RemoteFolderPickerSheetView: View {
    @Bindable public var store: AntigravitySessionStore
    public var targetHostId: String?
    public var targetHostName: String
    public var initialPath: String
    public var onSelectFolder: (String) -> Void
    public var onDismiss: () -> Void

    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    private var lang: AppLanguage { store.appearancePreferences.language }

    @State private var currentPath: String = ""
    @State private var entries: [RemoteDirectoryEntry] = []
    /// The folder `entries` came from. Until the open one was read nobody can say that nothing is in it.
    @State private var entriesPath: String? = nil
    @State private var isLoading: Bool = true
    /// Why the folder could not be read. It stays while the same folder is read again.
    @State private var loadFailure: DiffLoadFailure? = nil
    @State private var hasReadAFolder: Bool = false
    @State private var isReadDirUnsupported: Bool = false
    @State private var showHiddenFolders: Bool = false

    @State private var isEditingPathManually: Bool = false
    @State private var manualPathInput: String = ""
    @State private var isResolvingManualPath: Bool = false

    @State private var showCreateFolderAlert: Bool = false
    @State private var newFolderNameInput: String = ""
    @State private var createFolderError: String? = nil
    @State private var isCreatingFolder: Bool = false

    @State private var pendingMissingPathToCreate: String? = nil

    public init(
        store: AntigravitySessionStore,
        targetHostId: String?,
        targetHostName: String,
        initialPath: String = "",
        onSelectFolder: @escaping (String) -> Void,
        onDismiss: @escaping () -> Void
    ) {
        self.store = store
        self.targetHostId = targetHostId
        self.targetHostName = targetHostName
        self.initialPath = initialPath
        self.onSelectFolder = onSelectFolder
        self.onDismiss = onDismiss
    }

    private var visibleEntries: [RemoteDirectoryEntry] {
        showHiddenFolders ? entries : entries.filter { !$0.isHidden }
    }

    private var hiddenCount: Int {
        entries.filter(\.isHidden).count
    }

    private var parentPath: String? {
        guard !currentPath.isEmpty else { return nil }
        return RemoteFolderPathUtils.parentPath(of: currentPath)
    }

    private var breadcrumbs: [RemotePathBreadcrumb] {
        guard !currentPath.isEmpty else { return [] }
        return RemoteFolderPathUtils.breadcrumbs(for: currentPath)
    }

    private var resolvedHostName: String {
        targetHostName.isEmpty ? lang.t("Desktop", "桌面设备") : targetHostName
    }

    public var body: some View {
        VStack(spacing: 0) {
            headerBar
                .padding(.top, PocketIonSpacing.s14)
                .padding(.bottom, PocketIonSpacing.s10)

            pathAndToolbarSection
                .padding(.horizontal, PocketIonSpacing.s16)
                .padding(.bottom, PocketIonSpacing.s10)

            directoryContentArea
                .frame(maxWidth: .infinity, maxHeight: .infinity)

            bottomConfirmBar
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
        .antigravityLiquidGlassSheetSurface(isNativeSheet: true)
        .task {
            await loadInitialDirectory()
        }
        .alert(
            lang.t("New folder", "新建文件夹"),
            isPresented: $showCreateFolderAlert
        ) {
            TextField(
                lang.t("Folder name", "文件夹名称"),
                text: $newFolderNameInput
            )
            .textInputAutocapitalization(.never)
            .autocorrectionDisabled(true)
            Button(lang.t("Cancel", "取消"), role: .cancel) {
                newFolderNameInput = ""
                createFolderError = nil
            }
            Button(lang.t("Create", "创建")) {
                let candidate = newFolderNameInput.trimmingCharacters(in: .whitespacesAndNewlines)
                Task {
                    await createSubfolder(named: candidate)
                }
            }
        } message: {
            Text(
                lang.t(
                    "Create a new folder inside \(currentPath.isEmpty ? "/" : currentPath).",
                    "将在 \(currentPath.isEmpty ? "/" : currentPath) 下创建新文件夹。"
                )
            )
        }
        .alert(
            lang.t("Create folder?", "创建该目录？"),
            isPresented: Binding(
                get: { pendingMissingPathToCreate != nil },
                set: { if !$0 { pendingMissingPathToCreate = nil } }
            )
        ) {
            Button(lang.t("Cancel", "取消"), role: .cancel) {
                pendingMissingPathToCreate = nil
            }
            Button(lang.t("Create & Select", "创建并选择")) {
                if let path = pendingMissingPathToCreate {
                    pendingMissingPathToCreate = nil
                    Task {
                        await createAndSelectPath(path)
                    }
                }
            }
        } message: {
            if let path = pendingMissingPathToCreate {
                let name = RemoteFolderPathUtils.basename(of: path)
                Text(
                    lang.t(
                        "The folder \"\(name)\" does not exist at \(path). Create it now?",
                        "目录「\(name)」不存在（\(path)），是否立即创建？"
                    )
                )
            }
        }
    }

    // MARK: - Header Bar (Board 025: 40×40 circular Back + "Choose folder" + 40×40 circular Close)

    private var headerBar: some View {
        PocketIonSheetHeaderBar(
            title: lang.t("Choose folder", "选择目录"),
            horizontalPadding: PocketIonSpacing.s16,
            leading: {
                PocketIonSheetNestedIconButton(
                    systemImage: "chevron.left",
                    diameter: 40,
                    iconSize: 15,
                    iconWeight: .semibold,
                    accessibilityLabel: parentPath != nil
                        ? lang.t("Parent folder", "上一级目录")
                        : lang.t("Back", "返回"),
                    accessibilityIdentifier: "btn-back-folder-picker"
                ) {
                    if let parent = parentPath {
                        Task { await loadDirectory(path: parent) }
                    } else {
                        onDismiss()
                    }
                }
            },
            trailing: {
                PocketIonSheetNestedIconButton(
                    systemImage: "xmark",
                    diameter: 40,
                    iconSize: 15,
                    iconWeight: .bold,
                    accessibilityLabel: lang.t("Close", "关闭"),
                    accessibilityIdentifier: "btn-cancel-folder-picker"
                ) {
                    onDismiss()
                }
            }
        )
    }

    // MARK: - Breadcrumbs & Manual Path Bar (Board 025: 30pt mono capsules, inverted active pill)

    private var pathAndToolbarSection: some View {
        VStack(alignment: .leading, spacing: PocketIonSpacing.s8) {
            if isEditingPathManually {
                HStack(spacing: PocketIonSpacing.s8) {
                    TextField(
                        lang.t("/path/to/folder", "输入目录绝对路径"),
                        text: $manualPathInput
                    )
                    .pocketIonFont(.monoRegular, maxPointSize: 16)
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .tint(AntigravityTheme.inkReading)
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled(true)
                    .submitLabel(.go)
                    .onSubmit {
                        Task { await navigateOrValidateManualPath() }
                    }
                    .accessibilityIdentifier("input-folder-picker-manual-path")

                    Button {
                        Task { await navigateOrValidateManualPath() }
                    } label: {
                        // The ring takes the place of the word and the button keeps its size.
                        Text(lang.t("Go", "前往"))
                            .pocketIonFont(.chrome, maxPointSize: 16)
                            .foregroundStyle(AntigravityTheme.inkReading)
                            .pocketIonRingInPlace(isLoading: isResolvingManualPath)
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel(lang.t("Go", "前往"))
                    .accessibilityValue(isResolvingManualPath ? PocketIonWords.working(lang) : "")
                    .disabled(manualPathInput.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty || isResolvingManualPath)
                    .accessibilityIdentifier("btn-folder-picker-go")

                    if !isReadDirUnsupported {
                        Button {
                            AntigravityHaptics.selection()
                            isEditingPathManually = false
                        } label: {
                            Image(systemName: "xmark.circle.fill")
                                .font(.system(size: 16))
                                .foregroundStyle(AntigravityTheme.inkMuted)
                        }
                        .buttonStyle(.plain)
                    }
                }
                .padding(.horizontal, PocketIonSpacing.s14)
                .frame(minHeight: PocketIonMetrics.minTouchTargetPt)
                .pocketIonGlassNestedSurface(.sheetNestedControl, in: Capsule())
            } else {
                HStack(spacing: PocketIonSpacing.s8) {
                    ScrollViewReader { proxy in
                        ScrollView(.horizontal, showsIndicators: false) {
                            HStack(spacing: PocketIonSpacing.s4) {
                                ForEach(Array(breadcrumbs.enumerated()), id: \.element.id) { idx, crumb in
                                    if idx > 0 {
                                        Image(systemName: "chevron.right")
                                            .font(.system(size: 10, weight: .semibold))
                                            .foregroundStyle(AntigravityTheme.inkMuted)
                                            .accessibilityHidden(true)
                                    }
                                    let isLast = (idx == breadcrumbs.count - 1)
                                    Button {
                                        guard !isLast else { return }
                                        AntigravityHaptics.selection()
                                        Task { await loadDirectory(path: crumb.path) }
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
                                    .accessibilityIdentifier("breadcrumb-\(idx)")
                                }
                            }
                            .padding(.vertical, PocketIonSpacing.s2)
                        }
                        .onChange(of: currentPath) { _, newValue in
                            if let lastId = RemoteFolderPathUtils.breadcrumbs(for: newValue).last?.id {
                                withAnimation(AntigravityMotion.disclosure(reduceMotion: reduceMotion)) {
                                    proxy.scrollTo(lastId, anchor: .trailing)
                                }
                            }
                        }
                    }

                    HStack(spacing: PocketIonSpacing.s6) {
                        Button {
                            AntigravityHaptics.selection()
                            newFolderNameInput = ""
                            createFolderError = nil
                            showCreateFolderAlert = true
                        } label: {
                            Image(systemName: "folder.badge.plus")
                                .font(.system(size: 14, weight: .semibold))
                                .foregroundStyle(
                                    (currentPath.isEmpty || isReadDirUnsupported || isCreatingFolder)
                                        ? AntigravityTheme.inkMuted
                                        : AntigravityTheme.inkReading
                                )
                                .frame(width: 34, height: 34)
                                .pocketIonGlassNestedSurface(.sheetNestedControl, in: Circle())
                                .contentShape(Circle())
                        }
                        .buttonStyle(.plain)
                        .disabled(currentPath.isEmpty || isReadDirUnsupported || isCreatingFolder)
                        .accessibilityLabel(lang.t("New folder", "新建文件夹"))
                        .accessibilityIdentifier("btn-new-folder")

                        Button {
                            AntigravityHaptics.selection()
                            manualPathInput = currentPath
                            isEditingPathManually = true
                        } label: {
                            Image(systemName: "pencil")
                                .font(.system(size: 13.5, weight: .semibold))
                                .foregroundStyle(AntigravityTheme.inkSecondary)
                                .frame(width: 34, height: 34)
                                .pocketIonGlassNestedSurface(.sheetNestedControl, in: Circle())
                                .contentShape(Circle())
                        }
                        .buttonStyle(.plain)
                        .accessibilityLabel(lang.t("Enter path manually", "手动输入路径"))
                        .accessibilityIdentifier("btn-manual-path-toggle")
                    }
                }
            }

            if let createFolderError {
                Text(createFolderError)
                    .pocketIonFont(.caption1, maxPointSize: 15)
                    .foregroundStyle(PocketIonAccentSlot.coral.textColor)
                    .fixedSize(horizontal: false, vertical: true)
                    .accessibilityIdentifier("folder-picker-inline-error")
            }
        }
    }

    // MARK: - Directory List Area (Board 025: r=22 nested card + dedicated Show hidden folders card)

    private var directoryContentArea: some View {
        PocketIonLoadingContent(
            isLoading: isLoading && loadFailure == nil,
            atOnce: !hasReadAFolder,
            says: PocketIonWords.connectingTo(resolvedHostName, lang),
            wayOut: (PocketIonWords.retry(lang), readFolderAgain)
        ) {
            PocketIonSheetNestedCard {
                PocketIonSkeletonListCard(
                    label: lang.t("folders", "文件夹"),
                    lines: 1,
                    hasLead: true,
                    isInBox: false
                )
            }
            .padding(.horizontal, PocketIonSpacing.s16)
            .padding(.top, PocketIonSpacing.s4)
        } content: {
            if let loadFailure {
                failedCard(loadFailure)
            } else {
                folderList
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
    }

    private func failedCard(_ failure: DiffLoadFailure) -> some View {
        let what = lang.t("open this folder", "打开这个文件夹")
        return Group {
            if failure.kind == .unsupported {
                PocketIonStateCard(
                    title: PocketIonWords.couldnt(what, lang),
                    message: failure.detail,
                    actionTitle: lang.t("Enter path manually", "手动输入路径"),
                    place: .sheet
                ) {
                    manualPathInput = currentPath
                    isEditingPathManually = true
                }
            } else {
                LoadFailedCard(
                    store: store,
                    content: PageContent.of(
                        hasContent: false,
                        answered: false,
                        offline: isComputerOffline,
                        failure: failure.listFailure ?? SheetListFailure(kind: .noAnswer)
                    ),
                    computer: resolvedHostName,
                    what: what,
                    failure: failure.listFailure,
                    place: .sheet,
                    isWorking: isLoading,
                    onRetry: readFolderAgain
                )
            }
        }
        .accessibilityIdentifier("folder-picker-error-state")
    }

    private var isComputerOffline: Bool {
        store.hasPairedBackend
            && !store.isConnectingNow
            && !store.isLocalHostOnline(instanceId: targetHostId, hostname: targetHostName)
    }

    private var folderList: some View {
        ScrollView(.vertical, showsIndicators: false) {
            VStack(spacing: PocketIonSpacing.s12) {
                PocketIonSheetNestedCard {
                    LazyVStack(spacing: 0) {
                        if let parent = parentPath {
                            Button {
                                AntigravityHaptics.selection()
                                Task { await loadDirectory(path: parent) }
                            } label: {
                                PocketIonListRow(
                                    leading: .badge(systemName: "arrow.up.left", slot: .neutral),
                                    title: "..",
                                    subtitle: lang.t("Parent folder", "上一级目录")
                                )
                            }
                            .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.99, pressedOpacity: 0.82))
                            .accessibilityIdentifier("row-parent-folder")

                            if !visibleEntries.isEmpty {
                                PocketIonInsetDivider()
                            }
                        }

                        if visibleEntries.isEmpty {
                            if entriesPath == currentPath { noFoldersCard }
                        } else {
                            ForEach(Array(visibleEntries.enumerated()), id: \.element.id) { index, entry in
                                Button {
                                    AntigravityHaptics.selection()
                                    Task { await loadDirectory(path: entry.path) }
                                } label: {
                                    PocketIonListRow(
                                        leading: .badge(systemName: "folder.fill", slot: .neutral),
                                        title: entry.name,
                                        titleColor: entry.isHidden
                                            ? AntigravityTheme.inkSecondary
                                            : AntigravityTheme.inkReading,
                                        showsChevron: true
                                    )
                                }
                                .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.99, pressedOpacity: 0.82))
                                .accessibilityIdentifier("folder-row-\(entry.name)")

                                if index < visibleEntries.count - 1 {
                                    PocketIonInsetDivider()
                                }
                            }
                        }
                    }
                }

                // Board 025: Dedicated "Show hidden folders" toggle card with Emerald switch
                PocketIonSheetNestedCard {
                    PocketIonListRow(
                        leading: .badge(systemName: showHiddenFolders ? "eye.fill" : "eye.slash.fill", slot: .neutral),
                        title: lang.t("Show hidden folders", "显示隐藏文件夹"),
                        subtitle: hiddenCount > 0
                            ? lang.t("\(hiddenCount) hidden in this folder", "当前目录含 \(hiddenCount) 个隐藏项")
                            : nil
                    ) {
                        Toggle("", isOn: Binding(
                            get: { showHiddenFolders },
                            set: { next in
                                AntigravityHaptics.selection()
                                showHiddenFolders = next
                            }
                        ))
                        .labelsHidden()
                        .tint(AntigravityTheme.switchOn)
                        .accessibilityIdentifier("btn-toggle-hidden-folders")
                    }
                }
            }
            .padding(.horizontal, PocketIonSpacing.s16)
            .padding(.top, PocketIonSpacing.s4)
            .padding(.bottom, PocketIonSpacing.s20)
        }
        .antigravitySoftVerticalScrollEdges()
    }

    private var noFoldersCard: some View {
        PocketIonStateCard(
            title: lang.t("No subfolders here", "这里没有子文件夹"),
            message: hiddenCount > 0
                ? lang.t("\(hiddenCount) hidden in this folder", "当前文件夹中有 \(hiddenCount) 个隐藏项")
                : PocketIonWords.folderItselfCanBeUsed(lang),
            actionTitle: hiddenCount > 0 ? lang.t("Show hidden folders", "显示隐藏文件夹") : nil,
            place: .sheet
        ) {
            showHiddenFolders = true
        }
        .padding(.vertical, PocketIonSpacing.s32)
        .accessibilityIdentifier("folder-picker-empty-state")
    }

    // MARK: - Sticky Bottom Confirm Bar (Board 025: host · path + monochrome "Use this folder")

    private var bottomConfirmBar: some View {
        let canConfirmCurrent = !currentPath.isEmpty && !isLoading && loadFailure == nil
        let manualTrimmed = manualPathInput.trimmingCharacters(in: .whitespacesAndNewlines)
        let canConfirmManual = isEditingPathManually && !manualTrimmed.isEmpty && !isResolvingManualPath
        let enabled = canConfirmCurrent || canConfirmManual
        let shownPath = isEditingPathManually && !manualTrimmed.isEmpty
            ? manualTrimmed
            : (currentPath.isEmpty ? "/" : currentPath)

        return VStack(spacing: 0) {
            Rectangle()
                .fill(AntigravityTheme.subtleDivider)
                .frame(height: 1)

            VStack(alignment: .leading, spacing: PocketIonSpacing.s10) {
                Text("\(resolvedHostName) · \(shownPath)")
                    .pocketIonFont(.footnote, maxPointSize: 15)
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .lineLimit(1)
                    .truncationMode(.middle)
                    .frame(maxWidth: .infinity, alignment: .center)

                PocketIonCapsuleButton(
                    lang.t("Use this folder", "使用此文件夹"),
                    role: .prominent,
                    size: .large,
                    isFullWidth: true,
                    accessibilityIdentifier: "btn-confirm-select-folder"
                ) {
                    if isEditingPathManually && !manualTrimmed.isEmpty && manualTrimmed != currentPath {
                        Task { await confirmManualPath(manualTrimmed) }
                    } else if !currentPath.isEmpty {
                        onSelectFolder(currentPath)
                    }
                }
                .disabled(!enabled)
            }
            .padding(.horizontal, PocketIonSpacing.s16)
            .padding(.top, PocketIonSpacing.s10)
            .padding(.bottom, PocketIonSpacing.s16)
        }
    }

    // MARK: - Async Directory Operations

    @MainActor
    private func loadInitialDirectory() async {
        isLoading = true
        loadFailure = nil
        isReadDirUnsupported = false
        createFolderError = nil

        let trimmedInitial = initialPath.trimmingCharacters(in: .whitespacesAndNewlines)
        let startPath: String
        if !trimmedInitial.isEmpty {
            startPath = RemoteFolderPathUtils.normalizeDisplayPath(trimmedInitial)
        } else {
            do {
                startPath = try await store.fetchRemoteHomeDirectory(targetHostId: targetHostId)
            } catch {
                startPath = "/"
            }
        }
        await loadDirectory(path: startPath)
    }

    @MainActor
    private func loadDirectory(path: String) async {
        let normalized = RemoteFolderPathUtils.normalizeDisplayPath(path)
        if normalized != currentPath { loadFailure = nil }
        currentPath = normalized
        manualPathInput = normalized
        isLoading = true
        createFolderError = nil

        do {
            let loaded = try await store.readRemoteDirectory(path: normalized, targetHostId: targetHostId)
            // Another folder was opened in the meantime: its own answer counts.
            guard normalized == currentPath else { return }
            entries = loaded
            entriesPath = normalized
            loadFailure = nil
            isReadDirUnsupported = false
            hasReadAFolder = true
            isLoading = false
        } catch {
            guard normalized == currentPath else { return }
            entries = []
            entriesPath = nil
            isLoading = false
            if isUnsupportedCapabilityError(error) {
                isReadDirUnsupported = true
                isEditingPathManually = true
                loadFailure = DiffLoadFailure(
                    kind: .unsupported,
                    detail: lang.t(
                        "\(resolvedHostName) can’t list its folders. Type the path instead.",
                        "\(resolvedHostName) 不支持浏览文件夹，请直接输入路径。"
                    )
                )
            } else {
                loadFailure = DiffLoadFailure.from(error, unsupportedMessage: "", channel: store.connectionChannel(of: targetHostId))
            }
        }
    }

    private func readFolderAgain() {
        isLoading = true
        Task {
            store.askAgainNow(instanceId: targetHostId)
            if isComputerOffline { await store.reconnectNow(userInitiated: true) }
            if currentPath.isEmpty {
                await loadInitialDirectory()
            } else {
                await loadDirectory(path: currentPath)
            }
        }
    }

    @MainActor
    private func navigateOrValidateManualPath() async {
        let trimmed = manualPathInput.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return }
        if isReadDirUnsupported {
            onSelectFolder(RemoteFolderPathUtils.normalizeDisplayPath(trimmed))
            return
        }
        let normalized = RemoteFolderPathUtils.normalizeDisplayPath(trimmed)
        isResolvingManualPath = true
        createFolderError = nil
        defer { isResolvingManualPath = false }

        do {
            let stat = try await store.resolveRemotePathStat(path: normalized, targetHostId: targetHostId)
            if stat.exists {
                if stat.isDirectory {
                    isEditingPathManually = false
                    await loadDirectory(path: stat.path)
                } else {
                    createFolderError = lang.t(
                        "A file already exists at \(stat.path).",
                        "该路径已存在同名文件：\(stat.path)。"
                    )
                }
            } else {
                pendingMissingPathToCreate = normalized
            }
        } catch {
            isEditingPathManually = false
            await loadDirectory(path: normalized)
        }
    }

    @MainActor
    private func confirmManualPath(_ rawPath: String) async {
        let normalized = RemoteFolderPathUtils.normalizeDisplayPath(rawPath)
        if isReadDirUnsupported {
            onSelectFolder(normalized)
            return
        }
        isResolvingManualPath = true
        createFolderError = nil
        defer { isResolvingManualPath = false }

        do {
            let stat = try await store.resolveRemotePathStat(path: normalized, targetHostId: targetHostId)
            if stat.exists {
                if stat.isDirectory {
                    onSelectFolder(stat.path)
                } else {
                    createFolderError = lang.t(
                        "A file already exists at \(stat.path).",
                        "该路径已存在同名文件：\(stat.path)。"
                    )
                }
            } else {
                pendingMissingPathToCreate = normalized
            }
        } catch {
            createFolderError = ProtocolCompatibilityEngine.formatUserFacingRpcError(error)
        }
    }

    @MainActor
    private func createSubfolder(named rawName: String) async {
        if let validationError = RemoteFolderPathUtils.validateFolderName(rawName) {
            createFolderError = validationError
            return
        }
        let targetPath = RemoteFolderPathUtils.joinChildPath(
            parent: currentPath.isEmpty ? "/" : currentPath,
            childName: rawName
        )
        isCreatingFolder = true
        createFolderError = nil
        defer { isCreatingFolder = false }

        do {
            let created = try await store.createRemoteDirectory(path: targetPath, targetHostId: targetHostId)
            AntigravityHaptics.selection()
            await loadDirectory(path: created)
        } catch {
            createFolderError = ProtocolCompatibilityEngine.formatUserFacingRpcError(error)
        }
    }

    @MainActor
    private func createAndSelectPath(_ targetPath: String) async {
        isCreatingFolder = true
        createFolderError = nil
        defer { isCreatingFolder = false }

        do {
            let created = try await store.createRemoteDirectory(path: targetPath, targetHostId: targetHostId)
            AntigravityHaptics.selection()
            onSelectFolder(created)
        } catch {
            createFolderError = ProtocolCompatibilityEngine.formatUserFacingRpcError(error)
        }
    }

    private func isUnsupportedCapabilityError(_ error: Error) -> Bool {
        if case let AntigravityRPCError.httpError(code, body) = error {
            return ProtocolCompatibilityEngine.isMethodUnimplementedResponse(statusCode: code, body: body)
        }
        let lower = error.localizedDescription.lowercased()
        return lower.contains("unimplemented")
            || lower.contains("unknown method")
            || lower.contains("method not found")
            || lower.contains("not supported")
    }
}
