import Foundation
import Testing
@testable import AntigravityData

@Suite("Second lines on the Watch's Home")
struct WatchHomeLineTests {
    private let now = Date(timeIntervalSince1970: 1_780_000_000)

    private func line(
        _ row: String,
        on device: String? = "macbook-pro",
        link: WatchLinkState = .ok,
        change: (inout WatchSessionSnapshot) -> Void = { _ in }
    ) -> WatchHomeLine {
        var snapshot = WatchVerificationFixtures.sample([row], on: device, now: now)
        change(&snapshot.sessions[0])
        return WatchHomeLine.of(snapshot.sessions[0], in: snapshot, link: link, .english)
    }

    @Test("What waits says since when, in amber")
    func waiting() {
        let line = line("add")
        #expect(line.words == "Needs approval")
        #expect(line.tone == .amber)
        #expect(line.since == now.addingTimeInterval(-185))
        #expect(line.rest == nil && !line.isLocked)
    }

    @Test("In All computers the computer's name takes the place of the time")
    func waitingElsewhere() {
        let line = line("add", on: nil)
        #expect(line.words == "Approve")
        #expect(line.rest == "MacBook Pro")
        #expect(line.since == nil)
    }

    @Test("What runs says how far the plan is, and never counts steps as a plan")
    func running() {
        #expect(line("upgrade", on: "mac-mini").words == "1 of 3 done")
        #expect(line("upgrade", on: "mac-mini") { $0.plan = nil }.words == "Working…")
        let elsewhere = line("dark", on: nil)
        #expect(elsewhere.words == "Cloud")
        #expect(elsewhere.rest == "2 of 5")
        #expect(elsewhere.tone == .soft)
    }

    @Test("What is over says when")
    func over() {
        let done = line("fix")
        #expect(done.words == "Done")
        #expect(done.since == now.addingTimeInterval(-725))
        let failed = line("fix") { $0.status = .error }
        #expect(failed.words == "Failed")
        #expect(failed.tone == .coral)
        #expect(line("fix") { $0.status = .error; $0.hasUnread = false }.tone == .soft)
    }

    @Test("Without a connection an approval locks, and only what may change is called cached")
    func cutOff() {
        let locked = line("add", link: .phoneUnreachable)
        #expect(locked.words == "Needs approval")
        #expect(locked.isLocked && locked.tone == .soft)
        #expect(line("add", link: .hostOffline(hostName: "MacBook")).words == "MacBook offline")
        let running = line("dark", on: nil, link: .phoneNoNetwork)
        #expect(running.words == "Cached")
        #expect(running.since == now)
        #expect(running.timeStyle == .line)
        #expect(line("fix", link: .phoneUnreachable).words == "Done")
    }

    @Test("A refused sign-in is said, and never looks offline, cached or empty")
    func signIn() {
        let running = line("dark", link: .signInNeeded)
        #expect(running.words == "Sign in needed" && running.tone == .coral && !running.isLocked)
        #expect(line("add", link: .signInNeeded).isLocked)
        #expect(line("fix", link: .signInNeeded).words == "Done")
    }

    @Test("What nobody has named yet is not called an approval")
    func unnamed() {
        let line = line("add") { $0.need = nil; $0.pendingApproval = nil }
        #expect(line.words == "Needs you" && line.since == nil && line.tone == .amber)
    }

    @Test("While the chosen computer is offline, a row from another one names it")
    func elsewhereWhileOffline() {
        let line = line("dark")
        #expect(line.words == "Cloud")
        #expect(line.rest == "2 of 5")
    }

    @Test("A message on its way says where it is", arguments: [
        (WatchOutgoingStage.transcribing, "Transcribing…", nil as String?, WatchHomeLine.Tone.soft),
        (.starting, "Starting…", nil, .soft),
        (.queued, "Queued", "for iPhone", .amber),
        (.notUnderstood, "Didn’t catch that", nil, .soft),
        (.notSent, "Not sent", "Send again", .coral),
    ])
    func outgoing(stage: WatchOutgoingStage, words: String, rest: String?, tone: WatchHomeLine.Tone) {
        let message = WatchLocalQueuedMessage(
            commandId: "a", cascadeId: "b", isNewTask: true, title: "", text: "", createdAt: now, stage: stage
        ).moved(to: stage, waitingFor: stage == .queued ? "for iPhone" : nil)
        let line = WatchHomeLine.of(message, .english)
        #expect(line.words == words)
        #expect(line.rest == rest)
        #expect(line.tone == tone)
    }

