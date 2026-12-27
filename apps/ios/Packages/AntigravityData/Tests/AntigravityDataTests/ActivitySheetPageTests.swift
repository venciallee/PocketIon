import Testing
@testable import AntigravityData

@Suite("The sheet of tasks and agents")
struct ActivitySheetPageTests {
    private let tasks = ConversationActivitySnapshot.build(steps: [
        CascadeStep(
            cascadeId: "c", stepIndex: 1, type: .runCommand, status: .inProgress,
            runCommand: RunCommandPayload(commandId: "tests", commandLine: "swift test", cwd: "/tmp/demo")
        ),
    ])
    private let swarm = SwarmBoardPayload(
        swarmId: "s", title: "Ledger", members: [SwarmMemberItem(name: "reviewer", role: "Reviewer", status: .inProgress)]
    )

    private func page(
        _ activity: ConversationActivitySnapshot,
        selected: ConversationActivityTab = .tasks,
        initial: ConversationActivityTab? = nil
    ) -> ActivitySheetPage {
        ActivitySheetPage(activity: activity, selectedTab: selected, initialTab: initial)
    }

    @Test("With tasks and agents the tab decides")
    func both() {
        let both = ConversationActivitySnapshot(tasks: tasks.tasks, swarmBoard: swarm)
        #expect(page(both, selected: .tasks).tab == .tasks)
        #expect(!page(both, selected: .tasks).isAboutSwarm)
        #expect(page(both, selected: .swarm).isAboutSwarm)
        #expect(page(both, selected: .tasks, initial: .swarm).tab == .tasks)
    }

    @Test("With one of them there is nothing to choose")
    func one() {
        #expect(page(tasks, selected: .swarm).tab == .tasks)
        #expect(page(ConversationActivitySnapshot(swarmBoard: swarm), selected: .tasks).tab == .swarm)
    }

    @Test("Without anything it is about what it was opened for")
    func none() {
        #expect(page(.empty).tab == .tasks)
        #expect(!page(.empty).isAboutSwarm)
        #expect(page(.empty, initial: .swarm).tab == .swarm)
        #expect(page(tasks, initial: .swarm).tab == .tasks)
        #expect(page(tasks, initial: .swarm).isAboutSwarm)
    }

    @Test("With nothing to show the computer is asked at once, so a quick answer meets no grey rows")
    func asksAtOnce() {
        #expect(page(.empty).timeBeforeAsking == .zero)
        #expect(page(.empty, initial: .swarm).timeBeforeAsking == .zero)
    }

    @Test("Rows that are there don't change while the sheet comes up")
    func asksAfterItCameUp() {
        let settled = Duration.seconds(PocketIonSpec.Wait.settle)
        #expect(page(tasks).timeBeforeAsking == settled)
        #expect(page(tasks, initial: .swarm).timeBeforeAsking == settled)
        #expect(page(ConversationActivitySnapshot(swarmBoard: swarm), initial: .swarm).timeBeforeAsking == settled)
    }
}
