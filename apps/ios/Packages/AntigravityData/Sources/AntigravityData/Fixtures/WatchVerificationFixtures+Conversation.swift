import Foundation

/// How a conversation of the boards behaves once it is open: `--watch-scene chat-history`.
public struct WatchSampleConversation: Sendable {
    public enum Place: String, Sendable {
        /// Where the page opens by itself.
        case latest
        case start
        case end
    }

    public enum Earlier: Sendable, Equatable {
        case pages
        /// The ring stays.
        case never
        case fails
    }

    /// `nil` when neither the Watch nor the iPhone has it.
    public var latest: WatchSessionSnapshot?
    /// Pages above, the newest first.
    public var pages: [WatchSessionSnapshot] = []
    public var earlier: Earlier = .pages
    public var place: Place = .latest
    /// Arrives while the reader is further up.
    public var news: WatchSessionSnapshot?
    /// Asking the iPhone ends like this.
    public var failure: WatchDetailFailure = .temporary
    public var link: WatchLinkState?
    /// Was tapped, and says where it opens.
    public var isCardTold = false
    public var answered: WatchQuestionAnswer?
    public var waiting: [WatchLocalQueuedMessage] = []

    init(_ latest: WatchSessionSnapshot?) { self.latest = latest }
}

public extension WatchVerificationFixtures {
    static let missingCascadeId = "cas-not-on-this-watch"

    /// The boards of conversations and questions, by their names: `chat-ask`, `question`.
    static func conversationScene(named name: String, now: Date) -> WatchSampleScene? {
        if name == "flow-motion" { return flowScene(now: now) }
        guard let sample = sampleConversation(named: name, now: now) else { return nil }
        var snapshot = WatchVerificationFixtures.sample(["fix"], on: "macbook-pro", minutesOld: sample.link == nil ? 0 : 8, now: now)
        if let latest = sample.latest {
            snapshot.sessions = [latest] + snapshot.sessions.filter { $0.cascadeId != latest.cascadeId }
        }
        var scene = WatchSampleScene(
            snapshot: snapshot, page: .chat(cascadeId: sample.latest?.cascadeId ?? missingCascadeId), link: sample.link
        )
        scene.waiting = sample.waiting
        return scene
    }

    /// Home, and behind its first row the conversation that waits: to walk in, answer and come back.
    private static func flowScene(now: Date) -> WatchSampleScene? {
        guard let asking = sampleConversation(named: "chat-ask", now: now)?.latest else { return nil }
        var snapshot = sample(["add", "fix"], on: "macbook-pro", now: now)
        for index in snapshot.sessions.indices where snapshot.sessions[index].cascadeId == asking.cascadeId {
            snapshot.sessions[index].recentMessages = asking.recentMessages
            snapshot.sessions[index].historyWindow = asking.historyWindow
        }
        return WatchSampleScene(snapshot: snapshot)
    }

    static func sampleConversation(named name: String, now: Date = Date()) -> WatchSampleConversation? {
        chatScene(named: name, now: now)
            ?? askingScene(named: name, now: now)
            ?? questionScene(named: name, now: now)
            ?? textScene(named: name, now: now)
            ?? troubleScene(named: name, now: now)
    }

    // MARK: - Reading

    private static func chatScene(named name: String, now: Date) -> WatchSampleConversation? {
        switch name {
        case "chat":
            var chat = limiter([reply(burstLimits, limiterWork, at: 40)], .running)
            chat.liveStep = WatchStepLine(text: "Running load test…", glyph: .command)
            return WatchSampleConversation(chat)
        case "chat-latest":
            return WatchSampleConversation(limiter([reply(merged, limiterWork, at: 40)], .done))
        case "chat-told", "chat-full-reply":
            var long = reply(longReply, limiterWork, at: 40)
            long.isTruncated = true
            long.wordCount = 1240
            var sample = WatchSampleConversation(limiter([long], .done))
            sample.place = .end
            sample.isCardTold = name == "chat-told"
            return sample
        case "chat-history":
            var sample = WatchSampleConversation(limiter(configTurn + [reply(merged, limiterWork, at: 40)], .done))
            sample.place = .start
            return sample
        case "chat-loading", "chat-earlier-fails", "chat-earlier-no-iphone":
            var sample = WatchSampleConversation(limiter(configTurn + [reply(merged, limiterWork, at: 40)], .done, start: 20))
            sample.place = .start
            sample.earlier = name == "chat-earlier-fails" ? .fails : .never
            sample.link = name == "chat-earlier-no-iphone" ? .phoneUnreachable : nil
            return sample
        case "chat-new":
            var sample = WatchSampleConversation(limiter(configTurn, .running))
            sample.place = .start
            sample.news = limiter(configTurn + [
                own("Run the load test too", at: 38),
                reply(merged, limiterWork, at: 40),
            ], .done)
            return sample
        case "chat-motion":
            var sample = WatchSampleConversation(limiter(configTurn + [reply(merged, limiterWork, at: 40)], .done, start: 20))
            sample.pages = [limiter([
                own("Limit each client", at: 2),
                reply("I will add a token bucket for each client.", readWork, at: 12),
            ], .done, end: 20)]
            return sample
        default:
            return nil
        }
    }

