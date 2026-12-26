import Foundation

/// Top-level tab inside the unified Activity Sheet (Swarm + Background Tasks).
/// When a conversation only has background tasks (no active Swarm), the sheet omits
/// the segmented tab control and presents `.tasks` directly.
public enum ConversationActivityTab: String, ResilientStringEnum, CaseIterable {
    case tasks
    case swarm

    public static var unknownFallback: ConversationActivityTab { .tasks }
}

public enum ActivityTaskKind: String, ResilientStringEnum, CaseIterable {
    case shell
    case subagent
    case workflow
    case background

    public static var unknownFallback: ActivityTaskKind { .background }

    /// Canonical SF Symbol representing this background task category.
    public var symbolName: String {
        switch self {
        case .shell:
            return "terminal.fill"
        case .subagent:
            return "sparkles"
        case .workflow:
            return "arrow.triangle.branch"
        case .background:
            return "bolt.fill"
        }
    }
}

/// Pure-Swift semantic accent slot for background task lead badges (maps 1:1 to `PocketIonAccentSlot` in UI).
public enum ActivityTaskBadgeSlot: String, Sendable, Equatable, Hashable, CaseIterable {
    case amber
    case ionBlue
    case coral
    case neutral
}

/// Resolved SF Symbol and semantic accent slot for a Background Tasks list row's leading capsule badge.
public struct ActivityTaskLeadBadge: Sendable, Equatable, Hashable {
    public let systemName: String
    public let slot: ActivityTaskBadgeSlot

    public init(systemName: String, slot: ActivityTaskBadgeSlot) {
        self.systemName = systemName
        self.slot = slot
    }
}

/// Unified, human-readable item rendered in the Background Tasks list and
/// drill-down detail screen (Bash / Subagent / Workflow / Background Process).
public struct ConversationActivityTask: Codable, Sendable, Equatable, Hashable, Identifiable {
    public var id: String
    public var kind: ActivityTaskKind
    public var title: String
    public var status: CortexStepStatus
    public var commandText: String?
    public var outputText: String?
    public var cwd: String?
    public var exitCode: Int?
    /// The computer's own text, `4/7` or `2m`. What we measured is `durationMs`.
    public var durationLabel: String?
    public var durationMs: Int?
    /// Where the clock of a running task counts from. nil when that isn't known.
    public var startedAt: Date?
    /// nil when that isn't known, or while it runs.
    public var finishedAt: Date?
    public var stepIndex: Int?
    public var modelLabel: String?
    public var waitingApprovalTitle: String?
    public var subagentId: String?
    public var backgroundTaskId: String?
    public var canStop: Bool

    public init(
        id: String,
        kind: ActivityTaskKind,
        title: String,
        status: CortexStepStatus,
        commandText: String? = nil,
        outputText: String? = nil,
        cwd: String? = nil,
        exitCode: Int? = nil,
        durationLabel: String? = nil,
        durationMs: Int? = nil,
        startedAt: Date? = nil,
        finishedAt: Date? = nil,
        stepIndex: Int? = nil,
        modelLabel: String? = nil,
        waitingApprovalTitle: String? = nil,
        subagentId: String? = nil,
        backgroundTaskId: String? = nil,
        canStop: Bool = false
    ) {
        self.id = id
        self.kind = kind
        self.title = title
        self.status = status
        self.commandText = commandText
        self.outputText = outputText
        self.cwd = cwd
        self.exitCode = exitCode
        self.durationLabel = durationLabel
        self.durationMs = durationMs
        self.startedAt = startedAt
        self.finishedAt = finishedAt
        self.stepIndex = stepIndex
        self.modelLabel = modelLabel
        self.waitingApprovalTitle = waitingApprovalTitle
        self.subagentId = subagentId
        self.backgroundTaskId = backgroundTaskId
        self.canStop = canStop
    }

    public var isWaiting: Bool {
        status == .waiting || status == .blocked
    }

    public var isRunning: Bool {
        status == .inProgress || status == .pending
    }

    public var isFinished: Bool {
        !isWaiting && !isRunning
    }

    public func kindDisplayTitle(for language: AppLanguage) -> String {
        switch kind {
        case .shell:
            return "Shell"
        case .subagent:
            return language.t("Subagent", "子代理")
        case .workflow:
            return language.t("Workflow", "工作流")
        case .background:
            return language.t("Background", "后台任务")
        }
    }

