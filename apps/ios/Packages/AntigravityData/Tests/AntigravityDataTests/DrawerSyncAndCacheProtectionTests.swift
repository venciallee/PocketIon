import Foundation
import XCTest
@testable import AntigravityData

private final class JetboxSnapshotMockURLProtocol: URLProtocol {
    final class HandlerBox: @unchecked Sendable {
        private let lock = NSLock()
        private var handler: ((URLRequest) throws -> (HTTPURLResponse, Data))?

        func set(_ next: ((URLRequest) throws -> (HTTPURLResponse, Data))?) {
            lock.lock()
            handler = next
            lock.unlock()
        }

        func get() -> ((URLRequest) throws -> (HTTPURLResponse, Data))? {
            lock.lock()
            defer { lock.unlock() }
            return handler
        }
    }

    static let box = HandlerBox()

    override class func canInit(with request: URLRequest) -> Bool { true }
    override class func canonicalRequest(for request: URLRequest) -> URLRequest { request }

    override func startLoading() {
        guard let handler = Self.box.get() else {
            client?.urlProtocol(self, didFailWithError: URLError(.badServerResponse))
            return
        }
        do {
            let (response, data) = try handler(request)
            client?.urlProtocol(self, didReceive: response, cacheStoragePolicy: .notAllowed)
            client?.urlProtocol(self, didLoad: data)
            client?.urlProtocolDidFinishLoading(self)
        } catch {
            client?.urlProtocol(self, didFailWithError: error)
        }
    }

    override func stopLoading() {}
}

final class DrawerSyncAndCacheProtectionTests: XCTestCase {
    func testProjectHostAliasRequiresUniqueInstanceAndMatchingWorkspace() {
        func row(_ id: String, _ uuid: String?, _ path: String = "work") -> CascadeSummary {
            CascadeSummary(
                cascadeId: id, title: id, projectSlug: "Sample",
                workspaceUri: "file:///Users/dev/\(path)/Sample", branchName: "main",
                status: .done, stepCount: 1, updatedAt: Date(), relativeTimeLabel: "now",
                statusSubtitle: "Done", isCloud: false,
                originInstanceUuid: uuid, originHostName: "demo-host"
            )
        }
        func reconcile(_ rows: inout [CascadeSummary]) -> [ProjectWorkspace] {
            AntigravitySessionStore.reconcileLiveProjects(
                workspaces: [], summaries: &rows, existingProjects: [], hostName: "demo-host"
            ).filter { !$0.isNoProject }
        }
        var rows = [row("new", nil), row("history", "instance-a")]
        XCTAssertEqual(reconcile(&rows).map(\.id), ["Sample"])
        XCTAssertEqual(Set(rows.map(\.projectSlug)), ["Sample"])
        XCTAssertNil(rows[0].originInstanceUuid)
        XCTAssertEqual(reconcile(&rows).count, 1)

        var ambiguous = [row("a", "instance-a"), row("b", "instance-b"), row("new", nil)]
        XCTAssertEqual(reconcile(&ambiguous).count, 3)
        var differentPaths = [row("a", "instance-a"), row("new", nil, "other")]
        XCTAssertEqual(reconcile(&differentPaths).count, 2)
    }


