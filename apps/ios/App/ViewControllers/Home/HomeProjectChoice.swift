import AntigravityData

/// Which projects a conversation can start in and which one is chosen. Home, its chip and the Project sheet ask here.
@MainActor
struct HomeProjectChoice {
    let store: AntigravitySessionStore

    private var host: AgentsHostFilterScope { store.selectedHostScope }

    var usesLiveData: Bool {
        !store.isVerificationMode || store.hasPairedBackend || store.isLiveBackendConnected
    }

    /// The projects of the chosen computer.
    var projects: [ProjectWorkspace] {
        let scoped = store.projects.filter { !$0.isNoProject && store.projectMatchesHostScope($0) }
        guard scoped.isEmpty, !usesLiveData else { return scoped }
        let madeUp = Self.madeUp.filter { store.projectMatchesHostScope($0) }
        return madeUp.isEmpty ? Self.madeUp : madeUp
    }

    /// Someone tapped "No project". Without a project for another reason it is `showsNoProject`.
    var isNoProjectPicked: Bool {
        AntigravityCloudDetector.isExplicitNoProjectSelection(store.selectedProjectId)
    }

    var selected: ProjectWorkspace? {
        guard !isNoProjectPicked else { return nil }
        let projects = projects
        let current = store.selectedProjectId.trimmingCharacters(in: .whitespacesAndNewlines)
        if !current.isEmpty,
           let match = projects.first(where: { $0.id == current }) ?? projects.first(where: { $0.name == current }) {
            return match
        }
        if usesLiveData { return store.defaultProject(in: projects) }
        if host == .antigravityCloud { return projects.first { $0.runtime == .cloud } }
        return projects.first { $0.runtime != .cloud } ?? projects.first
    }

    /// "No project" is what the next conversation starts with.
    var showsNoProject: Bool {
        isNoProjectPicked || (selected == nil && usesLiveData && !isStillLoading)
    }

    var isCloud: Bool {
        if let selected { return selected.runtime == .cloud }
        return host == .antigravityCloud || (host == .allHosts && store.isCloudOnlyConnected)
    }

    /// Nothing is chosen because the projects aren't here yet.
    var isStillLoading: Bool {
        guard selected == nil, !isNoProjectPicked, usesLiveData else { return false }
        if store.isSwitchingHost { return true }
        let isCloudScope = host == .antigravityCloud || (host == .allHosts && store.isCloudOnlyConnected)
        if isCloudScope && store.hasCompletedCloudSync { return false }
        return store.isRefreshingSelectedHost
    }

    func hostName(_ language: AppLanguage) -> String {
        switch host {
        case .antigravityCloud:
            return PocketIonWords.cloud(language)
        case .localHost(let id, let name):
            return store.resolvedHostName(forInstanceUuid: id, fallback: name)
        case .allHosts:
            guard store.hasPairedBackend else {
                return store.isVerificationMode ? store.activeHost.hostname : language.t("Computer", "电脑")
            }
            if store.isCloudOnlyConnected { return PocketIonWords.cloud(language) }
            return store.pairedLocalHosts.count > 1 ? PocketIonWords.allComputers(language) : store.activeHost.hostname
        }
    }

    /// For pictures and tests that have no computer.
    private static let madeUp = [
        ProjectWorkspace(
            id: "ledger-svc",
            name: "ledger-svc",
            pathDisplay: "~/code/ledger-svc",
            workspaceUri: "file:///Users/alex/code/ledger-svc",
            runtime: .macBookPro,
            hostName: "MacBook Pro",
            activeBranch: "main"
        ),
        ProjectWorkspace(
            id: "web-console",
            name: "acme/web-console",
            pathDisplay: "Cloud · acme/web-console",
            workspaceUri: "cloud://acme/web-console",
            runtime: .cloud,
            hostName: "Antigravity Cloud",
            activeBranch: "main"
        ),
    ]
}
