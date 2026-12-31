import Foundation
import Testing
@testable import AntigravityData

struct RunningStatusAntigravityParityTests {

    @Test
    func cascadeRunStatusNumericCodesMatchUpstreamV242() {
        #expect(CortexStepStatus.from(cascadeRunStatusCode: 0) == .unspecified)
        #expect(CortexStepStatus.from(cascadeRunStatusCode: 1) == .unspecified)
        #expect(CortexStepStatus.from(cascadeRunStatusCode: 2) == .inProgress)
        #expect(CortexStepStatus.from(cascadeRunStatusCode: 3) == .cancelled)
        #expect(CortexStepStatus.from(cascadeRunStatusCode: 4) == .inProgress)
    }

    @Test
    func jetboxDecoderCapturesBackgroundTaskActivityAndSuppressesUnread() throws {
        let jsonData = Data(
            """
            {
              "updates": {
                "cid-bg-1": {
                  "summary": "Watching PR checks",
                  "status": "CASCADE_RUN_STATUS_IDLE",
                  "stepCount": 184,
                  "lastModifiedTime": "2026-12-21T23:55:34Z",
                  "notFullyIdle": true,
                  "hasActivity": true,
                  "backgroundTaskCount": 1,
                  "annotations": {
                    "title": "Watching PR checks",
                    "lastUserViewTime": "2026-12-21T23:40:00Z"
                  },
                  "workspaces": [{"workspaceFolderAbsoluteUri": "file:///Users/dev/sample-svc"}]
                },
                "cid-killed": {
                  "summary": "Killed background run",
                  "status": "CASCADE_RUN_STATUS_IDLE",
                  "stepCount": 12,
                  "killed": true,
                  "notFullyIdle": true,
                  "backgroundTaskCount": 2,
                  "workspaces": [{"workspaceFolderAbsoluteUri": "file:///Users/dev/sample-svc"}]
                }
              }
            }
            """.utf8
        )
        let decoded = try JSONDecoder().decode(JSONValue.self, from: jsonData)
        let eventObj = try #require(decoded.objectValue)
        let result = AntigravityRPCClient.decodeJetboxSummariesEvent(eventObj)

        let bg = try #require(result.upserts.first(where: { $0.cascadeId == "cid-bg-1" }))
        #expect(bg.status == .unspecified)
        #expect(bg.notFullyIdle == true)
        #expect(bg.hasActivity == true)
        #expect(bg.backgroundTaskCount == 1)
        #expect(bg.hasAuthoritativeActivityState == true)
        #expect(bg.isBackgroundWorking == true)
        #expect(bg.isEffectivelyRunning == true)
        #expect(bg.effectiveRunningBackgroundTaskCount == 1)
        #expect(bg.isUnread == false)
        #expect(bg.statusSubtitle == "1 task running")

        let killed = try #require(result.upserts.first(where: { $0.cascadeId == "cid-killed" }))
        #expect(killed.notFullyIdle == false)
        #expect(killed.backgroundTaskCount == 0)
        #expect(killed.isBackgroundWorking == false)
        #expect(killed.isEffectivelyRunning == false)
    }

