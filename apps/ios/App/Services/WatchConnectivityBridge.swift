import Foundation
import AntigravityData
#if canImport(os)
import os
#endif
#if canImport(WatchConnectivity) && os(iOS)
import WatchConnectivity
#endif

/// Synchronizes live `AntigravitySessionStore` state from iPhone (`PocketIon`) to Apple Watch (`PocketIonWatch`)
/// over `WatchConnectivity`, and executes Watch remote actions (device switching, approval allow/deny,
/// voice reply, accept-all changes, and iPhone Handoff) directly on the live session store.
@MainActor
public final class WatchConnectivityBridge: NSObject {
    public static let shared = WatchConnectivityBridge()

    #if canImport(os)
    private nonisolated static let logger = Logger(
        subsystem: "com.thousandtimes.pocketion",
        category: "WatchConnectivity"
    )
    #endif

    private struct TrackedWatchMessage {
        let commandId: String
        var cascadeId: String?
        let messageText: String
        let createdAt: Date
    }

    private weak var attachedStore: AntigravitySessionStore?
    private var lastPushedSnapshot: WatchCompanionSnapshot?
    private var debounceTask: Task<Void, Never>?
    private var isAttached: Bool = false
    private var isActivated: Bool = false
    private var trackedWatchMessages: [String: TrackedWatchMessage] = [:]

    private override init() {
        super.init()
    }

    /// Registers `WCSession.default.delegate` and starts asynchronous activation at app startup
    /// (without blocking Frame 0 on snapshot projection or encoding) so watchOS background wakeups
    /// and `sendMessage` requests always find an activated companion bridge.
    public func activateEarly(store: AntigravitySessionStore) {
        self.attachedStore = store
        self.isAttached = true
        activateIfNeeded()
    }

    public func attach(store: AntigravitySessionStore) {
        self.attachedStore = store
        self.isAttached = true
        activateIfNeeded()
        sync(with: store, immediate: true, force: true)
    }

    public func activateIfNeeded() {
        #if canImport(WatchConnectivity) && os(iOS)
        guard WCSession.isSupported() else { return }
        let session = WCSession.default
        if session.delegate !== self {
            session.delegate = self
        }
        if !isActivated || session.activationState == .notActivated {
            session.activate()
            isActivated = true
        }
        #else
        isActivated = true
        #endif
    }

    public func sync(with store: AntigravitySessionStore, immediate: Bool = false, force: Bool = false) {
        self.attachedStore = store
        guard !store.isVerificationMode, isAttached else { return }
        activateIfNeeded()

        debounceTask?.cancel()
        if immediate {
            pushSnapshotNow(from: store, force: force)
            return
        }
        debounceTask = Task { @MainActor [weak self, weak store] in
            try? await Task.sleep(for: .milliseconds(250))
            guard !Task.isCancelled, let self, let store else { return }
            self.pushSnapshotNow(from: store, force: force)
        }
    }

    private func resolvedQueuedMessageStatuses(in store: AntigravitySessionStore, now: Date = Date()) -> [WatchQueuedMessageStatus] {
        // Prune old completed/expired tracking records so snapshot payloads stay compact.
        trackedWatchMessages = trackedWatchMessages.filter { _, entry in
            now.timeIntervalSince(entry.createdAt) < 900
        }
        var statuses: [WatchQueuedMessageStatus] = []
        for entry in trackedWatchMessages.values {
            let cid = entry.cascadeId
            let trimmedText = entry.messageText.trimmingCharacters(in: .whitespacesAndNewlines)
            if let cid,
               let failed = store.lastFailedSendByCascadeId[cid],
               failed.message.trimmingCharacters(in: .whitespacesAndNewlines) == trimmedText {
                statuses.append(WatchQueuedMessageStatus(commandId: entry.commandId, cascadeId: cid, state: .failed, updatedAt: now))
                continue
            }
            let steps = cid.flatMap { store.stepsByCascadeId[$0] } ?? []
            let matchingStep = steps.last(where: {
                $0.type == .userInput && ($0.userInput?.trimmingCharacters(in: .whitespacesAndNewlines) == trimmedText)
            })
            if let matchingStep {
                if matchingStep.isQueuedInOutbox || (cid != nil && store.retryingOutboxByCascadeId[cid!] != nil && matchingStep.status == .pending) {
                    statuses.append(WatchQueuedMessageStatus(commandId: entry.commandId, cascadeId: cid, state: .queued, updatedAt: now))
                } else {
                    statuses.append(WatchQueuedMessageStatus(commandId: entry.commandId, cascadeId: cid, state: .delivered, updatedAt: now))
                }
            } else if !store.isDeviceNetworkReachable {
                statuses.append(WatchQueuedMessageStatus(commandId: entry.commandId, cascadeId: cid, state: .queued, updatedAt: now))
            } else {
                statuses.append(WatchQueuedMessageStatus(commandId: entry.commandId, cascadeId: cid, state: .delivered, updatedAt: now))
            }
        }
        return statuses.sorted(by: { $0.commandId < $1.commandId })
    }

