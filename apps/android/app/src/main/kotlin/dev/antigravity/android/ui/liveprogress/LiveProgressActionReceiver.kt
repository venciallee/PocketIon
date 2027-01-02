package dev.antigravity.android.ui.liveprogress

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dev.antigravity.android.AppGraph
import dev.antigravity.android.core.platform.AndroidLiveQueuePolicy
import dev.antigravity.android.core.platform.AndroidLiveUpdateBuilder
import dev.antigravity.android.core.platform.LiveQueueMarkReadOutcome
import dev.antigravity.android.core.platform.LiveQueueTap
import dev.antigravity.android.core.platform.LiveQueueTargetedActionOutcome
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.InteractionDecision
import dev.antigravity.shared.model.LiveActionRejectionReason
import dev.antigravity.shared.model.LiveQueueActionKind
import dev.antigravity.shared.model.LiveQueueState
import dev.antigravity.shared.protocol.AntigravityRpcError
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Handles Live Queue notification action taps (`ACTION_NEXT`, `ACTION_MARK_READ`, `ACTION_DENY`,
 * `ACTION_STOP`) and swipe-away dismissal (`ACTION_DISMISSED`), enforcing PR 1's 0.7 s late-tap
 * guard (`LiveActionGuard`), offline-sticky mark-read, queue advancement, and Android 16
 * foreground-service demotion rules.
 */
class LiveProgressActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val appContext = context.applicationContext
        val cascadeId = intent.getStringExtra(AndroidLiveUpdateBuilder.EXTRA_CASCADE_ID).orEmpty()
        val stepIndex = intent.getIntExtra(AndroidLiveUpdateBuilder.EXTRA_STEP_INDEX, 0)
        val shownAtEpochMs = intent.getLongExtra(AndroidLiveUpdateBuilder.EXTRA_SHOWN_AT_EPOCH_MS, 0L)
        val nowMs = System.currentTimeMillis()

        when (action) {
            AndroidLiveUpdateBuilder.ACTION_NEXT -> {
                markReadTransitionJob.getAndSet(null)?.cancel()
                val store = AppGraph.liveQueueStore(appContext)
                val previous = store.load()
                val preservedSyncedAt = AgentProgressForegroundService.lastSyncedAtEpochMs.takeIf { it > 0L }
                    ?: previous?.updatedAtEpochMs?.takeIf { it > 0L }
                    ?: 0L
                // Advance immediately from disk with zero network wait; leave every `isUnread` unchanged.
                val advanced = store.advanceNext(nowEpochMs = nowMs) ?: return
                if (AndroidLiveQueuePolicy.hasActiveWork(advanced)) {
                    if (AppGraph.isLiveProgressForegroundServiceRunning) {
                        val snapshot = if (AgentProgressForegroundService.isAwaitingFirstLiveAnswer) {
                            AndroidLiveQueuePolicy.toSyncingSnapshot(
                                state = advanced,
                                syncedAtEpochMs = preservedSyncedAt,
                                nowEpochMs = nowMs,
                            )
                        } else {
                            AndroidLiveQueuePolicy.toLiveProgressSnapshot(advanced, nowEpochMs = nowMs)
                        } ?: return
                        val manager = appContext.getSystemService(NotificationManager::class.java)
                        val notification = AgentProgressForegroundService.buildLiveQueueNotification(
                            context = appContext,
                            snapshot = snapshot,
                            onlyAlertOnceOverride = true,
                        )
                        manager?.notify(AgentProgressForegroundService.NOTIFICATION_ID, notification)
                        AppGraph.isLiveQueueCardActive = true
                    } else {
                        val hasInternet = runCatching {
                            AppGraph.coordinator(appContext).connectionState.value.isDeviceNetworkReachable
                        }.getOrDefault(true)
                        if (!hasInternet) {
                            val staleSnap = AndroidLiveQueuePolicy.toStaleSnapshot(
                                state = advanced,
                                syncedAtEpochMs = preservedSyncedAt,
                                nowEpochMs = nowMs,
                            ) ?: return
                            AgentProgressForegroundService.postNormalQueueNotification(
                                context = appContext,
                                snapshot = staleSnap,
                                onlyAlertOnceOverride = true,
                            )
                        } else {
                            val syncingSnap = AndroidLiveQueuePolicy.toSyncingSnapshot(
                                state = advanced,
                                syncedAtEpochMs = preservedSyncedAt,
                                nowEpochMs = nowMs,
                            ) ?: return
                            AgentProgressForegroundService.startOrUpdate(
                                context = appContext,
                                snapshot = syncingSnap,
                                liveSyncEnabled = true,
                            )
                        }
                    }
                } else {
                    val snapshot = AndroidLiveQueuePolicy.toLiveProgressSnapshot(advanced, nowEpochMs = nowMs) ?: return
                    AgentProgressForegroundService.postNormalQueueNotification(
                        context = appContext,
                        snapshot = snapshot,
                        onlyAlertOnceOverride = true,
                    )
                }
            }

            AndroidLiveUpdateBuilder.ACTION_MARK_READ -> {
                if (cascadeId.isEmpty()) return
                val store = AppGraph.liveQueueStore(appContext)
                val currentState = store.load() ?: LiveQueueState()
                val outcome = AndroidLiveQueuePolicy.evaluateMarkRead(
                    state = currentState,
                    cascadeId = cascadeId,
                    shownAtEpochMs = shownAtEpochMs,
                    nowEpochMs = nowMs,
                )
                if (outcome !is LiveQueueMarkReadOutcome.Applied) return

                if (outcome.remainingState.isEmpty) {
                    store.clear()
                } else {
                    store.save(outcome.remainingState)
                }
                AndroidNotificationDispatcher.clearAlertNotification(appContext, cascadeId)

                // Immediately show the settled emerald "Read" / "已读" card (0 buttons).
                val manager = appContext.getSystemService(NotificationManager::class.java)
                val justReadNotification = AgentProgressForegroundService.buildLiveQueueNotification(
                    context = appContext,
                    snapshot = outcome.justReadSnapshot,
                    onlyAlertOnceOverride = true,
                )
                manager?.notify(AgentProgressForegroundService.NOTIFICATION_ID, justReadNotification)
                AppGraph.isLiveQueueCardActive = true

                val pendingResult = goAsync()
                val coordinator = AppGraph.coordinator(appContext)
                val syncJob = AppGraph.appScope.launch {
                    AppGraph.awaitSavedConversations(appContext)
                    runCatching {
                        coordinator.markRead(
                            cascadeId = cascadeId,
                            nowEpochMs = nowMs,
                        )
                    }
                }
                val transitionJob = AppGraph.appScope.launch {
                    try {
                        delay(outcome.followUpDelayMs)
                        if (AppGraph.isAppInForeground) return@launch

                        val latestState = store.load() ?: LiveQueueState()
                        val latestNow = System.currentTimeMillis()
                        if (latestState.isEmpty) {
                            AgentProgressForegroundService.stop(appContext)
                        } else {
                            val nextSnap = AndroidLiveQueuePolicy.toLiveProgressSnapshot(latestState, latestNow)
                            if (nextSnap == null) {
                                AgentProgressForegroundService.stop(appContext)
                            } else if (AndroidLiveQueuePolicy.hasActiveWork(latestState)) {
                                if (AppGraph.isLiveProgressForegroundServiceRunning) {
                                    val nextNotif = AgentProgressForegroundService.buildLiveQueueNotification(
                                        context = appContext,
                                        snapshot = nextSnap,
                                        onlyAlertOnceOverride = true,
                                    )
                                    manager?.notify(AgentProgressForegroundService.NOTIFICATION_ID, nextNotif)
                                    AppGraph.isLiveQueueCardActive = true
                                } else {
                                    AgentProgressForegroundService.startOrUpdate(
                                        context = appContext,
                                        snapshot = nextSnap,
                                        liveSyncEnabled = true,
                                    )
                                }
                            } else {
                                AgentProgressForegroundService.demoteToNormalQueueNotification(
                                    context = appContext,
                                    snapshot = nextSnap,
                                    alertSound = false,
                                )
                            }
                        }
                        AntigravityAgentsGlanceWidget.updateAllWidgets(appContext).join()
                    } catch (ce: CancellationException) {
                        throw ce
                    } finally {
                        withContext(NonCancellable) {
                            withTimeoutOrNull(4_000L) { syncJob.join() }
                        }
                        pendingResult.finish()
                    }
                }
                markReadTransitionJob.getAndSet(transitionJob)?.cancel()
            }

            AndroidLiveUpdateBuilder.ACTION_DISMISSED -> {
                markReadTransitionJob.getAndSet(null)?.cancel()
                val store = AppGraph.liveQueueStore(appContext)
                AppGraph.liveQueueDismissTracker.recordDismissedQueue(
                    state = store.load(),
                    fallbackCascadeId = cascadeId.takeIf { it.isNotEmpty() },
                )
                if (cascadeId.isNotEmpty()) {
                    AppGraph.dismissTracker.markUserDismissed(cascadeId, stepIndex)
                }
                AgentProgressForegroundService.stop(appContext)
            }

            AndroidLiveUpdateBuilder.ACTION_DENY -> {
                val approvalRequestId = intent.getStringExtra(AndroidLiveUpdateBuilder.EXTRA_APPROVAL_REQUEST_ID)
                val tap = LiveQueueTap(cascadeId, LiveQueueActionKind.DENY, stepIndex, approvalRequestId)
                if (cascadeId.isEmpty() || AppGraph.liveQueueDecisionTracker.isSending(tap)) return
                if (shownAtEpochMs > 0L) {
                    val evaluated = AndroidLiveQueuePolicy.evaluateDeny(
                        state = AppGraph.liveQueueStore(appContext).load() ?: LiveQueueState(),
                        cascadeId = cascadeId,
                        stepIndex = stepIndex,
                        shownAtEpochMs = shownAtEpochMs,
                        nowEpochMs = nowMs,
                    )
                    if (evaluated is LiveQueueTargetedActionOutcome.Ignored) {
                        // A tap in the first moments of a card was meant for the card before it. Any other
                        // refusal means that the request changed, and the user has to hear that.
                        if (evaluated.reason != LiveActionRejectionReason.LATE_TAP_TOO_SOON) {
                            AndroidNotificationDispatcher.postDecisionNotSent(
                                context = appContext,
                                cascadeId = cascadeId,
                                needsSignIn = false,
                            )
                        }
                        return
                    }
                }
                sendDecision(appContext, tap) { coordinator ->
                    coordinator.resolveShownApproval(
                        cascadeId = cascadeId,
                        requestId = approvalRequestId,
                        decision = InteractionDecision.Reject,
                    )
                }
            }

            AndroidLiveUpdateBuilder.ACTION_STOP -> {
                if (cascadeId.isEmpty()) {
                    AgentProgressForegroundService.stop(appContext)
                    return
                }
                if (shownAtEpochMs > 0L) {
                    val evaluated = AndroidLiveQueuePolicy.evaluateStop(
                        state = AppGraph.liveQueueStore(appContext).load() ?: LiveQueueState(),
                        cascadeId = cascadeId,
                        shownAtEpochMs = shownAtEpochMs,
                        nowEpochMs = nowMs,
                    )
                    if (evaluated !is LiveQueueTargetedActionOutcome.Accepted) return
                }
                sendDecision(appContext, LiveQueueTap(cascadeId, LiveQueueActionKind.STOP)) { coordinator ->
                    val summary = coordinator.syncState.value.summaries.firstOrNull { it.cascadeId == cascadeId }
                    coordinator.cancelActiveTurn(
                        cascadeId = cascadeId,
                        instanceUuidOverride = summary?.originInstanceUuid,
                    )
                    AppGraph.dismissTracker.markUserDismissed(cascadeId, stepIndex)
                }
            }
        }
    }

    /** Shows at once that the answer is on its way, sends it, and then shows the next card or that it failed. */
    private fun sendDecision(
        appContext: Context,
        tap: LiveQueueTap,
        send: suspend (AntigravityCoreCoordinator) -> Unit,
    ) {
        val decisions = AppGraph.liveQueueDecisionTracker
        if (!decisions.begin(tap)) return
        AgentProgressForegroundService.refreshShownCard(appContext)
        if (tap.kind == LiveQueueActionKind.DENY) {
            AndroidNotificationDispatcher.showDecisionSending(appContext, tap)
        }

        val pendingResult = goAsync()
        val coordinator = AppGraph.coordinator(appContext)
        AppGraph.appScope.launch {
            try {
                val result = runCatching { send(coordinator) }
                if (result.isSuccess) {
                    decisions.clear(tap)
                    AndroidNotificationDispatcher.clearAnsweredAlert(appContext, tap)
                    showQueueAfterDecision(appContext, tap)
                } else {
                    decisions.fail(tap, nowEpochMs = System.currentTimeMillis())
                    AgentProgressForegroundService.refreshShownCard(appContext)
                    if (tap.kind == LiveQueueActionKind.DENY) {
                        AndroidNotificationDispatcher.postDecisionNotSent(
                            context = appContext,
                            cascadeId = tap.cascadeId,
                            needsSignIn = result.exceptionOrNull() is AntigravityRpcError.Unauthorized,
                        )
                    }
                }
                AntigravityAgentsGlanceWidget.updateAllWidgets(appContext).join()
            } finally {
                pendingResult.finish()
            }
        }
    }

    private fun showQueueAfterDecision(appContext: Context, tap: LiveQueueTap) {
        // Opening the app has taken the card down already, and the app keeps the queue up to date by itself.
        if (AppGraph.isAppInForeground) return
        val store = AppGraph.liveQueueStore(appContext)
        val outcome = AndroidLiveQueuePolicy.afterConfirmedDecision(
            state = store.load() ?: LiveQueueState(),
            tap = tap,
            nowEpochMs = System.currentTimeMillis(),
        )
        val nextSnapshot = outcome.nextSnapshot
        if (outcome.remainingState.isEmpty || nextSnapshot == null) {
            store.clear()
            AgentProgressForegroundService.stop(appContext)
            return
        }
        store.save(outcome.remainingState)
        // Swiped away while the answer was on its way, or answered on an alert without a card.
        if (!AppGraph.isLiveQueueCardActive) return
        when {
            !outcome.remainingHasActiveWork -> AgentProgressForegroundService.demoteToNormalQueueNotification(
                context = appContext,
                snapshot = nextSnapshot,
                alertSound = false,
            )

            AppGraph.isLiveProgressForegroundServiceRunning ->
                AgentProgressForegroundService.refreshShownCard(appContext)

            else -> AgentProgressForegroundService.startOrUpdate(
                context = appContext,
                snapshot = nextSnapshot,
                liveSyncEnabled = true,
            )
        }
    }

    companion object {
        private val markReadTransitionJob: AtomicReference<Job?> = AtomicReference(null)
    }
}
