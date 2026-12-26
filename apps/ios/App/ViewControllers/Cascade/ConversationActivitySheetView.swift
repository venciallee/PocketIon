import SwiftUI
import AntigravityData
#if canImport(UIKit)
import UIKit
#endif

/// Unified native iOS Activity Sheet combining Background Tasks (Shell / Subagent / Workflow)
/// and `/swarm` Multi-Agent Collaboration inside a single partial-detent Liquid Glass sheet
/// aligned 1:1 with PocketIon v2 Boards `096` (`Tasks`) and `097` (`Swarm`).
public struct ConversationActivitySheetView: View {
    @Bindable private var store: AntigravitySessionStore
    private let initialTab: ConversationActivityTab?
    private let initialTaskId: String?
    private let preferredSwarmStepIndex: Int?
    private let rootAccessibilityId: String

    private enum ActivityRoute: Hashable {
        case taskDetail(String)
        case workerDetail(String)
        case discussionBoard
    }

    @Environment(\.dismiss) private var dismiss
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    @State private var selectedTab: ConversationActivityTab
    @State private var navPath: [ActivityRoute] = []
    @State private var isFinishedExpanded: Bool
    @State private var selectedBoardMemberFilter: String? = nil
    @State private var copiedTargetKey: String? = nil

    public init(
        store: AntigravitySessionStore,
        initialTab: ConversationActivityTab? = nil,
        initialTaskId: String? = nil,
        preferredSwarmStepIndex: Int? = nil,
        rootAccessibilityId: String = "sheet_activity_center"
    ) {
        self.store = store
        self.initialTab = initialTab
        self.initialTaskId = initialTaskId
        self.preferredSwarmStepIndex = preferredSwarmStepIndex
        self.rootAccessibilityId = rootAccessibilityId

        let snapshot = store.currentConversationActivitySnapshot(preferredSwarmStepIndex: preferredSwarmStepIndex)
        let resolvedTab = initialTab ?? snapshot.defaultTab
        self._selectedTab = State(initialValue: resolvedTab)
        let hasActiveWork = !snapshot.activeTasks.isEmpty
        let shouldExpandFinishedInitially = !hasActiveWork || snapshot.finishedTasks.count <= 4
        self._isFinishedExpanded = State(initialValue: shouldExpandFinishedInitially)
        if let initialTaskId, !initialTaskId.isEmpty {
            self._navPath = State(initialValue: [.taskDetail(initialTaskId)])
        }
    }

    private var lang: AppLanguage { store.appearancePreferences.language }

