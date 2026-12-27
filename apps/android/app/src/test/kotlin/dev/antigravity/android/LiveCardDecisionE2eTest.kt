package dev.antigravity.android

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import dev.antigravity.android.core.platform.AndroidLiveUpdateBuilder
import dev.antigravity.android.core.platform.LiveQueueTap
import dev.antigravity.android.ui.liveprogress.AgentProgressForegroundService
import dev.antigravity.android.ui.liveprogress.AndroidNotificationDispatcher
import dev.antigravity.android.ui.liveprogress.LiveProgressActionReceiver
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.domain.ApprovalRequestReference
import dev.antigravity.shared.model.AgentsHostFilterScope
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.ConversationNotificationEvent
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.LiveQueueActionKind
import dev.antigravity.shared.model.LiveQueueGroup
import dev.antigravity.shared.model.LiveQueueItem
import dev.antigravity.shared.model.LiveQueueState
import dev.antigravity.shared.model.RequestedInteraction
import dev.antigravity.shared.model.RunCommandInteractionSpec
import dev.antigravity.shared.model.RunCommandPayload
import dev.antigravity.shared.protocol.AntigravityKmpRpcClient
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.ByteArrayContent
import io.ktor.http.headersOf
import java.util.Base64
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * A tap on Deny, from the button on the live card or the alert to the computer and back. Runs with a plain
 * [Application], because the app's own one would start a real connection and put it in place of the fake one.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "en", application = Application::class)
