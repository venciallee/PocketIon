import Accessibility
import AntigravityData
import SwiftUI

/// Which branch the next conversation starts on, and whether it gets its own worktree (`v2-ios-branch-picker`). What it
/// shows is decided in `BranchSheet`; here is how it is drawn and when the computer is asked.
struct HomeBranchPickerSheet: View {
    /// States a picture or a test needs a computer for. `loaded`: it has just answered.
    enum Showcase: Sendable, Equatable {
        case loaded, loading, failed, offline
    }

    @Bindable private var store: AntigravitySessionStore
    private let project: ProjectWorkspace
    private let initialSelectedBranch: String
    private let onSelect: (String, Bool) -> Void
    private let onDismiss: () -> Void

    @State private var showcase: Showcase?
    @State private var query = ""
    @State private var createsWorktree: Bool
    @State private var shown = RepoBranchesSnapshot.clientPageSize
    @State private var firstLoadEnded = false
    @State private var isRetrying = false
    @State private var isShowingSignIn = false
    @State private var isAskingForQuery = false
    @State private var queryTask: Task<Void, Never>?
    /// The list was pulled and nothing came. Its last row is far away then, so the top says why.
    @State private var saysWhyAtTop = false
    /// The switch was turned while there was no list, and what it said was stored. So is every later turn.
    @State private var storesSwitchAtOnce = false

    init(
        store: AntigravitySessionStore,
        project: ProjectWorkspace,
        initialSelectedBranch: String,
        initialCreateNewWorktree: Bool,
        showcase: Showcase? = nil,
        onSelect: @escaping (String, Bool) -> Void,
        onDismiss: @escaping () -> Void
    ) {
        self.store = store
        self.project = project
        self.initialSelectedBranch = initialSelectedBranch
        self.onSelect = onSelect
        self.onDismiss = onDismiss
        self._showcase = State(initialValue: showcase)
        self._createsWorktree = State(initialValue: initialCreateNewWorktree)
    }

    private var lang: AppLanguage { store.appearancePreferences.language }

    private var trimmedQuery: String {
        query.trimmingCharacters(in: .whitespacesAndNewlines)
    }

    var body: some View {
        let sheet = branchSheet

        Group {
            if isCloudProject {
                PocketIonModalSheet(
                    .list, header: header(sheet), state: state(of: sheet), skeleton: skeleton, lastRow: lastRow(of: sheet),
                    identifiers: Self.identifiers, onClose: onDismiss
                ) {
                    rows(of: sheet)
                }
            } else {
                PocketIonModalSheet(
                    .list, header: header(sheet), state: state(of: sheet), skeleton: skeleton, lastRow: lastRow(of: sheet),
                    identifiers: Self.identifiers, onRefresh: canAsk ? { await pull() } : nil,
                    onClose: onDismiss
                ) {
                    rows(of: sheet)
                } pinned: {
                    worktreeSwitch
                }
            }
        }
        .accessibilityIdentifier("home-branch-picker-sheet")
        // Again when the computer comes back while the sheet is open.
        .task(id: isOffline) { await load() }
        .onChange(of: query) { askForQuery() }
        .onChange(of: createsWorktree) { applySwitchWithoutRows() }
        .onChange(of: failure == nil) { _, isFine in
            if isFine { saysWhyAtTop = false }
        }
        .googleSignInSheet(isPresented: $isShowingSignIn, store: store, onSignedIn: retry)
        .onDisappear(perform: close)
        .pageNow()
    }

    // MARK: Parts

    private static let identifiers = PocketIonSheetIdentifiers(
        close: "btn-close-branch-picker",
        searchField: "branch-picker-search-field",
        searchClear: "branch-picker-search-clear",
        list: "branch-picker-list",
        skeleton: "branch-picker-skeleton",
        empty: "branch-picker-empty-state",
        emptyAction: "btn-clear-search",
        failed: "branch-picker-error-row",
        retry: "branch-picker-retry-button",
        lastRow: "branch-picker-last-row",
        lastRowRetry: "branch-picker-retry-button"
    )

