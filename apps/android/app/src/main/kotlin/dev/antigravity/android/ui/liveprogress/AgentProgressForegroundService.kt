package dev.antigravity.android.ui.liveprogress

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import dev.antigravity.android.AppGraph
import dev.antigravity.android.MainActivity
import dev.antigravity.android.core.platform.AndroidLiveQueuePolicy
import dev.antigravity.android.core.platform.AndroidLiveUpdateBuilder
import dev.antigravity.android.core.platform.LiveQueuePresentationMode
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.domain.ApprovalRequestReference
import dev.antigravity.shared.model.LiveProgressPhase
import dev.antigravity.shared.model.LiveProgressSnapshot
import dev.antigravity.shared.model.LiveQueue
import dev.antigravity.shared.model.LiveQueueActionKind
import dev.antigravity.shared.model.LiveQueueItem
import dev.antigravity.shared.model.LiveQueueState
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.UeSpec
import dev.antigravity.shared.protocol.ConnectionPowerPolicy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Foreground Service (`dataSync`) owning Android 16+ promoted Live Update notifications
 * (`NotificationCompat.ProgressStyle`) and Android 10–15 progress notification fallback.
 *
 * While tracking live active tasks in the background, reconciles the persisted [LiveQueueState]
 * on `syncState` / `connectionState` updates and a lightweight polling tick so status transitions
 * (running -> waiting approval -> unread/failed, or host offline) update the card in real time
 * and automatically demote to a normal swipeable notification (stopping the foreground service)
 * as soon as no waiting or running work remains.
 */
class AgentProgressForegroundService : Service() {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var staleRunnable: Runnable? = null
    private var wakeTimeoutRunnable: Runnable? = null

