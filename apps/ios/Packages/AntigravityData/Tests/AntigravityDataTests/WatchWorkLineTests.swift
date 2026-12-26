import Foundation
import Testing
@testable import AntigravityData

/// The work between two messages, in one line and the step it ended with.
@Suite("Watch work lines")
struct WatchWorkLineTests {
    private static let start = Date(timeIntervalSince1970: 1_790_000_000)

    private static func user(_ index: Int, _ text: String = "Go on") -> CascadeStep {
        CascadeStep(cascadeId: "c", stepIndex: index, type: .userInput, status: .done, createdAt: start, userInput: text)
    }

    private static func reply(_ index: Int, _ text: String, status: CortexStepStatus = .done) -> CascadeStep {
        CascadeStep(
            cascadeId: "c", stepIndex: index, type: .plannerResponse, status: status, createdAt: start,
            plannerResponse: PlannerResponsePayload(response: text)
        )
    }

    private static func command(
        _ index: Int, _ line: String, exit: Int? = 0, seconds: Int = 1, status: CortexStepStatus = .done
    ) -> CascadeStep {
        CascadeStep(
            cascadeId: "c", stepIndex: index, type: .runCommand, status: status, createdAt: start,
            runCommand: RunCommandPayload(
                commandId: "c\(index)", commandLine: line, proposedCommandLine: line, cwd: "/w",
                exitCode: exit, durationMs: seconds * 1000
            )
        )
    }

    private static func edit(_ index: Int, _ path: String) -> CascadeStep {
        CascadeStep(
            cascadeId: "c", stepIndex: index, type: .codeAction, status: .done, createdAt: start,
            codeAction: CodeActionPayload(targetFileUri: path, description: "", additions: 1, deletions: 0)
        )
    }

    private func page(_ steps: [CascadeStep], working: Bool = false) throws -> WatchTranscriptPage {
        var projector = WatchTranscriptProjector()
        projector.isWorking = working
        projector.isLastTurnOpen = working
        return try #require(projector.page(in: steps, before: nil))
    }

    @Test("Work stands before the reply it led to, and is no message of its own")
    func workBeforeReply() throws {
        let page = try page([
            Self.user(0), Self.command(1, "go vet", seconds: 9), Self.command(2, "go test ./ratelimit", exit: 1, seconds: 30),
            Self.reply(3, "Burst limits are in."),
        ])

        #expect(page.messages.map(\.text) == ["Go on", "Burst limits are in."])
        let work = try #require(page.messages.last?.work)
        #expect(work.seconds == 39)
        #expect(work.failedCount == 1)
        #expect(work.most == WatchWorkCount(kind: .commands, count: 2))
        #expect(work.lastStep?.text.contains("go test ./ratelimit") == true)
        #expect(work.lastStep?.glyph == .command)
        #expect(work.lastStep?.isFailed == true)
        #expect(page.messages.first?.work == nil)
        #expect(page.trailingWork == nil)
    }

    @Test("The kind there was most of is named")
    func countsMost() throws {
        let page = try page([
            Self.user(0), Self.command(1, "go vet"), Self.edit(2, "/w/config.yaml"), Self.edit(3, "/w/limiter.go"),
            Self.reply(4, "Done."),
        ])
        #expect(page.messages.last?.work?.most == WatchWorkCount(kind: .edits, count: 2))
        #expect(page.messages.last?.work?.lastStep?.glyph == .edit)
    }

    @Test("Short remarks fold into the work, as on the iPhone")
    func foldsRemarks() throws {
        let page = try page([
            Self.user(0), Self.reply(1, "Let me look."), Self.command(2, "go vet", seconds: 4),
            Self.reply(3, "Now the tests."), Self.command(4, "go test", seconds: 5), Self.reply(5, "All 48 tests pass."),
        ])
        #expect(page.messages.last?.text == "All 48 tests pass.")
        #expect(!page.messages.map(\.text).contains("Now the tests."))
        #expect(page.messages.last?.work?.most == WatchWorkCount(kind: .commands, count: 2))
    }

    @Test("What runs now is a live step, not finished work")
    func liveStep() throws {
        let page = try page(
            [Self.user(0), Self.command(1, "go vet"), Self.command(2, "make load", exit: nil, status: .inProgress)],
            working: true
        )
        #expect(page.liveStep?.text.contains("make load") == true)
        #expect(page.trailingWork == nil)
        #expect(page.messages.count == 1)
    }

