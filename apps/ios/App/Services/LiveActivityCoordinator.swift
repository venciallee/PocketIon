import Foundation
import AntigravityData
#if canImport(ActivityKit)
import ActivityKit
#endif
#if canImport(WidgetKit)
import WidgetKit
#endif
#if canImport(UIKit)
import UIKit
#endif
#if canImport(BackgroundTasks)
import BackgroundTasks
#endif

/// Synchronizes the unified `LiveQueue` (`needsYou -> running -> failed -> unread`) into
/// iOS Dynamic Island, Lock Screen Live Activities (`Activity<AntigravityActivityAttributes>`),
/// Home/Lock Screen WidgetKit timelines (`PocketIonAgentsWidget`), and `PocketIonShare`.
///
/// Design invariants:
/// - Backgrounding with ANY item in `LiveQueue` (including only `unread` / `failed`) starts the activity.
/// - Compact & Minimal always show the **front** of the queue (`frontPhase` / `frontCascadeId`),
///   never hidden behind a flipped unread card.
/// - Only-unread/failed activities expire after 30 minutes (`LiveQueueActivityPolicy.unreadOnlyExpiryInterval`),
///   persisted in App Group storage and enforced via `BGAppRefreshTask` plus every wake/sync/intent.
/// - User swipe dismissal or 30-minute expiry suppresses the exact same conversation set + timestamps
///   until a new ask, new run, or newly unread/failed conversation arrives.
/// - `NextConversationIntent` flips immediately from `LiveQueueSnapshotStore` with zero network wait.
/// - `MarkReadIntent` shows `"✓ Read"` immediately, dispatches `store.markRead(..., emitErrors: false)`
///   in the background, then advances to the next card (or ends `.immediate` if it was the last one) after
///   the short pauses in `LiveQueueActivityPolicy`.
/// - `Allow` / `Deny` say "Allowing…" / "Denying…" at once, and "Allowed" / "Denied" only after the computer
///   has confirmed; the record in `decisions` keeps a refresh in between from bringing the buttons back.
/// - Every non-`Next` intent validates against `LiveActionGuard` (0.7 s late-tap + ask-still-waiting).
@MainActor
public final class LiveActivityCoordinator {
    public static let shared = LiveActivityCoordinator()

    /// Freshness horizon while live background updates are actively running (refreshed every 6-10s).
    private static let activeLiveStaleInterval: TimeInterval = 45

    private struct StaleActivityTarget: Sendable {
        let id: String
        let state: AntigravityActivityAttributes.ContentState
    }

    private weak var attachedStore: AntigravitySessionStore?
    private var activeCascadeId: String? = nil
    private var isAppInForeground: Bool = true
    /// Only starts that are known. Without one a card shows no clock.
    private var runStartTimes: [String: Date] = [:]
    private var lastAlertedWaitingKey: String? = nil
    private var lastWidgetSnapshot: PocketIonWidgetSnapshot? = nil
    private var widgetReloadPlan = WidgetReloadPlan()
    private var foregroundWidgetSyncTask: Task<Void, Never>? = nil
    private let widgetSnapshotWriter = LatestWinsAsyncWriter<PocketIonWidgetSnapshot>(
        label: "com.pocketion.widget-snapshot.io",
        qos: .utility
    ) { snapshot, shouldReload in
        PocketIonWidgetSnapshotStore.save(snapshot)
        #if canImport(WidgetKit) && os(iOS)
        if shouldReload {
            WidgetCenter.shared.reloadTimelines(ofKind: PocketIonAgentsWidget.kind)
        }
        #endif
    }

    private var lastQueueState: LiveQueueState = LiveQueueState()
    private var hasHydratedDiskSnapshots: Bool = false
    private var hasClearedForegroundActivities: Bool = false
    private var programmaticallyEndedActivityIds: Set<String> = []
    private var observedActivityIds: Set<String> = []
    private var activityObservationTasks: [String: Task<Void, Never>] = [:]
    private struct Broadcast {
        let state: AntigravityActivityAttributes.ContentState
        let staleDate: Date?
    }

    /// What each Live Activity was last told to show, so that an update that looks the same can be skipped.
    /// Every update has to be noted here, or the next poll may take the card for up to date.
    private var lastBroadcasts: [String: Broadcast] = [:]

    /// The last tap on Allow, Deny or Stop, by conversation, from the tap until its outcome has been shown.
    /// Every card that is built reads it, so a refresh in between cannot wipe the text or bring the buttons back.
    private var decisions: [String: LiveCardDecision] = [:]

    private var lastActivityOpTask: Task<Void, Never>? = nil
    private var backgroundSyncTask: Task<Void, Never>? = nil
    private var coalescedSyncTask: Task<Void, Never>? = nil
    private var allowedCollapseTask: Task<Void, Never>? = nil
    private var markReadTransitionTask: Task<Void, Never>? = nil
    private var nextRefreshTask: Task<AntigravitySessionStore?, Never>? = nil
    private var isAskingForNextRefresh: Bool = false
    private var lastSyncedAt: Date? = nil
    private var isBackgroundLiveSyncActive: Bool = false
    private var backgroundSuspendCallback: (@MainActor () -> Void)? = nil
    #if canImport(UIKit) && os(iOS)
    private var backgroundTaskId: UIBackgroundTaskIdentifier = .invalid
    #endif

    private init() {}

    private func isLiveConnectionActive(store: AntigravitySessionStore?) -> Bool {
        guard let store, store.isDeviceNetworkReachable else { return false }
        return !store.isNetworkingSuspended || isBackgroundLiveSyncActive
    }

    private func latestAnswerTimestamp(in store: AntigravitySessionStore?) -> Date? {
        store?.hostSyncHealthTracker.allSnapshots().values.compactMap(\.lastHeardAt).max()
    }

    private func hydrateDiskSnapshotsIfNeeded() {
        guard !hasHydratedDiskSnapshots else { return }
        hasHydratedDiskSnapshots = true
        Task.detached(priority: .utility) {
            let loadedWidget = PocketIonWidgetSnapshotStore.load()
            let loadedQueue = LiveQueueSnapshotStore.load()
            await MainActor.run {
                let coordinator = LiveActivityCoordinator.shared
                if coordinator.lastWidgetSnapshot == nil, let loadedWidget {
                    coordinator.lastWidgetSnapshot = loadedWidget
                }
                if coordinator.lastQueueState.items.isEmpty, let loadedQueue {
                    coordinator.lastQueueState = loadedQueue
                }
            }
        }
    }

    /// Attaches the live `AntigravitySessionStore` on launch (zero I/O, Frame-0 safe) so
    /// `LiveActivityIntent` actions (Allow / Deny / Stop / Next / MarkRead) can reuse the live session.
    public func attach(store: AntigravitySessionStore) {
        guard !store.isVerificationMode else { return }
        attachedStore = store
        hydrateDiskSnapshotsIfNeeded()
    }

    /// True when at least one reachable non-archived task is currently running or awaiting confirmation.
    public func hasActiveLiveTasks(in store: AntigravitySessionStore) -> Bool {
        store.hasActiveLiveTasks
    }

    /// Updates whether the app is actively visible in the foreground.
    public func setAppForeground(_ isForeground: Bool, store: AntigravitySessionStore) {
        guard !store.isVerificationMode else { return }
        attachedStore = store
        hydrateDiskSnapshotsIfNeeded()
        isAppInForeground = isForeground
        foregroundWidgetSyncTask?.cancel()
        foregroundWidgetSyncTask = nil
        whenLaunchIsOver { [weak self, weak store] in
            guard let self, let store else { return }
            self.publishWidgetSnapshot(from: store, forceReload: false)
            if !isForeground {
                self.protectBackgroundWidgetWrite()
            }
        }
        if isForeground {
            stopBackgroundLiveSync(markPaused: false, invokeSuspend: false)
            allowedCollapseTask?.cancel()
            allowedCollapseTask = nil
            markReadTransitionTask?.cancel()
            markReadTransitionTask = nil
            nextRefreshTask?.cancel()
            nextRefreshTask = nil
            isAskingForNextRefresh = false
            lastAlertedWaitingKey = nil
            decisions = decisions.filter { $0.value.isSending }
            cancelScheduledExpiryRefreshTask()
            endAllActivities(preserveRunStartTimes: true)
            hasClearedForegroundActivities = true
            refreshRunStartTimes(from: store)
        } else if !hasActiveLiveActivity() {
            hasClearedForegroundActivities = false
            // Request the initial Live Activity synchronously without the 250ms coalescing delay
            // so Activity.request(...) executes while still in the foreground/.inactive transition window.
            coalescedSyncTask?.cancel()
            coalescedSyncTask = nil
            performBackgroundSyncNow(with: store)
        } else {
            hasClearedForegroundActivities = false
            sync(with: store)
        }
    }

    private func hasActiveLiveActivity() -> Bool {
        #if canImport(ActivityKit) && os(iOS)
        return Activity<AntigravityActivityAttributes>.activities.contains { $0.activityState == .active }
        #else
        return false
        #endif
    }

    /// Keeps live summary sync briefly alive in the background (via `UIApplication.beginBackgroundTask`)
    /// ONLY while reachable tasks are actively running or awaiting approval.
    public func beginBackgroundLiveSyncIfNeeded(
        store: AntigravitySessionStore,
        onSuspendNetworking: @escaping @MainActor () -> Void
    ) {
        guard !store.isVerificationMode else { return }
        sync(with: store)

        guard !isAppInForeground,
              PocketIonLiveActivityPreferences.isLiveActivitiesEnabled(),
              hasActiveLiveTasks(in: store),
              store.isDeviceNetworkReachable else {
            stopBackgroundLiveSync(markPaused: false, invokeSuspend: false)
            onSuspendNetworking()
            if !isAppInForeground && !store.isDeviceNetworkReachable {
                markActiveActivitiesStaleNow()
            }
            return
        }

        if isBackgroundLiveSyncActive {
            backgroundSuspendCallback = onSuspendNetworking
            return
        }

        #if canImport(UIKit) && os(iOS)
        backgroundSuspendCallback = onSuspendNetworking
        let taskId = UIApplication.shared.beginBackgroundTask(withName: "PocketIonLiveActivitySync") {
            Task { @MainActor in
                LiveActivityCoordinator.shared.stopBackgroundLiveSync(
                    markPaused: true,
                    invokeSuspend: true,
                    isExpiration: true
                )
            }
        }
        guard taskId != .invalid else {
            backgroundSuspendCallback = nil
            onSuspendNetworking()
            markActiveActivitiesStaleNow()
            return
        }
        backgroundTaskId = taskId
        isBackgroundLiveSyncActive = true
        sync(with: store)

        backgroundSyncTask?.cancel()
        backgroundSyncTask = Task { @MainActor [weak self, weak store] in
            while !Task.isCancelled {
                guard let self, let store, !self.isAppInForeground, self.isBackgroundLiveSyncActive else {
                    break
                }
                let pollSeconds: TimeInterval = store.isLowPowerModeEnabled ? 10.0 : 6.0
                try? await Task.sleep(nanoseconds: UInt64(pollSeconds * 1_000_000_000))
                guard !Task.isCancelled, !self.isAppInForeground, self.isBackgroundLiveSyncActive else {
                    break
                }
                if !self.hasActiveLiveTasks(in: store) {
                    break
                }
                let pollStart = Date()
                await store.refreshActiveLiveProgressOnce()
                guard !Task.isCancelled, !self.isAppInForeground, self.isBackgroundLiveSyncActive else {
                    break
                }
                if let heardAt = self.latestAnswerTimestamp(in: store), heardAt >= pollStart {
                    self.lastSyncedAt = self.lastSyncedAt.map { max($0, heardAt) } ?? heardAt
                }
                self.sync(with: store)
                WatchConnectivityBridge.shared.sync(with: store, immediate: false)
                if !self.hasActiveLiveTasks(in: store) {
                    break
                }
            }
            if let self, self.isBackgroundLiveSyncActive && !self.isAppInForeground {
                let stillHasActive = store.map { self.hasActiveLiveTasks(in: $0) } ?? false
                self.stopBackgroundLiveSync(markPaused: stillHasActive, invokeSuspend: true)
            }
        }
        #else
        onSuspendNetworking()
        #endif
    }

