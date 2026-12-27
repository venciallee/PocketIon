import SwiftUI
import AntigravityData
#if canImport(UIKit)
import UIKit
#endif

/// Background tasks of a conversation, and its agents if it has a swarm (`v2-ios-activity`). With both there are two
/// tabs. A task, an agent or the discussion opens inside the same sheet.
public struct ConversationActivitySheetView: View {
    /// The states that need a network, for pictures and UI tests.
    public enum Showcase: Sendable {
        case offline
        case failed
        /// The swarm in front, and the computer hasn't answered yet.
        case loading
    }

    /// The sheet comes up first, so that it moves smoothly.
    private static let loadDelay: Duration = .milliseconds(450)

    @Bindable private var store: AntigravitySessionStore
    private let initialTab: ConversationActivityTab?
    private let preferredSwarmStepIndex: Int?
    private let rootAccessibilityId: String
    private let showcase: Showcase?

    private enum ActivityRoute: Hashable {
        case taskDetail(String)
        case workerDetail(String)
        case discussionBoard
    }

    @Environment(\.dismiss) private var dismiss

    @State private var selectedTab: ConversationActivityTab
    @State private var navPath: [ActivityRoute] = []
    @State private var showsFinished = true
    @State private var selectedBoardMemberFilter: String? = nil
    @State private var runningTasks: [BackgroundTaskItem]?
    @State private var runningTasksCascadeId: String?
    @State private var taskFailure: SheetListFailure?
    /// The conversation whose swarm was asked for: there is one, there is none, or `swarmBoardFailure` says what went wrong.
    @State private var swarmAnsweredFor: String?
    /// What failed before Retry was tapped. Set until the answer is there.
    @State private var retriedBody: SheetListState.Body?

    public init(
        store: AntigravitySessionStore,
        initialTab: ConversationActivityTab? = nil,
        initialTaskId: String? = nil,
        preferredSwarmStepIndex: Int? = nil,
        rootAccessibilityId: String = "sheet_activity_center",
        showcase: Showcase? = nil
    ) {
        self.store = store
        self.initialTab = initialTab
        self.preferredSwarmStepIndex = preferredSwarmStepIndex
        self.rootAccessibilityId = rootAccessibilityId
        self.showcase = showcase

        let snapshot = store.currentConversationActivitySnapshot(preferredSwarmStepIndex: preferredSwarmStepIndex)
        self._selectedTab = State(initialValue: initialTab ?? snapshot.defaultTab)
        if let initialTaskId, !initialTaskId.isEmpty {
            self._navPath = State(initialValue: [.taskDetail(initialTaskId)])
        }
    }

    private var lang: AppLanguage { store.appearancePreferences.language }

    private var snapshot: ConversationActivitySnapshot {
        store.currentConversationActivitySnapshot(preferredSwarmStepIndex: preferredSwarmStepIndex, runningTasks: runningTasks)
    }

    private var effectiveTab: ConversationActivityTab {
        if snapshot.showsTabSwitcher {
            return selectedTab
        }
        if initialTab == .swarm && !snapshot.hasTasks {
            return .swarm
        }
        return snapshot.hasSwarm && !snapshot.hasTasks ? .swarm : .tasks
    }

    private var rootNavigationTitle: String {
        if snapshot.showsTabSwitcher {
            return lang.t("Activity", "活动")
        }
        if effectiveTab == .swarm {
            return snapshot.swarmBoard?.title ?? lang.t("Agent Swarm", "多 Agent 协作")
        }
        return lang.t("Background tasks", "后台任务")
    }

    // MARK: - State

    private var isOffline: Bool {
        showcase == .offline || store.isOpenConversationOffline
    }

    private var failure: SheetListFailure? {
        if showcase == .failed { return SheetListFailure(kind: .noAnswer) }
        if store.needsGoogleSignIn { return SheetListFailure(kind: .signIn, isHostRefusal: false) }
        let swarmFailure = swarmAnsweredFor == store.activeCascadeId ? store.swarmBoardFailure : nil
        if isAboutSwarm { return swarmFailure }
        // Without a task there may still be a swarm.
        return taskFailure ?? (snapshot.hasAnyActivity ? nil : swarmFailure)
    }

    private var isRetrying: Bool { retriedBody != nil }

    /// Nothing is stored of the swarm, and the computer hasn't said whether there is one.
    private var isWaitingForSwarm: Bool {
        guard isAboutSwarm, !snapshot.hasAnyActivity else { return false }
        if isRetrying || showcase == .loading { return true }
        guard !isOffline, failure == nil, !store.isVerificationMode else { return false }
        return swarmAnsweredFor != store.activeCascadeId || store.isRefreshingSwarmBoard
    }

