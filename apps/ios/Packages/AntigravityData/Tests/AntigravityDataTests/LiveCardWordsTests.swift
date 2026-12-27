import Testing
@testable import AntigravityData

@Suite("The words of the live card and the widgets")
struct LiveCardWordsTests {
    private typealias Item = AntigravityActivityAttributes.AgentSummaryItem
    private typealias Phase = AntigravityActivityAttributes.Phase

    @Test("Each state has the word it has in the app")
    func states() {
        let phases: [Phase] = [.waitingApproval, .running, .failed, .unread, .completed]
        #expect(phases.map { $0.word(.english) } == ["Needs approval", "Running", "Failed", "New reply", "Done"])
        #expect(phases.map { $0.word(.zhHans) } == ["需要确认", "运行中", "失败", "新回复", "已完成"])
    }

    @Test("The counts are said as everywhere else", arguments: [
        (1, "1 needs you · 1 running · 1 unread", "1 项等你处理 · 1 项运行中 · 1 项未读"),
        (2, "2 need you · 2 running · 2 unread", "2 项等你处理 · 2 项运行中 · 2 项未读"),
    ])
    func counts(count: Int, english: String, chinese: String) {
        let state = AntigravityActivityAttributes.ContentState(
            statusRaw: Phase.waitingApproval.rawValue,
            currentStepIndex: 0,
            totalSteps: 0,
            activeToolAction: "",
            runningTaskCount: count,
            waitingTaskCount: count,
            queueCount: count * 3,
            unreadCount: count
        )
        #expect(state.portfolioSummaryLabel(isChinese: false) == english)
        #expect(state.portfolioSummaryLabel(isChinese: true) == chinese)
    }

    @Test("A row names its computer, how far it is and its state")
    func rows() {
        #expect(Item.line(.running, computer: "MacBook Pro", done: 0, of: 0, .english) == "MacBook Pro · Running")
        #expect(Item.line(.running, computer: "MacBook Pro", done: 3, of: 7, .zhHans) == "MacBook Pro · 已完成 3/7")
        #expect(Item.line(.waitingApproval, computer: "MacBook Pro", done: 3, of: 7, .english) == "3 of 7 done · Needs approval")
        #expect(Item.line(.failed, computer: "Cloud", done: 0, of: 0, .zhHans) == "云端 · 失败")
    }

    @Test("A computer without a name is never called Host or Desktop", arguments: ["", "Desktop", "Host", "Antigravity Desktop"])
    func unnamed(name: String) {
        #expect(Item.line(.unread, computer: name, done: 0, of: 0, .english) == "This computer · New reply")
        #expect(Item.line(.unread, computer: name, done: 0, of: 0, .zhHans) == "这台电脑 · 新回复")

        let done = AntigravityActivityAttributes.ContentState(
            statusRaw: Phase.completed.rawValue,
            currentStepIndex: 0,
            totalSteps: 0,
            activeToolAction: ""
        )
        #expect(done.lockScreenDetailSubtitle(hostName: name, isChinese: false) == "This computer · Done")
    }
}