    /// Cancels the background live-sync grace loop, optionally suspending networking and marking
    /// any remaining non-unread/non-failed Dynamic Island Live Activity stale immediately.
    public func stopBackgroundLiveSync(
        markPaused: Bool,
        invokeSuspend: Bool,
        isExpiration: Bool = false,
        allowWhenForeground: Bool = false,
        fallbackSuspend: (@MainActor () -> Void)? = nil
    ) {
        backgroundSyncTask?.cancel()
        backgroundSyncTask = nil
        isBackgroundLiveSyncActive = false
        let suspendCallback = backgroundSuspendCallback
        backgroundSuspendCallback = nil
        if allowWhenForeground || !isAppInForeground {
            WatchConnectivityBridge.shared.flushHeldBackPush()
        }

        if invokeSuspend && (allowWhenForeground || !isAppInForeground) {
            if let suspendCallback {
                suspendCallback()
            } else {
                fallbackSuspend?()
            }
        }
        if markPaused && !isAppInForeground {
            markActiveActivitiesStaleNow()
        }

        #if canImport(UIKit) && os(iOS)
        if backgroundTaskId != .invalid {
            let idToEnd = backgroundTaskId
            backgroundTaskId = .invalid
            if isExpiration || !invokeSuspend {
                UIApplication.shared.endBackgroundTask(idToEnd)
            } else {
                let pendingOp = lastActivityOpTask
                Task { @MainActor in
                    await pendingOp?.value
                    UIApplication.shared.endBackgroundTask(idToEnd)
                }
            }
        }
        #endif
    }

    public func sync(with store: AntigravitySessionStore) {
        guard !store.isVerificationMode else { return }
        attachedStore = store
        whenLaunchIsOver { [weak self, weak store] in
            guard let self, let store else { return }
            syncNow(with: store)
        }
    }

    /// Wait until launch finishes before publishing widget snapshots so the stored lists are hydrated
    /// and widgets never read an empty list during cold start.
    private func whenLaunchIsOver(_ work: @escaping @MainActor () -> Void) {
        guard isAppInForeground, let launch = LaunchMotion.ofThisProcess else {
            work()
            return
        }
        launch.whenDone(work)
    }

    private func scheduleForegroundWidgetSnapshotSync(for store: AntigravitySessionStore) {
        guard foregroundWidgetSyncTask == nil else { return }
        foregroundWidgetSyncTask = Task { @MainActor [weak self, weak store] in
            try? await Task.sleep(for: .milliseconds(500))
            guard let self, !Task.isCancelled else { return }
            if store?.isUiBusyForPreload == true {
                try? await Task.sleep(for: .milliseconds(300))
                guard !Task.isCancelled else { return }
            }
            self.foregroundWidgetSyncTask = nil
            guard let store else { return }
            self.publishWidgetSnapshot(from: store, forceReload: false)
        }
    }

    private func protectBackgroundWidgetWrite() {
        #if canImport(UIKit) && os(iOS)
        let application = UIApplication.shared
        var taskId: UIBackgroundTaskIdentifier = .invalid
        taskId = application.beginBackgroundTask(withName: "PocketIonWidgetSnapshotWrite") {
            if taskId != .invalid {
                application.endBackgroundTask(taskId)
                taskId = .invalid
            }
        }
        guard taskId != .invalid else { return }
        let writer = widgetSnapshotWriter
        Task { @MainActor in
            await writer.drainAll()
            if taskId != .invalid {
                application.endBackgroundTask(taskId)
                taskId = .invalid
            }
        }
        #endif
    }

    private func syncNow(with store: AntigravitySessionStore) {
        // Keep Home/Lock Screen widgets & Share destinations fresh (`WidgetReloadPlan` says when they are drawn again).
        // While foregrounded, coalesce rapid summary updates (e.g. streaming replies) and persist off-main so atomic
        // App Group file flushes never stall UI frames.
        if isAppInForeground {
            scheduleForegroundWidgetSnapshotSync(for: store)
        } else {
            foregroundWidgetSyncTask?.cancel()
            foregroundWidgetSyncTask = nil
            publishWidgetSnapshot(from: store, forceReload: false)
        }

        // Fast-path when app is actively in the foreground: skip ActivityKit IPCs on startup/scroll
        // once foreground clearance has run.
        if isAppInForeground {
            coalescedSyncTask?.cancel()
            coalescedSyncTask = nil
            #if canImport(ActivityKit) && os(iOS)
            if !hasClearedForegroundActivities {
                if !Activity<AntigravityActivityAttributes>.activities.isEmpty {
                    endAllActivities(preserveRunStartTimes: true)
                }
                hasClearedForegroundActivities = true
            }
            #endif
            return
        }

        // The pending update reads the latest state when it runs. Restarting its timer on every change would
        // postpone the Dynamic Island for as long as a busy task keeps reporting progress.
        guard coalescedSyncTask == nil else { return }
        coalescedSyncTask = Task { @MainActor [weak self, weak store] in
            try? await Task.sleep(for: .milliseconds(250))
            guard let self, !Task.isCancelled else { return }
            self.coalescedSyncTask = nil
            guard let store, !self.isAppInForeground else { return }
            self.performBackgroundSyncNow(with: store)
        }
    }

    // MARK: - BGAppRefreshTask Registration & 30-Minute Unread Expiry

    /// Registers the `BGAppRefreshTask` identifier (`com.thousandtimes.pocketion.live-queue-expiry`)
    /// once at app launch so iOS can wake the app to end an unread-only Live Activity after 30 minutes.
    public func registerBackgroundExpiryRefreshTask() {
        #if canImport(BackgroundTasks) && os(iOS)
        BGTaskScheduler.shared.register(
            forTaskWithIdentifier: LiveQueueActivityPolicy.bgRefreshTaskIdentifier,
            // This closure belongs to the main actor: on the system's own queue (`nil`) Swift stops the app.
            using: .main
        ) { task in
            guard let refreshTask = task as? BGAppRefreshTask else {
                task.setTaskCompleted(success: false)
                return
            }
            Task { @MainActor in
                await LiveActivityCoordinator.shared.handleBackgroundExpiryRefreshTask(refreshTask)
            }
        }
        #endif
    }

    #if canImport(BackgroundTasks) && os(iOS)
    private func handleBackgroundExpiryRefreshTask(_ task: BGAppRefreshTask) async {
        LaunchMotion.appWorks()
        task.expirationHandler = {
            task.setTaskCompleted(success: false)
        }
        let now = Date()
        let queue = LiveQueueSnapshotStore.load() ?? lastQueueState
        let lifecycle = LiveQueueActivityLifecycleStore.load()
        let decision = LiveQueueActivityPolicy.reconcile(queue: queue, lifecycle: lifecycle, now: now)
        switch decision {
        case .endEmpty(let updated), .endExpired(let updated):
            LiveQueueActivityLifecycleStore.save(updated)
            endAllActivities(preserveRunStartTimes: true)
            await lastActivityOpTask?.value
        case .suppressed(let updated):
            LiveQueueActivityLifecycleStore.save(updated)
            endAllActivities(preserveRunStartTimes: true)
            await lastActivityOpTask?.value
        case .show(let updated, let expiryAt, let needsRefresh):
            LiveQueueActivityLifecycleStore.save(updated)
            if needsRefresh, let expiryAt {
                scheduleExpiryRefreshTask(earliestBeginDate: expiryAt)
            }
        }
        task.setTaskCompleted(success: true)
    }
    #endif

    private func scheduleExpiryRefreshTask(earliestBeginDate: Date) {
        #if canImport(BackgroundTasks) && os(iOS)
        let request = BGAppRefreshTaskRequest(identifier: LiveQueueActivityPolicy.bgRefreshTaskIdentifier)
        request.earliestBeginDate = earliestBeginDate
        try? BGTaskScheduler.shared.submit(request)
        #else
        _ = earliestBeginDate
        #endif
    }

    private func cancelScheduledExpiryRefreshTask() {
        #if canImport(BackgroundTasks) && os(iOS)
        BGTaskScheduler.shared.cancel(taskRequestWithIdentifier: LiveQueueActivityPolicy.bgRefreshTaskIdentifier)
        #endif
    }

    // MARK: - ActivityKit State Construction from `LiveQueueState`

    private func phase(for group: LiveQueueGroup) -> AntigravityActivityAttributes.Phase {
        switch group {
        case .needsYou: return .waitingApproval
        case .running: return .running
        case .failed: return .failed
        case .unread: return .unread
        }
    }

    private func statusRaw(for group: LiveQueueGroup) -> String {
        switch group {
        case .needsYou: return CortexStepStatus.waiting.jsonName
        case .running: return CortexStepStatus.inProgress.jsonName
        case .failed: return CortexStepStatus.error.jsonName
        case .unread: return AntigravityActivityAttributes.Phase.unread.rawValue
        }
    }

