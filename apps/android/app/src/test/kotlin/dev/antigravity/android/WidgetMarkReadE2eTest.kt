package dev.antigravity.android

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.RemoteViews
import android.widget.TextView
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.glance.ExperimentalGlanceApi
import androidx.glance.appwidget.runComposition
import androidx.test.core.app.ApplicationProvider
import dev.antigravity.android.ui.liveprogress.AgentProgressForegroundService
import dev.antigravity.android.ui.liveprogress.AntigravityAgentsGlanceWidget
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.LiveQueueGroup
import dev.antigravity.shared.model.LiveQueueItem
import dev.antigravity.shared.model.LiveQueueState
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** From the button in the notification, through the receiver and the coordinator, to the widget on the Home Screen. */
@OptIn(ExperimentalGlanceApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "en", application = Application::class)
class WidgetMarkReadE2eTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val manager = context.getSystemService(NotificationManager::class.java)
    private val cid = "cas-new-reply"
    private lateinit var coordinator: AntigravityCoreCoordinator

    @Before
    fun aReplyWaits() {
        shadowOf(context as Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        // The coordinator of the app itself: how it tells the widget is what this test is about.
        useCoordinator(null)
        coordinator = AppGraph.coordinator(context)
        coordinator.conversationSyncStore.upsertSummary(
            CascadeSummary(
                cascadeId = cid,
                title = "Fix flaky test",
                workspaceUri = "file:///Users/dev/demo-repo",
                status = CortexStepStatus.DONE,
                stepCount = 12,
                isUnread = true,
            ),
        )
        AppGraph.isAppInForeground = false
        AppGraph.isLiveProgressForegroundServiceRunning = true
        AppGraph.isLiveQueueCardActive = true
        val now = System.currentTimeMillis()
        AppGraph.liveQueueStore(context).save(
            LiveQueueState(
                items = listOf(
                    LiveQueueItem(
                        cascadeId = cid,
                        title = "Fix flaky test",
                        group = LiveQueueGroup.UNREAD,
                        updatedAtEpochMs = now,
                    ),
                ),
                focusCascadeId = cid,
                shownAtEpochMs = now - 5_000L,
            ),
        )
        AgentProgressForegroundService.refreshShownCard(context)
    }

    @After
    fun cleanUp() {
        AppGraph.isLiveProgressForegroundServiceRunning = false
        AppGraph.isLiveQueueCardActive = false
        AppGraph.liveQueueStore(context).clear()
        useCoordinator(null)
        runBlocking { coordinator.close() }
    }

    /**
     * The widget was drawn a moment ago, so an ordinary update would be skipped, and Glance keeps one composition for up
     * to a minute, so the new state has to reach the one that is there. Nothing else updates the widget afterwards.
     */
    @Test
    fun markReadInTheNotificationPutsOutTheDotOnTheWidget() {
        val size = DpSize(360.dp, 230.dp)
        runBlocking {
            withTimeout(30_000L) {
                AntigravityAgentsGlanceWidget.updateAllWidgets(context, force = true)
                var isTapped = false
                AntigravityAgentsGlanceWidget().runComposition(context, sizes = listOf(size)).first { views ->
                    val words = words(views)
                    if (!isTapped) {
                        assertTrue("$words", "New reply" in words)
                        isTapped = true
                        tapMarkRead()
                    }
                    "Done" in words
                }
            }
        }
    }

    private fun tapMarkRead() {
        val card: Notification = manager.activeNotifications
            .first { it.id == AgentProgressForegroundService.NOTIFICATION_ID }.notification
        card.actions.first { it.title.toString() == "Mark read" }.actionIntent.send()
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun words(views: RemoteViews): List<String> {
        fun View.all(): List<View> =
            listOf(this) + if (this is ViewGroup) (0 until childCount).flatMap { getChildAt(it).all() } else emptyList()
        return views.apply(context, FrameLayout(context)).all().filterIsInstance<TextView>().map { it.text.toString() }
    }

    private fun useCoordinator(value: AntigravityCoreCoordinator?) {
        AppGraph::class.java.getDeclaredField("coordinatorInstance").apply { isAccessible = true }.set(AppGraph, value)
    }
}
