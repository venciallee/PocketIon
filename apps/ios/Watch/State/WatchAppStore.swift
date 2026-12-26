import Foundation
import Observation
import AntigravityData
#if canImport(WatchConnectivity) && os(watchOS)
import WatchConnectivity
#endif
#if canImport(WidgetKit) && os(watchOS)
import WidgetKit
#endif

/// Navigation routes pushed onto `NavigationStack` inside `PocketIonWatch`.
public enum WatchNavigationDestination: Hashable, Sendable {
    case devices
    case chat(cascadeId: String)
    case artifact(cascadeId: String)
    case changes(cascadeId: String)
}

/// Locally tracked Watch message queued while offline (`Queued` -> normal bubble or `Not sent · Send again`).
public struct WatchLocalQueuedMessage: Codable, Sendable, Equatable, Identifiable, Hashable {
    public var id: String { commandId }
    public var commandId: String
    public var cascadeId: String
    public var deviceId: String?
    public var isNewTask: Bool
    public var title: String
    public var text: String
    public var createdAt: Date
    public var state: WatchQueuedDeliveryState
    public var rowReason: String
    public var bubbleReason: String

    public init(
        commandId: String,
        cascadeId: String,
        deviceId: String? = nil,
        isNewTask: Bool,
        title: String,
        text: String,
        createdAt: Date = Date(),
        state: WatchQueuedDeliveryState = .queued,
        rowReason: String,
        bubbleReason: String
    ) {
        self.commandId = commandId
        self.cascadeId = cascadeId
        self.deviceId = deviceId
        self.isNewTask = isNewTask
        self.title = title
        self.text = text
        self.createdAt = createdAt
        self.state = state
        self.rowReason = rowReason
        self.bubbleReason = bubbleReason
    }
}

/// Central `@Observable` Watch state coordinator handling `WatchConnectivity` sync with iPhone,
/// local offline snapshot persistence + Complication mirroring, Handoff (`NSUserActivity`),
/// Path A voice capture / native TTS playback / interruption Resume, guarded approval voice confirm,
/// honest offline/disconnected link states (`WatchLinkState`), and deterministic `--watch-verify` scene launching.
@MainActor
@Observable
public final class WatchAppStore {
    public static let cachedSnapshotDefaultsKey = "pocketion.watch.cached_snapshot.v1"
    public static let queuedMessagesDefaultsKey = "pocketion.watch.queued_messages.v1"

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
    public var isVoiceSheetPresented: Bool = false
    /// `nil` means creating a brand-new task (`To: New task`), matching the top-right mic CTA on `W01_SESSIONS`.
    /// Non-nil targets an existing session (from `W03` chat FAB or `W08` Reply by voice).
    public var voiceTargetCascadeId: String? = nil
    public var voiceCommittedText: String = ""
    public var voicePartialWord: String = ""
    public var isVoiceListening: Bool = false
    public var activeApprovalSheet: WatchPendingApproval? = nil
    public var acceptedChangesCascadeIds: Set<String> = []
    public var proceededArtifactIds: Set<String> = []
    public var isAuthorizingApproval: Bool = false
    public var loadingDetailCascadeIds: Set<String> = []
    /// Conversations whose last load failed, until a later load succeeds.
    public var detailFailureByCascadeId: [String: WatchDetailFailure] = [:]
    /// Messages of open conversations. See `WatchAppStore+Transcript`.
    var transcripts: [String: WatchTranscript] = [:]
    var earlierLoads: [String: WatchEarlierLoad] = [:]
    /// Set by the open chat, so that earlier messages wait until it has come to rest.
    @ObservationIgnored var isChatScrolling = false
    @ObservationIgnored var detailStamps: [String: Int] = [:]
    @ObservationIgnored var readMarks = WatchReadMarks()
    @ObservationIgnored var verificationEarlierFailures = 0
    private static let detailRetryDelays: [Duration] = [.seconds(2), .seconds(5)]
    private static let longestBackgroundDelivery: Duration = .seconds(10)

    // MARK: - Path A Voice Engine
    public let voiceEngine = WatchVoiceEngine()
    public var activeVoiceSessionId: String? = nil

    // MARK: - Wrist-Unlock Guard, Handoff Activity & Connectivity Proxy
    private let wristAuthorizer: any WatchWristUnlockAuthorizing
    private var initialSyncState = WatchInitialSyncState()
    private var initialSyncHoldTask: Task<Void, Never>?
    private var hostControlSettleTask: Task<Void, Never>?
    private var isWatchSessionActivationInFlight: Bool = false
    private var isColdWakeRetryPending: Bool = false
    private var currentHandoffActivity: NSUserActivity?
    private var toastClearTask: Task<Void, Never>?
    private var queueExpiryTask: Task<Void, Never>?
    private var refreshRetryTask: Task<Void, Never>?
    private var foregroundRefreshTask: Task<Void, Never>?
    private var snapshotPersistTask: Task<Void, Never>?
    private(set) var isSceneActive: Bool = false
    private var lastAutoRefreshAt: Date = .distantPast
    public private(set) var lastSnapshotAppliedAt: Date = .distantPast
    private var lastRefreshRequestedAt: Date = .distantPast
    private var complicationReloads = WatchComplicationReloadPlan()
    /// A redraw that waits for its turn.
    private var complicationReloadTask: Task<Void, Never>?
    private var lastWidgetVoiceAvailable: Bool? = nil
    private var activeVoiceCapturePurpose: WatchVoiceCapturePurpose = .dictatePrompt
    private var detailFetchGenerationByCascadeId: [String: UInt64] = [:]
    private var deviceSwitchGeneration: UInt64 = 0
    #if canImport(WatchConnectivity) && os(watchOS)
    private var sessionDelegateProxy: WatchSessionDelegateProxy?
    #endif

