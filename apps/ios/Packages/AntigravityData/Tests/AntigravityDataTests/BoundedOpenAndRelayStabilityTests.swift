import Foundation
import XCTest
@testable import AntigravityData

private final class BoundedOpenMockURLProtocolStorage: @unchecked Sendable {
    private let lock = NSLock()
    private var handler: (@Sendable (URLRequest) throws -> (HTTPURLResponse, Data))?

    func setHandler(_ handler: (@Sendable (URLRequest) throws -> (HTTPURLResponse, Data))?) {
        lock.lock()
        self.handler = handler
        lock.unlock()
    }

    func currentHandler() -> (@Sendable (URLRequest) throws -> (HTTPURLResponse, Data))? {
        lock.lock()
        defer { lock.unlock() }
        return handler
    }
}

private final class BoundedOpenMockURLProtocol: URLProtocol {
    static let storage = BoundedOpenMockURLProtocolStorage()

    override class func canInit(with request: URLRequest) -> Bool { true }
    override class func canonicalRequest(for request: URLRequest) -> URLRequest { request }

    override func startLoading() {
        guard let handler = Self.storage.currentHandler() else {
            client?.urlProtocol(self, didFailWithError: URLError(.badURL))
            return
        }
        var captured = request
        if captured.httpBody == nil, let stream = captured.httpBodyStream {
            stream.open()
            defer { stream.close() }
            var data = Data()
            var buf = [UInt8](repeating: 0, count: 4096)
            while stream.hasBytesAvailable {
                let n = stream.read(&buf, maxLength: buf.count)
                if n > 0 { data.append(buf, count: n) } else { break }
            }
            captured.httpBody = data
        }
        do {
            let (resp, body) = try handler(captured)
            client?.urlProtocol(self, didReceive: resp, cacheStoragePolicy: .notAllowed)
            client?.urlProtocol(self, didLoad: body)
            client?.urlProtocolDidFinishLoading(self)
        } catch {
            client?.urlProtocol(self, didFailWithError: error)
        }
    }

    override func stopLoading() {}
}

final class BoundedOpenAndRelayStabilityTests: XCTestCase {

    private final class RecordedCallsBox: @unchecked Sendable {
        private let lock = NSLock()
        private var calls: [(method: String, contentType: String, stepOffset: Int?, hasPageBounds: Bool, boundsStart: Int?, boundsEnd: Int?)] = []

        func append(_ item: (method: String, contentType: String, stepOffset: Int?, hasPageBounds: Bool, boundsStart: Int?, boundsEnd: Int?)) {
            lock.lock()
            calls.append(item)
            lock.unlock()
        }

        func snapshot() -> [(method: String, contentType: String, stepOffset: Int?, hasPageBounds: Bool, boundsStart: Int?, boundsEnd: Int?)] {
            lock.lock()
            defer { lock.unlock() }
            return calls
        }
    }

    override func tearDown() {
        BoundedOpenMockURLProtocol.storage.setHandler(nil)
        super.tearDown()
    }

    private static func encodeVarint(_ value: Int) -> Data {
        var v = value
        var out = Data()
        while v > 0x7F {
            out.append(UInt8((v & 0x7F) | 0x80))
            v >>= 7
        }
        out.append(UInt8(v & 0x7F))
        return out
    }

    private static func encodeTagLen(_ tag: Int, _ payload: Data) -> Data {
        var out = encodeVarint(tag)
        out.append(encodeVarint(payload.count))
        out.append(payload)
        return out
    }

    private static func decodeProtoStepOffset(_ data: Data) -> Int {
        let bytes = [UInt8](data)
        var pos = 0
        while pos < bytes.count {
            let tag = Int(bytes[pos]); pos += 1
            let fieldNum = tag >> 3
            let wireType = tag & 0x07
            if wireType == 2 {
                var len = 0
                var shift = 0
                while pos < bytes.count {
                    let b = Int(bytes[pos]); pos += 1
                    len |= (b & 0x7F) << shift
                    if (b & 0x80) == 0 { break }
                    shift += 7
                }
                pos += len
            } else if wireType == 0 {
                var v = 0
                var shift = 0
                while pos < bytes.count {
                    let b = Int(bytes[pos]); pos += 1
                    v |= (b & 0x7F) << shift
                    if (b & 0x80) == 0 { break }
                    shift += 7
                }
                if fieldNum == 2 { return v }
            } else {
                return 0
            }
        }
        return 0
    }

