import Foundation

/// The language and the folder a sentence about a step needs. Both are the iPhone's.
struct WatchStepVoice: Sendable {
    var isChinese = false
    var workspacePath: String?

    func sentence(for step: CascadeStep) -> String {
        step.stepSentence(workspacePath: workspacePath, isChinese: isChinese).text
    }

    func clean(_ text: String) -> String {
        StepDisplayPathFormatter.sanitizeDisplayText(text, workspacePath: workspacePath, isChinese: isChinese)
    }
}

/// Work between two messages, gathered from the items the iPhone draws.
struct WatchWorkProjector {
    private(set) var steps: [CascadeStep] = []
    private var seconds: Int?
    private var outcome = WatchWorkOutcome.completed
    private var ask: WatchSettledAsk?
    private var problem: String?
    private(set) var plan: StepPlanPayload?
    private(set) var focus: String?

    let voice: WatchStepVoice

    init(voice: WatchStepVoice) {
        self.voice = voice
    }

    var isEmpty: Bool { steps.isEmpty && ask == nil && problem == nil }

    mutating func add(group: [CascadeStep], metadata: CascadeEvidenceGroupMetadata) {
        steps += group
        if Self.isMeasured(group, metadata) {
            seconds = (seconds ?? 0) + group.resolveWorkedDurationSeconds(metadata: metadata)
        }
        plan = metadata.stepPlan ?? plan
        focus = metadata.latestFocus ?? focus
        switch metadata.outcome {
        case .completed: outcome = .completed
        case .stopped: outcome = .stopped
        case .failed: outcome = .failed
        }
    }

    /// A step the iPhone shows by itself: one that was asked for, an error, a picture.
    mutating func add(_ step: CascadeStep) {
        if step.isErrorMessageStep {
            guard !step.errorIsBenign else { return }
            let shown = step.resolveErrorPresentation()
            problem = [shown.headline, shown.shortReason]
                .compactMap { $0?.trimmingCharacters(in: .whitespacesAndNewlines) }
                .first { !$0.isEmpty }
            outcome = .failed
            return
        }
        guard !step.isWaitingForUser, step.type != .taskBoundary else { return }
        if let settled = Self.settledAsk(in: step, voice: voice) {
            ask = settled
            return
        }
        guard !WatchNeedProjector.isQuestion(step), step.hasVisibleEvidenceRowContent else { return }
        steps.append(step)
        if let took = Self.seconds(of: step) { seconds = (seconds ?? 0) + took }
        outcome = step.status == .cancelled ? .stopped : .completed
    }

    /// `endsInReply`: the agent went on, so nothing before it ended the turn.
    func line(endsInReply: Bool) -> WatchWorkLine? {
        guard !isEmpty else { return nil }
        let last = steps.last(where: \.hasVisibleEvidenceRowContent)
        return WatchWorkLine(
            outcome: endsInReply ? .completed : outcome,
            seconds: seconds.map { max(1, $0) },
            failedCount: CascadeEvidenceGroupMetadata.countFailedSteps(in: steps),
            most: Self.most(in: steps),
            lastStep: last.map { stepLine(for: $0) },
            ask: ask,
            problem: endsInReply ? nil : problem
        )
    }

    /// The step that runs now. `nil` when the iPhone doesn't know more than that something does.
    func liveStep(last: CascadeStep?) -> WatchStepLine? {
        if let running = steps.last(where: { $0.status == .inProgress && $0.hasVisibleEvidenceRowContent }) {
            return stillGoing(stepLine(for: running))
        }
        if let focus = focus.map(voice.clean), !focus.isEmpty { return stillGoing(WatchStepLine(text: focus, glyph: .other)) }
        let isThinking = last?.type == .plannerResponse && last?.status == .inProgress
            && last?.plannerResponse?.thinking?.isEmpty == false && last?.plannerResponse?.response.isEmpty != false
        return isThinking ? last.map { stillGoing(stepLine(for: $0)) } : nil
    }

    /// Running load test…
    private func stillGoing(_ line: WatchStepLine) -> WatchStepLine {
        guard !line.text.hasSuffix("…") else { return line }
        var next = line
        next.text += "…"
        return next
    }

    func planProgress() -> WatchPlanProgress? {
        guard let plan, !plan.steps.isEmpty else { return nil }
        return WatchPlanProgress(done: plan.completedCount, total: plan.totalCount)
    }

