import SwiftUI
import AntigravityData

/// What the Home project menu shows. A change to any of these values replaces an open menu.
struct HomeProjectMenuSnapshot: Equatable {
    struct Row: Equatable, Identifiable {
        let id: String
        let workspaceUri: String
        let title: String
        let isSelected: Bool
    }

    let localProjects: [Row]
    let cloudProjects: [Row]
    let isNoProjectSelected: Bool
    /// Replaces the project rows when a live host has no repositories.
    let emptyMessage: String?
    let language: AppLanguage
}

/// Rows of the Home project menu, compared by `snapshot`. Use with `.equatable()`.
///
/// Home re-evaluates on every host update and hands its children new closures each time. Building the
/// rows inline replaced the open `UIMenu` on each update, and a tap that landed during a replacement
/// was dropped. See `ChatOverflowMenuContent` for the same fix in chat.
struct HomeProjectMenuContent: View, Equatable {
    let snapshot: HomeProjectMenuSnapshot
    let onSelect: (_ projectId: String, _ workspaceUri: String) -> Void
    let onSync: () -> Void
    let onNewProject: () -> Void

    nonisolated static func == (lhs: Self, rhs: Self) -> Bool {
        lhs.snapshot == rhs.snapshot
    }

    var body: some View {
        let lang = snapshot.language
        Button {
            onSelect(AntigravityCloudDetector.noProjectDisplayName, "")
        } label: {
            Label(
                lang.t("No Project", "无项目"),
                systemImage: snapshot.isNoProjectSelected ? "checkmark" : "folder.badge.minus"
            )
        }
        .accessibilityIdentifier("home-project-option-no-project")

        Divider()

        if let emptyMessage = snapshot.emptyMessage {
            Button {} label: {
                Text(emptyMessage)
            }
            .disabled(true)

            Button(action: onSync) {
                Label(lang.t("Sync Repositories", "同步仓库"), systemImage: "arrow.clockwise")
            }
        } else {
            if !snapshot.localProjects.isEmpty {
                Section(lang.t("Local", "本地")) {
                    projectButtons(snapshot.localProjects, icon: "folder")
                }
            }
            if !snapshot.cloudProjects.isEmpty {
                Section(lang.t("Cloud", "云端")) {
                    projectButtons(snapshot.cloudProjects, icon: "cloud")
                }
            }
        }

        Divider()

        Button(action: onNewProject) {
            Label(lang.t("New Project...", "新建项目..."), systemImage: "folder.badge.plus")
        }
    }

    private func projectButtons(_ rows: [HomeProjectMenuSnapshot.Row], icon: String) -> some View {
        ForEach(rows) { row in
            Button {
                onSelect(row.id, row.workspaceUri)
            } label: {
                Label(row.title, systemImage: row.isSelected ? "checkmark" : icon)
            }
        }
    }
}
