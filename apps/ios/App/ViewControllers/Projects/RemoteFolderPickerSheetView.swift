import SwiftUI
import AntigravityData

/// Which computer to look at, and where to start.
struct RemoteFolderRequest: Hashable {
    let hostId: String?
    /// As the computer calls itself. Empty when it isn't known.
    let hostName: String
    let path: String
    /// Something typed in the form below. A swipe down on this page would lose it too.
    let keepsTypedText: Bool
}

/// The folder page of New project (Board 025). It opens inside the same sheet; Back returns to the form.
///
/// Mirrors Antigravity Browser's `InteractiveFolderPicker` (`GetLocalUserInfo` -> `ReadDir` ->
/// `StatUri` -> `CreateDirectory`).
/// Omits N+1 child folder/file counts because `ReadDir` does not return them.
struct RemoteFolderPickerPage: View {
    @Bindable var store: AntigravitySessionStore
    let request: RemoteFolderRequest
    let onSelectFolder: (String) -> Void

    private var targetHostId: String? { request.hostId }
    private var targetHostName: String { request.hostName }

    private var lang: AppLanguage { store.appearancePreferences.language }

    @State private var currentPath: String = ""
    @State private var entries: [RemoteDirectoryEntry] = []
    /// A folder was read. Its rows stay while the next one is on its way, and when that one can't be read.
    @State private var hasRead: Bool = false
    @State private var isLoading: Bool = true
    /// Grey rows only when the answer takes a moment.
    @State private var showsGrey: Bool = false
    @State private var failure: SheetListFailure? = nil
    /// The folder on its way, or the one that couldn't be read.
    @State private var wantedPath: String = ""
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
        PocketIonComputerWords.label(targetHostName, lang)
    }

    private var listState: SheetListState {
        .of(
            hasRows: hasRead && !showsGrey && (parentPath != nil || !visibleEntries.isEmpty || hiddenCount > 0),
            isLoading: isLoading,
            isOffline: false,
            failure: failure,
            what: lang.t("load folders", "加载文件夹"),
            computer: targetHostName,
            language: lang,
            isPhoneOffline: !store.isDeviceNetworkReachable && !store.isVerificationMode
        )
    }

    private var state: PocketIonSheetState {
        // Without a list the path can still be typed.
        if isReadDirUnsupported || (listState.body == .loading && !showsGrey) { return .content }
        return PocketIonSheetState(
            listState.body,
            empty: (lang.t("No folders here", "这里没有文件夹"), lang.t("You can still use this folder.", "你仍可以使用此文件夹。")),
            retry: retry
        )
    }

    private var lastRow: PocketIonSheetLastRow? {
        if isReadDirUnsupported {
            return .note(lang.t(
                "This version of Antigravity can’t browse folders. Enter a path above.",
                "这个版本的 Antigravity 暂不支持浏览文件夹，请在上方输入路径。"
            ))
        }
        if let row = PocketIonSheetLastRow(listState.lastRow, retry: retry) { return row }
        return hasRead && !isLoading && visibleEntries.isEmpty
            ? .note(lang.t("No folders here", "这里没有文件夹"))
            : nil
    }

    private func retry() {
        AntigravityHaptics.selection()
        Task {
            if wantedPath.isEmpty { await loadInitialDirectory() } else { await loadDirectory(path: wantedPath) }
        }
    }

    var body: some View {
        PocketIonModalSheet(
            .form,
            header: .title(lang.t("Choose folder", "选择文件夹"), wayOut: .back),
            state: state,
            isDirty: request.keepsTypedText,
            skeleton: .init(lang.t("folders", "文件夹"), showsSecondLine: false),
            lastRow: lastRow,
            identifiers: .init(
                back: "btn-back-folder-picker",
                empty: "folder-picker-empty-state",
                failed: "folder-picker-error-state"
            )
        ) {
            pathAndToolbarSection
            if hasRead && !isReadDirUnsupported { directoryContentArea }
        } pinned: {
            confirmBar
        }
        .accessibilityIdentifier("folder-picker-page")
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
            Button(PocketIonWords.cancel(lang), role: .cancel) {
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
            lang.t("Create folder?", "创建该文件夹？"),
            isPresented: Binding(
                get: { pendingMissingPathToCreate != nil },
                set: { if !$0 { pendingMissingPathToCreate = nil } }
            )
        ) {
            Button(PocketIonWords.cancel(lang), role: .cancel) {
                pendingMissingPathToCreate = nil
            }
            Button(lang.t("Create and select", "创建并选择")) {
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
                        "The folder “\(name)” does not exist at \(path). Create it now?",
                        "文件夹“\(name)”不存在（\(path)），是否立即创建？"
                    )
                )
            }
        }
    }

    // MARK: - Where we are, or a path to type

    private var pathAndToolbarSection: some View {
        VStack(alignment: .leading, spacing: PocketIonSpacing.s8) {
            if isEditingPathManually {
                HStack(spacing: PocketIonSpacing.s8) {
                    TextField(
                        lang.t("/path/to/folder", "输入文件夹的完整路径"),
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
                        if isResolvingManualPath {
                            PocketIonRingSpinner(isLoading: true, size: PocketIonMetrics.Progress.inlineRingSize)
                        } else {
                            Text(lang.t("Go", "前往"))
                                .pocketIonFont(.chrome, maxPointSize: 16)
                                .foregroundStyle(AntigravityTheme.inkReading)
                        }
                    }
                    .buttonStyle(.plain)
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
                    FolderCrumbs(
                        crumbs: breadcrumbs.map { .init(id: $0.id, label: $0.label) },
                        identifier: "folder-picker-breadcrumbs",
                        itemPrefix: "breadcrumb-"
                    ) { index in
                        let path = breadcrumbs[index].path
                        Task { await loadDirectory(path: path) }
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

    // MARK: - Folders

    @ViewBuilder
    private var directoryContentArea: some View {
        if parentPath != nil || !visibleEntries.isEmpty {
            PocketIonSheetSection {
                if let parent = parentPath {
                    folderRow(
                        "..",
                        subtitle: lang.t("Folder above", "上一级文件夹"),
                        icon: "arrow.up.left",
                        id: "row-parent-folder",
                        path: parent
                    )
                }
                ForEach(visibleEntries) { entry in
                    folderRow(
                        entry.name,
                        color: entry.isHidden ? AntigravityTheme.inkSecondary : AntigravityTheme.inkReading,
                        id: "folder-row-\(entry.name)",
                        path: entry.path
                    )
                }
            }
        }

        PocketIonSheetSection {
            PocketIonListRow(
                leading: .badge(systemName: showHiddenFolders ? "eye.fill" : "eye.slash.fill", slot: .neutral),
                title: lang.t("Show hidden folders", "显示隐藏文件夹"),
                subtitle: hiddenCount > 0
                    ? lang.t("\(hiddenCount) hidden in this folder", "此文件夹含 \(hiddenCount) 个隐藏项")
                    : nil
            ) {
                Toggle(lang.t("Show hidden folders", "显示隐藏文件夹"), isOn: Binding(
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

    private func folderRow(
        _ name: String,
        subtitle: String? = nil,
        icon: String = "folder.fill",
        color: Color = AntigravityTheme.inkReading,
        id: String,
        path: String
    ) -> some View {
        Button {
            AntigravityHaptics.selection()
            Task { await loadDirectory(path: path) }
        } label: {
            PocketIonListRow(
                leading: .badge(systemName: icon, slot: .neutral),
                title: name,
                titleColor: color,
                subtitle: subtitle,
                showsChevron: subtitle == nil
            )
        }
        .buttonStyle(.pocketIonRow)
        .accessibilityIdentifier(id)
    }

    // MARK: - Use this folder

    private var confirmBar: some View {
        let canConfirmCurrent = hasRead && !currentPath.isEmpty && !isLoading
        let manualTrimmed = manualPathInput.trimmingCharacters(in: .whitespacesAndNewlines)
        let canConfirmManual = isEditingPathManually && !manualTrimmed.isEmpty && !isResolvingManualPath
        let enabled = canConfirmCurrent || canConfirmManual
        let shownPath = isEditingPathManually && !manualTrimmed.isEmpty
            ? manualTrimmed
            : (currentPath.isEmpty ? "/" : currentPath)

        return VStack(alignment: .leading, spacing: PocketIonSpacing.s10) {
            Text("\(resolvedHostName) · \(shownPath)")
                .pocketIonFont(.footnote, maxPointSize: 15)
                .foregroundStyle(AntigravityTheme.inkSecondary)
                .lineLimit(1)
                .truncationMode(.middle)
                .frame(maxWidth: .infinity, alignment: .center)

            PocketIonSheetPinnedButton(
                lang.t("Use this folder", "使用此文件夹"),
                isFilled: true,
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
    }

    // MARK: - Async Directory Operations

    @MainActor
    private func loadInitialDirectory() async {
        isLoading = true
        failure = nil
        isReadDirUnsupported = false
        createFolderError = nil

        let trimmedInitial = request.path.trimmingCharacters(in: .whitespacesAndNewlines)
        let startPath: String
        if !trimmedInitial.isEmpty {
            startPath = RemoteFolderPathUtils.normalizeDisplayPath(trimmedInitial)
        } else {
            do {
                startPath = try await store.fetchRemoteHomeDirectory(targetHostId: targetHostId)
            } catch {
                startPath = "/"
            }
            // A path was typed in the meantime.
            guard wantedPath.isEmpty else { return }
        }
        await loadDirectory(path: startPath)
    }

    @MainActor
    private func loadDirectory(path: String) async {
        let normalized = RemoteFolderPathUtils.normalizeDisplayPath(path)
        wantedPath = normalized
        isLoading = true
        failure = nil
        createFolderError = nil
        let grey = Task {
            do {
                try await Task.sleep(for: .seconds(PocketIonSpec.Wait.show))
                // The folder that was opened after it may be there already.
                if wantedPath == normalized { showsGrey = true }
            } catch {
                return // The answer was quicker.
            }
        }
        defer {
            grey.cancel()
            // A later tap has its own answer coming.
            if wantedPath == normalized {
                isLoading = false
                showsGrey = false
            }
        }

        do {
            let loaded = try await store.readRemoteDirectory(path: normalized, targetHostId: targetHostId)
            // Another folder was opened before this one answered.
            guard wantedPath == normalized else { return }
            entries = loaded
            currentPath = normalized
            manualPathInput = normalized
            hasRead = true
            isReadDirUnsupported = false
        } catch {
            guard wantedPath == normalized, !SheetListFailure.isCancellation(error) else { return }
            if isUnsupportedCapabilityError(error) {
                isReadDirUnsupported = true
                isEditingPathManually = true
                if manualPathInput.isEmpty { manualPathInput = normalized }
            } else {
                failure = SheetListFailure.from(error, channel: store.activeHost.channel)
                    ?? SheetListFailure(kind: .other, detail: error.localizedDescription)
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
            createFolderError = failureSentence(error)
        }
    }

    @MainActor
    private func createSubfolder(named rawName: String) async {
        if let validationError = RemoteFolderPathUtils.validateFolderName(rawName, language: lang) {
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
            createFolderError = failureSentence(error)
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
            createFolderError = failureSentence(error)
        }
    }

    private func failureSentence(_ error: Error) -> String {
        isUnsupportedCapabilityError(error)
            ? store.unsupportedSentence(for: .remoteDirectoryBrowser, computer: targetHostName, instanceUuid: targetHostId)
            : store.failureSentence(
                error,
                capability: .remoteDirectoryBrowser,
                computer: targetHostName,
                instanceUuid: targetHostId
            )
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
