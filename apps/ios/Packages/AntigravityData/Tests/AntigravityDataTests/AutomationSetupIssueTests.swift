import Foundation
import XCTest
@testable import AntigravityData

/// The computer creates an automation, then refuses its project or turning it on. Parity with
/// `AutomationSetupIssueTest.kt` and `AutomationFailureReportingTest.kt`.
@MainActor
final class AutomationSetupIssueTests: XCTestCase {
    private var computer: SetupIssueURLProtocol.Computer { SetupIssueURLProtocol.computer }

    override func setUp() {
        super.setUp()
        computer.reset()
    }

    func testAnAutomationThatCouldNotBeTurnedOnIsPausedAndSaysWhy() async throws {
        computer.refuse("SIDECAR_ACTION_ENABLE")
        let store = makeStore()

        let didCreate = await create(in: store, projectSlug: "ledger-svc", projectId: "p1")

        XCTAssertTrue(didCreate, "It exists, so the form closes: creating it again would make a second one")
        let created = try XCTUnwrap(store.automations.first)
        XCTAssertFalse(created.isEnabled)
        XCTAssertEqual(created.section, .paused)
        XCTAssertEqual(created.nextRunText, "Paused")
        XCTAssertEqual(created.projectId, "p1")
        let issue = try XCTUnwrap(store.automationSetupIssue)
        XCTAssertEqual(issue.automationId, created.id)
        XCTAssertEqual(issue.title, "Drink Water")
        XCTAssertTrue(issue.isNotEnabled)
        XCTAssertNil(issue.missingProject)
        XCTAssertEqual(issue.detail, "sidecar is busy", "What the computer said, without the code")
        XCTAssertEqual(computer.actions.filter { $0 == "SIDECAR_ACTION_CREATE" }.count, 1)
    }

    func testAProjectTheComputerRefusedIsNotShownAsSet() async throws {
        computer.refuse("SIDECAR_ACTION_SET_PROJECT")
        let store = makeStore()

        await create(in: store, projectSlug: "ledger-svc", projectId: "p1")

        let created = try XCTUnwrap(store.automations.first)
        XCTAssertTrue(created.isEnabled)
        XCTAssertNil(created.projectId)
        XCTAssertEqual(created.projectSlug, "This Computer")
        XCTAssertTrue(created.scheduleSummary.hasPrefix("This Computer · "), created.scheduleSummary)
        XCTAssertEqual(store.automationSetupIssue?.missingProject, "ledger-svc")
        XCTAssertEqual(store.automationSetupIssue?.isNotEnabled, false)
    }

    func testAllProjectsAndTurningItOnCanBothBeRefused() async throws {
        computer.refuse("SIDECAR_ACTION_SET_ALL_PROJECTS", "SIDECAR_ACTION_ENABLE")
        let store = makeStore()

        await create(in: store, projectSlug: "All projects", allProjects: true)

        let created = try XCTUnwrap(store.automations.first)
        XCTAssertFalse(created.allProjects)
        XCTAssertFalse(created.isEnabled)
        XCTAssertEqual(store.automationSetupIssue?.missingProject, "All projects")
        XCTAssertEqual(store.automationSetupIssue?.isNotEnabled, true)
    }

    func testAProjectThatIsNotOnTheComputerIsReported() async {
        let store = makeStore()

        await create(in: store, projectSlug: "gone")

        XCTAssertEqual(store.automations.first?.projectSlug, "This Computer")
        XCTAssertEqual(store.automationSetupIssue?.missingProject, "gone")
        XCTAssertEqual(
            store.automationSetupIssue?.message(in: .english, computer: "demo-mac"),
            "“Drink Water” was created, but demo-mac couldn’t link it to gone. Edit it to pick the project again.\n"
                + "“gone” isn’t a project on demo-mac. Refresh, then retry."
        )
        XCTAssertEqual(
            store.automationSetupIssue?.message(in: .zhHans, computer: nil),
            "“Drink Water”已创建，但你的电脑无法把它关联到“gone”。请编辑它，重新选择项目。\n"
                + "你的电脑上没有项目“gone”。请刷新，然后重试。"
        )
        XCTAssertFalse(computer.actions.contains("SIDECAR_ACTION_SET_PROJECT"))
    }