    func buildContentState(
        from queue: LiveQueueState,
        store: AntigravitySessionStore?,
        now: Date = Date(),
        isJustRead: Bool? = nil,
        justReadRowIds: Set<String> = [],
        syncedAt: Date? = nil,
        processingAction: AntigravityActivityAttributes.UserActionKind? = nil
    ) -> AntigravityActivityAttributes.ContentState? {
        guard let focusItem = queue.focus, let frontItem = queue.front else {
            return nil
        }

        let summaryById: [String: CascadeSummary] = store.map {
            Dictionary($0.summaries.map { ($0.cascadeId, $0) }, uniquingKeysWith: { first, _ in first })
        } ?? [:]

        let focusSummary = summaryById[focusItem.cascadeId]
        let frontSummary = summaryById[frontItem.cascadeId]
        let appLanguageTag = store?.appearancePreferences.language.rawValue ?? SharedAppGroupLanguageStore.loadLanguageTag()
        let isZh = SharedAppGroupLanguageStore.resolveIsChinese(explicitLanguageTag: appLanguageTag)
        let lang: AppLanguage = isZh ? .zhHans : .english
        let showCommandInIsland = PocketIonLiveActivityPreferences.showCommandInDynamicIsland()

        let waitingCount = queue.items.filter { $0.group == .needsYou }.count
        let runningCount = queue.items.filter { $0.group == .running }.count
        let unreadCount = queue.items.filter { $0.group == .unread || $0.group == .failed }.count

        let startTime: Date? = {
            guard focusItem.group == .needsYou || focusItem.group == .running else { return nil }
            return runStart(of: focusItem.cascadeId, in: store)
        }()

        let focusWorkspace = resolveWorkspaceLabel(item: focusItem, summary: focusSummary, lang)
        let focusHost = resolveHostLabel(item: focusItem, summary: focusSummary, store: store, lang)
        let focusProgress = resolveProgress(item: focusItem, summary: focusSummary, store: store)
        let frontProgress = resolveProgress(item: frontItem, summary: frontSummary, store: store)

        let isWaiting = (focusItem.group == .needsYou)
        let isQuestionOnly = isWaiting && (focusSummary.map { store?.isWaitingConversationQuestionOnly($0) ?? false } ?? false)
        let pendingWaiting: CascadeStep? = {
            guard isWaiting, let store else { return nil }
            if store.activeCascadeId == focusItem.cascadeId, let pending = store.pendingWaitingStep {
                return pending
            }
            return store.waitingStep(forCascadeId: focusItem.cascadeId)
        }()
        let pendingCmdCandidates: [String?] = [
            pendingWaiting.flatMap { WaitingInteractionPreviewFormatter.formatPreview(step: $0) },
            focusSummary?.pendingInteractionTitle,
            focusItem.pendingApprovalCommand
        ]
        let pendingCmd = pendingCmdCandidates.compactMap { $0 }.first(where: { !$0.isEmpty })
        let hasPendingCommand = isWaiting && !isQuestionOnly && pendingCmd != nil

        // Running step sentence with privacy gate.
        let runningLine = resolveRunningLine(
            for: focusItem,
            summary: focusSummary,
            store: store,
            showCommandInIsland: showCommandInIsland,
            isZh: isZh
        )

        let activeToolActionText: String = {
            if let runningLine {
                return runningLine.text
            }
            if isWaiting && isQuestionOnly, let pendingCmd, !pendingCmd.isEmpty {
                return pendingCmd
            }
            let focusPhase = phase(for: focusItem.group)
            return focusPhase == .running ? PocketIonWords.nowWorking(lang) : focusPhase.word(lang)
        }()

        // Build up to 3 privacy-safe rows for Lock Screen multi-agent card (`v2-ios-live-lock`).
        let topAgents: [AntigravityActivityAttributes.AgentSummaryItem]? = {
            guard queue.items.count >= 2 else { return nil }
            return queue.items.prefix(3).map { item in
                let itemSummary = summaryById[item.cascadeId]
                let itemHost = resolveHostLabel(item: item, summary: itemSummary, store: store, lang)
                let itemProgress = resolveProgress(item: item, summary: itemSummary, store: store)
                let itemPhase = phase(for: item.group)
                let rowJustRead = justReadRowIds.contains(item.cascadeId)
                let knownUpdatedAt = PocketIonTime.isKnown(item.updatedAt, now: now) ? item.updatedAt : nil

                let subtitle = AntigravityActivityAttributes.AgentSummaryItem.line(
                    itemPhase,
                    computer: itemHost,
                    done: itemProgress.current,
                    of: itemProgress.total,
                    lang
                )
                let trailingLabel: String
                let started = item.group == .running ? runStart(of: item.cascadeId, in: store) : nil
                let finishedAt: Date?
                switch item.group {
                case .needsYou:
                    trailingLabel = PocketIonWords.review(lang)
                    finishedAt = nil
                case .running:
                    trailingLabel = started.map { PocketIonTime.clock(max(1, Int(now.timeIntervalSince($0)))) } ?? ""
                    finishedAt = nil
                case .failed, .unread:
                    trailingLabel = isZh ? "标为已读" : "Mark read"
                    finishedAt = knownUpdatedAt
                }

                return AntigravityActivityAttributes.AgentSummaryItem(
                    id: item.cascadeId,
                    title: item.title,
                    subtitle: subtitle,
                    phase: itemPhase,
                    trailingLabel: trailingLabel,
                    currentStepIndex: itemProgress.current,
                    totalSteps: itemProgress.total,
                    isCloud: item.isCloud,
                    hostName: itemHost,
                    startedAt: started,
                    finishedAt: finishedAt,
                    isJustRead: rowJustRead ? true : nil,
                    shownAt: queue.shownAt ?? now
                )
            }
        }()

        let elapsedSeconds = startTime.map { max(1, Int(now.timeIntervalSince($0))) } ?? 0
        let isFinished = focusItem.group == .unread || focusItem.group == .failed
        let finishedAt = isFinished && PocketIonTime.isKnown(focusItem.updatedAt, now: now) ? focusItem.updatedAt : nil

        let rawState = AntigravityActivityAttributes.ContentState(
            statusRaw: statusRaw(for: focusItem.group),
            currentStepIndex: focusProgress.current,
            totalSteps: focusProgress.total,
            activeToolAction: activeToolActionText,
            pendingApprovalCommand: (hasPendingCommand && showCommandInIsland) ? pendingCmd : nil,
            pendingApprovalStepIndex: (isWaiting && !isQuestionOnly) ? (pendingWaiting?.stepIndex ?? focusItem.pendingApprovalStepIndex) : nil,
            pendingApprovalRequestId: (isWaiting && !isQuestionOnly)
                ? pendingWaiting.map { ApprovalRequestReference(step: $0).encoded }
                : nil,
            elapsedSeconds: elapsedSeconds,
            additions: focusSummary?.totalAdditions ?? 0,
            deletions: focusSummary?.totalDeletions ?? 0,
            runningTaskCount: runningCount,
            waitingTaskCount: waitingCount,
            completedTaskCount: 0,
            startedAt: startTime,
            focusTitle: focusItem.title,
            focusCascadeId: focusItem.cascadeId,
            preferredLanguageCode: appLanguageTag,
            topAgents: topAgents,
            showCommandInDynamicIsland: showCommandInIsland,
            hasPendingCommandApproval: hasPendingCommand,
            focusWorkspaceName: focusWorkspace,
            focusHostName: focusHost,
            focusIndex: queue.focusIndex ?? 0,
            queueCount: queue.count,
            unreadCount: unreadCount,
            finishedAt: finishedAt,
            isJustRead: isJustRead,
            shownAt: queue.shownAt ?? now,
            frontCascadeId: frontItem.cascadeId,
            frontPhase: phase(for: frontItem.group),
            frontCurrentStepIndex: frontItem.group == .running ? frontProgress.current : nil,
            frontTotalSteps: frontItem.group == .running ? frontProgress.total : nil,
            activeToolActionIsMonospaced: runningLine?.isMonospaced,
            processingAction: processingAction,
            noticeCount: queue.noticeCount,
            syncedAt: syncedAt
        )

        let decidedState: AntigravityActivityAttributes.ContentState
        if processingAction == .next {
            decidedState = rawState
        } else {
            decidedState = decisions[focusItem.cascadeId]?.applied(to: rawState, isChinese: isZh, now: now) ?? rawState
        }
        return decidedState.trimmedForActivityKitPayload()
    }

    private func resolveRunningLine(
        for focusItem: LiveQueueItem,
        summary: CascadeSummary?,
        store: AntigravitySessionStore?,
        showCommandInIsland: Bool,
        isZh: Bool
    ) -> LiveQueueStepTextFormatter.DisplayLine? {
        guard focusItem.group == .running else { return nil }
        let activeStep: CascadeStep? = {
            guard let steps = store?.stepsByCascadeId[focusItem.cascadeId], !steps.isEmpty else {
                return nil
            }
            return steps.last(where: { $0.status == .inProgress || $0.status == .pending }) ?? steps.last
        }()
        let workspacePath = resolveWorkspaceFilePath(from: summary)
        let fallbackSubtitle = summary?.statusSubtitle ?? focusItem.activeToolAction
        return LiveQueueStepTextFormatter.runningLine(
            step: activeStep,
            fallbackSubtitle: fallbackSubtitle,
            workspacePath: workspacePath,
            showCommandInDynamicIsland: showCommandInIsland,
            isChinese: isZh
        )
    }

    private func resolveWorkspaceFilePath(from summary: CascadeSummary?) -> String? {
        guard let rawUri = summary?.workspaceUri.trimmingCharacters(in: .whitespacesAndNewlines),
              !rawUri.isEmpty else {
            return nil
        }
        if let url = URL(string: rawUri), url.isFileURL {
            return url.path
        }
        if rawUri.hasPrefix("file://") {
            let stripped = String(rawUri.dropFirst("file://".count))
            return stripped.removingPercentEncoding ?? stripped
        }
        return rawUri.hasPrefix("/") ? rawUri : nil
    }

    private func resolveWorkspaceLabel(item: LiveQueueItem, summary: CascadeSummary?, _ lang: AppLanguage) -> String {
        let slug = summary?.projectSlug ?? item.workspaceName
        let label = AntigravityCloudDetector.displayProjectLabel(slug)
        return label.isEmpty ? PocketIonWords.noProject(lang) : label
    }

    private func resolveHostLabel(
        item: LiveQueueItem,
        summary: CascadeSummary?,
        store: AntigravitySessionStore?,
        _ lang: AppLanguage
    ) -> String {
        if item.isCloud || summary?.isCloud == true {
            return PocketIonWords.cloud(lang)
        }
        let name = if let store, let summary {
            store.resolvedHostName(forInstanceUuid: summary.originInstanceUuid, fallback: summary.originHostName)
        } else {
            item.hostName
        }
        return PocketIonComputerWords.label(name, lang)
    }

    private func resolveProgress(
        item: LiveQueueItem,
        summary: CascadeSummary?,
        store: AntigravitySessionStore?
    ) -> (current: Int, total: Int) {
        if let summary, let store {
            return resolveStepProgress(for: summary, in: store)
        }
        return (current: item.currentStepIndex, total: item.totalSteps)
    }

    // MARK: - Background Sync & Activity Lifecycle