    @State private var runningTasks: [BackgroundTaskItem]?
    @State private var hasReadTasks = false
    @State private var tasksFailure: SheetListFailure?
    /// This computer has no list of running tasks: what is on the page comes from the messages alone.
    @State private var isTaskListUnsupported = false
    /// Retry in the line above tasks that are on the page.
    @State private var isRetryingTasks = false
    /// The grey rows have the room: what came in the meantime waits with them.
    @State private var isShowingBars = false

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
            return lang.t("Activity", "协作与任务")
        }
        if effectiveTab == .swarm {
            return snapshot.swarmBoard?.title ?? lang.t("Agent Swarm", "多代理协作")
        }
        return lang.t("Background tasks", "后台任务")
    }

    public var body: some View {
        NavigationStack(path: $navPath) {
            rootListView
                .toolbar(.hidden, for: .navigationBar)
                .navigationDestination(for: ActivityRoute.self) { route in
                    switch route {
                    case .taskDetail(let taskId):
                        taskDetailScreen(taskId: taskId)
                            .toolbar(.hidden, for: .navigationBar)
                    case .workerDetail(let memberName):
                        workerDetailScreen(memberName: memberName)
                            .toolbar(.hidden, for: .navigationBar)
                    case .discussionBoard:
                        discussionBoardScreen
                            .toolbar(.hidden, for: .navigationBar)
                    }
                }
        }
        .task(
            id: "\(store.activeCascadeId)|\(initialTab == .swarm)|\(selectedTab == .swarm)|\(store.canAskConversationComputer)"
        ) {
            guard !store.isVerificationMode else { return }
            let shouldLazyLoadSwarm = initialTab == .swarm || selectedTab == .swarm || !snapshot.hasTasks
            guard shouldLazyLoadSwarm else { return }
            // Defer sheet-open refresh past presentation spring settle (~450ms) to keep detent motion 120fps.
            try? await Task.sleep(for: .milliseconds(450))
            guard !Task.isCancelled else { return }
            await store.refreshSwarmBoard(forceRefresh: false)
        }
        .antigravityLiquidGlassSheetSurface(isNativeSheet: true)
        .accessibilityIdentifier(rootAccessibilityId)
        .pageNow()
        .onChange(of: store.activeCascadeId) {
            runningTasks = nil
            hasReadTasks = false
            tasksFailure = nil
            isTaskListUnsupported = false
        }
        .task(id: "\(store.activeCascadeId)|\(store.canAskConversationComputer)") {
            try? await Task.sleep(for: .milliseconds(450))
            guard !Task.isCancelled else { return }
            await readTasks()
        }
    }

    /// Only a computer has such a list; without a way to it nobody answers.
    private var asksForTasks: Bool {
        !store.isVerificationMode && store.activeSummary?.isCloud == false
    }

    private func readTasks() async {
        guard asksForTasks, store.canAskConversationComputer else { return }
        do {
            let tasks = try await store.listRunningTasks()
            try Task.checkCancellation()
            runningTasks = tasks
            tasksFailure = nil
            hasReadTasks = true
        } catch {
            guard !Task.isCancelled else { return }
            let channel = store.connectionChannel(of: store.activeSummary?.originInstanceUuid)
            tasksFailure = SheetListFailure.from(error, channel: channel)
            isTaskListUnsupported = tasksFailure == nil
            hasReadTasks = isTaskListUnsupported
        }
    }

    private func retryTasks() async {
        await store.reachConversationComputer()
        await readTasks()
    }

    // MARK: - Root List View (Boards 096 & 097)

    private var rootListView: some View {
        VStack(spacing: 0) {
            PocketIonSheetHeaderBar(
                title: rootNavigationTitle,
                horizontalPadding: PocketIonSpacing.s16
            ) {
                EmptyView()
            } trailing: {
                HStack(spacing: PocketIonSpacing.s8) {
                    if effectiveTab == .swarm || initialTab == .swarm {
                        SwarmSheetRefreshLeafButton(store: store, lang: lang, hasBoard: snapshot.swarmBoard != nil)
                    }
                    PocketIonSheetNestedIconButton(
                        systemImage: "xmark",
                        diameter: 40,
                        iconSize: 15,
                        iconWeight: .bold,
                        accessibilityLabel: lang.t("Close", "关闭"),
                        accessibilityIdentifier: "btn-activity-close",
                        action: closeSheet
                    )
                }
            }
            .padding(.top, PocketIonSpacing.s14)
            .padding(.bottom, PocketIonSpacing.s10)

            if snapshot.hasAnyActivity && !isShowingBars { failureLine }
            if snapshot.showsTabSwitcher {
                AntigravitySegmentedPill(
                    options: [ConversationActivityTab.tasks, ConversationActivityTab.swarm],
                    selected: selectedTab,
                    minItemHeight: 32,
                    trackBackground: AntigravityTheme.surfaceSegmentedTrack,
                    cornerRadius: 19,
                    label: { tab in
                        switch tab {
                        case .tasks:
                            return lang.t("Tasks \(snapshot.tasks.count)", "任务 \(snapshot.tasks.count)")
                        case .swarm:
                            return "Swarm \(snapshot.swarmMemberCount)"
                        }
                    },
                    accessibilityId: { tab in
                        tab == .tasks ? "tab-activity-tasks" : "tab-activity-swarm"
                    },
                    onSelect: { tab in
                        selectedTab = tab
                    }
                )
                .padding(.horizontal, PocketIonSpacing.s16)
                .padding(.bottom, PocketIonSpacing.s14)
            }

            if !snapshot.hasAnyActivity || isShowingBars {
                NothingInActivity(
                    store: store,
                    lang: lang,
                    isSwarmFocused: effectiveTab == .swarm || initialTab == .swarm,
                    hasActivity: snapshot.hasAnyActivity,
                    hasReadTasks: hasReadTasks || !asksForTasks,
                    tasksFailure: tasksFailure,
                    isShowingBars: $isShowingBars,
                    retryTasks: retryTasks
                )
            } else {
                ScrollView {
                    LazyVStack(alignment: .leading, spacing: PocketIonSpacing.sectionGap) {
                        if effectiveTab == .swarm {
                            swarmTopologySection
                        } else {
                            tasksListSections
                        }
                    }
                    .padding(.horizontal, PocketIonSpacing.s16)
                    .padding(.top, PocketIonSpacing.s4)
                    .padding(.bottom, PocketIonSpacing.s24)
                }
                .antigravitySoftVerticalScrollEdges()
            }
        }
    }

    /// What is on the page stays, and one line says that it may be old.
    @ViewBuilder
    private var failureLine: some View {
        if effectiveTab == .swarm {
            SwarmFailureLine(store: store, lang: lang)
        } else if tasksFailure != nil {
            LoadFailedLine(
                text: PocketIonWords.couldnt(ActivityWords.loadTasks(lang), lang),
                isWorking: isRetryingTasks,
                retryIdentifier: "btn-activity-tasks-retry"
            ) {
                isRetryingTasks = true
                Task {
                    await retryTasks()
                    isRetryingTasks = false
                }
            }
            .padding(.horizontal, PocketIonSpacing.s16)
            .padding(.bottom, PocketIonSpacing.s10)
        } else if isTaskListUnsupported {
            Text(lang.t("Background tasks unavailable", "暂时无法读取后台任务")).font(.footnote)
        }
    }

    // MARK: - Background Tasks Sections (Board 096)

    @ViewBuilder
    private var tasksListSections: some View {
        let waiting = snapshot.waitingTasks
        let running = snapshot.runningTasks
        let finished = snapshot.finishedTasks

        if !waiting.isEmpty {
            VStack(alignment: .leading, spacing: PocketIonSpacing.s8) {
                PocketIonSectionEyebrow(lang.t("Needs you", "需要确认"))
                tasksGroupedCard(waiting)
            }
        }

        if !running.isEmpty {
            VStack(alignment: .leading, spacing: PocketIonSpacing.s8) {
                PocketIonSectionEyebrow(lang.t("Running", "运行中"))
                tasksGroupedCard(running)
            }
        }

        if !finished.isEmpty {
            VStack(alignment: .leading, spacing: PocketIonSpacing.s8) {
                Button {
                    AntigravityHaptics.selection()
                    withAnimation(AntigravityMotion.disclosure(reduceMotion: reduceMotion)) {
                        isFinishedExpanded.toggle()
                    }
                } label: {
                    HStack(spacing: PocketIonSpacing.s6) {
                        Text(lang.t("Finished", "已完成"))
                            .pocketIonFont(.eyebrow, maxPointSize: 16)
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                        Image(systemName: isFinishedExpanded ? "chevron.down" : "chevron.right")
                            .font(.system(size: 10.5, weight: .semibold))
                            .foregroundStyle(AntigravityTheme.inkMuted)
                        Spacer()
                    }
                    .padding(.horizontal, PocketIonSpacing.s4)
                    .frame(minHeight: 24)
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)

                if isFinishedExpanded {
                    tasksGroupedCard(finished)
                }
            }
        }
    }

    private func tasksGroupedCard(_ items: [ConversationActivityTask]) -> some View {
        PocketIonSheetNestedCard(cornerRadius: PocketIonRadii.groupInSheet) {
            LazyVStack(spacing: 0) {
                ForEach(Array(items.enumerated()), id: \.element.id) { index, task in
                    Button {
                        AntigravityHaptics.selection()
                        navPath.append(.taskDetail(task.id))
                    } label: {
                        HStack(alignment: .center, spacing: PocketIonSpacing.rowLeadToTextGap) {
                            taskLeadSlot(for: task)
                                .frame(
                                    width: PocketIonSpacing.rowLeadSlotWidth,
                                    height: PocketIonSpacing.rowLeadSlotHeight
                                )

                            VStack(alignment: .leading, spacing: 3) {
                                Text(task.title)
                                    .font(.system(size: 15.5, weight: .semibold))
                                    .foregroundStyle(AntigravityTheme.inkReading)
                                    .lineLimit(2)
                                    .multilineTextAlignment(.leading)

                                Text(taskSubtitle(for: task))
                                    .font(.system(size: 13))
                                    .foregroundStyle(AntigravityTheme.inkSecondary)
                                    .lineLimit(1)
                            }
                            .frame(maxWidth: .infinity, alignment: .leading)

                            taskTrailingAccessory(for: task)
                        }
                        .padding(.leading, PocketIonSpacing.rowLeadingInset)
                        .padding(.trailing, PocketIonSpacing.rowTrailingInset)
                        .padding(.vertical, PocketIonSpacing.s12)
                        .frame(minHeight: PocketIonSpacing.listRowHeightSubtitle)
                        .contentShape(Rectangle())
                    }
                    .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.985, pressedOpacity: 0.90))
                    .accessibilityIdentifier("activity-task-row-\(task.id)")

                    if index < items.count - 1 {
                        PocketIonInsetDivider()
                    }
                }
            }
        }
    }

    private func taskLeadSlot(for task: ConversationActivityTask) -> some View {
        let badge = task.leadBadge
        return AntigravityIconBadge(
            systemName: badge.systemName,
            slot: accentSlot(for: badge.slot)
        )
    }

    private func accentSlot(for badgeSlot: ActivityTaskBadgeSlot) -> PocketIonAccentSlot {
        switch badgeSlot {
        case .amber: return .amber
        case .ionBlue: return .ionBlue
        case .coral: return .coral
        case .emerald: return .emerald
        }
    }

    @ViewBuilder
    private func taskTrailingAccessory(for task: ConversationActivityTask) -> some View {
        if task.isWaiting {
            Text(lang.t("Review", "审批"))
                .font(.system(size: 14, weight: .semibold))
                .foregroundStyle(AntigravityTheme.monochromeCTAForeground)
                .padding(.horizontal, PocketIonSpacing.s14)
                .frame(height: 34)
                .background(AntigravityTheme.monochromeCTABackground, in: Capsule())
        } else if task.isRunning {
            Group {
                if let start = task.startedAt {
                    RunningClock(since: start, language: lang)
                } else {
                    Text(taskRunningTrailingLabel(for: task))
                }
            }
            .pocketIonFont(.footnote, maxPointSize: 16)
            .foregroundStyle(AntigravityTheme.inkSecondary)
            .lineLimit(1)
            .fixedSize()
            .layoutPriority(1)
        } else {
            Image(systemName: "chevron.right")
                .font(.system(size: 12, weight: .semibold))
                .foregroundStyle(AntigravityTheme.inkMuted)
        }
    }

    private func taskSubtitle(for task: ConversationActivityTask) -> String {
        if task.isWaiting, let approval = task.waitingApprovalTitle?.trimmingCharacters(in: .whitespacesAndNewlines), !approval.isEmpty {
            return approval
        }
        return task.subtitleLine(for: lang)
    }

    private func taskRunningTrailingLabel(for task: ConversationActivityTask) -> String {
        if let dur = task.durationText(for: lang), dur.lowercased() != "running" {
            return dur
        }
        return task.kindDisplayTitle(for: lang)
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

            // Shared Notes Card (truthful conversation artifacts, board posts, and active branch)
            let artifacts = Array(store.activeArtifacts.prefix(2))
            let hasSharedNotes = !artifacts.isEmpty || !board.posts.isEmpty || !branchName.isEmpty
            if hasSharedNotes {
                VStack(alignment: .leading, spacing: PocketIonSpacing.s8) {
                    PocketIonSectionEyebrow(lang.t("Shared notes", "共享记录"))

                    PocketIonSheetNestedCard(cornerRadius: PocketIonRadii.groupInSheet) {
                        let hasBoardRow = !board.posts.isEmpty
                        let hasBranchRow = !branchName.isEmpty

                        ForEach(Array(artifacts.enumerated()), id: \.element.id) { idx, artifact in
                            HStack(spacing: PocketIonSpacing.rowLeadToTextGap) {
                                AntigravityIconBadge(systemName: "doc.text.fill", slot: .violet)
                                VStack(alignment: .leading, spacing: 2) {
                                    Text(artifact.title)
                                        .font(.system(size: 15, weight: .semibold))
                                        .foregroundStyle(AntigravityTheme.inkReading)
                                        .lineLimit(1)
                                    Text(sharedArtifactSubtitle(artifact))
                                        .font(.system(size: 12.5))
                                        .foregroundStyle(AntigravityTheme.inkSecondary)
                                        .lineLimit(1)
                                }
                                Spacer(minLength: PocketIonSpacing.s8)
                            }
                            .padding(.leading, PocketIonSpacing.rowLeadingInset)
                            .padding(.trailing, PocketIonSpacing.rowTrailingInset)
                            .padding(.vertical, PocketIonSpacing.s12)
                            .frame(minHeight: PocketIonSpacing.listRowHeightSubtitle)

                            if idx < artifacts.count - 1 || hasBoardRow || hasBranchRow {
                                PocketIonInsetDivider()
                            }
                        }

                        if hasBoardRow {
                            Button {
                                AntigravityHaptics.selection()
                                navPath.append(.discussionBoard)
                            } label: {
                                HStack(spacing: PocketIonSpacing.rowLeadToTextGap) {
                                    AntigravityIconBadge(systemName: "text.bubble.fill", slot: .ionBlue)
                                    VStack(alignment: .leading, spacing: 2) {
                                        Text(lang.t("Discussion board", "共享讨论板"))
                                            .font(.system(size: 15, weight: .semibold))
                                            .foregroundStyle(AntigravityTheme.inkReading)
                                            .lineLimit(1)
                                        Text(
                                            lang.t(
                                                "\(board.posts.count) posts · \(board.members.count) specialists",
                                                "\(board.posts.count) 条讨论 · \(board.members.count) 位成员"
                                            )
                                        )
                                        .font(.system(size: 12.5))
                                        .foregroundStyle(AntigravityTheme.inkSecondary)
                                        .lineLimit(1)
                                    }
                                    Spacer(minLength: PocketIonSpacing.s8)
                                    Image(systemName: "chevron.right")
                                        .font(.system(size: 12, weight: .semibold))
                                        .foregroundStyle(AntigravityTheme.inkMuted)
                                }
                                .padding(.leading, PocketIonSpacing.rowLeadingInset)
                                .padding(.trailing, PocketIonSpacing.rowTrailingInset)
                                .padding(.vertical, PocketIonSpacing.s12)
                                .frame(minHeight: PocketIonSpacing.listRowHeightSubtitle)
                                .contentShape(Rectangle())
                            }
                            .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.985, pressedOpacity: 0.90))
                            .accessibilityIdentifier("btn-swarm-open-board")

                            if hasBranchRow {
                                PocketIonInsetDivider()
                            }
                        }

                        if hasBranchRow {
                            HStack(spacing: PocketIonSpacing.rowLeadToTextGap) {
                                AntigravityIconBadge(systemName: "arrow.triangle.branch", slot: .emerald)
                                VStack(alignment: .leading, spacing: 2) {
                                    Text(branchName)
                                        .font(.system(size: 14.5, weight: .semibold, design: .monospaced))
                                        .foregroundStyle(AntigravityTheme.inkReading)
                                        .lineLimit(1)
                                        .truncationMode(.middle)
                                    if !repoName.isEmpty {
                                        Text(repoName)
                                            .font(.system(size: 12.5))
                                            .foregroundStyle(AntigravityTheme.inkSecondary)
                                            .lineLimit(1)
                                    }
                                }
                                Spacer(minLength: PocketIonSpacing.s8)
                            }
                            .padding(.leading, PocketIonSpacing.rowLeadingInset)
                            .padding(.trailing, PocketIonSpacing.rowTrailingInset)
                            .padding(.vertical, PocketIonSpacing.s12)
                            .frame(minHeight: PocketIonSpacing.listRowHeightSubtitle)
                        }
                    }
                }
            }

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
            Text(lang.t("No active Agent Swarm board found for this conversation.", "此对话暂无活跃的多代理协作看板。"))
                .pocketIonFont(.subhead, maxPointSize: 17)
                .foregroundStyle(AntigravityTheme.inkSecondary)
                .padding(.top, PocketIonSpacing.s24)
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
                "\(totalWorkers) workers · \(doneWorkers) of \(totalWorkers) done",
                "\(totalWorkers) 位成员 · 已完成 \(doneWorkers)/\(totalWorkers)"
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
            AntigravityHaptics.selection()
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
        case .waiting, .blocked: return lang.t("Waiting", "待确认")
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

    // MARK: - Pushed Task Detail Screen

    @ViewBuilder
    private func taskDetailScreen(taskId: String) -> some View {
        if let task = snapshot.tasks.first(where: { $0.id == taskId }) {
            VStack(spacing: 0) {
                pushedHeaderBar(
                    title: task.detailNavigationTitle(for: lang),
                    trailing: { statusCapsuleBadge(for: task) }
                )

                ScrollView {
                    VStack(alignment: .leading, spacing: PocketIonSpacing.sectionGap) {
                        VStack(alignment: .leading, spacing: PocketIonSpacing.s8) {
                            Text(task.title)
                                .pocketIonFont(.headline, maxPointSize: 20)
                                .foregroundStyle(AntigravityTheme.inkReading)
                                .fixedSize(horizontal: false, vertical: true)

                            HStack(spacing: PocketIonSpacing.s8) {
                                if let cwd = task.cwd, !cwd.isEmpty {
                                    metadataPill(icon: "folder", text: cwd, monospaced: true)
                                }
                                if let model = task.modelLabel, !model.isEmpty {
                                    metadataPill(icon: "sparkles", text: model, monospaced: false)
                                }
                                if task.isRunning, let start = task.startedAt {
                                    metadataPill(icon: "clock", monospaced: true) {
                                        RunningClock(since: start, language: lang)
                                    }
                                } else if let dur = task.durationText(for: lang) {
                                    metadataPill(icon: "clock", text: dur, monospaced: true)
                                }
                            }
                        }

                        if task.isWaiting, let waitingNote = task.waitingApprovalTitle, !waitingNote.isEmpty {
                            HStack(alignment: .top, spacing: PocketIonSpacing.s8) {
                                Image(systemName: "exclamationmark.triangle.fill")
                                    .font(.system(size: PocketIonMetrics.IconSize.inline))
                                    .foregroundStyle(PocketIonAccentSlot.amber.textColor)
                                    .padding(.top, 2)
                                Text(waitingNote)
                                    .pocketIonFont(.footnote, maxPointSize: 16)
                                    .foregroundStyle(AntigravityTheme.inkReading)
                                    .fixedSize(horizontal: false, vertical: true)
                            }
                            .padding(PocketIonSpacing.s12)
                            .frame(maxWidth: .infinity, alignment: .leading)
                            .background(
                                AntigravityTheme.statusWaiting.opacity(0.12),
                                in: RoundedRectangle(cornerRadius: PocketIonRadii.card, style: .continuous)
                            )
                        }

                        if let command = task.commandText, !command.isEmpty {
                            codeDetailBlock(
                                title: task.kind == .workflow
                                    ? lang.t("Script", "编排脚本")
                                    : lang.t("Command", "命令"),
                                copyKey: "cmd-\(task.id)",
                                rawText: command,
                                highlighted: task.kind == .shell || task.kind == .background
                            )
                        }

                        codeDetailBlock(
                            title: lang.t("Output", "输出"),
                            copyKey: "out-\(task.id)",
                            rawText: task.outputText ?? lang.t(
                                task.isRunning ? "Running… output will update as the command progresses." : "No output captured.",
                                task.isRunning ? "运行中… 输出将在执行过程中同步更新。" : "暂无捕获输出。"
                            ),
                            highlighted: false,
                            isPlaceholder: task.outputText == nil
                        )

                        if task.canStop {
                            PocketIonCapsuleButton(
                                lang.t("Stop Task", "停止任务"),
                                systemImage: "stop.fill",
                                role: .destructive,
                                size: .large,
                                isFullWidth: true,
                                accessibilityIdentifier: "btn-activity-stop-task"
                            ) {
                                if let subId = task.subagentId {
                                    store.stopSubagent(subId)
                                } else if let bgId = task.backgroundTaskId {
                                    store.cancelBackgroundTask(bgId)
                                }
                            }
                        }
                    }
                    .padding(.horizontal, PocketIonSpacing.s16)
                    .padding(.top, PocketIonSpacing.s6)
                    .padding(.bottom, PocketIonSpacing.s28)
                }
                .antigravitySoftVerticalScrollEdges()
            }
            .accessibilityIdentifier("sheet_activity_task_detail")
        } else {
            missingItemFallback(message: lang.t("This task is no longer available.", "该任务已不存在。"))
        }
    }

    // MARK: - Pushed Swarm Worker Detail Screen

    @ViewBuilder
    private func workerDetailScreen(memberName: String) -> some View {
        if let board = snapshot.swarmBoard,
           let member = board.members.first(where: { $0.name == memberName }) {
            let relatedPosts = board.posts.filter { post in
                post.authorName.caseInsensitiveCompare(member.name) == .orderedSame
                    || post.mentions.contains(where: { $0.caseInsensitiveCompare(member.name) == .orderedSame })
                    || post.bodyMarkdown.localizedCaseInsensitiveContains("@\(member.name)")
            }

            VStack(spacing: 0) {
                pushedHeaderBar(
                    title: "@\(member.name)",
                    trailing: {
                        PocketIonStatusChip(
                            workerStatusCaption(member.status),
                            slot: statusSlot(for: member.status),
                            showsDot: true
                        )
                    }
                )

                ScrollView {
                    VStack(alignment: .leading, spacing: PocketIonSpacing.sectionGap) {
                        VStack(alignment: .leading, spacing: PocketIonSpacing.s8) {
                            if !member.role.isEmpty {
                                Text(member.role)
                                    .pocketIonFont(.headline, maxPointSize: 20)
                                    .foregroundStyle(AntigravityTheme.inkReading)
                            }
                            HStack(spacing: PocketIonSpacing.s8) {
                                if !member.modelLabel.isEmpty {
                                    metadataPill(icon: "sparkles", text: member.modelLabel, monospaced: false)
                                }
                                if let wake = member.wakeMode, !wake.isEmpty {
                                    metadataPill(icon: "bell", text: wake, monospaced: true)
                                }
                                metadataPill(icon: "person.2", text: board.title, monospaced: false)
                            }
                        }

                        if let assignment = member.currentTask?.trimmingCharacters(in: .whitespacesAndNewlines), !assignment.isEmpty {
                            VStack(alignment: .leading, spacing: PocketIonSpacing.s8) {
                                PocketIonSectionEyebrow(lang.t("Assignment", "当前分配"))
                                PocketIonSheetNestedCard(cornerRadius: PocketIonRadii.card) {
                                    Text(assignment)
                                        .pocketIonFont(.subhead, maxPointSize: 17)
                                        .foregroundStyle(AntigravityTheme.inkReading)
                                        .padding(PocketIonSpacing.s14)
                                        .frame(maxWidth: .infinity, alignment: .leading)
                                }
                            }
                        }

                        VStack(alignment: .leading, spacing: PocketIonSpacing.s8) {
                            PocketIonSectionEyebrow(lang.t("Board posts (\(relatedPosts.count))", "相关讨论 (\(relatedPosts.count))"))
                            if relatedPosts.isEmpty {
                                PocketIonSheetNestedCard(cornerRadius: PocketIonRadii.card) {
                                    Text(lang.t("No board posts mentioning @\(member.name) yet.", "暂无涉及 @\(member.name) 的讨论记录。"))
                                        .pocketIonFont(.footnote, maxPointSize: 16)
                                        .foregroundStyle(AntigravityTheme.inkSecondary)
                                        .padding(PocketIonSpacing.s14)
                                        .frame(maxWidth: .infinity, alignment: .leading)
                                }
                            } else {
                                VStack(spacing: PocketIonSpacing.s8) {
                                    ForEach(relatedPosts) { post in
                                        swarmPostCard(post)
                                    }
                                }
                            }
                        }

                        let canOpenWorkerConv: String? = {
                            guard let convId = member.conversationId?.trimmingCharacters(in: .whitespacesAndNewlines),
                                  !convId.isEmpty,
                                  convId != store.activeCascadeId else { return nil }
                            return convId
                        }()

                        if let workerConvId = canOpenWorkerConv {
                            PocketIonCapsuleButton(
                                lang.t("Open @\(member.name) Conversation", "查看 @\(member.name) 对话"),
                                systemImage: "arrow.up.right.square",
                                role: .prominent,
                                size: .large,
                                isFullWidth: true,
                                accessibilityIdentifier: "btn-swarm-open-worker-\(member.name)"
                            ) {
                                store.selectSwarmWorker(workerConvId, name: member.name)
                                closeSheet()
                            }
                        }

                        PocketIonCapsuleButton(
                            lang.t("Message @\(member.name) in Chat", "在主对话中 @\(member.name)"),
                            systemImage: "at",
                            role: canOpenWorkerConv == nil ? .prominent : .secondary,
                            size: .large,
                            isFullWidth: true,
                            accessibilityIdentifier: "btn-swarm-mention-\(member.name)"
                        ) {
                            store.prefillSwarmMentionInComposer(member.name)
                            closeSheet()
                        }
                    }
                    .padding(.horizontal, PocketIonSpacing.s16)
                    .padding(.top, PocketIonSpacing.s6)
                    .padding(.bottom, PocketIonSpacing.s28)
                }
                .antigravitySoftVerticalScrollEdges()
            }
            .accessibilityIdentifier("sheet_swarm_worker_detail")
        } else {
            missingItemFallback(message: lang.t("Specialist not found.", "未找到该协作团队成员。"))
        }
    }

    // MARK: - Pushed Discussion Board Screen

    private var discussionBoardScreen: some View {
        let board = snapshot.swarmBoard
        let filteredPosts: [SwarmBoardPost] = (board?.posts ?? []).filter { post in
            guard let filter = selectedBoardMemberFilter else { return true }
            return post.authorName.caseInsensitiveCompare(filter) == .orderedSame
                || post.mentions.contains(where: { $0.caseInsensitiveCompare(filter) == .orderedSame })
                || post.bodyMarkdown.localizedCaseInsensitiveContains("@\(filter)")
        }

        return VStack(spacing: 0) {
            pushedHeaderBar(title: lang.t("Discussion Board", "共享讨论板")) { EmptyView() }

            ScrollView {
                LazyVStack(alignment: .leading, spacing: PocketIonSpacing.s12) {
                    if let members = board?.members, !members.isEmpty {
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

                    if filteredPosts.isEmpty {
                        Text(lang.t("No board posts for this filter.", "当前筛选条件下暂无讨论帖。"))
                            .pocketIonFont(.footnote, maxPointSize: 16)
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                            .padding(.top, PocketIonSpacing.s12)
                    } else {
                        ForEach(filteredPosts) { post in
                            swarmPostCard(post)
                        }
                    }
                }
                .padding(.horizontal, PocketIonSpacing.s16)
                .padding(.top, PocketIonSpacing.s6)
                .padding(.bottom, PocketIonSpacing.s28)
            }
            .antigravitySoftVerticalScrollEdges()
        }
        .accessibilityIdentifier("sheet_swarm_discussion_board")
    }

    // MARK: - Shared Subcomponents

    private func pushedHeaderBar<Trailing: View>(
        title: String,
        @ViewBuilder trailing: () -> Trailing
    ) -> some View {
        PocketIonSheetHeaderBar(
            title: title,
            horizontalPadding: PocketIonSpacing.s16
        ) {
            PocketIonSheetNestedIconButton(
                systemImage: "chevron.left",
                diameter: 40,
                iconSize: 15,
                iconWeight: .semibold,
                accessibilityLabel: lang.t("Back", "返回"),
                accessibilityIdentifier: "btn-activity-back",
                action: popRoute
            )
        } trailing: {
            trailing()
        }
        .padding(.top, PocketIonSpacing.s14)
        .padding(.bottom, PocketIonSpacing.s10)
    }

    private func statusCapsuleBadge(for task: ConversationActivityTask) -> some View {
        let slot: PocketIonAccentSlot = {
            if task.isWaiting { return .amber }
            if task.isRunning { return .ionBlue }
            if task.status == .error { return .coral }
            return .emerald
        }()
        let label: String = {
            if task.isWaiting { return lang.t("Waiting", "待审批") }
            if task.isRunning { return lang.t("Running", "运行中") }
            if let code = task.exitCode { return "exit \(code)" }
            return task.status.localizedTitle(for: lang)
        }()
        return PocketIonStatusChip(label, slot: slot, showsDot: true)
    }

    private func metadataPill(icon: String, text: String, monospaced: Bool) -> some View {
        metadataPill(icon: icon, monospaced: monospaced) { Text(text) }
    }

    private func metadataPill(icon: String, monospaced: Bool, @ViewBuilder text: () -> some View) -> some View {
        HStack(spacing: PocketIonSpacing.s4) {
            Image(systemName: icon)
                .font(.system(size: 11, weight: .semibold))
            text()
                .font(monospaced ? .system(size: 12, design: .monospaced) : .system(size: 12, weight: .medium))
                .lineLimit(1)
                .truncationMode(.middle)
        }
        .foregroundStyle(AntigravityTheme.inkSecondary)
        .padding(.horizontal, PocketIonSpacing.s10)
        .frame(height: 26)
        .background(AntigravityTheme.surfaceWell, in: Capsule())
    }

    private func codeDetailBlock(
        title: String,
        copyKey: String,
        rawText: String,
        highlighted: Bool,
        isPlaceholder: Bool = false
    ) -> some View {
        let isCopied = copiedTargetKey == copyKey
        return VStack(alignment: .leading, spacing: PocketIonSpacing.s8) {
            PocketIonSectionEyebrow(title) {
                if !isPlaceholder {
                    Button {
                        copyToPasteboard(rawText, key: copyKey)
                    } label: {
                        Image(systemName: isCopied ? "checkmark" : "doc.on.doc")
                            .font(.system(size: PocketIonMetrics.IconSize.inline, weight: .semibold))
                            .foregroundStyle(isCopied ? PocketIonAccentSlot.emerald.textColor : AntigravityTheme.inkSecondary)
                            .frame(width: 34, height: 30)
                            .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel(lang.t("Copy \(title)", "复制\(title)"))
                    .accessibilityIdentifier("btn-copy-\(copyKey)")
                }
            }

            PocketIonSheetNestedCard(cornerRadius: PocketIonRadii.card) {
                Group {
                    if highlighted {
                        Text(Self.highlightedShellCommand(rawText))
                            .font(.system(size: 13, design: .monospaced))
                            .textSelection(.enabled)
                    } else {
                        Text(rawText)
                            .font(.system(size: 13, design: .monospaced))
                            .foregroundStyle(isPlaceholder ? AntigravityTheme.inkMuted : AntigravityTheme.inkReading)
                            .textSelection(.enabled)
                    }
                }
                .lineSpacing(3)
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(PocketIonSpacing.s14)
            }
        }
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

    private func missingItemFallback(message: String) -> some View {
        VStack(spacing: PocketIonSpacing.s12) {
            pushedHeaderBar(title: lang.t("Details", "详情")) { EmptyView() }
            Spacer()
            Text(message)
                .pocketIonFont(.subhead, maxPointSize: 17)
                .foregroundStyle(AntigravityTheme.inkSecondary)
            Spacer()
        }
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

    private func copyToPasteboard(_ text: String, key: String) {
        #if canImport(UIKit)
        UIPasteboard.general.string = text
        #endif
        AntigravityHaptics.selection()
        copiedTargetKey = key
        Task { @MainActor in
            try? await Task.sleep(for: .seconds(1.5))
            if copiedTargetKey == key {
                copiedTargetKey = nil
            }
        }
    }

    private func popRoute() {
        if !navPath.isEmpty {
            navPath.removeLast()
        }
    }

    private func closeSheet() {
        store.presentedSheet = nil
        dismiss()
    }

    // MARK: - Lightweight Shell Syntax Highlighting (Stage 1 Syntax Tokens)

    private static func highlightedShellCommand(_ command: String) -> AttributedString {
        var result = AttributedString(command)
        let cmdColor = AntigravityTheme.syntaxNumber
        let strColor = AntigravityTheme.syntaxString
        let kwColor = AntigravityTheme.syntaxKeyword
        let flagColor = AntigravityTheme.syntaxType

        result.foregroundColor = AntigravityTheme.inkReading

        let patterns: [(String, Color)] = [
            (#"(?m)(?:^|&&\s*|\|\|\s*|\|\s*|;\s*)([./A-Za-z0-9_-]+)"#, cmdColor),
            (#"\b(for|in|do|done|if|then|else|fi|export|local|return)\b|&&|\|\||\|"#, kwColor),
            (#"(?<=\s)(--?[A-Za-z0-9_-]+)"#, flagColor),
            (#"\"(?:\\.|[^\"\\])*\"|'(?:[^']*)'"#, strColor),
        ]

        let nsText = command as NSString
        let fullRange = NSRange(location: 0, length: nsText.length)
        for (pattern, color) in patterns {
            guard let regex = try? NSRegularExpression(pattern: pattern) else { continue }
            for match in regex.matches(in: command, range: fullRange) {
                let targetRange = match.numberOfRanges > 1 && match.range(at: 1).location != NSNotFound
                    ? match.range(at: 1)
                    : match.range
                if let swiftRange = Range(targetRange, in: command),
                   let attrStart = AttributedString.Index(swiftRange.lowerBound, within: result),
                   let attrEnd = AttributedString.Index(swiftRange.upperBound, within: result) {
                    result[attrStart..<attrEnd].foregroundColor = color
                }
            }
        }
        return result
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

/// Isolated leaf view for the Swarm refresh action so toggling `store.isRefreshingSwarmBoard`
/// never invalidates the enclosing sheet body.
private struct SwarmSheetRefreshLeafButton: View {
    @Bindable var store: AntigravitySessionStore
    let lang: AppLanguage
    /// Without one the grey rows or the card's own button already show that it works.
    let hasBoard: Bool

    var body: some View {
        let isWorking = hasBoard && store.isRefreshingSwarmBoard
        Button {
            AntigravityHaptics.selection()
            Task { @MainActor in
                await store.refreshSwarmBoard(forceRefresh: true)
            }
        } label: {
            Group {
                if isWorking {
                    PocketIonRingSpinner(size: PocketIonSpec.Ring.row)
                } else {
                    Image(systemName: "arrow.clockwise")
                        .font(.system(size: 14, weight: .semibold))
                        .foregroundStyle(hasBoard ? AntigravityTheme.inkReading : AntigravityTheme.inkMuted)
                }
            }
            .frame(width: 40, height: 40)
            .background(AntigravityTheme.surfaceWell, in: Circle())
        }
        .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.94, pressedOpacity: 0.85))
        .disabled(!hasBoard || store.isRefreshingSwarmBoard)
        .accessibilityLabel(lang.t("Refresh Swarm", "刷新 Swarm"))
        .accessibilityValue(isWorking ? PocketIonWords.working(lang) : "")
        .accessibilityIdentifier("btn-swarm-refresh")
    }
}

private enum ActivityWords {
    static func loadTasks(_ lang: AppLanguage) -> String { lang.t("load background tasks", "加载后台任务") }
    static func loadSwarm(_ lang: AppLanguage) -> String { lang.t("load the Swarm", "加载 Swarm") }
}

/// The board stays, and one line says that it could not be brought up to date.
private struct SwarmFailureLine: View {
    let store: AntigravitySessionStore
    let lang: AppLanguage
    @State private var isRetrying = false

    var body: some View {
        if store.swarmBoardFailureByCascadeId[store.activeCascadeId] != nil {
            LoadFailedLine(
                text: PocketIonWords.couldnt(ActivityWords.loadSwarm(lang), lang),
                isWorking: isRetrying,
                retryIdentifier: "btn-activity-swarm-retry"
            ) {
                isRetrying = true
                Task {
                    await store.reachConversationComputer()
                    await store.refreshSwarmBoard(forceRefresh: true)
                    isRetrying = false
                }
            }
            .padding(.horizontal, PocketIonSpacing.s16)
            .padding(.bottom, PocketIonSpacing.s10)
        }
    }
}

/// Nothing to show in the sheet yet. A view of its own, so that a new state of the Swarm redraws only this.
private struct NothingInActivity: View {
    @Bindable var store: AntigravitySessionStore
    let lang: AppLanguage
    let isSwarmFocused: Bool
    let hasActivity: Bool
    let hasReadTasks: Bool
    let tasksFailure: SheetListFailure?
    @Binding var isShowingBars: Bool
    let retryTasks: () async -> Void
    /// The card whose button runs: it stays, with a ring in that button.
    @State private var retriedContent: PageContent?

    var body: some View {
        let content = pageContent
        PocketIonLoadingContent(
            isLoading: content == .bars,
            atOnce: true,
            says: PocketIonWords.connectingTo(store.conversationComputerName(lang), lang),
            wayOut: (PocketIonWords.retry(lang), retry),
            isShowing: $isShowingBars
        ) {
            PocketIonSkeletonListCard(
                label: isSwarmFocused ? "Swarm" : lang.t("background tasks", "后台任务"),
                lines: 2,
                hasLead: true,
                identifier: "activity-loading"
            )
            .padding(.horizontal, PocketIonSpacing.s16)
        } content: {
            stateCard(content)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
    }

    private var failure: SheetListFailure? {
        isSwarmFocused ? store.swarmBoardFailureByCascadeId[store.activeCascadeId] : tasksFailure
    }

    /// “None yet” is an answer: before the computer gave one, it is a wait or a failure.
    private var pageContent: PageContent {
        let hasSwarmAnswer = store.isVerificationMode
            || store.activeCascadeId.isEmpty
            || store.answeredSwarmBoardCascadeIds.contains(store.activeCascadeId)
        let answered = isSwarmFocused ? hasSwarmAnswer : hasReadTasks
        return PageContent.of(
            hasContent: hasActivity,
            answered: answered,
            offline: !answered && store.isConversationComputerOffline,
            failure: failure
        ).orStays(retriedContent)
    }

    @ViewBuilder
    private func stateCard(_ content: PageContent) -> some View {
        switch content {
        case .refused, .offline, .failed:
            LoadFailedCard(
                store: store,
                content: content,
                computer: store.conversationComputerName(lang),
                what: isSwarmFocused ? ActivityWords.loadSwarm(lang) : ActivityWords.loadTasks(lang),
                failure: failure,
                place: .sheet,
                isWorking: retriedContent != nil,
                retryIdentifier: "btn-activity-retry",
                onRetry: retry
            )
            .accessibilityIdentifier("activity-load-failed")
        case .empty where isSwarmFocused:
            PocketIonStateCard(
                title: PocketIonWords.noneYet(lang.t("Swarm", " Swarm"), lang),
                message: lang.t("Type /swarm to start one.", "输入 /swarm 即可开始。"),
                actionTitle: lang.t("Refresh", "刷新"),
                place: .sheet,
                isWorking: retriedContent != nil,
                actionIdentifier: "btn-swarm-empty-refresh",
                onAction: retry
            )
            .accessibilityIdentifier("activity-empty-state")
        case .empty:
            PocketIonStateCard(
                title: PocketIonWords.noneYet(lang.t("background tasks", "后台任务"), lang),
                message: lang.t("Commands show up here while they run.", "命令运行时会显示在这里。"),
                place: .sheet
            )
            .accessibilityIdentifier("activity-empty-state")
        case .content, .noMatches, .bars:
            EmptyView()
        }
    }

    private func retry() {
        let content = pageContent
        retriedContent = content == .bars ? nil : content
        Task { @MainActor in
            if isSwarmFocused {
                await store.reachConversationComputer()
                await store.refreshSwarmBoard(forceRefresh: true)
            } else {
                await retryTasks()
            }
            retriedContent = nil
        }
    }
}
