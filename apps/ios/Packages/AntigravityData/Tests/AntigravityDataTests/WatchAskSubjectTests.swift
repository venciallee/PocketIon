import Foundation
import Testing
@testable import AntigravityData

/// Allow is on the Watch only when everything that would be allowed is on it.
@Suite("What the Watch may allow")
struct WatchAskSubjectTests {
    private func step(_ request: RequestedInteraction, type: CortexStepType = .generic, writes: Bool = false) -> CascadeStep {
        CascadeStep(
            cascadeId: "c", stepIndex: 3, type: type, status: .waiting,
            codeAction: writes ? CodeActionPayload(targetFileUri: "file:///w/a.txt", description: "", additions: 1, deletions: 0) : nil,
            requestedInteraction: request
        )
    }

    private func file(_ path: String, isDirectory: Bool = false, reason: String? = nil) -> RequestedInteraction {
        RequestedInteraction(
            kind: .filePermission,
            filePermission: FilePermissionInteractionSpec(absolutePathUri: path, isDirectory: isDirectory, blockReason: reason)
        )
    }

    private func ask(_ step: CascadeStep) -> WatchAskProjector.Ask? { WatchAskProjector.ask(in: step, .english) }

    @Test("Reading a file or a folder")
    func reading() {
        let read = ask(step(file("file:///opt/app.yaml"), type: .viewFile))
        #expect(read?.subject == WatchAskSubject(kind: .file, isWhole: true))
        let list = ask(step(file("file:///opt/lib", isDirectory: true), type: .listDirectory))
        #expect(list?.subject == WatchAskSubject(kind: .folder, isWhole: true))
    }

    @Test("Not what would be written, and not what the iPhone gives another reason for")
    func notWhole() {
        #expect(ask(step(file("file:///opt/app.yaml"), type: .viewFile, writes: true))?.subject.isWhole == false)
        #expect(ask(step(file("file:///opt/app.yaml"), type: .generic))?.subject.isWhole == false)
        #expect(ask(step(file("file:///opt/.env", reason: "Holds secrets"), type: .viewFile))?.subject.isWhole == false)
        #expect(ask(step(file("file:///opt/a", reason: "Outside of the workspace"), type: .viewFile))?.subject.isWhole == true)
        #expect(ask(step(file(""), type: .viewFile))?.subject.isWhole == false)
    }

    private func command(_ request: RequestedInteraction?) -> CascadeStep {
        CascadeStep(
            cascadeId: "c", stepIndex: 3, type: .runCommand, status: .waiting,
            runCommand: RunCommandPayload(commandId: "1", commandLine: "make deploy", cwd: "/w"),
            requestedInteraction: request
        )
    }

    private func permission(_ action: String, _ target: String = "make deploy") -> RequestedInteraction {
        RequestedInteraction(kind: .permission, permission: PermissionInteractionSpec(action: action, target: target))
    }

    @Test("A command that asks to be run is the whole command")
    func runsACommand() {
        #expect(WatchAskProjector.command(in: command(nil)) == "make deploy")
        #expect(WatchAskProjector.command(in: command(permission("command"))) == "make deploy")
    }

    @Test("What a command wants besides being run is not hidden behind the command", arguments: [
        ("unsandboxed", "make deploy"), ("write_file", "/etc/hosts"), ("mcp", "tickets"), ("execute_url", "https://example.com")
    ])
    func wantsMore(action: String, target: String) {
        let step = command(permission(action, target))
        #expect(WatchAskProjector.command(in: step) == nil)
        #expect(ask(step)?.subject.isWhole == false)
        #expect(ask(step)?.question != PocketIonWords.runThisCommand(.english))
    }

    @Test("Leaving the sandbox says so")
    func unsandboxed() {
        #expect(ask(command(permission("unsandboxed")))?.question == "Allow running outside sandbox?")
        #expect(ask(command(permission("unsandboxed")))?.text == "make deploy")
    }

