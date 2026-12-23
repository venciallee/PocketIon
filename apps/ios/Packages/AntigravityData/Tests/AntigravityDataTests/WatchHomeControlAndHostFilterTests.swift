import XCTest
@testable import AntigravityData

final class WatchHomeControlAndHostFilterTests: XCTestCase {

    // MARK: - Test Clock Helper

    private final class ManualClock: @unchecked Sendable {
        var now: TimeInterval
        init(_ initial: TimeInterval = 1_000.0) { self.now = initial }
        func advance(by delta: TimeInterval) { now += delta }
        func closure() -> @Sendable () -> TimeInterval { { self.now } }
    }

    // MARK: - 1. Initial Sync State (600 ms Hold, Reachable-but-Idle = Not Synced, Failed Activation = Not Running)

    func testInitialSync_ReachableButIdleIsNotSyncing() {
        let clock = ManualClock(100.0)
        var state = WatchInitialSyncState(clock: clock.closure())

        // Reachable iPhone, activated session, no snapshot yet, but no refresh or retry active.
        let running = state.evaluate(
            hasSyncedFromPhone: false,
            isVerificationMode: false,
            hasLinkOverride: false,
            isActivationInFlight: false,
            isRefreshingFromPhone: false,
            isColdWakeRetryPending: false
        )
        XCTAssertFalse(running, "Reachable-but-idle iPhone with no active sync/retry must be Not synced")
        XCTAssertNil(state.remainingHoldDuration())
    }

    func testInitialSync_FailedActivationIsNotRunning() {
        let clock = ManualClock(100.0)
        var state = WatchInitialSyncState(clock: clock.closure())

        // Activation never succeeded and is no longer in flight (failed activation).
        let running = state.evaluate(
            hasSyncedFromPhone: false,
            isVerificationMode: false,
            hasLinkOverride: false,
            isActivationInFlight: false,
            isRefreshingFromPhone: false,
            isColdWakeRetryPending: false
        )
        XCTAssertFalse(running, "Failed activation must count as NOT running")
    }

    func testInitialSync_ActiveSyncHoldsForAtLeast600ms() {
        let clock = ManualClock(100.0)
        var state = WatchInitialSyncState(clock: clock.closure())

        // Start refresh at t = 100.0
        XCTAssertTrue(state.evaluate(
            hasSyncedFromPhone: false,
            isVerificationMode: false,
            hasLinkOverride: false,
            isActivationInFlight: false,
            isRefreshingFromPhone: true,
            isColdWakeRetryPending: false
        ))

        // Refresh finishes very quickly at t = 100.15 -> must still hold true until 100.60
        clock.advance(by: 0.15)
        XCTAssertTrue(state.evaluate(
            hasSyncedFromPhone: false,
            isVerificationMode: false,
            hasLinkOverride: false,
            isActivationInFlight: false,
            isRefreshingFromPhone: false,
            isColdWakeRetryPending: false
        ))
        XCTAssertEqual(state.remainingHoldDuration() ?? 0, 0.45, accuracy: 0.001)

        // At t = 100.59 -> still holding
        clock.advance(by: 0.44)
        XCTAssertTrue(state.evaluate(
            hasSyncedFromPhone: false,
            isVerificationMode: false,
            hasLinkOverride: false,
            isActivationInFlight: false,
            isRefreshingFromPhone: false,
            isColdWakeRetryPending: false
        ))

        // At t = 100.61 -> hold elapsed, transitions to Not synced
        clock.advance(by: 0.02)
        XCTAssertFalse(state.evaluate(
            hasSyncedFromPhone: false,
            isVerificationMode: false,
            hasLinkOverride: false,
            isActivationInFlight: false,
            isRefreshingFromPhone: false,
            isColdWakeRetryPending: false
        ))
    }

