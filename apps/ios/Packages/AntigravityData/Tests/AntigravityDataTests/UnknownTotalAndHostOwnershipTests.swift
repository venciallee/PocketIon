import Foundation
import XCTest
@testable import AntigravityData

private final class UnknownTotalMockURLProtocolStorage: @unchecked Sendable {
    private let lock = NSLock()
    private var handler: (@Sendable (URLRequest) throws -> (HTTPURLResponse, Data))?
    private var asyncHandler: (@Sendable (URLRequest) async throws -> (HTTPURLResponse, Data))?

    func setHandler(_ handler: (@Sendable (URLRequest) throws -> (HTTPURLResponse, Data))?) {
        lock.lock()
        self.handler = handler
        self.asyncHandler = nil
        lock.unlock()
    }

    func setAsyncHandler(_ handler: (@Sendable (URLRequest) async throws -> (HTTPURLResponse, Data))?) {
        lock.lock()
        self.asyncHandler = handler
        self.handler = nil
        lock.unlock()
    }

    func currentSyncHandler() -> (@Sendable (URLRequest) throws -> (HTTPURLResponse, Data))? {
        lock.lock()
        defer { lock.unlock() }
        return handler
    }

    func currentAsyncHandler() -> (@Sendable (URLRequest) async throws -> (HTTPURLResponse, Data))? {
        lock.lock()
        defer { lock.unlock() }
        return asyncHandler
    }
}

private struct UnknownTotalSendableBox<T>: @unchecked Sendable {
    let value: T
}

private final class UnknownTotalMockURLProtocol: URLProtocol {
    static let storage = UnknownTotalMockURLProtocolStorage()
    private let taskLock = NSLock()
    private var loadingTask: Task<Void, Never>?

    override class func canInit(with request: URLRequest) -> Bool { true }
    override class func canonicalRequest(for request: URLRequest) -> URLRequest { request }

    static func readBody(from request: URLRequest) -> Data {
        if let body = request.httpBody { return body }
        guard let stream = request.httpBodyStream else { return Data() }
        stream.open()
        defer { stream.close() }
        var data = Data()
        var buf = [UInt8](repeating: 0, count: 4096)
        while stream.hasBytesAvailable {
            let n = stream.read(&buf, maxLength: buf.count)
            if n > 0 { data.append(buf, count: n) } else { break }
        }
        return data
    }