    private static func buildBinaryChatSteps(_ range: Range<Int>) -> Data {
        var out = Data()
        for idx in range {
            let inner: Data
            if idx % 2 == 0 {
                let text = Data("User turn #\(idx)".utf8)
                inner = Data([0x08, 0x0E, 0x10, 0x03]) + encodeTagLen((19 << 3) | 2, encodeTagLen(0x0A, text))
            } else {
                let text = Data("Assistant reply #\(idx)".utf8)
                inner = Data([0x08, 0x0F, 0x10, 0x03]) + encodeTagLen((20 << 3) | 2, encodeTagLen(0x0A, text))
            }
            out.append(encodeTagLen(0x0A, inner))
        }
        return out
    }

    private static func buildBinaryToolOnlySteps(_ range: Range<Int>) -> Data {
        var out = Data()
        for idx in range {
            let cmd = Data("echo tool-\(idx)".utf8)
            let inner = Data([0x08, 0x15, 0x10, 0x03]) + encodeTagLen(0xAA, encodeTagLen(0x0A, cmd))
            out.append(encodeTagLen(0x0A, inner))
        }
        return out
    }

    private func buildCachedSteps(indices: [Int], cascadeId: String, nonTerminalIndex: Int? = nil) -> [CascadeStep] {
        indices.map { idx in
            let status: CortexStepStatus = (idx == nonTerminalIndex) ? .inProgress : .done
            if idx % 2 == 0 {
                return CascadeStep(
                    cascadeId: cascadeId,
                    stepIndex: idx,
                    type: .userInput,
                    status: status,
                    userInput: "User turn #\(idx)"
                )
            } else {
                return CascadeStep(
                    cascadeId: cascadeId,
                    stepIndex: idx,
                    type: .plannerResponse,
                    status: status,
                    plannerResponse: PlannerResponsePayload(response: "Assistant reply #\(idx)")
                )
            }
        }
    }

    private func makeRelayClient(
        instanceUuid: String,
        recorder: RecordedCallsBox,
        onProxy: @escaping @Sendable (_ method: String, _ contentType: String, _ stepOffset: Int?, _ boundsStart: Int?, _ boundsEnd: Int?) -> (Int, Data)
    ) -> AntigravityRPCClient {
        BoundedOpenMockURLProtocol.storage.setHandler { req in
            let url = req.url ?? URL(string: "https://antigravity.google.com")!
            let path = url.path
            if path.hasSuffix("/ListInstances") {
                let body = Data("[[[\"\(instanceUuid)\",[\"demo-mac\",\"2.34.0\",true],1,[1740000000,0]]],5]".utf8)
                let resp = HTTPURLResponse(url: url, statusCode: 200, httpVersion: nil, headerFields: ["Content-Type": "application/json+protobuf"])!
                return (resp, body)
            }
            if path.hasSuffix("/ProxyCommand") || path.hasSuffix("/StreamProxyCommand") {
                let bodyData = req.httpBody ?? Data()
                let arr = (try? JSONSerialization.jsonObject(with: bodyData) as? [Any]) ?? []
                let rpcPath = arr.count > 1 ? (arr[1] as? String ?? "") : ""
                let method = rpcPath.split(separator: "/").last.map(String.init) ?? ""
                let payloadB64 = arr.count > 2 ? (arr[2] as? String ?? "") : ""
                let innerBytes = Data(base64Encoded: payloadB64) ?? Data()
                var ct = ""
                if arr.count > 3, let hdrs = arr[3] as? [[String]] {
                    ct = hdrs.first(where: { $0.first?.lowercased() == "content-type" })?.last ?? ""
                }
                var stepOffset: Int? = nil
                var hasBounds = false
                var boundsStart: Int? = nil
                var boundsEnd: Int? = nil
                if path.hasSuffix("/StreamProxyCommand") {
                    let innerJsonData = innerBytes.count > 5 ? innerBytes.subdata(in: 5..<innerBytes.count) : Data("{}".utf8)
                    if let obj = try? JSONSerialization.jsonObject(with: innerJsonData) as? [String: Any],
                       let bounds = obj["initialStepsPageBounds"] as? [String: Any] {
                        hasBounds = true
                        boundsStart = bounds["startIndex"] as? Int
                        boundsEnd = bounds["endIndexExclusive"] as? Int
                    }
                } else if method == "GetCascadeTrajectorySteps" && ct.lowercased().contains("proto") {
                    stepOffset = Self.decodeProtoStepOffset(innerBytes)
                }
                recorder.append((method, ct, stepOffset, hasBounds, boundsStart, boundsEnd))
                let (code, respBody) = onProxy(method, ct, stepOffset, boundsStart, boundsEnd)
                let resp = HTTPURLResponse(url: url, statusCode: code, httpVersion: nil, headerFields: ["Content-Type": "application/json+protobuf"])!
                return (resp, respBody)
            }
            let resp = HTTPURLResponse(url: url, statusCode: 404, httpVersion: nil, headerFields: nil)!
            return (resp, Data())
        }
        let cfg = URLSessionConfiguration.ephemeral
        cfg.protocolClasses = [BoundedOpenMockURLProtocol.self]
        let session = URLSession(configuration: cfg)
        let host = RemoteHostInstance(
            instanceId: instanceUuid,
            hostname: "demo-mac",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/\(instanceUuid)")!,
            isOnline: true
        )
        return AntigravityRPCClient(
            host: host,
            sessionCookie: "SAPISID=test_sapisid; SID=test_sid",
            relayApiKey: "AI" + "zaSyVALIDKEY0000000000000000000000000",
            urlSession: session
        )
    }

