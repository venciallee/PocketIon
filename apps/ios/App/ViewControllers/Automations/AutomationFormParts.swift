import SwiftUI
import AntigravityData

/// The parts New and Edit automation share (UE `v2-ios-automation-new` / `v2-ios-automation-edit`):
/// Instructions first, then Schedule, then Options, with one note at the end.

/// The one field that is needed. The section title names it, so the field itself carries no label.
struct AutomationInstructionsSection: View {
    let lang: AppLanguage
    @Binding var text: String
    @FocusState.Binding var isFocused: Bool
    var accessibilityIdentifier: String

    /// Three lines of `22`, so the field is as tall empty as it is with three lines in it.
    private static let minTextHeight: CGFloat = 66

    var body: some View {
        PocketIonPageSection(lang.t("Instructions", "执行指令")) {
            PocketIonGroupedCard(isHighlighted: isFocused) {
                TextField(
                    lang.t("What should the agent do on each run?", "希望 Agent 在每次运行时做什么？"),
                    text: $text,
                    prompt: Text(lang.t("What should the agent do on each run?", "希望 Agent 在每次运行时做什么？"))
                        .foregroundStyle(AntigravityTheme.inkMuted),
                    axis: .vertical
                )
                .lineLimit(3...8)
                .pocketIonFont(.callout, maxPointSize: PocketIonRowText.title)
                .foregroundStyle(AntigravityTheme.inkReading)
                .tint(AntigravityTheme.accentPeriwinkle)
                .lineSpacing(3)
                .frame(minHeight: Self.minTextHeight, alignment: .topLeading)
                .focused($isFocused)
                .accessibilityIdentifier(accessibilityIdentifier)
                .padding(.horizontal, PocketIonSpacing.s16)
                .padding(.vertical, PocketIonSpacing.s12)
            }
            .contentShape(Rectangle())
            .onTapGesture { isFocused = true }
        }
    }
}

/// `Every day ⌄ at 9:00 AM ⌄ GMT+8` (`每天 ⌄ 于 09:00 ⌄ GMT+8`), and the days of the week when it runs once a week.
struct AutomationScheduleSection: View {
    let lang: AppLanguage
    @Binding var schedule: AutomationSchedule
    /// What the host calls a schedule the form has no words for.
    var customLabel: String = ""
    let repeatIdentifier: String
    let timeIdentifier: String

    /// Monday first. `0` is Sunday.
    private static let weekdays = [1, 2, 3, 4, 5, 6, 0]
    private static let quarterHours = [0, 15, 30, 45]
    private static let minutesPerHour = 60

    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    /// Large text has the time below the days, or the last capsule would leave the card.
    private var line: AnyLayout {
        dynamicTypeSize.isAccessibilitySize
            ? AnyLayout(VStackLayout(alignment: .leading, spacing: PocketIonSpacing.s8))
            : AnyLayout(HStackLayout(spacing: PocketIonSpacing.s8))
    }

    var body: some View {
        PocketIonPageSection(PocketIonWords.schedule(lang)) {
            PocketIonGroupedCard {
                VStack(alignment: .leading, spacing: PocketIonSpacing.s12) {
                    line {
                        repeatMenu

                        if schedule.cadence != nil {
                            HStack(spacing: PocketIonSpacing.s8) {
                                Text(lang.t("at", "于"))
                                    .pocketIonFont(.subhead, maxPointSize: PocketIonRowText.title)
                                    .foregroundStyle(AntigravityTheme.inkSecondary)
                                timeMenu
                            }
                        }

                        Text(schedule.zoneLabel())
                            .pocketIonFont(.footnote, maxPointSize: PocketIonRowText.subtitle)
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                            .lineLimit(1)
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)

                    if schedule.cadence == .weekly {
                        weekdayRow
                    }
                }
                .padding(.horizontal, PocketIonSpacing.s16)
                .padding(.vertical, PocketIonSpacing.s12)
            }
        }
    }

    private func title(of cadence: AutomationCadence) -> String {
        switch cadence {
        case .daily: lang.t("Every day", "每天")
        case .weekdays: lang.t("Weekdays", "工作日")
        case .weekly: lang.t("Every week", "每周")
        case .hourly: lang.t("Every hour", "每小时")
        }
    }

