import Foundation
import AntigravityData
#if canImport(ActivityKit)
import ActivityKit
#endif
#if canImport(WidgetKit)
import WidgetKit
#endif
#if canImport(LocalAuthentication)
import LocalAuthentication
#endif
#if canImport(UIKit)
import UIKit
#endif

/// Synchronizes active `AntigravitySessionStore` agent runs into real iOS Dynamic Island,
/// Lock Screen Live Activities (`Activity<AntigravityActivityAttributes>`), Home/Lock Screen
/// WidgetKit timelines (`PocketIonAgentsWidget`), and `PocketIonShare` destination metadata.
///
/// Design invariants:
/// - Counts ONLY non-archived conversations whose backing host/runtime is currently reachable
///   (`store.isHostOnline(for:)`), preventing offline cached host shards from showing phantom runs.
/// - Respects Board 127 preferences (`PocketIonLiveActivityPreferences.isLiveActivitiesEnabled`
///   and `showCommandInDynamicIsland`, default `true` / `false`); Lock Screen & Widgets NEVER
///   expose raw command text.
/// - Sends `AlertConfiguration` strictly once per waiting approval request (never for progress or failure).
/// - Ends settled Done Live Activities after 8 seconds (`Board 141`/`156`) and collapses transient
///   Allowed checkmark feedback after 4 seconds (`Board 156`).
/// - Evaluates foreground `LAContext` Face ID / device authentication on `ApproveWaitingStepIntent`
///   before sending the approval RPC.
@MainActor
public final class LiveActivityCoordinator {
    public static let shared = LiveActivityCoordinator()

    /// Freshness horizon while live background updates are actively running (refreshed every 6-10s).
    private static let activeLiveStaleInterval: TimeInterval = 45
    /// Board 141 & 156: Done Live Activity stays compact for 8s, then ends.
    private static let doneDismissDelaySeconds: TimeInterval = 8.0
    /// Board 156: Allowed state shows emerald checkmark then collapses after 4s.
    private static let allowedCollapseDelaySeconds: TimeInterval = 4.0
    /// Board 143: Budget-friendly widget timeline reload throttle (<= 1 per minute).
    private static let widgetReloadMinIntervalSeconds: TimeInterval = 60.0

    private struct StaleActivityTarget: Sendable {
        let id: String
        let state: AntigravityActivityAttributes.ContentState
    }

    private weak var attachedStore: AntigravitySessionStore?
    private var activeCascadeId: String? = nil
    private var isAppInForeground: Bool = true
    private var trackedActiveCascadeIds: Set<String> = []
    private var completedWhileAwayIds: Set<String> = []
    private var failedWhileAwayIds: Set<String> = []
    private var runStartTimes: [String: Date] = [:]
    private var lastAlertedWaitingKey: String? = nil
    private var hostOfflineSince: Date? = nil
    private var lastWidgetReloadAt: Date? = nil
    private var lastWidgetUrgencySignature: String? = nil

    private var lastActivityOpTask: Task<Void, Never>? = nil
    private var backgroundSyncTask: Task<Void, Never>? = nil
    private var coalescedSyncTask: Task<Void, Never>? = nil
    private var allowedCollapseTask: Task<Void, Never>? = nil
    private var isBackgroundLiveSyncActive: Bool = false
    private var backgroundSuspendCallback: (@MainActor () -> Void)? = nil
    #if canImport(UIKit) && os(iOS)
    private var backgroundTaskId: UIBackgroundTaskIdentifier = .invalid
    #endif

    private init() {}

    /// Attaches the live `AntigravitySessionStore` on launch (zero I/O, Frame-0 safe) so
    /// `LiveActivityIntent` actions (Allow / Deny / Stop) can reuse the live session.
    public func attach(store: AntigravitySessionStore) {
        guard !store.isVerificationMode else { return }
        attachedStore = store
    }

    /// True when at least one reachable non-archived task is currently running or awaiting confirmation.
    public func hasActiveLiveTasks(in store: AntigravitySessionStore) -> Bool {
        store.hasActiveLiveTasks
    }

