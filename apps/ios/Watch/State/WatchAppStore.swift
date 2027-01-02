import Foundation
import Observation
import AntigravityData
#if canImport(os)
import os
#endif
#if canImport(WatchConnectivity) && os(watchOS)
import WatchConnectivity
#endif
#if canImport(WidgetKit) && os(watchOS)
import WidgetKit
#endif
#if canImport(WatchKit) && os(watchOS)
import WatchKit
#endif

/// Navigation routes pushed onto `NavigationStack` inside `PocketIonWatch`.
public enum WatchNavigationDestination: Hashable, Sendable {
    case devices
    case chat(cascadeId: String)
    case artifact(cascadeId: String)
    case changes(cascadeId: String)
}

/// Central `@Observable` Watch state coordinator handling `WatchConnectivity` sync with iPhone,
/// local offline snapshot persistence + Complication mirroring, Handoff (`NSUserActivity`),
/// what was spoken on its way to the iPhone, approvals behind the wrist lock,
/// honest offline/disconnected link states (`WatchLinkState`), and deterministic `--watch-verify` scene launching.
@MainActor
@Observable
public final class WatchAppStore {
    public nonisolated static let cachedSnapshotDefaultsKey = "pocketion.watch.cached_snapshot.v1"
    public nonisolated static let queuedMessagesDefaultsKey = "pocketion.watch.queued_messages.v1"

    /// Dedicated off-main serial queue for `WatchConnectivity` encoding, XPC send/transfer calls,
    /// and received-context deduplication so UI interactions never block on JSON or WCSession IPC.
    nonisolated static let transportQueue = DispatchQueue(
        label: "com.pocketion.watch.transport",
        qos: .userInitiated
    )

    /// Thread-safe Watch runtime performance & battery telemetry recorder.
    public nonisolated let telemetry = WatchTelemetryRecorder()
    /// Deduplicates `WCSession.receivedApplicationContext` raw bytes so unchanged ticks skip JSON decode.
    nonisolated let contextDeduplicator = WatchContextDecodeDeduplicator()

    #if canImport(os)
    fileprivate nonisolated static let logger = Logger(
        subsystem: "com.thousandtimes.pocketion.watch",
        category: "WatchConnectivity"
    )
    #endif

    // MARK: - Synced Data State
    public var snapshot: WatchCompanionSnapshot
    public var isWatchSessionActivated: Bool = false
    public var isPhoneReachable: Bool = false
    public var isCompanionAppInstalled: Bool = true
    public var phoneNeedsUnlockAfterReboot: Bool = false
    public var isRefreshingFromPhone: Bool = false
    public private(set) var isInitialSyncRunning: Bool = false
    public var hasSyncedFromPhone: Bool = false
    public var isVerificationMode: Bool = false
    public var activeVerifyScene: WatchVerifySceneCase? = nil
    public var verifyLinkStateOverride: WatchLinkState? = nil
    public var statusToastMessage: String? = nil
    public var statusToastShowsClock: Bool = false
    public var queuedMessages: [WatchLocalQueuedMessage] = []
    /// Morphing Home control row timing & interaction state machine.
    public var hostControlState = WatchHomeHostControlState()
    /// Most recently used online host id (used as voice task target in All hosts mode).
    public var lastUsedOnlineDeviceId: String? = nil
    /// Every toast shown in this launch, oldest first. Only kept in verification mode: the banner
    /// clears after a few seconds, so UI tests read this log instead of racing the banner.
    public private(set) var verificationToastLog: [String] = []
    /// Every host name that Home showed next to its icon in this launch, oldest first. Only kept in
    /// verification mode: the name folds away after 3 s, so UI tests read this log instead of racing it.
    public private(set) var verificationHostNameLog: [String] = []

    // MARK: - Navigation & Sheet State
    public var navigationPath: [WatchNavigationDestination] = [] {
        didSet {
            dropClosedTranscripts()
            if focusedCascadeId != nil { markOpenConversationRead(isOpening: true) }
        }
    }
    public var activeApprovalSheet: WatchPendingApproval? = nil
    /// Set by samples: how far Hold to allow has been held.
    private(set) var sampleHoldProgress: Double?
    public var acceptedChangesCascadeIds: Set<String> = []
    public var proceededArtifactIds: Set<String> = []
    public var isAuthorizingApproval: Bool = false
    public var loadingDetailCascadeIds: Set<String> = []
    /// Conversations whose last load failed, until a later load succeeds.
    public var detailFailureByCascadeId: [String: WatchDetailFailure] = [:]
    /// Messages of open conversations. See `WatchAppStore+Transcript`.
    var transcripts: [String: WatchTranscript] = [:]
    var earlierLoads: [String: WatchEarlierLoad] = [:]
    /// Open conversations that aren't in the list, for example from a notification. Loaded by themselves.
    var guestSessions: [String: WatchSessionSnapshot] = [:]
    /// The last tap on a question of an open conversation. See `WatchAppStore+Question`.
    var questionAnswers: [String: WatchQuestionAnswer] = [:]
    /// How the open board behaves: `--watch-scene chat-history`.
    @ObservationIgnored var sampleConversation: WatchSampleConversation?
    /// Set by the open chat, so that earlier messages wait until it has come to rest.
    @ObservationIgnored var isChatScrolling = false
    @ObservationIgnored var detailStamps: [String: Int] = [:]
    @ObservationIgnored var readMarks = WatchReadMarks()
    @ObservationIgnored var verificationEarlierFailures = 0
    /// With the time the iPhone takes to say no, longer than its app needs to start.
    private static let longestColdWakeInRetries = 5
    private static let detailRetryDelays: [Duration] = [.seconds(2), .seconds(5)]
    private static let longestBackgroundDelivery: Duration = .seconds(10)

    // MARK: - Speaking. See `WatchAppStore+Voice`.
    public let voice = WatchVoiceSession()
    /// Asked for from the watch face, before the app was in front.
    @ObservationIgnored var waitingVoiceTarget: WatchVoiceTarget?
    /// Recordings the iPhone hasn't answered yet, and those of them that went as a message.
    @ObservationIgnored var soundsOnTheWay: Set<String> = []
    @ObservationIgnored var messagesOnTheWay: Set<String> = []

    // MARK: - Said out loud. See `WatchAppStore+SpokenStatus`.
    /// The switch at the end of Computers.
    public var speaksStatus = WatchSpokenStatus.isOn(in: .standard) {
        didSet { speaksStatusChanged() }
    }
    @ObservationIgnored let speaker = WatchStatusSpeaker()
    /// One after the other, so that the recorder never starts while the sound is still being taken.
    @ObservationIgnored var speakerWork: Task<Void, Never>?

    // MARK: - Wrist-Unlock Guard, Handoff Activity & Connectivity Proxy
    let wristAuthorizer: any WatchWristUnlockAuthorizing
    private var initialSyncState = WatchInitialSyncState()
    private var initialSyncHoldTask: Task<Void, Never>?
    private var hostControlSettleTask: Task<Void, Never>?
    private var isWatchSessionActivationInFlight: Bool = false
    private var isColdWakeRetryPending: Bool = false
    private var coldWakeRetries = 0
    private var currentHandoffActivity: NSUserActivity?
    private var toastClearTask: Task<Void, Never>?
    private var queueExpiryTask: Task<Void, Never>?
    private var refreshRetryTask: Task<Void, Never>?
    private var refreshWatchdogTask: Task<Void, Never>?
    private var refreshRequestGeneration: UInt64 = 0
    private var foregroundRefreshTask: Task<Void, Never>?
    private var snapshotPersistTask: Task<Void, Never>?
    @ObservationIgnored private let queuedMessagesWriter = LatestWinsAsyncWriter<[WatchLocalQueuedMessage]>(
        label: "com.pocketion.watch.queued-messages",
        qos: .utility
    ) { messages, _ in
        let encoder = JSONEncoder()
        encoder.dateEncodingStrategy = .iso8601
        if let data = try? encoder.encode(messages) {
            UserDefaults.standard.set(data, forKey: WatchAppStore.queuedMessagesDefaultsKey)
        }
    }
    private(set) var isSceneActive: Bool = false
    private var lastAutoRefreshAt: Date = .distantPast
    public private(set) var lastSnapshotAppliedAt: Date = .distantPast
    private var lastRefreshRequestedAt: Date = .distantPast
    @ObservationIgnored private var lastLivePhoneContactAt: Date? = nil
    @ObservationIgnored private var lastUnreachableProbeAt: Date = .distantPast
    @ObservationIgnored private var hasConfirmedPhoneUnreachable: Bool = false
    @ObservationIgnored private var hasConfirmedCompanionMissing: Bool = false
    private var complicationReloads = WatchComplicationReloadPlan()
    /// A redraw that waits for its turn.
    private var complicationReloadTask: Task<Void, Never>?
    private var lastWidgetVoiceAvailable: Bool? = nil
    private var detailFetchGenerationByCascadeId: [String: UInt64] = [:]
    @ObservationIgnored var earlierLoadGenerationByCascadeId: [String: UInt64] = [:]
    private var deviceSwitchGeneration: UInt64 = 0
    #if canImport(WatchConnectivity) && os(watchOS)
    private var sessionDelegateProxy: WatchSessionDelegateProxy?
    #endif

    public init(wristAuthorizer: (any WatchWristUnlockAuthorizing)? = nil) {
        let sample = Self.loadVerificationSample()
        let launchScene = sample == nil ? Self.detectLaunchVerifyScene() : nil
        if let wristAuthorizer {
            self.wristAuthorizer = wristAuthorizer
        } else if launchScene != nil || sample != nil {
            self.wristAuthorizer = Self.detectVerifyWristLocked()
                ? LockedOffWristVerifier()
                : AlwaysAuthorizedWristVerifier()
        } else {
            self.wristAuthorizer = WatchWristUnlockGuard()
        }

        if let sample {
            self.snapshot = sample.snapshot
            self.isVerificationMode = true
            self.isWatchSessionActivated = true
            self.isPhoneReachable = true
        } else if let launchScene {
            let linkState = Self.detectVerifyLinkState()
            self.snapshot = WatchVerificationFixtures.makeSnapshot(
                for: launchScene,
                ageMinutes: linkState == .phoneNoNetwork ? 4 : 8
            )
            self.isVerificationMode = true
            self.isWatchSessionActivated = true
            self.hasSyncedFromPhone = true
            self.isPhoneReachable = true
            self.activeVerifyScene = launchScene
            self.verifyLinkStateOverride = linkState
            if self.snapshot.activeDeviceOnline, !self.snapshot.activeDeviceId.isEmpty {
                self.lastUsedOnlineDeviceId = self.snapshot.activeDeviceId
            }
        } else if let cached = Self.loadCachedSnapshot() {
            self.snapshot = cached
            self.isVerificationMode = false
            self.hasSyncedFromPhone = true
            self.queuedMessages = Self.loadQueuedMessages()
            if cached.showsAllHosts != true, cached.activeDeviceOnline, !cached.activeDeviceId.isEmpty {
                self.lastUsedOnlineDeviceId = cached.activeDeviceId
            }
        } else {
            self.snapshot = .emptyAwaitingSync
            self.isVerificationMode = false
            self.hasSyncedFromPhone = false
            self.queuedMessages = Self.loadQueuedMessages()
        }

        wireVoice()

        if let sample {
            open(sample)
        } else if let launchScene {
            configureForVerifyScene(launchScene)
            if let override = self.verifyLinkStateOverride, !override.isOk {
                self.hostControlState.syncHostState(hostKey: self.homeHostKey, isLinkBroken: true)
            }
        } else {
            #if canImport(WatchKit) && os(watchOS)
            WKInterfaceDevice.current().isBatteryMonitoringEnabled = true
            #endif
            telemetry.recordPowerSample(sampleWatchPowerState())
            sweepExpiredQueuedMessages()
            scheduleQueueExpiryCheckIfNeeded()
            activateWatchConnectivity()
        }

        if let deepLinkStr = Self.detectLaunchDeepLink(),
           let url = URL(string: deepLinkStr) {
            handleDeepLinkURL(url)
        }
    }

    func sampleWatchPowerState() -> WatchPowerSample {
        let processInfo = ProcessInfo.processInfo
        let isLowPower = processInfo.isLowPowerModeEnabled
        let thermal = WatchPowerSample.thermalStateLabel(processInfo.thermalState)
        #if canImport(WatchKit) && os(watchOS)
        let device = WKInterfaceDevice.current()
        let rawLevel = device.batteryLevel
        let pct = rawLevel >= 0 ? Int((rawLevel * 100.0).rounded()) : nil
        let stateLabel: String = switch device.batteryState {
        case .unplugged: "unplugged"
        case .charging: "charging"
        case .full: "full"
        case .unknown: "unknown"
        @unknown default: "unknown"
        }
        return WatchPowerSample(
            batteryLevelPercent: pct,
            batteryState: stateLabel,
            isLowPowerMode: isLowPower,
            thermalState: thermal
        )
        #else
        return WatchPowerSample(
            batteryLevelPercent: nil,
            batteryState: "unknown",
            isLowPowerMode: isLowPower,
            thermalState: thermal
        )
        #endif
    }

    // MARK: - Launch Verification Detection (`--watch-verify` / `POCKETION_WATCH_VERIFY`)

    static func launchArgument(_ name: String) -> String? {
        let arguments = CommandLine.arguments
        guard let index = arguments.firstIndex(of: name), index + 1 < arguments.count else { return nil }
        return arguments[index + 1]
    }