    public func detailNavigationTitle(for language: AppLanguage) -> String {
        switch kind {
        case .shell:
            return "Bash"
        case .subagent:
            return language.t("Subagent", "子代理")
        case .workflow:
            return language.t("Workflow", "工作流")
        case .background:
            return language.t("Task", "任务详情")
        }
    }

    /// `42s` when it is over, otherwise the computer's own text. A length measured while it still runs would stand
    /// still, so there the clock counts from `startedAt`.
    public func durationText(for language: AppLanguage) -> String? {
        if !isRunning, let took = PocketIonTime.tookOrNil(milliseconds: durationMs, language) { return took }
        let label = durationLabel?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        return label.isEmpty ? nil : label
    }

    public func subtitleLine(for language: AppLanguage) -> String {
        var parts: [String] = [kindDisplayTitle(for: language)]
        if isWaiting {
            parts.append(language.t("Needs approval", "等待审批"))
        } else if isRunning {
            let dur = durationText(for: language) ?? ""
            if !dur.isEmpty && dur.lowercased() != "running" {
                parts.append(language.t("Running \(dur)", "运行中 \(dur)"))
            } else {
                parts.append(language.t("Running", "运行中"))
            }
        } else {
            if let dur = durationText(for: language) {
                parts.append(dur)
            }
            if let code = exitCode {
                parts.append(language.t("exit \(code)", "退出码 \(code)"))
            } else if status == .error {
                parts.append(language.t("Failed", "失败"))
            } else if status == .cancelled {
                parts.append(language.t("Stopped", "已停止"))
            }
        }
        return parts.joined(separator: " · ")
    }
}

/// Aggregated, immutable activity snapshot for a single conversation combining
/// Shell commands, Subagents, Dynamic Workflows, Overview background tasks, and active Swarm board.
public struct ConversationActivitySnapshot: Sendable, Equatable {
    public var tasks: [ConversationActivityTask]
    public var swarmBoard: SwarmBoardPayload?

    public init(
        tasks: [ConversationActivityTask] = [],
        swarmBoard: SwarmBoardPayload? = nil
    ) {
        self.tasks = tasks
        self.swarmBoard = swarmBoard
    }

    public static let empty = ConversationActivitySnapshot()

    public var waitingTasks: [ConversationActivityTask] {
        tasks.filter(\.isWaiting)
    }

    public var runningTasks: [ConversationActivityTask] {
        tasks.filter(\.isRunning)
    }

    public var activeTasks: [ConversationActivityTask] {
        waitingTasks + runningTasks
    }

    public var finishedTasks: [ConversationActivityTask] {
        tasks.filter(\.isFinished)
    }

    public var hasTasks: Bool {
        !tasks.isEmpty
    }

    public var hasSwarm: Bool {
        guard let board = swarmBoard else { return false }
        return !board.members.isEmpty || !board.posts.isEmpty
    }

    public var hasAnyActivity: Bool {
        hasTasks || hasSwarm
    }

    public var showsTabSwitcher: Bool {
        hasTasks && hasSwarm
    }

    public var swarmMemberCount: Int {
        swarmBoard?.members.count ?? 0
    }

    public var activeSwarmMemberCount: Int {
        swarmBoard?.members.filter {
            $0.status == .inProgress || $0.status == .pending || $0.status == .waiting || $0.status == .blocked
        }.count ?? 0
    }

    public var waitingSwarmMemberCount: Int {
        swarmBoard?.members.filter {
            $0.status == .waiting || $0.status == .blocked
        }.count ?? 0
    }

    public var activeCount: Int {
        activeTasks.count + activeSwarmMemberCount
    }

    public var waitingCount: Int {
        waitingTasks.count + waitingSwarmMemberCount
    }

    /// Compact numeric count shown inside the top-bar circular activity badge.
    public var badgeCount: Int {
        hasTasks ? tasks.count : swarmMemberCount
    }