    @MainActor
    func testPartialScopedRefreshWithoutAuthoritativeWorkspacesPreservesCachedProjectsAndPinnedSummaries() async {
        let hostId = "mac-drawer-cache-01"
        let hostName = "MacBook-Dev"
        let host = RemoteHostInstance(
            instanceId: hostId,
            hostname: hostName,
            version: "2.38.0",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/\(hostId)")!,
            isOnline: true
        )
        let alphaWs = WorkspaceInfo(
            workspaceUri: "file:///Users/dev/workspace/AlphaApp",
            displayName: "AlphaApp",
            activeBranch: "main",
            isCloud: false,
            originInstanceUuid: hostId,
            originHostName: hostName
        )
        let zeroConvWs = WorkspaceInfo(
            workspaceUri: "file:///Users/dev/workspace/ZeroConvRepo",
            displayName: "ZeroConvRepo",
            activeBranch: "main",
            isCloud: false,
            originInstanceUuid: hostId,
            originHostName: hostName
        )
        let pinnedSummary = CascadeSummary(
            cascadeId: "cas-pinned-1",
            title: "Pinned release checklist",
            projectSlug: "AlphaApp",
            workspaceUri: "file:///Users/dev/workspace/AlphaApp",
            branchName: "main",
            status: .done,
            stepCount: 6,
            updatedAt: Date(timeIntervalSince1970: 1_740_000_100),
            relativeTimeLabel: "2h",
            statusSubtitle: "Done",
            isPinned: true,
            isCloud: false,
            originInstanceUuid: hostId,
            originHostName: hostName,
            hasResolvedTitle: true,
            hasAuthoritativeAnnotations: true
        )
        let tempDir = FileManager.default.temporaryDirectory
            .appendingPathComponent("ag-drawer-cache-test-\(UUID().uuidString)", isDirectory: true)
        defer { try? FileManager.default.removeItem(at: tempDir) }

        let store = AntigravitySessionStore(
            hosts: [host],
            activeHost: host,
            projects: [
                ProjectWorkspace(
                    id: "AlphaApp",
                    name: "AlphaApp",
                    pathDisplay: "/Users/dev/workspace/AlphaApp",
                    workspaceUri: "file:///Users/dev/workspace/AlphaApp",
                    runtime: .macBookPro,
                    hostName: hostName,
                    activeBranch: "main",
                    originInstanceUuid: hostId
                ),
                ProjectWorkspace(
                    id: "ZeroConvRepo",
                    name: "ZeroConvRepo",
                    pathDisplay: "/Users/dev/workspace/ZeroConvRepo",
                    workspaceUri: "file:///Users/dev/workspace/ZeroConvRepo",
                    runtime: .macBookPro,
                    hostName: hostName,
                    activeBranch: "main",
                    originInstanceUuid: hostId
                )
            ],
            workspaces: [alphaWs, zeroConvWs],
            selectedWorkspaceUri: "file:///Users/dev/workspace/AlphaApp",
            summaries: [pinnedSummary],
            projectionStore: LocalProjectionStore(storageDirectory: tempDir),
            secretStore: InMemorySecretStore(),
            networkMonitor: NoopNetworkReachabilityMonitor(),
            preferencesStore: InMemoryPreferencesStore(),
            createInitialRPCClient: false
        )
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.selectedHostScope = .allHosts

        let initialRevision = store.sidebarSnapshotRevision

        // Simulate a partial scoped refresh where GetWorkspaceInfos and GetAllCascadeTrajectories
        // both failed (empty authoritative sets), while Jetbox push snapshot delivered only 1 active chat.
        let partialLiveSummary = CascadeSummary(
            cascadeId: "cas-live-2",
            title: "Active chat",
            projectSlug: "AlphaApp",
            workspaceUri: "file:///Users/dev/workspace/AlphaApp",
            branchName: "main",
            status: .inProgress,
            stepCount: 2,
            updatedAt: Date(timeIntervalSince1970: 1_740_000_200),
            relativeTimeLabel: "now",
            statusSubtitle: "Working",
            isPinned: false,
            isCloud: false,
            originInstanceUuid: hostId,
            originHostName: hostName,
            hasResolvedTitle: true
        )
        let partialResult = ScopedWorkspaceSyncResult(
            workspaces: [],
            summaries: [partialLiveSummary],
            relayInstances: [
                RelayInstanceInfo(uuid: hostId, name: hostName, version: "2.38.0", status: .connected)
            ],
            refreshedLocalHostUuids: [hostId],
            refreshedLocalHostNames: [hostName],
            refreshedCloud: false,
            targetReachable: true,
            latencyMs: 42,
            authoritativeSummaryLocalHostUuids: [],
            authoritativeSummaryLocalHostNames: [],
            authoritativeWorkspaceLocalHostUuids: [],
            authoritativeWorkspaceLocalHostNames: []
        )

        await store.applyScopedHostRefreshResult(partialResult, for: .allHosts)

        let projectNames = Set(store.projects.filter { !$0.isNoProject }.map(\.name))
        XCTAssertEqual(projectNames, Set(["AlphaApp", "ZeroConvRepo"]))
        XCTAssertEqual(Set(store.workspaces.map(\.displayName)), Set(["AlphaApp", "ZeroConvRepo"]))
        XCTAssertEqual(Set(store.summaries.map(\.cascadeId)), Set(["cas-pinned-1", "cas-live-2"]))
        XCTAssertTrue(store.summaries.first(where: { $0.cascadeId == "cas-pinned-1" })?.isPinned == true)
        XCTAssertGreaterThan(store.sidebarSnapshotRevision, initialRevision)

        // In-place mutation (e.g. toggling pin on a non-first summary) must bump sidebarSnapshotRevision
        // so persistent drawer snapshot caches never stay stale.
        let beforePinRevision = store.sidebarSnapshotRevision
        store.summaries[1].isPinned.toggle()
        XCTAssertGreaterThan(store.sidebarSnapshotRevision, beforePinRevision)
    }

