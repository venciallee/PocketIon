import Foundation

/// One board as the app shows it, by the name of the board: `--watch-scene home-no-iphone`.
public struct WatchSampleScene: Sendable {
    public enum Page: Sendable, Equatable {
        case home
        case devices
        case chat(cascadeId: String)
        case artifact(cascadeId: String)
        case changes(cascadeId: String)
        case approval(WatchPendingApproval, holdProgress: Double?)
    }

    public var snapshot: WatchCompanionSnapshot
    public var page: Page
    public var link: WatchLinkState?
    public var hasSynced = true
    public var isSyncing = false
    /// The computer's name is out, and stays.
    public var isNameOut = false
    public var waiting: [WatchLocalQueuedMessage] = []
    /// You are speaking.
    public var voice: (phase: WatchHoldToSpeak.Phase, target: WatchVoiceTarget)?

    public init(snapshot: WatchCompanionSnapshot, page: Page = .home, link: WatchLinkState? = nil) {
        self.snapshot = snapshot
        self.page = page
        self.link = link
    }
}

public extension WatchVerificationFixtures {
    static func scene(named name: String, now: Date = Date()) -> WatchSampleScene? {
        homeScene(named: name, now: now)
            ?? waitingScene(named: name, now: now)
            ?? voiceScene(named: name, now: now)
            ?? devicesScene(named: name, now: now)
            ?? approvalScene(named: name, now: now)
            ?? conversationScene(named: name, now: now)
    }

    // MARK: - Home

    private static func homeScene(named name: String, now: Date) -> WatchSampleScene? {
        switch name {
        case "home":
            return WatchSampleScene(snapshot: sample(["add", "fix"], on: "macbook-pro", now: now))
        case "home-connected":
            var scene = WatchSampleScene(snapshot: sample(["add", "fix"], on: "macbook-pro", now: now))
            scene.isNameOut = true
            return scene
        case "home-switched":
            var scene = WatchSampleScene(snapshot: sample(["upgrade", "metrics"], on: "mac-mini", now: now))
            scene.isNameOut = true
            return scene
        case "home-all-hosts":
            return WatchSampleScene(snapshot: sample(["add", "upgrade", "dark"], on: nil, now: now))
        case "home-empty":
            return WatchSampleScene(snapshot: sample([], on: "macbook-pro", now: now))
        case "home-sent":
            var scene = WatchSampleScene(snapshot: sample(["upgrade", "metrics"], on: "mac-mini", now: now))
            scene.waiting = [newTask(title: "", stage: .transcribing, on: "mac-mini", now: now)]
            return scene
        case "home-host-offline":
            return WatchSampleScene(snapshot: outOfReach(sample(["add", "dark", "fix"], on: "macbook-pro", now: now)))
        // The computer answers, and refuses the sign-in. There is no board for these two.
        case "home-refused":
            return WatchSampleScene(
                snapshot: outOfReach(sample(["add", "dark", "fix"], on: "macbook-pro", now: now), needsSignIn: true)
            )
        case "home-refused-empty":
            return WatchSampleScene(snapshot: outOfReach(sample([], on: "macbook-pro", now: now), needsSignIn: true))
        case "home-no-iphone":
            return cachedScene(link: .phoneUnreachable, reason: PocketIonWords.forIPhone, minutes: 8, now: now)
        case "home-no-network":
            return cachedScene(link: .phoneNoNetwork, reason: PocketIonWords.noNetwork, minutes: 4, now: now)
        default:
            return nil
        }
    }

    private static func outOfReach(_ snapshot: WatchCompanionSnapshot, needsSignIn: Bool? = nil) -> WatchCompanionSnapshot {
        var snapshot = snapshot
        snapshot.activeDeviceName = "MacBook"
        snapshot.activeDeviceOnline = false
        for index in snapshot.devices.indices where snapshot.devices[index].id == "macbook-pro" {
            snapshot.devices[index].name = "MacBook"
            snapshot.devices[index].isOnline = false
            snapshot.devices[index].needsSignIn = needsSignIn
        }
        for index in snapshot.sessions.indices where snapshot.sessions[index].hostId == "macbook-pro" {
            snapshot.sessions[index].hostName = "MacBook"
            snapshot.sessions[index].hostOnline = false
        }
        return snapshot
    }

