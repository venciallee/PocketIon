import XCTest
@testable import AntigravityData

final class AutomationSearchAndCloud403Tests: XCTestCase {

    // MARK: - Protobuf Helpers

    private func pbVarint(_ field: Int, _ value: UInt64) -> Data {
        var out = Data()
        out.append(contentsOf: ProtobufStepCodec.encodeVarint(UInt64((field << 3) | 0)))
        out.append(contentsOf: ProtobufStepCodec.encodeVarint(value))
        return out
    }

    private func pbLen(_ field: Int, _ payload: Data) -> Data {
        var out = Data()
        out.append(contentsOf: ProtobufStepCodec.encodeVarint(UInt64((field << 3) | 2)))
        out.append(contentsOf: ProtobufStepCodec.encodeVarint(UInt64(payload.count)))
        out.append(payload)
        return out
    }

    private func pbStr(_ field: Int, _ text: String) -> Data {
        pbLen(field, Data(text.utf8))
    }

    private func makeCloudConversationEntry(
        id: String,
        title: String,
        updatedEpochSec: UInt64,
        workspaceUri: String = ""
    ) -> Data {
        var ts = Data()
        ts.append(pbVarint(1, updatedEpochSec))
        var conv = Data()
        conv.append(pbStr(1, title))
        conv.append(pbVarint(2, 5))
        conv.append(pbLen(3, ts))
        conv.append(pbStr(4, id))
        conv.append(pbVarint(5, 1))
        if !workspaceUri.isEmpty {
            var ws = Data()
            ws.append(pbStr(1, workspaceUri))
            conv.append(pbLen(9, ws))
        }
        return conv
    }

    private func makeMockSession(
        handler: @escaping @Sendable (URLRequest) throws -> (HTTPURLResponse, Data)
    ) -> URLSession {
        Auto403MockURLProtocol.storage.setHandler(handler)
        let config = URLSessionConfiguration.ephemeral
        config.protocolClasses = [Auto403MockURLProtocol.self]
        return URLSession(configuration: config)
    }

    override func tearDown() {
        Auto403MockURLProtocol.storage.setHandler(nil)
        super.tearDown()
    }

    // MARK: - 1. Local Summary UUID Classification & Soft-Delete Filtering

    @MainActor
    func testLocalSummaryWithEmptyWorkspacesAndUuidProjectIdStaysLocalAndNeverLeaksUuid() {
        let localProjUuid = "11111111-2222-3333-4444-555555555555"
        let payload: JSONValue = .object([
            "summary": .string("Evening Hydration Reminder"),
            "stepCount": .int(4),
            "status": .string("CASCADE_RUN_STATUS_IDLE"),
            "projectId": .string(localProjUuid),
            "workspaces": .array([]),
        ])

        let decoded = AntigravityRPCClient.decodeTrajectorySummaryEntry(
            cascadeId: "local-auto-run-01",
            value: payload,
            forceCloud: false
        )

        XCTAssertNotNil(decoded)
        XCTAssertEqual(decoded?.isCloud, false, "Local Desktop summary without workspace URI must stay local")
        XCTAssertNil(decoded?.cloudProjectId, "Local Desktop project UUID must never leak into cloudProjectId")
        XCTAssertEqual(decoded?.localProjectId, localProjUuid)
        XCTAssertEqual(decoded?.workspaceUri, "", "Must not fabricate synthetic cloud://<uuid> URI for local summary")
        XCTAssertEqual(decoded?.projectSlug, "Recents", "Raw project UUID must not leak into projectSlug")
        XCTAssertEqual(decoded?.branchName, "")

        let relayHost = RemoteHostInstance(
            instanceId: "mac-dev-01",
            hostname: "dev-mac",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/mac-dev-01")!,
            isOnline: true
        )
        let store = AntigravitySessionStore(activeHost: relayHost, createInitialRPCClient: false)
        XCTAssertFalse(store.isSummaryCloudRuntime(decoded!))

        // Soft-deleted summaries (`deleted`, `isDeleted`, `is_deleted`) must be filtered out
        for key in ["deleted", "isDeleted", "is_deleted"] {
            let deletedPayload: JSONValue = .object([
                "summary": .string("Deleted Reminder"),
                "stepCount": .int(3),
                "status": .string("CASCADE_RUN_STATUS_IDLE"),
                key: .bool(true),
            ])
            XCTAssertNil(
                AntigravityRPCClient.decodeTrajectorySummaryEntry(
                    cascadeId: "deleted-\(key)",
                    value: deletedPayload,
                    forceCloud: false
                ),
                "Summary with \(key)=true must be hidden from search and lists"
            )
        }

        // Unmatched Direct OnePlatform ephemeral UUID workspace URI must fall back cleanly to Recents
        let listResp = pbLen(
            1,
            makeCloudConversationEntry(
                id: "projects/demo-proj/locations/global/conversations/cid-ephemeral-1",
                title: "Cloud Reminder",
                updatedEpochSec: 1_740_000_500,
                workspaceUri: "file:///workspace/\(localProjUuid)"
            )
        )
        let page = DirectOnePlatformCodec.decodeListConversationsResponse(listResp)
        XCTAssertEqual(page.summaries.count, 1)
        XCTAssertEqual(page.summaries[0].projectSlug, "Recents")
        XCTAssertEqual(page.summaries[0].workspaceUri, "")
    }

