import Foundation
import Testing
@testable import AntigravityData

/// Rules that save battery on the Watch without leaving old information on screen.
@Suite struct WatchBatteryPolicyTests {
    private let now = Date(timeIntervalSince1970: 1_770_000_000)
    private let base = WatchVerificationFixtures.makeSnapshot(for: .sessions)

    private func changed(_ change: (inout WatchCompanionSnapshot) -> Void) -> WatchCompanionSnapshot {
        var copy = base
        change(&copy)
        return copy
    }

    /// One running task and nothing else, so each test changes exactly one thing.
    private func running(step: Int = 1, status: WatchSessionStatus = .running, at date: Date) -> WatchCompanionSnapshot {
        changed {
            $0.activeApproval = nil
            $0.sessions = [$0.sessions[0]]
            $0.sessions[0].pendingApproval = nil
            $0.sessions[0].status = status
            $0.sessions[0].currentStepIndex = step
            $0.generatedAt = date
        }
    }

    private func decide(
        _ snapshot: WatchCompanionSnapshot,
        after last: WatchCompanionSnapshot,
        sentAgo: TimeInterval
    ) -> WatchSyncDeliveryPolicy.DeliveryDecision {
        WatchSyncDeliveryPolicy.decide(
            snapshot: snapshot,
            lastLiveSnapshot: nil,
            lastContextSnapshot: last,
            lastContextDispatchedAt: now.addingTimeInterval(-sentAgo),
            now: now,
            isReachable: false,
            isWatchAppInstalled: true,
            suppressLiveMessage: false,
            immediate: false,
            force: false
        )
    }

    // MARK: - iPhone to a closed Watch app

    @Test("Checks for a closed Watch app are spaced out, however long ago something was sent")
    func spacesOutChecks() {
        func delay(_ isReachable: Bool, checkedAgo: TimeInterval) -> TimeInterval {
            WatchSyncDeliveryPolicy.checkDelay(
                isReachable: isReachable,
                lastCheckedAt: now.addingTimeInterval(-checkedAgo),
                now: now
            )
        }
        #expect(delay(false, checkedAgo: 0.5) == 1.5)
        #expect(delay(false, checkedAgo: 2) <= 0)
        #expect(delay(true, checkedAgo: 0.25) == 0.75)
        #expect(delay(true, checkedAgo: 1) <= 0)
        #expect(delay(false, checkedAgo: -3600) <= 0, "A clock that was set back must not block checks")
    }

    @Test("A held-back step is sent once the wait is over")
    func retriesHeldBackStep() {
        let first = running(step: 1, at: now)
        let next = running(step: 2, at: now)

        let held = decide(next, after: first, sentAgo: 10)
        #expect(!held.shouldUpdateApplicationContext)
        #expect(held.contextRetryDelay == 20)

        let due = decide(next, after: first, sentAgo: 30)
        #expect(due.shouldUpdateApplicationContext)
        #expect(due.contextRetryDelay == nil)
    }

    @Test("A finished task is sent at once, and an unchanged one never")
    func sendsOnlyWhatMatters() {
        let first = running(at: now)
        #expect(decide(running(status: .done, at: now), after: first, sentAgo: 1).shouldUpdateApplicationContext)

        let same = decide(first, after: first, sentAgo: 3600)
        #expect(!same.shouldUpdateApplicationContext)
        #expect(same.contextRetryDelay == nil)
    }

    @Test("A task that stops running is sent at once, whatever state it ends in", arguments: [
        WatchSessionStatus.done, .error, .idle, .waitingApproval
    ])
    func sendsStoppedTaskAtOnce(status: WatchSessionStatus) {
        let stopped = running(status: status, at: now)
        #expect(decide(stopped, after: running(at: now), sentAgo: 1).shouldUpdateApplicationContext)
    }

    @Test("A dot that goes on or out is sent at once", arguments: [WatchSessionStatus.done, .error])
    func sendsReadAtOnce(status: WatchSessionStatus) {
        var read = running(status: status, at: now)
        read.sessions[0].hasUnread = false
        var unread = read
        unread.sessions[0].hasUnread = true
        #expect(decide(read, after: unread, sentAgo: 1).shouldUpdateApplicationContext)
        #expect(decide(unread, after: read, sentAgo: 1).shouldUpdateApplicationContext)
    }

    @Test("A long step is confirmed before the watch face calls it out of date")
    func confirmsLongStepToClosedApp() {
        let first = running(at: now)
        let half = WatchComplicationReloadPlan.staleAfter / 2
        let early = running(at: now.addingTimeInterval(half - 1))
        let due = running(at: now.addingTimeInterval(half))
        #expect(!decide(early, after: first, sentAgo: half - 1).shouldUpdateApplicationContext)
        #expect(decide(due, after: first, sentAgo: half).shouldUpdateApplicationContext)

        let finished = running(status: .done, at: now)
        let finishedLater = running(status: .done, at: now.addingTimeInterval(3600))
        #expect(!decide(finishedLater, after: finished, sentAgo: 3600).shouldUpdateApplicationContext)
    }

