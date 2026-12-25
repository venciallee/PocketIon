import AntigravityData
import SwiftUI

/// The tasks of a conversation: waiting for you, running, finished (`v2-ios-activity`).
struct ActivityTaskSections: View {
    @Environment(\.appLanguage) private var lang

    let snapshot: ConversationActivitySnapshot
    let isOffline: Bool
    @Binding var showsFinished: Bool
    let open: (ConversationActivityTask) -> Void

    var body: some View {
        if !snapshot.waitingTasks.isEmpty {
            PocketIonSheetSection(title(.waiting, snapshot.waitingTasks)) { rows(snapshot.waitingTasks) }
        }
        if !snapshot.runningTasks.isEmpty {
            PocketIonSheetSection(title(.running, snapshot.runningTasks)) { rows(snapshot.runningTasks) }
        }
        if !snapshot.finishedTasks.isEmpty {
            PocketIonSheetSection(
                title(.finished, snapshot.finishedTasks),
                isOpen: $showsFinished,
                toggleIdentifier: "activity-section-finished"
            ) {
                rows(snapshot.finishedTasks)
            }
        }
    }

    private func title(_ section: ActivityTaskSection, _ tasks: [ConversationActivityTask]) -> String {
        section.title(tasks.count, lang)
    }

    private func rows(_ tasks: [ConversationActivityTask]) -> some View {
        ForEach(tasks) { task in
            ActivityTaskRow(task: task, isOffline: isOffline) { open(task) }
        }
    }
}

struct ActivityTaskRow: View {
    @Environment(\.appLanguage) private var lang

    let task: ConversationActivityTask
    let isOffline: Bool
    let open: () -> Void

    var body: some View {
        // Once a minute, for "2m ago" and for VoiceOver. The seconds of a running task are drawn by its time alone.
        TimelineView(.everyMinute) { context in
            let now = max(context.date, Date())
            Button {
                AntigravityHaptics.selection()
                open()
            } label: {
                row(now: now)
            }
            .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.985, pressedOpacity: 0.90))
            .accessibilityLabel(task.rowVoice(isOffline: isOffline, now: now, lang))
            .accessibilityIdentifier("activity-task-row-\(task.id)")
            .modifier(ReviewAction(title: task.isWaiting ? review : nil, run: open))
        }
    }

    private var review: String { lang.t("Review", "审批") }

    private func row(now: Date) -> some View {
        let badge = task.leadBadge(isOffline: isOffline)
        return PocketIonListRow(
            leading: .badge(systemName: badge.systemName, slot: PocketIonAccentSlot(badge.slot)),
            title: task.title,
            line: task.rowLine(isOffline: isOffline, lang)
        ) {
            if task.isWaiting {
                PocketIonSheetInkButton(
                    title: review,
                    size: .row,
                    isFilled: true,
                    identifier: "btn-activity-review-\(task.id)",
                    action: open
                )
                .fixedSize()
            } else {
                ActivityTaskTime(task: task, isOffline: isOffline, now: now)
            }
        }
    }
}

/// VoiceOver finds Review among the actions of the row, not as a second button that does the same.
private struct ReviewAction: ViewModifier {
    let title: String?
    let run: () -> Void

    func body(content: Content) -> some View {
        if let title {
            content.accessibilityAction(named: Text(title), run)
        } else {
            content
        }
    }
}

/// Counts up while the task runs. Nothing, and no room for it, when the time isn't known.
private struct ActivityTaskTime: View {
    @Environment(\.appLanguage) private var lang

    let task: ConversationActivityTask
    let isOffline: Bool
    let now: Date

    var body: some View {
        if task.timeText(isOffline: isOffline, now: now, lang) != nil {
            if let startedAt = task.startedAt, task.mark(isOffline: isOffline) == .running {
                TimelineView(.periodic(from: startedAt, by: 1)) { context in text(now: max(context.date, now)) }
            } else {
                text(now: now)
            }
        }
    }

    private func text(now: Date) -> some View {
        Text(task.timeText(isOffline: isOffline, now: now, lang) ?? "")
            .pocketIonFont(.footnote)
            .monospacedDigit()
            .foregroundStyle(AntigravityTheme.inkSecondary)
            .lineLimit(1)
            .fixedSize()
            .accessibilityIdentifier("activity-task-time-\(task.id)")
    }
}

extension PocketIonAccentSlot {
    init(_ slot: ActivityTaskBadgeSlot) {
        self = switch slot {
        case .amber: .amber
        case .ionBlue: .ionBlue
        case .coral: .coral
        case .neutral: .neutral
        }
    }
}