    func testMultiFrameJetboxSnapshotRecoversAllPinnedConversationsAcrossRelayAndDirectHost() async throws {
        func makeUpdatesJSON(startIdx: Int, count: Int, pinnedCount: Int) -> Data {
            let entries = (0..<count).map { offset -> String in
                let idx = startIdx + offset
                let pinned = offset < pinnedCount
                return "\"conv-\(idx)\":{\"summary\":\"Task \(idx)\",\"status\":\"CASCADE_RUN_STATUS_IDLE\",\"stepCount\":4,\"lastModifiedTime\":\"2026-04-01T10:00:00Z\",\"annotations\":{\"pinned\":\(pinned),\"title\":\"Task \(idx)\"},\"workspaces\":[{\"workspaceFolderAbsoluteUri\":\"file:///Users/dev/sample-svc\"}]}"
            }.joined(separator: ",")
            return Data("{\"updates\":{\(entries)}}".utf8)
        }

        let partialGactJSON = Data(
            """
            {"trajectorySummaries":{"conv-0":{"summary":"Task 0","status":"CASCADE_RUN_STATUS_IDLE","stepCount":4,"lastModifiedTime":"2026-04-01T10:00:00Z","annotations":{"pinned":true,"title":"Task 0"},"workspaces":[{"workspaceFolderAbsoluteUri":"file:///Users/dev/sample-svc"}]},"conv-1":{"summary":"Task 1","status":"CASCADE_RUN_STATUS_IDLE","stepCount":4,"lastModifiedTime":"2026-04-01T10:00:00Z","annotations":{"pinned":false,"title":"Task 1"},"workspaces":[{"workspaceFolderAbsoluteUri":"file:///Users/dev/sample-svc"}]}}}
            """.utf8
        )
        let frame0 = ConnectEnvelopeFrame(payload: makeUpdatesJSON(startIdx: 0, count: 100, pinnedCount: 10)).encode()
        let frame1 = ConnectEnvelopeFrame(payload: makeUpdatesJSON(startIdx: 100, count: 100, pinnedCount: 8)).encode()
        let frame2 = ConnectEnvelopeFrame(payload: makeUpdatesJSON(startIdx: 200, count: 25, pinnedCount: 6)).encode()
        let endFrame = ConnectEnvelopeFrame(flags: .endStream, payload: Data("{}".utf8)).encode()
        let relayBoq = Data(
            """
            [["\(frame0.base64EncodedString())",[["content-type","application/connect+json"]]],["\(frame1.base64EncodedString())"],["\(frame2.base64EncodedString())"],["\(endFrame.base64EncodedString())"]]
            """.utf8
        )

        final class ModeBox: @unchecked Sendable {
            private let lock = NSLock()
            private var value = "ok"
            func get() -> String { lock.lock(); defer { lock.unlock() }; return value }
            func set(_ v: String) { lock.lock(); value = v; lock.unlock() }
        }
        let modeBox = ModeBox()
        let hostUuid = "inst-swift-pinned-multi"
        let validKey = "AI" + "zaSySWIFTPINNEDMULTI00000000000000000"

        JetboxSnapshotMockURLProtocol.box.set { req in
            let url = req.url ?? URL(string: "https://antigravity.google.com")!
            let path = url.path
            if path.hasSuffix("/ListInstances") {
                let body = Data("[[[\"\(hostUuid)\",[\"dev-workstation-alpha\",\"2.38.0\",true],1,[1740000000,0]]],5]".utf8)
                return (HTTPURLResponse(url: url, statusCode: 200, httpVersion: nil, headerFields: ["Content-Type": "application/json+protobuf"])!, body)
            }
            if path.hasSuffix("/ProxyCommand") {
                let isTraj = (url.query?.contains("GetAllCascadeTrajectories") == true)
                    || (req.httpBody.flatMap { String(data: $0, encoding: .utf8) }?.contains("GetAllCascadeTrajectories") == true)
                let inner = isTraj ? partialGactJSON : Data("{\"workspaceInfos\":[{\"workspaceUri\":\"file:///Users/dev/sample-svc\"}]}".utf8)
                let body = Data("[\"\(inner.base64EncodedString())\",[[\"content-type\",\"application/json\"]]]".utf8)
                return (HTTPURLResponse(url: url, statusCode: 200, httpVersion: nil, headerFields: ["Content-Type": "application/json+protobuf"])!, body)
            }
            if path.hasSuffix("/StreamProxyCommand") {
                switch modeBox.get() {
                case "ok":
                    return (HTTPURLResponse(url: url, statusCode: 200, httpVersion: nil, headerFields: ["Content-Type": "application/json+protobuf"])!, relayBoq)
                case "transient503":
                    return (HTTPURLResponse(url: url, statusCode: 503, httpVersion: nil, headerFields: nil)!, Data("unavailable".utf8))
                default:
                    return (HTTPURLResponse(url: url, statusCode: 404, httpVersion: nil, headerFields: nil)!, Data("not_found".utf8))
                }
            }
            if path.hasSuffix("/GetWorkspaceInfos") {
                return (HTTPURLResponse(url: url, statusCode: 200, httpVersion: nil, headerFields: ["Content-Type": "application/json"])!, Data("{\"workspaceInfos\":[{\"workspaceUri\":\"file:///Users/dev/sample-svc\"}]}".utf8))
            }
            if path.hasSuffix("/GetAllCascadeTrajectories") {
                return (HTTPURLResponse(url: url, statusCode: 200, httpVersion: nil, headerFields: ["Content-Type": "application/json"])!, partialGactJSON)
            }
            if path.hasSuffix("/JetboxSubscribeToSummaries") {
                var combined = Data()
                combined.append(frame0)
                combined.append(frame1)
                combined.append(frame2)
                combined.append(endFrame)
                return (HTTPURLResponse(url: url, statusCode: 200, httpVersion: nil, headerFields: ["Content-Type": "application/connect+json"])!, combined)
            }
            return (HTTPURLResponse(url: url, statusCode: 404, httpVersion: nil, headerFields: nil)!, Data())
        }
        defer { JetboxSnapshotMockURLProtocol.box.set(nil) }

        let config = URLSessionConfiguration.ephemeral
        config.protocolClasses = [JetboxSnapshotMockURLProtocol.self]
        let session = URLSession(configuration: config)

        let relayClient = AntigravityRPCClient(
            baseURL: URL(string: "https://antigravity.google.com/r/\(hostUuid)")!,
            csrfToken: nil,
            sessionCookie: "SAPISID=test_sap; SID=test_sid",
            authUser: "0",
            resolvedInstanceUuid: hostUuid,
            relayApiKey: validKey,
            urlSession: session
        )

        // 1. Full Cloud Relay sync collects ALL 3 frames (225 summaries, 24 pinned) & marks authoritative.
        let fullRelay = try await relayClient.fetchFederatedWorkspacesAndSummaries(
            includeLocal: true,
            includeCloud: false,
            includeJetboxSnapshot: true
        )
        XCTAssertEqual(fullRelay.summaries.count, 225)
        XCTAssertEqual(fullRelay.summaries.filter(\.isPinned).count, 24)
        XCTAssertEqual(fullRelay.authoritativeSummaryInstanceUuids, Set([hostUuid]))

        // 2. Skipped Jetbox snapshot returns partial GACT without authorizing pruning.
        let skipped = try await relayClient.fetchFederatedWorkspacesAndSummaries(
            skipRelayListRefresh: true,
            includeLocal: true,
            includeCloud: false,
            includeJetboxSnapshot: false
        )
        XCTAssertEqual(skipped.summaries.count, 2)
        XCTAssertTrue(skipped.authoritativeSummaryInstanceUuids.isEmpty)

        // 3. Transient 503 on Jetbox does NOT authorize pruning.
        modeBox.set("transient503")
        let transientFail = try await relayClient.fetchFederatedWorkspacesAndSummaries(
            skipRelayListRefresh: true,
            includeLocal: true,
            includeCloud: false,
            includeJetboxSnapshot: true
        )
        XCTAssertEqual(transientFail.summaries.count, 2)
        XCTAssertTrue(transientFail.authoritativeSummaryInstanceUuids.isEmpty)

        // 4. Legacy 404 on Jetbox falls back to authoritative GACT.
        modeBox.set("unsupported404")
        let legacy = try await relayClient.fetchFederatedWorkspacesAndSummaries(
            skipRelayListRefresh: true,
            includeLocal: true,
            includeCloud: false,
            includeJetboxSnapshot: true
        )
        XCTAssertEqual(legacy.summaries.count, 2)
        XCTAssertEqual(legacy.authoritativeSummaryInstanceUuids, Set([hostUuid]))

        // 5. Direct host also merges multi-frame Jetbox snapshot (225 summaries, 24 pinned).
        let directClient = AntigravityRPCClient(
            baseURL: URL(string: "http://127.0.0.1:41999")!,
            csrfToken: "test-csrf",
            resolvedInstanceUuid: "direct-mac-01",
            urlSession: session
        )
        let directSync = try await directClient.fetchFederatedWorkspacesAndSummaries(
            includeLocal: true,
            includeCloud: false,
            includeJetboxSnapshot: true
        )
        XCTAssertEqual(directSync.summaries.count, 225)
        XCTAssertEqual(directSync.summaries.filter(\.isPinned).count, 24)
        XCTAssertEqual(directSync.authoritativeSummaryInstanceUuids, Set(["direct-mac-01"]))
    }

