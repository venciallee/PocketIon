package dev.antigravity.android.ui.liveprogress

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import dev.antigravity.android.AppGraph
import dev.antigravity.android.MainActivity
import dev.antigravity.android.core.platform.AndroidLiveQueuePolicy
import dev.antigravity.android.core.platform.AndroidLiveUpdateBuilder
import dev.antigravity.android.core.platform.LiveQueueTap
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.ConversationNotificationEvent
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Observes KMP [AntigravityCoreCoordinator.notificationEvents] across both foreground and
 * background execution and posts standalone high-priority approval / completion / error
 * notifications with surgical per-conversation cleanup.
 *
 * When the background Live Queue card is active, duplicate finish alerts ("Agent finished working")
 * are suppressed so each conversation produces at most one notification.
 */
object AndroidNotificationDispatcher {
    private val lock = Any()
    private var observerJob: Job? = null

    fun startObserving(context: Context, coordinator: AntigravityCoreCoordinator) {
        val appContext = context.applicationContext
        synchronized(lock) {
            if (observerJob?.isActive == true) return
            observerJob = AppGraph.appScope.launch {
                try {
                    coordinator.notificationEvents.collect { event ->
                        if (coordinator.isVerificationMode) return@collect
                        postStatusAlert(appContext, event)
                        runCatching { AntigravityAgentsGlanceWidget.updateAllWidgets(appContext) }
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Throwable) {
                    // Best-effort observer; never crash the process on notification collector failure.
                }
            }
        }
    }

    fun hasNotificationPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun postStatusAlert(context: Context, event: ConversationNotificationEvent) {
        if (event.cascadeId.isBlank()) return
        if (!hasNotificationPermission(context)) return

        // One conversation, one notification: suppress duplicate finish alerts while the
        // background Live Queue card is already representing the conversation.
        val queueState = runCatching { AppGraph.liveQueueStore(context).load() }.getOrNull()
        if (AndroidLiveQueuePolicy.shouldSuppressDuplicateStatusAlert(
                event = event,
                isAppInForeground = AppGraph.isAppInForeground,
                isQueueCardActive = AppGraph.isLiveQueueCardActive,
                queueState = queueState,
            )
        ) {
            return
        }

        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val notificationId = AndroidLiveUpdateBuilder.alertNotificationId(event.cascadeId)
        val isChinese = prefersChinese(context)

        val contentIntent = buildOpenCascadeIntent(context, event.cascadeId)
        val approveIntent = if (event.isApproval) {
            buildApproveIntent(context, event)
        } else {
            null
        }
        val denyIntent = event.approvalRequestId?.takeIf { event.isApproval }?.let { approvalRequestId ->
            buildDenyIntent(context, event, approvalRequestId)
        }

        val notification = AndroidLiveUpdateBuilder.buildStatusAlertNotification(
            context = context,
            event = event,
            contentIntent = contentIntent,
            approveIntent = approveIntent,
            denyIntent = denyIntent,
            isChinese = isChinese,
        )
        runCatching {
            manager.notify(notificationId, notification)
        }
    }

    /** Takes the buttons off the alert of the tapped request, if it is showing, while the answer is on its way. */
    fun showDecisionSending(context: Context, tap: LiveQueueTap) {
        if (tap.cascadeId.isBlank() || !hasNotificationPermission(context)) return
        val shown = shownAlert(context, tap) ?: return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val notification = AndroidLiveUpdateBuilder.buildDecisionSendingNotification(
            context = context,
            contentIntent = buildOpenCascadeIntent(context, tap.cascadeId),
            title = shown.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty(),
            approvalRequestId = tap.requestId,
            isChinese = prefersChinese(context),
        )
        runCatching { manager.notify(AndroidLiveUpdateBuilder.alertNotificationId(tap.cascadeId), notification) }
    }

    /** Takes the alert of the answered request down. The alert of a newer request stays. */
    fun clearAnsweredAlert(context: Context, tap: LiveQueueTap) {
        if (shownAlert(context, tap) != null) clearAlertNotification(context, tap.cascadeId)
    }

    private fun shownAlert(context: Context, tap: LiveQueueTap): Notification? {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return null
        val notificationId = AndroidLiveUpdateBuilder.alertNotificationId(tap.cascadeId)
        return runCatching { manager.activeNotifications.firstOrNull { it.id == notificationId } }.getOrNull()
            ?.notification
            ?.takeUnless {
                tap.isAboutAnotherRequestThan(AndroidLiveUpdateBuilder.approvalRequestIdOf(it), shownStepIndex = null)
            }
    }

    /** Replaces the conversation's alert with a notice that the tapped decision was not sent. */
    fun postDecisionNotSent(context: Context, cascadeId: String, needsSignIn: Boolean) {
        if (cascadeId.isBlank() || !hasNotificationPermission(context)) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val notificationId = AndroidLiveUpdateBuilder.alertNotificationId(cascadeId)
        val notification = AndroidLiveUpdateBuilder.buildDecisionNotSentNotification(
            context = context,
            contentIntent = buildOpenCascadeIntent(context, cascadeId),
            isChinese = prefersChinese(context),
            needsSignIn = needsSignIn,
        )
        runCatching { manager.notify(notificationId, notification) }
    }

    private fun prefersChinese(context: Context): Boolean = preferredLanguage(context).isChinese

    /** The app's own language. Before its settings can be read, the phone's. Also for the widget. */
    internal fun preferredLanguage(context: Context): AppLanguage = runCatching {
        AppGraph.coordinator(context).settingsStore.state.value.appearance.language
    }.getOrNull() ?: AppLanguage.fromTag(Locale.getDefault().language)

    fun clearAlertNotification(context: Context, cascadeId: String) {
        val trimmed = cascadeId.trim()
        if (trimmed.isEmpty()) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        runCatching {
            manager.cancel(AndroidLiveUpdateBuilder.alertNotificationId(trimmed))
        }
    }

    private fun buildOpenCascadeIntent(
        context: Context,
        cascadeId: String,
    ): PendingIntent = AndroidLiveUpdateBuilder.createContentPendingIntent(
        context = context,
        activityClass = MainActivity::class.java,
        cascadeId = cascadeId,
        action = Intent.ACTION_VIEW,
    )

    private fun buildApproveIntent(
        context: Context,
        event: ConversationNotificationEvent,
    ): PendingIntent = AndroidLiveUpdateBuilder.createContentPendingIntent(
        context = context,
        activityClass = MainActivity::class.java,
        cascadeId = event.cascadeId,
        action = AndroidLiveUpdateBuilder.ACTION_APPROVE_BIOMETRIC,
        stepIndex = event.stepIndex,
    )

    private fun buildDenyIntent(
        context: Context,
        event: ConversationNotificationEvent,
        approvalRequestId: String,
    ): PendingIntent = AndroidLiveUpdateBuilder.createActionPendingIntent(
        context = context,
        receiverClass = LiveProgressActionReceiver::class.java,
        action = AndroidLiveUpdateBuilder.ACTION_DENY,
        cascadeId = event.cascadeId,
        stepIndex = event.stepIndex,
        shownAtEpochMs = 0L,
        approvalRequestId = approvalRequestId,
        // The queue card can show the same request. A code of its own keeps the card's late-tap time out of
        // this button, and this button's lack of one out of the card.
        requestCode = AndroidLiveUpdateBuilder.alertNotificationId(event.cascadeId),
    )
}