    /// `--watch-scene`: one board.
    private func open(_ sample: WatchSampleScene) {
        hasSyncedFromPhone = sample.hasSynced
        isInitialSyncRunning = sample.isSyncing
        verifyLinkStateOverride = sample.link
        queuedMessages = sample.waiting
        lastUsedOnlineDeviceId = snapshot.concreteDevices.first(where: \.isOnline)?.id
        hostControlState = WatchHomeHostControlState(
            initialShape: sample.isNameOut ? .nameOut : .settled,
            initialHostKey: homeHostKey,
            hadHealthyHost: true,
            isLinkBroken: !homeLinkState.isOk
        )
        switch sample.page {
        case .home: break
        case .devices: navigationPath = [.devices]
        case .chat(let id):
            navigationPath = [.chat(cascadeId: id)]
            openSampleConversation(id)
        case .artifact(let id): navigationPath = [.chat(cascadeId: id), .artifact(cascadeId: id)]
        case .changes(let id): navigationPath = [.chat(cascadeId: id), .changes(cascadeId: id)]
        case .approval(let approval, let progress):
            sampleHoldProgress = progress
            activeApprovalSheet = approval
            changeSampleAsks()
        }
        if let spoken = sample.voice { voice.show(spoken.phase, spoken.target) }
    }

    /// One board of the design, for tests and pictures. Only with a launch argument, which nobody can give on a Watch.
    private static func loadVerificationSample() -> WatchSampleScene? {
        launchArgument("--watch-scene").flatMap { WatchVerificationFixtures.scene(named: $0) }
    }

    public static func detectLaunchVerifyScene() -> WatchVerifySceneCase? {
        if let envVal = ProcessInfo.processInfo.environment["POCKETION_WATCH_VERIFY"]?
            .trimmingCharacters(in: .whitespacesAndNewlines),
           !envVal.isEmpty {
            return parseSceneCase(envVal)
        }
        let args = CommandLine.arguments
        if let idx = args.firstIndex(of: "--watch-verify"), idx + 1 < args.count {
            return parseSceneCase(args[idx + 1])
        }
        return nil
    }

    public static func detectVerifyWristLocked() -> Bool {
        if let envVal = ProcessInfo.processInfo.environment["POCKETION_WATCH_WRIST_LOCKED"]?
            .trimmingCharacters(in: .whitespacesAndNewlines)
            .lowercased(),
           envVal == "1" || envVal == "true" || envVal == "yes" {
            return true
        }
        return CommandLine.arguments.contains("--watch-wrist-locked")
    }

    public static func detectVerifyApprovalRisk() -> WatchApprovalRiskLevel? {
        if let envVal = ProcessInfo.processInfo.environment["POCKETION_WATCH_APPROVAL_RISK"]?
            .trimmingCharacters(in: .whitespacesAndNewlines)
            .lowercased(),
           !envVal.isEmpty {
            return WatchApprovalRiskLevel(rawValue: envVal)
        }
        let args = CommandLine.arguments
        if let idx = args.firstIndex(of: "--watch-approval-risk"), idx + 1 < args.count {
            return WatchApprovalRiskLevel(rawValue: args[idx + 1].lowercased())
        }
        return nil
    }

    public static func detectVerifyApprovalCase() -> String? {
        if let envVal = ProcessInfo.processInfo.environment["POCKETION_WATCH_APPROVAL_CASE"]?
            .trimmingCharacters(in: .whitespacesAndNewlines)
            .lowercased(),
           !envVal.isEmpty {
            return envVal
        }
        let args = CommandLine.arguments
        if let idx = args.firstIndex(of: "--watch-approval-case"), idx + 1 < args.count {
            return args[idx + 1].trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        }
        return nil
    }

    public static func detectVerifyLinkState() -> WatchLinkState? {
        let raw: String? = {
            if let envVal = ProcessInfo.processInfo.environment["POCKETION_WATCH_LINK_STATE"]?
                .trimmingCharacters(in: .whitespacesAndNewlines),
               !envVal.isEmpty {
                return envVal
            }
            let args = CommandLine.arguments
            if let idx = args.firstIndex(of: "--watch-link-state"), idx + 1 < args.count {
                return args[idx + 1]
            }
            return nil
        }()
        guard let normalized = raw?.lowercased() else { return nil }
        switch normalized {
        case "ok", "normal": return .ok
        case "no-iphone", "no_iphone", "unreachable": return .phoneUnreachable
        case "no-network", "no_network", "offline": return .phoneNoNetwork
        case "host-offline", "host_offline": return .hostOffline(hostName: "MacBook Pro")
        case "sign-in", "sign_in": return .signInNeeded
        default: return nil
        }
    }

    public static func detectLaunchDeepLink() -> String? {
        if let envVal = ProcessInfo.processInfo.environment["POCKETION_WATCH_DEEPLINK"]?
            .trimmingCharacters(in: .whitespacesAndNewlines),
           !envVal.isEmpty {
            return envVal
        }
        let args = CommandLine.arguments
        if let idx = args.firstIndex(of: "--watch-deeplink"), idx + 1 < args.count {
            return args[idx + 1]
        }
        return nil
    }

    public static func parseSceneCase(_ raw: String) -> WatchVerifySceneCase? {
        let upper = raw.trimmingCharacters(in: .whitespacesAndNewlines).uppercased()
        if let exact = WatchVerifySceneCase(rawValue: upper) {
            return exact
        }
        switch upper {
        case "W01", "SESSIONS": return .sessions
        case "W02", "DEVICES": return .devices
        case "W03", "CHAT", "CHAT_STREAM": return .chatStream
        case "W04", "ARTIFACT", "ARTIFACT_SUMMARY": return .artifactSummary
        case "W05", "CHANGES", "CHANGES_COMPACT": return .changedFilesCompact
        case "W06", "CHANGES_GROUPED", "GROUPED": return .changedFilesGrouped
        case "W07", "VOICE", "VOICE_INPUT": return .voiceInput
        case "W08", "APPROVAL", "NOTIFICATION": return .approvalNotification
        default: return nil
        }
    }

    public func configureForVerifyScene(_ scene: WatchVerifySceneCase) {
        isVerificationMode = true
        hasSyncedFromPhone = true
        activeVerifyScene = scene
        snapshot = WatchVerificationFixtures.makeSnapshot(for: scene)
        if CommandLine.arguments.contains("--watch-offline-computer") {
            snapshot.devices.append(WatchVerificationFixtures.makeOfflineDevice())
        }
        navigationPath = []
        activeApprovalSheet = nil

        switch scene {
        case .sessions:
            if CommandLine.arguments.contains("--watch-finished") {
                snapshot.sessions += WatchVerificationFixtures.makeFinishedSessions()
            }
        case .devices:
            navigationPath = [.devices]
        case .chatStream:
            navigationPath = [.chat(cascadeId: WatchVerificationFixtures.rateLimiterCascadeId)]
            openVerificationLongChatIfRequested()
        case .artifactSummary:
            navigationPath = [
                .chat(cascadeId: WatchVerificationFixtures.rateLimiterCascadeId),
                .artifact(cascadeId: WatchVerificationFixtures.rateLimiterCascadeId)
            ]
        case .changedFilesCompact, .changedFilesGrouped:
            navigationPath = [
                .chat(cascadeId: WatchVerificationFixtures.rateLimiterCascadeId),
                .changes(cascadeId: WatchVerificationFixtures.rateLimiterCascadeId)
            ]
        case .voiceInput:
            navigationPath = [.chat(cascadeId: WatchVerificationFixtures.rateLimiterCascadeId)]
            voice.show(.handsFree, .reply(cascadeId: WatchVerificationFixtures.rateLimiterCascadeId))
        case .approvalNotification:
            let selectedApproval: WatchPendingApproval
            if let approvalCase = Self.detectVerifyApprovalCase() {
                switch approvalCase {
                case "four-line", "4-line", "4line":
                    selectedApproval = WatchVerificationFixtures.makeFourLinePendingApproval()
                case "long":
                    selectedApproval = WatchVerificationFixtures.makeLongPendingApproval()
                case "non-command", "noncommand", "question":
                    selectedApproval = WatchVerificationFixtures.makeNonCommandPendingApproval()
                default:
                    // One of the kinds that can be read whole, by its name: `webPage`.
                    let kind = WatchAskKind.allCases.first { $0.rawValue.lowercased() == approvalCase }
                    selectedApproval = kind.map(WatchVerificationFixtures.makeWholeAsk)
                        ?? snapshot.activeApproval ?? WatchVerificationFixtures.makePendingApproval()
                }
            } else {
                switch Self.detectVerifyApprovalRisk() {
                case .low:
                    selectedApproval = WatchVerificationFixtures.makeLowRiskPendingApproval()
                case .high:
                    selectedApproval = WatchVerificationFixtures.makeHighRiskPendingApproval()
                case .standard, .none:
                    selectedApproval = snapshot.activeApproval ?? WatchVerificationFixtures.makePendingApproval()
                }
            }
            snapshot.activeApproval = selectedApproval
            if !snapshot.sessions.isEmpty {
                snapshot.sessions[0].pendingApproval = selectedApproval
            }
            activeApprovalSheet = selectedApproval
        }
    }

    // MARK: - Complication, Smart Stack & Action Button Deep-Link Routing

    public func handleDeepLinkURL(_ url: URL) {
        guard let route = WatchDeepLinkRoute.parse(url: url) else { return }
        handleDeepLinkRoute(route)
    }

    public func handleDeepLinkRoute(_ route: WatchDeepLinkRoute) {
        switch route {
        case .home:
            activeApprovalSheet = nil
            voice.cancel()
            navigationPath = []
        case .devices:
            activeApprovalSheet = nil
            voice.cancel()
            navigationPath = [.devices]
        case .newVoiceTask:
            activeApprovalSheet = nil
            openNewVoiceTask()
        case .voiceReply(let cascadeId):
            activeApprovalSheet = nil
            openVoiceInput(for: cascadeId)
        case .session(let cascadeId):
            activeApprovalSheet = nil
            voice.cancel()
            navigationPath = [.chat(cascadeId: cascadeId)]
            requestRefreshFromPhone(userInitiated: false, focusCascadeId: cascadeId)
        case .approval(let cascadeId):
            voice.cancel()
            if let cascadeId {
                if let matching = snapshot.sessions.first(where: { $0.cascadeId == cascadeId })?.pendingApproval
                    ?? (snapshot.activeApproval?.cascadeId == cascadeId ? snapshot.activeApproval : nil) {
                    navigationPath = [.chat(cascadeId: cascadeId)]
                    activeApprovalSheet = matching
                } else {
                    // Target approval may not have synced yet or was already resolved on iPhone:
                    // open the target conversation directly instead of showing another session's approval.
                    activeApprovalSheet = nil
                    navigationPath = [.chat(cascadeId: cascadeId)]
                    requestRefreshFromPhone(userInitiated: false, focusCascadeId: cascadeId)
                }
            } else if let active = snapshot.activeApproval
                        ?? snapshot.sessions.first(where: { $0.pendingApproval != nil })?.pendingApproval {
                activeApprovalSheet = active
            } else {
                navigationPath = []
                showToast(PocketIonWords.nothingToApprove(language))
            }
        }
    }

    /// Fallback when watchOS launches the companion app from a Live Activity via
    /// `NSUserActivityTypeLiveActivity` without delivering a specific `widgetURL`.
    public func handleLiveActivityContinuation() {
        if navigationPath.isEmpty && activeApprovalSheet == nil {
            let route = snapshot.liveActivityFallbackRoute()
            if route != .home {
                handleDeepLinkRoute(route)
                return
            }
        }
        requestRefreshFromPhone(userInitiated: false, focusCascadeId: focusedCascadeId)
    }

    /// Opens the conversation and sends a quick text reply submitted from a watchOS notification action.
    public func handleNotificationReply(cascadeId: String, text: String) {
        let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else {
            handleDeepLinkRoute(cascadeId.isEmpty ? .newVoiceTask : .voiceReply(cascadeId: cascadeId))
            return
        }
        activeApprovalSheet = nil
        voice.cancel()
        if cascadeId.isEmpty {
            navigationPath = []
            send(trimmed, to: newTaskTarget)
        } else {
            navigationPath = [.chat(cascadeId: cascadeId)]
            let question = session(for: cascadeId)?.question
            let target: WatchVoiceTarget = question.map {
                .answer(cascadeId: cascadeId, requestId: $0.requestId)
            } ?? .reply(cascadeId: cascadeId)
            send(trimmed, to: target)
            requestRefreshFromPhone(userInitiated: false, focusCascadeId: cascadeId)
        }
    }

    // MARK: - Unified Link State, Initial Sync & Morphing Home Control

    /// True once the Watch has received a snapshot from iPhone with at least one host.
    public var canStartVoiceTask: Bool {
        snapshot.canStartVoiceTask(hasSyncedFromPhone: hasSyncedFromPhone)
    }

    public var homeHostKey: String {
        snapshot.isShowingAllHosts ? "all" : snapshot.activeDeviceId
    }