    /// Updates whether the app is actively visible in the foreground.
    public func setAppForeground(_ isForeground: Bool, store: AntigravitySessionStore) {
        guard !store.isVerificationMode else { return }
        attachedStore = store
        isAppInForeground = isForeground
        publishWidgetSnapshot(from: store, forceReload: false)
        if isForeground {
            stopBackgroundLiveSync(markPaused: false, invokeSuspend: false)
            allowedCollapseTask?.cancel()
            allowedCollapseTask = nil
            completedWhileAwayIds.removeAll()
            failedWhileAwayIds.removeAll()
            lastAlertedWaitingKey = nil
            endAllActivities(preserveRunStartTimes: true)
            refreshTrackedActiveTasks(from: store, recordCompletions: false)
        } else {
            sync(with: store)
        }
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
                await store.refreshActiveLiveProgressOnce()
                guard !Task.isCancelled, !self.isAppInForeground, self.isBackgroundLiveSyncActive else {
                    break
                }
                self.sync(with: store)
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
    /// any remaining non-completed Dynamic Island Live Activity stale immediately.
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

        // Keep Home/Lock Screen widgets & Share destinations fresh (throttled <= 1/min).
        publishWidgetSnapshot(from: store, forceReload: false)

        // Fast-path when app is actively in the foreground: skip ActivityKit IPCs on startup/scroll.
        if isAppInForeground {
            coalescedSyncTask?.cancel()
            coalescedSyncTask = nil
            #if canImport(ActivityKit) && os(iOS)
            if !Activity<AntigravityActivityAttributes>.activities.isEmpty {
                endAllActivities(preserveRunStartTimes: true)
            }
            #endif
            return
        }

        coalescedSyncTask?.cancel()
        coalescedSyncTask = Task { @MainActor [weak self, weak store] in
            try? await Task.sleep(for: .milliseconds(250))
            guard let self, let store, !Task.isCancelled, !self.isAppInForeground else { return }
            self.performBackgroundSyncNow(with: store)
        }
    }

    private struct BuiltActivityPayload {
        let contentState: AntigravityActivityAttributes.ContentState
        let summary: CascadeSummary
        let isWaiting: Bool
        let isRunning: Bool
        let isFailed: Bool
        let pendingCmd: String?
        let currentProgress: Int
        let completedCount: Int
    }