    func testDirectCloudListConversationsFiltersSubagentsAndHiddenInternalAndRollsUpActiveChild() {
        let parentFullId = "v1/default/jetski_remote_agents_3p_devbox/11111111-aaaa-bbbb-cccc-000000000001"
        let parentBareId = "11111111-aaaa-bbbb-cccc-000000000001"
        let idleParentId = "v1/default/jetski_remote_agents_3p_devbox/22222222-aaaa-bbbb-cccc-000000000002"
        let bgTaskConvId = "v1/default/jetski_remote_agents_3p_devbox/33333333-aaaa-bbbb-cccc-000000000003"

        // 1. Running child subagent arrives BEFORE its parent, referencing bare parent UUID
        var runningSubagent = Data()
        runningSubagent.append(pbStr(1, "Subagent"))
        runningSubagent.append(pbVarint(2, 4))
        runningSubagent.append(pbStr(4, "v1/default/jetski_remote_agents_3p_devbox/sub-active-1"))
        runningSubagent.append(pbVarint(5, 2)) // RUNNING
        runningSubagent.append(pbLen(17, pbStr(5, parentBareId) + pbLen(8, pbStr(1, "research") + pbStr(2, "MCP Events Code Researcher"))))

        // 2. Completed subagent of idleParentId must be hidden and MUST NOT mark idleParentId running
        var finishedSubagent = Data()
        finishedSubagent.append(pbStr(1, "MCP Apps Code Researcher"))
        finishedSubagent.append(pbVarint(2, 12))
        finishedSubagent.append(pbStr(4, "v1/default/jetski_remote_agents_3p_devbox/sub-done-2"))
        finishedSubagent.append(pbVarint(5, 1))
        finishedSubagent.append(pbLen(17, pbStr(5, idleParentId)))

        // 3. Subagent with only subagent_spec (no parent_conversation_id)
        var specOnlySubagent = Data()
        specOnlySubagent.append(pbStr(1, "Skills Researcher"))
        specOnlySubagent.append(pbVarint(2, 3))
        specOnlySubagent.append(pbStr(4, "v1/default/jetski_remote_agents_3p_devbox/sub-spec-3"))
        specOnlySubagent.append(pbVarint(5, 1))
        specOnlySubagent.append(pbLen(17, pbLen(8, pbStr(1, "research"))))

        // 4. Subagent flagged only via CortexTrajectorySource.SUBAGENT (16)
        var sourceOnlySubagent = Data()
        sourceOnlySubagent.append(pbStr(1, "Source Subagent"))
        sourceOnlySubagent.append(pbVarint(2, 2))
        sourceOnlySubagent.append(pbStr(4, "v1/default/jetski_remote_agents_3p_devbox/sub-src-4"))
        sourceOnlySubagent.append(pbVarint(5, 1))
        sourceOnlySubagent.append(pbVarint(20, 16))

        // 5. Hidden internal via trajectory_metadata.source_metadata.hide_from_conversation_list = true
        var hiddenSourceMeta = Data()
        hiddenSourceMeta.append(pbStr(1, "Hidden Tool Task"))
        hiddenSourceMeta.append(pbVarint(2, 2))
        hiddenSourceMeta.append(pbStr(4, "v1/default/jetski_remote_agents_3p_devbox/hidden-5"))
        hiddenSourceMeta.append(pbVarint(5, 1))
        hiddenSourceMeta.append(pbLen(17, pbLen(12, pbVarint(3, 1))))

        // 6. Battle-mode fork (trajectory_metadata.is_battle_mode_fork = true)
        var battleFork = Data()
        battleFork.append(pbStr(1, "Battle Fork"))
        battleFork.append(pbVarint(2, 2))
        battleFork.append(pbStr(4, "v1/default/jetski_remote_agents_3p_devbox/battle-6"))
        battleFork.append(pbVarint(5, 1))
        battleFork.append(pbLen(17, pbVarint(16, 1)))

        // 7. Side question (22) and commit-message generation (23)
        var sideQuestion = Data()
        sideQuestion.append(pbStr(1, "Side Question"))
        sideQuestion.append(pbVarint(2, 2))
        sideQuestion.append(pbStr(4, "v1/default/jetski_remote_agents_3p_devbox/side-7"))
        sideQuestion.append(pbVarint(5, 1))
        sideQuestion.append(pbVarint(22, 22))

        var commitGen = Data()
        commitGen.append(pbStr(1, "Commit Msg"))
        commitGen.append(pbVarint(2, 1))
        commitGen.append(pbStr(4, "v1/default/jetski_remote_agents_3p_devbox/commit-8"))
        commitGen.append(pbVarint(5, 1))
        commitGen.append(pbVarint(22, 23))

        // 8. Visible parent conversations
        var activeParent = Data()
        activeParent.append(pbStr(1, "Research MCP Progress"))
        activeParent.append(pbVarint(2, 9))
        activeParent.append(pbStr(4, parentFullId))
        activeParent.append(pbVarint(5, 1))
        activeParent.append(pbLen(15, pbVarint(8, 1)))

        var idleParent = Data()
        idleParent.append(pbStr(1, "Finished Research"))
        idleParent.append(pbVarint(2, 8))
        idleParent.append(pbStr(4, idleParentId))
        idleParent.append(pbVarint(5, 1))

        var bgTaskConv = Data()
        bgTaskConv.append(pbStr(1, "Background Worker"))
        bgTaskConv.append(pbVarint(2, 6))
        bgTaskConv.append(pbStr(4, bgTaskConvId))
        bgTaskConv.append(pbVarint(5, 1))
        bgTaskConv.append(pbVarint(21, 1))
        bgTaskConv.append(pbVarint(29, 2))

        var listResp = Data()
        for entry in [
            runningSubagent,
            finishedSubagent,
            specOnlySubagent,
            sourceOnlySubagent,
            hiddenSourceMeta,
            battleFork,
            sideQuestion,
            commitGen,
            activeParent,
            idleParent,
            bgTaskConv
        ] {
            listResp.append(pbLen(1, entry))
        }

        let page = DirectOnePlatformCodec.decodeListConversationsResponse(listResp)
        XCTAssertEqual(
            page.summaries.map(\.cascadeId),
            [parentFullId, idleParentId, bgTaskConvId],
            "All subagent, battle-fork, hidden source_metadata, side-question, and commit-message entries must be excluded"
        )

        let decodedActiveParent = page.summaries[0]
        XCTAssertTrue(decodedActiveParent.hasRunningSubagents, "Active child subagent must roll up onto matching parent")
        XCTAssertFalse(decodedActiveParent.isUnread, "Running subagent rollup must suppress unread badge")
        XCTAssertTrue(decodedActiveParent.hasAuthoritativeActivityState)

        let decodedIdleParent = page.summaries[1]
        XCTAssertFalse(decodedIdleParent.hasRunningSubagents, "Finished child subagent must not mark parent running")

        let decodedBg = page.summaries[2]
        XCTAssertTrue(decodedBg.notFullyIdle)
        XCTAssertEqual(decodedBg.backgroundTaskCount, 2)
        XCTAssertTrue(decodedBg.isBackgroundWorking)
        XCTAssertFalse(decodedBg.isUnread)
        XCTAssertTrue(decodedBg.hasAuthoritativeActivityState)

        // JSON decoder parity: subagentSpec, SUBAGENT source, and nested trajectoryMetadata.sourceMetadata.hideFromConversationList
        XCTAssertNil(
            AntigravityRPCClient.decodeTrajectorySummaryEntry(
                cascadeId: "json-subagent-spec",
                value: .object([
                    "summary": .string("Subagent"),
                    "stepCount": .int(2),
                    "trajectoryMetadata": .object([
                        "subagentSpec": .object(["role": .string("Code Researcher")])
                    ])
                ])
            )
        )
        XCTAssertNil(
            AntigravityRPCClient.decodeTrajectorySummaryEntry(
                cascadeId: "json-subagent-source",
                value: .object([
                    "summary": .string("Subagent"),
                    "stepCount": .int(2),
                    "source": .string("CORTEX_TRAJECTORY_SOURCE_SUBAGENT")
                ])
            )
        )
        XCTAssertNil(
            AntigravityRPCClient.decodeTrajectorySummaryEntry(
                cascadeId: "json-nested-hide",
                value: .object([
                    "summary": .string("Hidden"),
                    "stepCount": .int(2),
                    "trajectoryMetadata": .object([
                        "sourceMetadata": .object(["hideFromConversationList": .bool(true)])
                    ])
                ])
            )
        )
        XCTAssertNil(
            AntigravityRPCClient.decodeTrajectorySummaryEntry(
                cascadeId: "json-snake-case-hide",
                value: .object([
                    "summary": .string("Hidden workflow"),
                    "stepCount": .int(4),
                    "trajectory_metadata": .object([
                        "source_metadata": .object(["hide_from_conversation_list": .bool(true)])
                    ])
                ])
            )
        )
        XCTAssertNil(
            AntigravityRPCClient.decodeTrajectorySummaryEntry(
                cascadeId: "json-non-interactive-str",
                value: .object([
                    "summary": .string("Non-interactive workflow"),
                    "stepCount": .int(4),
                    "trajectoryMetadata": .object([
                        "interactionMode": .string("INTERACTION_MODE_NON_INTERACTIVE")
                    ])
                ])
            )
        )
        XCTAssertNil(
            AntigravityRPCClient.decodeTrajectorySummaryEntry(
                cascadeId: "json-non-interactive-int",
                value: .object([
                    "summary": .string("Non-interactive workflow numeric"),
                    "stepCount": .int(4),
                    "trajectoryMetadata": .object([
                        "interactionMode": .int(2)
                    ])
                ])
            )
        )

        // DirectOnePlatformCodec protobuf field 17 -> field 25 == 2 (INTERACTION_MODE_NON_INTERACTIVE)
        var nonInteractiveEntry = Data()
        nonInteractiveEntry.append(pbStr(1, "Hidden workflow proto"))
        nonInteractiveEntry.append(pbVarint(2, 4))
        nonInteractiveEntry.append(pbStr(4, "projects/demo-proj/locations/global/conversations/cid-workflow-noninteractive"))
        nonInteractiveEntry.append(pbVarint(5, 1))
        nonInteractiveEntry.append(pbLen(17, pbVarint(25, 2)))

        var interactiveEntry = Data()
        interactiveEntry.append(pbStr(1, "Visible interactive chat"))
        interactiveEntry.append(pbVarint(2, 4))
        interactiveEntry.append(pbStr(4, "projects/demo-proj/locations/global/conversations/cid-interactive-visible"))
        interactiveEntry.append(pbVarint(5, 1))
        interactiveEntry.append(pbLen(17, pbVarint(25, 1)))

        var nonInteractiveResp = Data()
        nonInteractiveResp.append(pbLen(1, nonInteractiveEntry))
        nonInteractiveResp.append(pbLen(1, interactiveEntry))
        let nonInteractivePage = DirectOnePlatformCodec.decodeListConversationsResponse(nonInteractiveResp)
        XCTAssertEqual(nonInteractivePage.summaries.count, 1)
        XCTAssertEqual(
            nonInteractivePage.summaries.first?.cascadeId,
            "projects/demo-proj/locations/global/conversations/cid-interactive-visible"
        )

        // Jetbox event decoding: reports rawEntryCount before filtering and emits hidden IDs into deletes
        var updatesObj: [String: JSONValue] = [
            "cid-visible-1": .object([
                "summary": .string("Visible Chat"),
                "stepCount": .int(3),
                "status": .string("CASCADE_RUN_STATUS_IDLE"),
                "trajectoryMetadata": .object([
                    "interactionMode": .string("INTERACTION_MODE_INTERACTIVE")
                ])
            ])
        ]
        for idx in 1...99 {
            updatesObj["cid-workflow-\(idx)"] = .object([
                "summary": .string("RedTeam Audit Template"),
                "stepCount": .int(4),
                "status": .string("CASCADE_RUN_STATUS_IDLE"),
                "trajectoryMetadata": .object([
                    "sourceMetadata": .object(["hideFromConversationList": .bool(true)]),
                    "interactionMode": .string("INTERACTION_MODE_NON_INTERACTIVE")
                ])
            ])
        }
        let detailedEvent = AntigravityRPCClient.decodeJetboxSummariesEventDetailed([
            "updates": .object(updatesObj)
        ])
        XCTAssertEqual(detailedEvent.rawEntryCount, 100)
        XCTAssertEqual(detailedEvent.upserts.map(\.cascadeId), ["cid-visible-1"])
        XCTAssertEqual(detailedEvent.deletes.count, 99)
        XCTAssertTrue(detailedEvent.deletes.contains("cid-workflow-1"))
        XCTAssertTrue(detailedEvent.deletes.contains("cid-workflow-99"))
    }

    func testDesktopJetboxEvictsCliRowsAndPreservesCloudAndDesktop() {
        func row(_ source: JSONValue) -> JSONValue {
            .object([
                "source": source, "summary": .string("Review CLI command"), "stepCount": .int(3),
                "trajectoryMetadata": .object(["interactionMode": .string("INTERACTION_MODE_INTERACTIVE")])
            ])
        }
        let event: [String: JSONValue] = ["updates": .object([
            "terminal": row(.string("CORTEX_TRAJECTORY_SOURCE_CLI")),
            "numeric": row(.int(17)), "desktop": row(.int(18))
        ])]
        let local = AntigravityRPCClient.decodeJetboxSummariesEventDetailed(event)
        XCTAssertEqual(local.rawEntryCount, 3)
        XCTAssertEqual(local.upserts.map(\.cascadeId), ["desktop"])
        XCTAssertEqual(Set(local.deletes), ["terminal", "numeric"])
        XCTAssertEqual(AntigravityRPCClient.decodeJetboxSummariesEventDetailed(event, forceCloud: true).upserts.count, 3)
    }

    func testJetboxSnapshotAccumulatorUsesRawEntryCountForFullFrameSettlement() async {
        let accumulator = AntigravityRPCClient.JetboxSnapshotAccumulator()
        let visibleItem = CascadeSummary(
            cascadeId: "cid-visible-f0",
            title: "Visible Chat",
            projectSlug: "sample-repo",
            workspaceUri: "file:///Users/dev/sample-repo",
            branchName: "main",
            status: .done,
            stepCount: 4,
            updatedAt: Date(timeIntervalSince1970: 1_740_000_500)
        )
        await accumulator.merge(
            [visibleItem],
            rawEntryCount: 100,
            deletes: ["cid-hidden-1"],
            cloudProjectsById: [:]
        )
        let afterFullFrame = await accumulator.status()
        XCTAssertTrue(afterFullFrame.hasEntries)
        XCTAssertEqual(afterFullFrame.lastFrameItemCount, 100)
        XCTAssertNil(afterFullFrame.tailSettleDeadline, "A 100-raw-entry frame must not arm tailSettleDeadline after filtering")

        // A 100%-hidden middle frame still advances frame state without arming tail settle.
        await accumulator.merge(
            [],
            rawEntryCount: 100,
            deletes: ["cid-hidden-2"],
            cloudProjectsById: [:]
        )
        let afterHiddenFrame = await accumulator.status()
        XCTAssertEqual(afterHiddenFrame.lastFrameItemCount, 100)
        XCTAssertNil(afterHiddenFrame.tailSettleDeadline)

        // Tail frame (<100 raw entries) arms tailSettleDeadline.
        await accumulator.merge(
            [],
            rawEntryCount: 42,
            deletes: ["cid-hidden-3"],
            cloudProjectsById: [:]
        )
        let afterTailFrame = await accumulator.status()
        XCTAssertEqual(afterTailFrame.lastFrameItemCount, 42)
        XCTAssertNotNil(afterTailFrame.tailSettleDeadline)
    }

    // MARK: - 2. Poisoned Local Cache Self-Healing & Local Project Resolution

    @MainActor
    func testPoisonedLocalShardSummarySelfHealsAndResolvesLocalProject() {
        let localProjUuid = "aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee"
        let poisoned = CascadeSummary(
            cascadeId: "local-poisoned-01",
            title: "Evening Hydration Reminder",
            projectSlug: localProjUuid,
            workspaceUri: "cloud://\(localProjUuid)",
            branchName: "",
            status: .done,
            stepCount: 6,
            updatedAt: Date(timeIntervalSince1970: 1_740_000_200),
            isCloud: true,
            cloudProjectId: localProjUuid,
            originInstanceUuid: "mac-dev-01",
            originHostName: "dev-mac"
        )

        let healed = AntigravitySessionStore.healCachedLocalShardSummary(
            poisoned,
            knownCloudProjectIds: ["real-cloud-proj-01"]
        )
        XCTAssertFalse(healed.isCloud)
        XCTAssertNil(healed.cloudProjectId)
        XCTAssertEqual(healed.localProjectId, localProjUuid)
        XCTAssertEqual(healed.workspaceUri, "")
        XCTAssertEqual(healed.projectSlug, "Recents")

        let freshLocal = CascadeSummary(
            cascadeId: "local-poisoned-01",
            title: "Evening Hydration Reminder",
            projectSlug: "Recents",
            workspaceUri: "",
            branchName: "",
            status: .done,
            stepCount: 6,
            updatedAt: Date(timeIntervalSince1970: 1_740_000_200),
            isCloud: false,
            localProjectId: localProjUuid,
            originInstanceUuid: "mac-dev-01",
            originHostName: "dev-mac"
        )
        XCTAssertTrue(
            AntigravitySessionStore.isMisclassifiedLocalSummary(poisoned, comparedTo: freshLocal),
            "Poisoned cached summary must not re-poison fresh local summary on merge"
        )

        // When a local project matches `localProjectId`, reconcileLiveProjects resolves its display name & URI
        var summariesToReconcile = [healed]
        let existingLocalProj = ProjectWorkspace(
            id: "sample-svc",
            name: "sample-svc",
            pathDisplay: "/Users/dev/sample-svc",
            workspaceUri: "file:///Users/dev/sample-svc",
            runtime: .macBookPro,
            hostName: "dev-mac",
            activeBranch: "main",
            localProjectId: localProjUuid,
            originInstanceUuid: "mac-dev-01"
        )
        let reconciledProjects = AntigravitySessionStore.reconcileLiveProjects(
            workspaces: [
                WorkspaceInfo(
                    workspaceUri: "file:///Users/dev/sample-svc",
                    displayName: "sample-svc",
                    activeBranch: "main",
                    isCloud: false,
                    localProjectId: localProjUuid,
                    originInstanceUuid: "mac-dev-01",
                    originHostName: "dev-mac"
                )
            ],
            summaries: &summariesToReconcile,
            existingProjects: [existingLocalProj],
            hostName: "dev-mac",
            cloudProjects: []
        )
        XCTAssertEqual(summariesToReconcile[0].projectSlug, "sample-svc")
        XCTAssertEqual(summariesToReconcile[0].workspaceUri, "file:///Users/dev/sample-svc")
        XCTAssertFalse(reconciledProjects.contains(where: { $0.name == localProjUuid }))
    }