    @Test("A web page with its whole address", arguments: [
        ("https://docs.example.com/rest", true, "docs.example.com/rest"),
        ("http://docs.example.com", true, "http://docs.example.com"),
        ("https://docs.example.com/a…", false, "https://docs.example.com/a…"),
        ("Read the docs", false, "Read the docs"),
        ("file:///etc/hosts", false, "file:///etc/hosts"),
    ])
    func webPage(address: String, isWhole: Bool, text: String) {
        let ask = ask(step(RequestedInteraction(kind: .readUrlContent, rawSummary: address)))
        #expect(ask?.subject == WatchAskSubject(kind: .webPage, isWhole: isWhole))
        #expect(ask?.text == text)
    }

    @Test("A download names its file, where it comes from and where it goes")
    func download() {
        let spec = DownloadUrlInteractionSpec(url: "https://files.example.com/x/trace.zip", origin: "example.com", fileName: "trace.zip")
        let ask = ask(step(RequestedInteraction(kind: .downloadUrl, downloadUrl: spec)))
        #expect(ask?.subject == WatchAskSubject(kind: .download, name: "trace.zip", isWhole: true))
        #expect(ask?.text == "files.example.com\n→ ~/Downloads")
        #expect(ask?.subject.question(.english) == PocketIonWords.allowDownload("trace.zip", .english))
        let nowhere = DownloadUrlInteractionSpec(url: "", origin: "example.com", fileName: "trace.zip")
        #expect(self.ask(step(RequestedInteraction(kind: .downloadUrl, downloadUrl: nowhere)))?.subject.isWhole == false)
    }

    @Test("Input for a command can be its name, so it stays on the iPhone")
    func terminalInput() {
        let ask = ask(step(RequestedInteraction(kind: .sendCommandInput, rawSummary: "yes")))
        #expect(ask?.subject == WatchAskSubject(kind: .terminalInput, isWhole: false))
        #expect(WatchAskProjector.command(in: step(RequestedInteraction(kind: .sendCommandInput, rawSummary: "yes"))) == nil)
    }

    @Test("Everything else is for the iPhone", arguments: [
        RequestedInteraction.MemberKind.mcp, .browserUpload, .workflowScript, .deploy, .runExtensionCode, .openBrowserUrl, .approvalInteraction,
    ])
    func onIPhone(kind: RequestedInteraction.MemberKind) {
        #expect(ask(step(RequestedInteraction(kind: kind, rawSummary: "something")))?.subject.isWhole == false)
    }

    @Test("Without the word of the iPhone there is no Allow")
    func allow() throws {
        var approval = WatchVerificationFixtures.makeWholeAsk(.file)
        #expect(approval.canAllowOnWatch)
        #expect(approval.question(.english) == PocketIonWords.allowPath(.english))
        approval.subject = nil
        #expect(!approval.canAllowOnWatch)
        approval.isWholeCommand = nil
        #expect(!approval.canAllowOnWatch)
        #expect(!WatchVerificationFixtures.makeNonCommandPendingApproval().canAllowOnWatch)
    }

    // MARK: - After the answer

    @Test("An answer closes its own request and nothing newer")
    func answering() throws {
        var snapshot = WatchVerificationFixtures.sample(["add"], on: "macbook-pro", now: Date())
        var approval = WatchVerificationFixtures.makePendingApproval()
        approval.cascadeId = snapshot.sessions[0].cascadeId
        snapshot.sessions[0].status = .waitingApproval
        snapshot.sessions[0].pendingApproval = approval
        snapshot.activeApproval = approval

        let answered = snapshot.answering(approval) { $0.status = .running }
        #expect(answered.sessions[0].status == .running && answered.sessions[0].pendingApproval == nil)
        #expect(answered.activeApproval == nil)

        var next = approval
        next.requestId = "another request"
        snapshot.sessions[0].pendingApproval = next
        snapshot.activeApproval = next
        #expect(snapshot.answering(approval) { $0.status = .running } == snapshot)
    }
}