    private static func cachedScene(
        link: WatchLinkState,
        reason: (AppLanguage) -> String,
        minutes: Int,
        now: Date
    ) -> WatchSampleScene {
        let snapshot = sample(["add", "dark"], on: nil, minutesOld: minutes, now: now)
        var scene = WatchSampleScene(snapshot: snapshot, link: link)
        scene.waiting = [newTask(title: "Retry budget", stage: .queued, on: "macbook-pro", now: now)
            .moved(to: .queued, waitingFor: reason(snapshot.language))]
        return scene
    }

    /// Before there is a computer to show.
    private static func waitingScene(named name: String, now: Date) -> WatchSampleScene? {
        var scene = WatchSampleScene(snapshot: .emptyAwaitingSync)
        switch name {
        case "home-first-sync": scene.hasSynced = false
        case "home-first-sync-busy": (scene.hasSynced, scene.isSyncing) = (false, true)
        case "home-sign-in": break
        default: return nil
        }
        return scene
    }

    // MARK: - Speaking

    private static func voiceScene(named name: String, now: Date) -> WatchSampleScene? {
        if name == "voice" {
            let target = WatchVoiceTarget.reply(cascadeId: rateLimiterCascadeId)
            var scene = WatchSampleScene(
                snapshot: sample(["add", "fix"], on: "macbook-pro", now: now), page: .chat(cascadeId: rateLimiterCascadeId)
            )
            scene.voice = (.holding, target)
            return scene
        }
        let phases: [String: WatchHoldToSpeak.Phase] = [
            "voice-listening": .holding, "voice-cancel": .offPill, "voice-tap": .handsFree,
        ]
        guard let phase = phases[name] else { return nil }
        var scene = WatchSampleScene(snapshot: sample(["upgrade", "metrics"], on: "mac-mini", now: now))
        scene.voice = (phase, .newTask(deviceId: "mac-mini"))
        return scene
    }

    // MARK: - Computers

    private static func devicesScene(named name: String, now: Date) -> WatchSampleScene? {
        switch name {
        case "devices":
            return WatchSampleScene(snapshot: sample(["add", "upgrade", "dark"], on: nil, now: now), page: .devices)
        case "devices-no-iphone":
            return WatchSampleScene(snapshot: twoComputers(minutesOld: 12, now: now), page: .devices, link: .phoneUnreachable)
        case "devices-no-network":
            return WatchSampleScene(snapshot: twoComputers(minutesOld: 4, now: now), page: .devices, link: .phoneNoNetwork)
        default:
            return nil
        }
    }

    private static func twoComputers(minutesOld: Int, now: Date) -> WatchCompanionSnapshot {
        var snapshot = sample(["add", "dark"], on: "macbook-pro", minutesOld: minutesOld, now: now)
        snapshot.devices.removeAll { $0.id == "mac-mini" }
        return snapshot
    }

    // MARK: - Approvals

    private static func approvalScene(named name: String, now: Date) -> WatchSampleScene? {
        var approval = makePendingApproval()
        var link: WatchLinkState?
        var progress: Double?
        switch name {
        case "approve": break
        case "approve-hold": progress = 0.58
        case "approve-risk": approval = makeHighRiskPendingApproval()
        case "approve-long": approval = makeLongPendingApproval()
        case "approve-blocked": link = .phoneUnreachable
        case "approve-blocked-network": link = .phoneNoNetwork
        default: return nil
        }
        var snapshot = sample(["add", "upgrade"], on: nil, now: now)
        snapshot.activeApproval = approval
        for index in snapshot.sessions.indices {
            let isAsking = snapshot.sessions[index].cascadeId == approval.cascadeId
            snapshot.sessions[index].pendingApproval = isAsking ? approval : nil
            if isAsking { snapshot.sessions[index].status = .waitingApproval }
        }
        return WatchSampleScene(snapshot: snapshot, page: .approval(approval, holdProgress: progress), link: link)
    }

