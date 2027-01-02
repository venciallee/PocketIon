import AntigravityData
import SwiftUI

// Search, Branch, Project and Model over Home, with the made-up data of their boards, for pictures and UI tests.

extension ShowcaseSceneCase {
    @MainActor
    func setUpPickSheets(in store: AntigravitySessionStore) {
        guard rawValue.hasPrefix("UE21_") else { return }
        store.projects = PickSheetShowcaseData.projects
        store.selectedProjectId = PickSheetShowcaseData.project.id
        store.selectedWorkspaceUri = PickSheetShowcaseData.project.workspaceUri
        store.composerDraftText = ""
        store.composerAttachments = []
        store.availableModels = PickSheetShowcaseData.models
        store.selectedModelConfig = PickSheetShowcaseData.models[1]
        store.seedRepoBranchesForFixture(PickSheetShowcaseData.branches)
        if self == .pickHome || self == .pickSearchNothing { store.summaries = [] }
    }

    fileprivate var branchShowcase: HomeBranchPickerSheet.Showcase {
        switch self {
        case .pickBranchLoading: .loading
        case .pickBranchFailed: .failed
        case .pickBranchOffline: .offline
        default: .loaded
        }
    }
}

struct PickSheetShowcaseScene: View {
    let store: AntigravitySessionStore
    let showcaseCase: ShowcaseSceneCase

    @State private var isPresented = false

    var body: some View {
        AgentsHomeViewController(store: store)
            .sheet(isPresented: $isPresented) { sheet }
            .task { isPresented = showcaseCase != .pickHome }
            #if DEBUG
            .background { SheetPresentationCount() }
            #endif
    }

    @ViewBuilder
    private var sheet: some View {
        switch showcaseCase {
        case .pickSearchNoMatches, .pickSearchNothing:
            GlobalSearchSheet(
                store: store,
                showcaseQuery: showcaseCase == .pickSearchNoMatches ? "payroll" : "",
                onSelectConversation: { _ in close() },
                onSelectProject: { _ in close() },
                onDismiss: close
            )
        case .pickProject:
            HomeProjectPickerSheet(store: store, onDismiss: close)
        case .pickModel:
            ModelAndModeSheetView(store: store, onDismiss: close)
        case .pickModelLocked:
            ModelAndModeSheetView(
                store: store, initialLockedModelId: PickSheetShowcaseData.lockedModelId, onDismiss: close
            )
        default:
            HomeBranchPickerSheet(
                store: store,
                project: PickSheetShowcaseData.project,
                initialSelectedBranch: PickSheetShowcaseData.project.defaultBranchName,
                initialCreateNewWorktree: false,
                showcase: showcaseCase.branchShowcase,
                onSelect: { branch, createsWorktree in
                    store.setHomeBranchSelection(
                        projectId: PickSheetShowcaseData.project.id, branchName: branch, createNewWorktree: createsWorktree
                    )
                    close()
                },
                onDismiss: close
            )
        }
    }

    private func close() {
        isPresented = false
    }
}

@MainActor
private enum PickSheetShowcaseData {
    static let project = local("ledger-svc") // Only `--ui-showcase` gets here. no-prod-mock-leak: allow

    /// Nine on this computer, two of them with one name, and one in the cloud.
    static let projects = [
        project,
        local("web-console"),
        local("payments-gateway"),
        local("payments-gateway", in: "archive"),
        local("design-tokens"),
        local("release-notes"),
        local("status-page"),
        ProjectWorkspace(
            id: "docs-site",
            name: "docs-site",
            pathDisplay: "Cloud · acme/docs-site",
            workspaceUri: "cloud://acme/docs-site",
            runtime: .cloud,
            hostName: "Cloud"
        ),
        local("load-tests"),
    ]

    private static func local(_ name: String, in folder: String = "code") -> ProjectWorkspace {
        ProjectWorkspace(
            id: folder == "code" ? name : "\(folder)-\(name)",
            name: name,
            pathDisplay: "~/\(folder)/\(name)",
            workspaceUri: "file:///Users/alex/\(folder)/\(name)",
            hostName: "MacBook Pro"
        )
    }

    /// 214 of them: those of the board, one with a name of 60 letters, and enough others for five pages.
    static var branches: RepoBranchesSnapshot {
        let named = [
            RepoBranchInfo(name: "main", isCurrentBranch: true),
            RepoBranchInfo(name: "feat/tenant-quota-limits", lastCommitAgeLabel: "12m"),
            RepoBranchInfo(name: "fix/redis-timeout-retry", lastCommitAgeLabel: "2h"),
            RepoBranchInfo(
                name: "feat/rate-limiter-per-tenant",
                worktreePath: "/Users/alex/code/ledger-svc-wt",
                lastCommitAgeLabel: "5h"
            ),
            RepoBranchInfo(
                name: "feat/transfers-idempotency-key-for-partial-refunds-in-ledger", lastCommitAgeLabel: "1d"
            ),
            RepoBranchInfo(name: "docs/api-error-codes", lastCommitAgeLabel: "3d"),
            RepoBranchInfo(name: "ci/release-e2e-gate", lastCommitAgeLabel: "4d"),
            RepoBranchInfo(name: "refactor/ledger-store-interface", lastCommitAgeLabel: "6d"),
            RepoBranchInfo(name: "fix/flaky-retry-clock", lastCommitAgeLabel: "8d"),
            RepoBranchInfo(name: "feat/webhook-signatures", lastCommitAgeLabel: "2w"),
        ]
        let others = (named.count + 1...214).map { number in
            RepoBranchInfo(name: "chore/cleanup-\(number)", lastCommitAgeLabel: "\(number * 2)d")
        }
        return RepoBranchesSnapshot(
            repoUri: project.workspaceUri,
            repoName: project.name,
            branches: named + others,
            fetchedAt: AntigravitySessionStore.madeUpNow
        )
    }

    static let lockedModelId = "marble-5-max"

    static let models = [
        CascadeModelConfig(
            modelId: "orchestrator-pro",
            displayName: "Orchestrator (Pro)",
            subtitle: "",
            hasThinkingBadge: true,
            isModelAlias: true,
            isOrchestrator: true,
            plannerModelName: "Pro",
            executorModelName: "Lite"
        ),
        model("quill-4-pro", "Quill 4 Pro", levels: [.low, .medium, .high, .extra], isNew: true),
        model("quill-4-flash", "Quill 4 Flash", levels: [.low, .medium, .high]),
        model("quill-4-lite", "Quill 4 Lite"),
        model("marble-5-large", "Marble 5 Large", levels: [.low, .medium, .high]),
        model("marble-5-mid", "Marble 5 Mid"),
        model("quill-3-pro", "Quill 3 Pro"),
        model("quill-3-flash", "Quill 3 Flash"),
        CascadeModelConfig(
            modelId: lockedModelId, displayName: "Marble 5 Max", subtitle: "", hasThinkingBadge: true, isDisabled: true
        ),
    ]

    private static func model(
        _ id: String,
        _ name: String,
        levels: [ThinkingEffortLevel] = [],
        isNew: Bool = false
    ) -> CascadeModelConfig {
        CascadeModelConfig(
            modelId: id,
            displayName: name,
            subtitle: "",
            hasThinkingBadge: !levels.isEmpty,
            effort: levels.last ?? .medium,
            supportedEfforts: levels,
            isNewBadge: isNew
        )
    }
}