    /// The tasks come from the conversation, which is on the phone already, so there is nothing to wait for. Only Retry
    /// shows that it is asking again. A swarm comes from the computer.
    private var listState: SheetListState {
        .of(
            hasRows: snapshot.hasAnyActivity,
            isLoading: snapshot.hasAnyActivity ? isRetrying : isWaitingForSwarm,
            isOffline: isOffline,
            failure: failure,
            what: isAboutSwarm
                ? lang.t("load the Swarm board", "加载 Swarm 协作看板")
                : lang.t("load background tasks", "加载后台任务"),
            computer: store.openConversationComputerName(lang),
            language: lang,
            isPhoneOffline: store.hasPairedBackend && !store.isDeviceNetworkReachable
        )
    }

    private struct LoadRun: Hashable {
        let cascadeId: String
        let isOffline: Bool
    }

    private func loadRunningTasks() async {
        guard !store.isVerificationMode, store.activeSummary?.isCloud == false else { return }
        let cascadeId = store.activeCascadeId
        if runningTasksCascadeId != cascadeId {
            runningTasks = nil
            taskFailure = nil
            runningTasksCascadeId = cascadeId
        }
        do {
            let tasks = try await store.listRunningTasks()
            try Task.checkCancellation()
            runningTasks = tasks
            taskFailure = nil
        } catch {
            guard !Task.isCancelled, !SheetListFailure.isCancellation(error) else { return }
            taskFailure = SheetListFailure.from(error, channel: store.activeHost.channel)
        }
    }

    private func loadSwarm(forceRefresh: Bool) async {
        let cascadeId = store.activeCascadeId
        await store.refreshSwarmBoard(forceRefresh: forceRefresh)
        guard !Task.isCancelled else { return }
        swarmAnsweredFor = cascadeId
    }

    private func retry() {
        guard !isRetrying else { return }
        retriedBody = listState.body
        Task {
            if store.isOpenConversationOffline { await store.reconnectNow() }
            if isAboutSwarm || !snapshot.hasAnyActivity { await loadSwarm(forceRefresh: true) }
            await loadRunningTasks()
            retriedBody = nil
        }
    }

    // MARK: - Sheet