    private func projectSnapshot(from store: AntigravitySessionStore) -> WatchCompanionSnapshot {
        WatchCompanionProjector.project(
            from: store,
            queuedMessageStatuses: resolvedQueuedMessageStatuses(in: store)
        )
    }

    private func pushSnapshotNow(
        from store: AntigravitySessionStore,
        force: Bool = false,
        prebuiltSnapshot: WatchCompanionSnapshot? = nil
    ) {
        #if canImport(WatchConnectivity) && os(iOS)
        guard WCSession.isSupported() else { return }
        let session = WCSession.default
        // Allow live `sendMessage` delivery even when `isWatchAppInstalled` lags behind on standalone
        // Xcode watchOS installs (`WKRunsIndependentlyOfCompanionApp = true`) as long as the Watch is reachable.
        guard session.activationState == .activated,
              session.isPaired,
              (session.isWatchAppInstalled || session.isReachable) else {
            return
        }

        let snapshot = prebuiltSnapshot ?? projectSnapshot(from: store)
        if !force, let previous = lastPushedSnapshot, previous.contentEquals(snapshot) {
            return
        }
        guard let packed = WatchConnectivityCodec.compactSnapshotForWire(snapshot) else { return }

        let payload: [String: Any] = [WatchConnectivityCodec.snapshotKey: packed.data]
        var deliveredContext = false
        if session.isWatchAppInstalled {
            do {
                try session.updateApplicationContext(payload)
                deliveredContext = true
            } catch {
                #if canImport(os)
                Self.logger.error("updateApplicationContext failed (bytes=\(packed.data.count, privacy: .public)): \(error.localizedDescription, privacy: .public)")
                #endif
            }
        }
        if session.isReachable {
            let byteCount = packed.data.count
            session.sendMessageNonisolated(payload, replyHandler: nil) { error in
                #if canImport(os)
                Self.logger.error("sendMessage snapshot failed (bytes=\(byteCount, privacy: .public)): \(error.localizedDescription, privacy: .public)")
                #endif
                Task { @MainActor in
                    WatchConnectivityBridge.shared.lastPushedSnapshot = nil
                }
            }
            lastPushedSnapshot = packed.snapshot
        } else if deliveredContext {
            lastPushedSnapshot = packed.snapshot
        }
        #else
        let snapshot = prebuiltSnapshot ?? projectSnapshot(from: store)
        if !force, let previous = lastPushedSnapshot, previous.contentEquals(snapshot) {
            return
        }
        guard let packed = WatchConnectivityCodec.compactSnapshotForWire(snapshot) else { return }
        lastPushedSnapshot = packed.snapshot
        #endif
    }