    // MARK: - Waiting for you

    private static func askingScene(named name: String, now: Date) -> WatchSampleConversation? {
        func since(_ minutes: Double) -> Date { now.addingTimeInterval(-minutes * 60 - 5) }
        func asking(_ words: String, _ need: WatchNeed) -> WatchSessionSnapshot {
            var chat = limiter([reply(words, limiterWork, at: 40)], .waitingApproval)
            chat.need = need
            return chat
        }
        switch name {
        case "chat-ask":
            var chat = asking("Tests pass. The load test needs your OK.", WatchNeed(kind: .approval, since: since(3)))
            chat.pendingApproval = makePendingApproval()
            return WatchSampleConversation(chat)
        case "chat-subagent":
            var chat = asking("The reviewer wants to run the load test.", WatchNeed(kind: .subagents, count: 1, since: since(2)))
            chat.pendingApproval = makePendingApproval()
            return WatchSampleConversation(chat)
        case "chat-computer":
            var chat = limiter([], .waitingApproval)
            chat.need = WatchNeed(kind: .onComputer, since: since(2))
            return WatchSampleConversation(chat)
        case "chat-plan":
            var chat = conversation(darkModeCascadeId, "Retry budget", [reply("A budget per client, then backoff.", nil, at: 8)], .waitingApproval)
            chat.need = WatchNeed(kind: .plan)
            chat.files = WatchFileList(cards: [WatchFileCard(path: "/w/plan.md", name: "plan.md", kind: .markdown, role: .plan)])
            return WatchSampleConversation(chat)
        case "chat-allowed":
            var allowed = WatchWorkLine()
            allowed.ask = WatchSettledAsk(isAllowed: true, what: "go test", at: since(5))
            var denied = WatchWorkLine()
            denied.ask = WatchSettledAsk(isAllowed: false, what: "git push", at: since(2))
            return WatchSampleConversation(limiter([
                reply("48 tests pass.", allowed, at: 30), reply("I will keep the branch local.", denied, at: 40),
            ], .done))
        default:
            return nil
        }
    }

    // MARK: - Questions

    private static func questionScene(named name: String, now: Date) -> WatchSampleConversation? {
        let limits = [
            WatchQuestionOption(answer: "1,000 a second (Recommended)", title: "1,000 a second", isRecommended: true),
            WatchQuestionOption(answer: "200 a second", title: "200 a second"),
            WatchQuestionOption(answer: "No limit", title: "No limit"),
        ]
        func question(
            _ options: [WatchQuestionOption], _ text: String = "Which limit for staging?", of count: Int? = nil,
            isMultiSelect: Bool = false, questions: Int = 1
        ) -> WatchQuestion {
            WatchQuestion(
                requestId: "sample-question", stepIndex: 42, text: text, options: options, optionCount: count,
                isMultiSelect: isMultiSelect, questionCount: questions, askedAt: now.addingTimeInterval(-65)
            )
        }
        let shown: WatchQuestion
        switch name {
        case "question", "question-answered", "question-no-iphone": shown = question(limits)
        case "question-own-words": shown = question([], "What should the error say?")
        case "question-pick-several": shown = question([], "Which services need a limit?", of: 6, isMultiSelect: true)
        case "question-several": shown = question([], of: 3, questions: 3)
        default: return nil
        }
        var chat = limiter([], .waitingApproval)
        chat.question = shown
        chat.need = WatchNeed(kind: .question, count: shown.questionCount, since: shown.askedAt)
        var sample = WatchSampleConversation(chat)
        if name == "question-no-iphone" { sample.link = .phoneUnreachable }
        if name == "question-answered" {
            sample.answered = WatchQuestionAnswer(question: shown, option: limits[0], isAnswered: true)
        }
        return sample
    }

    // MARK: - What a message can hold

