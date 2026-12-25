import Foundation
import Testing
@testable import AntigravityData

/// A host that does not have the message. It answers over HTTP and counts what it is asked.
private final class ScriptedHost: URLProtocol {
    private struct Loader: @unchecked Sendable { let value: ScriptedHost }

    private static let lock = NSLock()
    nonisolated(unsafe) private static var methods: [String] = []
    nonisolated(unsafe) private static var beforeSteps: (@Sendable () async -> Void)?

    static func reset(beforeSteps: (@Sendable () async -> Void)?) {
        lock.withLock {
            methods = []
            self.beforeSteps = beforeSteps
        }
    }

    static func count(_ method: String) -> Int {
        lock.withLock { methods.filter { $0 == method }.count }
    }

    override class func canInit(with request: URLRequest) -> Bool { true }
    override class func canonicalRequest(for request: URLRequest) -> URLRequest { request }
    override func stopLoading() {}

    override func startLoading() {
        let method = request.url?.lastPathComponent ?? ""
        let hook = Self.lock.withLock {
            Self.methods.append(method)
            return method.hasPrefix("GetCascadeTrajectory") ? Self.beforeSteps : nil
        }
        let loader = Loader(value: self)
        Task {
            await hook?()
            loader.value.answer(method)
        }
    }

    private func answer(_ method: String) {
        guard let url = request.url,
              let response = HTTPURLResponse(
                  url: url,
                  statusCode: 200,
                  httpVersion: "HTTP/1.1",
                  headerFields: ["Content-Type": "application/json"]
              ) else { return }
        let steps = (0..<10).map { index in
            #"{"type":"CORTEX_STEP_TYPE_PLANNER_RESPONSE","status":"CORTEX_STEP_STATUS_DONE","plannerResponse":{"response":"Step \#(index)"}}"#
        }
        let body = method == "GetCascadeTrajectorySteps" ? #"{"steps":[\#(steps.joined(separator: ","))]}"# : "{}"
        client?.urlProtocol(self, didReceive: response, cacheStoragePolicy: .notAllowed)
        client?.urlProtocol(self, didLoad: Data(body.utf8))
        client?.urlProtocolDidFinishLoading(self)
    }
}

/// The check before a retry when the app runs without the shared engine. `UnconfirmedSendTest` covers the shared one.
@Suite("Check before a retry", .serialized)
@MainActor
struct DeliveryCheckTests {
    private let cascadeId = "33333333-4444-5555-6666-777777777777"

    private func makeStore() throws -> AntigravitySessionStore {
        let store = AntigravitySessionStore.makeLiveStore(
            projectionStore: LocalProjectionStore(
                storageDirectory: FileManager.default.temporaryDirectory
                    .appendingPathComponent("delivery-check-\(UUID().uuidString)", isDirectory: true)
            ),
            secretStore: InMemorySecretStore(),
            networkMonitor: NoopNetworkReachabilityMonitor(),
            preferencesStore: InMemoryPreferencesStore(),
            kmpEngine: nil
        )
        let configuration = URLSessionConfiguration.ephemeral
        configuration.protocolClasses = [ScriptedHost.self]
        let host = RemoteHostInstance(
            instanceId: "demo-host",
            hostname: "demo-mac",
            channel: .directHost,
            endpointURL: try #require(URL(string: "http://127.0.0.1:18789")),
            isOnline: true
        )
        store.isVerificationMode = false
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.isDeviceNetworkReachable = true
        store.activeHost = host
        store.rpcClient = AntigravityRPCClient(
            host: host,
            csrfToken: "test-csrf",
            urlSession: URLSession(configuration: configuration)
        )
        store.activeCascadeId = cascadeId
        store.lastFailedSendByCascadeId[cascadeId] = PersistedFailedSendRecord(
            cascadeId: cascadeId,
            stepIndex: 5,
            message: "Run the tests",
            clientMessageId: "msg-lost",
            deliveryStateCode: SendDeliveryState.unknownPendingReconciliation.rawValue,
            baselineMaxStepIndex: 4
        )
        return store
    }

    private func waitUntil(_ condition: @MainActor () -> Bool) async throws {
        for _ in 0..<500 where !condition() { try await Task.sleep(nanoseconds: 10_000_000) }
        #expect(condition())
    }

    @Test("A message that the user deletes during the check is not sent")
    func deletedDuringCheck() async throws {
        let store = try makeStore()
        defer { store.suspendNetworkingForBackground() }
        let cid = cascadeId
        ScriptedHost.reset { await MainActor.run { store.dismissFailedSend(for: cid) } }

        store.retryLastFailedSend(for: cid)
        try await waitUntil { ScriptedHost.count("GetCascadeTrajectorySteps") > 0 && store.deliveryChecksInProgress.isEmpty }

        #expect(!store.hasInFlightSend(for: cid))
        #expect(!store.hasFailedSend(for: cid))
        #expect(ScriptedHost.count("SendUserCascadeMessage") == 0)
    }

    /// What one check costs when its result is not needed any more.
    private func requestsOfCheck(taps: Int) async throws -> Int {
        let store = try makeStore()
        defer { store.suspendNetworkingForBackground() }
        let cid = cascadeId
        ScriptedHost.reset { await MainActor.run { store.dismissFailedSend(for: cid) } }
        for _ in 0..<taps { store.retryLastFailedSend(for: cid) }
        try await waitUntil { ScriptedHost.count("GetCascadeTrajectorySteps") > 0 && store.deliveryChecksInProgress.isEmpty }
        try await Task.sleep(nanoseconds: 100_000_000)
        return ScriptedHost.count("GetCascadeTrajectorySteps")
    }

    @Test("A second tap during the check asks the host nothing")
    func secondTapCostsNothing() async throws {
        let single = try await requestsOfCheck(taps: 1)
        let double = try await requestsOfCheck(taps: 2)

        #expect(double == single)
    }

    @Test("A second tap during the check does not send the message twice")
    func secondTap() async throws {
        let store = try makeStore()
        defer { store.suspendNetworkingForBackground() }
        let cid = cascadeId
        ScriptedHost.reset(beforeSteps: nil)

        store.retryLastFailedSend(for: cid)
        store.retryLastFailedSend(for: cid)
        try await waitUntil { ScriptedHost.count("SendUserCascadeMessage") > 0 && !store.hasInFlightSend(for: cid) }

        #expect(store.deliveryChecksInProgress.isEmpty)
        #expect(ScriptedHost.count("SendUserCascadeMessage") == 1)
    }
}