    @Test("Work after the last message is kept")
    func trailingWork() throws {
        let page = try page([Self.user(0), Self.command(1, "go vet", seconds: 3)])
        #expect(page.trailingWork?.seconds == 3)
        #expect(page.liveStep == nil)
    }

    @Test("A turn that ended with an error says so")
    func failedTurn() throws {
        let error = CascadeStep(
            cascadeId: "c", stepIndex: 2, type: .errorMessage, status: .error, createdAt: Self.start,
            errorMessage: ErrorMessagePayload(message: "The model is overloaded")
        )
        let page = try page([Self.user(0), Self.command(1, "go vet", seconds: 12), error])
        #expect(page.trailingWork?.outcome == .failed)
        #expect(page.trailingWork?.problem?.isEmpty == false)
        #expect(page.trailingWork?.seconds == 12)
    }

    @Test("A denied command stays as a line of what the person did")
    func deniedCommand() throws {
        var denied = Self.command(1, "git push", exit: nil, status: .cancelled)
        denied.requestedInteraction = RequestedInteraction(
            kind: .runCommand, runCommand: RunCommandInteractionSpec(proposedCommandLine: "git push", cwd: "/w")
        )
        let page = try page([Self.user(0), denied, Self.reply(2, "I left it on the branch.")])
        #expect(page.messages.last?.work?.ask == WatchSettledAsk(isAllowed: false, what: "git push", at: Self.start))
    }

    @Test("Steps without a time have none on the Watch either")
    func unmeasured() throws {
        let step = CascadeStep(
            cascadeId: "c", stepIndex: 1, type: .codeAction, status: .done, createdAt: Date(timeIntervalSince1970: 0),
            codeAction: CodeActionPayload(targetFileUri: "/w/a.go", description: "", additions: 1, deletions: 0)
        )
        let page = try page([Self.user(0), step, Self.reply(2, "Done.")])
        #expect(page.messages.last?.work?.seconds == nil)
        #expect(page.messages.last?.work?.most == WatchWorkCount(kind: .edits, count: 1))
    }

    @Test("Work a page boundary cut in two becomes one line")
    func joinsWork() {
        let first = WatchWorkLine(
            seconds: 20, failedCount: 1, most: WatchWorkCount(kind: .commands, count: 2),
            lastStep: WatchStepLine(text: "Ran go vet", glyph: .command)
        )
        let second = WatchWorkLine(
            seconds: 5, most: WatchWorkCount(kind: .edits, count: 3), lastStep: WatchStepLine(text: "Edited a.go", glyph: .edit)
        )
        let both = first.joined(with: second)
        #expect(both.seconds == 25)
        #expect(both.failedCount == 1)
        #expect(both.most == WatchWorkCount(kind: .edits, count: 3))
        #expect(both.lastStep?.text == "Edited a.go")
    }

    @Test("Messages are ten to a page however much work is between them")
    func workIsNoMessage() throws {
        let steps = (0..<30).flatMap { turn -> [CascadeStep] in
            let at = turn * 4
            return [
                Self.user(at, "Q\(turn)"), Self.command(at + 1, "go vet"), Self.edit(at + 2, "/w/a.go"),
                Self.reply(at + 3, "A\(turn)"),
            ]
        }
        let latest = try page(steps)
        #expect(latest.messages.count == 10)
        #expect(latest.messages.first?.text == "Q25")
        #expect(latest.window == WatchHistoryWindow(startStepIndex: 100, endStepIndexExclusive: 120))
        let earlier = try #require(WatchTranscriptProjector().page(in: steps, before: latest.window.startStepIndex))
        #expect(earlier.messages.last?.text == "A24")
        #expect(earlier.messages.last?.work != nil)
        #expect(earlier.trailingWork == nil)
    }
}

@Suite("Watch replies")
struct WatchReplyProjectorTests {
    private func reply(_ markdown: String, max: Int = 800) -> WatchReplyProjector.Reply {
        WatchReplyProjector.reply(from: markdown, maxCharacters: max)
    }

    @Test("Plain words and simple marks come through as they are", arguments: [
        "The limiter is merged and `main` is up to date.",
        "First line\nSecond line",
        "**What changed**",
        "# What changed\n\nIt works.",
        "- One\n- Two\n    - Two and a half",
        "1. Run the load test\n2. Raise the limit",
        "- [x] Done\n- [ ] Open",
    ])
    func keepsWords(markdown: String) {
        #expect(reply(markdown) == WatchReplyProjector.Reply(text: markdown))
    }