    func testInitialSync_ColdWakeRetryKeepsRunningAndSnapshotStopsImmediately() {
        let clock = ManualClock(200.0)
        var state = WatchInitialSyncState(clock: clock.closure())

        XCTAssertTrue(state.evaluate(
            hasSyncedFromPhone: false,
            isVerificationMode: false,
            hasLinkOverride: false,
            isActivationInFlight: false,
            isRefreshingFromPhone: false,
            isColdWakeRetryPending: true
        ))

        // Snapshot arrives at t = 200.1 -> immediately exits Syncing even before 600 ms
        clock.advance(by: 0.1)
        XCTAssertFalse(state.evaluate(
            hasSyncedFromPhone: true,
            isVerificationMode: false,
            hasLinkOverride: false,
            isActivationInFlight: false,
            isRefreshingFromPhone: false,
            isColdWakeRetryPending: true
        ))
    }

    // MARK: - 2. canStartVoiceTask Matrix

    func testCanStartVoiceTaskMatrix() {
        let emptySnapshot = WatchCompanionSnapshot.emptyAwaitingSync
        let unpairedSnapshot = WatchCompanionSnapshot.unpairedOnPhone
        let pairedSnapshot = WatchVerificationFixtures.makeSnapshot(for: .sessions)

        XCTAssertFalse(emptySnapshot.canStartVoiceTask(hasSyncedFromPhone: false))
        XCTAssertFalse(emptySnapshot.canStartVoiceTask(hasSyncedFromPhone: true))
        XCTAssertFalse(unpairedSnapshot.canStartVoiceTask(hasSyncedFromPhone: false))
        XCTAssertFalse(unpairedSnapshot.canStartVoiceTask(hasSyncedFromPhone: true))
        XCTAssertFalse(pairedSnapshot.canStartVoiceTask(hasSyncedFromPhone: false))
        XCTAssertTrue(pairedSnapshot.canStartVoiceTask(hasSyncedFromPhone: true))
    }

    // MARK: - 3. WatchHomeHostControlState Timing & Interaction Rules

    func testHostControl_ConnectPickRecoveryTapAndWristRaise() {
        let clock = ManualClock(1_000.0)
        var control = WatchHomeHostControlState(clock: clock.closure())

        // 1. First healthy connect expands Name out for 3.0 s
        control.syncHostState(hostKey: "macbook-pro", isLinkBroken: false)
        XCTAssertEqual(control.shape, .nameOut)
        XCTAssertEqual(control.remainingTimeUntilSettle() ?? 0, 3.0, accuracy: 0.001)

        clock.advance(by: 2.9)
        XCTAssertFalse(control.settleIfDue())
        XCTAssertEqual(control.shape, .nameOut)

        clock.advance(by: 0.1)
        XCTAssertTrue(control.settleIfDue())
        XCTAssertEqual(control.shape, .settled)

        // 2. Wrist raise / foreground with the same healthy host MUST NOT expand
        clock.advance(by: 5.0)
        control.syncHostState(hostKey: "macbook-pro", isLinkBroken: false)
        XCTAssertEqual(control.shape, .settled)

        // 3. Host changed from iPhone expands Name out for 3.0 s
        control.syncHostState(hostKey: "cloud", isLinkBroken: false)
        XCTAssertEqual(control.shape, .nameOut)
        clock.advance(by: 3.0)
        XCTAssertTrue(control.settleIfDue())
        XCTAssertEqual(control.shape, .settled)

        // 4. Host picked on Watch expands Name out for 3.0 s
        control.recordHostPickedOnWatch(hostKey: "all")
        XCTAssertEqual(control.shape, .nameOut)
        clock.advance(by: 3.0)
        XCTAssertTrue(control.settleIfDue())
        XCTAssertEqual(control.shape, .settled)

        // 5. Settled circle tap expands Name out for 3.0 s
        let firstTap = control.handleLeftTap(hostCount: 3, isVoiceOverRunning: false)
        XCTAssertEqual(firstTap, .expand)
        XCTAssertEqual(control.shape, .nameOut)

        // Second tap while Name out with hostCount > 1 opens Devices
        clock.advance(by: 0.5)
        let secondTap = control.handleLeftTap(hostCount: 3, isVoiceOverRunning: false)
        XCTAssertEqual(secondTap, .openDevices)

        // 6. Recovery from broken link expands Name out for 3.0 s
        control.syncHostState(hostKey: "all", isLinkBroken: true)
        XCTAssertEqual(control.shape, .nameOut)
        clock.advance(by: 10.0)
        XCTAssertFalse(control.settleIfDue(), "Broken link must keep Name out")
        XCTAssertEqual(control.shape, .nameOut)

        control.syncHostState(hostKey: "all", isLinkBroken: false)
        XCTAssertEqual(control.shape, .nameOut)
        XCTAssertEqual(control.remainingTimeUntilSettle() ?? 0, 3.0, accuracy: 0.001)
        clock.advance(by: 3.0)
        XCTAssertTrue(control.settleIfDue())
        XCTAssertEqual(control.shape, .settled)
    }