    public var body: some View {
        PocketIonSheetStack(path: $navPath) {
            sheet
        } destination: { route in
            switch route {
            case .taskDetail(let taskId): taskPage(taskId: taskId)
            case .workerDetail(let memberName): workerPage(memberName: memberName)
            case .discussionBoard: discussionPage
            }
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier(rootAccessibilityId)
        .pageNow()
        .task(id: "\(store.activeCascadeId)|\(initialTab == .swarm)|\(selectedTab == .swarm)") {
            guard !store.isVerificationMode else { return }
            guard initialTab == .swarm || selectedTab == .swarm || !snapshot.hasTasks else { return }
            try? await Task.sleep(for: Self.loadDelay)
            guard !Task.isCancelled else { return }
            await loadSwarm(forceRefresh: false)
        }
        // Again when the computer comes back while the sheet is open.
        .task(id: LoadRun(cascadeId: store.activeCascadeId, isOffline: isOffline)) {
            try? await Task.sleep(for: Self.loadDelay)
            guard !Task.isCancelled else { return }
            await loadRunningTasks()
        }
    }

    private var sheet: some View {
        let listState = listState
        let snapshot = snapshot
        return PocketIonModalSheet(
            .list,
            header: .title(rootNavigationTitle),
            action: refreshSwarm,
            state: sheetState(listState.body),
            // The tasks are on the phone, so there are grey rows for a swarm only.
            skeleton: isAboutSwarm ? .init("Swarm") : nil,
            lastRow: PocketIonSheetLastRow(listState.lastRow, retry: retry),
            identifiers: .init(close: "btn-activity-close", action: "btn-swarm-refresh", failed: "activity-failed"),
            onClose: { store.presentedSheet = nil }
        ) {
            if snapshot.showsTabSwitcher {
                PocketIonSheetTabs(tabs(snapshot), selection: $selectedTab, identifier: "activity-tabs")
            }
            if !snapshot.hasAnyActivity {
                EmptyActivity(lang: lang, isAboutSwarm: isAboutSwarm) {
                    Task { await loadSwarm(forceRefresh: true) }
                }
            } else if effectiveTab == .swarm {
                swarmTopologySection
            } else {
                ActivityTaskSections(snapshot: snapshot, isOffline: isOffline, showsFinished: $showsFinished) { task in
                    navPath.append(.taskDetail(task.id))
                }
            }
        }
    }

    /// Without tasks the sheet says it in its own words, unless something went wrong.
    private func sheetState(_ body: SheetListState.Body) -> PocketIonSheetState {
        // After Retry the card stays until the answer, also when the computer is back before its tasks are.
        let shown = snapshot.hasAnyActivity || isAboutSwarm ? body : retriedBody ?? body
        switch shown {
        case .loading:
            return .loading
        case .failed(let title, let message):
            return .failed(title: title, message: message, isRetrying: isRetrying, retry: retry)
        case .content, .empty:
            return .content
        }
    }

    private var isAboutSwarm: Bool {
        effectiveTab == .swarm || initialTab == .swarm
    }

    private var refreshSwarm: PocketIonSheetAction? {
        guard isAboutSwarm else { return nil }
        return PocketIonSheetAction(
            lang.t("Refresh Swarm", "刷新 Swarm"),
            systemImage: "arrow.clockwise",
            // Without a swarm the grey rows say it.
            isWorking: { store.isRefreshingSwarmBoard && snapshot.hasSwarm }
        ) {
            guard failure == nil else { return retry() }
            Task { await loadSwarm(forceRefresh: true) }
        }
    }

    private func tabs(_ snapshot: ConversationActivitySnapshot) -> [PocketIonSheetTabs<ConversationActivityTab>.Tab] {
        let lang = lang
        return [
            .init(.tasks, identifier: "tab-activity-tasks") { showsCount in
                let name = lang.t("Tasks", "任务")
                return showsCount ? "\(name) \(snapshot.tasks.count)" : name
            },
            .init(.swarm, identifier: "tab-activity-swarm") { showsCount in
                showsCount ? "Swarm \(snapshot.swarmMemberCount)" : "Swarm"
            },
        ]
    }

    // MARK: - Swarm Topology & Shared Notes Section (Board 097)

    @ViewBuilder
    private var swarmTopologySection: some View {
        if let board = snapshot.swarmBoard {
            let repoName = store.activeSummary?.projectSlug.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
            let branchName = store.activeSummary?.branchName.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
            let contextSubtitle: String = {
                let title = board.title.trimmingCharacters(in: .whitespacesAndNewlines)
                if !repoName.isEmpty && !title.isEmpty && title.caseInsensitiveCompare(repoName) != .orderedSame {
                    return "\(repoName) · \(title)"
                }
                return !title.isEmpty ? title : repoName
            }()

            VStack(alignment: .leading, spacing: 0) {
                if !contextSubtitle.isEmpty {
                    Text(contextSubtitle)
                        .font(.system(size: 13.5, weight: .medium))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .lineLimit(1)
                        .padding(.horizontal, PocketIonSpacing.s4)
                        .padding(.bottom, PocketIonSpacing.s10)
                }

                // Orchestrator Hero Card (Board 097)
                orchestratorHeroCard(board: board)

                // Hairline Topology Connectors + Parallel Worker Cards
                if !board.members.isEmpty {
                    let stemCount = min(board.members.count, 3)
                    HStack(spacing: PocketIonSpacing.s8) {
                        ForEach(0..<stemCount, id: \.self) { _ in
                            Rectangle()
                                .fill(AntigravityTheme.glassHairline)
                                .frame(width: 1, height: 16)
                                .frame(maxWidth: .infinity)
                        }
                    }
                    .accessibilityHidden(true)

                    if board.members.count <= 3 {
                        HStack(alignment: .top, spacing: PocketIonSpacing.s8) {
                            ForEach(board.members) { member in
                                swarmWorkerCard(member)
                                    .frame(maxWidth: .infinity)
                            }
                        }
                    } else {
                        ScrollView(.horizontal, showsIndicators: false) {
                            HStack(alignment: .top, spacing: PocketIonSpacing.s8) {
                                ForEach(board.members) { member in
                                    swarmWorkerCard(member)
                                        .frame(width: 126)
                                }
                            }
                        }
                    }
                }
            }

            sharedNotes(board: board, repoName: repoName, branchName: branchName)

            if !board.posts.isEmpty {
                VStack(alignment: .leading, spacing: PocketIonSpacing.s8) {
                    PocketIonSectionEyebrow(lang.t("Recent updates", "最新讨论"))

                    VStack(spacing: PocketIonSpacing.s8) {
                        ForEach(board.posts.prefix(3)) { post in
                            swarmPostCard(post)
                        }
                    }

                    if board.posts.count > 3 {
                        PocketIonCapsuleButton(
                            lang.t("View all \(board.posts.count) posts", "查看全部 \(board.posts.count) 条讨论"),
                            role: .secondary,
                            size: .regular,
                            isFullWidth: true
                        ) {
                            navPath.append(.discussionBoard)
                        }
                    }
                }
            }
        } else {
            Text(lang.t("No active Agent Swarm board found for this conversation.", "此对话暂无活跃的多 Agent 协作看板。"))
                .pocketIonFont(.subhead, maxPointSize: 17)
                .foregroundStyle(AntigravityTheme.inkSecondary)
                .padding(.top, PocketIonSpacing.s24)
        }
    }

    /// What the agents share: artifacts, their discussion and the branch.
    @ViewBuilder
    private func sharedNotes(board: SwarmBoardPayload, repoName: String, branchName: String) -> some View {
        let artifacts = Array(store.activeArtifacts.prefix(2))
        if !artifacts.isEmpty || !board.posts.isEmpty || !branchName.isEmpty {
            PocketIonSheetSection(lang.t("Shared notes", "共享记录")) {
                ForEach(artifacts) { artifact in
                    PocketIonListRow(
                        leading: .badge(systemName: "doc.text.fill", slot: .violet),
                        title: artifact.title,
                        subtitle: sharedArtifactSubtitle(artifact)
                    )
                }
                if !board.posts.isEmpty {
                    Button {
                        navPath.append(.discussionBoard)
                    } label: {
                        PocketIonListRow(
                            leading: .badge(systemName: "text.bubble.fill", slot: .ionBlue),
                            title: lang.t("Discussion board", "共享讨论板"),
                            subtitle: lang.t(
                                "\(board.posts.count) posts · \(board.members.count) agents",
                                "\(board.posts.count) 条讨论 · \(board.members.count) 个 Agent"
                            ),
                            showsChevron: true
                        )
                    }
                    .buttonStyle(.pocketIonRow)
                    .accessibilityIdentifier("btn-swarm-open-board")
                }
                if !branchName.isEmpty {
                    PocketIonListRow(
                        leading: .badge(systemName: "arrow.triangle.branch", slot: .emerald),
                        title: branchName,
                        titleLines: 2,
                        subtitle: repoName.isEmpty ? nil : repoName
                    )
                }
            }
        }
    }

    private func orchestratorHeroCard(board: SwarmBoardPayload) -> some View {
        let taskSummary: String = {
            if !snapshot.tasks.isEmpty {
                return lang.t(
                    "\(snapshot.tasks.count) tasks · \(snapshot.finishedTasks.count) of \(snapshot.tasks.count) done",
                    "\(snapshot.tasks.count) 项任务 · 已完成 \(snapshot.finishedTasks.count)/\(snapshot.tasks.count)"
                )
            }
            let totalWorkers = board.members.count
            let doneWorkers = board.members.filter { $0.status == .done }.count
            return lang.t(
                "\(totalWorkers) agents · \(doneWorkers) of \(totalWorkers) done",
                "\(totalWorkers) 个 Agent · 已完成 \(doneWorkers)/\(totalWorkers)"
            )
        }()

        return PocketIonSheetNestedCard {
            HStack(spacing: PocketIonSpacing.s12) {
                AntigravityIconBadge(systemName: "sparkles", slot: .ionBlue)

                VStack(alignment: .leading, spacing: PocketIonSpacing.s2) {
                    Text(lang.t("Orchestrator", "编排器"))
                        .font(.system(size: 16.5, weight: .bold))
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .lineLimit(1)
                    Text(taskSummary)
                        .font(.system(size: 13))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .lineLimit(1)
                }
                .frame(maxWidth: .infinity, alignment: .leading)

                AntigravityBrandMark(
                    size: 26,
                    statusDotColor: snapshot.waitingCount > 0 ? AntigravityTheme.statusWaiting : nil
                )
            }
            .padding(PocketIonSpacing.s14)
        }
    }

    private func swarmWorkerCard(_ member: SwarmMemberItem) -> some View {
        let descriptionText: String = {
            if let current = member.currentTask?.trimmingCharacters(in: .whitespacesAndNewlines), !current.isEmpty {
                return current
            }
            if !member.role.isEmpty {
                return member.role
            }
            return member.modelLabel
        }()

        return Button {
            navPath.append(.workerDetail(member.name))
        } label: {
            PocketIonSheetNestedCard {
                VStack(alignment: .leading, spacing: PocketIonSpacing.s6) {
                    AntigravityBrandMark(size: 22, statusDotColor: workerMarkDotColor(for: member.status))
                        .padding(.bottom, PocketIonSpacing.s2)

                    Text("@\(member.name)")
                        .font(.system(size: 14, weight: .bold))
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .lineLimit(1)
                        .truncationMode(.tail)

                    Text(descriptionText)
                        .font(.system(size: 12.5))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .lineLimit(2)
                        .multilineTextAlignment(.leading)

                    Spacer(minLength: PocketIonSpacing.s8)

                    Text(workerStatusCaption(member.status))
                        .font(.system(size: 12.5, weight: .semibold))
                        .foregroundStyle(workerStatusTextColor(for: member.status))
                        .lineLimit(1)
                }
                .padding(PocketIonSpacing.s12)
                .frame(maxWidth: .infinity, minHeight: 118, alignment: .topLeading)
            }
        }
        .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.975, pressedOpacity: 0.90))
        .accessibilityIdentifier("swarm-member-\(member.name)")
    }

    private func sharedArtifactSubtitle(_ artifact: ArtifactSnapshot) -> String {
        let trimmed = artifact.summary.trimmingCharacters(in: .whitespacesAndNewlines)
        if trimmed.isEmpty {
            return "v\(artifact.version)"
        }
        return "v\(artifact.version) · \(trimmed)"
    }

    /// A finished agent has no dot: nobody has to read it. The word says that it is done.
    private func workerMarkDotColor(for status: CortexStepStatus) -> Color? {
        switch status {
        case .waiting, .blocked: return AntigravityTheme.statusWaiting
        case .error: return AntigravityTheme.statusError
        default: return nil
        }
    }

    private func workerStatusCaption(_ status: CortexStepStatus) -> String {
        switch status {
        case .done: return lang.t("Done", "已完成")
        case .waiting, .blocked: return PocketIonWords.needsYou(lang)
        case .error: return lang.t("Failed", "失败")
        case .cancelled: return lang.t("Stopped", "已停止")
        default: return lang.t("Running", "运行中")
        }
    }

    private func workerStatusTextColor(for status: CortexStepStatus) -> Color {
        switch status {
        case .done: return PocketIonAccentSlot.emerald.textColor
        case .waiting, .blocked: return PocketIonAccentSlot.amber.textColor
        case .error: return PocketIonAccentSlot.coral.textColor
        case .cancelled: return AntigravityTheme.inkMuted
        default: return AntigravityTheme.inkSecondary
        }
    }

    private func workerStatusLine(_ status: CortexStepStatus) -> SheetRowLine {
        let tone: SheetRowLine.Tone = switch status {
        case .waiting, .blocked: .needsYou
        case .error: .failed
        default: .quiet
        }
        return SheetRowLine(workerStatusCaption(status), tone: tone)
    }

    // MARK: - Pages inside

    @ViewBuilder
    private func taskPage(taskId: String) -> some View {
        if let task = snapshot.tasks.first(where: { $0.id == taskId }) {
            ActivityTaskPage(task: task, isOffline: isOffline) {
                if let subId = task.subagentId {
                    store.stopSubagent(subId)
                } else if let bgId = task.backgroundTaskId {
                    store.cancelBackgroundTask(bgId)
                }
            }
        } else {
            gonePage(lang.t("This task is no longer available.", "该任务已不存在。"))
        }
    }

    @ViewBuilder
    private func workerPage(memberName: String) -> some View {
        if let board = snapshot.swarmBoard, let member = board.members.first(where: { $0.name == memberName }) {
            PocketIonModalSheet(
                .list,
                header: .title("@\(member.name)", wayOut: .back),
                identifiers: .init(back: "btn-activity-back")
            ) {
                PocketIonSheetPageHeading(title: member.role.isEmpty ? "@\(member.name)" : member.role) {
                    PocketIonRowLineText(line: workerStatusLine(member.status))
                }
                workerFacts(member, board: board)
                workerAssignment(member)
                workerPosts(board.posts.filter { Self.isAbout(member.name, $0) }, name: member.name)
                workerButtons(member)
            }
            .accessibilityElement(children: .contain)
            .accessibilityIdentifier("sheet_swarm_worker_detail")
        } else {
            gonePage(lang.t("Agent not found.", "未找到该 Agent。"))
        }
    }

    private func workerFacts(_ member: SwarmMemberItem, board: SwarmBoardPayload) -> some View {
        PocketIonSheetSection {
            if !member.modelLabel.isEmpty {
                PocketIonListRow(
                    title: lang.t("Model", "模型"),
                    titleWeight: .regular,
                    trailingValue: member.modelLabel
                )
            }
            if let wake = member.wakeMode, !wake.isEmpty {
                PocketIonListRow(title: lang.t("Wakes up", "唤醒方式"), titleWeight: .regular, trailingValue: wake)
            }
            PocketIonListRow(title: lang.t("Swarm", "协作"), titleWeight: .regular, subtitle: board.title)
        }
    }

    @ViewBuilder
    private func workerAssignment(_ member: SwarmMemberItem) -> some View {
        if let assignment = member.currentTask?.trimmingCharacters(in: .whitespacesAndNewlines), !assignment.isEmpty {
            PocketIonSheetSection(lang.t("Assignment", "当前分配")) { words(assignment) }
        }
    }

    private func workerPosts(_ posts: [SwarmBoardPost], name: String) -> some View {
        VStack(alignment: .leading, spacing: PocketIonSpacing.s8) {
            PocketIonSectionEyebrow(lang.t("Board posts · \(posts.count)", "相关讨论 · \(posts.count)"))
            if posts.isEmpty {
                PocketIonSheetSection {
                    words(lang.t("No board posts mentioning @\(name) yet.", "暂无涉及 @\(name) 的讨论记录。"))
                }
            } else {
                ForEach(posts) { swarmPostCard($0) }
            }
        }
    }

    @ViewBuilder
    private func workerButtons(_ member: SwarmMemberItem) -> some View {
        let conversationId = member.conversationId?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        let hasOwnConversation = !conversationId.isEmpty && conversationId != store.activeCascadeId
        VStack(spacing: PocketIonSpacing.s12) {
            if hasOwnConversation {
                PocketIonCapsuleButton(
                    lang.t("Open @\(member.name)’s conversation", "查看 @\(member.name) 对话"),
                    systemImage: "arrow.up.right.square",
                    role: .prominent,
                    size: .large,
                    isFullWidth: true,
                    accessibilityIdentifier: "btn-swarm-open-worker-\(member.name)"
                ) {
                    store.selectSwarmWorker(conversationId, name: member.name)
                    closeSheet()
                }
            }
            PocketIonCapsuleButton(
                lang.t("Message @\(member.name) in the conversation", "在主对话中 @\(member.name)"),
                systemImage: "at",
                role: hasOwnConversation ? .secondary : .prominent,
                size: .large,
                isFullWidth: true,
                accessibilityIdentifier: "btn-swarm-mention-\(member.name)"
            ) {
                store.prefillSwarmMentionInComposer(member.name)
                closeSheet()
            }
        }
    }

    private var discussionPage: some View {
        let board = snapshot.swarmBoard
        let posts = (board?.posts ?? []).filter { post in
            selectedBoardMemberFilter.map { Self.isAbout($0, post) } ?? true
        }
        return PocketIonModalSheet(
            .list,
            header: .title(lang.t("Discussion board", "共享讨论板"), wayOut: .back),
            identifiers: .init(back: "btn-activity-back")
        ) {
            if let members = board?.members, !members.isEmpty { boardFilters(members) }
            if posts.isEmpty {
                PocketIonSheetSection { words(lang.t("No board posts for this filter.", "当前筛选条件下暂无讨论帖。")) }
            } else {
                LazyVStack(alignment: .leading, spacing: PocketIonSpacing.s12) {
                    ForEach(posts) { swarmPostCard($0) }
                }
            }
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("sheet_swarm_discussion_board")
    }

    private func boardFilters(_ members: [SwarmMemberItem]) -> some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: PocketIonSpacing.s8) {
                boardFilterPill(
                    label: lang.t("All", "全部"),
                    isSelected: selectedBoardMemberFilter == nil,
                    dotColor: nil
                ) {
                    selectedBoardMemberFilter = nil
                }
                ForEach(members) { member in
                    let isSelected = selectedBoardMemberFilter == member.name
                    boardFilterPill(
                        label: "@\(member.name)",
                        isSelected: isSelected,
                        dotColor: statusTint(for: member.status)
                    ) {
                        selectedBoardMemberFilter = isSelected ? nil : member.name
                    }
                }
            }
        }
    }

    private static func isAbout(_ name: String, _ post: SwarmBoardPost) -> Bool {
        post.authorName.caseInsensitiveCompare(name) == .orderedSame
            || post.mentions.contains { $0.caseInsensitiveCompare(name) == .orderedSame }
            || post.bodyMarkdown.localizedCaseInsensitiveContains("@\(name)")
    }

    private func gonePage(_ message: String) -> some View {
        PocketIonModalSheet(
            .list,
            header: .title(lang.t("Details", "详情"), wayOut: .back),
            state: .empty(title: message, message: ""),
            identifiers: .init(back: "btn-activity-back")
        ) {
            EmptyView()
        }
    }

    // MARK: - Shared Subcomponents

    private func words(_ text: String) -> some View {
        Text(text)
            .pocketIonFont(.callout)
            .foregroundStyle(AntigravityTheme.inkReading)
            .frame(maxWidth: .infinity, alignment: .leading)
            .pocketIonSheetRow(lines: 1, hasIcon: false)
    }

    private func swarmPostCard(_ post: SwarmBoardPost) -> some View {
        PocketIonSheetNestedCard(cornerRadius: PocketIonRadii.card) {
            VStack(alignment: .leading, spacing: PocketIonSpacing.s6) {
                HStack(spacing: PocketIonSpacing.s6) {
                    Text("@\(post.authorName)")
                        .font(.system(size: 13, weight: .bold, design: .monospaced))
                        .foregroundStyle(PocketIonAccentSlot.ionBlue.textColor)
                    if !post.mentions.isEmpty {
                        Text("→ " + post.mentions.map { "@\($0)" }.joined(separator: " "))
                            .font(.system(size: 11.5, weight: .medium, design: .monospaced))
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                            .lineLimit(1)
                    }
                    Spacer()
                    if PocketIonTime.isKnown(post.createdAt) {
                        RowTime(id: post.id, at: post.createdAt, language: lang)
                    } else if let ts = post.timestampLabel, !ts.isEmpty {
                        Text(ts)
                            .pocketIonFont(.footnote)
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                    }
                }
                Text(post.bodyMarkdown)
                    .pocketIonFont(.subhead, maxPointSize: 17)
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .fixedSize(horizontal: false, vertical: true)
            }
            .padding(PocketIonSpacing.s14)
            .frame(maxWidth: .infinity, alignment: .leading)
        }
    }

    private func boardFilterPill(
        label: String,
        isSelected: Bool,
        dotColor: Color?,
        action: @escaping () -> Void
    ) -> some View {
        Button {
            AntigravityHaptics.selection()
            action()
        } label: {
            HStack(spacing: PocketIonSpacing.s6) {
                if let dotColor {
                    Circle()
                        .fill(isSelected ? AntigravityTheme.pillActiveForeground : dotColor)
                        .frame(width: 7, height: 7)
                }
                Text(label)
                    .font(.system(size: 12.5, weight: .semibold, design: dotColor != nil ? .monospaced : .default))
            }
            .foregroundStyle(isSelected ? AntigravityTheme.pillActiveForeground : AntigravityTheme.inkReading)
            .padding(.horizontal, PocketIonMetrics.FilterPill.horizontalPadding)
            .frame(height: PocketIonMetrics.FilterPill.height)
            .background(
                isSelected ? AntigravityTheme.pillActiveBackground : AntigravityTheme.surfaceWell,
                in: Capsule()
            )
        }
        .buttonStyle(AntigravityTactileButtonStyle())
    }

    private func statusSlot(for status: CortexStepStatus) -> PocketIonAccentSlot {
        switch status {
        case .done: return .emerald
        case .waiting, .blocked: return .amber
        case .error: return .coral
        case .cancelled: return .neutral
        default: return .ionBlue
        }
    }

    private func statusTint(for status: CortexStepStatus) -> Color {
        statusSlot(for: status).swatchColor
    }

    private func closeSheet() {
        store.presentedSheet = nil
        dismiss()
    }

}

