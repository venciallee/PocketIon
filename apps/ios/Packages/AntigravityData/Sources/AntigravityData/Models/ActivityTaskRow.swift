import Foundation

/// The sections of Background tasks, in their order (`v2-ios-activity`, `v2-and-activity`). Kotlin twin:
/// `ActivityTaskRow.kt`.
public enum ActivityTaskSection: CaseIterable, Sendable {
    case waiting
    case running
    case finished

    /// "Finished · 5"
    public func title(_ count: Int, _ language: AppLanguage) -> String {
        let name = switch self {
        case .waiting: PocketIonWords.needsYou(language)
        case .running: PocketIonConversationState.running.voice(language) ?? ""
        case .finished: language.t("Finished", "已完成")
        }
        return name + SheetRowLine.separator + "\(count)"
    }
}

/// What the badge of a task shows. While it is there it has the glyph of its kind, so the kind needs no word.
public enum ActivityTaskMark: Sendable, Equatable {
    /// Glyph of the kind on amber.
    case needsYou
    /// Glyph of the kind on blue.
    case running
    /// Glyph of the kind on grey: the computer can't be reached, nobody knows whether it still runs.
    case notLive
    /// A cross on coral.
    case failed
    /// A grey check on grey. Green is for what you haven't read.
    case done
}

public extension ConversationActivityTask {
    /// The command finishes either way: what tells is its exit code.
    var hasFailed: Bool {
        isFinished && status != .cancelled && (status == .error || (exitCode ?? 0) != 0)
    }

    func mark(isOffline: Bool) -> ActivityTaskMark {
        if !isFinished && isOffline { return .notLive }
        if isWaiting { return .needsYou }
        if isRunning { return .running }
        return hasFailed ? .failed : .done
    }

    func leadBadge(isOffline: Bool) -> ActivityTaskLeadBadge {
        switch mark(isOffline: isOffline) {
        case .needsYou: ActivityTaskLeadBadge(systemName: kind.symbolName, slot: .amber)
        case .running: ActivityTaskLeadBadge(systemName: kind.symbolName, slot: .ionBlue)
        case .notLive: ActivityTaskLeadBadge(systemName: kind.symbolName, slot: .neutral)
        case .failed: ActivityTaskLeadBadge(systemName: "xmark", slot: .coral)
        case .done: ActivityTaskLeadBadge(systemName: "checkmark", slot: .neutral)
        }
    }

    /// Under the title: how it stands if that needs a word, else what it runs. `nil`: the title already says all there is.
    func rowLine(isOffline: Bool, _ language: AppLanguage) -> SheetRowLine? {
        switch mark(isOffline: isOffline) {
        case .notLive:
            return PocketIonConversationState.notConnected.word(language).map { SheetRowLine($0) }
        case .needsYou:
            let asks = waitingApprovalTitle?.firstFilledLine.flatMap { $0 == title ? nil : $0 }
            return SheetRowLine([
                PocketIonConversationState.needsYou.word(language).map { .init($0, tone: .needsYou) },
                asks.map { .init($0) },
            ].compactMap { $0 })
        case .failed:
            let failed = PocketIonConversationState.failed.word(language) ?? ""
            guard let exitCode, exitCode != 0 else { return SheetRowLine(failed, tone: .failed) }
            let exit = language.t("exit \(exitCode)", "退出码 \(exitCode)")
            return SheetRowLine(failed + SheetRowLine.separator + exit, tone: .failed)
        case .running:
            return whatItRuns(language)
        case .done:
            return status == .cancelled ? SheetRowLine(PocketIonWords.stopped(language)) : whatItRuns(language)
        }
    }

    private func whatItRuns(_ language: AppLanguage) -> SheetRowLine? {
        switch kind {
        case .shell, .background:
            let command = commandText ?? ""
            let line = command
                .split(whereSeparator: \.isNewline)
                .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
                .first { !$0.isEmpty && !$0.hasPrefix("#") }
            // Without a summary the title is the command.
            guard let line, line != title,
                  ConversationActivitySnapshot.formatCommandTitle(fallbackSummary: nil, commandLine: command) != title
            else { return nil }
            return SheetRowLine(line, tone: .command)
        case .subagent:
            // Its `commandText` is a call that only the detail page explains.
            return (outputText?.firstFilledLine ?? modelLabel?.firstFilledLine).map { SheetRowLine($0) }
        case .workflow:
            // How many of its agents are through: 4/7
            return durationLabel?.firstFilledLine.map { SheetRowLine(language.t("\($0) agents", "\($0) 个 Agent")) }
        }
    }

    /// The time at the right of the row. It is made when it is shown: a running task counts up every second, a finished
    /// one says how long ago it ended. `nil`, and no room for it, when it waits for you, when the computer can't be
    /// reached, and when nobody told us the time.
    func timeText(
        isOffline: Bool,
        now: Date = Date(),
        timeZone: TimeZone = .current,
        _ language: AppLanguage,
        style: PocketIonTime.Style = .row
    ) -> String? {
        switch mark(isOffline: isOffline) {
        case .needsYou, .notLive:
            return nil
        case .running:
            guard let startedAt, PocketIonTime.isKnown(startedAt, now: now) else { return computersOwnTime }
            let seconds = Int(now.timeIntervalSince(startedAt).rounded(.down))
            return style == .voice ? PocketIonTime.took(seconds, style: .voice, language) : PocketIonTime.clock(seconds)
        case .failed, .done:
            return PocketIonTime.agoOrNil(finishedAt, now: now, timeZone: timeZone, style: style, language)
        }
    }

    /// The list of the computer's own tasks has no start, only a text such as `2m 41s`, or `running` when it doesn't know.
    private var computersOwnTime: String? {
        guard kind != .workflow, let text = durationLabel?.firstFilledLine, text.lowercased() != "running" else { return nil }
        return text
    }

    /// What it is, how it stands, since when. The row shows the kind and the state in its badge, so here they are words.
    func rowVoice(
        isOffline: Bool,
        now: Date = Date(),
        timeZone: TimeZone = .current,
        _ language: AppLanguage
    ) -> String {
        let state: String? = switch mark(isOffline: isOffline) {
        case .running: PocketIonConversationState.running.voice(language)
        case .done: status == .cancelled ? nil : PocketIonWords.finished(language)
        case .needsYou, .notLive, .failed: nil
        }
        let kindName = switch kind {
        case .shell: "Shell"
        case .subagent: language.t("Subagent", "子 Agent")
        case .workflow: language.t("Workflow", "工作流")
        case .background: language.t("Background task", "后台任务")
        }
        return [
            title,
            kindName,
            state,
            rowLine(isOffline: isOffline, language)?.text,
            timeText(isOffline: isOffline, now: now, timeZone: timeZone, language, style: .voice),
        ]
        .compactMap { $0 }
        .joined(separator: language.t(", ", "，"))
    }
}