    func testHostControl_FingerDownDefersSettleUntilLift() {
        let clock = ManualClock(500.0)
        var control = WatchHomeHostControlState(clock: clock.closure())

        control.syncHostState(hostKey: "macbook-pro", isLinkBroken: false)
        XCTAssertEqual(control.shape, .nameOut)

        // Finger presses down at 2.5 s
        clock.advance(by: 2.5)
        XCTAssertFalse(control.setPointerDown(true))

        // 3.0 s elapses while finger is still down -> must defer settling
        clock.advance(by: 0.6)
        XCTAssertFalse(control.settleIfDue())
        XCTAssertEqual(control.shape, .nameOut)

        // Finger lifts -> settles immediately
        XCTAssertTrue(control.setPointerDown(false))
        XCTAssertEqual(control.shape, .settled)
    }

    func testHostControl_MiddleStrip300msTouchGuardAndSingleHostFold() {
        let clock = ManualClock(700.0)
        var control = WatchHomeHostControlState(clock: clock.closure())

        // Expand via settled tap at t = 700.0
        XCTAssertEqual(control.handleLeftTap(hostCount: 1, isVoiceOverRunning: false), .expand)
        XCTAssertTrue(control.shouldIgnoreMiddleStripTouch())

        // Touch in middle strip at 250 ms is ignored
        clock.advance(by: 0.25)
        XCTAssertEqual(
            control.handleLeftTap(hostCount: 1, isVoiceOverRunning: false, isInMiddleStrip: true),
            .ignore
        )
        XCTAssertEqual(control.shape, .nameOut)

        // Touch at 310 ms with hostCount == 1 folds back to Settled instead of opening Devices
        clock.advance(by: 0.06)
        XCTAssertFalse(control.shouldIgnoreMiddleStripTouch())
        XCTAssertEqual(
            control.handleLeftTap(hostCount: 1, isVoiceOverRunning: false, isInMiddleStrip: true),
            .fold
        )
        XCTAssertEqual(control.shape, .settled)
    }

    func testHostControl_BrokenLinkAndVoiceOverSingleTapOpenDevices() {
        let clock = ManualClock(800.0)
        var control = WatchHomeHostControlState(clock: clock.closure())

        // VoiceOver enabled opens Devices directly from Settled
        XCTAssertEqual(control.shape, .settled)
        XCTAssertEqual(control.handleLeftTap(hostCount: 1, isVoiceOverRunning: true), .openDevices)

        // Broken link opens Devices directly on first tap even with hostCount == 1
        control.syncHostState(hostKey: "macbook-pro", isLinkBroken: true)
        XCTAssertEqual(control.shape, .nameOut)
        XCTAssertEqual(control.handleLeftTap(hostCount: 1, isVoiceOverRunning: false), .openDevices)
    }

    // MARK: - 4. Host Filtering, Same-Name Hosts, Legacy Snapshots & Voice Task Target