    private var repeatTitle: String {
        if let cadence = schedule.cadence { return title(of: cadence) }
        return customLabel.isEmpty ? lang.t("Custom", "自定义") : customLabel
    }

    private var repeatMenu: some View {
        Menu {
            ForEach(AutomationCadence.allCases) { cadence in
                AutomationMenuChoice(title: title(of: cadence), isSelected: schedule.cadence == cadence) {
                    schedule.cadence = cadence
                }
            }
        } label: {
            AutomationPickPill(title: repeatTitle)
        }
        .accessibilityIdentifier(repeatIdentifier)
    }

    /// Every half hour, or the quarters for an hourly run, and whatever time the automation already has.
    private var timeMenu: some View {
        Menu {
            if schedule.cadence == .hourly {
                ForEach(Set(Self.quarterHours + [schedule.minute]).sorted(), id: \.self) { minute in
                    AutomationMenuChoice(title: AutomationSchedule.minuteLabel(minute), isSelected: schedule.minute == minute) {
                        schedule.minute = minute
                    }
                }
            } else {
                let current = schedule.hour * Self.minutesPerHour + schedule.minute
                let halfHours = Array(stride(from: 0, to: 24 * Self.minutesPerHour, by: 30))
                ForEach(Set(halfHours + [current]).sorted(), id: \.self) { start in
                    let hour = start / Self.minutesPerHour
                    let minute = start % Self.minutesPerHour
                    AutomationMenuChoice(
                        title: AutomationClock.page.time(hour: hour, minute: minute, lang),
                        isSelected: start == current
                    ) {
                        schedule.hour = hour
                        schedule.minute = minute
                    }
                }
            }
        } label: {
            AutomationPickPill(title: schedule.timeLabel(for: lang))
        }
        .accessibilityIdentifier(timeIdentifier)
    }

    private var weekdayRow: some View {
        HStack(spacing: PocketIonSpacing.s6) {
            ForEach(Self.weekdays, id: \.self) { day in
                let isActive = schedule.weekday == day
                Button {
                    if !isActive { AntigravityHaptics.changed() }
                    schedule.weekday = day
                } label: {
                    Text(AutomationScheduleCodec.weekdayName(day, lang))
                        .pocketIonFont(.caption1Bold, maxPointSize: 14)
                        .foregroundStyle(isActive ? AntigravityTheme.pillActiveForeground : AntigravityTheme.inkSecondary)
                        .frame(maxWidth: .infinity, minHeight: 30)
                        .background(
                            Capsule()
                                .fill(isActive ? AntigravityTheme.pillActiveBackground : AntigravityTheme.surfaceWell)
                        )
                }
                .buttonStyle(.plain)
                .accessibilityAddTraits(isActive ? [.isSelected] : [])
            }
        }
    }
}

/// One line of a value menu, with a check mark on the current value.
struct AutomationMenuChoice: View {
    let title: String
    let isSelected: Bool
    let action: () -> Void

    var body: some View {
        Button {
            if !isSelected { AntigravityHaptics.changed() }
            action()
        } label: {
            if isSelected {
                Label(title, systemImage: "checkmark")
            } else {
                Text(title)
            }
        }
    }
}

/// A 36 high capsule with a small arrow: a value that opens a menu. It grows with the text.
struct AutomationPickPill: View {
    let title: String

    var body: some View {
        HStack(spacing: PocketIonSpacing.s6) {
            Text(title)
                .pocketIonFont(.subheadSemibold, maxPointSize: PocketIonRowText.title)
                .foregroundStyle(AntigravityTheme.inkReading)
                .lineLimit(1)
            Image(systemName: "chevron.down")
                .font(.system(size: PocketIonMetrics.IconSize.inline - 2, weight: .semibold))
                .foregroundStyle(AntigravityTheme.inkSecondary)
                .accessibilityHidden(true)
        }
        .padding(.leading, PocketIonSpacing.s14)
        .padding(.trailing, PocketIonSpacing.s12)
        .frame(minHeight: PocketIonMetrics.Button.compactHeight)
        .pocketIonGlassNestedSurface(.sheetNestedControl, in: Capsule())
        .contentShape(Capsule())
    }
}

