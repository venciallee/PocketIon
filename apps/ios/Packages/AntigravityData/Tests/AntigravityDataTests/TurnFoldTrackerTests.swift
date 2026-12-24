import Foundation
import Testing
@testable import AntigravityData

/// When the turns of the open conversation fold (`v2-ds-chat-type`, "Nothing jumps" and "It goes on later").
///
/// A conversation is one letter per step: `u` a message of yours, `c` a command, `n` a note, `a` a long answer. `shape`
/// prints a timeline the same way: `(cc)` is a work group, `{cnc}` a folded turn.
struct TurnFoldTrackerTests {
    private let cid = "cas-demo"

    private func items(_ letters: String, from first: Int = 0) -> [CascadeDisplayItem] {
        let steps = letters.enumerated().map { offset, letter -> CascadeStep in
            let index = first + offset
            var step = CascadeStep(
                cascadeId: cid, stepIndex: index, type: .plannerResponse, status: .done,
                createdAt: Date(timeIntervalSince1970: 1_800_000_000 + Double(index) * 10)
            )
            switch letter {
            case "u":
                step.type = .userInput
                step.userInput = "Question \(index)"
            case "c":
                step.type = .runCommand
                step.runCommand = RunCommandPayload(commandId: "\(index)", commandLine: "make test", cwd: "/demo", exitCode: 0)
            case "n":
                step.plannerResponse = PlannerResponsePayload(response: "Note \(index).")
            default:
                step.plannerResponse = PlannerResponsePayload(response: "Answer \(index).\n\nSecond paragraph.")
            }
            return step
        }
        return CascadeDisplayItem.buildDisplayItems(from: steps)
    }

    private func shape(_ items: [CascadeDisplayItem]) -> String {
        items.map { item in
            switch item {
            case .single(let step):
                if step.type == .userInput { return "u" }
                return step.plannerResponse?.response.hasPrefix("Note") == true ? "n" : "a"
            case .evidenceGroup(_, let steps, let metadata):
                guard !metadata.segments.isEmpty else { return "(" + String(repeating: "c", count: steps.count) + ")" }
                let inner = metadata.segments.map { segment -> String in
                    switch segment {
                    case .work(let work): return String(repeating: "c", count: work.count)
                    case .note: return "n"
                    }
                }
                return "{" + inner.joined() + "}"
            }
        }.joined()
    }

    /// One open conversation, driven the way the store drives it.
    private struct Screen {
        var tracker = TurnFoldTracker()
        var shown: FoldedTimeline?
        var generation: UInt64 = 0

        mutating func open(running: Bool) {
            tracker.open(cascadeId: "cas-demo", isTurnRunning: running, shown: shown)
        }

        mutating func show(_ items: [CascadeDisplayItem], readerInTurn: Bool = false) {
            let source = shown?.source ?? []
            let input = tracker.inputForNextItems(shown: source, isReaderInTurn: readerInTurn)
            generation = tracker.generation
            let next = FoldedTimeline(source: items, input: input, preparesEnd: true)
            shown = next
            tracker.didReplace(shown: source, with: items, heldTurnKeys: input.heldTurnKeys)
        }

        mutating func run() { tracker.turnDidRun(shown: shown?.source ?? []) }
        mutating func end(readerInTurn: Bool = false) { tracker.turnDidEnd(isReaderInTurn: readerInTurn) }

        var timeline: [CascadeDisplayItem] {
            mutating get {
                if generation != tracker.generation, let current = shown {
                    shown = current.refolded(for: tracker.input)
                    generation = tracker.generation
                }
                return shown?.items ?? []
            }
        }
    }

    @Test func aTurnFoldsWhenItEnds() {
        var screen = Screen()
        screen.open(running: true)
        screen.show(items("ucncna"))
        #expect(shape(screen.timeline) == "u(c)n(c)na")
        screen.end()
        #expect(shape(screen.timeline) == "u{cnc}na")
    }

    @Test func theFoldForTheEndOfATurnIsMadeAhead() {
        let raw = items("ucnca")
        let running = FoldedTimeline(source: raw, input: TurnFoldInput(isTrailingTurnActive: true), preparesEnd: true)
        let ended = running.refolded(for: .allFinished)
        #expect(shape(running.items) == "u(c)n(c)a")
        #expect(ended.items == FoldedTimeline(source: raw, input: .allFinished).items)
        #expect(ended.isMade(from: raw))
    }