    private func performBackgroundSyncNow(with store: AntigravitySessionStore) {
        guard !store.isVerificationMode, !isAppInForeground else { return }
        let now = Date()
        refreshRunStartTimes(from: store)

        let nonUnsent = store.summaries.filter { !store.isUnsentLocalNewConversation($0.cascadeId) }
        let previousQueue = LiveQueueSnapshotStore.load() ?? lastQueueState
        let updatedQueue = LiveQueue.update(
            previous: previousQueue,
            summaries: nonUnsent,
            isHostOnline: { store.isHostOnline(for: $0) },
            now: now
        )
        lastQueueState = updatedQueue
        LiveQueueSnapshotStore.save(updatedQueue)

        #if canImport(ActivityKit) && os(iOS)
        guard ActivityAuthorizationInfo().areActivitiesEnabled,
              PocketIonLiveActivityPreferences.isLiveActivitiesEnabled() else {
            cancelScheduledExpiryRefreshTask()
            endAllActivities(preserveRunStartTimes: true)
            return
        }

        let lifecycle = LiveQueueActivityLifecycleStore.load()
        let decision = LiveQueueActivityPolicy.reconcile(
            queue: updatedQueue,
            lifecycle: lifecycle,
            now: now
        )

        switch decision {
        case .endEmpty(let updatedLifecycle):
            LiveQueueActivityLifecycleStore.save(updatedLifecycle)
            cancelScheduledExpiryRefreshTask()
            endAllActivities(preserveRunStartTimes: true)
            return
        case .endExpired(let updatedLifecycle):
            LiveQueueActivityLifecycleStore.save(updatedLifecycle)
            cancelScheduledExpiryRefreshTask()
            endAllActivities(preserveRunStartTimes: true)
            return
        case .suppressed(let updatedLifecycle):
            LiveQueueActivityLifecycleStore.save(updatedLifecycle)
            cancelScheduledExpiryRefreshTask()
            return
        case .show(let updatedLifecycle, let unreadExpiryAt, let needsRefresh):
            LiveQueueActivityLifecycleStore.save(updatedLifecycle)
            if needsRefresh, let unreadExpiryAt {
                scheduleExpiryRefreshTask(earliestBeginDate: unreadExpiryAt)
            } else {
                cancelScheduledExpiryRefreshTask()
            }
        }

        let currentSyncedAt: Date?
        if isLiveConnectionActive(store: store) {
            let resolved = latestAnswerTimestamp(in: store) ?? now
            lastSyncedAt = lastSyncedAt.map { max($0, resolved) } ?? resolved
            currentSyncedAt = lastSyncedAt
        } else {
            currentSyncedAt = lastSyncedAt ?? latestAnswerTimestamp(in: store)
        }

        guard let contentState = buildContentState(
            from: updatedQueue,
            store: store,
            now: now,
            syncedAt: currentSyncedAt
        ),
              let focusItem = updatedQueue.focus else {
            endAllActivities(preserveRunStartTimes: true)
            return
        }

        let isZh = SharedAppGroupLanguageStore.resolveIsChinese(
            explicitLanguageTag: store.appearancePreferences.language.rawValue
        )
        let lang: AppLanguage = isZh ? .zhHans : .english

        // Alert strictly ONCE per waiting approval request at the front of the queue.
        var alertTitle: String? = nil
        var alertBody: String? = nil
        if let frontItem = updatedQueue.front, frontItem.group == .needsYou {
            let alertKey = "\(frontItem.cascadeId):\(frontItem.pendingApprovalStepIndex ?? frontItem.currentStepIndex):\(frontItem.pendingApprovalCommand ?? "")"
            if alertKey != lastAlertedWaitingKey {
                lastAlertedWaitingKey = alertKey
                alertTitle = AntigravityActivityAttributes.Phase.waitingApproval.word(lang)
                let trimmedTitle = frontItem.title.trimmingCharacters(in: .whitespacesAndNewlines)
                alertBody = trimmedTitle.isEmpty
                    ? (isZh ? "打开 PocketIon 查看" : "Open PocketIon to review it")
                    : trimmedTitle
            }
        }

        let staleDate = computeStaleDate(
            showing: contentState,
            queue: updatedQueue,
            store: store,
            now: now
        )

        let activeActivities = Activity<AntigravityActivityAttributes>.activities.filter {
            $0.activityState == .active
        }

        if let existing = activeActivities.first {
            observeActivityDismissalIfNeeded(existing)
            let existingId = existing.id
            let duplicateIds = activeActivities.dropFirst().map(\.id)
            if !duplicateIds.isEmpty {
                for dupId in duplicateIds {
                    programmaticallyEndedActivityIds.insert(dupId)
                }
                enqueueActivityOperation {
                    await Self.endActivities(ids: duplicateIds)
                }
            }
            let titleForAlert = alertTitle
            let bodyForAlert = alertBody
            let hasAlert = (titleForAlert != nil && bodyForAlert != nil)
            let previous = lastBroadcasts[existingId]
                ?? Broadcast(state: existing.content.state, staleDate: existing.content.staleDate)
            let isSemanticallyUnchanged = previous.state.semanticBroadcastEquals(contentState)
            let staleHorizonStillFresh: Bool = {
                guard let previousStaleDate = previous.staleDate else { return false }
                if previousStaleDate <= now && staleDate <= now { return true }
                if previousStaleDate.timeIntervalSince(now) > 60 && staleDate.timeIntervalSince(now) > 60 { return true }
                return previousStaleDate.timeIntervalSince(now) > 20.0
            }()
            if !hasAlert && isSemanticallyUnchanged && staleHorizonStillFresh {
                activeCascadeId = focusItem.cascadeId
                return
            }
            lastBroadcasts[existingId] = Broadcast(state: contentState, staleDate: staleDate)
            enqueueActivityOperation {
                await Self.updateActivity(
                    activityId: existingId,
                    contentState: contentState,
                    staleDate: staleDate,
                    alertTitle: titleForAlert,
                    alertBody: bodyForAlert
                )
            }
            activeCascadeId = focusItem.cascadeId
            return
        }

        // Start a brand-new Live Activity for ANY non-empty LiveQueue (including only unread/failed).
        let attributes = AntigravityActivityAttributes(
            cascadeId: focusItem.cascadeId,
            cascadeTitle: focusItem.title,
            hostName: contentState.effectiveFocusHostName(fallback: PocketIonWords.thisComputer(lang)),
            workspaceName: contentState.effectiveFocusWorkspaceName(fallback: PocketIonWords.noProject(lang)),
            branchName: focusItem.branchName.isEmpty ? "main" : focusItem.branchName
        )
        do {
            let created = try Activity.request(
                attributes: attributes,
                content: ActivityContent(
                    state: contentState,
                    staleDate: staleDate
                ),
                pushType: nil
            )
            lastBroadcasts[created.id] = Broadcast(state: contentState, staleDate: staleDate)
            observeActivityDismissalIfNeeded(created)
            activeCascadeId = focusItem.cascadeId
        } catch {
            // Live Activity request may be denied when already fully backgrounded or unsupported on simulator.
        }
        #else
        _ = store
        #endif
    }

    private func computeStaleDate(
        showing card: AntigravityActivityAttributes.ContentState,
        queue: LiveQueueState,
        store: AntigravitySessionStore?,
        now: Date
    ) -> Date {
        if LiveQueueActivityPolicy.hasOnlyUnreadOrFailed(queue.items) {
            // Unread/failed cards are never stale; set staleDate far enough out (24h).
            return now.addingTimeInterval(24 * 3600)
        }
        if card.processingAction == .next {
            return now.addingTimeInterval(PocketIonSpec.Wait.wayOut)
        }
        // "Not live" would hide how an in-flight tap went, so keep those fresh for their usual time.
        // Never treat a saved queue as live without an active connection (prevents cold-process 45 s live buttons).
        if !isLiveConnectionActive(store: store), card.tapStatus(isChinese: false) == nil {
            return now
        }
        return now.addingTimeInterval(Self.activeLiveStaleInterval)
    }

    #if canImport(ActivityKit) && os(iOS)
    private func observeActivityDismissalIfNeeded(_ activity: Activity<AntigravityActivityAttributes>) {
        let activityId = activity.id
        guard observedActivityIds.insert(activityId).inserted else { return }
        activityObservationTasks[activityId]?.cancel()
        activityObservationTasks[activityId] = Task { @MainActor [weak self] in
            for await state in activity.activityStateUpdates {
                guard let self else { break }
                if state == .dismissed || state == .ended {
                    self.observedActivityIds.remove(activityId)
                    self.activityObservationTasks.removeValue(forKey: activityId)
                    self.lastBroadcasts[activityId] = nil
                    let wasProgrammatic = self.programmaticallyEndedActivityIds.remove(activityId) != nil
                    if !wasProgrammatic && !self.isAppInForeground {
                        let currentQueue = LiveQueueSnapshotStore.load() ?? self.lastQueueState
                        let lifecycle = LiveQueueActivityLifecycleStore.load()
                        let suppressed = LiveQueueActivityPolicy.markSuppressed(
                            items: currentQueue.items,
                            previous: lifecycle
                        )
                        LiveQueueActivityLifecycleStore.save(suppressed)
                        self.cancelScheduledExpiryRefreshTask()
                    }
                    break
                }
            }
        }
    }
    #endif

    public func endAllActivities(preserveRunStartTimes: Bool = false) {
        #if canImport(ActivityKit) && os(iOS)
        let activityIds = Activity<AntigravityActivityAttributes>.activities.map(\.id)
        if !activityIds.isEmpty {
            for id in activityIds {
                programmaticallyEndedActivityIds.insert(id)
            }
            enqueueActivityOperation {
                await Self.endActivities(ids: activityIds)
            }
        }
        #endif
        if !preserveRunStartTimes {
            runStartTimes.removeAll()
        }
        lastBroadcasts.removeAll()
        activeCascadeId = nil
    }

    // MARK: - Live Activity Intent Handlers (`Next`, `MarkRead`, `Allow`, `Deny`, `Stop`)