    func testLightweightCloudPollWithNextPageTokenSetsHasMoreCloudPagesInLatestSync() async throws {
        func pbVarint(_ value: Int) -> Data {
            var out = Data()
            var n = value
            while n >= 0x80 {
                out.append(UInt8((n & 0x7F) | 0x80))
                n >>= 7
            }
            out.append(UInt8(n))
            return out
        }
        func pbBytes(field: Int, data: Data) -> Data {
            var out = pbVarint((field << 3) | 2)
            out.append(pbVarint(data.count))
            out.append(data)
            return out
        }
        func pbStr(field: Int, _ s: String) -> Data {
            pbBytes(field: field, data: Data(s.utf8))
        }

        var convMsg = Data()
        convMsg.append(pbStr(field: 1, "Recent cloud chat"))
        convMsg.append(pbStr(field: 4, "v1/default/jetski_remote_agents_3p_devbox/cloud-1"))
        var listResp = Data()
        listResp.append(pbBytes(field: 1, data: convMsg))
        listResp.append(pbStr(field: 2, "next-page-token-2"))

        JetboxSnapshotMockURLProtocol.box.set { req in
            let url = req.url ?? URL(string: "https://aicode.clients6.google.com")!
            if url.path.hasSuffix("/ListConversations") {
                return (HTTPURLResponse(url: url, statusCode: 200, httpVersion: nil, headerFields: ["Content-Type": "application/x-protobuf"])!, listResp)
            }
            if url.path.hasSuffix("/ListProjects") {
                return (HTTPURLResponse(url: url, statusCode: 200, httpVersion: nil, headerFields: ["Content-Type": "application/x-protobuf"])!, Data())
            }
            return (HTTPURLResponse(url: url, statusCode: 404, httpVersion: nil, headerFields: nil)!, Data())
        }
        defer { JetboxSnapshotMockURLProtocol.box.set(nil) }

        let config = URLSessionConfiguration.ephemeral
        config.protocolClasses = [JetboxSnapshotMockURLProtocol.self]
        let client = AntigravityRPCClient(
            baseURL: URL(string: "https://antigravity.google.com/r/offline-mac")!,
            csrfToken: nil,
            sessionCookie: "SAPISID=test_sap; SID=test_sid",
            authUser: "0",
            relayApiKey: "AI" + "zaSySWIFTLIGHTWEIGHT00000000000000000",
            urlSession: URLSession(configuration: config)
        )

        let res = try await client.fetchFederatedWorkspacesAndSummaries(
            lightweightPoll: true,
            skipRelayListRefresh: true,
            includeLocal: false,
            includeCloud: true
        )
        XCTAssertTrue(res.cloudSucceeded)
        XCTAssertEqual(res.summaries.count, 1)
        let hasMore = await client.hasMoreCloudPagesInLatestSync()
        let hasPendingToken = await client.hasPendingCloudConversationsPage()
        XCTAssertTrue(hasMore, "lightweightPoll with nextPageToken must report hasMoreCloudPagesInLatestSync=true")
        XCTAssertFalse(hasPendingToken, "lightweightPoll must not clobber backfill pendingCloudNextPageToken")
    }

