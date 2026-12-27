import SwiftUI
import AntigravityData

/// Files or folders of the project, a page of Add Context. Folders open here, too: Back goes to the folder above first,
/// and from the project's own folder to the sheet's first page. Typing searches the whole project.
struct AddContextBrowsePage: View {
    enum Kind: String { case files, folders }

    @Bindable var store: AntigravitySessionStore
    let kind: Kind
    let workspaceUri: String
    let instanceUuidOverride: String?
    let computer: String
    let isOffline: Bool
    @Binding var picks: [ContextCandidateItem]
    let onAdd: () -> Void

    @State private var query = ""
    /// Set when the project's folder isn't known and one of the computer's projects was opened first.
    @State private var pickedRootUri = ""
    /// Empty in the project's own folder.
    @State private var currentPath = ""
    /// This computer lists folders. Without that there is only the search.
    @State private var listsFolders = false
    @State private var found = WorkspaceFileSearchResult.empty
    @State private var isLoading = true
    /// Grey rows only when the answer takes a moment: a folder that was open before is there at once.
    @State private var showsGrey = false
    /// From the tap on Retry until the answer is there.
    @State private var isRetrying = false
    @State private var isShowingSignIn = false
    @State private var retries = 0
    @State private var answeredRetries = 0

    private static let limit = 50
    private static let typingPauseMs = 180

    private struct LoadKey: Hashable {
        let root: String
        let path: String
        let query: String
        let retries: Int
    }

    private struct Crumb: Identifiable, Equatable {
        let id: String
        let label: String
        let path: String
        let leavesRoot: Bool
    }

    private var lang: AppLanguage { store.appearancePreferences.language }
    private var isSearching: Bool { !query.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty }
    private var isBrowsing: Bool { !isSearching && listsFolders }

    var body: some View {
        let folders = isBrowsing ? found.files.filter(\.isDirectory) : []
        let files = isBrowsing && kind == .files ? found.files.filter { !$0.isDirectory } : []
        let matches = isBrowsing ? [] : candidates
        let here = kind == .folders && isBrowsing ? currentFolder : nil
        let list = listState(hasRows: !(folders.isEmpty && files.isEmpty && matches.isEmpty))

        PocketIonModalSheet(
            .list,
            header: .search(placeholder, text: $query, wayOut: canGoUp ? .back(goUp) : .back),
            state: state(list.body, hasCurrentFolder: here != nil),
            skeleton: .init(what, showsSecondLine: false),
            lastRow: PocketIonSheetLastRow(list.lastRow, signIn: signIn, retry: retry),
            identifiers: .init(
                back: AddContextSheetView.backIdentifier,
                searchField: "context-search-input",
                empty: found.unsupportedMessage == nil ? "ctx-workspace-empty-state" : "ctx-workspace-unsupported-banner",
                failed: "ctx-workspace-error-banner",
                retry: "btn-ctx-workspace-retry",
                lastRowRetry: "btn-ctx-workspace-retry"
            )
        ) {
            if !crumbs.isEmpty { crumbsRow }
            if let here { currentFolderSection(here, isEmpty: folders.isEmpty) }
            if !folders.isEmpty || !files.isEmpty || !matches.isEmpty {
                PocketIonSheetSection {
                    ForEach(folders, id: \.path) { folder in
                        if kind == .files { openRow(folder) } else { folderRow(folder) }
                    }
                    ForEach(files, id: \.path) { pickRow(candidate(for: $0), subtitle: nil) }
                    ForEach(matches) { pickRow($0, subtitle: $0.timedSubtitle(lang)) }
                }
            }
        } pinned: {
            AddContextAddButton(count: picks.count, onAdd: onAdd)
        }
        .accessibilityIdentifier("add-context-workspace-picker")
        .task(id: LoadKey(root: pickedRootUri, path: currentPath, query: query, retries: retries)) { await load() }
        .googleSignInSheet(isPresented: $isShowingSignIn, store: store, onSignedIn: retry)
    }

    // MARK: - Words

    private var placeholder: String {
        kind == .files ? lang.t("Search files", "搜索文件") : lang.t("Search folders", "搜索文件夹")
    }

    private var what: String {
        kind == .files ? lang.t("files", "文件") : lang.t("folders", "文件夹")
    }

