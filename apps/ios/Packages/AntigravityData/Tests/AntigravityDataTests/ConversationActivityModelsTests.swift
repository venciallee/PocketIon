import XCTest
@testable import AntigravityData

final class ConversationActivityModelsTests: XCTestCase {
    func testTasksOnlySessionHidesTabSwitcherAndOrdersWaitingRunningFinished() {
        let steps: [CascadeStep] = [
            CascadeStep(
                cascadeId: "cas-1",
                stepIndex: 1,
                type: .runCommand,
                status: .done,
                runCommand: RunCommandPayload(
                    commandId: "cmd-done",
                    commandLine: "curl -sL https://example.com | python3 parse.py",
                    cwd: "/tmp/demo",
                    exitCode: 0,
                    outputPreview: "ok",
                    durationMs: 4_200
                ),
                fallbackSummary: "Fetch product metadata"
            ),
            CascadeStep(
                cascadeId: "cas-1",
                stepIndex: 2,
                type: .runCommand,
                status: .inProgress,
                runCommand: RunCommandPayload(
                    commandId: "cmd-running",
                    commandLine: "swift test --package-path apps/ios/Packages/AntigravityData",
                    cwd: "/Users/dev/project",
                    durationMs: 18_000
                )
            ),
            CascadeStep(
                cascadeId: "cas-1",
                stepIndex: 3,
                type: .subagentInvocation,
                status: .waiting,
                subagent: SubagentPayload(
                    subagentId: "sub-wait",
                    role: "Build Verifier",
                    typeName: "self",
                    modelLabel: "Gemini 4 Flash",
                    status: .waiting,
                    waitingApprovalTitle: "Allow running lintDebug?"
                )
            )
        ]

        let snapshot = ConversationActivitySnapshot.build(steps: steps)
        XCTAssertTrue(snapshot.hasAnyActivity)
        XCTAssertTrue(snapshot.hasTasks)
        XCTAssertFalse(snapshot.hasSwarm)
        XCTAssertFalse(snapshot.showsTabSwitcher)
        XCTAssertEqual(snapshot.defaultTab, .tasks)
        XCTAssertEqual(snapshot.badgeCount, 3)
        XCTAssertEqual(snapshot.activeCount, 2)
        XCTAssertEqual(snapshot.waitingCount, 1)
        XCTAssertEqual(snapshot.tasks.map(\.id), ["sub-sub-wait", "cmd-cmd-running", "cmd-cmd-done"])
        XCTAssertEqual(snapshot.tasks.last?.title, "Fetch product metadata")
        XCTAssertEqual(snapshot.tasks.last?.durationText(for: .english), "4s")
        XCTAssertEqual(snapshot.tasks.first?.canStop, false)
    }

    func testRunningCommandCountsFromItsStart() {
        let start = Date(timeIntervalSince1970: 1_773_135_000)
        func startedAt(_ date: Date, asked: RequestedInteraction? = nil) -> Date? {
            let step = CascadeStep(
                cascadeId: "cas-1", stepIndex: 1, type: .runCommand, status: .inProgress, createdAt: date,
                runCommand: RunCommandPayload(commandId: "c1", commandLine: "swift test", cwd: ".", durationMs: 18_000),
                requestedInteraction: asked
            )
            return ConversationActivitySnapshot.build(steps: [step]).tasks.first?.startedAt
        }
        XCTAssertEqual(startedAt(start), start)
        XCTAssertNil(startedAt(Date(timeIntervalSince1970: 0)))
        // The step is older than the answer to its ask, so it can't say when the command began.
        XCTAssertNil(startedAt(start, asked: RequestedInteraction(kind: .runCommand, rawSummary: "swift test")))
    }

