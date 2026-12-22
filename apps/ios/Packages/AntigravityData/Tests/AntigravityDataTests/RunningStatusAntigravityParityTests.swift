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
}