    /// Applies an incoming `WatchRemoteCommand` from Apple Watch onto the attached `AntigravitySessionStore`.
    @discardableResult
    public func handleIncomingCommand(
        _ command: WatchRemoteCommand,
        deliveredViaQueuedTransfer: Bool = false,
        now: Date = Date()
    ) -> WatchCommandAck {
        guard let store = attachedStore else {
            return WatchCommandAck(accepted: false, reason: "PocketIon is not ready")
        }

        // Defense-in-depth: approval-class commands MUST be verified on an unlocked Watch worn on wrist.
        if command.kind.requiresWristUnlockApproval && !command.wristVerified {
            return WatchCommandAck(accepted: false, reason: "Unlock Watch on wrist to approve")
        }

        // Defense-in-depth: approvals require a live path, <= 30s freshness, online phone & host, and active pending step.
        if command.kind.requiresLivePathOnly {
            let validation = WatchApprovalCommandValidator.validate(
                command,
                in: store,
                deliveredViaQueuedTransfer: deliveredViaQueuedTransfer,
                now: now
            )
            guard validation.isAllowed else {
                let latestSnapshot = projectSnapshot(from: store)
                lastPushedSnapshot = nil
                pushSnapshotNow(from: store)
                return WatchCommandAck(
                    accepted: false,
                    reason: validation.rejectionReason ?? "Not sent · Try again",
                    updatedSnapshot: latestSnapshot
                )
            }
        }

        switch command.kind {
        case .selectDevice:
            applyDeviceSelection(command.deviceId, in: store)

        case .approveCommand:
            if let cascadeId = command.cascadeId, !cascadeId.isEmpty {
                NotificationCoordinator.shared.clearDeliveredNotifications(forCascadeId: cascadeId)
                if store.activeCascadeId != cascadeId {
                    store.selectCascade(cascadeId)
                }
            }
            let targetStepIdx = command.stepIndex ?? store.pendingWaitingStep?.stepIndex
            let pendingCmdText = store.pendingWaitingStep?.runCommand?.proposedCommandLine
                ?? store.pendingWaitingStep?.runCommand?.commandLine
                ?? ""
            let riskLevel = WatchApprovalRiskClassifier.classify(commandLine: pendingCmdText).level

            // Defense-in-depth: spoken auto-approval is strictly restricted to low-risk commands.
            if command.confirmedByVoice && !riskLevel.allowsVoiceConfirmation {
                return WatchCommandAck(accepted: false, reason: "Tap or Hold to approve")
            }

            if let resolvedIdx = targetStepIdx {
                switch command.approvalScope ?? .once {
                case .always where riskLevel.allowsAlwaysAllow:
                    store.resolveWaitingStep(stepIndex: resolvedIdx, decision: .alwaysAllow)
                case .session where riskLevel != .high:
                    store.resolveWaitingStep(stepIndex: resolvedIdx, decision: .allowInConversation)
                case .once, .session, .always:
                    store.approveWaitingCommandWithFaceID(stepIndex: resolvedIdx)
                }
            } else {
                store.approveWaitingCommandWithFaceID(stepIndex: command.stepIndex)
            }

        case .denyCommand:
            if let cascadeId = command.cascadeId, !cascadeId.isEmpty {
                NotificationCoordinator.shared.clearDeliveredNotifications(forCascadeId: cascadeId)
                if store.activeCascadeId != cascadeId {
                    store.selectCascade(cascadeId)
                }
            }
            store.denyWaitingCommand(stepIndex: command.stepIndex)

        case .sendVoiceReply:
            let trimmed = command.text?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
            guard !trimmed.isEmpty else {
                return WatchCommandAck(accepted: false, reason: "Empty message")
            }
            if let cascadeId = command.cascadeId, !cascadeId.isEmpty, store.activeCascadeId != cascadeId {
                store.selectCascade(cascadeId)
            }
            let resolvedCascadeId = (command.cascadeId?.isEmpty == false) ? command.cascadeId! : store.activeCascadeId
            trackedWatchMessages[command.id] = TrackedWatchMessage(
                commandId: command.id,
                cascadeId: resolvedCascadeId,
                messageText: trimmed,
                createdAt: now
            )
            store.composerDraftText = trimmed
            store.sendCurrentDraft()

        case .createVoiceTask:
            let trimmed = command.text?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
            guard !trimmed.isEmpty else {
                return WatchCommandAck(accepted: false, reason: "Empty request")
            }
            if let deviceId = command.deviceId, !deviceId.isEmpty {
                applyDeviceSelection(deviceId, in: store)
            }
            let title = WatchRemoteCommand.derivedTaskTitle(from: trimmed)
            store.createNewCascade(title: title, initialPrompt: trimmed)
            trackedWatchMessages[command.id] = TrackedWatchMessage(
                commandId: command.id,
                cascadeId: store.activeCascadeId,
                messageText: trimmed,
                createdAt: now
            )

        case .proceedPlan:
            if let cascadeId = command.cascadeId, !cascadeId.isEmpty, store.activeCascadeId != cascadeId {
                store.selectCascade(cascadeId)
            }
            let path = (command.artifactPath?.isEmpty == false)
                ? command.artifactPath!
                : "/brain/implementation_plan.md"
            store.approveArtifactPlan(artifactPath: path)

        case .acceptAllChanges:
            if let cascadeId = command.cascadeId, !cascadeId.isEmpty, store.activeCascadeId != cascadeId {
                store.selectCascade(cascadeId)
            }
            // Enforce the same <= 5 files & zero risk items gate on iPhone before accepting all diffs.
            let triage = WatchDiffTriageEngine.buildChangesSnapshot(from: store.activeTurnDiffs)
            guard triage.canAcceptAllOnWatch else {
                store.activeRoute = .turnDiffReview
                return WatchCommandAck(accepted: false, reason: "Review on iPhone")
            }
            store.acceptAllTurnDiffs()

        case .openOnPhone:
            if let cascadeId = command.cascadeId, !cascadeId.isEmpty {
                store.selectCascade(cascadeId)
                switch command.handoffTarget ?? .chat {
                case .chat:
                    store.activeRoute = .cascadeChat(cascadeId)
                case .artifact:
                    store.activeRoute = .planReview
                case .changes:
                    store.activeRoute = .turnDiffReview
                }
            }

        case .requestRefresh:
            let projected = projectSnapshot(from: store)
            let immediateSnapshot = WatchConnectivityCodec.compactSnapshotForWire(projected)?.snapshot ?? projected
            lastPushedSnapshot = nil
            pushSnapshotNow(from: store, force: true, prebuiltSnapshot: immediateSnapshot)
            Task { @MainActor [weak self, weak store] in
                guard let self, let store else { return }
                await store.refreshWorkspacesAndSummaries(forceFullSync: true)
                self.lastPushedSnapshot = nil
                self.pushSnapshotNow(from: store, force: true)
            }
            return WatchCommandAck(accepted: true, updatedSnapshot: immediateSnapshot)

        case .fetchSessionDetail:
            guard let cascadeId = command.cascadeId, !cascadeId.isEmpty else {
                return WatchCommandAck(accepted: false, reason: "Missing session id")
            }
            let detail = WatchCompanionProjector.projectSessionDetail(cascadeId: cascadeId, from: store)
            return WatchCommandAck(
                accepted: detail != nil,
                reason: detail == nil ? "Session unavailable" : nil,
                sessionDetail: detail
            )
        }

        // Push updated state back to Apple Watch immediately after applying mutation.
        let projected = projectSnapshot(from: store)
        let updatedSnapshot = WatchConnectivityCodec.compactSnapshotForWire(projected)?.snapshot ?? projected
        lastPushedSnapshot = nil
        pushSnapshotNow(from: store, force: true, prebuiltSnapshot: updatedSnapshot)
        return WatchCommandAck(accepted: true, updatedSnapshot: updatedSnapshot)
    }