    private static func textScene(named name: String, now: Date) -> WatchSampleConversation? {
        switch name {
        case "chat-done", "chat-done-no-iphone":
            var chat = conversation(
                failedCascadeId, "Fix flaky test",
                [reply("The clock race is gone. 200 runs pass.", work(124, "Ran go test -race", .command), at: 40)], .done
            )
            chat.files = madeFiles
            var sample = WatchSampleConversation(chat)
            sample.link = name == "chat-done" ? nil : .phoneUnreachable
            return sample
        case "chat-more-files":
            var chat = limiter([reply("The batch job is its own file.", work(39, "Edited batch.go", .edit), at: 40)], .done)
            chat.files = WatchFileList(cards: [
                WatchFileCard(path: "/w/batch.go", name: "batch.go", kind: .code, detail: "Go"),
                WatchFileCard(path: "/w/spec.docx", name: "spec.docx", kind: .document, detail: "Word"),
                WatchFileCard(path: "/w/login.png", name: "login.png", kind: .image),
            ], moreCount: 2)
            return WatchSampleConversation(chat)
        case "chat-files-fail":
            var chat = limiter([reply("The report is ready.", limiterWork, at: 40)], .done)
            chat.files = WatchFileList(cards: [], failure: .temporary)
            return WatchSampleConversation(chat)
        case "chat-rows":
            var message = reply(
                "The handler asks the bucket first.\n\nAdd this to the router:\n\n\u{FFFC}\n\nThen run `make test` and check the new header.\n\n\u{FFFC}",
                limiterWork, at: 40
            )
            message.rows = [
                WatchReplyRow(kind: .code, name: "Go", lineCount: 24),
                WatchReplyRow(kind: .table, columnCount: 3, rowCount: 8),
            ]
            return WatchSampleConversation(limiter([message], .done))
        case "chat-text":
            return WatchSampleConversation(limiter([reply(everyKindOfText, nil, at: 40)], .done))
        case "chat-own-text":
            var notes = own("Limiter notes\nOne bucket for each client", at: 30)
            notes.isTruncated = true
            notes.lineCount = 214
            var chat = limiter([notes, own("Turn this into a plan", at: 32)], .running)
            chat.liveStep = WatchStepLine(text: "Reading Limiter notes…", glyph: .read)
            return WatchSampleConversation(chat)
        case "chat-own-names":
            var command = own("/plan move @limiter.go into @ratelimit/", at: 30)
            command.names = ["/plan", "@limiter.go", "@ratelimit/"]
            var pictures = own("Make it look like this", at: 32)
            pictures.rows = [
                WatchReplyRow(kind: .file, file: WatchFileCard(path: "", name: "", kind: .image, fileCount: 2)),
                WatchReplyRow(kind: .file, file: WatchFileCard(path: "", name: "brand.pdf", kind: .pdf)),
            ]
            return WatchSampleConversation(limiter([command, pictures], .running))
        default:
            return nil
        }
    }

    // MARK: - Trouble

    private static func troubleScene(named name: String, now: Date) -> WatchSampleConversation? {
        func dark(_ messages: [WatchChatBubbleItem], _ link: WatchLinkState?) -> WatchSampleConversation {
            var sample = WatchSampleConversation(conversation(darkModeCascadeId, "Dark mode", messages, .running))
            sample.link = link
            return sample
        }
        func spoken(_ stage: WatchOutgoingStage, _ words: String = "Use the system accent color") -> WatchLocalQueuedMessage {
            let reason = PocketIonWords.forIPhone(WatchCompanionSnapshot.emptyAwaitingSync.language)
            return WatchLocalQueuedMessage(
                commandId: "sample-reply", cascadeId: darkModeCascadeId, isNewTask: false, title: "Dark mode", text: words,
                createdAt: now, stage: stage, rowReason: reason, bubbleReason: reason
            )
        }
        let swapping = [reply("Swapping hard-coded colors for tokens.", nil, at: 20)]
        switch name {
        case "chat-queued", "chat-not-sent":
            var sample = dark(swapping, name == "chat-queued" ? .phoneUnreachable : nil)
            sample.waiting = [spoken(name == "chat-queued" ? .queued : .notSent)]
            return sample
        case "chat-transcribing":
            var sample = dark(swapping, nil)
            sample.waiting = [spoken(.transcribing, "")]
            return sample
        case "chat-host-offline": return dark(swapping, .hostOffline(hostName: "MacBook"))
        case "chat-no-network": return dark(swapping, .phoneNoNetwork)
        case "chat-missing", "chat-sign-in":
            var sample = WatchSampleConversation(nil)
            sample.failure = name == "chat-sign-in" ? .signInRequired : .temporary
            return sample
        case "chat-empty": return WatchSampleConversation(limiter([], .idle))
        case "chat-stopped":
            var chat = limiter([own("Run the load test", at: 38)], .error)
            chat.trailingWork = WatchWorkLine(outcome: .failed, problem: "The model is busy. Try again in a minute.")
            return WatchSampleConversation(chat)
        case "chat-progress":
            var chat = limiter([own("Work through the plan", at: 38)], .running)
            chat.plan = WatchPlanProgress(done: 3, total: 5)
            chat.liveStep = WatchStepLine(text: "Running load test…", glyph: .command)
            return WatchSampleConversation(chat)
        case "chat-step-failed":
            var failing = work(12, "Ran go test ./ratelimit", .command)
            failing.failedCount = 1
            failing.lastStep?.isFailed = true
            var skipped = work(12, "Ran go vet ./ratelimit", .command)
            skipped.lastStep?.isSkipped = true
            return WatchSampleConversation(limiter([
                reply("The burst test fails. I will look at how the bucket refills.", failing, at: 30),
                reply("Fixed without it.", skipped, at: 40),
            ], .done))
        default:
            return nil
        }
    }