    // MARK: - 3. Resource-Level Cloud 403 Never Triggers Global Sign-Out (While 401 Still Does)

    @MainActor
    func testCloudGetConversation403DoesNotKickOutSessionWhile401StillTriggersReauth() async throws {
        final class ModeBox: @unchecked Sendable {
            private let lock = NSLock()
            private var statusCode: Int = 403
            func set(_ code: Int) { lock.lock(); statusCode = code; lock.unlock() }
            func get() -> Int { lock.lock(); defer { lock.unlock() }; return statusCode }
        }
        let modeBox = ModeBox()
        let cloudCid = "projects/demo-proj/locations/global/conversations/cid-deleted-403"
        let validListResp = pbLen(
            1,
            makeCloudConversationEntry(
                id: "projects/demo-proj/locations/global/conversations/cid-healthy-1",
                title: "Healthy Cloud Chat",
                updatedEpochSec: 1_740_000_500
            )
        )
        let pb403Status = pbVarint(1, 7) + pbStr(2, "The caller does not have permission")
        let pb401Status = pbVarint(1, 16) + pbStr(2, "Request had invalid authentication credentials.")

        let session = makeMockSession { req in
            let url = req.url!
            let path = url.path
            let okHeaders = ["Content-Type": "application/x-protobuf"]
            if url.host == "aicode.clients6.google.com" {
                let method = path.split(separator: "/").last.map(String.init) ?? ""
                switch method {
                case "ListConversations":
                    let ok = HTTPURLResponse(url: url, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: okHeaders)!
                    return (ok, validListResp)
                case "GetConversation", "SendUserCascadeMessage":
                    let code = modeBox.get()
                    let resp = HTTPURLResponse(url: url, statusCode: code, httpVersion: "HTTP/1.1", headerFields: okHeaders)!
                    return (resp, code == 401 ? pb401Status : pb403Status)
                default:
                    let ok = HTTPURLResponse(url: url, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: okHeaders)!
                    return (ok, Data())
                }
            }
            let offline = HTTPURLResponse(url: url, statusCode: 503, httpVersion: "HTTP/1.1", headerFields: nil)!
            return (offline, Data())
        }

        let relayHost = RemoteHostInstance(
            instanceId: "mac-dev-01",
            hostname: "dev-mac",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/mac-dev-01")!,
            isOnline: true
        )
        let client = AntigravityRPCClient(
            host: relayHost,
            sessionCookie: "SAPISID=test_sapisid; SID=test_sid",
            relayApiKey: "AI" + "zaSyVALIDKEY0000000000000000000000000",
            urlSession: session
        )
        await client.setDirectCloudRetryBaseDelayMs(0)

        // Part A: Even BEFORE session verification (cold launch cache tap), GetConversation 403 throws HttpError(403), NOT Unauthorized
        do {
            _ = try await client.fetchAllTrajectorySteps(cascadeId: cloudCid, isCloud: true)
            XCTFail("Expected HTTP 403 error on GetConversation")
        } catch let AntigravityRPCError.httpError(statusCode, body) {
            XCTAssertEqual(statusCode, 403)
            let formatted = ProtocolCompatibilityEngine.formatUserFacingRpcError(
                AntigravityRPCError.httpError(statusCode: statusCode, body: body)
            )
            XCTAssertTrue(formatted.contains("no longer accessible"), "Expected user-friendly 403 message, got: \(formatted)")
            XCTAssertFalse(formatted.hasPrefix("HTTP 403:"), "Should not double-prefix already formatted 403 message")
            XCTAssertFalse(formatted.contains("Unauthorized"), "Must not label resource 403 as Unauthorized")
        }

        // Part B: Verify AntigravitySessionStore does NOT trigger global reauth / cookie wipe / sign-in sheet on 403
        let store = AntigravitySessionStore(
            activeHost: relayHost,
            summaries: [
                CascadeSummary(
                    cascadeId: cloudCid,
                    title: "Evening Hydration Reminder",
                    projectSlug: "Recents",
                    workspaceUri: "",
                    branchName: "",
                    status: .done,
                    stepCount: 4,
                    updatedAt: Date(),
                    isCloud: true,
                    originHostName: "Antigravity"
                )
            ],
            activeCascadeId: cloudCid,
            createInitialRPCClient: false
        )
        store.isVerificationMode = false
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.isCloudOnline = true
        store.isCloudReauthRequired = false
        store.shouldClearCookiesOnNextCloudReauth = false
        store.isPresentingCloudReauthSheet = false
        store.rpcClient = client

        store.syncStepsForCascade(cloudCid, forceRefresh: true)
        for _ in 0..<80 {
            if store.stepLoadErrorText != nil { break }
            try await Task.sleep(nanoseconds: 25_000_000)
        }
        XCTAssertNotNil(store.stepLoadErrorText, "Error card should explain the inaccessible conversation")
        XCTAssertFalse(store.isCloudReauthRequired, "Resource-level 403 must NEVER set isCloudReauthRequired")
        XCTAssertFalse(store.shouldClearCookiesOnNextCloudReauth, "Resource-level 403 must NEVER clear cookies")
        XCTAssertFalse(store.isPresentingCloudReauthSheet, "Resource-level 403 must NEVER present re-login sheet")

        // Part C: Once Direct Cloud session is verified via ListConversations, SendUserCascadeMessage 403 also throws HttpError(403)
        let fed = try await client.fetchFederatedWorkspacesAndSummaries(
            skipRelayListRefresh: true,
            includeLocal: false,
            includeCloud: true
        )
        XCTAssertTrue(fed.cloudSucceeded)
        do {
            try await client.sendUserCascadeMessage(
                cascadeId: cloudCid,
                message: "Ping deleted chat",
                modelId: "MODEL_PLACEHOLDER_M37",
                isCloud: true
            )
            XCTFail("Expected HTTP 403 on verified-session SendUserCascadeMessage")
        } catch let AntigravityRPCError.httpError(statusCode, _) {
            XCTAssertEqual(statusCode, 403)
        }

        // Part D: Genuine HTTP 401 UNAUTHENTICATED still throws .unauthorized and sets isCloudReauthRequired
        modeBox.set(401)
        do {
            _ = try await client.fetchAllTrajectorySteps(cascadeId: cloudCid, isCloud: true)
            XCTFail("Expected Unauthorized on HTTP 401")
        } catch AntigravityRPCError.unauthorized {
            // Expected
        }
        store.stepLoadErrorText = nil
        store.syncStepsForCascade(cloudCid, forceRefresh: true)
        for _ in 0..<80 {
            if store.isCloudReauthRequired { break }
            try await Task.sleep(nanoseconds: 25_000_000)
        }
        XCTAssertTrue(store.isCloudReauthRequired, "Genuine HTTP 401 MUST still trigger reauth")
        XCTAssertFalse(
            store.shouldClearCookiesOnNextCloudReauth,
            "Reauth must preserve accounts.google.com SSO cookies for headless renewal / 1-tap sign-in"
        )
    }

    // MARK: - 4. iOS Cloud Eviction Respects `hasMoreCloudPages` (Not Hardcoded >= 20)

    @MainActor
    func testCloudEvictionDeletesStaleEntryWhenHasMoreCloudPagesIsFalseEvenAbove20Summaries() async throws {
        let baseTs: TimeInterval = 1_740_000_000
        let deletedOldId = "cloud-deleted-old-00"
        let pageTwoOldId = "cloud-page2-old-00"
        let active24: [CascadeSummary] = (1...24).map { idx in
            CascadeSummary(
                cascadeId: "cloud-active-\(idx)",
                title: "Cloud Chat \(idx)",
                projectSlug: "Recents",
                workspaceUri: "",
                branchName: "",
                status: .done,
                stepCount: 3,
                updatedAt: Date(timeIntervalSince1970: baseTs + Double(idx * 60)),
                isCloud: true,
                originHostName: "Antigravity"
            )
        }
        let deletedOld = CascadeSummary(
            cascadeId: deletedOldId,
            title: "Deleted Reminder",
            projectSlug: "Recents",
            workspaceUri: "",
            branchName: "",
            status: .done,
            stepCount: 2,
            updatedAt: Date(timeIntervalSince1970: baseTs - 600),
            isCloud: true,
            originHostName: "Antigravity"
        )

        let relayHost = RemoteHostInstance(
            instanceId: "mac-dev-01",
            hostname: "dev-mac",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/mac-dev-01")!,
            isOnline: true
        )
        let store = AntigravitySessionStore(
            activeHost: relayHost,
            summaries: active24 + [deletedOld],
            createInitialRPCClient: false
        )
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true

        // 1. Handshake returns 24 Cloud summaries with hasMoreCloudPages = false -> deletedOldId MUST be evicted!
        let dummyClient = AntigravityRPCClient(
            host: relayHost,
            sessionCookie: "SAPISID=test_sapisid; SID=test_sid"
        )
        store.applyVerifiedLiveConnection(
            host: relayHost,
            client: dummyClient,
            handshake: BackendHandshakeResult(
                latencyMs: 12,
                workspaces: [],
                summaries: active24,
                isSelectedHostOnline: true,
                isCloudReachable: true,
                initialSyncCompleted: true,
                hasMoreCloudPages: false
            )
        )
        XCTAssertFalse(
            store.summaries.contains(where: { $0.cascadeId == deletedOldId }),
            "Deleted Cloud summary must be evicted when hasMoreCloudPages=false even with >=20 returned summaries"
        )

        // 2. When hasMoreCloudPages = true, an older page-2 cached Cloud summary MUST be preserved until backfill finishes
        let pageTwoOld = CascadeSummary(
            cascadeId: pageTwoOldId,
            title: "Older Page 2 Chat",
            projectSlug: "Recents",
            workspaceUri: "",
            branchName: "",
            status: .done,
            stepCount: 2,
            updatedAt: Date(timeIntervalSince1970: baseTs - 900),
            isCloud: true,
            originHostName: "Antigravity"
        )
        store.summaries = active24 + [pageTwoOld]
        store.applyVerifiedLiveConnection(
            host: relayHost,
            client: dummyClient,
            handshake: BackendHandshakeResult(
                latencyMs: 12,
                workspaces: [],
                summaries: active24,
                isSelectedHostOnline: true,
                isCloudReachable: true,
                initialSyncCompleted: true,
                hasMoreCloudPages: true
            )
        )
        XCTAssertTrue(
            store.summaries.contains(where: { $0.cascadeId == pageTwoOldId }),
            "Older cached Cloud summary must be preserved when hasMoreCloudPages=true"
        )
    }

