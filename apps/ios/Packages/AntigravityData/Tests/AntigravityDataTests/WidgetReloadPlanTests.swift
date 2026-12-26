import Foundation
import Testing
@testable import AntigravityData

@Suite("When the widgets are drawn again")
struct WidgetReloadPlanTests {
    private typealias Row = WidgetReloadPlan.Row

    private let now = Date(timeIntervalSince1970: 1_760_000_000)
    private var soon: Date { now.addingTimeInterval(3) }

    private func row(
        _ id: String,
        _ phase: AntigravityActivityAttributes.Phase,
        step: Int = 2
    ) -> Row {
        Row(id: id, phase: phase, currentStepIndex: step, totalSteps: 5)
    }

    private func content(_ rows: Row..., isHostOnline: Bool = true) -> WidgetReloadPlan.Content {
        WidgetReloadPlan.Content(
            isHostOnline: isHostOnline,
            waitingCount: rows.filter { $0.phase == .waitingApproval }.count,
            runningCount: rows.filter { $0.phase == .running }.count,
            rows: rows
        )
    }

    private func isDue(_ next: WidgetReloadPlan.Content, after shown: WidgetReloadPlan.Content, at date: Date) -> Bool {
        WidgetReloadPlan().showing(shown, at: now).isDue(for: next, now: date)
    }

    @Test("The dot goes out at once when the conversation is opened")
    func readsAtOnce() {
        #expect(isDue(content(row("a", .completed)), after: content(row("a", .unread)), at: soon))
    }

    @Test("A new reply and a failure show at once")
    func finishesAtOnce() {
        let running = content(row("a", .running))
        #expect(isDue(content(row("a", .unread)), after: running, at: soon))
        #expect(isDue(content(row("a", .failed)), after: running, at: soon))
    }

    @Test("Another conversation in the list shows at once")
    func newRowAtOnce() {
        let one = content(row("a", .completed))
        #expect(isDue(content(row("b", .completed)), after: one, at: soon))
        #expect(isDue(content(row("b", .running), row("a", .completed)), after: one, at: soon))
        #expect(isDue(content(), after: one, at: soon))
    }

    @Test("A step waits for its turn")
    func stepWaits() {
        let shown = content(row("a", .running, step: 2))
        let next = content(row("a", .running, step: 3))
        #expect(!isDue(next, after: shown, at: soon))
        #expect(!isDue(next, after: shown, at: now.addingTimeInterval(59)))
        #expect(isDue(next, after: shown, at: now.addingTimeInterval(60)))
    }

    @Test("Which running conversation comes first changes with every step, so it waits too")
    func orderOfRunningWaits() {
        let shown = content(row("a", .running), row("b", .running), row("c", .unread))
        #expect(!isDue(content(row("b", .running), row("a", .running), row("c", .unread)), after: shown, at: soon))
        #expect(!isDue(content(row("d", .running), row("a", .running), row("c", .unread)), after: shown, at: soon))
    }

    @Test("While something waits or the computer is offline, every change shows at once")
    func urgentTimes() {
        let waiting = content(row("a", .waitingApproval), row("b", .running, step: 2))
        #expect(isDue(content(row("a", .waitingApproval), row("b", .running, step: 3)), after: waiting, at: soon))
        let running = content(row("a", .running))
        let offline = content(row("a", .running), isHostOnline: false)
        #expect(isDue(offline, after: running, at: soon))
        #expect(isDue(running, after: offline, at: soon), "The mark has its colours again")
        #expect(isDue(content(row("a", .running, step: 3), isHostOnline: false), after: offline, at: soon))
    }

    @Test("The first one is always drawn, the same one again only once a minute")
    func sameAgain() {
        let one = content(row("a", .unread))
        #expect(WidgetReloadPlan().isDue(for: one, now: now))
        #expect(!isDue(one, after: one, at: soon))
        #expect(isDue(one, after: one, at: now.addingTimeInterval(60)))
        #expect(isDue(one, after: one, at: now.addingTimeInterval(-3600)), "The clock was set back")
    }
}