class LiveCardDecisionE2eTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val manager = context.getSystemService(NotificationManager::class.java)
    private val hostId = "host-live-card"
    private val cid = "cas-live-card"
    private val otherCid = "cas-still-running"
    private val index = 4

    /** The computer's answer. Until it is completed the request stays on its way. */
    private val answer = CompletableDeferred<HttpStatusCode>()
    private val decisionsSent = AtomicInteger()

    private val engine = MockEngine { request ->
        val path = request.url.encodedPath
        val body = (request.body as? ByteArrayContent)?.bytes()?.decodeToString().orEmpty()
        val headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf")
        when {
            path.endsWith("/ListInstances") ->
                respond("""[[["$hostId",["Demo-Mac","2.35.0",true],1,[1740000000,0]]],5]""", HttpStatusCode.OK, headers)
            path.endsWith("/ProxyCommand") && "HandleCascadeUserInteraction" in body -> {
                decisionsSent.incrementAndGet()
                respond(proxied("{}"), answer.await(), headers)
            }
            path.endsWith("/ProxyCommand") ->
                respond(proxied("""{"workspaceInfos":[],"trajectorySummaries":{}}"""), HttpStatusCode.OK, headers)
            else -> respond("", HttpStatusCode.NotFound)
        }
    }

    private fun proxied(json: String): String =
        """["${Base64.getEncoder().encodeToString(json.encodeToByteArray())}",[["content-type","application/json"]]]"""

    private val step = CascadeStep(
        cascadeId = cid,
        stepIndex = index,
        type = CortexStepType.RUN_COMMAND,
        status = CortexStepStatus.WAITING,
        runCommand = RunCommandPayload(commandId = "cmd-1", commandLine = "git status", cwd = "/Users/dev/demo-repo"),
        requestedInteraction = RequestedInteraction(
            kind = RequestedInteraction.MemberKind.RUN_COMMAND,
            runCommand = RunCommandInteractionSpec(proposedCommandLine = "git status", cwd = "/Users/dev/demo-repo"),
        ),
    )
    private val requestId = ApprovalRequestReference.of(step).encoded
    private val newerIndex = index + 3
    private val newerRequestId = ApprovalRequestReference.of(step.copy(stepIndex = newerIndex)).encoded
    private val deny = LiveQueueTap(cid, LiveQueueActionKind.DENY, stepIndex = index, requestId = requestId)
    private lateinit var coordinator: AntigravityCoreCoordinator

    @Before
    fun showTheCard() {
        shadowOf(context as Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        coordinator = waitingCoordinator()
        useCoordinator(coordinator)
        AppGraph.liveQueueDecisionTracker.clear(deny)
        AppGraph.isAppInForeground = false
        AppGraph.isLiveProgressForegroundServiceRunning = true
        AppGraph.isLiveQueueCardActive = true
        val now = System.currentTimeMillis()
        AppGraph.liveQueueStore(context).save(
            LiveQueueState(
                items = listOf(
                    LiveQueueItem(
                        cascadeId = cid,
                        title = "Deploy to staging",
                        group = LiveQueueGroup.NEEDS_YOU,
                        pendingApprovalStepIndex = index,
                        pendingApprovalRequestId = requestId,
                        updatedAtEpochMs = now,
                    ),
                    LiveQueueItem(
                        cascadeId = otherCid,
                        title = "Migrate the ledger",
                        group = LiveQueueGroup.RUNNING,
                        updatedAtEpochMs = now,
                    ),
                ),
                focusCascadeId = cid,
                shownAtEpochMs = now - 5_000L,
            ),
        )
        AgentProgressForegroundService.refreshShownCard(context)
        assertTrue(card().hasAction("Deny"))
    }

    @After
    fun cleanUp() {
        answer.complete(HttpStatusCode.OK)
        AppGraph.isLiveProgressForegroundServiceRunning = false
        AppGraph.isLiveQueueCardActive = false
        AppGraph.liveQueueDecisionTracker.clear(deny)
        AppGraph.liveQueueStore(context).clear()
        useCoordinator(null)
        runBlocking { coordinator.close() }
    }

    @Test
    fun denyShowsProgressAtOnceAndMovesOnOnlyAfterTheComputerAnswered() {
        tapDeny(shownAtEpochMs = System.currentTimeMillis() - 5_000L)

        assertEquals("Denying…", card().text())
        assertTrue(!card().hasAction("Deny") && !card().hasAction("Allow"))

        tapDeny(shownAtEpochMs = System.currentTimeMillis() - 5_000L)
        waitUntil("the decision to be sent") { decisionsSent.get() > 0 }
        assertEquals("Denying…", card().text())

        answer.complete(HttpStatusCode.OK)
        waitUntil("the next card") { card().title() == "Migrate the ledger" }
        assertEquals("A second tap must not send the decision again", 1, decisionsSent.get())
        val left = AppGraph.liveQueueStore(context).load()?.items.orEmpty()
        assertEquals(listOf(otherCid), left.map { it.cascadeId })
    }

    @Test
    fun aRefusedDenyBringsTheButtonsBackAndSaysSo() {
        tapDeny(shownAtEpochMs = System.currentTimeMillis() - 5_000L)
        assertEquals("Denying…", card().text())

        waitUntil("the decision to be sent") { decisionsSent.get() > 0 }
        answer.complete(HttpStatusCode.BadRequest)
        waitUntil("the failure text") { card().text() == "Couldn’t deny · Open the app to retry" }
        assertTrue(card().hasAction("Deny"))
        assertEquals("Decision not sent", alert()?.title())
    }

    @Test
    fun denyOnTheAlertTakesItsButtonsOffAndKeepsTheCardOfOtherWork() {
        postAlert(requestId, index)
        assertTrue(alert()?.hasAction("Deny") == true)

        tapDeny(shownAtEpochMs = 0L)
        assertEquals("Denying…", alert()?.text())
        assertEquals(0, alert()?.actions?.size ?: 0)
        assertEquals("Denying…", card().text())

        answer.complete(HttpStatusCode.OK)
        waitUntil("the next card") { card().title() == "Migrate the ledger" }
        assertNull(alert())
    }

    @Test
    fun aRequestThatArrivesMeanwhileStaysAfterTheOlderOneWasDenied() {
        tapDeny(shownAtEpochMs = System.currentTimeMillis() - 5_000L)
        waitUntil("the decision to be sent") { decisionsSent.get() > 0 }

        val store = AppGraph.liveQueueStore(context)
        val newer = requireNotNull(store.load()).items.first { it.cascadeId == cid }
            .copy(pendingApprovalStepIndex = newerIndex, pendingApprovalRequestId = newerRequestId)
        store.save(LiveQueueState(items = listOf(newer), focusCascadeId = cid, shownAtEpochMs = System.currentTimeMillis()))
        AgentProgressForegroundService.refreshShownCard(context)
        postAlert(newerRequestId, newerIndex)
        assertTrue(card().hasAction("Deny"))

        answer.complete(HttpStatusCode.OK)
        waitUntil("the older answer to be confirmed") { !AppGraph.liveQueueDecisionTracker.isSending(deny) }
        repeat(25) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(20L)
        }
        assertEquals(listOf(newerRequestId), store.load()?.items.orEmpty().map { it.pendingApprovalRequestId })
        assertTrue(card().hasAction("Deny"))
        assertTrue(alert()?.hasAction("Deny") == true)
    }

    private fun postAlert(approvalRequestId: String, stepIndex: Int) {
        AndroidNotificationDispatcher.postStatusAlert(
            context,
            ConversationNotificationEvent(
                id = "event-$stepIndex",
                cascadeId = cid,
                title = "Deploy to staging",
                previousStatus = CortexStepStatus.IN_PROGRESS,
                newStatus = CortexStepStatus.WAITING,
                isApproval = true,
                approvalRequestId = approvalRequestId,
                stepIndex = stepIndex,
            ),
        )
    }

    private fun tapDeny(shownAtEpochMs: Long) {
        context.sendBroadcast(
            Intent(context, LiveProgressActionReceiver::class.java)
                .setAction(AndroidLiveUpdateBuilder.ACTION_DENY)
                .putExtra(AndroidLiveUpdateBuilder.EXTRA_CASCADE_ID, cid)
                .putExtra(AndroidLiveUpdateBuilder.EXTRA_STEP_INDEX, index)
                .putExtra(AndroidLiveUpdateBuilder.EXTRA_SHOWN_AT_EPOCH_MS, shownAtEpochMs)
                .putExtra(AndroidLiveUpdateBuilder.EXTRA_APPROVAL_REQUEST_ID, requestId),
        )
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun card(): Notification = requireNotNull(shown(AgentProgressForegroundService.NOTIFICATION_ID)) {
        "The live card is gone"
    }

    private fun alert(): Notification? = shown(AndroidLiveUpdateBuilder.alertNotificationId(cid))

    private fun shown(id: Int): Notification? = manager.activeNotifications.firstOrNull { it.id == id }?.notification

    private fun Notification.title(): String? = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()

    private fun Notification.text(): String? = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()

    private fun Notification.hasAction(label: String): Boolean = actions.orEmpty().any { it.title.toString() == label }

    private fun waitUntil(what: String, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 20_000L
        while (!condition()) {
            check(System.currentTimeMillis() < deadline) { "Timed out waiting for $what. The card says: ${card().text()}" }
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(20L)
        }
    }

    private fun useCoordinator(value: AntigravityCoreCoordinator?) {
        AppGraph::class.java.getDeclaredField("coordinatorInstance").apply { isAccessible = true }.set(AppGraph, value)
    }

    private fun waitingCoordinator(): AntigravityCoreCoordinator {
        val created = AntigravityCoreCoordinator(
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
            enablePostConnectHydration = false,
            clientFactory = { host, csrf, cookie, authUser, resolvedUuid, relayApiKey, tlsConfig ->
                AntigravityKmpRpcClient(
                    host = host, csrfToken = csrf, sessionCookie = cookie, authUser = authUser, resolvedInstanceUuid = resolvedUuid,
                    relayApiKey = relayApiKey, tlsConfig = tlsConfig, httpClientOverride = HttpClient(engine),
                )
            },
        )
        runBlocking {
            created.connectCloudRelay(
                relayUrlString = "https://antigravity.google.com/r/$hostId",
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = "AI" + "zaSyVALIDKEY0000000000000000000000000",
                strictTargetMatch = false,
                startSummaryStream = false,
            )
            created.connectionStore.selectHostScope(AgentsHostFilterScope.LocalHost(hostId, "Demo-Mac"))
            created.conversationSyncStore.upsertSummary(
                CascadeSummary(
                    cascadeId = cid, title = "Deploy to staging", workspaceUri = "file:///Users/dev/demo-repo",
                    status = CortexStepStatus.WAITING, stepCount = index + 1, originInstanceUuid = hostId, originHostName = "Demo-Mac",
                ),
            )
            created.chatStore.applyLiveSteps(cid, listOf(step))
        }
        return created
    }
}
