import XCTest
@testable import AntigravityData

final class ProjectBranchOptionsTests: XCTestCase {

    func testDefaultBranchAndSelectableOptionsExcludeRepoDefault() {
        let mainRepo = ProjectWorkspace(
            id: "demo-main",
            name: "demo-main",
            pathDisplay: "~/code/demo-main",
            workspaceUri: "file:///Users/dev/code/demo-main",
            activeBranch: "main"
        )
        XCTAssertEqual(mainRepo.defaultBranchName, "main")
        XCTAssertEqual(mainRepo.worktrees, ["main"])
        XCTAssertEqual(mainRepo.selectableBranchOptions, ["main", ProjectWorkspace.newWorktreeOptionKey])

        let developRepo = ProjectWorkspace(
            id: "demo-develop",
            name: "demo-develop",
            pathDisplay: "~/code/demo-develop",
            workspaceUri: "file:///Users/dev/code/demo-develop",
            activeBranch: "develop"
        )
        XCTAssertEqual(developRepo.defaultBranchName, "develop")
        XCTAssertEqual(developRepo.worktrees, ["develop"])
        XCTAssertEqual(developRepo.selectableBranchOptions, ["develop", ProjectWorkspace.newWorktreeOptionKey])

        let multiWorktreeRepo = ProjectWorkspace(
            id: "demo-wt",
            name: "demo-wt",
            pathDisplay: "~/code/demo-wt",
            workspaceUri: "file:///Users/dev/code/demo-wt",
            activeBranch: "main",
            worktrees: ["Repo default", "main", "feat/sync", "feat/sync"]
        )
        XCTAssertEqual(
            multiWorktreeRepo.selectableBranchOptions,
            ["main", "feat/sync", ProjectWorkspace.newWorktreeOptionKey]
        )

        let emptyBranchFallback = ProjectWorkspace(
            id: "demo-empty",
            name: "demo-empty",
            pathDisplay: "~/code/demo-empty",
            workspaceUri: "file:///Users/dev/code/demo-empty",
            activeBranch: "  ",
            worktrees: ["master"]
        )
        XCTAssertEqual(emptyBranchFallback.defaultBranchName, "master")
        XCTAssertEqual(emptyBranchFallback.selectableBranchOptions, ["master", ProjectWorkspace.newWorktreeOptionKey])

        let wsInfo = WorkspaceInfo(
            workspaceUri: "file:///Users/dev/code/demo-develop",
            displayName: "demo-develop",
            activeBranch: "develop"
        )
        XCTAssertEqual(wsInfo.worktrees, ["develop"])
    }

    func testRepoBranchInfoPrefixWorktreeAndOrdering() {
        let current = RepoBranchInfo(name: "feat/tenant-quota-limits", isCurrentBranch: true)
        XCTAssertEqual(current.prefixSegment, "feat/")
        XCTAssertEqual(current.shortBranchName, "tenant-quota-limits")
        XCTAssertFalse(current.isCheckedOutInAnotherWorktree)

        let main = RepoBranchInfo(name: "main", isCurrentBranch: false)
        XCTAssertNil(main.prefixSegment)
        XCTAssertEqual(main.shortBranchName, "main")

        let otherWt = RepoBranchInfo(
            name: "feat/rate-limiter",
            isCurrentBranch: false,
            worktreePath: "/Users/dev/code/demo-wt/rate-limiter"
        )
        XCTAssertTrue(otherWt.isCheckedOutInAnotherWorktree)
        XCTAssertEqual(otherWt.displayWorktreePath, "~/code/demo-wt/rate-limiter")

        func shownAs(_ path: String) -> String? {
            RepoBranchInfo(name: "feat/a", worktreePath: path).displayWorktreePath
        }
        XCTAssertEqual(shownAs("file:///Users/alex/code/My%20App"), "~/code/My App")
        XCTAssertEqual(shownAs("/Users/alex/code/100%20"), "~/code/100%20", "Only an address is encoded")
        XCTAssertEqual(shownAs("/Users/alex"), "~")
        XCTAssertEqual(shownAs("file:///home/alex/"), "~")
        XCTAssertEqual(shownAs("file:///srv/code/demo"), "/srv/code/demo")

        let snapshot = RepoBranchesSnapshot(
            repoUri: "file:///Users/dev/code/demo",
            repoPath: "/Users/dev/code/demo",
            repoName: "demo",
            branches: [
                RepoBranchInfo(name: "chore/bump-go", isCurrentBranch: false),
                main,
                otherWt,
                current,
                RepoBranchInfo(name: "main", isCurrentBranch: false)
            ]
        )
        let ordered = snapshot.orderedBranches(defaultBranchHint: "main")
        XCTAssertEqual(
            ordered.map(\.name),
            ["feat/tenant-quota-limits", "main", "chore/bump-go", "feat/rate-limiter"]
        )
        XCTAssertEqual(snapshot.currentBranchName, "feat/tenant-quota-limits")
    }