    /// Async entry point used by live `WCSession` `replyHandler` calls so on-demand session detail fetches
    /// can hydrate bounded step history from disk or the origin host before replying to Apple Watch.
    public func handleIncomingCommandAsync(
        _ command: WatchRemoteCommand,
        deliveredViaQueuedTransfer: Bool = false,
        now: Date = Date()
    ) async -> WatchCommandAck {
        if command.kind == .fetchSessionDetail {
            guard let store = attachedStore else {
                return WatchCommandAck(accepted: false, reason: "PocketIon is not ready")
            }
            guard let cascadeId = command.cascadeId, !cascadeId.isEmpty else {
                return WatchCommandAck(accepted: false, reason: "Missing session id")
            }
            await store.hydrateStepsForWatchDetail(cascadeId: cascadeId)
            let detail = WatchCompanionProjector.projectSessionDetail(cascadeId: cascadeId, from: store)
            return WatchCommandAck(
                accepted: detail != nil,
                reason: detail == nil ? "Session unavailable" : nil,
                sessionDetail: detail
            )
        }
        return handleIncomingCommand(
            command,
            deliveredViaQueuedTransfer: deliveredViaQueuedTransfer,
            now: now
        )
    }

    private func applyDeviceSelection(_ deviceId: String?, in store: AntigravitySessionStore) {
        guard let deviceId, !deviceId.isEmpty else { return }
        if deviceId.lowercased() == "cloud" {
            store.selectHostScope(.antigravityCloud)
        } else if deviceId.lowercased() == "all" {
            store.selectHostScope(.allHosts)
        } else if let host = store.pairedLocalHosts.first(where: { $0.instanceId == deviceId || $0.hostname == deviceId }) {
            store.selectHostScope(.localHost(id: host.instanceId, name: host.hostname))
        } else {
            store.selectHostScope(.localHost(id: deviceId, name: deviceId))
        }
    }

