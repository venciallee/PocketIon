import Foundation
import Testing
@testable import AntigravityData

/// Turn folding (`v2-ds-chat-type`, "When a turn ends"). Mirrors Kotlin `TurnFoldPolicyTest` case for case.
///
/// A conversation is written as one letter per step, see `step(_:_:)`. `shape` prints display items the same way:
/// `(cc)` is a plain work group, `{cc n e}` a folded turn with its notes and the work between them.
struct TurnFoldPolicyTests {
    private let cid = "cas-demo"
    private let t0 = Date(timeIntervalSince1970: 1_800_000_000)

    private func step(_ kind: Character, _ index: Int) -> CascadeStep {
        var step = CascadeStep(
            cascadeId: cid, stepIndex: index, type: .plannerResponse, status: .done,
            createdAt: t0.addingTimeInterval(Double(index) * 10)
        )
        func message(_ text: String) { step.plannerResponse = PlannerResponsePayload(response: text) }
        func command(_ exit: Int?, _ status: CortexStepStatus = .done) {
            step.type = .runCommand
            step.status = status
            step.runCommand = RunCommandPayload(commandId: "\(index)", commandLine: "make test", cwd: "/demo", exitCode: exit)
        }
        func question(_ status: CortexStepStatus) {
            step.type = .notifyUser
            step.status = status
            message("Which branch?")
            step.requestedInteraction = RequestedInteraction(
                kind: .askQuestion,
                askQuestion: AskQuestionInteractionSpec(question: "Which branch?", options: ["main"])
            )
        }
        switch kind {
        case "u":
            step.type = .userInput
            step.userInput = "Question \(index)"
        case "q":
            step.type = .userInput
            step.userInput = "Queued \(index)"
            step.isQueuedInOutbox = true
        case "c": command(0)
        case "x": command(1)
        case "o": command(nil, .inProgress)
        case "e":
            step.type = .codeAction
            step.codeAction = CodeActionPayload(targetFileUri: "file:///demo/\(index).go", description: "\(index).go", additions: 3, deletions: 1)
        case "r":
            step.type = .viewFile
            step.viewFile = ViewFilePayload(fileUri: "file:///demo/\(index).go")
        case "s":
            step.type = .search
            step.search = SearchPayload(query: "refill", scopeDirectory: "/demo", matchCount: 2)
        case "n": message("Note \(index).")
        case "a": message("Answer \(index).\n\nSecond paragraph.")
        case "l": message("Findings:\n- one\n- two")
        case "m":
            message("Reading \(index)")
            step.status = .inProgress
        case "w": command(nil, .waiting)
        case "k": question(.waiting)
        case "d": question(.done)
        case "E":
            step.type = .errorMessage
            step.status = .error
            step.errorMessage = ErrorMessagePayload(message: "Quota exhausted")
        case "X": command(nil, .cancelled)
        case "i":
            step.type = .generateImage
            step.plannerResponse = PlannerResponsePayload(
                response: "![Chart](file:///demo/a.png)", referencedFiles: ["file:///demo/a.png"]
            )
        case "t":
            step.type = .taskBoundary
            step.taskBoundary = TaskBoundaryPayload(taskName: "Task", taskStatus: "Running", taskSummary: "Demo", completedCount: 1, totalCount: 3, elapsedLabel: "1m")
        case "p":
            step.type = .ephemeralMessage
            step.stepPlan = StepPlanPayload(steps: [StepPlanItem(title: "Plan \(index)")])
        default:
            Issue.record("Unknown step '\(kind)'")
        }
        return step
    }

    private func items(_ script: String, from: Int = 0) -> [CascadeDisplayItem] {
        CascadeDisplayItem.buildDisplayItems(from: script.enumerated().map { step($1, from + $0) })
    }

    private func shape(_ items: [CascadeDisplayItem], _ script: String, from: Int = 0) -> String {
        let letters = Array(script)
        func letter(_ step: CascadeStep) -> String { String(letters[step.stepIndex - from]) }
        return items.map { item -> String in
            switch item {
            case .single(let step):
                return letter(step)
            case .evidenceGroup(_, let steps, let metadata) where metadata.segments.isEmpty:
                return "(" + steps.map(letter).joined() + ")"
            case .evidenceGroup(_, _, let metadata):
                return "{" + metadata.segments.map { segment -> String in
                    switch segment {
                    case .note(let step): return letter(step)
                    case .work(let steps): return steps.map(letter).joined()
                    }
                }.joined(separator: " ") + "}"
            }
        }.joined()
    }

    private func folded(_ script: String, active: Bool = false, through: Int? = nil, held: Set<String> = []) -> String {
        shape(
            TurnFoldPolicy.fold(items(script), isTrailingTurnActive: active, foldedThroughStepIndex: through, heldTurnKeys: held),
            script
        )
    }

    private func note(_ text: String) -> CascadeStep {
        CascadeStep(cascadeId: cid, stepIndex: 1, type: .plannerResponse, status: .done, plannerResponse: PlannerResponsePayload(response: text))
    }

    private func foldable(_ text: String) -> Bool { TurnFoldPolicy.isFoldableNote(note(text)) }

    private struct Group {
        let id: String
        let steps: [CascadeStep]
        let meta: CascadeEvidenceGroupMetadata