    @Test("A path is its last part")
    func shortensPaths() {
        #expect(reply("Look at `/w/app/ratelimit/limiter.go`.").text == "Look at `limiter.go`.")
        #expect(reply("See [the limiter](file:///w/app/limiter.go#L42).").text == "See the limiter.")
        #expect(reply("See [limiter.go](file:///w/app/limiter.go#L42).").text == "See `limiter.go:42`.")
        #expect(reply("Served as application/json.").text == "Served as application/json.")
    }

    @Test("A link is its words, a bare address its site")
    func links() {
        #expect(reply("Read [the guide](https://example.com/a/b).").text == "Read the guide.")
        #expect(reply("Read [https://example.com/a/b](https://example.com/a/b).").text == "Read example.com.")
    }

    @Test("What the Watch can't draw is a row where it stood")
    func rows() {
        let shown = reply("Before\n\n```go\na := 1\nb := 2\n```\n\n| A | B |\n|---|---|\n| 1 | 2 |\n\nAfter")
        #expect(shown.text == "Before\n\n\u{FFFC}\n\n\u{FFFC}\n\nAfter")
        #expect(shown.rows == [
            WatchReplyRow(kind: .code, name: "Go", lineCount: 2),
            WatchReplyRow(kind: .table, columnCount: 2, rowCount: 1),
        ])
        #expect(!shown.isTruncated)
    }

    @Test("Front matter and dividers are left out")
    func leftOut() {
        #expect(reply("---\ntitle: x\n---\n\nHello\n\n---\n\nBye").text == "Hello\n\nBye")
    }

    @Test("A long reply ends after a whole block")
    func cutsAtBlock() {
        let paragraph = String(repeating: "word ", count: 60).trimmingCharacters(in: .whitespaces)
        let shown = reply([paragraph, paragraph, paragraph].joined(separator: "\n\n"), max: 700)
        #expect(shown.isTruncated)
        #expect(shown.text == [paragraph, paragraph].joined(separator: "\n\n"))
    }

    @Test("One endless block is cut at a word, with its marks closed")
    func cutsInsideBlock() {
        let shown = reply("**" + String(repeating: "word ", count: 400).trimmingCharacters(in: .whitespaces) + "**", max: 100)
        #expect(shown.isTruncated)
        #expect(shown.text.count <= 101)
        #expect(shown.text.hasPrefix("**word"))
        #expect(shown.text.hasSuffix("word…**"))
    }

    @Test("Words are counted, in Chinese by character")
    func countsWords() {
        #expect(WatchTranscriptProjector.wordCount(of: "It doesn't re-run the tests.") == 5)
        #expect(WatchTranscriptProjector.wordCount(of: "限流已经合并 main") == 7)
    }
}

@Suite("Watch files")
struct WatchFileProjectorTests {
    private func artifact(_ path: String, _ kind: ArtifactKind, minutesAgo: Double) -> ArtifactSnapshot {
        ArtifactSnapshot(
            artifactPath: path, title: "", summary: "", kind: kind, content: "",
            updatedAt: Date(timeIntervalSince1970: 1_790_000_000 - minutesAgo * 60)
        )
    }

    @Test("The three newest, the changes among them, and how many more")
    func newestThree() throws {
        let files = try #require(WatchFileProjector.files(
            from: [
                artifact("/a/old.pdf", .pdfDocument, minutesAgo: 9),
                artifact("/a/walkthrough.md", .walkthrough, minutesAgo: 1),
                artifact("/a/coverage.html", .generativeUIHTML, minutesAgo: 2),
                artifact("/a/plan.md", .implementationPlan, minutesAgo: 5),
            ],
            changes: WatchFileCard(path: "", name: "", kind: .changes, fileCount: 3, additions: 40, deletions: 6)
        ))
        #expect(files.cards.map(\.kind) == [.markdown, .html, .changes])
        #expect(files.cards.first?.role == .walkthrough)
        #expect(files.cards[1].name == "coverage.html")
        #expect(files.moreCount == 2)
        #expect(files.failure == nil)
    }

    @Test("Nothing made is nothing, a failed read is a failed read")
    func failureIsNotEmpty() {
        #expect(WatchFileProjector.files(from: [], changes: nil) == nil)
        #expect(WatchFileProjector.files(from: [], changes: nil, failure: .signInRequired)?.failure == .signInRequired)
    }

    @Test("The kind comes from the file")
    func kinds() {
        #expect(WatchFileProjector.card(path: "/w/batch.go", title: nil).detail == "Go")
        #expect(WatchFileProjector.card(path: "/w/data.parquet", title: nil).detail == "PARQUET")
        #expect(WatchFileProjector.card(path: "/w/data.parquet", title: nil).kind == .other)
        #expect(WatchFileProjector.card(path: "/w/run.ipynb", title: nil).kind == .notebook)
        #expect(WatchFileProjector.card(path: "/w/brand.pdf", title: nil).kind == .pdf)
        #expect(WatchFileProjector.languageName("python") == "Python")
        #expect(WatchFileProjector.languageName("") == nil)
    }
}

