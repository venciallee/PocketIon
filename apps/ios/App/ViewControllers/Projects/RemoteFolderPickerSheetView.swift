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
    /// From the tap on Retry until the answer is there. What failed stays, and its row shows the ring.
    @State private var isRetryingFirst: Bool = false
    @State private var isShowingSignIn: Bool = false
    /// The folder on its way, or the one that couldn't be read.
    @State private var wantedPath: String = ""
    @State private var isReadDirUnsupported: Bool = false
    @State private var showHiddenFolders: Bool = false

    @State private var isEditingPathManually: Bool = false
    @State private var manualPathInput: String = ""
    /// The button that waits for the computer's answer about the typed path. Nil: none does.
    @State private var checkingPath: PathCheck?

    private enum PathCheck {
        case go
        case use
    }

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

    /// A path can always be typed, so its row stays, also when the first folder can't be read. Next to a typed path the
    /// ring takes the place of the grey rows.
    private var state: PocketIonSheetState {
        showsGrey && !isEditingPathManually && !isReadDirUnsupported && !isRetryingFirst ? .loading : .content
    }

    /// The first folder couldn't be read, so there is nothing below the path.
    private var firstFailure: String? {
        guard case .failed(let title, let message) = listState.body, !isReadDirUnsupported else { return nil }
        return lang.t("\(title). \(message)", "\(title)。\(message)")
    }

    private var hasNoFolders: Bool {
        hasRead && !isLoading && failure == nil && visibleEntries.isEmpty
    }

    private var lastRow: PocketIonSheetLastRow? {
        if isReadDirUnsupported {
            return .note(PocketIonWords.cantBrowseFolders(lang))
        }
        if isRetryingFirst { return .loading }
        if let firstFailure { return .failed(firstFailure, signIn: signIn, retry: retry) }
        // Not with the ring on Go.
        if isEditingPathManually && showsGrey && checkingPath == nil { return .loading }
        if let row = PocketIonSheetLastRow(listState.lastRow, signIn: signIn, retry: retry) { return row }
        return hasNoFolders ? .note(lang.t("No folders here", "这里没有文件夹")) : nil
    }

    private var lastRowIdentifier: String {
        if isRetryingFirst || firstFailure != nil { return "folder-picker-error-state" }
        return hasNoFolders ? "folder-picker-empty-state" : "sheet-last-row"
    }

    private var signIn: (() -> Void)? {
        store.asksForGoogleSignIn(failure) ? { isShowingSignIn = true } : nil
    }

    private func retry() {
        guard !isRetryingFirst else { return }
        isRetryingFirst = !hasRead
        Task {
            store.askAgainNow(instanceId: targetHostId)
            if wantedPath.isEmpty { await loadInitialDirectory() } else { await loadDirectory(path: wantedPath) }
            isRetryingFirst = false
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
                lastRow: lastRowIdentifier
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
        .googleSignInSheet(isPresented: $isShowingSignIn, store: store, onSignedIn: retry)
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

                    PocketIonCapsuleButton(
                        lang.t("Go", "前往"),
                        role: .quiet,
                        size: .compact,
                        horizontalPadding: PocketIonSpacing.s4,
                        isLoading: checkingPath == .go,
                        accessibilityIdentifier: "btn-folder-picker-go"
                    ) {
                        Task { await navigateOrValidateManualPath() }
                    }
                    .disabled(
                        checkingPath == .use
                            || manualPathInput.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
                    )

                    if !isReadDirUnsupported {
                        Button {
                            isEditingPathManually = false
                        } label: {
                            Image(systemName: "xmark.circle.fill")
                                .font(.system(size: 16))
                                .foregroundStyle(AntigravityTheme.inkMuted)
                                .frame(
                                    width: PocketIonMetrics.minTouchTargetPt,
                                    height: PocketIonMetrics.minTouchTargetPt
                                )
                                .contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)
                        // The room for the finger is the capsule's margin.
                        .padding(.trailing, -PocketIonSpacing.s14)
                        .accessibilityLabel(lang.t("Cancel typing a path", "取消输入路径"))
                        .accessibilityIdentifier("btn-manual-path-cancel")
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

                    // The room for the finger around each circle is the distance between them.
                    HStack(spacing: 0) {
                        Button {
                            newFolderNameInput = ""
                            createFolderError = nil
                            showCreateFolderAlert = true
                        } label: {
                            roundGlyph(
                                "folder.badge.plus",
                                size: 14,
                                tint: currentPath.isEmpty || isReadDirUnsupported || isCreatingFolder
                                    ? AntigravityTheme.inkMuted
                                    : AntigravityTheme.inkReading
                            )
                        }
                        .buttonStyle(.plain)
                        .disabled(currentPath.isEmpty || isReadDirUnsupported || isCreatingFolder)
                        .accessibilityLabel(lang.t("New folder", "新建文件夹"))
                        .accessibilityIdentifier("btn-new-folder")

                        Button {
                            manualPathInput = currentPath.isEmpty ? wantedPath : currentPath
                            isEditingPathManually = true
                        } label: {
                            roundGlyph("pencil", size: 13.5, tint: AntigravityTheme.inkSecondary)
                        }
                        .buttonStyle(.plain)
                        .accessibilityLabel(lang.t("Enter path manually", "手动输入路径"))
                        .accessibilityIdentifier("btn-manual-path-toggle")
                    }
                    .padding(.trailing, -Self.roundMargin)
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

    private static let round: CGFloat = 34
    private static var roundMargin: CGFloat { (PocketIonMetrics.minTouchTargetPt - round) / 2 }

    private func roundGlyph(_ systemName: String, size: CGFloat, tint: Color) -> some View {
        Image(systemName: systemName)
            .font(.system(size: size, weight: .semibold))
            .foregroundStyle(tint)
            .frame(width: Self.round, height: Self.round)
            .pocketIonGlassNestedSurface(.sheetNestedControl, in: Circle())
            .padding(Self.roundMargin)
            .contentShape(Rectangle())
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
                        AntigravityHaptics.changed()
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
        let canConfirmManual = isEditingPathManually && !manualTrimmed.isEmpty
        let enabled = (canConfirmCurrent || canConfirmManual) && checkingPath != .go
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
                isLoading: checkingPath == .use,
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
                failure = SheetListFailure.toShow(error, channel: store.connectionChannel(of: targetHostId))
            }
        }
    }

    @MainActor
    private func navigateOrValidateManualPath() async {
        let trimmed = manualPathInput.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty, checkingPath == nil else { return }
        if isReadDirUnsupported {
            onSelectFolder(RemoteFolderPathUtils.normalizeDisplayPath(trimmed))
            return
        }
        let normalized = RemoteFolderPathUtils.normalizeDisplayPath(trimmed)
        checkingPath = .go
        createFolderError = nil
        defer { checkingPath = nil }

        do {
            let stat = try await store.resolveRemotePathStat(path: normalized, targetHostId: targetHostId)
            if stat.exists {
                if stat.isDirectory {
                    await openTyped(stat.path)
                } else {
                    createFolderError = lang.t(
                        "A file already exists at \(stat.path)",
                        "该路径已存在同名文件：\(stat.path)"
                    )
                }
            } else {
                pendingMissingPathToCreate = normalized
            }
        } catch {
            await openTyped(normalized)
        }
    }

    /// What was typed stays until its folder is there, so that a mistake can be put right.
    @MainActor
    private func openTyped(_ path: String) async {
        await loadDirectory(path: path)
        if failure == nil && !isReadDirUnsupported { isEditingPathManually = false }
    }

    @MainActor
    private func confirmManualPath(_ rawPath: String) async {
        guard checkingPath == nil else { return }
        let normalized = RemoteFolderPathUtils.normalizeDisplayPath(rawPath)
        if isReadDirUnsupported {
            onSelectFolder(normalized)
            return
        }
        checkingPath = .use
        createFolderError = nil
        defer { checkingPath = nil }

        do {
            let stat = try await store.resolveRemotePathStat(path: normalized, targetHostId: targetHostId)
            if stat.exists {
                if stat.isDirectory {
                    onSelectFolder(stat.path)
                } else {
                    createFolderError = lang.t(
                        "A file already exists at \(stat.path)",
                        "该路径已存在同名文件：\(stat.path)"
                    )
                }
            } else {
                pendingMissingPathToCreate = normalized
            }
        } catch {
            sayThatItFailed(error)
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

        let start = ContinuousClock.now
        do {
            let created = try await store.createRemoteDirectory(path: targetPath, targetHostId: targetHostId)
            AntigravityHaptics.ended(worked: true, since: start)
            await loadDirectory(path: created)
        } catch {
            sayThatItFailed(error)
        }
    }

    @MainActor
    private func createAndSelectPath(_ targetPath: String) async {
        isCreatingFolder = true
        createFolderError = nil
        defer { isCreatingFolder = false }

        let start = ContinuousClock.now
        do {
            let created = try await store.createRemoteDirectory(path: targetPath, targetHostId: targetHostId)
            AntigravityHaptics.ended(worked: true, since: start)
            onSelectFolder(created)
        } catch {
            sayThatItFailed(error)
        }
    }

    private func sayThatItFailed(_ error: Error) {
        createFolderError = failureSentence(error)
        if store.isComputerThere(targetHostId) { AntigravityHaptics.failed() }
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