    override func startLoading() {
        var reqCopy = request
        reqCopy.httpBody = Self.readBody(from: request)
        let captured = reqCopy

        if let asyncHandler = Self.storage.currentAsyncHandler() {
            let protoBox = UnknownTotalSendableBox(value: self)
            let reqBox = UnknownTotalSendableBox(value: captured)
            let task = Task {
                do {
                    let (resp, body) = try await asyncHandler(reqBox.value)
                    guard !Task.isCancelled else { return }
                    let proto = protoBox.value
                    proto.client?.urlProtocol(proto, didReceive: resp, cacheStoragePolicy: .notAllowed)
                    proto.client?.urlProtocol(proto, didLoad: body)
                    proto.client?.urlProtocolDidFinishLoading(proto)
                } catch is CancellationError {
                    let proto = protoBox.value
                    proto.client?.urlProtocol(proto, didFailWithError: URLError(.cancelled))
                } catch {
                    let proto = protoBox.value
                    proto.client?.urlProtocol(proto, didFailWithError: error)
                }
            }
            taskLock.lock()
            loadingTask = task
            taskLock.unlock()
            return
        }

        guard let handler = Self.storage.currentSyncHandler() else {
            client?.urlProtocol(self, didFailWithError: URLError(.badURL))
            return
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

    override func stopLoading() {
        taskLock.lock()
        let task = loadingTask
        loadingTask = nil
        taskLock.unlock()
        task?.cancel()
    }
}

final class UnknownTotalAndHostOwnershipTests: XCTestCase {

    private struct WireCall: Sendable {
        let targetUuid: String
        let method: String
        let contentType: String
        let stepOffset: Int?
        let hasPageBounds: Bool
        let boundsStart: Int?
        let boundsEnd: Int?
    }

    private final class RecordedWireBox: @unchecked Sendable {
        private let lock = NSLock()
        private var items: [WireCall] = []

        func append(_ item: WireCall) {
            lock.lock()
            items.append(item)
            lock.unlock()
        }

        func clear() {
            lock.lock()
            items.removeAll()
            lock.unlock()
        }

        func snapshot() -> [WireCall] {
            lock.lock()
            defer { lock.unlock() }
            return items
        }
    }

    override func tearDown() {
        UnknownTotalMockURLProtocol.storage.setHandler(nil)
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

    private static func buildCachedSteps(_ indices: [Int], cascadeId: String) -> [CascadeStep] {
        indices.map { idx in
            if idx % 2 == 0 {
                return CascadeStep(
                    cascadeId: cascadeId,
                    stepIndex: idx,
                    type: .userInput,
                    status: .done,
                    userInput: "User turn #\(idx)"
                )
            } else {
                return CascadeStep(
                    cascadeId: cascadeId,
                    stepIndex: idx,
                    type: .plannerResponse,
                    status: .done,
                    plannerResponse: PlannerResponsePayload(response: "Assistant reply #\(idx)")
                )
            }
        }
    }

    private static func parseRelayCall(path: String, body: Data) -> WireCall {
        guard let arr = try? JSONSerialization.jsonObject(with: body) as? [Any],
              arr.count >= 4,
              let targetUuid = arr[0] as? String,
              let rpcPath = arr[1] as? String,
              let payloadB64 = arr[2] as? String else {
            return WireCall(targetUuid: "", method: "unknown", contentType: "", stepOffset: nil, hasPageBounds: false, boundsStart: nil, boundsEnd: nil)
        }
        let method = rpcPath.split(separator: "/").last.map(String.init) ?? rpcPath
        let innerBytes = Data(base64Encoded: payloadB64) ?? Data()
        var contentType = ""
        if let headers = arr[3] as? [[Any]] {
            for pair in headers where pair.count >= 2 {
                if let k = pair[0] as? String, k.caseInsensitiveCompare("content-type") == .orderedSame,
                   let v = pair[1] as? String {
                    contentType = v
                }
            }
        }
        if path.hasSuffix("/StreamProxyCommand") {
            let jsonData = innerBytes.count > 5 ? innerBytes.subdata(in: 5..<innerBytes.count) : Data("{}".utf8)
            let obj = (try? JSONSerialization.jsonObject(with: jsonData)) as? [String: Any]
            let bounds = obj?["initialStepsPageBounds"] as? [String: Any]
            return WireCall(
                targetUuid: targetUuid,
                method: method,
                contentType: contentType,
                stepOffset: nil,
                hasPageBounds: bounds != nil,
                boundsStart: bounds?["startIndex"] as? Int,
                boundsEnd: bounds?["endIndexExclusive"] as? Int
            )
        }
        let offset: Int? = (method == "GetCascadeTrajectorySteps" && contentType.lowercased().contains("proto"))
            ? decodeProtoStepOffset(innerBytes)
            : nil
        return WireCall(
            targetUuid: targetUuid,
            method: method,
            contentType: contentType,
            stepOffset: offset,
            hasPageBounds: false,
            boundsStart: nil,
            boundsEnd: nil
        )
    }

    private static func buildStreamSnapshotBoq(cascadeId: String, range: Range<Int>, totalLength: Int) -> Data {
        let idxStr = range.map(String.init).joined(separator: ",")
        let stepsStr = range.map { idx in
            #"{"type":"CORTEX_STEP_TYPE_PLANNER_RESPONSE","status":"CORTEX_STEP_STATUS_DONE","plannerResponse":{"response":"Stream step \#(idx)"}}"#
        }.joined(separator: ",")
        let frame = #"{"update":{"conversationId":"\#(cascadeId)","mainTrajectoryUpdate":{"stepsUpdate":{"indices":[\#(idxStr)],"totalLength":\#(totalLength),"steps":[\#(stepsStr)]}}}}"#
        let framed = ConnectEnvelope.encode(payload: Data(frame.utf8)) + ConnectEnvelope.encode(payload: Data("{}".utf8), flags: .endStream)
        let boq = #"["\#(framed.base64EncodedString())",[["content-type","application/connect+json"]]]"#
        return Data(boq.utf8)
    }

    private static func makeHTTPResponse(url: URL, status: Int, contentType: String = "application/json+protobuf") -> HTTPURLResponse {
        HTTPURLResponse(
            url: url,
            statusCode: status,
            httpVersion: "HTTP/1.1",
            headerFields: ["Content-Type": contentType]
        )!
    }

    private static func makeRelayClient(
        primaryUuid: String,
        primaryName: String = "demo01a2b3-dark-ray"
    ) -> AntigravityRPCClient {
        let config = URLSessionConfiguration.ephemeral
        config.protocolClasses = [UnknownTotalMockURLProtocol.self]
        let session = URLSession(configuration: config)
        let host = RemoteHostInstance(
            instanceId: primaryUuid,
            hostname: primaryName,
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/\(primaryUuid)")!,
            isOnline: true
        )
        return AntigravityRPCClient(
            host: host,
            sessionCookie: "SAPISID=test_sapisid; SID=test_sid",
            resolvedInstanceUuid: primaryUuid,
            relayApiKey: "AI" + "zaSySWIFTP01TESTKEY0000000000000000",
            urlSession: session
        )
    }

    func testIncident2715UnknownTotalWithCached2669To2693Delta404AndLoad500EmitsZeroUnboundedRequests() async throws {
        let cid = "cas-swift-2715-incident"
        let hostUuid = "inst-swift-2715-a"
        let box = RecordedWireBox()

        UnknownTotalMockURLProtocol.storage.setHandler { req in
            let url = req.url ?? URL(string: "https://antigravity.google.com")!
            let path = url.path
            if path.hasSuffix("/ListInstances") {
                return (
                    Self.makeHTTPResponse(url: url, status: 200),
                    Data(#"[[["\#(hostUuid)",["demo01a2b3-dark-ray","2.36.0",true],1,[1740000000,0]]],5]"#.utf8)
                )
            }
            let call = Self.parseRelayCall(path: path, body: req.httpBody ?? Data())
            box.append(call)
            if call.method == "GetCascadeTrajectorySteps" {
                let errB64 = Data(#"{"code":"not_found","message":"trajectory not found"}"#.utf8).base64EncodedString()
                return (
                    Self.makeHTTPResponse(url: url, status: 200),
                    Data(#"["\#(errB64)",[["content-type","application/json"]],404]"#.utf8)
                )
            }
            if call.method == "LoadTrajectory" {
                return (
                    Self.makeHTTPResponse(url: url, status: 500),
                    Data(#"[13,"internal: failed to load trajectory"]"#.utf8)
                )
            }
            return (Self.makeHTTPResponse(url: url, status: 500), Data())
        }

        let client = Self.makeRelayClient(primaryUuid: hostUuid)
        _ = try await client.resolveCloudRelayInstance()
        let cached = Self.buildCachedSteps(Array(2669..<2693), cascadeId: cid)

        do {
            _ = try await client.fetchAllTrajectorySteps(
                cascadeId: cid,
                knownStepCount: 0,
                isCloud: false,
                existingSteps: cached,
                preferTailOnly: true,
                totalKnowledge: .unknown,
                readIntent: .open
            )
            XCTFail("Expected LoadTrajectory 500 to throw")
        } catch let AntigravityRPCError.httpError(code, _) {
            XCTAssertEqual(code, 500)
        }

        let calls = box.snapshot()
        let stepCalls = calls.filter { $0.method == "GetCascadeTrajectorySteps" }
        XCTAssertEqual(stepCalls.compactMap(\.stepOffset), [2692], "Only bounded delta at 2692 should fire; NEVER stepOffset=0")
        XCTAssertTrue(calls.filter { $0.method == "GetCascadeTrajectory" }.isEmpty)
        let counters = await client.operationReadCountersSnapshot()
        XCTAssertEqual(counters.unboundedAttemptCount, 0, "unboundedAttemptCount must stay 0")
        XCTAssertGreaterThanOrEqual(counters.boundedReadCount, 1)
    }

    func testUnknownTotalCold3701UsesNegativeSliceAnd878HoleyUsesLowerBound() async throws {
        let hostUuid = "inst-swift-scale"
        let box = RecordedWireBox()

        // A. 878-step holey cache with known=0
        UnknownTotalMockURLProtocol.storage.setHandler { req in
            let url = req.url ?? URL(string: "https://antigravity.google.com")!
            if url.path.hasSuffix("/ListInstances") {
                return (
                    Self.makeHTTPResponse(url: url, status: 200),
                    Data(#"[[["\#(hostUuid)",["demo01a2b3-dark-ray","2.36.0",true],1,[1740000000,0]]],5]"#.utf8)
                )
            }
            let call = Self.parseRelayCall(path: url.path, body: req.httpBody ?? Data())
            box.append(call)
            let offset = call.stepOffset ?? 0
            let b64 = Self.buildBinaryChatSteps(offset..<878).base64EncodedString()
            return (
                Self.makeHTTPResponse(url: url, status: 200),
                Data(#"["\#(b64)",[["content-type","application/proto"]]]"#.utf8)
            )
        }

        let client = Self.makeRelayClient(primaryUuid: hostUuid)
        _ = try await client.resolveCloudRelayInstance()
        let holey = Self.buildCachedSteps(Array(0..<100) + Array(850..<878), cascadeId: "cas-swift-878")
        let steps878 = try await client.fetchAllTrajectorySteps(
            cascadeId: "cas-swift-878",
            knownStepCount: 0,
            existingSteps: holey,
            preferTailOnly: true
        )
        XCTAssertFalse(steps878.isEmpty)
        XCTAssertEqual(box.snapshot().filter { $0.method == "GetCascadeTrajectorySteps" }.compactMap(\.stepOffset), [858])
        let countersAfter878 = await client.operationReadCountersSnapshot()
        XCTAssertEqual(countersAfter878.unboundedAttemptCount, 0)

        // B. 3701-step cold open with known=0 -> negative tail slice on StreamAgentStateUpdates
        box.clear()
        UnknownTotalMockURLProtocol.storage.setHandler { req in
            let url = req.url ?? URL(string: "https://antigravity.google.com")!
            if url.path.hasSuffix("/ListInstances") {
                return (
                    Self.makeHTTPResponse(url: url, status: 200),
                    Data(#"[[["\#(hostUuid)",["demo01a2b3-dark-ray","2.36.0",true],1,[1740000000,0]]],5]"#.utf8)
                )
            }
            let call = Self.parseRelayCall(path: url.path, body: req.httpBody ?? Data())
            box.append(call)
            if call.method == "StreamAgentStateUpdates" {
                let start = call.boundsStart ?? 0
                XCTAssertLessThan(start, 0, "Cold unknown-total must use negative tail slice")
                let count = -start
                return (
                    Self.makeHTTPResponse(url: url, status: 200),
                    Self.buildStreamSnapshotBoq(cascadeId: "cas-swift-3701", range: (3701 - count)..<3701, totalLength: 3701)
                )
            }
            return (Self.makeHTTPResponse(url: url, status: 500), Data())
        }
        let steps3701 = try await client.fetchAllTrajectorySteps(
            cascadeId: "cas-swift-3701",
            knownStepCount: 0,
            existingSteps: [],
            preferTailOnly: true
        )
        XCTAssertFalse(steps3701.isEmpty)
        XCTAssertTrue(box.snapshot().filter { $0.method == "GetCascadeTrajectorySteps" && $0.stepOffset == 0 }.isEmpty)
        let countersAfter3701 = await client.operationReadCountersSnapshot()
        XCTAssertEqual(countersAfter3701.unboundedAttemptCount, 0)
    }

    func testStrictHostOwnershipBlocksDriftAndWritesNeverSwitchHost() async throws {
        let cid = "cas-swift-owned-a"
        let hostAUuid = "inst-swift-host-a"
        let hostBUuid = "inst-swift-host-b"
        let box = RecordedWireBox()

        UnknownTotalMockURLProtocol.storage.setHandler { req in
            let url = req.url ?? URL(string: "https://antigravity.google.com")!
            if url.path.hasSuffix("/ListInstances") {
                return (
                    Self.makeHTTPResponse(url: url, status: 200),
                    Data(#"[[["\#(hostAUuid)",["MacBook Pro","2.36.0",true],1,[1740000000,0]],["\#(hostBUuid)",["MacBook Pro","2.36.0",true],1,[1740000000,0]]],5]"#.utf8)
                )
            }
            let call = Self.parseRelayCall(path: url.path, body: req.httpBody ?? Data())
            box.append(call)
            let errB64 = Data(#"{"code":"not_found","message":"trajectory not found"}"#.utf8).base64EncodedString()
            return (
                Self.makeHTTPResponse(url: url, status: 200),
                Data(#"["\#(errB64)",[["content-type","application/json"]],404]"#.utf8)
            )
        }

        let client = Self.makeRelayClient(primaryUuid: hostAUuid, primaryName: "MacBook Pro")
        _ = try await client.resolveCloudRelayInstance()
        await client.recordPinnedInstance(for: cid, instanceUuid: hostAUuid)
        await client.markRelayInstanceDead(hostAUuid, reasonIsUnregistered: true)

        // Pin retained across cooldown; selection blocked (no drift to Host B despite colliding display name!)
        let pinned = await client.pinnedInstance(for: cid)
        XCTAssertEqual(pinned, hostAUuid)
        let selected = await client.selectReachableRelayUuid(
            preferred: hostAUuid,
            allowCrossHostFailover: false,
            isWrite: false,
            cascadeId: cid,
            pinnedTarget: hostAUuid
        )
        XCTAssertNil(selected)
        let traces = await client.targetSelectionTraceSnapshot()
        XCTAssertEqual(traces.last?.finalTarget, "none")
        XCTAssertTrue(traces.last?.selectionReason.contains("cooldown") == true)
        XCTAssertFalse(traces.last?.originalTarget.contains(hostAUuid) == true)

        // Local write returning 404 on Host A MUST NEVER speculatively switch to Host B!
        await client.clearRelayInstanceHealthCooldown(hostAUuid)
        _ = try await client.resolveCloudRelayInstance()
        box.clear()
        do {
            try await client.sendUserCascadeMessage(
                cascadeId: cid,
                message: "No drift write",
                modelId: "MODEL_PLACEHOLDER_M37",
                isCloud: false,
                instanceUuidOverride: hostAUuid
            )
            XCTFail("Expected 404")
        } catch {
            // expected
        }
        let sendTargets = box.snapshot().filter { $0.method == "SendUserCascadeMessage" }.map(\.targetUuid)
        XCTAssertFalse(sendTargets.isEmpty)
        XCTAssertTrue(sendTargets.allSatisfy { $0 == hostAUuid }, "Local write must never switch to Host B: \(sendTargets)")
    }

    func testGetRepoInfosTimeoutNeverIncrementsHostOfflineStrikes() async throws {
        let hostUuid = "inst-swift-repo-infos"
        XCTAssertTrue(AntigravityRPCClient.nonCriticalMetadataRpcMethods.contains("GetRepoInfos"))

        UnknownTotalMockURLProtocol.storage.setHandler { req in
            let url = req.url ?? URL(string: "https://antigravity.google.com")!
            if url.path.hasSuffix("/ListInstances") {
                return (
                    Self.makeHTTPResponse(url: url, status: 200),
                    Data(#"[[["\#(hostUuid)",["demo01a2b3-dark-ray","2.36.0",true],1,[1740000000,0]]],5]"#.utf8)
                )
            }
            return (
                Self.makeHTTPResponse(url: url, status: 504),
                Data(#"[4,"deadline_exceeded: timed out"]"#.utf8)
            )
        }

        let client = Self.makeRelayClient(primaryUuid: hostUuid)
        _ = try await client.resolveCloudRelayInstance()
        for _ in 0..<3 {
            _ = try? await client.callUnaryJSON(
                method: "GetRepoInfos",
                body: [:],
                instanceUuidOverride: hostUuid,
                timeoutInterval: 2.0
            )
        }
        let reachable = await client.selectReachableRelayUuid(preferred: hostUuid, allowCrossHostFailover: false)
        let shedding = await client.isMetadataSheddingActive()
        let resets = await client.transportPoolResetCount
        XCTAssertEqual(reachable, hostUuid)
        XCTAssertFalse(shedding)
        XCTAssertEqual(resets, 0)
    }

    func testFetchBoundedHistoryPageSharedBudgetAndProbeHostReachabilityNonBlockingPeer() async throws {
        let activeUuid = "inst-swift-active-fast"
        let slowPeerUuid = "inst-swift-slow-peer"
        let box = RecordedWireBox()

        // 1. Multi-host probe: active host answers in 40ms, slow peer stalls 4s -> active returns fast (< 0.8s)!
        UnknownTotalMockURLProtocol.storage.setAsyncHandler { req in
            let url = req.url ?? URL(string: "https://antigravity.google.com")!
            if url.path.hasSuffix("/ListInstances") {
                return (
                    Self.makeHTTPResponse(url: url, status: 200),
                    Data(#"[[["\#(activeUuid)",["mbp01a2b3c-dark-ray","2.36.0",true],1,[1740000000,0]],["\#(slowPeerUuid)",["imac99z8y7-blue-sky","2.36.0",true],1,[1740000000,0]]],5]"#.utf8)
                )
            }
            let call = Self.parseRelayCall(path: url.path, body: req.httpBody ?? Data())
            box.append(call)
            if call.targetUuid == slowPeerUuid {
                try await Task.sleep(nanoseconds: 4_000_000_000)
            } else {
                try await Task.sleep(nanoseconds: 40_000_000)
            }
            return (
                Self.makeHTTPResponse(url: url, status: 200),
                Data(#"["e30=",[["content-type","application/json"]]]"#.utf8)
            )
        }

        let client = Self.makeRelayClient(primaryUuid: activeUuid, primaryName: "mbp01a2b3c-dark-ray")
        await client.configureTestProbeBudgets(lightweightSeconds: 1.0, explicitSeconds: 1.5, peerFastJoinCapSeconds: 0.1)

        let probeStart = Date()
        let probe = try await client.probeHostReachability(
            allowCrossHostFallback: false,
            verifyEndToEnd: true
        )
        let probeElapsed = Date().timeIntervalSince(probeStart)
        XCTAssertTrue(probe.isSelectedHostOnline)
        XCTAssertLessThan(probeElapsed, 1.0, "Active host must NOT block behind slow peer, took \(probeElapsed)s")

        // 2. Bounded history page shares ONE monotonic budget. The clock jumps to 1.6s before its end once the first
        // read is out, so a slow machine cannot use up what the shrink retry needs. With a budget of its own that
        // retry would wait for the 30s answer below.
        box.clear()
        await client.configureTestBoundedPageBudgets(totalSeconds: 60, singleAttemptCapSeconds: 1, minShrinkBudgetSeconds: 0.15)
        let clockStart = await client.monotonicClockMs()
        await client.configureTestMonotonicClock {
            let isFirstReadOut = box.snapshot().contains { $0.method == "StreamAgentStateUpdates" }
            return clockStart + (isFirstReadOut ? 58_400 : 0)
        }
        UnknownTotalMockURLProtocol.storage.setAsyncHandler { req in
            let url = req.url ?? URL(string: "https://antigravity.google.com")!
            if url.path.hasSuffix("/ListInstances") {
                return (
                    Self.makeHTTPResponse(url: url, status: 200),
                    Data(#"[[["\#(activeUuid)",["mbp01a2b3c-dark-ray","2.36.0",true],1,[1740000000,0]]],5]"#.utf8)
                )
            }
            let call = Self.parseRelayCall(path: url.path, body: req.httpBody ?? Data())
            box.append(call)
            try await Task.sleep(nanoseconds: 30_000_000_000)
            return (Self.makeHTTPResponse(url: url, status: 504), Data())
        }

        let pageStart = Date()
        do {
            _ = try await client.fetchBoundedHistoryPage(
                cascadeId: "cas-swift-page-budget",
                startIndex: 100,
                endIndexExclusive: 120,
                knownStepCount: 200
            )
            XCTFail("Expected 504 timeout")
        } catch let AntigravityRPCError.httpError(code, _) {
            XCTAssertEqual(code, 504)
        }
        let pageElapsed = Date().timeIntervalSince(pageStart)
        XCTAssertLessThan(pageElapsed, 15, "Bounded page must share single monotonic budget, took \(pageElapsed)s")
        let pageCalls = box.snapshot().filter { $0.method == "StreamAgentStateUpdates" }
        XCTAssertEqual(pageCalls.count, 2, "Expected 1 initial fetch + 1 shrink retry")
        XCTAssertEqual(pageCalls.first?.boundsStart, 100)
        XCTAssertEqual(pageCalls.last?.boundsStart, 110)
    }

    func testNonVoterTimeoutsNeverPoisonPeerHost() async throws {
        let primaryUuid = "inst-swift-voter-primary"
        let peerUuid = "inst-swift-voter-peer"
        let nonVoterMethods = [
            "UpdateConversationAnnotations",
            "GetTurnDiff",
            "ListBackgroundTasks",
            "GetAllCascadeTrajectories",
        ]
        for method in nonVoterMethods {
            XCTAssertFalse(AntigravityRPCClient.hostHealthVoterProxyMethods.contains(method))
        }

        let box = RecordedWireBox()
        UnknownTotalMockURLProtocol.storage.setHandler { req in
            let url = req.url ?? URL(string: "https://antigravity.google.com")!
            if url.path.hasSuffix("/ListInstances") {
                return (
                    Self.makeHTTPResponse(url: url, status: 200),
                    Data(#"[[["\#(primaryUuid)",["mbp01a2b3c-dark-ray","2.36.0",true],1,[1740000000,0]],["\#(peerUuid)",["imac99z8y7-blue-sky","2.36.0",true],1,[1740000000,0]]],5]"#.utf8)
                )
            }
            let call = Self.parseRelayCall(path: url.path, body: req.httpBody ?? Data())
            box.append(call)
            if nonVoterMethods.contains(call.method) {
                return (
                    Self.makeHTTPResponse(url: url, status: 504),
                    Data(#"[4,"deadline_exceeded: timed out"]"#.utf8)
                )
            }
            if call.method == "GetCascadeTrajectorySteps" {
                let b64 = Self.buildBinaryChatSteps(0..<5).base64EncodedString()
                return (
                    Self.makeHTTPResponse(url: url, status: 200),
                    Data(#"["\#(b64)",[["content-type","application/proto"]]]"#.utf8)
                )
            }
            return (
                Self.makeHTTPResponse(url: url, status: 200),
                Data(#"["e30=",[["content-type","application/json"]]]"#.utf8)
            )
        }

        let client = Self.makeRelayClient(primaryUuid: primaryUuid, primaryName: "mbp01a2b3c-dark-ray")
        _ = try await client.resolveCloudRelayInstance()

        for method in nonVoterMethods {
            box.clear()
            for _ in 0..<5 {
                do {
                    _ = try await client.callUnaryJSON(
                        method: method,
                        body: [:],
                        instanceUuidOverride: peerUuid,
                        allowCrossHostFailover: false,
                        timeoutInterval: 8.0
                    )
                    XCTFail("Expected HTTP 504 for \(method)")
                } catch {
                    // expected transient failure
                }
            }

            let peerStatus = await client.cachedRelayInstances.first(where: { $0.uuid == peerUuid })?.status
            let inCooldown = await client.isRelayInstanceInTimeoutCooldown(peerUuid)
            let failureStrikes = await client.consecutiveTransientProbeFailuresByUuid[peerUuid]
            XCTAssertEqual(peerStatus, .connected, "\(method) timeouts must keep peer reachable")
            XCTAssertFalse(inCooldown, "\(method) timeouts must never put peer into timeout cooldown")
            XCTAssertNil(failureStrikes, "\(method) timeouts must not accumulate transient health strikes")

            let steps = try await client.fetchTrajectoryStepsProtobuf(
                cascadeId: "cas-swift-peer-\(method)",
                startIndex: 0,
                endIndex: 5,
                instanceUuidOverride: peerUuid,
                allowCrossHostFailover: false,
                allowNonCriticalRepair: false,
                repairUnknownSteps: false
            )
            XCTAssertEqual(steps.count, 5)
            XCTAssertTrue(
                box.snapshot().contains { $0.method == "GetCascadeTrajectorySteps" && $0.targetUuid == peerUuid },
                "GetCascadeTrajectorySteps to peer must hit wire after \(method) timeouts"
            )
        }

        // Client-side URLError(.timedOut) on GetTurnDiff / ListBackgroundTasks must also never
        // poison the peer's reachability or timeout cooldown.
        UnknownTotalMockURLProtocol.storage.setHandler { _ in
            throw URLError(.timedOut)
        }
        let coldClient = Self.makeRelayClient(primaryUuid: primaryUuid, primaryName: "mbp01a2b3c-dark-ray")
        await coldClient.seedRelayState(
            resolvedInstanceUuid: primaryUuid,
            authUser: "0",
            relayApiKey: "AI" + "zaSyVALIDKEY0000000000000000000000000",
            relayInstances: [
                RelayInstanceInfo(uuid: primaryUuid, name: "mbp01a2b3c-dark-ray", status: .connected),
                RelayInstanceInfo(uuid: peerUuid, name: "imac99z8y7-blue-sky", status: .connected),
            ]
        )
        for method in ["GetTurnDiff", "ListBackgroundTasks"] {
            for _ in 0..<2 {
                _ = try? await coldClient.callUnaryJSON(
                    method: method,
                    body: [:],
                    instanceUuidOverride: peerUuid,
                    allowCrossHostFailover: false,
                    timeoutInterval: 8.0
                )
            }
        }
        let coldPeerStatus = await coldClient.cachedRelayInstances.first(where: { $0.uuid == peerUuid })?.status
        let coldCooldown = await coldClient.isRelayInstanceInTimeoutCooldown(peerUuid)
        let coldStrikes = await coldClient.consecutiveTransientProbeFailuresByUuid[peerUuid]
        XCTAssertEqual(coldPeerStatus, .connected, "Client timeout on GetTurnDiff/ListBackgroundTasks must keep peer reachable")
        XCTAssertFalse(coldCooldown, "Client timeout on GetTurnDiff/ListBackgroundTasks must not put peer in cooldown")
        XCTAssertNil(coldStrikes, "Client timeout on GetTurnDiff/ListBackgroundTasks must not accumulate health strikes")
    }

    func testPrimaryAndPeerShareTransientVoterThreshold() async throws {
        XCTAssertEqual(AntigravityRPCClient.hostHealthVoterProxyMethods, ["GetWorkspaceInfos"])
        let primaryUuid = "inst-swift-threshold-primary"
        let peerUuid = "inst-swift-threshold-peer"

        UnknownTotalMockURLProtocol.storage.setHandler { req in
            let url = req.url ?? URL(string: "https://antigravity.google.com")!
            if url.path.hasSuffix("/ListInstances") {
                return (
                    Self.makeHTTPResponse(url: url, status: 200),
                    Data(#"[[["\#(primaryUuid)",["mbp01a2b3c-dark-ray","2.36.0",true],1,[1740000000,0]],["\#(peerUuid)",["imac99z8y7-blue-sky","2.36.0",true],1,[1740000000,0]]],5]"#.utf8)
                )
            }
            return (
                Self.makeHTTPResponse(url: url, status: 504),
                Data(#"[4,"deadline_exceeded: timed out"]"#.utf8)
            )
        }

        for targetUuid in [primaryUuid, peerUuid] {
            let client = Self.makeRelayClient(primaryUuid: primaryUuid, primaryName: "mbp01a2b3c-dark-ray")
            _ = try await client.resolveCloudRelayInstance()

            // Strike 1 on voter method: leaves host out of cooldown for both primary and peer.
            _ = try? await client.callUnaryJSON(
                method: "GetWorkspaceInfos",
                body: [:],
                instanceUuidOverride: targetUuid,
                allowCrossHostFailover: false,
                timeoutInterval: 8.0
            )
            let cooldownAfter1 = await client.isRelayInstanceInTimeoutCooldown(targetUuid)
            XCTAssertFalse(cooldownAfter1, "1st voter timeout must leave \(targetUuid) out of cooldown")

            // Strike 2 on voter method: enters cooldown equally for primary and peer.
            _ = try? await client.callUnaryJSON(
                method: "GetWorkspaceInfos",
                body: [:],
                instanceUuidOverride: targetUuid,
                allowCrossHostFailover: false,
                timeoutInterval: 8.0
            )
            let cooldownAfter2 = await client.isRelayInstanceInTimeoutCooldown(targetUuid)
            XCTAssertTrue(cooldownAfter2, "2nd voter timeout must put \(targetUuid) into cooldown")
        }
    }

    func testTunnelUnavailableFromNonVoterImmediatelyMarksHostDisconnected() async throws {
        let primaryUuid = "inst-swift-tunnel-primary"
        let peerUuid = "inst-swift-tunnel-peer"
        let boqTunnelNotFound = #"[,[9,"tunnel not found",[["type.googleapis.com/google.rpc.ErrorInfo",["TUNNEL_UNAVAILABLE","cloudcode-pa.googleapis.com"]]]]]"#

        UnknownTotalMockURLProtocol.storage.setHandler { req in
            let url = req.url ?? URL(string: "https://antigravity.google.com")!
            if url.path.hasSuffix("/ListInstances") {
                return (
                    Self.makeHTTPResponse(url: url, status: 200),
                    Data(#"[[["\#(primaryUuid)",["mbp01a2b3c-dark-ray","2.36.0",true],1,[1740000000,0]],["\#(peerUuid)",["imac99z8y7-blue-sky","2.36.0",true],1,[1740000000,0]]],5]"#.utf8)
                )
            }
            return (
                Self.makeHTTPResponse(url: url, status: 400),
                Data(boqTunnelNotFound.utf8)
            )
        }

        let client = Self.makeRelayClient(primaryUuid: primaryUuid, primaryName: "mbp01a2b3c-dark-ray")
        _ = try await client.resolveCloudRelayInstance()
        _ = try? await client.callUnaryJSON(
            method: "UpdateConversationAnnotations",
            body: [:],
            instanceUuidOverride: peerUuid,
            allowCrossHostFailover: false,
            timeoutInterval: 8.0
        )

        let peerStatus = await client.cachedRelayInstances.first(where: { $0.uuid == peerUuid })?.status
        let primaryStatus = await client.cachedRelayInstances.first(where: { $0.uuid == primaryUuid })?.status
        let selectedPeer = await client.selectReachableRelayUuid(preferred: peerUuid, allowCrossHostFailover: false)
        XCTAssertEqual(peerStatus, .disconnected, "Single TUNNEL_UNAVAILABLE from non-voter must mark peer disconnected")
        XCTAssertEqual(primaryStatus, .connected)
        XCTAssertNil(selectedPeer)
    }

    func testFederatedRefreshTimeoutsDoNotPutPeerHostIntoCooldown() async throws {
        let hostAUuid = "inst-swift-fed-a"
        let hostBUuid = "inst-swift-fed-b"
        let box = RecordedWireBox()

        let wsAB64 = Data(
            #"{"workspaces":[{"workspaceUri":"file:///workspace/project-a","displayName":"project-a"}]}"#.utf8
        ).base64EncodedString()
        let trajAB64 = Data(
            #"{"trajectories":[{"cascadeId":"cas-fed-a-1","title":"Host A Task","workspaceUri":"file:///workspace/project-a","stepCount":4}]}"#.utf8
        ).base64EncodedString()
        let stepsBB64 = Self.buildBinaryChatSteps(0..<5).base64EncodedString()

        UnknownTotalMockURLProtocol.storage.setHandler { req in
            let url = req.url ?? URL(string: "https://antigravity.google.com")!
            if url.path.hasSuffix("/ListInstances") {
                return (
                    Self.makeHTTPResponse(url: url, status: 200),
                    Data(#"[[["\#(hostAUuid)",["mbp01a2b3c-dark-ray","2.36.0",true],1,[1740000000,0]],["\#(hostBUuid)",["imac99z8y7-blue-sky","2.36.0",true],1,[1740000000,0]]],5]"#.utf8)
                )
            }
            let call = Self.parseRelayCall(path: url.path, body: req.httpBody ?? Data())
            box.append(call)
            if call.targetUuid == hostAUuid {
                if call.method == "GetWorkspaceInfos" {
                    return (
                        Self.makeHTTPResponse(url: url, status: 200),
                        Data(#"["\#(wsAB64)",[["content-type","application/json"]]]"#.utf8)
                    )
                }
                if call.method == "GetAllCascadeTrajectories" {
                    return (
                        Self.makeHTTPResponse(url: url, status: 200),
                        Data(#"["\#(trajAB64)",[["content-type","application/json"]]]"#.utf8)
                    )
                }
            }
            if call.targetUuid == hostBUuid {
                if call.method == "GetAllCascadeTrajectories" {
                    return (
                        Self.makeHTTPResponse(url: url, status: 504),
                        Data(#"[4,"deadline_exceeded: timed out"]"#.utf8)
                    )
                }
                if call.method == "GetWorkspaceInfos" {
                    return (
                        Self.makeHTTPResponse(url: url, status: 500),
                        Data(#"[13,"internal: busy"]"#.utf8)
                    )
                }
                if call.method == "GetCascadeTrajectorySteps" {
                    return (
                        Self.makeHTTPResponse(url: url, status: 200),
                        Data(#"["\#(stepsBB64)",[["content-type","application/proto"]]]"#.utf8)
                    )
                }
            }
            return (
                Self.makeHTTPResponse(url: url, status: 200),
                Data(#"["e30=",[["content-type","application/json"]]]"#.utf8)
            )
        }

        let client = Self.makeRelayClient(primaryUuid: hostAUuid, primaryName: "mbp01a2b3c-dark-ray")
        _ = try await client.resolveCloudRelayInstance()

        for attempt in 1...2 {
            box.clear()
            let refresh = try await client.fetchFederatedWorkspacesAndSummaries(
                includeLocal: true,
                includeCloud: false,
                includeJetboxSnapshot: false
            )
            XCTAssertEqual(refresh.succeededInstanceUuids, Set([hostAUuid]), "Refresh #\(attempt) should merge host A")
            XCTAssertTrue(
                refresh.workspaces.contains { $0.displayName == "project-a" && $0.originInstanceUuid == hostAUuid },
                "Host A workspace should be merged on refresh #\(attempt)"
            )
            XCTAssertTrue(
                refresh.summaries.contains { $0.cascadeId == "cas-fed-a-1" && $0.originInstanceUuid == hostAUuid },
                "Host A summary should be merged on refresh #\(attempt)"
            )
            XCTAssertTrue(
                box.snapshot().contains { $0.targetUuid == hostBUuid && $0.method == "GetAllCascadeTrajectories" },
                "Host B list read should have been attempted on refresh #\(attempt)"
            )
        }

        let inTimeoutCooldown = await client.isRelayInstanceInTimeoutCooldown(hostBUuid)
        let timedOutUntil = await client.timedOutInstanceUntilByUuid[hostBUuid]
        let failureStrikes = await client.consecutiveTransientProbeFailuresByUuid[hostBUuid] ?? 0
        let peerStatus = await client.cachedRelayInstances.first(where: { $0.uuid == hostBUuid })?.status
        XCTAssertFalse(inTimeoutCooldown, "Two failed federated refreshes must not put host B into timeout cooldown")
        XCTAssertNil(timedOutUntil, "timedOutInstanceUntilByUuid must stay nil for host B")
        XCTAssertEqual(failureStrikes, 0, "Transient failures inside federated refresh must not increment strike counter")
        XCTAssertEqual(peerStatus, .connected, "Host B cached status must remain unchanged")

        box.clear()
        let steps = try await client.fetchTrajectoryStepsProtobuf(
            cascadeId: "cas-fed-b-1",
            startIndex: 0,
            endIndex: 5,
            instanceUuidOverride: hostBUuid,
            allowCrossHostFailover: false,
            allowNonCriticalRepair: false,
            repairUnknownSteps: false
        )
        XCTAssertEqual(steps.count, 5)
        XCTAssertTrue(
            box.snapshot().contains { $0.targetUuid == hostBUuid && $0.method == "GetCascadeTrajectorySteps" },
            "Following ordinary request to host B must hit the wire instead of being refused locally"
        )
    }

    func testFederatedRefreshTransientFailureDropsOnlyVerification() async throws {
        let hostAUuid = "inst-swift-verify-a"
        let hostBUuid = "inst-swift-verify-b"
        let failHostB = LockedFlag()

        let wsAB64 = Data(
            #"{"workspaces":[{"workspaceUri":"file:///workspace/project-a","displayName":"project-a"}]}"#.utf8
        ).base64EncodedString()
        let trajAB64 = Data(
            #"{"trajectories":[{"cascadeId":"cas-verify-a-1","title":"Host A Task","workspaceUri":"file:///workspace/project-a","stepCount":2}]}"#.utf8
        ).base64EncodedString()

        UnknownTotalMockURLProtocol.storage.setHandler { req in
            let url = req.url ?? URL(string: "https://antigravity.google.com")!
            if url.path.hasSuffix("/ListInstances") {
                return (
                    Self.makeHTTPResponse(url: url, status: 200),
                    Data(#"[[["\#(hostAUuid)",["mbp01a2b3c-dark-ray","2.36.0",true],1,[1740000000,0]],["\#(hostBUuid)",["imac99z8y7-blue-sky","2.36.0",true],1,[1740000000,0]]],5]"#.utf8)
                )
            }
            let call = Self.parseRelayCall(path: url.path, body: req.httpBody ?? Data())
            if call.targetUuid == hostAUuid {
                if call.method == "GetWorkspaceInfos" {
                    return (
                        Self.makeHTTPResponse(url: url, status: 200),
                        Data(#"["\#(wsAB64)",[["content-type","application/json"]]]"#.utf8)
                    )
                }
                if call.method == "GetAllCascadeTrajectories" {
                    return (
                        Self.makeHTTPResponse(url: url, status: 200),
                        Data(#"["\#(trajAB64)",[["content-type","application/json"]]]"#.utf8)
                    )
                }
            }
            if call.targetUuid == hostBUuid && failHostB.get() {
                if call.method == "GetAllCascadeTrajectories" {
                    return (
                        Self.makeHTTPResponse(url: url, status: 504),
                        Data(#"[4,"deadline_exceeded: timed out"]"#.utf8)
                    )
                }
                return (
                    Self.makeHTTPResponse(url: url, status: 500),
                    Data(#"[13,"internal: busy"]"#.utf8)
                )
            }
            return (
                Self.makeHTTPResponse(url: url, status: 200),
                Data(#"["e30=",[["content-type","application/json"]]]"#.utf8)
            )
        }

        let client = Self.makeRelayClient(primaryUuid: hostAUuid, primaryName: "mbp01a2b3c-dark-ray")
        _ = try await client.resolveCloudRelayInstance()

        let probeOutcome = try await client.probeRelayInstanceLiveness(instanceUuid: hostBUuid)
        XCTAssertEqual(probeOutcome, .alive)
        let verifiedBefore = await client.lastEndToEndVerifiedAtByUuid[hostBUuid]
        let strikesBefore = await client.consecutiveTransientProbeFailuresByUuid[hostBUuid] ?? 0
        XCTAssertNotNil(verifiedBefore, "Host B should be verified end to end before the refresh")
        XCTAssertEqual(strikesBefore, 0)

        failHostB.set(true)
        let refresh = try await client.fetchFederatedWorkspacesAndSummaries(
            includeLocal: true,
            includeCloud: false,
            includeJetboxSnapshot: false
        )
        XCTAssertEqual(refresh.succeededInstanceUuids, Set([hostAUuid]))

        let verifiedAfter = await client.lastEndToEndVerifiedAtByUuid[hostBUuid]
        let recentlyVerifiedAfter = await client.isRelayInstanceRecentlyVerified(hostBUuid)
        let strikesAfter = await client.consecutiveTransientProbeFailuresByUuid[hostBUuid] ?? 0
        let inTimeoutCooldown = await client.isRelayInstanceInTimeoutCooldown(hostBUuid)
        let peerStatus = await client.cachedRelayInstances.first(where: { $0.uuid == hostBUuid })?.status
        XCTAssertNil(verifiedAfter, "Transient failure inside federated refresh must remove B's E2E verification mark")
        XCTAssertFalse(recentlyVerifiedAfter)
        XCTAssertEqual(strikesAfter, 0, "Transient failure counter for B must remain 0")
        XCTAssertFalse(inTimeoutCooldown, "B must not enter timeout cooldown")
        XCTAssertEqual(peerStatus, .connected, "B's cached status must remain unchanged")
    }

    func testFederatedRefreshUnregisteredHostIsStillMarkedOffline() async throws {
        let hostAUuid = "inst-swift-unreg-a"
        let hostBUuid = "inst-swift-unreg-b"
        let boqTunnelNotFound = #"[,[9,"tunnel not found",[["type.googleapis.com/google.rpc.ErrorInfo",["TUNNEL_UNAVAILABLE","cloudcode-pa.googleapis.com"]]]]]"#

        let wsAB64 = Data(
            #"{"workspaces":[{"workspaceUri":"file:///workspace/project-a","displayName":"project-a"}]}"#.utf8
        ).base64EncodedString()
        let trajAB64 = Data(
            #"{"trajectories":[{"cascadeId":"cas-unreg-a-1","title":"Host A Task","workspaceUri":"file:///workspace/project-a","stepCount":2}]}"#.utf8
        ).base64EncodedString()

        UnknownTotalMockURLProtocol.storage.setHandler { req in
            let url = req.url ?? URL(string: "https://antigravity.google.com")!
            if url.path.hasSuffix("/ListInstances") {
                return (
                    Self.makeHTTPResponse(url: url, status: 200),
                    Data(#"[[["\#(hostAUuid)",["mbp01a2b3c-dark-ray","2.36.0",true],1,[1740000000,0]],["\#(hostBUuid)",["imac99z8y7-blue-sky","2.36.0",true],1,[1740000000,0]]],5]"#.utf8)
                )
            }
            let call = Self.parseRelayCall(path: url.path, body: req.httpBody ?? Data())
            if call.targetUuid == hostAUuid {
                if call.method == "GetWorkspaceInfos" {
                    return (
                        Self.makeHTTPResponse(url: url, status: 200),
                        Data(#"["\#(wsAB64)",[["content-type","application/json"]]]"#.utf8)
                    )
                }
                if call.method == "GetAllCascadeTrajectories" {
                    return (
                        Self.makeHTTPResponse(url: url, status: 200),
                        Data(#"["\#(trajAB64)",[["content-type","application/json"]]]"#.utf8)
                    )
                }
            }
            if call.targetUuid == hostBUuid {
                return (
                    Self.makeHTTPResponse(url: url, status: 400),
                    Data(boqTunnelNotFound.utf8)
                )
            }
            return (
                Self.makeHTTPResponse(url: url, status: 200),
                Data(#"["e30=",[["content-type","application/json"]]]"#.utf8)
            )
        }

        let client = Self.makeRelayClient(primaryUuid: hostAUuid, primaryName: "mbp01a2b3c-dark-ray")
        _ = try await client.resolveCloudRelayInstance()

        let refresh = try await client.fetchFederatedWorkspacesAndSummaries(
            includeLocal: true,
            includeCloud: false,
            includeJetboxSnapshot: false
        )

        XCTAssertEqual(refresh.succeededInstanceUuids, Set([hostAUuid]))
        XCTAssertTrue(refresh.workspaces.contains { $0.displayName == "project-a" && $0.originInstanceUuid == hostAUuid })
        XCTAssertTrue(refresh.summaries.contains { $0.cascadeId == "cas-unreg-a-1" && $0.originInstanceUuid == hostAUuid })

        let peerStatus = await client.cachedRelayInstances.first(where: { $0.uuid == hostBUuid })?.status
        let returnedPeerStatus = refresh.availableRelayInstances.first(where: { $0.uuid == hostBUuid })?.status
        let primaryStatus = await client.cachedRelayInstances.first(where: { $0.uuid == hostAUuid })?.status
        let inDeadCooldown = await client.isRelayInstanceInDeadCooldown(hostBUuid)
        let selectedPeer = await client.selectReachableRelayUuid(preferred: hostBUuid, allowCrossHostFailover: false)

        XCTAssertEqual(peerStatus, .disconnected, "Unregistered host B must be marked disconnected")
        XCTAssertEqual(returnedPeerStatus, .disconnected)
        XCTAssertEqual(primaryStatus, .connected, "Healthy host A must stay connected")
        XCTAssertTrue(inDeadCooldown, "Unregistered host B must enter dead cooldown")
        XCTAssertNil(selectedPeer, "Offline host B must not be selected as reachable")
    }
}

private final class LockedFlag: @unchecked Sendable {
    private let lock = NSLock()
    private var value = false

    func get() -> Bool {
        lock.lock()
        defer { lock.unlock() }
        return value
    }

    func set(_ newValue: Bool) {
        lock.lock()
        value = newValue
        lock.unlock()
    }
}