    /// Handles Handoff (`NSUserActivity`) opened on iPhone from Apple Watch ("Open on iPhone").
    public func handleHandoffUserInfo(_ userInfo: [AnyHashable: Any], in store: AntigravitySessionStore) {
        guard let cascadeId = userInfo["cascadeId"] as? String, !cascadeId.isEmpty else { return }
        let targetRaw = (userInfo["target"] as? String) ?? WatchPhoneHandoffTarget.chat.rawValue
        let target = WatchPhoneHandoffTarget(rawValue: targetRaw) ?? .chat
        store.selectCascade(cascadeId)
        switch target {
        case .chat:
            store.activeRoute = .cascadeChat(cascadeId)
        case .artifact:
            store.activeRoute = .planReview
        case .changes:
            store.activeRoute = .turnDiffReview
        }
    }
}

#if canImport(WatchConnectivity) && os(iOS)
private final class WatchReplyHandlerBox: @unchecked Sendable {
    private let handler: ([String: Any]) -> Void

    init(_ handler: @escaping ([String: Any]) -> Void) {
        self.handler = handler
    }

    func send(_ payload: [String: Any]) {
        handler(payload)
    }
}

extension WatchConnectivityBridge: WCSessionDelegate {
    public nonisolated func session(
        _ session: WCSession,
        activationDidCompleteWith activationState: WCSessionActivationState,
        error: (any Error)?
    ) {
        guard activationState == .activated else { return }
        Task { @MainActor in
            if let store = WatchConnectivityBridge.shared.attachedStore {
                WatchConnectivityBridge.shared.lastPushedSnapshot = nil
                WatchConnectivityBridge.shared.sync(with: store, immediate: true)
            }
        }
    }

    public nonisolated func sessionDidBecomeInactive(_ session: WCSession) {}

    public nonisolated func sessionDidDeactivate(_ session: WCSession) {
        session.activate()
    }

    public nonisolated func sessionWatchStateDidChange(_ session: WCSession) {
        guard session.activationState == .activated,
              session.isPaired,
              (session.isWatchAppInstalled || session.isReachable) else { return }
        Task { @MainActor in
            if let store = WatchConnectivityBridge.shared.attachedStore {
                WatchConnectivityBridge.shared.lastPushedSnapshot = nil
                WatchConnectivityBridge.shared.sync(with: store, immediate: true, force: true)
            }
        }
    }

    public nonisolated func sessionReachabilityDidChange(_ session: WCSession) {
        guard session.isReachable else { return }
        Task { @MainActor in
            if let store = WatchConnectivityBridge.shared.attachedStore {
                WatchConnectivityBridge.shared.lastPushedSnapshot = nil
                WatchConnectivityBridge.shared.sync(with: store, immediate: true, force: true)
            }
        }
    }