    @Test("Chinese")
    func chinese() {
        let snapshot = WatchVerificationFixtures.sample(["upgrade"], on: "mac-mini", now: now)
        let line = WatchHomeLine.of(snapshot.sessions[0], in: snapshot, link: .ok, .zhHans)
        #expect(line.words.contains("已完成"))
    }

    @Test("The plan is the one of the last turn")
    func lastPlan() {
        #expect(WatchPlanProgress.ofLastTurn(in: []) == nil)
    }
}

@Suite("Samples for the boards of the Watch")
struct WatchSampleSceneTests {
    @Test("Every board of Home, voice, Computers and approvals has one", arguments: [
        "home", "home-connected", "home-switched", "home-all-hosts", "home-empty", "home-sent", "home-host-offline",
        "home-no-iphone", "home-no-network", "home-first-sync", "home-first-sync-busy", "home-sign-in",
        "home-refused", "home-refused-empty",
        "voice", "voice-listening", "voice-cancel", "voice-tap",
        "devices", "devices-no-iphone", "devices-no-network",
        "approve", "approve-hold", "approve-risk", "approve-long", "approve-blocked", "approve-blocked-network",
    ])
    func everyBoard(name: String) {
        #expect(WatchVerificationFixtures.scene(named: name) != nil)
    }

    @Test("A name that is no board has none")
    func unknown() {
        #expect(WatchVerificationFixtures.scene(named: "nothing") == nil)
    }
}

@Suite("What a command can do")
struct CommandDangerTests {
    @Test("Words for what has no way back", arguments: [
        ("rm -rf build/cache", "Deletes files"),
        ("git push --force origin main", "Destructive Git action"),
        ("sudo make install", "Elevated privileges"),
        ("sudo rm -rf build", "Deletes files · Elevated privileges"),
    ])
    func words(command: String, words: String) {
        var approval = WatchVerificationFixtures.makePendingApproval()
        approval.commandLine = command
        #expect(approval.dangerWords(.english) == words)
    }

    @Test("Nothing to say about a test or a load test", arguments: ["go test ./...", "vegeta attack -rate=2000/s", "curl example.com"])
    func harmless(command: String) {
        #expect(CommandDanger.found(in: command).isEmpty)
    }

    @Test("The question names the computer, and a request without words of its own says that it waits")
    func question() {
        var approval = WatchVerificationFixtures.makePendingApproval()
        #expect(approval.question(.english) == "Run on MacBook Pro?")
        approval.hostName = nil
        #expect(approval.question(.english) == "Run this command?")
        approval.isWholeCommand = false
        #expect(approval.question(.english) == "Needs approval")
        approval.promptTitle = "Allow access to file?"
        #expect(approval.question(.english) == "Allow access to file?")
    }
}

@Suite("Marks on the Watch's Home")
struct WatchHomeMarkTests {
    private let now = Date(timeIntervalSince1970: 1_780_000_000)

    private func session(
        _ status: WatchSessionStatus,
        hasUnread: Bool = false,
        recentMessages: [WatchChatBubbleItem] = []
    ) -> WatchSessionSnapshot {
        WatchSessionSnapshot(
            cascadeId: "cas-1",
            title: "Fix flaky test",
            status: status,
            hasUnread: hasUnread,
            recentMessages: recentMessages
        )
    }