    @Test("A sent message and a pending approval do not look new just because time passes")
    func ignoresTheClock() {
        func waiting(age: String, reportedAt: Date, delivery: WatchQueuedDeliveryState = .queued) -> WatchCompanionSnapshot {
            changed {
                $0.activeApproval?.relativeTimeLabel = age
                for idx in $0.sessions.indices { $0.sessions[idx].pendingApproval?.relativeTimeLabel = age }
                $0.queuedMessageStatuses = [
                    WatchQueuedMessageStatus(commandId: "sent-from-watch", state: delivery, updatedAt: reportedAt)
                ]
            }
        }
        let first = waiting(age: "1m", reportedAt: now)
        let later = waiting(age: "2m", reportedAt: now.addingTimeInterval(60))
        #expect(first.activeApproval != nil)
        #expect(first.contentEquals(later))
        #expect(!later.hasUrgentBackgroundTransition(from: first))
        #expect(!decide(later, after: first, sentAgo: 3600).shouldUpdateApplicationContext)

        let delivered = waiting(age: "2m", reportedAt: now, delivery: .delivered)
        #expect(!first.contentEquals(delivered))
        #expect(decide(delivered, after: first, sentAgo: 1).shouldUpdateApplicationContext)
    }

    @Test("A session listed twice does not crash the comparison")
    func toleratesDuplicateSessions() {
        let doubled = changed { $0.sessions += $0.sessions }
        #expect(!doubled.sessions.isEmpty)
        #expect(!doubled.hasUrgentBackgroundTransition(from: doubled))
    }

    // MARK: - Watch face

    @Test("The watch face shows a finished task at once, even right after a redraw")
    func redrawsWhenFinished() {
        let first = running(at: now)
        let plan = WatchComplicationReloadPlan().showing(first, at: now)
        let soon = now.addingTimeInterval(3)
        #expect(plan.step(for: running(status: .done, at: soon), now: soon) == .now)
        #expect(plan.step(for: running(status: .error, at: soon), now: soon) == .now)
    }

    @Test("The green dot goes out on the watch face as soon as the conversation is read")
    func redrawsWhenRead() {
        func finished(isUnread: Bool) -> WatchCompanionSnapshot {
            changed {
                for idx in $0.sessions.indices where $0.sessions[idx].status == .done { $0.sessions[idx].hasUnread = isUnread }
            }
        }
        let plan = WatchComplicationReloadPlan().showing(finished(isUnread: true), at: now)
        let soon = now.addingTimeInterval(3)
        #expect(plan.step(for: finished(isUnread: false), now: soon) == .now)
        #expect(plan.step(for: finished(isUnread: true), now: soon) == .none)
    }

    @Test("Progress waits for its turn instead of being dropped")
    func delaysProgress() {
        let plan = WatchComplicationReloadPlan().showing(running(step: 1, at: now), at: now)
        let soon = now.addingTimeInterval(20)
        #expect(plan.step(for: running(step: 2, at: soon), now: soon) == .later(40))
        let later = now.addingTimeInterval(60)
        #expect(plan.step(for: running(step: 2, at: later), now: later) == .now)
        let clockSetBack = now.addingTimeInterval(-3600)
        #expect(plan.step(for: running(step: 2, at: now), now: clockSetBack) == .now)
    }

    @Test("A long step that iPhone keeps confirming does not turn out of date")
    func confirmsLongStep() {
        let plan = WatchComplicationReloadPlan().showing(running(at: now), at: now)
        let early = now.addingTimeInterval(60)
        #expect(plan.step(for: running(at: early), now: early) == .none)
        let halfway = now.addingTimeInterval(WatchComplicationReloadPlan.staleAfter / 2)
        #expect(plan.step(for: running(at: halfway), now: halfway) == .now)

        let idle = WatchComplicationReloadPlan().showing(running(status: .done, at: now), at: now)
        #expect(idle.step(for: running(status: .done, at: halfway), now: halfway) == .none)
    }

    @Test("The first snapshot is always shown, and new chat text never redraws the face")
    func ignoresChatText() {
        #expect(WatchComplicationReloadPlan().step(for: base, now: now) == .now)
        let plan = WatchComplicationReloadPlan().showing(base, at: now)
        let chat = changed {
            $0.sessions[0].recentMessages.append(WatchChatBubbleItem(id: "new", isUser: false, text: "More text"))
        }
        #expect(plan.step(for: chat, now: now.addingTimeInterval(120)) == .none)
    }

    // MARK: - Watch asking iPhone

    @Test("An open conversation that is running keeps asking, even while iPhone sends previews")
    func keepsOpenChatMoving() {
        let chat = WatchForegroundPolling(openChatStatus: .running, hasActiveWork: true)
        #expect(chat == .runningChat)
        #expect(chat.interval <= 5)
        #expect(chat.isDue(lastRequestAt: now.addingTimeInterval(-4), lastSnapshotAt: now, now: now))
        #expect(!chat.isDue(lastRequestAt: now.addingTimeInterval(-2), lastSnapshotAt: .distantPast, now: now))
    }

