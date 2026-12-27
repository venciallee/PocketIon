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
        ("Queued · Waiting for network", "Queued · Waiting for network"),
    ] as [(String, String?)])
    func notes(_ line: String, _ rest: String?) {
        #expect(CascadeSummary.notes(in: line) == rest)
    }

    @Test("The Live Activity says in the user's language that it works, not the computer's words")
    func liveActivity() {
        let line = LiveQueueStepTextFormatter.runningLine(
            step: nil, fallbackSubtitle: "Running · Step 3", showCommandInDynamicIsland: true, isChinese: true
        )
        #expect(line.text == PocketIonWords.nowWorking(.zhHans))
    }
}