// MARK: - Chat Top-Bar Right Liquid Glass Activity Cluster (Isolated Leaf Views)

/// Isolated leaf view rendering the top-right Liquid Glass capsule unifying
/// the circular Activity progress/count badge and the `•••` overflow menu on iOS.
/// Auto-collapses to the clean `•••` button when the conversation has no tasks or Swarm.
internal struct ChatHeaderActivityMenuCluster<MenuContent: View>: View {
    @Bindable var store: AntigravitySessionStore
    let hasPersistedConversation: Bool
    let showActivityRing: Bool
    @ViewBuilder let menuContent: () -> MenuContent

    private var lang: AppLanguage { store.appearancePreferences.language }

    private var snapshot: ConversationActivitySnapshot {
        guard showActivityRing else { return .empty }
        return store.currentConversationActivitySnapshot()
    }

    var body: some View {
        let activity = snapshot
        if activity.hasAnyActivity {
            AntigravityGlassEffectGroup(spacing: 0) {
                HStack(spacing: 0) {
                    Button {
                        AntigravityHaptics.selection()
                        store.presentedSheet = .activityCenter(initialTab: nil, initialTaskId: nil)
                    } label: {
                        ChatActivityCircularRingBadge(
                            count: activity.badgeCount,
                            progress: activity.completionFraction,
                            hasWaiting: activity.waitingCount > 0,
                            isRunning: activity.activeCount > 0
                        )
                        .padding(.leading, 7)
                        .padding(.trailing, 5)
                        .frame(minHeight: 36)
                        .contentShape(Rectangle())
                    }
                    .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.94, pressedOpacity: 0.88))
                    .accessibilityLabel(
                        lang.t(
                            "Background tasks and Swarm (\(activity.badgeCount))",
                            "后台任务与协作 (\(activity.badgeCount))"
                        )
                    )
                    .accessibilityIdentifier("btn-chat-activity")

                    Rectangle()
                        .fill(AntigravityTheme.glassHairline)
                        .frame(width: 1, height: 16)

                    Menu {
                        menuContent()
                    } label: {
                        Image(systemName: "ellipsis")
                            .font(.system(size: 15, weight: .semibold))
                            .foregroundStyle(AntigravityTheme.inkReading)
                            .frame(width: 38, height: 36)
                            .contentShape(Rectangle())
                    }
                    .accessibilityLabel(lang.t("More options", "更多操作"))
                    .accessibilityIdentifier("btn-chat-more")
                }
                .antigravityFlatLiquidGlass(in: Capsule(), isInteractive: true)
                .frame(minHeight: AntigravityTheme.minTouchTargetPt)
            }
            .fixedSize()
        } else {
            Menu {
                menuContent()
            } label: {
                Image(systemName: "ellipsis")
                    .font(.system(size: 15, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .frame(width: 38, height: 38)
                    .antigravityLiquidGlass(in: Circle(), isInteractive: true)
                    .frame(
                        minWidth: AntigravityTheme.minTouchTargetPt,
                        minHeight: AntigravityTheme.minTouchTargetPt
                    )
                    .contentShape(Rectangle())
            }
            .accessibilityLabel(lang.t("More options", "更多操作"))
            .accessibilityIdentifier("btn-chat-more")
        }
    }
}