    public nonisolated func session(_ session: WCSession, didReceiveMessage message: [String: Any]) {
        if let audioRequest = WatchConnectivityCodec.decodeVoiceAudioRequestPayload(message) {
            Task {
                let response = await WatchVoiceTranscriptionService.shared.transcribe(audioRequest)
                guard let payload = WatchConnectivityCodec.encodeVoiceTranscriptResponsePayload(response) else { return }
                let activeSession = WCSession.default
                if activeSession.activationState == .activated && activeSession.isReachable {
                    activeSession.sendMessageNonisolated(payload, replyHandler: nil, errorHandler: nil)
                }
            }
            return
        }
        guard let command = WatchConnectivityCodec.decodeCommandPayload(message) else { return }
        Task { @MainActor in
            WatchConnectivityBridge.shared.handleIncomingCommand(command)
        }
    }

    public nonisolated func session(
        _ session: WCSession,
        didReceiveMessage message: [String: Any],
        replyHandler: @escaping ([String: Any]) -> Void
    ) {
        if let audioRequest = WatchConnectivityCodec.decodeVoiceAudioRequestPayload(message) {
            let replyBox = WatchReplyHandlerBox(replyHandler)
            Task {
                let response = await WatchVoiceTranscriptionService.shared.transcribe(audioRequest)
                if let payload = WatchConnectivityCodec.encodeVoiceTranscriptResponsePayload(response) {
                    replyBox.send(payload)
                } else {
                    replyBox.send(["ack": false])
                }
            }
            return
        }
        let command = WatchConnectivityCodec.decodeCommandPayload(message)
        if let command {
            let replyBox = WatchReplyHandlerBox(replyHandler)
            Task { @MainActor in
                let ack = await WatchConnectivityBridge.shared.handleIncomingCommandAsync(
                    command,
                    deliveredViaQueuedTransfer: false
                )
                replyBox.send(WatchConnectivityCodec.encodeCommandAckPayload(ack))
            }
        } else {
            replyHandler(WatchConnectivityCodec.encodeCommandAckPayload(WatchCommandAck(accepted: false, reason: "Invalid command")))
        }
    }

    public nonisolated func session(_ session: WCSession, didReceive file: WCSessionFile) {
        let metadata = file.metadata ?? [:]
        guard (metadata[WatchConnectivityCodec.voiceAudioFileKindKey] as? Bool) == true else { return }
        let sessionId = (metadata["sessionId"] as? String) ?? UUID().uuidString
        let localeHint = metadata["localeHint"] as? String
        let purposeRaw = (metadata["purpose"] as? String) ?? WatchVoiceCapturePurpose.dictatePrompt.rawValue
        let purpose = WatchVoiceCapturePurpose(rawValue: purposeRaw) ?? .dictatePrompt

        // Copy synchronously before returning (WatchConnectivity removes file.fileURL right after delegate returns).
        let ext = file.fileURL.pathExtension.isEmpty ? "caf" : file.fileURL.pathExtension
        let stagedURL = FileManager.default.temporaryDirectory
            .appendingPathComponent("pocketion-watch-rx-\(UUID().uuidString).\(ext)")
        do {
            try FileManager.default.copyItem(at: file.fileURL, to: stagedURL)
        } catch {
            return
        }

        Task {
            defer { try? FileManager.default.removeItem(at: stagedURL) }
            let response = await WatchVoiceTranscriptionService.shared.transcribeAudioFile(
                at: stagedURL,
                sessionId: sessionId,
                localeHint: localeHint,
                purpose: purpose
            )
            guard let payload = WatchConnectivityCodec.encodeVoiceTranscriptResponsePayload(response) else { return }
            let activeSession = WCSession.default
            if activeSession.activationState == .activated && activeSession.isReachable {
                activeSession.sendMessageNonisolated(payload, replyHandler: nil, errorHandler: nil)
            }
        }
    }

    public nonisolated func session(_ session: WCSession, didReceiveUserInfo userInfo: [String: Any] = [:]) {
        guard let command = WatchConnectivityCodec.decodeCommandPayload(userInfo) else { return }
        // Approval-class commands NEVER execute from queued transferUserInfo deliveries.
        guard !command.kind.requiresLivePathOnly else { return }
        Task { @MainActor in
            _ = WatchConnectivityBridge.shared.handleIncomingCommand(
                command,
                deliveredViaQueuedTransfer: true
            )
        }
    }
}

private extension WCSession {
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
