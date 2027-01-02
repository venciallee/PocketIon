package dev.antigravity.android.core.platform

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.core.app.NotificationCompat
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.ComputerWords
import dev.antigravity.shared.model.ConversationNotificationEvent
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.LiveProgressPhase
import dev.antigravity.shared.model.LiveProgressSnapshot
import dev.antigravity.shared.model.LiveQueueActionKind
import dev.antigravity.shared.model.NotificationTransitionPolicy
import dev.antigravity.shared.model.UeConversationState
import dev.antigravity.shared.model.UeWords
import dev.antigravity.shared.model.conversationState
import dev.antigravity.shared.model.workOf
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

/**
 * Pure Kotlin presentation model describing an Android status-transition alert notification
 * (approval gate, natural completion, or error).
 */
data class StatusAlertNotificationSpec(
    val notificationId: Int,
    val channelId: String,
    val cascadeId: String,
    val title: String,
    val body: String,
    val isApproval: Boolean,
    val requiresBiometricApprovalAction: Boolean,
    val hasDenyAction: Boolean,
    val priority: Int,
    val publicBody: String = body,
)

/**
 * Semantic action button slots rendered on an Android Live Update / queue card.
 */
enum class LiveUpdateActionSlot {
    NEXT,
    DENY,
    ALLOW,
    OPEN,
    STOP,
    MARK_READ,
}

/**
 * Pure Kotlin representation of a single notification action button, including its exact
 * label and lock-screen authentication requirement (`setAuthenticationRequired`).
 */
data class LiveUpdateActionSpec(
    val slot: LiveUpdateActionSlot,
    val label: String,
    val requiresAuthentication: Boolean,
)

/**
 * Pure Kotlin presentation model describing an Android 16 Live Update notification.
 * Verifies promotion invariants deterministically in JVM unit tests without custom RemoteViews
 * or colorized backgrounds (both forbidden for Android 16 promoted ongoing notifications).
 */
data class LiveUpdateRenderSpec(
    val cascadeId: String,
    val title: String,
    val subtitle: String,
    val shortCriticalText: String,
    val totalSegments: Int,
    val completedSegments: Int,
    val requestPromotedOngoing: Boolean,
    val usesCustomRemoteViews: Boolean,
    val isColorized: Boolean,
    val requiresBiometricApprovalAction: Boolean,
    val hasDenyAction: Boolean,
    val hasStopAction: Boolean,
    val isStale: Boolean = false,
    val publicTitle: String = title,
    val publicSubtitle: String = subtitle,
    val subText: String = "",
    val chipText: String? = null,
    val isOngoing: Boolean = requestPromotedOngoing,
    val hasActiveWork: Boolean = requestPromotedOngoing,
    val hasNextAction: Boolean = false,
    val hasMarkReadAction: Boolean = false,
    val actions: List<LiveUpdateActionSpec> = emptyList(),
    val segmentColors: List<Int> = emptyList(),
    val showWhenEpochMs: Long? = null,
)

/**
 * Tracks per-cascade user notification dismissals so subsequent streaming updates for the same
 * turn do not repost a notification the user explicitly swiped away until the next step begins.
 */
class LiveUpdateDismissTracker {
    private val lock = Any()
    private val dismissedStepByCascade = mutableMapOf<String, Int>()

    fun markUserDismissed(cascadeId: String, stepIndex: Int) {
        synchronized(lock) {
            dismissedStepByCascade[cascadeId] = stepIndex
        }
    }

    fun isSuppressed(cascadeId: String, stepIndex: Int): Boolean = synchronized(lock) {
        val dismissedStep = dismissedStepByCascade[cascadeId] ?: return false
        stepIndex <= dismissedStep
    }

    fun clear(cascadeId: String) {
        synchronized(lock) {
            dismissedStepByCascade.remove(cascadeId)
        }
    }

    fun clearAll() {
        synchronized(lock) {
            dismissedStepByCascade.clear()
        }
    }
}

/**
 * Builds Android 16+ promoted Live Update notifications (`NotificationCompat.ProgressStyle` +
 * `setRequestPromotedOngoing(true)` + `setShortCriticalText`) with graceful fallback to standard
 * progress + `BigTextStyle` notifications on Android 10–15 (`API 29–35`), as well as normal
 * swipeable notifications when only unread/failed/just-read items remain in the Live Queue.
 */
object AndroidLiveUpdateBuilder {
    const val CHANNEL_LIVE_PROGRESS: String = "antigravity_live_progress"
    const val CHANNEL_WAITING_ALERTS: String = "antigravity_waiting_alerts"
    const val CHANNEL_STATUS_ALERTS: String = "antigravity_status_alerts"
    /** Longer than any request to the computer takes. */
    private const val DECISION_SENDING_TIMEOUT_MS: Long = 120_000L

    const val GROUP_STATUS_ALERTS: String = "com.thousandtimes.pocketion.group.STATUS_ALERTS"

    const val ACTION_APPROVE_BIOMETRIC: String = "com.thousandtimes.pocketion.action.APPROVE_BIOMETRIC"
    const val ACTION_DENY: String = "com.thousandtimes.pocketion.action.DENY"
    const val ACTION_STOP: String = "com.thousandtimes.pocketion.action.STOP"
    const val ACTION_NEXT: String = "com.thousandtimes.pocketion.action.NEXT"
    const val ACTION_MARK_READ: String = "com.thousandtimes.pocketion.action.MARK_READ"
    const val ACTION_DISMISSED: String = "com.thousandtimes.pocketion.action.LIVE_UPDATE_DISMISSED"

    const val EXTRA_CASCADE_ID: String = "com.thousandtimes.pocketion.extra.CASCADE_ID"
    const val EXTRA_STEP_INDEX: String = "com.thousandtimes.pocketion.extra.STEP_INDEX"
    const val EXTRA_SHOWN_AT_EPOCH_MS: String = "com.thousandtimes.pocketion.extra.SHOWN_AT_EPOCH_MS"
    const val EXTRA_APPROVAL_REQUEST_ID: String = "com.thousandtimes.pocketion.extra.APPROVAL_REQUEST_ID"

    private const val SEGMENT_UNIT: Int = 10
    // PocketIon v2 Tokens (Boards 001 & 142)
    internal const val COLOR_RUNNING: Int = 0xFF8EB4FF.toInt()
    internal const val COLOR_WAITING: Int = 0xFFF2B866.toInt()
    internal const val COLOR_DONE: Int = 0xFF6FD8A6.toInt()
    const val COLOR_STALE: Int = 0xFF8B8D93.toInt()
    internal const val COLOR_ERROR: Int = 0xFFF07167.toInt()
    internal const val COLOR_TRACK: Int = 0xFF3A3C40.toInt()