    func testThereIsNoIssueWhenTheComputerTakesEverything() async {
        let store = makeStore()

        await create(in: store, projectSlug: "ledger-svc", projectId: "p1")
        XCTAssertNil(store.automationSetupIssue)
        XCTAssertEqual(store.automations.first?.isEnabled, true)
        XCTAssertEqual(store.automations.first?.projectSlug, "ledger-svc")

        await create(in: store, projectSlug: "This Computer")
        XCTAssertNil(store.automationSetupIssue)
        await create(in: store, projectSlug: "This Computer", enableImmediately: false)
        XCTAssertNil(store.automationSetupIssue, "Paused is what was asked for")
    }

    func testTheNoticeStaysUntilTheListShowsItIsSettled() async throws {
        computer.refuse("SIDECAR_ACTION_ENABLE")
        let store = makeStore()
        await create(in: store, projectSlug: "This Computer")
        let id = try XCTUnwrap(store.automations.first?.id)

        await store.refreshAutomations(silent: true, isScreenVisible: true)
        XCTAssertEqual(store.automationSetupIssue?.automationId, id, "A list without it says nothing about it")

        computer.list(id, isEnabled: false)
        await store.refreshAutomations(silent: true, isScreenVisible: true)
        XCTAssertEqual(store.automations.first?.isEnabled, false)
        XCTAssertEqual(store.automationSetupIssue?.automationId, id)

        computer.list(id, isEnabled: true)
        await store.refreshAutomations(silent: true, isScreenVisible: true)
        XCTAssertNil(store.automationSetupIssue)
    }

    func testTheUserSettlesTheNotice() async {
        let paused = AutomationItem(
            id: "auto-a", title: "Drink Water", projectSlug: "This Computer", scheduleSummary: "",
            section: .paused, nextRunText: "Paused", lastRunText: "Paused"
        )
        let actions: [(String, (AntigravitySessionStore) -> Void)] = [
            ("deleted", { $0.deleteAutomation("auto-a") }),
            ("dismissed", { $0.dismissAutomationSetupIssue() }),
            ("another computer is shown", { $0.selectHostScope(.localHost(id: "lan-02", name: "other-mac")) }),
            ("the shown computer is gone", { $0.selectedHostScope = .antigravityCloud }),
        ]
        for (name, settle) in actions {
            let store = makeStore()
            store.automations = [paused]
            store.automationSetupIssue = AutomationSetupIssue(
                automationId: "auto-a", title: "Drink Water", isNotEnabled: true
            )
            settle(store)
            XCTAssertNil(store.automationSetupIssue, name)
        }
    }

    func testOnlyAComputerThatAgreesToResumeSettlesTheNotice() async throws {
        computer.refuse("SIDECAR_ACTION_ENABLE")
        let store = makeStore()
        await create(in: store, projectSlug: "This Computer")
        let id = try XCTUnwrap(store.automations.first?.id)
        computer.list(id, isEnabled: false)

        store.resumeAutomation(id)
        XCTAssertEqual(store.automations.first?.section, .scheduled)
        try await wait("The computer refuses again") { store.automations.first?.section == .paused }
        XCTAssertEqual(store.automationSetupIssue?.automationId, id)

        computer.refuseNothing()
        computer.list(id, isEnabled: true)
        store.resumeAutomation(id)
        try await wait("The computer turned it on") { store.automationSetupIssue == nil }
        XCTAssertEqual(store.automations.first?.isEnabled, true)
    }

    func testALateNoticeAboutThePreviousComputerIsDropped() async throws {
        computer.refuse("SIDECAR_ACTION_ENABLE")
        let release = computer.hold("SIDECAR_ACTION_ENABLE")
        let store = makeStore()
        store.selectedHostScope = .localHost(id: "lan-01", name: "demo-mac")

        let creating = Task { await create(in: store, projectSlug: "This Computer") }
        try await wait("The computer was asked to turn it on") { computer.actions.contains("SIDECAR_ACTION_ENABLE") }
        store.selectedHostScope = .localHost(id: "lan-02", name: "other-mac")
        release()

        let didCreate = await creating.value
        XCTAssertTrue(didCreate)
        XCTAssertNil(store.automationSetupIssue)
    }