/// Compact circular progress/count ring matching the top-right badge with PocketIon v2 semantic tokens.
internal struct ChatActivityCircularRingBadge: View {
    let count: Int
    let progress: Double
    let hasWaiting: Bool
    let isRunning: Bool

    private var ringColor: Color {
        if hasWaiting { return AntigravityTheme.statusWaiting }
        if isRunning { return AntigravityTheme.accentPeriwinkle }
        return AntigravityTheme.inkSecondary
    }

    var body: some View {
        ZStack(alignment: .topTrailing) {
            ZStack {
                Circle()
                    .stroke(AntigravityTheme.glassHairline, lineWidth: 2.2)
                    .frame(width: 24, height: 24)

                Circle()
                    .trim(from: 0, to: CGFloat(min(1.0, max(0.08, progress))))
                    .stroke(ringColor, style: StrokeStyle(lineWidth: 2.2, lineCap: .round))
                    .rotationEffect(.degrees(-90))
                    .frame(width: 24, height: 24)

                Text(count > 99 ? "99+" : "\(count)")
                    .font(.system(size: count > 99 ? 8 : 10, weight: .bold, design: .rounded))
                    .monospacedDigit()
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .lineLimit(1)
                    .minimumScaleFactor(0.7)
            }
            if hasWaiting {
                Circle()
                    .fill(AntigravityTheme.statusWaiting)
                    .frame(width: 7, height: 7)
                    .offset(x: 2, y: -1)
            }
        }
    }
}