    /// Advances the expanded Dynamic Island card to the next conversation in `LiveQueue`
    /// immediately from `LiveQueueSnapshotStore`. When Not live, flips into `Syncing` in one update
    /// (for running/waiting cards, keeping the mark grey and buttons hidden), wakes transport in the
    /// background like Allow, and awaits an answer up to `Wait.wayOut` (10 s) before returning.
    public func performNextConversationIntent() async {
        LaunchMotion.appWorks()
        let now = Date()
        markReadTransitionTask?.cancel()
        markReadTransitionTask = nil

        guard let advanced = LiveQueueSnapshotStore.advanceNext(now: now) else {
            return
        }
        lastQueueState = advanced

        // Check 30-minute unread-only expiry on every wake/intent.
        let lifecycle = LiveQueueActivityLifecycleStore.load()
        let decision = LiveQueueActivityPolicy.reconcile(queue: advanced, lifecycle: lifecycle, now: now)
        if case .endExpired(let updated) = decision {
            LiveQueueActivityLifecycleStore.save(updated)
            cancelScheduledExpiryRefreshTask()
            endAllActivities(preserveRunStartTimes: true)
            return
        }

        #if canImport(ActivityKit) && os(iOS)
        await lastActivityOpTask?.value
        let activeActivities = Activity<AntigravityActivityAttributes>.activities.filter {
            $0.activityState == .active
        }
        guard let target = activeActivities.first else {
            return
        }
        observeActivityDismissalIfNeeded(target)

        let targetId = target.id
        let previousBroadcast = lastBroadcasts[targetId]
        let previousState = previousBroadcast?.state ?? target.content.state
        let previousStaleDate = previousBroadcast?.staleDate ?? target.content.staleDate
        let preservedSyncedAt = previousState.syncedAt ?? lastSyncedAt

        let hasActiveItems = !LiveQueueActivityPolicy.hasOnlyUnreadOrFailed(advanced.items)
        let isCurrentlyLive = isLiveConnectionActive(store: attachedStore)
            && (previousStaleDate ?? .distantPast) > now
            && previousState.processingAction != .next
        let isAlreadyAsking = isAskingForNextRefresh
        let hasInternet = attachedStore?.isDeviceNetworkReachable ?? true
        let shouldAskInBackground = hasActiveItems
            && !isCurrentlyLive
            && !isAlreadyAsking
            && hasInternet
            && attachedStore?.isVerificationMode != true
        let showSyncingOnFlip = hasActiveItems && !isCurrentlyLive && (shouldAskInBackground || isAlreadyAsking)

        let flippedSyncedAt: Date? = isCurrentlyLive
            ? (lastSyncedAt ?? latestAnswerTimestamp(in: attachedStore) ?? preservedSyncedAt ?? now)
            : preservedSyncedAt

        if let nextState = buildContentState(
            from: advanced,
            store: attachedStore,
            now: now,
            syncedAt: flippedSyncedAt,
            processingAction: showSyncingOnFlip ? .next : nil
        ) {
            let staleDate: Date = {
                if showSyncingOnFlip {
                    if isAlreadyAsking, let previousStaleDate, previousStaleDate > now {
                        return previousStaleDate
                    }
                    return now.addingTimeInterval(PocketIonSpec.Wait.wayOut)
                }
                return computeStaleDate(showing: nextState, queue: advanced, store: attachedStore, now: now)
            }()
            lastBroadcasts[targetId] = Broadcast(state: nextState, staleDate: staleDate)
            await Self.updateActivity(
                activityId: targetId,
                contentState: nextState,
                staleDate: staleDate,
                alertTitle: nil,
                alertBody: nil
            )
            activeCascadeId = advanced.focusCascadeId
        }

        // Second `›` while asking only flips; offline or unread-only never asks.
        guard shouldAskInBackground else {
            if isCurrentlyLive,
               let store = attachedStore,
               !store.isVerificationMode,
               store.isDeviceNetworkReachable {
                Task { @MainActor [weak self, weak store] in
                    guard let self, let store, !self.isAppInForeground else { return }
                    await store.refreshActiveLiveProgressOnce()
                    self.sync(with: store)
                }
            }
            return
        }

        isAskingForNextRefresh = true
        let refreshTask = Task { @MainActor [weak self] () -> AntigravitySessionStore? in
            guard let self, !Task.isCancelled else { return nil }
            let startedAt = Date()
            guard let store = await self.resolveStoreForIntentAction(),
                  !Task.isCancelled,
                  !store.isVerificationMode,
                  store.isDeviceNetworkReachable else {
                return nil
            }
            if store.isNetworkingSuspended {
                await store.ensureBackgroundActionTransportReady(reason: "live-activity-next")
            }
            guard !Task.isCancelled, store.isDeviceNetworkReachable else { return nil }
            await store.refreshWorkspacesAndSummaries(
                forceFullSync: false,
                includeAutomations: false,
                skipRelayMetadataProbe: true,
                silent: true,
                allowWhileNetworkingSuspended: true
            )
            guard !Task.isCancelled else { return nil }
            let heardAt = self.latestAnswerTimestamp(in: store)
            return (heardAt.map { $0 >= startedAt } ?? false) ? store : nil
        }
        nextRefreshTask = refreshTask

        #if canImport(UIKit) && os(iOS)
        let backgroundTime = BackgroundTaskBox()
        backgroundTime.set(UIApplication.shared.beginBackgroundTask(withName: "PocketIonLiveActivityNextRefresh") {
            refreshTask.cancel()
            backgroundTime.endIfNeeded()
        })
        defer { backgroundTime.endIfNeeded() }
        #endif

        let timeoutTask = Task { @MainActor in
            try? await Task.sleep(for: .seconds(PocketIonSpec.Wait.wayOut))
            refreshTask.cancel()
        }
        let answeredStore = await refreshTask.value
        timeoutTask.cancel()
        isAskingForNextRefresh = false
        nextRefreshTask = nil

        guard !isAppInForeground else { return }

        if let store = answeredStore {
            let answerNow = Date()
            lastSyncedAt = answerNow
            refreshRunStartTimes(from: store)
            let nonUnsent = store.summaries.filter { !store.isUnsentLocalNewConversation($0.cascadeId) }
            let latestQueue = LiveQueueSnapshotStore.load() ?? lastQueueState
            var updatedQueue = LiveQueue.update(
                previous: latestQueue,
                summaries: nonUnsent,
                isHostOnline: { store.isHostOnline(for: $0) },
                now: answerNow
            )
            // Live buttons just appeared after Syncing: count 0.7 s from now, as on any new card.
            updatedQueue.shownAt = answerNow
            lastQueueState = updatedQueue
            LiveQueueSnapshotStore.save(updatedQueue)

            await lastActivityOpTask?.value
            if updatedQueue.isEmpty {
                programmaticallyEndedActivityIds.insert(targetId)
                lastBroadcasts[targetId] = nil
                cancelScheduledExpiryRefreshTask()
                await Self.endActivities(ids: [targetId])
                activeCascadeId = nil
            } else if let liveState = buildContentState(
                from: updatedQueue,
                store: store,
                now: answerNow,
                syncedAt: answerNow
            ) {
                let liveStaleDate = LiveQueueActivityPolicy.hasOnlyUnreadOrFailed(updatedQueue.items)
                    ? answerNow.addingTimeInterval(24 * 3600)
                    : answerNow.addingTimeInterval(Self.activeLiveStaleInterval)
                lastBroadcasts[targetId] = Broadcast(state: liveState, staleDate: liveStaleDate)
                await Self.updateActivity(
                    activityId: targetId,
                    contentState: liveState,
                    staleDate: liveStaleDate,
                    alertTitle: nil,
                    alertBody: nil
                )
                activeCascadeId = updatedQueue.focusCascadeId
                publishWidgetSnapshot(from: store, forceReload: false)
            }
        } else {
            // No answer in 10 s (or unreachable): Not live again with the same syncedAt as before, no error.
            let fallbackNow = Date()
            let latestQueue = LiveQueueSnapshotStore.load() ?? lastQueueState
            await lastActivityOpTask?.value
            if let notLiveState = buildContentState(
                from: latestQueue,
                store: attachedStore,
                now: fallbackNow,
                syncedAt: preservedSyncedAt
            ) {
                let fallbackStaleDate = LiveQueueActivityPolicy.hasOnlyUnreadOrFailed(latestQueue.items)
                    ? fallbackNow.addingTimeInterval(24 * 3600)
                    : fallbackNow
                lastBroadcasts[targetId] = Broadcast(state: notLiveState, staleDate: fallbackStaleDate)
                await Self.updateActivity(
                    activityId: targetId,
                    contentState: notLiveState,
                    staleDate: fallbackStaleDate,
                    alertTitle: nil,
                    alertBody: nil
                )
                activeCascadeId = latestQueue.focusCascadeId
            }
        }
        #endif
    }

    /// Marks a conversation as read in place from Dynamic Island or Lock Screen:
    /// 1. Validates against `LiveActionGuard` (0.7 s late-tap guard).
    /// 2. Immediately shows `"✓ Read"` on the Live Activity.
    /// 3. Dispatches `store.markRead(cascadeId, emitErrors: false)` in the background and removes
    ///    the conversation from `LiveQueueSnapshotStore`.
    /// 4. After a short pause (`LiveQueueActivityPolicy`), advances to the next card, or ends `.immediate` after the last one.
    public func performMarkReadIntent(
        cascadeId: String,
        shownAtEpochMs: Int64?
    ) async {
        LaunchMotion.appWorks()
        let trimmedId = cascadeId.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmedId.isEmpty else { return }
        let now = Date()

        let currentQueue = LiveQueueSnapshotStore.load() ?? lastQueueState
        let currentItem = currentQueue.items.first(where: { $0.cascadeId == trimmedId })
        let effectiveShownAt: Date = {
            if let shownAtEpochMs, shownAtEpochMs > 0 {
                return Date(timeIntervalSince1970: Double(shownAtEpochMs) / 1000.0)
            }
            return currentQueue.shownAt ?? Date(timeIntervalSince1970: 0)
        }()

        let guardAction = LiveQueueAction(
            kind: .markRead,
            cascadeId: trimmedId,
            stepIndex: nil,
            shownAt: effectiveShownAt
        )
        let guardResult = LiveActionGuard.evaluate(
            action: guardAction,
            currentItem: currentItem,
            now: now
        )
        guard guardResult.isAccepted else { return }

        // Check 30-minute expiry before mutating.
        let lifecycle = LiveQueueActivityLifecycleStore.load()
        if case .endExpired(let updated) = LiveQueueActivityPolicy.reconcile(queue: currentQueue, lifecycle: lifecycle, now: now) {
            LiveQueueActivityLifecycleStore.save(updated)
            cancelScheduledExpiryRefreshTask()
            endAllActivities(preserveRunStartTimes: true)
            return
        }

        // 1. Remove from persisted queue immediately so subsequent flips never see it again.
        let remainingItems = currentQueue.items.filter { $0.cascadeId != trimmedId }
        let nextQueue = LiveQueue.updateFromItems(
            previous: currentQueue,
            candidateItems: remainingItems,
            now: now
        )
        lastQueueState = nextQueue
        LiveQueueSnapshotStore.save(nextQueue)

        // 2. Kick off bounded `store.markRead(cascadeId, emitErrors: false)` concurrently with the UI transition,
        //    falling back to the App Group pending-action queue if offline or timed out.
        let remoteSyncTask = Task { @MainActor [weak self] in
            guard let self else { return }
            let synced = await self.runBoundedMarkReadSync(cascadeId: trimmedId, timeoutSeconds: 4.0)
            if !synced {
                await SharedAppGroupBridge.shared.enqueueLiveActivityAction(
                    PendingLiveActivityAction(
                        cascadeId: trimmedId,
                        kind: .markRead,
                        shownAt: effectiveShownAt
                    )
                )
            }
        }

        // 3. Immediately show `"✓ Read"` on the Live Activity, then await the cancelable transition
        //    so iOS does not suspend a cold-started process before the next-card switch or .immediate end completes.
        #if canImport(ActivityKit) && os(iOS)
        markReadTransitionTask?.cancel()
        markReadTransitionTask = nil
        await lastActivityOpTask?.value

        let activeActivities = Activity<AntigravityActivityAttributes>.activities.filter {
            $0.activityState == .active
        }
        var transitionTaskToAwait: Task<Void, Never>? = nil
        if let target = activeActivities.first {
            observeActivityDismissalIfNeeded(target)
            let preservedSyncedAt = lastBroadcasts[target.id]?.state.syncedAt ?? target.content.state.syncedAt ?? lastSyncedAt
            let isFocusItem = (target.content.state.focusCascadeId ?? target.attributes.cascadeId) == trimmedId
            let immediateState: AntigravityActivityAttributes.ContentState? = {
                if isFocusItem {
                    return buildContentState(
                        from: currentQueue,
                        store: attachedStore,
                        now: now,
                        isJustRead: true,
                        justReadRowIds: [trimmedId],
                        syncedAt: preservedSyncedAt
                    )
                } else {
                    return buildContentState(
                        from: currentQueue,
                        store: attachedStore,
                        now: now,
                        justReadRowIds: [trimmedId],
                        syncedAt: preservedSyncedAt
                    )
                }
            }()
            if let immediateState {
                // An answer that is still on its way must not say so for a whole day if iOS stops the app now.
                let immediateStaleDate: Date = isFocusItem
                    ? now.addingTimeInterval(immediateState.processingAction == nil ? 24 * 3600 : Self.activeLiveStaleInterval)
                    : computeStaleDate(showing: immediateState, queue: currentQueue, store: attachedStore, now: now)
                lastBroadcasts[target.id] = Broadcast(state: immediateState, staleDate: immediateStaleDate)
                await Self.updateActivity(
                    activityId: target.id,
                    contentState: immediateState,
                    staleDate: immediateStaleDate,
                    alertTitle: nil,
                    alertBody: nil
                )
            }

            let targetId = target.id
            let isLastItem = nextQueue.isEmpty
            let transitionDelay = isLastItem
                ? LiveQueueActivityPolicy.markReadLastItemEndDelay
                : LiveQueueActivityPolicy.markReadNextCardDelay

            // Advance to the next card, or end after the last one; cancelable by Next/MarkRead.
            let task = Task { @MainActor [weak self] in
                try? await Task.sleep(for: .seconds(transitionDelay))
                guard let self, !Task.isCancelled, !self.isAppInForeground else { return }
                let latestQueue = LiveQueueSnapshotStore.load() ?? self.lastQueueState
                if latestQueue.isEmpty {
                    self.programmaticallyEndedActivityIds.insert(targetId)
                    self.lastBroadcasts[targetId] = nil
                    self.cancelScheduledExpiryRefreshTask()
                    self.enqueueActivityOperation {
                        await Self.endActivities(ids: [targetId])
                    }
                    await self.lastActivityOpTask?.value
                    self.activeCascadeId = nil
                } else if let settledState = self.buildContentState(
                    from: latestQueue,
                    store: self.attachedStore,
                    now: Date(),
                    syncedAt: self.lastSyncedAt ?? preservedSyncedAt
                ) {
                    let staleDate = self.computeStaleDate(
                        showing: settledState,
                        queue: latestQueue,
                        store: self.attachedStore,
                        now: Date()
                    )
                    self.lastBroadcasts[targetId] = Broadcast(state: settledState, staleDate: staleDate)
                    self.enqueueActivityOperation {
                        await Self.updateActivity(
                            activityId: targetId,
                            contentState: settledState,
                            staleDate: staleDate,
                            alertTitle: nil,
                            alertBody: nil
                        )
                    }
                    await self.lastActivityOpTask?.value
                    self.activeCascadeId = latestQueue.focusCascadeId
                }
            }
            markReadTransitionTask = task
            transitionTaskToAwait = task
        }

        await transitionTaskToAwait?.value
        #endif

        await remoteSyncTask.value
    }

