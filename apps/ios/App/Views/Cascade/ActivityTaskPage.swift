import AntigravityData
import SwiftUI

/// One task, inside the sheet of all of them: how it stands, what it runs and what came out.
struct ActivityTaskPage: View {
    @Environment(\.appLanguage) private var lang

    let task: ConversationActivityTask
    let isOffline: Bool
    let stop: () -> Void

    var body: some View {
        PocketIonModalSheet(
            .list,
            header: .title(task.detailNavigationTitle(for: lang), wayOut: .back),
            identifiers: .init(back: "btn-activity-back")
        ) {
            heading
            if hasFacts { facts }
            if task.isWaiting, let question = task.waitingApprovalTitle, !question.isEmpty { asks(question) }
            if let command = task.commandText, !command.isEmpty {
                PocketIonSheetCodeBlock(
                    title: task.kind == .workflow ? lang.t("Script", "编排脚本") : lang.t("Command", "命令"),
                    text: command,
                    isCommand: task.kind == .shell || task.kind == .background,
                    copyIdentifier: "btn-copy-cmd-\(task.id)"
                )
            }
            output
            if task.canStop { stopButton }
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("sheet_activity_task_detail")
    }

    // MARK: Heading

    private var heading: some View {
        PocketIonSheetPageHeading(title: task.title) {
            if task.mark(isOffline: isOffline) == .running {
                TimelineView(.periodic(from: .now, by: 1)) { context in
                    PocketIonRowLineText(line: standing(now: PageNow.standsAt ?? context.date))
                }
            } else {
                AtPageNow { page in PocketIonRowLineText(line: standing(now: page.now)) }
            }
        }
    }

    /// How it stands, and since when.
    private func standing(now: Date) -> SheetRowLine {
        let state: SheetRowLine.Part = switch task.mark(isOffline: isOffline) {
        case .needsYou: .init(PocketIonConversationState.needsYou.word(lang) ?? "", tone: .needsYou)
        case .notLive: .init(PocketIonConversationState.notConnected.word(lang) ?? "")
        case .running: .init(PocketIonConversationState.running.voice(lang) ?? "")
        case .failed: .init(task.rowLine(isOffline: isOffline, lang)?.text ?? PocketIonConversationState.failed.word(lang) ?? "", tone: .failed)
        case .done: .init(task.status == .cancelled ? PocketIonWords.stopped(lang) : PocketIonWords.finished(lang))
        }
        let time = task.timeText(isOffline: isOffline, now: now, lang).map { SheetRowLine.Part($0) }
        return SheetRowLine([state, time].compactMap { $0 })
    }

    // MARK: Facts

    private var folder: String? {
        task.cwd.flatMap { $0.isEmpty ? nil : ApprovalDisplayFormatter.abbreviateHomePath($0) }
    }

    private var model: String? {
        task.modelLabel.flatMap { $0.isEmpty ? nil : $0 }
    }

    /// How long it took, or how many of its agents are through. While it runs, the heading counts.
    private var duration: String? {
        guard let text = task.durationText(for: lang), text.lowercased() != "running" else { return nil }
        return task.kind == .workflow || task.isFinished ? text : nil
    }

    private var hasFacts: Bool {
        folder != nil || model != nil || duration != nil
    }

    private var facts: some View {
        PocketIonSheetSection {
            if let folder {
                PocketIonListRow(
                    title: lang.t("Folder", "文件夹"),
                    titleWeight: .regular,
                    subtitle: ConversationPlace.breakable(folder),
                    subtitleIsMonospaced: true,
                    subtitleLineLimit: 3
                )
                .accessibilityElement(children: .ignore)
                .accessibilityLabel("\(lang.t("Folder", "文件夹")), \(folder)")
            }
            if let model {
                PocketIonListRow(title: lang.t("Model", "模型"), titleWeight: .regular, trailingValue: model)
            }
            if let duration {
                PocketIonListRow(
                    title: task.kind == .workflow ? lang.t("Agents done", "已完成的 Agent") : lang.t("Took", "用时"),
                    titleWeight: .regular,
                    trailingValue: duration
                )
            }
        }
    }

    // MARK: Rest

    private func asks(_ question: String) -> some View {
        PocketIonSheetSection(lang.t("Asks for", "请求确认")) {
            Text(question)
                .pocketIonFont(.callout)
                .foregroundStyle(AntigravityTheme.inkReading)
                .frame(maxWidth: .infinity, alignment: .leading)
                .pocketIonSheetRow(lines: 1, hasIcon: false)
        }
    }

    private var output: some View {
        PocketIonSheetCodeBlock(
            title: lang.t("Output", "输出"),
            text: task.outputText ?? (
                task.isRunning
                    ? lang.t(
                        "Running… output will update as the command progresses.",
                        "运行中… 输出将在执行过程中同步更新。"
                    )
                    : PocketIonWords.noOutput(lang)
            ),
            isPlaceholder: task.outputText == nil,
            copyIdentifier: "btn-copy-out-\(task.id)"
        )
    }

    private var stopButton: some View {
        PocketIonCapsuleButton(
            lang.t("Stop task", "停止任务"),
            systemImage: "stop.fill",
            role: .destructive,
            size: .large,
            isFullWidth: true,
            accessibilityIdentifier: "btn-activity-stop-task"
        ) {
            AntigravityHaptics.sent()
            stop()
        }
    }
}