    private const val MAX_PROGRESS_SEGMENTS: Int = 12
    private const val INDETERMINATE_SEGMENTS: Int = 7

    fun ensureChannels(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return

        // Promoted ongoing notifications must not use IMPORTANCE_MIN.
        // Use VISIBILITY_PRIVATE so Android displays our redacted `setPublicVersion(...)`
        // on the Lock Screen (zero command text exposed before unlock, Board 142).
        val progressChannel = NotificationChannel(
            CHANNEL_LIVE_PROGRESS,
            "Agent Live Progress",
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = "Real-time agent execution progress and Android 16 Live Updates"
            setSound(null, null)
            enableVibration(false)
            lockscreenVisibility = Notification.VISIBILITY_PRIVATE
        }

        val waitingChannel = NotificationChannel(
            CHANNEL_WAITING_ALERTS,
            "Biometric Approval Gates",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "High-priority alerts when an agent pauses for command or plan approval"
            enableVibration(true)
            lockscreenVisibility = Notification.VISIBILITY_PRIVATE
        }

        val statusChannel = NotificationChannel(
            CHANNEL_STATUS_ALERTS,
            "Agent Run Status",
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = "Alerts when an agent task completes or encounters an error"
            lockscreenVisibility = Notification.VISIBILITY_PRIVATE
        }

        manager.createNotificationChannel(progressChannel)
        manager.createNotificationChannel(waitingChannel)
        manager.createNotificationChannel(statusChannel)
    }

    /**
     * Deterministic per-cascade notification ID (distinct from `AgentProgressForegroundService.NOTIFICATION_ID`)
     * so multiple conversations waiting for approval display independently and clear surgically per conversation.
     */
    fun alertNotificationId(cascadeId: String): Int {
        val hash = cascadeId.trim().hashCode() and 0x0FFF_FFFF
        return 50_000 + (hash % 100_000)
    }

    /**
     * Builds a unique, per-(action, cascadeId) data URI (`pocketion://live-action/<action>/<encodedCascadeId>`)
     * so Android's `PendingIntent` matching (`Intent.filterEquals`) never collides across cards.
     *
     * [approvalRequestId] keeps two notifications of one conversation apart when they show different
     * requests. Without it, posting the newer one would also change what the older one's Deny refuses.
     */
    fun actionDataUriString(action: String, cascadeId: String, approvalRequestId: String? = null): String {
        val encodedAction = encodeUriSegment(action)
        val encodedCascade = encodeUriSegment(cascadeId)
        val requestSuffix = approvalRequestId?.let { "/${encodeUriSegment(it)}" }.orEmpty()
        return "pocketion://live-action/$encodedAction/$encodedCascade$requestSuffix"
    }

    /**
     * Derives a deterministic, non-negative request code unique to the `(action, cascadeId)` pair
     * so `FLAG_UPDATE_CURRENT` never overwrites another conversation's `PendingIntent`.
     */
    fun actionRequestCode(action: String, cascadeId: String): Int {
        var hash = 0x811C9DC5.toInt()
        val key = "$action|$cascadeId"
        for (i in 0 until key.length) {
            hash = hash xor key[i].code
            hash *= 0x01000193
        }
        val positive = hash and 0x7FFF_FFFF
        return if (positive == 0) 1 else positive
    }

    fun createActionIntent(
        context: Context,
        receiverClass: Class<*>,
        action: String,
        cascadeId: String,
        stepIndex: Int,
        shownAtEpochMs: Long,
        approvalRequestId: String? = null,
    ): Intent = Intent(context, receiverClass).apply {
        this.action = action
        this.data = Uri.parse(
            actionDataUriString(action = action, cascadeId = cascadeId, approvalRequestId = approvalRequestId),
        )
        putExtra(EXTRA_CASCADE_ID, cascadeId)
        putExtra(EXTRA_STEP_INDEX, stepIndex)
        putExtra(EXTRA_SHOWN_AT_EPOCH_MS, shownAtEpochMs)
        approvalRequestId?.let { putExtra(EXTRA_APPROVAL_REQUEST_ID, it) }
    }

