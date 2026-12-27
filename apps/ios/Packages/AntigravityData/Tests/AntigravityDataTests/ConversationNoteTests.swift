import Foundation
import Testing
@testable import AntigravityData

@Suite("What a conversation says beside its state, in the app's language")
struct ConversationNoteTests {
    @Test("Waiting, stopped and denied have words of their own", arguments: [
        ("Queued · Waiting to start", "Queued", "已排队"),
        ("Queued · Waiting for network", "Queued", "已排队"),
        ("Queued · Retrying…", "Queued", "已排队"),
        ("Stopped · 12 steps", "Stopped", "已停止"),
        (CascadeSummary.deniedSubtitle, "Denied", "已拒绝"),
        ("Done · 6 files changed", "6 files changed", "6 files changed"),
        ("Done · 18 steps", nil, nil),
        ("", nil, nil),
    ] as [(String, String?, String?)])
    func note(_ line: String, _ english: String?, _ chinese: String?) {
        #expect(CascadeSummary.note(in: line, .english) == english)
        #expect(CascadeSummary.note(in: line, .zhHans) == chinese)
    }

    @Test("A running conversation says that it waits only when it does", arguments: [
        ("Queued · Waiting to start", "已排队"),
        ("Queued · Retrying…", "已排队"),
        ("Running · Step 3", "正在处理…"),
        // Its helpers go on.
        ("Stopped · 12 steps", "正在处理…"),
        (CascadeSummary.deniedSubtitle, "正在处理…"),
        ("Reading the settings pages", "Reading the settings pages"),
        ("Stopped the old server", "Stopped the old server"),
    ])
    func work(_ line: String, _ chinese: String) {
        #expect(CascadeSummary.work(in: line, .zhHans) == chinese)
    }

    @Test("The Live Activity doesn't say that a message works while it waits")
    func liveActivity() {
        let line = LiveQueueStepTextFormatter.runningLine(
            step: nil, fallbackSubtitle: "Queued · Waiting for network", showCommandInDynamicIsland: true, isChinese: true
        )
        #expect(line.text == PocketIonWords.queued(.zhHans))
    }
}