    @MainActor
    func testSummaryCloudLookupIndexMatchesSingleItemResolverAndFastPercentDecode() {
        let localProj = ProjectWorkspace(
            id: "shared-repo",
            name: "shared-repo",
            pathDisplay: "/Users/dev/shared-repo",
            workspaceUri: "file:///Users/dev/shared-repo",
            runtime: .macBookPro,
            hostName: "Mac-Dev",
            activeBranch: "main"
        )
        let cloudDupProj = ProjectWorkspace(
            id: "cloud:shared-repo",
            name: "shared-repo",
            pathDisplay: "Cloud · shared-repo",
            workspaceUri: "cloud://org/shared-repo",
            runtime: .cloud,
            hostName: "Antigravity Cloud",
            activeBranch: "main",
            cloudProjectId: "cp-shared"
        )
        let cloudUniqueProj = ProjectWorkspace(
            id: "cloud-only",
            name: "cloud-only",
            pathDisplay: "Cloud · cloud-only",
            workspaceUri: "cloud://org/cloud-only",
            runtime: .cloud,
            hostName: "Antigravity Cloud",
            activeBranch: "main"
        )

        let host = RemoteHostInstance(
            instanceId: "mac-index-test",
            hostname: "Mac-Dev",
            version: "2.38.0",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/mac-index-test")!,
            isOnline: true
        )
        let store = AntigravitySessionStore(
            hosts: [host],
            activeHost: host,
            projects: [localProj, cloudDupProj, cloudUniqueProj],
            summaries: []
        )
        let index = store.makeSummaryCloudLookupIndex()

        let samples: [CascadeSummary] = [
            CascadeSummary(
                cascadeId: "local-1",
                title: "Local file",
                projectSlug: "shared-repo",
                workspaceUri: "file:///Users/dev/shared-repo",
                branchName: "main",
                status: .done,
                stepCount: 2,
                updatedAt: Date(),
                relativeTimeLabel: "1m",
                statusSubtitle: "Done",
                isCloud: false
            ),
            CascadeSummary(
                cascadeId: "cloud-by-flag",
                title: "Cloud flag",
                projectSlug: "shared-repo",
                workspaceUri: "",
                branchName: "main",
                status: .done,
                stepCount: 2,
                updatedAt: Date(),
                relativeTimeLabel: "1m",
                statusSubtitle: "Done",
                isCloud: true
            ),
            CascadeSummary(
                cascadeId: "cloud-by-cpid",
                title: "Cloud cpId",
                projectSlug: "shared-repo",
                workspaceUri: "",
                branchName: "main",
                status: .done,
                stepCount: 2,
                updatedAt: Date(),
                relativeTimeLabel: "1m",
                statusSubtitle: "Done",
                isCloud: false,
                cloudProjectId: "cp-shared"
            ),
            CascadeSummary(
                cascadeId: "cloud-by-unique-slug",
                title: "Cloud unique slug",
                projectSlug: "cloud-only",
                workspaceUri: "",
                branchName: "main",
                status: .done,
                stepCount: 2,
                updatedAt: Date(),
                relativeTimeLabel: "1m",
                statusSubtitle: "Done",
                isCloud: false
            ),
            CascadeSummary(
                cascadeId: "ambiguous-slug",
                title: "Ambiguous local+cloud name",
                projectSlug: "shared-repo",
                workspaceUri: "",
                branchName: "main",
                status: .done,
                stepCount: 2,
                updatedAt: Date(),
                relativeTimeLabel: "1m",
                statusSubtitle: "Done",
                isCloud: false
            ),
            CascadeSummary(
                cascadeId: "scratch-local",
                title: "Playground scratch",
                projectSlug: "cloud-only",
                workspaceUri: "file:///Users/dev/.gemini/antigravity/playground/demo",
                branchName: "main",
                status: .done,
                stepCount: 2,
                updatedAt: Date(),
                relativeTimeLabel: "1m",
                statusSubtitle: "Done",
                isCloud: false
            )
        ]

        for sample in samples {
            XCTAssertEqual(
                index.isSummaryCloudRuntime(sample),
                store.isSummaryCloudRuntime(sample),
                "SummaryCloudLookupIndex must match isSummaryCloudRuntime for \(sample.cascadeId)"
            )
        }

        XCTAssertTrue(AntigravityCloudDetector.isPlaygroundScratchURI("file:///Users/dev/.gemini/antigravity/playground/test"))
        XCTAssertTrue(AntigravityCloudDetector.isPlaygroundScratchURI("file:///Users/dev/.gemini/antigravity/%70layground/test"))
        XCTAssertFalse(AntigravityCloudDetector.isPlaygroundScratchURI("file:///Users/dev/code/PocketIon"))
    }