    fun createActionPendingIntent(
        context: Context,
        receiverClass: Class<*>,
        action: String,
        cascadeId: String,
        stepIndex: Int,
        shownAtEpochMs: Long,
        approvalRequestId: String? = null,
        requestCode: Int = actionRequestCode(action = action, cascadeId = cascadeId),
    ): PendingIntent = PendingIntent.getBroadcast(
        context,
        requestCode,
        createActionIntent(
            context = context,
            receiverClass = receiverClass,
            action = action,
            cascadeId = cascadeId,
            stepIndex = stepIndex,
            shownAtEpochMs = shownAtEpochMs,
            approvalRequestId = approvalRequestId,
        ),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    fun createContentIntent(
        context: Context,
        activityClass: Class<*>,
        cascadeId: String,
        action: String = Intent.ACTION_VIEW,
        stepIndex: Int? = null,
        shownAtEpochMs: Long = 0L,
    ): Intent {
        val uriString = if (action == ACTION_APPROVE_BIOMETRIC) {
            actionDataUriString(action = ACTION_APPROVE_BIOMETRIC, cascadeId = cascadeId)
        } else {
            "pocketion://cascade/${encodeUriSegment(cascadeId)}"
        }
        return Intent(
            Intent.ACTION_VIEW,
            Uri.parse(uriString),
            context,
            activityClass,
        ).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_CASCADE_ID, cascadeId)
            if (stepIndex != null) {
                putExtra(EXTRA_STEP_INDEX, stepIndex)
            }
            if (shownAtEpochMs > 0L) {
                putExtra(EXTRA_SHOWN_AT_EPOCH_MS, shownAtEpochMs)
            }
        }
    }

    fun createContentPendingIntent(
        context: Context,
        activityClass: Class<*>,
        cascadeId: String,
        action: String = Intent.ACTION_VIEW,
        stepIndex: Int? = null,
        shownAtEpochMs: Long = 0L,
    ): PendingIntent = PendingIntent.getActivity(
        context,
        actionRequestCode(action = action, cascadeId = cascadeId),
        createContentIntent(
            context = context,
            activityClass = activityClass,
            cascadeId = cascadeId,
            action = action,
            stepIndex = stepIndex,
            shownAtEpochMs = shownAtEpochMs,
        ),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun encodeUriSegment(raw: String): String =
        URLEncoder.encode(raw, StandardCharsets.UTF_8.name()).replace("+", "%20")

    /** The request that an alert is about, so that the answer to an older one does not remove it. */
    fun approvalRequestIdOf(alert: Notification): String? = alert.extras.getString(EXTRA_APPROVAL_REQUEST_ID)

    private fun alertRequestExtras(approvalRequestId: String?): Bundle =
        Bundle().apply { putString(EXTRA_APPROVAL_REQUEST_ID, approvalRequestId) }

    /** Replaces the alert that was tapped, without its buttons, until the computer has answered. */
    fun buildDecisionSendingNotification(
        context: Context,
        contentIntent: PendingIntent,
        title: String,
        approvalRequestId: String?,
        isChinese: Boolean = false,
    ): Notification {
        ensureChannels(context)
        return NotificationCompat.Builder(context, CHANNEL_WAITING_ALERTS)
            .setSmallIcon(R.drawable.ic_stat_brand)
            .setColor(COLOR_WAITING)
            .setContentTitle(title.trim().ifEmpty { if (isChinese) "Agent 任务" else "Agent task" })
            .setContentText(progressText(LiveQueueActionKind.DENY, isChinese))
            .setProgress(0, 0, true)
            .setContentIntent(contentIntent)
            .addExtras(alertRequestExtras(approvalRequestId))
            // If Android ends the app before the answer is back, nothing else would take this down.
            .setTimeoutAfter(DECISION_SENDING_TIMEOUT_MS)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setGroup(GROUP_STATUS_ALERTS)
            .build()
    }

    /** Shown when a notification decision did not reach the host, so the tap never fails silently. */
    fun buildDecisionNotSentNotification(
        context: Context,
        contentIntent: PendingIntent,
        isChinese: Boolean = false,
        needsSignIn: Boolean = false,
    ): Notification {
        ensureChannels(context)
        val body = decisionNotSentText(isChinese = isChinese, needsSignIn = needsSignIn)
        return NotificationCompat.Builder(context, CHANNEL_WAITING_ALERTS)
            .setSmallIcon(R.drawable.ic_stat_brand)
            .setColor(COLOR_WAITING)
            .setContentTitle(if (isChinese) "操作未发送" else "Decision not sent")
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(contentIntent)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ERROR)
            .setGroup(GROUP_STATUS_ALERTS)
            .build()
    }

    internal fun decisionNotSentText(isChinese: Boolean, needsSignIn: Boolean): String = when {
        needsSignIn && isChinese -> "Google 登录已过期。打开应用重新登录后再决定。"
        needsSignIn -> "Your Google sign-in expired. Open the app, sign in again, then decide."
        isChinese -> "这条请求可能已变化，或暂时无法确认。打开对话查看后再决定。"
        else -> "This request may have changed or could not be confirmed. Open the conversation to review it."
    }

    fun buildStatusAlertSpec(
        event: ConversationNotificationEvent,
        isChinese: Boolean = false,
    ): StatusAlertNotificationSpec {
        val preview = event.pendingActionPreview?.trim()?.takeIf { it.isNotEmpty() }
        val isApproval = event.isApproval ||
            event.newStatus == CortexStepStatus.WAITING ||
            event.newStatus == CortexStepStatus.BLOCKED
        val title = event.title.trim().ifEmpty { if (isChinese) "Agent 任务" else "Agent task" }
        val body = when {
            isApproval && preview != null ->
                "${UeConversationState.NEEDS_YOU.word(language(isChinese))}${if (isChinese) "：" else ": "}$preview"
            isApproval ->
                if (isChinese) "$title 需要你确认或回答" else "$title needs your approval or an answer"
            event.newStatus == CortexStepStatus.ERROR ->
                if (isChinese) "$title 失败" else "$title failed"
            else ->
                if (isChinese) "$title 已完成" else "Agent finished working on $title"
        }
        val publicBody = when {
            isApproval && event.totalSteps > 0 -> {
                val step = event.stepIndex.coerceIn(1, event.totalSteps)
                if (isChinese) "运行命令？· 第 $step/${event.totalSteps} 步" else "Run a command? · step $step of ${event.totalSteps}"
            }
            isApproval ->
                UeConversationState.NEEDS_YOU.word(language(isChinese)).orEmpty()
            event.newStatus == CortexStepStatus.ERROR ->
                UeConversationState.FAILED.word(language(isChinese)).orEmpty()
            else ->
                UeWords.finished(language(isChinese))
        }
        val highPriority = isApproval || event.newStatus == CortexStepStatus.ERROR
        return StatusAlertNotificationSpec(
            notificationId = alertNotificationId(event.cascadeId),
            channelId = if (highPriority) CHANNEL_WAITING_ALERTS else CHANNEL_STATUS_ALERTS,
            cascadeId = event.cascadeId,
            title = title,
            body = body,
            isApproval = isApproval,
            requiresBiometricApprovalAction = isApproval,
            hasDenyAction = isApproval,
            priority = if (highPriority) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT,
            publicBody = publicBody,
        )
    }

    fun buildStatusAlertNotification(
        context: Context,
        event: ConversationNotificationEvent,
        contentIntent: PendingIntent,
        approveIntent: PendingIntent? = null,
        denyIntent: PendingIntent? = null,
        isChinese: Boolean = false,
    ): Notification {
        ensureChannels(context)
        val spec = buildStatusAlertSpec(event = event, isChinese = isChinese)
        val accentColor = when {
            spec.isApproval -> COLOR_WAITING
            event.newStatus == CortexStepStatus.ERROR -> COLOR_ERROR
            else -> COLOR_DONE
        }
        val publicTitle = if (spec.isApproval) {
            "${spec.title} · ${UeConversationState.NEEDS_YOU.word(language(isChinese))}"
        } else {
            spec.title
        }
        val publicBuilder = NotificationCompat.Builder(context, spec.channelId)
            .setSmallIcon(R.drawable.ic_stat_brand)
            .setColor(accentColor)
            .setContentTitle(publicTitle)
            .setContentText(spec.publicBody)
            .setContentIntent(contentIntent)
            .setAutoCancel(true)
            .setPriority(spec.priority)
            .setCategory(
                if (spec.isApproval) NotificationCompat.CATEGORY_REMINDER else NotificationCompat.CATEGORY_STATUS,
            )
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setGroup(GROUP_STATUS_ALERTS)

        val builder = NotificationCompat.Builder(context, spec.channelId)
            .setSmallIcon(R.drawable.ic_stat_brand)
            .setColor(accentColor)
            .setContentTitle(spec.title)
            .setContentText(spec.body)
            .setStyle(
                NotificationCompat.BigTextStyle()
                    .setBigContentTitle(spec.title)
                    .bigText(spec.body),
            )
            .setContentIntent(contentIntent)
            .setAutoCancel(true)
            .setOnlyAlertOnce(false)
            .setPriority(spec.priority)
            .setCategory(
                if (spec.isApproval) NotificationCompat.CATEGORY_REMINDER else NotificationCompat.CATEGORY_STATUS,
            )
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setGroup(GROUP_STATUS_ALERTS)
            .addExtras(alertRequestExtras(event.approvalRequestId))

        if (spec.hasDenyAction && denyIntent != null) {
            val denyAction = NotificationCompat.Action.Builder(
                android.R.drawable.ic_menu_close_clear_cancel,
                UeWords.deny(language(isChinese)),
                denyIntent,
            ).build()
            builder.addAction(denyAction)
            publicBuilder.addAction(denyAction)
        }
        if (spec.requiresBiometricApprovalAction && approveIntent != null) {
            val allowAction = NotificationCompat.Action.Builder(
                android.R.drawable.ic_lock_lock,
                UeWords.allow(language(isChinese)),
                approveIntent,
            )
                .setAuthenticationRequired(true)
                .build()
            builder.addAction(allowAction)
            publicBuilder.addAction(allowAction)
        }
        builder.setPublicVersion(publicBuilder.build())
        return builder.build()
    }

    fun canPostPromotedNotifications(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < 36) return false
        val manager = context.getSystemService(NotificationManager::class.java) ?: return false
        return runCatching { manager.canPostPromotedNotifications() }.getOrDefault(false)
    }

    fun buildRenderSpec(
        snapshot: LiveProgressSnapshot,
        isChinese: Boolean = false,
        nowEpochMs: Long = System.currentTimeMillis(),
    ): LiveUpdateRenderSpec {
        val isJustRead = snapshot.isJustRead
        val waitingCount = snapshot.waitingTaskCount.coerceAtLeast(
            if (!isJustRead && snapshot.phase == LiveProgressPhase.WAITING_APPROVAL) 1 else 0,
        )
        val runningCount = snapshot.runningTaskCount.coerceAtLeast(
            if (!isJustRead && snapshot.phase == LiveProgressPhase.RUNNING) 1 else 0,
        )
        val completedCount = snapshot.completedTaskCount.coerceAtLeast(
            if (!isJustRead && snapshot.phase == LiveProgressPhase.COMPLETED) 1 else 0,
        )

        val hasFrontActive = snapshot.frontPhase == LiveProgressPhase.WAITING_APPROVAL ||
            snapshot.frontPhase == LiveProgressPhase.RUNNING ||
            snapshot.frontWaitingTaskCount > 0 ||
            snapshot.frontRunningTaskCount > 0
        val hasFocusedActive = !isJustRead &&
            (snapshot.phase == LiveProgressPhase.WAITING_APPROVAL || snapshot.phase == LiveProgressPhase.RUNNING)
        val hasAnyActive = hasFrontActive ||
            hasFocusedActive ||
            snapshot.waitingTaskCount > 0 ||
            snapshot.runningTaskCount > 0
        val isSyncingWake = hasFocusedActive && snapshot.processingAction == LiveQueueActionKind.NEXT
        val isQueueSyncingWake = hasAnyActive && snapshot.processingAction == LiveQueueActionKind.NEXT
        val isStale = !isSyncingWake && snapshot.isStaleAt(nowEpochMs)
        val isQueueStale = !isQueueSyncingWake && (
            snapshot.isStale ||
                (snapshot.lastUpdatedAtEpochMs > 0L &&
                    (nowEpochMs - snapshot.lastUpdatedAtEpochMs) >= LiveProgressSnapshot.DEFAULT_STALE_TIMEOUT_MS)
            )
        val hasActiveWork = !isQueueStale && hasAnyActive
        val requestPromotedOngoing = hasActiveWork && !isQueueSyncingWake

        val hasBatchMix = !isJustRead &&
            completedCount > 0 &&
            (runningCount > 0 || waitingCount > 0) &&
            (snapshot.phase == LiveProgressPhase.RUNNING || snapshot.phase == LiveProgressPhase.WAITING_APPROVAL)
        val hasDeterminateTotal = snapshot.totalSteps > 0 &&
            !(snapshot.phase == LiveProgressPhase.RUNNING &&
                snapshot.currentStepIndex >= snapshot.totalSteps &&
                snapshot.totalSteps > MAX_PROGRESS_SEGMENTS)

        val hideProgress = isStale || isSyncingWake
        val totalSegments = when {
            hideProgress -> 0
            isJustRead || snapshot.phase == LiveProgressPhase.UNREAD || snapshot.phase == LiveProgressPhase.FAILED ->
                if (snapshot.totalSteps > 0) snapshot.totalSteps.coerceIn(1, MAX_PROGRESS_SEGMENTS) else INDETERMINATE_SEGMENTS
            hasBatchMix -> (completedCount + runningCount + waitingCount).coerceIn(2, MAX_PROGRESS_SEGMENTS)
            hasDeterminateTotal -> snapshot.totalSteps.coerceIn(1, MAX_PROGRESS_SEGMENTS)
            else -> INDETERMINATE_SEGMENTS
        }
        val completedSegments = when {
            hideProgress -> 0
            isJustRead ||
                snapshot.phase == LiveProgressPhase.COMPLETED ||
                snapshot.phase == LiveProgressPhase.UNREAD ||
                snapshot.phase == LiveProgressPhase.FAILED -> totalSegments
            hasBatchMix -> {
                val batchTotal = (completedCount + runningCount + waitingCount).coerceAtLeast(1)
                if (batchTotal <= MAX_PROGRESS_SEGMENTS) {
                    completedCount.coerceIn(0, totalSegments)
                } else {
                    ((completedCount.toDouble() / batchTotal.toDouble()) * totalSegments).toInt().coerceIn(1, totalSegments)
                }
            }
            hasDeterminateTotal -> {
                if (snapshot.totalSteps <= MAX_PROGRESS_SEGMENTS) {
                    snapshot.currentStepIndex.coerceIn(0, totalSegments)
                } else {
                    val ratio = snapshot.currentStepIndex.toDouble() / snapshot.totalSteps.toDouble()
                    (ratio * totalSegments).toInt().coerceIn(1, totalSegments)
                }
            }
            else -> 2
        }

        val segmentColors = if (hideProgress) {
            emptyList()
        } else {
            (0 until totalSegments).map { index ->
                when {
                    isJustRead ||
                        snapshot.phase == LiveProgressPhase.COMPLETED ||
                        snapshot.phase == LiveProgressPhase.UNREAD -> COLOR_DONE
                    snapshot.phase == LiveProgressPhase.FAILED ->
                        if (index == totalSegments - 1) COLOR_ERROR else COLOR_RUNNING
                    index < completedSegments ->
                        if (snapshot.completedTaskCount > 0 && snapshot.phase == LiveProgressPhase.RUNNING) {
                            COLOR_DONE
                        } else {
                            COLOR_RUNNING
                        }
                    index == completedSegments && snapshot.phase == LiveProgressPhase.WAITING_APPROVAL ->
                        COLOR_WAITING
                    else -> COLOR_TRACK
                }
            }
        }

        val portfolioSummary = buildPortfolioSummary(
            waitingCount = waitingCount,
            runningCount = runningCount,
            completedCount = completedCount,
            isChinese = isChinese,
        )

        val title = snapshot.cascadeTitle.ifBlank {
            snapshot.workspaceName.ifBlank { "Antigravity Agent" }
        }

        val computer = ComputerWords.label(snapshot.hostName, language(isChinese))
        val subText = listOf(snapshot.workspaceName.trim(), computer)
            .filter { it.isNotEmpty() }
            .joinToString(" · ")

        val localizedAction = localizeToolAction(
            rawAction = snapshot.activeToolAction,
            phase = snapshot.phase,
            isChinese = isChinese,
        )

        val tapStatus = tapStatusText(snapshot, isChinese = isChinese)

        // Without a connection too: a new reply and a failure can't get old.
        val endedWord = when (snapshot.phase) {
            LiveProgressPhase.UNREAD, LiveProgressPhase.FAILED ->
                snapshot.phase.conversationState().word(language(isChinese))
            else -> null
        }

        val subtitle = when {
            isJustRead -> if (isChinese) "已读" else "Read"
            endedWord != null -> endedWord
            isStale -> notLiveSubtitle(
                snapshot = snapshot,
                hasDeterminateTotal = hasDeterminateTotal,
                isChinese = isChinese,
            )
            tapStatus != null -> tapStatus
            !snapshot.actionFeedback.isNullOrBlank() -> snapshot.actionFeedback!!
            snapshot.phase == LiveProgressPhase.RUNNING -> {
                val action = localizedAction.ifBlank { subText }
                if (portfolioSummary != null) "$portfolioSummary · $action" else action
            }
            snapshot.phase == LiveProgressPhase.WAITING_APPROVAL -> {
                val prompt = snapshot.pendingApprovalCommand?.takeIf { it.isNotBlank() }
                    ?: localizedAction.ifBlank {
                        listOf(UeConversationState.NEEDS_YOU.word(language(isChinese)).orEmpty(), snapshot.workspaceName).filter(String::isNotBlank).joinToString(" · ")
                    }
                if (portfolioSummary != null && (waitingCount > 1 || runningCount > 0 || completedCount > 0)) {
                    "$portfolioSummary · $prompt"
                } else {
                    prompt
                }
            }
            else -> listOfNotNull(
                computer,
                if (completedCount > 1) {
                    UeWords.finishedCount(completedCount, language(isChinese))
                } else {
                    UeWords.finished(language(isChinese))
                },
                "+${snapshot.additions} -${snapshot.deletions}"
                    .takeIf { completedCount <= 1 && (snapshot.additions != 0 || snapshot.deletions != 0) },
            ).joinToString(" · ")
        }

        // Chip ALWAYS reflects the front of the queue whenever live active work exists (never when Not live or waking).
        val chipText: String? = if (requestPromotedOngoing) {
            val useFront = snapshot.frontPhase != null
            val chipPhase = if (useFront) snapshot.frontPhase!! else snapshot.phase
            val chipWaiting = if (useFront) {
                snapshot.frontWaitingTaskCount.coerceAtLeast(
                    if (chipPhase == LiveProgressPhase.WAITING_APPROVAL) 1 else 0,
                )
            } else {
                waitingCount
            }
            val chipRunning = if (useFront) {
                snapshot.frontRunningTaskCount.coerceAtLeast(
                    if (chipPhase == LiveProgressPhase.RUNNING) 1 else 0,
                )
            } else {
                runningCount
            }
            val chipCurrentStep = if (useFront) snapshot.frontCurrentStepIndex else snapshot.currentStepIndex
            val chipTotalSteps = if (useFront) snapshot.frontTotalSteps else snapshot.totalSteps
            val chipDeterminate = chipTotalSteps > 0 &&
                !(chipPhase == LiveProgressPhase.RUNNING &&
                    chipCurrentStep >= chipTotalSteps &&
                    chipTotalSteps > MAX_PROGRESS_SEGMENTS)

            when {
                snapshot.processingAction != null && (!useFront || snapshot.frontCascadeId == snapshot.cascadeId) ->
                    if (isChinese) "发送中" else "Sending"
                chipPhase == LiveProgressPhase.WAITING_APPROVAL || chipWaiting > 0 ->
                    if (chipWaiting > 1) {
                        UeWords.needYou(chipWaiting, language(isChinese))
                    } else {
                        UeWords.needsYou(language(isChinese))
                    }
                !useFront && completedCount > 0 -> {
                    val batchTotal = completedCount + chipRunning
                    if (isChinese) "已完成 $completedCount/$batchTotal" else "$completedCount/$batchTotal done"
                }
                chipDeterminate -> "$chipCurrentStep/$chipTotalSteps"
                chipRunning > 1 -> UeWords.running(chipRunning, language(isChinese))
                else -> UeConversationState.RUNNING.voice(language(isChinese))
            }
        } else {
            null
        }

        val shortCriticalText = when {
            chipText != null -> chipText
            isStale || isQueueSyncingWake -> ""
            !isJustRead && snapshot.phase == LiveProgressPhase.COMPLETED -> when {
                completedCount > 1 -> UeWords.finishedCount(completedCount, language(isChinese))
                snapshot.additions == 0 && snapshot.deletions == 0 -> UeWords.finished(language(isChinese))
                else -> "+${snapshot.additions} -${snapshot.deletions}"
            }
            else -> ""
        }

        // Strict button matrix & order:
        // - NEVER more than 3 actions
        // - `Next` ALWAYS first when `queueCount > 1` (`setAuthenticationRequired(false)`), including Not live & Syncing
        // - `Allow` ONLY in 3rd slot when `queueCount > 1` (`setAuthenticationRequired(true)`)
        // - `Deny` only when the shown request is known, so it can never refuse another one; `Open` takes its slot
        // - `Mark read` requires device unlock (`setAuthenticationRequired(true)`) and stays on Unread/Failed even when stale
        // - `isJustRead` or settled `COMPLETED` -> 0 buttons
        // - Not live or while an answer/sync is on its way: only `Next` (when `queueCount > 1`), never Deny/Allow/Stop
        val effectiveQueueCount = snapshot.queueCount.coerceAtLeast(1)
        val hasQueueNext = effectiveQueueCount > 1
        val displayPosition = snapshot.focusIndex.coerceIn(0, effectiveQueueCount - 1) + 1
        val nextAction = LiveUpdateActionSpec(
            slot = LiveUpdateActionSlot.NEXT,
            label = if (isChinese) "下一个 ($displayPosition/$effectiveQueueCount)" else "Next ($displayPosition/$effectiveQueueCount)",
            requiresAuthentication = false,
        )
        val denyAction = LiveUpdateActionSpec(
            slot = LiveUpdateActionSlot.DENY,
            label = UeWords.deny(language(isChinese)),
            requiresAuthentication = false,
        )
        val allowAction = LiveUpdateActionSpec(
            slot = LiveUpdateActionSlot.ALLOW,
            label = UeWords.allow(language(isChinese)),
            requiresAuthentication = true,
        )
        val openAction = LiveUpdateActionSpec(
            slot = LiveUpdateActionSlot.OPEN,
            label = if (isChinese) "打开" else "Open",
            requiresAuthentication = false,
        )
        val stopAction = LiveUpdateActionSpec(
            slot = LiveUpdateActionSlot.STOP,
            label = UeWords.stop(language(isChinese)),
            requiresAuthentication = false,
        )
        val markReadAction = LiveUpdateActionSpec(
            slot = LiveUpdateActionSlot.MARK_READ,
            label = if (isChinese) "标为已读" else "Mark read",
            requiresAuthentication = true,
        )

        val actions: List<LiveUpdateActionSpec> = when {
            isJustRead || snapshot.phase == LiveProgressPhase.COMPLETED -> emptyList()
            snapshot.phase == LiveProgressPhase.UNREAD || snapshot.phase == LiveProgressPhase.FAILED ->
                if (hasQueueNext) {
                    listOf(nextAction, markReadAction)
                } else {
                    listOf(markReadAction)
                }
            isStale || isSyncingWake -> if (hasQueueNext) listOf(nextAction) else emptyList()
            snapshot.processingAction != null -> if (hasQueueNext) listOf(nextAction) else emptyList()
            snapshot.phase == LiveProgressPhase.WAITING_APPROVAL -> {
                val canDeny = snapshot.pendingApprovalRequestId != null
                when {
                    hasQueueNext -> listOf(nextAction, if (canDeny) denyAction else openAction, allowAction)
                    canDeny -> listOf(denyAction, allowAction, openAction)
                    else -> listOf(allowAction, openAction)
                }
            }
            snapshot.phase == LiveProgressPhase.RUNNING ->
                if (hasQueueNext) {
                    listOf(nextAction, stopAction)
                } else {
                    listOf(stopAction)
                }
            else -> emptyList()
        }

        // Lock-screen public copy (Board 142): NEVER expose raw command text or reply text.
        val publicTitle = when {
            !isStale && !isJustRead && snapshot.phase == LiveProgressPhase.WAITING_APPROVAL &&
                snapshot.processingAction == null ->
                "$title · ${UeConversationState.NEEDS_YOU.word(language(isChinese))}"
            else -> title
        }
        val publicSubtitle = when {
            isJustRead -> if (isChinese) "已读" else "Read"
            endedWord != null -> endedWord
            isStale -> subtitle
            tapStatus != null -> tapStatus
            snapshot.phase == LiveProgressPhase.WAITING_APPROVAL -> {
                if (hasDeterminateTotal) {
                    val activeStep = (snapshot.currentStepIndex + 1).coerceIn(1, snapshot.totalSteps)
                    if (isChinese) {
                        "运行命令？· 第 $activeStep/${snapshot.totalSteps} 步"
                    } else {
                        "Run a command? · step $activeStep of ${snapshot.totalSteps}"
                    }
                } else {
                    UeConversationState.NEEDS_YOU.word(language(isChinese)).orEmpty()
                }
            }
            snapshot.phase == LiveProgressPhase.RUNNING -> when {
                hasDeterminateTotal -> if (isChinese) {
                    "$computer · 已完成 ${snapshot.currentStepIndex}/${snapshot.totalSteps}"
                } else {
                    "$computer · ${snapshot.currentStepIndex} of ${snapshot.totalSteps} done"
                }
                portfolioSummary != null -> "$computer · $portfolioSummary"
                else -> "$computer · ${UeConversationState.RUNNING.voice(language(isChinese))}"
            }
            else -> "$computer · ${UeWords.finished(language(isChinese))}"
        }

        val showWhenEpochMs = when {
            isJustRead ||
                snapshot.phase == LiveProgressPhase.UNREAD ||
                snapshot.phase == LiveProgressPhase.FAILED ||
                snapshot.phase == LiveProgressPhase.COMPLETED ->
                snapshot.finishedAtEpochMs.takeIf { it > 0L }
            isStale || isSyncingWake ->
                snapshot.lastUpdatedAtEpochMs.takeIf { it > 0L }
            else -> null
        }

        return LiveUpdateRenderSpec(
            cascadeId = snapshot.cascadeId,
            title = title,
            subtitle = subtitle,
            shortCriticalText = shortCriticalText,
            totalSegments = totalSegments,
            completedSegments = completedSegments,
            requestPromotedOngoing = requestPromotedOngoing,
            usesCustomRemoteViews = false,
            isColorized = false,
            requiresBiometricApprovalAction = actions.any { it.slot == LiveUpdateActionSlot.ALLOW },
            hasDenyAction = actions.any { it.slot == LiveUpdateActionSlot.DENY },
            hasStopAction = actions.any { it.slot == LiveUpdateActionSlot.STOP },
            isStale = isStale,
            publicTitle = publicTitle,
            publicSubtitle = publicSubtitle,
            subText = subText,
            chipText = chipText,
            isOngoing = hasActiveWork,
            hasActiveWork = hasActiveWork,
            hasNextAction = actions.any { it.slot == LiveUpdateActionSlot.NEXT },
            hasMarkReadAction = actions.any { it.slot == LiveUpdateActionSlot.MARK_READ },
            actions = actions,
            segmentColors = segmentColors,
            showWhenEpochMs = showWhenEpochMs,
        )
    }

    private fun notLiveSubtitle(
        snapshot: LiveProgressSnapshot,
        hasDeterminateTotal: Boolean,
        isChinese: Boolean,
    ): String {
        val lang = language(isChinese)
        val head = UeConversationState.NOT_CONNECTED.word(lang).orEmpty()
        val detail = when (snapshot.phase) {
            LiveProgressPhase.WAITING_APPROVAL -> UeConversationState.NEEDS_YOU.word(lang)
            LiveProgressPhase.RUNNING -> if (hasDeterminateTotal) {
                val done = snapshot.currentStepIndex.coerceIn(0, snapshot.totalSteps)
                if (isChinese) "$done/${snapshot.totalSteps}" else "$done of ${snapshot.totalSteps}"
            } else {
                null
            }
            LiveProgressPhase.COMPLETED, LiveProgressPhase.UNREAD, LiveProgressPhase.FAILED -> null
        }
        return if (detail.isNullOrBlank()) head else "$head · $detail"
    }

    /** How the last tap on Deny or Stop is going. Holds no command or reply text, so the lock screen may show it. */
    private fun tapStatusText(snapshot: LiveProgressSnapshot, isChinese: Boolean): String? =
        snapshot.processingAction?.let { progressText(it, isChinese) }
            ?: snapshot.failedAction?.let { failureText(it, isChinese) }

    private fun progressText(kind: LiveQueueActionKind, isChinese: Boolean): String = when (kind) {
        LiveQueueActionKind.ALLOW -> if (isChinese) "正在允许…" else "Allowing…"
        LiveQueueActionKind.DENY -> if (isChinese) "正在拒绝…" else "Denying…"
        LiveQueueActionKind.STOP -> if (isChinese) "正在停止…" else "Stopping…"
        LiveQueueActionKind.MARK_READ, LiveQueueActionKind.NEXT -> UeWords.syncing(language(isChinese))
    }

    private fun failureText(kind: LiveQueueActionKind, isChinese: Boolean): String = when (kind) {
        LiveQueueActionKind.ALLOW -> if (isChinese) "无法批准 · 打开应用重试" else "Couldn’t approve · Open the app to retry"
        LiveQueueActionKind.DENY -> if (isChinese) "无法拒绝 · 打开应用重试" else "Couldn’t deny · Open the app to retry"
        LiveQueueActionKind.STOP -> if (isChinese) "无法停止 · 打开应用重试" else "Couldn’t stop · Open the app to retry"
        LiveQueueActionKind.MARK_READ, LiveQueueActionKind.NEXT ->
            if (isChinese) "无法同步 · 打开应用重试" else "Couldn’t sync · Open the app to retry"
    }

    private fun language(isChinese: Boolean): AppLanguage = if (isChinese) AppLanguage.ZH_HANS else AppLanguage.ENGLISH

    private fun localizeToolAction(
        rawAction: String,
        phase: LiveProgressPhase,
        isChinese: Boolean,
    ): String {
        // `Running · Step 3`, `Queued · Waiting to start`: the card says it itself, in its own language.
        val trimmed = rawAction.trim().let { line ->
            if (phase == LiveProgressPhase.RUNNING && line.isNotEmpty()) workOf(line, language(isChinese)) else line
        }
        if (!isChinese) return trimmed
        val lower = trimmed.lowercase()
        if (trimmed.isEmpty() || lower == "running" || lower == "working..." || lower == "in progress") {
            return when (phase) {
                LiveProgressPhase.WAITING_APPROVAL -> UeConversationState.NEEDS_YOU.word(AppLanguage.ZH_HANS).orEmpty()
                LiveProgressPhase.COMPLETED -> UeWords.finished(AppLanguage.ZH_HANS)
                LiveProgressPhase.RUNNING -> UeWords.nowWorking(AppLanguage.ZH_HANS)
                LiveProgressPhase.UNREAD -> UeConversationState.UNREAD.word(AppLanguage.ZH_HANS).orEmpty()
                LiveProgressPhase.FAILED -> UeConversationState.FAILED.word(AppLanguage.ZH_HANS).orEmpty()
            }
        }
        return when (lower) {
            "needs your confirmation", "waiting for approval", "waiting for your confirmation" ->
                UeConversationState.NEEDS_YOU.word(AppLanguage.ZH_HANS).orEmpty()
            "completed", "done" -> UeWords.finished(AppLanguage.ZH_HANS)
            "new reply" -> UeConversationState.UNREAD.word(AppLanguage.ZH_HANS).orEmpty()
            "failed" -> UeConversationState.FAILED.word(AppLanguage.ZH_HANS).orEmpty()
            "idle" -> "空闲"
            else -> trimmed
        }
    }

    private fun buildPortfolioSummary(
        waitingCount: Int,
        runningCount: Int,
        completedCount: Int,
        isChinese: Boolean,
    ): String? {
        val parts = mutableListOf<String>()
        if (waitingCount > 0) parts += UeWords.needYou(waitingCount, language(isChinese))
        if (runningCount > 0) parts += UeWords.running(runningCount, language(isChinese))
        if (completedCount > 0) parts += UeWords.finishedCount(completedCount, language(isChinese))
        val total = waitingCount + runningCount + completedCount
        if (total <= 1 && completedCount == 0) return null
        return parts.joinToString(" · ").ifEmpty { null }
    }

    fun buildNotification(
        context: Context,
        snapshot: LiveProgressSnapshot,
        contentIntent: PendingIntent? = null,
        approveIntent: PendingIntent? = null,
        denyIntent: PendingIntent? = null,
        stopIntent: PendingIntent? = null,
        nextIntent: PendingIntent? = null,
        markReadIntent: PendingIntent? = null,
        dismissIntent: PendingIntent? = null,
        isChineseOverride: Boolean? = null,
        onlyAlertOnceOverride: Boolean? = null,
    ): Notification {
        runCatching { ensureChannels(context) }

        val isChinese = isChineseOverride ?: java.util.Locale.getDefault().language.lowercase().startsWith("zh")
        val spec = buildRenderSpec(snapshot, isChinese = isChinese)
        val isSyncingWake = !snapshot.isJustRead &&
            snapshot.processingAction == LiveQueueActionKind.NEXT &&
            (snapshot.phase == LiveProgressPhase.WAITING_APPROVAL || snapshot.phase == LiveProgressPhase.RUNNING)
        val channelId = when {
            !spec.isStale && !isSyncingWake && !snapshot.isJustRead && snapshot.phase == LiveProgressPhase.WAITING_APPROVAL ->
                CHANNEL_WAITING_ALERTS
            onlyAlertOnceOverride == false ->
                CHANNEL_STATUS_ALERTS
            else -> CHANNEL_LIVE_PROGRESS
        }

        val accentColor = when {
            snapshot.isJustRead ||
                snapshot.phase == LiveProgressPhase.COMPLETED ||
                snapshot.phase == LiveProgressPhase.UNREAD -> COLOR_DONE
            snapshot.phase == LiveProgressPhase.FAILED -> COLOR_ERROR
            spec.isStale || isSyncingWake -> COLOR_STALE
            snapshot.phase == LiveProgressPhase.WAITING_APPROVAL -> COLOR_WAITING
            else -> COLOR_RUNNING
        }

        val publicSubText = ComputerWords.label(snapshot.hostName, language(isChinese))
        val onlyAlertOnce = onlyAlertOnceOverride
            ?: (
                spec.isStale || isSyncingWake || snapshot.isJustRead || snapshot.phase != LiveProgressPhase.WAITING_APPROVAL ||
                    snapshot.processingAction != null || snapshot.failedAction != null
                )

        fun applyProgressStyle(target: NotificationCompat.Builder, bigTitle: String, bigBody: String) {
            if (spec.segmentColors.isEmpty()) {
                // Not live / Syncing: normal notification with zero progress bar.
                target.setStyle(
                    NotificationCompat.BigTextStyle()
                        .setBigContentTitle(bigTitle)
                        .bigText(bigBody),
                )
                return
            }
            if (Build.VERSION.SDK_INT >= 36) {
                val segments = spec.segmentColors.map { segmentColor ->
                    NotificationCompat.ProgressStyle.Segment(SEGMENT_UNIT)
                        .setColor(segmentColor)
                }
                val progressStyle = NotificationCompat.ProgressStyle()
                    .setStyledByProgress(true)
                    .setProgressSegments(segments)
                    .setProgress(spec.completedSegments * SEGMENT_UNIT)
                target.setStyle(progressStyle)
            } else {
                val isIndeterminate = !snapshot.isJustRead &&
                    snapshot.phase == LiveProgressPhase.RUNNING &&
                    snapshot.totalSteps <= 0 &&
                    snapshot.completedTaskCount == 0
                // Closed and on the lock screen, a bar takes the place of the line that says that somebody is needed.
                val isAsking = !snapshot.isJustRead && snapshot.phase == LiveProgressPhase.WAITING_APPROVAL
                if (isIndeterminate) {
                    target.setProgress(0, 0, true)
                } else if (!isAsking) {
                    target.setProgress(spec.totalSegments, spec.completedSegments, false)
                }
                target.setStyle(
                    NotificationCompat.BigTextStyle()
                        .setBigContentTitle(bigTitle)
                        .bigText(bigBody),
                )
            }
        }

        val category = if (spec.isStale) NotificationCompat.CATEGORY_STATUS else NotificationCompat.CATEGORY_PROGRESS

        // Public Lock Screen version (Board 142): zero command text and zero reply text.
        val publicBuilder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_stat_brand)
            .setColor(accentColor)
            .setContentTitle(spec.publicTitle)
            .setContentText(spec.publicSubtitle)
            .setOngoing(spec.isOngoing)
            .setOnlyAlertOnce(true)
            .setCategory(category)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setColorized(false)
            .setUsesChronometer(false)

        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_stat_brand)
            .setColor(accentColor)
            .setContentTitle(spec.title)
            .setContentText(spec.subtitle)
            .setOngoing(spec.isOngoing)
            .setOnlyAlertOnce(onlyAlertOnce)
            .setCategory(category)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setColorized(false)
            // Never show a local stopwatch chronometer in the notification header; the status chip
            // (`shortCriticalText`) and progress segments already convey live execution state clearly.
            .setUsesChronometer(false)

        publicBuilder.setSubText(publicSubText)
        if (spec.subText.isNotBlank()) {
            builder.setSubText(spec.subText)
        }

        // Android 16 Live Update policy: promote and show chip ONLY when live active work waits or runs.
        if (spec.requestPromotedOngoing) {
            builder.setRequestPromotedOngoing(true)
            publicBuilder.setRequestPromotedOngoing(true)
        }
        val activeChipText = spec.chipText
        if (spec.requestPromotedOngoing && !activeChipText.isNullOrBlank()) {
            builder.setShortCriticalText(activeChipText)
            publicBuilder.setShortCriticalText(activeChipText)
        }

        val whenEpochMs = spec.showWhenEpochMs
        if (whenEpochMs != null && whenEpochMs > 0L) {
            builder.setWhen(whenEpochMs).setShowWhen(true)
            publicBuilder.setWhen(whenEpochMs).setShowWhen(true)
        }

        if (contentIntent != null) {
            builder.setContentIntent(contentIntent)
            publicBuilder.setContentIntent(contentIntent)
        }
        if (dismissIntent != null) {
            builder.setDeleteIntent(dismissIntent)
            publicBuilder.setDeleteIntent(dismissIntent)
        }

        applyProgressStyle(builder, spec.title, spec.subtitle)
        applyProgressStyle(publicBuilder, spec.publicTitle, spec.publicSubtitle)

        for (actionSpec in spec.actions) {
            val (iconRes, pendingIntent) = when (actionSpec.slot) {
                LiveUpdateActionSlot.NEXT -> 0 to nextIntent
                LiveUpdateActionSlot.DENY -> android.R.drawable.ic_menu_close_clear_cancel to denyIntent
                LiveUpdateActionSlot.ALLOW -> android.R.drawable.ic_lock_lock to approveIntent
                LiveUpdateActionSlot.OPEN -> 0 to contentIntent
                LiveUpdateActionSlot.STOP -> android.R.drawable.ic_media_pause to stopIntent
                LiveUpdateActionSlot.MARK_READ -> 0 to markReadIntent
            }
            if (pendingIntent == null) continue
            val action = NotificationCompat.Action.Builder(iconRes, actionSpec.label, pendingIntent)
                .setAuthenticationRequired(actionSpec.requiresAuthentication)
                .build()
            builder.addAction(action)
            publicBuilder.addAction(action)
        }

        builder.setPublicVersion(publicBuilder.build())
        return builder.build()
    }

    /**
     * Suppresses completion/cancellation alerts whenever a turn was manually cancelled by the user
     * (matching Desktop v2.22+ and iOS behavior), while alerting on waiting approval gates, errors,
     * and natural completion transitions.
     */
    fun shouldNotifyOnStatusTransition(
        previousStatus: CortexStepStatus,
        nextStatus: CortexStepStatus,
        wasManuallyCancelled: Boolean,
        notificationsEnabled: Boolean = true,
        suppressManualStopNotification: Boolean = true,
    ): Boolean = NotificationTransitionPolicy.shouldNotify(
        previousStatus = previousStatus,
        newStatus = nextStatus,
        wasManuallyCancelled = wasManuallyCancelled,
        notificationsEnabled = notificationsEnabled,
        suppressManualStopNotification = suppressManualStopNotification,
    )
}
