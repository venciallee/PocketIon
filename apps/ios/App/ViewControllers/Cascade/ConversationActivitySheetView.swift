import SwiftUI
import AntigravityData
#if canImport(UIKit)
import UIKit
#endif

/// Unified native iOS Activity Sheet combining Background Tasks (Shell / Subagent / Workflow)
/// and `/swarm` Multi-Agent Collaboration inside a single partial-detent Liquid Glass sheet
/// with in-sheet NavigationStack drill-down (`✕` ↔ `‹`).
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
    @Environment(\.colorScheme) private var colorScheme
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

    private var snapshot: ConversationActivitySnapshot {
        store.currentConversationActivitySnapshot(preferredSwarmStepIndex: preferredSwarmStepIndex)
    }

    private var effectiveTab: ConversationActivityTab {
        if snapshot.showsTabSwitcher {
            return selectedTab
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
        .antigravityLiquidGlassSheetSurface(isNativeSheet: true)
        .accessibilityIdentifier(rootAccessibilityId)
    }

    // MARK: - Root List View

    private var rootListView: some View {
        VStack(spacing: 0) {
            sheetHeaderBar(
                leftIcon: "xmark",
                leftAccessibilityLabel: lang.t("Close", "关闭"),
                leftAccessibilityId: "btn-activity-close",
                title: rootNavigationTitle,
                onLeftTap: closeSheet
            ) {
                if effectiveTab == .swarm, let board = snapshot.swarmBoard, !board.posts.isEmpty {
                    Button {
                        AntigravityHaptics.selection()
                        navPath.append(.discussionBoard)
                    } label: {
                        Text(lang.t("Board", "讨论板"))
                            .font(.system(size: 13.5, weight: .semibold))
                            .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                            .frame(minHeight: AntigravityTheme.minTouchTargetPt)
                            .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .accessibilityIdentifier("btn-swarm-open-board")
                }
            }

            if snapshot.showsTabSwitcher {
                AntigravitySegmentedPill(
                    options: [ConversationActivityTab.tasks, ConversationActivityTab.swarm],
                    selected: selectedTab,
                    minItemHeight: 34,
                    trackBackground: colorScheme == .dark
                        ? Color.white.opacity(0.08)
                        : Color.black.opacity(0.06),
                    cornerRadius: 18,
                    label: { tab in
                        switch tab {
                        case .tasks:
                            return lang.t("Tasks (\(snapshot.tasks.count))", "后台任务 (\(snapshot.tasks.count))")
                        case .swarm:
                            return "Swarm (\(snapshot.swarmMemberCount))"
                        }
                    },
                    accessibilityId: { tab in
                        tab == .tasks ? "tab-activity-tasks" : "tab-activity-swarm"
                    },
                    onSelect: { tab in
                        selectedTab = tab
                    }
                )
                .padding(.horizontal, 16)
                .padding(.bottom, 12)
            }

            if !snapshot.hasAnyActivity {
                emptyActivityState
            } else {
                ScrollView {
                    LazyVStack(alignment: .leading, spacing: 16) {
                        if effectiveTab == .swarm {
                            swarmWorkersSection
                        } else {
                            tasksListSections
                        }
                    }
                    .padding(.horizontal, 16)
                    .padding(.top, 4)
                    .padding(.bottom, 24)
                }
                .antigravitySoftVerticalScrollEdges()
            }
        }
    }

    private var emptyActivityState: some View {
        VStack(spacing: 10) {
            Circle()
                .fill(AntigravityTheme.accentPeriwinkle.opacity(0.12))
                .frame(width: 48, height: 48)
                .overlay {
                    Image(systemName: "terminal")
                        .font(.system(size: 20, weight: .medium))
                        .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                }
            Text(lang.t("No background tasks yet", "暂无后台任务"))
                .font(.system(size: 16, weight: .semibold))
                .foregroundStyle(AntigravityTheme.inkReading)
            Text(lang.t(
                "Shell commands, subagents, workflows, and active Swarm workers in this conversation will appear here.",
                "当前对话运行的终端命令、子代理、工作流与多代理协作状态会显示在这里。"
            ))
            .font(.system(size: 13.5))
            .foregroundStyle(AntigravityTheme.inkSecondary)
            .multilineTextAlignment(.center)
            .padding(.horizontal, 28)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .accessibilityIdentifier("activity-empty-state")
    }

    // MARK: - Background Tasks Sections

    @ViewBuilder
    private var tasksListSections: some View {
        let waiting = snapshot.waitingTasks
        let running = snapshot.runningTasks
        let finished = snapshot.finishedTasks

        if !waiting.isEmpty {
            VStack(alignment: .leading, spacing: 8) {
                sectionHeaderRow(
                    title: lang.t("Needs attention \(waiting.count)", "等待审批 \(waiting.count)"),
                    tint: AntigravityTheme.statusWaiting,
                    collapsible: false,
                    isExpanded: true
                ) {}
                tasksGroupedCard(waiting)
            }
        }

        if !running.isEmpty {
            VStack(alignment: .leading, spacing: 8) {
                sectionHeaderRow(
                    title: lang.t("Running \(running.count)", "运行中 \(running.count)"),
                    tint: AntigravityTheme.inkSecondary,
                    collapsible: false,
                    isExpanded: true
                ) {}
                tasksGroupedCard(running)
            }
        }

        if !finished.isEmpty {
            VStack(alignment: .leading, spacing: 8) {
                sectionHeaderRow(
                    title: lang.t("Finished \(finished.count)", "已完成 \(finished.count)"),
                    tint: AntigravityTheme.inkSecondary,
                    collapsible: true,
                    isExpanded: isFinishedExpanded
                ) {
                    AntigravityHaptics.selection()
                    withAnimation(AntigravityMotion.disclosure(reduceMotion: reduceMotion)) {
                        isFinishedExpanded.toggle()
                    }
                }
                if isFinishedExpanded {
                    tasksGroupedCard(finished)
                }
            }
        }
    }

    private func tasksGroupedCard(_ items: [ConversationActivityTask]) -> some View {
        LazyVStack(spacing: 0) {
            ForEach(Array(items.enumerated()), id: \.element.id) { index, task in
                Button {
                    AntigravityHaptics.selection()
                    navPath.append(.taskDetail(task.id))
                } label: {
                    HStack(spacing: 12) {
                        taskCircleIcon(for: task)
                        VStack(alignment: .leading, spacing: 3) {
                            Text(task.title)
                                .font(.system(size: 14.5, weight: .medium))
                                .foregroundStyle(AntigravityTheme.inkReading)
                                .lineLimit(2)
                                .multilineTextAlignment(.leading)
                            Text(task.subtitleLine(for: lang))
                                .font(.system(size: 12.5))
                                .foregroundStyle(task.isWaiting ? AntigravityTheme.statusWaiting : AntigravityTheme.inkSecondary)
                                .lineLimit(1)
                        }
                        Spacer(minLength: 8)
                        Image(systemName: "chevron.right")
                            .font(.system(size: 12, weight: .semibold))
                            .foregroundStyle(AntigravityTheme.inkMuted)
                    }
                    .padding(.horizontal, 14)
                    .padding(.vertical, 12)
                    .contentShape(Rectangle())
                }
                .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.985, pressedOpacity: 0.9))
                .accessibilityIdentifier("activity-task-row-\(task.id)")

                if index < items.count - 1 {
                    Rectangle()
                        .fill(AntigravityTheme.glassHairline)
                        .frame(height: 0.75)
                        .padding(.leading, 54)
                }
            }
        }
        .antigravityGlassSheetCard(cornerRadius: 20)
    }

    /// Crisp 28×28 circular semantic icon badge (`Circle()`).
    private func taskCircleIcon(for task: ConversationActivityTask) -> some View {
        let iconName: String = {
            if task.isWaiting { return "exclamationmark" }
            switch task.kind {
            case .shell: return "terminal"
            case .subagent: return "cpu"
            case .workflow: return "point.3.connected.trianglepath.dotted"
            case .background: return "bolt.fill"
            }
        }()
        let tint: Color = {
            if task.isWaiting { return AntigravityTheme.statusWaiting }
            if task.isRunning { return AntigravityTheme.accentPeriwinkle }
            if task.status == .error { return AntigravityTheme.statusError }
            return AntigravityTheme.inkSecondary
        }()
        let fillOpacity: Double = (task.isWaiting || task.isRunning || task.status == .error) ? 0.14 : 0.09

        return ZStack {
            Circle()
                .fill(tint.opacity(fillOpacity))
                .frame(width: 28, height: 28)
            Image(systemName: iconName)
                .font(.system(size: 12, weight: .semibold))
                .foregroundStyle(tint)
        }
    }

    // MARK: - Swarm Workers Section

    @ViewBuilder
    private var swarmWorkersSection: some View {
        if let board = snapshot.swarmBoard {
            if !board.members.isEmpty {
                VStack(alignment: .leading, spacing: 8) {
                    HStack {
                        Text(lang.t("Specialists \(board.members.count)", "协作团队成员 \(board.members.count)"))
                            .font(.system(size: 13, weight: .semibold))
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                        Spacer()
                        if !board.posts.isEmpty {
                            Button {
                                AntigravityHaptics.selection()
                                navPath.append(.discussionBoard)
                            } label: {
                                HStack(spacing: 4) {
                                    Text(lang.t("Board (\(board.posts.count))", "讨论板 (\(board.posts.count))"))
                                    Image(systemName: "chevron.right")
                                        .font(.system(size: 10.5, weight: .semibold))
                                }
                                .font(.system(size: 12.5, weight: .semibold))
                                .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                            }
                            .buttonStyle(.plain)
                        }
                    }
                    .padding(.horizontal, 2)

                    LazyVStack(spacing: 0) {
                        ForEach(Array(board.members.enumerated()), id: \.element.id) { index, member in
                            Button {
                                AntigravityHaptics.selection()
                                navPath.append(.workerDetail(member.name))
                            } label: {
                                HStack(spacing: 12) {
                                    workerCircleIcon(for: member)
                                    VStack(alignment: .leading, spacing: 3) {
                                        HStack(spacing: 5) {
                                            Text("@\(member.name)")
                                                .font(.system(size: 14, weight: .semibold, design: .monospaced))
                                                .foregroundStyle(AntigravityTheme.inkReading)
                                            if !member.role.isEmpty {
                                                Text("· \(member.role)")
                                                    .font(.system(size: 13))
                                                    .foregroundStyle(AntigravityTheme.inkSecondary)
                                                    .lineLimit(1)
                                            }
                                        }
                                        Text(workerSubtitle(member))
                                            .font(.system(size: 12.5))
                                            .foregroundStyle(
                                                (member.status == .waiting || member.status == .blocked)
                                                    ? AntigravityTheme.statusWaiting
                                                    : AntigravityTheme.inkSecondary
                                            )
                                            .lineLimit(1)
                                    }
                                    Spacer(minLength: 8)
                                    Image(systemName: "chevron.right")
                                        .font(.system(size: 12, weight: .semibold))
                                        .foregroundStyle(AntigravityTheme.inkMuted)
                                }
                                .padding(.horizontal, 14)
                                .padding(.vertical, 12)
                                .contentShape(Rectangle())
                            }
                            .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.985, pressedOpacity: 0.9))
                            .accessibilityIdentifier("swarm-member-\(member.name)")

                            if index < board.members.count - 1 {
                                Rectangle()
                                    .fill(AntigravityTheme.glassHairline)
                                    .frame(height: 0.75)
                                    .padding(.leading, 54)
                            }
                        }
                    }
                    .antigravityGlassSheetCard(cornerRadius: 20)
                }
            }

            if !board.posts.isEmpty {
                VStack(alignment: .leading, spacing: 8) {
                    sectionHeaderRow(
                        title: lang.t("Recent discussion (\(board.posts.count))", "最新讨论 (\(board.posts.count))"),
                        tint: AntigravityTheme.inkSecondary,
                        collapsible: false,
                        isExpanded: true
                    ) {}

                    VStack(spacing: 10) {
                        ForEach(board.posts.prefix(3)) { post in
                            swarmPostCard(post)
                        }
                    }

                    if board.posts.count > 3 {
                        Button {
                            AntigravityHaptics.selection()
                            navPath.append(.discussionBoard)
                        } label: {
                            Text(lang.t("View all \(board.posts.count) posts", "查看全部 \(board.posts.count) 条讨论"))
                                .font(.system(size: 13.5, weight: .semibold))
                                .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                                .frame(maxWidth: .infinity, minHeight: 42)
                                .antigravityGlassSheetCard(cornerRadius: 21)
                        }
                        .buttonStyle(AntigravityTactileButtonStyle())
                    }
                }
            }
        } else {
            Text(lang.t("No active Agent Swarm board found for this conversation.", "此对话暂无活跃的多代理协作看板。"))
                .font(.system(size: 14))
                .foregroundStyle(AntigravityTheme.inkSecondary)
                .padding(.top, 24)
        }
    }

    private func workerCircleIcon(for member: SwarmMemberItem) -> some View {
        let tint = statusTint(for: member.status)
        let glyph: String = (member.status == .waiting || member.status == .blocked) ? "exclamationmark" : "hexagon.fill"
        return ZStack(alignment: .bottomTrailing) {
            Circle()
                .fill(tint.opacity(0.14))
                .frame(width: 28, height: 28)
                .overlay {
                    Image(systemName: glyph)
                        .font(.system(size: 11.5, weight: .semibold))
                        .foregroundStyle(tint)
                }
            Circle()
                .fill(tint)
                .frame(width: 8, height: 8)
                .overlay(
                    Circle().stroke(AntigravityTheme.surfaceSheetGroup, lineWidth: 1.5)
                )
                .offset(x: 1, y: 1)
        }
    }

    private func workerSubtitle(_ member: SwarmMemberItem) -> String {
        if let current = member.currentTask?.trimmingCharacters(in: .whitespacesAndNewlines), !current.isEmpty {
            return "\(member.status.localizedTitle(for: lang)) · \(current)"
        }
        var parts = [member.status.localizedTitle(for: lang)]
        if !member.modelLabel.isEmpty {
            parts.append(member.modelLabel)
        }
        return parts.joined(separator: " · ")
    }

    // MARK: - Pushed Task Detail Screen (Claude-style Bash / Subagent / Workflow)

    @ViewBuilder
    private func taskDetailScreen(taskId: String) -> some View {
        if let task = snapshot.tasks.first(where: { $0.id == taskId }) {
            VStack(spacing: 0) {
                sheetHeaderBar(
                    leftIcon: "chevron.left",
                    leftAccessibilityLabel: lang.t("Back", "返回"),
                    leftAccessibilityId: "btn-activity-back",
                    title: task.detailNavigationTitle(for: lang),
                    onLeftTap: popRoute
                ) {
                    statusCapsuleBadge(for: task)
                }

                ScrollView {
                    VStack(alignment: .leading, spacing: 16) {
                        VStack(alignment: .leading, spacing: 8) {
                            Text(task.title)
                                .font(.system(size: 17, weight: .semibold))
                                .foregroundStyle(AntigravityTheme.inkReading)
                                .fixedSize(horizontal: false, vertical: true)

                            HStack(spacing: 8) {
                                if let cwd = task.cwd, !cwd.isEmpty {
                                    metadataPill(icon: "folder", text: cwd, monospaced: true)
                                }
                                if let model = task.modelLabel, !model.isEmpty {
                                    metadataPill(icon: "sparkles", text: model, monospaced: false)
                                }
                                if let dur = task.durationLabel, !dur.isEmpty {
                                    metadataPill(icon: "clock", text: dur, monospaced: true)
                                }
                            }
                        }

                        if task.isWaiting, let waitingNote = task.waitingApprovalTitle, !waitingNote.isEmpty {
                            HStack(alignment: .top, spacing: 8) {
                                Image(systemName: "exclamationmark.triangle.fill")
                                    .font(.system(size: 13))
                                    .foregroundStyle(AntigravityTheme.statusWaiting)
                                    .padding(.top, 1)
                                Text(waitingNote)
                                    .font(.system(size: 13, weight: .medium))
                                    .foregroundStyle(AntigravityTheme.inkReading)
                                    .fixedSize(horizontal: false, vertical: true)
                            }
                            .padding(12)
                            .frame(maxWidth: .infinity, alignment: .leading)
                            .background(AntigravityTheme.statusWaiting.opacity(0.12), in: RoundedRectangle(cornerRadius: 16, style: .continuous))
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
                            Button {
                                AntigravityHaptics.lightImpact()
                                if let subId = task.subagentId {
                                    store.stopSubagent(subId)
                                } else if let bgId = task.backgroundTaskId {
                                    store.cancelBackgroundTask(bgId)
                                }
                            } label: {
                                Label(lang.t("Stop Task", "停止任务"), systemImage: "stop.fill")
                                    .font(.system(size: 14.5, weight: .semibold))
                                    .foregroundStyle(AntigravityTheme.statusError)
                                    .frame(maxWidth: .infinity, minHeight: 46)
                                    .background(AntigravityTheme.statusError.opacity(0.12), in: Capsule())
                                    .overlay(Capsule().strokeBorder(AntigravityTheme.statusError.opacity(0.28), lineWidth: 1))
                            }
                            .buttonStyle(AntigravityTactileButtonStyle())
                            .accessibilityIdentifier("btn-activity-stop-task")
                        }
                    }
                    .padding(.horizontal, 16)
                    .padding(.top, 6)
                    .padding(.bottom, 28)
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
                sheetHeaderBar(
                    leftIcon: "chevron.left",
                    leftAccessibilityLabel: lang.t("Back", "返回"),
                    leftAccessibilityId: "btn-activity-back",
                    title: "@\(member.name)",
                    onLeftTap: popRoute
                ) {
                    let tint = statusTint(for: member.status)
                    Text(member.status.localizedTitle(for: lang))
                        .font(.system(size: 11.5, weight: .semibold))
                        .foregroundStyle(tint)
                        .padding(.horizontal, 9)
                        .padding(.vertical, 4)
                        .background(tint.opacity(0.14), in: Capsule())
                }

                ScrollView {
                    VStack(alignment: .leading, spacing: 16) {
                        VStack(alignment: .leading, spacing: 8) {
                            if !member.role.isEmpty {
                                Text(member.role)
                                    .font(.system(size: 17, weight: .semibold))
                                    .foregroundStyle(AntigravityTheme.inkReading)
                            }
                            HStack(spacing: 8) {
                                if !member.modelLabel.isEmpty {
                                    metadataPill(icon: "sparkles", text: member.modelLabel, monospaced: false)
                                }
                                metadataPill(icon: "person.2", text: board.title, monospaced: false)
                            }
                        }

                        if let assignment = member.currentTask?.trimmingCharacters(in: .whitespacesAndNewlines), !assignment.isEmpty {
                            VStack(alignment: .leading, spacing: 6) {
                                Text(lang.t("Assignment", "当前分配"))
                                    .font(.system(size: 13, weight: .semibold))
                                    .foregroundStyle(AntigravityTheme.inkSecondary)
                                Text(assignment)
                                    .font(.system(size: 14))
                                    .foregroundStyle(AntigravityTheme.inkReading)
                                    .padding(14)
                                    .frame(maxWidth: .infinity, alignment: .leading)
                                    .antigravityGlassSheetCard(cornerRadius: 18)
                            }
                        }

                        VStack(alignment: .leading, spacing: 8) {
                            Text(lang.t("Board Posts (\(relatedPosts.count))", "相关讨论 (\(relatedPosts.count))"))
                                .font(.system(size: 13, weight: .semibold))
                                .foregroundStyle(AntigravityTheme.inkSecondary)
                            if relatedPosts.isEmpty {
                                Text(lang.t("No board posts mentioning @\(member.name) yet.", "暂无涉及 @\(member.name) 的讨论记录。"))
                                    .font(.system(size: 13.5))
                                    .foregroundStyle(AntigravityTheme.inkSecondary)
                                    .padding(14)
                                    .frame(maxWidth: .infinity, alignment: .leading)
                                    .antigravityGlassSheetCard(cornerRadius: 18)
                            } else {
                                VStack(spacing: 10) {
                                    ForEach(relatedPosts) { post in
                                        swarmPostCard(post)
                                    }
                                }
                            }
                        }

                        Button {
                            AntigravityHaptics.selection()
                            store.prefillSwarmMentionInComposer(member.name)
                            closeSheet()
                        } label: {
                            Label(
                                lang.t("Message @\(member.name) in Chat", "在主对话中 @\(member.name)"),
                                systemImage: "at"
                            )
                            .font(.system(size: 15, weight: .semibold))
                            .foregroundStyle(AntigravityTheme.inkOnPrimaryCTA)
                            .frame(maxWidth: .infinity, minHeight: 48)
                            .background(AntigravityTheme.accentPeriwinkle, in: Capsule())
                        }
                        .buttonStyle(AntigravityTactileButtonStyle())
                        .accessibilityIdentifier("btn-swarm-mention-\(member.name)")
                    }
                    .padding(.horizontal, 16)
                    .padding(.top, 6)
                    .padding(.bottom, 28)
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
            sheetHeaderBar(
                leftIcon: "chevron.left",
                leftAccessibilityLabel: lang.t("Back", "返回"),
                leftAccessibilityId: "btn-activity-back",
                title: lang.t("Discussion Board", "共享讨论板"),
                onLeftTap: popRoute
            ) {}

            ScrollView {
                LazyVStack(alignment: .leading, spacing: 14) {
                    if let members = board?.members, !members.isEmpty {
                        ScrollView(.horizontal, showsIndicators: false) {
                            HStack(spacing: 8) {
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
                            .font(.system(size: 13.5))
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                            .padding(.top, 12)
                    } else {
                        ForEach(filteredPosts) { post in
                            swarmPostCard(post)
                        }
                    }
                }
                .padding(.horizontal, 16)
                .padding(.top, 6)
                .padding(.bottom, 28)
            }
            .antigravitySoftVerticalScrollEdges()
        }
        .accessibilityIdentifier("sheet_swarm_discussion_board")
    }

    // MARK: - Shared Subcomponents

    private func sheetHeaderBar<Trailing: View>(
        leftIcon: String,
        leftAccessibilityLabel: String,
        leftAccessibilityId: String,
        title: String,
        onLeftTap: @escaping () -> Void,
        @ViewBuilder trailing: () -> Trailing
    ) -> some View {
        ZStack {
            Text(title)
                .font(.system(size: 17, weight: .semibold))
                .foregroundStyle(AntigravityTheme.inkReading)
                .lineLimit(1)
                .truncationMode(.tail)
                .padding(.horizontal, 74)

            HStack {
                AntigravityGlassIconButton(
                    systemImage: leftIcon,
                    diameter: 36,
                    iconSize: 14,
                    iconWeight: .semibold,
                    accessibilityLabel: leftAccessibilityLabel,
                    accessibilityIdentifier: leftAccessibilityId,
                    action: onLeftTap
                )
                Spacer()
                trailing()
            }
        }
        .padding(.horizontal, 12)
        .padding(.top, 12)
        .padding(.bottom, 8)
    }

    private func sectionHeaderRow(
        title: String,
        tint: Color,
        collapsible: Bool,
        isExpanded: Bool,
        action: @escaping () -> Void
    ) -> some View {
        Group {
            if collapsible {
                Button(action: action) {
                    HStack(spacing: 5) {
                        Text(title)
                            .font(.system(size: 13, weight: .semibold))
                        Image(systemName: isExpanded ? "chevron.down" : "chevron.right")
                            .font(.system(size: 10.5, weight: .semibold))
                    }
                    .foregroundStyle(tint)
                    .padding(.horizontal, 2)
                    .frame(minHeight: 28)
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
            } else {
                Text(title)
                    .font(.system(size: 13, weight: .semibold))
                    .foregroundStyle(tint)
                    .padding(.horizontal, 2)
            }
        }
    }

    private func statusCapsuleBadge(for task: ConversationActivityTask) -> some View {
        let tint: Color = {
            if task.isWaiting { return AntigravityTheme.statusWaiting }
            if task.isRunning { return AntigravityTheme.accentPeriwinkle }
            if task.status == .error { return AntigravityTheme.statusError }
            return AntigravityTheme.statusDone
        }()
        let label: String = {
            if task.isWaiting { return lang.t("Waiting", "待审批") }
            if task.isRunning { return task.durationLabel ?? lang.t("Running", "运行中") }
            if let code = task.exitCode { return "exit \(code)" }
            return task.status.localizedTitle(for: lang)
        }()
        return Text(label)
            .font(.system(size: 11.5, weight: .semibold, design: .monospaced))
            .foregroundStyle(tint)
            .padding(.horizontal, 9)
            .padding(.vertical, 4)
            .background(tint.opacity(0.14), in: Capsule())
    }

    private func metadataPill(icon: String, text: String, monospaced: Bool) -> some View {
        HStack(spacing: 4) {
            Image(systemName: icon)
                .font(.system(size: 10.5, weight: .semibold))
            Text(text)
                .font(monospaced ? .system(size: 11.5, design: .monospaced) : .system(size: 11.5, weight: .medium))
                .lineLimit(1)
                .truncationMode(.middle)
        }
        .foregroundStyle(AntigravityTheme.inkSecondary)
        .padding(.horizontal, 9)
        .padding(.vertical, 5)
        .background(AntigravityTheme.surfaceElevated, in: Capsule())
    }

    private func codeDetailBlock(
        title: String,
        copyKey: String,
        rawText: String,
        highlighted: Bool,
        isPlaceholder: Bool = false
    ) -> some View {
        let isCopied = copiedTargetKey == copyKey
        return VStack(alignment: .leading, spacing: 8) {
            HStack {
                Text(title)
                    .font(.system(size: 13.5, weight: .medium))
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                Spacer()
                if !isPlaceholder {
                    Button {
                        copyToPasteboard(rawText, key: copyKey)
                    } label: {
                        Image(systemName: isCopied ? "checkmark" : "doc.on.doc")
                            .font(.system(size: 13.5, weight: .medium))
                            .foregroundStyle(isCopied ? AntigravityTheme.statusDone : AntigravityTheme.inkSecondary)
                            .frame(width: 34, height: 30)
                            .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel(lang.t("Copy \(title)", "复制\(title)"))
                    .accessibilityIdentifier("btn-copy-\(copyKey)")
                }
            }
            .padding(.horizontal, 2)

            Group {
                if highlighted {
                    Text(Self.highlightedShellCommand(rawText, isDark: colorScheme == .dark))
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
            .padding(14)
            .antigravityGlassSheetCard(cornerRadius: 18)
        }
    }

    private func swarmPostCard(_ post: SwarmBoardPost) -> some View {
        VStack(alignment: .leading, spacing: 6) {
            HStack(spacing: 6) {
                Text("@\(post.authorName)")
                    .font(.system(size: 13, weight: .bold, design: .monospaced))
                    .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                if !post.mentions.isEmpty {
                    Text("→ " + post.mentions.map { "@\($0)" }.joined(separator: " "))
                        .font(.system(size: 11.5, weight: .medium, design: .monospaced))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .lineLimit(1)
                }
                Spacer()
            }
            Text(post.bodyMarkdown)
                .font(.system(size: 14))
                .foregroundStyle(AntigravityTheme.inkReading)
                .fixedSize(horizontal: false, vertical: true)
        }
        .padding(14)
        .frame(maxWidth: .infinity, alignment: .leading)
        .antigravityGlassSheetCard(cornerRadius: 18)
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
            HStack(spacing: 6) {
                if let dotColor {
                    Circle()
                        .fill(isSelected ? AntigravityTheme.inkOnPrimaryCTA : dotColor)
                        .frame(width: 7, height: 7)
                }
                Text(label)
                    .font(.system(size: 12.5, weight: .semibold, design: dotColor != nil ? .monospaced : .default))
            }
            .foregroundStyle(isSelected ? AntigravityTheme.inkOnPrimaryCTA : AntigravityTheme.inkReading)
            .padding(.horizontal, 12)
            .padding(.vertical, 8)
            .background(
                isSelected ? AntigravityTheme.accentPeriwinkle : AntigravityTheme.surfaceElevated,
                in: Capsule()
            )
        }
        .buttonStyle(AntigravityTactileButtonStyle())
    }

    private func missingItemFallback(message: String) -> some View {
        VStack(spacing: 12) {
            sheetHeaderBar(
                leftIcon: "chevron.left",
                leftAccessibilityLabel: lang.t("Back", "返回"),
                leftAccessibilityId: "btn-activity-back",
                title: lang.t("Details", "详情"),
                onLeftTap: popRoute
            ) {}
            Spacer()
            Text(message)
                .font(.system(size: 14))
                .foregroundStyle(AntigravityTheme.inkSecondary)
            Spacer()
        }
    }

    private func statusTint(for status: CortexStepStatus) -> Color {
        switch status {
        case .done: return AntigravityTheme.statusDone
        case .waiting, .blocked: return AntigravityTheme.statusWaiting
        case .error: return AntigravityTheme.statusError
        case .cancelled: return AntigravityTheme.inkMuted
        default: return AntigravityTheme.accentPeriwinkle
        }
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
        AntigravityHaptics.selection()
        if !navPath.isEmpty {
            navPath.removeLast()
        }
    }

    private func closeSheet() {
        store.presentedSheet = nil
        dismiss()
    }

    // MARK: - Lightweight Shell Syntax Highlighting

    private static func highlightedShellCommand(_ command: String, isDark: Bool) -> AttributedString {
        var result = AttributedString(command)
        let cmdColor = isDark
            ? Color(red: 0.96, green: 0.68, blue: 0.34)
            : Color(red: 0.72, green: 0.36, blue: 0.08)
        let strColor = isDark
            ? Color(red: 0.45, green: 0.84, blue: 0.56)
            : Color(red: 0.12, green: 0.50, blue: 0.24)
        let kwColor = isDark
            ? Color(red: 0.76, green: 0.58, blue: 0.98)
            : Color(red: 0.46, green: 0.22, blue: 0.78)
        let flagColor = isDark
            ? Color(red: 0.52, green: 0.74, blue: 0.98)
            : Color(red: 0.15, green: 0.42, blue: 0.76)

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

/// Isolated leaf view rendering the Claude-inspired top-right Liquid Glass capsule unifying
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

/// Compact circular progress/count ring matching Claude's top-right badge with PocketIon semantic colors.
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
                    lang.t("Tasks (\(activity.badgeCount))", "任务 (\(activity.badgeCount))"),
                    systemImage: activity.hasSwarm && !activity.hasTasks ? "hexagon.fill" : "terminal"
                )
            }
            .accessibilityIdentifier("toolbar-chat-activity")
        }
    }
}