    func testReconnectingKeepsTheNotice() {
        let store = makeStore()
        store.selectedHostScope = .localHost(id: "lan-01", name: "")
        store.automationSetupIssue = AutomationSetupIssue(automationId: "auto-a", title: "Drink Water", isNotEnabled: true)

        store.resetAutomationReadStatus()
        store.selectedHostScope = .localHost(id: "lan-01", name: "demo-mac")

        XCTAssertNotNil(store.automationSetupIssue)
    }

    func testAnExpiredSignInIsStillReportedByTheList() async {
        computer.refuse("SIDECAR_ACTION_ENABLE", statusCode: 401)
        let store = makeStore()
        await create(in: store, projectSlug: "This Computer")
        XCTAssertFalse((store.automationSetupIssue?.detail ?? "").isEmpty)

        computer.refuseList(statusCode: 401)
        await store.refreshAutomations(silent: true, isScreenVisible: true)

        XCTAssertTrue(store.isAutomationsAuthExpired)
        XCTAssertNotNil(store.automationsErrorText)
        XCTAssertNotNil(store.automationSetupIssue)
    }

    func testTheNoticeNamesWhatIsMissingAndHowToGetIt() {
        let notOn = AutomationSetupIssue(automationId: "a", title: "Drink Water", isNotEnabled: true, detail: "sidecar is busy")
        XCTAssertEqual(
            notOn.message(in: .english, computer: nil),
            "“Drink Water” was created, but your computer couldn’t turn it on, so it won’t run yet. Tap Resume to retry.\nsidecar is busy"
        )
        XCTAssertEqual(
            notOn.message(in: .zhHans, computer: "demo-mac"),
            "“Drink Water”已创建，但 demo-mac 无法启用它，所以它还不会运行。点“恢复”重试。\nsidecar is busy"
        )
        XCTAssertEqual(
            AutomationSetupIssue(automationId: "a", title: "Drink Water", missingProject: "ledger-svc")
                .message(in: .english, computer: nil),
            "“Drink Water” was created, but your computer couldn’t link it to ledger-svc. Edit it to pick the project again."
        )
        let neither = AutomationSetupIssue(automationId: "a", title: "T", missingProject: "All projects", isNotEnabled: true)
        XCTAssertTrue(neither.message(in: .english, computer: nil).contains("link it to all projects or turn it on"))
        XCTAssertTrue(neither.message(in: .zhHans, computer: nil).contains("关联到“所有项目”，也无法启用它"))
    }

    /// What people typed may look like a place for a name.
    func testATitleIsNeverFilledIn() {
        let issue = AutomationSetupIssue(automationId: "a", title: "Mail {name}", missingProject: "web")
        XCTAssertTrue(issue.message(in: .english, computer: "demo-mac").hasPrefix("“Mail {name}” was created, but demo-mac"))
    }

    func testTheIssueIsNotSavedWithTheAutomation() throws {
        let item = AutomationItem(
            id: "auto-a", title: "Drink Water", projectSlug: "This Computer", scheduleSummary: "",
            section: .paused, nextRunText: "", lastRunText: "",
            setupIssue: AutomationSetupIssue(automationId: "auto-a", title: "Drink Water", isNotEnabled: true)
        )
        let restored = try JSONDecoder().decode(AutomationItem.self, from: JSONEncoder().encode(item))
        XCTAssertNil(restored.setupIssue)
    }

    @discardableResult
    private func create(
        in store: AntigravitySessionStore,
        projectSlug: String,
        projectId: String? = nil,
        allProjects: Bool = false,
        enableImmediately: Bool = true
    ) async -> Bool {
        await store.createAutomation(
            displayName: "Drink Water",
            prompt: "Drink water",
            cronExpression: "0 9 * * *",
            projectSlug: projectSlug,
            projectId: projectId,
            allProjects: allProjects,
            enableImmediately: enableImmediately
        )
    }

    private func wait(_ what: String, until isTrue: () -> Bool) async throws {
        for _ in 0..<500 where !isTrue() { try await Task.sleep(nanoseconds: 10_000_000) }
        XCTAssertTrue(isTrue(), what)
    }