    // MARK: - Pieces

    private static let burstLimits = "Burst limits are in and the unit tests pass. Next is the load test."
    private static let merged = """
        The limiter is merged and `main` is up to date.

        ### What changed
        - `limiter.go` has a bucket per client
        - Bursts up to twice the rate

        All 48 tests pass. The load test is next.
        """
    private static let longReply = """
        The limiter is merged and `main` is up to date.

        ### What changed
        - `limiter.go` has a bucket per client
        - Bursts up to twice the rate

        ### How it works
        Each request takes one token. When empty, it answers 429 and says when to try again.

        ### Left to do
        1. Run the load test
        2. Raise the limit on staging
        3. Tell the mobile team about the new answer
        4. Write the release note
        5. Remove the old limiter
        """
    private static let everyKindOfText = """
        **Merged.** Nothing else in *ratelimit* has changed.

        1. Add the bucket
        2. Wire the config

        - [x] Add the bucket
        - [/] Run the load test
        - [ ] Write the docs

        The limit is ~~2000~~ 1000.

        > [!WARNING]
        > Never on production.
        """

    private static var limiterWork: WatchWorkLine {
        var line = work(39, "Ran go test ./ratelimit", .command)
        line.failedCount = 1
        return line
    }

    private static var readWork: WatchWorkLine { work(117, "Read limiter.go", .read) }

    /// The turn before the latest one.
    private static var configTurn: [WatchChatBubbleItem] {
        var line = work(18, "Edited config.yaml", .edit)
        line.most = WatchWorkCount(kind: .edits, count: 2)
        return [
            own("Use one thousand per second", at: 22),
            reply("One thousand it is. `config.yaml` and its two tests are updated.", line, at: 30),
        ]
    }

    private static var madeFiles: WatchFileList {
        WatchFileList(cards: [
            WatchFileCard(path: "/w/walkthrough.md", name: "walkthrough.md", kind: .markdown, role: .walkthrough),
            WatchFileCard(path: "/w/coverage.html", name: "coverage.html", kind: .html),
            WatchFileCard(path: "", name: "", kind: .changes, fileCount: 3, additions: 40, deletions: 6),
        ])
    }

    private static func work(_ seconds: Int, _ lastStep: String, _ glyph: WatchStepGlyph) -> WatchWorkLine {
        WatchWorkLine(seconds: seconds, lastStep: WatchStepLine(text: lastStep, glyph: glyph))
    }

    private static func own(_ text: String, at step: Int) -> WatchChatBubbleItem {
        WatchChatBubbleItem(id: "u-\(step)", isUser: true, text: text, stepIndex: step)
    }

    private static func reply(_ text: String, _ work: WatchWorkLine?, at step: Int) -> WatchChatBubbleItem {
        WatchChatBubbleItem(id: "a-\(step)", isUser: false, text: text, stepIndex: step, work: work)
    }

    private static func limiter(
        _ messages: [WatchChatBubbleItem], _ status: WatchSessionStatus, start: Int = 0, end: Int = 42
    ) -> WatchSessionSnapshot {
        conversation(rateLimiterCascadeId, "Add rate limiter", messages, status, start: start, end: end)
    }

    private static func conversation(
        _ id: String, _ title: String, _ messages: [WatchChatBubbleItem], _ status: WatchSessionStatus,
        start: Int = 0, end: Int = 42
    ) -> WatchSessionSnapshot {
        WatchSessionSnapshot(
            cascadeId: id, title: title, status: status, hostId: "macbook-pro", hostName: "MacBook Pro",
            recentMessages: messages, historyWindow: WatchHistoryWindow(startStepIndex: start, endStepIndexExclusive: end)
        )
    }
}