    func testHostFiltering_DistinguishesTwoHostsWithSameNameByHostId() {
        let snapshot = WatchCompanionSnapshot(
            activeDeviceId: "host-work-1",
            activeDeviceName: "MacBook Pro",
            activeDeviceKind: .laptop,
            activeDeviceOnline: true,
            showsAllHosts: false,
            devices: [
                WatchDeviceSnapshot(id: "host-work-1", name: "MacBook Pro", kind: .laptop, isOnline: true, isSelected: true),
                WatchDeviceSnapshot(id: "host-home-2", name: "MacBook Pro", kind: .laptop, isOnline: true, isSelected: false),
            ],
            sessions: [
                WatchSessionSnapshot(cascadeId: "s1", title: "Work task", status: .running, hostId: "host-work-1", hostName: "MacBook Pro"),
                WatchSessionSnapshot(cascadeId: "s2", title: "Home task", status: .running, hostId: "host-home-2", hostName: "MacBook Pro"),
            ]
        )

        let filtered = snapshot.sessions.filter { $0.belongsToActiveHost(in: snapshot) }
        XCTAssertEqual(filtered.map(\.cascadeId), ["s1"])

        var allHostsSnapshot = snapshot
        allHostsSnapshot.showsAllHosts = true
        let unfiltered = allHostsSnapshot.sessions.filter { $0.belongsToActiveHost(in: allHostsSnapshot) }
        XCTAssertEqual(unfiltered.map(\.cascadeId), ["s1", "s2"])
    }

    func testHostFiltering_LegacySnapshotWithoutShowsAllHostsOrHostId() throws {
        // Legacy JSON missing `showsAllHosts` and `hostId` must decode cleanly via decodeIfPresent.
        let legacyJSON = """
        {
          "version": 1,
          "generatedAt": "2026-10-10T00:00:00Z",
          "activeDeviceId": "cloud",
          "activeDeviceName": "Cloud",
          "activeDeviceKind": "cloud",
          "activeDeviceOnline": true,
          "phoneOnline": true,
          "devices": [
            {"id": "mac-1", "name": "MacBook Pro", "kind": "laptop", "isOnline": true, "runningCount": 1, "isSelected": false},
            {"id": "cloud", "name": "Cloud", "kind": "cloud", "isOnline": true, "runningCount": 1, "isSelected": true}
          ],
          "sessions": [
            {"cascadeId": "s-mac", "title": "Local work", "status": "running", "isCloud": false, "hostName": "MacBook Pro"},
            {"cascadeId": "s-cloud", "title": "Cloud work", "status": "running", "isCloud": true, "hostName": "Cloud"}
          ]
        }
        """
        let decoded = try XCTUnwrap(WatchConnectivityCodec.decodeSnapshot(from: Data(legacyJSON.utf8)))
        XCTAssertNil(decoded.showsAllHosts)
        XCTAssertNil(decoded.sessions[0].hostId)
        XCTAssertNil(decoded.sessions[1].hostId)

        let cloudFiltered = decoded.sessions.filter { $0.belongsToActiveHost(in: decoded) }
        XCTAssertEqual(cloudFiltered.map(\.cascadeId), ["s-cloud"])

        var macSelected = decoded
        macSelected.activeDeviceId = "mac-1"
        macSelected.activeDeviceName = "MacBook Pro"
        macSelected.activeDeviceKind = .laptop
        let macFiltered = macSelected.sessions.filter { $0.belongsToActiveHost(in: macSelected) }
        XCTAssertEqual(macFiltered.map(\.cascadeId), ["s-mac"])
    }