    /// Completion progress fraction in `0.08...1.0` for the circular progress ring in the top-bar capsule.
    public var completionFraction: Double {
        let total = tasks.count + swarmMemberCount
        guard total > 0 else { return 0 }
        let finished = finishedTasks.count + (swarmMemberCount - activeSwarmMemberCount)
        return min(1.0, max(0.08, Double(finished) / Double(total)))
    }

    public var defaultTab: ConversationActivityTab {
        if hasSwarm && !hasTasks { return .swarm }
        if !hasSwarm { return .tasks }
        if waitingSwarmMemberCount > 0 && waitingTasks.isEmpty { return .swarm }
        return .tasks
    }

    public static func build(
        steps: [CascadeStep],
        overview: ConversationOverviewSnapshot = ConversationOverviewSnapshot(),
        preferredSwarmStepIndex: Int? = nil,
        fallbackSwarmBoard: SwarmBoardPayload? = nil,
        supportsStopSubagent: Bool = false,
        supportsCancelBackgroundTask: Bool = false
    ) -> ConversationActivitySnapshot {
        var collectedTasks: [ConversationActivityTask] = []
        var seenCommandIds = Set<String>()
        var seenSubagentIds = Set<String>()
        var seenWorkflowIds = Set<String>()
        var resolvedSwarmBoard: SwarmBoardPayload? = preferredSwarmStepIndex.flatMap { idx in
            steps.first(where: { $0.stepIndex == idx })?.swarmBoard
        }

        for step in steps.reversed() {
            if let board = step.swarmBoard {
                if resolvedSwarmBoard == nil {
                    resolvedSwarmBoard = board
                } else if resolvedSwarmBoard?.posts.isEmpty == true && !board.posts.isEmpty {
                    resolvedSwarmBoard?.posts = board.posts
                }
            }

            if let cmd = step.runCommand {
                let trimmedId = cmd.commandId.trimmingCharacters(in: .whitespacesAndNewlines)
                let dedupeKey = trimmedId.isEmpty ? "step-\(step.stepIndex)" : trimmedId
                if seenCommandIds.insert(dedupeKey).inserted {
                    let rawCmd = (cmd.commandLine.isEmpty ? (cmd.proposedCommandLine ?? "") : cmd.commandLine)
                        .trimmingCharacters(in: .whitespacesAndNewlines)
                    let effectiveStatus = resolveCommandStatus(stepStatus: step.status, exitCode: cmd.exitCode)
                    let trimmedOutput = cmd.outputPreview?.trimmingCharacters(in: .whitespacesAndNewlines)
                    let trimmedCwd = cmd.cwd.trimmingCharacters(in: .whitespacesAndNewlines)
                    collectedTasks.append(
                        ConversationActivityTask(
                            id: "cmd-\(dedupeKey)",
                            kind: .shell,
                            title: formatCommandTitle(
                                fallbackSummary: step.fallbackSummary,
                                commandLine: rawCmd
                            ),
                            status: effectiveStatus,
                            commandText: rawCmd.isEmpty ? nil : rawCmd,
                            outputText: (trimmedOutput?.isEmpty == false) ? trimmedOutput : nil,
                            cwd: trimmedCwd.isEmpty ? nil : trimmedCwd,
                            exitCode: cmd.exitCode,
                            durationMs: cmd.durationMs,
                            // A command that had to be allowed first began later, and nobody says when.
                            startedAt: step.requestedInteraction == nil ? startedAt(step) : nil,
                            finishedAt: finishedAt(step, durationMs: cmd.durationMs),
                            stepIndex: step.stepIndex,
                            waitingApprovalTitle: (effectiveStatus == .waiting || effectiveStatus == .blocked)
                                ? step.requestedInteraction?.rawSummary
                                : nil,
                            canStop: false
                        )
                    )
                }
            }

            if let sub = step.subagent {
                let trimmedId = sub.subagentId.trimmingCharacters(in: .whitespacesAndNewlines)
                let dedupeKey = trimmedId.isEmpty ? "sub-step-\(step.stepIndex)" : trimmedId
                if seenSubagentIds.insert(dedupeKey).inserted {
                    let effectiveStatus = sub.status != .unspecified ? sub.status : step.status
                    let isActive = effectiveStatus == .inProgress || effectiveStatus == .pending || effectiveStatus == .waiting || effectiveStatus == .blocked
                    let role = sub.role.trimmingCharacters(in: .whitespacesAndNewlines)
                    let typeName = sub.typeName.trimmingCharacters(in: .whitespacesAndNewlines)
                    let model = sub.modelLabel.trimmingCharacters(in: .whitespacesAndNewlines)
                    let summary = sub.summary.trimmingCharacters(in: .whitespacesAndNewlines)
                    let waitingTitle = sub.waitingApprovalTitle?.trimmingCharacters(in: .whitespacesAndNewlines)
                    var cmdSpec = "invoke_subagent(type=\"\(sub.typeName)\", role=\"\(sub.role)\""
                    if !model.isEmpty {
                        cmdSpec += ", model=\"\(model)\""
                    }
                    cmdSpec += ")"

                    collectedTasks.append(
                        ConversationActivityTask(
                            id: "sub-\(dedupeKey)",
                            kind: .subagent,
                            title: !role.isEmpty ? role : (!typeName.isEmpty ? typeName : "Subagent"),
                            status: effectiveStatus,
                            commandText: cmdSpec,
                            outputText: summary.isEmpty ? nil : summary,
                            startedAt: startedAt(step),
                            finishedAt: finishedAt(step),
                            stepIndex: step.stepIndex,
                            modelLabel: model.isEmpty ? nil : model,
                            waitingApprovalTitle: (waitingTitle?.isEmpty == false) ? waitingTitle : nil,
                            subagentId: sub.subagentId,
                            canStop: isActive && supportsStopSubagent
                        )
                    )
                }
            }

            if let wf = step.dynamicWorkflow {
                let trimmedId = wf.workflowId.trimmingCharacters(in: .whitespacesAndNewlines)
                let dedupeKey = trimmedId.isEmpty ? "wf-step-\(step.stepIndex)" : trimmedId
                if seenWorkflowIds.insert(dedupeKey).inserted {
                    let phasesText = wf.phases.map { phase in
                        let mark = phase.isCompleted ? "[done]" : "[running]"
                        return "\(mark) \(phase.name)"
                    }.joined(separator: "\n")
                    let desc = wf.description.trimmingCharacters(in: .whitespacesAndNewlines)
                    let script = wf.pythonScript.trimmingCharacters(in: .whitespacesAndNewlines)
                    collectedTasks.append(
                        ConversationActivityTask(
                            id: "wf-\(dedupeKey)",
                            kind: .workflow,
                            title: !desc.isEmpty ? desc : (wf.currentPhase.isEmpty ? "Dynamic Workflow" : wf.currentPhase),
                            status: step.status,
                            commandText: script.isEmpty ? nil : script,
                            outputText: phasesText.isEmpty ? nil : phasesText,
                            durationLabel: "\(wf.completedAgents)/\(max(1, wf.totalAgents))",
                            startedAt: startedAt(step),
                            finishedAt: finishedAt(step),
                            stepIndex: step.stepIndex,
                            canStop: false
                        )
                    )
                }
            }
        }

        for sub in overview.subagents {
            let dedupeKey = sub.subagentId.trimmingCharacters(in: .whitespacesAndNewlines)
            if !dedupeKey.isEmpty && seenSubagentIds.insert(dedupeKey).inserted {
                let isActive = sub.status == .inProgress || sub.status == .pending || sub.status == .waiting || sub.status == .blocked
                let role = sub.role.trimmingCharacters(in: .whitespacesAndNewlines)
                let summary = sub.summary.trimmingCharacters(in: .whitespacesAndNewlines)
                let model = sub.modelLabel.trimmingCharacters(in: .whitespacesAndNewlines)
                let waitingTitle = sub.waitingApprovalTitle?.trimmingCharacters(in: .whitespacesAndNewlines)
                collectedTasks.append(
                    ConversationActivityTask(
                        id: "sub-\(dedupeKey)",
                        kind: .subagent,
                        title: role.isEmpty ? (sub.typeName.isEmpty ? "Subagent" : sub.typeName) : role,
                        status: sub.status,
                        commandText: "invoke_subagent(type=\"\(sub.typeName)\", role=\"\(sub.role)\")",
                        outputText: summary.isEmpty ? nil : summary,
                        modelLabel: model.isEmpty ? nil : model,
                        waitingApprovalTitle: (waitingTitle?.isEmpty == false) ? waitingTitle : nil,
                        subagentId: sub.subagentId,
                        canStop: isActive && supportsStopSubagent
                    )
                )
            }
        }

        for bg in overview.backgroundTasks {
            let dedupeKey = bg.id.trimmingCharacters(in: .whitespacesAndNewlines)
            if !dedupeKey.isEmpty && seenCommandIds.insert(dedupeKey).inserted {
                let isActive = bg.status == .inProgress || bg.status == .pending || bg.status == .waiting || bg.status == .blocked
                let title = bg.title.trimmingCharacters(in: .whitespacesAndNewlines)
                let cmdSummary = bg.commandSummary.trimmingCharacters(in: .whitespacesAndNewlines)
                let elapsed = bg.elapsedLabel.trimmingCharacters(in: .whitespacesAndNewlines)
                collectedTasks.append(
                    ConversationActivityTask(
                        id: "bg-\(dedupeKey)",
                        kind: .background,
                        title: title.isEmpty ? formatCommandTitle(fallbackSummary: nil, commandLine: cmdSummary) : title,
                        status: bg.status,
                        commandText: cmdSummary.isEmpty ? nil : cmdSummary,
                        durationLabel: elapsed.isEmpty ? nil : elapsed,
                        backgroundTaskId: bg.id,
                        canStop: isActive && bg.canCancel && supportsCancelBackgroundTask
                    )
                )
            }
        }

        let ordered = collectedTasks.filter(\.isWaiting)
            + collectedTasks.filter(\.isRunning)
            + collectedTasks.filter(\.isFinished)

        let finalBoard: SwarmBoardPayload? = {
            if let live = fallbackSwarmBoard, (!live.members.isEmpty || !live.posts.isEmpty) {
                return live
            }
            return resolvedSwarmBoard ?? fallbackSwarmBoard
        }()

        return ConversationActivitySnapshot(
            tasks: ordered,
            swarmBoard: finalBoard
        )
    }