/// Name is optional: left empty, the first line of the instructions names the automation.
struct AutomationNameRow: View {
    let lang: AppLanguage
    @Binding var text: String
    var accessibilityIdentifier: String

    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    /// Large text has the name below its title, as the values of the rows above have it.
    private var line: AnyLayout {
        dynamicTypeSize.isAccessibilitySize
            ? AnyLayout(VStackLayout(alignment: .leading, spacing: PocketIonSpacing.s2))
            : AnyLayout(HStackLayout(spacing: PocketIonSpacing.s12))
    }

    var body: some View {
        HStack(spacing: PocketIonSpacing.s12) {
            AntigravityIconBadge(systemName: "pencil", slot: .neutral)
            line {
                Text(lang.t("Name", "名称"))
                    .pocketIonFont(.calloutSemibold, maxPointSize: PocketIonRowText.title)
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .lineLimit(1)
                    .layoutPriority(1)
                TextField(
                    lang.t("Optional", "选填"),
                    text: $text,
                    prompt: Text(lang.t("Optional", "选填")).foregroundStyle(AntigravityTheme.inkMuted)
                )
                    .pocketIonFont(.subhead, maxPointSize: PocketIonRowText.title)
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .tint(AntigravityTheme.accentPeriwinkle)
                    .multilineTextAlignment(dynamicTypeSize.isAccessibilitySize ? .leading : .trailing)
                    .submitLabel(.done)
                    .lineLimit(1)
                    .frame(maxWidth: .infinity)
                    .accessibilityLabel(lang.t("Name", "名称"))
                    .accessibilityIdentifier(accessibilityIdentifier)
            }
        }
        .pocketIonSheetRow(lines: 1)
    }
}

/// Shows what went wrong when an automation could not be saved, with a button to sign in when that is what it needs.
struct AutomationSaveErrorBanner: View {
    let message: String
    let lang: AppLanguage
    var onSignIn: (() -> Void)? = nil

    var body: some View {
        PocketIonStatusBanner(
            title: message,
            tone: .error,
            language: lang,
            accessibilityIdentifier: "banner-automation-save-error",
            actionTitle: onSignIn == nil ? nil : lang.t("Sign in", "重新登录"),
            actionIdentifier: "btn-automation-save-error-sign-in",
            onAction: onSignIn
        )
        .transition(.opacity.animation(PocketIonRise.animation))
    }
}

enum AutomationFormText {
    /// The name that is saved: what was typed, or the start of the first line of the instructions.
    static func effectiveName(typed: String, instructions: String) -> String {
        let name = typed.trimmingCharacters(in: .whitespacesAndNewlines)
        if !name.isEmpty && name.caseInsensitiveCompare("Untitled") != .orderedSame {
            return name
        }
        let trimmed = instructions.trimmingCharacters(in: .whitespacesAndNewlines)
        let firstLine = trimmed.split(separator: "\n").first.map(String.init) ?? trimmed
        return String(firstLine.prefix(48))
    }

    /// The one note of the form. `host` is `nil` for an automation that runs in the cloud.
    static func runNote(host: String?, lang: AppLanguage) -> String {
        let approvals = AutomationRunStatus.deniedApprovalNote(for: lang)
        guard let host else {
            return lang.t("Runs in the cloud, each time in a new conversation. ", "在云端运行，每次都会开启新对话。") + approvals
        }
        return PocketIonComputerWords.fill(
            lang.t(
                "Runs on {name} with your files and tools, each time in a new conversation. ",
                "在 {name} 上使用你的文件与工具运行，每次都会开启新对话。"
            ),
            host,
            lang
        ) + approvals
    }

    /// Saving always writes a schedule, so an automation that is started by events can't be saved from here.
    static func eventNote(lang: AppLanguage) -> String {
        lang.t(
            "Started by events, not by a schedule. Change it on the computer it runs on.",
            "由事件触发，不按时间运行。请在它所在的电脑上修改。"
        )
    }
}