    private func runBoundedMarkReadSync(cascadeId: String, timeoutSeconds: TimeInterval) async -> Bool {
        let syncTask = Task { @MainActor [weak self] () -> Bool in
            guard let self, !Task.isCancelled else { return false }
            guard let store = await self.resolveStoreForIntentAction(), !Task.isCancelled else { return false }
            await store.markRead(cascadeId, emitErrors: false)
            guard !Task.isCancelled else { return false }
            NotificationCoordinator.shared.clearDeliveredNotifications(forCascadeId: cascadeId)
            WatchConnectivityBridge.shared.sync(with: store, immediate: true)
            self.publishWidgetSnapshot(from: store, forceReload: true)
            await self.widgetSnapshotWriter.drainAll()
            return true
        }
        let timeoutTask = Task { @MainActor in
            try? await Task.sleep(for: .seconds(timeoutSeconds))
            syncTask.cancel()
        }
        let succeeded = await syncTask.value
        timeoutTask.cancel()
        return succeeded && !syncTask.isCancelled
    }

    /// Executes an interactive Dynamic Island / Lock Screen button action (`Allow`, `Deny`, `Stop`).
    /// Validates via `LiveActionGuard` (0.7 s late-tap + ask-still-waiting + step-index check).
    public func performIntentAction(
        cascadeId: String,
        stepIndex: Int?,
        requestId: String? = nil,
        shownAtEpochMs: Int64? = nil,
        action: AntigravityActivityAttributes.UserActionKind
    ) async {
        LaunchMotion.appWorks()
        let trimmedCascadeId = cascadeId.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmedCascadeId.isEmpty else { return }
        // The first tap on this request is still on its way; the card already says so.
        let earlier = decisions[trimmedCascadeId]
        guard earlier?.blocksTap(stepIndex: stepIndex, requestId: requestId) != true else { return }
        let decision = LiveCardDecision(
            cascadeId: trimmedCascadeId,
            stepIndex: stepIndex,
            requestId: requestId,
            action: action
        )
        let now = Date()

        let currentQueue = LiveQueueSnapshotStore.load() ?? lastQueueState
        let currentItem = currentQueue.items.first(where: { $0.cascadeId == trimmedCascadeId })
        let effectiveShownAt: Date = {
            if let shownAtEpochMs, shownAtEpochMs > 0 {
                return Date(timeIntervalSince1970: Double(shownAtEpochMs) / 1000.0)
            }
            return currentQueue.shownAt ?? Date(timeIntervalSince1970: 0)
        }()

        let guardKind: LiveQueueActionKind = {
            switch action {
            case .approve: return .allow
            case .deny: return .deny
            case .stop: return .stop
            case .markRead: return .markRead
            case .next: return .next
            }
        }()
        let guardResult = LiveActionGuard.evaluate(
            action: LiveQueueAction(
                kind: guardKind,
                cascadeId: trimmedCascadeId,
                stepIndex: stepIndex,
                shownAt: effectiveShownAt
            ),
            currentItem: currentItem,
            now: now
        )
        if case .rejected(let reason) = guardResult {
            // An accidental early tap is ignored; a request that changed must not look decided.
            guard reason != .lateTapTooSoon else { return }
            await showFailure(of: decision.failed(at: now), store: attachedStore)
            return
        }

        // Shown before anything that can take time: restoring the session, connecting, or the request itself.
        decisions[trimmedCascadeId] = decision
        await showProgress(of: decision)

        let store = await resolveStoreForIntentAction()
        if action == .approve {
            store?.selectCascade(trimmedCascadeId, prioritizeLatestRefresh: true)
        }

        if let store, store.isNetworkingSuspended {
            await store.ensureBackgroundActionTransportReady(reason: "live-activity-action")
        }

        let rpcSucceeded: Bool
        if let store {
            switch action {
            case .approve, .deny:
                rpcSucceeded = await store.resolveShownApproval(
                    trimmedCascadeId,
                    requestId: requestId,
                    allow: action == .approve
                )
            case .stop:
                rpcSucceeded = await store.cancelCascadeStreamingFromLiveActivity(trimmedCascadeId)
            case .markRead, .next:
                rpcSucceeded = true
            }
            if rpcSucceeded {
                NotificationCoordinator.shared.clearDeliveredNotifications(forCascadeId: trimmedCascadeId)
                WatchConnectivityBridge.shared.sync(with: store, immediate: true)
                publishWidgetSnapshot(from: store, forceReload: true)
                await widgetSnapshotWriter.drainAll()
            }
        } else {
            rpcSucceeded = false
        }

        let ended = rpcSucceeded ? decision.confirmed(at: Date()) : decision.failed(at: Date())
        // A newer request of the same conversation may have been answered meanwhile. That tap keeps its place.
        if decisions[trimmedCascadeId] == decision {
            decisions[trimmedCascadeId] = ended
        }
        if rpcSucceeded {
            await updateLiveActivityAfterConfirmedAction(cascadeId: trimmedCascadeId, action: action, store: store)
        } else {
            await showFailure(of: ended, store: store)
        }
    }

    private func showProgress(of decision: LiveCardDecision) async {
        #if canImport(ActivityKit) && os(iOS)
        await lastActivityOpTask?.value
        guard let target = Activity<AntigravityActivityAttributes>.activities.first(where: {
            $0.activityState == .active
        }) else { return }
        let shown = lastBroadcasts[target.id]?.state ?? target.content.state
        let now = Date()
        let card = decision.applied(
            to: shown,
            isChinese: SharedAppGroupLanguageStore.resolveIsChinese(explicitLanguageTag: shown.preferredLanguageCode),
            now: now
        ).trimmedForActivityKitPayload()
        guard card != shown else { return }
        // If iOS stops the app before the answer is back, the card turns into "Not live" instead of waiting forever.
        let staleDate = now.addingTimeInterval(Self.activeLiveStaleInterval)
        lastBroadcasts[target.id] = Broadcast(state: card, staleDate: staleDate)
        await Self.updateActivity(
            activityId: target.id,
            contentState: card,
            staleDate: staleDate,
            alertTitle: nil,
            alertBody: nil
        )
        #else
        _ = decision
        #endif
    }

    // MARK: - iOS Home/Lock Screen Widget & Share Extension Snapshot Sync (Board 143 & v2-ios-share)

    private func publishWidgetSnapshot(
        from store: AntigravitySessionStore,
        forceReload: Bool
    ) {
        // Somebody can leave the app before that. An empty file would take the lists off the widgets.
        guard store.isLaunchDataReady else { return }
        let now = Date()
        let activeHostName = store.activeHost.hostname.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            ? "PocketIon"
            : store.activeHost.hostname
        let isLocalHostOnline = store.isDeviceNetworkReachable
            && store.activeHost.isOnline
            && store.isHostOnline(forInstanceUuid: store.activeHost.instanceId)
        let before = lastWidgetSnapshot.flatMap { $0.activeHostName == activeHostName ? $0 : nil }
        let hostOfflineSince = WidgetTime.offlineSince(
            isOnline: isLocalHostOnline,
            wasOnline: before?.isHostOnline ?? true,
            knownSince: before?.hostOfflineSince,
            lastHeardAt: store.hostSyncHealthTracker.snapshot(hostId: store.activeHost.instanceId).lastHeardAt,
            now: now
        )

        func urgencyRank(_ phase: AntigravityActivityAttributes.Phase) -> Int {
            switch phase {
            case .waitingApproval: return 0
            case .running: return 1
            case .failed: return 2
            case .unread: return 3
            case .completed: return 4
            }
        }

        // Single O(N) pass: maintain the top 3 items by `(urgencyRank, updatedAt desc)` and count
        // online running/waiting sessions without sorting all 700+ summaries on the main thread.
        var topThree: [(summary: CascadeSummary, phase: AntigravityActivityAttributes.Phase, rank: Int)] = []
        topThree.reserveCapacity(4)
        var runningCount = 0
        var waitingCount = 0
        for summary in store.summaries {
            guard !summary.isArchived && !store.isUnsentLocalNewConversation(summary.cascadeId) else { continue }
            let phase = AntigravityActivityAttributes.Phase(of: summary)
            if phase == .running || phase == .waitingApproval {
                if store.isHostOnline(for: summary) {
                    if phase == .running {
                        runningCount += 1
                    } else {
                        waitingCount += 1
                    }
                }
            }
            let rank = urgencyRank(phase)
            if topThree.count == 3 {
                let tail = topThree[2]
                if rank > tail.rank || (rank == tail.rank && summary.updatedAt <= tail.summary.updatedAt) {
                    continue
                }
            }
            var insertAt = topThree.count
            while insertAt > 0 {
                let prev = topThree[insertAt - 1]
                if rank < prev.rank || (rank == prev.rank && summary.updatedAt > prev.summary.updatedAt) {
                    insertAt -= 1
                } else {
                    break
                }
            }
            topThree.insert((summary, phase, rank), at: insertAt)
            if topThree.count > 3 {
                topThree.removeLast()
            }
        }

        let widgetItems: [PocketIonWidgetConversationItem] = topThree.map { entry in
            let summary = entry.summary
            let progress = resolveStepProgress(for: summary, in: store)
            let hostLabel = summary.isCloud
                ? "Cloud"
                : store.resolvedHostName(forInstanceUuid: summary.originInstanceUuid, fallback: summary.originHostName)
            return PocketIonWidgetConversationItem(
                id: summary.cascadeId,
                title: summary.title,
                shortTitle: compactShortTitle(summary.title),
                phase: entry.phase,
                hasFailed: summary.status == .error,
                currentStepIndex: progress.current,
                totalSteps: progress.total,
                isCloud: summary.isCloud,
                hostName: hostLabel,
                workspaceName: AntigravityCloudDetector.displayProjectLabel(summary.projectSlug),
                updatedAt: summary.updatedAt
            )
        }

        let destinations: [PocketIonShareDestination] = {
            var seen = Set<String>()
            var result: [PocketIonShareDestination] = []
            for project in store.projects {
                let name = project.name.trimmingCharacters(in: .whitespacesAndNewlines)
                guard !name.isEmpty else { continue }
                let host = project.runtime == .cloud ? "Cloud" : project.hostName
                let key = "\(name)|\(host)"
                if seen.insert(key).inserted {
                    result.append(PocketIonShareDestination(
                        id: project.id,
                        workspaceName: name,
                        hostName: host,
                        isCloud: project.runtime == .cloud
                    ))
                }
            }
            if result.isEmpty {
                for ws in store.workspaces {
                    let name = AntigravityCloudDetector.displayProjectLabel(ws.displayName)
                    let host = ws.isCloud ? "Cloud" : (ws.originHostName ?? activeHostName)
                    let key = "\(name)|\(host)"
                    if seen.insert(key).inserted {
                        result.append(PocketIonShareDestination(
                            id: ws.id,
                            workspaceName: name,
                            hostName: host,
                            isCloud: ws.isCloud
                        ))
                    }
                }
            }
            return Array(result.prefix(6))
        }()

        let snapshot = PocketIonWidgetSnapshot(
            generatedAt: now,
            activeHostName: activeHostName,
            isHostOnline: isLocalHostOnline,
            hostOfflineSince: hostOfflineSince,
            runningCount: runningCount,
            waitingCount: waitingCount,
            items: widgetItems,
            destinations: destinations,
            preferredLanguageCode: store.appearancePreferences.language.rawValue
        )
        lastWidgetSnapshot = snapshot

        var shouldReload = forceReload
        #if canImport(WidgetKit) && os(iOS)
        let content = WidgetReloadPlan.Content(
            isHostOnline: isLocalHostOnline,
            waitingCount: waitingCount,
            runningCount: runningCount,
            rows: widgetItems.map {
                WidgetReloadPlan.Row(
                    id: $0.id,
                    phase: $0.phase,
                    currentStepIndex: $0.currentStepIndex,
                    totalSteps: $0.totalSteps
                )
            }
        )
        if forceReload || widgetReloadPlan.isDue(for: content, now: now) {
            widgetReloadPlan = widgetReloadPlan.showing(content, at: now)
            shouldReload = true
        }
        #endif

        widgetSnapshotWriter.enqueue(snapshot, flag: shouldReload)
    }