    /// A step without a time has 0 there.
    private static func startedAt(_ step: CascadeStep) -> Date? {
        PocketIonTime.isKnown(step.createdAt) ? step.createdAt : nil
    }

    /// The computer says when a step ended, or how long its command took. That helps only when we know when it began.
    private static func finishedAt(_ step: CascadeStep, durationMs: Int? = nil) -> Date? {
        if let completedAt = step.completedAt, PocketIonTime.isKnown(completedAt) { return completedAt }
        guard step.requestedInteraction == nil, let startedAt = startedAt(step), let durationMs, durationMs > 0 else { return nil }
        return startedAt.addingTimeInterval(Double(durationMs) / 1_000)
    }

    private static func resolveCommandStatus(stepStatus: CortexStepStatus, exitCode: Int?) -> CortexStepStatus {
        if stepStatus != .unspecified { return stepStatus }
        guard let code = exitCode else { return .done }
        return code == 0 ? .done : .error
    }

    public static func formatCommandTitle(fallbackSummary: String?, commandLine: String) -> String {
        if let clean = fallbackSummary?.trimmingCharacters(in: .whitespacesAndNewlines),
           !clean.isEmpty,
           !clean.contains("\n"),
           clean.count <= 100 {
            return clean
        }
        let firstLine = commandLine
            .split(whereSeparator: \.isNewline)
            .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
            .first(where: { !$0.isEmpty && !$0.hasPrefix("#") }) ?? ""
        if firstLine.isEmpty { return "Shell command" }
        if firstLine.count > 96 {
            return String(firstLine.prefix(95)) + "…"
        }
        return firstLine
    }

    public static func extractMentions(from text: String) -> [String] {
        guard let regex = try? NSRegularExpression(pattern: #"@([A-Za-z0-9][A-Za-z0-9_-]{0,23})"#) else {
            return []
        }
        let nsText = text as NSString
        let matches = regex.matches(in: text, range: NSRange(location: 0, length: nsText.length))
        var seen = Set<String>()
        var result: [String] = []
        for match in matches where match.numberOfRanges > 1 {
            let token = nsText.substring(with: match.range(at: 1))
            if !token.isEmpty && seen.insert(token).inserted {
                result.append(token)
            }
        }
        return result
    }
}