    @MainActor
    func testPartialHandshakeTriggersDeferredFullSyncToRecoverAllPinnedAndSyncsHostScopeToKmp() async throws {
        let hostUuid = "demo-mac-ios-pinned"
        let hostName = "Demo-Mac"

        func makePinnedSummary(_ idx: Int) -> CascadeSummary {
            CascadeSummary(
                cascadeId: "ios-pin-\(idx)",
                title: "Pinned Task \(idx)",
                projectSlug: "sample-svc",
                workspaceUri: "file:///Users/dev/sample-svc",
                branchName: "main",
                status: .done,
                stepCount: 4,
                updatedAt: Date().addingTimeInterval(Double(-idx * 60)),
                relativeTimeLabel: "1m",
                statusSubtitle: "Done",
                isPinned: true,
                isCloud: false,
                originInstanceUuid: hostUuid,
                originHostName: hostName,
                hasAuthoritativeAnnotations: true
            )
        }

        let partialSix = (0..<6).map(makePinnedSummary)
        let fullEighteen = (0..<18).map(makePinnedSummary)
        let relayInst = RelayInstanceInfo(uuid: hostUuid, name: hostName, version: "2.38.0", status: .connected)
        let ws = WorkspaceInfo(
            workspaceUri: "file:///Users/dev/sample-svc",
            displayName: "sample-svc",
            activeBranch: "main",
            originInstanceUuid: hostUuid,
            originHostName: hostName
        )

        final class PinnedDeferredSyncMockEngine: AntigravityKmpEnginePort, @unchecked Sendable {
            private let lock = NSLock()
            private var _refreshStartedAt: [Date] = []
            private var _isRefreshHeld = true
            private var _syncedScopes: [AgentsHostFilterScope] = []
            let fullSummaries: [CascadeSummary]
            let workspaces: [WorkspaceInfo]
            let relayInstances: [RelayInstanceInfo]
            let hostUuid: String

            init(
                hostUuid: String,
                fullSummaries: [CascadeSummary],
                workspaces: [WorkspaceInfo],
                relayInstances: [RelayInstanceInfo]
            ) {
                self.hostUuid = hostUuid
                self.fullSummaries = fullSummaries
                self.workspaces = workspaces
                self.relayInstances = relayInstances
            }

            var refreshStartedAt: [Date] { lock.withLock { _refreshStartedAt } }
            var syncedScopes: [AgentsHostFilterScope] { lock.withLock { _syncedScopes } }
            func releaseRefresh() { lock.withLock { _isRefreshHeld = false } }

            var engineName: String { "MockPinnedSyncEngine" }
            func connectDirectLan(endpointURLString: String, csrfToken: String, certSHA256: String?, hostName: String, isRestoringSavedSession: Bool) async throws -> BackendHandshakeResult { fatalError() }
            func connectCloudRelay(relayURLString: String, sessionCookie: String, authUser: String?, resolvedInstanceUuid: String?, relayApiKey: String?, hostName: String, isRestoringSavedSession: Bool, strictTargetMatch: Bool) async throws -> BackendHandshakeResult { fatalError() }
            func probeHostReachability(allowCrossHostFallback: Bool) async throws -> HostReachabilityProbeResult {
                HostReachabilityProbeResult(latencyMs: 20, availableRelayInstances: relayInstances, activeRelayInstance: relayInstances.first, isSelectedHostOnline: true, isCloudReachable: false)
            }
            func refreshWorkspacesAndSummaries(hostScope: AgentsHostFilterScope, skipRelayListRefresh: Bool) async throws -> KmpFederatedSyncResult {
                lock.withLock { _refreshStartedAt.append(Date()) }
                while lock.withLock({ _isRefreshHeld }) {
                    try await Task.sleep(nanoseconds: 10_000_000)
                }
                return KmpFederatedSyncResult(
                    workspaces: workspaces,
                    summaries: fullSummaries,
                    cloudProjects: [],
                    cloudWarmingUp: false,
                    availableRelayInstances: relayInstances,
                    succeededInstanceUuids: [hostUuid],
                    cloudSucceeded: false,
                    latencyMs: 25,
                    authoritativeSummaryInstanceUuids: [hostUuid],
                    authoritativeWorkspaceInstanceUuids: [hostUuid]
                )
            }
            func syncSteps(cascadeId: String, knownStepCount: Int, isCloud: Bool, instanceUuidOverride: String?) async throws -> [CascadeStep] { [] }
            func forceSyncSteps(cascadeId: String, knownStepCount: Int, isCloud: Bool, instanceUuidOverride: String?) async throws -> [CascadeStep] { [] }
            func fetchBinaryStepDelta(cascadeId: String, startIndex: Int, knownStepCount: Int, instanceUuidOverride: String?) async throws -> [CascadeStep] { [] }
            func startConversation(workspaceUri: String, initialPrompt: String, modelId: String, cloudProjectId: String?, isCloud: Bool, instanceUuidOverride: String?) async throws -> String { "cas-1" }
            func sendMessage(cascadeId: String, message: String, workspaceUri: String, attachments: [ComposerAttachmentChip], modelId: String, effort: ThinkingEffortLevel, mode: CascadeExecutionMode, agentPersona: String, isCloud: Bool, cloudProjectId: String?, permissionPreset: AgentPermissionPreset?, instanceUuidOverride: String?, isOptimisticDraft: Bool) async throws -> KmpSendMessageResult { KmpSendMessageResult(resolvedCascadeId: cascadeId, dispatchedLive: true, queuedInOutbox: false) }
            func resolveWaitingInteraction(step: CascadeStep, decision: InteractionDecision, workspaceUri: String?, instanceUuidOverride: String?) async throws -> CascadeUserInteractionPayload {
                throw AntigravityRPCError.interactionRejected
            }
            func cancelActiveTurn(cascadeId: String, instanceUuidOverride: String?) async throws {}
            func replayPendingOutbox(modelId: String, effort: ThinkingEffortLevel, mode: CascadeExecutionMode) async -> Int { 0 }
            func switchToRelayInstance(_ instance: RelayInstanceInfo) async {}
            func syncSelectedHostScope(_ scope: AgentsHostFilterScope) {
                lock.withLock { _syncedScopes.append(scope) }
            }
            func summaryUpdatesStream() -> AsyncStream<[CascadeSummary]> { AsyncStream { _ in } }
            func onBackground() {}
            func onForeground() async {}
            func disconnectAndClearCredentials() async {}
        }

        let mockEngine = PinnedDeferredSyncMockEngine(
            hostUuid: hostUuid,
            fullSummaries: fullEighteen,
            workspaces: [ws],
            relayInstances: [relayInst]
        )
        let relayURL = URL(string: "https://antigravity.google.com/r/\(hostUuid)")!
        let host = RemoteHostInstance(
            instanceId: hostUuid,
            hostname: hostName,
            version: "2.38.0",
            channel: .cloudRelay,
            endpointURL: relayURL,
            isOnline: true,
            latencyMs: 30
        )
        let store = AntigravitySessionStore(
            activeHost: host,
            secretStore: InMemorySecretStore(),
            networkMonitor: NoopNetworkReachabilityMonitor(),
            powerStateProvider: StaticPowerStateProvider(isLowPowerModeEnabled: false),
            preferencesStore: InMemoryPreferencesStore(),
            kmpEngine: mockEngine,
            createInitialRPCClient: false
        )
        let client = AntigravityRPCClient(
            baseURL: relayURL,
            csrfToken: nil,
            sessionCookie: "SAPISID=test_sap; SID=test_sid",
            authUser: "0",
            resolvedInstanceUuid: hostUuid
        )
        // Partial GACT handshake: initialSyncCompleted=true, only 6 pinned items, authoritativeSummaryInstanceUuids=[]
        let partialHandshake = BackendHandshakeResult(
            latencyMs: 30,
            workspaces: [ws],
            summaries: partialSix,
            cloudProjects: [],
            serverVersion: "2.38.0",
            resolvedHostname: hostName,
            resolvedInstanceUuid: hostUuid,
            availableRelayInstances: [relayInst],
            isSelectedHostOnline: true,
            isCloudReachable: false,
            succeededInstanceUuids: [hostUuid],
            initialSyncCompleted: true,
            authoritativeSummaryInstanceUuids: [],
            cloudSummariesSucceeded: false,
            authoritativeWorkspaceInstanceUuids: [hostUuid]
        )

        let connectedAt = Date()
        store.applyVerifiedLiveConnection(host: host, client: client, handshake: partialHandshake)
        XCTAssertTrue(store.hasIncompleteSummarySync, "Partial GACT handshake must mark hasIncompleteSummarySync=true")

        // Keep the deferred sync running past the heartbeat's shortest wait (2 s), then let it finish.
        try await Task.sleep(nanoseconds: 3_000_000_000)
        mockEngine.releaseRefresh()

        // Deferred full sync must fire automatically and recover all 18 pinned conversations without pull-to-refresh.
        for _ in 0..<400 where store.summaries.filter({ $0.isPinned }).count < 18 || store.hasIncompleteSummarySync {
            try await Task.sleep(nanoseconds: 25_000_000)
        }

        // The heartbeat may repeat an unfinished sync only after the retry interval. Going by the start times
        // keeps this true on a machine so busy that the interval really does pass during the test.
        let refreshStarts = mockEngine.refreshStartedAt
        XCTAssertFalse(refreshStarts.isEmpty, "Deferred post-connect full sync must run automatically")
        let earliestRepeat = connectedAt.addingTimeInterval(ConnectionPowerPolicy.incompleteSyncRetryInterval(attempt: 0))
        XCTAssertEqual(
            refreshStarts.dropFirst().filter { $0 < earliestRepeat }.count,
            0,
            "The heartbeat must not repeat a deferred sync that is still running"
        )
        XCTAssertEqual(store.summaries.filter { $0.isPinned }.count, 18)
        XCTAssertFalse(store.hasIncompleteSummarySync)

        // Switching scope back to .allHosts must forward to KMP so summary push streams cover all reachable hosts.
        store.selectHostScope(.localHost(id: hostUuid, name: hostName))
        store.selectHostScope(.allHosts)
        XCTAssertEqual(mockEngine.syncedScopes.last, .allHosts)

        store.cancelAllSummaryStreams()
    }