/// Vertical-bar toolbar item variant for iPhone Duo / iPad layouts.
internal struct ChatHeaderActivityToolbarButton: View {
    @Bindable var store: AntigravitySessionStore

    private var lang: AppLanguage { store.appearancePreferences.language }

    var body: some View {
        let activity = store.currentConversationActivitySnapshot()
        if activity.hasAnyActivity {
            Button {
                AntigravityHaptics.selection()
                store.presentedSheet = .activityCenter(initialTab: nil, initialTaskId: nil)
            } label: {
                Label(
                    lang.t("Tasks \(activity.badgeCount)", "任务 \(activity.badgeCount)"),
                    systemImage: activity.hasSwarm && !activity.hasTasks ? "hexagon.fill" : "terminal"
                )
            }
            .accessibilityIdentifier("toolbar-chat-activity")
        }
    }
}

/// No task and no swarm, and what would be here.
private struct EmptyActivity: View {
    let lang: AppLanguage
    let isAboutSwarm: Bool
    let refresh: () -> Void

    var body: some View {
        VStack(spacing: PocketIonSpacing.s12) {
            AntigravityBrandMark(size: 36)
            Text(
                isAboutSwarm
                    ? lang.t("No active Swarm found", "暂未检测到活跃的 Swarm")
                    : lang.t("No background tasks yet", "暂无后台任务")
            )
            .pocketIonFont(.headline, maxPointSize: 20)
            .foregroundStyle(AntigravityTheme.inkReading)
            Text(
                isAboutSwarm
                    ? lang.t(
                        "Start a /swarm conversation or tap Refresh to load the latest roster and board posts.",
                        "发起 /swarm 协作或点击刷新以拉取最新的成员状态与共享讨论板。"
                    )
                    : lang.t(
                        "Shell commands, subagents, workflows and the agents of a swarm in this conversation show up here.",
                        "当前对话运行的终端命令、子 Agent、工作流与多 Agent 协作状态会显示在这里。"
                    )
            )
            .pocketIonFont(.footnote, maxPointSize: 16)
            .foregroundStyle(AntigravityTheme.inkSecondary)
            .multilineTextAlignment(.center)
            .padding(.horizontal, PocketIonSpacing.s28)

            if isAboutSwarm {
                PocketIonCapsuleButton(
                    lang.t("Refresh Swarm", "刷新 Swarm"),
                    systemImage: "arrow.clockwise",
                    role: .secondary,
                    size: .regular,
                    accessibilityIdentifier: "btn-swarm-empty-refresh",
                    action: refresh
                )
                .padding(.top, PocketIonSpacing.s4)
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .accessibilityIdentifier("activity-empty-state")
    }
}
