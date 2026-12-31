import XCTest
@testable import AntigravityData

final class RelayProbeAndNetworkHandoffRegressionTests: XCTestCase {

    func testOtherInterfaceNamesAreDeduplicatedInFingerprint() {
        let singleUtun = NetworkPathObserver.mapPathComponents(
            isSatisfied: true,
            usesWifi: true,
            usesCellular: false,
            usesWired: false,
            usesLoopback: false,
            usesOther: true,
            otherInterfaceNames: ["utun4"],
            isExpensive: false,
            isConstrained: false
        )
        let duplicatedUtun = NetworkPathObserver.mapPathComponents(
            isSatisfied: true,
            usesWifi: true,
            usesCellular: false,
            usesWired: false,
            usesLoopback: false,
            usesOther: true,
            otherInterfaceNames: ["utun4", "utun4", " utun4 "],
            isExpensive: false,
            isConstrained: false
        )
        let multiUtun = NetworkPathObserver.mapPathComponents(
            isSatisfied: true,
            usesWifi: true,
            usesCellular: false,
            usesWired: false,
            usesLoopback: false,
            usesOther: true,
            otherInterfaceNames: ["utun5", "utun4", "utun4"],
            isExpensive: false,
            isConstrained: false
        )

        XCTAssertEqual(singleUtun.interfaceFingerprint, "wifi+other:utun4")
        XCTAssertEqual(duplicatedUtun.interfaceFingerprint, "wifi+other:utun4")
        XCTAssertEqual(multiUtun.interfaceFingerprint, "wifi+other:utun4,utun5")
    }

    @MainActor
    func testTransientUtunBounceWithinSettleWindowPreservesActiveSummaryStream() async {
        let host = RemoteHostInstance(
            instanceId: "demo-mac-bounce-v2",
            hostname: "host-alpha",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/demo-mac-bounce-v2")!,
            isOnline: true
        )
        let store = AntigravitySessionStore(hosts: [host], activeHost: host, createInitialRPCClient: false)
        store.isVerificationMode = false
        store.isNetworkingSuspended = false
        store.isDeviceNetworkReachable = true
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.networkHandoffSettleSeconds = 0.12

        let basePath = NetworkReachabilityStatus.satisfied(
            interfaceFingerprint: "wifi+other:utun4",
            isExpensive: false,
            isConstrained: false
        )
        let flapPath = NetworkReachabilityStatus.satisfied(
            interfaceFingerprint: "wifi+other:utun4,utun5",
            isExpensive: false,
            isConstrained: false
        )

        store.handleNetworkPathChange(basePath)
        let streamSentinel = Task<Void, Never> {
            try? await Task.sleep(nanoseconds: 5_000_000_000)
        }
        store.localSummaryStreamTasks[host.instanceId] = streamSentinel
        defer { streamSentinel.cancel() }

        // Bounce A -> B -> A within settle window.
        store.handleNetworkPathChange(flapPath)
        XCTAssertFalse(
            streamSentinel.isCancelled,
            "Summary stream must not be cancelled before the handoff settle window completes"
        )
        try? await Task.sleep(nanoseconds: 30_000_000)
        store.handleNetworkPathChange(basePath)
        await store.networkPathReconnectTask?.value

        XCTAssertFalse(
            streamSentinel.isCancelled,
            "Transient utun bounce back to settled fingerprint must preserve the active summary stream"
        )
        XCTAssertTrue(
            store.recentConnectionDiagnostics.contains { $0.code == "network-handoff-absorbed" },
            "Expected network-handoff-absorbed diagnostic event"
        )
    }