    private val serviceExceptionHandler = CoroutineExceptionHandler { _, _ ->
        // Never allow background Live Update sync failures to crash the service process.
    }
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate + serviceExceptionHandler)
    private var syncObserverJob: Job? = null
    private var connectionObserverJob: Job? = null
    private var activePollingJob: Job? = null
    private var wakeRefreshJob: Job? = null
    private var liveSyncOwnershipActive: Boolean = false
    private var awaitingFirstLiveAnswer: Boolean = false
    private var preservedSyncedAtEpochMs: Long = 0L
    private var lastPostedRenderKey: String? = null
    private var lastPostedDecisionKey: String? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        AppGraph.isLiveProgressForegroundServiceRunning = false
        isAwaitingFirstLiveAnswer = false
        awaitingFirstLiveAnswer = false
        stopBackgroundLiveSync(suspendCoordinatorIfBackground = true)
        cancelPendingStaleTransition()
        cancelPendingWakeTimeout()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun cancelPendingStaleTransition() {
        staleRunnable?.let { mainHandler.removeCallbacks(it) }
        staleRunnable = null
    }

    private fun cancelPendingWakeTimeout() {
        wakeTimeoutRunnable?.let { mainHandler.removeCallbacks(it) }
        wakeTimeoutRunnable = null
        wakeRefreshJob?.cancel()
        wakeRefreshJob = null
    }

    private fun stopBackgroundLiveSync(suspendCoordinatorIfBackground: Boolean) {
        syncObserverJob?.cancel()
        syncObserverJob = null
        connectionObserverJob?.cancel()
        connectionObserverJob = null
        activePollingJob?.cancel()
        activePollingJob = null
        wakeRefreshJob?.cancel()
        wakeRefreshJob = null
        val ownedSync = liveSyncOwnershipActive
        liveSyncOwnershipActive = false
        if (suspendCoordinatorIfBackground && ownedSync && !AppGraph.isAppInForeground) {
            runCatching { AppGraph.coordinator(applicationContext).onBackground() }
        }
    }

    private fun dropToNotLiveAndStop(fallbackSnapshot: LiveProgressSnapshot?) {
        cancelPendingStaleTransition()
        cancelPendingWakeTimeout()
        awaitingFirstLiveAnswer = false
        isAwaitingFirstLiveAnswer = false
        stopBackgroundLiveSync(suspendCoordinatorIfBackground = true)

        val nowMs = System.currentTimeMillis()
        val latestQueue = AppGraph.liveQueueStore(applicationContext).load()
        val syncedAt = preservedSyncedAtEpochMs.takeIf { it > 0L }
            ?: lastSyncedAtEpochMs.takeIf { it > 0L }
            ?: fallbackSnapshot?.lastUpdatedAtEpochMs?.takeIf { it > 0L }
            ?: nowMs
        lastSyncedAtEpochMs = syncedAt

        val staleSnapshot = latestQueue?.takeIf { !it.isEmpty }?.let { state ->
            AndroidLiveQueuePolicy.toStaleSnapshot(
                state = state,
                syncedAtEpochMs = syncedAt,
                nowEpochMs = nowMs,
            )
        } ?: fallbackSnapshot?.copy(
            isStale = true,
            processingAction = null,
            lastUpdatedAtEpochMs = syncedAt,
        )

        AppGraph.isLiveProgressForegroundServiceRunning = false
        if (staleSnapshot != null) {
            val notification = buildLiveQueueNotification(
                context = this,
                snapshot = staleSnapshot,
                onlyAlertOnceOverride = true,
            )
            stopForeground(STOP_FOREGROUND_DETACH)
            val manager = getSystemService(NotificationManager::class.java)
            manager?.notify(NOTIFICATION_ID, notification)
            AppGraph.isLiveQueueCardActive = true
            refreshGlanceWidgets()
        } else {
            AppGraph.isLiveQueueCardActive = false
            stopForeground(STOP_FOREGROUND_REMOVE)
        }
        stopSelf()
    }

    private fun scheduleWakeTimeout(snapshot: LiveProgressSnapshot) {
        cancelPendingWakeTimeout()
        val runnable = Runnable {
            if (!awaitingFirstLiveAnswer || AppGraph.isAppInForeground) return@Runnable
            dropToNotLiveAndStop(fallbackSnapshot = snapshot)
        }
        wakeTimeoutRunnable = runnable
        mainHandler.postDelayed(runnable, UeSpec.Wait.WAY_OUT)
    }

    private fun scheduleStaleTransition(snapshot: LiveProgressSnapshot) {
        cancelPendingStaleTransition()
        val spec = AndroidLiveUpdateBuilder.buildRenderSpec(snapshot)
        if (!spec.hasActiveWork || snapshot.isStale || awaitingFirstLiveAnswer) return
        val runnable = Runnable {
            preservedSyncedAtEpochMs = snapshot.lastUpdatedAtEpochMs.takeIf { it > 0L }
                ?: lastSyncedAtEpochMs
            dropToNotLiveAndStop(fallbackSnapshot = snapshot)
        }
        staleRunnable = runnable
        mainHandler.postDelayed(runnable, LiveProgressSnapshot.DEFAULT_STALE_TIMEOUT_MS)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        cancelPendingStaleTransition()
        cancelPendingWakeTimeout()
        when (intent?.action) {
            ACTION_STOP_SERVICE -> {
                awaitingFirstLiveAnswer = false
                isAwaitingFirstLiveAnswer = false
                stopBackgroundLiveSync(suspendCoordinatorIfBackground = true)
                AppGraph.isLiveProgressForegroundServiceRunning = false
                AppGraph.isLiveQueueCardActive = false
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }

            ACTION_DEMOTE_TO_NORMAL -> {
                awaitingFirstLiveAnswer = false
                isAwaitingFirstLiveAnswer = false
                val rawSnapshot = intent.getStringExtra(EXTRA_SNAPSHOT_JSON)
                val snapshot = rawSnapshot?.let { raw ->
                    runCatching { ServiceJson.decodeFromString<LiveProgressSnapshot>(raw) }.getOrNull()
                }
                val alertOnceOverride = if (intent.getBooleanExtra(EXTRA_ALERT_SOUND, false)) false else null
                stopBackgroundLiveSync(suspendCoordinatorIfBackground = true)
                AppGraph.isLiveProgressForegroundServiceRunning = false
                if (snapshot != null) {
                    val notification = buildLiveQueueNotification(
                        context = this,
                        snapshot = snapshot,
                        onlyAlertOnceOverride = alertOnceOverride,
                    )
                    lastPostedRenderKey = renderKeyFor(snapshot)
                    stopForeground(STOP_FOREGROUND_DETACH)
                    val manager = getSystemService(NotificationManager::class.java)
                    manager?.notify(NOTIFICATION_ID, notification)
                    AppGraph.isLiveQueueCardActive = true
                    refreshGlanceWidgets()
                } else {
                    AppGraph.isLiveQueueCardActive = false
                    stopForeground(STOP_FOREGROUND_REMOVE)
                }
                stopSelf()
                return START_NOT_STICKY
            }
        }

        val rawSnapshot = intent?.getStringExtra(EXTRA_SNAPSHOT_JSON)
        val snapshot = rawSnapshot?.let { raw ->
            runCatching { ServiceJson.decodeFromString<LiveProgressSnapshot>(raw) }.getOrNull()
        } ?: defaultLiveProgressSpecSnapshot()
        val liveSyncEnabled = intent?.getBooleanExtra(EXTRA_LIVE_SYNC_ENABLED, false) ?: false
        val alertOnceOverride = if (intent?.getBooleanExtra(EXTRA_ALERT_SOUND, false) == true) false else null
        val isSyncingWake = snapshot.processingAction == LiveQueueActionKind.NEXT

        if (AppGraph.dismissTracker.isSuppressed(snapshot.cascadeId, snapshot.currentStepIndex)) {
            val spec = AndroidLiveUpdateBuilder.buildRenderSpec(snapshot)
            if (!spec.hasActiveWork) {
                awaitingFirstLiveAnswer = false
                isAwaitingFirstLiveAnswer = false
                stopBackgroundLiveSync(suspendCoordinatorIfBackground = true)
                AppGraph.isLiveProgressForegroundServiceRunning = false
                AppGraph.isLiveQueueCardActive = false
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
            return START_NOT_STICKY
        }

        val spec = AndroidLiveUpdateBuilder.buildRenderSpec(snapshot)
        val notification = buildLiveQueueNotification(
            context = this,
            snapshot = snapshot,
            onlyAlertOnceOverride = alertOnceOverride,
        )
        lastPostedRenderKey = renderKeyFor(snapshot)
        AppGraph.isLiveQueueCardActive = true
        refreshGlanceWidgets()

        if (!spec.hasActiveWork || snapshot.isStale) {
            awaitingFirstLiveAnswer = false
            isAwaitingFirstLiveAnswer = false
            stopBackgroundLiveSync(suspendCoordinatorIfBackground = true)
            AppGraph.isLiveProgressForegroundServiceRunning = false
            stopForeground(STOP_FOREGROUND_DETACH)
            val manager = getSystemService(NotificationManager::class.java)
            manager?.notify(NOTIFICATION_ID, notification)
            refreshGlanceWidgets()
            stopSelf()
        } else {
            val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            } else {
                0
            }
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, fgsType)
            AppGraph.isLiveProgressForegroundServiceRunning = true
            if (isSyncingWake) {
                awaitingFirstLiveAnswer = true
                isAwaitingFirstLiveAnswer = true
                preservedSyncedAtEpochMs = snapshot.lastUpdatedAtEpochMs.takeIf { it > 0L }
                    ?: lastSyncedAtEpochMs
                scheduleWakeTimeout(snapshot)
            } else {
                awaitingFirstLiveAnswer = false
                isAwaitingFirstLiveAnswer = false
                if (snapshot.lastUpdatedAtEpochMs > 0L) {
                    lastSyncedAtEpochMs = snapshot.lastUpdatedAtEpochMs
                }
                scheduleStaleTransition(snapshot)
            }
            if (liveSyncEnabled) {
                startBackgroundLiveSyncIfNeeded(triggerImmediateWakeRefresh = isSyncingWake, wakeFallbackSnapshot = snapshot)
            } else {
                stopBackgroundLiveSync(suspendCoordinatorIfBackground = false)
            }
        }

        return START_NOT_STICKY
    }

    private fun startBackgroundLiveSyncIfNeeded(
        triggerImmediateWakeRefresh: Boolean = false,
        wakeFallbackSnapshot: LiveProgressSnapshot? = null,
    ) {
        val coordinator = runCatching { AppGraph.coordinator(applicationContext) }.getOrNull() ?: return
        if (coordinator.isVerificationMode) return
        liveSyncOwnershipActive = true

        if (triggerImmediateWakeRefresh && wakeRefreshJob?.isActive != true) {
            wakeRefreshJob = serviceScope.launch(Dispatchers.IO) {
                try {
                    val conn = coordinator.connectionState.value
                    val canReach = conn.hasPairedBackend && conn.isDeviceNetworkReachable
                    if (canReach) {
                        coordinator.refreshActiveLiveProgressIfNeeded()
                    }
                    val afterConn = coordinator.connectionState.value
                    val gotLiveAnswer = afterConn.isDeviceNetworkReachable &&
                        (afterConn.isConnected || (afterConn.isCloudOnline && !afterConn.requiresCloudSignIn))
                    mainHandler.post {
                        if (!liveSyncOwnershipActive || AppGraph.isAppInForeground) return@post
                        if (!awaitingFirstLiveAnswer) return@post
                        if (gotLiveAnswer) {
                            awaitingFirstLiveAnswer = false
                            isAwaitingFirstLiveAnswer = false
                            cancelPendingWakeTimeout()
                            lastSyncedAtEpochMs = System.currentTimeMillis()
                            applyObservedCoordinatorState(coordinator)
                        } else {
                            dropToNotLiveAndStop(fallbackSnapshot = wakeFallbackSnapshot)
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    mainHandler.post {
                        if (awaitingFirstLiveAnswer && !AppGraph.isAppInForeground) {
                            dropToNotLiveAndStop(fallbackSnapshot = wakeFallbackSnapshot)
                        }
                    }
                }
            }
        }

        if (syncObserverJob?.isActive != true) {
            syncObserverJob = serviceScope.launch {
                try {
                    coordinator.syncState.collect {
                        if (AppGraph.isAppInForeground || awaitingFirstLiveAnswer) return@collect
                        applyObservedCoordinatorState(coordinator)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    // Best-effort observer.
                }
            }
        }

        if (connectionObserverJob?.isActive != true) {
            connectionObserverJob = serviceScope.launch {
                try {
                    coordinator.connectionState.collect {
                        if (AppGraph.isAppInForeground || awaitingFirstLiveAnswer) return@collect
                        applyObservedCoordinatorState(coordinator)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    // Best-effort observer.
                }
            }
        }

        if (activePollingJob?.isActive != true) {
            activePollingJob = serviceScope.launch(Dispatchers.IO) {
                try {
                    while (isActive && liveSyncOwnershipActive && !AppGraph.isAppInForeground) {
                        val channel = coordinator.connectionState.value.activeHost?.channel
                            ?: RemoteConnectionChannel.CLOUD_RELAY
                        val isPowerSave = getSystemService(PowerManager::class.java)?.isPowerSaveMode == true
                        val intervalSec = ConnectionPowerPolicy.activeLiveSyncIntervalSeconds(
                            channel = channel,
                            isLowPowerMode = isPowerSave,
                        )
                        delay((intervalSec * 1_000.0).toLong())
                        if (!isActive || !liveSyncOwnershipActive || AppGraph.isAppInForeground) break
                        val hasCloudActive = coordinator.syncState.value.summaries.any { s ->
                            s.isCloud && (s.status == dev.antigravity.shared.model.CortexStepStatus.IN_PROGRESS ||
                                s.status == dev.antigravity.shared.model.CortexStepStatus.WAITING)
                        }
                        if (!coordinator.syncState.value.isStreamHealthy || hasCloudActive) {
                            coordinator.refreshActiveLiveProgressIfNeeded()
                        }
                        mainHandler.post {
                            if (liveSyncOwnershipActive && !AppGraph.isAppInForeground && !awaitingFirstLiveAnswer) {
                                applyObservedCoordinatorState(coordinator)
                            }
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    // Best-effort polling loop; stale timer handles prolonged disconnects.
                }
            }
        }
    }

    private fun applyObservedCoordinatorState(coordinator: AntigravityCoreCoordinator) {
        if (AppGraph.isAppInForeground || awaitingFirstLiveAnswer) return
        val nowMs = System.currentTimeMillis()
        lastSyncedAtEpochMs = nowMs
        val store = AppGraph.liveQueueStore(applicationContext)
        val previous = store.load() ?: LiveQueueState()
        val updated = LiveQueue.update(
            previous = previous,
            summaries = coordinator.syncState.value.summaries,
            isHostOnline = { summary -> coordinator.isHostOnlineForSummary(summary) },
            nowEpochMs = nowMs,
            requestIdOf = { step -> ApprovalRequestReference.of(step).encoded },
        )
        if (updated.isEmpty) {
            store.clear()
        } else {
            store.save(updated)
        }

        val isDismissed = AppGraph.liveQueueDismissTracker.isSuppressed(updated)
        val decision = AndroidLiveQueuePolicy.decidePresentation(
            state = updated,
            wasForegroundServiceActive = AppGraph.isLiveProgressForegroundServiceRunning,
            isDismissed = isDismissed,
            previousItems = previous.items,
            nowEpochMs = nowMs,
        )

        when (decision.mode) {
            LiveQueuePresentationMode.CANCEL_AND_STOP -> {
                cancelPendingStaleTransition()
                cancelPendingWakeTimeout()
                stopBackgroundLiveSync(suspendCoordinatorIfBackground = true)
                AppGraph.isLiveProgressForegroundServiceRunning = false
                AppGraph.isLiveQueueCardActive = false
                stopForeground(STOP_FOREGROUND_REMOVE)
                refreshGlanceWidgets()
                stopSelf()
            }

            LiveQueuePresentationMode.DEMOTE_TO_NORMAL_NOTIFICATION,
            LiveQueuePresentationMode.POST_NORMAL_NOTIFICATION,
            -> {
                val snapshot = decision.snapshot ?: return
                cancelPendingStaleTransition()
                cancelPendingWakeTimeout()
                stopBackgroundLiveSync(suspendCoordinatorIfBackground = true)
                val manager = getSystemService(NotificationManager::class.java)
                val notification = buildLiveQueueNotification(
                    context = this,
                    snapshot = snapshot,
                    onlyAlertOnceOverride = if (decision.shouldAlertSound) false else true,
                )
                lastPostedRenderKey = renderKeyFor(snapshot)
                AppGraph.isLiveProgressForegroundServiceRunning = false
                AppGraph.isLiveQueueCardActive = true
                stopForeground(STOP_FOREGROUND_DETACH)
                manager?.notify(NOTIFICATION_ID, notification)
                refreshGlanceWidgets()
                stopSelf()
            }

            LiveQueuePresentationMode.START_OR_UPDATE_FOREGROUND -> {
                val snapshot = decision.snapshot ?: return
                val key = renderKeyFor(snapshot)
                val decisionKey = decisionKeyFor(snapshot, nowMs)
                val isNewContent = key != lastPostedRenderKey
                if (isNewContent || decisionKey != lastPostedDecisionKey || decision.shouldAlertSound) {
                    lastPostedRenderKey = key
                    lastPostedDecisionKey = decisionKey
                    val manager = getSystemService(NotificationManager::class.java)
                    val notification = buildLiveQueueNotification(
                        context = this,
                        snapshot = snapshot,
                        onlyAlertOnceOverride = when {
                            decision.shouldAlertSound -> false
                            isNewContent -> null
                            // Only the text about the last tap came or went, and that is no reason to ring again.
                            else -> true
                        },
                    )
                    manager?.notify(NOTIFICATION_ID, notification)
                    AppGraph.isLiveQueueCardActive = true
                    refreshGlanceWidgets()
                }
                scheduleStaleTransition(snapshot)
            }
        }
    }

    private fun refreshGlanceWidgets() {
        AntigravityAgentsGlanceWidget.updateAllWidgets(applicationContext)
    }

    private fun decisionKeyFor(snapshot: LiveProgressSnapshot, nowEpochMs: Long): String {
        val shown = AppGraph.liveQueueDecisionTracker.applyTo(snapshot, nowEpochMs = nowEpochMs)
        return "${shown.processingAction}|${shown.failedAction}"
    }

    private fun renderKeyFor(snapshot: LiveProgressSnapshot): String =
        listOf(
            snapshot.cascadeId,
            snapshot.phase.name,
            snapshot.focusIndex,
            snapshot.queueCount,
            snapshot.unreadCount,
            snapshot.isJustRead,
            snapshot.frontCascadeId.orEmpty(),
            snapshot.frontPhase?.name.orEmpty(),
            snapshot.frontCurrentStepIndex,
            snapshot.frontTotalSteps,
            snapshot.frontWaitingTaskCount,
            snapshot.frontRunningTaskCount,
            snapshot.runningTaskCount,
            snapshot.waitingTaskCount,
            snapshot.completedTaskCount,
            snapshot.currentStepIndex,
            snapshot.totalSteps,
            snapshot.activeToolAction,
            snapshot.pendingApprovalCommand.orEmpty(),
            snapshot.finishedAtEpochMs,
            snapshot.pendingApprovalRequestId.orEmpty(),
            snapshot.isStale,
            resolvePreferredIsChinese(applicationContext),
        ).joinToString("|")

    companion object {
        const val NOTIFICATION_ID: Int = 4091
        const val ACTION_START_OR_UPDATE: String = "com.thousandtimes.pocketion.action.START_OR_UPDATE_LIVE_PROGRESS"
        const val ACTION_DEMOTE_TO_NORMAL: String = "com.thousandtimes.pocketion.action.DEMOTE_LIVE_PROGRESS_TO_NORMAL"
        const val ACTION_STOP_SERVICE: String = "com.thousandtimes.pocketion.action.STOP_LIVE_PROGRESS_SERVICE"
        const val EXTRA_SNAPSHOT_JSON: String = "com.thousandtimes.pocketion.extra.SNAPSHOT_JSON"
        const val EXTRA_COMMAND_PREVIEW: String = "com.thousandtimes.pocketion.extra.COMMAND_PREVIEW"
        const val EXTRA_LIVE_SYNC_ENABLED: String = "com.thousandtimes.pocketion.extra.LIVE_SYNC_ENABLED"
        const val EXTRA_ALERT_SOUND: String = "com.thousandtimes.pocketion.extra.ALERT_SOUND"

        @Volatile
        var isAwaitingFirstLiveAnswer: Boolean = false

        @Volatile
        var lastSyncedAtEpochMs: Long = 0L

        private val ServiceJson = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }

        fun resolvePreferredIsChinese(context: Context): Boolean? =
            runCatching {
                AppGraph.coordinator(context.applicationContext)
                    .settingsStore.state.value.appearance.language.isChinese
            }.getOrNull()

        fun buildLiveQueueNotification(
            context: Context,
            snapshot: LiveProgressSnapshot,
            onlyAlertOnceOverride: Boolean? = null,
        ): Notification {
            val stepForAction = snapshot.pendingApprovalStepIndex ?: snapshot.currentStepIndex
            val shownAt = snapshot.shownAtEpochMs
            val contentIntent = AndroidLiveUpdateBuilder.createContentPendingIntent(
                context = context,
                activityClass = MainActivity::class.java,
                cascadeId = snapshot.cascadeId,
                action = Intent.ACTION_VIEW,
                stepIndex = stepForAction,
                shownAtEpochMs = shownAt,
            )
            val approveIntent = AndroidLiveUpdateBuilder.createContentPendingIntent(
                context = context,
                activityClass = MainActivity::class.java,
                cascadeId = snapshot.cascadeId,
                action = AndroidLiveUpdateBuilder.ACTION_APPROVE_BIOMETRIC,
                stepIndex = stepForAction,
                shownAtEpochMs = shownAt,
            )
            val denyIntent = snapshot.pendingApprovalRequestId?.let { approvalRequestId ->
                AndroidLiveUpdateBuilder.createActionPendingIntent(
                    context = context,
                    receiverClass = LiveProgressActionReceiver::class.java,
                    action = AndroidLiveUpdateBuilder.ACTION_DENY,
                    cascadeId = snapshot.cascadeId,
                    stepIndex = stepForAction,
                    shownAtEpochMs = shownAt,
                    approvalRequestId = approvalRequestId,
                )
            }
            val stopIntent = AndroidLiveUpdateBuilder.createActionPendingIntent(
                context = context,
                receiverClass = LiveProgressActionReceiver::class.java,
                action = AndroidLiveUpdateBuilder.ACTION_STOP,
                cascadeId = snapshot.cascadeId,
                stepIndex = stepForAction,
                shownAtEpochMs = shownAt,
            )
            val nextIntent = AndroidLiveUpdateBuilder.createActionPendingIntent(
                context = context,
                receiverClass = LiveProgressActionReceiver::class.java,
                action = AndroidLiveUpdateBuilder.ACTION_NEXT,
                cascadeId = snapshot.cascadeId,
                stepIndex = stepForAction,
                shownAtEpochMs = shownAt,
            )
            val markReadIntent = AndroidLiveUpdateBuilder.createActionPendingIntent(
                context = context,
                receiverClass = LiveProgressActionReceiver::class.java,
                action = AndroidLiveUpdateBuilder.ACTION_MARK_READ,
                cascadeId = snapshot.cascadeId,
                stepIndex = stepForAction,
                shownAtEpochMs = shownAt,
            )
            val dismissIntent = AndroidLiveUpdateBuilder.createActionPendingIntent(
                context = context,
                receiverClass = LiveProgressActionReceiver::class.java,
                action = AndroidLiveUpdateBuilder.ACTION_DISMISSED,
                cascadeId = snapshot.cascadeId,
                stepIndex = stepForAction,
                shownAtEpochMs = shownAt,
            )

            val effectiveSnapshot = if (snapshot.processingAction == LiveQueueActionKind.NEXT) {
                snapshot
            } else {
                AppGraph.liveQueueDecisionTracker.applyTo(
                    snapshot = snapshot,
                    nowEpochMs = System.currentTimeMillis(),
                )
            }

            return AndroidLiveUpdateBuilder.buildNotification(
                context = context,
                snapshot = effectiveSnapshot,
                contentIntent = contentIntent,
                approveIntent = approveIntent,
                denyIntent = denyIntent,
                stopIntent = stopIntent,
                nextIntent = nextIntent,
                markReadIntent = markReadIntent,
                dismissIntent = dismissIntent,
                isChineseOverride = resolvePreferredIsChinese(context),
                onlyAlertOnceOverride = onlyAlertOnceOverride,
            )
        }

        fun startOrUpdate(
            context: Context,
            snapshot: LiveProgressSnapshot,
            liveSyncEnabled: Boolean = true,
            alertSound: Boolean = false,
        ) {
            if (AppGraph.dismissTracker.isSuppressed(snapshot.cascadeId, snapshot.currentStepIndex)) {
                return
            }
            val intent = Intent(context, AgentProgressForegroundService::class.java).apply {
                action = ACTION_START_OR_UPDATE
                putExtra(EXTRA_SNAPSHOT_JSON, ServiceJson.encodeToString(snapshot))
                putExtra(EXTRA_LIVE_SYNC_ENABLED, liveSyncEnabled)
                putExtra(EXTRA_ALERT_SOUND, alertSound)
            }
            runCatching {
                ContextCompat.startForegroundService(context, intent)
            }
        }

        /**
         * Posts a normal swipeable notification directly without starting the foreground service
         * (used when only unread/failed/just-read items remain or when flipping while offline).
         */
        fun postNormalQueueNotification(
            context: Context,
            snapshot: LiveProgressSnapshot,
            onlyAlertOnceOverride: Boolean? = true,
        ) {
            val manager = context.getSystemService(NotificationManager::class.java) ?: return
            val notification = buildLiveQueueNotification(
                context = context,
                snapshot = snapshot,
                onlyAlertOnceOverride = onlyAlertOnceOverride,
            )
            runCatching {
                manager.notify(NOTIFICATION_ID, notification)
                AppGraph.isLiveQueueCardActive = true
            }
        }

        /** Draws the running card again from the saved queue, for example after a tap on one of its buttons. */
        fun refreshShownCard(context: Context) {
            if (AppGraph.isAppInForeground || !AppGraph.isLiveProgressForegroundServiceRunning) return
            val manager = context.getSystemService(NotificationManager::class.java) ?: return
            val state = AppGraph.liveQueueStore(context).load() ?: return
            val snapshot = AndroidLiveQueuePolicy.toLiveProgressSnapshot(state, System.currentTimeMillis()) ?: return
            val notification = buildLiveQueueNotification(
                context = context,
                snapshot = snapshot,
                onlyAlertOnceOverride = true,
            )
            runCatching { manager.notify(NOTIFICATION_ID, notification) }
        }

        /**
         * Demotes a running foreground service to a normal swipeable notification (detaching without
         * removing the notification), or posts the normal notification directly if the service is not running.
         */
        fun demoteToNormalQueueNotification(
            context: Context,
            snapshot: LiveProgressSnapshot,
            alertSound: Boolean = false,
        ) {
            if (AppGraph.isLiveProgressForegroundServiceRunning) {
                val intent = Intent(context, AgentProgressForegroundService::class.java).apply {
                    action = ACTION_DEMOTE_TO_NORMAL
                    putExtra(EXTRA_SNAPSHOT_JSON, ServiceJson.encodeToString(snapshot))
                    putExtra(EXTRA_ALERT_SOUND, alertSound)
                }
                runCatching { context.startService(intent) }
            } else {
                postNormalQueueNotification(
                    context = context,
                    snapshot = snapshot,
                    onlyAlertOnceOverride = if (alertSound) false else true,
                )
            }
        }

        /**
         * Reconciles and presents [state] according to [AndroidLiveQueuePolicy.decidePresentation].
         * Returns `true` if the foreground service is actively keeping background sync alive.
         */
        fun presentQueueState(
            context: Context,
            state: LiveQueueState,
            previousItems: List<LiveQueueItem> = emptyList(),
            nowEpochMs: Long = System.currentTimeMillis(),
        ): Boolean {
            val isDismissed = AppGraph.liveQueueDismissTracker.isSuppressed(state)
            val decision = AndroidLiveQueuePolicy.decidePresentation(
                state = state,
                wasForegroundServiceActive = AppGraph.isLiveProgressForegroundServiceRunning,
                isDismissed = isDismissed,
                previousItems = previousItems,
                nowEpochMs = nowEpochMs,
            )
            return when (decision.mode) {
                LiveQueuePresentationMode.START_OR_UPDATE_FOREGROUND -> {
                    decision.snapshot?.let { snap ->
                        startOrUpdate(
                            context = context,
                            snapshot = snap,
                            liveSyncEnabled = true,
                            alertSound = decision.shouldAlertSound,
                        )
                    }
                    true
                }

                LiveQueuePresentationMode.DEMOTE_TO_NORMAL_NOTIFICATION -> {
                    decision.snapshot?.let { snap ->
                        demoteToNormalQueueNotification(
                            context = context,
                            snapshot = snap,
                            alertSound = decision.shouldAlertSound,
                        )
                    }
                    false
                }

                LiveQueuePresentationMode.POST_NORMAL_NOTIFICATION -> {
                    decision.snapshot?.let { snap ->
                        postNormalQueueNotification(
                            context = context,
                            snapshot = snap,
                            onlyAlertOnceOverride = if (decision.shouldAlertSound) false else true,
                        )
                    }
                    false
                }

                LiveQueuePresentationMode.CANCEL_AND_STOP -> {
                    stop(context)
                    false
                }
            }
        }

        fun stop(context: Context) {
            AppGraph.isLiveProgressForegroundServiceRunning = false
            AppGraph.isLiveQueueCardActive = false
            isAwaitingFirstLiveAnswer = false
            val intent = Intent(context, AgentProgressForegroundService::class.java).apply {
                action = ACTION_STOP_SERVICE
            }
            runCatching { context.stopService(intent) }
            val manager = context.getSystemService(NotificationManager::class.java)
            manager?.cancel(NOTIFICATION_ID)
        }
    }
}
