import Foundation
import Testing
@testable import AntigravityData

@Suite("What the computer's line adds to the state of a conversation")
struct ConversationStatusNotesTests {
    @Test("State and number of steps go, the rest stays", arguments: [
        ("Done · New reply · 18 steps", nil),
        ("Done · New reply", nil),
        ("Running · Step 3", nil),
        ("Running...", nil),
        ("Idle · 1 step", nil),
        ("", nil),
        ("Done · Load test passed", "Load test passed"),
        ("Running in cloud · Step 2 of 5", nil),
        ("Queued · Waiting for network", "Waiting for network"),
    ] as [(String, String?)])
    func notes(_ line: String, _ rest: String?) {
        #expect(CascadeSummary.notes(in: line) == rest)
    }

    @Test("No line that the app makes for a state adds anything to it", arguments: CortexStepStatus.allCases)
    func linesOfTheApp(_ status: CortexStepStatus) {
        for steps in [0, 1, 18] {
            for (unread, tasks, helpers) in [(false, 0, false), (true, 0, false), (false, 1, false), (false, 3, false), (false, 0, true)] {
                let line = AntigravityRPCClient.buildLiveStatusSubtitle(
                    status: status, stepCount: steps, isUnread: unread,
                    isBackgroundWorking: tasks > 0, backgroundTaskCount: tasks, hasRunningSubagents: helpers
                )
                #expect(CascadeSummary.notes(in: line) == nil, "\(line)")
            }
        }
    }

    @Test("The Live Activity says in the user's language that it works, not the computer's words")
    func liveActivity() {
        let line = LiveQueueStepTextFormatter.runningLine(
            step: nil, fallbackSubtitle: "Running · Step 3", showCommandInDynamicIsland: true, isChinese: true
        )
        #expect(line.text == PocketIonWords.nowWorking(.zhHans))
    }
}