    func testSwiftFallbackMultiHostSelectedTargetTransientTimeoutThrows504InsteadOfFlippingOffline() async throws {
        let validKey = "AI" + "zaSySWIFTMULTI00000000000000000000000"
        let selectedUuid = "11111111-swift-selected-v2"
        let unprobedPeerUuid = "22222222-swift-peer-v2"

        final class ModeBox: @unchecked Sendable {
            private let lock = NSLock()
            private var _mode = "ok"
            var mode: String {
                get { lock.lock(); defer { lock.unlock() }; return _mode }
                set { lock.lock(); _mode = newValue; lock.unlock() }
            }
        }
        let box = ModeBox()

        final class MultiHostProbeMockProtocol: URLProtocol, @unchecked Sendable {
            private static let lock = NSLock()
            nonisolated(unsafe) private static var handler: ((URLRequest) -> (HTTPURLResponse, Data))?

            static func setHandler(_ block: ((URLRequest) -> (HTTPURLResponse, Data))?) {
                lock.lock()
                handler = block
                lock.unlock()
            }

            override class func canInit(with request: URLRequest) -> Bool { true }
            override class func canonicalRequest(for request: URLRequest) -> URLRequest { request }

            override func startLoading() {
                Self.lock.lock()
                let block = Self.handler
                Self.lock.unlock()
                guard let block else {
                    client?.urlProtocol(self, didFailWithError: URLError(.badServerResponse))
                    return
                }
                let (response, data) = block(request)
                client?.urlProtocol(self, didReceive: response, cacheStoragePolicy: .notAllowed)
                client?.urlProtocol(self, didLoad: data)
                client?.urlProtocolDidFinishLoading(self)
            }

            override func stopLoading() {}
        }

        MultiHostProbeMockProtocol.setHandler { request in
            let url = request.url!
            let path = url.path
            if path.hasSuffix("/ListInstances") {
                let body = """
                [[["\(selectedUuid)",["host-alpha","2.34.0",true],1,[1740000000,0]],["\(unprobedPeerUuid)",["host-beta","2.34.0",true],1,[1740000000,0]]],5]
                """
                let resp = HTTPURLResponse(
                    url: url,
                    statusCode: 200,
                    httpVersion: nil,
                    headerFields: ["Content-Type": "application/json+protobuf"]
                )!
                return (resp, Data(body.utf8))
            }
            if path.hasSuffix("/ProxyCommand") {
                let bodyData: Data = {
                    if let body = request.httpBody { return body }
                    guard let stream = request.httpBodyStream else { return Data() }
                    stream.open()
                    defer { stream.close() }
                    var collected = Data()
                    var buf = [UInt8](repeating: 0, count: 4096)
                    while stream.hasBytesAvailable {
                        let read = stream.read(&buf, maxLength: buf.count)
                        if read <= 0 { break }
                        collected.append(buf, count: read)
                    }
                    return collected
                }()
                let bodyStr = String(data: bodyData, encoding: .utf8) ?? ""
                if bodyStr.contains(unprobedPeerUuid) {
                    let resp = HTTPURLResponse(
                        url: url,
                        statusCode: 200,
                        httpVersion: nil,
                        headerFields: ["Content-Type": "application/json+protobuf"]
                    )!
                    return (resp, Data(#"["e30=",[["content-type","application/json"]]]"#.utf8))
                }
                if box.mode == "ok" {
                    let resp = HTTPURLResponse(
                        url: url,
                        statusCode: 200,
                        httpVersion: nil,
                        headerFields: ["Content-Type": "application/json+protobuf"]
                    )!
                    return (resp, Data(#"["e30=",[["content-type","application/json"]]]"#.utf8))
                }
                let resp = HTTPURLResponse(
                    url: url,
                    statusCode: 504,
                    httpVersion: nil,
                    headerFields: ["Content-Type": "text/plain"]
                )!
                return (resp, Data("gateway timeout".utf8))
            }
            let resp = HTTPURLResponse(url: url, statusCode: 404, httpVersion: nil, headerFields: nil)!
            return (resp, Data())
        }
        defer { MultiHostProbeMockProtocol.setHandler(nil) }

        let sessionConfig = URLSessionConfiguration.ephemeral
        sessionConfig.protocolClasses = [MultiHostProbeMockProtocol.self]
        let session = URLSession(configuration: sessionConfig)

        let host = RemoteHostInstance(
            instanceId: selectedUuid,
            hostname: "host-alpha",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/\(selectedUuid)")!,
            isOnline: true
        )
        let client = AntigravityRPCClient(
            host: host,
            sessionCookie: "SAPISID=test_sapisid; SID=test_sid",
            resolvedInstanceUuid: selectedUuid,
            relayApiKey: validKey,
            urlSession: session
        )

        let initial = try await client.probeHostReachability(
            allowCrossHostFallback: false,
            verifyEndToEnd: true
        )
        XCTAssertTrue(initial.isSelectedHostOnline)

        box.mode = "504"
        let strike1 = try await client.probeHostReachability(
            allowCrossHostFallback: false,
            verifyEndToEnd: true
        )
        XCTAssertTrue(strike1.isSelectedHostOnline, "Strike 1 transient timeout must keep known-live host online")

        do {
            _ = try await client.probeHostReachability(
                allowCrossHostFallback: false,
                verifyEndToEnd: true
            )
            XCTFail("Expected transient HTTP 504 on strike 2 instead of poisoning selected host offline")
        } catch let err as AntigravityRPCError {
            if case .httpError(let statusCode, _) = err {
                XCTAssertEqual(statusCode, 504)
            } else {
                XCTFail("Unexpected AntigravityRPCError: \(err)")
            }
        }
    }
}