@Suite("Watch conversation words")
struct WatchConversationTextTests {
    @Test("A work line says how long, and what went wrong or what there was most of")
    func workTitle() {
        let failed = WatchWorkLine(seconds: 39, failedCount: 1, most: WatchWorkCount(kind: .commands, count: 4))
        #expect(failed.title(.english) == WatchWorkTitle(text: "Worked 39s", detail: "1 failed", isDetailFailed: true))
        let edits = WatchWorkLine(seconds: 18, most: WatchWorkCount(kind: .edits, count: 2))
        #expect(edits.title(.english) == WatchWorkTitle(text: "Worked 18s", detail: "2 edits"))
        #expect(edits.title(.zhHans)?.detail == "2 处编辑")
        #expect(WatchWorkLine(most: WatchWorkCount(kind: .searches, count: 1)).title(.english)?.text == "1 search")
        #expect(WatchWorkLine().title(.english) == nil)
        #expect(WatchWorkLine(outcome: .stopped, seconds: 12).title(.english)?.text == "Stopped after 12s")
        #expect(WatchWorkLine(outcome: .stopped).title(.english)?.text == "Stopped")
        #expect(WatchWorkLine(outcome: .failed, seconds: 12).title(.english) == WatchWorkTitle(text: "Failed after 12s", isFailed: true))
        #expect(WatchPlanProgress(done: 3, total: 5).words(.english) == "3 of 5 done")
        #expect(WatchPlanProgress(done: 3, total: 5).words(.zhHans) == "已完成 3/5")
    }

    @Test("A card says the name and the kind")
    func cards() {
        #expect(WatchFileCard(path: "/w/p.md", name: "", kind: .markdown, role: .walkthrough).text(.english)
            == WatchCardText(name: "Walkthrough", kind: "Markdown"))
        #expect(WatchFileCard(path: "", name: "", kind: .changes, fileCount: 3, additions: 40, deletions: 6).text(.english)
            == WatchCardText(name: "3 files changed", additions: 40, deletions: 6))
        #expect(WatchFileCard(path: "", name: "", kind: .image, fileCount: 2).text(.english) == WatchCardText(name: "2 images"))
        #expect(WatchFileCard(path: "", name: "", kind: .image, fileCount: 1).text(.english) == WatchCardText(name: "Image"))
        #expect(WatchReplyRow(kind: .code, name: "Go", lineCount: 24).text(.english)
            == WatchCardText(name: "Code block", kind: "Go · 24 lines"))
        #expect(WatchReplyRow(kind: .table, columnCount: 3, rowCount: 8).text(.english)
            == WatchCardText(name: "Table", kind: "3 columns · 8 rows"))
        #expect(WatchCardText.fullReply(words: 1240, .english) == WatchCardText(name: "Full reply", kind: "1,240 words"))
        #expect(WatchCardText.ownText(firstLine: "Limiter notes", lines: 214, .english).kind == "Text · 214 lines")
    }

    @Test("What waits is named")
    func needs() {
        #expect(WatchNeed(kind: .approval).words(.english) == "Needs approval")
        #expect(WatchNeed(kind: .plan).words(.english) == "Plan to review")
        #expect(WatchNeed(kind: .question).words(.english) == "Question")
        #expect(WatchNeed(kind: .question, count: 3).words(.english) == "3 questions")
        #expect(WatchNeed(kind: .subagents, count: 1).words(.english) == "1 subagent blocked")
        #expect(WatchNeed(kind: .onComputer).words(.english) == "Needs you")
    }
}