    func testResolveNewVoiceTaskTargetDevice() {
        let devices = [
            WatchDeviceSnapshot(id: "mac-offline", name: "Office iMac", kind: .desktop, isOnline: false, isSelected: false),
            WatchDeviceSnapshot(id: "mac-pro", name: "MacBook Pro", kind: .laptop, isOnline: true, isSelected: true),
            WatchDeviceSnapshot(id: "cloud", name: "Cloud", kind: .cloud, isOnline: true, isSelected: false),
        ]

        // Single host selected -> targets chosen host
        let singleHost = WatchCompanionSnapshot(
            activeDeviceId: "cloud",
            activeDeviceName: "Cloud",
            activeDeviceKind: .cloud,
            activeDeviceOnline: true,
            showsAllHosts: false,
            devices: devices,
            sessions: []
        )
        XCTAssertEqual(singleHost.resolveNewVoiceTaskTargetDevice(lastUsedOnlineDeviceId: "mac-pro")?.id, "cloud")

        // All hosts -> targets last-used online host if online
        var allHosts = singleHost
        allHosts.showsAllHosts = true
        XCTAssertEqual(allHosts.resolveNewVoiceTaskTargetDevice(lastUsedOnlineDeviceId: "mac-pro")?.id, "mac-pro")

        // All hosts -> if last-used is offline, falls back to first online host
        XCTAssertEqual(allHosts.resolveNewVoiceTaskTargetDevice(lastUsedOnlineDeviceId: "mac-offline")?.id, "mac-pro")
    }

    // MARK: - 5. WatchCompanionProjector 12 + 4 Per Other Host & Wire Compaction

    @MainActor
    func testProjector_12ActiveHostPlus4PerOtherHostDeduplicated() {
        let store = AntigravitySessionStore.makeLiveStore()
        store.isVerificationMode = true
        let hostA = RemoteHostInstance(
            instanceId: "host-a",
            hostname: "MacBook Pro",
            version: "2.42.0",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/host-a")!,
            isOnline: true,
            latencyMs: 18
        )
        let hostB = RemoteHostInstance(
            instanceId: "host-b",
            hostname: "Mac mini",
            version: "2.42.0",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/host-b")!,
            isOnline: true,
            latencyMs: 22
        )
        store.hosts = [hostA, hostB]
        store.activeHost = hostA
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.isCloudOnline = true
        store.isCloudReauthRequired = false
        store.isDeviceNetworkReachable = true
        store.availableRelayInstances = [
            RelayInstanceInfo(uuid: "host-a", name: "MacBook Pro", status: .connected),
            RelayInstanceInfo(uuid: "host-b", name: "Mac mini", status: .connected),
        ]
        store.selectHostScope(.localHost(id: "host-a", name: "MacBook Pro"))

        let base = Date(timeIntervalSince1970: 1_760_000_000)
        var summaries: [CascadeSummary] = []
        // 15 on host-a (active) -> expect 12 when bounded by maxSessions: 12
        for i in 1...15 {
            summaries.append(CascadeSummary(
                cascadeId: "a-\(i)",
                title: "Host A Task \(i)",
                projectSlug: "svc",
                workspaceUri: "file:///Users/dev/svc",
                branchName: "main",
                status: .inProgress,
                stepCount: 3,
                currentStepIndex: 1,
                totalSteps: 3,
                updatedAt: base.addingTimeInterval(TimeInterval(i)),
                isCloud: false,
                originInstanceUuid: "host-a",
                originHostName: "MacBook Pro"
            ))
        }
        // 7 on host-b (other) -> expect 4
        for i in 1...7 {
            summaries.append(CascadeSummary(
                cascadeId: "b-\(i)",
                title: "Host B Task \(i)",
                projectSlug: "ml",
                workspaceUri: "file:///Users/dev/ml",
                branchName: "main",
                status: .inProgress,
                stepCount: 3,
                currentStepIndex: 1,
                totalSteps: 3,
                updatedAt: base.addingTimeInterval(TimeInterval(i)),
                isCloud: false,
                originInstanceUuid: "host-b",
                originHostName: "Mac mini"
            ))
        }
        // 6 on Cloud (other) -> expect 4
        for i in 1...6 {
            summaries.append(CascadeSummary(
                cascadeId: "c-\(i)",
                title: "Cloud Task \(i)",
                projectSlug: "web",
                workspaceUri: "file:///cloud/web",
                branchName: "main",
                status: .inProgress,
                stepCount: 5,
                currentStepIndex: 2,
                totalSteps: 5,
                updatedAt: base.addingTimeInterval(TimeInterval(i)),
                isCloud: true,
                originHostName: "Cloud"
            ))
        }
        store.summaries = summaries

        let projected = WatchCompanionProjector.project(from: store, maxSessions: 12)
        XCTAssertEqual(projected.showsAllHosts, false)

        let hostASessions = projected.sessions.filter { $0.hostId == "host-a" }
        let hostBSessions = projected.sessions.filter { $0.hostId == "host-b" }
        let cloudSessions = projected.sessions.filter { $0.hostId == "cloud" }
        XCTAssertEqual(hostASessions.count, 12)
        XCTAssertEqual(hostBSessions.count, 4)
        XCTAssertEqual(cloudSessions.count, 4)
        XCTAssertEqual(Set(projected.sessions.map(\.cascadeId)).count, 20)
        // Cloud running subtitle must NOT include "Cloud · " prefix
        XCTAssertEqual(cloudSessions.first?.statusSubtitle, "2 of 5")
    }