    // MARK: - 5. Delete Cloud Trigger Automation Evicts Linked Conversation & Refreshes

    @MainActor
    func testDeleteCloudTriggerAutomationEvictsStaleLinkedConversationAndRefreshes() async throws {
        final class Tracker: @unchecked Sendable {
            private let lock = NSLock()
            private var deleted = false
            private var listConvsAfterDelete = 0
            func markDeleted() { lock.lock(); deleted = true; lock.unlock() }
            func isDeleted() -> Bool { lock.lock(); defer { lock.unlock() }; return deleted }
            func recordListConvs() { lock.lock(); if deleted { listConvsAfterDelete += 1 }; lock.unlock() }
            func listConvsCountAfterDelete() -> Int { lock.lock(); defer { lock.unlock() }; return listConvsAfterDelete }
        }
        let tracker = Tracker()
        let triggerId = "projects/demo-proj/locations/global/triggers/trig-water"
        let qualifiedCid = "projects/demo-proj/locations/global/conversations/cid-water-01"
        let bareCid = "cid-water-01"
        let survivorCid = "projects/demo-proj/locations/global/conversations/cid-keep-02"
        let survivorListResp = pbLen(
            1,
            makeCloudConversationEntry(
                id: survivorCid,
                title: "Active Project Chat",
                updatedEpochSec: 1_740_000_800
            )
        )

        let session = makeMockSession { req in
            let url = req.url!
            let method = url.path.split(separator: "/").last.map(String.init) ?? ""
            let ok = HTTPURLResponse(
                url: url,
                statusCode: 200,
                httpVersion: "HTTP/1.1",
                headerFields: ["Content-Type": "application/x-protobuf"]
            )!
            if url.host == "aicode.clients6.google.com" {
                switch method {
                case "DeleteTrigger":
                    tracker.markDeleted()
                    return (ok, Data())
                case "ListTriggers":
                    return (ok, Data())
                case "ListConversations":
                    tracker.recordListConvs()
                    return (ok, survivorListResp)
                default:
                    return (ok, Data())
                }
            }
            let offline = HTTPURLResponse(url: url, statusCode: 503, httpVersion: "HTTP/1.1", headerFields: nil)!
            return (offline, Data())
        }

        let relayHost = RemoteHostInstance(
            instanceId: "mac-dev-01",
            hostname: "dev-mac",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/mac-dev-01")!,
            isOnline: true
        )
        let client = AntigravityRPCClient(
            host: relayHost,
            sessionCookie: "SAPISID=test_sapisid; SID=test_sid",
            relayApiKey: "AI" + "zaSyVALIDKEY0000000000000000000000000",
            urlSession: session
        )
        let store = AntigravitySessionStore(
            activeHost: relayHost,
            summaries: [
                CascadeSummary(
                    cascadeId: bareCid,
                    title: "Evening Hydration Reminder",
                    projectSlug: "Recents",
                    workspaceUri: "",
                    branchName: "",
                    status: .done,
                    stepCount: 3,
                    updatedAt: Date(timeIntervalSince1970: 1_740_000_100),
                    isCloud: true,
                    originHostName: "Antigravity"
                )
            ],
            automations: [
                AutomationItem(
                    id: triggerId,
                    title: "Evening Hydration Reminder",
                    projectSlug: "Antigravity Cloud",
                    scheduleSummary: "Every day at 20:00",
                    section: .scheduled,
                    nextRunText: "Today 20:00",
                    lastRunText: "Succeeded",
                    lastRunCascadeId: qualifiedCid,
                    originInstanceUuid: "cloud:aicode"
                )
            ],
            createInitialRPCClient: false
        )
        store.isVerificationMode = false
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.isCloudOnline = true
        store.rpcClient = client

        store.deleteAutomation(triggerId)
        for _ in 0..<80 {
            if tracker.listConvsCountAfterDelete() > 0 && store.summaries.contains(where: { $0.cascadeId == survivorCid }) {
                break
            }
            try await Task.sleep(nanoseconds: 25_000_000)
        }

        XCTAssertTrue(tracker.isDeleted(), "DeleteTrigger RPC must be invoked")
        XCTAssertGreaterThan(tracker.listConvsCountAfterDelete(), 0, "Conversation summaries must refresh after deleteAutomation")
        XCTAssertFalse(store.automations.contains(where: { $0.id == triggerId }))
        XCTAssertFalse(
            store.summaries.contains(where: { AntigravityCloudDetector.matchesCascadeIdentifier($0.cascadeId, qualifiedCid) }),
            "Deleted Cloud Trigger's stale linked conversation must be evicted from summaries/search"
        )
        XCTAssertTrue(store.summaries.contains(where: { $0.cascadeId == survivorCid }))
    }

    // MARK: - 6. Local GetSidecars Failure Must Never Wipe Automations When Cloud Triggers Are Empty