    private func compactShortTitle(_ raw: String) -> String {
        let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        guard trimmed.count > 18 else { return trimmed }
        let prefixes = ["Add ", "Fix ", "Update ", "Implement ", "Create "]
        for prefix in prefixes where trimmed.hasPrefix(prefix) {
            let shortened = String(trimmed.dropFirst(prefix.count))
            if !shortened.isEmpty {
                return shortened.prefix(1).uppercased() + shortened.dropFirst()
            }
        }
        return trimmed
    }

    private func resolveStoreForIntentAction() async -> AntigravitySessionStore? {
        if let existing = attachedStore, !existing.isVerificationMode {
            if !existing.hasLiveActionTransport
                && (!existing.isInitialSessionCheckComplete || existing.isConnectingToBackend) {
                for _ in 0..<80 {
                    try? await Task.sleep(for: .milliseconds(50))
                    if existing.hasLiveActionTransport || existing.isInitialSessionCheckComplete {
                        break
                    }
                }
            }
            if existing.hasLiveActionTransport {
                return existing
            }
        }

        let store = attachedStore ?? AntigravitySessionStore.makeLiveStore()
        if attachedStore == nil {
            AntigravityApp.attachLiveWebKitCookieBridge(to: store)
            store.prepareFastLaunchSessionState()
        }
        guard let saved = await store.hydrateForLaunch() else {
            return nil
        }
        if saved.channel == .cloudRelay,
           let savedCookie = saved.sessionCookie,
           SAPISIDHashGenerator.hasRequiredGoogleAuthCookies(savedCookie) {
            CloudRelayLiveCookieCache.shared.update(savedCookie)
        }
        if store.kmpEngine == nil {
            store.kmpEngine = await Task.detached(priority: .userInitiated) {
                KmpCoreEngineAdapter.makeDefault()
            }.value
        }
        let connected = await store.connectSavedCredentials(saved)
        if !connected,
           saved.channel == .cloudRelay,
           !CloudRelayCookieExtractor.hasActiveWebKitSession {
            let targetHost = RemoteHostInstance.parseRemoteControlTarget(saved.endpointURLString)
                .flatMap { URL(string: $0.relayOrigin)?.host } ?? "antigravity.google.com"
            if let webKitCookie = await CloudRelayCookieExtractor.readGoogleCookieHeader(
                forHost: targetHost,
                allowColdWebKitWakeup: true,
                allowEmptyCookieWarmup: true
            ),
               SAPISIDHashGenerator.hasRequiredGoogleAuthCookies(webKitCookie),
               webKitCookie != saved.sessionCookie {
                var refreshed = saved
                refreshed.sessionCookie = webKitCookie
                _ = await store.connectSavedCredentials(refreshed)
            }
        }
        guard store.hasLiveActionTransport else {
            return nil
        }
        return store
    }

    /// Says that the tap did not work and brings the buttons back. Never touches a newer request.
    private func showFailure(of failed: LiveCardDecision, store: AntigravitySessionStore?) async {
        #if canImport(ActivityKit) && os(iOS)
        coalescedSyncTask?.cancel()
        coalescedSyncTask = nil
        await lastActivityOpTask?.value
        guard let target = Activity<AntigravityActivityAttributes>.activities.first(where: {
            $0.activityState == .active
        }) else { return }
        let shown = lastBroadcasts[target.id]?.state ?? target.content.state
        // After a flip the card is about another conversation. `decisions` keeps the text for the way back.
        guard shown.focusCascadeId ?? failed.cascadeId == failed.cascadeId else { return }

        let now = Date()
        let queue = LiveQueueSnapshotStore.load() ?? lastQueueState
        // A tap that was refused right away is not in `decisions`: the text goes on the card that was tapped.
        let latest = decisions[failed.cascadeId] == failed
            ? buildContentState(from: queue, store: store, now: now, syncedAt: shown.syncedAt ?? lastSyncedAt)
            : nil
        let card = latest ?? failed.applied(
            to: shown,
            isChinese: SharedAppGroupLanguageStore.resolveIsChinese(explicitLanguageTag: shown.preferredLanguageCode),
            now: now
        ).trimmedForActivityKitPayload()
        guard card != shown else { return }
        let staleDate = computeStaleDate(showing: card, queue: queue, store: store, now: now)
        lastBroadcasts[target.id] = Broadcast(state: card, staleDate: staleDate)
        await Self.updateActivity(
            activityId: target.id,
            contentState: card,
            staleDate: staleDate,
            alertTitle: nil,
            alertBody: nil
        )
        #else
        _ = (failed, store)
        #endif
    }

    private func updateLiveActivityAfterConfirmedAction(
        cascadeId: String,
        action: AntigravityActivityAttributes.UserActionKind,
        store: AntigravitySessionStore?
    ) async {
        #if canImport(ActivityKit) && os(iOS)
        coalescedSyncTask?.cancel()
        coalescedSyncTask = nil
        allowedCollapseTask?.cancel()
        allowedCollapseTask = nil
        await lastActivityOpTask?.value

        let activeActivities = Activity<AntigravityActivityAttributes>.activities.filter {
            $0.activityState == .active
        }
        guard let target = activeActivities.first(where: {
            $0.content.state.focusCascadeId == cascadeId || $0.attributes.cascadeId == cascadeId
        }) ?? activeActivities.first else {
            return
        }
        let targetId = target.id
        let currentTargetState = lastBroadcasts[targetId]?.state ?? target.content.state
        let now = Date()
        lastSyncedAt = now

        let isZh = SharedAppGroupLanguageStore.resolveIsChinese(
            explicitLanguageTag: store?.appearancePreferences.language.rawValue
                ?? currentTargetState.preferredLanguageCode
        )

        if let store, !store.summaries.isEmpty {
            let nonUnsent = store.summaries.filter { !store.isUnsentLocalNewConversation($0.cascadeId) }
            let previousQueue = LiveQueueSnapshotStore.load() ?? lastQueueState
            let updatedQueue = LiveQueue.update(
                previous: previousQueue,
                summaries: nonUnsent,
                isHostOnline: { store.isHostOnline(for: $0) },
                now: now
            )
            lastQueueState = updatedQueue
            LiveQueueSnapshotStore.save(updatedQueue)

            // `decisions` puts the outcome on the card of the conversation it is about, not on one flipped to meanwhile.
            if let nextState = buildContentState(from: updatedQueue, store: store, now: now, syncedAt: now) {
                let staleDate = computeStaleDate(showing: nextState, queue: updatedQueue, store: store, now: now)
                lastBroadcasts[targetId] = Broadcast(state: nextState, staleDate: staleDate)
                await Self.updateOrEndActivity(
                    activityId: targetId,
                    contentState: nextState,
                    staleDate: staleDate,
                    autoEndAfterSeconds: nil
                )
                activeCascadeId = updatedQueue.focusCascadeId

                if case .confirmed = nextState.tapStatus(isChinese: isZh) {
                    scheduleConfirmationCollapse(activityId: targetId, cascadeId: cascadeId)
                }
                return
            }

            // Queue is now empty after Deny/Stop: end cleanly after brief feedback.
            let endedState = currentTargetState.applyingUserAction(
                action,
                isChinese: isZh,
                rpcSucceeded: true
            )
            programmaticallyEndedActivityIds.insert(targetId)
            lastBroadcasts[targetId] = nil
            await Self.updateOrEndActivity(
                activityId: targetId,
                contentState: endedState.trimmedForActivityKitPayload(),
                staleDate: now.addingTimeInterval(LiveCardDecision.confirmationVisibleInterval),
                autoEndAfterSeconds: LiveCardDecision.confirmationVisibleInterval
            )
            activeCascadeId = nil
            return
        }

        let updatedState = currentTargetState.applyingUserAction(
            action,
            isChinese: isZh,
            rpcSucceeded: true
        )
        let shouldAutoEnd = (action == .stop || action == .deny)
            && updatedState.effectiveRunningCount == 0
            && updatedState.effectiveWaitingCount == 0
            && updatedState.effectiveUnreadCount == 0
        let trimmedState = updatedState.trimmedForActivityKitPayload()
        let intentStaleDate = now.addingTimeInterval(Self.activeLiveStaleInterval)
        if shouldAutoEnd {
            programmaticallyEndedActivityIds.insert(targetId)
            lastBroadcasts[targetId] = nil
        } else {
            lastBroadcasts[targetId] = Broadcast(state: trimmedState, staleDate: intentStaleDate)
        }
        await Self.updateOrEndActivity(
            activityId: targetId,
            contentState: trimmedState,
            staleDate: intentStaleDate,
            autoEndAfterSeconds: shouldAutoEnd ? LiveCardDecision.confirmationVisibleInterval : nil
        )
        if action == .approve && !shouldAutoEnd {
            scheduleConfirmationCollapse(activityId: targetId, cascadeId: cascadeId)
        }
        #else
        _ = (cascadeId, action, store)
        #endif
    }