    public init(wristAuthorizer: (any WatchWristUnlockAuthorizing)? = nil) {
        let launchScene = Self.detectLaunchVerifyScene()
        if let wristAuthorizer {
            self.wristAuthorizer = wristAuthorizer
        } else if launchScene != nil {
            self.wristAuthorizer = Self.detectVerifyWristLocked()
                ? LockedOffWristVerifier()
                : AlwaysAuthorizedWristVerifier()
        } else {
            self.wristAuthorizer = WatchWristUnlockGuard()
        }

        if let launchScene {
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

        wireVoiceEngineCallbacks()

        if let launchScene {
            configureForVerifyScene(launchScene)
            if let override = self.verifyLinkStateOverride, !override.isOk {
                self.hostControlState.syncHostState(hostKey: self.homeHostKey, isLinkBroken: true)
            }
        } else {
            sweepExpiredQueuedMessages()
            scheduleQueueExpiryCheckIfNeeded()
            activateWatchConnectivity()
        }

        if let deepLinkStr = Self.detectLaunchDeepLink(),
           let url = URL(string: deepLinkStr) {
            handleDeepLinkURL(url)
        }
    }

    private func wireVoiceEngineCallbacks() {
        voiceEngine.onAutoCaptureReady = { [weak self] pcm, purpose in
            guard let self else { return }
            self.dispatchCapturedAudioForTranscription(pcm: pcm, purpose: purpose)
        }
        voiceEngine.onFallbackDictationRequested = { [weak self] in
            guard let self, !self.isVerificationMode else { return }
            self.launchNativeWatchDictationFallback()
        }
    }

    // MARK: - Launch Verification Detection (`--watch-verify` / `POCKETION_WATCH_VERIFY`)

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

    public static func detectVerifyVoiceInterrupted() -> Bool {
        if let envVal = ProcessInfo.processInfo.environment["POCKETION_WATCH_VOICE_INTERRUPTED"]?
            .trimmingCharacters(in: .whitespacesAndNewlines)
            .lowercased(),
           envVal == "1" || envVal == "true" || envVal == "yes" {
            return true
        }
        return CommandLine.arguments.contains("--watch-voice-interrupted")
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
        isVoiceSheetPresented = false
        activeApprovalSheet = nil
        voiceEngine.cancelAll()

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
            voiceTargetCascadeId = WatchVerificationFixtures.rateLimiterCascadeId
            voiceCommittedText = WatchVerificationFixtures.sampleVoiceCommittedTranscript
            voicePartialWord = WatchVerificationFixtures.sampleVoicePartialWord
            isVoiceSheetPresented = true
            if Self.detectVerifyVoiceInterrupted() {
                isVoiceListening = false
                voiceEngine.simulateInterruption(from: .listening)
            } else {
                isVoiceListening = true
                voiceEngine.phase = .listening
            }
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
                    selectedApproval = snapshot.activeApproval ?? WatchVerificationFixtures.makePendingApproval()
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
            dismissVoiceInput()
            navigationPath = []
        case .devices:
            activeApprovalSheet = nil
            dismissVoiceInput()
            navigationPath = [.devices]
        case .newVoiceTask:
            activeApprovalSheet = nil
            if canStartVoiceTask {
                openNewVoiceTask()
            } else {
                dismissVoiceInput()
                navigationPath = []
            }
        case .voiceReply(let cascadeId):
            activeApprovalSheet = nil
            openVoiceInput(for: cascadeId)
        case .session(let cascadeId):
            activeApprovalSheet = nil
            dismissVoiceInput()
            navigationPath = [.chat(cascadeId: cascadeId)]
        case .approval(let cascadeId):
            dismissVoiceInput()
            if let cascadeId,
               let matching = snapshot.sessions.first(where: { $0.cascadeId == cascadeId })?.pendingApproval {
                activeApprovalSheet = matching
            } else if let active = snapshot.activeApproval
                        ?? snapshot.sessions.first(where: { $0.pendingApproval != nil })?.pendingApproval {
                activeApprovalSheet = active
            } else {
                navigationPath = []
                showToast("No pending approvals")
            }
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
            navigationPath.append(.devices)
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
            ? "All hosts"
            : snapshot.activeDeviceName
        return WatchLinkState.resolve(
            isPhoneReachable: reachable,
            phoneOnline: hasSyncedFromPhone ? snapshot.phoneOnline : true,
            hostOnline: hostOnline,
            hostName: hostName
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
            hostName: hostName
        )
    }

    /// Link state for a pending approval (`W08`).
    public func linkState(for approval: WatchPendingApproval) -> WatchLinkState {
        linkState(for: session(for: approval.cascadeId))
    }

    /// Whether the Watch can currently stream live PCM audio to iPhone for Path A transcription.
    public var canStreamVoiceToPhone: Bool {
        if let override = verifyLinkStateOverride {
            return override != .phoneUnreachable
        }
        return isVerificationMode ? true : isPhoneReachable
    }

    /// Sessions displayed on `W01_SESSIONS`, filtered by the active host (unless All hosts is active)
    /// and merging locally queued Watch-originated new tasks at the top.
    public var displayedSessions: [WatchSessionSnapshot] {
        var result = snapshot.sessions.filter { $0.belongsToActiveHost(in: snapshot) }
        let existingIds = Set(result.map(\.cascadeId))
        let queuedNewTasks = queuedMessages
            .filter { queued in
                guard queued.isNewTask && !existingIds.contains(queued.cascadeId) else { return false }
                if snapshot.showsAllHosts == true {
                    return true
                }
                guard let queuedDeviceId = queued.deviceId, !queuedDeviceId.isEmpty else {
                    return true
                }
                return queuedDeviceId == snapshot.activeDeviceId
            }
            .sorted(by: { $0.createdAt > $1.createdAt })

        for queued in queuedNewTasks.reversed() {
            let targetDevice = snapshot.devices.first(where: { $0.id == queued.deviceId })
            let isCloud = (targetDevice?.kind ?? snapshot.activeDeviceKind) == .cloud
            let hostName = targetDevice?.name ?? snapshot.activeDeviceName
            let hostOnline = targetDevice?.isOnline ?? snapshot.activeDeviceOnline
            let bubble = WatchChatBubbleItem(
                id: "queued-\(queued.commandId)",
                isUser: true,
                isVoiceInput: true,
                text: queued.text,
                deliveryState: queued.state,
                queuedReason: queued.bubbleReason,
                commandId: queued.commandId,
                queuedAt: queued.createdAt
            )
            let placeholder = WatchSessionSnapshot(
                cascadeId: queued.cascadeId,
                title: queued.title,
                status: queued.state == .failed ? .error : .idle,
                isCloud: isCloud,
                currentStepIndex: 0,
                totalSteps: 1,
                statusSubtitle: queued.state == .failed ? "Not sent" : "Queued · \(queued.rowReason)",
                hostId: queued.deviceId ?? snapshot.activeDeviceId,
                hostName: hostName,
                hostOnline: hostOnline,
                recentMessages: [bubble]
            )
            result.insert(placeholder, at: 0)
        }
        return result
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
            // Avoid duplicating a placeholder bubble when snapshot already has this queued text.
            if !messages.contains(where: { $0.isUser && $0.text == item.text && $0.deliveryState == item.state }) {
                messages.append(
                    WatchChatBubbleItem(
                        id: "queued-\(item.commandId)",
                        isUser: true,
                        isVoiceInput: true,
                        text: item.text,
                        deliveryState: item.state,
                        queuedReason: item.bubbleReason,
                        commandId: item.commandId,
                        queuedAt: item.createdAt
                    )
                )
            }
        }
        return messages
    }

    public func session(for cascadeId: String) -> WatchSessionSnapshot? {
        displayedSessions.first(where: { $0.cascadeId == cascadeId })
            ?? snapshot.sessions.first(where: { $0.cascadeId == cascadeId })
    }

    public func isLoadingSessionDetail(for cascadeId: String) -> Bool {
        loadingDetailCascadeIds.contains(cascadeId)
    }