    private func refreshInitialSyncRunningState() {
        let next = initialSyncState.evaluate(
            hasSyncedFromPhone: hasSyncedFromPhone,
            isVerificationMode: isVerificationMode,
            hasLinkOverride: verifyLinkStateOverride != nil,
            isActivationInFlight: isWatchSessionActivationInFlight,
            isRefreshingFromPhone: isRefreshingFromPhone,
            isColdWakeRetryPending: isColdWakeRetryPending
        )
        isInitialSyncRunning = next
        initialSyncHoldTask?.cancel()
        initialSyncHoldTask = nil
        if next,
           !isWatchSessionActivationInFlight,
           !isRefreshingFromPhone,
           !isColdWakeRetryPending,
           let remaining = initialSyncState.remainingHoldDuration(),
           remaining > 0 {
            initialSyncHoldTask = Task { @MainActor [weak self] in
                try? await Task.sleep(for: .seconds(remaining))
                guard !Task.isCancelled, let self else { return }
                self.refreshInitialSyncRunningState()
            }
        }
    }

    public func syncHomeHostControlState() {
        guard canStartVoiceTask else { return }
        hostControlState.syncHostState(
            hostKey: homeHostKey,
            isLinkBroken: !homeLinkState.isOk
        )
        scheduleHostControlSettleIfNeeded()
    }

    public func scheduleHostControlSettleIfNeeded() {
        hostControlSettleTask?.cancel()
        hostControlSettleTask = nil
        guard let delay = hostControlState.remainingTimeUntilSettle() else { return }
        hostControlSettleTask = Task { @MainActor [weak self] in
            if delay > 0 {
                try? await Task.sleep(for: .seconds(delay))
            }
            guard !Task.isCancelled, let self else { return }
            self.hostControlState.settleIfDue()
        }
    }

    /// Pushes `destination` unless it is already the top route so rapid double-taps never stack duplicate pages.
    public func pushDestination(_ destination: WatchNavigationDestination) {
        guard navigationPath.last != destination else { return }
        navigationPath.append(destination)
    }

    public func handleHomeLeftControlTap(
        isVoiceOverRunning: Bool,
        isInMiddleStrip: Bool = false
    ) {
        let action = hostControlState.handleLeftTap(
            hostCount: snapshot.concreteDevices.count,
            isVoiceOverRunning: isVoiceOverRunning,
            isInMiddleStrip: isInMiddleStrip
        )
        switch action {
        case .expand:
            scheduleHostControlSettleIfNeeded()
        case .fold:
            hostControlSettleTask?.cancel()
            hostControlSettleTask = nil
        case .openDevices:
            pushDestination(.devices)
        case .ignore:
            break
        }
    }

    /// Home calls this when the name itself comes on screen, not when it is asked to.
    public func recordHostNameShown(_ name: String) {
        guard isVerificationMode else { return }
        verificationHostNameLog.append(name)
    }

    public func setHomeControlPointerDown(_ down: Bool) {
        let settled = hostControlState.setPointerDown(down)
        if settled {
            hostControlSettleTask?.cancel()
            hostControlSettleTask = nil
        } else if !down {
            scheduleHostControlSettleIfNeeded()
        }
    }

    public func shouldIgnoreHomeMiddleStripTouch() -> Bool {
        hostControlState.shouldIgnoreMiddleStripTouch()
    }

    /// Effective Watch <-> iPhone <-> internet <-> active host link state driving `W01` top chip & `W02`.
    public var homeLinkState: WatchLinkState {
        if let override = verifyLinkStateOverride {
            return override
        }
        let reachable = isVerificationMode ? true : isPhoneReachable
        let hostOnline = snapshot.isShowingAllHosts
            ? snapshot.concreteDevices.contains(where: \.isOnline)
            : snapshot.activeDeviceOnline
        let hostName = snapshot.isShowingAllHosts
            ? PocketIonWords.allComputers(language)
            : snapshot.activeDeviceName
        return WatchLinkState.resolve(
            isPhoneReachable: reachable,
            phoneOnline: hasSyncedFromPhone ? snapshot.phoneOnline : true,
            hostOnline: hostOnline,
            hostName: hostName,
            needsSignIn: snapshot.needsSignIn
        )
    }

    /// Link state for a specific session (when MacBook is offline, Cloud sessions stay `.ok`).
    public func linkState(for session: WatchSessionSnapshot?) -> WatchLinkState {
        if let override = verifyLinkStateOverride {
            if case .hostOffline = override, session?.isCloud == true {
                return .ok
            }
            return override
        }
        let reachable = isVerificationMode ? true : isPhoneReachable
        let hostOnline = session?.isHostOnline(in: snapshot) ?? snapshot.activeDeviceOnline
        let hostName = session?.hostName ?? snapshot.activeDeviceName
        return WatchLinkState.resolve(
            isPhoneReachable: reachable,
            phoneOnline: hasSyncedFromPhone ? snapshot.phoneOnline : true,
            hostOnline: hostOnline,
            hostName: hostName,
            needsSignIn: session?.needsSignIn(in: snapshot) ?? snapshot.needsSignIn
        )
    }

    /// Link state for a pending approval (`W08`).
    public func linkState(for approval: WatchPendingApproval) -> WatchLinkState {
        linkState(for: session(for: approval.cascadeId))
    }

    /// Sessions displayed on `W01_SESSIONS`, filtered by the active host (unless All hosts is active)
    /// and merging locally queued Watch-originated new tasks at the top.
    public var displayedSessions: [WatchSessionSnapshot] {
        // While the chosen computer is offline, what goes on elsewhere stays in reach.
        let isChosenOffline = !snapshot.isShowingAllHosts && !snapshot.activeDeviceOnline
        var result = snapshot.sessions.filter { session in
            session.belongsToActiveHost(in: snapshot)
                || (isChosenOffline && session.isHostOnline(in: snapshot) && [.running, .waitingApproval].contains(session.status))
        }
        // What was said and hasn't arrived is on Home too, when its conversation isn't.
        for message in queuedMessages.sorted(by: { $0.createdAt < $1.createdAt })
        where !result.contains(where: { $0.cascadeId == message.cascadeId }) {
            let known = message.isNewTask ? nil : knownSession(message.cascadeId)
            result.insert(known ?? standIn(for: message), at: 0)
        }
        return result
    }

    private func standIn(for message: WatchLocalQueuedMessage) -> WatchSessionSnapshot {
        let device = snapshot.devices.first { $0.id == message.deviceId }
        let nameless = message.isNewTask ? PocketIonWords.newTask(language) : PocketIonWords.conversation(language)
        return WatchSessionSnapshot(
            cascadeId: message.cascadeId,
            title: message.title.isEmpty ? nameless : message.title,
            status: message.stage == .notSent ? .error : .idle,
            isCloud: (device?.kind ?? snapshot.activeDeviceKind) == .cloud,
            currentStepIndex: 0,
            totalSteps: 1,
            statusSubtitle: "",
            hostId: message.deviceId ?? snapshot.activeDeviceId,
            hostName: device?.name ?? snapshot.activeDeviceName,
            hostOnline: device?.isOnline ?? snapshot.activeDeviceOnline,
            recentMessages: message.isNewTask ? [message.bubble(language)] : []
        )
    }

    private func knownSession(_ cascadeId: String) -> WatchSessionSnapshot? {
        snapshot.sessions.first { $0.cascadeId == cascadeId } ?? guestSessions[cascadeId]
    }

    /// True while any Watch-originated voice recording or new task is still transcribing or starting.
    public var hasInFlightQueuedMessages: Bool {
        queuedMessages.contains { $0.stage == .transcribing || $0.stage == .starting }
    }

    /// Queued or failed Watch message associated with `cascadeId` (for `W01` row subtitle & `W03` bubble).
    public func localQueuedMessages(for cascadeId: String) -> [WatchLocalQueuedMessage] {
        queuedMessages.filter { $0.cascadeId == cascadeId }
    }

    /// Chat bubbles rendered in `W03_CHAT_STREAM`, merging locally queued/failed Watch replies cleanly.
    public func displayedMessages(for session: WatchSessionSnapshot) -> [WatchChatBubbleItem] {
        var messages = transcripts[session.cascadeId]?.displayMessages(preview: session.recentMessages)
            ?? session.recentMessages
        let existingCommandIds = Set(messages.compactMap(\.commandId))
        let locals = localQueuedMessages(for: session.cascadeId)
        for item in locals where !existingCommandIds.contains(item.commandId) {
            // The iPhone may tell of the same one. Only this one can be sent again from here.
            let bubble = item.bubble(language)
            messages.removeAll { $0.isWaitingToBeSent && $0.commandId == nil && $0.text == bubble.text }
            messages.append(bubble)
        }
        return messages
    }

    public func session(for cascadeId: String) -> WatchSessionSnapshot? {
        knownSession(cascadeId) ?? displayedSessions.first { $0.cascadeId == cascadeId }
    }

    public func isLoadingSessionDetail(for cascadeId: String) -> Bool {
        loadingDetailCascadeIds.contains(cascadeId)
    }

    /// Loads the latest messages, walkthrough and changes from iPhone when a conversation is opened.
    /// List rows only carry a short preview, which stays on screen until this arrives. A conversation that isn't
    /// in the list is asked for as well.
    public func requestSessionDetailIfNeeded(for cascadeId: String, force: Bool = false) {
        guard !cascadeId.isEmpty else { return }
        let existing = session(for: cascadeId)
        guard !isVerificationMode || existing == nil else { return }
        if !force && existing?.hasHydratedDetails == true && transcripts[cascadeId] != nil {
            return
        }
        guard canReachPhone else { return }
        guard !loadingDetailCascadeIds.contains(cascadeId) else { return }

        let nextGen = (detailFetchGenerationByCascadeId[cascadeId] ?? 0) &+ 1
        detailFetchGenerationByCascadeId[cascadeId] = nextGen
        loadingDetailCascadeIds.insert(cascadeId)

        Task { @MainActor [weak self] in
            guard let self else { return }
            var (ack, failure) = await self.fetchSessionDetail(cascadeId)
            // Nothing can be read meanwhile when the conversation is unknown, so the answer comes sooner.
            let delays = existing == nil ? Self.detailRetryDelays.prefix(1) : Self.detailRetryDelays[...]
            for delay in delays where failure?.allowsAutomaticRetry == true {
                try? await Task.sleep(for: delay)
                guard self.canReachPhone, self.detailFetchGenerationByCascadeId[cascadeId] == nextGen else { break }
                (ack, failure) = await self.fetchSessionDetail(cascadeId)
            }
            guard self.detailFetchGenerationByCascadeId[cascadeId] == nextGen else { return }
            self.loadingDetailCascadeIds.remove(cascadeId)
            self.detailFailureByCascadeId[cascadeId] = failure
            if let detail = ack.sessionDetail {
                if self.transcripts[cascadeId] == nil { await self.waitForScrollToStop() }
                self.applyHydratedSessionDetail(detail)
            }
        }
    }

    // MARK: - User Actions (Optimistic Local Update + WatchConnectivity Dispatch)

    public func selectDevice(_ device: WatchDeviceSnapshot) {
        if !isVerificationMode && homeLinkState.isPhoneLevelBreak {
            showToast(homeLinkState.shortWords(language) ?? PocketIonWords.noIPhone(language))
            return
        }
        guard device.isOnline else {
            showToast(PocketIonWords.isOffline(device.name, language))
            return
        }
        snapshot.showsAllHosts = false
        snapshot.activeDeviceId = device.id
        snapshot.activeDeviceName = device.name
        snapshot.activeDeviceKind = device.kind
        snapshot.activeDeviceOnline = device.isOnline
        lastUsedOnlineDeviceId = device.id
        for idx in snapshot.devices.indices {
            snapshot.devices[idx].isSelected = (snapshot.devices[idx].id == device.id)
        }
        persistCachedSnapshot()
        let command = WatchRemoteCommand(kind: .selectDevice, deviceId: device.id)
        if !isVerificationMode {
            deviceSwitchGeneration &+= 1
            let expectedGen = deviceSwitchGeneration
            Task { @MainActor [weak self] in
                guard let self else { return }
                let ack = await self.sendLiveCommandWithReply(command)
                guard self.deviceSwitchGeneration == expectedGen else { return }
                if let updated = ack.updatedSnapshot {
                    self.applyReceivedSnapshot(updated)
                }
            }
        } else {
            sendCommand(command)
        }
        hostControlState.recordHostPickedOnWatch(hostKey: device.id)
        scheduleHostControlSettleIfNeeded()
        if !navigationPath.isEmpty {
            navigationPath.removeLast()
        }
    }

    public func selectAllHosts() {
        if !isVerificationMode && homeLinkState.isPhoneLevelBreak {
            showToast(homeLinkState.shortWords(language) ?? PocketIonWords.noIPhone(language))
            return
        }
        snapshot.showsAllHosts = true
        for idx in snapshot.devices.indices {
            snapshot.devices[idx].isSelected = (snapshot.devices[idx].kind == .allHosts || snapshot.devices[idx].id == "all")
        }
        persistCachedSnapshot()
        let command = WatchRemoteCommand(kind: .selectDevice, deviceId: "all")
        if !isVerificationMode {
            deviceSwitchGeneration &+= 1
            let expectedGen = deviceSwitchGeneration
            Task { @MainActor [weak self] in
                guard let self else { return }
                let ack = await self.sendLiveCommandWithReply(command)
                guard self.deviceSwitchGeneration == expectedGen else { return }
                if let updated = ack.updatedSnapshot {
                    self.applyReceivedSnapshot(updated)
                }
            }
        } else {
            sendCommand(command)
        }
        hostControlState.recordHostPickedOnWatch(hostKey: "all")
        scheduleHostControlSettleIfNeeded()
        if !navigationPath.isEmpty {
            navigationPath.removeLast()
        }
    }