    @Test("The list only asks when iPhone has gone quiet", arguments: [
        (hasActiveWork: true, interval: 8.0),
        (hasActiveWork: false, interval: 30.0)
    ])
    func listWaitsForSilence(hasActiveWork: Bool, interval: TimeInterval) {
        let list = WatchForegroundPolling(openChatStatus: nil, hasActiveWork: hasActiveWork)
        #expect(!list.isDue(lastRequestAt: .distantPast, lastSnapshotAt: now.addingTimeInterval(1 - interval), now: now))
        #expect(list.isDue(lastRequestAt: .distantPast, lastSnapshotAt: now.addingTimeInterval(-interval), now: now))
        #expect(list.isDue(lastRequestAt: now.addingTimeInterval(3600), lastSnapshotAt: .distantPast, now: now))
    }

    @Test("A finished conversation is asked about less often than a running one")
    func slowsDownForFinishedChat() {
        #expect(WatchForegroundPolling(openChatStatus: .done, hasActiveWork: false) == .active)
        #expect(WatchForegroundPolling(openChatStatus: .done, hasActiveWork: true) == .active)
    }

    @Test("Before the first sync arrives, Home polls at the fast cadence instead of waiting 30s")
    func awaitsFirstSyncFast() {
        let unsynced = WatchForegroundPolling(
            openChatStatus: nil,
            hasActiveWork: false,
            hasSyncedFromPhone: false
        )
        #expect(unsynced == .runningChat)
        #expect(unsynced.interval == WatchForegroundPolling.tick)
        #expect(unsynced.isDue(lastRequestAt: now.addingTimeInterval(-WatchForegroundPolling.tick), lastSnapshotAt: .distantPast, now: now))

        let syncedIdle = WatchForegroundPolling(
            openChatStatus: nil,
            hasActiveWork: false,
            hasSyncedFromPhone: true
        )
        #expect(syncedIdle == .idle)
        #expect(syncedIdle.interval == 30)

        let inFlightVoice = WatchForegroundPolling(
            openChatStatus: nil,
            hasActiveWork: false,
            hasSyncedFromPhone: true,
            hasInFlightLocalMessages: true
        )
        #expect(inFlightVoice == .active)
        #expect(inFlightVoice.interval == 8)
    }

    @Test("Watch refresh and live-command reply timeouts stay bounded so spinners cannot hang forever")
    func watchReplyWatchdogTimeoutsStayBounded() {
        #expect(WatchSyncDeliveryPolicy.refreshRequestTimeoutInterval >= 8)
        #expect(WatchSyncDeliveryPolicy.refreshRequestTimeoutInterval < WatchForegroundPolling.idle.interval)
        #expect(WatchSyncDeliveryPolicy.liveReplyTimeout(for: .fetchSessionDetail) == WatchSyncDeliveryPolicy.liveCommandReplyTimeoutInterval)
        #expect(WatchSyncDeliveryPolicy.liveReplyTimeout(for: .selectDevice) == WatchSyncDeliveryPolicy.liveCommandReplyTimeoutInterval)
        #expect(WatchSyncDeliveryPolicy.liveReplyTimeout(for: .approveCommand) == WatchSyncDeliveryPolicy.liveApprovalReplyTimeoutInterval)
        #expect(WatchSyncDeliveryPolicy.liveReplyTimeout(for: .answerQuestion) == WatchSyncDeliveryPolicy.liveApprovalReplyTimeoutInterval)
        #expect(WatchSyncDeliveryPolicy.liveApprovalReplyTimeoutInterval >= WatchSyncDeliveryPolicy.liveCommandReplyTimeoutInterval)
    }

    // MARK: - Leading-edge swipe-back

    @Test("Leading-edge horizontal right swipe pops back, while scrolls, taps, and mid-screen drags do not")
    func edgeSwipeBackPolicy() {
        #expect(WatchEdgeSwipeBackPolicy.shouldPop(startX: 8, dx: 48, dy: 6, predictedDx: 64))
        #expect(WatchEdgeSwipeBackPolicy.shouldPop(startX: 40, dx: 36, dy: -20, predictedDx: 44))
        #expect(!WatchEdgeSwipeBackPolicy.shouldPop(startX: 56, dx: 80, dy: 0, predictedDx: 100), "Must start near leading edge")
        #expect(!WatchEdgeSwipeBackPolicy.shouldPop(startX: 10, dx: 40, dy: 45, predictedDx: 55), "Vertical scroll must not pop")
        #expect(!WatchEdgeSwipeBackPolicy.shouldPop(startX: 10, dx: 20, dy: 0, predictedDx: 28), "Short jitter must not pop")
        #expect(!WatchEdgeSwipeBackPolicy.shouldPop(startX: 10, dx: -50, dy: 0, predictedDx: -60), "Leftward drag must not pop")
    }