    func testSwarmAndTasksCoexistenceShowsTabSwitcherAndPrioritizesWaitingSwarm() {
        let board = SwarmBoardPayload(
            swarmId: "swarm-1",
            title: "Release Audit",
            members: [
                SwarmMemberItem(name: "ios-dev", role: "iOS UI", status: .inProgress, currentTask: "Update sheet"),
                SwarmMemberItem(name: "android-dev", role: "Android UI", status: .waiting, currentTask: "Verify lint"),
                SwarmMemberItem(name: "qa-bot", role: "QA", status: .done)
            ],
            posts: [
                SwarmBoardPost(id: "p1", authorName: "coordinator", mentions: ["ios-dev", "android-dev"], bodyMarkdown: "@ios-dev @android-dev align on 28pt circles")
            ]
        )
        let steps: [CascadeStep] = [
            CascadeStep(
                cascadeId: "cas-2",
                stepIndex: 1,
                type: .runCommand,
                status: .done,
                runCommand: RunCommandPayload(commandId: "c1", commandLine: "swift test", cwd: ".", exitCode: 0, durationMs: 65_000)
            ),
            CascadeStep(
                cascadeId: "cas-2",
                stepIndex: 2,
                type: .swarmBoard,
                status: .inProgress,
                swarmBoard: board
            )
        ]

        let snapshot = ConversationActivitySnapshot.build(steps: steps)
        XCTAssertTrue(snapshot.hasTasks)
        XCTAssertTrue(snapshot.hasSwarm)
        XCTAssertTrue(snapshot.showsTabSwitcher)
        XCTAssertEqual(snapshot.defaultTab, .swarm)
        XCTAssertEqual(snapshot.waitingSwarmMemberCount, 1)
        XCTAssertEqual(snapshot.tasks.first?.durationText(for: .english), "1m")
        XCTAssertEqual(
            ConversationActivitySnapshot.extractMentions(from: "@ios-dev @android-dev align"),
            ["ios-dev", "android-dev"]
        )
    }

    func testDeduplicatesOverviewTasksAndRespectsStopCapabilities() {
        let steps: [CascadeStep] = [
            CascadeStep(
                cascadeId: "cas-3",
                stepIndex: 1,
                type: .subagentInvocation,
                status: .inProgress,
                subagent: SubagentPayload(subagentId: "sub-1", role: "Researcher", typeName: "research", status: .inProgress)
            )
        ]
        let overview = ConversationOverviewSnapshot(
            subagents: [
                SubagentPayload(subagentId: "sub-1", role: "Researcher", typeName: "research", status: .inProgress)
            ],
            backgroundTasks: [
                BackgroundTaskItem(id: "bg-1", title: "Watch CI", commandSummary: "gh run watch", status: .inProgress, elapsedLabel: "30s", canCancel: true)
            ]
        )

        let gated = ConversationActivitySnapshot.build(
            steps: steps,
            overview: overview,
            supportsStopSubagent: true,
            supportsCancelBackgroundTask: false
        )
        XCTAssertEqual(gated.tasks.count, 2)
        XCTAssertEqual(gated.tasks.first(where: { $0.id == "sub-sub-1" })?.canStop, true)
        XCTAssertEqual(gated.tasks.first(where: { $0.id == "bg-bg-1" })?.canStop, false)
    }

    func testFallbackLiveSwarmBoardOverridesEmptyStepsAndPreservesWorkerConversationId() {
        let liveBoard = SwarmBoardPayload(
            swarmId: "cas-live-swarm",
            title: "Live Lazy Swarm",
            status: .inProgress,
            members: [
                SwarmMemberItem(
                    name: "backend-worker",
                    role: "API Specialist",
                    modelLabel: "Gemini 4 Neon",
                    status: .inProgress,
                    conversationId: "cas-worker-child-1",
                    currentTask: "Syncing cache policy",
                    wakeMode: "working"
                )
            ],
            posts: [
                SwarmBoardPost(
                    id: "seq-1",
                    authorName: "coordinator",
                    mentions: ["backend-worker"],
                    bodyMarkdown: "@backend-worker Please verify LRU eviction.",
                    channel: "general",
                    timestampLabel: "just now"
                )
            ],
            channels: ["general"],
            coordinatorConversationId: "cas-live-swarm"
        )

        let snapshot = ConversationActivitySnapshot.build(
            steps: [],
            fallbackSwarmBoard: liveBoard
        )
        XCTAssertTrue(snapshot.hasSwarm)
        XCTAssertEqual(snapshot.defaultTab, .swarm)
        XCTAssertEqual(snapshot.swarmBoard?.title, "Live Lazy Swarm")
        XCTAssertEqual(snapshot.swarmBoard?.members.first?.conversationId, "cas-worker-child-1")
        XCTAssertEqual(snapshot.swarmBoard?.members.first?.wakeMode, "working")
        XCTAssertEqual(snapshot.swarmBoard?.posts.first?.channel, "general")
    }