    // MARK: - Plan & Changes Actions (Wrist-Unlock Gate). For one request see `WatchAppStore+Approval`.

    /// Approval action (`W04` Proceed on Implementation Plan): requires live path + unlocked Watch on wrist.
    public func proceedPlan(cascadeId: String, artifact: WatchArtifactSummarySnapshot) {
        let link = linkState(for: session(for: cascadeId))
        if !isVerificationMode && link.isBlockedForApproval {
            showToast(link.blockedWords(language) ?? PocketIonWords.needsIPhoneToApprove(language))
            return
        }
        guard !isAuthorizingApproval else { return }
        isAuthorizingApproval = true
        Task { @MainActor [weak self] in
            guard let self else { return }
            let verified = await self.wristAuthorizer.verifyUnlockedOnWrist(
                reason: "Proceed with \(artifact.title)"
            )
            guard verified else {
                self.isAuthorizingApproval = false
                WatchHaptics.failure()
                self.showToast(PocketIonWords.unlockWatch(self.language))
                return
            }

            let command = WatchRemoteCommand(
                kind: .proceedPlan,
                cascadeId: cascadeId,
                artifactPath: artifact.artifactPath,
                wristVerified: true
            )

            if self.isVerificationMode {
                self.isAuthorizingApproval = false
                self.proceededArtifactIds.insert(artifact.id)
                if let idx = self.snapshot.sessions.firstIndex(where: { $0.cascadeId == cascadeId }) {
                    self.snapshot.sessions[idx].status = .running
                    self.snapshot.sessions[idx].statusSubtitle = "Running"
                }
                WatchHaptics.success()
                self.persistCachedSnapshot()
                self.showToast("Proceeding")
                return
            }

            let ack = await self.sendLiveCommandWithReply(command)
            self.isAuthorizingApproval = false
            if let updated = ack.updatedSnapshot {
                self.applyReceivedSnapshot(updated)
            }
            guard ack.accepted else {
                WatchHaptics.failure()
                self.showToast(ack.reason ?? PocketIonWords.notSent(self.language))
                return
            }
            self.proceededArtifactIds.insert(artifact.id)
            if let idx = self.snapshot.sessions.firstIndex(where: { $0.cascadeId == cascadeId }) {
                self.snapshot.sessions[idx].status = .running
                self.snapshot.sessions[idx].statusSubtitle = "Running"
            }
            WatchHaptics.success()
            self.persistCachedSnapshot()
            self.showToast("Proceeding")
        }
    }

    /// Approval action (`W05` Accept all): allowed ONLY when `<= 5` files with zero risk items,
    /// live end-to-end path is up, AND Watch is unlocked on wrist.
    public func acceptAllChanges(for cascadeId: String) {
        if let changes = session(for: cascadeId)?.changes, !changes.canAcceptAllOnWatch {
            openOnPhone(cascadeId: cascadeId, target: .changes)
            return
        }
        let link = linkState(for: session(for: cascadeId))
        if !isVerificationMode && link.isBlockedForApproval {
            showToast(link.blockedWords(language) ?? PocketIonWords.needsIPhoneToApprove(language))
            return
        }
        guard !isAuthorizingApproval else { return }
        isAuthorizingApproval = true
        Task { @MainActor [weak self] in
            guard let self else { return }
            let verified = await self.wristAuthorizer.verifyUnlockedOnWrist(
                reason: "Accept all file changes"
            )
            guard verified else {
                self.isAuthorizingApproval = false
                WatchHaptics.failure()
                self.showToast(PocketIonWords.unlockWatch(self.language))
                return
            }

            let command = WatchRemoteCommand(
                kind: .acceptAllChanges,
                cascadeId: cascadeId,
                wristVerified: true
            )

            if self.isVerificationMode {
                self.isAuthorizingApproval = false
                self.acceptedChangesCascadeIds.insert(cascadeId)
                if let idx = self.snapshot.sessions.firstIndex(where: { $0.cascadeId == cascadeId }) {
                    self.snapshot.sessions[idx].status = .done
                    self.snapshot.sessions[idx].statusSubtitle = "Done"
                }
                WatchHaptics.success()
                self.persistCachedSnapshot()
                self.showToast("Accepted all")
                return
            }

            let ack = await self.sendLiveCommandWithReply(command)
            self.isAuthorizingApproval = false
            if let updated = ack.updatedSnapshot {
                self.applyReceivedSnapshot(updated)
            }
            guard ack.accepted else {
                WatchHaptics.failure()
                self.showToast(ack.reason ?? PocketIonWords.notSent(self.language))
                return
            }
            self.acceptedChangesCascadeIds.insert(cascadeId)
            if let idx = self.snapshot.sessions.firstIndex(where: { $0.cascadeId == cascadeId }) {
                self.snapshot.sessions[idx].status = .done
                self.snapshot.sessions[idx].statusSubtitle = "Done"
            }
            WatchHaptics.success()
            self.persistCachedSnapshot()
            self.showToast("Accepted all")
        }
    }

    public func openOnPhone(cascadeId: String, target: WatchPhoneHandoffTarget) {
        let isSent = continueOnPhone(cascadeId: cascadeId, target: target)
        showToast(isSent ? PocketIonWords.onIPhoneOrMac(language) : PocketIonWords.bringIPhoneNearby(language))
    }

    /// Returns whether the iPhone could be reached. Without it nothing is sent: it would open much later, out of the blue.
    @discardableResult
    func continueOnPhone(cascadeId: String, target: WatchPhoneHandoffTarget, path: String? = nil) -> Bool {
        advertiseHandoff(cascadeId: cascadeId, target: target)
        guard canReachPhone else { return false }
        return sendCommand(
            WatchRemoteCommand(kind: .openOnPhone, cascadeId: cascadeId, artifactPath: path, handoffTarget: target)
        )
    }

    /// Currently focused session ID on Watch (active chat/artifact/changes screen or approval sheet),
    /// sent with `.requestRefresh` so iPhone tail-syncs its latest steps immediately.
    public var focusedCascadeId: String? {
        if let approvalId = activeApprovalSheet?.cascadeId, !approvalId.isEmpty {
            return approvalId
        }
        for destination in navigationPath.reversed() {
            switch destination {
            case .chat(let cascadeId), .artifact(let cascadeId), .changes(let cascadeId):
                if !cascadeId.isEmpty {
                    return cascadeId
                }
            case .devices:
                continue
            }
        }
        return nil
    }

    /// The wrist went down or something covers the app. Stops asking iPhone for news. What was said so far is kept.
    public func handleWatchSceneDidResignActive() {
        isSceneActive = false
        voice.interrupt()
        stopSayingStatus()
        foregroundRefreshTask?.cancel()
        foregroundRefreshTask = nil
        refreshWatchdogTask?.cancel()
        refreshWatchdogTask = nil
        if isRefreshingFromPhone {
            refreshRequestGeneration &+= 1
            isRefreshingFromPhone = false
            refreshInitialSyncRunningState()
        }
    }

    /// The app is about to be suspended, so nothing may be left waiting.
    public func handleWatchSceneDidEnterBackground() {
        handleWatchSceneDidResignActive()
        finishWaitingComplicationReload()
    }

    /// A waiting redraw would not run while the app is suspended.
    private func finishWaitingComplicationReload() {
        guard complicationReloadTask != nil else { return }
        reloadStatusComplication()
    }

    #if canImport(WatchConnectivity) && os(watchOS)
    private nonisolated static func decodeReceivedApplicationContextOffMain(
        deduplicator: WatchContextDecodeDeduplicator,
        telemetry: WatchTelemetryRecorder
    ) -> WatchCompanionSnapshot? {
        guard WCSession.isSupported() else { return nil }
        let session = WCSession.default
        guard session.activationState == .activated else { return nil }
        switch deduplicator.decodeIfChanged(session.receivedApplicationContext) {
        case .empty:
            return nil
        case .unchanged:
            telemetry.recordContextDecodeSkipped()
            return nil
        case .decoded(let decoded, let byteCount, let decodeMs):
            telemetry.recordContextDecode(byteCount: byteCount, durationMs: decodeMs)
            return decoded
        }
    }

    private func scheduleReceivedContextCheckOffMain() {
        let deduplicator = self.contextDeduplicator
        let telemetry = self.telemetry
        Self.transportQueue.async { [weak self] in
            guard let existing = Self.decodeReceivedApplicationContextOffMain(
                deduplicator: deduplicator,
                telemetry: telemetry
            ) else { return }
            Task { @MainActor [weak self] in
                guard let self else { return }
                if !self.hasSyncedFromPhone || existing.generatedAt > self.snapshot.generatedAt || !existing.contentEquals(self.snapshot) {
                    self.applyReceivedSnapshot(existing)
                }
            }
        }
    }
    #endif

    /// watchOS woke the app to hand over what iPhone sent, and may suspend it as soon as this returns.
    /// Waits until everything has arrived and is saved, so the watch face shows it.
    public func finishBackgroundDelivery() async {
        guard !isVerificationMode else { return }
        telemetry.recordBackgroundWake()
        #if canImport(WatchConnectivity) && os(watchOS)
        let deduplicator = self.contextDeduplicator
        let telemetry = self.telemetry
        let longestWait = Self.longestBackgroundDelivery
        let latest: WatchCompanionSnapshot? = await Task.detached(priority: .utility) {
            guard WCSession.isSupported() else { return nil }
            let session = WCSession.default
            let deadline = ContinuousClock.now + longestWait
            while session.activationState != .activated || session.hasContentPending, ContinuousClock.now < deadline {
                guard (try? await Task.sleep(for: .milliseconds(100))) != nil else { break }
            }
            return Self.decodeReceivedApplicationContextOffMain(
                deduplicator: deduplicator,
                telemetry: telemetry
            )
        }.value
        if let latest, !hasSyncedFromPhone || latest.generatedAt > snapshot.generatedAt {
            applyReceivedSnapshot(latest)
        }
        #endif
        if !isSceneActive { finishWaitingComplicationReload() }
        await snapshotPersistTask?.value
        await queuedMessagesWriter.drainAll()
    }

    /// Re-checks `WCSession` state and cached applicationContext whenever the Watch app becomes active
    /// (e.g. wrist raise / returning from background) so stale `isReachable == false` states self-heal immediately,
    /// and starts asking iPhone for news (`WatchForegroundPolling`).
    public func handleWatchSceneDidBecomeActive() {
        guard !isVerificationMode else { return }
        isSceneActive = true
        telemetry.recordPowerSample(sampleWatchPowerState())
        startWaitingVoice()
        markOpenConversationRead()
        startForegroundRefreshLoopIfNeeded()
        #if canImport(WatchConnectivity) && os(watchOS)
        guard WCSession.isSupported() else { return }
        let session = WCSession.default
        if session.delegate == nil {
            let proxy = sessionDelegateProxy ?? WatchSessionDelegateProxy(store: self)
            self.sessionDelegateProxy = proxy
            session.delegate = proxy
        }
        guard session.activationState == .activated else {
            isWatchSessionActivationInFlight = true
            isPhoneReachable = WatchSyncDeliveryPolicy.resolveEffectivePhoneReachable(
                sessionReachable: false,
                isCompanionAppInstalled: isCompanionAppInstalled,
                needsUnlockAfterReboot: phoneNeedsUnlockAfterReboot,
                lastLiveContactAt: lastLivePhoneContactAt,
                isVerificationProbePending: true,
                hasConfirmedUnreachable: hasConfirmedPhoneUnreachable
            )
            refreshInitialSyncRunningState()
            session.activate()
            return
        }
        let shouldAutoRefresh = Date().timeIntervalSince(lastAutoRefreshAt) >= 1.5
            || (!session.isReachable && !isPhoneReachable && !isRefreshingFromPhone)
        syncWatchSessionFlags(
            activated: true,
            reachable: session.isReachable,
            companionInstalled: session.isCompanionAppInstalled,
            needsUnlockAfterReboot: session.iOSDeviceNeedsUnlockAfterRebootForReachability,
            expectingProbe: shouldAutoRefresh && !session.isReachable
        )
        scheduleReceivedContextCheckOffMain()
        resumeOrphanedTranscriptions()
        if shouldAutoRefresh {
            lastAutoRefreshAt = Date()
            requestRefreshFromPhone(
                userInitiated: false,
                focusCascadeId: focusedCascadeId,
                allowUnreachableProbe: true,
                ignoreProbeCooldown: true
            )
        }
        #endif
    }

