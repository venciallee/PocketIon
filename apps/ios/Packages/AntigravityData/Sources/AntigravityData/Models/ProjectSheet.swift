import Foundation

/// What the Project sheet shows (`v2-ios-sheet-project`, `v2-and-sheet-project`). Kotlin has the same rules in
/// `ProjectSheet.kt`.
public struct ProjectSheet: Sendable, Equatable {
    public struct Row: Sendable, Equatable, Identifiable {
        public let project: ProjectWorkspace
        /// The second line, only where two projects have the same name.
        public let path: String?

        public var id: String { project.id }

        public init(project: ProjectWorkspace, path: String?) {
            self.project = project
            self.path = path
        }
    }

    /// "No project" in its own box. Not while something is typed.
    public let showsNoProject: Bool
    public let local: [Row]
    public let cloud: [Row]
    /// For "Search 9 projects", without "No project".
    public let total: Int

    public var hasMatches: Bool { !local.isEmpty || !cloud.isEmpty }

    /// Rows keep the order of `projects`, also while a query narrows them.
    public static func of(_ projects: [ProjectWorkspace], query: String) -> ProjectSheet {
        let all = projects.filter { !$0.isNoProject }
        let paths = pathsOfTwins(in: all)
        let tokens = ConversationSearchMatcher.tokenize(query)
        let normalized = tokens.joined(separator: " ")
        let rows = all
            .filter {
                ConversationSearchMatcher.scoreProjectTokens(name: $0.name, normalizedQuery: normalized, tokens: tokens) != nil
            }
            .map { Row(project: $0, path: paths[$0.id]) }
        return ProjectSheet(
            showsNoProject: tokens.isEmpty,
            local: rows.filter { $0.project.runtime != .cloud },
            cloud: rows.filter { $0.project.runtime == .cloud },
            total: all.count
        )
    }

    /// The projects of a sheet that is open. What syncs in goes to the end of its section, so that the rows above it stay
    /// under the finger, and none leaves. Android's sheet grows upwards and keeps its rows fixed instead.
    public static func adding(_ projects: [ProjectWorkspace], to shown: [ProjectWorkspace]) -> [ProjectWorkspace] {
        let known = Set(shown.map(\.id))
        return shown + projects.filter { !known.contains($0.id) }
    }

    private static func pathsOfTwins(in projects: [ProjectWorkspace]) -> [String: String] {
        let twins = Dictionary(grouping: projects, by: nameKey).values.filter { $0.count > 1 }
        return twins.reduce(into: [:]) { paths, same in
            let shown = same.map(path)
            for (project, own) in zip(same, shown) {
                // The same folder on two computers: the path alone doesn't tell them apart.
                let computer = DeviceGroupingHelper.cleanDeviceLabel(project.hostName, fallback: "")
                let needsComputer = shown.filter { $0 == own }.count > 1 && !computer.isEmpty
                paths[project.id] = needsComputer ? "\(computer) · \(own)" : own
            }
        }
    }

    private static func nameKey(_ project: ProjectWorkspace) -> String {
        project.name.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
    }

    private static func path(_ project: ProjectWorkspace) -> String {
        let display = project.pathDisplay.trimmingCharacters(in: .whitespacesAndNewlines)
        let raw = display.isEmpty ? project.workspaceUri.trimmingCharacters(in: .whitespacesAndNewlines) : display
        let path = homeRelativePath(raw)
        return String(path.reversed().drop { $0 == "/" }.reversed())
    }
}
