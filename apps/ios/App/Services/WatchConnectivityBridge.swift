import Foundation
import AntigravityData
#if canImport(os)
import os
#endif
#if canImport(UIKit) && os(iOS)
import UIKit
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
        var isRejected = false
    }

    private static let minCoalescedPushInterval: TimeInterval = 0.35
    private static let interactiveRefreshBudgetSeconds: TimeInterval = 2.5

    private weak var attachedStore: AntigravitySessionStore?
    private var lastPushedSnapshot: WatchCompanionSnapshot?
    private var lastPushDispatchedAt: Date = .distantPast
    private var debounceTask: Task<Void, Never>?
    private var pendingForcePush: Bool = false
    private var isAttached: Bool = false
    private var isActivated: Bool = false
    private var trackedWatchMessages: [String: TrackedWatchMessage] = [:]

    private override init() {
        super.init()
    }

    private func bindStoreChangeHook(_ store: AntigravitySessionStore) {
        store.onWatchCompanionStateDidChange = { [weak self, weak store] immediate in
            guard let self, let store else { return }
            self.sync(with: store, immediate: immediate)
        }
    }

    /// Registers `WCSession.default.delegate` and starts asynchronous activation at app startup
    /// (without blocking Frame 0 on snapshot projection or encoding) so watchOS background wakeups
    /// and `sendMessage` requests always find an activated companion bridge.
    public func activateEarly(store: AntigravitySessionStore) {
        self.attachedStore = store
        self.isAttached = true
        bindStoreChangeHook(store)
        activateIfNeeded()
    }

    public func attach(store: AntigravitySessionStore) {
        self.attachedStore = store
        self.isAttached = true
        bindStoreChangeHook(store)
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

    /// Leading + bounded-interval (~350ms) coalesced sync so streaming bursts never starve Watch pushes,
    /// while urgent waiting-approval transitions (`immediate == true`) flush synchronously.
    public func sync(with store: AntigravitySessionStore, immediate: Bool = false, force: Bool = false) {
        self.attachedStore = store
        guard !store.isVerificationMode, isAttached else { return }
        activateIfNeeded()

        if immediate {
            debounceTask?.cancel()
            debounceTask = nil
            pendingForcePush = false
            pushSnapshotNow(from: store, force: force)
            return
        }

        let elapsed = Date().timeIntervalSince(lastPushDispatchedAt)
        if elapsed >= Self.minCoalescedPushInterval {
            debounceTask?.cancel()
            debounceTask = nil
            pendingForcePush = false
            pushSnapshotNow(from: store, force: force)
            return
        }

        pendingForcePush = pendingForcePush || force
        if debounceTask == nil {
            let remainingSeconds = max(0.05, Self.minCoalescedPushInterval - elapsed)
            debounceTask = Task { @MainActor [weak self, weak store] in
                try? await Task.sleep(nanoseconds: UInt64(remainingSeconds * 1_000_000_000))
                guard !Task.isCancelled, let self, let store else { return }
                let shouldForce = self.pendingForcePush
                self.pendingForcePush = false
                self.debounceTask = nil
                self.pushSnapshotNow(from: store, force: shouldForce)
            }
        }
    }

    private func resolvedQueuedMessageStatuses(in store: AntigravitySessionStore, now: Date = Date()) -> [WatchQueuedMessageStatus] {
        // Prune old completed/expired tracking records so snapshot payloads stay compact.
        trackedWatchMessages = trackedWatchMessages.filter { _, entry in
            now.timeIntervalSince(entry.createdAt) < 900
        }
        var statuses: [WatchQueuedMessageStatus] = []
        for entry in trackedWatchMessages.values {
            let cid = entry.cascadeId.map(store.currentCascadeId)
            let trimmedText = entry.messageText.trimmingCharacters(in: .whitespacesAndNewlines)
            if entry.isRejected {
                statuses.append(WatchQueuedMessageStatus(commandId: entry.commandId, cascadeId: cid, state: .failed, updatedAt: now))
                continue
            }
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
        prebuiltSnapshot: WatchCompanionSnapshot? = nil,
        suppressLiveMessage: Bool = false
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
        lastPushDispatchedAt = Date()

        let payload: [String: Any] = [WatchConnectivityCodec.snapshotKey: packed.data]
        var deliveredLive = false
        if !suppressLiveMessage && session.isReachable {
            let byteCount = packed.data.count
            session.sendMessageNonisolated(payload, replyHandler: nil) { error in
                #if canImport(os)
                Self.logger.error("sendMessage snapshot failed (bytes=\(byteCount, privacy: .public)): \(error.localizedDescription, privacy: .public)")
                #endif
                Task { @MainActor in
                    WatchConnectivityBridge.shared.lastPushedSnapshot = nil
                }
            }
            deliveredLive = true
            lastPushedSnapshot = packed.snapshot
        }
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
        if !deliveredLive && (deliveredContext || suppressLiveMessage) {
            lastPushedSnapshot = packed.snapshot
        }
        #else
        let snapshot = prebuiltSnapshot ?? projectSnapshot(from: store)
        if !force, let previous = lastPushedSnapshot, previous.contentEquals(snapshot) {
            return
        }
        guard let packed = WatchConnectivityCodec.compactSnapshotForWire(snapshot) else { return }
        lastPushDispatchedAt = Date()
        lastPushedSnapshot = packed.snapshot
        #endif
    }

    @MainActor
    private final class WatchRefreshRaceState {
        var completed: Bool = false
        var timedOut: Bool = false
    }

    /// Async fast-lane command handler used by `WCSessionDelegate` callbacks. Wraps background
    /// wakeups in `UIApplication.beginBackgroundTask`, waits briefly on cold-wake for transport
    /// readiness, prepares suspended connection pools via `ensureBackgroundActionTransportReady`,
    /// awaits approval/denial RPCs before returning `WatchCommandAck`, and races `.requestRefresh`
    /// against an interactive budget so `replyHandler` directly returns fresh live data.
    @discardableResult
    public func handleIncomingCommandAsync(
        _ command: WatchRemoteCommand,
        deliveredViaQueuedTransfer: Bool = false,
        replyWillDeliverSnapshot: Bool = false,
        now: Date = Date()
    ) async -> WatchCommandAck {
        #if canImport(UIKit) && os(iOS)
        let bgTaskBox = WatchBackgroundTaskBox()
        let startedId = UIApplication.shared.beginBackgroundTask(withName: "PocketIonWatchCommand") {
            bgTaskBox.endIfNeeded()
        }
        bgTaskBox.set(startedId)
        var keepBackgroundTaskAlive = false
        defer {
            if !keepBackgroundTaskAlive {
                bgTaskBox.endIfNeeded()
            }
        }
        #endif

        guard let store = attachedStore else {
            return WatchCommandAck(accepted: false, reason: "PocketIon is not ready")
        }

        // Wait briefly on cold-wake for live transport bootstrap before failing or executing.
        if !store.isVerificationMode,
           !store.hasLiveActionTransport,
           (!store.isInitialSessionCheckComplete || store.isConnectingToBackend) {
            for _ in 0..<60 {
                try? await Task.sleep(for: .milliseconds(50))
                if store.hasLiveActionTransport || store.isInitialSessionCheckComplete {
                    break
                }
            }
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
                let projected = projectSnapshot(from: store)
                let latestSnapshot = WatchConnectivityCodec.compactSnapshotForWire(projected)?.snapshot ?? projected
                lastPushedSnapshot = nil
                pushSnapshotNow(
                    from: store,
                    force: true,
                    prebuiltSnapshot: latestSnapshot,
                    suppressLiveMessage: replyWillDeliverSnapshot
                )
                return WatchCommandAck(
                    accepted: false,
                    reason: validation.rejectionReason ?? "Not sent · Try again",
                    updatedSnapshot: latestSnapshot
                )
            }
        }

        if store.isNetworkingSuspended {
            await store.ensureBackgroundActionTransportReady(reason: "watch-command")
        }

        switch command.kind {
        case .approveCommand:
            let targetCid = (command.cascadeId?.isEmpty == false) ? command.cascadeId! : store.activeCascadeId
            if !targetCid.isEmpty {
                NotificationCoordinator.shared.clearDeliveredNotifications(forCascadeId: targetCid)
            }
            let waitingStep = store.waitingStep(forCascadeId: targetCid, preferredStepIndex: command.stepIndex)
            let fallbackWaitingStep = waitingStep ?? store.pendingWaitingStep
            let summaryTitle = store.summaries.first(where: { $0.cascadeId == targetCid })?.pendingInteractionTitle
            let pendingCmdText = fallbackWaitingStep?.runCommand?.proposedCommandLine
                ?? fallbackWaitingStep?.runCommand?.commandLine
                ?? summaryTitle
                ?? ""
            let riskLevel = WatchApprovalRiskClassifier.classify(commandLine: pendingCmdText).level

            // Defense-in-depth: spoken auto-approval is strictly restricted to low-risk commands.
            if command.confirmedByVoice && !riskLevel.allowsVoiceConfirmation {
                return WatchCommandAck(accepted: false, reason: "Tap or Hold to approve")
            }

            let decision: InteractionDecision = {
                switch command.approvalScope ?? .once {
                case .always where riskLevel.allowsAlwaysAllow:
                    return .alwaysAllow
                case .session where riskLevel != .high:
                    return .allowInConversation
                case .once, .session, .always:
                    return .allowWithFaceID
                }
            }()

            let resolvedPreferredStepIndex: Int? = (waitingStep != nil)
                ? (command.stepIndex ?? waitingStep?.stepIndex)
                : nil
            let outcome = await store.resolveApprovalFromWatch(
                targetCid,
                allow: true,
                preferredStepIndex: resolvedPreferredStepIndex,
                decision: decision
            )
            let projected = projectSnapshot(from: store)
            let updatedSnapshot = WatchConnectivityCodec.compactSnapshotForWire(projected)?.snapshot ?? projected
            lastPushedSnapshot = nil
            pushSnapshotNow(
                from: store,
                force: true,
                prebuiltSnapshot: updatedSnapshot,
                suppressLiveMessage: replyWillDeliverSnapshot
            )
            if let reason = outcome.rejectionReason {
                return WatchCommandAck(
                    accepted: false,
                    reason: reason,
                    updatedSnapshot: updatedSnapshot
                )
            }
            return WatchCommandAck(accepted: true, updatedSnapshot: updatedSnapshot)

        case .denyCommand:
            let targetCid = (command.cascadeId?.isEmpty == false) ? command.cascadeId! : store.activeCascadeId
            if !targetCid.isEmpty {
                NotificationCoordinator.shared.clearDeliveredNotifications(forCascadeId: targetCid)
            }
            let waitingStep = store.waitingStep(forCascadeId: targetCid, preferredStepIndex: command.stepIndex)
            let resolvedPreferredStepIndex: Int? = (waitingStep != nil)
                ? (command.stepIndex ?? waitingStep?.stepIndex)
                : nil
            let outcome = await store.resolveApprovalFromWatch(
                targetCid,
                allow: false,
                preferredStepIndex: resolvedPreferredStepIndex,
                decision: .reject
            )
            let projected = projectSnapshot(from: store)
            let updatedSnapshot = WatchConnectivityCodec.compactSnapshotForWire(projected)?.snapshot ?? projected
            lastPushedSnapshot = nil
            pushSnapshotNow(
                from: store,
                force: true,
                prebuiltSnapshot: updatedSnapshot,
                suppressLiveMessage: replyWillDeliverSnapshot
            )
            if let reason = outcome.rejectionReason {
                return WatchCommandAck(
                    accepted: false,
                    reason: reason,
                    updatedSnapshot: updatedSnapshot
                )
            }
            return WatchCommandAck(accepted: true, updatedSnapshot: updatedSnapshot)

        case .proceedPlan:
            let targetCid = (command.cascadeId?.isEmpty == false) ? command.cascadeId! : store.activeCascadeId
            if !targetCid.isEmpty,
               store.waitingStep(forCascadeId: targetCid, preferredStepIndex: command.stepIndex) != nil {
                let outcome = await store.resolveApprovalFromWatch(
                    targetCid,
                    allow: true,
                    preferredStepIndex: command.stepIndex,
                    decision: .allowWithFaceID
                )
                let projected = projectSnapshot(from: store)
                let updatedSnapshot = WatchConnectivityCodec.compactSnapshotForWire(projected)?.snapshot ?? projected
                lastPushedSnapshot = nil
                pushSnapshotNow(
                    from: store,
                    force: true,
                    prebuiltSnapshot: updatedSnapshot,
                    suppressLiveMessage: replyWillDeliverSnapshot
                )
                if let reason = outcome.rejectionReason {
                    return WatchCommandAck(
                        accepted: false,
                        reason: reason,
                        updatedSnapshot: updatedSnapshot
                    )
                }
                return WatchCommandAck(accepted: true, updatedSnapshot: updatedSnapshot)
            }
            return handleIncomingCommand(
                command,
                deliveredViaQueuedTransfer: deliveredViaQueuedTransfer,
                replyWillDeliverSnapshot: replyWillDeliverSnapshot,
                now: now
            )

        case .requestRefresh:
            let focusCascadeId = command.cascadeId
            let raceState = WatchRefreshRaceState()
            let refreshTask = Task { @MainActor [weak self, weak store] in
                guard let self, let store else { return }
                await store.refreshForWatchSync(focusCascadeId: focusCascadeId)
                raceState.completed = true
                if raceState.timedOut {
                    self.lastPushedSnapshot = nil
                    self.pushSnapshotNow(from: store, force: true)
                    #if canImport(UIKit) && os(iOS)
                    bgTaskBox.endIfNeeded()
                    #endif
                }
            }

            let deadline = Date().addingTimeInterval(Self.interactiveRefreshBudgetSeconds)
            while !raceState.completed && Date() < deadline {
                try? await Task.sleep(for: .milliseconds(50))
            }
            if !raceState.completed {
                raceState.timedOut = true
                #if canImport(UIKit) && os(iOS)
                keepBackgroundTaskAlive = true
                #endif
                _ = refreshTask
            }

            let projected = projectSnapshot(from: store)
            let packed = WatchConnectivityCodec.compactSnapshotForWire(projected)
            let freshSnapshot = packed?.snapshot ?? projected
            lastPushedSnapshot = nil
            pushSnapshotNow(
                from: store,
                force: true,
                prebuiltSnapshot: freshSnapshot,
                suppressLiveMessage: replyWillDeliverSnapshot
            )
            let open = store.refreshedWatchDetail(
                for: focusCascadeId,
                knownStamp: command.knownDetailStamp,
                snapshotBytes: packed?.data.count ?? WatchConnectivityCodec.maxWirePayloadBytes
            )
            return WatchCommandAck(
                accepted: true,
                updatedSnapshot: freshSnapshot,
                sessionDetail: open?.detail,
                detailStamp: open?.stamp
            )

        case .fetchSessionDetail:
            guard let cascadeId = command.cascadeId, !cascadeId.isEmpty else {
                return WatchCommandAck(accepted: false, reason: "Missing session id")
            }
            let reply = if let cursor = command.beforeStepIndex {
                await store.watchEarlierHistory(for: cascadeId, beforeStepIndex: cursor)
            } else {
                await store.watchDetail(for: cascadeId)
            }
            return WatchCommandAck(
                accepted: reply.detail != nil,
                reason: reply.detail == nil ? "Session unavailable" : nil,
                sessionDetail: reply.detail,
                detailFailure: reply.failure
            )

        case .selectDevice, .sendVoiceReply, .createVoiceTask, .acceptAllChanges, .openOnPhone:
            if command.kind == .sendVoiceReply, let cascadeId = command.cascadeId, !cascadeId.isEmpty {
                await store.prepareReplyFromWatch(to: cascadeId)
            }
            let ack = handleIncomingCommand(
                command,
                deliveredViaQueuedTransfer: deliveredViaQueuedTransfer,
                replyWillDeliverSnapshot: replyWillDeliverSnapshot,
                now: now
            )
            #if canImport(UIKit) && os(iOS)
            if command.kind == .sendVoiceReply || command.kind == .createVoiceTask {
                // The Watch gets its answer now. Stay awake until the message is out, then report how it went.
                keepBackgroundTaskAlive = true
                Task { @MainActor [weak self, weak store] in
                    await store?.finishPendingSends()
                    if let self, let store { self.pushSnapshotNow(from: store) }
                    bgTaskBox.endIfNeeded()
                }
            }
            #endif
            return ack
        }
    }

    /// Applies an incoming `WatchRemoteCommand` from Apple Watch onto the attached `AntigravitySessionStore`.
    @discardableResult
    public func handleIncomingCommand(
        _ command: WatchRemoteCommand,
        deliveredViaQueuedTransfer: Bool = false,
        replyWillDeliverSnapshot: Bool = false,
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
                pushSnapshotNow(from: store, suppressLiveMessage: replyWillDeliverSnapshot)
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
            let targetCid = (command.cascadeId?.isEmpty == false) ? command.cascadeId! : store.activeCascadeId
            // The Watch may deliver one message twice, live and queued. Send it once.
            if trackedWatchMessages[command.id] == nil {
                let isAccepted = store.sendReplyFromWatch(trimmed, to: targetCid, messageId: command.id)
                trackedWatchMessages[command.id] = TrackedWatchMessage(
                    commandId: command.id,
                    cascadeId: targetCid,
                    messageText: trimmed,
                    createdAt: now,
                    isRejected: !isAccepted
                )
            }

        case .createVoiceTask:
            let trimmed = command.text?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
            guard !trimmed.isEmpty else {
                return WatchCommandAck(accepted: false, reason: "Empty request")
            }
            // Delivered twice, live and queued, must not start two tasks.
            if trackedWatchMessages[command.id] == nil {
                let previousScope = store.selectedHostScope
                if let deviceId = command.deviceId, !deviceId.isEmpty {
                    applyDeviceSelection(deviceId, in: store)
                }
                let taskId = store.createTaskFromWatch(
                    trimmed,
                    title: WatchRemoteCommand.derivedTaskTitle(from: trimmed)
                )
                if previousScope == .allHosts {
                    store.selectHostScope(.allHosts)
                }
                trackedWatchMessages[command.id] = TrackedWatchMessage(
                    commandId: command.id,
                    cascadeId: taskId,
                    messageText: trimmed,
                    createdAt: now,
                    isRejected: taskId == nil
                )
            }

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
            pushSnapshotNow(
                from: store,
                force: true,
                prebuiltSnapshot: immediateSnapshot,
                suppressLiveMessage: replyWillDeliverSnapshot
            )
            let focusCascadeId = command.cascadeId
            Task { @MainActor [weak self, weak store] in
                guard let self, let store else { return }
                await store.refreshForWatchSync(focusCascadeId: focusCascadeId)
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
        pushSnapshotNow(
            from: store,
            force: true,
            prebuiltSnapshot: updatedSnapshot,
            suppressLiveMessage: replyWillDeliverSnapshot
        )
        // Also reported in the snapshot, for messages that came through the queue and get no answer.
        let isRejected = trackedWatchMessages[command.id]?.isRejected == true
        return WatchCommandAck(
            accepted: !isRejected,
            reason: isRejected ? "Not sent · Try again" : nil,
            updatedSnapshot: updatedSnapshot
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
            _ = await WatchConnectivityBridge.shared.handleIncomingCommandAsync(
                command,
                deliveredViaQueuedTransfer: false,
                replyWillDeliverSnapshot: false
            )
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
                    deliveredViaQueuedTransfer: false,
                    replyWillDeliverSnapshot: true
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
            _ = await WatchConnectivityBridge.shared.handleIncomingCommandAsync(
                command,
                deliveredViaQueuedTransfer: true,
                replyWillDeliverSnapshot: false
            )
        }
    }
}

#if canImport(UIKit) && os(iOS)
private final class WatchBackgroundTaskBox: Sendable {
    private let taskId = OSAllocatedUnfairLock<UIBackgroundTaskIdentifier>(initialState: .invalid)

    func set(_ id: UIBackgroundTaskIdentifier) {
        taskId.withLock { $0 = id }
    }

    func endIfNeeded() {
        let id = taskId.withLock { current -> UIBackgroundTaskIdentifier in
            let previous = current
            current = .invalid
            return previous
        }
        if id != .invalid {
            Task { @MainActor in
                UIApplication.shared.endBackgroundTask(id)
            }
        }
    }
}
#endif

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