    private func startForegroundRefreshLoopIfNeeded() {
        foregroundRefreshTask?.cancel()
        guard !isVerificationMode, isSceneActive else {
            foregroundRefreshTask = nil
            return
        }
        let deduplicator = self.contextDeduplicator
        let telemetry = self.telemetry
        // Run the polling/heartbeat timer, WCSession status check, and receivedApplicationContext
        // deduplication/decoding off the main thread; hop to MainActor only for minimal state mutations.
        foregroundRefreshTask = Task.detached(priority: .utility) { [weak self] in
            while !Task.isCancelled {
                try? await Task.sleep(for: .seconds(WatchForegroundPolling.tick))
                guard !Task.isCancelled else { break }

                let sampledFlags: (reachable: Bool, companionInstalled: Bool, needsUnlock: Bool)?
                let decodedContext: WatchCompanionSnapshot?
                #if canImport(WatchConnectivity) && os(watchOS)
                if WCSession.isSupported(), WCSession.default.activationState == .activated {
                    let session = WCSession.default
                    sampledFlags = (
                        reachable: session.isReachable,
                        companionInstalled: session.isCompanionAppInstalled,
                        needsUnlock: session.iOSDeviceNeedsUnlockAfterRebootForReachability
                    )
                    decodedContext = Self.decodeReceivedApplicationContextOffMain(
                        deduplicator: deduplicator,
                        telemetry: telemetry
                    )
                } else {
                    sampledFlags = nil
                    decodedContext = nil
                }
                #else
                sampledFlags = nil
                decodedContext = nil
                #endif

                let shouldContinue = await MainActor.run { [weak self] () -> Bool in
                    guard let self, self.isSceneActive, !self.isVerificationMode else { return false }
                    let powerSample = self.sampleWatchPowerState()
                    telemetry.recordPowerSample(powerSample)

                    var sessionReachable = self.isPhoneReachable
                    if let flags = sampledFlags {
                        sessionReachable = flags.reachable
                        let effectiveReachable = WatchSyncDeliveryPolicy.resolveEffectivePhoneReachable(
                            sessionReachable: flags.reachable,
                            isCompanionAppInstalled: flags.companionInstalled,
                            needsUnlockAfterReboot: flags.needsUnlock,
                            lastLiveContactAt: self.lastLivePhoneContactAt,
                            isVerificationProbePending: self.isRefreshingFromPhone || self.isWatchSessionActivationInFlight,
                            hasConfirmedUnreachable: self.hasConfirmedPhoneUnreachable
                        )
                        if effectiveReachable != self.isPhoneReachable
                            || flags.companionInstalled != self.isCompanionAppInstalled
                            || flags.needsUnlock != self.phoneNeedsUnlockAfterReboot {
                            self.syncWatchSessionFlags(
                                activated: true,
                                reachable: flags.reachable,
                                companionInstalled: flags.companionInstalled,
                                needsUnlockAfterReboot: flags.needsUnlock
                            )
                        }
                    }
                    if let existing = decodedContext,
                       !self.hasSyncedFromPhone || existing.generatedAt > self.snapshot.generatedAt {
                        self.applyReceivedSnapshot(existing)
                    }

                    guard !self.isRefreshingFromPhone,
                          !self.isAuthorizingApproval,
                          !self.voice.isSpeaking else {
                        return true
                    }
                    if !self.isPhoneReachable {
                        if WatchSyncDeliveryPolicy.shouldProbeWhenUnreachable(
                            isCompanionAppInstalled: self.isCompanionAppInstalled,
                            needsUnlockAfterReboot: self.phoneNeedsUnlockAfterReboot,
                            lastProbeAt: self.lastUnreachableProbeAt,
                            hasSyncedFromPhone: self.hasSyncedFromPhone,
                            hasConfirmedCompanionMissing: self.hasConfirmedCompanionMissing
                        ) {
                            self.requestRefreshFromPhone(
                                userInitiated: false,
                                focusCascadeId: self.focusedCascadeId,
                                allowUnreachableProbe: true
                            )
                        }
                        return true
                    }
                    #if canImport(WatchConnectivity) && os(watchOS)
                    if WatchSyncDeliveryPolicy.shouldRenewLiveContactProbe(
                        sessionReachable: sessionReachable,
                        needsUnlockAfterReboot: self.phoneNeedsUnlockAfterReboot,
                        lastLiveContactAt: self.lastLivePhoneContactAt,
                        lastProbeAt: self.lastUnreachableProbeAt
                    ) {
                        self.requestRefreshFromPhone(
                            userInitiated: false,
                            focusCascadeId: self.focusedCascadeId,
                            allowUnreachableProbe: true
                        )
                        return true
                    }
                    #endif
                    let openChatStatus = self.focusedCascadeId.map { self.session(for: $0)?.status ?? .idle }
                    let polling = WatchForegroundPolling(
                        openChatStatus: openChatStatus,
                        hasActiveWork: self.snapshot.hasActiveWork,
                        hasSyncedFromPhone: self.hasSyncedFromPhone,
                        hasInFlightLocalMessages: self.hasInFlightQueuedMessages
                    )
                    guard polling.isDue(
                        lastRequestAt: self.lastRefreshRequestedAt,
                        lastSnapshotAt: self.lastSnapshotAppliedAt,
                        now: Date(),
                        isLowPowerMode: powerSample.isLowPowerMode,
                        isThermalThrottled: powerSample.isThermalThrottled
                    ) else { return true }
                    self.requestRefreshFromPhone(userInitiated: false, focusCascadeId: self.focusedCascadeId)
                    return true
                }
                if !shouldContinue { break }
            }
        }
    }

    public func requestRefreshFromPhone(
        userInitiated: Bool = false,
        allowColdWakeRetry: Bool = true,
        focusCascadeId: String? = nil,
        allowUnreachableProbe: Bool = false,
        ignoreProbeCooldown: Bool = false
    ) {
        guard !isVerificationMode else { return }
        refreshRetryTask?.cancel()
        refreshRetryTask = nil
        isColdWakeRetryPending = false

        #if canImport(WatchConnectivity) && os(watchOS)
        guard WCSession.isSupported() else {
            refreshInitialSyncRunningState()
            return
        }
        let session = WCSession.default
        if session.activationState != .activated {
            if session.delegate == nil {
                let proxy = sessionDelegateProxy ?? WatchSessionDelegateProxy(store: self)
                self.sessionDelegateProxy = proxy
                session.delegate = proxy
            }
            isWatchSessionActivationInFlight = true
            isPhoneReachable = WatchSyncDeliveryPolicy.resolveEffectivePhoneReachable(
                sessionReachable: false,
                isCompanionAppInstalled: isCompanionAppInstalled,
                needsUnlockAfterReboot: phoneNeedsUnlockAfterReboot,
                lastLiveContactAt: lastLivePhoneContactAt,
                isVerificationProbePending: true,
                hasConfirmedUnreachable: hasConfirmedPhoneUnreachable
            )
            refreshInitialSyncRunningState()
            session.activate()
            if userInitiated && hasSyncedFromPhone {
                showToast(PocketIonWords.syncing(language))
            }
            return
        }

        // Pick up any background applicationContext snapshot off the main thread.
        scheduleReceivedContextCheckOffMain()

        let companionInstalled = session.isCompanionAppInstalled
        let needsUnlock = session.iOSDeviceNeedsUnlockAfterRebootForReachability
        let sessionReachable = session.isReachable
        let effectiveReachable = WatchSyncDeliveryPolicy.resolveEffectivePhoneReachable(
            sessionReachable: sessionReachable,
            isCompanionAppInstalled: companionInstalled,
            needsUnlockAfterReboot: needsUnlock,
            lastLiveContactAt: lastLivePhoneContactAt,
            isVerificationProbePending: isRefreshingFromPhone || isWatchSessionActivationInFlight,
            hasConfirmedUnreachable: hasConfirmedPhoneUnreachable
        )
        let canProbe = allowUnreachableProbe
            && !sessionReachable
            && !userInitiated
            && WatchSyncDeliveryPolicy.shouldProbeWhenUnreachable(
                isCompanionAppInstalled: companionInstalled,
                needsUnlockAfterReboot: needsUnlock,
                lastProbeAt: lastUnreachableProbeAt,
                hasSyncedFromPhone: hasSyncedFromPhone,
                hasConfirmedCompanionMissing: hasConfirmedCompanionMissing,
                ignoreCooldown: ignoreProbeCooldown
            )
        let decision = WatchSyncDeliveryPolicy.decideWatchRefresh(
            isReachable: effectiveReachable,
            isCompanionAppInstalled: companionInstalled,
            hasSyncedFromPhone: hasSyncedFromPhone,
            userInitiated: userInitiated,
            allowUnreachableProbe: canProbe,
            hasConfirmedCompanionMissing: hasConfirmedCompanionMissing
        )
        guard decision.shouldAttemptLiveMessage else {
            isRefreshingFromPhone = false
            syncWatchSessionFlags(
                activated: true,
                reachable: sessionReachable,
                companionInstalled: companionInstalled,
                needsUnlockAfterReboot: needsUnlock
            )
            #if canImport(os)
            if userInitiated || !hasSyncedFromPhone {
                let companionId = (Bundle.main.object(forInfoDictionaryKey: "WKCompanionAppBundleIdentifier") as? String) ?? "unknown"
                Self.logger.info(
                    "Watch refresh skipped: iPhone unreachable (companionId=\(companionId, privacy: .public), companionInstalled=\(companionInstalled, privacy: .public), needsUnlock=\(needsUnlock, privacy: .public), userInitiated=\(userInitiated, privacy: .public))"
                )
            }
            #endif
            if userInitiated {
                showToast(PocketIonWords.noIPhone(language))
            }
            return
        }
        if !sessionReachable {
            lastUnreachableProbeAt = Date()
        }

        let effectiveFocusId = focusCascadeId ?? focusedCascadeId
        let knownDetailStamp = effectiveFocusId.flatMap { detailStamps[$0] }
        let powerSample = sampleWatchPowerState()
        let piggybackedTelemetry = telemetry.takePiggybackSnapshotIfDue(powerState: powerSample)
        let command = WatchRemoteCommand(
            kind: .requestRefresh,
            cascadeId: effectiveFocusId,
            knownDetailStamp: knownDetailStamp,
            watchTelemetry: piggybackedTelemetry
        )
        let shouldQueueFallback = decision.shouldQueueUserInfoFallbackOnFailure
        refreshRequestGeneration &+= 1
        let requestGen = refreshRequestGeneration
        refreshWatchdogTask?.cancel()
        isRefreshingFromPhone = true
        lastRefreshRequestedAt = Date()
        refreshWatchdogTask = Task { @MainActor [weak self] in
            try? await Task.sleep(for: .seconds(WatchSyncDeliveryPolicy.refreshRequestTimeoutInterval))
            guard !Task.isCancelled, let self, self.refreshRequestGeneration == requestGen else { return }
            self.refreshWatchdogTask = nil
            if self.isRefreshingFromPhone {
                self.isRefreshingFromPhone = false
                self.refreshInitialSyncRunningState()
            }
        }
        syncWatchSessionFlags(
            activated: true,
            reachable: sessionReachable,
            companionInstalled: companionInstalled,
            needsUnlockAfterReboot: needsUnlock
        )
        if userInitiated && hasSyncedFromPhone {
            showToast(snapshot.phoneOnline ? PocketIonWords.syncing(language) : PocketIonWords.iPhoneNoNetwork(language))
        }

        let telemetry = self.telemetry
        let deduplicator = self.contextDeduplicator
        let isUnreachableProbe = !sessionReachable
        // Encode command JSON and dispatch WCSession XPC off the main thread.
        Self.transportQueue.async { [weak self] in
            guard let data = WatchConnectivityCodec.encodeCommand(command) else {
                Task { @MainActor [weak self] in
                    guard let self, self.refreshRequestGeneration == requestGen else { return }
                    self.refreshWatchdogTask?.cancel()
                    self.refreshWatchdogTask = nil
                    self.isRefreshingFromPhone = false
                    self.refreshInitialSyncRunningState()
                }
                return
            }
            let payload: [String: Any] = [WatchConnectivityCodec.commandKey: data]
            telemetry.recordRefreshDispatched(isUnreachableProbe: isUnreachableProbe)
            let signpost = WatchPerfSignpost.begin(WatchPerfSignpost.watchSyncRefresh)
            let startedAt = ContinuousClock.now

            // Always send with a `replyHandler` so watchOS keeps the iPhone companion wake-up alive
            // and immediately returns the current projected snapshot without waiting on a slow Relay refresh.
            WCSession.default.sendMessageNonisolated(
                payload,
                replyHandler: { [weak self] reply in
                    WatchPerfSignpost.end(WatchPerfSignpost.watchSyncRefresh, signpost)
                    let elapsed = startedAt.duration(to: .now)
                    let rttMs = max(0, Int(elapsed.components.seconds * 1000) + Int(elapsed.components.attoseconds / 1_000_000_000_000_000))
                    telemetry.recordRefreshCompleted(rttMs: rttMs)
                    let decodeStart = ContinuousClock.now
                    let ack = WatchConnectivityCodec.decodeCommandAckPayload(reply)
                    let decodeElapsed = decodeStart.duration(to: .now)
                    let decodeMs = max(0, Int(decodeElapsed.components.seconds * 1000) + Int(decodeElapsed.components.attoseconds / 1_000_000_000_000_000))
                    let replyBytes = (reply[WatchConnectivityCodec.commandAckKey] as? Data)?.count
                    if ack.updatedSnapshot != nil {
                        telemetry.recordSnapshotDecoded(byteCount: replyBytes, durationMs: decodeMs)
                    }
                    Task { @MainActor [weak self] in
                        guard let self else { return }
                        let isCurrent = (self.refreshRequestGeneration == requestGen)
                        if isCurrent {
                            self.refreshWatchdogTask?.cancel()
                            self.refreshWatchdogTask = nil
                            self.isRefreshingFromPhone = false
                        }
                        self.recordLivePhoneContact()
                        if ack.accepted { self.coldWakeRetries = 0 }
                        if let updated = ack.updatedSnapshot {
                            self.applyReceivedSnapshot(updated, refetchesOpenChat: ack.sessionDetail == nil)
                            if let detail = ack.sessionDetail {
                                self.applyHydratedSessionDetail(detail, stamp: ack.detailStamp)
                            }
                        } else if isCurrent && !ack.accepted && allowColdWakeRetry {
                            self.scheduleColdWakeRefreshRetry(focusCascadeId: focusCascadeId)
                        }
                        if isCurrent {
                            self.refreshInitialSyncRunningState()
                        }
                    }
                },
                errorHandler: { [weak self] error in
                    WatchPerfSignpost.end(WatchPerfSignpost.watchSyncRefresh, signpost)
                    telemetry.recordCommandFailed()
                    let nsError = error as NSError
                    let activeSession = WCSession.default
                    let activated = (activeSession.activationState == .activated)
                    let reachable = activeSession.isReachable
                    let companionInstalled = activeSession.isCompanionAppInstalled
                    let needsUnlock = activeSession.iOSDeviceNeedsUnlockAfterRebootForReachability
                    let fallbackContext = Self.decodeReceivedApplicationContextOffMain(
                        deduplicator: deduplicator,
                        telemetry: telemetry
                    )
                    #if canImport(os)
                    Self.logger.error(
                        "Watch requestRefresh failed (domain=\(nsError.domain, privacy: .public), code=\(nsError.code, privacy: .public), reachable=\(reachable, privacy: .public), companionInstalled=\(companionInstalled, privacy: .public), needsUnlock=\(needsUnlock, privacy: .public)): \(nsError.localizedDescription, privacy: .public)"
                    )
                    #endif
                    if shouldQueueFallback && activated && companionInstalled {
                        telemetry.recordUserInfoFallback()
                        Self.enqueueCoalescedRefreshTransfer(commandData: data, on: activeSession)
                    }
                    Task { @MainActor [weak self] in
                        guard let self else { return }
                        if let fallbackContext, (!self.hasSyncedFromPhone || fallbackContext.generatedAt > self.snapshot.generatedAt) {
                            self.applyReceivedSnapshot(fallbackContext)
                        }
                        guard self.refreshRequestGeneration == requestGen else { return }
                        self.refreshWatchdogTask?.cancel()
                        self.refreshWatchdogTask = nil
                        self.isRefreshingFromPhone = false
                        self.syncWatchSessionFlags(
                            activated: activated,
                            reachable: reachable,
                            companionInstalled: companionInstalled,
                            needsUnlockAfterReboot: needsUnlock,
                            invalidateLiveContact: !reachable,
                            confirmUnreachable: !reachable
                        )
                        if fallbackContext == nil && !self.hasSyncedFromPhone && reachable && allowColdWakeRetry {
                            self.scheduleColdWakeRefreshRetry(focusCascadeId: focusCascadeId)
                        } else if fallbackContext == nil && userInitiated {
                            self.showToast(PocketIonWords.noIPhone(self.language))
                        }
                        self.refreshInitialSyncRunningState()
                    }
                }
            )
        }
        #else
        refreshInitialSyncRunningState()
        if userInitiated && hasSyncedFromPhone {
            showToast(homeLinkState.shortWords(language) ?? PocketIonWords.syncing(language))
        }
        #endif
    }

