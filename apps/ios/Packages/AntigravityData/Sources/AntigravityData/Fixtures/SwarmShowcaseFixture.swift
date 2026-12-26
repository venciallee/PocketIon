import Foundation

extension AntigravitySessionStore {
    /// Offline, made-up conversation with three agents for the activity sheet: one waits, one has finished, one failed.
    public static func makeSwarmVerificationStore() -> AntigravitySessionStore {
        let store = makeESDDVerificationStore()
        let cid = "swarm-showcase"
        let board = SwarmBoardPayload(
            swarmId: "swarm-showcase",
            title: "Release audit",
            members: [
                SwarmMemberItem(name: "android", role: "Android", status: .waiting, currentTask: "Run the lint check"),
                SwarmMemberItem(name: "docs", role: "Docs", status: .done, currentTask: "Update the changelog"),
                SwarmMemberItem(name: "ios", role: "iOS", status: .error, currentTask: "Build the widget"),
            ]
        )
        let step = CascadeStep(
            cascadeId: cid,
            stepIndex: 0,
            type: .swarmBoard,
            status: .inProgress,
            swarmBoard: board
        )
        store.summaries.insert(
            CascadeSummary(
                cascadeId: cid,
                title: "Release audit",
                projectSlug: "ledger-svc",
                workspaceUri: "file:///Users/dev/code/ledger-svc",
                status: .inProgress,
                stepCount: 1,
                currentStepIndex: 1,
                totalSteps: 1,
                updatedAt: Date(),
                statusSubtitle: "Running",
                isUnread: false,
                originInstanceUuid: store.activeHost.instanceId,
                originHostName: store.activeHost.hostname,
                hasResolvedTitle: true
            ),
            at: 0
        )
        store.stepsByCascadeId[cid] = [step]
        store.confirmedServerStepsByCascadeId[cid] = [step]
        store.activeCascadeId = cid
        store.activeRoute = .cascadeChat(cid)
        store.currentRoute = .chatAndComposer
        return store
    }
}
