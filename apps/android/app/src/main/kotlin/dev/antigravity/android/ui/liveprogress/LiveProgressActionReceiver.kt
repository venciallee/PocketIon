package dev.antigravity.android.ui.liveprogress

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dev.antigravity.android.AppGraph
import dev.antigravity.android.core.platform.AndroidLiveQueuePolicy
import dev.antigravity.android.core.platform.AndroidLiveUpdateBuilder
import dev.antigravity.android.core.platform.LiveQueueMarkReadOutcome
import dev.antigravity.android.core.platform.LiveQueueTargetedActionOutcome
import dev.antigravity.shared.model.InteractionDecision
import dev.antigravity.shared.model.LiveActionRejectionReason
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
                // Advance immediately from disk with zero network wait; leave every `isUnread` unchanged.
                val advanced = AppGraph.liveQueueStore(appContext).advanceNext(nowEpochMs = nowMs) ?: return
                val snapshot = AndroidLiveQueuePolicy.toLiveProgressSnapshot(advanced, nowEpochMs = nowMs) ?: return
                if (AndroidLiveQueuePolicy.hasActiveWork(advanced)) {
                    if (AppGraph.isLiveProgressForegroundServiceRunning) {
                        val manager = appContext.getSystemService(NotificationManager::class.java)
                        val notification = AgentProgressForegroundService.buildLiveQueueNotification(
                            context = appContext,
                            snapshot = snapshot,
                            onlyAlertOnceOverride = true,
                        )
                        manager?.notify(AgentProgressForegroundService.NOTIFICATION_ID, notification)
                        AppGraph.isLiveQueueCardActive = true
                    } else {
                        AgentProgressForegroundService.startOrUpdate(
                            context = appContext,
                            snapshot = snapshot,
                            liveSyncEnabled = true,
                        )
                    }
                } else {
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
                        runCatching { AntigravityAgentsGlanceWidget.updateAllWidgets(appContext) }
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
                if (cascadeId.isEmpty()) return
                val store = AppGraph.liveQueueStore(appContext)
                val currentState = store.load() ?: LiveQueueState()
                val queueOutcome = if (shownAtEpochMs > 0L) {
                    val evaluated = AndroidLiveQueuePolicy.evaluateDeny(
                        state = currentState,
                        cascadeId = cascadeId,
                        stepIndex = stepIndex,
                        shownAtEpochMs = shownAtEpochMs,
                        nowEpochMs = nowMs,
                    )
                    when (evaluated) {
                        is LiveQueueTargetedActionOutcome.Accepted -> evaluated
                        is LiveQueueTargetedActionOutcome.Ignored -> {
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
                } else {
                    null
                }
                val approvalRequestId = intent.getStringExtra(AndroidLiveUpdateBuilder.EXTRA_APPROVAL_REQUEST_ID)
                val pendingResult = goAsync()
                val coordinator = AppGraph.coordinator(appContext)
                AppGraph.appScope.launch {
                    try {
                        val resolvedResult = runCatching {
                            coordinator.resolveShownApproval(
                                cascadeId = cascadeId,
                                requestId = approvalRequestId,
                                decision = InteractionDecision.Reject,
                            )
                        }
                        if (resolvedResult.isSuccess) {
                            AndroidNotificationDispatcher.clearAlertNotification(appContext, cascadeId)
                            applyPostActionQueueTransition(
                                appContext = appContext,
                                queueOutcome = queueOutcome,
                            )
                        } else {
                            AndroidNotificationDispatcher.postDecisionNotSent(
                                context = appContext,
                                cascadeId = cascadeId,
                                needsSignIn = resolvedResult.exceptionOrNull() is AntigravityRpcError.Unauthorized,
                            )
                        }
                        runCatching { AntigravityAgentsGlanceWidget.updateAllWidgets(appContext) }
                    } catch (ce: CancellationException) {
                        throw ce
                    } finally {
                        pendingResult.finish()
                    }
                }
            }

            AndroidLiveUpdateBuilder.ACTION_STOP -> {
                if (cascadeId.isEmpty()) {
                    AgentProgressForegroundService.stop(appContext)
                    return
                }
                val store = AppGraph.liveQueueStore(appContext)
                val currentState = store.load() ?: LiveQueueState()
                val queueOutcome = if (shownAtEpochMs > 0L) {
                    val evaluated = AndroidLiveQueuePolicy.evaluateStop(
                        state = currentState,
                        cascadeId = cascadeId,
                        shownAtEpochMs = shownAtEpochMs,
                        nowEpochMs = nowMs,
                    )
                    if (evaluated !is LiveQueueTargetedActionOutcome.Accepted) return
                    evaluated
                } else {
                    null
                }

                val pendingResult = goAsync()
                val coordinator = AppGraph.coordinator(appContext)
                AppGraph.appScope.launch {
                    try {
                        val summary = coordinator.syncState.value.summaries.firstOrNull { it.cascadeId == cascadeId }
                        val stopResult = runCatching {
                            coordinator.cancelActiveTurn(
                                cascadeId = cascadeId,
                                instanceUuidOverride = summary?.originInstanceUuid,
                            )
                        }
                        if (stopResult.isSuccess) {
                            AppGraph.dismissTracker.markUserDismissed(cascadeId, stepIndex)
                            AndroidNotificationDispatcher.clearAlertNotification(appContext, cascadeId)
                            applyPostActionQueueTransition(
                                appContext = appContext,
                                queueOutcome = queueOutcome,
                            )
                        }
                        runCatching { AntigravityAgentsGlanceWidget.updateAllWidgets(appContext) }
                    } catch (ce: CancellationException) {
                        throw ce
                    } finally {
                        pendingResult.finish()
                    }
                }
            }
        }
    }

    private fun applyPostActionQueueTransition(
        appContext: Context,
        queueOutcome: LiveQueueTargetedActionOutcome.Accepted?,
    ) {
        if (queueOutcome == null) {
            AgentProgressForegroundService.stop(appContext)
            return
        }
        val store = AppGraph.liveQueueStore(appContext)
        if (queueOutcome.remainingState.isEmpty) {
            store.clear()
            AgentProgressForegroundService.stop(appContext)
            return
        }
        store.save(queueOutcome.remainingState)
        val nextSnapshot = queueOutcome.nextSnapshot
        if (nextSnapshot == null) {
            AgentProgressForegroundService.stop(appContext)
            return
        }
        if (queueOutcome.remainingHasActiveWork) {
            if (AppGraph.isLiveProgressForegroundServiceRunning) {
                val manager = appContext.getSystemService(NotificationManager::class.java)
                val notification = AgentProgressForegroundService.buildLiveQueueNotification(
                    context = appContext,
                    snapshot = nextSnapshot,
                    onlyAlertOnceOverride = true,
                )
                manager?.notify(AgentProgressForegroundService.NOTIFICATION_ID, notification)
                AppGraph.isLiveQueueCardActive = true
            } else {
                AgentProgressForegroundService.startOrUpdate(
                    context = appContext,
                    snapshot = nextSnapshot,
                    liveSyncEnabled = true,
                )
            }
        } else {
            AgentProgressForegroundService.demoteToNormalQueueNotification(
                context = appContext,
                snapshot = nextSnapshot,
                alertSound = false,
            )
        }
    }

    companion object {
        private val markReadTransitionJob: AtomicReference<Job?> = AtomicReference(null)
    }
}