    #if canImport(WatchConnectivity) && os(watchOS)
    /// Queues at most one `.requestRefresh` wake via `transferUserInfo` so iPhone pushes a fresh
    /// snapshot as soon as WatchConnectivity connects, without piling up duplicate refresh transfers.
    private nonisolated static func enqueueCoalescedRefreshTransfer(commandData: Data, on session: WCSession) {
        for transfer in session.outstandingUserInfoTransfers {
            if WatchConnectivityCodec.decodeCommandPayload(transfer.userInfo)?.kind == .requestRefresh {
                transfer.cancel()
            }
        }
        session.transferUserInfo([WatchConnectivityCodec.commandKey: commandData])
    }
    #endif

    /// The iPhone app was just started and has nothing to say yet. What the Watch shows stays until it has.
    private func scheduleColdWakeRefreshRetry(focusCascadeId: String?) {
        guard coldWakeRetries < Self.longestColdWakeInRetries else {
            coldWakeRetries = 0
            return
        }
        coldWakeRetries += 1
        refreshRetryTask?.cancel()
        isColdWakeRetryPending = true
        refreshInitialSyncRunningState()
        refreshRetryTask = Task { @MainActor [weak self] in
            try? await Task.sleep(for: .milliseconds(1200))
            guard !Task.isCancelled, let self else { return }
            self.isColdWakeRetryPending = false
            self.refreshInitialSyncRunningState()
            self.requestRefreshFromPhone(userInitiated: false, focusCascadeId: focusCascadeId)
        }
    }

    func recordLivePhoneContact(now: Date = Date()) {
        lastLivePhoneContactAt = now
        hasConfirmedPhoneUnreachable = false
        hasConfirmedCompanionMissing = false
        if !isPhoneReachable {
            isPhoneReachable = true
            if canStartVoiceTask {
                syncHomeHostControlState()
            }
            sendWaitingReadMarks()
        }
    }

    fileprivate func syncWatchSessionFlags(
        activated: Bool,
        reachable: Bool,
        companionInstalled: Bool,
        needsUnlockAfterReboot: Bool,
        activationFinished: Bool = false,
        invalidateLiveContact: Bool = false,
        confirmUnreachable: Bool = false,
        expectingProbe: Bool = false
    ) {
        self.isWatchSessionActivated = activated
        if activationFinished || activated {
            self.isWatchSessionActivationInFlight = false
        }
        if companionInstalled {
            self.hasConfirmedCompanionMissing = false
        }
        if reachable {
            self.lastLivePhoneContactAt = Date()
            self.hasConfirmedPhoneUnreachable = false
            self.hasConfirmedCompanionMissing = false
        } else {
            if invalidateLiveContact || needsUnlockAfterReboot {
                self.lastLivePhoneContactAt = nil
            }
            if confirmUnreachable || needsUnlockAfterReboot {
                self.hasConfirmedPhoneUnreachable = true
                if !companionInstalled {
                    self.hasConfirmedCompanionMissing = true
                }
            }
        }
        self.isCompanionAppInstalled = companionInstalled
        self.phoneNeedsUnlockAfterReboot = needsUnlockAfterReboot
        let isProbePending = self.isWatchSessionActivationInFlight || self.isRefreshingFromPhone || expectingProbe
        self.isPhoneReachable = WatchSyncDeliveryPolicy.resolveEffectivePhoneReachable(
            sessionReachable: reachable,
            isCompanionAppInstalled: companionInstalled,
            needsUnlockAfterReboot: needsUnlockAfterReboot,
            lastLiveContactAt: lastLivePhoneContactAt,
            isVerificationProbePending: isProbePending,
            hasConfirmedUnreachable: hasConfirmedPhoneUnreachable
        )
        refreshInitialSyncRunningState()
        if canStartVoiceTask {
            syncHomeHostControlState()
        }
        sendWaitingReadMarks()
    }

    public func advertiseHandoff(cascadeId: String, target: WatchPhoneHandoffTarget) {
        let activity = NSUserActivity(activityType: WatchConnectivityCodec.handoffActivityType)
        activity.title = "Continue in PocketIon"
        activity.isEligibleForHandoff = true
        activity.userInfo = [
            "cascadeId": cascadeId,
            "target": target.rawValue
        ]
        activity.becomeCurrent()
        currentHandoffActivity = activity
    }

    public func showToast(_ message: String, showsClockIcon: Bool = false) {
        toastClearTask?.cancel()
        statusToastMessage = message
        statusToastShowsClock = showsClockIcon
        if isVerificationMode {
            verificationToastLog.append(message)
        }
        let duration: Double = isVerificationMode ? 4.0 : 2.2
        toastClearTask = Task { @MainActor [weak self] in
            try? await Task.sleep(for: .seconds(duration))
            guard !Task.isCancelled else { return }
            self?.statusToastMessage = nil
            self?.statusToastShowsClock = false
        }
    }

    // MARK: - WatchConnectivity Session Management

    private func activateWatchConnectivity() {
        #if canImport(WatchConnectivity) && os(watchOS)
        guard WCSession.isSupported() else { return }
        let proxy = WatchSessionDelegateProxy(store: self)
        self.sessionDelegateProxy = proxy
        let session = WCSession.default
        session.delegate = proxy
        if session.activationState == .activated {
            syncWatchSessionFlags(
                activated: true,
                reachable: session.isReachable,
                companionInstalled: session.isCompanionAppInstalled,
                needsUnlockAfterReboot: session.iOSDeviceNeedsUnlockAfterRebootForReachability,
                expectingProbe: !session.isReachable
            )
            scheduleReceivedContextCheckOffMain()
            requestRefreshFromPhone(allowUnreachableProbe: true, ignoreProbeCooldown: true)
        } else {
            isWatchSessionActivationInFlight = true
            isPhoneReachable = WatchSyncDeliveryPolicy.resolveEffectivePhoneReachable(
                sessionReachable: false,
                isCompanionAppInstalled: isCompanionAppInstalled,
                needsUnlockAfterReboot: phoneNeedsUnlockAfterReboot,
                lastLiveContactAt: lastLivePhoneContactAt,
                isVerificationProbePending: true,
                hasConfirmedUnreachable: hasConfirmedPhoneUnreachable
            )
            refreshInitialSyncRunningState()
            session.activate()
        }
        #endif
    }

    /// Sends a live-only command (approvals, denials, proceed, accept-all) via `sendMessage` with reply handler.
    /// NEVER falls back to `transferUserInfo`.
    func sendLiveCommandWithReply(_ command: WatchRemoteCommand) async -> WatchCommandAck {
        guard !isVerificationMode else {
            return WatchCommandAck(accepted: true)
        }
        let unreachableReason = switch command.kind {
        case .answerQuestion: PocketIonWords.needsIPhoneToAnswer(language)
        case let kind where kind.requiresLivePathOnly: PocketIonWords.needsIPhoneToApprove(language)
        default: PocketIonWords.noIPhone(language)
        }
        let notSent = PocketIonWords.notSent(language)
        #if canImport(WatchConnectivity) && os(watchOS)
        guard WCSession.isSupported() else {
            return WatchCommandAck(accepted: false, reason: unreachableReason)
        }
        let session = WCSession.default
        guard session.activationState == .activated, (session.isReachable || isPhoneReachable) else {
            return WatchCommandAck(accepted: false, reason: unreachableReason)
        }
        let telemetry = self.telemetry
        let replyTimeout = WatchSyncDeliveryPolicy.liveReplyTimeout(for: command.kind)
        let outcome: (ack: WatchCommandAck, transportSucceeded: Bool) = await withCheckedContinuation { continuation in
            let oneShot = WatchOneShotContinuation<(ack: WatchCommandAck, transportSucceeded: Bool)>(continuation)
            let timeoutTask = Task.detached(priority: .utility) {
                try? await Task.sleep(for: .seconds(replyTimeout))
                guard !Task.isCancelled else { return }
                if oneShot.resume(returning: (WatchCommandAck(accepted: false, reason: notSent), false)) {
                    telemetry.recordCommandFailed()
                }
            }
            Self.transportQueue.async {
                guard let data = WatchConnectivityCodec.encodeCommand(command) else {
                    timeoutTask.cancel()
                    if oneShot.resume(returning: (WatchCommandAck(accepted: false, reason: notSent), false)) {
                        telemetry.recordCommandFailed()
                    }
                    return
                }
                let payload: [String: Any] = [WatchConnectivityCodec.commandKey: data]
                telemetry.recordCommandSent()
                let signpost = WatchPerfSignpost.begin(WatchPerfSignpost.watchCommandSend)
                let startedAt = ContinuousClock.now
                WCSession.default.sendMessageNonisolated(
                    payload,
                    replyHandler: { reply in
                        timeoutTask.cancel()
                        WatchPerfSignpost.end(WatchPerfSignpost.watchCommandSend, signpost)
                        let elapsed = startedAt.duration(to: .now)
                        let rttMs = max(0, Int(elapsed.components.seconds * 1000) + Int(elapsed.components.attoseconds / 1_000_000_000_000_000))
                        telemetry.recordCommandCompleted(rttMs: rttMs)
                        let ack = WatchConnectivityCodec.decodeCommandAckPayload(reply)
                        _ = oneShot.resume(returning: (ack, true))
                    },
                    errorHandler: { _ in
                        timeoutTask.cancel()
                        WatchPerfSignpost.end(WatchPerfSignpost.watchCommandSend, signpost)
                        if oneShot.resume(returning: (WatchCommandAck(accepted: false, reason: notSent), false)) {
                            telemetry.recordCommandFailed()
                        }
                    }
                )
            }
        }
        if outcome.transportSucceeded {
            recordLivePhoneContact()
        } else {
            let activeSession = WCSession.default
            let reachable = activeSession.isReachable
            syncWatchSessionFlags(
                activated: activeSession.activationState == .activated,
                reachable: reachable,
                companionInstalled: activeSession.isCompanionAppInstalled,
                needsUnlockAfterReboot: activeSession.iOSDeviceNeedsUnlockAfterRebootForReachability,
                invalidateLiveContact: !reachable,
                confirmUnreachable: !reachable
            )
        }
        return outcome.ack
        #else
        return WatchCommandAck(accepted: false, reason: unreachableReason)
        #endif
    }