        func title(_ outcome: CascadeEvidenceGroupOutcome? = nil, isChinese: Bool = false) -> String {
            meta.formatFoldTitle(
                resolvedOutcome: outcome, durationSeconds: steps.resolveWorkedDurationSeconds(metadata: meta), isChinese: isChinese
            )
        }
    }

    private func group(_ item: CascadeDisplayItem?) throws -> Group {
        guard case .evidenceGroup(let id, let steps, let meta)? = item else {
            throw CocoaError(.featureUnsupported)
        }
        return Group(id: id, steps: steps, meta: meta)
    }

    // MARK: - Which notes fold

    @Test
    func aNoteIsOneShortPlainParagraph() {
        for text in [
            "Tests pass. Pushing the branch.",
            "先看 `bucket.go` 的加锁顺序。",
            "**Found it**: two requests call `refill()` at once, see [PR #42](https://example.com/pull/42).",
            "One line\nand the rest of the same paragraph",
            "One line\r\nand the rest of the same paragraph",
            "  \n Trimmed first. \n\n",
            "p99 is 3.1 ms, limit 5 ms",
            "3.1 ms is fine; 2 < 3 and a > b",
            "#42 is merged",
            "-1 is the exit code",
            "See <https://example.com/run/7> or <mailto:dev@example.com>",
            "`List<String>` and `![x](y)` stay inside code",
            "`a|b` or c | d",
            "Escaped \\<b> and \\`",
            "```inline``` code",
        ] {
            #expect(foldable(text), "\(text)")
        }
    }

    @Test
    func otherContentStaysAMessage() {
        for text in [
            "",
            " \n\t ",
            "First.\n\nSecond.",
            "First.\r\n\r\nSecond.",
            "First.\n  \nSecond.",
            "Done:\n- one\n- two",
            "* one",
            "+ one",
            "- [ ] open",
            "1. one\n2. two",
            "2) two",
            "Steps:\n  1. nested",
            "# Title",
            "###### Small title",
            "Title\n===",
            "Title\n---",
            "> quoted",
            "Look:\n> quoted",
            "```go\nfunc main() {}\n```",
            "Run:\n~~~\nmake\n~~~",
            "| a | b |\n| --- | --- |\n| 1 | 2 |",
            "a | b\n:-- | --:\n1 | 2",
            "***",
            "$$\nx^2\n$$",
            "\\[ x^2 \\]",
            "[^1]: a footnote",
            "Here: ![chart](file:///demo/a.png)",
            "Here: ![chart][ref]",
            "<agent-embed src=\"file:///demo/a.html\"></agent-embed>",
            "Press <kbd>K</kbd>",
            "<!-- hidden --> text",
        ] {
            #expect(!foldable(text), "\(text)")
        }
    }

    @Test
    func lengthIsCountedInCodePoints() {
        #expect(foldable(String(repeating: "字", count: 240)))
        #expect(!foldable(String(repeating: "字", count: 241)))
        #expect(foldable(String(repeating: "a", count: 240) + "\n  "))
        #expect(foldable("\n " + String(repeating: "a", count: 240)))
        #expect(!foldable(String(repeating: "a", count: 239) + " b"))
        // A plain emoji is one code point (two UTF-16 units).
        #expect(foldable(String(repeating: "🚀", count: 240)))
        #expect(!foldable(String(repeating: "🚀", count: 241)))
        // A joined emoji counts its parts: 5 code points here.
        #expect(foldable(String(repeating: "👩‍👩‍👧", count: 48)))
        #expect(!foldable(String(repeating: "👩‍👩‍👧", count: 49)))
    }