    #if canImport(ActivityKit) && os(iOS)
    private func scheduleConfirmationCollapse(activityId: String, cascadeId: String) {
        allowedCollapseTask?.cancel()
        // Without this, iOS can stop an app that it woke for the tap before the text is taken down again.
        let backgroundTime = BackgroundTaskBox()
        backgroundTime.set(UIApplication.shared.beginBackgroundTask(withName: "PocketIonLiveCardConfirmation") {
            backgroundTime.endIfNeeded()
        })
        allowedCollapseTask = Task { @MainActor [weak self] in
            defer { backgroundTime.endIfNeeded() }
            try? await Task.sleep(for: .seconds(LiveCardDecision.confirmationVisibleInterval))
            guard let self, !Task.isCancelled, !self.isAppInForeground else { return }
            // Starts from the card as it is now: a refresh may have changed it, and a flip may have replaced it.
            guard var settled = self.lastBroadcasts[activityId]?.state,
                  settled.focusCascadeId ?? cascadeId == cascadeId,
                  case .confirmed = settled.tapStatus(isChinese: false) else { return }
            settled.isJustAllowed = false
            settled.actionFeedback = nil
            let finalSettled = settled.trimmedForActivityKitPayload()
            let collapseStaleDate = Date().addingTimeInterval(Self.activeLiveStaleInterval)
            self.lastBroadcasts[activityId] = Broadcast(state: finalSettled, staleDate: collapseStaleDate)
            self.enqueueActivityOperation {
                await Self.updateActivity(
                    activityId: activityId,
                    contentState: finalSettled,
                    staleDate: collapseStaleDate,
                    alertTitle: nil,
                    alertBody: nil
                )
            }
            await self.lastActivityOpTask?.value
        }
    }
    #endif

    /// Publishes a deterministic real `ActivityKit` Live Activity for simulator Dynamic Island capture.
    ///
    /// Returns `"active"` once ActivityKit accepted the request, otherwise the reason it did not, so the
    /// showcase UI test can fail with the real cause instead of capturing an empty Home Screen.
    public func startShowcaseDemoActivity() async -> String {
        #if canImport(ActivityKit) && os(iOS)
        // ActivityKit only accepts requests from a foreground app, and `.task` can run before activation.
        let activationDeadline = Date().addingTimeInterval(10)
        while UIApplication.shared.applicationState != .active {
            guard Date() < activationDeadline, !Task.isCancelled else {
                return "app never became active (applicationState=\(UIApplication.shared.applicationState.rawValue))"
            }
            try? await Task.sleep(for: .milliseconds(100))
        }
        guard ActivityAuthorizationInfo().areActivitiesEnabled else {
            return "Live Activities are disabled for this app"
        }
        let existingIds = Activity<AntigravityActivityAttributes>.activities.map(\.id)
        for id in existingIds {
            programmaticallyEndedActivityIds.insert(id)
        }
        await Self.endActivities(ids: existingIds)
        let now = Date()
        let attributes = AntigravityActivityAttributes(
            cascadeId: "cas-rate-limiter",
            cascadeTitle: "Add rate limiter",
            hostName: "MacBook Pro",
            workspaceName: "ledger-svc",
            branchName: "main"
        )
        let contentState = AntigravityActivityAttributes.ContentState(
            statusRaw: CortexStepStatus.inProgress.jsonName,
            currentStepIndex: 4,
            totalSteps: 7,
            activeToolAction: "Running the tests",
            pendingApprovalCommand: nil,
            elapsedSeconds: 161,
            additions: 128,
            deletions: 14,
            runningTaskCount: 1,
            waitingTaskCount: 1,
            completedTaskCount: 0,
            startedAt: now.addingTimeInterval(-161),
            focusTitle: "Dark mode for settings",
            focusCascadeId: "cas-dark-settings",
            topAgents: [
                AntigravityActivityAttributes.AgentSummaryItem(
                    id: "cas-rate-limiter",
                    title: "Add rate limiter",
                    subtitle: "4 of 7 done · needs approval",
                    phase: .waitingApproval,
                    trailingLabel: "Review"
                ),
                AntigravityActivityAttributes.AgentSummaryItem(
                    id: "cas-dark-settings",
                    title: "Dark mode for settings",
                    subtitle: "Cloud · 2 of 5 done",
                    phase: .running,
                    trailingLabel: "6:12"
                ),
                AntigravityActivityAttributes.AgentSummaryItem(
                    id: "cas-flaky-test",
                    title: "Fix flaky retry test",
                    subtitle: "MacBook Pro · new reply",
                    phase: .unread,
                    trailingLabel: "Mark read",
                    finishedAt: now.addingTimeInterval(-300)
                )
            ],
            showCommandInDynamicIsland: false,
            hasPendingCommandApproval: false,
            focusWorkspaceName: "pocketion",
            focusHostName: "Cloud",
            focusIndex: 1,
            queueCount: 3,
            unreadCount: 1,
            shownAt: now.addingTimeInterval(-2),
            frontCascadeId: "cas-rate-limiter",
            frontPhase: .waitingApproval,
            syncedAt: now
        ).trimmedForActivityKitPayload()
        do {
            let created = try Activity.request(
                attributes: attributes,
                content: ActivityContent(
                    state: contentState,
                    staleDate: now.addingTimeInterval(300)
                ),
                pushType: nil
            )
            observeActivityDismissalIfNeeded(created)
            activeCascadeId = "cas-dark-settings"
            return "active"
        } catch {
            return "Activity.request failed: \(error)"
        }
        #else
        return "ActivityKit is unavailable"
        #endif
    }

    private func markActiveActivitiesStaleNow() {
        #if canImport(ActivityKit) && os(iOS)
        let now = Date()
        let targets: [StaleActivityTarget] = Activity<AntigravityActivityAttributes>.activities.compactMap { activity in
            var state = lastBroadcasts[activity.id]?.state ?? activity.content.state
            guard activity.activityState == .active,
                  state.tapStatus(isChinese: false) == nil,
                  state.canRenderStaleForFocus || state.canRenderStaleForFront else {
                return nil
            }
            if state.processingAction == .next {
                state.processingAction = nil
            }
            if let lastSyncedAt {
                state.syncedAt = state.syncedAt.map { max($0, lastSyncedAt) } ?? lastSyncedAt
            }
            return StaleActivityTarget(id: activity.id, state: state)
        }
        guard !targets.isEmpty else { return }
        for target in targets {
            lastBroadcasts[target.id] = Broadcast(state: target.state, staleDate: now)
        }
        enqueueActivityOperation {
            for target in targets {
                await Self.updateActivity(
                    activityId: target.id,
                    contentState: target.state,
                    staleDate: now,
                    alertTitle: nil,
                    alertBody: nil
                )
            }
        }
        #endif
    }

    private func enqueueActivityOperation(_ operation: @escaping @Sendable () async -> Void) {
        let previous = lastActivityOpTask
        let next = Task.detached(priority: .utility) {
            await previous?.value
            await operation()
        }
        lastActivityOpTask = next
    }

    /// The start of the turn, or the one a card already shows: after a restart the messages may not be loaded yet.
    private func runStart(of cascadeId: String, in store: AntigravitySessionStore?) -> Date? {
        if let start = store?.turnStartedAt(forCascadeId: cascadeId) ?? runStartTimes[cascadeId] { return start }
        #if canImport(ActivityKit) && os(iOS)
        for state in Activity<AntigravityActivityAttributes>.activities.map(\.content.state) {
            let row = state.topAgents?.first { $0.id == cascadeId }
            if let start = row?.startedAt ?? (state.focusCascadeId == cascadeId ? state.startedAt : nil) { return start }
        }
        #endif
        return nil
    }

    private func refreshRunStartTimes(from store: AntigravitySessionStore) {
        var activeNowIds = Set<String>()
        for summary in store.summaries where !summary.isArchived && !store.isUnsentLocalNewConversation(summary.cascadeId) && store.isHostOnline(for: summary) {
            if summary.status == .waiting || summary.status == .blocked || summary.isEffectivelyRunning {
                activeNowIds.insert(summary.cascadeId)
                if let start = store.turnStartedAt(forCascadeId: summary.cascadeId) {
                    runStartTimes[summary.cascadeId] = start
                }
            }
        }
        for id in Array(runStartTimes.keys) where !activeNowIds.contains(id) {
            runStartTimes.removeValue(forKey: id)
        }
    }

    private func resolveStepProgress(
        for summary: CascadeSummary,
        in store: AntigravitySessionStore
    ) -> (current: Int, total: Int) {
        if let tb = store.stepsByCascadeId[summary.cascadeId]?.last(where: { ($0.taskBoundary?.totalCount ?? 0) > 0 })?.taskBoundary {
            let total = max(1, tb.totalCount)
            let current = min(max(0, tb.completedCount), total)
            return (current: current, total: total)
        }
        if summary.totalSteps > summary.currentStepIndex && summary.totalSteps > 0 {
            return (current: max(1, summary.currentStepIndex), total: summary.totalSteps)
        }
        let executedSteps = max(1, summary.stepCount > 0 ? summary.stepCount : summary.currentStepIndex)
        return (current: executedSteps, total: 0)
    }

    #if canImport(ActivityKit) && os(iOS)
    private nonisolated static func updateActivity(
        activityId: String,
        contentState: AntigravityActivityAttributes.ContentState,
        staleDate: Date,
        alertTitle: String?,
        alertBody: String?
    ) async {
        guard let existing = Activity<AntigravityActivityAttributes>.activities.first(where: {
            $0.id == activityId && $0.activityState == .active
        }) else {
            return
        }
        let content = ActivityContent(
            state: contentState,
            staleDate: staleDate
        )
        if let alertTitle, let alertBody {
            let alert = AlertConfiguration(
                title: LocalizedStringResource(stringLiteral: alertTitle),
                body: LocalizedStringResource(stringLiteral: alertBody),
                sound: .default
            )
            await existing.update(content, alertConfiguration: alert)
        } else {
            await existing.update(content)
        }
    }

    private nonisolated static func updateOrEndActivity(
        activityId: String,
        contentState: AntigravityActivityAttributes.ContentState,
        staleDate: Date,
        autoEndAfterSeconds: TimeInterval?
    ) async {
        guard let existing = Activity<AntigravityActivityAttributes>.activities.first(where: {
            $0.id == activityId && $0.activityState == .active
        }) else {
            return
        }
        let content = ActivityContent(
            state: contentState,
            staleDate: staleDate
        )
        if let delay = autoEndAfterSeconds {
            await existing.end(content, dismissalPolicy: .after(Date().addingTimeInterval(delay)))
        } else {
            await existing.update(content)
        }
    }

    private nonisolated static func endActivities(ids: [String]) async {
        for activityId in ids {
            guard let activity = Activity<AntigravityActivityAttributes>.activities.first(where: { $0.id == activityId }) else {
                continue
            }
            await activity.end(nil, dismissalPolicy: .immediate)
        }
    }
    #endif
}