    /// Sends a message-class command (`sendVoiceReply`, `createVoiceTask`) that is allowed to queue via `transferUserInfo`.
    func sendQueuedMessageCommand(_ command: WatchRemoteCommand) {
        guard !isVerificationMode else { return }
        #if canImport(WatchConnectivity) && os(watchOS)
        guard WCSession.isSupported() else { return }
        let session = WCSession.default
        guard session.activationState == .activated else { return }
        let shouldTryLive = session.isReachable || isPhoneReachable
        let telemetry = self.telemetry
        Self.transportQueue.async { [weak self] in
            guard let data = WatchConnectivityCodec.encodeCommand(command) else {
                telemetry.recordCommandFailed()
                return
            }
            let payload: [String: Any] = [WatchConnectivityCodec.commandKey: data]
            telemetry.recordCommandSent()
            if shouldTryLive {
                let signpost = WatchPerfSignpost.begin(WatchPerfSignpost.watchCommandSend)
                let startedAt = ContinuousClock.now
                WCSession.default.sendMessageNonisolated(
                    payload,
                    replyHandler: { [weak self] reply in
                        WatchPerfSignpost.end(WatchPerfSignpost.watchCommandSend, signpost)
                        let elapsed = startedAt.duration(to: .now)
                        let rttMs = max(0, Int(elapsed.components.seconds * 1000) + Int(elapsed.components.attoseconds / 1_000_000_000_000_000))
                        telemetry.recordCommandCompleted(rttMs: rttMs)
                        let ack = WatchConnectivityCodec.decodeCommandAckPayload(reply)
                        Task { @MainActor [weak self] in
                            self?.recordLivePhoneContact()
                            self?.handleMessageAck(ack, for: command)
                        }
                    },
                    errorHandler: { [weak self] _ in
                        WatchPerfSignpost.end(WatchPerfSignpost.watchCommandSend, signpost)
                        telemetry.recordCommandFailed()
                        telemetry.recordUserInfoFallback()
                        // iPhone drops the second copy if this one did arrive.
                        WCSession.default.transferUserInfo([WatchConnectivityCodec.commandKey: data])
                        Task { @MainActor [weak self] in self?.keepUnsentMessage(command, as: .queued) }
                    }
                )
            } else {
                telemetry.recordUserInfoFallback()
                WCSession.default.transferUserInfo(payload)
            }
        }
        #endif
    }

    /// iPhone's answer to a reply or a new task.
    func handleMessageAck(_ ack: WatchCommandAck, for command: WatchRemoteCommand) {
        if ack.accepted {
            WatchHaptics.success()
        } else {
            keepUnsentMessage(command, as: .notSent)
            WatchHaptics.failure()
            showToast(ack.reason ?? PocketIonWords.notSent(language))
        }
        if let updated = ack.updatedSnapshot { applyReceivedSnapshot(updated) }
    }

    /// Shows a message in the conversation before the iPhone has it.
    func echo(_ bubble: WatchChatBubbleItem, in cascadeId: String) {
        if let idx = snapshot.sessions.firstIndex(where: { $0.cascadeId == cascadeId }) {
            snapshot.sessions[idx].recentMessages.append(bubble)
            snapshot.sessions[idx].status = .running
            snapshot.sessions[idx].statusSubtitle = "Running"
        }
        echoSentMessage(bubble, in: cascadeId)
        persistCachedSnapshot()
    }

    /// The last step of a conversation the Watch has seen.
    func lastStepIndex(of cascadeId: String) -> Int? {
        session(for: cascadeId).flatMap { displayedMessages(for: $0).compactMap(\.stepIndex).max() }
    }

    /// Takes the echo back: the message stays on the Watch as queued or as "Not sent · Send again".
    func keepUnsentMessage(_ command: WatchRemoteCommand, as stage: WatchOutgoingStage) {
        let reason = PocketIonWords.forIPhone(language)
        if let known = queuedMessages.first(where: { $0.commandId == command.id }) {
            return keepMessages(queuedMessages.replacing(known.moved(to: stage, waitingFor: reason)))
        }
        guard let cascadeId = command.cascadeId else { return }
        let text = command.text ?? ""
        keepMessages(queuedMessages + [WatchLocalQueuedMessage(
            commandId: command.id,
            cascadeId: cascadeId,
            deviceId: session(for: cascadeId)?.hostId,
            isNewTask: false,
            title: session(for: cascadeId)?.title ?? "",
            text: text,
            createdAt: command.createdAt,
            stage: stage,
            rowReason: reason,
            bubbleReason: reason,
            lastStepIndex: lastStepIndex(of: cascadeId)
        )])
        let bubbleId = "sent-\(command.id)"
        if let idx = snapshot.sessions.firstIndex(where: { $0.cascadeId == cascadeId }) {
            snapshot.sessions[idx].recentMessages.removeAll { $0.id == bubbleId }
        }
        transcripts[cascadeId] = transcripts[cascadeId]?.removingEcho(id: bubbleId)
        persistCachedSnapshot()
    }

    /// Returns whether watchOS has taken the command: it will arrive, or was dropped because it can't wait.
    @discardableResult
    func sendCommand(_ command: WatchRemoteCommand) -> Bool {
        guard !isVerificationMode else { return true }
        // Defense-in-depth: never queue approval-class commands over transferUserInfo.
        guard !command.kind.requiresLivePathOnly else { return false }
        #if canImport(WatchConnectivity) && os(watchOS)
        guard WCSession.isSupported() else { return false }
        let session = WCSession.default
        guard session.activationState == .activated else { return false }
        let shouldTryLive = session.isReachable || isPhoneReachable
        let canWait = command.kind.allowsOfflineQueueing
        let telemetry = self.telemetry
        Self.transportQueue.async {
            guard let data = WatchConnectivityCodec.encodeCommand(command) else {
                telemetry.recordCommandFailed()
                return
            }
            let payload: [String: Any] = [WatchConnectivityCodec.commandKey: data]
            telemetry.recordCommandSent()
            if shouldTryLive {
                let signpost = WatchPerfSignpost.begin(WatchPerfSignpost.watchCommandSend)
                WCSession.default.sendMessageNonisolated(
                    payload,
                    replyHandler: nil,
                    errorHandler: { _ in
                        telemetry.recordCommandFailed()
                        if canWait {
                            telemetry.recordUserInfoFallback()
                            WCSession.default.transferUserInfo([WatchConnectivityCodec.commandKey: data])
                        }
                    }
                )
                WatchPerfSignpost.end(WatchPerfSignpost.watchCommandSend, signpost)
            } else if canWait {
                telemetry.recordUserInfoFallback()
                WCSession.default.transferUserInfo(payload)
            }
        }
        return true
        #else
        return false
        #endif
    }

    func applyReceivedSnapshot(_ nextSnapshot: WatchCompanionSnapshot, refetchesOpenChat: Bool = true) {
        guard !isVerificationMode else { return }
        if hasSyncedFromPhone && nextSnapshot.generatedAt < snapshot.generatedAt {
            return
        }
        let previousById = Dictionary(uniqueKeysWithValues: snapshot.sessions.map { ($0.cascadeId, $0) })
        let hadNoNetwork = !hasSyncedFromPhone || !snapshot.phoneOnline
        let viewedChatCascadeIds = refetchesOpenChat ? openCascadeIds : []

        var mergedSnapshot = nextSnapshot
        var refreshViewedCascadeIds: [String] = []
        for idx in mergedSnapshot.sessions.indices {
            let incoming = mergedSnapshot.sessions[idx]
            if !incoming.hasHydratedDetails,
               let previous = previousById[incoming.cascadeId],
               previous.hasHydratedDetails {
                // Preserve Watch-hydrated details across lightweight background pushes so the open
                // chat screen never flashes blank; re-fetch if step/status advanced while viewing.
                mergedSnapshot.sessions[idx] = incoming.keepingDetails(of: previous)
                let unchangedProgress = previous.status == incoming.status
                    && previous.currentStepIndex == incoming.currentStepIndex
                    && previous.totalSteps == incoming.totalSteps
                if unchangedProgress {
                    mergedSnapshot.sessions[idx].hasHydratedDetails = true
                } else if viewedChatCascadeIds.contains(incoming.cascadeId) {
                    refreshViewedCascadeIds.append(incoming.cascadeId)
                }
            } else if incoming.hasHydratedDetails,
                      viewedChatCascadeIds.contains(incoming.cascadeId),
                      let openTranscript = transcripts[incoming.cascadeId] {
                let openWaiting = openTranscript.messages.filter(\.isWaitingToBeSent)
                let incomingWaiting = incoming.recentMessages.filter(\.isWaitingToBeSent)
                let waitingChanged: Bool = {
                    guard openWaiting.count == incomingWaiting.count else { return true }
                    return zip(openWaiting, incomingWaiting).contains { lhs, rhs in
                        if lhs.id != rhs.id || lhs.deliveryState != rhs.deliveryState { return true }
                        if rhs.isTruncated { return !lhs.text.hasPrefix(rhs.text.dropLast()) }
                        return lhs.text != rhs.text
                    }
                }()
                if waitingChanged {
                    refreshViewedCascadeIds.append(incoming.cascadeId)
                }
            }
        }

        for idx in mergedSnapshot.sessions.indices {
            (readMarks, mergedSnapshot.sessions[idx]) = readMarks.received(
                mergedSnapshot.sessions[idx], from: mergedSnapshot.generatedAt
            )
        }

        if hasSyncedFromPhone {
            let asksNow = mergedSnapshot.sessions.contains {
                $0.status == .waitingApproval && previousById[$0.cascadeId].map { $0.status != .waitingApproval } == true
            }
            // Not into a recording: the microphone would hear it.
            if asksNow, isSceneActive, !voice.isSpeaking { WatchHaptics.notification() }
            say(WatchSpokenStatus.news(from: snapshot.sessions, to: mergedSnapshot.sessions, mergedSnapshot.language))
        }
        self.hasSyncedFromPhone = true
        self.lastSnapshotAppliedAt = Date()
        self.snapshot = mergedSnapshot
        for cascadeId in openCascadeIds where !mergedSnapshot.sessions.contains(where: { $0.cascadeId == cascadeId }) {
            // Being read, and no longer among the latest ones. Nothing about it comes by itself anymore.
            guestSessions[cascadeId] = guestSessions[cascadeId] ?? previousById[cascadeId]
            let isMoving = [.running, .waitingApproval].contains(guestSessions[cascadeId]?.status ?? .idle)
            if isMoving, viewedChatCascadeIds.contains(cascadeId) { refreshViewedCascadeIds.append(cascadeId) }
        }
        if isSceneActive { markOpenConversationRead() }
        if mergedSnapshot.showsAllHosts != true,
           mergedSnapshot.activeDeviceKind != .allHosts,
           mergedSnapshot.activeDeviceOnline,
           !mergedSnapshot.activeDeviceId.isEmpty {
            self.lastUsedOnlineDeviceId = mergedSnapshot.activeDeviceId
        }
        refreshInitialSyncRunningState()
        if canStartVoiceTask {
            syncHomeHostControlState()
        }
        if !isAuthorizingApproval, let presented = activeApprovalSheet {
            let matchingSession = mergedSnapshot.sessions.first(where: { $0.cascadeId == presented.cascadeId })
                ?? guestSessions[presented.cascadeId]
            if let updatedApproval = matchingSession?.pendingApproval, matchingSession?.status == .waitingApproval {
                if updatedApproval != presented {
                    activeApprovalSheet = updatedApproval
                }
            } else if mergedSnapshot.activeApproval?.cascadeId == presented.cascadeId,
                      let active = mergedSnapshot.activeApproval {
                if active != presented {
                    activeApprovalSheet = active
                }
            } else {
                activeApprovalSheet = nil
            }
        }
        keepMessages(queuedMessages.settled(with: mergedSnapshot, language))
        sweepExpiredQueuedMessages()
        if hadNoNetwork, mergedSnapshot.phoneOnline { sendWaitingSound() }
        persistCachedSnapshot()

        for cid in refreshViewedCascadeIds {
            requestSessionDetailIfNeeded(for: cid, force: true)
        }
    }

    /// Expires queued Watch messages older than 15 minutes, cancelling pending `WCSession` transfers
    /// so stale replies are never delivered silently later.
    public func sweepExpiredQueuedMessages(now: Date = Date()) {
        let result = queuedMessages.expiring(at: now)
        result.expired.forEach(cancelTransfers)
        keepMessages(result.messages)
    }

    func scheduleQueueExpiryCheckIfNeeded() {
        queueExpiryTask?.cancel()
        guard !isVerificationMode, let end = queuedMessages.nextEnd else { return }
        let remaining = max(1, end.timeIntervalSinceNow)
        queueExpiryTask = Task { @MainActor [weak self] in
            try? await Task.sleep(for: .seconds(remaining))
            guard !Task.isCancelled, let self else { return }
            self.sweepExpiredQueuedMessages()
            self.scheduleQueueExpiryCheckIfNeeded()
        }
    }

    // MARK: - Local Snapshot Cache + Queued Messages + Complication Mirror

    func persistQueuedMessages() {
        guard !isVerificationMode else { return }
        queuedMessagesWriter.enqueue(queuedMessages.worthKeeping)
    }

    private static func loadQueuedMessages() -> [WatchLocalQueuedMessage] {
        guard let data = UserDefaults.standard.data(forKey: Self.queuedMessagesDefaultsKey) else {
            return []
        }
        let decoder = JSONDecoder()
        decoder.dateDecodingStrategy = .iso8601
        return ((try? decoder.decode([WatchLocalQueuedMessage].self, from: data)) ?? []).worthKeeping
    }

    private static let statusComplicationKind = "dev.antigravity.watch.status"
    private static let voiceComplicationKind = "dev.antigravity.watch.voice"

