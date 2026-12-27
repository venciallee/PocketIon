import Foundation
import Observation
import Testing
@testable import AntigravityData

@Suite("The button for tasks in the chat's top bar")
@MainActor
struct ChatActivityButtonTests {
    private let store = AntigravitySessionStore(
        activeHost: RemoteHostInstance(
            instanceId: "host-activity",
            hostname: "Demo Mac",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/host-activity")!,
            isOnline: true
        ),
        createInitialRPCClient: false
    )

    @Test("It counts the tasks of the open conversation, and only of that one")
    func countsTheOpenConversation() async {
        store.stepsByCascadeId["cas-a"] = [command(0, in: "cas-a"), command(1, in: "cas-a"), answer("Done", 2, in: "cas-a")]
        store.stepsByCascadeId["cas-b"] = [answer("Hello", 0, in: "cas-b")]
        store.activeCascadeId = "cas-a"
        await settle()
        #expect(store.chatActivityButton?.count == 2)
        #expect(store.chatActivityButton?.isSwarmOnly == false)

        store.activeCascadeId = "cas-b"
        // At once, not only when the other conversation has been gone through.
        #expect(store.chatActivityButton == nil)
        await settle()
        #expect(store.chatActivityButton == nil)
    }

    @Test("A new task counts, and a background task that only the overview knows")
    func followsTheConversation() async {
        store.activeCascadeId = "cas-a"
        store.stepsByCascadeId["cas-a"] = [command(0, in: "cas-a")]
        await settle()
        #expect(store.chatActivityButton?.count == 1)

        store.stepsByCascadeId["cas-a"]?.append(command(1, in: "cas-a"))
        await settle()
        #expect(store.chatActivityButton?.count == 2)

        store.conversationOverview.backgroundTasks = [
            BackgroundTaskItem(id: "watch", title: "Watch files", commandSummary: "npm run watch", canCancel: false)
        ]
        await settle()
        #expect(store.chatActivityButton?.count == 3)
    }

    @Test("The bar is not drawn again for every piece of an answer")
    func textAloneChangesNothing() async {
        store.activeCascadeId = "cas-a"
        store.stepsByCascadeId["cas-a"] = [command(0, in: "cas-a"), answer("One", 1, in: "cas-a")]
        await settle()

        let changes = ChangeCount()
        withObservationTracking { _ = store.chatActivityButton } onChange: { changes.add() }
        for piece in ["One, two", "One, two, three"] {
            store.stepsByCascadeId["cas-a"]?[1].plannerResponse?.response = piece
            await settle()
        }
        #expect(changes.value == 0)

        store.stepsByCascadeId["cas-a"]?.append(command(2, in: "cas-a"))
        await settle()
        #expect(changes.value == 1)
    }

    private final class ChangeCount: @unchecked Sendable {
        private let lock = NSLock()
        private var count = 0
        var value: Int { lock.withLock { count } }
        func add() { lock.withLock { count += 1 } }
    }

    private func settle() async {
        while let task = store.chatActivityTask { await task.value }
    }

    private func command(_ index: Int, in cascadeId: String) -> CascadeStep {
        CascadeStep(
            cascadeId: cascadeId, stepIndex: index, type: .runCommand, status: .inProgress,
            runCommand: RunCommandPayload(commandId: "cmd-\(index)", commandLine: "make test", cwd: "/demo")
        )
    }

    private func answer(_ text: String, _ index: Int, in cascadeId: String) -> CascadeStep {
        CascadeStep(
            cascadeId: cascadeId, stepIndex: index, type: .plannerResponse, status: .inProgress,
            plannerResponse: PlannerResponsePayload(response: text)
        )
    }
}
