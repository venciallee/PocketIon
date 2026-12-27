import AntigravityData
import SwiftUI

/// Which project the next conversation starts in (`v2-ios-sheet-project`). The list is on the phone, so it never waits
/// and works offline. New project and its folder open inside this sheet.
struct HomeProjectPickerSheet: View {
    private enum Page: Hashable {
        case newProject
        case folder(RemoteFolderRequest)
    }

    @Bindable var store: AntigravitySessionStore
    let onDismiss: () -> Void

    @State private var path: [Page] = []
    @State private var query = ""
    @State private var pickedFolder: String?
    /// The rows stay where they are while the sheet is open: an update from the computer must not move one from under a
    /// finger. What syncs in comes after them.
    @State private var kept: [ProjectWorkspace] = []

    private var lang: AppLanguage { store.appearancePreferences.language }

    var body: some View {
        PocketIonSheetStack(path: $path) {
            projectPage
        } destination: { page in
            switch page {
            case .newProject:
                NewProjectPage(
                    store: store,
                    wayOut: .back,
                    pickedFolder: $pickedFolder,
                    onChooseFolder: { path.append(.folder($0)) },
                    onDismiss: onDismiss
                )
            case .folder(let request):
                RemoteFolderPickerPage(store: store, request: request) { folder in
                    pickedFolder = folder
                    path.removeLast()
                }
            }
        }
        .onChange(of: HomeProjectChoice(store: store).projects, initial: true) { _, projects in
            kept = ProjectSheet.adding(projects, to: kept)
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("home-project-sheet")
    }

    private var projectPage: some View {
        let choice = HomeProjectChoice(store: store)
        // The first frame already has its rows.
        let sheet = ProjectSheet.of(kept.isEmpty ? choice.projects : kept, query: query)

        return PocketIonModalSheet(
            .list,
            header: .search(
                sheet.total == 0
                    ? PocketIonWords.searchProjectNames(lang)
                    : PocketIonWords.searchProjects(sheet.total, lang),
                text: $query
            ),
            state: state(of: sheet),
            identifiers: .init(
                close: "btn-close-project-picker",
                searchField: "project-search-field",
                searchClear: "project-search-clear",
                emptyAction: "btn-clear-search"
            ),
            onClose: onDismiss
        ) {
            if sheet.showsNoProject {
                PocketIonSheetSection {
                    HomeProjectRow(title: PocketIonWords.noProject(lang), isChosen: choice.showsNoProject) {
                        select(
                            AntigravityCloudDetector.noProjectDisplayName, workspaceUri: "", isNew: !choice.showsNoProject
                        )
                    }
                    .accessibilityIdentifier("home-project-option-no-project")
                }
            }
            section(PocketIonWords.local(lang), id: "home-project-section-local", rows: sheet.local, choice: choice)
            section(PocketIonWords.cloud(lang), id: "home-project-section-cloud", rows: sheet.cloud, choice: choice)
            if sheet.total == 0 {
                HomeNoRepositoriesRow(store: store, hostName: choice.hostName(lang))
            }
        } pinned: {
            PocketIonSheetPinnedButton(
                PocketIonWords.newProject(lang),
                systemImage: "plus",
                accessibilityIdentifier: "btn-new-project"
            ) {
                path.append(.newProject)
            }
        }
    }

    private func state(of sheet: ProjectSheet) -> PocketIonSheetState {
        guard !sheet.showsNoProject, !sheet.hasMatches else { return .content }
        return .empty(
            title: PocketIonWords.noMatches(query.trimmingCharacters(in: .whitespacesAndNewlines), lang),
            message: "",
            action: PocketIonSheetAction(PocketIonWords.clearSearch(lang)) { query = "" }
        )
    }

    @ViewBuilder
    private func section(
        _ title: String,
        id: String,
        rows: [ProjectSheet.Row],
        choice: HomeProjectChoice
    ) -> some View {
        if !rows.isEmpty {
            let chosen = choice.selected?.id
            PocketIonSheetSection(title) {
                ForEach(rows) { row in
                    HomeProjectRow(title: row.project.name, path: row.path, isChosen: row.id == chosen) {
                        select(row.id, workspaceUri: row.project.workspaceUri, isNew: row.id != chosen)
                    }
                    .pocketIonSheetRowFades()
                    .accessibilityIdentifier("home-project-option-\(row.id)")
                }
            }
            .accessibilityElement(children: .contain)
            .accessibilityIdentifier(id)
        }
    }

    private func select(_ project: String, workspaceUri: String, isNew: Bool) {
        if isNew { AntigravityHaptics.selection() }
        store.selectHomeProject(project, workspaceUri: workspaceUri)
        onDismiss()
    }
}

private struct HomeProjectRow: View {
    let title: String
    var path: String?
    let isChosen: Bool
    let onSelect: () -> Void

    var body: some View {
        Button(action: onSelect) {
            PocketIonListRow(
                title: title, titleLines: 2, titleWeight: .regular, subtitle: path, isSelected: isChosen
            )
        }
        .buttonStyle(.pocketIonRow)
    }
}

/// A computer without repositories, or one whose repositories are on their way.
private struct HomeNoRepositoriesRow: View {
    @Bindable var store: AntigravitySessionStore
    let hostName: String

    private var lang: AppLanguage { store.appearancePreferences.language }

    private var isSyncing: Bool { store.isSwitchingHost || store.isRefreshingSelectedHost }

    var body: some View {
        PocketIonSheetSection {
            HStack(spacing: PocketIonSpec.Distance.iconGap) {
                Text(
                    isSyncing
                        ? lang.t("Syncing repositories…", "正在同步仓库…")
                        : PocketIonComputerWords.fill(
                            PocketIonWords.noRepositoriesOn(PocketIonComputerWords.place, lang), hostName, lang
                        )
                )
                .pocketIonFont(.footnote)
                .foregroundStyle(AntigravityTheme.inkSecondary)
                .frame(maxWidth: .infinity, alignment: .leading)

                if !isSyncing {
                    PocketIonSheetRowButton(
                        lang.t("Sync repositories", "同步仓库"), accessibilityIdentifier: "btn-sync-repositories"
                    ) {
                        Task {
                            _ = await store.refreshConversationsForHostScope(
                                store.selectedHostScope, forceFullSync: true, isUserInitiated: true
                            )
                        }
                    }
                }
            }
            .pocketIonSheetRow(lines: 1, hasIcon: false)
        }
        .accessibilityIdentifier("home-project-no-repositories")
    }
}