    private var emptyWords: (title: String, message: String) {
        if found.unsupportedMessage != nil {
            return (
                lang.t("This computer can’t search files yet", "这台电脑还不能搜索文件"),
                PocketIonComputerWords.fill(
                    lang.t("Update Antigravity on {name}, then try again.", "请更新 {name} 上的 Antigravity 后再试。"),
                    computer,
                    lang
                )
            )
        }
        if isSearching {
            let typed = query.trimmingCharacters(in: .whitespacesAndNewlines)
            return (PocketIonWords.noMatches(typed, lang), lang.t("Try another word.", "换个词试试。"))
        }
        return kind == .files
            ? (
                lang.t("This folder is empty", "此文件夹为空"),
                crumbs.isEmpty
                    ? lang.t("Files in it show up here.", "其中的文件会出现在这里。")
                    : PocketIonWords.pickAnotherFolderAbove(lang)
            )
            : (lang.t("No folders here", "这里没有文件夹"), lang.t("Folders of the project show up here.", "项目中的文件夹会出现在这里。"))
    }

    // MARK: - State

    private func listState(hasRows: Bool) -> SheetListState {
        .of(
            hasRows: hasRows,
            isLoading: isLoading || isRetrying,
            isOffline: isOffline && !store.isVerificationMode,
            failure: failure,
            what: kind == .files ? lang.t("load files", "加载文件") : lang.t("load folders", "加载文件夹"),
            computer: computer,
            language: lang,
            isPhoneOffline: !store.isDeviceNetworkReachable
        )
    }

    private var failure: SheetListFailure? {
        // An expired Google sign-in makes the computer look offline, and nobody is asked then.
        store.needsGoogleSignIn ? store.failureWithoutClient : found.failure
    }

    private var signIn: (() -> Void)? {
        store.asksForGoogleSignIn(failure) ? { isShowingSignIn = true } : nil
    }

    private func state(_ body: SheetListState.Body, hasCurrentFolder: Bool) -> PocketIonSheetState {
        // The folder itself can still be attached.
        if body == .empty && hasCurrentFolder { return .content }
        if body == .loading && !showsGrey && !isRetrying { return .content }
        return PocketIonSheetState(body, empty: emptyWords, signIn: signIn, retry: retry)
    }

    private func retry() {
        guard !isRetrying else { return }
        isRetrying = true
        Task {
            store.askAgainNow(instanceId: instanceUuidOverride)
            if isOffline && !store.isVerificationMode { await store.reconnectNow(userInitiated: true) }
            retries += 1
        }
    }

    // MARK: - Rows

    private func openRow(_ folder: WorkspaceFileSearchItem) -> some View {
        let name = Self.name(of: folder)
        return Button {
            open(folder)
        } label: {
            PocketIonListRow(
                leading: .fileIcon(path: name, isDirectory: true),
                title: name,
                showsChevron: true
            )
        }
        .buttonStyle(.pocketIonRow)
        .accessibilityIdentifier("ctx-dir-\(folder.path)")
    }