    private func buildActivityPayload(
        from store: AntigravitySessionStore,
        actionFeedback: String? = nil,
        actionFeedbackIsError: Bool? = nil,
        isJustAllowed: Bool? = nil
    ) -> BuiltActivityPayload? {
        let eligible = eligibleSummaries(in: store)
        let waitingSummaries = eligible.filter { $0.status == .waiting || $0.status == .blocked }
        let runningSummaries = eligible.filter { $0.status == .inProgress || $0.status == .pending }

        let summaryById = Dictionary(eligible.map { ($0.cascadeId, $0) }, uniquingKeysWith: { first, _ in first })
        let failedSummaries = failedWhileAwayIds.compactMap { summaryById[$0] }
        let completedSummaries = completedWhileAwayIds.compactMap { summaryById[$0] }
        let completedCount = completedSummaries.count

        // Priority: 1. Needs you -> 2. Running -> 3. Failed while away -> 4. Done while away.
        guard let summary = waitingSummaries.first
            ?? runningSummaries.first
            ?? failedSummaries.first
            ?? completedSummaries.first else {
            return nil
        }

        let cascadeId = summary.cascadeId
        let startTime = runStartTimes[cascadeId] ?? Date()
        if waitingSummaries.contains(where: { $0.cascadeId == cascadeId })
            || runningSummaries.contains(where: { $0.cascadeId == cascadeId }) {
            runStartTimes[cascadeId] = startTime
        }

        let isWaiting = (summary.status == .waiting || summary.status == .blocked)
        let isRunning = (summary.status == .inProgress || summary.status == .pending)
        let isFailed = !isWaiting && !isRunning && (summary.status == .error || failedWhileAwayIds.contains(cascadeId))
        let isQuestionOnly = isWaiting && store.isWaitingConversationQuestionOnly(summary)

        let pendingWaiting: CascadeStep? = {
            if store.activeCascadeId == cascadeId, let pending = store.pendingWaitingStep {
                return pending
            }
            return store.waitingStep(forCascadeId: cascadeId)
        }()
        let pendingCmdCandidates: [String?] = [
            pendingWaiting.flatMap { WaitingInteractionPreviewFormatter.formatPreview(step: $0) },
            summary.pendingInteractionTitle
        ]
        let pendingCmd: String? = pendingCmdCandidates.compactMap { $0 }.first(where: { !$0.isEmpty })

        let showCommandInIsland = PocketIonLiveActivityPreferences.showCommandInDynamicIsland()
        let hasPendingCommand = isWaiting && !isQuestionOnly && pendingCmd != nil

        let progress = resolveStepProgress(for: summary, in: store)
        let statusRawForState: String = {
            if isWaiting || isRunning {
                return summary.status.jsonName
            }
            if isFailed {
                return CortexStepStatus.error.jsonName
            }
            return CortexStepStatus.done.jsonName
        }()
        let appLanguage = store.appearancePreferences.language
        let isZh = appLanguage.isChinese
        let activeToolActionText: String = {
            if isWaiting && isQuestionOnly, let pendingCmd, !pendingCmd.isEmpty {
                return pendingCmd
            }
            if summary.statusSubtitle.isEmpty {
                if isWaiting { return "Needs your approval" }
                if isFailed { return "Failed" }
                return isRunning ? "Working..." : "Done"
            }
            return summary.statusSubtitle
        }()

        // Build privacy-safe top 2 agents for Lock Screen grouped card (Board 141).
        let activeOrdered = waitingSummaries + runningSummaries
        let topAgents: [AntigravityActivityAttributes.AgentSummaryItem]? = {
            guard activeOrdered.count >= 2 else { return nil }
            let formatter = DateFormatter()
            formatter.dateFormat = "HH:mm"
            return activeOrdered.prefix(2).map { item in
                let itemWaiting = (item.status == .waiting || item.status == .blocked)
                let itemProgress = resolveStepProgress(for: item, in: store)
                let itemHost = item.isCloud
                    ? (isZh ? "云端" : "Cloud")
                    : store.resolvedHostName(forInstanceUuid: item.originInstanceUuid, fallback: item.originHostName)
                let subtitle: String = {
                    if itemWaiting {
                        if itemProgress.total > 0 {
                            return isZh
                                ? "已完成 \(itemProgress.current)/\(itemProgress.total) · 需要批准"
                                : "\(itemProgress.current) of \(itemProgress.total) done · needs approval"
                        }
                        return isZh ? "\(itemHost) · 需要批准" : "\(itemHost) · needs approval"
                    } else {
                        if itemProgress.total > 0 {
                            return isZh
                                ? "\(itemHost) · 已完成 \(itemProgress.current)/\(itemProgress.total)"
                                : "\(itemHost) · \(itemProgress.current) of \(itemProgress.total) done"
                        }
                        return isZh ? "\(itemHost) · 运行中" : "\(itemHost) · running"
                    }
                }()
                return AntigravityActivityAttributes.AgentSummaryItem(
                    id: item.cascadeId,
                    title: item.title,
                    subtitle: subtitle,
                    phase: itemWaiting ? .waitingApproval : .running,
                    trailingLabel: itemWaiting ? (isZh ? "查看" : "Review") : formatter.string(from: item.updatedAt),
                    currentStepIndex: itemProgress.current,
                    totalSteps: itemProgress.total,
                    isCloud: item.isCloud,
                    hostName: itemHost
                )
            }
        }()

        let contentState = AntigravityActivityAttributes.ContentState(
            statusRaw: statusRawForState,
            currentStepIndex: progress.current,
            totalSteps: progress.total,
            activeToolAction: activeToolActionText,
            // Defense-in-depth: strip raw command from IPC payload unless opted in (Board 127 default OFF).
            pendingApprovalCommand: (hasPendingCommand && showCommandInIsland) ? pendingCmd : nil,
            pendingApprovalStepIndex: (isWaiting && !isQuestionOnly) ? pendingWaiting?.stepIndex : nil,
            elapsedSeconds: max(1, Int(Date().timeIntervalSince(startTime))),
            additions: summary.totalAdditions,
            deletions: summary.totalDeletions,
            runningTaskCount: runningSummaries.count,
            waitingTaskCount: waitingSummaries.count,
            completedTaskCount: completedCount,
            startedAt: (isRunning || isWaiting) ? startTime : nil,
            focusTitle: summary.title,
            focusCascadeId: cascadeId,
            actionFeedback: actionFeedback,
            actionFeedbackIsError: actionFeedbackIsError,
            preferredLanguageCode: appLanguage.rawValue,
            topAgents: topAgents,
            showCommandInDynamicIsland: showCommandInIsland,
            hasPendingCommandApproval: hasPendingCommand,
            isJustAllowed: isJustAllowed
        )
        return BuiltActivityPayload(
            contentState: contentState,
            summary: summary,
            isWaiting: isWaiting,
            isRunning: isRunning,
            isFailed: isFailed,
            pendingCmd: pendingCmd,
            currentProgress: progress.current,
            completedCount: completedCount
        )
    }