    @Test func aTurnTheReaderIsInFoldsTheNextTimeTheConversationOpens() {
        var screen = Screen()
        screen.open(running: true)
        screen.show(items("ucnca"), readerInTurn: true)
        screen.end(readerInTurn: true)
        #expect(shape(screen.timeline) == "u(c)n(c)a")
        // Scrolled back down, then the next question: still not while the conversation is open.
        screen.show(items("ucncau"))
        #expect(shape(screen.timeline) == "u(c)n(c)au")
        screen.run()
        screen.show(items("ucncaucnca"))
        screen.end()
        #expect(shape(screen.timeline) == "u(c)n(c)au{cnc}a")
        screen.open(running: false)
        #expect(shape(screen.timeline) == "u{cnc}au{cnc}a")
    }

    @Test func theNextQuestionDoesNotFoldARunningTurnTheReaderIsIn() {
        var screen = Screen()
        screen.open(running: true)
        screen.show(items("ucnca"))
        screen.show(items("ucncau"), readerInTurn: true)
        #expect(shape(screen.timeline) == "u(c)n(c)au")
        screen.show(items("ucncauc"))
        #expect(shape(screen.timeline) == "u(c)n(c)au(c)")
    }

    @Test func theNextQuestionFoldsARunningTurnTheReaderIsNotIn() {
        var screen = Screen()
        screen.open(running: true)
        screen.show(items("ucnca"))
        screen.show(items("ucncau"))
        #expect(shape(screen.timeline) == "u{cnc}au")
    }

    @Test func whatWasFoldedStaysFoldedWhenABackgroundTaskWakesTheAgent() {
        var screen = Screen()
        screen.open(running: true)
        screen.show(items("ucncn"))
        screen.end()
        #expect(shape(screen.timeline) == "u{cnc}n")
        screen.run()
        #expect(shape(screen.timeline) == "u{cnc}n")
        screen.show(items("ucncncnc"))
        #expect(shape(screen.timeline) == "u{cnc}n(c)n(c)")
        screen.show(items("ucncncnca"))
        screen.end()
        // One line and the newest answer.
        #expect(shape(screen.timeline) == "u{cncncnc}a")
    }

    @Test func newWorkThatArrivesWhileTheReaderIsScrolledUpDoesNotFold() {
        var screen = Screen()
        screen.open(running: false)
        screen.show(items("ucncn"))
        #expect(shape(screen.timeline) == "u{cnc}n")
        // Steps of a woken agent arrive before its status does.
        screen.show(items("ucncnca"), readerInTurn: true)
        #expect(shape(screen.timeline) == "u{cnc}n(c)a")
    }

    @Test func openingARunningConversationKeepsWhatWasFolded() {
        var screen = Screen()
        screen.open(running: false)
        screen.show(items("ucncn"))
        screen.open(running: true)
        #expect(shape(screen.timeline) == "u{cnc}n")
        screen.show(items("ucncnc"))
        #expect(shape(screen.timeline) == "u{cnc}n(c)")
    }

    @Test func aTurnThatIsAlreadyOverWhenItArrivesFolds() {
        var screen = Screen()
        screen.open(running: false)
        screen.show(items("ucnca"))
        screen.show(items("ucncaucnca"), readerInTurn: true)
        #expect(shape(screen.timeline) == "u{cnc}au{cnc}a")
    }

    @Test func loadingOlderHistoryDoesNotFoldTheTurnTheReaderIsIn() {
        var screen = Screen()
        screen.open(running: true)
        // The question of the turn is not loaded yet.
        screen.show(items("cnca", from: 4))
        screen.end(readerInTurn: true)
        screen.show(items("ucnccnca"), readerInTurn: true)
        #expect(shape(screen.timeline) == "u(c)n(cc)n(c)a")
    }

    @Test func sentMessagesAppendWithoutFoldingAgain() {
        let before = items("ucnca")
        let timeline = FoldedTimeline(source: before, input: .allFinished)
        let after = before + items("u", from: 5)
        let next = timeline.appendingTail(of: after, from: before)
        #expect(next.map { shape($0.items) } == "u{cnc}au")
        #expect(next?.isMade(from: after) == true)
        #expect(timeline.appendingTail(of: after, from: after) == nil || before.isEmpty)
    }

    @Test func theProjectionCarriesTheFoldedTimeline() async {
        let steps = items("ucnca").flatMap { item -> [CascadeStep] in
            switch item {
            case .single(let step): return [step]
            case .evidenceGroup(_, let steps, _): return steps
            }
        }
        let projection = await SessionProjectionEngine().buildChatProjection(cascadeId: cid, steps: steps)
        #expect(projection.map { shape($0.displayItems) } == "u(c)n(c)a")
        #expect(projection.map { shape($0.foldedTimeline.items) } == "u{cnc}a")
    }
}