    func testSwift878StepsDiscontinuousNonTerminalToolOnlyForceRefreshAnd3701NeverRequestZero() async throws {
        let cid = "cas-swift-878"
        let instanceUuid = "inst-swift-878"

        // 1. Discontinuous 301 cached steps covering up to 877 (exact smoking-gun repro)
        do {
            let recorder = RecordedCallsBox()
            let client = makeRelayClient(instanceUuid: instanceUuid, recorder: recorder) { _, _, offset, _, _ in
                let start = offset ?? 0
                let b64 = Self.buildBinaryChatSteps(start..<878).base64EncodedString()
                return (200, Data("[\"\(b64)\",[[\"content-type\",\"application/proto\"]]]".utf8))
            }
            _ = try await client.resolveCloudRelayInstance()
            let discont = Array(0..<200) + Array(777..<878)
            XCTAssertEqual(discont.count, 301)
            let cached = buildCachedSteps(indices: discont, cascadeId: cid)
            let result = try await client.fetchAllTrajectorySteps(
                cascadeId: cid,
                knownStepCount: 878,
                existingSteps: cached,
                preferTailOnly: true
            )
            XCTAssertEqual(result.count, 20)
            let stepOffsets = recorder.snapshot().filter { $0.method == "GetCascadeTrajectorySteps" }.compactMap(\.stepOffset)
            XCTAssertEqual(stepOffsets, [858], "Swift discontinuous cache with coveredExtent=878 must request 858, NEVER 0")
        }

        // 2. Last 20 steps all tool calls + forceRefresh=true -> NEVER requests 0
        do {
            let recorder = RecordedCallsBox()
            let client = makeRelayClient(instanceUuid: instanceUuid, recorder: recorder) { _, _, offset, _, _ in
                let start = offset ?? 0
                let b64 = Self.buildBinaryToolOnlySteps(start..<878).base64EncodedString()
                return (200, Data("[\"\(b64)\",[[\"content-type\",\"application/proto\"]]]".utf8))
            }
            _ = try await client.resolveCloudRelayInstance()
            let result = try await client.fetchAllTrajectorySteps(
                cascadeId: cid,
                knownStepCount: 878,
                preferTailOnly: true,
                forceRefresh: true
            )
            XCTAssertEqual(result.count, 20)
            XCTAssertFalse(result.contains(where: \.hasRenderableChatContent))
            let stepOffsets = recorder.snapshot().filter { $0.method == "GetCascadeTrajectorySteps" }.compactMap(\.stepOffset)
            XCTAssertEqual(stepOffsets, [858], "Swift tool-only tail with forceRefresh=true must NEVER fall back to 0")
        }

        // 3. 3,701-step and 10,000-step cold open + stream-only pool reset leaves unaryPoolResetCount == 0
        for total in [3701, 10000] {
            let recorder = RecordedCallsBox()
            let client = makeRelayClient(instanceUuid: instanceUuid, recorder: recorder) { _, _, offset, _, _ in
                let start = offset ?? 0
                let b64 = Self.buildBinaryChatSteps(start..<total).base64EncodedString()
                return (200, Data("[\"\(b64)\",[[\"content-type\",\"application/proto\"]]]".utf8))
            }
            _ = try await client.resolveCloudRelayInstance()
            let cold = try await client.fetchAllTrajectorySteps(cascadeId: "cas-giant-\(total)", knownStepCount: total)
            XCTAssertEqual(cold.count, 20)
            XCTAssertEqual(cold.first?.stepIndex, total - 20)

            await client.resetTransportConnectionPool(
                reason: "summary_stream_error",
                force: true,
                includeStreaming: true,
                includeUnary: false
            )
            let unaryResets = await client.unaryPoolResetCount
            let streamResets = await client.streamingPoolResetCount
            XCTAssertEqual(unaryResets, 0, "Stream-only pool reset must NEVER reset unary HTTP/2 pool")
            XCTAssertEqual(streamResets, 1)

            let stepOffsets = recorder.snapshot().filter { $0.method == "GetCascadeTrajectorySteps" }.compactMap(\.stepOffset)
            XCTAssertEqual(stepOffsets, [total - 20])
        }
    }