    private func performBackgroundSyncNow(with store: AntigravitySessionStore) {
        guard !store.isVerificationMode, !isAppInForeground else { return }
        refreshTrackedActiveTasks(from: store, recordCompletions: true)

        #if canImport(ActivityKit) && os(iOS)
        guard ActivityAuthorizationInfo().areActivitiesEnabled,
              PocketIonLiveActivityPreferences.isLiveActivitiesEnabled() else {
            endAllActivities(preserveRunStartTimes: true)
            return
        }

        guard let built = buildActivityPayload(from: store) else {
            endAllActivities(preserveRunStartTimes: true)
            return
        }

        let summary = built.summary
        let cascadeId = summary.cascadeId
        let isWaiting = built.isWaiting
        let isRunning = built.isRunning
        let isFailed = built.isFailed
        let contentState = built.contentState
        let appLanguage = store.appearancePreferences.language

        // Board 156: alertConfiguration strictly ONCE per waiting request — NEVER for progress or failed states.
        var alertTitle: String? = nil
        var alertBody: String? = nil
        if isWaiting {
            let alertKey = "\(cascadeId):\(contentState.pendingApprovalStepIndex ?? built.currentProgress):\(built.pendingCmd ?? "")"
            if alertKey != lastAlertedWaitingKey {
                lastAlertedWaitingKey = alertKey
                let isZh = appLanguage.isChinese
                alertTitle = isZh ? "需要你确认" : "Needs approval"
                // Privacy-safe alert body (never leak raw command on Lock Screen banner).
                alertBody = summary.title
            }
        }

        let isSettledDone = !(isRunning || isWaiting || isFailed)
        let staleDate: Date = {
            if isSettledDone || isFailed {
                return Date().addingTimeInterval(Self.doneDismissDelaySeconds)
            }
            if store.isNetworkingSuspended && !isBackgroundLiveSyncActive {
                return Date()
            }
            return Date().addingTimeInterval(Self.activeLiveStaleInterval)
        }()

        let activeActivities = Activity<AntigravityActivityAttributes>.activities.filter {
            $0.activityState == .active
        }

        if let existing = activeActivities.first {
            let existingId = existing.id
            let duplicateIds = activeActivities.dropFirst().map(\.id)
            if !duplicateIds.isEmpty {
                enqueueActivityOperation {
                    await Self.endActivities(ids: duplicateIds)
                }
            }
            if isSettledDone {
                // Board 141 & 156: Done stays compact for 8 seconds, then ends.
                enqueueActivityOperation {
                    await Self.updateOrEndActivity(
                        activityId: existingId,
                        contentState: contentState,
                        staleDate: staleDate,
                        autoEndAfterSeconds: Self.doneDismissDelaySeconds
                    )
                }
                completedWhileAwayIds.removeAll()
                activeCascadeId = nil
                return
            }

            let titleForAlert = alertTitle
            let bodyForAlert = alertBody
            enqueueActivityOperation {
                await Self.updateActivity(
                    activityId: existingId,
                    contentState: contentState,
                    staleDate: staleDate,
                    alertTitle: titleForAlert,
                    alertBody: bodyForAlert
                )
            }
            activeCascadeId = cascadeId
            return
        }

        // Do not start a brand-new Live Activity if all tasks are already Done.
        guard !isSettledDone else { return }

        let attributes = AntigravityActivityAttributes(
            cascadeId: cascadeId,
            cascadeTitle: summary.title,
            hostName: summary.isCloud
                ? "Cloud"
                : store.resolvedHostName(forInstanceUuid: summary.originInstanceUuid, fallback: summary.originHostName),
            workspaceName: AntigravityCloudDetector.displayProjectLabel(summary.projectSlug),
            branchName: summary.branchName.isEmpty ? "main" : summary.branchName
        )
        do {
            _ = try Activity.request(
                attributes: attributes,
                content: ActivityContent(
                    state: contentState,
                    staleDate: staleDate
                ),
                pushType: nil
            )
            activeCascadeId = cascadeId
        } catch {
            // Live Activity request may be denied when already fully backgrounded or unsupported on simulator
        }
        #else
        _ = store
        #endif
    }