    func testTaskLeadBadgeMapsAllKindsAcrossWaitingRunningDoneAndErrorStates() {
        let expectedSymbols: [(ActivityTaskKind, String)] = [
            (.shell, "terminal.fill"),
            (.subagent, "sparkles"),
            (.workflow, "arrow.triangle.branch"),
            (.background, "bolt.fill")
        ]
        let greyCheck = ActivityTaskLeadBadge(systemName: "checkmark", slot: .neutral)
        let cross = ActivityTaskLeadBadge(systemName: "xmark", slot: .coral)

        XCTAssertEqual(expectedSymbols.map(\.0), ActivityTaskKind.allCases)

        for (kind, expectedSymbol) in expectedSymbols {
            XCTAssertEqual(kind.symbolName, expectedSymbol)

            for waitingStatus in [CortexStepStatus.waiting, CortexStepStatus.blocked] {
                let waitingTask = ConversationActivityTask(
                    id: "wait-\(kind.rawValue)-\(waitingStatus.rawValue)",
                    kind: kind,
                    title: "Waiting task",
                    status: waitingStatus
                )
                XCTAssertEqual(
                    waitingTask.leadBadge(isOffline: false),
                    ActivityTaskLeadBadge(systemName: expectedSymbol, slot: .amber)
                )
                XCTAssertEqual(
                    waitingTask.leadBadge(isOffline: true),
                    ActivityTaskLeadBadge(systemName: expectedSymbol, slot: .neutral)
                )
            }

            for runningStatus in [CortexStepStatus.inProgress, CortexStepStatus.pending] {
                let runningTask = ConversationActivityTask(
                    id: "run-\(kind.rawValue)-\(runningStatus.rawValue)",
                    kind: kind,
                    title: "Running task",
                    status: runningStatus
                )
                XCTAssertEqual(
                    runningTask.leadBadge(isOffline: false),
                    ActivityTaskLeadBadge(systemName: expectedSymbol, slot: .ionBlue)
                )
                XCTAssertEqual(
                    runningTask.leadBadge(isOffline: true),
                    ActivityTaskLeadBadge(systemName: expectedSymbol, slot: .neutral)
                )
            }

            let doneTask = ConversationActivityTask(
                id: "done-\(kind.rawValue)",
                kind: kind,
                title: "Done task",
                status: .done
            )
            XCTAssertEqual(doneTask.leadBadge(isOffline: false), greyCheck, "Green is for what you haven't read")
            XCTAssertEqual(doneTask.leadBadge(isOffline: true), greyCheck)

            let cancelledTask = ConversationActivityTask(
                id: "cancelled-\(kind.rawValue)",
                kind: kind,
                title: "Cancelled task",
                status: .cancelled
            )
            XCTAssertEqual(cancelledTask.leadBadge(isOffline: false), greyCheck)

            let errorTask = ConversationActivityTask(
                id: "err-\(kind.rawValue)",
                kind: kind,
                title: "Error task",
                status: .error
            )
            XCTAssertEqual(errorTask.leadBadge(isOffline: false), cross)
            XCTAssertEqual(errorTask.leadBadge(isOffline: true), cross)

            let failedCommand = ConversationActivityTask(
                id: "exit-\(kind.rawValue)",
                kind: kind,
                title: "Failed command",
                status: .done,
                exitCode: 1
            )
            XCTAssertEqual(failedCommand.leadBadge(isOffline: false), cross, "The exit code tells, not the step")
        }
    }
}
