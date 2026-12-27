import Testing
@testable import AntigravityData

/// Parity with `ConversationRowActivityTest.kt` and `AutomationListPresentationTest.kt`.
@Suite("Page presentation")
struct PagePresentationTests {
    private func summary(
        _ status: CortexStepStatus = .done,
        isUnread: Bool = false,
        backgroundTaskCount: Int = 0,
        hasRunningSubagents: Bool = false
    ) -> CascadeSummary {
        var summary = CascadeSummary(
            cascadeId: "cascade-001",
            title: "Rate limiter for transfers",
            projectSlug: "ledger-svc",
            workspaceUri: "file:///Users/dev/ledger-svc",
            status: status,
            stepCount: 412,
            isUnread: isUnread
        )
        summary.backgroundTaskCount = backgroundTaskCount
        summary.hasRunningSubagents = hasRunningSubagents
        return summary
    }

    @Test("Nothing is said when nothing is going on", arguments: [CortexStepStatus.unspecified, .done, .cancelled])
    func idleSaysNothing(status: CortexStepStatus) {
        #expect(ConversationRowActivity.of(summary(status)) == nil)
    }

    @Test("Says what is going on")
    func saysWhatIsGoingOn() {
        #expect(ConversationRowActivity.of(summary(isUnread: true)) == .newReply)
        #expect(ConversationRowActivity.of(summary(.waiting)) == .needsApproval)
        #expect(ConversationRowActivity.of(summary(.blocked)) == .needsApproval)
        #expect(ConversationRowActivity.of(summary(.error)) == .failed)
        #expect(ConversationRowActivity.of(summary(.inProgress)) == .running)
        #expect(ConversationRowActivity.of(summary(.pending)) == .running)
        #expect(ConversationRowActivity.of(summary(hasRunningSubagents: true)) == .running)
        #expect(ConversationRowActivity.of(summary(backgroundTaskCount: 1)) == .backgroundTask)
    }

    @Test("Trouble comes before work, and work before news")
    func precedence() {
        let waitingAndUnread = summary(.waiting, isUnread: true)
        #expect(ConversationRowActivity.of(waitingAndUnread) == .needsApproval)
        #expect(ConversationRowActivity.of(waitingAndUnread, hasFailedSend: true) == .sendFailed)
        #expect(ConversationRowActivity.of(waitingAndUnread, isRetryingSend: true) == .retryingSend)
        #expect(ConversationRowActivity.of(summary(isUnread: true, backgroundTaskCount: 2)) == .backgroundTask)
    }

    @Test("A row says what is going on in the words of every other place", arguments: [
        (ConversationRowActivity.sendFailed, "Couldn’t send", "无法发送"),
        (.retryingSend, "Sending again", "正在重新发送"),
        (.needsApproval, "Needs approval", "需要确认"),
        (.failed, "Failed", "失败"),
        (.backgroundTask, "Background task running", "后台任务运行中"),
        (.running, "Running", "运行中"),
        (.newReply, "New reply", "新回复"),
    ])
    func rowWords(activity: ConversationRowActivity, en: String, zh: String) {
        #expect(activity.label(.english) == en)
        #expect(activity.label(.zhHans) == zh)
    }

    @Test("The time comes first, then the project")
    func timeFirst() {
        #expect(
            AutomationListPresentation.rowSubtitle(
                scheduleSummary: "ledger-svc · Daily at 02:00 · Flash", projectSlug: "ledger-svc"
            ) == "Daily at 02:00 · ledger-svc · Flash"
        )
        #expect(
            AutomationListPresentation.rowSubtitle(
                scheduleSummary: "web-console · On PR opened", projectSlug: "cloud:web-console"
            ) == "On PR opened · web-console"
        )
    }

    @Test("The computer is not named in a row", arguments: ["This Computer", "Outside of Project", "Recents"])
    func computerNotNamed(label: String) {
        #expect(
            AutomationListPresentation.rowSubtitle(
                scheduleSummary: "\(label) · Weekdays at 09:30 · Flash", projectSlug: label
            ) == "Weekdays at 09:30 · Flash"
        )
    }

    @Test("A plain description stays as it came")
    func plainDescription() {
        #expect(AutomationListPresentation.rowSubtitle(scheduleSummary: " Scheduled ", projectSlug: "ledger-svc") == "Scheduled")
        #expect(AutomationListPresentation.rowSubtitle(scheduleSummary: "Daily · Flash", projectSlug: "ledger-svc") == "Daily · Flash")
        #expect(AutomationListPresentation.rowSubtitle(scheduleSummary: "", projectSlug: "ledger-svc") == "")
    }

    @Test("Filters need two kinds")
    func filtersNeedTwoKinds() {
        #expect(!AutomationListPresentation.showsFilters(scheduledCount: 0, alwaysOnCount: 0, pausedCount: 0))
        #expect(!AutomationListPresentation.showsFilters(scheduledCount: 2, alwaysOnCount: 0, pausedCount: 0))
        #expect(AutomationListPresentation.showsFilters(scheduledCount: 2, alwaysOnCount: 0, pausedCount: 1))
        #expect(AutomationListPresentation.showsFilters(scheduledCount: 0, alwaysOnCount: 1, pausedCount: 1))
    }
}