    /// A tap picks the folder, the arrow opens it.
    private func folderRow(_ folder: WorkspaceFileSearchItem) -> some View {
        let item = candidate(for: folder)
        let name = Self.name(of: folder)
        return pickRow(item, subtitle: nil, trailingInset: PocketIonMetrics.minTouchTargetPt)
            .overlay(alignment: .trailing) {
                Button {
                    open(folder)
                } label: {
                    Image(systemName: "chevron.right")
                        .font(.system(size: PocketIonSpec.Icon.inline, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.inkMuted)
                        .frame(width: PocketIonMetrics.minTouchTargetPt)
                        .frame(minHeight: PocketIonMetrics.minTouchTargetPt, maxHeight: .infinity)
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel(lang.t("Open \(name)", "打开 \(name)"))
                .accessibilityIdentifier("btn-ctx-open-dir-\(item.id)")
            }
    }

    private func currentFolderSection(_ here: ContextCandidateItem, isEmpty: Bool) -> some View {
        VStack(alignment: .leading, spacing: PocketIonPopupSpec.underTitle) {
            PocketIonSheetSection {
                pickRow(here, title: lang.t("This folder", "当前文件夹"), subtitle: nil, id: "btn-ctx-select-current-folder")
            }
            if isEmpty && !isLoading {
                Text(lang.t("No folders in it", "其中没有文件夹"))
                    .pocketIonFont(.footnote)
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .padding(.horizontal, PocketIonSpec.Distance.inset)
                    .accessibilityIdentifier("ctx-workspace-empty-state")
            }
        }
    }

    private func pickRow(
        _ item: ContextCandidateItem,
        title: String? = nil,
        subtitle: TimedText?,
        id: String? = nil,
        trailingInset: CGFloat = PocketIonSpacing.pageRowTrailingInset
    ) -> some View {
        let isPicked = $picks.contains(item)
        let row = PocketIonListRow(
            leading: .fileIcon(path: item.title, isDirectory: item.category == .folder),
            title: title ?? item.title,
            titleWeight: isPicked ? .semibold : .regular,
            trailingInset: trailingInset
        ) {
            AddContextPickMark(isPicked: isPicked)
        }
        return Button {
            $picks.toggle(item)
        } label: {
            if let subtitle { row.subtitle(subtitle) } else { row }
        }
        .buttonStyle(.pocketIonRow)
        .accessibilityAddTraits(isPicked ? .isSelected : [])
        .accessibilityIdentifier(id ?? "ctx-row-\(item.id)")
    }

    // MARK: - Where we are

    private var rootUri: String {
        guard pickedRootUri.isEmpty else { return pickedRootUri }
        return store.resolveWorkspaceBrowseRootUri(
            workspaceUri: workspaceUri,
            instanceUuidOverride: instanceUuidOverride
        ) ?? ""
    }

    private var rootPath: String { Self.path(of: rootUri) }

    private var canGoUp: Bool {
        guard isBrowsing || (isLoading && !isSearching) else { return false }
        if !pickedRootUri.isEmpty { return true }
        return !currentPath.isEmpty && currentPath != rootPath
    }

    private func goUp() {
        guard !currentPath.isEmpty, currentPath != rootPath else { return go(to: "", leavingRoot: true) }
        let parent = RemoteFolderPathUtils.parentPath(of: currentPath) ?? ""
        let isAboveRoot = parent.isEmpty || parent == rootPath || !parent.hasPrefix(rootPath)
        go(to: isAboveRoot ? (pickedRootUri.isEmpty ? "" : rootPath) : parent)
    }

    private func open(_ folder: WorkspaceFileSearchItem) {
        let path = Self.path(of: folder.uri)
        guard !path.isEmpty else { return }
        if rootUri.isEmpty { pickedRootUri = folder.uri }
        go(to: path)
    }

    private func go(to path: String, leavingRoot: Bool = false) {
        guard path != currentPath || leavingRoot else { return }
        if leavingRoot { pickedRootUri = "" }
        currentPath = path
        found = .empty
        isLoading = true
    }

    /// Where the folder is, from the project down. Every name but the last one goes there.
    private var crumbs: [Crumb] {
        guard isBrowsing || (isLoading && listsFolders), canGoUp else { return [] }
        var crumbs: [Crumb] = []
        if !pickedRootUri.isEmpty {
            crumbs.append(Crumb(id: "projects", label: lang.t("Projects", "项目"), path: "", leavesRoot: true))
        }
        guard !rootPath.isEmpty else { return crumbs }
        let rootName = RemoteFolderPathUtils.basename(of: rootPath)
        crumbs.append(Crumb(
            id: "root:\(rootPath)",
            label: rootName.isEmpty ? "/" : rootName,
            path: pickedRootUri.isEmpty ? "" : rootPath,
            leavesRoot: false
        ))
        let prefix = rootPath == "/" ? "/" : "\(rootPath)/"
        guard currentPath.hasPrefix(prefix) else { return crumbs }
        var running = rootPath == "/" ? "" : rootPath
        for name in currentPath.dropFirst(prefix.count).split(separator: "/") {
            running += "/\(name)"
            crumbs.append(Crumb(id: "dir:\(running)", label: String(name), path: running, leavesRoot: false))
        }
        return crumbs
    }

    private var crumbsRow: some View {
        let crumbs = self.crumbs
        return FolderCrumbs(
            crumbs: crumbs.map { .init(id: $0.id, label: $0.label) },
            identifier: "ctx-dir-breadcrumbs",
            itemPrefix: "ctx-dir-breadcrumb-"
        ) { index in
            go(to: crumbs[index].path, leavingRoot: crumbs[index].leavesRoot)
        }
    }

    // MARK: - Loading

    private func load() async {
        isLoading = true
        let asked = retries
        let isRetry = asked != answeredRetries
        let grey = Task {
            do {
                try await Task.sleep(for: .seconds(PocketIonSpec.Wait.show))
                showsGrey = true
            } catch {
                return // The answer was quicker.
            }
        }
        defer {
            grey.cancel()
            if !Task.isCancelled {
                isLoading = false
                showsGrey = false
                // Typing cuts a read short, and then the next one is the answer to Retry.
                if isRetry {
                    answeredRetries = asked
                    isRetrying = false
                }
            }
        }
        if isSearching {
            let shown = found.files
            show(
                await search(query, previous: shown, pauseMs: Self.typingPauseMs),
                listsFolders: listsFolders
            )
        } else if let folder = await listFolder(isRetry: isRetry) {
            show(folder, listsFolders: true)
        } else if !Task.isCancelled {
            // It can't list folders, or no project is known: the search without a word gives the recent files.
            show(await search("", previous: [], pauseMs: 0), listsFolders: false)
        }
    }

    private func show(_ result: WorkspaceFileSearchResult, listsFolders: Bool) {
        guard !Task.isCancelled else { return }
        self.listsFolders = listsFolders
        found = result
    }

    private func listFolder(isRetry: Bool) async -> WorkspaceFileSearchResult? {
        let root = rootUri
        return await store.browseWorkspaceDirectoryForMention(
            directoryPath: currentPath,
            workspaceRootUri: root.isEmpty ? nil : root,
            instanceUuidOverride: instanceUuidOverride,
            forceRefresh: isRetry,
            onCachedResult: { show($0, listsFolders: true) }
        )
    }

    private func search(
        _ query: String,
        previous: [WorkspaceFileSearchItem],
        pauseMs: Int
    ) async -> WorkspaceFileSearchResult {
        await store.searchWorkspaceFilesForMention(
            query: query,
            workspaceUri: rootUri.isEmpty ? workspaceUri : rootUri,
            isCloudSession: false,
            instanceUuidOverride: instanceUuidOverride,
            limit: Self.limit,
            previousFiles: previous,
            typingDebounceMs: pauseMs,
            onPartialResult: { if !Task.isCancelled { found = $0 } }
        )
    }

    // MARK: - Candidates

    private var candidates: [ContextCandidateItem] {
        store.filteredMentionCandidates(
            for: query,
            isCloudSession: false,
            workspaceUri: rootUri.isEmpty ? workspaceUri : rootUri,
            hostSearchFiles: found.files,
            maxPerSection: Self.limit
        ).filter { $0.category == (kind == .files ? .files : .folder) }
    }

    private var currentFolder: ContextCandidateItem? {
        guard !currentPath.isEmpty else { return nil }
        let prefix = rootPath == "/" ? "/" : "\(rootPath)/"
        let name = RemoteFolderPathUtils.basename(of: currentPath)
        let relative = !rootPath.isEmpty && currentPath.hasPrefix(prefix)
            ? String(currentPath.dropFirst(prefix.count))
            : name
        guard !relative.isEmpty else { return nil }
        return candidate(for: WorkspaceFileSearchItem(
            path: "\(relative)/",
            displayName: "\(name)/",
            uri: RemoteFolderPathUtils.pathToFileUri(currentPath),
            isDirectory: true
        ))
    }

    private func candidate(for item: WorkspaceFileSearchItem) -> ContextCandidateItem {
        let path = item.path.trimmingCharacters(in: .whitespacesAndNewlines)
        let title = item.displayName.isEmpty ? RemoteFolderPathUtils.basename(of: path) : item.displayName
        let folder = (path as NSString).deletingLastPathComponent
        return ContextCandidateItem(
            id: "file:\(path)",
            category: item.isDirectory ? .folder : .files,
            title: title,
            subtitle: folder.isEmpty ? path : folder,
            chipLabel: "@\(title)",
            targetUri: uri(of: item, path: path),
            isRecent: item.isRecent
        )
    }

    private func uri(of item: WorkspaceFileSearchItem, path: String) -> String {
        if !item.uri.isEmpty { return item.uri }
        if path.hasPrefix("/") { return "file://\(path)" }
        let root = rootUri.isEmpty ? workspaceUri : rootUri
        guard !root.isEmpty, !root.hasPrefix("cloud://") else { return "antigravity://file/\(path)" }
        let base = root.replacingOccurrences(of: "file://", with: "").trimmingCharacters(in: CharacterSet(charactersIn: "/"))
        return "file:///\(base)/\(path)"
    }

    private static func path(of uri: String) -> String {
        var path = RemoteFolderPathUtils.fileUriToPath(uri)
        while path.count > 1 && path.hasSuffix("/") { path.removeLast() }
        return path
    }

    private static func name(of folder: WorkspaceFileSearchItem) -> String {
        let name = folder.displayName.trimmingCharacters(in: CharacterSet(charactersIn: "/"))
        return name.isEmpty ? folder.displayName : name
    }
}