    private func makeStore() -> AntigravitySessionStore {
        let host = RemoteHostInstance(
            instanceId: "lan-01",
            hostname: "demo-mac",
            channel: .directHost,
            endpointURL: URL(string: "http://127.0.0.1:42424")!,
            isOnline: true
        )
        let configuration = URLSessionConfiguration.ephemeral
        configuration.protocolClasses = [SetupIssueURLProtocol.self]
        let directory = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        addTeardownBlock { try? FileManager.default.removeItem(at: directory) }
        let store = AntigravitySessionStore(
            activeHost: host,
            projectionStore: LocalProjectionStore(storageDirectory: directory),
            createInitialRPCClient: false
        )
        store.rpcClient = AntigravityRPCClient(
            host: host,
            csrfToken: "demo-csrf",
            urlSession: URLSession(configuration: configuration)
        )
        store.isLiveBackendConnected = true
        return store
    }
}

/// A computer that takes every request except the refused actions, and lists what the test says.
private final class SetupIssueURLProtocol: URLProtocol {
    final class Computer: @unchecked Sendable {
        private let lock = NSLock()
        private var seenActions: [String] = []
        private var refusedActions: [String: Int] = [:]
        private var listStatusCode = 200
        private var listed = "{}"
        private var heldAction: (name: String, gate: DispatchSemaphore)?

        var actions: [String] { lock.withLock { seenActions } }

        func refuse(_ actions: String..., statusCode: Int = 500) {
            lock.withLock { for action in actions { refusedActions[action] = statusCode } }
        }

        func refuseNothing() { lock.withLock { refusedActions = [:] } }

        /// Does not answer `action` until the returned function is called.
        func hold(_ action: String) -> () -> Void {
            let gate = DispatchSemaphore(value: 0)
            lock.withLock { heldAction = (action, gate) }
            return { gate.signal() }
        }

        func waitIfHeld(_ action: String?) {
            let gate = lock.withLock { heldAction?.name == action ? heldAction?.gate : nil }
            _ = gate?.wait(timeout: .now() + 10)
        }

        func refuseList(statusCode: Int) { lock.withLock { listStatusCode = statusCode } }

        func list(_ id: String, isEnabled: Bool) {
            lock.withLock {
                listed = """
                {"sidecars":[{"sidecarId":"\(id)","status":"SIDECAR_STATUS_STOPPED","config":{"builtin":"schedule",\
                "displayName":"Drink Water","args":["0 9 * * *","agentapi","new-conversation","--","Drink water"]},\
                "userConfig":{"enabled":\(isEnabled)}}]}
                """
            }
        }

        func reset() {
            lock.withLock {
                seenActions = []
                refusedActions = [:]
                heldAction = nil
                listStatusCode = 200
                listed = "{}"
            }
        }

        func answer(method: String?, body: [String: Any]) -> (statusCode: Int, json: String) {
            lock.withLock {
                if method == "GetSidecars" { return (listStatusCode, listed) }
                guard method == "ManageSidecar", let action = body["action"] as? String else { return (200, "{}") }
                seenActions.append(action)
                guard let refusal = refusedActions[action] else { return (200, "{}") }
                return (refusal, #"{"message":"sidecar is busy"}"#)
            }
        }
    }

    static let computer = Computer()

    override class func canInit(with request: URLRequest) -> Bool { true }
    override class func canonicalRequest(for request: URLRequest) -> URLRequest { request }

    override func startLoading() {
        let body = requestBody()
        let answer = Self.computer.answer(method: request.url?.lastPathComponent, body: body)
        Self.computer.waitIfHeld(body["action"] as? String)
        let response = HTTPURLResponse(
            url: request.url!,
            statusCode: answer.statusCode,
            httpVersion: nil,
            headerFields: ["Content-Type": "application/json"]
        )!
        client?.urlProtocol(self, didReceive: response, cacheStoragePolicy: .notAllowed)
        client?.urlProtocol(self, didLoad: Data(answer.json.utf8))
        client?.urlProtocolDidFinishLoading(self)
    }

    override func stopLoading() {}

    private func requestBody() -> [String: Any] {
        var data = request.httpBody ?? Data()
        if let stream = request.httpBodyStream {
            stream.open()
            defer { stream.close() }
            var buffer = [UInt8](repeating: 0, count: 4096)
            while case let count = stream.read(&buffer, maxLength: buffer.count), count > 0 {
                data.append(buffer, count: count)
            }
        }
        return (try? JSONSerialization.jsonObject(with: data) as? [String: Any]) ?? [:]
    }
}