    public func endAllActivities(preserveRunStartTimes: Bool = false) {
        #if canImport(ActivityKit) && os(iOS)
        let activityIds = Activity<AntigravityActivityAttributes>.activities.map(\.id)
        if !activityIds.isEmpty {
            enqueueActivityOperation {
                await Self.endActivities(ids: activityIds)
            }
        }
        #endif
        if !preserveRunStartTimes {
            runStartTimes.removeAll()
        }
        activeCascadeId = nil
    }

    /// Executes an interactive Dynamic Island / Lock Screen button action (`Allow`, `Deny`, `Stop`).
    /// For `.approve`, `ApproveWaitingStepIntent.openAppWhenRun = true` foregrounds the app first,
    /// enabling real `LAContext` Face ID / device authentication before dispatching the RPC.
    public func performIntentAction(
        cascadeId: String,
        stepIndex: Int?,
        action: AntigravityActivityAttributes.UserActionKind
    ) async {
        let trimmedCascadeId = cascadeId.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmedCascadeId.isEmpty else { return }

        let store = await resolveStoreForIntentAction()
        let isZh = SharedAppGroupLanguageStore.resolveIsChinese(
            explicitLanguageTag: store?.appearancePreferences.language.rawValue
        )

        if action == .approve {
            // Focus the conversation immediately so if Face ID is cancelled or inspected, the user lands directly on it.
            store?.selectCascade(trimmedCascadeId, prioritizeLatestRefresh: true)
            let authenticated = await authenticateWithBiometricsForApproval(isChinese: isZh)
            guard authenticated else {
                // User cancelled Face ID: safely abort without approving.
                return
            }
        }

        if let store, store.isNetworkingSuspended {
            await store.resetTransportConnectionPoolsForBackgroundAction()
        }

        let rpcSucceeded: Bool
        if let store {
            switch action {
            case .approve:
                rpcSucceeded = await store.resolveWaitingApprovalForConversation(
                    trimmedCascadeId,
                    allow: true,
                    preferredStepIndex: stepIndex
                )
            case .deny:
                rpcSucceeded = await store.resolveWaitingApprovalForConversation(
                    trimmedCascadeId,
                    allow: false,
                    preferredStepIndex: stepIndex
                )
            case .stop:
                rpcSucceeded = await store.cancelCascadeStreamingFromLiveActivity(trimmedCascadeId)
            }
            if rpcSucceeded {
                NotificationCoordinator.shared.clearDeliveredNotifications(forCascadeId: trimmedCascadeId)
                WatchConnectivityBridge.shared.sync(with: store, immediate: true)
                publishWidgetSnapshot(from: store, forceReload: true)
            }
        } else {
            rpcSucceeded = false
        }

        await updateLiveActivityAfterIntentAction(
            cascadeId: trimmedCascadeId,
            action: action,
            rpcSucceeded: rpcSucceeded,
            store: store
        )
    }

    /// Prompts Face ID / Touch ID / device passcode in the foregrounded app before approving a waiting command.
    /// Falls back gracefully only when biometrics/passcode are not enrolled (e.g., fresh iOS Simulator).
    private func authenticateWithBiometricsForApproval(isChinese: Bool) async -> Bool {
        #if canImport(LocalAuthentication) && os(iOS)
        let context = LAContext()
        var canEvalError: NSError?
        guard context.canEvaluatePolicy(.deviceOwnerAuthentication, error: &canEvalError) else {
            // Simulator or device without passcode/biometrics enrolled: allow gracefully.
            return true
        }
        let reason = isChinese
            ? "确认允许 PocketIon 执行待批准命令"
            : "Confirm with Face ID to allow the pending command in PocketIon"
        do {
            return try await context.evaluatePolicy(.deviceOwnerAuthentication, localizedReason: reason)
        } catch {
            return false
        }
        #else
        return true
        #endif
    }