    private func header(_ sheet: BranchSheet) -> PocketIonSheetHeader {
        .search(
            sheet.total.map { PocketIonWords.searchBranches($0, lang) } ?? PocketIonWords.searchBranchNames(lang),
            text: $query
        )
    }

    private func state(of sheet: BranchSheet) -> PocketIonSheetState {
        PocketIonSheetState(
            sheet.list.body,
            empty: (title: PocketIonWords.noMatches(trimmedQuery, lang), message: ""),
            emptyAction: PocketIonSheetAction(PocketIonWords.clearSearch(lang)) { query = "" },
            signIn: signIn,
            retry: retry
        )
    }

    private func lastRow(of sheet: BranchSheet) -> PocketIonSheetLastRow? {
        saysWhyAtTop && failure != nil ? nil : PocketIonSheetLastRow(sheet.list.lastRow, signIn: signIn, retry: retry)
    }

    private var signIn: (() -> Void)? {
        store.asksForGoogleSignIn(failure) ? { isShowingSignIn = true } : nil
    }

    private var whyNotRefreshed: String? {
        failure.map { failure in
            let why = failure.why(computer: computer, isOffline: isOffline, language: lang)
            return "\(PocketIonWords.couldntRefresh(lang)) · \(why)"
        }
    }

    private var skeleton: PocketIonSheetSkeleton {
        PocketIonSheetSkeleton(
            lang.t("branches", "分支"), titleText: project.name, showsIcon: false, showsSecondLine: false
        )
    }

    @ViewBuilder
    private func rows(of sheet: BranchSheet) -> some View {
        if !sheet.rows.isEmpty {
            if saysWhyAtTop, let whyNotRefreshed {
                PocketIonSheetFailedLine(
                    whyNotRefreshed, isRetrying: isRetrying, signIn: signIn, identifier: "branch-picker-refresh-retry",
                    retry: retry
                )
                .padding(.horizontal, PocketIonSpec.Distance.inset)
                .accessibilityElement(children: .contain)
                .accessibilityIdentifier("branch-picker-refresh-failed")
            }
            PocketIonSheetSection(project.name) {
                ForEach(Array(sheet.rows.prefix(shown).enumerated()), id: \.element.name) { index, branch in
                    HomeBranchRow(
                        branch: branch,
                        query: query,
                        fetchedAt: snapshot?.fetchedAt ?? .now,
                        isChosen: branch.name == initialSelectedBranch,
                        isTaken: branch.isCheckedOutInAnotherWorktree && !createsWorktree
                    ) {
                        onSelect(branch.name, createsWorktree)
                    }
                    .pocketIonSheetRowFades()
                    .onAppear {
                        shown = BranchSheet.nextShown(shown: shown, total: sheet.rows.count, lastVisible: index)
                    }
                }
            }
        }
    }

    private var worktreeSwitch: some View {
        PocketIonSheetSection {
            Toggle(isOn: $createsWorktree) {
                VStack(alignment: .leading, spacing: PocketIonSpec.Distance.lines) {
                    Text(PocketIonWords.newWorktree(lang))
                        .pocketIonFont(.calloutSemibold)
                        .foregroundStyle(AntigravityTheme.inkReading)
                    Text(PocketIonWords.keepsCheckout(lang))
                        .pocketIonFont(.footnote)
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                }
            }
            .tint(AntigravityTheme.switchOn)
            .onChange(of: createsWorktree) { _, _ in AntigravityHaptics.changed() }
            .accessibilityIdentifier("home-branch-new-worktree-toggle")
            .pocketIonSheetRow(hasIcon: false)
        }
    }
}

// MARK: - What it shows

private extension HomeBranchPickerSheet {
    var branchSheet: BranchSheet {
        BranchSheet.of(
            project: project,
            snapshot: showcase == .loading || showcase == .failed ? nil : snapshot,
            needsNoComputer: needsNoComputer,
            query: query,
            shown: shown,
            firstLoadEnded: firstLoadEnded,
            isRetrying: isRetrying,
            isAskingForQuery: isAskingForQuery && canAsk,
            isOffline: isOffline,
            failure: failure,
            computer: computer,
            language: lang,
            isPhoneOffline: !store.isDeviceNetworkReachable
        )
    }