    func testHostCapabilityRegistersGetRepoInfosAndCreateWorktree() {
        XCTAssertEqual(HostCapability.capability(forMethod: "GetRepoInfos"), .repoBranches)
        XCTAssertEqual(HostCapability.capability(forMethod: "CreateWorktree"), .repoBranches)
        XCTAssertTrue(HostCapability.allRegisteredMethods.contains("GetRepoInfos"))
        XCTAssertTrue(HostCapability.allRegisteredMethods.contains("CreateWorktree"))
        XCTAssertTrue(HostCapability.shouldNegativeCacheOnUnimplemented("CreateWorktree"))
    }

    func testGetRepoInfosAndCreateWorktreeRPCsAndSingleRepoCache() async throws {
        final class BranchMockProtocol: URLProtocol, @unchecked Sendable {
            static let state = BranchMockState()
            override class func canInit(with request: URLRequest) -> Bool { true }
            override class func canonicalRequest(for request: URLRequest) -> URLRequest { request }
            override func startLoading() {
                let path = request.url?.path ?? ""
                let bodyData: Data = {
                    if let d = request.httpBody { return d }
                    guard let stream = request.httpBodyStream else { return Data() }
                    stream.open()
                    defer { stream.close() }
                    var buf = Data()
                    let chunk = UnsafeMutablePointer<UInt8>.allocate(capacity: 4096)
                    defer { chunk.deallocate() }
                    while stream.hasBytesAvailable {
                        let n = stream.read(chunk, maxLength: 4096)
                        if n > 0 { buf.append(chunk, count: n) } else { break }
                    }
                    return buf
                }()
                let (status, payload) = Self.state.handle(path: path, body: bodyData)
                let resp = HTTPURLResponse(
                    url: request.url!,
                    statusCode: status,
                    httpVersion: "HTTP/1.1",
                    headerFields: ["Content-Type": "application/json"]
                )!
                client?.urlProtocol(self, didReceive: resp, cacheStoragePolicy: .notAllowed)
                client?.urlProtocol(self, didLoad: payload)
                client?.urlProtocolDidFinishLoading(self)
            }
            override func stopLoading() {}
        }

        final class BranchMockState: @unchecked Sendable {
            private let lock = NSLock()
            var repoInfoCalls = 0
            var failNextRepoInfo = false
            var createWorktreeBodies: [String] = []
            var startCascadeBodies: [String] = []

            func handle(path: String, body: Data) -> (Int, Data) {
                lock.lock()
                defer { lock.unlock() }
                let text = String(data: body, encoding: .utf8) ?? ""
                if path.hasSuffix("/GetRepoInfos") {
                    repoInfoCalls += 1
                    if failNextRepoInfo {
                        failNextRepoInfo = false
                        return (503, Data("{\"message\":\"temporary error\"}".utf8))
                    }
                    let json = """
                    {"repos":[{"name":"demo-svc","repoPath":"/Users/dev/code/demo-svc","repoUri":"file:///Users/dev/code/demo-svc","headCommit":"abc123","branches":[{"name":"main","isCurrentBranch":true},{"name":"feat/tenant-quota-limits","isCurrentBranch":false},{"name":"feat/rate-limiter","isCurrentBranch":false,"worktreePath":"/Users/dev/code/demo-svc-wt/rate-limiter"}]}]}
                    """
                    return (200, Data(json.utf8))
                }
                if path.hasSuffix("/CreateWorktree") {
                    createWorktreeBodies.append(text)
                    let json = """
                    {"worktreeDirUri":"file:///Users/dev/code/demo-svc-wt/tenant-quota","worktreeName":"tenant-quota"}
                    """
                    return (200, Data(json.utf8))
                }
                if path.hasSuffix("/StartCascade") {
                    startCascadeBodies.append(text)
                    return (200, Data("{\"cascadeId\":\"cas-wt-server-1\"}".utf8))
                }
                return (200, Data("{}".utf8))
            }

            func snapshot() -> (Int, [String], [String]) {
                lock.lock()
                defer { lock.unlock() }
                return (repoInfoCalls, createWorktreeBodies, startCascadeBodies)
            }

            func setFailNextRepoInfo(_ flag: Bool) {
                lock.lock()
                failNextRepoInfo = flag
                lock.unlock()
            }
        }

        let config = URLSessionConfiguration.ephemeral
        config.protocolClasses = [BranchMockProtocol.self]
        let session = URLSession(configuration: config)
        let host = RemoteHostInstance(
            instanceId: "branch-test-host",
            hostname: "Dev-Mac",
            channel: .directHost,
            endpointURL: URL(string: "http://127.0.0.1:18921")!,
            isOnline: true
        )
        let client = AntigravityRPCClient(host: host, csrfToken: "test-csrf", urlSession: session)

        // 1. Direct RPC client GetRepoInfos + CreateWorktree verification
        let repos = try await client.getRepoInfos(repoUris: ["file:///Users/dev/code/demo-svc"])
        XCTAssertEqual(repos.count, 1)
        XCTAssertEqual(repos[0].branches.count, 3)
        XCTAssertEqual(repos[0].currentBranchName, "main")
        XCTAssertEqual(repos[0].branches[2].displayWorktreePath, "~/code/demo-svc-wt/rate-limiter")

        let wt = try await client.createWorktree(
            repoUri: "file:///Users/dev/code/demo-svc",
            baseBranchName: "feat/tenant-quota-limits",
            promptText: "Add quota tests"
        )
        XCTAssertEqual(wt.worktreeDirUri, "file:///Users/dev/code/demo-svc-wt/tenant-quota")
        XCTAssertEqual(wt.worktreeName, "tenant-quota")

        // 2. Store single-repo cache hit within TTL, force refresh, and error preservation
        await MainActor.run {
            // Reset call tracking baseline after direct RPC check
        }
        let store = await MainActor.run { () -> AntigravitySessionStore in
            let s = AntigravitySessionStore.makeESDDVerificationStore()
            s.isVerificationMode = false
            s.rpcClient = client
            s.hasPairedBackend = true
            s.isLiveBackendConnected = true
            s.projects = [
                ProjectWorkspace(
                    id: "demo-svc",
                    name: "demo-svc",
                    pathDisplay: "~/code/demo-svc",
                    workspaceUri: "file:///Users/dev/code/demo-svc",
                    runtime: .macBookPro,
                    hostName: "Dev-Mac",
                    activeBranch: "main"
                )
            ]
            return s
        }

        let first = await store.refreshRepoBranches(
            repoUri: "file:///Users/dev/code/demo-svc",
            forceRefresh: false,
            freshTTL: 60.0
        )
        XCTAssertEqual(first?.branches.count, 3)
        let afterFirstCount = BranchMockProtocol.state.snapshot().0

        // Second call within TTL serves cache without hitting network
        let second = await store.refreshRepoBranches(
            repoUri: "file:///Users/dev/code/demo-svc",
            forceRefresh: false,
            freshTTL: 60.0
        )
        XCTAssertEqual(second?.branches.count, 3)
        XCTAssertEqual(BranchMockProtocol.state.snapshot().0, afterFirstCount, "Fresh cache must skip GetRepoInfos RPC")

        // Failed force refresh preserves previously cached branches and records error
        BranchMockProtocol.state.setFailNextRepoInfo(true)
        let afterFail = await store.refreshRepoBranches(
            repoUri: "file:///Users/dev/code/demo-svc",
            forceRefresh: true
        )
        XCTAssertEqual(afterFail?.branches.count, 3, "Failed refresh must keep cached branches")
        let key = RepoBranchesSnapshot.cacheKey(repoUri: "file:///Users/dev/code/demo-svc", instanceUuid: nil)
        let recorded = await MainActor.run { store.repoBranchFailureByKey[key] }
        XCTAssertEqual(recorded?.kind, .noAnswer)

        // Cloud workspace URI never triggers GetRepoInfos
        let cloudResult = await store.refreshRepoBranches(repoUri: "cloud://acme/web", forceRefresh: true)
        XCTAssertNil(cloudResult)
        XCTAssertEqual(BranchMockProtocol.state.snapshot().0, afterFirstCount + 1)

        // Verify CreateWorktree JSON payload contained exact baseBranchName and repoUri
        let (_, wtBodies, _) = BranchMockProtocol.state.snapshot()
        let firstWtData = try XCTUnwrap(wtBodies.first?.data(using: .utf8))
        let firstWtJson = try XCTUnwrap(JSONSerialization.jsonObject(with: firstWtData) as? [String: Any])
        XCTAssertEqual(firstWtJson["baseBranchName"] as? String, "feat/tenant-quota-limits")
        XCTAssertEqual(firstWtJson["repoUri"] as? String, "file:///Users/dev/code/demo-svc")
    }