    @MainActor
    func testSwiftMonotonicOnlineArbitrationAndStaleCachedWaitingApprovalGuard() async {
        let hostId = "inst-swift-monotonic"
        let hostName = "demo-mac"
        let host = RemoteHostInstance(
            instanceId: hostId,
            hostname: hostName,
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/\(hostId)")!,
            isOnline: true
        )
        let store = AntigravitySessionStore(
            hosts: [host],
            activeHost: host,
            createInitialRPCClient: false
        )
        let t0 = Date(timeIntervalSince1970: 1_700_000_000)
        let t1 = Date(timeIntervalSince1970: 1_700_000_005)

        store.recordConfirmedHostOnline(hostId, at: t1)
        XCTAssertTrue(
            store.shouldRejectStaleOfflineTransition(hostId: hostId, hostname: hostName, operationStartedAt: t0),
            "Offline transition started before newer online confirmation must be rejected"
        )
        XCTAssertFalse(
            store.shouldRejectStaleOfflineTransition(hostId: hostId, hostname: hostName, operationStartedAt: t1.addingTimeInterval(1)),
            "Newer offline transition started after confirmation must be allowed"
        )
        XCTAssertFalse(
            store.shouldRejectStaleOfflineTransition(hostId: hostId, hostname: hostName, operationStartedAt: t0, isAuthError: true),
            "Explicit auth expiry must never be suppressed"
        )

        // Stale cached Waiting card guard
        let cid = "cas-swift-stale-wait"
        let waitingStep = CascadeStep(
            cascadeId: cid,
            stepIndex: 42,
            type: .runCommand,
            status: .waiting,
            runCommand: RunCommandPayload(
                commandId: "cmd-42",
                commandLine: "gh pr merge 101 --squash",
                cwd: "/Users/dev/demo"
            ),
            requestedInteraction: RequestedInteraction(
                kind: .runCommand,
                runCommand: RunCommandInteractionSpec(
                    proposedCommandLine: "gh pr merge 101 --squash",
                    cwd: "/Users/dev/demo"
                )
            )
        )
        store.activeCascadeId = cid
        store.stepsByCascadeId[cid] = [waitingStep]
        store.activeSteps = [waitingStep]
        store.summaries = [
            CascadeSummary(
                cascadeId: cid,
                title: "Pending Approval",
                workspaceUri: "file:///Users/dev/demo",
                status: .waiting,
                stepCount: 43
            )
        ]
        XCTAssertEqual(store.pendingWaitingSteps(for: cid).count, 1)
        store.stepLoadErrorText = "HTTP 504: ProxyCommand/GetCascadeTrajectorySteps timed out"
        XCTAssertTrue(store.isPendingApprovalSyncUnverified, "Waiting card during 504 sync error must be flagged unverified")

        // Authoritative DONE summary with stepCount=48 supersedes cached waiting step 42
        store.summaries = [
            CascadeSummary(
                cascadeId: cid,
                title: "Merged PR",
                workspaceUri: "file:///Users/dev/demo",
                status: .done,
                stepCount: 48
            )
        ]
        XCTAssertTrue(
            store.pendingWaitingSteps(for: cid).isEmpty,
            "Superseded DONE summary must hide stale cached Waiting approval card"
        )
        XCTAssertFalse(store.isPendingApprovalSyncUnverified)
    }
}