    /// Loads the latest messages, walkthrough and changes from iPhone when a conversation is opened.
    /// List rows only carry a short preview, which stays on screen until this arrives.
    public func requestSessionDetailIfNeeded(for cascadeId: String, force: Bool = false) {
        guard !isVerificationMode, !cascadeId.isEmpty else { return }
        guard let existing = snapshot.sessions.first(where: { $0.cascadeId == cascadeId }) else { return }
        if !force && existing.hasHydratedDetails && transcripts[cascadeId] != nil {
            return
        }
        guard isPhoneReachable else { return }
        guard !loadingDetailCascadeIds.contains(cascadeId) else { return }

        let nextGen = (detailFetchGenerationByCascadeId[cascadeId] ?? 0) &+ 1
        detailFetchGenerationByCascadeId[cascadeId] = nextGen
        loadingDetailCascadeIds.insert(cascadeId)

        Task { @MainActor [weak self] in
            guard let self else { return }
            var (ack, failure) = await self.fetchSessionDetail(cascadeId)
            for delay in Self.detailRetryDelays where failure?.allowsAutomaticRetry == true {
                try? await Task.sleep(for: delay)
                guard self.isPhoneReachable, self.detailFetchGenerationByCascadeId[cascadeId] == nextGen else { break }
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

    public var isVoiceNewTask: Bool {
        voiceTargetCascadeId == nil
    }

    public var voiceTargetSession: WatchSessionSnapshot? {
        guard let id = voiceTargetCascadeId else { return nil }
        return session(for: id)
    }

    public var voiceTargetDisplayTitle: String {
        voiceTargetSession?.title ?? "New task"
    }

    public var combinedVoiceDraftText: String {
        (voiceCommittedText + voicePartialWord).trimmingCharacters(in: .whitespacesAndNewlines)
    }

    public var voicePhase: WatchVoiceSessionPhase {
        voiceEngine.phase
    }

    // MARK: - User Actions (Optimistic Local Update + WatchConnectivity Dispatch)

    public func selectDevice(_ device: WatchDeviceSnapshot) {
        if !isVerificationMode && homeLinkState.isPhoneLevelBreak {
            showToast(homeLinkState.devicesDiagnosticTitle ?? "iPhone not connected")
            WatchHaptics.failure()
            return
        }
        guard device.isOnline else {
            showToast("\(device.name) is offline")
            WatchHaptics.failure()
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
            showToast(homeLinkState.devicesDiagnosticTitle ?? "iPhone not connected")
            WatchHaptics.failure()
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

    /// Top-right mic CTA on `W01_SESSIONS` (or Complication / Action Button): opens Voice Input targeting **New task** creation.
    public func openNewVoiceTask() {
        guard canStartVoiceTask else {
            dismissVoiceInput()
            navigationPath = []
            return
        }
        voiceTargetCascadeId = nil
        if isVerificationMode {
            voiceCommittedText = WatchVerificationFixtures.sampleNewTaskVoiceTranscript
            voicePartialWord = ""
        } else {
            voiceCommittedText = ""
            voicePartialWord = ""
        }
        isVoiceSheetPresented = true
        beginVoiceSession(purpose: .dictatePrompt)
    }

    /// Chat FAB (`W03`) or Approval Reply (`W08`): opens Voice Input targeting a specific session.
    public func openVoiceInput(for cascadeId: String? = nil) {
        voiceTargetCascadeId = cascadeId
        if !isVerificationMode {
            voiceCommittedText = ""
            voicePartialWord = ""
        } else if voiceCommittedText.isEmpty && voicePartialWord.isEmpty {
            voiceCommittedText = WatchVerificationFixtures.sampleVoiceCommittedTranscript
            voicePartialWord = WatchVerificationFixtures.sampleVoicePartialWord
        }
        isVoiceSheetPresented = true
        beginVoiceSession(purpose: .dictatePrompt)
    }

    public func dismissVoiceInput() {
        isVoiceListening = false
        isVoiceSheetPresented = false
        activeVoiceSessionId = nil
        voiceEngine.cancelAll()
    }

    public func beginVoiceSession(purpose: WatchVoiceCapturePurpose = .dictatePrompt) {
        activeVoiceCapturePurpose = purpose
        activeVoiceSessionId = UUID().uuidString
        isVoiceListening = true
        WatchHaptics.start()
        voiceEngine.startListening(
            purpose: purpose,
            isVerificationMode: isVerificationMode,
            canStreamToPhone: canStreamVoiceToPhone
        )
    }

    public func toggleVoiceCaptureOrStop() {
        if voiceEngine.phase == .interrupted {
            resumeVoiceSession()
            return
        }
        if voiceEngine.phase == .speaking {
            // Instant barge-in: stop TTS and resume listening.
            beginVoiceSession(purpose: .dictatePrompt)
            return
        }
        if isVoiceListening || voiceEngine.phase == .listening {
            isVoiceListening = false
            WatchHaptics.stop()
            if isVerificationMode {
                voiceEngine.phase = .idle
            } else {
                let pcm = voiceEngine.stopCaptureAndCollectPCM()
                if !pcm.isEmpty {
                    dispatchCapturedAudioForTranscription(pcm: pcm, purpose: .dictatePrompt)
                } else {
                    voiceEngine.phase = .idle
                }
            }
        } else {
            beginVoiceSession(purpose: .dictatePrompt)
        }
    }

    public func resumeVoiceSession() {
        WatchHaptics.start()
        isVoiceListening = true
        voiceEngine.resumeAfterInterruption(
            isVerificationMode: isVerificationMode,
            canStreamToPhone: canStreamVoiceToPhone
        )
    }

    public func toggleVoiceMute() {
        voiceEngine.toggleMute()
    }

    public func toggleVoiceFeedback() {
        voiceEngine.isVoiceFeedbackEnabled.toggle()
        showToast(voiceEngine.isVoiceFeedbackEnabled ? "Voice reply on" : "Voice reply muted")
    }

    public func launchNativeWatchDictationFallback() {
        voiceEngine.presentSystemDictation(suggestions: []) { [weak self] text in
            guard let self else { return }
            if let text, !text.isEmpty {
                if self.voiceCommittedText.isEmpty {
                    self.voiceCommittedText = text
                } else {
                    self.voiceCommittedText += " " + text
                }
                self.voicePartialWord = ""
                self.isVoiceListening = false
                self.voiceEngine.phase = .idle
            }
        }
    }

    public func cycleVoiceTargetSession() {
        guard !snapshot.sessions.isEmpty else {
            voiceTargetCascadeId = nil
            return
        }
        guard let currentId = voiceTargetCascadeId else {
            voiceTargetCascadeId = snapshot.sessions.first?.cascadeId
            return
        }
        if let idx = snapshot.sessions.firstIndex(where: { $0.cascadeId == currentId }) {
            let nextIdx = idx + 1
            if nextIdx < snapshot.sessions.count {
                voiceTargetCascadeId = snapshot.sessions[nextIdx].cascadeId
            } else {
                voiceTargetCascadeId = nil
            }
        } else {
            voiceTargetCascadeId = nil
        }
    }

    public func submitVoiceReply() {
        // If user taps Send while still recording live audio with no text yet, finalize capture & transcribe first.
        if !isVerificationMode && combinedVoiceDraftText.isEmpty && voiceEngine.phase == .listening {
            let pcm = voiceEngine.stopCaptureAndCollectPCM()
            isVoiceListening = false
            if !pcm.isEmpty {
                dispatchCapturedAudioForTranscription(pcm: pcm, purpose: .dictatePrompt)
                return
            }
        }

        let text = combinedVoiceDraftText
        guard !text.isEmpty else {
            dismissVoiceInput()
            return
        }

        let activeDevice = snapshot.activeDeviceName
        if let targetId = voiceTargetCascadeId,
           let targetSession = session(for: targetId) {
            let link = linkState(for: targetSession)
            let isQueued = !isVerificationMode && !link.isOk
            let command = WatchRemoteCommand(kind: .sendVoiceReply, cascadeId: targetId, text: text)

            isVoiceListening = false
            voiceCommittedText = ""
            voicePartialWord = ""
            isVoiceSheetPresented = false
            voiceEngine.cancelAll()

            if isQueued {
                let queued = WatchLocalQueuedMessage(
                    commandId: command.id,
                    cascadeId: targetId,
                    isNewTask: false,
                    title: targetSession.title,
                    text: text,
                    createdAt: command.createdAt,
                    state: .queued,
                    rowReason: link.queuedRowSuffix,
                    bubbleReason: link.queuedBubbleSuffix
                )
                queuedMessages.append(queued)
                persistQueuedMessages()
                scheduleQueueExpiryCheckIfNeeded()
                sendQueuedMessageCommand(command)
                showToast(link.queuedToastText, showsClockIcon: true)
            } else {
                if let idx = snapshot.sessions.firstIndex(where: { $0.cascadeId == targetId }) {
                    let bubble = Self.sentBubble(for: command)
                    snapshot.sessions[idx].recentMessages.append(bubble)
                    echoSentMessage(bubble, in: targetId)
                    snapshot.sessions[idx].status = .running
                    snapshot.sessions[idx].statusSubtitle = "Running"
                }
                WatchHaptics.success()
                persistCachedSnapshot()
                sendQueuedMessageCommand(command)
                showToast("Sent")
                if !isVerificationMode {
                    let spoken = WatchSpokenSummaryFormatter.taskDispatchedSummary(
                        targetTitle: targetSession.title,
                        isNewTask: false,
                        deviceName: activeDevice
                    )
                    voiceEngine.speakSummary(spoken, isVerificationMode: false)
                }
            }
        } else {
            let targetDevice = snapshot.resolveNewVoiceTaskTargetDevice(lastUsedOnlineDeviceId: lastUsedOnlineDeviceId)
            let targetDeviceId = targetDevice?.id ?? snapshot.activeDeviceId
            let targetDeviceName = targetDevice?.name ?? snapshot.activeDeviceName
            let targetIsCloud = (targetDevice?.kind ?? snapshot.activeDeviceKind) == .cloud
            let targetOnline = targetDevice?.isOnline ?? snapshot.activeDeviceOnline
            let link = WatchLinkState.resolve(
                isPhoneReachable: isVerificationMode ? true : isPhoneReachable,
                phoneOnline: hasSyncedFromPhone ? snapshot.phoneOnline : true,
                hostOnline: targetOnline,
                hostName: targetDeviceName
            )
            let effectiveLink = verifyLinkStateOverride ?? link
            let isQueued = !isVerificationMode && !effectiveLink.isOk
            let command = WatchRemoteCommand(
                kind: .createVoiceTask,
                deviceId: targetDeviceId,
                text: text
            )
            let newId = Self.placeholderTaskId(for: command)
            let newTitle = WatchRemoteCommand.derivedTaskTitle(from: text)

            isVoiceListening = false
            voiceCommittedText = ""
            voicePartialWord = ""
            isVoiceSheetPresented = false
            voiceEngine.cancelAll()

            if isQueued {
                let queued = WatchLocalQueuedMessage(
                    commandId: command.id,
                    cascadeId: newId,
                    deviceId: targetDeviceId,
                    isNewTask: true,
                    title: newTitle,
                    text: text,
                    createdAt: command.createdAt,
                    state: .queued,
                    rowReason: effectiveLink.queuedRowSuffix,
                    bubbleReason: effectiveLink.queuedBubbleSuffix
                )
                queuedMessages.append(queued)
                persistQueuedMessages()
                scheduleQueueExpiryCheckIfNeeded()
                sendQueuedMessageCommand(command)
                showToast(effectiveLink.queuedToastText, showsClockIcon: true)
            } else {
                let newSession = WatchSessionSnapshot(
                    cascadeId: newId,
                    title: newTitle,
                    status: .running,
                    isCloud: targetIsCloud,
                    currentStepIndex: 1,
                    totalSteps: 1,
                    statusSubtitle: "Starting…",
                    hostId: targetDeviceId,
                    hostName: targetDeviceName,
                    hostOnline: targetOnline,
                    recentMessages: [Self.sentBubble(for: command)]
                )
                snapshot.sessions.insert(newSession, at: 0)
                WatchHaptics.success()
                persistCachedSnapshot()
                sendQueuedMessageCommand(command)
                showToast("New task sent")
                if !isVerificationMode {
                    let spoken = WatchSpokenSummaryFormatter.taskDispatchedSummary(
                        targetTitle: newTitle,
                        isNewTask: true,
                        deviceName: targetDeviceName
                    )
                    voiceEngine.speakSummary(spoken, isVerificationMode: false)
                }
            }
        }
    }

    /// Retries a failed Watch-queued message (`Not sent · Send again`).
    public func retryQueuedMessage(commandId: String) {
        guard let idx = queuedMessages.firstIndex(where: { $0.commandId == commandId }) else { return }
        let existing = queuedMessages[idx]
        let targetSession = existing.isNewTask ? nil : snapshot.sessions.first(where: { $0.cascadeId == existing.cascadeId })
        let link = existing.isNewTask ? homeLinkState : linkState(for: targetSession)
        let freshCommand = WatchRemoteCommand(
            kind: existing.isNewTask ? .createVoiceTask : .sendVoiceReply,
            deviceId: existing.deviceId,
            cascadeId: existing.isNewTask ? nil : existing.cascadeId,
            text: existing.text
        )

        if link.isOk {
            queuedMessages.remove(at: idx)
            persistQueuedMessages()
            if !existing.isNewTask,
               let sIdx = snapshot.sessions.firstIndex(where: { $0.cascadeId == existing.cascadeId }) {
                let bubble = Self.sentBubble(for: freshCommand)
                snapshot.sessions[sIdx].recentMessages.append(bubble)
                echoSentMessage(bubble, in: existing.cascadeId)
                snapshot.sessions[sIdx].status = .running
                snapshot.sessions[sIdx].statusSubtitle = "Running"
                persistCachedSnapshot()
            }
            WatchHaptics.success()
            sendQueuedMessageCommand(freshCommand)
            showToast(existing.isNewTask ? "New task sent" : "Sent")
        } else {
            queuedMessages[idx] = WatchLocalQueuedMessage(
                commandId: freshCommand.id,
                cascadeId: existing.cascadeId,
                deviceId: existing.deviceId,
                isNewTask: existing.isNewTask,
                title: existing.title,
                text: existing.text,
                createdAt: freshCommand.createdAt,
                state: .queued,
                rowReason: link.queuedRowSuffix,
                bubbleReason: link.queuedBubbleSuffix
            )
            persistQueuedMessages()
            scheduleQueueExpiryCheckIfNeeded()
            sendQueuedMessageCommand(freshCommand)
            showToast(link.queuedToastText, showsClockIcon: true)
        }
    }

    // MARK: - Approval Actions (Whole-Command Guard + Wrist-Unlock Gate)

    /// Approval action (`W08` Hold to allow): requires `approval.canAllowOnWatch`, a live end-to-end path,
    /// AND an unlocked Apple Watch worn on wrist. Never queues via `transferUserInfo`.
    /// After Allow, dismisses `activeApprovalSheet` and returns to wherever the user came from (`navigationPath` preserved).
    public func approveCommand(_ approval: WatchPendingApproval) {
        guard approval.canAllowOnWatch else {
            WatchHaptics.failure()
            showToast("Open on iPhone to approve")
            return
        }

        let link = linkState(for: approval)
        if !isVerificationMode && link.isBlockedForApproval {
            WatchHaptics.failure()
            showToast(link.approvalBlockedReason ?? "Needs iPhone to approve")
            return
        }

        guard !isAuthorizingApproval else { return }
        isAuthorizingApproval = true
        Task { @MainActor [weak self] in
            guard let self else { return }
            let verified = await self.wristAuthorizer.verifyUnlockedOnWrist(
                reason: "Approve \(approval.cascadeTitle) command"
            )
            guard verified else {
                self.isAuthorizingApproval = false
                WatchHaptics.failure()
                self.showToast("Unlock Watch on wrist to approve")
                return
            }

            let command = WatchRemoteCommand(
                kind: .approveCommand,
                cascadeId: approval.cascadeId,
                stepIndex: approval.stepIndex,
                approvalRequestId: approval.requestId,
                approvalScope: .once,
                confirmedByVoice: false,
                wristVerified: true
            )

            if self.isVerificationMode {
                self.isAuthorizingApproval = false
                self.applyConfirmedApprovalLocally(approval)
                return
            }

            let ack = await self.sendLiveCommandWithReply(command)
            self.isAuthorizingApproval = false
            if let updated = ack.updatedSnapshot {
                self.applyReceivedSnapshot(updated)
            }
            guard ack.accepted else {
                WatchHaptics.failure()
                self.showToast(ack.reason ?? "Not sent · Try again")
                return
            }
            self.applyConfirmedApprovalLocally(approval)
        }
    }

    private func applyConfirmedApprovalLocally(_ approval: WatchPendingApproval) {
        if let idx = snapshot.sessions.firstIndex(where: { $0.cascadeId == approval.cascadeId }) {
            snapshot.sessions[idx].status = .running
            snapshot.sessions[idx].currentStepIndex = min(
                snapshot.sessions[idx].totalSteps,
                approval.stepIndex + 1
            )
            snapshot.sessions[idx].statusSubtitle = "Step \(snapshot.sessions[idx].currentStepIndex) of \(snapshot.sessions[idx].totalSteps)"
            snapshot.sessions[idx].pendingApproval = nil
        }
        let nextPending = snapshot.sessions.first(where: {
            $0.status == .waitingApproval && $0.pendingApproval != nil
        })?.pendingApproval
        if snapshot.activeApproval?.id == approval.id || snapshot.activeApproval == nil {
            snapshot.activeApproval = nextPending
        }
        let remainingWaiting = snapshot.sessions.filter { $0.status == .waitingApproval }.count
        activeApprovalSheet = nil
        WatchHaptics.success()
        persistCachedSnapshot()
        showToast(remainingWaiting > 0 ? "Allowed · \(remainingWaiting) more waiting" : "Allowed")
        if !isVerificationMode {
            let spoken = WatchSpokenSummaryFormatter.approvalResolvedSummary(approved: true, scope: .once)
            voiceEngine.speakSummary(spoken, isVerificationMode: false)
        }
    }

    public func denyCommand(_ approval: WatchPendingApproval) {
        let link = linkState(for: approval)
        if !isVerificationMode && link.isBlockedForApproval {
            WatchHaptics.failure()
            showToast(link.approvalBlockedReason ?? "Needs iPhone to approve")
            return
        }

        let command = WatchRemoteCommand(
            kind: .denyCommand,
            cascadeId: approval.cascadeId,
            stepIndex: approval.stepIndex,
            approvalRequestId: approval.requestId
        )

        if isVerificationMode {
            applyConfirmedDenialLocally(approval)
            return
        }

        guard !isAuthorizingApproval else { return }
        isAuthorizingApproval = true
        Task { @MainActor [weak self] in
            guard let self else { return }
            let ack = await self.sendLiveCommandWithReply(command)
            self.isAuthorizingApproval = false
            if let updated = ack.updatedSnapshot {
                self.applyReceivedSnapshot(updated)
            }
            guard ack.accepted else {
                WatchHaptics.failure()
                self.showToast(ack.reason ?? "Not sent · Try again")
                return
            }
            self.applyConfirmedDenialLocally(approval)
        }
    }

    private func applyConfirmedDenialLocally(_ approval: WatchPendingApproval) {
        if let idx = snapshot.sessions.firstIndex(where: { $0.cascadeId == approval.cascadeId }) {
            snapshot.sessions[idx].status = .idle
            snapshot.sessions[idx].statusSubtitle = "Denied"
            snapshot.sessions[idx].pendingApproval = nil
        }
        let nextPending = snapshot.sessions.first(where: {
            $0.status == .waitingApproval && $0.pendingApproval != nil
        })?.pendingApproval
        if snapshot.activeApproval?.id == approval.id || snapshot.activeApproval == nil {
            snapshot.activeApproval = nextPending
        }
        let remainingWaiting = snapshot.sessions.filter { $0.status == .waitingApproval }.count
        if navigationPath.last != .chat(cascadeId: approval.cascadeId) {
            navigationPath = [.chat(cascadeId: approval.cascadeId)]
        }
        activeApprovalSheet = nil
        persistCachedSnapshot()
        showToast(remainingWaiting > 0 ? "Denied · \(remainingWaiting) more waiting" : "Denied")
        if !isVerificationMode {
            let spoken = WatchSpokenSummaryFormatter.approvalResolvedSummary(approved: false, scope: .once)
            voiceEngine.speakSummary(spoken, isVerificationMode: false)
        }
    }

    public func replyByVoice(for approval: WatchPendingApproval) {
        activeApprovalSheet = nil
        openVoiceInput(for: approval.cascadeId)
    }

    /// Approval action (`W04` Proceed on Implementation Plan): requires live path + unlocked Watch on wrist.
    public func proceedPlan(cascadeId: String, artifact: WatchArtifactSummarySnapshot) {
        let link = linkState(for: session(for: cascadeId))
        if !isVerificationMode && link.isBlockedForApproval {
            WatchHaptics.failure()
            showToast(link.approvalBlockedReason ?? "Needs iPhone to approve")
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
                self.showToast("Unlock Watch on wrist to approve")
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
                self.showToast(ack.reason ?? "Not sent · Try again")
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
            WatchHaptics.failure()
            openOnPhone(cascadeId: cascadeId, target: .changes)
            return
        }
        let link = linkState(for: session(for: cascadeId))
        if !isVerificationMode && link.isBlockedForApproval {
            WatchHaptics.failure()
            showToast(link.approvalBlockedReason ?? "Needs iPhone to approve")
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
                self.showToast("Unlock Watch on wrist to approve")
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
                self.showToast(ack.reason ?? "Not sent · Try again")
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
        advertiseHandoff(cascadeId: cascadeId, target: target)
        sendCommand(
            WatchRemoteCommand(
                kind: .openOnPhone,
                cascadeId: cascadeId,
                handoffTarget: target
            )
        )
        if !isVerificationMode && !isPhoneReachable {
            showToast("Bring iPhone nearby")
        } else {
            showToast("Opened on iPhone")
        }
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

    /// The wrist went down or something covers the app. Stops asking iPhone for news, but lets a spoken
    /// summary finish: people listen to it with the wrist down.
    public func handleWatchSceneDidResignActive() {
        isSceneActive = false
        foregroundRefreshTask?.cancel()
        foregroundRefreshTask = nil
    }

    /// The app is about to be suspended, so nothing may be left waiting or hold the audio session.
    public func handleWatchSceneDidEnterBackground() {
        handleWatchSceneDidResignActive()
        if !isVoiceSheetPresented && voiceEngine.phase == .speaking {
            voiceEngine.stopSpeaking()
        }
        finishWaitingComplicationReload()
    }

    /// A waiting redraw would not run while the app is suspended.
    private func finishWaitingComplicationReload() {
        guard complicationReloadTask != nil else { return }
        reloadStatusComplication()
    }

    /// watchOS woke the app to hand over what iPhone sent, and may suspend it as soon as this returns.
    /// Waits until everything has arrived and is saved, so the watch face shows it.
    public func finishBackgroundDelivery() async {
        guard !isVerificationMode else { return }
        #if canImport(WatchConnectivity) && os(watchOS)
        let session = WCSession.default
        let deadline = ContinuousClock.now + Self.longestBackgroundDelivery
        while session.activationState != .activated || session.hasContentPending, ContinuousClock.now < deadline {
            guard (try? await Task.sleep(for: .milliseconds(100))) != nil else { break }
        }
        if let latest = WatchConnectivityCodec.decodeSnapshotPayload(session.receivedApplicationContext),
           !hasSyncedFromPhone || latest.generatedAt > snapshot.generatedAt {
            applyReceivedSnapshot(latest)
        }
        #endif
        if !isSceneActive { finishWaitingComplicationReload() }
        await snapshotPersistTask?.value
    }

    /// Re-checks `WCSession` state and cached applicationContext whenever the Watch app becomes active
    /// (e.g. wrist raise / returning from background) so stale `isReachable == false` states self-heal immediately,
    /// and starts asking iPhone for news (`WatchForegroundPolling`).
    public func handleWatchSceneDidBecomeActive() {
        guard !isVerificationMode else { return }
        isSceneActive = true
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
            refreshInitialSyncRunningState()
            session.activate()
            return
        }
        syncWatchSessionFlags(
            activated: true,
            reachable: session.isReachable,
            companionInstalled: session.isCompanionAppInstalled,
            needsUnlockAfterReboot: session.iOSDeviceNeedsUnlockAfterRebootForReachability
        )
        if let existing = WatchConnectivityCodec.decodeSnapshotPayload(session.receivedApplicationContext) {
            if !hasSyncedFromPhone || existing.generatedAt > snapshot.generatedAt || !existing.contentEquals(snapshot) {
                applyReceivedSnapshot(existing)
            }
        }
        if Date().timeIntervalSince(lastAutoRefreshAt) >= 1.5 {
            lastAutoRefreshAt = Date()
            requestRefreshFromPhone(userInitiated: false, focusCascadeId: focusedCascadeId)
        }
        #endif
    }

    private func startForegroundRefreshLoopIfNeeded() {
        foregroundRefreshTask?.cancel()
        guard !isVerificationMode, isSceneActive else {
            foregroundRefreshTask = nil
            return
        }
        foregroundRefreshTask = Task { @MainActor [weak self] in
            while !Task.isCancelled {
                guard let self, self.isSceneActive, !self.isVerificationMode else { break }
                try? await Task.sleep(for: .seconds(WatchForegroundPolling.tick))
                guard !Task.isCancelled, self.isSceneActive, !self.isVerificationMode else { break }
                guard self.isPhoneReachable,
                      !self.isRefreshingFromPhone,
                      !self.isAuthorizingApproval,
                      !self.isVoiceSheetPresented else {
                    continue
                }
                let openChatStatus = self.focusedCascadeId.map { self.session(for: $0)?.status ?? .idle }
                let polling = WatchForegroundPolling(
                    openChatStatus: openChatStatus,
                    hasActiveWork: self.snapshot.hasActiveWork
                )
                guard polling.isDue(
                    lastRequestAt: self.lastRefreshRequestedAt,
                    lastSnapshotAt: self.lastSnapshotAppliedAt,
                    now: Date()
                ) else { continue }
                self.requestRefreshFromPhone(
                    userInitiated: false,
                    allowColdWakeRetry: false,
                    focusCascadeId: self.focusedCascadeId
                )
            }
        }
    }

    public func requestRefreshFromPhone(
        userInitiated: Bool = false,
        allowColdWakeRetry: Bool = true,
        focusCascadeId: String? = nil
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
            refreshInitialSyncRunningState()
            session.activate()
            if userInitiated && hasSyncedFromPhone {
                showToast("Connecting to iPhone…")
            }
            return
        }

        syncWatchSessionFlags(
            activated: true,
            reachable: session.isReachable,
            companionInstalled: session.isCompanionAppInstalled,
            needsUnlockAfterReboot: session.iOSDeviceNeedsUnlockAfterRebootForReachability
        )

        // Pick up any background applicationContext snapshot that arrived while suspended.
        if let existing = WatchConnectivityCodec.decodeSnapshotPayload(session.receivedApplicationContext) {
            if !hasSyncedFromPhone || existing.generatedAt > snapshot.generatedAt || !existing.contentEquals(snapshot) {
                applyReceivedSnapshot(existing)
            }
        }

        guard session.isReachable else {
            isRefreshingFromPhone = false
            refreshInitialSyncRunningState()
            if userInitiated {
                showToast(unreachableSyncToastMessage)
            }
            return
        }

        let effectiveFocusId = focusCascadeId ?? focusedCascadeId
        guard let data = WatchConnectivityCodec.encodeCommand(
            WatchRemoteCommand(
                kind: .requestRefresh,
                cascadeId: effectiveFocusId,
                knownDetailStamp: effectiveFocusId.flatMap { detailStamps[$0] }
            )
        ) else {
            refreshInitialSyncRunningState()
            return
        }
        let payload: [String: Any] = [WatchConnectivityCodec.commandKey: data]
        isRefreshingFromPhone = true
        lastRefreshRequestedAt = Date()
        refreshInitialSyncRunningState()
        if userInitiated && hasSyncedFromPhone {
            showToast(!snapshot.phoneOnline ? "iPhone has no network" : "Syncing with iPhone…")
        }

        // Always send with a `replyHandler` so watchOS keeps the iPhone companion wake-up alive
        // and immediately returns the current projected snapshot without waiting on a slow Relay refresh.
        session.sendMessageNonisolated(
            payload,
            replyHandler: { [weak self] reply in
                let ack = WatchConnectivityCodec.decodeCommandAckPayload(reply)
                Task { @MainActor [weak self] in
                    guard let self else { return }
                    self.isRefreshingFromPhone = false
                    self.isPhoneReachable = true
                    if let updated = ack.updatedSnapshot {
                        self.applyReceivedSnapshot(updated, refetchesOpenChat: ack.sessionDetail == nil)
                        if let detail = ack.sessionDetail {
                            self.applyHydratedSessionDetail(detail, stamp: ack.detailStamp)
                        }
                    } else if !ack.accepted && allowColdWakeRetry {
                        self.scheduleColdWakeRefreshRetry()
                    }
                    self.refreshInitialSyncRunningState()
                }
            },
            errorHandler: { [weak self] _ in
                let activeSession = WCSession.default
                let activated = (activeSession.activationState == .activated)
                let reachable = activeSession.isReachable
                let companionInstalled = activeSession.isCompanionAppInstalled
                let needsUnlock = activeSession.iOSDeviceNeedsUnlockAfterRebootForReachability
                let fallbackContext = WatchConnectivityCodec.decodeSnapshotPayload(activeSession.receivedApplicationContext)
                Task { @MainActor [weak self] in
                    guard let self else { return }
                    self.isRefreshingFromPhone = false
                    self.syncWatchSessionFlags(
                        activated: activated,
                        reachable: reachable,
                        companionInstalled: companionInstalled,
                        needsUnlockAfterReboot: needsUnlock
                    )
                    if let fallbackContext, (!self.hasSyncedFromPhone || fallbackContext.generatedAt > self.snapshot.generatedAt) {
                        self.applyReceivedSnapshot(fallbackContext)
                    } else if userInitiated {
                        self.showToast(self.unreachableSyncToastMessage)
                    }
                    self.refreshInitialSyncRunningState()
                }
            }
        )
        #else
        refreshInitialSyncRunningState()
        if userInitiated && hasSyncedFromPhone {
            switch homeLinkState {
            case .phoneUnreachable:
                showToast("Open PocketIon on iPhone")
            case .phoneNoNetwork:
                showToast("iPhone has no network")
            case .ok, .hostOffline:
                showToast("Syncing with iPhone…")
            }
        }
        #endif
    }

    private var unreachableSyncToastMessage: String {
        if phoneNeedsUnlockAfterReboot {
            return "Unlock iPhone first"
        }
        if !isCompanionAppInstalled {
            return "Install PocketIon on iPhone"
        }
        return "Open PocketIon on iPhone"
    }

    private func scheduleColdWakeRefreshRetry() {
        refreshRetryTask?.cancel()
        isColdWakeRetryPending = true
        refreshInitialSyncRunningState()
        refreshRetryTask = Task { @MainActor [weak self] in
            try? await Task.sleep(for: .milliseconds(1200))
            guard !Task.isCancelled, let self else { return }
            self.isColdWakeRetryPending = false
            self.refreshInitialSyncRunningState()
            guard !self.hasSyncedFromPhone else { return }
            self.requestRefreshFromPhone(userInitiated: false, allowColdWakeRetry: false)
        }
    }

    fileprivate func syncWatchSessionFlags(
        activated: Bool,
        reachable: Bool,
        companionInstalled: Bool,
        needsUnlockAfterReboot: Bool,
        activationFinished: Bool = false
    ) {
        self.isWatchSessionActivated = activated
        if activationFinished || activated {
            self.isWatchSessionActivationInFlight = false
        }
        self.isPhoneReachable = reachable
        self.isCompanionAppInstalled = companionInstalled
        self.phoneNeedsUnlockAfterReboot = needsUnlockAfterReboot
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

    // MARK: - Path A Watch -> iPhone Speech-to-Text Dispatch

    private func dispatchCapturedAudioForTranscription(pcm: Data, purpose: WatchVoiceCapturePurpose) {
        guard !isVerificationMode else { return }
        let sessionId = activeVoiceSessionId ?? UUID().uuidString
        activeVoiceSessionId = sessionId
        voiceEngine.phase = .thinking

        #if canImport(WatchConnectivity) && os(watchOS)
        guard WCSession.isSupported() else {
            voiceEngine.phase = .idle
            launchNativeWatchDictationFallback()
            return
        }
        let session = WCSession.default
        guard session.activationState == .activated, session.isReachable else {
            voiceEngine.phase = .idle
            showToast("iPhone unreachable · tap to dictate")
            launchNativeWatchDictationFallback()
            return
        }

        let localeHint = Locale.preferredLanguages.first
        if pcm.count <= WatchVoiceEngine.inlineMessageByteLimit {
            let request = WatchVoiceAudioRequest(
                sessionId: sessionId,
                sampleRate: WatchVoiceEngine.defaultSampleRate,
                pcm16MonoData: pcm,
                localeHint: localeHint,
                purpose: purpose,
                isFinal: true
            )
            guard let payload = WatchConnectivityCodec.encodeVoiceAudioRequestPayload(request) else {
                voiceEngine.phase = .idle
                return
            }
            session.sendMessageNonisolated(
                payload,
                replyHandler: { [weak self] reply in
                    let decoded = WatchConnectivityCodec.decodeVoiceTranscriptResponsePayload(reply)
                    Task { @MainActor [weak self] in
                        guard let self else { return }
                        if let decoded {
                            self.applyVoiceTranscriptResponse(decoded)
                        } else {
                            self.voiceEngine.phase = .idle
                        }
                    }
                },
                errorHandler: { [weak self] _ in
                    Task { @MainActor [weak self] in
                        guard let self else { return }
                        self.voiceEngine.phase = .idle
                        self.showToast("Transcription retry needed")
                    }
                }
            )
        } else if let wavURL = WatchVoiceEngine.writeTempWAVFile(pcmData: pcm, sampleRate: WatchVoiceEngine.defaultSampleRate) {
            var metadata: [String: Any] = [
                WatchConnectivityCodec.voiceAudioFileKindKey: true,
                "sessionId": sessionId,
                "purpose": purpose.rawValue
            ]
            if let localeHint {
                metadata["localeHint"] = localeHint
            }
            session.transferFile(wavURL, metadata: metadata)
        } else {
            voiceEngine.phase = .idle
        }
        #endif
    }

    fileprivate func applyVoiceTranscriptResponse(_ response: WatchVoiceTranscriptResponse) {
        guard activeVoiceSessionId == nil || response.sessionId == activeVoiceSessionId else { return }
        voiceEngine.phase = .idle
        isVoiceListening = false

        if let errorMsg = response.errorMessage, response.committedText.isEmpty {
            showToast(errorMsg)
            return
        }

        let cleaned = response.committedText.trimmingCharacters(in: .whitespacesAndNewlines)
        if !cleaned.isEmpty {
            if voiceCommittedText.isEmpty {
                voiceCommittedText = cleaned
            } else {
                voiceCommittedText += " " + cleaned
            }
            voicePartialWord = response.partialText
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
                needsUnlockAfterReboot: session.iOSDeviceNeedsUnlockAfterRebootForReachability
            )
            if let existing = WatchConnectivityCodec.decodeSnapshotPayload(session.receivedApplicationContext) {
                applyReceivedSnapshot(existing)
            }
            requestRefreshFromPhone()
        } else {
            isWatchSessionActivationInFlight = true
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
        let unreachableReason = command.kind.requiresLivePathOnly
            ? "Needs iPhone to approve"
            : "iPhone not connected"
        #if canImport(WatchConnectivity) && os(watchOS)
        guard WCSession.isSupported() else {
            return WatchCommandAck(accepted: false, reason: unreachableReason)
        }
        let session = WCSession.default
        guard session.activationState == .activated, session.isReachable else {
            return WatchCommandAck(accepted: false, reason: unreachableReason)
        }
        guard let data = WatchConnectivityCodec.encodeCommand(command) else {
            return WatchCommandAck(accepted: false, reason: "Not sent · Try again")
        }
        let payload: [String: Any] = [WatchConnectivityCodec.commandKey: data]
        return await withCheckedContinuation { continuation in
            session.sendMessageNonisolated(
                payload,
                replyHandler: { reply in
                    let ack = WatchConnectivityCodec.decodeCommandAckPayload(reply)
                    continuation.resume(returning: ack)
                },
                errorHandler: { _ in
                    continuation.resume(returning: WatchCommandAck(accepted: false, reason: "Not sent · Try again"))
                }
            )
        }
        #else
        return WatchCommandAck(accepted: false, reason: unreachableReason)
        #endif
    }

    /// Sends a message-class command (`sendVoiceReply`, `createVoiceTask`) that is allowed to queue via `transferUserInfo`.
    private func sendQueuedMessageCommand(_ command: WatchRemoteCommand) {
        guard !isVerificationMode else { return }
        #if canImport(WatchConnectivity) && os(watchOS)
        guard WCSession.isSupported() else { return }
        let session = WCSession.default
        guard session.activationState == .activated,
              let data = WatchConnectivityCodec.encodeCommand(command) else { return }
        let payload: [String: Any] = [WatchConnectivityCodec.commandKey: data]
        if session.isReachable {
            session.sendMessageNonisolated(
                payload,
                replyHandler: { [weak self] reply in
                    let ack = WatchConnectivityCodec.decodeCommandAckPayload(reply)
                    Task { @MainActor [weak self] in self?.handleMessageAck(ack, for: command) }
                },
                errorHandler: { [weak self] _ in
                    // iPhone drops the second copy if this one did arrive.
                    WCSession.default.transferUserInfo([WatchConnectivityCodec.commandKey: data])
                    Task { @MainActor [weak self] in self?.keepUnsentMessage(command, as: .queued) }
                }
            )
        } else {
            session.transferUserInfo(payload)
        }
        #endif
    }

    private static func sentBubble(for command: WatchRemoteCommand) -> WatchChatBubbleItem {
        WatchChatBubbleItem(id: "sent-\(command.id)", isUser: true, isVoiceInput: true, text: command.text ?? "")
    }

    private static func placeholderTaskId(for command: WatchRemoteCommand) -> String {
        "cas-watch-\(command.id.prefix(6).lowercased())"
    }

    /// iPhone's answer to a reply or a new task.
    func handleMessageAck(_ ack: WatchCommandAck, for command: WatchRemoteCommand) {
        if !ack.accepted {
            keepUnsentMessage(command, as: .failed)
            WatchHaptics.failure()
            showToast(ack.reason ?? "Not sent · Try again")
        }
        if let updated = ack.updatedSnapshot { applyReceivedSnapshot(updated) }
    }

    /// Takes back "Sent": the message stays on the Watch as queued or as "Not sent · Send again".
    func keepUnsentMessage(_ command: WatchRemoteCommand, as state: WatchQueuedDeliveryState) {
        if let idx = queuedMessages.firstIndex(where: { $0.commandId == command.id }) {
            queuedMessages[idx].state = state
        } else {
            let isNewTask = command.kind == .createVoiceTask
            let bubbleId = Self.sentBubble(for: command).id
            let cascadeId = isNewTask ? Self.placeholderTaskId(for: command) : command.cascadeId ?? ""
            let text = command.text ?? ""
            let title = isNewTask
                ? WatchRemoteCommand.derivedTaskTitle(from: text)
                : session(for: cascadeId)?.title ?? ""
            queuedMessages.append(WatchLocalQueuedMessage(
                commandId: command.id,
                cascadeId: cascadeId,
                deviceId: command.deviceId,
                isNewTask: isNewTask,
                title: title,
                text: text,
                createdAt: command.createdAt,
                state: state,
                rowReason: WatchLinkState.phoneUnreachable.queuedRowSuffix,
                bubbleReason: WatchLinkState.phoneUnreachable.queuedBubbleSuffix
            ))
            if isNewTask {
                snapshot.sessions.removeAll { $0.cascadeId == cascadeId }
            } else if let idx = snapshot.sessions.firstIndex(where: { $0.cascadeId == cascadeId }) {
                snapshot.sessions[idx].recentMessages.removeAll { $0.id == bubbleId }
                transcripts[cascadeId] = transcripts[cascadeId]?.removingEcho(id: bubbleId)
            }
            persistCachedSnapshot()
        }
        persistQueuedMessages()
        scheduleQueueExpiryCheckIfNeeded()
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
        guard session.activationState == .activated,
              let data = WatchConnectivityCodec.encodeCommand(command) else { return false }
        let payload: [String: Any] = [WatchConnectivityCodec.commandKey: data]
        let canWait = command.kind.allowsOfflineQueueing
        if session.isReachable {
            session.sendMessageNonisolated(
                payload,
                replyHandler: nil,
                errorHandler: { _ in
                    if canWait { WCSession.default.transferUserInfo([WatchConnectivityCodec.commandKey: data]) }
                }
            )
        } else if canWait {
            session.transferUserInfo(payload)
        }
        return true
        #else
        return false
        #endif
    }

    fileprivate func applyReceivedSnapshot(_ nextSnapshot: WatchCompanionSnapshot, refetchesOpenChat: Bool = true) {
        guard !isVerificationMode else { return }
        if hasSyncedFromPhone && nextSnapshot.generatedAt < snapshot.generatedAt {
            return
        }
        let previousById = Dictionary(uniqueKeysWithValues: snapshot.sessions.map { ($0.cascadeId, $0) })
        let hadPriorSync = hasSyncedFromPhone
        let viewedChatCascadeIds = refetchesOpenChat ? openCascadeIds : []

        var mergedSnapshot = nextSnapshot
        var refreshViewedCascadeIds: [String] = []
        for idx in mergedSnapshot.sessions.indices {
            let incoming = mergedSnapshot.sessions[idx]
            guard !incoming.hasHydratedDetails,
                  let previous = previousById[incoming.cascadeId],
                  previous.hasHydratedDetails else {
                continue
            }
            // Preserve Watch-hydrated details across lightweight background pushes so the open
            // chat screen never flashes blank; re-fetch if step/status advanced while viewing.
            mergedSnapshot.sessions[idx].recentMessages = previous.recentMessages
            mergedSnapshot.sessions[idx].artifactSummary = previous.artifactSummary
            mergedSnapshot.sessions[idx].changes = previous.changes
            let unchangedProgress = previous.status == incoming.status
                && previous.currentStepIndex == incoming.currentStepIndex
                && previous.totalSteps == incoming.totalSteps
            if unchangedProgress {
                mergedSnapshot.sessions[idx].hasHydratedDetails = true
            } else if viewedChatCascadeIds.contains(incoming.cascadeId) {
                refreshViewedCascadeIds.append(incoming.cascadeId)
            }
        }

        for idx in mergedSnapshot.sessions.indices {
            (readMarks, mergedSnapshot.sessions[idx]) = readMarks.received(
                mergedSnapshot.sessions[idx], from: mergedSnapshot.generatedAt
            )
        }

        self.hasSyncedFromPhone = true
        self.lastSnapshotAppliedAt = Date()
        self.snapshot = mergedSnapshot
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
        reconcileQueuedMessages(against: mergedSnapshot)
        sweepExpiredQueuedMessages()
        persistCachedSnapshot()

        for cid in refreshViewedCascadeIds {
            requestSessionDetailIfNeeded(for: cid, force: true)
        }

        // Concise spoken feedback ONLY when Watch is actively foregrounded so background
        // `applicationContext` deliveries never wake `AVAudioSession` or speak unexpectedly.
        if isSceneActive && hadPriorSync && voiceEngine.phase == .idle && !isVoiceSheetPresented {
            for updated in mergedSnapshot.sessions {
                let prior = previousById[updated.cascadeId]?.status
                if prior == .running && (updated.status == .done || updated.status == .waitingApproval),
                   let summary = WatchSpokenSummaryFormatter.sessionUpdateSummary(for: updated) {
                    voiceEngine.speakSummary(summary, isVerificationMode: false)
                    break
                }
            }
        }
    }

    /// Reconciles Watch-local queued messages against iPhone-reported outbox status and confirmed bubbles.
    public func reconcileQueuedMessages(against nextSnapshot: WatchCompanionSnapshot) {
        guard !queuedMessages.isEmpty else { return }
        let statusByCommandId = Dictionary(
            uniqueKeysWithValues: nextSnapshot.queuedMessageStatuses.map { ($0.commandId, $0) }
        )
        var changed = false
        var remaining: [WatchLocalQueuedMessage] = []

        for var item in queuedMessages {
            if let reported = statusByCommandId[item.commandId] {
                switch reported.state {
                case .delivered:
                    changed = true
                    continue
                case .failed:
                    if item.state != .failed {
                        item.state = .failed
                        changed = true
                    }
                    remaining.append(item)
                    continue
                case .queued:
                    let updatedReason = !nextSnapshot.phoneOnline
                        ? "No network"
                        : "\(nextSnapshot.activeDeviceName) offline"
                    if item.bubbleReason != updatedReason || item.rowReason != updatedReason {
                        item.bubbleReason = updatedReason
                        item.rowReason = updatedReason
                        changed = true
                    }
                    remaining.append(item)
                    continue
                }
            }

            // Also resolve when the confirmed snapshot already contains the sent message / created session.
            let cleanedText = item.text.trimmingCharacters(in: .whitespacesAndNewlines)
            if item.isNewTask {
                if nextSnapshot.sessions.contains(where: { session in
                    session.title.caseInsensitiveCompare(item.title) == .orderedSame
                        || session.recentMessages.contains(where: {
                            $0.isUser && $0.deliveryState == nil && $0.text.trimmingCharacters(in: .whitespacesAndNewlines) == cleanedText
                        })
                }) {
                    changed = true
                    continue
                }
            } else if let matchedSession = nextSnapshot.sessions.first(where: { $0.cascadeId == item.cascadeId }) {
                if matchedSession.recentMessages.contains(where: {
                    $0.isUser && $0.deliveryState == nil && $0.text.trimmingCharacters(in: .whitespacesAndNewlines) == cleanedText
                }) {
                    changed = true
                    continue
                }
                if matchedSession.recentMessages.contains(where: {
                    $0.isUser && $0.deliveryState == .failed && $0.text.trimmingCharacters(in: .whitespacesAndNewlines) == cleanedText
                }) {
                    item.state = .failed
                    changed = true
                }
            }

            remaining.append(item)
        }

        if changed {
            queuedMessages = remaining
            persistQueuedMessages()
            scheduleQueueExpiryCheckIfNeeded()
        }
    }

    /// Expires queued Watch messages older than 15 minutes, cancelling pending `WCSession` transfers
    /// so stale replies are never delivered silently later.
    public func sweepExpiredQueuedMessages(now: Date = Date()) {
        guard !queuedMessages.isEmpty else { return }
        var changed = false
        for idx in queuedMessages.indices {
            guard queuedMessages[idx].state == .queued else { continue }
            if now.timeIntervalSince(queuedMessages[idx].createdAt) >= WatchRemoteCommand.messageQueueMaxAgeSeconds {
                let expiredId = queuedMessages[idx].commandId
                queuedMessages[idx].state = .failed
                cancelOutstandingUserInfoTransfer(commandId: expiredId)
                changed = true
            }
        }
        if changed {
            persistQueuedMessages()
        }
    }

    private func scheduleQueueExpiryCheckIfNeeded() {
        queueExpiryTask?.cancel()
        guard !isVerificationMode else { return }
        let activeQueued = queuedMessages.filter { $0.state == .queued }
        guard let earliest = activeQueued.map(\.createdAt).min() else { return }
        let remaining = max(1.0, WatchRemoteCommand.messageQueueMaxAgeSeconds - Date().timeIntervalSince(earliest))
        queueExpiryTask = Task { @MainActor [weak self] in
            try? await Task.sleep(for: .seconds(remaining))
            guard !Task.isCancelled, let self else { return }
            self.sweepExpiredQueuedMessages()
            self.scheduleQueueExpiryCheckIfNeeded()
        }
    }

    private func cancelOutstandingUserInfoTransfer(commandId: String) {
        #if canImport(WatchConnectivity) && os(watchOS)
        guard WCSession.isSupported() else { return }
        let session = WCSession.default
        guard session.activationState == .activated else { return }
        for transfer in session.outstandingUserInfoTransfers {
            if let cmd = WatchConnectivityCodec.decodeCommandPayload(transfer.userInfo),
               cmd.id == commandId {
                transfer.cancel()
            }
        }
        #endif
    }

    // MARK: - Local Snapshot Cache + Queued Messages + Complication Mirror

    private func persistQueuedMessages() {
        guard !isVerificationMode else { return }
        let encoder = JSONEncoder()
        encoder.dateEncodingStrategy = .iso8601
        if let data = try? encoder.encode(queuedMessages) {
            UserDefaults.standard.set(data, forKey: Self.queuedMessagesDefaultsKey)
        }
    }

    private static func loadQueuedMessages() -> [WatchLocalQueuedMessage] {
        guard let data = UserDefaults.standard.data(forKey: Self.queuedMessagesDefaultsKey) else {
            return []
        }
        let decoder = JSONDecoder()
        decoder.dateDecodingStrategy = .iso8601
        return (try? decoder.decode([WatchLocalQueuedMessage].self, from: data)) ?? []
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
        snapshotPersistTask = Task.detached(priority: .utility) {
            await previousPersist?.value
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
        let existingSnapshot = WatchConnectivityCodec.decodeSnapshotPayload(session.receivedApplicationContext)
        let weakStore = store
        Task { @MainActor in
            guard let weakStore else { return }
            weakStore.syncWatchSessionFlags(
                activated: activated,
                reachable: reachable,
                companionInstalled: companionInstalled,
                needsUnlockAfterReboot: needsUnlock,
                activationFinished: true
            )
            if let existingSnapshot {
                weakStore.applyReceivedSnapshot(existingSnapshot)
            }
            if activated {
                weakStore.requestRefreshFromPhone()
            }
        }
    }

    nonisolated func sessionReachabilityDidChange(_ session: WCSession) {
        let activated = (session.activationState == .activated)
        let reachable = session.isReachable
        let companionInstalled = session.isCompanionAppInstalled
        let needsUnlock = session.iOSDeviceNeedsUnlockAfterRebootForReachability
        let weakStore = store
        Task { @MainActor in
            guard let weakStore else { return }
            weakStore.syncWatchSessionFlags(
                activated: activated,
                reachable: reachable,
                companionInstalled: companionInstalled,
                needsUnlockAfterReboot: needsUnlock
            )
            weakStore.sweepExpiredQueuedMessages()
            if reachable {
                weakStore.requestRefreshFromPhone()
            }
        }
    }

    nonisolated func sessionCompanionStateDidChange(_ session: WCSession) {
        let activated = (session.activationState == .activated)
        let reachable = session.isReachable
        let companionInstalled = session.isCompanionAppInstalled
        let needsUnlock = session.iOSDeviceNeedsUnlockAfterRebootForReachability
        let weakStore = store
        Task { @MainActor in
            guard let weakStore else { return }
            weakStore.syncWatchSessionFlags(
                activated: activated,
                reachable: reachable,
                companionInstalled: companionInstalled,
                needsUnlockAfterReboot: needsUnlock
            )
            if reachable {
                weakStore.requestRefreshFromPhone()
            }
        }
    }

    nonisolated func session(_ session: WCSession, didReceiveApplicationContext applicationContext: [String: Any]) {
        guard let decoded = WatchConnectivityCodec.decodeSnapshotPayload(applicationContext) else { return }
        let activated = (session.activationState == .activated)
        let reachable = session.isReachable
        let companionInstalled = session.isCompanionAppInstalled
        let needsUnlock = session.iOSDeviceNeedsUnlockAfterRebootForReachability
        let weakStore = store
        Task { @MainActor in
            guard let weakStore else { return }
            weakStore.syncWatchSessionFlags(
                activated: activated,
                reachable: reachable,
                companionInstalled: companionInstalled,
                needsUnlockAfterReboot: needsUnlock
            )
            weakStore.applyReceivedSnapshot(decoded)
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
                weakStore.applyVoiceTranscriptResponse(transcript)
            }
            return
        }
        guard let decoded = WatchConnectivityCodec.decodeSnapshotPayload(message) else { return }
        let weakStore = store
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

    nonisolated func session(_ session: WCSession, didFinish fileTransfer: WCSessionFileTransfer, error: (any Error)?) {
        let fileURL = fileTransfer.file.fileURL
        if fileURL.lastPathComponent.hasPrefix("pocketion-watch-tx-") {
            try? FileManager.default.removeItem(at: fileURL)
        }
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