    @MainActor
    func testListAutomationsPropagatesLocalGetSidecarsFailureWhenCloudTriggersEmptyAndPreservesCache() async throws {
        final class Tracker: @unchecked Sendable {
            private let lock = NSLock()
            private var manageCalls = 0
            private var getSidecarsCalls = 0
            private var listTriggersCalls = 0
            func recordManage() { lock.lock(); manageCalls += 1; lock.unlock() }
            func recordGetSidecars() { lock.lock(); getSidecarsCalls += 1; lock.unlock() }
            func recordListTriggers() { lock.lock(); listTriggersCalls += 1; lock.unlock() }
            func snapshot() -> (manage: Int, getSidecars: Int, listTriggers: Int) {
                lock.lock(); defer { lock.unlock() }
                return (manageCalls, getSidecarsCalls, listTriggersCalls)
            }
        }
        let tracker = Tracker()
        let instanceUuid = "11111111-2222-4333-8444-555555555555"

        let session = makeMockSession { req in
            let path = req.url?.path ?? ""
            let bodyData: Data = {
                if let body = req.httpBody, !body.isEmpty { return body }
                guard let stream = req.httpBodyStream else { return Data() }
                stream.open()
                defer { stream.close() }
                var out = Data()
                var buf = [UInt8](repeating: 0, count: 4096)
                while stream.hasBytesAvailable {
                    let read = stream.read(&buf, maxLength: buf.count)
                    if read <= 0 { break }
                    out.append(buf, count: read)
                }
                return out
            }()
            let bodyText = String(data: bodyData, encoding: .utf8) ?? ""
            if path.hasSuffix("/ListTriggers") {
                tracker.recordListTriggers()
                return (
                    HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: nil, headerFields: ["Content-Type": "application/x-protobuf"])!,
                    Data()
                )
            }
            if path.hasSuffix("/ProxyCommand") {
                if bodyText.contains("ManageSidecar") {
                    tracker.recordManage()
                    let okPayload = Data("{}".utf8).base64EncodedString()
                    let jspb = "[\"\(okPayload)\",[[\"content-type\",\"application/json\"]]]"
                    return (
                        HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: nil, headerFields: ["Content-Type": "application/json+protobuf"])!,
                        Data(jspb.utf8)
                    )
                }
                if bodyText.contains("GetSidecars") {
                    tracker.recordGetSidecars()
                    return (
                        HTTPURLResponse(url: req.url!, statusCode: 500, httpVersion: nil, headerFields: ["Content-Type": "text/plain"])!,
                        Data("internal server error".utf8)
                    )
                }
                let okPayload = Data("{}".utf8).base64EncodedString()
                let jspb = "[\"\(okPayload)\",[[\"content-type\",\"application/json\"]]]"
                return (
                    HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: nil, headerFields: ["Content-Type": "application/json+protobuf"])!,
                    Data(jspb.utf8)
                )
            }
            return (
                HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: nil, headerFields: ["Content-Type": "application/json"])!,
                Data("{}".utf8)
            )
        }

        let relayHost = RemoteHostInstance(
            instanceId: instanceUuid,
            hostname: "demo-mac",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/\(instanceUuid)")!,
            isOnline: true
        )
        let client = AntigravityRPCClient(
            host: relayHost,
            sessionCookie: "SAPISID=test_sapisid; SID=test_sid",
            relayApiKey: "AI" + "zaSyVALIDKEY0000000000000000000000000",
            urlSession: session
        )
        await client.seedRelayState(
            resolvedInstanceUuid: instanceUuid,
            authUser: "0",
            relayApiKey: "AI" + "zaSyVALIDKEY0000000000000000000000000",
            relayInstances: [
                RelayInstanceInfo(uuid: instanceUuid, name: "demo-mac", version: "2.36.0", status: .connected)
            ]
        )

        // 1. Direct listAutomations() must throw local GetSidecars error even when ListTriggers returns 200 empty.
        do {
            _ = try await client.listAutomations(includeAllOnlineLocalHosts: true)
            XCTFail("Expected listAutomations to propagate local GetSidecars 500 instead of returning empty []")
        } catch {
            // Expected
        }

        // 2. Resuming a paused automation when follow-up GetSidecars fails must preserve all 3 automations.
        let initialItems = [
            AutomationItem(
                id: "auto-morning-1",
                title: "Morning Brief",
                projectSlug: "sample-svc",
                scheduleSummary: "sample-svc · Daily at 09:00 · Flash",
                section: .scheduled,
                nextRunText: "Tomorrow, 09:00",
                lastRunText: "Succeeded",
                cronExpression: "0 9 * * *",
                isEnabled: true,
                isScheduleBuiltin: true,
                originInstanceUuid: instanceUuid
            ),
            AutomationItem(
                id: "auto-review-2",
                title: "Evening Bug Review",
                projectSlug: "sample-svc",
                scheduleSummary: "sample-svc · Daily at 21:00 · Flash",
                section: .scheduled,
                nextRunText: "Tomorrow, 21:00",
                lastRunText: "Succeeded",
                cronExpression: "0 21 * * *",
                isEnabled: true,
                isScheduleBuiltin: true,
                originInstanceUuid: instanceUuid
            ),
            AutomationItem(
                id: "auto-hydration-3",
                title: "Evening Hydration Reminder",
                projectSlug: "This Computer",
                scheduleSummary: "This Computer · Daily at 21:00 · Flash",
                section: .paused,
                nextRunText: "Paused",
                lastRunText: "Paused",
                cronExpression: "0 21 * * *",
                isEnabled: false,
                isScheduleBuiltin: true,
                originInstanceUuid: instanceUuid
            )
        ]

        let store = AntigravitySessionStore(
            activeHost: relayHost,
            automations: initialItems,
            createInitialRPCClient: false
        )
        store.isVerificationMode = false
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.isCloudOnline = true
        store.rpcClient = client

        store.resumeAutomation("auto-hydration-3")
        for _ in 0..<80 {
            let snap = tracker.snapshot()
            if snap.manage >= 1 && snap.getSidecars >= 2 && snap.listTriggers >= 2 {
                break
            }
            try await Task.sleep(nanoseconds: 25_000_000)
        }

        let snap = tracker.snapshot()
        XCTAssertEqual(snap.manage, 1, "ManageSidecar ENABLE must be invoked")
        XCTAssertGreaterThanOrEqual(snap.listTriggers, 2, "ListTriggers succeeded with empty cloud list")
        XCTAssertEqual(store.automations.count, 3, "Failed follow-up GetSidecars must never wipe existing automations")
        XCTAssertEqual(
            store.automations.first(where: { $0.id == "auto-hydration-3" })?.section,
            .scheduled,
            "Resumed automation must remain scheduled when silent follow-up refresh fails"
        )
    }

    func testMalformedSlashCronFieldDoesNotCrashNextFireDescription() {
        XCTAssertNil(AutomationScheduleCodec.nextFireDate(from: "/ 21 * * *"))
        XCTAssertFalse(AutomationScheduleCodec.nextFireDescription(from: "/ 21 * * *").isEmpty)
    }

    func testSwiftListAutomationsFallsBackToDesktopTriggersRetriesPeerHostAndSuppressesSelfIdSlug() async throws {
        let hostAId = "inst-alpha-001"
        let hostBId = "inst-beta-002"

        final class Counter: @unchecked Sendable {
            private let lock = NSLock()
            var listInstances = 0
            var listProjects = 0
            var readProject = 0
            var hostBAttempts = 0
            var triggerMethods: [String] = []
            func incListInstances() { lock.lock(); listInstances += 1; lock.unlock() }
            func incListProjects() { lock.lock(); listProjects += 1; lock.unlock() }
            func incReadProject() { lock.lock(); readProject += 1; lock.unlock() }
            func incHostB() -> Int { lock.lock(); hostBAttempts += 1; let v = hostBAttempts; lock.unlock(); return v }
            func recordTrigger(_ m: String) { lock.lock(); triggerMethods.append(m); lock.unlock() }
            func snapshot() -> (Int, Int, Int, Int, [String]) {
                lock.lock(); defer { lock.unlock() }
                return (listInstances, listProjects, readProject, hostBAttempts, triggerMethods)
            }
        }

        let counter = Counter()
        let config = URLSessionConfiguration.ephemeral
        config.protocolClasses = [Auto403MockURLProtocol.self]
        let session = URLSession(configuration: config)
        defer {
            Auto403MockURLProtocol.storage.setHandler(nil)
            session.invalidateAndCancel()
        }

        let jspbResp: @Sendable (URL, String) -> (HTTPURLResponse, Data) = { url, json in
            let b64 = Data(json.utf8).base64EncodedString()
            let jspb = "[\"\(b64)\",[[\"content-type\",\"application/json\"]]]"
            let resp = HTTPURLResponse(url: url, statusCode: 200, httpVersion: nil, headerFields: ["Content-Type": "application/json+protobuf"])!
            return (resp, Data(jspb.utf8))
        }

        Auto403MockURLProtocol.storage.setHandler { req in
            let url = req.url!
            let path = url.path
            let bodyData = req.httpBody ?? {
                guard let stream = req.httpBodyStream else { return Data() }
                stream.open()
                defer { stream.close() }
                var out = Data()
                var buf = [UInt8](repeating: 0, count: 4096)
                while stream.hasBytesAvailable {
                    let n = stream.read(&buf, maxLength: buf.count)
                    if n <= 0 { break }
                    out.append(buf, count: n)
                }
                return out
            }()
            let bodyText = String(decoding: bodyData, as: UTF8.self)

            if url.host == "aicode.clients6.google.com" {
                let resp = HTTPURLResponse(url: url, statusCode: 501, httpVersion: nil, headerFields: ["Content-Type": "application/x-protobuf"])!
                return (resp, Data())
            }
            if path.hasSuffix("/ListInstances") {
                counter.incListInstances()
                let listJson = "[[[\"\(hostAId)\",[\"alpha-mac\",\"2.40.0\",true],1,[1740000000,0]],[\"\(hostBId)\",[\"beta-mac\",\"2.40.0\",true],1,[1740000000,0]]],5]"
                let resp = HTTPURLResponse(url: url, statusCode: 200, httpVersion: nil, headerFields: ["Content-Type": "application/json+protobuf"])!
                return (resp, Data(listJson.utf8))
            }
            if path.hasSuffix("/ForwardProxyCommand") || path.hasSuffix("/ProxyCommand") {
                let isHostB = bodyText.contains(hostBId)
                if bodyText.contains("/ListProjects") {
                    counter.incListProjects()
                    return jspbResp(url, #"{"projectIds":[]}"#)
                }
                if bodyText.contains("/ReadProject") {
                    counter.incReadProject()
                    return jspbResp(url, #"{"project":{"id":"proj-beta-1","name":"sample-svc"}}"#)
                }
                if bodyText.contains("/GetSidecars") && isHostB {
                    if counter.incHostB() == 1 {
                        let resp = HTTPURLResponse(url: url, statusCode: 500, httpVersion: nil, headerFields: ["Content-Type": "text/plain"])!
                        return (resp, Data("Transient peer error".utf8))
                    }
                    return jspbResp(url, #"{"sidecars":[{"sidecarId":"morning-brief-01","status":"SIDECAR_STATUS_RUNNING","config":{"builtin":"schedule","displayName":"Morning Brief","args":["0 9 * * *","agentapi","new-conversation","--","Summarize commits"]},"userConfig":{"enabled":true,"projectId":"proj-beta-1"}},{"sidecarId":"evening-review-02","status":"SIDECAR_STATUS_RUNNING","config":{"builtin":"schedule","displayName":"Evening Review","args":["0 21 * * *","agentapi","new-conversation","--","Review open bugs"]},"userConfig":{"enabled":true}},{"sidecarId":"paused-check-03","status":"SIDECAR_STATUS_STOPPED","config":{"builtin":"schedule","displayName":"Paused Check","args":["0 21 * * *","agentapi","new-conversation","--","Hydration check"]},"userConfig":{"enabled":false}},{"sidecarId":"plugin-daemon-99","status":"SIDECAR_STATUS_RUNNING","pluginPath":"/plugins/demo","config":{"command":"node","displayName":"Plugin Helper"}}]}"#)
                }
                if bodyText.contains("/GetSidecars") {
                    return jspbResp(url, #"{"sidecars":[{"sidecarId":"ping-a1b2c3","status":"SIDECAR_STATUS_RUNNING","config":{"builtin":"schedule","displayName":"Ping","args":["0 19 * * *","agentapi","new-conversation","--","Say hi"],"agentPermissions":{"workspaceUris":["file:///Users/dev/.gemini/config/sidecars/ping-a1b2c3"]}},"userConfig":{"enabled":true}}]}"#)
                }
                if bodyText.contains("/ListTriggers") {
                    counter.recordTrigger("ListTriggers")
                    return jspbResp(url, #"{"triggers":[{"triggerId":"trig-cloud-01","state":"TRIGGER_STATE_ACTIVE","displayName":"Cloud Daily Digest","prompt":"Summarize cloud alerts","optionId":"cron","fields":{"expression":{"values":["0 8 * * *"]},"time_zone":{"values":["UTC"]}}}]}"#)
                }
                if bodyText.contains("/UpdateTrigger") {
                    counter.recordTrigger("UpdateTrigger")
                    return jspbResp(url, "{}")
                }
                if bodyText.contains("/RunTrigger") {
                    counter.recordTrigger("RunTrigger")
                    return jspbResp(url, "{}")
                }
                if bodyText.contains("/DeleteTrigger") {
                    counter.recordTrigger("DeleteTrigger")
                    return jspbResp(url, "{}")
                }
                return jspbResp(url, "{}")
            }
            let resp = HTTPURLResponse(url: url, statusCode: 200, httpVersion: nil, headerFields: ["Content-Type": "application/json"])!
            return (resp, Data("{}".utf8))
        }

        let relayHost = RemoteHostInstance(
            instanceId: hostAId,
            hostname: "alpha-mac",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/\(hostAId)")!,
            isOnline: true
        )
        let client = AntigravityRPCClient(
            host: relayHost,
            sessionCookie: "SAPISID=test_sapisid; SID=test_sid",
            relayApiKey: "AI" + "zaSyVALIDKEY0000000000000000000000000",
            urlSession: session
        )
        await client.seedRelayState(
            resolvedInstanceUuid: hostAId,
            authUser: "0",
            relayApiKey: "AI" + "zaSyVALIDKEY0000000000000000000000000",
            relayInstances: []
        )

        let allItems = try await client.listAutomations(includeAllOnlineLocalHosts: true)
        let snap1 = counter.snapshot()
        XCTAssertEqual(snap1.0, 1, "Empty relay roster must trigger ListInstances discovery")
        XCTAssertEqual(snap1.1, 0, "listAutomations must not block GetSidecars on full ListProjects")
        XCTAssertEqual(snap1.2, 1, "Only referenced uncached projectId must be resolved via ReadProject")
        XCTAssertEqual(snap1.3, 2, "Peer host transient error must retry once")
        XCTAssertEqual(allItems.count, 5, "Expected 1 hostA + 3 hostB + 1 desktop-fallback cloud trigger")

        let pingItem = try XCTUnwrap(allItems.first(where: { $0.id == "ping-a1b2c3" }))
        XCTAssertEqual(pingItem.projectSlug, "This Computer")
        XCTAssertFalse(pingItem.scheduleSummary.contains("ping-a1b2c3"))

        let briefItem = try XCTUnwrap(allItems.first(where: { $0.id == "morning-brief-01" }))
        XCTAssertEqual(briefItem.projectSlug, "sample-svc")

        let cloudItem = try XCTUnwrap(allItems.first(where: { $0.id == "trig-cloud-01" }))
        XCTAssertEqual(cloudItem.originInstanceUuid, DirectOnePlatformCodec.cloudTriggerOriginUuid)

        // Explicit targetInstanceUuid queries hostB directly even when activeHost is hostA
        let hostBOnly = try await client.listAutomations(includeAllOnlineLocalHosts: false, targetInstanceUuid: hostBId)
        XCTAssertTrue(hostBOnly.contains(where: { $0.id == "morning-brief-01" }))
        XCTAssertFalse(hostBOnly.contains(where: { $0.id == "ping-a1b2c3" }))

        // Cloud trigger mutations fall back to Desktop LanguageServerService/*Trigger instead of ManageSidecar
        try await client.setAutomationPaused(
            automationId: "trig-cloud-01",
            isPaused: true,
            instanceUuidOverride: DirectOnePlatformCodec.cloudTriggerOriginUuid
        )
        try await client.triggerAutomationNow(
            automationId: "trig-cloud-01",
            instanceUuidOverride: DirectOnePlatformCodec.cloudTriggerOriginUuid
        )
        try await client.deleteAutomation(
            automationId: "trig-cloud-01",
            instanceUuidOverride: DirectOnePlatformCodec.cloudTriggerOriginUuid
        )
        let snap2 = counter.snapshot()
        XCTAssertTrue(snap2.4.contains("ListTriggers"))
        XCTAssertTrue(snap2.4.contains("UpdateTrigger"))
        XCTAssertTrue(snap2.4.contains("RunTrigger"))
        XCTAssertTrue(snap2.4.contains("DeleteTrigger"))
    }

    func testDesktopListTriggersFallbackAndSidecarSlugSanitization() async throws {
        final class Recorder: @unchecked Sendable {
            private let lock = NSLock()
            private var methods: [String] = []
            func add(_ m: String) { lock.lock(); methods.append(m); lock.unlock() }
            func snapshot() -> [String] { lock.lock(); defer { lock.unlock() }; return methods }
            func clear() { lock.lock(); methods.removeAll(); lock.unlock() }
        }
        let recorder = Recorder()
        let listTriggersJSON = """
        {
          "triggers": [
            {
              "triggerId": "trig-remote-1",
              "state": "TRIGGER_STATE_ACTIVE",
              "displayName": "Morning Summary",
              "prompt": "Summarize yesterday's changes",
              "optionId": "cron",
              "fields": {
                "expression": { "values": ["0 9 * * *"] },
                "time_zone": { "values": ["UTC"] }
              },
              "summary": "Daily at 9:00 AM",
              "recentRuns": [
                {
                  "runId": "run-101",
                  "status": "TRIGGER_RUN_STATUS_DELIVERED",
                  "startTime": "2026-12-15T09:00:00Z",
                  "finishTime": "2026-12-15T09:01:00Z",
                  "conversationId": "conv-run-101"
                }
              ]
            },
            {
              "triggerId": "trig-remote-paused",
              "state": "TRIGGER_STATE_PAUSED",
              "displayName": "Evening Reminder",
              "prompt": "Send reminder",
              "optionId": "cron",
              "fields": { "expression": { "values": ["0 21 * * *"] } }
            }
          ]
        }
        """
        let getSidecarsJSON = """
        {
          "sidecars": [
            {
              "sidecarId": "demo-a7ade3",
              "status": "SIDECAR_STATUS_RUNNING",
              "config": {
                "builtin": "schedule",
                "displayName": "Local Check",
                "args": ["CRON_TZ=UTC 0 19 * * *", "agentapi", "new-conversation", "--", "say hello"],
                "agentPermissions": {
                  "workspaceUris": ["file:///Users/dev/.gemini/config/sidecars/demo-a7ade3"]
                }
              },
              "userConfig": { "enabled": true }
            }
          ]
        }
        """

        let session = makeMockSession { req in
            let method = (req.url?.path as NSString?)?.lastPathComponent ?? ""
            recorder.add(method)
            let payload: String
            switch method {
            case "ListTriggers": payload = listTriggersJSON
            case "GetSidecars": payload = getSidecarsJSON
            case "GetSidecarEvents": payload = "{\"events\":[]}"
            case "ListProjects": payload = "{\"projects\":[]}"
            case "ListTriggerOptions":
                payload = "{\"options\":[],\"oauthConsentRequired\":true,\"oauthAuthorizeUri\":\"https://accounts.google.com/o/oauth2/v2/auth?state=lan\"}"
            default: payload = "{}"
            }
            return (
                HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: nil, headerFields: ["Content-Type": "application/json"])!,
                Data(payload.utf8)
            )
        }

        let lanHost = RemoteHostInstance(
            instanceId: "lan-01",
            hostname: "demo-mac",
            channel: .directHost,
            endpointURL: URL(string: "http://127.0.0.1:42424")!,
            isOnline: true
        )
        let client = AntigravityRPCClient(
            host: lanHost,
            csrfToken: "demo-csrf",
            urlSession: session
        )

        let items = try await client.listAutomations()
        XCTAssertEqual(items.count, 3, "Must merge Desktop ListTriggers (2) with local GetSidecars (1)")
        let remote1 = try XCTUnwrap(items.first(where: { $0.id == "trig-remote-1" }))
        XCTAssertEqual(remote1.section, .scheduled)
        XCTAssertEqual(remote1.recentRuns.count, 1)
        XCTAssertEqual(remote1.recentRuns.first?.cascadeId, "conv-run-101")
        let remotePaused = try XCTUnwrap(items.first(where: { $0.id == "trig-remote-paused" }))
        XCTAssertEqual(remotePaused.section, .paused)

        // Local sidecar must not leak its own sidecarId (`demo-a7ade3`) as projectSlug
        let localItem = try XCTUnwrap(items.first(where: { $0.id == "demo-a7ade3" }))
        XCTAssertEqual(localItem.projectSlug, "This Computer")
        XCTAssertFalse(localItem.scheduleSummary.contains("demo-a7ade3"))

        // OAuth state with oauthConsentRequired=true and authorize URI must trigger banner even if options is empty
        let opts = try await client.listCloudTriggerOptions()
        XCTAssertTrue(opts.isGlobalOAuthConsentRequired)
        XCTAssertTrue(opts.needsOAuthConsent(for: items))

        // Cloud Trigger mutations over LAN must use Desktop UpdateTrigger / RunTrigger / DeleteTrigger (never ManageSidecar)
        recorder.clear()
        try await client.setAutomationPaused(
            automationId: "trig-remote-1",
            isPaused: true,
            instanceUuidOverride: DirectOnePlatformCodec.cloudTriggerOriginUuid
        )
        try await client.triggerAutomationNow(
            automationId: "trig-remote-1",
            instanceUuidOverride: DirectOnePlatformCodec.cloudTriggerOriginUuid
        )
        try await client.deleteAutomation(
            automationId: "trig-remote-paused",
            instanceUuidOverride: DirectOnePlatformCodec.cloudTriggerOriginUuid
        )
        let mutatedMethods = recorder.snapshot()
        XCTAssertTrue(mutatedMethods.contains("UpdateTrigger"))
        XCTAssertTrue(mutatedMethods.contains("RunTrigger"))
        XCTAssertTrue(mutatedMethods.contains("DeleteTrigger"))
        XCTAssertFalse(mutatedMethods.contains("ManageSidecar"))
    }

    @MainActor
    func testRefreshAutomationsIgnoresCancellationAndPullRefreshSurvivesGestureCancellation() async throws {
        final class MockCancelAutomationsEngine: AntigravityKmpEnginePort, @unchecked Sendable {
            private let lock = NSLock()
            let engineName: String = "MockCancelAutomationsEngine"
            var supportsNativeAutomations: Bool { true }
            var hasActiveBackendClient: Bool { true }
            var errorToThrow: Error?
            var itemsToReturn: [AutomationItem] = []
            var listCalls: Int = 0
            var poolResetCalls: Int = 0
            var explicitReconnectCalls: Int = 0
            var startedContinuation: CheckedContinuation<Void, Never>?
            var releaseContinuation: CheckedContinuation<Void, Never>?
            var shouldSuspendBeforeReturning: Bool = false

            func connectDirectLan(endpointURLString: String, csrfToken: String, certSHA256: String?, hostName: String, isRestoringSavedSession: Bool) async throws -> BackendHandshakeResult {
                throw AntigravityRPCError.invalidEndpoint
            }
            func connectCloudRelay(relayURLString: String, sessionCookie: String, authUser: String?, resolvedInstanceUuid: String?, relayApiKey: String?, hostName: String, isRestoringSavedSession: Bool, strictTargetMatch: Bool) async throws -> BackendHandshakeResult {
                throw AntigravityRPCError.invalidEndpoint
            }
            func probeHostReachability(allowCrossHostFallback: Bool) async throws -> HostReachabilityProbeResult {
                throw AntigravityRPCError.invalidEndpoint
            }
            func refreshWorkspacesAndSummaries(hostScope: AgentsHostFilterScope, skipRelayListRefresh: Bool) async throws -> KmpFederatedSyncResult {
                KmpFederatedSyncResult(workspaces: [], summaries: [])
            }
            func syncSteps(cascadeId: String, knownStepCount: Int, isCloud: Bool, instanceUuidOverride: String?) async throws -> [CascadeStep] { [] }
            func startConversation(workspaceUri: String, initialPrompt: String, modelId: String, cloudProjectId: String?, isCloud: Bool, instanceUuidOverride: String?) async throws -> String { "" }
            func sendMessage(cascadeId: String, message: String, workspaceUri: String, attachments: [ComposerAttachmentChip], modelId: String, effort: ThinkingEffortLevel, mode: CascadeExecutionMode, agentPersona: String, isCloud: Bool, cloudProjectId: String?, permissionPreset: AgentPermissionPreset?, instanceUuidOverride: String?, isOptimisticDraft: Bool) async throws -> KmpSendMessageResult {
                KmpSendMessageResult(resolvedCascadeId: cascadeId, dispatchedLive: true, queuedInOutbox: false)
            }
            func resolveWaitingInteraction(step: CascadeStep, decision: InteractionDecision, workspaceUri: String?, instanceUuidOverride: String?) async throws -> CascadeUserInteractionPayload {
                throw AntigravityRPCError.interactionRejected
            }
            func cancelActiveTurn(cascadeId: String, instanceUuidOverride: String?) async throws {}
            func replayPendingOutbox(modelId: String, effort: ThinkingEffortLevel, mode: CascadeExecutionMode) async -> Int { 0 }
            func switchToRelayInstance(_ instance: RelayInstanceInfo) async {}
            func summaryUpdatesStream() -> AsyncStream<[CascadeSummary]> { AsyncStream { $0.finish() } }
            func onBackground() {}
            func onForeground() async {}
            func disconnectAndClearCredentials() async {}

            func setState(error: Error? = nil, items: [AutomationItem] = [], suspendBeforeReturn: Bool = false) {
                lock.withLock {
                    errorToThrow = error
                    itemsToReturn = items
                    shouldSuspendBeforeReturning = suspendBeforeReturn
                }
            }

            func waitUntilListStarted() async {
                let alreadyStarted = lock.withLock { listCalls > 0 }
                if alreadyStarted { return }
                await withCheckedContinuation { cont in
                    lock.withLock {
                        if listCalls > 0 {
                            cont.resume()
                        } else {
                            startedContinuation = cont
                        }
                    }
                }
            }

            func releaseSuspendedList() {
                let cont: CheckedContinuation<Void, Never>? = lock.withLock {
                    shouldSuspendBeforeReturning = false
                    let c = releaseContinuation
                    releaseContinuation = nil
                    return c
                }
                cont?.resume()
            }

            func snapshotCounts() -> (listCalls: Int, poolResetCalls: Int, explicitReconnectCalls: Int) {
                lock.withLock { (listCalls, poolResetCalls, explicitReconnectCalls) }
            }

            func notifyExplicitUserReconnect(hostId: String?) {
                lock.withLock { explicitReconnectCalls += 1 }
            }

            func resetTransportConnectionPool(reason: String, force: Bool) async {
                lock.withLock { poolResetCalls += 1 }
            }

            func listAutomations(
                includeAllOnlineLocalHosts: Bool,
                targetInstanceUuid: String?
            ) async throws -> [AutomationItem]? {
                let (err, items, shouldSuspend, startedCont): (Error?, [AutomationItem], Bool, CheckedContinuation<Void, Never>?) = lock.withLock {
                    listCalls += 1
                    let c = startedContinuation
                    startedContinuation = nil
                    return (errorToThrow, itemsToReturn, shouldSuspendBeforeReturning, c)
                }
                startedCont?.resume()
                if shouldSuspend {
                    await withCheckedContinuation { cont in
                        lock.withLock {
                            if shouldSuspendBeforeReturning {
                                releaseContinuation = cont
                            } else {
                                cont.resume()
                            }
                        }
                    }
                }
                if let err {
                    throw err
                }
                return items
            }
        }

        let directory = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        defer { try? FileManager.default.removeItem(at: directory) }
        let host = RemoteHostInstance(
            instanceId: "demo-host-1",
            hostname: "Demo Mac",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/demo-host-1")!,
            isOnline: true
        )
        let cached = AutomationItem(
            id: "auto-hi",
            title: "Hi",
            projectSlug: "This Computer",
            scheduleSummary: "This Computer · Daily 19:00 · Flash",
            section: .scheduled,
            nextRunText: "Today, 19:00",
            lastRunText: "Succeeded"
        )
        let store = AntigravitySessionStore(
            hosts: [host],
            activeHost: host,
            automations: [cached],
            projectionStore: LocalProjectionStore(storageDirectory: directory)
        )
        let mockEngine = MockCancelAutomationsEngine()
        store.kmpEngine = mockEngine
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.isDeviceNetworkReachable = true
        store.selectedTab = .automations

        // 1. Swift.CancellationError must NEVER be surfaced as automationsErrorText or wipe cached items.
        mockEngine.setState(error: CancellationError())
        await store.refreshAutomations(silent: false)
        XCTAssertNil(store.automationsErrorText)
        XCTAssertFalse(store.isLoadingAutomations)
        XCTAssertEqual(store.automations.map(\.id), ["auto-hi"])

        // 2. URLError(.cancelled) must also be silently ignored.
        mockEngine.setState(error: URLError(.cancelled))
        await store.refreshAutomations(silent: false)
        XCTAssertNil(store.automationsErrorText)
        XCTAssertFalse(store.isLoadingAutomations)
        XCTAssertEqual(store.automations.map(\.id), ["auto-hi"])

        // 3. Real HTTP errors still populate automationsErrorText, and a subsequent explicit refresh clears it on start/success.
        mockEngine.setState(error: AntigravityRPCError.httpError(statusCode: 500, body: "Backend error"))
        await store.refreshAutomations(silent: false)
        XCTAssertNotNil(store.automationsErrorText)
        XCTAssertEqual(store.automationsErrorText, "Backend error", "What the computer said, without the code")

        // 4. Pull-to-refresh while already connected & online must NOT trigger reconnectNow/pool reset,
        //    and cancelling the outer SwiftUI `.refreshable` task must let the fetch complete cleanly.
        let refreshedItem = AutomationItem(
            id: "auto-hi-refreshed",
            title: "Hi Refreshed",
            projectSlug: "This Computer",
            scheduleSummary: "This Computer · Daily 19:00 · Flash",
            section: .scheduled,
            nextRunText: "Today, 19:00",
            lastRunText: "Succeeded"
        )
        mockEngine.listCalls = 0
        mockEngine.setState(error: nil, items: [refreshedItem], suspendBeforeReturn: true)

        let outerRefreshableTask = Task { @MainActor in
            await store.refreshAutomationsFromPull()
        }
        await mockEngine.waitUntilListStarted()
        // Stale non-auth error banner is cleared as soon as explicit pull-to-refresh starts.
        XCTAssertNil(store.automationsErrorText)
        // Simulate SwiftUI cancelling the `.refreshable` gesture task mid-flight.
        outerRefreshableTask.cancel()
        mockEngine.releaseSuspendedList()
        await outerRefreshableTask.value

        let counts = mockEngine.snapshotCounts()
        XCTAssertEqual(counts.listCalls, 1, "Online pull-to-refresh must fetch automations exactly once")
        XCTAssertEqual(counts.poolResetCalls, 0, "Online pull-to-refresh must not reset transport connection pool")
        XCTAssertEqual(counts.explicitReconnectCalls, 0, "Online pull-to-refresh must not trigger reconnectNow")
        XCTAssertNil(store.automationsErrorText)
        XCTAssertFalse(store.isLoadingAutomations)
        XCTAssertEqual(store.automations.map(\.id), ["auto-hi-refreshed"])

        // 5. While the computer is offline the pull ends at once, and the phone goes on looking for it.
        store.isLiveBackendConnected = false
        store.activeHost.isOnline = false
        store.hosts = store.hosts.map { var offline = $0; offline.isOnline = false; return offline }
        XCTAssertEqual(store.displaySyncState(for: store.selectedHostScope), .unavailable)
        mockEngine.setState(error: AntigravityRPCError.httpError(statusCode: 503, body: "offline"))
        await store.refreshAutomationsFromPull()
        XCTAssertEqual(mockEngine.snapshotCounts().explicitReconnectCalls, 0, "The pull must not wait for the computer")
        // The ring is gone, so the next pull comes at once. It joins the search that is still running.
        await store.refreshAutomationsFromPull()
        await store.refreshFromHomePull()
        XCTAssertFalse(store.isLoadingAutomations, "No loading row after the ring has gone")
        await store.pulledReconnect?.value
        await store.automationsAfterReconnect?.value
        XCTAssertEqual(mockEngine.snapshotCounts().explicitReconnectCalls, 1)
        XCTAssertNil(store.pulledReconnect)
        XCTAssertFalse(store.isLoadingAutomations)
        XCTAssertNil(store.automationsErrorText, "The computer's capsule says that it is offline")
        XCTAssertNil(store.currentActionFeedback)
        XCTAssertEqual(store.automations.map(\.id), ["auto-hi-refreshed"])
    }

    // MARK: - 9. Automation Create & Run Now Latency Regression (Zero ListProjects Scan, P0 Priority, Targeted Single-Sidecar Poll)

    @MainActor
    func testCreateAndRunAutomationFastPathSkipsProjectScanAndUsesTargetedSidecarPoll() async throws {
        // 1. Automation mutations must be P0 priority + explicit writes so they never queue behind read permits.
        for method in ["ManageSidecar", "CreateTrigger", "UpdateTrigger", "RunTrigger", "DeleteTrigger"] {
            XCTAssertTrue(
                AntigravityRPCClient.isP0PriorityRelayMethod(method),
                "\(method) must bypass Cloud Relay read-permit queueing as P0"
            )
            XCTAssertTrue(
                ReadRequestPolicy.isMutatingWriteMethod(method),
                "\(method) must be classified as mutating write"
            )
        }

        final class CallCounter: @unchecked Sendable {
            private let lock = NSLock()
            var listProjectsCalls = 0
            var readProjectCalls = 0
            var createCalls = 0
            var enableCalls = 0
            var runNowCalls = 0
            var getSidecarsCalls = 0
            var getSidecarEventsCalls = 0
            var listTriggersCalls = 0
            var blockGetSidecars = false
            var sidecarEventsReturnRun = false
            private var getSidecarsGate: CheckedContinuation<Void, Never>?

            func inc(_ keyPath: ReferenceWritableKeyPath<CallCounter, Int>) -> Int {
                lock.lock()
                self[keyPath: keyPath] += 1
                let v = self[keyPath: keyPath]
                lock.unlock()
                return v
            }

            func setSidecarEventsReturnRun(_ value: Bool) {
                lock.lock(); sidecarEventsReturnRun = value; lock.unlock()
            }

            func shouldReturnRun() -> Bool {
                lock.lock(); defer { lock.unlock() }; return sidecarEventsReturnRun
            }

            func snapshot() -> (listProjects: Int, readProject: Int, create: Int, enable: Int, runNow: Int, getSidecars: Int, getSidecarEvents: Int, listTriggers: Int) {
                lock.lock()
                defer { lock.unlock() }
                return (listProjectsCalls, readProjectCalls, createCalls, enableCalls, runNowCalls, getSidecarsCalls, getSidecarEventsCalls, listTriggersCalls)
            }
        }

        let counter = CallCounter()
        let hostId = "11111111-2222-3333-4444-555555555555"

        let jspbResp: @Sendable (URL, String) -> (HTTPURLResponse, Data) = { url, jsonStr in
            let b64 = Data(jsonStr.utf8).base64EncodedString()
            let jspb = "[\"\(b64)\",[[\"content-type\",\"application/json\"]]]"
            let resp = HTTPURLResponse(url: url, statusCode: 200, httpVersion: nil, headerFields: ["Content-Type": "application/json+protobuf"])!
            return (resp, Data(jspb.utf8))
        }

        Auto403MockURLProtocol.storage.setHandler { req in
            let url = req.url!
            let path = url.path
            let bodyData: Data = {
                if let b = req.httpBody { return b }
                guard let stream = req.httpBodyStream else { return Data() }
                stream.open()
                defer { stream.close() }
                var out = Data()
                var buf = [UInt8](repeating: 0, count: 4096)
                while stream.hasBytesAvailable {
                    let n = stream.read(&buf, maxLength: buf.count)
                    if n <= 0 { break }
                    out.append(buf, count: n)
                }
                return out
            }()
            let bodyText = String(decoding: bodyData, as: UTF8.self)
            if url.host == "aicode.clients6.google.com" {
                return (HTTPURLResponse(url: url, statusCode: 200, httpVersion: nil, headerFields: ["Content-Type": "application/x-protobuf"])!, Data())
            }
            if path.hasSuffix("/ForwardProxyCommand") || path.hasSuffix("/ProxyCommand") {
                if bodyText.contains("/ListProjects") {
                    _ = counter.inc(\.listProjectsCalls)
                    return jspbResp(url, #"{"projectIds":["p1","p2","p3"]}"#)
                }
                if bodyText.contains("/ReadProject") {
                    _ = counter.inc(\.readProjectCalls)
                    return jspbResp(url, #"{"project":{"id":"p1","name":"demo"}}"#)
                }
                if bodyText.contains("/ManageSidecar") {
                    let innerJson: String = {
                        guard let arr = (try? JSONSerialization.jsonObject(with: bodyData)) as? [Any],
                              arr.count >= 3,
                              let b64 = arr[2] as? String,
                              let decoded = Data(base64Encoded: b64) else {
                            return bodyText
                        }
                        return String(decoding: decoded, as: UTF8.self)
                    }()
                    if innerJson.contains("SIDECAR_ACTION_CREATE") {
                        _ = counter.inc(\.createCalls)
                        return jspbResp(url, #"{"sidecarId":"water-reminder-1","status":"SIDECAR_STATUS_RUNNING","userConfig":{"enabled":true}}"#)
                    }
                    if innerJson.contains("SIDECAR_ACTION_ENABLE") {
                        _ = counter.inc(\.enableCalls)
                        return jspbResp(url, "{}")
                    }
                    if innerJson.contains("SIDECAR_ACTION_RUN_NOW") {
                        _ = counter.inc(\.runNowCalls)
                        counter.setSidecarEventsReturnRun(true)
                        return jspbResp(url, "{}")
                    }
                    return jspbResp(url, "{}")
                }
                if bodyText.contains("/GetSidecarEvents") {
                    _ = counter.inc(\.getSidecarEventsCalls)
                    if counter.shouldReturnRun() {
                        return jspbResp(url, #"{"events":[{"timestampMs":"1797838226000","payload":{"newConversation":{"conversationId":"cas-water-run-1","prompt":"Drink water"}}}]}"#)
                    }
                    return jspbResp(url, #"{"events":[]}"#)
                }
                if bodyText.contains("/GetSidecars") {
                    _ = counter.inc(\.getSidecarsCalls)
                    return jspbResp(url, #"{"sidecars":[{"sidecarId":"water-reminder-1","status":"SIDECAR_STATUS_RUNNING","config":{"builtin":"schedule","displayName":"Drink Water","args":["CRON_TZ=UTC 0 9 * * *","agentapi","new-conversation","--","Drink water"]},"userConfig":{"enabled":true}}]}"#)
                }
                if bodyText.contains("/ListTriggers") {
                    _ = counter.inc(\.listTriggersCalls)
                    return jspbResp(url, #"{"triggers":[]}"#)
                }
            }
            return jspbResp(url, "{}")
        }
        defer { Auto403MockURLProtocol.storage.setHandler(nil) }

        let cfg = URLSessionConfiguration.ephemeral
        cfg.protocolClasses = [Auto403MockURLProtocol.self]
        let session = URLSession(configuration: cfg)
        let host = RemoteHostInstance(
            instanceId: hostId,
            hostname: "dev-mac",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/\(hostId)")!,
            isOnline: true
        )
        let client = AntigravityRPCClient(
            host: host,
            sessionCookie: "SAPISID=test_sapisid; SID=test_sid",
            resolvedInstanceUuid: hostId,
            relayApiKey: "AI" + "zaSyVALIDKEY0000000000000000000000000",
            urlSession: session
        )
        await client.seedRelayState(
            resolvedInstanceUuid: hostId,
            authUser: "0",
            relayApiKey: "AI" + "zaSyVALIDKEY0000000000000000000000000",
            relayInstances: [RelayInstanceInfo(uuid: hostId, name: "dev-mac", status: .connected)]
        )

        let store = AntigravitySessionStore(activeHost: host, createInitialRPCClient: false)
        store.isVerificationMode = false
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.rpcClient = client
        store.automationRunNowPollDelaysSeconds = [0.01, 0.01]

        // 2. Creating a "This Computer" automation must NOT call ListProjects/ReadProject,
        //    must skip redundant ENABLE when CREATE returns RUNNING/enabled, and must return immediately.
        let ok = await store.createAutomation(
            displayName: "Drink Water",
            prompt: "Drink water",
            cronExpression: "CRON_TZ=UTC 0 9 * * *",
            projectSlug: "This Computer",
            enableImmediately: true
        )
        XCTAssertTrue(ok)
        XCTAssertEqual(store.automations.first?.id, "water-reminder-1")

        let afterCreate = counter.snapshot()
        XCTAssertEqual(afterCreate.listProjects, 0, "This Computer automation create must never scan ListProjects")
        XCTAssertEqual(afterCreate.readProject, 0, "This Computer automation create must never scan ReadProject")
        XCTAssertEqual(afterCreate.create, 1, "ManageSidecar CREATE must execute once")
        XCTAssertEqual(afterCreate.enable, 0, "Must skip redundant ManageSidecar ENABLE when CREATE confirms enabled")

        // Let the background post-create silent refresh finish before measuring Run Now RPC counts.
        for _ in 0..<400 where store.lastAutomationsSyncAt == nil {
            try? await Task.sleep(nanoseconds: 25_000_000)
        }
        XCTAssertNotNil(store.lastAutomationsSyncAt, "The post-create silent refresh must finish")
        let beforeRun = counter.snapshot()

        // 3. Run Now must fire ManageSidecar(RUN_NOW) and detect the new run via single-sidecar GetSidecarEvents
        //    without running a full GetSidecars or ListTriggers sweep.
        store.triggerAutomationNow("water-reminder-1")
        for _ in 0..<400 {
            if store.automations.first(where: { $0.id == "water-reminder-1" })?.lastRunCascadeId == "cas-water-run-1" {
                break
            }
            try? await Task.sleep(nanoseconds: 25_000_000)
        }

        let updated = try XCTUnwrap(store.automations.first(where: { $0.id == "water-reminder-1" }))
        XCTAssertEqual(updated.lastRunCascadeId, "cas-water-run-1")
        XCTAssertFalse(updated.isRunningNow, "Completed run event must clear Starting spinner immediately")
        XCTAssertEqual(updated.recentRuns.first?.status, .succeeded)

        let afterRun = counter.snapshot()
        XCTAssertEqual(afterRun.runNow - beforeRun.runNow, 1)
        XCTAssertEqual(afterRun.getSidecarEvents - beforeRun.getSidecarEvents, 1, "Must detect new run on first targeted GetSidecarEvents poll")
        XCTAssertEqual(afterRun.getSidecars - beforeRun.getSidecars, 0, "Targeted Run Now poll must not trigger full GetSidecars refresh")
        XCTAssertEqual(afterRun.listTriggers - beforeRun.listTriggers, 0, "Targeted Run Now poll must not trigger full ListTriggers refresh")
    }

    func testExplicitRetryBypassesDirectCloudMissingCacheWhilePreloadHonorsIt() async throws {
        final class Counter: @unchecked Sendable {
            private let lock = NSLock()
            var getConvCalls = 0
            func inc() -> Int { lock.lock(); defer { lock.unlock() }; getConvCalls += 1; return getConvCalls }
            func get() -> Int { lock.lock(); defer { lock.unlock() }; return getConvCalls }
        }
        let counter = Counter()
        let bareCloudUuid = "11111111-2222-3333-4444-555555555555"
        let pb404Status = Data([0x08, 0x05, 0x12, 0x09]) + Data("not found".utf8)

        Auto403MockURLProtocol.storage.setHandler { req in
            let url = req.url!
            if url.host == "aicode.clients6.google.com", url.path.hasSuffix("/GetConversation") {
                _ = counter.inc()
                return (
                    HTTPURLResponse(url: url, statusCode: 404, httpVersion: nil, headerFields: ["Content-Type": "application/x-protobuf"])!,
                    pb404Status
                )
            }
            return (HTTPURLResponse(url: url, statusCode: 200, httpVersion: nil, headerFields: nil)!, Data())
        }
        defer { Auto403MockURLProtocol.storage.setHandler(nil) }

        let config = URLSessionConfiguration.ephemeral
        config.protocolClasses = [Auto403MockURLProtocol.self]
        let session = URLSession(configuration: config)
        let host = RemoteHostInstance(
            instanceId: "mac-dev-01",
            hostname: "dev-mac",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/mac-dev-01")!,
            isOnline: true
        )
        let client = AntigravityRPCClient(
            host: host,
            sessionCookie: "SAPISID=test_sapisid; SID=test_sid",
            relayApiKey: "AI" + "zaSyVALIDKEY0000000000000000000000000",
            urlSession: session
        )
        await client.setDirectCloudRetryBaseDelayMs(0)

        // 1. Initial fetch gets 404 and records bareCloudUuid in directCloudMissingCascadeIds
        do {
            _ = try await client.fetchAllTrajectorySteps(cascadeId: bareCloudUuid, isCloud: true)
            XCTFail("Expected 404 error")
        } catch let AntigravityRPCError.httpError(code, _) {
            XCTAssertEqual(code, 404)
        }
        let callsAfterFirst = counter.get()
        XCTAssertGreaterThanOrEqual(callsAfterFirst, 1)

        // 2. Passive preload must stay short-circuited (0 extra GetConversation probes)
        do {
            _ = try await client.fetchAllTrajectorySteps(
                cascadeId: bareCloudUuid,
                isCloud: true,
                isBackgroundPreload: true
            )
            XCTFail("Expected 404 error")
        } catch let AntigravityRPCError.httpError(code, _) {
            XCTAssertEqual(code, 404)
        }
        XCTAssertEqual(counter.get(), callsAfterFirst, "Background preload must honor directCloudMissingCascadeIds")

        // 3. Explicit Retry (`bypassDirectCloudMissingCache: true`) must clear missing cache and re-probe
        do {
            _ = try await client.fetchAllTrajectorySteps(
                cascadeId: bareCloudUuid,
                isCloud: true,
                bypassDirectCloudMissingCache: true
            )
            XCTFail("Expected 404 error")
        } catch let AntigravityRPCError.httpError(code, _) {
            XCTAssertEqual(code, 404)
        }
        XCTAssertGreaterThan(
            counter.get(),
            callsAfterFirst,
            "Explicit Retry must clear directCloudMissingCascadeIds and probe GetConversation again"
        )
    }

    @MainActor
    func testLocalFileSummaryStaysLocalEvenWhenKnownCloudIdsContainsItOrSameNameCloudProjectExists() {
        let relayHost = RemoteHostInstance(
            instanceId: "mac-dev-01",
            hostname: "dev-mac",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/mac-dev-01")!,
            isOnline: true
        )
        let store = AntigravitySessionStore(activeHost: relayHost, createInitialRPCClient: false)
        let cloudProj = ProjectWorkspace(
            id: "cloud:sample-repo",
            name: "SampleRepo",
            pathDisplay: "Antigravity Cloud",
            workspaceUri: "cloud://sample-repo",
            runtime: .cloud,
            hostName: "Antigravity Cloud",
            cloudProjectId: "projects/demo/locations/global/projects/sample-repo"
        )
        let localProj = ProjectWorkspace(
            id: "local:sample-repo",
            name: "SampleRepo",
            pathDisplay: "~/code/SampleRepo",
            workspaceUri: "file:///Users/dev/code/SampleRepo",
            runtime: .macBookPro,
            hostName: "dev-mac",
            originInstanceUuid: "mac-dev-01"
        )
        store.projects = [cloudProj, localProj]

        let localCid = "22222222-3333-4444-5555-666666666666"
        store.knownCloudCascadeIds.insert(localCid)
        let localSummary = CascadeSummary(
            cascadeId: localCid,
            title: "Network Troubleshooting",
            projectSlug: "SampleRepo",
            workspaceUri: "file:///Users/dev/code/SampleRepo",
            branchName: "main",
            status: .inProgress,
            stepCount: 4,
            isCloud: false,
            originInstanceUuid: "mac-dev-01",
            originHostName: "dev-mac"
        )

        XCTAssertFalse(
            store.isSummaryCloudRuntime(localSummary),
            "Concrete local file:// summary must never be hijacked by stale knownCloudCascadeIds or a same-name Cloud project"
        )
        XCTAssertFalse(
            store.makeSummaryCloudLookupIndex().isSummaryCloudRuntime(localSummary),
            "SummaryCloudLookupIndex must match isSummaryCloudRuntime for concrete local file:// summaries"
        )
    }
}

private final class Auto403MockURLProtocol: URLProtocol {
    final class Box: @unchecked Sendable {
        private let lock = NSLock()
        private var handler: (@Sendable (URLRequest) throws -> (HTTPURLResponse, Data))?
        func setHandler(_ h: (@Sendable (URLRequest) throws -> (HTTPURLResponse, Data))?) {
            lock.lock(); handler = h; lock.unlock()
        }
        func getHandler() -> (@Sendable (URLRequest) throws -> (HTTPURLResponse, Data))? {
            lock.lock(); defer { lock.unlock() }; return handler
        }
    }

    static let storage = Box()

    override class func canInit(with request: URLRequest) -> Bool { true }
    override class func canonicalRequest(for request: URLRequest) -> URLRequest { request }

    override func startLoading() {
        guard let handler = Self.storage.getHandler() else {
            client?.urlProtocol(self, didFailWithError: URLError(.badServerResponse))
            return
        }
        do {
            let (resp, data) = try handler(request)
            client?.urlProtocol(self, didReceive: resp, cacheStoragePolicy: .notAllowed)
            client?.urlProtocol(self, didLoad: data)
            client?.urlProtocolDidFinishLoading(self)
        } catch {
            client?.urlProtocol(self, didFailWithError: error)
        }
    }

    override func stopLoading() {}
}