    /// Saves the snapshot for the next launch and for the watch face. Encoding and writing happen in the
    /// background, one after the other, so the last snapshot always wins.
    func persistCachedSnapshot() {
        guard !isVerificationMode else { return }
        let saved = snapshot
        let previousPersist = snapshotPersistTask
        snapshotPersistTask = Task.detached(priority: .utility) {
            await previousPersist?.value
            let signpost = WatchPerfSignpost.begin(WatchPerfSignpost.watchSnapshotPersist)
            defer { WatchPerfSignpost.end(WatchPerfSignpost.watchSnapshotPersist, signpost) }
            guard let data = WatchConnectivityCodec.encodeSnapshot(saved) else { return }
            WatchComplicationSnapshotStore.saveEncoded(data)
        }

        let canStartVoiceTask = saved.canStartVoiceTask(hasSyncedFromPhone: hasSyncedFromPhone)
        if canStartVoiceTask != lastWidgetVoiceAvailable {
            lastWidgetVoiceAvailable = canStartVoiceTask
            reloadComplicationOnceSaved(kind: Self.voiceComplicationKind)
        }
        switch complicationReloads.step(for: saved, now: Date()) {
        case .none:
            break
        case .now:
            reloadStatusComplication()
        case .later(let delay):
            guard complicationReloadTask == nil else { return }
            complicationReloadTask = Task { @MainActor [weak self] in
                guard (try? await Task.sleep(for: .seconds(delay))) != nil else { return }
                self?.reloadStatusComplication()
            }
        }
    }

    private func reloadStatusComplication() {
        complicationReloadTask?.cancel()
        complicationReloadTask = nil
        complicationReloads = complicationReloads.showing(snapshot, at: Date())
        reloadComplicationOnceSaved(kind: Self.statusComplicationKind)
    }

    /// The complication reads the saved snapshot, so it is redrawn after the write and not before.
    private func reloadComplicationOnceSaved(kind: String) {
        #if canImport(WidgetKit) && os(watchOS)
        let previousPersist = snapshotPersistTask
        let telemetry = self.telemetry
        snapshotPersistTask = Task.detached(priority: .utility) {
            await previousPersist?.value
            telemetry.recordComplicationReload()
            WidgetCenter.shared.reloadTimelines(ofKind: kind)
        }
        #endif
    }

    private static func loadCachedSnapshot() -> WatchCompanionSnapshot? {
        if let shared = WatchComplicationSnapshotStore.load() {
            return shared
        }
        if let data = UserDefaults.standard.data(forKey: Self.cachedSnapshotDefaultsKey),
           let decoded = WatchConnectivityCodec.decodeSnapshot(from: data) {
            return decoded
        }
        return nil
    }
}

#if canImport(WatchConnectivity) && os(watchOS)
private final class WatchSessionDelegateProxy: NSObject, WCSessionDelegate, @unchecked Sendable {
    private weak var store: WatchAppStore?

    init(store: WatchAppStore) {
        self.store = store
        super.init()
    }

    nonisolated func session(
        _ session: WCSession,
        activationDidCompleteWith activationState: WCSessionActivationState,
        error: (any Error)?
    ) {
        let activated = (activationState == .activated)
        let reachable = session.isReachable
        let companionInstalled = session.isCompanionAppInstalled
        let needsUnlock = session.iOSDeviceNeedsUnlockAfterRebootForReachability
        let weakStore = store
        let existingSnapshot: WatchCompanionSnapshot? = {
            guard let deduplicator = weakStore?.contextDeduplicator,
                  let telemetry = weakStore?.telemetry else {
                return WatchConnectivityCodec.decodeSnapshotPayload(session.receivedApplicationContext)
            }
            switch deduplicator.decodeIfChanged(session.receivedApplicationContext) {
            case .empty:
                return nil
            case .unchanged:
                telemetry.recordContextDecodeSkipped()
                return nil
            case .decoded(let decoded, let byteCount, let decodeMs):
                telemetry.recordContextDecode(byteCount: byteCount, durationMs: decodeMs)
                return decoded
            }
        }()
        #if canImport(os)
        let companionId = (Bundle.main.object(forInfoDictionaryKey: "WKCompanionAppBundleIdentifier") as? String) ?? "unknown"
        let errorDesc = error?.localizedDescription ?? "none"
        WatchAppStore.logger.info(
            "Watch WCSession activated (state=\(activationState.rawValue, privacy: .public), companionId=\(companionId, privacy: .public), reachable=\(reachable, privacy: .public), companionInstalled=\(companionInstalled, privacy: .public), needsUnlock=\(needsUnlock, privacy: .public), hasContext=\(existingSnapshot != nil, privacy: .public), error=\(errorDesc, privacy: .public))"
        )
        #endif
        Task { @MainActor in
            guard let weakStore else { return }
            let willProbe = activated && !reachable && !needsUnlock
            weakStore.syncWatchSessionFlags(
                activated: activated,
                reachable: reachable,
                companionInstalled: companionInstalled,
                needsUnlockAfterReboot: needsUnlock,
                activationFinished: true,
                expectingProbe: willProbe
            )
            if let existingSnapshot {
                weakStore.applyReceivedSnapshot(existingSnapshot)
            }
            if activated {
                weakStore.resumeOrphanedTranscriptions()
                weakStore.requestRefreshFromPhone(allowUnreachableProbe: true, ignoreProbeCooldown: true)
            }
        }
    }

    nonisolated func sessionReachabilityDidChange(_ session: WCSession) {
        let activated = (session.activationState == .activated)
        let reachable = session.isReachable
        let companionInstalled = session.isCompanionAppInstalled
        let needsUnlock = session.iOSDeviceNeedsUnlockAfterRebootForReachability
        #if canImport(os)
        WatchAppStore.logger.info(
            "Watch WCSession reachability changed (reachable=\(reachable, privacy: .public), companionInstalled=\(companionInstalled, privacy: .public), needsUnlock=\(needsUnlock, privacy: .public))"
        )
        #endif
        let weakStore = store
        Task { @MainActor in
            guard let weakStore else { return }
            // Do not invalidate live contact on a transient `isReachable == false` callback from watchOS
            // (common while iPhone is locked or PocketIon is suspended). Instead, quietly verify with a
            // live wake probe when the Watch screen is active; only a real `sendMessage` failure confirms
            // that iPhone is unreachable.
            let shouldVerifyDrop = activated
                && !reachable
                && !needsUnlock
                && weakStore.isSceneActive
                && !weakStore.isRefreshingFromPhone
            weakStore.syncWatchSessionFlags(
                activated: activated,
                reachable: reachable,
                companionInstalled: companionInstalled,
                needsUnlockAfterReboot: needsUnlock,
                expectingProbe: shouldVerifyDrop
            )
            weakStore.sweepExpiredQueuedMessages()
            if reachable {
                weakStore.requestRefreshFromPhone()
            } else if shouldVerifyDrop {
                weakStore.requestRefreshFromPhone(
                    userInitiated: false,
                    focusCascadeId: weakStore.focusedCascadeId,
                    allowUnreachableProbe: true,
                    ignoreProbeCooldown: true
                )
            }
        }
    }

    nonisolated func sessionCompanionStateDidChange(_ session: WCSession) {
        let activated = (session.activationState == .activated)
        let reachable = session.isReachable
        let companionInstalled = session.isCompanionAppInstalled
        let needsUnlock = session.iOSDeviceNeedsUnlockAfterRebootForReachability
        #if canImport(os)
        WatchAppStore.logger.info(
            "Watch WCSession companion state changed (reachable=\(reachable, privacy: .public), companionInstalled=\(companionInstalled, privacy: .public), needsUnlock=\(needsUnlock, privacy: .public))"
        )
        #endif
        let weakStore = store
        Task { @MainActor in
            guard let weakStore else { return }
            let shouldRefresh = reachable || (companionInstalled && (!weakStore.hasSyncedFromPhone || !weakStore.isPhoneReachable))
            weakStore.syncWatchSessionFlags(
                activated: activated,
                reachable: reachable,
                companionInstalled: companionInstalled,
                needsUnlockAfterReboot: needsUnlock,
                expectingProbe: shouldRefresh && activated && !reachable && !needsUnlock
            )
            if shouldRefresh {
                weakStore.requestRefreshFromPhone(allowUnreachableProbe: true, ignoreProbeCooldown: true)
            }
        }
    }

    nonisolated func session(_ session: WCSession, didReceiveApplicationContext applicationContext: [String: Any]) {
        let weakStore = store
        let decoded: WatchCompanionSnapshot? = {
            guard let deduplicator = weakStore?.contextDeduplicator,
                  let telemetry = weakStore?.telemetry else {
                return WatchConnectivityCodec.decodeSnapshotPayload(applicationContext)
            }
            switch deduplicator.decodeIfChanged(applicationContext) {
            case .empty:
                return nil
            case .unchanged:
                telemetry.recordContextDecodeSkipped()
                return nil
            case .decoded(let snapshot, let byteCount, let decodeMs):
                telemetry.recordContextDecode(byteCount: byteCount, durationMs: decodeMs)
                return snapshot
            }
        }()
        guard let decoded else { return }
        let activated = (session.activationState == .activated)
        let reachable = session.isReachable
        let companionInstalled = session.isCompanionAppInstalled
        let needsUnlock = session.iOSDeviceNeedsUnlockAfterRebootForReachability
        Task { @MainActor in
            guard let weakStore else { return }
            let shouldProbe = activated
                && !reachable
                && !needsUnlock
                && weakStore.isSceneActive
                && !weakStore.isRefreshingFromPhone
            weakStore.syncWatchSessionFlags(
                activated: activated,
                reachable: reachable,
                companionInstalled: companionInstalled,
                needsUnlockAfterReboot: needsUnlock,
                expectingProbe: shouldProbe
            )
            weakStore.applyReceivedSnapshot(decoded)
            if shouldProbe {
                weakStore.requestRefreshFromPhone(
                    userInitiated: false,
                    focusCascadeId: weakStore.focusedCascadeId,
                    allowUnreachableProbe: true,
                    ignoreProbeCooldown: true
                )
            }
        }
    }

    nonisolated func session(_ session: WCSession, didReceiveMessage message: [String: Any]) {
        let activated = (session.activationState == .activated)
        let companionInstalled = session.isCompanionAppInstalled
        let needsUnlock = session.iOSDeviceNeedsUnlockAfterRebootForReachability
        if let transcript = WatchConnectivityCodec.decodeVoiceTranscriptResponsePayload(message) {
            let weakStore = store
            Task { @MainActor in
                guard let weakStore else { return }
                weakStore.syncWatchSessionFlags(
                    activated: activated,
                    reachable: true,
                    companionInstalled: companionInstalled,
                    needsUnlockAfterReboot: needsUnlock
                )
                weakStore.receive(transcript)
            }
            return
        }
        let decodeStart = ContinuousClock.now
        guard let decoded = WatchConnectivityCodec.decodeSnapshotPayload(message) else { return }
        let decodeElapsed = decodeStart.duration(to: .now)
        let decodeMs = max(0, Int(decodeElapsed.components.seconds * 1000) + Int(decodeElapsed.components.attoseconds / 1_000_000_000_000_000))
        let byteCount = (message[WatchConnectivityCodec.snapshotKey] as? Data)?.count
        let weakStore = store
        weakStore?.telemetry.recordSnapshotDecoded(byteCount: byteCount, durationMs: decodeMs)
        Task { @MainActor in
            guard let weakStore else { return }
            weakStore.syncWatchSessionFlags(
                activated: activated,
                reachable: true,
                companionInstalled: companionInstalled,
                needsUnlockAfterReboot: needsUnlock
            )
            weakStore.applyReceivedSnapshot(decoded)
        }
    }

    /// What the iPhone made of a recording, when the Watch was out of reach in between.
    nonisolated func session(_ session: WCSession, didReceiveUserInfo userInfo: [String: Any] = [:]) {
        guard let transcript = WatchConnectivityCodec.decodeVoiceTranscriptResponsePayload(userInfo) else { return }
        let weakStore = store
        Task { @MainActor in weakStore?.receive(transcript) }
    }

    nonisolated func session(_ session: WCSession, didFinish fileTransfer: WCSessionFileTransfer, error: (any Error)?) {
        guard error != nil, let note = fileTransfer.file.metadata.flatMap(WatchVoiceFileNote.init) else { return }
        let weakStore = store
        Task { @MainActor in weakStore?.fileFailed(note.sessionId) }
    }
}

/// Thread-safe one-shot wrapper around `CheckedContinuation` so a `WCSession.sendMessage`
/// reply/error callback racing with a watchdog timeout resumes the continuation exactly once.
private final class WatchOneShotContinuation<T: Sendable>: Sendable {
    private let state: OSAllocatedUnfairLock<CheckedContinuation<T, Never>?>

    init(_ continuation: CheckedContinuation<T, Never>) {
        self.state = OSAllocatedUnfairLock(initialState: continuation)
    }

    @discardableResult
    func resume(returning value: T) -> Bool {
        let continuation = state.withLock { current -> CheckedContinuation<T, Never>? in
            let next = current
            current = nil
            return next
        }
        guard let continuation else { return false }
        continuation.resume(returning: value)
        return true
    }
}

extension WCSession {
    /// Invokes Objective-C `WCSession.sendMessage(_:replyHandler:errorHandler:)` from a
    /// `nonisolated` context so Swift 6 does not infer `@MainActor` isolation on the
    /// non-`@Sendable` ObjC completion blocks (which `WCSession` delivers on its background
    /// concurrent `NSOperationQueue`, otherwise tripping `_dispatch_assert_queue_fail`).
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
#endif