    func testJetboxSnapshotAccumulatorSlidesTailSettleDeadlineOnConsecutiveSmallChunks() async throws {
        let accumulator = AntigravityRPCClient.JetboxSnapshotAccumulator()
        func makeChunk(_ range: Range<Int>) -> [CascadeSummary] {
            range.map { idx in
                CascadeSummary(
                    cascadeId: "chunk-pin-\(idx)",
                    title: "Pinned \(idx)",
                    projectSlug: "sample-svc",
                    workspaceUri: "file:///Users/dev/sample-svc",
                    branchName: "main",
                    status: .done,
                    stepCount: 2,
                    updatedAt: Date(),
                    relativeTimeLabel: "1m",
                    statusSubtitle: "Done",
                    isPinned: true
                )
            }
        }

        await accumulator.merge(makeChunk(0..<6), cloudProjectsById: [:], tailSettleWindow: 0.35)
        let firstDeadline = await accumulator.status().tailSettleDeadline
        XCTAssertNotNil(firstDeadline)

        try await Task.sleep(nanoseconds: 60_000_000)
        await accumulator.merge(makeChunk(6..<12), cloudProjectsById: [:], tailSettleWindow: 0.35)
        let secondDeadline = await accumulator.status().tailSettleDeadline
        XCTAssertNotNil(secondDeadline)
        if let firstDeadline, let secondDeadline {
            XCTAssertGreaterThan(
                secondDeadline,
                firstDeadline,
                "Consecutive <100 Jetbox frames must slide the tail settle deadline forward instead of truncating early"
            )
        }
        let values = await accumulator.values()
        XCTAssertEqual(values.count, 12)
    }

