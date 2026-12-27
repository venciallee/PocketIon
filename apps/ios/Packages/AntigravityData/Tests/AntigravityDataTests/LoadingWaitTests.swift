import Testing
@testable import AntigravityData

@Suite("One wait")
@MainActor
struct LoadingWaitTests {
    private let clock = WaitClockByHand()

    @Test("Nothing for 300 ms, then a ring, words after 2 s and a way out after 10 s")
    func eachPhaseComesAtItsTime() async {
        let wait = LoadingWait(clock: clock.clock)
        let task = Task { await wait.run() }
        await clock.advance(0.299)
        #expect(wait.phase == .nothing)
        await clock.advance(0.001)
        #expect(wait.phase == .shows)
        await clock.advance(1.699)
        #expect(wait.phase == .shows)
        await clock.advance(0.001)
        #expect(wait.phase == .says)
        await clock.advance(7.999)
        #expect(wait.phase == .says)
        await clock.advance(0.001)
        #expect(wait.phase == .wayOut)
        await task.value
    }

    @Test("A quick answer shows nothing at all")
    func quickAnswer() async {
        let wait = LoadingWait(clock: clock.clock)
        let task = Task { await wait.run() }
        await clock.advance(0.2)
        task.cancel()
        await wait.finish()
        await clock.advance(10)
        #expect(wait.phase == .nothing)
    }

    @Test("An answer after 50 ms is there at once and never meets grey rows")
    func quickAnswerInASheet() async {
        let wait = LoadingWait(clock: clock.clock)
        #expect(wait.place(isLoading: true) == .asBefore)
        let task = Task { await wait.run() }
        await clock.advance(0.05)
        #expect(wait.place(isLoading: true) == .asBefore)
        #expect(wait.place(isLoading: false) == .content)
        task.cancel()
        await wait.finish()
        await clock.advance(1)
        #expect(wait.place(isLoading: false) == .content)
    }

    @Test("After 300 ms there are grey rows, and an answer right after them waits until they were seen")
    func slowAnswerInASheet() async {
        let wait = LoadingWait(clock: clock.clock)
        var task = Task { await wait.run() }
        await clock.advance(0.3)
        #expect(wait.place(isLoading: true) == .bars)
        await clock.advance(0.05)
        task.cancel()
        task = Task { await wait.finish() }
        await clock.advance(0.449)
        #expect(wait.place(isLoading: false) == .bars)
        await clock.advance(0.001)
        #expect(wait.place(isLoading: false) == .content)
        await task.value
    }

    @Test("What shows stays for 500 ms, and goes at once when it was there for longer")
    func staysLongEnoughToBeSeen() async {
        let wait = LoadingWait(clock: clock.clock)
        var task = Task { await wait.run() }
        await clock.advance(0.3)
        await clock.advance(0.1)
        task.cancel()
        task = Task { await wait.finish() }
        await clock.advance(0.399)
        #expect(wait.phase == .shows)
        await clock.advance(0.001)
        #expect(wait.phase == .nothing)
        await task.value

        task = Task { await wait.run() }
        await clock.advance(0.3)
        await clock.advance(1)
        task.cancel()
        await wait.finish()
        #expect(wait.phase == .nothing)
    }

    @Test("Retry keeps the ring and starts the wait again")
    func retry() async {
        let wait = LoadingWait(clock: clock.clock)
        await runUntilWayOut(wait)
        wait.startAgain()
        #expect(wait.phase == .shows)
        #expect(wait.attempt == 1)
        let task = Task { await wait.run() }
        await clock.advance(1.699)
        #expect(wait.phase == .shows)
        await clock.advance(0.001)
        #expect(wait.phase == .says)
        await clock.advance(8)
        #expect(wait.phase == .wayOut)
        await task.value
    }

    private func runUntilWayOut(_ wait: LoadingWait) async {
        let task = Task { await wait.run() }
        for end in LoadingPhase.allCases.compactMap(\.endsAt) {
            await clock.settle()
            await clock.advance(end - clock.clock.now())
        }
        await task.value
        #expect(wait.phase == .wayOut)
    }
}