    func testCompactSnapshotForWire_TrimsNonActiveHostSessionsFirst() throws {
        let longText = String(repeating: "Detailed agent output line for payload budget testing. ", count: 8)
        let activeSessions = (1...4).map { idx in
            WatchSessionSnapshot(
                cascadeId: "active-\(idx)",
                title: "Active Host Task \(idx)",
                status: .running,
                hostId: "host-a",
                hostName: "MacBook Pro",
                recentMessages: [WatchChatBubbleItem(id: "am-\(idx)", isUser: false, text: longText)]
            )
        }
        let otherSessions = (1...8).map { idx in
            WatchSessionSnapshot(
                cascadeId: "other-\(idx)",
                title: "Other Host Task \(idx)",
                status: .running,
                hostId: "host-b",
                hostName: "Mac mini",
                recentMessages: [WatchChatBubbleItem(id: "om-\(idx)", isUser: false, text: longText)]
            )
        }

        let snapshot = WatchCompanionSnapshot(
            activeDeviceId: "host-a",
            activeDeviceName: "MacBook Pro",
            activeDeviceKind: .laptop,
            activeDeviceOnline: true,
            showsAllHosts: false,
            devices: [
                WatchDeviceSnapshot(id: "host-a", name: "MacBook Pro", kind: .laptop, isOnline: true, isSelected: true),
                WatchDeviceSnapshot(id: "host-b", name: "Mac mini", kind: .desktop, isOnline: true, isSelected: false),
            ],
            sessions: activeSessions + otherSessions
        )

        // Pick a tight budget that fits all 4 active-host sessions after compaction,
        // but cannot fit all 8 non-active-host sessions.
        let activeOnlySnapshot = WatchCompanionSnapshot(
            activeDeviceId: snapshot.activeDeviceId,
            activeDeviceName: snapshot.activeDeviceName,
            activeDeviceKind: snapshot.activeDeviceKind,
            activeDeviceOnline: snapshot.activeDeviceOnline,
            showsAllHosts: false,
            devices: snapshot.devices,
            sessions: activeSessions.map { s in
                var copy = s
                copy.recentMessages = [WatchChatBubbleItem(id: s.recentMessages[0].id, isUser: false, text: String(longText.prefix(60)) + "…")]
                return copy
            }
        )
        let activeOnlyBytes = try XCTUnwrap(WatchConnectivityCodec.encodeSnapshot(activeOnlySnapshot)).count
        let tightBudget = activeOnlyBytes + 300

        let packed = try XCTUnwrap(WatchConnectivityCodec.compactSnapshotForWire(snapshot, maxBytes: tightBudget))
        XCTAssertLessThanOrEqual(packed.data.count, tightBudget)

        let keptActive = packed.snapshot.sessions.filter { $0.hostId == "host-a" }
        let keptOther = packed.snapshot.sessions.filter { $0.hostId == "host-b" }
        XCTAssertEqual(keptActive.count, 4, "All active-host sessions must be preserved before trimming active host")
        XCTAssertLessThan(keptOther.count, otherSessions.count, "Non-active-host sessions must be trimmed first")
    }
}