    private func stepLine(for step: CascadeStep) -> WatchStepLine {
        WatchStepLine(
            text: voice.sentence(for: step),
            glyph: Self.glyph(of: step),
            isFailed: step.isRailFailed,
            isSkipped: step.isSkippedStep
        )
    }

    // MARK: - One step

    /// The biggest count. Edits and commands win a draw, as on the iPhone.
    private static func most(in steps: [CascadeStep]) -> WatchWorkCount? {
        let summary = EvidenceWorkSummary(steps: steps)
        let counts = [
            WatchWorkCount(kind: .edits, count: summary.edits),
            WatchWorkCount(kind: .commands, count: summary.commands),
            WatchWorkCount(kind: .subagents, count: summary.subagents),
            WatchWorkCount(kind: .filesRead, count: summary.reads),
            WatchWorkCount(kind: .searches, count: summary.searches),
        ]
        return counts.reduce(nil) { best, next in
            next.count > best?.count ?? 0 ? next : best
        }
    }

    /// It has one line on the Watch.
    private static let longestAsk = 60

    /// The iPhone counts a stretch nobody measured as one second. The Watch leaves the time out.
    private static func isMeasured(_ group: [CascadeStep], _ metadata: CascadeEvidenceGroupMetadata) -> Bool {
        metadata.cachedWorkedDurationSeconds ?? 0 > 1 || metadata.absorbedThinkingSeconds > 0
            || group.contains {
                $0.runCommand?.durationMs != nil || $0.plannerResponse?.thinkingDurationSeconds != nil
                    || PocketIonTime.isKnown($0.createdAt)
            }
    }

    private static func seconds(of step: CascadeStep) -> Int? {
        if let milliseconds = step.runCommand?.durationMs { return milliseconds / 1000 }
        guard PocketIonTime.isKnown(step.createdAt), let ended = step.completedAt else { return nil }
        return max(0, Int(ended.timeIntervalSince(step.createdAt)))
    }

    /// The same requests the iPhone keeps a line for. An allowed command is a step like any other: Ran go test
    private static func settledAsk(in step: CascadeStep, voice: WatchStepVoice) -> WatchSettledAsk? {
        guard let request = step.requestedInteraction, !WatchNeedProjector.isQuestion(step) else { return nil }
        let isDenied = step.status == .cancelled
        guard step.type != .runCommand || isDenied else { return nil }
        let subject = [
            step.runCommand?.proposedCommandLine, step.runCommand?.commandLine, request.runCommand?.proposedCommandLine,
            request.permission.map {
                ApprovalDisplayFormatter.formattedPermissionTarget(action: $0.action, target: $0.target)
            },
            request.filePermission.map { StepDisplayPathFormatter.shortDisplayName($0.absolutePathUri) },
            request.mcpToolName, request.executeUrl.map { StepDisplayPathFormatter.shortHostName($0.url) },
            request.rawSummary, step.displayToolSummary,
        ]
        .compactMap { $0?.split(separator: "\n").first?.trimmingCharacters(in: .whitespaces) }
        .first { !$0.isEmpty }
        return subject.map {
            WatchSettledAsk(
                isAllowed: !isDenied,
                what: WatchNameFormatter.prefix(of: WatchNameFormatter.shorteningPaths(in: $0), characters: longestAsk),
                at: PocketIonTime.isKnown(step.createdAt) ? step.createdAt : nil
            )
        }
    }

    private static func glyph(of step: CascadeStep) -> WatchStepGlyph {
        if step.runCommand != nil { return .command }
        if step.codeAction != nil { return .edit }
        if step.search != nil { return .search }
        if step.subagent != nil { return .subagent }
        switch step.type {
        case .runCommand, .commandStatus, .sendCommandInput: return .command
        case .codeAction: return .edit
        case .listDirectory: return .folder
        case .viewFile, .viewContentChunk: return .read
        case .search: return .search
        case .readUrlContent: return .web
        case .browserSubagent: return .browser
        case .generateImage: return .picture
        case .subagentInvocation, .dynamicWorkflow, .swarmBoard: return .subagent
        case .mcpToolCall, .generic, .workspaceApi: return step.viewFile != nil ? .read : .tool
        case .plannerResponse, .notifyUser: return .thought
        default: return step.viewFile != nil ? .read : .other
        }
    }
}