    @Test
    @MainActor
    func runningHomeSummariesAndClassifierIncludeBackgroundWorkingAndSubagents() {
        let store = AntigravitySessionStore.makeESDDVerificationStore()
        let mainRunning = CascadeSummary(
            cascadeId: "cid-main",
            title: "Main turn",
            workspaceUri: "file:///Users/dev/sample-svc",
            status: .inProgress,
            stepCount: 8,
            notFullyIdle: true
        )
        let bgRunning = CascadeSummary(
            cascadeId: "cid-bg",
            title: "Background task",
            workspaceUri: "file:///Users/dev/sample-svc",
            status: .unspecified,
            stepCount: 184,
            notFullyIdle: true,
            hasActivity: true,
            backgroundTaskCount: 1
        )
        let subagentRunning = CascadeSummary(
            cascadeId: "cid-sub",
            title: "Subagent parent",
            workspaceUri: "file:///Users/dev/sample-svc",
            status: .unspecified,
            stepCount: 30,
            hasRunningSubagents: true
        )
        let waitingWithBg = CascadeSummary(
            cascadeId: "cid-wait",
            title: "Needs approval",
            workspaceUri: "file:///Users/dev/sample-svc",
            status: .waiting,
            stepCount: 12,
            pendingInteractionTitle: "Allow command",
            notFullyIdle: true,
            backgroundTaskCount: 1
        )
        let settledIdle = CascadeSummary(
            cascadeId: "cid-idle",
            title: "Idle chat",
            workspaceUri: "file:///Users/dev/sample-svc",
            status: .unspecified,
            stepCount: 10
        )

        store.summaries = [mainRunning, bgRunning, subagentRunning, waitingWithBg, settledIdle]
        let running = store.runningHomeSummaries(for: .allHosts, applyHostScope: false)
        #expect(Set(running.map(\.cascadeId)) == Set(["cid-main", "cid-bg", "cid-sub"]))

        #expect(
            SidebarTaskStatusHelper.classifyConversation(
                status: bgRunning.status,
                isBackgroundWorking: bgRunning.isBackgroundWorking,
                hasRunningSubagents: bgRunning.hasRunningSubagents
            ) == .running
        )
        #expect(
            SidebarTaskStatusHelper.classifyConversation(
                status: waitingWithBg.status,
                pendingInteractionTitle: waitingWithBg.pendingInteractionTitle,
                isBackgroundWorking: waitingWithBg.isBackgroundWorking,
                hasRunningSubagents: waitingWithBg.hasRunningSubagents
            ) == .waiting
        )
    }

    @Test
    func summaryCodableRoundTripAndLegacyDecodeRemainBackwardCompatible() throws {
        let original = CascadeSummary(
            cascadeId: "cid-rt",
            title: "Round trip",
            workspaceUri: "file:///Users/dev/sample-svc",
            status: .unspecified,
            stepCount: 42,
            notFullyIdle: true,
            hasActivity: true,
            hasRunningSubagents: false,
            backgroundTaskCount: 3
        )
        let encoded = try JSONEncoder().encode(original)
        let decoded = try JSONDecoder().decode(CascadeSummary.self, from: encoded)
        #expect(decoded.notFullyIdle == true)
        #expect(decoded.hasActivity == true)
        #expect(decoded.hasRunningSubagents == false)
        #expect(decoded.backgroundTaskCount == 3)
        #expect(decoded.isBackgroundWorking == true)

        let legacyJson = Data(
            """
            {
              "cascadeId": "cid-legacy",
              "title": "Legacy cached summary",
              "workspaceUri": "file:///Users/dev/sample-svc",
              "status": 0
            }
            """.utf8
        )
        let legacyDecoded = try JSONDecoder().decode(CascadeSummary.self, from: legacyJson)
        #expect(legacyDecoded.notFullyIdle == false)
        #expect(legacyDecoded.hasActivity == false)
        #expect(legacyDecoded.hasRunningSubagents == false)
        #expect(legacyDecoded.backgroundTaskCount == 0)
        #expect(legacyDecoded.isEffectivelyRunning == false)
    }

    @Test
    @MainActor
    func scopedRefreshPreservesAuthoritativeBackgroundActivityAgainstRestSnapshot() async {
        let hostId = "demo-host-refresh"
        let host = RemoteHostInstance(
            instanceId: hostId,
            hostname: "Dev Mac",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://example.invalid/r/\(hostId)")!,
            isOnline: true
        )
        let store = AntigravitySessionStore(activeHost: host, createInitialRPCClient: false)
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.selectedHostScope = .localHost(id: hostId, name: "Dev Mac")

        let bgSummary = CascadeSummary(
            cascadeId: "cid-bg-keep",
            title: "Watching CI checks",
            workspaceUri: "file:///Users/dev/sample-svc",
            status: .unspecified,
            stepCount: 40,
            originInstanceUuid: hostId,
            originHostName: "Dev Mac",
            notFullyIdle: true,
            hasActivity: true,
            backgroundTaskCount: 2,
            hasAuthoritativeActivityState: true
        )
        store.summaries = [bgSummary]
        #expect(store.runningHomeSummaries(for: .localHost(id: hostId, name: "Dev Mac")).map(\.cascadeId) == ["cid-bg-keep"])

        // Non-Jetbox REST summary snapshot lacks authoritative activity fields; must NOT drop Home Running row.
        let restSnapshotSummary = CascadeSummary(
            cascadeId: "cid-bg-keep",
            title: "Watching CI checks",
            workspaceUri: "file:///Users/dev/sample-svc",
            status: .unspecified,
            stepCount: 40,
            originInstanceUuid: hostId,
            originHostName: "Dev Mac",
            hasAuthoritativeActivityState: false
        )
        let restResult = ScopedWorkspaceSyncResult(
            workspaces: [],
            summaries: [restSnapshotSummary],
            cloudProjects: [],
            cloudWarmingUp: false,
            relayInstances: [],
            refreshedLocalHostUuids: [hostId],
            refreshedLocalHostNames: ["Dev Mac"],
            refreshedCloud: false,
            targetReachable: true,
            latencyMs: 25,
            hasMoreCloudPages: false,
            authoritativeSummaryLocalHostUuids: [hostId],
            authoritativeSummaryLocalHostNames: ["Dev Mac"]
        )
        await store.applyScopedHostRefreshResult(restResult, for: .localHost(id: hostId, name: "Dev Mac"))

        let afterRest = store.runningHomeSummaries(for: .localHost(id: hostId, name: "Dev Mac"))
        #expect(afterRest.map(\.cascadeId) == ["cid-bg-keep"])
        #expect(afterRest.first?.backgroundTaskCount == 2)
        #expect(afterRest.first?.notFullyIdle == true)

        // Authoritative idle update (e.g. Jetbox cleared background tasks) MUST clear Running cleanly.
        let authoritativeIdle = CascadeSummary(
            cascadeId: "cid-bg-keep",
            title: "Watching CI checks",
            workspaceUri: "file:///Users/dev/sample-svc",
            status: .unspecified,
            stepCount: 41,
            originInstanceUuid: hostId,
            originHostName: "Dev Mac",
            notFullyIdle: false,
            hasActivity: false,
            backgroundTaskCount: 0,
            hasAuthoritativeActivityState: true
        )
        let authResult = ScopedWorkspaceSyncResult(
            workspaces: [],
            summaries: [authoritativeIdle],
            cloudProjects: [],
            cloudWarmingUp: false,
            relayInstances: [],
            refreshedLocalHostUuids: [hostId],
            refreshedLocalHostNames: ["Dev Mac"],
            refreshedCloud: false,
            targetReachable: true,
            latencyMs: 20,
            hasMoreCloudPages: false,
            authoritativeSummaryLocalHostUuids: [hostId],
            authoritativeSummaryLocalHostNames: ["Dev Mac"]
        )
        await store.applyScopedHostRefreshResult(authResult, for: .localHost(id: hostId, name: "Dev Mac"))

        #expect(store.runningHomeSummaries(for: .localHost(id: hostId, name: "Dev Mac")).isEmpty)
    }

    @Test
    @MainActor
    func handshakePreservesTrackedApprovalsAndAuthoritativeActivityWithoutHomeDrop() {
        let hostId = "demo-host-handshake"
        let host = RemoteHostInstance(
            instanceId: hostId,
            hostname: "Dev Mac",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://example.invalid/r/\(hostId)")!,
            isOnline: true
        )
        let store = AntigravitySessionStore(activeHost: host, createInitialRPCClient: false)
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.selectedHostScope = .localHost(id: hostId, name: "Dev Mac")

        let waitingStep = CascadeStep(
            cascadeId: "cid-wait-keep",
            stepIndex: 12,
            type: .runCommand,
            status: .waiting,
            runCommand: RunCommandPayload(
                commandId: "cmd-12",
                commandLine: "swift test",
                proposedCommandLine: "swift test",
                cwd: "~/sample-svc"
            ),
            requestedInteraction: RequestedInteraction(
                kind: .runCommand,
                runCommand: RunCommandInteractionSpec(
                    proposedCommandLine: "swift test",
                    cwd: "~/sample-svc"
                ),
                rawMemberKey: "runCommand"
            )
        )
        let existingWaiting = CascadeSummary(
            cascadeId: "cid-wait-keep",
            title: "Deploy fix",
            workspaceUri: "file:///Users/dev/sample-svc",
            status: .waiting,
            stepCount: 13,
            pendingInteractionTitle: "Run unit tests",
            originInstanceUuid: hostId,
            originHostName: "Dev Mac",
            pendingWaitingSteps: [waitingStep]
        )
        let existingBg = CascadeSummary(
            cascadeId: "cid-bg-hs",
            title: "Background build",
            workspaceUri: "file:///Users/dev/sample-svc",
            status: .unspecified,
            stepCount: 20,
            originInstanceUuid: hostId,
            originHostName: "Dev Mac",
            notFullyIdle: true,
            hasActivity: true,
            backgroundTaskCount: 1,
            hasAuthoritativeActivityState: true
        )
        store.summaries = [existingWaiting, existingBg]
        store.stepConfirmedWaitingCascadeIds.insert("cid-wait-keep")

        // Simulate handshake REST summaries omitting pendingWaitingSteps and activity flags.
        let incomingWaiting = CascadeSummary(
            cascadeId: "cid-wait-keep",
            title: "Deploy fix",
            workspaceUri: "file:///Users/dev/sample-svc",
            status: .inProgress,
            stepCount: 13,
            originInstanceUuid: hostId,
            originHostName: "Dev Mac"
        )
        let incomingBg = CascadeSummary(
            cascadeId: "cid-bg-hs",
            title: "Background build",
            workspaceUri: "file:///Users/dev/sample-svc",
            status: .unspecified,
            stepCount: 20,
            originInstanceUuid: hostId,
            originHostName: "Dev Mac",
            hasAuthoritativeActivityState: false
        )
        let handshake = BackendHandshakeResult(
            latencyMs: 32,
            workspaces: [],
            summaries: [incomingWaiting, incomingBg],
            isSelectedHostOnline: true,
            succeededInstanceUuids: [hostId],
            initialSyncCompleted: true,
            authoritativeSummaryInstanceUuids: [hostId]
        )
        let client = AntigravityRPCClient(
            host: host,
            csrfToken: "demo-csrf"
        )
        store.applyVerifiedLiveConnection(host: host, client: client, handshake: handshake)

        let waitingAfterHandshake = store.waitingApprovalSummaries(for: .localHost(id: hostId, name: "Dev Mac"))
        #expect(waitingAfterHandshake.map(\.cascadeId) == ["cid-wait-keep"])
        #expect(waitingAfterHandshake.first?.pendingInteractionTitle == "Run unit tests")
        #expect(waitingAfterHandshake.first?.pendingWaitingSteps.count == 1)

        let runningAfterHandshake = store.runningHomeSummaries(for: .localHost(id: hostId, name: "Dev Mac"))
        #expect(runningAfterHandshake.map(\.cascadeId) == ["cid-bg-hs"])
        #expect(runningAfterHandshake.first?.backgroundTaskCount == 1)
    }

    @Test
    @MainActor
    func offlineStaleRunningCopyDemotesBackgroundAndSubagentRuns() {
        let hostId = "demo-host-offline"
        let host = RemoteHostInstance(
            instanceId: hostId,
            hostname: "Dev Mac",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://example.invalid/r/\(hostId)")!,
            isOnline: true
        )
        let store = AntigravitySessionStore(activeHost: host, createInitialRPCClient: false)
        store.summaries = [
            CascadeSummary(
                cascadeId: "cid-bg-off",
                title: "Background job",
                workspaceUri: "file:///Users/dev/sample-svc",
                status: .unspecified,
                stepCount: 18,
                originInstanceUuid: hostId,
                originHostName: "Dev Mac",
                notFullyIdle: true,
                hasActivity: true,
                hasRunningSubagents: true,
                backgroundTaskCount: 2,
                hasAuthoritativeActivityState: true
            )
        ]

        store.applyHostOfflineStaleRunningCopy(instanceUuid: hostId, hostname: "Dev Mac")
        let demoted = store.summaries.first
        #expect(demoted?.isEffectivelyRunning == false)
        #expect(demoted?.notFullyIdle == false)
        #expect(demoted?.hasRunningSubagents == false)
        #expect(demoted?.backgroundTaskCount == 0)
    }

    @Test
    @MainActor
    func cloudListConversationsProto3OmittedActivityClearsStuckBackgroundLoading() async throws {
        func pbVarint(_ field: Int, _ value: UInt64) -> Data {
            var out = Data()
            out.append(contentsOf: ProtobufStepCodec.encodeVarint(UInt64(field << 3)))
            out.append(contentsOf: ProtobufStepCodec.encodeVarint(value))
            return out
        }
        func pbLen(_ field: Int, _ payload: Data) -> Data {
            var out = Data()
            out.append(contentsOf: ProtobufStepCodec.encodeVarint(UInt64((field << 3) | 2)))
            out.append(contentsOf: ProtobufStepCodec.encodeVarint(UInt64(payload.count)))
            out.append(payload)
            return out
        }
        func pbStr(_ field: Int, _ text: String) -> Data {
            pbLen(field, Data(text.utf8))
        }

        let cloudId = "v1/default/jetski_remote_agents_3p_devbox/cloud-proto3-clear-1"
        var runningEntry = Data()
        runningEntry.append(pbStr(1, "Sync repo changes"))
        runningEntry.append(pbVarint(2, 18))
        runningEntry.append(pbStr(4, cloudId))
        runningEntry.append(pbVarint(5, 2)) // RUNNING
        runningEntry.append(pbVarint(21, 1)) // not_fully_idle = true
        runningEntry.append(pbVarint(26, 1)) // has_activity = true
        let runningPage = DirectOnePlatformCodec.decodeListConversationsResponse(pbLen(1, runningEntry))
        let runningSummary = try #require(runningPage.summaries.first)
        #expect(runningSummary.hasAuthoritativeActivityState == true)
        #expect(runningSummary.notFullyIdle == true)

        let host = RemoteHostInstance(
            instanceId: "cloud-host-proto3",
            hostname: "Dev Mac",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://example.invalid/r/cloud")!,
            isOnline: true
        )
        let store = AntigravitySessionStore(activeHost: host, createInitialRPCClient: false)
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.selectedHostScope = .antigravityCloud
        store.summaries = [runningSummary]

        // Task finishes on Cloud: status = 1 (DONE), and proto3 omits all false/0 activity fields (18/21/26/29/30).
        var doneEntry = Data()
        doneEntry.append(pbStr(1, "Sync repo changes"))
        doneEntry.append(pbVarint(2, 19))
        doneEntry.append(pbStr(4, cloudId))
        doneEntry.append(pbVarint(5, 1)) // DONE
        let donePage = DirectOnePlatformCodec.decodeListConversationsResponse(pbLen(1, doneEntry))
        let doneSummary = try #require(donePage.summaries.first)
        #expect(doneSummary.hasAuthoritativeActivityState == true)
        #expect(doneSummary.notFullyIdle == false)
        #expect(doneSummary.isBackgroundWorking == false)
        #expect(doneSummary.effectiveRunningBackgroundTaskCount == 0)

        let refreshResult = ScopedWorkspaceSyncResult(
            workspaces: [],
            summaries: [doneSummary],
            cloudProjects: [],
            cloudWarmingUp: false,
            relayInstances: [],
            refreshedLocalHostUuids: [],
            refreshedLocalHostNames: [],
            refreshedCloud: true,
            targetReachable: true,
            latencyMs: 30,
            hasMoreCloudPages: false
        )
        await store.applyScopedHostRefreshResult(refreshResult, for: .antigravityCloud)

        let afterDone = try #require(store.summaries.first(where: { $0.cascadeId == cloudId }))
        #expect(afterDone.status == .done)
        #expect(afterDone.notFullyIdle == false)
        #expect(afterDone.hasActivity == false)
        #expect(afterDone.backgroundTaskCount == 0)
        #expect(afterDone.isBackgroundWorking == false)
        #expect(afterDone.effectiveRunningBackgroundTaskCount == 0)
        #expect(afterDone.isEffectivelyRunning == false)
    }

    @Test
    @MainActor
    func mergeSummaryEntryUnreadReconcileAndTerminalCountsStayConsistent() async throws {
        let now = Date()
        let authoritativeBg = CascadeSummary(
            cascadeId: "cid-merge-bg",
            title: "Background compile",
            workspaceUri: "file:///Users/dev/sample-svc",
            status: .done,
            stepCount: 25,
            updatedAt: now.addingTimeInterval(-10),
            isUnread: false,
            originInstanceUuid: "host-a",
            originHostName: "Dev Mac",
            notFullyIdle: true,
            hasActivity: true,
            backgroundTaskCount: 2,
            hasAuthoritativeActivityState: true
        )
        let nonAuthRestSnapshot = CascadeSummary(
            cascadeId: "cid-merge-bg",
            title: "Background compile",
            workspaceUri: "file:///Users/dev/sample-svc",
            status: .done,
            stepCount: 26,
            updatedAt: now,
            isUnread: true,
            originInstanceUuid: "host-a",
            originHostName: "Dev Mac",
            hasAuthoritativeActivityState: false
        )

        var mergedMap: [String: CascadeSummary] = [:]
        AntigravityRPCClient.mergeSummaryEntry(authoritativeBg, into: &mergedMap, cloudProjectsById: [:])
        AntigravityRPCClient.mergeSummaryEntry(nonAuthRestSnapshot, into: &mergedMap, cloudProjectsById: [:])
        let merged = try #require(mergedMap["cid-merge-bg"])
        #expect(merged.notFullyIdle == true)
        #expect(merged.backgroundTaskCount == 2)
        #expect(merged.isBackgroundWorking == true)
        #expect(merged.isUnread == false)
        #expect(merged.statusSubtitle == "2 tasks running")

        // reconcileBatchUnreadStates must NOT mark active background tasks unread or overwrite subtitle.
        var batchMap: [String: CascadeSummary] = [
            "cid-viewed": CascadeSummary(
                cascadeId: "cid-viewed",
                title: "Viewed sibling",
                workspaceUri: "file:///Users/dev/sample-svc",
                status: .done,
                stepCount: 5,
                updatedAt: now.addingTimeInterval(-30),
                originInstanceUuid: "host-a",
                originHostName: "Dev Mac",
                lastUserViewTime: now
            ),
            "cid-merge-bg": merged
        ]
        AntigravityRPCClient.reconcileBatchUnreadStates(&batchMap, now: now)
        let afterReconcile = try #require(batchMap["cid-merge-bg"])
        #expect(afterReconcile.isUnread == false)
        #expect(afterReconcile.statusSubtitle == "2 tasks running")

        // Terminal error/cancelled summaries never report a positive background task count.
        var errored = merged
        errored.status = .error
        #expect(errored.effectiveRunningBackgroundTaskCount == 0)
        var cancelled = merged
        cancelled.status = .cancelled
        #expect(cancelled.effectiveRunningBackgroundTaskCount == 0)

        // Scoped refresh advancing steps while background task runs must suppress unread badge.
        let host = RemoteHostInstance(
            instanceId: "host-a",
            hostname: "Dev Mac",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://example.invalid/r/host-a")!,
            isOnline: true
        )
        let store = AntigravitySessionStore(activeHost: host, createInitialRPCClient: false)
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.summaries = [authoritativeBg]
        let advancedBg = CascadeSummary(
            cascadeId: "cid-merge-bg",
            title: "Background compile",
            workspaceUri: "file:///Users/dev/sample-svc",
            status: .done,
            stepCount: 27,
            updatedAt: now.addingTimeInterval(5),
            originInstanceUuid: "host-a",
            originHostName: "Dev Mac",
            notFullyIdle: true,
            hasActivity: true,
            backgroundTaskCount: 2,
            hasAuthoritativeActivityState: true
        )
        await store.applyScopedHostRefreshResult(
            ScopedWorkspaceSyncResult(
                workspaces: [],
                summaries: [advancedBg],
                cloudProjects: [],
                cloudWarmingUp: false,
                relayInstances: [],
                refreshedLocalHostUuids: ["host-a"],
                refreshedLocalHostNames: ["Dev Mac"],
                refreshedCloud: false,
                targetReachable: true,
                latencyMs: 20,
                hasMoreCloudPages: false
            ),
            for: .localHost(id: "host-a", name: "Dev Mac")
        )
        let refreshed = try #require(store.summaries.first(where: { $0.cascadeId == "cid-merge-bg" }))
        #expect(refreshed.isUnread == false)
        #expect(refreshed.effectiveRunningBackgroundTaskCount == 2)
    }

    @Test
    @MainActor
    func getAllCascadeTrajectoriesProto3OmittedActivityClearsPreviousGactBackgroundState() throws {
        let host = RemoteHostInstance(
            instanceId: "host-a",
            hostname: "Dev Mac",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://example.invalid/r/host-a")!,
            isOnline: true
        )
        let store = AntigravitySessionStore(activeHost: host, createInitialRPCClient: false)

        let runningEntry = try #require(
            AntigravityRPCClient.decodeTrajectorySummaryEntry(
                cascadeId: "cid-gact-bg-ios",
                value: .object([
                    "summary": .string("Background build watch"),
                    "status": .string("CASCADE_RUN_STATUS_IDLE"),
                    "stepCount": .number(42),
                    "lastModifiedTime": .string("2026-12-21T23:50:00Z"),
                    "notFullyIdle": .bool(true),
                    "hasActivity": .bool(true),
                    "backgroundTaskCount": .number(1),
                    "workspaces": .array([
                        .object(["workspaceFolderAbsoluteUri": .string("file:///Users/dev/sample-svc")])
                    ])
                ])
            )
        )
        #expect(runningEntry.hasAuthoritativeActivityState == false)
        #expect(runningEntry.isBackgroundWorking == true)
        #expect(runningEntry.effectiveRunningBackgroundTaskCount == 1)

        let clearedEntry = try #require(
            AntigravityRPCClient.decodeTrajectorySummaryEntry(
                cascadeId: "cid-gact-bg-ios",
                value: .object([
                    "summary": .string("Background build watch"),
                    "status": .string("CASCADE_RUN_STATUS_IDLE"),
                    "stepCount": .number(42),
                    "lastModifiedTime": .string("2026-12-21T23:51:00Z"),
                    "workspaces": .array([
                        .object(["workspaceFolderAbsoluteUri": .string("file:///Users/dev/sample-svc")])
                    ])
                ])
            )
        )
        var merged = clearedEntry
        store.applyActivityStatePreservingMerge(
            existing: runningEntry,
            merged: &merged,
            incoming: clearedEntry
        )
        #expect(merged.notFullyIdle == false)
        #expect(merged.hasActivity == false)
        #expect(merged.backgroundTaskCount == 0)
        #expect(merged.isBackgroundWorking == false)
        #expect(merged.isEffectivelyRunning == false)
    }

    @Test
    func hostSyncHealthDiagnosticsIncludesPeerAndBackgroundCount() {
        let tracker = HostSyncHealthTracker()
        let coordinator = ApprovalSyncCoordinator()
        let peerBg = CascadeSummary(
            cascadeId: "cid-peer-bg-diag",
            title: "Peer background task",
            workspaceUri: "file:///Users/dev/sample-svc",
            status: .unspecified,
            stepCount: 15,
            originInstanceUuid: "host-peer",
            originHostName: "Peer Mac",
            notFullyIdle: true,
            backgroundTaskCount: 1,
            hasAuthoritativeActivityState: true
        )
        tracker.recordStreamConnected(hostId: "host-active")
        tracker.recordStreamConnected(hostId: "host-peer")
        coordinator.onSummaryBatchReceived(
            hostId: "host-peer",
            summaries: [peerBg],
            source: .summaryStream
        )

        let report = coordinator.formatDiagnosticsLines(
            hostHealthTracker: tracker,
            selectedHostId: nil,
            activeHostId: "host-active",
            resolvedHostId: "host-active",
            streamHostId: "host-active"
        ).joined(separator: "\n")

        #expect(report.contains("running=0 bg=0"))
        #expect(report.contains("[peer]"))
        #expect(report.contains("bg=1"))
    }
}