    @Test
    func onlyACompletedMessageThatAsksForNothingFolds() {
        let note = note("Tests pass.")
        func with(_ change: (inout CascadeStep) -> Void) -> CascadeStep {
            var copy = note
            change(&copy)
            return copy
        }
        #expect(TurnFoldPolicy.isFoldableNote(note))
        #expect(TurnFoldPolicy.isFoldableNote(with { $0.type = .notifyUser }))
        for status in [CortexStepStatus.inProgress, .pending, .waiting, .blocked, .error, .cancelled] {
            #expect(!TurnFoldPolicy.isFoldableNote(with { $0.status = status }), "\(status)")
        }
        for other in "dkiEuctalm" {
            #expect(!TurnFoldPolicy.isFoldableNote(step(other, 1)), "\(other)")
        }
        #expect(!TurnFoldPolicy.isFoldableNote(with { $0.errorMessage = ErrorMessagePayload(message: "Failed") }))
        #expect(!TurnFoldPolicy.isFoldableNote(with {
            $0.plannerResponse = PlannerResponsePayload(response: "Ready for review.", referencedFiles: ["/demo/plan.md"])
        }))
    }

    // MARK: - Which work folds

    @Test
    func aFinishedTurnIsOneLineAndItsAnswer() {
        #expect(folded("uccenca") == "u{cce n c}a")
        #expect(folded("unrneccnxxccncca") == "u{n r n ecc n xxcc n cc}a")
        // Every finished turn, not only the last one.
        #expect(folded("ucncaucncaucnca") == "u{c n c}au{c n c}au{c n c}a")
    }

    @Test
    func theAnswerNeverFoldsWhateverItsLength() {
        // The last message is short and has work before and after it: it is still the answer.
        #expect(folded("ucncn") == "u{c n c}n")
        #expect(folded("ucnc") == "u(c)n(c)")
        #expect(folded("ucncncc") == "u{c n c}n(cc)")
        #expect(folded("ucn") == "u(c)n")
    }

    @Test
    func aLongMessageStaysAndSplitsTheLine() {
        #expect(folded("ucnclcnca") == "u{c n c}l{c n c}a")
        #expect(folded("uclca") == "u(c)l(c)a")
        // A note at the end of a run has no work after it: it stays with the message it leads to.
        #expect(folded("ucnlca") == "u(c)nl(c)a")
        #expect(folded("ucncnnlnca") == "u{c n c}nnl{n c}a")
        #expect(folded("unna") == "unna")
    }

    @Test
    func approvalsQuestionsPicturesAndCardsStayAndEndTheRun() {
        for kind in "dit" {
            #expect(folded("ucnc\(kind)cnca") == "u{c n c}\(kind){c n c}a")
        }
        #expect(folded("ucncqcnca") == "u{c n c}q{c n c}a")
    }

    @Test
    func inTurnAutoRetriedErrorsFoldIntoWorkWithoutSplittingOrFailingTheTurn() throws {
        let midRetry = TurnFoldPolicy.fold(items("ucncEcnca"), isTrailingTurnActive: false)
        #expect(shape(midRetry, "ucncEcnca") == "u{c n cEc n c}a")
        let midGroup = try group(midRetry[1])
        #expect(midGroup.meta.outcome == .completed)
        #expect(midGroup.title().hasPrefix("Worked for "))
        #expect(midGroup.meta.failedStepsCount == 1)

        let liveRetries = TurnFoldPolicy.fold(items("ucEEc"), isTrailingTurnActive: true)
        #expect(shape(liveRetries, "ucEEc") == "u(cEEc)")
        let liveGroup = try group(liveRetries[1])
        #expect(liveGroup.meta.outcome == .completed)
        #expect(liveGroup.meta.failedStepsCount == 2)

        let recovered = TurnFoldPolicy.fold(items("ucncEa"), isTrailingTurnActive: false)
        #expect(shape(recovered, "ucncEa") == "u{c n cE}a")
        let recoveredGroup = try group(recovered[1])
        #expect(recoveredGroup.meta.outcome == .completed)
        #expect(recoveredGroup.title().hasPrefix("Worked for "))

        // Transient API retry error followed by live focus update folds into one Completed group,
        // keeps currentStep on the real tool step, and renders a meaningful rail sentence.
        let now = Date(timeIntervalSince1970: 1_760_000_000)
        let focusSteps: [CascadeStep] = [
            CascadeStep(cascadeId: cid, stepIndex: 0, type: .userInput, status: .done, createdAt: now, userInput: "Clone repos"),
            CascadeStep(
                cascadeId: cid,
                stepIndex: 1,
                type: .runCommand,
                status: .done,
                createdAt: now.addingTimeInterval(1),
                runCommand: RunCommandPayload(commandId: "cmd-clone", commandLine: "git clone demo", cwd: "/demo", exitCode: 0)
            ),
            CascadeStep(
                cascadeId: cid,
                stepIndex: 2,
                type: .errorMessage,
                status: .error,
                createdAt: now.addingTimeInterval(15),
                errorMessage: ErrorMessagePayload(message: "API error (attempt 1): request failed: EOF", errorCode: "EOF")
            ),
            CascadeStep(
                cascadeId: cid,
                stepIndex: 3,
                type: .ephemeralMessage,
                status: .done,
                createdAt: now.addingTimeInterval(16),
                focusUpdate: "Cloning repositories into workspace"
            ),
        ]
        let focusDisplay = CascadeDisplayItem.buildDisplayItems(from: focusSteps)
        #expect(focusDisplay.count == 2)
        let focusGroup = try group(focusDisplay[1])
        #expect(focusGroup.meta.outcome == .completed)
        #expect(focusGroup.meta.latestFocus == "Cloning repositories into workspace")
        #expect(focusGroup.meta.failedStepsCount == 1)
        #expect(focusGroup.steps[1].stepSentence().text == "API error (attempt 1): request failed: EOF")

        // Error-only retry followed by active thinking keeps currentStep nil (shows Thinking…),
        // keeps stepCount > 0 so the user can expand it, and emits the error row when expanded.
        let retryThinkingSteps: [CascadeStep] = [
            CascadeStep(cascadeId: cid, stepIndex: 0, type: .userInput, status: .done, createdAt: now, userInput: "Hi"),
            CascadeStep(
                cascadeId: cid,
                stepIndex: 1,
                type: .errorMessage,
                status: .error,
                createdAt: now.addingTimeInterval(1),
                errorMessage: ErrorMessagePayload(message: "API error (attempt 1): broken pipe")
            ),
            CascadeStep(
                cascadeId: cid,
                stepIndex: 2,
                type: .plannerResponse,
                status: .inProgress,
                createdAt: now.addingTimeInterval(2),
                plannerResponse: PlannerResponsePayload(response: "", thinking: "Retrying request...")
            ),
        ]
        let retryDisplay = CascadeDisplayItem.buildDisplayItems(from: retryThinkingSteps)
        #expect(retryDisplay.count == 2)
        let retryGroup = try group(retryDisplay[1])
        #expect(retryGroup.meta.outcome == .completed)
        #expect(retryGroup.meta.hasActiveWork)
        let collapsedRows = CascadeTimelineRow.flatten(items: retryDisplay, expandedEvidenceGroupIds: [])
        if case .evidenceGroupHeader(_, let stepCount, let hasActiveStep, _, let currentStep, let isExpanded, _) = collapsedRows[1] {
            #expect(stepCount == 1)
            #expect(hasActiveStep)
            #expect(currentStep == nil)
            #expect(!isExpanded)
        } else {
            Issue.record("Expected evidenceGroupHeader row")
        }
        let expandedRows = CascadeTimelineRow.flatten(items: retryDisplay, expandedEvidenceGroupIds: [retryDisplay[1].id])
        #expect(expandedRows.contains { row in
            if case .evidenceStepRow(_, let step, _, _) = row { return step.stepIndex == 1 && step.isErrorMessageStep }
            return false
        })
    }

    @Test
    func aTurnThatEndsWithAQuestionKeepsIt() {
        // Answered or superseded: the turn is over, the question is its last message.
        #expect(folded("ucnck") == "u{c n c}k")
        #expect(folded("ucncd") == "u{c n c}d")
        #expect(folded("ucncku") == "u{c n c}ku")
        // Paused on it: the trailing turn is active and nothing moves.
        #expect(folded("ucnck", active: true) == "u(c)n(c)k")
        #expect(folded("ucncw", active: true) == "u(c)n(c)w")
    }

    @Test
    func aFailedOrStoppedTurnKeepsItsOutcome() throws {
        let failed = TurnFoldPolicy.fold(items("ucncncE"), isTrailingTurnActive: false)
        #expect(shape(failed, "ucncncE") == "u{c n c}n(c)E")
        #expect(try group(failed[1]).meta.outcome == .completed)
        #expect(try group(failed[3]).meta.outcome == .failed)

        let stopped = TurnFoldPolicy.fold(items("ucncnX"), isTrailingTurnActive: false)
        #expect(shape(stopped, "ucncnX") == "u{c n c}n(X)")
        #expect(try group(stopped.last).meta.outcome == .stopped)

        // Consecutive errors with no recovery at turn end keep the turn FAILED and leave errors visible.
        let doubleFailed = TurnFoldPolicy.fold(items("ucEE"), isTrailingTurnActive: false)
        #expect(shape(doubleFailed, "ucEE") == "u(c)EE")
        #expect(try group(doubleFailed[1]).meta.outcome == .failed)

        // A historical failed turn followed by a new user turn still keeps its FAILED outcome and error visible.
        let failedThenNextTurn = TurnFoldPolicy.fold(items("ucncncEua"), isTrailingTurnActive: false)
        #expect(shape(failedThenNextTurn, "ucncncEua") == "u{c n c}n(c)Eua")
        let failedLine = try group(failedThenNextTurn[3])
        #expect(failedLine.meta.outcome == .failed)
        #expect(failedLine.title().hasPrefix("Failed after "))
    }

    @Test
    func aPartlyLoadedTurnAtTheTopFoldsAndKeepsItsId() {
        let script = "ucncncca"
        let whole = TurnFoldPolicy.fold(items(script), isTrailingTurnActive: false)
        #expect(shape(whole, script) == "u{c n c n cc}a")
        let id = whole[1].id
        #expect(id == "\(cid)-turn-6")
        // Only the end of the turn is loaded; older pages arrive in any size.
        for from in 1...3 {
            let part = TurnFoldPolicy.fold(items(String(script.dropFirst(from)), from: from), isTrailingTurnActive: false)
            #expect(part.first?.id == id, "from \(from)")
        }
        #expect(shape(TurnFoldPolicy.fold(items("cca", from: 5), isTrailingTurnActive: false), "cca", from: 5) == "(cc)a")
        #expect(TurnFoldPolicy.turnKey(in: items("cca", from: 5), at: 1) == "head")
    }

    @Test
    func theRunningTurnIsLeftAlone() {
        #expect(folded("ucncaucncn", active: true) == "u{c n c}au(c)n(c)n")
        #expect(folded("ucno", active: true) == "u(c)n(o)")
        // Queued messages are no boundary: the turn in front of them is still the running one.
        #expect(folded("ucncnq", active: true) == "u(c)n(c)nq")
        #expect(folded("ucncnq") == "u{c n c}nq")
        // The next question makes the turn before it a finished one.
        #expect(folded("ucncnu", active: true) == "u{c n c}nu")
    }

    @Test
    func whatWasFoldedStaysFoldedWhenABackgroundTaskWakesTheAgent() {
        let first = "ucncn"
        let settled = TurnFoldPolicy.fold(items(first), isTrailingTurnActive: false)
        #expect(shape(settled, first) == "u{c n c}n")
        let through = TurnFoldPolicy.trailingTurnLastStepIndex(in: settled)
        #expect(through == 4)

        let woken = first + "cnco"
        let awake = TurnFoldPolicy.fold(items(woken), isTrailingTurnActive: true, foldedThroughStepIndex: through)
        #expect(shape(awake, woken) == "u{c n c}n(c)n(co)")
        #expect(Array(awake.prefix(settled.count)) == settled)

        let done = first + "cncca"
        let again = TurnFoldPolicy.fold(items(done), isTrailingTurnActive: false, foldedThroughStepIndex: through)
        #expect(shape(again, done) == "u{c n c n c n cc}a")

        // A group that grew past the point was still open then: it is not part of what had folded.
        #expect(folded("ucncncco", active: true, through: 5) == "u{c n c}n(cco)")
        #expect(folded("ucncco", active: true, through: 3) == "u(c)n(cco)")
        #expect(folded("ucncn", active: true, through: 0) == "u(c)n(c)n")
    }

    @Test
    func aHeldTurnWaits() {
        let script = "ucncaucnca"
        let all = items(script)
        let first = TurnFoldPolicy.turnKey(in: all, at: 2)
        let last = TurnFoldPolicy.trailingTurnKey(in: all)
        #expect(first == "\(cid)-0")
        #expect(last == "\(cid)-5")
        #expect(folded(script, held: [first]) == "u(c)n(c)au{c n c}a")
        #expect(folded(script, held: [last]) == "u{c n c}au(c)n(c)a")
        #expect(folded("cnca", held: [TurnFoldPolicy.headTurnKey]) == "(c)n(c)a")
        #expect(folded("ucncno", active: true, through: 4, held: ["\(cid)-0"]) == "u(c)n(c)n(o)")
    }

    @Test
    func turnKeysFollowTheQuestionThroughItsConfirmation() {
        var sent = step("u", 3)
        sent.localDisplayId = "local-1"
        sent.isOptimisticLocal = true
        var confirmed = step("u", 4)
        confirmed.localDisplayId = "local-1"
        #expect(TurnFoldPolicy.trailingTurnKey(in: [.single(sent)]) == "local-1")
        #expect(TurnFoldPolicy.trailingTurnKey(in: [.single(confirmed)]) == "local-1")
        #expect(TurnFoldPolicy.trailingTurnKey(in: []) == "head")
        #expect(TurnFoldPolicy.trailingTurnKey(in: items("uaq")) == "\(cid)-0")
        #expect(TurnFoldPolicy.trailingTurnLastStepIndex(in: items("uau")) == nil)
        #expect(TurnFoldPolicy.trailingTurnLastStepIndex(in: items("uaq")) == 1)
    }

    private func sharesStorage(_ a: [CascadeDisplayItem], _ b: [CascadeDisplayItem]) -> Bool {
        a.withUnsafeBufferPointer { x in b.withUnsafeBufferPointer { y in x.baseAddress == y.baseAddress && x.count == y.count } }
    }

    @Test
    func nothingToFoldReturnsTheSameStorage() {
        for script in ["", "u", "ua", "uca", "ucn", "uclca", "ucnlca", "nna", "ucnca"] {
            let raw = items(script)
            let result = TurnFoldPolicy.fold(raw, isTrailingTurnActive: script == "ucnca")
            #expect(sharesStorage(raw, result), "\(script)")
        }
        let raw = items("ucncauca")
        let folded = TurnFoldPolicy.fold(raw, isTrailingTurnActive: false)
        // Untouched items stay equal, single groups included; folding again changes nothing.
        #expect(Array(folded.suffix(3)) == Array(raw.suffix(3)))
        #expect(sharesStorage(folded, TurnFoldPolicy.fold(folded, isTrailingTurnActive: false)))
    }

    // MARK: - What the line says

    private func timed(_ kind: Character, _ index: Int, _ startSec: Double, _ seconds: Double) -> CascadeStep {
        var step = step(kind, index)
        step.createdAt = t0.addingTimeInterval(startSec)
        step.completedAt = t0.addingTimeInterval(startSec + seconds)
        return step
    }

    @Test
    func theLineAddsUpTheWorkAndNeverCountsFailures() throws {
        var steps = [step("u", 0), timed("c", 1, 10, 20), timed("c", 2, 30, 20), timed("x", 3, 50, 12), step("n", 4), timed("e", 5, 100, 48)]
        for i in 6...16 {
            steps.append(timed(i < 8 ? "x" : "c", i, 148 + Double(i - 6) * 30, i == 16 ? 0 : 30))
        }
        steps.append(step("a", 17))
        let raw = CascadeDisplayItem.buildDisplayItems(from: steps)
        #expect(try group(raw[1]).title() == "Worked for 52s · 3 commands")
        #expect(try group(raw[3]).title() == "Worked for 5m · 1 edit, 11 commands")

        let items = TurnFoldPolicy.fold(raw, isTrailingTurnActive: false)
        #expect(items.count == 3)
        let line = try group(items[1])
        #expect(line.id == "\(cid)-turn-16")
        #expect(line.title() == "Worked for 6m · 1 edit, 14 commands")
        #expect(line.title(isChinese: true) == "工作了 6 分钟 · 编辑 1 个文件，运行 14 条命令")
        #expect(line.meta.formatFoldTitle(durationSeconds: 360, isUnfinished: true) == "Worked for 6m so far · 1 edit, 14 commands")
        #expect(line.meta.formatFoldTitle(durationSeconds: 360, isUnfinished: true, isChinese: true) == "已工作 6 分钟 · 编辑 1 个文件，运行 14 条命令")
        #expect(line.meta.formatFoldTitle(durationSeconds: 36 * 60, isUnfinished: true) == "Worked for 36m so far · 1 edit, 14 commands")
        var supersededMeta = line.meta
        supersededMeta.hasActiveWork = true
        #expect(supersededMeta.formatFoldTitle(durationSeconds: 36 * 60, isUnfinished: false) == "Worked for 36m · 1 edit, 14 commands")
        #expect(line.title(.failed) == "Failed after 6m · 1 edit, 14 commands")
        #expect(line.meta.formatFoldTitle(resolvedOutcome: .failed, durationSeconds: 360, isUnfinished: true) == "Failed after 6m · 1 edit, 14 commands")
        #expect(line.title(.failed, isChinese: true) == "运行失败 · 用时 6 分钟 · 编辑 1 个文件，运行 14 条命令")
        #expect(line.meta.formatFoldFailedSuffix() == " · 3 failed")
        #expect(line.steps == steps.filter { $0.runCommand != nil || $0.codeAction != nil })
        #expect(line.meta.startedAt == t0.addingTimeInterval(10))
        #expect(line.meta.endedAt == t0.addingTimeInterval(448))
        #expect(items[1].firstStepIndex == 1)
        #expect(items[1].lastStepIndex == 16)

        let rows = CascadeTimelineRow.flatten(items: items, expandedEvidenceGroupIds: [line.id], initialExpandedStepLimit: 3)
        let work = rows.compactMap { row -> EvidenceWorkSummary? in
            if case .evidenceWorkRow(_, _, let summary, _, _) = row { return summary }
            return nil
        }
        #expect(work.map { $0.formatTitle() } == ["Ran 3 commands", "Edited 1 file, ran 11 commands"])
        #expect(work.map { $0.formatFailedSuffix() } == [" · 1 failed", " · 2 failed"])
        #expect(work[1].formatTitle(isChinese: true) == "编辑 1 个文件，运行 11 条命令")
        #expect(work[1].formatFailedSuffix(isChinese: true) == " · 2 项失败")
        // Header rows stay cheap to compare: the rows below hold the segments.
        guard case .evidenceGroupHeader(_, let stepCount, _, let metadata, _, _, _) = rows[1] else {
            Issue.record("Missing header")
            return
        }
        #expect(metadata.segments.isEmpty)
        #expect(stepCount == 15)
    }

    @Test
    func aFileEditedInTwoStretchesIsOneEdit() throws {
        let edit = step("e", 1)
        var again = edit
        again.stepIndex = 3
        let items = TurnFoldPolicy.fold(
            CascadeDisplayItem.buildDisplayItems(from: [step("u", 0), edit, step("n", 2), again, step("a", 4)]),
            isTrailingTurnActive: false
        )
        #expect(try group(items[1]).meta.filesChangedCount == 1)
    }

    @Test
    func workRowTitlesNameTheTwoBiggestKinds() {
        func row(edits: Int = 0, commands: Int = 0, reads: Int = 0, searches: Int = 0, subagents: Int = 0, other: Int = 0) -> EvidenceWorkSummary {
            EvidenceWorkSummary(edits: edits, commands: commands, reads: reads, searches: searches, subagents: subagents, failed: 0, otherTools: other)
        }
        for (row, en, zh) in [
            (row(edits: 1, commands: 2), "Edited 1 file, ran 2 commands", "编辑 1 个文件，运行 2 条命令"),
            (row(commands: 3), "Ran 3 commands", "运行 3 条命令"),
            (row(reads: 4), "Read 4 files", "读取 4 个文件"),
            (row(searches: 2), "Searched 2 times", "搜索 2 次"),
            (row(subagents: 2), "Ran 2 subagents", "运行 2 个子 Agent"),
            (row(edits: 2, commands: 1, reads: 9), "Edited 2 files, ran 1 command", "编辑 2 个文件，运行 1 条命令"),
            (row(commands: 1, reads: 2, searches: 5), "Ran 1 command, searched 5 times", "运行 1 条命令，搜索 5 次"),
            (row(reads: 1, searches: 1), "Read 1 file, searched 1 time", "读取 1 个文件，搜索 1 次"),
            (row(other: 3), "Used 3 tools", "使用 3 个工具"),
        ] {
            #expect(row.formatTitle() == en)
            #expect(row.formatTitle(isChinese: true) == zh)
            #expect(row.formatFailedSuffix() == nil)
        }
    }

    @Test
    func thePlanOpensWithTheLine() throws {
        let script = "upcnpcnca"
        let line = try group(TurnFoldPolicy.fold(items(script), isTrailingTurnActive: false)[1])
        #expect(line.meta.stepPlan?.steps.map(\.title) == ["Plan 4"])
        #expect(line.meta.stepPlan == CascadeDisplayItem.activeTurnStepPlan(in: items(script)))
        // A plan before the first note and no other work: one line, and it opens.
        let planOnly = TurnFoldPolicy.fold(items("upnpna"), isTrailingTurnActive: false)
        let bare = try group(planOnly[1])
        #expect(bare.id == "\(cid)-turn-2")
        #expect(bare.steps.isEmpty)
        let rows = CascadeTimelineRow.flatten(items: planOnly, expandedEvidenceGroupIds: [bare.id])
        #expect(rows.map(\.id) == [planOnly[0].id, bare.id, "\(cid)-turn-2-note-\(cid)-2", planOnly[2].id, planOnly[3].id])
        guard case .evidenceGroupHeader(_, let stepCount, _, _, _, _, _) = rows[1] else {
            Issue.record("Missing header")
            return
        }
        #expect(stepCount > 0)
    }

    // MARK: - The open line

    private func position(_ row: CascadeTimelineRow) -> EvidenceRowPosition? {
        switch row {
        case .evidenceNoteRow(_, _, let position), .evidenceWorkRow(_, _, _, _, let position), .evidenceStepRow(_, _, let position, _):
            return position
        default:
            return nil
        }
    }

    @Test
    func theOpenLineShowsNotesAndWorkInOrder() {
        let script = "unrneccnxxccncca"
        let items = TurnFoldPolicy.fold(items(script), isTrailingTurnActive: false)
        let id = items[1].id
        #expect(CascadeTimelineRow.flatten(items: items, expandedEvidenceGroupIds: []).count == 3)

        let rows = CascadeTimelineRow.flatten(items: items, expandedEvidenceGroupIds: [id], initialExpandedStepLimit: 3)
        #expect(rows.map(\.id) == [
            items[0].id, id,
            "\(id)-note-\(cid)-1", "\(id)-step-\(cid)-2",
            "\(id)-note-\(cid)-3", "work-\(cid)-4",
            "\(id)-note-\(cid)-7", "work-\(cid)-8",
            "\(id)-note-\(cid)-12", "work-\(cid)-13",
            items[2].id,
        ])
        #expect(position(rows[2]) == .first)
        #expect(position(rows[7]) == .middle)
        #expect(position(rows[9]) == .last)
        guard case .evidenceWorkRow(_, _, let summary, false, _) = rows[7] else {
            Issue.record("Missing work row")
            return
        }
        #expect(summary.failed == 2)
        #expect(Set(rows.map(\.id)).count == rows.count)
    }

    @Test
    func aStretchOfWorkOpensAndPagesOnItsOwn() {
        let script = "ucn" + String(repeating: "c", count: 40) + "a"
        let items = TurnFoldPolicy.fold(items(script), isTrailingTurnActive: false)
        let id = items[1].id
        let key = "work-\(cid)-3"
        func rows(_ extra: Int, open: Bool = true) -> [CascadeTimelineRow] {
            CascadeTimelineRow.flatten(
                items: items,
                expandedEvidenceGroupIds: open ? [id, key] : [id],
                additionalEvidenceStepsByGroup: [key: extra],
                initialExpandedStepLimit: 3
            )
        }
        func remaining(_ row: CascadeTimelineRow) -> Int? {
            if case .evidenceShowMoreRow(key, let count, _) = row { return count }
            return nil
        }
        let closed = rows(0, open: false)
        #expect(closed.count == 6)
        guard case .evidenceWorkRow(_, _, _, false, _) = closed[4] else {
            Issue.record("The stretch starts closed")
            return
        }

        let open = rows(0)
        guard case .evidenceWorkRow(_, _, _, true, _) = open[4] else {
            Issue.record("The stretch is open")
            return
        }
        #expect(remaining(open[5]) == 37)
        #expect(open[6...8].map { row -> Int? in
            if case .evidenceStepRow(_, let step, _, _) = row { return step.stepIndex }
            return nil
        } == [40, 41, 42])
        #expect(position(open[8]) == .last)

        #expect(remaining(rows(30)[5]) == 7)
        #expect(rows(60).count == 6 + 40)
    }

    @Test
    func aPlainGroupFlattensAsBefore() {
        let raw = items("urrca")
        let id = raw[1].id
        let rows = CascadeTimelineRow.flatten(items: TurnFoldPolicy.fold(raw, isTrailingTurnActive: false), expandedEvidenceGroupIds: [id])
        #expect(rows == CascadeTimelineRow.flatten(items: raw, expandedEvidenceGroupIds: [id]))
        #expect(rows.contains { if case .toolGroup = $0 { return true } else { return false } })
    }

    @Test
    func aStepInsideTheLineIsFound() {
        let script = "ucnccna"
        let items = TurnFoldPolicy.fold(items(script), isTrailingTurnActive: false)
        #expect(shape(items, script) == "u{c n cc}na")
        let id = items[1].id
        let key = "work-\(cid)-3"
        func row(_ index: Int, _ open: Set<String> = []) -> String? {
            CascadeTimelineRow.rowId(forStepIndex: index, in: items, expandedEvidenceGroupIds: open)
        }
        #expect(row(2) == id)
        #expect(row(4) == id)
        #expect(row(2, [id]) == "\(id)-note-\(cid)-2")
        #expect(row(1, [id]) == "\(id)-step-\(cid)-1")
        #expect(row(4, [id]) == key)
        #expect(row(4, [id, key]) == "\(id)-step-\(cid)-4")
        #expect(row(6) == items[3].id)
        #expect(row(99) == nil)
        // Each answer is a row that flatten really draws.
        for open in [Set<String>(), [id], [id, key]] {
            let drawn = Set(CascadeTimelineRow.flatten(items: items, expandedEvidenceGroupIds: open).map(\.id))
            for index in 0..<script.count {
                #expect(row(index, open).map(drawn.contains) == true, "\(index) \(open)")
            }
        }
    }

    // MARK: - Everything else that reads display items

    @Test
    func anyConversationKeepsItsStepsOrderFootersAndIds() throws {
        let letters = Array("uuccxernnnnalqdkEitpsm")
        var seed: Int64 = 20_261_222
        func next(_ bound: Int) -> Int {
            seed = (seed &* 1_103_515_245 &+ 12_345) & 0x7fff_ffff
            return Int((seed >> 8) % Int64(bound))
        }
        for _ in 0..<400 {
            var script = ""
            for _ in 0..<(4 + next(36)) { script.append(letters[next(letters.count)]) }
            let raw = items(script)
            for active in [false, true] {
                let folded = TurnFoldPolicy.fold(raw, isTrailingTurnActive: active)
                #expect(allSteps(raw) == allSteps(folded), "\(script)")
                // A turn cut off in the middle of its last message has no completed answer to put the footer under.
                let everyAnswerIsComplete = !script.split(separator: "u").contains { turn in
                    turn.last { "naldmk".contains($0) }.map { "mk".contains($0) } ?? false
                }
                if everyAnswerIsComplete {
                    #expect(
                        CascadeDisplayItem.assistantFooterEligibleStepIds(in: raw, isSessionStreaming: active)
                            == CascadeDisplayItem.assistantFooterEligibleStepIds(in: folded, isSessionStreaming: active),
                        "\(script)"
                    )
                }
                #expect(CascadeDisplayItem.activeTurnStepPlan(in: raw) == CascadeDisplayItem.activeTurnStepPlan(in: folded), "\(script)")
                #expect(CascadeDisplayItem.activeTurnLatestFocus(in: raw) == CascadeDisplayItem.activeTurnLatestFocus(in: folded), "\(script)")
                #expect(sharesStorage(folded, TurnFoldPolicy.fold(folded, isTrailingTurnActive: active)), "\(script)")
                let open = Set(folded.map(\.id))
                #expect(open.count == folded.count, "\(script)")
                let ids = CascadeTimelineRow.flatten(items: folded, expandedEvidenceGroupIds: open).map(\.id)
                #expect(Set(ids).count == ids.count, "\(script)")
            }
            // What had folded when the turn settled is still folded when the agent goes on.
            let cut = 1 + next(script.count)
            let before = TurnFoldPolicy.fold(items(String(script.prefix(cut))), isTrailingTurnActive: false)
            if let through = TurnFoldPolicy.trailingTurnLastStepIndex(in: before), !script.dropFirst(cut).contains("u") {
                let awake = TurnFoldPolicy.fold(raw, isTrailingTurnActive: true, foldedThroughStepIndex: through)
                let awakeIds = Set(awake.map(\.id))
                for item in before where item.id.contains("-turn-") {
                    #expect(awakeIds.contains(item.id), "\(script) | \(cut)")
                }
                // Folding what is folded in part gives the same as folding from the start.
                #expect(
                    TurnFoldPolicy.fold(raw, isTrailingTurnActive: false) == TurnFoldPolicy.fold(awake, isTrailingTurnActive: false),
                    "\(script)"
                )
            }
        }
    }

    private func allSteps(_ items: [CascadeDisplayItem]) -> [Int] {
        items.flatMap { item -> [Int] in
            switch item {
            case .single(let step):
                return [step.stepIndex]
            case .evidenceGroup(_, let steps, let metadata):
                guard !metadata.segments.isEmpty else { return steps.map(\.stepIndex) }
                var all: [Int] = []
                var work: [CascadeStep] = []
                for segment in metadata.segments {
                    switch segment {
                    case .note(let step):
                        all.append(step.stepIndex)
                    case .work(let stretch):
                        all += stretch.map(\.stepIndex)
                        work += stretch
                    }
                }
                #expect(work == steps)
                #expect(all.count != work.count)
                return all
            }
        }
    }

    @Test
    func theClockOfAWokenTurnCountsFromItsLastWork() {
        let woken = TurnFoldPolicy.fold(items("ucnca"), isTrailingTurnActive: true, foldedThroughStepIndex: 4)
        #expect(CascadeDisplayItem.activeTurnStartedAt(in: woken) == CascadeDisplayItem.activeTurnStartedAt(in: items("ucnca")))
    }

    /// iOS only: the timeline check that decides whether a projection must be rebuilt.
    @Test
    func aLineWithANoteHoldsReadableText() {
        let items = TurnFoldPolicy.fold(items("ucnca"), isTrailingTurnActive: false)
        #expect(CascadeTimelineCompleteness.displayItemHasReadableBody(items[1]))
        #expect(!CascadeTimelineCompleteness.displayItemHasReadableBody(self.items("uca")[1]))
    }
}