    var isCloudProject: Bool {
        project.runtime == .cloud || AntigravityCloudDetector.isCloudWorkspaceURI(project.workspaceUri)
    }

    var needsNoComputer: Bool {
        isCloudProject || (store.isVerificationMode && showcase == nil)
    }

    var computer: String {
        store.resolvedHostName(forInstanceUuid: instanceUuid, fallback: project.hostName)
    }

    var instanceUuid: String? {
        if let origin = project.originInstanceUuid, !origin.isEmpty { return origin }
        if case let .localHost(id, _) = store.selectedHostScope, !id.isEmpty, id != "unpaired", id != "auto" { return id }
        return nil
    }

    var snapshot: RepoBranchesSnapshot? {
        store.cachedRepoBranches(forRepoUri: project.workspaceUri, instanceUuid: instanceUuid)
    }

    var failure: SheetListFailure? {
        if showcase == .failed { return SheetListFailure(kind: .noAnswer) }
        return store.repoBranchFailureByKey[
            RepoBranchesSnapshot.cacheKey(repoUri: project.workspaceUri, instanceUuid: instanceUuid)
        ]
    }

    var isOffline: Bool {
        if let showcase { return showcase == .offline }
        guard !needsNoComputer else { return false }
        // To the store a computer that rejects the session is offline too. Here the sheet knows better.
        if failure?.kind == .signIn && store.isDeviceNetworkReachable { return false }
        let id = instanceUuid ?? store.activeHost.instanceId
        return store.displaySyncState(for: .localHost(id: id, name: project.hostName)) == .unavailable
    }

    /// Somebody is there to answer.
    var canAsk: Bool {
        !needsNoComputer && !isOffline && showcase == nil && !project.workspaceUri.isEmpty
    }
}

// MARK: - Asking the computer

private extension HomeBranchPickerSheet {
    func load() async {
        guard showcase == nil else {
            firstLoadEnded = showcase != .loading
            return
        }
        guard !needsNoComputer, !project.workspaceUri.isEmpty else {
            firstLoadEnded = true
            return
        }
        if canAsk {
            let hasNothing = branchSheet.rows.isEmpty
            firstLoadEnded = false
            if !hasNothing {
                do { try await Task.sleep(for: .seconds(PocketIonSpec.Wait.settle)) } catch { return }
            }
            await refresh(force: hasNothing)
            guard !Task.isCancelled else { return }
            firstLoadEnded = true
        }
        keepFresh(every: RepoBranchesSnapshot.defaultSheetRefreshInterval)
    }

    func refresh(force: Bool) async {
        await store.refreshRepoBranches(
            repoUri: project.workspaceUri, instanceUuidOverride: instanceUuid, forceRefresh: force
        )
    }

    func retry() {
        guard showcase == nil else {
            showcase = .loaded
            return
        }
        guard !isRetrying else { return }
        isRetrying = true
        Task {
            store.askAgainNow(instanceId: instanceUuid)
            if isOffline { await store.reconnectNow() }
            await refresh(force: true)
            isRetrying = false
        }
    }

    func pull() async {
        await refresh(force: true)
        guard !Task.isCancelled else { return }
        saysWhyAtTop = failure != nil
        if let whyNotRefreshed { AccessibilityNotification.Announcement(whyNotRefreshed).post() }
    }