    @MainActor
    func testReconcileLiveProjectsAndStreamDeltaNeverRevertRenamedProjectOnConversationRename() {
        let hostUuid = "mac-rename-ios-01"
        let hostName = "MacBook-Dev"
        let stableProjectId = "11111111-2222-4333-8444-555555555555"

        // 1. reconcileLiveProjects must match by localProjectId even when the summary carries a non-empty pre-rename URI.
        let workspaces = [
            WorkspaceInfo(
                workspaceUri: "file:///Users/dev/workspace/NewApp",
                displayName: "NewApp",
                activeBranch: "main",
                isCloud: false,
                localProjectId: stableProjectId,
                originInstanceUuid: hostUuid,
                originHostName: hostName
            ),
            // Duplicate 0-conversation workspace with old URI sharing the same localProjectId must deduplicate
            WorkspaceInfo(
                workspaceUri: "file:///Users/dev/workspace/OldApp (2)",
                displayName: "OldApp (2)",
                activeBranch: "main",
                isCloud: false,
                localProjectId: stableProjectId,
                originInstanceUuid: hostUuid,
                originHostName: hostName
            )
        ]
        var summaries = [
            CascadeSummary(
                cascadeId: "cas-renamed-1",
                title: "Renamed Conversation",
                projectSlug: "OldApp (2)",
                workspaceUri: "file:///Users/dev/workspace/OldApp (2)",
                branchName: "main",
                status: .inProgress,
                stepCount: 5,
                updatedAt: Date(),
                relativeTimeLabel: "1m",
                statusSubtitle: "Running",
                isCloud: false,
                localProjectId: stableProjectId,
                originInstanceUuid: hostUuid,
                originHostName: hostName,
                hasResolvedTitle: true
            ),
            CascadeSummary(
                cascadeId: "cas-other-2",
                title: "Existing Conversation",
                projectSlug: "NewApp",
                workspaceUri: "file:///Users/dev/workspace/NewApp",
                branchName: "main",
                status: .done,
                stepCount: 8,
                updatedAt: Date().addingTimeInterval(-60),
                relativeTimeLabel: "1m",
                statusSubtitle: "Done",
                isCloud: false,
                localProjectId: stableProjectId,
                originInstanceUuid: hostUuid,
                originHostName: hostName,
                hasResolvedTitle: true
            )
        ]

        let reconciled = AntigravitySessionStore.reconcileLiveProjects(
            workspaces: workspaces,
            summaries: &summaries,
            existingProjects: [],
            hostName: hostName
        )
        let namedProjects = reconciled.filter { !$0.isNoProject }
        XCTAssertEqual(namedProjects.map(\.name), ["NewApp"], "Pre-rename URI with matching localProjectId must not spawn a duplicate OldApp (2) project")
        XCTAssertTrue(summaries.allSatisfy { $0.projectSlug == "NewApp" })
        XCTAssertTrue(summaries.allSatisfy { $0.workspaceUri == "file:///Users/dev/workspace/NewApp" })

        // 2. Live Jetbox delta after conversation rename must preserve NewApp even when workspaces lack localProjectId.
        let activeHost = RemoteHostInstance(
            instanceId: hostUuid,
            hostname: hostName,
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/\(hostUuid)")!,
            isOnline: true
        )
        let store = AntigravitySessionStore(
            hosts: [activeHost],
            activeHost: activeHost,
            createInitialRPCClient: false
        )
        store.workspaces = [
            WorkspaceInfo(
                workspaceUri: "file:///Users/dev/workspace/NewApp",
                displayName: "NewApp",
                activeBranch: "main",
                isCloud: false,
                localProjectId: nil,
                originInstanceUuid: hostUuid,
                originHostName: hostName
            )
        ]
        store.projects = [
            ProjectWorkspace(
                id: "NewApp",
                name: "NewApp",
                pathDisplay: "/Users/dev/workspace/NewApp",
                workspaceUri: "file:///Users/dev/workspace/NewApp",
                runtime: .macBookPro,
                hostName: hostName,
                activeBranch: "main",
                localProjectId: nil,
                originInstanceUuid: hostUuid
            )
        ]
        store.summaries = [
            CascadeSummary(
                cascadeId: "cas-renamed-1",
                title: "Before Rename",
                projectSlug: "NewApp",
                workspaceUri: "file:///Users/dev/workspace/NewApp",
                branchName: "main",
                status: .inProgress,
                stepCount: 4,
                updatedAt: Date().addingTimeInterval(-10),
                relativeTimeLabel: "1m",
                statusSubtitle: "Running",
                isCloud: false,
                localProjectId: stableProjectId,
                originInstanceUuid: hostUuid,
                originHostName: hostName,
                hasResolvedTitle: true
            )
        ]

        let renameDelta = CascadeSummary(
            cascadeId: "cas-renamed-1",
            title: "After Rename",
            projectSlug: "OldApp (2)",
            workspaceUri: "file:///Users/dev/workspace/OldApp (2)",
            branchName: "main",
            status: .inProgress,
            stepCount: 5,
            updatedAt: Date(),
            relativeTimeLabel: "now",
            statusSubtitle: "Running",
            isCloud: false,
            localProjectId: stableProjectId,
            originInstanceUuid: hostUuid,
            originHostName: hostName,
            hasResolvedTitle: true
        )
        store.applyDecodedJetboxSummaryBatch(
            upserts: [renameDelta],
            deletes: [],
            singleEvent: nil,
            forceCloud: false,
            originInstanceUuid: hostUuid,
            originHostName: hostName
        )

        let updated = store.summaries.first(where: { $0.cascadeId == "cas-renamed-1" })
        XCTAssertEqual(updated?.title, "After Rename")
        XCTAssertEqual(updated?.projectSlug, "NewApp", "Rename-triggered Jetbox delta must not switch project to OldApp (2)")
        XCTAssertEqual(updated?.workspaceUri, "file:///Users/dev/workspace/NewApp")
        XCTAssertEqual(store.projects.filter { !$0.isNoProject }.map { $0.name }, ["NewApp"])
    }
}
