import Testing
@testable import AntigravityData

struct NewPageMiddleTests {
    private let automation = PendingDraftConversation(title: "New Automation", workflowCommand: "/automation")
    private let conversation = PendingDraftConversation()

    private func middle(
        _ draft: PendingDraftConversation,
        isComputerOffline: Bool = false,
        hasInternet: Bool = true,
        computers: Int = 2
    ) -> NewPageMiddle {
        .of(draft, isComputerOffline: isComputerOffline, hasInternet: hasInternet, computerName: "MacBook Pro", computers: computers)
    }

    @Test func theAutomationPageSaysWhatToDo() {
        let shown = middle(automation)
        #expect(shown.title(.english) == "Say what should run, and when")
        #expect(shown.title(.zhHans) == "说说要做什么、什么时候做")
        #expect(shown.line(.english) == "The agent sets up the schedule with you.")
        #expect(shown.line(.zhHans) == "Agent 会和你一起定好计划。")
        #expect(!shown.canRetry)
    }

    @Test func theConversationPageAsksOneQuestion() {
        let shown = middle(conversation)
        #expect(shown.title(.english) == "What should we build?")
        #expect(shown.title(.zhHans) == "要做点什么？")
        #expect(shown.line(.english) == nil)
        #expect(!shown.canRetry)
    }

    @Test func anOfflineComputerOffersAnotherOnlyWhenThereIsOne() {
        let two = middle(automation, isComputerOffline: true)
        #expect(two.title(.english) == "MacBook Pro is offline")
        #expect(two.title(.zhHans) == "MacBook Pro 已离线")
        #expect(two.line(.english) == "Your text is kept. Send it when the computer is back, or pick another one below.")
        #expect(two.line(.zhHans) == "文字会保留。等电脑恢复后发送，或在下方换一台。")
        #expect(two.canRetry)

        let one = middle(automation, isComputerOffline: true, computers: 1)
        #expect(one.line(.english) == "Your text is kept. Send it when the computer is back.")
        #expect(one.line(.zhHans) == "文字会保留。等电脑恢复后发送。")
    }

    @Test func withoutInternetTheComputerIsNotToBlame() {
        let shown = middle(automation, isComputerOffline: true, hasInternet: false)
        #expect(shown.title(.english) == "No internet connection")
        #expect(shown.title(.zhHans) == "无网络连接")
        #expect(shown.line(.english) == "Your text is kept. Send it when you are back online.")
        #expect(shown.line(.zhHans) == "文字会保留，联网后再发送。")
        #expect(shown.canRetry)
    }

    @Test func theBarNamesTheDraftInTheLanguageOfTheApp() {
        #expect(automation.barTitle(.english) == "New automation")
        #expect(automation.barTitle(.zhHans) == "新建自动化")
        #expect(conversation.barTitle(.english) == "New conversation")
        #expect(conversation.barTitle(.zhHans) == "新建对话")
        #expect(PendingDraftConversation(title: "Release notes").barTitle(.zhHans) == "Release notes")
    }

    @Test func onlyWhatIsStoredUntilItHasANameIsTranslated() {
        #expect(StoredTitle.shown("New Conversation", .zhHans) == "新建对话")
        #expect(StoredTitle.shown("New Automation", .english) == "New automation")
        #expect(StoredTitle.shown("New Automation for releases", .zhHans) == "New Automation for releases")
        #expect(StoredTitle.shown("", .zhHans) == "")
    }
}