    @Test("Connected rows always use the brand ring, with only the dot and spin showing state", arguments: [
        (.waitingApproval, false, false, .amber),
        (.running, false, true, nil),
        (.error, true, false, .coral),
        (.error, false, false, nil),
        (.done, true, false, .emerald),
        (.done, false, false, nil),
        (.idle, true, false, .emerald),
        (.idle, false, false, nil),
    ] as [(WatchSessionStatus, Bool, Bool, PocketIonConversationState.Accent?)])
    func connectedRows(
        status: WatchSessionStatus,
        hasUnread: Bool,
        isSpinning: Bool,
        dot: PocketIonConversationState.Accent?
    ) {
        let mark = WatchHomeMark.of(session(status, hasUnread: hasUnread), link: .ok)
        #expect(!mark.isGrey)
        #expect(mark.isSpinning == isSpinning)
        #expect(mark.dot == dot)
    }

    @Test("Disconnected rows always turn grey and stop spinning while keeping status dots", arguments: [
        WatchLinkState.phoneUnreachable,
        .phoneNoNetwork,
        .hostOffline(hostName: "MacBook Pro"),
        .signInNeeded,
    ])
    func disconnectedRowsKeepAlignedGreyRings(link: WatchLinkState) {
        let cases: [(WatchSessionStatus, Bool, PocketIonConversationState.Accent?)] = [
            (.waitingApproval, false, .amber),
            (.running, false, nil),
            (.error, true, .coral),
            (.error, false, nil),
            (.done, true, .emerald),
            (.done, false, nil),
            (.idle, true, .emerald),
            (.idle, false, nil),
        ]
        for (status, hasUnread, dot) in cases {
            let mark = WatchHomeMark.of(session(status, hasUnread: hasUnread), link: link)
            #expect(mark == WatchHomeMark(isGrey: true, isSpinning: false, dot: dot))
        }
    }

    @Test("Queued new tasks and replies match offline ring and failure dot rules")
    func queuedAndFailedDeliveries() {
        func outgoing(_ stage: WatchOutgoingStage, isNewTask: Bool) -> WatchLocalQueuedMessage {
            WatchLocalQueuedMessage(
                commandId: "cmd-1",
                cascadeId: "cas-1",
                isNewTask: isNewTask,
                title: "Retry budget",
                text: "Add jitter",
                createdAt: now,
                stage: stage
            )
        }

        #expect(WatchHomeMark.of(session(.idle), waiting: outgoing(.transcribing, isNewTask: true), link: .ok)
            == WatchHomeMark(isGrey: false, isSpinning: true, dot: nil))
        #expect(WatchHomeMark.of(session(.idle), waiting: outgoing(.starting, isNewTask: true), link: .ok)
            == WatchHomeMark(isGrey: false, isSpinning: true, dot: nil))
        #expect(WatchHomeMark.of(session(.idle), waiting: outgoing(.queued, isNewTask: true), link: .phoneUnreachable)
            == WatchHomeMark(isGrey: true, isSpinning: false, dot: nil))
        #expect(WatchHomeMark.of(session(.idle), waiting: outgoing(.notSent, isNewTask: true), link: .phoneUnreachable)
            == WatchHomeMark(isGrey: true, isSpinning: false, dot: .coral))
        #expect(WatchHomeMark.of(session(.idle), waiting: outgoing(.notSent, isNewTask: true), link: .ok)
            == WatchHomeMark(isGrey: false, isSpinning: false, dot: .coral))

        let queuedBubble = WatchChatBubbleItem(isUser: true, text: "Follow up", deliveryState: .queued)
        #expect(WatchHomeMark.of(session(.running, recentMessages: [queuedBubble]), link: .ok)
            == WatchHomeMark(isGrey: true, isSpinning: false, dot: nil))

        let failedBubble = WatchChatBubbleItem(isUser: true, text: "Follow up", deliveryState: .failed)
        #expect(WatchHomeMark.of(session(.done, recentMessages: [failedBubble]), link: .phoneUnreachable)
            == WatchHomeMark(isGrey: true, isSpinning: false, dot: .coral))
        #expect(WatchHomeMark.of(session(.done, recentMessages: [failedBubble]), link: .ok)
            == WatchHomeMark(isGrey: false, isSpinning: false, dot: .coral))
    }
}

