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
import dev.antigravity.shared.domain.HostProjectionShard
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.LiveQueueGroup
import dev.antigravity.shared.model.LiveQueueItem
import dev.antigravity.shared.model.LiveQueueState
import kotlinx.coroutines.cancelChildren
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
    private val newReply = CascadeSummary(
        cascadeId = cid,
        title = "Fix flaky test",
        workspaceUri = "file:///Users/dev/demo-repo",
        status = CortexStepStatus.DONE,
        stepCount = 12,
        isUnread = true,
    )
    private lateinit var coordinator: AntigravityCoreCoordinator

    @Before
    fun aReplyWaits() {
        shadowOf(context as Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        // The coordinator of the app itself: how it tells the widget is what this test is about.
        useCoordinator(null)
        coordinator = AppGraph.coordinator(context)
        coordinator.conversationSyncStore.upsertSummary(newReply)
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
        theProcessEnds()
        // The settings outlive a test, and with them that this conversation was read.
        coordinator.conversationSyncStore.clearPendingMarkRead(cid)
    }

    /**
     * Stops what is running, so that an update that waits for its turn doesn't draw into the next test. The coordinator
     * isn't closed: it has the scope of the app, and closing it would end that scope for every test that follows.
     */
    private fun theProcessEnds() {
        AppGraph.appScope.coroutineContext.cancelChildren()
        useCoordinator(null)
    }

    /** What the widget says, each time it is drawn, until it says [last]. [afterFirst] runs once it is on the screen. */
    private fun saidUntil(last: String, afterFirst: () -> Unit = {}): List<List<String>> = runBlocking {
        val said = mutableListOf<List<String>>()
        withTimeout(30_000L) {
            AntigravityAgentsGlanceWidget().runComposition(context, sizes = listOf(DpSize(360.dp, 230.dp))).first { views ->
                said += words(views)
                if (said.size == 1) afterFirst()
                last in said.last()
            }
        }
        said
    }

    /** Without this the next update would be the first one, and that one never waits. */
    private fun theWidgetWasDrawnAMomentAgo() = runBlocking { AntigravityAgentsGlanceWidget.updateAllWidgets(context).join() }

    /**
     * Glance keeps one composition for up to a minute, so the new state has to reach the one that is there. Nothing else
     * updates the widget afterwards.
     */
    @Test
    fun markReadInTheNotificationPutsOutTheDotOnTheWidget() {
        theWidgetWasDrawnAMomentAgo()
        val said = saidUntil("Done") { tapMarkRead() }
        assertTrue("$said", "New reply" in said.first())
    }

    @Test
    fun whenTheComputerRefusesTheDotComesBack() {
        runBlocking { coordinator.markRead(cid) }
        theWidgetWasDrawnAMomentAgo()
        val said = saidUntil("New reply") {
            coordinator.conversationSyncStore.revertMarkReadToUnread(cid)
            coordinator.onMarkReadRefused?.invoke(cid)
        }
        assertTrue("$said", "Done" in said.first())
    }

    @Test
    fun aRunThatEndsRightAfterAStepLeavesItsReplyOnTheWidget() {
        val running = newReply.copy(status = CortexStepStatus.IN_PROGRESS, isUnread = false, currentStepIndex = 4, totalSteps = 7)
        coordinator.conversationSyncStore.upsertSummary(running)
        theWidgetWasDrawnAMomentAgo()
        val said = saidUntil("New reply") {
            coordinator.conversationSyncStore.upsertSummary(running.copy(currentStepIndex = 5))
            AntigravityAgentsGlanceWidget.updateAllWidgets(context)
            coordinator.conversationSyncStore.upsertSummary(newReply)
            AntigravityAgentsGlanceWidget.updateAllWidgets(context)
        }
        assertTrue("$said", "4/7" in said.first())
    }

    @Test
    fun aStepThatHasToWaitIsDrawnLater() {
        val running = newReply.copy(status = CortexStepStatus.IN_PROGRESS, isUnread = false, currentStepIndex = 4, totalSteps = 7)
        coordinator.conversationSyncStore.upsertSummary(running)
        theWidgetWasDrawnAMomentAgo()
        val said = saidUntil("5/7") {
            coordinator.conversationSyncStore.upsertSummary(running.copy(currentStepIndex = 5))
            AntigravityAgentsGlanceWidget.updateAllWidgets(context)
        }
        assertTrue("$said", "4/7" in said.first())
    }

    /** The tap starts the process, and the widget is drawn before anything has read what is saved on the phone. */
    @Test
    fun aProcessThatTheTapHasStartedNeverShowsAnEmptyWidget() {
        val shard = HostProjectionShard(hostKey = "host:demo-mac", hostname = "demo-mac", summaries = listOf(newReply))
        runBlocking { AppGraph.projectionStorage(context).saveHostShards(listOf(shard)) }
        theProcessEnds()
        coordinator = AppGraph.coordinator(context)
        assertTrue("Nothing is loaded yet", coordinator.syncState.value.summaries.isEmpty())

        tapMarkRead()
        val said = saidUntil("Done")
        assertTrue("$said", said.all { "Fix flaky test" in it })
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