    func testBalancedPillWidthAllocationProtectsWorkspaceFromLongBranch() {
        // Case 1: Both pills fit -> each keeps its full intrinsic width
        let bothFit = BalancedPillWidthAllocation.allocate(
            availableWidth: 358,
            spacing: 8,
            primaryIdeal: 120,
            secondaryIdeal: 92
        )
        XCTAssertEqual(bothFit, BalancedPillWidthAllocation(primary: 120, secondary: 92))

        // Case 2: Normal workspace + very long branch -> workspace keeps 100%, branch gets remainder
        let longBranch = BalancedPillWidthAllocation.allocate(
            availableWidth: 358,
            spacing: 8,
            primaryIdeal: 125,
            secondaryIdeal: 340
        )
        XCTAssertEqual(longBranch, BalancedPillWidthAllocation(primary: 125, secondary: 225))

        // Case 3: Very long workspace + short branch -> branch keeps 100%, workspace gets remainder
        let longWorkspace = BalancedPillWidthAllocation.allocate(
            availableWidth: 358,
            spacing: 8,
            primaryIdeal: 290,
            secondaryIdeal: 92
        )
        XCTAssertEqual(longWorkspace, BalancedPillWidthAllocation(primary: 258, secondary: 92))

        // Case 4: Both workspace and branch overflow -> balanced 50/50 split, neither collapses
        let bothLong = BalancedPillWidthAllocation.allocate(
            availableWidth: 358,
            spacing: 8,
            primaryIdeal: 280,
            secondaryIdeal: 340
        )
        XCTAssertEqual(bothLong, BalancedPillWidthAllocation(primary: 175, secondary: 175))

        // Case 5: Single pill (No Project selected -> secondaryIdeal == 0) gets full available width
        let singlePill = BalancedPillWidthAllocation.allocate(
            availableWidth: 358,
            spacing: 8,
            primaryIdeal: 400,
            secondaryIdeal: 0
        )
        XCTAssertEqual(singlePill, BalancedPillWidthAllocation(primary: 358, secondary: 0))
    }