    @Test("Recent live Watch<->iPhone contact holds reachability across stale isReachable == false ticks and idle polling")
    func liveContactGracePreventsStaleUnreachableFlip() {
        let grace = WatchSyncDeliveryPolicy.liveContactReachabilityGraceInterval
        let renewal = WatchSyncDeliveryPolicy.liveContactRenewalProbeInterval
        #expect(grace > WatchForegroundPolling.idle.interval, "Grace window must outlast idle polling so Home never flips to No iPhone before renewing")
        #expect(renewal < WatchForegroundPolling.idle.interval && renewal < grace, "Renewal probe must run before grace expires")

        #expect(WatchSyncDeliveryPolicy.resolveEffectivePhoneReachable(
            sessionReachable: true,
            isCompanionAppInstalled: true,
            needsUnlockAfterReboot: false,
            lastLiveContactAt: nil,
            now: now
        ))
        #expect(WatchSyncDeliveryPolicy.resolveEffectivePhoneReachable(
            sessionReachable: false,
            isCompanionAppInstalled: true,
            needsUnlockAfterReboot: false,
            lastLiveContactAt: now.addingTimeInterval(-30),
            now: now
        ))
        #expect(!WatchSyncDeliveryPolicy.resolveEffectivePhoneReachable(
            sessionReachable: false,
            isCompanionAppInstalled: true,
            needsUnlockAfterReboot: false,
            lastLiveContactAt: now.addingTimeInterval(-grace),
            now: now
        ))
        #expect(!WatchSyncDeliveryPolicy.resolveEffectivePhoneReachable(
            sessionReachable: false,
            isCompanionAppInstalled: true,
            needsUnlockAfterReboot: false,
            lastLiveContactAt: now.addingTimeInterval(5),
            now: now
        ), "Future timestamp must not grant an infinite grace window")
        #expect(WatchSyncDeliveryPolicy.resolveEffectivePhoneReachable(
            sessionReachable: false,
            isCompanionAppInstalled: false,
            needsUnlockAfterReboot: false,
            lastLiveContactAt: now.addingTimeInterval(-2),
            now: now
        ), "A recent live sendMessage reply proves the companion app is installed even if isCompanionAppInstalled lags false")
        #expect(!WatchSyncDeliveryPolicy.resolveEffectivePhoneReachable(
            sessionReachable: false,
            isCompanionAppInstalled: false,
            needsUnlockAfterReboot: false,
            lastLiveContactAt: nil,
            isVerificationProbePending: true,
            hasConfirmedUnreachable: false,
            now: now
        ))
        #expect(WatchSyncDeliveryPolicy.resolveEffectivePhoneReachable(
            sessionReachable: false,
            isCompanionAppInstalled: true,
            needsUnlockAfterReboot: false,
            lastLiveContactAt: nil,
            isVerificationProbePending: true,
            hasConfirmedUnreachable: false,
            now: now
        ), "Initial activation / locked-iPhone wake probe must not flash No iPhone before sendMessage fails")
        #expect(!WatchSyncDeliveryPolicy.resolveEffectivePhoneReachable(
            sessionReachable: false,
            isCompanionAppInstalled: true,
            needsUnlockAfterReboot: false,
            lastLiveContactAt: nil,
            isVerificationProbePending: true,
            hasConfirmedUnreachable: true,
            now: now
        ), "Confirmed unreachable state must stay No iPhone until a probe actually succeeds")
        #expect(!WatchSyncDeliveryPolicy.resolveEffectivePhoneReachable(
            sessionReachable: false,
            isCompanionAppInstalled: true,
            needsUnlockAfterReboot: true,
            lastLiveContactAt: now.addingTimeInterval(-2),
            isVerificationProbePending: true,
            hasConfirmedUnreachable: false,
            now: now
        ))
    }

    @Test("Foreground renewal probe refreshes lagging isReachable == false sessions before grace expires")
    func renewsLiveContactBeforeGraceExpires() {
        let renewal = WatchSyncDeliveryPolicy.liveContactRenewalProbeInterval
        #expect(!WatchSyncDeliveryPolicy.shouldRenewLiveContactProbe(
            sessionReachable: true,
            needsUnlockAfterReboot: false,
            lastLiveContactAt: now.addingTimeInterval(-renewal),
            lastProbeAt: .distantPast,
            now: now
        ))
        #expect(!WatchSyncDeliveryPolicy.shouldRenewLiveContactProbe(
            sessionReachable: false,
            needsUnlockAfterReboot: false,
            lastLiveContactAt: now.addingTimeInterval(-(renewal - 1)),
            lastProbeAt: .distantPast,
            now: now
        ))
        #expect(WatchSyncDeliveryPolicy.shouldRenewLiveContactProbe(
            sessionReachable: false,
            needsUnlockAfterReboot: false,
            lastLiveContactAt: now.addingTimeInterval(-renewal),
            lastProbeAt: .distantPast,
            now: now
        ))
        #expect(!WatchSyncDeliveryPolicy.shouldRenewLiveContactProbe(
            sessionReachable: false,
            needsUnlockAfterReboot: false,
            lastLiveContactAt: now.addingTimeInterval(-renewal),
            lastProbeAt: now.addingTimeInterval(-5),
            now: now
        ), "Renewal probe must still respect probe cooldown")
        #expect(!WatchSyncDeliveryPolicy.shouldRenewLiveContactProbe(
            sessionReachable: false,
            needsUnlockAfterReboot: true,
            lastLiveContactAt: now.addingTimeInterval(-renewal),
            lastProbeAt: .distantPast,
            now: now
        ))
    }

    @Test("Unreachable wake probes are rate-limited, support high-signal cooldown bypass, and handle lagging companion flags")
    func unreachableProbeCooldownAndGating() {
        let cooldown = WatchSyncDeliveryPolicy.unreachableProbeCooldownInterval
        #expect(WatchSyncDeliveryPolicy.shouldProbeWhenUnreachable(
            isCompanionAppInstalled: true,
            needsUnlockAfterReboot: false,
            lastProbeAt: .distantPast,
            now: now
        ))
        #expect(!WatchSyncDeliveryPolicy.shouldProbeWhenUnreachable(
            isCompanionAppInstalled: true,
            needsUnlockAfterReboot: false,
            lastProbeAt: now.addingTimeInterval(-(cooldown - 1)),
            now: now
        ))
        #expect(WatchSyncDeliveryPolicy.shouldProbeWhenUnreachable(
            isCompanionAppInstalled: true,
            needsUnlockAfterReboot: false,
            lastProbeAt: now.addingTimeInterval(-(cooldown - 1)),
            ignoreCooldown: true,
            now: now
        ))
        #expect(WatchSyncDeliveryPolicy.shouldProbeWhenUnreachable(
            isCompanionAppInstalled: true,
            needsUnlockAfterReboot: false,
            lastProbeAt: now.addingTimeInterval(-cooldown),
            now: now
        ))
        #expect(!WatchSyncDeliveryPolicy.shouldProbeWhenUnreachable(
            isCompanionAppInstalled: false,
            needsUnlockAfterReboot: false,
            lastProbeAt: .distantPast,
            now: now
        ))
        #expect(WatchSyncDeliveryPolicy.shouldProbeWhenUnreachable(
            isCompanionAppInstalled: false,
            needsUnlockAfterReboot: false,
            lastProbeAt: .distantPast,
            hasSyncedFromPhone: true,
            hasConfirmedCompanionMissing: false,
            now: now
        ), "Previously synced Watch may attempt one recovery probe when isCompanionAppInstalled lags false")
        #expect(!WatchSyncDeliveryPolicy.shouldProbeWhenUnreachable(
            isCompanionAppInstalled: false,
            needsUnlockAfterReboot: false,
            lastProbeAt: .distantPast,
            hasSyncedFromPhone: true,
            hasConfirmedCompanionMissing: true,
            now: now
        ), "Stop automatic probes once companion missing is confirmed")
        #expect(!WatchSyncDeliveryPolicy.shouldProbeWhenUnreachable(
            isCompanionAppInstalled: true,
            needsUnlockAfterReboot: true,
            lastProbeAt: .distantPast,
            now: now
        ))
    }

    @Test("Approval notification allows live wake attempt while activating or while locked iPhone lags isReachable")
    func approvalNotificationReachability() {
        #expect(WatchSyncDeliveryPolicy.resolveNotificationPhoneReachable(
            isActivated: false,
            sessionReachable: false,
            isCompanionAppInstalled: false,
            needsUnlockAfterReboot: false
        ), "Do not pre-block a freshly delivered notification before WCSession.activate finishes")
        #expect(WatchSyncDeliveryPolicy.resolveNotificationPhoneReachable(
            isActivated: true,
            sessionReachable: false,
            isCompanionAppInstalled: true,
            needsUnlockAfterReboot: false
        ), "Allow sendMessage wake attempt when iPhone is locked in pocket and isReachable lags false")
        #expect(!WatchSyncDeliveryPolicy.resolveNotificationPhoneReachable(
            isActivated: true,
            sessionReachable: false,
            isCompanionAppInstalled: true,
            needsUnlockAfterReboot: true
        ))
        #expect(!WatchSyncDeliveryPolicy.resolveNotificationPhoneReachable(
            isActivated: true,
            sessionReachable: false,
            isCompanionAppInstalled: true,
            needsUnlockAfterReboot: false,
            hasConfirmedDeliveryFailure: true
        ))
        #expect(!WatchSyncDeliveryPolicy.resolveNotificationPhoneReachable(
            isActivated: true,
            sessionReachable: false,
            isCompanionAppInstalled: false,
            needsUnlockAfterReboot: false
        ))
    }

    @Test("Sync now always attempts live sendMessage even when isReachable lags false")
    func syncNowAttemptsLiveEvenWhenReachableLags() {
        let installedUnreachable = WatchSyncDeliveryPolicy.decideWatchRefresh(
            isReachable: false,
            isCompanionAppInstalled: true,
            hasSyncedFromPhone: false,
            userInitiated: true
        )
        #expect(installedUnreachable.shouldAttemptLiveMessage)
        #expect(installedUnreachable.shouldQueueUserInfoFallbackOnFailure)

        let uninstalledUnreachable = WatchSyncDeliveryPolicy.decideWatchRefresh(
            isReachable: false,
            isCompanionAppInstalled: false,
            hasSyncedFromPhone: false,
            userInitiated: true
        )
        #expect(uninstalledUnreachable.shouldAttemptLiveMessage)
        #expect(!uninstalledUnreachable.shouldQueueUserInfoFallbackOnFailure)
    }

    @Test("Automatic refresh wakes iPhone before first sync or when probing, otherwise respects reachability")
    func automaticRefreshWakesOnceBeforeFirstSyncThenRespectsReachability() {
        let firstSyncInstalled = WatchSyncDeliveryPolicy.decideWatchRefresh(
            isReachable: false,
            isCompanionAppInstalled: true,
            hasSyncedFromPhone: false,
            userInitiated: false
        )
        #expect(firstSyncInstalled.shouldAttemptLiveMessage)
        #expect(firstSyncInstalled.shouldQueueUserInfoFallbackOnFailure)

        let firstSyncUninstalled = WatchSyncDeliveryPolicy.decideWatchRefresh(
            isReachable: false,
            isCompanionAppInstalled: false,
            hasSyncedFromPhone: false,
            userInitiated: false
        )
        #expect(!firstSyncUninstalled.shouldAttemptLiveMessage)
        #expect(!firstSyncUninstalled.shouldQueueUserInfoFallbackOnFailure)

        let syncedUnreachable = WatchSyncDeliveryPolicy.decideWatchRefresh(
            isReachable: false,
            isCompanionAppInstalled: true,
            hasSyncedFromPhone: true,
            userInitiated: false
        )
        #expect(!syncedUnreachable.shouldAttemptLiveMessage)
        #expect(!syncedUnreachable.shouldQueueUserInfoFallbackOnFailure)

        let syncedUnreachableProbe = WatchSyncDeliveryPolicy.decideWatchRefresh(
            isReachable: false,
            isCompanionAppInstalled: true,
            hasSyncedFromPhone: true,
            userInitiated: false,
            allowUnreachableProbe: true
        )
        #expect(syncedUnreachableProbe.shouldAttemptLiveMessage)
        #expect(syncedUnreachableProbe.shouldQueueUserInfoFallbackOnFailure)

        let syncedUninstalledProbe = WatchSyncDeliveryPolicy.decideWatchRefresh(
            isReachable: false,
            isCompanionAppInstalled: false,
            hasSyncedFromPhone: true,
            userInitiated: false,
            allowUnreachableProbe: true
        )
        #expect(syncedUninstalledProbe.shouldAttemptLiveMessage)
        #expect(!syncedUninstalledProbe.shouldQueueUserInfoFallbackOnFailure)

        let syncedConfirmedMissingProbe = WatchSyncDeliveryPolicy.decideWatchRefresh(
            isReachable: false,
            isCompanionAppInstalled: false,
            hasSyncedFromPhone: true,
            userInitiated: false,
            allowUnreachableProbe: true,
            hasConfirmedCompanionMissing: true
        )
        #expect(!syncedConfirmedMissingProbe.shouldAttemptLiveMessage)
        #expect(!syncedConfirmedMissingProbe.shouldQueueUserInfoFallbackOnFailure)

        let syncedReachable = WatchSyncDeliveryPolicy.decideWatchRefresh(
            isReachable: true,
            isCompanionAppInstalled: true,
            hasSyncedFromPhone: true,
            userInitiated: false
        )
        #expect(syncedReachable.shouldAttemptLiveMessage)
        #expect(syncedReachable.shouldQueueUserInfoFallbackOnFailure)
    }

    // MARK: - Voice recording

    @Test("Muted time counts neither as silence nor towards the longest recording")
    func excludesMutedTime() {
        var timing = WatchCaptureTiming(startedAt: 100)
        timing.heardSpeech(at: 101)
        timing.pause(at: 102)
        #expect(!timing.shouldFinish(at: 500, maxSilence: 1.85, maxDuration: 10))

        timing.resume(at: 500)
        #expect(!timing.shouldFinish(at: 500, maxSilence: 1.85, maxDuration: 10))
        #expect(timing.shouldFinish(at: 500.9, maxSilence: 1.85, maxDuration: 10), "Goes on from the 1s before muting")
    }

    @Test("A recording ends after silence, or at its longest without any speech")
    func endsRecording() {
        var timing = WatchCaptureTiming(startedAt: 100)
        #expect(!timing.shouldFinish(at: 109, maxSilence: 1.85, maxDuration: 10))
        #expect(timing.shouldFinish(at: 110, maxSilence: 1.85, maxDuration: 10))
        timing.heardSpeech(at: 103)
        #expect(!timing.shouldFinish(at: 104, maxSilence: 1.85, maxDuration: 10))
        #expect(timing.shouldFinish(at: 105, maxSilence: 1.85, maxDuration: 10))
    }

    // MARK: - Low-power / thermal adaptive polling & Watch telemetry

    @Test("Low Power Mode and thermal throttling stretch Watch polling intervals while staying below reachability grace")
    func lowPowerAndThermalPollingIntervals() {
        #expect(WatchForegroundPolling.runningChat.effectiveInterval() == 4)
        #expect(WatchForegroundPolling.active.effectiveInterval() == 8)
        #expect(WatchForegroundPolling.idle.effectiveInterval() == 30)

        #expect(WatchForegroundPolling.runningChat.effectiveInterval(isLowPowerMode: true) == 8)
        #expect(WatchForegroundPolling.active.effectiveInterval(isLowPowerMode: true) == 16)
        #expect(WatchForegroundPolling.idle.effectiveInterval(isLowPowerMode: true) == 38)
        #expect(
            WatchForegroundPolling.idle.effectiveInterval(isLowPowerMode: true)
                < WatchSyncDeliveryPolicy.liveContactReachabilityGraceInterval,
            "Low-power idle polling must stay strictly below live-contact reachability grace"
        )

        #expect(WatchForegroundPolling.runningChat.effectiveInterval(isThermalThrottled: true) == 8)
        #expect(!WatchForegroundPolling.runningChat.isDue(
            lastRequestAt: now.addingTimeInterval(-5),
            lastSnapshotAt: .distantPast,
            now: now,
            isLowPowerMode: true
        ))
        #expect(WatchForegroundPolling.runningChat.isDue(
            lastRequestAt: now.addingTimeInterval(-8),
            lastSnapshotAt: .distantPast,
            now: now,
            isLowPowerMode: true
        ))
    }

    @Test("WatchContextDecodeDeduplicator skips redundant JSON decodes when raw applicationContext bytes are unchanged")
    func deduplicatesUnchangedApplicationContextBytes() throws {
        let deduplicator = WatchContextDecodeDeduplicator()
        let firstPayload = try #require(WatchConnectivityCodec.encodeSnapshotPayload(base))

        if case .decoded(let decoded, let bytes, _) = deduplicator.decodeIfChanged(firstPayload) {
            #expect(decoded.contentEquals(base))
            #expect(bytes > 0)
        } else {
            Issue.record("Expected initial applicationContext payload to decode")
        }

        if case .unchanged = deduplicator.decodeIfChanged(firstPayload) {
            // Expected fast-path skip
        } else {
            Issue.record("Expected identical raw applicationContext bytes to skip JSON decoding")
        }

        let updated = changed { $0.generatedAt = now.addingTimeInterval(60) }
        let updatedPayload = try #require(WatchConnectivityCodec.encodeSnapshotPayload(updated))
        if case .decoded(let decoded, _, _) = deduplicator.decodeIfChanged(updatedPayload) {
            #expect(decoded.generatedAt == updated.generatedAt)
        } else {
            Issue.record("Expected modified applicationContext payload to decode")
        }

        deduplicator.reset()
        if case .decoded = deduplicator.decodeIfChanged(updatedPayload) {
            // Expected decode after explicit reset
        } else {
            Issue.record("Expected decode after reset")
        }
    }

    @Test("WatchTelemetryRecorder computes unplugged battery drain, throttles piggyback snapshots, and tracks RTTs")
    func watchTelemetryRecorderMetricsAndBatteryDrain() throws {
        let recorder = WatchTelemetryRecorder(startedAt: now)
        recorder.recordPowerSample(
            WatchPowerSample(batteryLevelPercent: 90, batteryState: "unplugged", isLowPowerMode: false, thermalState: "nominal"),
            now: now
        )
        // Too short (< 5 min): drain rate remains nil.
        recorder.recordPowerSample(
            WatchPowerSample(batteryLevelPercent: 89, batteryState: "unplugged", isLowPowerMode: false, thermalState: "nominal"),
            now: now.addingTimeInterval(120)
        )
        #expect(recorder.snapshot(now: now.addingTimeInterval(120)).batteryDrainPercentPerHour == nil)

        // 15 minutes later, 1% drop => 4.0%/h.
        let t15m = now.addingTimeInterval(900)
        recorder.recordPowerSample(
            WatchPowerSample(batteryLevelPercent: 89, batteryState: "unplugged", isLowPowerMode: true, thermalState: "fair"),
            now: t15m
        )
        recorder.recordRefreshDispatched(isUnreachableProbe: true)
        recorder.recordRefreshCompleted(rttMs: 120)
        recorder.recordRefreshDispatched(isUnreachableProbe: false)
        recorder.recordRefreshCompleted(rttMs: 240)
        recorder.recordCommandSent()
        recorder.recordCommandCompleted(rttMs: 95)
        recorder.recordCommandFailed()
        recorder.recordUserInfoFallback()
        recorder.recordVoiceSent(asFile: false)
        recorder.recordVoiceSent(asFile: true)
        recorder.recordBackgroundWake()
        recorder.recordComplicationReload()
        recorder.recordContextDecode(byteCount: 4096, durationMs: 3)
        recorder.recordContextDecodeSkipped()
        recorder.recordContextDecodeSkipped()

        let piggybacked = try #require(recorder.takePiggybackSnapshotIfDue(minInterval: 30, now: t15m))
        #expect(piggybacked.batteryLevelPercent == 89)
        #expect(piggybacked.batteryState == "unplugged")
        #expect(piggybacked.isLowPowerMode == true)
        #expect(piggybacked.thermalState == "fair")
        let drain = try #require(piggybacked.batteryDrainPercentPerHour)
        #expect(abs(drain - 4.0) < 0.01)
        #expect(piggybacked.foregroundRefreshSentCount == 2)
        #expect(piggybacked.unreachableProbeCount == 1)
        #expect(piggybacked.avgRefreshRttMs == 180)
        #expect(piggybacked.maxRefreshRttMs == 240)
        #expect(piggybacked.lastCommandRttMs == 95)
        #expect(piggybacked.contextDecodeCount == 1)
        #expect(piggybacked.contextDecodeSkippedCount == 2)
        #expect(piggybacked.backgroundWakeCount == 1)
        #expect(piggybacked.complicationReloadCount == 1)
        #expect(piggybacked.voiceMessageSentCount == 1)
        #expect(piggybacked.voiceFileSentCount == 1)

        // Throttled within 30s window.
        #expect(recorder.takePiggybackSnapshotIfDue(minInterval: 30, now: t15m.addingTimeInterval(15)) == nil)
        #expect(recorder.takePiggybackSnapshotIfDue(minInterval: 30, now: t15m.addingTimeInterval(31)) != nil)

        // Charging resets unplugged drain estimate.
        recorder.recordPowerSample(
            WatchPowerSample(batteryLevelPercent: 92, batteryState: "charging", isLowPowerMode: false, thermalState: "nominal"),
            now: t15m.addingTimeInterval(60)
        )
        #expect(recorder.snapshot(now: t15m.addingTimeInterval(60)).batteryDrainPercentPerHour == nil)

        // WatchRemoteCommand round-trip with piggybacked telemetry stays wire-compatible.
        let command = WatchRemoteCommand(kind: .requestRefresh, watchTelemetry: piggybacked, createdAt: t15m)
        let encoded = try #require(WatchConnectivityCodec.encodeCommand(command))
        let decoded = try #require(WatchConnectivityCodec.decodeCommand(from: encoded))
        #expect(decoded.watchTelemetry == piggybacked)
    }

    @Test("WatchBridgeTelemetryRecorder formats paired bridge & Watch telemetry into AntigravitySessionStore diagnostics")
    @MainActor
    func bridgeTelemetryFormatsIntoDiagnosticsReport() {
        let bridgeTelemetry = WatchBridgeTelemetryRecorder()
        #expect(bridgeTelemetry.formatDiagnosticLines(isPaired: false, isWatchAppInstalled: false, isReachable: false).isEmpty)

        bridgeTelemetry.recordWireCompact(byteCount: 8192, durationMs: 2)
        bridgeTelemetry.recordLivePushSent()
        bridgeTelemetry.recordContextPush(succeeded: true)
        bridgeTelemetry.recordReplyEncoded(durationMs: 4)
        bridgeTelemetry.recordVoiceTranscription()
        let watchSnap = WatchTelemetrySnapshot(
            batteryLevelPercent: 78,
            batteryState: "unplugged",
            batteryDrainPercentPerHour: 3.2,
            isLowPowerMode: false,
            thermalState: "nominal",
            foregroundRefreshSentCount: 10,
            unreachableProbeCount: 1,
            backgroundWakeCount: 2,
            complicationReloadCount: 1,
            contextDecodeCount: 2,
            contextDecodeSkippedCount: 19,
            commandSentCount: 4,
            commandFailedCount: 0,
            userInfoFallbackCount: 0,
            voiceMessageSentCount: 1,
            voiceFileSentCount: 0,
            lastRefreshRttMs: 140,
            avgRefreshRttMs: 155,
            maxRefreshRttMs: 210,
            lastCommandRttMs: 90,
            maxCommandRttMs: 110,
            lastSnapshotBytes: 8192,
            maxSnapshotDecodeMs: 3,
            capturedAt: now.addingTimeInterval(-12),
            uptimeSeconds: 600
        )
        bridgeTelemetry.recordCommandReceived(watchTelemetry: watchSnap)

        let store = AntigravitySessionStore(
            activeHost: RemoteHostInstance(
                instanceId: "test-watch-diag",
                hostname: "Dev Mac",
                channel: .cloudRelay,
                endpointURL: URL(string: "https://example.invalid/r/test-watch-diag")!,
                isOnline: true
            ),
            createInitialRPCClient: false
        )
        store.watchDiagnosticsLinesProvider = {
            bridgeTelemetry.formatDiagnosticLines(
                isPaired: true,
                isWatchAppInstalled: true,
                isReachable: true,
                now: self.now
            )
        }
        let report = store.connectionDiagnosticsReport()
        #expect(report.contains("Apple Watch Bridge: paired=true installed=true reachable=true"))
        #expect(report.contains("wireB(last=8192,max=8192)"))
        #expect(report.contains("replyEncMs(last=4,max=4)"))
        #expect(report.contains("Apple Watch Telemetry (age=12s, up=600s): batt=78%(unplugged,drain=3.2%/h)"))
        #expect(report.contains("ctxDec(run=2,skip=19)"))
    }
}