    /// What is there narrows at once. If it is old, the computer is asked as well: it may have a branch the phone hasn't
    /// heard of.
    func askForQuery() {
        shown = RepoBranchesSnapshot.clientPageSize
        queryTask?.cancel()
        isAskingForQuery = false
        let fitsSomething = !branchSheet.rows.isEmpty
        guard !trimmedQuery.isEmpty, canAsk, BranchSheet.asksForQuery(
            fitsSomething: fitsSomething, fetchedAt: snapshot?.fetchedAt, hasFailed: failure != nil
        ) else { return }
        // Nothing fits yet: "No matches" waits for the answer.
        isAskingForQuery = !fitsSomething
        queryTask = Task {
            do { try await Task.sleep(for: .seconds(PocketIonSpec.Wait.typing)) } catch { return }
            isAskingForQuery = true
            await refresh(force: !fitsSomething)
            if !Task.isCancelled { isAskingForQuery = false }
        }
    }

    /// Without a list there is no row to tap, so the switch counts at once and the sheet stays open.
    func applySwitchWithoutRows() {
        if branchSheet.total == nil { storesSwitchAtOnce = true }
        guard storesSwitchAtOnce else { return }
        store.setHomeBranchSelection(
            projectId: project.id, branchName: initialSelectedBranch, createNewWorktree: createsWorktree
        )
    }

    func close() {
        queryTask?.cancel()
        guard showcase == nil, !needsNoComputer, !project.workspaceUri.isEmpty else { return }
        // Home looks less often.
        keepFresh(every: RepoBranchesSnapshot.defaultPeriodicRefreshInterval)
    }

    func keepFresh(every interval: TimeInterval) {
        store.startPeriodicRepoBranchRefresh(
            repoUri: project.workspaceUri,
            instanceUuidOverride: instanceUuid,
            interval: interval,
            immediateIfStale: false
        )
    }
}

// MARK: - Row

private struct HomeBranchRow: View {
    @Environment(\.appLanguage) private var lang
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize
    @ScaledMetric(relativeTo: .callout) private var nameSize = PocketIonTypography.Style.callout.basePointSize

    let branch: RepoBranchInfo
    let query: String
    let fetchedAt: Date
    let isChosen: Bool
    /// Checked out in another worktree, and the next conversation doesn't get its own.
    let isTaken: Bool
    let onSelect: () -> Void

    var body: some View {
        Button {
            if !isChosen { AntigravityHaptics.changed() }
            onSelect()
        } label: {
            AtPageNow { row(at: $0) }
        }
        .buttonStyle(.pocketIonRow)
        .disabled(isTaken)
        .accessibilityIdentifier("home-branch-option-\(branch.name)")
    }

    private func row(at page: PageNow) -> some View {
        PocketIonListRow(
            title: branch.name,
            titleParts: drawnName,
            titleLines: 2,
            titleWeight: .regular,
            subtitle: worktree,
            subtitleLineLimit: dynamicTypeSize > .xLarge ? 2 : 1,
            trailingValue: isChosen ? nil : time(.row, at: page),
            trailingValueSpoken: time(.voice, at: page),
            isSelected: isChosen
        )
    }

    private var worktree: String? {
        guard branch.isCheckedOutInAnotherWorktree else { return nil }
        let words = PocketIonWords.inAnotherWorktree(lang)
        return branch.displayWorktreePath.map { "\(words) · \($0)" } ?? words
    }

    private func time(_ style: PocketIonTime.Style, at page: PageNow) -> String? {
        // The computer may have answered since the page last read the clock.
        BranchSheet.time(
            branch, fetchedAt: fetchedAt, now: max(page.now, fetchedAt), timeZone: page.timeZone, style: style, lang
        )
    }

    private var drawnName: AttributedString {
        let parts = BranchSheet.nameParts(branch.name, query: query)
        return parts.enumerated().reduce(into: AttributedString()) { name, next in
            let (index, part) = next
            // A line may end between two parts as well, so all but the last are broken as if a letter followed.
            let text = index == parts.count - 1
                ? BranchSheet.breakable(part.text)
                : String(BranchSheet.breakable(part.text + "x").dropLast())
            var drawn = AttributedString(text)
            drawn.foregroundColor = part.look == .quiet ? AntigravityTheme.inkSecondary : AntigravityTheme.inkReading
            if part.look == .match { drawn.font = .system(size: nameSize, weight: .semibold) }
            name += drawn
        }
    }
}