    @MainActor
    func testHomeSelectedBranchPreservedAcrossKmpSummaryMergeAndDraftMigration() async {
        let store = AntigravitySessionStore.makeESDDVerificationStore()
        store.isVerificationMode = false
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        let repoUri = "file:///Users/dev/code/sample-svc"
        let fixBranch = "fix/feedback-compose-send"
        store.workspaces = [
            WorkspaceInfo(
                workspaceUri: repoUri,
                displayName: "sample-svc",
                activeBranch: "",
                isCloud: false,
                originInstanceUuid: "host-1",
                originHostName: "Dev-Mac"
            )
        ]
        store.projects = [
            ProjectWorkspace(
                id: "sample-svc",
                name: "sample-svc",
                pathDisplay: "~/code/sample-svc",
                workspaceUri: repoUri,
                runtime: .macBookPro,
                hostName: "Dev-Mac",
                activeBranch: "",
                originInstanceUuid: "host-1"
            )
        ]
        store.seedRepoBranchesForFixture(
            RepoBranchesSnapshot(
                repoUri: repoUri,
                repoPath: "/Users/dev/code/sample-svc",
                repoName: "sample-svc",
                branches: [
                    RepoBranchInfo(name: fixBranch, isCurrentBranch: true),
                    RepoBranchInfo(name: "main", isCurrentBranch: false)
                ]
            ),
            instanceUuid: "host-1"
        )
        store.setHomeBranchSelection(projectId: "sample-svc", branchName: fixBranch, createNewWorktree: false)

        // 1. Creating an optimistic draft from Home carries the selected fix branch (never falls back to "main")
        let draftId = store.createConversationInProject(
            "sample-svc",
            title: "Check branch alignment",
            initialPrompt: nil,
            isCloudOverride: false,
            selectedBranchName: fixBranch,
            createNewWorktree: false
        )
        let draftSummary = store.summaries.first(where: { $0.cascadeId == draftId })
        XCTAssertEqual(draftSummary?.branchName, fixBranch)

        // 2. If a server summary for the newly allocated cascadeId arrives with omitted branch ("") BEFORE
        // migrateCascadeSession runs, migration must preserve the optimistic draft's selected branch.
        let serverId = "server-uuid-branch-align-1"
        store.summaries.insert(
            CascadeSummary(
                cascadeId: serverId,
                title: "Check branch alignment",
                projectSlug: "sample-svc",
                workspaceUri: repoUri,
                branchName: "",
                status: .inProgress,
                stepCount: 1,
                updatedAt: Date(),
                statusSubtitle: "Running",
                isCloud: false,
                originInstanceUuid: "host-1",
                originHostName: "Dev-Mac"
            ),
            at: 0
        )
        store.migrateCascadeSession(from: draftId, to: serverId)
        XCTAssertEqual(
            store.summaries.first(where: { $0.cascadeId == serverId })?.branchName,
            fixBranch,
            "Draft migration must preserve selected branch when incoming server summary omits gitBranch"
        )

        // 3. Subsequent KMP summary stream delta with omitted branch ("") must not clobber the resolved fix branch.
        await store.applyKmpSummaryUpdatesBatch(
            [
                CascadeSummary(
                    cascadeId: serverId,
                    title: "Check branch alignment",
                    projectSlug: "sample-svc",
                    workspaceUri: repoUri,
                    branchName: "",
                    status: .inProgress,
                    stepCount: 2,
                    updatedAt: Date(),
                    statusSubtitle: "Running",
                    isCloud: false,
                    originInstanceUuid: "host-1",
                    originHostName: "Dev-Mac"
                )
            ],
            generation: store.summaryStreamGeneration
        )
        XCTAssertEqual(
            store.summaries.first(where: { $0.cascadeId == serverId })?.branchName,
            fixBranch,
            "KMP summary delta with empty wire branch must preserve existing branch"
        )

        // 4. Authoritative server branch update wins once Desktop reports gitBranch.
        await store.applyKmpSummaryUpdatesBatch(
            [
                CascadeSummary(
                    cascadeId: serverId,
                    title: "Check branch alignment",
                    projectSlug: "sample-svc",
                    workspaceUri: repoUri,
                    branchName: "fix/feedback-compose-send-v2",
                    status: .done,
                    stepCount: 3,
                    updatedAt: Date(),
                    statusSubtitle: "3 steps",
                    isCloud: false,
                    originInstanceUuid: "host-1",
                    originHostName: "Dev-Mac"
                )
            ],
            generation: store.summaryStreamGeneration
        )
        XCTAssertEqual(
            store.summaries.first(where: { $0.cascadeId == serverId })?.branchName,
            "fix/feedback-compose-send-v2"
        )
    }
}