    // MARK: - iOS Home/Lock Screen Widget & Share Extension Snapshot Sync (Board 143 & v2-ios-share)

    private func publishWidgetSnapshot(
        from store: AntigravitySessionStore,
        forceReload: Bool
    ) {
        let now = Date()
        let activeHostName = store.activeHost.hostname.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            ? "PocketIon"
            : store.activeHost.hostname
        let isLocalHostOnline = store.isDeviceNetworkReachable
            && store.activeHost.isOnline
            && store.isHostOnline(forInstanceUuid: store.activeHost.instanceId)
        if isLocalHostOnline {
            hostOfflineSince = nil
        } else if hostOfflineSince == nil {
            hostOfflineSince = now
        }

        let nonArchived = store.summaries.filter {
            !$0.isArchived && !store.isUnsentLocalNewConversation($0.cascadeId)
        }

        func urgencyRank(_ summary: CascadeSummary) -> Int {
            switch summary.status {
            case .waiting, .blocked: return 0
            case .inProgress, .pending: return 1
            case .error: return 2
            case .done, .cancelled, .unspecified: return 3
            }
        }

        let sorted = nonArchived.sorted { lhs, rhs in
            let lr = urgencyRank(lhs)
            let rr = urgencyRank(rhs)
            if lr != rr { return lr < rr }
            return lhs.updatedAt > rhs.updatedAt
        }

        let widgetItems: [PocketIonWidgetConversationItem] = sorted.prefix(3).map { summary in
            let progress = resolveStepProgress(for: summary, in: store)
            let phase: AntigravityActivityAttributes.Phase = {
                switch summary.status {
                case .waiting, .blocked: return .waitingApproval
                case .inProgress, .pending: return .running
                case .error: return .failed
                case .done, .cancelled, .unspecified: return .completed
                }
            }()
            let hostLabel = summary.isCloud
                ? "Cloud"
                : store.resolvedHostName(forInstanceUuid: summary.originInstanceUuid, fallback: summary.originHostName)
            return PocketIonWidgetConversationItem(
                id: summary.cascadeId,
                title: summary.title,
                shortTitle: compactShortTitle(summary.title),
                phase: phase,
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

        let runningCount = nonArchived.filter { ($0.status == .inProgress || $0.status == .pending) && store.isHostOnline(for: $0) }.count
        let waitingCount = nonArchived.filter { ($0.status == .waiting || $0.status == .blocked) && store.isHostOnline(for: $0) }.count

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
        PocketIonWidgetSnapshotStore.save(snapshot)

        #if canImport(WidgetKit) && os(iOS)
        let urgencySignature = "\(isLocalHostOnline)|\(waitingCount)|\(runningCount)|" + widgetItems.map { "\($0.id):\($0.phase.rawValue):\($0.currentStepIndex)/\($0.totalSteps)" }.joined(separator: ",")
        let isUrgentChange = urgencySignature != lastWidgetUrgencySignature && (waitingCount > 0 || !isLocalHostOnline || lastWidgetUrgencySignature == nil)
        let elapsedSinceLastReload = lastWidgetReloadAt.map { now.timeIntervalSince($0) } ?? .greatestFiniteMagnitude

        if forceReload || isUrgentChange || elapsedSinceLastReload >= Self.widgetReloadMinIntervalSeconds {
            lastWidgetUrgencySignature = urgencySignature
            lastWidgetReloadAt = now
            WidgetCenter.shared.reloadTimelines(ofKind: PocketIonAgentsWidget.kind)
        }
        #endif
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
        guard let saved = await store.hydrateSavedSessionFromDisk(deferStepWarmup: true) else {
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

    private func updateLiveActivityAfterIntentAction(
        cascadeId: String,
        action: AntigravityActivityAttributes.UserActionKind,
        rpcSucceeded: Bool,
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
        let currentTargetState = target.content.state

        let isZh = SharedAppGroupLanguageStore.resolveIsChinese(
            explicitLanguageTag: store?.appearancePreferences.language.rawValue
                ?? currentTargetState.preferredLanguageCode
        )

        if !rpcSucceeded {
            var failedState = currentTargetState
            let errorLabel: String = {
                switch action {
                case .approve:
                    return isZh ? "确认失败 · 打开 App 重试" : "Approval failed · Open app to retry"
                case .deny:
                    return isZh ? "拒绝失败 · 打开 App 重试" : "Deny failed · Open app to retry"
                case .stop:
                    return isZh ? "停止失败 · 打开 App 重试" : "Stop failed · Open app to retry"
                }
            }()
            failedState.actionFeedback = errorLabel
            failedState.actionFeedbackIsError = true
            await Self.updateOrEndActivity(
                activityId: targetId,
                contentState: failedState,
                staleDate: Date().addingTimeInterval(Self.activeLiveStaleInterval),
                autoEndAfterSeconds: nil
            )
            return
        }

        let successLabel: String = {
            switch action {
            case .approve:
                return isZh ? "已允许" : "Allowed"
            case .deny:
                return isZh ? "已拒绝" : "Denied"
            case .stop:
                return isZh ? "已停止" : "Stopped"
            }
        }()

        if let store, !store.summaries.isEmpty {
            refreshTrackedActiveTasks(from: store, recordCompletions: action != .stop)
            if let built = buildActivityPayload(
                from: store,
                actionFeedback: nil,
                actionFeedbackIsError: nil,
                isJustAllowed: action == .approve ? true : false
            ) {
                var nextState = built.contentState
                if !built.isWaiting {
                    nextState.actionFeedback = successLabel
                    nextState.actionFeedbackIsError = false
                    if nextState.activeToolAction.isEmpty || nextState.phase != .waitingApproval {
                        nextState.activeToolAction = successLabel
                    }
                }
                let shouldAutoEnd = (action == .stop || action == .deny)
                    && nextState.effectiveRunningCount == 0
                    && nextState.effectiveWaitingCount == 0
                    && built.completedCount == 0
                let endDelay: TimeInterval? = {
                    if shouldAutoEnd { return Self.allowedCollapseDelaySeconds }
                    if nextState.phase == .completed { return Self.doneDismissDelaySeconds }
                    return nil
                }()
                await Self.updateOrEndActivity(
                    activityId: targetId,
                    contentState: nextState,
                    staleDate: Date().addingTimeInterval(Self.activeLiveStaleInterval),
                    autoEndAfterSeconds: endDelay
                )
                activeCascadeId = built.summary.cascadeId

                // Board 156: Clear transient emerald check & collapse back to compact running after 4s.
                if action == .approve && endDelay == nil {
                    scheduleAllowedStateCollapse(activityId: targetId, baseState: nextState)
                }
                return
            }

            let endedState = currentTargetState.applyingUserAction(
                action,
                isChinese: isZh,
                rpcSucceeded: true
            )
            await Self.updateOrEndActivity(
                activityId: targetId,
                contentState: endedState,
                staleDate: Date().addingTimeInterval(Self.allowedCollapseDelaySeconds),
                autoEndAfterSeconds: Self.allowedCollapseDelaySeconds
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
        await Self.updateOrEndActivity(
            activityId: targetId,
            contentState: updatedState,
            staleDate: Date().addingTimeInterval(Self.activeLiveStaleInterval),
            autoEndAfterSeconds: shouldAutoEnd ? Self.allowedCollapseDelaySeconds : nil
        )
        if action == .approve && !shouldAutoEnd {
            scheduleAllowedStateCollapse(activityId: targetId, baseState: updatedState)
        }
        #else
        _ = (cascadeId, action, rpcSucceeded, store)
        #endif
    }

    #if canImport(ActivityKit) && os(iOS)
    private func scheduleAllowedStateCollapse(
        activityId: String,
        baseState: AntigravityActivityAttributes.ContentState
    ) {
        allowedCollapseTask?.cancel()
        allowedCollapseTask = Task { @MainActor [weak self] in
            try? await Task.sleep(for: .seconds(Self.allowedCollapseDelaySeconds))
            guard let self, !Task.isCancelled, !self.isAppInForeground else { return }
            var settled = baseState
            settled.isJustAllowed = false
            settled.actionFeedback = nil
            let finalSettled = settled
            self.enqueueActivityOperation {
                await Self.updateActivity(
                    activityId: activityId,
                    contentState: finalSettled,
                    staleDate: Date().addingTimeInterval(Self.activeLiveStaleInterval),
                    alertTitle: nil,
                    alertBody: nil
                )
            }
        }
    }
    #endif

    /// Publishes a deterministic real `ActivityKit` Live Activity for simulator Dynamic Island capture (Board `141`).
    public func startShowcaseDemoActivity() {
        #if canImport(ActivityKit) && os(iOS)
        guard ActivityAuthorizationInfo().areActivitiesEnabled else { return }
        let existingIds = Activity<AntigravityActivityAttributes>.activities.map(\.id)
        if !existingIds.isEmpty {
            enqueueActivityOperation {
                await Self.endActivities(ids: existingIds)
            }
        }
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
            activeToolAction: "go test ./internal/...",
            pendingApprovalCommand: nil,
            elapsedSeconds: 161,
            additions: 128,
            deletions: 14,
            runningTaskCount: 2,
            waitingTaskCount: 0,
            completedTaskCount: 0,
            startedAt: Date().addingTimeInterval(-161),
            focusTitle: "Add rate limiter",
            focusCascadeId: "cas-rate-limiter",
            topAgents: [
                AntigravityActivityAttributes.AgentSummaryItem(
                    id: "cas-rate-limiter",
                    title: "Add rate limiter",
                    subtitle: "4 of 7 done · running",
                    phase: .running,
                    trailingLabel: "2:41"
                ),
                AntigravityActivityAttributes.AgentSummaryItem(
                    id: "cas-dark-settings",
                    title: "Dark mode for settings",
                    subtitle: "Cloud · 2 of 5 done",
                    phase: .running,
                    trailingLabel: "12:04"
                )
            ],
            showCommandInDynamicIsland: false,
            hasPendingCommandApproval: false
        )
        do {
            _ = try Activity.request(
                attributes: attributes,
                content: ActivityContent(
                    state: contentState,
                    staleDate: Date().addingTimeInterval(300)
                ),
                pushType: nil
            )
            activeCascadeId = "cas-rate-limiter"
        } catch {
            // Simulator environment without Live Activity support falls back cleanly.
        }
        #endif
    }

    private func eligibleSummaries(in store: AntigravitySessionStore) -> [CascadeSummary] {
        store.summaries.filter {
            !$0.isArchived
                && !store.isUnsentLocalNewConversation($0.cascadeId)
                && store.isHostOnline(for: $0)
        }
    }

    private func markActiveActivitiesStaleNow() {
        #if canImport(ActivityKit) && os(iOS)
        let targets: [StaleActivityTarget] = Activity<AntigravityActivityAttributes>.activities.compactMap { activity in
            guard activity.activityState == .active,
                  activity.content.state.phase != .completed,
                  activity.content.state.phase != .failed else {
                return nil
            }
            return StaleActivityTarget(id: activity.id, state: activity.content.state)
        }
        guard !targets.isEmpty else { return }
        let now = Date()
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

    private func refreshTrackedActiveTasks(from store: AntigravitySessionStore, recordCompletions: Bool) {
        let eligible = eligibleSummaries(in: store)
        let activeNow = eligible.filter {
            $0.status == .waiting || $0.status == .blocked || $0.status == .inProgress || $0.status == .pending
        }
        let activeNowIds = Set(activeNow.map(\.cascadeId))
        let now = Date()

        for id in activeNowIds {
            trackedActiveCascadeIds.insert(id)
            completedWhileAwayIds.remove(id)
            failedWhileAwayIds.remove(id)
            if runStartTimes[id] == nil {
                runStartTimes[id] = now
            }
        }

        let summaryById = Dictionary(eligible.map { ($0.cascadeId, $0) }, uniquingKeysWith: { first, _ in first })
        let finishedIds = trackedActiveCascadeIds.subtracting(activeNowIds)
        for finishedId in finishedIds {
            trackedActiveCascadeIds.remove(finishedId)
            runStartTimes.removeValue(forKey: finishedId)
            if recordCompletions,
               let finishedSummary = summaryById[finishedId],
               finishedSummary.status != .cancelled {
                if finishedSummary.status == .error {
                    failedWhileAwayIds.insert(finishedId)
                } else {
                    completedWhileAwayIds.insert(finishedId)
                }
            }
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