    // MARK: - Pieces

    /// `device` is the chosen computer, `nil` all of them.
    static func sample(
        _ rows: [String],
        on device: String?,
        minutesOld: Int = 0,
        now: Date = Date()
    ) -> WatchCompanionSnapshot {
        let devices = [
            WatchDeviceSnapshot(id: "macbook-pro", name: "MacBook Pro", kind: .laptop, isOnline: true, isSelected: device == "macbook-pro"),
            WatchDeviceSnapshot(id: "mac-mini", name: "Mac mini", kind: .desktop, isOnline: true, runningCount: 1, isSelected: device == "mac-mini"),
            WatchDeviceSnapshot(id: "cloud", name: "Cloud", kind: .cloud, isOnline: true, runningCount: 1, isSelected: device == "cloud"),
        ]
        let chosen = devices.first { $0.id == device }
        let sessions = rows.compactMap { sampleRow($0, now: now) }
        return WatchCompanionSnapshot(
            generatedAt: Date(timeIntervalSince1970: (now.timeIntervalSince1970 - Double(minutesOld * 60)).rounded(.down)),
            activeDeviceId: chosen?.id ?? "all",
            activeDeviceName: chosen?.name ?? "All computers",
            activeDeviceKind: chosen?.kind ?? .allHosts,
            activeDeviceOnline: true,
            showsAllHosts: device == nil,
            devices: devices,
            sessions: sessions,
            activeApproval: sessions.compactMap(\.pendingApproval).first
        )
    }

    private static func sampleRow(_ name: String, now: Date) -> WatchSessionSnapshot? {
        func ago(_ minutes: Double) -> Date { now.addingTimeInterval(-minutes * 60 - 5) }
        func row(
            _ id: String, _ title: String, _ status: WatchSessionStatus, on host: (id: String, name: String), at date: Date
        ) -> WatchSessionSnapshot {
            var row = WatchSessionSnapshot(
                cascadeId: id, title: title, status: status, isCloud: host.id == "cloud",
                currentStepIndex: 6, totalSteps: 7, statusSubtitle: "", hostId: host.id, hostName: host.name
            )
            row.updatedAt = date
            return row
        }
        let macBook = (id: "macbook-pro", name: "MacBook Pro")
        let macMini = (id: "mac-mini", name: "Mac mini")
        switch name {
        case "add":
            var add = row(rateLimiterCascadeId, "Add rate limiter", .waitingApproval, on: macBook, at: ago(3))
            add.need = WatchNeed(kind: .approval, since: ago(3))
            add.pendingApproval = makePendingApproval()
            return add
        case "fix":
            var fix = row(failedCascadeId, "Fix flaky test", .done, on: macBook, at: ago(12))
            fix.hasUnread = true
            return fix
        case "upgrade":
            var upgrade = row(upgradeGoCascadeId, "Upgrade Go", .running, on: macMini, at: now)
            upgrade.plan = WatchPlanProgress(done: 1, total: 3)
            return upgrade
        case "metrics":
            return row(readCascadeId, "Ledger metrics", .done, on: macMini, at: ago(40))
        case "dark":
            var dark = row(darkModeCascadeId, "Dark mode", .running, on: (id: "cloud", name: "Cloud"), at: now)
            dark.plan = WatchPlanProgress(done: 2, total: 5)
            return dark
        default:
            return nil
        }
    }

    private static func newTask(title: String, stage: WatchOutgoingStage, on device: String, now: Date) -> WatchLocalQueuedMessage {
        let id = "sample-new-task"
        return WatchLocalQueuedMessage(
            commandId: id,
            cascadeId: WatchLocalQueuedMessage.standInId(for: id),
            deviceId: device,
            isNewTask: true,
            title: title,
            text: title,
            createdAt: now,
            stage: stage
        )
    }
}
