import Foundation

/// How the Automations page words its rows and when it offers filters.
///
/// Parity-aligned with `shared/core-model/.../AutomationListPresentation.kt`.
public enum AutomationListPresentation {
    private static let separator = " · "

    /// Filters repeat the section titles, so they only show up once there are two kinds to tell apart.
    public static func showsFilters(scheduledCount: Int, alwaysOnCount: Int, pausedCount: Int) -> Bool {
        [scheduledCount, alwaysOnCount, pausedCount].filter { $0 > 0 }.count >= 2
    }

    /// `Daily at 02:00 · ledger-svc · Flash`: the time comes first, and a run without a project doesn't name the
    /// computer, which the section title already says. Hosts send `project · time · model`; a summary that doesn't
    /// start with the project (a plain description) is returned as it came.
    /// `schedule` takes the place of the time in it, when the app knows the time itself.
    public static func rowSubtitle(scheduleSummary: String, projectSlug: String, schedule: String? = nil) -> String {
        let summary = scheduleSummary.trimmingCharacters(in: .whitespacesAndNewlines)
        let parts = summary.components(separatedBy: separator)
            .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
            .filter { !$0.isEmpty }
        guard parts.count >= 2 else { return schedule ?? summary }
        let rest = Array(parts.dropFirst(2))
        if namesNoProject(parts[0]) {
            return ([schedule ?? parts[1]] + rest).joined(separator: separator)
        }
        guard namesProject(parts[0], projectSlug: projectSlug) else { return summary }
        let project = AntigravityCloudDetector.stripProjectScopePrefix(parts[0])
        return ([schedule ?? parts[1], project] + rest).joined(separator: separator)
    }

    /// True for the labels that stand for "no project": the computer itself, or a conversation outside of projects.
    public static func namesNoProject(_ label: String) -> Bool {
        label.trimmingCharacters(in: .whitespacesAndNewlines).lowercased() == "this computer"
            || AntigravityCloudDetector.isNoProjectSlug(label)
    }

    private static func namesProject(_ label: String, projectSlug: String) -> Bool {
        AntigravityCloudDetector.stripProjectScopePrefix(label)
            .caseInsensitiveCompare(AntigravityCloudDetector.stripProjectScopePrefix(projectSlug)) == .orderedSame
    }
}
