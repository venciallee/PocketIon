import Foundation
import XCTest
@testable import AntigravityData

/// Saving a form that has another project in it. Parity with `AutomationAndCloud403RegressionTest.kt`.
@MainActor
final class AutomationProjectMoveTests: XCTestCase {
    private let automationId = "drink-water-01"

    override func tearDown() {
        ProjectMoveMockURLProtocol.host.reset()
        super.tearDown()
    }

    /// A new store for each save: a save reads the list again in the background, and this computer answers with an
    /// empty one. Read before the next save, it would take the automation away.
    func testTheProjectIsSentOnlyWhenItChanged() async throws {
        let didSave = await save(in: makeStore(), projectSlug: "ledger-svc", projectId: "p1")
        XCTAssertTrue(didSave)
        XCTAssertEqual(ProjectMoveMockURLProtocol.host.actions, ["SIDECAR_ACTION_UPDATE"])

        ProjectMoveMockURLProtocol.host.reset()
        let didMove = await save(in: makeStore(), projectSlug: "web-console", projectId: "p2")
        XCTAssertTrue(didMove)
        XCTAssertEqual(ProjectMoveMockURLProtocol.host.actions, ["SIDECAR_ACTION_UPDATE", "SIDECAR_ACTION_SET_PROJECT"])
        XCTAssertEqual(ProjectMoveMockURLProtocol.host.lastProjectId, "p2")

        ProjectMoveMockURLProtocol.host.reset()
        let didWiden = await save(in: makeStore(), projectSlug: "All projects", projectId: nil, allProjects: true)
        XCTAssertTrue(didWiden)
        XCTAssertEqual(
            ProjectMoveMockURLProtocol.host.actions,
            ["SIDECAR_ACTION_UPDATE", "SIDECAR_ACTION_SET_ALL_PROJECTS"]
        )
    }

    func testAMoveTheHostRefusesIsAnErrorAndLeavesTheListAlone() async throws {
        let store = makeStore()
        ProjectMoveMockURLProtocol.host.refuse("SIDECAR_ACTION_SET_PROJECT")

        let didSave = await save(in: store, projectSlug: "web-console", projectId: "p2")

        XCTAssertFalse(didSave)
        XCTAssertNotNil(store.automationsErrorText)
        XCTAssertEqual(store.automationsErrorAutomationId, automationId)
        XCTAssertEqual(store.automations.first?.projectSlug, "ledger-svc")
    }

    func testNothingIsSavedWhenTheProjectIsNotOnTheComputer() async throws {
        let store = makeStore()

        let didSave = await save(in: store, projectSlug: "gone", projectId: nil)

        XCTAssertFalse(didSave)
        XCTAssertEqual(ProjectMoveMockURLProtocol.host.actions, [])
        XCTAssertEqual(
            store.automationsErrorText,
            "Couldn’t save the automation · “gone” isn’t a project on demo-mac. Refresh, then retry."
        )
    }

    private func save(
        in store: AntigravitySessionStore,
        projectSlug: String,
        projectId: String?,
        allProjects: Bool = false
    ) async -> Bool {
        await store.updateAutomation(
            automationId: automationId,
            displayName: "Drink Water",
            prompt: "Drink water",
            cronExpression: "0 9 * * *",
            projectSlug: projectSlug,
            projectId: projectId,
            allProjects: allProjects
        )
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
        configuration.protocolClasses = [ProjectMoveMockURLProtocol.self]
        let store = AntigravitySessionStore(activeHost: host, createInitialRPCClient: false)
        store.rpcClient = AntigravityRPCClient(
            host: host,
            csrfToken: "demo-csrf",
            urlSession: URLSession(configuration: configuration)
        )
        store.isLiveBackendConnected = true
        store.automations = [
            AutomationItem(
                id: automationId,
                title: "Drink Water",
                projectSlug: "ledger-svc",
                scheduleSummary: "",
                section: .scheduled,
                nextRunText: "",
                lastRunText: "",
                needsReview: false,
                isRunningNow: false,
                cronExpression: "0 9 * * *",
                projectId: "p1"
            ),
        ]
        return store
    }
}

/// A computer that takes every request except the refused action.
private final class ProjectMoveMockURLProtocol: URLProtocol {
    final class Host: @unchecked Sendable {
        private let lock = NSLock()
        private var bodies: [[String: Any]] = []
        private var refusedAction: String?

        var actions: [String] { lock.withLock { bodies.compactMap { $0["action"] as? String } } }
        var lastProjectId: String? { lock.withLock { bodies.last?["projectId"] as? String } }

        func refuse(_ action: String) { lock.withLock { refusedAction = action } }

        func reset() {
            lock.withLock {
                bodies = []
                refusedAction = nil
            }
        }

        func statusCode(for body: [String: Any]) -> Int {
            lock.withLock {
                bodies.append(body)
                return refusedAction != nil && body["action"] as? String == refusedAction ? 500 : 200
            }
        }
    }

    static let host = Host()

    override class func canInit(with request: URLRequest) -> Bool { true }
    override class func canonicalRequest(for request: URLRequest) -> URLRequest { request }

    override func startLoading() {
        let isManage = request.url?.lastPathComponent == "ManageSidecar"
        let statusCode = isManage ? Self.host.statusCode(for: requestBody()) : 200
        let response = HTTPURLResponse(
            url: request.url!,
            statusCode: statusCode,
            httpVersion: nil,
            headerFields: ["Content-Type": "application/json"]
        )!
        client?.urlProtocol(self, didReceive: response, cacheStoragePolicy: .notAllowed)
        client?.urlProtocol(self, didLoad: Data("{}".utf8))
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
