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

    private static let interactiveRefreshBudgetSeconds: TimeInterval = 2.5
    private static let startCheckInterval: Duration = .milliseconds(100)
    /// About twelve seconds. A computer that doesn't answer by then is out of reach, and the Watch may be told.
    private static let longestStartInChecks = 120

    private weak var attachedStore: AntigravitySessionStore?
    private var lastPushedLiveSnapshot: WatchCompanionSnapshot?
    private var lastPushedContextSnapshot: WatchCompanionSnapshot?
    private var lastCheckedAt: Date = .distantPast
    private var lastContextPushDispatchedAt: Date = .distantPast
    private var debounceTask: Task<Void, Never>?
    private var isDebounceTaskImmediate: Bool = false
    /// Sends a change that was held back, in case nothing else happens that would send it.
    private var contextRetryTask: Task<Void, Never>?
    private var pendingImmediatePush: Bool = false
    private var pendingForcePush: Bool = false
    private var cachedSessionReachable: Bool = false
    private var isAttached: Bool = false
    private var isActivated: Bool = false
    /// An app that has just been started has no lists and no computer yet. Told to the Watch, that reads as "nothing
    /// there, all offline", and what the Watch asks for would be refused. So it is quiet until it knows.
    private var isStoreReady: Bool = false
    private var storeWait: Task<Void, Never>?
    private var hasLoggedUninstalledWatchWarning: Bool = false
    private var trackedWatchMessages: [String: TrackedWatchMessage] = [:]

    #if canImport(WatchConnectivity) && os(iOS)
    private struct PendingWireSnapshotPush: Sendable {
        let snapshot: WatchCompanionSnapshot
        let preencodedData: Data?
        let shouldSendLiveMessage: Bool
        let shouldUpdateApplicationContext: Bool
        let isWatchAppInstalled: Bool
    }

    /// Serializes Watch wire compaction (`JSONEncoder` + 48 KB budget trimming) and `WCSession` XPC
    /// delivery off the main thread while collapsing rapid bursts into the newest snapshot.
    private let wireWriter = LatestWinsAsyncWriter<PendingWireSnapshotPush>(
        label: "com.pocketion.watch-snapshot.wire",
        qos: .utility
    ) { job, _ in
        WatchConnectivityBridge.executeWirePushOffMain(job)
    }
    #endif

    /// Recordings from the Watch, each acted on once.
    private nonisolated static let voiceInbox = WatchVoiceInbox()
    /// Thread-safe bridge & Watch-side performance/battery telemetry aggregator.
    public nonisolated static let telemetry = WatchBridgeTelemetryRecorder()

    private override init() {
        super.init()
    }

    /// What the Watch reads comes in the language of this app.
    private var language: AppLanguage {
        SharedAppGroupLanguageStore.resolveIsChinese(
            explicitLanguageTag: attachedStore?.appearancePreferences.language.rawValue
        ) ? .zhHans : .english
    }

    private func bindStoreChangeHook(_ store: AntigravitySessionStore) {
        store.onWatchCompanionStateDidChange = { [weak self, weak store] immediate in
            guard let self, let store else { return }
            self.sync(with: store, immediate: immediate)
        }
        store.watchDiagnosticsLinesProvider = { [weak self] in
            self?.formatWatchDiagnosticsLines() ?? []
        }
    }

    /// Formats paired Watch bridge & Watch-side perf/battery telemetry for `connectionDiagnosticsReport()`.
    public func formatWatchDiagnosticsLines(now: Date = Date()) -> [String] {
        #if canImport(WatchConnectivity) && os(iOS)
        let isSupported = WCSession.isSupported()
        let session = isSupported ? WCSession.default : nil
        let isPaired = session?.isPaired ?? false
        let isInstalled = session?.isWatchAppInstalled ?? false
        let isReachable = (session?.activationState == .activated) ? (session?.isReachable ?? false) : cachedSessionReachable
        return Self.telemetry.formatDiagnosticLines(
            isPaired: isPaired,
            isWatchAppInstalled: isInstalled,
            isReachable: isReachable,
            now: now
        )
        #else
        return Self.telemetry.formatDiagnosticLines(
            isPaired: false,
            isWatchAppInstalled: false,
            isReachable: cachedSessionReachable,
            now: now
        )
        #endif
    }

    /// Registers `WCSession.default.delegate` and starts asynchronous activation at app startup
    /// (without blocking Frame 0 on snapshot projection or encoding) so watchOS background wakeups
    /// and `sendMessage` requests always find an activated companion bridge.
    public func activateEarly(store: AntigravitySessionStore) {
        self.attachedStore = store
        self.isAttached = true
        bindStoreChangeHook(store)
        activateIfNeeded()
        waitForStore()
    }

    /// The Watch hears of everything at once, as soon as there is something to hear.
    @discardableResult
    private func waitForStore() -> Task<Void, Never> {
        if let storeWait { return storeWait }
        let task = Task { @MainActor [weak self] in
            for _ in 0..<Self.longestStartInChecks {
                guard let store = self?.attachedStore, !store.isReadyForWatch else { break }
                try? await Task.sleep(for: Self.startCheckInterval)
            }
            guard let self else { return }
            self.isStoreReady = true
            if let store = self.attachedStore { self.sync(with: store, immediate: true, force: true) }
        }
        storeWait = task
        return task
    }

    private func becomesReady(within seconds: TimeInterval) async -> Bool {
        let deadline = Date().addingTimeInterval(seconds)
        while !isStoreReady, Date() < deadline {
            try? await Task.sleep(for: Self.startCheckInterval)
        }
        return isStoreReady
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
        // Once. The system says when it is done, and until then the state stays "not activated".
        if !isActivated {
            isActivated = true
            session.activate()
        }
        #else
        isActivated = true
        #endif
    }

    /// Battery-aware coalesced sync:
    /// - While the Watch app is open (`isReachable`), checks for changes at most once a second.
    /// - While it is closed, checks every 2s, ignores streamed text (`backgroundContextEquals`), sends
    ///   urgent changes (approvals, completion, connectivity) at once and the rest at most every 30s.
    /// - `immediate` skips the throttle wait, but ALWAYS yields asynchronously off the synchronous
    ///   `didSet` / navigation call stack so store mutations and chat opens never stall the UI frame.
    public func sync(with store: AntigravitySessionStore, immediate: Bool = false, force: Bool = false) {
        self.attachedStore = store
        guard !store.isVerificationMode, isAttached else { return }
        activateIfNeeded()
        guard isStoreReady else {
            waitForStore()
            return
        }

        pendingForcePush = pendingForcePush || force
        if immediate {
            pendingImmediatePush = true
            if !isDebounceTaskImmediate {
                debounceTask?.cancel()
                debounceTask = nil
            }
            if debounceTask == nil {
                isDebounceTaskImmediate = true
                debounceTask = Task { @MainActor [weak self, weak store] in
                    await Task.yield()
                    guard !Task.isCancelled, let self, let store else { return }
                    let shouldImmediate = self.pendingImmediatePush
                    let shouldForce = self.pendingForcePush
                    self.pendingImmediatePush = false
                    self.pendingForcePush = false
                    self.isDebounceTaskImmediate = false
                    self.debounceTask = nil
                    self.pushSnapshotNow(from: store, immediate: shouldImmediate, force: shouldForce)
                }
            }
            return
        }

        let rawDelay = WatchSyncDeliveryPolicy.checkDelay(
            isReachable: cachedSessionReachable,
            lastCheckedAt: lastCheckedAt,
            now: Date()
        )
        let scrollDeferral: TimeInterval = store.isUiBusyForPreload ? 0.25 : 0
        let effectiveDelay = max(rawDelay, scrollDeferral)

        if debounceTask == nil {
            isDebounceTaskImmediate = false
            debounceTask = Task { @MainActor [weak self, weak store] in
                if effectiveDelay > 0 {
                    try? await Task.sleep(for: .seconds(max(0.05, effectiveDelay)))
                } else {
                    await Task.yield()
                }
                guard !Task.isCancelled, let self, let store else { return }
                if !self.pendingImmediatePush && !self.pendingForcePush && store.isUiBusyForPreload {
                    try? await Task.sleep(for: .milliseconds(250))
                    guard !Task.isCancelled else { return }
                }
                let shouldImmediate = self.pendingImmediatePush
                let shouldForce = self.pendingForcePush
                self.pendingImmediatePush = false
                self.pendingForcePush = false
                self.isDebounceTaskImmediate = false
                self.debounceTask = nil
                self.pushSnapshotNow(from: store, immediate: shouldImmediate, force: shouldForce)
            }
        }
    }

    /// Sends what still waits for its turn. Call it before iOS suspends the app: the wait would only go on
    /// after the next launch, and the Watch would show the old state until then.
    public func flushHeldBackPush() {
        defer { protectBackgroundWireWrite() }
        guard debounceTask != nil || contextRetryTask != nil, let store = attachedStore else { return }
        debounceTask?.cancel()
        debounceTask = nil
        isDebounceTaskImmediate = false
        contextRetryTask?.cancel()
        contextRetryTask = nil
        let shouldForce = pendingForcePush
        pendingImmediatePush = false
        pendingForcePush = false
        pushSnapshotNow(from: store, immediate: true, force: shouldForce)
    }

    private func protectBackgroundWireWrite() {
        #if canImport(WatchConnectivity) && canImport(UIKit) && os(iOS)
        let bgTaskBox = BackgroundTaskBox()
        let startedId = UIApplication.shared.beginBackgroundTask(withName: "PocketIonWatchSnapshotWrite") {
            bgTaskBox.endIfNeeded()
        }
        guard startedId != .invalid else { return }
        bgTaskBox.set(startedId)
        let writer = wireWriter
        Task { @MainActor in
            await writer.drainAll()
            bgTaskBox.endIfNeeded()
        }
        #endif
    }

    private func scheduleContextRetry(after delay: TimeInterval, from store: AntigravitySessionStore) {
        guard contextRetryTask == nil else { return }
        contextRetryTask = Task { @MainActor [weak self, weak store] in
            try? await Task.sleep(for: .seconds(delay))
            guard !Task.isCancelled, let self, let store else { return }
            self.contextRetryTask = nil
            self.pushSnapshotNow(from: store)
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
            if let cid,
               store.queuedMessages.contains(where: {
                   $0.cascadeId == cid
                       && ($0.clientMessageId == AntigravitySessionStore.watchMessageId(entry.commandId)
                           || $0.text.trimmingCharacters(in: .whitespacesAndNewlines) == trimmedText)
               }) {
                // iPhone took ownership and projects this follow-up directly in `recentMessages`.
                statuses.append(WatchQueuedMessageStatus(commandId: entry.commandId, cascadeId: cid, state: .delivered, updatedAt: now))
                continue
            }
            let isRetrying = cid.map { store.retryingOutboxByCascadeId[$0] != nil } ?? false
            func isWaiting(_ step: CascadeStep) -> Bool { step.isQueuedInOutbox || (isRetrying && step.status == .pending) }
            let sameWords = (cid.flatMap { store.stepsByCascadeId[$0] } ?? []).filter {
                $0.type == .userInput && ($0.userInput?.trimmingCharacters(in: .whitespacesAndNewlines) == trimmedText)
            }
            // The same words may have been said before, and those did arrive.
            let matchingStep = sameWords.last { $0.clientMessageId == AntigravitySessionStore.watchMessageId(entry.commandId) }
                ?? sameWords.last(where: isWaiting) ?? sameWords.last
            if let matchingStep {
                if isWaiting(matchingStep) {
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

    private func projectSnapshot(
        from store: AntigravitySessionStore,
        preloadDetailCount: Int = WatchCompanionProjector.defaultPreloadedDetailCount
    ) -> WatchCompanionSnapshot {
        WatchCompanionProjector.project(
            from: store,
            preloadDetailCount: preloadDetailCount,
            queuedMessageStatuses: resolvedQueuedMessageStatuses(in: store)
        )
    }

    private func compactSnapshotOffMain(
        _ snapshot: WatchCompanionSnapshot
    ) async -> (snapshot: WatchCompanionSnapshot, data: Data)? {
        await Task.detached(priority: .userInitiated) {
            let start = ContinuousClock.now
            let packed = WatchConnectivityCodec.compactSnapshotForWire(snapshot)
            if let packed {
                let elapsed = start.duration(to: .now)
                let compactMs = max(0, Int(elapsed.components.seconds * 1000) + Int(elapsed.components.attoseconds / 1_000_000_000_000_000))
                WatchConnectivityBridge.telemetry.recordWireCompact(byteCount: packed.data.count, durationMs: compactMs)
            }
            return packed
        }.value
    }

    private func pushSnapshotNow(
        from store: AntigravitySessionStore,
        immediate: Bool = false,
        force: Bool = false,
        prebuiltSnapshot: WatchCompanionSnapshot? = nil,
        preencodedData: Data? = nil,
        suppressLiveMessage: Bool = false
    ) {
        guard isStoreReady else { return }
        let now = Date()
        lastCheckedAt = now
        #if canImport(WatchConnectivity) && os(iOS)
        guard WCSession.isSupported() else { return }
        let session = WCSession.default
        let isReachable = session.activationState == .activated && session.isReachable
        cachedSessionReachable = isReachable
        // Allow live `sendMessage` delivery even when `isWatchAppInstalled` lags behind on standalone
        // Xcode watchOS installs (`WKRunsIndependentlyOfCompanionApp = true`) as long as the Watch is reachable.
        guard session.activationState == .activated,
              session.isPaired,
              (session.isWatchAppInstalled || isReachable) else {
            if session.activationState == .activated && session.isPaired && !hasLoggedUninstalledWatchWarning {
                hasLoggedUninstalledWatchWarning = true
                #if canImport(os)
                let bundleId = Bundle.main.bundleIdentifier ?? "unknown"
                Self.logger.warning(
                    "Watch is paired but isWatchAppInstalled=false and isReachable=false; skipping push (bundle=\(bundleId, privacy: .public)). For local installs, embed PocketIonWatch inside PocketIon.app (--with-watch)."
                )
                #endif
            } else if immediate || force {
                #if canImport(os)
                let bundleId = Bundle.main.bundleIdentifier ?? "unknown"
                Self.logger.info(
                    "Skipped Watch snapshot push (bundle=\(bundleId, privacy: .public), state=\(session.activationState.rawValue, privacy: .public), paired=\(session.isPaired, privacy: .public), watchAppInstalled=\(session.isWatchAppInstalled, privacy: .public), reachable=\(isReachable, privacy: .public))"
                )
                #endif
            }
            return
        }
        hasLoggedUninstalledWatchWarning = false

        let isWatchAppInstalled = session.isWatchAppInstalled
        // When Watch is not actively open, project lightweight metadata only (zero streaming chat
        // or diff triage CPU work, tiny context payloads) while preserving pending approvals.
        let snapshot: WatchCompanionSnapshot = {
            if let prebuiltSnapshot {
                return isReachable ? prebuiltSnapshot : prebuiltSnapshot.strippedForBackgroundContext()
            }
            return projectSnapshot(
                from: store,
                preloadDetailCount: isReachable ? WatchCompanionProjector.defaultPreloadedDetailCount : 0
            )
        }()

        let decision = WatchSyncDeliveryPolicy.decide(
            snapshot: snapshot,
            lastLiveSnapshot: lastPushedLiveSnapshot,
            lastContextSnapshot: lastPushedContextSnapshot,
            lastContextDispatchedAt: lastContextPushDispatchedAt,
            now: now,
            isReachable: isReachable,
            isWatchAppInstalled: isWatchAppInstalled,
            suppressLiveMessage: suppressLiveMessage,
            immediate: immediate,
            force: force
        )

        if suppressLiveMessage && isReachable {
            // Caller already returned this exact snapshot via `replyHandler`.
            lastPushedLiveSnapshot = snapshot
        }
        if let delay = decision.contextRetryDelay {
            scheduleContextRetry(after: delay, from: store)
        }

        guard decision.shouldSendLiveMessage || decision.shouldUpdateApplicationContext else { return }

        if decision.shouldSendLiveMessage {
            lastPushedLiveSnapshot = snapshot
        }
        if decision.shouldUpdateApplicationContext {
            lastContextPushDispatchedAt = now
            lastPushedContextSnapshot = snapshot
            contextRetryTask?.cancel()
            contextRetryTask = nil
        }

        // Only reuse pre-encoded bytes when the snapshot was not stripped for background context.
        let reusableData: Data? = (isReachable && prebuiltSnapshot != nil) ? preencodedData : nil
        wireWriter.enqueue(
            PendingWireSnapshotPush(
                snapshot: snapshot,
                preencodedData: reusableData,
                shouldSendLiveMessage: decision.shouldSendLiveMessage,
                shouldUpdateApplicationContext: decision.shouldUpdateApplicationContext,
                isWatchAppInstalled: isWatchAppInstalled
            )
        )
        #else
        let snapshot = prebuiltSnapshot ?? projectSnapshot(from: store)
        if !force, let previous = lastPushedLiveSnapshot, previous.contentEquals(snapshot) {
            return
        }
        lastPushedLiveSnapshot = snapshot
        #endif
    }

    // Both remember what was read from the store, not the version cut down to fit. Compared with that
    // one, the next check would always see a change and send again.

    #if canImport(WatchConnectivity) && os(iOS)
    private func enqueueBackgroundContextFallback(with snapshot: WatchCompanionSnapshot) {
        let now = Date()
        lastContextPushDispatchedAt = now
        lastPushedContextSnapshot = snapshot
        contextRetryTask?.cancel()
        contextRetryTask = nil
        wireWriter.enqueue(
            PendingWireSnapshotPush(
                snapshot: snapshot,
                preencodedData: nil,
                shouldSendLiveMessage: false,
                shouldUpdateApplicationContext: true,
                isWatchAppInstalled: true
            )
        )
    }

    private nonisolated static func executeWirePushOffMain(_ job: PendingWireSnapshotPush) {
        guard WCSession.isSupported() else { return }
        let pushSignpost = WatchPerfSignpost.begin(WatchPerfSignpost.watchBridgeWirePush)
        defer { WatchPerfSignpost.end(WatchPerfSignpost.watchBridgeWirePush, pushSignpost) }
        let session = WCSession.default
        let data: Data
        if let preencoded = job.preencodedData {
            data = preencoded
        } else {
            let compactStart = ContinuousClock.now
            guard let packed = WatchConnectivityCodec.compactSnapshotForWire(job.snapshot) else {
                return
            }
            let elapsed = compactStart.duration(to: .now)
            let compactMs = max(0, Int(elapsed.components.seconds * 1000) + Int(elapsed.components.attoseconds / 1_000_000_000_000_000))
            Self.telemetry.recordWireCompact(byteCount: packed.data.count, durationMs: compactMs)
            data = packed.data
        }

        if job.shouldSendLiveMessage {
            Self.telemetry.recordLivePushSent()
            let byteCount = data.count
            let snapshot = job.snapshot
            session.sendMessageNonisolated(
                [WatchConnectivityCodec.snapshotKey: data],
                replyHandler: nil
            ) { error in
                Self.telemetry.recordLivePushFailed()
                #if canImport(os)
                Self.logger.error("sendMessage snapshot failed (bytes=\(byteCount, privacy: .public)): \(error.localizedDescription, privacy: .public)")
                #endif
                Task { @MainActor in
                    let bridge = WatchConnectivityBridge.shared
                    bridge.lastPushedLiveSnapshot = nil
                    // The Watch app has probably just closed. The background copy still gets through.
                    let isNews = bridge.lastPushedContextSnapshot.map {
                        $0.generatedAt < snapshot.generatedAt && !$0.backgroundContextEquals(snapshot)
                    } ?? true
                    guard isNews, WCSession.default.isWatchAppInstalled else { return }
                    bridge.enqueueBackgroundContextFallback(with: snapshot.strippedForBackgroundContext())
                }
            }
        }

        if job.shouldUpdateApplicationContext {
            do {
                try session.updateApplicationContext([WatchConnectivityCodec.snapshotKey: data])
                Self.telemetry.recordContextPush(succeeded: true)
                let dispatchedAt = Date()
                Task { @MainActor in
                    let bridge = WatchConnectivityBridge.shared
                    bridge.lastContextPushDispatchedAt = dispatchedAt
                }
            } catch {
                Self.telemetry.recordContextPush(succeeded: false)
                let byteCount = data.count
                #if canImport(os)
                Self.logger.error("updateApplicationContext failed (bytes=\(byteCount, privacy: .public)): \(error.localizedDescription, privacy: .public)")
                #endif
                let isWatchAppInstalled = job.isWatchAppInstalled
                Task { @MainActor in
                    let bridge = WatchConnectivityBridge.shared
                    bridge.lastPushedContextSnapshot = nil
                    if isWatchAppInstalled, let store = bridge.attachedStore {
                        bridge.scheduleContextRetry(after: 5.0, from: store)
                    }
                }
            }
        }
    }
    #endif

    @MainActor
    private final class WatchRefreshRaceState {
        var completed: Bool = false
        var timedOut: Bool = false
    }

    /// Async fast-lane command handler used by `WCSessionDelegate` callbacks. Wraps background
    /// wakeups in `UIApplication.beginBackgroundTask`, waits after a cold start until the lists and the
    /// computer are there, prepares suspended connection pools via `ensureBackgroundActionTransportReady`,
    /// awaits approval/denial RPCs before returning `WatchCommandAck`, and races `.requestRefresh`
    /// against an interactive budget so `replyHandler` directly returns fresh live data.
    @discardableResult
    public func handleIncomingCommandAsync(
        _ command: WatchRemoteCommand,
        deliveredViaQueuedTransfer: Bool = false,
        replyWillDeliverSnapshot: Bool = false,
        now: Date = Date()
    ) async -> WatchCommandAck {
        Self.telemetry.recordCommandReceived(watchTelemetry: command.watchTelemetry)
        #if canImport(UIKit) && os(iOS)
        LaunchMotion.appWorks()
        let bgTaskBox = BackgroundTaskBox()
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
            return .refused(.notReady, language)
        }

        // An app that has just been started knows neither the request nor the computer yet.
        let arrival = Date()
        if !isStoreReady {
            let start = waitForStore()
            if command.kind == .requestRefresh {
                // The Watch keeps what it shows, and asks again.
                guard await becomesReady(within: Self.interactiveRefreshBudgetSeconds) else {
                    return .refused(.notReady, language)
                }
            } else {
                await start.value
            }
        }
        // The wait counts: an approval that got too old meanwhile is too old.
        let now = now.addingTimeInterval(Date().timeIntervalSince(arrival))

        // Defense-in-depth: approval-class commands MUST be verified on an unlocked Watch worn on wrist.
        if command.kind.requiresWristUnlockApproval && !command.wristVerified {
            return .refused(.unlockWatch, language)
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
                let packed = await compactSnapshotOffMain(projected)
                let latestSnapshot = packed?.snapshot ?? projected
                lastPushedLiveSnapshot = nil
                pushSnapshotNow(
                    from: store,
                    immediate: true,
                    force: true,
                    prebuiltSnapshot: latestSnapshot,
                    preencodedData: packed?.data,
                    suppressLiveMessage: replyWillDeliverSnapshot
                )
                return .refused(validation.refusal ?? .notSent, language, updatedSnapshot: latestSnapshot)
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
            // Risk is judged on the request the Watch showed; an unknown one counts as high.
            let shownStep = store.waitingStep(forCascadeId: targetCid, requestId: command.approvalRequestId)
            let riskLevel = shownStep
                .flatMap { WaitingInteractionPreviewFormatter.formatPreview(step: $0, includeSubagentRole: false) }
                .map { WatchApprovalRiskClassifier.classify(commandLine: $0).level } ?? .high

            // Defense-in-depth: spoken auto-approval is strictly restricted to low-risk commands.
            if command.confirmedByVoice && !riskLevel.allowsVoiceConfirmation {
                return .refused(.notSent, language)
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

            let outcome = await store.resolveApprovalFromWatch(
                targetCid,
                requestId: command.approvalRequestId,
                allow: true,
                decision: decision
            )
            let projected = projectSnapshot(from: store)
            let packed = await compactSnapshotOffMain(projected)
            let updatedSnapshot = packed?.snapshot ?? projected
            lastPushedLiveSnapshot = nil
            pushSnapshotNow(
                from: store,
                immediate: true,
                force: true,
                prebuiltSnapshot: updatedSnapshot,
                preencodedData: packed?.data,
                suppressLiveMessage: replyWillDeliverSnapshot
            )
            if let refusal = outcome.refusal {
                return .refused(refusal, language, updatedSnapshot: updatedSnapshot)
            }
            return WatchCommandAck(accepted: true, updatedSnapshot: updatedSnapshot)

        case .denyCommand:
            let targetCid = (command.cascadeId?.isEmpty == false) ? command.cascadeId! : store.activeCascadeId
            if !targetCid.isEmpty {
                NotificationCoordinator.shared.clearDeliveredNotifications(forCascadeId: targetCid)
            }
            let outcome = await store.resolveApprovalFromWatch(
                targetCid,
                requestId: command.approvalRequestId,
                allow: false,
                decision: .reject
            )
            let projected = projectSnapshot(from: store)
            let packed = await compactSnapshotOffMain(projected)
            let updatedSnapshot = packed?.snapshot ?? projected
            lastPushedLiveSnapshot = nil
            pushSnapshotNow(
                from: store,
                immediate: true,
                force: true,
                prebuiltSnapshot: updatedSnapshot,
                preencodedData: packed?.data,
                suppressLiveMessage: replyWillDeliverSnapshot
            )
            if let refusal = outcome.refusal {
                return .refused(refusal, language, updatedSnapshot: updatedSnapshot)
            }
            return WatchCommandAck(accepted: true, updatedSnapshot: updatedSnapshot)

        case .proceedPlan:
            let targetCid = (command.cascadeId?.isEmpty == false) ? command.cascadeId! : store.activeCascadeId
            if !targetCid.isEmpty,
               let waitingStep = store.waitingStep(forCascadeId: targetCid, preferredStepIndex: command.stepIndex) {
                // The Watch showed the plan, not this action, so the plan's Proceed must not run it.
                guard waitingStep.asksOnlyForReview else {
                    return .refused(.onlyOnIPhone, language)
                }
                let outcome = await store.proceedPlanFromWatch(targetCid, preferredStepIndex: command.stepIndex)
                let projected = projectSnapshot(from: store)
                let packed = await compactSnapshotOffMain(projected)
                let updatedSnapshot = packed?.snapshot ?? projected
                lastPushedLiveSnapshot = nil
                pushSnapshotNow(
                    from: store,
                    immediate: true,
                    force: true,
                    prebuiltSnapshot: updatedSnapshot,
                    preencodedData: packed?.data,
                    suppressLiveMessage: replyWillDeliverSnapshot
                )
                if let refusal = outcome.refusal {
                    return .refused(refusal, language, updatedSnapshot: updatedSnapshot)
                }
                return WatchCommandAck(accepted: true, updatedSnapshot: updatedSnapshot)
            }
            return handleIncomingCommand(
                command,
                deliveredViaQueuedTransfer: deliveredViaQueuedTransfer,
                replyWillDeliverSnapshot: replyWillDeliverSnapshot,
                now: now
            )

        case .answerQuestion:
            guard let cascadeId = command.cascadeId, !cascadeId.isEmpty else {
                return WatchCommandAck(accepted: false, reason: "Missing session id")
            }
            NotificationCoordinator.shared.clearDeliveredNotifications(forCascadeId: cascadeId)
            let outcome = await store.answerQuestionFromWatch(
                cascadeId,
                requestId: command.approvalRequestId,
                answers: command.answers ?? [],
                ownWords: command.text
            )
            let projected = projectSnapshot(from: store)
            let packed = await compactSnapshotOffMain(projected)
            let updatedSnapshot = packed?.snapshot ?? projected
            lastPushedLiveSnapshot = nil
            pushSnapshotNow(
                from: store,
                immediate: true,
                force: true,
                prebuiltSnapshot: updatedSnapshot,
                preencodedData: packed?.data,
                suppressLiveMessage: replyWillDeliverSnapshot
            )
            return WatchCommandAck(
                accepted: outcome == .resolved,
                reason: outcome.refusal?.words(language),
                updatedSnapshot: updatedSnapshot,
                answeredRequestId: outcome == .resolved ? command.approvalRequestId : nil
            )

        case .requestRefresh:
            let focusCascadeId = command.cascadeId
            let raceState = WatchRefreshRaceState()
            let refreshTask = Task { @MainActor [weak self, weak store] in
                guard let self, let store else { return }
                await store.refreshForWatchSync(focusCascadeId: focusCascadeId)
                raceState.completed = true
                if raceState.timedOut {
                    self.pushSnapshotNow(from: store, immediate: true, force: false)
                    #if canImport(WatchConnectivity) && os(iOS)
                    await self.wireWriter.drainAll()
                    #endif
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
            let packed = await compactSnapshotOffMain(projected)
            let freshSnapshot = packed?.snapshot ?? projected
            pushSnapshotNow(
                from: store,
                immediate: true,
                force: !replyWillDeliverSnapshot,
                prebuiltSnapshot: freshSnapshot,
                preencodedData: packed?.data,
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

        case .markRead:
            guard let cascadeId = command.cascadeId, !cascadeId.isEmpty else {
                return WatchCommandAck(accepted: false, reason: "Missing session id")
            }
            let isRead = await store.markReadFromWatch(cascadeId, upToStep: command.stepIndex)
            pushSnapshotNow(from: store, immediate: true)
            // In the background nothing else tells the island and the widgets.
            LiveActivityCoordinator.shared.sync(with: store)
            return WatchCommandAck(accepted: isRead)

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
                    if let self, let store {
                        self.pushSnapshotNow(from: store, immediate: true)
                        #if canImport(WatchConnectivity) && os(iOS)
                        await self.wireWriter.drainAll()
                        #endif
                    }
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
            return .refused(.notReady, language)
        }

        // Defense-in-depth: approval-class commands MUST be verified on an unlocked Watch worn on wrist.
        if command.kind.requiresWristUnlockApproval && !command.wristVerified {
            return .refused(.unlockWatch, language)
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
                lastPushedLiveSnapshot = nil
                pushSnapshotNow(from: store, immediate: true, suppressLiveMessage: replyWillDeliverSnapshot)
                return .refused(validation.refusal ?? .notSent, language, updatedSnapshot: latestSnapshot)
            }
        }

        switch command.kind {
        case .selectDevice:
            applyDeviceSelection(command.deviceId, in: store)

        case .approveCommand, .denyCommand, .markRead, .answerQuestion:
            // These wait for the host's answer; only `handleIncomingCommandAsync` can report it.
            return .refused(.notSent, language)

        case .sendVoiceReply:
            let trimmed = command.text?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
            guard !trimmed.isEmpty else {
                return .refused(.notSent, language)
            }
            let targetCid = (command.cascadeId?.isEmpty == false) ? command.cascadeId! : store.activeCascadeId
            // The Watch may deliver one message twice, live and queued. Send it once.
            if trackedWatchMessages[command.id] == nil {
                let isAccepted = !command.isMessageExpired(now: now)
                    && store.sendReplyFromWatch(trimmed, to: targetCid, messageId: command.id)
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
                return .refused(.notSent, language)
            }
            // Delivered twice, live and queued, must not start two tasks.
            if trackedWatchMessages[command.id] == nil {
                let taskId = command.isMessageExpired(now: now) ? nil : createTask(trimmed, on: command.deviceId, in: store)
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
                return .refused(.onlyOnIPhone, language)
            }
            store.acceptAllTurnDiffs()

        case .openOnPhone:
            if let cascadeId = command.cascadeId, !cascadeId.isEmpty {
                store.openFromWatch(cascadeId, target: command.handoffTarget ?? .chat, path: command.artifactPath)
            }

        case .requestRefresh:
            let projected = projectSnapshot(from: store)
            let packed = WatchConnectivityCodec.compactSnapshotForWire(projected)
            let immediateSnapshot = packed?.snapshot ?? projected
            pushSnapshotNow(
                from: store,
                immediate: true,
                force: !replyWillDeliverSnapshot,
                prebuiltSnapshot: immediateSnapshot,
                preencodedData: packed?.data,
                suppressLiveMessage: replyWillDeliverSnapshot
            )
            let focusCascadeId = command.cascadeId
            Task { @MainActor [weak self, weak store] in
                guard let self, let store else { return }
                await store.refreshForWatchSync(focusCascadeId: focusCascadeId)
                self.pushSnapshotNow(from: store, immediate: true, force: false)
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
        let packed = WatchConnectivityCodec.compactSnapshotForWire(projected)
        let updatedSnapshot = packed?.snapshot ?? projected
        lastPushedLiveSnapshot = nil
        pushSnapshotNow(
            from: store,
            immediate: true,
            force: true,
            prebuiltSnapshot: updatedSnapshot,
            preencodedData: packed?.data,
            suppressLiveMessage: replyWillDeliverSnapshot
        )
        // Also reported in the snapshot, for messages that came through the queue and get no answer.
        let isRejected = trackedWatchMessages[command.id]?.isRejected == true
        return WatchCommandAck(
            accepted: !isRejected,
            reason: isRejected ? WatchRefusal.notSent.words(language) : nil,
            updatedSnapshot: updatedSnapshot
        )
    }

    private func createTask(_ words: String, on deviceId: String?, in store: AntigravitySessionStore) -> String? {
        let previousScope = store.selectedHostScope
        applyDeviceSelection(deviceId, in: store)
        defer {
            // Starting a task never changes the choice.
            if store.selectedHostScope != previousScope { store.selectHostScope(previousScope) }
        }
        return store.createTaskFromWatch(words, title: WatchRemoteCommand.derivedTaskTitle(from: words))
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

    private func voiceLocaleContext(for request: WatchVoiceAudioRequest) -> WatchVoiceLocalePlan.Context {
        let savedPreference = VoiceDictationLanguage.fromTag(
            UserDefaults.standard.string(forKey: "antigravity.voice.dictationLanguage")
        )
        let lastDetected = UserDefaults.standard.string(forKey: "antigravity.voice.lastDetectedLocale")
        let installedKeyboards: [String]
        #if canImport(UIKit) && os(iOS)
        installedKeyboards = UITextInputMode.activeInputModes
            .compactMap(\.primaryLanguage)
            .filter { lang in
                let lower = lang.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
                return !lower.isEmpty && lower != "dictation" && lower != "emoji"
            }
        #else
        installedKeyboards = []
        #endif
        let contextTextHint = attachedStore?.watchVoiceContextTextHint(for: request.command?.cascadeId)
        return WatchVoiceLocalePlan.Context(
            preference: savedPreference,
            appLanguage: language,
            systemPreferredLanguages: Locale.preferredLanguages,
            installedKeyboardLanguages: installedKeyboards,
            contextTextHint: contextTextHint,
            lastDetectedLocaleTag: lastDetected,
            watchLocaleHint: request.localeHint,
            fallbackLocaleTag: Locale.current.identifier
        )
    }

    private func pushPostReplySnapshot(_ snapshot: WatchCompanionSnapshot?) {
        guard let snapshot, let store = attachedStore else { return }
        lastPushedLiveSnapshot = nil
        pushSnapshotNow(
            from: store,
            immediate: true,
            force: true,
            prebuiltSnapshot: snapshot,
            suppressLiveMessage: false
        )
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
        guard activationState == .activated else {
            #if canImport(os)
            Self.logger.error("The Watch connection did not start: \(error?.localizedDescription ?? "no reason", privacy: .public)")
            #endif
            // The next change tries again.
            Task { @MainActor in
                WatchConnectivityBridge.shared.isActivated = false
                WatchConnectivityBridge.shared.cachedSessionReachable = false
            }
            return
        }
        let isNowReachable = session.isReachable
        #if canImport(os)
        let bundleId = Bundle.main.bundleIdentifier ?? "unknown"
        Self.logger.info(
            "iOS WCSession activated (bundle=\(bundleId, privacy: .public), isPaired=\(session.isPaired, privacy: .public), isWatchAppInstalled=\(session.isWatchAppInstalled, privacy: .public), isReachable=\(isNowReachable, privacy: .public))"
        )
        #endif
        Task { @MainActor in
            WatchConnectivityBridge.shared.cachedSessionReachable = isNowReachable
            if let store = WatchConnectivityBridge.shared.attachedStore {
                WatchConnectivityBridge.shared.lastPushedLiveSnapshot = nil
                WatchConnectivityBridge.shared.lastPushedContextSnapshot = nil
                WatchConnectivityBridge.shared.sync(with: store, immediate: true)
            }
        }
    }

    public nonisolated func sessionDidBecomeInactive(_ session: WCSession) {}

    public nonisolated func sessionDidDeactivate(_ session: WCSession) {
        session.activate()
    }

    public nonisolated func sessionWatchStateDidChange(_ session: WCSession) {
        let isNowReachable = session.activationState == .activated && session.isReachable
        #if canImport(os)
        Self.logger.info(
            "iOS WCSession watch state changed (state=\(session.activationState.rawValue, privacy: .public), isPaired=\(session.isPaired, privacy: .public), isWatchAppInstalled=\(session.isWatchAppInstalled, privacy: .public), isReachable=\(isNowReachable, privacy: .public))"
        )
        #endif
        let shouldPush = session.activationState == .activated
            && session.isPaired
            && (session.isWatchAppInstalled || isNowReachable)
        Task { @MainActor in
            WatchConnectivityBridge.shared.cachedSessionReachable = isNowReachable
            guard shouldPush, let store = WatchConnectivityBridge.shared.attachedStore else { return }
            WatchConnectivityBridge.shared.lastPushedLiveSnapshot = nil
            WatchConnectivityBridge.shared.lastPushedContextSnapshot = nil
            WatchConnectivityBridge.shared.sync(with: store, immediate: true, force: true)
        }
    }

    public nonisolated func sessionReachabilityDidChange(_ session: WCSession) {
        let isNowReachable = session.isReachable
        #if canImport(os)
        Self.logger.info(
            "iOS WCSession reachability changed (isReachable=\(isNowReachable, privacy: .public), isWatchAppInstalled=\(session.isWatchAppInstalled, privacy: .public))"
        )
        #endif
        Task { @MainActor in
            WatchConnectivityBridge.shared.cachedSessionReachable = isNowReachable
            guard let store = WatchConnectivityBridge.shared.attachedStore else { return }
            if isNowReachable {
                WatchConnectivityBridge.shared.lastPushedLiveSnapshot = nil
                WatchConnectivityBridge.shared.sync(with: store, immediate: true, force: true)
            } else {
                // Watch left foreground: flush a single lightweight background context snapshot if changed
                // so complications & offline cache stay current without repeated background wakeups.
                WatchConnectivityBridge.shared.sync(with: store, immediate: true, force: false)
            }
        }
    }

    public nonisolated func session(_ session: WCSession, didReceiveMessage message: [String: Any]) {
        if let audioRequest = WatchConnectivityCodec.decodeVoiceAudioRequestPayload(message) {
            Task {
                let context = await WatchConnectivityBridge.shared.voiceLocaleContext(for: audioRequest)
                await Self.answer(audioRequest, isQueued: false, hear: {
                    await WatchVoiceTranscriptionService.shared.transcribe($0, context: context)
                }, deliver: { response in
                    Self.sendBack(response)
                })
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
                let context = await WatchConnectivityBridge.shared.voiceLocaleContext(for: audioRequest)
                await Self.answer(audioRequest, isQueued: false, hear: {
                    await WatchVoiceTranscriptionService.shared.transcribe($0, context: context)
                }, deliver: { response in
                    if let payload = WatchConnectivityCodec.encodeVoiceTranscriptResponsePayload(response) {
                        replyBox.send(payload)
                    } else {
                        replyBox.send(["ack": false])
                    }
                })
            }
            return
        }
        let command = WatchConnectivityCodec.decodeCommandPayload(message)
        if let command {
            let replyBox = WatchReplyHandlerBox(replyHandler)
            Task.detached(priority: .userInitiated) {
                let ack = await WatchConnectivityBridge.shared.handleIncomingCommandAsync(
                    command,
                    deliveredViaQueuedTransfer: false,
                    replyWillDeliverSnapshot: true
                )
                let encodeStart = ContinuousClock.now
                let token = WatchPerfSignpost.begin(WatchPerfSignpost.watchBridgeReplyEncode)
                let payload = WatchConnectivityCodec.encodeCommandAckPayload(ack)
                WatchPerfSignpost.end(WatchPerfSignpost.watchBridgeReplyEncode, token)
                let elapsed = encodeStart.duration(to: .now)
                let encodeMs = max(0, Int(elapsed.components.seconds * 1000) + Int(elapsed.components.attoseconds / 1_000_000_000_000_000))
                Self.telemetry.recordReplyEncoded(durationMs: encodeMs)
                replyBox.send(payload)
            }
        } else {
            replyHandler(WatchConnectivityCodec.encodeCommandAckPayload(WatchCommandAck(accepted: false, reason: "Invalid command")))
        }
    }

    public nonisolated func session(_ session: WCSession, didReceive file: WCSessionFile) {
        guard let note = file.metadata.flatMap(WatchVoiceFileNote.init) else { return }

        // Copy synchronously before returning (WatchConnectivity removes file.fileURL right after delegate returns).
        let ext = file.fileURL.pathExtension.isEmpty ? "caf" : file.fileURL.pathExtension
        let stagedURL = FileManager.default.temporaryDirectory
            .appendingPathComponent("pocketion-watch-rx-\(UUID().uuidString).\(ext)")
        let request = WatchVoiceAudioRequest(
            sessionId: note.sessionId,
            pcm16MonoData: Data(),
            localeHint: note.localeHint,
            purpose: note.purpose,
            command: note.command
        )
        do {
            try FileManager.default.copyItem(at: file.fileURL, to: stagedURL)
        } catch {
            Self.logger.error("A recording from the Watch could not be kept: \(error.localizedDescription, privacy: .public)")
            Self.sendBack(WatchVoiceTranscriptResponse(sessionId: note.sessionId, committedText: "", failure: .other))
            return
        }

        Task {
            defer { try? FileManager.default.removeItem(at: stagedURL) }
            let context = await WatchConnectivityBridge.shared.voiceLocaleContext(for: request)
            await Self.answer(request, isQueued: true, hear: { request in
                await WatchVoiceTranscriptionService.shared.transcribeAudioFile(
                    at: stagedURL,
                    sessionId: request.sessionId,
                    localeHint: request.localeHint,
                    purpose: request.purpose,
                    context: context
                )
            }, deliver: { response in
                Self.sendBack(response)
            })
        }
    }

    /// Writes a recording down and does what it is for. Both take longer than iOS gives an app it has just woken.
    /// Delivers the transcript response before pushing the updated snapshot so Watch settles the local
    /// transcribing bubble and receives haptics before the companion snapshot confirms it.
    private nonisolated static func answer(
        _ request: WatchVoiceAudioRequest,
        isQueued: Bool,
        hear: @escaping WatchVoiceInbox.Hear,
        deliver: @Sendable (WatchVoiceTranscriptResponse) -> Void
    ) async {
        Self.telemetry.recordVoiceTranscription()
        await LaunchMotion.appWorks()
        #if canImport(UIKit) && os(iOS)
        let box = BackgroundTaskBox()
        box.set(await UIApplication.shared.beginBackgroundTask(withName: "PocketIonWatchVoice") { box.endIfNeeded() })
        defer { box.endIfNeeded() }
        #endif
        var response = await voiceInbox.receive(request, hear: hear) { command in
            await WatchConnectivityBridge.shared.handleIncomingCommandAsync(
                command,
                deliveredViaQueuedTransfer: isQueued,
                replyWillDeliverSnapshot: true
            )
        }
        let postReplySnapshot = response.commandAck?.updatedSnapshot
        // The lists come on their own. With them the answer could be too big for one message.
        response.commandAck?.updatedSnapshot = nil
        deliver(response)
        await WatchConnectivityBridge.shared.pushPostReplySnapshot(postReplySnapshot)
    }

    /// An answer to a recording that came as a file. The Watch gets it later when it is out of reach now.
    private nonisolated static func sendBack(_ response: WatchVoiceTranscriptResponse) {
        guard let payload = WatchConnectivityCodec.encodeVoiceTranscriptResponsePayload(response) else { return }
        let session = WCSession.default
        guard session.activationState == .activated else { return }
        guard session.isReachable else {
            session.transferUserInfo(payload)
            return
        }
        session.sendMessageNonisolated(payload, replyHandler: nil) { error in
            logger.info("The answer to a recording goes later: \(error.localizedDescription, privacy: .public)")
            guard let payload = WatchConnectivityCodec.encodeVoiceTranscriptResponsePayload(response) else { return }
            WCSession.default.transferUserInfo(payload)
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
/// Holds a `beginBackgroundTask` grant, so that the work and the expiry handler end it only once.
final class BackgroundTaskBox: Sendable {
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
